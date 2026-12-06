package com.example.security

import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class BackupContactDto(
    val name: String,
    val phone: String,
    val email: String? = null,
    val relationship: String,
)

@Serializable
data class BackupEventDto(
    val category: String,
    val severity: String,
    val title: String,
    val details: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val timestampMillis: Long,
)

@Serializable
data class BackupLocationDto(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val provider: String,
    val address: String? = null,
    val triggerSource: String,
    val timestampMillis: Long,
)

@Serializable
data class BackupSettingsDto(
    val biometricEnabled: Boolean,
    val intruderThreshold: Int,
    val autoAlarmOnIntruder: Boolean,
    val motionSensitivity: Int,
    val simGuardArmed: Boolean,
    val usbGuardArmed: Boolean,
    val alarmOnUntrustedUsb: Boolean = false,
    val batteryGuardArmed: Boolean,
    val lowBatteryThreshold: Int,
    val alarmOnChargerUnplug: Boolean = false,
    val alarmToneIndex: Int,
    val alarmVolumePercent: Int,
    val alarmVibrationEnabled: Boolean,
    val appLockEnabled: Boolean,
    val lockedPackages: List<String>,
    val alertEmailAddress: String,
)

@Serializable
data class DeviceGuardBackupPayload(
    val version: Int = 1,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val settings: BackupSettingsDto,
    val contacts: List<BackupContactDto>,
    val events: List<BackupEventDto>,
    val locations: List<BackupLocationDto>,
)

@Serializable
data class EncryptedEnvelope(
    val algorithm: String = "AES-256-GCM",
    val ivBase64: String,
    val saltBase64: String,
    val ciphertextBase64: String,
)

object CryptoBackupEngine {

    private const val PBKDF2_ITERATIONS = 65_536
    private const val KEY_LENGTH_BITS = 256
    private const val GCM_TAG_BITS = 128

    internal var encodeBase64: (ByteArray) -> String = { bytes ->
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    internal var decodeBase64: (String) -> ByteArray = { text ->
        Base64.decode(text, Base64.NO_WRAP)
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encryptBackup(payload: DeviceGuardBackupPayload, passphrase: String): Result<EncryptedEnvelope> {
        return runCatching {
            require(passphrase.length >= 6) { "Backup passphrase must be at least 6 characters." }
            val plaintext = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val key = deriveAesKey(passphrase, salt)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val ciphertext = cipher.doFinal(plaintext)

            EncryptedEnvelope(
                algorithm = "AES-256-GCM",
                ivBase64 = encodeBase64(iv),
                saltBase64 = encodeBase64(salt),
                ciphertextBase64 = encodeBase64(ciphertext),
            )
        }
    }

    fun decryptBackup(envelope: EncryptedEnvelope, passphrase: String): Result<DeviceGuardBackupPayload> {
        return runCatching {
            require(passphrase.isNotEmpty()) { "Enter backup passphrase to decrypt." }
            val salt = decodeBase64(envelope.saltBase64)
            val iv = decodeBase64(envelope.ivBase64)
            val ciphertext = decodeBase64(envelope.ciphertextBase64)
            val key = deriveAesKey(passphrase, salt)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = cipher.doFinal(ciphertext)
            json.decodeFromString<DeviceGuardBackupPayload>(plaintext.toString(Charsets.UTF_8))
        }
    }

    fun serializeEnvelopeForFile(envelope: EncryptedEnvelope): String = json.encodeToString(envelope)

    fun parseEnvelopeFromFile(raw: String): Result<EncryptedEnvelope> = runCatching {
        json.decodeFromString<EncryptedEnvelope>(raw)
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }
}
