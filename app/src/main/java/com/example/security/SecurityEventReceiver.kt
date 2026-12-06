package com.example.security

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Build
import com.example.DeviceGuardApp
import com.example.data.local.LocalSecurityEventEntity
import com.example.data.model.EventCategory
import com.example.data.model.EventSeverity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SecurityEventReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val app = context.applicationContext as? DeviceGuardApp ?: return
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val container = app.container
                val settings = container.preferences.getSettings()
                val telemetry = container.telemetryMonitor

                when (action) {
                    Intent.ACTION_BOOT_COMPLETED -> {
                        if (settings.motionGuardArmed || settings.appLockEnabled || settings.liveTrackingEnabled) {
                            SecurityMonitorService.startService(context)
                        }
                        if (settings.simGuardArmed) {
                            val sim = telemetry.readSimTelemetry()
                            if (settings.trustedSimFingerprint.isNotEmpty() &&
                                sim.fingerprint != settings.trustedSimFingerprint
                            ) {
                                handleThreat(
                                    context = context,
                                    category = EventCategory.SIM,
                                    severity = EventSeverity.CRITICAL,
                                    title = "SIM Change Detected After Boot",
                                    details = "Expected SIM (${settings.trustedSimCarrier}) changed to ${sim.carrierName} [${sim.simStateLabel}].",
                                    triggerAlarm = true,
                                    settings = settings,
                                    alarmEngine = container.alarmEngine
                                )
                            }
                        }
                    }

                    Intent.ACTION_BATTERY_LOW -> {
                        if (settings.batteryGuardArmed) {
                            val bat = telemetry.readBatteryTelemetry()
                            handleThreat(
                                context = context,
                                category = EventCategory.BATTERY,
                                severity = EventSeverity.WARNING,
                                title = "Low Battery Warning (${bat.levelPercent}%)",
                                details = "Battery dropped below safe threshold (${settings.lowBatteryThreshold}%). Last telemetry recorded.",
                                triggerAlarm = false,
                                settings = settings,
                                alarmEngine = container.alarmEngine
                            )
                        }
                    }

                    Intent.ACTION_POWER_DISCONNECTED -> {
                        if (settings.batteryGuardArmed && settings.alarmOnChargerUnplug) {
                            handleThreat(
                                context = context,
                                category = EventCategory.BATTERY,
                                severity = EventSeverity.CRITICAL,
                                title = "Charger Unplugged While Armed",
                                details = "Power cable disconnected while Anti-Theft Charger Guard was active.",
                                triggerAlarm = true,
                                settings = settings,
                                alarmEngine = container.alarmEngine
                            )
                        }
                    }

                    UsbManager.ACTION_USB_DEVICE_ATTACHED,
                    Intent.ACTION_POWER_CONNECTED -> {
                        if (settings.usbGuardArmed) {
                            val usb = telemetry.readUsbTelemetry()
                            if (action == UsbManager.ACTION_USB_DEVICE_ATTACHED || usb.usbPlugged) {
                                handleThreat(
                                    context = context,
                                    category = EventCategory.USB,
                                    severity = EventSeverity.WARNING,
                                    title = "USB Connection Detected",
                                    details = "USB state: data=${usb.dataConnected}, adb=${usb.adbEnabled}, devices=${usb.attachedDevicesCount}",
                                    triggerAlarm = settings.alarmOnUntrustedUsb,
                                    settings = settings,
                                    alarmEngine = container.alarmEngine
                                )
                            }
                        }
                    }

                    "android.telephony.action.SIM_CARD_STATE_CHANGED" -> {
                        if (settings.simGuardArmed) {
                            val sim = telemetry.readSimTelemetry()
                            if (settings.trustedSimFingerprint.isNotEmpty() &&
                                sim.fingerprint != settings.trustedSimFingerprint
                            ) {
                                handleThreat(
                                    context = context,
                                    category = EventCategory.SIM,
                                    severity = EventSeverity.CRITICAL,
                                    title = "SIM Card State Changed",
                                    details = "Detected SIM state: ${sim.simStateLabel}, Carrier: ${sim.carrierName}",
                                    triggerAlarm = true,
                                    settings = settings,
                                    alarmEngine = container.alarmEngine
                                )
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleThreat(
        context: Context,
        category: EventCategory,
        severity: EventSeverity,
        title: String,
        details: String,
        triggerAlarm: Boolean,
        settings: com.example.data.local.DeviceGuardSettings,
        alarmEngine: AlarmEngine,
    ) {
        val app = context.applicationContext as DeviceGuardApp
        app.container.recordSecurityEvent(
            category = category,
            severity = severity,
            title = title,
            details = details,
            alsoEmailAlert = true
        )
        NotificationHelper.postSecurityAlert(context, title, details)
        if (triggerAlarm) {
            alarmEngine.startAlarm(
                reason = title,
                toneIndex = settings.alarmToneIndex,
                volumePercent = settings.alarmVolumePercent,
                enableVibration = settings.alarmVibrationEnabled
            )
        }
    }
}
