/**
 * Explicit, fail-closed Firebase Emulator configuration guard.
 *
 * Security invariants:
 * - Emulators are DISABLED unless VITE_USE_FIREBASE_EMULATORS === 'true'.
 * - Only loopback hosts (127.0.0.1, localhost, [::1]) are permitted.
 * - Production project IDs are rejected in emulator mode unless explicitly
 *   matched by VITE_EMULATOR_PROJECT_ID (default requirement: 'demo-*').
 * - Invalid configuration throws immediately; it never falls back to production.
 */

export interface EmulatorEndpoint {
  host: string;
  port: number;
  url: string;
}

export interface FirebaseEmulatorConfig {
  enabled: boolean;
  projectId: string;
  auth: EmulatorEndpoint;
  firestore: EmulatorEndpoint;
  storage: EmulatorEndpoint;
}

export type EnvRecord = Readonly<Record<string, string | boolean | undefined>>;

export const DEFAULT_AUTH_EMULATOR_HOST = '127.0.0.1:9099';
export const DEFAULT_FIRESTORE_EMULATOR_HOST = '127.0.0.1:8085';
export const DEFAULT_STORAGE_EMULATOR_HOST = '127.0.0.1:9199';

const LOOPBACK_HOSTS = new Set(['127.0.0.1', 'localhost', '::1', '[::1]']);

function readString(env: EnvRecord, key: string): string {
  const value = env[key];
  return typeof value === 'string' ? value.trim() : '';
}

export function isLoopbackHost(host: string): boolean {
  const normalized = host.trim().toLowerCase();
  return LOOPBACK_HOSTS.has(normalized);
}

export function parseEmulatorEndpoint(
  rawHostPort: string,
  fallbackHostPort: string,
  label: string
): EmulatorEndpoint {
  const value = rawHostPort.trim() || fallbackHostPort;
  const withoutProtocol = value.replace(/^https?:\/\//i, '');
  if (/[/\\?#]/.test(withoutProtocol)) {
    throw new Error(`Invalid ${label} emulator endpoint "${value}": paths/queries are not allowed.`);
  }

  let host = '';
  let portStr = '';
  if (withoutProtocol.startsWith('[')) {
    const closeIdx = withoutProtocol.indexOf(']:');
    if (closeIdx === -1) {
      throw new Error(`Invalid IPv6 ${label} emulator endpoint "${value}". Expected [::1]:PORT.`);
    }
    host = withoutProtocol.slice(1, closeIdx);
    portStr = withoutProtocol.slice(closeIdx + 2);
  } else {
    const colonIdx = withoutProtocol.lastIndexOf(':');
    if (colonIdx === -1) {
      throw new Error(`Invalid ${label} emulator endpoint "${value}". Expected host:port.`);
    }
    host = withoutProtocol.slice(0, colonIdx);
    portStr = withoutProtocol.slice(colonIdx + 1);
  }

  if (!isLoopbackHost(host)) {
    throw new Error(
      `Refusing non-loopback ${label} emulator host "${host}". Only localhost, 127.0.0.1, or [::1] are permitted.`
    );
  }

  if (!/^\d{1,5}$/.test(portStr)) {
    throw new Error(`Invalid ${label} emulator port "${portStr}".`);
  }
  const port = Number(portStr);
  if (!Number.isInteger(port) || port < 1 || port > 65535) {
    throw new Error(`Out-of-range ${label} emulator port "${portStr}".`);
  }

  const formattedHost = host.includes(':') ? `[${host}]` : host;
  return {
    host,
    port,
    url: `http://${formattedHost}:${port}`,
  };
}

export function assertSafeEmulatorProjectId(projectIdRaw: string, explicitOverrideRaw = ''): string {
  const projectId = projectIdRaw.trim();
  const explicitOverride = explicitOverrideRaw.trim();
  if (!projectId) {
    throw new Error(
      'Emulator mode requires an explicit project ID (prefer "demo-*" via VITE_EMULATOR_PROJECT_ID or VITE_FIREBASE_PROJECT_ID).'
    );
  }
  if (projectId.startsWith('demo-')) {
    return projectId;
  }
  if (explicitOverride && explicitOverride === projectId && projectId.startsWith('demo-')) {
    return projectId;
  }
  throw new Error(
    `Refusing to start emulator mode with non-demo project ID "${projectId}". Use a "demo-*" project ID to prevent accidental production connections.`
  );
}

/**
 * Resolves emulator configuration strictly from explicit environment flags.
 * Returns null when emulator mode is not explicitly enabled (`VITE_USE_FIREBASE_EMULATORS === 'true'`).
 */
export function resolveFirebaseEmulatorConfig(env: EnvRecord): FirebaseEmulatorConfig | null {
  const flag = readString(env, 'VITE_USE_FIREBASE_EMULATORS');
  if (flag !== 'true') {
    return null;
  }

  const explicitProjectId = readString(env, 'VITE_EMULATOR_PROJECT_ID');
  const candidateProjectId = explicitProjectId || readString(env, 'VITE_FIREBASE_PROJECT_ID');
  const projectId = assertSafeEmulatorProjectId(candidateProjectId, explicitProjectId);

  const auth = parseEmulatorEndpoint(
    readString(env, 'VITE_FIREBASE_AUTH_EMULATOR_HOST'),
    DEFAULT_AUTH_EMULATOR_HOST,
    'Auth'
  );
  const firestore = parseEmulatorEndpoint(
    readString(env, 'VITE_FIREBASE_FIRESTORE_EMULATOR_HOST'),
    DEFAULT_FIRESTORE_EMULATOR_HOST,
    'Firestore'
  );
  const storage = parseEmulatorEndpoint(
    readString(env, 'VITE_FIREBASE_STORAGE_EMULATOR_HOST'),
    DEFAULT_STORAGE_EMULATOR_HOST,
    'Storage'
  );

  return {
    enabled: true,
    projectId,
    auth,
    firestore,
    storage,
  };
}
