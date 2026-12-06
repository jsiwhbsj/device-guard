package com.example.security

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.usb.UsbManager
import android.os.BatteryManager
import android.os.Build
import android.os.Process
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.biometric.BiometricManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.security.MessageDigest
import kotlin.math.sqrt

data class BatteryTelemetry(
    val levelPercent: Int = 0,
    val isCharging: Boolean = false,
    val chargingSource: String = "Battery",
    val temperatureCelsius: Float = 0f,
    val voltageMv: Int = 0,
    val healthLabel: String = "Good",
    val technology: String = "Li-ion",
)

data class SimTelemetry(
    val simStateLabel: String = "Unknown",
    val simPresent: Boolean = false,
    val carrierName: String = "None",
    val countryIso: String = "",
    val activeSlots: Int = 0,
    val fingerprint: String = "",
    val hasPhonePermission: Boolean = false,
)

data class UsbTelemetry(
    val usbPlugged: Boolean = false,
    val dataConnected: Boolean = false,
    val adbEnabled: Boolean = false,
    val mtpEnabled: Boolean = false,
    val attachedDevicesCount: Int = 0,
    val attachedDeviceNames: List<String> = emptyList(),
)

data class MotionSample(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val deltaMagnitude: Float = 0f,
    val hasSensor: Boolean = true,
)

data class InstalledAppItem(
    val packageName: String,
    val appName: String,
)

class DeviceTelemetryMonitor(private val context: Context) {

    fun getDeviceAdminComponent(): ComponentName =
        ComponentName(context, DeviceGuardAdminReceiver::class.java)

    fun isDeviceAdminActive(): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(getDeviceAdminComponent())
    }

    fun buildEnableDeviceAdminIntent(): Intent {
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, getDeviceAdminComponent())
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                context.getString(com.example.R.string.device_admin_description)
            )
        }
    }

    fun lockDeviceNow(): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return if (dpm.isAdminActive(getDeviceAdminComponent())) {
            dpm.lockNow()
            true
        } else {
            false
        }
    }

    fun deactivateDeviceAdmin(): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return if (dpm.isAdminActive(getDeviceAdminComponent())) {
            dpm.removeActiveAdmin(getDeviceAdminComponent())
            true
        } else {
            false
        }
    }

    fun readBatteryTelemetry(): BatteryTelemetry {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (intent == null) {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
            return BatteryTelemetry(levelPercent = pct, isCharging = bm.isCharging)
        }
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val source = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Charger"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB Port"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "Discharging"
        }
        val temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        val voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val healthCode = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_GOOD)
        val health = when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over-Voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Normal"
        }
        val tech = intent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "Li-ion"
        return BatteryTelemetry(
            levelPercent = pct,
            isCharging = isCharging,
            chargingSource = source,
            temperatureCelsius = temp,
            voltageMv = voltage,
            healthLabel = health,
            technology = tech,
        )
    }

    @SuppressLint("MissingPermission")
    fun readSimTelemetry(): SimTelemetry {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        val simState = tm.simState
        val stateLabel = when (simState) {
            TelephonyManager.SIM_STATE_READY -> "Ready"
            TelephonyManager.SIM_STATE_ABSENT -> "Absent / No SIM"
            TelephonyManager.SIM_STATE_PIN_REQUIRED -> "PIN Required"
            TelephonyManager.SIM_STATE_PUK_REQUIRED -> "PUK Required"
            TelephonyManager.SIM_STATE_NETWORK_LOCKED -> "Network Locked"
            TelephonyManager.SIM_STATE_NOT_READY -> "Not Ready"
            TelephonyManager.SIM_STATE_PERM_DISABLED -> "Disabled"
            else -> "Unknown"
        }

        val simPresent = simState != TelephonyManager.SIM_STATE_ABSENT &&
            simState != TelephonyManager.SIM_STATE_UNKNOWN

        val operatorName = tm.simOperatorName.orEmpty().ifBlank {
            tm.networkOperatorName.orEmpty()
        }.ifBlank { if (simPresent) "Active Carrier" else "No Carrier" }
        val country = tm.simCountryIso.orEmpty().uppercase()
        val simOpCode = tm.simOperator.orEmpty()

        val slotTokens = mutableListOf<String>()
        var activeSlots = if (simPresent) 1 else 0

        if (hasPerm) {
            try {
                val subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                val list = subMgr?.activeSubscriptionInfoList.orEmpty()
                if (list.isNotEmpty()) {
                    activeSlots = list.size
                    list.forEach { info ->
                        val carrierId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.carrierId else 0
                        val mcc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.mccString.orEmpty() else ""
                        val mnc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.mncString.orEmpty() else ""
                        slotTokens.add("${info.simSlotIndex}:${info.subscriptionId}:$carrierId:$mcc-$mnc:${info.carrierName}")
                    }
                }
            } catch (_: SecurityException) {
            }
        }

        val rawSeed = if (slotTokens.isNotEmpty()) {
            slotTokens.joinToString("|")
        } else {
            "$simState:$operatorName:$simOpCode:$country"
        }
        val fp = sha256Short(rawSeed)

        return SimTelemetry(
            simStateLabel = stateLabel,
            simPresent = simPresent,
            carrierName = operatorName,
            countryIso = country,
            activeSlots = activeSlots,
            fingerprint = fp,
            hasPhonePermission = hasPerm,
        )
    }

    fun readUsbTelemetry(): UsbTelemetry {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val usbPlugged = plugged == BatteryManager.BATTERY_PLUGGED_USB

        val usbStateIntent = context.registerReceiver(
            null,
            IntentFilter("android.hardware.usb.action.USB_STATE")
        )
        val connected = usbStateIntent?.getBooleanExtra("connected", false) ?: usbPlugged
        val adb = usbStateIntent?.getBooleanExtra("adb", false) ?: false
        val mtp = usbStateIntent?.getBooleanExtra("mtp", false) ?: false

        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        val devices = try {
            usbManager?.deviceList?.values?.map { dev ->
                "${dev.productName ?: dev.deviceName} (${dev.vendorId}:${dev.productId})"
            }.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }

        return UsbTelemetry(
            usbPlugged = usbPlugged || connected,
            dataConnected = connected,
            adbEnabled = adb,
            mtpEnabled = mtp,
            attachedDevicesCount = devices.size,
            attachedDeviceNames = devices,
        )
    }

    fun canUseBiometrics(): Boolean {
        val bm = BiometricManager.from(context)
        val result = bm.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK
        )
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun hasUsageAccessPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun queryForegroundAppPackage(): String? {
        if (!hasUsageAccessPermission()) return null
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val start = end - 10_000L
        val events = usm.queryEvents(start, end)
        val event = UsageEvents.Event()
        var lastPkg: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                lastPkg = event.packageName
            }
        }
        return lastPkg
    }

    fun getLaunchableApps(): List<InstalledAppItem> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = pm.queryIntentActivities(intent, 0)
        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                InstalledAppItem(packageName = pkg, appName = label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.appName.lowercase() }
    }

    fun observeMotionSamples(): Flow<MotionSample> = callbackFlow {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val linear = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val sensor = linear ?: accel

        if (sensor == null) {
            trySend(MotionSample(hasSensor = false))
            awaitClose { }
            return@callbackFlow
        }

        val isLinear = linear != null
        var lastMag = 0f

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val x = event.values.getOrElse(0) { 0f }
                val y = event.values.getOrElse(1) { 0f }
                val z = event.values.getOrElse(2) { 0f }
                val mag = sqrt(x * x + y * y + z * z)
                val delta = if (isLinear) {
                    mag
                } else {
                    val d = kotlin.math.abs(mag - 9.81f)
                    if (lastMag == 0f) d else kotlin.math.max(d, kotlin.math.abs(mag - lastMag))
                }
                lastMag = mag
                trySend(MotionSample(x = x, y = y, z = z, deltaMagnitude = delta, hasSensor = true))
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sensorManager.unregisterListener(listener) }
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02X".format(it) }
    }
}
