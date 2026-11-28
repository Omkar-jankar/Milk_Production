package com.omkar.dairy.domain.usecase

import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateChart
import com.omkar.dairy.domain.model.RateChartStatus
import com.omkar.dairy.domain.model.RateEntry
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateError
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode

object RateValidation {

    fun parseDecimal(raw: String): BigDecimal? {
        val clean = raw.trim().replace(",", ".")
        if (clean.isEmpty()) return null
        return runCatching { BigDecimal(clean) }.getOrNull()
    }

    fun validateChartInputs(
        chartName: String,
        milkType: MilkType,
        effectiveFrom: String,
        effectiveTo: String?
    ): RateError? {
        if (chartName.trim().isEmpty()) return RateError.CHART_NAME_REQUIRED
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) {
            return RateError.INVALID_MILK_TYPE
        }
        val cleanFrom = effectiveFrom.trim()
        if (!DateTimeFormatterUtil.isValidIsoDate(cleanFrom)) {
            return RateError.INVALID_EFFECTIVE_FROM
        }
        val cleanTo = effectiveTo?.trim().orEmpty()
        if (cleanTo.isNotEmpty()) {
            if (!DateTimeFormatterUtil.isValidIsoDate(cleanTo)) {
                return RateError.INVALID_EFFECTIVE_TO
            }
            if (cleanTo < cleanFrom) {
                return RateError.EFFECTIVE_TO_BEFORE_FROM
            }
        }
        return null
    }

    fun validateEntryInputs(
        milkType: MilkType,
        entryMode: RateEntryMode,
        fatRaw: String,
        snfRaw: String,
        fatMinRaw: String,
        fatMaxRaw: String,
        snfMinRaw: String,
        snfMaxRaw: String,
        rateRaw: String,
        effectiveFrom: String
    ): RateError? {
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) {
            return RateError.INVALID_MILK_TYPE
        }
        if (!DateTimeFormatterUtil.isValidIsoDate(effectiveFrom.trim())) {
            return RateError.INVALID_EFFECTIVE_FROM
        }

        val rate = parseDecimal(rateRaw) ?: return RateError.INVALID_RATE
        if (rate <= BigDecimal.ZERO) return RateError.NEGATIVE_OR_ZERO_RATE

        when (entryMode) {
            RateEntryMode.EXACT -> {
                val fat = parseDecimal(fatRaw) ?: return RateError.INVALID_FAT
                if (fat < BigDecimal.ZERO) return RateError.NEGATIVE_FAT
                val snf = parseDecimal(snfRaw) ?: return RateError.INVALID_SNF
                if (snf < BigDecimal.ZERO) return RateError.NEGATIVE_SNF
            }

            RateEntryMode.SLAB -> {
                val fMin = parseDecimal(fatMinRaw) ?: return RateError.INVALID_FAT
                val fMax = parseDecimal(fatMaxRaw) ?: return RateError.INVALID_FAT
                if (fMin < BigDecimal.ZERO || fMax < BigDecimal.ZERO) return RateError.NEGATIVE_FAT
                if (fMin > fMax) return RateError.INVALID_FAT_RANGE

                val sMin = parseDecimal(snfMinRaw) ?: return RateError.INVALID_SNF
                val sMax = parseDecimal(snfMaxRaw) ?: return RateError.INVALID_SNF
                if (sMin < BigDecimal.ZERO || sMax < BigDecimal.ZERO) return RateError.NEGATIVE_SNF
                if (sMin > sMax) return RateError.INVALID_SNF_RANGE
            }
        }
        return null
    }

    /**
     * Checks if a candidate entry collides with existing entries in the same chart.
     * Exact duplicates are always blocked; active entries are also checked for 2D Fat x SNF overlap.
     */
    fun findEntryConflict(
        candidate: RateEntry,
        existingEntries: List<RateEntry>
    ): RateError? {
        val others = existingEntries.filter { it.rateEntryId != candidate.rateEntryId }
        for (other in others) {
            if (isExactDuplicate(candidate, other)) {
                return RateError.DUPLICATE_RATE_ENTRY
            }
            if (candidate.status == RateEntryStatus.ACTIVE &&
                other.status == RateEntryStatus.ACTIVE &&
                rangesOverlap(candidate, other)
            ) {
                return RateError.OVERLAPPING_RATE_RANGE
            }
        }
        return null
    }

    fun hasAnyActiveOverlap(entries: List<RateEntry>): Boolean {
        val active = entries.filter { it.status == RateEntryStatus.ACTIVE }
        for (i in active.indices) {
            for (j in i + 1 until active.size) {
                if (rangesOverlap(active[i], active[j])) {
                    return true
                }
            }
        }
        return false
    }

    private fun isExactDuplicate(a: RateEntry, b: RateEntry): Boolean {
        if (a.entryMode != b.entryMode) return false
        return when (a.entryMode) {
            RateEntryMode.EXACT -> {
                val af = a.fatValue ?: return false
                val asnf = a.snfValue ?: return false
                val bf = b.fatValue ?: return false
                val bsnf = b.snfValue ?: return false
                af.compareTo(bf) == 0 && asnf.compareTo(bsnf) == 0
            }

            RateEntryMode.SLAB -> {
                val afMin = a.fatMin ?: return false
                val afMax = a.fatMax ?: return false
                val asMin = a.snfMin ?: return false
                val asMax = a.snfMax ?: return false
                val bfMin = b.fatMin ?: return false
                val bfMax = b.fatMax ?: return false
                val bsMin = b.snfMin ?: return false
                val bsMax = b.snfMax ?: return false
                afMin.compareTo(bfMin) == 0 &&
                    afMax.compareTo(bfMax) == 0 &&
                    asMin.compareTo(bsMin) == 0 &&
                    asMax.compareTo(bsMax) == 0
            }
        }
    }

    fun rangesOverlap(a: RateEntry, b: RateEntry): Boolean {
        val (aFMin, aFMax, aSMin, aSMax) = boundingBox(a) ?: return false
        val (bFMin, bFMax, bSMin, bSMax) = boundingBox(b) ?: return false
        val fatOverlap = aFMin.compareTo(bFMax) <= 0 && bFMin.compareTo(aFMax) <= 0
        val snfOverlap = aSMin.compareTo(bSMax) <= 0 && bSMin.compareTo(aSMax) <= 0
        return fatOverlap && snfOverlap
    }

    private data class Box2D(
        val fatMin: BigDecimal,
        val fatMax: BigDecimal,
        val snfMin: BigDecimal,
        val snfMax: BigDecimal
    )

    private fun boundingBox(entry: RateEntry): Box2D? {
        return when (entry.entryMode) {
            RateEntryMode.EXACT -> {
                val f = entry.fatValue ?: return null
                val s = entry.snfValue ?: return null
                Box2D(f, f, s, s)
            }

            RateEntryMode.SLAB -> {
                val fMin = entry.fatMin ?: return null
                val fMax = entry.fatMax ?: return null
                val sMin = entry.snfMin ?: return null
                val sMax = entry.snfMax ?: return null
                Box2D(fMin, fMax, sMin, sMax)
            }
        }
    }

    fun matchesEntry(entry: RateEntry, fat: BigDecimal, snf: BigDecimal): Boolean {
        if (entry.status != RateEntryStatus.ACTIVE) return false
        return when (entry.entryMode) {
            RateEntryMode.EXACT -> {
                val ef = entry.fatValue ?: return false
                val es = entry.snfValue ?: return false
                ef.compareTo(fat) == 0 && es.compareTo(snf) == 0
            }

            RateEntryMode.SLAB -> {
                val fMin = entry.fatMin ?: return false
                val fMax = entry.fatMax ?: return false
                val sMin = entry.snfMin ?: return false
                val sMax = entry.snfMax ?: return false
                fat.compareTo(fMin) >= 0 &&
                    fat.compareTo(fMax) <= 0 &&
                    snf.compareTo(sMin) >= 0 &&
                    snf.compareTo(sMax) <= 0
            }
        }
    }

    fun chartEffectivePeriodsOverlap(
        fromA: String,
        toA: String?,
        fromB: String,
        toB: String?
    ): Boolean {
        val endA = toA?.takeIf { it.isNotBlank() } ?: "9999-12-31"
        val endB = toB?.takeIf { it.isNotBlank() } ?: "9999-12-31"
        return fromA <= endB && fromB <= endA
    }

    /**
     * Pure rate lookup resolver used by both [RoomRateProvider] and unit tests.
     * Guarantees:
     * - Independent Cow vs Buffalo lookup
     * - Date-sensitive chart resolution (collectionDate, not today's date)
     * - Exact / configured slab matching with NO interpolation or guessing
     * - Unambiguous single match only; rejects ambiguous matches cleanly
     */
    fun resolveRate(
        milkType: MilkType,
        collectionDate: String,
        fat: Double,
        snf: Double,
        activeChartsForDate: List<RateChart>,
        entriesByChartId: Map<Long, List<RateEntry>>
    ): RateLookupResult {
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) {
            return RateLookupResult.Pending(RatePendingReason.NO_ACTIVE_CHART_FOR_DATE)
        }
        val matchingCharts = activeChartsForDate.filter {
            it.milkType == milkType &&
                it.status == RateChartStatus.ACTIVE &&
                it.effectiveFrom <= collectionDate &&
                (it.effectiveTo == null || it.effectiveTo >= collectionDate)
        }
        if (matchingCharts.isEmpty()) {
            return RateLookupResult.Pending(RatePendingReason.NO_ACTIVE_CHART_FOR_DATE)
        }
        if (matchingCharts.size > 1) {
            return RateLookupResult.Pending(
                reason = RatePendingReason.AMBIGUOUS_CONFIGURATION,
                details = matchingCharts.joinToString(", ") { "${it.chartName} (v${it.chartVersion})" }
            )
        }

        val chart = matchingCharts.first()
        val fatDecimal = BigDecimal.valueOf(fat)
        val snfDecimal = BigDecimal.valueOf(snf)
        val entries = entriesByChartId[chart.rateChartId].orEmpty()
        val matched = entries.filter {
            it.milkType == milkType &&
                it.status == RateEntryStatus.ACTIVE &&
                it.effectiveFrom <= collectionDate &&
                matchesEntry(it, fatDecimal, snfDecimal)
        }

        return when {
            matched.isEmpty() -> RateLookupResult.Pending(
                reason = RatePendingReason.NO_MATCHING_ENTRY,
                details = "${chart.chartName} (v${chart.chartVersion})"
            )

            matched.size > 1 -> RateLookupResult.Pending(
                reason = RatePendingReason.AMBIGUOUS_CONFIGURATION,
                details = "${chart.chartName} (v${chart.chartVersion})"
            )

            else -> {
                val entry = matched.first()
                if (entry.ratePerLiter <= BigDecimal.ZERO) {
                    RateLookupResult.Pending(RatePendingReason.AMBIGUOUS_CONFIGURATION)
                } else {
                    RateLookupResult.Calculated(
                        ratePerLiter = entry.ratePerLiter.setScale(2, RoundingMode.HALF_UP),
                        rateSourceId = "RC-${chart.rateChartId}-E-${entry.rateEntryId}",
                        calculationVersion = "${chart.chartName} (v${chart.chartVersion})",
                        chartId = chart.rateChartId,
                        chartName = chart.chartName,
                        chartVersion = chart.chartVersion,
                        entryId = entry.rateEntryId
                    )
                }
            }
        }
    }
}
