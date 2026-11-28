package com.omkar.dairy.presentation.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PaymentEntryScreen(
    viewModel: PaymentViewModel,
    preselectedCustomerId: Long?,
    onBack: () -> Unit,
    onSavedSuccess: () -> Unit
) {
    LaunchedEffect(preselectedCustomerId) {
        viewModel.initForm(preselectedCustomerId)
    }

    val state by viewModel.formState.collectAsStateWithLifecycle()
    val customers by viewModel.allCustomers.collectAsStateWithLifecycle()
    val selectedCustomer = remember(customers, state.selectedCustomerId) {
        customers.firstOrNull { it.customerId == state.selectedCustomerId }
    }
    val summaryFlow = remember(state.selectedCustomerId) {
        state.selectedCustomerId?.let { viewModel.observeCustomerSummary(it) }
    }
    val summary by (summaryFlow?.collectAsStateWithLifecycle(initialValue = null)
        ?: remember { mutableStateOf(null) })

    val snackbarHostState = remember { SnackbarHostState() }
    var showCustomerPicker by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    val savedMsg = appString(R.string.msg_payment_saved)
    LaunchedEffect(state.savedTransaction) {
        if (state.savedTransaction != null) {
            snackbarHostState.showSnackbar(savedMsg)
            viewModel.consumeSavedTransaction()
            onSavedSuccess()
        }
    }

    val errMsg = state.errorRes?.let { appString(it) }
    LaunchedEffect(errMsg) {
        if (errMsg != null) {
            snackbarHostState.showSnackbar(errMsg)
            viewModel.consumeError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.payment_entry_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("payment_entry_back_button")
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
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .testTag("payment_entry_form"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = OmkarColors.MintSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = appString(R.string.payment_manual_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Customer Picker
                item {
                    OutlinedButton(
                        onClick = { showCustomerPicker = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("payment_select_customer_button")
                    ) {
                        Icon(Icons.Rounded.PersonSearch, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            selectedCustomer?.let { "${it.customerCode} • ${it.customerName}" }
                                ?: appString(R.string.select_customer_label)
                        )
                    }
                }

                // Live Balance Banner for selected customer
                summary?.let { s ->
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LedgerMetricTile(
                                label = appString(R.string.label_outstanding_balance),
                                value = formatRupees(s.outstandingPayableBalance),
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricTile(
                                label = appString(R.string.label_remaining_advance),
                                value = formatRupees(s.remainingAdvanceBalance),
                                accentColor = OmkarColors.BuffaloAccent,
                                containerColor = OmkarColors.BuffaloCardBg,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Payment Date
                item {
                    DatePickerFieldRow(
                        label = appString(R.string.payment_date_label),
                        isoDate = state.paymentDate,
                        onClick = { showDatePicker = true },
                        testTag = "payment_date_button"
                    )
                }

                // Payment Amount
                item {
                    OutlinedTextField(
                        value = state.amountInput,
                        onValueChange = viewModel::updateAmount,
                        label = { Text(appString(R.string.payment_amount_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("payment_amount_input")
                    )
                }

                // Payment Type
                item {
                    Text(
                        text = appString(R.string.payment_type_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PaymentType.entries.forEach { pt ->
                            FilterChip(
                                selected = state.paymentType == pt,
                                onClick = { viewModel.updatePaymentType(pt) },
                                label = { Text(paymentTypeLabel(pt)) },
                                modifier = Modifier.testTag("payment_type_${pt.name}")
                            )
                        }
                    }
                }

                // Payment Mode
                item {
                    Text(
                        text = appString(R.string.payment_mode_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PaymentMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.paymentMode == mode,
                                onClick = { viewModel.updatePaymentMode(mode) },
                                label = { Text(paymentModeLabel(mode)) },
                                modifier = Modifier.testTag("payment_mode_${mode.name}")
                            )
                        }
                    }
                }

                // Reference Number & Remarks
                item {
                    OutlinedTextField(
                        value = state.referenceNumber,
                        onValueChange = viewModel::updateReferenceNumber,
                        label = { Text(appString(R.string.label_reference_optional)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("payment_reference_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = state.remarks,
                        onValueChange = viewModel::updateRemarks,
                        label = { Text(appString(R.string.label_remarks_optional)) },
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("payment_remarks_input")
                    )
                }

                // Submit Button
                item {
                    Button(
                        onClick = viewModel::requestSaveConfirmation,
                        enabled = !state.isSaving,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("payment_save_button")
                    ) {
                        Text(appString(R.string.action_record_payment))
                    }
                }
            }
        }
    }

    if (showCustomerPicker) {
        CustomerSelectorDialog(
            customers = customers,
            onSelect = {
                viewModel.selectCustomer(it.customerId)
                showCustomerPicker = false
            },
            onDismiss = { showCustomerPicker = false }
        )
    }

    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = state.paymentDate,
            onDateSelected = viewModel::updateDate,
            onDismiss = { showDatePicker = false }
        )
    }

    if (state.showConfirmDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDialogs,
            title = { Text(appString(R.string.confirm_payment_title)) },
            text = {
                Text(
                    appString(
                        R.string.confirm_payment_message,
                        selectedCustomer?.customerName ?: "",
                        "₹${state.amountInput.trim()}",
                        paymentModeLabel(state.paymentMode),
                        DateTimeFormatterUtil.formatIndianDate(state.paymentDate)
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.submitPayment(confirmOverpayment = false) },
                    modifier = Modifier.testTag("payment_confirm_save_button")
                ) {
                    Text(appString(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDialogs) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }

    if (state.showOverpaymentConfirmDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDialogs,
            title = { Text(appString(R.string.confirm_overpayment_title)) },
            text = { Text(appString(R.string.confirm_overpayment_message)) },
            confirmButton = {
                Button(
                    onClick = { viewModel.submitPayment(confirmOverpayment = true) },
                    modifier = Modifier.testTag("payment_confirm_overpayment_button")
                ) {
                    Text(appString(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDialogs) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentHistoryScreen(
    viewModel: PaymentViewModel,
    customerIdFilter: Long?,
    onBack: () -> Unit,
    onAddPayment: (Long?) -> Unit,
    onOpenCustomerLedger: (Long) -> Unit,
    onGeneratePaymentReceipt: (Long) -> Unit = {},
    onSharePaymentReceipt: (Long) -> Unit = {}
) {
    val paymentsFlow = remember(customerIdFilter) {
        if (customerIdFilter != null) viewModel.observePaymentsForCustomer(customerIdFilter)
        else viewModel.recentPayments
    }
    val payments by paymentsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val customers by viewModel.allCustomers.collectAsStateWithLifecycle()
    val custMap = remember(customers) { customers.associateBy { it.customerId } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.payment_history_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("payment_history_back_button")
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
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onAddPayment(customerIdFilter) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                modifier = Modifier.testTag("payment_history_add_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = appString(R.string.action_record_payment))
            }
        }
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
                    .widthIn(max = 680.dp)
                    .testTag("payment_history_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (payments.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = appString(R.string.payments_empty_list),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    }
                } else {
                    items(payments, key = { it.transactionId }) { tx ->
                        val cust = custMap[tx.customerId]
                        PaymentHistoryRowCard(
                            tx = tx,
                            customerLabel = cust?.let { "${it.customerCode} • ${it.customerName}" }
                                ?: "#${tx.customerId}",
                            onClick = { onOpenCustomerLedger(tx.customerId) },
                            onGenerateReceipt = { onGeneratePaymentReceipt(tx.transactionId) },
                            onShareReceipt = { onSharePaymentReceipt(tx.transactionId) }
                        )
                    }
                }
                item { Spacer(modifier = Modifier.height(72.dp)) }
            }
        }
    }
}

@Composable
private fun PaymentHistoryRowCard(
    tx: LedgerTransaction,
    customerLabel: String,
    onClick: () -> Unit,
    onGenerateReceipt: () -> Unit = {},
    onShareReceipt: () -> Unit = {}
) {
    val amt = if (tx.debitAmount.compareTo(java.math.BigDecimal.ZERO) > 0) tx.debitAmount else tx.creditAmount
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = customerLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = formatRupees(amt),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = OmkarColors.SuccessGreen
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${DateTimeFormatterUtil.formatIndianDate(tx.transactionDate)} • ${
                        tx.paymentMode?.let { paymentModeLabel(it) } ?: ""
                    } • ${tx.paymentType?.let { paymentTypeLabel(it) } ?: txTypeLabel(tx.transactionType)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TransactionStatusBadge(tx.status)
            }
            tx.referenceNumber?.takeIf { it.isNotBlank() }?.let { ref ->
                Text(
                    text = "${appString(R.string.label_reference_no)}: $ref",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (tx.status != LedgerTransactionStatus.REVERSED) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onGenerateReceipt,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("payment_pdf_btn_${tx.transactionId}")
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
                            .testTag("payment_share_btn_${tx.transactionId}")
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
