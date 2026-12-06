package com.example.security

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

class AlarmEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var mediaPlayer: MediaPlayer? = null
    private var sirenJob: Job? = null
    private var audioTrack: AudioTrack? = null
    private var previousAlarmVolume: Int? = null

    private val _isAlarmActive = MutableStateFlow(false)
    val isAlarmActive: StateFlow<Boolean> = _isAlarmActive.asStateFlow()

    private val _activeReason = MutableStateFlow("")
    val activeReason: StateFlow<String> = _activeReason.asStateFlow()

    fun startAlarm(
        reason: String,
        toneIndex: Int,
        volumePercent: Int,
        enableVibration: Boolean,
    ) {
        stopAlarm()
        _isAlarmActive.value = true
        _activeReason.value = reason

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        previousAlarmVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
        val targetVol = ((maxVol * volumePercent.coerceIn(10, 100)) / 100f).toInt().coerceAtLeast(1)
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, targetVol, 0)
        } catch (_: SecurityException) {
        }

        if (toneIndex == 0) {
            val startedRingtone = tryStartSystemAlarmRingtone()
            if (!startedRingtone) {
                startSynthesizedSiren(toneIndex = 1)
            }
        } else {
            startSynthesizedSiren(toneIndex)
        }

        if (enableVibration) {
            startAlarmVibration()
        }
    }

    private fun tryStartSystemAlarmRingtone(): Boolean {
        return try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: return false
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(context, uri)
                isLooping = true
                prepare()
                start()
            }
            mediaPlayer = player
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun startSynthesizedSiren(toneIndex: Int) {
        sirenJob = scope.launch {
            val sampleRate = 22050
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(sampleRate / 2)

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            audioTrack = track
            track.play()

            val chunkSize = 1024
            val buffer = ShortArray(chunkSize)
            var phase = 0.0
            var step = 0L

            while (isActive && _isAlarmActive.value) {
                for (i in 0 until chunkSize) {
                    val t = (step + i).toDouble() / sampleRate
                    val freq = when (toneIndex) {
                        1 -> 720.0 + 480.0 * sin(2.0 * PI * 1.8 * t) // Urgent sweep siren
                        else -> if (((t * 4).toInt() % 2) == 0) 1046.0 else 784.0 // Tactical klaxon
                    }
                    phase += 2.0 * PI * freq / sampleRate
                    buffer[i] = (sin(phase) * Short.MAX_VALUE * 0.75).toInt().toShort()
                }
                step += chunkSize
                track.write(buffer, 0, chunkSize)
                delay(5)
            }
        }
    }

    private fun startAlarmVibration() {
        val pattern = longArrayOf(0, 450, 180, 450, 180, 750, 250)
        val vibrator = getVibrator() ?: return
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pattern, 0)
        }
    }

    fun stopAlarm() {
        _isAlarmActive.value = false
        _activeReason.value = ""
        sirenJob?.cancel()
        sirenJob = null

        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null

        try {
            audioTrack?.stop()
        } catch (_: Exception) {
        }
        try {
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null

        try {
            getVibrator()?.cancel()
        } catch (_: Exception) {
        }

        previousAlarmVolume?.let { vol ->
            try {
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audioManager.setStreamVolume(AudioManager.STREAM_ALARM, vol, 0)
            } catch (_: Exception) {
            }
            previousAlarmVolume = null
        }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}
