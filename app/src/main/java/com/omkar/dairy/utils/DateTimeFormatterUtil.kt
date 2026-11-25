package com.omkar.dairy.utils

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object DateTimeFormatterUtil {
    private val isoRegex = Regex("\\d{4}-\\d{2}-\\d{2}")

    fun todayIsoDate(nowMillis: Long = System.currentTimeMillis()): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return formatter.format(Date(nowMillis))
    }

    fun formatIndianDate(isoDate: String): String {
        if (!isValidIsoDate(isoDate)) return isoDate
        val parts = isoDate.split("-")
        return "${parts[2]}/${parts[1]}/${parts[0]}"
    }

    fun isValidIsoDate(isoDate: String): Boolean {
        if (!isoRegex.matches(isoDate)) return false
        return runCatching {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                isLenient = false
            }
            sdf.parse(isoDate) != null
        }.getOrDefault(false)
    }

    fun isFutureIsoDate(isoDate: String, todayIso: String = todayIsoDate()): Boolean {
        if (!isValidIsoDate(isoDate) || !isValidIsoDate(todayIso)) return false
        return isoDate > todayIso
    }

    fun isoDateToEpochMillis(isoDate: String): Long? {
        if (!isValidIsoDate(isoDate)) return null
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }.parse(isoDate)?.time
        }.getOrNull()
    }

    fun shiftIsoDate(isoDate: String, daysDelta: Int): String {
        val baseMillis = isoDateToEpochMillis(isoDate) ?: return isoDate
        val cal = Calendar.getInstance().apply {
            timeInMillis = baseMillis
            add(Calendar.DAY_OF_MONTH, daysDelta)
        }
        return todayIsoDate(cal.timeInMillis)
    }

    fun formatDisplayDate(nowMillis: Long = System.currentTimeMillis(), languageCode: String): String {
        val locale = Locale.forLanguageTag(languageCode)
        val formatter = SimpleDateFormat("dd MMM yyyy", locale)
        return formatter.format(Date(nowMillis))
    }

    fun formatTimestamp(timestampMillis: Long, languageCode: String): String {
        val locale = Locale.forLanguageTag(languageCode)
        val formatter = SimpleDateFormat("dd MMM, hh:mm a", locale)
        return formatter.format(Date(timestampMillis))
    }
}
