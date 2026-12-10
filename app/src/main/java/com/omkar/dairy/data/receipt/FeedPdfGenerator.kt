package com.omkar.dairy.data.receipt

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedCustomerPayment
import com.omkar.dairy.domain.model.FeedMovementType
import com.omkar.dairy.domain.model.FeedOrder
import com.omkar.dairy.domain.model.FeedOrderStatus
import com.omkar.dairy.domain.model.FeedPaymentStatus
import com.omkar.dairy.domain.model.FeedPurchaseStatus
import com.omkar.dairy.domain.model.FeedReportData
import com.omkar.dairy.domain.model.FeedReportType
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.usecase.IndianMoneyWords
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.util.Locale

/**
 * Offline native Android PdfDocument generator for Phase 13 Animal Feed (पशुखाद्य):
 * - Customer Feed Sale Receipt (OMK-FEED)
 * - Customer Feed Payment Receipt (OMK-FPAY)
 * - 5 Animal Feed Reports with 2-pass "Page X of Y" pagination
 *
 * Visual style: Pure white background, teal-green (#0D7377) accents, dark navy (#0F2942) ink,
 * embedded Devanagari font + Rupee (₹) glyph fallback.
 */
class FeedPdfGenerator(private val context: Context) {

    companion object {
        const val PAGE_WIDTH = 595
        const val PAGE_HEIGHT = 842
        private const val MARGIN = 32f
        private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN * 2)
        private const val BOTTOM_LIMIT = PAGE_HEIGHT - 64f

        private const val COLOR_NAVY = 0xFF0F2942.toInt()
        private const val COLOR_MUTED = 0xFF475E75.toInt()
        private const val COLOR_TEAL = 0xFF0D7377.toInt()
        private const val COLOR_TEAL_LIGHT = 0xFFE6F4F1.toInt()
        private const val COLOR_BORDER = 0xFFCBD5E1.toInt()
        private const val COLOR_ROW_ALT = 0xFFF8FAFC.toInt()
        private const val COLOR_AMBER = 0xFFB45309.toInt()
        private const val COLOR_AMBER_BG = 0xFFFEF3C7.toInt()
        private const val COLOR_RED = 0xFFB91C1C.toInt()
        private const val COLOR_RED_BG = 0xFFFEE2E2.toInt()
    }

    private val baseTypeface: Typeface by lazy {
        runCatching { ResourcesCompat.getFont(context, R.font.noto_sans_devanagari) }
            .getOrNull() ?: Typeface.DEFAULT
    }

    private val boldTypeface: Typeface by lazy {
        runCatching { Typeface.create(baseTypeface, Typeface.BOLD) }
            .getOrElse { Typeface.DEFAULT_BOLD }
    }

    private val symbolFallbackTypeface: Typeface = Typeface.DEFAULT

    private fun newPaint(
        size: Float = 9.5f,
        color: Int = COLOR_NAVY,
        bold: Boolean = false,
        align: Paint.Align = Paint.Align.LEFT
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) boldTypeface else baseTypeface
        textAlign = align
    }

    private fun linePaint(color: Int = COLOR_BORDER, width: Float = 0.8f): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        strokeWidth = width
        style = Paint.Style.STROKE
    }

    private fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private data class ColumnSpec(
        val title: String,
        val widthFraction: Float,
        val align: Paint.Align = Paint.Align.LEFT
    )

    // --- 1. Feed Sale Receipt PDF ---

    fun generateFeedSaleReceiptPdf(
        file: File,
        receiptNumber: String,
        dairyProfile: DairyProfile?,
        customer: Customer,
        order: FeedOrder,
        language: AppLanguage
    ): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "पशुखाद्य विक्री पावती" else "ANIMAL FEED SALE RECEIPT"
        val dateDisplay = DateTimeFormatterUtil.formatIndianDate(order.saleDate)
        val tsLabel = DateTimeFormatterUtil.formatTimestamp(System.currentTimeMillis(), language.code)

        return generateTwoPassPdf(
            file = file,
            dairyProfile = dairyProfile,
            docTitle = title,
            receiptOrRangeLabel = "${if (isMr) "पावती क्र." else "Receipt No"}: $receiptNumber  •  ${if (isMr) "बिल क्र." else "Order"}: ${order.orderNumber}",
            dateOrTimestampLabel = "${if (isMr) "दिनांक" else "Date"}: $dateDisplay  •  $tsLabel",
            isMr = isMr
        ) { b ->
            if (order.status == FeedOrderStatus.CANCELLED) {
                b.ensureSpace(34f)
                if (!b.dryRun) {
                    val banner = RectF(MARGIN, b.y, PAGE_WIDTH - MARGIN, b.y + 26f)
                    b.canvas.drawRoundRect(banner, 6f, 6f, fillPaint(COLOR_RED_BG))
                    b.canvas.drawRoundRect(banner, 6f, 6f, linePaint(COLOR_RED, 1f))
                    drawMixedText(
                        b.canvas,
                        if (isMr) "ही विक्री नोंद रद्द (CANCELLED) केली आहे" else "THIS FEED SALE ORDER IS CANCELLED",
                        PAGE_WIDTH / 2f,
                        b.y + 17f,
                        newPaint(9.5f, COLOR_RED, bold = true, align = Paint.Align.CENTER)
                    )
                }
                b.y += 34f
            }

            b.ensureSpace(108f)
            if (!b.dryRun) {
                b.y = drawKeyValueGrid(
                    canvas = b.canvas,
                    yStart = b.y,
                    title = if (isMr) "ग्राहक व बिल तपशील" else "Customer & Order Details",
                    pairs = listOf(
                        (if (isMr) "ग्राहक नाव" else "Customer") to customer.customerName,
                        (if (isMr) "ग्राहक कोड" else "Code") to customer.customerCode,
                        (if (isMr) "मोबाईल" else "Mobile") to customer.mobileNumber,
                        (if (isMr) "गाव" else "Village") to customer.village.ifBlank { "-" },
                        (if (isMr) "बिल क्रमांक" else "Order No") to order.orderNumber,
                        (if (isMr) "सेटलमेंट प्रकार" else "Settlement") to settlementLabel(order.settlementMode, isMr)
                    )
                ) + 12f
            } else {
                b.y += 108f
            }

            val cols = listOf(
                ColumnSpec(if (isMr) "#" else "#", 0.07f, Paint.Align.LEFT),
                ColumnSpec(if (isMr) "पशुखाद्य नाव" else "Feed Item", 0.37f, Paint.Align.LEFT),
                ColumnSpec(if (isMr) "एकक" else "Unit", 0.12f, Paint.Align.LEFT),
                ColumnSpec(if (isMr) "प्रमाण" else "Qty", 0.12f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "दर" else "Rate", 0.15f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "रक्कम" else "Amount", 0.17f, Paint.Align.RIGHT)
            )
            b.ensureSpace(44f)
            if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f

            order.items.forEachIndexed { idx, item ->
                b.ensureSpace(22f) {
                    if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f
                }
                if (!b.dryRun) {
                    b.y = drawTableRow(
                        canvas = b.canvas,
                        y = b.y,
                        cols = cols,
                        values = listOf(
                            "${idx + 1}",
                            item.productNameSnapshot,
                            unitLabel(item.unitSnapshot, isMr),
                            formatQty(item.quantity),
                            rupeeStr(item.unitPrice),
                            rupeeStr(item.lineTotal)
                        ),
                        alt = idx % 2 == 1
                    )
                } else {
                    b.y += 20f
                }
            }

            b.ensureSpace(26f)
            if (!b.dryRun) {
                b.y = drawTableTotalRow(
                    canvas = b.canvas,
                    y = b.y,
                    cols = cols,
                    values = listOf(
                        "",
                        if (isMr) "एकूण" else "TOTAL",
                        "",
                        formatQty(order.items.sumOf { it.quantity }),
                        "",
                        rupeeStr(order.totalAmount)
                    )
                ) + 12f
            } else {
                b.y += 34f
            }

            b.ensureSpace(120f)
            if (!b.dryRun) {
                b.y = drawKeyValueGrid(
                    canvas = b.canvas,
                    yStart = b.y,
                    title = if (isMr) "रक्कम व बाकी तपशील" else "Settlement Breakdown",
                    pairs = listOf(
                        (if (isMr) "एकूण बिल रक्कम" else "Total Bill Amount") to rupeeStr(order.totalAmount),
                        (if (isMr) "विक्रीवेळी रोख / जमा" else "Paid at Sale") to rupeeStr(order.paidAtSaleAmount),
                        (if (isMr) "नंतर जमा पेमेंट" else "Paid Later") to rupeeStr(order.paidLaterAmount),
                        (if (isMr) "दूध बिलातून कपात" else "Deducted From Bill") to rupeeStr(order.billDeductedAmount),
                        (if (isMr) "उर्वरित येणे बाकी" else "Pending Due") to rupeeStr(order.pendingDueAmount),
                        (if (isMr) "शेरा" else "Remarks") to (order.remarks?.takeIf { it.isNotBlank() } ?: "-")
                    )
                ) + 12f
            } else {
                b.y += 120f
            }

            b.ensureSpace(64f)
            if (!b.dryRun) {
                val highlightColor = if (order.pendingDueAmount > BigDecimal.ZERO) COLOR_AMBER_BG else COLOR_TEAL_LIGHT
                val borderColor = if (order.pendingDueAmount > BigDecimal.ZERO) COLOR_AMBER else COLOR_TEAL
                val box = RectF(MARGIN, b.y, PAGE_WIDTH - MARGIN, b.y + 56f)
                b.canvas.drawRoundRect(box, 8f, 8f, fillPaint(highlightColor))
                b.canvas.drawRoundRect(box, 8f, 8f, linePaint(borderColor, 1f))
                drawMixedText(
                    b.canvas,
                    if (isMr) "एकूण रक्कम (अक्षरी):" else "Total Amount in Words:",
                    MARGIN + 12f,
                    b.y + 19f,
                    newPaint(8.8f, borderColor, bold = true)
                )
                drawMixedText(
                    b.canvas,
                    rupeeStr(order.totalAmount),
                    PAGE_WIDTH - MARGIN - 12f,
                    b.y + 22f,
                    newPaint(14f, borderColor, bold = true, align = Paint.Align.RIGHT)
                )
                drawMixedText(
                    b.canvas,
                    clipText(IndianMoneyWords.toWords(order.totalAmount, language), newPaint(8.8f, COLOR_NAVY), CONTENT_WIDTH - 24f),
                    MARGIN + 12f,
                    b.y + 40f,
                    newPaint(8.8f, COLOR_NAVY)
                )
                b.y += 64f
            } else {
                b.y += 64f
            }
        }
    }

    // --- 2. Feed Payment Receipt PDF ---

    fun generateFeedPaymentReceiptPdf(
        file: File,
        receiptNumber: String,
        dairyProfile: DairyProfile?,
        customer: Customer,
        payment: FeedCustomerPayment,
        remainingDueAfterPayment: BigDecimal,
        language: AppLanguage
    ): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "पशुखाद्य पेमेंट पावती" else "ANIMAL FEED PAYMENT RECEIPT"
        val dateDisplay = DateTimeFormatterUtil.formatIndianDate(payment.paymentDate)
        val tsLabel = DateTimeFormatterUtil.formatTimestamp(System.currentTimeMillis(), language.code)

        return generateTwoPassPdf(
            file = file,
            dairyProfile = dairyProfile,
            docTitle = title,
            receiptOrRangeLabel = "${if (isMr) "पावती क्र." else "Receipt No"}: $receiptNumber  •  ${if (isMr) "पेमेंट क्र." else "Payment"}: ${payment.paymentNumber}",
            dateOrTimestampLabel = "${if (isMr) "दिनांक" else "Date"}: $dateDisplay  •  $tsLabel",
            isMr = isMr
        ) { b ->
            if (payment.status == FeedPaymentStatus.REVERSED) {
                b.ensureSpace(34f)
                if (!b.dryRun) {
                    val banner = RectF(MARGIN, b.y, PAGE_WIDTH - MARGIN, b.y + 26f)
                    b.canvas.drawRoundRect(banner, 6f, 6f, fillPaint(COLOR_RED_BG))
                    b.canvas.drawRoundRect(banner, 6f, 6f, linePaint(COLOR_RED, 1f))
                    drawMixedText(
                        b.canvas,
                        if (isMr) "हे पेमेंट उलट (REVERSED) केले आहे" else "THIS FEED PAYMENT IS REVERSED",
                        PAGE_WIDTH / 2f,
                        b.y + 17f,
                        newPaint(9.5f, COLOR_RED, bold = true, align = Paint.Align.CENTER)
                    )
                }
                b.y += 34f
            }

            b.ensureSpace(140f)
            if (!b.dryRun) {
                b.y = drawKeyValueGrid(
                    canvas = b.canvas,
                    yStart = b.y,
                    title = if (isMr) "पेमेंट तपशील" else "Payment Receipt Details",
                    pairs = listOf(
                        (if (isMr) "ग्राहक नाव" else "Customer") to customer.customerName,
                        (if (isMr) "ग्राहक कोड" else "Code") to customer.customerCode,
                        (if (isMr) "मोबाईल" else "Mobile") to customer.mobileNumber,
                        (if (isMr) "पेमेंट क्रमांक" else "Payment No") to payment.paymentNumber,
                        (if (isMr) "पेमेंट दिनांक" else "Payment Date") to dateDisplay,
                        (if (isMr) "पेमेंट पद्धत" else "Payment Mode") to paymentModeText(payment.paymentMode, isMr),
                        (if (isMr) "संदर्भ क्रमांक" else "Reference No") to (payment.referenceNumber?.takeIf { it.isNotBlank() } ?: "-"),
                        (if (isMr) "शेरा" else "Remarks") to (payment.remarks?.takeIf { it.isNotBlank() } ?: "-")
                    )
                ) + 14f
            } else {
                b.y += 140f
            }

            b.ensureSpace(92f)
            if (!b.dryRun) {
                val box = RectF(MARGIN, b.y, PAGE_WIDTH - MARGIN, b.y + 82f)
                b.canvas.drawRoundRect(box, 8f, 8f, fillPaint(COLOR_TEAL_LIGHT))
                b.canvas.drawRoundRect(box, 8f, 8f, linePaint(COLOR_TEAL, 1.2f))
                drawMixedText(
                    b.canvas,
                    if (isMr) "मिळालेली पशुखाद्य पेमेंट रक्कम" else "FEED PAYMENT RECEIVED",
                    MARGIN + 14f,
                    b.y + 22f,
                    newPaint(10f, COLOR_TEAL, bold = true)
                )
                drawMixedText(
                    b.canvas,
                    rupeeStr(payment.amount),
                    PAGE_WIDTH - MARGIN - 14f,
                    b.y + 26f,
                    newPaint(16f, COLOR_TEAL, bold = true, align = Paint.Align.RIGHT)
                )
                drawMixedText(
                    b.canvas,
                    clipText(IndianMoneyWords.toWords(payment.amount, language), newPaint(9f, COLOR_NAVY), CONTENT_WIDTH - 28f),
                    MARGIN + 14f,
                    b.y + 46f,
                    newPaint(9f, COLOR_NAVY)
                )
                drawMixedText(
                    b.canvas,
                    "${if (isMr) "पेमेंटनंतर उर्वरित पशुखाद्य येणे बाकी" else "Remaining Feed Due Balance"}: ${rupeeStr(remainingDueAfterPayment)}",
                    MARGIN + 14f,
                    b.y + 68f,
                    newPaint(9.5f, COLOR_NAVY, bold = true)
                )
                b.y += 92f
            } else {
                b.y += 92f
            }
        }
    }

    // --- 3. Animal Feed Reports PDF ---

    fun generateFeedReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: FeedReportData,
        language: AppLanguage
    ): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val title = reportTypeTitle(report.reportType, isMr)
        val rangeLabel = if (report.startDate.isBlank() && report.endDate.isBlank()) {
            if (isMr) "कालावधी: सर्व उपलब्ध नोंदी" else "Period: All Available Records"
        } else {
            val s = if (report.startDate.isNotBlank()) DateTimeFormatterUtil.formatIndianDate(report.startDate) else "-"
            val e = if (report.endDate.isNotBlank()) DateTimeFormatterUtil.formatIndianDate(report.endDate) else "-"
            "${if (isMr) "कालावधी" else "Period"}: $s - $e"
        }
        val tsLabel = DateTimeFormatterUtil.formatTimestamp(System.currentTimeMillis(), language.code)

        return generateTwoPassPdf(
            file = file,
            dairyProfile = dairyProfile,
            docTitle = title,
            receiptOrRangeLabel = rangeLabel,
            dateOrTimestampLabel = "${if (isMr) "तयार केले" else "Generated"}: $tsLabel",
            isMr = isMr
        ) { b ->
            b.ensureSpace(92f)
            if (!b.dryRun) {
                b.y = drawKeyValueGrid(
                    canvas = b.canvas,
                    yStart = b.y,
                    title = if (isMr) "सारांश" else "Report Summary",
                    pairs = listOf(
                        (if (isMr) "एकूण साठा मूल्य" else "Inventory Value") to rupeeStr(report.totalInventoryValue),
                        (if (isMr) "कमी साठा उत्पादने" else "Low Stock Products") to "${report.lowStockCount}",
                        (if (isMr) "एकूण विक्री" else "Total Sales") to rupeeStr(report.totalSalesAmount),
                        (if (isMr) "ग्राहक येणे बाकी" else "Customer Outstanding") to rupeeStr(report.totalCustomerOutstanding),
                        (if (isMr) "एकूण खरेदी" else "Total Purchases") to rupeeStr(report.totalPurchaseAmount),
                        (if (isMr) "पुरवठादार देय" else "Supplier Payable") to rupeeStr(report.totalSupplierPayable)
                    )
                ) + 12f
            } else {
                b.y += 92f
            }

            when (report.reportType) {
                FeedReportType.STOCK_AND_LOW_STOCK -> renderStockTable(b, report, isMr)
                FeedReportType.SALES_SUMMARY -> renderSalesTable(b, report, isMr)
                FeedReportType.PURCHASE_SUPPLIER_PAYABLE -> renderPurchasesTable(b, report, isMr)
                FeedReportType.CUSTOMER_OUTSTANDING -> renderCustomerOutstandingTable(b, report, isMr)
                FeedReportType.STOCK_MOVEMENTS -> renderMovementsTable(b, report, isMr)
            }
        }
    }

    private fun renderStockTable(b: PagedBuilder, report: FeedReportData, isMr: Boolean) {
        val cols = listOf(
            ColumnSpec(if (isMr) "कोड" else "Code", 0.14f),
            ColumnSpec(if (isMr) "उत्पादन नाव" else "Product Name", 0.30f),
            ColumnSpec(if (isMr) "प्रकार" else "Category", 0.16f),
            ColumnSpec(if (isMr) "साठा" else "Stock", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "खरेदी/विक्री" else "Buy / Sell", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "साठा मूल्य" else "Value", 0.12f, Paint.Align.RIGHT)
        )
        b.ensureSpace(44f)
        if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f
        if (report.products.isEmpty()) {
            b.ensureSpace(28f)
            if (!b.dryRun) b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "उत्पादने उपलब्ध नाहीत" else "No feed products found") else b.y += 28f
            return
        }
        report.products.forEachIndexed { idx, p ->
            b.ensureSpace(22f) {
                if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f
            }
            val lowMarker = if (p.isLowStock) " (!)" else ""
            if (!b.dryRun) {
                b.y = drawTableRow(
                    canvas = b.canvas,
                    y = b.y,
                    cols = cols,
                    values = listOf(
                        p.productCode,
                        p.productName + lowMarker,
                        categoryLabel(p.category, isMr),
                        "${formatQty(p.stockQuantity)} ${unitLabel(p.unit, isMr)}",
                        "${p.sellingPrice.toPlainString()}",
                        rupeeStr(p.inventoryValue)
                    ),
                    alt = idx % 2 == 1
                )
            } else {
                b.y += 20f
            }
        }
    }

    private fun renderSalesTable(b: PagedBuilder, report: FeedReportData, isMr: Boolean) {
        val cols = listOf(
            ColumnSpec(if (isMr) "दिनांक" else "Date", 0.14f),
            ColumnSpec(if (isMr) "बिल क्र." else "Order No", 0.18f),
            ColumnSpec(if (isMr) "ग्राहक" else "Customer", 0.24f),
            ColumnSpec(if (isMr) "सेटलमेंट" else "Mode", 0.14f),
            ColumnSpec(if (isMr) "एकूण" else "Total", 0.15f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "बाकी" else "Pending", 0.15f, Paint.Align.RIGHT)
        )
        b.ensureSpace(44f)
        if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f
        if (report.orders.isEmpty()) {
            b.ensureSpace(28f)
            if (!b.dryRun) b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "विक्री नोंदी नाहीत" else "No feed sales in selected range") else b.y += 28f
            return
        }
        report.orders.forEachIndexed { idx, o ->
            b.ensureSpace(22f) {
                if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f
            }
            if (!b.dryRun) {
                b.y = drawTableRow(
                    canvas = b.canvas,
                    y = b.y,
                    cols = cols,
                    values = listOf(
                        DateTimeFormatterUtil.formatIndianDate(o.saleDate),
                        o.orderNumber,
                        "${o.customerCodeSnapshot} ${o.customerNameSnapshot}",
                        settlementShort(o.settlementMode, isMr),
                        rupeeStr(o.totalAmount),
                        rupeeStr(o.pendingDueAmount)
                    ),
                    alt = idx % 2 == 1
                )
            } else {
                b.y += 20f
            }
        }
    }

    private fun renderPurchasesTable(b: PagedBuilder, report: FeedReportData, isMr: Boolean) {
        val cols = listOf(
            ColumnSpec(if (isMr) "दिनांक" else "Date", 0.14f),
            ColumnSpec(if (isMr) "खरेदी क्र." else "Purchase No", 0.18f),
            ColumnSpec(if (isMr) "पुरवठादार" else "Supplier", 0.24f),
            ColumnSpec(if (isMr) "एकूण" else "Total", 0.15f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "दिलेले" else "Paid", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "देय बाकी" else "Payable", 0.15f, Paint.Align.RIGHT)
        )
        b.ensureSpace(44f)
        if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f
        if (report.purchases.isEmpty()) {
            b.ensureSpace(28f)
            if (!b.dryRun) b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "खरेदी नोंदी नाहीत" else "No feed purchases found") else b.y += 28f
            return
        }
        report.purchases.forEachIndexed { idx, p ->
            b.ensureSpace(22f) {
                if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f
            }
            val statusTag = if (p.status == FeedPurchaseStatus.CANCELLED) " [X]" else ""
            if (!b.dryRun) {
                b.y = drawTableRow(
                    canvas = b.canvas,
                    y = b.y,
                    cols = cols,
                    values = listOf(
                        DateTimeFormatterUtil.formatIndianDate(p.purchaseDate),
                        p.purchaseNumber + statusTag,
                        p.supplierName,
                        rupeeStr(p.totalAmount),
                        rupeeStr(p.paidAmount),
                        rupeeStr(p.pendingAmount)
                    ),
                    alt = idx % 2 == 1
                )
            } else {
                b.y += 20f
            }
        }
    }

    private fun renderCustomerOutstandingTable(b: PagedBuilder, report: FeedReportData, isMr: Boolean) {
        val cols = listOf(
            ColumnSpec(if (isMr) "ग्राहक" else "Customer", 0.28f),
            ColumnSpec(if (isMr) "एकूण खरेदी" else "Purchased", 0.18f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "थेट जमा" else "Paid Direct", 0.18f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "बिल कपात" else "Bill Deduct", 0.18f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "येणे बाकी" else "Due", 0.18f, Paint.Align.RIGHT)
        )
        b.ensureSpace(44f)
        if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f
        if (report.customerSummaries.isEmpty()) {
            b.ensureSpace(28f)
            if (!b.dryRun) b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "ग्राहक येणे बाकी नाही" else "No customer feed dues") else b.y += 28f
            return
        }
        report.customerSummaries.forEachIndexed { idx, c ->
            b.ensureSpace(22f) {
                if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f
            }
            if (!b.dryRun) {
                b.y = drawTableRow(
                    canvas = b.canvas,
                    y = b.y,
                    cols = cols,
                    values = listOf(
                        "${c.customerCode} ${c.customerName}",
                        rupeeStr(c.totalPurchasedAmount),
                        rupeeStr(c.totalPaidDirect),
                        rupeeStr(c.totalBillDeducted),
                        rupeeStr(c.outstandingDueAmount)
                    ),
                    alt = idx % 2 == 1
                )
            } else {
                b.y += 20f
            }
        }
    }

    private fun renderMovementsTable(b: PagedBuilder, report: FeedReportData, isMr: Boolean) {
        val cols = listOf(
            ColumnSpec(if (isMr) "दिनांक" else "Date", 0.14f),
            ColumnSpec(if (isMr) "उत्पादन" else "Product", 0.26f),
            ColumnSpec(if (isMr) "प्रकार" else "Movement", 0.22f),
            ColumnSpec(if (isMr) "बदल" else "Delta", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "नवीन साठा" else "After", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "संदर्भ" else "Ref", 0.10f, Paint.Align.RIGHT)
        )
        b.ensureSpace(44f)
        if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f
        if (report.movements.isEmpty()) {
            b.ensureSpace(28f)
            if (!b.dryRun) b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "साठा हालचाली नाहीत" else "No stock movements found") else b.y += 28f
            return
        }
        report.movements.forEachIndexed { idx, m ->
            b.ensureSpace(22f) {
                if (!b.dryRun) b.y = drawTableHeader(b.canvas, b.y, cols) else b.y += 22f
            }
            val sign = if (m.quantityDelta > 0) "+" else ""
            if (!b.dryRun) {
                b.y = drawTableRow(
                    canvas = b.canvas,
                    y = b.y,
                    cols = cols,
                    values = listOf(
                        DateTimeFormatterUtil.formatIndianDate(m.movementDate),
                        m.productNameSnapshot,
                        movementLabel(m.movementType, isMr),
                        "$sign${formatQty(m.quantityDelta)}",
                        formatQty(m.stockAfter),
                        m.referenceId?.toString() ?: "-"
                    ),
                    alt = idx % 2 == 1
                )
            } else {
                b.y += 20f
            }
        }
    }

    // --- Two-pass Paged Builder ---

    private inner class PagedBuilder(
        private val dairyProfile: DairyProfile?,
        private val title: String,
        private val receiptOrRangeLabel: String,
        private val dateOrTimestampLabel: String,
        private val isMr: Boolean,
        val dryRun: Boolean,
        private val totalPagesKnown: Int,
        private val doc: PdfDocument?
    ) {
        var pageCount: Int = 0
            private set
        private var currentPage: PdfDocument.Page? = null
        var canvas: Canvas = Canvas()
        var y: Float = 0f

        fun startFirstPage() {
            pageCount = 1
            if (!dryRun) {
                val page = requireNotNull(doc).startPage(
                    PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
                )
                currentPage = page
                canvas = page.canvas
                canvas.drawColor(Color.WHITE)
            } else {
                canvas = Canvas()
            }
            y = drawDocumentHeader(
                canvas = canvas,
                dairyProfile = dairyProfile,
                docTitle = title,
                subLeft = receiptOrRangeLabel,
                subRight = dateOrTimestampLabel,
                isMr = isMr,
                dryRun = dryRun
            )
        }

        fun ensureSpace(neededHeight: Float, onNewPage: (() -> Unit)? = null) {
            if (y + neededHeight <= BOTTOM_LIMIT) return
            if (!dryRun) {
                val pdfDoc = requireNotNull(doc)
                currentPage?.let { page ->
                    drawPageFooter(page.canvas, pageCount, totalPagesKnown, dairyProfile, isMr)
                    pdfDoc.finishPage(page)
                }
                pageCount += 1
                val nextPage = pdfDoc.startPage(
                    PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageCount).create()
                )
                currentPage = nextPage
                canvas = nextPage.canvas
                canvas.drawColor(Color.WHITE)
            } else {
                pageCount += 1
            }
            y = drawContinuationHeader(canvas, title, receiptOrRangeLabel)
            onNewPage?.invoke()
        }

        fun finishAndWrite(file: File): Boolean {
            val pdfDoc = requireNotNull(doc)
            currentPage?.let { page ->
                drawPageFooter(page.canvas, pageCount, totalPagesKnown, dairyProfile, isMr)
                pdfDoc.finishPage(page)
            }
            currentPage = null
            return writeDocument(pdfDoc, file)
        }
    }

    private fun generateTwoPassPdf(
        file: File,
        dairyProfile: DairyProfile?,
        docTitle: String,
        receiptOrRangeLabel: String,
        dateOrTimestampLabel: String,
        isMr: Boolean,
        render: (PagedBuilder) -> Unit
    ): Boolean {
        val dry = PagedBuilder(
            dairyProfile = dairyProfile,
            title = docTitle,
            receiptOrRangeLabel = receiptOrRangeLabel,
            dateOrTimestampLabel = dateOrTimestampLabel,
            isMr = isMr,
            dryRun = true,
            totalPagesKnown = 1,
            doc = null
        )
        dry.startFirstPage()
        render(dry)
        val totalPages = dry.pageCount.coerceAtLeast(1)

        val doc = PdfDocument()
        return try {
            val real = PagedBuilder(
                dairyProfile = dairyProfile,
                title = docTitle,
                receiptOrRangeLabel = receiptOrRangeLabel,
                dateOrTimestampLabel = dateOrTimestampLabel,
                isMr = isMr,
                dryRun = false,
                totalPagesKnown = totalPages,
                doc = doc
            )
            real.startFirstPage()
            render(real)
            real.finishAndWrite(file)
        } finally {
            runCatching { doc.close() }
        }
    }

    // --- Drawing Primitives ---

    private fun drawDocumentHeader(
        canvas: Canvas,
        dairyProfile: DairyProfile?,
        docTitle: String,
        subLeft: String,
        subRight: String,
        isMr: Boolean,
        dryRun: Boolean
    ): Float {
        val boxHeight = 96f
        val rect = RectF(MARGIN, MARGIN, PAGE_WIDTH - MARGIN, MARGIN + boxHeight)
        if (dryRun) return rect.bottom + 12f

        canvas.drawRoundRect(rect, 8f, 8f, fillPaint(Color.WHITE))
        canvas.drawRoundRect(rect, 8f, 8f, linePaint(COLOR_TEAL, 1.3f))
        canvas.drawRect(MARGIN, MARGIN, PAGE_WIDTH - MARGIN, MARGIN + 6f, fillPaint(COLOR_TEAL))

        val logoLeft = MARGIN + 10f
        val logoTop = MARGIN + 16f
        val logoRect = RectF(logoLeft, logoTop, logoLeft + 44f, logoTop + 44f)
        val logoBitmap = dairyProfile?.logoPath?.takeIf { it.isNotBlank() }?.let { path ->
            runCatching {
                val f = File(path)
                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
            }.getOrNull()
        }
        if (logoBitmap != null) {
            canvas.drawBitmap(logoBitmap, null, logoRect, null)
            runCatching { logoBitmap.recycle() }
        } else {
            canvas.drawRoundRect(logoRect, 8f, 8f, fillPaint(COLOR_TEAL_LIGHT))
            canvas.drawRoundRect(logoRect, 8f, 8f, linePaint(COLOR_TEAL, 1f))
            drawMixedText(
                canvas,
                "ॐ",
                logoLeft + 22f,
                logoTop + 30f,
                newPaint(18f, COLOR_TEAL, bold = true, align = Paint.Align.CENTER)
            )
        }

        val textX = logoLeft + 54f
        val dairyName = dairyProfile?.dairyName?.takeIf { it.isNotBlank() }
            ?: if (isMr) "ओंकार डेअरी मॅनेजमेंट" else "Omkar Dairy Management"
        val addr = listOfNotNull(
            dairyProfile?.address?.takeIf { it.isNotBlank() },
            dairyProfile?.village?.takeIf { it.isNotBlank() },
            dairyProfile?.district?.takeIf { it.isNotBlank() }
        ).joinToString(", ")
        val ph = dairyProfile?.mobileNumber?.takeIf { it.isNotBlank() }?.let { "Ph: $it" } ?: ""

        drawMixedText(canvas, clipText(dairyName, newPaint(13f, COLOR_NAVY, bold = true), 260f), textX, MARGIN + 30f, newPaint(13f, COLOR_NAVY, bold = true))
        if (addr.isNotBlank()) {
            drawMixedText(canvas, clipText(addr, newPaint(8.5f, COLOR_MUTED), 260f), textX, MARGIN + 45f, newPaint(8.5f, COLOR_MUTED))
        }
        if (ph.isNotBlank()) {
            drawMixedText(canvas, ph, textX, MARGIN + 58f, newPaint(8.5f, COLOR_MUTED))
        }

        drawMixedText(
            canvas,
            clipText(docTitle, newPaint(11f, COLOR_TEAL, bold = true), 210f),
            PAGE_WIDTH - MARGIN - 10f,
            MARGIN + 32f,
            newPaint(11f, COLOR_TEAL, bold = true, align = Paint.Align.RIGHT)
        )
        drawMixedText(
            canvas,
            clipText(subLeft, newPaint(8.2f, COLOR_NAVY, bold = true), CONTENT_WIDTH - 20f),
            MARGIN + 10f,
            MARGIN + 76f,
            newPaint(8.2f, COLOR_NAVY, bold = true)
        )
        drawMixedText(
            canvas,
            clipText(subRight, newPaint(8f, COLOR_MUTED), CONTENT_WIDTH - 20f),
            MARGIN + 10f,
            MARGIN + 89f,
            newPaint(8f, COLOR_MUTED)
        )

        return rect.bottom + 12f
    }

    private fun drawContinuationHeader(canvas: Canvas, title: String, sub: String): Float {
        drawMixedText(
            canvas,
            clipText("$title • $sub", newPaint(8.8f, COLOR_TEAL, bold = true), CONTENT_WIDTH),
            MARGIN,
            MARGIN + 10f,
            newPaint(8.8f, COLOR_TEAL, bold = true)
        )
        canvas.drawLine(MARGIN, MARGIN + 16f, PAGE_WIDTH - MARGIN, MARGIN + 16f, linePaint(COLOR_BORDER, 0.8f))
        return MARGIN + 26f
    }

    private fun drawKeyValueGrid(
        canvas: Canvas,
        yStart: Float,
        title: String,
        pairs: List<Pair<String, String>>
    ): Float {
        val headerH = 22f
        val rowH = 19f
        val rows = pairs.chunked(2)
        val totalH = headerH + (rows.size * rowH) + 8f
        val rect = RectF(MARGIN, yStart, PAGE_WIDTH - MARGIN, yStart + totalH)
        canvas.drawRoundRect(rect, 6f, 6f, fillPaint(Color.WHITE))
        canvas.drawRoundRect(rect, 6f, 6f, linePaint(COLOR_BORDER, 0.9f))

        val hdrRect = RectF(MARGIN, yStart, PAGE_WIDTH - MARGIN, yStart + headerH)
        canvas.drawRoundRect(hdrRect, 6f, 6f, fillPaint(COLOR_TEAL))
        drawMixedText(
            canvas,
            clipText(title, newPaint(9.5f, Color.WHITE, bold = true), CONTENT_WIDTH - 20f),
            MARGIN + 10f,
            yStart + 15f,
            newPaint(9.5f, Color.WHITE, bold = true)
        )

        val halfW = CONTENT_WIDTH / 2f
        var cy = yStart + headerH + 15f
        rows.forEachIndexed { rIdx, pairRow ->
            pairRow.forEachIndexed { cIdx, (k, v) ->
                val cellX = MARGIN + (cIdx * halfW)
                val keyP = newPaint(8.4f, COLOR_MUTED)
                val valP = newPaint(8.7f, COLOR_NAVY, bold = true, align = Paint.Align.RIGHT)
                drawMixedText(canvas, clipText(k, keyP, halfW * 0.52f), cellX + 8f, cy, keyP)
                drawMixedText(canvas, clipText(v, valP, halfW * 0.45f), cellX + halfW - 8f, cy, valP)
            }
            if (rIdx < rows.lastIndex) {
                canvas.drawLine(MARGIN + 6f, cy + 5f, PAGE_WIDTH - MARGIN - 6f, cy + 5f, linePaint(COLOR_BORDER, 0.4f))
            }
            cy += rowH
        }
        return rect.bottom
    }

    private fun drawTableHeader(canvas: Canvas, y: Float, cols: List<ColumnSpec>): Float {
        val h = 22f
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + h, fillPaint(COLOR_TEAL_LIGHT))
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + h, linePaint(COLOR_TEAL, 0.8f))
        var curX = MARGIN
        val baseP = newPaint(8.2f, COLOR_TEAL, bold = true)
        cols.forEach { col ->
            val colW = CONTENT_WIDTH * col.widthFraction
            val p = Paint(baseP).apply { textAlign = col.align }
            val tx = if (col.align == Paint.Align.RIGHT) curX + colW - 4f else curX + 4f
            drawMixedText(canvas, clipText(col.title, p, colW - 8f), tx, y + 14.5f, p)
            curX += colW
        }
        return y + h
    }

    private fun drawTableRow(
        canvas: Canvas,
        y: Float,
        cols: List<ColumnSpec>,
        values: List<String>,
        alt: Boolean
    ): Float {
        val h = 20f
        if (alt) {
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + h, fillPaint(COLOR_ROW_ALT))
        }
        canvas.drawLine(MARGIN, y + h, PAGE_WIDTH - MARGIN, y + h, linePaint(COLOR_BORDER, 0.4f))
        var curX = MARGIN
        val baseP = newPaint(8.1f, COLOR_NAVY)
        cols.forEachIndexed { idx, col ->
            val colW = CONTENT_WIDTH * col.widthFraction
            val raw = values.getOrElse(idx) { "-" }
            val p = Paint(baseP).apply { textAlign = col.align }
            val tx = if (col.align == Paint.Align.RIGHT) curX + colW - 4f else curX + 4f
            drawMixedText(canvas, clipText(raw, p, colW - 8f), tx, y + 13.5f, p)
            curX += colW
        }
        return y + h
    }

    private fun drawTableTotalRow(
        canvas: Canvas,
        y: Float,
        cols: List<ColumnSpec>,
        values: List<String>
    ): Float {
        val h = 22f
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + h, fillPaint(COLOR_TEAL_LIGHT))
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + h, linePaint(COLOR_TEAL, 0.8f))
        var curX = MARGIN
        val baseP = newPaint(8.3f, COLOR_NAVY, bold = true)
        cols.forEachIndexed { idx, col ->
            val colW = CONTENT_WIDTH * col.widthFraction
            val raw = values.getOrElse(idx) { "" }
            val p = Paint(baseP).apply { textAlign = col.align }
            val tx = if (col.align == Paint.Align.RIGHT) curX + colW - 4f else curX + 4f
            drawMixedText(canvas, clipText(raw, p, colW - 8f), tx, y + 14.5f, p)
            curX += colW
        }
        return y + h
    }

    private fun drawEmptyTableRow(canvas: Canvas, y: Float, text: String): Float {
        val h = 28f
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + h, linePaint(COLOR_BORDER, 0.6f))
        drawMixedText(canvas, text, PAGE_WIDTH / 2f, y + 17f, newPaint(9f, COLOR_MUTED, align = Paint.Align.CENTER))
        return y + h
    }

    private fun drawPageFooter(
        canvas: Canvas,
        pageNo: Int,
        totalPages: Int,
        dairyProfile: DairyProfile?,
        isMr: Boolean
    ) {
        val lineY = PAGE_HEIGHT - 44f
        canvas.drawLine(MARGIN, lineY, PAGE_WIDTH - MARGIN, lineY, linePaint(COLOR_BORDER, 0.7f))
        val dairyName = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "ओंकार डेअरी"
        drawMixedText(
            canvas,
            if (isMr) "$dairyName • संगणकीकृत पशुखाद्य दस्तऐवज" else "$dairyName • Offline Animal Feed Document",
            MARGIN,
            PAGE_HEIGHT - 24f,
            newPaint(8f, COLOR_MUTED)
        )
        drawMixedText(
            canvas,
            if (isMr) "पान $pageNo / $totalPages" else "Page $pageNo of $totalPages",
            PAGE_WIDTH - MARGIN,
            PAGE_HEIGHT - 24f,
            newPaint(8.5f, COLOR_NAVY, bold = true, align = Paint.Align.RIGHT)
        )
    }

    private fun clipText(text: String, paint: Paint, maxWidth: Float): String {
        if (text.isEmpty() || maxWidth <= 8f) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val ellW = paint.measureText(ellipsis)
        val count = paint.breakText(text, true, (maxWidth - ellW).coerceAtLeast(1f), null)
        return if (count <= 0) ellipsis else text.substring(0, count) + ellipsis
    }

    private fun drawMixedText(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint) {
        if (!text.contains('₹') || runCatching { paint.hasGlyph("₹") }.getOrDefault(true)) {
            canvas.drawText(text, x, y, paint)
            return
        }
        val fallbackPaint = Paint(paint).apply { typeface = symbolFallbackTypeface }
        if (paint.textAlign == Paint.Align.RIGHT) {
            var curX = x
            for (part in splitAroundRupee(text).asReversed()) {
                val p = if (part == "₹") fallbackPaint else paint
                val w = p.measureText(part)
                val segPaint = Paint(p).apply { textAlign = Paint.Align.LEFT }
                canvas.drawText(part, curX - w, y, segPaint)
                curX -= w
            }
        } else if (paint.textAlign == Paint.Align.CENTER) {
            val totalW = splitAroundRupee(text).sumOf { part ->
                val p = if (part == "₹") fallbackPaint else paint
                p.measureText(part).toDouble()
            }.toFloat()
            var curX = x - totalW / 2f
            for (part in splitAroundRupee(text)) {
                val p = if (part == "₹") fallbackPaint else paint
                val segPaint = Paint(p).apply { textAlign = Paint.Align.LEFT }
                canvas.drawText(part, curX, y, segPaint)
                curX += segPaint.measureText(part)
            }
        } else {
            var curX = x
            for (part in splitAroundRupee(text)) {
                val p = if (part == "₹") fallbackPaint else paint
                canvas.drawText(part, curX, y, p)
                curX += p.measureText(part)
            }
        }
    }

    private fun splitAroundRupee(text: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        for (ch in text) {
            if (ch == '₹') {
                if (sb.isNotEmpty()) {
                    out.add(sb.toString())
                    sb.clear()
                }
                out.add("₹")
            } else {
                sb.append(ch)
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    private fun writeDocument(doc: PdfDocument, targetFile: File): Boolean {
        return runCatching {
            targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            FileOutputStream(targetFile).use { fos ->
                doc.writeTo(fos)
                fos.flush()
            }
            targetFile.exists() && targetFile.length() > 0L
        }.getOrElse { false }
    }

    private fun rupeeStr(amount: BigDecimal): String = CollectionMoneyCalculator.formatCurrency(amount)

    private fun formatQty(qty: Double): String {
        return if (qty % 1.0 == 0.0) qty.toInt().toString()
        else String.format(Locale.US, "%.2f", qty).trimEnd('0').trimEnd('.')
    }

    private fun unitLabel(unit: FeedUnit, isMr: Boolean): String = when (unit) {
        FeedUnit.BAGS -> if (isMr) "पोती" else "Bag"
        FeedUnit.KG -> if (isMr) "कि.ग्रॅ." else "Kg"
        FeedUnit.PACKET -> if (isMr) "पॅकेट" else "Packet"
        FeedUnit.PIECE -> if (isMr) "नग" else "Piece"
    }

    private fun categoryLabel(category: FeedCategory, isMr: Boolean): String = when (category) {
        FeedCategory.CATTLE_FEED -> if (isMr) "पशुखाद्य" else "Cattle Feed"
        FeedCategory.SUPPLEMENTS -> if (isMr) "पूरक" else "Supplements"
        FeedCategory.FODDER -> if (isMr) "चारा" else "Fodder"
        FeedCategory.OTHER -> if (isMr) "इतर" else "Other"
    }

    private fun settlementLabel(mode: FeedSettlementMode, isMr: Boolean): String = when (mode) {
        FeedSettlementMode.CASH_PAID -> if (isMr) "रोख / पूर्ण जमा" else "Cash Paid"
        FeedSettlementMode.CREDIT_DUE -> if (isMr) "उधारी / येणे बाकी" else "Credit Due"
        FeedSettlementMode.DEDUCT_FROM_BILL -> if (isMr) "दूध बिलातून कपात" else "Deduct from Milk Bill"
    }

    private fun settlementShort(mode: FeedSettlementMode, isMr: Boolean): String = when (mode) {
        FeedSettlementMode.CASH_PAID -> if (isMr) "रोख" else "Cash"
        FeedSettlementMode.CREDIT_DUE -> if (isMr) "उधारी" else "Credit"
        FeedSettlementMode.DEDUCT_FROM_BILL -> if (isMr) "बिल कपात" else "Bill Ded."
    }

    private fun paymentModeText(mode: PaymentMode, isMr: Boolean): String = when (mode) {
        PaymentMode.CASH -> if (isMr) "रोख (Cash)" else "Cash"
        PaymentMode.PHONEPE -> "PhonePe"
        PaymentMode.GOOGLE_PAY -> "Google Pay"
        PaymentMode.PAYTM -> "Paytm"
        PaymentMode.UPI -> "UPI"
        PaymentMode.BANK_TRANSFER -> if (isMr) "बँक ट्रान्सफर" else "Bank Transfer"
        PaymentMode.CHEQUE -> if (isMr) "चेक" else "Cheque"
        PaymentMode.OTHER -> if (isMr) "इतर" else "Other"
    }

    private fun movementLabel(type: FeedMovementType, isMr: Boolean): String = when (type) {
        FeedMovementType.PURCHASE_IN -> if (isMr) "खरेदी जमा" else "Purchase In"
        FeedMovementType.PURCHASE_REVERSAL -> if (isMr) "खरेदी रद्द" else "Purchase Rev"
        FeedMovementType.SALE_OUT -> if (isMr) "विक्री वजा" else "Sale Out"
        FeedMovementType.SALE_REVERSAL -> if (isMr) "विक्री रद्द" else "Sale Rev"
        FeedMovementType.ADJUSTMENT_IN -> if (isMr) "समायोजन (+)" else "Adjust In"
        FeedMovementType.ADJUSTMENT_OUT -> if (isMr) "समायोजन (-)" else "Adjust Out"
        FeedMovementType.RETURN_IN -> if (isMr) "परत (+)" else "Return In"
    }

    private fun reportTypeTitle(type: FeedReportType, isMr: Boolean): String = when (type) {
        FeedReportType.STOCK_AND_LOW_STOCK -> if (isMr) "पशुखाद्य साठा व कमी साठा अहवाल" else "Feed Stock & Low Stock Report"
        FeedReportType.SALES_SUMMARY -> if (isMr) "पशुखाद्य विक्री सारांश अहवाल" else "Feed Sales Summary Report"
        FeedReportType.PURCHASE_SUPPLIER_PAYABLE -> if (isMr) "पशुखाद्य खरेदी व पुरवठादार देय अहवाल" else "Feed Purchases & Supplier Payable"
        FeedReportType.CUSTOMER_OUTSTANDING -> if (isMr) "ग्राहक पशुखाद्य येणे बाकी अहवाल" else "Customer Feed Outstanding Report"
        FeedReportType.STOCK_MOVEMENTS -> if (isMr) "पशुखाद्य साठा हालचाल नोंद" else "Feed Stock Movements Report"
    }
}
