package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.omkar.dairy.data.entity.AdvanceAdjustmentEntity
import com.omkar.dairy.data.entity.CustomerAdvanceEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.ReportAuditEntity
import kotlinx.coroutines.flow.Flow

data class CollectionAggregateTuple(
    val totalCount: Int,
    val calculatedCount: Int,
    val pendingCount: Int,
    val totalLiters: Double,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val morningLiters: Double,
    val eveningLiters: Double,
    val cowMorningLiters: Double,
    val cowEveningLiters: Double,
    val buffaloMorningLiters: Double,
    val buffaloEveningLiters: Double,
    val cowMorningCount: Int,
    val cowEveningCount: Int,
    val buffaloMorningCount: Int,
    val buffaloEveningCount: Int,
    val pendingLiters: Double,
    val weightedFatSum: Double,
    val weightedSnfSum: Double
)

data class DailyCollectionGroupTuple(
    val collectionDate: String,
    val recordCount: Int,
    val pendingCount: Int,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val morningLiters: Double,
    val eveningLiters: Double,
    val totalLiters: Double
)

data class MonthlyCollectionGroupTuple(
    val monthKey: String, // YYYY-MM
    val recordCount: Int,
    val pendingCount: Int,
    val cowLiters: Double,
    val buffaloLiters: Double,
    val morningLiters: Double,
    val eveningLiters: Double,
    val totalLiters: Double
)

@Dao
interface ReportDao {

    @Query(
        """
        SELECT
            COUNT(*) AS totalCount,
            COALESCE(SUM(CASE WHEN rateStatus = 'CALCULATED' AND totalAmount IS NOT NULL THEN 1 ELSE 0 END), 0) AS calculatedCount,
            COALESCE(SUM(CASE WHEN rateStatus = 'PENDING' OR totalAmount IS NULL THEN 1 ELSE 0 END), 0) AS pendingCount,
            COALESCE(SUM(liters), 0.0) AS totalLiters,
            COALESCE(SUM(CASE WHEN milkType = 'COW' THEN liters ELSE 0.0 END), 0.0) AS cowLiters,
            COALESCE(SUM(CASE WHEN milkType = 'BUFFALO' THEN liters ELSE 0.0 END), 0.0) AS buffaloLiters,
            COALESCE(SUM(CASE WHEN session = 'MORNING' THEN liters ELSE 0.0 END), 0.0) AS morningLiters,
            COALESCE(SUM(CASE WHEN session = 'EVENING' THEN liters ELSE 0.0 END), 0.0) AS eveningLiters,
            COALESCE(SUM(CASE WHEN milkType = 'COW' AND session = 'MORNING' THEN liters ELSE 0.0 END), 0.0) AS cowMorningLiters,
            COALESCE(SUM(CASE WHEN milkType = 'COW' AND session = 'EVENING' THEN liters ELSE 0.0 END), 0.0) AS cowEveningLiters,
            COALESCE(SUM(CASE WHEN milkType = 'BUFFALO' AND session = 'MORNING' THEN liters ELSE 0.0 END), 0.0) AS buffaloMorningLiters,
            COALESCE(SUM(CASE WHEN milkType = 'BUFFALO' AND session = 'EVENING' THEN liters ELSE 0.0 END), 0.0) AS buffaloEveningLiters,
            COALESCE(SUM(CASE WHEN milkType = 'COW' AND session = 'MORNING' THEN 1 ELSE 0 END), 0) AS cowMorningCount,
            COALESCE(SUM(CASE WHEN milkType = 'COW' AND session = 'EVENING' THEN 1 ELSE 0 END), 0) AS cowEveningCount,
            COALESCE(SUM(CASE WHEN milkType = 'BUFFALO' AND session = 'MORNING' THEN 1 ELSE 0 END), 0) AS buffaloMorningCount,
            COALESCE(SUM(CASE WHEN milkType = 'BUFFALO' AND session = 'EVENING' THEN 1 ELSE 0 END), 0) AS buffaloEveningCount,
            COALESCE(SUM(CASE WHEN rateStatus = 'PENDING' OR totalAmount IS NULL THEN liters ELSE 0.0 END), 0.0) AS pendingLiters,
            COALESCE(SUM(liters * fat), 0.0) AS weightedFatSum,
            COALESCE(SUM(liters * snf), 0.0) AS weightedSnfSum
        FROM milk_collections
        WHERE isDeleted = 0
          AND isReversed = 0
          AND (:startDate = '' OR collectionDate >= :startDate)
          AND (:endDate = '' OR collectionDate <= :endDate)
          AND (:milkTypeFilter = 'ALL' OR milkType = :milkTypeFilter)
          AND (:sessionFilter = 'ALL' OR session = :sessionFilter)
          AND (:customerIdFilter = 0 OR customerId = :customerIdFilter)
        """
    )
    fun observeCollectionAggregates(
        startDate: String,
        endDate: String,
        milkTypeFilter: String = "ALL",
        sessionFilter: String = "ALL",
        customerIdFilter: Long = 0L
    ): Flow<CollectionAggregateTuple>

    @Query(
        """
        SELECT
            collectionDate AS collectionDate,
            COUNT(*) AS recordCount,
            COALESCE(SUM(CASE WHEN rateStatus = 'PENDING' OR totalAmount IS NULL THEN 1 ELSE 0 END), 0) AS pendingCount,
            COALESCE(SUM(CASE WHEN milkType = 'COW' THEN liters ELSE 0.0 END), 0.0) AS cowLiters,
            COALESCE(SUM(CASE WHEN milkType = 'BUFFALO' THEN liters ELSE 0.0 END), 0.0) AS buffaloLiters,
            COALESCE(SUM(CASE WHEN session = 'MORNING' THEN liters ELSE 0.0 END), 0.0) AS morningLiters,
            COALESCE(SUM(CASE WHEN session = 'EVENING' THEN liters ELSE 0.0 END), 0.0) AS eveningLiters,
            COALESCE(SUM(liters), 0.0) AS totalLiters
        FROM milk_collections
        WHERE isDeleted = 0
          AND isReversed = 0
          AND (:startDate = '' OR collectionDate >= :startDate)
          AND (:endDate = '' OR collectionDate <= :endDate)
          AND (:milkTypeFilter = 'ALL' OR milkType = :milkTypeFilter)
          AND (:sessionFilter = 'ALL' OR session = :sessionFilter)
          AND (:customerIdFilter = 0 OR customerId = :customerIdFilter)
        GROUP BY collectionDate
        ORDER BY collectionDate ASC
        """
    )
    fun observeDailyGroupedCollections(
        startDate: String,
        endDate: String,
        milkTypeFilter: String = "ALL",
        sessionFilter: String = "ALL",
        customerIdFilter: Long = 0L
    ): Flow<List<DailyCollectionGroupTuple>>

    @Query(
        """
        SELECT
            substr(collectionDate, 1, 7) AS monthKey,
            COUNT(*) AS recordCount,
            COALESCE(SUM(CASE WHEN rateStatus = 'PENDING' OR totalAmount IS NULL THEN 1 ELSE 0 END), 0) AS pendingCount,
            COALESCE(SUM(CASE WHEN milkType = 'COW' THEN liters ELSE 0.0 END), 0.0) AS cowLiters,
            COALESCE(SUM(CASE WHEN milkType = 'BUFFALO' THEN liters ELSE 0.0 END), 0.0) AS buffaloLiters,
            COALESCE(SUM(CASE WHEN session = 'MORNING' THEN liters ELSE 0.0 END), 0.0) AS morningLiters,
            COALESCE(SUM(CASE WHEN session = 'EVENING' THEN liters ELSE 0.0 END), 0.0) AS eveningLiters,
            COALESCE(SUM(liters), 0.0) AS totalLiters
        FROM milk_collections
        WHERE isDeleted = 0
          AND isReversed = 0
          AND (:startDate = '' OR collectionDate >= :startDate)
          AND (:endDate = '' OR collectionDate <= :endDate)
          AND (:milkTypeFilter = 'ALL' OR milkType = :milkTypeFilter)
          AND (:sessionFilter = 'ALL' OR session = :sessionFilter)
        GROUP BY substr(collectionDate, 1, 7)
        ORDER BY monthKey ASC
        """
    )
    fun observeMonthlyGroupedCollections(
        startDate: String,
        endDate: String,
        milkTypeFilter: String = "ALL",
        sessionFilter: String = "ALL"
    ): Flow<List<MonthlyCollectionGroupTuple>>

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE isDeleted = 0
          AND isReversed = 0
          AND (:startDate = '' OR collectionDate >= :startDate)
          AND (:endDate = '' OR collectionDate <= :endDate)
          AND (:milkTypeFilter = 'ALL' OR milkType = :milkTypeFilter)
          AND (:sessionFilter = 'ALL' OR session = :sessionFilter)
          AND (:customerIdFilter = 0 OR customerId = :customerIdFilter)
        ORDER BY collectionDate DESC, session ASC, createdAt DESC
        """
    )
    fun observeFilteredCollections(
        startDate: String,
        endDate: String,
        milkTypeFilter: String = "ALL",
        sessionFilter: String = "ALL",
        customerIdFilter: Long = 0L
    ): Flow<List<MilkCollectionEntity>>

    @Query(
        """
        SELECT * FROM customer_ledger_transactions
        WHERE (:startDate = '' OR transactionDate >= :startDate)
          AND (:endDate = '' OR transactionDate <= :endDate)
          AND (:customerIdFilter = 0 OR customerId = :customerIdFilter)
        ORDER BY transactionDate ASC, createdAt ASC, transactionId ASC
        """
    )
    fun observeTransactionsInRange(
        startDate: String,
        endDate: String,
        customerIdFilter: Long = 0L
    ): Flow<List<CustomerLedgerTransactionEntity>>

    @Query(
        """
        SELECT * FROM customer_ledger_transactions
        WHERE transactionType = 'PAYMENT'
          AND status != 'REVERSED'
          AND (:startDate = '' OR transactionDate >= :startDate)
          AND (:endDate = '' OR transactionDate <= :endDate)
          AND (:customerIdFilter = 0 OR customerId = :customerIdFilter)
        ORDER BY transactionDate DESC, createdAt DESC, transactionId DESC
        """
    )
    fun observePaymentsInRange(
        startDate: String,
        endDate: String,
        customerIdFilter: Long = 0L
    ): Flow<List<CustomerLedgerTransactionEntity>>

    @Query(
        """
        SELECT * FROM customer_advances
        WHERE (:startDate = '' OR advanceDate >= :startDate)
          AND (:endDate = '' OR advanceDate <= :endDate)
          AND (:customerIdFilter = 0 OR customerId = :customerIdFilter)
        ORDER BY advanceDate DESC, createdAt DESC, advanceId DESC
        """
    )
    fun observeAdvancesInRange(
        startDate: String,
        endDate: String,
        customerIdFilter: Long = 0L
    ): Flow<List<CustomerAdvanceEntity>>

    @Query(
        """
        SELECT * FROM advance_adjustments
        WHERE (:startDate = '' OR adjustmentDate >= :startDate)
          AND (:endDate = '' OR adjustmentDate <= :endDate)
          AND (:customerIdFilter = 0 OR customerId = :customerIdFilter)
        ORDER BY adjustmentDate DESC, createdAt DESC, adjustmentId DESC
        """
    )
    fun observeAdjustmentsInRange(
        startDate: String,
        endDate: String,
        customerIdFilter: Long = 0L
    ): Flow<List<AdvanceAdjustmentEntity>>

    @Query("SELECT * FROM feed_products WHERE isDeleted = 0 ORDER BY productName COLLATE NOCASE ASC, productId DESC")
    fun observeAllFeedProducts(): Flow<List<com.omkar.dairy.data.entity.FeedProductEntity>>

    @Query("SELECT * FROM feed_orders WHERE isDeleted = 0 ORDER BY saleDate DESC, createdAt DESC, orderId DESC")
    fun observeAllFeedOrders(): Flow<List<com.omkar.dairy.data.entity.FeedOrderEntity>>

    @Query("SELECT * FROM feed_order_items ORDER BY itemId ASC")
    fun observeAllFeedOrderItems(): Flow<List<com.omkar.dairy.data.entity.FeedOrderItemEntity>>

    @Query("SELECT * FROM feed_purchases WHERE isDeleted = 0 ORDER BY purchaseDate DESC, createdAt DESC, purchaseId DESC")
    fun observeAllFeedPurchases(): Flow<List<com.omkar.dairy.data.entity.FeedPurchaseEntity>>

    @Query("SELECT * FROM feed_customer_payments ORDER BY paymentDate DESC, createdAt DESC, paymentId DESC")
    fun observeAllFeedPayments(): Flow<List<com.omkar.dairy.data.entity.FeedCustomerPaymentEntity>>

    @Query("SELECT * FROM animal_feed_sales WHERE isDeleted = 0 ORDER BY saleDate DESC, createdAt DESC, feedSaleId DESC")
    fun observeAllLegacyFeedSales(): Flow<List<com.omkar.dairy.data.entity.AnimalFeedSaleEntity>>
}

@Dao
interface ReportAuditDao {

    @Query("SELECT * FROM report_audits ORDER BY createdAt DESC, auditId DESC LIMIT :limit")
    fun observeRecentReportAudits(limit: Int = 60): Flow<List<ReportAuditEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: ReportAuditEntity): Long
}
