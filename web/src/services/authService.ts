import {
  createUserWithEmailAndPassword,
  signInWithEmailAndPassword,
  signOut,
  type User,
} from 'firebase/auth';
import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  limit,
  onSnapshot,
  orderBy,
  query,
  runTransaction,
  serverTimestamp,
  setDoc,
  startAfter,
  type DocumentData,
  type QueryConstraint,
  type QueryDocumentSnapshot,
  type Unsubscribe,
  updateDoc,
  where,
  writeBatch,
} from 'firebase/firestore';
import {
  getExpectedAdminUid,
  getFirebaseBundle,
  STORAGE_DISABLED_MESSAGE,
  withOwnerProvisionerAuth,
} from '../lib/firebase';
import {
  describeBrowserDevice,
  getOrCreateBrowserDeviceId,
  isValidDownloadUrl,
  newOperationId,
  newUuid,
  ownerDirectoryKey,
  sanitizeId,
  sha256Hex,
  syntheticOwnerAuthEmail,
} from '../lib/crypto';
import { nowTimeHms, todayIsoDate } from '../lib/format';
import {
  buildOwnerRegistrationPartialFailureError,
  buildOwnerStatusUpdatePatch,
  buildPasswordResetNoticePatch,
  evaluateCustomerPortalAccess,
  evaluateExpectedAdminUid,
  evaluateLiveOwnerAccess,
} from '../lib/authPolicy';
import {
  assertNoForbiddenOrCircularPayload,
  computeCustomerPortalMetrics,
  executeLinkCustomerPortalAtomic,
  filterCustomerOwnedSlips,
  validateCustomerPortalLinkRequest,
  validateCustomerSlipStoragePath,
  verifyPortalDocOwnershipForMutation,
  type SlipPathValidationContext,
} from '../lib/customerPortalPolicy';
import {
  appSubscriptionRegistry,
  buildCustomerGuardScopeKey,
  buildOwnerGuardScopeKey,
  FIRESTORE_QUERY_LIMITS,
  formatFirestoreErrorMessage,
  isQuotaExceededError,
  trimPeekPage,
  validatePageSize,
} from '../lib/quotaPolicy';
import { type PaginatedResult, type TenantWriteContext } from './syncService';
import type {
  AccountStatus,
  AdminIdentity,
  AuthSessionState,
  CloudDevice,
  CloudOwnerProfile,
  CloudSession,
  Customer,
  CustomerCloudSlip,
  CustomerPortalSummary,
  CustomerWebPortalMeta,
  OwnerWorkspaceData,
  SyncedItem,
} from '../types';

const SESSION_TTL_MS = 7 * 24 * 60 * 60 * 1000;
const ACTIVE_OWNER_SESSION_KEY = 'dairysphere_web_owner_session_id';

export function getSavedOwnerSessionId(): string | null {
  try {
    return window.sessionStorage.getItem(ACTIVE_OWNER_SESSION_KEY);
  } catch {
    return null;
  }
}

function saveOwnerSessionId(sessionId: string | null): void {
  try {
    if (sessionId) {
      window.sessionStorage.setItem(ACTIVE_OWNER_SESSION_KEY, sessionId);
    } else {
      window.sessionStorage.removeItem(ACTIVE_OWNER_SESSION_KEY);
    }
  } catch {
    // ignore storage failures
  }
}

export async function verifyCurrentAdmin(user: User): Promise<AdminIdentity | null> {
  const uidCheck = evaluateExpectedAdminUid(getExpectedAdminUid(), user.uid);
  if (!uidCheck.allowed) return null;

  const token = await user.getIdTokenResult(true);
  if (token.claims.admin !== true || token.claims.role !== 'ADMIN') return null;

  const { db } = await getFirebaseBundle();
  const snap = await getDoc(doc(db, 'admins', user.uid));
  if (!snap.exists()) return null;
  const d = snap.data();
  if (d.role !== 'ADMIN' || d.status !== 'ACTIVE' || d.active !== true) return null;
  if (d.uid !== user.uid) return null;
  if (d.adminCode !== 'ADM-001') return null;

  return {
    uid: user.uid,
    email: String(d.email || user.email || ''),
    adminName: String(d.adminName || d.displayName || 'Global Admin'),
    mobileNumber: String(d.mobileNumber || ''),
    adminCode: String(d.adminCode),
  };
}

export async function signInAdmin(email: string, password: string): Promise<AuthSessionState> {
  const trimmedEmail = email.trim();
  if (!trimmedEmail || !password) {
    throw new Error('Please enter both Admin email and password.');
  }
  const expectedAdminUid = getExpectedAdminUid();
  if (!expectedAdminUid) {
    throw new Error(
      'Web Admin login is disabled because VITE_EXPECTED_ADMIN_UID is not configured. Set VITE_EXPECTED_ADMIN_UID in the Web environment before signing in as Global Admin.'
    );
  }
  const { auth } = await getFirebaseBundle();
  const cred = await signInWithEmailAndPassword(auth, trimmedEmail, password);
  const uidCheck = evaluateExpectedAdminUid(expectedAdminUid, cred.user.uid);
  if (!uidCheck.allowed) {
    await signOut(auth);
    throw new Error(
      uidCheck.reason === 'ADMIN_UID_CONFIG_MISSING'
        ? 'Web Admin login is disabled because VITE_EXPECTED_ADMIN_UID is not configured.'
        : 'This Firebase account does not match the configured Global Admin UID (VITE_EXPECTED_ADMIN_UID).'
    );
  }
  const admin = await verifyCurrentAdmin(cred.user);
  if (!admin) {
    await signOut(auth);
    throw new Error(
      'This account does not have active Global Admin privileges (admin custom claim & /admins/{uid} record required).'
    );
  }
  saveOwnerSessionId(null);
  return { role: 'ADMIN', admin };
}

function mapOwnerProfileDoc(uid: string, d: Record<string, unknown>): CloudOwnerProfile {
  return {
    ownerUid: String(d.ownerUid || uid),
    ownerCode: String(d.ownerCode || ''),
    tenantDairyId: String(d.tenantDairyId || ''),
    authEmail: String(d.authEmail || ''),
    ownerName: String(d.ownerName || ''),
    mobileNumber: String(d.mobileNumber || ''),
    alternateMobile: (d.alternateMobile as string | undefined) || undefined,
    email: (d.email as string | undefined) || undefined,
    fullAddress: String(d.fullAddress || ''),
    village: String(d.village || ''),
    taluka: String(d.taluka || ''),
    district: String(d.district || ''),
    state: String(d.state || ''),
    registrationDate: String(d.registrationDate || ''),
    status: (d.status as AccountStatus) || 'INACTIVE',
    sessionVersion: Number(d.sessionVersion || 1),
    dairyName: String(d.dairyName || ''),
    dairyCode: (d.dairyCode as string | undefined) || undefined,
    dairyContactNumber: String(d.dairyContactNumber || ''),
    planType: String(d.planType || ''),
    validFrom: String(d.validFrom || ''),
    validTill: (d.validTill as string | undefined) || undefined,
    paymentStatus: String(d.paymentStatus || ''),
    statusReason: (d.statusReason as string | undefined) || undefined,
  };
}

export async function verifyCurrentOwner(user: User): Promise<CloudOwnerProfile | null> {
  const { db } = await getFirebaseBundle();
  const ownerSnap = await getDoc(doc(db, 'owners', user.uid));
  if (!ownerSnap.exists()) return null;
  const profile = mapOwnerProfileDoc(user.uid, ownerSnap.data() as Record<string, unknown>);
  if (profile.status !== 'ACTIVE' || !profile.tenantDairyId) return null;

  const accessSnap = await getDoc(doc(db, 'dairies', profile.tenantDairyId, 'meta', 'access'));
  if (!accessSnap.exists()) return null;
  const access = accessSnap.data();
  if (
    access.ownerUid !== user.uid ||
    access.tenantDairyId !== profile.tenantDairyId ||
    access.status !== 'ACTIVE'
  ) {
    return null;
  }
  return profile;
}

/**
 * Verifies a restored Owner Web session record against the live Firestore doc.
 * Rejects revoked, deleted, expired, or outdated sessionVersion entries.
 */
export async function verifyCurrentOwnerSession(
  owner: CloudOwnerProfile,
  sessionId: string
): Promise<{ active: true } | { active: false; reason: string }> {
  const { db } = await getFirebaseBundle();
  const safeSessionId = sanitizeId(sessionId);
  const sessSnap = await getDoc(doc(db, 'dairies', owner.tenantDairyId, 'sessions', safeSessionId));
  return evaluateLiveOwnerAccess({
    activeOwnerUid: owner.ownerUid,
    expectedDairyId: owner.tenantDairyId,
    expectedSessionVersion: Math.max(1, owner.sessionVersion),
    nowMillis: Date.now(),
    sessionDoc: {
      exists: sessSnap.exists(),
      data: sessSnap.exists() ? (sessSnap.data() as Record<string, unknown>) : null,
    },
  });
}

/**
 * Real-time monitor for Owner status, tenant access metadata, and current session revocation.
 * Calls `onRevoked` immediately on any suspension, tenant reassignment, sessionVersion bump,
 * explicit session revocation, expiration, or permission-denied listener error.
 */
export async function subscribeOwnerSessionGuard(
  owner: CloudOwnerProfile,
  sessionId: string | undefined,
  onRevoked: (reason: string) => void
): Promise<Unsubscribe> {
  const { db } = await getFirebaseBundle();
  const unsubs: Unsubscribe[] = [];
  let fired = false;

  const triggerRevoked = (reason: string) => {
    if (fired) return;
    fired = true;
    onRevoked(reason);
  };

  const evaluate = (params: {
    ownerDoc?: { exists: boolean; data: Record<string, unknown> | null } | null;
    accessDoc?: { exists: boolean; data: Record<string, unknown> | null } | null;
    sessionDoc?: { exists: boolean; data: Record<string, unknown> | null } | null;
  }) => {
    const result = evaluateLiveOwnerAccess({
      activeOwnerUid: owner.ownerUid,
      expectedDairyId: owner.tenantDairyId,
      expectedSessionVersion: Math.max(1, owner.sessionVersion),
      nowMillis: Date.now(),
      ...params,
    });
    if (!result.active) {
      triggerRevoked(result.reason);
    }
  };

  const scopeKey = buildOwnerGuardScopeKey(owner.tenantDairyId, owner.ownerUid, sessionId);
  appSubscriptionRegistry.clearQuotaBlocked(scopeKey);

  const handleListenerError = (scope: string, err: unknown) => {
    if (isQuotaExceededError(err)) {
      appSubscriptionRegistry.markQuotaBlocked(scopeKey);
      return;
    }
    const code = (err as { code?: string } | null)?.code || '';
    if (code === 'permission-denied' || code === 'unauthenticated') {
      triggerRevoked(`Access revoked (${scope}). Please sign in again.`);
    }
  };

  unsubs.push(
    onSnapshot(
      doc(db, 'owners', owner.ownerUid),
      (snap) => {
        evaluate({
          ownerDoc: {
            exists: snap.exists(),
            data: snap.exists() ? (snap.data() as Record<string, unknown>) : null,
          },
        });
      },
      (err) => handleListenerError('owner profile', err)
    )
  );

  unsubs.push(
    onSnapshot(
      doc(db, 'dairies', owner.tenantDairyId, 'meta', 'access'),
      (snap) => {
        evaluate({
          accessDoc: {
            exists: snap.exists(),
            data: snap.exists() ? (snap.data() as Record<string, unknown>) : null,
          },
        });
      },
      (err) => handleListenerError('tenant access', err)
    )
  );

  if (sessionId) {
    unsubs.push(
      onSnapshot(
        doc(db, 'dairies', owner.tenantDairyId, 'sessions', sanitizeId(sessionId)),
        (snap) => {
          evaluate({
            sessionDoc: {
              exists: snap.exists(),
              data: snap.exists() ? (snap.data() as Record<string, unknown>) : null,
            },
          });
        },
        (err) => handleListenerError('active session', err)
      )
    );
  }

  return appSubscriptionRegistry.register(scopeKey, () => {
    fired = true;
    for (const u of unsubs) {
      try {
        u();
      } catch {
        // ignore unsubscribe error
      }
    }
  });
}

export async function registerOwnerDeviceAndSession(
  owner: CloudOwnerProfile
): Promise<{ deviceId: string; sessionId: string }> {
  const { db } = await getFirebaseBundle();
  const deviceId = getOrCreateBrowserDeviceId();
  const info = describeBrowserDevice();
  const now = Date.now();

  const deviceRef = doc(db, 'dairies', owner.tenantDairyId, 'devices', deviceId);
  const existingDevice = await getDoc(deviceRef);
  if (!existingDevice.exists()) {
    await setDoc(deviceRef, {
      deviceId,
      ownerUid: owner.ownerUid,
      tenantDairyId: owner.tenantDairyId,
      deviceName: info.name,
      deviceModel: info.model,
      osVersion: info.os,
      isTrusted: false,
      firstSeenAtMillis: now,
      lastSeenAtMillis: now,
      loginCount: 1,
      updatedAt: serverTimestamp(),
    });
  } else {
    const prevCount = Number(existingDevice.data().loginCount || 0);
    await updateDoc(deviceRef, {
      deviceName: info.name,
      deviceModel: info.model,
      osVersion: info.os,
      lastSeenAtMillis: now,
      loginCount: prevCount + 1,
      updatedAt: serverTimestamp(),
    });
  }

  const sessionId = sanitizeId(newUuid('SESS_WEB'));
  await setDoc(doc(db, 'dairies', owner.tenantDairyId, 'sessions', sessionId), {
    sessionId,
    ownerUid: owner.ownerUid,
    tenantDairyId: owner.tenantDairyId,
    deviceId,
    deviceName: info.name,
    sessionVersion: Math.max(1, owner.sessionVersion),
    createdAtMillis: now,
    lastActiveAtMillis: now,
    expiresAtMillis: now + SESSION_TTL_MS,
    isRevoked: false,
    updatedAt: serverTimestamp(),
  });
  saveOwnerSessionId(sessionId);
  return { deviceId, sessionId };
}

export async function signInOwner(identifier: string, password: string): Promise<AuthSessionState> {
  const rawId = identifier.trim();
  if (!rawId || !password) {
    throw new Error('Please enter Owner Code / Mobile Number and password.');
  }
  const { auth, db } = await getFirebaseBundle();
  const keyHash = await ownerDirectoryKey(rawId);
  const dirSnap = await getDoc(doc(db, 'owner_login_directory', keyHash));
  if (!dirSnap.exists()) {
    throw new Error(
      'Owner account not found in cloud directory. Verify the Owner Code or 10-digit mobile number, or ask the Global Admin to register it.'
    );
  }
  const authEmail = String(dirSnap.data().authEmail || '').trim();
  if (!authEmail) {
    throw new Error('Owner directory entry is incomplete. Please contact the Global Admin.');
  }

  const cred = await signInWithEmailAndPassword(auth, authEmail, password);
  const owner = await verifyCurrentOwner(cred.user);
  if (!owner) {
    await signOut(auth);
    throw new Error('Owner account is inactive, suspended, or missing dairy access metadata.');
  }

  const { deviceId, sessionId } = await registerOwnerDeviceAndSession(owner);
  return {
    role: 'OWNER',
    owner,
    ownerDeviceId: deviceId,
    ownerSessionId: sessionId,
  };
}

export async function heartbeatOwnerSession(tenantDairyId: string, sessionId: string): Promise<void> {
  const { db } = await getFirebaseBundle();
  const info = describeBrowserDevice();
  const now = Date.now();
  await updateDoc(doc(db, 'dairies', tenantDairyId, 'sessions', sanitizeId(sessionId)), {
    deviceName: info.name,
    lastActiveAtMillis: now,
    expiresAtMillis: now + SESSION_TTL_MS,
    updatedAt: serverTimestamp(),
  });
}

export async function revokeOwnerSession(
  tenantDairyId: string,
  sessionId: string,
  reason = 'Revoked from Web Portal'
): Promise<void> {
  const { db } = await getFirebaseBundle();
  await updateDoc(doc(db, 'dairies', tenantDairyId, 'sessions', sanitizeId(sessionId)), {
    isRevoked: true,
    revokedAtMillis: Date.now(),
    revokedReason: reason.slice(0, 160),
    updatedAt: serverTimestamp(),
  });
}

export async function signInCustomer(
  email: string,
  password: string,
  dairyId: string
): Promise<AuthSessionState> {
  const trimmedEmail = email.trim();
  const trimmedDairyId = sanitizeId(dairyId.trim());
  if (!trimmedEmail || !password || !dairyId.trim()) {
    throw new Error('Please enter Dairy ID, Customer Email, and password.');
  }
  const { auth, db } = await getFirebaseBundle();
  const cred = await signInWithEmailAndPassword(auth, trimmedEmail, password);
  const portalSnap = await getDoc(doc(db, 'dairies', trimmedDairyId, 'customer_portal', cred.user.uid));
  const portalData = portalSnap.exists() ? (portalSnap.data() as Record<string, unknown>) : null;
  if (!evaluateCustomerPortalAccess(portalSnap.exists(), portalData, trimmedDairyId, cred.user.uid)) {
    await signOut(auth);
    throw new Error(
      'No active cloud Customer Portal profile found for this Dairy ID and account. Note: Android offline Room-only customer logins are not yet linked to Firebase Auth.'
    );
  }
  saveOwnerSessionId(null);
  return {
    role: 'CUSTOMER',
    customerUid: cred.user.uid,
    customerEmail: cred.user.email || trimmedEmail,
  };
}

/**
 * Real-time Customer Portal membership guard.
 * Forces immediate sign-out if the Owner revokes/deletes `customer_portal/{customerUid}`
 * or if Firestore denies access due to session/tenant mismatch.
 */
export async function subscribeCustomerPortalGuard(
  dairyId: string,
  customerUid: string,
  onRevoked: (reason: string) => void
): Promise<Unsubscribe> {
  const { db } = await getFirebaseBundle();
  const safeDairyId = sanitizeId(dairyId.trim());
  let fired = false;
  const trigger = (reason: string) => {
    if (fired) return;
    fired = true;
    onRevoked(reason);
  };
  const scopeKey = buildCustomerGuardScopeKey(safeDairyId, customerUid);
  appSubscriptionRegistry.clearQuotaBlocked(scopeKey);
  const rawUnsub = onSnapshot(
    doc(db, 'dairies', safeDairyId, 'customer_portal', customerUid),
    (snap) => {
      const ok = evaluateCustomerPortalAccess(
        snap.exists(),
        snap.exists() ? (snap.data() as Record<string, unknown>) : null,
        safeDairyId,
        customerUid
      );
      if (!ok) {
        trigger('Your Customer Web Portal access was revoked or suspended by the dairy owner.');
      }
    },
    (err) => {
      if (isQuotaExceededError(err)) {
        appSubscriptionRegistry.markQuotaBlocked(scopeKey);
        return;
      }
      const code = (err as { code?: string } | null)?.code || '';
      if (code === 'permission-denied' || code === 'unauthenticated') {
        trigger('Your Customer Web Portal session is no longer authorized. Please sign in again.');
      }
    }
  );
  return appSubscriptionRegistry.register(scopeKey, () => {
    fired = true;
    rawUnsub();
  });
}

/**
 * Links an existing Customer to a verified Firebase Auth UID using ONLY existing
 * firestore.rules-compliant paths (`customer_portal/{customerUid}` + optional
 * password-free `webPortal` metadata inside the Customer's `CUSTOMER` sync_record).
 */
export async function linkCustomerPortalAccount(params: {
  ctx: TenantWriteContext;
  data: OwnerWorkspaceData;
  customer: SyncedItem<Customer>;
  targetCustomerUid: string;
  verifiedEmail?: string;
  explicitVerificationConfirmed: boolean;
}): Promise<CustomerPortalSummary> {
  validateCustomerPortalLinkRequest({
    ownerUid: params.ctx.ownerUid,
    tenantDairyId: params.ctx.tenantDairyId,
    customer: params.customer,
    targetCustomerUid: params.targetCustomerUid,
    verifiedEmail: params.verifiedEmail,
    explicitVerificationConfirmed: params.explicitVerificationConfirmed,
    existingPortalSummaries: params.data.customerPortalSummaries,
    allCustomers: params.data.customers,
  });

  const cleanUid = params.targetCustomerUid.trim();
  const metrics = computeCustomerPortalMetrics(params.data, params.customer);
  const { db } = await getFirebaseBundle();

  // Single Firestore transaction covering customer_portal/{uid}, CUSTOMER sync_record,
  // sync_operation, and audit_history so a failed link never leaves an orphaned portal doc.
  return await runTransaction(db, async (tx) =>
    executeLinkCustomerPortalAtomic(
      {
        async getPortalDoc(customerUid) {
          const snap = await tx.get(
            doc(db, 'dairies', params.ctx.tenantDairyId, 'customer_portal', customerUid)
          );
          return {
            exists: snap.exists(),
            data: snap.exists() ? (snap.data() as Record<string, unknown>) : null,
          };
        },
        async getCustomerSyncRecord(recordKey) {
          const snap = await tx.get(
            doc(db, 'dairies', params.ctx.tenantDairyId, 'sync_records', recordKey)
          );
          return {
            exists: snap.exists(),
            data: snap.exists() ? (snap.data() as Record<string, unknown>) : null,
          };
        },
        setPortalDoc(customerUid, payload) {
          tx.set(doc(db, 'dairies', params.ctx.tenantDairyId, 'customer_portal', customerUid), payload);
        },
        updateCustomerSyncRecord(recordKey, payload) {
          tx.update(doc(db, 'dairies', params.ctx.tenantDairyId, 'sync_records', recordKey), payload);
        },
        setSyncOperation(operationId, payload) {
          tx.set(doc(db, 'dairies', params.ctx.tenantDairyId, 'sync_operations', operationId), payload);
        },
        setAuditHistory(auditUuid, payload) {
          tx.set(doc(db, 'dairies', params.ctx.tenantDairyId, 'audit_history', auditUuid), payload);
        },
      },
      {
        tenantDairyId: params.ctx.tenantDairyId,
        ownerUid: params.ctx.ownerUid,
        actorName: params.ctx.actorName,
        customer: params.customer,
        targetCustomerUid: cleanUid,
        verifiedEmail: params.verifiedEmail,
        metrics,
        serverTimestamp,
        sha256Hex,
        newOperationId,
        newAuditUuid: () => newUuid('AUD'),
        sanitizeId,
        actionDate: todayIsoDate,
        actionTime: nowTimeHms,
        nowMillis: () => Date.now(),
      }
    )
  );
}

export async function refreshCustomerPortalSummary(params: {
  ctx: TenantWriteContext;
  data: OwnerWorkspaceData;
  customer: SyncedItem<Customer>;
  customerUid: string;
}): Promise<CustomerPortalSummary> {
  const cleanUid = params.customerUid.trim();
  const metrics = computeCustomerPortalMetrics(params.data, params.customer);
  const { db } = await getFirebaseBundle();
  const portalRef = doc(db, 'dairies', params.ctx.tenantDairyId, 'customer_portal', cleanUid);

  await runTransaction(db, async (tx) => {
    const existingSnap = await tx.get(portalRef);
    if (!existingSnap.exists()) {
      throw new Error('Customer portal summary does not exist. Link the customer account first.');
    }
    verifyPortalDocOwnershipForMutation({
      exists: true,
      data: existingSnap.data() as Record<string, unknown>,
      expectedDairyId: params.ctx.tenantDairyId,
      expectedOwnerUid: params.ctx.ownerUid,
      expectedCustomerUid: cleanUid,
      expectedCustomerCode: params.customer.data.customerCode,
    });
    tx.update(portalRef, {
      totalMilkLiters: metrics.totalMilkLiters,
      outstandingBalance: metrics.outstandingBalance,
      feedOutstanding: metrics.feedOutstanding,
      updatedAt: serverTimestamp(),
    });
  });

  return {
    dairyId: params.ctx.tenantDairyId,
    customerUid: cleanUid,
    ownerUid: params.ctx.ownerUid,
    customerCode: params.customer.data.customerCode,
    totalMilkLiters: metrics.totalMilkLiters,
    outstandingBalance: metrics.outstandingBalance,
    feedOutstanding: metrics.feedOutstanding,
    updatedAtMillis: Date.now(),
  };
}

/**
 * Suspends/revokes a Customer's Web Portal access immediately server-side by verifying
 * ownership and atomically deleting `/dairies/{dairyId}/customer_portal/{customerUid}`
 * alongside updating `CUSTOMER` metadata (`webPortal.status = SUSPENDED`).
 * If only the `CUSTOMER` record version conflicts, still revokes the verified portal doc
 * immediately (fail-closed) and asks the Owner to refresh `Customers`.
 */
export async function suspendCustomerPortalAccess(params: {
  ctx: TenantWriteContext;
  customer: SyncedItem<Customer>;
  customerUid?: string | null;
  reason?: string;
}): Promise<void> {
  const { db } = await getFirebaseBundle();
  const cleanUid =
    params.customerUid?.trim() || params.customer.data.webPortal?.linkedUid?.trim() || '';
  const recordKey = sanitizeId(`CUSTOMER_${params.customer.meta.syncUuid}`);
  const custRef = doc(db, 'dairies', params.ctx.tenantDairyId, 'sync_records', recordKey);
  const portalRef = cleanUid
    ? doc(db, 'dairies', params.ctx.tenantDairyId, 'customer_portal', cleanUid)
    : null;

  const now = Date.now();
  const nextVer = params.customer.meta.recordVersion + 1;
  const webPortal: CustomerWebPortalMeta = {
    status: 'SUSPENDED',
    linkedUid: cleanUid || null,
    invitedEmail: params.customer.data.webPortal?.invitedEmail ?? null,
    invitedAtMillis: params.customer.data.webPortal?.invitedAtMillis ?? null,
    linkedAtMillis: params.customer.data.webPortal?.linkedAtMillis ?? null,
    suspendedAtMillis: now,
    statusReason: params.reason?.trim().slice(0, 200) || 'Revoked by Owner from Web Portal',
    updatedAtMillis: now,
  };
  const updatedCustomer: Customer = {
    ...params.customer.data,
    webPortal,
    recordVersion: nextVer,
    updatedAt: now,
  };
  assertNoForbiddenOrCircularPayload(updatedCustomer, 'CUSTOMER portal suspend payload');
  const payloadJson = JSON.stringify(updatedCustomer);
  const checksumSha256 = await sha256Hex(payloadJson);

  let portalVerifiedToExist = false;
  let customerVersionConflictOnly = false;

  try {
    await runTransaction(db, async (tx) => {
      const [portalSnap, custSnap] = await Promise.all([
        portalRef ? tx.get(portalRef) : Promise.resolve(null),
        tx.get(custRef),
      ]);

      if (portalSnap && portalSnap.exists()) {
        verifyPortalDocOwnershipForMutation({
          exists: true,
          data: portalSnap.data() as Record<string, unknown>,
          expectedDairyId: params.ctx.tenantDairyId,
          expectedOwnerUid: params.ctx.ownerUid,
          expectedCustomerUid: cleanUid,
          expectedCustomerCode: params.customer.data.customerCode,
        });
        portalVerifiedToExist = true;
      }

      if (!custSnap.exists()) {
        customerVersionConflictOnly = portalVerifiedToExist;
        throw new Error(
          `CONFLICT: CUSTOMER (${params.customer.meta.syncUuid}) no longer exists on the server. Refresh and try again.`
        );
      }
      const cData = custSnap.data() as Record<string, unknown>;
      if (cData.ownerUid && String(cData.ownerUid).trim() !== params.ctx.ownerUid.trim()) {
        throw new Error('CONFLICT: CUSTOMER record belongs to a different dairy owner.');
      }
      const remoteVersion = Number(cData.recordVersion ?? 0);
      if (remoteVersion !== params.customer.meta.recordVersion) {
        customerVersionConflictOnly = portalVerifiedToExist;
        throw new Error(
          `CONFLICT: CUSTOMER (${params.customer.meta.syncUuid}) was updated on another device (local v${params.customer.meta.recordVersion}, server v${remoteVersion}). Refresh and try again.`
        );
      }

      const ts = serverTimestamp();
      const opId = newOperationId('CUSTOMER', params.customer.data.customerId, nextVer);
      const audId = sanitizeId(newUuid('AUD'));
      const financialProtected =
        params.customer.meta.financialProtected || cData.financialProtected === true;

      if (portalRef && portalSnap?.exists()) {
        tx.delete(portalRef);
      }
      tx.update(custRef, {
        recordVersion: nextVer,
        deleted: Boolean(cData.deleted ?? params.customer.meta.deleted),
        financialProtected,
        checksumSha256,
        payloadJson,
        lastOperationId: opId,
        clientUpdatedAtMillis: now,
        updatedAt: ts,
      });
      tx.set(doc(db, 'dairies', params.ctx.tenantDairyId, 'sync_operations', opId), {
        tenantDairyId: params.ctx.tenantDairyId,
        ownerUid: params.ctx.ownerUid,
        operationId: opId,
        entityType: 'CUSTOMER',
        localRecordId: Math.max(0, Math.floor(params.customer.data.customerId)),
        syncUuid: params.customer.meta.syncUuid,
        operationType: 'UPDATE',
        recordVersion: nextVer,
        appliedAt: ts,
      });
      tx.set(doc(db, 'dairies', params.ctx.tenantDairyId, 'audit_history', audId), {
        tenantDairyId: params.ctx.tenantDairyId,
        ownerUid: params.ctx.ownerUid,
        auditUuid: audId,
        auditId: now % 2_000_000_000,
        moduleName: 'CUSTOMER',
        recordId: String(params.customer.data.customerId).slice(0, 64),
        actionType: 'PORTAL_SUSPEND',
        actionDate: todayIsoDate(),
        actionTime: nowTimeHms(),
        performedBy: params.ctx.actorName.slice(0, 80) || 'Owner Web',
        diffSummary:
          `Suspended Web Portal access for ${params.customer.data.customerCode}${cleanUid ? ` (${cleanUid})` : ''}`.slice(
            0,
            4000
          ),
        syncedAt: ts,
      });
    });
  } catch (err) {
    if (customerVersionConflictOnly && portalRef) {
      // Fail-closed: still revoke the ownership-verified portal document immediately
      // even when the Customer metadata version needs a refresh.
      let revokedInFallback = false;
      try {
        await runTransaction(db, async (tx) => {
          const snap = await tx.get(portalRef);
          if (!snap.exists()) {
            revokedInFallback = true;
            return;
          }
          verifyPortalDocOwnershipForMutation({
            exists: true,
            data: snap.data() as Record<string, unknown>,
            expectedDairyId: params.ctx.tenantDairyId,
            expectedOwnerUid: params.ctx.ownerUid,
            expectedCustomerUid: cleanUid,
            expectedCustomerCode: params.customer.data.customerCode,
          });
          tx.delete(portalRef);
        });
        revokedInFallback = true;
      } catch {
        // surface original error below because fallback revocation did not succeed
      }
      if (revokedInFallback) {
        throw new Error(
          'Customer portal access was revoked immediately, but the local Customer record was outdated. Please refresh Customers to sync metadata.'
        );
      }
    }
    throw err;
  }
}

export async function fetchCustomerPortal(
  dairyId: string,
  customerUid: string
): Promise<CustomerPortalSummary | null> {
  const { db } = await getFirebaseBundle();
  const safeDairyId = sanitizeId(dairyId);
  const snap = await getDoc(doc(db, 'dairies', safeDairyId, 'customer_portal', customerUid));
  const raw = snap.exists() ? (snap.data() as Record<string, unknown>) : null;
  if (!evaluateCustomerPortalAccess(snap.exists(), raw, safeDairyId, customerUid) || !raw) {
    return null;
  }
  return {
    dairyId: String(raw.dairyId),
    customerUid: String(raw.customerUid),
    ownerUid: String(raw.ownerUid),
    customerCode: String(raw.customerCode),
    totalMilkLiters: Number(raw.totalMilkLiters || 0),
    outstandingBalance: Number(raw.outstandingBalance || 0),
    feedOutstanding: Number(raw.feedOutstanding || 0),
    updatedAtMillis: (raw.updatedAt as { toMillis?: () => number } | undefined)?.toMillis?.() ?? 0,
  };
}

export async function fetchCustomerSlipsPage(
  dairyId: string,
  customerUid: string,
  options?: {
    pageSize?: number;
    cursor?: QueryDocumentSnapshot<DocumentData> | null;
  }
): Promise<PaginatedResult<CustomerCloudSlip>> {
  const { db } = await getFirebaseBundle();
  const safeDairyId = sanitizeId(dairyId);
  const pageSize = validatePageSize(
    options?.pageSize,
    FIRESTORE_QUERY_LIMITS.CUSTOMER_SLIPS_PAGE_SIZE
  );
  const constraints: QueryConstraint[] = [where('customerUid', '==', customerUid)];
  if (options?.cursor) constraints.push(startAfter(options.cursor));
  constraints.push(limit(pageSize + 1));

  try {
    const snap = await getDocs(
      query(collection(db, 'dairies', safeDairyId, 'customer_slips'), ...constraints)
    );
    const { page, hasMore } = trimPeekPage(snap.docs, pageSize);
    const rows: CustomerCloudSlip[] = page.map((docSnap) => {
      const d = docSnap.data();
      return {
        slipId: String(d.slipId || docSnap.id),
        dairyId: String(d.dairyId || ''),
        ownerId: Number(d.ownerId || 0),
        ownerUid: String(d.ownerUid || ''),
        customerId: Number(d.customerId || 0),
        customerCode: String(d.customerCode || ''),
        customerName: String(d.customerName || ''),
        customerUid: (d.customerUid as string | null) ?? null,
        milkType: (d.milkType as CustomerCloudSlip['milkType']) || 'COW',
        slipType: String(d.slipType || ''),
        session: String(d.session || 'ALL'),
        collectionDate: (d.collectionDate as string | null) ?? null,
        periodStartDate: (d.periodStartDate as string | null) ?? null,
        periodEndDate: (d.periodEndDate as string | null) ?? null,
        fileName: String(d.fileName || ''),
        storagePath: String(d.storagePath || ''),
        checksumSha256: String(d.checksumSha256 || ''),
        fileSizeBytes: Number(d.fileSizeBytes || 0),
        recordVersion: Number(d.recordVersion || 1),
        syncStatus: String(d.syncStatus || 'SYNCED'),
      };
    });
    const owned = filterCustomerOwnedSlips(rows, safeDairyId, customerUid);
    owned.sort((a, b) =>
      (b.periodEndDate || b.collectionDate || '').localeCompare(a.periodEndDate || a.collectionDate || '')
    );
    return {
      items: owned,
      hasMore,
      cursor: page.length > 0 ? page[page.length - 1] : null,
    };
  } catch (err) {
    throw new Error(formatFirestoreErrorMessage(err, 'loading customer slips'));
  }
}

export async function fetchCustomerSlips(
  dairyId: string,
  customerUid: string
): Promise<CustomerCloudSlip[]> {
  const res = await fetchCustomerSlipsPage(dairyId, customerUid, {
    pageSize: FIRESTORE_QUERY_LIMITS.CUSTOMER_SLIPS_PAGE_SIZE,
  });
  return res.items;
}

export async function getSafeSlipDownloadUrl(
  storagePath: string,
  context: SlipPathValidationContext
): Promise<string> {
  const safePath = validateCustomerSlipStoragePath(storagePath, context);
  const { storage, storageEnabled } = await getFirebaseBundle();
  if (!storageEnabled || !storage) {
    throw new Error(STORAGE_DISABLED_MESSAGE);
  }
  const { getDownloadURL, ref: storageRef } = await import('firebase/storage');
  const url = await getDownloadURL(storageRef(storage, safePath));
  if (!isValidDownloadUrl(url)) {
    throw new Error('Received an unsafe download URL.');
  }
  return url;
}

export async function fetchHelplineNumber(): Promise<string | null> {
  const { db } = await getFirebaseBundle();
  const snap = await getDoc(doc(db, 'app_config', 'helpline'));
  if (!snap.exists()) return null;
  const num = String(snap.data().helplineNumber || '').trim();
  return /^[6-9][0-9]{9}$/.test(num) ? num : null;
}

export async function saveHelplineByAdmin(
  admin: AdminIdentity,
  helplineNumber: string
): Promise<void> {
  const cleaned = helplineNumber.replace(/\D/g, '');
  if (!/^[6-9][0-9]{9}$/.test(cleaned)) {
    throw new Error('Helpline number must be a valid 10-digit Indian mobile number starting with 6–9.');
  }
  const { db } = await getFirebaseBundle();
  await setDoc(doc(db, 'app_config', 'helpline'), {
    helplineNumber: cleaned,
    updatedByUid: admin.uid,
    updatedByAdminCode: admin.adminCode.slice(0, 40) || 'ADM-001',
    updatedAt: serverTimestamp(),
  });
}

export async function deleteHelplineByAdmin(): Promise<void> {
  const { db } = await getFirebaseBundle();
  await deleteDoc(doc(db, 'app_config', 'helpline'));
}

export async function listOwnersByAdminPage(options?: {
  pageSize?: number;
  cursor?: QueryDocumentSnapshot<DocumentData> | null;
}): Promise<PaginatedResult<CloudOwnerProfile>> {
  const { db } = await getFirebaseBundle();
  const pageSize = validatePageSize(
    options?.pageSize,
    FIRESTORE_QUERY_LIMITS.OWNERS_ADMIN_PAGE_SIZE
  );
  const constraints: QueryConstraint[] = [orderBy('registrationDate', 'desc')];
  if (options?.cursor) constraints.push(startAfter(options.cursor));
  constraints.push(limit(pageSize + 1));

  try {
    const snap = await getDocs(query(collection(db, 'owners'), ...constraints));
    const { page, hasMore } = trimPeekPage(snap.docs, pageSize);
    const items = page.map((docSnap) =>
      mapOwnerProfileDoc(docSnap.id, docSnap.data() as Record<string, unknown>)
    );
    return {
      items,
      hasMore,
      cursor: page.length > 0 ? page[page.length - 1] : null,
    };
  } catch (err) {
    throw new Error(formatFirestoreErrorMessage(err, 'loading owners directory'));
  }
}

export async function listOwnersByAdmin(): Promise<CloudOwnerProfile[]> {
  const res = await listOwnersByAdminPage({
    pageSize: FIRESTORE_QUERY_LIMITS.OWNERS_ADMIN_PAGE_SIZE,
  });
  return res.items;
}

export async function listTenantDevicesAndSessionsPage(
  tenantDairyId: string,
  options?: {
    pageSize?: number;
    devicesCursor?: QueryDocumentSnapshot<DocumentData> | null;
    sessionsCursor?: QueryDocumentSnapshot<DocumentData> | null;
    loadDevices?: boolean;
    loadSessions?: boolean;
  }
): Promise<{
  devices: CloudDevice[];
  devicesHasMore: boolean;
  devicesCursor: QueryDocumentSnapshot<DocumentData> | null;
  sessions: CloudSession[];
  sessionsHasMore: boolean;
  sessionsCursor: QueryDocumentSnapshot<DocumentData> | null;
}> {
  const { db } = await getFirebaseBundle();
  const devPageSize = validatePageSize(options?.pageSize, FIRESTORE_QUERY_LIMITS.DEVICES_PAGE_SIZE);
  const sessPageSize = validatePageSize(
    options?.pageSize,
    FIRESTORE_QUERY_LIMITS.SESSIONS_PAGE_SIZE
  );
  const shouldLoadDevices = options?.loadDevices !== false;
  const shouldLoadSessions = options?.loadSessions !== false;

  const devConstraints: QueryConstraint[] = [orderBy('lastSeenAtMillis', 'desc')];
  if (options?.devicesCursor) devConstraints.push(startAfter(options.devicesCursor));
  devConstraints.push(limit(devPageSize + 1));

  const sessConstraints: QueryConstraint[] = [orderBy('lastActiveAtMillis', 'desc')];
  if (options?.sessionsCursor) sessConstraints.push(startAfter(options.sessionsCursor));
  sessConstraints.push(limit(sessPageSize + 1));

  try {
    const [devSnap, sessSnap] = await Promise.all([
      shouldLoadDevices
        ? getDocs(query(collection(db, 'dairies', tenantDairyId, 'devices'), ...devConstraints))
        : Promise.resolve(null),
      shouldLoadSessions
        ? getDocs(query(collection(db, 'dairies', tenantDairyId, 'sessions'), ...sessConstraints))
        : Promise.resolve(null),
    ]);

    const devTrim = devSnap ? trimPeekPage(devSnap.docs, devPageSize) : { page: [], hasMore: false };
    const sessTrim = sessSnap
      ? trimPeekPage(sessSnap.docs, sessPageSize)
      : { page: [], hasMore: false };

    const devices: CloudDevice[] = devTrim.page.map((docSnap) => {
      const d = docSnap.data();
      return {
        deviceId: String(d.deviceId || docSnap.id),
        ownerUid: String(d.ownerUid || ''),
        tenantDairyId,
        deviceName: String(d.deviceName || ''),
        deviceModel: String(d.deviceModel || ''),
        osVersion: String(d.osVersion || ''),
        isTrusted: Boolean(d.isTrusted),
        firstSeenAtMillis: Number(d.firstSeenAtMillis || 0),
        lastSeenAtMillis: Number(d.lastSeenAtMillis || 0),
        loginCount: Number(d.loginCount || 1),
      };
    });
    const sessions: CloudSession[] = sessTrim.page.map((docSnap) => {
      const d = docSnap.data();
      return {
        sessionId: String(d.sessionId || docSnap.id),
        ownerUid: String(d.ownerUid || ''),
        tenantDairyId,
        deviceId: String(d.deviceId || ''),
        deviceName: String(d.deviceName || ''),
        sessionVersion: Number(d.sessionVersion || 1),
        createdAtMillis: Number(d.createdAtMillis || 0),
        lastActiveAtMillis: Number(d.lastActiveAtMillis || 0),
        expiresAtMillis: Number(d.expiresAtMillis || 0),
        isRevoked: Boolean(d.isRevoked),
        revokedAtMillis: d.revokedAtMillis ?? undefined,
        revokedReason: d.revokedReason ?? undefined,
      };
    });
    return {
      devices,
      devicesHasMore: devTrim.hasMore,
      devicesCursor: devTrim.page.length > 0 ? devTrim.page[devTrim.page.length - 1] : null,
      sessions,
      sessionsHasMore: sessTrim.hasMore,
      sessionsCursor: sessTrim.page.length > 0 ? sessTrim.page[sessTrim.page.length - 1] : null,
    };
  } catch (err) {
    throw new Error(formatFirestoreErrorMessage(err, 'loading devices and sessions'));
  }
}

export async function listTenantDevicesAndSessions(
  tenantDairyId: string
): Promise<{ devices: CloudDevice[]; sessions: CloudSession[] }> {
  const res = await listTenantDevicesAndSessionsPage(tenantDairyId);
  return { devices: res.devices, sessions: res.sessions };
}

export interface NewOwnerRegistrationInput {
  ownerCode: string;
  ownerName: string;
  mobileNumber: string;
  dairyName: string;
  dairyContactNumber: string;
  village: string;
  taluka: string;
  district: string;
  state: string;
  fullAddress: string;
  email?: string;
  planType: string;
  validTill?: string;
  initialPassword: string;
}

/**
 * Creates a new Owner account using a secondary named FirebaseApp so the Global Admin stays logged in.
 * Writes strictly rule-compliant docs to /owners/{uid}, /dairies/{tenantDairyId}/meta/access,
 * and /owner_login_directory/{keyHash} (both ownerCode & mobileNumber keys).
 */
export async function registerOwnerByAdmin(
  input: NewOwnerRegistrationInput
): Promise<CloudOwnerProfile> {
  const ownerCode = input.ownerCode.trim().toUpperCase();
  const mobile = input.mobileNumber.replace(/\D/g, '').slice(-10);
  if (!ownerCode || !input.ownerName.trim() || !input.dairyName.trim()) {
    throw new Error('Owner Code, Owner Name, and Dairy Name are required.');
  }
  if (!/^[0-9]{10}$/.test(mobile)) {
    throw new Error('Enter a valid 10-digit mobile number.');
  }
  if (input.initialPassword.length < 8) {
    throw new Error('Initial password must be at least 8 characters.');
  }

  const authEmail = syntheticOwnerAuthEmail(ownerCode);
  const tenantDairyId = sanitizeId(`dairy_${ownerCode.toLowerCase()}_${Date.now().toString(36)}`);
  const { db } = await getFirebaseBundle();

  // Check directory uniqueness first
  const [codeHash, mobileHash] = await Promise.all([
    ownerDirectoryKey(ownerCode),
    ownerDirectoryKey(mobile),
  ]);
  const [existingCode, existingMobile] = await Promise.all([
    getDoc(doc(db, 'owner_login_directory', codeHash)),
    getDoc(doc(db, 'owner_login_directory', mobileHash)),
  ]);
  if (existingCode.exists()) {
    throw new Error(`Owner Code ${ownerCode} is already registered.`);
  }
  if (existingMobile.exists()) {
    throw new Error(`Mobile number ${mobile} is already registered.`);
  }

  const ownerUid = await withOwnerProvisionerAuth(async (provisionerAuth) => {
    const cred = await createUserWithEmailAndPassword(provisionerAuth, authEmail, input.initialPassword);
    return cred.user.uid;
  });

  const regDate = todayIsoDate();
  const profile: Record<string, unknown> = {
    ownerUid,
    ownerCode: ownerCode.slice(0, 40),
    tenantDairyId,
    authEmail,
    ownerName: input.ownerName.trim().slice(0, 120),
    mobileNumber: mobile,
    fullAddress: input.fullAddress.trim().slice(0, 400),
    village: input.village.trim().slice(0, 100),
    taluka: input.taluka.trim().slice(0, 100),
    district: input.district.trim().slice(0, 100),
    state: input.state.trim().slice(0, 100),
    registrationDate: regDate,
    status: 'ACTIVE',
    sessionVersion: 1,
    dairyName: input.dairyName.trim().slice(0, 160),
    dairyContactNumber: (input.dairyContactNumber.replace(/\D/g, '').slice(-10) || mobile).slice(0, 20),
    planType: input.planType.trim().slice(0, 40) || 'FREE',
    validFrom: regDate,
    paymentStatus: 'PAID',
    updatedAt: serverTimestamp(),
  };
  if (input.email?.trim()) profile.email = input.email.trim().slice(0, 160);
  if (input.validTill?.trim()) profile.validTill = input.validTill.trim().slice(0, 30);

  const batch = writeBatch(db);
  batch.set(doc(db, 'owners', ownerUid), profile);
  batch.set(doc(db, 'dairies', tenantDairyId, 'meta', 'access'), {
    ownerUid,
    ownerCode: ownerCode.slice(0, 40),
    tenantDairyId,
    status: 'ACTIVE',
    updatedAt: serverTimestamp(),
  });
  batch.set(doc(db, 'owner_login_directory', codeHash), {
    authEmail,
    updatedAt: serverTimestamp(),
  });
  if (mobileHash !== codeHash) {
    batch.set(doc(db, 'owner_login_directory', mobileHash), {
      authEmail,
      updatedAt: serverTimestamp(),
    });
  }
  try {
    await batch.commit();
  } catch (err) {
    throw buildOwnerRegistrationPartialFailureError(ownerUid, authEmail, err);
  }

  return mapOwnerProfileDoc(ownerUid, profile);
}

export async function updateOwnerStatusByAdmin(
  owner: CloudOwnerProfile,
  nextStatus: AccountStatus,
  reason: string
): Promise<CloudOwnerProfile> {
  const { db } = await getFirebaseBundle();
  const ownerRef = doc(db, 'owners', owner.ownerUid);
  const accessRef = doc(db, 'dairies', owner.tenantDairyId, 'meta', 'access');

  const updatedDoc = await runTransaction(db, async (tx) => {
    const [ownerSnap, accessSnap] = await Promise.all([tx.get(ownerRef), tx.get(accessRef)]);
    if (!ownerSnap.exists()) {
      throw new Error(`Owner profile /owners/${owner.ownerUid} does not exist.`);
    }
    const existingOwner = ownerSnap.data() as Record<string, unknown>;
    const { patch, nextSessionVersion } = buildOwnerStatusUpdatePatch(
      existingOwner,
      nextStatus,
      reason,
      serverTimestamp()
    );
    tx.update(ownerRef, patch);

    if (accessSnap.exists()) {
      tx.update(accessRef, {
        status: nextStatus,
        updatedAt: serverTimestamp(),
      });
    } else {
      tx.set(accessRef, {
        ownerUid: String(existingOwner.ownerUid || owner.ownerUid),
        ownerCode: String(existingOwner.ownerCode || owner.ownerCode),
        tenantDairyId: String(existingOwner.tenantDairyId || owner.tenantDairyId),
        status: nextStatus,
        updatedAt: serverTimestamp(),
      });
    }

    return {
      ...existingOwner,
      status: nextStatus,
      sessionVersion: nextSessionVersion,
      statusReason: patch.statusReason,
    };
  });

  return mapOwnerProfileDoc(owner.ownerUid, updatedDoc);
}

export async function recordAdminPasswordResetNotice(
  owner: CloudOwnerProfile
): Promise<CloudOwnerProfile> {
  const { db } = await getFirebaseBundle();
  const ownerRef = doc(db, 'owners', owner.ownerUid);

  const updatedDoc = await runTransaction(db, async (tx) => {
    const ownerSnap = await tx.get(ownerRef);
    if (!ownerSnap.exists()) {
      throw new Error(`Owner profile /owners/${owner.ownerUid} does not exist.`);
    }
    const existingOwner = ownerSnap.data() as Record<string, unknown>;
    const { patch, nextSessionVersion } = buildPasswordResetNoticePatch(
      existingOwner,
      serverTimestamp()
    );
    tx.update(ownerRef, patch);
    return {
      ...existingOwner,
      sessionVersion: nextSessionVersion,
    };
  });

  return mapOwnerProfileDoc(owner.ownerUid, updatedDoc);
}

export async function signOutWeb(session: AuthSessionState | null): Promise<void> {
  // Always close all active Firestore listeners BEFORE signing out so no post-logout
  // permission-denied errors or lingering listeners remain.
  appSubscriptionRegistry.unsubscribeAll();
  if (session?.role === 'OWNER' && session.owner?.tenantDairyId && session.ownerSessionId) {
    try {
      await revokeOwnerSession(session.owner.tenantDairyId, session.ownerSessionId, 'User logged out');
    } catch {
      // do not block logout if offline
    }
  }
  saveOwnerSessionId(null);
  const { auth } = await getFirebaseBundle();
  await signOut(auth);
}
