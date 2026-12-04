package com.omkar.dairy.presentation.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.LedgerDateFilter
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.ManualAdjustmentType
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.customers.CustomerStatusBadge
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerLedgerDetailScreen(
    viewModel: CustomerLedgerViewModel,
    customerId: Long,
    settings: AppSettings,
    onBack: () -> Unit,
    onRecordPayment: (Long) -> Unit,
    onManageAdvances: (Long) -> Unit,
    onOpenStatement: (Long) -> Unit,
    onOpenStatementPdf: (Long, String?, String?) -> Unit = { _, _, _ -> },
    onShareLedgerSummary: (Long, String?, String?) -> Unit = { _, _, _ -> },
    onOpenMonthlyPdf: (Long) -> Unit = {},
    onOpenCollectionPdf: (Long) -> Unit = {},
    onShareCollection: (Long) -> Unit = {},
    onOpenPaymentPdf: (Long) -> Unit = {},
    onSharePayment: (Long) -> Unit = {},
    onOpenAdvancePdf: (Long) -> Unit = {},
    onShareAdvance: (Long) -> Unit = {},
    onOpenTenDaySlip: (Long) -> Unit = {}
) {
    val summaryFlow = remember(customerId) { viewModel.observeCustomerSummary(customerId) }
    val txFlow = remember(customerId) { viewModel.observeCustomerTransactions(customerId) }
    val auditFlow = remember(customerId) { viewModel.observeCustomerAudits(customerId) }

    val summary by summaryFlow.collectAsStateWithLifecycle(initialValue = null)
    val transactions by txFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val audits by auditFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val detailFilter by viewModel.detailFilter.collectAsStateWithLifecycle()
    val actionState by viewModel.actionState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showManualAdjDialog by remember { mutableStateOf(false) }
    var selectedTxForAction by remember { mutableStateOf<LedgerTransaction?>(null) }
    var showCustomStartPicker by remember { mutableStateOf(false) }
    var showCustomEndPicker by remember { mutableStateOf(false) }

    val snackText = actionState.snackbarMessageRes?.let { appString(it) }
    LaunchedEffect(snackText) {
        if (snackText != null) {
            snackbarHostState.showSnackbar(snackText)
            viewModel.consumeSnackbar()
        }
    }

    val errorText = actionState.errorRes?.let { appString(it) }
    LaunchedEffect(errorText) {
        if (errorText != null) {
            snackbarHostState.showSnackbar(errorText)
            viewModel.consumeError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.ledger_detail_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("ledger_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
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
            val s = summary
            if (s == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .testTag("customer_ledger_detail_screen"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Customer Identity Card
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Text(
                                            text = s.customer.customerCode,
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.ExtraBold
                                            ),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    CustomerStatusBadge(s.customer.status)
                                }
                                Text(
                                    text = s.customer.customerName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${s.customer.village} • ${s.customer.mobileNumber}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${appString(R.string.label_ledger_start_date)}: ${
                                        DateTimeFormatterUtil.formatIndianDate(s.customer.accountStartDate)
                                    }",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Financial Summary Card
                    item {
                        CustomerFinancialSummaryCard(summary = s)
                    }

                    // Separate Advance Account Summary
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = OmkarColors.BuffaloCardBg,
                            border = BorderStroke(1.dp, OmkarColors.BuffaloAccent.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = appString(R.string.advance_history_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.BuffaloAccent
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    SummaryMiniCol(
                                        appString(R.string.label_total_advance_given),
                                        formatRupees(s.totalAdvanceGiven),
                                        Modifier.weight(1f)
                                    )
                                    SummaryMiniCol(
                                        appString(R.string.label_total_advance_adjusted),
                                        formatRupees(s.totalAdvanceAdjusted.add(s.totalAdvanceReturned)),
                                        Modifier.weight(1f)
                                    )
                                    SummaryMiniCol(
                                        appString(R.string.label_remaining_advance),
                                        formatRupees(s.remainingAdvanceBalance),
                                        Modifier.weight(1f),
                                        highlight = OmkarColors.BuffaloAccent
                                    )
                                }
                            }
                        }
                    }

                    // Pending Rate Entries Notice (isolated from finalized earnings)
                    if (s.pendingMilkCount > 0) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = OmkarColors.WarningBg,
                                border = BorderStroke(1.dp, OmkarColors.WarningAmber.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = OmkarColors.WarningAmber
                                    )
                                    Column {
                                        Text(
                                            text = appString(R.string.label_pending_rate_amount),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = OmkarColors.WarningAmber
                                        )
                                        Text(
                                            text = appString(
                                                R.string.label_pending_entries_note,
                                                s.pendingMilkCount,
                                                s.pendingMilkLiters
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OmkarColors.NavyInk
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Quick Action Buttons (2 x 2)
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { onRecordPayment(customerId) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("detail_record_payment_button")
                                ) {
                                    Icon(Icons.Rounded.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(appString(R.string.action_record_payment))
                                }
                                OutlinedButton(
                                    onClick = { onManageAdvances(customerId) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("detail_manage_advance_button")
                                ) {
                                    Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(appString(R.string.action_manage_advance))
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { showManualAdjDialog = true },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("detail_manual_adj_button")
                                ) {
                                    Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(appString(R.string.action_manual_adjustment))
                                }
                                OutlinedButton(
                                    onClick = { onOpenStatement(customerId) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("detail_statement_button")
                                ) {
                                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(appString(R.string.action_view_statement))
                                }
                            }
                            val (resolvedStart, resolvedEnd) = remember(detailFilter) {
                                com.omkar.dairy.domain.usecase.LedgerValidation.resolveDateRange(
                                    filter = detailFilter.dateFilter,
                                    customStartIso = detailFilter.customStartDate,
                                    customEndIso = detailFilter.customEndDate
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onOpenStatementPdf(customerId, resolvedStart, resolvedEnd) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("detail_statement_pdf_button")
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(appString(R.string.action_generate_statement_pdf))
                                }
                                OutlinedButton(
                                    onClick = { onOpenMonthlyPdf(customerId) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("detail_monthly_pdf_button")
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(appString(R.string.action_monthly_statement_pdf))
                                }
                            }
                            OutlinedButton(
                                onClick = { onShareLedgerSummary(customerId, resolvedStart, resolvedEnd) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("detail_share_summary_button")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(appString(R.string.action_share_summary))
                            }
                            Button(
                                onClick = { onOpenTenDaySlip(customerId) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("detail_ten_day_slip_button")
                            ) {
                                Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(appString(R.string.action_ten_day_salary_slip))
                            }
                        }
                    }

                    // Date Filters for Chronological Transactions
                    item {
                        Text(
                            text = appString(R.string.section_transactions_ledger),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LedgerDateFilter.entries.forEach { df ->
                                FilterChip(
                                    selected = detailFilter.dateFilter == df,
                                    onClick = { viewModel.updateDetailDateFilter(df) },
                                    label = { Text(dateFilterLabel(df)) },
                                    modifier = Modifier.testTag("detail_date_filter_${df.name}")
                                )
                            }
                        }
                        if (detailFilter.dateFilter == LedgerDateFilter.CUSTOM) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DatePickerFieldRow(
                                    label = "From",
                                    isoDate = detailFilter.customStartDate.ifEmpty { DateTimeFormatterUtil.todayIsoDate() },
                                    onClick = { showCustomStartPicker = true },
                                    testTag = "detail_custom_start",
                                    modifier = Modifier.weight(1f)
                                )
                                DatePickerFieldRow(
                                    label = "To",
                                    isoDate = detailFilter.customEndDate.ifEmpty { DateTimeFormatterUtil.todayIsoDate() },
                                    onClick = { showCustomEndPicker = true },
                                    testTag = "detail_custom_end",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    if (transactions.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = appString(R.string.ledger_empty_transactions),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    } else {
                        items(transactions, key = { it.transaction.transactionId }) { row ->
                            LedgerTransactionRowCard(
                                row = row,
                                onClick = { selectedTxForAction = row.transaction }
                            )
                        }
                    }

                    // Animal feed separate compatibility note
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = appString(R.string.feed_module_separate_note),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    // Ledger Audit Trail
                    if (audits.isNotEmpty()) {
                        item {
                            Text(
                                text = appString(R.string.section_ledger_audit_trail),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    audits.take(15).forEachIndexed { idx, audit ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.History,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${audit.action} • ${audit.actorName}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                audit.newValue?.let {
                                                    Text(
                                                        text = it,
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                }
                                                Text(
                                                    text = DateTimeFormatterUtil.formatTimestamp(
                                                        audit.createdAt,
                                                        settings.language.code
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        if (idx < audits.take(15).lastIndex) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(24.dp)) }
                }
            }
        }
    }

    if (showManualAdjDialog && summary != null) {
        ManualAdjustmentDialog(
            customerName = summary!!.customer.customerName,
            onDismiss = { showManualAdjDialog = false },
            onSubmit = { type, dateIso, amountRaw, reason, remarks ->
                showManualAdjDialog = false
                viewModel.recordManualAdjustment(
                    customerId = customerId,
                    dateIso = dateIso,
                    adjustmentType = type,
                    amountRaw = amountRaw,
                    reason = reason,
                    remarks = remarks
                )
            }
        )
    }

    selectedTxForAction?.let { tx ->
        TransactionActionDialog(
            transaction = tx,
            onDismiss = { selectedTxForAction = null },
            onReverse = { reason ->
                selectedTxForAction = null
                viewModel.reverseTransaction(tx.transactionId, reason)
            },
            onCorrect = { newDate, newAmt, newNote ->
                selectedTxForAction = null
                viewModel.correctTransaction(tx.transactionId, newDate, newAmt, newNote)
            },
            onGenerateReceiptPdf = {
                selectedTxForAction = null
                when (tx.transactionType) {
                    LedgerTransactionType.MILK_EARNING -> tx.sourceId?.let(onOpenCollectionPdf)
                    LedgerTransactionType.PAYMENT,
                    LedgerTransactionType.ADVANCE_REPAYMENT -> onOpenPaymentPdf(tx.transactionId)
                    LedgerTransactionType.ADVANCE_GIVEN -> tx.sourceId?.let(onOpenAdvancePdf)
                    else -> Unit
                }
            },
            onShareReceipt = {
                selectedTxForAction = null
                when (tx.transactionType) {
                    LedgerTransactionType.MILK_EARNING -> tx.sourceId?.let(onShareCollection)
                    LedgerTransactionType.PAYMENT,
                    LedgerTransactionType.ADVANCE_REPAYMENT -> onSharePayment(tx.transactionId)
                    LedgerTransactionType.ADVANCE_GIVEN -> tx.sourceId?.let(onShareAdvance)
                    else -> Unit
                }
            }
        )
    }

    if (showCustomStartPicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = detailFilter.customStartDate.ifEmpty { DateTimeFormatterUtil.todayIsoDate() },
            onDateSelected = { picked ->
                viewModel.updateDetailDateFilter(
                    LedgerDateFilter.CUSTOM,
                    customStart = picked,
                    customEnd = detailFilter.customEndDate.ifEmpty { picked }
                )
            },
            onDismiss = { showCustomStartPicker = false }
        )
    }

    if (showCustomEndPicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = detailFilter.customEndDate.ifEmpty { DateTimeFormatterUtil.todayIsoDate() },
            onDateSelected = { picked ->
                viewModel.updateDetailDateFilter(
                    LedgerDateFilter.CUSTOM,
                    customStart = detailFilter.customStartDate.ifEmpty { picked },
                    customEnd = picked
                )
            },
            onDismiss = { showCustomEndPicker = false }
        )
    }
}

@Composable
private fun CustomerFinancialSummaryCard(summary: CustomerFinancialSummary) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = appString(R.string.label_current_account_balance),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = 0.85f)
            )
            Text(
                text = formatRupees(summary.outstandingPayableBalance),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                modifier = Modifier.testTag("detail_outstanding_balance")
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.22f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = appString(R.string.label_total_milk_bill),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                    Text(
                        text = formatRupees(summary.totalMilkAmount),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = appString(R.string.label_total_payments),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                    Text(
                        text = formatRupees(summary.totalPayments),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            if (summary.openingBalance.compareTo(BigDecimal.ZERO) != 0 ||
                summary.totalManualCredits.compareTo(BigDecimal.ZERO) > 0 ||
                summary.totalManualDebits.compareTo(BigDecimal.ZERO) > 0
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (summary.openingBalance.compareTo(BigDecimal.ZERO) != 0) {
                        Text(
                            text = "${appString(R.string.label_opening_balance)}: ${formatRupees(summary.openingBalance)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                    val netManual = summary.totalManualCredits.subtract(summary.totalManualDebits)
                    if (netManual.compareTo(BigDecimal.ZERO) != 0) {
                        Text(
                            text = "${appString(R.string.label_manual_adjustments)}: ${formatRupees(netManual)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.9f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryMiniCol(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlight: Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = highlight
        )
    }
}

@Composable
private fun ManualAdjustmentDialog(
    customerName: String,
    onDismiss: () -> Unit,
    onSubmit: (ManualAdjustmentType, String, String, String, String?) -> Unit
) {
    var selectedType by remember { mutableStateOf(ManualAdjustmentType.CREDIT_PAYABLE) }
    var dateIso by remember { mutableStateOf(DateTimeFormatterUtil.todayIsoDate()) }
    var amount by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var remarks by remember { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }
    var showConfirmStep by remember { mutableStateOf(false) }

    if (showConfirmStep) {
        AlertDialog(
            onDismissRequest = { showConfirmStep = false },
            title = { Text(appString(R.string.confirm_manual_adj_title)) },
            text = {
                Text(
                    appString(
                        R.string.confirm_manual_adj_message,
                        customerName,
                        "₹${amount.trim()}"
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmStep = false
                        onSubmit(selectedType, dateIso, amount, reason, remarks)
                    },
                    modifier = Modifier.testTag("confirm_manual_adj_save")
                ) {
                    Text(appString(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmStep = false }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(appString(R.string.action_manual_adjustment)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedType == ManualAdjustmentType.CREDIT_PAYABLE,
                            onClick = { selectedType = ManualAdjustmentType.CREDIT_PAYABLE },
                            label = { Text(appString(R.string.adj_type_credit)) }
                        )
                        FilterChip(
                            selected = selectedType == ManualAdjustmentType.DEBIT_PAYABLE,
                            onClick = { selectedType = ManualAdjustmentType.DEBIT_PAYABLE },
                            label = { Text(appString(R.string.adj_type_debit)) }
                        )
                        FilterChip(
                            selected = selectedType == ManualAdjustmentType.OPENING_BALANCE,
                            onClick = { selectedType = ManualAdjustmentType.OPENING_BALANCE },
                            label = { Text(appString(R.string.adj_type_opening)) }
                        )
                    }
                    DatePickerFieldRow(
                        label = appString(R.string.label_collection_date),
                        isoDate = dateIso,
                        onClick = { showDatePicker = true },
                        testTag = "manual_adj_date_button"
                    )
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it },
                        label = { Text(appString(R.string.payment_amount_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_adj_amount_input")
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text(appString(R.string.label_reason_required)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_adj_reason_input")
                    )
                    OutlinedTextField(
                        value = remarks,
                        onValueChange = { remarks = it },
                        label = { Text(appString(R.string.label_remarks_optional)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { showConfirmStep = true },
                    enabled = amount.isNotBlank() && reason.isNotBlank(),
                    modifier = Modifier.testTag("manual_adj_next_button")
                ) {
                    Text(appString(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }

    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = dateIso,
            onDateSelected = { dateIso = it },
            onDismiss = { showDatePicker = false }
        )
    }
}

@Composable
private fun TransactionActionDialog(
    transaction: LedgerTransaction,
    onDismiss: () -> Unit,
    onReverse: (String) -> Unit,
    onCorrect: (String, String, String) -> Unit,
    onGenerateReceiptPdf: () -> Unit = {},
    onShareReceipt: () -> Unit = {}
) {
    val supportsReceipt = when (transaction.transactionType) {
        LedgerTransactionType.MILK_EARNING -> transaction.sourceId != null
        LedgerTransactionType.PAYMENT,
        LedgerTransactionType.ADVANCE_REPAYMENT -> true
        LedgerTransactionType.ADVANCE_GIVEN -> transaction.sourceId != null
        else -> false
    }
    val canReverse = transaction.status == LedgerTransactionStatus.POSTED &&
        transaction.transactionType != LedgerTransactionType.MILK_EARNING &&
        transaction.transactionType != LedgerTransactionType.REVERSAL

    val canCorrect = transaction.status == LedgerTransactionStatus.POSTED &&
        (transaction.transactionType == LedgerTransactionType.PAYMENT ||
            transaction.transactionType == LedgerTransactionType.MANUAL_CREDIT_ADJUSTMENT ||
            transaction.transactionType == LedgerTransactionType.MANUAL_DEBIT_ADJUSTMENT ||
            transaction.transactionType == LedgerTransactionType.OPENING_BALANCE)

    var mode by remember { mutableStateOf("VIEW") } // VIEW, REVERSE, CORRECT
    var reason by remember { mutableStateOf("") }
    var corrDate by remember { mutableStateOf(transaction.transactionDate) }
    val origAmount = if (transaction.creditAmount > BigDecimal.ZERO) transaction.creditAmount else transaction.debitAmount
    var corrAmount by remember { mutableStateOf(origAmount.toPlainString()) }
    var showDatePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (mode) {
                    "REVERSE" -> appString(R.string.confirm_reverse_tx_title)
                    "CORRECT" -> appString(R.string.action_correct_tx)
                    else -> txTypeLabel(transaction.transactionType)
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (mode) {
                    "REVERSE" -> {
                        Text(appString(R.string.confirm_reverse_tx_message))
                        OutlinedTextField(
                            value = reason,
                            onValueChange = { reason = it },
                            label = { Text(appString(R.string.label_reason_required)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reverse_reason_input")
                        )
                    }

                    "CORRECT" -> {
                        DatePickerFieldRow(
                            label = appString(R.string.payment_date_label),
                            isoDate = corrDate,
                            onClick = { showDatePicker = true },
                            testTag = "correct_tx_date"
                        )
                        OutlinedTextField(
                            value = corrAmount,
                            onValueChange = { corrAmount = it },
                            label = { Text(appString(R.string.payment_amount_label)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("correct_tx_amount")
                        )
                        OutlinedTextField(
                            value = reason,
                            onValueChange = { reason = it },
                            label = { Text(appString(R.string.label_reason_required)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("correct_tx_reason")
                        )
                    }

                    else -> {
                        Text(transaction.description, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "${DateTimeFormatterUtil.formatIndianDate(transaction.transactionDate)} • ${
                                if (transaction.creditAmount > BigDecimal.ZERO) {
                                    "${appString(R.string.label_credit_short)}: ${formatRupees(transaction.creditAmount)}"
                                } else {
                                    "${appString(R.string.label_debit_short)}: ${formatRupees(transaction.debitAmount)}"
                                }
                            }"
                        )
                        TransactionStatusBadge(transaction.status)
                        transaction.remarks?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (transaction.transactionType == LedgerTransactionType.MILK_EARNING) {
                            Text(
                                text = appString(R.string.err_ledger_cannot_reverse_milk),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (supportsReceipt) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onGenerateReceiptPdf,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tx_action_pdf_button")
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.size(4.dp))
                                    Text(appString(R.string.action_generate_receipt_pdf))
                                }
                                OutlinedButton(
                                    onClick = onShareReceipt,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tx_action_share_button")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.size(4.dp))
                                    Text(appString(R.string.action_share_summary))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (mode) {
                "REVERSE" -> {
                    Button(
                        onClick = { onReverse(reason) },
                        enabled = reason.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("confirm_reverse_tx_button")
                    ) {
                        Text(appString(R.string.action_reverse_tx))
                    }
                }

                "CORRECT" -> {
                    Button(
                        onClick = { onCorrect(corrDate, corrAmount, reason) },
                        enabled = reason.isNotBlank() && corrAmount.isNotBlank(),
                        modifier = Modifier.testTag("confirm_correct_tx_button")
                    ) {
                        Text(appString(R.string.action_save))
                    }
                }

                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canCorrect) {
                            OutlinedButton(
                                onClick = { mode = "CORRECT" },
                                modifier = Modifier.testTag("tx_action_correct_button")
                            ) {
                                Text(appString(R.string.action_correct_tx))
                            }
                        }
                        if (canReverse) {
                            Button(
                                onClick = { mode = "REVERSE" },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.testTag("tx_action_reverse_button")
                            ) {
                                Text(appString(R.string.action_reverse_tx))
                            }
                        } else {
                            Button(onClick = onDismiss) {
                                Text(appString(R.string.action_ok))
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        }
    )

    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = corrDate,
            onDateSelected = { corrDate = it },
            onDismiss = { showDatePicker = false }
        )
    }
}
