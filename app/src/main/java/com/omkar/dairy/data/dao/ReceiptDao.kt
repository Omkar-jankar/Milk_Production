package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.ReceiptEntity
import com.omkar.dairy.data.entity.ReceiptSequenceEntity
import com.omkar.dairy.data.entity.SalarySlipEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReceiptDao {

    @Query("SELECT * FROM receipts ORDER BY generatedAt DESC, receiptId DESC")
    fun observeAllReceipts(): Flow<List<ReceiptEntity>>

    @Query("SELECT * FROM receipts WHERE customerId = :customerId ORDER BY generatedAt DESC, receiptId DESC")
    fun observeReceiptsForCustomer(customerId: Long): Flow<List<ReceiptEntity>>

    @Query("SELECT * FROM receipts WHERE receiptId = :receiptId LIMIT 1")
    suspend fun getById(receiptId: Long): ReceiptEntity?

    @Query("SELECT * FROM receipts WHERE receiptId = :receiptId LIMIT 1")
    fun observeById(receiptId: Long): Flow<ReceiptEntity?>

    @Query(
        """
        SELECT * FROM receipts
        WHERE receiptType = :receiptType AND sourceTransactionId = :sourceTransactionId
        ORDER BY receiptId ASC
        LIMIT 1
        """
    )
    suspend fun findBySource(receiptType: String, sourceTransactionId: Long): ReceiptEntity?

    @Query("SELECT * FROM receipts WHERE receiptNumber = :receiptNumber LIMIT 1")
    suspend fun getByReceiptNumber(receiptNumber: String): ReceiptEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: ReceiptEntity): Long

    @Update
    suspend fun update(entity: ReceiptEntity)
}

@Dao
interface ReceiptSequenceDao {

    @Query("SELECT * FROM receipt_sequences WHERE sequenceKey = :sequenceKey LIMIT 1")
    suspend fun getSequence(sequenceKey: String): ReceiptSequenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ReceiptSequenceEntity)
}

@Dao
interface SalarySlipDao {

    @Query("SELECT * FROM salary_slips WHERE salarySlipId = :salarySlipId LIMIT 1")
    suspend fun getById(salarySlipId: Long): SalarySlipEntity?

    @Query(
        """
        SELECT * FROM salary_slips
        WHERE ownerId = :ownerId
          AND dairyId = :dairyId
          AND customerId = :customerId
          AND periodStartDate = :startDate
          AND periodEndDate = :endDate
        ORDER BY CASE WHEN milkType = 'COW' THEN 0 ELSE 1 END, salarySlipId ASC
        """
    )
    suspend fun getForCustomerPeriod(
        ownerId: Long,
        dairyId: Long,
        customerId: Long,
        startDate: String,
        endDate: String
    ): List<SalarySlipEntity>

    @Query(
        """
        SELECT * FROM salary_slips
        WHERE ownerId = :ownerId
          AND dairyId = :dairyId
          AND customerId = :customerId
          AND periodStartDate = :startDate
          AND periodEndDate = :endDate
          AND milkType = :milkType
        LIMIT 1
        """
    )
    suspend fun getByUniqueKey(
        ownerId: Long,
        dairyId: Long,
        customerId: Long,
        startDate: String,
        endDate: String,
        milkType: String
    ): SalarySlipEntity?

    @Query(
        """
        SELECT * FROM salary_slips
        WHERE customerId = :customerId
        ORDER BY periodEndDate DESC, periodStartDate DESC, CASE WHEN milkType = 'COW' THEN 0 ELSE 1 END
        LIMIT :limit
        """
    )
    fun observeForCustomer(customerId: Long, limit: Int = 50): Flow<List<SalarySlipEntity>>

    @Query(
        """
        SELECT * FROM salary_slips
        WHERE customerId = :customerId
        ORDER BY periodEndDate DESC, periodStartDate DESC, CASE WHEN milkType = 'COW' THEN 0 ELSE 1 END
        LIMIT :limit
        """
    )
    suspend fun getForCustomer(customerId: Long, limit: Int = 50): List<SalarySlipEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: SalarySlipEntity): Long

    @Update
    suspend fun update(entity: SalarySlipEntity)
}
