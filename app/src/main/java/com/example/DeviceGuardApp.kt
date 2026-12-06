package com.example

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.example.data.local.DeviceGuardDatabase
import com.example.data.local.LocalLocationEntity
import com.example.data.local.LocalSecurityEventEntity
import com.example.data.local.SecurePreferencesManager
import com.example.data.model.AlertDeliveryStatus
import com.example.data.model.EventCategory
import com.example.data.model.EventSeverity
import com.example.data.remote.DeviceGuardRepository
import com.example.data.remote.EmailAlertDispatcher
import com.example.security.AlarmEngine
import com.example.security.DeviceTelemetryMonitor
import com.example.security.GpsFix
import com.example.security.IntruderCameraEngine
import com.example.security.LocationTrackerEngine
import com.example.security.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val preferences = SecurePreferencesManager(appContext)
    val localDatabase = DeviceGuardDatabase.getInstance(appContext)
    val repository = DeviceGuardRepository(appContext)
    val emailDispatcher = EmailAlertDispatcher()
    val alarmEngine = AlarmEngine(appContext)
    val intruderCameraEngine = IntruderCameraEngine(appContext)
    val locationEngine = LocationTrackerEngine(appContext)
    val telemetryMonitor = DeviceTelemetryMonitor(appContext)

    private val _appLockRequired = MutableStateFlow(false)
    val appLockRequired: StateFlow<Boolean> = _appLockRequired.asStateFlow()

    private var lastBackgroundAtMs: Long = 0L

    fun markAppUnlocked() {
        _appLockRequired.value = false
    }

    fun requireAppLockNow() {
        _appLockRequired.value = true
    }

    fun onAppBackgrounded() {
        lastBackgroundAtMs = System.currentTimeMillis()
    }

    fun onAppForegrounded() {
        if (lastBackgroundAtMs == 0L) return
        val elapsedSec = (System.currentTimeMillis() - lastBackgroundAtMs) / 1000L
        ioScope.launch {
            val settings = preferences.getSettings()
            if (settings.pinConfigured && settings.appLockEnabled && elapsedSec >= settings.appLockTimeoutSeconds) {
                _appLockRequired.value = true
            }
        }
    }

    fun syncInitialLockIfNeeded() {
        ioScope.launch {
            val settings = preferences.getSettings()
            if (settings.pinConfigured && settings.appLockEnabled) {
                _appLockRequired.value = true
            }
        }
    }

    suspend fun recordSecurityEvent(
        category: EventCategory,
        severity: EventSeverity,
        title: String,
        details: String,
        photoPath: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
        alsoEmailAlert: Boolean = false,
    ) {
        localDatabase.securityEventDao().insertEvent(
            LocalSecurityEventEntity(
                category = category.name,
                severity = severity.name,
                title = title,
                details = details,
                photoPath = photoPath,
                latitude = latitude,
                longitude = longitude,
            )
        )
        if (Firebase.auth.currentUser != null) {
            repository.logSecurityEvent(
                category = category,
                severity = severity,
                title = title,
                details = details,
                photoPath = photoPath,
                latitude = latitude,
                longitude = longitude,
            )
        }
        if (alsoEmailAlert) {
            dispatchAlertIfAuthenticated(category, severity, title, details)
        }
    }

    suspend fun syncLocationIfAuthenticated(fix: GpsFix, triggerSource: String) {
        localDatabase.locationDao().insertLocation(
            LocalLocationEntity(
                latitude = fix.latitude,
                longitude = fix.longitude,
                accuracyMeters = fix.accuracyMeters,
                provider = fix.provider,
                address = fix.address,
                triggerSource = triggerSource
            )
        )
        if (Firebase.auth.currentUser != null) {
            repository.saveLocationRecord(
                latitude = fix.latitude,
                longitude = fix.longitude,
                accuracyMeters = fix.accuracyMeters.toDouble(),
                provider = fix.provider,
                address = fix.address,
                triggerSource = triggerSource
            )
        }
    }

    suspend fun dispatchAlertIfAuthenticated(
        category: EventCategory,
        severity: EventSeverity,
        subject: String,
        body: String,
    ) {
        val settings = preferences.getSettings()
        if (!settings.emailAlertsEnabled) return
        val user = Firebase.auth.currentUser ?: return
        val recipient = settings.alertEmailAddress.ifBlank { user.email.orEmpty() }
        if (recipient.isBlank()) return

        val status = emailDispatcher.dispatchSecurityEmail(
            webhookUrl = settings.emailWebhookUrl,
            recipientEmail = recipient,
            subject = "[Device Guard ${severity.label}] $subject",
            body = body,
            eventCategory = category.name,
        )
        repository.saveEmailAlert(
            recipientEmail = recipient,
            subject = "[Device Guard ${severity.label}] $subject",
            body = body,
            eventCategory = category.name,
            deliveryStatus = status.name,
        )
    }
}

class DeviceGuardApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        container = AppContainer(this)
        container.syncInitialLockIfNeeded()

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                container.onAppBackgrounded()
            }

            override fun onStart(owner: LifecycleOwner) {
                container.onAppForegrounded()
            }
        })
    }
}
