package com.omkar.dairy.presentation.feed

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.data.receipt.PdfGenerator
import com.omkar.dairy.data.receipt.PdfPrintHelper
import com.omkar.dairy.data.receipt.WhatsAppShareHelper
import com.omkar.dairy.domain.model.AuditHistoryRecord
import com.omkar.dairy.domain.model.FeedPurchase
import com.omkar.dairy.domain.model.FeedReportData
import com.omkar.dairy.domain.model.FeedReportFilter
import com.omkar.dairy.domain.model.FeedReportType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.DatePickerFieldRow
import com.omkar.dairy.presentation.ledger.LedgerIsoDatePickerDialog
import com.omkar.dairy.presentation.ledger.LedgerMetricTile
import com.omkar.dairy.presentation.ledger.formatRupees
import com.omkar.dairy.presentation.ledger.paymentModeLabel
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.math.BigDecimal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeedReportsTab(
    filter: FeedReportFilter,
    reportData: FeedReportData?,
    isBusy: Boolean,
    onUpdateFilter: (FeedReportFilter) -> Unit,
    onRefresh: () -> Unit,
    onExportPdf: () -> Unit
) {
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }

    if (pickStart) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.startDate.ifBlank { DateTimeFormatterUtil.todayIsoDate() },
            onDateSelected = { onUpdateFilter(filter.copy(startDate = it)) },
            onDismiss = { pickStart = false }
        )
    }
    if (pickEnd) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.endDate.ifBlank { DateTimeFormatterUtil.todayIsoDate() },
            onDateSelected = { onUpdateFilter(filter.copy(endDate = it)) },
            onDismiss = { pickEnd = false }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p13_reports_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FeedReportType.entries.forEach { rt ->
                    FilterChip(
                        selected = filter.reportType == rt,
                        onClick = { onUpdateFilter(filter.copy(reportType = rt)) },
                        label = { Text(feedReportTypeLabel(rt)) },
                        modifier = Modifier.testTag("p13_report_type_${rt.name}")
                    )
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DatePickerFieldRow(
                    label = appString(R.string.p13_label_from_date),
                    isoDate = filter.startDate.ifBlank { DateTimeFormatterUtil.todayIsoDate() },
                    onClick = { pickStart = true },
                    testTag = "p13_rep_start_btn",
                    modifier = Modifier.weight(1f)
                )
                DatePickerFieldRow(
                    label = appString(R.string.p13_label_to_date),
                    isoDate = filter.endDate.ifBlank { DateTimeFormatterUtil.todayIsoDate() },
                    onClick = { pickEnd = true },
                    testTag = "p13_rep_end_btn",
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (filter.reportType == FeedReportType.STOCK_AND_LOW_STOCK) {
                    FilterChip(
                        selected = filter.lowStockOnly,
                        onClick = { onUpdateFilter(filter.copy(lowStockOnly = !filter.lowStockOnly)) },
                        label = { Text(appString(R.string.p13_filter_low_stock_only)) }
                    )
                }
                OutlinedButton(
                    onClick = {
                        onUpdateFilter(
                            filter.copy(startDate = "", endDate = "", lowStockOnly = false)
                        )
                    },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text(appString(R.string.p13_action_clear))
                }
                OutlinedButton(
                    onClick = onRefresh,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(appString(R.string.action_refresh))
                }
                Button(
                    enabled = !isBusy,
                    onClick = onExportPdf,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("p13_export_report_pdf_btn")
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(appString(R.string.p13_action_export_pdf))
                }
            }
        }

        reportData?.let { rep ->
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LedgerMetricTile(
                            label = appString(R.string.p13_kpi_inventory_value),
                            value = formatRupees(rep.totalInventoryValue),
                            accentColor = OmkarColors.TealPrimary,
                            containerColor = OmkarColors.MintSurface,
                            modifier = Modifier.weight(1f)
                        )
                        LedgerMetricTile(
                            label = appString(R.string.p13_kpi_cust_due),
                            value = formatRupees(rep.totalCustomerOutstanding),
                            accentColor = OmkarColors.ErrorRed,
                            containerColor = OmkarColors.MintSoftBackground,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LedgerMetricTile(
                            label = appString(R.string.p13_rep_sales),
                            value = formatRupees(rep.totalSalesAmount),
                            accentColor = OmkarColors.NavyInk,
                            containerColor = OmkarColors.MintSoftBackground,
                            modifier = Modifier.weight(1f)
                        )
                        LedgerMetricTile(
                            label = appString(R.string.p13_kpi_supp_payable),
                            value = formatRupees(rep.totalSupplierPayable),
                            accentColor = OmkarColors.WarningAmber,
                            containerColor = OmkarColors.WarningBg,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            when (rep.reportType) {
                FeedReportType.STOCK_AND_LOW_STOCK -> {
                    items(rep.products, key = { "rep_prod_${it.productId}" }) { p ->
                        ReportRowCard(
                            title = "${p.productCode} • ${p.productName}",
                            subtitle = "${feedCategoryLabel(p.category)} • ${appString(R.string.p13_label_stock)}: ${formatFeedQty(p.stockQuantity)} ${feedUnitDisplayLabel(p.unit)}",
                            trailing = formatRupees(p.inventoryValue)
                        )
                    }
                }
                FeedReportType.SALES_SUMMARY -> {
                    items(rep.orders, key = { "rep_ord_${it.orderId}" }) { o ->
                        ReportRowCard(
                            title = "${o.orderNumber} • ${o.customerNameSnapshot}",
                            subtitle = "${DateTimeFormatterUtil.formatIndianDate(o.saleDate)} • ${feedSettlementDisplayLabel(o.settlementMode)}",
                            trailing = "${formatRupees(o.totalAmount)} (${appString(R.string.p13_status_due)}: ${formatRupees(o.pendingDueAmount)})"
                        )
                    }
                }
                FeedReportType.PURCHASE_SUPPLIER_PAYABLE -> {
                    items(rep.purchases, key = { "rep_pur_${it.purchaseId}" }) { p ->
                        ReportRowCard(
                            title = "${p.purchaseNumber} • ${p.supplierName}",
                            subtitle = "${DateTimeFormatterUtil.formatIndianDate(p.purchaseDate)} • ${appString(R.string.p13_label_paid)}: ${formatRupees(p.paidAmount)}",
                            trailing = "${appString(R.string.p13_label_payable)}: ${formatRupees(p.pendingAmount)}"
                        )
                    }
                }
                FeedReportType.CUSTOMER_OUTSTANDING -> {
                    items(rep.customerSummaries, key = { "rep_cust_${it.customerId}" }) { c ->
                        ReportRowCard(
                            title = "${c.customerCode} • ${c.customerName}",
                            subtitle = "${appString(R.string.p13_cust_feed_total_purchased)}: ${formatRupees(c.totalPurchasedAmount)}",
                            trailing = formatRupees(c.outstandingDueAmount)
                        )
                    }
                }
                FeedReportType.STOCK_MOVEMENTS -> {
                    items(rep.movements, key = { "rep_mov_${it.movementId}" }) { m ->
                        ReportRowCard(
                            title = m.productNameSnapshot,
                            subtitle = "${DateTimeFormatterUtil.formatIndianDate(m.movementDate)} • ${feedMovementDisplayLabel(m.movementType)}",
                            trailing = "${if (m.quantityDelta > 0) "+" else ""}${formatFeedQty(m.quantityDelta)} -> ${formatFeedQty(m.stockAfter)}"
                        )
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(64.dp)) }
    }
}

@Composable
private fun ReportRowCard(
    title: String,
    subtitle: String,
    trailing: String
) {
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
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.NavyInk
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = OmkarColors.NavyMuted
                )
            }
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = OmkarColors.TealPrimary
            )
        }
    }
}

@Composable
fun FeedAuditHistoryTab(audits: List<AuditHistoryRecord>) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p13_audit_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (audits.isEmpty()) {
            item { FeedEmptyCard(appString(R.string.p13_empty_audit), "p13_audit_empty") }
        } else {
            items(audits, key = { it.auditId }) { a ->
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
                                text = a.recordTitle ?: a.recordId,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            Text(
                                text = "${DateTimeFormatterUtil.formatIndianDate(a.actionDate)} ${a.actionTime}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OmkarColors.NavyMuted
                            )
                        }
                        a.diffSummary?.takeIf { it.isNotBlank() }?.let { diff ->
                            Text(
                                text = diff,
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.TealPrimary
                            )
                        }
                        Text(
                            text = "${a.actionType} • ${a.performedBy}" +
                                (a.reasonOrRemark?.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = OmkarColors.NavyMuted
                        )
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(64.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupplierPurchasePaymentDialog(
    purchase: FeedPurchase,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (BigDecimal, PaymentMode, String, String?) -> Unit
) {
    var amountStr by remember(purchase) { mutableStateOf(purchase.pendingAmount.toPlainString()) }
    var paymentMode by remember { mutableStateOf(PaymentMode.CASH) }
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
        title = { Text(appString(R.string.p13_action_pay_supplier), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${purchase.purchaseNumber} • ${purchase.supplierName}\n${appString(R.string.p13_label_payable)}: ${formatRupees(purchase.pendingAmount)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OmkarColors.NavyInk
                )
                DatePickerFieldRow(
                    label = appString(R.string.p13_label_date),
                    isoDate = dateIso,
                    onClick = { showDatePicker = true },
                    testTag = "p13_supp_pay_date_btn"
                )
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it },
                    label = { Text(appString(R.string.p13_field_paid_amount)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(PaymentMode.CASH, PaymentMode.UPI, PaymentMode.BANK_TRANSFER).forEach { pm ->
                        FilterChip(
                            selected = paymentMode == pm,
                            onClick = { paymentMode = pm },
                            label = { Text(paymentModeLabel(pm)) }
                        )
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
                enabled = !isBusy,
                onClick = {
                    val amt = amountStr.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
                    onSave(amt, paymentMode, dateIso, remarks.ifBlank { null })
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
fun FeedReportPdfPreviewDialog(
    pdfFile: File,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var bitmaps by remember(pdfFile) { mutableStateOf<List<Bitmap>>(emptyList()) }
    LaunchedEffect(pdfFile) {
        bitmaps = withContext(Dispatchers.IO) {
            PdfGenerator.renderPdfPagesToBitmaps(pdfFile)
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(pdfFile).use { input -> input.copyTo(out) }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pdfFile.name, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { saveLauncher.launch(pdfFile.name) }) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.action_save_pdf))
                    }
                    OutlinedButton(onClick = {
                        WhatsAppShareHelper.sharePdf(context, pdfFile, pdfFile.name, preferWhatsApp = false)
                    }) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.action_share_pdf))
                    }
                    OutlinedButton(onClick = {
                        PdfPrintHelper.printPdfFile(context, pdfFile, pdfFile.name)
                    }) {
                        Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.action_print_pdf))
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(bitmaps) { idx, bmp ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, OmkarColors.DividerStroke)
                        ) {
                            Column {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "${pdfFile.name} page ${idx + 1}",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat())
                                )
                                Text(
                                    text = "${idx + 1} / ${bitmaps.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(OmkarColors.MintSoftBackground)
                                        .padding(6.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(appString(R.string.action_ok))
            }
        }
    )
}
