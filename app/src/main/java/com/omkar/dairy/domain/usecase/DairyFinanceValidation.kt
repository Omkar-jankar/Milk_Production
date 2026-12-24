package com.omkar.dairy.domain.usecase

import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.FinanceDatePreset
import com.omkar.dairy.domain.model.IncomeCategory
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale

object DairyFinanceValidation {
    val ZERO: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)

    fun parseScale2(raw: String?): BigDecimal {
        if (raw.isNullOrBlank()) return ZERO
        return runCatching {
            BigDecimal(raw.trim()).setScale(2, RoundingMode.HALF_UP)
        }.getOrElse { ZERO }
    }

    fun isPositiveAmount(amount: BigDecimal?): Boolean {
        return amount != null && amount.compareTo(BigDecimal.ZERO) > 0
    }

    fun isValidIsoDate(dateStr: String): Boolean {
        if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(dateStr.trim())) return false
        val parts = dateStr.trim().split("-")
        val y = parts[0].toIntOrNull() ?: return false
        val m = parts[1].toIntOrNull() ?: return false
        val d = parts[2].toIntOrNull() ?: return false
        if (y < 2000 || y > 2100 || m !in 1..12 || d !in 1..31) return false
        return runCatching {
            val cal = Calendar.getInstance().apply {
                isLenient = false
                set(y, m - 1, d, 0, 0, 0)
            }
            cal.get(Calendar.YEAR) == y &&
                cal.get(Calendar.MONTH) == m - 1 &&
                cal.get(Calendar.DAY_OF_MONTH) == d
        }.getOrDefault(false)
    }

    fun normalizeName(raw: String): String =
        raw.trim().lowercase(Locale.US).replace(Regex("\\s+"), " ")

    fun buildExpenseDuplicateKey(
        dairyId: Long,
        dateIso: String,
        category: ExpenseCategory,
        customCategoryName: String?,
        title: String,
        amount: BigDecimal,
        paymentMode: PaymentMode,
        paidTo: String?
    ): String {
        val raw = listOf(
            "EXP",
            dairyId.toString(),
            dateIso.trim(),
            category.name,
            normalizeName(customCategoryName.orEmpty()),
            normalizeName(title),
            amount.setScale(2, RoundingMode.HALF_UP).toPlainString(),
            paymentMode.name,
            normalizeName(paidTo.orEmpty())
        ).joinToString("|")
        return sha256Short(raw)
    }

    fun buildIncomeDuplicateKey(
        dairyId: Long,
        dateIso: String,
        category: IncomeCategory,
        title: String,
        amount: BigDecimal,
        paymentMode: PaymentMode,
        receivedFrom: String?,
        referenceNumber: String?
    ): String {
        val raw = listOf(
            "INC",
            dairyId.toString(),
            dateIso.trim(),
            category.name,
            normalizeName(title),
            amount.setScale(2, RoundingMode.HALF_UP).toPlainString(),
            paymentMode.name,
            normalizeName(receivedFrom.orEmpty()),
            normalizeName(referenceNumber.orEmpty())
        ).joinToString("|")
        return sha256Short(raw)
    }

    fun resolveDateRange(
        preset: FinanceDatePreset,
        customStart: String = "",
        customEnd: String = ""
    ): Pair<String, String> {
        val cal = Calendar.getInstance()
        val today = DateTimeFormatterUtil.todayIsoDate()
        return when (preset) {
            FinanceDatePreset.TODAY -> today to today
            FinanceDatePreset.YESTERDAY -> {
                cal.add(Calendar.DAY_OF_YEAR, -1)
                val y = formatCal(cal)
                y to y
            }
            FinanceDatePreset.THIS_WEEK -> {
                cal.set(Calendar.DAY_OF_WEEK, cal.firstDayOfWeek)
                val start = formatCal(cal)
                start to today
            }
            FinanceDatePreset.THIS_MONTH -> {
                val start = today.substring(0, 7) + "-01"
                start to today
            }
            FinanceDatePreset.PREVIOUS_MONTH -> {
                cal.add(Calendar.MONTH, -1)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                val start = formatCal(cal)
                cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                val end = formatCal(cal)
                start to end
            }
            FinanceDatePreset.THIS_YEAR -> {
                val year = today.substring(0, 4)
                "$year-01-01" to "$year-12-31"
            }
            FinanceDatePreset.ALL -> "2000-01-01" to "2099-12-31"
            FinanceDatePreset.CUSTOM -> {
                val s = if (isValidIsoDate(customStart)) customStart.trim() else today.substring(0, 7) + "-01"
                val e = if (isValidIsoDate(customEnd)) customEnd.trim() else today
                if (s <= e) s to e else e to s
            }
        }
    }

    fun escapeCsvCell(raw: String?): String {
        val text = raw.orEmpty()
        val isPureNegativeNumber = Regex("""^-\d+(\.\d+)?$""").matches(text)
        val trimmedLeading = text.trimStart(' ', '\t', '\r', '\n')
        val startsWithFormulaChar = trimmedLeading.startsWith("=") ||
            trimmedLeading.startsWith("+") ||
            trimmedLeading.startsWith("-") ||
            trimmedLeading.startsWith("@")
        val startsWithControlPrefix = text.startsWith("\t") ||
            text.startsWith("\r") ||
            text.startsWith("\n")
        val formulaSafe = if (!isPureNegativeNumber && (startsWithFormulaChar || startsWithControlPrefix)) {
            "'$text"
        } else {
            text
        }
        val needsQuotes = formulaSafe.contains(',') || formulaSafe.contains('"') ||
            formulaSafe.contains('\n') || formulaSafe.contains('\r')
        val sanitized = formulaSafe.replace("\"", "\"\"")
        return if (needsQuotes) "\"$sanitized\"" else sanitized
    }

    private fun formatCal(cal: Calendar): String = String.format(
        Locale.US,
        "%04d-%02d-%02d",
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH)
    )

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}
