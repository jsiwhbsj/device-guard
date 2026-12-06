package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhonelinkLock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.LocalSecurityEventEntity
import com.example.data.model.EventCategory
import com.example.data.model.EventSeverity
import com.example.ui.components.StatusBadge
import com.example.ui.navigation.AppRoute
import com.example.ui.viewmodel.DeviceGuardViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class FeatureTile(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val route: AppRoute,
    val active: Boolean,
    val accent: Color,
    val testTag: String,
)

// Feature 5: Main Dashboard with Protection Status
@Composable
fun DashboardScreen(
    viewModel: DeviceGuardViewModel,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val isAlarmActive by viewModel.isAlarmActive.collectAsStateWithLifecycle()
    val alarmReason by viewModel.alarmReason.collectAsStateWithLifecycle()
    val events by viewModel.localEvents.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshHardwareSnapshot()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshHardwareSnapshot()
    }

    val scoreBreakdown = remember(settings, hardware) {
        var score = 15
        if (settings.pinConfigured) score += 15
        if (hardware.hasCameraPermission && hardware.hasLocationPermission) score += 10
        if (settings.biometricEnabled) score += 8
        if (hardware.isDeviceAdminActive) score += 12
        if (settings.motionGuardArmed) score += 10
        if (settings.simGuardArmed) score += 8
        if (settings.usbGuardArmed) score += 7
        if (settings.batteryGuardArmed) score += 5
        if (settings.appLockEnabled) score += 10
        score.coerceIn(0, 100)
    }

    val animatedScore by animateFloatAsState(
        targetValue = scoreBreakdown.toFloat(),
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "animated_score"
    )

    val statusColor by animateColorAsState(
        targetValue = when {
            isAlarmActive -> MaterialTheme.colorScheme.error
            scoreBreakdown >= 75 -> MaterialTheme.colorScheme.secondary
            scoreBreakdown >= 45 -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.tertiary
        },
        label = "shield_score_color"
    )

    val quickModules = listOf(
        FeatureTile(
            title = "Emergency SOS",
            subtitle = "Contacts & GPS alert",
            icon = Icons.Filled.Sos,
            route = AppRoute.EmergencySos,
            active = true,
            accent = MaterialTheme.colorScheme.error,
            testTag = "tile_sos"
        ),
        FeatureTile(
            title = "Intruder Selfie",
            subtitle = "${events.count { !it.photoPath.isNullOrBlank() }} photos",
            icon = Icons.Filled.CameraAlt,
            route = AppRoute.ActivityHub,
            active = hardware.hasCameraPermission,
            accent = MaterialTheme.colorScheme.primary,
            testTag = "tile_intruder"
        ),
        FeatureTile(
            title = "GPS Tracker",
            subtitle = if (settings.liveTrackingEnabled) "Tracking active" else "On-demand",
            icon = Icons.Filled.MyLocation,
            route = AppRoute.LocationTracking,
            active = hardware.hasLocationPermission,
            accent = MaterialTheme.colorScheme.secondary,
            testTag = "tile_location"
        ),
        FeatureTile(
            title = "Security Alarm",
            subtitle = if (isAlarmActive) "Active" else "${settings.alarmVolumePercent}% volume",
            icon = Icons.Filled.NotificationsActive,
            route = AppRoute.SecurityAlarm,
            active = isAlarmActive,
            accent = MaterialTheme.colorScheme.tertiary,
            testTag = "tile_alarm"
        ),
        FeatureTile(
            title = "Motion Guard",
            subtitle = if (settings.motionGuardArmed) "Armed" else "Standby",
            icon = Icons.AutoMirrored.Filled.DirectionsRun,
            route = AppRoute.MotionTheft,
            active = settings.motionGuardArmed,
            accent = MaterialTheme.colorScheme.primary,
            testTag = "tile_motion"
        ),
        FeatureTile(
            title = "App Lock",
            subtitle = if (settings.appLockEnabled) "${settings.lockedPackages.size} locked" else "Off",
            icon = Icons.Filled.PhonelinkLock,
            route = AppRoute.AppLock,
            active = settings.appLockEnabled,
            accent = MaterialTheme.colorScheme.secondary,
            testTag = "tile_applock"
        ),
        FeatureTile(
            title = "Anti-Uninstall",
            subtitle = if (hardware.isDeviceAdminActive) "Active" else "Inactive",
            icon = Icons.Filled.AdminPanelSettings,
            route = AppRoute.AntiUninstall,
            active = hardware.isDeviceAdminActive,
            accent = MaterialTheme.colorScheme.primary,
            testTag = "tile_antiuninstall"
        ),
        FeatureTile(
            title = "SIM Protection",
            subtitle = if (settings.simGuardArmed) "Locked" else "Off",
            icon = Icons.Filled.SimCard,
            route = AppRoute.SimProtection,
            active = settings.simGuardArmed,
            accent = MaterialTheme.colorScheme.tertiary,
            testTag = "tile_sim"
        ),
        FeatureTile(
            title = "Battery Guard",
            subtitle = "${hardware.battery.levelPercent}% • ${hardware.battery.chargingSource}",
            icon = Icons.Filled.BatteryChargingFull,
            route = AppRoute.BatteryProtection,
            active = settings.batteryGuardArmed,
            accent = MaterialTheme.colorScheme.secondary,
            testTag = "tile_battery"
        ),
        FeatureTile(
            title = "USB Guard",
            subtitle = if (hardware.usb.usbPlugged) "USB connected" else "Clear",
            icon = Icons.Filled.Usb,
            route = AppRoute.UsbProtection,
            active = settings.usbGuardArmed,
            accent = MaterialTheme.colorScheme.primary,
            testTag = "tile_usb"
        ),
        FeatureTile(
            title = "Email Alerts",
            subtitle = settings.alertEmailAddress.ifBlank { "Not configured" },
            icon = Icons.Filled.Email,
            route = AppRoute.EmailAlerts,
            active = settings.emailAlertsEnabled,
            accent = MaterialTheme.colorScheme.primary,
            testTag = "tile_email"
        ),
        FeatureTile(
            title = "Backup & Restore",
            subtitle = "Encrypted vault",
            icon = Icons.Filled.CloudUpload,
            route = AppRoute.BackupRestore,
            active = true,
            accent = MaterialTheme.colorScheme.secondary,
            testTag = "tile_backup"
        ),
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.device_guard_icon_1796560597358),
                        contentDescription = "Device Guard",
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), CircleShape),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalIconButton(
                        onClick = { onNavigate(AppRoute.Permissions) },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier.testTag("dashboard_permissions_btn")
                    ) {
                        Icon(
                            Icons.Filled.VerifiedUser,
                            contentDescription = "Permissions",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    FilledTonalIconButton(
                        onClick = { onNavigate(AppRoute.SettingsHub) },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier.testTag("dashboard_settings_btn")
                    ) {
                        Icon(
                            Icons.Filled.Settings,
                            contentDescription = "Settings",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        item {
            AnimatedVisibility(visible = isAlarmActive) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Filled.Warning,
                                contentDescription = "Active Alarm",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Alarm Active",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = alarmReason.ifBlank { "Siren & vibration active" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                        Button(
                            onClick = { viewModel.stopAlarm() },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("stop_alarm_banner_button")
                        ) {
                            Text("Stop")
                        }
                    }
                }
            }
        }

        // Protection Status Card
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surface,
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                )
                            )
                        )
                        .padding(20.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier.size(108.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val stroke = 10.dp.toPx()
                                val inset = stroke / 2f
                                val arcSize = Size(size.width - stroke, size.height - stroke)
                                drawArc(
                                    color = trackColor,
                                    startAngle = 135f,
                                    sweepAngle = 270f,
                                    useCenter = false,
                                    topLeft = Offset(inset, inset),
                                    size = arcSize,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                                )
                                drawArc(
                                    color = statusColor,
                                    startAngle = 135f,
                                    sweepAngle = 270f * (animatedScore / 100f),
                                    useCenter = false,
                                    topLeft = Offset(inset, inset),
                                    size = arcSize,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "$scoreBreakdown%",
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = statusColor
                                )
                                Text(
                                    text = "STATUS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(18.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    scoreBreakdown >= 75 -> "Protected"
                                    scoreBreakdown >= 45 -> "Moderate"
                                    else -> "Setup Needed"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "PIN: ${if (settings.pinConfigured) "${settings.pinLength}-digit" else "Off"} • Admin: ${if (hardware.isDeviceAdminActive) "On" else "Off"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = { onNavigate(AppRoute.GuardsHub) },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("dashboard_arm_guards_btn")
                            ) {
                                Text("Manage Guards", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }

        // Live Telemetry Strip
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryPill(
                    label = "Battery",
                    value = "${hardware.battery.levelPercent}% (${hardware.battery.chargingSource})",
                    ok = hardware.battery.levelPercent > settings.lowBatteryThreshold
                )
                TelemetryPill(
                    label = "SIM",
                    value = "${hardware.sim.carrierName} • ${hardware.sim.simStateLabel}",
                    ok = hardware.sim.simPresent
                )
                TelemetryPill(
                    label = "USB",
                    value = if (hardware.usb.usbPlugged) "Connected" else "Clear",
                    ok = !hardware.usb.usbPlugged
                )
                TelemetryPill(
                    label = "Logs",
                    value = "${events.size} events",
                    ok = true
                )
            }
        }

        // Section Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Security Modules",
                    style = MaterialTheme.typography.titleLarge
                )
                TextButton(onClick = { onNavigate(AppRoute.ActivityHub) }) {
                    Text("Activity Log")
                }
            }
        }

        // 2-Column Modules Grid
        item {
            val rows = quickModules.chunked(2)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rows.forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        pair.forEach { tile ->
                            FeatureTileCard(
                                tile = tile,
                                onClick = { onNavigate(tile.route) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Quick Change PIN row
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("Security PIN", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${settings.pinLength}-digit PIN active",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    TextButton(
                        onClick = { onNavigate(AppRoute.PinSetup(isChangingPin = true)) },
                        modifier = Modifier.testTag("dashboard_change_pin_btn")
                    ) {
                        Text("Change")
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryPill(label: String, value: String, ok: Boolean) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (ok) MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)
        )
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FeatureTileCard(
    tile: FeatureTile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (tile.active) tile.accent.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(tile.testTag)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tile.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = tile.icon,
                        contentDescription = tile.title,
                        tint = tile.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (tile.active) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.outline
                        )
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = tile.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = tile.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// Features 6 & 9: Attempt History & Intruder Selfie Gallery
@Composable
fun ActivityHubScreen(
    viewModel: DeviceGuardViewModel,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val allEvents by viewModel.localEvents.collectAsStateWithLifecycle()
    val selfies by viewModel.intruderSelfies.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var previewPhotoPath by remember { mutableStateOf<String?>(null) }

    val filteredEvents = remember(allEvents, selectedCategory) {
        if (selectedCategory == null) allEvents
        else allEvents.filter { it.category == selectedCategory }
    }

    val dateFormat = remember { SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.background
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Events (${allEvents.size})") },
                icon = { Icon(Icons.Filled.History, contentDescription = null) }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Intruder (${selfies.size})") },
                icon = { Icon(Icons.Filled.CameraAlt, contentDescription = null) }
            )
        }

        if (selectedTab == 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("All") }
                )
                EventCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat.name,
                        onClick = { selectedCategory = cat.name },
                        label = { Text(cat.label) }
                    )
                }
            }

            if (filteredEvents.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Icon(
                            Icons.Filled.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("No Security Events", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Failed PIN attempts and guard alerts appear here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredEvents, key = { it.localId }) { evt ->
                        EventItemCard(
                            event = evt,
                            formattedTime = dateFormat.format(Date(evt.timestampMillis)),
                            onPhotoClick = { path -> previewPhotoPath = path }
                        )
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Intruder Photos", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Captured automatically after failed PINs",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Button(
                        onClick = { viewModel.captureTestIntruderSelfie(lifecycleOwner) },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("test_intruder_camera_btn")
                    ) {
                        Text("Test Camera")
                    }
                }

                if (selfies.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                            Icon(
                                Icons.Filled.CameraAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text("No Intruder Photos", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "Tap Test Camera to verify front-camera capture.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 156.dp),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(selfies, key = { it.localId }) { item ->
                            val path = item.photoPath ?: return@items
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { previewPhotoPath = path }
                            ) {
                                Column {
                                    AsyncImage(
                                        model = File(path),
                                        contentDescription = item.title,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(150.dp),
                                        contentScale = ContentScale.Crop
                                    )
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = dateFormat.format(Date(item.timestampMillis)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (previewPhotoPath != null) {
        AlertDialog(
            onDismissRequest = { previewPhotoPath = null },
            confirmButton = {
                TextButton(onClick = { previewPhotoPath = null }) { Text("Close") }
            },
            title = { Text("Intruder Photo") },
            text = {
                AsyncImage(
                    model = File(previewPhotoPath!!),
                    contentDescription = "Captured intruder photo",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .clip(RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.Crop
                )
            }
        )
    }
}

@Composable
private fun EventItemCard(
    event: LocalSecurityEventEntity,
    formattedTime: String,
    onPhotoClick: (String) -> Unit,
) {
    val sevColor = when (EventSeverity.fromRaw(event.severity)) {
        EventSeverity.CRITICAL -> MaterialTheme.colorScheme.error
        EventSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
        EventSeverity.INFO -> MaterialTheme.colorScheme.primary
    }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(sevColor)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = event.title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = event.category,
                        style = MaterialTheme.typography.labelSmall,
                        color = sevColor
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = event.details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!event.photoPath.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(10.dp))
                AsyncImage(
                    model = File(event.photoPath),
                    contentDescription = "Intruder thumbnail",
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onPhotoClick(event.photoPath) },
                    contentScale = ContentScale.Crop
                )
            }
        }
    }
}

// Protection Modules Hub
@Composable
fun GuardsHubScreen(
    viewModel: DeviceGuardViewModel,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val isAlarmActive by viewModel.isAlarmActive.collectAsStateWithLifecycle()

    val modules = listOf(
        FeatureTile("Location Tracking", "GPS coordinates & history", Icons.Filled.MyLocation, AppRoute.LocationTracking, hardware.hasLocationPermission, MaterialTheme.colorScheme.secondary, "guard_location"),
        FeatureTile("Security Alarm", if (isAlarmActive) "Active" else "Tone, volume & vibration", Icons.Filled.NotificationsActive, AppRoute.SecurityAlarm, isAlarmActive, MaterialTheme.colorScheme.tertiary, "guard_alarm"),
        FeatureTile("Motion Detection", if (settings.motionGuardArmed) "Armed" else "Movement alarm", Icons.AutoMirrored.Filled.DirectionsRun, AppRoute.MotionTheft, settings.motionGuardArmed, MaterialTheme.colorScheme.primary, "guard_motion"),
        FeatureTile("SIM Protection", if (settings.simGuardArmed) "Locked" else "Detect SIM swap", Icons.Filled.SimCard, AppRoute.SimProtection, settings.simGuardArmed, MaterialTheme.colorScheme.tertiary, "guard_sim"),
        FeatureTile("USB Protection", if (settings.usbGuardArmed) "Monitoring" else "Detect USB connections", Icons.Filled.Usb, AppRoute.UsbProtection, settings.usbGuardArmed, MaterialTheme.colorScheme.primary, "guard_usb"),
        FeatureTile("Battery Protection", "${hardware.battery.levelPercent}% • Alert at ${settings.lowBatteryThreshold}%", Icons.Filled.BatteryChargingFull, AppRoute.BatteryProtection, settings.batteryGuardArmed, MaterialTheme.colorScheme.secondary, "guard_battery"),
        FeatureTile("Anti-Uninstall", if (hardware.isDeviceAdminActive) "Admin Active" else "Device Admin protection", Icons.Filled.AdminPanelSettings, AppRoute.AntiUninstall, hardware.isDeviceAdminActive, MaterialTheme.colorScheme.primary, "guard_admin"),
        FeatureTile("Emergency SOS", "Trusted contacts & GPS alert", Icons.Filled.Sos, AppRoute.EmergencySos, true, MaterialTheme.colorScheme.error, "guard_sos"),
        FeatureTile("App Lock", if (settings.appLockEnabled) "${settings.lockedPackages.size} apps locked" else "PIN & biometric lock", Icons.Filled.Lock, AppRoute.AppLock, settings.appLockEnabled, MaterialTheme.colorScheme.secondary, "guard_applock"),
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text("Protection Modules", style = MaterialTheme.typography.headlineMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Manage active security guards",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(modules, key = { it.testTag }) { mod ->
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    1.dp,
                    if (mod.active) mod.accent.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onNavigate(mod.route) }
                    .testTag(mod.testTag)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(mod.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(mod.icon, contentDescription = mod.title, tint = mod.accent)
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mod.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            mod.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusBadge(
                        text = if (mod.active) "ACTIVE" else "OFF",
                        active = mod.active
                    )
                }
            }
        }
    }
}
