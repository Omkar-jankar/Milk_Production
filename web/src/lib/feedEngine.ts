import type {
  Customer,
  FeedOrder,
  FeedPayment,
  FeedProduct,
  FeedPurchase,
  FeedStockMovement,
  LedgerTransaction,
  OwnerWorkspaceData,
  SyncedItem,
} from '../types';
import {
  formatPaise,
  roundDivideHalfUp,
  toMilliUnits,
  toPaise,
  type AuditHistoryDraft,
  type SyncWriteEntry,
} from './billEngine.ts';
import { matchesCustomerIdentity } from './customerPortalPolicy.ts';
import { generateCollisionSafeCode, generateCollisionSafeNumericId } from './idGenerator.ts';

function roundStock(val: number): number {
  return Math.round(val * 1000) / 1000;
}

function defaultUuid(prefix: string): string {
  const g = globalThis as { crypto?: { randomUUID?: () => string } };
  const rand =
    g.crypto?.randomUUID?.().replace(/-/g, '').slice(0, 10) ??
    Math.random().toString(16).slice(2, 12).padEnd(10, '0');
  return `${prefix}_${Date.now()}_${rand}`;
}

function isCashOrder(order: FeedOrder): boolean {
  const mode = String(order.settlementMode || '').trim().toUpperCase();
  return mode === 'CASH' || mode === 'CASH_PAID';
}

// Strict customer identity matching is delegated to matchesCustomerIdentity (customerPortalPolicy.ts).

function makeUniqueNumericId(usedIds: Set<number>, nowMillis: number, idFactory?: () => number): number {
  let candidate = idFactory ? idFactory() : generateCollisionSafeNumericId(nowMillis);
  while (usedIds.has(candidate) || !Number.isSafeInteger(candidate) || candidate <= 0) {
    candidate = idFactory ? idFactory() : generateCollisionSafeNumericId(nowMillis);
  }
  usedIds.add(candidate);
  return candidate;
}

export interface AtomicPlanOutput {
  writes: SyncWriteEntry[];
  audit: AuditHistoryDraft;
}

export interface FeedPurchasePlanInput {
  data: OwnerWorkspaceData;
  product: SyncedItem<FeedProduct>;
  supplierName: string;
  quantity: number;
  unitCost: number;
  paidAmount: number;
  paymentMode: string;
  purchaseDate: string;
  actorName: string;
  purchaseSyncUuid?: string;
  movementSyncUuid?: string;
  nowMillis?: number;
  invoiceNumber?: string | null;
  remarks?: string | null;
  numericIdFactory?: () => number;
  codeFactory?: (prefix: string) => string;
  uuidFactory?: (prefix: string) => string;
}

export function buildFeedPurchasePlan(input: FeedPurchasePlanInput): AtomicPlanOutput & {
  purchase: FeedPurchase;
  updatedProduct: FeedProduct;
  movement: FeedStockMovement;
} {
  if (input.product.meta.deleted || input.product.data.isDeleted) {
    throw new Error('Cannot purchase stock for a deleted feed product.');
  }
  const qty = Number(input.quantity);
  const unitCostPaise = toPaise(input.unitCost);
  if (!Number.isFinite(qty) || qty <= 0) {
    throw new Error('Purchase quantity must be greater than zero.');
  }
  if (unitCostPaise <= 0) {
    throw new Error('Purchase unit cost must be greater than zero.');
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const makeUuid = input.uuidFactory ?? defaultUuid;
  const makeCode = input.codeFactory ?? ((p: string) => generateCollisionSafeCode(p, nowMillis));
  const usedIds = new Set<number>();

  const purchaseSyncUuid = input.purchaseSyncUuid || makeUuid('FPUR');
  const movementSyncUuid = input.movementSyncUuid || makeUuid('FMV');

  // Duplicate purchase / stock movement guards
  if (input.data.feedPurchases.some((p) => p.meta.syncUuid === purchaseSyncUuid)) {
    throw new Error(`Duplicate feed purchase detected (${purchaseSyncUuid}).`);
  }
  if (
    input.data.feedStockMovements.some(
      (m) => m.meta.syncUuid === movementSyncUuid || m.data.syncUuid === movementSyncUuid
    )
  ) {
    throw new Error(`Duplicate feed stock movement detected (${movementSyncUuid}).`);
  }
  const cleanInvoice = input.invoiceNumber?.trim() || null;
  const supplierName = input.supplierName.trim() || input.product.data.supplierName || 'Supplier';
  if (
    cleanInvoice &&
    input.data.feedPurchases.some(
      (p) =>
        !p.meta.deleted &&
        !p.data.isDeleted &&
        p.data.supplierName.trim().toLowerCase() === supplierName.toLowerCase() &&
        (p.data.invoiceNumber || '').trim().toLowerCase() === cleanInvoice.toLowerCase()
    )
  ) {
    throw new Error(`Duplicate supplier invoice "${cleanInvoice}" for ${supplierName}.`);
  }

  const qtyMilli = toMilliUnits(qty);
  const totalPaise = Math.max(1, roundDivideHalfUp(qtyMilli * unitCostPaise, 1000));
  const requestedPaidPaise = Math.max(0, toPaise(input.paidAmount));
  if (requestedPaidPaise > totalPaise) {
    throw new Error(
      `Paid amount (₹${formatPaise(requestedPaidPaise)}) cannot exceed purchase total (₹${formatPaise(totalPaise)}).`
    );
  }
  const pendingPaise = Math.max(0, totalPaise - requestedPaidPaise);

  const purchaseId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);
  const movementId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);

  const purchase: FeedPurchase = {
    purchaseId,
    purchaseNumber: makeCode('PUR'),
    purchaseDate: input.purchaseDate,
    supplierName,
    invoiceNumber: cleanInvoice,
    totalAmount: formatPaise(totalPaise),
    paidAmount: formatPaise(requestedPaidPaise),
    pendingAmount: formatPaise(pendingPaise),
    paymentMode: input.paymentMode,
    status: pendingPaise <= 0 ? 'PAID' : requestedPaidPaise > 0 ? 'PARTIAL' : 'PENDING',
    remarks: input.remarks?.trim() || null,
    isDeleted: false,
    items: [
      {
        productCode: input.product.data.productCode,
        productSyncUuid: input.product.meta.syncUuid,
        productNameSnapshot: input.product.data.productName,
        unitSnapshot: input.product.data.unit,
        quantity: roundStock(qty),
        unitCost: formatPaise(unitCostPaise),
        lineTotal: formatPaise(totalPaise),
      },
    ],
    recordVersion: 1,
    syncUuid: purchaseSyncUuid,
    updatedAt: nowMillis,
  };

  const nextStock = roundStock(input.product.data.stockQuantity + qty);
  const nextProdVer = input.product.meta.recordVersion + 1;
  const updatedProduct: FeedProduct = {
    ...input.product.data,
    stockQuantity: nextStock,
    purchasePrice: formatPaise(unitCostPaise),
    recordVersion: nextProdVer,
    updatedAt: nowMillis,
  };

  const movement: FeedStockMovement = {
    movementId,
    productId: input.product.data.productId,
    productCode: input.product.data.productCode,
    productSyncUuid: input.product.meta.syncUuid,
    productNameSnapshot: input.product.data.productName,
    unitSnapshot: input.product.data.unit,
    movementType: 'PURCHASE_IN',
    quantityDelta: roundStock(qty),
    stockAfter: nextStock,
    unitCost: formatPaise(unitCostPaise),
    referenceType: 'FEED_PURCHASE',
    referenceId: purchaseId,
    remarks: input.remarks?.trim() || `${purchase.purchaseNumber} from ${supplierName}`,
    actorName: input.actorName,
    movementDate: input.purchaseDate,
    createdAt: nowMillis,
    recordVersion: 1,
    syncUuid: movementSyncUuid,
  };

  const writes: SyncWriteEntry[] = [
    {
      entityType: 'FEED_PURCHASE',
      localRecordId: purchaseId,
      syncUuid: purchaseSyncUuid,
      operationType: 'CREATE',
      payload: purchase as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    },
    {
      entityType: 'FEED_PRODUCT',
      localRecordId: input.product.data.productId,
      syncUuid: input.product.meta.syncUuid,
      operationType: 'UPDATE',
      payload: updatedProduct as unknown as Record<string, unknown>,
      recordVersion: nextProdVer,
      existingMeta: input.product.meta,
    },
    {
      entityType: 'FEED_STOCK_MOVEMENT',
      localRecordId: movementId,
      syncUuid: movementSyncUuid,
      operationType: 'CREATE',
      payload: movement as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    },
  ];

  const audit: AuditHistoryDraft = {
    moduleName: 'ANIMAL_FEED',
    recordId: purchase.purchaseNumber,
    actionType: 'PURCHASE',
    diffSummary: `${input.product.data.productName} +${roundStock(qty)} ${input.product.data.unit} · ₹${purchase.totalAmount} (Paid: ₹${purchase.paidAmount}, Pending: ₹${purchase.pendingAmount})`,
  };

  return { writes, audit, purchase, updatedProduct, movement };
}

export interface FeedSalePlanInput {
  data: OwnerWorkspaceData;
  customer: SyncedItem<Customer>;
  product: SyncedItem<FeedProduct>;
  quantity: number;
  paidAtSale: number;
  settlementMode: string;
  saleDate: string;
  actorName: string;
  orderSyncUuid?: string;
  movementSyncUuid?: string;
  remarks?: string | null;
  nowMillis?: number;
  numericIdFactory?: () => number;
  codeFactory?: (prefix: string) => string;
  uuidFactory?: (prefix: string) => string;
}

export function buildFeedSalePlan(input: FeedSalePlanInput): AtomicPlanOutput & {
  order: FeedOrder;
  updatedProduct: FeedProduct;
  movement: FeedStockMovement;
  ledgerEntry: LedgerTransaction | null;
} {
  if (input.customer.meta.deleted || input.customer.data.isDeleted || input.customer.data.status !== 'ACTIVE') {
    throw new Error('Selected producer is inactive or deleted.');
  }
  if (input.product.meta.deleted || input.product.data.isDeleted) {
    throw new Error('Selected feed product is deleted.');
  }
  const qty = Number(input.quantity);
  if (!Number.isFinite(qty) || qty <= 0) {
    throw new Error('Sale quantity must be greater than zero.');
  }
  if (qty > input.product.data.stockQuantity) {
    throw new Error(
      `Insufficient stock! Only ${input.product.data.stockQuantity} ${input.product.data.unit} available.`
    );
  }
  const unitPricePaise = toPaise(input.product.data.sellingPrice);
  if (unitPricePaise <= 0) {
    throw new Error('Product selling price must be greater than zero.');
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const makeUuid = input.uuidFactory ?? defaultUuid;
  const makeCode = input.codeFactory ?? ((p: string) => generateCollisionSafeCode(p, nowMillis));
  const usedIds = new Set<number>();

  const orderSyncUuid = input.orderSyncUuid || makeUuid('FORD');
  const movementSyncUuid = input.movementSyncUuid || makeUuid('FMV');

  if (input.data.feedOrders.some((o) => o.meta.syncUuid === orderSyncUuid)) {
    throw new Error(`Duplicate feed order detected (${orderSyncUuid}).`);
  }
  if (
    input.data.feedStockMovements.some(
      (m) => m.meta.syncUuid === movementSyncUuid || m.data.syncUuid === movementSyncUuid
    )
  ) {
    throw new Error(`Duplicate feed stock movement detected (${movementSyncUuid}).`);
  }

  const qtyMilli = toMilliUnits(qty);
  const totalPaise = Math.max(1, roundDivideHalfUp(qtyMilli * unitPricePaise, 1000));
  const isCash = String(input.settlementMode || '').trim().toUpperCase() === 'CASH';
  const paidPaise = isCash ? totalPaise : Math.max(0, toPaise(input.paidAtSale));
  if (paidPaise > totalPaise) {
    throw new Error(
      `Paid at sale (₹${formatPaise(paidPaise)}) cannot exceed order total (₹${formatPaise(totalPaise)}).`
    );
  }
  const pendingPaise = Math.max(0, totalPaise - paidPaise);

  const orderId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);
  const movementId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);

  const order: FeedOrder = {
    orderId,
    orderNumber: makeCode('FS'),
    customerId: input.customer.data.customerId,
    customerSyncUuid: input.customer.meta.syncUuid,
    customerCodeSnapshot: input.customer.data.customerCode,
    customerNameSnapshot: input.customer.data.customerName,
    customerMobileSnapshot: input.customer.data.mobileNumber,
    saleDate: input.saleDate,
    totalAmount: formatPaise(totalPaise),
    paidAtSaleAmount: formatPaise(paidPaise),
    paidLaterAmount: '0.00',
    billDeductedAmount: '0.00',
    pendingDueAmount: formatPaise(pendingPaise),
    settlementMode: input.settlementMode,
    status: pendingPaise <= 0 ? 'PAID' : 'DUE',
    remarks: input.remarks?.trim() || null,
    isDeleted: false,
    items: [
      {
        productCode: input.product.data.productCode,
        productSyncUuid: input.product.meta.syncUuid,
        productNameSnapshot: input.product.data.productName,
        unitSnapshot: input.product.data.unit,
        quantity: roundStock(qty),
        unitPrice: formatPaise(unitPricePaise),
        lineTotal: formatPaise(totalPaise),
      },
    ],
    recordVersion: 1,
    syncUuid: orderSyncUuid,
    updatedAt: nowMillis,
  };

  const nextStock = roundStock(input.product.data.stockQuantity - qty);
  const nextProdVer = input.product.meta.recordVersion + 1;
  const updatedProduct: FeedProduct = {
    ...input.product.data,
    stockQuantity: nextStock,
    recordVersion: nextProdVer,
    updatedAt: nowMillis,
  };

  const movement: FeedStockMovement = {
    movementId,
    productId: input.product.data.productId,
    productCode: input.product.data.productCode,
    productSyncUuid: input.product.meta.syncUuid,
    productNameSnapshot: input.product.data.productName,
    unitSnapshot: input.product.data.unit,
    movementType: 'SALE_OUT',
    quantityDelta: -roundStock(qty),
    stockAfter: nextStock,
    unitCost: formatPaise(unitPricePaise),
    referenceType: 'FEED_ORDER',
    referenceId: orderId,
    remarks: `${order.orderNumber} to ${input.customer.data.customerCode}`,
    actorName: input.actorName,
    movementDate: input.saleDate,
    createdAt: nowMillis,
    recordVersion: 1,
    syncUuid: movementSyncUuid,
  };

  const writes: SyncWriteEntry[] = [
    {
      entityType: 'FEED_ORDER',
      localRecordId: orderId,
      syncUuid: orderSyncUuid,
      operationType: 'CREATE',
      payload: order as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    },
    {
      entityType: 'FEED_PRODUCT',
      localRecordId: input.product.data.productId,
      syncUuid: input.product.meta.syncUuid,
      operationType: 'UPDATE',
      payload: updatedProduct as unknown as Record<string, unknown>,
      recordVersion: nextProdVer,
      existingMeta: input.product.meta,
    },
    {
      entityType: 'FEED_STOCK_MOVEMENT',
      localRecordId: movementId,
      syncUuid: movementSyncUuid,
      operationType: 'CREATE',
      payload: movement as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    },
  ];

  // Match Android AnimalFeedRepositoryImpl: post ANIMAL_FEED_DUES ledger entry for unpaid credit exposure.
  let ledgerEntry: LedgerTransaction | null = null;
  if (pendingPaise > 0) {
    const txId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);
    const txUuid = makeUuid('TX');
    ledgerEntry = {
      transactionId: txId,
      customerId: input.customer.data.customerId,
      customerSyncUuid: input.customer.meta.syncUuid,
      customerCodeSnapshot: input.customer.data.customerCode,
      transactionDate: input.saleDate,
      transactionType: 'ANIMAL_FEED_DUES',
      creditAmount: '0.00',
      debitAmount: formatPaise(pendingPaise),
      description: `${order.orderNumber}: ${input.product.data.productName} x ${roundStock(qty)} ${input.product.data.unit}`,
      sourceType: 'FEED_ORDER_DUES',
      sourceId: orderId,
      sourceSyncUuid: orderSyncUuid,
      referenceNumber: order.orderNumber,
      status: 'POSTED',
      remarks: input.remarks?.trim() || null,
      recordVersion: 1,
      syncUuid: txUuid,
      updatedAt: nowMillis,
    };
    writes.push({
      entityType: 'LEDGER_TRANSACTION',
      localRecordId: txId,
      syncUuid: txUuid,
      operationType: 'CREATE',
      payload: ledgerEntry as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    });
  }

  const audit: AuditHistoryDraft = {
    moduleName: 'ANIMAL_FEED',
    recordId: order.orderNumber,
    actionType: 'SALE',
    diffSummary: `${input.customer.data.customerCode} · ${input.product.data.productName} -${roundStock(qty)} ${input.product.data.unit} · ₹${order.totalAmount} (Due: ₹${order.pendingDueAmount})`,
  };

  return { writes, audit, order, updatedProduct, movement, ledgerEntry };
}

export interface FeedPaymentPlanInput {
  data: OwnerWorkspaceData;
  customer: SyncedItem<Customer>;
  amount: number;
  paymentMode: string;
  paymentDate: string;
  referenceNumber?: string | null;
  remarks?: string | null;
  paymentSyncUuid?: string;
  nowMillis?: number;
  numericIdFactory?: () => number;
  codeFactory?: (prefix: string) => string;
  uuidFactory?: (prefix: string) => string;
}

export function buildFeedPaymentPlan(input: FeedPaymentPlanInput): AtomicPlanOutput & {
  payment: FeedPayment;
  updatedOrders: FeedOrder[];
  allocations: Array<{ orderSyncUuid: string; orderNumber: string; amount: string }>;
  ledgerEntry: LedgerTransaction | null;
} {
  if (input.customer.meta.deleted || input.customer.data.isDeleted) {
    throw new Error('Selected producer is deleted.');
  }
  const amountPaise = toPaise(input.amount);
  if (amountPaise <= 0) {
    throw new Error('Payment amount must be greater than zero.');
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const makeUuid = input.uuidFactory ?? defaultUuid;
  const makeCode = input.codeFactory ?? ((p: string) => generateCollisionSafeCode(p, nowMillis));
  const usedIds = new Set<number>();

  const paymentSyncUuid = input.paymentSyncUuid || makeUuid('FPAY');
  const cleanRef = input.referenceNumber?.trim() || null;

  // Duplicate payment guards
  if (input.data.feedPayments.some((p) => p.meta.syncUuid === paymentSyncUuid)) {
    throw new Error(`Duplicate feed payment detected (${paymentSyncUuid}).`);
  }
  if (
    cleanRef &&
    input.data.feedPayments.some(
      (p) =>
        !p.meta.deleted &&
        String(p.data.status || '').toUpperCase() !== 'REVERSED' &&
        matchesCustomerIdentity(p.data.customerSyncUuid, p.data.customerId, input.customer, input.data.customers) &&
        (p.data.referenceNumber || '').trim().toLowerCase() === cleanRef.toLowerCase()
    )
  ) {
    throw new Error(
      `Duplicate feed payment reference "${cleanRef}" already recorded for ${input.customer.data.customerCode}.`
    );
  }

  // FIFO allocation across pending non-cash feed orders
  const pendingOrders = input.data.feedOrders
    .filter(
      (o) =>
        !o.meta.deleted &&
        !o.data.isDeleted &&
        !isCashOrder(o.data) &&
        matchesCustomerIdentity(o.data.customerSyncUuid, o.data.customerId, input.customer, input.data.customers) &&
        toPaise(o.data.pendingDueAmount) > 0
    )
    .sort((a, b) => {
      const dateCmp = a.data.saleDate.localeCompare(b.data.saleDate);
      if (dateCmp !== 0) return dateCmp;
      return a.data.orderId - b.data.orderId;
    });

  let remainingPaise = amountPaise;
  const updatedOrders: FeedOrder[] = [];
  const allocations: Array<{ orderSyncUuid: string; orderNumber: string; amount: string }> = [];
  const orderWrites: SyncWriteEntry[] = [];

  for (const ord of pendingOrders) {
    if (remainingPaise <= 0) break;
    const duePaise = Math.max(0, toPaise(ord.data.pendingDueAmount));
    if (duePaise <= 0) continue;
    const appliedPaise = Math.min(duePaise, remainingPaise);
    remainingPaise -= appliedPaise;
    const nextDuePaise = Math.max(0, duePaise - appliedPaise);
    const nextPaidLaterPaise = Math.max(0, toPaise(ord.data.paidLaterAmount)) + appliedPaise;
    const nextVer = ord.meta.recordVersion + 1;
    const curStatus = String(ord.data.status || '').toUpperCase();
    const nextStatus = nextDuePaise === 0 ? 'PAID' : curStatus === 'COMPLETED' ? 'COMPLETED' : 'PARTIAL';

    const updatedOrder: FeedOrder = {
      ...ord.data,
      paidLaterAmount: formatPaise(nextPaidLaterPaise),
      pendingDueAmount: formatPaise(nextDuePaise),
      status: nextStatus,
      recordVersion: nextVer,
      updatedAt: nowMillis,
    };
    updatedOrders.push(updatedOrder);
    allocations.push({
      orderSyncUuid: ord.meta.syncUuid,
      orderNumber: ord.data.orderNumber,
      amount: formatPaise(appliedPaise),
    });
    orderWrites.push({
      entityType: 'FEED_ORDER',
      localRecordId: ord.data.orderId,
      syncUuid: ord.meta.syncUuid,
      operationType: 'UPDATE',
      payload: updatedOrder as unknown as Record<string, unknown>,
      recordVersion: nextVer,
      financialProtected: true,
      existingMeta: ord.meta,
    });
  }

  const allocatedPaise = amountPaise - remainingPaise;
  const paymentId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);
  const payment: FeedPayment = {
    paymentId,
    paymentNumber: makeCode('FP'),
    customerId: input.customer.data.customerId,
    customerSyncUuid: input.customer.meta.syncUuid,
    customerCodeSnapshot: input.customer.data.customerCode,
    customerNameSnapshot: input.customer.data.customerName,
    paymentDate: input.paymentDate,
    amount: formatPaise(amountPaise),
    paymentMode: input.paymentMode,
    referenceNumber: cleanRef,
    allocatedOrdersJson: JSON.stringify(allocations),
    remarks: input.remarks?.trim() || null,
    status: 'RECORDED',
    recordVersion: 1,
    syncUuid: paymentSyncUuid,
    updatedAt: nowMillis,
  };

  const writes: SyncWriteEntry[] = [
    {
      entityType: 'FEED_PAYMENT',
      localRecordId: paymentId,
      syncUuid: paymentSyncUuid,
      operationType: 'CREATE',
      payload: payment as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    },
    ...orderWrites,
  ];

  // Post a credit ledger entry for the allocated feed repayment so producer dues stay balanced.
  let ledgerEntry: LedgerTransaction | null = null;
  if (allocatedPaise > 0) {
    const txId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);
    const txUuid = makeUuid('TX');
    ledgerEntry = {
      transactionId: txId,
      customerId: input.customer.data.customerId,
      customerSyncUuid: input.customer.meta.syncUuid,
      customerCodeSnapshot: input.customer.data.customerCode,
      transactionDate: input.paymentDate,
      transactionType: 'ANIMAL_FEED_ADJUSTMENT',
      creditAmount: formatPaise(allocatedPaise),
      debitAmount: '0.00',
      description: `Feed payment ${payment.paymentNumber} (${input.paymentMode})`,
      sourceType: 'FEED_PAYMENT',
      sourceId: paymentId,
      sourceSyncUuid: paymentSyncUuid,
      referenceNumber: cleanRef || payment.paymentNumber,
      paymentMode: input.paymentMode,
      status: 'POSTED',
      remarks: input.remarks?.trim() || null,
      recordVersion: 1,
      syncUuid: txUuid,
      updatedAt: nowMillis,
    };
    writes.push({
      entityType: 'LEDGER_TRANSACTION',
      localRecordId: txId,
      syncUuid: txUuid,
      operationType: 'CREATE',
      payload: ledgerEntry as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    });
  }

  const audit: AuditHistoryDraft = {
    moduleName: 'ANIMAL_FEED',
    recordId: payment.paymentNumber,
    actionType: 'PAYMENT',
    diffSummary: `${input.customer.data.customerCode} · Paid ₹${payment.amount} (${input.paymentMode}) · Allocated ₹${formatPaise(allocatedPaise)} across ${allocations.length} order(s)`,
  };

  return { writes, audit, payment, updatedOrders, allocations, ledgerEntry };
}
