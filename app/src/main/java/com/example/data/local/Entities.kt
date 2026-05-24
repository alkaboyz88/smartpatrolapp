package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Index

@Entity(
    tableName = "users",
    indices = [Index(value = ["email"], unique = true)]
)
data class UserEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val fullName: String,
    val instansi: String,
    val workerId: String,
    val email: String,
    val password: String,
    val phone: String,
    val photoPath: String? = null,
    val isApproved: Boolean = false,
    val role: String = "PETUGAS",
    val vesselName: String? = null,
    val dutyStatus: String = "PENDING", // PENDING, OFF_DUTY, ON_DUTY
    val adminStateDirty: Boolean = false,
    val adminStateUpdatedAt: Long = 0L
)

@Entity(
    tableName = "checkpoints",
    indices = [Index(value = ["vesselName"])]
)
data class CheckpointEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val vesselName: String = "MT SINDANG",
    val title: String,
    val status: String, // "PENDING", "AMAN", "TEMUAN", "MISSED"
    val timestamp: Long? = null, // Real NTP synchronized time
    val photoPath: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val isOfflineSubmit: Boolean = false,
    val findingDescription: String? = null,
    val findingCause: String? = null,
    val findingFollowup: String? = null,
    val isDirty: Boolean = false,
    val photoPathsJson: String? = null
)

@Entity(tableName = "vessels")
data class VesselEntity(
    @PrimaryKey val name: String, // UNIQUE Vessel Name
    val type: String = "Crude Oil Product Cargo Carrier",
    val portOfRegistry: String = "Jakarta, Indonesia",
    val breadthLength: String = "82.4 m / 18.5 m",
    val imoNumber: String = "IMO 9726359",
    val yearBuilt: String = "2018",
    val receiveSos: Boolean = true
)

@Entity(tableName = "vessel_documents")
data class VesselDocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val vesselName: String,
    val docName: String,
    val fileSize: String,
    val fileType: String = "PDF"
)

@Entity(tableName = "history_shifts")
data class HistoryShiftEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val dateText: String,
    val shipName: String,
    val shiftName: String,
    val timeRangeText: String,
    val weatherCondition: String,
    val weatherTemp: Double,
    val weatherWind: Double,
    val amanCount: Int,
    val temuanCount: Int,
    val missedCount: Int,
    val operatorName: String
)

@Entity(
    tableName = "findings",
    indices = [Index(value = ["vesselName"]), Index(value = ["isSynced"])]
)
data class FindingEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val checkpointId: Int,
    val title: String,
    val description: String,
    val cause: String,
    val followup: String,
    val photoPath: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val timestamp: Long, // NTP synchronized
    val isOffline: Boolean,
    val isSynced: Boolean = false,
    val vesselName: String = "MT SINDANG",
    val isResolved: Boolean = false, // PIC can close/resolve findings
    val pIcNotes: String? = null, // Notes when resolved by PIC
    // Sumber temuan — menentukan warna border di UI:
    // "PATROL" → kuning (dari saveTemuanCheck di checkpoint patroli)
    // "LAPOR_BARU" → ungu (dari LaporBaruScreen)
    // "SOS" → merah (dari SOS yang dipromosikan ke temuan)
    val source: String = "PATROL",
    val clientId: String? = null,
    val remoteId: String? = null,
    val reporterName: String? = null,
    val photoPathsJson: String? = null
)

@Entity(tableName = "sos_alerts")
data class SosAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val senderName: String,
    val timestamp: Long,
    val latitude: Double,
    val longitude: Double,
    val vesselName: String,
    val isResolved: Boolean = false
)

@Entity(tableName = "notifications")
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val type: String, // "PENDING", "TEMUAN", "SOS"
    val title: String,
    val message: String,
    val timestamp: Long,
    val isRead: Boolean = false
)

/**
 * Single-row table (id always = 0) menyimpan state shift aktif.
 * startElapsedRealtime → SystemClock.elapsedRealtime() saat shift dimulai (monotonic, anti-manipulasi user).
 * startWallClock      → NTP-synced epoch millis saat shift dimulai (fallback bila device reboot).
 * durationMs          → durasi shift (default 3 jam).
 */
@Entity(tableName = "shift_state")
data class ShiftStateEntity(
    @PrimaryKey val id: Int = 0,
    val startElapsedRealtime: Long,
    val startWallClock: Long,
    val durationMs: Long = 10_800_000L,
    val vesselName: String? = null
)

@Entity(
    tableName = "finding_updates",
    indices = [Index(value = ["findingClientId"])]
)
data class FindingUpdateEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val clientId: String,
    val findingClientId: String,
    val text: String,
    val photoPath: String? = null,
    val operatorName: String,
    val timestamp: Long,
    val isCloseAction: Boolean = false,
    val isSynced: Boolean = false
)
