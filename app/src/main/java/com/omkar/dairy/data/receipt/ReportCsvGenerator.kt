package com.omkar.dairy.data.receipt

import android.content.Context
import com.omkar.dairy.domain.model.AdvanceReportData
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CustomerWiseReportData
import com.omkar.dairy.domain.model.DailyMilkReportData
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.DairyPerformanceReportData
import com.omkar.dairy.domain.model.FatSnfAnalysisReportData
import com.omkar.dairy.domain.model.FeedCustomerLedgerReportData
import com.omkar.dairy.domain.model.FeedSalesStockReportData
import com.omkar.dairy.domain.model.FinancialSummaryReportData
import com.omkar.dairy.domain.model.IncomeLineSummary
import com.omkar.dairy.domain.model.MilkTypeReportData
import com.omkar.dairy.domain.model.MonthlyReportData
import com.omkar.dairy.domain.model.OutstandingReportData
import com.omkar.dairy.domain.model.PaymentReportData
import com.omkar.dairy.domain.model.PeriodComparisonReportData
import com.omkar.dairy.domain.model.ProfitLossStatement
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.domain.model.SessionReportData
import com.omkar.dairy.domain.model.YearlyReportData
import com.omkar.dairy.domain.usecase.DairyFinanceValidation
import java.io.File
import java.math.BigDecimal
import java.util.Locale

/**
 * Excel-compatible UTF-8 BOM CSV exporter for all Phase 7 & Phase 15 report categories.
 * Escapes CSV formula injection characters via DairyFinanceValidation.escapeCsvCell.
 */
object ReportCsvGenerator {

    fun buildCsvFile(context: Context, prefix: String, token: String): File {
        val safeToken = token.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val dir = File(context.filesDir, "reports").apply { if (!exists()) mkdirs() }
        return File(dir, "${prefix}_${safeToken}.csv")
    }

    private fun writeCsv(
        file: File,
        title: String,
        period: String,
        headers: List<String>,
        rows: List<List<String>>
    ): Boolean {
        return runCatching {
            file.parentFile?.mkdirs()
            val sb = StringBuilder()
            sb.append('\uFEFF') // UTF-8 BOM for Excel Devanagari compatibility
            sb.append(DairyFinanceValidation.escapeCsvCell(title)).append(',')
                .append(DairyFinanceValidation.escapeCsvCell(period)).append('\n')
            sb.append(headers.joinToString(",") { DairyFinanceValidation.escapeCsvCell(it) }).append('\n')
            rows.forEach { r ->
                sb.append(r.joinToString(",") { DairyFinanceValidation.escapeCsvCell(it) }).append('\n')
            }
            file.writeText(sb.toString(), Charsets.UTF_8)
            file.exists() && file.length() > 0L
        }.getOrDefault(false)
    }

    fun exportDailyReportCsv(file: File, report: DailyMilkReportData, language: AppLanguage): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val headers = listOf(
            if (isMr) "दिनांक" else "Date",
            if (isMr) "सत्र" else "Session",
            if (isMr) "ग्राहक कोड" else "Customer Code",
            if (isMr) "ग्राहक नाव" else "Customer Name",
            if (isMr) "प्रकार" else "Milk Type",
            if (isMr) "लिटर" else "Liters",
            "Fat",
            "SNF",
            if (isMr) "दर" else "Rate",
            if (isMr) "रक्कम" else "Amount",
            if (isMr) "स्थिती" else "Rate Status"
        )
        val rows = report.collections.map { c ->
            listOf(
                c.collectionDate,
                c.session.name,
                c.customerCodeSnapshot,
                c.customerNameSnapshot,
                c.milkType.name,
                dec2(c.liters),
                dec2(c.fat),
                dec2(c.snf),
                c.ratePerLiter?.toPlainString() ?: "-",
                c.totalAmount?.toPlainString() ?: "-",
                c.rateStatus.name
            )
        }
        return writeCsv(file, ReportCategory.DAILY.name, "${report.startDate} to ${report.endDate}", headers, rows)
    }

    fun exportMonthlyReportCsv(file: File, report: MonthlyReportData, language: AppLanguage): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val headers = listOf(
            if (isMr) "दिनांक" else "Date",
            if (isMr) "गाय (L)" else "Cow (L)",
            if (isMr) "म्हैस (L)" else "Buffalo (L)",
            if (isMr) "सकाळ (L)" else "Morning (L)",
            if (isMr) "संध्याकाळ (L)" else "Evening (L)",
            if (isMr) "एकूण (L)" else "Total (L)",
            if (isMr) "रक्कम" else "Confirmed Amount",
            if (isMr) "प्रलंबित" else "Pending Count"
        )
        val rows = report.dayWiseSummaries.map { d ->
            listOf(
                d.dateIso,
                dec2(d.cowLiters),
                dec2(d.buffaloLiters),
                dec2(d.morningLiters),
                dec2(d.eveningLiters),
                dec2(d.totalLiters),
                d.confirmedAmount.toPlainString(),
                d.pendingCount.toString()
            )
        }
        return writeCsv(file, ReportCategory.MONTHLY.name, "${report.startDate} to ${report.endDate}", headers, rows)
    }

    fun exportYearlyReportCsv(file: File, report: YearlyReportData, language: AppLanguage): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val headers = listOf(
            if (isMr) "महिना" else "Month",
            if (isMr) "गाय (L)" else "Cow (L)",
            if (isMr) "म्हैस (L)" else "Buffalo (L)",
            if (isMr) "एकूण (L)" else "Total (L)",
            if (isMr) "निश्चित दूध रक्कम" else "Confirmed Milk",
            if (isMr) "पेमेंट" else "Payments",
            if (isMr) "अॅडव्हान्स" else "Advance"
        )
        val rows = report.monthWiseComparisons.map { m ->
            listOf(
                m.monthKey,
                dec2(m.cowLiters),
                dec2(m.buffaloLiters),
                dec2(m.totalLiters),
                m.confirmedAmount.toPlainString(),
                m.paymentsAmount.toPlainString(),
                m.advanceAmount.toPlainString()
            )
        }
        return writeCsv(file, ReportCategory.YEARLY.name, report.year.toString(), headers, rows)
    }

    fun exportCustomerReportCsv(file: File, report: CustomerWiseReportData, language: AppLanguage): Boolean {
        val isMr = language == AppLanguage.MARATHI
        val headers = listOf(
            if (isMr) "दिनांक" else "Date",
            if (isMr) "प्रकार" else "Type",
            if (isMr) "तपशील" else "Description",
            if (isMr) "जमा" else "Credit",
            if (isMr) "नावे" else "Debit",
            if (isMr) "शिल्लक" else "Running Balance"
        )
        val rows = report.transactions.map { row ->
            val tx = row.transaction
            listOf(
                tx.transactionDate,
                tx.transactionType.name,
                tx.description,
                tx.creditAmount.toPlainString(),
                tx.debitAmount.toPlainString(),
                row.runningPayableBalance.toPlainString()
            )
        }
        return writeCsv(
            file,
            "${report.customer.customerName} (${report.customer.customerCode})",
            "${report.startDate} to ${report.endDate}",
            headers,
            rows
        )
    }

    fun exportMilkTypeReportCsv(file: File, report: MilkTypeReportData): Boolean {
        val headers = listOf("Date", "Session", "Customer Code", "Customer Name", "Liters", "Fat", "SNF", "Rate", "Amount")
        val rows = report.collections.map { c ->
            listOf(
                c.collectionDate,
                c.session.name,
                c.customerCodeSnapshot,
                c.customerNameSnapshot,
                dec2(c.liters),
                dec2(c.fat),
                dec2(c.snf),
                c.ratePerLiter?.toPlainString() ?: "-",
                c.totalAmount?.toPlainString() ?: "-"
            )
        }
        return writeCsv(file, "${report.milkType.name}_MILK_REPORT", "${report.startDate} to ${report.endDate}", headers, rows)
    }

    fun exportSessionReportCsv(file: File, report: SessionReportData): Boolean {
        val headers = listOf("Date", "Milk Type", "Customer Code", "Customer Name", "Liters", "Fat", "SNF", "Rate", "Amount")
        val rows = report.collections.map { c ->
            listOf(
                c.collectionDate,
                c.milkType.name,
                c.customerCodeSnapshot,
                c.customerNameSnapshot,
                dec2(c.liters),
                dec2(c.fat),
                dec2(c.snf),
                c.ratePerLiter?.toPlainString() ?: "-",
                c.totalAmount?.toPlainString() ?: "-"
            )
        }
        return writeCsv(file, "${report.session.name}_SESSION_REPORT", "${report.startDate} to ${report.endDate}", headers, rows)
    }

    fun exportPaymentReportCsv(file: File, report: PaymentReportData): Boolean {
        val headers = listOf("Date", "Customer Code", "Customer Name", "Mode", "Reference", "Ledger Ref", "Amount")
        val rows = report.rows.map { r ->
            listOf(
                r.paymentDate,
                r.customerCode,
                r.customerName,
                r.paymentMode.name,
                r.referenceNumber ?: "-",
                r.relatedLedgerReference,
                r.amount.toPlainString()
            )
        }
        return writeCsv(file, ReportCategory.PAYMENT.name, "${report.startDate} to ${report.endDate}", headers, rows)
    }

    fun exportAdvanceReportCsv(file: File, report: AdvanceReportData): Boolean {
        val headers = listOf("Date", "Customer Code", "Customer Name", "Original Amount", "Adjusted/Returned", "Remaining", "Status")
        val rows = report.rows.map { r ->
            listOf(
                r.advance.advanceDate,
                r.advance.customerCode,
                r.advance.customerName,
                r.advance.originalAmount.toPlainString(),
                r.adjustedOrReturnedAmount.toPlainString(),
                r.advance.remainingAmount.toPlainString(),
                r.advance.status.name
            )
        }
        return writeCsv(file, ReportCategory.ADVANCE.name, "${report.startDate} to ${report.endDate}", headers, rows)
    }

    fun exportOutstandingReportCsv(file: File, report: OutstandingReportData): Boolean {
        val headers = listOf("Section", "Customer Code", "Customer Name", "Billed/Given", "Paid/Adjusted", "Balance")
        val rows = mutableListOf<List<String>>()
        report.milkPayableRows.forEach { r ->
            rows += listOf(
                "MILK_PAYABLE",
                r.customer.customerCode,
                r.customer.customerName,
                r.confirmedMilkAmount.toPlainString(),
                r.paymentsAndAdjustments.toPlainString(),
                r.remainingMilkPayable.toPlainString()
            )
        }
        report.advanceOutstandingRows.forEach { r ->
            rows += listOf(
                "ADVANCE_OUTSTANDING",
                r.customer.customerCode,
                r.customer.customerName,
                r.advanceReceived.toPlainString(),
                r.advanceAdjusted.toPlainString(),
                r.remainingAdvanceBalance.toPlainString()
            )
        }
        return writeCsv(file, ReportCategory.OUTSTANDING.name, "Cumulative", headers, rows)
    }

    fun exportFinancialSummaryCsv(file: File, report: FinancialSummaryReportData): Boolean {
        val headers = listOf("Metric", "Value")
        val rows = listOf(
            listOf("Confirmed Milk Amount", report.totalConfirmedMilkAmount.toPlainString()),
            listOf("Cow Milk Amount", report.cowConfirmedAmount.toPlainString()),
            listOf("Buffalo Milk Amount", report.buffaloConfirmedAmount.toPlainString()),
            listOf("Payments Paid", report.totalPaymentsReceived.toPlainString()),
            listOf("Advances Given", report.totalAdvancesReceived.toPlainString()),
            listOf("Advance Adjustments", report.totalAdvanceAdjustments.toPlainString()),
            listOf("Total Expenses", report.totalExpenses?.toPlainString() ?: "Unavailable"),
            listOf("Net Profit", report.netProfit?.toPlainString() ?: "Unavailable")
        )
        return writeCsv(file, ReportCategory.FINANCIAL_SUMMARY.name, "${report.startDate} to ${report.endDate}", headers, rows)
    }

    fun exportFatSnfReportCsv(file: File, report: FatSnfAnalysisReportData): Boolean {
        val headers = listOf("Customer Code", "Customer Name", "Entries", "Liters", "Avg Fat", "Avg SNF", "Min-Max Fat", "Min-Max SNF", "Amount")
        val rows = report.customerRows.map { r ->
            listOf(
                r.customerCode,
                r.customerName,
                r.collectionCount.toString(),
                dec2(r.totalLiters),
                dec2(r.avgFat),
                dec2(r.avgSnf),
                "${dec2(r.minFat)} - ${dec2(r.maxFat)}",
                "${dec2(r.minSnf)} - ${dec2(r.maxSnf)}",
                r.confirmedAmount.toPlainString()
            )
        }
        return writeCsv(file, ReportCategory.FAT_SNF_ANALYSIS.name, "${report.startDate} to ${report.endDate}", headers, rows)
    }

    fun exportFeedSalesStockCsv(file: File, report: FeedSalesStockReportData): Boolean {
        val headers = listOf("Product Code", "Product Name", "Category", "Unit", "Stock Qty", "Low Stock", "Purchase Price", "Selling Price", "Stock Value", "Sold Qty", "Sold Amount")
        val rows = report.productRows.map { r ->
            listOf(
                r.productCode,
                r.productName,
                r.categoryName,
                r.unitLabel,
                dec2(r.stockQuantity),
                if (r.isLowStock) "LOW" else "OK",
                r.purchasePrice.toPlainString(),
                r.sellingPrice.toPlainString(),
                r.inventoryValue.toPlainString(),
                dec2(r.soldQuantityInRange),
                r.soldAmountInRange.toPlainString()
            )
        }
        return writeCsv(file, ReportCategory.ANIMAL_FEED_SALES_STOCK.name, "${report.startDate} to ${report.endDate}", headers, rows)
    }

    fun exportFeedCustomerLedgerCsv(file: File, report: FeedCustomerLedgerReportData): Boolean {
        val headers = listOf("Customer Code", "Customer Name", "Mobile", "Orders", "Feed Purchased", "Paid Direct", "Bill Deducted", "Outstanding Due", "Last Order")
        val rows = report.rows.map { r ->
            listOf(
                r.customerCode,
                r.customerName,
                r.mobileNumber,
                r.ordersCount.toString(),
                r.totalFeedPurchased.toPlainString(),
                r.totalFeedPaidDirect.toPlainString(),
                r.totalFeedBillDeducted.toPlainString(),
                r.feedOutstandingDue.toPlainString(),
                r.lastOrderDate ?: "-"
            )
        }
        return writeCsv(file, ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER.name, "${report.startDate} to ${report.endDate}", headers, rows)
    }

    fun exportDairyPerformanceCsv(file: File, report: DairyPerformanceReportData): Boolean {
        val headers = listOf("Dairy Code", "Dairy Name", "Owner Name", "Customers", "Total Liters", "Cow Liters", "Buffalo Liters", "Avg Fat", "Avg SNF", "Milk Bill", "Feed Sales", "Income", "Expenses", "Net P&L")
        val rows = report.rows.map { r ->
            listOf(
                r.dairyCode,
                r.dairyName,
                r.ownerName,
                r.customerCount.toString(),
                dec2(r.totalLiters),
                dec2(r.cowLiters),
                dec2(r.buffaloLiters),
                dec2(r.avgFat),
                dec2(r.avgSnf),
                r.confirmedMilkAmount.toPlainString(),
                r.feedSalesAmount.toPlainString(),
                r.totalIncome.toPlainString(),
                r.totalExpenses.toPlainString(),
                r.netProfitOrLoss.toPlainString()
            )
        }
        return writeCsv(file, ReportCategory.DAIRY_PERFORMANCE.name, "${report.startDate} to ${report.endDate}", headers, rows)
    }

    fun exportPeriodComparisonCsv(file: File, report: PeriodComparisonReportData): Boolean {
        val headers = listOf("Period", "Range", "Total Liters", "Cow Liters", "Buffalo Liters", "Avg Fat", "Avg SNF", "Income", "Expenses", "Net P&L")
        val rows = listOf(
            report.currentMonth,
            report.previousMonth,
            report.currentYear,
            report.previousYear
        ).map { m ->
            listOf(
                m.periodLabel,
                "${m.startDate} to ${m.endDate}",
                dec2(m.totalLiters),
                dec2(m.cowLiters),
                dec2(m.buffaloLiters),
                dec2(m.avgFat),
                dec2(m.avgSnf),
                m.totalIncome.toPlainString(),
                m.totalExpenses.toPlainString(),
                m.netProfitOrLoss.toPlainString()
            )
        }
        return writeCsv(file, ReportCategory.MONTHLY_YEARLY_COMPARISON.name, "MoM_${report.currentMonth.periodLabel}_YoY_${report.currentYear.periodLabel}", headers, rows)
    }

    fun exportExpensesCsv(file: File, startDate: String, endDate: String, expenses: List<DairyExpense>): Boolean {
        val headers = listOf("Date", "Expense #", "Category", "Title", "Vendor", "Mode", "Status", "Amount")
        val rows = expenses.map { e ->
            listOf(
                e.expenseDate,
                e.expenseNumber,
                e.customCategoryName ?: e.category.name,
                e.title,
                e.paidTo ?: "-",
                e.paymentMode.name,
                e.paymentStatus.name,
                e.amount.toPlainString()
            )
        }
        return writeCsv(file, ReportCategory.DAIRY_EXPENSES.name, "$startDate to $endDate", headers, rows)
    }

    fun exportIncomeCsv(file: File, startDate: String, endDate: String, lines: List<IncomeLineSummary>): Boolean {
        val headers = listOf("Date", "Source", "Category", "Ref #", "Title", "Party", "Mode", "Billed", "Collected", "Outstanding")
        val rows = lines.map { l ->
            listOf(
                l.dateIso,
                l.sourceLabel,
                l.category.name,
                l.recordNumber,
                l.title,
                l.partyName ?: "-",
                l.paymentMode.name,
                l.totalAmount.toPlainString(),
                l.collectedAmount.toPlainString(),
                l.outstandingAmount.toPlainString()
            )
        }
        return writeCsv(file, ReportCategory.DAIRY_INCOME.name, "$startDate to $endDate", headers, rows)
    }

    fun exportProfitLossCsv(file: File, pl: ProfitLossStatement): Boolean {
        val headers = listOf("Section", "Particulars", "Count", "Amount")
        val rows = mutableListOf<List<String>>()
        pl.incomeByCategory.forEach { rows += listOf("INCOME", it.label, it.count.toString(), it.totalAmount.toPlainString()) }
        rows += listOf("TOTAL INCOME", "Collected: ${pl.totalCashCollected.toPlainString()} | Due: ${pl.totalCustomerOutstanding.toPlainString()}", "", pl.totalRecognizedIncome.toPlainString())
        pl.expenseByCategory.forEach { rows += listOf("EXPENSE", it.label, it.count.toString(), it.totalAmount.toPlainString()) }
        rows += listOf("TOTAL EXPENSE", "Paid: ${pl.paidExpensesTotal.toPlainString()} | Pending: ${pl.pendingExpensesTotal.toPlainString()}", "", pl.totalExpenses.toPlainString())
        rows += listOf(if (pl.isProfit) "NET PROFIT" else "NET LOSS", "Income - Expenses", "", pl.netProfitOrLoss.toPlainString())
        return writeCsv(file, ReportCategory.PROFIT_LOSS.name, "${pl.startDate} to ${pl.endDate}", headers, rows)
    }

    private fun dec2(value: Double): String = String.format(Locale.US, "%.2f", value)
}
