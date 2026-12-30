package com.omkar.dairy.presentation.feed

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Payment
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.FeedCustomerLedgerDetail
import com.omkar.dairy.domain.model.FeedCustomerSummary
import com.omkar.dairy.domain.model.FeedOrder
import com.omkar.dairy.domain.model.FeedOrderStatus
import com.omkar.dairy.domain.model.FeedPaymentStatus
import com.omkar.dairy.domain.model.FeedProduct
import com.omkar.dairy.domain.model.FeedSaleLineInput
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.CustomerSelectorDialog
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
fun FeedSalesTab(
    orders: List<FeedOrder>,
    onDeductFromMilkBill: (Long) -> Unit,
    onCancelOrder: (Long) -> Unit,
    onOpenOrderReceiptPdf: (Long) -> Unit
) {
    var modeFilter by remember { mutableStateOf<FeedSettlementMode?>(null) }
    val filtered = remember(orders, modeFilter) {
        if (modeFilter == null) orders else orders.filter { it.settlementMode == modeFilter }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p13_sales_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = modeFilter == null,
                    onClick = { modeFilter = null },
                    label = { Text(appString(R.string.p13_cat_all)) }
                )
                FeedSettlementMode.entries.forEach { mode ->
                    FilterChip(
                        selected = modeFilter == mode,
                        onClick = { modeFilter = mode },
                        label = { Text(feedSettlementDisplayLabel(mode)) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item { FeedEmptyCard(appString(R.string.p13_empty_sales), "p13_sales_empty") }
        } else {
            items(filtered, key = { it.orderId }) { order ->
                val isCancelled = order.status == FeedOrderStatus.CANCELLED
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("p13_sale_card_${order.orderId}")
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${order.orderNumber} • ${order.customerCodeSnapshot} ${order.customerNameSnapshot}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                                Text(
                                    text = "${DateTimeFormatterUtil.formatIndianDate(order.saleDate)} • ${feedSettlementDisplayLabel(order.settlementMode)}" +
                                        if (order.settlementMode == FeedSettlementMode.CASH_PAID) " (${paymentModeLabel(order.paymentMethod)})" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmkarColors.NavyMuted
                                )
                            }
                            if (isCancelled) {
                                FeedStatusBadge(appString(R.string.p13_status_cancelled), OmkarColors.ErrorBg, OmkarColors.ErrorRed)
                            } else if (order.pendingDueAmount > BigDecimal.ZERO) {
                                FeedStatusBadge(appString(R.string.p13_status_due), OmkarColors.WarningBg, OmkarColors.WarningAmber)
                            } else {
                                FeedStatusBadge(appString(R.string.p13_status_settled), OmkarColors.SuccessBg, OmkarColors.SuccessGreen)
                            }
                        }

                        order.items.forEach { item ->
                            Text(
                                text = "• ${item.productNameSnapshot}: ${formatFeedQty(item.quantity)} ${feedUnitDisplayLabel(item.unitSnapshot)} × ${formatRupees(item.unitPrice)} = ${formatRupees(item.lineTotal)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyInk
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${appString(R.string.p13_label_total)}: ${formatRupees(order.totalAmount)}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            Text(
                                text = "${appString(R.string.p13_label_pending_due)}: ${formatRupees(order.pendingDueAmount)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (order.pendingDueAmount > BigDecimal.ZERO) OmkarColors.ErrorRed else OmkarColors.SuccessGreen
                            )
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onOpenOrderReceiptPdf(order.orderId) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("p13_sale_pdf_${order.orderId}")
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(appString(R.string.p13_action_open_receipt_pdf))
                            }
                            if (!isCancelled && order.pendingDueAmount > BigDecimal.ZERO) {
                                OutlinedButton(
                                    onClick = { onDeductFromMilkBill(order.orderId) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text(appString(R.string.feed_action_deduct_bill))
                                }
                            }
                            if (!isCancelled) {
                                TextButton(
                                    onClick = { onCancelOrder(order.orderId) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Text(appString(R.string.p13_action_cancel_sale), color = OmkarColors.ErrorRed)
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
fun FeedCustomersAndLedgerTab(
    summaries: List<FeedCustomerSummary>,
    selectedDetail: FeedCustomerLedgerDetail?,
    onSelectCustomer: (Long?) -> Unit,
    onRecordPayment: (FeedCustomerSummary) -> Unit,
    onReversePayment: (Long) -> Unit,
    onOpenOrderReceiptPdf: (Long) -> Unit,
    onOpenPaymentReceiptPdf: (Long) -> Unit
) {
    if (selectedDetail != null) {
        BackHandler { onSelectCustomer(null) }
        CustomerFeedLedgerDetailPane(
            detail = selectedDetail,
            onBackToList = { onSelectCustomer(null) },
            onRecordPayment = { onRecordPayment(selectedDetail.summary) },
            onReversePayment = onReversePayment,
            onOpenOrderReceiptPdf = onOpenOrderReceiptPdf,
            onOpenPaymentReceiptPdf = onOpenPaymentReceiptPdf
        )
        return
    }

    var searchQuery by remember { mutableStateOf("") }
    var duesOnly by remember { mutableStateOf(false) }

    val filtered = remember(summaries, searchQuery, duesOnly) {
        val q = searchQuery.trim()
        summaries.filter { s ->
            (!duesOnly || s.outstandingDueAmount > BigDecimal.ZERO) &&
                (q.isEmpty() || s.customerName.contains(q, ignoreCase = true) ||
                    s.customerCode.contains(q, ignoreCase = true) ||
                    s.village.contains(q, ignoreCase = true))
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p13_customers_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(appString(R.string.p13_search_customers_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            FilterChip(
                selected = duesOnly,
                onClick = { duesOnly = !duesOnly },
                label = { Text(appString(R.string.p13_filter_dues_only)) }
            )
        }

        if (filtered.isEmpty()) {
            item { FeedEmptyCard(appString(R.string.p13_empty_customers), "p13_customers_empty") }
        } else {
            items(filtered, key = { it.customerId }) { summary ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectCustomer(summary.customerId) }
                        .testTag("p13_customer_summary_${summary.customerId}")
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${summary.customerCode} • ${summary.customerName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                                Text(
                                    text = "${summary.village} • ${summary.mobileNumber}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmkarColors.NavyMuted
                                )
                            }
                            Text(
                                text = formatRupees(summary.outstandingDueAmount),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (summary.outstandingDueAmount > BigDecimal.ZERO) OmkarColors.ErrorRed else OmkarColors.SuccessGreen
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${appString(R.string.p13_cust_feed_total_purchased)}: ${formatRupees(summary.totalPurchasedAmount)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyMuted
                            )
                            Text(
                                text = "${appString(R.string.p13_cust_feed_paid_direct)}: ${formatRupees(summary.totalPaidDirect)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.TealPrimary
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            if (summary.outstandingDueAmount > BigDecimal.ZERO) {
                                OutlinedButton(
                                    onClick = { onRecordPayment(summary) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Rounded.Payment, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(appString(R.string.p13_action_record_payment))
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            TextButton(
                                onClick = { onSelectCustomer(summary.customerId) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Rounded.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(appString(R.string.p13_action_view_ledger))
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
private fun CustomerFeedLedgerDetailPane(
    detail: FeedCustomerLedgerDetail,
    onBackToList: () -> Unit,
    onRecordPayment: () -> Unit,
    onReversePayment: (Long) -> Unit,
    onOpenOrderReceiptPdf: (Long) -> Unit,
    onOpenPaymentReceiptPdf: (Long) -> Unit
) {
    val summary = detail.summary
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p13_customer_detail_ledger"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onBackToList,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(appString(R.string.p13_action_back_to_list))
                }
                if (summary.outstandingDueAmount > BigDecimal.ZERO) {
                    Button(
                        onClick = onRecordPayment,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("p13_detail_record_payment")
                    ) {
                        Icon(Icons.Rounded.Payment, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.p13_action_record_payment))
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = OmkarColors.MintSurface),
                border = BorderStroke(1.dp, OmkarColors.TealPrimary.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${summary.customerCode} • ${summary.customerName}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LedgerMetricTile(
                            label = appString(R.string.p13_cust_feed_total_purchased),
                            value = formatRupees(summary.totalPurchasedAmount),
                            accentColor = OmkarColors.NavyInk,
                            containerColor = OmkarColors.PureWhite,
                            modifier = Modifier.weight(1f)
                        )
                        LedgerMetricTile(
                            label = appString(R.string.p13_cust_feed_outstanding_due),
                            value = formatRupees(summary.outstandingDueAmount),
                            accentColor = if (summary.outstandingDueAmount > BigDecimal.ZERO) OmkarColors.ErrorRed else OmkarColors.SuccessGreen,
                            containerColor = OmkarColors.PureWhite,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LedgerMetricTile(
                            label = appString(R.string.p13_cust_feed_paid_direct),
                            value = formatRupees(summary.totalPaidDirect),
                            accentColor = OmkarColors.TealPrimary,
                            containerColor = OmkarColors.PureWhite,
                            modifier = Modifier.weight(1f)
                        )
                        LedgerMetricTile(
                            label = appString(R.string.p13_cust_feed_bill_deducted),
                            value = formatRupees(summary.totalBillDeducted),
                            accentColor = OmkarColors.NavyMuted,
                            containerColor = OmkarColors.PureWhite,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (detail.payments.isNotEmpty()) {
            item {
                Text(
                    text = appString(R.string.p13_cust_feed_payments_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.NavyInk
                )
            }
            items(detail.payments, key = { it.paymentId }) { pay ->
                val isReversed = pay.status == FeedPaymentStatus.REVERSED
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
                            Text(
                                text = "${pay.paymentNumber} • ${formatRupees(pay.amount)}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isReversed) OmkarColors.NavyMuted else OmkarColors.SuccessGreen
                            )
                            Text(
                                text = "${DateTimeFormatterUtil.formatIndianDate(pay.paymentDate)} • ${paymentModeLabel(pay.paymentMode)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyMuted
                            )
                        }
                        Row {
                            TextButton(onClick = { onOpenPaymentReceiptPdf(pay.paymentId) }) {
                                Text(appString(R.string.p13_action_open_receipt_pdf))
                            }
                            if (!isReversed) {
                                TextButton(onClick = { onReversePayment(pay.paymentId) }) {
                                    Text(appString(R.string.p13_action_reverse_payment), color = OmkarColors.ErrorRed)
                                }
                            } else {
                                FeedStatusBadge(appString(R.string.p13_status_reversed), OmkarColors.ErrorBg, OmkarColors.ErrorRed)
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = appString(R.string.p13_cust_feed_orders_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = OmkarColors.NavyInk
            )
        }
        items(detail.entries, key = { it.entryId }) { entry ->
            Card(
                shape = RoundedCornerShape(12.dp),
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
                            text = "${DateTimeFormatterUtil.formatIndianDate(entry.dateIso)} • ${entry.referenceNumber}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.TealPrimary
                        )
                        Text(
                            text = "${appString(R.string.label_running_balance)}: ${formatRupees(entry.runningDueBalance)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.NavyInk
                        )
                    }
                    Text(
                        text = entry.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = OmkarColors.NavyInk
                    )
                }
            }
        }
        if (detail.orders.isNotEmpty()) {
            items(detail.orders, key = { "ord_${it.orderId}" }) { o ->
                OutlinedButton(
                    onClick = { onOpenOrderReceiptPdf(o.orderId) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("${appString(R.string.p13_action_open_receipt_pdf)} • ${o.orderNumber} (${formatRupees(o.totalAmount)})")
                }
            }
        }
        item { Spacer(modifier = Modifier.height(48.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeedSaleCreateDialog(
    products: List<FeedProduct>,
    customers: List<Customer>,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        customerId: Long,
        saleDate: String,
        items: List<FeedSaleLineInput>,
        mode: FeedSettlementMode,
        paidAtSale: BigDecimal,
        remarks: String?,
        paymentMethod: PaymentMode
    ) -> Unit
) {
    val activeProducts = remember(products) { products.filter { it.isActive && it.stockQuantity > 0.0 } }
    var selectedCustomer by remember { mutableStateOf<Customer?>(customers.firstOrNull()) }
    var showCustomerPicker by remember { mutableStateOf(false) }
    var dateIso by remember { mutableStateOf(DateTimeFormatterUtil.todayIsoDate()) }
    var showDatePicker by remember { mutableStateOf(false) }

    var selectedProduct by remember { mutableStateOf(activeProducts.firstOrNull()) }
    var lineQtyStr by remember { mutableStateOf("1") }
    var linePriceStr by remember { mutableStateOf(selectedProduct?.sellingPrice?.toPlainString() ?: "") }
    val cart = remember { mutableStateListOf<FeedSaleLineInput>() }

    // Exactly two payment options in the Feed Sales Form:
    // 1. DEDUCT_FROM_BILL (BILL_DEDUCTION)
    // 2. CASH_PAID (CASH_PAYMENT with Cash/UPI/Bank Transfer/Other sub-selector)
    var settlementMode by remember { mutableStateOf(FeedSettlementMode.DEDUCT_FROM_BILL) }
    var cashPaymentMethod by remember { mutableStateOf(PaymentMode.CASH) }
    var remarks by remember { mutableStateOf("") }

    val cartTotal = cart.fold(BigDecimal.ZERO) { acc, line ->
        acc.add(BigDecimal.valueOf(line.quantity).multiply(line.unitPrice))
    }.setScale(2, RoundingMode.HALF_UP)

    val selectedAvailableStock = selectedProduct?.let { prod ->
        val alreadyInCart = cart.filter { it.productId == prod.productId }.sumOf { it.quantity }
        (prod.stockQuantity - alreadyInCart).coerceAtLeast(0.0)
    } ?: 0.0
    val requestedQty = lineQtyStr.trim().toDoubleOrNull() ?: 0.0
    val isOversellLine = selectedProduct != null && requestedQty > selectedAvailableStock + 1e-6

    if (showCustomerPicker) {
        CustomerSelectorDialog(
            customers = customers,
            onSelect = {
                selectedCustomer = it
                showCustomerPicker = false
            },
            onDismiss = { showCustomerPicker = false }
        )
    }
    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = dateIso,
            onDateSelected = { dateIso = it },
            onDismiss = { showDatePicker = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.p13_action_new_sale), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showCustomerPicker = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("p13_sale_customer_btn")
                ) {
                    Icon(Icons.Rounded.PersonSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(selectedCustomer?.let { "${it.customerCode} • ${it.customerName}" } ?: appString(R.string.select_customer_label))
                }
                DatePickerFieldRow(
                    label = appString(R.string.p13_label_date),
                    isoDate = dateIso,
                    onClick = { showDatePicker = true },
                    testTag = "p13_sale_date_btn"
                )
                HorizontalDivider()
                Text(appString(R.string.p13_field_select_product), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    activeProducts.forEach { p ->
                        FilterChip(
                            selected = selectedProduct?.productId == p.productId,
                            onClick = {
                                selectedProduct = p
                                linePriceStr = p.sellingPrice.toPlainString()
                            },
                            label = { Text("${p.productName} (${formatFeedQty(p.stockQuantity)})") }
                        )
                    }
                }
                selectedProduct?.let { prod ->
                    Text(
                        text = appString(
                            R.string.r6_feed_available_stock_badge,
                            "${formatFeedQty(selectedAvailableStock)} ${feedUnitDisplayLabel(prod.unit)}"
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selectedAvailableStock > 0.0) OmkarColors.TealPrimary else OmkarColors.ErrorRed
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = lineQtyStr,
                        onValueChange = { lineQtyStr = it },
                        label = { Text(appString(R.string.p13_label_qty)) },
                        isError = isOversellLine,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = linePriceStr,
                        onValueChange = { linePriceStr = it },
                        label = { Text(appString(R.string.p13_label_rate)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        enabled = selectedProduct != null && requestedQty > 0.0 && !isOversellLine,
                        onClick = {
                            val p = selectedProduct ?: return@OutlinedButton
                            val q = lineQtyStr.trim().toDoubleOrNull() ?: 0.0
                            val rate = linePriceStr.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
                            if (q > 0.0 && rate > BigDecimal.ZERO && q <= selectedAvailableStock + 1e-6) {
                                cart.add(FeedSaleLineInput(p.productId, q, rate))
                            }
                        },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text(appString(R.string.p13_action_add_item))
                    }
                }
                if (isOversellLine) {
                    Text(
                        text = appString(R.string.r6_feed_oversell_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = OmkarColors.ErrorRed
                    )
                }
                if (cart.isNotEmpty()) {
                    Text(
                        text = appString(R.string.p13_sale_items_cart, cart.size) + " • ${formatRupees(cartTotal)}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.TealPrimary
                    )
                    cart.forEachIndexed { idx, line ->
                        val pName = activeProducts.firstOrNull { it.productId == line.productId }?.productName ?: "#${line.productId}"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$pName: ${formatFeedQty(line.quantity)} × ${formatRupees(line.unitPrice)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            TextButton(onClick = { cart.removeAt(idx) }) {
                                Text("×", color = OmkarColors.ErrorRed)
                            }
                        }
                    }
                }
                Text(appString(R.string.r6_feed_sale_payment_option_label), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = settlementMode == FeedSettlementMode.DEDUCT_FROM_BILL,
                        onClick = { settlementMode = FeedSettlementMode.DEDUCT_FROM_BILL },
                        label = { Text(appString(R.string.r6_feed_opt_bill_deduction)) }
                    )
                    FilterChip(
                        selected = settlementMode == FeedSettlementMode.CASH_PAID,
                        onClick = { settlementMode = FeedSettlementMode.CASH_PAID },
                        label = { Text(appString(R.string.r6_feed_opt_cash_payment)) }
                    )
                }
                if (settlementMode == FeedSettlementMode.CASH_PAID) {
                    Text(appString(R.string.r6_feed_payment_method_label), style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            PaymentMode.CASH,
                            PaymentMode.UPI,
                            PaymentMode.BANK_TRANSFER,
                            PaymentMode.OTHER
                        ).forEach { pm ->
                            FilterChip(
                                selected = cashPaymentMethod == pm,
                                onClick = { cashPaymentMethod = pm },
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
                enabled = !isBusy && selectedCustomer != null && cart.isNotEmpty(),
                onClick = {
                    val cust = selectedCustomer ?: return@Button
                    val paid = if (settlementMode == FeedSettlementMode.CASH_PAID) cartTotal else BigDecimal.ZERO
                    onSave(
                        cust.customerId,
                        dateIso,
                        cart.toList(),
                        settlementMode,
                        paid,
                        remarks.ifBlank { null },
                        cashPaymentMethod
                    )
                },
                modifier = Modifier.testTag("p13_save_sale_button")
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
fun CustomerFeedPaymentDialog(
    summary: FeedCustomerSummary,
    openOrders: List<FeedOrder>,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        dateIso: String,
        amount: BigDecimal,
        mode: PaymentMode,
        reference: String?,
        targetOrderId: Long?,
        remarks: String?
    ) -> Unit
) {
    var dateIso by remember { mutableStateOf(DateTimeFormatterUtil.todayIsoDate()) }
    var amountStr by remember { mutableStateOf(summary.outstandingDueAmount.toPlainString()) }
    var paymentMode by remember { mutableStateOf(PaymentMode.CASH) }
    var refNo by remember { mutableStateOf("") }
    var targetOrderId by remember { mutableStateOf<Long?>(null) }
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
        title = { Text(appString(R.string.p13_action_record_payment), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${summary.customerCode} • ${summary.customerName}\n${appString(R.string.p13_cust_feed_outstanding_due)}: ${formatRupees(summary.outstandingDueAmount)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = OmkarColors.NavyInk
                )
                DatePickerFieldRow(
                    label = appString(R.string.p13_label_date),
                    isoDate = dateIso,
                    onClick = { showDatePicker = true },
                    testTag = "p13_pay_date_btn"
                )
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it },
                    label = { Text(appString(R.string.p13_field_paid_amount)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("p13_pay_amount_input")
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(PaymentMode.CASH, PaymentMode.PHONEPE, PaymentMode.GOOGLE_PAY, PaymentMode.UPI).forEach { pm ->
                        FilterChip(
                            selected = paymentMode == pm,
                            onClick = { paymentMode = pm },
                            label = { Text(paymentModeLabel(pm)) }
                        )
                    }
                }
                if (openOrders.isNotEmpty()) {
                    Text(appString(R.string.p13_field_target_order), style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = targetOrderId == null,
                            onClick = { targetOrderId = null },
                            label = { Text(appString(R.string.p13_option_fifo)) }
                        )
                        openOrders.forEach { ord ->
                            FilterChip(
                                selected = targetOrderId == ord.orderId,
                                onClick = { targetOrderId = ord.orderId },
                                label = { Text("${ord.orderNumber} (${formatRupees(ord.pendingDueAmount)})") }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = refNo,
                    onValueChange = { refNo = it },
                    label = { Text(appString(R.string.p13_label_reference_no)) },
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
                    val amt = amountStr.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
                    onSave(dateIso, amt, paymentMode, refNo.ifBlank { null }, targetOrderId, remarks.ifBlank { null })
                },
                modifier = Modifier.testTag("p13_save_payment_button")
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(appString(R.string.action_cancel)) }
        }
    )
}
