import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { escapeCsvCell, isValidDownloadUrl } from '../src/lib/crypto.ts';
import { TenantOfflineSyncQueue } from '../src/lib/offlineSyncQueue.ts';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const WEB_ROOT = path.resolve(__dirname, '..');
const SRC_ROOT = path.join(WEB_ROOT, 'src');

function readWeb(relPath: string): string {
  return fs.readFileSync(path.join(WEB_ROOT, relPath), 'utf8');
}

function listSourceFiles(dir: string): string[] {
  const out: string[] = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      out.push(...listSourceFiles(full));
    } else if (/\.(ts|tsx)$/.test(entry.name)) {
      out.push(full);
    }
  }
  return out;
}

function createMemoryStorage() {
  const map = new Map<string, string>();
  return {
    getItem: (key: string) => map.get(key) ?? null,
    setItem: (key: string, value: string) => {
      map.set(key, value);
    },
    removeItem: (key: string) => {
      map.delete(key);
    },
  };
}

test('Phase 15.1: SettingsSecuritySyncPage persists DAIRY_PROFILE atomically with audit_history and confirms session revoke', () => {
  const src = readWeb('src/pages/owner/SettingsSecuritySyncPage.tsx');
  assert.match(src, /\bcommitSyncPlanAtomic\b/);
  assert.doesNotMatch(src, /\bupsertSyncRecord\b/);
  assert.match(src, /moduleName:\s*'DAIRY_PROFILE'/);
  assert.match(src, /entityType:\s*'DAIRY_PROFILE'/);
  assert.match(src, /previousValue:\s*previousSnapshot\s*\?\s*JSON\.stringify\(previousSnapshot\)\s*:\s*null/);
  assert.match(src, /newValue:\s*JSON\.stringify\(nextSnapshot\)/);
  assert.match(src, /title="Revoke Active Session\?"/);
  assert.match(src, /onConfirm=\{handleConfirmRevoke\}/);
});

test('Phase 15.2: No page component calls legacy unaudited upsertSyncRecord', () => {
  const pageFiles = listSourceFiles(path.join(SRC_ROOT, 'pages'));
  const offenders: string[] = [];
  for (const file of pageFiles) {
    const content = fs.readFileSync(file, 'utf8');
    if (/\bupsertSyncRecord\b/.test(content)) {
      offenders.push(path.relative(WEB_ROOT, file));
    }
  }
  assert.deepEqual(offenders, []);
});

test('Phase 15.3: Modal, ConfirmDialog, and logout queue warning expose dialog ARIA semantics', () => {
  const uikit = readWeb('src/components/UiKit.tsx');
  const brandShell = readWeb('src/components/BrandShell.tsx');
  const uikitDialogs = uikit.match(/role="dialog"/g) ?? [];
  const uikitModals = uikit.match(/aria-modal="true"/g) ?? [];
  assert.equal(uikitDialogs.length, 2);
  assert.equal(uikitModals.length, 2);
  assert.match(brandShell, /role="dialog"/);
  assert.match(brandShell, /aria-modal="true"/);
  assert.match(brandShell, /aria-labelledby=\{logoutQueueTitleId\}/);
});

test('Phase 15.4: Zero unsafe DOM/execution sinks or debug console.log calls exist in web/src', () => {
  const files = listSourceFiles(SRC_ROOT);
  const sinkPattern =
    /\b(dangerouslySetInnerHTML|innerHTML|outerHTML|document\.write)\b|\beval\s*\(|\bnew\s+Function\s*\(|javascript:|console\.log\s*\(/;
  const hits: string[] = [];
  for (const file of files) {
    const content = fs.readFileSync(file, 'utf8');
    const match = content.match(sinkPattern);
    if (match) {
      hits.push(`${path.relative(WEB_ROOT, file)}: ${match[0]}`);
    }
  }
  assert.deepEqual(hits, []);
});

test('Phase 15.5: escapeCsvCell neutralizes formula injection and isValidDownloadUrl enforces HTTPS', () => {
  assert.equal(escapeCsvCell('=SUM(A1:A2)'), `"'=SUM(A1:A2)"`);
  assert.equal(escapeCsvCell('  +cmd'), `"'  +cmd"`);
  assert.equal(escapeCsvCell('-100'), `"'-100"`);
  assert.equal(escapeCsvCell('@RISK'), `"'@RISK"`);
  assert.equal(escapeCsvCell('line1\r\nline2'), '"line1 line2"');
  assert.equal(escapeCsvCell('O"Brien'), '"O""Brien"');

  assert.equal(isValidDownloadUrl('https://firebasestorage.googleapis.com/v0/b/demo/o/slip.pdf'), true);
  assert.equal(isValidDownloadUrl('http://example.com/slip.pdf'), false);
  assert.equal(isValidDownloadUrl('javascript:alert(1)'), false);
  assert.equal(isValidDownloadUrl('data:text/html,<script>alert(1)</script>'), false);
  assert.equal(isValidDownloadUrl('not-a-url'), false);
});

test('Phase 15.6: Offline queue isolates tenants/owners, rejects forbidden keys, and flags unencrypted PII in recovery export', () => {
  const storage = createMemoryStorage();
  const queue = new TenantOfflineSyncQueue(storage, () => 1700000000000);

  assert.throws(
    () =>
      queue.enqueue({
        tenantDairyId: 'dairy_a',
        ownerUid: 'owner_1',
        entries: [
          {
            entityType: 'CUSTOMER',
            localRecordId: 1,
            syncUuid: 'CUST-BAD',
            operationType: 'CREATE',
            payload: { customerId: 1, passwordHash: 'should-fail' },
            recordVersion: 1,
          },
        ],
        status: 'PENDING',
        lastError: 'offline',
      }),
    /Security violation/i
  );

  queue.enqueue({
    tenantDairyId: 'dairy_a',
    ownerUid: 'owner_1',
    entries: [
      {
        entityType: 'CUSTOMER',
        localRecordId: 2,
        syncUuid: 'CUST-OK',
        operationType: 'CREATE',
        payload: { customerId: 2, fullName: 'Farmer One' },
        recordVersion: 1,
      },
    ],
    status: 'PENDING',
    lastError: 'offline',
  });

  assert.equal(queue.list('dairy_a', 'owner_1').length, 1);
  assert.equal(queue.list('dairy_a', 'owner_2').length, 0);
  assert.equal(queue.list('dairy_b', 'owner_1').length, 0);

  const exported = JSON.parse(queue.exportRecoveryJson('dairy_a', 'owner_1')) as {
    tenantDairyId: string;
    ownerUid: string;
    containsSensitivePii: boolean;
    unencryptedNotice: string;
    items: unknown[];
  };
  assert.equal(exported.tenantDairyId, 'dairy_a');
  assert.equal(exported.ownerUid, 'owner_1');
  assert.equal(exported.containsSensitivePii, true);
  assert.match(exported.unencryptedNotice, /unencrypted/i);
  assert.equal(exported.items.length, 1);
});

test('Phase 15.7: Hosting, Vite, and Firebase emulator configs preserve production safety boundaries', () => {
  const hosting = JSON.parse(readWeb('firebase.hosting.json')) as {
    hosting: {
      public: string;
      ignore: string[];
      headers: Array<{ headers: Array<{ key: string; value: string }> }>;
    };
  };
  assert.equal(hosting.hosting.public, 'dist');
  assert.ok(hosting.hosting.ignore.includes('**/.env*'));
  assert.ok(hosting.hosting.ignore.includes('**/*.map'));
  const allHeaderKeys = new Set(
    hosting.hosting.headers.flatMap((block) => block.headers.map((h) => h.key.toLowerCase()))
  );
  for (const required of [
    'content-security-policy',
    'strict-transport-security',
    'x-content-type-options',
    'referrer-policy',
    'permissions-policy',
    'cross-origin-opener-policy',
  ]) {
    assert.ok(allHeaderKeys.has(required), `Missing security header: ${required}`);
  }

  const viteCfg = readWeb('vite.config.ts');
  assert.match(viteCfg, /sourcemap:\s*false/);
  assert.match(viteCfg, /drop:\s*\[\s*'debugger'\s*\]/);

  const firebaseTs = readWeb('src/lib/firebase.ts');
  assert.match(firebaseTs, /resolveFirebaseEmulatorConfig\(/);
  assert.match(firebaseTs, /emulatorConfig\s*\?\s*buildEmulatorOptions\(emulatorConfig\)\s*:\s*readEnvOptions\(\)/);
  const emulatorTs = readWeb('src/lib/firebaseEmulatorConfig.ts');
  assert.match(emulatorTs, /VITE_USE_FIREBASE_EMULATORS/);
});
