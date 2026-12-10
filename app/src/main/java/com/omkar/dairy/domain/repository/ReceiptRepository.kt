package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.model.ShareMessageDraft
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import kotlinx.coroutines.flow.Flow

interface ReceiptRepository {
    fun observeReceipts(): Flow<List<ReceiptRecord>>

    fun observeReceiptsForCustomer(customerId: Long): Flow<List<ReceiptRecord>>

    fun observeReceiptById(receiptId: Long): Flow<ReceiptRecord?>

    suspend fun getMonthlyStatementData(
        customerId: Long,
        month: Int,
        year: Int
    ): MonthlyCustomerStatementData?

    suspend fun getTenDayMilkSlipData(
        customerId: Long,
        startDate: String,
        endDate: String
    ): TenDayMilkSlipData?

    suspend fun generateMilkCollectionReceipt(
        collectionId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord>

    suspend fun generatePaymentReceipt(
        transactionId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord>

    suspend fun generateAdvanceReceipt(
        advanceId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord>

    suspend fun generateCustomerStatementReceipt(
        customerId: Long,
        startDate: String?,
        endDate: String?,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord>

    suspend fun generateMonthlyStatementReceipt(
        customerId: Long,
        month: Int,
        year: Int,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord>

    suspend fun generateTenDayMilkSlipReceipt(
        customerId: Long,
        startDate: String,
        endDate: String,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord>

    suspend fun regenerateReceipt(
        receiptId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord>

    suspend fun markReceiptPreviewed(receiptId: Long)

    suspend fun saveReceiptCopyToUri(
        receiptId: Long,
        destinationUriString: String
    ): ReceiptResult<ReceiptRecord>

    suspend fun recordShareInitiated(
        customerId: Long,
        receiptId: Long?,
        channel: ShareChannel,
        recipientMobile: String?,
        summary: String
    )

    suspend fun buildShareDraftForCollection(
        collectionId: Long,
        channel: ShareChannel
    ): ShareMessageDraft?

    suspend fun buildShareDraftForPayment(
        transactionId: Long,
        channel: ShareChannel
    ): ShareMessageDraft?

    suspend fun buildShareDraftForAdvance(
        advanceId: Long,
        channel: ShareChannel
    ): ShareMessageDraft?

    suspend fun buildShareDraftForLedgerSummary(
        customerId: Long,
        startDate: String?,
        endDate: String?,
        channel: ShareChannel
    ): ShareMessageDraft?

    suspend fun buildShareDraftForMonthlyStatement(
        customerId: Long,
        month: Int,
        year: Int,
        channel: ShareChannel
    ): ShareMessageDraft?

    suspend fun generateFeedSaleReceipt(
        orderId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord>

    suspend fun generateFeedPaymentReceipt(
        paymentId: Long,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord>

    suspend fun buildShareDraftForFeedSale(
        orderId: Long,
        channel: ShareChannel
    ): ShareMessageDraft?

    suspend fun buildShareDraftForFeedPayment(
        paymentId: Long,
        channel: ShareChannel
    ): ShareMessageDraft?

    suspend fun buildShareDraftForReceipt(
        receiptId: Long,
        channel: ShareChannel
    ): ShareMessageDraft?
}
