package com.omkar.dairy.data.sync

import androidx.room.withTransaction
import com.omkar.dairy.data.entity.AdvanceAdjustmentEntity
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.CustomerAdvanceEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.entity.DairyIncomeEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.FeedCustomerPaymentEntity
import com.omkar.dairy.data.entity.FeedOrderEntity
import com.omkar.dairy.data.entity.FeedOrderItemEntity
import com.omkar.dairy.data.entity.FeedProductEntity
import com.omkar.dairy.data.entity.FeedPurchaseEntity
import com.omkar.dairy.data.entity.FeedPurchaseItemEntity
import com.omkar.dairy.data.entity.FeedStockMovementEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.RateChartEntity
import com.omkar.dairy.data.entity.RateEntryEntity
import com.omkar.dairy.data.entity.ReceiptEntity
import com.omkar.dairy.data.entity.SalarySlipEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.SyncQueueEntity
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import org.json.JSONArray
import org.json.JSONObject

data class TenantApplySummary(
    val appliedCount: Int = 0,
    val skippedCount: Int = 0,
    val conflictCount: Int = 0,
    val failedCount: Int = 0,
    val earliestFailedUpdatedAtMillis: Long? = null,
    val lastError: String? = null
)

/**
 * Dependency-ordered, duplicate-safe Room applier for remote tenant records.
 *
 * Guarantees:
 * - Strictly rejects records belonging to a different `tenantDairyId`.
 * - Resolves local Room foreign keys via stable `syncUuid` and natural keys
 *   (`customerCode`, `productCode`, `slipNumber`, `receiptNumber`, `orderNumber`, etc.)
 *   so auto-increment ID collisions across devices can never duplicate or corrupt financial data.
 * - Never overwrites a local record that has unsynced `PENDING` / `CONFLICT` offline edits at an
 *   equal or higher version.
 */
class TenantRecordApplier(
    private val database: OmkarDairyDatabase
) {
    private val syncDao = database.tenantSyncDao()

    private val applyOrder = listOf(
        SyncEntityType.DAIRY_PROFILE,
        SyncEntityType.APP_SETTINGS,
        SyncEntityType.CUSTOMER,
        SyncEntityType.RATE_CHART,
        SyncEntityType.RATE_ENTRY,
        SyncEntityType.MILK_COLLECTION,
        SyncEntityType.LEDGER_TRANSACTION,
        SyncEntityType.ADVANCE,
        SyncEntityType.ADVANCE_ADJUSTMENT,
        SyncEntityType.RECEIPT,
        SyncEntityType.SALARY_SLIP,
        SyncEntityType.FEED_PRODUCT,
        SyncEntityType.FEED_PURCHASE,
        SyncEntityType.FEED_ORDER,
        SyncEntityType.FEED_PAYMENT,
        SyncEntityType.FEED_STOCK_MOVEMENT,
        SyncEntityType.DAIRY_EXPENSE,
        SyncEntityType.DAIRY_INCOME
    ).withIndex().associate { it.value.name to it.index }

    suspend fun applyRemoteBatch(
        expectedTenantDairyId: String,
        ownerId: Long,
        dairyId: Long,
        records: List<RemoteTenantRecord>
    ): TenantApplySummary {
        if (expectedTenantDairyId.isBlank() || records.isEmpty()) {
            return TenantApplySummary()
        }
        val sorted = records
            .filter { it.tenantDairyId == expectedTenantDairyId }
            .sortedBy { applyOrder[it.entityType] ?: 99 }

        var applied = 0
        var skipped = records.size - sorted.size
        var conflicts = 0
        var failed = 0
        var earliestFailedTs: Long? = null
        var lastError: String? = null

        val chunkSize = 50
        for (chunk in sorted.chunked(chunkSize)) {
            val chunkOutcomes = try {
                database.withTransaction {
                    chunk.map { remote -> applySingleLocked(ownerId, dairyId, remote) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Chunk rolled back atomically; isolate failing record(s) one by one so valid
                // records still apply and Phase 17D's failed-cursor clamping stays exact.
                for (remote in chunk) {
                    val outcome = try {
                        database.withTransaction {
                            applySingleLocked(ownerId, dairyId, remote)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        failed++
                        if (remote.updatedAtMillis > 0L) {
                            earliestFailedTs = earliestFailedTs?.let { minOf(it, remote.updatedAtMillis) }
                                ?: remote.updatedAtMillis
                        }
                        lastError = com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(
                            t.localizedMessage ?: t.javaClass.simpleName
                        )
                        continue
                    }
                    when (outcome) {
                        ApplyResult.APPLIED -> applied++
                        ApplyResult.SKIPPED -> skipped++
                        ApplyResult.CONFLICT -> conflicts++
                    }
                }
                continue
            }
            for (outcome in chunkOutcomes) {
                when (outcome) {
                    ApplyResult.APPLIED -> applied++
                    ApplyResult.SKIPPED -> skipped++
                    ApplyResult.CONFLICT -> conflicts++
                }
            }
        }
        return TenantApplySummary(
            appliedCount = applied,
            skippedCount = skipped,
            conflictCount = conflicts,
            failedCount = failed,
            earliestFailedUpdatedAtMillis = earliestFailedTs,
            lastError = lastError
        )
    }

    private enum class ApplyResult { APPLIED, SKIPPED, CONFLICT }

    private suspend fun applySingleLocked(
        ownerId: Long,
        dairyId: Long,
        remote: RemoteTenantRecord
    ): ApplyResult {
        val json = runCatching { JSONObject(remote.payloadJson) }.getOrNull() ?: return ApplyResult.SKIPPED
        val type = SyncEntityType.fromCode(remote.entityType)
        val now = System.currentTimeMillis()
        val syncUuid = remote.syncUuid.ifBlank { json.optString("syncUuid") }
        if (syncUuid.isBlank()) return ApplyResult.SKIPPED

        return when (type) {
            SyncEntityType.DAIRY_PROFILE -> applyDairyProfile(ownerId, json, remote, syncUuid, now)
            SyncEntityType.APP_SETTINGS -> applyAppSettings(json, remote, syncUuid, now)
            SyncEntityType.CUSTOMER -> applyCustomer(ownerId, dairyId, json, remote, syncUuid, now)
            SyncEntityType.RATE_CHART -> applyRateChart(json, remote, syncUuid, now)
            SyncEntityType.RATE_ENTRY -> applyRateEntry(json, remote, syncUuid, now)
            SyncEntityType.MILK_COLLECTION -> applyMilkCollection(json, remote, syncUuid, now)
            SyncEntityType.LEDGER_TRANSACTION -> applyLedgerTx(json, remote, syncUuid, now)
            SyncEntityType.ADVANCE -> applyAdvance(json, remote, syncUuid, now)
            SyncEntityType.ADVANCE_ADJUSTMENT -> applyAdvanceAdjustment(json, remote, syncUuid, now)
            SyncEntityType.RECEIPT -> applyReceipt(json, remote, syncUuid, now)
            SyncEntityType.SALARY_SLIP -> applySalarySlip(ownerId, dairyId, json, remote, syncUuid, now)
            SyncEntityType.FEED_PRODUCT -> applyFeedProduct(ownerId, dairyId, json, remote, syncUuid, now)
            SyncEntityType.FEED_PURCHASE -> applyFeedPurchase(ownerId, dairyId, json, remote, syncUuid, now)
            SyncEntityType.FEED_ORDER -> applyFeedOrder(ownerId, dairyId, json, remote, syncUuid, now)
            SyncEntityType.FEED_PAYMENT -> applyFeedPayment(ownerId, dairyId, json, remote, syncUuid, now)
            SyncEntityType.FEED_STOCK_MOVEMENT -> applyFeedMovement(ownerId, dairyId, json, remote, syncUuid, now)
            SyncEntityType.DAIRY_EXPENSE -> applyDairyExpense(ownerId, dairyId, json, remote, syncUuid, now)
            SyncEntityType.DAIRY_INCOME -> applyDairyIncome(ownerId, dairyId, json, remote, syncUuid, now)
            else -> ApplyResult.SKIPPED
        }
    }

    private suspend fun shouldAcceptRemote(
        entityType: SyncEntityType,
        localRecordId: Long,
        localVersion: Int,
        localSyncStatus: String,
        remote: RemoteTenantRecord,
        localIsDeleted: Boolean? = null
    ): ApplyResult {
        val hasLocalUnsynced = localSyncStatus == SyncRecordStatus.PENDING.name ||
            localSyncStatus == SyncRecordStatus.CONFLICT.name
        if (remote.recordVersion > localVersion) {
            return if (hasLocalUnsynced) ApplyResult.CONFLICT else ApplyResult.APPLIED
        }
        if (remote.recordVersion == localVersion) {
            if (hasLocalUnsynced) {
                val active = database.syncQueueDao().findActiveForRecord(entityType.name, localRecordId.toString())
                if (active != null && remote.lastOperationId.isNotBlank() && active.operationId == remote.lastOperationId) {
                    return ApplyResult.SKIPPED
                }
                return ApplyResult.CONFLICT
            }
            if (localIsDeleted != null && localIsDeleted != remote.deleted) {
                return ApplyResult.CONFLICT
            }
        }
        return ApplyResult.SKIPPED
    }

    private suspend fun persistConflictLocked(
        entityType: SyncEntityType,
        localRecordId: Long,
        localSyncUuid: String,
        localVersion: Int,
        localJson: String,
        isFinancialProtected: Boolean,
        remote: RemoteTenantRecord,
        now: Long
    ) {
        val queueDao = database.syncQueueDao()
        val idStr = localRecordId.toString()
        val sanitizedLocal = runCatching {
            AuditRecorder.sanitizeJsonObject(JSONObject(localJson)).toString()
        }.getOrElse { "{}" }.take(64000)
        val sanitizedRemote = runCatching {
            AuditRecorder.sanitizeJsonObject(JSONObject(remote.payloadJson)).toString()
        }.getOrElse { "{}" }.take(64000)
        val effectiveProtected = isFinancialProtected || remote.financialProtected
        val effectiveSyncUuid = localSyncUuid.ifBlank { remote.syncUuid }

        val existingConflict = queueDao.findConflictForRecord(entityType.name, idStr)
        if (existingConflict != null) {
            queueDao.update(
                existingConflict.copy(
                    recordVersion = localVersion,
                    isFinancialProtected = existingConflict.isFinancialProtected || effectiveProtected,
                    conflictLocalJson = sanitizedLocal,
                    conflictRemoteJson = sanitizedRemote,
                    conflictRemoteVersion = remote.recordVersion,
                    conflictRemoteUpdatedAt = remote.updatedAtMillis.takeIf { it > 0L },
                    conflictDetectedAt = existingConflict.conflictDetectedAt ?: now,
                    updatedAt = now
                )
            )
            return
        }

        val existingActive = queueDao.findActiveForRecord(entityType.name, idStr)
        if (existingActive != null) {
            queueDao.update(
                existingActive.copy(
                    status = SyncRecordStatus.CONFLICT.name,
                    recordVersion = localVersion,
                    isFinancialProtected = existingActive.isFinancialProtected || effectiveProtected,
                    conflictLocalJson = sanitizedLocal,
                    conflictRemoteJson = sanitizedRemote,
                    conflictRemoteVersion = remote.recordVersion,
                    conflictRemoteUpdatedAt = remote.updatedAtMillis.takeIf { it > 0L },
                    conflictDetectedAt = now,
                    updatedAt = now
                )
            )
            return
        }

        val conflictOpId = "CONFLICT_${entityType.name}_${idStr}_r${remote.recordVersion}_$now"
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .take(120)
        queueDao.insert(
            SyncQueueEntity(
                operationId = conflictOpId,
                entityType = entityType.name,
                localRecordId = idStr,
                syncUuid = effectiveSyncUuid,
                operationType = if (remote.deleted) "SOFT_DELETE" else "UPDATE",
                payloadJson = sanitizedLocal,
                recordVersion = localVersion,
                clientUpdatedAt = now,
                isFinancialProtected = effectiveProtected,
                status = SyncRecordStatus.CONFLICT.name,
                retryCount = 0,
                lastError = null,
                conflictLocalJson = sanitizedLocal,
                conflictRemoteJson = sanitizedRemote,
                conflictRemoteVersion = remote.recordVersion,
                conflictRemoteUpdatedAt = remote.updatedAtMillis.takeIf { it > 0L },
                conflictDetectedAt = now,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    private fun JSONObject.CompanionSafeOf(vararg pairs: Pair<String, Any?>): String {
        val obj = JSONObject()
        for ((k, v) in pairs) {
            if (v != null) obj.put(k, v)
        }
        return obj.toString()
    }

    private suspend fun resolveCustomerId(json: JSONObject): Long? {
        val custUuid = json.optString("customerSyncUuid").takeIf { it.isNotBlank() }
        if (custUuid != null) {
            syncDao.getCustomerBySyncUuid(custUuid)?.let { return it.customerId }
        }
        val code = json.optString("customerCodeSnapshot")
            .ifBlank { json.optString("customerCode") }
            .ifBlank { json.optString("customerCodeRef") }
        if (code.isNotBlank()) {
            syncDao.getCustomerByCode(code)?.let { return it.customerId }
        }
        val mobile = json.optString("mobileNumberSnapshot")
            .ifBlank { json.optString("customerMobileSnapshot") }
        if (mobile.isNotBlank()) {
            syncDao.getCustomerByMobile(mobile)?.let { return it.customerId }
        }
        val rawId = json.optLong("customerId", 0L)
        if (rawId > 0L) {
            database.customerDao().getCustomerById(rawId)?.let { return it.customerId }
        }
        return null
    }

    private suspend fun applyDairyProfile(
        ownerId: Long,
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val existing = syncDao.getDairyProfileForOwner(ownerId)
        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.DAIRY_PROFILE, existing.dairyId, existing.recordVersion, existing.syncStatus, remote)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "dairyId" to existing.dairyId,
                    "dairyName" to existing.dairyName,
                    "ownerName" to existing.ownerName,
                    "mobileNumber" to existing.mobileNumber,
                    "village" to existing.village,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.DAIRY_PROFILE, existing.dairyId, existing.syncUuid, existing.recordVersion, localSnap, false, remote, now)
                syncDao.upsertDairyProfile(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.upsertDairyProfile(
                existing.copy(
                    dairyName = json.optString("dairyName", existing.dairyName),
                    dairyCode = json.optStringOrNull("dairyCode") ?: existing.dairyCode,
                    ownerName = json.optString("ownerName", existing.ownerName),
                    mobileNumber = json.optString("mobileNumber", existing.mobileNumber),
                    address = json.optString("address", existing.address),
                    village = json.optString("village", existing.village),
                    taluka = json.optString("taluka", existing.taluka),
                    district = json.optString("district", existing.district),
                    state = json.optString("state", existing.state),
                    tenantDairyCode = remote.tenantDairyId.ifBlank { existing.tenantDairyCode },
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }
        syncDao.upsertDairyProfile(
            DairyProfileEntity(
                dairyId = 0L,
                ownerId = ownerId,
                dairyName = json.optString("dairyName", "Dairy"),
                dairyCode = json.optStringOrNull("dairyCode"),
                ownerName = json.optString("ownerName", "Owner"),
                mobileNumber = json.optString("mobileNumber", ""),
                address = json.optString("address", ""),
                village = json.optString("village", ""),
                taluka = json.optString("taluka", ""),
                district = json.optString("district", ""),
                state = json.optString("state", "Maharashtra"),
                createdAt = json.optLong("updatedAt", now),
                updatedAt = json.optLong("updatedAt", now),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid,
                tenantDairyCode = remote.tenantDairyId,
                contactNumber = json.optString("mobileNumber", "")
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyAppSettings(
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val existing = syncDao.getAppSettings()
        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.APP_SETTINGS, existing.settingId, existing.recordVersion, existing.syncStatus, remote)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "settingId" to existing.settingId,
                    "selectedLanguage" to existing.selectedLanguage,
                    "themeMode" to existing.themeMode,
                    "autoLockEnabled" to existing.autoLockEnabled,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.APP_SETTINGS, existing.settingId, existing.syncUuid, existing.recordVersion, localSnap, false, remote, now)
                syncDao.upsertAppSettings(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.upsertAppSettings(
                existing.copy(
                    selectedLanguage = json.optString("selectedLanguage", existing.selectedLanguage),
                    themeMode = json.optString("themeMode", existing.themeMode),
                    autoLockEnabled = json.optBoolean("autoLockEnabled", existing.autoLockEnabled),
                    autoLockTimeoutMinutes = json.optInt("autoLockTimeoutMinutes", existing.autoLockTimeoutMinutes),
                    allowFutureCollectionDate = json.optBoolean("allowFutureCollectionDate", existing.allowFutureCollectionDate),
                    minFatLimit = json.optDoubleOrNull("minFatLimit") ?: existing.minFatLimit,
                    maxFatLimit = json.optDoubleOrNull("maxFatLimit") ?: existing.maxFatLimit,
                    minSnfLimit = json.optDoubleOrNull("minSnfLimit") ?: existing.minSnfLimit,
                    maxSnfLimit = json.optDoubleOrNull("maxSnfLimit") ?: existing.maxSnfLimit,
                    variationAlertsEnabled = json.optBoolean("variationAlertsEnabled", existing.variationAlertsEnabled),
                    variationLookbackCount = json.optInt("variationLookbackCount", existing.variationLookbackCount),
                    variationMinSamples = json.optInt("variationMinSamples", existing.variationMinSamples),
                    qtyVariationPercent = json.optDouble("qtyVariationPercent", existing.qtyVariationPercent),
                    fatVariationTolerance = json.optDouble("fatVariationTolerance", existing.fatVariationTolerance),
                    snfVariationTolerance = json.optDouble("snfVariationTolerance", existing.snfVariationTolerance),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }
        syncDao.upsertAppSettings(
            AppSettingsEntity(
                settingId = 1L,
                selectedLanguage = json.optString("selectedLanguage", "mr"),
                themeMode = json.optString("themeMode", "LIGHT"),
                autoLockEnabled = json.optBoolean("autoLockEnabled", true),
                autoLockTimeoutMinutes = json.optInt("autoLockTimeoutMinutes", 5),
                allowFutureCollectionDate = json.optBoolean("allowFutureCollectionDate", false),
                createdAt = now,
                updatedAt = json.optLong("updatedAt", now),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyCustomer(
        ownerId: Long,
        dairyId: Long,
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val code = json.optString("customerCode").ifBlank { return ApplyResult.SKIPPED }
        val normalizedMobile = json.optString("normalizedMobileNumber")
            .ifBlank { json.optString("mobileNumber") }
        val existing = syncDao.getCustomerBySyncUuid(syncUuid)
            ?: syncDao.getCustomerByCode(code)
            ?: normalizedMobile.takeIf { it.isNotBlank() }?.let { syncDao.getCustomerByMobile(it) }

        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.CUSTOMER, existing.customerId, existing.recordVersion, existing.syncStatus, remote, existing.isDeleted)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "customerId" to existing.customerId,
                    "customerCode" to existing.customerCode,
                    "customerName" to existing.customerName,
                    "mobileNumber" to existing.mobileNumber,
                    "village" to existing.village,
                    "milkType" to existing.milkType,
                    "status" to existing.status,
                    "isDeleted" to existing.isDeleted,
                    "deletedAt" to existing.deletedAt,
                    "deletionReason" to existing.deletionReason,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.CUSTOMER, existing.customerId, existing.syncUuid, existing.recordVersion, localSnap, false, remote, now)
                syncDao.updateCustomer(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateCustomer(
                existing.copy(
                    customerName = json.optString("customerName", existing.customerName),
                    mobileNumber = json.optString("mobileNumber", existing.mobileNumber),
                    normalizedMobileNumber = normalizedMobile.ifBlank { existing.normalizedMobileNumber },
                    village = json.optString("village", existing.village),
                    fullAddress = json.optStringOrNull("fullAddress"),
                    milkType = json.optString("milkType", existing.milkType),
                    accountStartDate = json.optString("accountStartDate", existing.accountStartDate),
                    status = json.optString("status", existing.status),
                    remarks = json.optStringOrNull("remarks"),
                    isDeleted = json.optBoolean("isDeleted", existing.isDeleted),
                    deletedAt = json.optLongOrNull("deletedAt"),
                    deletedBy = json.optStringOrNull("deletedBy"),
                    deletionReason = json.optStringOrNull("deletionReason"),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now),
                    ownerId = ownerId,
                    dairyId = dairyId
                )
            )
            return ApplyResult.APPLIED
        }

        syncDao.insertCustomer(
            CustomerEntity(
                customerId = 0L,
                customerCode = code,
                customerName = json.optString("customerName", code),
                mobileNumber = json.optString("mobileNumber", normalizedMobile),
                normalizedMobileNumber = normalizedMobile,
                village = json.optString("village", ""),
                fullAddress = json.optStringOrNull("fullAddress"),
                milkType = json.optString("milkType", "COW"),
                accountStartDate = json.optString("accountStartDate", "2025-01-01"),
                status = json.optString("status", "ACTIVE"),
                remarks = json.optStringOrNull("remarks"),
                createdAt = json.optLong("updatedAt", now),
                updatedAt = json.optLong("updatedAt", now),
                isDeleted = json.optBoolean("isDeleted", false),
                deletedAt = json.optLongOrNull("deletedAt"),
                deletedBy = json.optStringOrNull("deletedBy"),
                deletionReason = json.optStringOrNull("deletionReason"),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid,
                ownerId = ownerId,
                dairyId = dairyId
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyRateChart(
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val milkType = json.optString("milkType", "COW")
        val chartVersion = json.optInt("chartVersion", 1)
        val existing = syncDao.getRateChartBySyncUuid(syncUuid)
            ?: syncDao.getRateChartByVersion(milkType, chartVersion)
        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.RATE_CHART, existing.rateChartId, existing.recordVersion, existing.syncStatus, remote, existing.isDeleted)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "rateChartId" to existing.rateChartId,
                    "chartName" to existing.chartName,
                    "milkType" to existing.milkType,
                    "status" to existing.status,
                    "isLockedUsed" to existing.isLockedUsed,
                    "isDeleted" to existing.isDeleted,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.RATE_CHART, existing.rateChartId, existing.syncUuid, existing.recordVersion, localSnap, existing.isLockedUsed, remote, now)
                syncDao.updateRateChart(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateRateChart(
                existing.copy(
                    chartName = json.optString("chartName", existing.chartName),
                    effectiveFrom = json.optString("effectiveFrom", existing.effectiveFrom),
                    effectiveTo = json.optStringOrNull("effectiveTo"),
                    status = json.optString("status", existing.status),
                    isLockedUsed = json.optBoolean("isLockedUsed", existing.isLockedUsed) || existing.isLockedUsed,
                    remarks = json.optStringOrNull("remarks"),
                    isDeleted = json.optBoolean("isDeleted", existing.isDeleted),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }
        syncDao.insertRateChart(
            RateChartEntity(
                rateChartId = 0L,
                chartName = json.optString("chartName", "Rate Chart"),
                milkType = milkType,
                effectiveFrom = json.optString("effectiveFrom", "2025-01-01"),
                effectiveTo = json.optStringOrNull("effectiveTo"),
                chartVersion = chartVersion,
                status = json.optString("status", "ACTIVE"),
                isLockedUsed = json.optBoolean("isLockedUsed", false),
                remarks = json.optStringOrNull("remarks"),
                createdBy = "Cloud Sync",
                updatedBy = "Cloud Sync",
                createdAt = json.optLong("updatedAt", now),
                updatedAt = json.optLong("updatedAt", now),
                isDeleted = json.optBoolean("isDeleted", false),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyRateEntry(
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val milkType = json.optString("milkType", "COW")
        val chartUuid = json.optString("rateChartSyncUuid")
        val localChartId = chartUuid.takeIf { it.isNotBlank() }?.let { syncDao.getRateChartBySyncUuid(it)?.rateChartId }
            ?: json.optLong("rateChartId", 0L).takeIf { database.rateChartDao().getChartById(it) != null }
            ?: return ApplyResult.SKIPPED
        val existing = syncDao.getRateEntryBySyncUuid(syncUuid)
        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.RATE_ENTRY, existing.rateEntryId, existing.recordVersion, existing.syncStatus, remote)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "rateEntryId" to existing.rateEntryId,
                    "milkType" to existing.milkType,
                    "fatValue" to existing.fatValue,
                    "snfValue" to existing.snfValue,
                    "ratePerLiter" to existing.ratePerLiter,
                    "status" to existing.status,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.RATE_ENTRY, existing.rateEntryId, existing.syncUuid, existing.recordVersion, localSnap, false, remote, now)
                syncDao.updateRateEntry(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateRateEntry(
                existing.copy(
                    rateChartId = localChartId,
                    entryMode = json.optString("entryMode", existing.entryMode),
                    fatValue = json.optStringOrNull("fatValue"),
                    snfValue = json.optStringOrNull("snfValue"),
                    fatMin = json.optStringOrNull("fatMin"),
                    fatMax = json.optStringOrNull("fatMax"),
                    snfMin = json.optStringOrNull("snfMin"),
                    snfMax = json.optStringOrNull("snfMax"),
                    ratePerLiter = json.optString("ratePerLiter", existing.ratePerLiter),
                    effectiveFrom = json.optString("effectiveFrom", existing.effectiveFrom),
                    remarks = json.optStringOrNull("remarks"),
                    status = json.optString("status", existing.status),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }
        syncDao.insertRateEntry(
            RateEntryEntity(
                rateEntryId = 0L,
                rateChartId = localChartId,
                milkType = milkType,
                entryMode = json.optString("entryMode", "EXACT"),
                fatValue = json.optStringOrNull("fatValue"),
                snfValue = json.optStringOrNull("snfValue"),
                fatMin = json.optStringOrNull("fatMin"),
                fatMax = json.optStringOrNull("fatMax"),
                snfMin = json.optStringOrNull("snfMin"),
                snfMax = json.optStringOrNull("snfMax"),
                ratePerLiter = json.optString("ratePerLiter", "0.00"),
                effectiveFrom = json.optString("effectiveFrom", "2025-01-01"),
                remarks = json.optStringOrNull("remarks"),
                status = json.optString("status", "ACTIVE"),
                createdBy = "Cloud Sync",
                updatedBy = "Cloud Sync",
                createdAt = json.optLong("updatedAt", now),
                updatedAt = json.optLong("updatedAt", now),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyMilkCollection(
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val customerId = resolveCustomerId(json) ?: return ApplyResult.SKIPPED
        val date = json.optString("collectionDate")
        val session = json.optString("session")
        val milkType = json.optString("milkType")
        val isDeleted = json.optBoolean("isDeleted", false)

        // Check both syncUuid and active natural key to prevent duplicate milk entries across devices.
        val existing = syncDao.getMilkCollectionBySyncUuid(syncUuid)
            ?: if (!isDeleted) syncDao.getActiveMilkCollectionNaturalKey(customerId, date, session, milkType) else null

        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.MILK_COLLECTION, existing.collectionId, existing.recordVersion, existing.syncStatus, remote, existing.isDeleted)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "collectionId" to existing.collectionId,
                    "collectionDate" to existing.collectionDate,
                    "session" to existing.session,
                    "milkType" to existing.milkType,
                    "liters" to existing.liters,
                    "fat" to existing.fat,
                    "snf" to existing.snf,
                    "ratePerLiter" to existing.ratePerLiter,
                    "totalAmount" to existing.totalAmount,
                    "rateStatus" to existing.rateStatus,
                    "isDeleted" to existing.isDeleted,
                    "isReversed" to existing.isReversed,
                    "recordVersion" to existing.recordVersion
                )
                val protected = existing.rateStatus == "CALCULATED" || existing.isReversed
                persistConflictLocked(SyncEntityType.MILK_COLLECTION, existing.collectionId, existing.syncUuid, existing.recordVersion, localSnap, protected, remote, now)
                syncDao.updateMilkCollection(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateMilkCollection(
                existing.copy(
                    customerId = customerId,
                    liters = json.optDouble("liters", existing.liters),
                    fat = json.optDouble("fat", existing.fat),
                    snf = json.optDouble("snf", existing.snf),
                    ratePerLiter = json.optStringOrNull("ratePerLiter"),
                    totalAmount = json.optStringOrNull("totalAmount"),
                    rateStatus = json.optString("rateStatus", existing.rateStatus),
                    rateSourceId = json.optStringOrNull("rateSourceId"),
                    calculationVersion = json.optStringOrNull("calculationVersion"),
                    pendingReason = json.optStringOrNull("pendingReason"),
                    isDeleted = isDeleted,
                    isReversed = json.optBoolean("isReversed", existing.isReversed),
                    reversedReason = json.optStringOrNull("reversedReason"),
                    reversedAt = json.optLongOrNull("reversedAt"),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    modifiedAt = json.optLong("modifiedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }

        syncDao.insertMilkCollection(
            MilkCollectionEntity(
                collectionId = 0L,
                customerId = customerId,
                customerCodeSnapshot = json.optString("customerCodeSnapshot", ""),
                customerNameSnapshot = json.optString("customerNameSnapshot", ""),
                mobileNumberSnapshot = json.optString("mobileNumberSnapshot", ""),
                collectionDate = date,
                session = session,
                milkType = milkType,
                liters = json.optDouble("liters", 0.0),
                fat = json.optDouble("fat", 0.0),
                snf = json.optDouble("snf", 0.0),
                ratePerLiter = json.optStringOrNull("ratePerLiter"),
                totalAmount = json.optStringOrNull("totalAmount"),
                rateStatus = json.optString("rateStatus", "PENDING"),
                rateSourceId = json.optStringOrNull("rateSourceId"),
                calculationVersion = json.optStringOrNull("calculationVersion"),
                pendingReason = json.optStringOrNull("pendingReason"),
                createdAt = json.optLong("modifiedAt", now),
                modifiedAt = json.optLong("modifiedAt", now),
                isDeleted = isDeleted,
                isReversed = json.optBoolean("isReversed", false),
                reversedReason = json.optStringOrNull("reversedReason"),
                reversedAt = json.optLongOrNull("reversedAt"),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyLedgerTx(
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val customerId = resolveCustomerId(json) ?: return ApplyResult.SKIPPED
        val sourceType = json.optStringOrNull("sourceType")
        val sourceSyncUuid = json.optStringOrNull("sourceSyncUuid")
        val resolvedSourceId = when {
            sourceType == "MILK_COLLECTION" && sourceSyncUuid != null ->
                syncDao.getMilkCollectionBySyncUuid(sourceSyncUuid)?.collectionId
            sourceType == "ADVANCE" && sourceSyncUuid != null ->
                syncDao.getAdvanceBySyncUuid(sourceSyncUuid)?.advanceId
            else -> json.optLongOrNull("sourceId")
        }
        val existing = syncDao.getLedgerTxBySyncUuid(syncUuid)
            ?: if (sourceType != null && resolvedSourceId != null) {
                syncDao.getLedgerTxBySource(sourceType, resolvedSourceId)
            } else null

        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.LEDGER_TRANSACTION, existing.transactionId, existing.recordVersion, existing.syncStatus, remote)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "transactionId" to existing.transactionId,
                    "transactionDate" to existing.transactionDate,
                    "transactionType" to existing.transactionType,
                    "creditAmount" to existing.creditAmount,
                    "debitAmount" to existing.debitAmount,
                    "status" to existing.status,
                    "description" to existing.description,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.LEDGER_TRANSACTION, existing.transactionId, existing.syncUuid, existing.recordVersion, localSnap, true, remote, now)
                syncDao.updateLedgerTx(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateLedgerTx(
                existing.copy(
                    status = json.optString("status", existing.status),
                    creditAmount = json.optString("creditAmount", existing.creditAmount),
                    debitAmount = json.optString("debitAmount", existing.debitAmount),
                    description = json.optString("description", existing.description),
                    reversedTransactionId = json.optLongOrNull("reversedTransactionId")
                        ?.takeIf { database.customerLedgerDao().getById(it) != null }
                        ?: existing.reversedTransactionId,
                    remarks = json.optStringOrNull("remarks"),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }

        // Prevent unique(sourceType, sourceId) violations on cross-device inserts by scoping missing sourceId safely.
        val safeSourceId = if (sourceType != null && resolvedSourceId != null &&
            syncDao.getLedgerTxBySource(sourceType, resolvedSourceId) == null
        ) resolvedSourceId else null

        syncDao.insertLedgerTx(
            CustomerLedgerTransactionEntity(
                transactionId = 0L,
                customerId = customerId,
                transactionDate = json.optString("transactionDate", "2025-01-01"),
                transactionType = json.optString("transactionType", "MANUAL_CREDIT_ADJUSTMENT"),
                creditAmount = json.optString("creditAmount", "0.00"),
                debitAmount = json.optString("debitAmount", "0.00"),
                description = json.optString("description", "Synced transaction"),
                sourceType = if (safeSourceId != null) sourceType else null,
                sourceId = safeSourceId,
                referenceNumber = json.optStringOrNull("referenceNumber"),
                paymentMode = json.optStringOrNull("paymentMode"),
                paymentType = json.optStringOrNull("paymentType"),
                status = json.optString("status", "POSTED"),
                reversedTransactionId = json.optLongOrNull("reversedTransactionId")
                    ?.takeIf { database.customerLedgerDao().getById(it) != null },
                remarks = json.optStringOrNull("remarks"),
                createdAt = json.optLong("updatedAt", now),
                updatedAt = json.optLong("updatedAt", now),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyAdvance(
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val customerId = resolveCustomerId(json) ?: return ApplyResult.SKIPPED
        val existing = syncDao.getAdvanceBySyncUuid(syncUuid)
        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.ADVANCE, existing.advanceId, existing.recordVersion, existing.syncStatus, remote)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "advanceId" to existing.advanceId,
                    "advanceDate" to existing.advanceDate,
                    "originalAmount" to existing.originalAmount,
                    "remainingAmount" to existing.remainingAmount,
                    "status" to existing.status,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.ADVANCE, existing.advanceId, existing.syncUuid, existing.recordVersion, localSnap, true, remote, now)
                syncDao.updateAdvance(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateAdvance(
                existing.copy(
                    remainingAmount = json.optString("remainingAmount", existing.remainingAmount),
                    status = json.optString("status", existing.status),
                    remarks = json.optStringOrNull("remarks"),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }
        syncDao.insertAdvance(
            CustomerAdvanceEntity(
                advanceId = 0L,
                customerId = customerId,
                advanceDate = json.optString("advanceDate", "2025-01-01"),
                originalAmount = json.optString("originalAmount", "0.00"),
                remainingAmount = json.optString("remainingAmount", "0.00"),
                purpose = json.optStringOrNull("purpose"),
                paymentMode = json.optString("paymentMode", "CASH"),
                referenceNumber = json.optStringOrNull("referenceNumber"),
                status = json.optString("status", "ACTIVE"),
                remarks = json.optStringOrNull("remarks"),
                createdAt = json.optLong("updatedAt", now),
                updatedAt = json.optLong("updatedAt", now),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyAdvanceAdjustment(
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        if (syncDao.getAdvanceAdjustmentBySyncUuid(syncUuid) != null) return ApplyResult.SKIPPED
        val customerId = resolveCustomerId(json) ?: return ApplyResult.SKIPPED
        val advUuid = json.optStringOrNull("advanceSyncUuid")
        val advanceId = advUuid?.let { syncDao.getAdvanceBySyncUuid(it)?.advanceId }
            ?: json.optLong("advanceId", 0L).takeIf { database.customerAdvanceDao().getById(it) != null }
            ?: return ApplyResult.SKIPPED
        syncDao.insertAdvanceAdjustment(
            AdvanceAdjustmentEntity(
                adjustmentId = 0L,
                advanceId = advanceId,
                customerId = customerId,
                adjustmentDate = json.optString("adjustmentDate", "2025-01-01"),
                adjustmentAmount = json.optString("adjustmentAmount", "0.00"),
                adjustmentKind = json.optString("adjustmentKind", "BILL_ADJUSTMENT"),
                targetTransactionId = json.optLongOrNull("targetTransactionId")
                    ?.takeIf { database.customerLedgerDao().getById(it) != null },
                remarks = json.optStringOrNull("remarks"),
                createdAt = json.optLong("updatedAt", now),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyReceipt(
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val customerId = resolveCustomerId(json) ?: return ApplyResult.SKIPPED
        val receiptNumber = json.optString("receiptNumber").ifBlank { return ApplyResult.SKIPPED }
        val existing = syncDao.getReceiptByKey(syncUuid, receiptNumber)
        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.RECEIPT, existing.receiptId, existing.recordVersion, existing.syncStatus, remote)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "receiptId" to existing.receiptId,
                    "receiptNumber" to existing.receiptNumber,
                    "amountText" to existing.amountText,
                    "status" to existing.status,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.RECEIPT, existing.receiptId, existing.syncUuid, existing.recordVersion, localSnap, true, remote, now)
                syncDao.updateReceipt(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateReceipt(
                existing.copy(
                    status = json.optString("status", existing.status),
                    amountText = json.optStringOrNull("amountText") ?: existing.amountText,
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid
                )
            )
            return ApplyResult.APPLIED
        }
        syncDao.insertReceipt(
            ReceiptEntity(
                receiptId = 0L,
                receiptNumber = receiptNumber,
                receiptType = json.optString("receiptType", "MILK_COLLECTION"),
                customerId = customerId,
                periodStartDate = json.optStringOrNull("periodStartDate"),
                periodEndDate = json.optStringOrNull("periodEndDate"),
                amountText = json.optStringOrNull("amountText"),
                rateStatusSnapshot = json.optStringOrNull("rateStatusSnapshot"),
                generatedAt = json.optLong("generatedAt", now),
                fileName = json.optString("fileName", "$receiptNumber.pdf"),
                status = json.optString("status", "GENERATED"),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applySalarySlip(
        ownerId: Long,
        dairyId: Long,
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val customerId = resolveCustomerId(json) ?: return ApplyResult.SKIPPED
        val slipNumber = json.optString("slipNumber").ifBlank { return ApplyResult.SKIPPED }
        val start = json.optString("periodStartDate")
        val end = json.optString("periodEndDate")
        val milkType = json.optString("milkType", "COW")
        val existing = syncDao.getSalarySlipByKey(syncUuid, ownerId, dairyId, slipNumber)
            ?: syncDao.getSalarySlipByPeriod(ownerId, dairyId, customerId, start, end, milkType)
        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.SALARY_SLIP, existing.salarySlipId, existing.recordVersion, existing.syncStatus, remote)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "salarySlipId" to existing.salarySlipId,
                    "slipNumber" to existing.slipNumber,
                    "milkAmountText" to existing.milkAmountText,
                    "netPayableText" to existing.netPayableText,
                    "closingDueText" to existing.closingDueText,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.SALARY_SLIP, existing.salarySlipId, existing.syncUuid, existing.recordVersion, localSnap, true, remote, now)
                syncDao.updateSalarySlip(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateSalarySlip(
                existing.copy(
                    totalEntries = json.optInt("totalEntries", existing.totalEntries),
                    totalLiters = json.optDouble("totalLiters", existing.totalLiters),
                    avgFat = json.optDouble("avgFat", existing.avgFat),
                    avgSnf = json.optDouble("avgSnf", existing.avgSnf),
                    ratePerLiterText = json.optString("ratePerLiterText", existing.ratePerLiterText),
                    milkAmountText = json.optString("milkAmountText", existing.milkAmountText),
                    openingBalanceText = json.optString("openingBalanceText", existing.openingBalanceText),
                    deductionsText = json.optString("deductionsText", existing.deductionsText),
                    advancesAdjustedText = json.optString("advancesAdjustedText", existing.advancesAdjustedText),
                    netPayableText = json.optString("netPayableText", existing.netPayableText),
                    closingDueText = json.optString("closingDueText", existing.closingDueText),
                    remarks = json.optStringOrNull("remarks"),
                    isManuallyEdited = json.optBoolean("isManuallyEdited", existing.isManuallyEdited),
                    modifiedBy = json.optStringOrNull("modifiedBy"),
                    modifiedAt = json.optLongOrNull("modifiedAt"),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }
        syncDao.insertSalarySlip(
            SalarySlipEntity(
                salarySlipId = 0L,
                ownerId = ownerId,
                dairyId = dairyId,
                customerId = customerId,
                slipNumber = slipNumber,
                periodStartDate = start,
                periodEndDate = end,
                milkType = milkType,
                totalEntries = json.optInt("totalEntries", 0),
                totalLiters = json.optDouble("totalLiters", 0.0),
                avgFat = json.optDouble("avgFat", 0.0),
                avgSnf = json.optDouble("avgSnf", 0.0),
                ratePerLiterText = json.optString("ratePerLiterText", "0.00"),
                milkAmountText = json.optString("milkAmountText", "0.00"),
                openingBalanceText = json.optString("openingBalanceText", "0.00"),
                deductionsText = json.optString("deductionsText", "0.00"),
                advancesAdjustedText = json.optString("advancesAdjustedText", "0.00"),
                netPayableText = json.optString("netPayableText", "0.00"),
                closingDueText = json.optString("closingDueText", "0.00"),
                remarks = json.optStringOrNull("remarks"),
                isManuallyEdited = json.optBoolean("isManuallyEdited", false),
                modifiedBy = json.optStringOrNull("modifiedBy"),
                modifiedAt = json.optLongOrNull("modifiedAt"),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid,
                createdAt = json.optLong("updatedAt", now),
                updatedAt = json.optLong("updatedAt", now)
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyFeedProduct(
        ownerId: Long,
        dairyId: Long,
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val code = json.optString("productCode").ifBlank { return ApplyResult.SKIPPED }
        val existing = syncDao.getFeedProductByKey(syncUuid, ownerId, code)
        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.FEED_PRODUCT, existing.productId, existing.recordVersion, existing.syncStatus, remote, existing.isDeleted)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "productId" to existing.productId,
                    "productCode" to existing.productCode,
                    "productName" to existing.productName,
                    "sellingPrice" to existing.sellingPrice,
                    "stockQuantity" to existing.stockQuantity,
                    "isDeleted" to existing.isDeleted,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.FEED_PRODUCT, existing.productId, existing.syncUuid, existing.recordVersion, localSnap, false, remote, now)
                syncDao.updateFeedProduct(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateFeedProduct(
                existing.copy(
                    productName = json.optString("productName", existing.productName),
                    normalizedName = json.optString("normalizedName", existing.normalizedName),
                    category = json.optString("category", existing.category),
                    unit = json.optString("unit", existing.unit),
                    purchasePrice = json.optString("purchasePrice", existing.purchasePrice),
                    sellingPrice = json.optString("sellingPrice", existing.sellingPrice),
                    stockQuantity = json.optDouble("stockQuantity", existing.stockQuantity),
                    lowStockThreshold = json.optDouble("lowStockThreshold", existing.lowStockThreshold),
                    isActive = json.optBoolean("isActive", existing.isActive),
                    supplierName = json.optStringOrNull("supplierName"),
                    remarks = json.optStringOrNull("remarks"),
                    isDeleted = json.optBoolean("isDeleted", existing.isDeleted),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }
        syncDao.insertFeedProduct(
            FeedProductEntity(
                productId = 0L,
                ownerId = ownerId,
                dairyId = dairyId,
                productCode = code,
                productName = json.optString("productName", code),
                normalizedName = json.optString("normalizedName", code.lowercase()),
                category = json.optString("category", "CATTLE_FEED"),
                unit = json.optString("unit", "BAG"),
                purchasePrice = json.optString("purchasePrice", "0.00"),
                sellingPrice = json.optString("sellingPrice", "0.00"),
                stockQuantity = json.optDouble("stockQuantity", 0.0),
                lowStockThreshold = json.optDouble("lowStockThreshold", 5.0),
                isActive = json.optBoolean("isActive", true),
                supplierName = json.optStringOrNull("supplierName"),
                remarks = json.optStringOrNull("remarks"),
                isDeleted = json.optBoolean("isDeleted", false),
                createdAt = json.optLong("updatedAt", now),
                updatedAt = json.optLong("updatedAt", now),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyFeedPurchase(
        ownerId: Long,
        dairyId: Long,
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val number = json.optString("purchaseNumber").ifBlank { return ApplyResult.SKIPPED }
        val existing = syncDao.getFeedPurchaseByKey(syncUuid, ownerId, number)
        val localPurchaseId = if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.FEED_PURCHASE, existing.purchaseId, existing.recordVersion, existing.syncStatus, remote, existing.isDeleted)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "purchaseId" to existing.purchaseId,
                    "purchaseNumber" to existing.purchaseNumber,
                    "totalAmount" to existing.totalAmount,
                    "paidAmount" to existing.paidAmount,
                    "pendingAmount" to existing.pendingAmount,
                    "status" to existing.status,
                    "isDeleted" to existing.isDeleted,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.FEED_PURCHASE, existing.purchaseId, existing.syncUuid, existing.recordVersion, localSnap, true, remote, now)
                syncDao.updateFeedPurchase(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateFeedPurchase(
                existing.copy(
                    purchaseDate = json.optString("purchaseDate", existing.purchaseDate),
                    supplierName = json.optString("supplierName", existing.supplierName),
                    supplierMobile = json.optStringOrNull("supplierMobile"),
                    invoiceNumber = json.optStringOrNull("invoiceNumber"),
                    totalAmount = json.optString("totalAmount", existing.totalAmount),
                    paidAmount = json.optString("paidAmount", existing.paidAmount),
                    pendingAmount = json.optString("pendingAmount", existing.pendingAmount),
                    paymentMode = json.optString("paymentMode", existing.paymentMode),
                    status = json.optString("status", existing.status),
                    remarks = json.optStringOrNull("remarks"),
                    isDeleted = json.optBoolean("isDeleted", existing.isDeleted),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            existing.purchaseId
        } else {
            syncDao.insertFeedPurchase(
                FeedPurchaseEntity(
                    purchaseId = 0L,
                    ownerId = ownerId,
                    dairyId = dairyId,
                    purchaseNumber = number,
                    purchaseDate = json.optString("purchaseDate", "2025-01-01"),
                    supplierName = json.optString("supplierName", "Supplier"),
                    supplierMobile = json.optStringOrNull("supplierMobile"),
                    invoiceNumber = json.optStringOrNull("invoiceNumber"),
                    totalAmount = json.optString("totalAmount", "0.00"),
                    paidAmount = json.optString("paidAmount", "0.00"),
                    pendingAmount = json.optString("pendingAmount", "0.00"),
                    paymentMode = json.optString("paymentMode", "CASH"),
                    status = json.optString("status", "COMPLETED"),
                    remarks = json.optStringOrNull("remarks"),
                    isDeleted = json.optBoolean("isDeleted", false),
                    createdAt = json.optLong("updatedAt", now),
                    updatedAt = json.optLong("updatedAt", now),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid
                )
            )
        }
        val itemsArr = json.optJSONArray("items") ?: JSONArray()
        if (itemsArr.length() > 0) {
            val mappedItems = mutableListOf<FeedPurchaseItemEntity>()
            for (i in 0 until itemsArr.length()) {
                val obj = itemsArr.optJSONObject(i) ?: continue
                val pCode = obj.optString("productCode")
                val pUuid = obj.optString("productSyncUuid")
                val localProductId = syncDao.getFeedProductByKey(pUuid, ownerId, pCode)?.productId ?: continue
                mappedItems.add(
                    FeedPurchaseItemEntity(
                        itemId = 0L,
                        purchaseId = localPurchaseId,
                        productId = localProductId,
                        productNameSnapshot = obj.optString("productNameSnapshot", pCode),
                        unitSnapshot = obj.optString("unitSnapshot", "BAG"),
                        quantity = obj.optDouble("quantity", 0.0),
                        unitCost = obj.optString("unitCost", "0.00"),
                        lineTotal = obj.optString("lineTotal", "0.00")
                    )
                )
            }
            if (mappedItems.isNotEmpty()) {
                syncDao.deleteFeedPurchaseItems(localPurchaseId)
                syncDao.insertFeedPurchaseItems(mappedItems)
            }
        }
        return ApplyResult.APPLIED
    }

    private suspend fun applyFeedOrder(
        ownerId: Long,
        dairyId: Long,
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val customerId = resolveCustomerId(json) ?: return ApplyResult.SKIPPED
        val number = json.optString("orderNumber").ifBlank { return ApplyResult.SKIPPED }
        val existing = syncDao.getFeedOrderByKey(syncUuid, ownerId, number)
        val localOrderId = if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.FEED_ORDER, existing.orderId, existing.recordVersion, existing.syncStatus, remote, existing.isDeleted)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "orderId" to existing.orderId,
                    "orderNumber" to existing.orderNumber,
                    "totalAmount" to existing.totalAmount,
                    "paidAtSaleAmount" to existing.paidAtSaleAmount,
                    "paidLaterAmount" to existing.paidLaterAmount,
                    "pendingDueAmount" to existing.pendingDueAmount,
                    "status" to existing.status,
                    "isDeleted" to existing.isDeleted,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.FEED_ORDER, existing.orderId, existing.syncUuid, existing.recordVersion, localSnap, true, remote, now)
                syncDao.updateFeedOrder(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateFeedOrder(
                existing.copy(
                    totalAmount = json.optString("totalAmount", existing.totalAmount),
                    paidAtSaleAmount = json.optString("paidAtSaleAmount", existing.paidAtSaleAmount),
                    paidLaterAmount = json.optString("paidLaterAmount", existing.paidLaterAmount),
                    billDeductedAmount = json.optString("billDeductedAmount", existing.billDeductedAmount),
                    pendingDueAmount = json.optString("pendingDueAmount", existing.pendingDueAmount),
                    settlementMode = json.optString("settlementMode", existing.settlementMode),
                    status = json.optString("status", existing.status),
                    remarks = json.optStringOrNull("remarks"),
                    isDeleted = json.optBoolean("isDeleted", existing.isDeleted),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            existing.orderId
        } else {
            syncDao.insertFeedOrder(
                FeedOrderEntity(
                    orderId = 0L,
                    ownerId = ownerId,
                    dairyId = dairyId,
                    orderNumber = number,
                    customerId = customerId,
                    customerCodeSnapshot = json.optString("customerCodeSnapshot", ""),
                    customerNameSnapshot = json.optString("customerNameSnapshot", ""),
                    customerMobileSnapshot = json.optString("customerMobileSnapshot", ""),
                    saleDate = json.optString("saleDate", "2025-01-01"),
                    totalAmount = json.optString("totalAmount", "0.00"),
                    paidAtSaleAmount = json.optString("paidAtSaleAmount", "0.00"),
                    paidLaterAmount = json.optString("paidLaterAmount", "0.00"),
                    billDeductedAmount = json.optString("billDeductedAmount", "0.00"),
                    pendingDueAmount = json.optString("pendingDueAmount", "0.00"),
                    settlementMode = json.optString("settlementMode", "CASH"),
                    status = json.optString("status", "COMPLETED"),
                    remarks = json.optStringOrNull("remarks"),
                    isDeleted = json.optBoolean("isDeleted", false),
                    createdAt = json.optLong("updatedAt", now),
                    updatedAt = json.optLong("updatedAt", now),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid
                )
            )
        }
        val itemsArr = json.optJSONArray("items") ?: JSONArray()
        if (itemsArr.length() > 0) {
            val mappedItems = mutableListOf<FeedOrderItemEntity>()
            for (i in 0 until itemsArr.length()) {
                val obj = itemsArr.optJSONObject(i) ?: continue
                val pCode = obj.optString("productCode")
                val pUuid = obj.optString("productSyncUuid")
                val localProductId = syncDao.getFeedProductByKey(pUuid, ownerId, pCode)?.productId ?: continue
                mappedItems.add(
                    FeedOrderItemEntity(
                        itemId = 0L,
                        orderId = localOrderId,
                        productId = localProductId,
                        productNameSnapshot = obj.optString("productNameSnapshot", pCode),
                        unitSnapshot = obj.optString("unitSnapshot", "BAG"),
                        quantity = obj.optDouble("quantity", 0.0),
                        unitPrice = obj.optString("unitPrice", "0.00"),
                        lineTotal = obj.optString("lineTotal", "0.00")
                    )
                )
            }
            if (mappedItems.isNotEmpty()) {
                syncDao.deleteFeedOrderItems(localOrderId)
                syncDao.insertFeedOrderItems(mappedItems)
            }
        }
        return ApplyResult.APPLIED
    }

    private suspend fun applyFeedPayment(
        ownerId: Long,
        dairyId: Long,
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val customerId = resolveCustomerId(json) ?: return ApplyResult.SKIPPED
        val number = json.optString("paymentNumber").ifBlank { return ApplyResult.SKIPPED }
        val existing = syncDao.getFeedPaymentByKey(syncUuid, ownerId, number)
        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.FEED_PAYMENT, existing.paymentId, existing.recordVersion, existing.syncStatus, remote)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "paymentId" to existing.paymentId,
                    "paymentNumber" to existing.paymentNumber,
                    "amount" to existing.amount,
                    "status" to existing.status,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.FEED_PAYMENT, existing.paymentId, existing.syncUuid, existing.recordVersion, localSnap, true, remote, now)
                syncDao.updateFeedPayment(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateFeedPayment(
                existing.copy(
                    status = json.optString("status", existing.status),
                    reversedAt = json.optLongOrNull("reversedAt"),
                    remarks = json.optStringOrNull("remarks"),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }
        syncDao.insertFeedPayment(
            FeedCustomerPaymentEntity(
                paymentId = 0L,
                ownerId = ownerId,
                dairyId = dairyId,
                paymentNumber = number,
                customerId = customerId,
                customerCodeSnapshot = json.optString("customerCodeSnapshot", ""),
                customerNameSnapshot = json.optString("customerNameSnapshot", ""),
                paymentDate = json.optString("paymentDate", "2025-01-01"),
                amount = json.optString("amount", "0.00"),
                paymentMode = json.optString("paymentMode", "CASH"),
                referenceNumber = json.optStringOrNull("referenceNumber"),
                allocatedOrdersJson = json.optStringOrNull("allocatedOrdersJson"),
                remarks = json.optStringOrNull("remarks"),
                status = json.optString("status", "POSTED"),
                reversedAt = json.optLongOrNull("reversedAt"),
                createdAt = json.optLong("updatedAt", now),
                updatedAt = json.optLong("updatedAt", now),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyFeedMovement(
        ownerId: Long,
        dairyId: Long,
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        if (syncDao.getFeedMovementBySyncUuid(syncUuid) != null) return ApplyResult.SKIPPED
        val pCode = json.optString("productCode")
        val pUuid = json.optString("productSyncUuid")
        val productId = syncDao.getFeedProductByKey(pUuid, ownerId, pCode)?.productId ?: return ApplyResult.SKIPPED
        syncDao.insertFeedMovement(
            FeedStockMovementEntity(
                movementId = 0L,
                ownerId = ownerId,
                dairyId = dairyId,
                productId = productId,
                productNameSnapshot = json.optString("productNameSnapshot", pCode),
                unitSnapshot = json.optString("unitSnapshot", "BAG"),
                movementType = json.optString("movementType", "ADJUSTMENT"),
                quantityDelta = json.optDouble("quantityDelta", 0.0),
                stockAfter = json.optDouble("stockAfter", 0.0),
                unitCost = json.optStringOrNull("unitCost"),
                referenceType = json.optStringOrNull("referenceType"),
                remarks = json.optStringOrNull("remarks"),
                actorName = json.optString("actorName", "Cloud Sync"),
                movementDate = json.optString("movementDate", "2025-01-01"),
                createdAt = json.optLong("createdAt", now),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyDairyExpense(
        ownerId: Long,
        dairyId: Long,
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val number = json.optString("expenseNumber")
        val existing = syncDao.getDairyExpenseByKey(syncUuid, ownerId, number)
        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.DAIRY_EXPENSE, existing.expenseId, existing.recordVersion, existing.syncStatus, remote, existing.isDeleted != 0)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "expenseId" to existing.expenseId,
                    "expenseNumber" to existing.expenseNumber,
                    "title" to existing.title,
                    "amount" to existing.amount,
                    "paymentStatus" to existing.paymentStatus,
                    "isDeleted" to existing.isDeleted,
                    "deletedAt" to existing.deletedAt,
                    "deletionReason" to existing.deletionReason,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.DAIRY_EXPENSE, existing.expenseId, existing.syncUuid, existing.recordVersion, localSnap, true, remote, now)
                syncDao.updateDairyExpense(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateDairyExpense(
                existing.copy(
                    expenseDate = json.optString("expenseDate", existing.expenseDate),
                    category = json.optString("category", existing.category),
                    title = json.optString("title", existing.title),
                    amount = json.optString("amount", existing.amount),
                    paymentMode = json.optString("paymentMode", existing.paymentMode),
                    paidTo = json.optStringOrNull("paidTo"),
                    remarks = json.optStringOrNull("remarks"),
                    paymentStatus = json.optString("paymentStatus", existing.paymentStatus),
                    isDeleted = json.optInt("isDeleted", existing.isDeleted),
                    deletedAt = json.optLongOrNull("deletedAt"),
                    deletedBy = json.optStringOrNull("deletedBy"),
                    deletionReason = json.optStringOrNull("deletionReason"),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }
        syncDao.insertDairyExpense(
            DairyExpenseEntity(
                expenseId = 0L,
                expenseDate = json.optString("expenseDate", "2025-01-01"),
                category = json.optString("category", "OTHER"),
                title = json.optString("title", "Expense"),
                amount = json.optString("amount", "0.00"),
                paymentMode = json.optString("paymentMode", "CASH"),
                paidTo = json.optStringOrNull("paidTo"),
                remarks = json.optStringOrNull("remarks"),
                isDeleted = json.optInt("isDeleted", 0),
                deletedAt = json.optLongOrNull("deletedAt"),
                deletedBy = json.optStringOrNull("deletedBy"),
                deletionReason = json.optStringOrNull("deletionReason"),
                createdAt = json.optLong("updatedAt", now),
                updatedAt = json.optLong("updatedAt", now),
                ownerId = ownerId,
                dairyId = dairyId,
                expenseNumber = number,
                paymentStatus = json.optString("paymentStatus", "PAID"),
                createdBy = json.optString("createdBy", "Dairy Owner"),
                updatedBy = json.optString("updatedBy", "Dairy Owner"),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
    }

    private suspend fun applyDairyIncome(
        ownerId: Long,
        dairyId: Long,
        json: JSONObject,
        remote: RemoteTenantRecord,
        syncUuid: String,
        now: Long
    ): ApplyResult {
        val number = json.optString("incomeNumber")
        val existing = syncDao.getDairyIncomeByKey(syncUuid, ownerId, number)
        if (existing != null) {
            val decision = shouldAcceptRemote(SyncEntityType.DAIRY_INCOME, existing.incomeId, existing.recordVersion, existing.syncStatus, remote, existing.isDeleted != 0)
            if (decision == ApplyResult.CONFLICT) {
                val localSnap = JSONObject().CompanionSafeOf(
                    "incomeId" to existing.incomeId,
                    "incomeNumber" to existing.incomeNumber,
                    "incomeTitle" to existing.incomeTitle,
                    "amount" to existing.amount,
                    "transactionStatus" to existing.transactionStatus,
                    "isDeleted" to existing.isDeleted,
                    "deletedAt" to existing.deletedAt,
                    "deletionReason" to existing.deletionReason,
                    "recordVersion" to existing.recordVersion
                )
                persistConflictLocked(SyncEntityType.DAIRY_INCOME, existing.incomeId, existing.syncUuid, existing.recordVersion, localSnap, true, remote, now)
                syncDao.updateDairyIncome(existing.copy(syncStatus = SyncRecordStatus.CONFLICT.name))
                return ApplyResult.CONFLICT
            }
            if (decision != ApplyResult.APPLIED) return decision
            syncDao.updateDairyIncome(
                existing.copy(
                    incomeTitle = json.optString("incomeTitle", existing.incomeTitle),
                    incomeCategory = json.optString("incomeCategory", existing.incomeCategory),
                    amount = json.optString("amount", existing.amount),
                    incomeDate = json.optString("incomeDate", existing.incomeDate),
                    paymentMode = json.optString("paymentMode", existing.paymentMode),
                    receivedFrom = json.optStringOrNull("receivedFrom"),
                    description = json.optStringOrNull("description"),
                    referenceNumber = json.optStringOrNull("referenceNumber"),
                    transactionStatus = json.optString("transactionStatus", existing.transactionStatus),
                    isDeleted = json.optInt("isDeleted", existing.isDeleted),
                    deletedAt = json.optLongOrNull("deletedAt"),
                    deletedBy = json.optStringOrNull("deletedBy"),
                    deletionReason = json.optStringOrNull("deletionReason"),
                    recordVersion = remote.recordVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    syncUuid = syncUuid,
                    updatedAt = json.optLong("updatedAt", now)
                )
            )
            return ApplyResult.APPLIED
        }
        syncDao.insertDairyIncome(
            DairyIncomeEntity(
                incomeId = 0L,
                ownerId = ownerId,
                dairyId = dairyId,
                incomeNumber = number.ifBlank { "INC-${syncUuid.takeLast(6)}" },
                incomeTitle = json.optString("incomeTitle", "Income"),
                incomeCategory = json.optString("incomeCategory", "OTHER"),
                amount = json.optString("amount", "0.00"),
                incomeDate = json.optString("incomeDate", "2025-01-01"),
                paymentMode = json.optString("paymentMode", "CASH"),
                receivedFrom = json.optStringOrNull("receivedFrom"),
                description = json.optStringOrNull("description"),
                referenceNumber = json.optStringOrNull("referenceNumber"),
                createdBy = json.optString("createdBy", "Dairy Owner"),
                createdAt = json.optLong("updatedAt", now),
                updatedBy = json.optString("updatedBy", "Dairy Owner"),
                updatedAt = json.optLong("updatedAt", now),
                transactionStatus = json.optString("transactionStatus", "POSTED"),
                isDeleted = json.optInt("isDeleted", 0),
                deletedAt = json.optLongOrNull("deletedAt"),
                deletedBy = json.optStringOrNull("deletedBy"),
                deletionReason = json.optStringOrNull("deletionReason"),
                recordVersion = remote.recordVersion,
                syncStatus = SyncRecordStatus.SYNCED.name,
                syncUuid = syncUuid
            )
        )
        return ApplyResult.APPLIED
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
