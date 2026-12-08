package com.omkar.dairy

import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DashboardCollectionSummary
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.domain.usecase.ValidationUseCases
import com.omkar.dairy.presentation.customers.CustomerFormSnapshot
import com.omkar.dairy.presentation.customers.CustomerFormUiState
import com.omkar.dairy.utils.DateTimeFormatterUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OmkarDairyValidationUnitTest {

    @Test
    fun `mobile number validation and normalization handle formatting cleanly`() {
        assertEquals("9876543210", ValidationUseCases.normalizeMobileNumber("9876543210"))
        assertEquals("9876543210", ValidationUseCases.normalizeMobileNumber("+91 98765-43210"))
        assertEquals("9876543210", ValidationUseCases.normalizeMobileNumber("09876543210"))

        assertTrue(ValidationUseCases.validateMobileNumber("9876543210"))
        assertTrue(ValidationUseCases.validateMobileNumber("8623010275"))
        assertTrue(ValidationUseCases.validateMobileNumber("7123456789"))
        assertTrue(ValidationUseCases.validateMobileNumber("6123456789"))
        assertTrue(ValidationUseCases.validateMobileNumber("+91 98765 43210"))
        assertFalse(ValidationUseCases.validateMobileNumber("987654321"))
        assertFalse(ValidationUseCases.validateMobileNumber("98765432101"))
        assertFalse(ValidationUseCases.validateMobileNumber("98765abc10"))
        // Indian mobile numbers must start with 6, 7, 8, or 9
        assertFalse(ValidationUseCases.validateMobileNumber("5876543210"))
        assertFalse(ValidationUseCases.validateMobileNumber("1234567890"))
        assertFalse(ValidationUseCases.validateMobileNumber("0000000000"))
    }

    @Test
    fun `password strength requires 8 chars upper lower and digit`() {
        assertTrue(ValidationUseCases.validatePasswordStrength("OmkarDairy1"))
        assertFalse(ValidationUseCases.validatePasswordStrength("short1A"))
        assertFalse(ValidationUseCases.validatePasswordStrength("alllowercase1"))
        assertFalse(ValidationUseCases.validatePasswordStrength("ALLUPPERCASE1"))
        assertFalse(ValidationUseCases.validatePasswordStrength("NoDigitsHere"))
    }

    @Test
    fun `customer name and village validation reject blanks`() {
        assertTrue(ValidationUseCases.validateCustomerName("Ramesh Patil"))
        assertFalse(ValidationUseCases.validateCustomerName(" "))
        assertFalse(ValidationUseCases.validateCustomerName("A"))
        assertTrue(ValidationUseCases.validateNonEmptyField("Shirur"))
        assertFalse(ValidationUseCases.validateNonEmptyField("   "))
    }

    @Test
    fun `customer form detects unsaved changes accurately`() {
        val snap = CustomerFormSnapshot(
            customerName = "Suresh",
            mobileNumber = "9876543210",
            village = "Baramati",
            fullAddress = "Near Milk Society",
            milkType = MilkType.COW,
            accountStartDate = "2026-11-24",
            status = CustomerStatus.ACTIVE,
            password = "",
            confirmPassword = ""
        )
        val clean = CustomerFormUiState(
            customerName = "Suresh",
            mobileNumber = "9876543210",
            village = "Baramati",
            fullAddress = "Near Milk Society",
            milkType = MilkType.COW,
            accountStartDate = "2026-11-24",
            status = CustomerStatus.ACTIVE,
            initialSnapshot = snap
        )
        assertFalse(clean.hasUnsavedChanges)

        val dirtyVillage = clean.copy(village = "Indapur")
        assertTrue(dirtyVillage.hasUnsavedChanges)

        val dirtyAddress = clean.copy(fullAddress = "Plot 7, Market Yard")
        assertTrue(dirtyAddress.hasUnsavedChanges)

        val dirtyPassword = clean.copy(password = "CustPass1")
        assertTrue(dirtyPassword.hasUnsavedChanges)
    }

    @Test
    fun `fresh dashboard summary defaults to zero liters and zero producers`() {
        val summary = DashboardCollectionSummary()
        assertEquals(0.0, summary.cowMilkLiters, 0.0)
        assertEquals(0.0, summary.buffaloMilkLiters, 0.0)
        assertEquals(0.0, summary.morningLiters, 0.0)
        assertEquals(0.0, summary.eveningLiters, 0.0)
        assertEquals(0, summary.totalProducers)
    }

    @Test
    fun `language and theme defaults resolve safely`() {
        assertEquals(AppLanguage.MARATHI, AppLanguage.fromCode(null))
        assertEquals(AppLanguage.MARATHI, AppLanguage.fromCode("mr"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode("en"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromName(null))
        assertEquals(ThemeMode.DARK, ThemeMode.fromName("DARK"))
    }

    @Test
    fun `iso date formatter produces yyyy-MM-dd format`() {
        val iso = DateTimeFormatterUtil.todayIsoDate(1_700_000_000_000L)
        assertTrue(iso.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
    }
}
