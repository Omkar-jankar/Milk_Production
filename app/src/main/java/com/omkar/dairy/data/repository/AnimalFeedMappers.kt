package com.omkar.dairy.data.repository

import com.omkar.dairy.data.entity.AnimalFeedSaleEntity
import com.omkar.dairy.data.entity.AuditHistoryEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.FeedCustomerPaymentEntity
import com.omkar.dairy.data.entity.FeedOrderEntity
import com.omkar.dairy.data.entity.FeedOrderItemEntity
import com.omkar.dairy.data.entity.FeedProductEntity
import com.omkar.dairy.data.entity.FeedPurchaseEntity
import com.omkar.dairy.data.entity.FeedPurchaseItemEntity
import com.omkar.dairy.data.entity.FeedStockMovementEntity
import com.omkar.dairy.domain.model.AnimalFeedSale
import com.omkar.dairy.domain.model.AuditHistoryRecord
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedCustomerPayment
import com.omkar.dairy.domain.model.FeedMovementType
import com.omkar.dairy.domain.model.FeedOrder
import com.omkar.dairy.domain.model.FeedOrderItem
import com.omkar.dairy.domain.model.FeedOrderStatus
import com.omkar.dairy.domain.model.FeedPaymentStatus
import com.omkar.dairy.domain.model.FeedProduct
import com.omkar.dairy.domain.model.FeedPurchase
import com.omkar.dairy.domain.model.FeedPurchaseItem
import com.omkar.dairy.domain.model.FeedPurchasePaymentStatus
import com.omkar.dairy.domain.model.FeedPurchaseStatus
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedStockMovement
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.usecase.LedgerValidation

internal fun FeedProductEntity.toDomain() = FeedProduct(
    productId = productId,
    ownerId = ownerId,
    dairyId = dairyId,
    productCode = productCode,
    productName = productName,
    category = FeedCategory.fromCode(category),
    unit = FeedUnit.fromCode(unit),
    purchasePrice = LedgerValidation.parseExactScale2(purchasePrice),
    sellingPrice = LedgerValidation.parseExactScale2(sellingPrice),
    stockQuantity = stockQuantity,
    lowStockThreshold = lowStockThreshold,
    isActive = isActive,
    supplierName = supplierName,
    remarks = remarks,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun FeedStockMovementEntity.toDomain() = FeedStockMovement(
    movementId = movementId,
    ownerId = ownerId,
    dairyId = dairyId,
    productId = productId,
    productNameSnapshot = productNameSnapshot,
    unitSnapshot = FeedUnit.fromCode(unitSnapshot),
    movementType = FeedMovementType.fromCode(movementType),
    quantityDelta = quantityDelta,
    stockAfter = stockAfter,
    unitCost = unitCost?.let { LedgerValidation.parseExactScale2(it) },
    referenceType = referenceType,
    referenceId = referenceId,
    remarks = remarks,
    actorName = actorName,
    movementDate = movementDate,
    createdAt = createdAt
)

internal fun FeedPurchaseItemEntity.toDomain() = FeedPurchaseItem(
    itemId = itemId,
    purchaseId = purchaseId,
    productId = productId,
    productNameSnapshot = productNameSnapshot,
    unitSnapshot = FeedUnit.fromCode(unitSnapshot),
    quantity = quantity,
    unitCost = LedgerValidation.parseExactScale2(unitCost),
    lineTotal = LedgerValidation.parseExactScale2(lineTotal),
    weightPerBagKg = weightPerBagKg
)

internal fun FeedPurchaseEntity.toDomain(items: List<FeedPurchaseItem>) = FeedPurchase(
    purchaseId = purchaseId,
    ownerId = ownerId,
    dairyId = dairyId,
    purchaseNumber = purchaseNumber,
    purchaseDate = purchaseDate,
    supplierName = supplierName,
    supplierMobile = supplierMobile,
    invoiceNumber = invoiceNumber,
    totalAmount = LedgerValidation.parseExactScale2(totalAmount),
    paidAmount = LedgerValidation.parseExactScale2(paidAmount),
    pendingAmount = LedgerValidation.parseExactScale2(pendingAmount),
    paymentMode = PaymentMode.fromCode(paymentMode),
    status = FeedPurchaseStatus.fromCode(status),
    remarks = remarks,
    items = items,
    createdAt = createdAt,
    updatedAt = updatedAt,
    paymentStatus = FeedPurchasePaymentStatus.fromCode(paymentStatus)
)

internal fun FeedOrderItemEntity.toDomain() = FeedOrderItem(
    itemId = itemId,
    orderId = orderId,
    productId = productId,
    productNameSnapshot = productNameSnapshot,
    unitSnapshot = FeedUnit.fromCode(unitSnapshot),
    quantity = quantity,
    unitPrice = LedgerValidation.parseExactScale2(unitPrice),
    lineTotal = LedgerValidation.parseExactScale2(lineTotal)
)

internal fun FeedOrderEntity.toDomain(items: List<FeedOrderItem>) = FeedOrder(
    orderId = orderId,
    ownerId = ownerId,
    dairyId = dairyId,
    orderNumber = orderNumber,
    customerId = customerId,
    customerCodeSnapshot = customerCodeSnapshot,
    customerNameSnapshot = customerNameSnapshot,
    customerMobileSnapshot = customerMobileSnapshot,
    saleDate = saleDate,
    totalAmount = LedgerValidation.parseExactScale2(totalAmount),
    paidAtSaleAmount = LedgerValidation.parseExactScale2(paidAtSaleAmount),
    paidLaterAmount = LedgerValidation.parseExactScale2(paidLaterAmount),
    billDeductedAmount = LedgerValidation.parseExactScale2(billDeductedAmount),
    pendingDueAmount = LedgerValidation.parseExactScale2(pendingDueAmount),
    settlementMode = FeedSettlementMode.fromCode(settlementMode),
    linkedDuesTxId = linkedDuesTxId,
    linkedAdjustmentTxId = linkedAdjustmentTxId,
    status = FeedOrderStatus.fromCode(status),
    remarks = remarks,
    items = items,
    createdAt = createdAt,
    updatedAt = updatedAt,
    paymentMethod = PaymentMode.fromCode(paymentMethod)
)

internal fun FeedCustomerPaymentEntity.toDomain() = FeedCustomerPayment(
    paymentId = paymentId,
    ownerId = ownerId,
    dairyId = dairyId,
    paymentNumber = paymentNumber,
    customerId = customerId,
    customerCodeSnapshot = customerCodeSnapshot,
    customerNameSnapshot = customerNameSnapshot,
    paymentDate = paymentDate,
    amount = LedgerValidation.parseExactScale2(amount),
    paymentMode = PaymentMode.fromCode(paymentMode),
    referenceNumber = referenceNumber,
    targetOrderId = targetOrderId,
    allocatedOrdersJson = allocatedOrdersJson,
    remarks = remarks,
    status = FeedPaymentStatus.fromCode(status),
    reversedAt = reversedAt,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun AnimalFeedSaleEntity.toLegacyFeedDomain() = AnimalFeedSale(
    feedSaleId = feedSaleId,
    customerId = customerId,
    customerCodeSnapshot = customerCodeSnapshot,
    customerNameSnapshot = customerNameSnapshot,
    saleDate = saleDate,
    feedItemName = feedItemName,
    quantity = quantity,
    unit = FeedUnit.fromCode(unitLabel),
    ratePerUnit = LedgerValidation.parseExactScale2(ratePerUnit),
    totalAmount = LedgerValidation.parseExactScale2(totalAmount),
    settlementMode = FeedSettlementMode.fromCode(settlementMode),
    linkedDuesTxId = linkedDuesTxId,
    linkedAdjustmentTxId = linkedAdjustmentTxId,
    remarks = remarks,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun AuditHistoryEntity.toFeedAuditRecord() = AuditHistoryRecord(
    auditId = auditId,
    auditUuid = auditUuid,
    moduleName = moduleName,
    recordId = recordId,
    recordTitle = recordTitle,
    actionType = actionType,
    actionDate = actionDate,
    actionTime = actionTime,
    performedBy = performedBy,
    previousValue = previousValue,
    newValue = newValue,
    diffSummary = diffSummary,
    reasonOrRemark = reasonOrRemark,
    customerId = customerId,
    customerCodeSnapshot = customerCodeSnapshot,
    syncStatus = syncStatus,
    createdAt = createdAt
)

internal fun DairyProfileEntity.toFeedDairyProfileDomain() = DairyProfile(
    dairyId = dairyId,
    ownerId = ownerId,
    dairyName = dairyName,
    dairyCode = dairyCode,
    ownerName = ownerName,
    mobileNumber = mobileNumber,
    address = address,
    village = village,
    taluka = taluka,
    district = district,
    state = state,
    logoPath = logoPath,
    createdAt = createdAt,
    updatedAt = updatedAt
)
