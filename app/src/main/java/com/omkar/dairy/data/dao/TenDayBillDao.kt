package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.TenDayBillEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TenDayBillDao {

    @Query(
        """
        SELECT * FROM ten_day_bills
        WHERE customerId = :customerId
          AND periodStartDate = :startDate
          AND periodEndDate = :endDate
          AND status = 'FINALIZED'
        ORDER BY billVersion DESC, billId DESC
        LIMIT 1
        """
    )
    suspend fun getLatestFinalizedBill(
        customerId: Long,
        startDate: String,
        endDate: String
    ): TenDayBillEntity?

    @Query(
        """
        SELECT * FROM ten_day_bills
        WHERE customerId = :customerId
          AND periodStartDate = :startDate
          AND periodEndDate = :endDate
        ORDER BY billVersion DESC, billId DESC
        """
    )
    suspend fun getBillsForPeriod(
        customerId: Long,
        startDate: String,
        endDate: String
    ): List<TenDayBillEntity>

    @Query(
        """
        SELECT * FROM ten_day_bills
        WHERE customerId = :customerId
          AND periodStartDate = :startDate
          AND periodEndDate = :endDate
          AND status = 'FINALIZED'
        ORDER BY billVersion DESC, billId DESC
        LIMIT 1
        """
    )
    fun observeLatestFinalizedBill(
        customerId: Long,
        startDate: String,
        endDate: String
    ): Flow<TenDayBillEntity?>

    @Query(
        """
        SELECT * FROM ten_day_bills
        WHERE customerId = :customerId
        ORDER BY periodEndDate DESC, billVersion DESC, billId DESC
        """
    )
    fun observeBillsForCustomer(customerId: Long): Flow<List<TenDayBillEntity>>

    @Query(
        """
        SELECT COALESCE(MAX(billVersion), 0) FROM ten_day_bills
        WHERE customerId = :customerId
          AND periodStartDate = :startDate
          AND periodEndDate = :endDate
        """
    )
    suspend fun getMaxBillVersion(
        customerId: Long,
        startDate: String,
        endDate: String
    ): Int

    @Query("SELECT * FROM ten_day_bills WHERE billId = :billId LIMIT 1")
    suspend fun getBillById(billId: Long): TenDayBillEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TenDayBillEntity): Long

    @Update
    suspend fun update(entity: TenDayBillEntity)
}
