package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "local_security_events")
data class LocalSecurityEventEntity(
    @PrimaryKey(autoGenerate = true) val localId: Long = 0L,
    val remoteId: String = "",
    val category: String,
    val severity: String,
    val title: String,
    val details: String,
    val photoPath: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val timestampMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "local_location_records")
data class LocalLocationEntity(
    @PrimaryKey(autoGenerate = true) val localId: Long = 0L,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val provider: String,
    val address: String? = null,
    val triggerSource: String,
    val timestampMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "local_emergency_contacts")
data class LocalEmergencyContactEntity(
    @PrimaryKey(autoGenerate = true) val localId: Long = 0L,
    val name: String,
    val phone: String,
    val email: String? = null,
    val relationship: String,
    val timestampMillis: Long = System.currentTimeMillis(),
)

@Dao
interface SecurityEventDao {
    @Query("SELECT * FROM local_security_events ORDER BY timestampMillis DESC LIMIT 200")
    fun observeAllEvents(): Flow<List<LocalSecurityEventEntity>>

    @Query("SELECT * FROM local_security_events WHERE photoPath IS NOT NULL AND photoPath != '' ORDER BY timestampMillis DESC")
    fun observeIntruderSelfies(): Flow<List<LocalSecurityEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: LocalSecurityEventEntity): Long

    @Query("SELECT * FROM local_security_events ORDER BY timestampMillis DESC")
    suspend fun getAllEventsOnce(): List<LocalSecurityEventEntity>

    @Query("DELETE FROM local_security_events WHERE localId = :localId")
    suspend fun deleteById(localId: Long)

    @Query("DELETE FROM local_security_events")
    suspend fun clearAll()
}

@Dao
interface LocationDao {
    @Query("SELECT * FROM local_location_records ORDER BY timestampMillis DESC LIMIT 150")
    fun observeLocations(): Flow<List<LocalLocationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLocation(location: LocalLocationEntity): Long

    @Query("SELECT * FROM local_location_records ORDER BY timestampMillis DESC")
    suspend fun getAllLocationsOnce(): List<LocalLocationEntity>

    @Query("DELETE FROM local_location_records")
    suspend fun clearAll()
}

@Dao
interface EmergencyContactDao {
    @Query("SELECT * FROM local_emergency_contacts ORDER BY name ASC")
    fun observeContacts(): Flow<List<LocalEmergencyContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContact(contact: LocalEmergencyContactEntity): Long

    @Query("SELECT * FROM local_emergency_contacts ORDER BY name ASC")
    suspend fun getAllContactsOnce(): List<LocalEmergencyContactEntity>

    @Query("DELETE FROM local_emergency_contacts WHERE localId = :localId")
    suspend fun deleteById(localId: Long)

    @Query("DELETE FROM local_emergency_contacts")
    suspend fun clearAll()
}

@Database(
    entities = [
        LocalSecurityEventEntity::class,
        LocalLocationEntity::class,
        LocalEmergencyContactEntity::class,
    ],
    version = 1,
    exportSchema = false
)
abstract class DeviceGuardDatabase : RoomDatabase() {
    abstract fun securityEventDao(): SecurityEventDao
    abstract fun locationDao(): LocationDao
    abstract fun emergencyContactDao(): EmergencyContactDao

    companion object {
        @Volatile
        private var INSTANCE: DeviceGuardDatabase? = null

        fun getInstance(context: Context): DeviceGuardDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DeviceGuardDatabase::class.java,
                    "device_guard_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
