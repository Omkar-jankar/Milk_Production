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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.CustomerStatementData
import com.omkar.dairy.domain.model.LedgerDateFilter
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlyLedgerSummaryScreen(
    viewModel: CustomerLedgerViewModel,
    onBack: () -> Unit,
    onOpenCustomerLedger: (Long) -> Unit
) {
    val monthlyRange by viewModel.monthlyRange.collectAsStateWithLifecycle()
    val summary by viewModel.monthlySummary.collectAsStateWithLifecycle()

    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.ledger_monthly_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("monthly_summary_back_button")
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
        }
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
                        .testTag("monthly_ledger_summary_screen"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                LedgerDateFilter.TODAY,
                                LedgerDateFilter.THIS_WEEK,
                                LedgerDateFilter.THIS_MONTH,
                                LedgerDateFilter.PREVIOUS_MONTH
                            ).forEach { preset ->
                                FilterChip(
                                    selected = false,
                                    onClick = { viewModel.setMonthlyPreset(preset) },
                                    label = { Text(dateFilterLabel(preset)) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DatePickerFieldRow(
                                label = "From",
                                isoDate = monthlyRange.first,
                                onClick = { showStartPicker = true },
                                testTag = "monthly_start_date",
                                modifier = Modifier.weight(1f)
                            )
                            DatePickerFieldRow(
                                label = "To",
                                isoDate = monthlyRange.second,
                                onClick = { showEndPicker = true },
                                testTag = "monthly_end_date",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LedgerMetricTile(
                                    label = appString(R.string.label_total_milk_bill),
                                    value = formatRupees(s.totalMilkBill),
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                LedgerMetricTile(
                                    label = appString(R.string.label_total_payments),
                                    value = formatRupees(s.totalPayments),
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
                                    label = appString(R.string.label_total_advance_given),
                                    value = formatRupees(s.totalAdvanceGiven),
                                    accentColor = OmkarColors.BuffaloAccent,
                                    containerColor = OmkarColors.BuffaloCardBg,
                                    modifier = Modifier.weight(1f)
                                )
                                LedgerMetricTile(
                                    label = appString(R.string.label_outstanding_balance),
                                    value = formatRupees(s.totalOutstandingPayable),
                                    accentColor = OmkarColors.NavyInk,
                                    containerColor = OmkarColors.MintSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    item {
                        Text(
                            text = appString(R.string.section_monthly_customer_breakdown),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    items(s.customerSummaries, key = { it.customer.customerId }) { row ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onOpenCustomerLedger(row.customer.customerId) }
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
                                        text = "${row.customer.customerCode} • ${row.customer.customerName}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${appString(R.string.label_total_milk_bill)}: ${formatRupees(row.totalMilkBill)} | ${
                                            appString(R.string.label_total_payments)
                                        }: ${formatRupees(row.totalPayments)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = formatRupees(row.outstandingBalance),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showStartPicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = monthlyRange.first,
            onDateSelected = { picked -> viewModel.setMonthlyRange(picked, monthlyRange.second) },
            onDismiss = { showStartPicker = false }
        )
    }
    if (showEndPicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = monthlyRange.second,
            onDateSelected = { picked -> viewModel.setMonthlyRange(monthlyRange.first, picked) },
            onDismiss = { showEndPicker = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerStatementScreen(
    viewModel: CustomerLedgerViewModel,
    customerId: Long,
    onBack: () -> Unit,
    onGenerateStatementPdf: (Long, String?, String?) -> Unit = { _, _, _ -> },
    onShareStatementSummary: (Long, String?, String?) -> Unit = { _, _, _ -> }
) {
    var dateFilter by remember { mutableStateOf(LedgerDateFilter.ALL) }
    var statementData by remember { mutableStateOf<CustomerStatementData?>(null) }

    LaunchedEffect(customerId, dateFilter) {
        val (s, e) = LedgerValidationRangeHelper.resolve(dateFilter)
        statementData = viewModel.loadStatementData(customerId, s, e)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.ledger_statement_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("statement_back_button")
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
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            val st = statementData
            if (st == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .testTag("customer_statement_screen"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                LedgerDateFilter.ALL,
                                LedgerDateFilter.THIS_MONTH,
                                LedgerDateFilter.PREVIOUS_MONTH,
                                LedgerDateFilter.THIS_WEEK
                            ).forEach { df ->
                                FilterChip(
                                    selected = dateFilter == df,
                                    onClick = { dateFilter = df },
                                    label = { Text(dateFilterLabel(df)) }
                                )
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                st.dairyProfile?.let { dairy ->
                                    Text(
                                        text = dairy.dairyName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    text = "${st.summary.customer.customerCode} • ${st.summary.customer.customerName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${st.summary.customer.village} • ${st.summary.customer.mobileNumber}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (st.startDate != null && st.endDate != null) {
                                    Text(
                                        text = "${DateTimeFormatterUtil.formatIndianDate(st.startDate)} - ${
                                            DateTimeFormatterUtil.formatIndianDate(st.endDate)
                                        }",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                                StatementLine(appString(R.string.label_opening_balance), formatRupees(st.openingBalanceForPeriod))
                                StatementLine(appString(R.string.label_total_milk_bill), formatRupees(st.periodMilkAmount))
                                StatementLine(appString(R.string.label_total_payments), formatRupees(st.periodPayments))
                                StatementLine(appString(R.string.label_total_advance_adjusted), formatRupees(st.periodAdvanceAdjusted))
                                StatementLine(appString(R.string.label_current_account_balance), formatRupees(st.closingPayableBalance), bold = true)
                                StatementLine(appString(R.string.label_remaining_advance), formatRupees(st.summary.remainingAdvanceBalance))
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = OmkarColors.MintSurface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = appString(R.string.statement_phase6_ready_note),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { onGenerateStatementPdf(customerId, st.startDate, st.endDate) },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("statement_generate_pdf_button")
                                    ) {
                                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text(appString(R.string.action_generate_statement_pdf))
                                    }
                                    OutlinedButton(
                                        onClick = { onShareStatementSummary(customerId, st.startDate, st.endDate) },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("statement_share_summary_button")
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text(appString(R.string.action_share_summary))
                                    }
                                }
                            }
                        }
                    }

                    items(st.transactions, key = { it.transaction.transactionId }) { row ->
                        LedgerTransactionRowCard(row = row)
                    }
                }
            }
        }
    }
}

private object LedgerValidationRangeHelper {
    fun resolve(filter: LedgerDateFilter): Pair<String?, String?> {
        return com.omkar.dairy.domain.usecase.LedgerValidation.resolveDateRange(filter)
    }
}

@Composable
private fun StatementLine(label: String, value: String, bold: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = if (bold) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}
