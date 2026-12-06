package com.omkar.dairy.presentation.operations

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.AnimalFeedSale
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.MilkSale
import com.omkar.dairy.domain.model.MilkSaleBuyerType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.repository.OperationsRepository
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode

data class FeedFormUiState(
    val selectedCustomerId: Long? = null,
    val saleDate: String = DateTimeFormatterUtil.todayIsoDate(),
    val feedItemName: String = "",
    val quantityInput: String = "1",
    val unit: FeedUnit = FeedUnit.BAGS,
    val rateInput: String = "",
    val settlementMode: FeedSettlementMode = FeedSettlementMode.DEDUCT_FROM_BILL,
    val remarks: String = "",
    val isSaving: Boolean = false,
    @StringRes val errorRes: Int? = null
) {
    val computedTotal: BigDecimal
        get() {
            val qty = quantityInput.trim().toDoubleOrNull() ?: 0.0
            val rate = rateInput.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
            if (qty <= 0.0 || rate <= BigDecimal.ZERO) return BigDecimal.ZERO.setScale(2)
            return BigDecimal.valueOf(qty).multiply(rate).setScale(2, RoundingMode.HALF_UP)
        }
}

data class MilkSaleFormUiState(
    val saleDate: String = DateTimeFormatterUtil.todayIsoDate(),
    val session: CollectionSession = CollectionSession.MORNING,
    val milkType: MilkType = MilkType.COW,
    val buyerType: MilkSaleBuyerType = MilkSaleBuyerType.RETAIL,
    val buyerName: String = "",
    val buyerMobile: String = "",
    val litersInput: String = "",
    val rateInput: String = "",
    val paymentMode: PaymentMode = PaymentMode.CASH,
    val isPaid: Boolean = true,
    val remarks: String = "",
    val isSaving: Boolean = false,
    @StringRes val errorRes: Int? = null
) {
    val computedTotal: BigDecimal
        get() {
            val liters = litersInput.trim().toDoubleOrNull() ?: 0.0
            val rate = rateInput.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
            if (liters <= 0.0 || rate <= BigDecimal.ZERO) return BigDecimal.ZERO.setScale(2)
            return BigDecimal.valueOf(liters).multiply(rate).setScale(2, RoundingMode.HALF_UP)
        }
}

data class ExpenseFormUiState(
    val expenseDate: String = DateTimeFormatterUtil.todayIsoDate(),
    val category: ExpenseCategory = ExpenseCategory.ELECTRICITY,
    val title: String = "",
    val amountInput: String = "",
    val paymentMode: PaymentMode = PaymentMode.CASH,
    val paidTo: String = "",
    val remarks: String = "",
    val isSaving: Boolean = false,
    @StringRes val errorRes: Int? = null
)

class OperationsViewModel(
    private val operationsRepository: OperationsRepository,
    customerRepository: CustomerRepository
) : ViewModel() {

    val allCustomers: StateFlow<List<Customer>> = customerRepository.observeActiveCustomersForCollection()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val feedSales: StateFlow<List<AnimalFeedSale>> = operationsRepository.observeAnimalFeedSales()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val milkSales: StateFlow<List<MilkSale>> = operationsRepository.observeMilkSales()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val dairyExpenses: StateFlow<List<DairyExpense>> = operationsRepository.observeDairyExpenses()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _feedForm = MutableStateFlow(FeedFormUiState())
    val feedForm: StateFlow<FeedFormUiState> = _feedForm.asStateFlow()

    private val _milkSaleForm = MutableStateFlow(MilkSaleFormUiState())
    val milkSaleForm: StateFlow<MilkSaleFormUiState> = _milkSaleForm.asStateFlow()

    private val _expenseForm = MutableStateFlow(ExpenseFormUiState())
    val expenseForm: StateFlow<ExpenseFormUiState> = _expenseForm.asStateFlow()

    private val _snackbarRes = MutableStateFlow<Int?>(null)
    val snackbarRes: StateFlow<Int?> = _snackbarRes.asStateFlow()

    fun consumeSnackbar() {
        _snackbarRes.value = null
    }

    // --- Animal Feed Form ---
    fun resetFeedForm() {
        _feedForm.value = FeedFormUiState()
    }

    fun selectFeedCustomer(customerId: Long) =
        _feedForm.update { it.copy(selectedCustomerId = customerId, errorRes = null) }

    fun updateFeedDate(isoDate: String) =
        _feedForm.update { it.copy(saleDate = isoDate, errorRes = null) }

    fun updateFeedItemName(v: String) =
        _feedForm.update { it.copy(feedItemName = v, errorRes = null) }

    fun updateFeedQty(v: String) =
        _feedForm.update { it.copy(quantityInput = v, errorRes = null) }

    fun updateFeedUnit(u: FeedUnit) =
        _feedForm.update { it.copy(unit = u, errorRes = null) }

    fun updateFeedRate(v: String) =
        _feedForm.update { it.copy(rateInput = v, errorRes = null) }

    fun updateFeedSettlementMode(mode: FeedSettlementMode) =
        _feedForm.update { it.copy(settlementMode = mode, errorRes = null) }

    fun updateFeedRemarks(v: String) =
        _feedForm.update { it.copy(remarks = v) }

    fun submitFeedSale(onSuccess: () -> Unit) {
        val s = _feedForm.value
        if (s.isSaving) return
        val custId = s.selectedCustomerId
        if (custId == null) {
            _feedForm.update { it.copy(errorRes = R.string.err_feed_customer_required) }
            return
        }
        if (s.feedItemName.isBlank()) {
            _feedForm.update { it.copy(errorRes = R.string.err_feed_item_required) }
            return
        }
        val qty = s.quantityInput.trim().toDoubleOrNull()
        if (qty == null || qty <= 0.0) {
            _feedForm.update { it.copy(errorRes = R.string.err_feed_qty_invalid) }
            return
        }
        val rate = s.rateInput.trim().toBigDecimalOrNull()
        if (rate == null || rate <= BigDecimal.ZERO) {
            _feedForm.update { it.copy(errorRes = R.string.err_feed_rate_invalid) }
            return
        }

        viewModelScope.launch {
            _feedForm.update { it.copy(isSaving = true, errorRes = null) }
            val result = operationsRepository.createAnimalFeedSale(
                customerId = custId,
                saleDate = s.saleDate,
                feedItemName = s.feedItemName,
                quantity = qty,
                unit = s.unit,
                ratePerUnit = rate,
                settlementMode = s.settlementMode,
                remarks = s.remarks
            )
            if (result.isSuccess) {
                _feedForm.value = FeedFormUiState()
                _snackbarRes.value = R.string.feed_saved_msg
                onSuccess()
            } else {
                _feedForm.update { it.copy(isSaving = false, errorRes = R.string.err_generic_db) }
            }
        }
    }

    fun deductCreditFeedFromBill(feedSaleId: Long) {
        viewModelScope.launch {
            if (operationsRepository.deductCreditFeedSaleFromBill(feedSaleId).isSuccess) {
                _snackbarRes.value = R.string.feed_deducted_msg
            }
        }
    }

    fun deleteFeedSale(feedSaleId: Long) {
        viewModelScope.launch {
            if (operationsRepository.deleteAnimalFeedSale(feedSaleId).isSuccess) {
                _snackbarRes.value = R.string.feed_deleted_msg
            }
        }
    }

    // --- Milk Sale Form ---
    fun resetMilkSaleForm() {
        _milkSaleForm.value = MilkSaleFormUiState()
    }

    fun updateSaleDate(isoDate: String) =
        _milkSaleForm.update { it.copy(saleDate = isoDate, errorRes = null) }

    fun updateSaleSession(session: CollectionSession) =
        _milkSaleForm.update { it.copy(session = session) }

    fun updateSaleMilkType(milkType: MilkType) =
        _milkSaleForm.update { it.copy(milkType = milkType) }

    fun updateSaleBuyerType(buyerType: MilkSaleBuyerType) =
        _milkSaleForm.update { it.copy(buyerType = buyerType) }

    fun updateSaleBuyerName(v: String) =
        _milkSaleForm.update { it.copy(buyerName = v, errorRes = null) }

    fun updateSaleBuyerMobile(v: String) =
        _milkSaleForm.update { it.copy(buyerMobile = v.filter { ch -> ch.isDigit() }.take(10)) }

    fun updateSaleLiters(v: String) =
        _milkSaleForm.update { it.copy(litersInput = v, errorRes = null) }

    fun updateSaleRate(v: String) =
        _milkSaleForm.update { it.copy(rateInput = v, errorRes = null) }

    fun updateSalePaymentMode(mode: PaymentMode) =
        _milkSaleForm.update { it.copy(paymentMode = mode) }

    fun updateSaleIsPaid(paid: Boolean) =
        _milkSaleForm.update { it.copy(isPaid = paid) }

    fun updateSaleRemarks(v: String) =
        _milkSaleForm.update { it.copy(remarks = v) }

    fun submitMilkSale(onSuccess: () -> Unit) {
        val s = _milkSaleForm.value
        if (s.isSaving) return
        if (s.buyerName.isBlank()) {
            _milkSaleForm.update { it.copy(errorRes = R.string.err_sales_buyer_required) }
            return
        }
        val liters = s.litersInput.trim().toDoubleOrNull()
        if (liters == null || liters <= 0.0) {
            _milkSaleForm.update { it.copy(errorRes = R.string.err_sales_liters_invalid) }
            return
        }
        val rate = s.rateInput.trim().toBigDecimalOrNull()
        if (rate == null || rate <= BigDecimal.ZERO) {
            _milkSaleForm.update { it.copy(errorRes = R.string.err_sales_rate_invalid) }
            return
        }

        viewModelScope.launch {
            _milkSaleForm.update { it.copy(isSaving = true, errorRes = null) }
            val result = operationsRepository.createMilkSale(
                saleDate = s.saleDate,
                session = s.session,
                milkType = s.milkType,
                buyerType = s.buyerType,
                buyerName = s.buyerName,
                buyerMobile = s.buyerMobile,
                liters = liters,
                ratePerLiter = rate,
                paymentMode = s.paymentMode,
                isPaid = s.isPaid,
                remarks = s.remarks
            )
            if (result.isSuccess) {
                _milkSaleForm.value = MilkSaleFormUiState()
                _snackbarRes.value = R.string.milk_sales_saved_msg
                onSuccess()
            } else {
                _milkSaleForm.update { it.copy(isSaving = false, errorRes = R.string.err_generic_db) }
            }
        }
    }

    fun markMilkSalePaid(saleId: Long, paymentMode: PaymentMode = PaymentMode.CASH) {
        viewModelScope.launch {
            if (operationsRepository.markMilkSalePaid(saleId, paymentMode).isSuccess) {
                _snackbarRes.value = R.string.milk_sales_paid_msg
            }
        }
    }

    fun deleteMilkSale(saleId: Long) {
        viewModelScope.launch {
            if (operationsRepository.deleteMilkSale(saleId).isSuccess) {
                _snackbarRes.value = R.string.milk_sales_deleted_msg
            }
        }
    }

    // --- Dairy Expense Form ---
    fun resetExpenseForm() {
        _expenseForm.value = ExpenseFormUiState()
    }

    fun updateExpenseDate(isoDate: String) =
        _expenseForm.update { it.copy(expenseDate = isoDate, errorRes = null) }

    fun updateExpenseCategory(category: ExpenseCategory) =
        _expenseForm.update { it.copy(category = category) }

    fun updateExpenseTitle(v: String) =
        _expenseForm.update { it.copy(title = v, errorRes = null) }

    fun updateExpenseAmount(v: String) =
        _expenseForm.update { it.copy(amountInput = v, errorRes = null) }

    fun updateExpensePaymentMode(mode: PaymentMode) =
        _expenseForm.update { it.copy(paymentMode = mode) }

    fun updateExpensePaidTo(v: String) =
        _expenseForm.update { it.copy(paidTo = v) }

    fun updateExpenseRemarks(v: String) =
        _expenseForm.update { it.copy(remarks = v) }

    fun submitDairyExpense(onSuccess: () -> Unit) {
        val s = _expenseForm.value
        if (s.isSaving) return
        if (s.title.isBlank()) {
            _expenseForm.update { it.copy(errorRes = R.string.err_expense_title_required) }
            return
        }
        val amount = s.amountInput.trim().toBigDecimalOrNull()
        if (amount == null || amount <= BigDecimal.ZERO) {
            _expenseForm.update { it.copy(errorRes = R.string.err_expense_amount_invalid) }
            return
        }

        viewModelScope.launch {
            _expenseForm.update { it.copy(isSaving = true, errorRes = null) }
            val result = operationsRepository.createDairyExpense(
                expenseDate = s.expenseDate,
                category = s.category,
                title = s.title,
                amount = amount,
                paymentMode = s.paymentMode,
                paidTo = s.paidTo,
                remarks = s.remarks
            )
            if (result.isSuccess) {
                _expenseForm.value = ExpenseFormUiState()
                _snackbarRes.value = R.string.expenses_saved_msg
                onSuccess()
            } else {
                _expenseForm.update { it.copy(isSaving = false, errorRes = R.string.err_generic_db) }
            }
        }
    }

    fun deleteDairyExpense(expenseId: Long) {
        viewModelScope.launch {
            if (operationsRepository.deleteDairyExpense(expenseId).isSuccess) {
                _snackbarRes.value = R.string.expenses_deleted_msg
            }
        }
    }

    class Factory(
        private val operationsRepository: OperationsRepository,
        private val customerRepository: CustomerRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return OperationsViewModel(operationsRepository, customerRepository) as T
        }
    }
}
