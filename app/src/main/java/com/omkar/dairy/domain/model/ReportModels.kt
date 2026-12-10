package com.omkar.dairy.domain.model

import java.io.File
import java.math.BigDecimal

enum class ReportCategory {
    DAILY,
    MONTHLY,
    YEARLY,
    CUSTOMER_WISE,
    COW_MILK,
    BUFFALO_MILK,
    MORNING_COLLECTION,
    EVENING_COLLECTION,
    PAYMENT,
    ADVANCE,
    OUTSTANDING,
    FINANCIAL_SUMMARY,
    FAT_SNF_ANALYSIS,
    ANIMAL_FEED_SALES_STOCK,
    ANIMAL_FEED_CUSTOMER_LEDGER,
    DAIRY_EXPENSES,
    DAIRY_INCOME,
    PROFIT_LOSS,
    DAIRY_PERFORMANCE,
    MONTHLY_YEARLY_COMPARISON
}

enum class ReportDatePreset {
    TODAY,
    YESTERDAY,
    LAST_7_DAYS,
    THIS_WEEK,
    LAST_30_DAYS,
    THIS_MONTH,
    PREVIOUS_MONTH,
    THIS_YEAR,
    CUSTOM
}

enum class PaymentStatusFilter {
    ALL,
    PAID,
    OUTSTANDING,
    ADVANCE
}

enum class ReportDateError {
    INVALID_START_DATE,
    INVALID_END_DATE,
    START_AFTER_END
}

data class ReportDateFilterState(
    val preset: ReportDatePreset = ReportDatePreset.THIS_MONTH,
    val startDate: String,
    val endDate: String,
    val selectedMonth: Int,
    val selectedYear: Int,
    val selectedCustomerId: Long? = null,
    val selectedDairyId: Long? = null,
    val milkTypeFilter: MilkType? = null,
    val sessionFilter: CollectionSession? = null,
    val paymentStatusFilter: PaymentStatusFilter = PaymentStatusFilter.ALL
)

data class MilkSessionBreakdown(
    val milkType: MilkType,
    val session: CollectionSession,
    val recordCount: Int,
    val pendingCount: Int,
    val liters: Double,
    val confirmedAmount: BigDecimal,
    val avgFat: Double,
    val avgSnf: Double
)

data class DailyTrendPoint(
    val dateIso: String,
    val label: String,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val morningLiters: Double,
    val eveningLiters: Double,
    val totalLiters: Double,
    val confirmedAmount: BigDecimal,
    val pendingCount: Int,
    val recordCount: Int
)

data class MonthlyComparisonRow(
    val year: Int,
    val month: Int,
    val monthKey: String,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val morningLiters: Double,
    val eveningLiters: Double,
    val totalLiters: Double,
    val confirmedAmount: BigDecimal,
    val paymentsAmount: BigDecimal,
    val advanceAmount: BigDecimal,
    val pendingCount: Int,
    val recordCount: Int
)

data class DailyMilkReportData(
    val startDate: String,
    val endDate: String,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val morningLiters: Double,
    val eveningLiters: Double,
    val totalLiters: Double,
    val avgFat: Double,
    val avgSnf: Double,
    val confirmedMilkAmount: BigDecimal,
    val pendingRateCount: Int,
    val pendingRateLiters: Double,
    val cowMorning: MilkSessionBreakdown,
    val cowEvening: MilkSessionBreakdown,
    val buffaloMorning: MilkSessionBreakdown,
    val buffaloEvening: MilkSessionBreakdown,
    val dailyTrend: List<DailyTrendPoint>,
    val collections: List<MilkCollection>
)

data class MonthlyReportData(
    val month: Int,
    val year: Int,
    val startDate: String,
    val endDate: String,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val totalLiters: Double,
    val morningLiters: Double,
    val eveningLiters: Double,
    val confirmedMilkAmount: BigDecimal,
    val paymentsReceived: BigDecimal,
    val advanceReceived: BigDecimal,
    val totalOutstandingPayable: BigDecimal,
    val pendingRateCount: Int,
    val pendingRateLiters: Double,
    val dayWiseSummaries: List<DailyTrendPoint>
)

data class YearlyReportData(
    val year: Int,
    val startDate: String,
    val endDate: String,
    val totalLiters: Double,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val confirmedMilkAmount: BigDecimal,
    val totalPayments: BigDecimal,
    val totalAdvances: BigDecimal,
    val totalOutstandingPayable: BigDecimal,
    val pendingRateCount: Int,
    val monthWiseComparisons: List<MonthlyComparisonRow>
)

data class CustomerWiseReportData(
    val customer: Customer,
    val startDate: String,
    val endDate: String,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val morningLiters: Double,
    val eveningLiters: Double,
    val confirmedMilkAmount: BigDecimal,
    val pendingRateCount: Int,
    val pendingRateLiters: Double,
    val totalPaymentsInRange: BigDecimal,
    val totalAdvanceReceivedInRange: BigDecimal,
    val totalAdvanceAdjustedInRange: BigDecimal,
    val milkPayableBalance: BigDecimal,
    val advanceOutstandingBalance: BigDecimal,
    val transactions: List<LedgerTransactionWithBalance>,
    val collections: List<MilkCollection>
)

data class MilkTypeReportData(
    val milkType: MilkType,
    val startDate: String,
    val endDate: String,
    val totalLiters: Double,
    val morningLiters: Double,
    val eveningLiters: Double,
    val avgFat: Double,
    val avgSnf: Double,
    val confirmedMilkAmount: BigDecimal,
    val collectionCount: Int,
    val pendingRateCount: Int,
    val pendingRateLiters: Double,
    val dailyComparisons: List<DailyTrendPoint>,
    val monthlyComparisons: List<MonthlyComparisonRow>,
    val collections: List<MilkCollection>
)

data class SessionReportData(
    val session: CollectionSession,
    val startDate: String,
    val endDate: String,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val totalLiters: Double,
    val avgFat: Double,
    val avgSnf: Double,
    val confirmedMilkAmount: BigDecimal,
    val collectionCount: Int,
    val pendingRateCount: Int,
    val pendingRateLiters: Double,
    val dailyComparisons: List<DailyTrendPoint>,
    val collections: List<MilkCollection>
)

data class PaymentReportRow(
    val transactionId: Long,
    val customerId: Long,
    val customerCode: String,
    val customerName: String,
    val paymentDate: String,
    val amount: BigDecimal,
    val paymentMode: PaymentMode,
    val paymentType: PaymentType?,
    val referenceNumber: String?,
    val notes: String?,
    val relatedLedgerReference: String
)

data class PaymentModeTotal(
    val paymentMode: PaymentMode,
    val count: Int,
    val totalAmount: BigDecimal
)

data class DateAmountTotal(
    val dateIso: String,
    val count: Int,
    val totalAmount: BigDecimal
)

data class PaymentReportData(
    val startDate: String,
    val endDate: String,
    val totalPaymentAmount: BigDecimal,
    val paymentCount: Int,
    val modeTotals: List<PaymentModeTotal>,
    val dateTotals: List<DateAmountTotal>,
    val rows: List<PaymentReportRow>
)

data class AdvanceAdjustmentReportRow(
    val adjustmentId: Long,
    val advanceId: Long,
    val customerId: Long,
    val customerCode: String,
    val customerName: String,
    val adjustmentDate: String,
    val adjustmentAmount: BigDecimal,
    val adjustmentKind: AdvanceAdjustmentKind,
    val targetTransactionId: Long?,
    val remarks: String?
)

data class AdvanceReportRow(
    val advance: CustomerAdvance,
    val adjustedOrReturnedAmount: BigDecimal
)

data class AdvanceReportData(
    val startDate: String,
    val endDate: String,
    val totalAdvanceGiven: BigDecimal,
    val totalAdvanceAdjusted: BigDecimal,
    val totalAdvanceReturned: BigDecimal,
    val totalRemainingAdvance: BigDecimal,
    val activeAdvancesCount: Int,
    val rows: List<AdvanceReportRow>,
    val adjustmentHistory: List<AdvanceAdjustmentReportRow>
)

data class MilkPayableOutstandingRow(
    val customer: Customer,
    val openingAndManualCredits: BigDecimal,
    val confirmedMilkAmount: BigDecimal,
    val paymentsAndAdjustments: BigDecimal,
    val remainingMilkPayable: BigDecimal,
    val pendingMilkCount: Int
)

data class AdvanceOutstandingRow(
    val customer: Customer,
    val advanceReceived: BigDecimal,
    val advanceAdjusted: BigDecimal,
    val advanceReturned: BigDecimal,
    val remainingAdvanceBalance: BigDecimal
)

data class OutstandingReportData(
    val milkPayableRows: List<MilkPayableOutstandingRow>,
    val totalConfirmedMilkAmount: BigDecimal,
    val totalPaymentsAndAdjustments: BigDecimal,
    val totalRemainingMilkPayable: BigDecimal,
    val advanceOutstandingRows: List<AdvanceOutstandingRow>,
    val totalAdvanceReceived: BigDecimal,
    val totalAdvanceAdjusted: BigDecimal,
    val totalRemainingAdvanceBalance: BigDecimal
)

data class FinancialSummaryReportData(
    val startDate: String,
    val endDate: String,
    val totalConfirmedMilkAmount: BigDecimal,
    val pendingRateCount: Int,
    val pendingRateLiters: Double,
    val totalPaymentsReceived: BigDecimal,
    val totalAdvancesReceived: BigDecimal,
    val totalAdvanceAdjustments: BigDecimal,
    val totalAdvanceReturned: BigDecimal,
    val cowConfirmedAmount: BigDecimal,
    val buffaloConfirmedAmount: BigDecimal,
    val morningLiters: Double,
    val eveningLiters: Double,
    val paymentModeTotals: List<PaymentModeTotal>,
    val hasExpenseRecords: Boolean = false,
    val totalExpenses: BigDecimal? = null,
    val netProfit: BigDecimal? = null
)

data class ReportAuditLog(
    val auditId: Long,
    val reportType: ReportCategory,
    val action: String,
    val actorName: String,
    val dateRangeSummary: String,
    val customerId: Long?,
    val fileName: String?,
    val details: String?,
    val createdAt: Long
)

data class GeneratedReportPdf(
    val file: File,
    val fileName: String,
    val reportCategory: ReportCategory,
    val dateRangeLabel: String,
    val pageCount: Int,
    val generatedAtMillis: Long
)

sealed interface ReportPdfResult {
    data class Success(val pdf: GeneratedReportPdf) : ReportPdfResult
    data class Failure(val reason: String) : ReportPdfResult
}

// --- Phase 15 Advanced Reports, Analytics & CSV Export Models ---

data class FatSnfCustomerQualityRow(
    val customerId: Long,
    val customerCode: String,
    val customerName: String,
    val collectionCount: Int,
    val totalLiters: Double,
    val avgFat: Double,
    val avgSnf: Double,
    val minFat: Double,
    val maxFat: Double,
    val minSnf: Double,
    val maxSnf: Double,
    val confirmedAmount: BigDecimal
)

data class FatSnfAnalysisReportData(
    val startDate: String,
    val endDate: String,
    val totalRecords: Int,
    val totalLiters: Double,
    val overallAvgFat: Double,
    val overallAvgSnf: Double,
    val cowAvgFat: Double,
    val cowAvgSnf: Double,
    val buffaloAvgFat: Double,
    val buffaloAvgSnf: Double,
    val minFat: Double,
    val maxFat: Double,
    val minSnf: Double,
    val maxSnf: Double,
    val customerRows: List<FatSnfCustomerQualityRow>,
    val dailyTrend: List<DailyTrendPoint>
)

data class FeedProductStockRow(
    val productId: Long,
    val productCode: String,
    val productName: String,
    val categoryName: String,
    val unitLabel: String,
    val stockQuantity: Double,
    val lowStockThreshold: Double,
    val isLowStock: Boolean,
    val purchasePrice: BigDecimal,
    val sellingPrice: BigDecimal,
    val inventoryValue: BigDecimal,
    val soldQuantityInRange: Double,
    val soldAmountInRange: BigDecimal
)

data class FeedSalesStockReportData(
    val startDate: String,
    val endDate: String,
    val totalProducts: Int,
    val activeProducts: Int,
    val lowStockProductsCount: Int,
    val totalInventoryValue: BigDecimal,
    val totalSalesAmountInRange: BigDecimal,
    val totalPaidAtSaleInRange: BigDecimal,
    val totalBillDeductedInRange: BigDecimal,
    val totalPurchaseAmountInRange: BigDecimal,
    val totalCustomerOutstanding: BigDecimal,
    val productRows: List<FeedProductStockRow>,
    val recentOrders: List<FeedOrder>
)

data class FeedCustomerLedgerReportRow(
    val customerId: Long,
    val customerCode: String,
    val customerName: String,
    val mobileNumber: String,
    val ordersCount: Int,
    val totalFeedPurchased: BigDecimal,
    val totalFeedPaidDirect: BigDecimal,
    val totalFeedBillDeducted: BigDecimal,
    val feedOutstandingDue: BigDecimal,
    val lastOrderDate: String?
)

data class FeedCustomerLedgerReportData(
    val startDate: String,
    val endDate: String,
    val totalCustomersWithFeed: Int,
    val totalSalesAmount: BigDecimal,
    val totalDirectPaid: BigDecimal,
    val totalBillDeducted: BigDecimal,
    val totalOutstandingDue: BigDecimal,
    val rows: List<FeedCustomerLedgerReportRow>
)

data class DairyPerformanceRow(
    val dairyId: Long,
    val ownerId: Long,
    val dairyCode: String,
    val dairyName: String,
    val ownerName: String,
    val customerCount: Int,
    val totalLiters: Double,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val avgFat: Double,
    val avgSnf: Double,
    val confirmedMilkAmount: BigDecimal,
    val feedSalesAmount: BigDecimal,
    val totalIncome: BigDecimal,
    val totalExpenses: BigDecimal,
    val netProfitOrLoss: BigDecimal
)

data class DairyPerformanceReportData(
    val startDate: String,
    val endDate: String,
    val isCrossDairyAdmin: Boolean,
    val totalDairies: Int,
    val totalLiters: Double,
    val totalIncome: BigDecimal,
    val totalExpenses: BigDecimal,
    val totalNetProfitOrLoss: BigDecimal,
    val rows: List<DairyPerformanceRow>
)

data class PeriodComparisonMetrics(
    val periodLabel: String,
    val startDate: String,
    val endDate: String,
    val totalLiters: Double,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val avgFat: Double,
    val avgSnf: Double,
    val confirmedMilkAmount: BigDecimal,
    val totalIncome: BigDecimal,
    val totalExpenses: BigDecimal,
    val netProfitOrLoss: BigDecimal
)

data class PeriodComparisonReportData(
    val currentMonth: PeriodComparisonMetrics,
    val previousMonth: PeriodComparisonMetrics,
    val currentYear: PeriodComparisonMetrics,
    val previousYear: PeriodComparisonMetrics,
    val momLitersDeltaPct: Double,
    val momIncomeDeltaPct: Double,
    val momProfitDeltaPct: Double,
    val yoyLitersDeltaPct: Double,
    val yoyIncomeDeltaPct: Double,
    val yoyProfitDeltaPct: Double,
    val monthlyComparisons: List<MonthlyComparisonRow>
)

data class DairyOption(
    val dairyId: Long,
    val dairyCode: String,
    val dairyName: String
)

data class AnalyticsDashboardData(
    val startDate: String,
    val endDate: String,
    val isAdminScope: Boolean,
    val isAuthorized: Boolean,
    val availableDairies: List<DairyOption>,
    val dailyTrend: List<DailyTrendPoint>,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val morningLiters: Double,
    val eveningLiters: Double,
    val totalLiters: Double,
    val avgFat: Double,
    val avgSnf: Double,
    val fatRangeLabel: String,
    val snfRangeLabel: String,
    val totalMilkPayableOutstanding: BigDecimal,
    val totalAdvanceOutstanding: BigDecimal,
    val feedSalesInRange: BigDecimal,
    val feedOutstandingTotal: BigDecimal,
    val lowStockFeedCount: Int,
    val recognizedIncome: BigDecimal,
    val totalExpenses: BigDecimal,
    val salaryExpenses: BigDecimal,
    val netProfitOrLoss: BigDecimal,
    val momLitersDeltaPct: Double,
    val momIncomeDeltaPct: Double,
    val yoyLitersDeltaPct: Double,
    val dairyPerformanceRows: List<DairyPerformanceRow>,
    val topCustomersByLiters: List<FatSnfCustomerQualityRow>
)

data class GeneratedReportCsv(
    val file: File,
    val fileName: String,
    val reportCategory: ReportCategory,
    val dateRangeLabel: String,
    val generatedAtMillis: Long
)

sealed interface ReportCsvResult {
    data class Success(val csv: GeneratedReportCsv) : ReportCsvResult
    data class Failure(val reason: String) : ReportCsvResult
}

