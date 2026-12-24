package com.omkar.dairy.data.repository

import android.content.Context
import android.net.Uri
import com.omkar.dairy.data.entity.AdvanceAdjustmentEntity
import com.omkar.dairy.data.entity.AnimalFeedSaleEntity
import com.omkar.dairy.data.entity.ApplicationActivityEntity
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
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.MilkSaleEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.ReportAuditEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.receipt.FinancePdfAndExportGenerator
import com.omkar.dairy.data.receipt.ReportCsvGenerator
import com.omkar.dairy.data.receipt.ReportPdfGenerator
import com.omkar.dairy.domain.model.AdvanceReportData
import com.omkar.dairy.domain.model.AnalyticsDashboardData
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerWiseReportData
import com.omkar.dairy.domain.model.DailyMilkReportData
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.DairyOption
import com.omkar.dairy.domain.model.DairyPerformanceReportData
import com.omkar.dairy.domain.model.DairyPerformanceRow
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpensePaymentStatus
import com.omkar.dairy.domain.model.FatSnfAnalysisReportData
import com.omkar.dairy.domain.model.FeedCustomerLedgerReportData
import com.omkar.dairy.domain.model.FeedOrderStatus
import com.omkar.dairy.domain.model.FeedSalesStockReportData
import com.omkar.dairy.domain.model.FinanceReportFilter
import com.omkar.dairy.domain.model.FinanceReportType
import com.omkar.dairy.domain.model.FinanceResult
import com.omkar.dairy.domain.model.FinanceTransactionStatus
import com.omkar.dairy.domain.model.FinancialSummaryReportData
import com.omkar.dairy.domain.model.GeneratedReportCsv
import com.omkar.dairy.domain.model.GeneratedReportPdf
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MilkTypeReportData
import com.omkar.dairy.domain.model.MonthlyReportData
import com.omkar.dairy.domain.model.OutstandingReportData
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentReportData
import com.omkar.dairy.domain.model.PeriodComparisonMetrics
import com.omkar.dairy.domain.model.PeriodComparisonReportData
import com.omkar.dairy.domain.model.ProfitLossPeriodMode
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReportAuditLog
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.domain.model.ReportCsvResult
import com.omkar.dairy.domain.model.ReportDateFilterState
import com.omkar.dairy.domain.model.ReportPdfResult
import com.omkar.dairy.domain.model.SessionReportData
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.YearlyReportData
import com.omkar.dairy.domain.repository.DairyFinanceRepository
import com.omkar.dairy.domain.repository.ReportRepository
import com.omkar.dairy.domain.usecase.DairyFinanceValidation
import com.omkar.dairy.domain.usecase.ReportCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class ReportRepositoryImpl(
    private val context: Context,
    private val database: OmkarDairyDatabase,
    private val sessionPreferences: SessionPreferences? = null,
    private val dairyFinanceRepository: DairyFinanceRepository? = null
) : ReportRepository {

    private val appContext = context.applicationContext
    private val pdfGenerator by lazy { ReportPdfGenerator(appContext) }
    private val financePdfGenerator by lazy { FinancePdfAndExportGenerator(appContext) }

    private val reportDao = database.reportDao()
    private val reportAuditDao = database.reportAuditDao()
    private val customerDao = database.customerDao()
    private val collectionDao = database.milkCollectionDao()
    private val ledgerDao = database.customerLedgerDao()
    private val advanceDao = database.customerAdvanceDao()
    private val dairyProfileDao = database.dairyProfileDao()
    private val ownerDao = database.ownerDao()
    private val activityDao = database.applicationActivityDao()
    private val dairyExpenseDao = database.dairyExpenseDao()
    private val dairyFinanceDao = database.dairyFinanceDao()
    private val milkSaleDao = database.milkSaleDao()

    private sealed interface ReportTenantScope {
        data object LegacyUnfiltered : ReportTenantScope
        data object Denied : ReportTenantScope
        data class OwnerScoped(val ownerId: Long, val dairyId: Long) : ReportTenantScope
        data class AdminScoped(val dairyIdFilter: Long?) : ReportTenantScope
    }

    private fun observeScope(dairyIdFilter: Long? = null): Flow<ReportTenantScope> {
        if (sessionPreferences == null) {
            return flowOf(ReportTenantScope.LegacyUnfiltered)
        }
        return combine(
            sessionPreferences.sessionStateFlow,
            dairyProfileDao.observeAllDairyProfiles()
        ) { session, profiles ->
            if (!session.isLoggedIn) return@combine ReportTenantScope.Denied
            when (session.role) {
                SessionRole.CUSTOMER, SessionRole.NONE -> ReportTenantScope.Denied
                SessionRole.ADMIN -> ReportTenantScope.AdminScoped(dairyIdFilter)
                SessionRole.OWNER -> {
                    val check = SecurityCoordinator.validateOwnerSessionState(
                        database = database,
                        session = session,
                        featureName = "report_read"
                    )
                    if (check !is SecurityCoordinator.LocalSessionValidationResult.Valid) {
                        ReportTenantScope.Denied
                    } else {
                        val oid = check.owner.ownerId
                        val did = session.dairyId ?: profiles.firstOrNull { it.ownerId == oid }?.dairyId ?: check.resolvedDairyId
                        if (dairyIdFilter != null && dairyIdFilter != did) {
                            ReportTenantScope.Denied
                        } else {
                            ReportTenantScope.OwnerScoped(oid, did)
                        }
                    }
                }
            }
        }
    }

    private suspend fun getActiveDairyProfileForHeader(dairyIdFilter: Long? = null): DairyProfile? {
        val profiles = dairyProfileDao.observeAllDairyProfiles().first()
        val session = sessionPreferences?.getSessionState()
        val targetEntity = when {
            dairyIdFilter != null -> profiles.firstOrNull { it.dairyId == dairyIdFilter }
            session?.role == SessionRole.OWNER -> {
                val oid = session.ownerId
                val did = session.dairyId
                profiles.firstOrNull { (did != null && it.dairyId == did) || (oid != null && it.ownerId == oid) }
            }
            else -> dairyProfileDao.getDairyProfile() ?: profiles.firstOrNull()
        }
        return targetEntity?.toReportDairyDomain()
    }

    private fun filterCustomersForScope(
        customers: List<CustomerEntity>,
        scope: ReportTenantScope
    ): List<CustomerEntity> {
        return when (scope) {
            ReportTenantScope.LegacyUnfiltered -> customers
            ReportTenantScope.Denied -> emptyList()
            is ReportTenantScope.OwnerScoped -> customers.filter { it.dairyId == scope.dairyId }
            is ReportTenantScope.AdminScoped -> {
                val target = scope.dairyIdFilter
                if (target == null) customers else customers.filter { it.dairyId == target }
            }
        }
    }

    private fun isRowInDairyScope(dairyId: Long, scope: ReportTenantScope): Boolean {
        return when (scope) {
            ReportTenantScope.LegacyUnfiltered -> true
            ReportTenantScope.Denied -> false
            is ReportTenantScope.OwnerScoped -> dairyId == scope.dairyId
            is ReportTenantScope.AdminScoped -> scope.dairyIdFilter == null || dairyId == scope.dairyIdFilter
        }
    }

    override fun observeDailyReport(startDate: String, endDate: String): Flow<DailyMilkReportData> {
        return combine(
            reportDao.observeFilteredCollections(startDate, endDate),
            customerDao.observeAllCustomers(),
            observeScope()
        ) { entities, custEntities, scope ->
            val allowedCustIds = filterCustomersForScope(custEntities, scope).map { it.customerId }.toSet()
            val scoped = if (scope is ReportTenantScope.LegacyUnfiltered) {
                entities
            } else {
                entities.filter { it.customerId in allowedCustIds }
            }
            ReportCalculator.computeDailyReport(
                startDate = startDate,
                endDate = endDate,
                collectionsInRange = scoped.map { it.toLedgerCollectionDomain() }
            )
        }
    }

    override fun observeMonthlyReport(month: Int, year: Int): Flow<MonthlyReportData> {
        val (startDate, endDate) = ReportCalculator.monthDateRange(month, year)
        return combine(
            reportDao.observeFilteredCollections(startDate, endDate),
            reportDao.observeTransactionsInRange(startDate, endDate),
            reportDao.observeAdvancesInRange(startDate, endDate),
            customerDao.observeAllCustomers(),
            ledgerDao.observeAllTransactions(),
            advanceDao.observeAllAdvances(),
            collectionDao.observeAllCollections(),
            observeScope()
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val scope = values[7] as ReportTenantScope
            @Suppress("UNCHECKED_CAST")
            val rawCustomers = values[3] as List<CustomerEntity>
            val scopedCustomerEntities = filterCustomersForScope(rawCustomers, scope)
            val allowedIds = scopedCustomerEntities.map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered

            @Suppress("UNCHECKED_CAST")
            val collMonth = (values[0] as List<MilkCollectionEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toLedgerCollectionDomain() }
            @Suppress("UNCHECKED_CAST")
            val txMonth = (values[1] as List<CustomerLedgerTransactionEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val advMonth = (values[2] as List<CustomerAdvanceEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toDomain() }
            val customers = scopedCustomerEntities.map { it.toLedgerCustomerDomain() }
            @Suppress("UNCHECKED_CAST")
            val allTx = (values[4] as List<CustomerLedgerTransactionEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val allAdv = (values[5] as List<CustomerAdvanceEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val allColl = (values[6] as List<MilkCollectionEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toLedgerCollectionDomain() }

            ReportCalculator.computeMonthlyReport(
                month = month,
                year = year,
                collectionsInMonth = collMonth,
                transactionsInMonth = txMonth,
                advancesInMonth = advMonth,
                allCustomers = customers,
                allTransactions = allTx,
                allAdvances = allAdv,
                allCollections = allColl
            )
        }
    }

    override fun observeYearlyReport(year: Int): Flow<YearlyReportData> {
        val (startDate, endDate) = ReportCalculator.yearDateRange(year)
        return combine(
            reportDao.observeFilteredCollections(startDate, endDate),
            reportDao.observeTransactionsInRange(startDate, endDate),
            reportDao.observeAdvancesInRange(startDate, endDate),
            customerDao.observeAllCustomers(),
            ledgerDao.observeAllTransactions(),
            advanceDao.observeAllAdvances(),
            collectionDao.observeAllCollections(),
            observeScope()
        ) { values ->
            val scope = values[7] as ReportTenantScope
            @Suppress("UNCHECKED_CAST")
            val rawCustomers = values[3] as List<CustomerEntity>
            val scopedCustomerEntities = filterCustomersForScope(rawCustomers, scope)
            val allowedIds = scopedCustomerEntities.map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered

            @Suppress("UNCHECKED_CAST")
            val collYear = (values[0] as List<MilkCollectionEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toLedgerCollectionDomain() }
            @Suppress("UNCHECKED_CAST")
            val txYear = (values[1] as List<CustomerLedgerTransactionEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val advYear = (values[2] as List<CustomerAdvanceEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toDomain() }
            val customers = scopedCustomerEntities.map { it.toLedgerCustomerDomain() }
            @Suppress("UNCHECKED_CAST")
            val allTx = (values[4] as List<CustomerLedgerTransactionEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val allAdv = (values[5] as List<CustomerAdvanceEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val allColl = (values[6] as List<MilkCollectionEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toLedgerCollectionDomain() }

            ReportCalculator.computeYearlyReport(
                year = year,
                collectionsInYear = collYear,
                transactionsInYear = txYear,
                advancesInYear = advYear,
                allCustomers = customers,
                allTransactions = allTx,
                allAdvances = allAdv,
                allCollections = allColl
            )
        }
    }

    override fun observeCustomerWiseReport(
        customerId: Long,
        startDate: String,
        endDate: String
    ): Flow<CustomerWiseReportData?> {
        return combine(
            customerDao.observeCustomerById(customerId),
            ledgerDao.observeTransactionsForCustomer(customerId),
            advanceDao.observeAdvancesForCustomer(customerId),
            collectionDao.observeCollectionsForCustomer(customerId),
            observeScope()
        ) { custEntity, txEntities, advEntities, collEntities, scope ->
            val entity = custEntity ?: return@combine null
            if (!isRowInDairyScope(entity.dairyId, scope)) return@combine null
            val customer = entity.toLedgerCustomerDomain()
            ReportCalculator.computeCustomerWiseReport(
                customer = customer,
                startDate = startDate,
                endDate = endDate,
                allCustomerTransactions = txEntities.map { it.toDomain() },
                allCustomerAdvances = advEntities.map { it.toDomain(customer.customerName, customer.customerCode) },
                allCustomerCollections = collEntities.map { it.toLedgerCollectionDomain() }
            )
        }
    }

    override fun observeMilkTypeReport(
        milkType: MilkType,
        startDate: String,
        endDate: String
    ): Flow<MilkTypeReportData> {
        return combine(
            reportDao.observeFilteredCollections(
                startDate = startDate,
                endDate = endDate,
                milkTypeFilter = milkType.name
            ),
            customerDao.observeAllCustomers(),
            observeScope()
        ) { list, custEntities, scope ->
            val allowedIds = filterCustomersForScope(custEntities, scope).map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered
            ReportCalculator.computeMilkTypeReport(
                milkType = milkType,
                startDate = startDate,
                endDate = endDate,
                collectionsInRange = list
                    .filter { unfiltered || it.customerId in allowedIds }
                    .map { it.toLedgerCollectionDomain() }
            )
        }
    }

    override fun observeSessionReport(
        session: CollectionSession,
        startDate: String,
        endDate: String
    ): Flow<SessionReportData> {
        return combine(
            reportDao.observeFilteredCollections(
                startDate = startDate,
                endDate = endDate,
                sessionFilter = session.name
            ),
            customerDao.observeAllCustomers(),
            observeScope()
        ) { list, custEntities, scope ->
            val allowedIds = filterCustomersForScope(custEntities, scope).map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered
            ReportCalculator.computeSessionReport(
                session = session,
                startDate = startDate,
                endDate = endDate,
                collectionsInRange = list
                    .filter { unfiltered || it.customerId in allowedIds }
                    .map { it.toLedgerCollectionDomain() }
            )
        }
    }

    override fun observePaymentReport(startDate: String, endDate: String): Flow<PaymentReportData> {
        return combine(
            reportDao.observePaymentsInRange(startDate, endDate),
            customerDao.observeAllCustomers(),
            observeScope()
        ) { txEntities, custEntities, scope ->
            val scopedCusts = filterCustomersForScope(custEntities, scope)
            val allowedIds = scopedCusts.map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered
            val custMap = scopedCusts.associate { it.customerId to it.toLedgerCustomerDomain() }
            ReportCalculator.computePaymentReport(
                startDate = startDate,
                endDate = endDate,
                transactionsInRange = txEntities
                    .filter { unfiltered || it.customerId in allowedIds }
                    .map { it.toDomain() },
                customersById = custMap
            )
        }
    }

    override fun observeAdvanceReport(startDate: String, endDate: String): Flow<AdvanceReportData> {
        return combine(
            reportDao.observeAdvancesInRange(startDate, endDate),
            reportDao.observeAdjustmentsInRange(startDate, endDate),
            ledgerDao.observeAllTransactions(),
            customerDao.observeAllCustomers(),
            observeScope()
        ) { advEntities, adjEntities, allTxEntities, custEntities, scope ->
            val scopedCusts = filterCustomersForScope(custEntities, scope)
            val allowedIds = scopedCusts.map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered
            val custMap = scopedCusts.associate { it.customerId to it.toLedgerCustomerDomain() }
            val advances = advEntities
                .filter { unfiltered || it.customerId in allowedIds }
                .map {
                    val c = custMap[it.customerId]
                    it.toDomain(c?.customerName ?: "", c?.customerCode ?: "")
                }
            ReportCalculator.computeAdvanceReport(
                startDate = startDate,
                endDate = endDate,
                advances = advances,
                adjustments = adjEntities
                    .filter { unfiltered || it.customerId in allowedIds }
                    .map { it.toDomain() },
                allTransactions = allTxEntities
                    .filter { unfiltered || it.customerId in allowedIds }
                    .map { it.toDomain() },
                customersById = custMap
            )
        }
    }

    override fun observeOutstandingReport(): Flow<OutstandingReportData> {
        return combine(
            customerDao.observeAllCustomers(),
            ledgerDao.observeAllTransactions(),
            advanceDao.observeAllAdvances(),
            collectionDao.observeAllCollections(),
            observeScope()
        ) { custEntities, txEntities, advEntities, collEntities, scope ->
            val scopedCusts = filterCustomersForScope(custEntities, scope)
            val allowedIds = scopedCusts.map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered
            val customers = scopedCusts.map { it.toLedgerCustomerDomain() }
            val custMap = customers.associateBy { it.customerId }
            ReportCalculator.computeOutstandingReport(
                allCustomers = customers,
                allTransactions = txEntities
                    .filter { unfiltered || it.customerId in allowedIds }
                    .map { it.toDomain() },
                allAdvances = advEntities
                    .filter { unfiltered || it.customerId in allowedIds }
                    .map {
                        val c = custMap[it.customerId]
                        it.toDomain(c?.customerName ?: "", c?.customerCode ?: "")
                    },
                allCollections = collEntities
                    .filter { unfiltered || it.customerId in allowedIds }
                    .map { it.toLedgerCollectionDomain() }
            )
        }
    }

    override fun observeFinancialSummary(startDate: String, endDate: String): Flow<FinancialSummaryReportData> {
        return combine(
            reportDao.observeFilteredCollections(startDate, endDate),
            reportDao.observeTransactionsInRange(startDate, endDate),
            reportDao.observeAdvancesInRange(startDate, endDate),
            reportDao.observeAdjustmentsInRange(startDate, endDate),
            ledgerDao.observeAllTransactions(),
            customerDao.observeAllCustomers(),
            observeScope()
        ) { values ->
            val scope = values[6] as ReportTenantScope
            @Suppress("UNCHECKED_CAST")
            val rawCustEntities = values[5] as List<CustomerEntity>
            val scopedCustEntities = filterCustomersForScope(rawCustEntities, scope)
            val allowedIds = scopedCustEntities.map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered
            val custMap = scopedCustEntities.associate { it.customerId to it.toLedgerCustomerDomain() }

            @Suppress("UNCHECKED_CAST")
            val coll = (values[0] as List<MilkCollectionEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toLedgerCollectionDomain() }
            @Suppress("UNCHECKED_CAST")
            val txRange = (values[1] as List<CustomerLedgerTransactionEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val advRange = (values[2] as List<CustomerAdvanceEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map {
                    val c = custMap[it.customerId]
                    it.toDomain(c?.customerName ?: "", c?.customerCode ?: "")
                }
            @Suppress("UNCHECKED_CAST")
            val adjRange = (values[3] as List<AdvanceAdjustmentEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val allTx = (values[4] as List<CustomerLedgerTransactionEntity>)
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toDomain() }

            ReportCalculator.computeFinancialSummary(
                startDate = startDate,
                endDate = endDate,
                collectionsInRange = coll,
                transactionsInRange = txRange,
                advancesInRange = advRange,
                adjustmentsInRange = adjRange,
                allTransactions = allTx,
                customersById = custMap
            )
        }
    }

    override fun observeRecentReportAudits(limit: Int): Flow<List<ReportAuditLog>> {
        return combine(
            reportAuditDao.observeRecentReportAudits(limit),
            customerDao.observeAllCustomers(),
            observeScope()
        ) { list, customers, scope ->
            if (scope is ReportTenantScope.Denied) return@combine emptyList()
            val scopedCustomerIds = filterCustomersForScope(customers, scope).map { it.customerId }.toSet()
            val filtered = when (scope) {
                ReportTenantScope.LegacyUnfiltered, is ReportTenantScope.AdminScoped -> list
                ReportTenantScope.Denied -> emptyList()
                is ReportTenantScope.OwnerScoped -> list.filter { item ->
                    item.customerId == null || item.customerId in scopedCustomerIds
                }
            }
            filtered.map {
                ReportAuditLog(
                    auditId = it.auditId,
                    reportType = ReportCategory.entries.firstOrNull { cat -> cat.name == it.reportType } ?: ReportCategory.DAILY,
                    action = it.action,
                    actorName = it.actorName,
                    dateRangeSummary = it.dateRangeSummary,
                    customerId = it.customerId,
                    fileName = it.fileName,
                    details = it.details,
                    createdAt = it.createdAt
                )
            }
        }
    }

    // --- Phase 15 Advanced Reports & Analytics ---

    override fun observeFatSnfAnalysisReport(
        startDate: String,
        endDate: String,
        milkTypeFilter: MilkType?,
        sessionFilter: CollectionSession?,
        dairyIdFilter: Long?
    ): Flow<FatSnfAnalysisReportData> {
        return combine(
            reportDao.observeFilteredCollections(
                startDate = startDate,
                endDate = endDate,
                milkTypeFilter = milkTypeFilter?.name ?: "ALL",
                sessionFilter = sessionFilter?.name ?: "ALL"
            ),
            customerDao.observeAllCustomers(),
            observeScope(dairyIdFilter)
        ) { collEntities, custEntities, scope ->
            val scopedCusts = filterCustomersForScope(custEntities, scope)
            val allowedIds = scopedCusts.map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered
            val custMap = scopedCusts.associate { it.customerId to it.toLedgerCustomerDomain() }
            val scopedCollections = collEntities
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toLedgerCollectionDomain() }
            ReportCalculator.computeFatSnfAnalysis(
                startDate = startDate,
                endDate = endDate,
                collectionsInRange = scopedCollections,
                customersById = custMap
            )
        }
    }

    override fun observeFeedSalesStockReport(
        startDate: String,
        endDate: String,
        dairyIdFilter: Long?
    ): Flow<FeedSalesStockReportData> {
        return combine(
            reportDao.observeAllFeedProducts(),
            reportDao.observeAllFeedOrders(),
            reportDao.observeAllFeedOrderItems(),
            reportDao.observeAllFeedPurchases(),
            reportDao.observeAllLegacyFeedSales(),
            customerDao.observeAllCustomers(),
            observeScope(dairyIdFilter)
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val prodEntities = values[0] as List<FeedProductEntity>
            @Suppress("UNCHECKED_CAST")
            val orderEntities = values[1] as List<FeedOrderEntity>
            @Suppress("UNCHECKED_CAST")
            val itemEntities = values[2] as List<FeedOrderItemEntity>
            @Suppress("UNCHECKED_CAST")
            val purchaseEntities = values[3] as List<FeedPurchaseEntity>
            @Suppress("UNCHECKED_CAST")
            val legacyEntities = values[4] as List<AnimalFeedSaleEntity>
            @Suppress("UNCHECKED_CAST")
            val custEntities = values[5] as List<CustomerEntity>
            val scope = values[6] as ReportTenantScope

            val allowedCustomerIds = filterCustomersForScope(custEntities, scope).map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered
            val itemsByOrder = itemEntities.groupBy { it.orderId }

            val products = prodEntities
                .filter { isRowInDairyScope(it.dairyId, scope) }
                .map { it.toDomain() }
            val orders = orderEntities
                .filter { isRowInDairyScope(it.dairyId, scope) }
                .map { o -> o.toDomain(itemsByOrder[o.orderId].orEmpty().map { it.toDomain() }) }
            val purchases = purchaseEntities
                .filter { isRowInDairyScope(it.dairyId, scope) }
                .map { it.toDomain(emptyList()) }
            val legacy = legacyEntities
                .filter { unfiltered || it.customerId in allowedCustomerIds }
                .map { it.toLegacyFeedDomain() }

            ReportCalculator.computeFeedSalesStockReport(
                startDate = startDate,
                endDate = endDate,
                products = products,
                orders = orders,
                purchases = purchases,
                legacySales = legacy
            )
        }
    }

    override fun observeFeedCustomerLedgerReport(
        startDate: String,
        endDate: String,
        dairyIdFilter: Long?
    ): Flow<FeedCustomerLedgerReportData> {
        return combine(
            customerDao.observeAllCustomers(),
            reportDao.observeAllFeedOrders(),
            reportDao.observeAllFeedOrderItems(),
            reportDao.observeAllFeedPayments(),
            reportDao.observeAllLegacyFeedSales(),
            observeScope(dairyIdFilter)
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val custEntities = values[0] as List<CustomerEntity>
            @Suppress("UNCHECKED_CAST")
            val orderEntities = values[1] as List<FeedOrderEntity>
            @Suppress("UNCHECKED_CAST")
            val itemEntities = values[2] as List<FeedOrderItemEntity>
            @Suppress("UNCHECKED_CAST")
            val paymentEntities = values[3] as List<FeedCustomerPaymentEntity>
            @Suppress("UNCHECKED_CAST")
            val legacyEntities = values[4] as List<AnimalFeedSaleEntity>
            val scope = values[5] as ReportTenantScope

            val scopedCusts = filterCustomersForScope(custEntities, scope)
            val allowedCustomerIds = scopedCusts.map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered
            val custMap = scopedCusts.associate { it.customerId to it.toLedgerCustomerDomain() }
            val itemsByOrder = itemEntities.groupBy { it.orderId }

            val orders = orderEntities
                .filter { isRowInDairyScope(it.dairyId, scope) }
                .map { o -> o.toDomain(itemsByOrder[o.orderId].orEmpty().map { it.toDomain() }) }
            val payments = paymentEntities
                .filter { isRowInDairyScope(it.dairyId, scope) }
                .map { it.toDomain() }
            val legacy = legacyEntities
                .filter { unfiltered || it.customerId in allowedCustomerIds }
                .map { it.toLegacyFeedDomain() }

            ReportCalculator.computeFeedCustomerLedgerReport(
                startDate = startDate,
                endDate = endDate,
                customersById = custMap,
                orders = orders,
                payments = payments,
                legacySales = legacy
            )
        }
    }

    override fun observeDairyPerformanceReport(
        startDate: String,
        endDate: String,
        dairyIdFilter: Long?
    ): Flow<DairyPerformanceReportData> {
        return combine(
            dairyProfileDao.observeAllDairyProfiles(),
            ownerDao.observeAllOwners(),
            customerDao.observeAllCustomers(),
            collectionDao.observeAllCollections(),
            reportDao.observeAllFeedOrders(),
            reportDao.observeAllLegacyFeedSales(),
            milkSaleDao.observeAllActive(),
            dairyFinanceDao.observeAllActiveIncomes(),
            dairyExpenseDao.observeAllActive(),
            observeScope(dairyIdFilter)
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val profiles = values[0] as List<DairyProfileEntity>
            @Suppress("UNCHECKED_CAST")
            val owners = values[1] as List<OwnerEntity>
            @Suppress("UNCHECKED_CAST")
            val customers = values[2] as List<CustomerEntity>
            @Suppress("UNCHECKED_CAST")
            val collections = values[3] as List<MilkCollectionEntity>
            @Suppress("UNCHECKED_CAST")
            val feedOrders = values[4] as List<FeedOrderEntity>
            @Suppress("UNCHECKED_CAST")
            val legacyFeeds = values[5] as List<AnimalFeedSaleEntity>
            @Suppress("UNCHECKED_CAST")
            val milkSales = values[6] as List<MilkSaleEntity>
            @Suppress("UNCHECKED_CAST")
            val manualIncomes = values[7] as List<DairyIncomeEntity>
            @Suppress("UNCHECKED_CAST")
            val expenses = values[8] as List<DairyExpenseEntity>
            val scope = values[9] as ReportTenantScope

            if (scope is ReportTenantScope.Denied) {
                return@combine DairyPerformanceReportData(
                    startDate = startDate,
                    endDate = endDate,
                    isCrossDairyAdmin = false,
                    totalDairies = 0,
                    totalLiters = 0.0,
                    totalIncome = ReportCalculator.ZERO,
                    totalExpenses = ReportCalculator.ZERO,
                    totalNetProfitOrLoss = ReportCalculator.ZERO,
                    rows = emptyList()
                )
            }

            val isCrossAdmin = scope is ReportTenantScope.AdminScoped || scope is ReportTenantScope.LegacyUnfiltered
            val targetProfiles = buildList {
                profiles.filter { isRowInDairyScope(it.dairyId, scope) }.forEach { add(it) }
                // Include fallback dairies if owners exist without explicit profile
                owners.forEach { owner ->
                    val hasProfile = profiles.any { it.ownerId == owner.ownerId }
                    if (!hasProfile && isRowInDairyScope(owner.ownerId, scope)) {
                        add(
                            DairyProfileEntity(
                                dairyId = owner.ownerId,
                                ownerId = owner.ownerId,
                                dairyName = owner.ownerName.ifBlank { "Dairy #${owner.ownerId}" },
                                dairyCode = owner.tenantDairyId.ifBlank { owner.ownerCode },
                                ownerName = owner.ownerName,
                                mobileNumber = owner.mobileNumber,
                                address = owner.fullAddress.orEmpty(),
                                village = owner.village,
                                taluka = owner.taluka,
                                district = owner.district,
                                state = owner.state,
                                logoPath = null,
                                createdAt = owner.createdAt,
                                updatedAt = owner.updatedAt
                            )
                        )
                    }
                }
            }.distinctBy { it.dairyId }

            val rows = targetProfiles.map { profile ->
                buildDairyPerformanceRow(
                    profile = profile,
                    owner = owners.firstOrNull { it.ownerId == profile.ownerId },
                    startDate = startDate,
                    endDate = endDate,
                    customers = customers,
                    collections = collections,
                    feedOrders = feedOrders,
                    legacyFeeds = legacyFeeds,
                    milkSales = milkSales,
                    manualIncomes = manualIncomes,
                    expenses = expenses
                )
            }.sortedByDescending { it.totalLiters }

            DairyPerformanceReportData(
                startDate = startDate,
                endDate = endDate,
                isCrossDairyAdmin = isCrossAdmin,
                totalDairies = rows.size,
                totalLiters = rows.sumOf { it.totalLiters },
                totalIncome = rows.fold(ReportCalculator.ZERO) { acc, r -> acc.add(r.totalIncome) }.setScale(2, RoundingMode.HALF_UP),
                totalExpenses = rows.fold(ReportCalculator.ZERO) { acc, r -> acc.add(r.totalExpenses) }.setScale(2, RoundingMode.HALF_UP),
                totalNetProfitOrLoss = rows.fold(ReportCalculator.ZERO) { acc, r -> acc.add(r.netProfitOrLoss) }.setScale(2, RoundingMode.HALF_UP),
                rows = rows
            )
        }
    }

    override fun observePeriodComparisonReport(
        selectedMonth: Int,
        selectedYear: Int,
        dairyIdFilter: Long?
    ): Flow<PeriodComparisonReportData> {
        val prevMonth = if (selectedMonth == 1) 12 else selectedMonth - 1
        val prevMonthYear = if (selectedMonth == 1) selectedYear - 1 else selectedYear
        val (curMStart, curMEnd) = ReportCalculator.monthDateRange(selectedMonth, selectedYear)
        val (prevMStart, prevMEnd) = ReportCalculator.monthDateRange(prevMonth, prevMonthYear)
        val (curYStart, curYEnd) = ReportCalculator.yearDateRange(selectedYear)
        val (prevYStart, prevYEnd) = ReportCalculator.yearDateRange(selectedYear - 1)

        return combine(
            customerDao.observeAllCustomers(),
            collectionDao.observeAllCollections(),
            reportDao.observeAllFeedOrders(),
            reportDao.observeAllLegacyFeedSales(),
            milkSaleDao.observeAllActive(),
            dairyFinanceDao.observeAllActiveIncomes(),
            dairyExpenseDao.observeAllActive(),
            ledgerDao.observeAllTransactions(),
            advanceDao.observeAllAdvances(),
            observeScope(dairyIdFilter)
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val custEntities = values[0] as List<CustomerEntity>
            @Suppress("UNCHECKED_CAST")
            val collEntities = values[1] as List<MilkCollectionEntity>
            @Suppress("UNCHECKED_CAST")
            val feedOrders = values[2] as List<FeedOrderEntity>
            @Suppress("UNCHECKED_CAST")
            val legacyFeeds = values[3] as List<AnimalFeedSaleEntity>
            @Suppress("UNCHECKED_CAST")
            val milkSales = values[4] as List<MilkSaleEntity>
            @Suppress("UNCHECKED_CAST")
            val manualIncomes = values[5] as List<DairyIncomeEntity>
            @Suppress("UNCHECKED_CAST")
            val expenses = values[6] as List<DairyExpenseEntity>
            @Suppress("UNCHECKED_CAST")
            val txEntities = values[7] as List<CustomerLedgerTransactionEntity>
            @Suppress("UNCHECKED_CAST")
            val advEntities = values[8] as List<CustomerAdvanceEntity>
            val scope = values[9] as ReportTenantScope

            val scopedCusts = filterCustomersForScope(custEntities, scope)
            val allowedIds = scopedCusts.map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered

            val scopedColls = collEntities.filter { unfiltered || it.customerId in allowedIds }.map { it.toLedgerCollectionDomain() }
            val scopedFeedOrders = feedOrders.filter { isRowInDairyScope(it.dairyId, scope) }
            val scopedLegacyFeeds = legacyFeeds.filter { unfiltered || it.customerId in allowedIds }
            val scopedMilkSales = milkSales.filter { isRowInDairyScope(it.dairyId, scope) }
            val scopedIncomes = manualIncomes.filter { isRowInDairyScope(it.dairyId, scope) }
            val scopedExpenses = expenses.filter { isRowInDairyScope(it.dairyId, scope) }

            fun computeMetrics(label: String, sDate: String, eDate: String): PeriodComparisonMetrics {
                val periodColl = scopedColls.filter { it.collectionDate in sDate..eDate }
                val totalL = periodColl.sumOf { it.liters }
                val cowL = periodColl.filter { it.milkType == MilkType.COW }.sumOf { it.liters }
                val bufL = periodColl.filter { it.milkType == MilkType.BUFFALO }.sumOf { it.liters }
                val avgFat = if (totalL > 0.0) periodColl.sumOf { it.fat * it.liters } / totalL else 0.0
                val avgSnf = if (totalL > 0.0) periodColl.sumOf { it.snf * it.liters } / totalL else 0.0
                val confirmedMilk = periodColl
                    .filter { it.rateStatus == RateStatus.CALCULATED && it.totalAmount != null }
                    .fold(ReportCalculator.ZERO) { acc, c -> acc.add(c.totalAmount ?: BigDecimal.ZERO) }
                    .setScale(2, RoundingMode.HALF_UP)

                val milkSaleRev = scopedMilkSales.filter { it.saleDate in sDate..eDate }
                    .fold(ReportCalculator.ZERO) { acc, m -> acc.add(DairyFinanceValidation.parseScale2(m.totalAmount)) }
                val feedOrderRev = scopedFeedOrders.filter {
                    it.status == FeedOrderStatus.COMPLETED.name && it.saleDate in sDate..eDate
                }.fold(ReportCalculator.ZERO) { acc, f -> acc.add(DairyFinanceValidation.parseScale2(f.totalAmount)) }
                val legacyFeedRev = scopedLegacyFeeds.filter { it.saleDate in sDate..eDate }
                    .fold(ReportCalculator.ZERO) { acc, l -> acc.add(DairyFinanceValidation.parseScale2(l.totalAmount)) }
                val manualIncRev = scopedIncomes.filter {
                    it.transactionStatus == FinanceTransactionStatus.POSTED.name && it.incomeDate in sDate..eDate
                }.fold(ReportCalculator.ZERO) { acc, inc -> acc.add(DairyFinanceValidation.parseScale2(inc.amount)) }

                val totalInc = milkSaleRev.add(feedOrderRev).add(legacyFeedRev).add(manualIncRev).setScale(2, RoundingMode.HALF_UP)
                val totalExp = scopedExpenses.filter { it.expenseDate in sDate..eDate }
                    .fold(ReportCalculator.ZERO) { acc, e -> acc.add(DairyFinanceValidation.parseScale2(e.amount)) }
                    .setScale(2, RoundingMode.HALF_UP)
                val netPl = totalInc.subtract(totalExp).setScale(2, RoundingMode.HALF_UP)

                return PeriodComparisonMetrics(
                    periodLabel = label,
                    startDate = sDate,
                    endDate = eDate,
                    totalLiters = totalL,
                    cowLiters = cowL,
                    buffaloLiters = bufL,
                    avgFat = avgFat,
                    avgSnf = avgSnf,
                    confirmedMilkAmount = confirmedMilk,
                    totalIncome = totalInc,
                    totalExpenses = totalExp,
                    netProfitOrLoss = netPl
                )
            }

            val curMonthMetrics = computeMetrics(String.format(Locale.US, "%02d/%04d", selectedMonth, selectedYear), curMStart, curMEnd)
            val prevMonthMetrics = computeMetrics(String.format(Locale.US, "%02d/%04d", prevMonth, prevMonthYear), prevMStart, prevMEnd)
            val curYearMetrics = computeMetrics(selectedYear.toString(), curYStart, curYEnd)
            val prevYearMetrics = computeMetrics((selectedYear - 1).toString(), prevYStart, prevYEnd)

            val yearColls = scopedColls.filter { it.collectionDate in curYStart..curYEnd }
            val yearTxs = txEntities.filter { (unfiltered || it.customerId in allowedIds) && it.transactionDate in curYStart..curYEnd }.map { it.toDomain() }
            val yearAdvs = advEntities.filter { (unfiltered || it.customerId in allowedIds) && it.advanceDate in curYStart..curYEnd }.map { it.toDomain() }
            val yearly = ReportCalculator.computeYearlyReport(
                year = selectedYear,
                collectionsInYear = yearColls,
                transactionsInYear = yearTxs,
                advancesInYear = yearAdvs,
                allCustomers = scopedCusts.map { it.toLedgerCustomerDomain() },
                allTransactions = txEntities.filter { unfiltered || it.customerId in allowedIds }.map { it.toDomain() },
                allAdvances = advEntities.filter { unfiltered || it.customerId in allowedIds }.map { it.toDomain() },
                allCollections = scopedColls
            )

            PeriodComparisonReportData(
                currentMonth = curMonthMetrics,
                previousMonth = prevMonthMetrics,
                currentYear = curYearMetrics,
                previousYear = prevYearMetrics,
                momLitersDeltaPct = ReportCalculator.percentDelta(curMonthMetrics.totalLiters, prevMonthMetrics.totalLiters),
                momIncomeDeltaPct = ReportCalculator.percentDelta(curMonthMetrics.totalIncome, prevMonthMetrics.totalIncome),
                momProfitDeltaPct = ReportCalculator.percentDelta(curMonthMetrics.netProfitOrLoss, prevMonthMetrics.netProfitOrLoss),
                yoyLitersDeltaPct = ReportCalculator.percentDelta(curYearMetrics.totalLiters, prevYearMetrics.totalLiters),
                yoyIncomeDeltaPct = ReportCalculator.percentDelta(curYearMetrics.totalIncome, prevYearMetrics.totalIncome),
                yoyProfitDeltaPct = ReportCalculator.percentDelta(curYearMetrics.netProfitOrLoss, prevYearMetrics.netProfitOrLoss),
                monthlyComparisons = yearly.monthWiseComparisons
            )
        }
    }

    override fun observeAnalyticsDashboard(filter: ReportDateFilterState): Flow<AnalyticsDashboardData> {
        return combine(
            dairyProfileDao.observeAllDairyProfiles(),
            ownerDao.observeAllOwners(),
            customerDao.observeAllCustomers(),
            collectionDao.observeAllCollections(),
            ledgerDao.observeAllTransactions(),
            advanceDao.observeAllAdvances(),
            reportDao.observeAllFeedProducts(),
            reportDao.observeAllFeedOrders(),
            reportDao.observeAllLegacyFeedSales(),
            milkSaleDao.observeAllActive(),
            dairyFinanceDao.observeAllActiveIncomes(),
            dairyExpenseDao.observeAllActive(),
            observeScope(filter.selectedDairyId)
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val profiles = values[0] as List<DairyProfileEntity>
            @Suppress("UNCHECKED_CAST")
            val owners = values[1] as List<OwnerEntity>
            @Suppress("UNCHECKED_CAST")
            val custEntities = values[2] as List<CustomerEntity>
            @Suppress("UNCHECKED_CAST")
            val collEntities = values[3] as List<MilkCollectionEntity>
            @Suppress("UNCHECKED_CAST")
            val txEntities = values[4] as List<CustomerLedgerTransactionEntity>
            @Suppress("UNCHECKED_CAST")
            val advEntities = values[5] as List<CustomerAdvanceEntity>
            @Suppress("UNCHECKED_CAST")
            val feedProdEntities = values[6] as List<FeedProductEntity>
            @Suppress("UNCHECKED_CAST")
            val feedOrderEntities = values[7] as List<FeedOrderEntity>
            @Suppress("UNCHECKED_CAST")
            val legacyFeedEntities = values[8] as List<AnimalFeedSaleEntity>
            @Suppress("UNCHECKED_CAST")
            val milkSales = values[9] as List<MilkSaleEntity>
            @Suppress("UNCHECKED_CAST")
            val manualIncomes = values[10] as List<DairyIncomeEntity>
            @Suppress("UNCHECKED_CAST")
            val expenses = values[11] as List<DairyExpenseEntity>
            val scope = values[12] as ReportTenantScope

            if (scope is ReportTenantScope.Denied) {
                return@combine AnalyticsDashboardData(
                    startDate = filter.startDate,
                    endDate = filter.endDate,
                    isAdminScope = false,
                    isAuthorized = false,
                    availableDairies = emptyList(),
                    dailyTrend = emptyList(),
                    cowLiters = 0.0,
                    buffaloLiters = 0.0,
                    morningLiters = 0.0,
                    eveningLiters = 0.0,
                    totalLiters = 0.0,
                    avgFat = 0.0,
                    avgSnf = 0.0,
                    fatRangeLabel = "0.00 - 0.00",
                    snfRangeLabel = "0.00 - 0.00",
                    totalMilkPayableOutstanding = ReportCalculator.ZERO,
                    totalAdvanceOutstanding = ReportCalculator.ZERO,
                    feedSalesInRange = ReportCalculator.ZERO,
                    feedOutstandingTotal = ReportCalculator.ZERO,
                    lowStockFeedCount = 0,
                    recognizedIncome = ReportCalculator.ZERO,
                    totalExpenses = ReportCalculator.ZERO,
                    salaryExpenses = ReportCalculator.ZERO,
                    netProfitOrLoss = ReportCalculator.ZERO,
                    momLitersDeltaPct = 0.0,
                    momIncomeDeltaPct = 0.0,
                    yoyLitersDeltaPct = 0.0,
                    dairyPerformanceRows = emptyList(),
                    topCustomersByLiters = emptyList()
                )
            }

            val isAdminScope = scope is ReportTenantScope.AdminScoped || scope is ReportTenantScope.LegacyUnfiltered
            val availableDairies = profiles.map { p ->
                DairyOption(dairyId = p.dairyId, dairyCode = p.dairyCode ?: "DRY-${p.dairyId}", dairyName = p.dairyName)
            }

            val scopedCusts = filterCustomersForScope(custEntities, scope)
            val allowedIds = scopedCusts.map { it.customerId }.toSet()
            val unfiltered = scope is ReportTenantScope.LegacyUnfiltered
            val custMap = scopedCusts.associate { it.customerId to it.toLedgerCustomerDomain() }

            val allScopedColls = collEntities
                .filter { unfiltered || it.customerId in allowedIds }
                .map { it.toLedgerCollectionDomain() }

            val rangeFilteredColls = allScopedColls.filter { c ->
                c.collectionDate in filter.startDate..filter.endDate &&
                    (filter.milkTypeFilter == null || c.milkType == filter.milkTypeFilter) &&
                    (filter.sessionFilter == null || c.session == filter.sessionFilter)
            }

            val fatSnf = ReportCalculator.computeFatSnfAnalysis(
                startDate = filter.startDate,
                endDate = filter.endDate,
                collectionsInRange = rangeFilteredColls,
                customersById = custMap
            )

            val outstandingData = ReportCalculator.computeOutstandingReport(
                allCustomers = scopedCusts.map { it.toLedgerCustomerDomain() },
                allTransactions = txEntities.filter { unfiltered || it.customerId in allowedIds }.map { it.toDomain() },
                allAdvances = advEntities.filter { unfiltered || it.customerId in allowedIds }.map {
                    val c = custMap[it.customerId]
                    it.toDomain(c?.customerName ?: "", c?.customerCode ?: "")
                },
                allCollections = allScopedColls
            )

            val scopedProducts = feedProdEntities.filter { isRowInDairyScope(it.dairyId, scope) }.map { it.toDomain() }
            val scopedFeedOrders = feedOrderEntities.filter { isRowInDairyScope(it.dairyId, scope) }
            val scopedLegacyFeeds = legacyFeedEntities.filter { unfiltered || it.customerId in allowedIds }
            val scopedMilkSales = milkSales.filter { isRowInDairyScope(it.dairyId, scope) }
            val scopedIncomes = manualIncomes.filter { isRowInDairyScope(it.dairyId, scope) }
            val scopedExpenses = expenses.filter { isRowInDairyScope(it.dairyId, scope) }

            val feedSalesInRange = scopedFeedOrders
                .filter { it.status == FeedOrderStatus.COMPLETED.name && it.saleDate in filter.startDate..filter.endDate }
                .fold(ReportCalculator.ZERO) { acc, o -> acc.add(DairyFinanceValidation.parseScale2(o.totalAmount)) }
                .add(
                    scopedLegacyFeeds
                        .filter { it.saleDate in filter.startDate..filter.endDate }
                        .fold(ReportCalculator.ZERO) { acc, l -> acc.add(DairyFinanceValidation.parseScale2(l.totalAmount)) }
                )
                .setScale(2, RoundingMode.HALF_UP)

            val feedOutstandingTotal = scopedFeedOrders
                .filter { it.status == FeedOrderStatus.COMPLETED.name }
                .fold(ReportCalculator.ZERO) { acc, o -> acc.add(DairyFinanceValidation.parseScale2(o.pendingDueAmount)) }
                .setScale(2, RoundingMode.HALF_UP)

            val milkSalesInRange = scopedMilkSales
                .filter { it.saleDate in filter.startDate..filter.endDate }
                .fold(ReportCalculator.ZERO) { acc, m -> acc.add(DairyFinanceValidation.parseScale2(m.totalAmount)) }

            val manualIncomeInRange = scopedIncomes
                .filter { it.transactionStatus == FinanceTransactionStatus.POSTED.name && it.incomeDate in filter.startDate..filter.endDate }
                .fold(ReportCalculator.ZERO) { acc, i -> acc.add(DairyFinanceValidation.parseScale2(i.amount)) }

            val recognizedIncome = milkSalesInRange.add(feedSalesInRange).add(manualIncomeInRange).setScale(2, RoundingMode.HALF_UP)

            val rangeExpensesList = scopedExpenses.filter { it.expenseDate in filter.startDate..filter.endDate }
            val totalExpenses = rangeExpensesList
                .fold(ReportCalculator.ZERO) { acc, e -> acc.add(DairyFinanceValidation.parseScale2(e.amount)) }
                .setScale(2, RoundingMode.HALF_UP)
            val salaryExpenses = rangeExpensesList
                .filter { ExpenseCategory.fromCode(it.category) == ExpenseCategory.SALARY }
                .fold(ReportCalculator.ZERO) { acc, e -> acc.add(DairyFinanceValidation.parseScale2(e.amount)) }
                .setScale(2, RoundingMode.HALF_UP)
            val netPl = recognizedIncome.subtract(totalExpenses).setScale(2, RoundingMode.HALF_UP)

            // MoM / YoY comparison deltas anchored at selectedMonth / selectedYear
            val prevM = if (filter.selectedMonth == 1) 12 else filter.selectedMonth - 1
            val prevMYear = if (filter.selectedMonth == 1) filter.selectedYear - 1 else filter.selectedYear
            val (curMS, curME) = ReportCalculator.monthDateRange(filter.selectedMonth, filter.selectedYear)
            val (prevMS, prevME) = ReportCalculator.monthDateRange(prevM, prevMYear)
            val (curYS, curYE) = ReportCalculator.yearDateRange(filter.selectedYear)
            val (prevYS, prevYE) = ReportCalculator.yearDateRange(filter.selectedYear - 1)

            fun litersIn(s: String, e: String) = allScopedColls.filter { it.collectionDate in s..e }.sumOf { it.liters }
            fun incomeIn(s: String, e: String): BigDecimal {
                val ms = scopedMilkSales.filter { it.saleDate in s..e }.fold(ReportCalculator.ZERO) { a, m -> a.add(DairyFinanceValidation.parseScale2(m.totalAmount)) }
                val fs = scopedFeedOrders.filter { it.status == FeedOrderStatus.COMPLETED.name && it.saleDate in s..e }.fold(ReportCalculator.ZERO) { a, o -> a.add(DairyFinanceValidation.parseScale2(o.totalAmount)) }
                val ls = scopedLegacyFeeds.filter { it.saleDate in s..e }.fold(ReportCalculator.ZERO) { a, l -> a.add(DairyFinanceValidation.parseScale2(l.totalAmount)) }
                val mi = scopedIncomes.filter { it.transactionStatus == FinanceTransactionStatus.POSTED.name && it.incomeDate in s..e }.fold(ReportCalculator.ZERO) { a, i -> a.add(DairyFinanceValidation.parseScale2(i.amount)) }
                return ms.add(fs).add(ls).add(mi).setScale(2, RoundingMode.HALF_UP)
            }

            val targetProfiles = profiles.filter { isRowInDairyScope(it.dairyId, scope) }
            val dairyRows = targetProfiles.map { profile ->
                buildDairyPerformanceRow(
                    profile = profile,
                    owner = owners.firstOrNull { it.ownerId == profile.ownerId },
                    startDate = filter.startDate,
                    endDate = filter.endDate,
                    customers = custEntities,
                    collections = collEntities,
                    feedOrders = feedOrderEntities,
                    legacyFeeds = legacyFeedEntities,
                    milkSales = milkSales,
                    manualIncomes = manualIncomes,
                    expenses = expenses
                )
            }.sortedByDescending { it.totalLiters }

            AnalyticsDashboardData(
                startDate = filter.startDate,
                endDate = filter.endDate,
                isAdminScope = isAdminScope,
                isAuthorized = true,
                availableDairies = if (isAdminScope) availableDairies else emptyList(),
                dailyTrend = fatSnf.dailyTrend,
                cowLiters = rangeFilteredColls.filter { it.milkType == MilkType.COW }.sumOf { it.liters },
                buffaloLiters = rangeFilteredColls.filter { it.milkType == MilkType.BUFFALO }.sumOf { it.liters },
                morningLiters = rangeFilteredColls.filter { it.session == CollectionSession.MORNING }.sumOf { it.liters },
                eveningLiters = rangeFilteredColls.filter { it.session == CollectionSession.EVENING }.sumOf { it.liters },
                totalLiters = fatSnf.totalLiters,
                avgFat = fatSnf.overallAvgFat,
                avgSnf = fatSnf.overallAvgSnf,
                fatRangeLabel = String.format(Locale.US, "%.2f - %.2f", fatSnf.minFat, fatSnf.maxFat),
                snfRangeLabel = String.format(Locale.US, "%.2f - %.2f", fatSnf.minSnf, fatSnf.maxSnf),
                totalMilkPayableOutstanding = outstandingData.totalRemainingMilkPayable,
                totalAdvanceOutstanding = outstandingData.totalRemainingAdvanceBalance,
                feedSalesInRange = feedSalesInRange,
                feedOutstandingTotal = feedOutstandingTotal,
                lowStockFeedCount = scopedProducts.count { it.isLowStock },
                recognizedIncome = recognizedIncome,
                totalExpenses = totalExpenses,
                salaryExpenses = salaryExpenses,
                netProfitOrLoss = netPl,
                momLitersDeltaPct = ReportCalculator.percentDelta(litersIn(curMS, curME), litersIn(prevMS, prevME)),
                momIncomeDeltaPct = ReportCalculator.percentDelta(incomeIn(curMS, curME), incomeIn(prevMS, prevME)),
                yoyLitersDeltaPct = ReportCalculator.percentDelta(litersIn(curYS, curYE), litersIn(prevYS, prevYE)),
                dairyPerformanceRows = dairyRows,
                topCustomersByLiters = fatSnf.customerRows.take(5)
            )
        }
    }

    private fun buildDairyPerformanceRow(
        profile: DairyProfileEntity,
        owner: OwnerEntity?,
        startDate: String,
        endDate: String,
        customers: List<CustomerEntity>,
        collections: List<MilkCollectionEntity>,
        feedOrders: List<FeedOrderEntity>,
        legacyFeeds: List<AnimalFeedSaleEntity>,
        milkSales: List<MilkSaleEntity>,
        manualIncomes: List<DairyIncomeEntity>,
        expenses: List<DairyExpenseEntity>
    ): DairyPerformanceRow {
        val dairyCusts = customers.filter { it.dairyId == profile.dairyId }
        val custIds = dairyCusts.map { it.customerId }.toSet()
        val periodColl = collections.filter {
            !it.isDeleted && !it.isReversed &&
                it.customerId in custIds &&
                it.collectionDate in startDate..endDate
        }.map { it.toLedgerCollectionDomain() }

        val totalL = periodColl.sumOf { it.liters }
        val cowL = periodColl.filter { it.milkType == MilkType.COW }.sumOf { it.liters }
        val bufL = periodColl.filter { it.milkType == MilkType.BUFFALO }.sumOf { it.liters }
        val avgFat = if (totalL > 0.0) periodColl.sumOf { it.fat * it.liters } / totalL else 0.0
        val avgSnf = if (totalL > 0.0) periodColl.sumOf { it.snf * it.liters } / totalL else 0.0
        val confirmedMilk = periodColl
            .filter { it.rateStatus == RateStatus.CALCULATED && it.totalAmount != null }
            .fold(ReportCalculator.ZERO) { acc, c -> acc.add(c.totalAmount ?: BigDecimal.ZERO) }
            .setScale(2, RoundingMode.HALF_UP)

        val feedSales = feedOrders.filter {
            it.dairyId == profile.dairyId && !it.isDeleted && it.status == FeedOrderStatus.COMPLETED.name && it.saleDate in startDate..endDate
        }.fold(ReportCalculator.ZERO) { acc, o -> acc.add(DairyFinanceValidation.parseScale2(o.totalAmount)) }
            .add(
                legacyFeeds.filter { it.isDeleted == 0 && it.customerId in custIds && it.saleDate in startDate..endDate }
                    .fold(ReportCalculator.ZERO) { acc, l -> acc.add(DairyFinanceValidation.parseScale2(l.totalAmount)) }
            ).setScale(2, RoundingMode.HALF_UP)

        val milkSalesRev = milkSales.filter {
            it.dairyId == profile.dairyId && it.isDeleted == 0 && it.saleDate in startDate..endDate
        }.fold(ReportCalculator.ZERO) { acc, m -> acc.add(DairyFinanceValidation.parseScale2(m.totalAmount)) }

        val manualRev = manualIncomes.filter {
            it.dairyId == profile.dairyId && it.isDeleted == 0 && it.transactionStatus == FinanceTransactionStatus.POSTED.name && it.incomeDate in startDate..endDate
        }.fold(ReportCalculator.ZERO) { acc, i -> acc.add(DairyFinanceValidation.parseScale2(i.amount)) }

        val totalInc = milkSalesRev.add(feedSales).add(manualRev).setScale(2, RoundingMode.HALF_UP)
        val totalExp = expenses.filter {
            it.dairyId == profile.dairyId && it.isDeleted == 0 && it.expenseDate in startDate..endDate
        }.fold(ReportCalculator.ZERO) { acc, e -> acc.add(DairyFinanceValidation.parseScale2(e.amount)) }
            .setScale(2, RoundingMode.HALF_UP)

        return DairyPerformanceRow(
            dairyId = profile.dairyId,
            ownerId = profile.ownerId,
            dairyCode = profile.dairyCode ?: "DRY-${profile.dairyId}",
            dairyName = profile.dairyName,
            ownerName = owner?.ownerName ?: profile.ownerName,
            customerCount = dairyCusts.count { !it.isDeleted },
            totalLiters = totalL,
            cowLiters = cowL,
            buffaloLiters = bufL,
            avgFat = avgFat,
            avgSnf = avgSnf,
            confirmedMilkAmount = confirmedMilk,
            feedSalesAmount = feedSales,
            totalIncome = totalInc,
            totalExpenses = totalExp,
            netProfitOrLoss = totalInc.subtract(totalExp).setScale(2, RoundingMode.HALF_UP)
        )
    }

    override suspend fun logReportAction(
        category: ReportCategory,
        action: String,
        dateRangeSummary: String,
        customerId: Long?,
        fileName: String?,
        details: String?
    ) {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val session = sessionPreferences?.getSessionState()
            val actor = when {
                session?.role == SessionRole.ADMIN -> "Global Admin"
                session?.ownerId != null -> ownerDao.getOwnerById(session.ownerId)?.ownerName ?: "Dairy Owner"
                else -> ownerDao.getOwner()?.ownerName ?: "Dairy Owner"
            }
            reportAuditDao.insert(
                ReportAuditEntity(
                    reportType = category.name,
                    action = action,
                    actorName = actor,
                    dateRangeSummary = dateRangeSummary,
                    customerId = customerId,
                    fileName = fileName,
                    details = details,
                    createdAt = now
                )
            )
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = action,
                    description = "${category.name}: $dateRangeSummary ${fileName ?: ""}".trim(),
                    createdAt = now,
                    customerId = customerId
                )
            )
        }
    }

    override suspend fun generateDailyReportPdf(
        startDate: String,
        endDate: String,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeDailyReport(startDate, endDate).first()
        val dairy = getActiveDairyProfileForHeader()
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "DailyReport", "${startDate}_to_${endDate}")
        val (ok, pages) = pdfGenerator.generateDailyReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.DAILY, "$startDate to $endDate", pages, now)
    }

    override suspend fun generateMonthlyReportPdf(
        month: Int,
        year: Int,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeMonthlyReport(month, year).first()
        val dairy = getActiveDairyProfileForHeader()
        val now = System.currentTimeMillis()
        val token = String.format(Locale.US, "%04d_%02d", year, month)
        val file = ReportPdfGenerator.buildReportFile(appContext, "MonthlyReport", token)
        val (ok, pages) = pdfGenerator.generateMonthlyReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.MONTHLY, String.format(Locale.US, "%02d/%04d", month, year), pages, now)
    }

    override suspend fun generateYearlyReportPdf(
        year: Int,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeYearlyReport(year).first()
        val dairy = getActiveDairyProfileForHeader()
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "YearlyReport", year.toString())
        val (ok, pages) = pdfGenerator.generateYearlyReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.YEARLY, year.toString(), pages, now)
    }

    override suspend fun generateCustomerReportPdf(
        customerId: Long,
        startDate: String,
        endDate: String,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeCustomerWiseReport(customerId, startDate, endDate).first()
            ?: return@withContext ReportPdfResult.Failure("Customer not found")
        val dairy = getActiveDairyProfileForHeader()
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(
            appContext,
            "CustomerReport",
            "${data.customer.customerCode}_${startDate}_to_${endDate}"
        )
        val (ok, pages) = pdfGenerator.generateCustomerReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.CUSTOMER_WISE, "$startDate to $endDate", pages, now, customerId)
    }

    override suspend fun generateMilkTypeReportPdf(
        milkType: MilkType,
        startDate: String,
        endDate: String,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeMilkTypeReport(milkType, startDate, endDate).first()
        val dairy = getActiveDairyProfileForHeader()
        val now = System.currentTimeMillis()
        val prefix = if (milkType == MilkType.COW) "CowMilkReport" else "BuffaloMilkReport"
        val category = if (milkType == MilkType.COW) ReportCategory.COW_MILK else ReportCategory.BUFFALO_MILK
        val file = ReportPdfGenerator.buildReportFile(appContext, prefix, "${startDate}_to_${endDate}")
        val (ok, pages) = pdfGenerator.generateMilkTypeReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, category, "$startDate to $endDate", pages, now)
    }

    override suspend fun generateSessionReportPdf(
        session: CollectionSession,
        startDate: String,
        endDate: String,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeSessionReport(session, startDate, endDate).first()
        val dairy = getActiveDairyProfileForHeader()
        val now = System.currentTimeMillis()
        val prefix = if (session == CollectionSession.MORNING) "MorningReport" else "EveningReport"
        val category = if (session == CollectionSession.MORNING) ReportCategory.MORNING_COLLECTION else ReportCategory.EVENING_COLLECTION
        val file = ReportPdfGenerator.buildReportFile(appContext, prefix, "${startDate}_to_${endDate}")
        val (ok, pages) = pdfGenerator.generateSessionReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, category, "$startDate to $endDate", pages, now)
    }

    override suspend fun generatePaymentReportPdf(
        startDate: String,
        endDate: String,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observePaymentReport(startDate, endDate).first()
        val dairy = getActiveDairyProfileForHeader()
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "PaymentReport", "${startDate}_to_${endDate}")
        val (ok, pages) = pdfGenerator.generatePaymentReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.PAYMENT, "$startDate to $endDate", pages, now)
    }

    override suspend fun generateAdvanceReportPdf(
        startDate: String,
        endDate: String,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeAdvanceReport(startDate, endDate).first()
        val dairy = getActiveDairyProfileForHeader()
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "AdvanceReport", "${startDate}_to_${endDate}")
        val (ok, pages) = pdfGenerator.generateAdvanceReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.ADVANCE, "$startDate to $endDate", pages, now)
    }

    override suspend fun generateOutstandingReportPdf(
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeOutstandingReport().first()
        val dairy = getActiveDairyProfileForHeader()
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "OutstandingReport", "Current")
        val (ok, pages) = pdfGenerator.generateOutstandingReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.OUTSTANDING, "Cumulative", pages, now)
    }

    override suspend fun generateFinancialSummaryPdf(
        startDate: String,
        endDate: String,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeFinancialSummary(startDate, endDate).first()
        val dairy = getActiveDairyProfileForHeader()
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "FinancialSummary", "${startDate}_to_${endDate}")
        val (ok, pages) = pdfGenerator.generateFinancialSummaryPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.FINANCIAL_SUMMARY, "$startDate to $endDate", pages, now)
    }

    override suspend fun generateFatSnfPdf(
        filter: ReportDateFilterState,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeFatSnfAnalysisReport(
            startDate = filter.startDate,
            endDate = filter.endDate,
            milkTypeFilter = filter.milkTypeFilter,
            sessionFilter = filter.sessionFilter,
            dairyIdFilter = filter.selectedDairyId
        ).first()
        val dairy = getActiveDairyProfileForHeader(filter.selectedDairyId)
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "FatSnfAnalysis", "${filter.startDate}_to_${filter.endDate}")
        val (ok, pages) = pdfGenerator.generateFatSnfReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.FAT_SNF_ANALYSIS, "${filter.startDate} to ${filter.endDate}", pages, now)
    }

    override suspend fun generateFeedSalesStockPdf(
        filter: ReportDateFilterState,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeFeedSalesStockReport(filter.startDate, filter.endDate, filter.selectedDairyId).first()
        val dairy = getActiveDairyProfileForHeader(filter.selectedDairyId)
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "FeedSalesStock", "${filter.startDate}_to_${filter.endDate}")
        val (ok, pages) = pdfGenerator.generateFeedSalesStockReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.ANIMAL_FEED_SALES_STOCK, "${filter.startDate} to ${filter.endDate}", pages, now)
    }

    override suspend fun generateFeedCustomerLedgerPdf(
        filter: ReportDateFilterState,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeFeedCustomerLedgerReport(filter.startDate, filter.endDate, filter.selectedDairyId).first()
        val dairy = getActiveDairyProfileForHeader(filter.selectedDairyId)
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "FeedCustomerLedger", "${filter.startDate}_to_${filter.endDate}")
        val (ok, pages) = pdfGenerator.generateFeedCustomerLedgerReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER, "${filter.startDate} to ${filter.endDate}", pages, now)
    }

    override suspend fun generateDairyPerformancePdf(
        filter: ReportDateFilterState,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeDairyPerformanceReport(filter.startDate, filter.endDate, filter.selectedDairyId).first()
        val dairy = getActiveDairyProfileForHeader(filter.selectedDairyId)
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "DairyPerformance", "${filter.startDate}_to_${filter.endDate}")
        val (ok, pages) = pdfGenerator.generateDairyPerformanceReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.DAIRY_PERFORMANCE, "${filter.startDate} to ${filter.endDate}", pages, now)
    }

    override suspend fun generatePeriodComparisonPdf(
        filter: ReportDateFilterState,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observePeriodComparisonReport(filter.selectedMonth, filter.selectedYear, filter.selectedDairyId).first()
        val dairy = getActiveDairyProfileForHeader(filter.selectedDairyId)
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "PeriodComparison", "${filter.selectedYear}_${filter.selectedMonth}")
        val (ok, pages) = pdfGenerator.generatePeriodComparisonReportPdf(file, dairy, data, language, now)
        val label = "${data.currentMonth.periodLabel} vs ${data.previousMonth.periodLabel}"
        finishPdfResult(ok, file, ReportCategory.MONTHLY_YEARLY_COMPARISON, label, pages, now)
    }

    override suspend fun generateCategoryReportPdf(
        category: ReportCategory,
        filter: ReportDateFilterState,
        dailyStart: String,
        dailyEnd: String,
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        when (category) {
            ReportCategory.DAILY -> generateDailyReportPdf(dailyStart, dailyEnd, language)
            ReportCategory.MONTHLY -> generateMonthlyReportPdf(filter.selectedMonth, filter.selectedYear, language)
            ReportCategory.YEARLY -> generateYearlyReportPdf(filter.selectedYear, language)
            ReportCategory.CUSTOMER_WISE -> {
                val cId = filter.selectedCustomerId ?: return@withContext ReportPdfResult.Failure("No customer selected")
                generateCustomerReportPdf(cId, filter.startDate, filter.endDate, language)
            }
            ReportCategory.COW_MILK -> generateMilkTypeReportPdf(MilkType.COW, filter.startDate, filter.endDate, language)
            ReportCategory.BUFFALO_MILK -> generateMilkTypeReportPdf(MilkType.BUFFALO, filter.startDate, filter.endDate, language)
            ReportCategory.MORNING_COLLECTION -> generateSessionReportPdf(CollectionSession.MORNING, filter.startDate, filter.endDate, language)
            ReportCategory.EVENING_COLLECTION -> generateSessionReportPdf(CollectionSession.EVENING, filter.startDate, filter.endDate, language)
            ReportCategory.PAYMENT -> generatePaymentReportPdf(filter.startDate, filter.endDate, language)
            ReportCategory.ADVANCE -> generateAdvanceReportPdf(filter.startDate, filter.endDate, language)
            ReportCategory.OUTSTANDING -> generateOutstandingReportPdf(language)
            ReportCategory.FINANCIAL_SUMMARY -> generateFinancialSummaryPdf(filter.startDate, filter.endDate, language)
            ReportCategory.FAT_SNF_ANALYSIS -> generateFatSnfPdf(filter, language)
            ReportCategory.ANIMAL_FEED_SALES_STOCK -> generateFeedSalesStockPdf(filter, language)
            ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER -> generateFeedCustomerLedgerPdf(filter, language)
            ReportCategory.DAIRY_PERFORMANCE -> generateDairyPerformancePdf(filter, language)
            ReportCategory.MONTHLY_YEARLY_COMPARISON -> generatePeriodComparisonPdf(filter, language)
            ReportCategory.DAIRY_EXPENSES -> generateFinanceBridgePdf(category, FinanceReportType.CUSTOM_DATE_RANGE_REPORT, filter, language)
            ReportCategory.DAIRY_INCOME -> generateFinanceBridgePdf(category, FinanceReportType.INCOME_REPORT, filter, language)
            ReportCategory.PROFIT_LOSS -> generateFinanceBridgePdf(category, FinanceReportType.PROFIT_LOSS_REPORT, filter, language)
        }
    }

    private suspend fun generateFinanceBridgePdf(
        category: ReportCategory,
        financeType: FinanceReportType,
        filter: ReportDateFilterState,
        language: AppLanguage
    ): ReportPdfResult {
        val repo = dairyFinanceRepository
            ?: return ReportPdfResult.Failure("Finance module unavailable")
        val financeFilter = FinanceReportFilter(
            reportType = financeType,
            startDate = filter.startDate,
            endDate = filter.endDate,
            dairyIdFilter = filter.selectedDairyId
        )
        return when (val res = repo.generateFinanceReport(financeFilter, language == AppLanguage.MARATHI)) {
            is FinanceResult.Failure -> ReportPdfResult.Failure(res.detail ?: res.error.name)
            is FinanceResult.Success -> {
                val now = System.currentTimeMillis()
                val file = ReportPdfGenerator.buildReportFile(appContext, category.name, "${filter.startDate}_to_${filter.endDate}")
                val dairy = getActiveDairyProfileForHeader(filter.selectedDairyId)
                val ok = financePdfGenerator.generateFinanceReportPdf(file, res.data, dairy, language == AppLanguage.MARATHI)
                finishPdfResult(ok, file, category, "${filter.startDate} to ${filter.endDate}", 1, now)
            }
        }
    }

    override suspend fun generateCsvReport(
        category: ReportCategory,
        filter: ReportDateFilterState,
        dailyStart: String,
        dailyEnd: String,
        language: AppLanguage
    ): ReportCsvResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val token = "${filter.startDate}_to_${filter.endDate}"
        val file = when (category) {
            ReportCategory.DAILY -> ReportCsvGenerator.buildCsvFile(appContext, "DailyReport", "${dailyStart}_to_${dailyEnd}").also { f ->
                val data = observeDailyReport(dailyStart, dailyEnd).first()
                if (!ReportCsvGenerator.exportDailyReportCsv(f, data, language)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.MONTHLY -> ReportCsvGenerator.buildCsvFile(appContext, "MonthlyReport", "${filter.selectedYear}_${filter.selectedMonth}").also { f ->
                val data = observeMonthlyReport(filter.selectedMonth, filter.selectedYear).first()
                if (!ReportCsvGenerator.exportMonthlyReportCsv(f, data, language)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.YEARLY -> ReportCsvGenerator.buildCsvFile(appContext, "YearlyReport", filter.selectedYear.toString()).also { f ->
                val data = observeYearlyReport(filter.selectedYear).first()
                if (!ReportCsvGenerator.exportYearlyReportCsv(f, data, language)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.CUSTOMER_WISE -> {
                val cId = filter.selectedCustomerId ?: return@withContext ReportCsvResult.Failure("No customer selected")
                val data = observeCustomerWiseReport(cId, filter.startDate, filter.endDate).first()
                    ?: return@withContext ReportCsvResult.Failure("Customer not found")
                ReportCsvGenerator.buildCsvFile(appContext, "Customer_${data.customer.customerCode}", token).also { f ->
                    if (!ReportCsvGenerator.exportCustomerReportCsv(f, data, language)) return@withContext ReportCsvResult.Failure("CSV generation failed")
                }
            }
            ReportCategory.COW_MILK -> ReportCsvGenerator.buildCsvFile(appContext, "CowMilkReport", token).also { f ->
                val data = observeMilkTypeReport(MilkType.COW, filter.startDate, filter.endDate).first()
                if (!ReportCsvGenerator.exportMilkTypeReportCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.BUFFALO_MILK -> ReportCsvGenerator.buildCsvFile(appContext, "BuffaloMilkReport", token).also { f ->
                val data = observeMilkTypeReport(MilkType.BUFFALO, filter.startDate, filter.endDate).first()
                if (!ReportCsvGenerator.exportMilkTypeReportCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.MORNING_COLLECTION -> ReportCsvGenerator.buildCsvFile(appContext, "MorningReport", token).also { f ->
                val data = observeSessionReport(CollectionSession.MORNING, filter.startDate, filter.endDate).first()
                if (!ReportCsvGenerator.exportSessionReportCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.EVENING_COLLECTION -> ReportCsvGenerator.buildCsvFile(appContext, "EveningReport", token).also { f ->
                val data = observeSessionReport(CollectionSession.EVENING, filter.startDate, filter.endDate).first()
                if (!ReportCsvGenerator.exportSessionReportCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.PAYMENT -> ReportCsvGenerator.buildCsvFile(appContext, "PaymentReport", token).also { f ->
                val data = observePaymentReport(filter.startDate, filter.endDate).first()
                if (!ReportCsvGenerator.exportPaymentReportCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.ADVANCE -> ReportCsvGenerator.buildCsvFile(appContext, "AdvanceReport", token).also { f ->
                val data = observeAdvanceReport(filter.startDate, filter.endDate).first()
                if (!ReportCsvGenerator.exportAdvanceReportCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.OUTSTANDING -> ReportCsvGenerator.buildCsvFile(appContext, "OutstandingReport", "Current").also { f ->
                val data = observeOutstandingReport().first()
                if (!ReportCsvGenerator.exportOutstandingReportCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.FINANCIAL_SUMMARY -> ReportCsvGenerator.buildCsvFile(appContext, "FinancialSummary", token).also { f ->
                val data = observeFinancialSummary(filter.startDate, filter.endDate).first()
                if (!ReportCsvGenerator.exportFinancialSummaryCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.FAT_SNF_ANALYSIS -> ReportCsvGenerator.buildCsvFile(appContext, "FatSnfAnalysis", token).also { f ->
                val data = observeFatSnfAnalysisReport(filter.startDate, filter.endDate, filter.milkTypeFilter, filter.sessionFilter, filter.selectedDairyId).first()
                if (!ReportCsvGenerator.exportFatSnfReportCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.ANIMAL_FEED_SALES_STOCK -> ReportCsvGenerator.buildCsvFile(appContext, "FeedSalesStock", token).also { f ->
                val data = observeFeedSalesStockReport(filter.startDate, filter.endDate, filter.selectedDairyId).first()
                if (!ReportCsvGenerator.exportFeedSalesStockCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER -> ReportCsvGenerator.buildCsvFile(appContext, "FeedCustomerLedger", token).also { f ->
                val data = observeFeedCustomerLedgerReport(filter.startDate, filter.endDate, filter.selectedDairyId).first()
                if (!ReportCsvGenerator.exportFeedCustomerLedgerCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.DAIRY_PERFORMANCE -> ReportCsvGenerator.buildCsvFile(appContext, "DairyPerformance", token).also { f ->
                val data = observeDairyPerformanceReport(filter.startDate, filter.endDate, filter.selectedDairyId).first()
                if (!ReportCsvGenerator.exportDairyPerformanceCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.MONTHLY_YEARLY_COMPARISON -> ReportCsvGenerator.buildCsvFile(appContext, "PeriodComparison", "${filter.selectedYear}_${filter.selectedMonth}").also { f ->
                val data = observePeriodComparisonReport(filter.selectedMonth, filter.selectedYear, filter.selectedDairyId).first()
                if (!ReportCsvGenerator.exportPeriodComparisonCsv(f, data)) return@withContext ReportCsvResult.Failure("CSV generation failed")
            }
            ReportCategory.DAIRY_EXPENSES -> {
                val repo = dairyFinanceRepository ?: return@withContext ReportCsvResult.Failure("Finance module unavailable")
                val res = repo.getExpenses(dairyIdFilter = filter.selectedDairyId, startDate = filter.startDate, endDate = filter.endDate)
                if (res !is FinanceResult.Success) return@withContext ReportCsvResult.Failure("Unable to export expenses")
                ReportCsvGenerator.buildCsvFile(appContext, "DairyExpenses", token).also { f ->
                    if (!ReportCsvGenerator.exportExpensesCsv(f, filter.startDate, filter.endDate, res.data)) {
                        return@withContext ReportCsvResult.Failure("CSV generation failed")
                    }
                }
            }
            ReportCategory.DAIRY_INCOME -> {
                val repo = dairyFinanceRepository ?: return@withContext ReportCsvResult.Failure("Finance module unavailable")
                val res = repo.getIntegratedIncomeLedger(filter.startDate, filter.endDate, filter.selectedDairyId)
                if (res !is FinanceResult.Success) return@withContext ReportCsvResult.Failure("Unable to export income")
                ReportCsvGenerator.buildCsvFile(appContext, "DairyIncome", token).also { f ->
                    if (!ReportCsvGenerator.exportIncomeCsv(f, filter.startDate, filter.endDate, res.data)) {
                        return@withContext ReportCsvResult.Failure("CSV generation failed")
                    }
                }
            }
            ReportCategory.PROFIT_LOSS -> {
                val repo = dairyFinanceRepository ?: return@withContext ReportCsvResult.Failure("Finance module unavailable")
                val res = repo.getProfitLossStatement(filter.startDate, filter.endDate, ProfitLossPeriodMode.CUSTOM, filter.selectedDairyId)
                if (res !is FinanceResult.Success) return@withContext ReportCsvResult.Failure("Unable to export P&L")
                ReportCsvGenerator.buildCsvFile(appContext, "ProfitLoss", token).also { f ->
                    if (!ReportCsvGenerator.exportProfitLossCsv(f, res.data)) {
                        return@withContext ReportCsvResult.Failure("CSV generation failed")
                    }
                }
            }
        }

        val rangeSummary = when (category) {
            ReportCategory.DAILY -> "$dailyStart to $dailyEnd"
            ReportCategory.MONTHLY -> String.format(Locale.US, "%02d/%04d", filter.selectedMonth, filter.selectedYear)
            ReportCategory.YEARLY -> filter.selectedYear.toString()
            ReportCategory.OUTSTANDING -> "Cumulative"
            else -> "${filter.startDate} to ${filter.endDate}"
        }
        logReportAction(
            category = category,
            action = "REPORT_CSV_EXPORTED",
            dateRangeSummary = rangeSummary,
            customerId = filter.selectedCustomerId,
            fileName = file.name
        )
        ReportCsvResult.Success(
            GeneratedReportCsv(
                file = file,
                fileName = file.name,
                reportCategory = category,
                dateRangeLabel = rangeSummary,
                generatedAtMillis = now
            )
        )
    }

    override suspend fun saveReportPdfToUri(
        sourceFilePath: String,
        targetUriString: String,
        category: ReportCategory,
        dateRangeLabel: String
    ): Boolean = withContext(Dispatchers.IO) {
        val src = File(sourceFilePath)
        if (!src.exists() || src.length() <= 0L) return@withContext false
        val uri = runCatching { Uri.parse(targetUriString) }.getOrNull() ?: return@withContext false
        val saved = runCatching {
            appContext.contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(src).use { input ->
                    input.copyTo(out)
                    out.flush()
                }
            } != null
        }.getOrDefault(false)
        if (saved) {
            logReportAction(
                category = category,
                action = "REPORT_PDF_SAVED",
                dateRangeSummary = dateRangeLabel,
                fileName = src.name
            )
        }
        saved
    }

    override suspend fun saveReportCsvToUri(
        sourceFilePath: String,
        targetUriString: String,
        category: ReportCategory,
        dateRangeLabel: String
    ): Boolean = withContext(Dispatchers.IO) {
        val src = File(sourceFilePath)
        if (!src.exists() || src.length() <= 0L) return@withContext false
        val uri = runCatching { Uri.parse(targetUriString) }.getOrNull() ?: return@withContext false
        val saved = runCatching {
            appContext.contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(src).use { input ->
                    input.copyTo(out)
                    out.flush()
                }
            } != null
        }.getOrDefault(false)
        if (saved) {
            logReportAction(
                category = category,
                action = "REPORT_CSV_SAVED",
                dateRangeSummary = dateRangeLabel,
                fileName = src.name
            )
        }
        saved
    }

    private suspend fun finishPdfResult(
        ok: Boolean,
        file: File,
        category: ReportCategory,
        dateRangeLabel: String,
        pages: Int,
        now: Long,
        customerId: Long? = null
    ): ReportPdfResult {
        if (!ok) return ReportPdfResult.Failure("PDF generation failed")
        logReportAction(
            category = category,
            action = "REPORT_PDF_GENERATED",
            dateRangeSummary = dateRangeLabel,
            customerId = customerId,
            fileName = file.name,
            details = "$pages page(s)"
        )
        return ReportPdfResult.Success(
            GeneratedReportPdf(
                file = file,
                fileName = file.name,
                reportCategory = category,
                dateRangeLabel = dateRangeLabel,
                pageCount = pages,
                generatedAtMillis = now
            )
        )
    }

    private fun DairyProfileEntity.toReportDairyDomain(): DairyProfile = DairyProfile(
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
}
