#!/usr/bin/env node
"use strict";

const readline = require("node:readline");
const {
  ADMIN_CODE,
  DEFAULT_PROJECT_ID,
  DEFAULT_FIRESTORE_DATABASE_ID,
} = require("../lib/adminProvisioning");
const { EXISTING_ADMIN_UID_DEFAULT } = require("../lib/adminCredentials");
const {
  setupSparkAdminPasswordCore,
  recoveryResetSparkAdminPasswordCore,
  retryRecoveryRevocationCore,
} = require("../lib/sparkAdminPasswordSetup");

function parseArgs(argv) {
  const args = {
    dryRun: false,
    resumeInterruptedSetup: false,
    recoveryResetPassword: false,
    retryRevocation: false,
    sparkEmailPassword: true,
  };
  for (const token of argv) {
    if (token === "--dry-run") args.dryRun = true;
    else if (token === "--resume-interrupted-setup") args.resumeInterruptedSetup = true;
    else if (token === "--recovery-reset-password") args.recoveryResetPassword = true;
    else if (token === "--retry-revocation") args.retryRevocation = true;
    else if (token.startsWith("--uid=")) args.uid = token.slice("--uid=".length);
    else if (token.startsWith("--expected-email=")) args.expectedEmail = token.slice("--expected-email=".length);
    else if (token.startsWith("--expected-admin-code=")) args.expectedAdminCode = token.slice("--expected-admin-code=".length);
    else if (token.startsWith("--project=")) args.projectId = token.slice("--project=".length);
    else if (token.startsWith("--database=")) args.databaseId = token.slice("--database=".length);
    else if (
      token.startsWith("--password=") ||
      token.startsWith("--new-password=") ||
      token.startsWith("--confirm-password=")
    ) {
      throw new Error("Passing passwords via CLI arguments is forbidden. Use ADMIN_SETUP_PASSWORD env var or hidden terminal prompt.");
    }
  }

  const modeCount =
    (args.resumeInterruptedSetup ? 1 : 0) +
    (args.recoveryResetPassword ? 1 : 0) +
    (args.retryRevocation ? 1 : 0);
  if (modeCount > 1) {
    throw new Error(
      "Choose only one mode flag: --resume-interrupted-setup, --recovery-reset-password, or --retry-revocation."
    );
  }
  return args;
}

/**
 * Reads a secret from the terminal with echoed characters suppressed.
 * Never logs or prints the entered value.
 */
function promptHidden(promptText) {
  return new Promise((resolve, reject) => {
    if (!process.stdin.isTTY) {
      reject(new Error("No interactive TTY available. Supply ADMIN_SETUP_PASSWORD and ADMIN_SETUP_CONFIRM_PASSWORD via environment variables."));
      return;
    }
    const rl = readline.createInterface({
      input: process.stdin,
      output: process.stdout,
      terminal: true,
    });
    const originalWrite = rl._writeToOutput;
    rl._writeToOutput = function writeHidden(str) {
      if (str === "\n" || str === "\r\n" || str === "\r") {
        originalWrite.call(rl, str);
      } else if (rl.stdoutMuted) {
        originalWrite.call(rl, "");
      } else {
        originalWrite.call(rl, str);
      }
    };
    rl.stdoutMuted = false;
    rl.question(promptText, (answer) => {
      rl.stdoutMuted = false;
      rl.close();
      process.stdout.write("\n");
      resolve(answer);
    });
    rl.stdoutMuted = true;
  });
}

async function resolvePasswordsFromEnvOrPrompt() {
  let password = process.env.ADMIN_SETUP_PASSWORD || "";
  let confirmPassword = process.env.ADMIN_SETUP_CONFIRM_PASSWORD || "";

  if (!password) {
    password = await promptHidden("Enter Global Admin password (hidden): ");
    confirmPassword = await promptHidden("Confirm Global Admin password (hidden): ");
  } else if (!confirmPassword) {
    throw new Error("Set ADMIN_SETUP_CONFIRM_PASSWORD to match ADMIN_SETUP_PASSWORD.");
  }

  return { password, confirmPassword };
}

async function main() {
  const args = parseArgs(process.argv.slice(2));
  const projectId = args.projectId || process.env.GCLOUD_PROJECT || DEFAULT_PROJECT_ID;
  const databaseId =
    args.databaseId || process.env.FIRESTORE_DATABASE_ID || DEFAULT_FIRESTORE_DATABASE_ID;
  const targetAdminUid =
    args.uid || process.env.EXISTING_GLOBAL_ADMIN_UID || EXISTING_ADMIN_UID_DEFAULT;
  const expectedEmail =
    args.expectedEmail || process.env.EXISTING_GLOBAL_ADMIN_EMAIL || null;
  const expectedAdminCode =
    args.expectedAdminCode || process.env.EXISTING_GLOBAL_ADMIN_CODE || ADMIN_CODE;

  // Fail closed if caller passes a different UID than the expected singleton default unless explicitly overridden via env.
  if (targetAdminUid !== EXISTING_ADMIN_UID_DEFAULT && !process.env.ALLOW_NON_DEFAULT_ADMIN_UID) {
    throw new Error(
      `Refusing to operate on unexpected Admin UID (${targetAdminUid}). Expected ${EXISTING_ADMIN_UID_DEFAULT}.`
    );
  }

  // Dry-run and revocation-only retry never request or require password input.
  const needsPassword = !args.dryRun && !args.retryRevocation;
  const { password, confirmPassword } = needsPassword
    ? await resolvePasswordsFromEnvOrPrompt()
    : { password: null, confirmPassword: null };

  const { initializeApp, getApps } = require("firebase-admin/app");
  const { getAuth } = require("firebase-admin/auth");
  const { getFirestore, FieldValue } = require("firebase-admin/firestore");

  const app = getApps().length > 0 ? getApps()[0] : initializeApp({ projectId });
  const db = getFirestore(app, databaseId);
  const auth = getAuth(app);

  if (args.retryRevocation) {
    const result = await retryRecoveryRevocationCore({
      db,
      auth,
      serverTimestamp: () => FieldValue.serverTimestamp(),
      targetAdminUid,
      expectedEmail,
      expectedAdminCode,
      dryRun: args.dryRun,
    });
    console.log(JSON.stringify(result, null, 2));
    return;
  }

  if (args.recoveryResetPassword) {
    const result = await recoveryResetSparkAdminPasswordCore({
      db,
      auth,
      serverTimestamp: () => FieldValue.serverTimestamp(),
      targetAdminUid,
      expectedEmail,
      expectedAdminCode,
      newPassword: password,
      confirmPassword,
      dryRun: args.dryRun,
    });
    console.log(JSON.stringify(result, null, 2));
    return;
  }

  const result = await setupSparkAdminPasswordCore({
    db,
    auth,
    serverTimestamp: () => FieldValue.serverTimestamp(),
    targetAdminUid,
    expectedEmail,
    expectedAdminCode,
    password,
    confirmPassword,
    dryRun: args.dryRun,
    resumeInterruptedSetup: args.resumeInterruptedSetup,
  });
  console.log(JSON.stringify(result, null, 2));
}

if (require.main === module) {
  main().catch((err) => {
    console.error(err && err.message ? err.message : "Setup failed.");
    process.exitCode = 1;
  });
}

module.exports = { parseArgs };
