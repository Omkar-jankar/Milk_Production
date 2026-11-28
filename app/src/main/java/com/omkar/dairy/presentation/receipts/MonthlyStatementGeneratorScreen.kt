package com.omkar.dairy.presentation.receipts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.CustomerSelectorDialog
import com.omkar.dairy.presentation.ledger.formatRupees
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlyStatementGeneratorScreen(
    viewModel: ReceiptViewModel,
    initialCustomerId: Long?,
    onBack: () -> Unit,
    onPdfReady: (Long) -> Unit,
    onOpenSharePreview: () -> Unit
) {
    val state by viewModel.monthlyState.collectAsStateWithLifecycle()
    val customers by viewModel.allCustomers.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val errorRes by viewModel.errorRes.collectAsStateWithLifecycle()
    val lang by viewModel.activeLanguage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showCustomerPicker by remember { mutableStateOf(false) }
    var showMonthMenu by remember { mutableStateOf(false) }
    var showYearMenu by remember { mutableStateOf(false) }

    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val yearsList = remember(currentYear) { ((currentYear - 2)..(currentYear + 1)).toList() }

    LaunchedEffect(initialCustomerId, customers.size) {
        val targetId = initialCustomerId ?: state.selectedCustomerId ?: customers.firstOrNull()?.customerId
        if (targetId != null && state.selectedCustomerId != targetId) {
            viewModel.loadMonthlyPreview(targetId, state.month, state.year)
        } else if (targetId != null && state.data == null) {
            viewModel.loadMonthlyPreview(targetId, state.month, state.year)
        }
    }

    val errText = errorRes?.let { appString(it) }
    LaunchedEffect(errText) {
        if (errText != null) {
            snackbarHostState.showSnackbar(errText)
            viewModel.consumeError()
        }
    }

    val selectedCustomer = remember(customers, state.selectedCustomerId) {
        customers.firstOrNull { it.customerId == state.selectedCustomerId }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.title_monthly_statement_generator)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("monthly_pdf_back_button")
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
                    .widthIn(max = 680.dp)
                    .testTag("monthly_statement_generator_screen"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Selection Card: Customer + Month + Year
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showCustomerPicker = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("monthly_select_customer_button")
                            ) {
                                Icon(Icons.Rounded.PersonSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    selectedCustomer?.let { "${it.customerCode} • ${it.customerName}" }
                                        ?: appString(R.string.select_customer_label)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    OutlinedButton(
                                        onClick = { showMonthMenu = true },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("monthly_select_month_button")
                                    ) {
                                        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(monthDisplayName(state.month, lang.code))
                                    }
                                    DropdownMenu(
                                        expanded = showMonthMenu,
                                        onDismissRequest = { showMonthMenu = false }
                                    ) {
                                        (1..12).forEach { m ->
                                            DropdownMenuItem(
                                                text = { Text(monthDisplayName(m, lang.code)) },
                                                onClick = {
                                                    showMonthMenu = false
                                                    viewModel.updateMonthlySelection(state.selectedCustomerId, m, state.year)
                                                }
                                            )
                                        }
                                    }
                                }

                                Box(modifier = Modifier.weight(0.65f)) {
                                    OutlinedButton(
                                        onClick = { showYearMenu = true },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("monthly_select_year_button")
                                    ) {
                                        Text(state.year.toString())
                                    }
                                    DropdownMenu(
                                        expanded = showYearMenu,
                                        onDismissRequest = { showYearMenu = false }
                                    ) {
                                        yearsList.forEach { yr ->
                                            DropdownMenuItem(
                                                text = { Text(yr.toString()) },
                                                onClick = {
                                                    showYearMenu = false
                                                    viewModel.updateMonthlySelection(state.selectedCustomerId, state.month, yr)
                                                }
                                            )
                                        }
                                    }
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
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }

                    state.selectedCustomerId == null -> {
                        item {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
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

                    state.data != null -> {
                        val m = state.data!!

                        // Breakdown Card
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "${m.customer.customerCode} • ${m.customer.customerName}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "${DateTimeFormatterUtil.formatIndianDate(m.startDate)} - ${
                                            DateTimeFormatterUtil.formatIndianDate(m.endDate)
                                        }",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

                                    MonthlyMetricRow(
                                        appString(R.string.label_morning_cow),
                                        "${m.morningCowCount} • ${String.format(Locale.US, "%.2f L", m.morningCowLiters)} (${formatRupees(m.morningCowConfirmedAmount)})"
                                    )
                                    MonthlyMetricRow(
                                        appString(R.string.label_evening_cow),
                                        "${m.eveningCowCount} • ${String.format(Locale.US, "%.2f L", m.eveningCowLiters)} (${formatRupees(m.eveningCowConfirmedAmount)})"
                                    )
                                    MonthlyMetricRow(
                                        appString(R.string.label_morning_buffalo),
                                        "${m.morningBuffaloCount} • ${String.format(Locale.US, "%.2f L", m.morningBuffaloLiters)} (${formatRupees(m.morningBuffaloConfirmedAmount)})"
                                    )
                                    MonthlyMetricRow(
                                        appString(R.string.label_evening_buffalo),
                                        "${m.eveningBuffaloCount} • ${String.format(Locale.US, "%.2f L", m.eveningBuffaloLiters)} (${formatRupees(m.eveningBuffaloConfirmedAmount)})"
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                                    MonthlyMetricRow(
                                        appString(R.string.label_total_cow_liters),
                                        String.format(Locale.US, "%.2f L", m.totalCowLiters)
                                    )
                                    MonthlyMetricRow(
                                        appString(R.string.label_total_buffalo_liters),
                                        String.format(Locale.US, "%.2f L", m.totalBuffaloLiters)
                                    )
                                    MonthlyMetricRow(
                                        appString(R.string.label_total_milk_liters),
                                        String.format(Locale.US, "%.2f L", m.totalMilkLiters),
                                        bold = true
                                    )
                                }
                            }
                        }

                        // Pending Rate Warning if applicable
                        if (m.pendingRateCount > 0) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = OmkarColors.WarningBg,
                                    border = BorderStroke(1.dp, OmkarColors.WarningAmber.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = OmkarColors.WarningAmber)
                                        Text(
                                            text = "${appString(R.string.label_pending_rate_entries)}: ${
                                                appString(R.string.label_pending_entries_note, m.pendingRateCount, m.pendingRateLiters)
                                            }",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = OmkarColors.NavyInk
                                        )
                                    }
                                }
                            }
                        }

                        // Financial Totals Card
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = OmkarColors.MintSurface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    MonthlyMetricRow(
                                        appString(R.string.label_confirmed_milk_bill),
                                        CollectionMoneyCalculator.formatCurrency(m.totalConfirmedMilkAmount),
                                        bold = true
                                    )
                                    MonthlyMetricRow(
                                        appString(R.string.label_total_payments),
                                        CollectionMoneyCalculator.formatCurrency(m.totalPaymentsInMonth)
                                    )
                                    MonthlyMetricRow(
                                        appString(R.string.label_total_advance_given),
                                        CollectionMoneyCalculator.formatCurrency(m.totalAdvanceGivenInMonth)
                                    )
                                    MonthlyMetricRow(
                                        appString(R.string.label_total_advance_adjusted),
                                        CollectionMoneyCalculator.formatCurrency(m.totalAdvanceAdjustedInMonth)
                                    )
                                    HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                                    MonthlyMetricRow(
                                        appString(R.string.label_outstanding_balance),
                                        CollectionMoneyCalculator.formatCurrency(m.closingOutstandingPayable),
                                        bold = true
                                    )
                                    MonthlyMetricRow(
                                        appString(R.string.label_remaining_advance),
                                        CollectionMoneyCalculator.formatCurrency(m.remainingAdvanceBalance)
                                    )
                                }
                            }
                        }

                        // Action Buttons: Generate Monthly Statement PDF & Share Summary
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        viewModel.openMonthlyStatementPdf(
                                            customerId = m.customer.customerId,
                                            month = m.month,
                                            year = m.year,
                                            onReady = onPdfReady
                                        )
                                    },
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .testTag("generate_monthly_pdf_button")
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(appString(R.string.action_generate_monthly_pdf), fontWeight = FontWeight.Bold)
                                }

                                OutlinedButton(
                                    onClick = {
                                        viewModel.prepareMonthlySummaryShareDraft(
                                            customerId = m.customer.customerId,
                                            month = m.month,
                                            year = m.year,
                                            channel = ShareChannel.WHATSAPP,
                                            onReady = onOpenSharePreview
                                        )
                                    },
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("share_monthly_summary_button")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(appString(R.string.action_share_summary))
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }

    if (showCustomerPicker) {
        CustomerSelectorDialog(
            customers = customers,
            onSelect = {
                viewModel.updateMonthlySelection(it.customerId, state.month, state.year)
                showCustomerPicker = false
            },
            onDismiss = { showCustomerPicker = false }
        )
    }
}

@Composable
private fun MonthlyMetricRow(
    label: String,
    value: String,
    bold: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.48f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = if (bold) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.52f)
        )
    }
}
