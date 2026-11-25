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

sealed interface RateLookupResult {
    data object Pending : RateLookupResult
    data class Calculated(
        val ratePerLiter: BigDecimal,
        val rateSourceId: String,
        val calculationVersion: String
    ) : RateLookupResult
}

/**
 * Phase 4-ready abstraction for resolving milk collection rates.
 * Phase 3 injects [UnconfiguredRateProvider] so no fake rate charts or formulas are invented.
 */
interface RateProvider {
    suspend fun lookupRate(request: RateLookupRequest): RateLookupResult
}

class UnconfiguredRateProvider : RateProvider {
    override suspend fun lookupRate(request: RateLookupRequest): RateLookupResult {
        return RateLookupResult.Pending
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
