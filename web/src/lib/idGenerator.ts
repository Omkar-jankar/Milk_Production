const EPOCH_2020_MS = 1_577_836_800_000; // 2020-01-01T00:00:00Z
const RANDOM_MULTIPLIER = 1_000_000; // 6 decimal digits of random entropy per second
const BASE36_CHARS = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ';

function cryptoRandomUint32(): number {
  const g = globalThis as { crypto?: { getRandomValues?: (arr: Uint32Array) => Uint32Array } };
  if (g.crypto?.getRandomValues) {
    const arr = new Uint32Array(1);
    g.crypto.getRandomValues(arr);
    return arr[0];
  }
  return Math.floor(Math.random() * 0x1_0000_0000);
}

function randomDigits6(randomUint32: () => number): number {
  return randomUint32() % RANDOM_MULTIPLIER;
}

function randomBase36(length: number, randomUint32: () => number): string {
  let out = '';
  for (let i = 0; i < length; i += 1) {
    out += BASE36_CHARS[randomUint32() % BASE36_CHARS.length];
  }
  return out;
}

/**
 * Generates a collision-safe positive integer ID compatible with:
 * - JavaScript `Number.isSafeInteger` (<= 9,007,199,254,740,991)
 * - Firestore `int` (>= 1)
 * - Android Room `Long` (64-bit signed integer)
 *
 * Encodes seconds since 2020-01-01 (9 digits through year 2300+) multiplied by
 * 1,000,000 plus 6 crypto-random digits (~15 digits total).
 */
export function generateCollisionSafeNumericId(
  nowMillis: number = Date.now(),
  randomUint32: () => number = cryptoRandomUint32
): number {
  const secSince2020 = Math.max(1, Math.floor((nowMillis - EPOCH_2020_MS) / 1000));
  const suffix = randomDigits6(randomUint32);
  const candidate = secSince2020 * RANDOM_MULTIPLIER + suffix;
  if (!Number.isSafeInteger(candidate) || candidate <= 0) {
    return 1 + (randomUint32() % 1_000_000_000);
  }
  return candidate;
}

/**
 * Generates a collision-safe human-readable business code (e.g. `FS-W4K2M9A7P`).
 *
 * The `W` namespace prefix prevents natural-key collisions with Android's
 * sequential codes (`C001`, `FS-0001`, `PUR-0001`, `FP-0001`, `EXP-0001`,
 * `INC-0001`, `FD001`), and the base36 timestamp + random suffix prevents
 * collisions across concurrent Web tabs and sessions.
 */
export function generateCollisionSafeCode(
  prefix: string,
  nowMillis: number = Date.now(),
  randomUint32: () => number = cryptoRandomUint32
): string {
  const cleanPrefix = prefix.trim().toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 6) || 'ID';
  const timePart = Math.max(1, Math.floor((nowMillis - EPOCH_2020_MS) / 1000))
    .toString(36)
    .toUpperCase()
    .slice(-5);
  const randPart = randomBase36(4, randomUint32);
  return `${cleanPrefix}-W${timePart}${randPart}`;
}
