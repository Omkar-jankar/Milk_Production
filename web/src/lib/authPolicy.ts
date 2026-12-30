import type { AccountStatus } from '../types';
import { verifyCustomerPortalSessionAccess } from './customerPortalPolicy.ts';

export type AdminUidCheckResult =
  | { allowed: true }
  | { allowed: false; reason: 'ADMIN_UID_CONFIG_MISSING' | 'ADMIN_UID_MISMATCH' };

/**
 * Strictly enforces VITE_EXPECTED_ADMIN_UID as mandatory (fail closed).
 * Missing/blank configuration OR UID mismatch is always rejected.
 */
export function evaluateExpectedAdminUid(
  expectedUidRaw: string | null | undefined,
  actualUid: string | null | undefined
): AdminUidCheckResult {
  const expected = String(expectedUidRaw ?? '').trim();
  if (!expected) {
    return { allowed: false, reason: 'ADMIN_UID_CONFIG_MISSING' };
  }
  const actual = String(actualUid ?? '').trim();
  if (!actual || actual !== expected) {
    return { allowed: false, reason: 'ADMIN_UID_MISMATCH' };
  }
  return { allowed: true };
}

/**
 * Builds an update patch for `/owners/{ownerUid}` status changes that preserves
 * `passwordResetRequestedAt` and all other existing server fields.
 */
export function buildOwnerStatusUpdatePatch(
  existingDoc: Record<string, unknown>,
  nextStatus: AccountStatus,
  reason: string,
  serverTimestampValue: unknown
): { patch: Record<string, unknown>; nextSessionVersion: number } {
  const currentVersion = Math.max(1, Math.floor(Number(existingDoc.sessionVersion ?? 1)));
  const nextSessionVersion = nextStatus === 'ACTIVE' ? currentVersion : currentVersion + 1;
  const patch: Record<string, unknown> = {
    status: nextStatus,
    sessionVersion: nextSessionVersion,
    statusReason: reason.trim().slice(0, 300) || null,
    updatedAt: serverTimestampValue,
  };
  // Explicitly preserve passwordResetRequestedAt if present on the existing document.
  if ('passwordResetRequestedAt' in existingDoc) {
    patch.passwordResetRequestedAt = existingDoc.passwordResetRequestedAt;
  }
  return { patch, nextSessionVersion };
}

/**
 * Builds an update patch for `/owners/{ownerUid}` password reset notices.
 * Always bumps `sessionVersion` monotonically so existing sessions are invalidated.
 */
export function buildPasswordResetNoticePatch(
  existingDoc: Record<string, unknown>,
  serverTimestampValue: unknown
): { patch: Record<string, unknown>; nextSessionVersion: number } {
  const currentVersion = Math.max(1, Math.floor(Number(existingDoc.sessionVersion ?? 1)));
  const nextSessionVersion = currentVersion + 1;
  return {
    patch: {
      sessionVersion: nextSessionVersion,
      passwordResetRequestedAt: serverTimestampValue,
      updatedAt: serverTimestampValue,
    },
    nextSessionVersion,
  };
}

/**
 * Verifies restored/loaded Customer Portal document matches both Dairy ID and Auth UID
 * and contains non-empty ownership fields (fail closed).
 */
export function evaluateCustomerPortalAccess(
  exists: boolean,
  data: Record<string, unknown> | null | undefined,
  expectedDairyId: string,
  expectedUid: string
): boolean {
  return verifyCustomerPortalSessionAccess(exists, data, expectedDairyId, expectedUid);
}

export class OwnerRegistrationPartialFailureError extends Error {
  readonly code = 'OWNER_FIRESTORE_ROLLBACK_UNAVAILABLE_SPARK';
  readonly authUid: string;
  readonly authEmail: string;

  constructor(authUid: string, authEmail: string, causeMessage: string) {
    super(
      `Owner Firebase Auth account (${authEmail}, UID: ${authUid}) was created, but Firestore provisioning failed (${causeMessage}). ` +
        `Automatic Auth rollback/deletion is not possible from client-side code on the Firebase Spark Free Plan. ` +
        `Please remove or reconcile UID ${authUid} manually in Firebase Console → Authentication before retrying.`
    );
    this.name = 'OwnerRegistrationPartialFailureError';
    this.authUid = authUid;
    this.authEmail = authEmail;
  }
}

export function buildOwnerRegistrationPartialFailureError(
  authUid: string,
  authEmail: string,
  cause: unknown
): OwnerRegistrationPartialFailureError {
  const msg = cause instanceof Error ? cause.message : String(cause || 'Firestore batch failed');
  return new OwnerRegistrationPartialFailureError(authUid, authEmail, msg);
}

export interface LiveOwnerAccessInput {
  activeOwnerUid: string;
  expectedDairyId: string;
  expectedSessionVersion: number;
  nowMillis: number;
  ownerDoc?: { exists: boolean; data: Record<string, unknown> | null } | null;
  accessDoc?: { exists: boolean; data: Record<string, unknown> | null } | null;
  sessionDoc?: { exists: boolean; data: Record<string, unknown> | null } | null;
}

export type LiveOwnerAccessResult =
  | { active: true }
  | { active: false; reason: string };

/**
 * Evaluates live Owner profile, tenant access metadata, and current session doc.
 * Used both on session restore and inside real-time revocation monitoring.
 */
export function evaluateLiveOwnerAccess(input: LiveOwnerAccessInput): LiveOwnerAccessResult {
  const expectedVer = Math.max(1, Math.floor(Number(input.expectedSessionVersion || 1)));

  if (input.ownerDoc !== undefined && input.ownerDoc !== null) {
    if (!input.ownerDoc.exists || !input.ownerDoc.data) {
      return { active: false, reason: 'Owner account record no longer exists. You have been signed out.' };
    }
    const od = input.ownerDoc.data;
    if (String(od.ownerUid || input.activeOwnerUid) !== input.activeOwnerUid) {
      return { active: false, reason: 'Owner identity mismatch detected. You have been signed out.' };
    }
    if (String(od.tenantDairyId || '') !== input.expectedDairyId) {
      return { active: false, reason: 'Tenant assignment changed. Please sign in again.' };
    }
    const status = String(od.status || 'INACTIVE').toUpperCase();
    if (status !== 'ACTIVE') {
      return { active: false, reason: `Your Owner account is ${status}. Access has been revoked.` };
    }
    const liveVer = Math.max(1, Math.floor(Number(od.sessionVersion ?? 1)));
    if (liveVer > expectedVer) {
      return {
        active: false,
        reason: 'Your session was invalidated due to a security or password reset update. Please sign in again.',
      };
    }
  }

  if (input.accessDoc !== undefined && input.accessDoc !== null) {
    if (!input.accessDoc.exists || !input.accessDoc.data) {
      return { active: false, reason: 'Dairy tenant access record is missing. You have been signed out.' };
    }
    const ad = input.accessDoc.data;
    if (
      String(ad.ownerUid || '') !== input.activeOwnerUid ||
      String(ad.tenantDairyId || '') !== input.expectedDairyId
    ) {
      return { active: false, reason: 'Dairy tenant access ownership changed. Please sign in again.' };
    }
    const accessStatus = String(ad.status || 'INACTIVE').toUpperCase();
    if (accessStatus !== 'ACTIVE') {
      return { active: false, reason: `Dairy access is ${accessStatus}. You have been signed out.` };
    }
  }

  if (input.sessionDoc !== undefined && input.sessionDoc !== null) {
    if (!input.sessionDoc.exists || !input.sessionDoc.data) {
      return { active: false, reason: 'Your active Web session record was removed. Please sign in again.' };
    }
    const sd = input.sessionDoc.data;
    if (sd.isRevoked === true) {
      const reason = typeof sd.revokedReason === 'string' && sd.revokedReason.trim()
        ? sd.revokedReason.trim()
        : 'Session revoked.';
      return { active: false, reason: `Your session was revoked (${reason}). Please sign in again.` };
    }
    const sessVer = Math.max(1, Math.floor(Number(sd.sessionVersion ?? 1)));
    if (sessVer < expectedVer) {
      return { active: false, reason: 'Your session version is outdated. Please sign in again.' };
    }
    const expiresAt = Number(sd.expiresAtMillis ?? 0);
    if (expiresAt > 0 && input.nowMillis > expiresAt) {
      return { active: false, reason: 'Your Web session has expired. Please sign in again.' };
    }
  }

  return { active: true };
}
