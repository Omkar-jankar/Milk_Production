package com.omkar.dairy.presentation.feed

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuditHistoryRecord
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedCustomerLedgerDetail
import com.omkar.dairy.domain.model.FeedCustomerSummary
import com.omkar.dairy.domain.model.FeedDashboardStats
import com.omkar.dairy.domain.model.FeedError
import com.omkar.dairy.domain.model.FeedMovementType
import com.omkar.dairy.domain.model.FeedOrder
import com.omkar.dairy.domain.model.FeedProduct
import com.omkar.dairy.domain.model.FeedPurchase
import com.omkar.dairy.domain.model.FeedPurchaseLineInput
import com.omkar.dairy.domain.model.FeedReportData
import com.omkar.dairy.domain.model.FeedReportFilter
import com.omkar.dairy.domain.model.FeedReportType
import com.omkar.dairy.domain.model.FeedResult
import com.omkar.dairy.domain.model.FeedSaleLineInput
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedStockMovement
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.repository.AnimalFeedRepository
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class AnimalFeedViewModel(
    private val feedRepository: AnimalFeedRepository,
    customerRepository: CustomerRepository,
    settingsRepository: SettingsRepository
) : ViewModel() {

    val stats: StateFlow<FeedDashboardStats> = feedRepository.observeDashboardStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeedDashboardStats())

    val products: StateFlow<List<FeedProduct>> = feedRepository.observeProducts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val lowStockProducts: StateFlow<List<FeedProduct>> = products
        .map { list -> list.filter { it.isLowStock } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val stockMovements: StateFlow<List<FeedStockMovement>> = feedRepository.observeStockMovements(limit = 250)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val purchases: StateFlow<List<FeedPurchase>> = feedRepository.observePurchases()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val orders: StateFlow<List<FeedOrder>> = feedRepository.observeOrders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val customerSummaries: StateFlow<List<FeedCustomerSummary>> = feedRepository.observeCustomerSummaries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val customers: StateFlow<List<Customer>> = customerRepository.observeActiveCustomersForCollection()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val auditHistory: StateFlow<List<AuditHistoryRecord>> = feedRepository.observeFeedAuditHistory(limit = 250)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activeLanguage: StateFlow<AppLanguage> = settingsRepository.observeSettings()
        .map { it.language }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppLanguage.MARATHI)

    private val _selectedCustomerId = MutableStateFlow<Long?>(null)
    val selectedCustomerId: StateFlow<Long?> = _selectedCustomerId.asStateFlow()

    val selectedCustomerDetail: StateFlow<FeedCustomerLedgerDetail?> = _selectedCustomerId
        .flatMapLatest { cid ->
            if (cid == null) flowOf(null) else feedRepository.observeCustomerLedgerDetail(cid)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _reportFilter = MutableStateFlow(FeedReportFilter())
    val reportFilter: StateFlow<FeedReportFilter> = _reportFilter.asStateFlow()

    private val _reportData = MutableStateFlow<FeedReportData?>(null)
    val reportData: StateFlow<FeedReportData?> = _reportData.asStateFlow()

    private val _exportedPdfFile = MutableStateFlow<File?>(null)
    val exportedPdfFile: StateFlow<File?> = _exportedPdfFile.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _snackbarRes = MutableStateFlow<Int?>(null)
    val snackbarRes: StateFlow<Int?> = _snackbarRes.asStateFlow()

    private val _pendingReceiptId = MutableStateFlow<Long?>(null)
    val pendingReceiptId: StateFlow<Long?> = _pendingReceiptId.asStateFlow()

    init {
        refreshReport()
    }

    fun selectCustomer(customerId: Long?) {
        _selectedCustomerId.value = customerId
    }

    fun consumeSnackbar() {
        _snackbarRes.value = null
    }

    fun consumePendingReceipt() {
        _pendingReceiptId.value = null
    }

    fun dismissExportedPdf() {
        _exportedPdfFile.value = null
    }

    // --- Product & Stock Operations ---

    fun saveProduct(
        productId: Long? = null,
        productName: String,
        category: FeedCategory,
        unit: FeedUnit,
        purchasePrice: BigDecimal,
        sellingPrice: BigDecimal,
        openingStock: Double,
        lowStockThreshold: Double,
        isActive: Boolean = true,
        supplierName: String? = null,
        remarks: String? = null,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = feedRepository.saveProduct(
                productId = productId,
                productName = productName,
                category = category,
                unit = unit,
                purchasePrice = purchasePrice,
                sellingPrice = sellingPrice,
                openingStock = openingStock,
                lowStockThreshold = lowStockThreshold,
                isActive = isActive,
                supplierName = supplierName,
                remarks = remarks
            )
            _isBusy.value = false
            when (res) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_product_saved
                    refreshReport()
                    onSuccess()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun toggleProductActive(productId: Long, active: Boolean) {
        viewModelScope.launch {
            when (val res = feedRepository.toggleProductActive(productId, active)) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_product_updated
                    refreshReport()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun deleteProductIfUnused(productId: Long) {
        viewModelScope.launch {
            when (val res = feedRepository.deleteProductIfUnused(productId)) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_product_deleted
                    refreshReport()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun adjustStock(
        productId: Long,
        movementType: FeedMovementType,
        quantity: Double,
        unitCost: BigDecimal? = null,
        movementDate: String = DateTimeFormatterUtil.todayIsoDate(),
        remarks: String? = null,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = feedRepository.adjustStock(
                productId = productId,
                movementType = movementType,
                quantity = quantity,
                unitCost = unitCost,
                movementDate = movementDate,
                remarks = remarks
            )
            _isBusy.value = false
            when (res) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_stock_adjusted
                    refreshReport()
                    onSuccess()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    // --- Purchase Operations ---

    fun createPurchase(
        purchaseDate: String,
        supplierName: String,
        supplierMobile: String?,
        invoiceNumber: String?,
        items: List<FeedPurchaseLineInput>,
        paidAmount: BigDecimal,
        paymentMode: PaymentMode,
        remarks: String?,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = feedRepository.createPurchase(
                purchaseDate = purchaseDate,
                supplierName = supplierName,
                supplierMobile = supplierMobile,
                invoiceNumber = invoiceNumber,
                items = items,
                paidAmount = paidAmount,
                paymentMode = paymentMode,
                remarks = remarks
            )
            _isBusy.value = false
            when (res) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_purchase_saved
                    refreshReport()
                    onSuccess()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun recordPurchasePayment(
        purchaseId: Long,
        paymentAmount: BigDecimal,
        paymentMode: PaymentMode,
        paymentDate: String = DateTimeFormatterUtil.todayIsoDate(),
        remarks: String? = null,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = feedRepository.recordPurchasePayment(
                purchaseId = purchaseId,
                paymentAmount = paymentAmount,
                paymentMode = paymentMode,
                paymentDate = paymentDate,
                remarks = remarks
            )
            _isBusy.value = false
            when (res) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_purchase_paid
                    refreshReport()
                    onSuccess()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun cancelPurchase(purchaseId: Long, reason: String? = null) {
        viewModelScope.launch {
            when (val res = feedRepository.cancelPurchase(purchaseId, reason)) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_purchase_cancelled
                    refreshReport()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    // --- Sale & Customer Payment Operations ---

    fun createSaleOrder(
        customerId: Long,
        saleDate: String,
        items: List<FeedSaleLineInput>,
        settlementMode: FeedSettlementMode,
        paidAtSaleAmount: BigDecimal,
        remarks: String?,
        paymentMethod: PaymentMode = PaymentMode.CASH,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = feedRepository.createSaleOrder(
                customerId = customerId,
                saleDate = saleDate,
                items = items,
                settlementMode = settlementMode,
                paidAtSaleAmount = paidAtSaleAmount,
                remarks = remarks,
                paymentMethod = paymentMethod
            )
            _isBusy.value = false
            when (res) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_sale_saved
                    refreshReport()
                    onSuccess()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun deductOrderFromMilkBill(orderId: Long) {
        viewModelScope.launch {
            when (val res = feedRepository.deductOrderFromMilkBill(orderId)) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_sale_bill_deducted
                    refreshReport()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun cancelSaleOrder(orderId: Long, reason: String? = null) {
        viewModelScope.launch {
            when (val res = feedRepository.cancelSaleOrder(orderId, reason)) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_sale_cancelled
                    refreshReport()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun recordCustomerFeedPayment(
        customerId: Long,
        paymentDate: String,
        amount: BigDecimal,
        paymentMode: PaymentMode,
        referenceNumber: String?,
        targetOrderId: Long?,
        remarks: String?,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = feedRepository.recordCustomerFeedPayment(
                customerId = customerId,
                paymentDate = paymentDate,
                amount = amount,
                paymentMode = paymentMode,
                referenceNumber = referenceNumber,
                targetOrderId = targetOrderId,
                remarks = remarks
            )
            _isBusy.value = false
            when (res) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_payment_saved
                    refreshReport()
                    onSuccess()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun reverseCustomerFeedPayment(paymentId: Long, reason: String? = null) {
        viewModelScope.launch {
            when (val res = feedRepository.reverseCustomerFeedPayment(paymentId, reason)) {
                is FeedResult.Success -> {
                    _snackbarRes.value = R.string.p13_msg_payment_reversed
                    refreshReport()
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    // --- PDF Receipts & Reports ---

    fun openSaleReceiptPdf(orderId: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = feedRepository.generateSaleOrderReceipt(orderId, activeLanguage.value)
            _isBusy.value = false
            when (res) {
                is FeedResult.Success -> _pendingReceiptId.value = res.data.receiptId
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun openPaymentReceiptPdf(paymentId: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = feedRepository.generateFeedPaymentReceipt(paymentId, activeLanguage.value)
            _isBusy.value = false
            when (res) {
                is FeedResult.Success -> _pendingReceiptId.value = res.data.receiptId
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun updateReportFilter(filter: FeedReportFilter) {
        _reportFilter.value = filter
        refreshReport()
    }

    fun refreshReport() {
        viewModelScope.launch {
            when (val res = feedRepository.generateFeedReportData(_reportFilter.value)) {
                is FeedResult.Success -> _reportData.value = res.data
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    fun exportReportPdf() {
        viewModelScope.launch {
            _isBusy.value = true
            val res = feedRepository.exportFeedReportPdf(_reportFilter.value, activeLanguage.value)
            _isBusy.value = false
            when (res) {
                is FeedResult.Success -> {
                    _exportedPdfFile.value = res.data
                    _snackbarRes.value = R.string.p13_msg_pdf_exported
                }
                is FeedResult.Failure -> _snackbarRes.value = feedErrorStringRes(res.error)
            }
        }
    }

    @StringRes
    private fun feedErrorStringRes(error: FeedError): Int = when (error) {
        FeedError.UNAUTHORIZED_ACCESS -> R.string.p13_err_unauthorized
        FeedError.DUPLICATE_PRODUCT_NAME -> R.string.p13_err_duplicate_product
        FeedError.PRODUCT_NOT_FOUND -> R.string.p13_err_product_not_found
        FeedError.PRODUCT_INACTIVE -> R.string.p13_err_product_inactive
        FeedError.PRODUCT_HAS_DEPENDENCIES -> R.string.p13_err_product_has_deps
        FeedError.INVALID_PRODUCT_INPUT -> R.string.p13_err_invalid_product
        FeedError.INVALID_DATE -> R.string.p13_err_invalid_date
        FeedError.INVALID_STOCK_ADJUSTMENT -> R.string.p13_err_invalid_stock
        FeedError.INSUFFICIENT_STOCK -> R.string.p13_err_insufficient_stock
        FeedError.INVALID_PURCHASE_INPUT -> R.string.p13_err_invalid_purchase
        FeedError.PAID_EXCEEDS_TOTAL -> R.string.p13_err_paid_exceeds_total
        FeedError.PURCHASE_NOT_FOUND -> R.string.p13_err_purchase_not_found
        FeedError.PURCHASE_ALREADY_CANCELLED -> R.string.p13_err_purchase_cancelled
        FeedError.PURCHASE_STOCK_ALREADY_CONSUMED -> R.string.p13_err_purchase_consumed
        FeedError.INVALID_SALE_INPUT -> R.string.p13_err_invalid_sale
        FeedError.CUSTOMER_NOT_FOUND -> R.string.p13_err_customer_not_found
        FeedError.CUSTOMER_INACTIVE -> R.string.p13_err_customer_inactive
        FeedError.ORDER_NOT_FOUND -> R.string.p13_err_order_not_found
        FeedError.ORDER_ALREADY_CANCELLED -> R.string.p13_err_order_cancelled
        FeedError.ORDER_HAS_LATER_PAYMENTS -> R.string.p13_err_order_has_payments
        FeedError.INVALID_AMOUNT -> R.string.p13_err_invalid_amount
        FeedError.PAYMENT_NOT_FOUND -> R.string.p13_err_payment_not_found
        FeedError.PAYMENT_ALREADY_REVERSED -> R.string.p13_err_payment_reversed
        FeedError.PDF_GENERATION_FAILED -> R.string.p13_err_pdf_failed
        FeedError.DATABASE_ERROR -> R.string.p13_err_database
    }

    class Factory(
        private val feedRepository: AnimalFeedRepository,
        private val customerRepository: CustomerRepository,
        private val settingsRepository: SettingsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AnimalFeedViewModel(
                feedRepository = feedRepository,
                customerRepository = customerRepository,
                settingsRepository = settingsRepository
            ) as T
        }
    }
}
