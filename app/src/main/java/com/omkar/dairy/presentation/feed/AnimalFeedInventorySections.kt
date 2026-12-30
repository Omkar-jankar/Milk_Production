package com.omkar.dairy.presentation.feed

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddShoppingCart
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Payment
import androidx.compose.material.icons.rounded.PointOfSale
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedCustomerSummary
import com.omkar.dairy.domain.model.FeedDashboardStats
import com.omkar.dairy.domain.model.FeedMovementType
import com.omkar.dairy.domain.model.FeedProduct
import com.omkar.dairy.domain.model.FeedPurchase
import com.omkar.dairy.domain.model.FeedPurchaseLineInput
import com.omkar.dairy.domain.model.FeedPurchasePaymentStatus
import com.omkar.dairy.domain.model.FeedPurchaseStatus
import com.omkar.dairy.domain.model.FeedStockMovement
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.DatePickerFieldRow
import com.omkar.dairy.presentation.ledger.LedgerIsoDatePickerDialog
import com.omkar.dairy.presentation.ledger.LedgerMetricTile
import com.omkar.dairy.presentation.ledger.formatRupees
import com.omkar.dairy.presentation.ledger.paymentModeLabel
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeedOverviewTab(
    stats: FeedDashboardStats,
    lowStockProducts: List<FeedProduct>,
    topDueCustomers: List<FeedCustomerSummary>,
    onOpenNewProduct: () -> Unit,
    onOpenNewPurchase: () -> Unit,
    onOpenNewSale: () -> Unit,
    onOpenCustomerLedger: (Long) -> Unit,
    onRestockProduct: (FeedProduct) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p13_overview_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LedgerMetricTile(
                        label = appString(R.string.p13_kpi_inventory_value),
                        value = formatRupees(stats.totalInventoryValue),
                        accentColor = OmkarColors.TealPrimary,
                        containerColor = OmkarColors.MintSurface,
                        modifier = Modifier.weight(1f)
                    )
                    LedgerMetricTile(
                        label = appString(R.string.p13_kpi_low_stock),
                        value = "${stats.lowStockCount}",
                        accentColor = if (stats.lowStockCount > 0) OmkarColors.WarningAmber else OmkarColors.SuccessGreen,
                        containerColor = if (stats.lowStockCount > 0) OmkarColors.WarningBg else OmkarColors.SuccessBg,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LedgerMetricTile(
                        label = appString(R.string.p13_kpi_today_sales),
                        value = formatRupees(stats.todayFeedSales),
                        accentColor = OmkarColors.NavyInk,
                        containerColor = OmkarColors.MintSoftBackground,
                        modifier = Modifier.weight(1f)
                    )
                    LedgerMetricTile(
                        label = appString(R.string.p13_kpi_month_sales),
                        value = formatRupees(stats.monthlyFeedSales),
                        accentColor = OmkarColors.NavyInk,
                        containerColor = OmkarColors.MintSoftBackground,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LedgerMetricTile(
                        label = appString(R.string.p13_kpi_cust_due),
                        value = formatRupees(stats.totalCustomerOutstanding),
                        accentColor = if (stats.totalCustomerOutstanding > BigDecimal.ZERO) OmkarColors.ErrorRed else OmkarColors.SuccessGreen,
                        containerColor = if (stats.totalCustomerOutstanding > BigDecimal.ZERO) OmkarColors.ErrorBg else OmkarColors.SuccessBg,
                        modifier = Modifier.weight(1f)
                    )
                    LedgerMetricTile(
                        label = appString(R.string.p13_kpi_supp_payable),
                        value = formatRupees(stats.totalSupplierPayable),
                        accentColor = if (stats.totalSupplierPayable > BigDecimal.ZERO) OmkarColors.WarningAmber else OmkarColors.SuccessGreen,
                        containerColor = if (stats.totalSupplierPayable > BigDecimal.ZERO) OmkarColors.WarningBg else OmkarColors.SuccessBg,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LedgerMetricTile(
                        label = appString(R.string.r6_feed_kpi_purchased_qty),
                        value = formatFeedQty(stats.totalPurchasedQty),
                        accentColor = OmkarColors.NavyInk,
                        containerColor = OmkarColors.MintSoftBackground,
                        modifier = Modifier.weight(1f)
                    )
                    LedgerMetricTile(
                        label = appString(R.string.r6_feed_kpi_sold_qty),
                        value = formatFeedQty(stats.totalSoldQty),
                        accentColor = OmkarColors.TealPrimary,
                        containerColor = OmkarColors.MintSoftBackground,
                        modifier = Modifier.weight(1f)
                    )
                    LedgerMetricTile(
                        label = appString(R.string.r6_feed_kpi_available_qty),
                        value = formatFeedQty(stats.totalAvailableStockQty),
                        accentColor = if (stats.totalAvailableStockQty > 0.0) OmkarColors.SuccessGreen else OmkarColors.ErrorRed,
                        containerColor = OmkarColors.MintSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = appString(R.string.p13_quick_actions_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onOpenNewSale,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("p13_quick_new_sale")
                        ) {
                            Icon(Icons.Rounded.PointOfSale, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(appString(R.string.p13_action_new_sale))
                        }
                        OutlinedButton(
                            onClick = onOpenNewPurchase,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("p13_quick_new_purchase")
                        ) {
                            Icon(Icons.Rounded.AddShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(appString(R.string.p13_action_new_purchase))
                        }
                        OutlinedButton(
                            onClick = onOpenNewProduct,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("p13_quick_new_product")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(appString(R.string.p13_action_new_product))
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = appString(R.string.p13_low_stock_alerts_title, lowStockProducts.size),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = OmkarColors.NavyInk
            )
        }

        if (lowStockProducts.isEmpty()) {
            item {
                FeedEmptyCard(
                    message = appString(R.string.p13_no_low_stock),
                    testTag = "p13_no_low_stock_card"
                )
            }
        } else {
            items(lowStockProducts, key = { it.productId }) { p ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.WarningBg),
                    border = BorderStroke(1.dp, OmkarColors.WarningAmber.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = OmkarColors.WarningAmber)
                            Column {
                                Text(
                                    text = "${p.productCode} • ${p.productName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                                Text(
                                    text = "${appString(R.string.p13_label_stock)}: ${formatFeedQty(p.stockQuantity)} ${feedUnitDisplayLabel(p.unit)} (Min ${formatFeedQty(p.lowStockThreshold)})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmkarColors.WarningAmber
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { onRestockProduct(p) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text(appString(R.string.p13_action_restock))
                        }
                    }
                }
            }
        }

        if (topDueCustomers.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = appString(R.string.p13_rep_customer_due),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.NavyInk
                )
            }
            items(topDueCustomers.take(5), key = { it.customerId }) { c ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenCustomerLedger(c.customerId) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${c.customerCode} • ${c.customerName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            Text(
                                text = "${c.village} • ${c.totalOrdersCount} orders",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyMuted
                            )
                        }
                        Text(
                            text = formatRupees(c.outstandingDueAmount),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.ErrorRed
                        )
                    }
                }
            }
        }

        if (stats.supplierSummaries.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = appString(R.string.r6_feed_supplier_summary_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.NavyInk
                )
            }
            items(stats.supplierSummaries, key = { "supp_${it.supplierName}" }) { sup ->
                Card(
                    shape = RoundedCornerShape(14.dp),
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
                            Text(
                                text = sup.supplierName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            Text(
                                text = "${sup.purchaseCount} • ${appString(R.string.p13_label_total)}: ${formatRupees(sup.totalPurchasedAmount)} | ${appString(R.string.p13_label_paid)}: ${formatRupees(sup.totalPaidAmount)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyMuted
                            )
                            sup.lastPurchaseDate?.let { lastDate ->
                                Text(
                                    text = DateTimeFormatterUtil.formatIndianDate(lastDate),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OmkarColors.NavyMuted
                                )
                            }
                        }
                        Text(
                            text = formatRupees(sup.outstandingAmount),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (sup.outstandingAmount > BigDecimal.ZERO) OmkarColors.WarningAmber else OmkarColors.SuccessGreen
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeedProductsTab(
    products: List<FeedProduct>,
    onAddProduct: () -> Unit,
    onEditProduct: (FeedProduct) -> Unit,
    onToggleActive: (Long, Boolean) -> Unit,
    onDeleteProduct: (Long) -> Unit,
    onAdjustStock: (FeedProduct) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<FeedCategory?>(null) }
    var activeOnly by remember { mutableStateOf(false) }

    val filtered = remember(products, searchQuery, selectedCategory, activeOnly) {
        val q = searchQuery.trim()
        products.filter { p ->
            (!activeOnly || p.isActive) &&
                (selectedCategory == null || p.category == selectedCategory) &&
                (q.isEmpty() || p.productName.contains(q, ignoreCase = true) ||
                    p.productCode.contains(q, ignoreCase = true) ||
                    (p.supplierName?.contains(q, ignoreCase = true) == true))
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p13_products_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(appString(R.string.p13_search_products_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("p13_products_search")
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text(appString(R.string.p13_cat_all)) }
                )
                FeedCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(feedCategoryLabel(cat)) }
                    )
                }
                FilterChip(
                    selected = activeOnly,
                    onClick = { activeOnly = !activeOnly },
                    label = { Text(appString(R.string.p13_filter_active_only)) }
                )
            }
        }

        if (filtered.isEmpty()) {
            item {
                FeedEmptyCard(appString(R.string.p13_empty_products), "p13_products_empty")
            }
        } else {
            items(filtered, key = { it.productId }) { product ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                    border = BorderStroke(
                        1.dp,
                        if (product.isLowStock) OmkarColors.WarningAmber.copy(alpha = 0.7f) else OmkarColors.DividerStroke
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("p13_product_card_${product.productId}")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${product.productCode} • ${product.productName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                                Text(
                                    text = "${feedCategoryLabel(product.category)} • ${feedUnitDisplayLabel(product.unit)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmkarColors.NavyMuted
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (product.isLowStock) {
                                    FeedStatusBadge(
                                        appString(R.string.p13_status_low_stock),
                                        OmkarColors.WarningBg,
                                        OmkarColors.WarningAmber
                                    )
                                }
                                FeedStatusBadge(
                                    label = appString(if (product.isActive) R.string.p13_status_active else R.string.p13_status_inactive),
                                    containerColor = if (product.isActive) OmkarColors.SuccessBg else OmkarColors.ErrorBg,
                                    contentColor = if (product.isActive) OmkarColors.SuccessGreen else OmkarColors.ErrorRed
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${appString(R.string.p13_label_stock)}: ${formatFeedQty(product.stockQuantity)} ${feedUnitDisplayLabel(product.unit)}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (product.isLowStock) OmkarColors.WarningAmber else OmkarColors.TealPrimary
                            )
                            Text(
                                text = "${appString(R.string.p13_label_buy_price)}: ${formatRupees(product.purchasePrice)} | ${appString(R.string.p13_label_sell_price)}: ${formatRupees(product.sellingPrice)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = OmkarColors.NavyInk
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = product.isActive,
                                    onCheckedChange = { onToggleActive(product.productId, it) },
                                    modifier = Modifier.testTag("p13_product_toggle_${product.productId}")
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                TextButton(
                                    onClick = { onAdjustStock(product) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(appString(R.string.p13_action_adjust_stock))
                                }
                            }
                            Row {
                                IconButton(
                                    onClick = { onEditProduct(product) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        Icons.Rounded.Edit,
                                        contentDescription = appString(R.string.p13_action_edit_product),
                                        tint = OmkarColors.TealPrimary
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteProduct(product.productId) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = appString(R.string.action_delete_entry),
                                        tint = OmkarColors.ErrorRed
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(64.dp)) }
    }
}

@Composable
fun FeedStockMovementsTab(
    products: List<FeedProduct>,
    movements: List<FeedStockMovement>,
    onOpenAdjustStock: (FeedProduct?) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p13_stock_movements_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = appString(R.string.p13_tab_stock),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.NavyInk
                )
                Button(
                    onClick = { onOpenAdjustStock(products.firstOrNull()) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Rounded.Inventory2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(appString(R.string.p13_action_adjust_stock))
                }
            }
        }

        if (movements.isEmpty()) {
            item { FeedEmptyCard(appString(R.string.p13_empty_movements), "p13_movements_empty") }
        } else {
            items(movements, key = { it.movementId }) { m ->
                val isPositive = m.quantityDelta >= 0.0
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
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
                                text = m.productNameSnapshot,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            Text(
                                text = "${if (isPositive) "+" else ""}${formatFeedQty(m.quantityDelta)} ${feedUnitDisplayLabel(m.unitSnapshot)}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isPositive) OmkarColors.SuccessGreen else OmkarColors.ErrorRed
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${DateTimeFormatterUtil.formatIndianDate(m.movementDate)} • ${feedMovementDisplayLabel(m.movementType)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyMuted
                            )
                            Text(
                                text = "${appString(R.string.p13_label_after_stock)}: ${formatFeedQty(m.stockAfter)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = OmkarColors.TealPrimary
                            )
                        }
                        m.remarks?.takeIf { it.isNotBlank() }?.let { rem ->
                            Text(text = rem, style = MaterialTheme.typography.bodySmall, color = OmkarColors.NavyMuted)
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(64.dp)) }
    }
}

@Composable
fun FeedPurchasesTab(
    purchases: List<FeedPurchase>,
    onPaySupplier: (FeedPurchase) -> Unit,
    onCancelPurchase: (Long) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p13_purchases_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (purchases.isEmpty()) {
            item { FeedEmptyCard(appString(R.string.p13_empty_purchases), "p13_purchases_empty") }
        } else {
            items(purchases, key = { it.purchaseId }) { p ->
                val isCancelled = p.status == FeedPurchaseStatus.CANCELLED
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("p13_purchase_card_${p.purchaseId}")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "${p.purchaseNumber} • ${p.supplierName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                                Text(
                                    text = DateTimeFormatterUtil.formatIndianDate(p.purchaseDate) +
                                        (p.invoiceNumber?.takeIf { it.isNotBlank() }?.let { " • #$it" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmkarColors.NavyMuted
                                )
                            }
                            if (isCancelled) {
                                FeedStatusBadge(appString(R.string.p13_status_cancelled), OmkarColors.ErrorBg, OmkarColors.ErrorRed)
                            } else {
                                when (p.paymentStatus) {
                                    FeedPurchasePaymentStatus.PAID -> FeedStatusBadge(
                                        appString(R.string.r6_feed_pay_status_paid),
                                        OmkarColors.SuccessBg,
                                        OmkarColors.SuccessGreen
                                    )
                                    FeedPurchasePaymentStatus.PARTIALLY_PAID -> FeedStatusBadge(
                                        appString(R.string.r6_feed_pay_status_partial),
                                        OmkarColors.WarningBg,
                                        OmkarColors.WarningAmber
                                    )
                                    FeedPurchasePaymentStatus.UNPAID -> FeedStatusBadge(
                                        appString(R.string.r6_feed_pay_status_unpaid),
                                        OmkarColors.ErrorBg,
                                        OmkarColors.ErrorRed
                                    )
                                }
                            }
                        }

                        p.items.forEach { item ->
                            val bagSuffix = if (item.weightPerBagKg > 0.0) " (${formatFeedQty(item.weightPerBagKg)} kg/bag)" else ""
                            Text(
                                text = "• ${item.productNameSnapshot}$bagSuffix: ${formatFeedQty(item.quantity)} ${feedUnitDisplayLabel(item.unitSnapshot)} × ${formatRupees(item.unitCost)} = ${formatRupees(item.lineTotal)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyInk
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${appString(R.string.p13_label_total)}: ${formatRupees(p.totalAmount)}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            Text(
                                text = "${appString(R.string.p13_label_paid)}: ${formatRupees(p.paidAmount)} | ${appString(R.string.p13_label_payable)}: ${formatRupees(p.pendingAmount)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (p.pendingAmount > BigDecimal.ZERO) OmkarColors.WarningAmber else OmkarColors.SuccessGreen
                            )
                        }

                        if (!isCancelled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                if (p.pendingAmount > BigDecimal.ZERO) {
                                    OutlinedButton(
                                        onClick = { onPaySupplier(p) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Rounded.Payment, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(appString(R.string.p13_action_pay_supplier))
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                TextButton(
                                    onClick = { onCancelPurchase(p.purchaseId) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text(appString(R.string.p13_action_cancel_purchase), color = OmkarColors.ErrorRed)
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(64.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductEditorDialog(
    editing: FeedProduct?,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        productName: String,
        category: FeedCategory,
        unit: FeedUnit,
        buyPrice: BigDecimal,
        sellPrice: BigDecimal,
        openingStock: Double,
        threshold: Double,
        supplier: String?,
        remarks: String?
    ) -> Unit
) {
    var name by remember(editing) { mutableStateOf(editing?.productName ?: "") }
    var category by remember(editing) { mutableStateOf(editing?.category ?: FeedCategory.CATTLE_FEED) }
    var unit by remember(editing) { mutableStateOf(editing?.unit ?: FeedUnit.BAGS) }
    var buyStr by remember(editing) { mutableStateOf(editing?.purchasePrice?.toPlainString() ?: "") }
    var sellStr by remember(editing) { mutableStateOf(editing?.sellingPrice?.toPlainString() ?: "") }
    var stockStr by remember(editing) { mutableStateOf(editing?.stockQuantity?.let(::formatFeedQty) ?: "0") }
    var thresholdStr by remember(editing) { mutableStateOf(editing?.lowStockThreshold?.let(::formatFeedQty) ?: "5") }
    var supplier by remember(editing) { mutableStateOf(editing?.supplierName ?: "") }
    var remarks by remember(editing) { mutableStateOf(editing?.remarks ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = appString(if (editing == null) R.string.p13_action_new_product else R.string.p13_action_edit_product),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(appString(R.string.p13_field_product_name)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("p13_product_name_input")
                )
                Text(text = appString(R.string.p13_field_category), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FeedCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(feedCategoryLabel(cat)) }
                        )
                    }
                }
                Text(text = appString(R.string.p13_field_unit), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FeedUnit.entries.forEach { u ->
                        FilterChip(
                            selected = unit == u,
                            onClick = { unit = u },
                            label = { Text(feedUnitDisplayLabel(u)) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = buyStr,
                        onValueChange = { buyStr = it },
                        label = { Text(appString(R.string.p13_label_buy_price)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("p13_product_buy_input")
                    )
                    OutlinedTextField(
                        value = sellStr,
                        onValueChange = { sellStr = it },
                        label = { Text(appString(R.string.p13_label_sell_price)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("p13_product_sell_input")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = stockStr,
                        onValueChange = { stockStr = it },
                        enabled = editing == null,
                        label = { Text(appString(R.string.p13_field_opening_stock)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("p13_product_stock_input")
                    )
                    OutlinedTextField(
                        value = thresholdStr,
                        onValueChange = { thresholdStr = it },
                        label = { Text(appString(R.string.p13_label_threshold)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = supplier,
                    onValueChange = { supplier = it },
                    label = { Text(appString(R.string.p13_label_supplier)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text(appString(R.string.p13_label_remarks)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !isBusy,
                onClick = {
                    val buy = buyStr.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
                    val sell = sellStr.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
                    val openStock = stockStr.trim().toDoubleOrNull() ?: 0.0
                    val threshold = thresholdStr.trim().toDoubleOrNull() ?: 0.0
                    onSave(
                        name,
                        category,
                        unit,
                        buy,
                        sell,
                        openStock,
                        threshold,
                        supplier.ifBlank { null },
                        remarks.ifBlank { null }
                    )
                },
                modifier = Modifier.testTag("p13_save_product_button")
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(appString(R.string.action_cancel)) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StockAdjustDialog(
    products: List<FeedProduct>,
    initialProduct: FeedProduct?,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Long, FeedMovementType, Double, String, String?) -> Unit
) {
    var selectedProduct by remember { mutableStateOf(initialProduct ?: products.firstOrNull()) }
    var movementType by remember { mutableStateOf(FeedMovementType.ADJUSTMENT_IN) }
    var qtyStr by remember { mutableStateOf("") }
    var dateIso by remember { mutableStateOf(DateTimeFormatterUtil.todayIsoDate()) }
    var remarks by remember { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }

    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = dateIso,
            onDateSelected = { dateIso = it },
            onDismiss = { showDatePicker = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.p13_action_adjust_stock), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(appString(R.string.p13_field_select_product), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    products.filter { it.isActive }.forEach { p ->
                        FilterChip(
                            selected = selectedProduct?.productId == p.productId,
                            onClick = { selectedProduct = p },
                            label = { Text("${p.productName} (${formatFeedQty(p.stockQuantity)})") }
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        FeedMovementType.ADJUSTMENT_IN,
                        FeedMovementType.ADJUSTMENT_OUT,
                        FeedMovementType.RETURN_IN
                    ).forEach { mt ->
                        FilterChip(
                            selected = movementType == mt,
                            onClick = { movementType = mt },
                            label = { Text(feedMovementDisplayLabel(mt)) }
                        )
                    }
                }
                OutlinedTextField(
                    value = qtyStr,
                    onValueChange = { qtyStr = it },
                    label = { Text(appString(R.string.p13_label_qty)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                DatePickerFieldRow(
                    label = appString(R.string.p13_label_date),
                    isoDate = dateIso,
                    onClick = { showDatePicker = true },
                    testTag = "p13_adjust_date_btn"
                )
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text(appString(R.string.p13_label_remarks)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !isBusy && selectedProduct != null,
                onClick = {
                    val p = selectedProduct ?: return@Button
                    val q = qtyStr.trim().toDoubleOrNull() ?: 0.0
                    onConfirm(p.productId, movementType, q, dateIso, remarks.ifBlank { null })
                }
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(appString(R.string.action_cancel)) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PurchaseCreateDialog(
    products: List<FeedProduct>,
    initialProduct: FeedProduct?,
    isBusy: Boolean,
    existingSuppliers: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (
        dateIso: String,
        supplier: String,
        mobile: String?,
        invoice: String?,
        items: List<FeedPurchaseLineInput>,
        paid: BigDecimal,
        mode: PaymentMode,
        remarks: String?
    ) -> Unit
) {
    val activeProducts = remember(products) { products.filter { it.isActive } }
    var dateIso by remember { mutableStateOf(DateTimeFormatterUtil.todayIsoDate()) }
    var supplier by remember { mutableStateOf(initialProduct?.supplierName ?: "") }
    var mobile by remember { mutableStateOf("") }
    var invoice by remember { mutableStateOf("") }
    var selectedProduct by remember { mutableStateOf(initialProduct ?: activeProducts.firstOrNull()) }
    var lineQtyStr by remember { mutableStateOf("1") }
    var lineWeightKgStr by remember { mutableStateOf("") }
    var lineCostStr by remember { mutableStateOf(selectedProduct?.purchasePrice?.toPlainString() ?: "") }
    val cart = remember { mutableStateListOf<FeedPurchaseLineInput>() }
    var payStatus by remember { mutableStateOf(FeedPurchasePaymentStatus.PAID) }
    var paidStr by remember { mutableStateOf("0") }
    var paymentMode by remember { mutableStateOf(PaymentMode.CASH) }
    var remarks by remember { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }

    val cartTotal = cart.fold(BigDecimal.ZERO) { acc, item ->
        acc.add(BigDecimal.valueOf(item.quantity).multiply(item.unitCost))
    }.setScale(2, RoundingMode.HALF_UP)

    val effectivePaid = when (payStatus) {
        FeedPurchasePaymentStatus.PAID -> cartTotal
        FeedPurchasePaymentStatus.UNPAID -> BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        FeedPurchasePaymentStatus.PARTIALLY_PAID ->
            (paidStr.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP)
    }
    val outstandingSupplier = cartTotal.subtract(effectivePaid).coerceAtLeast(BigDecimal.ZERO)
        .setScale(2, RoundingMode.HALF_UP)
    val paidExceedsTotal = payStatus == FeedPurchasePaymentStatus.PARTIALLY_PAID && effectivePaid > cartTotal

    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = dateIso,
            onDateSelected = { dateIso = it },
            onDismiss = { showDatePicker = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.p13_action_new_purchase), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DatePickerFieldRow(
                    label = appString(R.string.p13_label_date),
                    isoDate = dateIso,
                    onClick = { showDatePicker = true },
                    testTag = "p13_purchase_date_btn"
                )
                OutlinedTextField(
                    value = supplier,
                    onValueChange = { supplier = it },
                    label = { Text(appString(R.string.p13_label_supplier)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("p13_purchase_supplier_input")
                )
                if (existingSuppliers.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        existingSuppliers.take(6).forEach { sup ->
                            FilterChip(
                                selected = supplier.equals(sup, ignoreCase = true),
                                onClick = { supplier = sup },
                                label = { Text(sup) }
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = mobile,
                        onValueChange = { mobile = it },
                        label = { Text(appString(R.string.p13_label_supplier_mobile)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = invoice,
                        onValueChange = { invoice = it },
                        label = { Text(appString(R.string.p13_label_invoice_no)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider()
                Text(appString(R.string.p13_field_select_product), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    activeProducts.forEach { p ->
                        FilterChip(
                            selected = selectedProduct?.productId == p.productId,
                            onClick = {
                                selectedProduct = p
                                lineCostStr = p.purchasePrice.toPlainString()
                            },
                            label = { Text(p.productName) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = lineQtyStr,
                        onValueChange = { lineQtyStr = it },
                        label = { Text(appString(R.string.r6_feed_bags_qty_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lineWeightKgStr,
                        onValueChange = { lineWeightKgStr = it },
                        label = { Text(appString(R.string.r6_feed_weight_per_bag_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = lineCostStr,
                        onValueChange = { lineCostStr = it },
                        label = { Text(appString(R.string.p13_label_buy_price)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            val p = selectedProduct ?: return@OutlinedButton
                            val q = lineQtyStr.trim().toDoubleOrNull() ?: 0.0
                            val wKg = lineWeightKgStr.trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                            val cost = lineCostStr.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
                            if (q > 0.0 && cost > BigDecimal.ZERO) {
                                cart.add(FeedPurchaseLineInput(p.productId, q, cost, wKg))
                                val nextTotal = cart.fold(BigDecimal.ZERO) { acc, i ->
                                    acc.add(BigDecimal.valueOf(i.quantity).multiply(i.unitCost))
                                }.setScale(2, RoundingMode.HALF_UP)
                                if (payStatus == FeedPurchasePaymentStatus.PAID) {
                                    paidStr = nextTotal.toPlainString()
                                }
                            }
                        },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(appString(R.string.p13_action_add_item))
                    }
                }
                if (cart.isNotEmpty()) {
                    Text(
                        text = appString(R.string.p13_purchase_items_cart, cart.size) + " • ${formatRupees(cartTotal)}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.TealPrimary
                    )
                    cart.forEachIndexed { idx, line ->
                        val pName = activeProducts.firstOrNull { it.productId == line.productId }?.productName ?: "#${line.productId}"
                        val wtText = if (line.weightPerBagKg > 0.0) " (${formatFeedQty(line.weightPerBagKg)} kg)" else ""
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$pName$wtText: ${formatFeedQty(line.quantity)} × ${formatRupees(line.unitCost)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            TextButton(onClick = { cart.removeAt(idx) }) {
                                Text("×", color = OmkarColors.ErrorRed)
                            }
                        }
                    }
                }
                Text(appString(R.string.r6_feed_payment_status_label), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FeedPurchasePaymentStatus.entries.forEach { st ->
                        val label = when (st) {
                            FeedPurchasePaymentStatus.PAID -> appString(R.string.r6_feed_pay_status_paid)
                            FeedPurchasePaymentStatus.PARTIALLY_PAID -> appString(R.string.r6_feed_pay_status_partial)
                            FeedPurchasePaymentStatus.UNPAID -> appString(R.string.r6_feed_pay_status_unpaid)
                        }
                        FilterChip(
                            selected = payStatus == st,
                            onClick = {
                                payStatus = st
                                paidStr = when (st) {
                                    FeedPurchasePaymentStatus.PAID -> cartTotal.toPlainString()
                                    FeedPurchasePaymentStatus.UNPAID -> "0"
                                    FeedPurchasePaymentStatus.PARTIALLY_PAID -> paidStr
                                }
                            },
                            label = { Text(label) }
                        )
                    }
                }
                if (payStatus == FeedPurchasePaymentStatus.PARTIALLY_PAID) {
                    OutlinedTextField(
                        value = paidStr,
                        onValueChange = { paidStr = it },
                        label = { Text(appString(R.string.p13_field_paid_amount)) },
                        isError = paidExceedsTotal,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (cart.isNotEmpty()) {
                    Text(
                        text = "${appString(R.string.r6_feed_supplier_outstanding_label)}: ${formatRupees(outstandingSupplier)}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (outstandingSupplier > BigDecimal.ZERO) OmkarColors.WarningAmber else OmkarColors.SuccessGreen
                    )
                }
                if (payStatus != FeedPurchasePaymentStatus.UNPAID) {
                    Text(appString(R.string.r6_feed_payment_method_label), style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            PaymentMode.CASH,
                            PaymentMode.UPI,
                            PaymentMode.BANK_TRANSFER,
                            PaymentMode.OTHER
                        ).forEach { pm ->
                            FilterChip(
                                selected = paymentMode == pm,
                                onClick = { paymentMode = pm },
                                label = { Text(paymentModeLabel(pm)) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text(appString(R.string.p13_label_remarks)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !isBusy && cart.isNotEmpty() && !paidExceedsTotal,
                onClick = {
                    onSave(
                        dateIso,
                        supplier,
                        mobile.ifBlank { null },
                        invoice.ifBlank { null },
                        cart.toList(),
                        effectivePaid,
                        paymentMode,
                        remarks.ifBlank { null }
                    )
                },
                modifier = Modifier.testTag("p13_save_purchase_button")
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(appString(R.string.action_cancel)) }
        }
    )
}
