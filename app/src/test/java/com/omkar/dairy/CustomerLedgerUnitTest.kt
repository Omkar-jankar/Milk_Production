package com.omkar.dairy

import com.omkar.dairy.domain.model.AdvanceStatus
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.LedgerDateFilter
import com.omkar.dairy.domain.model.LedgerError
import com.omkar.dairy.domain.model.LedgerSourceType
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.usecase.LedgerValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class CustomerLedgerUnitTest {

    private fun sampleCustomer(id: Long = 1L) = Customer(
        customerId = id,
        customerCode = "CUST-00001",
        customerName = "Ramesh Patil",
        mobileNumber = "9876543210",
        normalizedMobileNumber = "9876543210",
        village = "Baramati",
        fullAddress = null,
        milkType = MilkType.BOTH,
        accountStartDate = "2026-11-01",
        status = CustomerStatus.ACTIVE,
        remarks = null,
        createdAt = 100L,
        updatedAt = 100L
    )

    private fun tx(
        id: Long,
        date: String,
        type: LedgerTransactionType,
        credit: String = "0.00",
        debit: String = "0.00",
        status: LedgerTransactionStatus = LedgerTransactionStatus.POSTED,
        reversedTxId: Long? = null,
        sourceType: LedgerSourceType? = null,
        sourceId: Long? = null,
        createdAt: Long = id * 10L
    ) = LedgerTransaction(
        transactionId = id,
        customerId = 1L,
        transactionDate = date,
        transactionType = type,
        creditAmount = BigDecimal(credit),
        debitAmount = BigDecimal(debit),
        description = type.name,
        sourceType = sourceType,
        sourceId = sourceId,
        referenceNumber = null,
        paymentMode = if (type == LedgerTransactionType.PAYMENT) PaymentMode.CASH else null,
        paymentType = if (type == LedgerTransactionType.PAYMENT) PaymentType.REGULAR_PAYMENT else null,
        status = status,
        reversedTransactionId = reversedTxId,
        remarks = null,
        createdAt = createdAt,
        updatedAt = createdAt
    )

    private fun sampleAdvance(
        id: Long = 1L,
        original: String = "1000.00",
        remaining: String = "600.00",
        status: AdvanceStatus = AdvanceStatus.PARTIALLY_ADJUSTED
    ) = CustomerAdvance(
        advanceId = id,
        customerId = 1L,
        customerName = "Ramesh Patil",
        customerCode = "CUST-00001",
        advanceDate = "2026-11-05",
        originalAmount = BigDecimal(original),
        remainingAmount = BigDecimal(remaining),
        purpose = "Feed / Festival",
        paymentMode = PaymentMode.CASH,
        referenceNumber = null,
        status = status,
        remarks = null,
        createdAt = 200L,
        updatedAt = 200L
    )

    @Test
    fun `money parsing and date validation enforce non-negative and no-future rules`() {
        assertEquals(BigDecimal("125.50"), LedgerValidation.parsePositiveMoney("125.5"))
        assertNull(LedgerValidation.parsePositiveMoney("0"))
        assertNull(LedgerValidation.parsePositiveMoney("-50"))
        assertEquals(LedgerError.AMOUNT_MUST_BE_POSITIVE, LedgerValidation.validatePositiveAmountInput("-10"))
        assertEquals(LedgerError.INVALID_AMOUNT, LedgerValidation.validatePositiveAmountInput("abc"))

        assertNull(LedgerValidation.validateTransactionDate("2026-11-25", todayIso = "2026-11-25"))
        assertEquals(
            LedgerError.FUTURE_DATE_NOT_ALLOWED,
            LedgerValidation.validateTransactionDate("2026-11-26", todayIso = "2026-11-25")
        )
        assertEquals(
            LedgerError.INVALID_DATE,
            LedgerValidation.validateTransactionDate("25-11-2026", todayIso = "2026-11-25")
        )
    }

    @Test
    fun `advance adjustment validation blocks closed over-remaining and unconfirmed over-payable`() {
        val activeAdvance = sampleAdvance(original = "1000.00", remaining = "600.00", status = AdvanceStatus.PARTIALLY_ADJUSTED)
        assertEquals(
            LedgerError.ADJUSTMENT_EXCEEDS_REMAINING_ADVANCE,
            LedgerValidation.validateAdvanceAdjustment(
                advance = activeAdvance,
                requestedAmount = BigDecimal("650.00"),
                outstandingPayable = BigDecimal("1000.00")
            )
        )
        assertEquals(
            LedgerError.ADJUSTMENT_EXCEEDS_PAYABLE_CONFIRMATION,
            LedgerValidation.validateAdvanceAdjustment(
                advance = activeAdvance,
                requestedAmount = BigDecimal("500.00"),
                outstandingPayable = BigDecimal("300.00"),
                allowOverPayableAdjustment = false
            )
        )
        assertNull(
            LedgerValidation.validateAdvanceAdjustment(
                advance = activeAdvance,
                requestedAmount = BigDecimal("500.00"),
                outstandingPayable = BigDecimal("300.00"),
                allowOverPayableAdjustment = true
            )
        )

        val closedAdvance = sampleAdvance(status = AdvanceStatus.CLOSED)
        assertEquals(
            LedgerError.ADVANCE_ALREADY_CLOSED,
            LedgerValidation.validateAdvanceAdjustment(
                advance = closedAdvance,
                requestedAmount = BigDecimal("100.00"),
                outstandingPayable = BigDecimal("500.00")
            )
        )
    }

    @Test
    fun `running balances isolate milk payable and advance buckets accurately with reversals`() {
        val transactions = listOf(
            tx(1L, "2026-11-01", LedgerTransactionType.OPENING_BALANCE, credit = "200.00"),
            tx(2L, "2026-11-02", LedgerTransactionType.MILK_EARNING, credit = "500.00", sourceType = LedgerSourceType.MILK_COLLECTION, sourceId = 10L),
            tx(3L, "2026-11-03", LedgerTransactionType.ADVANCE_GIVEN, debit = "1000.00", sourceType = LedgerSourceType.ADVANCE, sourceId = 1L),
            tx(4L, "2026-11-04", LedgerTransactionType.PAYMENT, debit = "300.00", status = LedgerTransactionStatus.REVERSED),
            tx(5L, "2026-11-04", LedgerTransactionType.REVERSAL, credit = "300.00", reversedTxId = 4L),
            tx(6L, "2026-11-05", LedgerTransactionType.ADVANCE_ADJUSTMENT, debit = "250.00"),
            tx(7L, "2026-11-06", LedgerTransactionType.ADVANCE_REPAYMENT, credit = "150.00")
        )

        val running = LedgerValidation.computeRunningBalances(transactions)
        assertEquals(7, running.size)

        // After Opening 200 -> Payable 200, Advance 0
        assertEquals(BigDecimal("200.00"), running[0].runningPayableBalance)
        assertEquals(BigDecimal("0.00"), running[0].runningAdvanceBalance)

        // After Milk 500 -> Payable 700, Advance 0
        assertEquals(BigDecimal("700.00"), running[1].runningPayableBalance)
        assertEquals(BigDecimal("0.00"), running[1].runningAdvanceBalance)

        // After Advance Given 1000 -> Payable stays 700, Advance 1000
        assertEquals(BigDecimal("700.00"), running[2].runningPayableBalance)
        assertEquals(BigDecimal("1000.00"), running[2].runningAdvanceBalance)

        // After Payment 300 -> Payable 400; then Reversal 300 -> Payable back to 700
        assertEquals(BigDecimal("400.00"), running[3].runningPayableBalance)
        assertEquals(BigDecimal("700.00"), running[4].runningPayableBalance)

        // After Advance Adjustment 250 -> Payable 450, Advance 750
        assertEquals(BigDecimal("450.00"), running[5].runningPayableBalance)
        assertEquals(BigDecimal("750.00"), running[5].runningAdvanceBalance)

        // After Advance Cash Return 150 -> Payable stays 450, Advance 600
        assertEquals(BigDecimal("450.00"), running[6].runningPayableBalance)
        assertEquals(BigDecimal("600.00"), running[6].runningAdvanceBalance)
    }

    @Test
    fun `financial summary excludes PENDING milk collections from finalized milk bill`() {
        val customer = sampleCustomer()
        val confirmedTx = listOf(
            tx(1L, "2026-11-01", LedgerTransactionType.MILK_EARNING, credit = "420.00", sourceType = LedgerSourceType.MILK_COLLECTION, sourceId = 1L),
            tx(2L, "2026-11-02", LedgerTransactionType.PAYMENT, debit = "120.00")
        )
        val advances = listOf(
            sampleAdvance(id = 1L, original = "500.00", remaining = "350.00", status = AdvanceStatus.PARTIALLY_ADJUSTED)
        )
        val collections = listOf(
            MilkCollection(
                collectionId = 1L,
                customerId = 1L,
                customerCodeSnapshot = "CUST-00001",
                customerNameSnapshot = "Ramesh Patil",
                mobileNumberSnapshot = "9876543210",
                collectionDate = "2026-11-01",
                session = CollectionSession.MORNING,
                milkType = MilkType.COW,
                liters = 10.0,
                fat = 4.2,
                snf = 8.5,
                ratePerLiter = BigDecimal("42.00"),
                totalAmount = BigDecimal("420.00"),
                rateStatus = RateStatus.CALCULATED,
                rateSourceId = "CHART:1",
                calculationVersion = "V1",
                createdAt = 10L,
                modifiedAt = 10L
            ),
            MilkCollection(
                collectionId = 2L,
                customerId = 1L,
                customerCodeSnapshot = "CUST-00001",
                customerNameSnapshot = "Ramesh Patil",
                mobileNumberSnapshot = "9876543210",
                collectionDate = "2026-11-03",
                session = CollectionSession.EVENING,
                milkType = MilkType.BUFFALO,
                liters = 8.0,
                fat = 6.5,
                snf = 9.0,
                ratePerLiter = null,
                totalAmount = null,
                rateStatus = RateStatus.PENDING,
                rateSourceId = null,
                calculationVersion = null,
                createdAt = 20L,
                modifiedAt = 20L
            )
        )

        val summary = LedgerValidation.computeFinancialSummary(customer, confirmedTx, advances, collections)
        assertEquals(BigDecimal("420.00"), summary.totalMilkAmount)
        assertEquals(BigDecimal("120.00"), summary.totalPayments)
        assertEquals(BigDecimal("300.00"), summary.outstandingPayableBalance)
        assertEquals(BigDecimal("350.00"), summary.remainingAdvanceBalance)
        assertEquals(1, summary.pendingMilkCount)
        assertEquals(8.0, summary.pendingMilkLiters, 0.001)
        assertEquals(BigDecimal("0.00"), summary.pendingMilkAmount)
    }

    @Test
    fun `date range resolver handles all standard filter presets accurately`() {
        val today = "2026-11-25" // Wednesday
        assertEquals(null to null, LedgerValidation.resolveDateRange(LedgerDateFilter.ALL, todayIso = today))
        assertEquals("2026-11-25" to "2026-11-25", LedgerValidation.resolveDateRange(LedgerDateFilter.TODAY, todayIso = today))
        assertEquals("2026-11-23" to "2026-11-25", LedgerValidation.resolveDateRange(LedgerDateFilter.THIS_WEEK, todayIso = today))
        assertEquals("2026-11-01" to "2026-11-25", LedgerValidation.resolveDateRange(LedgerDateFilter.THIS_MONTH, todayIso = today))
        assertEquals("2026-10-01" to "2026-10-31", LedgerValidation.resolveDateRange(LedgerDateFilter.PREVIOUS_MONTH, todayIso = today))
        assertEquals(
            "2026-11-10" to "2026-11-20",
            LedgerValidation.resolveDateRange(LedgerDateFilter.CUSTOM, "2026-11-10", "2026-11-20", todayIso = today)
        )
    }
}
