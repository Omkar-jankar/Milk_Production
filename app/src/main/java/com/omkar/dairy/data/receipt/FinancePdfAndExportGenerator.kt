package com.omkar.dairy.data.receipt

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpensePaymentStatus
import com.omkar.dairy.domain.model.FinanceReportData
import com.omkar.dairy.domain.model.FinanceReportType
import com.omkar.dairy.domain.model.IncomeCategory
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.usecase.DairyFinanceValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal

/**
 * Offline native A4 PDF + Excel-compatible UTF-8 BOM CSV generator for Phase 14:
 * - 8 Finance Reports (Daily Expense, Monthly Expense, Yearly Expense, Category-wise Expense,
 *   Income Report, Profit & Loss Report, Payment Mode Report, Custom Date Range Report)
 * - Clean white background, teal-green (#0D7377) accents, dark navy (#0F2942) ink,
 *   Devanagari + Rupee glyph fallback, and 2-pass "Page X of Y" pagination.
 */
class FinancePdfAndExportGenerator(private val context: Context) {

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
        private const val COLOR_GREEN = 0xFF15803D.toInt()
        private const val COLOR_RED = 0xFFB91C1C.toInt()
        private const val COLOR_AMBER = 0xFFB45309.toInt()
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

    fun generateFinanceReportPdf(
        file: File,
        reportData: FinanceReportData,
        dairyProfile: DairyProfile?,
        isMarathi: Boolean
    ): Boolean {
        val title = reportTypeTitle(reportData.reportType, isMarathi)
        val periodLabel = "${DateTimeFormatterUtil.formatIndianDate(reportData.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(reportData.endDate)}"
        val genTs = DateTimeFormatterUtil.formatTimestamp(reportData.generatedAtMillis, if (isMarathi) "mr" else "en")
        val pl = reportData.profitLoss

        val summaryLines = listOf(
            (if (isMarathi) "डेअरी:" else "Dairy:") to reportData.dairyName,
            (if (isMarathi) "कालावधी:" else "Period:") to periodLabel,
            (if (isMarathi) "एकूण उत्पन्न:" else "Total Recognized Income:") to money(pl.totalRecognizedIncome),
            (if (isMarathi) "प्रत्यक्ष जमा रोख:" else "Cash Collected:") to money(pl.totalCashCollected),
            (if (isMarathi) "ग्राहक बाकी:" else "Customer Outstanding:") to money(pl.totalCustomerOutstanding),
            (if (isMarathi) "एकूण खर्च (भरलेला + बाकी):" else "Total Expenses (Paid + Pending):") to "${money(pl.totalExpenses)} (${money(pl.paidExpensesTotal)} + ${money(pl.pendingExpensesTotal)})",
            (if (pl.isProfit) (if (isMarathi) "निव्वळ नफा:" else "Net Profit:") else (if (isMarathi) "निव्वळ तोटा:" else "Net Loss:")) to money(pl.netProfitOrLoss)
        )

        val (cols, rows) = buildTableForReport(reportData, isMarathi)

        val doc = PdfDocument()
        return runCatching {
            file.parentFile?.mkdirs()
            val totalPages = renderPagedReport(doc = null, title, dairyProfile, reportData.dairyName, summaryLines, cols, rows, genTs, isMarathi)
            renderPagedReport(doc = doc, title, dairyProfile, reportData.dairyName, summaryLines, cols, rows, genTs, isMarathi, totalPages)
            FileOutputStream(file).use { fos ->
                doc.writeTo(fos)
                fos.flush()
            }
            doc.close()
            file.exists() && file.length() > 0L
        }.getOrElse {
            runCatching { doc.close() }
            false
        }
    }

    fun generateFinanceReportCsv(
        file: File,
        reportData: FinanceReportData,
        isMarathi: Boolean
    ): Boolean {
        return runCatching {
            file.parentFile?.mkdirs()
            val (cols, rows) = buildTableForReport(reportData, isMarathi)
            val sb = StringBuilder()
            // UTF-8 BOM so Excel opens Marathi Devanagari and ₹ cleanly without mojibake
            sb.append('\uFEFF')
            sb.append(DairyFinanceValidation.escapeCsvCell(reportTypeTitle(reportData.reportType, isMarathi))).append('\n')
            sb.append(DairyFinanceValidation.escapeCsvCell(reportData.dairyName)).append(',')
                .append(DairyFinanceValidation.escapeCsvCell("${reportData.startDate} to ${reportData.endDate}")).append('\n')
            val pl = reportData.profitLoss
            sb.append("Recognized Income,").append(pl.totalRecognizedIncome.toPlainString())
                .append(",Cash Collected,").append(pl.totalCashCollected.toPlainString())
                .append(",Customer Outstanding,").append(pl.totalCustomerOutstanding.toPlainString())
                .append(",Total Expenses,").append(pl.totalExpenses.toPlainString())
                .append(",Paid Expenses,").append(pl.paidExpensesTotal.toPlainString())
                .append(",Pending Expenses,").append(pl.pendingExpensesTotal.toPlainString())
                .append(",Net P&L,").append(pl.netProfitOrLoss.toPlainString())
                .append('\n').append('\n')

            sb.append(cols.joinToString(",") { DairyFinanceValidation.escapeCsvCell(it.title) }).append('\n')
            rows.forEach { row ->
                sb.append(row.joinToString(",") { DairyFinanceValidation.escapeCsvCell(it) }).append('\n')
            }

            file.writeText(sb.toString(), Charsets.UTF_8)
            file.exists() && file.length() > 0L
        }.getOrDefault(false)
    }

    private fun buildTableForReport(
        reportData: FinanceReportData,
        isMarathi: Boolean
    ): Pair<List<ColumnSpec>, List<List<String>>> {
        return when (reportData.reportType) {
            FinanceReportType.DAILY_EXPENSE,
            FinanceReportType.MONTHLY_EXPENSE,
            FinanceReportType.YEARLY_EXPENSE,
            FinanceReportType.CUSTOM_DATE_RANGE_REPORT -> {
                val cols = listOf(
                    ColumnSpec(if (isMarathi) "तारीख" else "Date", 0.14f),
                    ColumnSpec(if (isMarathi) "खर्च क्र." else "Exp #", 0.14f),
                    ColumnSpec(if (isMarathi) "प्रकार" else "Category", 0.18f),
                    ColumnSpec(if (isMarathi) "तपशील / देणारा" else "Title / Vendor", 0.24f),
                    ColumnSpec(if (isMarathi) "माध्यम" else "Mode", 0.11f),
                    ColumnSpec(if (isMarathi) "स्थिती" else "Status", 0.08f),
                    ColumnSpec(if (isMarathi) "रक्कम" else "Amount", 0.11f, Paint.Align.RIGHT)
                )
                val rows = reportData.expenses.map { exp ->
                    val vendor = exp.paidTo?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                    listOf(
                        DateTimeFormatterUtil.formatIndianDate(exp.expenseDate),
                        exp.expenseNumber.ifBlank { "EXP-${exp.expenseId}" },
                        expenseCategoryDisplay(exp, isMarathi),
                        "${exp.title}$vendor",
                        paymentModeText(exp.paymentMode, isMarathi),
                        if (exp.paymentStatus == ExpensePaymentStatus.PAID) (if (isMarathi) "भरले" else "Paid") else (if (isMarathi) "बाकी" else "Pending"),
                        money(exp.amount)
                    )
                }
                cols to rows
            }

            FinanceReportType.CATEGORY_WISE_EXPENSE -> {
                val cols = listOf(
                    ColumnSpec(if (isMarathi) "खर्च प्रकार" else "Expense Category", 0.38f),
                    ColumnSpec(if (isMarathi) "नोंदी" else "Count", 0.12f, Paint.Align.RIGHT),
                    ColumnSpec(if (isMarathi) "भरलेला खर्च" else "Paid", 0.17f, Paint.Align.RIGHT),
                    ColumnSpec(if (isMarathi) "बाकी खर्च" else "Pending", 0.16f, Paint.Align.RIGHT),
                    ColumnSpec(if (isMarathi) "एकूण" else "Total", 0.17f, Paint.Align.RIGHT)
                )
                val rows = reportData.expenseByCategory.map { cat ->
                    listOf(
                        expenseCategoryNameByKey(cat.key, cat.label, isMarathi),
                        cat.count.toString(),
                        money(cat.paidAmount),
                        money(cat.pendingAmount),
                        money(cat.totalAmount)
                    )
                }
                cols to rows
            }

            FinanceReportType.INCOME_REPORT -> {
                val cols = listOf(
                    ColumnSpec(if (isMarathi) "तारीख" else "Date", 0.14f),
                    ColumnSpec(if (isMarathi) "स्रोत" else "Source", 0.18f),
                    ColumnSpec(if (isMarathi) "शीर्षक / ग्राहक" else "Title / Party", 0.28f),
                    ColumnSpec(if (isMarathi) "एकूण" else "Billed", 0.14f, Paint.Align.RIGHT),
                    ColumnSpec(if (isMarathi) "जमा" else "Collected", 0.13f, Paint.Align.RIGHT),
                    ColumnSpec(if (isMarathi) "येणे बाकी" else "Due", 0.13f, Paint.Align.RIGHT)
                )
                val rows = reportData.incomeLines.map { line ->
                    val party = line.partyName?.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                    listOf(
                        DateTimeFormatterUtil.formatIndianDate(line.dateIso),
                        incomeCategoryText(line.category, isMarathi),
                        "${line.title}$party",
                        money(line.totalAmount),
                        money(line.collectedAmount),
                        money(line.outstandingAmount)
                    )
                }
                cols to rows
            }

            FinanceReportType.PROFIT_LOSS_REPORT -> {
                val pl = reportData.profitLoss
                val cols = listOf(
                    ColumnSpec(if (isMarathi) "विभाग" else "Section", 0.22f),
                    ColumnSpec(if (isMarathi) "घटक / प्रकार" else "Particulars", 0.44f),
                    ColumnSpec(if (isMarathi) "नोंदी" else "Count", 0.12f, Paint.Align.RIGHT),
                    ColumnSpec(if (isMarathi) "रक्कम" else "Amount", 0.22f, Paint.Align.RIGHT)
                )
                val rows = mutableListOf<List<String>>()
                pl.incomeByCategory.forEach { inc ->
                    rows += listOf(
                        if (isMarathi) "उत्पन्न" else "INCOME",
                        incomeCategoryNameByKey(inc.key, inc.label, isMarathi),
                        inc.count.toString(),
                        money(inc.totalAmount)
                    )
                }
                rows += listOf(
                    if (isMarathi) "एकूण उत्पन्न" else "TOTAL INCOME",
                    if (isMarathi) "जमा: ${money(pl.totalCashCollected)} | बाकी: ${money(pl.totalCustomerOutstanding)}" else "Collected: ${money(pl.totalCashCollected)} | Due: ${money(pl.totalCustomerOutstanding)}",
                    "",
                    money(pl.totalRecognizedIncome)
                )
                pl.expenseByCategory.forEach { exp ->
                    rows += listOf(
                        if (isMarathi) "खर्च" else "EXPENSE",
                        expenseCategoryNameByKey(exp.key, exp.label, isMarathi),
                        exp.count.toString(),
                        money(exp.totalAmount)
                    )
                }
                rows += listOf(
                    if (isMarathi) "एकूण खर्च" else "TOTAL EXPENSE",
                    if (isMarathi) "भरलेला: ${money(pl.paidExpensesTotal)} | बाकी: ${money(pl.pendingExpensesTotal)}" else "Paid: ${money(pl.paidExpensesTotal)} | Pending: ${money(pl.pendingExpensesTotal)}",
                    "",
                    money(pl.totalExpenses)
                )
                rows += listOf(
                    if (pl.isProfit) (if (isMarathi) "निव्वळ नफा" else "NET PROFIT") else (if (isMarathi) "निव्वळ तोटा" else "NET LOSS"),
                    if (isMarathi) "एकूण उत्पन्न - एकूण खर्च" else "Total Recognized Income - Total Expenses",
                    "",
                    money(pl.netProfitOrLoss)
                )
                cols to rows
            }

            FinanceReportType.PAYMENT_MODE_REPORT -> {
                val cols = listOf(
                    ColumnSpec(if (isMarathi) "पेमेंट माध्यम" else "Payment Mode", 0.32f),
                    ColumnSpec(if (isMarathi) "नोंदी" else "Txns", 0.14f, Paint.Align.RIGHT),
                    ColumnSpec(if (isMarathi) "जमा उत्पन्न" else "Collected Income", 0.27f, Paint.Align.RIGHT),
                    ColumnSpec(if (isMarathi) "खर्च" else "Expenses", 0.27f, Paint.Align.RIGHT)
                )
                val rows = reportData.paymentModeBreakdowns.map { pm ->
                    listOf(
                        paymentModeText(pm.paymentMode, isMarathi),
                        pm.transactionCount.toString(),
                        money(pm.incomeAmount),
                        money(pm.expenseAmount)
                    )
                }
                cols to rows
            }
        }
    }

    private fun renderPagedReport(
        doc: PdfDocument?,
        reportTitle: String,
        dairyProfile: DairyProfile?,
        dairyNameFallback: String,
        summaryLines: List<Pair<String, String>>,
        cols: List<ColumnSpec>,
        rows: List<List<String>>,
        generatedAtLabel: String,
        isMarathi: Boolean,
        knownTotalPages: Int = 1
    ): Int {
        var pageNum = 0
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = MARGIN

        fun finishCurrentPage() {
            if (doc != null && page != null && canvas != null) {
                drawFooter(canvas!!, pageNum, knownTotalPages, generatedAtLabel, isMarathi)
                doc.finishPage(page!!)
            }
            page = null
            canvas = null
        }

        fun startNewPage(isFirstPage: Boolean) {
            finishCurrentPage()
            pageNum++
            if (doc != null) {
                val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create()
                page = doc.startPage(info)
                canvas = page!!.canvas
                canvas!!.drawColor(Color.WHITE)
            }
            y = MARGIN
            y = drawHeader(canvas, dairyProfile, dairyNameFallback, reportTitle, y, isFirstPage)
            if (isFirstPage) {
                y = drawSummaryCard(canvas, summaryLines, y)
            }
            y = drawTableHeader(canvas, cols, y)
        }

        startNewPage(isFirstPage = true)

        if (rows.isEmpty()) {
            val emptyText = if (isMarathi) "निवडलेल्या कालावधीत नोंदी आढळल्या नाहीत." else "No records found for selected period."
            canvas?.drawTextWithRupeeFallback(emptyText, MARGIN + 8f, y + 18f, newPaint(10f, COLOR_MUTED))
            y += 28f
        } else {
            rows.forEachIndexed { idx, rowCells ->
                val rowHeight = 20f
                if (y + rowHeight > BOTTOM_LIMIT) {
                    startNewPage(isFirstPage = false)
                }
                if (canvas != null) {
                    if (idx % 2 == 1) {
                        canvas!!.drawRect(MARGIN, y, MARGIN + CONTENT_WIDTH, y + rowHeight, fillPaint(COLOR_ROW_ALT))
                    }
                    canvas!!.drawLine(MARGIN, y + rowHeight, MARGIN + CONTENT_WIDTH, y + rowHeight, linePaint(COLOR_BORDER, 0.5f))
                    var cx = MARGIN
                    cols.forEachIndexed { colIdx, col ->
                        val colWidth = CONTENT_WIDTH * col.widthFraction
                        val text = ellipsize(rowCells.getOrElse(colIdx) { "" }, colWidth - 8f, 8.3f)
                        val tx = when (col.align) {
                            Paint.Align.RIGHT -> cx + colWidth - 4f
                            Paint.Align.CENTER -> cx + colWidth / 2f
                            else -> cx + 4f
                        }
                        val isHighlight = rowCells.firstOrNull()?.contains("NET", ignoreCase = true) == true ||
                            rowCells.firstOrNull()?.contains("निव्वळ", ignoreCase = true) == true
                        val paint = newPaint(
                            size = 8.3f,
                            color = if (isHighlight) COLOR_TEAL else COLOR_NAVY,
                            bold = isHighlight || colIdx == cols.lastIndex,
                            align = col.align
                        )
                        canvas!!.drawTextWithRupeeFallback(text, tx, y + 13.5f, paint)
                        cx += colWidth
                    }
                }
                y += rowHeight
            }
        }

        finishCurrentPage()
        return pageNum
    }

    private fun drawHeader(
        canvas: Canvas?,
        profile: DairyProfile?,
        dairyNameFallback: String,
        title: String,
        startY: Float,
        fullHeader: Boolean
    ): Float {
        if (canvas == null) return startY + if (fullHeader) 58f else 36f
        val dairyTitle = profile?.dairyName?.takeIf { it.isNotBlank() } ?: dairyNameFallback
        val rect = RectF(MARGIN, startY, MARGIN + CONTENT_WIDTH, startY + if (fullHeader) 50f else 30f)
        canvas.drawRoundRect(rect, 8f, 8f, fillPaint(COLOR_TEAL))
        canvas.drawTextWithRupeeFallback(dairyTitle, MARGIN + 12f, startY + 20f, newPaint(13f, Color.WHITE, bold = true))
        canvas.drawTextWithRupeeFallback(title, MARGIN + 12f, startY + if (fullHeader) 39f else 22f, newPaint(10.5f, 0xFFE6F4F1.toInt(), bold = true))
        if (fullHeader && !profile?.dairyCode.isNullOrBlank()) {
            canvas.drawTextWithRupeeFallback(profile!!.dairyCode, MARGIN + CONTENT_WIDTH - 12f, startY + 20f, newPaint(9.5f, Color.WHITE, bold = true, align = Paint.Align.RIGHT))
        }
        return rect.bottom + 10f
    }

    private fun drawSummaryCard(
        canvas: Canvas?,
        lines: List<Pair<String, String>>,
        startY: Float
    ): Float {
        val height = (lines.size * 15f) + 14f
        if (canvas != null) {
            val rect = RectF(MARGIN, startY, MARGIN + CONTENT_WIDTH, startY + height)
            canvas.drawRoundRect(rect, 8f, 8f, fillPaint(COLOR_TEAL_LIGHT))
            canvas.drawRoundRect(rect, 8f, 8f, linePaint(COLOR_TEAL, 0.8f))
            var cy = startY + 16f
            lines.forEachIndexed { idx, (label, value) ->
                val isNetLine = idx == lines.lastIndex
                canvas.drawTextWithRupeeFallback(label, MARGIN + 10f, cy, newPaint(9f, COLOR_MUTED, bold = isNetLine))
                canvas.drawTextWithRupeeFallback(
                    value,
                    MARGIN + CONTENT_WIDTH - 10f,
                    cy,
                    newPaint(9.3f, if (isNetLine) COLOR_TEAL else COLOR_NAVY, bold = true, align = Paint.Align.RIGHT)
                )
                cy += 15f
            }
        }
        return startY + height + 10f
    }

    private fun drawTableHeader(
        canvas: Canvas?,
        cols: List<ColumnSpec>,
        startY: Float
    ): Float {
        val h = 22f
        if (canvas != null) {
            canvas.drawRect(MARGIN, startY, MARGIN + CONTENT_WIDTH, startY + h, fillPaint(COLOR_NAVY))
            var cx = MARGIN
            cols.forEach { col ->
                val w = CONTENT_WIDTH * col.widthFraction
                val tx = when (col.align) {
                    Paint.Align.RIGHT -> cx + w - 4f
                    Paint.Align.CENTER -> cx + w / 2f
                    else -> cx + 4f
                }
                canvas.drawTextWithRupeeFallback(
                    ellipsize(col.title, w - 6f, 8.5f),
                    tx,
                    startY + 14.5f,
                    newPaint(8.5f, Color.WHITE, bold = true, align = col.align)
                )
                cx += w
            }
        }
        return startY + h
    }

    private fun drawFooter(
        canvas: Canvas,
        page: Int,
        totalPages: Int,
        generatedAt: String,
        isMarathi: Boolean
    ) {
        val yLine = PAGE_HEIGHT - 38f
        canvas.drawLine(MARGIN, yLine, MARGIN + CONTENT_WIDTH, yLine, linePaint(COLOR_BORDER, 0.7f))
        val brand = if (isMarathi) "DairySphere Management • निर्मिती: $generatedAt" else "DairySphere Management • Generated: $generatedAt"
        val pageLabel = if (isMarathi) "पान $page / $totalPages" else "Page $page of $totalPages"
        canvas.drawTextWithRupeeFallback(brand, MARGIN, yLine + 14f, newPaint(8f, COLOR_MUTED))
        canvas.drawTextWithRupeeFallback(pageLabel, MARGIN + CONTENT_WIDTH, yLine + 14f, newPaint(8f, COLOR_NAVY, bold = true, align = Paint.Align.RIGHT))
    }

    private fun Canvas.drawTextWithRupeeFallback(text: String, x: Float, y: Float, paint: Paint) {
        if (!text.contains('₹')) {
            drawText(text, x, y, paint)
            return
        }
        val origTypeface = paint.typeface
        val segments = text.split('₹')
        if (paint.textAlign == Paint.Align.LEFT) {
            var cx = x
            segments.forEachIndexed { idx, seg ->
                if (seg.isNotEmpty()) {
                    paint.typeface = origTypeface
                    drawText(seg, cx, y, paint)
                    cx += paint.measureText(seg)
                }
                if (idx < segments.lastIndex) {
                    paint.typeface = symbolFallbackTypeface
                    drawText("₹", cx, y, paint)
                    cx += paint.measureText("₹")
                }
            }
            paint.typeface = origTypeface
        } else {
            val totalWidth = measureTextWithRupee(text, paint)
            var cx = if (paint.textAlign == Paint.Align.RIGHT) x - totalWidth else x - totalWidth / 2f
            val savedAlign = paint.textAlign
            paint.textAlign = Paint.Align.LEFT
            segments.forEachIndexed { idx, seg ->
                if (seg.isNotEmpty()) {
                    paint.typeface = origTypeface
                    drawText(seg, cx, y, paint)
                    cx += paint.measureText(seg)
                }
                if (idx < segments.lastIndex) {
                    paint.typeface = symbolFallbackTypeface
                    drawText("₹", cx, y, paint)
                    cx += paint.measureText("₹")
                }
            }
            paint.textAlign = savedAlign
            paint.typeface = origTypeface
        }
    }

    private fun measureTextWithRupee(text: String, paint: Paint): Float {
        val origTypeface = paint.typeface
        var w = 0f
        val segments = text.split('₹')
        segments.forEachIndexed { idx, seg ->
            if (seg.isNotEmpty()) {
                paint.typeface = origTypeface
                w += paint.measureText(seg)
            }
            if (idx < segments.lastIndex) {
                paint.typeface = symbolFallbackTypeface
                w += paint.measureText("₹")
            }
        }
        paint.typeface = origTypeface
        return w
    }

    private fun ellipsize(text: String, maxWidth: Float, textSize: Float): String {
        val p = newPaint(size = textSize)
        if (measureTextWithRupee(text, p) <= maxWidth) return text
        var trimmed = text
        while (trimmed.length > 2 && measureTextWithRupee("$trimmed…", p) > maxWidth) {
            trimmed = trimmed.dropLast(1)
        }
        return "$trimmed…"
    }

    private fun money(value: BigDecimal): String = CollectionMoneyCalculator.formatCurrency(value)

    private fun reportTypeTitle(type: FinanceReportType, isMr: Boolean): String = when (type) {
        FinanceReportType.DAILY_EXPENSE -> if (isMr) "दैनिक खर्च अहवाल" else "Daily Expense Report"
        FinanceReportType.MONTHLY_EXPENSE -> if (isMr) "मासिक खर्च अहवाल" else "Monthly Expense Report"
        FinanceReportType.YEARLY_EXPENSE -> if (isMr) "वार्षिक खर्च अहवाल" else "Yearly Expense Report"
        FinanceReportType.CATEGORY_WISE_EXPENSE -> if (isMr) "वर्गवारी खर्च अहवाल" else "Category-wise Expense Report"
        FinanceReportType.INCOME_REPORT -> if (isMr) "डेअरी उत्पन्न अहवाल" else "Dairy Income Report"
        FinanceReportType.PROFIT_LOSS_REPORT -> if (isMr) "नफा व तोटा (P&L) अहवाल" else "Profit & Loss Statement"
        FinanceReportType.PAYMENT_MODE_REPORT -> if (isMr) "पेमेंट माध्यमनिहाय अहवाल" else "Payment Mode Report"
        FinanceReportType.CUSTOM_DATE_RANGE_REPORT -> if (isMr) "कस्टम कालावधी आर्थिक अहवाल" else "Custom Date Range Finance Report"
    }

    private fun expenseCategoryDisplay(exp: DairyExpense, isMr: Boolean): String {
        if (exp.category == ExpenseCategory.CUSTOM && !exp.customCategoryName.isNullOrBlank()) {
            return exp.customCategoryName
        }
        return expenseCategoryNameByKey(exp.category.name, exp.category.name, isMr)
    }

    private fun expenseCategoryNameByKey(key: String, fallback: String, isMr: Boolean): String {
        val cat = ExpenseCategory.entries.firstOrNull { it.name == key }
        return when (cat) {
            ExpenseCategory.ANIMAL_FEED_PURCHASE -> if (isMr) "पशुखाद्य खरेदी" else "Animal Feed Purchase"
            ExpenseCategory.SALARY -> if (isMr) "कर्मचारी पगार" else "Employee Salary"
            ExpenseCategory.ELECTRICITY -> if (isMr) "वीज बिल" else "Electricity Bill"
            ExpenseCategory.RENT -> if (isMr) "डेअरी भाडे" else "Dairy Rent"
            ExpenseCategory.VEHICLE_DIESEL -> if (isMr) "वाहन डिझेल" else "Vehicle Diesel"
            ExpenseCategory.VEHICLE_MAINTENANCE -> if (isMr) "वाहन देखभाल" else "Vehicle Maintenance"
            ExpenseCategory.MILK_TRANSPORTATION, ExpenseCategory.TRANSPORT -> if (isMr) "दूध वाहतूक" else "Milk Transportation"
            ExpenseCategory.EQUIPMENT, ExpenseCategory.MAINTENANCE -> if (isMr) "यंत्रसामग्री देखभाल" else "Equipment Maintenance"
            ExpenseCategory.PACKAGING_EXPENSES -> if (isMr) "पॅकेजिंग खर्च" else "Packaging Expenses"
            ExpenseCategory.MEDICAL_VETERINARY -> if (isMr) "वैद्यकीय / पशुवैद्यकीय" else "Medical / Veterinary"
            ExpenseCategory.OTHER -> if (isMr) "इतर खर्च" else "Other Expenses"
            ExpenseCategory.CUSTOM, null -> fallback
        }
    }

    private fun incomeCategoryText(cat: IncomeCategory, isMr: Boolean): String = when (cat) {
        IncomeCategory.MILK_SALES_INCOME -> if (isMr) "दूध विक्री उत्पन्न" else "Milk Sales Income"
        IncomeCategory.ANIMAL_FEED_SALES_INCOME -> if (isMr) "पशुखाद्य विक्री उत्पन्न" else "Feed Sales Income"
        IncomeCategory.OTHER_DAIRY_INCOME -> if (isMr) "इतर डेअरी उत्पन्न" else "Other Dairy Income"
        IncomeCategory.ADDITIONAL_INCOME -> if (isMr) "अतिरिक्त उत्पन्न" else "Additional Income"
    }

    private fun incomeCategoryNameByKey(key: String, fallback: String, isMr: Boolean): String {
        val cat = IncomeCategory.entries.firstOrNull { it.name == key } ?: return fallback
        return incomeCategoryText(cat, isMr)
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
}
