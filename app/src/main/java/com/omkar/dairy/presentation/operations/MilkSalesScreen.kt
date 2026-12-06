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
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LocalShipping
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
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.MilkSale
import com.omkar.dairy.domain.model.MilkSaleBuyerType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.DatePickerFieldRow
import com.omkar.dairy.presentation.ledger.LedgerIsoDatePickerDialog
import com.omkar.dairy.presentation.ledger.LedgerMetricTile
import com.omkar.dairy.presentation.ledger.formatRupees
import com.omkar.dairy.presentation.ledger.paymentModeLabel
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MilkSalesScreen(
    viewModel: OperationsViewModel,
    onBack: () -> Unit
) {
    val sales by viewModel.milkSales.collectAsStateWithLifecycle()
    val formState by viewModel.milkSaleForm.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()

    var showForm by remember { mutableStateOf(false) }
    var paidFilter by remember { mutableStateOf<Boolean?>(null) }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }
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

    val filteredSales = remember(sales, paidFilter) {
        when (paidFilter) {
            null -> sales
            true -> sales.filter { it.isPaid }
            false -> sales.filter { !it.isPaid }
        }
    }

    val totalLiters = remember(sales) { sales.sumOf { it.liters } }
    val totalRevenue = remember(sales) {
        sales.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.totalAmount) }
    }
    val pendingCredit = remember(sales) {
        sales.filter { !it.isPaid }
            .fold(BigDecimal.ZERO) { acc, item -> acc.add(item.totalAmount) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (showForm) appString(R.string.milk_sales_add_title)
                        else appString(R.string.milk_sales_title)
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (showForm) showForm = false else onBack()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("milk_sales_back_button")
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
                                viewModel.resetMilkSaleForm()
                                showForm = true
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("milk_sales_top_add_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = appString(R.string.milk_sales_add_title)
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
                        viewModel.resetMilkSaleForm()
                        showForm = true
                    },
                    modifier = Modifier.testTag("milk_sales_add_fab")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = appString(R.string.milk_sales_add_title)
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
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                        .testTag("milk_sales_entry_form"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        DatePickerFieldRow(
                            label = appString(R.string.slip_col_date),
                            isoDate = formState.saleDate,
                            onClick = { showDatePicker = true },
                            testTag = "milk_sales_date_button"
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CollectionSession.entries.forEach { sess ->
                                FilterChip(
                                    selected = formState.session == sess,
                                    onClick = { viewModel.updateSaleSession(sess) },
                                    label = {
                                        Text(
                                            if (sess == CollectionSession.MORNING) {
                                                appString(R.string.session_morning)
                                            } else {
                                                appString(R.string.session_evening)
                                            }
                                        )
                                    }
                                )
                            }
                            listOf(MilkType.COW, MilkType.BUFFALO).forEach { mType ->
                                FilterChip(
                                    selected = formState.milkType == mType,
                                    onClick = { viewModel.updateSaleMilkType(mType) },
                                    label = {
                                        Text(
                                            if (mType == MilkType.COW) {
                                                appString(R.string.milk_type_cow)
                                            } else {
                                                appString(R.string.milk_type_buffalo)
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }

                    item {
                        Text(
                            text = appString(R.string.milk_sales_buyer_type),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MilkSaleBuyerType.entries.forEach { bType ->
                                FilterChip(
                                    selected = formState.buyerType == bType,
                                    onClick = { viewModel.updateSaleBuyerType(bType) },
                                    label = { Text(buyerTypeLabel(bType)) }
                                )
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = formState.buyerName,
                            onValueChange = viewModel::updateSaleBuyerName,
                            label = { Text(appString(R.string.milk_sales_buyer_name)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("milk_sales_buyer_input")
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = formState.buyerMobile,
                            onValueChange = viewModel::updateSaleBuyerMobile,
                            label = { Text(appString(R.string.milk_sales_buyer_mobile_optional)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = formState.litersInput,
                                onValueChange = viewModel::updateSaleLiters,
                                label = { Text(appString(R.string.milk_sales_liters_label)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("milk_sales_liters_input")
                            )
                            OutlinedTextField(
                                value = formState.rateInput,
                                onValueChange = viewModel::updateSaleRate,
                                label = { Text(appString(R.string.milk_sales_rate_label)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("milk_sales_rate_input")
                            )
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
                            text = appString(R.string.milk_sales_payment_status),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = formState.isPaid,
                                onClick = { viewModel.updateSaleIsPaid(true) },
                                label = { Text(appString(R.string.milk_sales_payment_status_paid)) }
                            )
                            FilterChip(
                                selected = !formState.isPaid,
                                onClick = { viewModel.updateSaleIsPaid(false) },
                                label = { Text(appString(R.string.milk_sales_payment_status_credit)) }
                            )
                        }
                    }

                    if (formState.isPaid) {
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
                                        selected = formState.paymentMode == mode,
                                        onClick = { viewModel.updateSalePaymentMode(mode) },
                                        label = { Text(paymentModeLabel(mode)) }
                                    )
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = formState.remarks,
                            onValueChange = viewModel::updateSaleRemarks,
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
                                viewModel.submitMilkSale { showForm = false }
                            },
                            enabled = !formState.isSaving,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("milk_sales_save_button")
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
                        .testTag("milk_sales_list_screen"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LedgerMetricTile(
                                label = appString(R.string.milk_sales_summary_liters),
                                value = appString(R.string.unit_liters_format, totalLiters),
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricTile(
                                label = appString(R.string.milk_sales_summary_total),
                                value = formatRupees(totalRevenue),
                                accentColor = OmkarColors.SuccessGreen,
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricTile(
                                label = appString(R.string.milk_sales_summary_pending),
                                value = formatRupees(pendingCredit),
                                accentColor = OmkarColors.WarningAmber,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    item {
                        Button(
                            onClick = {
                                viewModel.resetMilkSaleForm()
                                showForm = true
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("milk_sales_open_form_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(appString(R.string.milk_sales_add_title))
                        }
                    }

                    item {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = paidFilter == null,
                                onClick = { paidFilter = null },
                                label = { Text(appString(R.string.expenses_cat_all)) }
                            )
                            FilterChip(
                                selected = paidFilter == true,
                                onClick = { paidFilter = true },
                                label = { Text(appString(R.string.milk_sales_payment_status_paid)) }
                            )
                            FilterChip(
                                selected = paidFilter == false,
                                onClick = { paidFilter = false },
                                label = { Text(appString(R.string.milk_sales_payment_status_credit)) }
                            )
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
                                        imageVector = Icons.Rounded.LocalShipping,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Text(
                                        text = appString(R.string.milk_sales_empty),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    } else {
                        items(filteredSales, key = { it.saleId }) { sale ->
                            MilkSaleCard(
                                sale = sale,
                                onMarkPaid = { viewModel.markMilkSalePaid(sale.saleId) },
                                onDelete = { pendingDeleteId = sale.saleId }
                            )
                        }
                    }

                    item { Spacer(modifier = Modifier.height(64.dp)) }
                }
            }
        }
    }

    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = formState.saleDate,
            onDateSelected = viewModel::updateSaleDate,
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
                    viewModel.deleteMilkSale(id)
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
private fun MilkSaleCard(
    sale: MilkSale,
    onMarkPaid: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("milk_sale_card_${sale.saleId}")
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
                        text = sale.buyerName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${DateTimeFormatterUtil.formatIndianDate(sale.saleDate)} • ${buyerTypeLabel(sale.buyerType)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (sale.isPaid) OmkarColors.SuccessBg else OmkarColors.WarningBg
                ) {
                    Text(
                        text = if (sale.isPaid) {
                            appString(R.string.milk_sales_payment_status_paid)
                        } else {
                            appString(R.string.milk_sales_payment_status_credit)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (sale.isPaid) OmkarColors.SuccessGreen else OmkarColors.WarningAmber,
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
                    val mLabel = if (sale.milkType == MilkType.COW) {
                        appString(R.string.milk_type_cow)
                    } else {
                        appString(R.string.milk_type_buffalo)
                    }
                    val sLabel = if (sale.session == CollectionSession.MORNING) {
                        appString(R.string.session_morning)
                    } else {
                        appString(R.string.session_evening)
                    }
                    Text(
                        text = "$mLabel ($sLabel) • ${appString(R.string.unit_liters_format, sale.liters)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${formatRupees(sale.ratePerLiter)} / L${if (sale.isPaid) " • ${paymentModeLabel(sale.paymentMode)}" else ""}",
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!sale.isPaid) {
                    OutlinedButton(
                        onClick = onMarkPaid,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircleOutline,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.milk_sales_mark_paid))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("milk_sale_delete_${sale.saleId}")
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
private fun buyerTypeLabel(type: MilkSaleBuyerType): String = when (type) {
    MilkSaleBuyerType.RETAIL -> appString(R.string.milk_sales_buyer_retail)
    MilkSaleBuyerType.DAIRY_SANGH -> appString(R.string.milk_sales_buyer_sangh)
    MilkSaleBuyerType.HOTEL_SHOP -> appString(R.string.milk_sales_buyer_hotel)
}
