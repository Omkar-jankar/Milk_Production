import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';

import {
  assertSafeEmulatorProjectId,
  isLoopbackHost,
  parseEmulatorEndpoint,
  resolveFirebaseEmulatorConfig,
} from '../src/lib/firebaseEmulatorConfig.ts';
import {
  buildOwnerStatusUpdatePatch,
  buildPasswordResetNoticePatch,
  evaluateCustomerPortalAccess,
  evaluateExpectedAdminUid,
  evaluateLiveOwnerAccess,
} from '../src/lib/authPolicy.ts';
import {
  buildReportCsvContent,
  escapeCsvCellStrict,
} from '../src/lib/reportEngine.ts';
import {
  TenantOfflineSyncQueue,
  type KeyValueStorage,
} from '../src/lib/offlineSyncQueue.ts';
import {
  evaluateFinancialCompleteness,
  FIRESTORE_QUERY_LIMITS,
  isQuotaExceededError,
} from '../src/lib/quotaPolicy.ts';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const webRoot = path.resolve(__dirname, '..');
const repoRoot = path.resolve(webRoot, '..');

function createMemoryStorage(): KeyValueStorage {
  const store = new Map<string, string>();
  return {
    getItem: (k) => store.get(k) ?? null,
    setItem: (k, v) => {
      store.set(k, v);
    },
    removeItem: (k) => {
      store.delete(k);
    },
  };
}

test('Phase 11.1: emulator config is strictly disabled unless VITE_USE_FIREBASE_EMULATORS is "true"', () => {
  assert.equal(resolveFirebaseEmulatorConfig({}), null);
  assert.equal(resolveFirebaseEmulatorConfig({ VITE_USE_FIREBASE_EMULATORS: 'false' }), null);
  assert.equal(resolveFirebaseEmulatorConfig({ VITE_USE_FIREBASE_EMULATORS: '1' }), null);
  assert.equal(resolveFirebaseEmulatorConfig({ VITE_USE_FIREBASE_EMULATORS: 'TRUE' }), null);

  const enabled = resolveFirebaseEmulatorConfig({
    VITE_USE_FIREBASE_EMULATORS: 'true',
    VITE_EMULATOR_PROJECT_ID: 'demo-dairysphere-test',
  });
  assert.ok(enabled);
  assert.equal(enabled.projectId, 'demo-dairysphere-test');
  assert.equal(enabled.auth.url, 'http://127.0.0.1:9099');
  assert.equal(enabled.firestore.host, '127.0.0.1');
  assert.equal(enabled.firestore.port, 8085);
  assert.equal(enabled.storage.port, 9199);
});

test('Phase 11.2: emulator guard rejects non-loopback hosts, invalid ports, and production project IDs', () => {
  assert.equal(isLoopbackHost('127.0.0.1'), true);
  assert.equal(isLoopbackHost('localhost'), true);
  assert.equal(isLoopbackHost('[::1]'), true);
  assert.equal(isLoopbackHost('firestore.googleapis.com'), false);
  assert.equal(isLoopbackHost('192.168.1.50'), false);

  assert.throws(() => parseEmulatorEndpoint('firestore.googleapis.com:443', '127.0.0.1:8085', 'Firestore'));
  assert.throws(() => parseEmulatorEndpoint('127.0.0.1:99999', '127.0.0.1:8085', 'Firestore'));
  assert.throws(() => parseEmulatorEndpoint('127.0.0.1:8085/extra', '127.0.0.1:8085', 'Firestore'));

  assert.throws(() => assertSafeEmulatorProjectId('gen-lang-client-0197597636'));
  assert.throws(() => assertSafeEmulatorProjectId(''));
  assert.equal(assertSafeEmulatorProjectId('demo-local-only'), 'demo-local-only');

  // Even with VITE_USE_FIREBASE_EMULATORS=true, a non-demo project ID throws (no fallback).
  assert.throws(() =>
    resolveFirebaseEmulatorConfig({
      VITE_USE_FIREBASE_EMULATORS: 'true',
      VITE_FIREBASE_PROJECT_ID: 'gen-lang-client-0197597636',
    })
  );
});

test('Phase 11.3: firebase.ts wires emulator guard without production fallback in emulator mode', () => {
  const src = fs.readFileSync(path.join(webRoot, 'src/lib/firebase.ts'), 'utf8');
  assert.match(src, /resolveFirebaseEmulatorConfig/);
  assert.match(src, /connectAuthEmulator/);
  assert.match(src, /connectFirestoreEmulator/);
  assert.match(src, /connectStorageEmulator/);
  assert.match(src, /emulatorConfig\s*\?\s*buildEmulatorOptions/);
});

test('Phase 11.4: verbatim firestore.rules.test-copy matches root firestore.rules byte-for-byte', () => {
  const rootRulesPath = path.join(repoRoot, 'firestore.rules');
  const fixturePath = path.join(webRoot, 'tests/emulator/fixtures/firestore.rules.test-copy');
  assert.ok(fs.existsSync(fixturePath), 'Missing firestore.rules.test-copy fixture');
  const rootHash = crypto.createHash('sha256').update(fs.readFileSync(rootRulesPath)).digest('hex');
  const fixtureHash = crypto.createHash('sha256').update(fs.readFileSync(fixturePath)).digest('hex');
  assert.equal(fixtureHash, rootHash, 'Test fixture must remain an unmodified copy of root firestore.rules');
});

test('Phase 11.5: Auth policy matrix (Admin UID, Owner statuses, password reset, Customer portal)', () => {
  // Admin UID pinning fails closed
  assert.deepEqual(evaluateExpectedAdminUid('', 'admin-1'), { allowed: false, reason: 'ADMIN_UID_CONFIG_MISSING' });
  assert.deepEqual(evaluateExpectedAdminUid('admin-1', 'admin-2'), { allowed: false, reason: 'ADMIN_UID_MISMATCH' });
  assert.deepEqual(evaluateExpectedAdminUid('admin-1', 'admin-1'), { allowed: true });

  // Owner status update preserves passwordResetRequestedAt & bumps sessionVersion on non-ACTIVE
  const existingOwner = {
    ownerUid: 'owner-1',
    tenantDairyId: 'DAIRY_A',
    status: 'ACTIVE',
    sessionVersion: 3,
    passwordResetRequestedAt: 'TS_RESET',
  };
  const susp = buildOwnerStatusUpdatePatch(existingOwner, 'SUSPENDED', 'Compliance hold', 'TS_NOW');
  assert.equal(susp.nextSessionVersion, 4);
  assert.equal(susp.patch.passwordResetRequestedAt, 'TS_RESET');

  const reset = buildPasswordResetNoticePatch(existingOwner, 'TS_NEW');
  assert.equal(reset.nextSessionVersion, 4);
  assert.equal(reset.patch.passwordResetRequestedAt, 'TS_NEW');

  // Live Owner access evaluation
  assert.equal(
    evaluateLiveOwnerAccess({
      activeOwnerUid: 'owner-1',
      expectedDairyId: 'DAIRY_A',
      expectedSessionVersion: 3,
      nowMillis: 1000,
      ownerDoc: { exists: true, data: { ownerUid: 'owner-1', tenantDairyId: 'DAIRY_A', status: 'SUSPENDED', sessionVersion: 4 } },
    }).active,
    false
  );
  assert.equal(
    evaluateLiveOwnerAccess({
      activeOwnerUid: 'owner-1',
      expectedDairyId: 'DAIRY_A',
      expectedSessionVersion: 3,
      nowMillis: 1000,
      sessionDoc: { exists: true, data: { isRevoked: true, revokedReason: 'Manual revoke', sessionVersion: 3, expiresAtMillis: 999999 } },
    }).active,
    false
  );

  // Customer portal access checks (linked, unlinked, cross-tenant)
  assert.equal(
    evaluateCustomerPortalAccess(
      true,
      { dairyId: 'DAIRY_A', customerUid: 'cust-1', ownerUid: 'owner-1', customerCode: 'C001' },
      'DAIRY_A',
      'cust-1'
    ),
    true
  );
  assert.equal(evaluateCustomerPortalAccess(false, null, 'DAIRY_A', 'cust-unlinked'), false);
  assert.equal(
    evaluateCustomerPortalAccess(true, { dairyId: 'DAIRY_B', customerUid: 'cust-1', ownerUid: 'owner-2' }, 'DAIRY_A', 'cust-1'),
    false
  );
});

test('Phase 11.6: Offline queue isolation, quota classification, 5000-record cap, and Marathi CSV safety', () => {
  const storage = createMemoryStorage();
  const queue = new TenantOfflineSyncQueue(storage, () => 1_700_000_000_000);
  const enq1 = queue.enqueue({
    tenantDairyId: 'DAIRY_A',
    ownerUid: 'owner-a',
    entries: [
      {
        entityType: 'MILK_COLLECTION',
        localRecordId: 1,
        syncUuid: 'MC-SYNTH-1',
        operationType: 'CREATE',
        payload: { collectionId: 1, totalAmount: '400.00' },
        recordVersion: 1,
        financialProtected: true,
      },
    ],
    status: 'PENDING',
    lastError: 'network unavailable',
  });
  // Duplicate fingerprint is deduplicated
  const enq2 = queue.enqueue({
    tenantDairyId: 'DAIRY_A',
    ownerUid: 'owner-a',
    entries: enq1.entries,
    status: 'PENDING',
    lastError: 'network unavailable',
  });
  assert.equal(enq2.queueId, enq1.queueId);
  assert.equal(queue.list('DAIRY_A', 'owner-a').length, 1);
  // Tenant / Owner isolation
  assert.equal(queue.list('DAIRY_B', 'owner-b').length, 0);
  assert.equal(queue.list('DAIRY_A', 'owner-b').length, 0);

  // Quota error classification & 5000-record safety cap warning
  assert.equal(isQuotaExceededError({ code: 'resource-exhausted' }), true);
  assert.equal(FIRESTORE_QUERY_LIMITS.MAX_SYNC_RECORDS_SAFETY_CAP, 5000);
  const completeness = evaluateFinancialCompleteness({
    totalCloudDocs: FIRESTORE_QUERY_LIMITS.MAX_SYNC_RECORDS_SAFETY_CAP,
    hasMore: true,
    truncated: true,
  });
  assert.equal(completeness.complete, false);
  assert.equal(completeness.truncated, true);
  assert.match(completeness.warning ?? '', /5000/);

  // CSV Marathi UTF-8 + formula-injection neutralization + sensitive column stripping
  assert.equal(escapeCsvCellStrict('=CMD|"/c calc"!A0'), `"'=CMD|""/c calc""!A0"`);
  const csv = buildReportCsvContent(
    {
      reportType: 'CUSTOMER',
      title: 'ग्राहक अहवाल',
      startDate: '2026-12-01',
      endDate: '2026-12-10',
      summaryCards: [],
      summaryTotals: [{ label: 'Total', value: '₹400.00' }],
      matchingRecordCount: 1,
      headers: ['Customer', 'Amount', 'Mobile Number', 'Password Hash'],
      rows: [['राम पाटील', '=1+2', '9999999999', 'secret']],
      rawTotals: {},
    },
    {
      dairyName: 'सिंथेटिक डेअरी',
      generatedAtIso: '2026-12-10T10:00:00Z',
      completeness,
    }
  );
  assert.ok(csv.startsWith('\uFEFF'), 'CSV must preserve UTF-8 BOM for Marathi Excel rendering');
  assert.ok(csv.includes('राम पाटील'));
  assert.ok(csv.includes("'=1+2"));
  assert.equal(csv.includes('9999999999'), false, 'Sensitive mobile column must be stripped');
  assert.equal(csv.includes('secret'), false, 'Password hash column must be stripped');
});
