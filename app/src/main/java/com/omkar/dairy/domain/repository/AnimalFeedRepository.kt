package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuditHistoryRecord
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedCustomerLedgerDetail
import com.omkar.dairy.domain.model.FeedCustomerPayment
import com.omkar.dairy.domain.model.FeedCustomerSummary
import com.omkar.dairy.domain.model.FeedDashboardStats
import com.omkar.dairy.domain.model.FeedMovementType
import com.omkar.dairy.domain.model.FeedOrder
import com.omkar.dairy.domain.model.FeedProduct
import com.omkar.dairy.domain.model.FeedPurchase
import com.omkar.dairy.domain.model.FeedPurchaseLineInput
import com.omkar.dairy.domain.model.FeedReportData
import com.omkar.dairy.domain.model.FeedReportFilter
import com.omkar.dairy.domain.model.FeedResult
import com.omkar.dairy.domain.model.FeedSaleLineInput
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedStockMovement
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.math.BigDecimal

interface AnimalFeedRepository {
    fun observeProducts(): Flow<List<FeedProduct>>

    fun observeDashboardStats(
        todayIso: String = DateTimeFormatterUtil.todayIsoDate(),
        monthPrefix: String = DateTimeFormatterUtil.todayIsoDate().substring(0, 7)
    ): Flow<FeedDashboardStats>

    fun observeStockMovements(productId: Long? = null, limit: Int = 250): Flow<List<FeedStockMovement>>

    fun observePurchases(): Flow<List<FeedPurchase>>

    fun observeOrders(): Flow<List<FeedOrder>>

    fun observeCustomerFeedPayments(customerId: Long? = null): Flow<List<FeedCustomerPayment>>

    fun observeCustomerSummaries(): Flow<List<FeedCustomerSummary>>

    fun observeCustomerLedgerDetail(customerId: Long): Flow<FeedCustomerLedgerDetail?>

    fun observeMyCustomerFeedLedgerDetail(): Flow<FeedCustomerLedgerDetail?>

    fun observeFeedAuditHistory(limit: Int = 250): Flow<List<AuditHistoryRecord>>

    suspend fun saveProduct(
        productId: Long? = null,
        productName: String,
        category: FeedCategory,
        unit: FeedUnit,
        purchasePrice: BigDecimal,
        sellingPrice: BigDecimal,
        openingStock: Double,
        lowStockThreshold: Double,
        isActive: Boolean = true,
        supplierName: String? = null,
        remarks: String? = null
    ): FeedResult<FeedProduct>

    suspend fun toggleProductActive(productId: Long, active: Boolean): FeedResult<Unit>

    suspend fun deleteProductIfUnused(productId: Long): FeedResult<Unit>

    suspend fun adjustStock(
        productId: Long,
        movementType: FeedMovementType,
        quantity: Double,
        unitCost: BigDecimal? = null,
        movementDate: String = DateTimeFormatterUtil.todayIsoDate(),
        remarks: String? = null
    ): FeedResult<FeedProduct>

    suspend fun createPurchase(
        purchaseDate: String,
        supplierName: String,
        supplierMobile: String? = null,
        invoiceNumber: String? = null,
        items: List<FeedPurchaseLineInput>,
        paidAmount: BigDecimal = BigDecimal.ZERO,
        paymentMode: PaymentMode = PaymentMode.CASH,
        remarks: String? = null
    ): FeedResult<FeedPurchase>

    suspend fun recordPurchasePayment(
        purchaseId: Long,
        paymentAmount: BigDecimal,
        paymentMode: PaymentMode,
        paymentDate: String = DateTimeFormatterUtil.todayIsoDate(),
        remarks: String? = null
    ): FeedResult<FeedPurchase>

    suspend fun cancelPurchase(purchaseId: Long, reason: String? = null): FeedResult<Unit>

    suspend fun createSaleOrder(
        customerId: Long,
        saleDate: String,
        items: List<FeedSaleLineInput>,
        settlementMode: FeedSettlementMode,
        paidAtSaleAmount: BigDecimal = BigDecimal.ZERO,
        remarks: String? = null,
        paymentMethod: PaymentMode = PaymentMode.CASH
    ): FeedResult<FeedOrder>

    suspend fun deductOrderFromMilkBill(orderId: Long): FeedResult<FeedOrder>

    suspend fun cancelSaleOrder(orderId: Long, reason: String? = null): FeedResult<Unit>

    suspend fun recordCustomerFeedPayment(
        customerId: Long,
        paymentDate: String,
        amount: BigDecimal,
        paymentMode: PaymentMode,
        referenceNumber: String? = null,
        targetOrderId: Long? = null,
        remarks: String? = null
    ): FeedResult<FeedCustomerPayment>

    suspend fun reverseCustomerFeedPayment(paymentId: Long, reason: String? = null): FeedResult<Unit>

    suspend fun generateSaleOrderReceipt(orderId: Long, language: AppLanguage): FeedResult<ReceiptRecord>

    suspend fun generateFeedPaymentReceipt(paymentId: Long, language: AppLanguage): FeedResult<ReceiptRecord>

    suspend fun generateFeedReportData(filter: FeedReportFilter): FeedResult<FeedReportData>

    suspend fun exportFeedReportPdf(filter: FeedReportFilter, language: AppLanguage): FeedResult<File>
}
