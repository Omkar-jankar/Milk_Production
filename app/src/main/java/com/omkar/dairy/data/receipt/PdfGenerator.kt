package com.omkar.dairy.data.receipt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerSalarySlip
import com.omkar.dairy.domain.model.CustomerStatementData
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.TenDayDailyMilkRow
import com.omkar.dairy.domain.model.TenDayDeductionKind
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import com.omkar.dairy.domain.model.TenDayTotals
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.usecase.IndianMoneyWords
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.util.Locale

/**
 * Offline native Android PdfDocument generator with embedded Devanagari font support,
 * Indian Rupee formatting, Dairy Logo rendering, and multi-page statement pagination.
 */
class PdfGenerator(private val context: Context) {

    companion object {
        const val PAGE_WIDTH = 595
        const val PAGE_HEIGHT = 842
        private const val MARGIN = 34f
        private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN * 2)

        private const val COLOR_BLACK = 0xFF111827.toInt()
        private const val COLOR_MUTED = 0xFF4B5563.toInt()
        private const val COLOR_TEAL = 0xFF0D7377.toInt()
        private const val COLOR_TEAL_LIGHT = 0xFFE6F4F1.toInt()
        private const val COLOR_BORDER = 0xFFCBD5E1.toInt()
        private const val COLOR_AMBER = 0xFFB45309.toInt()
        private const val COLOR_AMBER_BG = 0xFFFEF3C7.toInt()
        private const val COLOR_ROW_ALT = 0xFFF8FAFC.toInt()

        fun receiptsDirectory(context: Context): File {
            return File(context.filesDir, "receipts").apply {
                if (!exists()) mkdirs()
            }
        }

        fun resolveReceiptFile(context: Context, fileName: String): File {
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            return File(receiptsDirectory(context), safeName)
        }

        fun buildSafeFileName(
            prefix: String,
            customerCode: String,
            dateToken: String
        ): String {
            val safeCode = customerCode.replace(Regex("[^A-Za-z0-9_-]"), "")
            val safeDate = dateToken.replace(Regex("[^A-Za-z0-9_-]"), "")
            return "${prefix}_${safeCode}_${safeDate}.pdf"
        }

        fun renderPdfPagesToBitmaps(file: File, targetWidthPx: Int = 1080): List<Bitmap> {
            if (!file.exists() || file.length() <= 0L) return emptyList()
            val bitmaps = mutableListOf<Bitmap>()
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                for (i in 0 until renderer.pageCount) {
                    val page = renderer.openPage(i)
                    val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1)
                    val w = (page.width * scale).toInt().coerceAtLeast(1)
                    val h = (page.height * scale).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    canvas.drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    page.close()
                    bitmaps.add(bmp)
                }
            } catch (_: Throwable) {
                // Return whatever rendered cleanly
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
            }
            return bitmaps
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
        size: Float = 10.5f,
        color: Int = COLOR_BLACK,
        bold: Boolean = false,
        align: Paint.Align = Paint.Align.LEFT
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) boldTypeface else baseTypeface
        textAlign = align
    }

    private fun linePaint(color: Int = COLOR_BORDER, width: Float = 1f): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        strokeWidth = width
        style = Paint.Style.STROKE
    }

    private fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    fun generateMilkCollectionReceipt(
        file: File,
        receiptNumber: String,
        dairyProfile: DairyProfile?,
        customer: Customer,
        collection: MilkCollection,
        language: AppLanguage
    ): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val doc = PdfDocument()
        try {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
            val c = page.canvas
            c.drawColor(Color.WHITE)

            var y = drawDairyHeader(
                canvas = c,
                dairyProfile = dairyProfile,
                docTitle = if (isMr) "दूध संकलन पावती" else "MILK COLLECTION RECEIPT",
                receiptNumber = receiptNumber,
                generatedDate = DateTimeFormatterUtil.formatIndianDate(collection.collectionDate),
                isMr = isMr
            )

            y = drawKeyValueCard(
                canvas = c,
                yStart = y,
                title = if (isMr) "ग्राहक तपशील" else "Customer Details",
                rows = listOf(
                    (if (isMr) "ग्राहक नाव" else "Customer Name") to customer.customerName,
                    (if (isMr) "ग्राहक कोड" else "Customer ID") to customer.customerCode,
                    (if (isMr) "मोबाईल" else "Mobile") to customer.mobileNumber,
                    (if (isMr) "गाव" else "Village") to customer.village
                )
            )

            val sessionLabel = when (collection.session) {
                CollectionSession.MORNING -> if (isMr) "सकाळ (Morning)" else "Morning"
                CollectionSession.EVENING -> if (isMr) "संध्याकाळ (Evening)" else "Evening"
            }
            val milkLabel = when (collection.milkType) {
                MilkType.COW -> if (isMr) "गाय (Cow)" else "Cow"
                MilkType.BUFFALO -> if (isMr) "म्हैस (Buffalo)" else "Buffalo"
                MilkType.BOTH -> if (isMr) "गाय आणि म्हैस" else "Both"
            }

            val isCalculated = collection.rateStatus == RateStatus.CALCULATED &&
                collection.ratePerLiter != null && collection.totalAmount != null

            val rateText = if (isCalculated) {
                CollectionMoneyCalculator.formatCurrency(collection.ratePerLiter!!)
            } else {
                if (isMr) "दर प्रलंबित" else "Rate Pending"
            }
            val amountText = if (isCalculated) {
                CollectionMoneyCalculator.formatCurrency(collection.totalAmount!!)
            } else {
                if (isMr) "दर प्रलंबित" else "Rate Pending"
            }
            val chartVer = collection.calculationVersion ?: (collection.rateSourceId ?: "-")

            y = drawKeyValueCard(
                canvas = c,
                yStart = y + 12f,
                title = if (isMr) "दूध संकलन तपशील" else "Collection Measurements",
                rows = listOf(
                    (if (isMr) "संकलन दिनांक" else "Collection Date") to DateTimeFormatterUtil.formatIndianDate(collection.collectionDate),
                    (if (isMr) "सत्र" else "Session") to sessionLabel,
                    (if (isMr) "दूध प्रकार" else "Milk Type") to milkLabel,
                    (if (isMr) "लिटर" else "Liters") to "${String.format(Locale.US, "%.2f", collection.liters)} L",
                    "Fat" to String.format(Locale.US, "%.2f", collection.fat),
                    "SNF" to String.format(Locale.US, "%.2f", collection.snf),
                    (if (isMr) "दर प्रति लिटर" else "Rate Per Liter") to rateText,
                    (if (isMr) "दर पत्रक आवृत्ती" else "Rate Chart Version") to chartVer
                )
            )

            y += 14f
            if (isCalculated) {
                val box = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 66f)
                c.drawRoundRect(box, 8f, 8f, fillPaint(COLOR_TEAL_LIGHT))
                c.drawRoundRect(box, 8f, 8f, linePaint(COLOR_TEAL, 1.2f))

                drawMixedText(
                    c,
                    if (isMr) "एकूण दूध रक्कम" else "TOTAL CONFIRMED AMOUNT",
                    MARGIN + 14f,
                    y + 24f,
                    newPaint(10f, COLOR_TEAL, bold = true)
                )
                drawMixedText(
                    c,
                    CollectionMoneyCalculator.formatCurrency(collection.totalAmount!!),
                    PAGE_WIDTH - MARGIN - 14f,
                    y + 42f,
                    newPaint(18f, COLOR_TEAL, bold = true, align = Paint.Align.RIGHT)
                )
                drawMixedText(
                    c,
                    IndianMoneyWords.toWords(collection.totalAmount, language),
                    MARGIN + 14f,
                    y + 52f,
                    newPaint(9.5f, COLOR_BLACK)
                )
                y += 80f
            } else {
                val box = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 68f)
                c.drawRoundRect(box, 8f, 8f, fillPaint(COLOR_AMBER_BG))
                c.drawRoundRect(box, 8f, 8f, linePaint(COLOR_AMBER, 1.2f))
                drawMixedText(
                    c,
                    if (isMr) "स्थिती: दर प्रलंबित (Rate Pending)" else "STATUS: RATE PENDING",
                    MARGIN + 14f,
                    y + 24f,
                    newPaint(12f, COLOR_AMBER, bold = true)
                )
                drawMixedText(
                    c,
                    if (isMr) {
                        "ही संकलन नोंद दर प्रलंबित स्थितीत जतन आहे. अंदाजित किंवा काल्पनिक रक्कम छापलेली नाही."
                    } else {
                        "Saved collection record with Rate Pending status. No unconfirmed rate or amount is shown."
                    },
                    MARGIN + 14f,
                    y + 46f,
                    newPaint(9.5f, COLOR_BLACK)
                )
                y += 82f
            }

            drawSignatureFooter(c, dairyProfile, isMr)
            doc.finishPage(page)
            return writePdfDocument(doc, file)
        } finally {
            doc.close()
        }
    }

    fun generatePaymentReceipt(
        file: File,
        receiptNumber: String,
        dairyProfile: DairyProfile?,
        customer: Customer,
        paymentTx: LedgerTransaction,
        remainingMilkPayable: BigDecimal,
        language: AppLanguage
    ): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val amount = if (paymentTx.debitAmount > BigDecimal.ZERO) paymentTx.debitAmount else paymentTx.creditAmount
        val doc = PdfDocument()
        try {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
            val c = page.canvas
            c.drawColor(Color.WHITE)

            var y = drawDairyHeader(
                canvas = c,
                dairyProfile = dairyProfile,
                docTitle = if (isMr) "पेमेंट पावती" else "PAYMENT RECEIPT",
                receiptNumber = receiptNumber,
                generatedDate = DateTimeFormatterUtil.formatIndianDate(paymentTx.transactionDate),
                isMr = isMr
            )

            y = drawKeyValueCard(
                canvas = c,
                yStart = y,
                title = if (isMr) "ग्राहक तपशील" else "Customer Details",
                rows = listOf(
                    (if (isMr) "ग्राहक नाव" else "Customer Name") to customer.customerName,
                    (if (isMr) "ग्राहक कोड" else "Customer ID") to customer.customerCode,
                    (if (isMr) "मोबाईल" else "Mobile") to customer.mobileNumber,
                    (if (isMr) "गाव" else "Village") to customer.village
                )
            )

            y = drawKeyValueCard(
                canvas = c,
                yStart = y + 12f,
                title = if (isMr) "पेमेंट तपशील" else "Payment Details",
                rows = listOf(
                    (if (isMr) "पेमेंट दिनांक" else "Payment Date") to DateTimeFormatterUtil.formatIndianDate(paymentTx.transactionDate),
                    (if (isMr) "पेमेंट प्रकार" else "Payment Type") to paymentTypeText(paymentTx.paymentType, isMr),
                    (if (isMr) "पेमेंट पद्धत" else "Payment Mode") to paymentModeText(paymentTx.paymentMode, isMr),
                    (if (isMr) "संदर्भ क्रमांक" else "Transaction Reference") to (paymentTx.referenceNumber?.takeIf { it.isNotBlank() } ?: "-"),
                    (if (isMr) "अद्ययावत बाकी देय" else "Remaining Milk Payable") to CollectionMoneyCalculator.formatCurrency(remainingMilkPayable)
                )
            )

            y += 14f
            val box = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 72f)
            c.drawRoundRect(box, 8f, 8f, fillPaint(COLOR_TEAL_LIGHT))
            c.drawRoundRect(box, 8f, 8f, linePaint(COLOR_TEAL, 1.2f))
            drawMixedText(
                c,
                if (isMr) "दिलेली पेमेंट रक्कम" else "PAYMENT AMOUNT",
                MARGIN + 14f,
                y + 24f,
                newPaint(10f, COLOR_TEAL, bold = true)
            )
            drawMixedText(
                c,
                CollectionMoneyCalculator.formatCurrency(amount),
                PAGE_WIDTH - MARGIN - 14f,
                y + 38f,
                newPaint(18f, COLOR_TEAL, bold = true, align = Paint.Align.RIGHT)
            )
            drawMixedText(
                c,
                "${if (isMr) "अक्षरी" else "In Words"}: ${IndianMoneyWords.toWords(amount, language)}",
                MARGIN + 14f,
                y + 54f,
                newPaint(9.5f, COLOR_BLACK)
            )

            drawSignatureFooter(c, dairyProfile, isMr)
            doc.finishPage(page)
            return writePdfDocument(doc, file)
        } finally {
            doc.close()
        }
    }

    fun generateAdvanceReceipt(
        file: File,
        receiptNumber: String,
        dairyProfile: DairyProfile?,
        customer: Customer,
        advance: CustomerAdvance,
        language: AppLanguage
    ): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val doc = PdfDocument()
        try {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
            val c = page.canvas
            c.drawColor(Color.WHITE)

            var y = drawDairyHeader(
                canvas = c,
                dairyProfile = dairyProfile,
                docTitle = if (isMr) "अॅडव्हान्स (उचल) पावती" else "ADVANCE RECEIPT",
                receiptNumber = receiptNumber,
                generatedDate = DateTimeFormatterUtil.formatIndianDate(advance.advanceDate),
                isMr = isMr
            )

            y = drawKeyValueCard(
                canvas = c,
                yStart = y,
                title = if (isMr) "ग्राहक तपशील" else "Customer Details",
                rows = listOf(
                    (if (isMr) "ग्राहक नाव" else "Customer Name") to customer.customerName,
                    (if (isMr) "ग्राहक कोड" else "Customer ID") to customer.customerCode,
                    (if (isMr) "मोबाईल" else "Mobile") to customer.mobileNumber,
                    (if (isMr) "गाव" else "Village") to customer.village
                )
            )

            y = drawKeyValueCard(
                canvas = c,
                yStart = y + 12f,
                title = if (isMr) "अॅडव्हान्स तपशील" else "Advance Details",
                rows = listOf(
                    (if (isMr) "अॅडव्हान्स दिनांक" else "Advance Date") to DateTimeFormatterUtil.formatIndianDate(advance.advanceDate),
                    (if (isMr) "उद्देश / कारण" else "Purpose") to (advance.purpose?.takeIf { it.isNotBlank() } ?: "-"),
                    (if (isMr) "पेमेंट पद्धत" else "Payment Mode") to paymentModeText(advance.paymentMode, isMr),
                    (if (isMr) "संदर्भ क्रमांक" else "Reference Number") to (advance.referenceNumber?.takeIf { it.isNotBlank() } ?: "-"),
                    (if (isMr) "शिल्लक अॅडव्हान्स" else "Remaining Advance Balance") to CollectionMoneyCalculator.formatCurrency(advance.remainingAmount)
                )
            )

            y += 14f
            val box = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 72f)
            c.drawRoundRect(box, 8f, 8f, fillPaint(COLOR_TEAL_LIGHT))
            c.drawRoundRect(box, 8f, 8f, linePaint(COLOR_TEAL, 1.2f))
            drawMixedText(
                c,
                if (isMr) "अॅडव्हान्स रक्कम" else "ADVANCE AMOUNT",
                MARGIN + 14f,
                y + 24f,
                newPaint(10f, COLOR_TEAL, bold = true)
            )
            drawMixedText(
                c,
                CollectionMoneyCalculator.formatCurrency(advance.originalAmount),
                PAGE_WIDTH - MARGIN - 14f,
                y + 38f,
                newPaint(18f, COLOR_TEAL, bold = true, align = Paint.Align.RIGHT)
            )
            drawMixedText(
                c,
                "${if (isMr) "अक्षरी" else "In Words"}: ${IndianMoneyWords.toWords(advance.originalAmount, language)}",
                MARGIN + 14f,
                y + 54f,
                newPaint(9.5f, COLOR_BLACK)
            )

            drawSignatureFooter(c, dairyProfile, isMr)
            doc.finishPage(page)
            return writePdfDocument(doc, file)
        } finally {
            doc.close()
        }
    }

    fun generateCustomerLedgerStatement(
        file: File,
        receiptNumber: String,
        statement: CustomerStatementData,
        language: AppLanguage
    ): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val s: CustomerFinancialSummary = statement.summary
        val cust = s.customer
        val doc = PdfDocument()
        try {
            var pageNo = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNo).create())
            var c = page.canvas
            c.drawColor(Color.WHITE)

            val startLabel = statement.startDate?.let { DateTimeFormatterUtil.formatIndianDate(it) }
                ?: DateTimeFormatterUtil.formatIndianDate(cust.accountStartDate)
            val endLabel = statement.endDate?.let { DateTimeFormatterUtil.formatIndianDate(it) }
                ?: DateTimeFormatterUtil.formatIndianDate(DateTimeFormatterUtil.todayIsoDate())

            var y = drawDairyHeader(
                canvas = c,
                dairyProfile = statement.dairyProfile,
                docTitle = if (isMr) "ग्राहक खातेवही स्टेटमेंट" else "CUSTOMER LEDGER STATEMENT",
                receiptNumber = receiptNumber,
                generatedDate = "$startLabel - $endLabel",
                isMr = isMr
            )

            y = drawKeyValueCard(
                canvas = c,
                yStart = y,
                title = if (isMr) "ग्राहक व कालावधी सारांश" else "Customer & Financial Summary",
                rows = listOf(
                    (if (isMr) "ग्राहक नाव / कोड" else "Customer") to "${cust.customerName} (${cust.customerCode})",
                    (if (isMr) "मोबाईल / गाव" else "Mobile / Village") to "${cust.mobileNumber} • ${cust.village}",
                    (if (isMr) "कालावधी" else "Statement Period") to "$startLabel - $endLabel",
                    (if (isMr) "प्रारंभिक शिल्लक" else "Opening Balance") to CollectionMoneyCalculator.formatCurrency(statement.openingBalanceForPeriod),
                    (if (isMr) "दूध कमाई (Milk Earnings)" else "Milk Earnings") to CollectionMoneyCalculator.formatCurrency(statement.periodMilkAmount),
                    (if (isMr) "पेमेंट (Payments)" else "Payments") to CollectionMoneyCalculator.formatCurrency(statement.periodPayments),
                    (if (isMr) "अॅडव्हान्स दिलेले" else "Advances Given") to CollectionMoneyCalculator.formatCurrency(statement.periodAdvanceGiven),
                    (if (isMr) "अॅडव्हान्स समायोजन" else "Advance Adjustments") to CollectionMoneyCalculator.formatCurrency(statement.periodAdvanceAdjusted),
                    (if (isMr) "मॅन्युअल समायोजन (निव्वळ)" else "Manual Adjustments (Net)") to CollectionMoneyCalculator.formatCurrency(statement.periodAdjustmentsNet)
                )
            )

            // Two separate financial balance boxes (Milk Payable vs Remaining Advance)
            y += 10f
            val halfW = (CONTENT_WIDTH - 10f) / 2f
            val leftBox = RectF(MARGIN, y, MARGIN + halfW, y + 48f)
            val rightBox = RectF(MARGIN + halfW + 10f, y, PAGE_WIDTH - MARGIN, y + 48f)

            c.drawRoundRect(leftBox, 6f, 6f, fillPaint(COLOR_TEAL_LIGHT))
            c.drawRoundRect(leftBox, 6f, 6f, linePaint(COLOR_TEAL, 1f))
            drawMixedText(
                c,
                if (isMr) "अखेरची दूध बाकी देय" else "CLOSING MILK PAYABLE",
                leftBox.left + 10f,
                leftBox.top + 18f,
                newPaint(8.5f, COLOR_TEAL, bold = true)
            )
            drawMixedText(
                c,
                CollectionMoneyCalculator.formatCurrency(statement.closingPayableBalance),
                leftBox.left + 10f,
                leftBox.top + 38f,
                newPaint(14f, COLOR_TEAL, bold = true)
            )

            c.drawRoundRect(rightBox, 6f, 6f, fillPaint(COLOR_ROW_ALT))
            c.drawRoundRect(rightBox, 6f, 6f, linePaint(COLOR_BORDER, 1f))
            drawMixedText(
                c,
                if (isMr) "शिल्लक अॅडव्हान्स (स्वतंत्र)" else "REMAINING ADVANCE (SEPARATE)",
                rightBox.left + 10f,
                rightBox.top + 18f,
                newPaint(8.5f, COLOR_MUTED, bold = true)
            )
            drawMixedText(
                c,
                CollectionMoneyCalculator.formatCurrency(s.remainingAdvanceBalance),
                rightBox.left + 10f,
                rightBox.top + 38f,
                newPaint(14f, COLOR_BLACK, bold = true)
            )

            y += 62f
            y = drawLedgerTableHeader(c, y, isMr)

            val rowHeight = 24f
            val rows = statement.transactions
            if (rows.isEmpty()) {
                drawMixedText(
                    c,
                    if (isMr) "या कालावधीत कोणतेही व्यवहार नोंदवलेले नाहीत." else "No transactions recorded in this period.",
                    MARGIN + 8f,
                    y + 18f,
                    newPaint(10f, COLOR_MUTED)
                )
            } else {
                rows.forEachIndexed { idx, row ->
                    if (y + rowHeight > PAGE_HEIGHT - 68f) {
                        drawPageNumberFooter(c, pageNo, isMr)
                        doc.finishPage(page)
                        pageNo++
                        page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNo).create())
                        c = page.canvas
                        c.drawColor(Color.WHITE)
                        y = MARGIN + 10f
                        y = drawLedgerTableHeader(c, y, isMr)
                    }

                    val tx = row.transaction
                    if (idx % 2 == 1) {
                        c.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + rowHeight, fillPaint(COLOR_ROW_ALT))
                    }
                    c.drawLine(MARGIN, y + rowHeight, PAGE_WIDTH - MARGIN, y + rowHeight, linePaint(COLOR_BORDER, 0.5f))

                    val dateStr = DateTimeFormatterUtil.formatIndianDate(tx.transactionDate)
                    val typeStr = txTypeShort(tx.transactionType, isMr)
                    val descStr = tx.description.take(26)
                    val creditStr = if (tx.creditAmount > BigDecimal.ZERO) {
                        CollectionMoneyCalculator.formatCurrency(tx.creditAmount)
                    } else "-"
                    val debitStr = if (tx.debitAmount > BigDecimal.ZERO) {
                        CollectionMoneyCalculator.formatCurrency(tx.debitAmount)
                    } else "-"
                    val balStr = CollectionMoneyCalculator.formatCurrency(row.runningPayableBalance)
                    val textColor = if (tx.status == LedgerTransactionStatus.REVERSED) COLOR_MUTED else COLOR_BLACK

                    val baseline = y + 16f
                    drawMixedText(c, dateStr, MARGIN + 4f, baseline, newPaint(8f, textColor))
                    drawMixedText(c, typeStr, MARGIN + 64f, baseline, newPaint(8f, textColor))
                    drawMixedText(c, descStr, MARGIN + 148f, baseline, newPaint(8f, textColor))
                    drawMixedText(c, creditStr, MARGIN + 356f, baseline, newPaint(8f, textColor, align = Paint.Align.RIGHT))
                    drawMixedText(c, debitStr, MARGIN + 432f, baseline, newPaint(8f, textColor, align = Paint.Align.RIGHT))
                    drawMixedText(c, balStr, PAGE_WIDTH - MARGIN - 4f, baseline, newPaint(8f, textColor, bold = true, align = Paint.Align.RIGHT))

                    y += rowHeight
                }
            }

            drawPageNumberFooter(c, pageNo, isMr)
            doc.finishPage(page)
            return writePdfDocument(doc, file)
        } finally {
            doc.close()
        }
    }

    fun generateMonthlyStatement(
        file: File,
        receiptNumber: String,
        monthly: MonthlyCustomerStatementData,
        language: AppLanguage
    ): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val cust = monthly.customer
        val monthYearLabel = String.format(Locale.US, "%02d/%04d", monthly.month, monthly.year)
        val doc = PdfDocument()
        try {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
            val c = page.canvas
            c.drawColor(Color.WHITE)

            var y = drawDairyHeader(
                canvas = c,
                dairyProfile = monthly.dairyProfile,
                docTitle = if (isMr) "मासिक ग्राहक स्टेटमेंट" else "MONTHLY CUSTOMER STATEMENT",
                receiptNumber = receiptNumber,
                generatedDate = monthYearLabel,
                isMr = isMr
            )

            y = drawKeyValueCard(
                canvas = c,
                yStart = y,
                title = if (isMr) "ग्राहक व महिना तपशील" else "Customer & Period",
                rows = listOf(
                    (if (isMr) "ग्राहक नाव / कोड" else "Customer") to "${cust.customerName} (${cust.customerCode})",
                    (if (isMr) "मोबाईल / गाव" else "Mobile / Village") to "${cust.mobileNumber} • ${cust.village}",
                    (if (isMr) "महिना / वर्ष" else "Month / Year") to monthYearLabel,
                    (if (isMr) "कालावधी" else "Date Range") to "${DateTimeFormatterUtil.formatIndianDate(monthly.startDate)} - ${DateTimeFormatterUtil.formatIndianDate(monthly.endDate)}"
                )
            )

            y = drawKeyValueCard(
                canvas = c,
                yStart = y + 12f,
                title = if (isMr) "दूध संकलन मासिक विवरण" else "Milk Collection Breakdown",
                rows = listOf(
                    (if (isMr) "सकाळ गाय संकलन" else "Morning Cow Collection") to
                        "${monthly.morningCowCount} • ${String.format(Locale.US, "%.2f", monthly.morningCowLiters)} L (${CollectionMoneyCalculator.formatCurrency(monthly.morningCowConfirmedAmount)})",
                    (if (isMr) "संध्याकाळ गाय संकलन" else "Evening Cow Collection") to
                        "${monthly.eveningCowCount} • ${String.format(Locale.US, "%.2f", monthly.eveningCowLiters)} L (${CollectionMoneyCalculator.formatCurrency(monthly.eveningCowConfirmedAmount)})",
                    (if (isMr) "सकाळ म्हैस संकलन" else "Morning Buffalo Collection") to
                        "${monthly.morningBuffaloCount} • ${String.format(Locale.US, "%.2f", monthly.morningBuffaloLiters)} L (${CollectionMoneyCalculator.formatCurrency(monthly.morningBuffaloConfirmedAmount)})",
                    (if (isMr) "संध्याकाळ म्हैस संकलन" else "Evening Buffalo Collection") to
                        "${monthly.eveningBuffaloCount} • ${String.format(Locale.US, "%.2f", monthly.eveningBuffaloLiters)} L (${CollectionMoneyCalculator.formatCurrency(monthly.eveningBuffaloConfirmedAmount)})",
                    (if (isMr) "एकूण गाय लिटर" else "Total Cow Liters") to "${String.format(Locale.US, "%.2f", monthly.totalCowLiters)} L",
                    (if (isMr) "एकूण म्हैस लिटर" else "Total Buffalo Liters") to "${String.format(Locale.US, "%.2f", monthly.totalBuffaloLiters)} L",
                    (if (isMr) "एकूण दूध लिटर" else "Total Milk Liters") to "${String.format(Locale.US, "%.2f", monthly.totalMilkLiters)} L"
                )
            )

            val pendingSummaryText = if (monthly.pendingRateCount > 0) {
                if (isMr) {
                    "${monthly.pendingRateCount} नोंदी (${String.format(Locale.US, "%.2f", monthly.pendingRateLiters)} L) - दर प्रलंबित"
                } else {
                    "${monthly.pendingRateCount} entries (${String.format(Locale.US, "%.2f", monthly.pendingRateLiters)} L) - Rate Pending"
                }
            } else {
                if (isMr) "० नोंदी (सर्व निश्चित)" else "0 (All Calculated)"
            }

            y = drawKeyValueCard(
                canvas = c,
                yStart = y + 12f,
                title = if (isMr) "आर्थिक सारांश" else "Monthly Financial Summary",
                rows = listOf(
                    (if (isMr) "एकूण निश्चित दूध रक्कम" else "Total Confirmed Milk Amount") to CollectionMoneyCalculator.formatCurrency(monthly.totalConfirmedMilkAmount),
                    (if (isMr) "दर प्रलंबित नोंदी" else "Pending Rate Collections") to pendingSummaryText,
                    (if (isMr) "महिन्यातील पेमेंट" else "Payments in Month") to CollectionMoneyCalculator.formatCurrency(monthly.totalPaymentsInMonth),
                    (if (isMr) "अॅडव्हान्स दिलेले (महिना)" else "Advance Given (Month)") to CollectionMoneyCalculator.formatCurrency(monthly.totalAdvanceGivenInMonth),
                    (if (isMr) "अॅडव्हान्स समायोजन (महिना)" else "Advance Adjusted (Month)") to CollectionMoneyCalculator.formatCurrency(monthly.totalAdvanceAdjustedInMonth),
                    (if (isMr) "अखेरची बाकी देय" else "Outstanding Payable Balance") to CollectionMoneyCalculator.formatCurrency(monthly.closingOutstandingPayable),
                    (if (isMr) "शिल्लक अॅडव्हान्स (स्वतंत्र)" else "Remaining Advance Balance") to CollectionMoneyCalculator.formatCurrency(monthly.remainingAdvanceBalance)
                )
            )

            drawSignatureFooter(c, monthly.dairyProfile, isMr)
            doc.finishPage(page)
            return writePdfDocument(doc, file)
        } finally {
            doc.close()
        }
    }

    fun generateTenDayMilkSlipPdf(
        file: File,
        receiptNumber: String,
        slip: TenDayMilkSlipData,
        language: AppLanguage
    ): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val doc = PdfDocument()
        try {
            var pageNo = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNo).create())
            var c = page.canvas
            c.drawColor(Color.WHITE)

            fun startNewPage(): Float {
                drawPageNumberFooter(c, pageNo, isMr)
                doc.finishPage(page)
                pageNo++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNo).create())
                c = page.canvas
                c.drawColor(Color.WHITE)
                return MARGIN
            }

            fun ensureSpace(curY: Float, needed: Float, onNewPage: (() -> Unit)? = null): Float {
                if (curY + needed <= PAGE_HEIGHT - 44f) return curY
                val freshY = startNewPage()
                onNewPage?.invoke()
                return freshY
            }

            var y = MARGIN
            val dp = slip.dairyProfile
            val dairyName = dp?.dairyName?.takeIf { it.isNotBlank() }
                ?: if (isMr) "ओंकार डेअरी मॅनेजमेंट" else "Omkar Dairy Management"
            val dairyAddr = listOfNotNull(
                dp?.address?.takeIf { it.isNotBlank() },
                dp?.village?.takeIf { it.isNotBlank() },
                dp?.taluka?.takeIf { it.isNotBlank() }
            ).joinToString(", ")

            // Compact Non-Overlapping Top Header: Dairy Left | Bill & Owner Right
            c.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 3f, fillPaint(COLOR_TEAL))
            y += 16f
            val dairyTitlePaint = newPaint(13f, COLOR_BLACK, bold = true)
            val billPaint = newPaint(9.5f, COLOR_TEAL, bold = true, align = Paint.Align.RIGHT)
            val billLabel = fitTextToWidth(
                if (isMr) "बिल क्र. $receiptNumber" else "Bill No. $receiptNumber",
                CONTENT_WIDTH * 0.45f,
                billPaint
            )
            val maxDairyWidth = (CONTENT_WIDTH - measureMixedTextWidth(billLabel, billPaint) - 12f).coerceAtLeast(120f)
            drawMixedText(c, fitTextToWidth(dairyName, maxDairyWidth, dairyTitlePaint), MARGIN, y, dairyTitlePaint)
            drawMixedText(c, billLabel, PAGE_WIDTH - MARGIN, y, billPaint)
            y += 12f
            val ownerLine = listOfNotNull(
                dp?.ownerName?.takeIf { it.isNotBlank() },
                dp?.mobileNumber?.takeIf { it.isNotBlank() }
            ).joinToString(" • ")
            val dairyAddrPaint = newPaint(8.5f, COLOR_MUTED)
            val ownerPaint = newPaint(8.5f, COLOR_MUTED, align = Paint.Align.RIGHT)
            val fittedOwner = if (ownerLine.isNotBlank()) fitTextToWidth(ownerLine, CONTENT_WIDTH * 0.45f, ownerPaint) else ""
            if (dairyAddr.isNotBlank()) {
                val addrMaxW = if (fittedOwner.isNotBlank()) {
                    (CONTENT_WIDTH - measureMixedTextWidth(fittedOwner, ownerPaint) - 12f).coerceAtLeast(120f)
                } else CONTENT_WIDTH
                drawMixedText(c, fitTextToWidth(dairyAddr, addrMaxW, dairyAddrPaint), MARGIN, y, dairyAddrPaint)
            }
            if (fittedOwner.isNotBlank()) {
                drawMixedText(c, fittedOwner, PAGE_WIDTH - MARGIN, y, ownerPaint)
            }
            y += 8f
            c.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint(COLOR_BORDER, 0.9f))
            y += 14f

            // Compact Customer Info Strip
            val custNameLine = "${slip.customer.customerCode} • ${slip.customer.customerName}"
            val periodLabel = if (isMr) {
                "कालावधी: ${DateTimeFormatterUtil.formatIndianDate(slip.startDate)} ते ${DateTimeFormatterUtil.formatIndianDate(slip.endDate)}"
            } else {
                "Period: ${DateTimeFormatterUtil.formatIndianDate(slip.startDate)} to ${DateTimeFormatterUtil.formatIndianDate(slip.endDate)}"
            }
            val custPaint = newPaint(10.5f, COLOR_BLACK, bold = true)
            val periodPaint = newPaint(9.5f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT)
            val fittedPeriod = fitTextToWidth(periodLabel, CONTENT_WIDTH * 0.50f, periodPaint)
            val custMaxW = (CONTENT_WIDTH - measureMixedTextWidth(fittedPeriod, periodPaint) - 12f).coerceAtLeast(120f)
            drawMixedText(c, fitTextToWidth(custNameLine, custMaxW, custPaint), MARGIN, y, custPaint)
            drawMixedText(c, fittedPeriod, PAGE_WIDTH - MARGIN, y, periodPaint)
            y += 13f

            val custAddress = buildCompactCustomerAddress(slip.customer)
            val addrText = if (isMr) "पत्ता: $custAddress" else "Address: $custAddress"
            val custPhone = slip.customer.mobileNumber.takeIf { it.isNotBlank() }?.let { "Ph: $it" } ?: ""
            val addrPaint = newPaint(8.5f, COLOR_MUTED)
            val phonePaint = newPaint(8.5f, COLOR_MUTED, align = Paint.Align.RIGHT)
            val phoneW = if (custPhone.isNotBlank()) measureMixedTextWidth(custPhone, phonePaint) + 12f else 0f
            drawMixedText(c, fitTextToWidth(addrText, (CONTENT_WIDTH - phoneW).coerceAtLeast(120f), addrPaint), MARGIN, y, addrPaint)
            if (custPhone.isNotBlank()) {
                drawMixedText(c, custPhone, PAGE_WIDTH - MARGIN, y, phonePaint)
            }
            y += 10f

            // Clean 7-Column Milk Table (sums to CONTENT_WIDTH = 527f)
            // Date(50) + Session(74) + Liters(74) + Fat(58) + SNF(58) + Rate(85) + Amount(128) = 527f
            val colWidths = floatArrayOf(50f, 74f, 74f, 58f, 58f, 85f, 128f)
            val colX = FloatArray(colWidths.size + 1)
            colX[0] = MARGIN
            for (i in colWidths.indices) colX[i + 1] = colX[i] + colWidths[i]

            fun drawSectionHeaderAndColumns(sectionTitle: String, topY: Float): Float {
                var curY = topY
                c.drawRect(MARGIN, curY, PAGE_WIDTH - MARGIN, curY + 18f, fillPaint(COLOR_TEAL_LIGHT))
                c.drawRect(MARGIN, curY, PAGE_WIDTH - MARGIN, curY + 18f, linePaint(COLOR_TEAL, 0.8f))
                drawMixedText(c, sectionTitle, MARGIN + 6f, curY + 12.5f, newPaint(9.5f, COLOR_TEAL, bold = true))
                curY += 18f

                val h = 18f
                c.drawRect(colX[0], curY, colX[7], curY + h, fillPaint(COLOR_ROW_ALT))
                c.drawRect(colX[0], curY, colX[7], curY + h, linePaint(COLOR_BORDER, 0.8f))
                for (i in 1 until colWidths.size) {
                    c.drawLine(colX[i], curY, colX[i], curY + h, linePaint(COLOR_BORDER, 0.55f))
                }
                val headers = if (isMr) {
                    listOf("दिनांक", "सत्र", "लिटर", "फॅट", "एसएनएफ", "दर (₹)", "रक्कम (₹)")
                } else {
                    listOf("Date", "Session", "Liters", "Fat", "SNF", "Rate (₹)", "Amount (₹)")
                }
                headers.forEachIndexed { idx, label ->
                    if (idx <= 1) {
                        val cx = (colX[idx] + colX[idx + 1]) / 2f
                        drawMixedText(c, label, cx, curY + 12.5f, newPaint(8f, COLOR_BLACK, bold = true, align = Paint.Align.CENTER))
                    } else {
                        drawMixedText(c, label, colX[idx + 1] - 4f, curY + 12.5f, newPaint(8f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT))
                    }
                }
                return curY + h
            }

            fun drawMilkRow7(rowY: Float, h: Float, cells: List<String>, bold: Boolean = false, bg: Int? = null) {
                if (bg != null) {
                    c.drawRect(colX[0], rowY, colX[7], rowY + h, fillPaint(bg))
                }
                c.drawRect(colX[0], rowY, colX[7], rowY + h, linePaint(COLOR_BORDER, 0.6f))
                for (i in 1 until colWidths.size) {
                    c.drawLine(colX[i], rowY, colX[i], rowY + h, linePaint(COLOR_BORDER, 0.45f))
                }
                val base = rowY + 11.5f
                cells.forEachIndexed { idx, txt ->
                    val maxCellW = (colWidths[idx] - 6f).coerceAtLeast(16f)
                    val align = if (idx <= 1) Paint.Align.CENTER else Paint.Align.RIGHT
                    val cellPaint = newPaint(8f, COLOR_BLACK, bold = bold, align = align)
                    var fitted = txt
                    if (measureMixedTextWidth(fitted, cellPaint) > maxCellW) {
                        cellPaint.textSize = 6.8f
                    }
                    if (measureMixedTextWidth(fitted, cellPaint) > maxCellW) {
                        fitted = fitTextToWidth(fitted, maxCellW, cellPaint)
                    }
                    if (idx <= 1) {
                        val cx = (colX[idx] + colX[idx + 1]) / 2f
                        drawMixedText(c, fitted, cx, base, cellPaint)
                    } else {
                        drawMixedText(c, fitted, colX[idx + 1] - 4f, base, cellPaint)
                    }
                }
            }

            fun renderMilkSection(
                sectionTitle: String,
                totalLabel: String,
                rows: List<TenDayDailyMilkRow>,
                sectionTotals: TenDayTotals
            ) {
                y = ensureSpace(y, 72f)
                y = drawSectionHeaderAndColumns(sectionTitle, y)
                val rowH = 16f
                var rowIdx = 0
                rows.forEach { dRow ->
                    val sessions = listOfNotNull(
                        dRow.morning?.let { (if (isMr) "सकाळ" else "Morning") to it },
                        dRow.evening?.let { (if (isMr) "संध्याकाळ" else "Evening") to it }
                    )
                    sessions.forEach { (sessLabel, metrics) ->
                        if (y + rowH > PAGE_HEIGHT - 56f) {
                            y = startNewPage()
                            y = drawSectionHeaderAndColumns(sectionTitle, y)
                        }
                        val rateTxt = metrics.ratePerLiter?.let { String.format(Locale.US, "%.2f", it.toDouble()) }
                            ?: if (metrics.hasPendingRate) "*" else "-"
                        val cells = listOf(
                            DateTimeFormatterUtil.formatIndianDate(dRow.dateIso).take(5),
                            sessLabel,
                            String.format(Locale.US, "%.2f", metrics.liters),
                            String.format(Locale.US, "%.1f", metrics.avgFat),
                            String.format(Locale.US, "%.1f", metrics.avgSnf),
                            rateTxt,
                            String.format(Locale.US, "%.2f", metrics.amount.toDouble())
                        )
                        drawMilkRow7(y, rowH, cells, bold = false, bg = if (rowIdx % 2 == 1) COLOR_ROW_ALT else null)
                        y += rowH
                        rowIdx++
                    }
                }
                y = ensureSpace(y, 20f)
                val totCells = listOf(
                    totalLabel,
                    "${sectionTotals.entriesCount}",
                    String.format(Locale.US, "%.2f", sectionTotals.combinedLiters),
                    String.format(Locale.US, "%.1f", sectionTotals.combinedAvgFat),
                    String.format(Locale.US, "%.1f", sectionTotals.combinedAvgSnf),
                    sectionTotals.combinedAvgRate?.let { String.format(Locale.US, "%.2f", it.toDouble()) } ?: "-",
                    String.format(Locale.US, "%.2f", sectionTotals.combinedAmount.toDouble())
                )
                drawMilkRow7(y, 18f, totCells, bold = true, bg = COLOR_TEAL_LIGHT)
                y += 24f
            }

            val hasCow = slip.cowDailyRows.isNotEmpty() && slip.cowTotals != null
            val hasBuffalo = slip.buffaloDailyRows.isNotEmpty() && slip.buffaloTotals != null

            if (!hasCow && !hasBuffalo) {
                y = drawSectionHeaderAndColumns(if (isMr) "दूध संकलन तपशील" else "Milk Collection Details", y)
                c.drawRect(colX[0], y, colX[7], y + 22f, linePaint(COLOR_BORDER, 0.7f))
                drawMixedText(
                    c,
                    if (isMr) "या कालावधीत दूध संकलन नोंद नाही." else "No milk collection entries in this period.",
                    MARGIN + CONTENT_WIDTH / 2f,
                    y + 14.5f,
                    newPaint(8.5f, COLOR_MUTED, align = Paint.Align.CENTER)
                )
                y += 28f
            } else {
                if (hasCow) {
                    renderMilkSection(
                        sectionTitle = if (isMr) "गाय दूध संकलन (Cow Milk)" else "Cow Milk Section",
                        totalLabel = if (isMr) "गाय एकूण" else "Cow Total",
                        rows = slip.cowDailyRows,
                        sectionTotals = slip.cowTotals!!
                    )
                }
                if (hasBuffalo) {
                    renderMilkSection(
                        sectionTitle = if (isMr) "म्हैस दूध संकलन (Buffalo Milk)" else "Buffalo Milk Section",
                        totalLabel = if (isMr) "म्हैस एकूण" else "Buffalo Total",
                        rows = slip.buffaloDailyRows,
                        sectionTotals = slip.buffaloTotals!!
                    )
                }
                if (hasCow && hasBuffalo) {
                    y = ensureSpace(y, 24f)
                    val combCells = listOf(
                        if (isMr) "एकूण एकत्रित" else "Combined Total",
                        "${slip.totals.entriesCount}",
                        String.format(Locale.US, "%.2f", slip.totals.combinedLiters),
                        String.format(Locale.US, "%.1f", slip.totals.combinedAvgFat),
                        String.format(Locale.US, "%.1f", slip.totals.combinedAvgSnf),
                        slip.totals.combinedAvgRate?.let { String.format(Locale.US, "%.2f", it.toDouble()) } ?: "-",
                        String.format(Locale.US, "%.2f", slip.totals.combinedAmount.toDouble())
                    )
                    drawMilkRow7(y, 18f, combCells, bold = true, bg = COLOR_TEAL_LIGHT)
                    y += 24f
                }
            }

            // Optional Feed Transactions Table
            if (slip.feedTransactions.isNotEmpty()) {
                val fCols = floatArrayOf(64f, 273f, 95f, 95f) // = 527f
                val fx = FloatArray(fCols.size + 1)
                fx[0] = MARGIN
                for (i in fCols.indices) fx[i + 1] = fx[i] + fCols[i]

                y = ensureSpace(y, 40f)
                c.drawRect(fx[0], y, fx[4], y + 17f, fillPaint(COLOR_ROW_ALT))
                c.drawRect(fx[0], y, fx[4], y + 17f, linePaint(COLOR_BORDER, 0.8f))
                for (i in 1..3) c.drawLine(fx[i], y, fx[i], y + 17f, linePaint(COLOR_BORDER, 0.55f))
                val fhLabels = if (isMr) {
                    listOf("दिनांक", "पशुखाद्य / तपशील", "प्रकार", "रक्कम")
                } else {
                    listOf("Date", "Feed / Details", "Type", "Amount")
                }
                drawMixedText(c, fhLabels[0], fx[0] + 4f, y + 12f, newPaint(8f, COLOR_BLACK, bold = true))
                drawMixedText(c, fhLabels[1], fx[1] + 4f, y + 12f, newPaint(8f, COLOR_BLACK, bold = true))
                drawMixedText(c, fhLabels[2], (fx[2] + fx[3]) / 2f, y + 12f, newPaint(8f, COLOR_BLACK, bold = true, align = Paint.Align.CENTER))
                drawMixedText(c, fhLabels[3], fx[4] - 4f, y + 12f, newPaint(8f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT))
                y += 17f

                var feedSum = BigDecimal.ZERO
                slip.feedTransactions.forEach { ftx ->
                    y = ensureSpace(y, 16f)
                    val amt = if (ftx.debitAmount > BigDecimal.ZERO) ftx.debitAmount else ftx.creditAmount
                    feedSum = feedSum.add(amt)
                    c.drawRect(fx[0], y, fx[4], y + 16f, linePaint(COLOR_BORDER, 0.6f))
                    for (i in 1..3) c.drawLine(fx[i], y, fx[i], y + 16f, linePaint(COLOR_BORDER, 0.45f))
                    drawMixedText(c, DateTimeFormatterUtil.formatIndianDate(ftx.transactionDate), fx[0] + 4f, y + 11.5f, newPaint(7.8f, COLOR_BLACK))
                    drawMixedText(c, ftx.description.take(40), fx[1] + 4f, y + 11.5f, newPaint(7.8f, COLOR_BLACK))
                    drawMixedText(c, txTypeShort(ftx.transactionType, isMr), (fx[2] + fx[3]) / 2f, y + 11.5f, newPaint(7.8f, COLOR_BLACK, align = Paint.Align.CENTER))
                    drawMixedText(c, String.format(Locale.US, "%.2f", amt.toDouble()), fx[4] - 4f, y + 11.5f, newPaint(7.8f, COLOR_BLACK, align = Paint.Align.RIGHT))
                    y += 16f
                }
                y = ensureSpace(y, 17f)
                c.drawRect(fx[0], y, fx[4], y + 17f, fillPaint(COLOR_ROW_ALT))
                c.drawRect(fx[0], y, fx[4], y + 17f, linePaint(COLOR_BORDER, 0.8f))
                drawMixedText(c, if (isMr) "एकूण" else "Total", fx[0] + 4f, y + 12f, newPaint(8f, COLOR_BLACK, bold = true))
                drawMixedText(c, String.format(Locale.US, "%.2f", feedSum.toDouble()), fx[4] - 4f, y + 12f, newPaint(8f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT))
                y += 22f
            }

            // Deductions Summary Table (5 cols = 527f)
            val dCols = floatArrayOf(147f, 95f, 95f, 95f, 95f)
            val dx = FloatArray(dCols.size + 1)
            dx[0] = MARGIN
            for (i in dCols.indices) dx[i + 1] = dx[i] + dCols[i]

            y = ensureSpace(y, 125f)
            c.drawRect(dx[0], y, dx[5], y + 17f, fillPaint(COLOR_ROW_ALT))
            c.drawRect(dx[0], y, dx[5], y + 17f, linePaint(COLOR_BORDER, 0.8f))
            for (i in 1..4) c.drawLine(dx[i], y, dx[i], y + 17f, linePaint(COLOR_BORDER, 0.55f))
            val dhLabels = if (isMr) {
                listOf("कपात प्रकार", "मागील बाकी", "कपात", "शिल्लक", "चालू जमा")
            } else {
                listOf("Deduction Type", "Prev Balance", "Deducted", "Remaining", "Current Credit")
            }
            drawMixedText(c, dhLabels[0], dx[0] + 4f, y + 12f, newPaint(8f, COLOR_BLACK, bold = true))
            for (i in 1..4) {
                drawMixedText(c, dhLabels[i], dx[i + 1] - 4f, y + 12f, newPaint(8f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT))
            }
            y += 17f

            slip.deductionRows.forEach { dRow ->
                val label = when (dRow.kind) {
                    TenDayDeductionKind.PAYMENTS_OTHER -> if (isMr) "पेमेंट / इतर" else "Payments / Other"
                    TenDayDeductionKind.FEED -> if (isMr) "पशुखाद्य" else "Animal Feed"
                    TenDayDeductionKind.ADVANCE -> if (isMr) "अॅडव्हान्स" else "Advance"
                }
                c.drawRect(dx[0], y, dx[5], y + 16f, linePaint(COLOR_BORDER, 0.6f))
                for (i in 1..4) c.drawLine(dx[i], y, dx[i], y + 16f, linePaint(COLOR_BORDER, 0.45f))
                drawMixedText(c, label, dx[0] + 4f, y + 11.5f, newPaint(8f, COLOR_BLACK))
                drawMixedText(c, String.format(Locale.US, "%.2f", dRow.previousBalance.toDouble()), dx[2] - 4f, y + 11.5f, newPaint(8f, COLOR_BLACK, align = Paint.Align.RIGHT))
                drawMixedText(c, String.format(Locale.US, "%.2f", dRow.deducted.toDouble()), dx[3] - 4f, y + 11.5f, newPaint(8f, COLOR_BLACK, align = Paint.Align.RIGHT))
                drawMixedText(c, String.format(Locale.US, "%.2f", dRow.remainingBalance.toDouble()), dx[4] - 4f, y + 11.5f, newPaint(8f, COLOR_BLACK, align = Paint.Align.RIGHT))
                drawMixedText(c, String.format(Locale.US, "%.2f", dRow.currentAdditions.toDouble()), dx[5] - 4f, y + 11.5f, newPaint(8f, COLOR_BLACK, align = Paint.Align.RIGHT))
                y += 16f
            }

            // Total Deduction Row
            val totalCurrAdd = slip.deductionRows.fold(BigDecimal.ZERO) { acc, r -> acc.add(r.currentAdditions) }
            c.drawRect(dx[0], y, dx[5], y + 17f, fillPaint(COLOR_ROW_ALT))
            c.drawRect(dx[0], y, dx[5], y + 17f, linePaint(COLOR_BORDER, 0.8f))
            for (i in 1..4) c.drawLine(dx[i], y, dx[i], y + 17f, linePaint(COLOR_BORDER, 0.55f))
            drawMixedText(c, if (isMr) "एकूण" else "Total", dx[0] + 4f, y + 12f, newPaint(8.2f, COLOR_BLACK, bold = true))
            drawMixedText(c, "-", dx[2] - 4f, y + 12f, newPaint(8.2f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT))
            drawMixedText(c, String.format(Locale.US, "%.2f", slip.totalDeductions.toDouble()), dx[3] - 4f, y + 12f, newPaint(8.2f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT))
            drawMixedText(c, String.format(Locale.US, "%.2f", slip.remainingAdvanceBalance.toDouble()), dx[4] - 4f, y + 12f, newPaint(8.2f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT))
            drawMixedText(c, String.format(Locale.US, "%.2f", totalCurrAdd.toDouble()), dx[5] - 4f, y + 12f, newPaint(8.2f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT))
            y += 20f

            // Bottom Financial Summary Strip
            val centerX = MARGIN + CONTENT_WIDTH / 2f
            c.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 22f, fillPaint(COLOR_TEAL_LIGHT))
            c.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 22f, linePaint(COLOR_TEAL, 0.8f))
            val summaryText = if (isMr) {
                "मागील: ${String.format(Locale.US, "%.2f", slip.openingPayableBalance.toDouble())}  |  " +
                    "दूध: ${String.format(Locale.US, "%.2f", slip.periodMilkAmount.toDouble())}  |  " +
                    "कपात: ${String.format(Locale.US, "%.2f", slip.totalDeductions.toDouble())}  |  " +
                    "देय: ${String.format(Locale.US, "%.2f", slip.periodNetPayable.toDouble())}  |  " +
                    "येणे बाकी: ${String.format(Locale.US, "%.2f", slip.closingOutstandingPayable.toDouble())}"
            } else {
                "Prev: ${String.format(Locale.US, "%.2f", slip.openingPayableBalance.toDouble())}  |  " +
                    "Milk: ${String.format(Locale.US, "%.2f", slip.periodMilkAmount.toDouble())}  |  " +
                    "Ded: ${String.format(Locale.US, "%.2f", slip.totalDeductions.toDouble())}  |  " +
                    "Net: ${String.format(Locale.US, "%.2f", slip.periodNetPayable.toDouble())}  |  " +
                    "Closing Due: ${String.format(Locale.US, "%.2f", slip.closingOutstandingPayable.toDouble())}"
            }
            drawMixedText(c, summaryText, centerX, y + 14.5f, newPaint(8.2f, COLOR_BLACK, bold = true, align = Paint.Align.CENTER))
            y += 30f

            val advNote = if (isMr) {
                "शिल्लक अॅडव्हान्स: ₹${String.format(Locale.US, "%.2f", slip.remainingAdvanceBalance.toDouble())}"
            } else {
                "Remaining Advance: ₹${String.format(Locale.US, "%.2f", slip.remainingAdvanceBalance.toDouble())}"
            }
            drawMixedText(c, advNote, centerX, y + 4f, newPaint(8.5f, COLOR_BLACK, bold = true, align = Paint.Align.CENTER))
            if (slip.pendingRateCount > 0) {
                y += 14f
                val pendNote = if (isMr) {
                    "टीप: ${slip.pendingRateCount} नोंदींचा दर प्रलंबित आहे"
                } else {
                    "Note: ${slip.pendingRateCount} collection entries have Pending Rate"
                }
                drawMixedText(c, pendNote, centerX, y + 4f, newPaint(8f, COLOR_AMBER, bold = true, align = Paint.Align.CENTER))
            }

            drawPageNumberFooter(c, pageNo, isMr)
            doc.finishPage(page)
            return writePdfDocument(doc, file)
        } finally {
            doc.close()
        }
    }

    fun generateCustomerSalarySlipPdf(
        file: File,
        receiptNumber: String,
        dairyProfile: DairyProfile?,
        customer: Customer,
        salarySlip: CustomerSalarySlip,
        language: AppLanguage
    ): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val isCow = salarySlip.milkType == MilkType.COW
        val doc = PdfDocument()
        try {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create())
            val c = page.canvas
            c.drawColor(Color.WHITE)

            val docTitle = when {
                isMr && isCow -> "गाय दूध पगार स्लिप"
                isMr && !isCow -> "म्हैस दूध पगार स्लिप"
                !isMr && isCow -> "COW MILK SALARY SLIP"
                else -> "BUFFALO MILK SALARY SLIP"
            }

            var y = drawDairyHeader(
                canvas = c,
                dairyProfile = dairyProfile,
                docTitle = docTitle,
                receiptNumber = receiptNumber,
                generatedDate = DateTimeFormatterUtil.formatIndianDate(salarySlip.periodEndDate),
                isMr = isMr
            )

            val milkLabel = when {
                isMr && isCow -> "गाय दूध (Cow)"
                isMr && !isCow -> "म्हैस दूध (Buffalo)"
                !isMr && isCow -> "Cow Milk"
                else -> "Buffalo Milk"
            }
            val periodText = if (isMr) {
                "${DateTimeFormatterUtil.formatIndianDate(salarySlip.periodStartDate)} ते ${DateTimeFormatterUtil.formatIndianDate(salarySlip.periodEndDate)}"
            } else {
                "${DateTimeFormatterUtil.formatIndianDate(salarySlip.periodStartDate)} to ${DateTimeFormatterUtil.formatIndianDate(salarySlip.periodEndDate)}"
            }

            y = drawKeyValueCard(
                canvas = c,
                yStart = y,
                title = if (isMr) "ग्राहक व कालावधी तपशील" else "Customer & Period Details",
                rows = listOf(
                    (if (isMr) "स्लिप क्र." else "Slip Number") to salarySlip.slipNumber,
                    (if (isMr) "ग्राहक नाव" else "Customer Name") to customer.customerName,
                    (if (isMr) "ग्राहक आयडी" else "Customer ID") to customer.customerCode,
                    (if (isMr) "पत्ता" else "Address") to buildCompactCustomerAddress(customer),
                    (if (isMr) "दुधाचा प्रकार" else "Milk Type") to milkLabel,
                    (if (isMr) "कालावधी" else "Period") to periodText
                )
            ) + 12f

            y = drawKeyValueCard(
                canvas = c,
                yStart = y,
                title = if (isMr) "दूध संकलन व रक्कम ($milkLabel)" else "Milk Summary ($milkLabel)",
                rows = listOf(
                    (if (isMr) "एकूण नोंदी" else "Total Entries") to "${salarySlip.totalEntries}",
                    (if (isMr) "एकूण दूध (लिटर)" else "Total Liters") to String.format(Locale.US, "%.2f L", salarySlip.totalLiters),
                    (if (isMr) "सरासरी फॅट" else "Average Fat") to String.format(Locale.US, "%.1f", salarySlip.avgFat),
                    (if (isMr) "सरासरी SNF" else "Average SNF") to String.format(Locale.US, "%.1f", salarySlip.avgSnf),
                    (if (isMr) "दर (प्रति लिटर)" else "Rate per Liter") to CollectionMoneyCalculator.formatCurrency(salarySlip.ratePerLiter),
                    (if (isMr) "एकूण दूध रक्कम" else "Milk Amount") to CollectionMoneyCalculator.formatCurrency(salarySlip.milkAmount)
                )
            ) + 12f

            y = drawKeyValueCard(
                canvas = c,
                yStart = y,
                title = if (isMr) "कपात व निव्वळ देय रक्कम" else "Deductions & Net Payable",
                rows = buildList {
                    add((if (isMr) "मागील बाकी" else "Opening Balance") to CollectionMoneyCalculator.formatCurrency(salarySlip.openingBalance))
                    add((if (isMr) "एकूण कपात" else "Total Deductions") to CollectionMoneyCalculator.formatCurrency(salarySlip.deductions))
                    add((if (isMr) "अॅडव्हान्स समायोजन" else "Advances Adjusted") to CollectionMoneyCalculator.formatCurrency(salarySlip.advancesAdjusted))
                    add((if (isMr) "निव्वळ देय रक्कम" else "Net Payable") to CollectionMoneyCalculator.formatCurrency(salarySlip.netPayable))
                    add((if (isMr) "अखेरची बाकी" else "Closing Due") to CollectionMoneyCalculator.formatCurrency(salarySlip.closingDue))
                    salarySlip.remarks?.takeIf { it.isNotBlank() }?.let { r ->
                        add((if (isMr) "शेरा / टीप" else "Remarks") to r.take(55))
                    }
                }
            ) + 12f

            if (salarySlip.isManuallyEdited) {
                val editBox = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 32f)
                c.drawRoundRect(editBox, 6f, 6f, fillPaint(COLOR_AMBER_BG))
                c.drawRoundRect(editBox, 6f, 6f, linePaint(COLOR_AMBER, 0.8f))
                val editTime = salarySlip.modifiedAt?.let { DateTimeFormatterUtil.formatTimestamp(it, language.code) } ?: ""
                val editNote = if (isMr) {
                    "संपादित (Edited): ${salarySlip.modifiedBy ?: "Owner"} • $editTime"
                } else {
                    "Manually Edited by ${salarySlip.modifiedBy ?: "Owner"} • $editTime"
                }
                drawMixedText(c, editNote, MARGIN + 10f, y + 20f, newPaint(9f, COLOR_AMBER, bold = true))
            }

            drawSignatureFooter(c, dairyProfile, isMr)
            doc.finishPage(page)
            return writePdfDocument(doc, file)
        } finally {
            doc.close()
        }
    }

    private fun buildCompactCustomerAddress(customer: Customer): String {
        val full = customer.fullAddress?.trim().orEmpty()
        val village = customer.village.trim()
        return when {
            full.isBlank() && village.isBlank() -> "-"
            full.isBlank() -> village
            village.isBlank() -> full
            full.contains(village, ignoreCase = true) -> full
            else -> "$full, $village"
        }
    }

    private fun drawDairyHeader(
        canvas: Canvas,
        dairyProfile: DairyProfile?,
        docTitle: String,
        receiptNumber: String,
        generatedDate: String,
        isMr: Boolean
    ): Float {
        val headerBox = RectF(MARGIN, MARGIN, PAGE_WIDTH - MARGIN, MARGIN + 96f)
        canvas.drawRoundRect(headerBox, 8f, 8f, fillPaint(Color.WHITE))
        canvas.drawRoundRect(headerBox, 8f, 8f, linePaint(COLOR_TEAL, 1.5f))

        // Top Teal accent strip
        canvas.drawRect(MARGIN, MARGIN, PAGE_WIDTH - MARGIN, MARGIN + 6f, fillPaint(COLOR_TEAL))

        // Logo (46x46)
        val logoLeft = MARGIN + 12f
        val logoTop = MARGIN + 18f
        val logoRect = Rect(logoLeft.toInt(), logoTop.toInt(), (logoLeft + 48f).toInt(), (logoTop + 48f).toInt())
        val logoBitmap = dairyProfile?.logoPath?.let { path ->
            runCatching {
                val f = File(path)
                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
            }.getOrNull()
        }

        if (logoBitmap != null) {
            canvas.drawBitmap(logoBitmap, null, logoRect, null)
            logoBitmap.recycle()
        } else {
            canvas.drawRoundRect(
                RectF(logoLeft, logoTop, logoLeft + 48f, logoTop + 48f),
                10f,
                10f,
                fillPaint(COLOR_TEAL_LIGHT)
            )
            drawMixedText(
                canvas,
                "ॐ",
                logoLeft + 24f,
                logoTop + 32f,
                newPaint(20f, COLOR_TEAL, bold = true, align = Paint.Align.CENTER)
            )
        }

        val textX = logoLeft + 60f
        val dairyName = dairyProfile?.dairyName?.takeIf { it.isNotBlank() }
            ?: if (isMr) "ओंकार डेअरी मॅनेजमेंट" else "Omkar Dairy Management"
        val addressParts = listOfNotNull(
            dairyProfile?.address?.takeIf { it.isNotBlank() },
            dairyProfile?.village?.takeIf { it.isNotBlank() },
            dairyProfile?.taluka?.takeIf { it.isNotBlank() },
            dairyProfile?.district?.takeIf { it.isNotBlank() }
        ).joinToString(", ")
        val mobileLine = dairyProfile?.mobileNumber?.takeIf { it.isNotBlank() }?.let { "Ph: $it" } ?: ""

        drawMixedText(canvas, dairyName, textX, MARGIN + 34f, newPaint(14.5f, COLOR_BLACK, bold = true))
        if (addressParts.isNotBlank()) {
            drawMixedText(canvas, addressParts.take(55), textX, MARGIN + 50f, newPaint(9f, COLOR_MUTED))
        }
        if (mobileLine.isNotBlank()) {
            drawMixedText(canvas, mobileLine, textX, MARGIN + 63f, newPaint(9f, COLOR_MUTED))
        }

        // Document title + Receipt Number on right
        drawMixedText(
            canvas,
            docTitle,
            PAGE_WIDTH - MARGIN - 12f,
            MARGIN + 34f,
            newPaint(11.5f, COLOR_TEAL, bold = true, align = Paint.Align.RIGHT)
        )
        drawMixedText(
            canvas,
            "${if (isMr) "पावती क्र." else "Receipt No"}: $receiptNumber",
            PAGE_WIDTH - MARGIN - 12f,
            MARGIN + 52f,
            newPaint(9.5f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT)
        )
        drawMixedText(
            canvas,
            "${if (isMr) "दिनांक" else "Date"}: $generatedDate",
            PAGE_WIDTH - MARGIN - 12f,
            MARGIN + 68f,
            newPaint(9f, COLOR_MUTED, align = Paint.Align.RIGHT)
        )

        return headerBox.bottom + 14f
    }

    private fun drawKeyValueCard(
        canvas: Canvas,
        yStart: Float,
        title: String,
        rows: List<Pair<String, String>>
    ): Float {
        val headerH = 26f
        val rowH = 21f
        val totalH = headerH + (rows.size * rowH) + 8f
        val rect = RectF(MARGIN, yStart, PAGE_WIDTH - MARGIN, yStart + totalH)

        canvas.drawRoundRect(rect, 6f, 6f, fillPaint(Color.WHITE))
        canvas.drawRoundRect(rect, 6f, 6f, linePaint(COLOR_BORDER, 1f))
        canvas.drawRect(MARGIN, yStart, PAGE_WIDTH - MARGIN, yStart + headerH, fillPaint(COLOR_TEAL_LIGHT))
        canvas.drawLine(MARGIN, yStart + headerH, PAGE_WIDTH - MARGIN, yStart + headerH, linePaint(COLOR_BORDER, 1f))

        drawMixedText(canvas, title, MARGIN + 10f, yStart + 17f, newPaint(10.5f, COLOR_TEAL, bold = true))

        var curY = yStart + headerH + 17f
        rows.forEachIndexed { idx, (k, v) ->
            drawMixedText(canvas, k, MARGIN + 12f, curY, newPaint(9.5f, COLOR_MUTED))
            drawMixedText(canvas, v, PAGE_WIDTH - MARGIN - 12f, curY, newPaint(9.5f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT))
            if (idx < rows.lastIndex) {
                canvas.drawLine(MARGIN + 10f, curY + 5f, PAGE_WIDTH - MARGIN - 10f, curY + 5f, linePaint(COLOR_BORDER, 0.5f))
            }
            curY += rowH
        }
        return rect.bottom
    }

    private fun drawLedgerTableHeader(canvas: Canvas, y: Float, isMr: Boolean): Float {
        val h = 24f
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + h, fillPaint(COLOR_TEAL_LIGHT))
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + h, linePaint(COLOR_TEAL, 0.8f))
        val b = y + 16f
        drawMixedText(canvas, if (isMr) "दिनांक" else "Date", MARGIN + 4f, b, newPaint(8.5f, COLOR_TEAL, bold = true))
        drawMixedText(canvas, if (isMr) "प्रकार" else "Type", MARGIN + 64f, b, newPaint(8.5f, COLOR_TEAL, bold = true))
        drawMixedText(canvas, if (isMr) "तपशील" else "Description", MARGIN + 148f, b, newPaint(8.5f, COLOR_TEAL, bold = true))
        drawMixedText(canvas, if (isMr) "जमा" else "Credit", MARGIN + 356f, b, newPaint(8.5f, COLOR_TEAL, bold = true, align = Paint.Align.RIGHT))
        drawMixedText(canvas, if (isMr) "नावे" else "Debit", MARGIN + 432f, b, newPaint(8.5f, COLOR_TEAL, bold = true, align = Paint.Align.RIGHT))
        drawMixedText(canvas, if (isMr) "शिल्लक" else "Balance", PAGE_WIDTH - MARGIN - 4f, b, newPaint(8.5f, COLOR_TEAL, bold = true, align = Paint.Align.RIGHT))
        return y + h
    }

    private fun drawSignatureFooter(canvas: Canvas, dairyProfile: DairyProfile?, isMr: Boolean) {
        val footerY = PAGE_HEIGHT - 78f
        canvas.drawLine(MARGIN, footerY - 12f, PAGE_WIDTH - MARGIN, footerY - 12f, linePaint(COLOR_BORDER, 0.8f))
        val dairyName = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "ओंकार डेअरी"
        drawMixedText(
            canvas,
            if (isMr) "ही संगणकीकृत पावती आहे." else "Generated offline by Omkar Dairy Management.",
            MARGIN,
            footerY + 12f,
            newPaint(8.5f, COLOR_MUTED)
        )
        canvas.drawLine(PAGE_WIDTH - MARGIN - 150f, footerY + 16f, PAGE_WIDTH - MARGIN, footerY + 16f, linePaint(COLOR_BLACK, 0.8f))
        drawMixedText(
            canvas,
            "${if (isMr) "स्वाक्षरी" else "Signature"} ($dairyName)",
            PAGE_WIDTH - MARGIN,
            footerY + 30f,
            newPaint(8.5f, COLOR_BLACK, bold = true, align = Paint.Align.RIGHT)
        )
    }

    private fun drawPageNumberFooter(canvas: Canvas, pageNo: Int, isMr: Boolean) {
        drawMixedText(
            canvas,
            "${if (isMr) "पान" else "Page"} $pageNo",
            PAGE_WIDTH - MARGIN,
            PAGE_HEIGHT - 24f,
            newPaint(8.5f, COLOR_MUTED, align = Paint.Align.RIGHT)
        )
    }

    /**
     * Draws text while safeguarding the Indian Rupee symbol (₹) against embedded fonts lacking U+20B9.
     */
    private fun drawMixedText(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint) {
        if (!text.contains('₹') || runCatching { paint.hasGlyph("₹") }.getOrDefault(true)) {
            canvas.drawText(text, x, y, paint)
            return
        }
        val fallbackPaint = Paint(paint).apply { typeface = symbolFallbackTypeface }
        if (paint.textAlign == Paint.Align.RIGHT) {
            var curX = x
            val parts = splitAroundRupee(text).asReversed()
            for (part in parts) {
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

    private fun measureMixedTextWidth(text: String, paint: Paint): Float {
        if (!text.contains('₹') || runCatching { paint.hasGlyph("₹") }.getOrDefault(true)) {
            return paint.measureText(text)
        }
        val fallbackPaint = Paint(paint).apply { typeface = symbolFallbackTypeface }
        return splitAroundRupee(text).sumOf { part ->
            val p = if (part == "₹") fallbackPaint else paint
            p.measureText(part).toDouble()
        }.toFloat()
    }

    private fun fitTextToWidth(text: String, maxWidth: Float, paint: Paint): String {
        if (text.isEmpty() || maxWidth <= 0f) return text
        if (measureMixedTextWidth(text, paint) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 1) {
            val candidate = text.substring(0, end).trimEnd() + ellipsis
            if (measureMixedTextWidth(candidate, paint) <= maxWidth) return candidate
            end--
        }
        return text.take(1)
    }

    private fun writePdfDocument(doc: PdfDocument, targetFile: File): Boolean {
        return runCatching {
            targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            FileOutputStream(targetFile).use { fos ->
                doc.writeTo(fos)
                fos.flush()
            }
            targetFile.exists() && targetFile.length() > 0L
        }.getOrElse { false }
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

    private fun paymentTypeText(type: PaymentType?, isMr: Boolean): String = when (type) {
        PaymentType.REGULAR_PAYMENT -> if (isMr) "नियमित पेमेंट" else "Regular Payment"
        PaymentType.BILL_SETTLEMENT -> if (isMr) "बिल सेटलमेंट" else "Bill Settlement"
        PaymentType.ADVANCE_RETURN -> if (isMr) "अॅडव्हान्स परतफेड" else "Advance Return"
        null -> "-"
    }

    private fun txTypeShort(type: LedgerTransactionType, isMr: Boolean): String = when (type) {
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
