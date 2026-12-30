package com.omkar.dairy.presentation.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AdvanceAdjustment
import com.omkar.dairy.domain.model.AdvanceStatus
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AdvanceEntryScreen(
    viewModel: AdvanceViewModel,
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

    val snackbarHostState = remember { SnackbarHostState() }
    var showCustomerPicker by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    val savedMsg = appString(R.string.msg_advance_saved)
    LaunchedEffect(state.savedAdvance) {
        if (state.savedAdvance != null) {
            snackbarHostState.showSnackbar(savedMsg)
            viewModel.consumeSavedAdvance()
            onSavedSuccess()
        }
    }

    val errMsg = state.errorRes?.let { appString(it) }
    LaunchedEffect(errMsg) {
        if (errMsg != null) {
            snackbarHostState.showSnackbar(errMsg)
            viewModel.consumeFormError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.advance_entry_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("advance_entry_back_button")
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
                    .testTag("advance_entry_form"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    OutlinedButton(
                        onClick = { showCustomerPicker = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("advance_select_customer_button")
                    ) {
                        Icon(Icons.Rounded.PersonSearch, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            selectedCustomer?.let { "${it.customerCode} • ${it.customerName}" }
                                ?: appString(R.string.select_customer_label)
                        )
                    }
                }

                item {
                    DatePickerFieldRow(
                        label = appString(R.string.advance_date_label),
                        isoDate = state.advanceDate,
                        onClick = { showDatePicker = true },
                        testTag = "advance_date_button"
                    )
                }

                item {
                    OutlinedTextField(
                        value = state.amountInput,
                        onValueChange = viewModel::updateAmount,
                        label = { Text(appString(R.string.advance_amount_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("advance_amount_input")
                    )
                }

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
                                label = { Text(paymentModeLabel(mode)) }
                            )
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = state.purpose,
                        onValueChange = viewModel::updatePurpose,
                        label = { Text(appString(R.string.label_purpose_optional)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("advance_purpose_input")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = state.referenceNumber,
                        onValueChange = viewModel::updateReferenceNumber,
                        label = { Text(appString(R.string.label_reference_optional)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = state.remarks,
                        onValueChange = viewModel::updateRemarks,
                        label = { Text(appString(R.string.label_remarks_optional)) },
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                item {
                    Button(
                        onClick = viewModel::requestSaveConfirmation,
                        enabled = !state.isSaving,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("advance_save_button")
                    ) {
                        Text(appString(R.string.action_give_advance))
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
            initialIsoDate = state.advanceDate,
            onDateSelected = viewModel::updateDate,
            onDismiss = { showDatePicker = false }
        )
    }

    if (state.showConfirmDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissFormDialog,
            title = { Text(appString(R.string.confirm_advance_title)) },
            text = {
                Text(
                    appString(
                        R.string.confirm_advance_message,
                        selectedCustomer?.customerName ?: "",
                        "₹${state.amountInput.trim()}",
                        paymentModeLabel(state.paymentMode),
                        DateTimeFormatterUtil.formatIndianDate(state.advanceDate)
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = viewModel::saveAdvance,
                    modifier = Modifier.testTag("advance_confirm_save_button")
                ) {
                    Text(appString(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissFormDialog) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvanceHistoryScreen(
    viewModel: AdvanceViewModel,
    customerIdFilter: Long?,
    onBack: () -> Unit,
    onGiveAdvance: (Long?) -> Unit,
    onGenerateAdvanceReceipt: (Long) -> Unit = {},
    onShareAdvanceReceipt: (Long) -> Unit = {}
) {
    val advancesFlow = remember(customerIdFilter) {
        if (customerIdFilter != null) viewModel.observeAdvancesForCustomer(customerIdFilter)
        else viewModel.allAdvances
    }
    val advances by advancesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val statusFilter by viewModel.statusFilter.collectAsStateWithLifecycle()
    val actionState by viewModel.actionState.collectAsStateWithLifecycle()

    val adjustmentsFlow = remember(customerIdFilter) {
        customerIdFilter?.let { viewModel.observeAdjustmentsForCustomer(it) }
    }
    val adjustments by (adjustmentsFlow?.collectAsStateWithLifecycle(initialValue = emptyList())
        ?: remember { mutableStateOf(emptyList()) })

    val filteredAdvances = remember(advances, statusFilter) {
        if (statusFilter == null) advances
        else advances.filter { it.status == statusFilter }
    }

    val totals = remember(advances) {
        val given = advances.fold(BigDecimal.ZERO) { a, v -> a.add(v.originalAmount) }.setScale(2, RoundingMode.HALF_UP)
        val remaining = advances
            .filter { it.status == AdvanceStatus.ACTIVE || it.status == AdvanceStatus.PARTIALLY_ADJUSTED }
            .fold(BigDecimal.ZERO) { a, v -> a.add(v.remainingAmount) }
            .setScale(2, RoundingMode.HALF_UP)
        val settled = given.subtract(remaining).coerceAtLeast(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
        Triple(given, settled, remaining)
    }

    val snackbarHostState = remember { SnackbarHostState() }
    var advanceToAdjust by remember { mutableStateOf<CustomerAdvance?>(null) }
    var advanceToClose by remember { mutableStateOf<CustomerAdvance?>(null) }

    val snackText = actionState.snackbarMessageRes?.let { appString(it) }
    LaunchedEffect(snackText) {
        if (snackText != null) {
            snackbarHostState.showSnackbar(snackText)
            viewModel.consumeActionSnackbar()
        }
    }
    val errText = actionState.errorRes?.let { appString(it) }
    LaunchedEffect(errText) {
        if (errText != null) {
            snackbarHostState.showSnackbar(errText)
            viewModel.consumeActionError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.advance_history_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("advance_history_back_button")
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
                onClick = { onGiveAdvance(customerIdFilter) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                modifier = Modifier.testTag("advance_history_add_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = appString(R.string.action_give_advance))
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
                    .widthIn(max = 680.dp)
                    .testTag("advance_history_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LedgerMetricTile(
                            label = appString(R.string.label_total_advance_given),
                            value = formatRupees(totals.first),
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        LedgerMetricTile(
                            label = appString(R.string.label_total_advance_adjusted),
                            value = formatRupees(totals.second),
                            accentColor = OmkarColors.SuccessGreen,
                            containerColor = OmkarColors.SuccessBg,
                            modifier = Modifier.weight(1f)
                        )
                        LedgerMetricTile(
                            label = appString(R.string.label_remaining_advance),
                            value = formatRupees(totals.third),
                            accentColor = OmkarColors.BuffaloAccent,
                            containerColor = OmkarColors.BuffaloCardBg,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = statusFilter == null,
                            onClick = { viewModel.setStatusFilter(null) },
                            label = { Text(appString(R.string.filter_all)) }
                        )
                        FilterChip(
                            selected = statusFilter == AdvanceStatus.ACTIVE,
                            onClick = { viewModel.setStatusFilter(AdvanceStatus.ACTIVE) },
                            label = { Text(appString(R.string.advance_status_active)) }
                        )
                        FilterChip(
                            selected = statusFilter == AdvanceStatus.PARTIALLY_ADJUSTED,
                            onClick = { viewModel.setStatusFilter(AdvanceStatus.PARTIALLY_ADJUSTED) },
                            label = { Text(appString(R.string.advance_status_partial)) }
                        )
                        FilterChip(
                            selected = statusFilter == AdvanceStatus.FULLY_ADJUSTED,
                            onClick = { viewModel.setStatusFilter(AdvanceStatus.FULLY_ADJUSTED) },
                            label = { Text(appString(R.string.advance_status_full)) }
                        )
                        FilterChip(
                            selected = statusFilter == AdvanceStatus.CLOSED,
                            onClick = { viewModel.setStatusFilter(AdvanceStatus.CLOSED) },
                            label = { Text(appString(R.string.advance_status_closed)) }
                        )
                    }
                }

                if (filteredAdvances.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = appString(R.string.advance_empty_list),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(18.dp)
                            )
                        }
                    }
                } else {
                    items(filteredAdvances, key = { it.advanceId }) { adv ->
                        AdvanceCard(
                            advance = adv,
                            onAdjustClick = { advanceToAdjust = adv },
                            onCloseClick = { advanceToClose = adv },
                            onGenerateReceipt = { onGenerateAdvanceReceipt(adv.advanceId) },
                            onShareReceipt = { onShareAdvanceReceipt(adv.advanceId) }
                        )
                    }
                }

                if (adjustments.isNotEmpty()) {
                    item {
                        Text(
                            text = appString(R.string.section_advance_adjustments_history),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    items(adjustments, key = { it.adjustmentId }) { adj ->
                        AdvanceAdjustmentHistoryCard(adj)
                    }
                }

                item { Spacer(modifier = Modifier.height(72.dp)) }
            }
        }
    }

    advanceToAdjust?.let { adv ->
        AdjustAdvanceDialog(
            advance = adv,
            onDismiss = { advanceToAdjust = null },
            onSubmit = { dateIso, amtRaw, remarks ->
                advanceToAdjust = null
                viewModel.adjustAdvance(adv.advanceId, dateIso, amtRaw, remarks)
            }
        )
    }

    advanceToClose?.let { adv ->
        AlertDialog(
            onDismissRequest = { advanceToClose = null },
            title = { Text(appString(R.string.confirm_close_advance_title)) },
            text = { Text(appString(R.string.confirm_close_advance_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        val id = adv.advanceId
                        advanceToClose = null
                        viewModel.closeAdvance(id, null)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_close_advance_button")
                ) {
                    Text(appString(R.string.action_close_advance))
                }
            },
            dismissButton = {
                TextButton(onClick = { advanceToClose = null }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }

    if (actionState.pendingOverPayableAdvanceId != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissOverPayableDialog,
            title = { Text(appString(R.string.confirm_adjust_advance_title)) },
            text = { Text(appString(R.string.confirm_over_payable_adjust_message)) },
            confirmButton = {
                Button(onClick = viewModel::confirmOverPayableAdjustment) {
                    Text(appString(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissOverPayableDialog) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun AdvanceCard(
    advance: CustomerAdvance,
    onAdjustClick: () -> Unit,
    onCloseClick: () -> Unit,
    onGenerateReceipt: () -> Unit = {},
    onShareReceipt: () -> Unit = {}
) {
    val canAdjust = (advance.status == AdvanceStatus.ACTIVE || advance.status == AdvanceStatus.PARTIALLY_ADJUSTED) &&
        advance.remainingAmount.compareTo(BigDecimal.ZERO) > 0
    val canClose = advance.status != AdvanceStatus.CLOSED

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("advance_card_${advance.advanceId}")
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
                    if (advance.customerName.isNotBlank()) {
                        Text(
                            text = "${advance.customerCode} • ${advance.customerName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "${DateTimeFormatterUtil.formatIndianDate(advance.advanceDate)} • ${
                            paymentModeLabel(advance.paymentMode)
                        }",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AdvanceStatusBadge(advance.status)
            }

            advance.purpose?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = appString(R.string.advance_original_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatRupees(advance.originalAmount),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = appString(R.string.advance_remaining_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatRupees(advance.remainingAmount),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = OmkarColors.BuffaloAccent
                    )
                }
            }

            if (canAdjust || canClose) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (canAdjust) {
                        Button(
                            onClick = onAdjustClick,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("adjust_advance_button_${advance.advanceId}")
                        ) {
                            Icon(Icons.Rounded.SyncAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(appString(R.string.action_adjust_advance))
                        }
                    }
                    if (canClose) {
                        OutlinedButton(
                            onClick = onCloseClick,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("close_advance_button_${advance.advanceId}")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(appString(R.string.action_close_advance))
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onGenerateReceipt,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("advance_pdf_btn_${advance.advanceId}")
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
                        .testTag("advance_share_btn_${advance.advanceId}")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(appString(R.string.action_share_summary))
                }
            }
        }
    }
}

@Composable
private fun AdvanceAdjustmentHistoryCard(adj: AdvanceAdjustment) {
    val isRev = adj.isReversed || adj.adjustmentKind == com.omkar.dairy.domain.model.AdvanceAdjustmentKind.REVERSED
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = buildString {
                        append("${DateTimeFormatterUtil.formatIndianDate(adj.adjustmentDate)} • Adv #${adj.advanceId}")
                        if (isRev) append(" • ${appString(R.string.label_adjustment_reversed)}")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isRev) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                )
                adj.remarks?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = formatRupees(adj.adjustmentAmount),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (isRev) MaterialTheme.colorScheme.onSurfaceVariant else OmkarColors.SuccessGreen
            )
        }
    }
}

@Composable
private fun AdjustAdvanceDialog(
    advance: CustomerAdvance,
    onDismiss: () -> Unit,
    onSubmit: (String, String, String?) -> Unit
) {
    var dateIso by remember { mutableStateOf(DateTimeFormatterUtil.todayIsoDate()) }
    var amount by remember { mutableStateOf(advance.remainingAmount.toPlainString()) }
    var remarks by remember { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text(appString(R.string.confirm_adjust_advance_title)) },
            text = { Text(appString(R.string.confirm_adjust_advance_message, "₹${amount.trim()}")) },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirm = false
                        onSubmit(dateIso, amount, remarks)
                    },
                    modifier = Modifier.testTag("confirm_adjust_advance_save")
                ) {
                    Text(appString(R.string.action_adjust_advance))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(appString(R.string.action_adjust_advance)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${appString(R.string.advance_remaining_label)}: ${formatRupees(advance.remainingAmount)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = OmkarColors.BuffaloAccent
                    )
                    DatePickerFieldRow(
                        label = appString(R.string.payment_date_label),
                        isoDate = dateIso,
                        onClick = { showDatePicker = true },
                        testTag = "adjust_advance_date_button"
                    )
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it },
                        label = { Text(appString(R.string.payment_amount_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("adjust_advance_amount_input")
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
                    onClick = { showConfirm = true },
                    enabled = amount.isNotBlank(),
                    modifier = Modifier.testTag("adjust_advance_next_button")
                ) {
                    Text(appString(R.string.action_adjust_advance))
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
