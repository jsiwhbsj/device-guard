package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class EventCategory(val label: String) {
    INTRUDER("Intruder"),
    PIN_AUTH("PIN Auth"),
    MOTION("Motion Theft"),
    SIM("SIM Guard"),
    USB("USB Guard"),
    BATTERY("Battery"),
    SOS("Emergency SOS"),
    APP_LOCK("App Lock"),
    BACKUP("Backup"),
    SYSTEM("System");

    companion object {
        fun fromRaw(raw: String?): EventCategory =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

enum class EventSeverity(val label: String) {
    INFO("Info"),
    WARNING("Warning"),
    CRITICAL("Critical");

    companion object {
        fun fromRaw(raw: String?): EventSeverity =
            entries.firstOrNull { it.name == raw } ?: INFO
    }
}

enum class AlertDeliveryStatus(val label: String) {
    DISPATCHED("Dispatched"),
    QUEUED_IN_CLOUD("Saved in Cloud"),
    FAILED("Failed"),
    LOCAL_INTENT("Email App Opened");

    companion object {
        fun fromRaw(raw: String?): AlertDeliveryStatus =
            entries.firstOrNull { it.name == raw } ?: QUEUED_IN_CLOUD
    }
}

@Keep
@IgnoreExtraProperties
data class UserSecurityProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val pinConfigured: Boolean = false,
    val pinLength: Int = 4,
    val biometricEnabled: Boolean = false,
    val intruderThreshold: Int = 3,
    val autoAlarmOnIntruder: Boolean = true,
    val motionGuardArmed: Boolean = false,
    val simGuardArmed: Boolean = false,
    val usbGuardArmed: Boolean = false,
    val batteryGuardArmed: Boolean = true,
    val lowBatteryThreshold: Int = 15,
    val appLockEnabled: Boolean = false,
    val alertEmail: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class SecurityEvent(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = EventCategory.SYSTEM.name,
    val severity: String = EventSeverity.INFO.name,
    val title: String = "",
    val details: String = "",
    val photoPath: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class LocationRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Double = 0.0,
    val provider: String = "fused",
    val address: String? = null,
    val triggerSource: String = "MANUAL_CHECK",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class EmergencyContact(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val phone: String = "",
    val email: String? = null,
    val relationship: String = "Family",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class EmailAlertRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val recipientEmail: String = "",
    val subject: String = "",
    val body: String = "",
    val eventCategory: String = EventCategory.SYSTEM.name,
    val deliveryStatus: String = AlertDeliveryStatus.QUEUED_IN_CLOUD.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class EncryptedBackup(
    @DocumentId val id: String = "",
    val userId: String = "",
    val label: String = "",
    val ciphertextBase64: String = "",
    val ivBase64: String = "",
    val saltBase64: String = "",
    val algorithm: String = "AES-256-GCM",
    val itemCount: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)
