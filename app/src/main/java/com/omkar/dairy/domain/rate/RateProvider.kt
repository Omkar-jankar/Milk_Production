package com.omkar.dairy.domain.rate

import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.MilkType
import java.math.BigDecimal
import java.math.RoundingMode

data class RateLookupRequest(
    val collectionDate: String,
    val session: CollectionSession,
    val milkType: MilkType,
    val fat: Double,
    val snf: Double
)

enum class RatePendingReason {
    UNCONFIGURED,
    NO_ACTIVE_CHART_FOR_DATE,
    NO_MATCHING_ENTRY,
    AMBIGUOUS_CONFIGURATION;

    companion object {
        fun fromCode(code: String?): RatePendingReason? {
            if (code.isNullOrBlank()) return null
            return entries.firstOrNull { it.name == code }
        }
    }
}

sealed interface RateLookupResult {
    data class Pending(
        val reason: RatePendingReason = RatePendingReason.UNCONFIGURED,
        val details: String? = null
    ) : RateLookupResult

    data class Calculated(
        val ratePerLiter: BigDecimal,
        val rateSourceId: String,
        val calculationVersion: String,
        val chartId: Long? = null,
        val chartName: String? = null,
        val chartVersion: Int? = null,
        val entryId: Long? = null
    ) : RateLookupResult
}

/**
 * Abstraction for resolving milk collection rates.
 * Phase 4 provides [com.omkar.dairy.data.rate.RoomRateProvider] backed by offline Room rate charts.
 */
interface RateProvider {
    suspend fun lookupRate(request: RateLookupRequest): RateLookupResult
}

class UnconfiguredRateProvider : RateProvider {
    override suspend fun lookupRate(request: RateLookupRequest): RateLookupResult {
        return RateLookupResult.Pending(RatePendingReason.UNCONFIGURED)
    }
}

object CollectionMoneyCalculator {

    fun calculateTotal(liters: Double, ratePerLiter: BigDecimal): BigDecimal {
        if (!liters.isFinite() || liters <= 0.0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        }
        return BigDecimal.valueOf(liters)
            .multiply(ratePerLiter)
            .setScale(2, RoundingMode.HALF_UP)
    }

    fun sumAmounts(amounts: Iterable<BigDecimal?>): BigDecimal {
        var total = BigDecimal.ZERO
        for (amount in amounts) {
            if (amount != null) {
                total = total.add(amount)
            }
        }
        return total.setScale(2, RoundingMode.HALF_UP)
    }

    fun parseBigDecimalOrNull(raw: String?): BigDecimal? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            BigDecimal(raw.trim()).setScale(2, RoundingMode.HALF_UP)
        }.getOrNull()
    }

    fun formatCurrency(amount: BigDecimal): String {
        return "₹${amount.setScale(2, RoundingMode.HALF_UP).toPlainString()}"
    }
}
