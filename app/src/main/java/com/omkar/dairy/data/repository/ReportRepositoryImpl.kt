package com.omkar.dairy.data.repository

import android.content.Context
import android.net.Uri
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.ReportAuditEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.receipt.ReportPdfGenerator
import com.omkar.dairy.domain.model.AdvanceReportData
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerWiseReportData
import com.omkar.dairy.domain.model.DailyMilkReportData
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.FinancialSummaryReportData
import com.omkar.dairy.domain.model.GeneratedReportPdf
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MilkTypeReportData
import com.omkar.dairy.domain.model.MonthlyReportData
import com.omkar.dairy.domain.model.OutstandingReportData
import com.omkar.dairy.domain.model.PaymentReportData
import com.omkar.dairy.domain.model.ReportAuditLog
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.domain.model.ReportPdfResult
import com.omkar.dairy.domain.model.SessionReportData
import com.omkar.dairy.domain.model.YearlyReportData
import com.omkar.dairy.domain.repository.ReportRepository
import com.omkar.dairy.domain.usecase.ReportCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.Locale

class ReportRepositoryImpl(
    private val context: Context,
    private val database: OmkarDairyDatabase
) : ReportRepository {

    private val appContext = context.applicationContext
    private val pdfGenerator by lazy { ReportPdfGenerator(appContext) }

    private val reportDao = database.reportDao()
    private val reportAuditDao = database.reportAuditDao()
    private val customerDao = database.customerDao()
    private val collectionDao = database.milkCollectionDao()
    private val ledgerDao = database.customerLedgerDao()
    private val advanceDao = database.customerAdvanceDao()
    private val dairyProfileDao = database.dairyProfileDao()
    private val ownerDao = database.ownerDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeDailyReport(startDate: String, endDate: String): Flow<DailyMilkReportData> {
        return reportDao.observeFilteredCollections(startDate, endDate).map { entities ->
            ReportCalculator.computeDailyReport(
                startDate = startDate,
                endDate = endDate,
                collectionsInRange = entities.map { it.toLedgerCollectionDomain() }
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
            collectionDao.observeAllCollections()
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val collMonth = (values[0] as List<com.omkar.dairy.data.entity.MilkCollectionEntity>).map { it.toLedgerCollectionDomain() }
            @Suppress("UNCHECKED_CAST")
            val txMonth = (values[1] as List<com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity>).map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val advMonth = (values[2] as List<com.omkar.dairy.data.entity.CustomerAdvanceEntity>).map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val customers = (values[3] as List<com.omkar.dairy.data.entity.CustomerEntity>).map { it.toLedgerCustomerDomain() }
            @Suppress("UNCHECKED_CAST")
            val allTx = (values[4] as List<com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity>).map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val allAdv = (values[5] as List<com.omkar.dairy.data.entity.CustomerAdvanceEntity>).map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val allColl = (values[6] as List<com.omkar.dairy.data.entity.MilkCollectionEntity>).map { it.toLedgerCollectionDomain() }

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
            collectionDao.observeAllCollections()
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val collYear = (values[0] as List<com.omkar.dairy.data.entity.MilkCollectionEntity>).map { it.toLedgerCollectionDomain() }
            @Suppress("UNCHECKED_CAST")
            val txYear = (values[1] as List<com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity>).map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val advYear = (values[2] as List<com.omkar.dairy.data.entity.CustomerAdvanceEntity>).map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val customers = (values[3] as List<com.omkar.dairy.data.entity.CustomerEntity>).map { it.toLedgerCustomerDomain() }
            @Suppress("UNCHECKED_CAST")
            val allTx = (values[4] as List<com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity>).map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val allAdv = (values[5] as List<com.omkar.dairy.data.entity.CustomerAdvanceEntity>).map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val allColl = (values[6] as List<com.omkar.dairy.data.entity.MilkCollectionEntity>).map { it.toLedgerCollectionDomain() }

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
            collectionDao.observeCollectionsForCustomer(customerId)
        ) { custEntity, txEntities, advEntities, collEntities ->
            val customer = custEntity?.toLedgerCustomerDomain() ?: return@combine null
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
        return reportDao.observeFilteredCollections(
            startDate = startDate,
            endDate = endDate,
            milkTypeFilter = milkType.name
        ).map { list ->
            ReportCalculator.computeMilkTypeReport(
                milkType = milkType,
                startDate = startDate,
                endDate = endDate,
                collectionsInRange = list.map { it.toLedgerCollectionDomain() }
            )
        }
    }

    override fun observeSessionReport(
        session: CollectionSession,
        startDate: String,
        endDate: String
    ): Flow<SessionReportData> {
        return reportDao.observeFilteredCollections(
            startDate = startDate,
            endDate = endDate,
            sessionFilter = session.name
        ).map { list ->
            ReportCalculator.computeSessionReport(
                session = session,
                startDate = startDate,
                endDate = endDate,
                collectionsInRange = list.map { it.toLedgerCollectionDomain() }
            )
        }
    }

    override fun observePaymentReport(startDate: String, endDate: String): Flow<PaymentReportData> {
        return combine(
            reportDao.observePaymentsInRange(startDate, endDate),
            customerDao.observeAllCustomers()
        ) { txEntities, custEntities ->
            val custMap = custEntities.associate { it.customerId to it.toLedgerCustomerDomain() }
            ReportCalculator.computePaymentReport(
                startDate = startDate,
                endDate = endDate,
                transactionsInRange = txEntities.map { it.toDomain() },
                customersById = custMap
            )
        }
    }

    override fun observeAdvanceReport(startDate: String, endDate: String): Flow<AdvanceReportData> {
        return combine(
            reportDao.observeAdvancesInRange(startDate, endDate),
            reportDao.observeAdjustmentsInRange(startDate, endDate),
            ledgerDao.observeAllTransactions(),
            customerDao.observeAllCustomers()
        ) { advEntities, adjEntities, allTxEntities, custEntities ->
            val custMap = custEntities.associate { it.customerId to it.toLedgerCustomerDomain() }
            val advances = advEntities.map {
                val c = custMap[it.customerId]
                it.toDomain(c?.customerName ?: "", c?.customerCode ?: "")
            }
            ReportCalculator.computeAdvanceReport(
                startDate = startDate,
                endDate = endDate,
                advances = advances,
                adjustments = adjEntities.map { it.toDomain() },
                allTransactions = allTxEntities.map { it.toDomain() },
                customersById = custMap
            )
        }
    }

    override fun observeOutstandingReport(): Flow<OutstandingReportData> {
        return combine(
            customerDao.observeAllCustomers(),
            ledgerDao.observeAllTransactions(),
            advanceDao.observeAllAdvances(),
            collectionDao.observeAllCollections()
        ) { custEntities, txEntities, advEntities, collEntities ->
            val customers = custEntities.map { it.toLedgerCustomerDomain() }
            val custMap = customers.associateBy { it.customerId }
            ReportCalculator.computeOutstandingReport(
                allCustomers = customers,
                allTransactions = txEntities.map { it.toDomain() },
                allAdvances = advEntities.map {
                    val c = custMap[it.customerId]
                    it.toDomain(c?.customerName ?: "", c?.customerCode ?: "")
                },
                allCollections = collEntities.map { it.toLedgerCollectionDomain() }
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
            customerDao.observeAllCustomers()
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val coll = (values[0] as List<com.omkar.dairy.data.entity.MilkCollectionEntity>).map { it.toLedgerCollectionDomain() }
            @Suppress("UNCHECKED_CAST")
            val txRange = (values[1] as List<com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity>).map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val custEntities = values[5] as List<com.omkar.dairy.data.entity.CustomerEntity>
            val custMap = custEntities.associate { it.customerId to it.toLedgerCustomerDomain() }
            @Suppress("UNCHECKED_CAST")
            val advRange = (values[2] as List<com.omkar.dairy.data.entity.CustomerAdvanceEntity>).map {
                val c = custMap[it.customerId]
                it.toDomain(c?.customerName ?: "", c?.customerCode ?: "")
            }
            @Suppress("UNCHECKED_CAST")
            val adjRange = (values[3] as List<com.omkar.dairy.data.entity.AdvanceAdjustmentEntity>).map { it.toDomain() }
            @Suppress("UNCHECKED_CAST")
            val allTx = (values[4] as List<com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity>).map { it.toDomain() }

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
        return reportAuditDao.observeRecentReportAudits(limit).map { list ->
            list.map {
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
            val actor = ownerDao.getOwner()?.ownerName ?: "Dairy Owner"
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
        val dairy = dairyProfileDao.getDairyProfile()?.toReportDairyDomain()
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
        val dairy = dairyProfileDao.getDairyProfile()?.toReportDairyDomain()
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
        val dairy = dairyProfileDao.getDairyProfile()?.toReportDairyDomain()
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
        val dairy = dairyProfileDao.getDairyProfile()?.toReportDairyDomain()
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
        val dairy = dairyProfileDao.getDairyProfile()?.toReportDairyDomain()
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
        val dairy = dairyProfileDao.getDairyProfile()?.toReportDairyDomain()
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
        val dairy = dairyProfileDao.getDairyProfile()?.toReportDairyDomain()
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
        val dairy = dairyProfileDao.getDairyProfile()?.toReportDairyDomain()
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "AdvanceReport", "${startDate}_to_${endDate}")
        val (ok, pages) = pdfGenerator.generateAdvanceReportPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.ADVANCE, "$startDate to $endDate", pages, now)
    }

    override suspend fun generateOutstandingReportPdf(
        language: AppLanguage
    ): ReportPdfResult = withContext(Dispatchers.IO) {
        val data = observeOutstandingReport().first()
        val dairy = dairyProfileDao.getDairyProfile()?.toReportDairyDomain()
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
        val dairy = dairyProfileDao.getDairyProfile()?.toReportDairyDomain()
        val now = System.currentTimeMillis()
        val file = ReportPdfGenerator.buildReportFile(appContext, "FinancialSummary", "${startDate}_to_${endDate}")
        val (ok, pages) = pdfGenerator.generateFinancialSummaryPdf(file, dairy, data, language, now)
        finishPdfResult(ok, file, ReportCategory.FINANCIAL_SUMMARY, "$startDate to $endDate", pages, now)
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
