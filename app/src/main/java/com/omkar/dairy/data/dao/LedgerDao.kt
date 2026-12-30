package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.AdvanceAdjustmentEntity
import com.omkar.dairy.data.entity.CustomerAdvanceEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.LedgerAuditEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomerLedgerDao {

    @Query("SELECT * FROM customer_ledger_transactions ORDER BY transactionDate ASC, createdAt ASC, transactionId ASC")
    fun observeAllTransactions(): Flow<List<CustomerLedgerTransactionEntity>>

    @Query(
        """
        SELECT * FROM customer_ledger_transactions
        WHERE customerId = :customerId
        ORDER BY transactionDate ASC, createdAt ASC, transactionId ASC
        """
    )
    fun observeTransactionsForCustomer(customerId: Long): Flow<List<CustomerLedgerTransactionEntity>>

    @Query(
        """
        SELECT * FROM customer_ledger_transactions
        WHERE customerId = :customerId
        ORDER BY transactionDate ASC, createdAt ASC, transactionId ASC
        """
    )
    suspend fun getTransactionsForCustomer(customerId: Long): List<CustomerLedgerTransactionEntity>

    @Query(
        """
        SELECT * FROM customer_ledger_transactions
        WHERE transactionType IN ('PAYMENT', 'ADVANCE_REPAYMENT')
        ORDER BY transactionDate DESC, createdAt DESC, transactionId DESC
        LIMIT :limit
        """
    )
    fun observeRecentPayments(limit: Int = 200): Flow<List<CustomerLedgerTransactionEntity>>

    @Query(
        """
        SELECT * FROM customer_ledger_transactions
        WHERE customerId = :customerId
          AND transactionType IN ('PAYMENT', 'ADVANCE_REPAYMENT')
        ORDER BY transactionDate DESC, createdAt DESC, transactionId DESC
        """
    )
    fun observePaymentsForCustomer(customerId: Long): Flow<List<CustomerLedgerTransactionEntity>>

    @Query("SELECT * FROM customer_ledger_transactions WHERE transactionId = :transactionId LIMIT 1")
    suspend fun getById(transactionId: Long): CustomerLedgerTransactionEntity?

    @Query(
        """
        SELECT * FROM customer_ledger_transactions
        WHERE sourceType = :sourceType AND sourceId = :sourceId
        LIMIT 1
        """
    )
    suspend fun findBySource(sourceType: String, sourceId: Long): CustomerLedgerTransactionEntity?

    @Query(
        """
        SELECT * FROM customer_ledger_transactions
        WHERE customerId = :customerId
          AND transactionType = :transactionType
          AND transactionDate = :transactionDate
          AND debitAmount = :debitAmount
          AND COALESCE(paymentMode, '') = COALESCE(:paymentMode, '')
          AND status = 'POSTED'
          AND createdAt >= :sinceMillis
        LIMIT 1
        """
    )
    suspend fun findRecentDuplicatePayment(
        customerId: Long,
        transactionType: String,
        transactionDate: String,
        debitAmount: String,
        paymentMode: String?,
        sinceMillis: Long
    ): CustomerLedgerTransactionEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: CustomerLedgerTransactionEntity): Long

    @Update
    suspend fun update(entity: CustomerLedgerTransactionEntity)
}

@Dao
interface CustomerAdvanceDao {

    @Query("SELECT * FROM customer_advances ORDER BY advanceDate DESC, createdAt DESC, advanceId DESC")
    fun observeAllAdvances(): Flow<List<CustomerAdvanceEntity>>

    @Query(
        """
        SELECT * FROM customer_advances
        WHERE customerId = :customerId
        ORDER BY advanceDate DESC, createdAt DESC, advanceId DESC
        """
    )
    fun observeAdvancesForCustomer(customerId: Long): Flow<List<CustomerAdvanceEntity>>

    @Query(
        """
        SELECT * FROM customer_advances
        WHERE customerId = :customerId
          AND status IN ('ACTIVE', 'PARTIALLY_ADJUSTED')
        ORDER BY advanceDate ASC, createdAt ASC, advanceId ASC
        """
    )
    suspend fun getAdjustableAdvancesForCustomer(customerId: Long): List<CustomerAdvanceEntity>

    @Query("SELECT * FROM customer_advances WHERE advanceId = :advanceId LIMIT 1")
    suspend fun getById(advanceId: Long): CustomerAdvanceEntity?

    @Query("SELECT * FROM customer_advances WHERE advanceId = :advanceId LIMIT 1")
    fun observeById(advanceId: Long): Flow<CustomerAdvanceEntity?>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: CustomerAdvanceEntity): Long

    @Update
    suspend fun update(entity: CustomerAdvanceEntity)
}

@Dao
interface AdvanceAdjustmentDao {

    @Query("SELECT * FROM advance_adjustments ORDER BY adjustmentDate DESC, createdAt DESC, adjustmentId DESC")
    fun observeAllAdjustments(): Flow<List<AdvanceAdjustmentEntity>>

    @Query(
        """
        SELECT * FROM advance_adjustments
        WHERE customerId = :customerId
        ORDER BY adjustmentDate DESC, createdAt DESC, adjustmentId DESC
        """
    )
    fun observeAdjustmentsForCustomer(customerId: Long): Flow<List<AdvanceAdjustmentEntity>>

    @Query(
        """
        SELECT * FROM advance_adjustments
        WHERE advanceId = :advanceId
        ORDER BY adjustmentDate DESC, createdAt DESC, adjustmentId DESC
        """
    )
    fun observeAdjustmentsForAdvance(advanceId: Long): Flow<List<AdvanceAdjustmentEntity>>

    @Query("SELECT * FROM advance_adjustments WHERE adjustmentId = :adjustmentId LIMIT 1")
    suspend fun getById(adjustmentId: Long): AdvanceAdjustmentEntity?

    @Query("SELECT * FROM advance_adjustments WHERE targetTransactionId = :targetTransactionId ORDER BY adjustmentId ASC")
    suspend fun getByTargetTransactionId(targetTransactionId: Long): List<AdvanceAdjustmentEntity>

    @Query(
        """
        SELECT * FROM advance_adjustments
        WHERE customerId = :customerId
          AND adjustmentKind != 'REVERSED'
        ORDER BY adjustmentDate DESC, createdAt DESC, adjustmentId DESC
        """
    )
    suspend fun getActiveAdjustmentsForCustomer(customerId: Long): List<AdvanceAdjustmentEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: AdvanceAdjustmentEntity): Long

    @androidx.room.Update
    suspend fun update(entity: AdvanceAdjustmentEntity)
}

@Dao
interface LedgerAuditDao {

    @Query(
        """
        SELECT * FROM ledger_audits
        WHERE customerId = :customerId
        ORDER BY createdAt DESC, auditId DESC
        LIMIT :limit
        """
    )
    fun observeAuditsForCustomer(customerId: Long, limit: Int = 100): Flow<List<LedgerAuditEntity>>

    @Query(
        """
        SELECT * FROM ledger_audits
        ORDER BY createdAt DESC, auditId DESC
        LIMIT :limit
        """
    )
    fun observeRecentAudits(limit: Int = 100): Flow<List<LedgerAuditEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: LedgerAuditEntity): Long
}
