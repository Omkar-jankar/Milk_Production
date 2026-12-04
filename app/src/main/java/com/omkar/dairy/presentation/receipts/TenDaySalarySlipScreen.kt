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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.data.receipt.PdfPrintHelper
import com.omkar.dairy.data.receipt.WhatsAppShareHelper
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.model.TenDayCycle
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.CustomerSelectorDialog
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TenDaySalarySlipScreen(
    viewModel: ReceiptViewModel,
    initialCustomerId: Long?,
    dairyName: String? = null,
    onBack: () -> Unit
) {
    val state by viewModel.tenDaySlipState.collectAsStateWithLifecycle()
    val customers by viewModel.allCustomers.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val errorRes by viewModel.errorRes.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()
    val lang by viewModel.activeLanguage.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showCustomerPicker by remember { mutableStateOf(false) }
    var pendingSaveReceiptId by remember { mutableStateOf<Long?>(null) }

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
                    color = Color.White,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                ) {
                    Column {
                        HorizontalDivider(color = Color(0xFFE2E8F0))
                        if (isBusy) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SlipBottomActionItem(
                                icon = Icons.Rounded.PictureAsPdf,
                                label = appString(R.string.slip_btn_save_pdf),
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
                                tint = Color(0xFF16A34A),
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
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { showCustomerPicker = true },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("ten_day_select_customer_button")
                                ) {
                                    Icon(Icons.Rounded.PersonSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = selectedCustomer?.let { "${it.customerCode} • ${it.customerName}" }
                                            ?: appString(R.string.select_customer_label),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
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
                        item {
                            TenDaySlipDocumentCard(slip = slip)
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
