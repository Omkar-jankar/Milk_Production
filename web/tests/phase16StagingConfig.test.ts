import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  isPlaceholderEnvValue,
  isStorageFeatureEnabled,
  PRODUCTION_FIREBASE_PROJECT_ID,
  resolveFirebaseRuntimeConfig,
  resolveFirebaseRuntimeMode,
  STAGING_FIREBASE_AUTH_DOMAIN,
  STAGING_FIREBASE_PROJECT_ID,
  STAGING_FIRESTORE_DATABASE_ID,
  STAGING_FIRESTORE_LOCATION,
} from '../src/lib/firebaseStagingConfig.ts';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const WEB_ROOT = path.resolve(__dirname, '..');

function readWeb(relPath: string): string {
  return fs.readFileSync(path.join(WEB_ROOT, relPath), 'utf8');
}

function validSyntheticStagingEnv(overrides: Record<string, string | undefined> = {}) {
  return {
    VITE_APP_ENV: 'staging',
    VITE_FIREBASE_API_KEY: 'synthetic-staging-web-key',
    VITE_FIREBASE_AUTH_DOMAIN: STAGING_FIREBASE_AUTH_DOMAIN,
    VITE_FIREBASE_PROJECT_ID: STAGING_FIREBASE_PROJECT_ID,
    VITE_FIREBASE_MESSAGING_SENDER_ID: '123456789012',
    VITE_FIREBASE_APP_ID: '1:123456789012:web:syntheticstaging',
    VITE_FIRESTORE_DATABASE_ID: STAGING_FIRESTORE_DATABASE_ID,
    VITE_FIREBASE_STORAGE_ENABLED: 'false',
    ...overrides,
  };
}

test('Phase 16.1: valid staging configuration initializes (default) DB with Storage disabled and no hosting init fallback', () => {
  const cfg = resolveFirebaseRuntimeConfig(validSyntheticStagingEnv());
  assert.equal(cfg.mode, 'staging');
  assert.equal(cfg.databaseId, '(default)');
  assert.equal(cfg.firestoreLocation, STAGING_FIRESTORE_LOCATION);
  assert.equal(cfg.storageEnabled, false);
  assert.equal(cfg.allowHostingInit, false);
  assert.ok(cfg.options);
  assert.equal(cfg.options.projectId, 'dairysphere-staging');
  assert.equal(cfg.options.authDomain, 'dairysphere-staging.firebaseapp.com');
  assert.equal(cfg.options.storageBucket, undefined);
});

test('Phase 16.2: staging mode strictly rejects Production project ID and unexpected project IDs', () => {
  assert.throws(
    () =>
      resolveFirebaseRuntimeConfig(
        validSyntheticStagingEnv({ VITE_FIREBASE_PROJECT_ID: PRODUCTION_FIREBASE_PROJECT_ID })
      ),
    /FIREBASE_STAGING_PRODUCTION_BLOCKED/
  );

  assert.throws(
    () =>
      resolveFirebaseRuntimeConfig(
        validSyntheticStagingEnv({ VITE_FIREBASE_PROJECT_ID: 'other-random-project' })
      ),
    /FIREBASE_CONFIG_MISSING/
  );
});

test('Phase 16.3: missing or placeholder staging credentials fail closed', () => {
  assert.equal(isPlaceholderEnvValue(''), true);
  assert.equal(isPlaceholderEnvValue('YOUR_API_KEY'), true);
  assert.equal(isPlaceholderEnvValue('<app-id>'), true);
  assert.equal(isPlaceholderEnvValue('REPLACE_ME'), true);
  assert.equal(isPlaceholderEnvValue('synthetic-staging-web-key'), false);

  assert.throws(
    () => resolveFirebaseRuntimeConfig(validSyntheticStagingEnv({ VITE_FIREBASE_API_KEY: '' })),
    /VITE_FIREBASE_API_KEY/
  );
  assert.throws(
    () => resolveFirebaseRuntimeConfig(validSyntheticStagingEnv({ VITE_FIREBASE_APP_ID: '<app-id>' })),
    /VITE_FIREBASE_APP_ID/
  );
  assert.throws(
    () =>
      resolveFirebaseRuntimeConfig(
        validSyntheticStagingEnv({ VITE_FIREBASE_AUTH_DOMAIN: 'wrong.firebaseapp.com' })
      ),
    /FIREBASE_CONFIG_INVALID/
  );
});

test('Phase 16.4: staging mode requires explicit (default) Firestore DB and rejects legacy named DB or enabled Storage', () => {
  assert.throws(
    () => resolveFirebaseRuntimeConfig(validSyntheticStagingEnv({ VITE_FIRESTORE_DATABASE_ID: '' })),
    /FIREBASE_CONFIG_INVALID/
  );
  assert.throws(
    () =>
      resolveFirebaseRuntimeConfig(
        validSyntheticStagingEnv({
          VITE_FIRESTORE_DATABASE_ID: 'ai-studio-android-omkardai-465a6b70-39e7-478b-af2f-d73d19fe8744',
        })
      ),
    /FIREBASE_CONFIG_INVALID/
  );
  assert.throws(
    () =>
      resolveFirebaseRuntimeConfig(
        validSyntheticStagingEnv({ VITE_FIREBASE_STORAGE_ENABLED: 'true' })
      ),
    /FIREBASE_STORAGE_DISABLED_IN_STAGING/
  );
  assert.equal(
    isStorageFeatureEnabled(validSyntheticStagingEnv({ VITE_FIREBASE_STORAGE_ENABLED: 'true' })),
    false
  );
});

test('Phase 16.5: unconfigured mode never falls back to hosting init, Production project, or Storage', () => {
  assert.equal(resolveFirebaseRuntimeMode({}), 'unconfigured');
  const cfg = resolveFirebaseRuntimeConfig({});
  assert.equal(cfg.mode, 'unconfigured');
  assert.equal(cfg.options, null);
  assert.equal(cfg.databaseId, '(default)');
  assert.equal(cfg.storageEnabled, false);
  assert.equal(cfg.allowHostingInit, false);

  // Even without VITE_APP_ENV, targeting dairysphere-staging enforces staging invariants.
  assert.equal(
    resolveFirebaseRuntimeMode({ VITE_FIREBASE_PROJECT_ID: STAGING_FIREBASE_PROJECT_ID }),
    'staging'
  );
  assert.throws(
    () =>
      resolveFirebaseRuntimeConfig({
        VITE_FIREBASE_PROJECT_ID: STAGING_FIREBASE_PROJECT_ID,
      }),
    /FIREBASE_CONFIG_INVALID/
  );

  // Unknown VITE_APP_ENV fails closed.
  assert.throws(
    () => resolveFirebaseRuntimeConfig({ VITE_APP_ENV: 'canary' }),
    /FIREBASE_CONFIG_INVALID/
  );
});

test('Phase 16.6: .env.example has empty staging placeholders and .env.local passes redacted safety checks', () => {
  const parseEnvFile = (rel: string): Map<string, string> => {
    const content = readWeb(rel);
    const kv = new Map<string, string>();
    for (const raw of content.split(/\r?\n/)) {
      const line = raw.trim();
      if (!line || line.startsWith('#')) continue;
      const eq = line.indexOf('=');
      if (eq === -1) continue;
      kv.set(line.slice(0, eq).trim(), line.slice(eq + 1).trim());
    }
    return kv;
  };

  // .env.example must remain an empty, secret-free staging template.
  const ex = parseEnvFile('.env.example');
  assert.equal(ex.get('VITE_APP_ENV'), 'staging', '.env.example: VITE_APP_ENV must be staging');
  assert.equal(ex.get('VITE_FIREBASE_PROJECT_ID'), 'dairysphere-staging');
  assert.equal(ex.get('VITE_FIREBASE_AUTH_DOMAIN'), 'dairysphere-staging.firebaseapp.com');
  assert.equal(ex.get('VITE_FIRESTORE_DATABASE_ID'), '(default)');
  assert.equal(ex.get('VITE_FIREBASE_STORAGE_ENABLED'), 'false');
  assert.equal(ex.get('VITE_FIREBASE_API_KEY'), '');
  assert.equal(ex.get('VITE_FIREBASE_MESSAGING_SENDER_ID'), '');
  assert.equal(ex.get('VITE_FIREBASE_APP_ID'), '');
  assert.equal(ex.get('VITE_EXPECTED_ADMIN_UID'), '');
  assert.equal(ex.has('VITE_FIREBASE_STORAGE_BUCKET'), false);
  for (const key of ex.keys()) {
    assert.ok(key.startsWith('VITE_'));
    assert.doesNotMatch(key, /(PRIVATE_KEY|SECRET|SERVICE_ACCOUNT|PASSWORD|TOKEN)/i);
  }

  // .env.local may contain populated client config keys; never include values in assertions or logs.
  const local = parseEnvFile('.env.local');
  assert.equal(local.get('VITE_APP_ENV'), 'staging', '.env.local: VITE_APP_ENV must be staging');
  assert.equal(local.get('VITE_FIREBASE_PROJECT_ID'), 'dairysphere-staging');
  assert.equal(local.get('VITE_FIREBASE_AUTH_DOMAIN'), 'dairysphere-staging.firebaseapp.com');
  assert.equal(local.get('VITE_FIRESTORE_DATABASE_ID'), '(default)');
  assert.equal(local.get('VITE_FIREBASE_STORAGE_ENABLED'), 'false');
  assert.ok(local.has('VITE_FIREBASE_API_KEY'), '.env.local must define VITE_FIREBASE_API_KEY');
  assert.ok(
    local.has('VITE_FIREBASE_MESSAGING_SENDER_ID'),
    '.env.local must define VITE_FIREBASE_MESSAGING_SENDER_ID'
  );
  assert.ok(local.has('VITE_FIREBASE_APP_ID'), '.env.local must define VITE_FIREBASE_APP_ID');
  for (const k of ['VITE_FIREBASE_API_KEY', 'VITE_FIREBASE_MESSAGING_SENDER_ID', 'VITE_FIREBASE_APP_ID']) {
    const val = local.get(k) ?? '';
    if (val.length > 0) {
      assert.ok(!val.includes('"') && !val.includes("'"), `.env.local: ${k} must not contain quotes`);
      assert.ok(!val.endsWith(','), `.env.local: ${k} must not end with a trailing comma`);
    }
  }
  assert.ok(
    (local.get('VITE_EXPECTED_ADMIN_UID') ?? '') === '',
    '.env.local: VITE_EXPECTED_ADMIN_UID must remain empty until staging Admin is provisioned'
  );
  assert.equal(local.has('VITE_FIREBASE_STORAGE_BUCKET'), false);
  for (const key of local.keys()) {
    assert.ok(key.startsWith('VITE_'));
    assert.doesNotMatch(key, /(PRIVATE_KEY|SECRET|SERVICE_ACCOUNT|PASSWORD|TOKEN)/i);
  }
});

test('Phase 16.7: source files disable eager Storage initialization and surface staging/Storage-disabled UI notices', () => {
  const firebaseTs = readWeb('src/lib/firebase.ts');
  assert.match(firebaseTs, /resolveFirebaseRuntimeConfig/);
  assert.match(firebaseTs, /storage:\s*FirebaseStorage\s*\|\s*null/);
  assert.match(firebaseTs, /if \(storageEnabled\)/);
  assert.doesNotMatch(firebaseTs, /gen-lang-client-0197597636/);

  const authServiceTs = readWeb('src/services/authService.ts');
  assert.doesNotMatch(authServiceTs, /^import\s+\{[^}]*getDownloadURL/m);
  assert.match(authServiceTs, /if \(!storageEnabled \|\| !storage\)/);

  const loginView = readWeb('src/components/LoginView.tsx');
  assert.match(loginView, /dairysphere-staging/);
  assert.doesNotMatch(loginView, /gen-lang-client-0197597636/);

  const customerPortal = readWeb('src/pages/CustomerPortal.tsx');
  assert.match(customerPortal, /isFirebaseStorageEnabled/);
  assert.match(customerPortal, /STORAGE_DISABLED_MESSAGE/);
  assert.match(customerPortal, /disabled=\{!storageEnabled/);
});
