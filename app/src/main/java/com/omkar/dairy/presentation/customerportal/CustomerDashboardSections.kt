package com.omkar.dairy.presentation.customerportal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.AdvanceAdjustment
import com.omkar.dairy.domain.model.CloudSlipSyncStatus
import com.omkar.dairy.domain.model.CloudSlipType
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerCloudSlipMetadata
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerPortalProfile
import com.omkar.dairy.domain.model.CustomerSalarySlip
import com.omkar.dairy.domain.model.FeedCustomerLedgerDetail
import com.omkar.dairy.domain.model.FeedOrderStatus
import com.omkar.dairy.domain.model.FeedPaymentStatus
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionWithBalance
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.TenDayCycle
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.customers.CustomerStatusBadge
import com.omkar.dairy.presentation.customers.MilkTypeBadge
import com.omkar.dairy.presentation.customers.milkTypeLabel
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.util.Locale

@Composable
fun CustomerOverviewSection(summary: CustomerFinancialSummary?) {
    if (summary == null) {
        PortalEmptyCard(appString(R.string.p12_cust_empty_ledger))
        return
    }
    Column(
        modifier = Modifier.testTag("customer_portal_overview_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = appString(R.string.p12_cust_bal_payable),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = formatInr(summary.outstandingPayableBalance),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "${appString(R.string.p12_cust_bal_net_payable)}: ${formatInr(summary.netPayableAfterAdvance)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricRow(appString(R.string.p12_cust_bal_milk_bill), formatInr(summary.totalMilkAmount))
                MetricRow(appString(R.string.p12_cust_bal_payments), formatInr(summary.totalPayments))
                MetricRow(
                    appString(R.string.p12_cust_bal_pending_rate, summary.pendingMilkCount),
                    formatInr(summary.pendingMilkAmount)
                )
                MetricRow(appString(R.string.p12_cust_bal_advance), formatInr(summary.remainingAdvanceBalance))
                MetricRow(appString(R.string.p12_cust_bal_feed_dues), formatInr(summary.totalAnimalFeedDues))
            }
        }
    }
}

@Composable
fun CustomerMilkCollectionSection(
    profile: CustomerPortalProfile?,
    collections: List<MilkCollection>
) {
    Column(
        modifier = Modifier.testTag("customer_portal_milk_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        profile?.customer?.let { c ->
            InfoBannerCard(
                text = appString(R.string.p12_cust_milk_filter_banner, milkTypeLabel(c.milkType)),
                icon = Icons.Rounded.WaterDrop
            )
        }
        if (collections.isEmpty()) {
            PortalEmptyCard(appString(R.string.p12_cust_empty_milk))
        } else {
            collections.forEach { item ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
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
                            Text(
                                text = "${DateTimeFormatterUtil.formatIndianDate(item.collectionDate)} • ${
                                    if (item.session == CollectionSession.MORNING) {
                                        appString(R.string.session_morning)
                                    } else {
                                        appString(R.string.session_evening)
                                    }
                                }",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            MilkTypeBadge(milkType = item.milkType)
                        }
                        Text(
                            text = "${formatDecimal(item.liters)} L  •  Fat ${formatDecimal(item.fat)}  •  SNF ${formatDecimal(item.snf)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val rateLabel = item.ratePerLiter?.let { "${formatInr(it)}/L" }
                                ?: appString(R.string.rate_status_pending)
                            Text(
                                text = rateLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (item.rateStatus == RateStatus.CALCULATED) {
                                    OmkarColors.SuccessGreen
                                } else {
                                    OmkarColors.WarningAmber
                                }
                            )
                            Text(
                                text = item.totalAmount?.let { formatInr(it) } ?: "-",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CustomerPaymentsSection(payments: List<LedgerTransaction>) {
    Column(
        modifier = Modifier.testTag("customer_portal_payments_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (payments.isEmpty()) {
            PortalEmptyCard(appString(R.string.p12_cust_empty_payments))
        } else {
            payments.forEach { tx ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = DateTimeFormatterUtil.formatIndianDate(tx.transactionDate),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = formatInr(tx.debitAmount),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.SuccessGreen
                            )
                        }
                        Text(
                            text = "${tx.paymentMode?.name ?: "CASH"} • ${tx.description}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        tx.referenceNumber?.takeIf { it.isNotBlank() }?.let { ref ->
                            Text(
                                text = "Ref: $ref",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CustomerLedgerSection(transactions: List<LedgerTransactionWithBalance>) {
    Column(
        modifier = Modifier.testTag("customer_portal_ledger_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (transactions.isEmpty()) {
            PortalEmptyCard(appString(R.string.p12_cust_empty_ledger))
        } else {
            transactions.reversed().forEach { item ->
                val tx = item.transaction
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${DateTimeFormatterUtil.formatIndianDate(tx.transactionDate)} • ${tx.transactionType.name}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            val isCredit = tx.creditAmount > BigDecimal.ZERO
                            Text(
                                text = if (isCredit) "+${formatInr(tx.creditAmount)}" else "-${formatInr(tx.debitAmount)}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isCredit) MaterialTheme.colorScheme.primary else OmkarColors.SuccessGreen
                            )
                        }
                        Text(
                            text = tx.description,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "${appString(R.string.p12_cust_bal_payable)}: ${formatInr(item.runningPayableBalance)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CustomerAdvanceSection(
    advances: List<CustomerAdvance>,
    adjustments: List<AdvanceAdjustment>
) {
    Column(
        modifier = Modifier.testTag("customer_portal_advance_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (advances.isEmpty()) {
            PortalEmptyCard(appString(R.string.p12_cust_empty_advances))
        } else {
            advances.forEach { adv ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = DateTimeFormatterUtil.formatIndianDate(adv.advanceDate),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = adv.status.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        MetricRow(appString(R.string.advance_original_label), formatInr(adv.originalAmount))
                        MetricRow(appString(R.string.p12_cust_bal_advance), formatInr(adv.remainingAmount))
                        adv.purpose?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (adjustments.isNotEmpty()) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    adjustments.forEach { adj ->
                        val suffix = if (adj.isReversed) " • ${appString(R.string.label_adjustment_reversed)}" else ""
                        MetricRow(
                            "${DateTimeFormatterUtil.formatIndianDate(adj.adjustmentDate)} (${adj.adjustmentKind.name})$suffix",
                            formatInr(adj.adjustmentAmount)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CustomerStatementsSection(
    state: CustomerPortalUiState,
    langCode: String,
    onShiftMonth: (Int) -> Unit,
    onSelectCycle: (TenDayCycle) -> Unit,
    onReload: () -> Unit,
    onViewCloudSlipPdf: (CustomerCloudSlipMetadata) -> Unit = {},
    onSaveCloudSlipCopy: (CustomerCloudSlipMetadata) -> Unit = {}
) {
    Column(
        modifier = Modifier.testTag("customer_portal_statements_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Month & Cycle selector
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { onShiftMonth(-1) },
                        modifier = Modifier.testTag("customer_stmt_prev_month_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronLeft,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "%02d / %04d", state.selectedMonth, state.selectedYear),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = { onShiftMonth(1) },
                        modifier = Modifier.testTag("customer_stmt_next_month_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = appString(R.string.action_continue)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        TenDayCycle.CYCLE_1_TO_10 to R.string.p12_cust_stmt_cycle_1,
                        TenDayCycle.CYCLE_11_TO_20 to R.string.p12_cust_stmt_cycle_2,
                        TenDayCycle.CYCLE_21_TO_END to R.string.p12_cust_stmt_cycle_3
                    ).forEach { (cycle, labelRes) ->
                        FilterChip(
                            selected = state.selectedCycle == cycle,
                            onClick = { onSelectCycle(cycle) },
                            label = { Text(appString(labelRes)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                OutlinedButton(
                    onClick = onReload,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("customer_stmt_reload_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(appString(R.string.p12_cust_stmt_load_btn))
                }
            }
        }

        if (state.isStatementLoading) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
            }
        }

        state.monthlyStatement?.let { monthly ->
            MonthlySummaryCard(monthly)
        }

        state.tenDaySlip?.let { slip ->
            TenDaySlipSummaryCard(slip)
        }

        // Read-only separated Cow / Buffalo Salary Slips synced from Owner edits
        Column(
            modifier = Modifier.testTag("customer_salary_slips_section"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = appString(R.string.salary_slips_section_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            InfoBannerCard(
                text = appString(R.string.customer_salary_slips_readonly_note),
                icon = Icons.Rounded.Lock
            )
            if (state.salarySlips.isEmpty()) {
                PortalEmptyCard(appString(R.string.customer_salary_slips_empty))
            } else {
                state.salarySlips.forEach { salarySlip ->
                    CustomerSalarySlipReadOnlyCard(
                        salarySlip = salarySlip,
                        langCode = langCode
                    )
                }
            }
        }

        // Read-only Account Cloud PDF Slips (strictly scoped to logged-in customer; no edit/delete)
        Column(
            modifier = Modifier.testTag("customer_cloud_slips_section"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = appString(R.string.cloud_slip_section_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            if (state.cloudSlips.isEmpty()) {
                PortalEmptyCard(appString(R.string.cloud_slip_empty))
            } else {
                state.cloudSlips.forEach { slip ->
                    CustomerCloudSlipReadOnlyCard(
                        slip = slip,
                        langCode = langCode,
                        onViewPdf = { onViewCloudSlipPdf(slip) },
                        onSaveCopy = { onSaveCloudSlipCopy(slip) }
                    )
                }
            }
        }

        // Read-only receipt history list
        Text(
            text = appString(R.string.p12_cust_stmt_receipts_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        if (state.receipts.isEmpty()) {
            PortalEmptyCard(appString(R.string.p12_cust_empty_receipts))
        } else {
            state.receipts.forEach { r ->
                ReceiptSummaryRowCard(r, langCode)
            }
        }
    }
}

@Composable
private fun CustomerCloudSlipReadOnlyCard(
    slip: CustomerCloudSlipMetadata,
    langCode: String,
    onViewPdf: () -> Unit,
    onSaveCopy: () -> Unit
) {
    val typeLabelRes = when (slip.slipType) {
        CloudSlipType.TEN_DAY_SLIP -> R.string.title_ten_day_salary_slip
        CloudSlipType.COW_SALARY_SLIP -> R.string.salary_slip_cow_title
        CloudSlipType.BUFFALO_SALARY_SLIP -> R.string.salary_slip_buffalo_title
        CloudSlipType.MILK_COLLECTION -> R.string.receipt_type_milk
        CloudSlipType.MONTHLY_STATEMENT -> R.string.receipt_type_monthly_statement
        CloudSlipType.CUSTOMER_LEDGER_STATEMENT -> R.string.receipt_type_ledger_statement
        CloudSlipType.PAYMENT -> R.string.receipt_type_payment
        CloudSlipType.ADVANCE -> R.string.receipt_type_advance
        CloudSlipType.ANIMAL_FEED_SALE -> R.string.p13_receipt_type_feed_sale
        CloudSlipType.ANIMAL_FEED_PAYMENT -> R.string.p13_receipt_type_feed_payment
    }
    val (statusRes, statusBg, statusFg) = when (slip.syncStatus) {
        CloudSlipSyncStatus.SYNCED -> Triple(
            R.string.cloud_slip_status_synced,
            OmkarColors.SuccessBg,
            OmkarColors.SuccessGreen
        )
        CloudSlipSyncStatus.PENDING_UPLOAD -> Triple(
            R.string.cloud_slip_status_pending,
            OmkarColors.WarningBg,
            OmkarColors.WarningAmber
        )
        CloudSlipSyncStatus.AUTH_REQUIRED -> Triple(
            R.string.cloud_slip_status_auth_needed,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        CloudSlipSyncStatus.FAILED -> Triple(
            R.string.cloud_slip_status_failed,
            OmkarColors.ErrorBg,
            OmkarColors.ErrorRed
        )
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_cloud_slip_card_${slip.slipId}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = appString(typeLabelRes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = listOfNotNull(
                            slip.receiptNumber.takeIf { it.isNotBlank() },
                            slip.milkTypeCode,
                            slip.sessionCode.takeIf { it != "ALL" },
                            slip.collectionDate ?: slip.periodStartDate?.let { start ->
                                val end = slip.periodEndDate
                                if (end != null && end != start) "$start → $end" else start
                            }
                        ).joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(shape = RoundedCornerShape(16.dp), color = statusBg) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDone,
                            contentDescription = null,
                            tint = statusFg,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = appString(statusRes),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = statusFg
                        )
                    }
                }
            }

            Text(
                text = DateTimeFormatterUtil.formatTimestamp(slip.updatedAtMillis, langCode),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onViewPdf,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("customer_cloud_slip_view_${slip.slipId}")
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(appString(R.string.action_view_pdf))
                }
                OutlinedButton(
                    onClick = onSaveCopy,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("customer_cloud_slip_download_${slip.slipId}")
                ) {
                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(appString(R.string.action_save_pdf_copy))
                }
            }
        }
    }
}

@Composable
private fun MonthlySummaryCard(monthly: MonthlyCustomerStatementData) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_monthly_statement_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "${appString(R.string.p12_cust_stmt_monthly_title)} (${monthly.startDate} → ${monthly.endDate})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            MetricRow(appString(R.string.p12_cust_stmt_total_liters), "${formatDecimal(monthly.totalMilkLiters)} L")
            MetricRow(appString(R.string.p12_cust_stmt_total_bill), formatInr(monthly.totalConfirmedMilkAmount))
            MetricRow(appString(R.string.p12_cust_stmt_total_paid), formatInr(monthly.totalPaymentsInMonth))
            MetricRow(appString(R.string.p12_cust_stmt_closing_bal), formatInr(monthly.closingOutstandingPayable))
        }
    }
}

@Composable
private fun TenDaySlipSummaryCard(slip: TenDayMilkSlipData) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_ten_day_slip_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "${appString(R.string.p12_cust_stmt_ten_day_title)} (${slip.startDate} → ${slip.endDate})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            slip.cowTotals?.let { cow ->
                MetricRow(
                    appString(R.string.slip_cow_total),
                    "${formatDecimal(cow.combinedLiters)} L • ${formatInr(cow.combinedAmount)}"
                )
            }
            slip.buffaloTotals?.let { buf ->
                MetricRow(
                    appString(R.string.slip_buffalo_total),
                    "${formatDecimal(buf.combinedLiters)} L • ${formatInr(buf.combinedAmount)}"
                )
            }
            MetricRow(appString(R.string.p12_cust_stmt_total_liters), "${formatDecimal(slip.totals.combinedLiters)} L")
            MetricRow(appString(R.string.p12_cust_stmt_total_bill), formatInr(slip.periodMilkAmount))
            MetricRow(appString(R.string.p12_cust_stmt_deductions), formatInr(slip.totalDeductions))
            MetricRow(appString(R.string.p12_cust_stmt_net_payable), formatInr(slip.periodNetPayable))
            MetricRow(appString(R.string.p12_cust_stmt_closing_bal), formatInr(slip.closingOutstandingPayable))
        }
    }
}

@Composable
private fun CustomerSalarySlipReadOnlyCard(
    salarySlip: CustomerSalarySlip,
    langCode: String
) {
    val isCow = salarySlip.milkType == MilkType.COW
    val titleRes = if (isCow) R.string.salary_slip_cow_title else R.string.salary_slip_buffalo_title
    val badgeBg = if (isCow) Color(0xFFE6F4F1) else Color(0xFFE0F2FE)
    val badgeFg = if (isCow) Color(0xFF0D7377) else Color(0xFF0369A1)

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_salary_slip_card_${salarySlip.milkType.name}")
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
                Column(modifier = Modifier.weight(1f)) {
                    Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                        Text(
                            text = appString(titleRes),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "${salarySlip.slipNumber} • ${DateTimeFormatterUtil.formatIndianDate(salarySlip.periodStartDate)} – ${DateTimeFormatterUtil.formatIndianDate(salarySlip.periodEndDate)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (salarySlip.isManuallyEdited) {
                    Surface(shape = RoundedCornerShape(6.dp), color = OmkarColors.WarningBg) {
                        Text(
                            text = appString(R.string.salary_slip_edited_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.WarningAmber,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            MetricRow(appString(R.string.salary_slip_total_entries), "${salarySlip.totalEntries}")
            MetricRow(appString(R.string.p12_cust_stmt_total_liters), "${formatDecimal(salarySlip.totalLiters)} L")
            MetricRow(
                appString(R.string.salary_slip_avg_fat_snf),
                String.format(Locale.US, "%.1f / %.1f", salarySlip.avgFat, salarySlip.avgSnf)
            )
            MetricRow(
                appString(R.string.salary_slip_rate_per_liter),
                CollectionMoneyCalculator.formatCurrency(salarySlip.ratePerLiter)
            )
            MetricRow(
                appString(R.string.p12_cust_stmt_total_bill),
                CollectionMoneyCalculator.formatCurrency(salarySlip.milkAmount)
            )
            MetricRow(
                appString(R.string.p12_cust_stmt_deductions),
                CollectionMoneyCalculator.formatCurrency(salarySlip.deductions)
            )
            MetricRow(
                appString(R.string.salary_slip_advances_adjusted),
                CollectionMoneyCalculator.formatCurrency(salarySlip.advancesAdjusted)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = appString(R.string.p12_cust_stmt_net_payable),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = CollectionMoneyCalculator.formatCurrency(salarySlip.netPayable),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            MetricRow(
                appString(R.string.p12_cust_stmt_closing_bal),
                CollectionMoneyCalculator.formatCurrency(salarySlip.closingDue)
            )

            salarySlip.remarks?.takeIf { it.isNotBlank() }?.let { rem ->
                Text(
                    text = "${appString(R.string.label_remarks_short)}: $rem",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (salarySlip.isManuallyEdited) {
                val timeStr = salarySlip.modifiedAt?.let { DateTimeFormatterUtil.formatTimestamp(it, langCode) } ?: ""
                Text(
                    text = appString(
                        R.string.salary_slip_modified_by_fmt,
                        salarySlip.modifiedBy ?: "Owner",
                        timeStr
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = OmkarColors.WarningAmber
                )
            }
        }
    }
}

@Composable
private fun ReceiptSummaryRowCard(receipt: ReceiptRecord, langCode: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${receipt.receiptNumber} • ${receipt.receiptType.name}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = DateTimeFormatterUtil.formatTimestamp(receipt.generatedAt, langCode),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            receipt.amount?.let { amt ->
                Text(
                    text = formatInr(amt),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
fun CustomerProfileSection(
    profile: CustomerPortalProfile?,
    langCode: String,
    onRequestLogout: () -> Unit,
    onOpenSessionsAndDevices: () -> Unit = {},
    helplineNumber: String? = null,
    onCallHelpline: (String) -> Unit = {},
    onCopyHelpline: (String) -> Unit = {}
) {
    if (profile == null) return
    val customer = profile.customer
    val dairy = profile.dairyProfile
    val auth = profile.authAccount

    Column(
        modifier = Modifier.testTag("customer_portal_profile_section"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        InfoBannerCard(
            text = appString(R.string.p12_cust_profile_readonly_note),
            icon = Icons.Rounded.Lock
        )

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = customer.customerName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MilkTypeBadge(milkType = customer.milkType)
                        CustomerStatusBadge(status = customer.status)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                MetricRow(appString(R.string.label_customer_code), customer.customerCode)
                MetricRow(appString(R.string.label_customer_mobile), customer.mobileNumber)
                MetricRow(appString(R.string.label_customer_village), customer.village)
                MetricRow(
                    appString(R.string.label_customer_address),
                    customer.fullAddress ?: appString(R.string.label_not_provided)
                )
                MetricRow(appString(R.string.label_account_start_date), customer.accountStartDate)
                MetricRow(
                    appString(R.string.p12_label_dairy_name_snapshot),
                    dairy?.dairyName ?: auth?.dairyName ?: "-"
                )
                MetricRow(
                    appString(R.string.p12_label_dairy_tenant_id),
                    dairy?.tenantDairyCode ?: auth?.let { "DRY-${it.dairyId}" } ?: "-"
                )
                auth?.lastLoginAt?.let { ts ->
                    MetricRow(
                        appString(R.string.p12_label_last_login),
                        DateTimeFormatterUtil.formatTimestamp(ts, langCode)
                    )
                }
            }
        }

        // Read-only dynamic support helpline card (no add/edit/delete controls for Customers)
        val cleanHelpline = helplineNumber?.trim()?.takeIf { it.isNotEmpty() }
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("customer_helpline_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SupportAgent,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = appString(R.string.helpline_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (cleanHelpline != null) {
                    Text(
                        text = cleanHelpline,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("customer_helpline_number_text")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onCallHelpline(cleanHelpline) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("customer_helpline_call_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Call,
                                contentDescription = appString(R.string.cd_call_helpline),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(appString(R.string.helpline_action_call))
                        }
                        OutlinedButton(
                            onClick = { onCopyHelpline(cleanHelpline) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("customer_helpline_copy_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(appString(R.string.helpline_action_copy))
                        }
                    }
                } else {
                    Text(
                        text = appString(R.string.helpline_not_configured_msg),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("customer_helpline_not_configured_text")
                    )
                }
            }
        }

        androidx.compose.material3.OutlinedButton(
            onClick = onOpenSessionsAndDevices,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("customer_portal_sessions_button")
        ) {
            Text(appString(R.string.p15_cust_sessions_title))
        }

        Button(
            onClick = onRequestLogout,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("customer_portal_profile_logout_button")
        ) {
            Text(appString(R.string.settings_logout))
        }
    }
}

@Composable
fun CustomerAnimalFeedSection(detail: FeedCustomerLedgerDetail?) {
    if (detail == null || (detail.orders.isEmpty() && detail.payments.isEmpty() && detail.legacySales.isEmpty())) {
        PortalEmptyCard(appString(R.string.p13_cust_feed_empty))
        return
    }
    val s = detail.summary
    Column(
        modifier = Modifier.testTag("customer_portal_animal_feed_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = appString(R.string.p13_cust_feed_summary_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                MetricRow(appString(R.string.p13_cust_feed_total_purchased), formatInr(s.totalPurchasedAmount))
                MetricRow(appString(R.string.p13_cust_feed_paid_direct), formatInr(s.totalPaidDirect))
                MetricRow(appString(R.string.p13_cust_feed_bill_deducted), formatInr(s.totalBillDeducted))
                MetricRow(appString(R.string.p13_cust_feed_outstanding_due), formatInr(s.outstandingDueAmount))
            }
        }

        Text(
            text = appString(R.string.p13_cust_feed_orders_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        detail.orders.forEach { order ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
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
                            text = "${order.orderNumber} • ${DateTimeFormatterUtil.formatIndianDate(order.saleDate)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (order.status == FeedOrderStatus.CANCELLED) {
                                OmkarColors.ErrorBg
                            } else if (order.pendingDueAmount > BigDecimal.ZERO) {
                                OmkarColors.WarningBg
                            } else {
                                OmkarColors.SuccessBg
                            }
                        ) {
                            Text(
                                text = when {
                                    order.status == FeedOrderStatus.CANCELLED -> appString(R.string.p13_status_cancelled)
                                    order.pendingDueAmount > BigDecimal.ZERO -> appString(R.string.p13_status_due)
                                    else -> appString(R.string.p13_status_settled)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    order.status == FeedOrderStatus.CANCELLED -> OmkarColors.ErrorRed
                                    order.pendingDueAmount > BigDecimal.ZERO -> OmkarColors.WarningAmber
                                    else -> OmkarColors.SuccessGreen
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    order.items.forEach { item ->
                        Text(
                            text = "• ${item.productNameSnapshot}: ${formatDecimal(item.quantity)} x ${formatInr(item.unitPrice)} = ${formatInr(item.lineTotal)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    MetricRow(appString(R.string.p13_label_total), formatInr(order.totalAmount))
                    if (order.pendingDueAmount > BigDecimal.ZERO) {
                        MetricRow(appString(R.string.p13_label_pending_due), formatInr(order.pendingDueAmount))
                    }
                }
            }
        }

        if (detail.payments.isNotEmpty()) {
            Text(
                text = appString(R.string.p13_cust_feed_payments_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            detail.payments.forEach { pay ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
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
                                text = "${pay.paymentNumber} • ${DateTimeFormatterUtil.formatIndianDate(pay.paymentDate)}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = pay.paymentMode.name + if (pay.status == FeedPaymentStatus.REVERSED) " (${appString(R.string.p13_status_reversed)})" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = formatInr(pay.amount),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (pay.status == FeedPaymentStatus.REVERSED) OmkarColors.ErrorRed else OmkarColors.SuccessGreen
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PortalEmptyCard(message: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(18.dp)
        )
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.5f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(0.5f)
        )
    }
}

private fun formatInr(amount: BigDecimal): String =
    String.format(Locale.US, "₹ %.2f", amount.toDouble())

private fun formatDecimal(value: Double): String =
    String.format(Locale.US, "%.2f", value)
