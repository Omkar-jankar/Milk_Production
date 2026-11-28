package com.omkar.dairy.domain.usecase

import com.omkar.dairy.domain.model.AppLanguage
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Offline Indian currency amount-in-words converter supporting Marathi and English (Crore/Lakh/Thousand).
 */
object IndianMoneyWords {

    private val enUnits = arrayOf(
        "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
        "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
        "Seventeen", "Eighteen", "Nineteen"
    )
    private val enTens = arrayOf(
        "", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"
    )

    private val mrZeroTo99 = arrayOf(
        "शून्य", "एक", "दोन", "तीन", "चार", "पाच", "सहा", "सात", "आठ", "नऊ",
        "दहा", "अकरा", "बारा", "तेरा", "चौदा", "पंधरा", "सोळा", "सतरा", "अठरा", "एकोणीस",
        "वीस", "एकवीस", "बावीस", "तेवीस", "चोवीस", "पंचवीस", "सव्वीस", "सत्तावीस", "अठ्ठावीस", "एकोणतीस",
        "तीस", "एकतीस", "बत्तीस", "तेहतीस", "चौतीस", "पस्तीस", "छत्तीस", "सदतीस", "अडतीस", "एकोणचाळीस",
        "चाळीस", "एक्केचाळीस", "बेचाळीस", "त्रेचाळीस", "चव्वेचाळीस", "पंचेचाळीस", "सेहेचाळीस", "सत्तेचाळीस", "अठ्ठेचाळीस", "एकोणपन्नास",
        "पन्नास", "एक्कावन्न", "बावन्न", "त्रेपन्न", "चोपन्न", "पंचावन्न", "छप्पन्न", "सत्तावन्न", "अठ्ठावन्न", "एकोणसाठ",
        "साठ", "एकसष्ठ", "बासष्ठ", "त्रेसष्ठ", "चौसष्ठ", "पासष्ठ", "सहासष्ठ", "सदुसष्ठ", "अडुसष्ठ", "एकोणसत्तर",
        "सत्तर", "एक्काहत्तर", "बाहत्तर", "त्र्याहत्तर", "चौऱ्याहत्तर", "पंच्याहत्तर", "शहात्तर", "सत्याहत्तर", "अठ्ठ्याहत्तर", "एकोणऐंशी",
        "ऐंशी", "एक्क्याऐंशी", "ब्याऐंशी", "त्र्याऐंशी", "चौऱ्याऐंशी", "पंच्याऐंशी", "शहाऐंशी", "सत्याऐंशी", "अठ्ठ्याऐंशी", "एकोणनव्वद",
        "नव्वद", "एक्क्याण्णव", "ब्याण्णव", "त्र्याण्णव", "चौऱ्याण्णव", "पंच्याण्णव", "शहाण्णव", "सत्याण्णव", "अठ्ठ्याण्णव", "नव्व्याण्णव"
    )

    fun toWords(amount: BigDecimal, language: AppLanguage): String {
        val scaled = amount.abs().setScale(2, RoundingMode.HALF_UP)
        val rupees = scaled.toBigInteger().toLong()
        val paise = scaled.remainder(BigDecimal.ONE).movePointRight(2).toInt()
        return when (language) {
            AppLanguage.MARATHI -> toMarathiWords(rupees, paise)
            AppLanguage.ENGLISH -> toEnglishWords(rupees, paise)
        }
    }

    private fun toEnglishWords(rupees: Long, paise: Int): String {
        val rupeeWords = if (rupees == 0L) "Zero" else convertIndianEnglish(rupees)
        return if (paise > 0) {
            "Rupees $rupeeWords and ${convertIndianEnglish(paise.toLong())} Paise Only"
        } else {
            "Rupees $rupeeWords Only"
        }
    }

    private fun toMarathiWords(rupees: Long, paise: Int): String {
        val rupeeWords = if (rupees == 0L) "शून्य" else convertIndianMarathi(rupees)
        return if (paise > 0) {
            "रुपये $rupeeWords आणि ${mrZeroTo99[paise]} पैसे फक्त"
        } else {
            "रुपये $rupeeWords फक्त"
        }
    }

    private fun convertIndianEnglish(n: Long): String {
        if (n < 20) return enUnits[n.toInt()]
        if (n < 100) {
            val tens = enTens[(n / 10).toInt()]
            val unit = enUnits[(n % 10).toInt()]
            return if (unit.isEmpty()) tens else "$tens $unit"
        }
        if (n < 1000) {
            val rem = n % 100
            val prefix = "${enUnits[(n / 100).toInt()]} Hundred"
            return if (rem == 0L) prefix else "$prefix ${convertIndianEnglish(rem)}"
        }
        if (n < 100_000) {
            val rem = n % 1000
            val prefix = "${convertIndianEnglish(n / 1000)} Thousand"
            return if (rem == 0L) prefix else "$prefix ${convertIndianEnglish(rem)}"
        }
        if (n < 10_000_000) {
            val rem = n % 100_000
            val prefix = "${convertIndianEnglish(n / 100_000)} Lakh"
            return if (rem == 0L) prefix else "$prefix ${convertIndianEnglish(rem)}"
        }
        val rem = n % 10_000_000
        val prefix = "${convertIndianEnglish(n / 10_000_000)} Crore"
        return if (rem == 0L) prefix else "$prefix ${convertIndianEnglish(rem)}"
    }

    private fun convertIndianMarathi(n: Long): String {
        if (n < 100) return mrZeroTo99[n.toInt()]
        if (n < 1000) {
            val hundreds = (n / 100).toInt()
            val rem = n % 100
            val hundredPrefix = when (hundreds) {
                1 -> "शंभर"
                2 -> "दोनशे"
                3 -> "तीनशे"
                4 -> "चारशे"
                5 -> "पाचशे"
                6 -> "सहाशे"
                7 -> "सातशे"
                8 -> "आठशे"
                else -> "नऊशे"
            }
            return if (rem == 0L) hundredPrefix else "$hundredPrefix ${convertIndianMarathi(rem)}"
        }
        if (n < 100_000) {
            val rem = n % 1000
            val prefix = "${convertIndianMarathi(n / 1000)} हजार"
            return if (rem == 0L) prefix else "$prefix ${convertIndianMarathi(rem)}"
        }
        if (n < 10_000_000) {
            val rem = n % 100_000
            val prefix = "${convertIndianMarathi(n / 100_000)} लाख"
            return if (rem == 0L) prefix else "$prefix ${convertIndianMarathi(rem)}"
        }
        val rem = n % 10_000_000
        val prefix = "${convertIndianMarathi(n / 10_000_000)} कोटी"
        return if (rem == 0L) prefix else "$prefix ${convertIndianMarathi(rem)}"
    }
}
