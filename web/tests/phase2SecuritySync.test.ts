import assert from 'node:assert/strict';
import test from 'node:test';
import {
  OwnerRegistrationPartialFailureError,
  buildOwnerRegistrationPartialFailureError,
  buildOwnerStatusUpdatePatch,
  buildPasswordResetNoticePatch,
  evaluateCustomerPortalAccess,
  evaluateExpectedAdminUid,
  evaluateLiveOwnerAccess,
} from '../src/lib/authPolicy.ts';
import {
  executeAtomicSyncPlan,
  type AtomicCommitDeps,
  type AtomicTxAdapter,
} from '../src/lib/atomicSyncRunner.ts';
import {
  generateCollisionSafeCode,
  generateCollisionSafeNumericId,
} from '../src/lib/idGenerator.ts';
import type { SyncRecordMeta } from '../src/types.ts';

function createInMemoryTx(initialRecords: Map<string, Record<string, unknown>>) {
  const staged = new Map<string, Record<string, unknown>>();
  const operations: Record<string, unknown>[] = [];
  const audits: Record<string, unknown>[] = [];

  const adapter: AtomicTxAdapter = {
    async getSyncRecord(recordKey) {
      const existing = initialRecords.get(recordKey);
      return existing ? { exists: true, data: { ...existing } } : { exists: false, data: null };
    },
    setSyncRecord(recordKey, data) {
      staged.set(recordKey, { ...data });
    },
    updateSyncRecord(recordKey, data) {
      const existing = initialRecords.get(recordKey) || {};
      staged.set(recordKey, { ...existing, ...data });
    },
    setSyncOperation(_operationId, data) {
      operations.push({ ...data });
    },
    setAuditHistory(_auditUuid, data) {
      audits.push({ ...data });
    },
  };

  return { adapter, staged, operations, audits };
}

function makeDeps(nowMillis = 1_767_000_000_000): AtomicCommitDeps {
  return {
    serverTimestamp: () => 'SERVER_TS',
    sha256Hex: async (input) => `hash_${input.length}`,
    newOperationId: (entityType, localId, version) => `OP_${entityType}_${localId}_v${version}`,
    newAuditUuid: () => 'AUD_TEST_001',
    sanitizeId: (raw) => raw.replace(/[^A-Za-z0-9_-]/g, '_'),
    actionDate: () => '2026-12-29',
    actionTime: () => '10:00:00',
    nowMillis: () => nowMillis,
  };
}

function makeMeta(
  entityType: SyncRecordMeta['entityType'],
  syncUuid: string,
  localRecordId: number,
  recordVersion: number,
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
    checksumSha256: 'hash_10',
    lastOperationId: `OP_${entityType}_${localRecordId}_v${recordVersion}`,
    updatedAtMillis: 1_767_000_000_000,
    ...overrides,
  };
}

test('Optimistic concurrency rejects stale single-record UPDATE (Android/multi-tab overwrite protection)', async () => {
  const store = new Map<string, Record<string, unknown>>([
    [
      'CUSTOMER_CUST-1',
      {
        recordVersion: 3,
        financialProtected: true,
        payloadJson: JSON.stringify({ customerName: 'Android Updated' }),
      },
    ],
  ]);
  const tx = createInMemoryTx(store);

  await assert.rejects(
    () =>
      executeAtomicSyncPlan(
        tx.adapter,
        { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
        [
          {
            entityType: 'CUSTOMER',
            localRecordId: 101,
            syncUuid: 'CUST-1',
            operationType: 'UPDATE',
            payload: { customerName: 'Stale Web Edit' },
            recordVersion: 3,
            existingMeta: makeMeta('CUSTOMER', 'CUST-1', 101, 2),
          },
        ],
        undefined,
        makeDeps()
      ),
    /CONFLICT: CUSTOMER \(CUST-1\) was updated on another device \(local v2, server v3\)/
  );
  assert.equal(tx.staged.size, 0);
  assert.equal(tx.operations.length, 0);
});

test('Optimistic concurrency rejects CREATE collision when server document already exists', async () => {
  const store = new Map<string, Record<string, unknown>>([
    ['MILK_COLLECTION_MC-DUP', { recordVersion: 1, payloadJson: '{}' }],
  ]);
  const tx = createInMemoryTx(store);

  await assert.rejects(
    () =>
      executeAtomicSyncPlan(
        tx.adapter,
        { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
        [
          {
            entityType: 'MILK_COLLECTION',
            localRecordId: 500,
            syncUuid: 'MC-DUP',
            operationType: 'CREATE',
            payload: { liters: 10 },
            recordVersion: 1,
          },
        ],
        undefined,
        makeDeps()
      ),
    /CONFLICT: MILK_COLLECTION \(MC-DUP\) already exists on the server/
  );
  assert.equal(tx.staged.size, 0);
});

test('Optimistic concurrency rejects UPDATE when document was deleted/missing on server and preserves sticky financialProtected', async () => {
  const emptyTx = createInMemoryTx(new Map());
  await assert.rejects(
    () =>
      executeAtomicSyncPlan(
        emptyTx.adapter,
        { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
        [
          {
            entityType: 'CUSTOMER',
            localRecordId: 102,
            syncUuid: 'CUST-MISSING',
            operationType: 'UPDATE',
            payload: { customerName: 'Ghost' },
            recordVersion: 2,
            existingMeta: makeMeta('CUSTOMER', 'CUST-MISSING', 102, 1),
          },
        ],
        undefined,
        makeDeps()
      ),
    /no longer exists on the server/
  );

  const matchingStore = new Map<string, Record<string, unknown>>([
    ['CUSTOMER_CUST-OK', { recordVersion: 4, financialProtected: true }],
  ]);
  const okTx = createInMemoryTx(matchingStore);
  const committed = await executeAtomicSyncPlan(
    okTx.adapter,
    { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
    [
      {
        entityType: 'CUSTOMER',
        localRecordId: 103,
        syncUuid: 'CUST-OK',
        operationType: 'UPDATE',
        payload: { customerName: 'Fresh Edit' },
        recordVersion: 5,
        financialProtected: false,
        existingMeta: makeMeta('CUSTOMER', 'CUST-OK', 103, 4, { financialProtected: false }),
      },
    ],
    {
      moduleName: 'CUSTOMER',
      recordId: '103',
      actionType: 'UPDATE',
      diffSummary: 'Updated name',
    },
    makeDeps()
  );

  assert.equal(committed.length, 1);
  assert.equal(committed[0].recordVersion, 5);
  assert.equal(committed[0].financialProtected, true);
  assert.equal(okTx.staged.get('CUSTOMER_CUST-OK')?.financialProtected, true);
  assert.equal(okTx.operations.length, 1);
  assert.equal(okTx.audits.length, 1);
  assert.ok(Number.isSafeInteger(okTx.audits[0].auditId));
  assert.ok((okTx.audits[0].auditId as number) >= 1_000_000);
});

test('Collision-safe numeric IDs and business codes stay unique, safe, and namespaced from Android', () => {
  const fixedNow = 1_767_000_000_000;
  const numericIds = new Set<number>();
  for (let i = 0; i < 200; i += 1) {
    const id = generateCollisionSafeNumericId(fixedNow);
    assert.ok(Number.isSafeInteger(id));
    assert.ok(id > 0);
    numericIds.add(id);
  }
  assert.equal(numericIds.size, 200);

  const codes = new Set<string>();
  for (let i = 0; i < 100; i += 1) {
    const code = generateCollisionSafeCode('fs', fixedNow);
    assert.match(code, /^FS-W[0-9A-Z]{5}[0-9A-Z]{4}$/);
    codes.add(code);
  }
  assert.equal(codes.size, 100);
});

test('VITE_EXPECTED_ADMIN_UID is mandatory and fails closed when missing or mismatched', () => {
  assert.deepEqual(evaluateExpectedAdminUid('', 'admin_uid_1'), {
    allowed: false,
    reason: 'ADMIN_UID_CONFIG_MISSING',
  });
  assert.deepEqual(evaluateExpectedAdminUid('   ', 'admin_uid_1'), {
    allowed: false,
    reason: 'ADMIN_UID_CONFIG_MISSING',
  });
  assert.deepEqual(evaluateExpectedAdminUid(undefined, 'admin_uid_1'), {
    allowed: false,
    reason: 'ADMIN_UID_CONFIG_MISSING',
  });
  assert.deepEqual(evaluateExpectedAdminUid('expected_uid', 'other_uid'), {
    allowed: false,
    reason: 'ADMIN_UID_MISMATCH',
  });
  assert.deepEqual(evaluateExpectedAdminUid('expected_uid', ''), {
    allowed: false,
    reason: 'ADMIN_UID_MISMATCH',
  });
  assert.deepEqual(evaluateExpectedAdminUid(' expected_uid ', 'expected_uid'), {
    allowed: true,
  });
});

test('Owner status update preserves passwordResetRequestedAt and bumps sessionVersion only on non-ACTIVE status', () => {
  const existing = {
    status: 'ACTIVE',
    sessionVersion: 3,
    passwordResetRequestedAt: { seconds: 1767000000, nanoseconds: 0 },
  };

  const suspended = buildOwnerStatusUpdatePatch(existing, 'SUSPENDED', '  Manual hold  ', 'NOW_TS');
  assert.equal(suspended.nextSessionVersion, 4);
  assert.equal(suspended.patch.status, 'SUSPENDED');
  assert.equal(suspended.patch.sessionVersion, 4);
  assert.equal(suspended.patch.statusReason, 'Manual hold');
  assert.deepEqual(suspended.patch.passwordResetRequestedAt, existing.passwordResetRequestedAt);
  assert.equal(suspended.patch.updatedAt, 'NOW_TS');

  const reactivated = buildOwnerStatusUpdatePatch(
    { ...existing, status: 'SUSPENDED', sessionVersion: 4 },
    'ACTIVE',
    '',
    'NOW_TS_2'
  );
  assert.equal(reactivated.nextSessionVersion, 4);
  assert.equal(reactivated.patch.status, 'ACTIVE');
  assert.equal(reactivated.patch.statusReason, null);
  assert.deepEqual(reactivated.patch.passwordResetRequestedAt, existing.passwordResetRequestedAt);

  const withoutResetTs = buildOwnerStatusUpdatePatch({ status: 'ACTIVE', sessionVersion: 1 }, 'INACTIVE', 'Left', 'TS');
  assert.equal(withoutResetTs.nextSessionVersion, 2);
  assert.equal('passwordResetRequestedAt' in withoutResetTs.patch, false);
});

test('Password reset notice always increments sessionVersion and sets passwordResetRequestedAt', () => {
  const res1 = buildPasswordResetNoticePatch({ sessionVersion: 1 }, 'RESET_TS_1');
  assert.equal(res1.nextSessionVersion, 2);
  assert.equal(res1.patch.sessionVersion, 2);
  assert.equal(res1.patch.passwordResetRequestedAt, 'RESET_TS_1');
  assert.equal(res1.patch.updatedAt, 'RESET_TS_1');

  const res2 = buildPasswordResetNoticePatch({ sessionVersion: 7 }, 'RESET_TS_2');
  assert.equal(res2.nextSessionVersion, 8);
  assert.equal(res2.patch.sessionVersion, 8);
});

test('Customer portal access re-verification rejects missing or mismatched records', () => {
  assert.equal(evaluateCustomerPortalAccess(false, null, 'dairy_1', 'cust_1'), false);
  assert.equal(evaluateCustomerPortalAccess(true, null, 'dairy_1', 'cust_1'), false);
  assert.equal(
    evaluateCustomerPortalAccess(true, { dairyId: 'dairy_other', customerUid: 'cust_1' }, 'dairy_1', 'cust_1'),
    false
  );
  assert.equal(
    evaluateCustomerPortalAccess(true, { dairyId: 'dairy_1', customerUid: 'cust_other' }, 'dairy_1', 'cust_1'),
    false
  );
  assert.equal(evaluateCustomerPortalAccess(true, { dairyId: 'dairy_1', customerUid: 'cust_1' }, '', 'cust_1'), false);
  assert.equal(evaluateCustomerPortalAccess(true, { dairyId: 'dairy_1', customerUid: 'cust_1' }, 'dairy_1', 'cust_1'), false);
  assert.equal(
    evaluateCustomerPortalAccess(
      true,
      { dairyId: 'dairy_1', customerUid: 'cust_1', ownerUid: 'owner_1', customerCode: 'C001' },
      'dairy_1',
      'cust_1'
    ),
    true
  );
});

test('Owner registration partial failure reports orphaned Auth UID honestly on Spark Free Plan', () => {
  const err = buildOwnerRegistrationPartialFailureError(
    'uid_orphan_123',
    'own009@dairysphere.local',
    new Error('PERMISSION_DENIED')
  );
  assert.ok(err instanceof OwnerRegistrationPartialFailureError);
  assert.equal(err.code, 'OWNER_FIRESTORE_ROLLBACK_UNAVAILABLE_SPARK');
  assert.equal(err.authUid, 'uid_orphan_123');
  assert.equal(err.authEmail, 'own009@dairysphere.local');
  assert.match(err.message, /uid_orphan_123/);
  assert.match(err.message, /not possible from client-side code on the Firebase Spark Free Plan/i);
  assert.match(err.message, /Firebase Console/i);
});

test('Live Owner access monitor revokes suspended, reassigned, bumped, revoked, and expired sessions', () => {
  const base = {
    activeOwnerUid: 'owner_1',
    expectedDairyId: 'dairy_1',
    expectedSessionVersion: 2,
    nowMillis: 1_000_000,
  };

  assert.deepEqual(
    evaluateLiveOwnerAccess({
      ...base,
      ownerDoc: { exists: true, data: { ownerUid: 'owner_1', tenantDairyId: 'dairy_1', status: 'ACTIVE', sessionVersion: 2 } },
      accessDoc: { exists: true, data: { ownerUid: 'owner_1', tenantDairyId: 'dairy_1', status: 'ACTIVE' } },
      sessionDoc: { exists: true, data: { isRevoked: false, sessionVersion: 2, expiresAtMillis: 2_000_000 } },
    }),
    { active: true }
  );

  // Suspended owner
  const suspendedOwner = evaluateLiveOwnerAccess({
    ...base,
    ownerDoc: { exists: true, data: { ownerUid: 'owner_1', tenantDairyId: 'dairy_1', status: 'SUSPENDED', sessionVersion: 2 } },
  });
  assert.equal(suspendedOwner.active, false);
  assert.match(suspendedOwner.reason, /SUSPENDED/);

  // Bumped sessionVersion (e.g. password reset notice)
  const bumped = evaluateLiveOwnerAccess({
    ...base,
    ownerDoc: { exists: true, data: { ownerUid: 'owner_1', tenantDairyId: 'dairy_1', status: 'ACTIVE', sessionVersion: 3 } },
  });
  assert.equal(bumped.active, false);
  assert.match(bumped.reason, /invalidated|password reset/i);

  // Tenant access deactivated
  const inactiveAccess = evaluateLiveOwnerAccess({
    ...base,
    accessDoc: { exists: true, data: { ownerUid: 'owner_1', tenantDairyId: 'dairy_1', status: 'INACTIVE' } },
  });
  assert.equal(inactiveAccess.active, false);
  assert.match(inactiveAccess.reason, /INACTIVE/);

  // Tenant reassignment
  const reassigned = evaluateLiveOwnerAccess({
    ...base,
    ownerDoc: { exists: true, data: { ownerUid: 'owner_1', tenantDairyId: 'dairy_2', status: 'ACTIVE', sessionVersion: 2 } },
  });
  assert.equal(reassigned.active, false);

  // Revoked session
  const revokedSess = evaluateLiveOwnerAccess({
    ...base,
    sessionDoc: { exists: true, data: { isRevoked: true, revokedReason: 'Revoked by ADM-001', sessionVersion: 2 } },
  });
  assert.equal(revokedSess.active, false);
  assert.match(revokedSess.reason, /Revoked by ADM-001/);

  // Expired session
  const expiredSess = evaluateLiveOwnerAccess({
    ...base,
    sessionDoc: { exists: true, data: { isRevoked: false, sessionVersion: 2, expiresAtMillis: 999_999 } },
  });
  assert.equal(expiredSess.active, false);
  assert.match(expiredSess.reason, /expired/i);

  // Outdated session record version
  const oldSess = evaluateLiveOwnerAccess({
    ...base,
    sessionDoc: { exists: true, data: { isRevoked: false, sessionVersion: 1, expiresAtMillis: 2_000_000 } },
  });
  assert.equal(oldSess.active, false);
  assert.match(oldSess.reason, /outdated/i);
});
