package com.example.security

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.DeviceGuardApp
import com.example.MainActivity
import com.example.R
import com.example.data.local.LocalSecurityEventEntity
import com.example.data.model.EventCategory
import com.example.data.model.EventSeverity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SecurityMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var monitorJob: Job? = null
    private var motionJob: Job? = null
    private var locationJob: Job? = null

    private var lastMotionAlertMs = 0L
    private var lastUsbConnectedState = false
    private val unlockedAppGrace = mutableMapOf<String, Long>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_APP_UNLOCKED) {
            val pkg = intent.getStringExtra(EXTRA_PACKAGE)
            if (!pkg.isNullOrBlank()) {
                unlockedAppGrace[pkg] = System.currentTimeMillis() + 60_000L
            }
        }

        startForegroundSafely()
        startMonitors()
        return START_STICKY
    }

    private fun startForegroundSafely() {
        val openIntent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, NotificationHelper.CHANNEL_MONITOR_SERVICE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Active security protection monitoring enabled")
            .setOngoing(true)
            .setContentIntent(pending)
            .build()

        val app = applicationContext as? DeviceGuardApp
        val hasLocationPerm = app?.container?.locationEngine?.hasLocationPermission() == true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fgsType = if (hasLocationPerm) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            }
            startForeground(NotificationHelper.MONITOR_NOTIFICATION_ID, notification, fgsType)
        } else {
            startForeground(NotificationHelper.MONITOR_NOTIFICATION_ID, notification)
        }
    }

    private fun startMonitors() {
        val app = applicationContext as? DeviceGuardApp ?: return
        val container = app.container

        motionJob?.cancel()
        motionJob = serviceScope.launch {
            container.telemetryMonitor.observeMotionSamples().collectLatest { sample ->
                val settings = container.preferences.getSettings()
                if (!settings.motionGuardArmed) return@collectLatest
                val threshold = when (settings.motionSensitivity) {
                    1 -> 6.0f
                    3 -> 2.0f
                    else -> 3.6f
                }
                val now = System.currentTimeMillis()
                if (sample.deltaMagnitude > threshold && now - lastMotionAlertMs > 12_000L) {
                    lastMotionAlertMs = now
                    val details = "Unauthorized motion detected (delta=%.2f m/s², threshold=%.1f)".format(
                        sample.deltaMagnitude,
                        threshold
                    )
                    container.recordSecurityEvent(
                        category = EventCategory.MOTION,
                        severity = EventSeverity.CRITICAL,
                        title = "Motion Theft Alert Triggered",
                        details = details,
                        alsoEmailAlert = true
                    )
                    NotificationHelper.postSecurityAlert(this@SecurityMonitorService, "Motion Theft Alert", details)
                    container.alarmEngine.startAlarm(
                        reason = "Motion Theft Detected",
                        toneIndex = settings.alarmToneIndex,
                        volumePercent = settings.alarmVolumePercent,
                        enableVibration = settings.alarmVibrationEnabled
                    )
                }
            }
        }

        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            while (isActive) {
                val settings = container.preferences.getSettings()
                // App Lock foreground check
                if (settings.appLockEnabled && settings.lockedPackages.isNotEmpty() &&
                    container.telemetryMonitor.hasUsageAccessPermission()
                ) {
                    val fgPkg = container.telemetryMonitor.queryForegroundAppPackage()
                    val now = System.currentTimeMillis()
                    if (fgPkg != null &&
                        fgPkg != packageName &&
                        fgPkg in settings.lockedPackages &&
                        (unlockedAppGrace[fgPkg] ?: 0L) < now
                    ) {
                        unlockedAppGrace[fgPkg] = now + 4_000L
                        val lockIntent = Intent(this@SecurityMonitorService, AppLockActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            putExtra(EXTRA_PACKAGE, fgPkg)
                        }
                        try {
                            startActivity(lockIntent)
                        } catch (_: Exception) {
                            NotificationHelper.postSecurityAlert(
                                this@SecurityMonitorService,
                                "App Lock Required",
                                "Protected app $fgPkg opened."
                            )
                        }
                    }
                }

                // Dynamic USB state edge detection
                if (settings.usbGuardArmed) {
                    val usb = container.telemetryMonitor.readUsbTelemetry()
                    val isUsbConnected = usb.usbPlugged || usb.dataConnected || usb.attachedDevicesCount > 0
                    if (isUsbConnected && !lastUsbConnectedState) {
                        val details = "USB state: data=${usb.dataConnected}, adb=${usb.adbEnabled}, devices=${usb.attachedDevicesCount}"
                        container.recordSecurityEvent(
                            category = EventCategory.USB,
                            severity = EventSeverity.WARNING,
                            title = "USB Connection Detected",
                            details = details,
                            alsoEmailAlert = true
                        )
                        NotificationHelper.postSecurityAlert(this@SecurityMonitorService, "USB Connection Detected", details)
                        if (settings.alarmOnUntrustedUsb) {
                            container.alarmEngine.startAlarm(
                                reason = "USB Connection Detected",
                                toneIndex = settings.alarmToneIndex,
                                volumePercent = settings.alarmVolumePercent,
                                enableVibration = settings.alarmVibrationEnabled
                            )
                        }
                    }
                    lastUsbConnectedState = isUsbConnected
                } else {
                    lastUsbConnectedState = false
                }

                // Battery Low check
                if (settings.batteryGuardArmed) {
                    val bat = container.telemetryMonitor.readBatteryTelemetry()
                    val now = System.currentTimeMillis()
                    if (!bat.isCharging &&
                        bat.levelPercent in 1..settings.lowBatteryThreshold &&
                        now - settings.lastLowBatteryAlertTime > 30 * 60_000L
                    ) {
                        container.preferences.markLowBatteryAlertSent(now)
                        val details = "Battery at ${bat.levelPercent}% (below ${settings.lowBatteryThreshold}% threshold)."
                        container.recordSecurityEvent(
                            category = EventCategory.BATTERY,
                            severity = EventSeverity.WARNING,
                            title = "Low Battery Security Alert",
                            details = details,
                            alsoEmailAlert = true
                        )
                        NotificationHelper.postSecurityAlert(
                            this@SecurityMonitorService,
                            "Low Battery Alert (${bat.levelPercent}%)",
                            details
                        )
                    }
                }

                if (!settings.motionGuardArmed && !settings.appLockEnabled && !settings.liveTrackingEnabled) {
                    stopSelf()
                    break
                }
                delay(1500L)
            }
        }

        locationJob?.cancel()
        locationJob = serviceScope.launch {
            val settings = container.preferences.getSettings()
            if (settings.liveTrackingEnabled && container.locationEngine.hasLocationPermission()) {
                container.locationEngine.observeLocationUpdates(30_000L).collectLatest { fix ->
                    container.syncLocationIfAuthenticated(fix, "LIVE_TRACKER")
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        const val ACTION_STOP = "com.example.security.ACTION_STOP_MONITOR"
        const val ACTION_APP_UNLOCKED = "com.example.security.ACTION_APP_UNLOCKED"
        const val EXTRA_PACKAGE = "extra_locked_package"

        fun startService(context: Context) {
            val intent = Intent(context, SecurityMonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun notifyAppUnlocked(context: Context, packageName: String) {
            val intent = Intent(context, SecurityMonitorService::class.java).apply {
                action = ACTION_APP_UNLOCKED
                putExtra(EXTRA_PACKAGE, packageName)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            context.stopService(Intent(context, SecurityMonitorService::class.java))
        }
    }
}
