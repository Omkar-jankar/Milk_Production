package com.omkar.dairy.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.CustomExpenseCategoryEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.entity.DairyIncomeEntity
import com.omkar.dairy.data.entity.FinanceSequenceEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.local.SessionState
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.receipt.FinancePdfAndExportGenerator
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AdminDairyFinancialSummaryRow
import com.omkar.dairy.domain.model.AdminFinancialOverview
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.CategoryAmountBreakdown
import com.omkar.dairy.domain.model.CustomExpenseCategory
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.DairyFinanceDashboardSummary
import com.omkar.dairy.domain.model.DairyIncome
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpenseCreateUpdateInput
import com.omkar.dairy.domain.model.ExpensePaymentStatus
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FinanceDatePreset
import com.omkar.dairy.domain.model.FinanceError
import com.omkar.dairy.domain.model.FinanceReportData
import com.omkar.dairy.domain.model.FinanceReportFilter
import com.omkar.dairy.domain.model.FinanceReportType
import com.omkar.dairy.domain.model.FinanceResult
import com.omkar.dairy.domain.model.FinanceTransactionStatus
import com.omkar.dairy.domain.model.GeneratedFinanceExport
import com.omkar.dairy.domain.model.IncomeCategory
import com.omkar.dairy.domain.model.IncomeCreateUpdateInput
import com.omkar.dairy.domain.model.IncomeLineSummary
import com.omkar.dairy.domain.model.IncomeVsExpenseTrendPoint
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentModeBreakdown
import com.omkar.dairy.domain.model.ProfitLossPeriodMode
import com.omkar.dairy.domain.model.ProfitLossStatement
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.repository.DairyFinanceRepository
import com.omkar.dairy.domain.usecase.DairyFinanceValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

private const val DUPLICATE_WINDOW_MS = 10 * 60 * 1000L

@OptIn(ExperimentalCoroutinesApi::class)
class DairyFinanceRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val sessionPreferences: SessionPreferences? = null,
    private val context: Context? = null
) : DairyFinanceRepository {

    private val expenseDao = database.dairyExpenseDao()
    private val milkSaleDao = database.milkSaleDao()
    private val financeDao = database.dairyFinanceDao()
    private val ownerDao = database.ownerDao()
    private val dairyProfileDao = database.dairyProfileDao()
    private val activityDao = database.applicationActivityDao()

    private sealed interface ReadScope {
        data object Denied : ReadScope
        data class SingleDairy(val ownerId: Long, val dairyId: Long, val actorName: String) : ReadScope
        data class AdminAllDairies(val dairyIdFilter: Long?) : ReadScope
    }

    private data class OwnerWriteScope(
        val ownerId: Long,
        val dairyId: Long,
        val actorName: String
    )

    private val builtInCategoryNormalizedNames: Set<String> = buildSet {
        ExpenseCategory.entries.forEach { cat ->
            add(DairyFinanceValidation.normalizeName(cat.name))
            add(DairyFinanceValidation.normalizeName(cat.name.replace('_', ' ')))
        }
        listOf(
            "Animal Feed Purchase", "Employee Salary", "Electricity Bill", "Dairy Rent",
            "Vehicle Diesel", "Vehicle Maintenance", "Milk Transportation",
            "Equipment Maintenance", "Packaging Expenses", "Medical / Veterinary",
            "Medical Veterinary", "Other Expenses", "Custom"
        ).forEach { add(DairyFinanceValidation.normalizeName(it)) }
    }

    private suspend fun resolveReadScope(dairyIdFilter: Long?): ReadScope {
        if (sessionPreferences != null) {
            val s = sessionPreferences.getSessionState()
            if (!s.isLoggedIn) return ReadScope.Denied
            return when (s.role) {
                SessionRole.CUSTOMER, SessionRole.NONE -> ReadScope.Denied
                SessionRole.ADMIN -> ReadScope.AdminAllDairies(dairyIdFilter)
                SessionRole.OWNER -> {
                    val oid = s.ownerId ?: return ReadScope.Denied
                    val did = s.dairyId ?: dairyProfileDao.getDairyProfileByOwnerId(oid)?.dairyId ?: oid
                    if (dairyIdFilter != null && dairyIdFilter != did) {
                        ReadScope.Denied
                    } else {
                        val name = ownerDao.getOwnerById(oid)?.ownerName?.ifBlank { "Dairy Owner" } ?: "Dairy Owner"
                        ReadScope.SingleDairy(oid, did, name)
                    }
                }
            }
        }
        val owner = ownerDao.getOwner() ?: return ReadScope.Denied
        val did = dairyProfileDao.getDairyProfileByOwnerId(owner.ownerId)?.dairyId ?: owner.ownerId
        if (dairyIdFilter != null && dairyIdFilter != did) return ReadScope.Denied
        return ReadScope.SingleDairy(owner.ownerId, did, owner.ownerName.ifBlank { "Dairy Owner" })
    }

    private suspend fun resolveOwnerWriteScope(): FinanceResult<OwnerWriteScope> {
        if (sessionPreferences != null) {
            val check = SecurityCoordinator.validateCurrentOwnerSession(
                database = database,
                sessionPreferences = sessionPreferences,
                featureName = "dairy_finance_write",
                recordAuditOnFailure = true
            )
            if (check !is SecurityCoordinator.LocalSessionValidationResult.Valid) {
                return FinanceResult.Failure(
                    FinanceError.UNAUTHORIZED_ACCESS,
                    "Only an active logged-in Dairy Owner can create or modify financial records."
                )
            }
            val owner = check.owner
            return FinanceResult.Success(
                OwnerWriteScope(
                    ownerId = owner.ownerId,
                    dairyId = check.resolvedDairyId,
                    actorName = owner.ownerName.ifBlank { "Dairy Owner" }
                )
            )
        }
        val owner = ownerDao.getOwner()
            ?: return FinanceResult.Failure(FinanceError.UNAUTHORIZED_ACCESS, "No registered owner.")
        val did = dairyProfileDao.getDairyProfileByOwnerId(owner.ownerId)?.dairyId ?: owner.ownerId
        return FinanceResult.Success(
            OwnerWriteScope(
                ownerId = owner.ownerId,
                dairyId = did,
                actorName = owner.ownerName.ifBlank { "Dairy Owner" }
            )
        )
    }

    private fun observeScopedDairyId(dairyIdFilter: Long?): Flow<Pair<SessionRole, Long?>> {
        if (sessionPreferences == null) {
            return ownerDao.observeOwner().flatMapLatest { owner ->
                if (owner == null) {
                    flowOf(SessionRole.NONE to null)
                } else {
                    dairyProfileDao.observeDairyProfileByOwnerId(owner.ownerId).map { dp ->
                        val did = dp?.dairyId ?: owner.ownerId
                        if (dairyIdFilter != null && dairyIdFilter != did) {
                            SessionRole.NONE to null
                        } else {
                            SessionRole.OWNER to did
                        }
                    }
                }
            }
        }
        return sessionPreferences.sessionStateFlow.flatMapLatest { s ->
            if (!s.isLoggedIn) {
                flowOf(SessionRole.NONE to null)
            } else when (s.role) {
                SessionRole.CUSTOMER, SessionRole.NONE -> flowOf(SessionRole.CUSTOMER to null)
                SessionRole.ADMIN -> flowOf(SessionRole.ADMIN to dairyIdFilter)
                SessionRole.OWNER -> {
                    val oid = s.ownerId
                    if (oid == null) {
                        flowOf(SessionRole.NONE to null)
                    } else if (s.dairyId != null) {
                        val valid = dairyIdFilter == null || dairyIdFilter == s.dairyId
                        flowOf(if (valid) SessionRole.OWNER to s.dairyId else SessionRole.NONE to null)
                    } else {
                        dairyProfileDao.observeDairyProfileByOwnerId(oid).map { dp ->
                            val did = dp?.dairyId ?: oid
                            if (dairyIdFilter != null && dairyIdFilter != did) {
                                SessionRole.NONE to null
                            } else {
                                SessionRole.OWNER to did
                            }
                        }
                    }
                }
            }
        }
    }

    // --- Dashboard Summary ---

    override fun observeDashboardFinanceSummary(): Flow<DairyFinanceDashboardSummary> {
        return observeScopedDairyId(null).flatMapLatest { (role, dairyId) ->
            if (role != SessionRole.OWNER || dairyId == null) {
                flowOf(DairyFinanceDashboardSummary(DateTimeFormatterUtil.todayIsoDate(), DateTimeFormatterUtil.todayIsoDate().take(7)))
            } else {
                combine(
                    expenseDao.observeActiveForDairy(dairyId),
                    financeDao.observeActiveIncomesForDairy(dairyId),
                    milkSaleDao.observeActiveForDairy(dairyId)
                ) { activeExpenses, activeIncomes, activeMilkSales ->
                    val today = DateTimeFormatterUtil.todayIsoDate()
                    val monthPrefix = today.take(7)
                    val monthStart = "$monthPrefix-01"
                    val allTimeFeedOrders = financeDao.getCompletedFeedOrdersInRangeForDairy(dairyId, "2000-01-01", "2099-12-31")
                    val allTimeLegacyFeed = financeDao.getLegacyFeedSalesInRangeForDairy(dairyId, "2000-01-01", "2099-12-31")

                    var todayMilkTotal = DairyFinanceValidation.ZERO
                    var todayMilkCollected = DairyFinanceValidation.ZERO
                    var monthMilkTotal = DairyFinanceValidation.ZERO
                    var monthMilkCollected = DairyFinanceValidation.ZERO
                    var allMilkOutstanding = DairyFinanceValidation.ZERO
                    activeMilkSales.forEach { ms ->
                        val amt = DairyFinanceValidation.parseScale2(ms.totalAmount)
                        val paid = ms.isPaid == 1
                        if (!paid) {
                            allMilkOutstanding = allMilkOutstanding.add(amt)
                        }
                        if (ms.saleDate >= monthStart && ms.saleDate <= today) {
                            monthMilkTotal = monthMilkTotal.add(amt)
                            if (paid) monthMilkCollected = monthMilkCollected.add(amt)
                            if (ms.saleDate == today) {
                                todayMilkTotal = todayMilkTotal.add(amt)
                                if (paid) todayMilkCollected = todayMilkCollected.add(amt)
                            }
                        }
                    }

                    var todayFeedTotal = DairyFinanceValidation.ZERO
                    var todayFeedCollected = DairyFinanceValidation.ZERO
                    var monthFeedTotal = DairyFinanceValidation.ZERO
                    var monthFeedCollected = DairyFinanceValidation.ZERO
                    var allFeedOutstanding = DairyFinanceValidation.ZERO
                    allTimeFeedOrders.forEach { fo ->
                        val total = DairyFinanceValidation.parseScale2(fo.totalAmount)
                        val outstanding = DairyFinanceValidation.parseScale2(fo.pendingDueAmount).min(total)
                        val collected = total.subtract(outstanding).max(DairyFinanceValidation.ZERO)
                        allFeedOutstanding = allFeedOutstanding.add(outstanding)
                        if (fo.saleDate >= monthStart && fo.saleDate <= today) {
                            monthFeedTotal = monthFeedTotal.add(total)
                            monthFeedCollected = monthFeedCollected.add(collected)
                            if (fo.saleDate == today) {
                                todayFeedTotal = todayFeedTotal.add(total)
                                todayFeedCollected = todayFeedCollected.add(collected)
                            }
                        }
                    }
                    allTimeLegacyFeed.forEach { ls ->
                        val total = DairyFinanceValidation.parseScale2(ls.totalAmount)
                        val isCredit = FeedSettlementMode.fromCode(ls.settlementMode) == FeedSettlementMode.CREDIT_DUE
                        if (isCredit) {
                            allFeedOutstanding = allFeedOutstanding.add(total)
                        }
                        if (ls.saleDate >= monthStart && ls.saleDate <= today) {
                            monthFeedTotal = monthFeedTotal.add(total)
                            if (!isCredit) monthFeedCollected = monthFeedCollected.add(total)
                            if (ls.saleDate == today) {
                                todayFeedTotal = todayFeedTotal.add(total)
                                if (!isCredit) todayFeedCollected = todayFeedCollected.add(total)
                            }
                        }
                    }

                    var todayManualTotal = DairyFinanceValidation.ZERO
                    var monthManualTotal = DairyFinanceValidation.ZERO
                    activeIncomes.forEach { inc ->
                        if (FinanceTransactionStatus.fromCode(inc.transactionStatus) != FinanceTransactionStatus.POSTED) {
                            return@forEach
                        }
                        if (inc.incomeDate >= monthStart && inc.incomeDate <= today) {
                            val amt = DairyFinanceValidation.parseScale2(inc.amount)
                            monthManualTotal = monthManualTotal.add(amt)
                            if (inc.incomeDate == today) {
                                todayManualTotal = todayManualTotal.add(amt)
                            }
                        }
                    }

                    var todayExpenses = DairyFinanceValidation.ZERO
                    var monthExpenses = DairyFinanceValidation.ZERO
                    var pendingExpTotal = DairyFinanceValidation.ZERO
                    var pendingExpCount = 0
                    activeExpenses.forEach { exp ->
                        val amt = DairyFinanceValidation.parseScale2(exp.amount)
                        if (ExpensePaymentStatus.fromCode(exp.paymentStatus) == ExpensePaymentStatus.PENDING) {
                            pendingExpTotal = pendingExpTotal.add(amt)
                            pendingExpCount++
                        }
                        if (exp.expenseDate >= monthStart && exp.expenseDate <= today) {
                            monthExpenses = monthExpenses.add(amt)
                            if (exp.expenseDate == today) {
                                todayExpenses = todayExpenses.add(amt)
                            }
                        }
                    }

                    val todayIncomeScaled = scale2(todayMilkTotal.add(todayFeedTotal).add(todayManualTotal))
                    val todayExpensesScaled = scale2(todayExpenses)
                    val monthIncomeScaled = scale2(monthMilkTotal.add(monthFeedTotal).add(monthManualTotal))
                    val monthExpensesScaled = scale2(monthExpenses)

                    DairyFinanceDashboardSummary(
                        todayDate = today,
                        monthPrefix = monthPrefix,
                        todayIncome = todayIncomeScaled,
                        todayExpenses = todayExpensesScaled,
                        todayNetProfitLoss = scale2(todayIncomeScaled.subtract(todayExpensesScaled)),
                        monthIncome = monthIncomeScaled,
                        monthExpenses = monthExpensesScaled,
                        monthNetProfitLoss = scale2(monthIncomeScaled.subtract(monthExpensesScaled)),
                        pendingExpensesAmount = scale2(pendingExpTotal),
                        pendingExpensesCount = pendingExpCount,
                        outstandingCustomerAmount = scale2(allMilkOutstanding.add(allFeedOutstanding)),
                        todayCashCollected = scale2(todayMilkCollected.add(todayFeedCollected).add(todayManualTotal)),
                        monthCashCollected = scale2(monthMilkCollected.add(monthFeedCollected).add(monthManualTotal))
                    )
                }.distinctUntilChanged()
            }
        }
    }

    // --- Expense Management ---

    override fun observeActiveExpenses(dairyIdFilter: Long?): Flow<List<DairyExpense>> {
        return observeScopedDairyId(dairyIdFilter).flatMapLatest { (role, dairyId) ->
            when {
                role == SessionRole.ADMIN && dairyId == null ->
                    expenseDao.observeAllActive().map { list -> list.map { it.toDomain() } }
                (role == SessionRole.ADMIN || role == SessionRole.OWNER) && dairyId != null ->
                    expenseDao.observeActiveForDairy(dairyId).map { list -> list.map { it.toDomain() } }
                else -> flowOf(emptyList())
            }
        }
    }

    override fun observeDeletedExpenses(dairyIdFilter: Long?): Flow<List<DairyExpense>> {
        return observeScopedDairyId(dairyIdFilter).flatMapLatest { (role, dairyId) ->
            when {
                role == SessionRole.ADMIN && dairyId == null ->
                    expenseDao.observeAllDeleted().map { list -> list.map { it.toDomain() } }
                (role == SessionRole.ADMIN || role == SessionRole.OWNER) && dairyId != null ->
                    expenseDao.observeDeletedForDairy(dairyId).map { list -> list.map { it.toDomain() } }
                else -> flowOf(emptyList())
            }
        }
    }

    override suspend fun getExpenses(
        dairyIdFilter: Long?,
        startDate: String?,
        endDate: String?,
        categoryFilter: ExpenseCategory?,
        customCategoryName: String?,
        paymentModeFilter: PaymentMode?,
        paymentStatusFilter: ExpensePaymentStatus?,
        searchQuery: String,
        includeDeleted: Boolean
    ): FinanceResult<List<DairyExpense>> = withContext(Dispatchers.IO) {
        val scope = resolveReadScope(dairyIdFilter)
        if (scope == ReadScope.Denied) {
            return@withContext if (dairyIdFilter != null) {
                FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
            } else {
                FinanceResult.Failure(FinanceError.UNAUTHORIZED_ACCESS, "Access denied.")
            }
        }
        val rows = when (scope) {
            is ReadScope.SingleDairy -> expenseDao.getAllForDairyIncludingDeleted(scope.dairyId)
            is ReadScope.AdminAllDairies -> {
                if (scope.dairyIdFilter != null) {
                    expenseDao.getAllForDairyIncludingDeleted(scope.dairyIdFilter)
                } else {
                    expenseDao.getAllCrossDairyIncludingDeleted()
                }
            }
            ReadScope.Denied -> emptyList()
        }
        val q = searchQuery.trim().lowercase(Locale.US)
        val filtered = rows.asSequence()
            .filter { includeDeleted || it.isDeleted == 0 }
            .filter { startDate.isNullOrBlank() || it.expenseDate >= startDate }
            .filter { endDate.isNullOrBlank() || it.expenseDate <= endDate }
            .filter {
                categoryFilter == null || ExpenseCategory.fromCode(it.category) == categoryFilter
            }
            .filter {
                customCategoryName.isNullOrBlank() ||
                    it.customCategoryName.orEmpty().equals(customCategoryName.trim(), ignoreCase = true)
            }
            .filter {
                paymentModeFilter == null || PaymentMode.fromCode(it.paymentMode) == paymentModeFilter
            }
            .filter {
                paymentStatusFilter == null || ExpensePaymentStatus.fromCode(it.paymentStatus) == paymentStatusFilter
            }
            .map { it.toDomain() }
            .filter { exp ->
                if (q.isEmpty()) true
                else {
                    exp.title.lowercase(Locale.US).contains(q) ||
                        exp.expenseNumber.lowercase(Locale.US).contains(q) ||
                        exp.paidTo.orEmpty().lowercase(Locale.US).contains(q) ||
                        exp.remarks.orEmpty().lowercase(Locale.US).contains(q) ||
                        exp.customCategoryName.orEmpty().lowercase(Locale.US).contains(q)
                }
            }
            .toList()
        FinanceResult.Success(filtered)
    }

    override suspend fun createExpense(input: ExpenseCreateUpdateInput): FinanceResult<DairyExpense> =
        withContext(Dispatchers.IO) {
            val scope = when (val r = resolveOwnerWriteScope()) {
                is FinanceResult.Success -> r.data
                is FinanceResult.Failure -> return@withContext r
            }
            val cleanTitle = input.expenseTitle.trim()
            if (cleanTitle.isEmpty()) {
                return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Expense title is required.")
            }
            if (!DairyFinanceValidation.isPositiveAmount(input.amount)) {
                return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Expense amount must be greater than zero.")
            }
            if (!DairyFinanceValidation.isValidIsoDate(input.expenseDate)) {
                return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Valid expense date is required.")
            }
            val amountScaled = scale2(input.amount)
            var resolvedCustomId: Long? = input.customCategoryId
            var resolvedCustomName: String? = input.customCategoryName?.trim()?.takeIf { it.isNotEmpty() }
            if (input.category == ExpenseCategory.CUSTOM) {
                if (resolvedCustomName.isNullOrBlank() && resolvedCustomId == null) {
                    return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Custom category name is required.")
                }
                if (resolvedCustomId != null) {
                    val cat = financeDao.getCustomCategoryById(resolvedCustomId)
                    if (cat == null || cat.dairyId != scope.dairyId || cat.isDeleted == 1) {
                        return@withContext FinanceResult.Failure(FinanceError.NOT_FOUND, "Custom category not found.")
                    }
                    resolvedCustomName = cat.categoryName
                } else if (resolvedCustomName != null) {
                    val existingCat = financeDao.findCustomCategoryByNormalized(
                        scope.dairyId,
                        DairyFinanceValidation.normalizeName(resolvedCustomName)
                    )
                    if (existingCat != null) {
                        resolvedCustomId = existingCat.categoryId
                        resolvedCustomName = existingCat.categoryName
                    }
                }
            } else {
                resolvedCustomId = null
                resolvedCustomName = null
            }

            val guardKey = input.idempotencyKey?.takeIf { it.isNotBlank() }
                ?: DairyFinanceValidation.buildExpenseDuplicateKey(
                    dairyId = scope.dairyId,
                    dateIso = input.expenseDate.trim(),
                    category = input.category,
                    customCategoryName = resolvedCustomName,
                    title = cleanTitle,
                    amount = amountScaled,
                    paymentMode = input.paymentMode,
                    paidTo = input.paidTo
                )
            val now = System.currentTimeMillis()
            val duplicate = expenseDao.findRecentDuplicate(scope.dairyId, guardKey, now - DUPLICATE_WINDOW_MS)
            if (duplicate != null) {
                return@withContext FinanceResult.Failure(
                    FinanceError.DUPLICATE_ENTRY,
                    "Duplicate expense detected (${duplicate.expenseNumber})."
                )
            }

            return@withContext runCatching {
                database.withTransaction {
                    val expenseNum = nextSequenceCode("EXP", scope.dairyId, input.expenseDate.take(4))
                    val syncUuid = SyncQueueEnqueuer.newSyncUuid("EXP")
                    val entity = DairyExpenseEntity(
                        expenseDate = input.expenseDate.trim(),
                        category = input.category.name,
                        title = cleanTitle,
                        amount = amountScaled.toPlainString(),
                        paymentMode = input.paymentMode.name,
                        paidTo = input.paidTo?.trim()?.takeIf { it.isNotEmpty() },
                        remarks = input.remarks?.trim()?.takeIf { it.isNotEmpty() },
                        isDeleted = 0,
                        createdAt = now,
                        updatedAt = now,
                        ownerId = scope.ownerId,
                        dairyId = scope.dairyId,
                        expenseNumber = expenseNum,
                        customCategoryId = resolvedCustomId,
                        customCategoryName = resolvedCustomName,
                        paymentStatus = input.paymentStatus.name,
                        receiptAttachmentUri = com.omkar.dairy.domain.usecase.SecurityInputValidator.sanitizeAttachmentPathOrUri(input.receiptAttachmentUri),
                        createdBy = scope.actorName,
                        updatedBy = scope.actorName,
                        duplicateGuardKey = guardKey,
                        syncUuid = syncUuid
                    )
                    val id = expenseDao.insert(entity)
                    val saved = entity.copy(expenseId = id)
                    SyncQueueEnqueuer.enqueueDairyExpense(database, saved, "CREATE", now)
                    activityDao.insertActivity(
                        ApplicationActivityEntity(
                            action = "DAIRY_EXPENSE_RECORDED",
                            description = "$expenseNum: $cleanTitle (₹${amountScaled.toPlainString()})",
                            createdAt = now
                        )
                    )
                    AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.EXPENSE,
                        action = AuditActionType.EXPENSE_CREATED,
                        recordId = id.toString(),
                        recordTitle = "$expenseNum • $cleanTitle",
                        newValue = AuditRecorder.snapshotJson(
                            mapOf(
                                "expenseNumber" to expenseNum,
                                "title" to cleanTitle,
                                "category" to (resolvedCustomName ?: input.category.name),
                                "amount" to amountScaled.toPlainString(),
                                "expenseDate" to saved.expenseDate,
                                "paymentMode" to saved.paymentMode,
                                "paymentStatus" to saved.paymentStatus,
                                "paidTo" to saved.paidTo
                            )
                        ),
                        reasonOrRemark = saved.remarks,
                        performedByOverride = scope.actorName,
                        createdAtMillis = now
                    )
                    FinanceResult.Success(saved.toDomain())
                }.also { if (it is FinanceResult.Success) SyncScheduler.enqueueImmediateSync(context) }
            }.getOrElse {
                FinanceResult.Failure(FinanceError.DATABASE_ERROR, it.message)
            }
        }

    override suspend fun updateExpense(
        expenseId: Long,
        input: ExpenseCreateUpdateInput
    ): FinanceResult<DairyExpense> = withContext(Dispatchers.IO) {
        val scope = when (val r = resolveOwnerWriteScope()) {
            is FinanceResult.Success -> r.data
            is FinanceResult.Failure -> return@withContext r
        }
        val existing = expenseDao.getById(expenseId)
            ?: return@withContext FinanceResult.Failure(FinanceError.NOT_FOUND, "Expense not found.")
        if (existing.dairyId != scope.dairyId) {
            return@withContext FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy modification denied.")
        }
        if (existing.isDeleted == 1) {
            return@withContext FinanceResult.Failure(FinanceError.ALREADY_DELETED, "Restore expense before editing.")
        }
        val cleanTitle = input.expenseTitle.trim()
        if (cleanTitle.isEmpty()) {
            return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Expense title is required.")
        }
        if (!DairyFinanceValidation.isPositiveAmount(input.amount)) {
            return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Expense amount must be greater than zero.")
        }
        if (!DairyFinanceValidation.isValidIsoDate(input.expenseDate)) {
            return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Valid expense date is required.")
        }
        val amountScaled = scale2(input.amount)
        val now = System.currentTimeMillis()
        var resolvedCustomId: Long? = input.customCategoryId
        var resolvedCustomName: String? = input.customCategoryName?.trim()?.takeIf { it.isNotEmpty() }
        if (input.category != ExpenseCategory.CUSTOM) {
            resolvedCustomId = null
            resolvedCustomName = null
        }

        val guardKey = DairyFinanceValidation.buildExpenseDuplicateKey(
            dairyId = scope.dairyId,
            dateIso = input.expenseDate.trim(),
            category = input.category,
            customCategoryName = resolvedCustomName,
            title = cleanTitle,
            amount = amountScaled,
            paymentMode = input.paymentMode,
            paidTo = input.paidTo
        )

        return@withContext runCatching {
            database.withTransaction {
                val updated = existing.copy(
                    expenseDate = input.expenseDate.trim(),
                    category = input.category.name,
                    title = cleanTitle,
                    amount = amountScaled.toPlainString(),
                    paymentMode = input.paymentMode.name,
                    paidTo = input.paidTo?.trim()?.takeIf { it.isNotEmpty() },
                    remarks = input.remarks?.trim()?.takeIf { it.isNotEmpty() },
                    customCategoryId = resolvedCustomId,
                    customCategoryName = resolvedCustomName,
                    paymentStatus = input.paymentStatus.name,
                    receiptAttachmentUri = com.omkar.dairy.domain.usecase.SecurityInputValidator.sanitizeAttachmentPathOrUri(input.receiptAttachmentUri),
                    updatedBy = scope.actorName,
                    updatedAt = now,
                    duplicateGuardKey = guardKey,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name
                )
                expenseDao.update(updated)
                SyncQueueEnqueuer.enqueueDairyExpense(database, updated, "UPDATE", now)
                val beforeMap = mapOf(
                    "title" to existing.title,
                    "category" to (existing.customCategoryName ?: existing.category),
                    "amount" to existing.amount,
                    "expenseDate" to existing.expenseDate,
                    "paymentMode" to existing.paymentMode,
                    "paymentStatus" to existing.paymentStatus
                )
                val afterMap = mapOf(
                    "title" to updated.title,
                    "category" to (updated.customCategoryName ?: updated.category),
                    "amount" to updated.amount,
                    "expenseDate" to updated.expenseDate,
                    "paymentMode" to updated.paymentMode,
                    "paymentStatus" to updated.paymentStatus
                )
                val diffs = AuditRecorder.computeFieldDiffs(beforeMap, afterMap)
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.EXPENSE,
                    action = AuditActionType.EXPENSE_UPDATED,
                    recordId = expenseId.toString(),
                    recordTitle = "${updated.expenseNumber} • $cleanTitle",
                    previousValue = AuditRecorder.snapshotJson(beforeMap),
                    newValue = AuditRecorder.snapshotJson(afterMap),
                    diffSummary = AuditRecorder.formatDiffSummary(diffs),
                    reasonOrRemark = updated.remarks,
                    performedByOverride = scope.actorName,
                    createdAtMillis = now
                )
                FinanceResult.Success(updated.toDomain())
            }.also { if (it is FinanceResult.Success) SyncScheduler.enqueueImmediateSync(context) }
        }.getOrElse {
            FinanceResult.Failure(FinanceError.DATABASE_ERROR, it.message)
        }
    }

    override suspend fun markExpensePaid(
        expenseId: Long,
        paymentMode: PaymentMode
    ): FinanceResult<DairyExpense> = withContext(Dispatchers.IO) {
        val scope = when (val r = resolveOwnerWriteScope()) {
            is FinanceResult.Success -> r.data
            is FinanceResult.Failure -> return@withContext r
        }
        val existing = expenseDao.getById(expenseId)
            ?: return@withContext FinanceResult.Failure(FinanceError.NOT_FOUND, "Expense not found.")
        if (existing.dairyId != scope.dairyId) {
            return@withContext FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
        }
        if (existing.isDeleted == 1) {
            return@withContext FinanceResult.Failure(FinanceError.ALREADY_DELETED, "Cannot mark deleted expense paid.")
        }
        val now = System.currentTimeMillis()
        return@withContext runCatching {
            database.withTransaction {
                val updated = existing.copy(
                    paymentStatus = ExpensePaymentStatus.PAID.name,
                    paymentMode = paymentMode.name,
                    updatedBy = scope.actorName,
                    updatedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name
                )
                expenseDao.update(updated)
                SyncQueueEnqueuer.enqueueDairyExpense(database, updated, "UPDATE", now)
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.EXPENSE,
                    action = AuditActionType.EXPENSE_UPDATED,
                    recordId = expenseId.toString(),
                    recordTitle = "${updated.expenseNumber} • ${updated.title}",
                    previousValue = "status=${existing.paymentStatus}",
                    newValue = "status=PAID (${paymentMode.name})",
                    performedByOverride = scope.actorName,
                    createdAtMillis = now
                )
                FinanceResult.Success(updated.toDomain())
            }.also { if (it is FinanceResult.Success) SyncScheduler.enqueueImmediateSync(context) }
        }.getOrElse { FinanceResult.Failure(FinanceError.DATABASE_ERROR, it.message) }
    }

    override suspend fun softDeleteExpense(expenseId: Long, reason: String?): FinanceResult<Unit> =
        withContext(Dispatchers.IO) {
            val scope = when (val r = resolveOwnerWriteScope()) {
                is FinanceResult.Success -> r.data
                is FinanceResult.Failure -> return@withContext r
            }
            val existing = expenseDao.getById(expenseId)
                ?: return@withContext FinanceResult.Failure(FinanceError.NOT_FOUND, "Expense not found.")
            if (existing.dairyId != scope.dairyId) {
                return@withContext FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
            }
            if (existing.isDeleted == 1) {
                return@withContext FinanceResult.Failure(FinanceError.ALREADY_DELETED, "Expense already deleted.")
            }
            val now = System.currentTimeMillis()
            return@withContext runCatching {
                database.withTransaction {
                    val deleted = existing.copy(
                        isDeleted = 1,
                        deletedAt = now,
                        deletedBy = scope.actorName,
                        deletionReason = reason?.trim()?.takeIf { it.isNotEmpty() },
                        updatedBy = scope.actorName,
                        updatedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name
                    )
                    expenseDao.update(deleted)
                    SyncQueueEnqueuer.enqueueDairyExpense(database, deleted, "SOFT_DELETE", now)
                    AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.EXPENSE,
                        action = AuditActionType.EXPENSE_DELETED,
                        recordId = expenseId.toString(),
                        recordTitle = "${existing.expenseNumber} • ${existing.title}",
                        previousValue = "₹${existing.amount} (${existing.expenseDate})",
                        reasonOrRemark = reason,
                        performedByOverride = scope.actorName,
                        createdAtMillis = now
                    )
                    FinanceResult.Success(Unit)
                }.also { if (it is FinanceResult.Success) SyncScheduler.enqueueImmediateSync(context) }
            }.getOrElse { FinanceResult.Failure(FinanceError.DATABASE_ERROR, it.message) }
        }

    override suspend fun restoreExpense(expenseId: Long): FinanceResult<DairyExpense> =
        withContext(Dispatchers.IO) {
            val scope = when (val r = resolveOwnerWriteScope()) {
                is FinanceResult.Success -> r.data
                is FinanceResult.Failure -> return@withContext r
            }
            val existing = expenseDao.getById(expenseId)
                ?: return@withContext FinanceResult.Failure(FinanceError.NOT_FOUND, "Expense not found.")
            if (existing.dairyId != scope.dairyId) {
                return@withContext FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
            }
            if (existing.isDeleted == 0) {
                return@withContext FinanceResult.Failure(FinanceError.NOT_DELETED, "Expense is already active.")
            }
            val now = System.currentTimeMillis()
            return@withContext runCatching {
                database.withTransaction {
                    val restored = existing.copy(
                        isDeleted = 0,
                        deletedAt = null,
                        deletedBy = null,
                        deletionReason = null,
                        updatedBy = scope.actorName,
                        updatedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name
                    )
                    expenseDao.update(restored)
                    SyncQueueEnqueuer.enqueueDairyExpense(database, restored, "RESTORE", now)
                    AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.EXPENSE,
                        action = AuditActionType.EXPENSE_RESTORED,
                        recordId = expenseId.toString(),
                        recordTitle = "${restored.expenseNumber} • ${restored.title}",
                        newValue = "₹${restored.amount} restored",
                        performedByOverride = scope.actorName,
                        createdAtMillis = now
                    )
                    FinanceResult.Success(restored.toDomain())
                }.also { if (it is FinanceResult.Success) SyncScheduler.enqueueImmediateSync(context) }
            }.getOrElse { FinanceResult.Failure(FinanceError.DATABASE_ERROR, it.message) }
        }

    // --- Custom Expense Categories ---

    override fun observeCustomCategories(dairyIdFilter: Long?): Flow<List<CustomExpenseCategory>> {
        return observeScopedDairyId(dairyIdFilter).flatMapLatest { (role, dairyId) ->
            when {
                role == SessionRole.ADMIN && dairyId == null ->
                    financeDao.observeAllCustomCategories().map { list -> list.map { it.toDomain() } }
                (role == SessionRole.ADMIN || role == SessionRole.OWNER) && dairyId != null ->
                    financeDao.observeCustomCategoriesForDairy(dairyId).map { list -> list.map { it.toDomain() } }
                else -> flowOf(emptyList())
            }
        }
    }

    override suspend fun saveCustomCategory(
        categoryName: String,
        description: String?
    ): FinanceResult<CustomExpenseCategory> = withContext(Dispatchers.IO) {
        val scope = when (val r = resolveOwnerWriteScope()) {
            is FinanceResult.Success -> r.data
            is FinanceResult.Failure -> return@withContext r
        }
        val cleanName = categoryName.trim().replace(Regex("\\s+"), " ")
        if (cleanName.isEmpty()) {
            return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Category name cannot be empty.")
        }
        val normalized = DairyFinanceValidation.normalizeName(cleanName)
        if (normalized in builtInCategoryNormalizedNames) {
            return@withContext FinanceResult.Failure(
                FinanceError.DUPLICATE_CATEGORY,
                "Matches a built-in expense category."
            )
        }
        val existing = financeDao.findCustomCategoryByNormalized(scope.dairyId, normalized)
        val now = System.currentTimeMillis()
        if (existing != null && existing.isActive == 1) {
            return@withContext FinanceResult.Failure(
                FinanceError.DUPLICATE_CATEGORY,
                "Category '${existing.categoryName}' already exists."
            )
        }
        return@withContext runCatching {
            database.withTransaction {
                val saved = if (existing != null) {
                    val reactivated = existing.copy(
                        categoryName = cleanName,
                        description = description?.trim()?.takeIf { it.isNotEmpty() },
                        isActive = 1,
                        isDeleted = 0,
                        updatedAt = now
                    )
                    financeDao.updateCustomCategory(reactivated)
                    reactivated
                } else {
                    val entity = CustomExpenseCategoryEntity(
                        ownerId = scope.ownerId,
                        dairyId = scope.dairyId,
                        categoryName = cleanName,
                        normalizedName = normalized,
                        description = description?.trim()?.takeIf { it.isNotEmpty() },
                        isActive = 1,
                        isDeleted = 0,
                        createdBy = scope.actorName,
                        createdAt = now,
                        updatedAt = now,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("CAT")
                    )
                    val id = financeDao.insertCustomCategory(entity)
                    entity.copy(categoryId = id)
                }
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.EXPENSE,
                    action = AuditActionType.EXPENSE_CATEGORY_SAVED,
                    recordId = "CAT-${saved.categoryId}",
                    recordTitle = saved.categoryName,
                    newValue = saved.categoryName,
                    performedByOverride = scope.actorName,
                    createdAtMillis = now
                )
                FinanceResult.Success(saved.toDomain())
            }
        }.getOrElse { FinanceResult.Failure(FinanceError.DATABASE_ERROR, it.message) }
    }

    override suspend fun deactivateCustomCategory(categoryId: Long): FinanceResult<Unit> =
        withContext(Dispatchers.IO) {
            val scope = when (val r = resolveOwnerWriteScope()) {
                is FinanceResult.Success -> r.data
                is FinanceResult.Failure -> return@withContext r
            }
            val existing = financeDao.getCustomCategoryById(categoryId)
                ?: return@withContext FinanceResult.Failure(FinanceError.NOT_FOUND, "Category not found.")
            if (existing.dairyId != scope.dairyId) {
                return@withContext FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
            }
            val now = System.currentTimeMillis()
            financeDao.updateCustomCategory(existing.copy(isActive = 0, updatedAt = now))
            FinanceResult.Success(Unit)
        }

    // --- Income Management ---

    override fun observeActiveIncomes(dairyIdFilter: Long?): Flow<List<DairyIncome>> {
        return observeScopedDairyId(dairyIdFilter).flatMapLatest { (role, dairyId) ->
            when {
                role == SessionRole.ADMIN && dairyId == null ->
                    financeDao.observeAllActiveIncomes().map { list -> list.map { it.toDomain() } }
                (role == SessionRole.ADMIN || role == SessionRole.OWNER) && dairyId != null ->
                    financeDao.observeActiveIncomesForDairy(dairyId).map { list -> list.map { it.toDomain() } }
                else -> flowOf(emptyList())
            }
        }
    }

    override fun observeDeletedIncomes(dairyIdFilter: Long?): Flow<List<DairyIncome>> {
        return observeScopedDairyId(dairyIdFilter).flatMapLatest { (role, dairyId) ->
            when {
                role == SessionRole.ADMIN && dairyId == null ->
                    financeDao.observeAllDeletedIncomes().map { list -> list.map { it.toDomain() } }
                (role == SessionRole.ADMIN || role == SessionRole.OWNER) && dairyId != null ->
                    financeDao.observeDeletedIncomesForDairy(dairyId).map { list -> list.map { it.toDomain() } }
                else -> flowOf(emptyList())
            }
        }
    }

    override suspend fun getManualIncomes(
        dairyIdFilter: Long?,
        startDate: String?,
        endDate: String?,
        categoryFilter: IncomeCategory?,
        paymentModeFilter: PaymentMode?,
        searchQuery: String,
        includeDeleted: Boolean
    ): FinanceResult<List<DairyIncome>> = withContext(Dispatchers.IO) {
        val scope = resolveReadScope(dairyIdFilter)
        if (scope == ReadScope.Denied) {
            return@withContext if (dairyIdFilter != null) {
                FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
            } else {
                FinanceResult.Failure(FinanceError.UNAUTHORIZED_ACCESS, "Access denied.")
            }
        }
        val rows = when (scope) {
            is ReadScope.SingleDairy -> financeDao.getAllIncomesForDairyIncludingDeleted(scope.dairyId)
            is ReadScope.AdminAllDairies -> {
                if (scope.dairyIdFilter != null) {
                    financeDao.getAllIncomesForDairyIncludingDeleted(scope.dairyIdFilter)
                } else {
                    financeDao.getAllIncomesCrossDairyIncludingDeleted()
                }
            }
            ReadScope.Denied -> emptyList()
        }
        val q = searchQuery.trim().lowercase(Locale.US)
        val filtered = rows.asSequence()
            .filter { includeDeleted || it.isDeleted == 0 }
            .filter { startDate.isNullOrBlank() || it.incomeDate >= startDate }
            .filter { endDate.isNullOrBlank() || it.incomeDate <= endDate }
            .filter { categoryFilter == null || IncomeCategory.fromCode(it.incomeCategory) == categoryFilter }
            .filter { paymentModeFilter == null || PaymentMode.fromCode(it.paymentMode) == paymentModeFilter }
            .map { it.toDomain() }
            .filter { inc ->
                if (q.isEmpty()) true
                else {
                    inc.incomeTitle.lowercase(Locale.US).contains(q) ||
                        inc.incomeNumber.lowercase(Locale.US).contains(q) ||
                        inc.receivedFrom.orEmpty().lowercase(Locale.US).contains(q) ||
                        inc.referenceNumber.orEmpty().lowercase(Locale.US).contains(q) ||
                        inc.description.orEmpty().lowercase(Locale.US).contains(q)
                }
            }
            .toList()
        FinanceResult.Success(filtered)
    }

    override suspend fun getIntegratedIncomeLedger(
        startDate: String,
        endDate: String,
        dairyIdFilter: Long?
    ): FinanceResult<List<IncomeLineSummary>> = withContext(Dispatchers.IO) {
        val scope = resolveReadScope(dairyIdFilter)
        if (scope == ReadScope.Denied) {
            return@withContext if (dairyIdFilter != null) {
                FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
            } else {
                FinanceResult.Failure(FinanceError.UNAUTHORIZED_ACCESS, "Access denied.")
            }
        }
        val targetDairyId = when (scope) {
            is ReadScope.SingleDairy -> scope.dairyId
            is ReadScope.AdminAllDairies -> scope.dairyIdFilter
            ReadScope.Denied -> null
        }
        FinanceResult.Success(collectIntegratedIncomeLines(targetDairyId, startDate, endDate))
    }

    override suspend fun createIncome(input: IncomeCreateUpdateInput): FinanceResult<DairyIncome> =
        withContext(Dispatchers.IO) {
            val scope = when (val r = resolveOwnerWriteScope()) {
                is FinanceResult.Success -> r.data
                is FinanceResult.Failure -> return@withContext r
            }
            val cleanTitle = input.incomeTitle.trim()
            if (cleanTitle.isEmpty()) {
                return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Income title is required.")
            }
            if (!DairyFinanceValidation.isPositiveAmount(input.amount)) {
                return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Income amount must be greater than zero.")
            }
            if (!DairyFinanceValidation.isValidIsoDate(input.incomeDate)) {
                return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Valid income date is required.")
            }
            val cleanRef = input.referenceNumber?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanRef != null) {
                val existingRef = financeDao.findActiveIncomeByReferenceNumber(scope.dairyId, cleanRef)
                if (existingRef != null) {
                    return@withContext FinanceResult.Failure(
                        FinanceError.DUPLICATE_ENTRY,
                        "Reference number '$cleanRef' already exists (${existingRef.incomeNumber})."
                    )
                }
            }
            val amountScaled = scale2(input.amount)
            val guardKey = input.idempotencyKey?.takeIf { it.isNotBlank() }
                ?: DairyFinanceValidation.buildIncomeDuplicateKey(
                    dairyId = scope.dairyId,
                    dateIso = input.incomeDate.trim(),
                    category = input.incomeCategory,
                    title = cleanTitle,
                    amount = amountScaled,
                    paymentMode = input.paymentMode,
                    receivedFrom = input.receivedFrom,
                    referenceNumber = cleanRef
                )
            val now = System.currentTimeMillis()
            val recentDup = financeDao.findRecentDuplicateIncome(scope.dairyId, guardKey, now - DUPLICATE_WINDOW_MS)
            if (recentDup != null) {
                return@withContext FinanceResult.Failure(
                    FinanceError.DUPLICATE_ENTRY,
                    "Duplicate income entry prevented (${recentDup.incomeNumber})."
                )
            }

            return@withContext runCatching {
                database.withTransaction {
                    val incomeNum = nextSequenceCode("INC", scope.dairyId, input.incomeDate.take(4))
                    val entity = DairyIncomeEntity(
                        ownerId = scope.ownerId,
                        dairyId = scope.dairyId,
                        incomeNumber = incomeNum,
                        incomeTitle = cleanTitle,
                        incomeCategory = input.incomeCategory.name,
                        amount = amountScaled.toPlainString(),
                        incomeDate = input.incomeDate.trim(),
                        paymentMode = input.paymentMode.name,
                        receivedFrom = input.receivedFrom?.trim()?.takeIf { it.isNotEmpty() },
                        description = input.description?.trim()?.takeIf { it.isNotEmpty() },
                        referenceNumber = cleanRef,
                        receiptAttachmentUri = com.omkar.dairy.domain.usecase.SecurityInputValidator.sanitizeAttachmentPathOrUri(input.receiptAttachmentUri),
                        createdBy = scope.actorName,
                        createdAt = now,
                        updatedBy = scope.actorName,
                        updatedAt = now,
                        transactionStatus = FinanceTransactionStatus.POSTED.name,
                        isDeleted = 0,
                        duplicateGuardKey = guardKey,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("INC")
                    )
                    val id = financeDao.insertIncome(entity)
                    val saved = entity.copy(incomeId = id)
                    SyncQueueEnqueuer.enqueueDairyIncome(database, saved, "CREATE", now)
                    activityDao.insertActivity(
                        ApplicationActivityEntity(
                            action = "DAIRY_INCOME_RECORDED",
                            description = "$incomeNum: $cleanTitle (₹${amountScaled.toPlainString()})",
                            createdAt = now
                        )
                    )
                    AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.INCOME,
                        action = AuditActionType.INCOME_CREATED,
                        recordId = id.toString(),
                        recordTitle = "$incomeNum • $cleanTitle",
                        newValue = AuditRecorder.snapshotJson(
                            mapOf(
                                "incomeNumber" to incomeNum,
                                "title" to cleanTitle,
                                "category" to saved.incomeCategory,
                                "amount" to saved.amount,
                                "incomeDate" to saved.incomeDate,
                                "paymentMode" to saved.paymentMode,
                                "receivedFrom" to saved.receivedFrom,
                                "referenceNumber" to saved.referenceNumber
                            )
                        ),
                        reasonOrRemark = saved.description,
                        performedByOverride = scope.actorName,
                        createdAtMillis = now
                    )
                    FinanceResult.Success(saved.toDomain())
                }.also { if (it is FinanceResult.Success) SyncScheduler.enqueueImmediateSync(context) }
            }.getOrElse { FinanceResult.Failure(FinanceError.DATABASE_ERROR, it.message) }
        }

    override suspend fun updateIncome(
        incomeId: Long,
        input: IncomeCreateUpdateInput
    ): FinanceResult<DairyIncome> = withContext(Dispatchers.IO) {
        val scope = when (val r = resolveOwnerWriteScope()) {
            is FinanceResult.Success -> r.data
            is FinanceResult.Failure -> return@withContext r
        }
        val existing = financeDao.getIncomeById(incomeId)
            ?: return@withContext FinanceResult.Failure(FinanceError.NOT_FOUND, "Income entry not found.")
        if (existing.dairyId != scope.dairyId) {
            return@withContext FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
        }
        if (existing.isDeleted == 1) {
            return@withContext FinanceResult.Failure(FinanceError.ALREADY_DELETED, "Restore income before editing.")
        }
        if (FinanceTransactionStatus.fromCode(existing.transactionStatus) == FinanceTransactionStatus.REVERSED) {
            return@withContext FinanceResult.Failure(FinanceError.ALREADY_REVERSED, "Reversed income cannot be edited.")
        }
        val cleanTitle = input.incomeTitle.trim()
        if (cleanTitle.isEmpty()) {
            return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Income title is required.")
        }
        if (!DairyFinanceValidation.isPositiveAmount(input.amount)) {
            return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Income amount must be positive.")
        }
        if (!DairyFinanceValidation.isValidIsoDate(input.incomeDate)) {
            return@withContext FinanceResult.Failure(FinanceError.VALIDATION_ERROR, "Valid income date is required.")
        }
        val cleanRef = input.referenceNumber?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanRef != null) {
            val dupRef = financeDao.findActiveIncomeByReferenceNumber(scope.dairyId, cleanRef)
            if (dupRef != null && dupRef.incomeId != incomeId) {
                return@withContext FinanceResult.Failure(
                    FinanceError.DUPLICATE_ENTRY,
                    "Reference number '$cleanRef' is already used."
                )
            }
        }
        val amountScaled = scale2(input.amount)
        val now = System.currentTimeMillis()
        val guardKey = DairyFinanceValidation.buildIncomeDuplicateKey(
            dairyId = scope.dairyId,
            dateIso = input.incomeDate.trim(),
            category = input.incomeCategory,
            title = cleanTitle,
            amount = amountScaled,
            paymentMode = input.paymentMode,
            receivedFrom = input.receivedFrom,
            referenceNumber = cleanRef
        )
        return@withContext runCatching {
            database.withTransaction {
                val updated = existing.copy(
                    incomeTitle = cleanTitle,
                    incomeCategory = input.incomeCategory.name,
                    amount = amountScaled.toPlainString(),
                    incomeDate = input.incomeDate.trim(),
                    paymentMode = input.paymentMode.name,
                    receivedFrom = input.receivedFrom?.trim()?.takeIf { it.isNotEmpty() },
                    description = input.description?.trim()?.takeIf { it.isNotEmpty() },
                    referenceNumber = cleanRef,
                    receiptAttachmentUri = com.omkar.dairy.domain.usecase.SecurityInputValidator.sanitizeAttachmentPathOrUri(input.receiptAttachmentUri),
                    updatedBy = scope.actorName,
                    updatedAt = now,
                    duplicateGuardKey = guardKey,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name
                )
                financeDao.updateIncome(updated)
                SyncQueueEnqueuer.enqueueDairyIncome(database, updated, "UPDATE", now)
                val beforeMap = mapOf(
                    "title" to existing.incomeTitle,
                    "category" to existing.incomeCategory,
                    "amount" to existing.amount,
                    "incomeDate" to existing.incomeDate,
                    "paymentMode" to existing.paymentMode
                )
                val afterMap = mapOf(
                    "title" to updated.incomeTitle,
                    "category" to updated.incomeCategory,
                    "amount" to updated.amount,
                    "incomeDate" to updated.incomeDate,
                    "paymentMode" to updated.paymentMode
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.INCOME,
                    action = AuditActionType.INCOME_UPDATED,
                    recordId = incomeId.toString(),
                    recordTitle = "${updated.incomeNumber} • $cleanTitle",
                    previousValue = AuditRecorder.snapshotJson(beforeMap),
                    newValue = AuditRecorder.snapshotJson(afterMap),
                    diffSummary = AuditRecorder.formatDiffSummary(AuditRecorder.computeFieldDiffs(beforeMap, afterMap)),
                    reasonOrRemark = updated.description,
                    performedByOverride = scope.actorName,
                    createdAtMillis = now
                )
                FinanceResult.Success(updated.toDomain())
            }.also { if (it is FinanceResult.Success) SyncScheduler.enqueueImmediateSync(context) }
        }.getOrElse { FinanceResult.Failure(FinanceError.DATABASE_ERROR, it.message) }
    }

    override suspend fun softDeleteIncome(incomeId: Long, reason: String?): FinanceResult<Unit> =
        withContext(Dispatchers.IO) {
            val scope = when (val r = resolveOwnerWriteScope()) {
                is FinanceResult.Success -> r.data
                is FinanceResult.Failure -> return@withContext r
            }
            val existing = financeDao.getIncomeById(incomeId)
                ?: return@withContext FinanceResult.Failure(FinanceError.NOT_FOUND, "Income entry not found.")
            if (existing.dairyId != scope.dairyId) {
                return@withContext FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
            }
            if (existing.isDeleted == 1) {
                return@withContext FinanceResult.Failure(FinanceError.ALREADY_DELETED, "Income already deleted.")
            }
            val now = System.currentTimeMillis()
            return@withContext runCatching {
                database.withTransaction {
                    val deleted = existing.copy(
                        isDeleted = 1,
                        deletedAt = now,
                        deletedBy = scope.actorName,
                        deletionReason = reason?.trim()?.takeIf { it.isNotEmpty() },
                        updatedBy = scope.actorName,
                        updatedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name
                    )
                    financeDao.updateIncome(deleted)
                    SyncQueueEnqueuer.enqueueDairyIncome(database, deleted, "SOFT_DELETE", now)
                    AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.INCOME,
                        action = AuditActionType.INCOME_DELETED,
                        recordId = incomeId.toString(),
                        recordTitle = "${existing.incomeNumber} • ${existing.incomeTitle}",
                        previousValue = "₹${existing.amount}",
                        reasonOrRemark = reason,
                        performedByOverride = scope.actorName,
                        createdAtMillis = now
                    )
                    FinanceResult.Success(Unit)
                }.also { if (it is FinanceResult.Success) SyncScheduler.enqueueImmediateSync(context) }
            }.getOrElse { FinanceResult.Failure(FinanceError.DATABASE_ERROR, it.message) }
        }

    override suspend fun restoreIncome(incomeId: Long): FinanceResult<DairyIncome> =
        withContext(Dispatchers.IO) {
            val scope = when (val r = resolveOwnerWriteScope()) {
                is FinanceResult.Success -> r.data
                is FinanceResult.Failure -> return@withContext r
            }
            val existing = financeDao.getIncomeById(incomeId)
                ?: return@withContext FinanceResult.Failure(FinanceError.NOT_FOUND, "Income entry not found.")
            if (existing.dairyId != scope.dairyId) {
                return@withContext FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
            }
            if (existing.isDeleted == 0) {
                return@withContext FinanceResult.Failure(FinanceError.NOT_DELETED, "Income entry is already active.")
            }
            val now = System.currentTimeMillis()
            return@withContext runCatching {
                database.withTransaction {
                    val restored = existing.copy(
                        isDeleted = 0,
                        deletedAt = null,
                        deletedBy = null,
                        deletionReason = null,
                        updatedBy = scope.actorName,
                        updatedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name
                    )
                    financeDao.updateIncome(restored)
                    SyncQueueEnqueuer.enqueueDairyIncome(database, restored, "RESTORE", now)
                    AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.INCOME,
                        action = AuditActionType.INCOME_RESTORED,
                        recordId = incomeId.toString(),
                        recordTitle = "${restored.incomeNumber} • ${restored.incomeTitle}",
                        newValue = "₹${restored.amount} restored",
                        performedByOverride = scope.actorName,
                        createdAtMillis = now
                    )
                    FinanceResult.Success(restored.toDomain())
                }.also { if (it is FinanceResult.Success) SyncScheduler.enqueueImmediateSync(context) }
            }.getOrElse { FinanceResult.Failure(FinanceError.DATABASE_ERROR, it.message) }
        }

    override suspend fun reverseIncome(incomeId: Long, reason: String?): FinanceResult<DairyIncome> =
        withContext(Dispatchers.IO) {
            val scope = when (val r = resolveOwnerWriteScope()) {
                is FinanceResult.Success -> r.data
                is FinanceResult.Failure -> return@withContext r
            }
            val existing = financeDao.getIncomeById(incomeId)
                ?: return@withContext FinanceResult.Failure(FinanceError.NOT_FOUND, "Income entry not found.")
            if (existing.dairyId != scope.dairyId) {
                return@withContext FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
            }
            if (FinanceTransactionStatus.fromCode(existing.transactionStatus) == FinanceTransactionStatus.REVERSED) {
                return@withContext FinanceResult.Failure(FinanceError.ALREADY_REVERSED, "Income is already reversed.")
            }
            val now = System.currentTimeMillis()
            return@withContext runCatching {
                database.withTransaction {
                    val reversed = existing.copy(
                        transactionStatus = FinanceTransactionStatus.REVERSED.name,
                        updatedBy = scope.actorName,
                        updatedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name
                    )
                    financeDao.updateIncome(reversed)
                    SyncQueueEnqueuer.enqueueDairyIncome(database, reversed, "REVERSE_OR_CORRECT", now)
                    AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.INCOME,
                        action = AuditActionType.INCOME_REVERSED,
                        recordId = incomeId.toString(),
                        recordTitle = "${reversed.incomeNumber} • ${reversed.incomeTitle}",
                        previousValue = "POSTED ₹${reversed.amount}",
                        newValue = "REVERSED",
                        reasonOrRemark = reason,
                        performedByOverride = scope.actorName,
                        createdAtMillis = now
                    )
                    FinanceResult.Success(reversed.toDomain())
                }.also { if (it is FinanceResult.Success) SyncScheduler.enqueueImmediateSync(context) }
            }.getOrElse { FinanceResult.Failure(FinanceError.DATABASE_ERROR, it.message) }
        }

    // --- Profit & Loss Statement ---

    override fun observeProfitLossStatement(
        startDate: String,
        endDate: String,
        periodMode: ProfitLossPeriodMode,
        dairyIdFilter: Long?
    ): Flow<ProfitLossStatement> {
        return observeScopedDairyId(dairyIdFilter).flatMapLatest { (role, dairyId) ->
            if (role == SessionRole.CUSTOMER || role == SessionRole.NONE) {
                flowOf(emptyProfitLoss(startDate, endDate, periodMode))
            } else {
                val targetDairy = dairyId
                combine(
                    if (targetDairy != null) expenseDao.observeActiveForDairy(targetDairy) else expenseDao.observeAllActive(),
                    if (targetDairy != null) financeDao.observeActiveIncomesForDairy(targetDairy) else financeDao.observeAllActiveIncomes(),
                    if (targetDairy != null) milkSaleDao.observeActiveForDairy(targetDairy) else milkSaleDao.observeAllActive(),
                    activityDao.observeRecentActivities(5)
                ) { _, _, _, _ ->
                    computeProfitLossInternal(targetDairy, startDate, endDate, periodMode)
                }
            }
        }
    }

    override suspend fun getProfitLossStatement(
        startDate: String,
        endDate: String,
        periodMode: ProfitLossPeriodMode,
        dairyIdFilter: Long?
    ): FinanceResult<ProfitLossStatement> = withContext(Dispatchers.IO) {
        val scope = resolveReadScope(dairyIdFilter)
        if (scope == ReadScope.Denied) {
            return@withContext if (dairyIdFilter != null) {
                FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
            } else {
                FinanceResult.Failure(FinanceError.UNAUTHORIZED_ACCESS, "Access denied.")
            }
        }
        val targetDairy = when (scope) {
            is ReadScope.SingleDairy -> scope.dairyId
            is ReadScope.AdminAllDairies -> scope.dairyIdFilter
            ReadScope.Denied -> null
        }
        val (s, e) = normalizeRange(startDate, endDate)
        FinanceResult.Success(computeProfitLossInternal(targetDairy, s, e, periodMode))
    }

    // --- Admin Cross-Dairy Overview ---

    override suspend fun getAdminFinancialOverview(
        startDate: String,
        endDate: String,
        dairyIdFilter: Long?
    ): FinanceResult<AdminFinancialOverview> = withContext(Dispatchers.IO) {
        val scope = resolveReadScope(dairyIdFilter)
        if (scope !is ReadScope.AdminAllDairies) {
            return@withContext FinanceResult.Failure(
                FinanceError.UNAUTHORIZED_ACCESS,
                "Admin cross-dairy overview requires Admin role."
            )
        }
        val (s, e) = normalizeRange(startDate, endDate)
        val owners = ownerDao.getOwnerCount()
        val profiles = dairyProfileDao.getDairyProfileListCompat()
        val allOwners = ownerDao.getAllOwnersListCompat()

        val candidateRows = if (allOwners.isEmpty() && profiles.isEmpty()) {
            emptyList()
        } else {
            allOwners.filter { owner ->
                val dp = profiles.firstOrNull { it.ownerId == owner.ownerId }
                val did = dp?.dairyId ?: owner.ownerId
                dairyIdFilter == null || did == dairyIdFilter
            }.map { owner ->
                val dp = profiles.firstOrNull { it.ownerId == owner.ownerId }
                val did = dp?.dairyId ?: owner.ownerId
                val pl = computeProfitLossInternal(did, s, e, ProfitLossPeriodMode.CUSTOM)
                val expCount = expenseDao.getAllForDairyIncludingDeleted(did)
                    .count { it.isDeleted == 0 && it.expenseDate >= s && it.expenseDate <= e }
                val incCount = financeDao.getAllIncomesForDairyIncludingDeleted(did)
                    .count {
                        it.isDeleted == 0 &&
                            FinanceTransactionStatus.fromCode(it.transactionStatus) == FinanceTransactionStatus.POSTED &&
                            it.incomeDate >= s && it.incomeDate <= e
                    }
                AdminDairyFinancialSummaryRow(
                    ownerId = owner.ownerId,
                    dairyId = did,
                    dairyName = dp?.dairyName?.ifBlank { "Dairy #$did" } ?: "Dairy #$did",
                    dairyCode = dp?.dairyCode?.ifBlank { owner.tenantDairyId } ?: owner.tenantDairyId,
                    ownerName = owner.ownerName,
                    totalRecognizedIncome = pl.totalRecognizedIncome,
                    totalCashCollected = pl.totalCashCollected,
                    totalOutstanding = pl.totalCustomerOutstanding,
                    totalExpenses = pl.totalExpenses,
                    paidExpenses = pl.paidExpensesTotal,
                    pendingExpenses = pl.pendingExpensesTotal,
                    netProfitOrLoss = pl.netProfitOrLoss,
                    expenseCount = expCount,
                    manualIncomeCount = incCount
                )
            }
        }
        FinanceResult.Success(
            AdminFinancialOverview(
                startDate = s,
                endDate = e,
                selectedDairyId = dairyIdFilter,
                dairyRows = candidateRows,
                combinedIncome = scale2(candidateRows.fold(DairyFinanceValidation.ZERO) { acc, r -> acc.add(r.totalRecognizedIncome) }),
                combinedCashCollected = scale2(candidateRows.fold(DairyFinanceValidation.ZERO) { acc, r -> acc.add(r.totalCashCollected) }),
                combinedOutstanding = scale2(candidateRows.fold(DairyFinanceValidation.ZERO) { acc, r -> acc.add(r.totalOutstanding) }),
                combinedExpenses = scale2(candidateRows.fold(DairyFinanceValidation.ZERO) { acc, r -> acc.add(r.totalExpenses) }),
                combinedPendingExpenses = scale2(candidateRows.fold(DairyFinanceValidation.ZERO) { acc, r -> acc.add(r.pendingExpenses) }),
                combinedNetProfitOrLoss = scale2(candidateRows.fold(DairyFinanceValidation.ZERO) { acc, r -> acc.add(r.netProfitOrLoss) })
            )
        )
    }

    // --- Reports, PDF & CSV Export ---

    override suspend fun generateFinanceReport(
        filter: FinanceReportFilter,
        isMarathi: Boolean
    ): FinanceResult<FinanceReportData> = withContext(Dispatchers.IO) {
        val scope = resolveReadScope(filter.dairyIdFilter)
        if (scope == ReadScope.Denied) {
            return@withContext if (filter.dairyIdFilter != null) {
                FinanceResult.Failure(FinanceError.CROSS_TENANT_DENIED, "Cross-dairy access denied.")
            } else {
                FinanceResult.Failure(FinanceError.UNAUTHORIZED_ACCESS, "Access denied.")
            }
        }
        val targetDairy = when (scope) {
            is ReadScope.SingleDairy -> scope.dairyId
            is ReadScope.AdminAllDairies -> scope.dairyIdFilter
            ReadScope.Denied -> null
        }
        val (s, e) = if (filter.startDate.isNotBlank() || filter.endDate.isNotBlank()) {
            normalizeRange(filter.startDate, filter.endDate)
        } else {
            DairyFinanceValidation.resolveDateRange(filter.preset)
        }

        val expensesRes = getExpenses(
            dairyIdFilter = filter.dairyIdFilter,
            startDate = s,
            endDate = e,
            categoryFilter = filter.categoryFilter,
            customCategoryName = filter.customCategoryNameFilter,
            paymentModeFilter = filter.paymentModeFilter,
            paymentStatusFilter = filter.paymentStatusFilter,
            includeDeleted = false
        )
        val expenses = when (expensesRes) {
            is FinanceResult.Success -> expensesRes.data
            is FinanceResult.Failure -> return@withContext expensesRes
        }

        val periodMode = when (filter.reportType) {
            FinanceReportType.DAILY_EXPENSE -> ProfitLossPeriodMode.DAILY
            FinanceReportType.MONTHLY_EXPENSE -> ProfitLossPeriodMode.MONTHLY
            FinanceReportType.YEARLY_EXPENSE -> ProfitLossPeriodMode.YEARLY
            else -> ProfitLossPeriodMode.CUSTOM
        }
        val pl = computeProfitLossInternal(targetDairy, s, e, periodMode)
        val incomeLines = collectIntegratedIncomeLines(targetDairy, s, e)
            .let { lines ->
                if (filter.paymentModeFilter == null) lines
                else lines.filter { it.paymentMode == filter.paymentModeFilter }
            }

        FinanceResult.Success(
            FinanceReportData(
                reportType = filter.reportType,
                dairyId = targetDairy,
                dairyName = pl.dairyName,
                startDate = s,
                endDate = e,
                expenses = expenses,
                incomeLines = incomeLines,
                profitLoss = pl,
                expenseByCategory = pl.expenseByCategory,
                paymentModeBreakdowns = pl.paymentModeBreakdowns,
                generatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    override suspend fun exportFinanceReportPdfAndCsv(
        filter: FinanceReportFilter,
        isMarathi: Boolean
    ): FinanceResult<GeneratedFinanceExport> = withContext(Dispatchers.IO) {
        val ctx = context ?: return@withContext FinanceResult.Failure(
            FinanceError.DATABASE_ERROR,
            "Android context required for PDF/CSV export."
        )
        val rep = when (val res = generateFinanceReport(filter, isMarathi)) {
            is FinanceResult.Success -> res.data
            is FinanceResult.Failure -> return@withContext res
        }
        val dairyProfile = resolveDairyProfile(rep.dairyId)
        val ts = System.currentTimeMillis()
        val exportDir = File(ctx.filesDir, "finance_exports").apply { mkdirs() }
        val baseName = "omkar_${filter.reportType.name.lowercase(Locale.US)}_$ts"
        val pdfFile = File(exportDir, "$baseName.pdf")
        val csvFile = File(exportDir, "$baseName.csv")

        val generator = FinancePdfAndExportGenerator(ctx)
        val pdfOk = generator.generateFinanceReportPdf(pdfFile, rep, dairyProfile, isMarathi)
        val csvOk = generator.generateFinanceReportCsv(csvFile, rep, isMarathi)
        if (!pdfOk) {
            return@withContext FinanceResult.Failure(FinanceError.DATABASE_ERROR, "PDF export failed.")
        }
        FinanceResult.Success(
            GeneratedFinanceExport(
                reportType = filter.reportType,
                fileName = pdfFile.name,
                filePath = pdfFile.absolutePath,
                csvFilePath = if (csvOk) csvFile.absolutePath else null,
                title = "${rep.dairyName} • ${filter.reportType.name}",
                isMarathi = isMarathi,
                generatedAtMillis = ts
            )
        )
    }

    // --- Core Accounting / Zero-Double-Counting Engine ---

    private suspend fun computeProfitLossInternal(
        dairyId: Long?,
        startDate: String,
        endDate: String,
        periodMode: ProfitLossPeriodMode
    ): ProfitLossStatement {
        val milkSales = if (dairyId != null) {
            milkSaleDao.getActiveInRangeForDairy(dairyId, startDate, endDate)
        } else {
            milkSaleDao.getAllActiveInRange(startDate, endDate)
        }
        val feedOrders = if (dairyId != null) {
            financeDao.getCompletedFeedOrdersInRangeForDairy(dairyId, startDate, endDate)
        } else {
            financeDao.getAllCompletedFeedOrdersInRange(startDate, endDate)
        }
        val legacyFeedSales = if (dairyId != null) {
            financeDao.getLegacyFeedSalesInRangeForDairy(dairyId, startDate, endDate)
        } else {
            financeDao.getAllLegacyFeedSalesInRange(startDate, endDate)
        }
        val manualIncomes = (if (dairyId != null) {
            financeDao.getAllIncomesForDairyIncludingDeleted(dairyId)
        } else {
            financeDao.getAllIncomesCrossDairyIncludingDeleted()
        }).filter {
            it.isDeleted == 0 &&
                FinanceTransactionStatus.fromCode(it.transactionStatus) == FinanceTransactionStatus.POSTED &&
                it.incomeDate >= startDate &&
                it.incomeDate <= endDate
        }
        val expenses = (if (dairyId != null) {
            expenseDao.getAllForDairyIncludingDeleted(dairyId)
        } else {
            expenseDao.getAllCrossDairyIncludingDeleted()
        }).filter {
            it.isDeleted == 0 &&
                it.expenseDate >= startDate &&
                it.expenseDate <= endDate
        }

        val feedPurchases = if (dairyId != null) {
            financeDao.getCompletedFeedPurchasesInRangeForDairy(dairyId, startDate, endDate)
        } else {
            financeDao.getAllCompletedFeedPurchasesInRange(startDate, endDate)
        }
        val feedPayments = if (dairyId != null) {
            financeDao.getPostedFeedPaymentsInRangeForDairy(dairyId, startDate, endDate)
        } else {
            financeDao.getAllPostedFeedPaymentsInRange(startDate, endDate)
        }
        val milkProcurementSum = if (dairyId != null) {
            financeDao.getMilkProcurementSumForDairy(dairyId, startDate, endDate)
        } else {
            financeDao.getAllMilkProcurementSum(startDate, endDate)
        }

        // 1. Milk Sales (Integrated Revenue)
        var milkSalesTotal = DairyFinanceValidation.ZERO
        var milkSalesCollected = DairyFinanceValidation.ZERO
        var milkSalesOutstanding = DairyFinanceValidation.ZERO
        milkSales.forEach { ms ->
            val amt = DairyFinanceValidation.parseScale2(ms.totalAmount)
            milkSalesTotal = milkSalesTotal.add(amt)
            if (ms.isPaid == 1) {
                milkSalesCollected = milkSalesCollected.add(amt)
            } else {
                milkSalesOutstanding = milkSalesOutstanding.add(amt)
            }
        }

        // 2. Feed Sales (Phase 13 FeedOrderEntity + legacy AnimalFeedSaleEntity — NEVER adds FeedCustomerPaymentEntity onto Income!)
        var feedSalesTotal = DairyFinanceValidation.ZERO
        var feedSalesCollected = DairyFinanceValidation.ZERO
        var feedSalesOutstanding = DairyFinanceValidation.ZERO
        feedOrders.forEach { fo ->
            val total = DairyFinanceValidation.parseScale2(fo.totalAmount)
            val outstanding = DairyFinanceValidation.parseScale2(fo.pendingDueAmount).min(total)
            val collectedOrSettled = total.subtract(outstanding).max(DairyFinanceValidation.ZERO)
            feedSalesTotal = feedSalesTotal.add(total)
            feedSalesCollected = feedSalesCollected.add(collectedOrSettled)
            feedSalesOutstanding = feedSalesOutstanding.add(outstanding)
        }
        legacyFeedSales.forEach { ls ->
            val total = DairyFinanceValidation.parseScale2(ls.totalAmount)
            feedSalesTotal = feedSalesTotal.add(total)
            when (FeedSettlementMode.fromCode(ls.settlementMode)) {
                FeedSettlementMode.CREDIT_DUE -> {
                    feedSalesOutstanding = feedSalesOutstanding.add(total)
                }
                FeedSettlementMode.CASH_PAID, FeedSettlementMode.DEDUCT_FROM_BILL -> {
                    feedSalesCollected = feedSalesCollected.add(total)
                }
            }
        }

        // 3. Manual Dairy Incomes (Only active POSTED records)
        var manualMilkIncome = DairyFinanceValidation.ZERO
        var manualFeedIncome = DairyFinanceValidation.ZERO
        var manualOtherIncome = DairyFinanceValidation.ZERO
        var manualAdditionalIncome = DairyFinanceValidation.ZERO
        manualIncomes.forEach { inc ->
            val amt = DairyFinanceValidation.parseScale2(inc.amount)
            when (IncomeCategory.fromCode(inc.incomeCategory)) {
                IncomeCategory.MILK_SALES_INCOME -> manualMilkIncome = manualMilkIncome.add(amt)
                IncomeCategory.ANIMAL_FEED_SALES_INCOME -> manualFeedIncome = manualFeedIncome.add(amt)
                IncomeCategory.OTHER_DAIRY_INCOME -> manualOtherIncome = manualOtherIncome.add(amt)
                IncomeCategory.ADDITIONAL_INCOME -> manualAdditionalIncome = manualAdditionalIncome.add(amt)
            }
        }

        val combinedMilkIncome = scale2(milkSalesTotal.add(manualMilkIncome))
        val combinedFeedIncome = scale2(feedSalesTotal.add(manualFeedIncome))
        val manualTotal = scale2(
            manualMilkIncome.add(manualFeedIncome).add(manualOtherIncome).add(manualAdditionalIncome)
        )
        val totalRecognizedIncome = scale2(
            milkSalesTotal.add(feedSalesTotal).add(manualTotal)
        )
        val totalCashCollected = scale2(
            milkSalesCollected.add(feedSalesCollected).add(manualTotal)
        )
        val totalOutstanding = scale2(
            milkSalesOutstanding.add(feedSalesOutstanding)
        )

        // 4. Expenses (Paid vs Pending)
        var paidExpenses = DairyFinanceValidation.ZERO
        var pendingExpenses = DairyFinanceValidation.ZERO
        expenses.forEach { exp ->
            val amt = DairyFinanceValidation.parseScale2(exp.amount)
            if (ExpensePaymentStatus.fromCode(exp.paymentStatus) == ExpensePaymentStatus.PENDING) {
                pendingExpenses = pendingExpenses.add(amt)
            } else {
                paidExpenses = paidExpenses.add(amt)
            }
        }
        val totalExpenses = scale2(paidExpenses.add(pendingExpenses))
        val netProfitOrLoss = scale2(totalRecognizedIncome.subtract(totalExpenses))
        val marginPct = if (totalRecognizedIncome > BigDecimal.ZERO) {
            netProfitOrLoss.multiply(BigDecimal(100))
                .divide(totalRecognizedIncome, 2, RoundingMode.HALF_UP)
                .toDouble()
        } else {
            0.0
        }

        // 5. Category Breakdowns
        val incomeByCategory = buildList {
            if (combinedMilkIncome > BigDecimal.ZERO || milkSales.isNotEmpty() || manualMilkIncome > BigDecimal.ZERO) {
                add(
                    CategoryAmountBreakdown(
                        key = IncomeCategory.MILK_SALES_INCOME.name,
                        label = IncomeCategory.MILK_SALES_INCOME.name,
                        totalAmount = combinedMilkIncome,
                        paidAmount = scale2(milkSalesCollected.add(manualMilkIncome)),
                        pendingAmount = scale2(milkSalesOutstanding),
                        count = milkSales.size + manualIncomes.count { it.incomeCategory == IncomeCategory.MILK_SALES_INCOME.name }
                    )
                )
            }
            if (combinedFeedIncome > BigDecimal.ZERO || feedOrders.isNotEmpty() || legacyFeedSales.isNotEmpty() || manualFeedIncome > BigDecimal.ZERO) {
                add(
                    CategoryAmountBreakdown(
                        key = IncomeCategory.ANIMAL_FEED_SALES_INCOME.name,
                        label = IncomeCategory.ANIMAL_FEED_SALES_INCOME.name,
                        totalAmount = combinedFeedIncome,
                        paidAmount = scale2(feedSalesCollected.add(manualFeedIncome)),
                        pendingAmount = scale2(feedSalesOutstanding),
                        count = feedOrders.size + legacyFeedSales.size + manualIncomes.count { it.incomeCategory == IncomeCategory.ANIMAL_FEED_SALES_INCOME.name }
                    )
                )
            }
            if (manualOtherIncome > BigDecimal.ZERO) {
                add(
                    CategoryAmountBreakdown(
                        key = IncomeCategory.OTHER_DAIRY_INCOME.name,
                        label = IncomeCategory.OTHER_DAIRY_INCOME.name,
                        totalAmount = scale2(manualOtherIncome),
                        paidAmount = scale2(manualOtherIncome),
                        count = manualIncomes.count { it.incomeCategory == IncomeCategory.OTHER_DAIRY_INCOME.name }
                    )
                )
            }
            if (manualAdditionalIncome > BigDecimal.ZERO) {
                add(
                    CategoryAmountBreakdown(
                        key = IncomeCategory.ADDITIONAL_INCOME.name,
                        label = IncomeCategory.ADDITIONAL_INCOME.name,
                        totalAmount = scale2(manualAdditionalIncome),
                        paidAmount = scale2(manualAdditionalIncome),
                        count = manualIncomes.count { it.incomeCategory == IncomeCategory.ADDITIONAL_INCOME.name }
                    )
                )
            }
        }

        val expenseByCategory = expenses.groupBy { exp ->
            if (ExpenseCategory.fromCode(exp.category) == ExpenseCategory.CUSTOM && !exp.customCategoryName.isNullOrBlank()) {
                "CUSTOM:${exp.customCategoryName}"
            } else {
                ExpenseCategory.fromCode(exp.category).name
            }
        }.map { (key, list) ->
            val label = if (key.startsWith("CUSTOM:")) key.removePrefix("CUSTOM:") else key
            var paidCat = DairyFinanceValidation.ZERO
            var pendCat = DairyFinanceValidation.ZERO
            list.forEach { e ->
                val a = DairyFinanceValidation.parseScale2(e.amount)
                if (ExpensePaymentStatus.fromCode(e.paymentStatus) == ExpensePaymentStatus.PENDING) {
                    pendCat = pendCat.add(a)
                } else {
                    paidCat = paidCat.add(a)
                }
            }
            CategoryAmountBreakdown(
                key = if (key.startsWith("CUSTOM:")) ExpenseCategory.CUSTOM.name else key,
                label = label,
                totalAmount = scale2(paidCat.add(pendCat)),
                paidAmount = scale2(paidCat),
                pendingAmount = scale2(pendCat),
                count = list.size
            )
        }.sortedByDescending { it.totalAmount }

        // 6. Payment Mode Breakdown (Collected Income Cash + Paid Expenses)
        val incomeByMode = mutableMapOf<PaymentMode, BigDecimal>()
        val expenseByMode = mutableMapOf<PaymentMode, BigDecimal>()
        val countByMode = mutableMapOf<PaymentMode, Int>()

        fun addIncomeMode(mode: PaymentMode, amt: BigDecimal) {
            if (amt <= BigDecimal.ZERO) return
            incomeByMode[mode] = (incomeByMode[mode] ?: DairyFinanceValidation.ZERO).add(amt)
            countByMode[mode] = (countByMode[mode] ?: 0) + 1
        }
        fun addExpenseMode(mode: PaymentMode, amt: BigDecimal) {
            if (amt <= BigDecimal.ZERO) return
            expenseByMode[mode] = (expenseByMode[mode] ?: DairyFinanceValidation.ZERO).add(amt)
            countByMode[mode] = (countByMode[mode] ?: 0) + 1
        }

        milkSales.filter { it.isPaid == 1 }.forEach { ms ->
            addIncomeMode(PaymentMode.fromCode(ms.paymentMode), DairyFinanceValidation.parseScale2(ms.totalAmount))
        }
        feedOrders.forEach { fo ->
            val upfront = DairyFinanceValidation.parseScale2(fo.paidAtSaleAmount)
            val deducted = DairyFinanceValidation.parseScale2(fo.billDeductedAmount)
            addIncomeMode(PaymentMode.CASH, upfront)
            addIncomeMode(PaymentMode.OTHER, deducted)
        }
        feedPayments.forEach { fp ->
            addIncomeMode(PaymentMode.fromCode(fp.paymentMode), DairyFinanceValidation.parseScale2(fp.amount))
        }
        legacyFeedSales.filter { FeedSettlementMode.fromCode(it.settlementMode) != FeedSettlementMode.CREDIT_DUE }.forEach { ls ->
            addIncomeMode(PaymentMode.CASH, DairyFinanceValidation.parseScale2(ls.totalAmount))
        }
        manualIncomes.forEach { inc ->
            addIncomeMode(PaymentMode.fromCode(inc.paymentMode), DairyFinanceValidation.parseScale2(inc.amount))
        }
        expenses.filter { ExpensePaymentStatus.fromCode(it.paymentStatus) == ExpensePaymentStatus.PAID }.forEach { exp ->
            addExpenseMode(PaymentMode.fromCode(exp.paymentMode), DairyFinanceValidation.parseScale2(exp.amount))
        }

        val paymentModeBreakdowns = PaymentMode.entries.mapNotNull { mode ->
            val incAmt = scale2(incomeByMode[mode] ?: DairyFinanceValidation.ZERO)
            val expAmt = scale2(expenseByMode[mode] ?: DairyFinanceValidation.ZERO)
            val cnt = countByMode[mode] ?: 0
            if (cnt == 0 && incAmt == DairyFinanceValidation.ZERO && expAmt == DairyFinanceValidation.ZERO) {
                null
            } else {
                PaymentModeBreakdown(mode, incAmt, expAmt, cnt)
            }
        }

        // 7. Trend Points (by Day or Month depending on periodMode)
        val bucketIncome = sortedMapOf<String, BigDecimal>()
        val bucketExpense = sortedMapOf<String, BigDecimal>()
        fun bucketKey(dateIso: String): String = when (periodMode) {
            ProfitLossPeriodMode.YEARLY -> dateIso.take(7)
            else -> dateIso.take(10)
        }
        milkSales.forEach {
            val k = bucketKey(it.saleDate)
            bucketIncome[k] = (bucketIncome[k] ?: DairyFinanceValidation.ZERO).add(DairyFinanceValidation.parseScale2(it.totalAmount))
        }
        feedOrders.forEach {
            val k = bucketKey(it.saleDate)
            bucketIncome[k] = (bucketIncome[k] ?: DairyFinanceValidation.ZERO).add(DairyFinanceValidation.parseScale2(it.totalAmount))
        }
        legacyFeedSales.forEach {
            val k = bucketKey(it.saleDate)
            bucketIncome[k] = (bucketIncome[k] ?: DairyFinanceValidation.ZERO).add(DairyFinanceValidation.parseScale2(it.totalAmount))
        }
        manualIncomes.forEach {
            val k = bucketKey(it.incomeDate)
            bucketIncome[k] = (bucketIncome[k] ?: DairyFinanceValidation.ZERO).add(DairyFinanceValidation.parseScale2(it.amount))
        }
        expenses.forEach {
            val k = bucketKey(it.expenseDate)
            bucketExpense[k] = (bucketExpense[k] ?: DairyFinanceValidation.ZERO).add(DairyFinanceValidation.parseScale2(it.amount))
        }
        val allBuckets = (bucketIncome.keys + bucketExpense.keys).toSortedSet()
        val trendPoints = allBuckets.map { key ->
            val inc = scale2(bucketIncome[key] ?: DairyFinanceValidation.ZERO)
            val exp = scale2(bucketExpense[key] ?: DairyFinanceValidation.ZERO)
            IncomeVsExpenseTrendPoint(
                periodKey = key,
                periodLabel = if (key.length == 10) DateTimeFormatterUtil.formatIndianDate(key) else key,
                incomeAmount = inc,
                expenseAmount = exp,
                netProfitLoss = scale2(inc.subtract(exp))
            )
        }

        // 8. Informational Context (NOT added to P&L totals)
        val feedPurchasesRef = scale2(
            feedPurchases.fold(DairyFinanceValidation.ZERO) { acc, fp ->
                acc.add(DairyFinanceValidation.parseScale2(fp.totalAmount))
            }
        )
        val feedPaymentsCollectedRef = scale2(
            feedPayments.fold(DairyFinanceValidation.ZERO) { acc, fp ->
                acc.add(DairyFinanceValidation.parseScale2(fp.amount))
            }
        )
        val milkProcRef = scale2(BigDecimal.valueOf(milkProcurementSum))
        val dairyProfile = resolveDairyProfile(dairyId)
        val dairyName = when {
            dairyId == null -> "All Dairies"
            dairyProfile != null && dairyProfile.dairyName.isNotBlank() -> dairyProfile.dairyName
            else -> "Dairy #$dairyId"
        }

        return ProfitLossStatement(
            dairyId = dairyId,
            dairyName = dairyName,
            startDate = startDate,
            endDate = endDate,
            periodMode = periodMode,
            milkSalesTotal = scale2(milkSalesTotal),
            milkSalesCollected = scale2(milkSalesCollected),
            milkSalesOutstanding = scale2(milkSalesOutstanding),
            feedSalesTotal = scale2(feedSalesTotal),
            feedSalesCollected = scale2(feedSalesCollected),
            feedSalesOutstanding = scale2(feedSalesOutstanding),
            manualDairyIncomeTotal = scale2(manualTotal),
            manualOtherIncomeTotal = scale2(manualOtherIncome),
            manualAdditionalIncomeTotal = scale2(manualAdditionalIncome),
            totalRecognizedIncome = totalRecognizedIncome,
            totalCashCollected = totalCashCollected,
            totalCustomerOutstanding = totalOutstanding,
            paidExpensesTotal = scale2(paidExpenses),
            pendingExpensesTotal = scale2(pendingExpenses),
            totalExpenses = totalExpenses,
            netProfitOrLoss = netProfitOrLoss,
            isProfit = netProfitOrLoss >= BigDecimal.ZERO,
            profitMarginPercent = marginPct,
            incomeByCategory = incomeByCategory,
            expenseByCategory = expenseByCategory,
            paymentModeBreakdowns = paymentModeBreakdowns,
            trendPoints = trendPoints,
            feedPurchasesReferenceTotal = feedPurchasesRef,
            milkProcurementReferenceTotal = milkProcRef,
            feedPaymentsCollectedReferenceTotal = feedPaymentsCollectedRef
        )
    }

    private suspend fun collectIntegratedIncomeLines(
        dairyId: Long?,
        startDate: String,
        endDate: String
    ): List<IncomeLineSummary> {
        val milkSales = if (dairyId != null) {
            milkSaleDao.getActiveInRangeForDairy(dairyId, startDate, endDate)
        } else {
            milkSaleDao.getAllActiveInRange(startDate, endDate)
        }
        val feedOrders = if (dairyId != null) {
            financeDao.getCompletedFeedOrdersInRangeForDairy(dairyId, startDate, endDate)
        } else {
            financeDao.getAllCompletedFeedOrdersInRange(startDate, endDate)
        }
        val legacyFeedSales = if (dairyId != null) {
            financeDao.getLegacyFeedSalesInRangeForDairy(dairyId, startDate, endDate)
        } else {
            financeDao.getAllLegacyFeedSalesInRange(startDate, endDate)
        }
        val manualIncomes = (if (dairyId != null) {
            financeDao.getAllIncomesForDairyIncludingDeleted(dairyId)
        } else {
            financeDao.getAllIncomesCrossDairyIncludingDeleted()
        }).filter {
            it.isDeleted == 0 &&
                FinanceTransactionStatus.fromCode(it.transactionStatus) == FinanceTransactionStatus.POSTED &&
                it.incomeDate >= startDate &&
                it.incomeDate <= endDate
        }

        val lines = mutableListOf<IncomeLineSummary>()
        milkSales.forEach { ms ->
            val total = DairyFinanceValidation.parseScale2(ms.totalAmount)
            val collected = if (ms.isPaid == 1) total else DairyFinanceValidation.ZERO
            val outstanding = if (ms.isPaid == 1) DairyFinanceValidation.ZERO else total
            lines.add(
                IncomeLineSummary(
                    sourceLabel = "Milk Sale",
                    category = IncomeCategory.MILK_SALES_INCOME,
                    recordNumber = "MS-${ms.saleId}",
                    dateIso = ms.saleDate,
                    title = "${ms.milkType} Milk Sale (${String.format(Locale.US, "%.2f", ms.liters)}L)",
                    partyName = ms.buyerName,
                    totalAmount = total,
                    collectedAmount = collected,
                    outstandingAmount = outstanding,
                    paymentMode = PaymentMode.fromCode(ms.paymentMode),
                    isAutoLinked = true
                )
            )
        }
        feedOrders.forEach { fo ->
            val total = DairyFinanceValidation.parseScale2(fo.totalAmount)
            val out = DairyFinanceValidation.parseScale2(fo.pendingDueAmount).min(total)
            val col = total.subtract(out).max(DairyFinanceValidation.ZERO)
            lines.add(
                IncomeLineSummary(
                    sourceLabel = "Feed Sale",
                    category = IncomeCategory.ANIMAL_FEED_SALES_INCOME,
                    recordNumber = fo.orderNumber,
                    dateIso = fo.saleDate,
                    title = "Animal Feed Order (${fo.settlementMode})",
                    partyName = fo.customerNameSnapshot,
                    totalAmount = total,
                    collectedAmount = col,
                    outstandingAmount = out,
                    paymentMode = if (fo.paidAtSaleAmount != "0.00") PaymentMode.CASH else PaymentMode.OTHER,
                    isAutoLinked = true
                )
            )
        }
        legacyFeedSales.forEach { ls ->
            val total = DairyFinanceValidation.parseScale2(ls.totalAmount)
            val isCredit = FeedSettlementMode.fromCode(ls.settlementMode) == FeedSettlementMode.CREDIT_DUE
            lines.add(
                IncomeLineSummary(
                    sourceLabel = "Feed Sale",
                    category = IncomeCategory.ANIMAL_FEED_SALES_INCOME,
                    recordNumber = "FSL-${ls.feedSaleId}",
                    dateIso = ls.saleDate,
                    title = ls.feedItemName,
                    partyName = ls.customerNameSnapshot,
                    totalAmount = total,
                    collectedAmount = if (isCredit) DairyFinanceValidation.ZERO else total,
                    outstandingAmount = if (isCredit) total else DairyFinanceValidation.ZERO,
                    paymentMode = PaymentMode.CASH,
                    isAutoLinked = true
                )
            )
        }
        manualIncomes.forEach { inc ->
            val total = DairyFinanceValidation.parseScale2(inc.amount)
            lines.add(
                IncomeLineSummary(
                    sourceLabel = "Manual Income",
                    category = IncomeCategory.fromCode(inc.incomeCategory),
                    recordNumber = inc.incomeNumber,
                    dateIso = inc.incomeDate,
                    title = inc.incomeTitle,
                    partyName = inc.receivedFrom,
                    totalAmount = total,
                    collectedAmount = total,
                    outstandingAmount = DairyFinanceValidation.ZERO,
                    paymentMode = PaymentMode.fromCode(inc.paymentMode),
                    isAutoLinked = false
                )
            )
        }
        return lines.sortedWith(compareByDescending<IncomeLineSummary> { it.dateIso }.thenByDescending { it.recordNumber })
    }

    private suspend fun nextSequenceCode(prefix: String, dairyId: Long, yearPart: String): String {
        val cleanYear = yearPart.takeIf { it.length == 4 } ?: DateTimeFormatterUtil.todayIsoDate().take(4)
        val key = "${prefix}_${dairyId}_$cleanYear"
        val nextNum = (financeDao.getSequence(key)?.lastNumber ?: 0L) + 1L
        financeDao.upsertSequence(FinanceSequenceEntity(sequenceKey = key, lastNumber = nextNum))
        return "$prefix-$cleanYear-${nextNum.toString().padStart(5, '0')}"
    }

    private suspend fun resolveDairyProfile(dairyId: Long?): DairyProfile? {
        val entity = if (dairyId != null) {
            dairyProfileDao.getDairyProfileListCompat().firstOrNull { it.dairyId == dairyId }
                ?: dairyProfileDao.getDairyProfileByOwnerId(dairyId)
        } else {
            dairyProfileDao.getDairyProfile()
        } ?: return null
        return DairyProfile(
            dairyId = entity.dairyId,
            ownerId = entity.ownerId,
            dairyName = entity.dairyName,
            dairyCode = entity.dairyCode,
            ownerName = entity.ownerName,
            mobileNumber = entity.mobileNumber,
            address = entity.address,
            village = entity.village,
            taluka = entity.taluka,
            district = entity.district,
            state = entity.state,
            logoPath = entity.logoPath,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
            tenantDairyCode = entity.tenantDairyCode,
            contactNumber = entity.contactNumber
        )
    }

    private suspend fun com.omkar.dairy.data.dao.OwnerDao.getAllOwnersListCompat() =
        observeAllOwners().first()

    private suspend fun com.omkar.dairy.data.dao.DairyProfileDao.getDairyProfileListCompat() =
        observeAllDairyProfiles().first()

    private fun normalizeRange(startDate: String, endDate: String): Pair<String, String> {
        val s = if (DairyFinanceValidation.isValidIsoDate(startDate)) startDate.trim() else "2000-01-01"
        val e = if (DairyFinanceValidation.isValidIsoDate(endDate)) endDate.trim() else DateTimeFormatterUtil.todayIsoDate()
        return if (s <= e) s to e else e to s
    }

    private fun scale2(v: BigDecimal): BigDecimal = v.setScale(2, RoundingMode.HALF_UP)

    private fun emptyProfitLoss(startDate: String, endDate: String, mode: ProfitLossPeriodMode) = ProfitLossStatement(
        dairyId = null,
        dairyName = "",
        startDate = startDate,
        endDate = endDate,
        periodMode = mode,
        milkSalesTotal = DairyFinanceValidation.ZERO,
        milkSalesCollected = DairyFinanceValidation.ZERO,
        milkSalesOutstanding = DairyFinanceValidation.ZERO,
        feedSalesTotal = DairyFinanceValidation.ZERO,
        feedSalesCollected = DairyFinanceValidation.ZERO,
        feedSalesOutstanding = DairyFinanceValidation.ZERO,
        manualDairyIncomeTotal = DairyFinanceValidation.ZERO,
        manualOtherIncomeTotal = DairyFinanceValidation.ZERO,
        manualAdditionalIncomeTotal = DairyFinanceValidation.ZERO,
        totalRecognizedIncome = DairyFinanceValidation.ZERO,
        totalCashCollected = DairyFinanceValidation.ZERO,
        totalCustomerOutstanding = DairyFinanceValidation.ZERO,
        paidExpensesTotal = DairyFinanceValidation.ZERO,
        pendingExpensesTotal = DairyFinanceValidation.ZERO,
        totalExpenses = DairyFinanceValidation.ZERO,
        netProfitOrLoss = DairyFinanceValidation.ZERO,
        isProfit = true,
        profitMarginPercent = 0.0,
        incomeByCategory = emptyList(),
        expenseByCategory = emptyList(),
        paymentModeBreakdowns = emptyList(),
        trendPoints = emptyList(),
        feedPurchasesReferenceTotal = DairyFinanceValidation.ZERO,
        milkProcurementReferenceTotal = DairyFinanceValidation.ZERO,
        feedPaymentsCollectedReferenceTotal = DairyFinanceValidation.ZERO
    )

    private fun DairyExpenseEntity.toDomain() = DairyExpense(
        expenseId = expenseId,
        expenseDate = expenseDate,
        category = ExpenseCategory.fromCode(category),
        title = title,
        amount = DairyFinanceValidation.parseScale2(amount),
        paymentMode = PaymentMode.fromCode(paymentMode),
        paidTo = paidTo,
        remarks = remarks,
        createdAt = createdAt,
        updatedAt = updatedAt,
        ownerId = ownerId,
        dairyId = dairyId,
        expenseNumber = expenseNumber.ifBlank { "EXP-${expenseId.toString().padStart(5, '0')}" },
        customCategoryId = customCategoryId,
        customCategoryName = customCategoryName,
        paymentStatus = ExpensePaymentStatus.fromCode(paymentStatus),
        receiptAttachmentUri = receiptAttachmentUri,
        createdBy = createdBy,
        updatedBy = updatedBy,
        isDeleted = isDeleted == 1,
        deletedAt = deletedAt,
        deletedBy = deletedBy,
        deletionReason = deletionReason,
        syncUuid = syncUuid
    )

    private fun CustomExpenseCategoryEntity.toDomain() = CustomExpenseCategory(
        categoryId = categoryId,
        ownerId = ownerId,
        dairyId = dairyId,
        categoryName = categoryName,
        normalizedName = normalizedName,
        description = description,
        isActive = isActive == 1,
        createdBy = createdBy,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    private fun DairyIncomeEntity.toDomain() = DairyIncome(
        incomeId = incomeId,
        ownerId = ownerId,
        dairyId = dairyId,
        incomeNumber = incomeNumber,
        incomeTitle = incomeTitle,
        incomeCategory = IncomeCategory.fromCode(incomeCategory),
        amount = DairyFinanceValidation.parseScale2(amount),
        incomeDate = incomeDate,
        paymentMode = PaymentMode.fromCode(paymentMode),
        receivedFrom = receivedFrom,
        description = description,
        referenceNumber = referenceNumber,
        receiptAttachmentUri = receiptAttachmentUri,
        transactionStatus = FinanceTransactionStatus.fromCode(transactionStatus),
        isDeleted = isDeleted == 1,
        deletedAt = deletedAt,
        deletedBy = deletedBy,
        deletionReason = deletionReason,
        createdBy = createdBy,
        createdAt = createdAt,
        updatedBy = updatedBy,
        updatedAt = updatedAt,
        syncUuid = syncUuid
    )
}
