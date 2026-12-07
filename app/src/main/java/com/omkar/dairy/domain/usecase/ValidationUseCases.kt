package com.omkar.dairy.domain.usecase

import android.util.Patterns

data class ValidationResult(
    val isValid: Boolean,
    val errorKey: String? = null
)

object ValidationUseCases {

    fun validateOwnerName(name: String): Boolean = name.trim().length >= 2

    fun normalizeMobileNumber(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return when {
            digits.length == 12 && digits.startsWith("91") -> digits.substring(2)
            digits.length == 11 && digits.startsWith("0") -> digits.substring(1)
            else -> digits
        }
    }

    fun validateMobileNumber(mobile: String): Boolean {
        val cleaned = normalizeMobileNumber(mobile)
        return Regex("^[6-9]\\d{9}$").matches(cleaned)
    }

    fun validateOptionalEmail(email: String): Boolean {
        val cleaned = email.trim()
        if (cleaned.isEmpty()) return true
        return Patterns.EMAIL_ADDRESS.matcher(cleaned).matches()
    }

    fun validatePasswordStrength(password: String): Boolean {
        if (password.length < 8) return false
        val hasUpper = password.any { it.isUpperCase() }
        val hasLower = password.any { it.isLowerCase() }
        val hasDigit = password.any { it.isDigit() }
        return hasUpper && hasLower && hasDigit
    }

    fun validateNonEmptyField(value: String): Boolean = value.trim().isNotEmpty()

    fun validateCustomerName(name: String): Boolean = name.trim().length >= 2

    fun validateOtpCode(otp: String): Boolean {
        val cleaned = otp.trim()
        return cleaned.length == 6 && cleaned.all { it.isDigit() }
    }

    fun validateIsoDate(isoDate: String): Boolean {
        val trimmed = isoDate.trim()
        return Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(trimmed)
    }

    fun maskMobileNumber(mobile: String): String {
        val digits = normalizeMobileNumber(mobile)
        return if (digits.length >= 4) {
            "XXXXXX" + digits.takeLast(4)
        } else {
            digits
        }
    }
}
