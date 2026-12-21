"use strict";

const { onRequest } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const { initializeApp, getApps } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const {
  DEFAULT_FIRESTORE_DATABASE_ID,
  ProvisioningError,
  verifyBootstrapSecret,
  verifyEmailAllowlist,
  provisionGlobalAdminCore,
  verifyAdminRequestCore,
  getProvisioningStatusCore,
} = require("./lib/adminProvisioning");

const REGION = "asia-southeast1";
const ADMIN_PROVISIONING_SECRET = defineSecret("ADMIN_PROVISIONING_SECRET");

function getFirebaseServices() {
  const app = getApps().length > 0 ? getApps()[0] : initializeApp();
  const databaseId = process.env.FIRESTORE_DATABASE_ID || DEFAULT_FIRESTORE_DATABASE_ID;
  const db = getFirestore(app, databaseId);
  const auth = getAuth(app);
  return { db, auth };
}

function extractBearerToken(req) {
  const header = req.get("Authorization") || "";
  if (!header.startsWith("Bearer ")) return null;
  const token = header.slice("Bearer ".length).trim();
  return token.length > 0 ? token : null;
}

function sendError(res, err) {
  if (err instanceof ProvisioningError) {
    res.status(err.httpStatus).json({
      error: err.code,
      message: err.message,
    });
    return;
  }
  console.error("Unhandled Admin backend error:", err && err.code ? err.code : "INTERNAL");
  res.status(500).json({
    error: "INTERNAL",
    message: "Internal server error while processing request.",
  });
}

/**
 * Developer-only one-time Global Admin provisioning endpoint.
 * Protected by:
 * - POST-only method check
 * - Server-side secret (`ADMIN_PROVISIONING_SECRET` via Secret Manager, min 32 chars)
 * - Developer email allowlist (`ALLOWED_ADMIN_PROVISION_EMAIL`)
 * - Atomic Firestore singleton lock transaction
 */
exports.provisionGlobalAdmin = onRequest(
  {
    region: REGION,
    secrets: [ADMIN_PROVISIONING_SECRET],
    invoker: "public",
    maxInstances: 2,
    timeoutSeconds: 30,
  },
  async (req, res) => {
    res.set("Cache-Control", "no-store");
    if (req.method !== "POST") {
      res.set("Allow", "POST").status(405).json({
        error: "METHOD_NOT_ALLOWED",
        message: "Only POST requests are permitted.",
      });
      return;
    }

    try {
      const providedSecret = req.get("X-Provisioning-Secret") || extractBearerToken(req);
      verifyBootstrapSecret(providedSecret, ADMIN_PROVISIONING_SECRET.value());

      const body = req.body && typeof req.body === "object" ? req.body : {};
      verifyEmailAllowlist(body.email, process.env.ALLOWED_ADMIN_PROVISION_EMAIL);

      const { db, auth } = getFirebaseServices();
      const result = await provisionGlobalAdminCore({
        db,
        auth,
        serverTimestamp: () => FieldValue.serverTimestamp(),
        input: {
          email: body.email,
          adminName: body.adminName,
          mobileNumber: body.mobileNumber,
          password: body.password,
        },
        syncClaimsOnly: body.syncClaimsOnly === true,
      });

      res.status(result.status === "PROVISIONED" ? 201 : 200).json(result);
    } catch (err) {
      sendError(res, err);
    }
  }
);

/**
 * Server-side verification endpoint confirming a caller's Firebase ID token is valid,
 * unrevoked, carries `admin: true && role: "ADMIN"` custom claims, and matches an
 * active `/admins/{uid}` document in the named Firestore database.
 */
exports.verifyAdminClaim = onRequest(
  {
    region: REGION,
    invoker: "public",
    maxInstances: 10,
    timeoutSeconds: 15,
  },
  async (req, res) => {
    res.set("Cache-Control", "no-store");
    if (req.method !== "GET" && req.method !== "POST") {
      res.set("Allow", "GET, POST").status(405).json({
        error: "METHOD_NOT_ALLOWED",
        message: "Only GET or POST requests are permitted.",
      });
      return;
    }

    try {
      const idToken = extractBearerToken(req);
      const { db, auth } = getFirebaseServices();
      const requiredVersion =
        req.body && typeof req.body === "object" ? req.body.sessionVersion || null : null;
      const verified = await verifyAdminRequestCore({
        db,
        auth,
        idToken,
        requiredSessionVersion: requiredVersion,
      });
      res.status(200).json(verified);
    } catch (err) {
      sendError(res, err);
    }
  }
);

/**
 * Returns non-PII Global Admin provisioning status (`{ provisioned: boolean }`).
 * Requires any valid signed-in Firebase ID token to prevent unauthenticated probing.
 */
exports.getAdminProvisioningStatus = onRequest(
  {
    region: REGION,
    invoker: "public",
    maxInstances: 10,
    timeoutSeconds: 10,
  },
  async (req, res) => {
    res.set("Cache-Control", "no-store");
    if (req.method !== "GET") {
      res.set("Allow", "GET").status(405).json({
        error: "METHOD_NOT_ALLOWED",
        message: "Only GET requests are permitted.",
      });
      return;
    }

    try {
      const idToken = extractBearerToken(req);
      if (!idToken) {
        throw new ProvisioningError("UNAUTHENTICATED", 401, "Missing Firebase ID token.");
      }
      const { db, auth } = getFirebaseServices();
      await auth.verifyIdToken(idToken, true);
      const status = await getProvisioningStatusCore({ db });
      res.status(200).json(status);
    } catch (err) {
      if (err && err.code && String(err.code).startsWith("auth/")) {
        sendError(
          res,
          new ProvisioningError("UNAUTHENTICATED", 401, "Invalid or revoked Firebase ID token.")
        );
        return;
      }
      sendError(res, err);
    }
  }
);
