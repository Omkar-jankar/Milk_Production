package com.omkar.dairy.domain.model

import java.math.BigDecimal
import java.math.RoundingMode

enum class FeedCategory {
    CATTLE_FEED,
    SUPPLEMENTS,
    FODDER,
    OTHER;

    companion object {
        fun fromCode(code: String?): FeedCategory =
            entries.firstOrNull { it.name == code } ?: CATTLE_FEED
    }
}

enum class FeedMovementType {
    PURCHASE_IN,
    PURCHASE_REVERSAL,
    SALE_OUT,
    SALE_REVERSAL,
    ADJUSTMENT_IN,
    ADJUSTMENT_OUT,
    RETURN_IN;

    companion object {
        fun fromCode(code: String?): FeedMovementType =
            entries.firstOrNull { it.name == code } ?: ADJUSTMENT_IN
    }
}

enum class FeedPurchaseStatus {
    COMPLETED,
    CANCELLED;

    companion object {
        fun fromCode(code: String?): FeedPurchaseStatus =
            entries.firstOrNull { it.name == code } ?: COMPLETED
    }
}

enum class FeedOrderStatus {
    COMPLETED,
    CANCELLED;

    companion object {
        fun fromCode(code: String?): FeedOrderStatus =
            entries.firstOrNull { it.name == code } ?: COMPLETED
    }
}

enum class FeedPaymentStatus {
    POSTED,
    REVERSED;

    companion object {
        fun fromCode(code: String?): FeedPaymentStatus =
            entries.firstOrNull { it.name == code } ?: POSTED
    }
}

enum class FeedPurchasePaymentStatus {
    PAID,
    PARTIALLY_PAID,
    UNPAID;

    companion object {
        fun fromCode(code: String?): FeedPurchasePaymentStatus =
            entries.firstOrNull { it.name == code } ?: UNPAID

        fun compute(total: BigDecimal, paid: BigDecimal): FeedPurchasePaymentStatus = when {
            paid.compareTo(BigDecimal.ZERO) <= 0 -> UNPAID
            paid.compareTo(total) >= 0 -> PAID
            else -> PARTIALLY_PAID
        }
    }
}

enum class FeedLedgerEntryType {
    SALE_ORDER,
    LEGACY_SALE,
    PAYMENT
}

enum class FeedReportType {
    STOCK_AND_LOW_STOCK,
    SALES_SUMMARY,
    PURCHASE_SUPPLIER_PAYABLE,
    CUSTOMER_OUTSTANDING,
    STOCK_MOVEMENTS;

    companion object {
        fun fromCode(code: String?): FeedReportType =
            entries.firstOrNull { it.name == code } ?: STOCK_AND_LOW_STOCK
    }
}

enum class FeedError {
    UNAUTHORIZED_ACCESS,
    DUPLICATE_PRODUCT_NAME,
    PRODUCT_NOT_FOUND,
    PRODUCT_INACTIVE,
    PRODUCT_HAS_DEPENDENCIES,
    INVALID_PRODUCT_INPUT,
    INVALID_DATE,
    INVALID_STOCK_ADJUSTMENT,
    INSUFFICIENT_STOCK,
    INVALID_PURCHASE_INPUT,
    PAID_EXCEEDS_TOTAL,
    PURCHASE_NOT_FOUND,
    PURCHASE_ALREADY_CANCELLED,
    PURCHASE_STOCK_ALREADY_CONSUMED,
    INVALID_SALE_INPUT,
    CUSTOMER_NOT_FOUND,
    CUSTOMER_INACTIVE,
    ORDER_NOT_FOUND,
    ORDER_ALREADY_CANCELLED,
    ORDER_HAS_LATER_PAYMENTS,
    INVALID_AMOUNT,
    PAYMENT_NOT_FOUND,
    PAYMENT_ALREADY_REVERSED,
    PDF_GENERATION_FAILED,
    DATABASE_ERROR
}

sealed interface FeedResult<out T> {
    data class Success<T>(val data: T) : FeedResult<T>
    data class Failure(val error: FeedError) : FeedResult<Nothing>
}

data class FeedProduct(
    val productId: Long,
    val ownerId: Long,
    val dairyId: Long,
    val productCode: String,
    val productName: String,
    val category: FeedCategory,
    val unit: FeedUnit,
    val purchasePrice: BigDecimal,
    val sellingPrice: BigDecimal,
    val stockQuantity: Double,
    val lowStockThreshold: Double,
    val isActive: Boolean,
    val supplierName: String?,
    val remarks: String?,
    val createdAt: Long,
    val updatedAt: Long
) {
    val isLowStock: Boolean
        get() = isActive && stockQuantity <= lowStockThreshold

    val inventoryValue: BigDecimal
        get() = BigDecimal.valueOf(stockQuantity.coerceAtLeast(0.0))
            .multiply(purchasePrice)
            .setScale(2, RoundingMode.HALF_UP)
}

data class FeedSupplierSummary(
    val supplierName: String,
    val supplierMobile: String?,
    val purchaseCount: Int,
    val totalPurchasedAmount: BigDecimal,
    val totalPaidAmount: BigDecimal,
    val outstandingAmount: BigDecimal,
    val lastPurchaseDate: String?
)

data class FeedDashboardStats(
    val totalProducts: Int = 0,
    val activeProducts: Int = 0,
    val lowStockCount: Int = 0,
    val totalInventoryValue: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalCustomerOutstanding: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalSupplierPayable: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val todayFeedSales: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val monthlyFeedSales: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
    val totalPurchasedQty: Double = 0.0,
    val totalSoldQty: Double = 0.0,
    val totalAvailableStockQty: Double = 0.0,
    val supplierSummaries: List<FeedSupplierSummary> = emptyList()
)

data class FeedStockMovement(
    val movementId: Long,
    val ownerId: Long,
    val dairyId: Long,
    val productId: Long,
    val productNameSnapshot: String,
    val unitSnapshot: FeedUnit,
    val movementType: FeedMovementType,
    val quantityDelta: Double,
    val stockAfter: Double,
    val unitCost: BigDecimal?,
    val referenceType: String?,
    val referenceId: Long?,
    val remarks: String?,
    val actorName: String,
    val movementDate: String,
    val createdAt: Long
)

data class FeedPurchaseLineInput(
    val productId: Long,
    val quantity: Double,
    val unitCost: BigDecimal,
    val weightPerBagKg: Double = 0.0
)

data class FeedPurchaseItem(
    val itemId: Long,
    val purchaseId: Long,
    val productId: Long,
    val productNameSnapshot: String,
    val unitSnapshot: FeedUnit,
    val quantity: Double,
    val unitCost: BigDecimal,
    val lineTotal: BigDecimal,
    val weightPerBagKg: Double = 0.0
)

data class FeedPurchase(
    val purchaseId: Long,
    val ownerId: Long,
    val dairyId: Long,
    val purchaseNumber: String,
    val purchaseDate: String,
    val supplierName: String,
    val supplierMobile: String?,
    val invoiceNumber: String?,
    val totalAmount: BigDecimal,
    val paidAmount: BigDecimal,
    val pendingAmount: BigDecimal,
    val paymentMode: PaymentMode,
    val status: FeedPurchaseStatus,
    val remarks: String?,
    val items: List<FeedPurchaseItem>,
    val createdAt: Long,
    val updatedAt: Long,
    val paymentStatus: FeedPurchasePaymentStatus = FeedPurchasePaymentStatus.compute(totalAmount, paidAmount)
)

data class FeedSaleLineInput(
    val productId: Long,
    val quantity: Double,
    val unitPrice: BigDecimal
)

data class FeedOrderItem(
    val itemId: Long,
    val orderId: Long,
    val productId: Long,
    val productNameSnapshot: String,
    val unitSnapshot: FeedUnit,
    val quantity: Double,
    val unitPrice: BigDecimal,
    val lineTotal: BigDecimal
)

data class FeedOrder(
    val orderId: Long,
    val ownerId: Long,
    val dairyId: Long,
    val orderNumber: String,
    val customerId: Long,
    val customerCodeSnapshot: String,
    val customerNameSnapshot: String,
    val customerMobileSnapshot: String,
    val saleDate: String,
    val totalAmount: BigDecimal,
    val paidAtSaleAmount: BigDecimal,
    val paidLaterAmount: BigDecimal,
    val billDeductedAmount: BigDecimal,
    val pendingDueAmount: BigDecimal,
    val settlementMode: FeedSettlementMode,
    val linkedDuesTxId: Long?,
    val linkedAdjustmentTxId: Long?,
    val status: FeedOrderStatus,
    val remarks: String?,
    val items: List<FeedOrderItem>,
    val createdAt: Long,
    val updatedAt: Long,
    val paymentMethod: PaymentMode = PaymentMode.CASH
)

data class FeedCustomerPayment(
    val paymentId: Long,
    val ownerId: Long,
    val dairyId: Long,
    val paymentNumber: String,
    val customerId: Long,
    val customerCodeSnapshot: String,
    val customerNameSnapshot: String,
    val paymentDate: String,
    val amount: BigDecimal,
    val paymentMode: PaymentMode,
    val referenceNumber: String?,
    val targetOrderId: Long?,
    val allocatedOrdersJson: String?,
    val remarks: String?,
    val status: FeedPaymentStatus,
    val reversedAt: Long?,
    val createdAt: Long,
    val updatedAt: Long
)

data class FeedCustomerSummary(
    val customerId: Long,
    val customerCode: String,
    val customerName: String,
    val mobileNumber: String,
    val village: String,
    val totalPurchasedAmount: BigDecimal,
    val totalPaidDirect: BigDecimal,
    val totalBillDeducted: BigDecimal,
    val outstandingDueAmount: BigDecimal,
    val totalOrdersCount: Int,
    val lastOrderDate: String?
)

data class FeedLedgerEntry(
    val entryId: String,
    val dateIso: String,
    val createdAt: Long,
    val entryType: FeedLedgerEntryType,
    val referenceNumber: String,
    val description: String,
    val debitAmount: BigDecimal,
    val creditAmount: BigDecimal,
    val runningDueBalance: BigDecimal,
    val isCancelledOrReversed: Boolean = false,
    val settlementMode: FeedSettlementMode? = null,
    val paymentMode: PaymentMode? = null
)

data class FeedCustomerLedgerDetail(
    val summary: FeedCustomerSummary,
    val orders: List<FeedOrder>,
    val payments: List<FeedCustomerPayment>,
    val legacySales: List<AnimalFeedSale>,
    val entries: List<FeedLedgerEntry>
)

data class FeedReportFilter(
    val reportType: FeedReportType = FeedReportType.STOCK_AND_LOW_STOCK,
    val startDate: String = "",
    val endDate: String = "",
    val customerId: Long? = null,
    val productId: Long? = null,
    val lowStockOnly: Boolean = false
)

data class FeedReportData(
    val reportType: FeedReportType,
    val startDate: String,
    val endDate: String,
    val products: List<FeedProduct>,
    val orders: List<FeedOrder>,
    val purchases: List<FeedPurchase>,
    val customerSummaries: List<FeedCustomerSummary>,
    val movements: List<FeedStockMovement>,
    val totalSalesAmount: BigDecimal,
    val totalPaidSalesAmount: BigDecimal,
    val totalBillDeductedAmount: BigDecimal,
    val totalPurchaseAmount: BigDecimal,
    val totalSupplierPayable: BigDecimal,
    val totalCustomerOutstanding: BigDecimal,
    val totalInventoryValue: BigDecimal,
    val lowStockCount: Int
)
