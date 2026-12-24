package com.omkar.dairy.data.sync

import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.AdvanceAdjustmentEntity
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.AuditHistoryEntity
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
import com.omkar.dairy.data.entity.RecycleBinEntity
import com.omkar.dairy.data.entity.SalarySlipEntity
import com.omkar.dairy.data.entity.SyncQueueEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

/**
 * Phase 9: Offline-first Sync Queue Enqueuer.
 * All local writes enqueue an idempotent mutation inside the same Room database transaction
 * so offline work never fails and cloud sync retries reliably once connectivity returns.
 */
object SyncQueueEnqueuer {

    fun sha256Hex(payload: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString(separator = "") { b -> "%02x".format(b) }
    }

    fun newSyncUuid(prefix: String): String {
        return "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    }

    private fun newOperationId(entityType: SyncEntityType, localId: String, version: Int): String {
        val suffix = UUID.randomUUID().toString().replace("-", "").take(8)
        return "OP_${entityType.name}_${localId}_v${version}_${suffix}"
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .take(120)
    }

    suspend fun enqueueMutationInTransaction(
        database: OmkarDairyDatabase,
        entityType: SyncEntityType,
        localRecordId: Long,
        syncUuid: String,
        operationType: String, // CREATE, UPDATE, SOFT_DELETE, RESTORE, REVERSE_OR_CORRECT, CONFLICT_RESOLVED
        payloadJson: String,
        recordVersion: Int,
        isFinancialProtected: Boolean,
        now: Long = System.currentTimeMillis()
    ) {
        val cleanIdStr = localRecordId.toString()
        val sanitizedJson = runCatching {
            AuditRecorder.sanitizeJsonObject(JSONObject(payloadJson)).toString()
        }.getOrElse {
            com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(payloadJson, maxLen = 64000)
        }.take(64000)

        val queueDao = database.syncQueueDao()
        val opId = newOperationId(entityType, cleanIdStr, recordVersion)

        // For audit_history & recycle_bin keep individual rows; for domain records coalesce unsynced PENDING/FAILED rows cleanly
        val existingActive = if (entityType != SyncEntityType.AUDIT_HISTORY && entityType != SyncEntityType.RECYCLE_BIN) {
            queueDao.findActiveForRecord(entityType.name, cleanIdStr)
        } else {
            null
        }

        if (existingActive != null && existingActive.status != SyncRecordStatus.CONFLICT.name) {
            val effectiveOp = if (existingActive.operationType == "CREATE" && operationType == "UPDATE") {
                "CREATE"
            } else {
                operationType
            }
            queueDao.update(
                existingActive.copy(
                    operationId = opId,
                    syncUuid = syncUuid,
                    operationType = effectiveOp,
                    payloadJson = sanitizedJson,
                    recordVersion = recordVersion,
                    clientUpdatedAt = now,
                    isFinancialProtected = existingActive.isFinancialProtected || isFinancialProtected,
                    status = SyncRecordStatus.PENDING.name,
                    lastError = null,
                    updatedAt = now
                )
            )
        } else {
            queueDao.insert(
                SyncQueueEntity(
                    operationId = opId,
                    entityType = entityType.name,
                    localRecordId = cleanIdStr,
                    syncUuid = syncUuid,
                    operationType = operationType,
                    payloadJson = sanitizedJson,
                    recordVersion = recordVersion,
                    clientUpdatedAt = now,
                    isFinancialProtected = isFinancialProtected,
                    status = SyncRecordStatus.PENDING.name,
                    retryCount = 0,
                    lastError = null,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
    }

    suspend fun enqueueCustomer(
        database: OmkarDairyDatabase,
        entity: CustomerEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val json = JSONObject().apply {
            put("customerId", entity.customerId)
            put("customerCode", entity.customerCode)
            put("customerName", entity.customerName)
            put("mobileNumber", entity.mobileNumber)
            put("normalizedMobileNumber", entity.normalizedMobileNumber)
            put("village", entity.village)
            put("fullAddress", entity.fullAddress)
            put("milkType", entity.milkType)
            put("accountStartDate", entity.accountStartDate)
            put("status", entity.status)
            put("remarks", entity.remarks)
            put("isDeleted", entity.isDeleted)
            put("deletedAt", entity.deletedAt)
            put("deletedBy", entity.deletedBy)
            put("deletionReason", entity.deletionReason)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", entity.syncUuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.CUSTOMER,
            localRecordId = entity.customerId,
            syncUuid = entity.syncUuid.ifBlank { "CUST_${entity.customerId}" },
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = false,
            now = now
        )
    }

    suspend fun enqueueMilkCollection(
        database: OmkarDairyDatabase,
        entity: MilkCollectionEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val customer = runCatching { database.customerDao().getCustomerById(entity.customerId) }.getOrNull()
        val json = JSONObject().apply {
            put("collectionId", entity.collectionId)
            put("customerId", entity.customerId)
            put("customerSyncUuid", customer?.syncUuid ?: "")
            put("customerCodeSnapshot", entity.customerCodeSnapshot.ifBlank { customer?.customerCode.orEmpty() })
            put("customerNameSnapshot", entity.customerNameSnapshot.ifBlank { customer?.customerName.orEmpty() })
            put("mobileNumberSnapshot", entity.mobileNumberSnapshot.ifBlank { customer?.mobileNumber.orEmpty() })
            put("collectionDate", entity.collectionDate)
            put("session", entity.session)
            put("milkType", entity.milkType)
            put("liters", entity.liters)
            put("fat", entity.fat)
            put("snf", entity.snf)
            put("ratePerLiter", entity.ratePerLiter)
            put("totalAmount", entity.totalAmount)
            put("rateStatus", entity.rateStatus)
            put("rateSourceId", entity.rateSourceId)
            put("calculationVersion", entity.calculationVersion)
            put("pendingReason", entity.pendingReason)
            put("isDeleted", entity.isDeleted)
            put("isReversed", entity.isReversed)
            put("reversedReason", entity.reversedReason)
            put("reversedAt", entity.reversedAt)
            put("correctedFromId", entity.correctedFromId)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", entity.syncUuid)
            put("modifiedAt", entity.modifiedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.MILK_COLLECTION,
            localRecordId = entity.collectionId,
            syncUuid = entity.syncUuid.ifBlank { "COL_${entity.collectionId}" },
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = entity.rateStatus == "CALCULATED" || entity.isReversed,
            now = now
        )
    }

    suspend fun enqueueRateChart(
        database: OmkarDairyDatabase,
        entity: RateChartEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val json = JSONObject().apply {
            put("rateChartId", entity.rateChartId)
            put("chartName", entity.chartName)
            put("milkType", entity.milkType)
            put("effectiveFrom", entity.effectiveFrom)
            put("effectiveTo", entity.effectiveTo)
            put("chartVersion", entity.chartVersion)
            put("status", entity.status)
            put("isLockedUsed", entity.isLockedUsed)
            put("parentChartId", entity.parentChartId)
            put("remarks", entity.remarks)
            put("isDeleted", entity.isDeleted)
            put("deletedAt", entity.deletedAt)
            put("deletedBy", entity.deletedBy)
            put("deletionReason", entity.deletionReason)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", entity.syncUuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.RATE_CHART,
            localRecordId = entity.rateChartId,
            syncUuid = entity.syncUuid.ifBlank { "RCHART_${entity.rateChartId}" },
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = entity.isLockedUsed,
            now = now
        )
    }

    suspend fun enqueueRateEntry(
        database: OmkarDairyDatabase,
        entity: RateEntryEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val chart = runCatching { database.rateChartDao().getChartById(entity.rateChartId) }.getOrNull()
        val json = JSONObject().apply {
            put("rateEntryId", entity.rateEntryId)
            put("rateChartId", entity.rateChartId)
            put("rateChartSyncUuid", chart?.syncUuid ?: "")
            put("milkType", entity.milkType)
            put("entryMode", entity.entryMode)
            put("fatValue", entity.fatValue)
            put("snfValue", entity.snfValue)
            put("fatMin", entity.fatMin)
            put("fatMax", entity.fatMax)
            put("snfMin", entity.snfMin)
            put("snfMax", entity.snfMax)
            put("ratePerLiter", entity.ratePerLiter)
            put("effectiveFrom", entity.effectiveFrom)
            put("remarks", entity.remarks)
            put("status", entity.status)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", entity.syncUuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.RATE_ENTRY,
            localRecordId = entity.rateEntryId,
            syncUuid = entity.syncUuid.ifBlank { "RENTRY_${entity.rateEntryId}" },
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = false,
            now = now
        )
    }

    suspend fun enqueueLedgerTransaction(
        database: OmkarDairyDatabase,
        entity: CustomerLedgerTransactionEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val customer = runCatching { database.customerDao().getCustomerById(entity.customerId) }.getOrNull()
        val sourceSyncUuid = when (entity.sourceType) {
            "MILK_COLLECTION" -> entity.sourceId?.let { runCatching { database.milkCollectionDao().getById(it)?.syncUuid }.getOrNull() }
            "ADVANCE" -> entity.sourceId?.let { runCatching { database.customerAdvanceDao().getById(it)?.syncUuid }.getOrNull() }
            else -> null
        }
        val json = JSONObject().apply {
            put("transactionId", entity.transactionId)
            put("customerId", entity.customerId)
            put("customerSyncUuid", customer?.syncUuid ?: "")
            put("customerCodeSnapshot", customer?.customerCode ?: "")
            put("transactionDate", entity.transactionDate)
            put("transactionType", entity.transactionType)
            put("creditAmount", entity.creditAmount)
            put("debitAmount", entity.debitAmount)
            put("description", entity.description)
            put("sourceType", entity.sourceType)
            put("sourceId", entity.sourceId)
            put("sourceSyncUuid", sourceSyncUuid ?: "")
            put("referenceNumber", entity.referenceNumber)
            put("paymentMode", entity.paymentMode)
            put("paymentType", entity.paymentType)
            put("status", entity.status)
            put("reversedTransactionId", entity.reversedTransactionId)
            put("remarks", entity.remarks)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", entity.syncUuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.LEDGER_TRANSACTION,
            localRecordId = entity.transactionId,
            syncUuid = entity.syncUuid.ifBlank { "TX_${entity.transactionId}" },
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = true,
            now = now
        )
    }

    suspend fun enqueueAdvance(
        database: OmkarDairyDatabase,
        entity: CustomerAdvanceEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val customer = runCatching { database.customerDao().getCustomerById(entity.customerId) }.getOrNull()
        val json = JSONObject().apply {
            put("advanceId", entity.advanceId)
            put("customerId", entity.customerId)
            put("customerSyncUuid", customer?.syncUuid ?: "")
            put("customerCodeSnapshot", customer?.customerCode ?: "")
            put("advanceDate", entity.advanceDate)
            put("originalAmount", entity.originalAmount)
            put("remainingAmount", entity.remainingAmount)
            put("purpose", entity.purpose)
            put("paymentMode", entity.paymentMode)
            put("referenceNumber", entity.referenceNumber)
            put("status", entity.status)
            put("remarks", entity.remarks)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", entity.syncUuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.ADVANCE,
            localRecordId = entity.advanceId,
            syncUuid = entity.syncUuid.ifBlank { "ADV_${entity.advanceId}" },
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = true,
            now = now
        )
    }

    suspend fun enqueueAdvanceAdjustment(
        database: OmkarDairyDatabase,
        entity: AdvanceAdjustmentEntity,
        operationType: String = "CREATE",
        now: Long = System.currentTimeMillis()
    ) {
        val customer = runCatching { database.customerDao().getCustomerById(entity.customerId) }.getOrNull()
        val advance = runCatching { database.customerAdvanceDao().getById(entity.advanceId) }.getOrNull()
        val json = JSONObject().apply {
            put("adjustmentId", entity.adjustmentId)
            put("advanceId", entity.advanceId)
            put("advanceSyncUuid", advance?.syncUuid ?: "")
            put("customerId", entity.customerId)
            put("customerSyncUuid", customer?.syncUuid ?: "")
            put("customerCodeSnapshot", customer?.customerCode ?: "")
            put("adjustmentDate", entity.adjustmentDate)
            put("adjustmentAmount", entity.adjustmentAmount)
            put("adjustmentKind", entity.adjustmentKind)
            put("targetTransactionId", entity.targetTransactionId)
            put("remarks", entity.remarks)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", entity.syncUuid)
            put("updatedAt", entity.createdAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.ADVANCE_ADJUSTMENT,
            localRecordId = entity.adjustmentId,
            syncUuid = entity.syncUuid.ifBlank { "ADJ_${entity.adjustmentId}" },
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = true,
            now = now
        )
    }

    suspend fun enqueueReceipt(
        database: OmkarDairyDatabase,
        entity: ReceiptEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val customer = entity.customerId?.let { runCatching { database.customerDao().getCustomerById(it) }.getOrNull() }
        val json = JSONObject().apply {
            put("receiptId", entity.receiptId)
            put("receiptNumber", entity.receiptNumber)
            put("receiptType", entity.receiptType)
            put("customerId", entity.customerId)
            put("customerSyncUuid", customer?.syncUuid ?: "")
            put("customerCodeSnapshot", customer?.customerCode ?: "")
            put("sourceTransactionId", entity.sourceTransactionId)
            put("periodStartDate", entity.periodStartDate)
            put("periodEndDate", entity.periodEndDate)
            put("amountText", entity.amountText)
            put("rateStatusSnapshot", entity.rateStatusSnapshot)
            put("generatedAt", entity.generatedAt)
            put("fileName", entity.fileName)
            put("status", entity.status)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", entity.syncUuid)
            put("updatedAt", entity.generatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.RECEIPT,
            localRecordId = entity.receiptId,
            syncUuid = entity.syncUuid.ifBlank { "RCPT_${entity.receiptId}" },
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = true,
            now = now
        )
    }

    suspend fun enqueueDairyProfile(
        database: OmkarDairyDatabase,
        entity: DairyProfileEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val json = JSONObject().apply {
            put("dairyId", entity.dairyId)
            put("dairyName", entity.dairyName)
            put("dairyCode", entity.dairyCode)
            put("ownerName", entity.ownerName)
            put("mobileNumber", entity.mobileNumber)
            put("address", entity.address)
            put("village", entity.village)
            put("taluka", entity.taluka)
            put("district", entity.district)
            put("state", entity.state)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", entity.syncUuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.DAIRY_PROFILE,
            localRecordId = entity.dairyId,
            syncUuid = entity.syncUuid.ifBlank { "DAIRY_${entity.dairyId}" },
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = false,
            now = now
        )
    }

    suspend fun enqueueAppSettings(
        database: OmkarDairyDatabase,
        entity: AppSettingsEntity,
        operationType: String = "UPDATE",
        now: Long = System.currentTimeMillis()
    ) {
        val json = JSONObject().apply {
            put("settingId", entity.settingId)
            put("selectedLanguage", entity.selectedLanguage)
            put("themeMode", entity.themeMode)
            put("autoLockEnabled", entity.autoLockEnabled)
            put("autoLockTimeoutMinutes", entity.autoLockTimeoutMinutes)
            put("allowFutureCollectionDate", entity.allowFutureCollectionDate)
            put("minFatLimit", entity.minFatLimit)
            put("maxFatLimit", entity.maxFatLimit)
            put("minSnfLimit", entity.minSnfLimit)
            put("maxSnfLimit", entity.maxSnfLimit)
            put("variationAlertsEnabled", entity.variationAlertsEnabled)
            put("variationLookbackCount", entity.variationLookbackCount)
            put("variationMinSamples", entity.variationMinSamples)
            put("qtyVariationPercent", entity.qtyVariationPercent)
            put("fatVariationTolerance", entity.fatVariationTolerance)
            put("snfVariationTolerance", entity.snfVariationTolerance)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", entity.syncUuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.APP_SETTINGS,
            localRecordId = entity.settingId,
            syncUuid = entity.syncUuid.ifBlank { "SETTINGS_${entity.settingId}" },
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = false,
            now = now
        )
    }

    suspend fun enqueueAuditHistory(
        database: OmkarDairyDatabase,
        entity: AuditHistoryEntity,
        now: Long = System.currentTimeMillis()
    ) {
        val json = JSONObject().apply {
            put("auditId", entity.auditId)
            put("auditUuid", entity.auditUuid)
            put("moduleName", entity.moduleName)
            put("recordId", entity.recordId)
            put("recordTitle", entity.recordTitle)
            put("actionType", entity.actionType)
            put("actionDate", entity.actionDate)
            put("actionTime", entity.actionTime)
            put("performedBy", entity.performedBy)
            put("previousValue", entity.previousValue)
            put("newValue", entity.newValue)
            put("diffSummary", entity.diffSummary)
            put("reasonOrRemark", entity.reasonOrRemark)
            put("createdAt", entity.createdAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.AUDIT_HISTORY,
            localRecordId = entity.auditId,
            syncUuid = entity.auditUuid,
            operationType = "CREATE",
            payloadJson = json,
            recordVersion = 1,
            isFinancialProtected = true,
            now = now
        )
    }

    suspend fun enqueueRecycleBin(
        database: OmkarDairyDatabase,
        entity: RecycleBinEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val json = JSONObject().apply {
            put("recycleId", entity.recycleId)
            put("recycleUuid", entity.recycleUuid)
            put("category", entity.category)
            put("entityTable", entity.entityTable)
            put("originalRecordId", entity.originalRecordId)
            put("recordCodeOrKey", entity.recordCodeOrKey)
            put("displayTitle", entity.displayTitle)
            put("displaySubtitle", entity.displaySubtitle)
            put("deletedAt", entity.deletedAt)
            put("deletedBy", entity.deletedBy)
            put("deletionReason", entity.deletionReason)
            put("status", entity.status)
            put("restoredAt", entity.restoredAt)
            put("permanentlyDeletedAt", entity.permanentlyDeletedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.RECYCLE_BIN,
            localRecordId = entity.recycleId,
            syncUuid = entity.recycleUuid,
            operationType = operationType,
            payloadJson = json,
            recordVersion = 1,
            isFinancialProtected = false,
            now = now
        )
    }

    suspend fun enqueueSalarySlip(
        database: OmkarDairyDatabase,
        entity: SalarySlipEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val customer = runCatching { database.customerDao().getCustomerById(entity.customerId) }.getOrNull()
        val json = JSONObject().apply {
            put("salarySlipId", entity.salarySlipId)
            put("ownerId", entity.ownerId)
            put("dairyId", entity.dairyId)
            put("customerId", entity.customerId)
            put("customerSyncUuid", customer?.syncUuid ?: "")
            put("customerCodeSnapshot", customer?.customerCode ?: "")
            put("slipNumber", entity.slipNumber)
            put("periodStartDate", entity.periodStartDate)
            put("periodEndDate", entity.periodEndDate)
            put("milkType", entity.milkType)
            put("totalEntries", entity.totalEntries)
            put("totalLiters", entity.totalLiters)
            put("avgFat", entity.avgFat)
            put("avgSnf", entity.avgSnf)
            put("ratePerLiterText", entity.ratePerLiterText)
            put("milkAmountText", entity.milkAmountText)
            put("openingBalanceText", entity.openingBalanceText)
            put("deductionsText", entity.deductionsText)
            put("advancesAdjustedText", entity.advancesAdjustedText)
            put("netPayableText", entity.netPayableText)
            put("closingDueText", entity.closingDueText)
            put("remarks", entity.remarks)
            put("isManuallyEdited", entity.isManuallyEdited)
            put("modifiedBy", entity.modifiedBy)
            put("modifiedAt", entity.modifiedAt)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", entity.syncUuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.SALARY_SLIP,
            localRecordId = entity.salarySlipId,
            syncUuid = entity.syncUuid.ifBlank { "SLIP_${entity.salarySlipId}" },
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = true,
            now = now
        )
    }

    suspend fun enqueueFeedProduct(
        database: OmkarDairyDatabase,
        entity: FeedProductEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val uuid = entity.syncUuid.ifBlank { "FPROD_${entity.productCode.ifBlank { entity.productId.toString() }}" }
        val json = JSONObject().apply {
            put("productId", entity.productId)
            put("productCode", entity.productCode)
            put("productName", entity.productName)
            put("normalizedName", entity.normalizedName)
            put("category", entity.category)
            put("unit", entity.unit)
            put("purchasePrice", entity.purchasePrice)
            put("sellingPrice", entity.sellingPrice)
            put("stockQuantity", entity.stockQuantity)
            put("lowStockThreshold", entity.lowStockThreshold)
            put("isActive", entity.isActive)
            put("supplierName", entity.supplierName)
            put("remarks", entity.remarks)
            put("isDeleted", entity.isDeleted)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", uuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.FEED_PRODUCT,
            localRecordId = entity.productId,
            syncUuid = uuid,
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = false,
            now = now
        )
    }

    suspend fun enqueueFeedStockMovement(
        database: OmkarDairyDatabase,
        entity: FeedStockMovementEntity,
        productCode: String,
        productSyncUuid: String,
        operationType: String = "CREATE",
        now: Long = System.currentTimeMillis()
    ) {
        val uuid = entity.syncUuid.ifBlank { "FMOV_${entity.movementId}" }
        val json = JSONObject().apply {
            put("movementId", entity.movementId)
            put("productId", entity.productId)
            put("productCode", productCode)
            put("productSyncUuid", productSyncUuid)
            put("productNameSnapshot", entity.productNameSnapshot)
            put("unitSnapshot", entity.unitSnapshot)
            put("movementType", entity.movementType)
            put("quantityDelta", entity.quantityDelta)
            put("stockAfter", entity.stockAfter)
            put("unitCost", entity.unitCost)
            put("referenceType", entity.referenceType)
            put("referenceId", entity.referenceId)
            put("remarks", entity.remarks)
            put("actorName", entity.actorName)
            put("movementDate", entity.movementDate)
            put("createdAt", entity.createdAt)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", uuid)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.FEED_STOCK_MOVEMENT,
            localRecordId = entity.movementId,
            syncUuid = uuid,
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = true,
            now = now
        )
    }

    suspend fun enqueueFeedPurchase(
        database: OmkarDairyDatabase,
        entity: FeedPurchaseEntity,
        items: List<FeedPurchaseItemEntity>,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val uuid = entity.syncUuid.ifBlank { "FPUR_${entity.purchaseNumber.ifBlank { entity.purchaseId.toString() }}" }
        val itemsArr = JSONArray()
        for (item in items) {
            val prod = runCatching { database.tenantSyncDao().getFeedProductById(item.productId) }.getOrNull()
            itemsArr.put(
                JSONObject().apply {
                    put("productCode", prod?.productCode ?: "")
                    put("productSyncUuid", prod?.syncUuid ?: "")
                    put("productNameSnapshot", item.productNameSnapshot)
                    put("unitSnapshot", item.unitSnapshot)
                    put("quantity", item.quantity)
                    put("unitCost", item.unitCost)
                    put("lineTotal", item.lineTotal)
                }
            )
        }
        val json = JSONObject().apply {
            put("purchaseId", entity.purchaseId)
            put("purchaseNumber", entity.purchaseNumber)
            put("purchaseDate", entity.purchaseDate)
            put("supplierName", entity.supplierName)
            put("supplierMobile", entity.supplierMobile)
            put("invoiceNumber", entity.invoiceNumber)
            put("totalAmount", entity.totalAmount)
            put("paidAmount", entity.paidAmount)
            put("pendingAmount", entity.pendingAmount)
            put("paymentMode", entity.paymentMode)
            put("status", entity.status)
            put("remarks", entity.remarks)
            put("isDeleted", entity.isDeleted)
            put("items", itemsArr)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", uuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.FEED_PURCHASE,
            localRecordId = entity.purchaseId,
            syncUuid = uuid,
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = true,
            now = now
        )
    }

    suspend fun enqueueFeedOrder(
        database: OmkarDairyDatabase,
        entity: FeedOrderEntity,
        items: List<FeedOrderItemEntity>,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val customer = runCatching { database.customerDao().getCustomerById(entity.customerId) }.getOrNull()
        val uuid = entity.syncUuid.ifBlank { "FORD_${entity.orderNumber.ifBlank { entity.orderId.toString() }}" }
        val itemsArr = JSONArray()
        for (item in items) {
            val prod = runCatching { database.tenantSyncDao().getFeedProductById(item.productId) }.getOrNull()
            itemsArr.put(
                JSONObject().apply {
                    put("productCode", prod?.productCode ?: "")
                    put("productSyncUuid", prod?.syncUuid ?: "")
                    put("productNameSnapshot", item.productNameSnapshot)
                    put("unitSnapshot", item.unitSnapshot)
                    put("quantity", item.quantity)
                    put("unitPrice", item.unitPrice)
                    put("lineTotal", item.lineTotal)
                }
            )
        }
        val json = JSONObject().apply {
            put("orderId", entity.orderId)
            put("orderNumber", entity.orderNumber)
            put("customerId", entity.customerId)
            put("customerSyncUuid", customer?.syncUuid ?: "")
            put("customerCodeSnapshot", entity.customerCodeSnapshot.ifBlank { customer?.customerCode.orEmpty() })
            put("customerNameSnapshot", entity.customerNameSnapshot.ifBlank { customer?.customerName.orEmpty() })
            put("customerMobileSnapshot", entity.customerMobileSnapshot.ifBlank { customer?.mobileNumber.orEmpty() })
            put("saleDate", entity.saleDate)
            put("totalAmount", entity.totalAmount)
            put("paidAtSaleAmount", entity.paidAtSaleAmount)
            put("paidLaterAmount", entity.paidLaterAmount)
            put("billDeductedAmount", entity.billDeductedAmount)
            put("pendingDueAmount", entity.pendingDueAmount)
            put("settlementMode", entity.settlementMode)
            put("status", entity.status)
            put("remarks", entity.remarks)
            put("isDeleted", entity.isDeleted)
            put("items", itemsArr)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", uuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.FEED_ORDER,
            localRecordId = entity.orderId,
            syncUuid = uuid,
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = true,
            now = now
        )
    }

    suspend fun enqueueFeedPayment(
        database: OmkarDairyDatabase,
        entity: FeedCustomerPaymentEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val customer = runCatching { database.customerDao().getCustomerById(entity.customerId) }.getOrNull()
        val uuid = entity.syncUuid.ifBlank { "FPAY_${entity.paymentNumber.ifBlank { entity.paymentId.toString() }}" }
        val json = JSONObject().apply {
            put("paymentId", entity.paymentId)
            put("paymentNumber", entity.paymentNumber)
            put("customerId", entity.customerId)
            put("customerSyncUuid", customer?.syncUuid ?: "")
            put("customerCodeSnapshot", entity.customerCodeSnapshot.ifBlank { customer?.customerCode.orEmpty() })
            put("customerNameSnapshot", entity.customerNameSnapshot.ifBlank { customer?.customerName.orEmpty() })
            put("paymentDate", entity.paymentDate)
            put("amount", entity.amount)
            put("paymentMode", entity.paymentMode)
            put("referenceNumber", entity.referenceNumber)
            put("allocatedOrdersJson", entity.allocatedOrdersJson)
            put("remarks", entity.remarks)
            put("status", entity.status)
            put("reversedAt", entity.reversedAt)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", uuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.FEED_PAYMENT,
            localRecordId = entity.paymentId,
            syncUuid = uuid,
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = true,
            now = now
        )
    }

    suspend fun enqueueDairyExpense(
        database: OmkarDairyDatabase,
        entity: DairyExpenseEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val uuid = entity.syncUuid.ifBlank { "EXP_${entity.expenseNumber.ifBlank { entity.expenseId.toString() }}" }
        val json = JSONObject().apply {
            put("expenseId", entity.expenseId)
            put("expenseNumber", entity.expenseNumber)
            put("expenseDate", entity.expenseDate)
            put("category", entity.category)
            put("title", entity.title)
            put("amount", entity.amount)
            put("paymentMode", entity.paymentMode)
            put("paidTo", entity.paidTo)
            put("remarks", entity.remarks)
            put("paymentStatus", entity.paymentStatus)
            put("isDeleted", entity.isDeleted)
            put("deletedAt", entity.deletedAt)
            put("deletedBy", entity.deletedBy)
            put("deletionReason", entity.deletionReason)
            put("createdBy", entity.createdBy)
            put("updatedBy", entity.updatedBy)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", uuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.DAIRY_EXPENSE,
            localRecordId = entity.expenseId,
            syncUuid = uuid,
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = true,
            now = now
        )
    }

    suspend fun enqueueDairyIncome(
        database: OmkarDairyDatabase,
        entity: DairyIncomeEntity,
        operationType: String,
        now: Long = System.currentTimeMillis()
    ) {
        val uuid = entity.syncUuid.ifBlank { "INC_${entity.incomeNumber.ifBlank { entity.incomeId.toString() }}" }
        val json = JSONObject().apply {
            put("incomeId", entity.incomeId)
            put("incomeNumber", entity.incomeNumber)
            put("incomeTitle", entity.incomeTitle)
            put("incomeCategory", entity.incomeCategory)
            put("amount", entity.amount)
            put("incomeDate", entity.incomeDate)
            put("paymentMode", entity.paymentMode)
            put("receivedFrom", entity.receivedFrom)
            put("description", entity.description)
            put("referenceNumber", entity.referenceNumber)
            put("transactionStatus", entity.transactionStatus)
            put("isDeleted", entity.isDeleted)
            put("deletedAt", entity.deletedAt)
            put("deletedBy", entity.deletedBy)
            put("deletionReason", entity.deletionReason)
            put("createdBy", entity.createdBy)
            put("updatedBy", entity.updatedBy)
            put("recordVersion", entity.recordVersion)
            put("syncUuid", uuid)
            put("updatedAt", entity.updatedAt)
        }.toString()

        enqueueMutationInTransaction(
            database = database,
            entityType = SyncEntityType.DAIRY_INCOME,
            localRecordId = entity.incomeId,
            syncUuid = uuid,
            operationType = operationType,
            payloadJson = json,
            recordVersion = entity.recordVersion,
            isFinancialProtected = true,
            now = now
        )
    }
}
