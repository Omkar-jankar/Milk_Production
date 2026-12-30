import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import {
  DEFAULT_FIRESTORE_EMULATOR_HOST,
  isLoopbackHost,
  parseEmulatorEndpoint,
} from '../../src/lib/firebaseEmulatorConfig.ts';

export const NAMED_DATABASE_ID =
  'ai-studio-android-omkardai-465a6b70-39e7-478b-af2f-d73d19fe8744';

export interface EmulatorEnvConfig {
  host: string;
  port: number;
  baseUrl: string;
  projectId: string;
  databaseId: string;
}

export interface EmulatorIdentity {
  label: string;
  uid?: string;
  claims?: Record<string, unknown>;
  /** Emulator-only admin bypass token (`Bearer owner`). NEVER use for rules assertions. */
  isEmulatorOwner?: boolean;
}

export type FirestoreValue =
  | { nullValue: null }
  | { booleanValue: boolean }
  | { integerValue: string }
  | { doubleValue: number }
  | { stringValue: string }
  | { timestampValue: string }
  | { mapValue: { fields: Record<string, FirestoreValue> } }
  | { arrayValue: { values: FirestoreValue[] } };

export interface RestResponse {
  status: number;
  ok: boolean;
  body: unknown;
}

/**
 * Strictly requires DAIRYSPHERE_USE_EMULATOR_TESTS === 'true', a loopback host,
 * and a `demo-*` project ID. Never falls back to production.
 */
export function resolveTestEmulatorEnv(): EmulatorEnvConfig {
  if (process.env.DAIRYSPHERE_USE_EMULATOR_TESTS !== 'true') {
    throw new Error(
      'Refusing to run emulator tests without DAIRYSPHERE_USE_EMULATOR_TESTS=true. Never connect tests to production.'
    );
  }
  const projectId = (process.env.DAIRYSPHERE_EMULATOR_PROJECT_ID || 'demo-dairysphere-test').trim();
  if (!projectId.startsWith('demo-')) {
    throw new Error(
      `Refusing emulator test run for non-demo projectId "${projectId}". Must start with "demo-".`
    );
  }
  const endpoint = parseEmulatorEndpoint(
    process.env.DAIRYSPHERE_FIRESTORE_EMULATOR_HOST || DEFAULT_FIRESTORE_EMULATOR_HOST,
    DEFAULT_FIRESTORE_EMULATOR_HOST,
    'Firestore'
  );
  if (!isLoopbackHost(endpoint.host)) {
    throw new Error(`Refusing non-loopback emulator host "${endpoint.host}".`);
  }
  return {
    host: endpoint.host,
    port: endpoint.port,
    baseUrl: endpoint.url,
    projectId,
    databaseId: NAMED_DATABASE_ID,
  };
}

export async function assertEmulatorReachable(cfg: EmulatorEnvConfig): Promise<void> {
  const res = await fetch(`${cfg.baseUrl}/`, { method: 'GET' });
  if (!res.ok) {
    throw new Error(`Firestore emulator at ${cfg.baseUrl} returned HTTP ${res.status}.`);
  }
}

function base64Url(input: string): string {
  return Buffer.from(input, 'utf8')
    .toString('base64')
    .replace(/\+/g, '-')
    .replace(/\//g, '_')
    .replace(/=+$/g, '');
}

/** Builds an unsigned emulator-only JWT recognized by the local Cloud Firestore Emulator. */
export function buildUnsignedEmulatorJwt(
  projectId: string,
  uid: string,
  extraClaims: Record<string, unknown> = {}
): string {
  const nowSec = Math.floor(Date.now() / 1000);
  const header = base64Url(JSON.stringify({ alg: 'none', typ: 'JWT' }));
  const payload = base64Url(
    JSON.stringify({
      iss: `https://securetoken.google.com/${projectId}`,
      aud: projectId,
      auth_time: nowSec,
      user_id: uid,
      sub: uid,
      iat: nowSec,
      exp: nowSec + 3600,
      firebase: {
        identities: {},
        sign_in_provider: 'password',
      },
      ...extraClaims,
    })
  );
  return `${header}.${payload}.`;
}

function authHeaderFor(cfg: EmulatorEnvConfig, identity: EmulatorIdentity): Record<string, string> {
  if (identity.isEmulatorOwner) {
    return { Authorization: 'Bearer owner' };
  }
  if (!identity.uid) {
    return {};
  }
  return {
    Authorization: `Bearer ${buildUnsignedEmulatorJwt(cfg.projectId, identity.uid, identity.claims)}`,
  };
}

export function encodeFirestoreValue(value: unknown): FirestoreValue {
  if (value === null || value === undefined) return { nullValue: null };
  if (typeof value === 'boolean') return { booleanValue: value };
  if (typeof value === 'number') {
    if (Number.isInteger(value)) return { integerValue: String(value) };
    return { doubleValue: value };
  }
  if (typeof value === 'string') return { stringValue: value };
  if (value instanceof Date) return { timestampValue: value.toISOString() };
  if (Array.isArray(value)) {
    return { arrayValue: { values: value.map(encodeFirestoreValue) } };
  }
  if (typeof value === 'object') {
    const fields: Record<string, FirestoreValue> = {};
    for (const [k, v] of Object.entries(value as Record<string, unknown>)) {
      if (v !== undefined) {
        fields[k] = encodeFirestoreValue(v);
      }
    }
    return { mapValue: { fields } };
  }
  throw new Error(`Unsupported Firestore value type: ${typeof value}`);
}

export function encodeFields(doc: Record<string, unknown>): Record<string, FirestoreValue> {
  const fields: Record<string, FirestoreValue> = {};
  for (const [k, v] of Object.entries(doc)) {
    if (v !== undefined) {
      fields[k] = encodeFirestoreValue(v);
    }
  }
  return fields;
}

export function docResourceName(cfg: EmulatorEnvConfig, docPath: string): string {
  const cleanPath = docPath.replace(/^\/+/, '');
  return `projects/${cfg.projectId}/databases/${cfg.databaseId}/documents/${cleanPath}`;
}

export function docUrl(cfg: EmulatorEnvConfig, docPath: string): string {
  return `${cfg.baseUrl}/v1/${docResourceName(cfg, docPath)}`;
}

async function sendJson(url: string, init: RequestInit): Promise<RestResponse> {
  const res = await fetch(url, init);
  const text = await res.text();
  let body: unknown = text;
  try {
    body = text ? JSON.parse(text) : {};
  } catch {
    body = text;
  }
  return { status: res.status, ok: res.ok, body };
}

export async function clearEmulatorDatabase(cfg: EmulatorEnvConfig): Promise<void> {
  const url = `${cfg.baseUrl}/emulator/v1/projects/${cfg.projectId}/databases/${cfg.databaseId}/documents`;
  const res = await fetch(url, { method: 'DELETE' });
  assert.equal(res.status, 200, `Failed to clear emulator database: HTTP ${res.status}`);
}

export async function getDocAs(
  cfg: EmulatorEnvConfig,
  identity: EmulatorIdentity,
  docPath: string
): Promise<RestResponse> {
  return sendJson(docUrl(cfg, docPath), {
    method: 'GET',
    headers: { ...authHeaderFor(cfg, identity) },
  });
}

export async function listCollectionAs(
  cfg: EmulatorEnvConfig,
  identity: EmulatorIdentity,
  collectionPath: string
): Promise<RestResponse> {
  const cleanPath = collectionPath.replace(/^\/+/, '');
  const url = `${cfg.baseUrl}/v1/projects/${cfg.projectId}/databases/${cfg.databaseId}/documents/${cleanPath}`;
  return sendJson(url, {
    method: 'GET',
    headers: { ...authHeaderFor(cfg, identity) },
  });
}

export interface CommitWriteOp {
  path: string;
  fields: Record<string, unknown>;
  serverTimestampFields?: string[];
  /** When true, fails if the document already exists (`currentDocument.exists = false`). */
  createOnly?: boolean;
  /** When true, fails if the document does not exist (`currentDocument.exists = true`). */
  updateOnly?: boolean;
  /** Optional optimistic concurrency precondition (`currentDocument.updateTime`). */
  expectedUpdateTime?: string;
}

export async function commitWritesAs(
  cfg: EmulatorEnvConfig,
  identity: EmulatorIdentity,
  ops: CommitWriteOp[]
): Promise<RestResponse> {
  const writes = ops.map((op) => {
    const name = docResourceName(cfg, op.path);
    const write: Record<string, unknown> = {
      update: {
        name,
        fields: encodeFields(op.fields),
      },
    };
    if (op.createOnly) {
      write.currentDocument = { exists: false };
    } else if (op.expectedUpdateTime) {
      write.currentDocument = { updateTime: op.expectedUpdateTime };
    } else if (op.updateOnly) {
      write.currentDocument = { exists: true };
    }
    if (op.serverTimestampFields && op.serverTimestampFields.length > 0) {
      write.updateTransforms = op.serverTimestampFields.map((fieldPath) => ({
        fieldPath,
        setToServerValue: 'REQUEST_TIME',
      }));
    }
    return write;
  });

  const url = `${cfg.baseUrl}/v1/projects/${cfg.projectId}/databases/${cfg.databaseId}/documents:commit`;
  return sendJson(url, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...authHeaderFor(cfg, identity),
    },
    body: JSON.stringify({ writes }),
  });
}

export async function deleteDocAs(
  cfg: EmulatorEnvConfig,
  identity: EmulatorIdentity,
  docPath: string
): Promise<RestResponse> {
  return sendJson(docUrl(cfg, docPath), {
    method: 'DELETE',
    headers: { ...authHeaderFor(cfg, identity) },
  });
}

export function assertAllowed(res: RestResponse, context: string): void {
  assert.ok(
    res.ok,
    `Expected ALLOW for ${context}, got HTTP ${res.status}: ${JSON.stringify(res.body)}`
  );
}

export function assertDenied(res: RestResponse, context: string): void {
  assert.equal(
    res.status,
    403,
    `Expected DENY (HTTP 403) for ${context}, got HTTP ${res.status}: ${JSON.stringify(res.body)}`
  );
}

export function sha256HexNode(input: string): string {
  return crypto.createHash('sha256').update(input, 'utf8').digest('hex');
}
