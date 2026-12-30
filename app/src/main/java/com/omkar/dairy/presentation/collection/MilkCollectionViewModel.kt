package com.omkar.dairy.presentation.collection

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.AttendanceFilter
import com.omkar.dairy.domain.model.AttendanceReportData
import com.omkar.dairy.domain.model.CollectionError
import com.omkar.dairy.domain.model.CollectionFilterQuery
import com.omkar.dairy.domain.model.CollectionMilkTypeFilter
import com.omkar.dairy.domain.model.CollectionRateStatusFilter
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CollectionSessionFilter
import com.omkar.dairy.domain.model.CollectionSummary
import com.omkar.dairy.domain.model.CollectionValidationConfig
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAttendanceSummary
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.repository.MilkCollectionRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.domain.usecase.CollectionValidation
import com.omkar.dairy.domain.usecase.MilkVariationEvaluator
import com.omkar.dairy.domain.usecase.MilkVariationSummary
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal

data class TodayCollectionFilterState(
    val dateIso: String = DateTimeFormatterUtil.todayIsoDate(),
    val sessionFilter: CollectionSessionFilter = CollectionSessionFilter.ALL,
    val milkTypeFilter: CollectionMilkTypeFilter = CollectionMilkTypeFilter.ALL,
    val searchQuery: String = ""
)

data class TodayCollectionUiState(
    val dateIso: String = DateTimeFormatterUtil.todayIsoDate(),
    val sessionFilter: CollectionSessionFilter = CollectionSessionFilter.ALL,
    val milkTypeFilter: CollectionMilkTypeFilter = CollectionMilkTypeFilter.ALL,
    val searchQuery: String = "",
    val allCollectionsForDate: List<MilkCollection> = emptyList(),
    val filteredCollections: List<MilkCollection> = emptyList(),
    val summary: CollectionSummary = CollectionSummary(),
    val isLoading: Boolean = true
)

data class CollectionHistoryUiState(
    val query: CollectionFilterQuery = CollectionFilterQuery(),
    val items: List<MilkCollection> = emptyList(),
    val totalMatchingCount: Int = 0,
    val summary: CollectionSummary = CollectionSummary(),
    val selectedCustomerFilterLabel: String? = null,
    val isLoading: Boolean = true
) {
    val canLoadMore: Boolean
        get() = items.size < totalMatchingCount
}

data class CollectionDetailsUiState(
    val collection: MilkCollection? = null,
    val activities: List<ActivityLogItem> = emptyList(),
    val isLoading: Boolean = true
)

data class CollectionFormSnapshot(
    val customerId: Long?,
    val collectionDateIso: String,
    val session: CollectionSession,
    val milkType: MilkType,
    val litersText: String,
    val fatText: String,
    val snfText: String
)

data class CollectionFormUiState(
    val editingCollectionId: Long? = null,
    val collectionDateIso: String = DateTimeFormatterUtil.todayIsoDate(),
    val session: CollectionSession = CollectionSession.MORNING,
    val selectedCustomer: Customer? = null,
    val fallbackCustomerCode: String? = null,
    val fallbackCustomerName: String? = null,
    val fallbackCustomerMobile: String? = null,
    val milkType: MilkType = MilkType.COW,
    val litersText: String = "",
    val fatText: String = "",
    val snfText: String = "",
    val ratePreview: RateLookupResult = RateLookupResult.Pending(),
    val previewTotalAmount: BigDecimal? = null,
    val variationSummary: MilkVariationSummary = MilkVariationSummary(),
    @StringRes val customerError: Int? = null,
    @StringRes val dateError: Int? = null,
    @StringRes val milkTypeError: Int? = null,
    @StringRes val litersError: Int? = null,
    @StringRes val fatError: Int? = null,
    @StringRes val snfError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoadingRecord: Boolean = false,
    val isEvaluatingVariation: Boolean = false,
    val isSaving: Boolean = false,
    val showVariationConfirmDialog: Boolean = false,
    val showRateChartMissingDialog: Boolean = false,
    val missingRateReason: RatePendingReason? = null,
    val showResetConfirmDialog: Boolean = false,
    val showDiscardDialog: Boolean = false,
    val savedCollectionId: Long? = null,
    @StringRes val snackbarMessageRes: Int? = null,
    val initialSnapshot: CollectionFormSnapshot? = null
) {
    val isEditMode: Boolean get() = editingCollectionId != null

    val hasUnsavedChanges: Boolean
        get() {
            val snap = initialSnapshot ?: return litersText.isNotBlank() ||
                fatText.isNotBlank() ||
                snfText.isNotBlank() ||
                selectedCustomer != null
            return snap != CollectionFormSnapshot(
                customerId = selectedCustomer?.customerId,
                collectionDateIso = collectionDateIso,
                session = session,
                milkType = milkType,
                litersText = litersText,
                fatText = fatText,
                snfText = snfText
            )
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MilkCollectionViewModel(
    private val collectionRepository: MilkCollectionRepository,
    private val customerRepository: CustomerRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    val activeCustomers: StateFlow<List<Customer>> = customerRepository
        .observeActiveCustomersForCollection()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val settings: StateFlow<AppSettings> = settingsRepository
        .observeSettings()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = AppSettings()
        )

    private val _todayFilter = MutableStateFlow(TodayCollectionFilterState())
    val todayUiState: StateFlow<TodayCollectionUiState> = _todayFilter
        .flatMapLatest { filter ->
            collectionRepository.observeCollectionsForDate(filter.dateIso).combine(_todayFilter) { list, latestFilter ->
                val filtered = list.filter { item ->
                    val sessionOk = when (latestFilter.sessionFilter) {
                        CollectionSessionFilter.ALL -> true
                        CollectionSessionFilter.MORNING -> item.session == CollectionSession.MORNING
                        CollectionSessionFilter.EVENING -> item.session == CollectionSession.EVENING
                    }
                    val milkOk = when (latestFilter.milkTypeFilter) {
                        CollectionMilkTypeFilter.ALL -> true
                        CollectionMilkTypeFilter.COW -> item.milkType == MilkType.COW
                        CollectionMilkTypeFilter.BUFFALO -> item.milkType == MilkType.BUFFALO
                    }
                    val q = latestFilter.searchQuery.trim()
                    val queryOk = q.isEmpty() ||
                        item.customerNameSnapshot.contains(q, ignoreCase = true) ||
                        item.customerCodeSnapshot.contains(q, ignoreCase = true) ||
                        item.mobileNumberSnapshot.contains(q, ignoreCase = true)
                    sessionOk && milkOk && queryOk
                }
                TodayCollectionUiState(
                    dateIso = latestFilter.dateIso,
                    sessionFilter = latestFilter.sessionFilter,
                    milkTypeFilter = latestFilter.milkTypeFilter,
                    searchQuery = latestFilter.searchQuery,
                    allCollectionsForDate = list,
                    filteredCollections = filtered,
                    summary = MilkCollectionRepositoryImpl.computeSummary(list),
                    isLoading = false
                )
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = TodayCollectionUiState()
        )

    private val _historyQuery = MutableStateFlow(CollectionFilterQuery())
    private val _draftFilterQuery = MutableStateFlow(CollectionFilterQuery())
    val draftFilterQuery: StateFlow<CollectionFilterQuery> = _draftFilterQuery.asStateFlow()

    val historyUiState: StateFlow<CollectionHistoryUiState> = _historyQuery
        .flatMapLatest { query ->
            combine(
                collectionRepository.observeHistoryCollections(query),
                collectionRepository.observeHistoryCount(query),
                collectionRepository.observeSummaryForQuery(query),
                customerRepository.observeCustomerById(query.customerIdFilter)
            ) { items, count, summary, customer ->
                CollectionHistoryUiState(
                    query = query,
                    items = items,
                    totalMatchingCount = count,
                    summary = summary,
                    selectedCustomerFilterLabel = customer?.let { "${it.customerCode} • ${it.customerName}" },
                    isLoading = false
                )
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = CollectionHistoryUiState()
        )

    private val _summaryDateIso = MutableStateFlow(DateTimeFormatterUtil.todayIsoDate())
    val summaryDateIso: StateFlow<String> = _summaryDateIso.asStateFlow()

    val dailySummaryState: StateFlow<CollectionSummary> = _summaryDateIso
        .flatMapLatest { date ->
            collectionRepository.observeSummaryForDate(date)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = CollectionSummary()
        )

    private val _formState = MutableStateFlow(CollectionFormUiState())
    val formState: StateFlow<CollectionFormUiState> = _formState.asStateFlow()

    @StringRes
    private val _detailsFeedback = MutableStateFlow<Int?>(null)
    val detailsFeedback: StateFlow<Int?> = _detailsFeedback.asStateFlow()

    private val _detailsBusy = MutableStateFlow(false)
    val detailsBusy: StateFlow<Boolean> = _detailsBusy.asStateFlow()

    // --- Req 2: Customer Present / Absent Attendance Dashboard ---
    private val _attendanceDateIso = MutableStateFlow(DateTimeFormatterUtil.todayIsoDate())
    val attendanceDateIso: StateFlow<String> = _attendanceDateIso.asStateFlow()

    private val _attendanceFilter = MutableStateFlow(AttendanceFilter.ALL)
    val attendanceFilter: StateFlow<AttendanceFilter> = _attendanceFilter.asStateFlow()

    val attendanceSummaryState: StateFlow<CustomerAttendanceSummary> = _attendanceDateIso
        .flatMapLatest { date ->
            collectionRepository.observeAttendanceForDate(date)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = CustomerAttendanceSummary(dateIso = DateTimeFormatterUtil.todayIsoDate())
        )

    private val _attendanceReport = MutableStateFlow<AttendanceReportData?>(null)
    val attendanceReport: StateFlow<AttendanceReportData?> = _attendanceReport.asStateFlow()

    private val _attendanceReportLoading = MutableStateFlow(false)
    val attendanceReportLoading: StateFlow<Boolean> = _attendanceReportLoading.asStateFlow()

    // --- Req 3: Multi-select Bulk Delete ---
    private val _selectedCollectionIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedCollectionIds: StateFlow<Set<Long>> = _selectedCollectionIds.asStateFlow()

    private val _bulkDeleteBusy = MutableStateFlow(false)
    val bulkDeleteBusy: StateFlow<Boolean> = _bulkDeleteBusy.asStateFlow()

    private val _bulkDeleteFeedback = MutableStateFlow<Pair<Int, Int?>?>(null)
    val bulkDeleteFeedback: StateFlow<Pair<Int, Int?>?> = _bulkDeleteFeedback.asStateFlow()

    private var variationSamples: List<MilkCollection> = emptyList()
    private var variationSamplesKey: Triple<Long, MilkType, Int>? = null
    private var variationFetchJob: Job? = null
    private var ratePreviewJob: Job? = null

    init {
        viewModelScope.launch {
            settings.collect {
                variationSamplesKey = null
            }
        }
    }

    // --- Today's Collection Actions ---

    fun setTodayDate(dateIso: String) {
        if (DateTimeFormatterUtil.isValidIsoDate(dateIso)) {
            _todayFilter.update { it.copy(dateIso = dateIso) }
        }
    }

    fun shiftTodayDate(daysDelta: Int) {
        _todayFilter.update {
            it.copy(dateIso = DateTimeFormatterUtil.shiftIsoDate(it.dateIso, daysDelta))
        }
    }

    fun setTodaySessionFilter(session: CollectionSessionFilter) {
        _todayFilter.update { it.copy(sessionFilter = session) }
    }

    fun setTodayMilkTypeFilter(milkType: CollectionMilkTypeFilter) {
        _todayFilter.update { it.copy(milkTypeFilter = milkType) }
    }

    fun setTodaySearchQuery(query: String) {
        _todayFilter.update { it.copy(searchQuery = query) }
    }

    // --- Summary Actions ---

    fun setSummaryDate(dateIso: String) {
        if (DateTimeFormatterUtil.isValidIsoDate(dateIso)) {
            _summaryDateIso.value = dateIso
        }
    }

    fun shiftSummaryDate(daysDelta: Int) {
        _summaryDateIso.value = DateTimeFormatterUtil.shiftIsoDate(_summaryDateIso.value, daysDelta)
    }

    // --- History & Filter Actions ---

    fun onHistorySearchChange(query: String) {
        _historyQuery.update { it.copy(searchQuery = query, limit = 30) }
    }

    fun onHistorySessionQuickFilter(session: CollectionSessionFilter) {
        _historyQuery.update { it.copy(sessionFilter = session, limit = 30) }
    }

    fun onHistoryMilkTypeQuickFilter(milkType: CollectionMilkTypeFilter) {
        _historyQuery.update { it.copy(milkTypeFilter = milkType, limit = 30) }
    }

    fun loadMoreHistory() {
        _historyQuery.update { it.copy(limit = it.limit + 30) }
    }

    fun openHistoryForCustomer(customerId: Long) {
        val next = CollectionFilterQuery(customerIdFilter = customerId)
        _historyQuery.value = next
        _draftFilterQuery.value = next
    }

    fun resetHistoryFilters() {
        val reset = CollectionFilterQuery()
        _historyQuery.value = reset
        _draftFilterQuery.value = reset
    }

    fun syncDraftFilterFromHistory() {
        _draftFilterQuery.value = _historyQuery.value
    }

    fun updateDraftStartDate(dateIso: String) = _draftFilterQuery.update { it.copy(startDate = dateIso) }
    fun updateDraftEndDate(dateIso: String) = _draftFilterQuery.update { it.copy(endDate = dateIso) }
    fun updateDraftSession(session: CollectionSessionFilter) = _draftFilterQuery.update { it.copy(sessionFilter = session) }
    fun updateDraftMilkType(milkType: CollectionMilkTypeFilter) = _draftFilterQuery.update { it.copy(milkTypeFilter = milkType) }
    fun updateDraftRateStatus(rateStatus: CollectionRateStatusFilter) = _draftFilterQuery.update { it.copy(rateStatusFilter = rateStatus) }
    fun updateDraftCustomerId(customerId: Long) = _draftFilterQuery.update { it.copy(customerIdFilter = customerId) }

    fun applyDraftFilters() {
        _historyQuery.value = _draftFilterQuery.value.copy(limit = 30)
    }

    fun resetDraftFilters() {
        _draftFilterQuery.value = CollectionFilterQuery()
    }

    // --- Details ---

    fun observeCollectionDetails(collectionId: Long): Flow<CollectionDetailsUiState> {
        return combine(
            collectionRepository.observeCollectionById(collectionId),
            collectionRepository.observeCollectionActivities(collectionId)
        ) { record, activities ->
            CollectionDetailsUiState(
                collection = record,
                activities = activities,
                isLoading = false
            )
        }
    }

    // --- Form (Add & Edit) ---

    fun prepareAddForm(
        initialDateIso: String = _todayFilter.value.dateIso,
        initialSession: CollectionSession = CollectionSession.MORNING
    ) {
        val cleanDate = if (DateTimeFormatterUtil.isValidIsoDate(initialDateIso)) {
            initialDateIso
        } else {
            DateTimeFormatterUtil.todayIsoDate()
        }
        val snapshot = CollectionFormSnapshot(
            customerId = null,
            collectionDateIso = cleanDate,
            session = initialSession,
            milkType = MilkType.COW,
            litersText = "",
            fatText = "",
            snfText = ""
        )
        variationSamples = emptyList()
        variationSamplesKey = null
        _formState.value = CollectionFormUiState(
            collectionDateIso = cleanDate,
            session = initialSession,
            milkType = MilkType.COW,
            initialSnapshot = snapshot
        )
    }

    fun loadCollectionForEdit(collectionId: Long) {
        viewModelScope.launch {
            _formState.update { it.copy(isLoadingRecord = true, formError = null) }
            val record = collectionRepository.getCollectionById(collectionId)
            if (record == null) {
                _formState.update {
                    it.copy(
                        isLoadingRecord = false,
                        formError = R.string.err_collection_not_found
                    )
                }
                return@launch
            }
            val customer = customerRepository.getCustomerById(record.customerId)
            val litersStr = record.liters.toString()
            val fatStr = record.fat.toString()
            val snfStr = record.snf.toString()
            val snapshot = CollectionFormSnapshot(
                customerId = record.customerId,
                collectionDateIso = record.collectionDate,
                session = record.session,
                milkType = record.milkType,
                litersText = litersStr,
                fatText = fatStr,
                snfText = snfStr
            )
            variationSamples = emptyList()
            variationSamplesKey = null
            _formState.value = CollectionFormUiState(
                editingCollectionId = record.collectionId,
                collectionDateIso = record.collectionDate,
                session = record.session,
                selectedCustomer = customer,
                fallbackCustomerCode = record.customerCodeSnapshot,
                fallbackCustomerName = record.customerNameSnapshot,
                fallbackCustomerMobile = record.mobileNumberSnapshot,
                milkType = record.milkType,
                litersText = litersStr,
                fatText = fatStr,
                snfText = snfStr,
                isLoadingRecord = false,
                initialSnapshot = snapshot
            )
            refreshRatePreview()
        }
    }

    fun onDateSelected(dateIso: String) {
        _formState.update {
            it.copy(
                collectionDateIso = dateIso,
                dateError = null,
                formError = null,
                showVariationConfirmDialog = false,
                showRateChartMissingDialog = false
            )
        }
        refreshRatePreview()
    }

    fun onSessionSelected(session: CollectionSession) {
        _formState.update {
            it.copy(
                session = session,
                formError = null,
                showVariationConfirmDialog = false,
                showRateChartMissingDialog = false
            )
        }
        refreshRatePreview()
    }

    fun onCustomerSelected(customer: Customer) {
        val allowedTypes = CollectionValidation.allowedCollectionMilkTypes(customer.milkType)
        val currentMilkType = _formState.value.milkType
        val resolvedMilkType = if (currentMilkType in allowedTypes) {
            currentMilkType
        } else {
            allowedTypes.first()
        }
        variationSamples = emptyList()
        variationSamplesKey = null
        _formState.update {
            it.copy(
                selectedCustomer = customer,
                milkType = resolvedMilkType,
                customerError = null,
                milkTypeError = null,
                formError = null,
                showVariationConfirmDialog = false,
                showRateChartMissingDialog = false
            )
        }
        refreshRatePreview()
    }

    fun onMilkTypeSelected(milkType: MilkType) {
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) return
        val customer = _formState.value.selectedCustomer
        if (customer != null && !CollectionValidation.isMilkTypeAllowedForCustomer(customer.milkType, milkType)) {
            _formState.update {
                it.copy(milkTypeError = R.string.err_collection_milk_type_blocked)
            }
            return
        }
        variationSamples = emptyList()
        variationSamplesKey = null
        _formState.update {
            it.copy(
                milkType = milkType,
                milkTypeError = null,
                formError = null,
                showVariationConfirmDialog = false,
                showRateChartMissingDialog = false
            )
        }
        refreshRatePreview()
    }

    fun onLitersChanged(value: String) {
        val sanitized = sanitizeDecimalInput(value)
        _formState.update {
            it.copy(
                litersText = sanitized,
                litersError = null,
                formError = null,
                showVariationConfirmDialog = false,
                showRateChartMissingDialog = false
            )
        }
        refreshRatePreview()
    }

    fun onFatChanged(value: String) {
        val sanitized = sanitizeDecimalInput(value)
        _formState.update {
            it.copy(
                fatText = sanitized,
                fatError = null,
                formError = null,
                showVariationConfirmDialog = false,
                showRateChartMissingDialog = false
            )
        }
        refreshRatePreview()
    }

    fun onSnfChanged(value: String) {
        val sanitized = sanitizeDecimalInput(value)
        _formState.update {
            it.copy(
                snfText = sanitized,
                snfError = null,
                formError = null,
                showVariationConfirmDialog = false,
                showRateChartMissingDialog = false
            )
        }
        refreshRatePreview()
    }

    private fun refreshRatePreview() {
        ratePreviewJob?.cancel()
        val current = _formState.value
        val liters = CollectionValidation.parsePositiveDecimal(current.litersText)
        val fat = CollectionValidation.parsePositiveDecimal(current.fatText)
        val snf = CollectionValidation.parsePositiveDecimal(current.snfText)
        if (fat == null || snf == null) {
            _formState.update {
                it.copy(
                    ratePreview = RateLookupResult.Pending(),
                    previewTotalAmount = null,
                    formError = if (it.formError == R.string.err_rate_not_available_marathi) null else it.formError
                )
            }
            return
        }
        val reqDate = current.collectionDateIso
        val reqSession = current.session
        val reqMilkType = current.milkType
        ratePreviewJob = viewModelScope.launch {
            val result = collectionRepository.previewRate(
                collectionDate = reqDate,
                session = reqSession,
                milkType = reqMilkType,
                fat = fat,
                snf = snf
            )
            val total = when (result) {
                is RateLookupResult.Pending -> null
                is RateLookupResult.Calculated -> {
                    val latestLiters = CollectionValidation.parsePositiveDecimal(_formState.value.litersText)
                    if (latestLiters != null) {
                        CollectionMoneyCalculator.calculateTotal(latestLiters, result.ratePerLiter)
                    } else null
                }
            }
            _formState.update {
                it.copy(
                    ratePreview = result,
                    previewTotalAmount = total,
                    formError = if (result is RateLookupResult.Pending) {
                        R.string.err_rate_not_available_marathi
                    } else if (it.formError == R.string.err_rate_not_available_marathi) {
                        null
                    } else {
                        it.formError
                    }
                )
            }
        }
    }

    fun requestReset() {
        val state = _formState.value
        if (state.litersText.isNotBlank() || state.fatText.isNotBlank() ||
            state.snfText.isNotBlank() || (!state.isEditMode && state.selectedCustomer != null)
        ) {
            _formState.update { it.copy(showResetConfirmDialog = true) }
        } else {
            confirmReset()
        }
    }

    fun dismissResetDialog() {
        _formState.update { it.copy(showResetConfirmDialog = false) }
    }

    fun confirmReset() {
        val current = _formState.value
        if (current.isEditMode) {
            val snap = current.initialSnapshot
            _formState.update {
                it.copy(
                    collectionDateIso = snap?.collectionDateIso ?: it.collectionDateIso,
                    session = snap?.session ?: it.session,
                    milkType = snap?.milkType ?: it.milkType,
                    litersText = snap?.litersText ?: "",
                    fatText = snap?.fatText ?: "",
                    snfText = snap?.snfText ?: "",
                    customerError = null,
                    dateError = null,
                    milkTypeError = null,
                    litersError = null,
                    fatError = null,
                    snfError = null,
                    formError = null,
                    showResetConfirmDialog = false,
                    showVariationConfirmDialog = false
                )
            }
        } else {
            prepareAddForm(initialDateIso = current.collectionDateIso, initialSession = current.session)
        }
        refreshRatePreview()
    }

    fun requestDiscard(onConfirmDiscard: () -> Unit) {
        if (_formState.value.hasUnsavedChanges) {
            _formState.update { it.copy(showDiscardDialog = true) }
        } else {
            onConfirmDiscard()
        }
    }

    fun dismissDiscardDialog() {
        _formState.update { it.copy(showDiscardDialog = false) }
    }

    fun submitForm() {
        val current = _formState.value
        if (current.isSaving || current.isEvaluatingVariation || current.showVariationConfirmDialog) return

        val currentSettings = settings.value
        val config = CollectionValidationConfig(
            allowFutureCollectionDate = currentSettings.allowFutureCollectionDate,
            minFatLimit = currentSettings.minFatLimit,
            maxFatLimit = currentSettings.maxFatLimit,
            minSnfLimit = currentSettings.minSnfLimit,
            maxSnfLimit = currentSettings.maxSnfLimit
        )

        val validationError = CollectionValidation.validateInputs(
            customer = current.selectedCustomer,
            isEditMode = current.isEditMode,
            collectionDateIso = current.collectionDateIso,
            todayIso = DateTimeFormatterUtil.todayIsoDate(),
            selectedMilkType = current.milkType,
            litersRaw = current.litersText,
            fatRaw = current.fatText,
            snfRaw = current.snfText,
            config = config
        )

        if (validationError != null) {
            applyCollectionError(validationError)
            return
        }

        val customer = current.selectedCustomer ?: return
        val liters = CollectionValidation.parsePositiveDecimal(current.litersText) ?: return
        val fat = CollectionValidation.parsePositiveDecimal(current.fatText) ?: return
        val snf = CollectionValidation.parsePositiveDecimal(current.snfText) ?: return

        _formState.update {
            it.copy(
                isEvaluatingVariation = true,
                formError = null,
                showRateChartMissingDialog = false
            )
        }
        viewModelScope.launch {
            val rateResult = collectionRepository.previewRate(
                collectionDate = current.collectionDateIso,
                session = current.session,
                milkType = current.milkType,
                fat = fat,
                snf = snf
            )
            if (rateResult is RateLookupResult.Pending) {
                _formState.update {
                    it.copy(
                        isEvaluatingVariation = false,
                        ratePreview = rateResult,
                        previewTotalAmount = null,
                        formError = R.string.err_rate_not_available_marathi,
                        showRateChartMissingDialog = true,
                        missingRateReason = rateResult.reason
                    )
                }
                return@launch
            }

            val summary = if (currentSettings.variationAlertsEnabled &&
                (current.milkType == MilkType.COW || current.milkType == MilkType.BUFFALO)
            ) {
                val lookbackLimit = currentSettings.variationLookbackCount.coerceIn(1, 100)
                val cacheKey = Triple(customer.customerId, current.milkType, lookbackLimit)
                val samples = if (variationSamplesKey == cacheKey) {
                    variationSamples
                } else {
                    collectionRepository.getRecentValidCollectionsForVariation(
                        customerId = customer.customerId,
                        milkType = current.milkType,
                        excludeCollectionId = current.editingCollectionId ?: 0L,
                        limit = lookbackLimit
                    ).also {
                        variationSamples = it
                        variationSamplesKey = cacheKey
                    }
                }
                MilkVariationEvaluator.evaluate(
                    recentCollections = samples,
                    milkType = current.milkType,
                    liters = liters,
                    fat = fat,
                    snf = snf,
                    settings = currentSettings
                )
            } else {
                MilkVariationSummary(
                    alertsEnabled = currentSettings.variationAlertsEnabled,
                    milkType = current.milkType,
                    minSamplesRequired = currentSettings.variationMinSamples.coerceAtLeast(1)
                )
            }

            if (summary.isEvaluated && summary.hasAnyAlert) {
                _formState.update {
                    it.copy(
                        isEvaluatingVariation = false,
                        variationSummary = summary,
                        showVariationConfirmDialog = true
                    )
                }
                return@launch
            }

            _formState.update {
                it.copy(
                    isEvaluatingVariation = false,
                    variationSummary = summary,
                    showVariationConfirmDialog = false,
                    isSaving = true
                )
            }
            persistCollectionInternal(current, customer, liters, fat, snf)
        }
    }

    fun confirmVariationAndSave() {
        val current = _formState.value
        if (current.isSaving || current.isEvaluatingVariation || !current.showVariationConfirmDialog) return
        val customer = current.selectedCustomer ?: return
        val liters = CollectionValidation.parsePositiveDecimal(current.litersText) ?: return
        val fat = CollectionValidation.parsePositiveDecimal(current.fatText) ?: return
        val snf = CollectionValidation.parsePositiveDecimal(current.snfText) ?: return

        _formState.update {
            it.copy(
                showVariationConfirmDialog = false,
                isSaving = true,
                formError = null
            )
        }
        viewModelScope.launch {
            persistCollectionInternal(current, customer, liters, fat, snf)
        }
    }

    fun dismissVariationConfirmDialog() {
        _formState.update { it.copy(showVariationConfirmDialog = false) }
    }

    fun dismissRateChartMissingDialog() {
        _formState.update {
            it.copy(
                showRateChartMissingDialog = false,
                missingRateReason = null
            )
        }
    }

    private suspend fun persistCollectionInternal(
        current: CollectionFormUiState,
        customer: Customer,
        liters: Double,
        fat: Double,
        snf: Double
    ) {
        val result = if (current.editingCollectionId == null) {
            collectionRepository.saveCollection(
                customerId = customer.customerId,
                collectionDate = current.collectionDateIso,
                session = current.session,
                milkType = current.milkType,
                liters = liters,
                fat = fat,
                snf = snf
            )
        } else {
            collectionRepository.updateCollection(
                collectionId = current.editingCollectionId,
                customerId = customer.customerId,
                collectionDate = current.collectionDateIso,
                session = current.session,
                milkType = current.milkType,
                liters = liters,
                fat = fat,
                snf = snf
            )
        }

        when (result) {
            is CollectionResult.Success -> {
                variationSamples = emptyList()
                variationSamplesKey = null
                _todayFilter.update { it.copy(dateIso = result.data.collectionDate) }
                _formState.update {
                    it.copy(
                        isSaving = false,
                        isEvaluatingVariation = false,
                        showVariationConfirmDialog = false,
                        savedCollectionId = result.data.collectionId,
                        snackbarMessageRes = if (current.isEditMode) {
                            R.string.msg_collection_updated
                        } else {
                            R.string.msg_collection_saved
                        }
                    )
                }
            }
            is CollectionResult.Failure -> {
                _formState.update {
                    it.copy(
                        isSaving = false,
                        isEvaluatingVariation = false
                    )
                }
                applyCollectionError(result.error)
            }
        }
    }

    fun softDeletePendingCollection(
        collectionId: Long,
        reason: String,
        onDeletedSuccess: () -> Unit = {}
    ) {
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            _detailsFeedback.value = R.string.p9_dialog_reason_required
            return
        }
        if (_detailsBusy.value) return
        viewModelScope.launch {
            _detailsBusy.value = true
            when (val res = collectionRepository.softDeletePendingCollection(collectionId, cleanReason)) {
                is CollectionResult.Success -> {
                    _detailsBusy.value = false
                    _detailsFeedback.value = R.string.p9_msg_moved_to_bin
                    onDeletedSuccess()
                }
                is CollectionResult.Failure -> {
                    _detailsBusy.value = false
                    _detailsFeedback.value = mapDetailsCollectionError(res.error)
                }
            }
        }
    }

    fun softDeleteCollection(
        collectionId: Long,
        reason: String = "",
        onDeletedSuccess: () -> Unit = {}
    ) {
        if (_detailsBusy.value) return
        val cleanReason = reason.trim().ifEmpty { "Deleted by owner" }
        viewModelScope.launch {
            _detailsBusy.value = true
            when (val res = collectionRepository.softDeleteCollection(collectionId, cleanReason)) {
                is CollectionResult.Success -> {
                    _detailsBusy.value = false
                    _detailsFeedback.value = R.string.p9_msg_moved_to_bin
                    onDeletedSuccess()
                }
                is CollectionResult.Failure -> {
                    _detailsBusy.value = false
                    _detailsFeedback.value = mapDetailsCollectionError(res.error)
                }
            }
        }
    }

    fun reverseOrCorrectCollection(
        collectionId: Long,
        reason: String,
        createCorrectionEntry: Boolean,
        correctedLitersText: String = "",
        correctedFatText: String = "",
        correctedSnfText: String = "",
        onReversedSuccess: (Long) -> Unit = {}
    ) {
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            _detailsFeedback.value = R.string.p9_dialog_reason_required
            return
        }
        val liters: Double?
        val fat: Double?
        val snf: Double?
        if (createCorrectionEntry) {
            liters = CollectionValidation.parsePositiveDecimal(correctedLitersText)
            fat = CollectionValidation.parsePositiveDecimal(correctedFatText)
            snf = CollectionValidation.parsePositiveDecimal(correctedSnfText)
            if (liters == null) {
                _detailsFeedback.value = R.string.err_collection_liters_invalid
                return
            }
            if (fat == null) {
                _detailsFeedback.value = R.string.err_collection_fat_invalid
                return
            }
            if (snf == null) {
                _detailsFeedback.value = R.string.err_collection_snf_invalid
                return
            }
        } else {
            liters = null
            fat = null
            snf = null
        }

        if (_detailsBusy.value) return
        viewModelScope.launch {
            _detailsBusy.value = true
            when (val res = collectionRepository.reverseOrCorrectCollection(
                collectionId = collectionId,
                reason = cleanReason,
                correctedLiters = liters,
                correctedFat = fat,
                correctedSnf = snf
            )) {
                is CollectionResult.Success -> {
                    _detailsBusy.value = false
                    _detailsFeedback.value = R.string.p9_msg_collection_reversed
                    onReversedSuccess(res.data.collectionId)
                }
                is CollectionResult.Failure -> {
                    _detailsBusy.value = false
                    _detailsFeedback.value = mapDetailsCollectionError(res.error)
                }
            }
        }
    }

    fun consumeDetailsFeedback() {
        _detailsFeedback.value = null
    }

    // --- Req 2 Actions ---
    fun setAttendanceDate(dateIso: String) {
        _attendanceDateIso.value = dateIso
    }

    fun setAttendanceFilter(filter: AttendanceFilter) {
        _attendanceFilter.value = filter
    }

    fun loadAttendanceReport(startDate: String, endDate: String) {
        viewModelScope.launch {
            _attendanceReportLoading.value = true
            _attendanceReport.value = collectionRepository.getAttendanceReport(startDate, endDate)
            _attendanceReportLoading.value = false
        }
    }

    // --- Req 3 Bulk Delete Actions ---
    fun toggleCollectionSelection(collectionId: Long) {
        _selectedCollectionIds.update { current ->
            if (collectionId in current) current - collectionId else current + collectionId
        }
    }

    fun selectAllCollections(ids: List<Long>) {
        _selectedCollectionIds.value = ids.toSet()
    }

    fun clearCollectionSelection() {
        _selectedCollectionIds.value = emptySet()
    }

    fun consumeBulkDeleteFeedback() {
        _bulkDeleteFeedback.value = null
    }

    fun bulkDeleteSelectedCollections(reason: String, onDone: (Int) -> Unit = {}) {
        val ids = _selectedCollectionIds.value.toList()
        if (ids.isEmpty() || _bulkDeleteBusy.value) return
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            _bulkDeleteFeedback.value = R.string.p9_dialog_reason_required to null
            return
        }
        viewModelScope.launch {
            _bulkDeleteBusy.value = true
            when (val res = collectionRepository.softDeleteCollectionsBulk(ids, cleanReason)) {
                is CollectionResult.Success -> {
                    _bulkDeleteBusy.value = false
                    _selectedCollectionIds.value = emptySet()
                    _bulkDeleteFeedback.value = R.string.r6_msg_bulk_delete_success to res.data
                    onDone(res.data)
                }
                is CollectionResult.Failure -> {
                    _bulkDeleteBusy.value = false
                    _bulkDeleteFeedback.value = mapDetailsCollectionError(res.error) to null
                }
            }
        }
    }

    @StringRes
    private fun mapDetailsCollectionError(error: CollectionError): Int = when (error) {
        CollectionError.CANNOT_DELETE_CONFIRMED_COLLECTION -> R.string.p9_err_collection_confirmed_cannot_delete
        CollectionError.ALREADY_REVERSED -> R.string.p9_err_collection_already_reversed
        CollectionError.REASON_REQUIRED -> R.string.p9_dialog_reason_required
        CollectionError.RECORD_NOT_FOUND -> R.string.err_collection_not_found
        CollectionError.INVALID_LITERS -> R.string.err_collection_liters_invalid
        CollectionError.INVALID_FAT -> R.string.err_collection_fat_invalid
        CollectionError.FAT_OUT_OF_RANGE -> R.string.err_collection_fat_range
        CollectionError.INVALID_SNF -> R.string.err_collection_snf_invalid
        CollectionError.SNF_OUT_OF_RANGE -> R.string.err_collection_snf_range
        CollectionError.RATE_NOT_AVAILABLE -> R.string.err_rate_not_available_marathi
        else -> R.string.err_generic_db
    }

    private fun applyCollectionError(error: CollectionError) {
        _formState.update { state ->
            when (error) {
                CollectionError.CUSTOMER_REQUIRED ->
                    state.copy(customerError = R.string.err_collection_customer_required)
                CollectionError.CUSTOMER_INACTIVE ->
                    state.copy(customerError = R.string.err_collection_customer_inactive)
                CollectionError.INVALID_DATE ->
                    state.copy(dateError = R.string.err_collection_date_invalid)
                CollectionError.FUTURE_DATE_NOT_ALLOWED ->
                    state.copy(dateError = R.string.err_collection_future_date_blocked)
                CollectionError.MILK_TYPE_NOT_ALLOWED ->
                    state.copy(milkTypeError = R.string.err_collection_milk_type_blocked)
                CollectionError.INVALID_LITERS ->
                    state.copy(litersError = R.string.err_collection_liters_invalid)
                CollectionError.INVALID_FAT ->
                    state.copy(fatError = R.string.err_collection_fat_invalid)
                CollectionError.FAT_OUT_OF_RANGE ->
                    state.copy(fatError = R.string.err_collection_fat_range)
                CollectionError.INVALID_SNF ->
                    state.copy(snfError = R.string.err_collection_snf_invalid)
                CollectionError.SNF_OUT_OF_RANGE ->
                    state.copy(snfError = R.string.err_collection_snf_range)
                CollectionError.RATE_NOT_AVAILABLE ->
                    state.copy(
                        formError = R.string.err_rate_not_available_marathi,
                        previewTotalAmount = null,
                        showRateChartMissingDialog = true
                    )
                CollectionError.DUPLICATE_ENTRY ->
                    state.copy(formError = R.string.err_collection_duplicate_entry)
                CollectionError.RECORD_NOT_FOUND ->
                    state.copy(formError = R.string.err_collection_not_found)
                CollectionError.CANNOT_DELETE_CONFIRMED_COLLECTION ->
                    state.copy(formError = R.string.p9_err_collection_confirmed_cannot_delete)
                CollectionError.ALREADY_REVERSED ->
                    state.copy(formError = R.string.p9_err_collection_already_reversed)
                CollectionError.REASON_REQUIRED ->
                    state.copy(formError = R.string.p9_dialog_reason_required)
                CollectionError.UNAUTHORIZED_ACCESS ->
                    state.copy(formError = R.string.p12_err_unauthorized)
                CollectionError.DATABASE_ERROR ->
                    state.copy(formError = R.string.err_generic_db)
            }
        }
    }

    fun consumeSavedEvent() {
        _formState.update { it.copy(savedCollectionId = null) }
    }

    fun consumeSnackbar() {
        _formState.update { it.copy(snackbarMessageRes = null) }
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

    class Factory(
        private val collectionRepository: MilkCollectionRepository,
        private val customerRepository: CustomerRepository,
        private val settingsRepository: SettingsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MilkCollectionViewModel(
                collectionRepository = collectionRepository,
                customerRepository = customerRepository,
                settingsRepository = settingsRepository
            ) as T
        }
    }
}
