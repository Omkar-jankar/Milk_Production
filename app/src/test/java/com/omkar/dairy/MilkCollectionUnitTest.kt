package com.omkar.dairy

import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.domain.model.CollectionError
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CollectionValidationConfig
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RateLookupRequest
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.UnconfiguredRateProvider
import com.omkar.dairy.domain.usecase.CollectionValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class MilkCollectionUnitTest {

    private fun sampleCustomer(
        milkType: MilkType = MilkType.BOTH,
        status: CustomerStatus = CustomerStatus.ACTIVE
    ) = Customer(
        customerId = 1L,
        customerCode = "CUST-00001",
        customerName = "Ramesh Patil",
        mobileNumber = "9876543210",
        normalizedMobileNumber = "9876543210",
        village = "Shirur",
        fullAddress = null,
        milkType = milkType,
        accountStartDate = "2026-11-24",
        status = status,
        remarks = null,
        createdAt = 100L,
        updatedAt = 100L
    )

    @Test
    fun `big decimal money calculator preserves exact currency rounding and excludes nulls`() {
        val total = CollectionMoneyCalculator.calculateTotal(
            liters = 12.35,
            ratePerLiter = BigDecimal("45.55")
        )
        assertEquals(BigDecimal("562.54"), total)

        val sum = CollectionMoneyCalculator.sumAmounts(
            listOf(BigDecimal("100.10"), null, BigDecimal("200.25"))
        )
        assertEquals(BigDecimal("300.35"), sum)
        assertEquals("₹300.35", CollectionMoneyCalculator.formatCurrency(sum))
    }

    @Test
    fun `unconfigured rate provider returns pending without inventing prices`() = runBlocking {
        val provider = UnconfiguredRateProvider()
        val result = provider.lookupRate(
            RateLookupRequest(
                collectionDate = "2026-11-24",
                session = CollectionSession.MORNING,
                milkType = MilkType.COW,
                fat = 4.2,
                snf = 8.4
            )
        )
        assertTrue(result is RateLookupResult.Pending)
    }

    @Test
    fun `milk type eligibility enforces customer registration setting`() {
        assertTrue(CollectionValidation.isMilkTypeAllowedForCustomer(MilkType.COW, MilkType.COW))
        assertFalse(CollectionValidation.isMilkTypeAllowedForCustomer(MilkType.COW, MilkType.BUFFALO))
        assertFalse(CollectionValidation.isMilkTypeAllowedForCustomer(MilkType.BUFFALO, MilkType.COW))
        assertTrue(CollectionValidation.isMilkTypeAllowedForCustomer(MilkType.BUFFALO, MilkType.BUFFALO))
        assertTrue(CollectionValidation.isMilkTypeAllowedForCustomer(MilkType.BOTH, MilkType.COW))
        assertTrue(CollectionValidation.isMilkTypeAllowedForCustomer(MilkType.BOTH, MilkType.BUFFALO))
        assertFalse(CollectionValidation.isMilkTypeAllowedForCustomer(MilkType.BOTH, MilkType.BOTH))
    }

    @Test
    fun `collection validation checks inactive customer future date positive decimals and configurable bounds`() {
        val today = "2026-11-24"
        val future = "2026-11-25"
        val config = CollectionValidationConfig()

        // Inactive customer rejected on add
        assertEquals(
            CollectionError.CUSTOMER_INACTIVE,
            CollectionValidation.validateInputs(
                customer = sampleCustomer(status = CustomerStatus.INACTIVE),
                isEditMode = false,
                collectionDateIso = today,
                todayIso = today,
                selectedMilkType = MilkType.COW,
                litersRaw = "5.0",
                fatRaw = "4.0",
                snfRaw = "8.5",
                config = config
            )
        )

        // Future date blocked by default, allowed when configured
        assertEquals(
            CollectionError.FUTURE_DATE_NOT_ALLOWED,
            CollectionValidation.validateInputs(
                customer = sampleCustomer(),
                isEditMode = false,
                collectionDateIso = future,
                todayIso = today,
                selectedMilkType = MilkType.COW,
                litersRaw = "5.0",
                fatRaw = "4.0",
                snfRaw = "8.5",
                config = config
            )
        )
        assertNull(
            CollectionValidation.validateInputs(
                customer = sampleCustomer(),
                isEditMode = false,
                collectionDateIso = future,
                todayIso = today,
                selectedMilkType = MilkType.COW,
                litersRaw = "5.0",
                fatRaw = "4.0",
                snfRaw = "8.5",
                config = config.copy(allowFutureCollectionDate = true)
            )
        )

        // Zero / negative values rejected
        assertEquals(
            CollectionError.INVALID_LITERS,
            CollectionValidation.validateInputs(
                customer = sampleCustomer(),
                isEditMode = false,
                collectionDateIso = today,
                todayIso = today,
                selectedMilkType = MilkType.COW,
                litersRaw = "0",
                fatRaw = "4.0",
                snfRaw = "8.5",
                config = config
            )
        )

        // Configurable Fat/SNF range enforced when set
        val boundedConfig = config.copy(minFatLimit = 3.0, maxFatLimit = 9.0, minSnfLimit = 7.5, maxSnfLimit = 9.5)
        assertEquals(
            CollectionError.FAT_OUT_OF_RANGE,
            CollectionValidation.validateInputs(
                customer = sampleCustomer(),
                isEditMode = false,
                collectionDateIso = today,
                todayIso = today,
                selectedMilkType = MilkType.COW,
                litersRaw = "5.0",
                fatRaw = "2.5",
                snfRaw = "8.5",
                config = boundedConfig
            )
        )
        assertEquals(
            CollectionError.SNF_OUT_OF_RANGE,
            CollectionValidation.validateInputs(
                customer = sampleCustomer(),
                isEditMode = false,
                collectionDateIso = today,
                todayIso = today,
                selectedMilkType = MilkType.COW,
                litersRaw = "5.0",
                fatRaw = "4.5",
                snfRaw = "10.0",
                config = boundedConfig
            )
        )
    }

    @Test
    fun `indian date formatter converts yyyy-MM-dd to dd-MM-yyyy and checks future date`() {
        assertEquals("24/11/2026", DateTimeFormatterUtil.formatIndianDate("2026-11-24"))
        assertTrue(DateTimeFormatterUtil.isFutureIsoDate("2026-11-25", "2026-11-24"))
        assertFalse(DateTimeFormatterUtil.isFutureIsoDate("2026-11-24", "2026-11-24"))
        assertEquals("2026-11-23", DateTimeFormatterUtil.shiftIsoDate("2026-11-24", -1))
    }

    @Test
    fun `summary computation separates confirmed totals from pending records accurately`() {
        val entries = listOf(
            MilkCollection(
                collectionId = 1L,
                customerId = 1L,
                customerCodeSnapshot = "CUST-00001",
                customerNameSnapshot = "A",
                mobileNumberSnapshot = "9876543210",
                collectionDate = "2026-11-24",
                session = CollectionSession.MORNING,
                milkType = MilkType.COW,
                liters = 10.0,
                fat = 4.2,
                snf = 8.4,
                ratePerLiter = BigDecimal("40.00"),
                totalAmount = BigDecimal("400.00"),
                rateStatus = RateStatus.CALCULATED,
                rateSourceId = "TEST",
                calculationVersion = "1",
                createdAt = 1L,
                modifiedAt = 1L
            ),
            MilkCollection(
                collectionId = 2L,
                customerId = 2L,
                customerCodeSnapshot = "CUST-00002",
                customerNameSnapshot = "B",
                mobileNumberSnapshot = "9876543211",
                collectionDate = "2026-11-24",
                session = CollectionSession.EVENING,
                milkType = MilkType.BUFFALO,
                liters = 5.5,
                fat = 6.5,
                snf = 9.0,
                ratePerLiter = null,
                totalAmount = null,
                rateStatus = RateStatus.PENDING,
                rateSourceId = null,
                calculationVersion = null,
                createdAt = 2L,
                modifiedAt = 2L
            )
        )

        val summary = MilkCollectionRepositoryImpl.computeSummary(entries)
        assertEquals(2, summary.totalEntries)
        assertEquals(15.5, summary.totalLiters, 0.001)
        assertEquals(10.0, summary.cowLiters, 0.001)
        assertEquals(5.5, summary.buffaloLiters, 0.001)
        assertEquals(10.0, summary.morningLiters, 0.001)
        assertEquals(5.5, summary.eveningLiters, 0.001)
        assertEquals(1, summary.calculatedCount)
        assertEquals(1, summary.pendingRateCount)
        assertEquals(BigDecimal("400.00"), summary.confirmedTotalAmount)
    }
}
