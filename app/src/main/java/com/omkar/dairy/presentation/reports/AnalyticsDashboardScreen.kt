package com.omkar.dairy.presentation.reports

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.omkar.dairy.domain.model.PaymentStatusFilter
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.domain.model.ReportDateFilterState
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import java.math.BigDecimal

@Composable
fun AnalyticsDashboardScreen(
    viewModel: AnalyticsViewModel,
    onBack: () -> Unit,
    onOpenCategoryPdf: (ReportCategory, ReportDateFilterState) -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val data by viewModel.dashboardData.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()
    val lastCsv by viewModel.lastCsv.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showDairyPicker by remember { mutableStateOf(false) }
    var pendingSaveCsv by remember { mutableStateOf<GeneratedReportCsv?>(null) }

    val createCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null && pendingSaveCsv != null) {
            viewModel.saveLastCsvToUri(uri.toString())
        }
        pendingSaveCsv = null
    }

    LaunchedEffect(Unit) {
        viewModel.verifyAccessOrAudit()
    }

    val snackbarText = snackbarRes?.let { appString(it) }
    LaunchedEffect(snackbarText) {
        if (snackbarText != null) {
            snackbarHostState.showSnackbar(snackbarText)
            viewModel.consumeSnackbar()
        }
    }

    ReportScaffold(
        title = appString(R.string.p15_analytics_title),
        onBack = onBack,
        showPdfExport = data?.isAuthorized == true,
        onExportPdf = { onOpenCategoryPdf(ReportCategory.FAT_SNF_ANALYSIS, filter) },
        showCsvExport = data?.isAuthorized == true,
        onExportCsv = { viewModel.exportCsv(ReportCategory.FAT_SNF_ANALYSIS) },
        snackbarHostState = snackbarHostState
    ) {
        val currentData = data
        if (currentData == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            return@ReportScaffold
        }

        if (!currentData.isAuthorized) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = OmkarColors.ErrorBg,
                border = BorderStroke(1.dp, OmkarColors.ErrorRed.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .testTag("analytics_unauthorized_card")
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = appString(R.string.p15_security_unauthorized_title),
                        tint = OmkarColors.ErrorRed
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = appString(R.string.p15_security_unauthorized_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.ErrorRed
                        )
                        Text(
                            text = appString(R.string.p15_security_unauthorized_msg),
                            style = MaterialTheme.typography.bodySmall,
                            color = OmkarColors.NavyInk
                        )
                    }
                }
            }
            return@ReportScaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("analytics_dashboard_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ReportDateFilterCard(
                    activePreset = filter.preset,
                    startDate = filter.startDate,
                    endDate = filter.endDate,
                    dateErrorRes = dateErrorRes,
                    onSelectPreset = viewModel::selectPreset,
                    onApplyCustomRange = viewModel::applyCustomRange
                )
            }

            if (currentData.isAdminScope && currentData.availableDairies.isNotEmpty()) {
                item {
                    val selectedDairy = currentData.availableDairies.firstOrNull {
                        it.dairyId == filter.selectedDairyId
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(modifier = Modifier.padding(12.dp)) {
                            OutlinedButton(
                                onClick = { showDairyPicker = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("analytics_dairy_filter_button")
                            ) {
                                Text(
                                    text = selectedDairy?.let { "${it.dairyCode} • ${it.dairyName}" }
                                        ?: "${appString(R.string.p15_filter_dairy)}: ${appString(R.string.p11_filter_all)}",
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(
                                expanded = showDairyPicker,
                                onDismissRequest = { showDairyPicker = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(appString(R.string.p11_filter_all)) },
                                    onClick = {
                                        viewModel.selectDairy(null)
                                        showDairyPicker = false
                                    }
                                )
                                currentData.availableDairies.forEach { d ->
                                    DropdownMenuItem(
                                        text = { Text("${d.dairyCode} • ${d.dairyName}") },
                                        onClick = {
                                            viewModel.selectDairy(d.dairyId)
                                            showDairyPicker = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = filter.milkTypeFilter == null,
                            onClick = { viewModel.selectMilkType(null) },
                            label = { Text("${appString(R.string.p15_filter_milk_type)}: ${appString(R.string.p11_filter_all)}") },
                            modifier = Modifier.testTag("analytics_milk_all")
                        )
                        FilterChip(
                            selected = filter.milkTypeFilter == MilkType.COW,
                            onClick = { viewModel.selectMilkType(MilkType.COW) },
                            label = { Text(appString(R.string.milk_type_cow)) },
                            modifier = Modifier.testTag("analytics_milk_cow")
                        )
                        FilterChip(
                            selected = filter.milkTypeFilter == MilkType.BUFFALO,
                            onClick = { viewModel.selectMilkType(MilkType.BUFFALO) },
                            label = { Text(appString(R.string.milk_type_buffalo)) },
                            modifier = Modifier.testTag("analytics_milk_buffalo")
                        )
                        FilterChip(
                            selected = filter.sessionFilter == CollectionSession.MORNING,
                            onClick = {
                                viewModel.selectSession(
                                    if (filter.sessionFilter == CollectionSession.MORNING) null else CollectionSession.MORNING
                                )
                            },
                            label = { Text(appString(R.string.session_morning)) },
                            modifier = Modifier.testTag("analytics_session_morning")
                        )
                        FilterChip(
                            selected = filter.sessionFilter == CollectionSession.EVENING,
                            onClick = {
                                viewModel.selectSession(
                                    if (filter.sessionFilter == CollectionSession.EVENING) null else CollectionSession.EVENING
                                )
                            },
                            label = { Text(appString(R.string.session_evening)) },
                            modifier = Modifier.testTag("analytics_session_evening")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = filter.paymentStatusFilter == PaymentStatusFilter.ALL,
                            onClick = { viewModel.selectPaymentStatus(PaymentStatusFilter.ALL) },
                            label = { Text(appString(R.string.p11_filter_all)) },
                            modifier = Modifier.testTag("analytics_pay_all")
                        )
                        FilterChip(
                            selected = filter.paymentStatusFilter == PaymentStatusFilter.PAID,
                            onClick = { viewModel.selectPaymentStatus(PaymentStatusFilter.PAID) },
                            label = { Text(appString(R.string.p15_status_paid)) },
                            modifier = Modifier.testTag("analytics_pay_paid")
                        )
                        FilterChip(
                            selected = filter.paymentStatusFilter == PaymentStatusFilter.OUTSTANDING,
                            onClick = { viewModel.selectPaymentStatus(PaymentStatusFilter.OUTSTANDING) },
                            label = { Text(appString(R.string.p15_status_unpaid_pending)) },
                            modifier = Modifier.testTag("analytics_pay_outstanding")
                        )
                        FilterChip(
                            selected = filter.paymentStatusFilter == PaymentStatusFilter.ADVANCE,
                            onClick = { viewModel.selectPaymentStatus(PaymentStatusFilter.ADVANCE) },
                            label = { Text(appString(R.string.p15_status_advance)) },
                            modifier = Modifier.testTag("analytics_pay_advance")
                        )
                    }
                }
            }

            item {
                ReportExportActionBar(
                    onExportPdf = { onOpenCategoryPdf(ReportCategory.DAIRY_PERFORMANCE, filter) },
                    onExportCsv = { viewModel.exportCsv(ReportCategory.DAIRY_PERFORMANCE) }
                )
            }

            val exportedCsv = lastCsv
            if (exportedCsv != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = OmkarColors.MintSurface,
                        border = BorderStroke(1.dp, OmkarColors.TealPrimary.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = exportedCsv.fileName,
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyInk,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            OutlinedButton(
                                onClick = {
                                    pendingSaveCsv = exportedCsv
                                    createCsvLauncher.launch(exportedCsv.fileName)
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Button(
                                onClick = {
                                    WhatsAppShareHelper.shareCsv(context, exportedCsv.file, exportedCsv.fileName, preferWhatsApp = true)
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = appString(R.string.p15_action_share_whatsapp), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            item {
                TrendBarChartCard(
                    title = appString(R.string.p15_analytics_daily_trend),
                    points = currentData.dailyTrend.map { ChartBarPoint(it.label, it.totalLiters) },
                    unitSuffix = "L"
                )
            }

            item {
                TwoSeriesComparisonChart(
                    title = appString(R.string.p15_analytics_cow_buffalo),
                    firstLabel = appString(R.string.card_cow_milk),
                    firstValue = currentData.cowLiters,
                    firstColor = OmkarColors.CowAccent,
                    secondLabel = appString(R.string.card_buffalo_milk),
                    secondValue = currentData.buffaloLiters,
                    secondColor = OmkarColors.BuffaloAccent
                )
            }

            item {
                TwoSeriesComparisonChart(
                    title = appString(R.string.p15_analytics_morning_evening),
                    firstLabel = appString(R.string.metric_morning),
                    firstValue = currentData.morningLiters,
                    firstColor = OmkarColors.TealPrimary,
                    secondLabel = appString(R.string.metric_evening),
                    secondValue = currentData.eveningLiters,
                    secondColor = OmkarColors.NavyInk
                )
            }

            item {
                ReportSectionCard(title = appString(R.string.p15_analytics_quality_metrics)) {
                    Text(
                        text = appString(R.string.p15_label_avg_fat_snf, currentData.avgFat, currentData.avgSnf),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile(
                            label = appString(R.string.p7_avg_fat),
                            value = currentData.fatRangeLabel
                        )
                        MetricTile(
                            label = appString(R.string.p7_avg_snf),
                            value = currentData.snfRangeLabel
                        )
                    }
                }
            }

            item {
                ReportSectionCard(title = appString(R.string.p15_analytics_finance_pl)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile(
                            label = appString(R.string.p14_dash_income),
                            value = formatMoney(currentData.recognizedIncome),
                            accent = OmkarColors.SuccessGreen,
                            bgColor = OmkarColors.SuccessBg
                        )
                        MetricTile(
                            label = appString(R.string.p14_dash_expenses),
                            value = formatMoney(currentData.totalExpenses),
                            accent = OmkarColors.ErrorRed,
                            bgColor = OmkarColors.ErrorBg
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile(
                            label = appString(R.string.p14_dash_net_pl),
                            value = formatMoney(currentData.netProfitOrLoss),
                            accent = if (currentData.netProfitOrLoss >= BigDecimal.ZERO) OmkarColors.TealDark else OmkarColors.ErrorRed,
                            bgColor = if (currentData.netProfitOrLoss >= BigDecimal.ZERO) OmkarColors.MintSurface else OmkarColors.WarningBg
                        )
                        MetricTile(
                            label = appString(R.string.p15_label_salary_expenses),
                            value = formatMoney(currentData.salaryExpenses)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile(
                            label = appString(R.string.p15_status_unpaid_pending),
                            value = formatMoney(currentData.totalMilkPayableOutstanding)
                        )
                        MetricTile(
                            label = appString(R.string.p15_status_advance),
                            value = formatMoney(currentData.totalAdvanceOutstanding)
                        )
                    }
                }
            }

            item {
                ReportSectionCard(title = appString(R.string.p15_analytics_feed_summary)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile(
                            label = appString(R.string.p13_kpi_month_sales),
                            value = formatMoney(currentData.feedSalesInRange)
                        )
                        MetricTile(
                            label = appString(R.string.p13_kpi_cust_due),
                            value = formatMoney(currentData.feedOutstandingTotal),
                            accent = OmkarColors.ErrorRed,
                            bgColor = OmkarColors.ErrorBg
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile(
                            label = appString(R.string.p15_label_low_stock_products),
                            value = currentData.lowStockFeedCount.toString(),
                            accent = if (currentData.lowStockFeedCount > 0) OmkarColors.WarningAmber else OmkarColors.SuccessGreen,
                            bgColor = if (currentData.lowStockFeedCount > 0) OmkarColors.WarningBg else OmkarColors.SuccessBg
                        )
                    }
                }
            }

            item {
                ReportSectionCard(title = appString(R.string.p15_analytics_comparison)) {
                    Text(
                        text = appString(
                            R.string.p15_label_mom_change,
                            formatPctDelta(currentData.momLitersDeltaPct),
                            formatPctDelta(currentData.yoyLitersDeltaPct)
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.TealPrimary
                    )
                    Text(
                        text = "${appString(R.string.p14_dash_income)} MoM: ${formatPctDelta(currentData.momIncomeDeltaPct)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = OmkarColors.NavyInk
                    )
                }
            }

            if (currentData.dairyPerformanceRows.isNotEmpty()) {
                item {
                    ReportSectionCard(title = appString(R.string.p15_analytics_dairy_perf)) {
                        currentData.dairyPerformanceRows.forEach { d ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = OmkarColors.MintSoftBackground,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${d.dairyCode} • ${d.dairyName}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = OmkarColors.NavyInk
                                        )
                                        Text(
                                            text = "${formatLiters(d.totalLiters)} • ${d.customerCount} ${appString(R.string.p9_mod_customer)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = formatMoney(d.netProfitOrLoss),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (d.netProfitOrLoss >= BigDecimal.ZERO) OmkarColors.SuccessGreen else OmkarColors.ErrorRed
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (currentData.topCustomersByLiters.isNotEmpty()) {
                item {
                    ReportSectionCard(title = appString(R.string.p7_cat_customer)) {
                        currentData.topCustomersByLiters.forEach { cust ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${cust.customerCode} • ${cust.customerName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmkarColors.NavyInk,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${formatLiters(cust.totalLiters)} (${formatDec2(cust.avgFat)}%)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.TealPrimary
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
