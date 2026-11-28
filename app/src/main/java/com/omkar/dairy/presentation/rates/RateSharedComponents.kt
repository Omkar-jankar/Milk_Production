package com.omkar.dairy.presentation.rates

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.RateAuditLog
import com.omkar.dairy.domain.model.RateChartStatus
import com.omkar.dairy.domain.model.RateChartSummary
import com.omkar.dairy.domain.model.RateEntry
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.customers.MilkTypeBadge
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@Composable
fun RateChartStatusBadge(
    status: RateChartStatus,
    modifier: Modifier = Modifier
) {
    val (bg, fg, labelRes) = when (status) {
        RateChartStatus.ACTIVE -> Triple(
            OmkarColors.SuccessBg,
            OmkarColors.SuccessGreen,
            R.string.label_active_chart_badge
        )
        RateChartStatus.DRAFT -> Triple(
            OmkarColors.WarningBg,
            OmkarColors.WarningAmber,
            R.string.label_draft_chart_badge
        )
        RateChartStatus.INACTIVE -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            R.string.label_inactive_chart_badge
        )
        RateChartStatus.ARCHIVED -> Triple(
            OmkarColors.BuffaloCardBg,
            OmkarColors.BuffaloAccent,
            R.string.label_archived_chart_badge
        )
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = bg,
        modifier = modifier
    ) {
        Text(
            text = appString(labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun RateEntryModeBadge(
    mode: RateEntryMode,
    modifier: Modifier = Modifier
) {
    val label = if (mode == RateEntryMode.EXACT) {
        "EXACT"
    } else {
        "SLAB"
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun RateChartSummaryCard(
    summary: RateChartSummary,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chart = summary.chart
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("rate_chart_card_${chart.rateChartId}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TableChart,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "${chart.chartName} (v${chart.chartVersion})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MilkTypeBadge(milkType = chart.milkType)
                    RateChartStatusBadge(status = chart.status)
                }
            }

            val fromLabel = DateTimeFormatterUtil.formatIndianDate(chart.effectiveFrom)
            val toLabel = chart.effectiveTo?.let { DateTimeFormatterUtil.formatIndianDate(it) }
                ?: appString(R.string.label_ongoing)
            Text(
                text = "${appString(R.string.label_effective_from).replace(" *", "")}: $fromLabel → $toLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = appString(R.string.label_active_entries_count, summary.activeEntries) +
                        " • " + appString(R.string.label_total_entries_count, summary.totalEntries),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                if (chart.isLockedUsed) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = OmkarColors.BuffaloAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = appString(R.string.label_locked_used_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = OmkarColors.BuffaloAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RateEntryRowCard(
    entry: RateEntry,
    canEdit: Boolean,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isActive = entry.status == RateEntryStatus.ACTIVE
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("rate_entry_card_${entry.rateEntryId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RateEntryModeBadge(mode = entry.entryMode)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isActive) OmkarColors.SuccessBg else MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = appString(
                                if (isActive) R.string.rate_status_active_entry
                                else R.string.rate_status_inactive_entry
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isActive) OmkarColors.SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                val ruleText = if (entry.entryMode == RateEntryMode.EXACT) {
                    "Fat ${entry.fatValue?.stripTrailingZeros()?.toPlainString() ?: "-"}  •  SNF ${entry.snfValue?.stripTrailingZeros()?.toPlainString() ?: "-"}"
                } else {
                    "Fat ${entry.fatMin?.stripTrailingZeros()?.toPlainString() ?: "-"}-${entry.fatMax?.stripTrailingZeros()?.toPlainString() ?: "-"}  •  " +
                        "SNF ${entry.snfMin?.stripTrailingZeros()?.toPlainString() ?: "-"}-${entry.snfMax?.stripTrailingZeros()?.toPlainString() ?: "-"}"
                }
                Text(
                    text = ruleText,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                entry.remarks?.takeIf { it.isNotBlank() }?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = CollectionMoneyCalculator.formatCurrency(entry.ratePerLiter),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "/ L",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (canEdit) {
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        onClick = onEditClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_rate_entry_${entry.rateEntryId}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = appString(R.string.action_edit),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RateAuditCard(
    audit: RateAuditLog,
    languageCode: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth()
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = audit.action.replace("_", " "),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                audit.milkType?.let { MilkTypeBadge(milkType = it) }
            }

            Text(
                text = "${appString(R.string.label_changed_by)}: ${audit.actorName} • ${
                    DateTimeFormatterUtil.formatTimestamp(audit.createdAt, languageCode)
                }",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            audit.oldValue?.let { oldVal ->
                Text(
                    text = "${appString(R.string.label_previous_value)}: $oldVal",
                    style = MaterialTheme.typography.labelSmall,
                    color = OmkarColors.ErrorRed
                )
            }
            audit.newValue?.let { newVal ->
                Text(
                    text = "${appString(R.string.label_new_value)}: $newVal",
                    style = MaterialTheme.typography.labelSmall,
                    color = OmkarColors.SuccessGreen
                )
            }
            audit.remarks?.takeIf { it.isNotBlank() }?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun pendingReasonLabel(reason: RatePendingReason?): String {
    return when (reason) {
        RatePendingReason.NO_ACTIVE_CHART_FOR_DATE -> appString(R.string.pending_reason_no_active_chart)
        RatePendingReason.NO_MATCHING_ENTRY -> appString(R.string.pending_reason_no_matching_entry)
        RatePendingReason.AMBIGUOUS_CONFIGURATION -> appString(R.string.pending_reason_ambiguous)
        RatePendingReason.UNCONFIGURED, null -> appString(R.string.pending_reason_unconfigured)
    }
}
