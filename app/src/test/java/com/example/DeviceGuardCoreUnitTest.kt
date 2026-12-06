package com.example

import com.example.data.model.AlertDeliveryStatus
import com.example.data.model.EventCategory
import com.example.data.model.EventSeverity
import com.example.data.remote.EmailAlertDispatcher
import com.example.security.BackupContactDto
import com.example.security.BackupEventDto
import com.example.security.BackupLocationDto
import com.example.security.BackupSettingsDto
import com.example.security.CryptoBackupEngine
import com.example.security.DeviceGuardBackupPayload
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

class DeviceGuardCoreUnitTest {

    private lateinit var originalEncode: (ByteArray) -> String
    private lateinit var originalDecode: (String) -> ByteArray

    @Before
    fun setUp() {
        originalEncode = CryptoBackupEngine.encodeBase64
        originalDecode = CryptoBackupEngine.decodeBase64
        CryptoBackupEngine.encodeBase64 = { Base64.getEncoder().encodeToString(it) }
        CryptoBackupEngine.decodeBase64 = { Base64.getDecoder().decode(it) }
    }

    @After
    fun tearDown() {
        CryptoBackupEngine.encodeBase64 = originalEncode
        CryptoBackupEngine.decodeBase64 = originalDecode
    }

    @Test
    fun `aes256 gcm backup roundtrip preserves all settings and telemetry`() {
        val payload = DeviceGuardBackupPayload(
            createdAtMillis = 1_750_000_000_000L,
            settings = BackupSettingsDto(
                biometricEnabled = true,
                intruderThreshold = 4,
                autoAlarmOnIntruder = true,
                motionSensitivity = 3,
                simGuardArmed = true,
                usbGuardArmed = true,
                alarmOnUntrustedUsb = true,
                batteryGuardArmed = true,
                lowBatteryThreshold = 20,
                alarmOnChargerUnplug = true,
                alarmToneIndex = 2,
                alarmVolumePercent = 85,
                alarmVibrationEnabled = true,
                appLockEnabled = true,
                lockedPackages = listOf("com.whatsapp", "com.android.settings"),
                alertEmailAddress = "security@example.com",
            ),
            contacts = listOf(
                BackupContactDto("Amina", "+15550101", "amina@example.com", "Family")
            ),
            events = listOf(
                BackupEventDto(
                    category = EventCategory.INTRUDER.name,
                    severity = EventSeverity.CRITICAL.name,
                    title = "Intruder Alert",
                    details = "4 failed attempts",
                    latitude = 37.422,
                    longitude = -122.084,
                    timestampMillis = 1_750_000_001_000L,
                )
            ),
            locations = listOf(
                BackupLocationDto(
                    latitude = 37.422,
                    longitude = -122.084,
                    accuracyMeters = 12f,
                    provider = "gps",
                    address = "Mountain View",
                    triggerSource = "EMERGENCY_SOS",
                    timestampMillis = 1_750_000_002_000L,
                )
            ),
        )

        val encrypted = CryptoBackupEngine.encryptBackup(payload, "Str0ngVault!99").getOrThrow()
        assertEquals("AES-256-GCM", encrypted.algorithm)

        val serialized = CryptoBackupEngine.serializeEnvelopeForFile(encrypted)
        val parsed = CryptoBackupEngine.parseEnvelopeFromFile(serialized).getOrThrow()
        val decrypted = CryptoBackupEngine.decryptBackup(parsed, "Str0ngVault!99").getOrThrow()

        assertEquals(payload, decrypted)
        assertTrue(decrypted.settings.alarmOnUntrustedUsb)
        assertTrue(decrypted.settings.alarmOnChargerUnplug)
        assertTrue(decrypted.settings.simGuardArmed)
    }

    @Test
    fun `decrypt with wrong passphrase fails securely`() {
        val payload = DeviceGuardBackupPayload(
            settings = BackupSettingsDto(
                biometricEnabled = false,
                intruderThreshold = 3,
                autoAlarmOnIntruder = true,
                motionSensitivity = 2,
                simGuardArmed = false,
                usbGuardArmed = false,
                alarmOnUntrustedUsb = false,
                batteryGuardArmed = true,
                lowBatteryThreshold = 15,
                alarmOnChargerUnplug = false,
                alarmToneIndex = 0,
                alarmVolumePercent = 90,
                alarmVibrationEnabled = true,
                appLockEnabled = false,
                lockedPackages = emptyList(),
                alertEmailAddress = "",
            ),
            contacts = emptyList(),
            events = emptyList(),
            locations = emptyList(),
        )
        val encrypted = CryptoBackupEngine.encryptBackup(payload, "correct-pass-123").getOrThrow()
        val wrongResult = CryptoBackupEngine.decryptBackup(encrypted, "wrong-pass-123")
        assertTrue(wrongResult.isFailure)
    }

    @Test
    fun `encrypt rejects short passphrase and invalid vault json`() {
        val payload = DeviceGuardBackupPayload(
            settings = BackupSettingsDto(
                biometricEnabled = false,
                intruderThreshold = 3,
                autoAlarmOnIntruder = false,
                motionSensitivity = 1,
                simGuardArmed = false,
                usbGuardArmed = false,
                batteryGuardArmed = false,
                lowBatteryThreshold = 10,
                alarmToneIndex = 0,
                alarmVolumePercent = 50,
                alarmVibrationEnabled = false,
                appLockEnabled = false,
                lockedPackages = emptyList(),
                alertEmailAddress = "",
            ),
            contacts = emptyList(),
            events = emptyList(),
            locations = emptyList(),
        )
        assertTrue(CryptoBackupEngine.encryptBackup(payload, "12345").isFailure)
        assertTrue(CryptoBackupEngine.parseEnvelopeFromFile("{not-valid-vault").isFailure)
    }

    @Test
    fun `email alert webhook validator enforces https and blocks ssrf hosts`() {
        val dispatcher = EmailAlertDispatcher()
        assertTrue(dispatcher.validateHttpsWebhookUrl("").isSuccess)
        assertTrue(dispatcher.validateHttpsWebhookUrl("https://hooks.deviceguard.app/alert").isSuccess)

        assertTrue(dispatcher.validateHttpsWebhookUrl("http://hooks.deviceguard.app/alert").isFailure)
        assertTrue(dispatcher.validateHttpsWebhookUrl("https://localhost/alert").isFailure)
        assertTrue(dispatcher.validateHttpsWebhookUrl("https://127.0.0.1/alert").isFailure)
        assertTrue(dispatcher.validateHttpsWebhookUrl("https://10.0.0.5/alert").isFailure)
        assertTrue(dispatcher.validateHttpsWebhookUrl("https://192.168.1.10/alert").isFailure)
        assertTrue(dispatcher.validateHttpsWebhookUrl("https://169.254.169.254/latest").isFailure)
    }

    @Test
    fun `firestore model enum parsers map known values and safe fallbacks`() {
        assertEquals(EventCategory.INTRUDER, EventCategory.fromRaw("INTRUDER"))
        assertEquals(EventCategory.SOS, EventCategory.fromRaw("SOS"))
        assertEquals(EventCategory.SYSTEM, EventCategory.fromRaw("UNKNOWN_CAT"))

        assertEquals(EventSeverity.CRITICAL, EventSeverity.fromRaw("CRITICAL"))
        assertEquals(EventSeverity.INFO, EventSeverity.fromRaw(null))

        assertEquals(AlertDeliveryStatus.DISPATCHED, AlertDeliveryStatus.fromRaw("DISPATCHED"))
        assertEquals(AlertDeliveryStatus.QUEUED_IN_CLOUD, AlertDeliveryStatus.fromRaw("BOGUS"))
    }
}
