package com.example.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.GuardSurfaceCard
import com.example.ui.components.MetricRow
import com.example.ui.components.StatusBadge
import com.example.ui.components.StepRow
import com.example.ui.viewmodel.DeviceGuardViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun openMapCoordinates(
    context: Context,
    lat: Double,
    lon: Double,
    onError: (String) -> Unit,
) {
    val geoUri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(Device+Guard)")
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, geoUri))
    } catch (_: ActivityNotFoundException) {
        val webUri = Uri.parse("https://maps.google.com/?q=$lat,$lon")
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, webUri))
        } catch (_: ActivityNotFoundException) {
            onError("No Maps or browser app installed to open coordinates.")
        }
    }
}

@Composable
private fun RefreshOnResume(onResume: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

// Feature 7: Location Tracking — GPS location and location history
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationTrackingScreen(
    viewModel: DeviceGuardViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val locations by viewModel.localLocations.collectAsStateWithLifecycle()
    val lastFix by viewModel.lastGpsFix.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()

    val dateFormat = remember { SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()) }

    val radarSweep = rememberInfiniteTransition(label = "radar")
    val angle by radarSweep.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing)),
        label = "radar_angle"
    )

    val latestLat = lastFix?.latitude ?: locations.firstOrNull()?.latitude
    val latestLon = lastFix?.longitude ?: locations.firstOrNull()?.longitude
    val latestAddr = lastFix?.address ?: locations.firstOrNull()?.address

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Location Tracking") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val primaryColor = MaterialTheme.colorScheme.primary
                        val secondaryColor = MaterialTheme.colorScheme.secondary
                        Canvas(modifier = Modifier.size(86.dp)) {
                            val r = size.minDimension / 2f
                            drawCircle(primaryColor.copy(alpha = 0.24f), radius = r, style = Stroke(2f))
                            drawCircle(primaryColor.copy(alpha = 0.18f), radius = r * 0.65f, style = Stroke(2f))
                            drawCircle(primaryColor.copy(alpha = 0.18f), radius = r * 0.3f, style = Stroke(2f))
                            rotate(angle) {
                                drawLine(
                                    color = primaryColor,
                                    start = center,
                                    end = Offset(center.x, center.y - r),
                                    strokeWidth = 3f
                                )
                            }
                            if (latestLat != null) {
                                drawCircle(secondaryColor, radius = 5.dp.toPx(), center = Offset(center.x + 14f, center.y - 12f))
                            }
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (latestLat != null) "Current Coordinates" else "No Fix Recorded",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (latestLat != null && latestLon != null)
                                    "%.6f, %.6f".format(latestLat, latestLon)
                                else if (!hardware.hasLocationPermission)
                                    "Location permission required"
                                else "Tap Fetch GPS below",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (!latestAddr.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = latestAddr,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { viewModel.captureGpsLocation("MANUAL_CHECK") },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("fetch_gps_button")
                    ) {
                        Icon(Icons.Filled.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Fetch GPS")
                    }
                    OutlinedButton(
                        onClick = {
                            if (latestLat != null && latestLon != null) {
                                openMapCoordinates(context, latestLat, latestLon) { msg ->
                                    viewModel.showMessage(msg)
                                }
                            }
                        },
                        enabled = latestLat != null && latestLon != null,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("open_in_maps_button")
                    ) {
                        Icon(Icons.Filled.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open Maps")
                    }
                }
            }

            item {
                GuardSurfaceCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Background Tracking", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Record periodic GPS updates",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.liveTrackingEnabled,
                            onCheckedChange = { viewModel.setLiveTracking(it) },
                            modifier = Modifier.testTag("live_tracking_switch")
                        )
                    }
                }
            }

            item {
                Text("Location History (${locations.size})", style = MaterialTheme.typography.titleMedium)
            }

            if (locations.isEmpty()) {
                item {
                    GuardSurfaceCard {
                        Text(
                            text = "No locations recorded yet. Tap Fetch GPS to save coordinates.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(locations, key = { it.localId }) { loc ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "%.6f, %.6f".format(loc.latitude, loc.longitude),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (!loc.address.isNullOrBlank()) {
                                    Text(loc.address, style = MaterialTheme.typography.bodySmall)
                                }
                                Text(
                                    text = "${loc.triggerSource} • ±${loc.accuracyMeters.toInt()}m • ${dateFormat.format(Date(loc.timestampMillis))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = {
                                    openMapCoordinates(context, loc.latitude, loc.longitude) { msg ->
                                        viewModel.showMessage(msg)
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.Map, contentDescription = "Open in Maps")
                            }
                        }
                    }
                }
            }
        }
    }
}

// Feature 8: Security Alarm — alarm sounds, volume and vibration
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityAlarmScreen(
    viewModel: DeviceGuardViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isAlarmActive by viewModel.isAlarmActive.collectAsStateWithLifecycle()
    var volumeSlider by remember(settings.alarmVolumePercent) { mutableFloatStateOf(settings.alarmVolumePercent.toFloat()) }

    val pulse = rememberInfiniteTransition(label = "alarm_pulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (isAlarmActive) 1.1f else 1f,
        animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse),
        label = "alarm_scale"
    )

    val tones = listOf("System", "Sweep", "Klaxon")

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Security Alarm") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size((132 * pulseScale).dp)
                    .clip(CircleShape)
                    .background(
                        if (isAlarmActive) MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    )
                    .border(
                        width = 2.dp,
                        color = if (isAlarmActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.NotificationsActive,
                    contentDescription = "Security Alarm",
                    tint = if (isAlarmActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(52.dp)
                )
            }

            Button(
                onClick = {
                    if (isAlarmActive) viewModel.stopAlarm()
                    else viewModel.triggerAlarm("Manual Security Alarm")
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isAlarmActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("toggle_alarm_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = if (isAlarmActive) "Stop Alarm" else "Trigger Alarm",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            GuardSurfaceCard {
                Text("Alarm Tone", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tones.forEachIndexed { idx, label ->
                        FilterChip(
                            selected = settings.alarmToneIndex == idx,
                            onClick = {
                                viewModel.updateAlarmConfig(idx, volumeSlider.toInt(), settings.alarmVibrationEnabled)
                            },
                            label = { Text(label) }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Text("Alarm Volume: ${volumeSlider.toInt()}%", style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = volumeSlider,
                    onValueChange = { volumeSlider = it },
                    onValueChangeFinished = {
                        viewModel.updateAlarmConfig(settings.alarmToneIndex, volumeSlider.toInt(), settings.alarmVibrationEnabled)
                    },
                    valueRange = 20f..100f
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Vibration", style = MaterialTheme.typography.titleMedium)
                        Text("Vibrate during alarm", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.alarmVibrationEnabled,
                        onCheckedChange = {
                            viewModel.updateAlarmConfig(settings.alarmToneIndex, volumeSlider.toInt(), it)
                        }
                    )
                }
            }
        }
    }
}

// Feature 10: SIM Protection — SIM change detection where Android permits
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SimProtectionScreen(
    viewModel: DeviceGuardViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val sim = hardware.sim

    RefreshOnResume { viewModel.refreshHardwareSnapshot() }
    LaunchedEffect(Unit) { viewModel.refreshHardwareSnapshot() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("SIM Protection") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refreshHardwareSnapshot() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh SIM State")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GuardSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.SimCard, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("SIM Status", style = MaterialTheme.typography.titleLarge)
                    }
                    StatusBadge(
                        text = if (sim.simPresent) "READY" else "NONE",
                        active = sim.simPresent
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                MetricRow("State", sim.simStateLabel)
                MetricRow("Carrier", sim.carrierName)
                MetricRow("Country", sim.countryIso.ifBlank { "N/A" })
                MetricRow("Active Slots", sim.activeSlots.toString())
                MetricRow("Fingerprint", sim.fingerprint)
                MetricRow(
                    "Trusted SIM",
                    if (settings.trustedSimFingerprint.isNotEmpty())
                        "${settings.trustedSimCarrier} (${settings.trustedSimFingerprint})"
                    else "Not set"
                )
            }

            GuardSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("SIM Change Alerts", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Alert if SIM card or carrier changes",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.simGuardArmed,
                        onCheckedChange = { viewModel.armSimProtection(it) },
                        modifier = Modifier.testTag("sim_guard_switch")
                    )
                }
            }

            Button(
                onClick = { viewModel.armSimProtection(true) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("lock_sim_baseline_btn")
            ) {
                Text("Set Current SIM as Trusted")
            }

            OutlinedButton(
                onClick = { viewModel.verifySimIntegrityNow() },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("verify_sim_now_btn")
            ) {
                Text("Verify SIM Now")
            }
        }
    }
}

// Feature 14: Motion & Theft Detection — detect unauthorized movement
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MotionTheftScreen(
    viewModel: DeviceGuardViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sample by viewModel.motionSample.collectAsStateWithLifecycle()
    val history = remember { mutableStateListOf<Float>() }
    var countdown by remember { mutableIntStateOf(0) }

    LaunchedEffect(sample.deltaMagnitude) {
        history.add(sample.deltaMagnitude.coerceAtMost(15f))
        if (history.size > 48) history.removeAt(0)
    }

    LaunchedEffect(countdown) {
        if (countdown > 0) {
            delay(1000L)
            countdown--
            if (countdown == 0) {
                viewModel.setMotionGuard(true, settings.motionSensitivity)
            }
        }
    }

    val threshold = when (settings.motionSensitivity) {
        1 -> 6.0f
        3 -> 2.0f
        else -> 3.6f
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Motion Detection") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            GuardSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.DirectionsRun, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Accelerometer", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "%.2f m/s²".format(sample.deltaMagnitude),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (sample.deltaMagnitude > threshold) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                    )
                }
                val lineColor = MaterialTheme.colorScheme.primary
                val threshColor = MaterialTheme.colorScheme.error
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    val threshY = size.height - (threshold / 15f) * size.height
                    drawLine(
                        color = threshColor.copy(alpha = 0.65f),
                        start = Offset(0f, threshY),
                        end = Offset(size.width, threshY),
                        strokeWidth = 2f
                    )
                    if (history.size >= 2) {
                        val path = Path()
                        val stepX = size.width / 47f
                        history.forEachIndexed { idx, v ->
                            val x = idx * stepX
                            val y = size.height - (v / 15f) * size.height
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path = path, color = lineColor, style = Stroke(width = 4f))
                    }
                }
                Text(
                    text = "X: %.2f  Y: %.2f  Z: %.2f • Limit: %.1f m/s²".format(
                        sample.x, sample.y, sample.z, threshold
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            GuardSurfaceCard {
                Text("Sensitivity", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "Low", 2 to "Medium", 3 to "High").forEach { (level, label) ->
                        FilterChip(
                            selected = settings.motionSensitivity == level,
                            onClick = { viewModel.setMotionGuard(settings.motionGuardArmed, level) },
                            label = { Text(label) }
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                StepRow(1, "Select detection sensitivity")
                StepRow(2, "Tap Arm Motion Guard")
                StepRow(3, "Place device flat within 5 seconds")
            }

            Button(
                onClick = {
                    if (settings.motionGuardArmed) {
                        countdown = 0
                        viewModel.setMotionGuard(false, settings.motionSensitivity)
                    } else if (countdown == 0) {
                        countdown = 5
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (settings.motionGuardArmed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("arm_motion_guard_btn"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    when {
                        settings.motionGuardArmed -> "Disarm Motion Guard"
                        countdown > 0 -> "Arming in ${countdown}s..."
                        else -> "Arm Motion Guard"
                    }
                )
            }
        }
    }
}

// Feature 15: Battery Protection — battery status and low-battery alerts
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatteryProtectionScreen(
    viewModel: DeviceGuardViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val bat = hardware.battery
    var thresholdSlider by remember(settings.lowBatteryThreshold) { mutableFloatStateOf(settings.lowBatteryThreshold.toFloat()) }

    RefreshOnResume { viewModel.refreshHardwareSnapshot() }
    LaunchedEffect(Unit) { viewModel.refreshHardwareSnapshot() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Battery Protection") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refreshHardwareSnapshot() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh Battery")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            GuardSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.BatteryChargingFull, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("${bat.levelPercent}%", style = MaterialTheme.typography.headlineMedium)
                    }
                    StatusBadge(text = bat.chargingSource.uppercase(), active = bat.chargingSource != "Battery")
                }
                LinearProgressIndicator(
                    progress = { (bat.levelPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
                MetricRow("Health", bat.healthLabel)
                MetricRow("Temperature", "%.1f °C".format(bat.temperatureCelsius))
                MetricRow("Voltage", "${bat.voltageMv} mV")
                MetricRow("Technology", bat.technology)
            }

            GuardSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Low-Battery Alert", style = MaterialTheme.typography.titleMedium)
                        Text("Notify and log GPS below threshold", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.batteryGuardArmed,
                        onCheckedChange = {
                            viewModel.setBatteryGuard(it, thresholdSlider.toInt(), settings.alarmOnChargerUnplug)
                        }
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Text("Threshold: ${thresholdSlider.toInt()}%", style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = thresholdSlider,
                    onValueChange = { thresholdSlider = it },
                    onValueChangeFinished = {
                        viewModel.setBatteryGuard(settings.batteryGuardArmed, thresholdSlider.toInt(), settings.alarmOnChargerUnplug)
                    },
                    valueRange = 5f..40f
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Charger Unplug Alarm", style = MaterialTheme.typography.titleMedium)
                        Text("Sound alarm when charger disconnects", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.alarmOnChargerUnplug,
                        onCheckedChange = {
                            viewModel.setBatteryGuard(settings.batteryGuardArmed, thresholdSlider.toInt(), it)
                        }
                    )
                }
            }
        }
    }
}

// Feature 16: Anti-Uninstall Protection — DevicePolicyManager API
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AntiUninstallScreen(
    viewModel: DeviceGuardViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()

    val adminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshHardwareSnapshot()
    }

    RefreshOnResume { viewModel.refreshHardwareSnapshot() }
    LaunchedEffect(Unit) { viewModel.refreshHardwareSnapshot() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Anti-Uninstall") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            GuardSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            tint = if (hardware.isDeviceAdminActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("Device Admin", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = if (hardware.isDeviceAdminActive) "Uninstall blocked" else "Not active",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    StatusBadge(
                        text = if (hardware.isDeviceAdminActive) "ACTIVE" else "OFF",
                        active = hardware.isDeviceAdminActive
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                StepRow(1, "Activate Device Admin below")
                StepRow(2, "App removal stays blocked until deactivated")
            }

            if (!hardware.isDeviceAdminActive) {
                Button(
                    onClick = {
                        val intent = com.example.security.DeviceTelemetryMonitor(context).buildEnableDeviceAdminIntent()
                        adminLauncher.launch(intent)
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("activate_device_admin_btn")
                ) {
                    Text("Activate Device Admin")
                }
            } else {
                Button(
                    onClick = {
                        val locked = viewModel.lockDeviceImmediately()
                        if (!locked) viewModel.showMessage("Device Admin required to lock screen.")
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("lock_device_now_btn")
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Lock Screen Now")
                }

                OutlinedButton(
                    onClick = {
                        com.example.security.DeviceTelemetryMonitor(context).deactivateDeviceAdmin()
                        viewModel.refreshHardwareSnapshot()
                        viewModel.showMessage("Device Admin deactivated.")
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("deactivate_device_admin_btn")
                ) {
                    Text("Deactivate Device Admin")
                }
            }

            OutlinedButton(
                onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                        .onFailure { viewModel.showMessage("Unable to open system security settings.") }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("System Security Settings")
            }
        }
    }
}

// Feature 17: USB Protection — detect USB connection events where Android permits
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsbProtectionScreen(
    viewModel: DeviceGuardViewModel,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hardware by viewModel.hardware.collectAsStateWithLifecycle()
    val usb = hardware.usb

    RefreshOnResume { viewModel.refreshHardwareSnapshot() }
    LaunchedEffect(Unit) { viewModel.refreshHardwareSnapshot() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("USB Protection") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refreshHardwareSnapshot() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh USB")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.background)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            GuardSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("USB Status", style = MaterialTheme.typography.titleLarge)
                    }
                    StatusBadge(
                        text = if (usb.usbPlugged) "CONNECTED" else "CLEAR",
                        active = !usb.usbPlugged
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                MetricRow("Cable", if (usb.usbPlugged) "Connected" else "Disconnected")
                MetricRow("Data Link", if (usb.dataConnected) "Active" else "None")
                MetricRow("ADB Debugging", if (usb.adbEnabled) "On" else "Off")
                MetricRow("MTP Transfer", if (usb.mtpEnabled) "On" else "Off")
                MetricRow("Host Devices", usb.attachedDevicesCount.toString())
                usb.attachedDeviceNames.forEach { dev ->
                    Text(dev, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            GuardSurfaceCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("USB Connection Alerts", style = MaterialTheme.typography.titleMedium)
                        Text("Notify when USB cable connects", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.usbGuardArmed,
                        onCheckedChange = { viewModel.setUsbGuard(it, settings.alarmOnUntrustedUsb) },
                        modifier = Modifier.testTag("usb_guard_switch")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Alarm on USB Attach", style = MaterialTheme.typography.titleMedium)
                        Text("Sound alarm when USB cable connects", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.alarmOnUntrustedUsb,
                        onCheckedChange = { viewModel.setUsbGuard(settings.usbGuardArmed, it) }
                    )
                }
            }
        }
    }
}

@Composable
internal fun InfoKeyValue(label: String, value: String) {
    MetricRow(label = label, value = value)
}
