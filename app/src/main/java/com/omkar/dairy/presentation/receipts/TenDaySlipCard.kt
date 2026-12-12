package com.omkar.dairy.presentation.receipts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.omkar.dairy.domain.model.TenDayDailyMilkRow
import com.omkar.dairy.domain.model.TenDayDeductionKind
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import com.omkar.dairy.domain.model.TenDayTotals
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.util.Locale

private val SlipInk = Color(0xFF111827)
private val SlipMuted = Color(0xFF4B5563)
private val SlipBorder = Color(0xFF64748B)
private val SlipHeaderTint = Color(0xFFF1F5F9)
private val SlipTotalTint = Color(0xFFE6F4F1)

@Composable
fun TenDaySlipDocumentCard(
    slip: TenDayMilkSlipData,
    modifier: Modifier = Modifier
) {
    val dp = slip.dairyProfile
    val dairyTitle = dp?.dairyName?.takeIf { it.isNotBlank() }
        ?: appString(R.string.brand_wordmark)
    val addressLine = listOfNotNull(
        dp?.address?.takeIf { it.isNotBlank() },
        dp?.village?.takeIf { it.isNotBlank() },
        dp?.taluka?.takeIf { it.isNotBlank() }
    ).joinToString(", ")
    val ownerContact = listOfNotNull(
        dp?.ownerName?.takeIf { it.isNotBlank() },
        dp?.mobileNumber?.takeIf { it.isNotBlank() }
    ).joinToString(": ")

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("ten_day_slip_document_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Compact Non-Overlapping Top Dairy Header + Bill No / Owner Mobile
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = dairyTitle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = SlipInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (addressLine.isNotBlank()) {
                        Text(
                            text = addressLine,
                            fontSize = 10.sp,
                            color = SlipMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = appString(R.string.slip_bill_no, slip.billNumber),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0D7377),
                        textAlign = TextAlign.End
                    )
                    if (ownerContact.isNotBlank()) {
                        Text(
                            text = ownerContact,
                            fontSize = 9.5.sp,
                            color = SlipMuted,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(color = Color(0xFFE2E8F0))

            // Compact Customer ID, Name, Single-Line Address & Period Bar
            val custAddress = remember(slip.customer) {
                val full = slip.customer.fullAddress?.trim().orEmpty()
                val village = slip.customer.village.trim()
                when {
                    full.isBlank() && village.isBlank() -> "-"
                    full.isBlank() -> village
                    village.isBlank() -> full
                    full.contains(village, ignoreCase = true) -> full
                    else -> "$full, $village"
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${slip.customer.customerCode} • ${slip.customer.customerName}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = SlipInk,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = appString(
                            R.string.slip_period_range,
                            DateTimeFormatterUtil.formatIndianDate(slip.startDate),
                            DateTimeFormatterUtil.formatIndianDate(slip.endDate)
                        ),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = SlipInk,
                        textAlign = TextAlign.End
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = appString(R.string.slip_customer_address, custAddress),
                        fontSize = 10.sp,
                        color = SlipMuted,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (slip.customer.mobileNumber.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = slip.customer.mobileNumber,
                            fontSize = 10.sp,
                            color = SlipMuted,
                            textAlign = TextAlign.End
                        )
                    }
                }
            }

            // Separated Cow and Buffalo Milk Sections (Full-width responsive columns — zero clipping)
            val hasCow = slip.cowDailyRows.isNotEmpty() && slip.cowTotals != null
            val hasBuffalo = slip.buffaloDailyRows.isNotEmpty() && slip.buffaloTotals != null

            if (!hasCow && !hasBuffalo) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.6.dp, SlipBorder, RoundedCornerShape(6.dp))
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = appString(R.string.today_collections_empty_title),
                        fontSize = 11.sp,
                        color = SlipMuted
                    )
                }
            } else {
                if (hasCow) {
                    SlipMilkTypeSection(
                        sectionTitle = appString(R.string.slip_section_cow),
                        totalLabel = appString(R.string.slip_cow_total),
                        rows = slip.cowDailyRows,
                        totals = slip.cowTotals!!,
                        accentTint = Color(0xFFE6F4F1),
                        testTag = "ten_day_cow_section"
                    )
                }
                if (hasBuffalo) {
                    SlipMilkTypeSection(
                        sectionTitle = appString(R.string.slip_section_buffalo),
                        totalLabel = appString(R.string.slip_buffalo_total),
                        rows = slip.buffaloDailyRows,
                        totals = slip.buffaloTotals!!,
                        accentTint = Color(0xFFE0F2FE),
                        testTag = "ten_day_buffalo_section"
                    )
                }
                if (hasCow && hasBuffalo) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        SlipWeightCell(
                            text = appString(R.string.slip_combined_total),
                            weight = 0.22f,
                            bold = true,
                            align = TextAlign.Start,
                            bg = SlipTotalTint
                        )
                        SlipWeightCell(fmtDec(slip.totals.combinedLiters, 2), 0.14f, bold = true, bg = SlipTotalTint)
                        SlipWeightCell(fmtDec(slip.totals.combinedAvgFat, 1), 0.12f, bold = true, bg = SlipTotalTint)
                        SlipWeightCell(fmtDec(slip.totals.combinedAvgSnf, 1), 0.12f, bold = true, bg = SlipTotalTint)
                        SlipWeightCell(
                            slip.totals.combinedAvgRate?.let { fmtMoney(it) } ?: "-",
                            0.17f,
                            bold = true,
                            bg = SlipTotalTint
                        )
                        SlipWeightCell(fmtMoney(slip.totals.combinedAmount), 0.23f, bold = true, bg = SlipTotalTint)
                    }
                }
            }

            // Optional Feed Table (ONLY when real feed ledger entries exist)
            if (slip.feedTransactions.isNotEmpty()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        SlipWeightCell(appString(R.string.slip_col_date), 0.18f, bold = true, align = TextAlign.Start, bg = SlipHeaderTint)
                        SlipWeightCell(appString(R.string.slip_ded_feed), 0.52f, bold = true, align = TextAlign.Start, bg = SlipHeaderTint)
                        SlipWeightCell(appString(R.string.slip_col_amount), 0.30f, bold = true, align = TextAlign.End, bg = SlipHeaderTint)
                    }
                    var feedTotal = BigDecimal.ZERO
                    slip.feedTransactions.forEach { ftx ->
                        val amt = if (ftx.debitAmount > BigDecimal.ZERO) ftx.debitAmount else ftx.creditAmount
                        feedTotal = feedTotal.add(amt)
                        Row(modifier = Modifier.fillMaxWidth()) {
                            SlipWeightCell(DateTimeFormatterUtil.formatIndianDate(ftx.transactionDate), 0.18f, align = TextAlign.Start)
                            SlipWeightCell(ftx.description, 0.52f, align = TextAlign.Start)
                            SlipWeightCell(fmtMoney(amt), 0.30f, align = TextAlign.End)
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        SlipWeightCell(appString(R.string.slip_row_total), 0.70f, bold = true, align = TextAlign.Start, bg = SlipHeaderTint)
                        SlipWeightCell(fmtMoney(feedTotal), 0.30f, bold = true, align = TextAlign.End, bg = SlipHeaderTint)
                    }
                }
            }

            // Deductions Summary Table (5 columns)
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    SlipWeightCell(appString(R.string.slip_ded_type), 0.28f, bold = true, align = TextAlign.Start, bg = SlipHeaderTint)
                    SlipWeightCell(appString(R.string.slip_ded_prev_balance), 0.18f, bold = true, align = TextAlign.End, bg = SlipHeaderTint)
                    SlipWeightCell(appString(R.string.slip_ded_deduction), 0.18f, bold = true, align = TextAlign.End, bg = SlipHeaderTint)
                    SlipWeightCell(appString(R.string.slip_ded_remaining), 0.18f, bold = true, align = TextAlign.End, bg = SlipHeaderTint)
                    SlipWeightCell(appString(R.string.slip_ded_current), 0.18f, bold = true, align = TextAlign.End, bg = SlipHeaderTint)
                }
                slip.deductionRows.forEach { dRow ->
                    val label = when (dRow.kind) {
                        TenDayDeductionKind.PAYMENTS_OTHER -> appString(R.string.slip_ded_payments)
                        TenDayDeductionKind.FEED -> appString(R.string.slip_ded_feed)
                        TenDayDeductionKind.ADVANCE -> appString(R.string.slip_ded_advance)
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        SlipWeightCell(label, 0.28f, align = TextAlign.Start)
                        SlipWeightCell(fmtMoney(dRow.previousBalance), 0.18f, align = TextAlign.End)
                        SlipWeightCell(fmtMoney(dRow.deducted), 0.18f, align = TextAlign.End)
                        SlipWeightCell(fmtMoney(dRow.remainingBalance), 0.18f, align = TextAlign.End)
                        SlipWeightCell(fmtMoney(dRow.currentAdditions), 0.18f, align = TextAlign.End)
                    }
                }
                val totalCurrAdd = slip.deductionRows.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.currentAdditions) }
                Row(modifier = Modifier.fillMaxWidth()) {
                    SlipWeightCell(appString(R.string.slip_row_total), 0.28f, bold = true, align = TextAlign.Start, bg = SlipHeaderTint)
                    SlipWeightCell("-", 0.18f, bold = true, align = TextAlign.End, bg = SlipHeaderTint)
                    SlipWeightCell(fmtMoney(slip.totalDeductions), 0.18f, bold = true, align = TextAlign.End, bg = SlipHeaderTint)
                    SlipWeightCell(fmtMoney(slip.remainingAdvanceBalance), 0.18f, bold = true, align = TextAlign.End, bg = SlipHeaderTint)
                    SlipWeightCell(fmtMoney(totalCurrAdd), 0.18f, bold = true, align = TextAlign.End, bg = SlipHeaderTint)
                }
            }

            // Bottom Financial Summary Strip
            Surface(
                color = SlipTotalTint,
                border = BorderStroke(0.8.dp, SlipBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SummaryMiniItem(appString(R.string.slip_summary_prev_bal), fmtMoney(slip.openingPayableBalance))
                    SummaryMiniItem(appString(R.string.slip_summary_milk_amt), fmtMoney(slip.periodMilkAmount))
                    SummaryMiniItem(appString(R.string.slip_summary_deduction), fmtMoney(slip.totalDeductions))
                    SummaryMiniItem(appString(R.string.slip_summary_net_payable), fmtMoney(slip.periodNetPayable), bold = true)
                    SummaryMiniItem(appString(R.string.slip_summary_closing_due), fmtMoney(slip.closingOutstandingPayable), bold = true)
                }
            }

            HorizontalDivider(color = Color(0xFFE2E8F0))

            Text(
                text = appString(R.string.slip_advance_note, fmtMoney(slip.remainingAdvanceBalance)),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = SlipInk,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            if (slip.pendingRateCount > 0) {
                Text(
                    text = appString(R.string.slip_pending_rates_note, slip.pendingRateCount),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun SummaryMiniItem(
    label: String,
    value: String,
    bold: Boolean = false
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            fontSize = 9.sp,
            color = SlipMuted,
            maxLines = 1
        )
        Text(
            text = value,
            fontSize = 10.5.sp,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Bold,
            color = SlipInk,
            maxLines = 1
        )
    }
}

@Composable
private fun SlipMilkTypeSection(
    sectionTitle: String,
    totalLabel: String,
    rows: List<TenDayDailyMilkRow>,
    totals: TenDayTotals,
    accentTint: Color,
    testTag: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(accentTint)
                .border(0.6.dp, SlipBorder)
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Text(
                text = sectionTitle,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = SlipInk
            )
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            SlipWeightCell(appString(R.string.slip_col_date), 0.11f, bold = true, align = TextAlign.Center, bg = SlipHeaderTint)
            SlipWeightCell(appString(R.string.slip_col_session), 0.11f, bold = true, align = TextAlign.Center, bg = SlipHeaderTint)
            SlipWeightCell(appString(R.string.slip_col_liters), 0.14f, bold = true, bg = SlipHeaderTint)
            SlipWeightCell(appString(R.string.slip_col_fat), 0.12f, bold = true, bg = SlipHeaderTint)
            SlipWeightCell(appString(R.string.slip_col_snf), 0.12f, bold = true, bg = SlipHeaderTint)
            SlipWeightCell(appString(R.string.slip_col_rate), 0.17f, bold = true, bg = SlipHeaderTint)
            SlipWeightCell(appString(R.string.slip_col_amount), 0.23f, bold = true, bg = SlipHeaderTint)
        }
        val mShort = appString(R.string.slip_session_m_short)
        val eShort = appString(R.string.slip_session_e_short)
        var rowIdx = 0
        rows.forEach { row ->
            val dateShort = DateTimeFormatterUtil.formatIndianDate(row.dateIso).take(5)
            val sessions = listOfNotNull(
                row.morning?.let { mShort to it },
                row.evening?.let { eShort to it }
            )
            sessions.forEach { (sessLabel, metrics) ->
                val bg = if (rowIdx % 2 == 1) Color(0xFFFAFAFA) else Color.White
                val rateStr = metrics.ratePerLiter?.let { fmtMoney(it) }
                    ?: if (metrics.hasPendingRate) "*" else "-"
                Row(modifier = Modifier.fillMaxWidth()) {
                    SlipWeightCell(dateShort, 0.11f, align = TextAlign.Center, bg = bg)
                    SlipWeightCell(sessLabel, 0.11f, align = TextAlign.Center, bg = bg)
                    SlipWeightCell(fmtDec(metrics.liters, 2), 0.14f, bg = bg)
                    SlipWeightCell(fmtDec(metrics.avgFat, 1), 0.12f, bg = bg)
                    SlipWeightCell(fmtDec(metrics.avgSnf, 1), 0.12f, bg = bg)
                    SlipWeightCell(rateStr, 0.17f, bg = bg)
                    SlipWeightCell(fmtMoney(metrics.amount), 0.23f, bg = bg)
                }
                rowIdx++
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            SlipWeightCell(totalLabel, 0.22f, bold = true, align = TextAlign.Start, bg = accentTint)
            SlipWeightCell(fmtDec(totals.combinedLiters, 2), 0.14f, bold = true, bg = accentTint)
            SlipWeightCell(fmtDec(totals.combinedAvgFat, 1), 0.12f, bold = true, bg = accentTint)
            SlipWeightCell(fmtDec(totals.combinedAvgSnf, 1), 0.12f, bold = true, bg = accentTint)
            SlipWeightCell(totals.combinedAvgRate?.let { fmtMoney(it) } ?: "-", 0.17f, bold = true, bg = accentTint)
            SlipWeightCell(fmtMoney(totals.combinedAmount), 0.23f, bold = true, bg = accentTint)
        }
    }
}

@Composable
private fun RowScope.SlipWeightCell(
    text: String,
    weight: Float,
    bold: Boolean = false,
    align: TextAlign = TextAlign.End,
    bg: Color = Color.White
) {
    Box(
        modifier = Modifier
            .weight(weight)
            .height(26.dp)
            .background(bg)
            .border(0.5.dp, SlipBorder)
            .padding(horizontal = 5.dp),
        contentAlignment = when (align) {
            TextAlign.Center -> Alignment.Center
            TextAlign.Start -> Alignment.CenterStart
            else -> Alignment.CenterEnd
        }
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = SlipInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = align
        )
    }
}

private fun fmtDec(value: Double, decimals: Int): String =
    String.format(Locale.US, "%.${decimals}f", value)

private fun fmtMoney(value: BigDecimal): String =
    String.format(Locale.US, "%.2f", value.toDouble())
