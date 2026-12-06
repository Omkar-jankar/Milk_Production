package com.omkar.dairy.domain.model

import java.math.BigDecimal

enum class FeedUnit {
    BAGS,
    KG;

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
    val updatedAt: Long
)

enum class ExpenseCategory {
    ELECTRICITY,
    RENT,
    SALARY,
    TRANSPORT,
    MAINTENANCE,
    EQUIPMENT,
    OTHER;

    companion object {
        fun fromCode(code: String?): ExpenseCategory =
            entries.firstOrNull { it.name == code } ?: OTHER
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
    val updatedAt: Long
)
