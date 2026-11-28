package com.omkar.dairy.domain.usecase

import com.omkar.dairy.domain.model.AdvanceStatus
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerLedgerSummaryRow
import com.omkar.dairy.domain.model.LedgerDateFilter
import com.omkar.dairy.domain.model.LedgerError
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.LedgerTransactionWithBalance
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar
import java.util.Locale

object LedgerValidation {

    val ZERO: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)

    fun parsePositiveMoney(raw: String): BigDecimal? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parsed = runCatching { BigDecimal(trimmed) }.getOrNull() ?: return null
        if (parsed.compareTo(BigDecimal.ZERO) <= 0) return null
        return parsed.setScale(2, RoundingMode.HALF_UP)
    }

    fun parseNonNegativeMoney(raw: String): BigDecimal? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val parsed = runCatching { BigDecimal(trimmed) }.getOrNull() ?: return null
        if (parsed.compareTo(BigDecimal.ZERO) < 0) return null
        return parsed.setScale(2, RoundingMode.HALF_UP)
    }

    fun parseExactScale2(raw: String?): BigDecimal {
        if (raw.isNullOrBlank()) return ZERO
        return runCatching {
            BigDecimal(raw.trim()).setScale(2, RoundingMode.HALF_UP)
        }.getOrDefault(ZERO)
    }

    fun validatePositiveAmountInput(raw: String): LedgerError? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return LedgerError.INVALID_AMOUNT
        val parsed = runCatching { BigDecimal(trimmed) }.getOrNull() ?: return LedgerError.INVALID_AMOUNT
        if (parsed.compareTo(BigDecimal.ZERO) <= 0) return LedgerError.AMOUNT_MUST_BE_POSITIVE
        return null
    }

    fun validateTransactionDate(
        isoDate: String,
        todayIso: String = DateTimeFormatterUtil.todayIsoDate()
    ): LedgerError? {
        val clean = isoDate.trim()
        if (!DateTimeFormatterUtil.isValidIsoDate(clean)) return LedgerError.INVALID_DATE
        if (DateTimeFormatterUtil.isFutureIsoDate(clean, todayIso)) return LedgerError.FUTURE_DATE_NOT_ALLOWED
        return null
    }

    fun validateAdvanceAdjustment(
        advance: CustomerAdvance,
        requestedAmount: BigDecimal,
        outstandingPayable: BigDecimal,
        allowOverPayableAdjustment: Boolean = false
    ): LedgerError? {
        if (advance.status == AdvanceStatus.CLOSED) return LedgerError.ADVANCE_ALREADY_CLOSED
        if (requestedAmount.compareTo(BigDecimal.ZERO) <= 0) return LedgerError.AMOUNT_MUST_BE_POSITIVE
        if (requestedAmount.compareTo(advance.remainingAmount) > 0) {
            return LedgerError.ADJUSTMENT_EXCEEDS_REMAINING_ADVANCE
        }
        if (!allowOverPayableAdjustment && requestedAmount.compareTo(outstandingPayable) > 0) {
            return LedgerError.ADJUSTMENT_EXCEEDS_PAYABLE_CONFIRMATION
        }
        return null
    }

    fun resolveAdvanceStatus(
        originalAmount: BigDecimal,
        remainingAmount: BigDecimal,
        currentlyClosed: Boolean = false
    ): AdvanceStatus {
        if (currentlyClosed) return AdvanceStatus.CLOSED
        val zeroCmp = remainingAmount.compareTo(BigDecimal.ZERO)
        if (zeroCmp <= 0) return AdvanceStatus.FULLY_ADJUSTED
        if (remainingAmount.compareTo(originalAmount) < 0) return AdvanceStatus.PARTIALLY_ADJUSTED
        return AdvanceStatus.ACTIVE
    }

    /**
     * Resolves inclusive ISO date range (startDate, endDate) for standard ledger filters.
     * Returns (null, null) for ALL.
     */
    fun resolveDateRange(
        filter: LedgerDateFilter,
        customStartIso: String = "",
        customEndIso: String = "",
        todayIso: String = DateTimeFormatterUtil.todayIsoDate()
    ): Pair<String?, String?> {
        if (filter == LedgerDateFilter.ALL) return null to null
        if (filter == LedgerDateFilter.TODAY) return todayIso to todayIso
        if (filter == LedgerDateFilter.CUSTOM) {
            val s = customStartIso.trim().takeIf { DateTimeFormatterUtil.isValidIsoDate(it) }
            val e = customEndIso.trim().takeIf { DateTimeFormatterUtil.isValidIsoDate(it) }
            return s to e
        }

        val todayMillis = DateTimeFormatterUtil.isoDateToEpochMillis(todayIso) ?: return null to null
        val cal = Calendar.getInstance(Locale.US).apply { timeInMillis = todayMillis }

        return when (filter) {
            LedgerDateFilter.THIS_WEEK -> {
                val dow = cal.get(Calendar.DAY_OF_WEEK)
                val offsetToMonday = if (dow == Calendar.SUNDAY) -6 else Calendar.MONDAY - dow
                val startCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, offsetToMonday) }
                DateTimeFormatterUtil.todayIsoDate(startCal.timeInMillis) to todayIso
            }

            LedgerDateFilter.THIS_MONTH -> {
                val startCal = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
                DateTimeFormatterUtil.todayIsoDate(startCal.timeInMillis) to todayIso
            }

            LedgerDateFilter.PREVIOUS_MONTH -> {
                val prevEnd = (cal.clone() as Calendar).apply {
                    set(Calendar.DAY_OF_MONTH, 1)
                    add(Calendar.DAY_OF_MONTH, -1)
                }
                val prevStart = (prevEnd.clone() as Calendar).apply {
                    set(Calendar.DAY_OF_MONTH, 1)
                }
                DateTimeFormatterUtil.todayIsoDate(prevStart.timeInMillis) to
                    DateTimeFormatterUtil.todayIsoDate(prevEnd.timeInMillis)
            }

            else -> null to null
        }
    }

    /**
     * Computes chronological running balances (Milk Payable Running Balance & Separate Advance Running Balance).
     * Reversal entries automatically negate the account bucket of the original transaction they reference.
     */
    fun computeRunningBalances(
        transactions: List<LedgerTransaction>
    ): List<LedgerTransactionWithBalance> {
        val sorted = transactions.sortedWith(
            compareBy<LedgerTransaction> { it.transactionDate }
                .thenBy { it.createdAt }
                .thenBy { it.transactionId }
        )
        val byId = sorted.associateBy { it.transactionId }
        var runningPayable = ZERO
        var runningAdvance = ZERO

        return sorted.map { tx ->
            val targetType = if (tx.transactionType == LedgerTransactionType.REVERSAL) {
                tx.reversedTransactionId?.let { byId[it]?.transactionType }
            } else {
                tx.transactionType
            }

            when (tx.transactionType) {
                LedgerTransactionType.MILK_EARNING,
                LedgerTransactionType.OPENING_BALANCE,
                LedgerTransactionType.MANUAL_CREDIT_ADJUSTMENT -> {
                    runningPayable = runningPayable.add(tx.creditAmount).subtract(tx.debitAmount)
                        .setScale(2, RoundingMode.HALF_UP)
                }

                LedgerTransactionType.PAYMENT,
                LedgerTransactionType.MANUAL_DEBIT_ADJUSTMENT,
                LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT -> {
                    runningPayable = runningPayable.add(tx.creditAmount).subtract(tx.debitAmount)
                        .setScale(2, RoundingMode.HALF_UP)
                }

                LedgerTransactionType.ADVANCE_GIVEN -> {
                    runningAdvance = runningAdvance.add(tx.debitAmount).subtract(tx.creditAmount)
                        .setScale(2, RoundingMode.HALF_UP)
                }

                LedgerTransactionType.ADVANCE_REPAYMENT -> {
                    runningAdvance = runningAdvance.subtract(tx.creditAmount).add(tx.debitAmount)
                        .setScale(2, RoundingMode.HALF_UP)
                }

                LedgerTransactionType.ADVANCE_ADJUSTMENT -> {
                    runningPayable = runningPayable.subtract(tx.debitAmount).add(tx.creditAmount)
                        .setScale(2, RoundingMode.HALF_UP)
                    runningAdvance = runningAdvance.subtract(tx.debitAmount).add(tx.creditAmount)
                        .setScale(2, RoundingMode.HALF_UP)
                }

                LedgerTransactionType.ANIMAL_FEED_DUES -> {
                    // Animal feed dues are tracked distinctly until owner explicitly approves adjustment.
                }

                LedgerTransactionType.REVERSAL -> {
                    when (targetType) {
                        LedgerTransactionType.ADVANCE_GIVEN -> {
                            runningAdvance = runningAdvance.subtract(tx.creditAmount).add(tx.debitAmount)
                                .setScale(2, RoundingMode.HALF_UP)
                        }

                        LedgerTransactionType.ADVANCE_REPAYMENT -> {
                            runningAdvance = runningAdvance.add(tx.debitAmount).subtract(tx.creditAmount)
                                .setScale(2, RoundingMode.HALF_UP)
                        }

                        LedgerTransactionType.ADVANCE_ADJUSTMENT -> {
                            runningPayable = runningPayable.add(tx.creditAmount).subtract(tx.debitAmount)
                                .setScale(2, RoundingMode.HALF_UP)
                            runningAdvance = runningAdvance.add(tx.creditAmount).subtract(tx.debitAmount)
                                .setScale(2, RoundingMode.HALF_UP)
                        }

                        LedgerTransactionType.ANIMAL_FEED_DUES -> Unit

                        else -> {
                            runningPayable = runningPayable.add(tx.creditAmount).subtract(tx.debitAmount)
                                .setScale(2, RoundingMode.HALF_UP)
                        }
                    }
                }
            }

            LedgerTransactionWithBalance(
                transaction = tx,
                runningPayableBalance = runningPayable,
                runningAdvanceBalance = runningAdvance
            )
        }
    }

    /**
     * Computes complete financial summary for a customer from their ledger transactions,
     * advance register, and milk collections (for Rate Pending isolation).
     */
    fun computeFinancialSummary(
        customer: Customer,
        transactions: List<LedgerTransaction>,
        advances: List<CustomerAdvance>,
        collections: List<MilkCollection>
    ): CustomerFinancialSummary {
        var openingBalance = ZERO
        var totalMilkAmount = ZERO
        var totalPayments = ZERO
        var totalManualCredits = ZERO
        var totalManualDebits = ZERO
        var totalAdvanceAdjusted = ZERO
        var totalAdvanceReturned = ZERO
        var totalAnimalFeedDues = ZERO
        var totalFeedAdjusted = ZERO

        for (tx in transactions) {
            if (tx.status == LedgerTransactionStatus.REVERSED) continue
            when (tx.transactionType) {
                LedgerTransactionType.OPENING_BALANCE -> {
                    openingBalance = openingBalance.add(tx.creditAmount).subtract(tx.debitAmount)
                }

                LedgerTransactionType.MILK_EARNING -> {
                    totalMilkAmount = totalMilkAmount.add(tx.creditAmount)
                }

                LedgerTransactionType.PAYMENT -> {
                    totalPayments = totalPayments.add(tx.debitAmount)
                }

                LedgerTransactionType.MANUAL_CREDIT_ADJUSTMENT -> {
                    totalManualCredits = totalManualCredits.add(tx.creditAmount)
                }

                LedgerTransactionType.MANUAL_DEBIT_ADJUSTMENT -> {
                    totalManualDebits = totalManualDebits.add(tx.debitAmount)
                }

                LedgerTransactionType.ADVANCE_ADJUSTMENT -> {
                    totalAdvanceAdjusted = totalAdvanceAdjusted.add(tx.debitAmount)
                }

                LedgerTransactionType.ADVANCE_REPAYMENT -> {
                    totalAdvanceReturned = totalAdvanceReturned.add(tx.creditAmount)
                }

                LedgerTransactionType.ANIMAL_FEED_DUES -> {
                    totalAnimalFeedDues = totalAnimalFeedDues.add(tx.debitAmount)
                }

                LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT -> {
                    totalFeedAdjusted = totalFeedAdjusted.add(tx.debitAmount)
                }

                LedgerTransactionType.ADVANCE_GIVEN,
                LedgerTransactionType.REVERSAL -> Unit
            }
        }

        val reversedAdvanceIds = transactions
            .filter {
                it.transactionType == LedgerTransactionType.ADVANCE_GIVEN &&
                    it.status == LedgerTransactionStatus.REVERSED &&
                    it.sourceId != null
            }
            .mapNotNull { it.sourceId }
            .toSet()

        var totalAdvanceGiven = ZERO
        var remainingAdvance = ZERO
        for (adv in advances) {
            if (adv.advanceId !in reversedAdvanceIds) {
                totalAdvanceGiven = totalAdvanceGiven.add(adv.originalAmount)
            }
            if (adv.status == AdvanceStatus.ACTIVE || adv.status == AdvanceStatus.PARTIALLY_ADJUSTED) {
                remainingAdvance = remainingAdvance.add(adv.remainingAmount)
            }
        }

        val pendingCollections = collections.filter { it.rateStatus == RateStatus.PENDING }
        val pendingAmount = pendingCollections
            .mapNotNull { it.totalAmount }
            .fold(ZERO) { acc, v -> acc.add(v) }
            .setScale(2, RoundingMode.HALF_UP)
        val pendingLiters = pendingCollections.sumOf { it.liters }

        val outstandingPayable = openingBalance
            .add(totalMilkAmount)
            .add(totalManualCredits)
            .subtract(totalPayments)
            .subtract(totalAdvanceAdjusted)
            .subtract(totalManualDebits)
            .subtract(totalFeedAdjusted)
            .setScale(2, RoundingMode.HALF_UP)

        val netAfterAdvance = outstandingPayable
            .subtract(remainingAdvance)
            .setScale(2, RoundingMode.HALF_UP)

        return CustomerFinancialSummary(
            customer = customer,
            openingBalance = openingBalance.setScale(2, RoundingMode.HALF_UP),
            totalMilkAmount = totalMilkAmount.setScale(2, RoundingMode.HALF_UP),
            pendingMilkAmount = pendingAmount,
            pendingMilkCount = pendingCollections.size,
            pendingMilkLiters = pendingLiters,
            totalPayments = totalPayments.setScale(2, RoundingMode.HALF_UP),
            totalAdvanceGiven = totalAdvanceGiven.setScale(2, RoundingMode.HALF_UP),
            totalAdvanceAdjusted = totalAdvanceAdjusted.setScale(2, RoundingMode.HALF_UP),
            totalAdvanceReturned = totalAdvanceReturned.setScale(2, RoundingMode.HALF_UP),
            remainingAdvanceBalance = remainingAdvance.setScale(2, RoundingMode.HALF_UP),
            totalManualCredits = totalManualCredits.setScale(2, RoundingMode.HALF_UP),
            totalManualDebits = totalManualDebits.setScale(2, RoundingMode.HALF_UP),
            totalAnimalFeedDues = totalAnimalFeedDues.setScale(2, RoundingMode.HALF_UP),
            outstandingPayableBalance = outstandingPayable,
            netPayableAfterAdvance = netAfterAdvance
        )
    }

    fun toSummaryRow(
        summary: CustomerFinancialSummary,
        transactions: List<LedgerTransaction>
    ): CustomerLedgerSummaryRow {
        val lastDate = transactions.maxByOrNull { "${it.transactionDate}_${it.createdAt}" }?.transactionDate
        return CustomerLedgerSummaryRow(
            customer = summary.customer,
            totalMilkBill = summary.totalMilkAmount,
            pendingAmount = summary.pendingMilkAmount,
            pendingCount = summary.pendingMilkCount,
            pendingLiters = summary.pendingMilkLiters,
            totalPayments = summary.totalPayments,
            outstandingBalance = summary.outstandingPayableBalance,
            advanceBalance = summary.remainingAdvanceBalance,
            lastTransactionDate = lastDate
        )
    }
}
