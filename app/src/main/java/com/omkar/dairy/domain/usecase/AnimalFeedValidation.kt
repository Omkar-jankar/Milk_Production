package com.omkar.dairy.domain.usecase

import com.omkar.dairy.domain.model.AnimalFeedSale
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.FeedCustomerPayment
import com.omkar.dairy.domain.model.FeedCustomerSummary
import com.omkar.dairy.domain.model.FeedError
import com.omkar.dairy.domain.model.FeedLedgerEntry
import com.omkar.dairy.domain.model.FeedLedgerEntryType
import com.omkar.dairy.domain.model.FeedOrder
import com.omkar.dairy.domain.model.FeedOrderStatus
import com.omkar.dairy.domain.model.FeedPaymentStatus
import com.omkar.dairy.domain.model.FeedProduct
import com.omkar.dairy.domain.model.FeedPurchase
import com.omkar.dairy.domain.model.FeedPurchaseLineInput
import com.omkar.dairy.domain.model.FeedPurchaseStatus
import com.omkar.dairy.domain.model.FeedSaleLineInput
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

object AnimalFeedValidation {

    val ZERO: BigDecimal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)

    fun scale2(amount: BigDecimal): BigDecimal = amount.setScale(2, RoundingMode.HALF_UP)

    fun roundStock3(value: Double): Double {
        if (!value.isFinite()) return 0.0
        return BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP).toDouble()
    }

    fun validateProductInput(
        productName: String,
        purchasePrice: BigDecimal,
        sellingPrice: BigDecimal,
        stockQuantity: Double,
        lowStockThreshold: Double
    ): FeedError? {
        if (productName.trim().length < 2) return FeedError.INVALID_PRODUCT_INPUT
        if (!stockQuantity.isFinite() || !lowStockThreshold.isFinite()) {
            return FeedError.INVALID_PRODUCT_INPUT
        }
        if (purchasePrice < BigDecimal.ZERO ||
            sellingPrice <= BigDecimal.ZERO ||
            stockQuantity < 0.0 ||
            lowStockThreshold < 0.0
        ) {
            return FeedError.INVALID_PRODUCT_INPUT
        }
        return null
    }

    fun validatePurchaseInput(
        purchaseDate: String,
        supplierName: String,
        items: List<FeedPurchaseLineInput>,
        paidAmount: BigDecimal
    ): FeedError? {
        if (!DateTimeFormatterUtil.isValidIsoDate(purchaseDate)) return FeedError.INVALID_DATE
        if (supplierName.trim().length < 2 || items.isEmpty()) return FeedError.INVALID_PURCHASE_INPUT
        if (items.any { !it.quantity.isFinite() || it.quantity <= 0.0 || it.unitCost < BigDecimal.ZERO }) {
            return FeedError.INVALID_PURCHASE_INPUT
        }
        if (paidAmount < BigDecimal.ZERO) return FeedError.INVALID_AMOUNT
        return null
    }

    fun validateSaleOrderInput(
        saleDate: String,
        items: List<FeedSaleLineInput>,
        settlementMode: FeedSettlementMode,
        paidAtSaleAmount: BigDecimal
    ): FeedError? {
        if (!DateTimeFormatterUtil.isValidIsoDate(saleDate)) return FeedError.INVALID_DATE
        if (items.isEmpty()) return FeedError.INVALID_SALE_INPUT
        if (items.any { !it.quantity.isFinite() || it.quantity <= 0.0 || it.unitPrice <= BigDecimal.ZERO }) {
            return FeedError.INVALID_SALE_INPUT
        }
        if (settlementMode == FeedSettlementMode.CREDIT_DUE && paidAtSaleAmount < BigDecimal.ZERO) {
            return FeedError.INVALID_AMOUNT
        }
        return null
    }

    fun computeWeightedPurchaseCost(
        existingStock: Double,
        existingCost: BigDecimal,
        addedStock: Double,
        addedUnitCost: BigDecimal
    ): BigDecimal {
        if (!addedStock.isFinite() || addedStock <= 0.0) return scale2(existingCost)
        if (!existingStock.isFinite() || existingStock <= 0.0) return scale2(addedUnitCost)
        val totalQty = BigDecimal.valueOf(existingStock + addedStock)
        if (totalQty <= BigDecimal.ZERO) return scale2(addedUnitCost)
        val existingValue = BigDecimal.valueOf(existingStock).multiply(scale2(existingCost))
        val addedValue = BigDecimal.valueOf(addedStock).multiply(scale2(addedUnitCost))
        return existingValue.add(addedValue).divide(totalQty, 2, RoundingMode.HALF_UP)
    }

    fun computeInventoryValue(products: List<FeedProduct>): BigDecimal {
        return scale2(
            products.fold(ZERO) { acc, p ->
                if (p.stockQuantity > 0.0) acc.add(p.inventoryValue) else acc
            }
        )
    }

    fun computeSupplierPayable(purchases: List<FeedPurchase>): BigDecimal {
        return scale2(
            purchases
                .filter { it.status == FeedPurchaseStatus.COMPLETED }
                .fold(ZERO) { acc, p -> acc.add(p.pendingAmount) }
        )
    }

    fun computeCustomerSummaries(
        customers: List<Customer>,
        orders: List<FeedOrder>,
        payments: List<FeedCustomerPayment>,
        legacySales: List<AnimalFeedSale>
    ): List<FeedCustomerSummary> {
        val ordersByCust = orders.groupBy { it.customerId }
        val paymentsByCust = payments.groupBy { it.customerId }
        val legacyByCust = legacySales.groupBy { it.customerId }

        return customers.map { cust ->
            val completedOrders = ordersByCust[cust.customerId].orEmpty()
                .filter { it.status == FeedOrderStatus.COMPLETED }
            val custPayments = paymentsByCust[cust.customerId].orEmpty()
                .filter { it.status == FeedPaymentStatus.POSTED }
            val custLegacy = legacyByCust[cust.customerId].orEmpty()

            val orderPurchased = completedOrders.fold(ZERO) { acc, o -> acc.add(o.totalAmount) }
            val legacyPurchased = custLegacy.fold(ZERO) { acc, s -> acc.add(s.totalAmount) }

            val orderPaidDirect = completedOrders.fold(ZERO) { acc, o ->
                acc.add(o.paidAtSaleAmount).add(o.paidLaterAmount)
            }
            val legacyPaidDirect = custLegacy
                .filter { it.settlementMode == FeedSettlementMode.CASH_PAID }
                .fold(ZERO) { acc, s -> acc.add(s.totalAmount) }

            val orderBillDed = completedOrders.fold(ZERO) { acc, o -> acc.add(o.billDeductedAmount) }
            val legacyBillDed = custLegacy
                .filter { it.settlementMode == FeedSettlementMode.DEDUCT_FROM_BILL }
                .fold(ZERO) { acc, s -> acc.add(s.totalAmount) }

            val orderDue = completedOrders.fold(ZERO) { acc, o -> acc.add(o.pendingDueAmount) }
            val legacyDue = custLegacy
                .filter { it.settlementMode == FeedSettlementMode.CREDIT_DUE }
                .fold(ZERO) { acc, s -> acc.add(s.totalAmount) }

            val lastDate = (completedOrders.map { it.saleDate } +
                custPayments.map { it.paymentDate } +
                custLegacy.map { it.saleDate }).maxOrNull()

            FeedCustomerSummary(
                customerId = cust.customerId,
                customerCode = cust.customerCode,
                customerName = cust.customerName,
                mobileNumber = cust.mobileNumber,
                village = cust.village,
                totalPurchasedAmount = scale2(orderPurchased.add(legacyPurchased)),
                totalPaidDirect = scale2(orderPaidDirect.add(legacyPaidDirect)),
                totalBillDeducted = scale2(orderBillDed.add(legacyBillDed)),
                outstandingDueAmount = scale2(orderDue.add(legacyDue)),
                totalOrdersCount = completedOrders.size + custLegacy.size,
                lastOrderDate = lastDate
            )
        }.sortedWith(
            compareByDescending<FeedCustomerSummary> { it.outstandingDueAmount }
                .thenByDescending { it.totalPurchasedAmount }
                .thenBy { it.customerName.lowercase(Locale.US) }
        )
    }

    fun buildCustomerLedgerEntries(
        orders: List<FeedOrder>,
        payments: List<FeedCustomerPayment>,
        legacySales: List<AnimalFeedSale>
    ): List<FeedLedgerEntry> {
        data class RawRow(
            val entryId: String,
            val dateIso: String,
            val createdAt: Long,
            val sortOrder: Int,
            val entryType: FeedLedgerEntryType,
            val referenceNumber: String,
            val description: String,
            val debitAmount: BigDecimal,
            val creditAmount: BigDecimal,
            val isCancelledOrReversed: Boolean,
            val settlementMode: FeedSettlementMode? = null,
            val paymentMode: com.omkar.dairy.domain.model.PaymentMode? = null
        )

        val rows = mutableListOf<RawRow>()

        orders.forEach { order ->
            val itemsSummary = order.items.joinToString(", ") { item ->
                val q = if (item.quantity % 1.0 == 0.0) {
                    item.quantity.toInt().toString()
                } else {
                    String.format(Locale.US, "%.2f", item.quantity).trimEnd('0').trimEnd('.')
                }
                "${item.productNameSnapshot} x$q"
            }.ifBlank { order.orderNumber }

            val isCancelled = order.status == FeedOrderStatus.CANCELLED
            val immediateCredit = if (isCancelled) {
                ZERO
            } else {
                scale2(order.paidAtSaleAmount.add(order.billDeductedAmount))
            }
            val debit = if (isCancelled) ZERO else scale2(order.totalAmount)

            rows.add(
                RawRow(
                    entryId = "ORD_${order.orderId}",
                    dateIso = order.saleDate,
                    createdAt = order.createdAt,
                    sortOrder = 0,
                    entryType = FeedLedgerEntryType.SALE_ORDER,
                    referenceNumber = order.orderNumber,
                    description = itemsSummary,
                    debitAmount = debit,
                    creditAmount = immediateCredit,
                    isCancelledOrReversed = isCancelled,
                    settlementMode = order.settlementMode
                )
            )
        }

        legacySales.forEach { sale ->
            val credit = when (sale.settlementMode) {
                FeedSettlementMode.CASH_PAID, FeedSettlementMode.DEDUCT_FROM_BILL -> scale2(sale.totalAmount)
                FeedSettlementMode.CREDIT_DUE -> ZERO
            }
            rows.add(
                RawRow(
                    entryId = "LEG_${sale.feedSaleId}",
                    dateIso = sale.saleDate,
                    createdAt = sale.createdAt,
                    sortOrder = 0,
                    entryType = FeedLedgerEntryType.LEGACY_SALE,
                    referenceNumber = "FEED-${sale.feedSaleId}",
                    description = "${sale.feedItemName} (${String.format(Locale.US, "%.2f", sale.quantity)} ${sale.unit.name})",
                    debitAmount = scale2(sale.totalAmount),
                    creditAmount = credit,
                    isCancelledOrReversed = false,
                    settlementMode = sale.settlementMode
                )
            )
        }

        payments.forEach { pay ->
            val isReversed = pay.status == FeedPaymentStatus.REVERSED
            rows.add(
                RawRow(
                    entryId = "PAY_${pay.paymentId}",
                    dateIso = pay.paymentDate,
                    createdAt = pay.createdAt,
                    sortOrder = 1,
                    entryType = FeedLedgerEntryType.PAYMENT,
                    referenceNumber = pay.paymentNumber,
                    description = pay.remarks ?: pay.paymentMode.name,
                    debitAmount = ZERO,
                    creditAmount = if (isReversed) ZERO else scale2(pay.amount),
                    isCancelledOrReversed = isReversed,
                    paymentMode = pay.paymentMode
                )
            )
        }

        val sorted = rows.sortedWith(
            compareBy<RawRow> { it.dateIso }
                .thenBy { it.createdAt }
                .thenBy { it.sortOrder }
        )

        var running = ZERO
        return sorted.map { row ->
            if (!row.isCancelledOrReversed) {
                running = scale2(running.add(row.debitAmount).subtract(row.creditAmount)).max(ZERO)
            }
            FeedLedgerEntry(
                entryId = row.entryId,
                dateIso = row.dateIso,
                createdAt = row.createdAt,
                entryType = row.entryType,
                referenceNumber = row.referenceNumber,
                description = row.description,
                debitAmount = row.debitAmount,
                creditAmount = row.creditAmount,
                runningDueBalance = running,
                isCancelledOrReversed = row.isCancelledOrReversed,
                settlementMode = row.settlementMode,
                paymentMode = row.paymentMode
            )
        }
    }
}
