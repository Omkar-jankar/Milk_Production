import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const webRoot = path.resolve(__dirname, '..');

interface HostingHeaderEntry {
  key: string;
  value: string;
}

interface HostingHeaderRule {
  source: string;
  headers: HostingHeaderEntry[];
}

interface HostingRewriteRule {
  source: string;
  destination?: string;
  function?: string;
  run?: unknown;
}

interface HostingConfig {
  hosting: {
    public: string;
    ignore: string[];
    rewrites: HostingRewriteRule[];
    headers: HostingHeaderRule[];
  };
}

function readWebFile(relPath: string): string {
  return fs.readFileSync(path.join(webRoot, relPath), 'utf8');
}

function loadHostingConfig(): HostingConfig {
  const raw = readWebFile('firebase.hosting.json');
  return JSON.parse(raw) as HostingConfig;
}

function findHeaderRule(config: HostingConfig, source: string): HostingHeaderRule | undefined {
  return config.hosting.headers.find((rule) => rule.source === source);
}

function findHeaderValue(rule: HostingHeaderRule | undefined, key: string): string | undefined {
  return rule?.headers.find((h) => h.key.toLowerCase() === key.toLowerCase())?.value;
}

function parseCspDirectives(csp: string): Map<string, string> {
  const map = new Map<string, string>();
  for (const part of csp.split(';')) {
    const trimmed = part.trim();
    if (!trimmed) continue;
    const spaceIdx = trimmed.indexOf(' ');
    if (spaceIdx === -1) {
      map.set(trimmed.toLowerCase(), '');
    } else {
      map.set(trimmed.slice(0, spaceIdx).toLowerCase(), trimmed.slice(spaceIdx + 1).trim());
    }
  }
  return map;
}

test('Phase 10.1: firebase.hosting.json uses dist, SPA fallback without Functions rewrites, and defense-in-depth ignores', () => {
  const config = loadHostingConfig();
  assert.equal(config.hosting.public, 'dist');

  assert.ok(Array.isArray(config.hosting.rewrites) && config.hosting.rewrites.length === 1);
  assert.deepEqual(config.hosting.rewrites[0], { source: '**', destination: '/index.html' });
  for (const rewrite of config.hosting.rewrites) {
    assert.equal(rewrite.function, undefined, 'Spark hosting config must not rewrite to Cloud Functions');
    assert.equal(rewrite.run, undefined, 'Spark hosting config must not rewrite to Cloud Run');
  }

  const requiredIgnores = [
    'firebase.hosting.json',
    '**/.env*',
    '**/*.map',
    '**/*.ts',
    '**/*.tsx',
    '**/*.test.*',
    'src/**',
    'tests/**',
    'package.json',
    'package-lock.json',
  ];
  for (const pattern of requiredIgnores) {
    assert.ok(config.hosting.ignore.includes(pattern), `Missing ignore glob: ${pattern}`);
  }
});

test('Phase 10.2: security headers include hardened CSP, HSTS, nosniff, Referrer-Policy, Permissions-Policy, and COOP', () => {
  const config = loadHostingConfig();
  const globalRule = findHeaderRule(config, '**');
  assert.ok(globalRule, 'Missing global ** header rule');

  const csp = findHeaderValue(globalRule, 'Content-Security-Policy');
  assert.ok(csp, 'Missing Content-Security-Policy header');
  const directives = parseCspDirectives(csp);

  assert.equal(directives.get('default-src'), "'self'");
  assert.equal(directives.get('script-src'), "'self'");
  assert.equal(directives.get('frame-ancestors'), "'none'");
  assert.equal(directives.get('object-src'), "'none'");
  assert.equal(directives.get('base-uri'), "'self'");
  assert.equal(directives.get('form-action'), "'self'");
  assert.ok(directives.has('upgrade-insecure-requests'), 'Missing upgrade-insecure-requests');

  const styleSrc = directives.get('style-src') ?? '';
  assert.ok(styleSrc.includes('https://fonts.googleapis.com'));
  const fontSrc = directives.get('font-src') ?? '';
  assert.ok(fontSrc.includes('https://fonts.gstatic.com'));
  const imgSrc = directives.get('img-src') ?? '';
  assert.ok(imgSrc.includes('blob:') && imgSrc.includes('data:'));

  const connectSrc = directives.get('connect-src') ?? '';
  for (const requiredOrigin of [
    "'self'",
    'https://*.googleapis.com',
    'https://*.firebasestorage.app',
    'https://identitytoolkit.googleapis.com',
    'https://securetoken.googleapis.com',
    'https://firestore.googleapis.com',
  ]) {
    assert.ok(connectSrc.includes(requiredOrigin), `connect-src missing ${requiredOrigin}`);
  }

  const hsts = findHeaderValue(globalRule, 'Strict-Transport-Security') ?? '';
  assert.match(hsts, /max-age=31536000/);
  assert.match(hsts, /includeSubDomains/);

  assert.equal(findHeaderValue(globalRule, 'X-Content-Type-Options'), 'nosniff');
  assert.equal(findHeaderValue(globalRule, 'Referrer-Policy'), 'strict-origin-when-cross-origin');
  assert.equal(findHeaderValue(globalRule, 'Cross-Origin-Opener-Policy'), 'same-origin-allow-popups');

  const permissionsPolicy = findHeaderValue(globalRule, 'Permissions-Policy') ?? '';
  for (const feature of ['camera=()', 'microphone=()', 'geolocation=()', 'payment=()', 'usb=()']) {
    assert.ok(permissionsPolicy.includes(feature), `Permissions-Policy missing ${feature}`);
  }
});

test('Phase 10.3: Cache-Control distinguishes un-fingerprinted static assets, fingerprinted /assets/**, and HTML entrypoints', () => {
  const config = loadHostingConfig();
  const staticIdx = config.hosting.headers.findIndex((r) => r.source === '**/*.@(png|jpg|jpeg|svg|webp|ico|woff2)');
  const assetsIdx = config.hosting.headers.findIndex((r) => r.source === '/assets/**');
  const rootIdx = config.hosting.headers.findIndex((r) => r.source === '/');
  const indexIdx = config.hosting.headers.findIndex((r) => r.source === '/index.html');

  assert.ok(staticIdx >= 0, 'Missing static asset Cache-Control rule');
  assert.ok(assetsIdx > staticIdx, '/assets/** must override generic static asset rule');
  assert.ok(rootIdx > assetsIdx, '/ rule must come after asset rules');
  assert.ok(indexIdx > assetsIdx, '/index.html rule must come after asset rules');

  const staticCache = findHeaderValue(config.hosting.headers[staticIdx], 'Cache-Control') ?? '';
  assert.ok(staticCache.includes('max-age=86400') && !staticCache.includes('immutable'));

  const assetsCache = findHeaderValue(config.hosting.headers[assetsIdx], 'Cache-Control') ?? '';
  assert.ok(assetsCache.includes('max-age=31536000') && assetsCache.includes('immutable'));

  assert.equal(
    findHeaderValue(config.hosting.headers[rootIdx], 'Cache-Control'),
    'no-cache, no-store, must-revalidate'
  );
  assert.equal(
    findHeaderValue(config.hosting.headers[indexIdx], 'Cache-Control'),
    'no-cache, no-store, must-revalidate'
  );
});

test('Phase 10.4: vite.config.ts disables sourcemaps and strips debugger statements with explicit target', () => {
  const viteConfig = readWebFile('vite.config.ts');
  assert.match(viteConfig, /sourcemap:\s*false/);
  assert.match(viteConfig, /drop:\s*\[\s*'debugger'\s*\]/);
  assert.match(viteConfig, /target:\s*'es2020'/);
});

test('Phase 10.5: .gitignore protects env files, sourcemaps, and key material', () => {
  const gitignoreLines = readWebFile('.gitignore')
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean);

  for (const entry of [
    '.env',
    '.env.*',
    '!.env.example',
    '*.map',
    '*.pem',
    '*.key',
    'service-account*.json',
    '*-credentials.json',
    'tsconfig.tsbuildinfo',
    '.firebase',
  ]) {
    assert.ok(gitignoreLines.includes(entry), `web/.gitignore missing ${entry}`);
  }
});

test('Phase 10.6: .env.example contains only public VITE_ variables and no private secret names', () => {
  const envLines = readWebFile('.env.example')
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line && !line.startsWith('#'));

  assert.ok(envLines.length > 0, '.env.example must list expected VITE_ keys');
  for (const line of envLines) {
    const [key] = line.split('=', 2);
    assert.ok(key.startsWith('VITE_'), `Non-VITE_ env key found in .env.example: ${key}`);
    assert.doesNotMatch(
      key,
      /(PRIVATE_KEY|CLIENT_SECRET|SERVICE_ACCOUNT|PASSWORD|ACCESS_TOKEN|ADMIN_TOKEN)/i,
      `Suspicious secret key name in .env.example: ${key}`
    );
  }
  assert.ok(envLines.some((line) => line.startsWith('VITE_EXPECTED_ADMIN_UID=')));
});

test('Phase 10.7: index.html has no inline scripts and sets strict-origin-when-cross-origin referrer policy', () => {
  const html = readWebFile('index.html');
  assert.match(html, /<meta\s+name="referrer"\s+content="strict-origin-when-cross-origin"\s*\/?>/i);

  const scriptTags = [...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)];
  assert.ok(scriptTags.length >= 1, 'Expected module entry script tag');
  for (const [, attrs, body] of scriptTags) {
    assert.match(attrs, /\bsrc=/i, 'All script tags in index.html must use external src (CSP script-src self)');
    assert.equal(body.trim(), '', 'Inline script bodies are disallowed under CSP script-src self');
  }
});
