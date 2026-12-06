package com.example

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.navigation.AppRoute
import com.example.ui.screens.ActivityHubScreen
import com.example.ui.screens.AntiUninstallScreen
import com.example.ui.screens.AppLockScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BackupRestoreScreen
import com.example.ui.screens.BatteryProtectionScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.EmailAlertsScreen
import com.example.ui.screens.EmergencySosScreen
import com.example.ui.screens.GuardsHubScreen
import com.example.ui.screens.LocationTrackingScreen
import com.example.ui.screens.MotionTheftScreen
import com.example.ui.screens.PermissionsSetupScreen
import com.example.ui.screens.PinSetupScreen
import com.example.ui.screens.PinUnlockScreen
import com.example.ui.screens.SecurityAlarmScreen
import com.example.ui.screens.SecuritySettingsScreen
import com.example.ui.screens.SimProtectionScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.UsbProtectionScreen
import com.example.ui.screens.attemptAutoSignIn
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.DeviceGuardViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val app = application as DeviceGuardApp
            val settings by app.container.preferences.settingsFlow.collectAsStateWithLifecycle(
                initialValue = com.example.data.local.DeviceGuardSettings()
            )
            MyApplicationTheme(darkTheme = settings.darkThemeEnabled) {
                DeviceGuardRoot(app = app)
            }
        }
    }
}

@Composable
private fun DeviceGuardRoot(app: DeviceGuardApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var showSplash by remember { mutableStateOf(true) }
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = { currentUser = Firebase.auth.currentUser },
            onUnauthenticated = {},
            scope = scope
        )
    }

    if (showSplash) {
        SplashScreen(onFinished = { showSplash = false })
        return
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AuthenticatedDeviceGuard(app = app, currentUserId = user.uid)
        }
    }
}

private data class NavTab(
    val route: AppRoute,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

@Composable
private fun AuthenticatedDeviceGuard(
    app: DeviceGuardApp,
    currentUserId: String,
) {
    val viewModel: DeviceGuardViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY]) as DeviceGuardApp
                DeviceGuardViewModel(
                    container = application.container,
                    currentUserId = currentUserId,
                    appContext = application.applicationContext
                )
            }
        }
    )

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val lockRequired by app.container.appLockRequired.collectAsStateWithLifecycle()
    val banner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(banner) {
        val msg = banner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    if (!settings.permissionsOnboardingDone) {
        PermissionsSetupScreen(
            viewModel = viewModel,
            isOnboarding = true,
            onContinue = { viewModel.markPermissionsOnboardingDone() }
        )
        return
    }

    if (!settings.pinConfigured) {
        PinSetupScreen(
            viewModel = viewModel,
            isChangingPin = false,
            onBack = null,
            onPinSaved = { app.container.markAppUnlocked() }
        )
        return
    }

    if (lockRequired) {
        PinUnlockScreen(
            viewModel = viewModel,
            pinLength = settings.pinLength,
            biometricEnabled = settings.biometricEnabled,
            canUseBiometrics = hardware.canBiometric,
            onUnlocked = { app.container.markAppUnlocked() }
        )
        return
    }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = navBackStackEntry?.destination

    val tabs = remember {
        listOf(
            NavTab(AppRoute.Dashboard, "Home", Icons.Filled.Shield, Icons.Outlined.Shield, "nav_shield"),
            NavTab(AppRoute.ActivityHub, "Activity", Icons.Filled.History, Icons.Outlined.History, "nav_activity"),
            NavTab(AppRoute.GuardsHub, "Guards", Icons.Filled.Security, Icons.Outlined.Security, "nav_guards"),
            NavTab(AppRoute.SettingsHub, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings"),
        )
    }

    val isTopTab = currentDest?.let { dest ->
        dest.hasRoute<AppRoute.Dashboard>() ||
            dest.hasRoute<AppRoute.ActivityHub>() ||
            dest.hasRoute<AppRoute.GuardsHub>() ||
            dest.hasRoute<AppRoute.SettingsHub>()
    } ?: true

    val navigateToRoute: (AppRoute) -> Unit = { route ->
        val isTabTarget = route is AppRoute.Dashboard ||
            route is AppRoute.ActivityHub ||
            route is AppRoute.GuardsHub ||
            route is AppRoute.SettingsHub
        if (isTabTarget) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        } else {
            navController.navigate(route)
        }
    }

    val isWideScreen = LocalConfiguration.current.screenWidthDp >= 600

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        contentWindowInsets = WindowInsets.navigationBars,
        bottomBar = {
            if (isTopTab && !isWideScreen) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        tabs.forEach { tab ->
                            val selected = when (tab.route) {
                                AppRoute.Dashboard -> currentDest?.hasRoute<AppRoute.Dashboard>() == true
                                AppRoute.ActivityHub -> currentDest?.hasRoute<AppRoute.ActivityHub>() == true
                                AppRoute.GuardsHub -> currentDest?.hasRoute<AppRoute.GuardsHub>() == true
                                AppRoute.SettingsHub -> currentDest?.hasRoute<AppRoute.SettingsHub>() == true
                                else -> false
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToRoute(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isTopTab && isWideScreen) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                    tabs.forEach { tab ->
                        val selected = when (tab.route) {
                            AppRoute.Dashboard -> currentDest?.hasRoute<AppRoute.Dashboard>() == true
                            AppRoute.ActivityHub -> currentDest?.hasRoute<AppRoute.ActivityHub>() == true
                            AppRoute.GuardsHub -> currentDest?.hasRoute<AppRoute.GuardsHub>() == true
                            AppRoute.SettingsHub -> currentDest?.hasRoute<AppRoute.SettingsHub>() == true
                            else -> false
                        }
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateToRoute(tab.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label
                                )
                            },
                            label = { Text(tab.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            ),
                            modifier = Modifier.testTag(tab.testTag)
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                NavHost(
                    navController = navController,
                    startDestination = AppRoute.Dashboard,
                    enterTransition = { fadeIn(animationSpec = tween(220)) },
                    exitTransition = { fadeOut(animationSpec = tween(180)) }
                ) {
                    composable<AppRoute.Dashboard> {
                        DashboardScreen(viewModel = viewModel, onNavigate = navigateToRoute)
                    }
                    composable<AppRoute.ActivityHub> {
                        ActivityHubScreen(viewModel = viewModel)
                    }
                    composable<AppRoute.GuardsHub> {
                        GuardsHubScreen(viewModel = viewModel, onNavigate = navigateToRoute)
                    }
                    composable<AppRoute.SettingsHub> {
                        SecuritySettingsScreen(
                            viewModel = viewModel,
                            onNavigate = navigateToRoute,
                            onLockAppNow = { app.container.requireAppLockNow() }
                        )
                    }
                    composable<AppRoute.Permissions> {
                        PermissionsSetupScreen(
                            viewModel = viewModel,
                            isOnboarding = false,
                            onContinue = { navController.popBackStack() }
                        )
                    }
                    composable<AppRoute.PinSetup> { backStackEntry ->
                        val args = backStackEntry.toRoute<AppRoute.PinSetup>()
                        PinSetupScreen(
                            viewModel = viewModel,
                            isChangingPin = args.isChangingPin,
                            onBack = { navController.popBackStack() },
                            onPinSaved = { navController.popBackStack() }
                        )
                    }
                    composable<AppRoute.LocationTracking> {
                        LocationTrackingScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable<AppRoute.SecurityAlarm> {
                        SecurityAlarmScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable<AppRoute.SimProtection> {
                        SimProtectionScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable<AppRoute.EmailAlerts> {
                        EmailAlertsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable<AppRoute.BackupRestore> {
                        BackupRestoreScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable<AppRoute.MotionTheft> {
                        MotionTheftScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable<AppRoute.BatteryProtection> {
                        BatteryProtectionScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable<AppRoute.AntiUninstall> {
                        AntiUninstallScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable<AppRoute.UsbProtection> {
                        UsbProtectionScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable<AppRoute.EmergencySos> {
                        EmergencySosScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable<AppRoute.AppLock> {
                        AppLockScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                }
            }
        }
    }
}
