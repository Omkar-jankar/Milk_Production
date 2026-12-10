package com.omkar.dairy.presentation.finance

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.data.receipt.PdfPrintHelper
import com.omkar.dairy.data.receipt.WhatsAppShareHelper
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.FinanceDatePreset
import com.omkar.dairy.domain.model.FinanceReportData
import com.omkar.dairy.domain.model.FinanceReportFilter
import com.omkar.dairy.domain.model.FinanceReportType
import com.omkar.dairy.domain.model.GeneratedFinanceExport
import com.omkar.dairy.domain.model.IncomeCategory
import com.omkar.dairy.domain.model.IncomeVsExpenseTrendPoint
import com.omkar.dairy.domain.model.ProfitLossPeriodMode
import com.omkar.dairy.domain.model.ProfitLossStatement
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.DatePickerFieldRow
import com.omkar.dairy.presentation.ledger.LedgerIsoDatePickerDialog
import com.omkar.dairy.presentation.ledger.LedgerMetricTile
import com.omkar.dairy.presentation.ledger.formatRupees
import com.omkar.dairy.presentation.ledger.paymentModeLabel
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun FinanceProfitLossTab(
    statement: ProfitLossStatement?,
    filter: ProfitLossFilterUiState,
    onSelectMode: (ProfitLossPeriodMode, String, String) -> Unit
) {
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }

    if (pickStart) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.startDate,
            onDateSelected = { onSelectMode(ProfitLossPeriodMode.CUSTOM, it, filter.endDate) },
            onDismiss = { pickStart = false }
        )
    }
    if (pickEnd) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.endDate,
            onDateSelected = { onSelectMode(ProfitLossPeriodMode.CUSTOM, filter.startDate, it) },
            onDismiss = { pickEnd = false }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p14_pl_screen"),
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
                ProfitLossPeriodMode.entries.forEach { m ->
                    FilterChip(
                        selected = filter.mode == m,
                        onClick = { onSelectMode(m, filter.startDate, filter.endDate) },
                        label = { Text(financePlModeLabel(m)) },
                        modifier = Modifier.testTag("p14_pl_mode_${m.name}")
                    )
                }
            }
            if (filter.mode == ProfitLossPeriodMode.CUSTOM) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DatePickerFieldRow(
                        label = appString(R.string.p13_label_from_date),
                        isoDate = filter.startDate,
                        onClick = { pickStart = true },
                        testTag = "p14_pl_start_btn",
                        modifier = Modifier.weight(1f)
                    )
                    DatePickerFieldRow(
                        label = appString(R.string.p13_label_to_date),
                        isoDate = filter.endDate,
                        onClick = { pickEnd = true },
                        testTag = "p14_pl_end_btn",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (statement != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (statement.isProfit) OmkarColors.SuccessBg else Color(0xFFFEE2E2),
                    border = BorderStroke(
                        1.dp,
                        if (statement.isProfit) OmkarColors.SuccessGreen else OmkarColors.ErrorRed
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("p14_pl_net_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = if (statement.isProfit) appString(R.string.p14_pl_net_profit) else appString(R.string.p14_pl_net_loss),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (statement.isProfit) OmkarColors.SuccessGreen else OmkarColors.ErrorRed
                            )
                            Text(
                                text = "${DateTimeFormatterUtil.formatIndianDate(statement.startDate)} — ${DateTimeFormatterUtil.formatIndianDate(statement.endDate)} • ${appString(R.string.p14_pl_margin)}: ${String.format(Locale.US, "%.1f", statement.profitMarginPercent)}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyInk
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                imageVector = if (statement.isProfit) Icons.Rounded.TrendingUp else Icons.Rounded.TrendingDown,
                                contentDescription = null,
                                tint = if (statement.isProfit) OmkarColors.SuccessGreen else OmkarColors.ErrorRed
                            )
                            Text(
                                text = formatRupees(statement.netProfitOrLoss),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (statement.isProfit) OmkarColors.SuccessGreen else OmkarColors.ErrorRed
                            )
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LedgerMetricTile(
                            label = appString(R.string.p14_pl_recognized_income),
                            value = formatRupees(statement.totalRecognizedIncome),
                            accentColor = OmkarColors.SuccessGreen,
                            containerColor = OmkarColors.SuccessBg,
                            modifier = Modifier.weight(1f)
                        )
                        LedgerMetricTile(
                            label = appString(R.string.p14_pl_total_exp),
                            value = formatRupees(statement.totalExpenses),
                            accentColor = OmkarColors.ErrorRed,
                            containerColor = OmkarColors.MintSoftBackground,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LedgerMetricTile(
                            label = appString(R.string.p14_pl_cash_collected),
                            value = formatRupees(statement.totalCashCollected),
                            accentColor = OmkarColors.TealPrimary,
                            containerColor = OmkarColors.MintSurface,
                            modifier = Modifier.weight(1f)
                        )
                        LedgerMetricTile(
                            label = appString(R.string.p14_pl_cust_outstanding),
                            value = formatRupees(statement.totalCustomerOutstanding),
                            accentColor = OmkarColors.WarningAmber,
                            containerColor = OmkarColors.WarningBg,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LedgerMetricTile(
                            label = appString(R.string.p14_pl_paid_exp),
                            value = formatRupees(statement.paidExpensesTotal),
                            accentColor = OmkarColors.NavyInk,
                            containerColor = OmkarColors.MintSoftBackground,
                            modifier = Modifier.weight(1f)
                        )
                        LedgerMetricTile(
                            label = appString(R.string.p14_pl_pending_exp),
                            value = formatRupees(statement.pendingExpensesTotal),
                            accentColor = OmkarColors.WarningAmber,
                            containerColor = OmkarColors.WarningBg,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (statement.trendPoints.isNotEmpty()) {
                item {
                    IncomeVsExpenseChartCard(points = statement.trendPoints)
                }
            }

            if (statement.incomeByCategory.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = appString(R.string.p14_pl_income_breakdown),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            HorizontalDivider(color = OmkarColors.DividerStroke)
                            statement.incomeByCategory.forEach { cat ->
                                FinanceBreakdownRow(
                                    label = financeIncomeCategoryLabel(IncomeCategory.fromCode(cat.key)),
                                    value = formatRupees(cat.totalAmount),
                                    sublabel = "${appString(R.string.p14_pl_cash_collected)}: ${formatRupees(cat.paidAmount)} | ${appString(R.string.p14_pl_cust_outstanding)}: ${formatRupees(cat.pendingAmount)}",
                                    accent = OmkarColors.SuccessGreen
                                )
                            }
                        }
                    }
                }
            }

            if (statement.expenseByCategory.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = appString(R.string.p14_pl_expense_breakdown),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            HorizontalDivider(color = OmkarColors.DividerStroke)
                            statement.expenseByCategory.forEach { cat ->
                                val enumCat = ExpenseCategory.entries.firstOrNull { it.name == cat.key }
                                val label = if (enumCat == ExpenseCategory.CUSTOM) {
                                    cat.label
                                } else if (enumCat != null) {
                                    financeExpenseCategoryEnumLabel(enumCat)
                                } else cat.label
                                FinanceBreakdownRow(
                                    label = "$label (${cat.count})",
                                    value = formatRupees(cat.totalAmount),
                                    sublabel = "${appString(R.string.p14_exp_status_paid)}: ${formatRupees(cat.paidAmount)} | ${appString(R.string.p14_exp_status_pending)}: ${formatRupees(cat.pendingAmount)}",
                                    accent = OmkarColors.ErrorRed
                                )
                            }
                        }
                    }
                }
            }

            if (statement.paymentModeBreakdowns.isNotEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = appString(R.string.p14_pl_payment_modes),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            HorizontalDivider(color = OmkarColors.DividerStroke)
                            statement.paymentModeBreakdowns.forEach { m ->
                                FinanceBreakdownRow(
                                    label = paymentModeLabel(m.paymentMode),
                                    value = "+${formatRupees(m.incomeAmount)} / -${formatRupees(m.expenseAmount)}",
                                    accent = OmkarColors.TealPrimary
                                )
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.MintSoftBackground),
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = appString(R.string.p14_pl_ref_context),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.NavyInk
                        )
                        FinanceBreakdownRow(
                            label = appString(R.string.p14_pl_ref_milk_proc),
                            value = formatRupees(statement.milkProcurementReferenceTotal),
                            accent = OmkarColors.NavyMuted
                        )
                        FinanceBreakdownRow(
                            label = appString(R.string.p14_pl_ref_feed_pur),
                            value = formatRupees(statement.feedPurchasesReferenceTotal),
                            accent = OmkarColors.NavyMuted
                        )
                        FinanceBreakdownRow(
                            label = appString(R.string.p14_pl_ref_feed_pay),
                            value = formatRupees(statement.feedPaymentsCollectedReferenceTotal),
                            accent = OmkarColors.NavyMuted
                        )
                        Text(
                            text = appString(R.string.p14_pl_ref_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = OmkarColors.NavyMuted
                        )
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(64.dp)) }
    }
}

@Composable
private fun IncomeVsExpenseChartCard(points: List<IncomeVsExpenseTrendPoint>) {
    val visiblePoints = points.takeLast(8)
    val maxVal = visiblePoints.maxOfOrNull {
        maxOf(it.incomeAmount.toFloat(), it.expenseAmount.toFloat())
    }?.coerceAtLeast(1f) ?: 1f

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = appString(R.string.p14_pl_trend_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = OmkarColors.NavyInk
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
            ) {
                val n = visiblePoints.size.coerceAtLeast(1)
                val groupWidth = size.width / n
                val barWidth = (groupWidth * 0.32f).coerceAtLeast(8f)
                visiblePoints.forEachIndexed { idx, pt ->
                    val gx = idx * groupWidth + (groupWidth - barWidth * 2f) / 2f
                    val incH = (pt.incomeAmount.toFloat() / maxVal) * (size.height - 16f)
                    val expH = (pt.expenseAmount.toFloat() / maxVal) * (size.height - 16f)
                    drawRect(
                        color = OmkarColors.TealPrimary,
                        topLeft = Offset(gx, size.height - incH),
                        size = Size(barWidth - 2f, incH)
                    )
                    drawRect(
                        color = OmkarColors.ErrorRed.copy(alpha = 0.85f),
                        topLeft = Offset(gx + barWidth, size.height - expH),
                        size = Size(barWidth - 2f, expH)
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                visiblePoints.forEach { pt ->
                    Text(
                        text = pt.periodLabel.take(5),
                        style = MaterialTheme.typography.labelSmall,
                        color = OmkarColors.NavyMuted
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinanceReportsTab(
    filter: FinanceReportFilter,
    reportData: FinanceReportData?,
    exportedFiles: GeneratedFinanceExport?,
    isBusy: Boolean,
    onUpdateFilter: (FinanceReportFilter) -> Unit,
    onRefresh: () -> Unit,
    onExportPdfAndCsv: () -> Unit,
    onDismissExportPreview: () -> Unit,
    onSaveFileToUri: (String, Uri) -> Unit
) {
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }

    if (pickStart) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.startDate.ifBlank { DateTimeFormatterUtil.todayIsoDate() },
            onDateSelected = { onUpdateFilter(filter.copy(preset = FinanceDatePreset.CUSTOM, startDate = it)) },
            onDismiss = { pickStart = false }
        )
    }
    if (pickEnd) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.endDate.ifBlank { DateTimeFormatterUtil.todayIsoDate() },
            onDateSelected = { onUpdateFilter(filter.copy(preset = FinanceDatePreset.CUSTOM, endDate = it)) },
            onDismiss = { pickEnd = false }
        )
    }

    exportedFiles?.let { export ->
        FinanceExportPreviewDialog(
            export = export,
            onDismiss = onDismissExportPreview,
            onSaveFileToUri = onSaveFileToUri
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p14_reports_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FinanceReportType.entries.forEach { rt ->
                    FilterChip(
                        selected = filter.reportType == rt,
                        onClick = { onUpdateFilter(filter.copy(reportType = rt)) },
                        label = { Text(financeReportTypeLabel(rt)) },
                        modifier = Modifier.testTag("p14_rep_type_${rt.name}")
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    FinanceDatePreset.TODAY,
                    FinanceDatePreset.THIS_MONTH,
                    FinanceDatePreset.PREVIOUS_MONTH,
                    FinanceDatePreset.THIS_YEAR,
                    FinanceDatePreset.CUSTOM
                ).forEach { p ->
                    FilterChip(
                        selected = filter.preset == p,
                        onClick = { onUpdateFilter(filter.copy(preset = p)) },
                        label = { Text(financeDatePresetLabel(p)) }
                    )
                }
            }
            if (filter.preset == FinanceDatePreset.CUSTOM) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DatePickerFieldRow(
                        label = appString(R.string.p13_label_from_date),
                        isoDate = filter.startDate,
                        onClick = { pickStart = true },
                        testTag = "p14_rep_start_btn",
                        modifier = Modifier.weight(1f)
                    )
                    DatePickerFieldRow(
                        label = appString(R.string.p13_label_to_date),
                        isoDate = filter.endDate,
                        onClick = { pickEnd = true },
                        testTag = "p14_rep_end_btn",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onRefresh, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(appString(R.string.action_refresh))
                }
                Button(
                    enabled = !isBusy,
                    onClick = onExportPdfAndCsv,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("p14_export_pdf_csv_btn")
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(appString(R.string.p14_export_pdf_csv))
                }
            }
        }

        reportData?.let { rep ->
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LedgerMetricTile(
                        label = appString(R.string.p14_pl_recognized_income),
                        value = formatRupees(rep.profitLoss.totalRecognizedIncome),
                        accentColor = OmkarColors.SuccessGreen,
                        containerColor = OmkarColors.SuccessBg,
                        modifier = Modifier.weight(1f)
                    )
                    LedgerMetricTile(
                        label = appString(R.string.p14_pl_total_exp),
                        value = formatRupees(rep.profitLoss.totalExpenses),
                        accentColor = OmkarColors.ErrorRed,
                        containerColor = OmkarColors.MintSoftBackground,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            when (rep.reportType) {
                FinanceReportType.INCOME_REPORT -> {
                    items(rep.incomeLines, key = { "rep_inc_${it.recordNumber}_${it.dateIso}_${it.title}" }) { line ->
                        ReportSummaryCard(
                            title = "${line.recordNumber} • ${line.title}",
                            subtitle = "${DateTimeFormatterUtil.formatIndianDate(line.dateIso)} • ${line.partyName.orEmpty()}",
                            trailing = formatRupees(line.totalAmount)
                        )
                    }
                }
                FinanceReportType.CATEGORY_WISE_EXPENSE -> {
                    items(rep.expenseByCategory, key = { "rep_cat_${it.key}_${it.label}" }) { c ->
                        val ec = ExpenseCategory.entries.firstOrNull { it.name == c.key }
                        val lbl = if (ec != null && ec != ExpenseCategory.CUSTOM) financeExpenseCategoryEnumLabel(ec) else c.label
                        ReportSummaryCard(
                            title = "$lbl (${c.count})",
                            subtitle = "${appString(R.string.p14_exp_status_paid)}: ${formatRupees(c.paidAmount)} | ${appString(R.string.p14_exp_status_pending)}: ${formatRupees(c.pendingAmount)}",
                            trailing = formatRupees(c.totalAmount)
                        )
                    }
                }
                FinanceReportType.PAYMENT_MODE_REPORT -> {
                    items(rep.paymentModeBreakdowns, key = { "rep_pm_${it.paymentMode.name}" }) { m ->
                        ReportSummaryCard(
                            title = paymentModeLabel(m.paymentMode),
                            subtitle = "${m.transactionCount} txns",
                            trailing = "+${formatRupees(m.incomeAmount)} / -${formatRupees(m.expenseAmount)}"
                        )
                    }
                }
                else -> {
                    items(rep.expenses, key = { "rep_exp_${it.expenseId}" }) { exp ->
                        ReportSummaryCard(
                            title = "${exp.expenseNumber} • ${exp.title}",
                            subtitle = "${DateTimeFormatterUtil.formatIndianDate(exp.expenseDate)} • ${financeExpenseCategoryLabel(exp)} • ${financeExpenseStatusLabel(exp.paymentStatus)}",
                            trailing = formatRupees(exp.amount)
                        )
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(64.dp)) }
    }
}

@Composable
private fun ReportSummaryCard(title: String, subtitle: String, trailing: String) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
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
                Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = OmkarColors.NavyInk)
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = OmkarColors.NavyMuted)
            }
            Text(text = trailing, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = OmkarColors.TealPrimary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinanceExportPreviewDialog(
    export: GeneratedFinanceExport,
    onDismiss: () -> Unit,
    onSaveFileToUri: (String, Uri) -> Unit
) {
    val context = LocalContext.current
    var bitmaps by remember(export.filePath) { mutableStateOf<List<Bitmap>>(emptyList()) }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri -> uri?.let { onSaveFileToUri(export.filePath, it) } }

    val saveCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        val csvPath = export.csvFilePath
        if (uri != null && csvPath != null) onSaveFileToUri(csvPath, uri)
    }

    LaunchedEffect(export.filePath) {
        bitmaps = withContext(Dispatchers.IO) {
            runCatching {
                val file = File(export.filePath)
                if (!file.exists()) return@runCatching emptyList()
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                val pages = mutableListOf<Bitmap>()
                for (i in 0 until renderer.pageCount) {
                    val page = renderer.openPage(i)
                    val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    page.close()
                    pages.add(bmp)
                }
                renderer.close()
                pfd.close()
                pages
            }.getOrDefault(emptyList())
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.p14_pdf_preview_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (bitmaps.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(bitmaps.size) { idx ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, OmkarColors.DividerStroke)
                            ) {
                                Image(
                                    bitmap = bitmaps[idx].asImageBitmap(),
                                    contentDescription = appString(R.string.p14_pdf_page_label, idx + 1, bitmaps.size),
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(595f / 842f)
                                )
                            }
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { savePdfLauncher.launch(export.fileName) }) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.p14_save_pdf))
                    }
                    if (!export.csvFilePath.isNullOrBlank()) {
                        OutlinedButton(onClick = { saveCsvLauncher.launch(File(export.csvFilePath).name) }) {
                            Icon(Icons.Rounded.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(appString(R.string.p14_save_csv))
                        }
                    }
                    OutlinedButton(onClick = { PdfPrintHelper.printPdfFile(context, File(export.filePath), export.fileName) }) {
                        Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.p14_print_pdf))
                    }
                    Button(onClick = { WhatsAppShareHelper.sharePdf(context, File(export.filePath), export.title, false) }) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.p14_share_pdf))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(appString(R.string.action_ok)) } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminFinanceOverviewScreen(
    viewModel: DairyFinanceViewModel,
    onBack: () -> Unit
) {
    val overview by viewModel.adminOverview.collectAsStateWithLifecycle()
    val startDate by viewModel.adminStartDate.collectAsStateWithLifecycle()
    val endDate by viewModel.adminEndDate.collectAsStateWithLifecycle()
    val selectedDairyId by viewModel.adminSelectedDairyId.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.loadAdminOverview()
    }

    val snackbarText = snackbarRes?.let { appString(it) }
    LaunchedEffect(snackbarText) {
        if (snackbarText != null) {
            snackbarHostState.showSnackbar(snackbarText)
            viewModel.consumeSnackbar()
        }
    }

    if (pickStart) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = startDate,
            onDateSelected = { viewModel.loadAdminOverview(startDate = it, endDate = endDate, dairyIdFilter = selectedDairyId) },
            onDismiss = { pickStart = false }
        )
    }
    if (pickEnd) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = endDate,
            onDateSelected = { viewModel.loadAdminOverview(startDate = startDate, endDate = it, dairyIdFilter = selectedDairyId) },
            onDismiss = { pickEnd = false }
        )
    }

    Scaffold(
        containerColor = OmkarColors.PureWhite,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(appString(R.string.p14_admin_finance_title), fontWeight = FontWeight.Bold, color = OmkarColors.NavyInk)
                        Text(appString(R.string.p14_admin_read_only_badge), style = MaterialTheme.typography.labelSmall, color = OmkarColors.TealPrimary)
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("p14_admin_fin_back")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = appString(R.string.action_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = OmkarColors.PureWhite)
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
                    .testTag("p14_admin_finance_screen"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DatePickerFieldRow(
                            label = appString(R.string.p13_label_from_date),
                            isoDate = startDate,
                            onClick = { pickStart = true },
                            testTag = "p14_admin_start_btn",
                            modifier = Modifier.weight(1f)
                        )
                        DatePickerFieldRow(
                            label = appString(R.string.p13_label_to_date),
                            isoDate = endDate,
                            onClick = { pickEnd = true },
                            testTag = "p14_admin_end_btn",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                overview?.let { ov ->
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = selectedDairyId == null,
                                onClick = { viewModel.loadAdminOverview(startDate, endDate, null) },
                                label = { Text(appString(R.string.p14_admin_all_dairies)) },
                                modifier = Modifier.testTag("p14_admin_filter_all")
                            )
                            ov.dairyRows.forEach { row ->
                                FilterChip(
                                    selected = selectedDairyId == row.dairyId,
                                    onClick = { viewModel.loadAdminOverview(startDate, endDate, row.dairyId) },
                                    label = { Text("${row.dairyCode} • ${row.dairyName}") }
                                )
                            }
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LedgerMetricTile(
                                    label = appString(R.string.p14_pl_recognized_income),
                                    value = formatRupees(ov.combinedIncome),
                                    accentColor = OmkarColors.SuccessGreen,
                                    containerColor = OmkarColors.SuccessBg,
                                    modifier = Modifier.weight(1f)
                                )
                                LedgerMetricTile(
                                    label = appString(R.string.p14_pl_total_exp),
                                    value = formatRupees(ov.combinedExpenses),
                                    accentColor = OmkarColors.ErrorRed,
                                    containerColor = OmkarColors.MintSoftBackground,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LedgerMetricTile(
                                    label = appString(R.string.p14_dash_net_pl),
                                    value = formatRupees(ov.combinedNetProfitOrLoss),
                                    accentColor = OmkarColors.TealPrimary,
                                    containerColor = OmkarColors.MintSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                LedgerMetricTile(
                                    label = appString(R.string.p14_pl_cust_outstanding),
                                    value = formatRupees(ov.combinedOutstanding),
                                    accentColor = OmkarColors.WarningAmber,
                                    containerColor = OmkarColors.WarningBg,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    items(ov.dairyRows, key = { it.dairyId }) { row ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                            border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("p14_admin_dairy_row_${row.dairyId}")
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "${row.dairyCode} • ${row.dairyName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                                Text(
                                    text = row.ownerName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmkarColors.NavyMuted
                                )
                                HorizontalDivider(color = OmkarColors.DividerStroke)
                                FinanceBreakdownRow(
                                    label = appString(R.string.p14_pl_recognized_income),
                                    value = formatRupees(row.totalRecognizedIncome),
                                    accent = OmkarColors.SuccessGreen
                                )
                                FinanceBreakdownRow(
                                    label = appString(R.string.p14_pl_total_exp),
                                    value = formatRupees(row.totalExpenses),
                                    accent = OmkarColors.ErrorRed
                                )
                                FinanceBreakdownRow(
                                    label = appString(R.string.p14_dash_net_pl),
                                    value = formatRupees(row.netProfitOrLoss),
                                    accent = OmkarColors.TealPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
