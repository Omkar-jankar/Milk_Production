package com.omkar.dairy.domain.model

import java.math.BigDecimal

enum class FeedUnit {
    BAGS,
    KG,
    PACKET,
    PIECE;

    companion object {
        fun fromCode(code: String?): FeedUnit = entries.firstOrNull { it.name == code } ?: BAGS
    }
}

enum class FeedSettlementMode {
    DEDUCT_FROM_BILL,
    CREDIT_DUE,
    CASH_PAID;

    companion object {
        fun fromCode(code: String?): FeedSettlementMode =
            entries.firstOrNull { it.name == code } ?: DEDUCT_FROM_BILL
    }
}

data class AnimalFeedSale(
    val feedSaleId: Long,
    val customerId: Long,
    val customerCodeSnapshot: String,
    val customerNameSnapshot: String,
    val saleDate: String,
    val feedItemName: String,
    val quantity: Double,
    val unit: FeedUnit,
    val ratePerUnit: BigDecimal,
    val totalAmount: BigDecimal,
    val settlementMode: FeedSettlementMode,
    val linkedDuesTxId: Long?,
    val linkedAdjustmentTxId: Long?,
    val remarks: String?,
    val createdAt: Long,
    val updatedAt: Long
)

enum class MilkSaleBuyerType {
    RETAIL,
    DAIRY_SANGH,
    HOTEL_SHOP;

    companion object {
        fun fromCode(code: String?): MilkSaleBuyerType =
            entries.firstOrNull { it.name == code } ?: RETAIL
    }
}

data class MilkSale(
    val saleId: Long,
    val saleDate: String,
    val session: CollectionSession,
    val milkType: MilkType,
    val buyerType: MilkSaleBuyerType,
    val buyerName: String,
    val buyerMobile: String?,
    val liters: Double,
    val ratePerLiter: BigDecimal,
    val totalAmount: BigDecimal,
    val paymentMode: PaymentMode,
    val isPaid: Boolean,
    val remarks: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val ownerId: Long = 1L,
    val dairyId: Long = 1L
)

enum class ExpenseCategory {
    ANIMAL_FEED_PURCHASE,
    SALARY,
    ELECTRICITY,
    RENT,
    VEHICLE_DIESEL,
    VEHICLE_MAINTENANCE,
    MILK_TRANSPORTATION,
    TRANSPORT,
    MAINTENANCE,
    EQUIPMENT,
    PACKAGING_EXPENSES,
    MEDICAL_VETERINARY,
    OTHER,
    CUSTOM;

    companion object {
        fun fromCode(code: String?): ExpenseCategory =
            entries.firstOrNull { it.name == code } ?: OTHER

        /**
         * Returns the 11 canonical Phase 14 built-in categories for clean UI selection,
         * while preserving legacy enum aliases (TRANSPORT, MAINTENANCE) for stored DB rows.
         */
        val builtInCategories: List<ExpenseCategory> = listOf(
            ANIMAL_FEED_PURCHASE,
            SALARY,
            ELECTRICITY,
            RENT,
            VEHICLE_DIESEL,
            VEHICLE_MAINTENANCE,
            MILK_TRANSPORTATION,
            EQUIPMENT,
            PACKAGING_EXPENSES,
            MEDICAL_VETERINARY,
            OTHER
        )
    }
}

enum class ExpensePaymentStatus {
    PAID,
    PENDING;

    companion object {
        fun fromCode(code: String?): ExpensePaymentStatus =
            entries.firstOrNull { it.name == code } ?: PAID
    }
}

data class DairyExpense(
    val expenseId: Long,
    val expenseDate: String,
    val category: ExpenseCategory,
    val title: String,
    val amount: BigDecimal,
    val paymentMode: PaymentMode,
    val paidTo: String?,
    val remarks: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val ownerId: Long = 1L,
    val dairyId: Long = 1L,
    val expenseNumber: String = "",
    val customCategoryId: Long? = null,
    val customCategoryName: String? = null,
    val paymentStatus: ExpensePaymentStatus = ExpensePaymentStatus.PAID,
    val receiptAttachmentUri: String? = null,
    val createdBy: String = "Dairy Owner",
    val updatedBy: String = "Dairy Owner",
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val deletedBy: String? = null,
    val deletionReason: String? = null,
    val syncUuid: String = ""
)

