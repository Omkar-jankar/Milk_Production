package com.omkar.dairy

import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateChart
import com.omkar.dairy.domain.model.RateChartStatus
import com.omkar.dairy.domain.model.RateEntry
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateError
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.domain.usecase.RateValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class RateChartUnitTest {

    private fun sampleChart(
        id: Long = 1L,
        milkType: MilkType = MilkType.COW,
        effectiveFrom: String = "2026-11-01",
        effectiveTo: String? = null,
        version: Int = 1,
        status: RateChartStatus = RateChartStatus.ACTIVE
    ) = RateChart(
        rateChartId = id,
        chartName = "${milkType.name} Chart",
        milkType = milkType,
        effectiveFrom = effectiveFrom,
        effectiveTo = effectiveTo,
        chartVersion = version,
        status = status,
        isLockedUsed = false,
        parentChartId = null,
        remarks = null,
        createdBy = "Owner",
        updatedBy = "Owner",
        createdAt = 100L,
        updatedAt = 100L
    )

    private fun exactEntry(
        id: Long,
        chartId: Long = 1L,
        milkType: MilkType = MilkType.COW,
        fat: String,
        snf: String,
        rate: String,
        effectiveFrom: String = "2026-11-01",
        status: RateEntryStatus = RateEntryStatus.ACTIVE
    ) = RateEntry(
        rateEntryId = id,
        rateChartId = chartId,
        milkType = milkType,
        entryMode = RateEntryMode.EXACT,
        fatValue = BigDecimal(fat),
        snfValue = BigDecimal(snf),
        fatMin = null,
        fatMax = null,
        snfMin = null,
        snfMax = null,
        ratePerLiter = BigDecimal(rate),
        effectiveFrom = effectiveFrom,
        remarks = null,
        status = status,
        createdBy = "Owner",
        updatedBy = "Owner",
        createdAt = 100L,
        updatedAt = 100L
    )

    private fun slabEntry(
        id: Long,
        chartId: Long = 1L,
        milkType: MilkType = MilkType.COW,
        fMin: String,
        fMax: String,
        sMin: String,
        sMax: String,
        rate: String,
        effectiveFrom: String = "2026-11-01",
        status: RateEntryStatus = RateEntryStatus.ACTIVE
    ) = RateEntry(
        rateEntryId = id,
        rateChartId = chartId,
        milkType = milkType,
        entryMode = RateEntryMode.SLAB,
        fatValue = null,
        snfValue = null,
        fatMin = BigDecimal(fMin),
        fatMax = BigDecimal(fMax),
        snfMin = BigDecimal(sMin),
        snfMax = BigDecimal(sMax),
        ratePerLiter = BigDecimal(rate),
        effectiveFrom = effectiveFrom,
        remarks = null,
        status = status,
        createdBy = "Owner",
        updatedBy = "Owner",
        createdAt = 100L,
        updatedAt = 100L
    )

    @Test
    fun `chart validation rejects blank name BOTH milk type and inverted dates`() {
        assertEquals(
            RateError.CHART_NAME_REQUIRED,
            RateValidation.validateChartInputs("  ", MilkType.COW, "2026-11-01", null)
        )
        assertEquals(
            RateError.INVALID_MILK_TYPE,
            RateValidation.validateChartInputs("Both Chart", MilkType.BOTH, "2026-11-01", null)
        )
        assertEquals(
            RateError.EFFECTIVE_TO_BEFORE_FROM,
            RateValidation.validateChartInputs("Cow Chart", MilkType.COW, "2026-11-10", "2026-11-05")
        )
        assertNull(
            RateValidation.validateChartInputs("Cow Chart", MilkType.COW, "2026-11-01", "2026-11-30")
        )
    }

    @Test
    fun `entry validation rejects negative fat snf zero rate and inverted ranges`() {
        assertEquals(
            RateError.NEGATIVE_FAT,
            RateValidation.validateEntryInputs(
                MilkType.COW, RateEntryMode.EXACT,
                "-1.0", "8.5", "", "", "", "", "38.00", "2026-11-01"
            )
        )
        assertEquals(
            RateError.NEGATIVE_SNF,
            RateValidation.validateEntryInputs(
                MilkType.COW, RateEntryMode.EXACT,
                "4.0", "-8.0", "", "", "", "", "38.00", "2026-11-01"
            )
        )
        assertEquals(
            RateError.NEGATIVE_OR_ZERO_RATE,
            RateValidation.validateEntryInputs(
                MilkType.COW, RateEntryMode.EXACT,
                "4.0", "8.5", "", "", "", "", "0", "2026-11-01"
            )
        )
        assertEquals(
            RateError.INVALID_FAT_RANGE,
            RateValidation.validateEntryInputs(
                MilkType.BUFFALO, RateEntryMode.SLAB,
                "", "", "7.0", "6.0", "8.5", "9.5", "55.00", "2026-11-01"
            )
        )
        assertEquals(
            RateError.INVALID_SNF_RANGE,
            RateValidation.validateEntryInputs(
                MilkType.BUFFALO, RateEntryMode.SLAB,
                "", "", "6.0", "7.0", "9.5", "8.5", "55.00", "2026-11-01"
            )
        )
    }

    @Test
    fun `duplicate exact entries and overlapping slab ranges are rejected`() {
        val existingExact = exactEntry(1L, fat = "4.20", snf = "8.5", rate = "38.00")
        val duplicateExact = exactEntry(0L, fat = "4.2", snf = "8.50", rate = "39.00")
        assertEquals(
            RateError.DUPLICATE_RATE_ENTRY,
            RateValidation.findEntryConflict(duplicateExact, listOf(existingExact))
        )

        val existingSlab = slabEntry(2L, fMin = "4.0", fMax = "4.5", sMin = "8.2", sMax = "8.8", rate = "40.00")
        val overlappingSlab = slabEntry(0L, fMin = "4.4", fMax = "5.0", sMin = "8.5", sMax = "9.0", rate = "42.00")
        assertEquals(
            RateError.OVERLAPPING_RATE_RANGE,
            RateValidation.findEntryConflict(overlappingSlab, listOf(existingSlab))
        )

        val exactInsideSlab = exactEntry(0L, fat = "4.3", snf = "8.6", rate = "41.00")
        assertEquals(
            RateError.OVERLAPPING_RATE_RANGE,
            RateValidation.findEntryConflict(exactInsideSlab, listOf(existingSlab))
        )

        val disjointSlab = slabEntry(0L, fMin = "4.6", fMax = "5.0", sMin = "8.2", sMax = "8.8", rate = "43.00")
        assertNull(RateValidation.findEntryConflict(disjointSlab, listOf(existingSlab)))
    }

    @Test
    fun `cow and buffalo charts remain completely isolated with exact and slab matching`() {
        val cowChart = sampleChart(id = 1L, milkType = MilkType.COW, effectiveFrom = "2026-11-01")
        val buffaloChart = sampleChart(id = 2L, milkType = MilkType.BUFFALO, effectiveFrom = "2026-11-01")

        val cowEntries = listOf(
            exactEntry(10L, chartId = 1L, milkType = MilkType.COW, fat = "4.2", snf = "8.5", rate = "38.50")
        )
        val buffaloEntries = listOf(
            slabEntry(20L, chartId = 2L, milkType = MilkType.BUFFALO, fMin = "6.0", fMax = "6.5", sMin = "8.8", sMax = "9.2", rate = "56.75")
        )
        val map = mapOf(1L to cowEntries, 2L to buffaloEntries)

        val cowLookup = RateValidation.resolveRate(
            milkType = MilkType.COW,
            collectionDate = "2026-11-24",
            fat = 4.2,
            snf = 8.5,
            activeChartsForDate = listOf(cowChart, buffaloChart),
            entriesByChartId = map
        )
        assertTrue(cowLookup is RateLookupResult.Calculated)
        val calcCow = cowLookup as RateLookupResult.Calculated
        assertEquals(BigDecimal("38.50"), calcCow.ratePerLiter)
        assertEquals(BigDecimal("385.00"), CollectionMoneyCalculator.calculateTotal(10.0, calcCow.ratePerLiter))

        // Cow Fat/SNF must NEVER match Buffalo chart
        val cowMissedOnBuffalo = RateValidation.resolveRate(
            milkType = MilkType.BUFFALO,
            collectionDate = "2026-11-24",
            fat = 4.2,
            snf = 8.5,
            activeChartsForDate = listOf(cowChart, buffaloChart),
            entriesByChartId = map
        )
        assertEquals(
            RatePendingReason.NO_MATCHING_ENTRY,
            (cowMissedOnBuffalo as RateLookupResult.Pending).reason
        )

        // Buffalo slab exact boundary hit
        val buffaloLookup = RateValidation.resolveRate(
            milkType = MilkType.BUFFALO,
            collectionDate = "2026-11-24",
            fat = 6.5,
            snf = 9.0,
            activeChartsForDate = listOf(cowChart, buffaloChart),
            entriesByChartId = map
        )
        assertTrue(buffaloLookup is RateLookupResult.Calculated)
        assertEquals(BigDecimal("56.75"), (buffaloLookup as RateLookupResult.Calculated).ratePerLiter)
    }

    @Test
    fun `resolver never interpolates missing values and rejects ambiguous overlapping config`() {
        val chart = sampleChart(id = 1L, milkType = MilkType.COW, effectiveFrom = "2026-11-10")
        val entryA = exactEntry(1L, chartId = 1L, fat = "4.0", snf = "8.0", rate = "35.00")
        val entryB = exactEntry(2L, chartId = 1L, fat = "5.0", snf = "8.0", rate = "45.00")

        // Between 4.0 and 5.0 (4.5) must NOT interpolate -> Pending
        val noInterp = RateValidation.resolveRate(
            milkType = MilkType.COW,
            collectionDate = "2026-11-15",
            fat = 4.5,
            snf = 8.0,
            activeChartsForDate = listOf(chart),
            entriesByChartId = mapOf(1L to listOf(entryA, entryB))
        )
        assertEquals(RatePendingReason.NO_MATCHING_ENTRY, (noInterp as RateLookupResult.Pending).reason)

        // Before effectiveFrom -> NO_ACTIVE_CHART_FOR_DATE
        val beforeEffective = RateValidation.resolveRate(
            milkType = MilkType.COW,
            collectionDate = "2026-11-05",
            fat = 4.0,
            snf = 8.0,
            activeChartsForDate = listOf(chart),
            entriesByChartId = mapOf(1L to listOf(entryA))
        )
        assertEquals(RatePendingReason.NO_ACTIVE_CHART_FOR_DATE, (beforeEffective as RateLookupResult.Pending).reason)

        // Ambiguous overlapping entries inside chart -> AMBIGUOUS_CONFIGURATION
        val dupA = slabEntry(3L, chartId = 1L, fMin = "4.0", fMax = "4.5", sMin = "8.0", sMax = "8.5", rate = "36.00")
        val dupB = slabEntry(4L, chartId = 1L, fMin = "4.2", fMax = "4.8", sMin = "8.2", sMax = "8.7", rate = "37.00")
        val ambiguous = RateValidation.resolveRate(
            milkType = MilkType.COW,
            collectionDate = "2026-11-15",
            fat = 4.3,
            snf = 8.3,
            activeChartsForDate = listOf(chart),
            entriesByChartId = mapOf(1L to listOf(dupA, dupB))
        )
        assertEquals(RatePendingReason.AMBIGUOUS_CONFIGURATION, (ambiguous as RateLookupResult.Pending).reason)
    }
}
