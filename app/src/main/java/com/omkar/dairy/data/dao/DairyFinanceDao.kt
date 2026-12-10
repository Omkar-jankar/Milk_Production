package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.AnimalFeedSaleEntity
import com.omkar.dairy.data.entity.CustomExpenseCategoryEntity
import com.omkar.dairy.data.entity.DairyIncomeEntity
import com.omkar.dairy.data.entity.FeedCustomerPaymentEntity
import com.omkar.dairy.data.entity.FeedOrderEntity
import com.omkar.dairy.data.entity.FeedPurchaseEntity
import com.omkar.dairy.data.entity.FinanceSequenceEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DairyFinanceDao {

    // --- Custom Expense Categories ---
    @Query("SELECT * FROM dairy_custom_expense_categories WHERE dairyId = :dairyId AND isDeleted = 0 AND isActive = 1 ORDER BY categoryName ASC")
    fun observeCustomCategoriesForDairy(dairyId: Long): Flow<List<CustomExpenseCategoryEntity>>

    @Query("SELECT * FROM dairy_custom_expense_categories WHERE isDeleted = 0 AND isActive = 1 ORDER BY categoryName ASC")
    fun observeAllCustomCategories(): Flow<List<CustomExpenseCategoryEntity>>

    @Query("SELECT * FROM dairy_custom_expense_categories WHERE dairyId = :dairyId AND normalizedName = :normalizedName AND isDeleted = 0 LIMIT 1")
    suspend fun findCustomCategoryByNormalized(dairyId: Long, normalizedName: String): CustomExpenseCategoryEntity?

    @Query("SELECT * FROM dairy_custom_expense_categories WHERE categoryId = :categoryId LIMIT 1")
    suspend fun getCustomCategoryById(categoryId: Long): CustomExpenseCategoryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCustomCategory(entity: CustomExpenseCategoryEntity): Long

    @Update
    suspend fun updateCustomCategory(entity: CustomExpenseCategoryEntity)

    // --- Dairy Incomes ---
    @Query("SELECT * FROM dairy_incomes WHERE dairyId = :dairyId AND isDeleted = 0 ORDER BY incomeDate DESC, createdAt DESC, incomeId DESC")
    fun observeActiveIncomesForDairy(dairyId: Long): Flow<List<DairyIncomeEntity>>

    @Query("SELECT * FROM dairy_incomes WHERE isDeleted = 0 ORDER BY incomeDate DESC, createdAt DESC, incomeId DESC")
    fun observeAllActiveIncomes(): Flow<List<DairyIncomeEntity>>

    @Query("SELECT * FROM dairy_incomes WHERE dairyId = :dairyId AND isDeleted = 1 ORDER BY deletedAt DESC, updatedAt DESC, incomeId DESC")
    fun observeDeletedIncomesForDairy(dairyId: Long): Flow<List<DairyIncomeEntity>>

    @Query("SELECT * FROM dairy_incomes WHERE isDeleted = 1 ORDER BY deletedAt DESC, updatedAt DESC, incomeId DESC")
    fun observeAllDeletedIncomes(): Flow<List<DairyIncomeEntity>>

    @Query("SELECT * FROM dairy_incomes WHERE incomeId = :incomeId LIMIT 1")
    suspend fun getIncomeById(incomeId: Long): DairyIncomeEntity?

    @Query("SELECT * FROM dairy_incomes WHERE dairyId = :dairyId ORDER BY incomeDate DESC, createdAt DESC, incomeId DESC")
    suspend fun getAllIncomesForDairyIncludingDeleted(dairyId: Long): List<DairyIncomeEntity>

    @Query("SELECT * FROM dairy_incomes ORDER BY incomeDate DESC, createdAt DESC, incomeId DESC")
    suspend fun getAllIncomesCrossDairyIncludingDeleted(): List<DairyIncomeEntity>

    @Query("SELECT * FROM dairy_incomes WHERE dairyId = :dairyId AND isDeleted = 0 AND transactionStatus = 'POSTED' AND duplicateGuardKey = :guardKey AND createdAt >= :sinceMillis LIMIT 1")
    suspend fun findRecentDuplicateIncome(dairyId: Long, guardKey: String, sinceMillis: Long): DairyIncomeEntity?

    @Query("SELECT * FROM dairy_incomes WHERE dairyId = :dairyId AND isDeleted = 0 AND transactionStatus = 'POSTED' AND LOWER(referenceNumber) = LOWER(:refNumber) LIMIT 1")
    suspend fun findActiveIncomeByReferenceNumber(dairyId: Long, refNumber: String): DairyIncomeEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertIncome(entity: DairyIncomeEntity): Long

    @Update
    suspend fun updateIncome(entity: DairyIncomeEntity)

    // --- Finance Sequences ---
    @Query("SELECT * FROM finance_sequences WHERE sequenceKey = :key LIMIT 1")
    suspend fun getSequence(key: String): FinanceSequenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSequence(entity: FinanceSequenceEntity)

    // --- Integrated Cross-Module Queries for P&L (Strict Tenant Scope + No Double Counting) ---
    @Query("SELECT * FROM feed_orders WHERE dairyId = :dairyId AND isDeleted = 0 AND status = 'COMPLETED' AND saleDate >= :startDate AND saleDate <= :endDate")
    suspend fun getCompletedFeedOrdersInRangeForDairy(dairyId: Long, startDate: String, endDate: String): List<FeedOrderEntity>

    @Query("SELECT * FROM feed_orders WHERE isDeleted = 0 AND status = 'COMPLETED' AND saleDate >= :startDate AND saleDate <= :endDate")
    suspend fun getAllCompletedFeedOrdersInRange(startDate: String, endDate: String): List<FeedOrderEntity>

    @Query(
        """
        SELECT afs.* FROM animal_feed_sales afs
        INNER JOIN customers c ON c.customerId = afs.customerId
        WHERE c.dairyId = :dairyId AND afs.isDeleted = 0
        AND afs.saleDate >= :startDate AND afs.saleDate <= :endDate
        """
    )
    suspend fun getLegacyFeedSalesInRangeForDairy(dairyId: Long, startDate: String, endDate: String): List<AnimalFeedSaleEntity>

    @Query("SELECT * FROM animal_feed_sales WHERE isDeleted = 0 AND saleDate >= :startDate AND saleDate <= :endDate")
    suspend fun getAllLegacyFeedSalesInRange(startDate: String, endDate: String): List<AnimalFeedSaleEntity>

    @Query("SELECT * FROM feed_purchases WHERE dairyId = :dairyId AND isDeleted = 0 AND status = 'COMPLETED' AND purchaseDate >= :startDate AND purchaseDate <= :endDate")
    suspend fun getCompletedFeedPurchasesInRangeForDairy(dairyId: Long, startDate: String, endDate: String): List<FeedPurchaseEntity>

    @Query("SELECT * FROM feed_purchases WHERE isDeleted = 0 AND status = 'COMPLETED' AND purchaseDate >= :startDate AND purchaseDate <= :endDate")
    suspend fun getAllCompletedFeedPurchasesInRange(startDate: String, endDate: String): List<FeedPurchaseEntity>

    @Query("SELECT * FROM feed_customer_payments WHERE dairyId = :dairyId AND status = 'POSTED' AND paymentDate >= :startDate AND paymentDate <= :endDate")
    suspend fun getPostedFeedPaymentsInRangeForDairy(dairyId: Long, startDate: String, endDate: String): List<FeedCustomerPaymentEntity>

    @Query("SELECT * FROM feed_customer_payments WHERE status = 'POSTED' AND paymentDate >= :startDate AND paymentDate <= :endDate")
    suspend fun getAllPostedFeedPaymentsInRange(startDate: String, endDate: String): List<FeedCustomerPaymentEntity>

    @Query(
        """
        SELECT COALESCE(SUM(CAST(mc.totalAmount AS REAL)), 0.0) FROM milk_collections mc
        INNER JOIN customers c ON c.customerId = mc.customerId
        WHERE c.dairyId = :dairyId AND mc.isDeleted = 0 AND mc.isReversed = 0
        AND mc.rateStatus = 'CALCULATED' AND mc.collectionDate >= :startDate AND mc.collectionDate <= :endDate
        """
    )
    suspend fun getMilkProcurementSumForDairy(dairyId: Long, startDate: String, endDate: String): Double

    @Query(
        """
        SELECT COALESCE(SUM(CAST(mc.totalAmount AS REAL)), 0.0) FROM milk_collections mc
        WHERE mc.isDeleted = 0 AND mc.isReversed = 0
        AND mc.rateStatus = 'CALCULATED' AND mc.collectionDate >= :startDate AND mc.collectionDate <= :endDate
        """
    )
    suspend fun getAllMilkProcurementSum(startDate: String, endDate: String): Double
}
