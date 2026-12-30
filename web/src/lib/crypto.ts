const SYNTHETIC_OWNER_DOMAIN = 'owners.dairysphere.app';

export async function sha256Hex(input: string): Promise<string> {
  const data = new TextEncoder().encode(input);
  const hashBuffer = await crypto.subtle.digest('SHA-256', data);
  return Array.from(new Uint8Array(hashBuffer))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('');
}

/** Matches Android OwnerCloudIdentifierUtil.normalizeIdentifier exactly. */
export function normalizeOwnerIdentifier(raw: string): string {
  const trimmed = raw.trim();
  const digitsOnly = trimmed.replace(/\D/g, '');
  if (/^[0-9+\-\s]+$/.test(trimmed) && digitsOnly.length >= 10) {
    return digitsOnly.slice(-10);
  }
  return trimmed.toUpperCase();
}

/** Matches Android OwnerCloudIdentifierUtil.identifierDirectoryKey exactly (32-hex SHA-256 prefix). */
export async function ownerDirectoryKey(rawIdentifier: string): Promise<string> {
  const normalized = normalizeOwnerIdentifier(rawIdentifier);
  const full = await sha256Hex(`OWNER:${normalized}`);
  return full.slice(0, 32);
}

/** Matches Android OwnerCloudIdentifierUtil.syntheticAuthEmail exactly. */
export function syntheticOwnerAuthEmail(ownerCode: string): string {
  const clean = ownerCode
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9-]/g, '-')
    .replace(/^-+|-+$/g, '');
  return `${clean || 'owner'}@${SYNTHETIC_OWNER_DOMAIN}`;
}

export function isAdminEmailLike(raw: string): boolean {
  const lower = raw.trim().toLowerCase();
  return lower.includes('@') && !lower.endsWith(`@${SYNTHETIC_OWNER_DOMAIN}`);
}

export function sanitizeId(raw: string): string {
  const cleaned = raw.replace(/[^a-zA-Z0-9_-]/g, '_').slice(0, 120);
  return cleaned || 'id_0';
}

export function newUuid(prefix: string): string {
  const rand = crypto.randomUUID().replace(/-/g, '').slice(0, 10);
  return `${prefix}_${Date.now()}_${rand}`;
}

export function newOperationId(entityType: string, localId: number, version: number): string {
  const rand = crypto.randomUUID().replace(/-/g, '').slice(0, 8);
  return sanitizeId(`OP_${entityType}_${localId}_v${version}_${rand}`);
}

export function getOrCreateBrowserDeviceId(): string {
  const key = 'dairysphere_web_device_id';
  try {
    const existing = window.localStorage.getItem(key);
    if (existing && /^[a-zA-Z0-9_-]{8,64}$/.test(existing)) return existing;
    const next = sanitizeId(`WEB_${crypto.randomUUID().replace(/-/g, '').slice(0, 16)}`);
    window.localStorage.setItem(key, next);
    return next;
  } catch {
    return sanitizeId(`WEB_${crypto.randomUUID().replace(/-/g, '').slice(0, 16)}`);
  }
}

export function describeBrowserDevice(): { name: string; model: string; os: string } {
  const ua = navigator.userAgent || '';
  const browser = ua.includes('Edg/')
    ? 'Edge'
    : ua.includes('Chrome/')
      ? 'Chrome'
      : ua.includes('Firefox/')
        ? 'Firefox'
        : ua.includes('Safari/')
          ? 'Safari'
          : 'Browser';
  const os = ua.includes('Windows')
    ? 'Windows'
    : ua.includes('Mac OS')
      ? 'macOS'
      : ua.includes('Android')
        ? 'Android Web'
        : ua.includes('iPhone') || ua.includes('iPad')
          ? 'iOS Web'
          : ua.includes('Linux')
            ? 'Linux'
            : 'Web';
  return {
    name: `${browser} (${os})`.slice(0, 80),
    model: `${browser} Desktop/Mobile Web`.slice(0, 80),
    os: os.slice(0, 40),
  };
}

/** Neutralizes CSV formula injection (matches Android Phase 15 security rules + leading whitespace). */
export function escapeCsvCell(value: unknown): string {
  const str = String(value ?? '');
  const flattened = str.replace(/[\r\n]+/g, ' ');
  const neutralized = /^[\s]*[=+\-@\t\r]/.test(flattened) ? `'${flattened}` : flattened;
  return `"${neutralized.replace(/"/g, '""')}"`;
}

export function isValidDownloadUrl(url: string): boolean {
  try {
    const parsed = new URL(url);
    return parsed.protocol === 'https:';
  } catch {
    return false;
  }
}
