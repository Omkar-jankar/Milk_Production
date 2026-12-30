package com.omkar.dairy.domain.usecase

import com.omkar.dairy.domain.model.AdvanceAdjustment
import com.omkar.dairy.domain.model.AdvanceAdjustmentKind
import com.omkar.dairy.domain.model.AdvanceAdjustmentReportRow
import com.omkar.dairy.domain.model.AdvanceOutstandingRow
import com.omkar.dairy.domain.model.AdvanceReportData
import com.omkar.dairy.domain.model.AdvanceReportRow
import com.omkar.dairy.domain.model.AdvanceStatus
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerWiseReportData
import com.omkar.dairy.domain.model.DailyMilkReportData
import com.omkar.dairy.domain.model.DailyTrendPoint
import com.omkar.dairy.domain.model.DateAmountTotal
import com.omkar.dairy.domain.model.FinancialSummaryReportData
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkPayableOutstandingRow
import com.omkar.dairy.domain.model.MilkSessionBreakdown
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MilkTypeReportData
import com.omkar.dairy.domain.model.MonthlyComparisonRow
import com.omkar.dairy.domain.model.MonthlyReportData
import com.omkar.dairy.domain.model.OutstandingReportData
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentModeTotal
import com.omkar.dairy.domain.model.PaymentReportData
import com.omkar.dairy.domain.model.PaymentReportRow
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReportDateError
import com.omkar.dairy.domain.model.ReportDatePreset
import com.omkar.dairy.domain.model.SessionReportData
import com.omkar.dairy.domain.model.YearlyReportData
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar
import java.util.Locale

/**
 * Pure Kotlin, timezone-safe local date resolver & decimal-safe financial aggregator for Phase 7.
 * Reuses LedgerValidation rules so all balances reconcile identically with the Customer Ledger.
 */
object ReportCalculator {

    val ZERO: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)

    private fun localCalendarFromIso(isoDate: String): Calendar? {
        if (!DateTimeFormatterUtil.isValidIsoDate(isoDate)) return null
        val parts = isoDate.split("-")
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return Calendar.getInstance(Locale.US).apply {
            clear()
            set(y, m - 1, d, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    private fun calendarToIso(cal: Calendar): String {
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun resolvePresetDateRange(
        preset: ReportDatePreset,
        customStartIso: String = "",
        customEndIso: String = "",
        todayIso: String = DateTimeFormatterUtil.todayIsoDate()
    ): Pair<String, String> {
        val baseCal = localCalendarFromIso(todayIso) ?: return todayIso to todayIso
        return when (preset) {
            ReportDatePreset.TODAY -> todayIso to todayIso

            ReportDatePreset.YESTERDAY -> {
                val c = (baseCal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -1) }
                val y = calendarToIso(c)
                y to y
            }

            ReportDatePreset.LAST_7_DAYS -> {
                val start = (baseCal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -6) }
                calendarToIso(start) to todayIso
            }

            ReportDatePreset.THIS_WEEK -> {
                val dow = baseCal.get(Calendar.DAY_OF_WEEK)
                val offsetToMonday = if (dow == Calendar.SUNDAY) -6 else Calendar.MONDAY - dow
                val start = (baseCal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, offsetToMonday) }
                calendarToIso(start) to todayIso
            }

            ReportDatePreset.LAST_30_DAYS -> {
                val start = (baseCal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -29) }
                calendarToIso(start) to todayIso
            }

            ReportDatePreset.THIS_MONTH -> {
                val start = (baseCal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
                calendarToIso(start) to todayIso
            }

            ReportDatePreset.PREVIOUS_MONTH -> {
                val prevEnd = (baseCal.clone() as Calendar).apply {
                    set(Calendar.DAY_OF_MONTH, 1)
                    add(Calendar.DAY_OF_MONTH, -1)
                }
                val prevStart = (prevEnd.clone() as Calendar).apply {
                    set(Calendar.DAY_OF_MONTH, 1)
                }
                calendarToIso(prevStart) to calendarToIso(prevEnd)
            }

            ReportDatePreset.THIS_YEAR -> {
                val year = baseCal.get(Calendar.YEAR)
                String.format(Locale.US, "%04d-01-01", year) to todayIso
            }

            ReportDatePreset.CUSTOM -> {
                val s = customStartIso.trim().takeIf { DateTimeFormatterUtil.isValidIsoDate(it) } ?: todayIso
                val e = customEndIso.trim().takeIf { DateTimeFormatterUtil.isValidIsoDate(it) } ?: s
                if (s <= e) s to e else e to s
            }
        }
    }

    fun validateDateRange(startIso: String, endIso: String): ReportDateError? {
        val s = startIso.trim()
        val e = endIso.trim()
        if (!DateTimeFormatterUtil.isValidIsoDate(s)) return ReportDateError.INVALID_START_DATE
        if (!DateTimeFormatterUtil.isValidIsoDate(e)) return ReportDateError.INVALID_END_DATE
        if (s > e) return ReportDateError.START_AFTER_END
        return null
    }

    fun monthDateRange(month: Int, year: Int): Pair<String, String> {
        val safeYear = year.coerceIn(2000, 2100)
        val safeMonth = month.coerceIn(1, 12)
        val cal = Calendar.getInstance(Locale.US).apply {
            clear()
            set(safeYear, safeMonth - 1, 1)
        }
        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val start = String.format(Locale.US, "%04d-%02d-01", safeYear, safeMonth)
        val end = String.format(Locale.US, "%04d-%02d-%02d", safeYear, safeMonth, maxDay)
        return start to end
    }

    fun yearDateRange(year: Int): Pair<String, String> {
        val safeYear = year.coerceIn(2000, 2100)
        return String.format(Locale.US, "%04d-01-01", safeYear) to
            String.format(Locale.US, "%04d-12-31", safeYear)
    }

    private fun isConfirmed(c: MilkCollection): Boolean =
        c.rateStatus == RateStatus.CALCULATED && c.totalAmount != null

    private fun confirmedAmountOf(c: MilkCollection): BigDecimal =
        if (isConfirmed(c)) c.totalAmount!!.setScale(2, RoundingMode.HALF_UP) else ZERO

    private fun weightedAvg(list: List<MilkCollection>, selector: (MilkCollection) -> Double): Double {
        val totalLiters = list.sumOf { it.liters }
        if (totalLiters <= 0.0) return 0.0
        val weightedSum = list.sumOf { it.liters * selector(it) }
        return BigDecimal.valueOf(weightedSum / totalLiters).setScale(2, RoundingMode.HALF_UP).toDouble()
    }

    private fun buildBreakdown(
        collections: List<MilkCollection>,
        milkType: MilkType,
        session: CollectionSession
    ): MilkSessionBreakdown {
        val subset = collections.filter { it.milkType == milkType && it.session == session }
        val liters = subset.sumOf { it.liters }
        val amount = subset.fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }
            .setScale(2, RoundingMode.HALF_UP)
        val pendingCount = subset.count { !isConfirmed(it) }
        return MilkSessionBreakdown(
            milkType = milkType,
            session = session,
            recordCount = subset.size,
            pendingCount = pendingCount,
            liters = liters,
            confirmedAmount = amount,
            avgFat = weightedAvg(subset) { it.fat },
            avgSnf = weightedAvg(subset) { it.snf }
        )
    }

    fun buildDailyTrend(collections: List<MilkCollection>): List<DailyTrendPoint> {
        if (collections.isEmpty()) return emptyList()
        return collections
            .groupBy { it.collectionDate }
            .toSortedMap()
            .map { (dateIso, dayRows) ->
                val cowL = dayRows.filter { it.milkType == MilkType.COW }.sumOf { it.liters }
                val bufL = dayRows.filter { it.milkType == MilkType.BUFFALO }.sumOf { it.liters }
                val morL = dayRows.filter { it.session == CollectionSession.MORNING }.sumOf { it.liters }
                val eveL = dayRows.filter { it.session == CollectionSession.EVENING }.sumOf { it.liters }
                val confirmedAmt = dayRows.fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }
                    .setScale(2, RoundingMode.HALF_UP)
                val pendingCount = dayRows.count { !isConfirmed(it) }
                val parts = dateIso.split("-")
                val shortLabel = if (parts.size == 3) "${parts[2]}/${parts[1]}" else dateIso
                DailyTrendPoint(
                    dateIso = dateIso,
                    label = shortLabel,
                    cowLiters = cowL,
                    buffaloLiters = bufL,
                    morningLiters = morL,
                    eveningLiters = eveL,
                    totalLiters = cowL + bufL,
                    confirmedAmount = confirmedAmt,
                    pendingCount = pendingCount,
                    recordCount = dayRows.size
                )
            }
    }

    fun computeDailyReport(
        startDate: String,
        endDate: String,
        collectionsInRange: List<MilkCollection>
    ): DailyMilkReportData {
        val filtered = collectionsInRange
            .filter { it.collectionDate in startDate..endDate }
            .sortedWith(compareByDescending<MilkCollection> { it.collectionDate }.thenBy { it.session }.thenByDescending { it.createdAt })

        val cowMorning = buildBreakdown(filtered, MilkType.COW, CollectionSession.MORNING)
        val cowEvening = buildBreakdown(filtered, MilkType.COW, CollectionSession.EVENING)
        val buffaloMorning = buildBreakdown(filtered, MilkType.BUFFALO, CollectionSession.MORNING)
        val buffaloEvening = buildBreakdown(filtered, MilkType.BUFFALO, CollectionSession.EVENING)

        val cowLiters = cowMorning.liters + cowEvening.liters
        val buffaloLiters = buffaloMorning.liters + buffaloEvening.liters
        val morningLiters = cowMorning.liters + buffaloMorning.liters
        val eveningLiters = cowEvening.liters + buffaloEvening.liters
        val totalLiters = cowLiters + buffaloLiters

        val confirmedTotal = filtered.fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }
            .setScale(2, RoundingMode.HALF_UP)
        val pendingRows = filtered.filter { !isConfirmed(it) }

        return DailyMilkReportData(
            startDate = startDate,
            endDate = endDate,
            cowLiters = cowLiters,
            buffaloLiters = buffaloLiters,
            morningLiters = morningLiters,
            eveningLiters = eveningLiters,
            totalLiters = totalLiters,
            avgFat = weightedAvg(filtered) { it.fat },
            avgSnf = weightedAvg(filtered) { it.snf },
            confirmedMilkAmount = confirmedTotal,
            pendingRateCount = pendingRows.size,
            pendingRateLiters = pendingRows.sumOf { it.liters },
            cowMorning = cowMorning,
            cowEvening = cowEvening,
            buffaloMorning = buffaloMorning,
            buffaloEvening = buffaloEvening,
            dailyTrend = buildDailyTrend(filtered),
            collections = filtered
        )
    }

    fun computeMonthlyReport(
        month: Int,
        year: Int,
        collectionsInMonth: List<MilkCollection>,
        transactionsInMonth: List<LedgerTransaction>,
        advancesInMonth: List<CustomerAdvance>,
        allCustomers: List<Customer>,
        allTransactions: List<LedgerTransaction>,
        allAdvances: List<CustomerAdvance>,
        allCollections: List<MilkCollection>
    ): MonthlyReportData {
        val (startDate, endDate) = monthDateRange(month, year)
        val monthCollections = collectionsInMonth.filter { it.collectionDate in startDate..endDate }
        val monthTx = transactionsInMonth.filter { it.transactionDate in startDate..endDate }

        val reversedAdvanceIds = allTransactions
            .filter {
                it.transactionType == LedgerTransactionType.ADVANCE_GIVEN &&
                    it.status == LedgerTransactionStatus.REVERSED &&
                    it.sourceId != null
            }
            .mapNotNull { it.sourceId }
            .toSet()

        val cowL = monthCollections.filter { it.milkType == MilkType.COW }.sumOf { it.liters }
        val bufL = monthCollections.filter { it.milkType == MilkType.BUFFALO }.sumOf { it.liters }
        val morL = monthCollections.filter { it.session == CollectionSession.MORNING }.sumOf { it.liters }
        val eveL = monthCollections.filter { it.session == CollectionSession.EVENING }.sumOf { it.liters }
        val confirmedAmt = monthCollections.fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }
            .setScale(2, RoundingMode.HALF_UP)
        val pendingRows = monthCollections.filter { !isConfirmed(it) }

        val payments = monthTx
            .filter { it.status != LedgerTransactionStatus.REVERSED && it.transactionType == LedgerTransactionType.PAYMENT }
            .distinctBy { it.transactionId }
            .fold(ZERO) { acc, tx -> acc.add(tx.debitAmount) }
            .setScale(2, RoundingMode.HALF_UP)

        val advances = advancesInMonth
            .filter { it.advanceDate in startDate..endDate && it.advanceId !in reversedAdvanceIds }
            .fold(ZERO) { acc, adv -> acc.add(adv.originalAmount) }
            .setScale(2, RoundingMode.HALF_UP)

        val outstanding = computeTotalOutstandingPayable(
            allCustomers = allCustomers,
            allTransactions = allTransactions,
            allAdvances = allAdvances,
            allCollections = allCollections
        )

        return MonthlyReportData(
            month = month,
            year = year,
            startDate = startDate,
            endDate = endDate,
            cowLiters = cowL,
            buffaloLiters = bufL,
            totalLiters = cowL + bufL,
            morningLiters = morL,
            eveningLiters = eveL,
            confirmedMilkAmount = confirmedAmt,
            paymentsReceived = payments,
            advanceReceived = advances,
            totalOutstandingPayable = outstanding,
            pendingRateCount = pendingRows.size,
            pendingRateLiters = pendingRows.sumOf { it.liters },
            dayWiseSummaries = buildDailyTrend(monthCollections)
        )
    }

    fun computeYearlyReport(
        year: Int,
        collectionsInYear: List<MilkCollection>,
        transactionsInYear: List<LedgerTransaction>,
        advancesInYear: List<CustomerAdvance>,
        allCustomers: List<Customer>,
        allTransactions: List<LedgerTransaction>,
        allAdvances: List<CustomerAdvance>,
        allCollections: List<MilkCollection>
    ): YearlyReportData {
        val (startDate, endDate) = yearDateRange(year)
        val yearColl = collectionsInYear.filter { it.collectionDate in startDate..endDate }
        val yearTx = transactionsInYear.filter { it.transactionDate in startDate..endDate }

        val reversedAdvanceIds = allTransactions
            .filter {
                it.transactionType == LedgerTransactionType.ADVANCE_GIVEN &&
                    it.status == LedgerTransactionStatus.REVERSED &&
                    it.sourceId != null
            }
            .mapNotNull { it.sourceId }
            .toSet()

        val yearAdv = advancesInYear.filter {
            it.advanceDate in startDate..endDate && it.advanceId !in reversedAdvanceIds
        }

        val monthlyRows = (1..12).map { m ->
            val key = String.format(Locale.US, "%04d-%02d", year, m)
            val mColl = yearColl.filter { it.collectionDate.startsWith(key) }
            val mTx = yearTx.filter { it.transactionDate.startsWith(key) && it.status != LedgerTransactionStatus.REVERSED }
            val mAdv = yearAdv.filter { it.advanceDate.startsWith(key) }

            val cowL = mColl.filter { it.milkType == MilkType.COW }.sumOf { it.liters }
            val bufL = mColl.filter { it.milkType == MilkType.BUFFALO }.sumOf { it.liters }
            val morL = mColl.filter { it.session == CollectionSession.MORNING }.sumOf { it.liters }
            val eveL = mColl.filter { it.session == CollectionSession.EVENING }.sumOf { it.liters }
            val amt = mColl.fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }.setScale(2, RoundingMode.HALF_UP)
            val payAmt = mTx.filter { it.transactionType == LedgerTransactionType.PAYMENT }
                .distinctBy { it.transactionId }
                .fold(ZERO) { acc, tx -> acc.add(tx.debitAmount) }.setScale(2, RoundingMode.HALF_UP)
            val advAmt = mAdv.fold(ZERO) { acc, a -> acc.add(a.originalAmount) }.setScale(2, RoundingMode.HALF_UP)

            MonthlyComparisonRow(
                year = year,
                month = m,
                monthKey = key,
                cowLiters = cowL,
                buffaloLiters = bufL,
                morningLiters = morL,
                eveningLiters = eveL,
                totalLiters = cowL + bufL,
                confirmedAmount = amt,
                paymentsAmount = payAmt,
                advanceAmount = advAmt,
                pendingCount = mColl.count { !isConfirmed(it) },
                recordCount = mColl.size
            )
        }

        val totalPayments = yearTx
            .filter { it.status != LedgerTransactionStatus.REVERSED && it.transactionType == LedgerTransactionType.PAYMENT }
            .distinctBy { it.transactionId }
            .fold(ZERO) { acc, tx -> acc.add(tx.debitAmount) }.setScale(2, RoundingMode.HALF_UP)

        val totalAdvances = yearAdv.fold(ZERO) { acc, a -> acc.add(a.originalAmount) }.setScale(2, RoundingMode.HALF_UP)
        val totalOutstanding = computeTotalOutstandingPayable(allCustomers, allTransactions, allAdvances, allCollections)

        return YearlyReportData(
            year = year,
            startDate = startDate,
            endDate = endDate,
            totalLiters = monthlyRows.sumOf { it.totalLiters },
            cowLiters = monthlyRows.sumOf { it.cowLiters },
            buffaloLiters = monthlyRows.sumOf { it.buffaloLiters },
            confirmedMilkAmount = monthlyRows.fold(ZERO) { acc, r -> acc.add(r.confirmedAmount) }.setScale(2, RoundingMode.HALF_UP),
            totalPayments = totalPayments,
            totalAdvances = totalAdvances,
            totalOutstandingPayable = totalOutstanding,
            pendingRateCount = monthlyRows.sumOf { it.pendingCount },
            monthWiseComparisons = monthlyRows
        )
    }

    fun computeCustomerWiseReport(
        customer: Customer,
        startDate: String,
        endDate: String,
        allCustomerTransactions: List<LedgerTransaction>,
        allCustomerAdvances: List<CustomerAdvance>,
        allCustomerCollections: List<MilkCollection>
    ): CustomerWiseReportData {
        val fullSummary = LedgerValidation.computeFinancialSummary(
            customer = customer,
            transactions = allCustomerTransactions,
            advances = allCustomerAdvances,
            collections = allCustomerCollections
        )
        val runningAll = LedgerValidation.computeRunningBalances(allCustomerTransactions)
        val periodTxRows = runningAll.filter { it.transaction.transactionDate in startDate..endDate }
        val periodColl = allCustomerCollections
            .filter { it.collectionDate in startDate..endDate }
            .sortedWith(compareByDescending<MilkCollection> { it.collectionDate }.thenBy { it.session })

        val reversedAdvIds = allCustomerTransactions
            .filter {
                it.transactionType == LedgerTransactionType.ADVANCE_GIVEN &&
                    it.status == LedgerTransactionStatus.REVERSED &&
                    it.sourceId != null
            }.mapNotNull { it.sourceId }.toSet()

        val cowL = periodColl.filter { it.milkType == MilkType.COW }.sumOf { it.liters }
        val bufL = periodColl.filter { it.milkType == MilkType.BUFFALO }.sumOf { it.liters }
        val morL = periodColl.filter { it.session == CollectionSession.MORNING }.sumOf { it.liters }
        val eveL = periodColl.filter { it.session == CollectionSession.EVENING }.sumOf { it.liters }
        val confirmedAmt = periodColl.fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }.setScale(2, RoundingMode.HALF_UP)
        val pendingRows = periodColl.filter { !isConfirmed(it) }

        val periodPayments = periodTxRows
            .map { it.transaction }
            .filter { it.status != LedgerTransactionStatus.REVERSED && it.transactionType == LedgerTransactionType.PAYMENT }
            .distinctBy { it.transactionId }
            .fold(ZERO) { acc, tx -> acc.add(tx.debitAmount) }.setScale(2, RoundingMode.HALF_UP)

        val periodAdvances = allCustomerAdvances
            .filter { it.advanceDate in startDate..endDate && it.advanceId !in reversedAdvIds }
            .fold(ZERO) { acc, adv -> acc.add(adv.originalAmount) }.setScale(2, RoundingMode.HALF_UP)

        val periodAdvAdjusted = periodTxRows
            .map { it.transaction }
            .filter { it.status != LedgerTransactionStatus.REVERSED && it.transactionType == LedgerTransactionType.ADVANCE_ADJUSTMENT }
            .fold(ZERO) { acc, tx -> acc.add(tx.debitAmount) }.setScale(2, RoundingMode.HALF_UP)

        return CustomerWiseReportData(
            customer = customer,
            startDate = startDate,
            endDate = endDate,
            cowLiters = cowL,
            buffaloLiters = bufL,
            morningLiters = morL,
            eveningLiters = eveL,
            confirmedMilkAmount = confirmedAmt,
            pendingRateCount = pendingRows.size,
            pendingRateLiters = pendingRows.sumOf { it.liters },
            totalPaymentsInRange = periodPayments,
            totalAdvanceReceivedInRange = periodAdvances,
            totalAdvanceAdjustedInRange = periodAdvAdjusted,
            milkPayableBalance = fullSummary.outstandingPayableBalance,
            advanceOutstandingBalance = fullSummary.remainingAdvanceBalance,
            transactions = periodTxRows.reversed(),
            collections = periodColl
        )
    }

    fun computeMilkTypeReport(
        milkType: MilkType,
        startDate: String,
        endDate: String,
        collectionsInRange: List<MilkCollection>
    ): MilkTypeReportData {
        val filtered = collectionsInRange
            .filter { it.milkType == milkType && it.collectionDate in startDate..endDate }
            .sortedWith(compareByDescending<MilkCollection> { it.collectionDate }.thenBy { it.session })

        val morningL = filtered.filter { it.session == CollectionSession.MORNING }.sumOf { it.liters }
        val eveningL = filtered.filter { it.session == CollectionSession.EVENING }.sumOf { it.liters }
        val confirmed = filtered.fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }.setScale(2, RoundingMode.HALF_UP)
        val pendingRows = filtered.filter { !isConfirmed(it) }

        val monthlyRows = filtered
            .groupBy { it.collectionDate.take(7) }
            .toSortedMap()
            .map { (monthKey, mRows) ->
                val parts = monthKey.split("-")
                val y = parts.getOrNull(0)?.toIntOrNull() ?: 0
                val m = parts.getOrNull(1)?.toIntOrNull() ?: 1
                val mor = mRows.filter { it.session == CollectionSession.MORNING }.sumOf { it.liters }
                val eve = mRows.filter { it.session == CollectionSession.EVENING }.sumOf { it.liters }
                MonthlyComparisonRow(
                    year = y,
                    month = m,
                    monthKey = monthKey,
                    cowLiters = if (milkType == MilkType.COW) mor + eve else 0.0,
                    buffaloLiters = if (milkType == MilkType.BUFFALO) mor + eve else 0.0,
                    morningLiters = mor,
                    eveningLiters = eve,
                    totalLiters = mor + eve,
                    confirmedAmount = mRows.fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }.setScale(2, RoundingMode.HALF_UP),
                    paymentsAmount = ZERO,
                    advanceAmount = ZERO,
                    pendingCount = mRows.count { !isConfirmed(it) },
                    recordCount = mRows.size
                )
            }

        return MilkTypeReportData(
            milkType = milkType,
            startDate = startDate,
            endDate = endDate,
            totalLiters = morningL + eveningL,
            morningLiters = morningL,
            eveningLiters = eveningL,
            avgFat = weightedAvg(filtered) { it.fat },
            avgSnf = weightedAvg(filtered) { it.snf },
            confirmedMilkAmount = confirmed,
            collectionCount = filtered.size,
            pendingRateCount = pendingRows.size,
            pendingRateLiters = pendingRows.sumOf { it.liters },
            dailyComparisons = buildDailyTrend(filtered),
            monthlyComparisons = monthlyRows,
            collections = filtered
        )
    }

    fun computeSessionReport(
        session: CollectionSession,
        startDate: String,
        endDate: String,
        collectionsInRange: List<MilkCollection>
    ): SessionReportData {
        val filtered = collectionsInRange
            .filter { it.session == session && it.collectionDate in startDate..endDate }
            .sortedWith(compareByDescending<MilkCollection> { it.collectionDate }.thenByDescending { it.createdAt })

        val cowL = filtered.filter { it.milkType == MilkType.COW }.sumOf { it.liters }
        val bufL = filtered.filter { it.milkType == MilkType.BUFFALO }.sumOf { it.liters }
        val confirmed = filtered.fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }.setScale(2, RoundingMode.HALF_UP)
        val pendingRows = filtered.filter { !isConfirmed(it) }

        return SessionReportData(
            session = session,
            startDate = startDate,
            endDate = endDate,
            cowLiters = cowL,
            buffaloLiters = bufL,
            totalLiters = cowL + bufL,
            avgFat = weightedAvg(filtered) { it.fat },
            avgSnf = weightedAvg(filtered) { it.snf },
            confirmedMilkAmount = confirmed,
            collectionCount = filtered.size,
            pendingRateCount = pendingRows.size,
            pendingRateLiters = pendingRows.sumOf { it.liters },
            dailyComparisons = buildDailyTrend(filtered),
            collections = filtered
        )
    }

    fun computePaymentReport(
        startDate: String,
        endDate: String,
        transactionsInRange: List<LedgerTransaction>,
        customersById: Map<Long, Customer>
    ): PaymentReportData {
        // Strictly select non-reversed PAYMENT records and deduplicate by transactionId
        val paymentTx = transactionsInRange
            .filter {
                it.transactionType == LedgerTransactionType.PAYMENT &&
                    it.status != LedgerTransactionStatus.REVERSED &&
                    it.transactionDate in startDate..endDate
            }
            .distinctBy { it.transactionId }
            .sortedWith(compareByDescending<LedgerTransaction> { it.transactionDate }.thenByDescending { it.createdAt })

        val rows = paymentTx.map { tx ->
            val cust = customersById[tx.customerId]
            PaymentReportRow(
                transactionId = tx.transactionId,
                customerId = tx.customerId,
                customerCode = cust?.customerCode ?: "CUST-${tx.customerId}",
                customerName = cust?.customerName ?: "",
                paymentDate = tx.transactionDate,
                amount = tx.debitAmount.setScale(2, RoundingMode.HALF_UP),
                paymentMode = tx.paymentMode ?: PaymentMode.CASH,
                paymentType = tx.paymentType,
                referenceNumber = tx.referenceNumber,
                notes = tx.remarks ?: tx.description.takeIf { it.isNotBlank() },
                relatedLedgerReference = "TX-#${tx.transactionId}"
            )
        }

        val modeTotals = PaymentMode.entries.mapNotNull { mode ->
            val subset = rows.filter { it.paymentMode == mode }
            if (subset.isEmpty()) null else PaymentModeTotal(
                paymentMode = mode,
                count = subset.size,
                totalAmount = subset.fold(ZERO) { acc, r -> acc.add(r.amount) }.setScale(2, RoundingMode.HALF_UP)
            )
        }

        val dateTotals = rows.groupBy { it.paymentDate }
            .toSortedMap(compareByDescending { it })
            .map { (dateIso, list) ->
                DateAmountTotal(
                    dateIso = dateIso,
                    count = list.size,
                    totalAmount = list.fold(ZERO) { acc, r -> acc.add(r.amount) }.setScale(2, RoundingMode.HALF_UP)
                )
            }

        val grandTotal = rows.fold(ZERO) { acc, r -> acc.add(r.amount) }.setScale(2, RoundingMode.HALF_UP)

        return PaymentReportData(
            startDate = startDate,
            endDate = endDate,
            totalPaymentAmount = grandTotal,
            paymentCount = rows.size,
            modeTotals = modeTotals,
            dateTotals = dateTotals,
            rows = rows
        )
    }

    fun computeAdvanceReport(
        startDate: String,
        endDate: String,
        advances: List<CustomerAdvance>,
        adjustments: List<AdvanceAdjustment>,
        allTransactions: List<LedgerTransaction>,
        customersById: Map<Long, Customer>
    ): AdvanceReportData {
        val reversedAdvanceIds = allTransactions
            .filter {
                it.transactionType == LedgerTransactionType.ADVANCE_GIVEN &&
                    it.status == LedgerTransactionStatus.REVERSED &&
                    it.sourceId != null
            }
            .mapNotNull { it.sourceId }
            .toSet()

        val validAdvances = advances
            .filter { it.advanceDate in startDate..endDate && it.advanceId !in reversedAdvanceIds }
            .sortedWith(compareByDescending<CustomerAdvance> { it.advanceDate }.thenByDescending { it.createdAt })

        val rows = validAdvances.map { adv ->
            val enriched = if (adv.customerName.isBlank()) {
                val c = customersById[adv.customerId]
                adv.copy(
                    customerName = c?.customerName ?: "",
                    customerCode = c?.customerCode ?: ""
                )
            } else adv

            val used = enriched.originalAmount.subtract(enriched.remainingAmount)
                .max(ZERO)
                .setScale(2, RoundingMode.HALF_UP)
            AdvanceReportRow(advance = enriched, adjustedOrReturnedAmount = used)
        }

        // Adjustments within selected date range excluding reversed linked ledger transactions
        val reversedTxIds = allTransactions
            .filter { it.status == LedgerTransactionStatus.REVERSED }
            .map { it.transactionId }
            .toSet()

        val reversedAdjSourceIds = allTransactions
            .filter {
                it.transactionType == LedgerTransactionType.ADVANCE_ADJUSTMENT &&
                    it.status == LedgerTransactionStatus.REVERSED &&
                    it.sourceId != null
            }
            .mapNotNull { it.sourceId }
            .toSet()

        val validAdjustments = adjustments
            .filter { adj ->
                !adj.isReversed &&
                    adj.adjustmentKind != AdvanceAdjustmentKind.REVERSED &&
                    adj.adjustmentDate in startDate..endDate &&
                    adj.advanceId !in reversedAdvanceIds &&
                    adj.adjustmentId !in reversedAdjSourceIds &&
                    (adj.targetTransactionId == null || adj.targetTransactionId !in reversedTxIds)
            }
            .sortedWith(compareByDescending<AdvanceAdjustment> { it.adjustmentDate }.thenByDescending { it.createdAt })

        val adjRows = validAdjustments.map { adj ->
            val cust = customersById[adj.customerId]
            AdvanceAdjustmentReportRow(
                adjustmentId = adj.adjustmentId,
                advanceId = adj.advanceId,
                customerId = adj.customerId,
                customerCode = cust?.customerCode ?: "CUST-${adj.customerId}",
                customerName = cust?.customerName ?: "",
                adjustmentDate = adj.adjustmentDate,
                adjustmentAmount = adj.adjustmentAmount.setScale(2, RoundingMode.HALF_UP),
                adjustmentKind = adj.adjustmentKind,
                targetTransactionId = adj.targetTransactionId,
                remarks = adj.remarks
            )
        }

        val totalGiven = rows.fold(ZERO) { acc, r -> acc.add(r.advance.originalAmount) }.setScale(2, RoundingMode.HALF_UP)
        val totalRemaining = rows.filter {
            it.advance.status == AdvanceStatus.ACTIVE || it.advance.status == AdvanceStatus.PARTIALLY_ADJUSTED
        }.fold(ZERO) { acc, r -> acc.add(r.advance.remainingAmount) }.setScale(2, RoundingMode.HALF_UP)

        val totalAdjusted = adjRows
            .filter { it.adjustmentKind == AdvanceAdjustmentKind.BILL_ADJUSTMENT }
            .fold(ZERO) { acc, r -> acc.add(r.adjustmentAmount) }.setScale(2, RoundingMode.HALF_UP)

        val totalReturned = adjRows
            .filter { it.adjustmentKind == AdvanceAdjustmentKind.CASH_RETURN }
            .fold(ZERO) { acc, r -> acc.add(r.adjustmentAmount) }.setScale(2, RoundingMode.HALF_UP)

        val activeCount = rows.count {
            it.advance.status == AdvanceStatus.ACTIVE || it.advance.status == AdvanceStatus.PARTIALLY_ADJUSTED
        }

        return AdvanceReportData(
            startDate = startDate,
            endDate = endDate,
            totalAdvanceGiven = totalGiven,
            totalAdvanceAdjusted = totalAdjusted,
            totalAdvanceReturned = totalReturned,
            totalRemainingAdvance = totalRemaining,
            activeAdvancesCount = activeCount,
            rows = rows,
            adjustmentHistory = adjRows
        )
    }

    fun computeOutstandingReport(
        allCustomers: List<Customer>,
        allTransactions: List<LedgerTransaction>,
        allAdvances: List<CustomerAdvance>,
        allCollections: List<MilkCollection>
    ): OutstandingReportData {
        val txByCust = allTransactions.groupBy { it.customerId }
        val advByCust = allAdvances.groupBy { it.customerId }
        val collByCust = allCollections.groupBy { it.customerId }

        val payableRows = mutableListOf<MilkPayableOutstandingRow>()
        val advanceRows = mutableListOf<AdvanceOutstandingRow>()

        for (cust in allCustomers.sortedBy { it.customerName.lowercase(Locale.US) }) {
            val custTx = txByCust[cust.customerId].orEmpty()
            val custAdv = advByCust[cust.customerId].orEmpty()
            val custColl = collByCust[cust.customerId].orEmpty()
            val summary = LedgerValidation.computeFinancialSummary(cust, custTx, custAdv, custColl)

            val credits = summary.openingBalance.add(summary.totalManualCredits).setScale(2, RoundingMode.HALF_UP)
            val paidAndAdj = summary.totalPayments
                .add(summary.totalAdvanceAdjusted)
                .add(summary.totalManualDebits)
                .setScale(2, RoundingMode.HALF_UP)
            val feedAdj = custTx
                .filter { it.status != LedgerTransactionStatus.REVERSED && it.transactionType == LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT }
                .fold(ZERO) { acc, t -> acc.add(t.debitAmount) }
            val totalDeductions = paidAndAdj.add(feedAdj).setScale(2, RoundingMode.HALF_UP)

            if (summary.outstandingPayableBalance.compareTo(BigDecimal.ZERO) != 0 ||
                summary.totalMilkAmount.compareTo(BigDecimal.ZERO) > 0 ||
                summary.pendingMilkCount > 0
            ) {
                payableRows.add(
                    MilkPayableOutstandingRow(
                        customer = cust,
                        openingAndManualCredits = credits,
                        confirmedMilkAmount = summary.totalMilkAmount,
                        paymentsAndAdjustments = totalDeductions,
                        remainingMilkPayable = summary.outstandingPayableBalance,
                        pendingMilkCount = summary.pendingMilkCount
                    )
                )
            }

            if (summary.remainingAdvanceBalance.compareTo(BigDecimal.ZERO) > 0 ||
                summary.totalAdvanceGiven.compareTo(BigDecimal.ZERO) > 0
            ) {
                advanceRows.add(
                    AdvanceOutstandingRow(
                        customer = cust,
                        advanceReceived = summary.totalAdvanceGiven,
                        advanceAdjusted = summary.totalAdvanceAdjusted,
                        advanceReturned = summary.totalAdvanceReturned,
                        remainingAdvanceBalance = summary.remainingAdvanceBalance
                    )
                )
            }
        }

        return OutstandingReportData(
            milkPayableRows = payableRows.sortedByDescending { it.remainingMilkPayable },
            totalConfirmedMilkAmount = payableRows.fold(ZERO) { acc, r -> acc.add(r.confirmedMilkAmount) }.setScale(2, RoundingMode.HALF_UP),
            totalPaymentsAndAdjustments = payableRows.fold(ZERO) { acc, r -> acc.add(r.paymentsAndAdjustments) }.setScale(2, RoundingMode.HALF_UP),
            totalRemainingMilkPayable = payableRows.fold(ZERO) { acc, r -> acc.add(r.remainingMilkPayable) }.setScale(2, RoundingMode.HALF_UP),
            advanceOutstandingRows = advanceRows.sortedByDescending { it.remainingAdvanceBalance },
            totalAdvanceReceived = advanceRows.fold(ZERO) { acc, r -> acc.add(r.advanceReceived) }.setScale(2, RoundingMode.HALF_UP),
            totalAdvanceAdjusted = advanceRows.fold(ZERO) { acc, r -> acc.add(r.advanceAdjusted) }.setScale(2, RoundingMode.HALF_UP),
            totalRemainingAdvanceBalance = advanceRows.fold(ZERO) { acc, r -> acc.add(r.remainingAdvanceBalance) }.setScale(2, RoundingMode.HALF_UP)
        )
    }

    fun computeFinancialSummary(
        startDate: String,
        endDate: String,
        collectionsInRange: List<MilkCollection>,
        transactionsInRange: List<LedgerTransaction>,
        advancesInRange: List<CustomerAdvance>,
        adjustmentsInRange: List<AdvanceAdjustment>,
        allTransactions: List<LedgerTransaction>,
        customersById: Map<Long, Customer>
    ): FinancialSummaryReportData {
        val periodColl = collectionsInRange.filter { it.collectionDate in startDate..endDate }
        val confirmedMilk = periodColl.fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }.setScale(2, RoundingMode.HALF_UP)
        val cowAmount = periodColl.filter { it.milkType == MilkType.COW }
            .fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }.setScale(2, RoundingMode.HALF_UP)
        val bufAmount = periodColl.filter { it.milkType == MilkType.BUFFALO }
            .fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }.setScale(2, RoundingMode.HALF_UP)
        val morningL = periodColl.filter { it.session == CollectionSession.MORNING }.sumOf { it.liters }
        val eveningL = periodColl.filter { it.session == CollectionSession.EVENING }.sumOf { it.liters }
        val pendingRows = periodColl.filter { !isConfirmed(it) }

        val paymentReport = computePaymentReport(startDate, endDate, transactionsInRange, customersById)
        val advanceReport = computeAdvanceReport(startDate, endDate, advancesInRange, adjustmentsInRange, allTransactions, customersById)

        return FinancialSummaryReportData(
            startDate = startDate,
            endDate = endDate,
            totalConfirmedMilkAmount = confirmedMilk,
            pendingRateCount = pendingRows.size,
            pendingRateLiters = pendingRows.sumOf { it.liters },
            totalPaymentsReceived = paymentReport.totalPaymentAmount,
            totalAdvancesReceived = advanceReport.totalAdvanceGiven,
            totalAdvanceAdjustments = advanceReport.totalAdvanceAdjusted,
            totalAdvanceReturned = advanceReport.totalAdvanceReturned,
            cowConfirmedAmount = cowAmount,
            buffaloConfirmedAmount = bufAmount,
            morningLiters = morningL,
            eveningLiters = eveningL,
            paymentModeTotals = paymentReport.modeTotals,
            hasExpenseRecords = false,
            totalExpenses = null,
            netProfit = null
        )
    }

    private fun computeTotalOutstandingPayable(
        allCustomers: List<Customer>,
        allTransactions: List<LedgerTransaction>,
        allAdvances: List<CustomerAdvance>,
        allCollections: List<MilkCollection>
    ): BigDecimal {
        val txByCust = allTransactions.groupBy { it.customerId }
        val advByCust = allAdvances.groupBy { it.customerId }
        val collByCust = allCollections.groupBy { it.customerId }
        return allCustomers.fold(ZERO) { acc, cust ->
            val summary = LedgerValidation.computeFinancialSummary(
                customer = cust,
                transactions = txByCust[cust.customerId].orEmpty(),
                advances = advByCust[cust.customerId].orEmpty(),
                collections = collByCust[cust.customerId].orEmpty()
            )
            acc.add(summary.outstandingPayableBalance)
        }.setScale(2, RoundingMode.HALF_UP)
    }

    fun computeFatSnfAnalysis(
        startDate: String,
        endDate: String,
        collectionsInRange: List<MilkCollection>,
        customersById: Map<Long, Customer>
    ): com.omkar.dairy.domain.model.FatSnfAnalysisReportData {
        val filtered = collectionsInRange.filter { it.collectionDate in startDate..endDate }
        val cowList = filtered.filter { it.milkType == MilkType.COW }
        val bufList = filtered.filter { it.milkType == MilkType.BUFFALO }
        val customerRows = filtered
            .groupBy { it.customerId }
            .map { (custId, list) ->
                val cust = customersById[custId]
                com.omkar.dairy.domain.model.FatSnfCustomerQualityRow(
                    customerId = custId,
                    customerCode = cust?.customerCode ?: list.firstOrNull()?.customerCodeSnapshot.orEmpty(),
                    customerName = cust?.customerName ?: list.firstOrNull()?.customerNameSnapshot.orEmpty(),
                    collectionCount = list.size,
                    totalLiters = list.sumOf { it.liters },
                    avgFat = weightedAvg(list) { it.fat },
                    avgSnf = weightedAvg(list) { it.snf },
                    minFat = list.minOfOrNull { it.fat } ?: 0.0,
                    maxFat = list.maxOfOrNull { it.fat } ?: 0.0,
                    minSnf = list.minOfOrNull { it.snf } ?: 0.0,
                    maxSnf = list.maxOfOrNull { it.snf } ?: 0.0,
                    confirmedAmount = list.fold(ZERO) { acc, c -> acc.add(confirmedAmountOf(c)) }.setScale(2, RoundingMode.HALF_UP)
                )
            }
            .sortedByDescending { it.totalLiters }

        return com.omkar.dairy.domain.model.FatSnfAnalysisReportData(
            startDate = startDate,
            endDate = endDate,
            totalRecords = filtered.size,
            totalLiters = filtered.sumOf { it.liters },
            overallAvgFat = weightedAvg(filtered) { it.fat },
            overallAvgSnf = weightedAvg(filtered) { it.snf },
            cowAvgFat = weightedAvg(cowList) { it.fat },
            cowAvgSnf = weightedAvg(cowList) { it.snf },
            buffaloAvgFat = weightedAvg(bufList) { it.fat },
            buffaloAvgSnf = weightedAvg(bufList) { it.snf },
            minFat = filtered.minOfOrNull { it.fat } ?: 0.0,
            maxFat = filtered.maxOfOrNull { it.fat } ?: 0.0,
            minSnf = filtered.minOfOrNull { it.snf } ?: 0.0,
            maxSnf = filtered.maxOfOrNull { it.snf } ?: 0.0,
            customerRows = customerRows,
            dailyTrend = buildDailyTrend(filtered)
        )
    }

    fun computeFeedSalesStockReport(
        startDate: String,
        endDate: String,
        products: List<com.omkar.dairy.domain.model.FeedProduct>,
        orders: List<com.omkar.dairy.domain.model.FeedOrder>,
        purchases: List<com.omkar.dairy.domain.model.FeedPurchase>,
        legacySales: List<com.omkar.dairy.domain.model.AnimalFeedSale> = emptyList()
    ): com.omkar.dairy.domain.model.FeedSalesStockReportData {
        val activeOrders = orders.filter { it.status == com.omkar.dairy.domain.model.FeedOrderStatus.COMPLETED }
        val rangeOrders = activeOrders.filter { it.saleDate in startDate..endDate }
        val rangeLegacy = legacySales.filter { it.saleDate in startDate..endDate }
        val rangePurchases = purchases.filter {
            it.status == com.omkar.dairy.domain.model.FeedPurchaseStatus.COMPLETED && it.purchaseDate in startDate..endDate
        }

        val itemsByProduct = rangeOrders.flatMap { it.items }.groupBy { it.productId }
        val productRows = products.map { p ->
            val soldItems = itemsByProduct[p.productId].orEmpty()
            val soldQty = soldItems.sumOf { it.quantity }
            val soldAmt = soldItems.fold(ZERO) { acc, item -> acc.add(item.lineTotal) }.setScale(2, RoundingMode.HALF_UP)
            com.omkar.dairy.domain.model.FeedProductStockRow(
                productId = p.productId,
                productCode = p.productCode,
                productName = p.productName,
                categoryName = p.category.name,
                unitLabel = p.unit.name,
                stockQuantity = p.stockQuantity,
                lowStockThreshold = p.lowStockThreshold,
                isLowStock = p.isLowStock,
                purchasePrice = p.purchasePrice.setScale(2, RoundingMode.HALF_UP),
                sellingPrice = p.sellingPrice.setScale(2, RoundingMode.HALF_UP),
                inventoryValue = p.inventoryValue,
                soldQuantityInRange = soldQty,
                soldAmountInRange = soldAmt
            )
        }.sortedWith(compareByDescending<com.omkar.dairy.domain.model.FeedProductStockRow> { it.isLowStock }.thenBy { it.productName.lowercase(Locale.US) })

        val totalOrderSales = rangeOrders.fold(ZERO) { acc, o -> acc.add(o.totalAmount) }
        val totalLegacySales = rangeLegacy.fold(ZERO) { acc, s -> acc.add(s.totalAmount) }
        val totalSales = totalOrderSales.add(totalLegacySales).setScale(2, RoundingMode.HALF_UP)

        val paidAtSale = rangeOrders.fold(ZERO) { acc, o -> acc.add(o.paidAtSaleAmount) }
            .add(rangeLegacy.filter { it.settlementMode == com.omkar.dairy.domain.model.FeedSettlementMode.CASH_PAID }.fold(ZERO) { acc, s -> acc.add(s.totalAmount) })
            .setScale(2, RoundingMode.HALF_UP)
        val billDeducted = rangeOrders.fold(ZERO) { acc, o -> acc.add(o.billDeductedAmount) }
            .add(rangeLegacy.filter { it.settlementMode == com.omkar.dairy.domain.model.FeedSettlementMode.DEDUCT_FROM_BILL }.fold(ZERO) { acc, s -> acc.add(s.totalAmount) })
            .setScale(2, RoundingMode.HALF_UP)
        val purchaseTotal = rangePurchases.fold(ZERO) { acc, pu -> acc.add(pu.totalAmount) }.setScale(2, RoundingMode.HALF_UP)
        val totalOutstanding = activeOrders.fold(ZERO) { acc, o -> acc.add(o.pendingDueAmount) }
            .add(legacySales.filter { it.settlementMode == com.omkar.dairy.domain.model.FeedSettlementMode.CREDIT_DUE }.fold(ZERO) { acc, s -> acc.add(s.totalAmount) })
            .setScale(2, RoundingMode.HALF_UP)
        val totalInvValue = products.filter { it.isActive }.fold(ZERO) { acc, p -> acc.add(p.inventoryValue) }.setScale(2, RoundingMode.HALF_UP)

        return com.omkar.dairy.domain.model.FeedSalesStockReportData(
            startDate = startDate,
            endDate = endDate,
            totalProducts = products.size,
            activeProducts = products.count { it.isActive },
            lowStockProductsCount = products.count { it.isLowStock },
            totalInventoryValue = totalInvValue,
            totalSalesAmountInRange = totalSales,
            totalPaidAtSaleInRange = paidAtSale,
            totalBillDeductedInRange = billDeducted,
            totalPurchaseAmountInRange = purchaseTotal,
            totalCustomerOutstanding = totalOutstanding,
            productRows = productRows,
            recentOrders = rangeOrders.sortedWith(compareByDescending<com.omkar.dairy.domain.model.FeedOrder> { it.saleDate }.thenByDescending { it.createdAt })
        )
    }

    fun computeFeedCustomerLedgerReport(
        startDate: String,
        endDate: String,
        customersById: Map<Long, Customer>,
        orders: List<com.omkar.dairy.domain.model.FeedOrder>,
        payments: List<com.omkar.dairy.domain.model.FeedCustomerPayment>,
        legacySales: List<com.omkar.dairy.domain.model.AnimalFeedSale> = emptyList()
    ): com.omkar.dairy.domain.model.FeedCustomerLedgerReportData {
        val activeOrders = orders.filter { it.status == com.omkar.dairy.domain.model.FeedOrderStatus.COMPLETED }
        val activePayments = payments.filter { it.status == com.omkar.dairy.domain.model.FeedPaymentStatus.POSTED }

        val rangeOrders = activeOrders.filter { it.saleDate in startDate..endDate }
        val rangePayments = activePayments.filter { it.paymentDate in startDate..endDate }
        val rangeLegacy = legacySales.filter { it.saleDate in startDate..endDate }

        val customerIds = (rangeOrders.map { it.customerId } +
            rangePayments.map { it.customerId } +
            rangeLegacy.map { it.customerId } +
            activeOrders.filter { it.pendingDueAmount > BigDecimal.ZERO }.map { it.customerId }).toSet()

        val rows = customerIds.map { custId ->
            val cust = customersById[custId]
            val cRangeOrders = rangeOrders.filter { it.customerId == custId }
            val cAllActiveOrders = activeOrders.filter { it.customerId == custId }
            val cRangePayments = rangePayments.filter { it.customerId == custId }
            val cRangeLegacy = rangeLegacy.filter { it.customerId == custId }

            val purchased = cRangeOrders.fold(ZERO) { acc, o -> acc.add(o.totalAmount) }
                .add(cRangeLegacy.fold(ZERO) { acc, l -> acc.add(l.totalAmount) })
                .setScale(2, RoundingMode.HALF_UP)

            val paidDirect = cRangeOrders.fold(ZERO) { acc, o -> acc.add(o.paidAtSaleAmount) }
                .add(cRangePayments.fold(ZERO) { acc, p -> acc.add(p.amount) })
                .add(cRangeLegacy.filter { it.settlementMode == com.omkar.dairy.domain.model.FeedSettlementMode.CASH_PAID }.fold(ZERO) { acc, l -> acc.add(l.totalAmount) })
                .setScale(2, RoundingMode.HALF_UP)

            val billDeducted = cRangeOrders.fold(ZERO) { acc, o -> acc.add(o.billDeductedAmount) }
                .add(cRangeLegacy.filter { it.settlementMode == com.omkar.dairy.domain.model.FeedSettlementMode.DEDUCT_FROM_BILL }.fold(ZERO) { acc, l -> acc.add(l.totalAmount) })
                .setScale(2, RoundingMode.HALF_UP)

            val currentDue = cAllActiveOrders.fold(ZERO) { acc, o -> acc.add(o.pendingDueAmount) }
                .add(legacySales.filter { it.customerId == custId && it.settlementMode == com.omkar.dairy.domain.model.FeedSettlementMode.CREDIT_DUE }.fold(ZERO) { acc, l -> acc.add(l.totalAmount) })
                .setScale(2, RoundingMode.HALF_UP)

            val code = cust?.customerCode
                ?: cAllActiveOrders.firstOrNull()?.customerCodeSnapshot
                ?: "CUST-$custId"
            val name = cust?.customerName
                ?: cAllActiveOrders.firstOrNull()?.customerNameSnapshot
                ?: cRangePayments.firstOrNull()?.customerNameSnapshot
                ?: ""

            com.omkar.dairy.domain.model.FeedCustomerLedgerReportRow(
                customerId = custId,
                customerCode = code,
                customerName = name,
                mobileNumber = cust?.mobileNumber ?: cAllActiveOrders.firstOrNull()?.customerMobileSnapshot.orEmpty(),
                ordersCount = cRangeOrders.size + cRangeLegacy.size,
                totalFeedPurchased = purchased,
                totalFeedPaidDirect = paidDirect,
                totalFeedBillDeducted = billDeducted,
                feedOutstandingDue = currentDue,
                lastOrderDate = (cAllActiveOrders.map { it.saleDate } + cRangeLegacy.map { it.saleDate }).maxOrNull()
            )
        }.sortedByDescending { it.feedOutstandingDue }

        return com.omkar.dairy.domain.model.FeedCustomerLedgerReportData(
            startDate = startDate,
            endDate = endDate,
            totalCustomersWithFeed = rows.size,
            totalSalesAmount = rows.fold(ZERO) { acc, r -> acc.add(r.totalFeedPurchased) }.setScale(2, RoundingMode.HALF_UP),
            totalDirectPaid = rows.fold(ZERO) { acc, r -> acc.add(r.totalFeedPaidDirect) }.setScale(2, RoundingMode.HALF_UP),
            totalBillDeducted = rows.fold(ZERO) { acc, r -> acc.add(r.totalFeedBillDeducted) }.setScale(2, RoundingMode.HALF_UP),
            totalOutstandingDue = rows.fold(ZERO) { acc, r -> acc.add(r.feedOutstandingDue) }.setScale(2, RoundingMode.HALF_UP),
            rows = rows
        )
    }

    fun percentDelta(current: Double, previous: Double): Double {
        if (previous == 0.0) {
            return if (current == 0.0) 0.0 else 100.0
        }
        return BigDecimal.valueOf(((current - previous) / kotlin.math.abs(previous)) * 100.0)
            .setScale(1, RoundingMode.HALF_UP)
            .toDouble()
    }

    fun percentDelta(current: BigDecimal, previous: BigDecimal): Double {
        return percentDelta(current.toDouble(), previous.toDouble())
    }
}
