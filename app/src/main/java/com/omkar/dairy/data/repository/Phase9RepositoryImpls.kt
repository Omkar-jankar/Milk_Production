package com.omkar.dairy.data.repository

import android.app.Activity
import android.content.Context
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.AuditHistoryEntity
import com.omkar.dairy.data.entity.RecycleBinEntity
import com.omkar.dairy.data.entity.SyncQueueEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.sync.ConflictResolutionService
import com.omkar.dairy.data.sync.FirestoreSyncService
import com.omkar.dairy.data.sync.SyncPreferences
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditDatePreset
import com.omkar.dairy.domain.model.AuditFilterQuery
import com.omkar.dairy.domain.model.AuditHistoryRecord
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.ConflictResolutionChoice
import com.omkar.dairy.domain.model.RateChartStatus
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.RecycleBinCategory
import com.omkar.dairy.domain.model.RecycleBinError
import com.omkar.dairy.domain.model.RecycleBinItem
import com.omkar.dairy.domain.model.RecycleBinResult
import com.omkar.dairy.domain.model.RecycleBinStatus
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.SyncQueueItem
import com.omkar.dairy.domain.model.SyncRunResult
import com.omkar.dairy.domain.model.SyncStatusSummary
import com.omkar.dairy.domain.repository.AuditRepository
import com.omkar.dairy.domain.repository.RecycleBinRepository
import com.omkar.dairy.domain.repository.SyncRepository
import com.omkar.dairy.utils.ConnectivityMonitor
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun AuditHistoryEntity.toDomain() = AuditHistoryRecord(
    auditId = auditId,
    auditUuid = auditUuid,
    moduleName = moduleName,
    recordId = recordId,
    recordTitle = recordTitle,
    actionType = actionType,
    actionDate = actionDate,
    actionTime = actionTime,
    performedBy = performedBy,
    previousValue = previousValue,
    newValue = newValue,
    diffSummary = diffSummary,
    reasonOrRemark = reasonOrRemark,
    customerId = customerId,
    customerCodeSnapshot = customerCodeSnapshot,
    syncStatus = syncStatus,
    createdAt = createdAt
)

private fun RecycleBinEntity.toDomain() = RecycleBinItem(
    recycleId = recycleId,
    recycleUuid = recycleUuid,
    category = RecycleBinCategory.fromCode(category),
    entityTable = entityTable,
    originalRecordId = originalRecordId,
    recordCodeOrKey = recordCodeOrKey,
    displayTitle = displayTitle,
    displaySubtitle = displaySubtitle,
    snapshotJson = snapshotJson,
    deletedAt = deletedAt,
    deletedDate = deletedDate,
    deletedTime = deletedTime,
    deletedBy = deletedBy,
    deletionReason = deletionReason,
    status = RecycleBinStatus.fromCode(status),
    restoredAt = restoredAt,
    restoredBy = restoredBy,
    permanentlyDeletedAt = permanentlyDeletedAt,
    syncStatus = syncStatus
)

private fun SyncQueueEntity.toDomain() = SyncQueueItem(
    queueId = queueId,
    operationId = operationId,
    entityType = SyncEntityType.fromCode(entityType),
    localRecordId = localRecordId,
    syncUuid = syncUuid,
    operationType = operationType,
    payloadJson = payloadJson,
    recordVersion = recordVersion,
    clientUpdatedAt = clientUpdatedAt,
    isFinancialProtected = isFinancialProtected,
    status = SyncRecordStatus.fromCode(status),
    retryCount = retryCount,
    lastError = lastError,
    conflictLocalJson = conflictLocalJson,
    conflictRemoteJson = conflictRemoteJson,
    conflictRemoteVersion = conflictRemoteVersion,
    conflictRemoteUpdatedAt = conflictRemoteUpdatedAt,
    conflictDetectedAt = conflictDetectedAt,
    resolutionStrategy = resolutionStrategy?.let { runCatching { ConflictResolutionChoice.valueOf(it) }.getOrNull() },
    resolvedAt = resolvedAt,
    createdAt = createdAt,
    updatedAt = updatedAt
)

class AuditRepositoryImpl(
    private val database: OmkarDairyDatabase
) : AuditRepository {

    private val auditHistoryDao = database.auditHistoryDao()

    override fun observeAudits(query: AuditFilterQuery): Flow<List<AuditHistoryRecord>> {
        val (resolvedStart, resolvedEnd) = resolveDateRange(query)
        return auditHistoryDao.observeFilteredAudits(
            startDate = resolvedStart,
            endDate = resolvedEnd,
            moduleFilter = query.moduleFilter.name,
            actionFilter = query.actionFilter.name,
            recordIdFilter = query.recordIdFilter.trim(),
            query = query.searchQuery.trim(),
            limit = query.limit.coerceIn(1, 2000)
        ).map { rows -> rows.map { it.toDomain() } }
    }

    override fun observeAuditById(auditId: Long): Flow<AuditHistoryRecord?> {
        return auditHistoryDao.observeById(auditId).map { it?.toDomain() }
    }

    override fun observeTotalAuditCount(): Flow<Int> {
        return auditHistoryDao.observeTotalAuditCount()
    }

    private fun resolveDateRange(query: AuditFilterQuery): Pair<String, String> {
        val today = DateTimeFormatterUtil.todayIsoDate()
        return when (query.datePreset) {
            AuditDatePreset.ALL -> "" to ""
            AuditDatePreset.TODAY -> today to today
            AuditDatePreset.YESTERDAY -> {
                val yesterday = DateTimeFormatterUtil.shiftIsoDate(today, -1)
                yesterday to yesterday
            }
            AuditDatePreset.THIS_WEEK -> {
                val cal = Calendar.getInstance(Locale.US)
                cal.firstDayOfWeek = Calendar.MONDAY
                cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                val weekStart = fmt.format(Date(cal.timeInMillis))
                weekStart to today
            }
            AuditDatePreset.THIS_MONTH -> {
                val monthStart = "${today.substring(0, 7)}-01"
                monthStart to today
            }
            AuditDatePreset.CUSTOM -> {
                query.startDate.trim() to query.endDate.trim()
            }
        }
    }
}

class RecycleBinRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val context: Context? = null
) : RecycleBinRepository {

    private val recycleBinDao = database.recycleBinDao()
    private val customerDao = database.customerDao()
    private val collectionDao = database.milkCollectionDao()
    private val ledgerDao = database.customerLedgerDao()
    private val rateChartDao = database.rateChartDao()
    private val rateEntryDao = database.rateEntryDao()

    override fun observeActiveItems(
        category: RecycleBinCategory,
        searchQuery: String
    ): Flow<List<RecycleBinItem>> {
        return recycleBinDao.observeActiveItems(
            categoryFilter = category.name,
            query = searchQuery.trim()
        ).map { list -> list.map { it.toDomain() } }
    }

    override fun observeActiveCount(): Flow<Int> {
        return recycleBinDao.observeActiveCount()
    }

    override fun observeItemById(recycleId: Long): Flow<RecycleBinItem?> {
        return recycleBinDao.observeById(recycleId).map { it?.toDomain() }
    }

    override suspend fun restoreRecord(recycleId: Long): RecycleBinResult<RecycleBinItem> =
        withContext(Dispatchers.IO) {
            try {
                val result = database.withTransaction {
                    val binItem = recycleBinDao.getById(recycleId)
                        ?: return@withTransaction RecycleBinResult.Failure(RecycleBinError.ITEM_NOT_FOUND)
                    if (binItem.status != RecycleBinStatus.IN_BIN.name) {
                        return@withTransaction RecycleBinResult.Failure(RecycleBinError.ALREADY_RESTORED_OR_REMOVED)
                    }

                    val now = System.currentTimeMillis()
                    val actor = AuditRecorder.resolveActorName(database)

                    when (binItem.entityTable) {
                        "customers" -> {
                            val existing = customerDao.getCustomerById(binItem.originalRecordId)
                                ?: return@withTransaction RecycleBinResult.Failure(RecycleBinError.ITEM_NOT_FOUND)
                            val dupMobile = customerDao.findByNormalizedMobileExcludingId(
                                normalizedMobile = existing.normalizedMobileNumber,
                                excludeCustomerId = existing.customerId
                            )
                            if (dupMobile != null) {
                                return@withTransaction RecycleBinResult.Failure(
                                    RecycleBinError.DUPLICATE_CONFLICT_CANNOT_RESTORE,
                                    "Mobile ${existing.mobileNumber} already exists"
                                )
                            }
                            val restored = existing.copy(
                                isDeleted = false,
                                deletedAt = null,
                                deletedBy = null,
                                deletionReason = null,
                                recordVersion = existing.recordVersion + 1,
                                syncStatus = SyncRecordStatus.PENDING.name,
                                syncUuid = existing.syncUuid.ifBlank { "CUST_${existing.customerId}" },
                                updatedAt = now
                            )
                            customerDao.updateCustomer(restored)
                            SyncQueueEnqueuer.enqueueCustomer(database, restored, "RESTORE", now)
                        }

                        "milk_collections" -> {
                            val existing = collectionDao.getById(binItem.originalRecordId)
                                ?: return@withTransaction RecycleBinResult.Failure(RecycleBinError.ITEM_NOT_FOUND)
                            if (existing.isReversed) {
                                return@withTransaction RecycleBinResult.Failure(
                                    RecycleBinError.FINANCIAL_RECORD_PROTECTED,
                                    "Reversed collection cannot be restored as deleted item"
                                )
                            }
                            if (!existing.isDeleted) {
                                return@withTransaction RecycleBinResult.Failure(RecycleBinError.ALREADY_RESTORED_OR_REMOVED)
                            }
                            val parentCustomer = customerDao.getCustomerById(existing.customerId)
                            if (parentCustomer == null || parentCustomer.isDeleted) {
                                return@withTransaction RecycleBinResult.Failure(
                                    RecycleBinError.PARENT_RECORD_MISSING_OR_DELETED,
                                    "Parent customer must be restored first"
                                )
                            }
                            val duplicate = collectionDao.findDuplicateExcludingId(
                                customerId = existing.customerId,
                                collectionDate = existing.collectionDate,
                                session = existing.session,
                                milkType = existing.milkType,
                                excludeCollectionId = existing.collectionId
                            )
                            if (duplicate != null) {
                                return@withTransaction RecycleBinResult.Failure(
                                    RecycleBinError.DUPLICATE_CONFLICT_CANNOT_RESTORE,
                                    "An active collection already exists for ${existing.collectionDate} ${existing.session} ${existing.milkType}"
                                )
                            }
                            val restored = existing.copy(
                                isDeleted = false,
                                deletedAt = null,
                                deletedBy = null,
                                deletionReason = null,
                                recordVersion = existing.recordVersion + 1,
                                syncStatus = SyncRecordStatus.PENDING.name,
                                syncUuid = existing.syncUuid.ifBlank { "COL_${existing.collectionId}" },
                                modifiedAt = now
                            )
                            collectionDao.update(restored)
                            MilkCollectionLedgerSync.syncInTransaction(
                                database = database,
                                collection = restored,
                                actorName = actor,
                                now = now
                            )
                            SyncQueueEnqueuer.enqueueMilkCollection(database, restored, "RESTORE", now)
                        }

                        "rate_charts" -> {
                            val existing = rateChartDao.getChartById(binItem.originalRecordId)
                                ?: return@withTransaction RecycleBinResult.Failure(RecycleBinError.ITEM_NOT_FOUND)
                            val targetStatus = if (existing.status == RateChartStatus.ACTIVE.name) {
                                RateChartStatus.INACTIVE.name
                            } else {
                                existing.status
                            }
                            val restored = existing.copy(
                                isDeleted = false,
                                deletedAt = null,
                                deletedBy = null,
                                deletionReason = null,
                                status = targetStatus,
                                recordVersion = existing.recordVersion + 1,
                                syncStatus = SyncRecordStatus.PENDING.name,
                                syncUuid = existing.syncUuid.ifBlank { "RCHART_${existing.rateChartId}" },
                                updatedAt = now
                            )
                            rateChartDao.updateChart(restored)
                            SyncQueueEnqueuer.enqueueRateChart(database, restored, "RESTORE", now)
                        }

                        else -> return@withTransaction RecycleBinResult.Failure(RecycleBinError.ITEM_NOT_FOUND)
                    }

                    val updatedBin = binItem.copy(
                        status = RecycleBinStatus.RESTORED.name,
                        restoredAt = now,
                        restoredBy = actor,
                        syncStatus = SyncRecordStatus.PENDING.name
                    )
                    recycleBinDao.update(updatedBin)
                    SyncQueueEnqueuer.enqueueRecycleBin(database, updatedBin, "UPDATE", now)

                    val audit = AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.RECYCLE_BIN,
                        action = AuditActionType.RECORD_RESTORED_FROM_RECYCLE_BIN,
                        recordId = binItem.originalRecordId.toString(),
                        recordTitle = binItem.displayTitle,
                        previousValue = "IN_BIN (${binItem.deletionReason ?: "Soft deleted"})",
                        newValue = "RESTORED (${binItem.entityTable} #${binItem.originalRecordId})",
                        diffSummary = "Restored from Recycle Bin: ${binItem.displayTitle}",
                        reasonOrRemark = binItem.deletionReason,
                        customerId = if (binItem.entityTable == "customers") binItem.originalRecordId else null,
                        customerCodeSnapshot = if (binItem.entityTable == "customers") binItem.recordCodeOrKey else null,
                        performedByOverride = actor,
                        createdAtMillis = now
                    )
                    SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                    RecycleBinResult.Success(updatedBin.toDomain())
                }
                if (result is RecycleBinResult.Success) {
                    SyncScheduler.enqueueImmediateSync(context)
                }
                result
            } catch (e: Exception) {
                RecycleBinResult.Failure(RecycleBinError.DATABASE_ERROR, e.localizedMessage)
            }
        }

    override suspend fun permanentDeleteRecord(recycleId: Long): RecycleBinResult<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val result = database.withTransaction {
                    val binItem = recycleBinDao.getById(recycleId)
                        ?: return@withTransaction RecycleBinResult.Failure(RecycleBinError.ITEM_NOT_FOUND)
                    if (binItem.status != RecycleBinStatus.IN_BIN.name) {
                        return@withTransaction RecycleBinResult.Failure(RecycleBinError.ALREADY_RESTORED_OR_REMOVED)
                    }

                    val now = System.currentTimeMillis()
                    val actor = AuditRecorder.resolveActorName(database)

                    when (binItem.entityTable) {
                        "customers" -> {
                            val custId = binItem.originalRecordId
                            val deps = customerDao.countCollectionsForCustomer(custId) +
                                customerDao.countLedgerTransactionsForCustomer(custId) +
                                customerDao.countAdvancesForCustomer(custId) +
                                customerDao.countAdvanceAdjustmentsForCustomer(custId) +
                                customerDao.countReceiptsForCustomer(custId)
                            if (deps > 0) {
                                return@withTransaction RecycleBinResult.Failure(
                                    RecycleBinError.BLOCKED_FINANCIAL_DEPENDENCIES,
                                    "Referenced by $deps historical/financial records"
                                )
                            }
                            customerDao.deletePermanently(custId)
                        }

                        "milk_collections" -> {
                            val colId = binItem.originalRecordId
                            val existing = collectionDao.getById(colId)
                            if (existing != null) {
                                val linkedLedger = ledgerDao.findBySource("MILK_COLLECTION", colId)
                                val receiptsCount = collectionDao.countReceiptsForCollection(colId)
                                if (existing.rateStatus == RateStatus.CALCULATED.name ||
                                    existing.isReversed ||
                                    linkedLedger != null ||
                                    receiptsCount > 0
                                ) {
                                    return@withTransaction RecycleBinResult.Failure(
                                        RecycleBinError.FINANCIAL_RECORD_PROTECTED,
                                        "Confirmed or ledger/receipt-linked collections cannot be permanently deleted"
                                    )
                                }
                                collectionDao.deletePermanently(colId)
                            }
                        }

                        "rate_charts" -> {
                            val chartId = binItem.originalRecordId
                            val existing = rateChartDao.getChartById(chartId)
                            if (existing != null) {
                                val usedCount = collectionDao.countCollectionsUsingRateChart("RC-$chartId-")
                                if (existing.isLockedUsed ||
                                    existing.status == RateChartStatus.ACTIVE.name ||
                                    existing.status == RateChartStatus.ARCHIVED.name ||
                                    usedCount > 0
                                ) {
                                    return@withTransaction RecycleBinResult.Failure(
                                        RecycleBinError.BLOCKED_FINANCIAL_DEPENDENCIES,
                                        "Rate chart used in $usedCount milk collections cannot be permanently deleted"
                                    )
                                }
                                rateEntryDao.deleteEntriesByChartId(chartId)
                                rateChartDao.deleteChartPermanently(chartId)
                            }
                        }

                        else -> return@withTransaction RecycleBinResult.Failure(RecycleBinError.ITEM_NOT_FOUND)
                    }

                    val updatedBin = binItem.copy(
                        status = RecycleBinStatus.PERMANENTLY_DELETED.name,
                        permanentlyDeletedAt = now,
                        syncStatus = SyncRecordStatus.PENDING.name
                    )
                    recycleBinDao.update(updatedBin)
                    SyncQueueEnqueuer.enqueueRecycleBin(database, updatedBin, "UPDATE", now)

                    val audit = AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.RECYCLE_BIN,
                        action = AuditActionType.RECORD_PERMANENTLY_DELETED,
                        recordId = binItem.originalRecordId.toString(),
                        recordTitle = binItem.displayTitle,
                        previousValue = binItem.snapshotJson,
                        newValue = null,
                        diffSummary = "Permanently deleted ${binItem.entityTable} #${binItem.originalRecordId}; audit preserved",
                        reasonOrRemark = binItem.deletionReason,
                        performedByOverride = actor,
                        createdAtMillis = now
                    )
                    SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                    RecycleBinResult.Success(Unit)
                }
                if (result is RecycleBinResult.Success) {
                    SyncScheduler.enqueueImmediateSync(context)
                }
                result
            } catch (e: Exception) {
                RecycleBinResult.Failure(RecycleBinError.DATABASE_ERROR, e.localizedMessage)
            }
        }
}

class SyncRepositoryImpl(
    private val context: Context,
    private val database: OmkarDairyDatabase,
    private val syncPreferences: SyncPreferences,
    private val connectivityMonitor: ConnectivityMonitor,
    private val firestoreSyncService: FirestoreSyncService,
    private val conflictResolutionService: ConflictResolutionService
) : SyncRepository {

    private val syncQueueDao = database.syncQueueDao()

    override fun observeSyncSummary(): Flow<SyncStatusSummary> {
        val countsFlow = combine(
            syncQueueDao.observePendingCount(),
            syncQueueDao.observeSyncedCount(),
            syncQueueDao.observeFailedCount(),
            syncQueueDao.observeConflictCount()
        ) { pending, synced, failed, conflict ->
            intArrayOf(pending, synced, failed, conflict)
        }

        return combine(
            countsFlow,
            syncPreferences.stateFlow,
            connectivityMonitor.observeIsOnline()
        ) { counts, prefs, isOnline ->
            val currentUser = firestoreSyncService.getCurrentUser()
            SyncStatusSummary(
                pendingCount = counts[0],
                syncedCount = counts[1],
                failedCount = counts[2],
                conflictCount = counts[3],
                lastSuccessfulSyncAt = prefs.lastSuccessfulSyncAt,
                lastSyncAttemptAt = prefs.lastSyncAttemptAt,
                currentSyncState = prefs.currentSyncState,
                lastSyncError = prefs.lastSyncError,
                isSignedIn = currentUser != null,
                signedInEmail = currentUser?.email ?: currentUser?.displayName,
                isOnline = isOnline,
                autoSyncEnabled = prefs.autoSyncEnabled
            )
        }
    }

    override fun observeSyncQueue(limit: Int): Flow<List<SyncQueueItem>> {
        return syncQueueDao.observeAllQueueItems(limit).map { rows -> rows.map { it.toDomain() } }
    }

    override fun observeConflicts(): Flow<List<SyncQueueItem>> {
        return syncQueueDao.observeConflicts().map { rows -> rows.map { it.toDomain() } }
    }

    override suspend fun connectGoogleAccountForSync(activity: Activity): Result<String> {
        val signInRes = firestoreSyncService.signInWithGoogle(activity)
        return signInRes.map { user ->
            SyncScheduler.enqueueImmediateSync(context)
            user.email ?: user.uid
        }
    }

    override suspend fun disconnectSyncAccount() {
        firestoreSyncService.signOut()
        syncPreferences.recordSyncResult(state = "AUTH_REQUIRED", errorMessage = null)
    }

    override suspend fun triggerSyncNow(): SyncRunResult {
        return firestoreSyncService.syncPendingQueue(includeFailed = true)
    }

    override suspend fun retryFailedSync(): SyncRunResult = withContext(Dispatchers.IO) {
        syncQueueDao.markAllFailedAsPending(System.currentTimeMillis())
        firestoreSyncService.syncPendingQueue(includeFailed = true)
    }

    override suspend fun setAutoSyncEnabled(enabled: Boolean) {
        syncPreferences.setAutoSyncEnabled(enabled)
        if (enabled) {
            SyncScheduler.schedulePeriodicSync(context)
            SyncScheduler.enqueueImmediateSync(context)
        } else {
            SyncScheduler.cancelPeriodicSync(context)
        }
    }

    override suspend fun resolveConflict(
        queueId: Long,
        choice: ConflictResolutionChoice,
        resolutionReason: String
    ): Result<Unit> {
        val res = conflictResolutionService.resolveConflict(queueId, choice, resolutionReason)
        if (res.isSuccess) {
            SyncScheduler.enqueueImmediateSync(context)
        }
        return res
    }
}
