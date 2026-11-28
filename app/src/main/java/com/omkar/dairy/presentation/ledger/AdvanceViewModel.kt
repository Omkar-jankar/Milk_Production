package com.omkar.dairy.presentation.ledger

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.AdvanceAdjustment
import com.omkar.dairy.domain.model.AdvanceStatus
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerFilterOption
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.LedgerError
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.repository.AdvanceRepository
import com.omkar.dairy.domain.repository.CustomerLedgerRepository
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.usecase.LedgerValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AdvanceFormUiState(
    val selectedCustomerId: Long? = null,
    val advanceDate: String = DateTimeFormatterUtil.todayIsoDate(),
    val amountInput: String = "",
    val paymentMode: PaymentMode = PaymentMode.CASH,
    val purpose: String = "",
    val referenceNumber: String = "",
    val remarks: String = "",
    val isSaving: Boolean = false,
    val showConfirmDialog: Boolean = false,
    @StringRes val errorRes: Int? = null,
    val savedAdvance: CustomerAdvance? = null
)

data class AdvanceActionUiState(
    val isProcessing: Boolean = false,
    @StringRes val errorRes: Int? = null,
    @StringRes val snackbarMessageRes: Int? = null,
    val pendingOverPayableAdvanceId: Long? = null,
    val pendingOverPayableDate: String = "",
    val pendingOverPayableAmountRaw: String = "",
    val pendingOverPayableRemarks: String? = null
)

class AdvanceViewModel(
    private val advanceRepository: AdvanceRepository,
    private val ledgerRepository: CustomerLedgerRepository,
    customerRepository: CustomerRepository
) : ViewModel() {

    val allCustomers: StateFlow<List<Customer>> = customerRepository
        .observeCustomers(
            CustomerFilterQuery(filterOption = CustomerFilterOption.ALL, limit = 1000)
        )
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val allAdvances: StateFlow<List<CustomerAdvance>> = advanceRepository
        .observeAllAdvances()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val _statusFilter = MutableStateFlow<AdvanceStatus?>(null)
    val statusFilter: StateFlow<AdvanceStatus?> = _statusFilter.asStateFlow()

    private val _formState = MutableStateFlow(AdvanceFormUiState())
    val formState: StateFlow<AdvanceFormUiState> = _formState.asStateFlow()

    private val _actionState = MutableStateFlow(AdvanceActionUiState())
    val actionState: StateFlow<AdvanceActionUiState> = _actionState.asStateFlow()

    fun observeCustomerSummary(customerId: Long): Flow<CustomerFinancialSummary?> =
        ledgerRepository.observeCustomerFinancialSummary(customerId)

    fun observeAdvancesForCustomer(customerId: Long): Flow<List<CustomerAdvance>> =
        advanceRepository.observeAdvancesForCustomer(customerId)

    fun observeAdjustmentsForCustomer(customerId: Long): Flow<List<AdvanceAdjustment>> =
        advanceRepository.observeAdjustmentsForCustomer(customerId)

    fun observeAdjustmentsForAdvance(advanceId: Long): Flow<List<AdvanceAdjustment>> =
        advanceRepository.observeAdjustmentsForAdvance(advanceId)

    fun setStatusFilter(status: AdvanceStatus?) {
        _statusFilter.value = status
    }

    fun initForm(preselectedCustomerId: Long?) {
        _formState.value = AdvanceFormUiState(
            selectedCustomerId = preselectedCustomerId,
            advanceDate = DateTimeFormatterUtil.todayIsoDate()
        )
    }

    fun selectCustomer(customerId: Long) {
        _formState.update { it.copy(selectedCustomerId = customerId, errorRes = null) }
    }

    fun updateDate(isoDate: String) {
        _formState.update { it.copy(advanceDate = isoDate, errorRes = null) }
    }

    fun updateAmount(amount: String) {
        _formState.update { it.copy(amountInput = amount, errorRes = null) }
    }

    fun updatePaymentMode(mode: PaymentMode) {
        _formState.update { it.copy(paymentMode = mode, errorRes = null) }
    }

    fun updatePurpose(purpose: String) {
        _formState.update { it.copy(purpose = purpose, errorRes = null) }
    }

    fun updateReferenceNumber(ref: String) {
        _formState.update { it.copy(referenceNumber = ref, errorRes = null) }
    }

    fun updateRemarks(remarks: String) {
        _formState.update { it.copy(remarks = remarks, errorRes = null) }
    }

    fun requestSaveConfirmation() {
        val state = _formState.value
        if (state.isSaving) return
        if (state.selectedCustomerId == null) {
            _formState.update { it.copy(errorRes = R.string.err_ledger_customer_required) }
            return
        }
        val dateErr = LedgerValidation.validateTransactionDate(state.advanceDate)
        if (dateErr != null) {
            _formState.update { it.copy(errorRes = dateErr.toStringRes()) }
            return
        }
        val amountErr = LedgerValidation.validatePositiveAmountInput(state.amountInput)
        if (amountErr != null) {
            _formState.update { it.copy(errorRes = amountErr.toStringRes()) }
            return
        }
        _formState.update { it.copy(showConfirmDialog = true, errorRes = null) }
    }

    fun dismissFormDialog() {
        _formState.update { it.copy(showConfirmDialog = false) }
    }

    fun saveAdvance() {
        val state = _formState.value
        if (state.isSaving) return
        val customerId = state.selectedCustomerId ?: return
        val parsed = LedgerValidation.parsePositiveMoney(state.amountInput) ?: return

        viewModelScope.launch {
            _formState.update { it.copy(isSaving = true, showConfirmDialog = false, errorRes = null) }
            when (
                val res = advanceRepository.giveAdvance(
                    customerId = customerId,
                    advanceDate = state.advanceDate,
                    amount = parsed,
                    paymentMode = state.paymentMode,
                    purpose = state.purpose,
                    referenceNumber = state.referenceNumber,
                    remarks = state.remarks
                )
            ) {
                is LedgerResult.Success -> {
                    _formState.update {
                        it.copy(
                            isSaving = false,
                            savedAdvance = res.data,
                            amountInput = "",
                            purpose = "",
                            referenceNumber = "",
                            remarks = ""
                        )
                    }
                }

                is LedgerResult.Failure -> {
                    _formState.update {
                        it.copy(isSaving = false, errorRes = res.error.toStringRes())
                    }
                }
            }
        }
    }

    fun adjustAdvance(
        advanceId: Long,
        adjustmentDate: String,
        amountRaw: String,
        remarks: String?,
        confirmOverPayable: Boolean = false
    ) {
        val amountErr = LedgerValidation.validatePositiveAmountInput(amountRaw)
        if (amountErr != null) {
            _actionState.update { it.copy(errorRes = amountErr.toStringRes()) }
            return
        }
        val parsed = LedgerValidation.parsePositiveMoney(amountRaw) ?: return
        val dateErr = LedgerValidation.validateTransactionDate(adjustmentDate)
        if (dateErr != null) {
            _actionState.update { it.copy(errorRes = dateErr.toStringRes()) }
            return
        }

        viewModelScope.launch {
            _actionState.update {
                it.copy(
                    isProcessing = true,
                    errorRes = null,
                    pendingOverPayableAdvanceId = null
                )
            }
            when (
                val res = advanceRepository.adjustAdvance(
                    advanceId = advanceId,
                    adjustmentDate = adjustmentDate,
                    amount = parsed,
                    remarks = remarks,
                    confirmOverPayable = confirmOverPayable
                )
            ) {
                is LedgerResult.Success -> {
                    _actionState.update {
                        it.copy(isProcessing = false, snackbarMessageRes = R.string.msg_advance_adjusted)
                    }
                }

                is LedgerResult.Failure -> {
                    if (res.error == LedgerError.ADJUSTMENT_EXCEEDS_PAYABLE_CONFIRMATION) {
                        _actionState.update {
                            it.copy(
                                isProcessing = false,
                                pendingOverPayableAdvanceId = advanceId,
                                pendingOverPayableDate = adjustmentDate,
                                pendingOverPayableAmountRaw = amountRaw,
                                pendingOverPayableRemarks = remarks
                            )
                        }
                    } else {
                        _actionState.update {
                            it.copy(isProcessing = false, errorRes = res.error.toStringRes())
                        }
                    }
                }
            }
        }
    }

    fun confirmOverPayableAdjustment() {
        val st = _actionState.value
        val advId = st.pendingOverPayableAdvanceId ?: return
        adjustAdvance(
            advanceId = advId,
            adjustmentDate = st.pendingOverPayableDate,
            amountRaw = st.pendingOverPayableAmountRaw,
            remarks = st.pendingOverPayableRemarks,
            confirmOverPayable = true
        )
    }

    fun dismissOverPayableDialog() {
        _actionState.update { it.copy(pendingOverPayableAdvanceId = null) }
    }

    fun closeAdvance(advanceId: Long, remarks: String?) {
        viewModelScope.launch {
            _actionState.update { it.copy(isProcessing = true, errorRes = null) }
            when (val res = advanceRepository.closeAdvance(advanceId, remarks)) {
                is LedgerResult.Success -> {
                    _actionState.update {
                        it.copy(isProcessing = false, snackbarMessageRes = R.string.msg_advance_closed)
                    }
                }

                is LedgerResult.Failure -> {
                    _actionState.update {
                        it.copy(isProcessing = false, errorRes = res.error.toStringRes())
                    }
                }
            }
        }
    }

    fun consumeSavedAdvance() {
        _formState.update { it.copy(savedAdvance = null) }
    }

    fun consumeFormError() {
        _formState.update { it.copy(errorRes = null) }
    }

    fun consumeActionSnackbar() {
        _actionState.update { it.copy(snackbarMessageRes = null) }
    }

    fun consumeActionError() {
        _actionState.update { it.copy(errorRes = null) }
    }

    class Factory(
        private val advanceRepository: AdvanceRepository,
        private val ledgerRepository: CustomerLedgerRepository,
        private val customerRepository: CustomerRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AdvanceViewModel(advanceRepository, ledgerRepository, customerRepository) as T
        }
    }
}
