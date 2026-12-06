package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.AnimalFeedSaleEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.entity.MilkSaleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AnimalFeedSaleDao {
    @Query("SELECT * FROM animal_feed_sales WHERE isDeleted = 0 ORDER BY saleDate DESC, createdAt DESC, feedSaleId DESC")
    fun observeAllActive(): Flow<List<AnimalFeedSaleEntity>>

    @Query("SELECT * FROM animal_feed_sales WHERE feedSaleId = :feedSaleId LIMIT 1")
    suspend fun getById(feedSaleId: Long): AnimalFeedSaleEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: AnimalFeedSaleEntity): Long

    @Update
    suspend fun update(entity: AnimalFeedSaleEntity)

    @Query("UPDATE animal_feed_sales SET isDeleted = 1, updatedAt = :updatedAt WHERE feedSaleId = :feedSaleId")
    suspend fun softDelete(feedSaleId: Long, updatedAt: Long)
}

@Dao
interface MilkSaleDao {
    @Query("SELECT * FROM milk_sales WHERE isDeleted = 0 ORDER BY saleDate DESC, createdAt DESC, saleId DESC")
    fun observeAllActive(): Flow<List<MilkSaleEntity>>

    @Query("SELECT * FROM milk_sales WHERE saleId = :saleId LIMIT 1")
    suspend fun getById(saleId: Long): MilkSaleEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MilkSaleEntity): Long

    @Update
    suspend fun update(entity: MilkSaleEntity)

    @Query("UPDATE milk_sales SET isPaid = 1, paymentMode = :paymentMode, updatedAt = :updatedAt WHERE saleId = :saleId")
    suspend fun markPaid(saleId: Long, paymentMode: String, updatedAt: Long)

    @Query("UPDATE milk_sales SET isDeleted = 1, updatedAt = :updatedAt WHERE saleId = :saleId")
    suspend fun softDelete(saleId: Long, updatedAt: Long)
}

@Dao
interface DairyExpenseDao {
    @Query("SELECT * FROM dairy_expenses WHERE isDeleted = 0 ORDER BY expenseDate DESC, createdAt DESC, expenseId DESC")
    fun observeAllActive(): Flow<List<DairyExpenseEntity>>

    @Query("SELECT * FROM dairy_expenses WHERE expenseId = :expenseId LIMIT 1")
    suspend fun getById(expenseId: Long): DairyExpenseEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: DairyExpenseEntity): Long

    @Query("UPDATE dairy_expenses SET isDeleted = 1, updatedAt = :updatedAt WHERE expenseId = :expenseId")
    suspend fun softDelete(expenseId: Long, updatedAt: Long)
}
