package com.omkar.dairy.presentation.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkSessionBreakdown
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@Composable
fun DailyReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    val dailyFilter by viewModel.dailyFilterDates.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val report by viewModel.dailyReport.collectAsStateWithLifecycle()

    ReportScaffold(
        title = appString(R.string.p7_cat_daily),
        onBack = onBack,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.DAILY, onExportPdf) }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("daily_report_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ReportDateFilterCard(
                    activePreset = dailyFilter.first,
                    startDate = dailyFilter.second.first,
                    endDate = dailyFilter.second.second,
                    dateErrorRes = dateErrorRes,
                    onSelectPreset = viewModel::selectDailyPreset,
                    onApplyCustomRange = viewModel::applyDailyCustomRange
                )
            }

            val data = report
            if (data == null) {
                item {
                    CircularProgressIndicator(modifier = Modifier.padding(24.dp))
                }
            } else {
                item {
                    ReportSectionCard(title = appString(R.string.p7_cat_daily)) {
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
                                label = appString(R.string.label_total_liters),
                                value = formatLiters(data.totalLiters)
                            )
                            MetricTile(
                                label = appString(R.string.p7_confirmed_amount),
                                value = formatMoney(data.confirmedMilkAmount),
                                accent = OmkarColors.SuccessGreen,
                                bgColor = OmkarColors.SuccessBg
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_avg_fat),
                                value = formatDec2(data.avgFat)
                            )
                            MetricTile(
                                label = appString(R.string.p7_avg_snf),
                                value = formatDec2(data.avgSnf)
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

                item {
                    ReportSectionCard(title = appString(R.string.section_today_collection)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuadrantBreakdownTile(
                                title = appString(R.string.p7_cow_morning),
                                breakdown = data.cowMorning,
                                modifier = Modifier.weight(1f)
                            )
                            QuadrantBreakdownTile(
                                title = appString(R.string.p7_cow_evening),
                                breakdown = data.cowEvening,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuadrantBreakdownTile(
                                title = appString(R.string.p7_buffalo_morning),
                                breakdown = data.buffaloMorning,
                                modifier = Modifier.weight(1f)
                            )
                            QuadrantBreakdownTile(
                                title = appString(R.string.p7_buffalo_evening),
                                breakdown = data.buffaloEvening,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                item {
                    TrendBarChartCard(
                        title = appString(R.string.p7_chart_daily_trend),
                        points = data.dailyTrend.map {
                            ChartBarPoint(label = it.label, value = it.totalLiters)
                        },
                        unitSuffix = "L"
                    )
                }

                item {
                    TwoSeriesComparisonChart(
                        title = appString(R.string.p7_chart_cow_vs_buffalo),
                        firstLabel = appString(R.string.card_cow_milk),
                        firstValue = data.cowLiters,
                        firstColor = OmkarColors.CowAccent,
                        secondLabel = appString(R.string.card_buffalo_milk),
                        secondValue = data.buffaloLiters,
                        secondColor = OmkarColors.BuffaloAccent
                    )
                }

                item {
                    TwoSeriesComparisonChart(
                        title = appString(R.string.p7_chart_morning_vs_evening),
                        firstLabel = appString(R.string.metric_morning),
                        firstValue = data.morningLiters,
                        firstColor = OmkarColors.TealPrimary,
                        secondLabel = appString(R.string.metric_evening),
                        secondValue = data.eveningLiters,
                        secondColor = OmkarColors.NavyInk
                    )
                }

                if (data.collections.isEmpty()) {
                    item { ReportEmptyCard() }
                } else {
                    item {
                        Text(
                            text = "${appString(R.string.p7_section_collection_details)} (${data.collections.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(data.collections, key = { it.collectionId }) { item ->
                        ReportCollectionRecordCard(collection = item)
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
fun MonthlyReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val language by viewModel.activeLanguage.collectAsStateWithLifecycle()
    val report by viewModel.monthlyReport.collectAsStateWithLifecycle()

    ReportScaffold(
        title = appString(R.string.p7_cat_monthly),
        onBack = onBack,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.MONTHLY, onExportPdf) }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("monthly_report_screen"),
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

            val data = report
            if (data == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                item {
                    ReportSectionCard(
                        title = "${monthName(data.month, language == AppLanguage.MARATHI)} ${data.year}"
                    ) {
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
                                label = appString(R.string.label_total_liters),
                                value = formatLiters(data.totalLiters)
                            )
                            MetricTile(
                                label = appString(R.string.p7_confirmed_amount),
                                value = formatMoney(data.confirmedMilkAmount),
                                accent = OmkarColors.SuccessGreen,
                                bgColor = OmkarColors.SuccessBg
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_payments_received),
                                value = formatMoney(data.paymentsReceived)
                            )
                            MetricTile(
                                label = appString(R.string.p7_advance_given),
                                value = formatMoney(data.advanceReceived),
                                accent = OmkarColors.WarningAmber,
                                bgColor = OmkarColors.WarningBg
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_milk_payable_balance),
                                value = formatMoney(data.totalOutstandingPayable),
                                accent = OmkarColors.NavyInk,
                                bgColor = OmkarColors.MintSurface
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

                item {
                    TrendBarChartCard(
                        title = appString(R.string.p7_chart_monthly_trend),
                        points = data.dayWiseSummaries.map {
                            ChartBarPoint(label = it.label, value = it.totalLiters)
                        },
                        unitSuffix = "L"
                    )
                }

                item {
                    TwoSeriesComparisonChart(
                        title = appString(R.string.p7_chart_cow_vs_buffalo),
                        firstLabel = appString(R.string.card_cow_milk),
                        firstValue = data.cowLiters,
                        firstColor = OmkarColors.CowAccent,
                        secondLabel = appString(R.string.card_buffalo_milk),
                        secondValue = data.buffaloLiters,
                        secondColor = OmkarColors.BuffaloAccent
                    )
                }

                if (data.dayWiseSummaries.isEmpty()) {
                    item { ReportEmptyCard() }
                } else {
                    item {
                        Text(
                            text = appString(R.string.p7_section_day_wise),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(data.dayWiseSummaries, key = { it.dateIso }) { day ->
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
                                Column {
                                    Text(
                                        text = DateTimeFormatterUtil.formatIndianDate(day.dateIso),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${appString(R.string.card_cow_milk)}: ${formatLiters(day.cowLiters)} | ${appString(R.string.card_buffalo_milk)}: ${formatLiters(day.buffaloLiters)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = formatLiters(day.totalLiters),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = formatMoney(day.confirmedAmount),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = OmkarColors.NavyInk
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
fun YearlyReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val language by viewModel.activeLanguage.collectAsStateWithLifecycle()
    val report by viewModel.yearlyReport.collectAsStateWithLifecycle()

    ReportScaffold(
        title = appString(R.string.p7_cat_yearly),
        onBack = onBack,
        onExportPdf = { viewModel.exportReportPdf(ReportCategory.YEARLY, onExportPdf) }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("yearly_report_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                MonthYearSelectorBar(
                    month = filter.selectedMonth,
                    year = filter.selectedYear,
                    language = language,
                    onSelectMonthYear = { _, y -> viewModel.selectYear(y) },
                    showMonthSelector = false
                )
            }

            val data = report
            if (data == null) {
                item { CircularProgressIndicator(modifier = Modifier.padding(24.dp)) }
            } else {
                val isMarathi = language == AppLanguage.MARATHI
                item {
                    ReportSectionCard(title = "${appString(R.string.p7_cat_yearly)} - ${data.year}") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.label_total_liters),
                                value = formatLiters(data.totalLiters)
                            )
                            MetricTile(
                                label = appString(R.string.p7_confirmed_amount),
                                value = formatMoney(data.confirmedMilkAmount),
                                accent = OmkarColors.SuccessGreen,
                                bgColor = OmkarColors.SuccessBg
                            )
                        }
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
                                label = appString(R.string.p7_payments_received),
                                value = formatMoney(data.totalPayments)
                            )
                            MetricTile(
                                label = appString(R.string.p7_milk_payable_balance),
                                value = formatMoney(data.totalOutstandingPayable),
                                accent = OmkarColors.NavyInk,
                                bgColor = OmkarColors.MintSurface
                            )
                        }
                    }
                }

                item {
                    TrendBarChartCard(
                        title = appString(R.string.p7_chart_monthly_trend),
                        points = data.monthWiseComparisons.map {
                            ChartBarPoint(
                                label = monthName(it.month, isMarathi).take(3),
                                value = it.totalLiters
                            )
                        },
                        unitSuffix = "L"
                    )
                }

                item {
                    TrendBarChartCard(
                        title = appString(R.string.p7_chart_monthly_amount),
                        points = data.monthWiseComparisons.map {
                            ChartBarPoint(
                                label = monthName(it.month, isMarathi).take(3),
                                value = it.confirmedAmount.toDouble()
                            )
                        },
                        unitSuffix = "₹",
                        barColor = OmkarColors.NavyInk,
                        lineColor = OmkarColors.TealPrimary
                    )
                }

                item {
                    Text(
                        text = appString(R.string.p7_section_month_wise),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                items(data.monthWiseComparisons, key = { it.monthKey }) { m ->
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
                                    text = "${monthName(m.month, isMarathi)} ${m.year}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                                Text(
                                    text = "${formatLiters(m.totalLiters)} • ${formatMoney(m.confirmedAmount)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = "${appString(R.string.card_cow_milk)}: ${formatLiters(m.cowLiters)} | ${appString(R.string.card_buffalo_milk)}: ${formatLiters(m.buffaloLiters)} | ${appString(R.string.p7_payments_received)}: ${formatMoney(m.paymentsAmount)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun QuadrantBreakdownTile(
    title: String,
    breakdown: MilkSessionBreakdown,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OmkarColors.MintSoftBackground,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = OmkarColors.NavyInk
            )
            Text(
                text = formatLiters(breakdown.liters),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "${formatMoney(breakdown.confirmedAmount)} (${breakdown.recordCount})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ReportCollectionRecordCard(collection: MilkCollection) {
    val milkLabel = if (collection.milkType == MilkType.COW) {
        appString(R.string.milk_type_cow)
    } else {
        appString(R.string.milk_type_buffalo)
    }
    val sessionLabel = if (collection.session == CollectionSession.MORNING) {
        appString(R.string.session_morning)
    } else {
        appString(R.string.session_evening)
    }
    val amountText = if (collection.rateStatus == RateStatus.PENDING || collection.totalAmount == null) {
        appString(R.string.rate_status_pending)
    } else {
        formatMoney(collection.totalAmount)
    }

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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${collection.customerNameSnapshot} (${collection.customerCodeSnapshot})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.NavyInk,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = amountText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (collection.rateStatus == RateStatus.PENDING) OmkarColors.WarningAmber else MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = "${DateTimeFormatterUtil.formatIndianDate(collection.collectionDate)} • $milkLabel • $sessionLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val rateStr = collection.ratePerLiter?.let { formatMoney(it) } ?: appString(R.string.rate_status_pending)
            Text(
                text = "${formatLiters(collection.liters)} | Fat: ${formatDec2(collection.fat)} | SNF: ${formatDec2(collection.snf)} | Rate: $rateStr",
                style = MaterialTheme.typography.labelMedium,
                color = OmkarColors.NavyInk
            )
        }
    }
}
