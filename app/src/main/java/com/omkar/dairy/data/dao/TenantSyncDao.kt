package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.AdvanceAdjustmentEntity
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.CustomerAdvanceEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.entity.DairyIncomeEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.FeedCustomerPaymentEntity
import com.omkar.dairy.data.entity.FeedOrderEntity
import com.omkar.dairy.data.entity.FeedOrderItemEntity
import com.omkar.dairy.data.entity.FeedProductEntity
import com.omkar.dairy.data.entity.FeedPurchaseEntity
import com.omkar.dairy.data.entity.FeedPurchaseItemEntity
import com.omkar.dairy.data.entity.FeedStockMovementEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.RateChartEntity
import com.omkar.dairy.data.entity.RateEntryEntity
import com.omkar.dairy.data.entity.ReceiptEntity
import com.omkar.dairy.data.entity.SalarySlipEntity

/**
 * Dedicated Phase 17 DAO for cross-device bidirectional sync lookup & idempotent upsert
 * keyed by stable `syncUuid` and natural business keys (never relying on local auto-increment IDs).
 */
@Dao
interface TenantSyncDao {

    // Customers
    @Query("SELECT * FROM customers WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getCustomerBySyncUuid(syncUuid: String): CustomerEntity?

    @Query("SELECT * FROM customers WHERE customerCode = :code LIMIT 1")
    suspend fun getCustomerByCode(code: String): CustomerEntity?

    @Query("SELECT * FROM customers WHERE normalizedMobileNumber = :mobile LIMIT 1")
    suspend fun getCustomerByMobile(mobile: String): CustomerEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCustomer(entity: CustomerEntity): Long

    @Update
    suspend fun updateCustomer(entity: CustomerEntity)

    // Rate Charts & Entries
    @Query("SELECT * FROM rate_charts WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getRateChartBySyncUuid(syncUuid: String): RateChartEntity?

    @Query("SELECT * FROM rate_charts WHERE milkType = :milkType AND chartVersion = :chartVersion LIMIT 1")
    suspend fun getRateChartByVersion(milkType: String, chartVersion: Int): RateChartEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRateChart(entity: RateChartEntity): Long

    @Update
    suspend fun updateRateChart(entity: RateChartEntity)

    @Query("SELECT * FROM rate_entries WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getRateEntryBySyncUuid(syncUuid: String): RateEntryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRateEntry(entity: RateEntryEntity): Long

    @Update
    suspend fun updateRateEntry(entity: RateEntryEntity)

    // Milk Collections
    @Query("SELECT * FROM milk_collections WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getMilkCollectionBySyncUuid(syncUuid: String): MilkCollectionEntity?

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE customerId = :customerId AND collectionDate = :date
          AND session = :session AND milkType = :milkType AND isDeleted = 0
        LIMIT 1
        """
    )
    suspend fun getActiveMilkCollectionNaturalKey(
        customerId: Long,
        date: String,
        session: String,
        milkType: String
    ): MilkCollectionEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMilkCollection(entity: MilkCollectionEntity): Long

    @Update
    suspend fun updateMilkCollection(entity: MilkCollectionEntity)

    // Ledger Transactions
    @Query("SELECT * FROM customer_ledger_transactions WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getLedgerTxBySyncUuid(syncUuid: String): CustomerLedgerTransactionEntity?

    @Query(
        """
        SELECT * FROM customer_ledger_transactions
        WHERE sourceType = :sourceType AND sourceId = :sourceId
        LIMIT 1
        """
    )
    suspend fun getLedgerTxBySource(sourceType: String, sourceId: Long): CustomerLedgerTransactionEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLedgerTx(entity: CustomerLedgerTransactionEntity): Long

    @Update
    suspend fun updateLedgerTx(entity: CustomerLedgerTransactionEntity)

    // Advances & Adjustments
    @Query("SELECT * FROM customer_advances WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getAdvanceBySyncUuid(syncUuid: String): CustomerAdvanceEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAdvance(entity: CustomerAdvanceEntity): Long

    @Update
    suspend fun updateAdvance(entity: CustomerAdvanceEntity)

    @Query("SELECT * FROM advance_adjustments WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getAdvanceAdjustmentBySyncUuid(syncUuid: String): AdvanceAdjustmentEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAdvanceAdjustment(entity: AdvanceAdjustmentEntity): Long

    @Update
    suspend fun updateAdvanceAdjustment(entity: AdvanceAdjustmentEntity)

    // Receipts & Salary Slips
    @Query("SELECT * FROM receipts WHERE syncUuid = :syncUuid OR receiptNumber = :receiptNumber LIMIT 1")
    suspend fun getReceiptByKey(syncUuid: String, receiptNumber: String): ReceiptEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertReceipt(entity: ReceiptEntity): Long

    @Update
    suspend fun updateReceipt(entity: ReceiptEntity)

    @Query("SELECT * FROM salary_slips WHERE syncUuid = :syncUuid OR (ownerId = :ownerId AND dairyId = :dairyId AND slipNumber = :slipNumber) LIMIT 1")
    suspend fun getSalarySlipByKey(syncUuid: String, ownerId: Long, dairyId: Long, slipNumber: String): SalarySlipEntity?

    @Query(
        """
        SELECT * FROM salary_slips
        WHERE ownerId = :ownerId AND dairyId = :dairyId AND customerId = :customerId
          AND periodStartDate = :startDate AND periodEndDate = :endDate AND milkType = :milkType
        LIMIT 1
        """
    )
    suspend fun getSalarySlipByPeriod(
        ownerId: Long,
        dairyId: Long,
        customerId: Long,
        startDate: String,
        endDate: String,
        milkType: String
    ): SalarySlipEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSalarySlip(entity: SalarySlipEntity): Long

    @Update
    suspend fun updateSalarySlip(entity: SalarySlipEntity)

    // Animal Feed
    @Query("SELECT * FROM feed_products WHERE syncUuid = :syncUuid OR (ownerId = :ownerId AND productCode = :productCode) LIMIT 1")
    suspend fun getFeedProductByKey(syncUuid: String, ownerId: Long, productCode: String): FeedProductEntity?

    @Query("SELECT * FROM feed_products WHERE productId = :id LIMIT 1")
    suspend fun getFeedProductById(id: Long): FeedProductEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFeedProduct(entity: FeedProductEntity): Long

    @Update
    suspend fun updateFeedProduct(entity: FeedProductEntity)

    @Query("SELECT * FROM feed_purchases WHERE syncUuid = :syncUuid OR (ownerId = :ownerId AND purchaseNumber = :purchaseNumber) LIMIT 1")
    suspend fun getFeedPurchaseByKey(syncUuid: String, ownerId: Long, purchaseNumber: String): FeedPurchaseEntity?

    @Query("SELECT * FROM feed_purchases WHERE purchaseId = :id LIMIT 1")
    suspend fun getFeedPurchaseById(id: Long): FeedPurchaseEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFeedPurchase(entity: FeedPurchaseEntity): Long

    @Update
    suspend fun updateFeedPurchase(entity: FeedPurchaseEntity)

    @Query("DELETE FROM feed_purchase_items WHERE purchaseId = :purchaseId")
    suspend fun deleteFeedPurchaseItems(purchaseId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFeedPurchaseItems(items: List<FeedPurchaseItemEntity>)

    @Query("SELECT * FROM feed_orders WHERE syncUuid = :syncUuid OR (ownerId = :ownerId AND orderNumber = :orderNumber) LIMIT 1")
    suspend fun getFeedOrderByKey(syncUuid: String, ownerId: Long, orderNumber: String): FeedOrderEntity?

    @Query("SELECT * FROM feed_orders WHERE orderId = :id LIMIT 1")
    suspend fun getFeedOrderById(id: Long): FeedOrderEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFeedOrder(entity: FeedOrderEntity): Long

    @Update
    suspend fun updateFeedOrder(entity: FeedOrderEntity)

    @Query("DELETE FROM feed_order_items WHERE orderId = :orderId")
    suspend fun deleteFeedOrderItems(orderId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFeedOrderItems(items: List<FeedOrderItemEntity>)

    @Query("SELECT * FROM feed_customer_payments WHERE syncUuid = :syncUuid OR (ownerId = :ownerId AND paymentNumber = :paymentNumber) LIMIT 1")
    suspend fun getFeedPaymentByKey(syncUuid: String, ownerId: Long, paymentNumber: String): FeedCustomerPaymentEntity?

    @Query("SELECT * FROM feed_customer_payments WHERE paymentId = :id LIMIT 1")
    suspend fun getFeedPaymentById(id: Long): FeedCustomerPaymentEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFeedPayment(entity: FeedCustomerPaymentEntity): Long

    @Update
    suspend fun updateFeedPayment(entity: FeedCustomerPaymentEntity)

    @Query("SELECT * FROM feed_stock_movements WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getFeedMovementBySyncUuid(syncUuid: String): FeedStockMovementEntity?

    @Query("SELECT * FROM feed_stock_movements WHERE movementId = :id LIMIT 1")
    suspend fun getFeedMovementById(id: Long): FeedStockMovementEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFeedMovement(entity: FeedStockMovementEntity): Long

    @Update
    suspend fun updateFeedMovement(entity: FeedStockMovementEntity)

    // Dairy Expenses & Income
    @Query("SELECT * FROM dairy_expenses WHERE syncUuid = :syncUuid OR (ownerId = :ownerId AND expenseNumber = :expenseNumber AND expenseNumber != '') LIMIT 1")
    suspend fun getDairyExpenseByKey(syncUuid: String, ownerId: Long, expenseNumber: String): DairyExpenseEntity?

    @Query("SELECT * FROM dairy_expenses WHERE expenseId = :id LIMIT 1")
    suspend fun getDairyExpenseById(id: Long): DairyExpenseEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDairyExpense(entity: DairyExpenseEntity): Long

    @Update
    suspend fun updateDairyExpense(entity: DairyExpenseEntity)

    @Query("SELECT * FROM dairy_incomes WHERE syncUuid = :syncUuid OR (ownerId = :ownerId AND incomeNumber = :incomeNumber AND incomeNumber != '') LIMIT 1")
    suspend fun getDairyIncomeByKey(syncUuid: String, ownerId: Long, incomeNumber: String): DairyIncomeEntity?

    @Query("SELECT * FROM dairy_incomes WHERE incomeId = :id LIMIT 1")
    suspend fun getDairyIncomeById(id: Long): DairyIncomeEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDairyIncome(entity: DairyIncomeEntity): Long

    @Update
    suspend fun updateDairyIncome(entity: DairyIncomeEntity)

    // Profile & Settings
    @Query("SELECT * FROM dairy_profiles WHERE ownerId = :ownerId LIMIT 1")
    suspend fun getDairyProfileForOwner(ownerId: Long): DairyProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDairyProfile(entity: DairyProfileEntity): Long

    @Query("SELECT * FROM app_settings WHERE settingId = 1 LIMIT 1")
    suspend fun getAppSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppSettings(entity: AppSettingsEntity)
}
