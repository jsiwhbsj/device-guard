package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
sealed interface AppRoute {
    @Serializable data object Dashboard : AppRoute
    @Serializable data object ActivityHub : AppRoute
    @Serializable data object GuardsHub : AppRoute
    @Serializable data object SettingsHub : AppRoute

    // Dedicated module routes connected from Dashboard, Guards Hub, and Settings
    @Serializable data object Permissions : AppRoute
    @Serializable data class PinSetup(val isChangingPin: Boolean = false) : AppRoute
    @Serializable data object LocationTracking : AppRoute
    @Serializable data object SecurityAlarm : AppRoute
    @Serializable data object SimProtection : AppRoute
    @Serializable data object EmailAlerts : AppRoute
    @Serializable data object BackupRestore : AppRoute
    @Serializable data object MotionTheft : AppRoute
    @Serializable data object BatteryProtection : AppRoute
    @Serializable data object AntiUninstall : AppRoute
    @Serializable data object UsbProtection : AppRoute
    @Serializable data object EmergencySos : AppRoute
    @Serializable data object AppLock : AppRoute
}
