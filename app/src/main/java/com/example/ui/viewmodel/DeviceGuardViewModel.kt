package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.DeviceGuardSettings
import com.example.data.local.LocalEmergencyContactEntity
import com.example.data.local.LocalLocationEntity
import com.example.data.local.LocalSecurityEventEntity
import com.example.data.model.AlertDeliveryStatus
import com.example.data.model.EmailAlertRecord
import com.example.data.model.EmergencyContact
import com.example.data.model.EncryptedBackup
import com.example.data.model.EventCategory
import com.example.data.model.EventSeverity
import com.example.data.model.LocationRecord
import com.example.data.model.SecurityEvent
import com.example.data.model.UserSecurityProfile
import com.example.security.BackupContactDto
import com.example.security.BackupEventDto
import com.example.security.BackupLocationDto
import com.example.security.BackupSettingsDto
import com.example.security.BatteryTelemetry
import com.example.security.CryptoBackupEngine
import com.example.security.DeviceGuardBackupPayload
import com.example.security.EncryptedEnvelope
import com.example.security.GpsFix
import com.example.security.InstalledAppItem
import com.example.security.MotionSample
import com.example.security.NotificationHelper
import com.example.security.SecurityMonitorService
import com.example.security.SimTelemetry
import com.example.security.UsbTelemetry
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class HardwareSnapshot(
    val battery: BatteryTelemetry = BatteryTelemetry(),
    val sim: SimTelemetry = SimTelemetry(),
    val usb: UsbTelemetry = UsbTelemetry(),
    val isDeviceAdminActive: Boolean = false,
    val canBiometric: Boolean = false,
    val hasUsageAccess: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val hasLocationPermission: Boolean = false,
)

class DeviceGuardViewModel(
    private val container: AppContainer,
    private val currentUserId: String,
    private val appContext: Context,
) : ViewModel() {

    private val repo = container.repository
    private val prefs = container.preferences
    private val localDb = container.localDatabase

    val settings: StateFlow<DeviceGuardSettings> = prefs.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DeviceGuardSettings())

    val isAlarmActive: StateFlow<Boolean> = container.alarmEngine.isAlarmActive
    val alarmReason: StateFlow<String> = container.alarmEngine.activeReason

    val profileState: StateFlow<UiState<UserSecurityProfile?>> =
        repo.observeProfile(currentUserId).toUiState("Failed to load profile")

    val cloudEventsState: StateFlow<UiState<List<SecurityEvent>>> =
        repo.observeSecurityEvents(currentUserId).toUiState("Failed to load security events")

    val cloudLocationsState: StateFlow<UiState<List<LocationRecord>>> =
        repo.observeLocationHistory(currentUserId).toUiState("Failed to load location history")

    val cloudContactsState: StateFlow<UiState<List<EmergencyContact>>> =
        repo.observeEmergencyContacts(currentUserId).toUiState("Failed to load emergency contacts")

    val emailAlertsState: StateFlow<UiState<List<EmailAlertRecord>>> =
        repo.observeEmailAlerts(currentUserId).toUiState("Failed to load email alerts")

    val backupsState: StateFlow<UiState<List<EncryptedBackup>>> =
        repo.observeEncryptedBackups(currentUserId).toUiState("Failed to load backups")

    val localEvents: StateFlow<List<LocalSecurityEventEntity>> =
        localDb.securityEventDao().observeAllEvents()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val intruderSelfies: StateFlow<List<LocalSecurityEventEntity>> =
        localDb.securityEventDao().observeIntruderSelfies()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val localLocations: StateFlow<List<LocalLocationEntity>> =
        localDb.locationDao().observeLocations()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val localContacts: StateFlow<List<LocalEmergencyContactEntity>> =
        localDb.emergencyContactDao().observeContacts()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val motionSample: StateFlow<MotionSample> = container.telemetryMonitor.observeMotionSamples()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), MotionSample())

    private val _hardware = MutableStateFlow(HardwareSnapshot())
    val hardware: StateFlow<HardwareSnapshot> = _hardware.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppItem>> = _installedApps.asStateFlow()

    private val _lastGpsFix = MutableStateFlow<GpsFix?>(null)
    val lastGpsFix: StateFlow<GpsFix?> = _lastGpsFix.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    init {
        viewModelScope.launch {
            val user = Firebase.auth.currentUser
            val s = prefs.getSettings()
            if (user != null) {
                repo.ensureUserProfile(
                    email = user.email.orEmpty(),
                    displayName = user.displayName.orEmpty(),
                    pinConfigured = s.pinConfigured,
                    pinLength = s.pinLength
                )
                if (s.alertEmailAddress.isBlank() && !user.email.isNullOrBlank()) {
                    prefs.setEmailAlertSettings(s.emailAlertsEnabled, user.email!!, s.emailWebhookUrl)
                }
            }
            refreshHardwareSnapshot()
            loadInstalledApps()
        }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun showMessage(msg: String) {
        _statusBanner.value = msg
    }

    fun refreshHardwareSnapshot() {
        val tm = container.telemetryMonitor
        _hardware.value = HardwareSnapshot(
            battery = tm.readBatteryTelemetry(),
            sim = tm.readSimTelemetry(),
            usb = tm.readUsbTelemetry(),
            isDeviceAdminActive = tm.isDeviceAdminActive(),
            canBiometric = tm.canUseBiometrics(),
            hasUsageAccess = tm.hasUsageAccessPermission(),
            hasCameraPermission = container.intruderCameraEngine.hasCameraPermission(),
            hasLocationPermission = container.locationEngine.hasLocationPermission(),
        )
    }

    fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            _installedApps.value = container.telemetryMonitor.getLaunchableApps()
        }
    }

    fun markPermissionsOnboardingDone() {
        viewModelScope.launch {
            prefs.setPermissionsOnboardingDone(true)
            refreshHardwareSnapshot()
        }
    }

    fun saveSecurityPin(pin: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            prefs.savePin(pin)
            repo.updateProfileFields(mapOf("pinConfigured" to true, "pinLength" to pin.length))
            container.recordSecurityEvent(
                category = EventCategory.PIN_AUTH,
                severity = EventSeverity.INFO,
                title = "Security PIN Updated",
                details = "${pin.length}-digit salted security PIN configured."
            )
            container.markAppUnlocked()
            _statusBanner.value = "${pin.length}-digit Security PIN saved."
            onDone()
        }
    }

    suspend fun verifyPinOnly(pin: String): Boolean = prefs.verifyPin(pin)

    fun resetFailedAttemptsOnBiometric() {
        viewModelScope.launch {
            prefs.resetFailedPinAttempts()
            container.markAppUnlocked()
        }
    }

    fun handleUnlockAttempt(
        pin: String,
        lifecycleOwner: LifecycleOwner,
        onUnlocked: () -> Unit,
        onFailed: (Int) -> Unit,
    ) {
        viewModelScope.launch {
            if (prefs.verifyPin(pin)) {
                prefs.resetFailedPinAttempts()
                container.markAppUnlocked()
                onUnlocked()
            } else {
                val fails = prefs.recordFailedPinAttempt()
                val s = prefs.getSettings()
                onFailed(fails)
                if (fails >= s.intruderThreshold) {
                    val photo = container.intruderCameraEngine.captureIntruderSelfie(lifecycleOwner).getOrNull()
                    val fix = if (container.locationEngine.hasLocationPermission()) {
                        container.locationEngine.fetchCurrentLocation().getOrNull()
                    } else null
                    container.recordSecurityEvent(
                        category = EventCategory.INTRUDER,
                        severity = EventSeverity.CRITICAL,
                        title = "Intruder Alert ($fails Failed PINs)",
                        details = buildString {
                            append("Failed PIN threshold (${s.intruderThreshold}) reached.")
                            if (photo != null) append(" Front-camera photo captured.")
                            if (fix != null) append(" GPS: %.5f, %.5f".format(fix.latitude, fix.longitude))
                        },
                        photoPath = photo?.absolutePath,
                        latitude = fix?.latitude,
                        longitude = fix?.longitude,
                        alsoEmailAlert = true
                    )
                    if (s.autoAlarmOnIntruder) {
                        container.alarmEngine.startAlarm(
                            reason = "Intruder Alert ($fails failed attempts)",
                            toneIndex = s.alarmToneIndex,
                            volumePercent = s.alarmVolumePercent,
                            enableVibration = s.alarmVibrationEnabled
                        )
                    }
                    NotificationHelper.postSecurityAlert(
                        appContext,
                        "Intruder Detected",
                        "$fails failed PIN attempts recorded."
                    )
                } else {
                    container.recordSecurityEvent(
                        category = EventCategory.PIN_AUTH,
                        severity = EventSeverity.WARNING,
                        title = "Failed PIN Attempt #$fails",
                        details = "Incorrect security PIN entered on Device Guard."
                    )
                }
            }
        }
    }

    fun captureTestIntruderSelfie(lifecycleOwner: LifecycleOwner) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = container.intruderCameraEngine.captureIntruderSelfie(lifecycleOwner)
            res.onSuccess { file ->
                container.recordSecurityEvent(
                    category = EventCategory.INTRUDER,
                    severity = EventSeverity.INFO,
                    title = "Intruder Camera Test Capture",
                    details = "Front-camera verification photo saved locally.",
                    photoPath = file.absolutePath
                )
                _statusBanner.value = "Intruder selfie captured and saved."
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Camera capture failed."
            }
            _isBusy.value = false
        }
    }

    fun captureGpsLocation(triggerSource: String = "MANUAL_CHECK") {
        viewModelScope.launch {
            _isBusy.value = true
            val res = container.locationEngine.fetchCurrentLocation()
            res.onSuccess { fix ->
                _lastGpsFix.value = fix
                container.syncLocationIfAuthenticated(fix, triggerSource)
                _statusBanner.value = "GPS fix acquired (±${fix.accuracyMeters.toInt()}m)."
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Unable to obtain GPS fix."
            }
            _isBusy.value = false
        }
    }

    fun setLiveTracking(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setLiveTrackingEnabled(enabled)
            syncMonitorService()
            _statusBanner.value = if (enabled) "Live GPS tracking enabled." else "Live GPS tracking paused."
        }
    }

    fun triggerAlarm(reason: String) {
        viewModelScope.launch {
            val s = prefs.getSettings()
            container.alarmEngine.startAlarm(
                reason = reason,
                toneIndex = s.alarmToneIndex,
                volumePercent = s.alarmVolumePercent,
                enableVibration = s.alarmVibrationEnabled
            )
            container.recordSecurityEvent(
                category = EventCategory.SYSTEM,
                severity = EventSeverity.WARNING,
                title = "Security Alarm Activated",
                details = reason
            )
        }
    }

    fun stopAlarm() {
        container.alarmEngine.stopAlarm()
    }

    fun updateAlarmConfig(toneIndex: Int, volumePercent: Int, vibrationEnabled: Boolean) {
        viewModelScope.launch {
            prefs.setAlarmConfig(toneIndex, volumePercent, vibrationEnabled)
        }
    }

    fun setMotionGuard(armed: Boolean, sensitivity: Int) {
        viewModelScope.launch {
            prefs.setMotionGuard(armed, sensitivity)
            repo.updateProfileFields(mapOf("motionGuardArmed" to armed))
            syncMonitorService()
            container.recordSecurityEvent(
                category = EventCategory.MOTION,
                severity = EventSeverity.INFO,
                title = if (armed) "Motion Theft Guard Armed" else "Motion Theft Guard Disarmed",
                details = "Sensitivity level: $sensitivity"
            )
        }
    }

    fun armSimProtection(armed: Boolean) {
        viewModelScope.launch {
            val sim = container.telemetryMonitor.readSimTelemetry()
            prefs.setSimGuard(armed, sim.fingerprint, sim.carrierName)
            repo.updateProfileFields(mapOf("simGuardArmed" to armed))
            refreshHardwareSnapshot()
            container.recordSecurityEvent(
                category = EventCategory.SIM,
                severity = EventSeverity.INFO,
                title = if (armed) "SIM Protection Armed" else "SIM Protection Disarmed",
                details = "Baseline carrier: ${sim.carrierName} [${sim.simStateLabel}] (FP: ${sim.fingerprint})"
            )
            _statusBanner.value = if (armed) "SIM baseline locked (${sim.carrierName})." else "SIM Protection disarmed."
        }
    }

    fun verifySimIntegrityNow() {
        viewModelScope.launch {
            refreshHardwareSnapshot()
            val s = prefs.getSettings()
            val sim = _hardware.value.sim
            if (s.trustedSimFingerprint.isNotEmpty() && sim.fingerprint != s.trustedSimFingerprint) {
                val msg = "SIM mismatch! Expected ${s.trustedSimCarrier}, detected ${sim.carrierName} [${sim.simStateLabel}]."
                container.recordSecurityEvent(
                    category = EventCategory.SIM,
                    severity = EventSeverity.CRITICAL,
                    title = "SIM Change Detected",
                    details = msg,
                    alsoEmailAlert = true
                )
                NotificationHelper.postSecurityAlert(appContext, "SIM Change Detected", msg)
                _statusBanner.value = msg
            } else {
                _statusBanner.value = "SIM integrity verified: ${sim.carrierName} (${sim.simStateLabel})."
            }
        }
    }

    fun setUsbGuard(armed: Boolean, alarmOnUntrusted: Boolean) {
        viewModelScope.launch {
            prefs.setUsbGuard(armed, alarmOnUntrusted)
            repo.updateProfileFields(mapOf("usbGuardArmed" to armed))
            refreshHardwareSnapshot()
            container.recordSecurityEvent(
                category = EventCategory.USB,
                severity = EventSeverity.INFO,
                title = if (armed) "USB Guard Enabled" else "USB Guard Disabled",
                details = "Alarm on untrusted USB: $alarmOnUntrusted"
            )
        }
    }

    fun setBatteryGuard(armed: Boolean, thresholdPercent: Int, alarmOnUnplug: Boolean) {
        viewModelScope.launch {
            prefs.setBatteryGuard(armed, thresholdPercent, alarmOnUnplug)
            repo.updateProfileFields(
                mapOf("batteryGuardArmed" to armed, "lowBatteryThreshold" to thresholdPercent)
            )
            refreshHardwareSnapshot()
        }
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setBiometricEnabled(enabled)
            repo.updateProfileFields(mapOf("biometricEnabled" to enabled))
        }
    }

    fun setIntruderSettings(threshold: Int, autoAlarm: Boolean) {
        viewModelScope.launch {
            prefs.setIntruderSettings(threshold, autoAlarm)
            repo.updateProfileFields(
                mapOf("intruderThreshold" to threshold, "autoAlarmOnIntruder" to autoAlarm)
            )
        }
    }

    fun setAppLockSettings(enabled: Boolean, timeoutSeconds: Int) {
        viewModelScope.launch {
            prefs.setAppLockSettings(enabled, timeoutSeconds)
            repo.updateProfileFields(mapOf("appLockEnabled" to enabled))
            syncMonitorService()
        }
    }

    fun toggleLockedPackage(packageName: String) {
        viewModelScope.launch {
            prefs.toggleLockedPackage(packageName)
        }
    }

    fun setDarkThemeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setDarkThemeEnabled(enabled)
        }
    }

    fun setSupportGmail(gmail: String) {
        viewModelScope.launch {
            val cleaned = gmail.trim()
            if (cleaned.isNotEmpty() && !android.util.Patterns.EMAIL_ADDRESS.matcher(cleaned).matches()) {
                _statusBanner.value = "Enter a valid Gmail address."
                return@launch
            }
            prefs.setSupportGmail(cleaned)
            _statusBanner.value = if (cleaned.isEmpty()) "Support email cleared." else "Support Gmail saved."
        }
    }

    fun saveEmailSettings(enabled: Boolean, recipient: String, webhookUrl: String) {
        viewModelScope.launch {
            val validation = container.emailDispatcher.validateHttpsWebhookUrl(webhookUrl)
            if (validation.isFailure) {
                _statusBanner.value = validation.exceptionOrNull()?.message ?: "Invalid webhook URL."
                return@launch
            }
            prefs.setEmailAlertSettings(enabled, recipient, webhookUrl)
            repo.updateProfileFields(mapOf("alertEmail" to recipient.trim().take(200)))
            _statusBanner.value = "Email alert settings saved."
        }
    }

    fun sendTestEmailAlert() {
        viewModelScope.launch {
            _isBusy.value = true
            val s = prefs.getSettings()
            val recipient = s.alertEmailAddress.ifBlank { Firebase.auth.currentUser?.email.orEmpty() }
            if (recipient.isBlank()) {
                _statusBanner.value = "Enter a recipient email address first."
                _isBusy.value = false
                return@launch
            }
            val status = container.emailDispatcher.dispatchSecurityEmail(
                webhookUrl = s.emailWebhookUrl,
                recipientEmail = recipient,
                subject = "[Device Guard] Security Alert Verification",
                body = "This is a live security notification verification from Device Guard.",
                eventCategory = EventCategory.SYSTEM.name
            )
            repo.saveEmailAlert(
                recipientEmail = recipient,
                subject = "[Device Guard] Security Alert Verification",
                body = "This is a live security notification verification from Device Guard.",
                eventCategory = EventCategory.SYSTEM.name,
                deliveryStatus = status.name
            )
            _statusBanner.value = when (status) {
                AlertDeliveryStatus.DISPATCHED -> "Alert dispatched via HTTPS backend to $recipient."
                AlertDeliveryStatus.QUEUED_IN_CLOUD -> "Alert logged in Cloud Firestore (configure HTTPS relay for SMTP delivery)."
                AlertDeliveryStatus.FAILED -> "Webhook delivery failed; alert logged in Firestore."
                AlertDeliveryStatus.LOCAL_INTENT -> "Opened email composer."
            }
            _isBusy.value = false
        }
    }

    fun addEmergencyContact(name: String, phone: String, email: String?, relationship: String) {
        viewModelScope.launch {
            localDb.emergencyContactDao().insertContact(
                LocalEmergencyContactEntity(
                    name = name.trim(),
                    phone = phone.trim(),
                    email = email?.trim()?.takeIf { it.isNotEmpty() },
                    relationship = relationship.trim().ifBlank { "Trusted" }
                )
            )
            val res = repo.addEmergencyContact(name, phone, email, relationship)
            res.onSuccess {
                _statusBanner.value = "Emergency contact $name added."
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Saved locally; cloud sync pending."
            }
        }
    }

    fun deleteEmergencyContact(cloudId: String, phone: String) {
        viewModelScope.launch {
            val allLocal = localDb.emergencyContactDao().getAllContactsOnce()
            allLocal.filter { it.phone == phone }.forEach {
                localDb.emergencyContactDao().deleteById(it.localId)
            }
            if (cloudId.isNotBlank()) {
                repo.deleteEmergencyContact(cloudId)
            }
        }
    }

    fun triggerEmergencySos(loudAlarm: Boolean, onSosPrepared: (String) -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            val fix = if (container.locationEngine.hasLocationPermission()) {
                container.locationEngine.fetchCurrentLocation().getOrNull()
            } else null
            if (fix != null) {
                _lastGpsFix.value = fix
                container.syncLocationIfAuthenticated(fix, "EMERGENCY_SOS")
            }

            val locLine = if (fix != null) {
                "Location: https://maps.google.com/?q=${fix.latitude},${fix.longitude} (±${fix.accuracyMeters.toInt()}m)"
            } else {
                "Location unavailable (GPS disabled or permission missing)."
            }
            val sosMsg = "EMERGENCY SOS from Device Guard! I need immediate assistance. $locLine"

            container.recordSecurityEvent(
                category = EventCategory.SOS,
                severity = EventSeverity.CRITICAL,
                title = "Emergency SOS Triggered",
                details = sosMsg,
                latitude = fix?.latitude,
                longitude = fix?.longitude,
                alsoEmailAlert = true
            )
            NotificationHelper.postSecurityAlert(appContext, "EMERGENCY SOS TRIGGERED", sosMsg)

            if (loudAlarm) {
                val s = prefs.getSettings()
                container.alarmEngine.startAlarm(
                    reason = "Emergency SOS Beacon",
                    toneIndex = s.alarmToneIndex,
                    volumePercent = 100,
                    enableVibration = true
                )
            }
            _isBusy.value = false
            onSosPrepared(sosMsg)
        }
    }

    fun createCloudEncryptedBackup(label: String, passphrase: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val payload = buildBackupPayload()
            val encrypted = CryptoBackupEngine.encryptBackup(payload, passphrase)
            encrypted.onSuccess { env ->
                val count = payload.contacts.size + payload.events.size + payload.locations.size
                val res = repo.saveEncryptedBackup(
                    label = label.ifBlank { "Device Guard Vault" },
                    ciphertextBase64 = env.ciphertextBase64,
                    ivBase64 = env.ivBase64,
                    saltBase64 = env.saltBase64,
                    algorithm = env.algorithm,
                    itemCount = count
                )
                res.onSuccess {
                    container.recordSecurityEvent(
                        category = EventCategory.BACKUP,
                        severity = EventSeverity.INFO,
                        title = "Encrypted Cloud Backup Created",
                        details = "AES-256-GCM vault '$label' ($count records) uploaded to Firestore."
                    )
                    _statusBanner.value = "Encrypted backup saved to cloud ($count records)."
                }.onFailure { err ->
                    _statusBanner.value = err.message ?: "Cloud backup upload failed."
                }
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Encryption failed."
            }
            _isBusy.value = false
        }
    }

    fun exportEncryptedBackupToUri(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val payload = buildBackupPayload()
            val encrypted = CryptoBackupEngine.encryptBackup(payload, passphrase)
            encrypted.onSuccess { env ->
                val serialized = CryptoBackupEngine.serializeEnvelopeForFile(env)
                val writeRes = withContext(Dispatchers.IO) {
                    runCatching {
                        appContext.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(serialized.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot write to selected file.")
                    }
                }
                writeRes.onSuccess {
                    _statusBanner.value = "Encrypted .dgvault file exported successfully."
                }.onFailure { err ->
                    _statusBanner.value = err.message ?: "File export failed."
                }
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Encryption failed."
            }
            _isBusy.value = false
        }
    }

    fun restoreFromCloudBackup(backup: EncryptedBackup, passphrase: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val envelope = EncryptedEnvelope(
                algorithm = backup.algorithm,
                ivBase64 = backup.ivBase64,
                saltBase64 = backup.saltBase64,
                ciphertextBase64 = backup.ciphertextBase64
            )
            applyDecryptedRestore(envelope, passphrase)
            _isBusy.value = false
        }
    }

    fun restoreFromUri(uri: Uri, passphrase: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val raw = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Unable to read selected vault file.")
                }
            }
            raw.onSuccess { text ->
                CryptoBackupEngine.parseEnvelopeFromFile(text).onSuccess { env ->
                    applyDecryptedRestore(env, passphrase)
                }.onFailure { err ->
                    _statusBanner.value = err.message ?: "Invalid vault file format."
                }
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "File read failed."
            }
            _isBusy.value = false
        }
    }

    private suspend fun applyDecryptedRestore(envelope: EncryptedEnvelope, passphrase: String) {
        val decrypted = CryptoBackupEngine.decryptBackup(envelope, passphrase)
        decrypted.onSuccess { payload ->
            val st = payload.settings
            prefs.setBiometricEnabled(st.biometricEnabled)
            prefs.setIntruderSettings(st.intruderThreshold, st.autoAlarmOnIntruder)
            prefs.setMotionGuard(false, st.motionSensitivity)
            prefs.setSimGuard(st.simGuardArmed, "", "")
            prefs.setUsbGuard(st.usbGuardArmed, st.alarmOnUntrustedUsb)
            prefs.setBatteryGuard(st.batteryGuardArmed, st.lowBatteryThreshold, st.alarmOnChargerUnplug)
            prefs.setAlarmConfig(st.alarmToneIndex, st.alarmVolumePercent, st.alarmVibrationEnabled)
            prefs.setAppLockSettings(st.appLockEnabled, 0)
            prefs.setLockedPackages(st.lockedPackages.toSet())
            if (st.alertEmailAddress.isNotEmpty()) {
                prefs.setEmailAlertSettings(true, st.alertEmailAddress, "")
            }
            repo.updateProfileFields(
                mapOf(
                    "biometricEnabled" to st.biometricEnabled,
                    "intruderThreshold" to st.intruderThreshold,
                    "autoAlarmOnIntruder" to st.autoAlarmOnIntruder,
                    "simGuardArmed" to st.simGuardArmed,
                    "usbGuardArmed" to st.usbGuardArmed,
                    "batteryGuardArmed" to st.batteryGuardArmed,
                    "lowBatteryThreshold" to st.lowBatteryThreshold,
                    "appLockEnabled" to st.appLockEnabled,
                    "alertEmail" to st.alertEmailAddress
                )
            )
            syncMonitorService()
            refreshHardwareSnapshot()

            payload.contacts.forEach { c ->
                localDb.emergencyContactDao().insertContact(
                    LocalEmergencyContactEntity(
                        name = c.name,
                        phone = c.phone,
                        email = c.email,
                        relationship = c.relationship
                    )
                )
            }
            payload.events.forEach { e ->
                localDb.securityEventDao().insertEvent(
                    LocalSecurityEventEntity(
                        category = e.category,
                        severity = e.severity,
                        title = e.title,
                        details = e.details,
                        latitude = e.latitude,
                        longitude = e.longitude,
                        timestampMillis = e.timestampMillis
                    )
                )
            }
            payload.locations.forEach { l ->
                localDb.locationDao().insertLocation(
                    LocalLocationEntity(
                        latitude = l.latitude,
                        longitude = l.longitude,
                        accuracyMeters = l.accuracyMeters,
                        provider = l.provider,
                        address = l.address,
                        triggerSource = l.triggerSource,
                        timestampMillis = l.timestampMillis
                    )
                )
            }
            container.recordSecurityEvent(
                category = EventCategory.BACKUP,
                severity = EventSeverity.INFO,
                title = "Encrypted Vault Restored",
                details = "Restored ${payload.contacts.size} contacts, ${payload.events.size} events, ${payload.locations.size} locations."
            )
            _statusBanner.value = "Restored ${payload.contacts.size} contacts & ${payload.events.size} events."
        }.onFailure {
            _statusBanner.value = "Decryption failed. Verify your passphrase."
        }
    }

    private suspend fun buildBackupPayload(): DeviceGuardBackupPayload {
        val s = prefs.getSettings()
        val contacts = localDb.emergencyContactDao().getAllContactsOnce().map {
            BackupContactDto(it.name, it.phone, it.email, it.relationship)
        }
        val events = localDb.securityEventDao().getAllEventsOnce().take(50).map {
            BackupEventDto(it.category, it.severity, it.title, it.details, it.latitude, it.longitude, it.timestampMillis)
        }
        val locations = localDb.locationDao().getAllLocationsOnce().take(50).map {
            BackupLocationDto(it.latitude, it.longitude, it.accuracyMeters, it.provider, it.address, it.triggerSource, it.timestampMillis)
        }
        return DeviceGuardBackupPayload(
            settings = BackupSettingsDto(
                biometricEnabled = s.biometricEnabled,
                intruderThreshold = s.intruderThreshold,
                autoAlarmOnIntruder = s.autoAlarmOnIntruder,
                motionSensitivity = s.motionSensitivity,
                simGuardArmed = s.simGuardArmed,
                usbGuardArmed = s.usbGuardArmed,
                alarmOnUntrustedUsb = s.alarmOnUntrustedUsb,
                batteryGuardArmed = s.batteryGuardArmed,
                lowBatteryThreshold = s.lowBatteryThreshold,
                alarmOnChargerUnplug = s.alarmOnChargerUnplug,
                alarmToneIndex = s.alarmToneIndex,
                alarmVolumePercent = s.alarmVolumePercent,
                alarmVibrationEnabled = s.alarmVibrationEnabled,
                appLockEnabled = s.appLockEnabled,
                lockedPackages = s.lockedPackages.toList(),
                alertEmailAddress = s.alertEmailAddress,
            ),
            contacts = contacts,
            events = events,
            locations = locations,
        )
    }

    fun deleteBackup(backupId: String) {
        viewModelScope.launch {
            repo.deleteEncryptedBackup(backupId)
        }
    }

    fun lockDeviceImmediately(): Boolean = container.telemetryMonitor.lockDeviceNow()

    private suspend fun syncMonitorService() {
        val s = prefs.getSettings()
        if (s.motionGuardArmed || s.appLockEnabled || s.liveTrackingEnabled) {
            SecurityMonitorService.startService(appContext)
        } else {
            SecurityMonitorService.stopService(appContext)
        }
    }

    private fun <T> Flow<T>.toUiState(fallbackError: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w("DeviceGuardVM", fallbackError, rootError)
                emit(UiState.Error(rootError.message ?: fallbackError))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading
            )
}
