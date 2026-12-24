package com.omkar.dairy.data.sync

import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.ConflictResolutionChoice
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Phase 9 / Phase 17E: Explicit Conflict Resolution Service.
 * Never silently discards user or financial data:
 * - KEEP_LOCAL: bumps local version strictly above local, queue, and remote versions & re-enqueues
 *   the full authoritative payload for ALL synced entity types via [SyncQueueEnqueuer].
 * - USE_REMOTE: applies remote snapshot to Room for non-financial records only (financial records
 *   and locked/calculated entities strictly refuse blind overwrite).
 * - CREATE_CORRECTION_OR_REVERSAL: preserves sanitized comparison in Audit History and promotes
 *   the existing local record (when present) for explicit accounting review and cloud sync.
 */
class ConflictResolutionService(
    private val database: OmkarDairyDatabase
) {
    private val alwaysFinancialProtectedTypes = setOf(
        SyncEntityType.LEDGER_TRANSACTION,
        SyncEntityType.ADVANCE,
        SyncEntityType.ADVANCE_ADJUSTMENT,
        SyncEntityType.RECEIPT,
        SyncEntityType.SALARY_SLIP,
        SyncEntityType.FEED_STOCK_MOVEMENT,
        SyncEntityType.FEED_PURCHASE,
        SyncEntityType.FEED_ORDER,
        SyncEntityType.FEED_PAYMENT,
        SyncEntityType.DAIRY_EXPENSE,
        SyncEntityType.DAIRY_INCOME,
        SyncEntityType.AUDIT_HISTORY
    )

    suspend fun resolveConflict(
        queueId: Long,
        choice: ConflictResolutionChoice,
        resolutionReason: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanReason = resolutionReason.trim().ifEmpty { "Resolved via ${choice.name}" }
        runCatching {
            database.withTransaction {
                val item = database.syncQueueDao().getById(queueId)
                    ?: error("Sync queue item not found")
                if (item.status != SyncRecordStatus.CONFLICT.name) {
                    error("Item is not in CONFLICT state")
                }

                val entityType = SyncEntityType.fromCode(item.entityType)
                val localId = item.localRecordId.toLongOrNull() ?: 0L
                val now = System.currentTimeMillis()
                val localVersion = getLocalEntityVersion(entityType, localId)
                val baseVersion = maxOf(
                    item.recordVersion,
                    item.conflictRemoteVersion ?: item.recordVersion,
                    localVersion ?: item.recordVersion
                )
                val nextVersion = baseVersion + 1
                val effectivelyProtected = item.isFinancialProtected ||
                    entityType in alwaysFinancialProtectedTypes ||
                    isLocalEntityFinanciallyProtected(entityType, localId)

                if (choice == ConflictResolutionChoice.USE_REMOTE && effectivelyProtected) {
                    error("Confirmed financial records cannot be blindly overwritten by remote; choose Keep Local or Create Correction.")
                }

                when (choice) {
                    ConflictResolutionChoice.KEEP_LOCAL -> {
                        val enqueued = bumpVersionAndEnqueue(
                            entityType = entityType,
                            localId = localId,
                            fallbackSyncUuid = item.syncUuid,
                            nextVersion = nextVersion,
                            latchFinancialProtected = effectivelyProtected,
                            now = now
                        )
                        if (!enqueued) {
                            error("Local ${entityType.name} record #$localId no longer exists; cannot Keep Local.")
                        }
                        database.syncQueueDao().update(
                            item.copy(
                                status = SyncRecordStatus.SYNCED.name,
                                resolutionStrategy = choice.name,
                                resolvedAt = now,
                                lastError = null,
                                updatedAt = now
                            )
                        )
                    }

                    ConflictResolutionChoice.USE_REMOTE -> {
                        val remoteJsonStr = item.conflictRemoteJson
                            ?: error("Remote conflict payload unavailable")
                        val remoteVersion = item.conflictRemoteVersion ?: nextVersion
                        applyRemoteNonFinancial(
                            entityType = entityType,
                            localId = localId,
                            fallbackSyncUuid = item.syncUuid,
                            remoteJson = JSONObject(remoteJsonStr),
                            remoteVersion = remoteVersion,
                            now = now
                        )
                        database.syncQueueDao().update(
                            item.copy(
                                status = SyncRecordStatus.SYNCED.name,
                                resolutionStrategy = choice.name,
                                resolvedAt = now,
                                lastError = null,
                                updatedAt = now
                            )
                        )
                        // Prevent superseded offline edits at <= remoteVersion from overwriting the accepted remote state.
                        database.syncQueueDao().markSupersededPendingAsSynced(
                            entityType = entityType.name,
                            localRecordId = item.localRecordId,
                            remoteVersion = remoteVersion,
                            updatedAt = now
                        )
                    }

                    ConflictResolutionChoice.CREATE_CORRECTION_OR_REVERSAL -> {
                        // When the local row exists, promote its version and re-enqueue for explicit accounting review.
                        // When absent (e.g., deleted or orphaned historical conflict), preserve audit trail safely.
                        bumpVersionAndEnqueue(
                            entityType = entityType,
                            localId = localId,
                            fallbackSyncUuid = item.syncUuid,
                            nextVersion = nextVersion,
                            latchFinancialProtected = effectivelyProtected,
                            now = now
                        )
                        database.syncQueueDao().update(
                            item.copy(
                                status = SyncRecordStatus.SYNCED.name,
                                resolutionStrategy = choice.name,
                                resolvedAt = now,
                                lastError = null,
                                updatedAt = now
                            )
                        )
                    }
                }

                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SYNC,
                    action = AuditActionType.CONFLICT_RESOLVED,
                    recordId = item.localRecordId,
                    recordTitle = "${item.entityType} #${item.localRecordId}",
                    previousValue = sanitizeJsonText(item.conflictRemoteJson ?: item.payloadJson),
                    newValue = sanitizeJsonText(item.conflictLocalJson ?: item.payloadJson),
                    diffSummary = "Strategy: ${choice.name} (local v${item.recordVersion} vs remote v${item.conflictRemoteVersion ?: "?"}, resolved v$nextVersion)",
                    reasonOrRemark = cleanReason,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
            }
        }
    }

    private suspend fun getLocalEntityVersion(entityType: SyncEntityType, localId: Long): Int? {
        if (localId <= 0L) return null
        val syncDao = database.tenantSyncDao()
        return when (entityType) {
            SyncEntityType.CUSTOMER -> database.customerDao().getCustomerById(localId)?.recordVersion
            SyncEntityType.MILK_COLLECTION -> database.milkCollectionDao().getById(localId)?.recordVersion
            SyncEntityType.RATE_CHART -> database.rateChartDao().getChartById(localId)?.recordVersion
            SyncEntityType.RATE_ENTRY -> database.rateEntryDao().getEntryById(localId)?.recordVersion
            SyncEntityType.LEDGER_TRANSACTION -> database.customerLedgerDao().getById(localId)?.recordVersion
            SyncEntityType.ADVANCE -> database.customerAdvanceDao().getById(localId)?.recordVersion
            SyncEntityType.ADVANCE_ADJUSTMENT -> database.advanceAdjustmentDao().getById(localId)?.recordVersion
            SyncEntityType.RECEIPT -> database.receiptDao().getById(localId)?.recordVersion
            SyncEntityType.DAIRY_PROFILE -> database.dairyProfileDao().getDairyProfile()?.recordVersion
            SyncEntityType.APP_SETTINGS -> database.appSettingsDao().getSettings()?.recordVersion
            SyncEntityType.SALARY_SLIP -> database.salarySlipDao().getById(localId)?.recordVersion
            SyncEntityType.FEED_PRODUCT -> syncDao.getFeedProductById(localId)?.recordVersion
            SyncEntityType.FEED_STOCK_MOVEMENT -> syncDao.getFeedMovementById(localId)?.recordVersion
            SyncEntityType.FEED_PURCHASE -> syncDao.getFeedPurchaseById(localId)?.recordVersion
            SyncEntityType.FEED_ORDER -> syncDao.getFeedOrderById(localId)?.recordVersion
            SyncEntityType.FEED_PAYMENT -> syncDao.getFeedPaymentById(localId)?.recordVersion
            SyncEntityType.DAIRY_EXPENSE -> syncDao.getDairyExpenseById(localId)?.recordVersion
            SyncEntityType.DAIRY_INCOME -> syncDao.getDairyIncomeById(localId)?.recordVersion
            else -> null
        }
    }

    private suspend fun isLocalEntityFinanciallyProtected(entityType: SyncEntityType, localId: Long): Boolean {
        if (localId <= 0L) return false
        return when (entityType) {
            SyncEntityType.MILK_COLLECTION -> {
                val col = database.milkCollectionDao().getById(localId) ?: return false
                col.rateStatus == "CALCULATED" || col.isReversed
            }
            SyncEntityType.RATE_CHART -> {
                database.rateChartDao().getChartById(localId)?.isLockedUsed == true
            }
            else -> entityType in alwaysFinancialProtectedTypes
        }
    }

    private suspend fun bumpVersionAndEnqueue(
        entityType: SyncEntityType,
        localId: Long,
        fallbackSyncUuid: String,
        nextVersion: Int,
        latchFinancialProtected: Boolean,
        now: Long
    ): Boolean {
        if (localId <= 0L) return false
        val syncDao = database.tenantSyncDao()
        val op = "CONFLICT_RESOLVED"
        val enqueued = when (entityType) {
            SyncEntityType.CUSTOMER -> {
                val cust = database.customerDao().getCustomerById(localId) ?: return false
                val updated = cust.copy(
                    syncUuid = cust.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                database.customerDao().updateCustomer(updated)
                SyncQueueEnqueuer.enqueueCustomer(database, updated, op, now)
                true
            }
            SyncEntityType.MILK_COLLECTION -> {
                val col = database.milkCollectionDao().getById(localId) ?: return false
                val updated = col.copy(
                    syncUuid = col.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    modifiedAt = now
                )
                database.milkCollectionDao().update(updated)
                SyncQueueEnqueuer.enqueueMilkCollection(database, updated, op, now)
                true
            }
            SyncEntityType.RATE_CHART -> {
                val chart = database.rateChartDao().getChartById(localId) ?: return false
                val updated = chart.copy(
                    syncUuid = chart.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                database.rateChartDao().updateChart(updated)
                SyncQueueEnqueuer.enqueueRateChart(database, updated, op, now)
                true
            }
            SyncEntityType.RATE_ENTRY -> {
                val entry = database.rateEntryDao().getEntryById(localId) ?: return false
                val updated = entry.copy(
                    syncUuid = entry.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                database.rateEntryDao().updateEntry(updated)
                SyncQueueEnqueuer.enqueueRateEntry(database, updated, op, now)
                true
            }
            SyncEntityType.LEDGER_TRANSACTION -> {
                val tx = database.customerLedgerDao().getById(localId) ?: return false
                val updated = tx.copy(
                    syncUuid = tx.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                database.customerLedgerDao().update(updated)
                SyncQueueEnqueuer.enqueueLedgerTransaction(database, updated, op, now)
                true
            }
            SyncEntityType.ADVANCE -> {
                val adv = database.customerAdvanceDao().getById(localId) ?: return false
                val updated = adv.copy(
                    syncUuid = adv.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                database.customerAdvanceDao().update(updated)
                SyncQueueEnqueuer.enqueueAdvance(database, updated, op, now)
                true
            }
            SyncEntityType.ADVANCE_ADJUSTMENT -> {
                val adj = database.advanceAdjustmentDao().getById(localId) ?: return false
                val updated = adj.copy(
                    syncUuid = adj.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name
                )
                syncDao.updateAdvanceAdjustment(updated)
                SyncQueueEnqueuer.enqueueAdvanceAdjustment(database, updated, op, now)
                true
            }
            SyncEntityType.RECEIPT -> {
                val rcpt = database.receiptDao().getById(localId) ?: return false
                val updated = rcpt.copy(
                    syncUuid = rcpt.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name
                )
                database.receiptDao().update(updated)
                SyncQueueEnqueuer.enqueueReceipt(database, updated, op, now)
                true
            }
            SyncEntityType.DAIRY_PROFILE -> {
                val prof = database.dairyProfileDao().getDairyProfile() ?: return false
                val updated = prof.copy(
                    syncUuid = prof.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                database.dairyProfileDao().upsertDairyProfile(updated)
                SyncQueueEnqueuer.enqueueDairyProfile(database, updated, op, now)
                true
            }
            SyncEntityType.APP_SETTINGS -> {
                val settings = database.appSettingsDao().getSettings() ?: return false
                val updated = settings.copy(
                    syncUuid = settings.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                database.appSettingsDao().upsertSettings(updated)
                SyncQueueEnqueuer.enqueueAppSettings(database, updated, op, now)
                true
            }
            SyncEntityType.SALARY_SLIP -> {
                val slip = database.salarySlipDao().getById(localId) ?: return false
                val updated = slip.copy(
                    syncUuid = slip.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                database.salarySlipDao().update(updated)
                SyncQueueEnqueuer.enqueueSalarySlip(database, updated, op, now)
                true
            }
            SyncEntityType.FEED_PRODUCT -> {
                val prod = syncDao.getFeedProductById(localId) ?: return false
                val updated = prod.copy(
                    syncUuid = prod.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                syncDao.updateFeedProduct(updated)
                SyncQueueEnqueuer.enqueueFeedProduct(database, updated, op, now)
                true
            }
            SyncEntityType.FEED_STOCK_MOVEMENT -> {
                val mov = syncDao.getFeedMovementById(localId) ?: return false
                val prod = syncDao.getFeedProductById(mov.productId)
                val updated = mov.copy(
                    syncUuid = mov.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name
                )
                syncDao.updateFeedMovement(updated)
                SyncQueueEnqueuer.enqueueFeedStockMovement(
                    database = database,
                    entity = updated,
                    productCode = prod?.productCode.orEmpty(),
                    productSyncUuid = prod?.syncUuid.orEmpty(),
                    operationType = op,
                    now = now
                )
                true
            }
            SyncEntityType.FEED_PURCHASE -> {
                val purchase = syncDao.getFeedPurchaseById(localId) ?: return false
                val items = database.animalFeedDao().getPurchaseItems(localId)
                val updated = purchase.copy(
                    syncUuid = purchase.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                syncDao.updateFeedPurchase(updated)
                SyncQueueEnqueuer.enqueueFeedPurchase(database, updated, items, op, now)
                true
            }
            SyncEntityType.FEED_ORDER -> {
                val order = syncDao.getFeedOrderById(localId) ?: return false
                val items = database.animalFeedDao().getOrderItems(localId)
                val updated = order.copy(
                    syncUuid = order.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                syncDao.updateFeedOrder(updated)
                SyncQueueEnqueuer.enqueueFeedOrder(database, updated, items, op, now)
                true
            }
            SyncEntityType.FEED_PAYMENT -> {
                val payment = syncDao.getFeedPaymentById(localId) ?: return false
                val updated = payment.copy(
                    syncUuid = payment.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                syncDao.updateFeedPayment(updated)
                SyncQueueEnqueuer.enqueueFeedPayment(database, updated, op, now)
                true
            }
            SyncEntityType.DAIRY_EXPENSE -> {
                val exp = syncDao.getDairyExpenseById(localId) ?: return false
                val updated = exp.copy(
                    syncUuid = exp.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                syncDao.updateDairyExpense(updated)
                SyncQueueEnqueuer.enqueueDairyExpense(database, updated, op, now)
                true
            }
            SyncEntityType.DAIRY_INCOME -> {
                val inc = syncDao.getDairyIncomeById(localId) ?: return false
                val updated = inc.copy(
                    syncUuid = inc.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    updatedAt = now
                )
                syncDao.updateDairyIncome(updated)
                SyncQueueEnqueuer.enqueueDairyIncome(database, updated, op, now)
                true
            }
            SyncEntityType.AUDIT_HISTORY,
            SyncEntityType.RECYCLE_BIN,
            SyncEntityType.SECURITY_EVENT -> false
        }

        if (enqueued && latchFinancialProtected) {
            val active = database.syncQueueDao().findActiveForRecord(entityType.name, localId.toString())
            if (active != null && !active.isFinancialProtected) {
                database.syncQueueDao().update(active.copy(isFinancialProtected = true))
            }
        }
        return enqueued
    }

    private suspend fun applyRemoteNonFinancial(
        entityType: SyncEntityType,
        localId: Long,
        fallbackSyncUuid: String,
        remoteJson: JSONObject,
        remoteVersion: Int,
        now: Long
    ) {
        when (entityType) {
            SyncEntityType.CUSTOMER -> {
                val local = database.customerDao().getCustomerById(localId) ?: return
                val remoteIsDeleted = remoteJson.optBoolean("isDeleted", local.isDeleted)
                val updated = local.copy(
                    customerName = remoteJson.optString("customerName", local.customerName),
                    mobileNumber = remoteJson.optString("mobileNumber", local.mobileNumber),
                    normalizedMobileNumber = remoteJson.optString("normalizedMobileNumber", local.normalizedMobileNumber),
                    village = remoteJson.optString("village", local.village),
                    fullAddress = remoteJson.optStringOrNull("fullAddress"),
                    milkType = remoteJson.optString("milkType", local.milkType),
                    accountStartDate = remoteJson.optString("accountStartDate", local.accountStartDate),
                    status = remoteJson.optString("status", local.status),
                    remarks = remoteJson.optStringOrNull("remarks"),
                    isDeleted = remoteIsDeleted,
                    deletedAt = if (remoteIsDeleted) remoteJson.optLongOrNull("deletedAt") ?: local.deletedAt else null,
                    deletedBy = if (remoteIsDeleted) remoteJson.optStringOrNull("deletedBy") ?: local.deletedBy else null,
                    deletionReason = if (remoteIsDeleted) remoteJson.optStringOrNull("deletionReason") ?: local.deletionReason else null,
                    syncUuid = local.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = remoteVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    updatedAt = now
                )
                database.customerDao().updateCustomer(updated)
            }
            SyncEntityType.DAIRY_PROFILE -> {
                val local = database.dairyProfileDao().getDairyProfile() ?: return
                val updated = local.copy(
                    dairyName = remoteJson.optString("dairyName", local.dairyName),
                    dairyCode = remoteJson.optStringOrNull("dairyCode") ?: local.dairyCode,
                    ownerName = remoteJson.optString("ownerName", local.ownerName),
                    mobileNumber = remoteJson.optString("mobileNumber", local.mobileNumber),
                    address = remoteJson.optString("address", local.address),
                    village = remoteJson.optString("village", local.village),
                    taluka = remoteJson.optString("taluka", local.taluka),
                    district = remoteJson.optString("district", local.district),
                    state = remoteJson.optString("state", local.state),
                    syncUuid = local.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = remoteVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    updatedAt = now
                )
                database.dairyProfileDao().upsertDairyProfile(updated)
            }
            SyncEntityType.APP_SETTINGS -> {
                val local = database.appSettingsDao().getSettings() ?: return
                val updated = local.copy(
                    selectedLanguage = remoteJson.optString("selectedLanguage", local.selectedLanguage),
                    themeMode = remoteJson.optString("themeMode", local.themeMode),
                    autoLockEnabled = remoteJson.optBoolean("autoLockEnabled", local.autoLockEnabled),
                    autoLockTimeoutMinutes = remoteJson.optInt("autoLockTimeoutMinutes", local.autoLockTimeoutMinutes),
                    allowFutureCollectionDate = remoteJson.optBoolean("allowFutureCollectionDate", local.allowFutureCollectionDate),
                    minFatLimit = remoteJson.optDoubleOrNull("minFatLimit") ?: local.minFatLimit,
                    maxFatLimit = remoteJson.optDoubleOrNull("maxFatLimit") ?: local.maxFatLimit,
                    minSnfLimit = remoteJson.optDoubleOrNull("minSnfLimit") ?: local.minSnfLimit,
                    maxSnfLimit = remoteJson.optDoubleOrNull("maxSnfLimit") ?: local.maxSnfLimit,
                    variationAlertsEnabled = remoteJson.optBoolean("variationAlertsEnabled", local.variationAlertsEnabled),
                    variationLookbackCount = remoteJson.optInt("variationLookbackCount", local.variationLookbackCount),
                    variationMinSamples = remoteJson.optInt("variationMinSamples", local.variationMinSamples),
                    qtyVariationPercent = remoteJson.optDouble("qtyVariationPercent", local.qtyVariationPercent),
                    fatVariationTolerance = remoteJson.optDouble("fatVariationTolerance", local.fatVariationTolerance),
                    snfVariationTolerance = remoteJson.optDouble("snfVariationTolerance", local.snfVariationTolerance),
                    syncUuid = local.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = remoteVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    updatedAt = now
                )
                database.appSettingsDao().upsertSettings(updated)
            }
            SyncEntityType.RATE_CHART -> {
                val local = database.rateChartDao().getChartById(localId) ?: return
                if (local.isLockedUsed) {
                    error("Locked rate chart cannot be overwritten by remote; choose Keep Local or Create Correction.")
                }
                val remoteIsDeleted = remoteJson.optBoolean("isDeleted", local.isDeleted)
                val updated = local.copy(
                    chartName = remoteJson.optString("chartName", local.chartName),
                    effectiveFrom = remoteJson.optString("effectiveFrom", local.effectiveFrom),
                    effectiveTo = remoteJson.optStringOrNull("effectiveTo") ?: local.effectiveTo,
                    status = remoteJson.optString("status", local.status),
                    isLockedUsed = remoteJson.optBoolean("isLockedUsed", local.isLockedUsed) || local.isLockedUsed,
                    remarks = remoteJson.optStringOrNull("remarks"),
                    isDeleted = remoteIsDeleted,
                    deletedAt = if (remoteIsDeleted) remoteJson.optLongOrNull("deletedAt") ?: local.deletedAt else null,
                    deletedBy = if (remoteIsDeleted) remoteJson.optStringOrNull("deletedBy") ?: local.deletedBy else null,
                    deletionReason = if (remoteIsDeleted) remoteJson.optStringOrNull("deletionReason") ?: local.deletionReason else null,
                    syncUuid = local.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = remoteVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    updatedAt = now
                )
                database.rateChartDao().updateChart(updated)
            }
            SyncEntityType.RATE_ENTRY -> {
                val local = database.rateEntryDao().getEntryById(localId) ?: return
                val updated = local.copy(
                    entryMode = remoteJson.optString("entryMode", local.entryMode),
                    fatValue = remoteJson.optStringOrNull("fatValue"),
                    snfValue = remoteJson.optStringOrNull("snfValue"),
                    fatMin = remoteJson.optStringOrNull("fatMin"),
                    fatMax = remoteJson.optStringOrNull("fatMax"),
                    snfMin = remoteJson.optStringOrNull("snfMin"),
                    snfMax = remoteJson.optStringOrNull("snfMax"),
                    ratePerLiter = remoteJson.optString("ratePerLiter", local.ratePerLiter),
                    effectiveFrom = remoteJson.optString("effectiveFrom", local.effectiveFrom),
                    remarks = remoteJson.optStringOrNull("remarks"),
                    status = remoteJson.optString("status", local.status),
                    syncUuid = local.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = remoteVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    updatedAt = now
                )
                database.rateEntryDao().updateEntry(updated)
            }
            SyncEntityType.FEED_PRODUCT -> {
                val local = database.tenantSyncDao().getFeedProductById(localId) ?: return
                val updated = local.copy(
                    productName = remoteJson.optString("productName", local.productName),
                    normalizedName = remoteJson.optString("normalizedName", local.normalizedName),
                    category = remoteJson.optString("category", local.category),
                    unit = remoteJson.optString("unit", local.unit),
                    purchasePrice = remoteJson.optString("purchasePrice", local.purchasePrice),
                    sellingPrice = remoteJson.optString("sellingPrice", local.sellingPrice),
                    stockQuantity = remoteJson.optDouble("stockQuantity", local.stockQuantity),
                    lowStockThreshold = remoteJson.optDouble("lowStockThreshold", local.lowStockThreshold),
                    isActive = remoteJson.optBoolean("isActive", local.isActive),
                    supplierName = remoteJson.optStringOrNull("supplierName"),
                    remarks = remoteJson.optStringOrNull("remarks"),
                    isDeleted = remoteJson.optBoolean("isDeleted", local.isDeleted),
                    syncUuid = local.syncUuid.ifBlank { fallbackSyncUuid },
                    recordVersion = remoteVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    updatedAt = now
                )
                database.tenantSyncDao().updateFeedProduct(updated)
            }
            else -> error("USE_REMOTE is not supported for ${entityType.name}; choose Keep Local or Create Correction.")
        }
    }

    private fun sanitizeJsonText(raw: String): String {
        return runCatching {
            AuditRecorder.sanitizeJsonObject(JSONObject(raw)).toString()
        }.getOrElse { raw }
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    private fun JSONObject.optLongOrNull(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key, -1L).takeIf { it >= 0L }
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val v = optDouble(key, Double.NaN)
        return if (v.isNaN()) null else v
    }
}
