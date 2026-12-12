package com.omkar.dairy.domain.usecase

import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType

enum class VariationStatus {
    NORMAL,
    HIGH,
    LOW
}

data class MetricVariationDetail(
    val currentValue: Double,
    val averageValue: Double,
    val delta: Double,
    val percentDelta: Double,
    val status: VariationStatus
)

data class MilkVariationSummary(
    val alertsEnabled: Boolean = true,
    val sampleCount: Int = 0,
    val minSamplesRequired: Int = 3,
    val milkType: MilkType = MilkType.COW,
    val isSuppressedInsufficientHistory: Boolean = false,
    val isEvaluated: Boolean = false,
    val averageLiters: Double? = null,
    val averageFat: Double? = null,
    val averageSnf: Double? = null,
    val quantity: MetricVariationDetail? = null,
    val fat: MetricVariationDetail? = null,
    val snf: MetricVariationDetail? = null
) {
    val hasAnyAlert: Boolean
        get() = (quantity?.status != null && quantity.status != VariationStatus.NORMAL) ||
            (fat?.status != null && fat.status != VariationStatus.NORMAL) ||
            (snf?.status != null && snf.status != VariationStatus.NORMAL)

    val hasAnyMetric: Boolean
        get() = quantity != null || fat != null || snf != null
}

object MilkVariationEvaluator {

    private const val EPSILON = 1e-9

    fun evaluate(
        recentCollections: List<MilkCollection>,
        milkType: MilkType,
        liters: Double?,
        fat: Double?,
        snf: Double?,
        settings: AppSettings
    ): MilkVariationSummary {
        if (!settings.variationAlertsEnabled || (milkType != MilkType.COW && milkType != MilkType.BUFFALO)) {
            return MilkVariationSummary(
                alertsEnabled = settings.variationAlertsEnabled,
                milkType = milkType,
                minSamplesRequired = settings.variationMinSamples.coerceAtLeast(1)
            )
        }

        val lookbackLimit = settings.variationLookbackCount.coerceIn(1, 100)
        val minSamples = settings.variationMinSamples.coerceIn(1, 30)
        val validSamples = recentCollections
            .asSequence()
            .filter { !it.isDeleted && !it.isReversed && it.milkType == milkType }
            .take(lookbackLimit)
            .toList()

        if (validSamples.size < minSamples) {
            return MilkVariationSummary(
                alertsEnabled = true,
                sampleCount = validSamples.size,
                minSamplesRequired = minSamples,
                milkType = milkType,
                isSuppressedInsufficientHistory = validSamples.isNotEmpty(),
                isEvaluated = false
            )
        }

        val avgLiters = validSamples.map { it.liters }.average()
        val avgFat = validSamples.map { it.fat }.average()
        val avgSnf = validSamples.map { it.snf }.average()

        val qtyTolerancePct = settings.qtyVariationPercent.coerceAtLeast(1.0)
        val fatTolerance = settings.fatVariationTolerance.coerceAtLeast(0.05)
        val snfTolerance = settings.snfVariationTolerance.coerceAtLeast(0.05)

        val qtyDetail = if (liters != null && liters.isFinite() && liters > 0.0 && avgLiters > 0.0) {
            val delta = liters - avgLiters
            val pctDelta = (delta / avgLiters) * 100.0
            val status = when {
                pctDelta > qtyTolerancePct + EPSILON -> VariationStatus.HIGH
                pctDelta < -qtyTolerancePct - EPSILON -> VariationStatus.LOW
                else -> VariationStatus.NORMAL
            }
            MetricVariationDetail(
                currentValue = liters,
                averageValue = avgLiters,
                delta = delta,
                percentDelta = pctDelta,
                status = status
            )
        } else {
            null
        }

        val fatDetail = if (fat != null && fat.isFinite() && fat > 0.0) {
            val delta = fat - avgFat
            val pctDelta = if (avgFat > 0.0) (delta / avgFat) * 100.0 else 0.0
            val status = when {
                delta > fatTolerance + EPSILON -> VariationStatus.HIGH
                delta < -fatTolerance - EPSILON -> VariationStatus.LOW
                else -> VariationStatus.NORMAL
            }
            MetricVariationDetail(
                currentValue = fat,
                averageValue = avgFat,
                delta = delta,
                percentDelta = pctDelta,
                status = status
            )
        } else {
            null
        }

        val snfDetail = if (snf != null && snf.isFinite() && snf > 0.0) {
            val delta = snf - avgSnf
            val pctDelta = if (avgSnf > 0.0) (delta / avgSnf) * 100.0 else 0.0
            val status = when {
                delta > snfTolerance + EPSILON -> VariationStatus.HIGH
                delta < -snfTolerance - EPSILON -> VariationStatus.LOW
                else -> VariationStatus.NORMAL
            }
            MetricVariationDetail(
                currentValue = snf,
                averageValue = avgSnf,
                delta = delta,
                percentDelta = pctDelta,
                status = status
            )
        } else {
            null
        }

        return MilkVariationSummary(
            alertsEnabled = true,
            sampleCount = validSamples.size,
            minSamplesRequired = minSamples,
            milkType = milkType,
            isSuppressedInsufficientHistory = false,
            isEvaluated = true,
            averageLiters = avgLiters,
            averageFat = avgFat,
            averageSnf = avgSnf,
            quantity = qtyDetail,
            fat = fatDetail,
            snf = snfDetail
        )
    }
}
