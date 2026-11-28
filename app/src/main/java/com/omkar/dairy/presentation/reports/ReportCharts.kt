package com.omkar.dairy.presentation.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.PaymentModeTotal
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import java.math.BigDecimal
import java.util.Locale

data class ChartBarPoint(
    val label: String,
    val value: Double,
    val secondaryValue: Double = 0.0
)

@Composable
fun EmptyChartPlaceholder(title: String) {
    ReportSectionCard(title = title) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 18.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.BarChart,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(
                text = appString(R.string.p7_empty_chart),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Simple, readable reactive trend bar + line chart driven exclusively by real DB records.
 */
@Composable
fun TrendBarChartCard(
    title: String,
    points: List<ChartBarPoint>,
    unitSuffix: String = "L",
    barColor: Color = OmkarColors.TealPrimary,
    lineColor: Color = OmkarColors.NavyInk
) {
    val nonZero = points.any { it.value > 0.0 }
    if (points.isEmpty() || !nonZero) {
        EmptyChartPlaceholder(title = title)
        return
    }
    val shown = if (points.size > 14) points.takeLast(14) else points
    val maxVal = shown.maxOf { it.value }.coerceAtLeast(1.0)

    ReportSectionCard(title = title) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp)
        ) {
            val topPad = 14.dp.toPx()
            val bottomPad = 10.dp.toPx()
            val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            val count = shown.size.coerceAtLeast(1)
            val slotW = size.width / count
            val barW = (slotW * 0.56f).coerceIn(6.dp.toPx(), 26.dp.toPx())

            // Horizontal subtle guide lines
            for (g in 0..2) {
                val gy = topPad + (chartH * g / 2f)
                drawLine(
                    color = OmkarColors.DividerStroke,
                    start = Offset(0f, gy),
                    end = Offset(size.width, gy),
                    strokeWidth = 1.dp.toPx()
                )
            }

            val linePath = Path()
            shown.forEachIndexed { idx, pt ->
                val cx = (idx + 0.5f) * slotW
                val h = ((pt.value / maxVal).toFloat().coerceIn(0f, 1f)) * chartH
                val topY = topPad + (chartH - h)
                drawRoundRect(
                    color = barColor.copy(alpha = 0.85f),
                    topLeft = Offset(cx - barW / 2f, topY),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
                if (idx == 0) linePath.moveTo(cx, topY) else linePath.lineTo(cx, topY)
            }

            if (shown.size > 1) {
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            shown.forEachIndexed { idx, pt ->
                val cx = (idx + 0.5f) * slotW
                val h = ((pt.value / maxVal).toFloat().coerceIn(0f, 1f)) * chartH
                val topY = topPad + (chartH - h)
                drawCircle(color = lineColor, radius = 3.dp.toPx(), center = Offset(cx, topY))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val step = if (shown.size > 7) 2 else 1
            shown.forEachIndexed { idx, pt ->
                if (idx % step == 0 || idx == shown.lastIndex) {
                    Text(
                        text = pt.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Text(
            text = "Max: ${String.format(Locale.US, "%.2f", maxVal)} $unitSuffix",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Clean 2-bar proportional comparison chart (Cow vs Buffalo OR Morning vs Evening).
 */
@Composable
fun TwoSeriesComparisonChart(
    title: String,
    firstLabel: String,
    firstValue: Double,
    firstColor: Color,
    secondLabel: String,
    secondValue: Double,
    secondColor: Color,
    unitSuffix: String = "L"
) {
    val total = firstValue + secondValue
    if (total <= 0.0) {
        EmptyChartPlaceholder(title = title)
        return
    }
    val maxVal = maxOf(firstValue, secondValue).coerceAtLeast(1.0)
    val firstPct = (firstValue / total) * 100.0
    val secondPct = (secondValue / total) * 100.0

    ReportSectionCard(title = title) {
        ComparisonProgressRow(
            label = firstLabel,
            valueText = "${String.format(Locale.US, "%.2f", firstValue)} $unitSuffix (${String.format(Locale.US, "%.1f", firstPct)}%)",
            ratio = (firstValue / maxVal).toFloat().coerceIn(0f, 1f),
            barColor = firstColor
        )
        ComparisonProgressRow(
            label = secondLabel,
            valueText = "${String.format(Locale.US, "%.2f", secondValue)} $unitSuffix (${String.format(Locale.US, "%.1f", secondPct)}%)",
            ratio = (secondValue / maxVal).toFloat().coerceIn(0f, 1f),
            barColor = secondColor
        )
    }
}

@Composable
private fun ComparisonProgressRow(
    label: String,
    valueText: String,
    ratio: Float,
    barColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(barColor)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(OmkarColors.MintSoftBackground)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio.coerceAtLeast(0.03f))
                    .height(14.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
fun PaymentModeDistributionChart(
    title: String,
    modeTotals: List<PaymentModeTotal>
) {
    val grand = modeTotals.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.totalAmount) }
    if (modeTotals.isEmpty() || grand.compareTo(BigDecimal.ZERO) <= 0) {
        EmptyChartPlaceholder(title = title)
        return
    }
    val palette = listOf(
        OmkarColors.TealPrimary,
        OmkarColors.NavyInk,
        OmkarColors.TealAccent,
        OmkarColors.SuccessGreen,
        OmkarColors.CowAccent,
        OmkarColors.BuffaloAccent,
        OmkarColors.NavyMuted
    )

    ReportSectionCard(title = title) {
        // Proportional segmented bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(OmkarColors.MintSoftBackground)
        ) {
            modeTotals.forEachIndexed { idx, row ->
                val weight = (row.totalAmount.toDouble() / grand.toDouble()).toFloat().coerceAtLeast(0.02f)
                Box(
                    modifier = Modifier
                        .weight(weight)
                        .height(18.dp)
                        .background(palette[idx % palette.size])
                )
            }
        }

        modeTotals.forEachIndexed { idx, row ->
            val pct = (row.totalAmount.toDouble() / grand.toDouble()) * 100.0
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = OmkarColors.MintSoftBackground,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(palette[idx % palette.size])
                        )
                        Text(
                            text = "${paymentModeLabel(row.paymentMode)} (${row.count})",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = "${formatMoney(row.totalAmount)} (${String.format(Locale.US, "%.1f", pct)}%)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
