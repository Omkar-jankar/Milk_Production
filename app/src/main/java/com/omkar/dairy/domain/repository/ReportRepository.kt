package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.AdvanceReportData
import com.omkar.dairy.domain.model.AnalyticsDashboardData
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerWiseReportData
import com.omkar.dairy.domain.model.DailyMilkReportData
import com.omkar.dairy.domain.model.DairyPerformanceReportData
import com.omkar.dairy.domain.model.FatSnfAnalysisReportData
import com.omkar.dairy.domain.model.FeedCustomerLedgerReportData
import com.omkar.dairy.domain.model.FeedSalesStockReportData
import com.omkar.dairy.domain.model.FinancialSummaryReportData
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MilkTypeReportData
import com.omkar.dairy.domain.model.MonthlyReportData
import com.omkar.dairy.domain.model.OutstandingReportData
import com.omkar.dairy.domain.model.PaymentReportData
import com.omkar.dairy.domain.model.PaymentStatusFilter
import com.omkar.dairy.domain.model.PeriodComparisonReportData
import com.omkar.dairy.domain.model.ReportAuditLog
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.domain.model.ReportCsvResult
import com.omkar.dairy.domain.model.ReportDateFilterState
import com.omkar.dairy.domain.model.ReportPdfResult
import com.omkar.dairy.domain.model.SessionReportData
import com.omkar.dairy.domain.model.YearlyReportData
import kotlinx.coroutines.flow.Flow

interface ReportRepository {
    fun observeDailyReport(startDate: String, endDate: String): Flow<DailyMilkReportData>
    fun observeMonthlyReport(month: Int, year: Int): Flow<MonthlyReportData>
    fun observeYearlyReport(year: Int): Flow<YearlyReportData>
    fun observeCustomerWiseReport(customerId: Long, startDate: String, endDate: String): Flow<CustomerWiseReportData?>
    fun observeMilkTypeReport(milkType: MilkType, startDate: String, endDate: String): Flow<MilkTypeReportData>
    fun observeSessionReport(session: CollectionSession, startDate: String, endDate: String): Flow<SessionReportData>
    fun observePaymentReport(startDate: String, endDate: String): Flow<PaymentReportData>
    fun observeAdvanceReport(startDate: String, endDate: String): Flow<AdvanceReportData>
    fun observeOutstandingReport(): Flow<OutstandingReportData>
    fun observeFinancialSummary(startDate: String, endDate: String): Flow<FinancialSummaryReportData>
    fun observeRecentReportAudits(limit: Int = 60): Flow<List<ReportAuditLog>>

    // Phase 15 Advanced Reports & Analytics
    fun observeFatSnfAnalysisReport(
        startDate: String,
        endDate: String,
        milkTypeFilter: MilkType? = null,
        sessionFilter: CollectionSession? = null,
        dairyIdFilter: Long? = null
    ): Flow<FatSnfAnalysisReportData>

    fun observeFeedSalesStockReport(
        startDate: String,
        endDate: String,
        dairyIdFilter: Long? = null
    ): Flow<FeedSalesStockReportData>

    fun observeFeedCustomerLedgerReport(
        startDate: String,
        endDate: String,
        dairyIdFilter: Long? = null
    ): Flow<FeedCustomerLedgerReportData>

    fun observeDairyPerformanceReport(
        startDate: String,
        endDate: String,
        dairyIdFilter: Long? = null
    ): Flow<DairyPerformanceReportData>

    fun observePeriodComparisonReport(
        selectedMonth: Int,
        selectedYear: Int,
        dairyIdFilter: Long? = null
    ): Flow<PeriodComparisonReportData>

    fun observeAnalyticsDashboard(filter: ReportDateFilterState): Flow<AnalyticsDashboardData>

    suspend fun logReportAction(
        category: ReportCategory,
        action: String,
        dateRangeSummary: String,
        customerId: Long? = null,
        fileName: String? = null,
        details: String? = null
    )

    suspend fun generateDailyReportPdf(startDate: String, endDate: String, language: AppLanguage): ReportPdfResult
    suspend fun generateMonthlyReportPdf(month: Int, year: Int, language: AppLanguage): ReportPdfResult
    suspend fun generateYearlyReportPdf(year: Int, language: AppLanguage): ReportPdfResult
    suspend fun generateCustomerReportPdf(customerId: Long, startDate: String, endDate: String, language: AppLanguage): ReportPdfResult
    suspend fun generateMilkTypeReportPdf(milkType: MilkType, startDate: String, endDate: String, language: AppLanguage): ReportPdfResult
    suspend fun generateSessionReportPdf(session: CollectionSession, startDate: String, endDate: String, language: AppLanguage): ReportPdfResult
    suspend fun generatePaymentReportPdf(startDate: String, endDate: String, language: AppLanguage): ReportPdfResult
    suspend fun generateAdvanceReportPdf(startDate: String, endDate: String, language: AppLanguage): ReportPdfResult
    suspend fun generateOutstandingReportPdf(language: AppLanguage): ReportPdfResult
    suspend fun generateFinancialSummaryPdf(startDate: String, endDate: String, language: AppLanguage): ReportPdfResult

    // Phase 15 PDFs & CSV Export
    suspend fun generateFatSnfPdf(filter: ReportDateFilterState, language: AppLanguage): ReportPdfResult
    suspend fun generateFeedSalesStockPdf(filter: ReportDateFilterState, language: AppLanguage): ReportPdfResult
    suspend fun generateFeedCustomerLedgerPdf(filter: ReportDateFilterState, language: AppLanguage): ReportPdfResult
    suspend fun generateDairyPerformancePdf(filter: ReportDateFilterState, language: AppLanguage): ReportPdfResult
    suspend fun generatePeriodComparisonPdf(filter: ReportDateFilterState, language: AppLanguage): ReportPdfResult
    suspend fun generateCategoryReportPdf(category: ReportCategory, filter: ReportDateFilterState, dailyStart: String, dailyEnd: String, language: AppLanguage): ReportPdfResult

    suspend fun generateCsvReport(
        category: ReportCategory,
        filter: ReportDateFilterState,
        dailyStart: String,
        dailyEnd: String,
        language: AppLanguage
    ): ReportCsvResult

    suspend fun saveReportPdfToUri(
        sourceFilePath: String,
        targetUriString: String,
        category: ReportCategory,
        dateRangeLabel: String
    ): Boolean

    suspend fun saveReportCsvToUri(
        sourceFilePath: String,
        targetUriString: String,
        category: ReportCategory,
        dateRangeLabel: String
    ): Boolean
}

