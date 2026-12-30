package com.omkar.dairy.presentation.receipts

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.data.receipt.PdfPrintHelper
import com.omkar.dairy.data.receipt.WhatsAppShareHelper
import com.omkar.dairy.domain.model.CustomerSalarySlip
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.model.TenDayCycle
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.usecase.MilkVariationSummary
import com.omkar.dairy.presentation.collection.MilkVariationConfirmDialog
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.CustomerSelectorDialog
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.launch
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TenDaySalarySlipScreen(
    viewModel: ReceiptViewModel,
    initialCustomerId: Long?,
    dairyName: String? = null,
    onBack: () -> Unit,
    onOpenRateChart: () -> Unit = {}
) {
    val state by viewModel.tenDaySlipState.collectAsStateWithLifecycle()
    val customers by viewModel.allCustomers.collectAsStateWithLifecycle()
    val tenDayVariationAlert by viewModel.tenDaySaveVariationAlert.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val errorRes by viewModel.errorRes.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()
    val lang by viewModel.activeLanguage.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showCustomerPicker by remember { mutableStateOf(false) }
    var pendingSaveReceiptId by remember { mutableStateOf<Long?>(null) }
    var editingSalarySlip by remember { mutableStateOf<CustomerSalarySlip?>(null) }
    var showBillEditorDialog by remember { mutableStateOf(false) }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val rId = pendingSaveReceiptId
        pendingSaveReceiptId = null
        if (uri != null && rId != null) {
            viewModel.saveReceiptCopyToUri(rId, uri.toString())
        }
    }

    LaunchedEffect(initialCustomerId, customers.size) {
        val targetId = initialCustomerId ?: state.selectedCustomerId ?: customers.firstOrNull()?.customerId
        if (targetId != null && (state.selectedCustomerId != targetId || state.data == null)) {
            viewModel.selectTenDayCustomerAndPeriod(targetId, state.month, state.year, state.cycle)
        }
    }

    val errText = errorRes?.let { appString(it) }
    LaunchedEffect(errText) {
        if (errText != null) {
            snackbarHostState.showSnackbar(errText)
            viewModel.consumeError()
        }
    }

    val snackText = snackbarRes?.let { appString(it) }
    LaunchedEffect(snackText) {
        if (snackText != null) {
            snackbarHostState.showSnackbar(snackText)
            viewModel.consumeSnackbar()
        }
    }

    val selectedCustomer = remember(customers, state.selectedCustomerId) {
        customers.firstOrNull { it.customerId == state.selectedCustomerId }
    }
    val slip = state.data
    val subtitleDairy = slip?.dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: dairyName

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = selectedCustomer?.let { "${it.customerCode} - ${it.customerName}" }
                                ?: appString(R.string.title_ten_day_salary_slip),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitleDairy.isNullOrBlank()) {
                            Text(
                                text = subtitleDairy,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("ten_day_slip_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            viewModel.ensureTenDaySlipPdf { rec ->
                                val file = rec.fileUri?.let { File(it) }
                                if (file != null && file.exists()) {
                                    val ok = PdfPrintHelper.printPdfFile(context, file, rec.receiptNumber)
                                    viewModel.postSnackbar(if (ok) R.string.msg_print_opened else R.string.msg_share_open_failed)
                                } else {
                                    viewModel.postSnackbar(R.string.err_receipt_file_missing)
                                }
                            }
                        },
                        enabled = slip != null && !isBusy,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("ten_day_slip_print_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Print,
                            contentDescription = appString(R.string.slip_btn_print)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                )
            )
        },
        bottomBar = {
            if (slip != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                        if (isBusy) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Button(
                            onClick = { viewModel.saveTenDaySlipToCustomerAccount(bypassVariationAlert = false) },
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("ten_day_slip_save_to_account_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDone,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = appString(R.string.action_save_to_account),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SlipBottomActionItem(
                                icon = Icons.Rounded.PictureAsPdf,
                                label = appString(R.string.action_save_pdf_copy),
                                tint = MaterialTheme.colorScheme.primary,
                                enabled = !isBusy,
                                testTag = "ten_day_slip_save_pdf_button",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    viewModel.ensureTenDaySlipPdf { rec ->
                                        pendingSaveReceiptId = rec.receiptId
                                        saveLauncher.launch(rec.fileName)
                                    }
                                }
                            )
                            SlipBottomActionItem(
                                icon = Icons.AutoMirrored.Rounded.Chat,
                                label = appString(R.string.slip_btn_whatsapp),
                                tint = OmkarColors.SuccessGreen,
                                enabled = !isBusy,
                                testTag = "ten_day_slip_whatsapp_button",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    viewModel.ensureTenDaySlipPdf { rec ->
                                        val file = rec.fileUri?.let { File(it) }
                                        if (file != null && file.exists()) {
                                            val ok = WhatsAppShareHelper.sharePdf(
                                                context = context,
                                                pdfFile = file,
                                                caption = "${rec.receiptNumber} - ${rec.customerName}",
                                                preferWhatsApp = true
                                            )
                                            if (ok) {
                                                viewModel.recordShareAction(
                                                    channel = ShareChannel.WHATSAPP,
                                                    customerId = rec.customerId,
                                                    receiptId = rec.receiptId,
                                                    mobile = rec.customerMobile,
                                                    summary = "Shared 10-day slip ${rec.receiptNumber}"
                                                )
                                                viewModel.postSnackbar(R.string.msg_share_opened)
                                            } else {
                                                viewModel.postSnackbar(R.string.msg_share_open_failed)
                                            }
                                        } else {
                                            viewModel.postSnackbar(R.string.err_receipt_file_missing)
                                        }
                                    }
                                }
                            )
                            SlipBottomActionItem(
                                icon = Icons.Rounded.Share,
                                label = appString(R.string.slip_btn_share),
                                tint = MaterialTheme.colorScheme.primary,
                                enabled = !isBusy,
                                testTag = "ten_day_slip_share_button",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    viewModel.ensureTenDaySlipPdf { rec ->
                                        val file = rec.fileUri?.let { File(it) }
                                        if (file != null && file.exists()) {
                                            val ok = WhatsAppShareHelper.sharePdf(
                                                context = context,
                                                pdfFile = file,
                                                caption = "${rec.receiptNumber} - ${rec.customerName}",
                                                preferWhatsApp = false
                                            )
                                            if (ok) {
                                                viewModel.recordShareAction(
                                                    channel = ShareChannel.CHOOSER,
                                                    customerId = rec.customerId,
                                                    receiptId = rec.receiptId,
                                                    mobile = rec.customerMobile,
                                                    summary = "Shared 10-day slip ${rec.receiptNumber}"
                                                )
                                                viewModel.postSnackbar(R.string.msg_share_opened)
                                            } else {
                                                viewModel.postSnackbar(R.string.msg_share_open_failed)
                                            }
                                        } else {
                                            viewModel.postSnackbar(R.string.err_receipt_file_missing)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .testTag("ten_day_salary_slip_screen"),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Filter Card: Customer + Month Stepper + Cycle Chips
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Full-width Customer selector row above Month stepper to avoid "CU..." truncation
                            OutlinedButton(
                                onClick = { showCustomerPicker = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("ten_day_select_customer_button")
                            ) {
                                Icon(Icons.Rounded.PersonSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = selectedCustomer?.let { "${it.customerCode} • ${it.customerName}" }
                                        ?: appString(R.string.select_customer_label),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = {
                                            val prevMonth = if (state.month == 1) 12 else state.month - 1
                                            val prevYear = if (state.month == 1) state.year - 1 else state.year
                                            viewModel.selectTenDayCustomerAndPeriod(
                                                state.selectedCustomerId,
                                                prevMonth,
                                                prevYear,
                                                state.cycle
                                            )
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("ten_day_prev_month_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                            contentDescription = appString(R.string.action_back)
                                        )
                                    }
                                    Text(
                                        text = "${monthDisplayName(state.month, lang.code)} ${state.year}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                    IconButton(
                                        onClick = {
                                            val nextMonth = if (state.month == 12) 1 else state.month + 1
                                            val nextYear = if (state.month == 12) state.year + 1 else state.year
                                            viewModel.selectTenDayCustomerAndPeriod(
                                                state.selectedCustomerId,
                                                nextMonth,
                                                nextYear,
                                                state.cycle
                                            )
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("ten_day_next_month_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = appString(R.string.action_next_day)
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TenDayCycle.entries.forEach { cycleOption ->
                                    val labelRes = when (cycleOption) {
                                        TenDayCycle.CYCLE_1_TO_10 -> R.string.cycle_1_to_10
                                        TenDayCycle.CYCLE_11_TO_20 -> R.string.cycle_11_to_20
                                        TenDayCycle.CYCLE_21_TO_END -> R.string.cycle_21_to_end
                                        TenDayCycle.FULL_MONTH -> R.string.cycle_full_month
                                    }
                                    FilterChip(
                                        selected = state.cycle == cycleOption,
                                        onClick = {
                                            viewModel.selectTenDayCustomerAndPeriod(
                                                state.selectedCustomerId,
                                                state.month,
                                                state.year,
                                                cycleOption
                                            )
                                        },
                                        label = { Text(appString(labelRes)) },
                                        modifier = Modifier.testTag("ten_day_cycle_${cycleOption.name}")
                                    )
                                }
                            }
                        }
                    }
                }

                when {
                    state.isLoading -> {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }

                    state.selectedCustomerId == null -> {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = appString(R.string.err_ledger_customer_required),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    }

                    slip != null -> {
                        // Req 4: Show Advance Deduction Breakdown ONLY AFTER the 10-day bill is generated.
                        val finalized = slip.finalizedBill
                        if (finalized != null) {
                            item {
                                PostBillAdvanceBreakdownCard(
                                    bill = finalized,
                                    onEditBill = { showBillEditorDialog = true }
                                )
                            }
                        } else if (slip.billPreview != null) {
                            item {
                                Button(
                                    onClick = { showBillEditorDialog = true },
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .testTag("generate_ten_day_bill_button")
                                ) {
                                    Icon(Icons.Rounded.Calculate, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(appString(R.string.r6_generate_bill_title))
                                }
                            }
                        }

                        item {
                            TenDaySlipDocumentCard(slip = slip)
                        }

                        if (state.salarySlips.isNotEmpty()) {
                            item {
                                Text(
                                    text = appString(R.string.salary_slips_section_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            items(state.salarySlips.size) { index ->
                                val salarySlip = state.salarySlips[index]
                                SalarySlipOwnerCard(
                                    salarySlip = salarySlip,
                                    langCode = lang.code,
                                    isBusy = isBusy,
                                    onEdit = { editingSalarySlip = salarySlip },
                                    onSavePdf = {
                                        viewModel.generateSalarySlipPdf(salarySlip.milkType) { rec ->
                                            pendingSaveReceiptId = rec.receiptId
                                            saveLauncher.launch(rec.fileName)
                                        }
                                    },
                                    onPrint = {
                                        viewModel.generateSalarySlipPdf(salarySlip.milkType) { rec ->
                                            val file = rec.fileUri?.let { File(it) }
                                            if (file != null && file.exists()) {
                                                val ok = PdfPrintHelper.printPdfFile(context, file, rec.receiptNumber)
                                                viewModel.postSnackbar(if (ok) R.string.msg_print_opened else R.string.msg_share_open_failed)
                                            } else {
                                                viewModel.postSnackbar(R.string.err_receipt_file_missing)
                                            }
                                        }
                                    },
                                    onShare = {
                                        viewModel.generateSalarySlipPdf(salarySlip.milkType) { rec ->
                                            val file = rec.fileUri?.let { File(it) }
                                            if (file != null && file.exists()) {
                                                val ok = WhatsAppShareHelper.sharePdf(
                                                    context = context,
                                                    pdfFile = file,
                                                    caption = "${rec.receiptNumber} - ${rec.customerName}",
                                                    preferWhatsApp = false
                                                )
                                                if (ok) {
                                                    viewModel.recordShareAction(
                                                        channel = ShareChannel.CHOOSER,
                                                        customerId = rec.customerId,
                                                        receiptId = rec.receiptId,
                                                        mobile = rec.customerMobile,
                                                        summary = "Shared salary slip ${rec.receiptNumber}"
                                                    )
                                                    viewModel.postSnackbar(R.string.msg_share_opened)
                                                } else {
                                                    viewModel.postSnackbar(R.string.msg_share_open_failed)
                                                }
                                            } else {
                                                viewModel.postSnackbar(R.string.err_receipt_file_missing)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }

    if (showCustomerPicker) {
        CustomerSelectorDialog(
            customers = customers,
            onSelect = {
                viewModel.selectTenDayCustomerAndPeriod(
                    it.customerId,
                    state.month,
                    state.year,
                    state.cycle
                )
                showCustomerPicker = false
            },
            onDismiss = { showCustomerPicker = false }
        )
    }

    tenDayVariationAlert?.let { alertSummary ->
        MilkVariationConfirmDialog(
            customer = selectedCustomer,
            summary = alertSummary,
            isSaving = isBusy,
            periodContextText = "${DateTimeFormatterUtil.formatIndianDate(state.startDate)} – ${DateTimeFormatterUtil.formatIndianDate(state.endDate)}",
            onContinueSave = {
                viewModel.saveTenDaySlipToCustomerAccount(bypassVariationAlert = true)
            },
            onCancelAndCorrect = {
                viewModel.dismissTenDaySaveVariationAlert()
            }
        )
    }

    if (showBillEditorDialog && slip?.billPreview != null) {
        GenerateOrEditTenDayBillDialog(
            preview = slip.billPreview,
            isBusy = isBusy,
            onDismiss = { showBillEditorDialog = false },
            onConfirmGenerate = { mode, appliedAdv, appliedFeed, reason ->
                viewModel.generateOrUpdateTenDayBill(
                    mode = mode,
                    appliedAdvanceDeduction = appliedAdv,
                    appliedFeedDeduction = appliedFeed,
                    reason = reason,
                    onDone = { ok -> if (ok) showBillEditorDialog = false }
                )
            }
        )
    }

    editingSalarySlip?.let { target ->
        EditSalarySlipDialog(
            viewModel = viewModel,
            customer = selectedCustomer,
            salarySlip = target,
            isBusy = isBusy,
            onOpenRateChart = {
                editingSalarySlip = null
                onOpenRateChart()
            },
            onDismiss = { editingSalarySlip = null },
            onConfirmSave = { liters, avgFat, avgSnf, ratePerLiter, milkAmount, deductions, advancesAdjusted, netPayable, remarks ->
                viewModel.saveEditedSalarySlip(
                    milkType = target.milkType,
                    totalLiters = liters,
                    avgFat = avgFat,
                    avgSnf = avgSnf,
                    ratePerLiter = ratePerLiter,
                    milkAmount = milkAmount,
                    deductions = deductions,
                    advancesAdjusted = advancesAdjusted,
                    netPayable = netPayable,
                    remarks = remarks,
                    onSaved = { editingSalarySlip = null }
                )
            }
        )
    }
}

@Composable
private fun SalarySlipOwnerCard(
    salarySlip: CustomerSalarySlip,
    langCode: String,
    isBusy: Boolean,
    onEdit: () -> Unit,
    onSavePdf: () -> Unit,
    onPrint: () -> Unit,
    onShare: () -> Unit
) {
    val isCow = salarySlip.milkType == MilkType.COW
    val titleRes = if (isCow) R.string.salary_slip_cow_title else R.string.salary_slip_buffalo_title
    val badgeBg = if (isCow) Color(0xFFE6F4F1) else Color(0xFFE0F2FE)
    val badgeFg = if (isCow) Color(0xFF0D7377) else Color(0xFF0369A1)

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("salary_slip_card_${salarySlip.milkType.name}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                        Text(
                            text = appString(titleRes),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "${salarySlip.slipNumber} • ${DateTimeFormatterUtil.formatIndianDate(salarySlip.periodStartDate)} – ${DateTimeFormatterUtil.formatIndianDate(salarySlip.periodEndDate)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (salarySlip.isManuallyEdited) {
                    Surface(shape = RoundedCornerShape(6.dp), color = OmkarColors.WarningBg) {
                        Text(
                            text = appString(R.string.salary_slip_edited_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.WarningAmber,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            SalarySlipKeyValueRow(appString(R.string.salary_slip_total_entries), "${salarySlip.totalEntries}")
            SalarySlipKeyValueRow(appString(R.string.slip_col_liters), String.format(Locale.US, "%.2f L", salarySlip.totalLiters))
            SalarySlipKeyValueRow(
                appString(R.string.salary_slip_avg_fat_snf),
                String.format(Locale.US, "%.1f / %.1f", salarySlip.avgFat, salarySlip.avgSnf)
            )
            SalarySlipKeyValueRow(appString(R.string.salary_slip_rate_per_liter), CollectionMoneyCalculator.formatCurrency(salarySlip.ratePerLiter))
            SalarySlipKeyValueRow(appString(R.string.slip_summary_milk_amt), CollectionMoneyCalculator.formatCurrency(salarySlip.milkAmount))
            SalarySlipKeyValueRow(appString(R.string.slip_summary_deduction), CollectionMoneyCalculator.formatCurrency(salarySlip.deductions))
            SalarySlipKeyValueRow(appString(R.string.salary_slip_advances_adjusted), CollectionMoneyCalculator.formatCurrency(salarySlip.advancesAdjusted))
            SalarySlipKeyValueRow(
                label = appString(R.string.slip_summary_net_payable),
                value = CollectionMoneyCalculator.formatCurrency(salarySlip.netPayable),
                highlight = true
            )
            SalarySlipKeyValueRow(appString(R.string.slip_summary_closing_due), CollectionMoneyCalculator.formatCurrency(salarySlip.closingDue))

            salarySlip.remarks?.takeIf { it.isNotBlank() }?.let { rem ->
                Text(
                    text = "${appString(R.string.label_remarks_short)}: $rem",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (salarySlip.isManuallyEdited) {
                val timeStr = salarySlip.modifiedAt?.let { DateTimeFormatterUtil.formatTimestamp(it, langCode) } ?: ""
                Text(
                    text = appString(
                        R.string.salary_slip_modified_by_fmt,
                        salarySlip.modifiedBy ?: "Owner",
                        timeStr
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = OmkarColors.WarningAmber
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = onEdit,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("edit_salary_slip_button_${salarySlip.milkType.name}")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(appString(R.string.action_edit), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onSavePdf,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("pdf_salary_slip_button_${salarySlip.milkType.name}")
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(appString(R.string.action_pdf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(
                    onClick = onPrint,
                    enabled = !isBusy,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("print_salary_slip_button_${salarySlip.milkType.name}")
                ) {
                    Icon(Icons.Rounded.Print, contentDescription = appString(R.string.slip_btn_print))
                }
                IconButton(
                    onClick = onShare,
                    enabled = !isBusy,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("share_salary_slip_button_${salarySlip.milkType.name}")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = appString(R.string.slip_btn_share))
                }
            }
        }
    }
}

@Composable
private fun SalarySlipKeyValueRow(
    label: String,
    value: String,
    highlight: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (highlight) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal
        )
        Text(
            text = value,
            style = if (highlight) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            fontWeight = if (highlight) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun EditSalarySlipDialog(
    viewModel: ReceiptViewModel,
    customer: com.omkar.dairy.domain.model.Customer?,
    salarySlip: CustomerSalarySlip,
    isBusy: Boolean,
    onOpenRateChart: () -> Unit,
    onDismiss: () -> Unit,
    onConfirmSave: (
        liters: Double,
        avgFat: Double,
        avgSnf: Double,
        ratePerLiter: BigDecimal,
        milkAmount: BigDecimal,
        deductions: BigDecimal,
        advancesAdjusted: BigDecimal,
        netPayable: BigDecimal,
        remarks: String?
    ) -> Unit
) {
    val scope = rememberCoroutineScope()
    var litersText by remember(salarySlip) { mutableStateOf(String.format(Locale.US, "%.2f", salarySlip.totalLiters)) }
    var fatText by remember(salarySlip) { mutableStateOf(String.format(Locale.US, "%.1f", salarySlip.avgFat)) }
    var snfText by remember(salarySlip) { mutableStateOf(String.format(Locale.US, "%.1f", salarySlip.avgSnf)) }
    var rateText by remember(salarySlip) { mutableStateOf(salarySlip.ratePerLiter.setScale(2, RoundingMode.HALF_UP).toPlainString()) }
    var milkAmountText by remember(salarySlip) { mutableStateOf(salarySlip.milkAmount.setScale(2, RoundingMode.HALF_UP).toPlainString()) }
    var deductionsText by remember(salarySlip) { mutableStateOf(salarySlip.deductions.setScale(2, RoundingMode.HALF_UP).toPlainString()) }
    var advAdjustedText by remember(salarySlip) { mutableStateOf(salarySlip.advancesAdjusted.setScale(2, RoundingMode.HALF_UP).toPlainString()) }
    var netPayableText by remember(salarySlip) { mutableStateOf(salarySlip.netPayable.setScale(2, RoundingMode.HALF_UP).toPlainString()) }
    var remarksText by remember(salarySlip) { mutableStateOf(salarySlip.remarks.orEmpty()) }
    var qualityEdited by remember(salarySlip) { mutableStateOf(false) }
    var litersEdited by remember(salarySlip) { mutableStateOf(false) }
    var rateLookupResult by remember(salarySlip) { mutableStateOf<RateLookupResult?>(null) }
    var isCheckingRate by remember { mutableStateOf(false) }
    var pendingVariationSummary by remember { mutableStateOf<MilkVariationSummary?>(null) }
    var validationError by remember { mutableStateOf<Int?>(null) }
    var showConfirmSaveDialog by remember { mutableStateOf(false) }

    fun recalculateTotalsFromRate(resolvedRate: BigDecimal) {
        val l = litersText.trim().toDoubleOrNull() ?: return
        val newMilkAmt = CollectionMoneyCalculator.calculateTotal(l, resolvedRate)
        val ded = CollectionMoneyCalculator.parseBigDecimalOrNull(deductionsText.trim()) ?: BigDecimal.ZERO
        val adv = CollectionMoneyCalculator.parseBigDecimalOrNull(advAdjustedText.trim()) ?: BigDecimal.ZERO
        val newNet = newMilkAmt.subtract(ded).subtract(adv).setScale(2, RoundingMode.HALF_UP)
        milkAmountText = newMilkAmt.setScale(2, RoundingMode.HALF_UP).toPlainString()
        netPayableText = newNet.toPlainString()
    }

    LaunchedEffect(fatText, snfText, salarySlip.milkType, salarySlip.periodEndDate) {
        val f = fatText.trim().toDoubleOrNull()
        val s = snfText.trim().toDoubleOrNull()
        if (f != null && f > 0.0 && s != null && s > 0.0) {
            val res = viewModel.lookupRateForSalarySlipEdit(
                milkType = salarySlip.milkType,
                fat = f,
                snf = s,
                dateIso = salarySlip.periodEndDate
            )
            rateLookupResult = res
            if (res is RateLookupResult.Calculated && qualityEdited) {
                val scaledRate = res.ratePerLiter.setScale(2, RoundingMode.HALF_UP)
                rateText = scaledRate.toPlainString()
                recalculateTotalsFromRate(scaledRate)
            }
        } else {
            rateLookupResult = null
        }
    }

    val isRateMissing = rateLookupResult is RateLookupResult.Pending

    val titleRes = if (salarySlip.milkType == MilkType.COW) {
        R.string.salary_slip_edit_cow_title
    } else {
        R.string.salary_slip_edit_buffalo_title
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy && !isCheckingRate) onDismiss() },
        title = { Text(appString(titleRes), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${salarySlip.customerCode} • ${salarySlip.customerName} (${salarySlip.slipNumber})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = litersText,
                    onValueChange = { next ->
                        litersText = next
                        litersEdited = true
                        validationError = null
                        val activeRate = CollectionMoneyCalculator.parseBigDecimalOrNull(rateText.trim())
                        val l = next.trim().toDoubleOrNull()
                        if (activeRate != null && l != null && l >= 0.0) {
                            val newMilk = CollectionMoneyCalculator.calculateTotal(l, activeRate)
                            val ded = CollectionMoneyCalculator.parseBigDecimalOrNull(deductionsText.trim()) ?: BigDecimal.ZERO
                            val adv = CollectionMoneyCalculator.parseBigDecimalOrNull(advAdjustedText.trim()) ?: BigDecimal.ZERO
                            milkAmountText = newMilk.setScale(2, RoundingMode.HALF_UP).toPlainString()
                            netPayableText = newMilk.subtract(ded).subtract(adv).setScale(2, RoundingMode.HALF_UP).toPlainString()
                        }
                    },
                    label = { Text(appString(R.string.slip_col_liters)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("salary_edit_liters_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = fatText,
                        onValueChange = {
                            fatText = it
                            qualityEdited = true
                            validationError = null
                        },
                        label = { Text(appString(R.string.slip_col_fat)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("salary_edit_fat_input")
                    )
                    OutlinedTextField(
                        value = snfText,
                        onValueChange = {
                            snfText = it
                            qualityEdited = true
                            validationError = null
                        },
                        label = { Text(appString(R.string.slip_col_snf)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("salary_edit_snf_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = {
                            val f = fatText.trim().toDoubleOrNull() ?: return@TextButton
                            val s = snfText.trim().toDoubleOrNull() ?: return@TextButton
                            scope.launch {
                                isCheckingRate = true
                                qualityEdited = true
                                val res = viewModel.lookupRateForSalarySlipEdit(
                                    milkType = salarySlip.milkType,
                                    fat = f,
                                    snf = s,
                                    dateIso = salarySlip.periodEndDate
                                )
                                rateLookupResult = res
                                if (res is RateLookupResult.Calculated) {
                                    val scaled = res.ratePerLiter.setScale(2, RoundingMode.HALF_UP)
                                    rateText = scaled.toPlainString()
                                    recalculateTotalsFromRate(scaled)
                                }
                                isCheckingRate = false
                            }
                        },
                        enabled = !isBusy && !isCheckingRate,
                        modifier = Modifier.testTag("salary_edit_recalculate_rate_button")
                    ) {
                        Icon(Icons.Rounded.Calculate, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.action_recalculate_rate))
                    }
                }

                if (isRateMissing) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.testTag("salary_edit_rate_missing_banner")
                    ) {
                        InfoBannerCard(
                            text = appString(R.string.salary_slip_rate_missing_error),
                            icon = Icons.Rounded.WarningAmber,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                        OutlinedButton(
                            onClick = onOpenRateChart,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("salary_edit_configure_rate_chart_button")
                        ) {
                            Text(appString(R.string.action_configure_rate_chart))
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = rateText,
                        onValueChange = { next ->
                            rateText = next
                            validationError = null
                            val r = CollectionMoneyCalculator.parseBigDecimalOrNull(next.trim())
                            val l = litersText.trim().toDoubleOrNull()
                            if (r != null && l != null && l >= 0.0) {
                                val newMilk = CollectionMoneyCalculator.calculateTotal(l, r)
                                val ded = CollectionMoneyCalculator.parseBigDecimalOrNull(deductionsText.trim()) ?: BigDecimal.ZERO
                                val adv = CollectionMoneyCalculator.parseBigDecimalOrNull(advAdjustedText.trim()) ?: BigDecimal.ZERO
                                milkAmountText = newMilk.setScale(2, RoundingMode.HALF_UP).toPlainString()
                                netPayableText = newMilk.subtract(ded).subtract(adv).setScale(2, RoundingMode.HALF_UP).toPlainString()
                            }
                        },
                        label = { Text(appString(R.string.salary_slip_rate_per_liter)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("salary_edit_rate_input")
                    )
                    OutlinedTextField(
                        value = milkAmountText,
                        onValueChange = { milkAmountText = it; validationError = null },
                        label = { Text(appString(R.string.slip_summary_milk_amt)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("salary_edit_milk_amount_input")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = deductionsText,
                        onValueChange = { deductionsText = it; validationError = null },
                        label = { Text(appString(R.string.slip_summary_deduction)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("salary_edit_deductions_input")
                    )
                    OutlinedTextField(
                        value = advAdjustedText,
                        onValueChange = { advAdjustedText = it; validationError = null },
                        label = { Text(appString(R.string.salary_slip_advances_adjusted)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("salary_edit_advances_input")
                    )
                }
                OutlinedTextField(
                    value = netPayableText,
                    onValueChange = { netPayableText = it; validationError = null },
                    label = { Text(appString(R.string.slip_summary_net_payable)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("salary_edit_net_payable_input")
                )
                OutlinedTextField(
                    value = remarksText,
                    onValueChange = { remarksText = it },
                    label = { Text(appString(R.string.label_remarks_short)) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("salary_edit_remarks_input")
                )
                validationError?.let { err ->
                    Text(
                        text = appString(err),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val l = litersText.trim().toDoubleOrNull()
                    val f = fatText.trim().toDoubleOrNull()
                    val s = snfText.trim().toDoubleOrNull()
                    val r = CollectionMoneyCalculator.parseBigDecimalOrNull(rateText.trim())
                    val m = CollectionMoneyCalculator.parseBigDecimalOrNull(milkAmountText.trim())
                    val d = CollectionMoneyCalculator.parseBigDecimalOrNull(deductionsText.trim())
                    val a = CollectionMoneyCalculator.parseBigDecimalOrNull(advAdjustedText.trim())
                    val n = CollectionMoneyCalculator.parseBigDecimalOrNull(netPayableText.trim())
                    val valid = l != null && l >= 0.0 &&
                        f != null && f >= 0.0 &&
                        s != null && s >= 0.0 &&
                        r != null && r >= BigDecimal.ZERO &&
                        m != null && m >= BigDecimal.ZERO &&
                        d != null && d >= BigDecimal.ZERO &&
                        a != null && a >= BigDecimal.ZERO &&
                        n != null
                    if (!valid) {
                        validationError = R.string.err_salary_slip_invalid_data
                        return@Button
                    }
                    scope.launch {
                        isCheckingRate = true
                        val checkedRate = viewModel.lookupRateForSalarySlipEdit(
                            milkType = salarySlip.milkType,
                            fat = f,
                            snf = s,
                            dateIso = salarySlip.periodEndDate
                        )
                        rateLookupResult = checkedRate
                        if (checkedRate is RateLookupResult.Pending) {
                            isCheckingRate = false
                            validationError = R.string.salary_slip_rate_missing_error
                            return@launch
                        }
                        val variation = viewModel.evaluateSalarySlipVariation(
                            customerId = salarySlip.customerId,
                            milkType = salarySlip.milkType,
                            totalEntries = salarySlip.totalEntries,
                            totalLiters = l,
                            avgFat = f,
                            avgSnf = s,
                            periodStartDate = salarySlip.periodStartDate,
                            periodEndDate = salarySlip.periodEndDate
                        )
                        isCheckingRate = false
                        if (variation != null && variation.isEvaluated && variation.hasAnyAlert) {
                            pendingVariationSummary = variation
                        } else {
                            showConfirmSaveDialog = true
                        }
                    }
                },
                enabled = !isBusy && !isCheckingRate && !isRateMissing,
                modifier = Modifier.testTag("salary_edit_save_button")
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy && !isCheckingRate) {
                Text(appString(R.string.action_cancel))
            }
        }
    )

    pendingVariationSummary?.let { varSummary ->
        MilkVariationConfirmDialog(
            customer = customer,
            summary = varSummary,
            isSaving = isBusy,
            periodContextText = "${DateTimeFormatterUtil.formatIndianDate(salarySlip.periodStartDate)} – ${DateTimeFormatterUtil.formatIndianDate(salarySlip.periodEndDate)}",
            onContinueSave = {
                pendingVariationSummary = null
                val l = litersText.trim().toDoubleOrNull() ?: return@MilkVariationConfirmDialog
                val f = fatText.trim().toDoubleOrNull() ?: return@MilkVariationConfirmDialog
                val s = snfText.trim().toDoubleOrNull() ?: return@MilkVariationConfirmDialog
                val r = CollectionMoneyCalculator.parseBigDecimalOrNull(rateText.trim()) ?: return@MilkVariationConfirmDialog
                val m = CollectionMoneyCalculator.parseBigDecimalOrNull(milkAmountText.trim()) ?: return@MilkVariationConfirmDialog
                val d = CollectionMoneyCalculator.parseBigDecimalOrNull(deductionsText.trim()) ?: return@MilkVariationConfirmDialog
                val a = CollectionMoneyCalculator.parseBigDecimalOrNull(advAdjustedText.trim()) ?: return@MilkVariationConfirmDialog
                val n = CollectionMoneyCalculator.parseBigDecimalOrNull(netPayableText.trim()) ?: return@MilkVariationConfirmDialog
                onConfirmSave(l, f, s, r, m, d, a, n, remarksText)
            },
            onCancelAndCorrect = {
                pendingVariationSummary = null
            }
        )
    }

    if (showConfirmSaveDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmSaveDialog = false },
            title = { Text(appString(R.string.salary_slip_confirm_save_title), fontWeight = FontWeight.Bold) },
            text = { Text(appString(R.string.salary_slip_confirm_save_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmSaveDialog = false
                        val l = litersText.trim().toDoubleOrNull() ?: return@Button
                        val f = fatText.trim().toDoubleOrNull() ?: return@Button
                        val s = snfText.trim().toDoubleOrNull() ?: return@Button
                        val r = CollectionMoneyCalculator.parseBigDecimalOrNull(rateText.trim()) ?: return@Button
                        val m = CollectionMoneyCalculator.parseBigDecimalOrNull(milkAmountText.trim()) ?: return@Button
                        val d = CollectionMoneyCalculator.parseBigDecimalOrNull(deductionsText.trim()) ?: return@Button
                        val a = CollectionMoneyCalculator.parseBigDecimalOrNull(advAdjustedText.trim()) ?: return@Button
                        val n = CollectionMoneyCalculator.parseBigDecimalOrNull(netPayableText.trim()) ?: return@Button
                        onConfirmSave(l, f, s, r, m, d, a, n, remarksText)
                    },
                    modifier = Modifier.testTag("salary_edit_confirm_save_button")
                ) {
                    Text(appString(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmSaveDialog = false }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun SlipBottomActionItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) tint else tint.copy(alpha = 0.4f),
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) tint else tint.copy(alpha = 0.4f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
