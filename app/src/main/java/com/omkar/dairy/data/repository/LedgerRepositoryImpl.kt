package com.omkar.dairy.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.AdvanceAdjustmentEntity
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.CustomerAdvanceEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.LedgerAuditEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.AdvanceAdjustment
import com.omkar.dairy.domain.model.AdvanceAdjustmentKind
import com.omkar.dairy.domain.model.AdvanceStatus
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerLedgerSummaryRow
import com.omkar.dairy.domain.model.CustomerStatementData
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.LedgerAuditLog
import com.omkar.dairy.domain.model.LedgerError
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.LedgerSourceType
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.LedgerTransactionWithBalance
import com.omkar.dairy.domain.model.ManualAdjustmentType
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MonthlyDairyFinancialSummary
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.domain.repository.AdvanceRepository
import com.omkar.dairy.domain.repository.CustomerLedgerRepository
import com.omkar.dairy.domain.repository.PaymentRepository
import com.omkar.dairy.domain.usecase.LedgerValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode

internal fun CustomerEntity.toLedgerCustomerDomain() = Customer(
    customerId = customerId,
    customerCode = customerCode,
    customerName = customerName,
    mobileNumber = mobileNumber,
    normalizedMobileNumber = normalizedMobileNumber,
    village = village,
    fullAddress = fullAddress,
    milkType = MilkType.fromCode(milkType),
    accountStartDate = accountStartDate,
    status = CustomerStatus.fromCode(status),
    remarks = remarks,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun MilkCollectionEntity.toLedgerCollectionDomain() = MilkCollection(
    collectionId = collectionId,
    customerId = customerId,
    customerCodeSnapshot = customerCodeSnapshot,
    customerNameSnapshot = customerNameSnapshot,
    mobileNumberSnapshot = mobileNumberSnapshot,
    collectionDate = collectionDate,
    session = CollectionSession.fromCode(session),
    milkType = MilkType.fromCode(milkType),
    liters = liters,
    fat = fat,
    snf = snf,
    ratePerLiter = CollectionMoneyCalculator.parseBigDecimalOrNull(ratePerLiter),
    totalAmount = CollectionMoneyCalculator.parseBigDecimalOrNull(totalAmount),
    rateStatus = RateStatus.fromCode(rateStatus),
    rateSourceId = rateSourceId,
    calculationVersion = calculationVersion,
    pendingReason = RatePendingReason.fromCode(pendingReason),
    createdAt = createdAt,
    modifiedAt = modifiedAt
)

internal fun CustomerLedgerTransactionEntity.toDomain() = LedgerTransaction(
    transactionId = transactionId,
    customerId = customerId,
    transactionDate = transactionDate,
    transactionType = LedgerTransactionType.fromCode(transactionType),
    creditAmount = LedgerValidation.parseExactScale2(creditAmount),
    debitAmount = LedgerValidation.parseExactScale2(debitAmount),
    description = description,
    sourceType = LedgerSourceType.fromCode(sourceType),
    sourceId = sourceId,
    referenceNumber = referenceNumber,
    paymentMode = paymentMode?.let { PaymentMode.fromCode(it) },
    paymentType = paymentType?.let { PaymentType.fromCode(it) },
    status = LedgerTransactionStatus.fromCode(status),
    reversedTransactionId = reversedTransactionId,
    remarks = remarks,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun CustomerAdvanceEntity.toDomain(
    customerName: String = "",
    customerCode: String = ""
) = CustomerAdvance(
    advanceId = advanceId,
    customerId = customerId,
    customerName = customerName,
    customerCode = customerCode,
    advanceDate = advanceDate,
    originalAmount = LedgerValidation.parseExactScale2(originalAmount),
    remainingAmount = LedgerValidation.parseExactScale2(remainingAmount),
    purpose = purpose,
    paymentMode = PaymentMode.fromCode(paymentMode),
    referenceNumber = referenceNumber,
    status = AdvanceStatus.fromCode(status),
    remarks = remarks,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun AdvanceAdjustmentEntity.toDomain(reversedTxIds: Set<Long> = emptySet()) = AdvanceAdjustment(
    adjustmentId = adjustmentId,
    advanceId = advanceId,
    customerId = customerId,
    adjustmentDate = adjustmentDate,
    adjustmentAmount = LedgerValidation.parseExactScale2(adjustmentAmount),
    adjustmentKind = AdvanceAdjustmentKind.fromCode(adjustmentKind),
    targetTransactionId = targetTransactionId,
    remarks = remarks,
    createdAt = createdAt,
    isReversed = adjustmentKind == AdvanceAdjustmentKind.REVERSED.name ||
        (targetTransactionId != null && targetTransactionId in reversedTxIds)
)

internal fun LedgerAuditEntity.toDomain() = LedgerAuditLog(
    auditId = auditId,
    customerId = customerId,
    transactionId = transactionId,
    advanceId = advanceId,
    action = action,
    actorName = actorName,
    oldValue = oldValue,
    newValue = newValue,
    remarks = remarks,
    createdAt = createdAt
)

class CustomerLedgerRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val context: Context? = null,
    private val sessionPreferences: SessionPreferences? = null
) : CustomerLedgerRepository {

    private suspend fun isAuthorizedWrite(featureName: String): Boolean {
        val sp = sessionPreferences ?: return true
        return SecurityCoordinator.validateCurrentOwnerSession(
            database = database,
            sessionPreferences = sp,
            featureName = featureName,
            recordAuditOnFailure = true
        ) is SecurityCoordinator.LocalSessionValidationResult.Valid
    }

    private val customerDao = database.customerDao()
    private val ledgerDao = database.customerLedgerDao()
    private val advanceDao = database.customerAdvanceDao()
    private val adjustmentDao = database.advanceAdjustmentDao()
    private val auditDao = database.ledgerAuditDao()
    private val collectionDao = database.milkCollectionDao()
    private val dairyProfileDao = database.dairyProfileDao()
    private val ownerDao = database.ownerDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeCustomerLedgerSummaries(
        startDate: String?,
        endDate: String?
    ): Flow<List<CustomerLedgerSummaryRow>> {
        return combine(
            customerDao.observeAllCustomersIncludingDeleted(),
            ledgerDao.observeAllTransactions(),
            advanceDao.observeAllAdvances(),
            collectionDao.observeAllCollections()
        ) { customers, txEntities, advEntities, collEntities ->
            val txByCust = txEntities.groupBy { it.customerId }
            val advByCust = advEntities.groupBy { it.customerId }
            val collByCust = collEntities.groupBy { it.customerId }

            customers.map { custEntity ->
                val customer = custEntity.toLedgerCustomerDomain()
                val allTx = txByCust[customer.customerId].orEmpty().map { it.toDomain() }
                val filteredTx = filterTransactionsByDate(allTx, startDate, endDate)
                val allAdv = advByCust[customer.customerId].orEmpty().map { it.toDomain(customer.customerName, customer.customerCode) }
                val allColl = collByCust[customer.customerId].orEmpty().map { it.toLedgerCollectionDomain() }
                val filteredColl = filterCollectionsByDate(allColl, startDate, endDate)

                if (startDate == null && endDate == null) {
                    val summary = LedgerValidation.computeFinancialSummary(customer, allTx, allAdv, allColl)
                    LedgerValidation.toSummaryRow(summary, allTx)
                } else {
                    // For date-filtered list: milk bill & payments reflect the chosen range while
                    // current outstanding & advance remain accurate from customer's cumulative account,
                    // OR period summary if date filter is active. Keep cumulative outstanding & advance
                    // accurate while showing period Milk Bill & Payments cleanly!
                    val fullSummary = LedgerValidation.computeFinancialSummary(customer, allTx, allAdv, allColl)
                    val periodSummary = LedgerValidation.computeFinancialSummary(customer, filteredTx, allAdv, filteredColl)
                    CustomerLedgerSummaryRow(
                        customer = customer,
                        totalMilkBill = periodSummary.totalMilkAmount,
                        pendingAmount = periodSummary.pendingMilkAmount,
                        pendingCount = periodSummary.pendingMilkCount,
                        pendingLiters = periodSummary.pendingMilkLiters,
                        totalPayments = periodSummary.totalPayments,
                        outstandingBalance = fullSummary.outstandingPayableBalance,
                        advanceBalance = fullSummary.remainingAdvanceBalance,
                        lastTransactionDate = filteredTx.maxByOrNull { "${it.transactionDate}_${it.createdAt}" }?.transactionDate
                    )
                }
            }
        }
    }

    override fun observeCustomerFinancialSummary(customerId: Long): Flow<CustomerFinancialSummary?> {
        return combine(
            customerDao.observeCustomerById(customerId),
            ledgerDao.observeTransactionsForCustomer(customerId),
            advanceDao.observeAdvancesForCustomer(customerId),
            collectionDao.observeCollectionsForCustomer(customerId)
        ) { custEntity, txEntities, advEntities, collEntities ->
            val customer = custEntity?.toLedgerCustomerDomain() ?: return@combine null
            LedgerValidation.computeFinancialSummary(
                customer = customer,
                transactions = txEntities.map { it.toDomain() },
                advances = advEntities.map { it.toDomain(customer.customerName, customer.customerCode) },
                collections = collEntities.map { it.toLedgerCollectionDomain() }
            )
        }
    }

    override fun observeCustomerTransactionsWithBalance(customerId: Long): Flow<List<LedgerTransactionWithBalance>> {
        return ledgerDao.observeTransactionsForCustomer(customerId).map { rows ->
            LedgerValidation.computeRunningBalances(rows.map { it.toDomain() })
        }
    }

    override fun observeMonthlySummary(
        startDate: String,
        endDate: String
    ): Flow<MonthlyDairyFinancialSummary> {
        return combine(
            customerDao.observeAllCustomersIncludingDeleted(),
            ledgerDao.observeAllTransactions(),
            advanceDao.observeAllAdvances(),
            collectionDao.observeAllCollections()
        ) { customers, txEntities, advEntities, collEntities ->
            val txByCust = txEntities.groupBy { it.customerId }
            val advByCust = advEntities.groupBy { it.customerId }
            val collByCust = collEntities.groupBy { it.customerId }

            var totalMilk = LedgerValidation.ZERO
            var totalPending = LedgerValidation.ZERO
            var totalPendingCount = 0
            var totalPayments = LedgerValidation.ZERO
            var totalAdvanceGiven = LedgerValidation.ZERO
            var totalAdvanceAdjusted = LedgerValidation.ZERO
            var totalOutstanding = LedgerValidation.ZERO
            var totalRemainingAdvance = LedgerValidation.ZERO

            val rows = customers.map { custEntity ->
                val customer = custEntity.toLedgerCustomerDomain()
                val allTx = txByCust[customer.customerId].orEmpty().map { it.toDomain() }
                val periodTx = filterTransactionsByDate(allTx, startDate, endDate)
                val allAdv = advByCust[customer.customerId].orEmpty().map { it.toDomain(customer.customerName, customer.customerCode) }
                val periodAdv = allAdv.filter {
                    it.advanceDate >= startDate && it.advanceDate <= endDate
                }
                val allColl = collByCust[customer.customerId].orEmpty().map { it.toLedgerCollectionDomain() }
                val periodColl = filterCollectionsByDate(allColl, startDate, endDate)

                val fullSummary = LedgerValidation.computeFinancialSummary(customer, allTx, allAdv, allColl)
                val periodSummary = LedgerValidation.computeFinancialSummary(customer, periodTx, periodAdv, periodColl)

                totalMilk = totalMilk.add(periodSummary.totalMilkAmount)
                totalPending = totalPending.add(periodSummary.pendingMilkAmount)
                totalPendingCount += periodSummary.pendingMilkCount
                totalPayments = totalPayments.add(periodSummary.totalPayments)
                totalAdvanceGiven = totalAdvanceGiven.add(periodSummary.totalAdvanceGiven)
                totalAdvanceAdjusted = totalAdvanceAdjusted.add(periodSummary.totalAdvanceAdjusted)
                totalOutstanding = totalOutstanding.add(fullSummary.outstandingPayableBalance)
                totalRemainingAdvance = totalRemainingAdvance.add(fullSummary.remainingAdvanceBalance)

                CustomerLedgerSummaryRow(
                    customer = customer,
                    totalMilkBill = periodSummary.totalMilkAmount,
                    pendingAmount = periodSummary.pendingMilkAmount,
                    pendingCount = periodSummary.pendingMilkCount,
                    pendingLiters = periodSummary.pendingMilkLiters,
                    totalPayments = periodSummary.totalPayments,
                    outstandingBalance = fullSummary.outstandingPayableBalance,
                    advanceBalance = fullSummary.remainingAdvanceBalance,
                    lastTransactionDate = periodTx.maxByOrNull { "${it.transactionDate}_${it.createdAt}" }?.transactionDate
                )
            }

            MonthlyDairyFinancialSummary(
                startDate = startDate,
                endDate = endDate,
                totalMilkBill = totalMilk.setScale(2, RoundingMode.HALF_UP),
                totalPendingMilkAmount = totalPending.setScale(2, RoundingMode.HALF_UP),
                totalPendingCount = totalPendingCount,
                totalPayments = totalPayments.setScale(2, RoundingMode.HALF_UP),
                totalAdvanceGiven = totalAdvanceGiven.setScale(2, RoundingMode.HALF_UP),
                totalAdvanceAdjusted = totalAdvanceAdjusted.setScale(2, RoundingMode.HALF_UP),
                totalOutstandingPayable = totalOutstanding.setScale(2, RoundingMode.HALF_UP),
                totalRemainingAdvance = totalRemainingAdvance.setScale(2, RoundingMode.HALF_UP),
                customerSummaries = rows
            )
        }
    }

    override fun observeCustomerAudits(customerId: Long, limit: Int): Flow<List<LedgerAuditLog>> {
        return auditDao.observeAuditsForCustomer(customerId, limit).map { list ->
            list.map { it.toDomain() }
        }
    }

    override fun observeRecentAudits(limit: Int): Flow<List<LedgerAuditLog>> {
        return auditDao.observeRecentAudits(limit).map { list ->
            list.map { it.toDomain() }
        }
    }

    override suspend fun getCustomerStatementData(
        customerId: Long,
        startDate: String?,
        endDate: String?
    ): CustomerStatementData? = withContext(Dispatchers.IO) {
        val custEntity = customerDao.getCustomerById(customerId) ?: return@withContext null
        val customer = custEntity.toLedgerCustomerDomain()
        val allTx = ledgerDao.getTransactionsForCustomer(customerId).map { it.toDomain() }
        val allAdv = advanceDao.observeAdvancesForCustomer(customerId).first()
            .map { it.toDomain(customer.customerName, customer.customerCode) }
        val allColl = collectionDao.observeCollectionsForCustomer(customerId).first()
            .map { it.toLedgerCollectionDomain() }

        val fullSummary = LedgerValidation.computeFinancialSummary(customer, allTx, allAdv, allColl)
        val runningAll = LedgerValidation.computeRunningBalances(allTx)

        val openingForPeriod = if (startDate != null) {
            runningAll.lastOrNull { it.transaction.transactionDate < startDate }
                ?.runningPayableBalance ?: LedgerValidation.ZERO
        } else {
            LedgerValidation.ZERO
        }

        val periodRows = runningAll.filter { row ->
            val d = row.transaction.transactionDate
            (startDate == null || d >= startDate) && (endDate == null || d <= endDate)
        }
        val periodTx = periodRows.map { it.transaction }
        val periodColl = filterCollectionsByDate(allColl, startDate, endDate)
        val periodAdv = allAdv.filter {
            (startDate == null || it.advanceDate >= startDate) && (endDate == null || it.advanceDate <= endDate)
        }
        val periodSummary = LedgerValidation.computeFinancialSummary(customer, periodTx, periodAdv, periodColl)
        val closingForPeriod = periodRows.lastOrNull()?.runningPayableBalance ?: openingForPeriod

        val dairyEntity = dairyProfileDao.getDairyProfile()
        val dairyProfile = dairyEntity?.let {
            DairyProfile(
                dairyId = it.dairyId,
                ownerId = it.ownerId,
                dairyName = it.dairyName,
                dairyCode = it.dairyCode,
                ownerName = it.ownerName,
                mobileNumber = it.mobileNumber,
                address = it.address,
                village = it.village,
                taluka = it.taluka,
                district = it.district,
                state = it.state,
                logoPath = it.logoPath,
                createdAt = it.createdAt,
                updatedAt = it.updatedAt
            )
        }

        CustomerStatementData(
            dairyProfile = dairyProfile,
            summary = fullSummary,
            startDate = startDate,
            endDate = endDate,
            openingBalanceForPeriod = openingForPeriod,
            periodMilkAmount = periodSummary.totalMilkAmount,
            periodPayments = periodSummary.totalPayments,
            periodAdvanceGiven = periodSummary.totalAdvanceGiven,
            periodAdvanceAdjusted = periodSummary.totalAdvanceAdjusted,
            periodAdjustmentsNet = periodSummary.totalManualCredits.subtract(periodSummary.totalManualDebits)
                .setScale(2, RoundingMode.HALF_UP),
            closingPayableBalance = closingForPeriod,
            transactions = periodRows,
            generatedAtMillis = System.currentTimeMillis()
        )
    }

    override suspend fun recordManualAdjustment(
        customerId: Long,
        adjustmentDate: String,
        adjustmentType: ManualAdjustmentType,
        amount: BigDecimal,
        reason: String,
        remarks: String?
    ): LedgerResult<LedgerTransaction> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("ledger_manual_adjustment")) {
            return@withContext LedgerResult.Failure(LedgerError.UNAUTHORIZED_ACCESS)
        }
        val cleanDate = adjustmentDate.trim()
        LedgerValidation.validateTransactionDate(cleanDate)?.let {
            return@withContext LedgerResult.Failure(it)
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return@withContext LedgerResult.Failure(LedgerError.AMOUNT_MUST_BE_POSITIVE)
        }
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            return@withContext LedgerResult.Failure(LedgerError.REASON_REQUIRED)
        }
        val scaledAmount = amount.setScale(2, RoundingMode.HALF_UP)
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

        try {
            val result = database.withTransaction {
                val customer = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction LedgerResult.Failure(LedgerError.CUSTOMER_NOT_FOUND)
                val now = System.currentTimeMillis()
                val actor = ownerDao.getOwner()?.ownerName ?: "Dairy Owner"

                val txType = when (adjustmentType) {
                    ManualAdjustmentType.CREDIT_PAYABLE -> LedgerTransactionType.MANUAL_CREDIT_ADJUSTMENT
                    ManualAdjustmentType.DEBIT_PAYABLE -> LedgerTransactionType.MANUAL_DEBIT_ADJUSTMENT
                    ManualAdjustmentType.OPENING_BALANCE -> LedgerTransactionType.OPENING_BALANCE
                }
                val isCredit = adjustmentType != ManualAdjustmentType.DEBIT_PAYABLE
                val syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                val entity = CustomerLedgerTransactionEntity(
                    customerId = customerId,
                    transactionDate = cleanDate,
                    transactionType = txType.name,
                    creditAmount = if (isCredit) scaledAmount.toPlainString() else "0.00",
                    debitAmount = if (!isCredit) scaledAmount.toPlainString() else "0.00",
                    description = cleanReason,
                    sourceType = null,
                    sourceId = null,
                    referenceNumber = null,
                    paymentMode = null,
                    paymentType = null,
                    status = LedgerTransactionStatus.POSTED.name,
                    reversedTransactionId = null,
                    remarks = cleanRemarks ?: cleanReason,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = syncUuid
                )
                val insertedId = ledgerDao.insert(entity)
                val finalized = entity.copy(
                    transactionId = insertedId,
                    sourceType = LedgerSourceType.MANUAL_ADJUSTMENT.name,
                    sourceId = insertedId
                )
                ledgerDao.update(finalized)
                SyncQueueEnqueuer.enqueueLedgerTransaction(database, finalized, "CREATE", now)

                auditDao.insert(
                    LedgerAuditEntity(
                        customerId = customerId,
                        transactionId = insertedId,
                        action = "LEDGER_ADJUSTMENT_CREATED",
                        actorName = actor,
                        oldValue = null,
                        newValue = "${txType.name} | ₹${scaledAmount.toPlainString()} | $cleanReason",
                        remarks = cleanRemarks,
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "LEDGER_ADJUSTMENT_CREATED",
                        description = "Ledger adjustment (${customer.customerCode}): ₹${scaledAmount.toPlainString()} • $cleanReason",
                        createdAt = now,
                        customerId = customerId
                    )
                )
                val auditEntry = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.LEDGER,
                    action = AuditActionType.LEDGER_ADJUSTMENT_CREATED,
                    recordId = "LEDGER_TX_$insertedId",
                    recordTitle = "${customer.customerName} (${customer.customerCode})",
                    previousValue = null,
                    newValue = AuditRecorder.snapshotJson(
                        mapOf(
                            "transactionType" to txType.name,
                            "date" to cleanDate,
                            "amount" to scaledAmount.toPlainString(),
                            "reason" to cleanReason
                        )
                    ),
                    diffSummary = "${txType.name}: ₹${scaledAmount.toPlainString()} ($cleanDate)",
                    reasonOrRemark = cleanRemarks ?: cleanReason,
                    customerId = customerId,
                    customerCodeSnapshot = customer.customerCode,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
                markLocalUpdateLocked(now)
                LedgerResult.Success(finalized.toDomain())
            }
            if (result is LedgerResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            LedgerResult.Failure(LedgerError.DATABASE_ERROR)
        }
    }

    override suspend fun reverseTransaction(
        transactionId: Long,
        reason: String
    ): LedgerResult<LedgerTransaction> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("ledger_reverse_tx")) {
            return@withContext LedgerResult.Failure(LedgerError.UNAUTHORIZED_ACCESS)
        }
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            return@withContext LedgerResult.Failure(LedgerError.REASON_REQUIRED)
        }
        try {
            val result = database.withTransaction {
                reverseTransactionLocked(transactionId, cleanReason, isCorrection = false)
            }
            if (result is LedgerResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            LedgerResult.Failure(LedgerError.DATABASE_ERROR)
        }
    }

    override suspend fun correctManualOrPaymentTransaction(
        originalTransactionId: Long,
        newDate: String,
        newAmount: BigDecimal,
        newReasonOrRemarks: String
    ): LedgerResult<LedgerTransaction> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("ledger_correct_tx")) {
            return@withContext LedgerResult.Failure(LedgerError.UNAUTHORIZED_ACCESS)
        }
        val cleanDate = newDate.trim()
        LedgerValidation.validateTransactionDate(cleanDate)?.let {
            return@withContext LedgerResult.Failure(it)
        }
        if (newAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return@withContext LedgerResult.Failure(LedgerError.AMOUNT_MUST_BE_POSITIVE)
        }
        val cleanNote = newReasonOrRemarks.trim()
        if (cleanNote.isEmpty()) {
            return@withContext LedgerResult.Failure(LedgerError.REASON_REQUIRED)
        }

        try {
            val result = database.withTransaction {
                val orig = ledgerDao.getById(transactionId = originalTransactionId)
                    ?: return@withTransaction LedgerResult.Failure(LedgerError.TRANSACTION_NOT_FOUND)
                val origType = LedgerTransactionType.fromCode(orig.transactionType)
                if (origType == LedgerTransactionType.MILK_EARNING ||
                    origType == LedgerTransactionType.REVERSAL ||
                    origType == LedgerTransactionType.ADVANCE_GIVEN ||
                    origType == LedgerTransactionType.ADVANCE_ADJUSTMENT ||
                    origType == LedgerTransactionType.ADVANCE_REPAYMENT
                ) {
                    return@withTransaction LedgerResult.Failure(LedgerError.CANNOT_REVERSE_COLLECTION_DIRECTLY)
                }

                val revResult = reverseTransactionLocked(originalTransactionId, "Corrected: $cleanNote", isCorrection = true)
                if (revResult is LedgerResult.Failure) {
                    return@withTransaction revResult
                }

                val now = System.currentTimeMillis()
                val actor = ownerDao.getOwner()?.ownerName ?: "Dairy Owner"
                val scaled = newAmount.setScale(2, RoundingMode.HALF_UP).toPlainString()
                val isOrigCredit = LedgerValidation.parseExactScale2(orig.creditAmount) > BigDecimal.ZERO
                val syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")

                val correctedEntity = CustomerLedgerTransactionEntity(
                    customerId = orig.customerId,
                    transactionDate = cleanDate,
                    transactionType = orig.transactionType,
                    creditAmount = if (isOrigCredit) scaled else "0.00",
                    debitAmount = if (!isOrigCredit) scaled else "0.00",
                    description = if (origType == LedgerTransactionType.PAYMENT) {
                        "Payment (${orig.paymentMode ?: "CASH"})"
                    } else {
                        cleanNote
                    },
                    sourceType = null,
                    sourceId = null,
                    referenceNumber = orig.referenceNumber,
                    paymentMode = orig.paymentMode,
                    paymentType = orig.paymentType,
                    status = LedgerTransactionStatus.POSTED.name,
                    reversedTransactionId = null,
                    remarks = cleanNote,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = syncUuid
                )
                val newId = ledgerDao.insert(correctedEntity)
                val sourcePrefix = if (origType == LedgerTransactionType.PAYMENT) {
                    LedgerSourceType.PAYMENT.name
                } else {
                    LedgerSourceType.MANUAL_ADJUSTMENT.name
                }
                val saved = correctedEntity.copy(
                    transactionId = newId,
                    sourceType = sourcePrefix,
                    sourceId = newId
                )
                ledgerDao.update(saved)
                SyncQueueEnqueuer.enqueueLedgerTransaction(database, saved, "CREATE", now)

                auditDao.insert(
                    LedgerAuditEntity(
                        customerId = orig.customerId,
                        transactionId = newId,
                        action = "TRANSACTION_CORRECTED",
                        actorName = actor,
                        oldValue = "Tx #${orig.transactionId}: ${orig.transactionDate} | Cr ₹${orig.creditAmount} Dr ₹${orig.debitAmount}",
                        newValue = "Tx #$newId: $cleanDate | Cr ₹${saved.creditAmount} Dr ₹${saved.debitAmount}",
                        remarks = cleanNote,
                        createdAt = now
                    )
                )
                val cust = customerDao.getCustomerById(orig.customerId)
                val auditEntry = AuditRecorder.recordInTransaction(
                    database = database,
                    module = if (origType == LedgerTransactionType.PAYMENT) AuditModule.PAYMENT else AuditModule.LEDGER,
                    action = AuditActionType.PAYMENT_CORRECTED_OR_REVERSED,
                    recordId = "LEDGER_TX_$newId",
                    recordTitle = cust?.let { "${it.customerName} (${it.customerCode})" } ?: "Tx #$newId",
                    previousValue = "Tx #${orig.transactionId}: ${orig.transactionDate} | Cr ₹${orig.creditAmount} Dr ₹${orig.debitAmount}",
                    newValue = "Tx #$newId: $cleanDate | Cr ₹${saved.creditAmount} Dr ₹${saved.debitAmount}",
                    diffSummary = "Corrected Tx #${orig.transactionId} -> Tx #$newId ($cleanDate)",
                    reasonOrRemark = cleanNote,
                    customerId = orig.customerId,
                    customerCodeSnapshot = cust?.customerCode,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
                markLocalUpdateLocked(now)
                LedgerResult.Success(saved.toDomain())
            }
            if (result is LedgerResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            LedgerResult.Failure(LedgerError.DATABASE_ERROR)
        }
    }

    private suspend fun reverseTransactionLocked(
        transactionId: Long,
        reason: String,
        isCorrection: Boolean
    ): LedgerResult<LedgerTransaction> {
        val orig = ledgerDao.getById(transactionId)
            ?: return LedgerResult.Failure(LedgerError.TRANSACTION_NOT_FOUND)
        if (orig.status == LedgerTransactionStatus.REVERSED.name) {
            return LedgerResult.Failure(LedgerError.TRANSACTION_ALREADY_REVERSED)
        }
        val origType = LedgerTransactionType.fromCode(orig.transactionType)
        if (origType == LedgerTransactionType.MILK_EARNING || origType == LedgerTransactionType.REVERSAL) {
            return LedgerResult.Failure(LedgerError.CANNOT_REVERSE_COLLECTION_DIRECTLY)
        }

        val now = System.currentTimeMillis()
        val actor = ownerDao.getOwner()?.ownerName ?: "Dairy Owner"

        // Handle linked Advance state safely inside transaction
        if (origType == LedgerTransactionType.ADVANCE_GIVEN && orig.sourceId != null) {
            val adv = advanceDao.getById(orig.sourceId)
            if (adv != null) {
                if (LedgerValidation.parseExactScale2(adv.remainingAmount)
                        .compareTo(LedgerValidation.parseExactScale2(adv.originalAmount)) != 0
                ) {
                    return LedgerResult.Failure(LedgerError.ADVANCE_HAS_ADJUSTMENTS_CANNOT_REVERSE)
                }
                val updatedAdv = adv.copy(
                    remainingAmount = "0.00",
                    status = AdvanceStatus.CLOSED.name,
                    remarks = "${adv.remarks ?: ""} | Reversed: $reason".trim(' ', '|'),
                    updatedAt = now,
                    recordVersion = adv.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = adv.syncUuid.ifBlank { "ADV_${adv.advanceId}" }
                )
                advanceDao.update(updatedAdv)
                SyncQueueEnqueuer.enqueueAdvance(database, updatedAdv, "UPDATE", now)
            }
        } else if (origType == LedgerTransactionType.ADVANCE_ADJUSTMENT && orig.sourceId != null) {
            val adj = adjustmentDao.getById(orig.sourceId)
            if (adj != null && adj.adjustmentKind != AdvanceAdjustmentKind.REVERSED.name) {
                val adv = advanceDao.getById(adj.advanceId)
                if (adv != null) {
                    val restored = LedgerValidation.parseExactScale2(adv.remainingAmount)
                        .add(LedgerValidation.parseExactScale2(adj.adjustmentAmount))
                        .min(LedgerValidation.parseExactScale2(adv.originalAmount))
                        .setScale(2, RoundingMode.HALF_UP)
                    val origAmt = LedgerValidation.parseExactScale2(adv.originalAmount)
                    val newStatus = LedgerValidation.resolveAdvanceStatus(origAmt, restored, false)
                    val updatedAdv = adv.copy(
                        remainingAmount = restored.toPlainString(),
                        status = newStatus.name,
                        updatedAt = now,
                        recordVersion = adv.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = adv.syncUuid.ifBlank { "ADV_${adv.advanceId}" }
                    )
                    advanceDao.update(updatedAdv)
                    SyncQueueEnqueuer.enqueueAdvance(database, updatedAdv, "UPDATE", now)
                }
                val revAdj = adj.copy(
                    adjustmentKind = AdvanceAdjustmentKind.REVERSED.name,
                    remarks = listOfNotNull(
                        adj.remarks?.takeIf { it.isNotBlank() },
                        "Reversed: $reason (orig=${adj.adjustmentKind})"
                    ).joinToString(" | "),
                    recordVersion = adj.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = adj.syncUuid.ifBlank { "ADJ_${adj.adjustmentId}" }
                )
                adjustmentDao.update(revAdj)
                SyncQueueEnqueuer.enqueueAdvanceAdjustment(database, revAdj, "UPDATE", now)
            }
        } else if (origType == LedgerTransactionType.ADVANCE_REPAYMENT) {
            val adjustments = adjustmentDao.getByTargetTransactionId(orig.transactionId)
            for (adj in adjustments) {
                if (adj.adjustmentKind == AdvanceAdjustmentKind.REVERSED.name) continue
                val adv = advanceDao.getById(adj.advanceId) ?: continue
                val restored = LedgerValidation.parseExactScale2(adv.remainingAmount)
                    .add(LedgerValidation.parseExactScale2(adj.adjustmentAmount))
                    .min(LedgerValidation.parseExactScale2(adv.originalAmount))
                    .setScale(2, RoundingMode.HALF_UP)
                val origAmt = LedgerValidation.parseExactScale2(adv.originalAmount)
                val updatedAdv = adv.copy(
                    remainingAmount = restored.toPlainString(),
                    status = LedgerValidation.resolveAdvanceStatus(origAmt, restored, false).name,
                    updatedAt = now,
                    recordVersion = adv.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = adv.syncUuid.ifBlank { "ADV_${adv.advanceId}" }
                )
                advanceDao.update(updatedAdv)
                SyncQueueEnqueuer.enqueueAdvance(database, updatedAdv, "UPDATE", now)
                val revAdj = adj.copy(
                    adjustmentKind = AdvanceAdjustmentKind.REVERSED.name,
                    remarks = listOfNotNull(
                        adj.remarks?.takeIf { it.isNotBlank() },
                        "Reversed: $reason (orig=${adj.adjustmentKind})"
                    ).joinToString(" | "),
                    recordVersion = adj.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = adj.syncUuid.ifBlank { "ADJ_${adj.adjustmentId}" }
                )
                adjustmentDao.update(revAdj)
                SyncQueueEnqueuer.enqueueAdvanceAdjustment(database, revAdj, "UPDATE", now)
            }
        }

        val updatedOrig = orig.copy(
            status = LedgerTransactionStatus.REVERSED.name,
            updatedAt = now,
            recordVersion = orig.recordVersion + 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = orig.syncUuid.ifBlank { "TX_${orig.transactionId}" }
        )
        ledgerDao.update(updatedOrig)
        SyncQueueEnqueuer.enqueueLedgerTransaction(database, updatedOrig, "REVERSE_OR_CORRECT", now)

        val revUuid = SyncQueueEnqueuer.newSyncUuid("TX")
        val reversalEntity = CustomerLedgerTransactionEntity(
            customerId = orig.customerId,
            transactionDate = DateTimeFormatterUtil.todayIsoDate(now),
            transactionType = LedgerTransactionType.REVERSAL.name,
            creditAmount = orig.debitAmount,
            debitAmount = orig.creditAmount,
            description = "Reversal (#${orig.transactionId}): ${orig.description}",
            sourceType = null,
            sourceId = null,
            referenceNumber = orig.referenceNumber,
            paymentMode = orig.paymentMode,
            paymentType = orig.paymentType,
            status = LedgerTransactionStatus.POSTED.name,
            reversedTransactionId = orig.transactionId,
            remarks = reason,
            createdAt = now,
            updatedAt = now,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = revUuid
        )
        val revId = ledgerDao.insert(reversalEntity)
        val savedRev = reversalEntity.copy(
            transactionId = revId,
            sourceType = LedgerSourceType.REVERSAL.name,
            sourceId = revId
        )
        ledgerDao.update(savedRev)
        SyncQueueEnqueuer.enqueueLedgerTransaction(database, savedRev, "CREATE", now)

        auditDao.insert(
            LedgerAuditEntity(
                customerId = orig.customerId,
                transactionId = orig.transactionId,
                action = if (isCorrection) "TRANSACTION_REVERSED_FOR_CORRECTION" else "TRANSACTION_REVERSED",
                actorName = actor,
                oldValue = "${orig.transactionType} | Cr ₹${orig.creditAmount} Dr ₹${orig.debitAmount}",
                newValue = "REVERSED via Tx #$revId",
                remarks = reason,
                createdAt = now
            )
        )
        activityDao.insertActivity(
            ApplicationActivityEntity(
                action = "TRANSACTION_REVERSED",
                description = "Ledger entry #${orig.transactionId} reversed • $reason",
                createdAt = now,
                customerId = orig.customerId
            )
        )
        val cust = customerDao.getCustomerById(orig.customerId)
        val auditEntry = AuditRecorder.recordInTransaction(
            database = database,
            module = if (origType == LedgerTransactionType.PAYMENT) AuditModule.PAYMENT else AuditModule.LEDGER,
            action = AuditActionType.PAYMENT_CORRECTED_OR_REVERSED,
            recordId = "LEDGER_TX_${orig.transactionId}",
            recordTitle = cust?.let { "${it.customerName} (${it.customerCode})" } ?: "Tx #${orig.transactionId}",
            previousValue = "${orig.transactionType} | Cr ₹${orig.creditAmount} Dr ₹${orig.debitAmount} | ${orig.status}",
            newValue = "REVERSED via Tx #$revId",
            diffSummary = "status: ${orig.status} -> REVERSED\nreversalTxId: $revId",
            reasonOrRemark = reason,
            customerId = orig.customerId,
            customerCodeSnapshot = cust?.customerCode,
            performedByOverride = actor,
            createdAtMillis = now
        )
        SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
        markLocalUpdateLocked(now)
        return LedgerResult.Success(savedRev.toDomain())
    }

    private suspend fun markLocalUpdateLocked(now: Long) {
        settingsDao.getSettings()?.let { settings ->
            settingsDao.upsertSettings(
                settings.copy(lastLocalBackupAt = now, updatedAt = now)
            )
        }
    }

    private fun filterTransactionsByDate(
        list: List<LedgerTransaction>,
        startDate: String?,
        endDate: String?
    ): List<LedgerTransaction> {
        if (startDate == null && endDate == null) return list
        return list.filter { tx ->
            (startDate == null || tx.transactionDate >= startDate) &&
                (endDate == null || tx.transactionDate <= endDate)
        }
    }

    private fun filterCollectionsByDate(
        list: List<MilkCollection>,
        startDate: String?,
        endDate: String?
    ): List<MilkCollection> {
        if (startDate == null && endDate == null) return list
        return list.filter { coll ->
            (startDate == null || coll.collectionDate >= startDate) &&
                (endDate == null || coll.collectionDate <= endDate)
        }
    }
}

class PaymentRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val context: Context? = null,
    private val sessionPreferences: SessionPreferences? = null
) : PaymentRepository {

    private suspend fun isAuthorizedWrite(featureName: String): Boolean {
        val sp = sessionPreferences ?: return true
        return SecurityCoordinator.validateCurrentOwnerSession(
            database = database,
            sessionPreferences = sp,
            featureName = featureName,
            recordAuditOnFailure = true
        ) is SecurityCoordinator.LocalSessionValidationResult.Valid
    }

    private val customerDao = database.customerDao()
    private val ledgerDao = database.customerLedgerDao()
    private val advanceDao = database.customerAdvanceDao()
    private val adjustmentDao = database.advanceAdjustmentDao()
    private val collectionDao = database.milkCollectionDao()
    private val auditDao = database.ledgerAuditDao()
    private val ownerDao = database.ownerDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeRecentPayments(limit: Int): Flow<List<LedgerTransaction>> {
        return ledgerDao.observeRecentPayments(limit).map { rows -> rows.map { it.toDomain() } }
    }

    override fun observePaymentsForCustomer(customerId: Long): Flow<List<LedgerTransaction>> {
        return ledgerDao.observePaymentsForCustomer(customerId).map { rows -> rows.map { it.toDomain() } }
    }

    override suspend fun recordPayment(
        customerId: Long,
        paymentDate: String,
        amount: BigDecimal,
        paymentType: PaymentType,
        paymentMode: PaymentMode,
        referenceNumber: String?,
        remarks: String?,
        confirmOverpayment: Boolean
    ): LedgerResult<LedgerTransaction> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("payment_record")) {
            return@withContext LedgerResult.Failure(LedgerError.UNAUTHORIZED_ACCESS)
        }
        val cleanDate = paymentDate.trim()
        LedgerValidation.validateTransactionDate(cleanDate)?.let {
            return@withContext LedgerResult.Failure(it)
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return@withContext LedgerResult.Failure(LedgerError.AMOUNT_MUST_BE_POSITIVE)
        }
        val scaledAmount = amount.setScale(2, RoundingMode.HALF_UP)
        val cleanRef = referenceNumber?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

        try {
            val result = database.withTransaction {
                val custEntity = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction LedgerResult.Failure(LedgerError.CUSTOMER_NOT_FOUND)
                val customer = custEntity.toLedgerCustomerDomain()
                val now = System.currentTimeMillis()
                val actor = ownerDao.getOwner()?.ownerName ?: "Dairy Owner"

                val targetTxType = if (paymentType == PaymentType.ADVANCE_RETURN) {
                    LedgerTransactionType.ADVANCE_REPAYMENT
                } else {
                    LedgerTransactionType.PAYMENT
                }

                // Accidental duplicate submission check (5-second window for identical payment)
                val dupCheck = ledgerDao.findRecentDuplicatePayment(
                    customerId = customerId,
                    transactionType = targetTxType.name,
                    transactionDate = cleanDate,
                    debitAmount = if (paymentType == PaymentType.ADVANCE_RETURN) "0.00" else scaledAmount.toPlainString(),
                    paymentMode = paymentMode.name,
                    sinceMillis = now - 5_000L
                )
                if (dupCheck != null) {
                    return@withTransaction LedgerResult.Failure(LedgerError.DUPLICATE_PAYMENT_SUBMISSION)
                }

                if (paymentType == PaymentType.ADVANCE_RETURN) {
                    val activeAdvances = advanceDao.getAdjustableAdvancesForCustomer(customerId)
                    val totalRemaining = activeAdvances.fold(LedgerValidation.ZERO) { acc, adv ->
                        acc.add(LedgerValidation.parseExactScale2(adv.remainingAmount))
                    }
                    if (totalRemaining.compareTo(BigDecimal.ZERO) <= 0) {
                        return@withTransaction LedgerResult.Failure(LedgerError.NO_ACTIVE_ADVANCE_FOR_RETURN)
                    }
                    if (scaledAmount.compareTo(totalRemaining) > 0) {
                        return@withTransaction LedgerResult.Failure(LedgerError.RETURN_EXCEEDS_REMAINING_ADVANCE)
                    }

                    val desc = buildPaymentDescription(paymentType, paymentMode, cleanRef)
                    val syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                    val txEntity = CustomerLedgerTransactionEntity(
                        customerId = customerId,
                        transactionDate = cleanDate,
                        transactionType = LedgerTransactionType.ADVANCE_REPAYMENT.name,
                        creditAmount = scaledAmount.toPlainString(),
                        debitAmount = "0.00",
                        description = desc,
                        sourceType = null,
                        sourceId = null,
                        referenceNumber = cleanRef,
                        paymentMode = paymentMode.name,
                        paymentType = paymentType.name,
                        status = LedgerTransactionStatus.POSTED.name,
                        reversedTransactionId = null,
                        remarks = cleanRemarks,
                        createdAt = now,
                        updatedAt = now,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = syncUuid
                    )
                    val txId = ledgerDao.insert(txEntity)
                    val savedTx = txEntity.copy(
                        transactionId = txId,
                        sourceType = LedgerSourceType.PAYMENT.name,
                        sourceId = txId
                    )
                    ledgerDao.update(savedTx)
                    SyncQueueEnqueuer.enqueueLedgerTransaction(database, savedTx, "CREATE", now)

                    // Apply repayment FIFO across active advances
                    var left = scaledAmount
                    for (adv in activeAdvances) {
                        if (left.compareTo(BigDecimal.ZERO) <= 0) break
                        val rem = LedgerValidation.parseExactScale2(adv.remainingAmount)
                        if (rem.compareTo(BigDecimal.ZERO) <= 0) continue
                        val apply = if (left >= rem) rem else left
                        val newRem = rem.subtract(apply).setScale(2, RoundingMode.HALF_UP)
                        val origAmt = LedgerValidation.parseExactScale2(adv.originalAmount)
                        val newStatus = LedgerValidation.resolveAdvanceStatus(origAmt, newRem, false)
                        val updatedAdv = adv.copy(
                            remainingAmount = newRem.toPlainString(),
                            status = newStatus.name,
                            updatedAt = now,
                            recordVersion = adv.recordVersion + 1,
                            syncStatus = SyncRecordStatus.PENDING.name,
                            syncUuid = adv.syncUuid.ifBlank { "ADV_${adv.advanceId}" }
                        )
                        advanceDao.update(updatedAdv)
                        SyncQueueEnqueuer.enqueueAdvance(database, updatedAdv, "UPDATE", now)
                        val adjDraft = AdvanceAdjustmentEntity(
                            advanceId = adv.advanceId,
                            customerId = customerId,
                            adjustmentDate = cleanDate,
                            adjustmentAmount = apply.toPlainString(),
                            adjustmentKind = AdvanceAdjustmentKind.CASH_RETURN.name,
                            targetTransactionId = txId,
                            remarks = cleanRemarks ?: "Advance return (${paymentMode.name})",
                            createdAt = now,
                            recordVersion = 1,
                            syncStatus = SyncRecordStatus.PENDING.name,
                            syncUuid = SyncQueueEnqueuer.newSyncUuid("ADJ")
                        )
                        val adjId = adjustmentDao.insert(adjDraft)
                        SyncQueueEnqueuer.enqueueAdvanceAdjustment(database, adjDraft.copy(adjustmentId = adjId), "CREATE", now)
                        left = left.subtract(apply).setScale(2, RoundingMode.HALF_UP)
                    }

                    auditDao.insert(
                        LedgerAuditEntity(
                            customerId = customerId,
                            transactionId = txId,
                            action = "ADVANCE_RETURN_RECORDED",
                            actorName = actor,
                            oldValue = "Remaining Advance ₹${totalRemaining.toPlainString()}",
                            newValue = "Returned ₹${scaledAmount.toPlainString()} via ${paymentMode.name}",
                            remarks = cleanRemarks,
                            createdAt = now
                        )
                    )
                    activityDao.insertActivity(
                        ApplicationActivityEntity(
                            action = "PAYMENT_RECORDED",
                            description = "Advance return (${customer.customerCode}): ₹${scaledAmount.toPlainString()} • ${paymentMode.name}",
                            createdAt = now,
                            customerId = customerId
                        )
                    )
                    val auditEntry = AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.PAYMENT,
                        action = AuditActionType.PAYMENT_CREATED,
                        recordId = "PAYMENT_$txId",
                        recordTitle = "${customer.customerName} (${customer.customerCode})",
                        previousValue = "Remaining Advance ₹${totalRemaining.toPlainString()}",
                        newValue = AuditRecorder.snapshotJson(
                            mapOf(
                                "amount" to scaledAmount.toPlainString(),
                                "paymentType" to paymentType.name,
                                "paymentMode" to paymentMode.name,
                                "date" to cleanDate,
                                "referenceNumber" to cleanRef
                            )
                        ),
                        diffSummary = "Advance Return ₹${scaledAmount.toPlainString()} via ${paymentMode.name} ($cleanDate)",
                        reasonOrRemark = cleanRemarks,
                        customerId = customerId,
                        customerCodeSnapshot = customer.customerCode,
                        performedByOverride = actor,
                        createdAtMillis = now
                    )
                    SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
                    markLocalUpdateLocked(now)
                    return@withTransaction LedgerResult.Success(savedTx.toDomain())
                } else {
                    val allTx = ledgerDao.getTransactionsForCustomer(customerId).map { it.toDomain() }
                    val allAdv = advanceDao.observeAdvancesForCustomer(customerId).first()
                        .map { it.toDomain(customer.customerName, customer.customerCode) }
                    val allColl = collectionDao.observeCollectionsForCustomer(customerId).first()
                        .map { it.toLedgerCollectionDomain() }
                    val summary = LedgerValidation.computeFinancialSummary(customer, allTx, allAdv, allColl)

                    if (!confirmOverpayment && scaledAmount.compareTo(summary.outstandingPayableBalance) > 0) {
                        return@withTransaction LedgerResult.Failure(LedgerError.OVERPAYMENT_CONFIRMATION_REQUIRED)
                    }

                    val desc = buildPaymentDescription(paymentType, paymentMode, cleanRef)
                    val syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                    val txEntity = CustomerLedgerTransactionEntity(
                        customerId = customerId,
                        transactionDate = cleanDate,
                        transactionType = LedgerTransactionType.PAYMENT.name,
                        creditAmount = "0.00",
                        debitAmount = scaledAmount.toPlainString(),
                        description = desc,
                        sourceType = null,
                        sourceId = null,
                        referenceNumber = cleanRef,
                        paymentMode = paymentMode.name,
                        paymentType = paymentType.name,
                        status = LedgerTransactionStatus.POSTED.name,
                        reversedTransactionId = null,
                        remarks = cleanRemarks,
                        createdAt = now,
                        updatedAt = now,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = syncUuid
                    )
                    val txId = ledgerDao.insert(txEntity)
                    val savedTx = txEntity.copy(
                        transactionId = txId,
                        sourceType = LedgerSourceType.PAYMENT.name,
                        sourceId = txId
                    )
                    ledgerDao.update(savedTx)
                    SyncQueueEnqueuer.enqueueLedgerTransaction(database, savedTx, "CREATE", now)

                    auditDao.insert(
                        LedgerAuditEntity(
                            customerId = customerId,
                            transactionId = txId,
                            action = "PAYMENT_CREATED",
                            actorName = actor,
                            oldValue = "Payable ₹${summary.outstandingPayableBalance.toPlainString()}",
                            newValue = "Paid ₹${scaledAmount.toPlainString()} (${paymentType.name}, ${paymentMode.name})",
                            remarks = cleanRemarks,
                            createdAt = now
                        )
                    )
                    activityDao.insertActivity(
                        ApplicationActivityEntity(
                            action = "PAYMENT_RECORDED",
                            description = "Payment (${customer.customerCode}): ₹${scaledAmount.toPlainString()} • ${paymentMode.name}",
                            createdAt = now,
                            customerId = customerId
                        )
                    )
                    val auditEntry = AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.PAYMENT,
                        action = AuditActionType.PAYMENT_CREATED,
                        recordId = "PAYMENT_$txId",
                        recordTitle = "${customer.customerName} (${customer.customerCode})",
                        previousValue = "Payable ₹${summary.outstandingPayableBalance.toPlainString()}",
                        newValue = AuditRecorder.snapshotJson(
                            mapOf(
                                "amount" to scaledAmount.toPlainString(),
                                "paymentType" to paymentType.name,
                                "paymentMode" to paymentMode.name,
                                "date" to cleanDate,
                                "referenceNumber" to cleanRef
                            )
                        ),
                        diffSummary = "Payment ₹${scaledAmount.toPlainString()} (${paymentType.name}, ${paymentMode.name}) on $cleanDate",
                        reasonOrRemark = cleanRemarks,
                        customerId = customerId,
                        customerCodeSnapshot = customer.customerCode,
                        performedByOverride = actor,
                        createdAtMillis = now
                    )
                    SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
                    markLocalUpdateLocked(now)
                    return@withTransaction LedgerResult.Success(savedTx.toDomain())
                }
            }
            if (result is LedgerResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            LedgerResult.Failure(LedgerError.DATABASE_ERROR)
        }
    }

    private fun buildPaymentDescription(
        paymentType: PaymentType,
        paymentMode: PaymentMode,
        ref: String?
    ): String {
        val base = when (paymentType) {
            PaymentType.REGULAR_PAYMENT -> "Payment (${paymentMode.name})"
            PaymentType.BILL_SETTLEMENT -> "Bill Settlement (${paymentMode.name})"
            PaymentType.ADVANCE_RETURN -> "Advance Return (${paymentMode.name})"
        }
        return if (ref != null) "$base • Ref: $ref" else base
    }

    private suspend fun markLocalUpdateLocked(now: Long) {
        settingsDao.getSettings()?.let { settings ->
            settingsDao.upsertSettings(
                settings.copy(lastLocalBackupAt = now, updatedAt = now)
            )
        }
    }
}

class AdvanceRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val context: Context? = null,
    private val sessionPreferences: SessionPreferences? = null
) : AdvanceRepository {

    private suspend fun isAuthorizedWrite(featureName: String): Boolean {
        val sp = sessionPreferences ?: return true
        return SecurityCoordinator.validateCurrentOwnerSession(
            database = database,
            sessionPreferences = sp,
            featureName = featureName,
            recordAuditOnFailure = true
        ) is SecurityCoordinator.LocalSessionValidationResult.Valid
    }

    private val customerDao = database.customerDao()
    private val advanceDao = database.customerAdvanceDao()
    private val adjustmentDao = database.advanceAdjustmentDao()
    private val ledgerDao = database.customerLedgerDao()
    private val collectionDao = database.milkCollectionDao()
    private val auditDao = database.ledgerAuditDao()
    private val ownerDao = database.ownerDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeAllAdvances(): Flow<List<CustomerAdvance>> {
        return combine(
            advanceDao.observeAllAdvances(),
            customerDao.observeAllCustomersIncludingDeleted()
        ) { advances, customers ->
            val custMap = customers.associateBy { it.customerId }
            advances.map { adv ->
                val cust = custMap[adv.customerId]
                adv.toDomain(
                    customerName = cust?.customerName ?: "",
                    customerCode = cust?.customerCode ?: ""
                )
            }
        }
    }

    override fun observeAdvancesForCustomer(customerId: Long): Flow<List<CustomerAdvance>> {
        return combine(
            advanceDao.observeAdvancesForCustomer(customerId),
            customerDao.observeCustomerById(customerId)
        ) { advances, cust ->
            advances.map {
                it.toDomain(
                    customerName = cust?.customerName ?: "",
                    customerCode = cust?.customerCode ?: ""
                )
            }
        }
    }

    override fun observeAdjustmentsForCustomer(customerId: Long): Flow<List<AdvanceAdjustment>> {
        return combine(
            adjustmentDao.observeAdjustmentsForCustomer(customerId),
            ledgerDao.observeTransactionsForCustomer(customerId)
        ) { list, txs ->
            val reversedIds = txs
                .filter { it.status == LedgerTransactionStatus.REVERSED.name }
                .map { it.transactionId }
                .toSet()
            list.map { it.toDomain(reversedIds) }
        }
    }

    override fun observeAdjustmentsForAdvance(advanceId: Long): Flow<List<AdvanceAdjustment>> {
        return combine(
            adjustmentDao.observeAdjustmentsForAdvance(advanceId),
            ledgerDao.observeAllTransactions()
        ) { list, txs ->
            val reversedIds = txs
                .filter { it.status == LedgerTransactionStatus.REVERSED.name }
                .map { it.transactionId }
                .toSet()
            list.map { it.toDomain(reversedIds) }
        }
    }

    override suspend fun giveAdvance(
        customerId: Long,
        advanceDate: String,
        amount: BigDecimal,
        paymentMode: PaymentMode,
        purpose: String?,
        referenceNumber: String?,
        remarks: String?
    ): LedgerResult<CustomerAdvance> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("advance_give")) {
            return@withContext LedgerResult.Failure(LedgerError.UNAUTHORIZED_ACCESS)
        }
        val cleanDate = advanceDate.trim()
        LedgerValidation.validateTransactionDate(cleanDate)?.let {
            return@withContext LedgerResult.Failure(it)
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return@withContext LedgerResult.Failure(LedgerError.AMOUNT_MUST_BE_POSITIVE)
        }
        val scaledAmount = amount.setScale(2, RoundingMode.HALF_UP)
        val cleanPurpose = purpose?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRef = referenceNumber?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

        try {
            val result = database.withTransaction {
                val customer = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction LedgerResult.Failure(LedgerError.CUSTOMER_NOT_FOUND)
                val now = System.currentTimeMillis()
                val actor = ownerDao.getOwner()?.ownerName ?: "Dairy Owner"

                val advSyncUuid = SyncQueueEnqueuer.newSyncUuid("ADV")
                val advEntity = CustomerAdvanceEntity(
                    customerId = customerId,
                    advanceDate = cleanDate,
                    originalAmount = scaledAmount.toPlainString(),
                    remainingAmount = scaledAmount.toPlainString(),
                    purpose = cleanPurpose,
                    paymentMode = paymentMode.name,
                    referenceNumber = cleanRef,
                    status = AdvanceStatus.ACTIVE.name,
                    remarks = cleanRemarks,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = advSyncUuid
                )
                val advId = advanceDao.insert(advEntity)
                val savedAdv = advEntity.copy(advanceId = advId)
                SyncQueueEnqueuer.enqueueAdvance(database, savedAdv, "CREATE", now)

                val desc = buildString {
                    append("Advance Given (${paymentMode.name})")
                    if (cleanPurpose != null) append(" • $cleanPurpose")
                }

                val txSyncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                val txDraft = CustomerLedgerTransactionEntity(
                    customerId = customerId,
                    transactionDate = cleanDate,
                    transactionType = LedgerTransactionType.ADVANCE_GIVEN.name,
                    creditAmount = "0.00",
                    debitAmount = scaledAmount.toPlainString(),
                    description = desc,
                    sourceType = LedgerSourceType.ADVANCE.name,
                    sourceId = advId,
                    referenceNumber = cleanRef,
                    paymentMode = paymentMode.name,
                    paymentType = null,
                    status = LedgerTransactionStatus.POSTED.name,
                    reversedTransactionId = null,
                    remarks = cleanRemarks,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = txSyncUuid
                )
                val txId = ledgerDao.insert(txDraft)
                SyncQueueEnqueuer.enqueueLedgerTransaction(database, txDraft.copy(transactionId = txId), "CREATE", now)

                auditDao.insert(
                    LedgerAuditEntity(
                        customerId = customerId,
                        transactionId = txId,
                        advanceId = advId,
                        action = "ADVANCE_GIVEN",
                        actorName = actor,
                        oldValue = null,
                        newValue = "₹${scaledAmount.toPlainString()} (${paymentMode.name})",
                        remarks = cleanRemarks ?: cleanPurpose,
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "ADVANCE_GIVEN",
                        description = "Advance given (${customer.customerCode}): ₹${scaledAmount.toPlainString()}",
                        createdAt = now,
                        customerId = customerId
                    )
                )
                val auditEntry = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.ADVANCE,
                    action = AuditActionType.ADVANCE_CREATED,
                    recordId = "ADVANCE_$advId",
                    recordTitle = "${customer.customerName} (${customer.customerCode})",
                    previousValue = null,
                    newValue = AuditRecorder.snapshotJson(
                        mapOf(
                            "amount" to scaledAmount.toPlainString(),
                            "date" to cleanDate,
                            "paymentMode" to paymentMode.name,
                            "purpose" to cleanPurpose
                        )
                    ),
                    diffSummary = "Advance ₹${scaledAmount.toPlainString()} (${paymentMode.name}) on $cleanDate",
                    reasonOrRemark = cleanRemarks ?: cleanPurpose,
                    customerId = customerId,
                    customerCodeSnapshot = customer.customerCode,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
                markLocalUpdateLocked(now)
                LedgerResult.Success(savedAdv.toDomain(customer.customerName, customer.customerCode))
            }
            if (result is LedgerResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            LedgerResult.Failure(LedgerError.DATABASE_ERROR)
        }
    }

    override suspend fun adjustAdvance(
        advanceId: Long,
        adjustmentDate: String,
        amount: BigDecimal,
        remarks: String?,
        confirmOverPayable: Boolean
    ): LedgerResult<AdvanceAdjustment> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("advance_adjust")) {
            return@withContext LedgerResult.Failure(LedgerError.UNAUTHORIZED_ACCESS)
        }
        val cleanDate = adjustmentDate.trim()
        LedgerValidation.validateTransactionDate(cleanDate)?.let {
            return@withContext LedgerResult.Failure(it)
        }
        val scaledAmount = amount.setScale(2, RoundingMode.HALF_UP)
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

        try {
            val result = database.withTransaction {
                val advEntity = advanceDao.getById(advanceId)
                    ?: return@withTransaction LedgerResult.Failure(LedgerError.ADVANCE_NOT_FOUND)
                val customer = customerDao.getCustomerById(advEntity.customerId)
                    ?: return@withTransaction LedgerResult.Failure(LedgerError.CUSTOMER_NOT_FOUND)
                val customerDomain = customer.toLedgerCustomerDomain()
                val advanceDomain = advEntity.toDomain(customer.customerName, customer.customerCode)

                val allTx = ledgerDao.getTransactionsForCustomer(advEntity.customerId).map { it.toDomain() }
                val allAdv = advanceDao.observeAdvancesForCustomer(advEntity.customerId).first()
                    .map { it.toDomain(customer.customerName, customer.customerCode) }
                val allColl = collectionDao.observeCollectionsForCustomer(advEntity.customerId).first()
                    .map { it.toLedgerCollectionDomain() }
                val summary = LedgerValidation.computeFinancialSummary(customerDomain, allTx, allAdv, allColl)

                val err = LedgerValidation.validateAdvanceAdjustment(
                    advance = advanceDomain,
                    requestedAmount = scaledAmount,
                    outstandingPayable = summary.outstandingPayableBalance,
                    allowOverPayableAdjustment = confirmOverPayable
                )
                if (err != null) {
                    return@withTransaction LedgerResult.Failure(err)
                }

                val now = System.currentTimeMillis()
                val actor = ownerDao.getOwner()?.ownerName ?: "Dairy Owner"

                val txSyncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                val txEntity = CustomerLedgerTransactionEntity(
                    customerId = advEntity.customerId,
                    transactionDate = cleanDate,
                    transactionType = LedgerTransactionType.ADVANCE_ADJUSTMENT.name,
                    creditAmount = "0.00",
                    debitAmount = scaledAmount.toPlainString(),
                    description = "Advance Adjusted (Adv #$advanceId)",
                    sourceType = null,
                    sourceId = null,
                    referenceNumber = advEntity.referenceNumber,
                    paymentMode = null,
                    paymentType = null,
                    status = LedgerTransactionStatus.POSTED.name,
                    reversedTransactionId = null,
                    remarks = cleanRemarks,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = txSyncUuid
                )
                val txId = ledgerDao.insert(txEntity)

                val adjEntity = AdvanceAdjustmentEntity(
                    advanceId = advanceId,
                    customerId = advEntity.customerId,
                    adjustmentDate = cleanDate,
                    adjustmentAmount = scaledAmount.toPlainString(),
                    adjustmentKind = AdvanceAdjustmentKind.BILL_ADJUSTMENT.name,
                    targetTransactionId = txId,
                    remarks = cleanRemarks,
                    createdAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("ADJ")
                )
                val adjId = adjustmentDao.insert(adjEntity)
                val savedAdj = adjEntity.copy(adjustmentId = adjId)
                SyncQueueEnqueuer.enqueueAdvanceAdjustment(database, savedAdj, "CREATE", now)

                val savedTx = txEntity.copy(
                    transactionId = txId,
                    sourceType = LedgerSourceType.ADVANCE_ADJUSTMENT.name,
                    sourceId = adjId
                )
                ledgerDao.update(savedTx)
                SyncQueueEnqueuer.enqueueLedgerTransaction(database, savedTx, "CREATE", now)

                val newRemaining = advanceDomain.remainingAmount
                    .subtract(scaledAmount)
                    .setScale(2, RoundingMode.HALF_UP)
                val newStatus = LedgerValidation.resolveAdvanceStatus(
                    originalAmount = advanceDomain.originalAmount,
                    remainingAmount = newRemaining,
                    currentlyClosed = false
                )
                val updatedAdv = advEntity.copy(
                    remainingAmount = newRemaining.toPlainString(),
                    status = newStatus.name,
                    updatedAt = now,
                    recordVersion = advEntity.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = advEntity.syncUuid.ifBlank { "ADV_${advEntity.advanceId}" }
                )
                advanceDao.update(updatedAdv)
                SyncQueueEnqueuer.enqueueAdvance(database, updatedAdv, "UPDATE", now)

                auditDao.insert(
                    LedgerAuditEntity(
                        customerId = advEntity.customerId,
                        transactionId = txId,
                        advanceId = advanceId,
                        action = "ADVANCE_ADJUSTED",
                        actorName = actor,
                        oldValue = "Rem ₹${advanceDomain.remainingAmount.toPlainString()} (${advanceDomain.status.name})",
                        newValue = "Adjusted ₹${scaledAmount.toPlainString()} | Rem ₹${newRemaining.toPlainString()} (${newStatus.name})",
                        remarks = cleanRemarks,
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "ADVANCE_ADJUSTED",
                        description = "Advance adjusted (${customer.customerCode}): ₹${scaledAmount.toPlainString()}",
                        createdAt = now,
                        customerId = advEntity.customerId
                    )
                )
                val auditEntry = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.ADVANCE,
                    action = AuditActionType.ADVANCE_ADJUSTED,
                    recordId = "ADVANCE_$advanceId",
                    recordTitle = "${customer.customerName} (${customer.customerCode})",
                    previousValue = "remaining: ₹${advanceDomain.remainingAmount.toPlainString()} (${advanceDomain.status.name})",
                    newValue = "remaining: ₹${newRemaining.toPlainString()} (${newStatus.name})",
                    diffSummary = "Adjusted ₹${scaledAmount.toPlainString()} on $cleanDate",
                    reasonOrRemark = cleanRemarks,
                    customerId = advEntity.customerId,
                    customerCodeSnapshot = customer.customerCode,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
                markLocalUpdateLocked(now)
                LedgerResult.Success(savedAdj.toDomain())
            }
            if (result is LedgerResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            LedgerResult.Failure(LedgerError.DATABASE_ERROR)
        }
    }

    override suspend fun closeAdvance(
        advanceId: Long,
        remarks: String?
    ): LedgerResult<CustomerAdvance> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("advance_close")) {
            return@withContext LedgerResult.Failure(LedgerError.UNAUTHORIZED_ACCESS)
        }
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }
        try {
            val result = database.withTransaction {
                val adv = advanceDao.getById(advanceId)
                    ?: return@withTransaction LedgerResult.Failure(LedgerError.ADVANCE_NOT_FOUND)
                if (adv.status == AdvanceStatus.CLOSED.name) {
                    return@withTransaction LedgerResult.Failure(LedgerError.ADVANCE_ALREADY_CLOSED)
                }
                val now = System.currentTimeMillis()
                val actor = ownerDao.getOwner()?.ownerName ?: "Dairy Owner"
                val mergedRemarks = listOfNotNull(adv.remarks, cleanRemarks?.let { "Closed: $it" })
                    .joinToString(" | ")
                    .takeIf { it.isNotBlank() }

                val updated = adv.copy(
                    status = AdvanceStatus.CLOSED.name,
                    remarks = mergedRemarks,
                    updatedAt = now,
                    recordVersion = adv.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = adv.syncUuid.ifBlank { "ADV_${adv.advanceId}" }
                )
                advanceDao.update(updated)
                SyncQueueEnqueuer.enqueueAdvance(database, updated, "UPDATE", now)

                auditDao.insert(
                    LedgerAuditEntity(
                        customerId = adv.customerId,
                        advanceId = advanceId,
                        action = "ADVANCE_CLOSED",
                        actorName = actor,
                        oldValue = "${adv.status} | Rem ₹${adv.remainingAmount}",
                        newValue = AdvanceStatus.CLOSED.name,
                        remarks = cleanRemarks,
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "ADVANCE_CLOSED",
                        description = "Advance #$advanceId closed",
                        createdAt = now,
                        customerId = adv.customerId
                    )
                )
                val customer = customerDao.getCustomerById(adv.customerId)
                val auditEntry = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.ADVANCE,
                    action = AuditActionType.ADVANCE_ADJUSTED,
                    recordId = "ADVANCE_$advanceId",
                    recordTitle = customer?.let { "${it.customerName} (${it.customerCode})" } ?: "Advance #$advanceId",
                    previousValue = "status: ${adv.status}, remaining: ₹${adv.remainingAmount}",
                    newValue = "status: ${AdvanceStatus.CLOSED.name}",
                    diffSummary = "status: ${adv.status} -> CLOSED",
                    reasonOrRemark = cleanRemarks,
                    customerId = adv.customerId,
                    customerCodeSnapshot = customer?.customerCode,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
                markLocalUpdateLocked(now)
                LedgerResult.Success(
                    updated.toDomain(
                        customerName = customer?.customerName ?: "",
                        customerCode = customer?.customerCode ?: ""
                    )
                )
            }
            if (result is LedgerResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            LedgerResult.Failure(LedgerError.DATABASE_ERROR)
        }
    }

    private suspend fun markLocalUpdateLocked(now: Long) {
        settingsDao.getSettings()?.let { settings ->
            settingsDao.upsertSettings(
                settings.copy(lastLocalBackupAt = now, updatedAt = now)
            )
        }
    }
}
