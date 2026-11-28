package com.omkar.dairy.presentation.ledger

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.CustomerLedgerSummaryRow
import com.omkar.dairy.domain.model.LedgerBalanceFilter
import com.omkar.dairy.domain.model.LedgerCustomerStatusFilter
import com.omkar.dairy.domain.model.LedgerDateFilter
import com.omkar.dairy.presentation.collection.OfflineReadyChip
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.customers.CustomerStatusBadge
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerLedgerListScreen(
    viewModel: CustomerLedgerViewModel,
    onBack: () -> Unit,
    onOpenCustomerLedger: (Long) -> Unit,
    onOpenMonthlySummary: () -> Unit,
    onOpenPaymentEntry: () -> Unit,
    onOpenPaymentHistory: () -> Unit,
    onOpenAdvances: () -> Unit,
    onOpenReceiptHistory: () -> Unit = {},
    onOpenMonthlyStatementPdf: () -> Unit = {}
) {
    val rows by viewModel.filteredLedgerRows.collectAsStateWithLifecycle()
    val filter by viewModel.listFilter.collectAsStateWithLifecycle()
    val villages by viewModel.availableVillages.collectAsStateWithLifecycle()

    var showVillageMenu by remember { mutableStateOf(false) }
    var showCustomStartPicker by remember { mutableStateOf(false) }
    var showCustomEndPicker by remember { mutableStateOf(false) }

    val aggregate = remember(rows) {
        var milk = BigDecimal.ZERO
        var paid = BigDecimal.ZERO
        var outstanding = BigDecimal.ZERO
        var advance = BigDecimal.ZERO
        rows.forEach { r ->
            milk = milk.add(r.totalMilkBill)
            paid = paid.add(r.totalPayments)
            outstanding = outstanding.add(r.outstandingBalance)
            advance = advance.add(r.advanceBalance)
        }
        listOf(
            milk.setScale(2, RoundingMode.HALF_UP),
            paid.setScale(2, RoundingMode.HALF_UP),
            outstanding.setScale(2, RoundingMode.HALF_UP),
            advance.setScale(2, RoundingMode.HALF_UP)
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.ledger_list_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("ledger_list_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenMonthlySummary,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("ledger_monthly_summary_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Assessment,
                            contentDescription = appString(R.string.action_monthly_summary)
                        )
                    }
                    IconButton(
                        onClick = onOpenPaymentHistory,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("ledger_payment_history_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ReceiptLong,
                            contentDescription = appString(R.string.action_payment_history)
                        )
                    }
                    IconButton(
                        onClick = onOpenAdvances,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("ledger_advances_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountBalanceWallet,
                            contentDescription = appString(R.string.action_manage_advance)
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
        floatingActionButton = {
            FloatingActionButton(
                onClick = onOpenPaymentEntry,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                modifier = Modifier.testTag("ledger_record_payment_fab")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Payments,
                    contentDescription = appString(R.string.action_record_payment)
                )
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
                    .testTag("customer_ledger_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OfflineReadyChip()
                        Text(
                            text = "${rows.size} ${appString(R.string.metric_producers)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Dairy Financial Totals Strip
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LedgerMetricTile(
                                label = appString(R.string.label_total_milk_bill),
                                value = formatRupees(aggregate[0]),
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricTile(
                                label = appString(R.string.label_total_payments),
                                value = formatRupees(aggregate[1]),
                                accentColor = OmkarColors.SuccessGreen,
                                containerColor = OmkarColors.SuccessBg,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LedgerMetricTile(
                                label = appString(R.string.label_outstanding_balance),
                                value = formatRupees(aggregate[2]),
                                accentColor = OmkarColors.NavyInk,
                                containerColor = OmkarColors.MintSurface,
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricTile(
                                label = appString(R.string.label_remaining_advance),
                                value = formatRupees(aggregate[3]),
                                accentColor = OmkarColors.BuffaloAccent,
                                containerColor = OmkarColors.BuffaloCardBg,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onOpenReceiptHistory,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("ledger_list_receipt_history_button")
                            ) {
                                Icon(Icons.Rounded.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(
                                    text = appString(R.string.action_receipt_history),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = onOpenMonthlyStatementPdf,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("ledger_list_monthly_pdf_button")
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(
                                    text = appString(R.string.action_monthly_statement_pdf),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Search Bar
                item {
                    OutlinedTextField(
                        value = filter.searchQuery,
                        onValueChange = viewModel::updateSearchQuery,
                        placeholder = { Text(appString(R.string.ledger_search_hint)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (filter.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = appString(R.string.cd_clear_search))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ledger_search_input")
                    )
                }

                // Filters Row: Balance + Status + Village
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = filter.balanceFilter == LedgerBalanceFilter.ALL,
                                onClick = { viewModel.updateBalanceFilter(LedgerBalanceFilter.ALL) },
                                label = { Text(appString(R.string.filter_balance_all)) }
                            )
                            FilterChip(
                                selected = filter.balanceFilter == LedgerBalanceFilter.OUTSTANDING_ONLY,
                                onClick = { viewModel.updateBalanceFilter(LedgerBalanceFilter.OUTSTANDING_ONLY) },
                                label = { Text(appString(R.string.filter_balance_outstanding)) }
                            )
                            FilterChip(
                                selected = filter.balanceFilter == LedgerBalanceFilter.ADVANCE_ONLY,
                                onClick = { viewModel.updateBalanceFilter(LedgerBalanceFilter.ADVANCE_ONLY) },
                                label = { Text(appString(R.string.filter_balance_advance)) }
                            )

                            Box {
                                OutlinedButton(
                                    onClick = { showVillageMenu = true },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("ledger_village_filter_button")
                                ) {
                                    Text(
                                        if (filter.villageFilter == "ALL") appString(R.string.filter_village_all)
                                        else filter.villageFilter
                                    )
                                }
                                DropdownMenu(
                                    expanded = showVillageMenu,
                                    onDismissRequest = { showVillageMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(appString(R.string.filter_village_all)) },
                                        onClick = {
                                            viewModel.updateVillageFilter("ALL")
                                            showVillageMenu = false
                                        }
                                    )
                                    villages.forEach { village ->
                                        DropdownMenuItem(
                                            text = { Text(village) },
                                            onClick = {
                                                viewModel.updateVillageFilter(village)
                                                showVillageMenu = false
                                            }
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
                            FilterChip(
                                selected = filter.statusFilter == LedgerCustomerStatusFilter.ALL,
                                onClick = { viewModel.updateStatusFilter(LedgerCustomerStatusFilter.ALL) },
                                label = { Text(appString(R.string.filter_all)) }
                            )
                            FilterChip(
                                selected = filter.statusFilter == LedgerCustomerStatusFilter.ACTIVE,
                                onClick = { viewModel.updateStatusFilter(LedgerCustomerStatusFilter.ACTIVE) },
                                label = { Text(appString(R.string.status_active)) }
                            )
                            FilterChip(
                                selected = filter.statusFilter == LedgerCustomerStatusFilter.INACTIVE,
                                onClick = { viewModel.updateStatusFilter(LedgerCustomerStatusFilter.INACTIVE) },
                                label = { Text(appString(R.string.status_inactive)) }
                            )
                            LedgerDateFilter.entries.forEach { df ->
                                FilterChip(
                                    selected = filter.dateFilter == df,
                                    onClick = { viewModel.updateListDateFilter(df) },
                                    label = { Text(dateFilterLabel(df)) }
                                )
                            }
                        }

                        if (filter.dateFilter == LedgerDateFilter.CUSTOM) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DatePickerFieldRow(
                                    label = "From",
                                    isoDate = filter.customStartDate.ifEmpty { DateTimeFormatterUtil.todayIsoDate() },
                                    onClick = { showCustomStartPicker = true },
                                    testTag = "ledger_list_custom_start",
                                    modifier = Modifier.weight(1f)
                                )
                                DatePickerFieldRow(
                                    label = "To",
                                    isoDate = filter.customEndDate.ifEmpty { DateTimeFormatterUtil.todayIsoDate() },
                                    onClick = { showCustomEndPicker = true },
                                    testTag = "ledger_list_custom_end",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                if (rows.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = appString(R.string.ledger_empty_customers),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                } else {
                    items(rows, key = { it.customer.customerId }) { row ->
                        CustomerLedgerSummaryCard(
                            row = row,
                            onClick = { onOpenCustomerLedger(row.customer.customerId) }
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(72.dp)) }
            }
        }
    }

    if (showCustomStartPicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.customStartDate.ifEmpty { DateTimeFormatterUtil.todayIsoDate() },
            onDateSelected = { picked ->
                viewModel.updateListDateFilter(
                    LedgerDateFilter.CUSTOM,
                    customStart = picked,
                    customEnd = filter.customEndDate.ifEmpty { picked }
                )
            },
            onDismiss = { showCustomStartPicker = false }
        )
    }
    if (showCustomEndPicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.customEndDate.ifEmpty { DateTimeFormatterUtil.todayIsoDate() },
            onDateSelected = { picked ->
                viewModel.updateListDateFilter(
                    LedgerDateFilter.CUSTOM,
                    customStart = filter.customStartDate.ifEmpty { picked },
                    customEnd = picked
                )
            },
            onDismiss = { showCustomEndPicker = false }
        )
    }
}

@Composable
private fun CustomerLedgerSummaryCard(
    row: CustomerLedgerSummaryRow,
    onClick: () -> Unit
) {
    val customer = row.customer
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("ledger_customer_card_${customer.customerId}")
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = customer.customerCode,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = customer.customerName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${customer.village} • ${customer.mobileNumber}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CustomerStatusBadge(customer.status)
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = appString(R.string.label_total_milk_bill),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatRupees(row.totalMilkBill),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = appString(R.string.label_total_payments),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatRupees(row.totalPayments),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.SuccessGreen
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = appString(R.string.label_outstanding_balance),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatRupees(row.outstandingBalance),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (row.outstandingBalance.compareTo(BigDecimal.ZERO) > 0) {
                            MaterialTheme.colorScheme.primary
                        } else if (row.outstandingBalance.compareTo(BigDecimal.ZERO) < 0) {
                            OmkarColors.ErrorRed
                        } else {
                            OmkarColors.SuccessGreen
                        }
                    )
                }
            }

            if (row.advanceBalance.compareTo(BigDecimal.ZERO) > 0 || row.pendingCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (row.advanceBalance.compareTo(BigDecimal.ZERO) > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = OmkarColors.BuffaloCardBg
                        ) {
                            Text(
                                text = "${appString(R.string.label_remaining_advance)}: ${formatRupees(row.advanceBalance)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = OmkarColors.BuffaloAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (row.pendingCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = OmkarColors.WarningBg
                        ) {
                            Text(
                                text = appString(R.string.label_pending_entries_note, row.pendingCount, row.pendingLiters),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = OmkarColors.WarningAmber,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
