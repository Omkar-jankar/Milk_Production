package com.omkar.dairy

import com.omkar.dairy.data.receipt.PdfGenerator
import com.omkar.dairy.data.receipt.SmsShareHelper
import com.omkar.dairy.data.receipt.WhatsAppShareHelper
import com.omkar.dairy.domain.model.AdvanceStatus
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerStatementData
import com.omkar.dairy.domain.model.CustomerStatus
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
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.usecase.IndianMoneyWords
import com.omkar.dairy.domain.usecase.MessageTemplateProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ReceiptPhase6UnitTest {

    private fun sampleDairy() = DairyProfile(
        dairyId = 1L,
        ownerId = 1L,
        dairyName = "ओंकार दूध डेअरी",
        dairyCode = "OD-01",
        ownerName = "ओंकार शिंदे",
        mobileNumber = "9876543210",
        address = "मुख्य रस्ता",
        village = "बारामती",
        taluka = "बारामती",
        district = "पुणे",
        state = "महाराष्ट्र",
        logoPath = null,
        createdAt = 100L,
        updatedAt = 100L
    )

    private fun sampleCustomer() = Customer(
        customerId = 5L,
        customerCode = "CUST-00005",
        customerName = "विलास मोरे",
        mobileNumber = "9822011223",
        normalizedMobileNumber = "9822011223",
        village = "माळेगाव",
        fullAddress = null,
        milkType = MilkType.BOTH,
        accountStartDate = "2026-11-01",
        status = CustomerStatus.ACTIVE,
        remarks = null,
        createdAt = 100L,
        updatedAt = 100L
    )

    @Test
    fun `indian money words converts zero decimals lakhs and crores in Marathi and English`() {
        assertEquals("Rupees Zero Only", IndianMoneyWords.toWords(BigDecimal.ZERO, AppLanguage.ENGLISH))
        assertEquals("रुपये शून्य फक्त", IndianMoneyWords.toWords(BigDecimal.ZERO, AppLanguage.MARATHI))

        assertEquals(
            "Rupees Four Hundred Twenty and Fifty Paise Only",
            IndianMoneyWords.toWords(BigDecimal("420.50"), AppLanguage.ENGLISH)
        )
        assertEquals(
            "रुपये चारशे वीस आणि पन्नास पैसे फक्त",
            IndianMoneyWords.toWords(BigDecimal("420.50"), AppLanguage.MARATHI)
        )

        assertEquals(
            "Rupees One Lakh Twenty Five Thousand Only",
            IndianMoneyWords.toWords(BigDecimal("125000.00"), AppLanguage.ENGLISH)
        )
        assertEquals(
            "रुपये एक लाख पंचवीस हजार फक्त",
            IndianMoneyWords.toWords(BigDecimal("125000.00"), AppLanguage.MARATHI)
        )
    }

    @Test
    fun `collection message drafts include exact fields and never fabricate amounts for rate pending`() {
        val dairy = sampleDairy()
        val cust = sampleCustomer()

        val calculated = MilkCollection(
            collectionId = 11L,
            customerId = cust.customerId,
            customerCodeSnapshot = cust.customerCode,
            customerNameSnapshot = cust.customerName,
            mobileNumberSnapshot = cust.mobileNumber,
            collectionDate = "2026-11-24",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 12.5,
            fat = 4.2,
            snf = 8.5,
            ratePerLiter = BigDecimal("40.00"),
            totalAmount = BigDecimal("500.00"),
            rateStatus = RateStatus.CALCULATED,
            rateSourceId = "CHART:1",
            calculationVersion = "V1",
            createdAt = 100L,
            modifiedAt = 100L
        )

        val calcDraft = MessageTemplateProvider.buildCollectionDraft(
            dairyProfile = dairy,
            customer = cust,
            collection = calculated,
            channel = ShareChannel.WHATSAPP
        )
        assertTrue(calcDraft.marathiMessage.contains("ओंकार दूध डेअरी"))
        assertTrue(calcDraft.marathiMessage.contains("CUST-00005"))
        assertTrue(calcDraft.marathiMessage.contains("12.50"))
        assertTrue(calcDraft.marathiMessage.contains("4.20"))
        assertTrue(calcDraft.marathiMessage.contains("8.50"))
        assertTrue(calcDraft.marathiMessage.contains("500.00"))
        assertTrue(calcDraft.englishMessage.contains("Calculated"))
        assertTrue(calcDraft.marathiSmsShort.contains("500.00"))

        val pending = calculated.copy(
            collectionId = 12L,
            milkType = MilkType.BUFFALO,
            session = CollectionSession.EVENING,
            ratePerLiter = null,
            totalAmount = null,
            rateStatus = RateStatus.PENDING,
            rateSourceId = null,
            pendingReason = RatePendingReason.NO_ACTIVE_CHART_FOR_DATE
        )
        val pendingDraft = MessageTemplateProvider.buildCollectionDraft(
            dairyProfile = dairy,
            customer = cust,
            collection = pending,
            channel = ShareChannel.SMS
        )
        assertTrue(pendingDraft.marathiMessage.contains("दर प्रलंबित"))
        assertTrue(pendingDraft.englishMessage.contains("Rate Pending"))
        assertFalse(pendingDraft.marathiMessage.contains("500.00"))
        assertFalse(pendingDraft.englishMessage.contains("500.00"))
        assertTrue(pendingDraft.marathiSmsShort.contains("दर प्रलंबित"))
        assertTrue(pendingDraft.englishSmsShort.contains("Rate Pending"))
    }

    @Test
    fun `payment and advance message drafts include balance reference and payment mode`() {
        val dairy = sampleDairy()
        val cust = sampleCustomer()

        val payTx = LedgerTransaction(
            transactionId = 21L,
            customerId = cust.customerId,
            transactionDate = "2026-11-24",
            transactionType = LedgerTransactionType.PAYMENT,
            creditAmount = BigDecimal.ZERO,
            debitAmount = BigDecimal("750.00"),
            description = "UPI Payment",
            sourceType = null,
            sourceId = null,
            referenceNumber = "UTR998877",
            paymentMode = PaymentMode.PHONEPE,
            paymentType = PaymentType.BILL_SETTLEMENT,
            status = LedgerTransactionStatus.POSTED,
            reversedTransactionId = null,
            remarks = null,
            createdAt = 200L,
            updatedAt = 200L
        )
        val payDraft = MessageTemplateProvider.buildPaymentDraft(
            dairyProfile = dairy,
            customer = cust,
            paymentTx = payTx,
            updatedOutstanding = BigDecimal("250.00"),
            channel = ShareChannel.WHATSAPP
        )
        assertTrue(payDraft.marathiMessage.contains("750.00"))
        assertTrue(payDraft.marathiMessage.contains("PhonePe"))
        assertTrue(payDraft.marathiMessage.contains("UTR998877"))
        assertTrue(payDraft.marathiMessage.contains("250.00"))
        assertTrue(payDraft.englishMessage.contains("Updated Outstanding Payable"))

        val advance = CustomerAdvance(
            advanceId = 31L,
            customerId = cust.customerId,
            customerName = cust.customerName,
            customerCode = cust.customerCode,
            advanceDate = "2026-11-22",
            originalAmount = BigDecimal("2000.00"),
            remainingAmount = BigDecimal("1500.00"),
            purpose = "पशुखाद्य",
            paymentMode = PaymentMode.CASH,
            referenceNumber = null,
            status = AdvanceStatus.PARTIALLY_ADJUSTED,
            remarks = null,
            createdAt = 300L,
            updatedAt = 300L
        )
        val advDraft = MessageTemplateProvider.buildAdvanceDraft(
            dairyProfile = dairy,
            customer = cust,
            advance = advance,
            channel = ShareChannel.WHATSAPP
        )
        assertTrue(advDraft.marathiMessage.contains("2,000.00") || advDraft.marathiMessage.contains("2000.00"))
        assertTrue(advDraft.marathiMessage.contains("1,500.00") || advDraft.marathiMessage.contains("1500.00"))
        assertTrue(advDraft.englishMessage.contains("Advance Receipt"))
    }

    @Test
    fun `ledger summary and monthly statement drafts format period totals and pending counts`() {
        val dairy = sampleDairy()
        val cust = sampleCustomer()
        val summary = CustomerFinancialSummary(
            customer = cust,
            openingBalance = BigDecimal.ZERO,
            totalMilkAmount = BigDecimal("3500.00"),
            pendingMilkAmount = BigDecimal.ZERO,
            pendingMilkCount = 2,
            pendingMilkLiters = 9.5,
            totalPayments = BigDecimal("1500.00"),
            totalAdvanceGiven = BigDecimal("1000.00"),
            totalAdvanceAdjusted = BigDecimal("200.00"),
            totalAdvanceReturned = BigDecimal.ZERO,
            remainingAdvanceBalance = BigDecimal("800.00"),
            totalManualCredits = BigDecimal.ZERO,
            totalManualDebits = BigDecimal.ZERO,
            totalAnimalFeedDues = BigDecimal.ZERO,
            outstandingPayableBalance = BigDecimal("1800.00"),
            netPayableAfterAdvance = BigDecimal("1000.00")
        )
        val statement = CustomerStatementData(
            dairyProfile = dairy,
            summary = summary,
            startDate = "2026-11-01",
            endDate = "2026-11-25",
            openingBalanceForPeriod = BigDecimal.ZERO,
            periodMilkAmount = BigDecimal("3500.00"),
            periodPayments = BigDecimal("1500.00"),
            periodAdvanceGiven = BigDecimal("1000.00"),
            periodAdvanceAdjusted = BigDecimal("200.00"),
            periodAdjustmentsNet = BigDecimal.ZERO,
            closingPayableBalance = BigDecimal("1800.00"),
            transactions = emptyList(),
            generatedAtMillis = 500L
        )

        val ledgerDraft = MessageTemplateProvider.buildLedgerSummaryDraft(statement, ShareChannel.WHATSAPP)
        assertTrue(ledgerDraft.marathiMessage.contains("दर प्रलंबित संकलन: 2"))
        assertTrue(ledgerDraft.englishMessage.contains("Pending Rate Entries: 2"))
        assertTrue(ledgerDraft.englishSmsShort.contains("CUST-00005") || ledgerDraft.englishSmsShort.contains(cust.customerName))

        val monthly = MonthlyCustomerStatementData(
            dairyProfile = dairy,
            customer = cust,
            month = 11,
            year = 2026,
            startDate = "2026-11-01",
            endDate = "2026-11-30",
            morningCowCount = 10,
            morningCowLiters = 50.0,
            morningCowConfirmedAmount = BigDecimal("2000.00"),
            eveningCowCount = 0,
            eveningCowLiters = 0.0,
            eveningCowConfirmedAmount = BigDecimal.ZERO,
            morningBuffaloCount = 5,
            morningBuffaloLiters = 25.0,
            morningBuffaloConfirmedAmount = BigDecimal("1500.00"),
            eveningBuffaloCount = 0,
            eveningBuffaloLiters = 0.0,
            eveningBuffaloConfirmedAmount = BigDecimal.ZERO,
            totalCowLiters = 50.0,
            totalBuffaloLiters = 25.0,
            totalMilkLiters = 75.0,
            totalConfirmedMilkAmount = BigDecimal("3500.00"),
            pendingRateCount = 1,
            pendingRateLiters = 4.0,
            pendingRateAmount = BigDecimal.ZERO,
            totalPaymentsInMonth = BigDecimal("1500.00"),
            totalAdvanceGivenInMonth = BigDecimal("1000.00"),
            totalAdvanceAdjustedInMonth = BigDecimal("200.00"),
            totalAdvanceReturnedInMonth = BigDecimal.ZERO,
            openingPayableBalance = BigDecimal.ZERO,
            closingOutstandingPayable = BigDecimal("1800.00"),
            remainingAdvanceBalance = BigDecimal("800.00"),
            collections = emptyList(),
            transactions = emptyList(),
            generatedAtMillis = 600L
        )
        val monthlyDraft = MessageTemplateProvider.buildMonthlyStatementDraft(monthly, ShareChannel.WHATSAPP)
        assertTrue(monthlyDraft.marathiMessage.contains("11/2026"))
        assertTrue(monthlyDraft.marathiMessage.contains("75.00"))
        assertTrue(monthlyDraft.englishMessage.contains("Monthly Statement (11/2026)"))
    }

    @Test
    fun `phone normalizers and safe pdf filename sanitizers behave cleanly`() {
        assertEquals("919876543210", WhatsAppShareHelper.normalizeWhatsAppPhone("98765 43210"))
        assertEquals("919876543210", WhatsAppShareHelper.normalizeWhatsAppPhone("+91-9876543210"))
        assertNull(WhatsAppShareHelper.normalizeWhatsAppPhone("12345"))

        assertEquals("+919876543210", SmsShareHelper.normalizeSmsPhone("+91 98765-43210"))
        assertEquals(
            "MilkReceipt_CUST-00001_2026-11-25_REC-MILK-0001.pdf",
            PdfGenerator.buildSafeFileName("MilkReceipt", "CUST-00001", "2026-11-25_REC-MILK-0001")
        )
    }
}
