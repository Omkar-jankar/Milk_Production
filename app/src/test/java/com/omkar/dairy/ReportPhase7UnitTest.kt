package com.omkar.dairy

import com.omkar.dairy.domain.model.AdvanceAdjustment
import com.omkar.dairy.domain.model.AdvanceAdjustmentKind
import com.omkar.dairy.domain.model.AdvanceStatus
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.LedgerSourceType
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReportDateError
import com.omkar.dairy.domain.model.ReportDatePreset
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.domain.usecase.LedgerValidation
import com.omkar.dairy.domain.usecase.ReportCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ReportPhase7UnitTest {

    private fun customer(id: Long, code: String, name: String) = Customer(
        customerId = id,
        customerCode = code,
        customerName = name,
        mobileNumber = "982200000$id",
        normalizedMobileNumber = "982200000$id",
        village = "बारामती",
        fullAddress = null,
        milkType = MilkType.BOTH,
        accountStartDate = "2026-01-01",
        status = CustomerStatus.ACTIVE,
        remarks = null,
        createdAt = 1_000L,
        updatedAt = 1_000L
    )

    private fun collection(
        id: Long,
        customerId: Long,
        date: String,
        session: CollectionSession,
        milkType: MilkType,
        liters: Double,
        fat: Double,
        snf: Double,
        rate: String?,
        amount: String?,
        status: RateStatus = if (amount != null) RateStatus.CALCULATED else RateStatus.PENDING
    ) = MilkCollection(
        collectionId = id,
        customerId = customerId,
        customerCodeSnapshot = "CUST-$customerId",
        customerNameSnapshot = "Customer $customerId",
        mobileNumberSnapshot = "982200000$customerId",
        collectionDate = date,
        session = session,
        milkType = milkType,
        liters = liters,
        fat = fat,
        snf = snf,
        ratePerLiter = rate?.let(::BigDecimal),
        totalAmount = amount?.let(::BigDecimal),
        rateStatus = status,
        rateSourceId = if (status == RateStatus.CALCULATED) "RATE-1" else null,
        calculationVersion = "1",
        pendingReason = if (status == RateStatus.PENDING) RatePendingReason.NO_MATCHING_ENTRY else null,
        createdAt = id * 100L,
        modifiedAt = id * 100L
    )

    private fun tx(
        id: Long,
        customerId: Long,
        date: String,
        type: LedgerTransactionType,
        credit: String = "0.00",
        debit: String = "0.00",
        mode: PaymentMode? = null,
        status: LedgerTransactionStatus = LedgerTransactionStatus.POSTED,
        sourceId: Long? = null
    ): LedgerTransaction {
        val cr = BigDecimal(credit)
        val dr = BigDecimal(debit)
        return LedgerTransaction(
            transactionId = id,
            customerId = customerId,
            transactionDate = date,
            transactionType = type,
            creditAmount = cr,
            debitAmount = dr,
            description = type.name,
            sourceType = LedgerSourceType.PAYMENT,
            sourceId = sourceId,
            referenceNumber = if (type == LedgerTransactionType.PAYMENT) "REF-$id" else null,
            paymentMode = mode,
            paymentType = if (type == LedgerTransactionType.PAYMENT) PaymentType.REGULAR_PAYMENT else null,
            status = status,
            reversedTransactionId = null,
            remarks = null,
            createdAt = id * 100L,
            updatedAt = id * 100L
        )
    }

    @Test
    fun `daily report separates quadrants and excludes rate pending from confirmed totals`() {
        val collections = listOf(
            collection(1, 1, "2026-11-15", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5, "40.00", "400.00"),
            collection(2, 1, "2026-11-15", CollectionSession.EVENING, MilkType.COW, 5.0, 4.2, 8.6, "42.00", "210.00"),
            collection(3, 2, "2026-11-15", CollectionSession.MORNING, MilkType.BUFFALO, 8.0, 7.0, 9.0, "60.00", "480.00"),
            collection(4, 2, "2026-11-15", CollectionSession.EVENING, MilkType.BUFFALO, 4.0, 6.5, 8.8, null, null, RateStatus.PENDING),
            collection(5, 1, "2026-11-14", CollectionSession.MORNING, MilkType.COW, 20.0, 4.0, 8.5, "40.00", "800.00")
        )

        val daily = ReportCalculator.computeDailyReport("2026-11-15", "2026-11-15", collections)

        assertEquals(15.0, daily.cowLiters, 0.001)
        assertEquals(12.0, daily.buffaloLiters, 0.001)
        assertEquals(18.0, daily.morningLiters, 0.001)
        assertEquals(9.0, daily.eveningLiters, 0.001)
        assertEquals(27.0, daily.totalLiters, 0.001)
        assertEquals(BigDecimal("1090.00"), daily.confirmedMilkAmount)
        assertEquals(1, daily.pendingRateCount)
        assertEquals(4.0, daily.pendingRateLiters, 0.001)

        assertEquals(10.0, daily.cowMorning.liters, 0.001)
        assertEquals(BigDecimal("400.00"), daily.cowMorning.confirmedAmount)
        assertEquals(5.0, daily.cowEvening.liters, 0.001)
        assertEquals(8.0, daily.buffaloMorning.liters, 0.001)
        assertEquals(4.0, daily.buffaloEvening.liters, 0.001)
        assertEquals(BigDecimal("0.00"), daily.buffaloEvening.confirmedAmount)
        assertEquals(1, daily.dailyTrend.size)
    }

    @Test
    fun `monthly and yearly reports aggregate accurately across all 12 months`() {
        val c1 = customer(1, "CUST-00001", "राम पाटील")
        val collections = listOf(
            collection(1, 1, "2026-01-10", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5, "40.00", "400.00"),
            collection(2, 1, "2026-11-10", CollectionSession.MORNING, MilkType.BUFFALO, 5.0, 7.0, 9.0, "60.00", "300.00"),
            collection(3, 1, "2026-11-12", CollectionSession.EVENING, MilkType.COW, 10.0, 4.0, 8.5, "45.00", "450.00")
        )
        val txs = listOf(
            tx(1, 1, "2026-01-10", LedgerTransactionType.MILK_EARNING, credit = "400.00"),
            tx(2, 1, "2026-11-10", LedgerTransactionType.MILK_EARNING, credit = "300.00"),
            tx(3, 1, "2026-11-12", LedgerTransactionType.MILK_EARNING, credit = "450.00"),
            tx(4, 1, "2026-11-15", LedgerTransactionType.PAYMENT, debit = "500.00", mode = PaymentMode.CASH)
        )

        val monthly = ReportCalculator.computeMonthlyReport(
            month = 11,
            year = 2026,
            collectionsInMonth = collections,
            transactionsInMonth = txs,
            advancesInMonth = emptyList(),
            allCustomers = listOf(c1),
            allTransactions = txs,
            allAdvances = emptyList(),
            allCollections = collections
        )
        assertEquals(10.0, monthly.cowLiters, 0.001)
        assertEquals(5.0, monthly.buffaloLiters, 0.001)
        assertEquals(15.0, monthly.totalLiters, 0.001)
        assertEquals(BigDecimal("750.00"), monthly.confirmedMilkAmount)
        assertEquals(BigDecimal("500.00"), monthly.paymentsReceived)
        assertEquals(BigDecimal("650.00"), monthly.totalOutstandingPayable)
        assertEquals(2, monthly.dayWiseSummaries.size)

        val yearly = ReportCalculator.computeYearlyReport(
            year = 2026,
            collectionsInYear = collections,
            transactionsInYear = txs,
            advancesInYear = emptyList(),
            allCustomers = listOf(c1),
            allTransactions = txs,
            allAdvances = emptyList(),
            allCollections = collections
        )
        assertEquals(12, yearly.monthWiseComparisons.size)
        assertEquals(25.0, yearly.totalLiters, 0.001)
        assertEquals(BigDecimal("1150.00"), yearly.confirmedMilkAmount)
        assertEquals(BigDecimal("500.00"), yearly.totalPayments)
        assertEquals(BigDecimal("650.00"), yearly.totalOutstandingPayable)
    }

    @Test
    fun `cow vs buffalo and morning vs evening reports never cross contaminate`() {
        val collections = listOf(
            collection(1, 1, "2026-11-01", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5, "40.00", "400.00"),
            collection(2, 1, "2026-11-01", CollectionSession.EVENING, MilkType.BUFFALO, 6.0, 7.0, 9.0, "60.00", "360.00")
        )

        val cow = ReportCalculator.computeMilkTypeReport(MilkType.COW, "2026-11-01", "2026-11-30", collections)
        val buffalo = ReportCalculator.computeMilkTypeReport(MilkType.BUFFALO, "2026-11-01", "2026-11-30", collections)
        assertEquals(10.0, cow.totalLiters, 0.001)
        assertEquals(BigDecimal("400.00"), cow.confirmedMilkAmount)
        assertEquals(6.0, buffalo.totalLiters, 0.001)
        assertEquals(BigDecimal("360.00"), buffalo.confirmedMilkAmount)

        val morning = ReportCalculator.computeSessionReport(CollectionSession.MORNING, "2026-11-01", "2026-11-30", collections)
        val evening = ReportCalculator.computeSessionReport(CollectionSession.EVENING, "2026-11-01", "2026-11-30", collections)
        assertEquals(10.0, morning.cowLiters, 0.001)
        assertEquals(0.0, morning.buffaloLiters, 0.001)
        assertEquals(0.0, evening.cowLiters, 0.001)
        assertEquals(6.0, evening.buffaloLiters, 0.001)
    }

    @Test
    fun `payment report deduplicates transaction ids and excludes reversed or non-payment transactions`() {
        val c1 = customer(1, "CUST-00001", "सुरेश")
        val p1 = tx(10, 1, "2026-11-10", LedgerTransactionType.PAYMENT, debit = "500.00", mode = PaymentMode.UPI)
        val p1Dup = p1.copy()
        val p2Reversed = tx(11, 1, "2026-11-11", LedgerTransactionType.PAYMENT, debit = "999.00", mode = PaymentMode.CASH, status = LedgerTransactionStatus.REVERSED)
        val advGiven = tx(12, 1, "2026-11-11", LedgerTransactionType.ADVANCE_GIVEN, debit = "300.00", mode = PaymentMode.CASH)
        val p3 = tx(13, 1, "2026-11-12", LedgerTransactionType.PAYMENT, debit = "250.00", mode = PaymentMode.CASH)

        val payReport = ReportCalculator.computePaymentReport(
            startDate = "2026-11-01",
            endDate = "2026-11-30",
            transactionsInRange = listOf(p1, p1Dup, p2Reversed, advGiven, p3),
            customersById = mapOf(1L to c1)
        )

        assertEquals(2, payReport.paymentCount)
        assertEquals(BigDecimal("750.00"), payReport.totalPaymentAmount)
        assertEquals(2, payReport.modeTotals.size)
        assertEquals(2, payReport.dateTotals.size)
    }

    @Test
    fun `customer wise and outstanding reports reconcile strictly with LedgerValidation and keep advances separate`() {
        val c1 = customer(1, "CUST-00001", "अजय")
        val collections = listOf(
            collection(1, 1, "2026-11-05", CollectionSession.MORNING, MilkType.COW, 20.0, 4.0, 8.5, "50.00", "1000.00")
        )
        val adv = CustomerAdvance(
            advanceId = 1L,
            customerId = 1L,
            customerName = c1.customerName,
            customerCode = c1.customerCode,
            advanceDate = "2026-11-06",
            originalAmount = BigDecimal("500.00"),
            remainingAmount = BigDecimal("300.00"),
            purpose = "खाद्य",
            paymentMode = PaymentMode.CASH,
            referenceNumber = null,
            status = AdvanceStatus.PARTIALLY_ADJUSTED,
            remarks = null,
            createdAt = 100L,
            updatedAt = 200L
        )
        val adj = AdvanceAdjustment(
            adjustmentId = 1L,
            advanceId = 1L,
            customerId = 1L,
            adjustmentDate = "2026-11-07",
            adjustmentAmount = BigDecimal("200.00"),
            adjustmentKind = AdvanceAdjustmentKind.BILL_ADJUSTMENT,
            targetTransactionId = 3L,
            remarks = null,
            createdAt = 250L
        )
        val txs = listOf(
            tx(1, 1, "2026-11-05", LedgerTransactionType.MILK_EARNING, credit = "1000.00"),
            tx(2, 1, "2026-11-06", LedgerTransactionType.ADVANCE_GIVEN, debit = "500.00", mode = PaymentMode.CASH, sourceId = 1L),
            tx(3, 1, "2026-11-07", LedgerTransactionType.ADVANCE_ADJUSTMENT, debit = "200.00", sourceId = 1L),
            tx(4, 1, "2026-11-08", LedgerTransactionType.PAYMENT, debit = "300.00", mode = PaymentMode.PHONEPE)
        )

        val expectedSummary = LedgerValidation.computeFinancialSummary(c1, txs, listOf(adv), collections)
        assertEquals(BigDecimal("500.00"), expectedSummary.outstandingPayableBalance)
        assertEquals(BigDecimal("300.00"), expectedSummary.remainingAdvanceBalance)

        val custReport = ReportCalculator.computeCustomerWiseReport(
            customer = c1,
            startDate = "2026-11-01",
            endDate = "2026-11-30",
            allCustomerTransactions = txs,
            allCustomerAdvances = listOf(adv),
            allCustomerCollections = collections
        )
        assertEquals(expectedSummary.outstandingPayableBalance, custReport.milkPayableBalance)
        assertEquals(expectedSummary.remainingAdvanceBalance, custReport.advanceOutstandingBalance)

        val outstanding = ReportCalculator.computeOutstandingReport(
            allCustomers = listOf(c1),
            allTransactions = txs,
            allAdvances = listOf(adv),
            allCollections = collections
        )
        assertEquals(BigDecimal("500.00"), outstanding.totalRemainingMilkPayable)
        assertEquals(BigDecimal("300.00"), outstanding.totalRemainingAdvanceBalance)

        val advReport = ReportCalculator.computeAdvanceReport(
            startDate = "2026-11-01",
            endDate = "2026-11-30",
            advances = listOf(adv),
            adjustments = listOf(adj),
            allTransactions = txs,
            customersById = mapOf(1L to c1)
        )
        assertEquals(BigDecimal("500.00"), advReport.totalAdvanceGiven)
        assertEquals(BigDecimal("200.00"), advReport.totalAdvanceAdjusted)
        assertEquals(BigDecimal("0.00"), advReport.totalAdvanceReturned)
        assertEquals(BigDecimal("300.00"), advReport.totalRemainingAdvance)

        val financial = ReportCalculator.computeFinancialSummary(
            startDate = "2026-11-01",
            endDate = "2026-11-30",
            collectionsInRange = collections,
            transactionsInRange = txs,
            advancesInRange = listOf(adv),
            adjustmentsInRange = listOf(adj),
            allTransactions = txs,
            customersById = mapOf(1L to c1)
        )
        assertEquals(BigDecimal("1000.00"), financial.totalConfirmedMilkAmount)
        assertEquals(BigDecimal("300.00"), financial.totalPaymentsReceived)
        assertEquals(BigDecimal("500.00"), financial.totalAdvancesReceived)
        assertFalse(financial.hasExpenseRecords)
        assertNull(financial.totalExpenses)
        assertNull(financial.netProfit)
    }

    @Test
    fun `date presets resolve local calendar dates accurately and validate custom ranges`() {
        assertEquals("2026-03-01" to "2026-03-01", ReportCalculator.resolvePresetDateRange(ReportDatePreset.TODAY, todayIso = "2026-03-01"))
        assertEquals("2026-02-28" to "2026-02-28", ReportCalculator.resolvePresetDateRange(ReportDatePreset.YESTERDAY, todayIso = "2026-03-01"))
        assertEquals("2026-02-23" to "2026-03-01", ReportCalculator.resolvePresetDateRange(ReportDatePreset.THIS_WEEK, todayIso = "2026-03-01"))
        assertEquals("2026-03-01" to "2026-03-15", ReportCalculator.resolvePresetDateRange(ReportDatePreset.THIS_MONTH, todayIso = "2026-03-15"))
        assertEquals("2024-02-01" to "2024-02-29", ReportCalculator.resolvePresetDateRange(ReportDatePreset.PREVIOUS_MONTH, todayIso = "2024-03-10"))
        assertEquals("2026-01-01" to "2026-03-15", ReportCalculator.resolvePresetDateRange(ReportDatePreset.THIS_YEAR, todayIso = "2026-03-15"))

        assertEquals(ReportDateError.INVALID_START_DATE, ReportCalculator.validateDateRange("2026-13-01", "2026-03-15"))
        assertEquals(ReportDateError.INVALID_END_DATE, ReportCalculator.validateDateRange("2026-03-01", "bad"))
        assertEquals(ReportDateError.START_AFTER_END, ReportCalculator.validateDateRange("2026-03-20", "2026-03-15"))
        assertNull(ReportCalculator.validateDateRange("2026-03-01", "2026-03-15"))
    }

    @Test
    fun `empty database states produce zero balances and empty lists safely`() {
        val daily = ReportCalculator.computeDailyReport("2026-11-15", "2026-11-15", emptyList())
        assertEquals(0.0, daily.totalLiters, 0.001)
        assertEquals(0.0, daily.avgFat, 0.001)
        assertEquals(BigDecimal("0.00"), daily.confirmedMilkAmount)
        assertTrue(daily.collections.isEmpty())

        val pay = ReportCalculator.computePaymentReport("2026-11-01", "2026-11-30", emptyList(), emptyMap())
        assertEquals(0, pay.paymentCount)
        assertEquals(BigDecimal("0.00"), pay.totalPaymentAmount)
        assertTrue(pay.modeTotals.isEmpty())

        val out = ReportCalculator.computeOutstandingReport(emptyList(), emptyList(), emptyList(), emptyList())
        assertEquals(BigDecimal("0.00"), out.totalRemainingMilkPayable)
        assertEquals(BigDecimal("0.00"), out.totalRemainingAdvanceBalance)
        assertTrue(out.milkPayableRows.isEmpty())
    }
}
