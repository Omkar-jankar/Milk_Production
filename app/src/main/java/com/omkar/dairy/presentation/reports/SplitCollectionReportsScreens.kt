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
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors

@Composable
fun MilkTypeReportScreen(
    viewModel: ReportViewModel,
    milkType: MilkType,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val language by viewModel.activeLanguage.collectAsStateWithLifecycle()
    val report by (if (milkType == MilkType.COW) viewModel.cowMilkReport else viewModel.buffaloMilkReport)
        .collectAsStateWithLifecycle()

    val isCow = milkType == MilkType.COW
    val category = if (isCow) ReportCategory.COW_MILK else ReportCategory.BUFFALO_MILK
    val accent = if (isCow) OmkarColors.CowAccent else OmkarColors.BuffaloAccent
    val bgTint = if (isCow) OmkarColors.CowCardBg else OmkarColors.BuffaloCardBg
    val title = appString(if (isCow) R.string.p7_cat_cow else R.string.p7_cat_buffalo)

    ReportScaffold(
        title = title,
        onBack = onBack,
        onExportPdf = { viewModel.exportReportPdf(category, onExportPdf) }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(if (isCow) "cow_report_screen" else "buffalo_report_screen"),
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
                    ReportSectionCard(title = title) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.label_total_liters),
                                value = formatLiters(data.totalLiters),
                                accent = accent,
                                bgColor = bgTint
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
                                label = appString(R.string.p7_avg_fat),
                                value = formatDec2(data.avgFat)
                            )
                            MetricTile(
                                label = appString(R.string.p7_avg_snf),
                                value = formatDec2(data.avgSnf)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_collection_count),
                                value = data.collectionCount.toString()
                            )
                            MetricTile(
                                label = appString(R.string.p7_pending_records_count),
                                value = data.pendingRateCount.toString(),
                                accent = OmkarColors.WarningAmber,
                                bgColor = OmkarColors.WarningBg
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
                    TwoSeriesComparisonChart(
                        title = appString(R.string.p7_chart_morning_vs_evening),
                        firstLabel = appString(R.string.metric_morning),
                        firstValue = data.morningLiters,
                        firstColor = accent,
                        secondLabel = appString(R.string.metric_evening),
                        secondValue = data.eveningLiters,
                        secondColor = OmkarColors.NavyInk
                    )
                }

                item {
                    TrendBarChartCard(
                        title = appString(R.string.p7_chart_daily_trend),
                        points = data.dailyComparisons.map {
                            ChartBarPoint(label = it.label, value = it.totalLiters)
                        },
                        barColor = accent
                    )
                }

                if (data.monthlyComparisons.isNotEmpty()) {
                    val isMarathi = language == AppLanguage.MARATHI
                    item {
                        ReportSectionCard(title = appString(R.string.p7_section_month_wise)) {
                            data.monthlyComparisons.forEach { m ->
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
                                        Text(
                                            text = "${monthName(m.month, isMarathi)} ${m.year}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${formatLiters(m.totalLiters)} • ${formatMoney(m.confirmedAmount)}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = accent
                                        )
                                    }
                                }
                            }
                        }
                    }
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
                    items(data.collections, key = { it.collectionId }) { col ->
                        ReportCollectionRecordCard(collection = col)
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
fun SessionReportScreen(
    viewModel: ReportViewModel,
    session: CollectionSession,
    onBack: () -> Unit,
    onExportPdf: () -> Unit
) {
    val filter by viewModel.filterState.collectAsStateWithLifecycle()
    val dateErrorRes by viewModel.dateErrorRes.collectAsStateWithLifecycle()
    val report by (if (session == CollectionSession.MORNING) viewModel.morningReport else viewModel.eveningReport)
        .collectAsStateWithLifecycle()

    val isMorning = session == CollectionSession.MORNING
    val category = if (isMorning) ReportCategory.MORNING_COLLECTION else ReportCategory.EVENING_COLLECTION
    val title = appString(if (isMorning) R.string.p7_cat_morning else R.string.p7_cat_evening)

    ReportScaffold(
        title = title,
        onBack = onBack,
        onExportPdf = { viewModel.exportReportPdf(category, onExportPdf) }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(if (isMorning) "morning_report_screen" else "evening_report_screen"),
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
                    ReportSectionCard(title = title) {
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
                                label = appString(R.string.p7_avg_fat),
                                value = formatDec2(data.avgFat)
                            )
                            MetricTile(
                                label = appString(R.string.p7_avg_snf),
                                value = formatDec2(data.avgSnf)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile(
                                label = appString(R.string.p7_collection_count),
                                value = data.collectionCount.toString()
                            )
                            MetricTile(
                                label = appString(R.string.p7_pending_records_count),
                                value = data.pendingRateCount.toString(),
                                accent = OmkarColors.WarningAmber,
                                bgColor = OmkarColors.WarningBg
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
                    TrendBarChartCard(
                        title = appString(R.string.p7_chart_daily_trend),
                        points = data.dailyComparisons.map {
                            ChartBarPoint(label = it.label, value = it.totalLiters)
                        }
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
                    items(data.collections, key = { it.collectionId }) { col ->
                        ReportCollectionRecordCard(collection = col)
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}
