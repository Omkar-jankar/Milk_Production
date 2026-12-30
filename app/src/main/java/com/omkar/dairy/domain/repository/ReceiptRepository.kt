package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.AdvanceDeductionMode
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CloudSlipSaveOutcome
import com.omkar.dairy.domain.model.CustomerCloudSlipMetadata
import com.omkar.dairy.domain.model.CustomerSalarySlip
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.model.ShareMessageDraft
import com.omkar.dairy.domain.model.TenDayBillPreview
import com.omkar.dairy.domain.model.TenDayBillRecord
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.math.BigDecimal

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

    suspend fun getTenDayBillPreview(
        customerId: Long,
        startDate: String,
        endDate: String
    ): TenDayBillPreview?

    suspend fun generateOrUpdateTenDayBill(
        customerId: Long,
        startDate: String,
        endDate: String,
        mode: AdvanceDeductionMode,
        appliedAdvanceDeduction: BigDecimal,
        appliedFeedDeduction: BigDecimal,
        reason: String?,
        language: AppLanguage = AppLanguage.MARATHI
    ): ReceiptResult<TenDayBillRecord>

    fun observeBillsForCustomer(customerId: Long): Flow<List<TenDayBillRecord>>

    suspend fun getBillsForPeriod(
        customerId: Long,
        startDate: String,
        endDate: String
    ): List<TenDayBillRecord>

    suspend fun getOrBuildSalarySlipsForPeriod(
        customerId: Long,
        startDate: String,
        endDate: String
    ): List<CustomerSalarySlip>

    suspend fun saveEditedSalarySlip(
        customerId: Long,
        startDate: String,
        endDate: String,
        milkType: MilkType,
        totalLiters: Double,
        avgFat: Double,
        avgSnf: Double,
        ratePerLiter: BigDecimal,
        milkAmount: BigDecimal,
        deductions: BigDecimal,
        advancesAdjusted: BigDecimal,
        netPayable: BigDecimal,
        remarks: String?
    ): ReceiptResult<CustomerSalarySlip>

    suspend fun generateSalarySlipReceipt(
        customerId: Long,
        startDate: String,
        endDate: String,
        milkType: MilkType,
        language: AppLanguage
    ): ReceiptResult<ReceiptRecord>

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

    fun observeCloudSlipsForCustomer(customerId: Long): Flow<List<CustomerCloudSlipMetadata>>

    fun observeAllCloudSlipsForDairy(dairyId: Long): Flow<List<CustomerCloudSlipMetadata>>

    suspend fun saveReceiptToCustomerAccount(
        receiptId: Long
    ): ReceiptResult<CloudSlipSaveOutcome>

    suspend fun saveTenDaySlipToCustomerAccount(
        customerId: Long,
        startDate: String,
        endDate: String,
        language: AppLanguage
    ): ReceiptResult<CloudSlipSaveOutcome>

    suspend fun saveSalarySlipToCustomerAccount(
        customerId: Long,
        startDate: String,
        endDate: String,
        milkType: MilkType,
        language: AppLanguage
    ): ReceiptResult<CloudSlipSaveOutcome>

    suspend fun downloadCloudSlipPdf(slipId: String): ReceiptResult<File>

    suspend fun syncPendingCloudSlips(): Int
}
