package com.omkar.dairy.presentation.receipts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.TenDayDeductionKind
import com.omkar.dairy.domain.model.TenDayMilkSlipData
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
    val hScrollState = rememberScrollState()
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
            // Top Dairy Header + Bill No / Owner Mobile
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 76.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = dairyTitle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = SlipInk,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (addressLine.isNotBlank()) {
                        Text(
                            text = addressLine,
                            fontSize = 10.sp,
                            color = SlipMuted,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Column(
                    modifier = Modifier.align(Alignment.TopEnd),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = appString(R.string.slip_bill_no, slip.billNumber),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = SlipInk
                    )
                    if (ownerContact.isNotBlank()) {
                        Text(
                            text = ownerContact,
                            fontSize = 9.5.sp,
                            color = SlipMuted,
                            textAlign = TextAlign.End
                        )
                    }
                }
            }

            // Customer & Period Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${slip.customer.customerCode} - ${slip.customer.customerName}",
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
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = SlipInk
                )
            }

            // Scrollable Split Morning & Evening Milk Table (12 bordered columns)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(hScrollState)
            ) {
                val wDate = 38.dp
                val wMilk = 32.dp
                val wLiters = 52.dp
                val wFat = 40.dp
                val wSnf = 46.dp
                val wRate = 48.dp
                val wAmt = 72.dp
                val sessionWidth = wLiters + wFat + wSnf + wRate + wAmt

                // Session Group Row: Morning | Evening
                Row(modifier = Modifier.padding(start = wDate + wMilk)) {
                    SlipCell(
                        text = appString(R.string.slip_session_morning),
                        width = sessionWidth,
                        bold = true,
                        align = TextAlign.Center,
                        bg = SlipHeaderTint
                    )
                    SlipCell(
                        text = appString(R.string.slip_session_evening),
                        width = sessionWidth,
                        bold = true,
                        align = TextAlign.Center,
                        bg = SlipHeaderTint
                    )
                }

                // Column Headers
                Row {
                    SlipCell(appString(R.string.slip_col_date), wDate, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                    SlipCell(appString(R.string.slip_col_milk), wMilk, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                    SlipCell(appString(R.string.slip_col_liters), wLiters, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                    SlipCell(appString(R.string.slip_col_fat), wFat, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                    SlipCell(appString(R.string.slip_col_snf), wSnf, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                    SlipCell(appString(R.string.slip_col_rate), wRate, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                    SlipCell(appString(R.string.slip_col_amount), wAmt, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                    SlipCell(appString(R.string.slip_col_liters), wLiters, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                    SlipCell(appString(R.string.slip_col_fat), wFat, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                    SlipCell(appString(R.string.slip_col_snf), wSnf, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                    SlipCell(appString(R.string.slip_col_rate), wRate, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                    SlipCell(appString(R.string.slip_col_amount), wAmt, bold = true, align = TextAlign.Center, bg = SlipTotalTint)
                }

                if (slip.dailyRows.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .width(wDate + wMilk + sessionWidth * 2)
                            .border(0.5.dp, SlipBorder)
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
                    slip.dailyRows.forEachIndexed { idx, row ->
                        val rowBg = if (idx % 2 == 1) Color(0xFFFAFAFA) else Color.White
                        val milkCode = when (row.milkType) {
                            MilkType.COW -> appString(R.string.slip_milk_cow_short)
                            MilkType.BUFFALO -> appString(R.string.slip_milk_buffalo_short)
                            MilkType.BOTH -> "${appString(R.string.slip_milk_cow_short)}/${appString(R.string.slip_milk_buffalo_short)}"
                        }
                        val m = row.morning
                        val e = row.evening
                        Row {
                            SlipCell(row.dayLabel, wDate, align = TextAlign.Center, bg = rowBg)
                            SlipCell(milkCode, wMilk, align = TextAlign.Center, bg = rowBg)
                            SlipCell(m?.let { fmtDec(it.liters, 2) } ?: "-", wLiters, bg = rowBg)
                            SlipCell(m?.let { fmtDec(it.avgFat, 1) } ?: "-", wFat, bg = rowBg)
                            SlipCell(m?.let { fmtDec(it.avgSnf, 1) } ?: "-", wSnf, bg = rowBg)
                            SlipCell(m?.ratePerLiter?.let { fmtMoney(it) } ?: if (m?.hasPendingRate == true) "*" else "-", wRate, bg = rowBg)
                            SlipCell(m?.let { fmtMoney(it.amount) } ?: "-", wAmt, bg = rowBg)
                            SlipCell(e?.let { fmtDec(it.liters, 2) } ?: "-", wLiters, bg = rowBg)
                            SlipCell(e?.let { fmtDec(it.avgFat, 1) } ?: "-", wFat, bg = rowBg)
                            SlipCell(e?.let { fmtDec(it.avgSnf, 1) } ?: "-", wSnf, bg = rowBg)
                            SlipCell(e?.ratePerLiter?.let { fmtMoney(it) } ?: if (e?.hasPendingRate == true) "*" else "-", wRate, bg = rowBg)
                            SlipCell(e?.let { fmtMoney(it.amount) } ?: "-", wAmt, bg = rowBg)
                        }
                    }
                }

                // Morning & Evening Subtotals Row
                val t = slip.totals
                Row {
                    SlipCell(appString(R.string.slip_row_total), wDate + wMilk, bold = true, align = TextAlign.Center, bg = SlipHeaderTint)
                    SlipCell(fmtDec(t.morningLiters, 2), wLiters, bold = true, bg = SlipHeaderTint)
                    SlipCell(fmtDec(t.morningAvgFat, 1), wFat, bold = true, bg = SlipHeaderTint)
                    SlipCell(fmtDec(t.morningAvgSnf, 1), wSnf, bold = true, bg = SlipHeaderTint)
                    SlipCell(t.morningAvgRate?.let { fmtMoney(it) } ?: "-", wRate, bold = true, bg = SlipHeaderTint)
                    SlipCell(fmtMoney(t.morningAmount), wAmt, bold = true, bg = SlipHeaderTint)
                    SlipCell(fmtDec(t.eveningLiters, 2), wLiters, bold = true, bg = SlipHeaderTint)
                    SlipCell(fmtDec(t.eveningAvgFat, 1), wFat, bold = true, bg = SlipHeaderTint)
                    SlipCell(fmtDec(t.eveningAvgSnf, 1), wSnf, bold = true, bg = SlipHeaderTint)
                    SlipCell(t.eveningAvgRate?.let { fmtMoney(it) } ?: "-", wRate, bold = true, bg = SlipHeaderTint)
                    SlipCell(fmtMoney(t.eveningAmount), wAmt, bold = true, bg = SlipHeaderTint)
                }

                // Grand Combined Total Bar
                Row {
                    SlipCell(
                        text = appString(R.string.slip_row_total),
                        width = wDate + wMilk + sessionWidth,
                        bold = true,
                        align = TextAlign.End,
                        bg = SlipTotalTint
                    )
                    SlipCell(fmtDec(t.combinedLiters, 2), wLiters, bold = true, bg = SlipTotalTint)
                    SlipCell(fmtDec(t.combinedAvgFat, 1), wFat, bold = true, bg = SlipTotalTint)
                    SlipCell(fmtDec(t.combinedAvgSnf, 1), wSnf, bold = true, bg = SlipTotalTint)
                    SlipCell(t.combinedAvgRate?.let { fmtMoney(it) } ?: "-", wRate, bold = true, bg = SlipTotalTint)
                    SlipCell(fmtMoney(t.combinedAmount), wAmt, bold = true, bg = SlipTotalTint)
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
private fun SlipCell(
    text: String,
    width: Dp,
    bold: Boolean = false,
    align: TextAlign = TextAlign.End,
    bg: Color = Color.White
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(26.dp)
            .background(bg)
            .border(0.5.dp, SlipBorder)
            .padding(horizontal = 4.dp),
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
