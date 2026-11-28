package com.omkar.dairy.presentation.customers

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerError
import com.omkar.dairy.domain.model.CustomerFilterOption
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerSortOption
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

data class CustomerListUiState(
    val customers: List<Customer> = emptyList(),
    val filteredCount: Int = 0,
    val totalCount: Int = 0,
    val query: CustomerFilterQuery = CustomerFilterQuery(),
    val isLoading: Boolean = true
) {
    val hasMore: Boolean get() = customers.size < filteredCount
}

data class CustomerFormSnapshot(
    val customerName: String = "",
    val mobileNumber: String = "",
    val village: String = "",
    val fullAddress: String = "",
    val milkType: MilkType = MilkType.COW,
    val accountStartDate: String = DateTimeFormatterUtil.todayIsoDate(),
    val status: CustomerStatus = CustomerStatus.ACTIVE,
    val remarks: String = ""
)

data class CustomerFormUiState(
    val isEditMode: Boolean = false,
    val editingCustomerId: Long? = null,
    val customerCode: String = "",
    val customerName: String = "",
    val mobileNumber: String = "",
    val village: String = "",
    val fullAddress: String = "",
    val milkType: MilkType = MilkType.COW,
    val accountStartDate: String = DateTimeFormatterUtil.todayIsoDate(),
    val status: CustomerStatus = CustomerStatus.ACTIVE,
    val remarks: String = "",
    val initialSnapshot: CustomerFormSnapshot = CustomerFormSnapshot(),
    @StringRes val nameError: Int? = null,
    @StringRes val mobileError: Int? = null,
    @StringRes val villageError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val showDiscardDialog: Boolean = false,
    val showSaveEditConfirmDialog: Boolean = false,
    val savedCustomerId: Long? = null,
    @StringRes val savedMessageRes: Int? = null
) {
    val hasUnsavedChanges: Boolean
        get() = CustomerFormSnapshot(
            customerName = customerName,
            mobileNumber = mobileNumber,
            village = village,
            fullAddress = fullAddress,
            milkType = milkType,
            accountStartDate = accountStartDate,
            status = status,
            remarks = remarks
        ) != initialSnapshot
}

data class CustomerDetailsUiState(
    val customer: Customer? = null,
    val activities: List<ActivityLogItem> = emptyList(),
    val isLoading: Boolean = true
)

@OptIn(ExperimentalCoroutinesApi::class)
class CustomerViewModel(
    private val customerRepository: CustomerRepository
) : ViewModel() {

    private val _queryState = MutableStateFlow(CustomerFilterQuery())
    val queryState: StateFlow<CustomerFilterQuery> = _queryState.asStateFlow()

    val listUiState: StateFlow<CustomerListUiState> = _queryState
        .flatMapLatest { query ->
            combine(
                customerRepository.observeCustomers(query),
                customerRepository.observeFilteredCount(query),
                customerRepository.observeTotalCustomerCount()
            ) { customers, filteredCount, totalCount ->
                CustomerListUiState(
                    customers = customers,
                    filteredCount = filteredCount,
                    totalCount = totalCount,
                    query = query,
                    isLoading = false
                )
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = CustomerListUiState()
        )

    private val _formState = MutableStateFlow(CustomerFormUiState())
    val formState: StateFlow<CustomerFormUiState> = _formState.asStateFlow()

    @StringRes
    private val _statusFeedback = MutableStateFlow<Int?>(null)
    val statusFeedback: StateFlow<Int?> = _statusFeedback.asStateFlow()

    // --- Search, Filter, Sort & Pagination ---
    fun onSearchQueryChange(query: String) {
        _queryState.update { it.copy(searchQuery = query, limit = 30) }
    }

    fun onFilterChange(filter: CustomerFilterOption) {
        _queryState.update { it.copy(filterOption = filter, limit = 30) }
    }

    fun onSortChange(sort: CustomerSortOption) {
        _queryState.update { it.copy(sortOption = sort) }
    }

    fun resetFilters() {
        _queryState.value = CustomerFilterQuery()
    }

    fun loadMoreCustomers() {
        _queryState.update { it.copy(limit = it.limit + 30) }
    }

    // --- Form Preparation ---
    fun prepareAddCustomer() {
        val today = DateTimeFormatterUtil.todayIsoDate()
        val initial = CustomerFormSnapshot(accountStartDate = today)
        _formState.value = CustomerFormUiState(
            isEditMode = false,
            editingCustomerId = null,
            customerCode = "...",
            accountStartDate = today,
            initialSnapshot = initial
        )
        viewModelScope.launch {
            val previewCode = customerRepository.previewNextCustomerCode()
            _formState.update { current ->
                if (!current.isEditMode) current.copy(customerCode = previewCode) else current
            }
        }
    }

    fun loadCustomerForEdit(customerId: Long) {
        _formState.update { it.copy(isLoading = true, isEditMode = true, editingCustomerId = customerId) }
        viewModelScope.launch {
            val customer = customerRepository.getCustomerById(customerId)
            if (customer == null) {
                _formState.update {
                    it.copy(isLoading = false, formError = R.string.err_customer_not_found)
                }
                return@launch
            }
            val snap = CustomerFormSnapshot(
                customerName = customer.customerName,
                mobileNumber = customer.mobileNumber,
                village = customer.village,
                fullAddress = customer.fullAddress.orEmpty(),
                milkType = customer.milkType,
                accountStartDate = customer.accountStartDate,
                status = customer.status,
                remarks = customer.remarks.orEmpty()
            )
            _formState.value = CustomerFormUiState(
                isEditMode = true,
                editingCustomerId = customer.customerId,
                customerCode = customer.customerCode,
                customerName = snap.customerName,
                mobileNumber = snap.mobileNumber,
                village = snap.village,
                fullAddress = snap.fullAddress,
                milkType = snap.milkType,
                accountStartDate = snap.accountStartDate,
                status = snap.status,
                remarks = snap.remarks,
                initialSnapshot = snap,
                isLoading = false
            )
        }
    }

    // --- Form Field Updates ---
    fun onNameChange(v: String) = _formState.update { it.copy(customerName = v, nameError = null, formError = null) }
    fun onMobileChange(v: String) {
        val digits = v.filter { it.isDigit() }.take(10)
        _formState.update { it.copy(mobileNumber = digits, mobileError = null, formError = null) }
    }
    fun onVillageChange(v: String) = _formState.update { it.copy(village = v, villageError = null, formError = null) }
    fun onAddressChange(v: String) = _formState.update { it.copy(fullAddress = v, formError = null) }
    fun onMilkTypeChange(type: MilkType) = _formState.update { it.copy(milkType = type, formError = null) }
    fun onAccountStartDateChange(isoDate: String) = _formState.update { it.copy(accountStartDate = isoDate, formError = null) }
    fun onStatusChange(status: CustomerStatus) = _formState.update { it.copy(status = status, formError = null) }
    fun onRemarksChange(v: String) = _formState.update { it.copy(remarks = v, formError = null) }

    fun requestDiscardCheck(onProceedDiscard: () -> Unit) {
        if (_formState.value.hasUnsavedChanges) {
            _formState.update { it.copy(showDiscardDialog = true) }
        } else {
            onProceedDiscard()
        }
    }

    fun dismissDiscardDialog() {
        _formState.update { it.copy(showDiscardDialog = false) }
    }

    fun onSubmitFormClick() {
        val s = _formState.value
        val nameErr = if (ValidationUseCases.validateCustomerName(s.customerName)) null else R.string.err_customer_name_required
        val mobileErr = if (ValidationUseCases.validateMobileNumber(s.mobileNumber)) null else R.string.err_customer_mobile_invalid
        val villageErr = if (ValidationUseCases.validateNonEmptyField(s.village)) null else R.string.err_customer_village_required

        if (nameErr != null || mobileErr != null || villageErr != null) {
            _formState.update {
                it.copy(nameError = nameErr, mobileError = mobileErr, villageError = villageErr)
            }
            return
        }

        if (s.isEditMode) {
            _formState.update { it.copy(showSaveEditConfirmDialog = true) }
        } else {
            persistCustomer()
        }
    }

    fun dismissSaveEditConfirmDialog() {
        _formState.update { it.copy(showSaveEditConfirmDialog = false) }
    }

    fun confirmSaveEdit() {
        _formState.update { it.copy(showSaveEditConfirmDialog = false) }
        persistCustomer()
    }

    private fun persistCustomer() {
        val s = _formState.value
        viewModelScope.launch {
            _formState.update { it.copy(isLoading = true, formError = null) }
            val result = if (s.isEditMode && s.editingCustomerId != null) {
                customerRepository.updateCustomer(
                    customerId = s.editingCustomerId,
                    customerName = s.customerName,
                    mobileNumber = s.mobileNumber,
                    village = s.village,
                    fullAddress = s.fullAddress,
                    milkType = s.milkType,
                    accountStartDate = s.accountStartDate,
                    status = s.status,
                    remarks = s.remarks
                )
            } else {
                customerRepository.createCustomer(
                    customerName = s.customerName,
                    mobileNumber = s.mobileNumber,
                    village = s.village,
                    fullAddress = s.fullAddress,
                    milkType = s.milkType,
                    accountStartDate = s.accountStartDate,
                    status = s.status,
                    remarks = s.remarks
                )
            }

            when (result) {
                is CustomerResult.Success -> {
                    _formState.update {
                        it.copy(
                            isLoading = false,
                            savedCustomerId = result.data.customerId,
                            savedMessageRes = if (s.isEditMode) R.string.msg_customer_updated else R.string.msg_customer_saved
                        )
                    }
                }
                is CustomerResult.Failure -> {
                    val mobileErr = if (result.error == CustomerError.DUPLICATE_MOBILE) {
                        R.string.err_customer_duplicate_mobile
                    } else null
                    val formErr = when (result.error) {
                        CustomerError.DUPLICATE_MOBILE -> R.string.err_customer_duplicate_mobile
                        CustomerError.INVALID_NAME -> R.string.err_customer_name_required
                        CustomerError.INVALID_MOBILE -> R.string.err_customer_mobile_invalid
                        CustomerError.INVALID_VILLAGE -> R.string.err_customer_village_required
                        CustomerError.CUSTOMER_NOT_FOUND -> R.string.err_customer_not_found
                        CustomerError.CANNOT_DELETE_HAS_DEPENDENCIES -> R.string.p9_err_customer_has_deps
                        CustomerError.REASON_REQUIRED -> R.string.p9_dialog_reason_required
                        CustomerError.DATABASE_ERROR -> R.string.err_generic_db
                    }
                    _formState.update {
                        it.copy(
                            isLoading = false,
                            mobileError = mobileErr,
                            formError = formErr
                        )
                    }
                }
            }
        }
    }

    fun consumeSavedEvent() {
        _formState.update { it.copy(savedCustomerId = null, savedMessageRes = null) }
    }

    // --- Details & Activation ---
    fun observeCustomerDetails(customerId: Long): Flow<CustomerDetailsUiState> {
        return combine(
            customerRepository.observeCustomerById(customerId),
            customerRepository.observeCustomerActivities(customerId)
        ) { customer, activities ->
            CustomerDetailsUiState(
                customer = customer,
                activities = activities,
                isLoading = false
            )
        }
    }

    fun toggleCustomerStatus(customer: Customer) {
        val nextStatus = if (customer.status == CustomerStatus.ACTIVE) {
            CustomerStatus.INACTIVE
        } else {
            CustomerStatus.ACTIVE
        }
        viewModelScope.launch {
            when (customerRepository.setCustomerStatus(customer.customerId, nextStatus)) {
                is CustomerResult.Success -> {
                    _statusFeedback.value = if (nextStatus == CustomerStatus.ACTIVE) {
                        R.string.msg_customer_activated
                    } else {
                        R.string.msg_customer_deactivated
                    }
                }
                is CustomerResult.Failure -> {
                    _statusFeedback.value = R.string.err_generic_db
                }
            }
        }
    }

    fun softDeleteCustomer(
        customerId: Long,
        reason: String,
        onMovedToBin: () -> Unit = {}
    ) {
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            _statusFeedback.value = R.string.p9_dialog_reason_required
            return
        }
        viewModelScope.launch {
            when (val res = customerRepository.softDeleteCustomer(customerId, cleanReason)) {
                is CustomerResult.Success -> {
                    _statusFeedback.value = R.string.p9_msg_moved_to_bin
                    onMovedToBin()
                }
                is CustomerResult.Failure -> {
                    _statusFeedback.value = when (res.error) {
                        CustomerError.CANNOT_DELETE_HAS_DEPENDENCIES -> R.string.p9_err_customer_has_deps
                        CustomerError.REASON_REQUIRED -> R.string.p9_dialog_reason_required
                        CustomerError.CUSTOMER_NOT_FOUND -> R.string.err_customer_not_found
                        else -> R.string.err_generic_db
                    }
                }
            }
        }
    }

    fun consumeStatusFeedback() {
        _statusFeedback.value = null
    }

    class Factory(
        private val customerRepository: CustomerRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CustomerViewModel(customerRepository) as T
        }
    }
}
