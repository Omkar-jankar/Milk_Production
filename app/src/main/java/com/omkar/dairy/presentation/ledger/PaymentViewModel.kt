package com.omkar.dairy.presentation.ledger

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerFilterOption
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.LedgerError
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.repository.CustomerLedgerRepository
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.repository.PaymentRepository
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

data class PaymentFormUiState(
    val selectedCustomerId: Long? = null,
    val paymentDate: String = DateTimeFormatterUtil.todayIsoDate(),
    val amountInput: String = "",
    val paymentType: PaymentType = PaymentType.REGULAR_PAYMENT,
    val paymentMode: PaymentMode = PaymentMode.CASH,
    val referenceNumber: String = "",
    val remarks: String = "",
    val isSaving: Boolean = false,
    val showConfirmDialog: Boolean = false,
    val showOverpaymentConfirmDialog: Boolean = false,
    @StringRes val errorRes: Int? = null,
    val savedTransaction: LedgerTransaction? = null
)

class PaymentViewModel(
    private val paymentRepository: PaymentRepository,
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

    val recentPayments: StateFlow<List<LedgerTransaction>> = paymentRepository
        .observeRecentPayments(limit = 250)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val _formState = MutableStateFlow(PaymentFormUiState())
    val formState: StateFlow<PaymentFormUiState> = _formState.asStateFlow()

    fun observeCustomerSummary(customerId: Long): Flow<CustomerFinancialSummary?> =
        ledgerRepository.observeCustomerFinancialSummary(customerId)

    fun observePaymentsForCustomer(customerId: Long): Flow<List<LedgerTransaction>> =
        paymentRepository.observePaymentsForCustomer(customerId)

    fun initForm(preselectedCustomerId: Long?) {
        _formState.value = PaymentFormUiState(
            selectedCustomerId = preselectedCustomerId,
            paymentDate = DateTimeFormatterUtil.todayIsoDate()
        )
    }

    fun selectCustomer(customerId: Long) {
        _formState.update { it.copy(selectedCustomerId = customerId, errorRes = null) }
    }

    fun updateDate(isoDate: String) {
        _formState.update { it.copy(paymentDate = isoDate, errorRes = null) }
    }

    fun updateAmount(value: String) {
        _formState.update { it.copy(amountInput = value, errorRes = null) }
    }

    fun updatePaymentType(type: PaymentType) {
        _formState.update { it.copy(paymentType = type, errorRes = null) }
    }

    fun updatePaymentMode(mode: PaymentMode) {
        _formState.update { it.copy(paymentMode = mode, errorRes = null) }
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
        val dateErr = LedgerValidation.validateTransactionDate(state.paymentDate)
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

    fun dismissDialogs() {
        _formState.update {
            it.copy(showConfirmDialog = false, showOverpaymentConfirmDialog = false)
        }
    }

    fun submitPayment(confirmOverpayment: Boolean) {
        val state = _formState.value
        if (state.isSaving) return
        val customerId = state.selectedCustomerId ?: return
        val parsedAmount = LedgerValidation.parsePositiveMoney(state.amountInput) ?: return

        viewModelScope.launch {
            _formState.update {
                it.copy(
                    isSaving = true,
                    showConfirmDialog = false,
                    showOverpaymentConfirmDialog = false,
                    errorRes = null
                )
            }
            when (
                val res = paymentRepository.recordPayment(
                    customerId = customerId,
                    paymentDate = state.paymentDate,
                    amount = parsedAmount,
                    paymentType = state.paymentType,
                    paymentMode = state.paymentMode,
                    referenceNumber = state.referenceNumber,
                    remarks = state.remarks,
                    confirmOverpayment = confirmOverpayment
                )
            ) {
                is LedgerResult.Success -> {
                    _formState.update {
                        it.copy(
                            isSaving = false,
                            savedTransaction = res.data,
                            amountInput = "",
                            referenceNumber = "",
                            remarks = ""
                        )
                    }
                }

                is LedgerResult.Failure -> {
                    if (res.error == LedgerError.OVERPAYMENT_CONFIRMATION_REQUIRED) {
                        _formState.update {
                            it.copy(isSaving = false, showOverpaymentConfirmDialog = true)
                        }
                    } else {
                        _formState.update {
                            it.copy(isSaving = false, errorRes = res.error.toStringRes())
                        }
                    }
                }
            }
        }
    }

    fun consumeSavedTransaction() {
        _formState.update { it.copy(savedTransaction = null) }
    }

    fun consumeError() {
        _formState.update { it.copy(errorRes = null) }
    }

    class Factory(
        private val paymentRepository: PaymentRepository,
        private val ledgerRepository: CustomerLedgerRepository,
        private val customerRepository: CustomerRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PaymentViewModel(paymentRepository, ledgerRepository, customerRepository) as T
        }
    }
}
