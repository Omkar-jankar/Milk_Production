package com.omkar.dairy.presentation.operations

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AnimalFeedSale
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.CustomerSelectorDialog
import com.omkar.dairy.presentation.ledger.DatePickerFieldRow
import com.omkar.dairy.presentation.ledger.LedgerIsoDatePickerDialog
import com.omkar.dairy.presentation.ledger.LedgerMetricTile
import com.omkar.dairy.presentation.ledger.formatRupees
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AnimalFeedScreen(
    viewModel: OperationsViewModel,
    onBack: () -> Unit
) {
    val sales by viewModel.feedSales.collectAsStateWithLifecycle()
    val customers by viewModel.allCustomers.collectAsStateWithLifecycle()
    val formState by viewModel.feedForm.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()

    var showForm by remember { mutableStateOf(false) }
    var filterMode by remember { mutableStateOf<FeedSettlementMode?>(null) }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }
    var showCustomerPicker by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val snackText = snackbarRes?.let { appString(it) }
    LaunchedEffect(snackText) {
        if (snackText != null) {
            snackbarHostState.showSnackbar(snackText)
            viewModel.consumeSnackbar()
        }
    }

    val formErrorText = formState.errorRes?.let { appString(it) }
    LaunchedEffect(formErrorText) {
        if (formErrorText != null && showForm) {
            snackbarHostState.showSnackbar(formErrorText)
        }
    }

    BackHandler(enabled = showForm) {
        showForm = false
    }

    val filteredSales = remember(sales, filterMode) {
        if (filterMode == null) sales else sales.filter { it.settlementMode == filterMode }
    }

    val totalAmount = remember(sales) {
        sales.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.totalAmount) }
    }
    val billDeductTotal = remember(sales) {
        sales.filter { it.settlementMode == FeedSettlementMode.DEDUCT_FROM_BILL }
            .fold(BigDecimal.ZERO) { acc, item -> acc.add(item.totalAmount) }
    }
    val cashTotal = remember(sales) {
        sales.filter { it.settlementMode == FeedSettlementMode.CASH_PAID }
            .fold(BigDecimal.ZERO) { acc, item -> acc.add(item.totalAmount) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (showForm) appString(R.string.feed_add_title)
                        else appString(R.string.feed_screen_title)
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (showForm) showForm = false else onBack()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("feed_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (!showForm) {
                        IconButton(
                            onClick = {
                                viewModel.resetFeedForm()
                                showForm = true
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("feed_top_add_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = appString(R.string.feed_add_title)
                            )
                        }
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
        floatingActionButton = {
            if (!showForm) {
                FloatingActionButton(
                    onClick = {
                        viewModel.resetFeedForm()
                        showForm = true
                    },
                    modifier = Modifier.testTag("feed_add_fab")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = appString(R.string.feed_add_title)
                    )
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
            if (showForm) {
                val selectedCustomer = remember(customers, formState.selectedCustomerId) {
                    customers.firstOrNull { it.customerId == formState.selectedCustomerId }
                }
                val presets = listOf(
                    appString(R.string.feed_preset_goli),
                    appString(R.string.feed_preset_sarki),
                    appString(R.string.feed_preset_mineral),
                    appString(R.string.feed_preset_maka)
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                        .testTag("feed_entry_form"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        OutlinedButton(
                            onClick = { showCustomerPicker = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("feed_select_customer_button")
                        ) {
                            Icon(Icons.Rounded.PersonSearch, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                selectedCustomer?.let { "${it.customerCode} • ${it.customerName}" }
                                    ?: appString(R.string.select_customer_label)
                            )
                        }
                    }

                    item {
                        DatePickerFieldRow(
                            label = appString(R.string.slip_col_date),
                            isoDate = formState.saleDate,
                            onClick = { showDatePicker = true },
                            testTag = "feed_date_button"
                        )
                    }

                    item {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            presets.forEach { preset ->
                                FilterChip(
                                    selected = formState.feedItemName == preset,
                                    onClick = { viewModel.updateFeedItemName(preset) },
                                    label = { Text(preset) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = formState.feedItemName,
                            onValueChange = viewModel::updateFeedItemName,
                            label = { Text(appString(R.string.feed_item_label)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("feed_item_input")
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = formState.quantityInput,
                                onValueChange = viewModel::updateFeedQty,
                                label = { Text(appString(R.string.feed_qty_label)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("feed_qty_input")
                            )
                            OutlinedTextField(
                                value = formState.rateInput,
                                onValueChange = viewModel::updateFeedRate,
                                label = { Text(appString(R.string.feed_rate_label)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("feed_rate_input")
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FeedUnit.entries.forEach { unit ->
                                FilterChip(
                                    selected = formState.unit == unit,
                                    onClick = { viewModel.updateFeedUnit(unit) },
                                    label = { Text(feedUnitLabel(unit)) }
                                )
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = appString(R.string.feed_total_label),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = formatRupees(formState.computedTotal),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    item {
                        Text(
                            text = appString(R.string.feed_settlement_label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FeedSettlementMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = formState.settlementMode == mode,
                                    onClick = { viewModel.updateFeedSettlementMode(mode) },
                                    label = { Text(feedSettlementLabel(mode)) }
                                )
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = formState.remarks,
                            onValueChange = viewModel::updateFeedRemarks,
                            label = { Text(appString(R.string.label_remarks_optional)) },
                            maxLines = 2,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        formErrorText?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                        }
                        Button(
                            onClick = {
                                viewModel.submitFeedSale { showForm = false }
                            },
                            enabled = !formState.isSaving,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("feed_save_button")
                        ) {
                            if (formState.isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(appString(R.string.action_save))
                        }
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                        .testTag("feed_list_screen"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LedgerMetricTile(
                                label = appString(R.string.feed_summary_total_sales),
                                value = formatRupees(totalAmount),
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricTile(
                                label = appString(R.string.feed_summary_bill_deductions),
                                value = formatRupees(billDeductTotal),
                                accentColor = OmkarColors.ErrorRed,
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricTile(
                                label = appString(R.string.feed_summary_cash_sales),
                                value = formatRupees(cashTotal),
                                accentColor = OmkarColors.SuccessGreen,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    item {
                        Button(
                            onClick = {
                                viewModel.resetFeedForm()
                                showForm = true
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("feed_open_form_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(appString(R.string.feed_add_title))
                        }
                    }

                    item {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = filterMode == null,
                                onClick = { filterMode = null },
                                label = { Text(appString(R.string.expenses_cat_all)) }
                            )
                            FeedSettlementMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = filterMode == mode,
                                    onClick = { filterMode = mode },
                                    label = { Text(feedSettlementLabel(mode)) }
                                )
                            }
                        }
                    }

                    if (filteredSales.isEmpty()) {
                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Grass,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Text(
                                        text = appString(R.string.feed_empty),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    } else {
                        items(filteredSales, key = { it.feedSaleId }) { sale ->
                            FeedSaleCard(
                                sale = sale,
                                onDeductFromBill = { viewModel.deductCreditFeedFromBill(sale.feedSaleId) },
                                onDelete = { pendingDeleteId = sale.feedSaleId }
                            )
                        }
                    }

                    item { Spacer(modifier = Modifier.height(64.dp)) }
                }
            }
        }
    }

    if (showCustomerPicker) {
        CustomerSelectorDialog(
            customers = customers,
            onSelect = { c ->
                viewModel.selectFeedCustomer(c.customerId)
                showCustomerPicker = false
            },
            onDismiss = { showCustomerPicker = false }
        )
    }

    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = formState.saleDate,
            onDateSelected = viewModel::updateFeedDate,
            onDismiss = { showDatePicker = false }
        )
    }

    pendingDeleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text(appString(R.string.confirm_delete_entry_title)) },
            text = { Text(appString(R.string.confirm_delete_entry_msg)) },
            confirmButton = {
                Button(onClick = {
                    viewModel.deleteFeedSale(id)
                    pendingDeleteId = null
                }) {
                    Text(appString(R.string.action_delete_entry))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun FeedSaleCard(
    sale: AnimalFeedSale,
    onDeductFromBill: () -> Unit,
    onDelete: () -> Unit
) {
    val qtyStr = if (sale.quantity % 1.0 == 0.0) {
        sale.quantity.toInt().toString()
    } else {
        String.format("%.2f", sale.quantity)
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("feed_card_${sale.feedSaleId}")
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
                    Text(
                        text = "${sale.customerCodeSnapshot} • ${sale.customerNameSnapshot}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = DateTimeFormatterUtil.formatIndianDate(sale.saleDate),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = when (sale.settlementMode) {
                        FeedSettlementMode.DEDUCT_FROM_BILL -> OmkarColors.ErrorBg
                        FeedSettlementMode.CREDIT_DUE -> OmkarColors.WarningBg
                        FeedSettlementMode.CASH_PAID -> OmkarColors.SuccessBg
                    }
                ) {
                    Text(
                        text = feedSettlementLabel(sale.settlementMode),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = when (sale.settlementMode) {
                            FeedSettlementMode.DEDUCT_FROM_BILL -> OmkarColors.ErrorRed
                            FeedSettlementMode.CREDIT_DUE -> OmkarColors.WarningAmber
                            FeedSettlementMode.CASH_PAID -> OmkarColors.SuccessGreen
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = sale.feedItemName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "$qtyStr ${feedUnitLabel(sale.unit)} × ${formatRupees(sale.ratePerUnit)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = formatRupees(sale.totalAmount),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (!sale.remarks.isNullOrBlank()) {
                Text(
                    text = sale.remarks,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (sale.settlementMode == FeedSettlementMode.CREDIT_DUE) {
                    OutlinedButton(
                        onClick = onDeductFromBill,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(appString(R.string.feed_action_deduct_bill))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("feed_delete_${sale.feedSaleId}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = appString(R.string.action_delete_entry),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun feedUnitLabel(unit: FeedUnit): String = when (unit) {
    FeedUnit.BAGS -> appString(R.string.feed_unit_bags)
    FeedUnit.KG -> appString(R.string.feed_unit_kg)
    FeedUnit.PACKET -> appString(R.string.p13_unit_packet)
    FeedUnit.PIECE -> appString(R.string.p13_unit_piece)
}

@Composable
private fun feedSettlementLabel(mode: FeedSettlementMode): String = when (mode) {
    FeedSettlementMode.DEDUCT_FROM_BILL -> appString(R.string.feed_settle_bill_deduct)
    FeedSettlementMode.CREDIT_DUE -> appString(R.string.feed_settle_credit_due)
    FeedSettlementMode.CASH_PAID -> appString(R.string.feed_settle_cash_paid)
}
