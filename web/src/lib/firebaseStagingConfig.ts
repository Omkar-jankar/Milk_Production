import type { FirebaseOptions } from 'firebase/app';
import type { EnvRecord } from './firebaseEmulatorConfig.ts';

/**
 * Fail-closed Firebase staging environment validation.
 *
 * Security invariants:
 * - Production project ID (`gen-lang-client-0197597636`) is ALWAYS rejected in staging mode.
 * - Staging mode MUST use project `dairysphere-staging`, auth domain
 *   `dairysphere-staging.firebaseapp.com`, and Firestore database `(default)` (asia-south1).
 * - Staging mode NEVER falls back to `/__/firebase/init.json` or any production default.
 * - Firebase Storage is DISABLED in staging / default Spark Free Plan mode.
 * - Missing or placeholder credentials fail closed before any Firebase SDK call occurs.
 */

export const PRODUCTION_FIREBASE_PROJECT_ID = 'gen-lang-client-0197597636';
export const STAGING_FIREBASE_PROJECT_ID = 'dairysphere-staging';
export const STAGING_FIREBASE_AUTH_DOMAIN = 'dairysphere-staging.firebaseapp.com';
export const STAGING_FIRESTORE_DATABASE_ID = '(default)';
export const STAGING_FIRESTORE_LOCATION = 'asia-south1';

/**
 * Legacy Android named Firestore database ID (kept ONLY for explicit `VITE_APP_ENV=production`
 * compatibility — never used as a fallback in staging or unconfigured mode).
 */
export const PRODUCTION_LEGACY_DATABASE_ID =
  'ai-studio-android-omkardai-465a6b70-39e7-478b-af2f-d73d19fe8744';

export const STORAGE_DISABLED_MESSAGE =
  'Firebase Storage is disabled on this Spark Free Plan staging environment. File uploads and cloud PDF slip downloads are currently unavailable.';

export type FirebaseRuntimeMode = 'emulator' | 'staging' | 'production' | 'unconfigured';

export interface ResolvedFirebaseRuntimeConfig {
  mode: FirebaseRuntimeMode;
  options: FirebaseOptions | null;
  databaseId: string;
  storageEnabled: boolean;
  allowHostingInit: boolean;
  firestoreLocation?: string;
}

const PLACEHOLDER_PATTERNS = [
  /^replace[_-]?me$/i,
  /^your[_-]/i,
  /^<.*>$/,
  /^todo$/i,
  /^changeme$/i,
  /^example$/i,
  /^placeholder$/i,
  /^none$/i,
  /^null$/i,
  /^undefined$/i,
];

function readEnv(env: EnvRecord, key: string): string {
  const value = env[key];
  return typeof value === 'string' ? value.trim() : '';
}

export function isPlaceholderEnvValue(value: string): boolean {
  const trimmed = value.trim();
  if (!trimmed) return true;
  return PLACEHOLDER_PATTERNS.some((pattern) => pattern.test(trimmed));
}

export function isStagingModeRequested(env: EnvRecord): boolean {
  const appEnv = readEnv(env, 'VITE_APP_ENV').toLowerCase();
  if (appEnv === 'staging') return true;
  const projectId = readEnv(env, 'VITE_FIREBASE_PROJECT_ID');
  return projectId === STAGING_FIREBASE_PROJECT_ID && appEnv !== 'production';
}

export function isStorageFeatureEnabled(env: EnvRecord): boolean {
  if (isStagingModeRequested(env)) return false;
  return readEnv(env, 'VITE_FIREBASE_STORAGE_ENABLED') === 'true';
}

export function resolveFirebaseRuntimeMode(env: EnvRecord): FirebaseRuntimeMode {
  if (readEnv(env, 'VITE_USE_FIREBASE_EMULATORS') === 'true') {
    return 'emulator';
  }
  const appEnv = readEnv(env, 'VITE_APP_ENV').toLowerCase();
  if (appEnv === 'staging') return 'staging';
  if (appEnv === 'production') return 'production';
  if (readEnv(env, 'VITE_FIREBASE_PROJECT_ID') === STAGING_FIREBASE_PROJECT_ID) {
    return 'staging';
  }
  return 'unconfigured';
}

/**
 * Validates and builds non-emulator Firebase Web configuration.
 * Throws explicit fail-closed errors when staging mode is misconfigured or points at Production.
 */
export function resolveFirebaseRuntimeConfig(env: EnvRecord): ResolvedFirebaseRuntimeConfig {
  const mode = resolveFirebaseRuntimeMode(env);

  if (mode === 'emulator') {
    const dbId = readEnv(env, 'VITE_FIRESTORE_DATABASE_ID') || STAGING_FIRESTORE_DATABASE_ID;
    return {
      mode: 'emulator',
      options: null, // Handled strictly by firebaseEmulatorConfig.ts
      databaseId: dbId,
      storageEnabled: false,
      allowHostingInit: false,
    };
  }

  const rawAppEnv = readEnv(env, 'VITE_APP_ENV').toLowerCase();
  if (rawAppEnv && rawAppEnv !== 'staging' && rawAppEnv !== 'production') {
    throw new Error(
      `FIREBASE_CONFIG_INVALID: Unsupported VITE_APP_ENV value "${rawAppEnv}". Expected "staging" or "production".`
    );
  }

  const apiKey = readEnv(env, 'VITE_FIREBASE_API_KEY');
  const authDomain = readEnv(env, 'VITE_FIREBASE_AUTH_DOMAIN');
  const projectId = readEnv(env, 'VITE_FIREBASE_PROJECT_ID');
  const messagingSenderId = readEnv(env, 'VITE_FIREBASE_MESSAGING_SENDER_ID');
  const appId = readEnv(env, 'VITE_FIREBASE_APP_ID');
  const databaseId = readEnv(env, 'VITE_FIRESTORE_DATABASE_ID');
  const storageFlag = readEnv(env, 'VITE_FIREBASE_STORAGE_ENABLED').toLowerCase();

  if (mode === 'staging') {
    // Hard reject Production project ID in staging mode (no exceptions).
    if (projectId === PRODUCTION_FIREBASE_PROJECT_ID) {
      throw new Error(
        `FIREBASE_STAGING_PRODUCTION_BLOCKED: Refusing to run staging mode against Production project "${PRODUCTION_FIREBASE_PROJECT_ID}". Configure VITE_FIREBASE_PROJECT_ID=${STAGING_FIREBASE_PROJECT_ID}.`
      );
    }

    if (!projectId || projectId !== STAGING_FIREBASE_PROJECT_ID) {
      throw new Error(
        `FIREBASE_CONFIG_MISSING: Staging mode requires VITE_FIREBASE_PROJECT_ID=${STAGING_FIREBASE_PROJECT_ID}.`
      );
    }

    if (authDomain && authDomain !== STAGING_FIREBASE_AUTH_DOMAIN) {
      throw new Error(
        `FIREBASE_CONFIG_INVALID: Staging mode requires VITE_FIREBASE_AUTH_DOMAIN=${STAGING_FIREBASE_AUTH_DOMAIN}.`
      );
    }

    if (databaseId !== STAGING_FIRESTORE_DATABASE_ID) {
      throw new Error(
        `FIREBASE_CONFIG_INVALID: Staging mode requires explicit VITE_FIRESTORE_DATABASE_ID=${STAGING_FIRESTORE_DATABASE_ID} (no fallback to legacy named database).`
      );
    }

    if (storageFlag === 'true') {
      throw new Error(
        'FIREBASE_STORAGE_DISABLED_IN_STAGING: Firebase Storage is unavailable on the Spark staging project. Keep VITE_FIREBASE_STORAGE_ENABLED=false.'
      );
    }

    const missingKeys: string[] = [];
    if (isPlaceholderEnvValue(apiKey)) missingKeys.push('VITE_FIREBASE_API_KEY');
    if (isPlaceholderEnvValue(appId)) missingKeys.push('VITE_FIREBASE_APP_ID');
    if (missingKeys.length > 0) {
      throw new Error(
        `FIREBASE_CONFIG_MISSING: Incomplete staging Firebase configuration (${missingKeys.join(', ')}). Populate web/.env.local from the "${STAGING_FIREBASE_PROJECT_ID}" Firebase Console Web App.`
      );
    }

    return {
      mode: 'staging',
      options: {
        apiKey,
        authDomain: STAGING_FIREBASE_AUTH_DOMAIN,
        projectId: STAGING_FIREBASE_PROJECT_ID,
        messagingSenderId: isPlaceholderEnvValue(messagingSenderId) ? '' : messagingSenderId,
        appId,
      },
      databaseId: STAGING_FIRESTORE_DATABASE_ID,
      storageEnabled: false,
      allowHostingInit: false,
      firestoreLocation: STAGING_FIRESTORE_LOCATION,
    };
  }

  if (mode === 'production') {
    const resolvedDb = databaseId || PRODUCTION_LEGACY_DATABASE_ID;
    const storageEnabled = storageFlag === 'true';
    if (!isPlaceholderEnvValue(apiKey) && !isPlaceholderEnvValue(projectId) && !isPlaceholderEnvValue(appId)) {
      const options: FirebaseOptions = {
        apiKey,
        authDomain: authDomain || `${projectId}.firebaseapp.com`,
        projectId,
        messagingSenderId: isPlaceholderEnvValue(messagingSenderId) ? '' : messagingSenderId,
        appId,
      };
      const storageBucket = readEnv(env, 'VITE_FIREBASE_STORAGE_BUCKET');
      if (storageEnabled && storageBucket) {
        options.storageBucket = storageBucket;
      }
      return {
        mode: 'production',
        options,
        databaseId: resolvedDb,
        storageEnabled,
        allowHostingInit: true,
      };
    }
    return {
      mode: 'production',
      options: null,
      databaseId: resolvedDb,
      storageEnabled,
      allowHostingInit: true,
    };
  }

  // Unconfigured mode: never silently fall back to Production project ID or hosting init.
  return {
    mode: 'unconfigured',
    options: null,
    databaseId: databaseId || STAGING_FIRESTORE_DATABASE_ID,
    storageEnabled: false,
    allowHostingInit: false,
  };
}
