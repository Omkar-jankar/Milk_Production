package com.omkar.dairy.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.AdvanceAdjustmentEntity
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.LedgerAuditEntity
import com.omkar.dairy.data.entity.ReceiptEntity
import com.omkar.dairy.data.entity.ReceiptSequenceEntity
import com.omkar.dairy.data.entity.SalarySlipEntity
import com.omkar.dairy.data.entity.TenDayBillEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.receipt.CustomerCloudSlipService
import com.omkar.dairy.data.receipt.FeedPdfGenerator
import com.omkar.dairy.data.receipt.PdfGenerator
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AdvanceAdjustmentKind
import com.omkar.dairy.domain.model.AdvanceDeductionMode
import com.omkar.dairy.domain.model.AdvanceStatus
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.CloudSlipSaveOutcome
import com.omkar.dairy.domain.model.CloudSlipType
import com.omkar.dairy.domain.model.CustomerCloudSlipMetadata
import com.omkar.dairy.domain.model.TenDayBillPreview
import com.omkar.dairy.domain.model.TenDayBillRecord
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerSalarySlip
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReceiptError
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.ReceiptStatus
import com.omkar.dairy.domain.model.ReceiptType
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.model.ShareMessageDraft
import com.omkar.dairy.domain.model.TenDayDailyMilkRow
import com.omkar.dairy.domain.model.TenDayDeductionKind
import com.omkar.dairy.domain.model.TenDayDeductionRow
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import com.omkar.dairy.domain.model.TenDaySessionMetrics
import com.omkar.dairy.domain.model.TenDayTotals
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.repository.ReceiptRepository
import com.omkar.dairy.domain.usecase.LedgerValidation
import com.omkar.dairy.domain.usecase.MessageTemplateProvider
import com.omkar.dairy.utils.ConnectivityMonitor
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar
import java.util.Locale

class ReceiptRepositoryImpl(
    private val context: Context,
    private val database: OmkarDairyDatabase,
    private val connectivityMonitor: ConnectivityMonitor? = null,
    private val cloudSlipService: CustomerCloudSlipService = CustomerCloudSlipService(
        context = context.applicationContext,
        database = database,
        connectivityMonitor = connectivityMonitor
    ),
    private val sessionPreferences: SessionPreferences? = null
) : ReceiptRepository {

    private val appContext = context.applicationContext
    private val pdfGenerator by lazy { PdfGenerator(appContext) }
    private val feedPdfGenerator by lazy { FeedPdfGenerator(appContext) }

    private val receiptDao = database.receiptDao()
    private val sequenceDao = database.receiptSequenceDao()
    private val salarySlipDao = database.salarySlipDao()
    private val customerDao = database.customerDao()
    private val collectionDao = database.milkCollectionDao()
    private val ledgerDao = database.customerLedgerDao()
    private val advanceDao = database.customerAdvanceDao()
    private val adjustmentDao = database.advanceAdjustmentDao()
    private val settingsDao = database.appSettingsDao()
    private val tenDayBillDao = database.tenDayBillDao()
    private val feedDao = database.animalFeedDao()
    private val legacyFeedDao = database.animalFeedSaleDao()
    private val dairyProfileDao = database.dairyProfileDao()
    private val ownerDao = database.ownerDao()
    private val auditDao = database.ledgerAuditDao()
    private val activityDao = database.applicationActivityDao()
    private val ledgerRepository by lazy { CustomerLedgerRepositoryImpl(database, appContext) }

    override fun observeReceipts(): Flow<List<ReceiptRecord>> {
        return combine(
            receiptDao.observeAllReceipts(),
            customerDao.observeAllCustomersIncludingDeleted()
        ) { receipts, customers ->
            val customerById = customers.associateBy { it.customerId }
            receipts.map { entity ->
                val cust = customerById[entity.customerId]
                entity.toDomain(
                    customerCode = cust?.customerCode ?: "",
                    customerName = cust?.customerName ?: "",
                    customerMobile = cust?.mobileNumber ?: ""
                )
            }
        }
    }

    override fun observeReceiptsForCustomer(customerId: Long): Flow<List<ReceiptRecord>> {
        return combine(
            receiptDao.observeReceiptsForCustomer(customerId),
            customerDao.observeCustomerById(customerId)
        ) { receipts, cust ->
            receipts.map { entity ->
                entity.toDomain(
                    customerCode = cust?.customerCode ?: "",
                    customerName = cust?.customerName ?: "",
                    customerMobile = cust?.mobileNumber ?: ""
                )
            }
        }
    }

    override fun observeReceiptById(receiptId: Long): Flow<ReceiptRecord?> {
        return combine(
            receiptDao.observeById(receiptId),
            customerDao.observeAllCustomersIncludingDeleted()
        ) { entity, customers ->
            entity ?: return@combine null
            val cust = customers.firstOrNull { it.customerId == entity.customerId }
            entity.toDomain(
                customerCode = cust?.customerCode ?: "",
                customerName = cust?.customerName ?: "",
                customerMobile = cust?.mobileNumber ?: ""
            )
        }
    }

    override suspend fun getMonthlyStatementData(
        customerId: Long,
        month: Int,
        year: Int
    ): MonthlyCustomerStatementData? = withContext(Dispatchers.IO) {
        if (month !in 1..12 || year !in 2000..2100) return@withContext null

        val custEntity = customerDao.getCustomerById(customerId) ?: return@withContext null
        val customer = custEntity.toLedgerCustomerDomain()

        val cal = Calendar.getInstance(Locale.US).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val startDate = String.format(Locale.US, "%04d-%02d-01", year, month)
        val endDate = String.format(Locale.US, "%04d-%02d-%02d", year, month, maxDay)

        val allColl = collectionDao.observeCollectionsForCustomer(customerId).first()
            .map { it.toLedgerCollectionDomain() }
        val monthColl = allColl.filter { it.collectionDate in startDate..endDate }

        var morningCowCount = 0
        var morningCowLiters = 0.0
        var morningCowConfirmedAmount = LedgerValidation.ZERO
        var eveningCowCount = 0
        var eveningCowLiters = 0.0
        var eveningCowConfirmedAmount = LedgerValidation.ZERO
        var morningBuffaloCount = 0
        var morningBuffaloLiters = 0.0
        var morningBuffaloConfirmedAmount = LedgerValidation.ZERO
        var eveningBuffaloCount = 0
        var eveningBuffaloLiters = 0.0
        var eveningBuffaloConfirmedAmount = LedgerValidation.ZERO

        var totalCowLiters = 0.0
        var totalBuffaloLiters = 0.0
        var totalConfirmedMilkAmount = LedgerValidation.ZERO
        var pendingRateCount = 0
        var pendingRateLiters = 0.0
        var pendingRateAmount = LedgerValidation.ZERO

        for (c in monthColl) {
            val isConfirmed = c.rateStatus == RateStatus.CALCULATED && c.totalAmount != null
            val confirmedAmt = if (isConfirmed) c.totalAmount!! else LedgerValidation.ZERO
            if (isConfirmed) {
                totalConfirmedMilkAmount = totalConfirmedMilkAmount.add(confirmedAmt)
            } else {
                pendingRateCount++
                pendingRateLiters += c.liters
                c.totalAmount?.let { pendingRateAmount = pendingRateAmount.add(it) }
            }

            when (c.milkType) {
                MilkType.COW, MilkType.BOTH -> {
                    totalCowLiters += c.liters
                    if (c.session == CollectionSession.MORNING) {
                        morningCowCount++
                        morningCowLiters += c.liters
                        morningCowConfirmedAmount = morningCowConfirmedAmount.add(confirmedAmt)
                    } else {
                        eveningCowCount++
                        eveningCowLiters += c.liters
                        eveningCowConfirmedAmount = eveningCowConfirmedAmount.add(confirmedAmt)
                    }
                }

                MilkType.BUFFALO -> {
                    totalBuffaloLiters += c.liters
                    if (c.session == CollectionSession.MORNING) {
                        morningBuffaloCount++
                        morningBuffaloLiters += c.liters
                        morningBuffaloConfirmedAmount = morningBuffaloConfirmedAmount.add(confirmedAmt)
                    } else {
                        eveningBuffaloCount++
                        eveningBuffaloLiters += c.liters
                        eveningBuffaloConfirmedAmount = eveningBuffaloConfirmedAmount.add(confirmedAmt)
                    }
                }
            }
        }

        val allTx = ledgerDao.getTransactionsForCustomer(customerId).map { it.toDomain() }
        val allAdv = advanceDao.observeAdvancesForCustomer(customerId).first()
            .map { it.toDomain(customer.customerName, customer.customerCode) }

        val fullSummary = LedgerValidation.computeFinancialSummary(customer, allTx, allAdv, allColl)
        val runningAll = LedgerValidation.computeRunningBalances(allTx)
        val openingPayableBalance = runningAll
            .lastOrNull { it.transaction.transactionDate < startDate }
            ?.runningPayableBalance ?: LedgerValidation.ZERO

        val monthTxRows = runningAll.filter { it.transaction.transactionDate in startDate..endDate }
        val closingPayable = monthTxRows.lastOrNull()?.runningPayableBalance ?: openingPayableBalance

        var totalPaymentsInMonth = LedgerValidation.ZERO
        var totalAdvanceAdjustedInMonth = LedgerValidation.ZERO
        var totalAdvanceReturnedInMonth = LedgerValidation.ZERO

        for (row in monthTxRows) {
            val tx = row.transaction
            if (tx.status == LedgerTransactionStatus.REVERSED) continue
            when (tx.transactionType) {
                LedgerTransactionType.PAYMENT -> {
                    totalPaymentsInMonth = totalPaymentsInMonth.add(tx.debitAmount)
                }

                LedgerTransactionType.ADVANCE_ADJUSTMENT -> {
                    totalAdvanceAdjustedInMonth = totalAdvanceAdjustedInMonth.add(tx.debitAmount)
                }

                LedgerTransactionType.ADVANCE_REPAYMENT -> {
                    totalAdvanceReturnedInMonth = totalAdvanceReturnedInMonth.add(tx.creditAmount)
                }

                else -> Unit
            }
        }

        val reversedAdvIds = allTx.filter {
            it.transactionType == LedgerTransactionType.ADVANCE_GIVEN &&
                it.status == LedgerTransactionStatus.REVERSED &&
                it.sourceId != null
        }.mapNotNull { it.sourceId }.toSet()

        val totalAdvanceGivenInMonth = allAdv
            .filter { it.advanceDate in startDate..endDate && it.advanceId !in reversedAdvIds }
            .fold(LedgerValidation.ZERO) { acc, adv -> acc.add(adv.originalAmount) }
            .setScale(2, RoundingMode.HALF_UP)

        val dairyProfile = dairyProfileDao.getDairyProfile()?.toDomain()

        MonthlyCustomerStatementData(
            dairyProfile = dairyProfile,
            customer = customer,
            month = month,
            year = year,
            startDate = startDate,
            endDate = endDate,
            morningCowCount = morningCowCount,
            morningCowLiters = morningCowLiters,
            morningCowConfirmedAmount = morningCowConfirmedAmount.setScale(2, RoundingMode.HALF_UP),
            eveningCowCount = eveningCowCount,
            eveningCowLiters = eveningCowLiters,
            eveningCowConfirmedAmount = eveningCowConfirmedAmount.setScale(2, RoundingMode.HALF_UP),
            morningBuffaloCount = morningBuffaloCount,
            morningBuffaloLiters = morningBuffaloLiters,
            morningBuffaloConfirmedAmount = morningBuffaloConfirmedAmount.setScale(2, RoundingMode.HALF_UP),
            eveningBuffaloCount = eveningBuffaloCount,
            eveningBuffaloLiters = eveningBuffaloLiters,
            eveningBuffaloConfirmedAmount = eveningBuffaloConfirmedAmount.setScale(2, RoundingMode.HALF_UP),
            totalCowLiters = totalCowLiters,
            totalBuffaloLiters = totalBuffaloLiters,
            totalMilkLiters = totalCowLiters + totalBuffaloLiters,
            totalConfirmedMilkAmount = totalConfirmedMilkAmount.setScale(2, RoundingMode.HALF_UP),
            pendingRateCount = pendingRateCount,
            pendingRateLiters = pendingRateLiters,
            pendingRateAmount = pendingRateAmount.setScale(2, RoundingMode.HALF_UP),
            totalPaymentsInMonth = totalPaymentsInMonth.setScale(2, RoundingMode.HALF_UP),
            totalAdvanceGivenInMonth = totalAdvanceGivenInMonth,
            totalAdvanceAdjustedInMonth = totalAdvanceAdjustedInMonth.setScale(2, RoundingMode.HALF_UP),
            totalAdvanceReturnedInMonth = totalAdvanceReturnedInMonth.setScale(2, RoundingMode.HALF_UP),
            openingPayableBalance = openingPayableBalance,
            closingOutstandingPayable = closingPayable,
            remainingAdvanceBalance = fullSummary.remainingAdvanceBalance,
            collections = monthColl,
            transactions = monthTxRows,
            generatedAtMillis = System.currentTimeMillis()
        )
    }

    override suspend fun getTenDayMilkSlipData(
        customerId: Long,
        startDate: String,
        endDate: String
    ): TenDayMilkSlipData? = withContext(Dispatchers.IO) {
        if (!DateTimeFormatterUtil.isValidIsoDate(startDate) ||
            !DateTimeFormatterUtil.isValidIsoDate(endDate) ||
            startDate > endDate
        ) {
            return@withContext null
        }

        val custEntity = customerDao.getCustomerById(customerId) ?: return@withContext null
        val customer = custEntity.toLedgerCustomerDomain()

        val allColl = collectionDao.observeCollectionsForCustomer(customerId).first()
            .map { it.toLedgerCollectionDomain() }
        val periodColl = allColl
            .filter { it.collectionDate in startDate..endDate }
            .sortedWith(
                compareBy<com.omkar.dairy.domain.model.MilkCollection> { it.collectionDate }
                    .thenBy { it.milkType.name }
                    .thenBy { it.session.name }
            )

        val dailyRows = buildDailyRowsFor(periodColl)
        val totals = buildTotalsFor(periodColl)

        val cowCollections = periodColl.filter { it.milkType == MilkType.COW }
        val buffaloCollections = periodColl.filter { it.milkType == MilkType.BUFFALO }
        val cowDailyRows = buildDailyRowsFor(cowCollections)
        val cowTotals = if (cowCollections.isEmpty()) null else buildTotalsFor(cowCollections)
        val buffaloDailyRows = buildDailyRowsFor(buffaloCollections)
        val buffaloTotals = if (buffaloCollections.isEmpty()) null else buildTotalsFor(buffaloCollections)

        val pendingRateCount = periodColl.count {
            it.rateStatus != RateStatus.CALCULATED || it.totalAmount == null
        }

        val allTx = ledgerDao.getTransactionsForCustomer(customerId).map { it.toDomain() }
        val allAdv = advanceDao.observeAdvancesForCustomer(customerId).first()
            .map { it.toDomain(customer.customerName, customer.customerCode) }
        val fullSummary = LedgerValidation.computeFinancialSummary(customer, allTx, allAdv, allColl)
        val runningAll = LedgerValidation.computeRunningBalances(allTx)

        val openingPayableBalance = runningAll
            .lastOrNull { it.transaction.transactionDate < startDate }
            ?.runningPayableBalance ?: LedgerValidation.ZERO
        val closingPayableBalance = runningAll
            .lastOrNull { it.transaction.transactionDate <= endDate }
            ?.runningPayableBalance ?: openingPayableBalance

        val periodTx = runningAll
            .map { it.transaction }
            .filter { it.transactionDate in startDate..endDate && it.status != LedgerTransactionStatus.REVERSED }

        var paymentsInPeriod = LedgerValidation.ZERO
        var manualDebitsInPeriod = LedgerValidation.ZERO
        var manualCreditsInPeriod = LedgerValidation.ZERO
        var feedAdjustedInPeriod = LedgerValidation.ZERO
        var advAdjustedInPeriod = LedgerValidation.ZERO
        var advReturnedInPeriod = LedgerValidation.ZERO
        val feedTransactions = mutableListOf<com.omkar.dairy.domain.model.LedgerTransaction>()

        val periodFeedDuesSourceIds = periodTx
            .filter { it.transactionType == LedgerTransactionType.ANIMAL_FEED_DUES }
            .mapNotNull { it.sourceId }
            .toSet()

        for (tx in periodTx) {
            when (tx.transactionType) {
                LedgerTransactionType.PAYMENT -> {
                    paymentsInPeriod = paymentsInPeriod.add(tx.debitAmount)
                }
                LedgerTransactionType.MANUAL_DEBIT_ADJUSTMENT -> {
                    manualDebitsInPeriod = manualDebitsInPeriod.add(tx.debitAmount)
                }
                LedgerTransactionType.MANUAL_CREDIT_ADJUSTMENT -> {
                    manualCreditsInPeriod = manualCreditsInPeriod.add(tx.creditAmount)
                }
                LedgerTransactionType.ANIMAL_FEED_DUES -> {
                    feedTransactions.add(tx)
                }
                LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT -> {
                    feedAdjustedInPeriod = feedAdjustedInPeriod.add(tx.debitAmount)
                    val sid = tx.sourceId
                    if (sid == null || sid !in periodFeedDuesSourceIds) {
                        feedTransactions.add(tx)
                    }
                }
                LedgerTransactionType.ADVANCE_ADJUSTMENT -> {
                    advAdjustedInPeriod = advAdjustedInPeriod.add(tx.debitAmount)
                }
                LedgerTransactionType.ADVANCE_REPAYMENT -> {
                    advReturnedInPeriod = advReturnedInPeriod.add(tx.creditAmount)
                }
                else -> Unit
            }
        }

        val feedDuesBeforeEnd = allTx
            .filter {
                it.status != LedgerTransactionStatus.REVERSED &&
                    it.transactionDate <= endDate &&
                    it.transactionType == LedgerTransactionType.ANIMAL_FEED_DUES
            }
            .fold(LedgerValidation.ZERO) { acc, t -> acc.add(t.debitAmount) }
        val feedAdjBeforeStart = allTx
            .filter {
                it.status != LedgerTransactionStatus.REVERSED &&
                    it.transactionDate < startDate &&
                    it.transactionType == LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT
            }
            .fold(LedgerValidation.ZERO) { acc, t -> acc.add(t.debitAmount) }
        val feedOpeningDue = feedDuesBeforeEnd.subtract(feedAdjBeforeStart).max(LedgerValidation.ZERO)
        val feedRemaining = feedOpeningDue.subtract(feedAdjustedInPeriod).max(LedgerValidation.ZERO)

        val reversedAdvIds = allTx.filter {
            it.transactionType == LedgerTransactionType.ADVANCE_GIVEN &&
                it.status == LedgerTransactionStatus.REVERSED &&
                it.sourceId != null
        }.mapNotNull { it.sourceId }.toSet()

        val advGivenInPeriod = allAdv
            .filter { it.advanceDate in startDate..endDate && it.advanceId !in reversedAdvIds }
            .fold(LedgerValidation.ZERO) { acc, adv -> acc.add(adv.originalAmount) }
            .setScale(2, RoundingMode.HALF_UP)
        val advBeforeStart = runningAll
            .lastOrNull { it.transaction.transactionDate < startDate }
            ?.runningAdvanceBalance ?: LedgerValidation.ZERO
        val advDeducted = advAdjustedInPeriod.add(advReturnedInPeriod).setScale(2, RoundingMode.HALF_UP)
        val advRemainingAtEnd = runningAll
            .lastOrNull { it.transaction.transactionDate <= endDate }
            ?.runningAdvanceBalance ?: fullSummary.remainingAdvanceBalance

        val paymentsOtherDeducted = paymentsInPeriod.add(manualDebitsInPeriod).setScale(2, RoundingMode.HALF_UP)
        val totalDeductions = paymentsOtherDeducted
            .add(feedAdjustedInPeriod)
            .add(advAdjustedInPeriod)
            .setScale(2, RoundingMode.HALF_UP)

        val periodMilkAmount = totals.combinedAmount.setScale(2, RoundingMode.HALF_UP)
        val periodNetPayable = periodMilkAmount.subtract(totalDeductions).setScale(2, RoundingMode.HALF_UP)

        val deductionRows = listOf(
            TenDayDeductionRow(
                kind = TenDayDeductionKind.PAYMENTS_OTHER,
                previousBalance = openingPayableBalance.setScale(2, RoundingMode.HALF_UP),
                deducted = paymentsOtherDeducted,
                remainingBalance = closingPayableBalance.setScale(2, RoundingMode.HALF_UP),
                currentAdditions = manualCreditsInPeriod.setScale(2, RoundingMode.HALF_UP)
            ),
            TenDayDeductionRow(
                kind = TenDayDeductionKind.FEED,
                previousBalance = feedOpeningDue.setScale(2, RoundingMode.HALF_UP),
                deducted = feedAdjustedInPeriod.setScale(2, RoundingMode.HALF_UP),
                remainingBalance = feedRemaining.setScale(2, RoundingMode.HALF_UP),
                currentAdditions = LedgerValidation.ZERO
            ),
            TenDayDeductionRow(
                kind = TenDayDeductionKind.ADVANCE,
                previousBalance = advBeforeStart.setScale(2, RoundingMode.HALF_UP),
                deducted = advDeducted,
                remainingBalance = advRemainingAtEnd.setScale(2, RoundingMode.HALF_UP),
                currentAdditions = advGivenInPeriod
            )
        )

        val existingReceipt = receiptDao.observeReceiptsForCustomer(customerId).first()
            .firstOrNull {
                it.periodStartDate == startDate &&
                    it.periodEndDate == endDate &&
                    it.fileName.startsWith("TenDaySlip_")
            }
        val billNo = existingReceipt?.receiptNumber
            ?: "${customer.customerCode}-${endDate.replace("-", "").takeLast(4)}"

        val dairyProfile = dairyProfileDao.getDairyProfile()?.toDomain()
        val latestFinalized = tenDayBillDao.getLatestFinalizedBill(customerId, startDate, endDate)?.toDomain()
        val billPreview = buildTenDayBillPreviewInternal(customerId, startDate, endDate)

        TenDayMilkSlipData(
            billNumber = latestFinalized?.billNumber ?: billNo,
            dairyProfile = dairyProfile,
            customer = customer,
            startDate = startDate,
            endDate = endDate,
            dailyRows = dailyRows,
            totals = totals,
            pendingRateCount = pendingRateCount,
            feedTransactions = feedTransactions,
            deductionRows = deductionRows,
            openingPayableBalance = openingPayableBalance.setScale(2, RoundingMode.HALF_UP),
            periodMilkAmount = periodMilkAmount,
            totalDeductions = totalDeductions,
            periodNetPayable = latestFinalized?.finalPayable ?: periodNetPayable,
            closingOutstandingPayable = closingPayableBalance.setScale(2, RoundingMode.HALF_UP),
            remainingAdvanceBalance = latestFinalized?.remainingAdvanceBalance
                ?: fullSummary.remainingAdvanceBalance.setScale(2, RoundingMode.HALF_UP),
            generatedAtMillis = System.currentTimeMillis(),
            cowDailyRows = cowDailyRows,
            cowTotals = cowTotals,
            buffaloDailyRows = buffaloDailyRows,
            buffaloTotals = buffaloTotals,
            finalizedBill = latestFinalized,
            billPreview = billPreview
        )
    }

    override suspend fun getTenDayBillPreview(
        customerId: Long,
        startDate: String,
        endDate: String
    ): TenDayBillPreview? = withContext(Dispatchers.IO) {
        buildTenDayBillPreviewInternal(customerId, startDate, endDate)
    }

    private suspend fun buildTenDayBillPreviewInternal(
        customerId: Long,
        startDate: String,
        endDate: String
    ): TenDayBillPreview? {
        if (!DateTimeFormatterUtil.isValidIsoDate(startDate) ||
            !DateTimeFormatterUtil.isValidIsoDate(endDate) ||
            startDate > endDate
        ) return null
        val custEntity = customerDao.getCustomerById(customerId) ?: return null
        val customer = custEntity.toLedgerCustomerDomain()

        val allColl = collectionDao.observeCollectionsForCustomer(customerId).first()
            .map { it.toLedgerCollectionDomain() }
        val periodColl = allColl.filter {
            !it.isDeleted && !it.isReversed && it.collectionDate in startDate..endDate
        }
        val milkAmount = buildTotalsFor(periodColl).combinedAmount.setScale(2, RoundingMode.HALF_UP)

        val allTx = ledgerDao.getTransactionsForCustomer(customerId)
        val allAdv = advanceDao.observeAdvancesForCustomer(customerId).first()
        val existingBill = tenDayBillDao.getLatestFinalizedBill(customerId, startDate, endDate)

        val reversedAdvIds = allTx.filter {
            it.transactionType == LedgerTransactionType.ADVANCE_GIVEN.name &&
                it.status == LedgerTransactionStatus.REVERSED.name &&
                it.sourceId != null
        }.mapNotNull { it.sourceId }.toSet()

        val openingAdvanceBalance = allAdv
            .filter { it.advanceDate <= endDate && it.advanceId !in reversedAdvIds }
            .fold(LedgerValidation.ZERO) { acc, a ->
                acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(a.originalAmount) ?: LedgerValidation.ZERO)
            }
            .setScale(2, RoundingMode.HALF_UP)

        val existingBillAdvTxId = existingBill?.linkedAdvanceTxId
        // FIX 3: Historical breakdown counts ONLY non-reversed advance deductions/repayments dated <= endDate.
        val previousAdvanceDeductions = allTx
            .filter {
                it.status != LedgerTransactionStatus.REVERSED.name &&
                    it.transactionDate <= endDate &&
                    it.transactionId != existingBillAdvTxId &&
                    (it.transactionType == LedgerTransactionType.ADVANCE_ADJUSTMENT.name ||
                        it.transactionType == LedgerTransactionType.ADVANCE_REPAYMENT.name)
            }
            .fold(LedgerValidation.ZERO) { acc, tx ->
                if (tx.transactionType == LedgerTransactionType.ADVANCE_ADJUSTMENT.name) {
                    acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(tx.debitAmount) ?: LedgerValidation.ZERO)
                } else {
                    acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(tx.creditAmount) ?: LedgerValidation.ZERO)
                }
            }
            .setScale(2, RoundingMode.HALF_UP)

        val remainingAdvanceBeforeBill = openingAdvanceBalance
            .subtract(previousAdvanceDeductions)
            .max(LedgerValidation.ZERO)
            .setScale(2, RoundingMode.HALF_UP)

        // Separate live outstanding balance across ALL dates so regenerating an older bill after later
        // repayments can never deduct more than what is actually still outstanding today.
        val currentTotalValidAdvances = allAdv
            .filter { it.advanceId !in reversedAdvIds }
            .fold(LedgerValidation.ZERO) { acc, a ->
                acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(a.originalAmount) ?: LedgerValidation.ZERO)
            }
            .setScale(2, RoundingMode.HALF_UP)
        val currentAllDeductions = allTx
            .filter {
                it.status != LedgerTransactionStatus.REVERSED.name &&
                    it.transactionId != existingBillAdvTxId &&
                    (it.transactionType == LedgerTransactionType.ADVANCE_ADJUSTMENT.name ||
                        it.transactionType == LedgerTransactionType.ADVANCE_REPAYMENT.name)
            }
            .fold(LedgerValidation.ZERO) { acc, tx ->
                if (tx.transactionType == LedgerTransactionType.ADVANCE_ADJUSTMENT.name) {
                    acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(tx.debitAmount) ?: LedgerValidation.ZERO)
                } else {
                    acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(tx.creditAmount) ?: LedgerValidation.ZERO)
                }
            }
            .setScale(2, RoundingMode.HALF_UP)
        val currentAvailableAdvance = currentTotalValidAdvances
            .subtract(currentAllDeductions)
            .max(LedgerValidation.ZERO)
            .setScale(2, RoundingMode.HALF_UP)
        val maxDeductibleAdvance = remainingAdvanceBeforeBill.min(currentAvailableAdvance)

        val settings = settingsDao.getSettings()
        val configuredMode = AdvanceDeductionMode.fromCode(settings?.advanceDeductionMode)
        val configuredFixed = (CollectionMoneyCalculator.parseBigDecimalOrNull(settings?.fixedAdvanceDeductionAmount)
            ?: LedgerValidation.ZERO).max(LedgerValidation.ZERO).setScale(2, RoundingMode.HALF_UP)

        val defaultAdvanceDeduction = computeDefaultAdvanceDeduction(
            mode = configuredMode,
            remainingAdvance = maxDeductibleAdvance,
            milkAmount = milkAmount,
            fixedAmount = configuredFixed
        )

        val existingBillFeedTxId = existingBill?.linkedFeedAdjTxId
        val periodTx = allTx.filter {
            it.transactionDate in startDate..endDate &&
                it.status != LedgerTransactionStatus.REVERSED.name
        }

        // Default feed deduction = bill-deducted feed sales already in the period (never CASH_PAID, never bill override tx).
        val defaultFeedDeduction = periodTx
            .filter {
                it.transactionType == LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT.name &&
                    it.sourceType != SOURCE_TEN_DAY_BILL_FEED_ADJ &&
                    it.transactionId != existingBillFeedTxId
            }
            .fold(LedgerValidation.ZERO) { acc, t ->
                acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(t.debitAmount) ?: LedgerValidation.ZERO)
            }
            .setScale(2, RoundingMode.HALF_UP)

        val feedOrders = feedDao.observeOrdersForCustomer(customerId).first()
        val cashPaidFeedExcluded = feedOrders
            .filter {
                !it.isDeleted &&
                    it.status == "COMPLETED" &&
                    it.saleDate in startDate..endDate &&
                    it.settlementMode == "CASH_PAID"
            }
            .fold(LedgerValidation.ZERO) { acc, o ->
                acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(o.totalAmount) ?: LedgerValidation.ZERO)
            }
            .setScale(2, RoundingMode.HALF_UP)

        val feedDuesTotal = allTx
            .filter {
                it.status != LedgerTransactionStatus.REVERSED.name &&
                    it.transactionDate <= endDate &&
                    it.transactionType == LedgerTransactionType.ANIMAL_FEED_DUES.name
            }
            .fold(LedgerValidation.ZERO) { acc, t ->
                acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(t.debitAmount) ?: LedgerValidation.ZERO)
            }
        val feedAdjOutsideOverride = allTx
            .filter {
                it.status != LedgerTransactionStatus.REVERSED.name &&
                    it.transactionDate <= endDate &&
                    it.transactionType == LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT.name &&
                    it.transactionId != existingBillFeedTxId
            }
            .fold(LedgerValidation.ZERO) { acc, t ->
                val d = CollectionMoneyCalculator.parseBigDecimalOrNull(t.debitAmount) ?: LedgerValidation.ZERO
                val c = CollectionMoneyCalculator.parseBigDecimalOrNull(t.creditAmount) ?: LedgerValidation.ZERO
                acc.add(d).subtract(c)
            }
        val extraUnpaidFeedDues = feedDuesTotal.subtract(feedAdjOutsideOverride).max(LedgerValidation.ZERO)
        val maxAllowedFeedDeduction = defaultFeedDeduction.add(extraUnpaidFeedDues).setScale(2, RoundingMode.HALF_UP)

        var payments = LedgerValidation.ZERO
        var manualDebits = LedgerValidation.ZERO
        var manualCredits = LedgerValidation.ZERO
        for (tx in periodTx) {
            when (tx.transactionType) {
                LedgerTransactionType.PAYMENT.name ->
                    payments = payments.add(CollectionMoneyCalculator.parseBigDecimalOrNull(tx.debitAmount) ?: LedgerValidation.ZERO)
                LedgerTransactionType.MANUAL_DEBIT_ADJUSTMENT.name ->
                    manualDebits = manualDebits.add(CollectionMoneyCalculator.parseBigDecimalOrNull(tx.debitAmount) ?: LedgerValidation.ZERO)
                LedgerTransactionType.MANUAL_CREDIT_ADJUSTMENT.name ->
                    manualCredits = manualCredits.add(CollectionMoneyCalculator.parseBigDecimalOrNull(tx.creditAmount) ?: LedgerValidation.ZERO)
                else -> Unit
            }
        }
        val otherAdjustments = manualCredits.subtract(payments).subtract(manualDebits).setScale(2, RoundingMode.HALF_UP)
        val defaultFinalPayable = milkAmount
            .subtract(defaultAdvanceDeduction)
            .subtract(defaultFeedDeduction)
            .add(otherAdjustments)
            .setScale(2, RoundingMode.HALF_UP)

        return TenDayBillPreview(
            customerId = customer.customerId,
            startDate = startDate,
            endDate = endDate,
            milkAmount = milkAmount,
            openingAdvanceBalance = openingAdvanceBalance,
            previousAdvanceDeductions = previousAdvanceDeductions,
            remainingAdvanceBeforeBill = remainingAdvanceBeforeBill,
            configuredMode = configuredMode,
            configuredFixedAdvance = configuredFixed,
            defaultAdvanceDeduction = defaultAdvanceDeduction,
            defaultFeedDeduction = defaultFeedDeduction,
            maxAllowedFeedDeduction = maxAllowedFeedDeduction,
            cashPaidFeedExcluded = cashPaidFeedExcluded,
            otherAdjustments = otherAdjustments,
            defaultFinalPayable = defaultFinalPayable,
            existingLatestBill = existingBill?.toDomain()
        )
    }

    override suspend fun generateOrUpdateTenDayBill(
        customerId: Long,
        startDate: String,
        endDate: String,
        mode: AdvanceDeductionMode,
        appliedAdvanceDeduction: BigDecimal,
        appliedFeedDeduction: BigDecimal,
        reason: String?,
        language: AppLanguage
    ): ReceiptResult<TenDayBillRecord> = withContext(Dispatchers.IO) {
        val sp = sessionPreferences
        if (sp != null) {
            when (val auth = SecurityCoordinator.validateOwnerOrAdminWriteSession(database, sp, "ten_day_bill_write", recordAuditOnFailure = true)) {
                is SecurityCoordinator.WriteAuthResult.Denied -> {
                    return@withContext ReceiptResult.Failure(
                        if (auth.isSessionExpired) ReceiptError.SESSION_EXPIRED else ReceiptError.UNAUTHORIZED_ACCESS
                    )
                }
                else -> Unit
            }
        }

        if (!DateTimeFormatterUtil.isValidIsoDate(startDate) ||
            !DateTimeFormatterUtil.isValidIsoDate(endDate) ||
            startDate > endDate
        ) {
            return@withContext ReceiptResult.Failure(ReceiptError.INVALID_SALARY_SLIP_DATA)
        }
        val scaledAdv = appliedAdvanceDeduction.setScale(2, RoundingMode.HALF_UP)
        val scaledFeed = appliedFeedDeduction.setScale(2, RoundingMode.HALF_UP)
        if (scaledAdv < LedgerValidation.ZERO || scaledFeed < LedgerValidation.ZERO) {
            return@withContext ReceiptResult.Failure(ReceiptError.INVALID_SALARY_SLIP_DATA)
        }
        if (mode == AdvanceDeductionMode.NO_DEDUCTION && scaledAdv > LedgerValidation.ZERO) {
            return@withContext ReceiptResult.Failure(ReceiptError.INVALID_DEDUCTION_MODE)
        }

        try {
            val outcome = database.withTransaction {
                val txAuth = if (sp != null) {
                    SecurityCoordinator.validateOwnerOrAdminWriteSession(database, sp, "ten_day_bill_write", recordAuditOnFailure = true)
                } else {
                    null
                }
                if (txAuth is SecurityCoordinator.WriteAuthResult.Denied) {
                    return@withTransaction ReceiptResult.Failure(
                        if (txAuth.isSessionExpired) ReceiptError.SESSION_EXPIRED else ReceiptError.UNAUTHORIZED_ACCESS
                    )
                }

                val custEntity = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)

                // Enforce Owner/Dairy tenant isolation inside transaction; Global Admin stays permitted.
                if (txAuth is SecurityCoordinator.WriteAuthResult.AuthorizedOwner) {
                    val ownerMismatch = custEntity.ownerId > 0L && custEntity.ownerId != txAuth.owner.ownerId
                    val dairyMismatch = custEntity.dairyId > 0L && custEntity.dairyId != txAuth.resolvedDairyId
                    if (ownerMismatch || dairyMismatch) {
                        SecurityCoordinator.recordSecurityEventSafe(
                            database = database,
                            action = AuditActionType.UNAUTHORIZED_ACCESS_BLOCKED,
                            recordId = "ten_day_bill_tenant_$customerId",
                            recordTitle = "ten_day_bill_write",
                            diffSummary = "Owner tenant mismatch for customer $customerId",
                            performedBy = "OWNER",
                            module = AuditModule.SECURITY
                        )
                        return@withTransaction ReceiptResult.Failure(ReceiptError.UNAUTHORIZED_ACCESS)
                    }
                }

                val preview = buildTenDayBillPreviewInternal(customerId, startDate, endDate)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)

                // Compute live remaining advance across all dates (excluding existing bill's linked tx)
                // so regenerating an older bill after later repayments can never over-deduct.
                val existingEntity = tenDayBillDao.getLatestFinalizedBill(customerId, startDate, endDate)
                val existingBillAdvTxId = existingEntity?.linkedAdvanceTxId
                val allAdvCheck = advanceDao.observeAdvancesForCustomer(customerId).first()
                val allTxCheck = ledgerDao.getTransactionsForCustomer(customerId)
                val reversedAdvIdsCheck = allTxCheck.filter {
                    it.transactionType == LedgerTransactionType.ADVANCE_GIVEN.name &&
                        it.status == LedgerTransactionStatus.REVERSED.name &&
                        it.sourceId != null
                }.mapNotNull { it.sourceId }.toSet()
                val totalValidAdv = allAdvCheck
                    .filter { it.advanceId !in reversedAdvIdsCheck }
                    .fold(LedgerValidation.ZERO) { acc, a ->
                        acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(a.originalAmount) ?: LedgerValidation.ZERO)
                    }
                val totalOtherDed = allTxCheck
                    .filter {
                        it.status != LedgerTransactionStatus.REVERSED.name &&
                            it.transactionId != existingBillAdvTxId &&
                            (it.transactionType == LedgerTransactionType.ADVANCE_ADJUSTMENT.name ||
                                it.transactionType == LedgerTransactionType.ADVANCE_REPAYMENT.name)
                    }
                    .fold(LedgerValidation.ZERO) { acc, tx ->
                        if (tx.transactionType == LedgerTransactionType.ADVANCE_ADJUSTMENT.name) {
                            acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(tx.debitAmount) ?: LedgerValidation.ZERO)
                        } else {
                            acc.add(CollectionMoneyCalculator.parseBigDecimalOrNull(tx.creditAmount) ?: LedgerValidation.ZERO)
                        }
                    }
                val liveAvailableAdv = totalValidAdv.subtract(totalOtherDed).max(LedgerValidation.ZERO).setScale(2, RoundingMode.HALF_UP)
                val maxAllowedAdv = preview.remainingAdvanceBeforeBill.min(liveAvailableAdv)

                // Strictly enforce balances with specific ReceiptError types.
                if (scaledAdv > maxAllowedAdv) {
                    return@withTransaction ReceiptResult.Failure(ReceiptError.INSUFFICIENT_ADVANCE_BALANCE)
                }
                if (scaledFeed > preview.maxAllowedFeedDeduction) {
                    return@withTransaction ReceiptResult.Failure(ReceiptError.INSUFFICIENT_FEED_BALANCE)
                }

                val isEdited = scaledAdv.compareTo(preview.defaultAdvanceDeduction) != 0 ||
                    scaledFeed.compareTo(preview.defaultFeedDeduction) != 0 ||
                    preview.existingLatestBill != null
                val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() }
                if (isEdited && preview.existingLatestBill != null && cleanReason == null) {
                    return@withTransaction ReceiptResult.Failure(ReceiptError.EDIT_REASON_REQUIRED)
                }

                val now = System.currentTimeMillis()
                val actor = when (txAuth) {
                    is SecurityCoordinator.WriteAuthResult.AuthorizedOwner -> txAuth.actorName
                    is SecurityCoordinator.WriteAuthResult.AuthorizedAdmin -> txAuth.actorName
                    else -> AuditRecorder.resolveActorName(database)
                }
                val nextVersion = tenDayBillDao.getMaxBillVersion(customerId, startDate, endDate) + 1
                val billNo = existingEntity?.billNumber
                    ?: "BILL-${custEntity.customerCode}-${endDate.replace("-", "").takeLast(4)}"

                // 1) If regenerating/editing an existing finalized bill, preserve it as SUPERSEDED
                //    and reverse its bill-linked ledger adjustments + AdvanceAdjustmentEntity rows exactly once.
                if (existingEntity != null) {
                    tenDayBillDao.update(
                        existingEntity.copy(
                            status = "SUPERSEDED",
                            modifiedBy = actor,
                            updatedAt = now,
                            recordVersion = existingEntity.recordVersion + 1
                        )
                    )
                    val prevAdvTxId = existingEntity.linkedAdvanceTxId
                    if (prevAdvTxId != null) {
                        val prevAdvTx = ledgerDao.getById(prevAdvTxId)
                        if (prevAdvTx != null && prevAdvTx.status != LedgerTransactionStatus.REVERSED.name) {
                            val reversedAdvTx = prevAdvTx.copy(
                                status = LedgerTransactionStatus.REVERSED.name,
                                updatedAt = now,
                                recordVersion = prevAdvTx.recordVersion + 1
                            )
                            ledgerDao.update(reversedAdvTx)
                            SyncQueueEnqueuer.enqueueLedgerTransaction(database, reversedAdvTx, "REVERSE_OR_CORRECT", now)

                            val linkedAdjustments = adjustmentDao.getByTargetTransactionId(prevAdvTxId)
                            for (adj in linkedAdjustments) {
                                // Prevent duplicate reversal or duplicate balance restoration.
                                if (adj.adjustmentKind == AdvanceAdjustmentKind.REVERSED.name) continue

                                val adv = advanceDao.getById(adj.advanceId)
                                if (adv != null) {
                                    val restoreAmt = CollectionMoneyCalculator.parseBigDecimalOrNull(adj.adjustmentAmount)
                                        ?: LedgerValidation.ZERO
                                    val curRem = CollectionMoneyCalculator.parseBigDecimalOrNull(adv.remainingAmount)
                                        ?: LedgerValidation.ZERO
                                    val orig = CollectionMoneyCalculator.parseBigDecimalOrNull(adv.originalAmount)
                                        ?: LedgerValidation.ZERO
                                    val restored = curRem.add(restoreAmt).min(orig).setScale(2, RoundingMode.HALF_UP)
                                    val newStatus = when {
                                        restored.compareTo(orig) >= 0 -> AdvanceStatus.ACTIVE.name
                                        restored.compareTo(LedgerValidation.ZERO) > 0 -> AdvanceStatus.PARTIALLY_ADJUSTED.name
                                        else -> AdvanceStatus.FULLY_ADJUSTED.name
                                    }
                                    val updatedAdv = adv.copy(
                                        remainingAmount = restored.toPlainString(),
                                        status = newStatus,
                                        updatedAt = now,
                                        recordVersion = adv.recordVersion + 1,
                                        syncStatus = SyncRecordStatus.PENDING.name,
                                        syncUuid = adv.syncUuid.ifBlank { "ADV_${adv.advanceId}" }
                                    )
                                    advanceDao.update(updatedAdv)
                                    SyncQueueEnqueuer.enqueueAdvance(database, updatedAdv, "UPDATE", now)
                                }

                                // FIX 2: Preserve historical adjustment row, explicitly mark REVERSED.
                                val revAdj = adj.copy(
                                    adjustmentKind = AdvanceAdjustmentKind.REVERSED.name,
                                    remarks = listOfNotNull(
                                        adj.remarks?.takeIf { it.isNotBlank() },
                                        "Reversed: superseded by $billNo v$nextVersion (orig=${adj.adjustmentKind})"
                                    ).joinToString(" | "),
                                    recordVersion = adj.recordVersion + 1,
                                    syncStatus = SyncRecordStatus.PENDING.name,
                                    syncUuid = adj.syncUuid.ifBlank { "ADJ_${adj.adjustmentId}" }
                                )
                                adjustmentDao.update(revAdj)
                                SyncQueueEnqueuer.enqueueAdvanceAdjustment(database, revAdj, "UPDATE", now)
                            }
                        }
                    }
                    val prevFeedTxId = existingEntity.linkedFeedAdjTxId
                    if (prevFeedTxId != null) {
                        val prevFeedTx = ledgerDao.getById(prevFeedTxId)
                        if (prevFeedTx != null && prevFeedTx.status != LedgerTransactionStatus.REVERSED.name) {
                            val reversedFeedTx = prevFeedTx.copy(
                                status = LedgerTransactionStatus.REVERSED.name,
                                updatedAt = now,
                                recordVersion = prevFeedTx.recordVersion + 1
                            )
                            ledgerDao.update(reversedFeedTx)
                            SyncQueueEnqueuer.enqueueLedgerTransaction(database, reversedFeedTx, "REVERSE_OR_CORRECT", now)
                        }
                    }
                }

                val remainingAdvAfterBill = preview.remainingAdvanceBeforeBill
                    .subtract(scaledAdv)
                    .max(LedgerValidation.ZERO)
                    .setScale(2, RoundingMode.HALF_UP)

                // Strict formula: Final Payable = Milk Amount - Advance Deduction - Feed Amount Deducted Through Bill + Other Existing Adjustments
                val finalPayable = preview.milkAmount
                    .subtract(scaledAdv)
                    .subtract(scaledFeed)
                    .add(preview.otherAdjustments)
                    .setScale(2, RoundingMode.HALF_UP)

                val draftBill = TenDayBillEntity(
                    ownerId = custEntity.ownerId.coerceAtLeast(1L),
                    dairyId = custEntity.dairyId.coerceAtLeast(1L),
                    customerId = customerId,
                    billNumber = billNo,
                    periodStartDate = startDate,
                    periodEndDate = endDate,
                    billVersion = nextVersion,
                    status = "FINALIZED",
                    advanceDeductionMode = mode.name,
                    milkAmountText = preview.milkAmount.toPlainString(),
                    openingAdvanceBalanceText = preview.openingAdvanceBalance.toPlainString(),
                    previousAdvanceDeductionsText = preview.previousAdvanceDeductions.toPlainString(),
                    defaultAdvanceDeductionText = preview.defaultAdvanceDeduction.toPlainString(),
                    appliedAdvanceDeductionText = scaledAdv.toPlainString(),
                    remainingAdvanceBalanceText = remainingAdvAfterBill.toPlainString(),
                    defaultFeedDeductionText = preview.defaultFeedDeduction.toPlainString(),
                    appliedFeedDeductionText = scaledFeed.toPlainString(),
                    otherAdjustmentsText = preview.otherAdjustments.toPlainString(),
                    finalPayableText = finalPayable.toPlainString(),
                    isEdited = isEdited,
                    editReason = cleanReason,
                    createdBy = existingEntity?.createdBy?.ifBlank { actor } ?: actor,
                    modifiedBy = actor,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = nextVersion,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("BILL")
                )
                val newBillId = tenDayBillDao.insert(draftBill)

                // 2) Apply new advance deduction FIFO across active advances (only once, tied to newBillId).
                var newAdvTxId: Long? = null
                var firstAdjId: Long? = null
                if (scaledAdv > LedgerValidation.ZERO) {
                    newAdvTxId = ledgerDao.insert(
                        CustomerLedgerTransactionEntity(
                            customerId = customerId,
                            transactionDate = endDate,
                            transactionType = LedgerTransactionType.ADVANCE_ADJUSTMENT.name,
                            creditAmount = "0.00",
                            debitAmount = scaledAdv.toPlainString(),
                            description = "10-day bill advance deduction ($billNo v$nextVersion)",
                            sourceType = SOURCE_TEN_DAY_BILL_ADVANCE,
                            sourceId = newBillId,
                            referenceNumber = "$billNo-V$nextVersion",
                            status = LedgerTransactionStatus.POSTED.name,
                            remarks = cleanReason ?: "Mode: ${mode.name}",
                            createdAt = now,
                            updatedAt = now,
                            syncStatus = SyncRecordStatus.PENDING.name,
                            syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                        )
                    )
                    var leftToAllocate = scaledAdv
                    val activeAdvances = advanceDao.getAdjustableAdvancesForCustomer(customerId)
                    for (adv in activeAdvances) {
                        if (leftToAllocate <= LedgerValidation.ZERO) break
                        val rem = CollectionMoneyCalculator.parseBigDecimalOrNull(adv.remainingAmount)
                            ?: LedgerValidation.ZERO
                        if (rem <= LedgerValidation.ZERO) continue
                        val take = rem.min(leftToAllocate).setScale(2, RoundingMode.HALF_UP)
                        val newRem = rem.subtract(take).setScale(2, RoundingMode.HALF_UP)
                        val newStatus = if (newRem.compareTo(LedgerValidation.ZERO) <= 0) {
                            AdvanceStatus.FULLY_ADJUSTED.name
                        } else {
                            AdvanceStatus.PARTIALLY_ADJUSTED.name
                        }
                        advanceDao.update(
                            adv.copy(
                                remainingAmount = newRem.toPlainString(),
                                status = newStatus,
                                updatedAt = now,
                                recordVersion = adv.recordVersion + 1
                            )
                        )
                        val adjId = adjustmentDao.insert(
                            AdvanceAdjustmentEntity(
                                advanceId = adv.advanceId,
                                customerId = customerId,
                                adjustmentDate = endDate,
                                adjustmentAmount = take.toPlainString(),
                                adjustmentKind = "BILL_ADJUSTMENT",
                                targetTransactionId = newAdvTxId,
                                remarks = cleanReason ?: "10-day bill $billNo v$nextVersion",
                                createdAt = now,
                                syncStatus = SyncRecordStatus.PENDING.name,
                                syncUuid = SyncQueueEnqueuer.newSyncUuid("ADJ")
                            )
                        )
                        if (firstAdjId == null) firstAdjId = adjId
                        leftToAllocate = leftToAllocate.subtract(take).setScale(2, RoundingMode.HALF_UP)
                    }
                }

                // 3) Apply feed deduction DELTA only (never double-deduct default bill-linked feed orders, never touch CASH_PAID).
                val feedDelta = scaledFeed.subtract(preview.defaultFeedDeduction).setScale(2, RoundingMode.HALF_UP)
                var newFeedTxId: Long? = null
                if (feedDelta.compareTo(LedgerValidation.ZERO) != 0) {
                    val debit = if (feedDelta > LedgerValidation.ZERO) feedDelta else LedgerValidation.ZERO
                    val credit = if (feedDelta < LedgerValidation.ZERO) feedDelta.abs() else LedgerValidation.ZERO
                    newFeedTxId = ledgerDao.insert(
                        CustomerLedgerTransactionEntity(
                            customerId = customerId,
                            transactionDate = endDate,
                            transactionType = LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT.name,
                            creditAmount = credit.toPlainString(),
                            debitAmount = debit.toPlainString(),
                            description = "10-day bill feed override ($billNo v$nextVersion)",
                            sourceType = SOURCE_TEN_DAY_BILL_FEED_ADJ,
                            sourceId = newBillId,
                            referenceNumber = "$billNo-FD-V$nextVersion",
                            status = LedgerTransactionStatus.POSTED.name,
                            remarks = cleanReason ?: "Override default ${preview.defaultFeedDeduction} -> $scaledFeed",
                            createdAt = now,
                            updatedAt = now,
                            syncStatus = SyncRecordStatus.PENDING.name,
                            syncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                        )
                    )
                }

                val savedEntity = draftBill.copy(
                    billId = newBillId,
                    linkedAdvanceAdjId = firstAdjId,
                    linkedAdvanceTxId = newAdvTxId,
                    linkedFeedAdjTxId = newFeedTxId
                )
                tenDayBillDao.update(savedEntity)

                // 4) Immutable audit logs (who changed, old value, new value, date, reason).
                val oldSnapshot = existingEntity?.let {
                    "v${it.billVersion}: adv=${it.appliedAdvanceDeductionText}, feed=${it.appliedFeedDeductionText}, net=${it.finalPayableText}"
                } ?: "default: adv=${preview.defaultAdvanceDeduction}, feed=${preview.defaultFeedDeduction}, net=${preview.defaultFinalPayable}"
                val newSnapshot = "v$nextVersion: adv=$scaledAdv, feed=$scaledFeed, net=$finalPayable (mode=${mode.name})"

                auditDao.insert(
                    LedgerAuditEntity(
                        customerId = customerId,
                        transactionId = newAdvTxId ?: newFeedTxId,
                        action = if (existingEntity == null) "TEN_DAY_BILL_GENERATED" else "TEN_DAY_BILL_EDITED",
                        actorName = actor,
                        oldValue = oldSnapshot,
                        newValue = newSnapshot,
                        remarks = cleanReason,
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.RECEIPT,
                    action = if (existingEntity == null) AuditActionType.TEN_DAY_BILL_GENERATED else AuditActionType.TEN_DAY_BILL_EDITED,
                    recordId = newBillId.toString(),
                    recordTitle = "$billNo v$nextVersion • ${custEntity.customerName}",
                    previousValue = oldSnapshot,
                    newValue = newSnapshot,
                    diffSummary = "adv: ${preview.defaultAdvanceDeduction} -> $scaledAdv, feed: ${preview.defaultFeedDeduction} -> $scaledFeed",
                    reasonOrRemark = cleanReason,
                    customerId = customerId,
                    customerCodeSnapshot = custEntity.customerCode,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = if (existingEntity == null) "TEN_DAY_BILL_GENERATED" else "TEN_DAY_BILL_EDITED",
                        description = "$billNo v$nextVersion: net ₹$finalPayable (adv ₹$scaledAdv, feed ₹$scaledFeed)",
                        createdAt = now,
                        customerId = customerId,
                        previousValue = oldSnapshot,
                        newValue = newSnapshot
                    )
                )

                ReceiptResult.Success(savedEntity.toDomain())
            }
            outcome
        } catch (e: Exception) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    override fun observeBillsForCustomer(customerId: Long): Flow<List<TenDayBillRecord>> {
        return tenDayBillDao.observeBillsForCustomer(customerId).map { list ->
            list.map { it.toDomain() }
        }
    }

    override suspend fun getBillsForPeriod(
        customerId: Long,
        startDate: String,
        endDate: String
    ): List<TenDayBillRecord> = withContext(Dispatchers.IO) {
        tenDayBillDao.getBillsForPeriod(customerId, startDate, endDate).map { it.toDomain() }
    }

    private fun computeDefaultAdvanceDeduction(
        mode: AdvanceDeductionMode,
        remainingAdvance: BigDecimal,
        milkAmount: BigDecimal,
        fixedAmount: BigDecimal
    ): BigDecimal {
        val safeRem = remainingAdvance.max(LedgerValidation.ZERO)
        val safeMilk = milkAmount.max(LedgerValidation.ZERO)
        return when (mode) {
            AdvanceDeductionMode.NO_DEDUCTION -> LedgerValidation.ZERO
            AdvanceDeductionMode.AUTO_DEDUCTION -> safeRem.min(safeMilk).setScale(2, RoundingMode.HALF_UP)
            AdvanceDeductionMode.FIXED_DEDUCTION -> fixedAmount.max(LedgerValidation.ZERO).min(safeRem).setScale(2, RoundingMode.HALF_UP)
        }
    }

    private fun TenDayBillEntity.toDomain(): TenDayBillRecord = TenDayBillRecord(
        billId = billId,
        ownerId = ownerId,
        dairyId = dairyId,
        customerId = customerId,
        billNumber = billNumber,
        periodStartDate = periodStartDate,
        periodEndDate = periodEndDate,
        billVersion = billVersion,
        status = status,
        advanceDeductionMode = AdvanceDeductionMode.fromCode(advanceDeductionMode),
        milkAmount = CollectionMoneyCalculator.parseBigDecimalOrNull(milkAmountText) ?: LedgerValidation.ZERO,
        openingAdvanceBalance = CollectionMoneyCalculator.parseBigDecimalOrNull(openingAdvanceBalanceText) ?: LedgerValidation.ZERO,
        previousAdvanceDeductions = CollectionMoneyCalculator.parseBigDecimalOrNull(previousAdvanceDeductionsText) ?: LedgerValidation.ZERO,
        defaultAdvanceDeduction = CollectionMoneyCalculator.parseBigDecimalOrNull(defaultAdvanceDeductionText) ?: LedgerValidation.ZERO,
        appliedAdvanceDeduction = CollectionMoneyCalculator.parseBigDecimalOrNull(appliedAdvanceDeductionText) ?: LedgerValidation.ZERO,
        remainingAdvanceBalance = CollectionMoneyCalculator.parseBigDecimalOrNull(remainingAdvanceBalanceText) ?: LedgerValidation.ZERO,
        defaultFeedDeduction = CollectionMoneyCalculator.parseBigDecimalOrNull(defaultFeedDeductionText) ?: LedgerValidation.ZERO,
        appliedFeedDeduction = CollectionMoneyCalculator.parseBigDecimalOrNull(appliedFeedDeductionText) ?: LedgerValidation.ZERO,
        otherAdjustments = CollectionMoneyCalculator.parseBigDecimalOrNull(otherAdjustmentsText) ?: LedgerValidation.ZERO,
        finalPayable = CollectionMoneyCalculator.parseBigDecimalOrNull(finalPayableText) ?: LedgerValidation.ZERO,
        isEdited = isEdited,
        editReason = editReason,
        linkedAdvanceAdjId = linkedAdvanceAdjId,
        linkedAdvanceTxId = linkedAdvanceTxId,
        linkedFeedAdjTxId = linkedFeedAdjTxId,
        createdBy = createdBy,
        modifiedBy = modifiedBy,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        const val SOURCE_TEN_DAY_BILL_ADVANCE = "TEN_DAY_BILL_ADVANCE"
        const val SOURCE_TEN_DAY_BILL_FEED_ADJ = "TEN_DAY_BILL_FEED_ADJ"
    }

    override suspend fun getOrBuildSalarySlipsForPeriod(
        customerId: Long,
        startDate: String,
        endDate: String
    ): List<CustomerSalarySlip> = withContext(Dispatchers.IO) {
        if (!DateTimeFormatterUtil.isValidIsoDate(startDate) ||
            !DateTimeFormatterUtil.isValidIsoDate(endDate) ||
            startDate > endDate
        ) {
            return@withContext emptyList()
        }
        val custEntity = customerDao.getCustomerById(customerId) ?: return@withContext emptyList()
        val slipData = getTenDayMilkSlipData(customerId, startDate, endDate) ?: return@withContext emptyList()
        val persistedRows = salarySlipDao.getForCustomerPeriod(
            ownerId = custEntity.ownerId,
            dairyId = custEntity.dairyId,
            customerId = customerId,
            startDate = startDate,
            endDate = endDate
        )
        val persistedByType = persistedRows.associateBy { it.milkType }

        val advAdjustedTotal = slipData.deductionRows
            .firstOrNull { it.kind == TenDayDeductionKind.ADVANCE }
            ?.deducted ?: LedgerValidation.ZERO

        val hasCow = slipData.cowTotals != null || persistedByType.containsKey(MilkType.COW.name)
        val hasBuffalo = slipData.buffaloTotals != null || persistedByType.containsKey(MilkType.BUFFALO.name)
        if (!hasCow && !hasBuffalo) return@withContext emptyList()

        val cowAmount = slipData.cowTotals?.combinedAmount ?: LedgerValidation.ZERO
        val buffaloAmount = slipData.buffaloTotals?.combinedAmount ?: LedgerValidation.ZERO
        val totalMilkAmt = cowAmount.add(buffaloAmount)

        fun splitValue(totalVal: BigDecimal, isCow: Boolean): BigDecimal {
            if (!(hasCow && hasBuffalo)) return totalVal.setScale(2, RoundingMode.HALF_UP)
            val cowShare = if (totalMilkAmt > BigDecimal.ZERO) {
                totalVal.multiply(cowAmount).divide(totalMilkAmt, 2, RoundingMode.HALF_UP)
            } else {
                totalVal.divide(BigDecimal("2"), 2, RoundingMode.HALF_UP)
            }
            return if (isCow) cowShare else totalVal.subtract(cowShare).setScale(2, RoundingMode.HALF_UP)
        }

        val result = mutableListOf<CustomerSalarySlip>()
        if (hasCow) {
            result.add(
                buildCustomerSalarySlip(
                    custEntity = custEntity,
                    slipData = slipData,
                    milkType = MilkType.COW,
                    typeTotals = slipData.cowTotals,
                    persisted = persistedByType[MilkType.COW.name],
                    openingBalance = splitValue(slipData.openingPayableBalance, true),
                    deductions = splitValue(slipData.totalDeductions, true),
                    advancesAdjusted = splitValue(advAdjustedTotal, true),
                    closingDue = splitValue(slipData.closingOutstandingPayable, true)
                )
            )
        }
        if (hasBuffalo) {
            result.add(
                buildCustomerSalarySlip(
                    custEntity = custEntity,
                    slipData = slipData,
                    milkType = MilkType.BUFFALO,
                    typeTotals = slipData.buffaloTotals,
                    persisted = persistedByType[MilkType.BUFFALO.name],
                    openingBalance = splitValue(slipData.openingPayableBalance, false),
                    deductions = splitValue(slipData.totalDeductions, false),
                    advancesAdjusted = splitValue(advAdjustedTotal, false),
                    closingDue = splitValue(slipData.closingOutstandingPayable, false)
                )
            )
        }
        result
    }

    override suspend fun saveEditedSalarySlip(
        customerId: Long,
        startDate: String,
        endDate: String,
        milkType: MilkType,
        totalLiters: Double,
        avgFat: Double,
        avgSnf: Double,
        ratePerLiter: BigDecimal,
        milkAmount: BigDecimal,
        deductions: BigDecimal,
        advancesAdjusted: BigDecimal,
        netPayable: BigDecimal,
        remarks: String?
    ): ReceiptResult<CustomerSalarySlip> = withContext(Dispatchers.IO) {
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) {
            return@withContext ReceiptResult.Failure(ReceiptError.INVALID_SALARY_SLIP_DATA)
        }
        if (!DateTimeFormatterUtil.isValidIsoDate(startDate) ||
            !DateTimeFormatterUtil.isValidIsoDate(endDate) ||
            startDate > endDate
        ) {
            return@withContext ReceiptResult.Failure(ReceiptError.INVALID_SALARY_SLIP_DATA)
        }
        if (!totalLiters.isFinite() || totalLiters < 0.0 ||
            !avgFat.isFinite() || avgFat < 0.0 ||
            !avgSnf.isFinite() || avgSnf < 0.0 ||
            ratePerLiter < BigDecimal.ZERO ||
            milkAmount < BigDecimal.ZERO ||
            deductions < BigDecimal.ZERO ||
            advancesAdjusted < BigDecimal.ZERO
        ) {
            return@withContext ReceiptResult.Failure(ReceiptError.INVALID_SALARY_SLIP_DATA)
        }

        val baseline = getOrBuildSalarySlipsForPeriod(customerId, startDate, endDate)
            .firstOrNull { it.milkType == milkType }

        try {
            val res = database.withTransaction {
                val custEntity = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
                val now = System.currentTimeMillis()
                val ownerEntity = ownerDao.getOwnerById(custEntity.ownerId) ?: ownerDao.getOwner()
                val actorName = ownerEntity?.ownerName ?: "Dairy Owner"

                val existing = salarySlipDao.getByUniqueKey(
                    ownerId = custEntity.ownerId,
                    dairyId = custEntity.dairyId,
                    customerId = customerId,
                    startDate = startDate,
                    endDate = endDate,
                    milkType = milkType.name
                )

                val slipNo = existing?.slipNumber
                    ?: baseline?.slipNumber
                    ?: buildSalarySlipNumber(custEntity.customerCode, milkType, endDate)
                val totalEntries = baseline?.totalEntries ?: existing?.totalEntries ?: 0
                val openingBal = baseline?.openingBalance
                    ?: existing?.openingBalanceText?.let { CollectionMoneyCalculator.parseBigDecimalOrNull(it) }
                    ?: LedgerValidation.ZERO
                val baseClosingDue = baseline?.closingDue
                    ?: existing?.closingDueText?.let { CollectionMoneyCalculator.parseBigDecimalOrNull(it) }
                    ?: LedgerValidation.ZERO
                val previousNet = existing?.netPayableText?.let { CollectionMoneyCalculator.parseBigDecimalOrNull(it) }
                    ?: baseline?.netPayable
                    ?: netPayable
                val netDelta = netPayable.subtract(previousNet)
                val updatedClosingDue = baseClosingDue.add(netDelta).setScale(2, RoundingMode.HALF_UP)

                val normalizedRemarks = remarks?.trim()?.ifBlank { null }
                val oldSnapshot = existing?.toSnapshotJson() ?: baseline?.toSnapshotJson()

                val targetEntity = if (existing == null) {
                    val insertedPrototype = SalarySlipEntity(
                        ownerId = custEntity.ownerId,
                        dairyId = custEntity.dairyId,
                        customerId = customerId,
                        slipNumber = slipNo,
                        periodStartDate = startDate,
                        periodEndDate = endDate,
                        milkType = milkType.name,
                        totalEntries = totalEntries,
                        totalLiters = totalLiters,
                        avgFat = avgFat,
                        avgSnf = avgSnf,
                        ratePerLiterText = ratePerLiter.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        milkAmountText = milkAmount.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        openingBalanceText = openingBal.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        deductionsText = deductions.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        advancesAdjustedText = advancesAdjusted.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        netPayableText = netPayable.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        closingDueText = updatedClosingDue.toPlainString(),
                        remarks = normalizedRemarks,
                        isManuallyEdited = true,
                        modifiedBy = actorName,
                        modifiedAt = now,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("SLIP"),
                        createdAt = now,
                        updatedAt = now
                    )
                    val newId = salarySlipDao.insert(insertedPrototype)
                    insertedPrototype.copy(salarySlipId = newId)
                } else {
                    val updated = existing.copy(
                        totalEntries = totalEntries,
                        totalLiters = totalLiters,
                        avgFat = avgFat,
                        avgSnf = avgSnf,
                        ratePerLiterText = ratePerLiter.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        milkAmountText = milkAmount.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        openingBalanceText = openingBal.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        deductionsText = deductions.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        advancesAdjustedText = advancesAdjusted.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        netPayableText = netPayable.setScale(2, RoundingMode.HALF_UP).toPlainString(),
                        closingDueText = updatedClosingDue.toPlainString(),
                        remarks = normalizedRemarks,
                        isManuallyEdited = true,
                        modifiedBy = actorName,
                        modifiedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("SLIP") },
                        updatedAt = now
                    )
                    salarySlipDao.update(updated)
                    updated
                }

                val newSnapshot = targetEntity.toSnapshotJson()
                val diffText = "Salary Slip $slipNo (${milkType.name}): Liters=${String.format(Locale.US, "%.2f", totalLiters)}, " +
                    "Net=₹${targetEntity.netPayableText}"

                SyncQueueEnqueuer.enqueueSalarySlip(
                    database = database,
                    entity = targetEntity,
                    operationType = if (existing == null) "CREATE" else "UPDATE",
                    now = now
                )
                val auditEntry = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.RECEIPT,
                    action = AuditActionType.RECEIPT_GENERATED,
                    recordId = "SLIP_${targetEntity.salarySlipId}",
                    recordTitle = "$slipNo (${milkType.name})",
                    previousValue = oldSnapshot,
                    newValue = newSnapshot,
                    diffSummary = diffText,
                    reasonOrRemark = normalizedRemarks ?: "Manual salary slip adjustment",
                    customerId = customerId,
                    customerCodeSnapshot = custEntity.customerCode,
                    performedByOverride = actorName,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)

                auditDao.insert(
                    LedgerAuditEntity(
                        customerId = customerId,
                        transactionId = null,
                        advanceId = null,
                        action = "SALARY_SLIP_EDITED",
                        actorName = actorName,
                        oldValue = oldSnapshot,
                        newValue = newSnapshot,
                        remarks = normalizedRemarks ?: diffText,
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "SALARY_SLIP_EDITED",
                        description = diffText,
                        createdAt = now,
                        customerId = customerId,
                        previousValue = oldSnapshot,
                        newValue = newSnapshot
                    )
                )

                ReceiptResult.Success(targetEntity.toDomain(custEntity.customerCode, custEntity.customerName))
            }
            if (res is ReceiptResult.Success) {
                SyncScheduler.enqueueImmediateSync(appContext)
                val lang = AppLanguage.fromCode(database.appSettingsDao().getSettings()?.selectedLanguage)
                generateSalarySlipReceipt(
                    customerId = customerId,
                    startDate = startDate,
                    endDate = endDate,
                    milkType = milkType,
                    language = lang
                )
            }
            res
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    override suspend fun generateSalarySlipReceipt(
        customerId: Long,
        startDate: String,
        endDate: String,
        milkType: MilkType,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) {
            return@withContext ReceiptResult.Failure(ReceiptError.INVALID_SALARY_SLIP_DATA)
        }
        val salarySlip = getOrBuildSalarySlipsForPeriod(customerId, startDate, endDate)
            .firstOrNull { it.milkType == milkType }
            ?: return@withContext ReceiptResult.Failure(ReceiptError.COLLECTION_NOT_FOUND)
        val custEntity = customerDao.getCustomerById(customerId)
            ?: return@withContext ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
        val customer = custEntity.toLedgerCustomerDomain()

        try {
            val result = database.withTransaction {
                val now = System.currentTimeMillis()
                val dairyProfile = dairyProfileDao.getDairyProfile()?.toDomain()
                val receiptNumber = allocateNextReceiptNumberLocked(ReceiptType.CUSTOMER_LEDGER_STATEMENT, now)
                val fileName = PdfGenerator.buildSafeFileName(
                    prefix = "SalarySlip_${milkType.name}",
                    customerCode = customer.customerCode,
                    dateToken = "${startDate}_${endDate}_${receiptNumber}"
                )
                val targetFile = PdfGenerator.resolveReceiptFile(appContext, fileName)

                val generated = pdfGenerator.generateCustomerSalarySlipPdf(
                    file = targetFile,
                    receiptNumber = receiptNumber,
                    dairyProfile = dairyProfile,
                    customer = customer,
                    salarySlip = salarySlip,
                    language = language
                )
                if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                    runCatching { targetFile.delete() }
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                }

                persistReceiptNumberSequenceLocked(ReceiptType.CUSTOMER_LEDGER_STATEMENT, receiptNumber, now)
                val newEntity = ReceiptEntity(
                    receiptNumber = receiptNumber,
                    receiptType = ReceiptType.CUSTOMER_LEDGER_STATEMENT.name,
                    customerId = customer.customerId,
                    sourceTransactionId = salarySlip.salarySlipId.takeIf { it > 0L },
                    periodStartDate = startDate,
                    periodEndDate = endDate,
                    amountText = salarySlip.netPayable.toPlainString(),
                    rateStatusSnapshot = RateStatus.CALCULATED.name,
                    generatedAt = now,
                    fileName = fileName,
                    fileUri = targetFile.absolutePath,
                    status = ReceiptStatus.GENERATED.name,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("RCPT")
                )
                val id = receiptDao.insert(newEntity)
                val savedEntity = newEntity.copy(receiptId = id)
                SyncQueueEnqueuer.enqueueReceipt(database, savedEntity, "CREATE", now)

                logAuditLocked(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    receiptId = savedEntity.receiptId,
                    receiptNumber = receiptNumber,
                    action = "PDF_GENERATED",
                    oldValue = null,
                    newValue = "$receiptNumber (${milkType.name} Salary Slip $startDate..$endDate) -> $fileName",
                    remarks = "Net Payable ₹${salarySlip.netPayable.toPlainString()}",
                    now = now
                )
                ReceiptResult.Success(
                    savedEntity.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                )
            }
            if (result is ReceiptResult.Success) {
                syncReceiptToCustomerAccountInternal(
                    record = result.data,
                    slipTypeOverride = if (milkType == MilkType.BUFFALO) CloudSlipType.BUFFALO_SALARY_SLIP else CloudSlipType.COW_SALARY_SLIP,
                    milkTypeOverride = milkType.name,
                    sessionOverride = "ALL"
                )
                SyncScheduler.enqueueImmediateSync(appContext)
            }
            result
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    private fun buildSalarySlipNumber(customerCode: String, milkType: MilkType, endDate: String): String {
        val typeTag = if (milkType == MilkType.COW) "C" else "B"
        val dateTag = endDate.replace("-", "").takeLast(4)
        return "SLIP-$customerCode-$typeTag-$dateTag"
    }

    private fun buildCustomerSalarySlip(
        custEntity: com.omkar.dairy.data.entity.CustomerEntity,
        slipData: TenDayMilkSlipData,
        milkType: MilkType,
        typeTotals: TenDayTotals?,
        persisted: SalarySlipEntity?,
        openingBalance: BigDecimal,
        deductions: BigDecimal,
        advancesAdjusted: BigDecimal,
        closingDue: BigDecimal
    ): CustomerSalarySlip {
        if (persisted != null) {
            return persisted.toDomain(custEntity.customerCode, custEntity.customerName)
        }
        val liters = typeTotals?.combinedLiters ?: 0.0
        val avgFat = typeTotals?.combinedAvgFat ?: 0.0
        val avgSnf = typeTotals?.combinedAvgSnf ?: 0.0
        val rate = typeTotals?.combinedAvgRate ?: LedgerValidation.ZERO
        val milkAmount = typeTotals?.combinedAmount ?: LedgerValidation.ZERO
        val netPayable = milkAmount.subtract(deductions).setScale(2, RoundingMode.HALF_UP)
        return CustomerSalarySlip(
            salarySlipId = 0L,
            ownerId = custEntity.ownerId,
            dairyId = custEntity.dairyId,
            customerId = custEntity.customerId,
            customerCode = custEntity.customerCode,
            customerName = custEntity.customerName,
            slipNumber = buildSalarySlipNumber(custEntity.customerCode, milkType, slipData.endDate),
            milkType = milkType,
            periodStartDate = slipData.startDate,
            periodEndDate = slipData.endDate,
            totalEntries = typeTotals?.entriesCount ?: 0,
            totalLiters = liters,
            avgFat = avgFat,
            avgSnf = avgSnf,
            ratePerLiter = rate.setScale(2, RoundingMode.HALF_UP),
            milkAmount = milkAmount.setScale(2, RoundingMode.HALF_UP),
            openingBalance = openingBalance.setScale(2, RoundingMode.HALF_UP),
            deductions = deductions.setScale(2, RoundingMode.HALF_UP),
            advancesAdjusted = advancesAdjusted.setScale(2, RoundingMode.HALF_UP),
            netPayable = netPayable,
            closingDue = closingDue.setScale(2, RoundingMode.HALF_UP),
            remarks = null,
            isManuallyEdited = false,
            modifiedBy = null,
            modifiedAt = null,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            createdAt = slipData.generatedAtMillis,
            updatedAt = slipData.generatedAtMillis
        )
    }

    private fun SalarySlipEntity.toDomain(customerCode: String, customerName: String): CustomerSalarySlip {
        return CustomerSalarySlip(
            salarySlipId = salarySlipId,
            ownerId = ownerId,
            dairyId = dairyId,
            customerId = customerId,
            customerCode = customerCode,
            customerName = customerName,
            slipNumber = slipNumber,
            milkType = MilkType.fromCode(milkType),
            periodStartDate = periodStartDate,
            periodEndDate = periodEndDate,
            totalEntries = totalEntries,
            totalLiters = totalLiters,
            avgFat = avgFat,
            avgSnf = avgSnf,
            ratePerLiter = CollectionMoneyCalculator.parseBigDecimalOrNull(ratePerLiterText) ?: LedgerValidation.ZERO,
            milkAmount = CollectionMoneyCalculator.parseBigDecimalOrNull(milkAmountText) ?: LedgerValidation.ZERO,
            openingBalance = CollectionMoneyCalculator.parseBigDecimalOrNull(openingBalanceText) ?: LedgerValidation.ZERO,
            deductions = CollectionMoneyCalculator.parseBigDecimalOrNull(deductionsText) ?: LedgerValidation.ZERO,
            advancesAdjusted = CollectionMoneyCalculator.parseBigDecimalOrNull(advancesAdjustedText) ?: LedgerValidation.ZERO,
            netPayable = CollectionMoneyCalculator.parseBigDecimalOrNull(netPayableText) ?: LedgerValidation.ZERO,
            closingDue = CollectionMoneyCalculator.parseBigDecimalOrNull(closingDueText) ?: LedgerValidation.ZERO,
            remarks = remarks,
            isManuallyEdited = isManuallyEdited,
            modifiedBy = modifiedBy,
            modifiedAt = modifiedAt,
            recordVersion = recordVersion,
            syncStatus = syncStatus,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }

    private fun SalarySlipEntity.toSnapshotJson(): String = JSONObject().apply {
        put("slipNumber", slipNumber)
        put("milkType", milkType)
        put("periodStartDate", periodStartDate)
        put("periodEndDate", periodEndDate)
        put("totalLiters", totalLiters)
        put("avgFat", avgFat)
        put("avgSnf", avgSnf)
        put("ratePerLiter", ratePerLiterText)
        put("milkAmount", milkAmountText)
        put("deductions", deductionsText)
        put("advancesAdjusted", advancesAdjustedText)
        put("netPayable", netPayableText)
        put("closingDue", closingDueText)
        put("remarks", remarks ?: "")
    }.toString()

    private fun CustomerSalarySlip.toSnapshotJson(): String = JSONObject().apply {
        put("slipNumber", slipNumber)
        put("milkType", milkType.name)
        put("periodStartDate", periodStartDate)
        put("periodEndDate", periodEndDate)
        put("totalLiters", totalLiters)
        put("avgFat", avgFat)
        put("avgSnf", avgSnf)
        put("ratePerLiter", ratePerLiter.toPlainString())
        put("milkAmount", milkAmount.toPlainString())
        put("deductions", deductions.toPlainString())
        put("advancesAdjusted", advancesAdjusted.toPlainString())
        put("netPayable", netPayable.toPlainString())
        put("closingDue", closingDue.toPlainString())
        put("remarks", remarks ?: "")
    }.toString()

    private fun buildDailyRowsFor(
        entries: List<com.omkar.dairy.domain.model.MilkCollection>
    ): List<TenDayDailyMilkRow> {
        val groupedByDateAndType = entries.groupBy { it.collectionDate to it.milkType }
        return groupedByDateAndType.entries.map { (key, list) ->
            val (dateIso, mType) = key
            val dayLabel = dateIso.substringAfterLast("-", dateIso).trimStart('0').ifEmpty { "0" }
            val morningList = list.filter { it.session == CollectionSession.MORNING }
            val eveningList = list.filter { it.session == CollectionSession.EVENING }
            TenDayDailyMilkRow(
                dateIso = dateIso,
                dayLabel = dayLabel,
                milkType = mType,
                morning = summarizeSessionMetrics(morningList),
                evening = summarizeSessionMetrics(eveningList)
            )
        }
    }

    private fun buildTotalsFor(
        entries: List<com.omkar.dairy.domain.model.MilkCollection>
    ): TenDayTotals {
        val morningAll = entries.filter { it.session == CollectionSession.MORNING }
        val eveningAll = entries.filter { it.session == CollectionSession.EVENING }
        val morningSummary = summarizeSessionMetrics(morningAll)
        val eveningSummary = summarizeSessionMetrics(eveningAll)
        val combinedSummary = summarizeSessionMetrics(entries)

        return TenDayTotals(
            morningLiters = morningSummary?.liters ?: 0.0,
            morningAvgFat = morningSummary?.avgFat ?: 0.0,
            morningAvgSnf = morningSummary?.avgSnf ?: 0.0,
            morningAvgRate = morningSummary?.ratePerLiter,
            morningAmount = morningSummary?.amount ?: LedgerValidation.ZERO,
            eveningLiters = eveningSummary?.liters ?: 0.0,
            eveningAvgFat = eveningSummary?.avgFat ?: 0.0,
            eveningAvgSnf = eveningSummary?.avgSnf ?: 0.0,
            eveningAvgRate = eveningSummary?.ratePerLiter,
            eveningAmount = eveningSummary?.amount ?: LedgerValidation.ZERO,
            combinedLiters = combinedSummary?.liters ?: 0.0,
            combinedAvgFat = combinedSummary?.avgFat ?: 0.0,
            combinedAvgSnf = combinedSummary?.avgSnf ?: 0.0,
            combinedAvgRate = combinedSummary?.ratePerLiter,
            combinedAmount = combinedSummary?.amount ?: LedgerValidation.ZERO,
            entriesCount = entries.size
        )
    }

    private fun summarizeSessionMetrics(
        entries: List<com.omkar.dairy.domain.model.MilkCollection>
    ): TenDaySessionMetrics? {
        if (entries.isEmpty()) return null
        val totalLiters = entries.sumOf { it.liters }
        val avgFat = if (totalLiters > 0.0) {
            entries.sumOf { it.fat * it.liters } / totalLiters
        } else {
            entries.map { it.fat }.average()
        }
        val avgSnf = if (totalLiters > 0.0) {
            entries.sumOf { it.snf * it.liters } / totalLiters
        } else {
            entries.map { it.snf }.average()
        }
        val confirmedList = entries.filter { it.rateStatus == RateStatus.CALCULATED && it.totalAmount != null }
        val confirmedAmount = confirmedList
            .mapNotNull { it.totalAmount }
            .fold(LedgerValidation.ZERO) { acc, v -> acc.add(v) }
            .setScale(2, RoundingMode.HALF_UP)
        val confirmedLiters = confirmedList.sumOf { it.liters }
        val avgRate = when {
            confirmedList.size == 1 -> confirmedList.first().ratePerLiter?.setScale(2, RoundingMode.HALF_UP)
            confirmedLiters > 0.0 && confirmedAmount > BigDecimal.ZERO ->
                confirmedAmount.divide(BigDecimal.valueOf(confirmedLiters), 2, RoundingMode.HALF_UP)
            else -> null
        }
        val hasPending = entries.any { it.rateStatus != RateStatus.CALCULATED || it.ratePerLiter == null }
        return TenDaySessionMetrics(
            liters = totalLiters,
            avgFat = avgFat,
            avgSnf = avgSnf,
            ratePerLiter = avgRate,
            amount = confirmedAmount,
            hasPendingRate = hasPending
        )
    }

    override suspend fun generateMilkCollectionReceipt(
        collectionId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        try {
            val result = database.withTransaction {
                val collEntity = collectionDao.getById(collectionId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.COLLECTION_NOT_FOUND)
                val custEntity = customerDao.getCustomerById(collEntity.customerId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)

                val customer = custEntity.toLedgerCustomerDomain()
                val collection = collEntity.toLedgerCollectionDomain()
                val dairyProfile = dairyProfileDao.getDairyProfile()?.toDomain()
                val now = System.currentTimeMillis()

                val existing = receiptDao.findBySource(ReceiptType.MILK_COLLECTION.name, collectionId)
                val receiptNumber = existing?.receiptNumber ?: allocateNextReceiptNumberLocked(ReceiptType.MILK_COLLECTION, now)
                val fileName = existing?.fileName ?: PdfGenerator.buildSafeFileName(
                    prefix = "MilkReceipt",
                    customerCode = customer.customerCode,
                    dateToken = "${collection.collectionDate}_${receiptNumber}"
                )
                val targetFile = PdfGenerator.resolveReceiptFile(appContext, fileName)

                val generated = pdfGenerator.generateMilkCollectionReceipt(
                    file = targetFile,
                    receiptNumber = receiptNumber,
                    dairyProfile = dairyProfile,
                    customer = customer,
                    collection = collection,
                    language = language
                )
                if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                    runCatching { targetFile.delete() }
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                }

                val isCalculated = collection.rateStatus == RateStatus.CALCULATED && collection.totalAmount != null
                val amountText = if (isCalculated) collection.totalAmount!!.toPlainString() else null

                val savedEntity = if (existing == null) {
                    if (!isSequenceStored(ReceiptType.MILK_COLLECTION, receiptNumber)) {
                        // Sequence already persisted by allocateNextReceiptNumberLocked after PDF success
                        persistReceiptNumberSequenceLocked(ReceiptType.MILK_COLLECTION, receiptNumber, now)
                    }
                    val newEntity = ReceiptEntity(
                        receiptNumber = receiptNumber,
                        receiptType = ReceiptType.MILK_COLLECTION.name,
                        customerId = customer.customerId,
                        sourceTransactionId = collectionId,
                        periodStartDate = collection.collectionDate,
                        periodEndDate = collection.collectionDate,
                        amountText = amountText,
                        rateStatusSnapshot = collection.rateStatus.name,
                        generatedAt = now,
                        fileName = fileName,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.GENERATED.name,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("RCPT")
                    )
                    val id = receiptDao.insert(newEntity)
                    val saved = newEntity.copy(receiptId = id)
                    SyncQueueEnqueuer.enqueueReceipt(database, saved, "CREATE", now)
                    saved
                } else {
                    val updated = existing.copy(
                        amountText = amountText,
                        rateStatusSnapshot = collection.rateStatus.name,
                        generatedAt = now,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.REGENERATED.name,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { "RCPT_${existing.receiptId}" }
                    )
                    receiptDao.update(updated)
                    SyncQueueEnqueuer.enqueueReceipt(database, updated, "UPDATE", now)
                    updated
                }

                val action = if (existing == null) "PDF_GENERATED" else "RECEIPT_REGENERATED"
                logAuditLocked(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    receiptId = savedEntity.receiptId,
                    receiptNumber = receiptNumber,
                    action = action,
                    oldValue = existing?.receiptNumber,
                    newValue = "$receiptNumber (${ReceiptType.MILK_COLLECTION.name}) -> $fileName",
                    remarks = if (isCalculated) "Amount ₹${amountText}" else "Rate Pending",
                    now = now
                )
                ReceiptResult.Success(
                    savedEntity.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                )
            }
            if (result is ReceiptResult.Success) {
                val coll = collectionDao.getById(collectionId)
                syncReceiptToCustomerAccountInternal(
                    record = result.data,
                    slipTypeOverride = CloudSlipType.MILK_COLLECTION,
                    milkTypeOverride = coll?.milkType,
                    sessionOverride = coll?.session,
                    collectionDateOverride = coll?.collectionDate
                )
                SyncScheduler.enqueueImmediateSync(appContext)
            }
            result
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    override suspend fun generatePaymentReceipt(
        transactionId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        try {
            val result = database.withTransaction {
                val txEntity = ledgerDao.getById(transactionId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.PAYMENT_NOT_FOUND)
                val tx = txEntity.toDomain()
                if (tx.transactionType != LedgerTransactionType.PAYMENT &&
                    tx.transactionType != LedgerTransactionType.ADVANCE_REPAYMENT
                ) {
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PAYMENT_NOT_FOUND)
                }
                val custEntity = customerDao.getCustomerById(tx.customerId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
                val customer = custEntity.toLedgerCustomerDomain()

                val allTx = ledgerDao.getTransactionsForCustomer(customer.customerId).map { it.toDomain() }
                val allAdv = advanceDao.observeAdvancesForCustomer(customer.customerId).first()
                    .map { it.toDomain(customer.customerName, customer.customerCode) }
                val allColl = collectionDao.observeCollectionsForCustomer(customer.customerId).first()
                    .map { it.toLedgerCollectionDomain() }
                val summary = LedgerValidation.computeFinancialSummary(customer, allTx, allAdv, allColl)

                val dairyProfile = dairyProfileDao.getDairyProfile()?.toDomain()
                val now = System.currentTimeMillis()
                val existing = receiptDao.findBySource(ReceiptType.PAYMENT.name, transactionId)
                val receiptNumber = existing?.receiptNumber ?: allocateNextReceiptNumberLocked(ReceiptType.PAYMENT, now)
                val fileName = existing?.fileName ?: PdfGenerator.buildSafeFileName(
                    prefix = "PaymentReceipt",
                    customerCode = customer.customerCode,
                    dateToken = "${tx.transactionDate}_${receiptNumber}"
                )
                val targetFile = PdfGenerator.resolveReceiptFile(appContext, fileName)

                val generated = pdfGenerator.generatePaymentReceipt(
                    file = targetFile,
                    receiptNumber = receiptNumber,
                    dairyProfile = dairyProfile,
                    customer = customer,
                    paymentTx = tx,
                    remainingMilkPayable = summary.outstandingPayableBalance,
                    language = language
                )
                if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                    runCatching { targetFile.delete() }
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                }

                val payAmount = if (tx.debitAmount > BigDecimal.ZERO) tx.debitAmount else tx.creditAmount
                val savedEntity = if (existing == null) {
                    persistReceiptNumberSequenceLocked(ReceiptType.PAYMENT, receiptNumber, now)
                    val newEntity = ReceiptEntity(
                        receiptNumber = receiptNumber,
                        receiptType = ReceiptType.PAYMENT.name,
                        customerId = customer.customerId,
                        sourceTransactionId = transactionId,
                        periodStartDate = tx.transactionDate,
                        periodEndDate = tx.transactionDate,
                        amountText = payAmount.toPlainString(),
                        rateStatusSnapshot = null,
                        generatedAt = now,
                        fileName = fileName,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.GENERATED.name,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("RCPT")
                    )
                    val id = receiptDao.insert(newEntity)
                    val saved = newEntity.copy(receiptId = id)
                    SyncQueueEnqueuer.enqueueReceipt(database, saved, "CREATE", now)
                    saved
                } else {
                    val updated = existing.copy(
                        amountText = payAmount.toPlainString(),
                        generatedAt = now,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.REGENERATED.name,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { "RCPT_${existing.receiptId}" }
                    )
                    receiptDao.update(updated)
                    SyncQueueEnqueuer.enqueueReceipt(database, updated, "UPDATE", now)
                    updated
                }

                val action = if (existing == null) "PDF_GENERATED" else "RECEIPT_REGENERATED"
                logAuditLocked(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    receiptId = savedEntity.receiptId,
                    receiptNumber = receiptNumber,
                    transactionId = transactionId,
                    action = action,
                    oldValue = existing?.receiptNumber,
                    newValue = "$receiptNumber (${ReceiptType.PAYMENT.name}) -> $fileName",
                    remarks = "Payment ₹${payAmount.toPlainString()}",
                    now = now
                )
                ReceiptResult.Success(
                    savedEntity.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                )
            }
            if (result is ReceiptResult.Success) {
                syncReceiptToCustomerAccountInternal(
                    record = result.data,
                    slipTypeOverride = CloudSlipType.PAYMENT
                )
                SyncScheduler.enqueueImmediateSync(appContext)
            }
            result
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    override suspend fun generateAdvanceReceipt(
        advanceId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        try {
            val result = database.withTransaction {
                val advEntity = advanceDao.getById(advanceId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.ADVANCE_NOT_FOUND)
                val custEntity = customerDao.getCustomerById(advEntity.customerId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
                val customer = custEntity.toLedgerCustomerDomain()
                val advance = advEntity.toDomain(customer.customerName, customer.customerCode)
                val dairyProfile = dairyProfileDao.getDairyProfile()?.toDomain()
                val now = System.currentTimeMillis()

                val existing = receiptDao.findBySource(ReceiptType.ADVANCE.name, advanceId)
                val receiptNumber = existing?.receiptNumber ?: allocateNextReceiptNumberLocked(ReceiptType.ADVANCE, now)
                val fileName = existing?.fileName ?: PdfGenerator.buildSafeFileName(
                    prefix = "AdvanceReceipt",
                    customerCode = customer.customerCode,
                    dateToken = "${advance.advanceDate}_${receiptNumber}"
                )
                val targetFile = PdfGenerator.resolveReceiptFile(appContext, fileName)

                val generated = pdfGenerator.generateAdvanceReceipt(
                    file = targetFile,
                    receiptNumber = receiptNumber,
                    dairyProfile = dairyProfile,
                    customer = customer,
                    advance = advance,
                    language = language
                )
                if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                    runCatching { targetFile.delete() }
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                }

                val savedEntity = if (existing == null) {
                    persistReceiptNumberSequenceLocked(ReceiptType.ADVANCE, receiptNumber, now)
                    val newEntity = ReceiptEntity(
                        receiptNumber = receiptNumber,
                        receiptType = ReceiptType.ADVANCE.name,
                        customerId = customer.customerId,
                        sourceTransactionId = advanceId,
                        periodStartDate = advance.advanceDate,
                        periodEndDate = advance.advanceDate,
                        amountText = advance.originalAmount.toPlainString(),
                        rateStatusSnapshot = null,
                        generatedAt = now,
                        fileName = fileName,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.GENERATED.name,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("RCPT")
                    )
                    val id = receiptDao.insert(newEntity)
                    val saved = newEntity.copy(receiptId = id)
                    SyncQueueEnqueuer.enqueueReceipt(database, saved, "CREATE", now)
                    saved
                } else {
                    val updated = existing.copy(
                        amountText = advance.originalAmount.toPlainString(),
                        generatedAt = now,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.REGENERATED.name,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { "RCPT_${existing.receiptId}" }
                    )
                    receiptDao.update(updated)
                    SyncQueueEnqueuer.enqueueReceipt(database, updated, "UPDATE", now)
                    updated
                }

                val action = if (existing == null) "PDF_GENERATED" else "RECEIPT_REGENERATED"
                logAuditLocked(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    receiptId = savedEntity.receiptId,
                    receiptNumber = receiptNumber,
                    advanceId = advanceId,
                    action = action,
                    oldValue = existing?.receiptNumber,
                    newValue = "$receiptNumber (${ReceiptType.ADVANCE.name}) -> $fileName",
                    remarks = "Advance ₹${advance.originalAmount.toPlainString()}",
                    now = now
                )
                ReceiptResult.Success(
                    savedEntity.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                )
            }
            if (result is ReceiptResult.Success) {
                syncReceiptToCustomerAccountInternal(
                    record = result.data,
                    slipTypeOverride = CloudSlipType.ADVANCE
                )
                SyncScheduler.enqueueImmediateSync(appContext)
            }
            result
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    override suspend fun generateCustomerStatementReceipt(
        customerId: Long,
        startDate: String?,
        endDate: String?,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        val statement = ledgerRepository.getCustomerStatementData(customerId, startDate, endDate)
            ?: return@withContext ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
        val customer = statement.summary.customer

        try {
            val result = database.withTransaction {
                val now = System.currentTimeMillis()
                val receiptNumber = allocateNextReceiptNumberLocked(ReceiptType.CUSTOMER_LEDGER_STATEMENT, now)
                val dateToken = "${startDate ?: "ALL"}_${endDate ?: DateTimeFormatterUtil.todayIsoDate(now)}_${receiptNumber}"
                val fileName = PdfGenerator.buildSafeFileName(
                    prefix = "LedgerStatement",
                    customerCode = customer.customerCode,
                    dateToken = dateToken
                )
                val targetFile = PdfGenerator.resolveReceiptFile(appContext, fileName)

                val generated = pdfGenerator.generateCustomerLedgerStatement(
                    file = targetFile,
                    receiptNumber = receiptNumber,
                    statement = statement,
                    language = language
                )
                if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                    runCatching { targetFile.delete() }
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                }

                persistReceiptNumberSequenceLocked(ReceiptType.CUSTOMER_LEDGER_STATEMENT, receiptNumber, now)
                val newEntity = ReceiptEntity(
                    receiptNumber = receiptNumber,
                    receiptType = ReceiptType.CUSTOMER_LEDGER_STATEMENT.name,
                    customerId = customer.customerId,
                    sourceTransactionId = null,
                    periodStartDate = startDate ?: customer.accountStartDate,
                    periodEndDate = endDate ?: DateTimeFormatterUtil.todayIsoDate(now),
                    amountText = statement.closingPayableBalance.toPlainString(),
                    rateStatusSnapshot = null,
                    generatedAt = now,
                    fileName = fileName,
                    fileUri = targetFile.absolutePath,
                    status = ReceiptStatus.GENERATED.name,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("RCPT")
                )
                val id = receiptDao.insert(newEntity)
                val savedEntity = newEntity.copy(receiptId = id)
                SyncQueueEnqueuer.enqueueReceipt(database, savedEntity, "CREATE", now)

                logAuditLocked(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    receiptId = savedEntity.receiptId,
                    receiptNumber = receiptNumber,
                    action = "PDF_GENERATED",
                    oldValue = null,
                    newValue = "$receiptNumber (${ReceiptType.CUSTOMER_LEDGER_STATEMENT.name}) -> $fileName",
                    remarks = "Closing Payable ₹${statement.closingPayableBalance.toPlainString()}",
                    now = now
                )
                ReceiptResult.Success(
                    savedEntity.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                )
            }
            if (result is ReceiptResult.Success) {
                syncReceiptToCustomerAccountInternal(
                    record = result.data,
                    slipTypeOverride = CloudSlipType.CUSTOMER_LEDGER_STATEMENT
                )
                SyncScheduler.enqueueImmediateSync(appContext)
            }
            result
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    override suspend fun generateMonthlyStatementReceipt(
        customerId: Long,
        month: Int,
        year: Int,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        if (month !in 1..12 || year !in 2000..2100) {
            return@withContext ReceiptResult.Failure(ReceiptError.INVALID_MONTH_YEAR)
        }
        val monthly = getMonthlyStatementData(customerId, month, year)
            ?: return@withContext ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
        val customer = monthly.customer

        try {
            val result = database.withTransaction {
                val now = System.currentTimeMillis()
                val receiptNumber = allocateNextReceiptNumberLocked(ReceiptType.MONTHLY_STATEMENT, now)
                val periodToken = String.format(Locale.US, "%04d_%02d_%s", year, month, receiptNumber)
                val fileName = PdfGenerator.buildSafeFileName(
                    prefix = "MonthlyStatement",
                    customerCode = customer.customerCode,
                    dateToken = periodToken
                )
                val targetFile = PdfGenerator.resolveReceiptFile(appContext, fileName)

                val generated = pdfGenerator.generateMonthlyStatement(
                    file = targetFile,
                    receiptNumber = receiptNumber,
                    monthly = monthly,
                    language = language
                )
                if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                    runCatching { targetFile.delete() }
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                }

                persistReceiptNumberSequenceLocked(ReceiptType.MONTHLY_STATEMENT, receiptNumber, now)
                val newEntity = ReceiptEntity(
                    receiptNumber = receiptNumber,
                    receiptType = ReceiptType.MONTHLY_STATEMENT.name,
                    customerId = customer.customerId,
                    sourceTransactionId = null,
                    periodStartDate = monthly.startDate,
                    periodEndDate = monthly.endDate,
                    amountText = monthly.closingOutstandingPayable.toPlainString(),
                    rateStatusSnapshot = if (monthly.pendingRateCount > 0) RateStatus.PENDING.name else RateStatus.CALCULATED.name,
                    generatedAt = now,
                    fileName = fileName,
                    fileUri = targetFile.absolutePath,
                    status = ReceiptStatus.GENERATED.name,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("RCPT")
                )
                val id = receiptDao.insert(newEntity)
                val savedEntity = newEntity.copy(receiptId = id)
                SyncQueueEnqueuer.enqueueReceipt(database, savedEntity, "CREATE", now)

                logAuditLocked(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    receiptId = savedEntity.receiptId,
                    receiptNumber = receiptNumber,
                    action = "PDF_GENERATED",
                    oldValue = null,
                    newValue = "$receiptNumber (${ReceiptType.MONTHLY_STATEMENT.name}) -> $fileName",
                    remarks = String.format(
                        Locale.US,
                        "Month %02d/%04d • Confirmed ₹%s",
                        month,
                        year,
                        monthly.totalConfirmedMilkAmount.toPlainString()
                    ),
                    now = now
                )
                ReceiptResult.Success(
                    savedEntity.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                )
            }
            if (result is ReceiptResult.Success) {
                syncReceiptToCustomerAccountInternal(
                    record = result.data,
                    slipTypeOverride = CloudSlipType.MONTHLY_STATEMENT
                )
                SyncScheduler.enqueueImmediateSync(appContext)
            }
            result
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    override suspend fun generateTenDayMilkSlipReceipt(
        customerId: Long,
        startDate: String,
        endDate: String,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        val slip = getTenDayMilkSlipData(customerId, startDate, endDate)
            ?: return@withContext ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
        val customer = slip.customer

        try {
            val result = database.withTransaction {
                val now = System.currentTimeMillis()
                val receiptNumber = allocateNextReceiptNumberLocked(ReceiptType.CUSTOMER_LEDGER_STATEMENT, now)
                val dateToken = "${startDate}_${endDate}_${receiptNumber}"
                val fileName = PdfGenerator.buildSafeFileName(
                    prefix = "TenDaySlip",
                    customerCode = customer.customerCode,
                    dateToken = dateToken
                )
                val targetFile = PdfGenerator.resolveReceiptFile(appContext, fileName)
                val slipWithNo = slip.copy(billNumber = receiptNumber)

                val generated = pdfGenerator.generateTenDayMilkSlipPdf(
                    file = targetFile,
                    receiptNumber = receiptNumber,
                    slip = slipWithNo,
                    language = language
                )
                if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                    runCatching { targetFile.delete() }
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                }

                persistReceiptNumberSequenceLocked(ReceiptType.CUSTOMER_LEDGER_STATEMENT, receiptNumber, now)
                val newEntity = ReceiptEntity(
                    receiptNumber = receiptNumber,
                    receiptType = ReceiptType.CUSTOMER_LEDGER_STATEMENT.name,
                    customerId = customer.customerId,
                    sourceTransactionId = null,
                    periodStartDate = startDate,
                    periodEndDate = endDate,
                    amountText = slip.periodNetPayable.toPlainString(),
                    rateStatusSnapshot = if (slip.pendingRateCount > 0) RateStatus.PENDING.name else RateStatus.CALCULATED.name,
                    generatedAt = now,
                    fileName = fileName,
                    fileUri = targetFile.absolutePath,
                    status = ReceiptStatus.GENERATED.name,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("RCPT")
                )
                val id = receiptDao.insert(newEntity)
                val savedEntity = newEntity.copy(receiptId = id)
                SyncQueueEnqueuer.enqueueReceipt(database, savedEntity, "CREATE", now)

                logAuditLocked(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    receiptId = savedEntity.receiptId,
                    receiptNumber = receiptNumber,
                    action = "PDF_GENERATED",
                    oldValue = null,
                    newValue = "$receiptNumber (10-Day Milk Bill $startDate..$endDate) -> $fileName",
                    remarks = "Milk ₹${slip.periodMilkAmount.toPlainString()} | Net Payable ₹${slip.periodNetPayable.toPlainString()}",
                    now = now
                )
                ReceiptResult.Success(
                    savedEntity.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                )
            }
            if (result is ReceiptResult.Success) {
                syncReceiptToCustomerAccountInternal(
                    record = result.data,
                    slipTypeOverride = CloudSlipType.TEN_DAY_SLIP,
                    milkTypeOverride = customer.milkType.name,
                    sessionOverride = "ALL"
                )
                SyncScheduler.enqueueImmediateSync(appContext)
            }
            result
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    override suspend fun regenerateReceipt(
        receiptId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        val existing = receiptDao.getById(receiptId)
            ?: return@withContext ReceiptResult.Failure(ReceiptError.RECEIPT_NOT_FOUND)
        val type = ReceiptType.fromCode(existing.receiptType)

        return@withContext when (type) {
            ReceiptType.MILK_COLLECTION -> {
                val srcId = existing.sourceTransactionId
                    ?: return@withContext ReceiptResult.Failure(ReceiptError.COLLECTION_NOT_FOUND)
                generateMilkCollectionReceipt(srcId, language)
            }

            ReceiptType.PAYMENT -> {
                val srcId = existing.sourceTransactionId
                    ?: return@withContext ReceiptResult.Failure(ReceiptError.PAYMENT_NOT_FOUND)
                generatePaymentReceipt(srcId, language)
            }

            ReceiptType.ADVANCE -> {
                val srcId = existing.sourceTransactionId
                    ?: return@withContext ReceiptResult.Failure(ReceiptError.ADVANCE_NOT_FOUND)
                generateAdvanceReceipt(srcId, language)
            }

            ReceiptType.CUSTOMER_LEDGER_STATEMENT -> {
                regenerateExistingStatementReceipt(existing, language)
            }

            ReceiptType.MONTHLY_STATEMENT -> {
                regenerateExistingMonthlyReceipt(existing, language)
            }

            ReceiptType.ANIMAL_FEED_SALE -> {
                val srcId = existing.sourceTransactionId
                    ?: return@withContext ReceiptResult.Failure(ReceiptError.RECEIPT_NOT_FOUND)
                generateFeedSaleReceipt(srcId, language)
            }

            ReceiptType.ANIMAL_FEED_PAYMENT -> {
                val srcId = existing.sourceTransactionId
                    ?: return@withContext ReceiptResult.Failure(ReceiptError.PAYMENT_NOT_FOUND)
                generateFeedPaymentReceipt(srcId, language)
            }
        }
    }

    override suspend fun generateFeedSaleReceipt(
        orderId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        try {
            val result = database.withTransaction {
                val orderEntity = feedDao.getOrderById(orderId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.RECEIPT_NOT_FOUND)
                val orderItems = feedDao.getOrderItems(orderId).map { it.toDomain() }
                val order = orderEntity.toDomain(orderItems)
                val custEntity = customerDao.getCustomerById(order.customerId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
                val customer = custEntity.toLedgerCustomerDomain()
                val dairyProfile = dairyProfileDao.getDairyProfileByOwnerId(order.ownerId)?.toDomain()
                    ?: dairyProfileDao.getDairyProfile()?.toDomain()
                val now = System.currentTimeMillis()

                val existing = receiptDao.findBySource(ReceiptType.ANIMAL_FEED_SALE.name, orderId)
                val receiptNumber = existing?.receiptNumber ?: allocateNextReceiptNumberLocked(ReceiptType.ANIMAL_FEED_SALE, now)
                val fileName = existing?.fileName ?: PdfGenerator.buildSafeFileName(
                    prefix = "FeedSaleReceipt",
                    customerCode = customer.customerCode,
                    dateToken = "${order.saleDate}_${receiptNumber}"
                )
                val targetFile = PdfGenerator.resolveReceiptFile(appContext, fileName)

                val generated = feedPdfGenerator.generateFeedSaleReceiptPdf(
                    file = targetFile,
                    receiptNumber = receiptNumber,
                    dairyProfile = dairyProfile,
                    customer = customer,
                    order = order,
                    language = language
                )
                if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                    runCatching { targetFile.delete() }
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                }

                val savedEntity = if (existing == null) {
                    persistReceiptNumberSequenceLocked(ReceiptType.ANIMAL_FEED_SALE, receiptNumber, now)
                    val newEntity = ReceiptEntity(
                        receiptNumber = receiptNumber,
                        receiptType = ReceiptType.ANIMAL_FEED_SALE.name,
                        customerId = customer.customerId,
                        sourceTransactionId = orderId,
                        periodStartDate = order.saleDate,
                        periodEndDate = order.saleDate,
                        amountText = order.totalAmount.toPlainString(),
                        rateStatusSnapshot = order.settlementMode.name,
                        generatedAt = now,
                        fileName = fileName,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.GENERATED.name,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("RCPT")
                    )
                    val id = receiptDao.insert(newEntity)
                    val saved = newEntity.copy(receiptId = id)
                    SyncQueueEnqueuer.enqueueReceipt(database, saved, "CREATE", now)
                    saved
                } else {
                    val updated = existing.copy(
                        amountText = order.totalAmount.toPlainString(),
                        rateStatusSnapshot = order.settlementMode.name,
                        generatedAt = now,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.REGENERATED.name,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { "RCPT_${existing.receiptId}" }
                    )
                    receiptDao.update(updated)
                    SyncQueueEnqueuer.enqueueReceipt(database, updated, "UPDATE", now)
                    updated
                }

                val action = if (existing == null) "PDF_GENERATED" else "RECEIPT_REGENERATED"
                logAuditLocked(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    receiptId = savedEntity.receiptId,
                    receiptNumber = receiptNumber,
                    action = action,
                    oldValue = existing?.receiptNumber,
                    newValue = "$receiptNumber (${ReceiptType.ANIMAL_FEED_SALE.name}) -> $fileName",
                    remarks = "Feed Order ${order.orderNumber} ₹${order.totalAmount.toPlainString()}",
                    now = now
                )
                ReceiptResult.Success(
                    savedEntity.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                )
            }
            if (result is ReceiptResult.Success) {
                syncReceiptToCustomerAccountInternal(
                    record = result.data,
                    slipTypeOverride = CloudSlipType.ANIMAL_FEED_SALE
                )
                SyncScheduler.enqueueImmediateSync(appContext)
            }
            result
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    override suspend fun generateFeedPaymentReceipt(
        paymentId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        try {
            val result = database.withTransaction {
                val paymentEntity = feedDao.getPaymentById(paymentId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.PAYMENT_NOT_FOUND)
                val payment = paymentEntity.toDomain()
                val custEntity = customerDao.getCustomerById(payment.customerId)
                    ?: return@withTransaction ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
                val customer = custEntity.toLedgerCustomerDomain()
                val dairyProfile = dairyProfileDao.getDairyProfileByOwnerId(payment.ownerId)?.toDomain()
                    ?: dairyProfileDao.getDairyProfile()?.toDomain()

                val allOrders = feedDao.getOrdersSnapshot(payment.ownerId, payment.dairyId)
                    .filter { it.customerId == customer.customerId }
                    .map { it.toDomain(feedDao.getOrderItems(it.orderId).map { item -> item.toDomain() }) }
                val allPayments = feedDao.getPaymentsSnapshot(payment.ownerId, payment.dairyId)
                    .filter { it.customerId == customer.customerId }
                    .map { it.toDomain() }
                val legacySales = legacyFeedDao.observeAllActive().first()
                    .filter { it.customerId == customer.customerId }
                    .map { it.toLegacyFeedDomain() }
                val custSummary = com.omkar.dairy.domain.usecase.AnimalFeedValidation.computeCustomerSummaries(
                    customers = listOf(customer),
                    orders = allOrders,
                    payments = allPayments,
                    legacySales = legacySales
                ).first()

                val now = System.currentTimeMillis()
                val existing = receiptDao.findBySource(ReceiptType.ANIMAL_FEED_PAYMENT.name, paymentId)
                val receiptNumber = existing?.receiptNumber ?: allocateNextReceiptNumberLocked(ReceiptType.ANIMAL_FEED_PAYMENT, now)
                val fileName = existing?.fileName ?: PdfGenerator.buildSafeFileName(
                    prefix = "FeedPaymentReceipt",
                    customerCode = customer.customerCode,
                    dateToken = "${payment.paymentDate}_${receiptNumber}"
                )
                val targetFile = PdfGenerator.resolveReceiptFile(appContext, fileName)

                val generated = feedPdfGenerator.generateFeedPaymentReceiptPdf(
                    file = targetFile,
                    receiptNumber = receiptNumber,
                    dairyProfile = dairyProfile,
                    customer = customer,
                    payment = payment,
                    remainingDueAfterPayment = custSummary.outstandingDueAmount,
                    language = language
                )
                if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                    runCatching { targetFile.delete() }
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                }

                val savedEntity = if (existing == null) {
                    persistReceiptNumberSequenceLocked(ReceiptType.ANIMAL_FEED_PAYMENT, receiptNumber, now)
                    val newEntity = ReceiptEntity(
                        receiptNumber = receiptNumber,
                        receiptType = ReceiptType.ANIMAL_FEED_PAYMENT.name,
                        customerId = customer.customerId,
                        sourceTransactionId = paymentId,
                        periodStartDate = payment.paymentDate,
                        periodEndDate = payment.paymentDate,
                        amountText = payment.amount.toPlainString(),
                        rateStatusSnapshot = payment.status.name,
                        generatedAt = now,
                        fileName = fileName,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.GENERATED.name,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("RCPT")
                    )
                    val id = receiptDao.insert(newEntity)
                    val saved = newEntity.copy(receiptId = id)
                    SyncQueueEnqueuer.enqueueReceipt(database, saved, "CREATE", now)
                    saved
                } else {
                    val updated = existing.copy(
                        amountText = payment.amount.toPlainString(),
                        rateStatusSnapshot = payment.status.name,
                        generatedAt = now,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.REGENERATED.name,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { "RCPT_${existing.receiptId}" }
                    )
                    receiptDao.update(updated)
                    SyncQueueEnqueuer.enqueueReceipt(database, updated, "UPDATE", now)
                    updated
                }

                val action = if (existing == null) "PDF_GENERATED" else "RECEIPT_REGENERATED"
                logAuditLocked(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    receiptId = savedEntity.receiptId,
                    receiptNumber = receiptNumber,
                    action = action,
                    oldValue = existing?.receiptNumber,
                    newValue = "$receiptNumber (${ReceiptType.ANIMAL_FEED_PAYMENT.name}) -> $fileName",
                    remarks = "Feed Payment ${payment.paymentNumber} ₹${payment.amount.toPlainString()}",
                    now = now
                )
                ReceiptResult.Success(
                    savedEntity.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                )
            }
            if (result is ReceiptResult.Success) {
                syncReceiptToCustomerAccountInternal(
                    record = result.data,
                    slipTypeOverride = CloudSlipType.ANIMAL_FEED_PAYMENT
                )
                SyncScheduler.enqueueImmediateSync(appContext)
            }
            result
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    private suspend fun regenerateExistingStatementReceipt(
        existing: ReceiptEntity,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> {
        if (existing.fileName.startsWith("SalarySlip_") &&
            existing.periodStartDate != null &&
            existing.periodEndDate != null
        ) {
            val milkType = if (existing.fileName.contains("BUFFALO")) MilkType.BUFFALO else MilkType.COW
            val slip = getOrBuildSalarySlipsForPeriod(
                existing.customerId,
                existing.periodStartDate,
                existing.periodEndDate
            ).firstOrNull { it.milkType == milkType }
                ?: return ReceiptResult.Failure(ReceiptError.COLLECTION_NOT_FOUND)
            val customer = customerDao.getCustomerById(existing.customerId)?.toLedgerCustomerDomain()
                ?: return ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
            return try {
                val result = database.withTransaction {
                    val now = System.currentTimeMillis()
                    val dairyProfile = dairyProfileDao.getDairyProfile()?.toDomain()
                    val targetFile = PdfGenerator.resolveReceiptFile(appContext, existing.fileName)
                    val generated = pdfGenerator.generateCustomerSalarySlipPdf(
                        file = targetFile,
                        receiptNumber = existing.receiptNumber,
                        dairyProfile = dairyProfile,
                        customer = customer,
                        salarySlip = slip,
                        language = language
                    )
                    if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                        return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                    }
                    val updated = existing.copy(
                        amountText = slip.netPayable.toPlainString(),
                        rateStatusSnapshot = RateStatus.CALCULATED.name,
                        generatedAt = now,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.REGENERATED.name,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { "RCPT_${existing.receiptId}" }
                    )
                    receiptDao.update(updated)
                    SyncQueueEnqueuer.enqueueReceipt(database, updated, "UPDATE", now)
                    logAuditLocked(
                        customerId = customer.customerId,
                        customerCode = customer.customerCode,
                        receiptId = updated.receiptId,
                        receiptNumber = updated.receiptNumber,
                        action = "RECEIPT_REGENERATED",
                        oldValue = existing.fileName,
                        newValue = "${updated.receiptNumber} -> ${updated.fileName}",
                        remarks = "Net Payable ₹${slip.netPayable.toPlainString()}",
                        now = now
                    )
                    ReceiptResult.Success(
                        updated.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                    )
                }
                if (result is ReceiptResult.Success) {
                    syncReceiptToCustomerAccountInternal(
                        record = result.data,
                        slipTypeOverride = if (milkType == MilkType.BUFFALO) CloudSlipType.BUFFALO_SALARY_SLIP else CloudSlipType.COW_SALARY_SLIP,
                        milkTypeOverride = milkType.name,
                        sessionOverride = "ALL"
                    )
                    SyncScheduler.enqueueImmediateSync(appContext)
                }
                result
            } catch (_: Throwable) {
                ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
            }
        }
        if (existing.fileName.startsWith("TenDaySlip_") &&
            existing.periodStartDate != null &&
            existing.periodEndDate != null
        ) {
            val slip = getTenDayMilkSlipData(
                existing.customerId,
                existing.periodStartDate,
                existing.periodEndDate
            ) ?: return ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
            val customer = slip.customer
            return try {
                val result = database.withTransaction {
                    val now = System.currentTimeMillis()
                    val targetFile = PdfGenerator.resolveReceiptFile(appContext, existing.fileName)
                    val generated = pdfGenerator.generateTenDayMilkSlipPdf(
                        file = targetFile,
                        receiptNumber = existing.receiptNumber,
                        slip = slip.copy(billNumber = existing.receiptNumber),
                        language = language
                    )
                    if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                        return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                    }
                    val updated = existing.copy(
                        amountText = slip.periodNetPayable.toPlainString(),
                        rateStatusSnapshot = if (slip.pendingRateCount > 0) RateStatus.PENDING.name else RateStatus.CALCULATED.name,
                        generatedAt = now,
                        fileUri = targetFile.absolutePath,
                        status = ReceiptStatus.REGENERATED.name,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { "RCPT_${existing.receiptId}" }
                    )
                    receiptDao.update(updated)
                    SyncQueueEnqueuer.enqueueReceipt(database, updated, "UPDATE", now)
                    logAuditLocked(
                        customerId = customer.customerId,
                        customerCode = customer.customerCode,
                        receiptId = updated.receiptId,
                        receiptNumber = existing.receiptNumber,
                        action = "RECEIPT_REGENERATED",
                        oldValue = existing.receiptNumber,
                        newValue = "${existing.receiptNumber} (TenDaySlip) -> ${existing.fileName}",
                        remarks = "10-Day milk slip regenerated from live records",
                        now = now
                    )
                    ReceiptResult.Success(
                        updated.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                    )
                }
                if (result is ReceiptResult.Success) {
                    syncReceiptToCustomerAccountInternal(
                        record = result.data,
                        slipTypeOverride = CloudSlipType.TEN_DAY_SLIP,
                        milkTypeOverride = customer.milkType.name,
                        sessionOverride = "ALL"
                    )
                    SyncScheduler.enqueueImmediateSync(appContext)
                }
                result
            } catch (_: Throwable) {
                ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
            }
        }

        val statement = ledgerRepository.getCustomerStatementData(
            existing.customerId,
            existing.periodStartDate,
            existing.periodEndDate
        ) ?: return ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
        val customer = statement.summary.customer

        return try {
            val result = database.withTransaction {
                val now = System.currentTimeMillis()
                val targetFile = PdfGenerator.resolveReceiptFile(appContext, existing.fileName)
                val generated = pdfGenerator.generateCustomerLedgerStatement(
                    file = targetFile,
                    receiptNumber = existing.receiptNumber,
                    statement = statement,
                    language = language
                )
                if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                }
                val updated = existing.copy(
                    amountText = statement.closingPayableBalance.toPlainString(),
                    generatedAt = now,
                    fileUri = targetFile.absolutePath,
                    status = ReceiptStatus.REGENERATED.name,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "RCPT_${existing.receiptId}" }
                )
                receiptDao.update(updated)
                SyncQueueEnqueuer.enqueueReceipt(database, updated, "UPDATE", now)
                logAuditLocked(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    receiptId = updated.receiptId,
                    receiptNumber = existing.receiptNumber,
                    action = "RECEIPT_REGENERATED",
                    oldValue = existing.receiptNumber,
                    newValue = "${existing.receiptNumber} (${existing.receiptType}) -> ${existing.fileName}",
                    remarks = "Statement regenerated from live ledger",
                    now = now
                )
                ReceiptResult.Success(
                    updated.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                )
            }
            if (result is ReceiptResult.Success) {
                syncReceiptToCustomerAccountInternal(
                    record = result.data,
                    slipTypeOverride = CloudSlipType.CUSTOMER_LEDGER_STATEMENT
                )
                SyncScheduler.enqueueImmediateSync(appContext)
            }
            result
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    private suspend fun regenerateExistingMonthlyReceipt(
        existing: ReceiptEntity,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord> {
        val parts = existing.periodStartDate?.split("-")
        val year = parts?.getOrNull(0)?.toIntOrNull()
        val month = parts?.getOrNull(1)?.toIntOrNull()
        if (year == null || month == null) {
            return ReceiptResult.Failure(ReceiptError.INVALID_MONTH_YEAR)
        }
        val monthly = getMonthlyStatementData(existing.customerId, month, year)
            ?: return ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
        val customer = monthly.customer

        return try {
            val result = database.withTransaction {
                val now = System.currentTimeMillis()
                val targetFile = PdfGenerator.resolveReceiptFile(appContext, existing.fileName)
                val generated = pdfGenerator.generateMonthlyStatement(
                    file = targetFile,
                    receiptNumber = existing.receiptNumber,
                    monthly = monthly,
                    language = language
                )
                if (!generated || !targetFile.exists() || targetFile.length() <= 0L) {
                    return@withTransaction ReceiptResult.Failure(ReceiptError.PDF_GENERATION_FAILED)
                }
                val updated = existing.copy(
                    amountText = monthly.closingOutstandingPayable.toPlainString(),
                    rateStatusSnapshot = if (monthly.pendingRateCount > 0) RateStatus.PENDING.name else RateStatus.CALCULATED.name,
                    generatedAt = now,
                    fileUri = targetFile.absolutePath,
                    status = ReceiptStatus.REGENERATED.name,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "RCPT_${existing.receiptId}" }
                )
                receiptDao.update(updated)
                SyncQueueEnqueuer.enqueueReceipt(database, updated, "UPDATE", now)
                logAuditLocked(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    receiptId = updated.receiptId,
                    receiptNumber = existing.receiptNumber,
                    action = "RECEIPT_REGENERATED",
                    oldValue = existing.receiptNumber,
                    newValue = "${existing.receiptNumber} (${existing.receiptType}) -> ${existing.fileName}",
                    remarks = "Monthly statement regenerated from live records",
                    now = now
                )
                ReceiptResult.Success(
                    updated.toDomain(customer.customerCode, customer.customerName, customer.mobileNumber)
                )
            }
            if (result is ReceiptResult.Success) {
                syncReceiptToCustomerAccountInternal(
                    record = result.data,
                    slipTypeOverride = CloudSlipType.MONTHLY_STATEMENT
                )
                SyncScheduler.enqueueImmediateSync(appContext)
            }
            result
        } catch (_: Throwable) {
            ReceiptResult.Failure(ReceiptError.DATABASE_ERROR)
        }
    }

    override suspend fun markReceiptPreviewed(receiptId: Long) = withContext(Dispatchers.IO) {
        val entity = receiptDao.getById(receiptId) ?: return@withContext
        val now = System.currentTimeMillis()
        database.withTransaction {
            logAuditLocked(
                customerId = entity.customerId,
                receiptId = entity.receiptId,
                receiptNumber = entity.receiptNumber,
                action = "RECEIPT_PREVIEWED",
                oldValue = null,
                newValue = "${entity.receiptNumber} (${entity.fileName})",
                remarks = "PDF preview opened",
                now = now
            )
        }
    }

    override suspend fun saveReceiptCopyToUri(
        receiptId: Long,
        destinationUriString: String
    ): ReceiptResult<ReceiptRecord> = withContext(Dispatchers.IO) {
        val existing = receiptDao.getById(receiptId)
            ?: return@withContext ReceiptResult.Failure(ReceiptError.RECEIPT_NOT_FOUND)
        val sourceFile = existing.fileUri?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
            ?: PdfGenerator.resolveReceiptFile(appContext, existing.fileName).takeIf { it.exists() && it.length() > 0L }
            ?: return@withContext ReceiptResult.Failure(ReceiptError.FILE_NOT_AVAILABLE)

        val destUri = runCatching { Uri.parse(destinationUriString) }.getOrNull()
            ?: return@withContext ReceiptResult.Failure(ReceiptError.FILE_SAVE_FAILED)

        val copied = runCatching {
            appContext.contentResolver.openOutputStream(destUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
                out.flush()
            } ?: error("Null output stream")
            true
        }.getOrDefault(false)

        if (!copied) {
            return@withContext ReceiptResult.Failure(ReceiptError.FILE_SAVE_FAILED)
        }

        val cust = customerDao.getCustomerById(existing.customerId)
        val now = System.currentTimeMillis()
        val updated = database.withTransaction {
            val entity = existing.copy(
                fileUri = sourceFile.absolutePath,
                status = ReceiptStatus.SAVED.name,
                recordVersion = existing.recordVersion + 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = existing.syncUuid.ifBlank { "RCPT_${existing.receiptId}" }
            )
            receiptDao.update(entity)
            SyncQueueEnqueuer.enqueueReceipt(database, entity, "UPDATE", now)
            logAuditLocked(
                customerId = existing.customerId,
                customerCode = cust?.customerCode,
                receiptId = entity.receiptId,
                receiptNumber = entity.receiptNumber,
                action = "PDF_SAVED",
                oldValue = existing.status,
                newValue = "${existing.receiptNumber} -> $destinationUriString",
                remarks = "Saved via Storage Access Framework",
                now = now
            )
            entity
        }
        SyncScheduler.enqueueImmediateSync(appContext)
        ReceiptResult.Success(
            updated.toDomain(
                customerCode = cust?.customerCode ?: "",
                customerName = cust?.customerName ?: "",
                customerMobile = cust?.mobileNumber ?: ""
            )
        )
    }

    override suspend fun recordShareInitiated(
        customerId: Long,
        receiptId: Long?,
        channel: ShareChannel,
        recipientMobile: String?,
        summary: String
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val action = when (channel) {
            ShareChannel.WHATSAPP -> "WHATSAPP_SHARE_INITIATED"
            ShareChannel.SMS -> "SMS_SHARE_INITIATED"
            ShareChannel.CHOOSER -> "SHARESHEET_SHARE_INITIATED"
        }
        database.withTransaction {
            var rNum: String? = null
            if (receiptId != null) {
                receiptDao.getById(receiptId)?.let { existing ->
                    rNum = existing.receiptNumber
                    val updated = existing.copy(
                        status = ReceiptStatus.SHARED.name,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { "RCPT_${existing.receiptId}" }
                    )
                    receiptDao.update(updated)
                    SyncQueueEnqueuer.enqueueReceipt(database, updated, "UPDATE", now)
                }
            }
            logAuditLocked(
                customerId = customerId,
                receiptId = receiptId,
                receiptNumber = rNum,
                action = action,
                oldValue = recipientMobile?.takeIf { it.isNotBlank() },
                newValue = summary.take(160),
                remarks = "User initiated share flow; delivery not auto-claimed",
                now = now
            )
        }
    }

    override suspend fun buildShareDraftForCollection(
        collectionId: Long,
        channel: ShareChannel
    ): ShareMessageDraft? = withContext(Dispatchers.IO) {
        val coll = collectionDao.getById(collectionId)?.toLedgerCollectionDomain() ?: return@withContext null
        val cust = customerDao.getCustomerById(coll.customerId)?.toLedgerCustomerDomain()
        val dairy = dairyProfileDao.getDairyProfile()?.toDomain()
        val receipt = receiptDao.findBySource(ReceiptType.MILK_COLLECTION.name, collectionId)
        val validUri = receipt?.fileUri?.takeIf { File(it).exists() }
        MessageTemplateProvider.buildCollectionDraft(
            dairyProfile = dairy,
            customer = cust,
            collection = coll,
            channel = channel,
            receiptId = receipt?.receiptId,
            pdfFileUri = validUri
        )
    }

    override suspend fun buildShareDraftForPayment(
        transactionId: Long,
        channel: ShareChannel
    ): ShareMessageDraft? = withContext(Dispatchers.IO) {
        val txEntity = ledgerDao.getById(transactionId) ?: return@withContext null
        val tx = txEntity.toDomain()
        val cust = customerDao.getCustomerById(tx.customerId)?.toLedgerCustomerDomain() ?: return@withContext null
        val allTx = ledgerDao.getTransactionsForCustomer(cust.customerId).map { it.toDomain() }
        val allAdv = advanceDao.observeAdvancesForCustomer(cust.customerId).first()
            .map { it.toDomain(cust.customerName, cust.customerCode) }
        val allColl = collectionDao.observeCollectionsForCustomer(cust.customerId).first()
            .map { it.toLedgerCollectionDomain() }
        val summary = LedgerValidation.computeFinancialSummary(cust, allTx, allAdv, allColl)
        val dairy = dairyProfileDao.getDairyProfile()?.toDomain()
        val receipt = receiptDao.findBySource(ReceiptType.PAYMENT.name, transactionId)
        val validUri = receipt?.fileUri?.takeIf { File(it).exists() }
        MessageTemplateProvider.buildPaymentDraft(
            dairyProfile = dairy,
            customer = cust,
            paymentTx = tx,
            updatedOutstanding = summary.outstandingPayableBalance,
            channel = channel,
            receiptId = receipt?.receiptId,
            pdfFileUri = validUri
        )
    }

    override suspend fun buildShareDraftForAdvance(
        advanceId: Long,
        channel: ShareChannel
    ): ShareMessageDraft? = withContext(Dispatchers.IO) {
        val advEntity = advanceDao.getById(advanceId) ?: return@withContext null
        val cust = customerDao.getCustomerById(advEntity.customerId)?.toLedgerCustomerDomain() ?: return@withContext null
        val adv = advEntity.toDomain(cust.customerName, cust.customerCode)
        val dairy = dairyProfileDao.getDairyProfile()?.toDomain()
        val receipt = receiptDao.findBySource(ReceiptType.ADVANCE.name, advanceId)
        val validUri = receipt?.fileUri?.takeIf { File(it).exists() }
        MessageTemplateProvider.buildAdvanceDraft(
            dairyProfile = dairy,
            customer = cust,
            advance = adv,
            channel = channel,
            receiptId = receipt?.receiptId,
            pdfFileUri = validUri
        )
    }

    override suspend fun buildShareDraftForLedgerSummary(
        customerId: Long,
        startDate: String?,
        endDate: String?,
        channel: ShareChannel
    ): ShareMessageDraft? = withContext(Dispatchers.IO) {
        val statement = ledgerRepository.getCustomerStatementData(customerId, startDate, endDate)
            ?: return@withContext null
        MessageTemplateProvider.buildLedgerSummaryDraft(
            statement = statement,
            channel = channel
        )
    }

    override suspend fun buildShareDraftForMonthlyStatement(
        customerId: Long,
        month: Int,
        year: Int,
        channel: ShareChannel
    ): ShareMessageDraft? = withContext(Dispatchers.IO) {
        val monthly = getMonthlyStatementData(customerId, month, year) ?: return@withContext null
        MessageTemplateProvider.buildMonthlyStatementDraft(
            monthly = monthly,
            channel = channel
        )
    }

    override suspend fun buildShareDraftForReceipt(
        receiptId: Long,
        channel: ShareChannel
    ): ShareMessageDraft? = withContext(Dispatchers.IO) {
        val entity = receiptDao.getById(receiptId) ?: return@withContext null
        val validUri = entity.fileUri?.takeIf { File(it).exists() }
        val draft = when (ReceiptType.fromCode(entity.receiptType)) {
            ReceiptType.MILK_COLLECTION -> entity.sourceTransactionId?.let {
                buildShareDraftForCollection(it, channel)
            }

            ReceiptType.PAYMENT -> entity.sourceTransactionId?.let {
                buildShareDraftForPayment(it, channel)
            }

            ReceiptType.ADVANCE -> entity.sourceTransactionId?.let {
                buildShareDraftForAdvance(it, channel)
            }

            ReceiptType.CUSTOMER_LEDGER_STATEMENT -> {
                buildShareDraftForLedgerSummary(
                    customerId = entity.customerId,
                    startDate = entity.periodStartDate,
                    endDate = entity.periodEndDate,
                    channel = channel
                )
            }

            ReceiptType.MONTHLY_STATEMENT -> {
                val parts = entity.periodStartDate?.split("-")
                val y = parts?.getOrNull(0)?.toIntOrNull()
                val m = parts?.getOrNull(1)?.toIntOrNull()
                if (y != null && m != null) {
                    buildShareDraftForMonthlyStatement(entity.customerId, m, y, channel)
                } else {
                    buildShareDraftForLedgerSummary(
                        customerId = entity.customerId,
                        startDate = entity.periodStartDate,
                        endDate = entity.periodEndDate,
                        channel = channel
                    )
                }
            }

            ReceiptType.ANIMAL_FEED_SALE -> entity.sourceTransactionId?.let {
                buildShareDraftForFeedSale(it, channel)
            }

            ReceiptType.ANIMAL_FEED_PAYMENT -> entity.sourceTransactionId?.let {
                buildShareDraftForFeedPayment(it, channel)
            }
        }
        draft?.copy(
            sourceReceiptId = entity.receiptId,
            pdfFileUri = validUri ?: draft.pdfFileUri
        )
    }

    override suspend fun buildShareDraftForFeedSale(
        orderId: Long,
        channel: ShareChannel
    ): ShareMessageDraft? = withContext(Dispatchers.IO) {
        val orderEntity = feedDao.getOrderById(orderId) ?: return@withContext null
        val order = orderEntity.toDomain(feedDao.getOrderItems(orderId).map { it.toDomain() })
        val cust = customerDao.getCustomerById(order.customerId)?.toLedgerCustomerDomain() ?: return@withContext null
        val dairy = dairyProfileDao.getDairyProfileByOwnerId(order.ownerId)?.toDomain()
            ?: dairyProfileDao.getDairyProfile()?.toDomain()
        val receipt = receiptDao.findBySource(ReceiptType.ANIMAL_FEED_SALE.name, orderId)
        val validUri = receipt?.fileUri?.takeIf { File(it).exists() }
        MessageTemplateProvider.buildFeedSaleDraft(
            dairyProfile = dairy,
            customer = cust,
            order = order,
            channel = channel,
            receiptId = receipt?.receiptId,
            pdfFileUri = validUri
        )
    }

    override suspend fun buildShareDraftForFeedPayment(
        paymentId: Long,
        channel: ShareChannel
    ): ShareMessageDraft? = withContext(Dispatchers.IO) {
        val paymentEntity = feedDao.getPaymentById(paymentId) ?: return@withContext null
        val payment = paymentEntity.toDomain()
        val cust = customerDao.getCustomerById(payment.customerId)?.toLedgerCustomerDomain() ?: return@withContext null
        val dairy = dairyProfileDao.getDairyProfileByOwnerId(payment.ownerId)?.toDomain()
            ?: dairyProfileDao.getDairyProfile()?.toDomain()
        val allOrders = feedDao.getOrdersSnapshot(payment.ownerId, payment.dairyId)
            .filter { it.customerId == cust.customerId }
            .map { it.toDomain(feedDao.getOrderItems(it.orderId).map { item -> item.toDomain() }) }
        val allPayments = feedDao.getPaymentsSnapshot(payment.ownerId, payment.dairyId)
            .filter { it.customerId == cust.customerId }
            .map { it.toDomain() }
        val legacySales = legacyFeedDao.observeAllActive().first()
            .filter { it.customerId == cust.customerId }
            .map { it.toLegacyFeedDomain() }
        val custSummary = com.omkar.dairy.domain.usecase.AnimalFeedValidation.computeCustomerSummaries(
            customers = listOf(cust),
            orders = allOrders,
            payments = allPayments,
            legacySales = legacySales
        ).first()
        val receipt = receiptDao.findBySource(ReceiptType.ANIMAL_FEED_PAYMENT.name, paymentId)
        val validUri = receipt?.fileUri?.takeIf { File(it).exists() }
        MessageTemplateProvider.buildFeedPaymentDraft(
            dairyProfile = dairy,
            customer = cust,
            payment = payment,
            remainingDueAfterPayment = custSummary.outstandingDueAmount,
            channel = channel,
            receiptId = receipt?.receiptId,
            pdfFileUri = validUri
        )
    }

    private fun prefixForType(type: ReceiptType): String = when (type) {
        ReceiptType.MILK_COLLECTION -> "OMK-MILK"
        ReceiptType.PAYMENT -> "OMK-PAY"
        ReceiptType.ADVANCE -> "OMK-ADV"
        ReceiptType.CUSTOMER_LEDGER_STATEMENT -> "OMK-STMT"
        ReceiptType.MONTHLY_STATEMENT -> "OMK-MTH"
        ReceiptType.ANIMAL_FEED_SALE -> "OMK-FEED"
        ReceiptType.ANIMAL_FEED_PAYMENT -> "OMK-FPAY"
    }

    private suspend fun allocateNextReceiptNumberLocked(type: ReceiptType, nowMillis: Long): String {
        val cal = Calendar.getInstance(Locale.US).apply { timeInMillis = nowMillis }
        val year = cal.get(Calendar.YEAR)
        val seqKey = "${prefixForType(type)}-$year"
        val current = sequenceDao.getSequence(seqKey)?.lastNumber ?: 0L
        var candidate = current + 1L
        while (receiptDao.getByReceiptNumber("$seqKey-${candidate.toString().padStart(5, '0')}") != null) {
            candidate++
        }
        return "$seqKey-${candidate.toString().padStart(5, '0')}"
    }

    private suspend fun persistReceiptNumberSequenceLocked(
        type: ReceiptType,
        receiptNumber: String,
        nowMillis: Long
    ) {
        val cal = Calendar.getInstance(Locale.US).apply { timeInMillis = nowMillis }
        val year = cal.get(Calendar.YEAR)
        val seqKey = "${prefixForType(type)}-$year"
        val numericSuffix = receiptNumber.substringAfterLast('-').toLongOrNull() ?: 1L
        val current = sequenceDao.getSequence(seqKey)?.lastNumber ?: 0L
        if (numericSuffix > current) {
            sequenceDao.upsert(ReceiptSequenceEntity(sequenceKey = seqKey, lastNumber = numericSuffix))
        }
    }

    private suspend fun isSequenceStored(type: ReceiptType, receiptNumber: String): Boolean {
        val seqKey = receiptNumber.substringBeforeLast('-')
        val numericSuffix = receiptNumber.substringAfterLast('-').toLongOrNull() ?: return false
        val current = sequenceDao.getSequence(seqKey)?.lastNumber ?: return false
        return current >= numericSuffix
    }

    private suspend fun logAuditLocked(
        customerId: Long,
        customerCode: String? = null,
        receiptId: Long? = null,
        receiptNumber: String? = null,
        transactionId: Long? = null,
        advanceId: Long? = null,
        action: String,
        oldValue: String?,
        newValue: String?,
        remarks: String?,
        now: Long
    ) {
        val actor = ownerDao.getOwner()?.ownerName ?: "Dairy Owner"
        auditDao.insert(
            LedgerAuditEntity(
                customerId = customerId,
                transactionId = transactionId,
                advanceId = advanceId,
                action = action,
                actorName = actor,
                oldValue = oldValue,
                newValue = newValue,
                remarks = remarks,
                createdAt = now
            )
        )
        activityDao.insertActivity(
            ApplicationActivityEntity(
                action = action,
                description = newValue ?: action,
                createdAt = now,
                customerId = customerId,
                previousValue = oldValue,
                newValue = newValue
            )
        )
        if (action == "PDF_GENERATED" || action == "RECEIPT_REGENERATED" || action == "PDF_SAVED" ||
            action.endsWith("SHARE_INITIATED")
        ) {
            val resolvedCode = customerCode ?: customerDao.getCustomerById(customerId)?.customerCode
            val recKey = when {
                receiptId != null -> "RECEIPT_$receiptId"
                transactionId != null -> "RECEIPT_TX_$transactionId"
                advanceId != null -> "RECEIPT_ADV_$advanceId"
                else -> "RECEIPT_CUST_$customerId"
            }
            val auditEntry = AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.RECEIPT,
                action = AuditActionType.RECEIPT_GENERATED,
                recordId = recKey,
                recordTitle = receiptNumber ?: (newValue ?: action).take(120),
                previousValue = oldValue,
                newValue = newValue,
                diffSummary = newValue ?: action,
                reasonOrRemark = remarks,
                customerId = customerId,
                customerCodeSnapshot = resolvedCode,
                performedByOverride = actor,
                createdAtMillis = now
            )
            SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
        }
    }

    private fun ReceiptEntity.toDomain(
        customerCode: String,
        customerName: String,
        customerMobile: String
    ): ReceiptRecord {
        val resolvedFile = fileUri?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
            ?: PdfGenerator.resolveReceiptFile(appContext, fileName).takeIf { it.exists() && it.length() > 0L }
        return ReceiptRecord(
            receiptId = receiptId,
            receiptNumber = receiptNumber,
            receiptType = ReceiptType.fromCode(receiptType),
            customerId = customerId,
            customerCode = customerCode,
            customerName = customerName,
            customerMobile = customerMobile,
            sourceTransactionId = sourceTransactionId,
            periodStartDate = periodStartDate,
            periodEndDate = periodEndDate,
            amount = amountText?.let { CollectionMoneyCalculator.parseBigDecimalOrNull(it) },
            rateStatusSnapshot = rateStatusSnapshot?.let { RateStatus.fromCode(it) },
            generatedAt = generatedAt,
            fileName = fileName,
            fileUri = resolvedFile?.absolutePath,
            status = ReceiptStatus.fromCode(status)
        )
    }

    private fun DairyProfileEntity.toDomain() = DairyProfile(
        dairyId = dairyId,
        ownerId = ownerId,
        dairyName = dairyName,
        dairyCode = dairyCode,
        ownerName = ownerName,
        mobileNumber = mobileNumber,
        address = address,
        village = village,
        taluka = taluka,
        district = district,
        state = state,
        logoPath = logoPath,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeCloudSlipsForCustomer(customerId: Long): Flow<List<CustomerCloudSlipMetadata>> {
        return customerDao.observeCustomerById(customerId).flatMapLatest { cust ->
            cloudSlipService.observeCustomerSlips((cust?.dairyId ?: 1L).coerceAtLeast(1L), customerId)
        }
    }

    override fun observeAllCloudSlipsForDairy(dairyId: Long): Flow<List<CustomerCloudSlipMetadata>> {
        return cloudSlipService.observeDairySlips(dairyId.coerceAtLeast(1L))
    }

    override suspend fun saveReceiptToCustomerAccount(
        receiptId: Long
    ): ReceiptResult<CloudSlipSaveOutcome> = withContext(Dispatchers.IO) {
        val entity = receiptDao.getById(receiptId)
            ?: return@withContext ReceiptResult.Failure(ReceiptError.RECEIPT_NOT_FOUND)
        val custEntity = customerDao.getCustomerById(entity.customerId)
            ?: return@withContext ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
        val record = entity.toDomain(
            customerCode = custEntity.customerCode,
            customerName = custEntity.customerName,
            customerMobile = custEntity.mobileNumber
        )
        val outcome = syncReceiptToCustomerAccountInternal(record = record)
            ?: return@withContext ReceiptResult.Failure(ReceiptError.FILE_NOT_AVAILABLE)
        ReceiptResult.Success(outcome)
    }

    override suspend fun saveTenDaySlipToCustomerAccount(
        customerId: Long,
        startDate: String,
        endDate: String,
        language: AppLanguage
    ): ReceiptResult<CloudSlipSaveOutcome> = withContext(Dispatchers.IO) {
        val genRes = generateTenDayMilkSlipReceipt(customerId, startDate, endDate, language)
        if (genRes is ReceiptResult.Failure) return@withContext genRes
        val record = (genRes as ReceiptResult.Success).data
        val custEntity = customerDao.getCustomerById(customerId)
            ?: return@withContext ReceiptResult.Failure(ReceiptError.CUSTOMER_NOT_FOUND)
        val outcome = syncReceiptToCustomerAccountInternal(
            record = record,
            slipTypeOverride = CloudSlipType.TEN_DAY_SLIP,
            milkTypeOverride = custEntity.milkType,
            sessionOverride = "ALL"
        ) ?: return@withContext ReceiptResult.Failure(ReceiptError.FILE_NOT_AVAILABLE)
        ReceiptResult.Success(outcome)
    }

    override suspend fun saveSalarySlipToCustomerAccount(
        customerId: Long,
        startDate: String,
        endDate: String,
        milkType: MilkType,
        language: AppLanguage
    ): ReceiptResult<CloudSlipSaveOutcome> = withContext(Dispatchers.IO) {
        val genRes = generateSalarySlipReceipt(customerId, startDate, endDate, milkType, language)
        if (genRes is ReceiptResult.Failure) return@withContext genRes
        val record = (genRes as ReceiptResult.Success).data
        val outcome = syncReceiptToCustomerAccountInternal(
            record = record,
            slipTypeOverride = if (milkType == MilkType.BUFFALO) CloudSlipType.BUFFALO_SALARY_SLIP else CloudSlipType.COW_SALARY_SLIP,
            milkTypeOverride = milkType.name,
            sessionOverride = "ALL"
        ) ?: return@withContext ReceiptResult.Failure(ReceiptError.FILE_NOT_AVAILABLE)
        ReceiptResult.Success(outcome)
    }

    override suspend fun downloadCloudSlipPdf(slipId: String): ReceiptResult<File> =
        withContext(Dispatchers.IO) {
            val file = cloudSlipService.downloadSlipPdf(slipId)
                ?: return@withContext ReceiptResult.Failure(ReceiptError.FILE_NOT_AVAILABLE)
            ReceiptResult.Success(file)
        }

    override suspend fun syncPendingCloudSlips(): Int {
        return cloudSlipService.syncPendingCloudSlips()
    }

    private suspend fun syncReceiptToCustomerAccountInternal(
        record: ReceiptRecord,
        slipTypeOverride: CloudSlipType? = null,
        milkTypeOverride: String? = null,
        sessionOverride: String? = null,
        collectionDateOverride: String? = null
    ): CloudSlipSaveOutcome? {
        val custEntity = customerDao.getCustomerById(record.customerId) ?: return null
        val pdfFile = record.fileUri?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
            ?: PdfGenerator.resolveReceiptFile(appContext, record.fileName).takeIf { it.exists() && it.length() > 0L }
            ?: return null

        val inferredType = slipTypeOverride ?: when {
            record.fileName.startsWith("TenDaySlip_") -> CloudSlipType.TEN_DAY_SLIP
            record.fileName.startsWith("SalarySlip_COW") -> CloudSlipType.COW_SALARY_SLIP
            record.fileName.startsWith("SalarySlip_BUFFALO") -> CloudSlipType.BUFFALO_SALARY_SLIP
            record.receiptType == ReceiptType.MILK_COLLECTION -> CloudSlipType.MILK_COLLECTION
            record.receiptType == ReceiptType.MONTHLY_STATEMENT -> CloudSlipType.MONTHLY_STATEMENT
            record.receiptType == ReceiptType.PAYMENT -> CloudSlipType.PAYMENT
            record.receiptType == ReceiptType.ADVANCE -> CloudSlipType.ADVANCE
            record.receiptType == ReceiptType.ANIMAL_FEED_SALE -> CloudSlipType.ANIMAL_FEED_SALE
            record.receiptType == ReceiptType.ANIMAL_FEED_PAYMENT -> CloudSlipType.ANIMAL_FEED_PAYMENT
            else -> CloudSlipType.CUSTOMER_LEDGER_STATEMENT
        }

        val collEntity = if (inferredType == CloudSlipType.MILK_COLLECTION && record.sourceTransactionId != null) {
            collectionDao.getById(record.sourceTransactionId)
        } else {
            null
        }

        val resolvedMilkType = milkTypeOverride ?: when (inferredType) {
            CloudSlipType.COW_SALARY_SLIP -> MilkType.COW.name
            CloudSlipType.BUFFALO_SALARY_SLIP -> MilkType.BUFFALO.name
            CloudSlipType.MILK_COLLECTION -> collEntity?.milkType ?: custEntity.milkType
            else -> custEntity.milkType
        }
        val resolvedSession = sessionOverride ?: collEntity?.session ?: "ALL"
        val resolvedCollDate = collectionDateOverride ?: collEntity?.collectionDate ?: if (inferredType == CloudSlipType.MILK_COLLECTION) {
            record.periodStartDate
        } else {
            null
        }

        val deterministicSlipId = when (inferredType) {
            CloudSlipType.TEN_DAY_SLIP ->
                "TEN_DAY_${custEntity.customerId}_${record.periodStartDate ?: "NA"}_${record.periodEndDate ?: "NA"}"
            CloudSlipType.COW_SALARY_SLIP ->
                "SAL_${custEntity.customerId}_COW_${record.periodStartDate ?: "NA"}_${record.periodEndDate ?: "NA"}"
            CloudSlipType.BUFFALO_SALARY_SLIP ->
                "SAL_${custEntity.customerId}_BUFFALO_${record.periodStartDate ?: "NA"}_${record.periodEndDate ?: "NA"}"
            CloudSlipType.MILK_COLLECTION ->
                "COLL_${record.sourceTransactionId ?: record.receiptId}"
            CloudSlipType.MONTHLY_STATEMENT ->
                "MTH_${custEntity.customerId}_${record.periodStartDate ?: "NA"}"
            CloudSlipType.PAYMENT ->
                "PAY_${record.sourceTransactionId ?: record.receiptId}"
            CloudSlipType.ADVANCE ->
                "ADV_${record.sourceTransactionId ?: record.receiptId}"
            CloudSlipType.ANIMAL_FEED_SALE ->
                "FEED_${record.sourceTransactionId ?: record.receiptId}"
            CloudSlipType.ANIMAL_FEED_PAYMENT ->
                "FPAY_${record.sourceTransactionId ?: record.receiptId}"
            CloudSlipType.CUSTOMER_LEDGER_STATEMENT ->
                "STMT_${record.receiptId}"
        }

        val dairyProfile = dairyProfileDao.getDairyProfileByOwnerId(custEntity.ownerId)
            ?: dairyProfileDao.getDairyProfile()
        val dairyCode = dairyProfile?.tenantDairyCode?.takeIf { it.isNotBlank() }
            ?: dairyProfile?.dairyCode?.takeIf { it.isNotBlank() }
            ?: "DRY_${custEntity.dairyId.coerceAtLeast(1L).toString().padStart(5, '0')}"

        val linkedCustomerUid = runCatching {
            database.customerAuthMappingDao().getByCustomerId(custEntity.customerId)?.authUid
        }.getOrNull()

        return cloudSlipService.saveOrSyncSlip(
            slipId = deterministicSlipId,
            dairyId = custEntity.dairyId.coerceAtLeast(1L),
            dairyCode = dairyCode,
            ownerId = custEntity.ownerId.coerceAtLeast(1L),
            customerId = custEntity.customerId,
            customerCode = custEntity.customerCode,
            customerName = custEntity.customerName,
            customerUid = linkedCustomerUid,
            receipt = record,
            slipType = inferredType,
            milkTypeCode = resolvedMilkType,
            sessionCode = resolvedSession,
            collectionDate = resolvedCollDate,
            periodStartDate = record.periodStartDate,
            periodEndDate = record.periodEndDate,
            sourcePdfFile = pdfFile
        )
    }
}
