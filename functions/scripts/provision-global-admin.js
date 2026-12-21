#!/usr/bin/env node
"use strict";

/**
 * Trusted developer-controlled CLI to provision the single Global Admin in Firebase Auth
 * and Firestore using Application Default Credentials (no hardcoded keys or passwords).
 *
 * Usage:
 *   export GOOGLE_APPLICATION_CREDENTIALS="/path/to/service-account.json"   # or use gcloud ADC
 *   export ALLOWED_ADMIN_PROVISION_EMAIL="your-admin@example.com"
 *   # Optional (omit for Google Sign-In-only Admin):
 *   # export INITIAL_ADMIN_PASSWORD="StrongPasswordHere"
 *
 *   node scripts/provision-global-admin.js --dry-run
 *   node scripts/provision-global-admin.js --email="your-admin@example.com" --name="Global Admin" --mobile="9876543210"
 *   node scripts/provision-global-admin.js --email="your-admin@example.com" --name="Global Admin" --mobile="9876543210" --sync-claims-only
 */

const { initializeApp, applicationDefault } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const {
  DEFAULT_PROJECT_ID,
  DEFAULT_FIRESTORE_DATABASE_ID,
  COLLECTION_ADMINS,
  COLLECTION_SERVER_LOCKS,
  DOC_GLOBAL_ADMIN_LOCK,
  validateProvisionInput,
  verifyEmailAllowlist,
  provisionGlobalAdminCore,
  getProvisioningStatusCore,
} = require("../lib/adminProvisioning");

function parseArgs(argv) {
  const args = { dryRun: false, syncClaimsOnly: false };
  for (const token of argv) {
    if (token === "--dry-run") {
      args.dryRun = true;
    } else if (token === "--sync-claims-only") {
      args.syncClaimsOnly = true;
    } else if (token.startsWith("--email=")) {
      args.email = token.slice("--email=".length);
    } else if (token.startsWith("--name=")) {
      args.name = token.slice("--name=".length);
    } else if (token.startsWith("--mobile=")) {
      args.mobile = token.slice("--mobile=".length);
    } else if (token.startsWith("--project=")) {
      args.projectId = token.slice("--project=".length);
    } else if (token.startsWith("--database=")) {
      args.databaseId = token.slice("--database=".length);
    } else if (token === "--help" || token === "-h") {
      args.help = true;
    }
  }
  return args;
}

function printUsage() {
  console.log(
    [
      "Usage:",
      "  node scripts/provision-global-admin.js --dry-run",
      "  node scripts/provision-global-admin.js --email=<email> --name=<name> --mobile=<10-digit>",
      "  Optional env vars:",
      "    GOOGLE_APPLICATION_CREDENTIALS  Path to service account JSON (or use gcloud ADC)",
      "    ALLOWED_ADMIN_PROVISION_EMAIL   Allowlisted admin email (required for live write)",
      "    INITIAL_ADMIN_PASSWORD          Optional password (omit for Google Sign-In only)",
      "    FIREBASE_PROJECT_ID             Defaults to project configured in google-services.json",
      "    FIRESTORE_DATABASE_ID           Defaults to named project Firestore database",
    ].join("\n")
  );
}

async function main() {
  const args = parseArgs(process.argv.slice(2));
  if (args.help) {
    printUsage();
    return;
  }

  const projectId = args.projectId || process.env.FIREBASE_PROJECT_ID || DEFAULT_PROJECT_ID;
  const databaseId =
    args.databaseId || process.env.FIRESTORE_DATABASE_ID || DEFAULT_FIRESTORE_DATABASE_ID;

  const app = initializeApp({
    credential: applicationDefault(),
    projectId,
  });
  const db = getFirestore(app, databaseId);
  const auth = getAuth(app);

  if (args.dryRun) {
    const status = await getProvisioningStatusCore({ db });
    const lockSnap = await db.collection(COLLECTION_SERVER_LOCKS).doc(DOC_GLOBAL_ADMIN_LOCK).get();
    const adminsSnap = await db.collection(COLLECTION_ADMINS).limit(2).get();
    console.log(
      JSON.stringify(
        {
          mode: "DRY_RUN",
          projectId,
          databaseId,
          provisionedFlag: status.provisioned,
          lockExists: lockSnap.exists,
          lockStatus: lockSnap.exists ? lockSnap.data().status : null,
          existingAdminDocCount: adminsSnap.size,
        },
        null,
        2
      )
    );
    return;
  }

  const email = args.email || process.env.ADMIN_EMAIL;
  const adminName = args.name || process.env.ADMIN_NAME || "Global Admin";
  const mobileNumber = args.mobile || process.env.ADMIN_MOBILE;
  const password = process.env.INITIAL_ADMIN_PASSWORD || null;

  verifyEmailAllowlist(email, process.env.ALLOWED_ADMIN_PROVISION_EMAIL);
  const validated = validateProvisionInput({ email, adminName, mobileNumber, password });

  const result = await provisionGlobalAdminCore({
    db,
    auth,
    serverTimestamp: () => FieldValue.serverTimestamp(),
    input: validated,
    syncClaimsOnly: args.syncClaimsOnly,
  });

  console.log(
    JSON.stringify(
      {
        status: result.status,
        projectId,
        databaseId,
        uid: result.uid,
        adminCode: result.adminCode,
        preservedExistingUser: result.preservedExistingUser,
        claimVersion: result.claimVersion || 1,
      },
      null,
      2
    )
  );
}

main().catch((err) => {
  console.error(`Provisioning aborted [${err.code || "ERROR"}]: ${err.message}`);
  process.exit(1);
});
