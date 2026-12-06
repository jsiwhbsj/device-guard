package com.example.data.local

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private val Context.deviceGuardPrefs by preferencesDataStore(name = "device_guard_secure_prefs")

data class DeviceGuardSettings(
    val pinConfigured: Boolean = false,
    val pinLength: Int = 4,
    val biometricEnabled: Boolean = false,
    val permissionsOnboardingDone: Boolean = false,
    val intruderThreshold: Int = 3,
    val autoAlarmOnIntruder: Boolean = true,
    val failedPinAttempts: Int = 0,
    val motionGuardArmed: Boolean = false,
    val motionSensitivity: Int = 2, // 1=Low, 2=Medium, 3=High
    val simGuardArmed: Boolean = false,
    val trustedSimFingerprint: String = "",
    val trustedSimCarrier: String = "",
    val usbGuardArmed: Boolean = false,
    val alarmOnUntrustedUsb: Boolean = false,
    val batteryGuardArmed: Boolean = true,
    val lowBatteryThreshold: Int = 15,
    val alarmOnChargerUnplug: Boolean = false,
    val lastLowBatteryAlertTime: Long = 0L,
    val alarmToneIndex: Int = 0,
    val alarmVolumePercent: Int = 90,
    val alarmVibrationEnabled: Boolean = true,
    val appLockEnabled: Boolean = false,
    val appLockTimeoutSeconds: Int = 0,
    val lockedPackages: Set<String> = emptySet(),
    val emailAlertsEnabled: Boolean = true,
    val alertEmailAddress: String = "",
    val emailWebhookUrl: String = "",
    val liveTrackingEnabled: Boolean = false,
    val darkThemeEnabled: Boolean = true,
    val supportGmail: String = "",
)

class SecurePreferencesManager(private val context: Context) {

    private object Keys {
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val PIN_LENGTH = intPreferencesKey("pin_length")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val PERMISSIONS_ONBOARDING_DONE = booleanPreferencesKey("permissions_onboarding_done")
        val INTRUDER_THRESHOLD = intPreferencesKey("intruder_threshold")
        val AUTO_ALARM_ON_INTRUDER = booleanPreferencesKey("auto_alarm_on_intruder")
        val FAILED_PIN_ATTEMPTS = intPreferencesKey("failed_pin_attempts")
        val MOTION_GUARD_ARMED = booleanPreferencesKey("motion_guard_armed")
        val MOTION_SENSITIVITY = intPreferencesKey("motion_sensitivity")
        val SIM_GUARD_ARMED = booleanPreferencesKey("sim_guard_armed")
        val TRUSTED_SIM_FINGERPRINT = stringPreferencesKey("trusted_sim_fingerprint")
        val TRUSTED_SIM_CARRIER = stringPreferencesKey("trusted_sim_carrier")
        val USB_GUARD_ARMED = booleanPreferencesKey("usb_guard_armed")
        val ALARM_ON_UNTRUSTED_USB = booleanPreferencesKey("alarm_on_untrusted_usb")
        val BATTERY_GUARD_ARMED = booleanPreferencesKey("battery_guard_armed")
        val LOW_BATTERY_THRESHOLD = intPreferencesKey("low_battery_threshold")
        val ALARM_ON_CHARGER_UNPLUG = booleanPreferencesKey("alarm_on_charger_unplug")
        val LAST_LOW_BATTERY_ALERT_TIME = longPreferencesKey("last_low_battery_alert_time")
        val ALARM_TONE_INDEX = intPreferencesKey("alarm_tone_index")
        val ALARM_VOLUME_PERCENT = intPreferencesKey("alarm_volume_percent")
        val ALARM_VIBRATION_ENABLED = booleanPreferencesKey("alarm_vibration_enabled")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val APP_LOCK_TIMEOUT_SECONDS = intPreferencesKey("app_lock_timeout_seconds")
        val LOCKED_PACKAGES = stringSetPreferencesKey("locked_packages")
        val EMAIL_ALERTS_ENABLED = booleanPreferencesKey("email_alerts_enabled")
        val ALERT_EMAIL_ADDRESS = stringPreferencesKey("alert_email_address")
        val EMAIL_WEBHOOK_URL = stringPreferencesKey("email_webhook_url")
        val LIVE_TRACKING_ENABLED = booleanPreferencesKey("live_tracking_enabled")
        val DARK_THEME_ENABLED = booleanPreferencesKey("dark_theme_enabled")
        val SUPPORT_GMAIL = stringPreferencesKey("support_gmail")
    }

    val settingsFlow: Flow<DeviceGuardSettings> = context.deviceGuardPrefs.data.map { prefs ->
        mapPrefs(prefs)
    }

    suspend fun getSettings(): DeviceGuardSettings = settingsFlow.first()

    private fun mapPrefs(prefs: Preferences): DeviceGuardSettings {
        val pinHash = prefs[Keys.PIN_HASH].orEmpty()
        return DeviceGuardSettings(
            pinConfigured = pinHash.isNotEmpty(),
            pinLength = prefs[Keys.PIN_LENGTH] ?: 4,
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
            permissionsOnboardingDone = prefs[Keys.PERMISSIONS_ONBOARDING_DONE] ?: false,
            intruderThreshold = prefs[Keys.INTRUDER_THRESHOLD] ?: 3,
            autoAlarmOnIntruder = prefs[Keys.AUTO_ALARM_ON_INTRUDER] ?: true,
            failedPinAttempts = prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0,
            motionGuardArmed = prefs[Keys.MOTION_GUARD_ARMED] ?: false,
            motionSensitivity = prefs[Keys.MOTION_SENSITIVITY] ?: 2,
            simGuardArmed = prefs[Keys.SIM_GUARD_ARMED] ?: false,
            trustedSimFingerprint = prefs[Keys.TRUSTED_SIM_FINGERPRINT].orEmpty(),
            trustedSimCarrier = prefs[Keys.TRUSTED_SIM_CARRIER].orEmpty(),
            usbGuardArmed = prefs[Keys.USB_GUARD_ARMED] ?: false,
            alarmOnUntrustedUsb = prefs[Keys.ALARM_ON_UNTRUSTED_USB] ?: false,
            batteryGuardArmed = prefs[Keys.BATTERY_GUARD_ARMED] ?: true,
            lowBatteryThreshold = prefs[Keys.LOW_BATTERY_THRESHOLD] ?: 15,
            alarmOnChargerUnplug = prefs[Keys.ALARM_ON_CHARGER_UNPLUG] ?: false,
            lastLowBatteryAlertTime = prefs[Keys.LAST_LOW_BATTERY_ALERT_TIME] ?: 0L,
            alarmToneIndex = prefs[Keys.ALARM_TONE_INDEX] ?: 0,
            alarmVolumePercent = prefs[Keys.ALARM_VOLUME_PERCENT] ?: 90,
            alarmVibrationEnabled = prefs[Keys.ALARM_VIBRATION_ENABLED] ?: true,
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            appLockTimeoutSeconds = prefs[Keys.APP_LOCK_TIMEOUT_SECONDS] ?: 0,
            lockedPackages = prefs[Keys.LOCKED_PACKAGES] ?: emptySet(),
            emailAlertsEnabled = prefs[Keys.EMAIL_ALERTS_ENABLED] ?: true,
            alertEmailAddress = prefs[Keys.ALERT_EMAIL_ADDRESS].orEmpty(),
            emailWebhookUrl = prefs[Keys.EMAIL_WEBHOOK_URL].orEmpty(),
            liveTrackingEnabled = prefs[Keys.LIVE_TRACKING_ENABLED] ?: false,
            darkThemeEnabled = prefs[Keys.DARK_THEME_ENABLED] ?: true,
            supportGmail = prefs[Keys.SUPPORT_GMAIL].orEmpty(),
        )
    }

    suspend fun savePin(pin: String) {
        require(pin.length == 4 || pin.length == 6) { "PIN must be 4 or 6 digits." }
        require(pin.all { it.isDigit() }) { "PIN must contain digits only." }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = pbkdf2Pin(pin, salt)
        context.deviceGuardPrefs.edit { prefs ->
            prefs[Keys.PIN_SALT] = Base64.encodeToString(salt, Base64.NO_WRAP)
            prefs[Keys.PIN_HASH] = Base64.encodeToString(hash, Base64.NO_WRAP)
            prefs[Keys.PIN_LENGTH] = pin.length
            prefs[Keys.FAILED_PIN_ATTEMPTS] = 0
        }
    }

    suspend fun verifyPin(pin: String): Boolean {
        val prefs = context.deviceGuardPrefs.data.first()
        val saltB64 = prefs[Keys.PIN_SALT] ?: return false
        val hashB64 = prefs[Keys.PIN_HASH] ?: return false
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expectedHash = Base64.decode(hashB64, Base64.NO_WRAP)
        val candidateHash = pbkdf2Pin(pin, salt)
        return MessageDigest.isEqual(expectedHash, candidateHash)
    }

    suspend fun recordFailedPinAttempt(): Int {
        var newCount = 0
        context.deviceGuardPrefs.edit { prefs ->
            newCount = (prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0) + 1
            prefs[Keys.FAILED_PIN_ATTEMPTS] = newCount
        }
        return newCount
    }

    suspend fun resetFailedPinAttempts() {
        context.deviceGuardPrefs.edit { prefs ->
            prefs[Keys.FAILED_PIN_ATTEMPTS] = 0
        }
    }

    suspend fun setPermissionsOnboardingDone(done: Boolean) {
        context.deviceGuardPrefs.edit { it[Keys.PERMISSIONS_ONBOARDING_DONE] = done }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.deviceGuardPrefs.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setIntruderSettings(threshold: Int, autoAlarm: Boolean) {
        context.deviceGuardPrefs.edit {
            it[Keys.INTRUDER_THRESHOLD] = threshold.coerceIn(1, 10)
            it[Keys.AUTO_ALARM_ON_INTRUDER] = autoAlarm
        }
    }

    suspend fun setMotionGuard(armed: Boolean, sensitivity: Int) {
        context.deviceGuardPrefs.edit {
            it[Keys.MOTION_GUARD_ARMED] = armed
            it[Keys.MOTION_SENSITIVITY] = sensitivity.coerceIn(1, 3)
        }
    }

    suspend fun setSimGuard(armed: Boolean, fingerprint: String, carrier: String) {
        context.deviceGuardPrefs.edit {
            it[Keys.SIM_GUARD_ARMED] = armed
            if (fingerprint.isNotEmpty()) it[Keys.TRUSTED_SIM_FINGERPRINT] = fingerprint
            if (carrier.isNotEmpty()) it[Keys.TRUSTED_SIM_CARRIER] = carrier
        }
    }

    suspend fun setUsbGuard(armed: Boolean, alarmOnUntrusted: Boolean) {
        context.deviceGuardPrefs.edit {
            it[Keys.USB_GUARD_ARMED] = armed
            it[Keys.ALARM_ON_UNTRUSTED_USB] = alarmOnUntrusted
        }
    }

    suspend fun setBatteryGuard(armed: Boolean, thresholdPercent: Int, alarmOnUnplug: Boolean) {
        context.deviceGuardPrefs.edit {
            it[Keys.BATTERY_GUARD_ARMED] = armed
            it[Keys.LOW_BATTERY_THRESHOLD] = thresholdPercent.coerceIn(5, 50)
            it[Keys.ALARM_ON_CHARGER_UNPLUG] = alarmOnUnplug
        }
    }

    suspend fun markLowBatteryAlertSent(timestampMillis: Long) {
        context.deviceGuardPrefs.edit {
            it[Keys.LAST_LOW_BATTERY_ALERT_TIME] = timestampMillis
        }
    }

    suspend fun setAlarmConfig(toneIndex: Int, volumePercent: Int, vibrationEnabled: Boolean) {
        context.deviceGuardPrefs.edit {
            it[Keys.ALARM_TONE_INDEX] = toneIndex.coerceIn(0, 2)
            it[Keys.ALARM_VOLUME_PERCENT] = volumePercent.coerceIn(10, 100)
            it[Keys.ALARM_VIBRATION_ENABLED] = vibrationEnabled
        }
    }

    suspend fun setAppLockSettings(enabled: Boolean, timeoutSeconds: Int) {
        context.deviceGuardPrefs.edit {
            it[Keys.APP_LOCK_ENABLED] = enabled
            it[Keys.APP_LOCK_TIMEOUT_SECONDS] = timeoutSeconds
        }
    }

    suspend fun toggleLockedPackage(packageName: String) {
        context.deviceGuardPrefs.edit { prefs ->
            val current = prefs[Keys.LOCKED_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            if (current.contains(packageName)) current.remove(packageName) else current.add(packageName)
            prefs[Keys.LOCKED_PACKAGES] = current
        }
    }

    suspend fun setLockedPackages(packages: Set<String>) {
        context.deviceGuardPrefs.edit { it[Keys.LOCKED_PACKAGES] = packages }
    }

    suspend fun setEmailAlertSettings(enabled: Boolean, recipientEmail: String, webhookUrl: String) {
        context.deviceGuardPrefs.edit {
            it[Keys.EMAIL_ALERTS_ENABLED] = enabled
            it[Keys.ALERT_EMAIL_ADDRESS] = recipientEmail.trim()
            it[Keys.EMAIL_WEBHOOK_URL] = webhookUrl.trim()
        }
    }

    suspend fun setLiveTrackingEnabled(enabled: Boolean) {
        context.deviceGuardPrefs.edit { it[Keys.LIVE_TRACKING_ENABLED] = enabled }
    }

    suspend fun setDarkThemeEnabled(enabled: Boolean) {
        context.deviceGuardPrefs.edit { it[Keys.DARK_THEME_ENABLED] = enabled }
    }

    suspend fun setSupportGmail(gmail: String) {
        context.deviceGuardPrefs.edit { it[Keys.SUPPORT_GMAIL] = gmail.trim() }
    }

    private fun pbkdf2Pin(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 30_000, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded
    }
}
