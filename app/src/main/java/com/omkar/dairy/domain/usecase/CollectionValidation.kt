package com.omkar.dairy.domain.usecase

import com.omkar.dairy.domain.model.CollectionError
import com.omkar.dairy.domain.model.CollectionValidationConfig
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.utils.DateTimeFormatterUtil

object CollectionValidation {

    fun parsePositiveDecimal(raw: String): Double? {
        val normalized = raw.trim().replace(',', '.')
        if (normalized.isEmpty()) return null
        val parsed = normalized.toDoubleOrNull() ?: return null
        if (!parsed.isFinite() || parsed <= 0.0) return null
        return parsed
    }

    fun parseOptionalDecimal(raw: String): Pair<Double?, Boolean> {
        val cleaned = raw.trim().replace(',', '.')
        if (cleaned.isEmpty()) return null to true
        val parsed = cleaned.toDoubleOrNull()
        return if (parsed != null && parsed.isFinite() && parsed > 0.0) {
            parsed to true
        } else {
            null to false
        }
    }

    fun isMilkTypeAllowedForCustomer(
        customerMilkType: MilkType,
        selectedMilkType: MilkType
    ): Boolean {
        if (selectedMilkType != MilkType.COW && selectedMilkType != MilkType.BUFFALO) {
            return false
        }
        return when (customerMilkType) {
            MilkType.COW -> selectedMilkType == MilkType.COW
            MilkType.BUFFALO -> selectedMilkType == MilkType.BUFFALO
            MilkType.BOTH -> true
        }
    }

    fun allowedCollectionMilkTypes(customerMilkType: MilkType): List<MilkType> {
        return when (customerMilkType) {
            MilkType.COW -> listOf(MilkType.COW)
            MilkType.BUFFALO -> listOf(MilkType.BUFFALO)
            MilkType.BOTH -> listOf(MilkType.COW, MilkType.BUFFALO)
        }
    }

    fun validateInputs(
        customer: Customer?,
        isEditMode: Boolean,
        collectionDateIso: String,
        todayIso: String,
        selectedMilkType: MilkType,
        litersRaw: String,
        fatRaw: String,
        snfRaw: String,
        config: CollectionValidationConfig
    ): CollectionError? {
        if (customer == null) return CollectionError.CUSTOMER_REQUIRED
        if (!isEditMode && customer.status != CustomerStatus.ACTIVE) {
            return CollectionError.CUSTOMER_INACTIVE
        }
        if (!DateTimeFormatterUtil.isValidIsoDate(collectionDateIso)) {
            return CollectionError.INVALID_DATE
        }
        if (!config.allowFutureCollectionDate &&
            DateTimeFormatterUtil.isFutureIsoDate(collectionDateIso, todayIso)
        ) {
            return CollectionError.FUTURE_DATE_NOT_ALLOWED
        }
        if (!isMilkTypeAllowedForCustomer(customer.milkType, selectedMilkType)) {
            return CollectionError.MILK_TYPE_NOT_ALLOWED
        }

        val liters = parsePositiveDecimal(litersRaw) ?: return CollectionError.INVALID_LITERS
        if (!liters.isFinite() || liters <= 0.0) return CollectionError.INVALID_LITERS

        val fat = parsePositiveDecimal(fatRaw) ?: return CollectionError.INVALID_FAT
        val minFat = config.minFatLimit
        val maxFat = config.maxFatLimit
        if ((minFat != null && fat < minFat) || (maxFat != null && fat > maxFat)) {
            return CollectionError.FAT_OUT_OF_RANGE
        }

        val snf = parsePositiveDecimal(snfRaw) ?: return CollectionError.INVALID_SNF
        val minSnf = config.minSnfLimit
        val maxSnf = config.maxSnfLimit
        if ((minSnf != null && snf < minSnf) || (maxSnf != null && snf > maxSnf)) {
            return CollectionError.SNF_OUT_OF_RANGE
        }

        return null
    }
}
