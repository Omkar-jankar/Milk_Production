package com.omkar.dairy.presentation.finance

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.AdminFinancialOverview
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CustomExpenseCategory
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.DairyIncome
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpenseCreateUpdateInput
import com.omkar.dairy.domain.model.ExpensePaymentStatus
import com.omkar.dairy.domain.model.FinanceDatePreset
import com.omkar.dairy.domain.model.FinanceError
import com.omkar.dairy.domain.model.FinanceReportData
import com.omkar.dairy.domain.model.FinanceReportFilter
import com.omkar.dairy.domain.model.FinanceReportType
import com.omkar.dairy.domain.model.FinanceResult
import com.omkar.dairy.domain.model.GeneratedFinanceExport
import com.omkar.dairy.domain.model.IncomeCategory
import com.omkar.dairy.domain.model.IncomeCreateUpdateInput
import com.omkar.dairy.domain.model.IncomeLineSummary
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.ProfitLossPeriodMode
import com.omkar.dairy.domain.model.ProfitLossStatement
import com.omkar.dairy.domain.repository.DairyFinanceRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.domain.usecase.DairyFinanceValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.math.BigDecimal

data class ExpenseFilterUiState(
    val searchQuery: String = "",
    val category: ExpenseCategory? = null,
    val paymentMode: PaymentMode? = null,
    val paymentStatus: ExpensePaymentStatus? = null,
    val preset: FinanceDatePreset = FinanceDatePreset.THIS_MONTH,
    val startDate: String = DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_MONTH).first,
    val endDate: String = DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_MONTH).second
)

data class IncomeFilterUiState(
    val searchQuery: String = "",
    val category: IncomeCategory? = null,
    val paymentMode: PaymentMode? = null,
    val preset: FinanceDatePreset = FinanceDatePreset.THIS_MONTH,
    val startDate: String = DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_MONTH).first,
    val endDate: String = DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_MONTH).second
)

data class ProfitLossFilterUiState(
    val mode: ProfitLossPeriodMode = ProfitLossPeriodMode.MONTHLY,
    val startDate: String = DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_MONTH).first,
    val endDate: String = DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_MONTH).second
)

@OptIn(ExperimentalCoroutinesApi::class)
class DairyFinanceViewModel(
    private val financeRepository: DairyFinanceRepository,
    private val settingsRepository: SettingsRepository,
    private val context: Context? = null
) : ViewModel() {

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private val _expenseFilter = MutableStateFlow(ExpenseFilterUiState())
    val expenseFilter: StateFlow<ExpenseFilterUiState> = _expenseFilter.asStateFlow()

    private val _incomeFilter = MutableStateFlow(IncomeFilterUiState())
    val incomeFilter: StateFlow<IncomeFilterUiState> = _incomeFilter.asStateFlow()

    private val _plFilter = MutableStateFlow(ProfitLossFilterUiState())
    val plFilter: StateFlow<ProfitLossFilterUiState> = _plFilter.asStateFlow()

    private val _reportFilter = MutableStateFlow(
        FinanceReportFilter(
            reportType = FinanceReportType.DAILY_EXPENSE,
            preset = FinanceDatePreset.THIS_MONTH,
            startDate = DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_MONTH).first,
            endDate = DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_MONTH).second
        )
    )
    val reportFilter: StateFlow<FinanceReportFilter> = _reportFilter.asStateFlow()

    private val _integratedIncomeLines = MutableStateFlow<List<IncomeLineSummary>>(emptyList())
    val integratedIncomeLines: StateFlow<List<IncomeLineSummary>> = _integratedIncomeLines.asStateFlow()

    private val _reportData = MutableStateFlow<FinanceReportData?>(null)
    val reportData: StateFlow<FinanceReportData?> = _reportData.asStateFlow()

    private val _exportedFiles = MutableStateFlow<GeneratedFinanceExport?>(null)
    val exportedFiles: StateFlow<GeneratedFinanceExport?> = _exportedFiles.asStateFlow()

    private val _adminOverview = MutableStateFlow<AdminFinancialOverview?>(null)
    val adminOverview: StateFlow<AdminFinancialOverview?> = _adminOverview.asStateFlow()

    private val _adminStartDate = MutableStateFlow(
        DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_MONTH).first
    )
    val adminStartDate: StateFlow<String> = _adminStartDate.asStateFlow()

    private val _adminEndDate = MutableStateFlow(
        DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_MONTH).second
    )
    val adminEndDate: StateFlow<String> = _adminEndDate.asStateFlow()

    private val _adminSelectedDairyId = MutableStateFlow<Long?>(null)
    val adminSelectedDairyId: StateFlow<Long?> = _adminSelectedDairyId.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _snackbarRes = MutableStateFlow<Int?>(null)
    val snackbarRes: StateFlow<Int?> = _snackbarRes.asStateFlow()

    val isMarathi: StateFlow<Boolean> = settingsRepository.observeSettings()
        .combine(MutableStateFlow(Unit)) { settings, _ -> settings.language == AppLanguage.MARATHI }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), true)

    val customCategories: StateFlow<List<CustomExpenseCategory>> =
        financeRepository.observeCustomCategories()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val filteredExpenses: StateFlow<List<DairyExpense>> = combine(
        financeRepository.observeActiveExpenses(),
        _expenseFilter
    ) { list, f ->
        val q = f.searchQuery.trim().lowercase()
        list.filter { exp ->
            (f.preset == FinanceDatePreset.ALL || (exp.expenseDate >= f.startDate && exp.expenseDate <= f.endDate)) &&
                (f.category == null || exp.category == f.category) &&
                (f.paymentMode == null || exp.paymentMode == f.paymentMode) &&
                (f.paymentStatus == null || exp.paymentStatus == f.paymentStatus) &&
                (q.isEmpty() ||
                    exp.title.lowercase().contains(q) ||
                    exp.expenseNumber.lowercase().contains(q) ||
                    exp.paidTo.orEmpty().lowercase().contains(q) ||
                    exp.customCategoryName.orEmpty().lowercase().contains(q))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val deletedExpenses: StateFlow<List<DairyExpense>> =
        financeRepository.observeDeletedExpenses()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val filteredManualIncomes: StateFlow<List<DairyIncome>> = combine(
        financeRepository.observeActiveIncomes(),
        _incomeFilter
    ) { list, f ->
        val q = f.searchQuery.trim().lowercase()
        list.filter { inc ->
            (f.preset == FinanceDatePreset.ALL || (inc.incomeDate >= f.startDate && inc.incomeDate <= f.endDate)) &&
                (f.category == null || inc.incomeCategory == f.category) &&
                (f.paymentMode == null || inc.paymentMode == f.paymentMode) &&
                (q.isEmpty() ||
                    inc.incomeTitle.lowercase().contains(q) ||
                    inc.incomeNumber.lowercase().contains(q) ||
                    inc.receivedFrom.orEmpty().lowercase().contains(q) ||
                    inc.referenceNumber.orEmpty().lowercase().contains(q))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val deletedIncomes: StateFlow<List<DairyIncome>> =
        financeRepository.observeDeletedIncomes()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val profitLossStatement: StateFlow<ProfitLossStatement?> = _plFilter.flatMapLatest { f ->
        financeRepository.observeProfitLossStatement(
            startDate = f.startDate,
            endDate = f.endDate,
            periodMode = f.mode
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), null)

    init {
        refreshIntegratedIncomes()
        refreshReport()
    }

    fun selectTab(tab: Int) {
        _selectedTab.value = tab
        if (tab == 2) refreshIntegratedIncomes()
        if (tab == 4) refreshReport()
    }

    fun consumeSnackbar() {
        _snackbarRes.value = null
    }

    fun dismissExportPreview() {
        _exportedFiles.value = null
    }

    // --- Expense Actions ---

    fun updateExpenseFilter(transform: (ExpenseFilterUiState) -> ExpenseFilterUiState) {
        _expenseFilter.value = transform(_expenseFilter.value)
    }

    fun selectExpensePreset(preset: FinanceDatePreset, customStart: String = "", customEnd: String = "") {
        val (s, e) = DairyFinanceValidation.resolveDateRange(preset, customStart, customEnd)
        _expenseFilter.value = _expenseFilter.value.copy(preset = preset, startDate = s, endDate = e)
    }

    fun saveExpense(editingId: Long?, input: ExpenseCreateUpdateInput, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = if (editingId == null) {
                financeRepository.createExpense(input)
            } else {
                financeRepository.updateExpense(editingId, input)
            }
            _isBusy.value = false
            when (res) {
                is FinanceResult.Success -> {
                    _snackbarRes.value = if (editingId == null) R.string.p14_msg_expense_saved else R.string.p14_msg_expense_updated
                    refreshReport()
                    onSuccess()
                }
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    fun markExpensePaid(expenseId: Long, paymentMode: PaymentMode) {
        viewModelScope.launch {
            when (val res = financeRepository.markExpensePaid(expenseId, paymentMode)) {
                is FinanceResult.Success -> {
                    _snackbarRes.value = R.string.p14_msg_expense_paid
                    refreshReport()
                }
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    fun softDeleteExpense(expenseId: Long, reason: String? = null) {
        viewModelScope.launch {
            when (val res = financeRepository.softDeleteExpense(expenseId, reason)) {
                is FinanceResult.Success -> {
                    _snackbarRes.value = R.string.p14_msg_expense_deleted
                    refreshReport()
                }
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    fun restoreExpense(expenseId: Long) {
        viewModelScope.launch {
            when (val res = financeRepository.restoreExpense(expenseId)) {
                is FinanceResult.Success -> {
                    _snackbarRes.value = R.string.p14_msg_expense_restored
                    refreshReport()
                }
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    // --- Custom Category Actions ---

    fun saveCustomCategory(name: String, desc: String?, onSuccess: () -> Unit) {
        viewModelScope.launch {
            when (val res = financeRepository.saveCustomCategory(name, desc)) {
                is FinanceResult.Success -> {
                    _snackbarRes.value = R.string.p14_msg_cat_saved
                    onSuccess()
                }
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    fun deactivateCustomCategory(categoryId: Long) {
        viewModelScope.launch {
            when (val res = financeRepository.deactivateCustomCategory(categoryId)) {
                is FinanceResult.Success -> _snackbarRes.value = R.string.p14_msg_cat_deactivated
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    // --- Income Actions ---

    fun updateIncomeFilter(transform: (IncomeFilterUiState) -> IncomeFilterUiState) {
        _incomeFilter.value = transform(_incomeFilter.value)
        refreshIntegratedIncomes()
    }

    fun selectIncomePreset(preset: FinanceDatePreset, customStart: String = "", customEnd: String = "") {
        val (s, e) = DairyFinanceValidation.resolveDateRange(preset, customStart, customEnd)
        _incomeFilter.value = _incomeFilter.value.copy(preset = preset, startDate = s, endDate = e)
        refreshIntegratedIncomes()
    }

    fun refreshIntegratedIncomes() {
        viewModelScope.launch {
            val f = _incomeFilter.value
            val res = financeRepository.getIntegratedIncomeLedger(f.startDate, f.endDate)
            if (res is FinanceResult.Success) {
                val q = f.searchQuery.trim().lowercase()
                _integratedIncomeLines.value = res.data.filter { line ->
                    (f.category == null || line.category == f.category) &&
                        (f.paymentMode == null || line.paymentMode == f.paymentMode) &&
                        (q.isEmpty() ||
                            line.title.lowercase().contains(q) ||
                            line.recordNumber.lowercase().contains(q) ||
                            line.partyName.orEmpty().lowercase().contains(q))
                }
            }
        }
    }

    fun saveIncome(editingId: Long?, input: IncomeCreateUpdateInput, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = if (editingId == null) {
                financeRepository.createIncome(input)
            } else {
                financeRepository.updateIncome(editingId, input)
            }
            _isBusy.value = false
            when (res) {
                is FinanceResult.Success -> {
                    _snackbarRes.value = if (editingId == null) R.string.p14_msg_income_saved else R.string.p14_msg_income_updated
                    refreshIntegratedIncomes()
                    refreshReport()
                    onSuccess()
                }
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    fun softDeleteIncome(incomeId: Long, reason: String? = null) {
        viewModelScope.launch {
            when (val res = financeRepository.softDeleteIncome(incomeId, reason)) {
                is FinanceResult.Success -> {
                    _snackbarRes.value = R.string.p14_msg_income_deleted
                    refreshIntegratedIncomes()
                    refreshReport()
                }
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    fun restoreIncome(incomeId: Long) {
        viewModelScope.launch {
            when (val res = financeRepository.restoreIncome(incomeId)) {
                is FinanceResult.Success -> {
                    _snackbarRes.value = R.string.p14_msg_income_restored
                    refreshIntegratedIncomes()
                    refreshReport()
                }
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    fun reverseIncome(incomeId: Long, reason: String? = null) {
        viewModelScope.launch {
            when (val res = financeRepository.reverseIncome(incomeId, reason)) {
                is FinanceResult.Success -> {
                    _snackbarRes.value = R.string.p14_msg_income_reversed
                    refreshIntegratedIncomes()
                    refreshReport()
                }
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    // --- Profit & Loss ---

    fun selectProfitLossMode(mode: ProfitLossPeriodMode, customStart: String = "", customEnd: String = "") {
        val (s, e) = when (mode) {
            ProfitLossPeriodMode.DAILY -> DairyFinanceValidation.resolveDateRange(FinanceDatePreset.TODAY)
            ProfitLossPeriodMode.MONTHLY -> DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_MONTH)
            ProfitLossPeriodMode.YEARLY -> DairyFinanceValidation.resolveDateRange(FinanceDatePreset.THIS_YEAR)
            ProfitLossPeriodMode.CUSTOM -> DairyFinanceValidation.resolveDateRange(
                FinanceDatePreset.CUSTOM,
                customStart.ifBlank { _plFilter.value.startDate },
                customEnd.ifBlank { _plFilter.value.endDate }
            )
        }
        _plFilter.value = ProfitLossFilterUiState(mode = mode, startDate = s, endDate = e)
    }

    // --- Reports & PDF / CSV Exports ---

    fun updateReportFilter(filter: FinanceReportFilter) {
        val resolved = if (filter.preset != FinanceDatePreset.CUSTOM) {
            val (s, e) = DairyFinanceValidation.resolveDateRange(filter.preset)
            filter.copy(startDate = s, endDate = e)
        } else filter
        _reportFilter.value = resolved
        refreshReport()
    }

    fun refreshReport() {
        viewModelScope.launch {
            val res = financeRepository.generateFinanceReport(_reportFilter.value, isMarathi.value)
            if (res is FinanceResult.Success) {
                _reportData.value = res.data
            }
        }
    }

    fun exportReportPdfAndCsv() {
        viewModelScope.launch {
            _isBusy.value = true
            val res = financeRepository.exportFinanceReportPdfAndCsv(_reportFilter.value, isMarathi.value)
            _isBusy.value = false
            when (res) {
                is FinanceResult.Success -> {
                    _exportedFiles.value = res.data
                    _snackbarRes.value = R.string.p14_msg_export_ready
                }
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    fun copyFileToUri(sourcePath: String, destinationUri: Uri) {
        val ctx = context ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val src = File(sourcePath)
                    if (!src.exists()) return@runCatching false
                    ctx.contentResolver.openOutputStream(destinationUri)?.use { out ->
                        FileInputStream(src).use { input -> input.copyTo(out) }
                        out.flush()
                    }
                    true
                }.getOrDefault(false)
            }
            if (ok) {
                _snackbarRes.value = R.string.p14_msg_file_saved
            } else {
                _snackbarRes.value = R.string.p14_err_database
            }
        }
    }

    // --- Admin Read-Only Financial Overview ---

    fun loadAdminOverview(
        startDate: String = _adminStartDate.value,
        endDate: String = _adminEndDate.value,
        dairyIdFilter: Long? = _adminSelectedDairyId.value
    ) {
        _adminStartDate.value = startDate
        _adminEndDate.value = endDate
        _adminSelectedDairyId.value = dairyIdFilter
        viewModelScope.launch {
            _isBusy.value = true
            val res = financeRepository.getAdminFinancialOverview(startDate, endDate, dairyIdFilter)
            _isBusy.value = false
            when (res) {
                is FinanceResult.Success -> _adminOverview.value = res.data
                is FinanceResult.Failure -> _snackbarRes.value = mapErrorRes(res.error)
            }
        }
    }

    private fun mapErrorRes(error: FinanceError): Int = when (error) {
        FinanceError.UNAUTHORIZED_ACCESS -> R.string.p14_err_unauthorized
        FinanceError.CROSS_TENANT_DENIED -> R.string.p14_err_cross_tenant
        FinanceError.VALIDATION_ERROR -> R.string.p14_err_validation
        FinanceError.DUPLICATE_ENTRY -> R.string.p14_err_duplicate
        FinanceError.DUPLICATE_CATEGORY -> R.string.p14_err_duplicate_cat
        FinanceError.NOT_FOUND, FinanceError.ALREADY_DELETED, FinanceError.NOT_DELETED, FinanceError.ALREADY_REVERSED -> R.string.p14_err_not_found
        FinanceError.DATABASE_ERROR -> R.string.p14_err_database
    }

    class Factory(
        private val financeRepository: DairyFinanceRepository,
        private val settingsRepository: SettingsRepository,
        private val context: Context? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DairyFinanceViewModel(financeRepository, settingsRepository, context) as T
        }
    }
}
