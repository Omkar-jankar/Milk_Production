package com.omkar.dairy.presentation.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.AnalyticsDashboardData
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.GeneratedReportCsv
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentStatusFilter
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.domain.model.ReportCsvResult
import com.omkar.dairy.domain.model.ReportDateFilterState
import com.omkar.dairy.domain.model.ReportDatePreset
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.repository.ReportRepository
import com.omkar.dairy.domain.repository.SecurityRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.domain.usecase.ReportCalculator
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModel(
    private val reportRepository: ReportRepository,
    private val settingsRepository: SettingsRepository,
    private val securityRepository: SecurityRepository? = null
) : ViewModel() {

    private val initialToday = DateTimeFormatterUtil.todayIsoDate()
    private val initialCal = Calendar.getInstance()
    private val initialRange = ReportCalculator.resolvePresetDateRange(
        preset = ReportDatePreset.LAST_30_DAYS,
        todayIso = initialToday
    )

    private val _filterState = MutableStateFlow(
        ReportDateFilterState(
            preset = ReportDatePreset.LAST_30_DAYS,
            startDate = initialRange.first,
            endDate = initialRange.second,
            selectedMonth = initialCal.get(Calendar.MONTH) + 1,
            selectedYear = initialCal.get(Calendar.YEAR)
        )
    )
    val filterState: StateFlow<ReportDateFilterState> = _filterState.asStateFlow()

    private val _dateErrorRes = MutableStateFlow<Int?>(null)
    val dateErrorRes: StateFlow<Int?> = _dateErrorRes.asStateFlow()

    private val _snackbarRes = MutableStateFlow<Int?>(null)
    val snackbarRes: StateFlow<Int?> = _snackbarRes.asStateFlow()

    private val _lastCsv = MutableStateFlow<GeneratedReportCsv?>(null)
    val lastCsv: StateFlow<GeneratedReportCsv?> = _lastCsv.asStateFlow()

    val activeLanguage: StateFlow<AppLanguage> = settingsRepository.observeSettings()
        .map { it.language }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppLanguage.MARATHI)

    val dashboardData: StateFlow<AnalyticsDashboardData?> = _filterState
        .flatMapLatest { filter ->
            reportRepository.observeAnalyticsDashboard(filter)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun verifyAccessOrAudit() {
        viewModelScope.launch {
            securityRepository?.assertRoleAuthorized(
                allowedRoles = setOf(SessionRole.OWNER, SessionRole.ADMIN),
                featureName = "ANALYTICS_DASHBOARD"
            )
        }
    }

    fun selectPreset(preset: ReportDatePreset) {
        val (s, e) = ReportCalculator.resolvePresetDateRange(preset)
        _dateErrorRes.value = null
        _filterState.update { it.copy(preset = preset, startDate = s, endDate = e) }
    }

    fun applyCustomRange(startIso: String, endIso: String): Boolean {
        val err = ReportCalculator.validateDateRange(startIso, endIso)
        if (err != null) {
            _dateErrorRes.value = err.toStringRes()
            return false
        }
        _dateErrorRes.value = null
        _filterState.update {
            it.copy(preset = ReportDatePreset.CUSTOM, startDate = startIso.trim(), endDate = endIso.trim())
        }
        return true
    }

    fun selectDairy(dairyId: Long?) {
        _filterState.update { it.copy(selectedDairyId = dairyId) }
    }

    fun selectMilkType(milkType: MilkType?) {
        _filterState.update { it.copy(milkTypeFilter = milkType) }
    }

    fun selectSession(session: CollectionSession?) {
        _filterState.update { it.copy(sessionFilter = session) }
    }

    fun selectPaymentStatus(status: PaymentStatusFilter) {
        _filterState.update { it.copy(paymentStatusFilter = status) }
    }

    fun exportCsv(category: ReportCategory, onReady: (GeneratedReportCsv) -> Unit = {}) {
        val f = _filterState.value
        val lang = activeLanguage.value
        viewModelScope.launch {
            when (
                val res = reportRepository.generateCsvReport(
                    category = category,
                    filter = f,
                    dailyStart = f.startDate,
                    dailyEnd = f.endDate,
                    language = lang
                )
            ) {
                is ReportCsvResult.Success -> {
                    _lastCsv.value = res.csv
                    _snackbarRes.value = R.string.p15_msg_csv_exported
                    onReady(res.csv)
                }
                is ReportCsvResult.Failure -> Unit
            }
        }
    }

    fun saveLastCsvToUri(uriString: String) {
        val csv = _lastCsv.value ?: return
        viewModelScope.launch {
            val ok = reportRepository.saveReportCsvToUri(
                sourceFilePath = csv.file.absolutePath,
                targetUriString = uriString,
                category = csv.reportCategory,
                dateRangeLabel = csv.dateRangeLabel
            )
            _snackbarRes.value = if (ok) R.string.p15_msg_csv_exported else R.string.p7_err_pdf_save
        }
    }

    fun consumeSnackbar() {
        _snackbarRes.value = null
    }

    class Factory(
        private val reportRepository: ReportRepository,
        private val settingsRepository: SettingsRepository,
        private val securityRepository: SecurityRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AnalyticsViewModel(reportRepository, settingsRepository, securityRepository) as T
        }
    }
}
