package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.AuditHistoryEntity
import com.omkar.dairy.data.entity.RecycleBinEntity
import com.omkar.dairy.data.entity.SyncQueueEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AuditHistoryDao {

    @Query(
        """
        SELECT * FROM audit_history
        WHERE (:startDate = '' OR actionDate >= :startDate)
          AND (:endDate = '' OR actionDate <= :endDate)
          AND (:moduleFilter = 'ALL' OR moduleName = :moduleFilter)
          AND (:actionFilter = 'ALL' OR actionType = :actionFilter)
          AND (:recordIdFilter = '' OR recordId = :recordIdFilter)
          AND (
            :query = ''
            OR recordId LIKE '%' || :query || '%' COLLATE NOCASE
            OR COALESCE(recordTitle, '') LIKE '%' || :query || '%' COLLATE NOCASE
            OR COALESCE(customerCodeSnapshot, '') LIKE '%' || :query || '%' COLLATE NOCASE
            OR moduleName LIKE '%' || :query || '%' COLLATE NOCASE
            OR actionType LIKE '%' || :query || '%' COLLATE NOCASE
            OR COALESCE(diffSummary, '') LIKE '%' || :query || '%' COLLATE NOCASE
            OR COALESCE(reasonOrRemark, '') LIKE '%' || :query || '%' COLLATE NOCASE
          )
        ORDER BY createdAt DESC, auditId DESC
        LIMIT :limit
        """
    )
    fun observeFilteredAudits(
        startDate: String,
        endDate: String,
        moduleFilter: String,
        actionFilter: String,
        recordIdFilter: String,
        query: String,
        limit: Int
    ): Flow<List<AuditHistoryEntity>>

    @Query("SELECT * FROM audit_history ORDER BY createdAt DESC, auditId DESC LIMIT :limit")
    fun observeAllAudits(limit: Int = 500): Flow<List<AuditHistoryEntity>>

    @Query("SELECT * FROM audit_history WHERE auditId = :auditId LIMIT 1")
    fun observeById(auditId: Long): Flow<AuditHistoryEntity?>

    @Query("SELECT * FROM audit_history WHERE auditId = :auditId LIMIT 1")
    suspend fun getById(auditId: Long): AuditHistoryEntity?

    @Query("SELECT * FROM audit_history WHERE auditUuid = :auditUuid LIMIT 1")
    suspend fun getByUuid(auditUuid: String): AuditHistoryEntity?

    @Query("SELECT COUNT(*) FROM audit_history")
    fun observeTotalAuditCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: AuditHistoryEntity): Long

    @Query("UPDATE audit_history SET syncStatus = :syncStatus WHERE auditId = :auditId")
    suspend fun updateSyncStatus(auditId: Long, syncStatus: String)
}

@Dao
interface RecycleBinDao {

    @Query(
        """
        SELECT * FROM recycle_bin
        WHERE status = 'IN_BIN'
          AND (:categoryFilter = 'ALL' OR category = :categoryFilter)
          AND (
            :query = ''
            OR displayTitle LIKE '%' || :query || '%' COLLATE NOCASE
            OR displaySubtitle LIKE '%' || :query || '%' COLLATE NOCASE
            OR recordCodeOrKey LIKE '%' || :query || '%' COLLATE NOCASE
            OR COALESCE(deletionReason, '') LIKE '%' || :query || '%' COLLATE NOCASE
          )
        ORDER BY deletedAt DESC, recycleId DESC
        """
    )
    fun observeActiveItems(
        categoryFilter: String,
        query: String
    ): Flow<List<RecycleBinEntity>>

    @Query("SELECT * FROM recycle_bin ORDER BY deletedAt DESC, recycleId DESC")
    fun observeAllItems(): Flow<List<RecycleBinEntity>>

    @Query("SELECT COUNT(*) FROM recycle_bin WHERE status = 'IN_BIN'")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT * FROM recycle_bin WHERE recycleId = :recycleId LIMIT 1")
    fun observeById(recycleId: Long): Flow<RecycleBinEntity?>

    @Query("SELECT * FROM recycle_bin WHERE recycleId = :recycleId LIMIT 1")
    suspend fun getById(recycleId: Long): RecycleBinEntity?

    @Query("SELECT * FROM recycle_bin WHERE recycleUuid = :recycleUuid LIMIT 1")
    suspend fun getByUuid(recycleUuid: String): RecycleBinEntity?

    @Query(
        """
        SELECT * FROM recycle_bin
        WHERE entityTable = :entityTable
          AND originalRecordId = :originalRecordId
          AND status = 'IN_BIN'
        LIMIT 1
        """
    )
    suspend fun findActiveBySource(entityTable: String, originalRecordId: Long): RecycleBinEntity?

    @Query(
        """
        SELECT originalRecordId FROM recycle_bin
        WHERE entityTable = :entityTable
          AND status = 'IN_BIN'
        """
    )
    fun observeActiveOriginalIdsForTable(entityTable: String): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: RecycleBinEntity): Long

    @Update
    suspend fun update(entity: RecycleBinEntity)

    @Query("UPDATE recycle_bin SET syncStatus = :syncStatus WHERE recycleId = :recycleId")
    suspend fun updateSyncStatus(recycleId: Long, syncStatus: String)
}

@Dao
interface SyncQueueDao {

    @Query("SELECT * FROM sync_queue ORDER BY updatedAt DESC, queueId DESC LIMIT :limit")
    fun observeAllQueueItems(limit: Int = 500): Flow<List<SyncQueueEntity>>

    @Query("SELECT * FROM sync_queue WHERE status = 'CONFLICT' ORDER BY conflictDetectedAt DESC, queueId DESC")
    fun observeConflicts(): Flow<List<SyncQueueEntity>>

    @Query("SELECT COUNT(*) FROM sync_queue WHERE status IN ('PENDING', 'SYNCING')")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM sync_queue WHERE status = 'SYNCED'")
    fun observeSyncedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM sync_queue WHERE status = 'FAILED'")
    fun observeFailedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM sync_queue WHERE status = 'CONFLICT'")
    fun observeConflictCount(): Flow<Int>

    @Query("SELECT * FROM sync_queue WHERE status IN ('PENDING', 'FAILED') ORDER BY createdAt ASC, queueId ASC")
    suspend fun getPendingOrFailedItems(): List<SyncQueueEntity>

    @Query("SELECT * FROM sync_queue WHERE status = 'CONFLICT' ORDER BY conflictDetectedAt DESC, queueId DESC")
    suspend fun getConflictItems(): List<SyncQueueEntity>

    @Query("SELECT * FROM sync_queue WHERE queueId = :queueId LIMIT 1")
    suspend fun getById(queueId: Long): SyncQueueEntity?

    @Query("SELECT * FROM sync_queue WHERE operationId = :operationId LIMIT 1")
    suspend fun getByOperationId(operationId: String): SyncQueueEntity?

    @Query(
        """
        SELECT * FROM sync_queue
        WHERE entityType = :entityType
          AND localRecordId = :localRecordId
          AND status IN ('PENDING', 'FAILED', 'SYNCING')
        ORDER BY queueId DESC
        LIMIT 1
        """
    )
    suspend fun findActiveForRecord(entityType: String, localRecordId: String): SyncQueueEntity?

    @Query(
        """
        SELECT * FROM sync_queue
        WHERE entityType = :entityType
          AND localRecordId = :localRecordId
          AND status = 'CONFLICT'
        ORDER BY queueId DESC
        LIMIT 1
        """
    )
    suspend fun findConflictForRecord(entityType: String, localRecordId: String): SyncQueueEntity?

    @Query(
        """
        UPDATE sync_queue
        SET status = 'SYNCED', lastError = NULL, updatedAt = :updatedAt
        WHERE entityType = :entityType
          AND localRecordId = :localRecordId
          AND status IN ('PENDING', 'FAILED')
          AND recordVersion <= :remoteVersion
        """
    )
    suspend fun markSupersededPendingAsSynced(
        entityType: String,
        localRecordId: String,
        remoteVersion: Int,
        updatedAt: Long
    ): Int

    @Query("UPDATE sync_queue SET status = 'PENDING', lastError = NULL, updatedAt = :updatedAt WHERE status = 'FAILED'")
    suspend fun markAllFailedAsPending(updatedAt: Long): Int

    @Query("UPDATE sync_queue SET status = 'PENDING', updatedAt = :updatedAt WHERE status = 'SYNCING' AND updatedAt <= :staleBeforeMillis")
    suspend fun recoverStuckSyncingItems(staleBeforeMillis: Long, updatedAt: Long): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: SyncQueueEntity): Long

    @Update
    suspend fun update(entity: SyncQueueEntity)
}
