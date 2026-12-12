package com.omkar.dairy.presentation.customerportal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omkar.dairy.domain.model.AdvanceAdjustment
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerPortalProfile
import com.omkar.dairy.domain.model.CustomerSalarySlip
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.FeedCustomerLedgerDetail
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionWithBalance
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.TenDayCycle
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import com.omkar.dairy.domain.repository.CustomerAuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

enum class CustomerPortalTab {
    OVERVIEW,
    MILK_COLLECTION,
    PAYMENTS,
    LEDGER,
    ADVANCE,
    ANIMAL_FEED,
    STATEMENTS,
    PROFILE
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
    val feedLedgerDetail: FeedCustomerLedgerDetail? = null,
    val selectedTab: CustomerPortalTab = CustomerPortalTab.OVERVIEW,
    val selectedMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val selectedYear: Int = Calendar.getInstance().get(Calendar.YEAR),
    val selectedCycle: TenDayCycle = currentDefaultCycle(),
    val monthlyStatement: MonthlyCustomerStatementData? = null,
    val tenDaySlip: TenDayMilkSlipData? = null,
    val isStatementLoading: Boolean = false,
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
    val selectedMonth: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val selectedYear: Int = Calendar.getInstance().get(Calendar.YEAR),
    val selectedCycle: TenDayCycle = currentDefaultCycle(),
    val monthlyStatement: MonthlyCustomerStatementData? = null,
    val tenDaySlip: TenDayMilkSlipData? = null,
    val isStatementLoading: Boolean = false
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
    private val customerAuthRepository: CustomerAuthRepository
) : ViewModel() {

    private val _selectionState = MutableStateFlow(PortalSelectionState())
    private val _loggedOut = MutableStateFlow(false)
    val loggedOut: StateFlow<Boolean> = _loggedOut.asStateFlow()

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

    val uiState: StateFlow<CustomerPortalUiState> = combine(
        primaryBundleFlow,
        secondaryBundleFlow,
        _selectionState
    ) { primary, secondary, sel ->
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
            feedLedgerDetail = secondary.feedLedgerDetail,
            selectedTab = sel.selectedTab,
            selectedMonth = sel.selectedMonth,
            selectedYear = sel.selectedYear,
            selectedCycle = sel.selectedCycle,
            monthlyStatement = sel.monthlyStatement,
            tenDaySlip = sel.tenDaySlip,
            isStatementLoading = sel.isStatementLoading,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CustomerPortalUiState()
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

    fun loadStatementsAndSlip() {
        val sel = _selectionState.value
        val (startIso, endIso) = resolveCycleDateRange(sel.selectedYear, sel.selectedMonth, sel.selectedCycle)
        viewModelScope.launch {
            _selectionState.update { it.copy(isStatementLoading = true) }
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

    fun logout() {
        viewModelScope.launch {
            customerAuthRepository.logoutCustomer(lockedByInactivity = false)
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
        private val customerAuthRepository: CustomerAuthRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CustomerDashboardViewModel(customerAuthRepository) as T
        }
    }
}
