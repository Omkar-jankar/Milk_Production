package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.AdminFinancialOverview
import com.omkar.dairy.domain.model.CustomExpenseCategory
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.DairyFinanceDashboardSummary
import com.omkar.dairy.domain.model.DairyIncome
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpenseCreateUpdateInput
import com.omkar.dairy.domain.model.ExpensePaymentStatus
import com.omkar.dairy.domain.model.FinanceReportData
import com.omkar.dairy.domain.model.FinanceReportFilter
import com.omkar.dairy.domain.model.FinanceResult
import com.omkar.dairy.domain.model.GeneratedFinanceExport
import com.omkar.dairy.domain.model.IncomeCategory
import com.omkar.dairy.domain.model.IncomeCreateUpdateInput
import com.omkar.dairy.domain.model.IncomeLineSummary
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.ProfitLossPeriodMode
import com.omkar.dairy.domain.model.ProfitLossStatement
import kotlinx.coroutines.flow.Flow

interface DairyFinanceRepository {

    // --- Owner Dashboard Summary ---
    fun observeDashboardFinanceSummary(): Flow<DairyFinanceDashboardSummary>

    // --- Expense Management (Owner: Read/Write Own Dairy; Admin: Read-Only + Dairy Filter; Customer: Denied) ---
    fun observeActiveExpenses(dairyIdFilter: Long? = null): Flow<List<DairyExpense>>
    fun observeDeletedExpenses(dairyIdFilter: Long? = null): Flow<List<DairyExpense>>
    suspend fun getExpenses(
        dairyIdFilter: Long? = null,
        startDate: String? = null,
        endDate: String? = null,
        categoryFilter: ExpenseCategory? = null,
        customCategoryName: String? = null,
        paymentModeFilter: PaymentMode? = null,
        paymentStatusFilter: ExpensePaymentStatus? = null,
        searchQuery: String = "",
        includeDeleted: Boolean = false
    ): FinanceResult<List<DairyExpense>>

    suspend fun createExpense(input: ExpenseCreateUpdateInput): FinanceResult<DairyExpense>
    suspend fun updateExpense(expenseId: Long, input: ExpenseCreateUpdateInput): FinanceResult<DairyExpense>
    suspend fun markExpensePaid(expenseId: Long, paymentMode: PaymentMode): FinanceResult<DairyExpense>
    suspend fun softDeleteExpense(expenseId: Long, reason: String? = null): FinanceResult<Unit>
    suspend fun restoreExpense(expenseId: Long): FinanceResult<DairyExpense>

    // --- Custom Expense Categories ---
    fun observeCustomCategories(dairyIdFilter: Long? = null): Flow<List<CustomExpenseCategory>>
    suspend fun saveCustomCategory(
        categoryName: String,
        description: String? = null
    ): FinanceResult<CustomExpenseCategory>
    suspend fun deactivateCustomCategory(categoryId: Long): FinanceResult<Unit>

    // --- Income Management ---
    fun observeActiveIncomes(dairyIdFilter: Long? = null): Flow<List<DairyIncome>>
    fun observeDeletedIncomes(dairyIdFilter: Long? = null): Flow<List<DairyIncome>>
    suspend fun getManualIncomes(
        dairyIdFilter: Long? = null,
        startDate: String? = null,
        endDate: String? = null,
        categoryFilter: IncomeCategory? = null,
        paymentModeFilter: PaymentMode? = null,
        searchQuery: String = "",
        includeDeleted: Boolean = false
    ): FinanceResult<List<DairyIncome>>

    suspend fun getIntegratedIncomeLedger(
        startDate: String,
        endDate: String,
        dairyIdFilter: Long? = null
    ): FinanceResult<List<IncomeLineSummary>>

    suspend fun createIncome(input: IncomeCreateUpdateInput): FinanceResult<DairyIncome>
    suspend fun updateIncome(incomeId: Long, input: IncomeCreateUpdateInput): FinanceResult<DairyIncome>
    suspend fun softDeleteIncome(incomeId: Long, reason: String? = null): FinanceResult<Unit>
    suspend fun restoreIncome(incomeId: Long): FinanceResult<DairyIncome>
    suspend fun reverseIncome(incomeId: Long, reason: String? = null): FinanceResult<DairyIncome>

    // --- Profit & Loss ---
    fun observeProfitLossStatement(
        startDate: String,
        endDate: String,
        periodMode: ProfitLossPeriodMode,
        dairyIdFilter: Long? = null
    ): Flow<ProfitLossStatement>

    suspend fun getProfitLossStatement(
        startDate: String,
        endDate: String,
        periodMode: ProfitLossPeriodMode,
        dairyIdFilter: Long? = null
    ): FinanceResult<ProfitLossStatement>

    // --- Admin Cross-Dairy Financial Summary ---
    suspend fun getAdminFinancialOverview(
        startDate: String,
        endDate: String,
        dairyIdFilter: Long? = null
    ): FinanceResult<AdminFinancialOverview>

    // --- Reports, PDF & Excel-Compatible CSV Export ---
    suspend fun generateFinanceReport(
        filter: FinanceReportFilter,
        isMarathi: Boolean
    ): FinanceResult<FinanceReportData>

    suspend fun exportFinanceReportPdfAndCsv(
        filter: FinanceReportFilter,
        isMarathi: Boolean
    ): FinanceResult<GeneratedFinanceExport>
}
