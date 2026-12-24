package com.omkar.dairy.presentation.customerportal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omkar.dairy.domain.model.AdvanceAdjustment
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerCloudSlipMetadata
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerPortalProfile
import com.omkar.dairy.domain.model.CustomerSalarySlip
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.FeedCustomerLedgerDetail
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionWithBalance
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.TenDayCycle
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import com.omkar.dairy.domain.repository.CustomerAuthRepository
import com.omkar.dairy.domain.repository.HelplineConfig
import com.omkar.dairy.domain.repository.HelplineConfigRepository
import com.omkar.dairy.domain.repository.SyncRepository
import com.omkar.dairy.utils.ConnectivityMonitor
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Locale

enum class CustomerPortalTab {
    OVERVIEW,
    MILK_COLLECTION,
    PAYMENTS,
    SELF_EXPENSE,
    LEDGER,
    ADVANCE,
    ANIMAL_FEED,
    STATEMENTS,
    PROFILE
}

data class CustomerDateMilkSummary(
    val selectedDateIso: String = DateTimeFormatterUtil.todayIsoDate(),
    val isToday: Boolean = true,
    val cowMorningLiters: Double = 0.0,
    val cowEveningLiters: Double = 0.0,
    val cowTotalLiters: Double = 0.0,
    val buffaloMorningLiters: Double = 0.0,
    val buffaloEveningLiters: Double = 0.0,
    val buffaloTotalLiters: Double = 0.0,
    val totalMilkLiters: Double = 0.0,
    val cowEntries: List<MilkCollection> = emptyList(),
    val buffaloEntries: List<MilkCollection> = emptyList()
) {
    val hasAnyEntries: Boolean
        get() = cowEntries.isNotEmpty() || buffaloEntries.isNotEmpty()
}

fun computeCustomerDateMilkSummary(
    collections: List<MilkCollection>,
    selectedDateIso: String,
    todayIso: String = DateTimeFormatterUtil.todayIsoDate()
): CustomerDateMilkSummary {
    val entryOrder = compareBy<MilkCollection> {
        if (it.session == CollectionSession.MORNING) 0 else 1
    }.thenByDescending { it.createdAt }
        .thenByDescending { it.collectionId }

    val cowEntries = ArrayList<MilkCollection>()
    val buffaloEntries = ArrayList<MilkCollection>()
    var cowMorning = 0.0
    var cowEvening = 0.0
    var buffaloMorning = 0.0
    var buffaloEvening = 0.0

    for (item in collections) {
        if (item.isDeleted || item.isReversed || item.collectionDate != selectedDateIso) continue
        if (item.milkType == MilkType.COW) {
            cowEntries.add(item)
            if (item.session == CollectionSession.MORNING) cowMorning += item.liters else cowEvening += item.liters
        } else if (item.milkType == MilkType.BUFFALO) {
            buffaloEntries.add(item)
            if (item.session == CollectionSession.MORNING) buffaloMorning += item.liters else buffaloEvening += item.liters
        }
    }
    cowEntries.sortWith(entryOrder)
    buffaloEntries.sortWith(entryOrder)

    val cowTotal = cowMorning + cowEvening
    val buffaloTotal = buffaloMorning + buffaloEvening

    return CustomerDateMilkSummary(
        selectedDateIso = selectedDateIso,
        isToday = selectedDateIso == todayIso,
        cowMorningLiters = cowMorning,
        cowEveningLiters = cowEvening,
        cowTotalLiters = cowTotal,
        buffaloMorningLiters = buffaloMorning,
        buffaloEveningLiters = buffaloEvening,
        buffaloTotalLiters = buffaloTotal,
        totalMilkLiters = cowTotal + buffaloTotal,
        cowEntries = cowEntries,
        buffaloEntries = buffaloEntries
    )
}

data class CustomerPortalUiState(
    val profile: CustomerPortalProfile? = null,
    val financialSummary: CustomerFinancialSummary? = null,
    val collections: List<MilkCollection> = emptyList(),
    val payments: List<LedgerTransaction> = emptyList(),
    val ledgerTransactions: List<LedgerTransactionWithBalance> = emptyList(),
    val advances: List<CustomerAdvance> = emptyList(),
    val advanceAdjustments: List<AdvanceAdjustment> = emptyList(),
    val receipts: List<ReceiptRecord> = emptyList(),
    val salarySlips: List<CustomerSalarySlip> = emptyList(),
    val cloudSlips: List<CustomerCloudSlipMetadata> = emptyList(),
    val feedLedgerDetail: FeedCustomerLedgerDetail? = null,
    val selectedTab: CustomerPortalTab = CustomerPortalTab.OVERVIEW,
    val selectedDateIso: String = DateTimeFormatterUtil.todayIsoDate(),
    val todayIso: String = DateTimeFormatterUtil.todayIsoDate(),
    val dateMilkSummary: CustomerDateMilkSummary = CustomerDateMilkSummary(),
    val selectedMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val selectedYear: Int = Calendar.getInstance().get(Calendar.YEAR),
    val selectedCycle: TenDayCycle = currentDefaultCycle(),
    val monthlyStatement: MonthlyCustomerStatementData? = null,
    val tenDaySlip: TenDayMilkSlipData? = null,
    val isStatementLoading: Boolean = false,
    val isOnline: Boolean = true,
    val isSyncing: Boolean = false,
    val lastSyncedAt: Long? = null,
    val isLoading: Boolean = true
)

private data class PortalPrimaryBundle(
    val profile: CustomerPortalProfile?,
    val summary: CustomerFinancialSummary?,
    val collections: List<MilkCollection>,
    val payments: List<LedgerTransaction>,
    val ledgerTransactions: List<LedgerTransactionWithBalance>
)

private data class PortalSecondaryBundle(
    val advances: List<CustomerAdvance>,
    val adjustments: List<AdvanceAdjustment>,
    val receipts: List<ReceiptRecord>,
    val salarySlips: List<CustomerSalarySlip>,
    val feedLedgerDetail: FeedCustomerLedgerDetail?
)

private data class PortalSelectionState(
    val selectedTab: CustomerPortalTab = CustomerPortalTab.OVERVIEW,
    val selectedDateIso: String = DateTimeFormatterUtil.todayIsoDate(),
    val todayIso: String = DateTimeFormatterUtil.todayIsoDate(),
    val selectedMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val selectedYear: Int = Calendar.getInstance().get(Calendar.YEAR),
    val selectedCycle: TenDayCycle = currentDefaultCycle(),
    val monthlyStatement: MonthlyCustomerStatementData? = null,
    val tenDaySlip: TenDayMilkSlipData? = null,
    val isStatementLoading: Boolean = false,
    val isOnline: Boolean = true,
    val isSyncing: Boolean = false,
    val lastSyncedAt: Long? = null
)

private fun currentDefaultCycle(): TenDayCycle {
    val day = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
    return when {
        day <= 10 -> TenDayCycle.CYCLE_1_TO_10
        day <= 20 -> TenDayCycle.CYCLE_11_TO_20
        else -> TenDayCycle.CYCLE_21_TO_END
    }
}

class CustomerDashboardViewModel(
    private val customerAuthRepository: CustomerAuthRepository,
    private val syncRepository: SyncRepository? = null,
    private val connectivityMonitor: ConnectivityMonitor? = null,
    private val todayProvider: () -> String = { DateTimeFormatterUtil.todayIsoDate() },
    helplineConfigRepository: HelplineConfigRepository? = null
) : ViewModel() {

    val helplineConfig: StateFlow<HelplineConfig?> =
        (helplineConfigRepository?.observeHelpline() ?: flowOf(null))
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = null
            )

    private val _selectionState = MutableStateFlow(
        todayProvider().let { today ->
            PortalSelectionState(
                selectedDateIso = today,
                todayIso = today,
                isOnline = connectivityMonitor?.isCurrentlyOnline() ?: true
            )
        }
    )
    private val _loggedOut = MutableStateFlow(false)
    val loggedOut: StateFlow<Boolean> = _loggedOut.asStateFlow()

    init {
        connectivityMonitor?.let { monitor ->
            viewModelScope.launch {
                var wasOffline: Boolean? = null
                monitor.observeIsOnline().collect { online ->
                    _selectionState.update { it.copy(isOnline = online) }
                    if (wasOffline == true && online) {
                        triggerManualRefresh()
                    }
                    wasOffline = !online
                }
            }
        }
        syncRepository?.let { repo ->
            viewModelScope.launch {
                repo.observeSyncSummary().collect { summary ->
                    _selectionState.update { sel ->
                        sel.copy(
                            lastSyncedAt = summary.lastSuccessfulSyncAt ?: sel.lastSyncedAt
                        )
                    }
                }
            }
        }
    }

    private val primaryBundleFlow = combine(
        customerAuthRepository.observeMyPortalProfile(),
        customerAuthRepository.observeMyFinancialSummary(),
        customerAuthRepository.observeMyMilkCollections(),
        customerAuthRepository.observeMyPayments(),
        customerAuthRepository.observeMyLedgerTransactions()
    ) { profile, summary, collections, payments, ledger ->
        PortalPrimaryBundle(
            profile = profile,
            summary = summary,
            collections = collections,
            payments = payments,
            ledgerTransactions = ledger
        )
    }

    private val secondaryBundleFlow = combine(
        customerAuthRepository.observeMyAdvances(),
        customerAuthRepository.observeMyAdvanceAdjustments(),
        customerAuthRepository.observeMyReceipts(),
        customerAuthRepository.observeMySalarySlips(),
        customerAuthRepository.observeMyFeedLedgerDetail()
    ) { advances, adjustments, receipts, salarySlips, feedLedgerDetail ->
        PortalSecondaryBundle(
            advances = advances,
            adjustments = adjustments,
            receipts = receipts,
            salarySlips = salarySlips,
            feedLedgerDetail = feedLedgerDetail
        )
    }

    private val dateSummaryFlow = combine(
        primaryBundleFlow.map { it.collections }.distinctUntilChanged(),
        _selectionState.map { it.selectedDateIso to it.todayIso }.distinctUntilChanged()
    ) { collections, (selectedDateIso, todayIso) ->
        computeCustomerDateMilkSummary(
            collections = collections,
            selectedDateIso = selectedDateIso,
            todayIso = todayIso
        )
    }.distinctUntilChanged()

    val uiState: StateFlow<CustomerPortalUiState> = combine(
        primaryBundleFlow,
        secondaryBundleFlow,
        customerAuthRepository.observeMyCloudSlips(),
        _selectionState,
        dateSummaryFlow
    ) { primary, secondary, cloudSlips, sel, dateSummary ->
        CustomerPortalUiState(
            profile = primary.profile,
            financialSummary = primary.summary,
            collections = primary.collections,
            payments = primary.payments,
            ledgerTransactions = primary.ledgerTransactions,
            advances = secondary.advances,
            advanceAdjustments = secondary.adjustments,
            receipts = secondary.receipts,
            salarySlips = secondary.salarySlips,
            cloudSlips = cloudSlips,
            feedLedgerDetail = secondary.feedLedgerDetail,
            selectedTab = sel.selectedTab,
            selectedDateIso = sel.selectedDateIso,
            todayIso = sel.todayIso,
            dateMilkSummary = dateSummary,
            selectedMonth = sel.selectedMonth,
            selectedYear = sel.selectedYear,
            selectedCycle = sel.selectedCycle,
            monthlyStatement = sel.monthlyStatement,
            tenDaySlip = sel.tenDaySlip,
            isStatementLoading = sel.isStatementLoading,
            isOnline = sel.isOnline,
            isSyncing = sel.isSyncing,
            lastSyncedAt = sel.lastSyncedAt,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = todayProvider().let { today ->
            CustomerPortalUiState(
                selectedDateIso = today,
                todayIso = today,
                dateMilkSummary = CustomerDateMilkSummary(selectedDateIso = today, isToday = true),
                isOnline = connectivityMonitor?.isCurrentlyOnline() ?: true
            )
        }
    )

    fun selectTab(tab: CustomerPortalTab) {
        _selectionState.update { it.copy(selectedTab = tab) }
        if (tab == CustomerPortalTab.STATEMENTS &&
            _selectionState.value.monthlyStatement == null &&
            _selectionState.value.tenDaySlip == null
        ) {
            loadStatementsAndSlip()
        }
    }

    fun navigateHomeToOverview() {
        _selectionState.update { it.copy(selectedTab = CustomerPortalTab.OVERVIEW) }
    }

    fun selectDate(isoDate: String) {
        val trimmed = isoDate.trim()
        if (trimmed.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) {
            _selectionState.update {
                it.copy(
                    selectedDateIso = trimmed,
                    todayIso = todayProvider()
                )
            }
        }
    }

    fun selectToday() {
        val today = todayProvider()
        _selectionState.update {
            it.copy(
                selectedDateIso = today,
                todayIso = today
            )
        }
    }

    fun resetToTodayOnOpen() {
        val today = todayProvider()
        _selectionState.update {
            it.copy(
                selectedTab = CustomerPortalTab.OVERVIEW,
                selectedDateIso = today,
                todayIso = today
            )
        }
    }

    fun triggerManualRefresh() {
        if (_selectionState.value.isSyncing) return
        viewModelScope.launch {
            _selectionState.update { it.copy(isSyncing = true) }
            try {
                syncRepository?.triggerSyncNow()
                customerAuthRepository.refreshMyCloudSlips()
            } finally {
                _selectionState.update {
                    it.copy(
                        isSyncing = false,
                        lastSyncedAt = System.currentTimeMillis()
                    )
                }
            }
        }
    }

    fun shiftMonth(delta: Int) {
        val current = _selectionState.value
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, current.selectedYear)
            set(Calendar.MONTH, current.selectedMonth - 1)
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, delta)
        }
        _selectionState.update {
            it.copy(
                selectedMonth = cal.get(Calendar.MONTH) + 1,
                selectedYear = cal.get(Calendar.YEAR)
            )
        }
        loadStatementsAndSlip()
    }

    fun selectCycle(cycle: TenDayCycle) {
        _selectionState.update { it.copy(selectedCycle = cycle) }
        loadStatementsAndSlip()
    }

    fun loadStatementsAndSlip(refreshCloudSlips: Boolean = false) {
        val sel = _selectionState.value
        val (startIso, endIso) = resolveCycleDateRange(sel.selectedYear, sel.selectedMonth, sel.selectedCycle)
        viewModelScope.launch {
            _selectionState.update { it.copy(isStatementLoading = true) }
            if (refreshCloudSlips) {
                customerAuthRepository.refreshMyCloudSlips()
            }
            val monthlyRes = customerAuthRepository.getMyMonthlyStatement(sel.selectedMonth, sel.selectedYear)
            val slipRes = customerAuthRepository.getMyTenDaySlip(startIso, endIso)
            _selectionState.update {
                it.copy(
                    monthlyStatement = (monthlyRes as? DomainResult.Success)?.data,
                    tenDaySlip = (slipRes as? DomainResult.Success)?.data,
                    isStatementLoading = false
                )
            }
        }
    }

    fun downloadAndOpenCloudSlip(
        slipId: String,
        onReady: (File?) -> Unit
    ) {
        viewModelScope.launch {
            val res = customerAuthRepository.downloadMyCloudSlipPdf(slipId)
            onReady((res as? DomainResult.Success)?.data)
        }
    }

    fun exportCloudSlipCopy(
        context: android.content.Context,
        slipId: String,
        destinationUri: android.net.Uri,
        onComplete: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val res = customerAuthRepository.downloadMyCloudSlipPdf(slipId)
            val file = (res as? DomainResult.Success)?.data
            val ok = if (file != null && file.exists()) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                            file.inputStream().use { input -> input.copyTo(out) }
                        } != null
                    }.getOrDefault(false)
                }
            } else {
                false
            }
            onComplete(ok)
        }
    }

    fun logout() {
        viewModelScope.launch {
            customerAuthRepository.logoutCustomer(lockedByInactivity = false)
            val today = todayProvider()
            _selectionState.value = PortalSelectionState(
                selectedDateIso = today,
                todayIso = today,
                isOnline = connectivityMonitor?.isCurrentlyOnline() ?: true
            )
            _loggedOut.value = true
        }
    }

    fun consumeLoggedOut() {
        _loggedOut.value = false
    }

    private fun resolveCycleDateRange(year: Int, month: Int, cycle: TenDayCycle): Pair<String, String> {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val (startDay, endDay) = when (cycle) {
            TenDayCycle.CYCLE_1_TO_10 -> 1 to minOf(10, maxDay)
            TenDayCycle.CYCLE_11_TO_20 -> minOf(11, maxDay) to minOf(20, maxDay)
            TenDayCycle.CYCLE_21_TO_END -> minOf(21, maxDay) to maxDay
            TenDayCycle.FULL_MONTH -> 1 to maxDay
        }
        val start = String.format(Locale.US, "%04d-%02d-%02d", year, month, startDay)
        val end = String.format(Locale.US, "%04d-%02d-%02d", year, month, endDay)
        return start to end
    }

    class Factory(
        private val customerAuthRepository: CustomerAuthRepository,
        private val syncRepository: SyncRepository? = null,
        private val connectivityMonitor: ConnectivityMonitor? = null,
        private val helplineConfigRepository: HelplineConfigRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CustomerDashboardViewModel(
                customerAuthRepository = customerAuthRepository,
                syncRepository = syncRepository,
                connectivityMonitor = connectivityMonitor,
                helplineConfigRepository = helplineConfigRepository
            ) as T
        }
    }
}
