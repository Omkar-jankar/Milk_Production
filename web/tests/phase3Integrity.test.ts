import assert from 'node:assert/strict';
import test from 'node:test';
import {
  buildAdjustAdvancePlan,
  buildCreateAdvancePlan,
  buildEditAdvancePlan,
  resolveAdvanceStatus,
} from '../src/lib/advanceEngine.ts';
import {
  executeAtomicSyncPlan,
  type AtomicCommitDeps,
  type AtomicTxAdapter,
} from '../src/lib/atomicSyncRunner.ts';
import { validateMilkCollectionInput } from '../src/lib/collectionValidation.ts';
import {
  buildFeedPaymentPlan,
  buildFeedPurchasePlan,
  buildFeedSalePlan,
} from '../src/lib/feedEngine.ts';
import {
  buildRecycleBinRestorePlan,
  extractSyncUuidFromDeletionReason,
  formatDeletionReasonWithSyncUuid,
  stripSyncUuidMarker,
} from '../src/lib/recycleBinEngine.ts';
import type {
  AppSettingsPayload,
  Customer,
  CustomerAdvance,
  FeedOrder,
  FeedProduct,
  MilkCollection,
  OwnerWorkspaceData,
  RecycleBinItem,
  SyncedItem,
  SyncRecordMeta,
} from '../src/types.ts';

function makeMeta(
  entityType: SyncRecordMeta['entityType'],
  syncUuid: string,
  localRecordId: number,
  recordVersion: number = 1,
  overrides: Partial<SyncRecordMeta> = {}
): SyncRecordMeta {
  return {
    recordKey: `${entityType}_${syncUuid}`,
    entityType,
    localRecordId,
    syncUuid,
    recordVersion,
    deleted: false,
    financialProtected: false,
    checksumSha256: 'hash_abc',
    lastOperationId: `OP_${entityType}_${localRecordId}_v${recordVersion}`,
    updatedAtMillis: 1_767_000_000_000,
    ...overrides,
  };
}

function emptyWorkspace(): OwnerWorkspaceData {
  return {
    customers: [],
    collections: [],
    rateCharts: [],
    rateEntries: [],
    advances: [],
    advanceAdjustments: [],
    ledgerTransactions: [],
    billReceipts: [],
    feedProducts: [],
    feedPurchases: [],
    feedOrders: [],
    feedPayments: [],
    feedStockMovements: [],
    appSettings: null,
    presentAbsent: [],
    loading: false,
    error: null,
  };
}

function makeCustomer(
  id: number,
  syncUuid: string,
  code: string,
  mobile: string = '9876543210',
  deleted: boolean = false
): SyncedItem<Customer> {
  return {
    meta: makeMeta('CUSTOMER', syncUuid, id, 1, { deleted }),
    data: {
      customerId: id,
      customerCode: code,
      customerName: `Producer ${code}`,
      mobileNumber: mobile,
      normalizedMobileNumber: mobile,
      milkType: 'COW',
      status: 'ACTIVE',
      isDeleted: deleted,
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_767_000_000_000,
    },
  };
}

function makeProduct(
  id: number,
  syncUuid: string,
  stockQuantity: number,
  sellingPrice: string = '1200.00'
): SyncedItem<FeedProduct> {
  return {
    meta: makeMeta('FEED_PRODUCT', syncUuid, id, 1),
    data: {
      productId: id,
      productCode: `FD-${id}`,
      productName: 'Cattle Gold',
      normalizedName: 'cattle gold',
      category: 'CATTLE_FEED',
      unit: 'BAG',
      purchasePrice: '1000.00',
      sellingPrice,
      stockQuantity,
      lowStockThreshold: 5,
      isActive: true,
      supplierName: 'Agro Feeds',
      isDeleted: false,
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_767_000_000_000,
    },
  };
}

function makeCollection(
  id: number,
  syncUuid: string,
  customer: SyncedItem<Customer>,
  overrides: Partial<MilkCollection> = {},
  metaOverrides: Partial<SyncRecordMeta> = {}
): SyncedItem<MilkCollection> {
  return {
    meta: makeMeta('MILK_COLLECTION', syncUuid, id, 1, {
      financialProtected: true,
      ...metaOverrides,
    }),
    data: {
      collectionId: id,
      customerId: customer.data.customerId,
      customerSyncUuid: customer.meta.syncUuid,
      customerCodeSnapshot: customer.data.customerCode,
      customerNameSnapshot: customer.data.customerName,
      collectionDate: '2026-12-20',
      session: 'MORNING',
      milkType: 'COW',
      liters: 10,
      fat: 4.0,
      snf: 8.5,
      ratePerLiter: '40.00',
      totalAmount: '400.00',
      isReversed: false,
      isDeleted: false,
      recordVersion: 1,
      syncUuid,
      modifiedAt: 1_767_000_000_000,
      ...overrides,
    },
  };
}

function createInMemoryTx(
  initialRecords: Map<string, Record<string, unknown>>,
  initialRecycle: Map<string, Record<string, unknown>> = new Map()
) {
  const stagedRecords = new Map<string, Record<string, unknown>>();
  const stagedRecycle = new Map<string, Record<string, unknown>>();
  const operations: Record<string, unknown>[] = [];
  const audits: Record<string, unknown>[] = [];

  const adapter: AtomicTxAdapter = {
    async getSyncRecord(recordKey) {
      const existing = initialRecords.get(recordKey);
      return existing ? { exists: true, data: { ...existing } } : { exists: false, data: null };
    },
    setSyncRecord(recordKey, data) {
      stagedRecords.set(recordKey, { ...data });
    },
    updateSyncRecord(recordKey, data) {
      const existing = initialRecords.get(recordKey) || {};
      stagedRecords.set(recordKey, { ...existing, ...data });
    },
    setSyncOperation(_operationId, data) {
      operations.push({ ...data });
    },
    setAuditHistory(_auditUuid, data) {
      audits.push({ ...data });
    },
    async getRecycleBin(recycleUuid) {
      const existing = initialRecycle.get(recycleUuid);
      return existing ? { exists: true, data: { ...existing } } : { exists: false, data: null };
    },
    setRecycleBin(recycleUuid, data) {
      stagedRecycle.set(recycleUuid, { ...data });
    },
    updateRecycleBin(recycleUuid, data) {
      const existing = initialRecycle.get(recycleUuid) || {};
      stagedRecycle.set(recycleUuid, { ...existing, ...data });
    },
  };

  return { adapter, stagedRecords, stagedRecycle, operations, audits };
}

function makeDeps(nowMillis = 1_767_000_000_000): AtomicCommitDeps {
  let auditSeq = 1;
  return {
    serverTimestamp: () => 'SERVER_TS',
    sha256Hex: async (input) => `hash_${input.length}`,
    newOperationId: (entityType, localId, version) => `OP_${entityType}_${localId}_v${version}`,
    newAuditUuid: () => `AUD_${auditSeq++}`,
    sanitizeId: (raw) => raw.replace(/[^A-Za-z0-9_-]/g, '_'),
    actionDate: () => '2026-12-29',
    actionTime: () => '10:30:00',
    nowMillis: () => nowMillis,
  };
}

function idSeq(start = 2_000_000): () => number {
  let cur = start;
  return () => cur++;
}

function uuidSeq(): (prefix: string) => string {
  let cur = 1;
  return (prefix) => `${prefix}_TEST_${cur++}`;
}

// ---------------------------------------------------------------------------
// 1. Atomic Animal Feed Operations
// ---------------------------------------------------------------------------

test('Feed purchase creates purchase, updates stock, logs PURCHASE_IN movement & audit; blocks duplicate invoice/UUID', () => {
  const data = emptyWorkspace();
  const product = makeProduct(101, 'FPRD-1', 10);
  data.feedProducts.push(product);

  const plan = buildFeedPurchasePlan({
    data,
    product,
    supplierName: 'Agro Feeds',
    invoiceNumber: 'INV-900',
    quantity: 5,
    unitCost: 1050,
    paidAmount: 3000,
    paymentMode: 'UPI',
    purchaseDate: '2026-12-29',
    actorName: 'Owner Web',
    purchaseSyncUuid: 'FPUR-1',
    movementSyncUuid: 'FMV-1',
    numericIdFactory: idSeq(3_000_000),
    uuidFactory: uuidSeq(),
  });

  assert.equal(plan.writes.length, 3);
  assert.deepEqual(
    plan.writes.map((w) => w.entityType),
    ['FEED_PURCHASE', 'FEED_PRODUCT', 'FEED_STOCK_MOVEMENT']
  );
  assert.equal(plan.purchase.totalAmount, '5250.00');
  assert.equal(plan.purchase.paidAmount, '3000.00');
  assert.equal(plan.purchase.pendingAmount, '2250.00');
  assert.equal(plan.purchase.status, 'PARTIAL');
  assert.equal(plan.updatedProduct.stockQuantity, 15);
  assert.equal(plan.movement.movementType, 'PURCHASE_IN');
  assert.equal(plan.movement.quantityDelta, 5);
  assert.equal(plan.movement.stockAfter, 15);
  assert.equal(plan.audit.actionType, 'PURCHASE');

  // Seed recorded purchase & movement to test duplicate protection
  data.feedPurchases.push({ meta: makeMeta('FEED_PURCHASE', 'FPUR-1', plan.purchase.purchaseId), data: plan.purchase });
  data.feedStockMovements.push({ meta: makeMeta('FEED_STOCK_MOVEMENT', 'FMV-1', plan.movement.movementId), data: plan.movement });

  assert.throws(
    () =>
      buildFeedPurchasePlan({
        data,
        product,
        supplierName: 'Agro Feeds',
        invoiceNumber: 'INV-901',
        quantity: 2,
        unitCost: 1000,
        paidAmount: 0,
        paymentMode: 'CASH',
        purchaseDate: '2026-12-29',
        actorName: 'Owner Web',
        purchaseSyncUuid: 'FPUR-1',
      }),
    /Duplicate feed purchase/
  );
  assert.throws(
    () =>
      buildFeedPurchasePlan({
        data,
        product,
        supplierName: 'Agro Feeds',
        invoiceNumber: 'INV-901',
        quantity: 2,
        unitCost: 1000,
        paidAmount: 0,
        paymentMode: 'CASH',
        purchaseDate: '2026-12-29',
        actorName: 'Owner Web',
        movementSyncUuid: 'FMV-1',
      }),
    /Duplicate feed stock movement/
  );
  assert.throws(
    () =>
      buildFeedPurchasePlan({
        data,
        product,
        supplierName: 'agro feeds',
        invoiceNumber: 'inv-900',
        quantity: 2,
        unitCost: 1000,
        paidAmount: 0,
        paymentMode: 'CASH',
        purchaseDate: '2026-12-29',
        actorName: 'Owner Web',
      }),
    /Duplicate supplier invoice/
  );
});

test('Feed sale posts ANIMAL_FEED_DUES for credit, omits ledger due for cash, and rejects overselling', () => {
  const data = emptyWorkspace();
  const cust = makeCustomer(1, 'CUST-1', 'C001');
  const product = makeProduct(101, 'FPRD-1', 4, '1200.00');
  data.customers.push(cust);
  data.feedProducts.push(product);

  const creditSale = buildFeedSalePlan({
    data,
    customer: cust,
    product,
    quantity: 2,
    paidAtSale: 400,
    settlementMode: 'CREDIT',
    saleDate: '2026-12-29',
    actorName: 'Owner Web',
    numericIdFactory: idSeq(4_000_000),
    uuidFactory: uuidSeq(),
  });
  assert.equal(creditSale.writes.length, 4);
  assert.equal(creditSale.order.pendingDueAmount, '2000.00');
  assert.equal(creditSale.updatedProduct.stockQuantity, 2);
  assert.equal(creditSale.movement.movementType, 'SALE_OUT');
  assert.equal(creditSale.movement.quantityDelta, -2);
  assert.ok(creditSale.ledgerEntry);
  assert.equal(creditSale.ledgerEntry.transactionType, 'ANIMAL_FEED_DUES');
  assert.equal(creditSale.ledgerEntry.debitAmount, '2000.00');
  assert.equal(creditSale.audit.actionType, 'SALE');

  const cashSale = buildFeedSalePlan({
    data,
    customer: cust,
    product,
    quantity: 1,
    paidAtSale: 0,
    settlementMode: 'CASH',
    saleDate: '2026-12-29',
    actorName: 'Owner Web',
    numericIdFactory: idSeq(4_100_000),
    uuidFactory: uuidSeq(),
  });
  assert.equal(cashSale.writes.length, 3);
  assert.equal(cashSale.order.paidAtSaleAmount, '1200.00');
  assert.equal(cashSale.order.pendingDueAmount, '0.00');
  assert.equal(cashSale.ledgerEntry, null);

  assert.throws(
    () =>
      buildFeedSalePlan({
        data,
        customer: cust,
        product,
        quantity: 5,
        paidAtSale: 0,
        settlementMode: 'CREDIT',
        saleDate: '2026-12-29',
        actorName: 'Owner Web',
      }),
    /Insufficient stock/
  );
});

test('Feed payment allocates FIFO across pending non-cash orders, writes credit ledger, blocks duplicates, and rolls back on version conflict', async () => {
  const data = emptyWorkspace();
  const cust = makeCustomer(1, 'CUST-1', 'C001');
  const order1: FeedOrder = {
    orderId: 10,
    orderNumber: 'FS-10',
    customerId: 1,
    customerSyncUuid: 'CUST-1',
    customerCodeSnapshot: 'C001',
    customerNameSnapshot: 'Producer C001',
    saleDate: '2026-12-01',
    totalAmount: '1000.00',
    paidAtSaleAmount: '0.00',
    paidLaterAmount: '0.00',
    billDeductedAmount: '0.00',
    pendingDueAmount: '1000.00',
    settlementMode: 'CREDIT',
    status: 'DUE',
    items: [],
    recordVersion: 1,
    syncUuid: 'FORD-1',
    updatedAt: 1,
  };
  const order2: FeedOrder = {
    ...order1,
    orderId: 11,
    orderNumber: 'FS-11',
    saleDate: '2026-12-10',
    pendingDueAmount: '1500.00',
    totalAmount: '1500.00',
    syncUuid: 'FORD-2',
  };
  data.customers.push(cust);
  data.feedOrders.push(
    { meta: makeMeta('FEED_ORDER', 'FORD-2', 11, 1, { financialProtected: true }), data: order2 },
    { meta: makeMeta('FEED_ORDER', 'FORD-1', 10, 1, { financialProtected: true }), data: order1 }
  );

  const plan = buildFeedPaymentPlan({
    data,
    customer: cust,
    amount: 1600,
    paymentMode: 'UPI',
    paymentDate: '2026-12-29',
    referenceNumber: 'UTR-7788',
    paymentSyncUuid: 'FPAY-1',
    numericIdFactory: idSeq(5_000_000),
    uuidFactory: uuidSeq(),
  });

  assert.equal(plan.allocations.length, 2);
  assert.deepEqual(plan.allocations, [
    { orderSyncUuid: 'FORD-1', orderNumber: 'FS-10', amount: '1000.00' },
    { orderSyncUuid: 'FORD-2', orderNumber: 'FS-11', amount: '600.00' },
  ]);
  assert.equal(plan.updatedOrders[0].pendingDueAmount, '0.00');
  assert.equal(plan.updatedOrders[0].status, 'PAID');
  assert.equal(plan.updatedOrders[1].pendingDueAmount, '900.00');
  assert.equal(plan.updatedOrders[1].status, 'PARTIAL');
  assert.ok(plan.ledgerEntry);
  assert.equal(plan.ledgerEntry.transactionType, 'ANIMAL_FEED_ADJUSTMENT');
  assert.equal(plan.ledgerEntry.sourceType, 'FEED_PAYMENT');
  assert.equal(plan.ledgerEntry.creditAmount, '1600.00');

  // Concurrency conflict on order2 must abort ALL writes (no partial payment, order1 update, or ledger)
  const store = new Map<string, Record<string, unknown>>([
    ['FEED_ORDER_FORD-1', { recordVersion: 1, financialProtected: true }],
    ['FEED_ORDER_FORD-2', { recordVersion: 3, financialProtected: true }], // updated concurrently
  ]);
  const conflictTx = createInMemoryTx(store);
  await assert.rejects(
    () =>
      executeAtomicSyncPlan(
        conflictTx.adapter,
        { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
        plan.writes,
        plan.audit,
        makeDeps()
      ),
    /CONFLICT: FEED_ORDER \(FORD-2\)/
  );
  assert.equal(conflictTx.stagedRecords.size, 0);
  assert.equal(conflictTx.operations.length, 0);
  assert.equal(conflictTx.audits.length, 0);

  // Duplicate payment reference / UUID rejected
  data.feedPayments.push({
    meta: makeMeta('FEED_PAYMENT', 'FPAY-1', plan.payment.paymentId, 1),
    data: plan.payment,
  });
  assert.throws(
    () =>
      buildFeedPaymentPlan({
        data,
        customer: cust,
        amount: 100,
        paymentMode: 'UPI',
        paymentDate: '2026-12-29',
        referenceNumber: 'utr-7788',
      }),
    /Duplicate feed payment reference/
  );
});

// ---------------------------------------------------------------------------
// 2. Atomic Advance Operations
// ---------------------------------------------------------------------------

test('Advance create, edit, adjust, repayment keep remainingAmount and ledger consistent and prevent over/duplicate adjustments', async () => {
  const data = emptyWorkspace();
  const cust = makeCustomer(1, 'CUST-1', 'C001');
  data.customers.push(cust);

  const createPlan = buildCreateAdvancePlan({
    data,
    customer: cust,
    advanceDate: '2026-12-01',
    amount: 5000,
    purpose: 'Festival',
    paymentMode: 'BANK',
    referenceNumber: 'ADV-REF-1',
    advanceSyncUuid: 'ADV-1',
    numericIdFactory: idSeq(6_000_000),
    uuidFactory: uuidSeq(),
  });
  assert.equal(createPlan.writes.length, 2);
  assert.equal(createPlan.advance.remainingAmount, '5000.00');
  assert.equal(createPlan.ledgerEntry.transactionType, 'ADVANCE_GIVEN');
  assert.equal(createPlan.ledgerEntry.debitAmount, '5000.00');

  const advItem: SyncedItem<CustomerAdvance> = {
    meta: makeMeta('ADVANCE', 'ADV-1', createPlan.advance.advanceId, 1, { financialProtected: true }),
    data: createPlan.advance,
  };
  data.advances.push(advItem);

  // Duplicate advance reference rejected
  assert.throws(
    () =>
      buildCreateAdvancePlan({
        data,
        customer: cust,
        advanceDate: '2026-12-02',
        amount: 500,
        purpose: 'Test',
        paymentMode: 'CASH',
        referenceNumber: 'adv-ref-1',
      }),
    /Duplicate advance reference/
  );

  // Partial repayment (CASH_RETURN)
  const repayPlan = buildAdjustAdvancePlan({
    data,
    existing: advItem,
    adjustmentDate: '2026-12-10',
    amount: 2000,
    adjustmentKind: 'CASH_RETURN',
    paymentMode: 'UPI',
    referenceNumber: 'REP-100',
    adjustmentSyncUuid: 'ADJ-1',
    numericIdFactory: idSeq(6_100_000),
    uuidFactory: uuidSeq(),
  });
  assert.equal(repayPlan.updatedAdvance.remainingAmount, '3000.00');
  assert.equal(repayPlan.updatedAdvance.status, 'PARTIALLY_ADJUSTED');
  assert.equal(repayPlan.ledgerEntry.transactionType, 'ADVANCE_REPAYMENT');
  assert.equal(repayPlan.ledgerEntry.creditAmount, '2000.00');

  const advV2: SyncedItem<CustomerAdvance> = {
    meta: makeMeta('ADVANCE', 'ADV-1', createPlan.advance.advanceId, 2, { financialProtected: true }),
    data: repayPlan.updatedAdvance,
  };
  data.advances[0] = advV2;
  data.advanceAdjustments.push({
    meta: makeMeta('ADVANCE_ADJUSTMENT', 'ADJ-1', repayPlan.adjustment.adjustmentId, 1),
    data: repayPlan.adjustment,
  });
  data.ledgerTransactions.push({
    meta: makeMeta('LEDGER_TRANSACTION', repayPlan.ledgerEntry.syncUuid, repayPlan.ledgerEntry.transactionId, 1),
    data: repayPlan.ledgerEntry,
  });

  // Duplicate adjustment reference rejected
  assert.throws(
    () =>
      buildAdjustAdvancePlan({
        data,
        existing: advV2,
        adjustmentDate: '2026-12-11',
        amount: 500,
        adjustmentKind: 'CASH_RETURN',
        referenceNumber: 'rep-100',
      }),
    /Duplicate advance adjustment\/repayment reference/
  );

  // Over-adjustment rejected
  assert.throws(
    () =>
      buildAdjustAdvancePlan({
        data,
        existing: advV2,
        adjustmentDate: '2026-12-11',
        amount: 3000.01,
        adjustmentKind: 'BILL_ADJUSTMENT',
      }),
    /exceeds remaining advance balance/
  );

  // Edit cannot reduce below already-adjusted amount (2000)
  assert.throws(
    () =>
      buildEditAdvancePlan({
        data,
        existing: advV2,
        advanceDate: '2026-12-01',
        originalAmount: 1999.99,
        purpose: 'Festival',
        paymentMode: 'BANK',
      }),
    /Cannot reduce advance below already adjusted\/repaid amount/
  );

  // Edit up to 6000 preserves 2000 adjusted -> 4000 remaining + delta debit ledger
  const editPlan = buildEditAdvancePlan({
    data,
    existing: advV2,
    advanceDate: '2026-12-01',
    originalAmount: 6000,
    purpose: 'Festival+',
    paymentMode: 'BANK',
    numericIdFactory: idSeq(6_200_000),
    uuidFactory: uuidSeq(),
  });
  assert.equal(editPlan.updatedAdvance.remainingAmount, '4000.00');
  assert.equal(editPlan.updatedAdvance.status, 'PARTIALLY_ADJUSTED');
  assert.ok(editPlan.ledgerEntry);
  assert.equal(editPlan.ledgerEntry.transactionType, 'MANUAL_DEBIT_ADJUSTMENT');
  assert.equal(editPlan.ledgerEntry.debitAmount, '1000.00');

  // Full bill adjustment resolves FULLY_ADJUSTED
  const advV3: SyncedItem<CustomerAdvance> = {
    meta: makeMeta('ADVANCE', 'ADV-1', createPlan.advance.advanceId, 3, { financialProtected: true }),
    data: editPlan.updatedAdvance,
  };
  const fullAdjPlan = buildAdjustAdvancePlan({
    data,
    existing: advV3,
    adjustmentDate: '2026-12-20',
    amount: 4000,
    adjustmentKind: 'BILL_ADJUSTMENT',
    adjustmentSyncUuid: 'ADJ-2',
    numericIdFactory: idSeq(6_300_000),
    uuidFactory: uuidSeq(),
  });
  assert.equal(fullAdjPlan.updatedAdvance.remainingAmount, '0.00');
  assert.equal(fullAdjPlan.updatedAdvance.status, 'FULLY_ADJUSTED');
  assert.equal(fullAdjPlan.ledgerEntry.transactionType, 'ADVANCE_ADJUSTMENT');
  assert.equal(fullAdjPlan.ledgerEntry.debitAmount, '4000.00');
  assert.equal(resolveAdvanceStatus(0, 6000), 'FULLY_ADJUSTED');

  // Rollback check on stale advance version
  const staleStore = new Map<string, Record<string, unknown>>([
    ['ADVANCE_ADV-1', { recordVersion: 9, financialProtected: true }],
  ]);
  const staleTx = createInMemoryTx(staleStore);
  await assert.rejects(
    () =>
      executeAtomicSyncPlan(
        staleTx.adapter,
        { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
        fullAdjPlan.writes,
        fullAdjPlan.audit,
        makeDeps()
      ),
    /CONFLICT: ADVANCE \(ADV-1\)/
  );
  assert.equal(staleTx.stagedRecords.size, 0);
  assert.equal(staleTx.audits.length, 0);
});

// ---------------------------------------------------------------------------
// 3. Milk Collection Validation
// ---------------------------------------------------------------------------

test('Milk collection validation enforces APP_SETTINGS strictly without inventing limits and blocks active duplicates', () => {
  const cust = makeCustomer(1, 'CUST-1', 'C001');
  const existing = makeCollection(10, 'MC-10', cust, {
    collectionDate: '2026-12-20',
    session: 'MORNING',
    milkType: 'COW',
  });
  const deletedExisting = makeCollection(
    11,
    'MC-11',
    cust,
    { collectionDate: '2026-12-21', session: 'MORNING', milkType: 'COW', isDeleted: true },
    { deleted: true }
  );

  // Without appSettings, no arbitrary FAT/SNF/future limits are invented
  assert.deepEqual(
    validateMilkCollectionInput({
      customer: cust,
      collectionDate: '2026-12-25',
      todayDate: '2026-12-20',
      session: 'EVENING',
      milkType: 'BUFFALO',
      liters: 150,
      fat: 14.5,
      snf: 12.2,
      appSettings: null,
      existingCollections: [existing],
      hasResolvedRate: true,
    }),
    { valid: true }
  );

  const settings: AppSettingsPayload = {
    settingId: 1,
    selectedLanguage: 'en',
    themeMode: 'light',
    autoLockEnabled: false,
    autoLockTimeoutMinutes: 5,
    allowFutureCollectionDate: false,
    minFatLimit: 3.0,
    maxFatLimit: 10.0,
    minSnfLimit: 7.5,
    maxSnfLimit: 10.5,
    variationAlertsEnabled: true,
    variationLookbackCount: 7,
    variationMinSamples: 3,
    qtyVariationPercent: 25,
    fatVariationTolerance: 0.8,
    snfVariationTolerance: 0.5,
    advanceDeductionMode: 'AUTO_DEDUCTION',
    fixedAdvanceDeductionAmount: '0.00',
    recordVersion: 1,
    syncUuid: 'SET-1',
    updatedAt: 1,
  };

  assert.equal(
    validateMilkCollectionInput({
      customer: cust,
      collectionDate: '2026-12-22',
      todayDate: '2026-12-20',
      session: 'MORNING',
      milkType: 'COW',
      liters: 5,
      fat: 4.0,
      snf: 8.5,
      appSettings: settings,
      existingCollections: [],
      hasResolvedRate: true,
    }).code,
    'FUTURE_DATE_DISALLOWED'
  );

  assert.equal(
    validateMilkCollectionInput({
      customer: cust,
      collectionDate: '2026-12-20',
      todayDate: '2026-12-20',
      session: 'EVENING',
      milkType: 'COW',
      liters: 5,
      fat: 2.5,
      snf: 8.5,
      appSettings: settings,
      existingCollections: [],
      hasResolvedRate: true,
    }).code,
    'FAT_BELOW_MIN'
  );

  assert.equal(
    validateMilkCollectionInput({
      customer: cust,
      collectionDate: '2026-12-20',
      todayDate: '2026-12-20',
      session: 'EVENING',
      milkType: 'COW',
      liters: 5,
      fat: 10.5,
      snf: 8.5,
      appSettings: settings,
      existingCollections: [],
      hasResolvedRate: true,
    }).code,
    'FAT_ABOVE_MAX'
  );

  assert.equal(
    validateMilkCollectionInput({
      customer: cust,
      collectionDate: '2026-12-20',
      todayDate: '2026-12-20',
      session: 'EVENING',
      milkType: 'COW',
      liters: 5,
      fat: 4.0,
      snf: 7.0,
      appSettings: settings,
      existingCollections: [],
      hasResolvedRate: true,
    }).code,
    'SNF_BELOW_MIN'
  );

  assert.equal(
    validateMilkCollectionInput({
      customer: cust,
      collectionDate: '2026-12-20',
      todayDate: '2026-12-20',
      session: 'EVENING',
      milkType: 'COW',
      liters: 5,
      fat: 4.0,
      snf: 11.0,
      appSettings: settings,
      existingCollections: [],
      hasResolvedRate: true,
    }).code,
    'SNF_ABOVE_MAX'
  );

  // Duplicate active entry blocked
  assert.equal(
    validateMilkCollectionInput({
      customer: cust,
      collectionDate: '2026-12-20',
      todayDate: '2026-12-20',
      session: 'MORNING',
      milkType: 'COW',
      liters: 5,
      fat: 4.0,
      snf: 8.5,
      appSettings: settings,
      existingCollections: [existing],
      hasResolvedRate: true,
    }).code,
    'DUPLICATE_ENTRY'
  );

  // Editing self allowed; deleted row does not block; rate unavailability preserved
  assert.equal(
    validateMilkCollectionInput({
      customer: cust,
      collectionDate: '2026-12-20',
      todayDate: '2026-12-20',
      session: 'MORNING',
      milkType: 'COW',
      liters: 8,
      fat: 4.0,
      snf: 8.5,
      appSettings: settings,
      existingCollections: [existing],
      editingSyncUuid: 'MC-10',
      hasResolvedRate: true,
    }).valid,
    true
  );
  assert.equal(
    validateMilkCollectionInput({
      customer: cust,
      collectionDate: '2026-12-21',
      todayDate: '2026-12-20',
      session: 'MORNING',
      milkType: 'COW',
      liters: 8,
      fat: 4.0,
      snf: 8.5,
      appSettings: { ...settings, allowFutureCollectionDate: true },
      existingCollections: [deletedExisting],
      hasResolvedRate: true,
    }).valid,
    true
  );
  assert.equal(
    validateMilkCollectionInput({
      customer: cust,
      collectionDate: '2026-12-20',
      todayDate: '2026-12-20',
      session: 'EVENING',
      milkType: 'COW',
      liters: 8,
      fat: 4.0,
      snf: 8.5,
      appSettings: settings,
      existingCollections: [],
      hasResolvedRate: false,
    }).code,
    'RATE_UNAVAILABLE'
  );
});

// ---------------------------------------------------------------------------
// 4. Recycle Bin & Atomic Restore/Soft-Delete
// ---------------------------------------------------------------------------

test('Recycle Bin marker embeds syncUuid within 500-char deletionReason limit and strips cleanly for display', () => {
  const longReason = 'x'.repeat(600);
  const formatted = formatDeletionReasonWithSyncUuid(longReason, 'CUST_UUID_123');
  assert.ok(formatted.length <= 500);
  assert.equal(extractSyncUuidFromDeletionReason(formatted), 'CUST_UUID_123');
  assert.ok(!stripSyncUuidMarker(formatted).includes('SYNC_UUID'));
});

test('Recycle Bin restores by exact syncUuid even on colliding originalRecordId, rejects unsupported types, duplicates, and rolls back on conflict', async () => {
  const data = emptyWorkspace();
  const custA = makeCustomer(77, 'CUST-A', 'C001', '9000000001', true);
  const custB = makeCustomer(77, 'CUST-B', 'C002', '9000000002', true);
  data.customers.push(custA, custB);

  // Exact syncUuid resolves CUST-B despite identical originalRecordId 77
  const rbExact: RecycleBinItem = {
    recycleUuid: 'RB-1',
    category: 'CUSTOMER',
    entityType: 'CUSTOMER',
    originalRecordId: 77,
    displayTitle: 'C002',
    displaySubtitle: 'Producer C002',
    deletionReason: formatDeletionReasonWithSyncUuid('Cleanup', 'CUST-B'),
    deletedBy: 'Owner Web',
    deletedAtMillis: 1_767_000_000_000,
    status: 'IN_BIN',
  };
  const plan = buildRecycleBinRestorePlan(data, rbExact);
  assert.equal(plan.restoredSyncUuid, 'CUST-B');
  assert.equal(plan.writes[0].syncUuid, 'CUST-B');
  assert.equal(plan.writes[0].localRecordId, 77);
  assert.equal(plan.recycleUpdates[0].nextStatus, 'RESTORED');
  assert.equal(plan.audit.actionType, 'RESTORE');

  // Legacy entry without syncUuid marker fails closed when ambiguous (>1 matches)
  assert.throws(
    () =>
      buildRecycleBinRestorePlan(data, {
        ...rbExact,
        deletionReason: 'Legacy delete without marker',
      }),
    /ambiguous CUSTOMER ID 77/
  );

  // Unsupported entity type rejected cleanly
  assert.throws(
    () =>
      buildRecycleBinRestorePlan(data, {
        ...rbExact,
        entityType: 'RATE_CHART',
        category: 'RATE_CHART',
      }),
    /Safe restore is not supported/
  );

  // Duplicate active customer code blocks restore
  const activeDup = makeCustomer(88, 'CUST-DUP', 'C002', '9999999999', false);
  data.customers.push(activeDup);
  assert.throws(() => buildRecycleBinRestorePlan(data, rbExact), /already uses the same code or mobile/);

  // Atomic rollback: if sync_record version conflicts, Recycle Bin stays IN_BIN (never marked RESTORED)
  const conflictTx = createInMemoryTx(
    new Map([['CUSTOMER_CUST-B', { recordVersion: 5, financialProtected: false }]]),
    new Map([['RB-1', { status: 'IN_BIN' }]])
  );
  await assert.rejects(
    () =>
      executeAtomicSyncPlan(
        conflictTx.adapter,
        { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
        plan.writes,
        plan.audit,
        makeDeps(),
        { updates: plan.recycleUpdates }
      ),
    /CONFLICT: CUSTOMER \(CUST-B\)/
  );
  assert.equal(conflictTx.stagedRecords.size, 0);
  assert.equal(conflictTx.stagedRecycle.size, 0);
  assert.equal(conflictTx.audits.length, 0);

  // Atomic rollback: if Recycle Bin already RESTORED on server, abort entire restore
  const alreadyRestoredTx = createInMemoryTx(
    new Map([['CUSTOMER_CUST-B', { recordVersion: 1, financialProtected: false }]]),
    new Map([['RB-1', { status: 'RESTORED' }]])
  );
  await assert.rejects(
    () =>
      executeAtomicSyncPlan(
        alreadyRestoredTx.adapter,
        { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
        plan.writes,
        plan.audit,
        makeDeps(),
        { updates: plan.recycleUpdates }
      ),
    /CONFLICT: Recycle Bin entry \(RB-1\) is already RESTORED/
  );
  assert.equal(alreadyRestoredTx.stagedRecords.size, 0);
  assert.equal(alreadyRestoredTx.stagedRecycle.size, 0);

  // Successful atomic restore commits record + recycle_bin RESTORED + audit together
  const okTx = createInMemoryTx(
    new Map([['CUSTOMER_CUST-B', { recordVersion: 1, financialProtected: false }]]),
    new Map([['RB-1', { status: 'IN_BIN' }]])
  );
  await executeAtomicSyncPlan(
    okTx.adapter,
    { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
    plan.writes,
    plan.audit,
    makeDeps(),
    { updates: plan.recycleUpdates }
  );
  assert.equal(okTx.stagedRecords.get('CUSTOMER_CUST-B')?.deleted, false);
  assert.equal(okTx.stagedRecords.get('CUSTOMER_CUST-B')?.recordVersion, 2);
  assert.equal(okTx.stagedRecycle.get('RB-1')?.status, 'RESTORED');
  assert.equal(okTx.audits.length, 1);

  // Atomic soft-delete creates recycle_bin entry with exact syncUuid + record update + audit
  const mc = makeCollection(50, 'MC-50', activeDup);
  const softDelTx = createInMemoryTx(
    new Map([['MILK_COLLECTION_MC-50', { recordVersion: 1, financialProtected: true }]])
  );
  await executeAtomicSyncPlan(
    softDelTx.adapter,
    { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
    [
      {
        entityType: 'MILK_COLLECTION',
        localRecordId: mc.data.collectionId,
        syncUuid: mc.meta.syncUuid,
        operationType: 'SOFT_DELETE',
        payload: { ...mc.data, isDeleted: true, recordVersion: 2 },
        recordVersion: 2,
        deleted: true,
        financialProtected: true,
        existingMeta: mc.meta,
      },
    ],
    { moduleName: 'MILK_COLLECTION', recordId: '50', actionType: 'SOFT_DELETE', diffSummary: 'Moved to bin' },
    makeDeps(),
    {
      creates: [
        {
          recycleUuid: 'RB-MC-50',
          category: 'MILK_COLLECTION',
          entityType: 'MILK_COLLECTION',
          originalRecordId: 50,
          displayTitle: 'C002 · 10L',
          displaySubtitle: '2026-12-20 MORNING',
          deletionReason: formatDeletionReasonWithSyncUuid('Wrong entry', 'MC-50'),
        },
      ],
    }
  );
  assert.equal(softDelTx.stagedRecords.get('MILK_COLLECTION_MC-50')?.deleted, true);
  assert.equal(softDelTx.stagedRecycle.get('RB-MC-50')?.status, 'IN_BIN');
  assert.equal(
    extractSyncUuidFromDeletionReason(softDelTx.stagedRecycle.get('RB-MC-50')?.deletionReason as string),
    'MC-50'
  );
  assert.equal(softDelTx.audits.length, 1);
});
