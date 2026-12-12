package com.omkar.dairy.presentation.reports

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.data.receipt.WhatsAppShareHelper
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.GeneratedReportCsv
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PeriodComparisonMetrics
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.util.Locale

@Composable
private fun ReportCsvReadyCard(
    csv: GeneratedReportCsv,
    onSaveToDevice: () -> Unit,
    onShareWhatsApp: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OmkarColors.MintSurface,
        border = BorderStroke(1.dp, OmkarColors.TealPrimary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("report_csv_ready_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = appString(R.string.p15_msg_csv_exported),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = OmkarColors.TealDark
            )
            Text(
                text = csv.fileName,
                style = MaterialTheme.typography.bodySmall,
                color = OmkarColors.NavyInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onSaveToDevice,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("report_csv_save_button")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(appString(R.string.action_save), maxLines = 1)
                }
                Button(
                    onClick = onShareWhatsApp,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("report_csv_whatsapp_button")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(appString(R.string.p15_action_share_whatsapp), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun rememberCsvExportHandlers(
    viewModel: ReportViewModel,
    snackbarHostState: SnackbarHostState
): Pair<GeneratedReportCsv?, () -> Unit> {
    val context = LocalContext.current
    val csvState by viewModel.csvExportState.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()
    val snackbarText = snackbarRes?.let { appString(it) }
    var pendingSaveCsv by remember { mutableStateOf<GeneratedReportCsv?>(null) }

    val createCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null && pendingSaveCsv != null) {
            viewModel.saveActiveCsvToUri(uri.toString())
        }
        pendingSaveCsv = null
    }

    LaunchedEffect(snackbarText) {
        if (snackbarText != null) {
            snackbarHostState.showSnackbar(snackbarText)
            viewModel.consumeSnackbar()
        }
    }

    val activeCsv = csvState.csv
    val triggerSave = {
        activeCsv?.let { csv ->
            pendingSaveCsv = csv
            createCsvLauncher.launch(csv.fileName)
        }
        Unit
    }
    return activeCsv to triggerSave
}

@Composable
fun FatSnfAnalysisReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val report by viewModel.fatSnfReport.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val (activeCsv, triggerSaveCsv) = rememberCsvExportHandlers(viewModel, snackbarHostState)

    ReportScaffold(
        title = appString(R.string.p15_rep_fat_snf),
        onBack = onBack,
        showPdfExport = true,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.FAT_SNF_ANALYSIS, onExportPdf) },
        showCsvExport = true,
        onExportCsv = { viewModel.exportReportCsv(ReportCategory.FAT_SNF_ANALYSIS) },
        snackbarHostState = snackbarHostState
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("fat_snf_report_screen"),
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = filter.milkTypeFilter == null,
                        onClick = { viewModel.selectMilkTypeFilter(null) },
                        label = { Text(appString(R.string.p11_filter_all)) },
                        modifier = Modifier.testTag("fat_snf_filter_all_milk")
                    )
                    FilterChip(
                        selected = filter.milkTypeFilter == MilkType.COW,
                        onClick = { viewModel.selectMilkTypeFilter(MilkType.COW) },
                        label = { Text(appString(R.string.milk_type_cow)) },
                        modifier = Modifier.testTag("fat_snf_filter_cow")
                    )
                    FilterChip(
                        selected = filter.milkTypeFilter == MilkType.BUFFALO,
                        onClick = { viewModel.selectMilkTypeFilter(MilkType.BUFFALO) },
                        label = { Text(appString(R.string.milk_type_buffalo)) },
                        modifier = Modifier.testTag("fat_snf_filter_buffalo")
                    )
                    FilterChip(
                        selected = filter.sessionFilter == CollectionSession.MORNING,
                        onClick = {
                            viewModel.selectSessionFilter(
                                if (filter.sessionFilter == CollectionSession.MORNING) null else CollectionSession.MORNING
                            )
                        },
                        label = { Text(appString(R.string.session_morning)) },
                        modifier = Modifier.testTag("fat_snf_filter_morning")
                    )
                    FilterChip(
                        selected = filter.sessionFilter == CollectionSession.EVENING,
                        onClick = {
                            viewModel.selectSessionFilter(
                                if (filter.sessionFilter == CollectionSession.EVENING) null else CollectionSession.EVENING
                            )
                        },
                        label = { Text(appString(R.string.session_evening)) },
                        modifier = Modifier.testTag("fat_snf_filter_evening")
                    )
                }
            }

            item {
                ReportExportActionBar(
                    onExportPdf = { viewModel.exportReportPdf(ReportCategory.FAT_SNF_ANALYSIS, onExportPdf) },
                    onExportCsv = { viewModel.exportReportCsv(ReportCategory.FAT_SNF_ANALYSIS) }
                )
            }

            if (activeCsv != null && activeCsv.reportCategory == ReportCategory.FAT_SNF_ANALYSIS) {
                item {
                    ReportCsvReadyCard(
                        csv = activeCsv,
                        onSaveToDevice = triggerSaveCsv,
                        onShareWhatsApp = {
                            if (WhatsAppShareHelper.shareCsv(context, activeCsv.file, activeCsv.fileName, preferWhatsApp = true)) {
                                viewModel.logCsvShare(ReportCategory.FAT_SNF_ANALYSIS, activeCsv)
                            }
                        }
                    )
                }
            }

            val data = report
            if (data == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                item {
                    ReportSectionCard(title = appString(R.string.p15_analytics_quality_metrics)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_avg_fat),
                                value = "${formatDec2(data.overallAvgFat)}%"
                            )
                            MetricTile(
                                label = appString(R.string.p7_avg_snf),
                                value = "${formatDec2(data.overallAvgSnf)}%"
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.label_total_liters),
                                value = formatLiters(data.totalLiters)
                            )
                            MetricTile(
                                label = appString(R.string.p7_collection_count),
                                value = data.totalRecords.toString()
                            )
                        }
                        Text(
                            text = appString(R.string.p15_label_range_fat, data.minFat, data.maxFat),
                            style = MaterialTheme.typography.bodySmall,
                            color = OmkarColors.NavyInk
                        )
                        Text(
                            text = appString(R.string.p15_label_range_snf, data.minSnf, data.maxSnf),
                            style = MaterialTheme.typography.bodySmall,
                            color = OmkarColors.NavyMuted
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.card_cow_milk),
                                value = "${formatDec2(data.cowAvgFat)} / ${formatDec2(data.cowAvgSnf)}",
                                accent = OmkarColors.CowAccent,
                                bgColor = OmkarColors.CowCardBg
                            )
                            MetricTile(
                                label = appString(R.string.card_buffalo_milk),
                                value = "${formatDec2(data.buffaloAvgFat)} / ${formatDec2(data.buffaloAvgSnf)}",
                                accent = OmkarColors.BuffaloAccent,
                                bgColor = OmkarColors.BuffaloCardBg
                            )
                        }
                    }
                }

                item {
                    TrendBarChartCard(
                        title = appString(R.string.p15_analytics_daily_trend),
                        points = data.dailyTrend.map { ChartBarPoint(it.label, it.totalLiters) },
                        unitSuffix = "L"
                    )
                }

                if (data.customerRows.isEmpty()) {
                    item { ReportEmptyCard() }
                } else {
                    items(data.customerRows, key = { it.customerId }) { row ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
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
                                        text = "${row.customerCode} • ${row.customerName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = formatLiters(row.totalLiters),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.TealPrimary
                                    )
                                }
                                Text(
                                    text = appString(R.string.p15_label_avg_fat_snf, row.avgFat, row.avgSnf),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmkarColors.NavyInk
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${formatDec2(row.minFat)}-${formatDec2(row.maxFat)}% / ${formatDec2(row.minSnf)}-${formatDec2(row.maxSnf)}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = formatMoney(row.confirmedAmount),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = OmkarColors.SuccessGreen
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
fun FeedSalesStockReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val report by viewModel.feedSalesStockReport.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val (activeCsv, triggerSaveCsv) = rememberCsvExportHandlers(viewModel, snackbarHostState)

    ReportScaffold(
        title = appString(R.string.p15_rep_feed_sales_stock),
        onBack = onBack,
        showPdfExport = true,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.ANIMAL_FEED_SALES_STOCK, onExportPdf) },
        showCsvExport = true,
        onExportCsv = { viewModel.exportReportCsv(ReportCategory.ANIMAL_FEED_SALES_STOCK) },
        snackbarHostState = snackbarHostState
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("feed_sales_stock_report_screen"),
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
                ReportExportActionBar(
                    onExportPdf = { viewModel.exportReportPdf(ReportCategory.ANIMAL_FEED_SALES_STOCK, onExportPdf) },
                    onExportCsv = { viewModel.exportReportCsv(ReportCategory.ANIMAL_FEED_SALES_STOCK) }
                )
            }

            if (activeCsv != null && activeCsv.reportCategory == ReportCategory.ANIMAL_FEED_SALES_STOCK) {
                item {
                    ReportCsvReadyCard(
                        csv = activeCsv,
                        onSaveToDevice = triggerSaveCsv,
                        onShareWhatsApp = {
                            if (WhatsAppShareHelper.shareCsv(context, activeCsv.file, activeCsv.fileName, preferWhatsApp = true)) {
                                viewModel.logCsvShare(ReportCategory.ANIMAL_FEED_SALES_STOCK, activeCsv)
                            }
                        }
                    )
                }
            }

            val data = report
            if (data == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                item {
                    ReportSectionCard(title = appString(R.string.p15_analytics_feed_summary)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p13_kpi_month_sales),
                                value = formatMoney(data.totalSalesAmountInRange),
                                accent = OmkarColors.TealPrimary,
                                bgColor = OmkarColors.MintSurface
                            )
                            MetricTile(
                                label = appString(R.string.p13_kpi_inventory_value),
                                value = formatMoney(data.totalInventoryValue)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p13_kpi_cust_due),
                                value = formatMoney(data.totalCustomerOutstanding),
                                accent = OmkarColors.ErrorRed,
                                bgColor = OmkarColors.ErrorBg
                            )
                            MetricTile(
                                label = appString(R.string.p15_label_low_stock_products),
                                value = data.lowStockProductsCount.toString(),
                                accent = if (data.lowStockProductsCount > 0) OmkarColors.WarningAmber else OmkarColors.SuccessGreen,
                                bgColor = if (data.lowStockProductsCount > 0) OmkarColors.WarningBg else OmkarColors.SuccessBg
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p15_status_paid),
                                value = formatMoney(data.totalPaidAtSaleInRange),
                                accent = OmkarColors.SuccessGreen,
                                bgColor = OmkarColors.SuccessBg
                            )
                            MetricTile(
                                label = appString(R.string.p13_cust_feed_bill_deducted),
                                value = formatMoney(data.totalBillDeductedInRange)
                            )
                        }
                    }
                }

                if (data.productRows.isEmpty()) {
                    item { ReportEmptyCard() }
                } else {
                    items(data.productRows, key = { it.productId }) { p ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (p.isLowStock) OmkarColors.WarningBg else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (p.isLowStock) OmkarColors.WarningAmber.copy(alpha = 0.5f)
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                            ),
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
                                        text = "${p.productCode} • ${p.productName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (p.isLowStock) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = appString(R.string.p15_label_low_stock_products),
                                            tint = OmkarColors.WarningAmber,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${formatDec2(p.stockQuantity)} ${p.unitLabel}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OmkarColors.NavyMuted
                                    )
                                    Text(
                                        text = formatMoney(p.soldAmountInRange),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.TealPrimary
                                    )
                                }
                                Text(
                                    text = "${p.categoryName} • ${formatDec2(p.soldQuantityInRange)} ${p.unitLabel}",
                                    style = MaterialTheme.typography.labelSmall,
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
fun FeedCustomerLedgerReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val report by viewModel.feedCustomerLedgerReport.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val (activeCsv, triggerSaveCsv) = rememberCsvExportHandlers(viewModel, snackbarHostState)

    ReportScaffold(
        title = appString(R.string.p15_rep_feed_ledger),
        onBack = onBack,
        showPdfExport = true,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER, onExportPdf) },
        showCsvExport = true,
        onExportCsv = { viewModel.exportReportCsv(ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER) },
        snackbarHostState = snackbarHostState
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("feed_customer_ledger_report_screen"),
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
                ReportExportActionBar(
                    onExportPdf = { viewModel.exportReportPdf(ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER, onExportPdf) },
                    onExportCsv = { viewModel.exportReportCsv(ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER) }
                )
            }

            if (activeCsv != null && activeCsv.reportCategory == ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER) {
                item {
                    ReportCsvReadyCard(
                        csv = activeCsv,
                        onSaveToDevice = triggerSaveCsv,
                        onShareWhatsApp = {
                            if (WhatsAppShareHelper.shareCsv(context, activeCsv.file, activeCsv.fileName, preferWhatsApp = true)) {
                                viewModel.logCsvShare(ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER, activeCsv)
                            }
                        }
                    )
                }
            }

            val data = report
            if (data == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                item {
                    ReportSectionCard(title = appString(R.string.p15_rep_feed_ledger)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p13_kpi_month_sales),
                                value = formatMoney(data.totalSalesAmount)
                            )
                            MetricTile(
                                label = appString(R.string.p15_status_paid),
                                value = formatMoney(data.totalDirectPaid),
                                accent = OmkarColors.SuccessGreen,
                                bgColor = OmkarColors.SuccessBg
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p13_cust_feed_bill_deducted),
                                value = formatMoney(data.totalBillDeducted)
                            )
                            MetricTile(
                                label = appString(R.string.p15_status_unpaid_pending),
                                value = formatMoney(data.totalOutstandingDue),
                                accent = OmkarColors.ErrorRed,
                                bgColor = OmkarColors.ErrorBg
                            )
                        }
                    }
                }

                if (data.rows.isEmpty()) {
                    item { ReportEmptyCard() }
                } else {
                    items(data.rows, key = { it.customerId }) { row ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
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
                                        text = "${row.customerCode} • ${row.customerName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = formatMoney(row.feedOutstandingDue),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (row.feedOutstandingDue > BigDecimal.ZERO) OmkarColors.ErrorRed else OmkarColors.SuccessGreen
                                    )
                                }
                                Text(
                                    text = "${row.mobileNumber} • ${row.ordersCount} ${appString(R.string.p7_collection_count)} • ${row.lastOrderDate?.let { DateTimeFormatterUtil.formatIndianDate(it) } ?: "-"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${formatMoney(row.totalFeedPurchased)} | ${appString(R.string.p15_status_paid)}: ${formatMoney(row.totalFeedPaidDirect)} | ${appString(R.string.p13_cust_feed_bill_deducted)}: ${formatMoney(row.totalFeedBillDeducted)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OmkarColors.NavyInk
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
fun DairyPerformanceReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val report by viewModel.dairyPerformanceReport.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val (activeCsv, triggerSaveCsv) = rememberCsvExportHandlers(viewModel, snackbarHostState)

    ReportScaffold(
        title = appString(R.string.p15_rep_dairy_performance),
        onBack = onBack,
        showPdfExport = true,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.DAIRY_PERFORMANCE, onExportPdf) },
        showCsvExport = true,
        onExportCsv = { viewModel.exportReportCsv(ReportCategory.DAIRY_PERFORMANCE) },
        snackbarHostState = snackbarHostState
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("dairy_performance_report_screen"),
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
                ReportExportActionBar(
                    onExportPdf = { viewModel.exportReportPdf(ReportCategory.DAIRY_PERFORMANCE, onExportPdf) },
                    onExportCsv = { viewModel.exportReportCsv(ReportCategory.DAIRY_PERFORMANCE) }
                )
            }

            if (activeCsv != null && activeCsv.reportCategory == ReportCategory.DAIRY_PERFORMANCE) {
                item {
                    ReportCsvReadyCard(
                        csv = activeCsv,
                        onSaveToDevice = triggerSaveCsv,
                        onShareWhatsApp = {
                            if (WhatsAppShareHelper.shareCsv(context, activeCsv.file, activeCsv.fileName, preferWhatsApp = true)) {
                                viewModel.logCsvShare(ReportCategory.DAIRY_PERFORMANCE, activeCsv)
                            }
                        }
                    )
                }
            }

            val data = report
            if (data == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                item {
                    ReportSectionCard(title = appString(R.string.p15_analytics_dairy_perf)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p11_stat_total_dairies),
                                value = data.totalDairies.toString()
                            )
                            MetricTile(
                                label = appString(R.string.label_total_liters),
                                value = formatLiters(data.totalLiters)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p14_dash_income),
                                value = formatMoney(data.totalIncome),
                                accent = OmkarColors.SuccessGreen,
                                bgColor = OmkarColors.SuccessBg
                            )
                            MetricTile(
                                label = appString(R.string.p14_dash_expenses),
                                value = formatMoney(data.totalExpenses),
                                accent = OmkarColors.ErrorRed,
                                bgColor = OmkarColors.ErrorBg
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p14_dash_net_pl),
                                value = formatMoney(data.totalNetProfitOrLoss),
                                accent = if (data.totalNetProfitOrLoss >= BigDecimal.ZERO) OmkarColors.TealDark else OmkarColors.ErrorRed,
                                bgColor = if (data.totalNetProfitOrLoss >= BigDecimal.ZERO) OmkarColors.MintSurface else OmkarColors.WarningBg
                            )
                        }
                    }
                }

                if (data.rows.isEmpty()) {
                    item { ReportEmptyCard() }
                } else {
                    items(data.rows, key = { "${it.dairyId}_${it.ownerId}" }) { row ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${row.dairyCode} • ${row.dairyName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = formatMoney(row.netProfitOrLoss),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (row.netProfitOrLoss >= BigDecimal.ZERO) OmkarColors.SuccessGreen else OmkarColors.ErrorRed
                                    )
                                }
                                Text(
                                    text = "${row.ownerName} • ${row.customerCount} ${appString(R.string.p9_mod_customer)} • ${formatLiters(row.totalLiters)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${appString(R.string.p14_dash_income)}: ${formatMoney(row.totalIncome)} | ${appString(R.string.p14_dash_expenses)}: ${formatMoney(row.totalExpenses)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OmkarColors.NavyInk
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
fun PeriodComparisonReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val language by viewModel.activeLanguage.collectAsStateWithLifecycle()
    val report by viewModel.periodComparisonReport.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val (activeCsv, triggerSaveCsv) = rememberCsvExportHandlers(viewModel, snackbarHostState)

    ReportScaffold(
        title = appString(R.string.p15_rep_period_comparison),
        onBack = onBack,
        showPdfExport = true,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.MONTHLY_YEARLY_COMPARISON, onExportPdf) },
        showCsvExport = true,
        onExportCsv = { viewModel.exportReportCsv(ReportCategory.MONTHLY_YEARLY_COMPARISON) },
        snackbarHostState = snackbarHostState
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("period_comparison_report_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                MonthYearSelectorBar(
                    month = filter.selectedMonth,
                    year = filter.selectedYear,
                    language = language,
                    onSelectMonthYear = viewModel::selectMonthYear,
                    showMonthSelector = true
                )
            }

            item {
                ReportExportActionBar(
                    onExportPdf = { viewModel.exportReportPdf(ReportCategory.MONTHLY_YEARLY_COMPARISON, onExportPdf) },
                    onExportCsv = { viewModel.exportReportCsv(ReportCategory.MONTHLY_YEARLY_COMPARISON) }
                )
            }

            if (activeCsv != null && activeCsv.reportCategory == ReportCategory.MONTHLY_YEARLY_COMPARISON) {
                item {
                    ReportCsvReadyCard(
                        csv = activeCsv,
                        onSaveToDevice = triggerSaveCsv,
                        onShareWhatsApp = {
                            if (WhatsAppShareHelper.shareCsv(context, activeCsv.file, activeCsv.fileName, preferWhatsApp = true)) {
                                viewModel.logCsvShare(ReportCategory.MONTHLY_YEARLY_COMPARISON, activeCsv)
                            }
                        }
                    )
                }
            }

            val data = report
            if (data == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                item {
                    ReportSectionCard(title = appString(R.string.p15_analytics_comparison)) {
                        Text(
                            text = appString(
                                R.string.p15_label_mom_change,
                                formatPctDelta(data.momLitersDeltaPct),
                                formatPctDelta(data.yoyLitersDeltaPct)
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.TealPrimary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = "${appString(R.string.p14_dash_income)} (MoM)",
                                value = formatPctDelta(data.momIncomeDeltaPct)
                            )
                            MetricTile(
                                label = "${appString(R.string.p14_dash_income)} (YoY)",
                                value = formatPctDelta(data.yoyIncomeDeltaPct)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = "${appString(R.string.p14_dash_net_pl)} (MoM)",
                                value = formatPctDelta(data.momProfitDeltaPct)
                            )
                            MetricTile(
                                label = "${appString(R.string.p14_dash_net_pl)} (YoY)",
                                value = formatPctDelta(data.yoyProfitDeltaPct)
                            )
                        }
                    }
                }

                item {
                    PeriodBlockCard(data.currentMonth)
                }
                item {
                    PeriodBlockCard(data.previousMonth)
                }
                item {
                    PeriodBlockCard(data.currentYear)
                }
                item {
                    PeriodBlockCard(data.previousYear)
                }

                item {
                    TrendBarChartCard(
                        title = appString(R.string.p7_cat_yearly),
                        points = data.monthlyComparisons.map { ChartBarPoint(it.monthKey.takeLast(2), it.totalLiters) },
                        unitSuffix = "L"
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun PeriodBlockCard(metrics: PeriodComparisonMetrics) {
    ReportSectionCard(title = metrics.periodLabel) {
        Text(
            text = "${DateTimeFormatterUtil.formatIndianDate(metrics.startDate)} — ${DateTimeFormatterUtil.formatIndianDate(metrics.endDate)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile(
                label = appString(R.string.label_total_liters),
                value = formatLiters(metrics.totalLiters)
            )
            MetricTile(
                label = appString(R.string.p7_avg_fat),
                value = "${formatDec2(metrics.avgFat)}% / ${formatDec2(metrics.avgSnf)}%"
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile(
                label = appString(R.string.p14_dash_income),
                value = formatMoney(metrics.totalIncome),
                accent = OmkarColors.SuccessGreen,
                bgColor = OmkarColors.SuccessBg
            )
            MetricTile(
                label = appString(R.string.p14_dash_expenses),
                value = formatMoney(metrics.totalExpenses),
                accent = OmkarColors.ErrorRed,
                bgColor = OmkarColors.ErrorBg
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile(
                label = appString(R.string.p14_dash_net_pl),
                value = formatMoney(metrics.netProfitOrLoss),
                accent = if (metrics.netProfitOrLoss >= BigDecimal.ZERO) OmkarColors.TealDark else OmkarColors.ErrorRed,
                bgColor = if (metrics.netProfitOrLoss >= BigDecimal.ZERO) OmkarColors.MintSurface else OmkarColors.WarningBg
            )
        }
    }
}

internal fun formatPctDelta(pct: Double): String {
    val sign = if (pct > 0.0) "+" else ""
    return String.format(Locale.US, "%s%.1f%%", sign, pct)
}
