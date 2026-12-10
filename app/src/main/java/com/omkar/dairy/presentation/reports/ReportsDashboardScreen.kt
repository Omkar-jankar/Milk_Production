package com.omkar.dairy.presentation.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Storefront

private data class ReportCategoryMeta(
    val category: ReportCategory,
    val titleRes: Int,
    val subtitleRes: Int,
    val icon: ImageVector,
    val accent: Color,
    val badgeBg: Color
)

@Composable
fun ReportsDashboardScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    onOpenCategory: (ReportCategory) -> Unit,
    onOpenFinanceReports: () -> Unit = {},
    onOpenAnalytics: () -> Unit = {}
) {
    val language by viewModel.activeLanguage.collectAsStateWithLifecycle()
    val audits by viewModel.recentAudits.collectAsStateWithLifecycle()

    val categories = listOf(
        ReportCategoryMeta(
            category = ReportCategory.DAILY,
            titleRes = R.string.p7_cat_daily,
            subtitleRes = R.string.p7_cat_daily_sub,
            icon = Icons.Rounded.CalendarToday,
            accent = OmkarColors.TealPrimary,
            badgeBg = OmkarColors.MintSurface
        ),
        ReportCategoryMeta(
            category = ReportCategory.MONTHLY,
            titleRes = R.string.p7_cat_monthly,
            subtitleRes = R.string.p7_cat_monthly_sub,
            icon = Icons.Rounded.CalendarMonth,
            accent = OmkarColors.TealPrimary,
            badgeBg = OmkarColors.MintSurface
        ),
        ReportCategoryMeta(
            category = ReportCategory.YEARLY,
            titleRes = R.string.p7_cat_yearly,
            subtitleRes = R.string.p7_cat_yearly_sub,
            icon = Icons.Rounded.DateRange,
            accent = OmkarColors.NavyInk,
            badgeBg = OmkarColors.MintSoftBackground
        ),
        ReportCategoryMeta(
            category = ReportCategory.CUSTOMER_WISE,
            titleRes = R.string.p7_cat_customer,
            subtitleRes = R.string.p7_cat_customer_sub,
            icon = Icons.Rounded.Groups,
            accent = OmkarColors.TealPrimary,
            badgeBg = OmkarColors.MintSurface
        ),
        ReportCategoryMeta(
            category = ReportCategory.COW_MILK,
            titleRes = R.string.p7_cat_cow,
            subtitleRes = R.string.p7_cat_cow_sub,
            icon = Icons.Rounded.WaterDrop,
            accent = OmkarColors.CowAccent,
            badgeBg = OmkarColors.CowCardBg
        ),
        ReportCategoryMeta(
            category = ReportCategory.BUFFALO_MILK,
            titleRes = R.string.p7_cat_buffalo,
            subtitleRes = R.string.p7_cat_buffalo_sub,
            icon = Icons.Rounded.WaterDrop,
            accent = OmkarColors.BuffaloAccent,
            badgeBg = OmkarColors.BuffaloCardBg
        ),
        ReportCategoryMeta(
            category = ReportCategory.MORNING_COLLECTION,
            titleRes = R.string.p7_cat_morning,
            subtitleRes = R.string.p7_cat_morning_sub,
            icon = Icons.Rounded.WbSunny,
            accent = OmkarColors.TealDark,
            badgeBg = OmkarColors.MintSurface
        ),
        ReportCategoryMeta(
            category = ReportCategory.EVENING_COLLECTION,
            titleRes = R.string.p7_cat_evening,
            subtitleRes = R.string.p7_cat_evening_sub,
            icon = Icons.Rounded.NightsStay,
            accent = OmkarColors.NavyInk,
            badgeBg = OmkarColors.MintSoftBackground
        ),
        ReportCategoryMeta(
            category = ReportCategory.PAYMENT,
            titleRes = R.string.p7_cat_payment,
            subtitleRes = R.string.p7_cat_payment_sub,
            icon = Icons.Rounded.Payments,
            accent = OmkarColors.SuccessGreen,
            badgeBg = OmkarColors.SuccessBg
        ),
        ReportCategoryMeta(
            category = ReportCategory.ADVANCE,
            titleRes = R.string.p7_cat_advance,
            subtitleRes = R.string.p7_cat_advance_sub,
            icon = Icons.Rounded.AccountBalanceWallet,
            accent = OmkarColors.WarningAmber,
            badgeBg = OmkarColors.WarningBg
        ),
        ReportCategoryMeta(
            category = ReportCategory.OUTSTANDING,
            titleRes = R.string.p7_cat_outstanding,
            subtitleRes = R.string.p7_cat_outstanding_sub,
            icon = Icons.Rounded.AccountBalance,
            accent = OmkarColors.TealPrimary,
            badgeBg = OmkarColors.MintSurface
        ),
        ReportCategoryMeta(
            category = ReportCategory.FINANCIAL_SUMMARY,
            titleRes = R.string.p7_cat_financial,
            subtitleRes = R.string.p7_cat_financial_sub,
            icon = Icons.Rounded.TrendingUp,
            accent = OmkarColors.NavyInk,
            badgeBg = OmkarColors.MintSurface
        ),
        ReportCategoryMeta(
            category = ReportCategory.FAT_SNF_ANALYSIS,
            titleRes = R.string.p15_rep_fat_snf,
            subtitleRes = R.string.p15_analytics_quality_metrics,
            icon = Icons.Rounded.Science,
            accent = OmkarColors.TealPrimary,
            badgeBg = OmkarColors.MintSurface
        ),
        ReportCategoryMeta(
            category = ReportCategory.ANIMAL_FEED_SALES_STOCK,
            titleRes = R.string.p15_rep_feed_sales_stock,
            subtitleRes = R.string.p15_analytics_feed_summary,
            icon = Icons.Rounded.Inventory2,
            accent = OmkarColors.TealDark,
            badgeBg = OmkarColors.MintSoftBackground
        ),
        ReportCategoryMeta(
            category = ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER,
            titleRes = R.string.p15_rep_feed_ledger,
            subtitleRes = R.string.p15_rep_feed_ledger,
            icon = Icons.Rounded.Groups,
            accent = OmkarColors.NavyInk,
            badgeBg = OmkarColors.MintSurface
        ),
        ReportCategoryMeta(
            category = ReportCategory.DAIRY_EXPENSES,
            titleRes = R.string.p14_tab_expenses,
            subtitleRes = R.string.p14_reports_banner_sub,
            icon = Icons.Rounded.ReceiptLong,
            accent = OmkarColors.ErrorRed,
            badgeBg = OmkarColors.ErrorBg
        ),
        ReportCategoryMeta(
            category = ReportCategory.DAIRY_INCOME,
            titleRes = R.string.p14_tab_income,
            subtitleRes = R.string.p14_reports_banner_sub,
            icon = Icons.Rounded.AccountBalanceWallet,
            accent = OmkarColors.SuccessGreen,
            badgeBg = OmkarColors.SuccessBg
        ),
        ReportCategoryMeta(
            category = ReportCategory.PROFIT_LOSS,
            titleRes = R.string.p14_tab_profit_loss,
            subtitleRes = R.string.p14_reports_banner_sub,
            icon = Icons.Rounded.TrendingUp,
            accent = OmkarColors.TealPrimary,
            badgeBg = OmkarColors.MintSurface
        ),
        ReportCategoryMeta(
            category = ReportCategory.DAIRY_PERFORMANCE,
            titleRes = R.string.p15_rep_dairy_performance,
            subtitleRes = R.string.p15_analytics_dairy_perf,
            icon = Icons.Rounded.Storefront,
            accent = OmkarColors.NavyInk,
            badgeBg = OmkarColors.MintSoftBackground
        ),
        ReportCategoryMeta(
            category = ReportCategory.MONTHLY_YEARLY_COMPARISON,
            titleRes = R.string.p15_rep_period_comparison,
            subtitleRes = R.string.p15_analytics_comparison,
            icon = Icons.Rounded.CompareArrows,
            accent = OmkarColors.TealPrimary,
            badgeBg = OmkarColors.MintSurface
        )
    )

    ReportScaffold(
        title = appString(R.string.p7_reports_dashboard_title),
        onBack = onBack,
        showPdfExport = false
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("reports_dashboard_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Assessment,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = appString(R.string.p7_reports_dashboard_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = appString(R.string.p7_reports_dashboard_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.9f)
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = OmkarColors.MintSoftBackground,
                    border = BorderStroke(1.dp, OmkarColors.NavyInk.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenAnalytics)
                        .testTag("reports_open_analytics_card")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(OmkarColors.NavyInk),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Analytics,
                                contentDescription = appString(R.string.p15_analytics_title),
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = appString(R.string.p15_analytics_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            Text(
                                text = appString(R.string.p15_analytics_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyMuted
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = OmkarColors.MintSurface,
                    border = BorderStroke(1.dp, OmkarColors.TealPrimary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenFinanceReports)
                        .testTag("reports_open_finance_card")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(OmkarColors.TealPrimary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.TrendingUp,
                                contentDescription = appString(R.string.p14_reports_banner_title),
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = appString(R.string.p14_reports_banner_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            Text(
                                text = appString(R.string.p14_reports_banner_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyMuted
                            )
                        }
                    }
                }
            }

            val rows = categories.chunked(2)
            items(rows) { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEach { meta ->
                        ReportCategoryCard(
                            meta = meta,
                            onClick = { onOpenCategory(meta.category) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            if (audits.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    ReportSectionCard(
                        title = appString(R.string.p7_recent_audit_title),
                        headerAction = {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    ) {
                        audits.take(10).forEach { log ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = OmkarColors.MintSoftBackground,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = reportCategoryTitle(log.reportType),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = OmkarColors.NavyInk
                                        )
                                        Text(
                                            text = log.action,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Text(
                                        text = "${log.dateRangeSummary}${log.fileName?.let { " • $it" } ?: ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = DateTimeFormatterUtil.formatTimestamp(
                                            log.createdAt,
                                            if (language == AppLanguage.MARATHI) "mr" else "en"
                                        ),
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
private fun ReportCategoryCard(
    meta: ReportCategoryMeta,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("report_cat_${meta.category.name}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(meta.badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = meta.icon,
                    contentDescription = appString(meta.titleRes),
                    tint = meta.accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = appString(meta.titleRes),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = OmkarColors.NavyInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = appString(meta.subtitleRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun reportCategoryTitle(category: ReportCategory): String = when (category) {
    ReportCategory.DAILY -> appString(R.string.p7_cat_daily)
    ReportCategory.MONTHLY -> appString(R.string.p7_cat_monthly)
    ReportCategory.YEARLY -> appString(R.string.p7_cat_yearly)
    ReportCategory.CUSTOMER_WISE -> appString(R.string.p7_cat_customer)
    ReportCategory.COW_MILK -> appString(R.string.p7_cat_cow)
    ReportCategory.BUFFALO_MILK -> appString(R.string.p7_cat_buffalo)
    ReportCategory.MORNING_COLLECTION -> appString(R.string.p7_cat_morning)
    ReportCategory.EVENING_COLLECTION -> appString(R.string.p7_cat_evening)
    ReportCategory.PAYMENT -> appString(R.string.p7_cat_payment)
    ReportCategory.ADVANCE -> appString(R.string.p7_cat_advance)
    ReportCategory.OUTSTANDING -> appString(R.string.p7_cat_outstanding)
    ReportCategory.FINANCIAL_SUMMARY -> appString(R.string.p7_cat_financial)
    ReportCategory.FAT_SNF_ANALYSIS -> appString(R.string.p15_rep_fat_snf)
    ReportCategory.ANIMAL_FEED_SALES_STOCK -> appString(R.string.p15_rep_feed_sales_stock)
    ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER -> appString(R.string.p15_rep_feed_ledger)
    ReportCategory.DAIRY_EXPENSES -> appString(R.string.p14_tab_expenses)
    ReportCategory.DAIRY_INCOME -> appString(R.string.p14_tab_income)
    ReportCategory.PROFIT_LOSS -> appString(R.string.p14_tab_profit_loss)
    ReportCategory.DAIRY_PERFORMANCE -> appString(R.string.p15_rep_dairy_performance)
    ReportCategory.MONTHLY_YEARLY_COMPARISON -> appString(R.string.p15_rep_period_comparison)
}
