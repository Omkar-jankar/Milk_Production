package com.omkar.dairy.presentation.receipts

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.data.receipt.PdfGenerator
import com.omkar.dairy.domain.model.AdvanceDeductionMode
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.CloudSlipSyncStatus
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.CustomerSalarySlip
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.ReceiptError
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.ReceiptType
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.model.ShareMessageDraft
import com.omkar.dairy.domain.model.TenDayCycle
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import com.omkar.dairy.domain.rate.RateLookupRequest
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.domain.rate.RateProvider
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.repository.MilkCollectionRepository
import com.omkar.dairy.domain.repository.ReceiptRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.domain.usecase.MilkVariationEvaluator
import com.omkar.dairy.domain.usecase.MilkVariationSummary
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
import java.math.BigDecimal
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
    ReceiptError.INVALID_SALARY_SLIP_DATA -> R.string.err_salary_slip_invalid_data
    ReceiptError.UNAUTHORIZED_ACCESS -> R.string.p12_err_unauthorized
    ReceiptError.SESSION_EXPIRED -> R.string.err_session_expired
    ReceiptError.INSUFFICIENT_ADVANCE_BALANCE -> R.string.err_ledger_adjust_exceeds_advance
    ReceiptError.INSUFFICIENT_FEED_BALANCE -> R.string.err_bill_insufficient_feed
    ReceiptError.EDIT_REASON_REQUIRED -> R.string.p9_dialog_reason_required
    ReceiptError.INVALID_DEDUCTION_MODE -> R.string.err_bill_invalid_mode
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

data class TenDaySlipUiState(
    val selectedCustomerId: Long? = null,
    val month: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
    val year: Int = Calendar.getInstance().get(Calendar.YEAR),
    val cycle: TenDayCycle = currentDefaultTenDayCycle(),
    val startDate: String = computeCycleDates(
        Calendar.getInstance().get(Calendar.YEAR),
        Calendar.getInstance().get(Calendar.MONTH) + 1,
        currentDefaultTenDayCycle()
    ).first,
    val endDate: String = computeCycleDates(
        Calendar.getInstance().get(Calendar.YEAR),
        Calendar.getInstance().get(Calendar.MONTH) + 1,
        currentDefaultTenDayCycle()
    ).second,
    val data: TenDayMilkSlipData? = null,
    val salarySlips: List<CustomerSalarySlip> = emptyList(),
    val generatedReceipt: ReceiptRecord? = null,
    val isLoading: Boolean = false
)

fun currentDefaultTenDayCycle(): TenDayCycle {
    val day = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
    return when {
        day <= 10 -> TenDayCycle.CYCLE_1_TO_10
        day <= 20 -> TenDayCycle.CYCLE_11_TO_20
        else -> TenDayCycle.CYCLE_21_TO_END
    }
}

fun computeCycleDates(year: Int, month: Int, cycle: TenDayCycle): Pair<String, String> {
    val cal = Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, (month - 1).coerceIn(0, 11))
        set(Calendar.DAY_OF_MONTH, 1)
    }
    val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val (startDay, endDay) = when (cycle) {
        TenDayCycle.CYCLE_1_TO_10 -> 1 to 10.coerceAtMost(maxDay)
        TenDayCycle.CYCLE_11_TO_20 -> 11 to 20.coerceAtMost(maxDay)
        TenDayCycle.CYCLE_21_TO_END -> 21 to maxDay
        TenDayCycle.FULL_MONTH -> 1 to maxDay
    }
    val startIso = String.format(Locale.US, "%04d-%02d-%02d", year, month, startDay)
    val endIso = String.format(Locale.US, "%04d-%02d-%02d", year, month, endDay)
    return startIso to endIso
}

class ReceiptViewModel(
    private val receiptRepository: ReceiptRepository,
    private val customerRepository: CustomerRepository,
    private val settingsRepository: SettingsRepository,
    private val milkCollectionRepository: MilkCollectionRepository? = null,
    private val rateProvider: RateProvider? = null
) : ViewModel() {

    val appSettings: StateFlow<AppSettings> = settingsRepository.observeSettings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val activeLanguage: StateFlow<AppLanguage> = appSettings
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

    private val _tenDaySlipState = MutableStateFlow(TenDaySlipUiState())
    val tenDaySlipState: StateFlow<TenDaySlipUiState> = _tenDaySlipState.asStateFlow()

    private val _tenDaySaveVariationAlert = MutableStateFlow<MilkVariationSummary?>(null)
    val tenDaySaveVariationAlert: StateFlow<MilkVariationSummary?> = _tenDaySaveVariationAlert.asStateFlow()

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

    fun saveReceiptToCustomerAccount(receiptId: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            when (val res = receiptRepository.saveReceiptToCustomerAccount(receiptId)) {
                is ReceiptResult.Success -> {
                    val refreshed = receiptRepository.observeReceiptById(receiptId).first()
                    if (refreshed != null) {
                        _previewState.update { it.copy(receipt = refreshed) }
                    }
                    _isBusy.value = false
                    _snackbarRes.value = cloudSyncSnackbarRes(res.data.metadata.syncStatus)
                }

                is ReceiptResult.Failure -> {
                    _isBusy.value = false
                    _errorRes.value = res.error.toStringRes()
                }
            }
        }
    }

    @StringRes
    private fun cloudSyncSnackbarRes(status: CloudSlipSyncStatus): Int = when (status) {
        CloudSlipSyncStatus.SYNCED -> R.string.msg_cloud_slip_saved
        CloudSlipSyncStatus.PENDING_UPLOAD,
        CloudSlipSyncStatus.FAILED -> R.string.msg_cloud_slip_queued
        CloudSlipSyncStatus.AUTH_REQUIRED -> R.string.msg_cloud_slip_auth_queued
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

    fun selectTenDayCustomerAndPeriod(
        customerId: Long?,
        month: Int,
        year: Int,
        cycle: TenDayCycle
    ) {
        val (startIso, endIso) = computeCycleDates(year, month, cycle)
        _tenDaySlipState.update {
            it.copy(
                selectedCustomerId = customerId,
                month = month,
                year = year,
                cycle = cycle,
                startDate = startIso,
                endDate = endIso,
                generatedReceipt = null
            )
        }
        if (customerId != null) {
            loadTenDaySlip(customerId, startIso, endIso)
        }
    }

    fun loadTenDaySlip(customerId: Long, startDate: String, endDate: String) {
        viewModelScope.launch {
            _tenDaySlipState.update {
                it.copy(
                    selectedCustomerId = customerId,
                    startDate = startDate,
                    endDate = endDate,
                    isLoading = true
                )
            }
            val data = receiptRepository.getTenDayMilkSlipData(customerId, startDate, endDate)
            val salarySlips = receiptRepository.getOrBuildSalarySlipsForPeriod(customerId, startDate, endDate)
            _tenDaySlipState.update {
                it.copy(
                    data = data,
                    salarySlips = salarySlips,
                    isLoading = false
                )
            }
        }
    }

    fun saveEditedSalarySlip(
        milkType: MilkType,
        totalLiters: Double,
        avgFat: Double,
        avgSnf: Double,
        ratePerLiter: BigDecimal,
        milkAmount: BigDecimal,
        deductions: BigDecimal,
        advancesAdjusted: BigDecimal,
        netPayable: BigDecimal,
        remarks: String?,
        onSaved: () -> Unit = {}
    ) {
        val current = _tenDaySlipState.value
        val custId = current.selectedCustomerId ?: return
        viewModelScope.launch {
            _isBusy.value = true
            when (
                val res = receiptRepository.saveEditedSalarySlip(
                    customerId = custId,
                    startDate = current.startDate,
                    endDate = current.endDate,
                    milkType = milkType,
                    totalLiters = totalLiters,
                    avgFat = avgFat,
                    avgSnf = avgSnf,
                    ratePerLiter = ratePerLiter,
                    milkAmount = milkAmount,
                    deductions = deductions,
                    advancesAdjusted = advancesAdjusted,
                    netPayable = netPayable,
                    remarks = remarks
                )
            ) {
                is ReceiptResult.Success -> {
                    val refreshedSlips = receiptRepository.getOrBuildSalarySlipsForPeriod(
                        custId,
                        current.startDate,
                        current.endDate
                    )
                    _tenDaySlipState.update {
                        it.copy(
                            salarySlips = refreshedSlips,
                            generatedReceipt = null
                        )
                    }
                    _isBusy.value = false
                    _snackbarRes.value = R.string.msg_salary_slip_saved
                    onSaved()
                }

                is ReceiptResult.Failure -> {
                    _isBusy.value = false
                    _errorRes.value = res.error.toStringRes()
                }
            }
        }
    }

    fun generateSalarySlipPdf(
        milkType: MilkType,
        onReady: (ReceiptRecord) -> Unit
    ) {
        val current = _tenDaySlipState.value
        val custId = current.selectedCustomerId ?: return
        viewModelScope.launch {
            _isBusy.value = true
            val lang = settingsRepository.observeSettings().first().language
            when (
                val res = receiptRepository.generateSalarySlipReceipt(
                    customerId = custId,
                    startDate = current.startDate,
                    endDate = current.endDate,
                    milkType = milkType,
                    language = lang
                )
            ) {
                is ReceiptResult.Success -> {
                    _isBusy.value = false
                    onReady(res.data)
                }

                is ReceiptResult.Failure -> {
                    _isBusy.value = false
                    _errorRes.value = res.error.toStringRes()
                }
            }
        }
    }

    fun dismissTenDaySaveVariationAlert() {
        _tenDaySaveVariationAlert.value = null
    }

    fun saveTenDaySlipToCustomerAccount(
        bypassVariationAlert: Boolean = false,
        onComplete: (ReceiptRecord?) -> Unit = {}
    ) {
        val current = _tenDaySlipState.value
        val custId = current.selectedCustomerId ?: return
        viewModelScope.launch {
            _isBusy.value = true
            if (!bypassVariationAlert) {
                val slipData = current.data
                val alert = evaluateTenDaySlipVariation(
                    customerId = custId,
                    slipData = slipData,
                    startDate = current.startDate,
                    endDate = current.endDate
                )
                if (alert != null && alert.isEvaluated && alert.hasAnyAlert) {
                    _isBusy.value = false
                    _tenDaySaveVariationAlert.value = alert
                    return@launch
                }
            }
            _tenDaySaveVariationAlert.value = null
            val lang = settingsRepository.observeSettings().first().language
            when (
                val res = receiptRepository.saveTenDaySlipToCustomerAccount(
                    customerId = custId,
                    startDate = current.startDate,
                    endDate = current.endDate,
                    language = lang
                )
            ) {
                is ReceiptResult.Success -> {
                    val receipt = res.data.receipt ?: receiptRepository.observeReceiptsForCustomer(custId).first()
                        .firstOrNull {
                            it.receiptNumber == res.data.metadata.receiptNumber &&
                                it.periodStartDate == current.startDate &&
                                it.periodEndDate == current.endDate
                        }
                    if (receipt != null) {
                        _tenDaySlipState.update { it.copy(generatedReceipt = receipt) }
                    }
                    _isBusy.value = false
                    _snackbarRes.value = cloudSyncSnackbarRes(res.data.metadata.syncStatus)
                    onComplete(receipt)
                }

                is ReceiptResult.Failure -> {
                    _isBusy.value = false
                    _errorRes.value = res.error.toStringRes()
                    onComplete(null)
                }
            }
        }
    }

    suspend fun lookupRateForSalarySlipEdit(
        milkType: MilkType,
        fat: Double,
        snf: Double,
        dateIso: String
    ): RateLookupResult? {
        val provider = rateProvider ?: return null
        if (!fat.isFinite() || fat <= 0.0 || !snf.isFinite() || snf <= 0.0) {
            return RateLookupResult.Pending(RatePendingReason.NO_ACTIVE_CHART_FOR_DATE)
        }
        val primary = provider.lookupRate(
            RateLookupRequest(
                collectionDate = dateIso,
                session = CollectionSession.MORNING,
                milkType = milkType,
                fat = fat,
                snf = snf
            )
        )
        return if (primary is RateLookupResult.Calculated) {
            primary
        } else {
            provider.lookupRate(
                RateLookupRequest(
                    collectionDate = dateIso,
                    session = CollectionSession.EVENING,
                    milkType = milkType,
                    fat = fat,
                    snf = snf
                )
            )
        }
    }

    suspend fun evaluateSalarySlipVariation(
        customerId: Long,
        milkType: MilkType,
        totalEntries: Int,
        totalLiters: Double,
        avgFat: Double,
        avgSnf: Double,
        periodStartDate: String,
        periodEndDate: String
    ): MilkVariationSummary? {
        val perEntryLiters = if (totalEntries > 1) totalLiters / totalEntries.toDouble() else totalLiters
        return evaluatePeriodMetricsVariation(
            customerId = customerId,
            milkType = milkType,
            perEntryLiters = perEntryLiters,
            fat = avgFat,
            snf = avgSnf,
            startDate = periodStartDate,
            endDate = periodEndDate
        )
    }

    private suspend fun evaluateTenDaySlipVariation(
        customerId: Long,
        slipData: TenDayMilkSlipData?,
        startDate: String,
        endDate: String
    ): MilkVariationSummary? {
        if (slipData == null) return null
        val cowCount = slipData.cowDailyRows.sumOf {
            (if (it.morning != null) 1 else 0) + (if (it.evening != null) 1 else 0)
        }
        slipData.cowTotals?.takeIf { cowCount > 0 && it.combinedLiters > 0.0 }?.let { t ->
            val summary = evaluatePeriodMetricsVariation(
                customerId = customerId,
                milkType = MilkType.COW,
                perEntryLiters = t.combinedLiters / cowCount.coerceAtLeast(1),
                fat = t.combinedAvgFat,
                snf = t.combinedAvgSnf,
                startDate = startDate,
                endDate = endDate
            )
            if (summary != null && summary.isEvaluated && summary.hasAnyAlert) return summary
        }
        val buffaloCount = slipData.buffaloDailyRows.sumOf {
            (if (it.morning != null) 1 else 0) + (if (it.evening != null) 1 else 0)
        }
        slipData.buffaloTotals?.takeIf { buffaloCount > 0 && it.combinedLiters > 0.0 }?.let { t ->
            val summary = evaluatePeriodMetricsVariation(
                customerId = customerId,
                milkType = MilkType.BUFFALO,
                perEntryLiters = t.combinedLiters / buffaloCount.coerceAtLeast(1),
                fat = t.combinedAvgFat,
                snf = t.combinedAvgSnf,
                startDate = startDate,
                endDate = endDate
            )
            if (summary != null && summary.isEvaluated && summary.hasAnyAlert) return summary
        }
        return null
    }

    private suspend fun evaluatePeriodMetricsVariation(
        customerId: Long,
        milkType: MilkType,
        perEntryLiters: Double,
        fat: Double,
        snf: Double,
        startDate: String,
        endDate: String
    ): MilkVariationSummary? {
        val repo = milkCollectionRepository ?: return null
        val settings = settingsRepository.observeSettings().first()
        if (!settings.variationAlertsEnabled || (milkType != MilkType.COW && milkType != MilkType.BUFFALO)) {
            return null
        }
        val lookback = settings.variationLookbackCount.coerceIn(1, 100)
        val minSamples = settings.variationMinSamples.coerceIn(1, 30)
        val recent = repo.getRecentValidCollectionsForVariation(
            customerId = customerId,
            milkType = milkType,
            excludeCollectionId = 0L,
            limit = lookback + 30
        )
        val outsidePeriod = recent.filter { it.collectionDate < startDate || it.collectionDate > endDate }
        val baseline = when {
            outsidePeriod.size >= minSamples -> outsidePeriod.take(lookback)
            recent.size >= minSamples -> recent.take(lookback)
            else -> emptyList()
        }
        if (baseline.size < minSamples) return null
        return MilkVariationEvaluator.evaluate(
            recentCollections = baseline,
            milkType = milkType,
            liters = perEntryLiters,
            fat = fat,
            snf = snf,
            settings = settings
        )
    }

    fun ensureTenDaySlipPdf(onReady: (ReceiptRecord) -> Unit) {
        val current = _tenDaySlipState.value
        val custId = current.selectedCustomerId ?: return
        val cached = current.generatedReceipt
        if (cached != null &&
            cached.customerId == custId &&
            cached.periodStartDate == current.startDate &&
            cached.periodEndDate == current.endDate &&
            cached.fileUri?.let { File(it).exists() } == true
        ) {
            onReady(cached)
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val lang = settingsRepository.observeSettings().first().language
            when (
                val res = receiptRepository.generateTenDayMilkSlipReceipt(
                    customerId = custId,
                    startDate = current.startDate,
                    endDate = current.endDate,
                    language = lang
                )
            ) {
                is ReceiptResult.Success -> {
                    _isBusy.value = false
                    _tenDaySlipState.update { it.copy(generatedReceipt = res.data) }
                    onReady(res.data)
                }

                is ReceiptResult.Failure -> {
                    _isBusy.value = false
                    _errorRes.value = res.error.toStringRes()
                }
            }
        }
    }

    fun generateOrUpdateTenDayBill(
        mode: AdvanceDeductionMode,
        appliedAdvanceDeduction: BigDecimal,
        appliedFeedDeduction: BigDecimal,
        reason: String?,
        onDone: (Boolean) -> Unit = {}
    ) {
        val current = _tenDaySlipState.value
        val custId = current.selectedCustomerId ?: return
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val lang = settingsRepository.observeSettings().first().language
            when (
                val res = receiptRepository.generateOrUpdateTenDayBill(
                    customerId = custId,
                    startDate = current.startDate,
                    endDate = current.endDate,
                    mode = mode,
                    appliedAdvanceDeduction = appliedAdvanceDeduction,
                    appliedFeedDeduction = appliedFeedDeduction,
                    reason = reason,
                    language = lang
                )
            ) {
                is ReceiptResult.Success -> {
                    val refreshed = receiptRepository.getTenDayMilkSlipData(custId, current.startDate, current.endDate)
                    _tenDaySlipState.update {
                        it.copy(data = refreshed, generatedReceipt = null)
                    }
                    _isBusy.value = false
                    _snackbarRes.value = R.string.r6_msg_bill_generated
                    onDone(true)
                }
                is ReceiptResult.Failure -> {
                    _isBusy.value = false
                    _errorRes.value = res.error.toStringRes()
                    onDone(false)
                }
            }
        }
    }

    fun updateAdvanceDeductionSettings(
        mode: AdvanceDeductionMode,
        fixedAmount: String
    ) {
        viewModelScope.launch {
            settingsRepository.updateAdvanceDeductionSettings(mode, fixedAmount)
            _snackbarRes.value = R.string.r6_msg_advance_mode_saved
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
        private val settingsRepository: SettingsRepository,
        private val milkCollectionRepository: MilkCollectionRepository? = null,
        private val rateProvider: RateProvider? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ReceiptViewModel(
                receiptRepository = receiptRepository,
                customerRepository = customerRepository,
                settingsRepository = settingsRepository,
                milkCollectionRepository = milkCollectionRepository,
                rateProvider = rateProvider
            ) as T
        }
    }
}
