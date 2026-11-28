package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerWiseReportData
import com.omkar.dairy.domain.model.DailyMilkReportData
import com.omkar.dairy.domain.model.FinancialSummaryReportData
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MilkTypeReportData
import com.omkar.dairy.domain.model.MonthlyReportData
import com.omkar.dairy.domain.model.OutstandingReportData
import com.omkar.dairy.domain.model.PaymentReportData
import com.omkar.dairy.domain.model.AdvanceReportData
import com.omkar.dairy.domain.model.ReportAuditLog
import com.omkar.dairy.domain.model.ReportCategory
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

    suspend fun saveReportPdfToUri(
        sourceFilePath: String,
        targetUriString: String,
        category: ReportCategory,
        dateRangeLabel: String
    ): Boolean
}
