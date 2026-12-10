package com.omkar.dairy.presentation.feed

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedMovementType
import com.omkar.dairy.domain.model.FeedReportType
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import java.util.Locale

@Composable
fun feedCategoryLabel(category: FeedCategory): String = when (category) {
    FeedCategory.CATTLE_FEED -> appString(R.string.p13_cat_cattle_feed)
    FeedCategory.SUPPLEMENTS -> appString(R.string.p13_cat_supplements)
    FeedCategory.FODDER -> appString(R.string.p13_cat_fodder)
    FeedCategory.OTHER -> appString(R.string.p13_cat_other)
}

@Composable
fun feedUnitDisplayLabel(unit: FeedUnit): String = when (unit) {
    FeedUnit.BAGS -> appString(R.string.feed_unit_bags)
    FeedUnit.KG -> appString(R.string.feed_unit_kg)
    FeedUnit.PACKET -> appString(R.string.p13_unit_packet)
    FeedUnit.PIECE -> appString(R.string.p13_unit_piece)
}

@Composable
fun feedSettlementDisplayLabel(mode: FeedSettlementMode): String = when (mode) {
    FeedSettlementMode.DEDUCT_FROM_BILL -> appString(R.string.feed_settle_bill_deduct)
    FeedSettlementMode.CREDIT_DUE -> appString(R.string.feed_settle_credit_due)
    FeedSettlementMode.CASH_PAID -> appString(R.string.feed_settle_cash_paid)
}

@Composable
fun feedMovementDisplayLabel(type: FeedMovementType): String = when (type) {
    FeedMovementType.PURCHASE_IN -> appString(R.string.p13_mov_purchase_in)
    FeedMovementType.PURCHASE_REVERSAL -> appString(R.string.p13_mov_purchase_rev)
    FeedMovementType.SALE_OUT -> appString(R.string.p13_mov_sale_out)
    FeedMovementType.SALE_REVERSAL -> appString(R.string.p13_mov_sale_rev)
    FeedMovementType.ADJUSTMENT_IN -> appString(R.string.p13_mov_adjust_in)
    FeedMovementType.ADJUSTMENT_OUT -> appString(R.string.p13_mov_adjust_out)
    FeedMovementType.RETURN_IN -> appString(R.string.p13_mov_return_in)
}

@Composable
fun feedReportTypeLabel(type: FeedReportType): String = when (type) {
    FeedReportType.STOCK_AND_LOW_STOCK -> appString(R.string.p13_rep_stock)
    FeedReportType.SALES_SUMMARY -> appString(R.string.p13_rep_sales)
    FeedReportType.PURCHASE_SUPPLIER_PAYABLE -> appString(R.string.p13_rep_purchases)
    FeedReportType.CUSTOMER_OUTSTANDING -> appString(R.string.p13_rep_customer_due)
    FeedReportType.STOCK_MOVEMENTS -> appString(R.string.p13_rep_movements)
}

@Composable
fun FeedStatusBadge(
    label: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun FeedEmptyCard(
    message: String,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OmkarColors.MintSoftBackground,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .testTag(testTag)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = OmkarColors.NavyMuted,
            modifier = Modifier.padding(20.dp)
        )
    }
}

fun formatFeedQty(qty: Double): String {
    return if (qty % 1.0 == 0.0) qty.toInt().toString()
    else String.format(Locale.US, "%.2f", qty).trimEnd('0').trimEnd('.')
}
