package com.omkar.dairy.presentation.reports

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.data.receipt.PdfGenerator
import com.omkar.dairy.domain.model.AdvanceReportData
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.CustomerWiseReportData
import com.omkar.dairy.domain.model.DailyMilkReportData
import com.omkar.dairy.domain.model.DairyPerformanceReportData
import com.omkar.dairy.domain.model.FatSnfAnalysisReportData
import com.omkar.dairy.domain.model.FeedCustomerLedgerReportData
import com.omkar.dairy.domain.model.FeedSalesStockReportData
import com.omkar.dairy.domain.model.FinancialSummaryReportData
import com.omkar.dairy.domain.model.GeneratedReportCsv
import com.omkar.dairy.domain.model.GeneratedReportPdf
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
import com.omkar.dairy.domain.model.ReportDateError
import com.omkar.dairy.domain.model.ReportDateFilterState
import com.omkar.dairy.domain.model.ReportDatePreset
import com.omkar.dairy.domain.model.ReportPdfResult
import com.omkar.dairy.domain.model.SessionReportData
import com.omkar.dairy.domain.model.YearlyReportData
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.repository.ReportRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.domain.usecase.ReportCalculator
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

data class ReportPdfPreviewUiState(
    val isGenerating: Boolean = false,
    val isRendering: Boolean = false,
    val pdf: GeneratedReportPdf? = null,
    val pageBitmaps: List<Bitmap> = emptyList(),
    val errorText: String? = null
)

data class ReportCsvUiState(
    val isGenerating: Boolean = false,
    val csv: GeneratedReportCsv? = null,
    val errorText: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class ReportViewModel(
    private val reportRepository: ReportRepository,
    private val customerRepository: CustomerRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val initialToday = DateTimeFormatterUtil.todayIsoDate()
    private val initialCal = Calendar.getInstance()
    private val initialMonthRange = ReportCalculator.resolvePresetDateRange(
        preset = ReportDatePreset.THIS_MONTH,
        todayIso = initialToday
    )

    private val _filterState = MutableStateFlow(
        ReportDateFilterState(
            preset = ReportDatePreset.THIS_MONTH,
            startDate = initialMonthRange.first,
            endDate = initialMonthRange.second,
            selectedMonth = initialCal.get(Calendar.MONTH) + 1,
            selectedYear = initialCal.get(Calendar.YEAR),
            selectedCustomerId = null
        )
    )
    val filterState: StateFlow<ReportDateFilterState> = _filterState.asStateFlow()

    private val _dailyPresetState = MutableStateFlow(
        ReportDatePreset.TODAY to (initialToday to initialToday)
    )
    val dailyFilterDates: StateFlow<Pair<ReportDatePreset, Pair<String, String>>> = _dailyPresetState.asStateFlow()

    private val _dateErrorRes = MutableStateFlow<Int?>(null)
    val dateErrorRes: StateFlow<Int?> = _dateErrorRes.asStateFlow()

    private val _snackbarRes = MutableStateFlow<Int?>(null)
    val snackbarRes: StateFlow<Int?> = _snackbarRes.asStateFlow()

    private val _pdfPreviewState = MutableStateFlow(ReportPdfPreviewUiState())
    val pdfPreviewState: StateFlow<ReportPdfPreviewUiState> = _pdfPreviewState.asStateFlow()

    private val _csvExportState = MutableStateFlow(ReportCsvUiState())
    val csvExportState: StateFlow<ReportCsvUiState> = _csvExportState.asStateFlow()

    val activeLanguage: StateFlow<AppLanguage> = settingsRepository.observeSettings()
        .map { it.language }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppLanguage.MARATHI)

    val allCustomers: StateFlow<List<Customer>> = customerRepository
        .observeCustomers(CustomerFilterQuery(limit = 10_000))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentAudits: StateFlow<List<ReportAuditLog>> = reportRepository.observeRecentReportAudits(40)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val dailyReport: StateFlow<DailyMilkReportData?> = _dailyPresetState
        .flatMapLatest { (_, range) ->
            reportRepository.observeDailyReport(range.first, range.second)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val monthlyReport: StateFlow<MonthlyReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeMonthlyReport(state.selectedMonth, state.selectedYear)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val yearlyReport: StateFlow<YearlyReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeYearlyReport(state.selectedYear)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val customerWiseReport: StateFlow<CustomerWiseReportData?> = _filterState
        .flatMapLatest { state ->
            val custId = state.selectedCustomerId ?: return@flatMapLatest flowOf(null)
            reportRepository.observeCustomerWiseReport(custId, state.startDate, state.endDate)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val cowMilkReport: StateFlow<MilkTypeReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeMilkTypeReport(MilkType.COW, state.startDate, state.endDate)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val buffaloMilkReport: StateFlow<MilkTypeReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeMilkTypeReport(MilkType.BUFFALO, state.startDate, state.endDate)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val morningReport: StateFlow<SessionReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeSessionReport(CollectionSession.MORNING, state.startDate, state.endDate)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val eveningReport: StateFlow<SessionReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeSessionReport(CollectionSession.EVENING, state.startDate, state.endDate)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val paymentReport: StateFlow<PaymentReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observePaymentReport(state.startDate, state.endDate)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val advanceReport: StateFlow<AdvanceReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeAdvanceReport(state.startDate, state.endDate)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val outstandingReport: StateFlow<OutstandingReportData?> = reportRepository.observeOutstandingReport()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val financialSummaryReport: StateFlow<FinancialSummaryReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeFinancialSummary(state.startDate, state.endDate)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // Phase 15 Advanced Report Flows
    val fatSnfReport: StateFlow<FatSnfAnalysisReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeFatSnfAnalysisReport(
                startDate = state.startDate,
                endDate = state.endDate,
                milkTypeFilter = state.milkTypeFilter,
                sessionFilter = state.sessionFilter,
                dairyIdFilter = state.selectedDairyId
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val feedSalesStockReport: StateFlow<FeedSalesStockReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeFeedSalesStockReport(
                startDate = state.startDate,
                endDate = state.endDate,
                dairyIdFilter = state.selectedDairyId
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val feedCustomerLedgerReport: StateFlow<FeedCustomerLedgerReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeFeedCustomerLedgerReport(
                startDate = state.startDate,
                endDate = state.endDate,
                dairyIdFilter = state.selectedDairyId
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val dairyPerformanceReport: StateFlow<DairyPerformanceReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observeDairyPerformanceReport(
                startDate = state.startDate,
                endDate = state.endDate,
                dairyIdFilter = state.selectedDairyId
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val periodComparisonReport: StateFlow<PeriodComparisonReportData?> = _filterState
        .flatMapLatest { state ->
            reportRepository.observePeriodComparisonReport(
                selectedMonth = state.selectedMonth,
                selectedYear = state.selectedYear,
                dairyIdFilter = state.selectedDairyId
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun selectDailyPreset(preset: ReportDatePreset) {
        val (s, e) = ReportCalculator.resolvePresetDateRange(preset)
        _dailyPresetState.value = preset to (s to e)
        _dateErrorRes.value = null
    }

    fun applyDailyCustomRange(startIso: String, endIso: String): Boolean {
        val err = ReportCalculator.validateDateRange(startIso, endIso)
        if (err != null) {
            _dateErrorRes.value = err.toStringRes()
            return false
        }
        _dateErrorRes.value = null
        _dailyPresetState.value = ReportDatePreset.CUSTOM to (startIso.trim() to endIso.trim())
        return true
    }

    fun selectRangePreset(preset: ReportDatePreset) {
        val (s, e) = ReportCalculator.resolvePresetDateRange(preset)
        _dateErrorRes.value = null
        _filterState.update {
            it.copy(
                preset = preset,
                startDate = s,
                endDate = e
            )
        }
    }

    fun applyCustomRange(startIso: String, endIso: String): Boolean {
        val err = ReportCalculator.validateDateRange(startIso, endIso)
        if (err != null) {
            _dateErrorRes.value = err.toStringRes()
            return false
        }
        _dateErrorRes.value = null
        _filterState.update {
            it.copy(
                preset = ReportDatePreset.CUSTOM,
                startDate = startIso.trim(),
                endDate = endIso.trim()
            )
        }
        return true
    }

    fun selectMonthYear(month: Int, year: Int) {
        _filterState.update {
            it.copy(
                selectedMonth = month.coerceIn(1, 12),
                selectedYear = year.coerceIn(2000, 2100)
            )
        }
    }

    fun selectYear(year: Int) {
        _filterState.update {
            it.copy(selectedYear = year.coerceIn(2000, 2100))
        }
    }

    fun selectCustomer(customerId: Long?) {
        _filterState.update { it.copy(selectedCustomerId = customerId) }
    }

    fun selectMilkTypeFilter(milkType: MilkType?) {
        _filterState.update { it.copy(milkTypeFilter = milkType) }
    }

    fun selectSessionFilter(session: CollectionSession?) {
        _filterState.update { it.copy(sessionFilter = session) }
    }

    fun selectPaymentStatusFilter(status: PaymentStatusFilter) {
        _filterState.update { it.copy(paymentStatusFilter = status) }
    }

    fun selectDairyFilter(dairyId: Long?) {
        _filterState.update { it.copy(selectedDairyId = dairyId) }
    }

    fun consumeDateError() {
        _dateErrorRes.value = null
    }

    fun consumeSnackbar() {
        _snackbarRes.value = null
    }

    fun consumeCsvState() {
        _csvExportState.value = ReportCsvUiState()
    }

    fun applyFilterAndExportPdf(
        category: ReportCategory,
        filter: ReportDateFilterState,
        onReady: () -> Unit
    ) {
        _filterState.value = filter
        _dailyPresetState.value = filter.preset to (filter.startDate to filter.endDate)
        exportReportPdf(category, onReady)
    }

    fun exportReportPdf(category: ReportCategory, onReady: () -> Unit) {
        val lang = activeLanguage.value
        val filter = _filterState.value
        val dailyRange = _dailyPresetState.value.second

        viewModelScope.launch {
            _pdfPreviewState.value = ReportPdfPreviewUiState(isGenerating = true)
            val result = reportRepository.generateCategoryReportPdf(
                category = category,
                filter = filter,
                dailyStart = dailyRange.first,
                dailyEnd = dailyRange.second,
                language = lang
            )

            when (result) {
                is ReportPdfResult.Success -> {
                    _pdfPreviewState.value = ReportPdfPreviewUiState(
                        isGenerating = false,
                        isRendering = true,
                        pdf = result.pdf
                    )
                    onReady()
                    val bitmaps = withContext(Dispatchers.IO) {
                        PdfGenerator.renderPdfPagesToBitmaps(result.pdf.file)
                    }
                    _pdfPreviewState.update { it.copy(isRendering = false, pageBitmaps = bitmaps) }
                }

                is ReportPdfResult.Failure -> {
                    _pdfPreviewState.value = ReportPdfPreviewUiState(
                        isGenerating = false,
                        errorText = result.reason
                    )
                }
            }
        }
    }

    fun exportReportCsv(category: ReportCategory, onReady: (GeneratedReportCsv) -> Unit = {}) {
        val lang = activeLanguage.value
        val filter = _filterState.value
        val dailyRange = _dailyPresetState.value.second

        viewModelScope.launch {
            _csvExportState.value = ReportCsvUiState(isGenerating = true)
            when (
                val result = reportRepository.generateCsvReport(
                    category = category,
                    filter = filter,
                    dailyStart = dailyRange.first,
                    dailyEnd = dailyRange.second,
                    language = lang
                )
            ) {
                is ReportCsvResult.Success -> {
                    _csvExportState.value = ReportCsvUiState(isGenerating = false, csv = result.csv)
                    _snackbarRes.value = R.string.p15_msg_csv_exported
                    onReady(result.csv)
                }
                is ReportCsvResult.Failure -> {
                    _csvExportState.value = ReportCsvUiState(isGenerating = false, errorText = result.reason)
                }
            }
        }
    }

    fun saveActiveReportPdfToUri(uriString: String) {
        val activePdf = _pdfPreviewState.value.pdf ?: return
        viewModelScope.launch {
            val ok = reportRepository.saveReportPdfToUri(
                sourceFilePath = activePdf.file.absolutePath,
                targetUriString = uriString,
                category = activePdf.reportCategory,
                dateRangeLabel = activePdf.dateRangeLabel
            )
            _snackbarRes.value = if (ok) R.string.p7_msg_pdf_saved else R.string.p7_err_pdf_save
        }
    }

    fun saveActiveCsvToUri(uriString: String) {
        val activeCsv = _csvExportState.value.csv ?: return
        viewModelScope.launch {
            val ok = reportRepository.saveReportCsvToUri(
                sourceFilePath = activeCsv.file.absolutePath,
                targetUriString = uriString,
                category = activeCsv.reportCategory,
                dateRangeLabel = activeCsv.dateRangeLabel
            )
            _snackbarRes.value = if (ok) R.string.p15_msg_csv_exported else R.string.p7_err_pdf_save
        }
    }

    fun logReportShareOrPrint(action: String) {
        val activePdf = _pdfPreviewState.value.pdf ?: return
        viewModelScope.launch {
            reportRepository.logReportAction(
                category = activePdf.reportCategory,
                action = action,
                dateRangeSummary = activePdf.dateRangeLabel,
                fileName = activePdf.fileName
            )
        }
    }

    fun logCsvShare(category: ReportCategory, csv: GeneratedReportCsv) {
        viewModelScope.launch {
            reportRepository.logReportAction(
                category = category,
                action = "REPORT_CSV_SHARED",
                dateRangeSummary = csv.dateRangeLabel,
                fileName = csv.fileName
            )
        }
    }

    class Factory(
        private val reportRepository: ReportRepository,
        private val customerRepository: CustomerRepository,
        private val settingsRepository: SettingsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ReportViewModel(reportRepository, customerRepository, settingsRepository) as T
        }
    }
}

@StringRes
fun ReportDateError.toStringRes(): Int = when (this) {
    ReportDateError.INVALID_START_DATE -> R.string.p7_err_invalid_start_date
    ReportDateError.INVALID_END_DATE -> R.string.p7_err_invalid_end_date
    ReportDateError.START_AFTER_END -> R.string.p7_err_start_after_end
}
