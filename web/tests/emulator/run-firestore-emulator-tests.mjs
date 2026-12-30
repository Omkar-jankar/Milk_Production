import { spawn } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const webRoot = path.resolve(__dirname, '..', '..');

const EMU_HOST = '127.0.0.1';
const EMU_PORT = Number(process.env.DAIRYSPHERE_EMULATOR_PORT || 8085);
const PROJECT_ID = 'demo-dairysphere-test';
const RULES_FIXTURE = path.join(__dirname, 'fixtures', 'firestore.rules.test-copy');
const DEFAULT_JAR = '/opt/firebase-emulators/cloud-firestore-emulator-v1.22.0.jar';
const EMU_JAR = process.env.FIRESTORE_EMULATOR_JAR || DEFAULT_JAR;

if (!fs.existsSync(EMU_JAR)) {
  console.error(
    `[emulator-runner] Missing Cloud Firestore Emulator JAR at "${EMU_JAR}".\n` +
      'Auth/Storage emulators are also not cached in this environment.\n' +
      'Refusing to fall back to production Firebase. Set FIRESTORE_EMULATOR_JAR or install Firebase Emulators.'
  );
  process.exit(1);
}

if (!fs.existsSync(RULES_FIXTURE)) {
  console.error(`[emulator-runner] Missing verbatim rules test fixture at "${RULES_FIXTURE}".`);
  process.exit(1);
}

async function waitForEmulator(url, timeoutMs = 20000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const res = await fetch(url);
      if (res.ok) return;
    } catch {
      // retry until ready
    }
    await new Promise((r) => setTimeout(r, 300));
  }
  throw new Error(`Firestore emulator did not become ready at ${url} within ${timeoutMs}ms.`);
}

async function main() {
  const emu = spawn(
    'java',
    [
      '-jar',
      EMU_JAR,
      '--host',
      EMU_HOST,
      '--port',
      String(EMU_PORT),
      '--project_id',
      PROJECT_ID,
      '--rules',
      RULES_FIXTURE,
    ],
    {
      stdio: ['ignore', 'pipe', 'pipe'],
    }
  );

  const logs = [];
  emu.stdout.on('data', (d) => logs.push(d.toString()));
  emu.stderr.on('data', (d) => logs.push(d.toString()));

  const stopEmulator = async () => {
    if (emu.exitCode !== null || emu.killed) return;
    emu.kill('SIGTERM');
    await new Promise((resolve) => {
      const timer = setTimeout(() => {
        if (emu.exitCode === null) emu.kill('SIGKILL');
        resolve();
      }, 4000);
      emu.once('exit', () => {
        clearTimeout(timer);
        resolve();
      });
    });
  };

  process.on('SIGINT', async () => {
    await stopEmulator();
    process.exit(130);
  });
  process.on('SIGTERM', async () => {
    await stopEmulator();
    process.exit(143);
  });

  try {
    await waitForEmulator(`http://${EMU_HOST}:${EMU_PORT}/`);
    console.log(
      `[emulator-runner] Firestore emulator ready at http://${EMU_HOST}:${EMU_PORT} (project=${PROJECT_ID}, rules=firestore.rules.test-copy)`
    );

    const testExitCode = await new Promise((resolve) => {
      const child = spawn(
        process.execPath,
        [
          '--experimental-strip-types',
          '--test',
          '--test-concurrency=1',
          path.join('tests', 'emulator', 'firestoreEmulator.test.ts'),
          path.join('tests', 'emulator', 'phase18RulesReview.test.ts'),
        ],
        {
          cwd: webRoot,
          stdio: 'inherit',
          env: {
            ...process.env,
            DAIRYSPHERE_USE_EMULATOR_TESTS: 'true',
            DAIRYSPHERE_FIRESTORE_EMULATOR_HOST: `${EMU_HOST}:${EMU_PORT}`,
            DAIRYSPHERE_EMULATOR_PROJECT_ID: PROJECT_ID,
          },
        }
      );
      child.on('exit', (code) => resolve(code ?? 1));
    });

    process.exitCode = testExitCode;
  } catch (err) {
    console.error('[emulator-runner] Failed:', err instanceof Error ? err.message : err);
    if (logs.length > 0) {
      console.error('[emulator-runner] Emulator logs:\n' + logs.slice(-20).join(''));
    }
    process.exitCode = 1;
  } finally {
    await stopEmulator();
    console.log('[emulator-runner] Firestore emulator stopped cleanly.');
  }
}

main();
