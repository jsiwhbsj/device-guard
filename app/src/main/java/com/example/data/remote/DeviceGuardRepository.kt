package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.model.EmailAlertRecord
import com.example.data.model.EmergencyContact
import com.example.data.model.EncryptedBackup
import com.example.data.model.EventCategory
import com.example.data.model.EventSeverity
import com.example.data.model.LocationRecord
import com.example.data.model.SecurityEvent
import com.example.data.model.UserSecurityProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class DeviceGuardRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun <T> Flow<T>.logFirestoreStreamErrors(uid: String, path: String): Flow<T> =
        this.catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val exceptionToLog = firestoreError ?: (error as? Exception)
            if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                handleFirestoreError(exceptionToLog, OperationType.LIST, path)
            }
            throw error
        }

    fun observeProfile(userId: String): Flow<UserSecurityProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        UserSecurityProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logFirestoreStreamErrors(uid, path)
        )
    }

    fun observeSecurityEvents(userId: String): Flow<List<SecurityEvent>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/security_events"
        emitAll(
            db.collection("users").document(uid).collection("security_events")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SecurityEvent::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logFirestoreStreamErrors(uid, path)
        )
    }

    fun observeLocationHistory(userId: String): Flow<List<LocationRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/location_history"
        emitAll(
            db.collection("users").document(uid).collection("location_history")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        LocationRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logFirestoreStreamErrors(uid, path)
        )
    }

    fun observeEmergencyContacts(userId: String): Flow<List<EmergencyContact>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/emergency_contacts"
        emitAll(
            db.collection("users").document(uid).collection("emergency_contacts")
                .orderBy("name", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        EmergencyContact::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logFirestoreStreamErrors(uid, path)
        )
    }

    fun observeEmailAlerts(userId: String): Flow<List<EmailAlertRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/email_alerts"
        emitAll(
            db.collection("users").document(uid).collection("email_alerts")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        EmailAlertRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logFirestoreStreamErrors(uid, path)
        )
    }

    fun observeEncryptedBackups(userId: String): Flow<List<EncryptedBackup>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch" }
        val path = "users/$uid/backups"
        emitAll(
            db.collection("users").document(uid).collection("backups")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(20)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        EncryptedBackup::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .logFirestoreStreamErrors(uid, path)
        )
    }

    suspend fun ensureUserProfile(
        email: String,
        displayName: String,
        pinConfigured: Boolean,
        pinLength: Int,
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val existingSnap = docRef.get().await()
            if (!existingSnap.exists()) {
                val safeEmail = email.take(200)
                val safeName = displayName.ifBlank { "Device Guard User" }.take(100)
                val safePinLen = if (pinLength == 6) 6 else 4
                val payload = mapOf(
                    "userId" to uid,
                    "email" to safeEmail,
                    "displayName" to safeName,
                    "pinConfigured" to pinConfigured,
                    "pinLength" to safePinLen,
                    "biometricEnabled" to false,
                    "intruderThreshold" to 3,
                    "autoAlarmOnIntruder" to true,
                    "motionGuardArmed" to false,
                    "simGuardArmed" to false,
                    "usbGuardArmed" to false,
                    "batteryGuardArmed" to true,
                    "lowBatteryThreshold" to 15,
                    "appLockEnabled" to false,
                    "alertEmail" to safeEmail,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateProfileFields(fields: Map<String, Any>): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val allowedKeys = setOf(
                "email", "displayName", "pinConfigured", "pinLength",
                "biometricEnabled", "intruderThreshold", "autoAlarmOnIntruder",
                "motionGuardArmed", "simGuardArmed", "usbGuardArmed",
                "batteryGuardArmed", "lowBatteryThreshold", "appLockEnabled",
                "alertEmail"
            )
            val safeUpdates = fields.filterKeys { it in allowedKeys }.toMutableMap()
            safeUpdates["updatedAt"] = FieldValue.serverTimestamp()
            try {
                docRef.update(safeUpdates).await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                    val user = auth.currentUser
                    ensureUserProfile(
                        email = user?.email.orEmpty(),
                        displayName = user?.displayName.orEmpty(),
                        pinConfigured = (safeUpdates["pinConfigured"] as? Boolean) ?: false,
                        pinLength = (safeUpdates["pinLength"] as? Int) ?: 4
                    )
                    docRef.update(safeUpdates).await()
                } else {
                    throw e
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun logSecurityEvent(
        category: EventCategory,
        severity: EventSeverity,
        title: String,
        details: String,
        photoPath: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/security_events"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("security_events").document()
            docPath = docRef.path
            val safeTitle = title.trim().ifBlank { "Security Event" }.take(140)
            val safeDetails = details.trim().take(1000)
            val payload = mutableMapOf<String, Any?>(
                "userId" to uid,
                "category" to category.name,
                "severity" to severity.name,
                "title" to safeTitle,
                "details" to safeDetails,
                "photoPath" to photoPath?.take(300),
                "latitude" to latitude?.coerceIn(-90.0, 90.0),
                "longitude" to longitude?.coerceIn(-180.0, 180.0),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteSecurityEvent(eventId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/security_events/$eventId"
        return try {
            val uid = requireUserId()
            require(eventId.isNotBlank())
            val docRef = db.collection("users").document(uid).collection("security_events").document(eventId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveLocationRecord(
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double,
        provider: String,
        address: String?,
        triggerSource: String,
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/location_history"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("location_history").document()
            docPath = docRef.path
            val payload = mutableMapOf<String, Any?>(
                "userId" to uid,
                "latitude" to latitude.coerceIn(-90.0, 90.0),
                "longitude" to longitude.coerceIn(-180.0, 180.0),
                "accuracyMeters" to accuracyMeters.coerceAtLeast(0.0),
                "provider" to provider.ifBlank { "fused" }.take(40),
                "address" to address?.take(300),
                "triggerSource" to triggerSource.ifBlank { "MANUAL" }.take(60),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addEmergencyContact(
        name: String,
        phone: String,
        email: String?,
        relationship: String,
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/emergency_contacts"
        return try {
            val uid = requireUserId()
            val cleanName = name.trim().take(80)
            val cleanPhone = phone.trim().take(30)
            val cleanRel = relationship.trim().ifBlank { "Trusted" }.take(50)
            require(cleanName.isNotEmpty() && cleanPhone.isNotEmpty()) {
                "Contact name and phone number are required."
            }
            val docRef = db.collection("users").document(uid).collection("emergency_contacts").document()
            docPath = docRef.path
            val payload = mutableMapOf<String, Any?>(
                "userId" to uid,
                "name" to cleanName,
                "phone" to cleanPhone,
                "email" to email?.trim()?.takeIf { it.isNotEmpty() }?.take(200),
                "relationship" to cleanRel,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteEmergencyContact(contactId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/emergency_contacts/$contactId"
        return try {
            val uid = requireUserId()
            require(contactId.isNotBlank())
            val docRef = db.collection("users").document(uid).collection("emergency_contacts").document(contactId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveEmailAlert(
        recipientEmail: String,
        subject: String,
        body: String,
        eventCategory: String,
        deliveryStatus: String,
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/email_alerts"
        return try {
            val uid = requireUserId()
            val cleanRecipient = recipientEmail.trim().take(200)
            val cleanSubject = subject.trim().take(160)
            val cleanBody = body.trim().take(2000)
            require(cleanRecipient.isNotEmpty() && cleanSubject.isNotEmpty() && cleanBody.isNotEmpty()) {
                "Recipient, subject, and body are required."
            }
            val docRef = db.collection("users").document(uid).collection("email_alerts").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "recipientEmail" to cleanRecipient,
                "subject" to cleanSubject,
                "body" to cleanBody,
                "eventCategory" to eventCategory.ifBlank { "SYSTEM" }.take(40),
                "deliveryStatus" to deliveryStatus,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveEncryptedBackup(
        label: String,
        ciphertextBase64: String,
        ivBase64: String,
        saltBase64: String,
        algorithm: String,
        itemCount: Int,
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/backups"
        return try {
            val uid = requireUserId()
            val cleanLabel = label.trim().ifBlank { "Backup" }.take(100)
            require(ciphertextBase64.length <= 500_000) { "Backup exceeds cloud document limit." }
            val docRef = db.collection("users").document(uid).collection("backups").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "label" to cleanLabel,
                "ciphertextBase64" to ciphertextBase64,
                "ivBase64" to ivBase64,
                "saltBase64" to saltBase64,
                "algorithm" to algorithm.take(50),
                "itemCount" to itemCount.coerceAtLeast(0),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteEncryptedBackup(backupId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/backups/$backupId"
        return try {
            val uid = requireUserId()
            require(backupId.isNotBlank())
            val docRef = db.collection("users").document(uid).collection("backups").document(backupId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
