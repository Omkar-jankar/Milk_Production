package com.omkar.dairy.domain.model

import java.math.BigDecimal

enum class IncomeCategory {
    MILK_SALES_INCOME,
    ANIMAL_FEED_SALES_INCOME,
    OTHER_DAIRY_INCOME,
    ADDITIONAL_INCOME;

    companion object {
        fun fromCode(code: String?): IncomeCategory =
            entries.firstOrNull { it.name == code } ?: OTHER_DAIRY_INCOME
    }
}

enum class FinanceTransactionStatus {
    POSTED,
    REVERSED;

    companion object {
        fun fromCode(code: String?): FinanceTransactionStatus =
            entries.firstOrNull { it.name == code } ?: POSTED
    }
}

enum class FinanceDatePreset {
    TODAY,
    YESTERDAY,
    THIS_WEEK,
    THIS_MONTH,
    PREVIOUS_MONTH,
    THIS_YEAR,
    ALL,
    CUSTOM
}

enum class ProfitLossPeriodMode {
    DAILY,
    MONTHLY,
    YEARLY,
    CUSTOM
}

enum class FinanceReportType {
    DAILY_EXPENSE,
    MONTHLY_EXPENSE,
    YEARLY_EXPENSE,
    CATEGORY_WISE_EXPENSE,
    INCOME_REPORT,
    PROFIT_LOSS_REPORT,
    PAYMENT_MODE_REPORT,
    CUSTOM_DATE_RANGE_REPORT
}

enum class FinanceError {
    UNAUTHORIZED_ACCESS,
    CROSS_TENANT_DENIED,
    VALIDATION_ERROR,
    DUPLICATE_ENTRY,
    DUPLICATE_CATEGORY,
    NOT_FOUND,
    ALREADY_DELETED,
    NOT_DELETED,
    ALREADY_REVERSED,
    DATABASE_ERROR
}

sealed interface FinanceResult<out T> {
    data class Success<T>(val data: T) : FinanceResult<T>
    data class Failure(
        val error: FinanceError,
        val detail: String? = null
    ) : FinanceResult<Nothing>
}

data class CustomExpenseCategory(
    val categoryId: Long,
    val ownerId: Long,
    val dairyId: Long,
    val categoryName: String,
    val normalizedName: String,
    val description: String?,
    val isActive: Boolean,
    val createdBy: String,
    val createdAt: Long,
    val updatedAt: Long
)

data class DairyIncome(
    val incomeId: Long,
    val ownerId: Long,
    val dairyId: Long,
    val incomeNumber: String,
    val incomeTitle: String,
    val incomeCategory: IncomeCategory,
    val amount: BigDecimal,
    val incomeDate: String,
    val paymentMode: PaymentMode,
    val receivedFrom: String?,
    val description: String?,
    val referenceNumber: String?,
    val receiptAttachmentUri: String?,
    val transactionStatus: FinanceTransactionStatus,
    val isDeleted: Boolean,
    val deletedAt: Long?,
    val deletedBy: String?,
    val deletionReason: String?,
    val createdBy: String,
    val createdAt: Long,
    val updatedBy: String,
    val updatedAt: Long,
    val syncUuid: String
)

data class ExpenseCreateUpdateInput(
    val expenseTitle: String,
    val category: ExpenseCategory,
    val customCategoryId: Long? = null,
    val customCategoryName: String? = null,
    val amount: BigDecimal,
    val expenseDate: String,
    val paymentMode: PaymentMode,
    val paidTo: String? = null,
    val remarks: String? = null,
    val receiptAttachmentUri: String? = null,
    val paymentStatus: ExpensePaymentStatus = ExpensePaymentStatus.PAID,
    val idempotencyKey: String? = null
)

data class IncomeCreateUpdateInput(
    val incomeTitle: String,
    val incomeCategory: IncomeCategory,
    val amount: BigDecimal,
    val incomeDate: String,
    val paymentMode: PaymentMode,
    val receivedFrom: String? = null,
    val description: String? = null,
    val referenceNumber: String? = null,
    val receiptAttachmentUri: String? = null,
    val idempotencyKey: String? = null
)

data class CategoryAmountBreakdown(
    val key: String,
    val label: String,
    val totalAmount: BigDecimal,
    val paidAmount: BigDecimal = BigDecimal.ZERO.setScale(2),
    val pendingAmount: BigDecimal = BigDecimal.ZERO.setScale(2),
    val count: Int = 0
)

data class PaymentModeBreakdown(
    val paymentMode: PaymentMode,
    val incomeAmount: BigDecimal,
    val expenseAmount: BigDecimal,
    val transactionCount: Int
)

data class IncomeVsExpenseTrendPoint(
    val periodKey: String,
    val periodLabel: String,
    val incomeAmount: BigDecimal,
    val expenseAmount: BigDecimal,
    val netProfitLoss: BigDecimal
)

data class IncomeLineSummary(
    val sourceLabel: String,
    val category: IncomeCategory,
    val recordNumber: String,
    val dateIso: String,
    val title: String,
    val partyName: String?,
    val totalAmount: BigDecimal,
    val collectedAmount: BigDecimal,
    val outstandingAmount: BigDecimal,
    val paymentMode: PaymentMode,
    val isAutoLinked: Boolean
)

data class ProfitLossStatement(
    val dairyId: Long?,
    val dairyName: String,
    val startDate: String,
    val endDate: String,
    val periodMode: ProfitLossPeriodMode,
    // Integrated Income Sources (no double counting)
    val milkSalesTotal: BigDecimal,
    val milkSalesCollected: BigDecimal,
    val milkSalesOutstanding: BigDecimal,
    val feedSalesTotal: BigDecimal,
    val feedSalesCollected: BigDecimal,
    val feedSalesOutstanding: BigDecimal,
    val manualDairyIncomeTotal: BigDecimal,
    val manualOtherIncomeTotal: BigDecimal,
    val manualAdditionalIncomeTotal: BigDecimal,
    // Aggregate Income & Cash Distinction
    val totalRecognizedIncome: BigDecimal,
    val totalCashCollected: BigDecimal,
    val totalCustomerOutstanding: BigDecimal,
    // Expense Aggregates
    val paidExpensesTotal: BigDecimal,
    val pendingExpensesTotal: BigDecimal,
    val totalExpenses: BigDecimal,
    // Net P&L = Total Recognized Income - Total Expenses
    val netProfitOrLoss: BigDecimal,
    val isProfit: Boolean,
    val profitMarginPercent: Double,
    // Breakdowns
    val incomeByCategory: List<CategoryAmountBreakdown>,
    val expenseByCategory: List<CategoryAmountBreakdown>,
    val paymentModeBreakdowns: List<PaymentModeBreakdown>,
    val trendPoints: List<IncomeVsExpenseTrendPoint>,
    // Informational operational references (NOT added into P&L totals to avoid double counting)
    val feedPurchasesReferenceTotal: BigDecimal,
    val milkProcurementReferenceTotal: BigDecimal,
    val feedPaymentsCollectedReferenceTotal: BigDecimal
)

data class DairyFinanceDashboardSummary(
    val todayDate: String,
    val monthPrefix: String,
    val todayIncome: BigDecimal = BigDecimal.ZERO.setScale(2),
    val todayExpenses: BigDecimal = BigDecimal.ZERO.setScale(2),
    val todayNetProfitLoss: BigDecimal = BigDecimal.ZERO.setScale(2),
    val monthIncome: BigDecimal = BigDecimal.ZERO.setScale(2),
    val monthExpenses: BigDecimal = BigDecimal.ZERO.setScale(2),
    val monthNetProfitLoss: BigDecimal = BigDecimal.ZERO.setScale(2),
    val pendingExpensesAmount: BigDecimal = BigDecimal.ZERO.setScale(2),
    val pendingExpensesCount: Int = 0,
    val outstandingCustomerAmount: BigDecimal = BigDecimal.ZERO.setScale(2),
    val todayCashCollected: BigDecimal = BigDecimal.ZERO.setScale(2),
    val monthCashCollected: BigDecimal = BigDecimal.ZERO.setScale(2)
)

data class AdminDairyFinancialSummaryRow(
    val ownerId: Long,
    val dairyId: Long,
    val dairyName: String,
    val dairyCode: String,
    val ownerName: String,
    val totalRecognizedIncome: BigDecimal,
    val totalCashCollected: BigDecimal,
    val totalOutstanding: BigDecimal,
    val totalExpenses: BigDecimal,
    val paidExpenses: BigDecimal,
    val pendingExpenses: BigDecimal,
    val netProfitOrLoss: BigDecimal,
    val expenseCount: Int,
    val manualIncomeCount: Int
)

data class AdminFinancialOverview(
    val startDate: String,
    val endDate: String,
    val selectedDairyId: Long?,
    val dairyRows: List<AdminDairyFinancialSummaryRow>,
    val combinedIncome: BigDecimal,
    val combinedCashCollected: BigDecimal,
    val combinedOutstanding: BigDecimal,
    val combinedExpenses: BigDecimal,
    val combinedPendingExpenses: BigDecimal,
    val combinedNetProfitOrLoss: BigDecimal
)

data class FinanceReportFilter(
    val reportType: FinanceReportType = FinanceReportType.DAILY_EXPENSE,
    val preset: FinanceDatePreset = FinanceDatePreset.THIS_MONTH,
    val startDate: String = "",
    val endDate: String = "",
    val categoryFilter: ExpenseCategory? = null,
    val customCategoryNameFilter: String? = null,
    val paymentModeFilter: PaymentMode? = null,
    val paymentStatusFilter: ExpensePaymentStatus? = null,
    val dairyIdFilter: Long? = null
)

data class FinanceReportData(
    val reportType: FinanceReportType,
    val dairyId: Long?,
    val dairyName: String,
    val startDate: String,
    val endDate: String,
    val expenses: List<DairyExpense>,
    val incomeLines: List<IncomeLineSummary>,
    val profitLoss: ProfitLossStatement,
    val expenseByCategory: List<CategoryAmountBreakdown>,
    val paymentModeBreakdowns: List<PaymentModeBreakdown>,
    val generatedAtMillis: Long
)

data class GeneratedFinanceExport(
    val reportType: FinanceReportType,
    val fileName: String,
    val filePath: String,
    val csvFilePath: String?,
    val title: String,
    val isMarathi: Boolean,
    val generatedAtMillis: Long
)
