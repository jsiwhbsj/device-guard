package com.example.security

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import com.example.DeviceGuardApp
import com.example.data.local.LocalSecurityEventEntity
import com.example.data.model.EventCategory
import com.example.data.model.EventSeverity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DeviceGuardAdminReceiver : DeviceAdminReceiver() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        logEvent(
            context,
            EventSeverity.INFO,
            "Anti-Uninstall Device Admin Enabled",
            "Device Administrator protection is now active against unauthorized uninstallation."
        )
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        logEvent(
            context,
            EventSeverity.WARNING,
            "Anti-Uninstall Device Admin Disabled",
            "Device Administrator privileges were deactivated."
        )
        NotificationHelper.postSecurityAlert(
            context,
            "Anti-Uninstall Deactivated",
            "Device Guard Device Administrator protection was disabled."
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onPasswordFailed(context: Context, intent: Intent) {
        super.onPasswordFailed(context, intent)
        logEvent(
            context,
            EventSeverity.CRITICAL,
            "System Lock Screen Failed Attempt",
            "Device Administrator detected an incorrect device unlock attempt."
        )
    }

    private fun logEvent(context: Context, severity: EventSeverity, title: String, details: String) {
        val app = context.applicationContext as? DeviceGuardApp ?: return
        scope.launch {
            app.container.localDatabase.securityEventDao().insertEvent(
                LocalSecurityEventEntity(
                    category = EventCategory.SYSTEM.name,
                    severity = severity.name,
                    title = title,
                    details = details,
                )
            )
        }
    }
}
