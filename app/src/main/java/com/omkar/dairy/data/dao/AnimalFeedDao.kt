package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.FeedCustomerPaymentEntity
import com.omkar.dairy.data.entity.FeedOrderEntity
import com.omkar.dairy.data.entity.FeedOrderItemEntity
import com.omkar.dairy.data.entity.FeedProductEntity
import com.omkar.dairy.data.entity.FeedPurchaseEntity
import com.omkar.dairy.data.entity.FeedPurchaseItemEntity
import com.omkar.dairy.data.entity.FeedSequenceEntity
import com.omkar.dairy.data.entity.FeedStockMovementEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AnimalFeedDao {

    // --- Sequences ---

    @Query("SELECT * FROM feed_sequences WHERE sequenceKey = :sequenceKey LIMIT 1")
    suspend fun getSequence(sequenceKey: String): FeedSequenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSequence(seq: FeedSequenceEntity)

    // --- Products ---

    @Query(
        """
        SELECT * FROM feed_products
        WHERE ownerId = :ownerId AND dairyId = :dairyId AND isDeleted = 0
        ORDER BY isActive DESC, productName COLLATE NOCASE ASC, productId DESC
        """
    )
    fun observeProducts(ownerId: Long, dairyId: Long): Flow<List<FeedProductEntity>>

    @Query(
        """
        SELECT * FROM feed_products
        WHERE ownerId = :ownerId AND dairyId = :dairyId AND isDeleted = 0
        ORDER BY productName COLLATE NOCASE ASC, productId DESC
        """
    )
    suspend fun getProductsSnapshot(ownerId: Long, dairyId: Long): List<FeedProductEntity>

    @Query(
        """
        SELECT * FROM feed_products
        WHERE ownerId = :ownerId AND normalizedName = :normalizedName AND isDeleted = 0
        LIMIT 1
        """
    )
    suspend fun findProductByNormalizedName(ownerId: Long, normalizedName: String): FeedProductEntity?

    @Query("SELECT * FROM feed_products WHERE productId = :productId AND isDeleted = 0 LIMIT 1")
    suspend fun getProductById(productId: Long): FeedProductEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProduct(entity: FeedProductEntity): Long

    @Update
    suspend fun updateProduct(entity: FeedProductEntity)

    @Query("UPDATE feed_products SET isActive = :active, updatedAt = :updatedAt WHERE productId = :productId")
    suspend fun updateProductActive(productId: Long, active: Boolean, updatedAt: Long)

    @Query("SELECT COUNT(*) FROM feed_purchase_items WHERE productId = :productId")
    suspend fun countPurchaseItemsForProduct(productId: Long): Int

    @Query("SELECT COUNT(*) FROM feed_order_items WHERE productId = :productId")
    suspend fun countOrderItemsForProduct(productId: Long): Int

    @Query("SELECT COUNT(*) FROM feed_stock_movements WHERE productId = :productId")
    suspend fun countMovementsForProduct(productId: Long): Int

    @Query("DELETE FROM feed_products WHERE productId = :productId")
    suspend fun deleteProductPermanently(productId: Long)

    // --- Stock Movements ---

    @Query(
        """
        SELECT * FROM feed_stock_movements
        WHERE ownerId = :ownerId AND dairyId = :dairyId
          AND (:productId IS NULL OR productId = :productId)
        ORDER BY movementDate DESC, createdAt DESC, movementId DESC
        LIMIT :limit
        """
    )
    fun observeStockMovements(
        ownerId: Long,
        dairyId: Long,
        productId: Long?,
        limit: Int
    ): Flow<List<FeedStockMovementEntity>>

    @Query(
        """
        SELECT * FROM feed_stock_movements
        WHERE ownerId = :ownerId AND dairyId = :dairyId
        ORDER BY movementDate DESC, createdAt DESC, movementId DESC
        """
    )
    suspend fun getStockMovementsSnapshot(ownerId: Long, dairyId: Long): List<FeedStockMovementEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertStockMovement(entity: FeedStockMovementEntity): Long

    // --- Purchases ---

    @Query(
        """
        SELECT * FROM feed_purchases
        WHERE ownerId = :ownerId AND dairyId = :dairyId AND isDeleted = 0
        ORDER BY purchaseDate DESC, createdAt DESC, purchaseId DESC
        """
    )
    fun observePurchases(ownerId: Long, dairyId: Long): Flow<List<FeedPurchaseEntity>>

    @Query(
        """
        SELECT * FROM feed_purchases
        WHERE ownerId = :ownerId AND dairyId = :dairyId AND isDeleted = 0
        ORDER BY purchaseDate DESC, createdAt DESC, purchaseId DESC
        """
    )
    suspend fun getPurchasesSnapshot(ownerId: Long, dairyId: Long): List<FeedPurchaseEntity>

    @Query(
        """
        SELECT i.* FROM feed_purchase_items i
        INNER JOIN feed_purchases p ON p.purchaseId = i.purchaseId
        WHERE p.ownerId = :ownerId AND p.dairyId = :dairyId AND p.isDeleted = 0
        ORDER BY i.itemId ASC
        """
    )
    fun observeAllPurchaseItems(ownerId: Long, dairyId: Long): Flow<List<FeedPurchaseItemEntity>>

    @Query("SELECT * FROM feed_purchases WHERE purchaseId = :purchaseId AND isDeleted = 0 LIMIT 1")
    suspend fun getPurchaseById(purchaseId: Long): FeedPurchaseEntity?

    @Query("SELECT * FROM feed_purchase_items WHERE purchaseId = :purchaseId ORDER BY itemId ASC")
    suspend fun getPurchaseItems(purchaseId: Long): List<FeedPurchaseItemEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPurchase(entity: FeedPurchaseEntity): Long

    @Update
    suspend fun updatePurchase(entity: FeedPurchaseEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPurchaseItems(items: List<FeedPurchaseItemEntity>)

    // --- Customer Sales Orders ---

    @Query(
        """
        SELECT * FROM feed_orders
        WHERE ownerId = :ownerId AND dairyId = :dairyId AND isDeleted = 0
        ORDER BY saleDate DESC, createdAt DESC, orderId DESC
        """
    )
    fun observeOrders(ownerId: Long, dairyId: Long): Flow<List<FeedOrderEntity>>

    @Query(
        """
        SELECT * FROM feed_orders
        WHERE ownerId = :ownerId AND dairyId = :dairyId AND isDeleted = 0
        ORDER BY saleDate DESC, createdAt DESC, orderId DESC
        """
    )
    suspend fun getOrdersSnapshot(ownerId: Long, dairyId: Long): List<FeedOrderEntity>

    @Query(
        """
        SELECT i.* FROM feed_order_items i
        INNER JOIN feed_orders o ON o.orderId = i.orderId
        WHERE o.ownerId = :ownerId AND o.dairyId = :dairyId AND o.isDeleted = 0
        ORDER BY i.itemId ASC
        """
    )
    fun observeAllOrderItems(ownerId: Long, dairyId: Long): Flow<List<FeedOrderItemEntity>>

    @Query(
        """
        SELECT * FROM feed_orders
        WHERE customerId = :customerId AND isDeleted = 0
        ORDER BY saleDate DESC, createdAt DESC, orderId DESC
        """
    )
    fun observeOrdersForCustomer(customerId: Long): Flow<List<FeedOrderEntity>>

    @Query(
        """
        SELECT i.* FROM feed_order_items i
        INNER JOIN feed_orders o ON o.orderId = i.orderId
        WHERE o.customerId = :customerId AND o.isDeleted = 0
        ORDER BY i.itemId ASC
        """
    )
    fun observeOrderItemsForCustomer(customerId: Long): Flow<List<FeedOrderItemEntity>>

    @Query(
        """
        SELECT * FROM feed_orders
        WHERE customerId = :customerId AND isDeleted = 0 AND status = 'COMPLETED'
        ORDER BY saleDate ASC, createdAt ASC, orderId ASC
        """
    )
    suspend fun getOpenOrdersForCustomerAsc(customerId: Long): List<FeedOrderEntity>

    @Query("SELECT * FROM feed_orders WHERE orderId = :orderId AND isDeleted = 0 LIMIT 1")
    suspend fun getOrderById(orderId: Long): FeedOrderEntity?

    @Query("SELECT * FROM feed_order_items WHERE orderId = :orderId ORDER BY itemId ASC")
    suspend fun getOrderItems(orderId: Long): List<FeedOrderItemEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOrder(entity: FeedOrderEntity): Long

    @Update
    suspend fun updateOrder(entity: FeedOrderEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOrderItems(items: List<FeedOrderItemEntity>)

    // --- Customer Feed Payments ---

    @Query(
        """
        SELECT * FROM feed_customer_payments
        WHERE ownerId = :ownerId AND dairyId = :dairyId
          AND (:customerId IS NULL OR customerId = :customerId)
        ORDER BY paymentDate DESC, createdAt DESC, paymentId DESC
        """
    )
    fun observePayments(
        ownerId: Long,
        dairyId: Long,
        customerId: Long?
    ): Flow<List<FeedCustomerPaymentEntity>>

    @Query(
        """
        SELECT * FROM feed_customer_payments
        WHERE ownerId = :ownerId AND dairyId = :dairyId
        ORDER BY paymentDate DESC, createdAt DESC, paymentId DESC
        """
    )
    suspend fun getPaymentsSnapshot(ownerId: Long, dairyId: Long): List<FeedCustomerPaymentEntity>

    @Query(
        """
        SELECT * FROM feed_customer_payments
        WHERE customerId = :customerId
        ORDER BY paymentDate DESC, createdAt DESC, paymentId DESC
        """
    )
    fun observePaymentsForCustomer(customerId: Long): Flow<List<FeedCustomerPaymentEntity>>

    @Query("SELECT * FROM feed_customer_payments WHERE paymentId = :paymentId LIMIT 1")
    suspend fun getPaymentById(paymentId: Long): FeedCustomerPaymentEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPayment(entity: FeedCustomerPaymentEntity): Long

    @Update
    suspend fun updatePayment(entity: FeedCustomerPaymentEntity)
}
