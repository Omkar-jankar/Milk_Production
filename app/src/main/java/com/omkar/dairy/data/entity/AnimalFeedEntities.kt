package com.omkar.dairy.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "feed_products",
    indices = [
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["ownerId", "productCode"], unique = true),
        Index(value = ["ownerId", "normalizedName"]),
        Index(value = ["isActive"]),
        Index(value = ["isDeleted"])
    ]
)
data class FeedProductEntity(
    @PrimaryKey(autoGenerate = true)
    val productId: Long = 0L,
    val ownerId: Long,
    val dairyId: Long,
    val productCode: String,
    val productName: String,
    val normalizedName: String,
    val category: String,
    val unit: String,
    val purchasePrice: String,
    val sellingPrice: String,
    val stockQuantity: Double,
    val lowStockThreshold: Double,
    @ColumnInfo(defaultValue = "1")
    val isActive: Boolean = true,
    val supplierName: String? = null,
    val remarks: String? = null,
    @ColumnInfo(defaultValue = "0")
    val isDeleted: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

@Entity(
    tableName = "feed_stock_movements",
    foreignKeys = [
        ForeignKey(
            entity = FeedProductEntity::class,
            parentColumns = ["productId"],
            childColumns = ["productId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["productId"]),
        Index(value = ["movementDate"]),
        Index(value = ["createdAt"])
    ]
)
data class FeedStockMovementEntity(
    @PrimaryKey(autoGenerate = true)
    val movementId: Long = 0L,
    val ownerId: Long,
    val dairyId: Long,
    val productId: Long,
    val productNameSnapshot: String,
    val unitSnapshot: String,
    val movementType: String,
    val quantityDelta: Double,
    val stockAfter: Double,
    val unitCost: String? = null,
    val referenceType: String? = null,
    val referenceId: Long? = null,
    val remarks: String? = null,
    val actorName: String,
    val movementDate: String,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

@Entity(
    tableName = "feed_purchases",
    indices = [
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["ownerId", "purchaseNumber"], unique = true),
        Index(value = ["purchaseDate"]),
        Index(value = ["status"]),
        Index(value = ["isDeleted"])
    ]
)
data class FeedPurchaseEntity(
    @PrimaryKey(autoGenerate = true)
    val purchaseId: Long = 0L,
    val ownerId: Long,
    val dairyId: Long,
    val purchaseNumber: String,
    val purchaseDate: String,
    val supplierName: String,
    val supplierMobile: String? = null,
    val invoiceNumber: String? = null,
    val totalAmount: String,
    val paidAmount: String,
    val pendingAmount: String,
    val paymentMode: String,
    val status: String,
    val remarks: String? = null,
    @ColumnInfo(defaultValue = "0")
    val isDeleted: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = "",
    @ColumnInfo(defaultValue = "'UNPAID'")
    val paymentStatus: String = "UNPAID"
)

@Entity(
    tableName = "feed_purchase_items",
    foreignKeys = [
        ForeignKey(
            entity = FeedPurchaseEntity::class,
            parentColumns = ["purchaseId"],
            childColumns = ["purchaseId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = FeedProductEntity::class,
            parentColumns = ["productId"],
            childColumns = ["productId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["purchaseId"]),
        Index(value = ["productId"])
    ]
)
data class FeedPurchaseItemEntity(
    @PrimaryKey(autoGenerate = true)
    val itemId: Long = 0L,
    val purchaseId: Long,
    val productId: Long,
    val productNameSnapshot: String,
    val unitSnapshot: String,
    val quantity: Double,
    val unitCost: String,
    val lineTotal: String,
    @ColumnInfo(defaultValue = "0.0")
    val weightPerBagKg: Double = 0.0
)

@Entity(
    tableName = "feed_orders",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["ownerId", "orderNumber"], unique = true),
        Index(value = ["customerId"]),
        Index(value = ["saleDate"]),
        Index(value = ["status"]),
        Index(value = ["isDeleted"]),
        Index(value = ["ownerId", "dairyId", "saleDate"])
    ]
)
data class FeedOrderEntity(
    @PrimaryKey(autoGenerate = true)
    val orderId: Long = 0L,
    val ownerId: Long,
    val dairyId: Long,
    val orderNumber: String,
    val customerId: Long,
    val customerCodeSnapshot: String,
    val customerNameSnapshot: String,
    val customerMobileSnapshot: String,
    val saleDate: String,
    val totalAmount: String,
    val paidAtSaleAmount: String,
    val paidLaterAmount: String,
    val billDeductedAmount: String,
    val pendingDueAmount: String,
    val settlementMode: String,
    val linkedDuesTxId: Long? = null,
    val linkedAdjustmentTxId: Long? = null,
    val status: String,
    val remarks: String? = null,
    @ColumnInfo(defaultValue = "0")
    val isDeleted: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = "",
    @ColumnInfo(defaultValue = "'CASH'")
    val paymentMethod: String = "CASH"
)

@Entity(
    tableName = "feed_order_items",
    foreignKeys = [
        ForeignKey(
            entity = FeedOrderEntity::class,
            parentColumns = ["orderId"],
            childColumns = ["orderId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = FeedProductEntity::class,
            parentColumns = ["productId"],
            childColumns = ["productId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["orderId"]),
        Index(value = ["productId"])
    ]
)
data class FeedOrderItemEntity(
    @PrimaryKey(autoGenerate = true)
    val itemId: Long = 0L,
    val orderId: Long,
    val productId: Long,
    val productNameSnapshot: String,
    val unitSnapshot: String,
    val quantity: Double,
    val unitPrice: String,
    val lineTotal: String
)

@Entity(
    tableName = "feed_customer_payments",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["ownerId", "paymentNumber"], unique = true),
        Index(value = ["customerId"]),
        Index(value = ["paymentDate"]),
        Index(value = ["status"])
    ]
)
data class FeedCustomerPaymentEntity(
    @PrimaryKey(autoGenerate = true)
    val paymentId: Long = 0L,
    val ownerId: Long,
    val dairyId: Long,
    val paymentNumber: String,
    val customerId: Long,
    val customerCodeSnapshot: String,
    val customerNameSnapshot: String,
    val paymentDate: String,
    val amount: String,
    val paymentMode: String,
    val referenceNumber: String? = null,
    val targetOrderId: Long? = null,
    val allocatedOrdersJson: String? = null,
    val remarks: String? = null,
    val status: String,
    val reversedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

@Entity(tableName = "feed_sequences")
data class FeedSequenceEntity(
    @PrimaryKey
    val sequenceKey: String,
    val lastNumber: Long
)
