"use strict";

const crypto = require("node:crypto");

const DEFAULT_PROJECT_ID = "gen-lang-client-0197597636";
const DEFAULT_FIRESTORE_DATABASE_ID =
  "ai-studio-android-omkardai-465a6b70-39e7-478b-af2f-d73d19fe8744";

const COLLECTION_ADMINS = "admins";
const COLLECTION_APP_CONFIG = "app_config";
const DOC_ADMIN_PROVISIONING = "admin_provisioning";
const COLLECTION_SERVER_LOCKS = "server_locks";
const DOC_GLOBAL_ADMIN_LOCK = "global_admin";

const ADMIN_CODE = "ADM-001";
const ADMIN_ROLE = "ADMIN";
const ADMIN_CLAIM_VERSION = 1;
const MIN_BOOTSTRAP_SECRET_LENGTH = 32;

class ProvisioningError extends Error {
  constructor(code, httpStatus, message) {
    super(message);
    this.name = "ProvisioningError";
    this.code = code;
    this.httpStatus = httpStatus;
  }
}

function normalizeEmail(raw) {
  return String(raw || "").trim().toLowerCase();
}

function isValidEmail(raw) {
  const email = normalizeEmail(raw);
  return (
    email.length >= 5 &&
    email.length <= 254 &&
    /^[a-z0-9._%+\-]+@[a-z0-9.\-]+\.[a-z]{2,}$/.test(email)
  );
}

function normalizeMobileNumber(raw) {
  const digits = String(raw || "").replace(/\D/g, "");
  if (digits.length === 12 && digits.startsWith("91")) {
    return digits.slice(2);
  }
  if (digits.length === 11 && digits.startsWith("0")) {
    return digits.slice(1);
  }
  return digits;
}

function isValidMobileNumber(raw) {
  return /^[6-9][0-9]{9}$/.test(normalizeMobileNumber(raw));
}

function validateProvisionInput(input) {
  const email = normalizeEmail(input && input.email);
  const adminName = String((input && input.adminName) || "").trim();
  const mobileNumber = normalizeMobileNumber(input && input.mobileNumber);
  const password =
    input && typeof input.password === "string" && input.password.length > 0
      ? input.password
      : null;

  if (!isValidEmail(email)) {
    throw new ProvisioningError(
      "INVALID_ARGUMENT",
      400,
      "A valid Global Admin email address is required."
    );
  }
  if (adminName.length < 2 || adminName.length > 80) {
    throw new ProvisioningError(
      "INVALID_ARGUMENT",
      400,
      "Admin name must be between 2 and 80 characters."
    );
  }
  if (!isValidMobileNumber(mobileNumber)) {
    throw new ProvisioningError(
      "INVALID_ARGUMENT",
      400,
      "A valid 10-digit Indian mobile number is required."
    );
  }
  if (password !== null && (password.length < 8 || password.length > 128)) {
    throw new ProvisioningError(
      "INVALID_ARGUMENT",
      400,
      "If provided, password must be between 8 and 128 characters."
    );
  }

  return { email, adminName, mobileNumber, password };
}

function sha256Buffer(value) {
  return crypto.createHash("sha256").update(String(value), "utf8").digest();
}

/**
 * Constant-time verification of the developer-controlled provisioning secret.
 * Fails closed when the server secret is unset, empty, or shorter than 32 characters.
 */
function verifyBootstrapSecret(providedSecret, configuredSecret) {
  if (
    typeof configuredSecret !== "string" ||
    configuredSecret.trim().length < MIN_BOOTSTRAP_SECRET_LENGTH
  ) {
    throw new ProvisioningError(
      "MISCONFIGURED_SECRET",
      503,
      "Server-side ADMIN_PROVISIONING_SECRET is not configured safely."
    );
  }
  if (typeof providedSecret !== "string" || providedSecret.trim().length === 0) {
    throw new ProvisioningError(
      "UNAUTHENTICATED",
      401,
      "Missing provisioning authorization credential."
    );
  }
  const providedDigest = sha256Buffer(providedSecret.trim());
  const expectedDigest = sha256Buffer(configuredSecret.trim());
  if (!crypto.timingSafeEqual(providedDigest, expectedDigest)) {
    throw new ProvisioningError(
      "PERMISSION_DENIED",
      403,
      "Invalid provisioning authorization credential."
    );
  }
  return true;
}

/**
 * Enforces that only the developer-allowlisted email can be provisioned as Global Admin.
 * Fails closed if the allowlist environment variable is unset or empty.
 */
function verifyEmailAllowlist(email, allowlistRaw) {
  const normalizedTarget = normalizeEmail(email);
  const allowed = String(allowlistRaw || "")
    .split(",")
    .map((entry) => normalizeEmail(entry))
    .filter((entry) => entry.length > 0);

  if (allowed.length === 0) {
    throw new ProvisioningError(
      "MISCONFIGURED_ALLOWLIST",
      503,
      "Server-side ALLOWED_ADMIN_PROVISION_EMAIL is not configured."
    );
  }
  if (!allowed.includes(normalizedTarget)) {
    throw new ProvisioningError(
      "PERMISSION_DENIED",
      403,
      "The requested email is not authorized for Global Admin provisioning."
    );
  }
  return true;
}

/**
 * Atomically provisions the single Global Admin using Firebase Admin SDK.
 * Guarantees:
 * - At most one Global Admin can ever exist (even under concurrent requests).
 * - Never resets or overwrites an existing Admin's password, claims, or documents.
 * - Keeps `/app_config/admin_provisioning` strictly non-PII.
 */
async function provisionGlobalAdminCore({
  db,
  auth,
  serverTimestamp,
  input,
  syncClaimsOnly = false,
}) {
  const validated = validateProvisionInput(input);
  const lockRef = db.collection(COLLECTION_SERVER_LOCKS).doc(DOC_GLOBAL_ADMIN_LOCK);
  const statusRef = db.collection(COLLECTION_APP_CONFIG).doc(DOC_ADMIN_PROVISIONING);
  const adminsCol = db.collection(COLLECTION_ADMINS);
  const reservationToken = crypto.randomUUID();
  const nowTs = serverTimestamp();

  // Recovery mode: finish claim assignment if a prior run committed docs but failed setting claims.
  if (syncClaimsOnly) {
    const lockSnap = await lockRef.get();
    if (!lockSnap.exists) {
      throw new ProvisioningError(
        "NOT_FOUND",
        404,
        "No pending Global Admin reservation found."
      );
    }
    const lockData = lockSnap.data() || {};
    if (lockData.status !== "CLAIM_SYNC_PENDING" || !lockData.adminUid) {
      throw new ProvisioningError(
        "ALREADY_EXISTS",
        409,
        "Global Admin is already active; existing claims and credentials were preserved."
      );
    }
    const existingUser = await auth.getUser(lockData.adminUid);
    if (normalizeEmail(existingUser.email) !== validated.email) {
      throw new ProvisioningError(
        "PERMISSION_DENIED",
        403,
        "Email does not match the pending Global Admin record."
      );
    }
    const claims = {
      ...(existingUser.customClaims || {}),
      admin: true,
      role: ADMIN_ROLE,
      adminCode: ADMIN_CODE,
      adminClaimVersion: ADMIN_CLAIM_VERSION,
    };
    await auth.setCustomUserClaims(existingUser.uid, claims);
    await db.runTransaction(async (tx) => {
      const current = await tx.get(lockRef);
      if (!current.exists || current.data().status !== "CLAIM_SYNC_PENDING") {
        throw new ProvisioningError("ALREADY_EXISTS", 409, "Global Admin lock already finalized.");
      }
      tx.set(
        lockRef,
        { ...current.data(), status: "ACTIVE", updatedAt: serverTimestamp() },
        { merge: false }
      );
    });
    return {
      status: "CLAIM_SYNCED",
      uid: existingUser.uid,
      adminCode: ADMIN_CODE,
      email: validated.email,
      preservedExistingUser: true,
    };
  }

  // Step 1: Atomically reserve the singleton lock BEFORE touching Firebase Auth.
  await db.runTransaction(async (tx) => {
    const [lockSnap, statusSnap, existingAdminsSnap] = await Promise.all([
      tx.get(lockRef),
      tx.get(statusRef),
      tx.get(adminsCol.limit(1)),
    ]);

    if (lockSnap.exists) {
      throw new ProvisioningError(
        "ALREADY_EXISTS",
        409,
        "Global Admin is already provisioned or being provisioned. Existing account preserved."
      );
    }
    if (statusSnap.exists && statusSnap.data() && statusSnap.data().provisioned === true) {
      throw new ProvisioningError(
        "ALREADY_EXISTS",
        409,
        "Global Admin provisioning is already locked. Duplicate creation is forbidden."
      );
    }
    if (!existingAdminsSnap.empty) {
      throw new ProvisioningError(
        "ALREADY_EXISTS",
        409,
        "An Admin record already exists in Firestore. Duplicate creation is forbidden."
      );
    }

    tx.create(lockRef, {
      lockId: "GLOBAL_ADMIN_SINGLETON",
      status: "RESERVING",
      reservationToken,
      adminCode: ADMIN_CODE,
      createdAt: nowTs,
      updatedAt: nowTs,
    });
  });

  // Step 2: Resolve or create the Firebase Auth identity WITHOUT resetting existing credentials.
  let userRecord = null;
  let preservedExistingUser = false;

  try {
    try {
      userRecord = await auth.getUserByEmail(validated.email);
      preservedExistingUser = true;
      if (userRecord.disabled) {
        throw new ProvisioningError(
          "FAILED_PRECONDITION",
          409,
          "Existing Firebase Auth user is disabled. Enable it manually before provisioning."
        );
      }
      const existingClaims = userRecord.customClaims || {};
      if (existingClaims.role && existingClaims.role !== ADMIN_ROLE) {
        throw new ProvisioningError(
          "FAILED_PRECONDITION",
          409,
          "Existing Firebase Auth user already has a non-admin role claim."
        );
      }
    } catch (err) {
      if (err instanceof ProvisioningError) throw err;
      if (err && err.code === "auth/user-not-found") {
        const createPayload = {
          email: validated.email,
          displayName: validated.adminName,
          emailVerified: false,
          disabled: false,
        };
        // Omit password for Google Sign-In-only Admin provisioning; never hardcode a password.
        if (validated.password !== null) {
          createPayload.password = validated.password;
        }
        userRecord = await auth.createUser(createPayload);
      } else {
        throw err;
      }
    }

    // Step 3: Atomically commit /admins/{uid}, lock doc, and non-PII /app_config/admin_provisioning.
    const adminRef = adminsCol.doc(userRecord.uid);
    const commitTs = serverTimestamp();

    await db.runTransaction(async (tx) => {
      const [lockSnap, statusSnap, existingAdminSnap] = await Promise.all([
        tx.get(lockRef),
        tx.get(statusRef),
        tx.get(adminsCol.limit(1)),
      ]);

      if (
        !lockSnap.exists ||
        lockSnap.data().status !== "RESERVING" ||
        lockSnap.data().reservationToken !== reservationToken
      ) {
        throw new ProvisioningError(
          "ALREADY_EXISTS",
          409,
          "Global Admin reservation is no longer owned by this request."
        );
      }
      if (statusSnap.exists && statusSnap.data() && statusSnap.data().provisioned === true) {
        throw new ProvisioningError(
          "ALREADY_EXISTS",
          409,
          "Global Admin provisioning is already locked."
        );
      }
      if (!existingAdminSnap.empty) {
        throw new ProvisioningError(
          "ALREADY_EXISTS",
          409,
          "An Admin record already exists in Firestore."
        );
      }

      tx.create(adminRef, {
        uid: userRecord.uid,
        role: ADMIN_ROLE,
        adminCode: ADMIN_CODE,
        adminName: validated.adminName,
        email: validated.email,
        mobileNumber: validated.mobileNumber,
        status: "ACTIVE",
        active: true,
        sessionVersion: 1,
        authProvider: "FIREBASE_AUTH",
        createdAt: commitTs,
        updatedAt: commitTs,
      });

      tx.set(
        lockRef,
        {
          lockId: "GLOBAL_ADMIN_SINGLETON",
          status: "CLAIM_SYNC_PENDING",
          adminUid: userRecord.uid,
          adminCode: ADMIN_CODE,
          reservationToken,
          createdAt: lockSnap.data().createdAt || commitTs,
          updatedAt: commitTs,
        },
        { merge: false }
      );

      // Strictly non-PII status flag readable by signed-in clients.
      tx.set(statusRef, {
        provisioned: true,
        schemaVersion: 1,
        updatedAt: commitTs,
      });
    });
  } catch (err) {
    // Release our RESERVING lock cleanly if Step 2/3 failed before commit.
    await db
      .runTransaction(async (tx) => {
        const current = await tx.get(lockRef);
        if (
          current.exists &&
          current.data().status === "RESERVING" &&
          current.data().reservationToken === reservationToken
        ) {
          tx.delete(lockRef);
        }
      })
      .catch(() => {});
    throw err;
  }

  // Step 4: Assign server-issued custom claims and mark lock ACTIVE.
  try {
    const updatedClaims = {
      ...(userRecord.customClaims || {}),
      admin: true,
      role: ADMIN_ROLE,
      adminCode: ADMIN_CODE,
      adminClaimVersion: ADMIN_CLAIM_VERSION,
    };
    await auth.setCustomUserClaims(userRecord.uid, updatedClaims);
    await db.runTransaction(async (tx) => {
      const current = await tx.get(lockRef);
      if (
        current.exists &&
        current.data().adminUid === userRecord.uid &&
        current.data().reservationToken === reservationToken
      ) {
        tx.set(
          lockRef,
          { ...current.data(), status: "ACTIVE", updatedAt: serverTimestamp() },
          { merge: false }
        );
      }
    });
  } catch (claimErr) {
    // Keep CLAIM_SYNC_PENDING lock intact so duplicate admins cannot be created.
    throw new ProvisioningError(
      "CLAIM_SYNC_PENDING",
      500,
      "Admin document committed, but custom claim sync failed. Re-run with --sync-claims-only."
    );
  }

  return {
    status: "PROVISIONED",
    uid: userRecord.uid,
    adminCode: ADMIN_CODE,
    email: validated.email,
    preservedExistingUser,
    claimVersion: ADMIN_CLAIM_VERSION,
  };
}

/**
 * Verifies a Firebase ID token (with revocation check), server-issued Admin custom claims,
 * and the active server-provisioned `/admins/{uid}` document.
 */
async function verifyAdminRequestCore({
  db,
  auth,
  idToken,
  requiredSessionVersion = null,
}) {
  if (typeof idToken !== "string" || idToken.trim().length === 0) {
    throw new ProvisioningError("UNAUTHENTICATED", 401, "Missing Firebase ID token.");
  }

  let decoded;
  try {
    decoded = await auth.verifyIdToken(idToken.trim(), true);
  } catch (err) {
    throw new ProvisioningError(
      "UNAUTHENTICATED",
      401,
      "Invalid, expired, or revoked Firebase ID token."
    );
  }

  if (decoded.admin !== true || decoded.role !== ADMIN_ROLE) {
    throw new ProvisioningError(
      "PERMISSION_DENIED",
      403,
      "Verified Global Admin custom claim is required."
    );
  }

  const adminSnap = await db.collection(COLLECTION_ADMINS).doc(decoded.uid).get();
  if (!adminSnap.exists) {
    throw new ProvisioningError(
      "PERMISSION_DENIED",
      403,
      "Global Admin profile document does not exist."
    );
  }

  const data = adminSnap.data() || {};
  if (
    data.uid !== decoded.uid ||
    data.role !== ADMIN_ROLE ||
    data.status !== "ACTIVE" ||
    data.active !== true
  ) {
    throw new ProvisioningError(
      "PERMISSION_DENIED",
      403,
      "Global Admin account is not active."
    );
  }

  if (
    requiredSessionVersion !== null &&
    Number(requiredSessionVersion) > 0 &&
    Number(data.sessionVersion) !== Number(requiredSessionVersion)
  ) {
    throw new ProvisioningError(
      "SESSION_REVOKED",
      401,
      "Admin session version has been invalidated."
    );
  }

  return {
    authorized: true,
    uid: decoded.uid,
    adminCode: data.adminCode || ADMIN_CODE,
    adminName: data.adminName || "Global Admin",
    email: data.email || decoded.email || "",
    mobileNumber: data.mobileNumber || "",
    sessionVersion: Number(data.sessionVersion || 1),
    claimVersion: Number(decoded.adminClaimVersion || 1),
  };
}

/**
 * Returns strictly non-PII provisioning status from `/app_config/admin_provisioning`.
 */
async function getProvisioningStatusCore({ db }) {
  const snap = await db.collection(COLLECTION_APP_CONFIG).doc(DOC_ADMIN_PROVISIONING).get();
  const data = snap.exists ? snap.data() || {} : {};
  return {
    provisioned: data.provisioned === true,
    schemaVersion: Number(data.schemaVersion || 1),
  };
}

module.exports = {
  DEFAULT_PROJECT_ID,
  DEFAULT_FIRESTORE_DATABASE_ID,
  COLLECTION_ADMINS,
  COLLECTION_APP_CONFIG,
  DOC_ADMIN_PROVISIONING,
  COLLECTION_SERVER_LOCKS,
  DOC_GLOBAL_ADMIN_LOCK,
  ADMIN_CODE,
  ADMIN_ROLE,
  ADMIN_CLAIM_VERSION,
  MIN_BOOTSTRAP_SECRET_LENGTH,
  ProvisioningError,
  normalizeEmail,
  isValidEmail,
  normalizeMobileNumber,
  isValidMobileNumber,
  validateProvisionInput,
  verifyBootstrapSecret,
  verifyEmailAllowlist,
  provisionGlobalAdminCore,
  verifyAdminRequestCore,
  getProvisioningStatusCore,
};
