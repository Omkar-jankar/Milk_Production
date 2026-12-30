package com.omkar.dairy.presentation.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AdvanceAdjustmentKind
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal

@Composable
fun CustomerWiseReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit,
    onOpenCustomerStatementPdf: (customerId: Long, startDate: String, endDate: String) -> Unit
) {
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val customers by viewModel.allCustomers.collectAsStateWithLifecycle()
    val report by viewModel.customerWiseReport.collectAsStateWithLifecycle()
    var showCustomerPicker by remember { mutableStateOf(false) }

    LaunchedEffect(customers, filter.selectedCustomerId) {
        if (filter.selectedCustomerId == null && customers.isNotEmpty()) {
            viewModel.selectCustomer(customers.first().customerId)
        }
    }

    val selectedCustomer = customers.firstOrNull { it.customerId == filter.selectedCustomerId }

    ReportScaffold(
        title = appString(R.string.p7_cat_customer),
        onBack = onBack,
        showPdfExport = selectedCustomer != null,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.CUSTOMER_WISE, onExportPdf) }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("customer_wise_report_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.8f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = appString(R.string.p7_select_customer_prompt),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Box {
                            OutlinedButton(
                                onClick = { showCustomerPicker = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("customer_report_picker_button")
                            ) {
                                Text(
                                    text = selectedCustomer?.let {
                                        "${it.customerCode} • ${it.customerName} (${it.mobileNumber})"
                                    } ?: appString(R.string.p7_select_customer_prompt),
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(
                                expanded = showCustomerPicker,
                                onDismissRequest = { showCustomerPicker = false }
                            ) {
                                customers.forEach { c ->
                                    DropdownMenuItem(
                                        text = { Text("${c.customerCode} - ${c.customerName} (${c.village})") },
                                        onClick = {
                                            viewModel.selectCustomer(c.customerId)
                                            showCustomerPicker = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                ReportDateFilterCard(
                    activePreset = filter.preset,
                    startDate = filter.startDate,
                    endDate = filter.endDate,
                    dateErrorRes = dateErrorRes,
                    onSelectPreset = viewModel::selectRangePreset,
                    onApplyCustomRange = viewModel::applyCustomRange
                )
            }

            if (customers.isEmpty()) {
                item { ReportEmptyCard() }
            } else if (report == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                val data = report!!
                item {
                    ReportSectionCard(
                        title = "${data.customer.customerName} (${data.customer.customerCode})"
                    ) {
                        Text(
                            text = "${data.customer.mobileNumber} • ${data.customer.village}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.card_cow_milk),
                                value = formatLiters(data.cowLiters),
                                accent = OmkarColors.CowAccent,
                                bgColor = OmkarColors.CowCardBg
                            )
                            MetricTile(
                                label = appString(R.string.card_buffalo_milk),
                                value = formatLiters(data.buffaloLiters),
                                accent = OmkarColors.BuffaloAccent,
                                bgColor = OmkarColors.BuffaloCardBg
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.metric_morning),
                                value = formatLiters(data.morningLiters)
                            )
                            MetricTile(
                                label = appString(R.string.metric_evening),
                                value = formatLiters(data.eveningLiters)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_confirmed_amount),
                                value = formatMoney(data.confirmedMilkAmount),
                                accent = OmkarColors.SuccessGreen,
                                bgColor = OmkarColors.SuccessBg
                            )
                            MetricTile(
                                label = appString(R.string.p7_payments_received),
                                value = formatMoney(data.totalPaymentsInRange)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_advance_given),
                                value = formatMoney(data.totalAdvanceReceivedInRange),
                                accent = OmkarColors.WarningAmber,
                                bgColor = OmkarColors.WarningBg
                            )
                            MetricTile(
                                label = appString(R.string.p7_advance_adjusted),
                                value = formatMoney(data.totalAdvanceAdjustedInRange)
                            )
                        }
                        // Separate Payable and Advance Outstanding balances
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_milk_payable_balance),
                                value = formatMoney(data.milkPayableBalance),
                                accent = OmkarColors.TealPrimary,
                                bgColor = OmkarColors.MintSurface
                            )
                            MetricTile(
                                label = appString(R.string.p7_remaining_advance),
                                value = formatMoney(data.advanceOutstandingBalance),
                                accent = OmkarColors.WarningAmber,
                                bgColor = OmkarColors.WarningBg
                            )
                        }
                        Text(
                            text = appString(R.string.p7_separate_balance_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onOpenCustomerStatementPdf(
                                        data.customer.customerId,
                                        data.startDate,
                                        data.endDate
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("customer_statement_pdf_button")
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = appString(R.string.p7_action_customer_statement_pdf),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = { viewModel.exportReportPdf(ReportCategory.CUSTOMER_WISE, onExportPdf) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("customer_report_pdf_button")
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = appString(R.string.p7_action_export_pdf),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (data.pendingRateCount > 0) {
                    item {
                        RatePendingBanner(
                            pendingCount = data.pendingRateCount,
                            pendingLiters = data.pendingRateLiters
                        )
                    }
                }

                if (data.transactions.isEmpty() && data.collections.isEmpty()) {
                    item { ReportEmptyCard() }
                } else {
                    items(data.transactions.take(30), key = { it.transaction.transactionId }) { txRow ->
                        val tx = txRow.transaction
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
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
                                        text = tx.description.ifBlank { tx.transactionType.name },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = OmkarColors.NavyInk
                                    )
                                    Text(
                                        text = DateTimeFormatterUtil.formatIndianDate(tx.transactionDate),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    val displayAmount = if (tx.creditAmount > BigDecimal.ZERO) {
                                        tx.creditAmount
                                    } else {
                                        tx.debitAmount
                                    }
                                    Text(
                                        text = formatMoney(displayAmount),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "${appString(R.string.p7_milk_payable_balance)}: ${formatMoney(txRow.runningPayableBalance)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
fun PaymentReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val report by viewModel.paymentReport.collectAsStateWithLifecycle()

    ReportScaffold(
        title = appString(R.string.p7_cat_payment),
        onBack = onBack,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.PAYMENT, onExportPdf) }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("payment_report_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ReportDateFilterCard(
                    activePreset = filter.preset,
                    startDate = filter.startDate,
                    endDate = filter.endDate,
                    dateErrorRes = dateErrorRes,
                    onSelectPreset = viewModel::selectRangePreset,
                    onApplyCustomRange = viewModel::applyCustomRange
                )
            }

            val data = report
            if (data == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                item {
                    ReportSectionCard(title = appString(R.string.p7_cat_payment)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_payments_received),
                                value = formatMoney(data.totalPaymentAmount),
                                accent = OmkarColors.SuccessGreen,
                                bgColor = OmkarColors.SuccessBg
                            )
                            MetricTile(
                                label = appString(R.string.p7_collection_count),
                                value = data.paymentCount.toString()
                            )
                        }
                    }
                }

                item {
                    PaymentModeDistributionChart(
                        title = appString(R.string.p7_chart_payment_modes),
                        modeTotals = data.modeTotals
                    )
                }

                if (data.dateTotals.isNotEmpty()) {
                    item {
                        ReportSectionCard(title = appString(R.string.p7_section_payment_dates)) {
                            data.dateTotals.forEach { d ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${DateTimeFormatterUtil.formatIndianDate(d.dateIso)} (${d.count})",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = formatMoney(d.totalAmount),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                if (data.rows.isEmpty()) {
                    item { ReportEmptyCard() }
                } else {
                    items(data.rows, key = { it.transactionId }) { row ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${row.customerName} (${row.customerCode})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk
                                    )
                                    Text(
                                        text = formatMoney(row.amount),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = OmkarColors.SuccessGreen
                                    )
                                }
                                Text(
                                    text = "${DateTimeFormatterUtil.formatIndianDate(row.paymentDate)} • ${paymentModeLabel(row.paymentMode)} • ${row.relatedLedgerReference}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val meta = listOfNotNull(
                                    row.referenceNumber?.takeIf { it.isNotBlank() }?.let { "Ref: $it" },
                                    row.notes?.takeIf { it.isNotBlank() }
                                ).joinToString(" | ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
fun AdvanceReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val report by viewModel.advanceReport.collectAsStateWithLifecycle()

    ReportScaffold(
        title = appString(R.string.p7_cat_advance),
        onBack = onBack,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.ADVANCE, onExportPdf) }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("advance_report_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ReportDateFilterCard(
                    activePreset = filter.preset,
                    startDate = filter.startDate,
                    endDate = filter.endDate,
                    dateErrorRes = dateErrorRes,
                    onSelectPreset = viewModel::selectRangePreset,
                    onApplyCustomRange = viewModel::applyCustomRange
                )
            }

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
                            text = appString(R.string.p7_advance_not_income_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = OmkarColors.NavyInk
                        )
                    }
                }
            }

            val data = report
            if (data == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                item {
                    ReportSectionCard(title = appString(R.string.p7_cat_advance)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_advance_given),
                                value = formatMoney(data.totalAdvanceGiven),
                                accent = OmkarColors.WarningAmber,
                                bgColor = OmkarColors.WarningBg
                            )
                            MetricTile(
                                label = appString(R.string.p7_advance_adjusted),
                                value = formatMoney(data.totalAdvanceAdjusted)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_advance_returned),
                                value = formatMoney(data.totalAdvanceReturned)
                            )
                            MetricTile(
                                label = appString(R.string.p7_remaining_advance),
                                value = formatMoney(data.totalRemainingAdvance),
                                accent = OmkarColors.NavyInk,
                                bgColor = OmkarColors.MintSurface
                            )
                        }
                    }
                }

                if (data.rows.isEmpty() && data.adjustmentHistory.isEmpty()) {
                    item { ReportEmptyCard() }
                } else {
                    items(data.rows, key = { it.advance.advanceId }) { row ->
                        val adv = row.advance
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${adv.customerName} (${adv.customerCode})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk
                                    )
                                    Text(
                                        text = formatMoney(adv.originalAmount),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = OmkarColors.WarningAmber
                                    )
                                }
                                Text(
                                    text = "${DateTimeFormatterUtil.formatIndianDate(adv.advanceDate)} • ${paymentModeLabel(adv.paymentMode)} • ${adv.status.name}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${appString(R.string.p7_advance_adjusted)}: ${formatMoney(row.adjustedOrReturnedAmount)} | ${appString(R.string.p7_remaining_advance)}: ${formatMoney(adv.remainingAmount)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OmkarColors.NavyInk
                                )
                            }
                        }
                    }

                    if (data.adjustmentHistory.isNotEmpty()) {
                        item {
                            Text(
                                text = appString(R.string.p7_section_adjustment_history),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        items(data.adjustmentHistory, key = { it.adjustmentId }) { adj ->
                            val kindLabel = when (adj.adjustmentKind) {
                                AdvanceAdjustmentKind.BILL_ADJUSTMENT -> appString(R.string.p7_advance_adjusted)
                                AdvanceAdjustmentKind.CASH_RETURN -> appString(R.string.p7_advance_returned)
                                AdvanceAdjustmentKind.REVERSED -> appString(R.string.label_adjustment_reversed)
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = OmkarColors.MintSoftBackground,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${adj.customerName} ($kindLabel)",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = DateTimeFormatterUtil.formatIndianDate(adj.adjustmentDate),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = formatMoney(adj.adjustmentAmount),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
fun OutstandingReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    val report by viewModel.outstandingReport.collectAsStateWithLifecycle()

    ReportScaffold(
        title = appString(R.string.p7_cat_outstanding),
        onBack = onBack,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.OUTSTANDING, onExportPdf) }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("outstanding_report_screen"),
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
                            text = appString(R.string.p7_separate_balance_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = OmkarColors.NavyInk
                        )
                    }
                }
            }

            val data = report
            if (data == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                item {
                    ReportSectionCard(title = appString(R.string.p7_cat_outstanding)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_milk_payable_balance),
                                value = formatMoney(data.totalRemainingMilkPayable),
                                accent = OmkarColors.TealPrimary,
                                bgColor = OmkarColors.MintSurface
                            )
                            MetricTile(
                                label = appString(R.string.p7_remaining_advance),
                                value = formatMoney(data.totalRemainingAdvanceBalance),
                                accent = OmkarColors.WarningAmber,
                                bgColor = OmkarColors.WarningBg
                            )
                        }
                    }
                }

                // Section A: Milk Payable
                item {
                    Text(
                        text = appString(R.string.p7_section_milk_payable),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (data.milkPayableRows.isEmpty()) {
                    item { ReportEmptyCard() }
                } else {
                    items(data.milkPayableRows, key = { "payable_${it.customer.customerId}" }) { row ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${row.customer.customerName} (${row.customer.customerCode})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk
                                    )
                                    Text(
                                        text = formatMoney(row.remainingMilkPayable),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    text = "${appString(R.string.p7_confirmed_amount)}: ${formatMoney(row.confirmedMilkAmount)} | ${appString(R.string.p7_payments_received)}: ${formatMoney(row.paymentsAndAdjustments)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (row.pendingMilkCount > 0) {
                                    Text(
                                        text = "${appString(R.string.p7_pending_records_count)}: ${row.pendingMilkCount}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OmkarColors.WarningAmber
                                    )
                                }
                            }
                        }
                    }
                }

                // Section B: Advance Outstanding
                item {
                    Text(
                        text = appString(R.string.p7_section_advance_outstanding),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.WarningAmber
                    )
                }

                if (data.advanceOutstandingRows.isEmpty()) {
                    item { ReportEmptyCard() }
                } else {
                    items(data.advanceOutstandingRows, key = { "adv_${it.customer.customerId}" }) { row ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, OmkarColors.WarningAmber.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${row.customer.customerName} (${row.customer.customerCode})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk
                                    )
                                    Text(
                                        text = formatMoney(row.remainingAdvanceBalance),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = OmkarColors.WarningAmber
                                    )
                                }
                                Text(
                                    text = "${appString(R.string.p7_advance_given)}: ${formatMoney(row.advanceReceived)} | ${appString(R.string.p7_advance_adjusted)}: ${formatMoney(row.advanceAdjusted)} | ${appString(R.string.p7_advance_returned)}: ${formatMoney(row.advanceReturned)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
fun FinancialSummaryScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val report by viewModel.financialSummaryReport.collectAsStateWithLifecycle()

    ReportScaffold(
        title = appString(R.string.p7_cat_financial),
        onBack = onBack,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.FINANCIAL_SUMMARY, onExportPdf) }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("financial_summary_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ReportDateFilterCard(
                    activePreset = filter.preset,
                    startDate = filter.startDate,
                    endDate = filter.endDate,
                    dateErrorRes = dateErrorRes,
                    onSelectPreset = viewModel::selectRangePreset,
                    onApplyCustomRange = viewModel::applyCustomRange
                )
            }

            val data = report
            if (data == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                item {
                    ReportSectionCard(title = appString(R.string.p7_cat_financial)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_confirmed_amount),
                                value = formatMoney(data.totalConfirmedMilkAmount),
                                accent = OmkarColors.SuccessGreen,
                                bgColor = OmkarColors.SuccessBg
                            )
                            MetricTile(
                                label = appString(R.string.p7_payments_received),
                                value = formatMoney(data.totalPaymentsReceived)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.card_cow_milk),
                                value = formatMoney(data.cowConfirmedAmount),
                                accent = OmkarColors.CowAccent,
                                bgColor = OmkarColors.CowCardBg
                            )
                            MetricTile(
                                label = appString(R.string.card_buffalo_milk),
                                value = formatMoney(data.buffaloConfirmedAmount),
                                accent = OmkarColors.BuffaloAccent,
                                bgColor = OmkarColors.BuffaloCardBg
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_advance_given),
                                value = formatMoney(data.totalAdvancesReceived),
                                accent = OmkarColors.WarningAmber,
                                bgColor = OmkarColors.WarningBg
                            )
                            MetricTile(
                                label = appString(R.string.p7_advance_adjusted),
                                value = formatMoney(data.totalAdvanceAdjustments)
                            )
                        }
                    }
                }

                if (data.pendingRateCount > 0) {
                    item {
                        RatePendingBanner(
                            pendingCount = data.pendingRateCount,
                            pendingLiters = data.pendingRateLiters
                        )
                    }
                }

                // Explicit Unavailable notice for Expenses & Net Profit
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = OmkarColors.WarningBg,
                        border = BorderStroke(1.dp, OmkarColors.WarningAmber.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("financial_unavailable_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = appString(R.string.p7_financial_disclaimer_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MetricTile(
                                    label = appString(R.string.p7_total_expenses),
                                    value = data.totalExpenses?.let { formatMoney(it) } ?: appString(R.string.p7_unavailable),
                                    accent = OmkarColors.WarningAmber,
                                    bgColor = MaterialTheme.colorScheme.surface
                                )
                                MetricTile(
                                    label = appString(R.string.p7_net_profit),
                                    value = data.netProfit?.let { formatMoney(it) } ?: appString(R.string.p7_unavailable),
                                    accent = OmkarColors.WarningAmber,
                                    bgColor = MaterialTheme.colorScheme.surface
                                )
                            }
                            Text(
                                text = appString(R.string.p7_financial_disclaimer_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyInk
                            )
                        }
                    }
                }

                item {
                    PaymentModeDistributionChart(
                        title = appString(R.string.p7_chart_payment_modes),
                        modeTotals = data.paymentModeTotals
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}
