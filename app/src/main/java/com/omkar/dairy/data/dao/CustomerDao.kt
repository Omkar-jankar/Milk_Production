package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerSequenceEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomerDao {

    @Query(
        """
        SELECT * FROM customers
        WHERE isDeleted = 0
          AND (:statusFilter = 'ALL' OR status = :statusFilter)
          AND (:milkTypeFilter = 'ALL' OR milkType = :milkTypeFilter)
          AND (
            :query = ''
            OR customerName LIKE '%' || :query || '%' COLLATE NOCASE
            OR customerCode LIKE '%' || :query || '%' COLLATE NOCASE
            OR mobileNumber LIKE '%' || :query || '%'
            OR village LIKE '%' || :query || '%' COLLATE NOCASE
          )
        ORDER BY
          CASE WHEN :sortBy = 'NAME_ASC' THEN customerName END COLLATE NOCASE ASC,
          CASE WHEN :sortBy = 'NAME_DESC' THEN customerName END COLLATE NOCASE DESC,
          CASE WHEN :sortBy = 'RECENT_FIRST' THEN createdAt END DESC,
          CASE WHEN :sortBy = 'OLDEST_FIRST' THEN createdAt END ASC,
          customerId DESC
        LIMIT :limit
        """
    )
    fun observeFilteredCustomers(
        query: String,
        statusFilter: String,
        milkTypeFilter: String,
        sortBy: String,
        limit: Int
    ): Flow<List<CustomerEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM customers
        WHERE isDeleted = 0
          AND (:statusFilter = 'ALL' OR status = :statusFilter)
          AND (:milkTypeFilter = 'ALL' OR milkType = :milkTypeFilter)
          AND (
            :query = ''
            OR customerName LIKE '%' || :query || '%' COLLATE NOCASE
            OR customerCode LIKE '%' || :query || '%' COLLATE NOCASE
            OR mobileNumber LIKE '%' || :query || '%'
            OR village LIKE '%' || :query || '%' COLLATE NOCASE
          )
        """
    )
    fun observeFilteredCustomerCount(
        query: String,
        statusFilter: String,
        milkTypeFilter: String
    ): Flow<Int>

    @Query("SELECT COUNT(*) FROM customers WHERE isDeleted = 0")
    fun observeTotalCustomerCount(): Flow<Int>

    @Query("SELECT * FROM customers WHERE customerId = :customerId LIMIT 1")
    fun observeCustomerById(customerId: Long): Flow<CustomerEntity?>

    @Query("SELECT * FROM customers WHERE customerId = :customerId LIMIT 1")
    suspend fun getCustomerById(customerId: Long): CustomerEntity?

    @Query("SELECT * FROM customers WHERE normalizedMobileNumber = :normalizedMobile LIMIT 1")
    suspend fun findByNormalizedMobile(normalizedMobile: String): CustomerEntity?

    @Query(
        """
        SELECT * FROM customers
        WHERE isDeleted = 0
          AND (normalizedMobileNumber = :normalizedMobile OR customerCode = :codeIdentifier COLLATE NOCASE)
        LIMIT 1
        """
    )
    suspend fun findByIdentifier(normalizedMobile: String, codeIdentifier: String): CustomerEntity?

    @Query(
        """
        SELECT * FROM customers
        WHERE normalizedMobileNumber = :normalizedMobile AND customerId != :excludeCustomerId
        LIMIT 1
        """
    )
    suspend fun findByNormalizedMobileExcludingId(
        normalizedMobile: String,
        excludeCustomerId: Long
    ): CustomerEntity?

    @Query("SELECT COUNT(*) FROM customers WHERE customerCode = :code")
    suspend fun countByCustomerCode(code: String): Int

    @Query("SELECT COALESCE(MAX(customerId), 0) FROM customers")
    suspend fun getMaxCustomerId(): Long

    @Query("SELECT * FROM customer_sequences WHERE seqId = 1 LIMIT 1")
    suspend fun getSequence(): CustomerSequenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSequence(seq: CustomerSequenceEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCustomer(customer: CustomerEntity): Long

    @Update
    suspend fun updateCustomer(customer: CustomerEntity)

    @Query("UPDATE customers SET status = :status, updatedAt = :updatedAt WHERE customerId = :customerId")
    suspend fun updateStatus(customerId: Long, status: String, updatedAt: Long)

    @Query("SELECT * FROM customers WHERE isDeleted = 0 AND status = 'ACTIVE' ORDER BY customerName COLLATE NOCASE ASC")
    fun observeActiveCustomersForCollection(): Flow<List<CustomerEntity>>

    @Query("SELECT * FROM customers WHERE isDeleted = 0 AND status = 'ACTIVE' ORDER BY customerName COLLATE NOCASE ASC")
    suspend fun getActiveCustomersForAttendance(): List<CustomerEntity>

    @Query("SELECT * FROM customers WHERE isDeleted = 0 ORDER BY customerName COLLATE NOCASE ASC")
    fun observeAllCustomers(): Flow<List<CustomerEntity>>

    @Query("SELECT * FROM customers ORDER BY customerName COLLATE NOCASE ASC")
    fun observeAllCustomersIncludingDeleted(): Flow<List<CustomerEntity>>

    @Query("SELECT COUNT(*) FROM milk_collections WHERE customerId = :customerId")
    suspend fun countCollectionsForCustomer(customerId: Long): Int

    @Query("SELECT COUNT(*) FROM customer_ledger_transactions WHERE customerId = :customerId")
    suspend fun countLedgerTransactionsForCustomer(customerId: Long): Int

    @Query("SELECT COUNT(*) FROM customer_advances WHERE customerId = :customerId")
    suspend fun countAdvancesForCustomer(customerId: Long): Int

    @Query("SELECT COUNT(*) FROM advance_adjustments WHERE customerId = :customerId")
    suspend fun countAdvanceAdjustmentsForCustomer(customerId: Long): Int

    @Query("SELECT COUNT(*) FROM receipts WHERE customerId = :customerId")
    suspend fun countReceiptsForCustomer(customerId: Long): Int

    @Query("SELECT COUNT(*) FROM customers WHERE isDeleted = 0 AND ownerId = :ownerId")
    suspend fun countCustomersForOwner(ownerId: Long): Int

    @Query("SELECT COUNT(*) FROM customers WHERE ownerId = :ownerId")
    suspend fun countAllCustomersIncludingDeletedForOwner(ownerId: Long): Int

    @Query(
        """
        SELECT COUNT(*) FROM milk_collections mc
        INNER JOIN customers c ON mc.customerId = c.customerId
        WHERE c.ownerId = :ownerId
        """
    )
    suspend fun countCollectionsForOwner(ownerId: Long): Int

    @Query(
        """
        SELECT COUNT(*) FROM customer_ledger_transactions clt
        INNER JOIN customers c ON clt.customerId = c.customerId
        WHERE c.ownerId = :ownerId
        """
    )
    suspend fun countLedgerTransactionsForOwner(ownerId: Long): Int

    @Query("SELECT COUNT(*) FROM milk_collections WHERE isDeleted = 0")
    suspend fun countTotalActiveCollections(): Int

    @Query(
        """
        SELECT * FROM customers
        WHERE isDeleted = 0
          AND ownerId = :ownerId
          AND (:statusFilter = 'ALL' OR status = :statusFilter)
          AND (:milkTypeFilter = 'ALL' OR milkType = :milkTypeFilter)
          AND (
            :query = ''
            OR customerName LIKE '%' || :query || '%' COLLATE NOCASE
            OR customerCode LIKE '%' || :query || '%' COLLATE NOCASE
            OR mobileNumber LIKE '%' || :query || '%'
            OR village LIKE '%' || :query || '%' COLLATE NOCASE
          )
        ORDER BY
          CASE WHEN :sortBy = 'NAME_ASC' THEN customerName END COLLATE NOCASE ASC,
          CASE WHEN :sortBy = 'NAME_DESC' THEN customerName END COLLATE NOCASE DESC,
          CASE WHEN :sortBy = 'RECENT_FIRST' THEN createdAt END DESC,
          CASE WHEN :sortBy = 'OLDEST_FIRST' THEN createdAt END ASC,
          customerId DESC
        LIMIT :limit
        """
    )
    fun observeFilteredCustomersByOwner(
        ownerId: Long,
        query: String,
        statusFilter: String,
        milkTypeFilter: String,
        sortBy: String,
        limit: Int
    ): Flow<List<CustomerEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM customers
        WHERE isDeleted = 0
          AND ownerId = :ownerId
          AND (:statusFilter = 'ALL' OR status = :statusFilter)
          AND (:milkTypeFilter = 'ALL' OR milkType = :milkTypeFilter)
          AND (
            :query = ''
            OR customerName LIKE '%' || :query || '%' COLLATE NOCASE
            OR customerCode LIKE '%' || :query || '%' COLLATE NOCASE
            OR mobileNumber LIKE '%' || :query || '%'
            OR village LIKE '%' || :query || '%' COLLATE NOCASE
          )
        """
    )
    fun observeFilteredCustomerCountByOwner(
        ownerId: Long,
        query: String,
        statusFilter: String,
        milkTypeFilter: String
    ): Flow<Int>

    @Query("SELECT COUNT(*) FROM customers WHERE isDeleted = 0 AND ownerId = :ownerId")
    fun observeTotalCustomerCountByOwner(ownerId: Long): Flow<Int>

    @Query("SELECT * FROM customers WHERE isDeleted = 0 AND status = 'ACTIVE' AND ownerId = :ownerId ORDER BY customerName COLLATE NOCASE ASC")
    fun observeActiveCustomersForCollectionByOwner(ownerId: Long): Flow<List<CustomerEntity>>

    @Query("DELETE FROM customers WHERE customerId = :customerId")
    suspend fun deletePermanently(customerId: Long)
}
