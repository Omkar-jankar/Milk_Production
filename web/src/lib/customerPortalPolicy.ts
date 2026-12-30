import type {
  Customer,
  CustomerCloudSlip,
  CustomerPortalLinkStatus,
  CustomerPortalSummary,
  CustomerWebPortalMeta,
  OwnerWorkspaceData,
  SyncedItem,
} from '../types.ts';
import { formatPaise, toPaise } from './billEngine.ts';

const VALID_ID_RE = /^[A-Za-z0-9_-]{1,128}$/;
const SIMPLE_EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;

export const FORBIDDEN_PASSWORD_KEYS = new Set<string>([
  'password',
  'passwordHash',
  'passwordSalt',
  'passwordResetToken',
  'recoveryKey',
  'recoveryKeyHash',
  'pinHash',
  'secret',
  'secretKey',
  'credential',
  'credentials',
  'credentialHash',
  'salt',
  'refreshToken',
  'accessToken',
  'idToken',
  'authToken',
  'apiKey',
  'privateKey',
  'clientSecret',
]);

function normalizeSecurityKey(rawKey: string): string {
  return rawKey.toLowerCase().replace(/[_-]/g, '');
}

const NORMALIZED_FORBIDDEN_PASSWORD_KEYS = new Set<string>(
  Array.from(FORBIDDEN_PASSWORD_KEYS, normalizeSecurityKey)
);

/**
 * Recursively inspects nested objects and arrays for forbidden credential keys.
 * Checks object property KEYS only (never rejects harmless business field values
 * that happen to mention words like "password").
 * Uses a WeakSet cycle guard so circular references fail safely instead of crashing.
 */
export function findForbiddenPasswordKey(
  value: unknown,
  path: string = '$',
  seen: WeakSet<object> = new WeakSet()
): string | null {
  if (value === null || typeof value !== 'object') {
    return null;
  }

  const obj = value as object;
  if (seen.has(obj)) {
    throw new Error(`Security validation error: circular reference detected at "${path}".`);
  }
  seen.add(obj);

  try {
    if (Array.isArray(value)) {
      for (let i = 0; i < value.length; i += 1) {
        const hit = findForbiddenPasswordKey(value[i], `${path}[${i}]`, seen);
        if (hit) return hit;
      }
      return null;
    }

    // Skip non-plain built-in value objects (e.g., Date, RegExp) unless they have enumerable custom keys
    if (obj instanceof Date || obj instanceof RegExp) {
      return null;
    }

    const record = value as Record<string, unknown>;
    for (const key of Object.keys(record)) {
      const normalized = normalizeSecurityKey(key);
      if (NORMALIZED_FORBIDDEN_PASSWORD_KEYS.has(normalized)) {
        return `${path}.${key}`;
      }
      const nested = findForbiddenPasswordKey(record[key], `${path}.${key}`, seen);
      if (nested) return nested;
    }
    return null;
  } finally {
    // Allow shared non-circular DAG references while still catching true ancestor cycles.
    seen.delete(obj);
  }
}

export function hasForbiddenPasswordKey(obj: Record<string, unknown>): string | null {
  return findForbiddenPasswordKey(obj, '$');
}

export function assertNoForbiddenOrCircularPayload(
  value: unknown,
  contextLabel: string = 'payload'
): void {
  const badKey = findForbiddenPasswordKey(value, '$');
  if (badKey) {
    throw new Error(
      `Security violation: forbidden credential field "${badKey}" is not allowed in ${contextLabel}.`
    );
  }
}

/**
 * Canonical strict Customer identity matcher across financial, collection,
 * advance, feed, and portal calculations.
 *
 * Rules:
 * 1. If `recordCustomerSyncUuid` is present (non-blank), it MUST match
 *    `customer.meta.syncUuid` exactly. Never fall back to numeric `customerId`
 *    when UUIDs disagree.
 * 2. Numeric `customerId` fallback is permitted ONLY for genuinely UUID-less
 *    legacy records AND (when `allCustomers` is provided) fails closed if more
 *    than one customer shares that numeric `customerId`.
 */
export function matchesCustomerIdentity(
  recordCustomerSyncUuid: string | null | undefined,
  recordCustomerId: number | null | undefined,
  customer: SyncedItem<Customer>,
  allCustomers?: ReadonlyArray<SyncedItem<Customer>>
): boolean {
  const recUuid = typeof recordCustomerSyncUuid === 'string' ? recordCustomerSyncUuid.trim() : '';
  const targetUuid = typeof customer.meta.syncUuid === 'string' ? customer.meta.syncUuid.trim() : '';

  if (recUuid.length > 0) {
    return targetUuid.length > 0 && recUuid === targetUuid;
  }

  // UUID-less legacy record fallback: require positive safe integer match and no ambiguity.
  if (
    recordCustomerId == null ||
    !Number.isSafeInteger(recordCustomerId) ||
    recordCustomerId <= 0 ||
    recordCustomerId !== customer.data.customerId
  ) {
    return false;
  }

  if (allCustomers && allCustomers.length > 0) {
    const distinctMatchingUuids = new Set<string>();
    for (const c of allCustomers) {
      if (c.data.customerId === recordCustomerId) {
        distinctMatchingUuids.add((c.meta.syncUuid || '').trim());
      }
    }
    if (distinctMatchingUuids.size > 1) {
      // Ambiguous numeric customerId across multiple distinct customer records -> fail closed.
      return false;
    }
  }

  return true;
}

export function isValidFirestoreId(raw: string | null | undefined): boolean {
  if (!raw) return false;
  return VALID_ID_RE.test(raw.trim());
}

export function isValidPortalEmail(raw: string | null | undefined): boolean {
  if (!raw) return false;
  return SIMPLE_EMAIL_RE.test(raw.trim());
}

/**
 * Resolves the authoritative Web Portal link status for a Customer record.
 * Server-side `customer_portal` doc presence is the source of truth for ACTIVE.
 * Deleted or inactive Customers never resolve as ACTIVE.
 */
export function resolveCustomerPortalLinkStatus(
  customer: SyncedItem<Customer>,
  portalSummaries: ReadonlyArray<CustomerPortalSummary>
): {
  status: CustomerPortalLinkStatus;
  summary: CustomerPortalSummary | null;
  meta: CustomerWebPortalMeta | null;
} {
  const code = customer.data.customerCode.trim().toUpperCase();
  const meta = customer.data.webPortal ?? null;

  // Match by explicit linkedUid first, then strictly by customerCode within the same dairy snapshot.
  const summaryByUid = meta?.linkedUid
    ? portalSummaries.find((p) => p.customerUid === meta.linkedUid) ?? null
    : null;
  const summaryByCode =
    portalSummaries.find((p) => p.customerCode.trim().toUpperCase() === code) ?? null;
  const summary = summaryByUid || summaryByCode;

  if (customer.meta.deleted || customer.data.isDeleted || customer.data.status !== 'ACTIVE') {
    return { status: summary || meta?.linkedUid ? 'SUSPENDED' : 'NOT_LINKED', summary, meta };
  }

  if (summary) {
    // Reject silent mismatch where linkedUid points to a different customerCode summary.
    if (meta?.linkedUid && summary.customerUid !== meta.linkedUid) {
      return { status: 'SUSPENDED', summary, meta };
    }
    return { status: 'ACTIVE', summary, meta };
  }

  if (meta?.status === 'SUSPENDED') {
    return { status: 'SUSPENDED', summary: null, meta };
  }
  if (meta?.status === 'INVITED') {
    return { status: 'INVITED', summary: null, meta };
  }
  // If metadata claimed ACTIVE but the server portal doc was removed, treat as SUSPENDED (revoked).
  if (meta?.status === 'ACTIVE' && meta.linkedUid) {
    return { status: 'SUSPENDED', summary: null, meta };
  }
  return { status: 'NOT_LINKED', summary: null, meta };
}

export interface ValidatePortalLinkInput {
  ownerUid: string;
  tenantDairyId: string;
  customer: SyncedItem<Customer>;
  targetCustomerUid: string;
  verifiedEmail?: string | null;
  explicitVerificationConfirmed: boolean;
  existingPortalSummaries: ReadonlyArray<CustomerPortalSummary>;
  allCustomers: ReadonlyArray<SyncedItem<Customer>>;
}

export function validateCustomerPortalLinkRequest(input: ValidatePortalLinkInput): void {
  if (!isValidFirestoreId(input.ownerUid) || !isValidFirestoreId(input.tenantDairyId)) {
    throw new Error('Invalid owner or dairy tenant identity.');
  }
  if (input.customer.meta.deleted || input.customer.data.isDeleted) {
    throw new Error('Cannot enable Web Portal access for a deleted producer.');
  }
  if (input.customer.data.status !== 'ACTIVE') {
    throw new Error('Only ACTIVE producers can be linked to the Customer Web Portal.');
  }
  if (!input.explicitVerificationConfirmed) {
    throw new Error(
      'Explicit identity verification is required. Never link accounts silently using mobile number alone.'
    );
  }
  const cleanUid = input.targetCustomerUid.trim();
  if (!isValidFirestoreId(cleanUid)) {
    throw new Error('Enter a valid Firebase Auth UID (alphanumeric, "_" or "-").');
  }
  if (cleanUid === input.ownerUid) {
    throw new Error('Cannot link a Customer portal account to the Dairy Owner UID.');
  }
  if (input.verifiedEmail && input.verifiedEmail.trim() && !isValidPortalEmail(input.verifiedEmail)) {
    throw new Error('Enter a valid email address for the linked Customer account.');
  }

  const targetCode = input.customer.data.customerCode.trim().toUpperCase();

  // Duplicate check 1: this customerCode is already linked to a different Auth UID.
  const sameCodeOtherUid = input.existingPortalSummaries.find(
    (p) =>
      p.customerCode.trim().toUpperCase() === targetCode &&
      p.customerUid !== cleanUid
  );
  if (sameCodeOtherUid) {
    throw new Error(
      `Producer ${targetCode} is already linked to Firebase UID "${sameCodeOtherUid.customerUid}". Revoke the existing link before assigning a new UID.`
    );
  }

  // Duplicate check 2: this Auth UID is already linked to a different customerCode in the same dairy.
  const sameUidOtherCode = input.existingPortalSummaries.find(
    (p) =>
      p.customerUid === cleanUid &&
      p.customerCode.trim().toUpperCase() !== targetCode
  );
  if (sameUidOtherCode) {
    throw new Error(
      `Firebase UID "${cleanUid}" is already linked to producer ${sameUidOtherCode.customerCode}. Each Auth UID can link to only one producer.`
    );
  }

  // Duplicate check 3: cross-check CUSTOMER metadata for duplicate UID assignment.
  const otherMeta = input.allCustomers.find(
    (c) =>
      c.meta.syncUuid !== input.customer.meta.syncUuid &&
      !c.meta.deleted &&
      !c.data.isDeleted &&
      c.data.webPortal?.linkedUid === cleanUid
  );
  if (otherMeta) {
    throw new Error(
      `Firebase UID "${cleanUid}" is already recorded on producer ${otherMeta.data.customerCode}.`
    );
  }
}

export function computeCustomerPortalMetrics(
  data: OwnerWorkspaceData,
  customer: SyncedItem<Customer>
): { totalMilkLiters: number; outstandingBalance: number; feedOutstanding: number } {
  const matches = (syncUuid: string | null | undefined, customerId: number | null | undefined) =>
    matchesCustomerIdentity(syncUuid, customerId, customer, data.customers);

  let liters = 0;
  for (const col of data.collections) {
    if (col.meta.deleted || col.data.isDeleted || col.data.isReversed) continue;
    if (!matches(col.data.customerSyncUuid, col.data.customerId)) continue;
    if (Number.isFinite(col.data.liters) && col.data.liters > 0) {
      liters += col.data.liters;
    }
  }

  let totalCreditPaise = 0;
  let totalDebitPaise = 0;
  for (const tx of data.ledgerTransactions) {
    if (tx.meta.deleted) continue;
    if (String(tx.data.status || '').toUpperCase() === 'REVERSED') continue;
    if (!matches(tx.data.customerSyncUuid, tx.data.customerId)) continue;
    totalCreditPaise += Math.max(0, toPaise(tx.data.creditAmount));
    totalDebitPaise += Math.max(0, toPaise(tx.data.debitAmount));
  }

  let feedDuePaise = 0;
  for (const ord of data.feedOrders) {
    if (ord.meta.deleted || ord.data.isDeleted) continue;
    const mode = String(ord.data.settlementMode || '').trim().toUpperCase();
    if (mode === 'CASH' || mode === 'CASH_PAID') continue;
    if (!matches(ord.data.customerSyncUuid, ord.data.customerId)) continue;
    feedDuePaise += Math.max(0, toPaise(ord.data.pendingDueAmount));
  }

  return {
    totalMilkLiters: Math.round(liters * 1000) / 1000,
    outstandingBalance: Number(formatPaise(totalCreditPaise - totalDebitPaise)),
    feedOutstanding: Number(formatPaise(feedDuePaise)),
  };
}

/**
 * Builds the exact 8-field Firestore payload allowed by
 * `firestore.rules` `isValidCustomerPortalSummaryDoc`.
 */
export function buildCustomerPortalSummaryDoc(params: {
  dairyId: string;
  customerUid: string;
  ownerUid: string;
  customerCode: string;
  totalMilkLiters: number;
  outstandingBalance: number;
  feedOutstanding: number;
  updatedAtValue: unknown;
}): Record<string, unknown> {
  return {
    dairyId: params.dairyId.trim(),
    customerUid: params.customerUid.trim(),
    ownerUid: params.ownerUid.trim(),
    customerCode: params.customerCode.trim().toUpperCase().slice(0, 40),
    totalMilkLiters: Math.max(0, Math.round(params.totalMilkLiters * 1000) / 1000),
    outstandingBalance: Number.isFinite(params.outstandingBalance) ? params.outstandingBalance : 0,
    feedOutstanding: Math.max(0, Number.isFinite(params.feedOutstanding) ? params.feedOutstanding : 0),
    updatedAt: params.updatedAtValue,
  };
}

/**
 * Strict fail-closed verification for Customer Portal login, session restore,
 * and live revocation listeners. Rejects missing/blank tenant or ownership fields.
 */
export function verifyCustomerPortalSessionAccess(
  exists: boolean,
  data: Record<string, unknown> | null | undefined,
  expectedDairyId: string,
  expectedUid: string
): boolean {
  if (!exists || !data) return false;
  const wantDairy = expectedDairyId.trim();
  const wantUid = expectedUid.trim();
  if (!wantDairy || !wantUid) return false;

  const docDairyId = typeof data.dairyId === 'string' ? data.dairyId.trim() : '';
  const docUid = typeof data.customerUid === 'string' ? data.customerUid.trim() : '';
  const docOwnerUid = typeof data.ownerUid === 'string' ? data.ownerUid.trim() : '';
  const docCustomerCode = typeof data.customerCode === 'string' ? data.customerCode.trim() : '';

  if (!docDairyId || docDairyId !== wantDairy) return false;
  if (!docUid || docUid !== wantUid) return false;
  if (!docOwnerUid || !docCustomerCode) return false;
  return true;
}

/**
 * Defense-in-depth filter ensuring Customer Portal never displays slips belonging
 * to another dairy tenant or another Customer UID.
 */
export function filterCustomerOwnedSlips(
  slips: ReadonlyArray<CustomerCloudSlip>,
  expectedDairyId: string,
  expectedCustomerUid: string
): CustomerCloudSlip[] {
  const wantDairy = expectedDairyId.trim();
  const wantUid = expectedCustomerUid.trim();
  if (!wantDairy || !wantUid) return [];
  return slips.filter(
    (s) =>
      s.dairyId.trim() === wantDairy &&
      typeof s.customerUid === 'string' &&
      s.customerUid.trim() === wantUid
  );
}

const SAFE_STORAGE_FILE_RE = /^[A-Za-z0-9][A-Za-z0-9._-]{0,127}\.pdf$/i;

export interface SlipPathValidationContext {
  expectedOwnerUid: string;
  expectedCustomerUid: string;
}

/**
 * Strictly validates a Customer PDF slip Firebase Storage path.
 * Enforces exact 4-segment layout: `customer_slips/{ownerUid}/{customerUid}/{fileName}.pdf`
 * Rejects URL protocols, queries, fragments, backslashes, null bytes, malformed `%` encodings,
 * encoded traversal (`%2e%2e`, `%2f`, `%5c`), dot-leading filenames, and cross-owner/customer paths.
 */
export function validateCustomerSlipStoragePath(
  storagePath: string,
  context: SlipPathValidationContext
): string {
  const ownerUid = (context.expectedOwnerUid || '').trim();
  const customerUid = (context.expectedCustomerUid || '').trim();
  if (!isValidFirestoreId(ownerUid) || !isValidFirestoreId(customerUid)) {
    throw new Error('Missing or invalid authenticated ownership context for slip download.');
  }

  if (typeof storagePath !== 'string' || !storagePath || storagePath.trim() !== storagePath) {
    throw new Error('Invalid slip storage path.');
  }
  if (
    storagePath.includes('\0') ||
    storagePath.includes('\\') ||
    storagePath.includes('?') ||
    storagePath.includes('#') ||
    storagePath.includes('://') ||
    /^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(storagePath)
  ) {
    throw new Error('Unsafe slip storage path rejected.');
  }

  // Reject any percent-encoded path tricks before and after decoding.
  if (storagePath.includes('%')) {
    let decoded: string;
    try {
      decoded = decodeURIComponent(storagePath);
    } catch {
      throw new Error('Malformed encoding in slip storage path.');
    }
    if (
      decoded !== storagePath ||
      decoded.includes('..') ||
      decoded.includes('/') !== storagePath.includes('/') ||
      decoded.includes('\\') ||
      decoded.includes('\0')
    ) {
      throw new Error('Encoded path traversal or unexpected encoding rejected.');
    }
    // Any remaining '%' in a storagePath segment is disallowed for strict predictability.
    throw new Error('Percent-encoded characters are not allowed in slip storage paths.');
  }

  if (storagePath.startsWith('/') || storagePath.endsWith('/') || storagePath.includes('//')) {
    throw new Error('Invalid slip storage path delimiters.');
  }

  const parts = storagePath.split('/');
  if (parts.length !== 4) {
    throw new Error('Slip storage path must match customer_slips/{ownerUid}/{customerUid}/{fileName}.pdf.');
  }

  const [prefix, pathOwnerUid, pathCustomerUid, fileName] = parts;
  if (prefix !== 'customer_slips') {
    throw new Error('Invalid slip storage root prefix.');
  }
  if (pathOwnerUid !== ownerUid || !isValidFirestoreId(pathOwnerUid)) {
    throw new Error('Slip owner path does not match authorized dairy owner.');
  }
  if (pathCustomerUid !== customerUid || !isValidFirestoreId(pathCustomerUid)) {
    throw new Error('Slip customer path does not match authorized customer account.');
  }
  if (!SAFE_STORAGE_FILE_RE.test(fileName) || fileName.includes('..') || fileName.startsWith('.')) {
    throw new Error('Invalid or unsafe PDF filename in slip storage path.');
  }

  return storagePath;
}

export interface PortalDocOwnershipCheck {
  exists: boolean;
  data: Record<string, unknown> | null;
  expectedDairyId: string;
  expectedOwnerUid: string;
  expectedCustomerUid: string;
  expectedCustomerCode: string;
}

/**
 * Ensures an existing `customer_portal/{uid}` document cannot be overwritten or
 * deleted if it belongs to another dairy, owner, UID, or customerCode.
 */
export function verifyPortalDocOwnershipForMutation(check: PortalDocOwnershipCheck): void {
  if (!check.exists || !check.data) return;
  const d = check.data;
  const docDairyId = typeof d.dairyId === 'string' ? d.dairyId.trim() : '';
  const docOwnerUid = typeof d.ownerUid === 'string' ? d.ownerUid.trim() : '';
  const docCustomerUid = typeof d.customerUid === 'string' ? d.customerUid.trim() : '';
  const docCustomerCode = typeof d.customerCode === 'string' ? d.customerCode.trim().toUpperCase() : '';

  const wantDairy = check.expectedDairyId.trim();
  const wantOwner = check.expectedOwnerUid.trim();
  const wantUid = check.expectedCustomerUid.trim();
  const wantCode = check.expectedCustomerCode.trim().toUpperCase();

  if (docDairyId !== wantDairy) {
    throw new Error('CONFLICT: Portal document belongs to a different dairy tenant.');
  }
  if (docOwnerUid !== wantOwner) {
    throw new Error('CONFLICT: Portal document belongs to a different dairy owner.');
  }
  if (docCustomerUid && docCustomerUid !== wantUid) {
    throw new Error('CONFLICT: Portal document customerUid does not match target Auth UID.');
  }
  if (docCustomerCode !== wantCode) {
    throw new Error(
      `CONFLICT: Firebase UID "${wantUid}" is already linked on the server to producer ${docCustomerCode || 'unknown'}.`
    );
  }
}

export interface PortalLinkTxAdapter {
  getPortalDoc(customerUid: string): Promise<{ exists: boolean; data: Record<string, unknown> | null }>;
  getCustomerSyncRecord(recordKey: string): Promise<{ exists: boolean; data: Record<string, unknown> | null }>;
  setPortalDoc(customerUid: string, data: Record<string, unknown>): void;
  updateCustomerSyncRecord(recordKey: string, data: Record<string, unknown>): void;
  setSyncOperation(operationId: string, data: Record<string, unknown>): void;
  setAuditHistory(auditUuid: string, data: Record<string, unknown>): void;
}

export interface ExecuteLinkCustomerPortalInput {
  tenantDairyId: string;
  ownerUid: string;
  actorName: string;
  customer: SyncedItem<Customer>;
  targetCustomerUid: string;
  verifiedEmail?: string | null;
  metrics: { totalMilkLiters: number; outstandingBalance: number; feedOutstanding: number };
  serverTimestamp: () => unknown;
  sha256Hex: (input: string) => Promise<string>;
  newOperationId: (entityType: string, localId: number, version: number) => string;
  newAuditUuid: () => string;
  sanitizeId: (raw: string) => string;
  actionDate: () => string;
  actionTime: () => string;
  nowMillis: () => number;
}

/**
 * Pure read-before-write atomic transaction body for Customer Portal linking.
 * Writes `customer_portal/{uid}`, `sync_records/CUSTOMER_{syncUuid}`, `sync_operations`,
 * and `audit_history` inside ONE single Firestore transaction so a failed link
 * never leaves an orphaned active portal document behind.
 */
export async function executeLinkCustomerPortalAtomic(
  tx: PortalLinkTxAdapter,
  input: ExecuteLinkCustomerPortalInput
): Promise<CustomerPortalSummary> {
  const cleanUid = input.targetCustomerUid.trim();
  const cleanEmail = input.verifiedEmail?.trim() || null;
  const syncUuid = (input.customer.meta.syncUuid || '').trim();
  const customerCode = input.customer.data.customerCode.trim().toUpperCase();
  if (!syncUuid || !isValidFirestoreId(cleanUid) || !isValidFirestoreId(input.ownerUid) || !isValidFirestoreId(input.tenantDairyId)) {
    throw new Error('Invalid customer, owner, or dairy identity for portal linking.');
  }

  const recordKey = input.sanitizeId(`CUSTOMER_${syncUuid}`);
  const now = input.nowMillis();
  const nextVer = input.customer.meta.recordVersion + 1;
  const webPortal: CustomerWebPortalMeta = {
    status: 'ACTIVE',
    linkedUid: cleanUid,
    invitedEmail: cleanEmail,
    invitedAtMillis: input.customer.data.webPortal?.invitedAtMillis ?? now,
    linkedAtMillis: now,
    suspendedAtMillis: null,
    statusReason: null,
    updatedAtMillis: now,
  };
  const updatedCustomer: Customer = {
    ...input.customer.data,
    webPortal,
    recordVersion: nextVer,
    updatedAt: now,
  };

  assertNoForbiddenOrCircularPayload(updatedCustomer, 'CUSTOMER portal link payload');
  const payloadJson = JSON.stringify(updatedCustomer);
  const checksumSha256 = await input.sha256Hex(payloadJson);

  // Phase 1: ALL reads before ANY writes.
  const [portalSnap, custSnap] = await Promise.all([
    tx.getPortalDoc(cleanUid),
    tx.getCustomerSyncRecord(recordKey),
  ]);

  // Phase 2: Fail-closed ownership & optimistic concurrency verification.
  verifyPortalDocOwnershipForMutation({
    exists: portalSnap.exists,
    data: portalSnap.data,
    expectedDairyId: input.tenantDairyId,
    expectedOwnerUid: input.ownerUid,
    expectedCustomerUid: cleanUid,
    expectedCustomerCode: customerCode,
  });

  if (!custSnap.exists || !custSnap.data) {
    throw new Error(
      `CONFLICT: CUSTOMER (${syncUuid}) no longer exists on the server. Refresh and try again.`
    );
  }
  if (custSnap.data.ownerUid && String(custSnap.data.ownerUid).trim() !== input.ownerUid.trim()) {
    throw new Error('CONFLICT: CUSTOMER record belongs to a different dairy owner.');
  }
  if (custSnap.data.tenantDairyId && String(custSnap.data.tenantDairyId).trim() !== input.tenantDairyId.trim()) {
    throw new Error('CONFLICT: CUSTOMER record belongs to a different dairy tenant.');
  }
  if (custSnap.data.deleted === true) {
    throw new Error('CONFLICT: Cannot link a deleted producer. Refresh and try again.');
  }
  const remoteVersion = Number(custSnap.data.recordVersion ?? 0);
  if (remoteVersion !== input.customer.meta.recordVersion) {
    throw new Error(
      `CONFLICT: CUSTOMER (${syncUuid}) was updated on another device (local v${input.customer.meta.recordVersion}, server v${remoteVersion}). Refresh and try again.`
    );
  }
  if (typeof custSnap.data.payloadJson === 'string') {
    let remotePayload: Record<string, unknown> | null = null;
    try {
      remotePayload = JSON.parse(custSnap.data.payloadJson) as Record<string, unknown>;
    } catch {
      throw new Error('CONFLICT: Remote CUSTOMER payload is unreadable. Refresh and try again.');
    }
    const remoteCode = String(remotePayload?.customerCode || '').trim().toUpperCase();
    if (remoteCode && remoteCode !== customerCode) {
      throw new Error('CONFLICT: Remote CUSTOMER code changed on server. Refresh and try again.');
    }
    if (remotePayload?.status && String(remotePayload.status).toUpperCase() !== 'ACTIVE') {
      throw new Error('CONFLICT: Producer is no longer ACTIVE on the server.');
    }
    if (remotePayload?.isDeleted === true) {
      throw new Error('CONFLICT: Producer was deleted on another device.');
    }
  }

  // Phase 3: Stage ALL writes atomically.
  const ts = input.serverTimestamp();
  const operationId = input.newOperationId('CUSTOMER', input.customer.data.customerId, nextVer);
  const financialProtected =
    input.customer.meta.financialProtected || custSnap.data.financialProtected === true;

  const portalPayload = buildCustomerPortalSummaryDoc({
    dairyId: input.tenantDairyId,
    customerUid: cleanUid,
    ownerUid: input.ownerUid,
    customerCode,
    totalMilkLiters: input.metrics.totalMilkLiters,
    outstandingBalance: input.metrics.outstandingBalance,
    feedOutstanding: input.metrics.feedOutstanding,
    updatedAtValue: ts,
  });

  tx.setPortalDoc(cleanUid, portalPayload);
  tx.updateCustomerSyncRecord(recordKey, {
    recordVersion: nextVer,
    deleted: false,
    financialProtected,
    checksumSha256,
    payloadJson,
    lastOperationId: operationId,
    clientUpdatedAtMillis: now,
    updatedAt: ts,
  });
  tx.setSyncOperation(operationId, {
    tenantDairyId: input.tenantDairyId,
    ownerUid: input.ownerUid,
    operationId,
    entityType: 'CUSTOMER',
    localRecordId: Math.max(0, Math.floor(input.customer.data.customerId)),
    syncUuid,
    operationType: 'UPDATE',
    recordVersion: nextVer,
    appliedAt: ts,
  });
  const auditUuid = input.sanitizeId(input.newAuditUuid());
  tx.setAuditHistory(auditUuid, {
    tenantDairyId: input.tenantDairyId,
    ownerUid: input.ownerUid,
    auditUuid,
    auditId: now % 2_000_000_000,
    moduleName: 'CUSTOMER',
    recordId: String(input.customer.data.customerId).slice(0, 64),
    actionType: 'PORTAL_LINK',
    actionDate: input.actionDate(),
    actionTime: input.actionTime(),
    performedBy: input.actorName.slice(0, 80) || 'Owner Web',
    diffSummary: `Linked ${customerCode} to verified Auth UID ${cleanUid}`.slice(0, 4000),
    syncedAt: ts,
  });

  return {
    dairyId: input.tenantDairyId,
    customerUid: cleanUid,
    ownerUid: input.ownerUid,
    customerCode,
    totalMilkLiters: input.metrics.totalMilkLiters,
    outstandingBalance: input.metrics.outstandingBalance,
    feedOutstanding: input.metrics.feedOutstanding,
    updatedAtMillis: now,
  };
}
