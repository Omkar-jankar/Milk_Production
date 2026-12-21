"use strict";

const {
  COLLECTION_ADMINS,
  COLLECTION_APP_CONFIG,
  DOC_ADMIN_PROVISIONING,
  COLLECTION_SERVER_LOCKS,
  ADMIN_CODE,
  ADMIN_ROLE,
  ProvisioningError,
} = require("./adminProvisioning");
const {
  EXISTING_ADMIN_UID_DEFAULT,
  DOC_ADMIN_SETUP_LOCK,
  validatePasswordStrength,
} = require("./adminCredentials");

const AUTH_METHOD_EMAIL_PASSWORD = "FIREBASE_AUTH_EMAIL_PASSWORD";

function assertMatchingEmailIfProvided(actualEmail, expectedEmail) {
  if (!expectedEmail || String(expectedEmail).trim().length === 0) return;
  const actual = String(actualEmail || "").trim().toLowerCase();
  const expected = String(expectedEmail).trim().toLowerCase();
  if (!actual || actual !== expected) {
    throw new ProvisioningError(
      "EXISTING_ADMIN_EMAIL_MISMATCH",
      403,
      "Existing Global Admin email does not match the expected Admin identity."
    );
  }
}

/**
 * Verifies the existing Global Admin in BOTH Firebase Auth and Firestore BEFORE
 * mutating the password. Preserves UID, email, custom claims, Admin Code, and doc.
 */
async function verifyExistingSparkAdminIdentity({
  db,
  auth,
  targetAdminUid = EXISTING_ADMIN_UID_DEFAULT,
  expectedEmail = null,
  expectedAdminCode = ADMIN_CODE,
}) {
  const cleanUid = String(targetAdminUid || "").trim();
  if (!cleanUid) {
    throw new ProvisioningError(
      "INVALID_ADMIN_UID",
      400,
      "Expected Global Admin UID is required."
    );
  }

  let userRecord;
  try {
    userRecord = await auth.getUser(cleanUid);
  } catch (err) {
    throw new ProvisioningError(
      "EXISTING_ADMIN_NOT_FOUND",
      404,
      "Existing Global Admin account was not found in Firebase Authentication."
    );
  }

  if (userRecord.disabled) {
    throw new ProvisioningError(
      "ACCOUNT_DISABLED",
      403,
      "Existing Global Admin Firebase Auth account is disabled."
    );
  }

  const claims = userRecord.customClaims || {};
  if (claims.admin !== true || claims.role !== ADMIN_ROLE) {
    throw new ProvisioningError(
      "MISSING_ADMIN_CLAIM",
      403,
      "Existing Global Admin account is missing verified admin=true and role=ADMIN custom claims."
    );
  }

  assertMatchingEmailIfProvided(userRecord.email, expectedEmail);

  const adminSnap = await db.collection(COLLECTION_ADMINS).doc(cleanUid).get();
  if (!adminSnap.exists) {
    throw new ProvisioningError(
      "EXISTING_ADMIN_NOT_FOUND",
      404,
      "Existing Global Admin Firestore profile (/admins/{uid}) was not found."
    );
  }

  const adminData = adminSnap.data() || {};
  if (
    adminData.uid !== cleanUid ||
    adminData.role !== ADMIN_ROLE ||
    adminData.status !== "ACTIVE" ||
    adminData.active !== true
  ) {
    throw new ProvisioningError(
      "EXISTING_ADMIN_INVALID",
      403,
      "Existing Global Admin Firestore profile is not ACTIVE."
    );
  }

  if (expectedAdminCode && adminData.adminCode && adminData.adminCode !== expectedAdminCode) {
    throw new ProvisioningError(
      "ADMIN_CODE_MISMATCH",
      403,
      "Existing Global Admin code does not match the expected Admin code."
    );
  }

  if (adminData.email && userRecord.email) {
    assertMatchingEmailIfProvided(userRecord.email, adminData.email);
  }

  return { userRecord, adminData };
}

/**
 * Pure Firebase Spark compatible one-time Admin password setup via Admin SDK CLI:
 * - Verifies existing Admin UID, email, custom claims, Admin Code, and ACTIVE doc.
 * - Rejects if `/server_locks/admin_setup` or `/app_config/admin_provisioning` is already locked.
 * - Updates password ONLY on the existing Auth user via `auth.updateUser(uid, { password })`.
 * - Never creates a second Admin user or modifies email, UID, claims, or Admin Code.
 * - Atomically writes permanent `/server_locks/admin_setup` and non-PII `/app_config/admin_provisioning`.
 */
async function setupSparkAdminPasswordCore({
  db,
  auth,
  serverTimestamp,
  targetAdminUid = EXISTING_ADMIN_UID_DEFAULT,
  expectedEmail = null,
  expectedAdminCode = ADMIN_CODE,
  password,
  confirmPassword,
  dryRun = false,
}) {
  const validatedPassword = validatePasswordStrength(password);
  if (typeof confirmPassword !== "string" || confirmPassword !== validatedPassword) {
    throw new ProvisioningError(
      "PASSWORD_MISMATCH",
      400,
      "Password and confirm password must match."
    );
  }

  const { userRecord, adminData } = await verifyExistingSparkAdminIdentity({
    db,
    auth,
    targetAdminUid,
    expectedEmail,
    expectedAdminCode,
  });

  const setupLockRef = db.collection(COLLECTION_SERVER_LOCKS).doc(DOC_ADMIN_SETUP_LOCK);
  const statusRef = db.collection(COLLECTION_APP_CONFIG).doc(DOC_ADMIN_PROVISIONING);

  const [preLockSnap, preStatusSnap] = await Promise.all([
    setupLockRef.get(),
    statusRef.get(),
  ]);
  const alreadyLocked =
    (preLockSnap.exists && preLockSnap.data() && preLockSnap.data().setupCompleted === true) ||
    (preStatusSnap.exists && preStatusSnap.data() && preStatusSnap.data().setupCompleted === true);

  if (alreadyLocked) {
    throw new ProvisioningError(
      "SETUP_ALREADY_LOCKED",
      409,
      "One-time Global Admin setup is already permanently completed and locked. Use --recovery-reset-password for password recovery."
    );
  }

  if (dryRun) {
    return {
      status: "DRY_RUN_READY",
      mode: AUTH_METHOD_EMAIL_PASSWORD,
      uid: userRecord.uid,
      adminCode: adminData.adminCode || ADMIN_CODE,
      setupCompleted: false,
    };
  }

  // Acquire an atomic in-progress reservation first so concurrent CLI runs cannot race updateUser.
  const nowTs = serverTimestamp();
  await db.runTransaction(async (tx) => {
    const [lockSnap, statusSnap, adminSnap] = await Promise.all([
      tx.get(setupLockRef),
      tx.get(statusRef),
      tx.get(db.collection(COLLECTION_ADMINS).doc(targetAdminUid)),
    ]);

    if (
      (lockSnap.exists && lockSnap.data() && lockSnap.data().setupCompleted === true) ||
      (statusSnap.exists && statusSnap.data() && statusSnap.data().setupCompleted === true)
    ) {
      throw new ProvisioningError(
        "SETUP_ALREADY_LOCKED",
        409,
        "One-time Global Admin setup is already permanently completed and locked."
      );
    }
    if (lockSnap.exists && lockSnap.data() && lockSnap.data().status === "IN_PROGRESS") {
      throw new ProvisioningError(
        "SETUP_IN_PROGRESS",
        409,
        "One-time Global Admin setup is already in progress."
      );
    }
    if (!adminSnap.exists || (adminSnap.data() || {}).status !== "ACTIVE" || (adminSnap.data() || {}).active !== true) {
      throw new ProvisioningError(
        "EXISTING_ADMIN_INVALID",
        403,
        "Existing Global Admin Firestore profile is no longer ACTIVE."
      );
    }

    tx.set(
      setupLockRef,
      {
        lockId: "ADMIN_CREDENTIAL_SETUP_SINGLETON",
        authMethod: AUTH_METHOD_EMAIL_PASSWORD,
        status: "IN_PROGRESS",
        setupCompleted: false,
        adminUid: userRecord.uid,
        adminCode: adminData.adminCode || ADMIN_CODE,
        updatedAt: nowTs,
      },
      { merge: false }
    );
  });

  // Update password strictly on the existing Firebase Auth UID (preserving email & custom claims).
  try {
    await auth.updateUser(userRecord.uid, { password: validatedPassword });
  } catch (err) {
    // Release reservation so developer can safely retry after fixing the transient Auth error.
    await db.runTransaction(async (tx) => {
      const snap = await tx.get(setupLockRef);
      if (snap.exists && snap.data() && snap.data().status === "IN_PROGRESS") {
        tx.delete(setupLockRef);
      }
    }).catch(() => {});
    throw err;
  }

  // Finalize permanent lock + strictly non-PII provisioning marker in one atomic transaction.
  const finishTs = serverTimestamp();
  await db.runTransaction(async (tx) => {
    const [lockSnap, statusSnap] = await Promise.all([
      tx.get(setupLockRef),
      tx.get(statusRef),
    ]);
    if (
      (lockSnap.exists && lockSnap.data() && lockSnap.data().setupCompleted === true) ||
      (statusSnap.exists && statusSnap.data() && statusSnap.data().setupCompleted === true)
    ) {
      throw new ProvisioningError(
        "SETUP_ALREADY_LOCKED",
        409,
        "One-time Global Admin setup is already permanently completed and locked."
      );
    }

    tx.set(
      setupLockRef,
      {
        lockId: "ADMIN_CREDENTIAL_SETUP_SINGLETON",
        authMethod: AUTH_METHOD_EMAIL_PASSWORD,
        status: "COMPLETED",
        setupCompleted: true,
        adminUid: userRecord.uid,
        adminCode: adminData.adminCode || ADMIN_CODE,
        completedAt: finishTs,
        updatedAt: finishTs,
      },
      { merge: false }
    );

    // Strictly non-PII public read marker (no UID, email, mobile, password, or hash).
    tx.set(
      statusRef,
      {
        provisioned: true,
        setupCompleted: true,
        schemaVersion: 2,
        updatedAt: finishTs,
      },
      { merge: false }
    );
  });

  return {
    status: "SETUP_COMPLETED",
    authMethod: AUTH_METHOD_EMAIL_PASSWORD,
    setupCompleted: true,
    uid: userRecord.uid,
    adminCode: adminData.adminCode || ADMIN_CODE,
    lockPermanent: true,
  };
}

/**
 * Explicit developer recovery reset for an already-locked Spark Global Admin.
 * Rotates Firebase Auth password via `auth.updateUser`, bumps `sessionVersion`,
 * revokes existing refresh tokens, and NEVER unlocks or resets initial setup.
 */
async function recoveryResetSparkAdminPasswordCore({
  db,
  auth,
  serverTimestamp,
  targetAdminUid = EXISTING_ADMIN_UID_DEFAULT,
  expectedEmail = null,
  expectedAdminCode = ADMIN_CODE,
  newPassword,
  confirmPassword,
  dryRun = false,
}) {
  const validatedPassword = validatePasswordStrength(newPassword);
  if (typeof confirmPassword !== "string" || confirmPassword !== validatedPassword) {
    throw new ProvisioningError(
      "PASSWORD_MISMATCH",
      400,
      "Password and confirm password must match."
    );
  }

  const { userRecord, adminData } = await verifyExistingSparkAdminIdentity({
    db,
    auth,
    targetAdminUid,
    expectedEmail,
    expectedAdminCode,
  });

  const setupLockRef = db.collection(COLLECTION_SERVER_LOCKS).doc(DOC_ADMIN_SETUP_LOCK);
  const statusRef = db.collection(COLLECTION_APP_CONFIG).doc(DOC_ADMIN_PROVISIONING);
  const adminRef = db.collection(COLLECTION_ADMINS).doc(targetAdminUid);

  const [lockSnap, statusSnap] = await Promise.all([setupLockRef.get(), statusRef.get()]);
  const isLocked =
    (lockSnap.exists && lockSnap.data() && lockSnap.data().setupCompleted === true) ||
    (statusSnap.exists && statusSnap.data() && statusSnap.data().setupCompleted === true);

  if (!isLocked) {
    throw new ProvisioningError(
      "SETUP_NOT_COMPLETED",
      409,
      "Initial one-time setup has not been completed yet. Run normal setup first."
    );
  }

  if (dryRun) {
    return {
      status: "DRY_RUN_RECOVERY_READY",
      uid: userRecord.uid,
      adminCode: adminData.adminCode || ADMIN_CODE,
      setupCompleted: true,
      setupLockPreserved: true,
    };
  }

  await auth.updateUser(userRecord.uid, { password: validatedPassword });

  let nextSessionVersion = 1;
  const nowTs = serverTimestamp();
  await db.runTransaction(async (tx) => {
    const [freshAdminSnap, freshLockSnap, freshStatusSnap] = await Promise.all([
      tx.get(adminRef),
      tx.get(setupLockRef),
      tx.get(statusRef),
    ]);
    if (!freshAdminSnap.exists) {
      throw new ProvisioningError(
        "EXISTING_ADMIN_NOT_FOUND",
        404,
        "Existing Global Admin Firestore profile was not found."
      );
    }
    const currentAdmin = freshAdminSnap.data() || {};
    nextSessionVersion = Number(currentAdmin.sessionVersion || 1) + 1;

    // Bump sessionVersion only; preserve UID, email, role, adminCode, status, and active fields.
    tx.set(
      adminRef,
      {
        ...currentAdmin,
        sessionVersion: nextSessionVersion,
        updatedAt: nowTs,
      },
      { merge: false }
    );

    // Explicitly preserve permanent setup lock (`setupCompleted: true`).
    const prevLock = freshLockSnap.exists ? freshLockSnap.data() || {} : {};
    tx.set(
      setupLockRef,
      {
        ...prevLock,
        lockId: "ADMIN_CREDENTIAL_SETUP_SINGLETON",
        authMethod: prevLock.authMethod || AUTH_METHOD_EMAIL_PASSWORD,
        status: "COMPLETED",
        setupCompleted: true,
        adminUid: userRecord.uid,
        adminCode: currentAdmin.adminCode || ADMIN_CODE,
        lastRecoveryResetAt: nowTs,
        updatedAt: nowTs,
      },
      { merge: false }
    );

    const prevStatus = freshStatusSnap.exists ? freshStatusSnap.data() || {} : {};
    tx.set(
      statusRef,
      {
        provisioned: true,
        setupCompleted: true,
        schemaVersion: Number(prevStatus.schemaVersion || 2),
        updatedAt: nowTs,
      },
      { merge: false }
    );
  });

  await auth.revokeRefreshTokens(userRecord.uid);

  return {
    status: "PASSWORD_RECOVERED",
    uid: userRecord.uid,
    adminCode: adminData.adminCode || ADMIN_CODE,
    sessionVersion: nextSessionVersion,
    setupCompleted: true,
    setupLockPreserved: true,
  };
}

module.exports = {
  AUTH_METHOD_EMAIL_PASSWORD,
  verifyExistingSparkAdminIdentity,
  setupSparkAdminPasswordCore,
  recoveryResetSparkAdminPasswordCore,
};
