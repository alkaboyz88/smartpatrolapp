package com.example.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Query("SELECT * FROM users WHERE email = :email LIMIT 1")
    suspend fun getUserByEmail(email: String): UserEntity?

    @Query("SELECT * FROM users ORDER BY id ASC")
    fun getAllUsersFlow(): Flow<List<UserEntity>>

    @Query("SELECT * FROM users ORDER BY id ASC")
    suspend fun getAllUsers(): List<UserEntity>

    // Petugas yang siap ditugaskan (sudah disetujui & status OFF_DUTY)
    @Query("SELECT * FROM users WHERE role = 'PETUGAS' AND isApproved = 1 AND dutyStatus = 'OFF_DUTY' ORDER BY fullName ASC")
    suspend fun getOffDutyPetugas(): List<UserEntity>

    @Query("SELECT * FROM users WHERE role = 'PETUGAS' AND isApproved = 1 AND dutyStatus = 'OFF_DUTY' ORDER BY fullName ASC")
    fun getOffDutyPetugasFlow(): Flow<List<UserEntity>>

    // Semua user yang sedang ON_DUTY di kapal tertentu — dipakai untuk push SOS internal
    @Query("SELECT * FROM users WHERE vesselName = :vessel AND dutyStatus = 'ON_DUTY'")
    suspend fun getActiveUsersByVessel(vessel: String): List<UserEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUser(user: UserEntity): Long

    @Update
    suspend fun updateUser(user: UserEntity)

    @Query("SELECT * FROM users WHERE adminStateDirty = 1")
    suspend fun getDirtyAdminUsers(): List<UserEntity>
}

@Dao
interface CheckpointDao {
    @Query("SELECT * FROM checkpoints ORDER BY id ASC")
    fun getCheckpointsFlow(): Flow<List<CheckpointEntity>>

    @Query("SELECT * FROM checkpoints ORDER BY id ASC")
    suspend fun getCheckpoints(): List<CheckpointEntity>

    @Query("SELECT * FROM checkpoints WHERE id = :id LIMIT 1")
    suspend fun getCheckpointById(id: Int): CheckpointEntity?

    @Query("SELECT * FROM checkpoints WHERE isDirty = 1 ORDER BY id ASC LIMIT :limit")
    suspend fun getDirtyCheckpoints(limit: Int = 50): List<CheckpointEntity>

    @Query("SELECT * FROM checkpoints WHERE vesselName = :vesselName ORDER BY id ASC")
    fun getCheckpointsFlowForVessel(vesselName: String): Flow<List<CheckpointEntity>>

    @Query("SELECT * FROM checkpoints WHERE vesselName = :vesselName ORDER BY id ASC")
    suspend fun getCheckpointsForVessel(vesselName: String): List<CheckpointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCheckpoints(checkpoints: List<CheckpointEntity>)

    @Update
    suspend fun updateCheckpoint(checkpoint: CheckpointEntity)

    @Query("UPDATE checkpoints SET isDirty = 0, isOfflineSubmit = 0 WHERE id IN (:ids)")
    suspend fun markCheckpointsSynced(ids: List<Int>)

    @Delete
    suspend fun deleteCheckpoint(checkpoint: CheckpointEntity)

    @Query("UPDATE checkpoints SET status = 'PENDING', timestamp = NULL, photoPath = NULL, latitude = NULL, longitude = NULL, isOfflineSubmit = 0, findingDescription = NULL, findingCause = NULL, findingFollowup = NULL, isDirty = 1 WHERE vesselName = :vesselName")
    suspend fun resetCheckpointsForVessel(vesselName: String)

    @Query("UPDATE checkpoints SET status = 'PENDING', timestamp = NULL, photoPath = NULL, latitude = NULL, longitude = NULL, isOfflineSubmit = 0, findingDescription = NULL, findingCause = NULL, findingFollowup = NULL, isDirty = 1")
    suspend fun resetAllCheckpoints()

    // Tandai semua checkpoint PENDING (belum di-patrol) jadi MISSED — dipakai saat shift rollover
    // sebelum reset, supaya HistoryShiftEntity tahu jumlah MISSED yang akurat dan UI tetap bisa
    // menampilkan status MISSED untuk shift sebelumnya.
    @Query("UPDATE checkpoints SET status = 'MISSED', isDirty = 1 WHERE vesselName = :vesselName AND status = 'PENDING'")
    suspend fun markPendingAsMissedForVessel(vesselName: String)

    @Query("SELECT COUNT(*) FROM checkpoints WHERE vesselName = :vesselName AND status = 'PENDING'")
    suspend fun countPendingForVessel(vesselName: String): Int
}

@Dao
interface FindingDao {
    @Query("SELECT * FROM findings ORDER BY timestamp DESC")
    fun getFindingsFlow(): Flow<List<FindingEntity>>

    @Query("SELECT * FROM findings WHERE vesselName = :vessel ORDER BY timestamp DESC")
    fun getFindingsFlowForVessel(vessel: String): Flow<List<FindingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFinding(finding: FindingEntity): Long

    @Update
    suspend fun updateFinding(finding: FindingEntity)

    @Query("SELECT * FROM findings WHERE isSynced = 0 LIMIT :limit")
    suspend fun getUnsyncedFindings(limit: Int = 100): List<FindingEntity>

    @Query("SELECT * FROM findings WHERE id = :id LIMIT 1")
    suspend fun getFindingById(id: Int): FindingEntity?

    @Query("SELECT * FROM findings WHERE checkpointId = :cpId ORDER BY id DESC LIMIT 1")
    suspend fun getLatestFindingByCheckpoint(cpId: Int): FindingEntity?

    @Query("SELECT * FROM findings ORDER BY id DESC")
    suspend fun getAllFindings(): List<FindingEntity>

    @Query("SELECT MAX(id) FROM findings")
    suspend fun getMaxFindingId(): Int?

    @Query("UPDATE findings SET isSynced = 1 WHERE id = :id")
    suspend fun markSynced(id: Int)

    @Query("DELETE FROM findings")
    suspend fun clearAllFindings()
}

@Dao
interface SosAlertDao {
    @Query("SELECT * FROM sos_alerts ORDER BY timestamp DESC")
    fun getSosAlertsFlow(): Flow<List<SosAlertEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSosAlert(sosAlert: SosAlertEntity): Long

    @Query("SELECT * FROM sos_alerts WHERE isResolved = 0")
    suspend fun getActiveSosAlerts(): List<SosAlertEntity>

    @Query("SELECT * FROM sos_alerts ORDER BY timestamp DESC")
    suspend fun getAllSos(): List<SosAlertEntity>

    @Query("SELECT MAX(id) FROM sos_alerts")
    suspend fun getMaxSosId(): Int?

    @Query("UPDATE sos_alerts SET isResolved = 1 WHERE id = :id")
    suspend fun resolveSosAlert(id: Int)

    @Query("DELETE FROM sos_alerts")
    suspend fun clearSosAlerts()
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications ORDER BY timestamp DESC")
    fun getNotificationsFlow(): Flow<List<NotificationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotification(notification: NotificationEntity)

    @Query("UPDATE notifications SET isRead = 1")
    suspend fun markAllAsRead()

    @Query("SELECT COUNT(*) FROM notifications WHERE isRead = 0")
    fun getUnreadCountFlow(): Flow<Int>

    @Query("DELETE FROM notifications")
    suspend fun clearNotifications()

    @Query("DELETE FROM notifications WHERE id NOT IN (SELECT id FROM notifications ORDER BY timestamp DESC LIMIT :keepCount)")
    suspend fun trimOldest(keepCount: Int)
}

@Dao
interface VesselDao {
    @Query("SELECT * FROM vessels ORDER BY name ASC")
    fun getAllVesselsFlow(): Flow<List<VesselEntity>>

    @Query("SELECT * FROM vessels ORDER BY name ASC")
    suspend fun getAllVessels(): List<VesselEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVessel(vessel: VesselEntity)

    @Query("SELECT * FROM vessels WHERE name = :name LIMIT 1")
    suspend fun getVesselByName(name: String): VesselEntity?

    @Query("UPDATE vessels SET receiveSos = :receive WHERE name = :name")
    suspend fun setReceiveSos(name: String, receive: Boolean)

    @Delete
    suspend fun deleteVessel(vessel: VesselEntity)
}

@Dao
interface VesselDocumentDao {
    @Query("SELECT * FROM vessel_documents WHERE vesselName = :vesselName ORDER BY docName ASC")
    fun getDocumentsFlow(vesselName: String): Flow<List<VesselDocumentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: VesselDocumentEntity)

    @Delete
    suspend fun deleteDocument(document: VesselDocumentEntity)
}

@Dao
interface ShiftStateDao {
    @Query("SELECT * FROM shift_state WHERE id = 0 LIMIT 1")
    suspend fun getCurrent(): ShiftStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: ShiftStateEntity)

    @Query("DELETE FROM shift_state")
    suspend fun clear()
}

@Dao
interface FindingUpdateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(update: FindingUpdateEntity): Long

    @Query("SELECT * FROM finding_updates WHERE findingClientId = :findingClientId ORDER BY timestamp DESC")
    fun getUpdatesForFinding(findingClientId: String): Flow<List<FindingUpdateEntity>>

    @Query("SELECT * FROM finding_updates WHERE isSynced = 0 LIMIT :limit")
    suspend fun getUnsynced(limit: Int = 100): List<FindingUpdateEntity>

    @Query("UPDATE finding_updates SET isSynced = 1 WHERE id = :id")
    suspend fun markSynced(id: Int)
}

@Dao
interface HistoryShiftDao {
    @Query("SELECT * FROM history_shifts ORDER BY id DESC")
    fun getAllHistoryShiftsFlow(): Flow<List<HistoryShiftEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistoryShift(shift: HistoryShiftEntity)

    @Query("DELETE FROM history_shifts")
    suspend fun clearAllHistoryShifts()
}
