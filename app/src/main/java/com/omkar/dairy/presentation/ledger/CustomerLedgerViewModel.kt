package com.omkar.dairy.presentation.ledger

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerLedgerSummaryRow
import com.omkar.dairy.domain.model.CustomerStatementData
import com.omkar.dairy.domain.model.LedgerCustomerStatusFilter
import com.omkar.dairy.domain.model.LedgerAuditLog
import com.omkar.dairy.domain.model.LedgerBalanceFilter
import com.omkar.dairy.domain.model.LedgerDateFilter
import com.omkar.dairy.domain.model.LedgerError
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.LedgerTransactionWithBalance
import com.omkar.dairy.domain.model.ManualAdjustmentType
import com.omkar.dairy.domain.model.MonthlyDairyFinancialSummary
import com.omkar.dairy.domain.repository.CustomerLedgerRepository
import com.omkar.dairy.domain.usecase.LedgerValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal

@StringRes
fun LedgerError.toStringRes(): Int = when (this) {
    LedgerError.CUSTOMER_REQUIRED -> R.string.err_ledger_customer_required
    LedgerError.CUSTOMER_NOT_FOUND -> R.string.err_ledger_customer_not_found
    LedgerError.INVALID_AMOUNT -> R.string.err_ledger_invalid_amount
    LedgerError.AMOUNT_MUST_BE_POSITIVE -> R.string.err_ledger_amount_positive
    LedgerError.INVALID_DATE -> R.string.err_ledger_invalid_date
    LedgerError.FUTURE_DATE_NOT_ALLOWED -> R.string.err_ledger_future_date
    LedgerError.INVALID_DATE_RANGE -> R.string.err_ledger_invalid_date_range
    LedgerError.PAYMENT_MODE_REQUIRED -> R.string.err_ledger_payment_mode_required
    LedgerError.DUPLICATE_PAYMENT_SUBMISSION -> R.string.err_ledger_duplicate_payment
    LedgerError.OVERPAYMENT_CONFIRMATION_REQUIRED -> R.string.confirm_overpayment_message
    LedgerError.NO_ACTIVE_ADVANCE_FOR_RETURN -> R.string.err_ledger_no_active_advance
    LedgerError.RETURN_EXCEEDS_REMAINING_ADVANCE -> R.string.err_ledger_return_exceeds_advance
    LedgerError.ADVANCE_NOT_FOUND -> R.string.err_ledger_advance_not_found
    LedgerError.ADVANCE_ALREADY_CLOSED -> R.string.err_ledger_advance_closed
    LedgerError.ADJUSTMENT_EXCEEDS_REMAINING_ADVANCE -> R.string.err_ledger_adjust_exceeds_advance
    LedgerError.ADJUSTMENT_EXCEEDS_PAYABLE_CONFIRMATION -> R.string.confirm_over_payable_adjust_message
    LedgerError.REASON_REQUIRED -> R.string.err_ledger_reason_required
    LedgerError.TRANSACTION_NOT_FOUND -> R.string.err_ledger_tx_not_found
    LedgerError.TRANSACTION_ALREADY_REVERSED -> R.string.err_ledger_tx_already_reversed
    LedgerError.CANNOT_REVERSE_COLLECTION_DIRECTLY -> R.string.err_ledger_cannot_reverse_milk
    LedgerError.ADVANCE_HAS_ADJUSTMENTS_CANNOT_REVERSE -> R.string.err_ledger_advance_has_adjustments
    LedgerError.UNAUTHORIZED_ACCESS -> R.string.p12_err_unauthorized
    LedgerError.DATABASE_ERROR -> R.string.err_database_generic
}

data class LedgerListFilterState(
    val searchQuery: String = "",
    val villageFilter: String = "ALL",
    val statusFilter: LedgerCustomerStatusFilter = LedgerCustomerStatusFilter.ALL,
    val balanceFilter: LedgerBalanceFilter = LedgerBalanceFilter.ALL,
    val dateFilter: LedgerDateFilter = LedgerDateFilter.ALL,
    val customStartDate: String = "",
    val customEndDate: String = ""
)

data class LedgerDetailFilterState(
    val dateFilter: LedgerDateFilter = LedgerDateFilter.ALL,
    val customStartDate: String = "",
    val customEndDate: String = ""
)

data class LedgerActionUiState(
    val isProcessing: Boolean = false,
    @StringRes val errorRes: Int? = null,
    @StringRes val snackbarMessageRes: Int? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class CustomerLedgerViewModel(
    private val ledgerRepository: CustomerLedgerRepository
) : ViewModel() {

    private val _listFilter = MutableStateFlow(LedgerListFilterState())
    val listFilter: StateFlow<LedgerListFilterState> = _listFilter.asStateFlow()

    private val _detailFilter = MutableStateFlow(LedgerDetailFilterState())
    val detailFilter: StateFlow<LedgerDetailFilterState> = _detailFilter.asStateFlow()

    private val _actionState = MutableStateFlow(LedgerActionUiState())
    val actionState: StateFlow<LedgerActionUiState> = _actionState.asStateFlow()

    private val initialMonthRange = LedgerValidation.resolveDateRange(LedgerDateFilter.THIS_MONTH)
    private val _monthlyRange = MutableStateFlow(
        (initialMonthRange.first ?: DateTimeFormatterUtil.todayIsoDate()) to
            (initialMonthRange.second ?: DateTimeFormatterUtil.todayIsoDate())
    )
    val monthlyRange: StateFlow<Pair<String, String>> = _monthlyRange.asStateFlow()

    private val baseRowsForList: Flow<List<CustomerLedgerSummaryRow>> = _listFilter
        .map { Triple(it.dateFilter, it.customStartDate, it.customEndDate) }
        .distinctUntilChanged()
        .flatMapLatest { (dateFilter, customStart, customEnd) ->
            val (s, e) = LedgerValidation.resolveDateRange(
                filter = dateFilter,
                customStartIso = customStart,
                customEndIso = customEnd
            )
            ledgerRepository.observeCustomerLedgerSummaries(startDate = s, endDate = e)
        }
        .shareIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            replay = 1
        )

    val availableVillages: StateFlow<List<String>> = baseRowsForList
        .map { rows ->
            rows.mapNotNull { it.customer.village.trim().takeIf { v -> v.isNotEmpty() } }
                .distinctBy { it.lowercase() }
                .sorted()
        }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val filteredLedgerRows: StateFlow<List<CustomerLedgerSummaryRow>> = combine(
        baseRowsForList,
        _listFilter
    ) { rows, filter ->
        val q = filter.searchQuery.trim()
        rows.filter { row ->
            val matchesQuery = q.isEmpty() ||
                row.customer.customerName.contains(q, ignoreCase = true) ||
                row.customer.customerCode.contains(q, ignoreCase = true) ||
                row.customer.mobileNumber.contains(q, ignoreCase = true)
            val matchesVillage = filter.villageFilter == "ALL" ||
                row.customer.village.equals(filter.villageFilter, ignoreCase = true)
            val matchesStatus = when (filter.statusFilter) {
                LedgerCustomerStatusFilter.ALL -> true
                LedgerCustomerStatusFilter.ACTIVE -> row.customer.status.name == "ACTIVE"
                LedgerCustomerStatusFilter.INACTIVE -> row.customer.status.name == "INACTIVE"
            }
            val matchesBalance = when (filter.balanceFilter) {
                LedgerBalanceFilter.ALL -> true
                LedgerBalanceFilter.OUTSTANDING_ONLY -> row.outstandingBalance.compareTo(BigDecimal.ZERO) > 0
                LedgerBalanceFilter.ADVANCE_ONLY -> row.advanceBalance.compareTo(BigDecimal.ZERO) > 0
            }
            matchesQuery && matchesVillage && matchesStatus && matchesBalance
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    val monthlySummary: StateFlow<MonthlyDairyFinancialSummary?> = _monthlyRange
        .flatMapLatest { (start, end) ->
            ledgerRepository.observeMonthlySummary(start, end)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = null
        )

    fun observeCustomerSummary(customerId: Long): Flow<CustomerFinancialSummary?> =
        ledgerRepository.observeCustomerFinancialSummary(customerId)

    fun observeCustomerTransactions(customerId: Long): Flow<List<LedgerTransactionWithBalance>> {
        return combine(
            ledgerRepository.observeCustomerTransactionsWithBalance(customerId),
            _detailFilter
        ) { allRows, filter ->
            val (s, e) = LedgerValidation.resolveDateRange(
                filter = filter.dateFilter,
                customStartIso = filter.customStartDate,
                customEndIso = filter.customEndDate
            )
            if (s == null && e == null) {
                allRows
            } else {
                allRows.filter { row ->
                    val d = row.transaction.transactionDate
                    (s == null || d >= s) && (e == null || d <= e)
                }
            }
        }
    }

    fun observeCustomerAudits(customerId: Long): Flow<List<LedgerAuditLog>> =
        ledgerRepository.observeCustomerAudits(customerId)

    fun updateSearchQuery(query: String) {
        _listFilter.update { it.copy(searchQuery = query) }
    }

    fun updateVillageFilter(village: String) {
        _listFilter.update { it.copy(villageFilter = village) }
    }

    fun updateStatusFilter(status: LedgerCustomerStatusFilter) {
        _listFilter.update { it.copy(statusFilter = status) }
    }

    fun updateBalanceFilter(balanceFilter: LedgerBalanceFilter) {
        _listFilter.update { it.copy(balanceFilter = balanceFilter) }
    }

    fun updateListDateFilter(dateFilter: LedgerDateFilter, customStart: String = "", customEnd: String = "") {
        _listFilter.update {
            it.copy(
                dateFilter = dateFilter,
                customStartDate = if (customStart.isNotEmpty()) customStart else it.customStartDate,
                customEndDate = if (customEnd.isNotEmpty()) customEnd else it.customEndDate
            )
        }
    }

    fun resetListFilters() {
        _listFilter.value = LedgerListFilterState()
    }

    fun updateDetailDateFilter(dateFilter: LedgerDateFilter, customStart: String = "", customEnd: String = "") {
        _detailFilter.update {
            it.copy(
                dateFilter = dateFilter,
                customStartDate = if (customStart.isNotEmpty()) customStart else it.customStartDate,
                customEndDate = if (customEnd.isNotEmpty()) customEnd else it.customEndDate
            )
        }
    }

    fun resetDetailDateFilter() {
        _detailFilter.value = LedgerDetailFilterState()
    }

    fun setMonthlyRange(startDate: String, endDate: String) {
        if (DateTimeFormatterUtil.isValidIsoDate(startDate) &&
            DateTimeFormatterUtil.isValidIsoDate(endDate) &&
            startDate <= endDate
        ) {
            _monthlyRange.value = startDate to endDate
        } else {
            _actionState.update { it.copy(errorRes = R.string.err_ledger_invalid_date_range) }
        }
    }

    fun setMonthlyPreset(filter: LedgerDateFilter) {
        val (s, e) = LedgerValidation.resolveDateRange(filter)
        if (s != null && e != null) {
            _monthlyRange.value = s to e
        }
    }

    fun recordManualAdjustment(
        customerId: Long,
        dateIso: String,
        adjustmentType: ManualAdjustmentType,
        amountRaw: String,
        reason: String,
        remarks: String?
    ) {
        val amountErr = LedgerValidation.validatePositiveAmountInput(amountRaw)
        if (amountErr != null) {
            _actionState.update { it.copy(errorRes = amountErr.toStringRes()) }
            return
        }
        val parsedAmount = LedgerValidation.parsePositiveMoney(amountRaw) ?: return
        if (reason.trim().isEmpty()) {
            _actionState.update { it.copy(errorRes = R.string.err_ledger_reason_required) }
            return
        }

        viewModelScope.launch {
            _actionState.update { it.copy(isProcessing = true, errorRes = null) }
            when (
                val res = ledgerRepository.recordManualAdjustment(
                    customerId = customerId,
                    adjustmentDate = dateIso,
                    adjustmentType = adjustmentType,
                    amount = parsedAmount,
                    reason = reason,
                    remarks = remarks
                )
            ) {
                is LedgerResult.Success -> _actionState.update {
                    it.copy(isProcessing = false, snackbarMessageRes = R.string.msg_manual_adjustment_saved)
                }

                is LedgerResult.Failure -> _actionState.update {
                    it.copy(isProcessing = false, errorRes = res.error.toStringRes())
                }
            }
        }
    }

    fun reverseTransaction(transactionId: Long, reason: String) {
        if (reason.trim().isEmpty()) {
            _actionState.update { it.copy(errorRes = R.string.err_ledger_reason_required) }
            return
        }
        viewModelScope.launch {
            _actionState.update { it.copy(isProcessing = true, errorRes = null) }
            when (val res = ledgerRepository.reverseTransaction(transactionId, reason)) {
                is LedgerResult.Success -> _actionState.update {
                    it.copy(isProcessing = false, snackbarMessageRes = R.string.msg_transaction_reversed)
                }

                is LedgerResult.Failure -> _actionState.update {
                    it.copy(isProcessing = false, errorRes = res.error.toStringRes())
                }
            }
        }
    }

    fun correctTransaction(
        originalTransactionId: Long,
        newDate: String,
        newAmountRaw: String,
        newReason: String
    ) {
        val amountErr = LedgerValidation.validatePositiveAmountInput(newAmountRaw)
        if (amountErr != null) {
            _actionState.update { it.copy(errorRes = amountErr.toStringRes()) }
            return
        }
        val parsed = LedgerValidation.parsePositiveMoney(newAmountRaw) ?: return
        if (newReason.trim().isEmpty()) {
            _actionState.update { it.copy(errorRes = R.string.err_ledger_reason_required) }
            return
        }

        viewModelScope.launch {
            _actionState.update { it.copy(isProcessing = true, errorRes = null) }
            when (
                val res = ledgerRepository.correctManualOrPaymentTransaction(
                    originalTransactionId = originalTransactionId,
                    newDate = newDate,
                    newAmount = parsed,
                    newReasonOrRemarks = newReason
                )
            ) {
                is LedgerResult.Success -> _actionState.update {
                    it.copy(isProcessing = false, snackbarMessageRes = R.string.msg_transaction_corrected)
                }

                is LedgerResult.Failure -> _actionState.update {
                    it.copy(isProcessing = false, errorRes = res.error.toStringRes())
                }
            }
        }
    }

    suspend fun loadStatementData(
        customerId: Long,
        startDate: String? = null,
        endDate: String? = null
    ): CustomerStatementData? {
        return ledgerRepository.getCustomerStatementData(customerId, startDate, endDate)
    }

    fun consumeSnackbar() {
        _actionState.update { it.copy(snackbarMessageRes = null) }
    }

    fun consumeError() {
        _actionState.update { it.copy(errorRes = null) }
    }

    class Factory(
        private val ledgerRepository: CustomerLedgerRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CustomerLedgerViewModel(ledgerRepository) as T
        }
    }
}
