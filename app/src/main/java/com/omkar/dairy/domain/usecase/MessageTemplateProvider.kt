package com.omkar.dairy.domain.usecase

import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerStatementData
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.FeedCustomerPayment
import com.omkar.dairy.domain.model.FeedOrder
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.model.ShareMessageDraft
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * Generates accurate, non-fabricated Marathi (default) and English message drafts
 * for WhatsApp and SMS sharing directly from saved Room database records.
 */
object MessageTemplateProvider {

    fun buildCollectionDraft(
        dairyProfile: DairyProfile?,
        customer: Customer?,
        collection: MilkCollection,
        channel: ShareChannel,
        receiptId: Long? = null,
        pdfFileUri: String? = null
    ): ShareMessageDraft {
        val dairyName = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val dairyNameEn = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val custName = customer?.customerName ?: collection.customerNameSnapshot
        val custCode = customer?.customerCode ?: collection.customerCodeSnapshot
        val mobile = customer?.mobileNumber ?: collection.mobileNumberSnapshot
        val dateDisplay = DateTimeFormatterUtil.formatIndianDate(collection.collectionDate)
        val litersText = String.format(Locale.US, "%.2f", collection.liters)
        val fatText = String.format(Locale.US, "%.2f", collection.fat)
        val snfText = String.format(Locale.US, "%.2f", collection.snf)

        val sessionMr = if (collection.session == CollectionSession.MORNING) "सकाळ" else "संध्याकाळ"
        val sessionEn = if (collection.session == CollectionSession.MORNING) "Morning" else "Evening"
        val milkMr = if (collection.milkType == MilkType.COW) "गाय" else "म्हैस"
        val milkEn = if (collection.milkType == MilkType.COW) "Cow" else "Buffalo"

        val isCalculated = collection.rateStatus == RateStatus.CALCULATED &&
            collection.ratePerLiter != null && collection.totalAmount != null

        val rateMr = if (isCalculated) CollectionMoneyCalculator.formatCurrency(collection.ratePerLiter!!) else "दर प्रलंबित"
        val totalMr = if (isCalculated) CollectionMoneyCalculator.formatCurrency(collection.totalAmount!!) else "दर प्रलंबित (निश्चित नाही)"
        val statusMr = if (isCalculated) "दर निश्चित" else "दर प्रलंबित"

        val rateEn = if (isCalculated) CollectionMoneyCalculator.formatCurrency(collection.ratePerLiter!!) else "Rate Pending"
        val totalEn = if (isCalculated) CollectionMoneyCalculator.formatCurrency(collection.totalAmount!!) else "Rate Pending"
        val statusEn = if (isCalculated) "Calculated" else "Rate Pending"

        val marathi = buildString {
            appendLine("*$dairyName* - दूध संकलन पावती")
            appendLine("ग्राहक: $custName ($custCode)")
            appendLine("दिनांक: $dateDisplay ($sessionMr)")
            appendLine("दूध प्रकार: $milkMr")
            appendLine("लिटर: $litersText लि.")
            appendLine("फॅट: $fatText | SNF: $snfText")
            appendLine("दर/लिटर: $rateMr")
            appendLine("एकूण रक्कम: $totalMr")
            append("स्थिती: $statusMr")
        }

        val english = buildString {
            appendLine("*$dairyNameEn* - Milk Collection Details")
            appendLine("Customer: $custName ($custCode)")
            appendLine("Date: $dateDisplay ($sessionEn)")
            appendLine("Milk Type: $milkEn")
            appendLine("Liters: $litersText L")
            appendLine("Fat: $fatText | SNF: $snfText")
            appendLine("Rate/L: $rateEn")
            appendLine("Total Amount: $totalEn")
            append("Rate Status: $statusEn")
        }

        val smsAmountPartMr = if (isCalculated) "रक्कम $totalMr" else "दर प्रलंबित"
        val smsMr = "$dairyName: $custName, दि.$dateDisplay ($sessionMr $milkMr) ${litersText}L, Fat $fatText/SNF $snfText, $smsAmountPartMr."
        val smsAmountPartEn = if (isCalculated) "Amt $totalEn" else "Rate Pending"
        val smsEn = "$dairyNameEn: $custName, $dateDisplay ($sessionEn $milkEn) ${litersText}L, Fat $fatText/SNF $snfText, $smsAmountPartEn."

        return ShareMessageDraft(
            channel = channel,
            customerId = collection.customerId,
            customerName = custName,
            recipientMobile = mobile,
            title = "Milk Collection • $custCode",
            marathiMessage = marathi,
            englishMessage = english,
            marathiSmsShort = smsMr,
            englishSmsShort = smsEn,
            sourceReceiptId = receiptId,
            pdfFileUri = pdfFileUri,
            sourceDescription = "MilkCollection #${collection.collectionId}"
        )
    }

    fun buildPaymentDraft(
        dairyProfile: DairyProfile?,
        customer: Customer,
        paymentTx: LedgerTransaction,
        updatedOutstanding: BigDecimal,
        channel: ShareChannel,
        receiptId: Long? = null,
        pdfFileUri: String? = null
    ): ShareMessageDraft {
        val dairyName = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val dairyNameEn = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val amount = if (paymentTx.debitAmount > BigDecimal.ZERO) paymentTx.debitAmount else paymentTx.creditAmount
        val amountFormatted = CollectionMoneyCalculator.formatCurrency(amount)
        val outstandingFormatted = CollectionMoneyCalculator.formatCurrency(updatedOutstanding)
        val dateDisplay = DateTimeFormatterUtil.formatIndianDate(paymentTx.transactionDate)
        val modeMr = paymentModeMarathi(paymentTx.paymentMode)
        val modeEn = paymentModeEnglish(paymentTx.paymentMode)
        val typeMr = paymentTypeMarathi(paymentTx.paymentType)
        val refLineMr = paymentTx.referenceNumber?.takeIf { it.isNotBlank() }?.let { "\nसंदर्भ क्रमांक: $it" } ?: ""
        val refLineEn = paymentTx.referenceNumber?.takeIf { it.isNotBlank() }?.let { "\nReference No: $it" } ?: ""

        val marathi = buildString {
            appendLine("*$dairyName* - पेमेंट पावती")
            appendLine("ग्राहक: ${customer.customerName} (${customer.customerCode})")
            appendLine("दिनांक: $dateDisplay")
            appendLine("प्रकार: $typeMr")
            appendLine("रक्कम: $amountFormatted")
            append("पद्धत: $modeMr")
            append(refLineMr)
            append("\nअद्ययावत बाकी देय रक्कम: $outstandingFormatted")
        }

        val english = buildString {
            appendLine("*$dairyNameEn* - Payment Confirmation")
            appendLine("Customer: ${customer.customerName} (${customer.customerCode})")
            appendLine("Date: $dateDisplay")
            appendLine("Amount: $amountFormatted")
            append("Mode: $modeEn")
            append(refLineEn)
            append("\nUpdated Outstanding Payable: $outstandingFormatted")
        }

        val smsMr = "$dairyName: ${customer.customerName}, दि.$dateDisplay चे पेमेंट $amountFormatted ($modeMr) नोंदवले. बाकी देय: $outstandingFormatted."
        val smsEn = "$dairyNameEn: ${customer.customerName}, payment of $amountFormatted ($modeEn) on $dateDisplay recorded. Balance: $outstandingFormatted."

        return ShareMessageDraft(
            channel = channel,
            customerId = customer.customerId,
            customerName = customer.customerName,
            recipientMobile = customer.mobileNumber,
            title = "Payment • ${customer.customerCode}",
            marathiMessage = marathi,
            englishMessage = english,
            marathiSmsShort = smsMr,
            englishSmsShort = smsEn,
            sourceReceiptId = receiptId,
            pdfFileUri = pdfFileUri,
            sourceDescription = "Payment #${paymentTx.transactionId}"
        )
    }

    fun buildAdvanceDraft(
        dairyProfile: DairyProfile?,
        customer: Customer,
        advance: CustomerAdvance,
        channel: ShareChannel,
        receiptId: Long? = null,
        pdfFileUri: String? = null
    ): ShareMessageDraft {
        val dairyName = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val dairyNameEn = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val dateDisplay = DateTimeFormatterUtil.formatIndianDate(advance.advanceDate)
        val amtFormatted = CollectionMoneyCalculator.formatCurrency(advance.originalAmount)
        val remFormatted = CollectionMoneyCalculator.formatCurrency(advance.remainingAmount)
        val modeMr = paymentModeMarathi(advance.paymentMode)
        val modeEn = paymentModeEnglish(advance.paymentMode)
        val purposeMr = advance.purpose?.takeIf { it.isNotBlank() }?.let { "\nकारण: $it" } ?: ""
        val purposeEn = advance.purpose?.takeIf { it.isNotBlank() }?.let { "\nPurpose: $it" } ?: ""

        val marathi = buildString {
            appendLine("*$dairyName* - अॅडव्हान्स (उचल) पावती")
            appendLine("ग्राहक: ${customer.customerName} (${customer.customerCode})")
            appendLine("दिनांक: $dateDisplay")
            appendLine("अॅडव्हान्स रक्कम: $amtFormatted")
            append("पद्धत: $modeMr")
            append(purposeMr)
            append("\nशिल्लक अॅडव्हान्स: $remFormatted")
        }

        val english = buildString {
            appendLine("*$dairyNameEn* - Advance Receipt")
            appendLine("Customer: ${customer.customerName} (${customer.customerCode})")
            appendLine("Date: $dateDisplay")
            appendLine("Advance Amount: $amtFormatted")
            append("Mode: $modeEn")
            append(purposeEn)
            append("\nRemaining Advance Balance: $remFormatted")
        }

        val smsMr = "$dairyName: ${customer.customerName}, दि.$dateDisplay अॅडव्हान्स $amtFormatted ($modeMr) नोंदवला. शिल्लक अॅडव्हान्स: $remFormatted."
        val smsEn = "$dairyNameEn: ${customer.customerName}, advance $amtFormatted ($modeEn) on $dateDisplay recorded. Remaining Advance: $remFormatted."

        return ShareMessageDraft(
            channel = channel,
            customerId = customer.customerId,
            customerName = customer.customerName,
            recipientMobile = customer.mobileNumber,
            title = "Advance • ${customer.customerCode}",
            marathiMessage = marathi,
            englishMessage = english,
            marathiSmsShort = smsMr,
            englishSmsShort = smsEn,
            sourceReceiptId = receiptId,
            pdfFileUri = pdfFileUri,
            sourceDescription = "Advance #${advance.advanceId}"
        )
    }

    fun buildLedgerSummaryDraft(
        statement: CustomerStatementData,
        channel: ShareChannel,
        receiptId: Long? = null,
        pdfFileUri: String? = null
    ): ShareMessageDraft {
        val dairyName = statement.dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val dairyNameEn = statement.dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val s: CustomerFinancialSummary = statement.summary
        val cust = s.customer
        val periodMr = if (statement.startDate != null && statement.endDate != null) {
            "${DateTimeFormatterUtil.formatIndianDate(statement.startDate)} ते ${DateTimeFormatterUtil.formatIndianDate(statement.endDate)}"
        } else {
            "सर्व व्यवहार"
        }
        val periodEn = if (statement.startDate != null && statement.endDate != null) {
            "${DateTimeFormatterUtil.formatIndianDate(statement.startDate)} to ${DateTimeFormatterUtil.formatIndianDate(statement.endDate)}"
        } else {
            "All Transactions"
        }

        val milkFmt = CollectionMoneyCalculator.formatCurrency(statement.periodMilkAmount)
        val payFmt = CollectionMoneyCalculator.formatCurrency(statement.periodPayments)
        val adjFmt = CollectionMoneyCalculator.formatCurrency(statement.periodAdvanceAdjusted)
        val closingFmt = CollectionMoneyCalculator.formatCurrency(statement.closingPayableBalance)
        val remAdvFmt = CollectionMoneyCalculator.formatCurrency(s.remainingAdvanceBalance)

        val marathi = buildString {
            appendLine("*$dairyName* - ग्राहक खाते सारांश")
            appendLine("ग्राहक: ${cust.customerName} (${cust.customerCode})")
            appendLine("कालावधी: $periodMr")
            appendLine("एकूण दूध बिल: $milkFmt")
            appendLine("एकूण पेमेंट: $payFmt")
            if (statement.periodAdvanceAdjusted > BigDecimal.ZERO) {
                appendLine("अॅडव्हान्स समायोजन: $adjFmt")
            }
            if (s.pendingMilkCount > 0) {
                appendLine("दर प्रलंबित संकलन: ${s.pendingMilkCount} नोंदी (${String.format(Locale.US, "%.2f", s.pendingMilkLiters)} लि.)")
            }
            appendLine("बाकी देय रक्कम: $closingFmt")
            append("शिल्लक अॅडव्हान्स (स्वतंत्र): $remAdvFmt")
        }

        val english = buildString {
            appendLine("*$dairyNameEn* - Customer Ledger Summary")
            appendLine("Customer: ${cust.customerName} (${cust.customerCode})")
            appendLine("Period: $periodEn")
            appendLine("Milk Earnings: $milkFmt")
            appendLine("Payments: $payFmt")
            if (statement.periodAdvanceAdjusted > BigDecimal.ZERO) {
                appendLine("Advance Adjusted: $adjFmt")
            }
            if (s.pendingMilkCount > 0) {
                appendLine("Pending Rate Entries: ${s.pendingMilkCount} (${String.format(Locale.US, "%.2f", s.pendingMilkLiters)} L)")
            }
            appendLine("Closing Milk Payable: $closingFmt")
            append("Remaining Advance (Separate): $remAdvFmt")
        }

        val todayDisplay = DateTimeFormatterUtil.formatIndianDate(DateTimeFormatterUtil.todayIsoDate())
        val smsMr = "$dairyName: ${cust.customerName}, दि.$todayDisplay पर्यंत दूध बिल $milkFmt, पेमेंट $payFmt, बाकी देय $closingFmt, शिल्लक अॅडव्हान्स $remAdvFmt."
        val smsEn = "$dairyNameEn: ${cust.customerName} as of $todayDisplay - Milk $milkFmt, Paid $payFmt, Payable $closingFmt, Advance $remAdvFmt."

        return ShareMessageDraft(
            channel = channel,
            customerId = cust.customerId,
            customerName = cust.customerName,
            recipientMobile = cust.mobileNumber,
            title = "Ledger Summary • ${cust.customerCode}",
            marathiMessage = marathi,
            englishMessage = english,
            marathiSmsShort = smsMr,
            englishSmsShort = smsEn,
            sourceReceiptId = receiptId,
            pdfFileUri = pdfFileUri,
            sourceDescription = "LedgerStatement (${periodEn})"
        )
    }

    fun buildMonthlyStatementDraft(
        monthly: MonthlyCustomerStatementData,
        channel: ShareChannel,
        receiptId: Long? = null,
        pdfFileUri: String? = null
    ): ShareMessageDraft {
        val dairyName = monthly.dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val dairyNameEn = monthly.dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val cust = monthly.customer
        val monthYear = String.format(Locale.US, "%02d/%04d", monthly.month, monthly.year)
        val cowLiters = String.format(Locale.US, "%.2f", monthly.totalCowLiters)
        val bufLiters = String.format(Locale.US, "%.2f", monthly.totalBuffaloLiters)
        val totLiters = String.format(Locale.US, "%.2f", monthly.totalMilkLiters)
        val confirmedFmt = CollectionMoneyCalculator.formatCurrency(monthly.totalConfirmedMilkAmount)
        val payFmt = CollectionMoneyCalculator.formatCurrency(monthly.totalPaymentsInMonth)
        val outFmt = CollectionMoneyCalculator.formatCurrency(monthly.closingOutstandingPayable)
        val remAdvFmt = CollectionMoneyCalculator.formatCurrency(monthly.remainingAdvanceBalance)

        val marathi = buildString {
            appendLine("*$dairyName* - मासिक स्टेटमेंट ($monthYear)")
            appendLine("ग्राहक: ${cust.customerName} (${cust.customerCode})")
            appendLine("गाय दूध: $cowLiters लि. | म्हैस दूध: $bufLiters लि.")
            appendLine("एकूण दूध: $totLiters लि.")
            appendLine("निश्चित दूध बिल: $confirmedFmt")
            if (monthly.pendingRateCount > 0) {
                appendLine("दर प्रलंबित: ${monthly.pendingRateCount} नोंदी (${String.format(Locale.US, "%.2f", monthly.pendingRateLiters)} लि.)")
            }
            appendLine("महिन्यातील पेमेंट: $payFmt")
            appendLine("अखेरची बाकी देय: $outFmt")
            append("शिल्लक अॅडव्हान्स: $remAdvFmt")
        }

        val english = buildString {
            appendLine("*$dairyNameEn* - Monthly Statement ($monthYear)")
            appendLine("Customer: ${cust.customerName} (${cust.customerCode})")
            appendLine("Cow: $cowLiters L | Buffalo: $bufLiters L | Total: $totLiters L")
            appendLine("Confirmed Milk Amount: $confirmedFmt")
            if (monthly.pendingRateCount > 0) {
                appendLine("Pending Rate: ${monthly.pendingRateCount} entries (${String.format(Locale.US, "%.2f", monthly.pendingRateLiters)} L)")
            }
            appendLine("Payments in Month: $payFmt")
            appendLine("Closing Payable: $outFmt")
            append("Remaining Advance: $remAdvFmt")
        }

        val endDisplay = DateTimeFormatterUtil.formatIndianDate(monthly.endDate)
        val smsMr = "$dairyName: ${cust.customerName}, मासिक ($monthYear, दि.$endDisplay) एकूण ${totLiters}L, बिल $confirmedFmt, पेमेंट $payFmt, बाकी $outFmt."
        val smsEn = "$dairyNameEn: ${cust.customerName}, Monthly ($monthYear) ${totLiters}L, Bill $confirmedFmt, Paid $payFmt, Bal $outFmt."

        return ShareMessageDraft(
            channel = channel,
            customerId = cust.customerId,
            customerName = cust.customerName,
            recipientMobile = cust.mobileNumber,
            title = "Monthly Statement • $monthYear",
            marathiMessage = marathi,
            englishMessage = english,
            marathiSmsShort = smsMr,
            englishSmsShort = smsEn,
            sourceReceiptId = receiptId,
            pdfFileUri = pdfFileUri,
            sourceDescription = "MonthlyStatement ($monthYear)"
        )
    }

    fun buildFeedSaleDraft(
        dairyProfile: DairyProfile?,
        customer: Customer,
        order: FeedOrder,
        channel: ShareChannel,
        receiptId: Long? = null,
        pdfFileUri: String? = null
    ): ShareMessageDraft {
        val dairyName = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val dairyNameEn = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val dateDisplay = DateTimeFormatterUtil.formatIndianDate(order.saleDate)
        val totalFmt = CollectionMoneyCalculator.formatCurrency(order.totalAmount)
        val paidFmt = CollectionMoneyCalculator.formatCurrency(order.paidAtSaleAmount.add(order.paidLaterAmount))
        val billDedFmt = CollectionMoneyCalculator.formatCurrency(order.billDeductedAmount)
        val dueFmt = CollectionMoneyCalculator.formatCurrency(order.pendingDueAmount)
        val itemNames = order.items.joinToString(", ") { it.productNameSnapshot }.take(90)

        val marathi = buildString {
            appendLine("*$dairyName* - पशुखाद्य विक्री पावती (${order.orderNumber})")
            appendLine("ग्राहक: ${customer.customerName} (${customer.customerCode})")
            appendLine("दिनांक: $dateDisplay")
            if (itemNames.isNotBlank()) appendLine("तपशील: $itemNames")
            appendLine("एकूण रक्कम: $totalFmt")
            if (order.paidAtSaleAmount.add(order.paidLaterAmount) > BigDecimal.ZERO) {
                appendLine("जमा रक्कम: $paidFmt")
            }
            if (order.billDeductedAmount > BigDecimal.ZERO) {
                appendLine("दूध बिलातून कपात: $billDedFmt")
            }
            append("उर्वरित येणे बाकी: $dueFmt")
        }

        val english = buildString {
            appendLine("*$dairyNameEn* - Animal Feed Sale (${order.orderNumber})")
            appendLine("Customer: ${customer.customerName} (${customer.customerCode})")
            appendLine("Date: $dateDisplay")
            if (itemNames.isNotBlank()) appendLine("Items: $itemNames")
            appendLine("Total Amount: $totalFmt")
            if (order.paidAtSaleAmount.add(order.paidLaterAmount) > BigDecimal.ZERO) {
                appendLine("Paid: $paidFmt")
            }
            if (order.billDeductedAmount > BigDecimal.ZERO) {
                appendLine("Milk Bill Deducted: $billDedFmt")
            }
            append("Pending Due: $dueFmt")
        }

        val smsMr = "$dairyName: ${customer.customerName}, पशुखाद्य बिल (${order.orderNumber}) दि.$dateDisplay एकूण $totalFmt, बाकी $dueFmt."
        val smsEn = "$dairyNameEn: ${customer.customerName}, Feed order ${order.orderNumber} ($dateDisplay) Total $totalFmt, Due $dueFmt."

        return ShareMessageDraft(
            channel = channel,
            customerId = customer.customerId,
            customerName = customer.customerName,
            recipientMobile = customer.mobileNumber,
            title = "Feed Sale • ${order.orderNumber}",
            marathiMessage = marathi,
            englishMessage = english,
            marathiSmsShort = smsMr,
            englishSmsShort = smsEn,
            sourceReceiptId = receiptId,
            pdfFileUri = pdfFileUri,
            sourceDescription = "FeedOrder #${order.orderId}"
        )
    }

    fun buildFeedPaymentDraft(
        dairyProfile: DairyProfile?,
        customer: Customer,
        payment: FeedCustomerPayment,
        remainingDueAfterPayment: BigDecimal,
        channel: ShareChannel,
        receiptId: Long? = null,
        pdfFileUri: String? = null
    ): ShareMessageDraft {
        val dairyName = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val dairyNameEn = dairyProfile?.dairyName?.takeIf { it.isNotBlank() } ?: "DairySphere Management"
        val dateDisplay = DateTimeFormatterUtil.formatIndianDate(payment.paymentDate)
        val amtFmt = CollectionMoneyCalculator.formatCurrency(payment.amount)
        val dueFmt = CollectionMoneyCalculator.formatCurrency(remainingDueAfterPayment)
        val modeMr = paymentModeMarathi(payment.paymentMode)
        val modeEn = paymentModeEnglish(payment.paymentMode)

        val marathi = buildString {
            appendLine("*$dairyName* - पशुखाद्य पेमेंट पावती (${payment.paymentNumber})")
            appendLine("ग्राहक: ${customer.customerName} (${customer.customerCode})")
            appendLine("दिनांक: $dateDisplay")
            appendLine("पेमेंट रक्कम: $amtFmt ($modeMr)")
            append("पेमेंटनंतर पशुखाद्य बाकी: $dueFmt")
        }

        val english = buildString {
            appendLine("*$dairyNameEn* - Animal Feed Payment (${payment.paymentNumber})")
            appendLine("Customer: ${customer.customerName} (${customer.customerCode})")
            appendLine("Date: $dateDisplay")
            appendLine("Amount Paid: $amtFmt ($modeEn)")
            append("Remaining Feed Due: $dueFmt")
        }

        val smsMr = "$dairyName: ${customer.customerName}, पशुखाद्य पेमेंट $amtFmt ($modeMr) दि.$dateDisplay जमा. बाकी: $dueFmt."
        val smsEn = "$dairyNameEn: ${customer.customerName}, Feed payment $amtFmt ($modeEn) on $dateDisplay recorded. Due: $dueFmt."

        return ShareMessageDraft(
            channel = channel,
            customerId = customer.customerId,
            customerName = customer.customerName,
            recipientMobile = customer.mobileNumber,
            title = "Feed Payment • ${payment.paymentNumber}",
            marathiMessage = marathi,
            englishMessage = english,
            marathiSmsShort = smsMr,
            englishSmsShort = smsEn,
            sourceReceiptId = receiptId,
            pdfFileUri = pdfFileUri,
            sourceDescription = "FeedPayment #${payment.paymentId}"
        )
    }

    private fun paymentModeMarathi(mode: PaymentMode?): String = when (mode) {
        PaymentMode.CASH -> "रोख (Cash)"
        PaymentMode.PHONEPE -> "PhonePe"
        PaymentMode.GOOGLE_PAY -> "Google Pay"
        PaymentMode.PAYTM -> "Paytm"
        PaymentMode.UPI -> "UPI"
        PaymentMode.BANK_TRANSFER -> "बँक ट्रान्सफर"
        PaymentMode.CHEQUE -> "चेक (Cheque)"
        PaymentMode.OTHER -> "इतर"
        null -> "रोख"
    }

    private fun paymentModeEnglish(mode: PaymentMode?): String = when (mode) {
        PaymentMode.CASH -> "Cash"
        PaymentMode.PHONEPE -> "PhonePe"
        PaymentMode.GOOGLE_PAY -> "Google Pay"
        PaymentMode.PAYTM -> "Paytm"
        PaymentMode.UPI -> "UPI"
        PaymentMode.BANK_TRANSFER -> "Bank Transfer"
        PaymentMode.CHEQUE -> "Cheque"
        PaymentMode.OTHER -> "Other"
        null -> "Cash"
    }

    private fun paymentTypeMarathi(type: PaymentType?): String = when (type) {
        PaymentType.REGULAR_PAYMENT -> "नियमित पेमेंट"
        PaymentType.BILL_SETTLEMENT -> "बिल सेटलमेंट"
        PaymentType.ADVANCE_RETURN -> "अॅडव्हान्स परतफेड"
        null -> "पेमेंट"
    }
}
