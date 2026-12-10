package com.omkar.dairy.data.receipt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.omkar.dairy.domain.model.AdvanceAdjustmentKind
import com.omkar.dairy.domain.model.AdvanceReportData
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerWiseReportData
import com.omkar.dairy.domain.model.DailyMilkReportData
import com.omkar.dairy.domain.model.DairyPerformanceReportData
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.FatSnfAnalysisReportData
import com.omkar.dairy.domain.model.FeedCustomerLedgerReportData
import com.omkar.dairy.domain.model.FeedSalesStockReportData
import com.omkar.dairy.domain.model.FinancialSummaryReportData
import com.omkar.dairy.domain.model.PeriodComparisonReportData
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MilkTypeReportData
import com.omkar.dairy.domain.model.MonthlyReportData
import com.omkar.dairy.domain.model.OutstandingReportData
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentReportData
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.SessionReportData
import com.omkar.dairy.domain.model.YearlyReportData
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.util.Locale

/**
 * Native Android PdfDocument generator for Phase 7 Reports & Analytics.
 * Uses pure white pages, minimal teal-green headers, dark navy ink, embedded Devanagari fonts,
 * ₹ glyph safeguard, non-overlapping table columns, and "Page X of Y" pagination.
 */
class ReportPdfGenerator(private val context: Context) {

    companion object {
        const val PAGE_WIDTH = 595
        const val PAGE_HEIGHT = 842
        private const val MARGIN = 32f
        private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN * 2)
        private const val BOTTOM_LIMIT = PAGE_HEIGHT - 56f

        private const val COLOR_NAVY = 0xFF0F2942.toInt()
        private const val COLOR_MUTED = 0xFF475E75.toInt()
        private const val COLOR_TEAL = 0xFF0D7377.toInt()
        private const val COLOR_TEAL_LIGHT = 0xFFE6F4F1.toInt()
        private const val COLOR_BORDER = 0xFFCBD5E1.toInt()
        private const val COLOR_ROW_ALT = 0xFFF8FAFC.toInt()
        private const val COLOR_AMBER = 0xFFB45309.toInt()
        private const val COLOR_AMBER_BG = 0xFFFEF3C7.toInt()

        fun reportsDirectory(context: Context): File {
            return File(context.filesDir, "reports").apply {
                if (!exists()) mkdirs()
            }
        }

        fun buildReportFile(context: Context, prefix: String, token: String): File {
            val safeToken = token.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val fileName = "${prefix}_${safeToken}.pdf"
            return File(reportsDirectory(context), fileName)
        }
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

    private class PagedDocumentBuilder(
        private val generator: ReportPdfGenerator,
        private val dairyProfile: DairyProfile?,
        private val title: String,
        private val dateRangeLabel: String,
        private val generatedTimestampLabel: String,
        private val isMr: Boolean,
        private val dryRun: Boolean,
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
            y = generator.drawFullReportHeader(
                canvas = canvas,
                dairyProfile = dairyProfile,
                reportTitle = title,
                dateRangeLabel = dateRangeLabel,
                generatedTimestampLabel = generatedTimestampLabel,
                isMr = isMr,
                dryRun = dryRun
            )
        }

        fun ensureSpace(neededHeight: Float, repeatTableHeader: (() -> Unit)? = null) {
            if (y + neededHeight <= BOTTOM_LIMIT) return
            if (!dryRun) {
                val pdfDoc = requireNotNull(doc)
                currentPage?.let { page ->
                    generator.drawPageFooter(
                        canvas = page.canvas,
                        pageNo = pageCount,
                        totalPages = totalPagesKnown,
                        isMr = isMr
                    )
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
            y = generator.drawContinuationHeader(canvas, title, dateRangeLabel)
            repeatTableHeader?.invoke()
        }

        fun finishCurrentAndWrite(file: File): Pair<Boolean, Int> {
            val pdfDoc = requireNotNull(doc)
            currentPage?.let { page ->
                generator.drawPageFooter(
                    canvas = page.canvas,
                    pageNo = pageCount,
                    totalPages = totalPagesKnown,
                    isMr = isMr
                )
                pdfDoc.finishPage(page)
            }
            currentPage = null
            val ok = generator.writeDocument(pdfDoc, file)
            return ok to totalPagesKnown
        }
    }

    private fun generatePagedReport(
        file: File,
        dairyProfile: DairyProfile?,
        title: String,
        dateRangeLabel: String,
        generatedAtMillis: Long,
        language: AppLanguage,
        renderContent: (PagedDocumentBuilder) -> Unit
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val tsLabel = DateTimeFormatterUtil.formatTimestamp(generatedAtMillis, language.code)

        // Pass 1: measure exact total pages without allocating native PdfDocument pages.
        val dryBuilder = PagedDocumentBuilder(
            generator = this,
            dairyProfile = dairyProfile,
            title = title,
            dateRangeLabel = dateRangeLabel,
            generatedTimestampLabel = tsLabel,
            isMr = isMr,
            dryRun = true,
            totalPagesKnown = 1,
            doc = null
        )
        dryBuilder.startFirstPage()
        renderContent(dryBuilder)
        val totalPages = dryBuilder.pageCount.coerceAtLeast(1)

        // Pass 2: render real PDF pages, finishing each page before starting the next.
        val doc = PdfDocument()
        return try {
            val realBuilder = PagedDocumentBuilder(
                generator = this,
                dairyProfile = dairyProfile,
                title = title,
                dateRangeLabel = dateRangeLabel,
                generatedTimestampLabel = tsLabel,
                isMr = isMr,
                dryRun = false,
                totalPagesKnown = totalPages,
                doc = doc
            )
            realBuilder.startFirstPage()
            renderContent(realBuilder)
            realBuilder.finishCurrentAndWrite(file)
        } finally {
            runCatching { doc.close() }
        }
    }

    fun generateDailyReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: DailyMilkReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "दैनिक दूध संकलन अहवाल" else "DAILY MILK COLLECTION REPORT"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->

        b.y = drawKeyValueGrid(
            b.canvas, b.y,
            if (isMr) "संकलन सारांश" else "Collection Summary",
            listOf(
                (if (isMr) "गाय दूध" else "Cow Milk") to litersStr(report.cowLiters),
                (if (isMr) "म्हैस दूध" else "Buffalo Milk") to litersStr(report.buffaloLiters),
                (if (isMr) "सकाळ संकलन" else "Morning Milk") to litersStr(report.morningLiters),
                (if (isMr) "संध्याकाळ संकलन" else "Evening Milk") to litersStr(report.eveningLiters),
                (if (isMr) "एकूण दूध" else "Total Milk") to litersStr(report.totalLiters),
                (if (isMr) "सरासरी Fat / SNF" else "Avg Fat / SNF") to "${dec2(report.avgFat)} / ${dec2(report.avgSnf)}",
                (if (isMr) "निश्चित दूध रक्कम" else "Confirmed Milk Amount") to rupeeStr(report.confirmedMilkAmount),
                (if (isMr) "दर प्रलंबित नोंदी" else "Rate Pending Records") to "${report.pendingRateCount} (${litersStr(report.pendingRateLiters)})"
            )
        ) + 10f

        b.ensureSpace(120f)
        b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "सत्र व दूध प्रकारनिहाय विभागणी" else "Milk Type & Session Breakdown")
        val splitCols = listOf(
            ColumnSpec(if (isMr) "विभाग" else "Category", 0.34f),
            ColumnSpec(if (isMr) "नोंदी" else "Count", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "लिटर" else "Liters", 0.22f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "निश्चित रक्कम" else "Confirmed Amt", 0.30f, Paint.Align.RIGHT)
        )
        b.y = drawTableHeader(b.canvas, b.y, splitCols)
        val splitRows = listOf(
            listOf(if (isMr) "गाय - सकाळ" else "Cow Morning", "${report.cowMorning.recordCount}", litersStr(report.cowMorning.liters), rupeeStr(report.cowMorning.confirmedAmount)),
            listOf(if (isMr) "गाय - संध्याकाळ" else "Cow Evening", "${report.cowEvening.recordCount}", litersStr(report.cowEvening.liters), rupeeStr(report.cowEvening.confirmedAmount)),
            listOf(if (isMr) "म्हैस - सकाळ" else "Buffalo Morning", "${report.buffaloMorning.recordCount}", litersStr(report.buffaloMorning.liters), rupeeStr(report.buffaloMorning.confirmedAmount)),
            listOf(if (isMr) "म्हैस - संध्याकाळ" else "Buffalo Evening", "${report.buffaloEvening.recordCount}", litersStr(report.buffaloEvening.liters), rupeeStr(report.buffaloEvening.confirmedAmount))
        )
        splitRows.forEachIndexed { idx, row ->
            b.y = drawTableRow(b.canvas, b.y, splitCols, row, idx % 2 == 1)
        }
        b.y += 12f

        b.ensureSpace(70f)
        b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "संकलन नोंदी तपशील" else "Collection Records")
        val collCols = collectionTableCols(isMr)
        val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, collCols) }
        drawHeader()
        if (report.collections.isEmpty()) {
            b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "निवडलेल्या कालावधीत नोंदी नाहीत." else "No records found in selected range.")
        } else {
            report.collections.forEachIndexed { idx, item ->
                b.ensureSpace(22f, drawHeader)
                b.y = drawTableRow(b.canvas, b.y, collCols, collectionTableRow(item, isMr), idx % 2 == 1)
            }
            b.ensureSpace(24f)
            b.y = drawTableTotalRow(
                b.canvas, b.y, collCols,
                listOf(
                    if (isMr) "एकूण" else "Total",
                    "${report.collections.size}",
                    "-",
                    litersStr(report.totalLiters),
                    dec2(report.avgFat),
                    dec2(report.avgSnf),
                    "-",
                    rupeeStr(report.confirmedMilkAmount)
                )
            )
        }
        }
    }

    fun generateFatSnfReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: FatSnfAnalysisReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "Fat आणि SNF गुणवत्ता विश्लेषण अहवाल" else "FAT & SNF QUALITY ANALYSIS"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->
            b.y = drawKeyValueGrid(
                b.canvas, b.y,
                if (isMr) "एकूण गुणवत्ता सारांश" else "Quality Summary",
                listOf(
                    (if (isMr) "एकूण नोंदी / लिटर" else "Entries / Liters") to "${report.totalRecords} (${litersStr(report.totalLiters)})",
                    (if (isMr) "सरासरी Fat / SNF" else "Overall Avg Fat / SNF") to "${dec2(report.overallAvgFat)} / ${dec2(report.overallAvgSnf)}",
                    (if (isMr) "गाय Fat / SNF" else "Cow Avg Fat / SNF") to "${dec2(report.cowAvgFat)} / ${dec2(report.cowAvgSnf)}",
                    (if (isMr) "म्हैस Fat / SNF" else "Buffalo Avg Fat / SNF") to "${dec2(report.buffaloAvgFat)} / ${dec2(report.buffaloAvgSnf)}",
                    (if (isMr) "किमान-कमाल Fat" else "Min-Max Fat") to "${dec2(report.minFat)} - ${dec2(report.maxFat)}",
                    (if (isMr) "किमान-कमाल SNF" else "Min-Max SNF") to "${dec2(report.minSnf)} - ${dec2(report.maxSnf)}"
                )
            ) + 12f

            val cols = listOf(
                ColumnSpec(if (isMr) "ग्राहक" else "Customer", 0.34f),
                ColumnSpec(if (isMr) "नोंदी" else "Count", 0.10f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "लिटर" else "Liters", 0.15f, Paint.Align.RIGHT),
                ColumnSpec("Fat", 0.11f, Paint.Align.RIGHT),
                ColumnSpec("SNF", 0.11f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "रक्कम" else "Amount", 0.19f, Paint.Align.RIGHT)
            )
            val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
            b.ensureSpace(60f)
            b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "ग्राहकनिहाय गुणवत्ता" else "Customer Quality Breakdown")
            drawHeader()
            if (report.customerRows.isEmpty()) {
                b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "नोंदी आढळल्या नाहीत." else "No records found.")
            } else {
                report.customerRows.forEachIndexed { idx, row ->
                    b.ensureSpace(22f, drawHeader)
                    b.y = drawTableRow(
                        b.canvas, b.y, cols,
                        listOf(
                            "${row.customerName} (${row.customerCode})",
                            "${row.collectionCount}",
                            dec2(row.totalLiters),
                            dec2(row.avgFat),
                            dec2(row.avgSnf),
                            rupeeStr(row.confirmedAmount)
                        ),
                        idx % 2 == 1
                    )
                }
            }
        }
    }

    fun generateFeedSalesStockReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: FeedSalesStockReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "पशुखाद्य विक्री आणि साठा अहवाल" else "ANIMAL FEED SALES & STOCK REPORT"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->
            b.y = drawKeyValueGrid(
                b.canvas, b.y,
                if (isMr) "साठा व विक्री सारांश" else "Stock & Sales Summary",
                listOf(
                    (if (isMr) "उत्पादने (सक्रिय)" else "Products (Active)") to "${report.totalProducts} (${report.activeProducts})",
                    (if (isMr) "कमी साठा उत्पादने" else "Low Stock Products") to "${report.lowStockProductsCount}",
                    (if (isMr) "एकूण साठा मूल्य" else "Inventory Value") to rupeeStr(report.totalInventoryValue),
                    (if (isMr) "कालावधीतील विक्री" else "Feed Sales") to rupeeStr(report.totalSalesAmountInRange),
                    (if (isMr) "रोख / बिल कपात" else "Paid / Bill Deducted") to "${rupeeStr(report.totalPaidAtSaleInRange)} / ${rupeeStr(report.totalBillDeductedInRange)}",
                    (if (isMr) "ग्राहक बाकी" else "Customer Outstanding") to rupeeStr(report.totalCustomerOutstanding)
                )
            ) + 12f

            val cols = listOf(
                ColumnSpec(if (isMr) "उत्पादन" else "Product", 0.34f),
                ColumnSpec(if (isMr) "साठा" else "Stock", 0.14f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "विक्री दर" else "Price", 0.16f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "साठा मूल्य" else "Stock Val", 0.18f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "विक्री रक्कम" else "Sold Amt", 0.18f, Paint.Align.RIGHT)
            )
            val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
            b.ensureSpace(60f)
            b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "उत्पादननिहाय साठा व विक्री" else "Product Stock & Sales")
            drawHeader()
            if (report.productRows.isEmpty()) {
                b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "पशुखाद्य उत्पादने नाहीत." else "No feed products found.")
            } else {
                report.productRows.forEachIndexed { idx, row ->
                    b.ensureSpace(22f, drawHeader)
                    val flag = if (row.isLowStock) " *" else ""
                    b.y = drawTableRow(
                        b.canvas, b.y, cols,
                        listOf(
                            "${row.productName}$flag",
                            "${dec2(row.stockQuantity)} ${row.unitLabel}",
                            rupeeStr(row.sellingPrice),
                            rupeeStr(row.inventoryValue),
                            rupeeStr(row.soldAmountInRange)
                        ),
                        idx % 2 == 1
                    )
                }
            }
        }
    }

    fun generateFeedCustomerLedgerReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: FeedCustomerLedgerReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "पशुखाद्य ग्राहक खातेवही अहवाल" else "ANIMAL FEED CUSTOMER LEDGER"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->
            b.y = drawKeyValueGrid(
                b.canvas, b.y,
                if (isMr) "ग्राहक खाते सारांश" else "Customer Feed Ledger Summary",
                listOf(
                    (if (isMr) "एकूण ग्राहक" else "Customers") to "${report.totalCustomersWithFeed}",
                    (if (isMr) "एकूण विक्री" else "Total Sales") to rupeeStr(report.totalSalesAmount),
                    (if (isMr) "थेट पेमेंट" else "Direct Paid") to rupeeStr(report.totalDirectPaid),
                    (if (isMr) "दूध बिलातून कपात" else "Bill Deducted") to rupeeStr(report.totalBillDeducted),
                    (if (isMr) "एकूण येणे बाकी" else "Total Outstanding") to rupeeStr(report.totalOutstandingDue)
                )
            ) + 12f

            val cols = listOf(
                ColumnSpec(if (isMr) "ग्राहक" else "Customer", 0.34f),
                ColumnSpec(if (isMr) "खरेदी" else "Purchased", 0.17f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "थेट जमा" else "Paid", 0.16f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "बिल कपात" else "Bill Ded.", 0.16f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "बाकी" else "Due", 0.17f, Paint.Align.RIGHT)
            )
            val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
            b.ensureSpace(60f)
            b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "ग्राहकनिहाय तपशील" else "Customer Breakdown")
            drawHeader()
            if (report.rows.isEmpty()) {
                b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "नोंदी आढळल्या नाहीत." else "No records found.")
            } else {
                report.rows.forEachIndexed { idx, row ->
                    b.ensureSpace(22f, drawHeader)
                    b.y = drawTableRow(
                        b.canvas, b.y, cols,
                        listOf(
                            "${row.customerName} (${row.customerCode})",
                            rupeeStr(row.totalFeedPurchased),
                            rupeeStr(row.totalFeedPaidDirect),
                            rupeeStr(row.totalFeedBillDeducted),
                            rupeeStr(row.feedOutstandingDue)
                        ),
                        idx % 2 == 1
                    )
                }
            }
        }
    }

    fun generateDairyPerformanceReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: DairyPerformanceReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "डेअरीनिहाय व्यवसाय कामगिरी अहवाल" else "DAIRY PERFORMANCE REPORT"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->
            b.y = drawKeyValueGrid(
                b.canvas, b.y,
                if (isMr) "एकत्रित व्यवसाय सारांश" else "Business Overview",
                listOf(
                    (if (isMr) "एकूण डेअरी" else "Total Dairies") to "${report.totalDairies}",
                    (if (isMr) "एकूण संकलित दूध" else "Total Liters") to litersStr(report.totalLiters),
                    (if (isMr) "एकूण उत्पन्न" else "Total Income") to rupeeStr(report.totalIncome),
                    (if (isMr) "एकूण खर्च" else "Total Expenses") to rupeeStr(report.totalExpenses),
                    (if (isMr) "निव्वळ नफा / तोटा" else "Net Profit / Loss") to rupeeStr(report.totalNetProfitOrLoss)
                )
            ) + 12f

            val cols = listOf(
                ColumnSpec(if (isMr) "डेअरी" else "Dairy", 0.30f),
                ColumnSpec(if (isMr) "ग्राहक" else "Cust", 0.10f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "लिटर" else "Liters", 0.15f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "उत्पन्न" else "Income", 0.15f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "खर्च" else "Expense", 0.15f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "नफा/तोटा" else "Net P&L", 0.15f, Paint.Align.RIGHT)
            )
            val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
            b.ensureSpace(60f)
            b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "डेअरीनिहाय कामगिरी" else "Dairy Breakdown")
            drawHeader()
            if (report.rows.isEmpty()) {
                b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "डेअरी नोंदी नाहीत." else "No dairy records found.")
            } else {
                report.rows.forEachIndexed { idx, row ->
                    b.ensureSpace(22f, drawHeader)
                    b.y = drawTableRow(
                        b.canvas, b.y, cols,
                        listOf(
                            "${row.dairyName} (${row.dairyCode})",
                            "${row.customerCount}",
                            dec2(row.totalLiters),
                            rupeeStr(row.totalIncome),
                            rupeeStr(row.totalExpenses),
                            rupeeStr(row.netProfitOrLoss)
                        ),
                        idx % 2 == 1
                    )
                }
            }
        }
    }

    fun generatePeriodComparisonReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: PeriodComparisonReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "मासिक आणि वार्षिक तुलना अहवाल" else "MONTHLY & YEARLY COMPARISON REPORT"
        val range = "${report.currentMonth.periodLabel} vs ${report.previousMonth.periodLabel}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->
            b.y = drawKeyValueGrid(
                b.canvas, b.y,
                if (isMr) "बदल टक्केवारी (MoM & YoY)" else "Period Growth Comparison",
                listOf(
                    (if (isMr) "मासिक दूध बदल" else "MoM Liters Change") to "${report.momLitersDeltaPct}%",
                    (if (isMr) "मासिक उत्पन्न बदल" else "MoM Income Change") to "${report.momIncomeDeltaPct}%",
                    (if (isMr) "मासिक नफा बदल" else "MoM Profit Change") to "${report.momProfitDeltaPct}%",
                    (if (isMr) "वार्षिक दूध बदल" else "YoY Liters Change") to "${report.yoyLitersDeltaPct}%",
                    (if (isMr) "वार्षिक उत्पन्न बदल" else "YoY Income Change") to "${report.yoyIncomeDeltaPct}%",
                    (if (isMr) "वार्षिक नफा बदल" else "YoY Profit Change") to "${report.yoyProfitDeltaPct}%"
                )
            ) + 12f

            val cols = listOf(
                ColumnSpec(if (isMr) "कालावधी" else "Period", 0.28f),
                ColumnSpec(if (isMr) "लिटर" else "Liters", 0.16f, Paint.Align.RIGHT),
                ColumnSpec("Fat/SNF", 0.14f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "उत्पन्न" else "Income", 0.14f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "खर्च" else "Expenses", 0.14f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "नफा/तोटा" else "Net P&L", 0.14f, Paint.Align.RIGHT)
            )
            val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
            b.ensureSpace(60f)
            b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "तुलनात्मक कालावधी" else "Period Comparison")
            drawHeader()
            listOf(report.currentMonth, report.previousMonth, report.currentYear, report.previousYear).forEachIndexed { idx, m ->
                b.ensureSpace(22f, drawHeader)
                b.y = drawTableRow(
                    b.canvas, b.y, cols,
                    listOf(
                        m.periodLabel,
                        dec2(m.totalLiters),
                        "${dec2(m.avgFat)}/${dec2(m.avgSnf)}",
                        rupeeStr(m.totalIncome),
                        rupeeStr(m.totalExpenses),
                        rupeeStr(m.netProfitOrLoss)
                    ),
                    idx % 2 == 1
                )
            }
        }
    }


    fun generateMonthlyReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: MonthlyReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "मासिक दूध व आर्थिक अहवाल" else "MONTHLY MILK & FINANCIAL REPORT"
        val range = String.format(Locale.US, "%02d/%04d (%s - %s)", report.month, report.year, DateTimeFormatterUtil.formatIndianDate(report.startDate), DateTimeFormatterUtil.formatIndianDate(report.endDate))
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->

        b.y = drawKeyValueGrid(
            b.canvas, b.y,
            if (isMr) "मासिक सारांश" else "Monthly Summary",
            listOf(
                (if (isMr) "एकूण गाय दूध" else "Total Cow Milk") to litersStr(report.cowLiters),
                (if (isMr) "एकूण म्हैस दूध" else "Total Buffalo Milk") to litersStr(report.buffaloLiters),
                (if (isMr) "एकूण दूध लिटर" else "Total Milk Liters") to litersStr(report.totalLiters),
                (if (isMr) "सकाळ / संध्याकाळ" else "Morning / Evening") to "${dec2(report.morningLiters)} L / ${dec2(report.eveningLiters)} L",
                (if (isMr) "निश्चित दूध रक्कम" else "Confirmed Milk Amount") to rupeeStr(report.confirmedMilkAmount),
                (if (isMr) "एकूण पेमेंट" else "Total Payments") to rupeeStr(report.paymentsReceived),
                (if (isMr) "एकूण अॅडव्हान्स" else "Total Advances") to rupeeStr(report.advanceReceived),
                (if (isMr) "एकूण देय थकबाकी" else "Total Milk Payable") to rupeeStr(report.totalOutstandingPayable),
                (if (isMr) "दर प्रलंबित नोंदी" else "Rate Pending Count") to "${report.pendingRateCount} (${litersStr(report.pendingRateLiters)})"
            )
        ) + 12f

        val cols = listOf(
            ColumnSpec(if (isMr) "दिनांक" else "Date", 0.18f),
            ColumnSpec(if (isMr) "गाय (L)" else "Cow (L)", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "म्हैस (L)" else "Buf (L)", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "सकाळ/संध्या" else "Morn/Eve", 0.20f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "एकूण (L)" else "Total (L)", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "रक्कम" else "Amount", 0.20f, Paint.Align.RIGHT)
        )
        val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
        b.ensureSpace(60f)
        b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "दिनांकनिहाय संकलन सारांश" else "Day-wise Collection Summary")
        drawHeader()

        if (report.dayWiseSummaries.isEmpty()) {
            b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "या महिन्यात संकलन नोंदी नाहीत." else "No collections in this month.")
        } else {
            report.dayWiseSummaries.forEachIndexed { idx, d ->
                b.ensureSpace(22f, drawHeader)
                b.y = drawTableRow(
                    b.canvas, b.y, cols,
                    listOf(
                        DateTimeFormatterUtil.formatIndianDate(d.dateIso),
                        dec2(d.cowLiters),
                        dec2(d.buffaloLiters),
                        "${dec2(d.morningLiters)} / ${dec2(d.eveningLiters)}",
                        dec2(d.totalLiters),
                        rupeeStr(d.confirmedAmount)
                    ),
                    idx % 2 == 1
                )
            }
            b.ensureSpace(24f)
            b.y = drawTableTotalRow(
                b.canvas, b.y, cols,
                listOf(
                    if (isMr) "मासिक एकूण" else "Monthly Total",
                    dec2(report.cowLiters),
                    dec2(report.buffaloLiters),
                    "${dec2(report.morningLiters)} / ${dec2(report.eveningLiters)}",
                    dec2(report.totalLiters),
                    rupeeStr(report.confirmedMilkAmount)
                )
            )
        }
        }
    }

    fun generateYearlyReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: YearlyReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "वार्षिक दूध व आर्थिक अहवाल" else "YEARLY MILK & FINANCIAL REPORT"
        val range = "${report.year} (${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)})"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->

        b.y = drawKeyValueGrid(
            b.canvas, b.y,
            if (isMr) "वार्षिक सारांश" else "Yearly Summary",
            listOf(
                (if (isMr) "एकूण दूध लिटर" else "Total Milk Liters") to litersStr(report.totalLiters),
                (if (isMr) "गाय / म्हैस दूध" else "Cow / Buffalo") to "${dec2(report.cowLiters)} L / ${dec2(report.buffaloLiters)} L",
                (if (isMr) "निश्चित दूध रक्कम" else "Confirmed Milk Amount") to rupeeStr(report.confirmedMilkAmount),
                (if (isMr) "एकूण पेमेंट" else "Total Payments") to rupeeStr(report.totalPayments),
                (if (isMr) "एकूण अॅडव्हान्स" else "Total Advances") to rupeeStr(report.totalAdvances),
                (if (isMr) "एकूण देय थकबाकी" else "Total Outstanding") to rupeeStr(report.totalOutstandingPayable)
            )
        ) + 12f

        val cols = listOf(
            ColumnSpec(if (isMr) "महिना" else "Month", 0.14f),
            ColumnSpec(if (isMr) "गाय (L)" else "Cow (L)", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "म्हैस (L)" else "Buf (L)", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "एकूण (L)" else "Total (L)", 0.15f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "दूध रक्कम" else "Milk Amt", 0.16f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "पेमेंट" else "Payments", 0.14f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "अॅडव्हान्स" else "Advance", 0.13f, Paint.Align.RIGHT)
        )
        val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
        b.ensureSpace(60f)
        b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "महिन्यानुसार तुलना तक्ता" else "Month-wise Comparison")
        drawHeader()

        report.monthWiseComparisons.forEachIndexed { idx, m ->
            b.ensureSpace(22f, drawHeader)
            b.y = drawTableRow(
                b.canvas, b.y, cols,
                listOf(
                    monthShort(m.month, isMr),
                    dec2(m.cowLiters),
                    dec2(m.buffaloLiters),
                    dec2(m.totalLiters),
                    rupeeStr(m.confirmedAmount),
                    rupeeStr(m.paymentsAmount),
                    rupeeStr(m.advanceAmount)
                ),
                idx % 2 == 1
            )
        }
        b.ensureSpace(24f)
        b.y = drawTableTotalRow(
            b.canvas, b.y, cols,
            listOf(
                if (isMr) "वार्षिक एकूण" else "Total",
                dec2(report.cowLiters),
                dec2(report.buffaloLiters),
                dec2(report.totalLiters),
                rupeeStr(report.confirmedMilkAmount),
                rupeeStr(report.totalPayments),
                rupeeStr(report.totalAdvances)
            )
        )
        }
    }

    fun generateCustomerReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: CustomerWiseReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "ग्राहकनिहाय अहवाल व खाते स्टेटमेंट" else "CUSTOMER REPORT & STATEMENT"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->

        b.y = drawKeyValueGrid(
            b.canvas, b.y,
            "${report.customer.customerName} (${report.customer.customerCode}) • ${report.customer.mobileNumber}",
            listOf(
                (if (isMr) "गाय / म्हैस दूध" else "Cow / Buffalo") to "${dec2(report.cowLiters)} L / ${dec2(report.buffaloLiters)} L",
                (if (isMr) "सकाळ / संध्याकाळ" else "Morning / Evening") to "${dec2(report.morningLiters)} L / ${dec2(report.eveningLiters)} L",
                (if (isMr) "कालावधीतील दूध बिल" else "Confirmed Milk Amount") to rupeeStr(report.confirmedMilkAmount),
                (if (isMr) "कालावधीतील पेमेंट" else "Payments in Range") to rupeeStr(report.totalPaymentsInRange),
                (if (isMr) "अॅडव्हान्स घेतलेले" else "Advances Received") to rupeeStr(report.totalAdvanceReceivedInRange),
                (if (isMr) "अॅडव्हान्स समायोजन" else "Advance Adjusted") to rupeeStr(report.totalAdvanceAdjustedInRange),
                (if (isMr) "निव्वळ दूध देय शिल्लक" else "Milk Payable Balance") to rupeeStr(report.milkPayableBalance),
                (if (isMr) "स्वतंत्र अॅडव्हान्स शिल्लक" else "Advance Outstanding") to rupeeStr(report.advanceOutstandingBalance)
            )
        ) + 12f

        val cols = listOf(
            ColumnSpec(if (isMr) "दिनांक" else "Date", 0.15f),
            ColumnSpec(if (isMr) "प्रकार" else "Type", 0.18f),
            ColumnSpec(if (isMr) "तपशील" else "Description", 0.27f),
            ColumnSpec(if (isMr) "जमा" else "Credit", 0.13f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "नावे" else "Debit", 0.13f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "शिल्लक" else "Payable", 0.14f, Paint.Align.RIGHT)
        )
        val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
        b.ensureSpace(60f)
        b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "ग्राहक व्यवहार इतिहास" else "Customer Transaction History")
        drawHeader()

        if (report.transactions.isEmpty()) {
            b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "निवडलेल्या कालावधीत व्यवहार नाहीत." else "No ledger transactions in selected date range.")
        } else {
            report.transactions.forEachIndexed { idx, row ->
                val tx = row.transaction
                b.ensureSpace(22f, drawHeader)
                b.y = drawTableRow(
                    b.canvas, b.y, cols,
                    listOf(
                        DateTimeFormatterUtil.formatIndianDate(tx.transactionDate),
                        txTypeLabel(tx.transactionType, isMr),
                        tx.description,
                        if (tx.creditAmount > BigDecimal.ZERO) rupeeStr(tx.creditAmount) else "-",
                        if (tx.debitAmount > BigDecimal.ZERO) rupeeStr(tx.debitAmount) else "-",
                        rupeeStr(row.runningPayableBalance)
                    ),
                    idx % 2 == 1
                )
            }
        }
        }
    }

    fun generateMilkTypeReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: MilkTypeReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = when (report.milkType) {
            MilkType.COW -> if (isMr) "गाय दूध संकलन अहवाल" else "COW MILK REPORT"
            else -> if (isMr) "म्हैस दूध संकलन अहवाल" else "BUFFALO MILK REPORT"
        }
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->

        b.y = drawKeyValueGrid(
            b.canvas, b.y,
            if (isMr) "दूध प्रकार सारांश" else "Milk Type Summary",
            listOf(
                (if (isMr) "एकूण लिटर" else "Total Liters") to litersStr(report.totalLiters),
                (if (isMr) "सकाळ / संध्याकाळ" else "Morning / Evening") to "${dec2(report.morningLiters)} L / ${dec2(report.eveningLiters)} L",
                (if (isMr) "सरासरी Fat / SNF" else "Avg Fat / SNF") to "${dec2(report.avgFat)} / ${dec2(report.avgSnf)}",
                (if (isMr) "निश्चित दूध रक्कम" else "Confirmed Amount") to rupeeStr(report.confirmedMilkAmount),
                (if (isMr) "एकूण संकलन नोंदी" else "Collection Count") to "${report.collectionCount}",
                (if (isMr) "दर प्रलंबित नोंदी" else "Rate Pending") to "${report.pendingRateCount} (${litersStr(report.pendingRateLiters)})"
            )
        ) + 12f

        val cols = collectionTableCols(isMr)
        val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
        b.ensureSpace(60f)
        b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "संकलन नोंदी" else "Collection Records")
        drawHeader()
        if (report.collections.isEmpty()) {
            b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "नोंदी उपलब्ध नाहीत." else "No records found.")
        } else {
            report.collections.forEachIndexed { idx, item ->
                b.ensureSpace(22f, drawHeader)
                b.y = drawTableRow(b.canvas, b.y, cols, collectionTableRow(item, isMr), idx % 2 == 1)
            }
            b.ensureSpace(24f)
            b.y = drawTableTotalRow(
                b.canvas, b.y, cols,
                listOf(
                    if (isMr) "एकूण" else "Total",
                    "${report.collectionCount}",
                    "-",
                    litersStr(report.totalLiters),
                    dec2(report.avgFat),
                    dec2(report.avgSnf),
                    "-",
                    rupeeStr(report.confirmedMilkAmount)
                )
            )
        }
        }
    }

    fun generateSessionReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: SessionReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = when (report.session) {
            CollectionSession.MORNING -> if (isMr) "सकाळ संकलन अहवाल" else "MORNING COLLECTION REPORT"
            CollectionSession.EVENING -> if (isMr) "संध्याकाळ संकलन अहवाल" else "EVENING COLLECTION REPORT"
        }
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->

        b.y = drawKeyValueGrid(
            b.canvas, b.y,
            if (isMr) "सत्र सारांश" else "Session Summary",
            listOf(
                (if (isMr) "गाय दूध" else "Cow Milk") to litersStr(report.cowLiters),
                (if (isMr) "म्हैस दूध" else "Buffalo Milk") to litersStr(report.buffaloLiters),
                (if (isMr) "एकूण लिटर" else "Total Liters") to litersStr(report.totalLiters),
                (if (isMr) "सरासरी Fat / SNF" else "Avg Fat / SNF") to "${dec2(report.avgFat)} / ${dec2(report.avgSnf)}",
                (if (isMr) "निश्चित रक्कम" else "Confirmed Amount") to rupeeStr(report.confirmedMilkAmount),
                (if (isMr) "संकलन नोंदी (प्रलंबित)" else "Records (Pending)") to "${report.collectionCount} (${report.pendingRateCount})"
            )
        ) + 12f

        val cols = collectionTableCols(isMr)
        val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
        b.ensureSpace(60f)
        b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "संकलन नोंदी" else "Collection Records")
        drawHeader()
        if (report.collections.isEmpty()) {
            b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "नोंदी उपलब्ध नाहीत." else "No records found.")
        } else {
            report.collections.forEachIndexed { idx, item ->
                b.ensureSpace(22f, drawHeader)
                b.y = drawTableRow(b.canvas, b.y, cols, collectionTableRow(item, isMr), idx % 2 == 1)
            }
            b.ensureSpace(24f)
            b.y = drawTableTotalRow(
                b.canvas, b.y, cols,
                listOf(
                    if (isMr) "एकूण" else "Total",
                    "${report.collectionCount}",
                    "-",
                    litersStr(report.totalLiters),
                    dec2(report.avgFat),
                    dec2(report.avgSnf),
                    "-",
                    rupeeStr(report.confirmedMilkAmount)
                )
            )
        }
        }
    }

    fun generatePaymentReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: PaymentReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "पेमेंट अहवाल" else "PAYMENT REPORT"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->

        b.y = drawKeyValueGrid(
            b.canvas, b.y,
            if (isMr) "पेमेंट सारांश" else "Payment Summary",
            listOf(
                (if (isMr) "एकूण पेमेंट रक्कम" else "Total Payments") to rupeeStr(report.totalPaymentAmount),
                (if (isMr) "एकूण व्यवहार" else "Payment Count") to "${report.paymentCount}"
            ) + report.modeTotals.map {
                paymentModeText(it.paymentMode, isMr) to "${rupeeStr(it.totalAmount)} (${it.count})"
            }
        ) + 12f

        val cols = listOf(
            ColumnSpec(if (isMr) "दिनांक" else "Date", 0.14f),
            ColumnSpec(if (isMr) "ग्राहक" else "Customer", 0.25f),
            ColumnSpec(if (isMr) "माध्यम" else "Mode", 0.16f),
            ColumnSpec(if (isMr) "संदर्भ / खाते नोंद" else "Ref / Ledger", 0.27f),
            ColumnSpec(if (isMr) "रक्कम" else "Amount", 0.18f, Paint.Align.RIGHT)
        )
        val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
        b.ensureSpace(60f)
        b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "पेमेंट नोंदी" else "Payment Entries")
        drawHeader()
        if (report.rows.isEmpty()) {
            b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "पेमेंट नोंदी आढळल्या नाहीत." else "No payments in selected date range.")
        } else {
            report.rows.forEachIndexed { idx, row ->
                b.ensureSpace(22f, drawHeader)
                val ref = listOfNotNull(row.referenceNumber, row.relatedLedgerReference).joinToString(" • ")
                b.y = drawTableRow(
                    b.canvas, b.y, cols,
                    listOf(
                        DateTimeFormatterUtil.formatIndianDate(row.paymentDate),
                        "${row.customerName} (${row.customerCode})",
                        paymentModeText(row.paymentMode, isMr),
                        ref,
                        rupeeStr(row.amount)
                    ),
                    idx % 2 == 1
                )
            }
            b.ensureSpace(24f)
            b.y = drawTableTotalRow(
                b.canvas, b.y, cols,
                listOf(if (isMr) "एकूण" else "Total", "${report.paymentCount}", "-", "-", rupeeStr(report.totalPaymentAmount))
            )
        }
        }
    }

    fun generateAdvanceReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: AdvanceReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "अॅडव्हान्स व समायोजन अहवाल" else "ADVANCE REPORT"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->

        b.y = drawKeyValueGrid(
            b.canvas, b.y,
            if (isMr) "अॅडव्हान्स सारांश (दूध उत्पन्नापासून स्वतंत्र)" else "Advance Summary (Separate from Milk Income)",
            listOf(
                (if (isMr) "एकूण दिलेला अॅडव्हान्स" else "Total Advance Given") to rupeeStr(report.totalAdvanceGiven),
                (if (isMr) "बिलात समायोजित रक्कम" else "Total Adjusted") to rupeeStr(report.totalAdvanceAdjusted),
                (if (isMr) "रोख परतफेड" else "Total Returned") to rupeeStr(report.totalAdvanceReturned),
                (if (isMr) "उर्वरित अॅडव्हान्स शिल्लक" else "Remaining Advance") to rupeeStr(report.totalRemainingAdvance)
            )
        ) + 12f

        val cols = listOf(
            ColumnSpec(if (isMr) "दिनांक" else "Date", 0.15f),
            ColumnSpec(if (isMr) "ग्राहक" else "Customer", 0.29f),
            ColumnSpec(if (isMr) "अॅडव्हान्स" else "Advance", 0.18f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "समायोजित" else "Adjusted", 0.19f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "शिल्लक" else "Remaining", 0.19f, Paint.Align.RIGHT)
        )
        val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
        b.ensureSpace(60f)
        b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "अॅडव्हान्स नोंदी" else "Advance Entries")
        drawHeader()
        if (report.rows.isEmpty()) {
            b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "अॅडव्हान्स नोंदी नाहीत." else "No advance records in selected date range.")
        } else {
            report.rows.forEachIndexed { idx, row ->
                b.ensureSpace(22f, drawHeader)
                b.y = drawTableRow(
                    b.canvas, b.y, cols,
                    listOf(
                        DateTimeFormatterUtil.formatIndianDate(row.advance.advanceDate),
                        "${row.advance.customerName} (${row.advance.customerCode})",
                        rupeeStr(row.advance.originalAmount),
                        rupeeStr(row.adjustedOrReturnedAmount),
                        rupeeStr(row.advance.remainingAmount)
                    ),
                    idx % 2 == 1
                )
            }
            b.ensureSpace(24f)
            b.y = drawTableTotalRow(
                b.canvas, b.y, cols,
                listOf(
                    if (isMr) "एकूण" else "Total",
                    "${report.rows.size}",
                    rupeeStr(report.totalAdvanceGiven),
                    rupeeStr(report.totalAdvanceAdjusted),
                    rupeeStr(report.totalRemainingAdvance)
                )
            )
        }
        }
    }

    fun generateOutstandingReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: OutstandingReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "थकबाकी अहवाल (दूध देय व अॅडव्हान्स स्वतंत्र)" else "OUTSTANDING REPORT"
        val range = DateTimeFormatterUtil.formatIndianDate(DateTimeFormatterUtil.todayIsoDate(generatedAtMillis))
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->

        b.y = drawKeyValueGrid(
            b.canvas, b.y,
            if (isMr) "एकत्रित सारांश" else "Overview",
            listOf(
                (if (isMr) "निश्चित दूध रक्कम" else "Total Confirmed Milk") to rupeeStr(report.totalConfirmedMilkAmount),
                (if (isMr) "एकूण दूध देय शिल्लक (A)" else "Milk Payable Balance (A)") to rupeeStr(report.totalRemainingMilkPayable),
                (if (isMr) "एकूण दिलेला अॅडव्हान्स" else "Total Advance Received") to rupeeStr(report.totalAdvanceReceived),
                (if (isMr) "एकूण उर्वरित अॅडव्हान्स (B)" else "Advance Outstanding (B)") to rupeeStr(report.totalRemainingAdvanceBalance)
            )
        ) + 12f

        val payCols = listOf(
            ColumnSpec(if (isMr) "ग्राहक नाव" else "Customer", 0.34f),
            ColumnSpec(if (isMr) "निश्चित दूध" else "Milk Bill", 0.22f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "पेमेंट व समायोजन" else "Paid/Adj", 0.22f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "देय शिल्लक" else "Milk Payable", 0.22f, Paint.Align.RIGHT)
        )
        val drawPayHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, payCols) }
        b.ensureSpace(60f)
        b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "A. दूध बिल देय शिल्लक (Milk Payable)" else "A. Milk Payable")
        drawPayHeader()
        if (report.milkPayableRows.isEmpty()) {
            b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "कोणतीही दूध देय थकबाकी नाही." else "No milk payable balances.")
        } else {
            report.milkPayableRows.forEachIndexed { idx, r ->
                b.ensureSpace(22f, drawPayHeader)
                b.y = drawTableRow(
                    b.canvas, b.y, payCols,
                    listOf(
                        "${r.customer.customerName} (${r.customer.customerCode})",
                        rupeeStr(r.confirmedMilkAmount),
                        rupeeStr(r.paymentsAndAdjustments),
                        rupeeStr(r.remainingMilkPayable)
                    ),
                    idx % 2 == 1
                )
            }
            b.ensureSpace(24f)
            b.y = drawTableTotalRow(
                b.canvas, b.y, payCols,
                listOf(
                    if (isMr) "एकूण दूध देय" else "Total Payable",
                    rupeeStr(report.totalConfirmedMilkAmount),
                    rupeeStr(report.totalPaymentsAndAdjustments),
                    rupeeStr(report.totalRemainingMilkPayable)
                )
            )
        }

        b.y += 14f
        val advCols = listOf(
            ColumnSpec(if (isMr) "ग्राहक नाव" else "Customer", 0.34f),
            ColumnSpec(if (isMr) "घेतलेला अॅडव्हान्स" else "Advance Given", 0.22f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "समायोजित" else "Adjusted", 0.22f, Paint.Align.RIGHT),
            ColumnSpec(if (isMr) "उर्वरित अॅडव्हान्स" else "Remaining Adv", 0.22f, Paint.Align.RIGHT)
        )
        val drawAdvHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, advCols) }
        b.ensureSpace(60f)
        b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "B. स्वतंत्र अॅडव्हान्स थकबाकी (Advance Outstanding)" else "B. Advance Outstanding")
        drawAdvHeader()
        if (report.advanceOutstandingRows.isEmpty()) {
            b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "कोणतीही अॅडव्हान्स शिल्लक नाही." else "No advance balances.")
        } else {
            report.advanceOutstandingRows.forEachIndexed { idx, r ->
                b.ensureSpace(22f, drawAdvHeader)
                b.y = drawTableRow(
                    b.canvas, b.y, advCols,
                    listOf(
                        "${r.customer.customerName} (${r.customer.customerCode})",
                        rupeeStr(r.advanceReceived),
                        rupeeStr(r.advanceAdjusted),
                        rupeeStr(r.remainingAdvanceBalance)
                    ),
                    idx % 2 == 1
                )
            }
            b.ensureSpace(24f)
            b.y = drawTableTotalRow(
                b.canvas, b.y, advCols,
                listOf(
                    if (isMr) "एकूण अॅडव्हान्स" else "Total Advance",
                    rupeeStr(report.totalAdvanceReceived),
                    rupeeStr(report.totalAdvanceAdjusted),
                    rupeeStr(report.totalRemainingAdvanceBalance)
                )
            )
        }
        }
    }

    fun generateFinancialSummaryPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: FinancialSummaryReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "आर्थिक सारांश अहवाल" else "FINANCIAL SUMMARY REPORT"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->

        b.y = drawKeyValueGrid(
            b.canvas, b.y,
            if (isMr) "सत्यापित आर्थिक तपशील" else "Verified Financial Summary",
            listOf(
                (if (isMr) "निश्चित दूध खरेदी रक्कम" else "Total Confirmed Milk Amount") to rupeeStr(report.totalConfirmedMilkAmount),
                (if (isMr) "गाय / म्हैस निश्चित रक्कम" else "Cow / Buffalo Amount") to "${rupeeStr(report.cowConfirmedAmount)} / ${rupeeStr(report.buffaloConfirmedAmount)}",
                (if (isMr) "दर प्रलंबित नोंदी (रक्कम समाविष्ट नाही)" else "Rate Pending (Excluded)") to "${report.pendingRateCount} (${litersStr(report.pendingRateLiters)})",
                (if (isMr) "ग्राहकांना दिलेले एकूण पेमेंट" else "Total Payments") to rupeeStr(report.totalPaymentsReceived),
                (if (isMr) "एकूण दिलेला अॅडव्हान्स" else "Total Advances Given") to rupeeStr(report.totalAdvancesReceived),
                (if (isMr) "अॅडव्हान्स समायोजन" else "Total Advance Adjustments") to rupeeStr(report.totalAdvanceAdjustments),
                (if (isMr) "एकूण खर्च (Expenses)" else "Total Expenses") to (report.totalExpenses?.let { rupeeStr(it) } ?: if (isMr) "उपलब्ध नाही" else "Unavailable"),
                (if (isMr) "निव्वळ नफा (Net Profit)" else "Net Profit") to (report.netProfit?.let { rupeeStr(it) } ?: if (isMr) "उपलब्ध नाही" else "Unavailable")
            )
        ) + 12f

        val noticeRect = RectF(MARGIN, b.y, PAGE_WIDTH - MARGIN, b.y + 52f)
        b.canvas.drawRoundRect(noticeRect, 6f, 6f, fillPaint(COLOR_AMBER_BG))
        b.canvas.drawRoundRect(noticeRect, 6f, 6f, linePaint(COLOR_AMBER, 0.8f))
        val msg1 = if (isMr) {
            "टीप: डेअरी खर्च व दूध विक्री मॉड्यूल अद्याप लागू नसल्यामुळे एकूण खर्च व निव्वळ नफा उपलब्ध नाहीत."
        } else {
            "Note: Dairy Expenses & Milk Sales modules are not implemented yet, so Total Expenses & Net Profit are unavailable."
        }
        val msg2 = if (isMr) {
            "दूध संकलन रक्कम हा नफा मानला जात नाही व अॅडव्हान्समधून काल्पनिक नफा मोजला जात नाही."
        } else {
            "Milk collection cost is never labeled as profit, and profit is never invented by subtracting advances."
        }
        drawMixedText(b.canvas, msg1, MARGIN + 10f, b.y + 20f, newPaint(8.8f, COLOR_AMBER, bold = true))
        drawMixedText(b.canvas, msg2, MARGIN + 10f, b.y + 38f, newPaint(8.5f, COLOR_NAVY))
        b.y = noticeRect.bottom + 12f

        if (report.paymentModeTotals.isNotEmpty()) {
            val cols = listOf(
                ColumnSpec(if (isMr) "पेमेंट माध्यम" else "Payment Mode", 0.50f),
                ColumnSpec(if (isMr) "संख्या" else "Count", 0.20f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "एकूण रक्कम" else "Total Amount", 0.30f, Paint.Align.RIGHT)
            )
            b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "पेमेंट माध्यमनिहाय वाटप" else "Payment Mode Distribution")
            b.y = drawTableHeader(b.canvas, b.y, cols)
            report.paymentModeTotals.forEachIndexed { idx, row ->
                b.ensureSpace(22f)
                b.y = drawTableRow(
                    b.canvas, b.y, cols,
                    listOf(paymentModeText(row.paymentMode, isMr), "${row.count}", rupeeStr(row.totalAmount)),
                    idx % 2 == 1
                )
            }
        }
        }
    }

    fun generateFatSnfReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: FatSnfAnalysisReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "Fat आणि SNF गुणवत्ता विश्लेषण अहवाल" else "FAT & SNF QUALITY ANALYSIS"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->
            b.y = drawKeyValueGrid(
                b.canvas, b.y,
                if (isMr) "एकूण गुणवत्ता सारांश" else "Quality Summary",
                listOf(
                    (if (isMr) "एकूण नोंदी / लिटर" else "Entries / Liters") to "${report.totalRecords} (${litersStr(report.totalLiters)})",
                    (if (isMr) "सरासरी Fat / SNF" else "Overall Avg Fat / SNF") to "${dec2(report.overallAvgFat)} / ${dec2(report.overallAvgSnf)}",
                    (if (isMr) "गाय Fat / SNF" else "Cow Avg Fat / SNF") to "${dec2(report.cowAvgFat)} / ${dec2(report.cowAvgSnf)}",
                    (if (isMr) "म्हैस Fat / SNF" else "Buffalo Avg Fat / SNF") to "${dec2(report.buffaloAvgFat)} / ${dec2(report.buffaloAvgSnf)}",
                    (if (isMr) "किमान-कमाल Fat" else "Min-Max Fat") to "${dec2(report.minFat)} - ${dec2(report.maxFat)}",
                    (if (isMr) "किमान-कमाल SNF" else "Min-Max SNF") to "${dec2(report.minSnf)} - ${dec2(report.maxSnf)}"
                )
            ) + 12f

            val cols = listOf(
                ColumnSpec(if (isMr) "ग्राहक" else "Customer", 0.34f),
                ColumnSpec(if (isMr) "नोंदी" else "Count", 0.10f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "लिटर" else "Liters", 0.15f, Paint.Align.RIGHT),
                ColumnSpec("Fat", 0.11f, Paint.Align.RIGHT),
                ColumnSpec("SNF", 0.11f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "रक्कम" else "Amount", 0.19f, Paint.Align.RIGHT)
            )
            val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
            b.ensureSpace(60f)
            b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "ग्राहकनिहाय गुणवत्ता" else "Customer Quality Breakdown")
            drawHeader()
            if (report.customerRows.isEmpty()) {
                b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "नोंदी आढळल्या नाहीत." else "No records found.")
            } else {
                report.customerRows.forEachIndexed { idx, row ->
                    b.ensureSpace(22f, drawHeader)
                    b.y = drawTableRow(
                        b.canvas, b.y, cols,
                        listOf(
                            "${row.customerName} (${row.customerCode})",
                            "${row.collectionCount}",
                            dec2(row.totalLiters),
                            dec2(row.avgFat),
                            dec2(row.avgSnf),
                            rupeeStr(row.confirmedAmount)
                        ),
                        idx % 2 == 1
                    )
                }
            }
        }
    }

    fun generateFeedSalesStockReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: FeedSalesStockReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "पशुखाद्य विक्री आणि साठा अहवाल" else "ANIMAL FEED SALES & STOCK REPORT"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->
            b.y = drawKeyValueGrid(
                b.canvas, b.y,
                if (isMr) "साठा व विक्री सारांश" else "Stock & Sales Summary",
                listOf(
                    (if (isMr) "उत्पादने (सक्रिय)" else "Products (Active)") to "${report.totalProducts} (${report.activeProducts})",
                    (if (isMr) "कमी साठा उत्पादने" else "Low Stock Products") to "${report.lowStockProductsCount}",
                    (if (isMr) "एकूण साठा मूल्य" else "Inventory Value") to rupeeStr(report.totalInventoryValue),
                    (if (isMr) "कालावधीतील विक्री" else "Feed Sales") to rupeeStr(report.totalSalesAmountInRange),
                    (if (isMr) "रोख / बिल कपात" else "Paid / Bill Deducted") to "${rupeeStr(report.totalPaidAtSaleInRange)} / ${rupeeStr(report.totalBillDeductedInRange)}",
                    (if (isMr) "ग्राहक बाकी" else "Customer Outstanding") to rupeeStr(report.totalCustomerOutstanding)
                )
            ) + 12f

            val cols = listOf(
                ColumnSpec(if (isMr) "उत्पादन" else "Product", 0.34f),
                ColumnSpec(if (isMr) "साठा" else "Stock", 0.14f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "विक्री दर" else "Price", 0.16f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "साठा मूल्य" else "Stock Val", 0.18f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "विक्री रक्कम" else "Sold Amt", 0.18f, Paint.Align.RIGHT)
            )
            val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
            b.ensureSpace(60f)
            b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "उत्पादननिहाय साठा व विक्री" else "Product Stock & Sales")
            drawHeader()
            if (report.productRows.isEmpty()) {
                b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "पशुखाद्य उत्पादने नाहीत." else "No feed products found.")
            } else {
                report.productRows.forEachIndexed { idx, row ->
                    b.ensureSpace(22f, drawHeader)
                    val flag = if (row.isLowStock) " *" else ""
                    b.y = drawTableRow(
                        b.canvas, b.y, cols,
                        listOf(
                            "${row.productName}$flag",
                            "${dec2(row.stockQuantity)} ${row.unitLabel}",
                            rupeeStr(row.sellingPrice),
                            rupeeStr(row.inventoryValue),
                            rupeeStr(row.soldAmountInRange)
                        ),
                        idx % 2 == 1
                    )
                }
            }
        }
    }

    fun generateFeedCustomerLedgerReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: FeedCustomerLedgerReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "पशुखाद्य ग्राहक खातेवही अहवाल" else "ANIMAL FEED CUSTOMER LEDGER"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->
            b.y = drawKeyValueGrid(
                b.canvas, b.y,
                if (isMr) "ग्राहक खाते सारांश" else "Customer Feed Ledger Summary",
                listOf(
                    (if (isMr) "एकूण ग्राहक" else "Customers") to "${report.totalCustomersWithFeed}",
                    (if (isMr) "एकूण विक्री" else "Total Sales") to rupeeStr(report.totalSalesAmount),
                    (if (isMr) "थेट पेमेंट" else "Direct Paid") to rupeeStr(report.totalDirectPaid),
                    (if (isMr) "दूध बिलातून कपात" else "Bill Deducted") to rupeeStr(report.totalBillDeducted),
                    (if (isMr) "एकूण येणे बाकी" else "Total Outstanding") to rupeeStr(report.totalOutstandingDue)
                )
            ) + 12f

            val cols = listOf(
                ColumnSpec(if (isMr) "ग्राहक" else "Customer", 0.34f),
                ColumnSpec(if (isMr) "खरेदी" else "Purchased", 0.17f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "थेट जमा" else "Paid", 0.16f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "बिल कपात" else "Bill Ded.", 0.16f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "बाकी" else "Due", 0.17f, Paint.Align.RIGHT)
            )
            val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
            b.ensureSpace(60f)
            b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "ग्राहकनिहाय तपशील" else "Customer Breakdown")
            drawHeader()
            if (report.rows.isEmpty()) {
                b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "नोंदी आढळल्या नाहीत." else "No records found.")
            } else {
                report.rows.forEachIndexed { idx, row ->
                    b.ensureSpace(22f, drawHeader)
                    b.y = drawTableRow(
                        b.canvas, b.y, cols,
                        listOf(
                            "${row.customerName} (${row.customerCode})",
                            rupeeStr(row.totalFeedPurchased),
                            rupeeStr(row.totalFeedPaidDirect),
                            rupeeStr(row.totalFeedBillDeducted),
                            rupeeStr(row.feedOutstandingDue)
                        ),
                        idx % 2 == 1
                    )
                }
            }
        }
    }

    fun generateDairyPerformanceReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: DairyPerformanceReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "डेअरीनिहाय व्यवसाय कामगिरी अहवाल" else "DAIRY PERFORMANCE REPORT"
        val range = "${DateTimeFormatterUtil.formatIndianDate(report.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(report.endDate)}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->
            b.y = drawKeyValueGrid(
                b.canvas, b.y,
                if (isMr) "एकत्रित व्यवसाय सारांश" else "Business Overview",
                listOf(
                    (if (isMr) "एकूण डेअरी" else "Total Dairies") to "${report.totalDairies}",
                    (if (isMr) "एकूण संकलित दूध" else "Total Liters") to litersStr(report.totalLiters),
                    (if (isMr) "एकूण उत्पन्न" else "Total Income") to rupeeStr(report.totalIncome),
                    (if (isMr) "एकूण खर्च" else "Total Expenses") to rupeeStr(report.totalExpenses),
                    (if (isMr) "निव्वळ नफा / तोटा" else "Net Profit / Loss") to rupeeStr(report.totalNetProfitOrLoss)
                )
            ) + 12f

            val cols = listOf(
                ColumnSpec(if (isMr) "डेअरी" else "Dairy", 0.30f),
                ColumnSpec(if (isMr) "ग्राहक" else "Cust", 0.10f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "लिटर" else "Liters", 0.15f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "उत्पन्न" else "Income", 0.15f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "खर्च" else "Expense", 0.15f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "नफा/तोटा" else "Net P&L", 0.15f, Paint.Align.RIGHT)
            )
            val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
            b.ensureSpace(60f)
            b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "डेअरीनिहाय कामगिरी" else "Dairy Breakdown")
            drawHeader()
            if (report.rows.isEmpty()) {
                b.y = drawEmptyTableRow(b.canvas, b.y, if (isMr) "डेअरी नोंदी नाहीत." else "No dairy records found.")
            } else {
                report.rows.forEachIndexed { idx, row ->
                    b.ensureSpace(22f, drawHeader)
                    b.y = drawTableRow(
                        b.canvas, b.y, cols,
                        listOf(
                            "${row.dairyName} (${row.dairyCode})",
                            "${row.customerCount}",
                            dec2(row.totalLiters),
                            rupeeStr(row.totalIncome),
                            rupeeStr(row.totalExpenses),
                            rupeeStr(row.netProfitOrLoss)
                        ),
                        idx % 2 == 1
                    )
                }
            }
        }
    }

    fun generatePeriodComparisonReportPdf(
        file: File,
        dairyProfile: DairyProfile?,
        report: PeriodComparisonReportData,
        language: AppLanguage,
        generatedAtMillis: Long = System.currentTimeMillis()
    ): Pair<Boolean, Int> {
        val isMr = language == AppLanguage.MARATHI
        val title = if (isMr) "मासिक आणि वार्षिक तुलना अहवाल" else "MONTHLY & YEARLY COMPARISON REPORT"
        val range = "${report.currentMonth.periodLabel} vs ${report.previousMonth.periodLabel}"
        return generatePagedReport(file, dairyProfile, title, range, generatedAtMillis, language) { b ->
            b.y = drawKeyValueGrid(
                b.canvas, b.y,
                if (isMr) "बदल टक्केवारी (MoM & YoY)" else "Period Growth Comparison",
                listOf(
                    (if (isMr) "मासिक दूध बदल" else "MoM Liters Change") to "${report.momLitersDeltaPct}%",
                    (if (isMr) "मासिक उत्पन्न बदल" else "MoM Income Change") to "${report.momIncomeDeltaPct}%",
                    (if (isMr) "मासिक नफा बदल" else "MoM Profit Change") to "${report.momProfitDeltaPct}%",
                    (if (isMr) "वार्षिक दूध बदल" else "YoY Liters Change") to "${report.yoyLitersDeltaPct}%",
                    (if (isMr) "वार्षिक उत्पन्न बदल" else "YoY Income Change") to "${report.yoyIncomeDeltaPct}%",
                    (if (isMr) "वार्षिक नफा बदल" else "YoY Profit Change") to "${report.yoyProfitDeltaPct}%"
                )
            ) + 12f

            val cols = listOf(
                ColumnSpec(if (isMr) "कालावधी" else "Period", 0.28f),
                ColumnSpec(if (isMr) "लिटर" else "Liters", 0.16f, Paint.Align.RIGHT),
                ColumnSpec("Fat/SNF", 0.14f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "उत्पन्न" else "Income", 0.14f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "खर्च" else "Expenses", 0.14f, Paint.Align.RIGHT),
                ColumnSpec(if (isMr) "नफा/तोटा" else "Net P&L", 0.14f, Paint.Align.RIGHT)
            )
            val drawHeader: () -> Unit = { b.y = drawTableHeader(b.canvas, b.y, cols) }
            b.ensureSpace(60f)
            b.y = drawSectionTitle(b.canvas, b.y, if (isMr) "तुलनात्मक कालावधी" else "Period Comparison")
            drawHeader()
            listOf(report.currentMonth, report.previousMonth, report.currentYear, report.previousYear).forEachIndexed { idx, m ->
                b.ensureSpace(22f, drawHeader)
                b.y = drawTableRow(
                    b.canvas, b.y, cols,
                    listOf(
                        m.periodLabel,
                        dec2(m.totalLiters),
                        "${dec2(m.avgFat)}/${dec2(m.avgSnf)}",
                        rupeeStr(m.totalIncome),
                        rupeeStr(m.totalExpenses),
                        rupeeStr(m.netProfitOrLoss)
                    ),
                    idx % 2 == 1
                )
            }
        }
    }

    private fun collectionTableCols(isMr: Boolean) = listOf(
        ColumnSpec(if (isMr) "दिनांक" else "Date", 0.13f),
        ColumnSpec(if (isMr) "ग्राहक" else "Customer", 0.22f),
        ColumnSpec(if (isMr) "प्रकार/सत्र" else "Type/Sess", 0.15f),
        ColumnSpec(if (isMr) "लिटर" else "Liters", 0.10f, Paint.Align.RIGHT),
        ColumnSpec("Fat", 0.08f, Paint.Align.RIGHT),
        ColumnSpec("SNF", 0.08f, Paint.Align.RIGHT),
        ColumnSpec(if (isMr) "दर" else "Rate", 0.10f, Paint.Align.RIGHT),
        ColumnSpec(if (isMr) "रक्कम" else "Amount", 0.14f, Paint.Align.RIGHT)
    )

    private fun collectionTableRow(c: MilkCollection, isMr: Boolean): List<String> {
        val typeText = when (c.milkType) {
            MilkType.COW -> if (isMr) "गाय" else "Cow"
            else -> if (isMr) "म्हैस" else "Buf"
        }
        val sessText = when (c.session) {
            CollectionSession.MORNING -> if (isMr) "सकाळ" else "Morn"
            CollectionSession.EVENING -> if (isMr) "संध्या" else "Eve"
        }
        val rateText = if (c.rateStatus == RateStatus.CALCULATED && c.ratePerLiter != null) {
            c.ratePerLiter.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
        } else {
            if (isMr) "प्रलंबित" else "Pending"
        }
        val amtText = if (c.rateStatus == RateStatus.CALCULATED && c.totalAmount != null) {
            rupeeStr(c.totalAmount)
        } else {
            if (isMr) "दर प्रलंबित" else "Pending"
        }
        return listOf(
            DateTimeFormatterUtil.formatIndianDate(c.collectionDate),
            c.customerNameSnapshot,
            "$typeText/$sessText",
            dec2(c.liters),
            dec2(c.fat),
            dec2(c.snf),
            rateText,
            amtText
        )
    }

    private fun drawFullReportHeader(
        canvas: Canvas,
        dairyProfile: DairyProfile?,
        reportTitle: String,
        dateRangeLabel: String,
        generatedTimestampLabel: String,
        isMr: Boolean,
        dryRun: Boolean = false
    ): Float {
        val headerTop = MARGIN
        val headerHeight = 84f
        val rect = RectF(MARGIN, headerTop, PAGE_WIDTH - MARGIN, headerTop + headerHeight)
        canvas.drawRoundRect(rect, 8f, 8f, fillPaint(COLOR_TEAL_LIGHT))
        canvas.drawRoundRect(rect, 8f, 8f, linePaint(COLOR_TEAL, 1.2f))

        var textLeft = MARGIN + 12f
        val logoFile = dairyProfile?.logoPath?.let { File(it) }?.takeIf { it.exists() }
        if (logoFile != null) {
            textLeft = MARGIN + 66f
            if (!dryRun) {
                runCatching { BitmapFactory.decodeFile(logoFile.absolutePath) }.getOrNull()?.let { bmp ->
                    val scaled = Bitmap.createScaledBitmap(bmp, 48, 48, true)
                    canvas.drawBitmap(scaled, MARGIN + 10f, headerTop + 16f, null)
                }
            }
        }

        val dairyName = dairyProfile?.dairyName?.takeIf { it.isNotBlank() }
            ?: if (isMr) "ओंकार दूध संकलन केंद्र" else "Omkar Dairy Management"
        drawMixedText(canvas, dairyName, textLeft, headerTop + 22f, newPaint(14f, COLOR_TEAL, bold = true))

        val ownerInfo = listOfNotNull(
            dairyProfile?.ownerName?.takeIf { it.isNotBlank() }?.let { (if (isMr) "मालक: " else "Owner: ") + it },
            dairyProfile?.mobileNumber?.takeIf { it.isNotBlank() },
            dairyProfile?.village?.takeIf { it.isNotBlank() }
        ).joinToString(" • ")
        if (ownerInfo.isNotBlank()) {
            drawMixedText(canvas, clipText(ownerInfo, newPaint(8.8f, COLOR_NAVY), 320f), textLeft, headerTop + 37f, newPaint(8.8f, COLOR_NAVY))
        }

        drawMixedText(
            canvas,
            clipText(reportTitle, newPaint(11.5f, COLOR_NAVY, bold = true), 340f),
            textLeft,
            headerTop + 57f,
            newPaint(11.5f, COLOR_NAVY, bold = true)
        )
        drawMixedText(
            canvas,
            "${if (isMr) "कालावधी: " else "Period: "}$dateRangeLabel",
            textLeft,
            headerTop + 72f,
            newPaint(8.8f, COLOR_MUTED, bold = true)
        )
        drawMixedText(
            canvas,
            "${if (isMr) "तयार: " else "Generated: "}$generatedTimestampLabel",
            PAGE_WIDTH - MARGIN - 10f,
            headerTop + 72f,
            newPaint(8.2f, COLOR_MUTED, align = Paint.Align.RIGHT)
        )

        return rect.bottom + 12f
    }

    private fun drawContinuationHeader(canvas: Canvas, title: String, dateRangeLabel: String): Float {
        drawMixedText(canvas, "$title • $dateRangeLabel", MARGIN, MARGIN + 10f, newPaint(9f, COLOR_TEAL, bold = true))
        canvas.drawLine(MARGIN, MARGIN + 16f, PAGE_WIDTH - MARGIN, MARGIN + 16f, linePaint(COLOR_BORDER, 0.8f))
        return MARGIN + 26f
    }

    private fun drawSectionTitle(canvas: Canvas, y: Float, text: String): Float {
        drawMixedText(canvas, text, MARGIN, y + 12f, newPaint(10.5f, COLOR_TEAL, bold = true))
        return y + 18f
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
        drawMixedText(canvas, clipText(title, newPaint(9.5f, Color.WHITE, bold = true), CONTENT_WIDTH - 20f), MARGIN + 10f, yStart + 15f, newPaint(9.5f, Color.WHITE, bold = true))

        val halfW = CONTENT_WIDTH / 2f
        var cy = yStart + headerH + 15f
        rows.forEachIndexed { rIdx, pairRow ->
            pairRow.forEachIndexed { cIdx, (k, v) ->
                val cellX = MARGIN + (cIdx * halfW)
                val keyP = newPaint(8.5f, COLOR_MUTED)
                val valP = newPaint(8.8f, COLOR_NAVY, bold = true, align = Paint.Align.RIGHT)
                drawMixedText(canvas, clipText(k, keyP, halfW * 0.56f), cellX + 8f, cy, keyP)
                drawMixedText(canvas, clipText(v, valP, halfW * 0.42f), cellX + halfW - 8f, cy, valP)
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
        val paintBase = newPaint(8.3f, COLOR_TEAL, bold = true)
        cols.forEach { col ->
            val colW = CONTENT_WIDTH * col.widthFraction
            val p = Paint(paintBase).apply { textAlign = col.align }
            val textX = if (col.align == Paint.Align.RIGHT) curX + colW - 4f else curX + 4f
            drawMixedText(canvas, clipText(col.title, p, colW - 8f), textX, y + 14.5f, p)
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
        val paintBase = newPaint(8.1f, COLOR_NAVY)
        cols.forEachIndexed { idx, col ->
            val colW = CONTENT_WIDTH * col.widthFraction
            val raw = values.getOrElse(idx) { "-" }
            val p = Paint(paintBase).apply { textAlign = col.align }
            val textX = if (col.align == Paint.Align.RIGHT) curX + colW - 4f else curX + 4f
            drawMixedText(canvas, clipText(raw, p, colW - 8f), textX, y + 13.5f, p)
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
        val paintBase = newPaint(8.3f, COLOR_NAVY, bold = true)
        cols.forEachIndexed { idx, col ->
            val colW = CONTENT_WIDTH * col.widthFraction
            val raw = values.getOrElse(idx) { "" }
            val p = Paint(paintBase).apply { textAlign = col.align }
            val textX = if (col.align == Paint.Align.RIGHT) curX + colW - 4f else curX + 4f
            drawMixedText(canvas, clipText(raw, p, colW - 8f), textX, y + 14.5f, p)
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

    private fun drawPageFooter(canvas: Canvas, pageNo: Int, totalPages: Int, isMr: Boolean) {
        val lineY = PAGE_HEIGHT - 42f
        canvas.drawLine(MARGIN, lineY, PAGE_WIDTH - MARGIN, lineY, linePaint(COLOR_BORDER, 0.7f))
        drawMixedText(
            canvas,
            if (isMr) "ओंकार डेअरी मॅनेजमेंट • ऑफलाइन अहवाल" else "Omkar Dairy Management • Offline Report",
            MARGIN,
            PAGE_HEIGHT - 24f,
            newPaint(8.2f, COLOR_MUTED)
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
    private fun litersStr(liters: Double): String = String.format(Locale.US, "%.2f L", liters)
    private fun dec2(v: Double): String = String.format(Locale.US, "%.2f", v)

    private fun monthShort(m: Int, isMr: Boolean): String = when (m) {
        1 -> if (isMr) "जाने" else "Jan"
        2 -> if (isMr) "फेब्रु" else "Feb"
        3 -> if (isMr) "मार्च" else "Mar"
        4 -> if (isMr) "एप्रि" else "Apr"
        5 -> if (isMr) "मे" else "May"
        6 -> if (isMr) "जून" else "Jun"
        7 -> if (isMr) "जुलै" else "Jul"
        8 -> if (isMr) "ऑग" else "Aug"
        9 -> if (isMr) "सप्टें" else "Sep"
        10 -> if (isMr) "ऑक्टो" else "Oct"
        11 -> if (isMr) "नोव्हें" else "Nov"
        else -> if (isMr) "डिसें" else "Dec"
    }

    private fun paymentModeText(mode: PaymentMode?, isMr: Boolean): String = when (mode) {
        PaymentMode.CASH -> if (isMr) "रोख (Cash)" else "Cash"
        PaymentMode.PHONEPE -> "PhonePe"
        PaymentMode.GOOGLE_PAY -> "Google Pay"
        PaymentMode.PAYTM -> "Paytm"
        PaymentMode.UPI -> "UPI"
        PaymentMode.BANK_TRANSFER -> if (isMr) "बँक ट्रान्सफर" else "Bank Transfer"
        PaymentMode.CHEQUE -> if (isMr) "चेक" else "Cheque"
        PaymentMode.OTHER -> if (isMr) "इतर" else "Other"
        null -> "-"
    }

    private fun txTypeLabel(type: LedgerTransactionType, isMr: Boolean): String = when (type) {
        LedgerTransactionType.MILK_EARNING -> if (isMr) "दूध बिल" else "Milk Bill"
        LedgerTransactionType.PAYMENT -> if (isMr) "पेमेंट" else "Payment"
        LedgerTransactionType.ADVANCE_GIVEN -> if (isMr) "अॅडव्हान्स" else "Advance"
        LedgerTransactionType.ADVANCE_ADJUSTMENT -> if (isMr) "अॅड. समायोजन" else "Adv. Adjust"
        LedgerTransactionType.ADVANCE_REPAYMENT -> if (isMr) "अॅड. परतफेड" else "Adv. Return"
        LedgerTransactionType.MANUAL_CREDIT_ADJUSTMENT -> if (isMr) "जमा समायोजन" else "Manual Cr"
        LedgerTransactionType.MANUAL_DEBIT_ADJUSTMENT -> if (isMr) "नावे समायोजन" else "Manual Dr"
        LedgerTransactionType.OPENING_BALANCE -> if (isMr) "प्रारंभिक" else "Opening"
        LedgerTransactionType.ANIMAL_FEED_DUES -> if (isMr) "खाद्य देय" else "Feed Dues"
        LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT -> if (isMr) "खाद्य समा." else "Feed Adj"
        LedgerTransactionType.REVERSAL -> if (isMr) "उलट नोंद" else "Reversal"
    }
}
