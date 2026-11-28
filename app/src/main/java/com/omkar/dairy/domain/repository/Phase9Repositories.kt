package com.omkar.dairy.domain.repository

import android.app.Activity
import com.omkar.dairy.domain.model.AuditFilterQuery
import com.omkar.dairy.domain.model.AuditHistoryRecord
import com.omkar.dairy.domain.model.ConflictResolutionChoice
import com.omkar.dairy.domain.model.RecycleBinCategory
import com.omkar.dairy.domain.model.RecycleBinItem
import com.omkar.dairy.domain.model.RecycleBinResult
import com.omkar.dairy.domain.model.SyncQueueItem
import com.omkar.dairy.domain.model.SyncRunResult
import com.omkar.dairy.domain.model.SyncStatusSummary
import kotlinx.coroutines.flow.Flow

interface AuditRepository {
    fun observeAudits(query: AuditFilterQuery): Flow<List<AuditHistoryRecord>>
    fun observeAuditById(auditId: Long): Flow<AuditHistoryRecord?>
    fun observeTotalAuditCount(): Flow<Int>
}

interface RecycleBinRepository {
    fun observeActiveItems(category: RecycleBinCategory, searchQuery: String): Flow<List<RecycleBinItem>>
    fun observeActiveCount(): Flow<Int>
    fun observeItemById(recycleId: Long): Flow<RecycleBinItem?>

    suspend fun restoreRecord(recycleId: Long): RecycleBinResult<RecycleBinItem>
    suspend fun permanentDeleteRecord(recycleId: Long): RecycleBinResult<Unit>
}

interface SyncRepository {
    fun observeSyncSummary(): Flow<SyncStatusSummary>
    fun observeSyncQueue(limit: Int = 500): Flow<List<SyncQueueItem>>
    fun observeConflicts(): Flow<List<SyncQueueItem>>

    suspend fun connectGoogleAccountForSync(activity: Activity): Result<String>
    suspend fun disconnectSyncAccount()
    suspend fun triggerSyncNow(): SyncRunResult
    suspend fun retryFailedSync(): SyncRunResult
    suspend fun setAutoSyncEnabled(enabled: Boolean)
    suspend fun resolveConflict(
        queueId: Long,
        choice: ConflictResolutionChoice,
        resolutionReason: String
    ): Result<Unit>
}
