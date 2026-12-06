package com.example.security

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.DeviceGuardApp
import com.example.data.model.EventCategory
import com.example.data.model.EventSeverity
import com.example.ui.components.PinIndicatorRow
import com.example.ui.components.PinKeypad
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.launch

class AppLockActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val lockedPackage = intent.getStringExtra(SecurityMonitorService.EXTRA_PACKAGE).orEmpty()
        val app = application as DeviceGuardApp
        val container = app.container

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Keep lock screen active until authenticated
                moveTaskToBack(true)
            }
        })

        setContent {
            val scope = rememberCoroutineScope()
            var pinLength by remember { mutableStateOf(4) }
            var biometricEnabled by remember { mutableStateOf(false) }
            var enteredPin by remember { mutableStateOf("") }
            var errorText by remember { mutableStateOf<String?>(null) }

            val canBiometric = remember { container.telemetryMonitor.canUseBiometrics() }

            fun launchBiometric() {
                val promptInfo = BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Unlock Protected App")
                    .setSubtitle("Verify identity to open $lockedPackage")
                    .setNegativeButtonText("Use PIN")
                    .setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            BiometricManager.Authenticators.BIOMETRIC_WEAK
                    )
                    .build()

                val prompt = BiometricPrompt(
                    this@AppLockActivity,
                    ContextCompat.getMainExecutor(this@AppLockActivity),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            scope.launch { container.preferences.resetFailedPinAttempts() }
                            SecurityMonitorService.notifyAppUnlocked(this@AppLockActivity, lockedPackage)
                            finish()
                        }
                    }
                )
                prompt.authenticate(promptInfo)
            }

            LaunchedEffect(Unit) {
                val settings = container.preferences.getSettings()
                pinLength = settings.pinLength
                biometricEnabled = settings.biometricEnabled && canBiometric
                if (biometricEnabled) {
                    launchBiometric()
                }
            }

            val darkTheme = remember { mutableStateOf(true) }
            LaunchedEffect(Unit) {
                darkTheme.value = container.preferences.getSettings().darkThemeEnabled
            }
            MyApplicationTheme(darkTheme = darkTheme.value) {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = "App Lock",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "App Locked",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (lockedPackage.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = lockedPackage,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(26.dp))
                        PinIndicatorRow(
                            pinLength = pinLength,
                            enteredCount = enteredPin.length,
                            isError = errorText != null
                        )
                        if (errorText != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = errorText!!,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        Spacer(modifier = Modifier.height(28.dp))
                        PinKeypad(
                            onDigit = { digit ->
                                if (enteredPin.length < pinLength) {
                                    errorText = null
                                    val next = enteredPin + digit
                                    enteredPin = next
                                    if (next.length == pinLength) {
                                        scope.launch {
                                            if (container.preferences.verifyPin(next)) {
                                                container.preferences.resetFailedPinAttempts()
                                                SecurityMonitorService.notifyAppUnlocked(
                                                    this@AppLockActivity,
                                                    lockedPackage
                                                )
                                                finish()
                                            } else {
                                                val fails = container.preferences.recordFailedPinAttempt()
                                                val settings = container.preferences.getSettings()
                                                enteredPin = ""
                                                errorText = "Incorrect PIN ($fails failed attempts)"
                                                if (fails >= settings.intruderThreshold) {
                                                    val photoFile = container.intruderCameraEngine
                                                        .captureIntruderSelfie(this@AppLockActivity)
                                                        .getOrNull()
                                                    container.recordSecurityEvent(
                                                        category = EventCategory.INTRUDER,
                                                        severity = EventSeverity.CRITICAL,
                                                        title = "App Lock Intruder Detected",
                                                        details = "$fails failed PIN attempts on locked app $lockedPackage",
                                                        photoPath = photoFile?.absolutePath,
                                                        alsoEmailAlert = true
                                                    )
                                                    if (settings.autoAlarmOnIntruder) {
                                                        container.alarmEngine.startAlarm(
                                                            reason = "App Lock Intruder Alert",
                                                            toneIndex = settings.alarmToneIndex,
                                                            volumePercent = settings.alarmVolumePercent,
                                                            enableVibration = settings.alarmVibrationEnabled
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            onBackspace = {
                                if (enteredPin.isNotEmpty()) {
                                    enteredPin = enteredPin.dropLast(1)
                                    errorText = null
                                }
                            },
                            showBiometricButton = biometricEnabled,
                            onBiometricClick = { launchBiometric() }
                        )
                    }
                }
            }
        }
    }
}
