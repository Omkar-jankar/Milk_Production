import { initializeApp, getApps, deleteApp, type FirebaseApp, type FirebaseOptions } from 'firebase/app';
import { connectAuthEmulator, getAuth, type Auth } from 'firebase/auth';
import { connectFirestoreEmulator, getFirestore, type Firestore } from 'firebase/firestore';
import type { FirebaseStorage } from 'firebase/storage';
import {
  resolveFirebaseEmulatorConfig,
  type FirebaseEmulatorConfig,
} from './firebaseEmulatorConfig';
import {
  isStorageFeatureEnabled,
  resolveFirebaseRuntimeConfig,
  resolveFirebaseRuntimeMode,
  STORAGE_DISABLED_MESSAGE,
  type FirebaseRuntimeMode,
} from './firebaseStagingConfig';

export { STORAGE_DISABLED_MESSAGE };

export interface FirebaseBundle {
  app: FirebaseApp;
  auth: Auth;
  db: Firestore;
  /** Always null when Firebase Storage is disabled (Spark Free Plan / Staging). */
  storage: FirebaseStorage | null;
  storageEnabled: boolean;
  mode: FirebaseRuntimeMode;
  databaseId: string;
  options: FirebaseOptions;
  emulatorConfig: FirebaseEmulatorConfig | null;
}

let cachedBundle: FirebaseBundle | null = null;
let initPromise: Promise<FirebaseBundle> | null = null;
let emulatorsConnected = false;

function readEnvMap(): Record<string, string | boolean | undefined> {
  return import.meta.env as Record<string, string | boolean | undefined>;
}

function readEnvOptions(): FirebaseOptions | null {
  return resolveFirebaseRuntimeConfig(readEnvMap()).options;
}

function buildEmulatorOptions(emulatorConfig: FirebaseEmulatorConfig): FirebaseOptions {
  // Synthetic emulator-only values; never used against production or staging Firebase services.
  return {
    apiKey: import.meta.env.VITE_FIREBASE_API_KEY?.trim() || 'demo-emulator-api-key',
    authDomain: `${emulatorConfig.projectId}.firebaseapp.com`,
    projectId: emulatorConfig.projectId,
    messagingSenderId: '000000000000',
    appId: import.meta.env.VITE_FIREBASE_APP_ID?.trim() || '1:000000000000:web:emulator',
  };
}

async function fetchHostingInitOptions(): Promise<FirebaseOptions | null> {
  try {
    const res = await fetch('/__/firebase/init.json', { cache: 'no-store' });
    if (!res.ok) return null;
    const json = (await res.json()) as Partial<FirebaseOptions>;
    if (!json.apiKey || !json.projectId || !json.appId) return null;
    return {
      apiKey: json.apiKey,
      authDomain: json.authDomain || `${json.projectId}.firebaseapp.com`,
      projectId: json.projectId,
      messagingSenderId: json.messagingSenderId || '',
      appId: json.appId,
    };
  } catch {
    return null;
  }
}

export async function getFirebaseBundle(): Promise<FirebaseBundle> {
  if (cachedBundle) return cachedBundle;
  if (initPromise) return initPromise;

  initPromise = (async () => {
    const env = readEnvMap();
    const emulatorConfig = resolveFirebaseEmulatorConfig(env);
    const runtimeConfig = resolveFirebaseRuntimeConfig(env);

    // CRITICAL: Never fall back to /__/firebase/init.json or production config in emulator,
    // staging, or unconfigured modes.
    const options = emulatorConfig
      ? buildEmulatorOptions(emulatorConfig)
      : readEnvOptions() || (runtimeConfig.allowHostingInit ? await fetchHostingInitOptions() : null);

    if (!options) {
      throw new Error('FIREBASE_CONFIG_MISSING');
    }

    const existing = getApps().find((a) => a.name === '[DEFAULT]');
    const app = existing || initializeApp(options);
    const auth = getAuth(app);
    // Explicitly initialize Firestore with the resolved database ID ("(default)" in staging).
    const db = getFirestore(app, runtimeConfig.databaseId);

    // Firebase Storage is DISABLED in staging and default Spark mode — only initialize
    // lazily if explicitly enabled outside staging.
    let storage: FirebaseStorage | null = null;
    const storageEnabled = !emulatorConfig && runtimeConfig.storageEnabled;

    if (emulatorConfig && !emulatorsConnected) {
      connectAuthEmulator(auth, emulatorConfig.auth.url, { disableWarnings: true });
      connectFirestoreEmulator(db, emulatorConfig.firestore.host, emulatorConfig.firestore.port);
      // Storage stays disabled unless explicitly enabled (never enabled in staging/emulator Spark mode).
      if (runtimeConfig.storageEnabled) {
        const { connectStorageEmulator, getStorage } = await import('firebase/storage');
        storage = getStorage(app);
        connectStorageEmulator(storage, emulatorConfig.storage.host, emulatorConfig.storage.port);
      }
      emulatorsConnected = true;
    } else if (storageEnabled) {
      const { getStorage } = await import('firebase/storage');
      storage = getStorage(app);
    }

    cachedBundle = {
      app,
      auth,
      db,
      storage,
      storageEnabled,
      mode: emulatorConfig ? 'emulator' : runtimeConfig.mode,
      databaseId: runtimeConfig.databaseId,
      options,
      emulatorConfig,
    };
    return cachedBundle;
  })();

  try {
    return await initPromise;
  } catch (err) {
    initPromise = null;
    throw err;
  }
}

/**
 * Secondary named FirebaseApp used exclusively when the Global Admin creates a new Owner
 * Firebase Auth account, preserving the Admin's primary browser session untouched.
 */
export async function withOwnerProvisionerAuth<T>(
  fn: (provisionerAuth: Auth) => Promise<T>
): Promise<T> {
  const bundle = await getFirebaseBundle();
  const name = `dairysphere-owner-provisioner-${Date.now()}`;
  const secondaryApp = initializeApp(bundle.options, name);
  const secondaryAuth = getAuth(secondaryApp);
  if (bundle.emulatorConfig) {
    connectAuthEmulator(secondaryAuth, bundle.emulatorConfig.auth.url, { disableWarnings: true });
  }
  try {
    return await fn(secondaryAuth);
  } finally {
    try {
      await secondaryAuth.signOut();
    } catch {
      // ignore sign-out cleanup error
    }
    try {
      await deleteApp(secondaryApp);
    } catch {
      // ignore app teardown error
    }
  }
}

export function getExpectedAdminUid(): string {
  return import.meta.env.VITE_EXPECTED_ADMIN_UID?.trim() || '';
}

export function getFirebaseRuntimeMode(): FirebaseRuntimeMode {
  return resolveFirebaseRuntimeMode(readEnvMap());
}

export function isFirebaseStorageEnabled(): boolean {
  return isStorageFeatureEnabled(readEnvMap());
}
