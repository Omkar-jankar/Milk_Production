package com.omkar.dairy.presentation.rates

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PendingCollectionEvaluation
import com.omkar.dairy.domain.model.RateAdjustmentDirection
import com.omkar.dairy.domain.model.RateAdjustmentType
import com.omkar.dairy.domain.model.RateAuditLog
import com.omkar.dairy.domain.model.RateChart
import com.omkar.dairy.domain.model.RateChartStatus
import com.omkar.dairy.domain.model.RateChartSummary
import com.omkar.dairy.domain.model.RateEntry
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateError
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.RecalculationPreviewItem
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.domain.repository.RateRepository
import com.omkar.dairy.domain.usecase.RateValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal

data class RateChartDetailUiState(
    val chart: RateChart? = null,
    val entries: List<RateEntry> = emptyList(),
    val audits: List<RateAuditLog> = emptyList(),
    val isLoading: Boolean = true
)

data class RateChartTypeOverviewUiState(
    val milkType: MilkType = MilkType.COW,
    val charts: List<RateChartSummary> = emptyList(),
    val selectedChartId: Long? = null,
    val selectedChart: RateChart? = null,
    val selectedEntries: List<RateEntry> = emptyList(),
    val searchQuery: String = "",
    val isLoading: Boolean = true
)

data class RateEntryFormSnapshot(
    val mode: RateEntryMode,
    val fatText: String,
    val snfText: String,
    val fatMinText: String,
    val fatMaxText: String,
    val snfMinText: String,
    val snfMaxText: String,
    val rateText: String,
    val effectiveFromIso: String,
    val remarks: String,
    val status: RateEntryStatus
)

data class RateEntryFormUiState(
    val rateChartId: Long = 0L,
    val editingEntryId: Long? = null,
    val chartName: String = "",
    val chartVersion: Int = 1,
    val milkType: MilkType = MilkType.COW,
    val entryMode: RateEntryMode = RateEntryMode.EXACT,
    val fatText: String = "",
    val snfText: String = "",
    val fatMinText: String = "",
    val fatMaxText: String = "",
    val snfMinText: String = "",
    val snfMaxText: String = "",
    val rateText: String = "",
    val effectiveFromIso: String = DateTimeFormatterUtil.todayIsoDate(),
    val remarks: String = "",
    val status: RateEntryStatus = RateEntryStatus.ACTIVE,
    @StringRes val fatError: Int? = null,
    @StringRes val snfError: Int? = null,
    @StringRes val rateError: Int? = null,
    @StringRes val dateError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val showDiscardDialog: Boolean = false,
    val savedSuccess: Boolean = false,
    val initialSnapshot: RateEntryFormSnapshot? = null
) {
    val isEditMode: Boolean get() = editingEntryId != null

    val hasUnsavedChanges: Boolean
        get() {
            val snap = initialSnapshot ?: return fatText.isNotBlank() ||
                snfText.isNotBlank() ||
                fatMinText.isNotBlank() ||
                fatMaxText.isNotBlank() ||
                snfMinText.isNotBlank() ||
                snfMaxText.isNotBlank() ||
                rateText.isNotBlank() ||
                remarks.isNotBlank()
            return snap != RateEntryFormSnapshot(
                mode = entryMode,
                fatText = fatText,
                snfText = snfText,
                fatMinText = fatMinText,
                fatMaxText = fatMaxText,
                snfMinText = snfMinText,
                snfMaxText = snfMaxText,
                rateText = rateText,
                effectiveFromIso = effectiveFromIso,
                remarks = remarks,
                status = status
            )
        }
}

data class RatePreviewUiState(
    val milkType: MilkType = MilkType.COW,
    val dateIso: String = DateTimeFormatterUtil.todayIsoDate(),
    val fatText: String = "",
    val snfText: String = "",
    val litersText: String = "",
    val lookupResult: RateLookupResult = RateLookupResult.Pending(RatePendingReason.UNCONFIGURED),
    val calculatedTotalAmount: BigDecimal? = null,
    val activeChartForDate: RateChart? = null,
    val activeChartEntries: List<RateEntry> = emptyList(),
    val hasInputQuery: Boolean = false
)

data class PendingRatesUiState(
    val items: List<PendingCollectionEvaluation> = emptyList(),
    val selectedIds: Set<Long> = emptySet(),
    val previewItems: List<RecalculationPreviewItem>? = null,
    val isProcessing: Boolean = false,
    @StringRes val errorMessageRes: Int? = null
)

data class RateActionUiState(
    val isSubmitting: Boolean = false,
    @StringRes val errorMessageRes: Int? = null,
    @StringRes val snackbarMessageRes: Int? = null,
    val snackbarFormatArg: Int? = null,
    val createdChartId: Long? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class RateViewModel(
    private val rateRepository: RateRepository
) : ViewModel() {

    val allChartSummaries: StateFlow<List<RateChartSummary>> = rateRepository
        .observeChartSummaries()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val pendingCount: StateFlow<Int> = rateRepository
        .observePendingCollectionsCount()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = 0
        )

    private val _historyMilkFilter = MutableStateFlow<MilkType?>(null)
    val historyMilkFilter: StateFlow<MilkType?> = _historyMilkFilter.asStateFlow()

    val recentAudits: StateFlow<List<RateAuditLog>> = _historyMilkFilter
        .flatMapLatest { filter ->
            rateRepository.observeRecentAudits(milkType = filter, limit = 150)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    // Per Milk-Type Chart Browser state
    private val _activeTypeFilter = MutableStateFlow(MilkType.COW)
    private val _selectedChartIdByType = MutableStateFlow<Map<MilkType, Long>>(emptyMap())
    private val _typeSearchQuery = MutableStateFlow("")

    val chartTypeUiState: StateFlow<RateChartTypeOverviewUiState> = combine(
        _activeTypeFilter,
        allChartSummaries,
        _selectedChartIdByType,
        _typeSearchQuery
    ) { milkType, allCharts, selectedMap, query ->
        val filteredCharts = allCharts.filter { it.chart.milkType == milkType }
        val explicitId = selectedMap[milkType]
        val resolvedChartSummary = filteredCharts.firstOrNull { it.chart.rateChartId == explicitId }
            ?: filteredCharts.firstOrNull { it.chart.status == RateChartStatus.ACTIVE }
            ?: filteredCharts.firstOrNull()
        Triple(milkType, filteredCharts, resolvedChartSummary?.chart)
    }.flatMapLatest { (milkType, charts, selectedChart) ->
        val entriesFlow: Flow<List<RateEntry>> = if (selectedChart != null) {
            rateRepository.observeEntriesForChart(selectedChart.rateChartId)
        } else {
            MutableStateFlow(emptyList())
        }
        combine(entriesFlow, _typeSearchQuery) { entries, query ->
            val cleanQ = query.trim()
            val matchingEntries = if (cleanQ.isEmpty()) {
                entries
            } else {
                entries.filter { entry ->
                    entry.ratePerLiter.toPlainString().contains(cleanQ, ignoreCase = true) ||
                        (entry.fatValue?.toPlainString()?.contains(cleanQ, ignoreCase = true) == true) ||
                        (entry.snfValue?.toPlainString()?.contains(cleanQ, ignoreCase = true) == true) ||
                        (entry.fatMin?.toPlainString()?.contains(cleanQ, ignoreCase = true) == true) ||
                        (entry.fatMax?.toPlainString()?.contains(cleanQ, ignoreCase = true) == true) ||
                        (entry.snfMin?.toPlainString()?.contains(cleanQ, ignoreCase = true) == true) ||
                        (entry.snfMax?.toPlainString()?.contains(cleanQ, ignoreCase = true) == true)
                }
            }
            RateChartTypeOverviewUiState(
                milkType = milkType,
                charts = charts,
                selectedChartId = selectedChart?.rateChartId,
                selectedChart = selectedChart,
                selectedEntries = matchingEntries,
                searchQuery = query,
                isLoading = false
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RateChartTypeOverviewUiState()
    )

    // Entry Form state
    private val _entryFormState = MutableStateFlow(RateEntryFormUiState())
    val entryFormState: StateFlow<RateEntryFormUiState> = _entryFormState.asStateFlow()

    // Preview screen state
    private val _previewInput = MutableStateFlow(RatePreviewUiState())
    val previewUiState: StateFlow<RatePreviewUiState> = _previewInput
        .flatMapLatest { input ->
            allChartSummaries.map { summaries ->
                val matchingActiveCharts = summaries
                    .map { it.chart }
                    .filter {
                        it.milkType == input.milkType &&
                            it.status == RateChartStatus.ACTIVE &&
                            it.effectiveFrom <= input.dateIso &&
                            (it.effectiveTo == null || it.effectiveTo >= input.dateIso)
                    }
                Pair(input, matchingActiveCharts.firstOrNull())
            }.flatMapLatest { (input, activeChart) ->
                val entriesFlow = if (activeChart != null) {
                    rateRepository.observeEntriesForChart(activeChart.rateChartId)
                } else {
                    MutableStateFlow(emptyList())
                }
                entriesFlow.map { chartEntries ->
                    val fat = RateValidation.parseDecimal(input.fatText)?.toDouble()
                    val snf = RateValidation.parseDecimal(input.snfText)?.toDouble()
                    val liters = RateValidation.parseDecimal(input.litersText)?.toDouble()
                    val hasQuery = fat != null && snf != null && fat >= 0.0 && snf >= 0.0
                    val lookup = if (hasQuery) {
                        rateRepository.previewLookup(
                            milkType = input.milkType,
                            collectionDate = input.dateIso,
                            fat = fat!!,
                            snf = snf!!
                        )
                    } else {
                        RateLookupResult.Pending(
                            if (activeChart == null) {
                                RatePendingReason.NO_ACTIVE_CHART_FOR_DATE
                            } else {
                                RatePendingReason.UNCONFIGURED
                            }
                        )
                    }
                    val total = when (lookup) {
                        is RateLookupResult.Calculated -> {
                            if (liters != null && liters > 0.0) {
                                CollectionMoneyCalculator.calculateTotal(liters, lookup.ratePerLiter)
                            } else null
                        }
                        is RateLookupResult.Pending -> null
                    }
                    input.copy(
                        lookupResult = lookup,
                        calculatedTotalAmount = total,
                        activeChartForDate = activeChart,
                        activeChartEntries = chartEntries.filter { it.status == RateEntryStatus.ACTIVE },
                        hasInputQuery = hasQuery
                    )
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = RatePreviewUiState()
        )

    // Pending Rates state
    private val _pendingSelectedIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _recalcPreviewItems = MutableStateFlow<List<RecalculationPreviewItem>?>(null)
    private val _pendingProcessing = MutableStateFlow(false)
    private val _pendingError = MutableStateFlow<Int?>(null)

    val pendingRatesUiState: StateFlow<PendingRatesUiState> = combine(
        rateRepository.observePendingEvaluations(),
        _pendingSelectedIds,
        _recalcPreviewItems,
        _pendingProcessing,
        _pendingError
    ) { items, selectedIds, preview, processing, error ->
        val validEligibleIds = items.filter { it.isRecalculable }.map { it.collection.collectionId }.toSet()
        PendingRatesUiState(
            items = items,
            selectedIds = selectedIds.intersect(validEligibleIds),
            previewItems = preview,
            isProcessing = processing,
            errorMessageRes = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = PendingRatesUiState()
    )

    private val _actionState = MutableStateFlow(RateActionUiState())
    val actionState: StateFlow<RateActionUiState> = _actionState.asStateFlow()

    // --- Chart Type Navigation & Selection ---

    fun setBrowserMilkType(milkType: MilkType) {
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) return
        _activeTypeFilter.value = milkType
        _typeSearchQuery.value = ""
    }

    fun selectChart(milkType: MilkType, rateChartId: Long) {
        _selectedChartIdByType.update { it + (milkType to rateChartId) }
    }

    fun onTypeSearchChanged(query: String) {
        _typeSearchQuery.value = query
    }

    fun setHistoryMilkFilter(milkType: MilkType?) {
        _historyMilkFilter.value = milkType
    }

    // --- Chart Lifecycle Actions ---

    fun createRateChart(
        chartName: String,
        milkType: MilkType,
        effectiveFrom: String,
        effectiveTo: String?,
        remarks: String?
    ) {
        if (_actionState.value.isSubmitting) return
        viewModelScope.launch {
            _actionState.update { it.copy(isSubmitting = true, errorMessageRes = null) }
            when (val res = rateRepository.createRateChart(chartName, milkType, effectiveFrom, effectiveTo, remarks)) {
                is RateResult.Success -> {
                    _selectedChartIdByType.update { it + (milkType to res.data.rateChartId) }
                    _actionState.update {
                        it.copy(
                            isSubmitting = false,
                            snackbarMessageRes = R.string.msg_rate_chart_created,
                            createdChartId = res.data.rateChartId
                        )
                    }
                }
                is RateResult.Failure -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, errorMessageRes = mapRateError(res.error))
                    }
                }
            }
        }
    }

    fun updateDraftChartDetails(
        rateChartId: Long,
        chartName: String,
        effectiveFrom: String,
        effectiveTo: String?,
        remarks: String?
    ) {
        if (_actionState.value.isSubmitting) return
        viewModelScope.launch {
            _actionState.update { it.copy(isSubmitting = true, errorMessageRes = null) }
            when (val res = rateRepository.updateDraftChartDetails(rateChartId, chartName, effectiveFrom, effectiveTo, remarks)) {
                is RateResult.Success -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, snackbarMessageRes = R.string.msg_rate_chart_updated)
                    }
                }
                is RateResult.Failure -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, errorMessageRes = mapRateError(res.error))
                    }
                }
            }
        }
    }

    fun createNewChartVersion(
        sourceChartId: Long,
        newEffectiveFrom: String,
        newChartName: String?,
        remarks: String?
    ) {
        if (_actionState.value.isSubmitting) return
        viewModelScope.launch {
            _actionState.update { it.copy(isSubmitting = true, errorMessageRes = null) }
            when (val res = rateRepository.createNewChartVersion(sourceChartId, newEffectiveFrom, newChartName, remarks)) {
                is RateResult.Success -> {
                    _selectedChartIdByType.update { it + (res.data.milkType to res.data.rateChartId) }
                    _actionState.update {
                        it.copy(
                            isSubmitting = false,
                            snackbarMessageRes = R.string.msg_rate_version_created,
                            createdChartId = res.data.rateChartId
                        )
                    }
                }
                is RateResult.Failure -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, errorMessageRes = mapRateError(res.error))
                    }
                }
            }
        }
    }

    fun activateRateChart(rateChartId: Long) {
        if (_actionState.value.isSubmitting) return
        viewModelScope.launch {
            _actionState.update { it.copy(isSubmitting = true, errorMessageRes = null) }
            when (val res = rateRepository.activateRateChart(rateChartId)) {
                is RateResult.Success -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, snackbarMessageRes = R.string.msg_rate_chart_activated)
                    }
                }
                is RateResult.Failure -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, errorMessageRes = mapRateError(res.error))
                    }
                }
            }
        }
    }

    fun deactivateRateChart(rateChartId: Long) {
        if (_actionState.value.isSubmitting) return
        viewModelScope.launch {
            _actionState.update { it.copy(isSubmitting = true, errorMessageRes = null) }
            when (val res = rateRepository.deactivateRateChart(rateChartId)) {
                is RateResult.Success -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, snackbarMessageRes = R.string.msg_rate_chart_deactivated)
                    }
                }
                is RateResult.Failure -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, errorMessageRes = mapRateError(res.error))
                    }
                }
            }
        }
    }

    fun softDeleteUnusedChart(rateChartId: Long, reason: String) {
        if (_actionState.value.isSubmitting) return
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            _actionState.update { it.copy(errorMessageRes = R.string.p9_dialog_reason_required) }
            return
        }
        viewModelScope.launch {
            _actionState.update { it.copy(isSubmitting = true, errorMessageRes = null) }
            when (val res = rateRepository.softDeleteUnusedChart(rateChartId, cleanReason)) {
                is RateResult.Success -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, snackbarMessageRes = R.string.p9_msg_moved_to_bin)
                    }
                }
                is RateResult.Failure -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, errorMessageRes = mapRateError(res.error))
                    }
                }
            }
        }
    }

    fun consumeActionError() {
        _actionState.update { it.copy(errorMessageRes = null) }
    }

    fun consumeSnackbar() {
        _actionState.update { it.copy(snackbarMessageRes = null, snackbarFormatArg = null, createdChartId = null) }
    }

    // --- 2D Rate Matrix Actions ---

    fun saveMatrixCell(
        rateChartId: Long,
        fat: BigDecimal,
        snf: BigDecimal,
        rateRaw: String
    ) {
        if (_actionState.value.isSubmitting) return
        val parsedRate = RateValidation.parseDecimal(rateRaw)
        if (parsedRate == null) {
            _actionState.update { it.copy(errorMessageRes = R.string.err_rate_invalid_value) }
            return
        }
        if (parsedRate <= BigDecimal.ZERO) {
            _actionState.update { it.copy(errorMessageRes = R.string.err_rate_negative_or_zero) }
            return
        }
        viewModelScope.launch {
            _actionState.update { it.copy(isSubmitting = true, errorMessageRes = null) }
            when (val res = rateRepository.upsertMatrixCell(rateChartId, fat, snf, parsedRate)) {
                is RateResult.Success -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, snackbarMessageRes = R.string.msg_rate_entry_saved)
                    }
                }
                is RateResult.Failure -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, errorMessageRes = mapRateError(res.error))
                    }
                }
            }
        }
    }

    fun generateRateMatrix(
        rateChartId: Long,
        baseRateRaw: String,
        fatStartRaw: String,
        fatEndRaw: String,
        snfStartRaw: String,
        snfEndRaw: String,
        fatStepIncRaw: String,
        snfStepIncRaw: String
    ) {
        if (_actionState.value.isSubmitting) return
        val baseRate = RateValidation.parseDecimal(baseRateRaw)
        val fatStart = RateValidation.parseDecimal(fatStartRaw)
        val fatEnd = RateValidation.parseDecimal(fatEndRaw)
        val snfStart = RateValidation.parseDecimal(snfStartRaw)
        val snfEnd = RateValidation.parseDecimal(snfEndRaw)
        val fatStepInc = RateValidation.parseDecimal(fatStepIncRaw) ?: BigDecimal.ZERO
        val snfStepInc = RateValidation.parseDecimal(snfStepIncRaw) ?: BigDecimal.ZERO

        val validationErr = when {
            baseRate == null -> R.string.err_rate_invalid_value
            baseRate <= BigDecimal.ZERO -> R.string.err_rate_negative_or_zero
            fatStart == null || fatEnd == null -> R.string.err_rate_invalid_fat
            fatStart < BigDecimal.ZERO || fatEnd < BigDecimal.ZERO -> R.string.err_rate_negative_fat
            fatStart > fatEnd -> R.string.err_rate_invalid_fat_range
            snfStart == null || snfEnd == null -> R.string.err_rate_invalid_snf
            snfStart < BigDecimal.ZERO || snfEnd < BigDecimal.ZERO -> R.string.err_rate_negative_snf
            snfStart > snfEnd -> R.string.err_rate_invalid_snf_range
            else -> null
        }
        if (validationErr != null) {
            _actionState.update { it.copy(errorMessageRes = validationErr) }
            return
        }

        viewModelScope.launch {
            _actionState.update { it.copy(isSubmitting = true, errorMessageRes = null) }
            val res = rateRepository.generateRateMatrix(
                rateChartId = rateChartId,
                fatStart = fatStart!!,
                fatEnd = fatEnd!!,
                snfStart = snfStart!!,
                snfEnd = snfEnd!!,
                baseRate = baseRate!!,
                fatStepInc = fatStepInc,
                snfStepInc = snfStepInc
            )
            when (res) {
                is RateResult.Success -> {
                    _actionState.update {
                        it.copy(
                            isSubmitting = false,
                            snackbarMessageRes = R.string.msg_rate_matrix_saved,
                            snackbarFormatArg = res.data
                        )
                    }
                }
                is RateResult.Failure -> {
                    _actionState.update {
                        it.copy(isSubmitting = false, errorMessageRes = mapRateError(res.error))
                    }
                }
            }
        }
    }

    // --- Rate Entry Form ---

    fun prepareAddEntry(rateChartId: Long) {
        viewModelScope.launch {
            _entryFormState.value = RateEntryFormUiState(rateChartId = rateChartId, isLoading = true)
            val chart = rateRepository.getChartById(rateChartId)
            if (chart == null) {
                _entryFormState.update {
                    it.copy(isLoading = false, formError = R.string.err_rate_chart_not_found)
                }
                return@launch
            }
            val snapshot = RateEntryFormSnapshot(
                mode = RateEntryMode.EXACT,
                fatText = "",
                snfText = "",
                fatMinText = "",
                fatMaxText = "",
                snfMinText = "",
                snfMaxText = "",
                rateText = "",
                effectiveFromIso = chart.effectiveFrom,
                remarks = "",
                status = RateEntryStatus.ACTIVE
            )
            _entryFormState.value = RateEntryFormUiState(
                rateChartId = chart.rateChartId,
                chartName = chart.chartName,
                chartVersion = chart.chartVersion,
                milkType = chart.milkType,
                effectiveFromIso = chart.effectiveFrom,
                isLoading = false,
                initialSnapshot = snapshot
            )
        }
    }

    fun loadEntryForEdit(rateEntryId: Long) {
        viewModelScope.launch {
            _entryFormState.value = RateEntryFormUiState(editingEntryId = rateEntryId, isLoading = true)
            val entry = rateRepository.getEntryById(rateEntryId)
            val chart = entry?.let { rateRepository.getChartById(it.rateChartId) }
            if (entry == null || chart == null) {
                _entryFormState.update {
                    it.copy(isLoading = false, formError = R.string.err_rate_entry_not_found)
                }
                return@launch
            }
            val fatStr = entry.fatValue?.stripTrailingZeros()?.toPlainString().orEmpty()
            val snfStr = entry.snfValue?.stripTrailingZeros()?.toPlainString().orEmpty()
            val fMinStr = entry.fatMin?.stripTrailingZeros()?.toPlainString().orEmpty()
            val fMaxStr = entry.fatMax?.stripTrailingZeros()?.toPlainString().orEmpty()
            val sMinStr = entry.snfMin?.stripTrailingZeros()?.toPlainString().orEmpty()
            val sMaxStr = entry.snfMax?.stripTrailingZeros()?.toPlainString().orEmpty()
            val rateStr = entry.ratePerLiter.stripTrailingZeros().toPlainString()
            val remStr = entry.remarks.orEmpty()

            val snapshot = RateEntryFormSnapshot(
                mode = entry.entryMode,
                fatText = fatStr,
                snfText = snfStr,
                fatMinText = fMinStr,
                fatMaxText = fMaxStr,
                snfMinText = sMinStr,
                snfMaxText = sMaxStr,
                rateText = rateStr,
                effectiveFromIso = entry.effectiveFrom,
                remarks = remStr,
                status = entry.status
            )
            _entryFormState.value = RateEntryFormUiState(
                rateChartId = chart.rateChartId,
                editingEntryId = entry.rateEntryId,
                chartName = chart.chartName,
                chartVersion = chart.chartVersion,
                milkType = chart.milkType,
                entryMode = entry.entryMode,
                fatText = fatStr,
                snfText = snfStr,
                fatMinText = fMinStr,
                fatMaxText = fMaxStr,
                snfMinText = sMinStr,
                snfMaxText = sMaxStr,
                rateText = rateStr,
                effectiveFromIso = entry.effectiveFrom,
                remarks = remStr,
                status = entry.status,
                isLoading = false,
                initialSnapshot = snapshot
            )
        }
    }

    fun onEntryModeChanged(mode: RateEntryMode) {
        _entryFormState.update {
            it.copy(entryMode = mode, fatError = null, snfError = null, formError = null)
        }
    }

    fun onEntryFatChanged(raw: String) = _entryFormState.update {
        it.copy(fatText = sanitizeDecimalInput(raw), fatError = null, formError = null)
    }

    fun onEntrySnfChanged(raw: String) = _entryFormState.update {
        it.copy(snfText = sanitizeDecimalInput(raw), snfError = null, formError = null)
    }

    fun onEntryFatMinChanged(raw: String) = _entryFormState.update {
        it.copy(fatMinText = sanitizeDecimalInput(raw), fatError = null, formError = null)
    }

    fun onEntryFatMaxChanged(raw: String) = _entryFormState.update {
        it.copy(fatMaxText = sanitizeDecimalInput(raw), fatError = null, formError = null)
    }

    fun onEntrySnfMinChanged(raw: String) = _entryFormState.update {
        it.copy(snfMinText = sanitizeDecimalInput(raw), snfError = null, formError = null)
    }

    fun onEntrySnfMaxChanged(raw: String) = _entryFormState.update {
        it.copy(snfMaxText = sanitizeDecimalInput(raw), snfError = null, formError = null)
    }

    fun onEntryRateChanged(raw: String) = _entryFormState.update {
        it.copy(rateText = sanitizeDecimalInput(raw), rateError = null, formError = null)
    }

    fun onEntryEffectiveFromSelected(dateIso: String) = _entryFormState.update {
        it.copy(effectiveFromIso = dateIso, dateError = null, formError = null)
    }

    fun onEntryRemarksChanged(value: String) = _entryFormState.update {
        it.copy(remarks = value, formError = null)
    }

    fun onEntryStatusChanged(status: RateEntryStatus) = _entryFormState.update {
        it.copy(status = status, formError = null)
    }

    fun requestDiscardEntryForm(onBack: () -> Unit) {
        if (_entryFormState.value.hasUnsavedChanges) {
            _entryFormState.update { it.copy(showDiscardDialog = true) }
        } else {
            onBack()
        }
    }

    fun dismissDiscardEntryDialog() {
        _entryFormState.update { it.copy(showDiscardDialog = false) }
    }

    fun submitEntryForm() {
        val current = _entryFormState.value
        if (current.isSaving || current.isLoading) return

        val validationErr = RateValidation.validateEntryInputs(
            milkType = current.milkType,
            entryMode = current.entryMode,
            fatRaw = current.fatText,
            snfRaw = current.snfText,
            fatMinRaw = current.fatMinText,
            fatMaxRaw = current.fatMaxText,
            snfMinRaw = current.snfMinText,
            snfMaxRaw = current.snfMaxText,
            rateRaw = current.rateText,
            effectiveFrom = current.effectiveFromIso
        )
        if (validationErr != null) {
            applyEntryError(validationErr)
            return
        }

        viewModelScope.launch {
            _entryFormState.update { it.copy(isSaving = true, formError = null) }
            val result = if (current.editingEntryId == null) {
                rateRepository.addRateEntry(
                    rateChartId = current.rateChartId,
                    entryMode = current.entryMode,
                    fatRaw = current.fatText,
                    snfRaw = current.snfText,
                    fatMinRaw = current.fatMinText,
                    fatMaxRaw = current.fatMaxText,
                    snfMinRaw = current.snfMinText,
                    snfMaxRaw = current.snfMaxText,
                    rateRaw = current.rateText,
                    effectiveFrom = current.effectiveFromIso,
                    remarks = current.remarks,
                    status = current.status
                )
            } else {
                rateRepository.updateRateEntry(
                    rateEntryId = current.editingEntryId,
                    entryMode = current.entryMode,
                    fatRaw = current.fatText,
                    snfRaw = current.snfText,
                    fatMinRaw = current.fatMinText,
                    fatMaxRaw = current.fatMaxText,
                    snfMinRaw = current.snfMinText,
                    snfMaxRaw = current.snfMaxText,
                    rateRaw = current.rateText,
                    effectiveFrom = current.effectiveFromIso,
                    remarks = current.remarks,
                    status = current.status
                )
            }
            when (result) {
                is RateResult.Success -> {
                    _actionState.update { it.copy(snackbarMessageRes = R.string.msg_rate_entry_saved) }
                    _entryFormState.update { it.copy(isSaving = false, savedSuccess = true) }
                }
                is RateResult.Failure -> {
                    _entryFormState.update { it.copy(isSaving = false) }
                    applyEntryError(result.error)
                }
            }
        }
    }

    fun consumeEntrySavedEvent() {
        _entryFormState.update { it.copy(savedSuccess = false) }
    }

    private fun applyEntryError(error: RateError) {
        _entryFormState.update { state ->
            when (error) {
                RateError.INVALID_FAT,
                RateError.NEGATIVE_FAT,
                RateError.INVALID_FAT_RANGE ->
                    state.copy(fatError = mapRateError(error))
                RateError.INVALID_SNF,
                RateError.NEGATIVE_SNF,
                RateError.INVALID_SNF_RANGE ->
                    state.copy(snfError = mapRateError(error))
                RateError.INVALID_RATE,
                RateError.NEGATIVE_OR_ZERO_RATE ->
                    state.copy(rateError = mapRateError(error))
                RateError.INVALID_EFFECTIVE_FROM ->
                    state.copy(dateError = mapRateError(error))
                else ->
                    state.copy(formError = mapRateError(error))
            }
        }
    }

    // --- Rate Preview ---

    fun setPreviewMilkType(milkType: MilkType) {
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) return
        _previewInput.update { it.copy(milkType = milkType) }
    }

    fun setPreviewDate(dateIso: String) {
        _previewInput.update { it.copy(dateIso = dateIso) }
    }

    fun setPreviewFat(raw: String) {
        _previewInput.update { it.copy(fatText = sanitizeDecimalInput(raw)) }
    }

    fun setPreviewSnf(raw: String) {
        _previewInput.update { it.copy(snfText = sanitizeDecimalInput(raw)) }
    }

    fun setPreviewLiters(raw: String) {
        _previewInput.update { it.copy(litersText = sanitizeDecimalInput(raw)) }
    }

    // --- Pending Rate Recalculation ---

    fun togglePendingSelection(collectionId: Long) {
        _pendingSelectedIds.update { current ->
            if (collectionId in current) current - collectionId else current + collectionId
        }
        _pendingError.value = null
    }

    fun selectAllEligiblePending(eligibleIds: List<Long>) {
        _pendingSelectedIds.value = eligibleIds.toSet()
        _pendingError.value = null
    }

    fun clearPendingSelection() {
        _pendingSelectedIds.value = emptySet()
    }

    fun requestRecalculationPreview() {
        val ids = _pendingSelectedIds.value.toList()
        if (ids.isEmpty()) {
            _pendingError.value = R.string.err_rate_nothing_selected
            return
        }
        viewModelScope.launch {
            _pendingProcessing.value = true
            _pendingError.value = null
            when (val res = rateRepository.buildRecalculationPreview(ids)) {
                is RateResult.Success -> {
                    _recalcPreviewItems.value = res.data
                    _pendingProcessing.value = false
                }
                is RateResult.Failure -> {
                    _pendingProcessing.value = false
                    _pendingError.value = mapRateError(res.error)
                }
            }
        }
    }

    fun dismissRecalculationPreview() {
        _recalcPreviewItems.value = null
    }

    fun confirmRecalculateSelected() {
        val preview = _recalcPreviewItems.value ?: return
        val ids = preview.map { it.collection.collectionId }
        if (ids.isEmpty() || _pendingProcessing.value) return

        viewModelScope.launch {
            _pendingProcessing.value = true
            _pendingError.value = null
            when (val res = rateRepository.recalculatePendingCollections(ids)) {
                is RateResult.Success -> {
                    _pendingProcessing.value = false
                    _recalcPreviewItems.value = null
                    _pendingSelectedIds.value = emptySet()
                    _actionState.update {
                        it.copy(
                            snackbarMessageRes = R.string.msg_recalc_success,
                            snackbarFormatArg = res.data.size
                        )
                    }
                }
                is RateResult.Failure -> {
                    _pendingProcessing.value = false
                    _recalcPreviewItems.value = null
                    _pendingError.value = mapRateError(res.error)
                }
            }
        }
    }

    fun adjustRateChartRates(
        sourceChartId: Long,
        direction: RateAdjustmentDirection,
        adjustmentType: RateAdjustmentType,
        adjustmentValueRaw: String,
        effectiveFromIso: String,
        newChartName: String?,
        remarks: String?,
        activateImmediately: Boolean,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val parsedValue = CollectionMoneyCalculator.parseBigDecimalOrNull(adjustmentValueRaw.trim())
        if (parsedValue == null || parsedValue <= BigDecimal.ZERO) {
            _actionState.update { it.copy(errorMessageRes = R.string.err_rate_negative_or_zero) }
            onComplete(false)
            return
        }
        viewModelScope.launch {
            _actionState.update { it.copy(isSubmitting = true, errorMessageRes = null) }
            when (val res = rateRepository.adjustRateChartRates(
                sourceChartId = sourceChartId,
                direction = direction,
                adjustmentType = adjustmentType,
                adjustmentValue = parsedValue,
                effectiveFrom = effectiveFromIso,
                newChartName = newChartName,
                remarks = remarks,
                activateImmediately = activateImmediately
            )) {
                is RateResult.Success -> {
                    _actionState.update {
                        it.copy(
                            isSubmitting = false,
                            snackbarMessageRes = R.string.msg_rate_adjusted_success,
                            snackbarFormatArg = res.data.chartVersion,
                            createdChartId = res.data.rateChartId
                        )
                    }
                    onComplete(true)
                }
                is RateResult.Failure -> {
                    _actionState.update {
                        it.copy(
                            isSubmitting = false,
                            errorMessageRes = mapRateError(res.error)
                        )
                    }
                    onComplete(false)
                }
            }
        }
    }

    private fun sanitizeDecimalInput(raw: String): String {
        val builder = StringBuilder()
        var hasDot = false
        for (ch in raw) {
            if (ch.isDigit()) {
                builder.append(ch)
            } else if ((ch == '.' || ch == ',') && !hasDot) {
                builder.append('.')
                hasDot = true
            }
        }
        return builder.toString()
    }

    @StringRes
    fun mapRateError(error: RateError): Int {
        return when (error) {
            RateError.CHART_NAME_REQUIRED -> R.string.err_rate_chart_name_required
            RateError.INVALID_MILK_TYPE -> R.string.err_rate_invalid_milk_type
            RateError.INVALID_EFFECTIVE_FROM -> R.string.err_rate_invalid_effective_from
            RateError.INVALID_EFFECTIVE_TO -> R.string.err_rate_invalid_effective_to
            RateError.EFFECTIVE_TO_BEFORE_FROM -> R.string.err_rate_effective_to_before_from
            RateError.OVERLAPPING_ACTIVE_CHART -> R.string.err_rate_overlapping_active_chart
            RateError.CHART_NOT_FOUND -> R.string.err_rate_chart_not_found
            RateError.CHART_LOCKED_REQUIRES_NEW_VERSION -> R.string.err_rate_chart_locked
            RateError.CHART_HAS_NO_ACTIVE_ENTRIES -> R.string.err_rate_chart_no_active_entries
            RateError.CHART_HAS_AMBIGUOUS_ENTRIES -> R.string.err_rate_chart_ambiguous_entries
            RateError.ENTRY_NOT_FOUND -> R.string.err_rate_entry_not_found
            RateError.INVALID_FAT -> R.string.err_rate_invalid_fat
            RateError.NEGATIVE_FAT -> R.string.err_rate_negative_fat
            RateError.INVALID_FAT_RANGE -> R.string.err_rate_invalid_fat_range
            RateError.INVALID_SNF -> R.string.err_rate_invalid_snf
            RateError.NEGATIVE_SNF -> R.string.err_rate_negative_snf
            RateError.INVALID_SNF_RANGE -> R.string.err_rate_invalid_snf_range
            RateError.INVALID_RATE -> R.string.err_rate_invalid_value
            RateError.NEGATIVE_OR_ZERO_RATE -> R.string.err_rate_negative_or_zero
            RateError.DUPLICATE_RATE_ENTRY -> R.string.err_rate_duplicate_entry
            RateError.OVERLAPPING_RATE_RANGE -> R.string.err_rate_overlapping_range
            RateError.NOTHING_SELECTED_FOR_RECALCULATION -> R.string.err_rate_nothing_selected
            RateError.AMBIGUOUS_RATE_FOR_PENDING -> R.string.err_rate_ambiguous_for_pending
            RateError.CANNOT_DELETE_USED_OR_ACTIVE_CHART -> R.string.p9_err_rate_chart_used_or_active
            RateError.REASON_REQUIRED -> R.string.p9_dialog_reason_required
            RateError.UNAUTHORIZED_ACCESS -> R.string.p12_err_unauthorized
            RateError.SESSION_EXPIRED -> R.string.err_session_expired
            RateError.DATABASE_ERROR -> R.string.err_generic_db
        }
    }

    class Factory(
        private val rateRepository: RateRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return RateViewModel(rateRepository = rateRepository) as T
        }
    }
}
