package com.omkar.dairy.presentation.receipts

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.data.receipt.PdfGenerator
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.ReceiptError
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.ReceiptType
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.model.ShareMessageDraft
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.repository.ReceiptRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Locale

@StringRes
fun ReceiptError.toStringRes(): Int = when (this) {
    ReceiptError.CUSTOMER_NOT_FOUND -> R.string.err_receipt_customer_not_found
    ReceiptError.COLLECTION_NOT_FOUND -> R.string.err_receipt_collection_not_found
    ReceiptError.PAYMENT_NOT_FOUND -> R.string.err_receipt_payment_not_found
    ReceiptError.ADVANCE_NOT_FOUND -> R.string.err_receipt_advance_not_found
    ReceiptError.RECEIPT_NOT_FOUND -> R.string.err_receipt_not_found
    ReceiptError.FILE_NOT_AVAILABLE -> R.string.err_receipt_file_missing
    ReceiptError.PDF_GENERATION_FAILED -> R.string.err_receipt_pdf_failed
    ReceiptError.FILE_SAVE_FAILED -> R.string.err_receipt_save_failed
    ReceiptError.INVALID_MONTH_YEAR -> R.string.err_receipt_invalid_month_year
    ReceiptError.DATABASE_ERROR -> R.string.err_database_generic
}

data class ReceiptHistoryFilterState(
    val searchQuery: String = "",
    val typeFilter: ReceiptType? = null,
    val customerIdFilter: Long? = null,
    val monthFilter: Int? = null,
    val yearFilter: Int? = null,
    val startDate: String = "",
    val endDate: String = ""
)

data class PdfPreviewUiState(
    val receipt: ReceiptRecord? = null,
    val pages: List<Bitmap> = emptyList(),
    val isLoading: Boolean = false
)

data class ShareDraftUiState(
    val draft: ShareMessageDraft,
    val language: AppLanguage,
    val useShortSmsFormat: Boolean,
    val editedMessage: String,
    val editedMobile: String
)

data class MonthlyStatementUiState(
    val selectedCustomerId: Long? = null,
    val month: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val year: Int = Calendar.getInstance().get(Calendar.YEAR),
    val data: MonthlyCustomerStatementData? = null,
    val isLoading: Boolean = false
)

class ReceiptViewModel(
    private val receiptRepository: ReceiptRepository,
    private val customerRepository: CustomerRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    val activeLanguage: StateFlow<AppLanguage> = settingsRepository.observeSettings()
        .map { it.language }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppLanguage.MARATHI)

    val allCustomers: StateFlow<List<Customer>> = customerRepository
        .observeCustomers(CustomerFilterQuery(limit = 10_000))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _historyFilter = MutableStateFlow(ReceiptHistoryFilterState())
    val historyFilter: StateFlow<ReceiptHistoryFilterState> = _historyFilter.asStateFlow()

    val filteredReceipts: StateFlow<List<ReceiptRecord>> = combine(
        receiptRepository.observeReceipts(),
        _historyFilter
    ) { receipts, filter ->
        val q = filter.searchQuery.trim().lowercase(Locale.US)
        receipts.filter { r ->
            val matchQuery = q.isEmpty() ||
                r.receiptNumber.lowercase(Locale.US).contains(q) ||
                r.customerName.lowercase(Locale.US).contains(q) ||
                r.customerCode.lowercase(Locale.US).contains(q) ||
                r.fileName.lowercase(Locale.US).contains(q)

            val matchType = filter.typeFilter == null || r.receiptType == filter.typeFilter
            val matchCust = filter.customerIdFilter == null || r.customerId == filter.customerIdFilter

            val refDate = r.periodStartDate ?: com.omkar.dairy.utils.DateTimeFormatterUtil.todayIsoDate(r.generatedAt)
            val matchStart = filter.startDate.isBlank() || refDate >= filter.startDate
            val matchEnd = filter.endDate.isBlank() || (r.periodEndDate ?: refDate) <= filter.endDate

            val parts = refDate.split("-")
            val refYear = parts.getOrNull(0)?.toIntOrNull()
            val refMonth = parts.getOrNull(1)?.toIntOrNull()
            val matchYear = filter.yearFilter == null || refYear == filter.yearFilter
            val matchMonth = filter.monthFilter == null || refMonth == filter.monthFilter

            matchQuery && matchType && matchCust && matchStart && matchEnd && matchYear && matchMonth
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _previewState = MutableStateFlow(PdfPreviewUiState())
    val previewState: StateFlow<PdfPreviewUiState> = _previewState.asStateFlow()

    private val _shareDraftState = MutableStateFlow<ShareDraftUiState?>(null)
    val shareDraftState: StateFlow<ShareDraftUiState?> = _shareDraftState.asStateFlow()

    private val _monthlyState = MutableStateFlow(MonthlyStatementUiState())
    val monthlyState: StateFlow<MonthlyStatementUiState> = _monthlyState.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _errorRes = MutableStateFlow<Int?>(null)
    val errorRes: StateFlow<Int?> = _errorRes.asStateFlow()

    private val _snackbarRes = MutableStateFlow<Int?>(null)
    val snackbarRes: StateFlow<Int?> = _snackbarRes.asStateFlow()

    fun consumeError() {
        _errorRes.value = null
    }

    fun consumeSnackbar() {
        _snackbarRes.value = null
    }

    fun postSnackbar(@StringRes resId: Int) {
        _snackbarRes.value = resId
    }

    fun updateHistorySearch(query: String) {
        _historyFilter.update { it.copy(searchQuery = query) }
    }

    fun updateHistoryType(type: ReceiptType?) {
        _historyFilter.update { it.copy(typeFilter = type) }
    }

    fun updateHistoryCustomer(customerId: Long?) {
        _historyFilter.update { it.copy(customerIdFilter = customerId) }
    }

    fun updateHistoryMonthYear(month: Int?, year: Int?) {
        _historyFilter.update { it.copy(monthFilter = month, yearFilter = year) }
    }

    fun updateHistoryDateRange(startDate: String, endDate: String) {
        _historyFilter.update { it.copy(startDate = startDate, endDate = endDate) }
    }

    fun resetHistoryFilters() {
        _historyFilter.value = ReceiptHistoryFilterState()
    }

    fun openMilkCollectionPdf(collectionId: Long, onReady: (Long) -> Unit) {
        runPdfGeneration(onReady) { lang ->
            receiptRepository.generateMilkCollectionReceipt(collectionId, lang)
        }
    }

    fun openPaymentPdf(transactionId: Long, onReady: (Long) -> Unit) {
        runPdfGeneration(onReady) { lang ->
            receiptRepository.generatePaymentReceipt(transactionId, lang)
        }
    }

    fun openAdvancePdf(advanceId: Long, onReady: (Long) -> Unit) {
        runPdfGeneration(onReady) { lang ->
            receiptRepository.generateAdvanceReceipt(advanceId, lang)
        }
    }

    fun openCustomerStatementPdf(
        customerId: Long,
        startDate: String?,
        endDate: String?,
        onReady: (Long) -> Unit
    ) {
        runPdfGeneration(onReady) { lang ->
            receiptRepository.generateCustomerStatementReceipt(customerId, startDate, endDate, lang)
        }
    }

    fun openMonthlyStatementPdf(
        customerId: Long,
        month: Int,
        year: Int,
        onReady: (Long) -> Unit
    ) {
        runPdfGeneration(onReady) { lang ->
            receiptRepository.generateMonthlyStatementReceipt(customerId, month, year, lang)
        }
    }

    private fun runPdfGeneration(
        onReady: (Long) -> Unit,
        block: suspend (AppLanguage) -> ReceiptResult<ReceiptRecord>
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val lang = settingsRepository.observeSettings().first().language
            when (val res = block(lang)) {
                is ReceiptResult.Success -> {
                    _isBusy.value = false
                    _snackbarRes.value = R.string.msg_receipt_generated
                    onReady(res.data.receiptId)
                }

                is ReceiptResult.Failure -> {
                    _isBusy.value = false
                    _errorRes.value = res.error.toStringRes()
                }
            }
        }
    }

    fun loadReceiptPreview(receiptId: Long) {
        viewModelScope.launch {
            _previewState.update { it.copy(isLoading = true) }
            receiptRepository.markReceiptPreviewed(receiptId)
            val record = receiptRepository.observeReceiptById(receiptId).first()
            val bitmaps = if (record?.fileUri != null) {
                withContext(Dispatchers.IO) {
                    PdfGenerator.renderPdfPagesToBitmaps(File(record.fileUri))
                }
            } else {
                emptyList()
            }
            _previewState.value = PdfPreviewUiState(
                receipt = record,
                pages = bitmaps,
                isLoading = false
            )
        }
    }

    fun regenerateActiveReceipt(receiptId: Long) {
        viewModelScope.launch {
            _previewState.update { it.copy(isLoading = true) }
            val lang = settingsRepository.observeSettings().first().language
            when (val res = receiptRepository.regenerateReceipt(receiptId, lang)) {
                is ReceiptResult.Success -> {
                    val bitmaps = res.data.fileUri?.let { path ->
                        withContext(Dispatchers.IO) {
                            PdfGenerator.renderPdfPagesToBitmaps(File(path))
                        }
                    } ?: emptyList()
                    _previewState.value = PdfPreviewUiState(
                        receipt = res.data,
                        pages = bitmaps,
                        isLoading = false
                    )
                    _snackbarRes.value = R.string.msg_receipt_regenerated
                }

                is ReceiptResult.Failure -> {
                    _previewState.update { it.copy(isLoading = false) }
                    _errorRes.value = res.error.toStringRes()
                }
            }
        }
    }

    fun saveReceiptCopyToUri(receiptId: Long, destinationUriString: String) {
        viewModelScope.launch {
            _isBusy.value = true
            when (val res = receiptRepository.saveReceiptCopyToUri(receiptId, destinationUriString)) {
                is ReceiptResult.Success -> {
                    _isBusy.value = false
                    _previewState.update { it.copy(receipt = res.data) }
                    _snackbarRes.value = R.string.msg_receipt_saved_copy
                }

                is ReceiptResult.Failure -> {
                    _isBusy.value = false
                    _errorRes.value = res.error.toStringRes()
                }
            }
        }
    }

    fun prepareCollectionShareDraft(
        collectionId: Long,
        channel: ShareChannel = ShareChannel.WHATSAPP,
        onReady: () -> Unit
    ) {
        prepareDraft(onReady) { receiptRepository.buildShareDraftForCollection(collectionId, channel) }
    }

    fun preparePaymentShareDraft(
        transactionId: Long,
        channel: ShareChannel = ShareChannel.WHATSAPP,
        onReady: () -> Unit
    ) {
        prepareDraft(onReady) { receiptRepository.buildShareDraftForPayment(transactionId, channel) }
    }

    fun prepareAdvanceShareDraft(
        advanceId: Long,
        channel: ShareChannel = ShareChannel.WHATSAPP,
        onReady: () -> Unit
    ) {
        prepareDraft(onReady) { receiptRepository.buildShareDraftForAdvance(advanceId, channel) }
    }

    fun prepareLedgerSummaryShareDraft(
        customerId: Long,
        startDate: String?,
        endDate: String?,
        channel: ShareChannel = ShareChannel.WHATSAPP,
        onReady: () -> Unit
    ) {
        prepareDraft(onReady) {
            receiptRepository.buildShareDraftForLedgerSummary(customerId, startDate, endDate, channel)
        }
    }

    fun prepareMonthlySummaryShareDraft(
        customerId: Long,
        month: Int,
        year: Int,
        channel: ShareChannel = ShareChannel.WHATSAPP,
        onReady: () -> Unit
    ) {
        prepareDraft(onReady) {
            receiptRepository.buildShareDraftForMonthlyStatement(customerId, month, year, channel)
        }
    }

    fun prepareReceiptShareDraft(
        receiptId: Long,
        channel: ShareChannel = ShareChannel.WHATSAPP,
        onReady: () -> Unit
    ) {
        prepareDraft(onReady) { receiptRepository.buildShareDraftForReceipt(receiptId, channel) }
    }

    private fun prepareDraft(
        onReady: () -> Unit,
        loader: suspend () -> ShareMessageDraft?
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val lang = settingsRepository.observeSettings().first().language
            val draft = loader()
            _isBusy.value = false
            if (draft == null) {
                _errorRes.value = R.string.err_receipt_not_found
                return@launch
            }
            val useSmsShort = draft.channel == ShareChannel.SMS
            val initialMsg = resolveDraftText(draft, lang, useSmsShort)
            _shareDraftState.value = ShareDraftUiState(
                draft = draft,
                language = lang,
                useShortSmsFormat = useSmsShort,
                editedMessage = initialMsg,
                editedMobile = draft.recipientMobile
            )
            onReady()
        }
    }

    fun updateDraftLanguage(language: AppLanguage) {
        _shareDraftState.update { state ->
            state ?: return@update null
            state.copy(
                language = language,
                editedMessage = resolveDraftText(state.draft, language, state.useShortSmsFormat)
            )
        }
    }

    fun updateDraftSmsFormat(useShortSms: Boolean) {
        _shareDraftState.update { state ->
            state ?: return@update null
            state.copy(
                useShortSmsFormat = useShortSms,
                editedMessage = resolveDraftText(state.draft, state.language, useShortSms)
            )
        }
    }

    fun updateDraftMessage(message: String) {
        _shareDraftState.update { it?.copy(editedMessage = message) }
    }

    fun updateDraftMobile(mobile: String) {
        _shareDraftState.update { it?.copy(editedMobile = mobile) }
    }

    fun recordShareAction(
        channel: ShareChannel,
        customerId: Long,
        receiptId: Long?,
        mobile: String?,
        summary: String
    ) {
        viewModelScope.launch {
            receiptRepository.recordShareInitiated(
                customerId = customerId,
                receiptId = receiptId,
                channel = channel,
                recipientMobile = mobile,
                summary = summary
            )
        }
    }

    fun initMonthlySelector(initialCustomerId: Long?) {
        val cur = _monthlyState.value
        val targetCust = initialCustomerId ?: cur.selectedCustomerId
        if (targetCust != null) {
            loadMonthlyPreview(targetCust, cur.month, cur.year)
        }
    }

    fun updateMonthlySelection(customerId: Long?, month: Int, year: Int) {
        _monthlyState.update {
            it.copy(
                selectedCustomerId = customerId,
                month = month,
                year = year
            )
        }
        if (customerId != null) {
            loadMonthlyPreview(customerId, month, year)
        }
    }

    fun loadMonthlyPreview(customerId: Long, month: Int, year: Int) {
        viewModelScope.launch {
            _monthlyState.update {
                it.copy(
                    selectedCustomerId = customerId,
                    month = month,
                    year = year,
                    isLoading = true
                )
            }
            val data = receiptRepository.getMonthlyStatementData(customerId, month, year)
            _monthlyState.update {
                it.copy(data = data, isLoading = false)
            }
        }
    }

    private fun resolveDraftText(
        draft: ShareMessageDraft,
        language: AppLanguage,
        useShortSms: Boolean
    ): String {
        return when {
            useShortSms && language == AppLanguage.MARATHI -> draft.marathiSmsShort
            useShortSms && language == AppLanguage.ENGLISH -> draft.englishSmsShort
            language == AppLanguage.MARATHI -> draft.marathiMessage
            else -> draft.englishMessage
        }
    }

    class Factory(
        private val receiptRepository: ReceiptRepository,
        private val customerRepository: CustomerRepository,
        private val settingsRepository: SettingsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ReceiptViewModel(
                receiptRepository = receiptRepository,
                customerRepository = customerRepository,
                settingsRepository = settingsRepository
            ) as T
        }
    }
}
