"use strict";

const crypto = require("node:crypto");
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
const LOCK_ID = "ADMIN_CREDENTIAL_SETUP_SINGLETON";
const PUBLIC_SCHEMA_VERSION = 2;

function newOperationId() {
  return crypto.randomUUID();
}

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

function isPermanentLockActive(lockData, statusData) {
  return (
    (lockData && lockData.setupCompleted === true) ||
    (statusData && statusData.setupCompleted === true)
  );
}

function nextSafeSessionVersion(rawVersion) {
  if (Number.isInteger(rawVersion) && rawVersion >= 1) {
    return rawVersion + 1;
  }
  return 2;
}

function buildNonPiiPublicStatus(ts, existingStatusData) {
  const schemaVersion =
    existingStatusData &&
    Number.isInteger(existingStatusData.schemaVersion) &&
    existingStatusData.schemaVersion >= PUBLIC_SCHEMA_VERSION
      ? existingStatusData.schemaVersion
      : PUBLIC_SCHEMA_VERSION;
  return {
    provisioned: true,
    setupCompleted: true,
    schemaVersion,
    updatedAt: ts,
  };
}

/**
 * Verifies the existing Global Admin in BOTH Firebase Auth and Firestore BEFORE
 * mutating any credential or lock state. Preserves UID, email, custom claims,
 * Admin Code, and Firestore profile document.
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
 * - Supports passwordless `--dry-run` identity + lock-state validation.
 * - Reserves an atomic `IN_PROGRESS` lock with unique `operationId` and exact `adminUid`.
 * - Updates password ONLY on the existing Auth user via `auth.updateUser(uid, { password })`.
 * - Never creates a second Admin user or modifies email, UID, claims, or Admin Code.
 * - Never stores passwords, hashes, or sensitive secrets in Firestore.
 * - If final Firestore commit fails after Auth update succeeds, transitions lock best-effort to
 *   `AWAITING_FINALIZATION` (keeping `setupCompleted: false`) so only the exact same Admin UID
 *   can safely resume via `resumeInterruptedSetup: true` (`--resume-interrupted-setup`).
 * - Completed lock (`setupCompleted: true`) is permanent and never reset, deleted, or downgraded.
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
  resumeInterruptedSetup = false,
}) {
  let validatedPassword = null;
  if (!dryRun) {
    validatedPassword = validatePasswordStrength(password);
    if (typeof confirmPassword !== "string" || confirmPassword !== validatedPassword) {
      throw new ProvisioningError(
        "PASSWORD_MISMATCH",
        400,
        "Password and confirm password must match."
      );
    }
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

  const [preLockSnap, preStatusSnap] = await Promise.all([
    setupLockRef.get(),
    statusRef.get(),
  ]);
  const preLockData = preLockSnap.exists ? preLockSnap.data() || {} : null;
  const preStatusData = preStatusSnap.exists ? preStatusSnap.data() || {} : null;

  if (isPermanentLockActive(preLockData, preStatusData)) {
    throw new ProvisioningError(
      "SETUP_ALREADY_LOCKED",
      409,
      "One-time Global Admin setup is already permanently completed and locked. Use --recovery-reset-password for password recovery."
    );
  }

  if (preLockData && preLockData.adminUid && preLockData.adminUid !== userRecord.uid) {
    throw new ProvisioningError(
      "LOCK_OWNER_MISMATCH",
      403,
      "Existing interrupted setup lock belongs to a different UID. Refusing to take over setup."
    );
  }

  if (dryRun) {
    const hasInterrupted =
      preLockData &&
      (preLockData.status === "IN_PROGRESS" || preLockData.status === "AWAITING_FINALIZATION");
    if (hasInterrupted) {
      return {
        status: "DRY_RUN_INTERRUPTED_RESUMABLE",
        mode: AUTH_METHOD_EMAIL_PASSWORD,
        lockStatus: preLockData.status,
        resumeInProgress: preLockData.resumeInProgress === true,
        uid: userRecord.uid,
        adminCode: adminData.adminCode || ADMIN_CODE,
        setupCompleted: false,
      };
    }
    if (resumeInterruptedSetup) {
      throw new ProvisioningError(
        "NO_INTERRUPTED_SETUP",
        409,
        "No interrupted setup lock exists. Run normal initial setup without --resume-interrupted-setup."
      );
    }
    return {
      status: "DRY_RUN_READY",
      mode: AUTH_METHOD_EMAIL_PASSWORD,
      lockStatus: "UNLOCKED",
      uid: userRecord.uid,
      adminCode: adminData.adminCode || ADMIN_CODE,
      setupCompleted: false,
    };
  }

  const operationId = newOperationId();
  const nowTs = serverTimestamp();

  // Acquire either an initial IN_PROGRESS lock or an exclusive resume lease on an interrupted lock.
  await db.runTransaction(async (tx) => {
    const [lockSnap, statusSnap, adminSnap] = await Promise.all([
      tx.get(setupLockRef),
      tx.get(statusRef),
      tx.get(adminRef),
    ]);
    const lockData = lockSnap.exists ? lockSnap.data() || {} : null;
    const statusData = statusSnap.exists ? statusSnap.data() || {} : null;

    if (isPermanentLockActive(lockData, statusData)) {
      throw new ProvisioningError(
        "SETUP_ALREADY_LOCKED",
        409,
        "One-time Global Admin setup is already permanently completed and locked."
      );
    }
    if (
      !adminSnap.exists ||
      (adminSnap.data() || {}).uid !== userRecord.uid ||
      (adminSnap.data() || {}).role !== ADMIN_ROLE ||
      (adminSnap.data() || {}).status !== "ACTIVE" ||
      (adminSnap.data() || {}).active !== true
    ) {
      throw new ProvisioningError(
        "EXISTING_ADMIN_INVALID",
        403,
        "Existing Global Admin Firestore profile is no longer ACTIVE."
      );
    }

    if (resumeInterruptedSetup) {
      if (!lockData) {
        throw new ProvisioningError(
          "NO_INTERRUPTED_SETUP",
          409,
          "No interrupted setup lock exists. Run normal initial setup without --resume-interrupted-setup."
        );
      }
      if (lockData.adminUid !== userRecord.uid) {
        throw new ProvisioningError(
          "LOCK_OWNER_MISMATCH",
          403,
          "Existing interrupted setup lock belongs to a different UID. Refusing to take over setup."
        );
      }
      if (
        lockData.status !== "AWAITING_FINALIZATION" &&
        lockData.status !== "IN_PROGRESS"
      ) {
        throw new ProvisioningError(
          "SETUP_STATE_INVALID",
          409,
          "Interrupted setup lock is in an unexpected state. Inspect manually before proceeding."
        );
      }
      if (lockData.resumeInProgress === true) {
        throw new ProvisioningError(
          "SETUP_RESUME_IN_PROGRESS",
          409,
          "Another resume attempt is already in progress for this interrupted setup."
        );
      }

      tx.set(
        setupLockRef,
        {
          ...lockData,
          lockId: LOCK_ID,
          authMethod: AUTH_METHOD_EMAIL_PASSWORD,
          setupCompleted: false,
          adminUid: userRecord.uid,
          adminCode: adminData.adminCode || ADMIN_CODE,
          resumeInProgress: true,
          resumeOperationId: operationId,
          resumeStartedAt: nowTs,
          updatedAt: nowTs,
        },
        { merge: false }
      );
      return;
    }

    // Normal initial setup must NOT overwrite an existing IN_PROGRESS or AWAITING_FINALIZATION lock.
    if (lockData) {
      if (lockData.adminUid && lockData.adminUid !== userRecord.uid) {
        throw new ProvisioningError(
          "LOCK_OWNER_MISMATCH",
          403,
          "Existing setup lock belongs to a different UID. Refusing to proceed."
        );
      }
      if (lockData.status === "AWAITING_FINALIZATION") {
        throw new ProvisioningError(
          "SETUP_AWAITING_FINALIZATION",
          409,
          "A previous setup attempt updated Firebase Auth but failed before finalization. Rerun with --resume-interrupted-setup."
        );
      }
      if (lockData.status === "IN_PROGRESS") {
        throw new ProvisioningError(
          "SETUP_IN_PROGRESS",
          409,
          "One-time Global Admin setup is already in progress. If a previous run crashed, verify no setup process is running and rerun with --resume-interrupted-setup."
        );
      }
      throw new ProvisioningError(
        "SETUP_STATE_INVALID",
        409,
        "Setup lock is in an unexpected state. Inspect manually before proceeding."
      );
    }

    tx.set(
      setupLockRef,
      {
        lockId: LOCK_ID,
        authMethod: AUTH_METHOD_EMAIL_PASSWORD,
        status: "IN_PROGRESS",
        setupCompleted: false,
        adminUid: userRecord.uid,
        adminCode: adminData.adminCode || ADMIN_CODE,
        operationId,
        resumeInProgress: false,
        startedAt: nowTs,
        updatedAt: nowTs,
      },
      { merge: false }
    );
  });

  // Update password strictly on the existing Firebase Auth UID (preserving email & custom claims).
  // During resume we intentionally re-apply the developer-provided password rather than assuming
  // the interrupted Auth write succeeded.
  try {
    await auth.updateUser(userRecord.uid, { password: validatedPassword });
  } catch (err) {
    await db
      .runTransaction(async (tx) => {
        const snap = await tx.get(setupLockRef);
        if (!snap.exists) return;
        const current = snap.data() || {};
        if (current.setupCompleted === true) return;
        if (current.adminUid !== userRecord.uid) return;

        if (resumeInterruptedSetup) {
          if (current.resumeOperationId === operationId) {
            tx.set(
              setupLockRef,
              {
                ...current,
                resumeInProgress: false,
                resumeOperationId: null,
                updatedAt: serverTimestamp(),
              },
              { merge: false }
            );
          }
        } else if (
          current.status === "IN_PROGRESS" &&
          current.operationId === operationId
        ) {
          // Only release the reservation owned by this failed non-resume attempt.
          tx.delete(setupLockRef);
        }
      })
      .catch(() => {});
    throw err;
  }

  // Finalize permanent lock + strictly non-PII provisioning marker in one atomic transaction.
  const finishTs = serverTimestamp();
  try {
    await db.runTransaction(async (tx) => {
      const [lockSnap, statusSnap] = await Promise.all([
        tx.get(setupLockRef),
        tx.get(statusRef),
      ]);
      const lockData = lockSnap.exists ? lockSnap.data() || {} : null;
      const statusData = statusSnap.exists ? statusSnap.data() || {} : null;

      if (isPermanentLockActive(lockData, statusData)) {
        throw new ProvisioningError(
          "SETUP_ALREADY_LOCKED",
          409,
          "One-time Global Admin setup is already permanently completed and locked."
        );
      }
      if (!lockData || lockData.adminUid !== userRecord.uid) {
        throw new ProvisioningError(
          "LOCK_OWNER_MISMATCH",
          403,
          "Setup lock ownership changed before finalization. Aborting."
        );
      }
      const expectedOwnerMatch = resumeInterruptedSetup
        ? lockData.resumeOperationId === operationId
        : lockData.operationId === operationId;
      if (!expectedOwnerMatch) {
        throw new ProvisioningError(
          "SETUP_LOCK_LEASE_LOST",
          409,
          "Setup lock lease was superseded before finalization."
        );
      }

      tx.set(
        setupLockRef,
        {
          lockId: LOCK_ID,
          authMethod: AUTH_METHOD_EMAIL_PASSWORD,
          status: "COMPLETED",
          setupCompleted: true,
          adminUid: userRecord.uid,
          adminCode: adminData.adminCode || ADMIN_CODE,
          operationId: lockData.operationId || operationId,
          resumeInProgress: false,
          resumedFromInterrupted: resumeInterruptedSetup === true,
          completedAt: finishTs,
          updatedAt: finishTs,
        },
        { merge: false }
      );

      // Strictly non-PII public read marker (no UID, email, mobile, Admin Code, password, or hash).
      tx.set(statusRef, buildNonPiiPublicStatus(finishTs, statusData), { merge: false });
    });
  } catch (err) {
    // Preserve interrupted lock state so ONLY this exact Admin UID can safely resume.
    // Never delete or mark setupCompleted=true on finalization failure.
    if (err instanceof ProvisioningError && err.code === "SETUP_ALREADY_LOCKED") {
      throw err;
    }
    await db
      .runTransaction(async (tx) => {
        const snap = await tx.get(setupLockRef);
        if (!snap.exists) return;
        const current = snap.data() || {};
        if (current.setupCompleted === true) return;
        if (current.adminUid !== userRecord.uid) return;
        const matchesLease = resumeInterruptedSetup
          ? current.resumeOperationId === operationId
          : current.operationId === operationId;
        if (!matchesLease) return;

        tx.set(
          setupLockRef,
          {
            ...current,
            status: "AWAITING_FINALIZATION",
            setupCompleted: false,
            authUpdated: true,
            resumeInProgress: false,
            resumeOperationId: null,
            updatedAt: serverTimestamp(),
          },
          { merge: false }
        );
      })
      .catch(() => {});

    throw new ProvisioningError(
      "FINALIZATION_FAILED",
      503,
      "Firebase Auth password update succeeded, but finalizing the permanent Firestore lock failed. Rerun with --resume-interrupted-setup using the same Admin UID."
    );
  }

  return {
    status: resumeInterruptedSetup ? "SETUP_RESUMED_AND_COMPLETED" : "SETUP_COMPLETED",
    authMethod: AUTH_METHOD_EMAIL_PASSWORD,
    setupCompleted: true,
    uid: userRecord.uid,
    adminCode: adminData.adminCode || ADMIN_CODE,
    lockPermanent: true,
    resumedFromInterrupted: resumeInterruptedSetup === true,
  };
}

/**
 * Retries ONLY refresh-token revocation after a recovery reset whose Auth password update
 * and Firestore sessionVersion increment already succeeded. Never modifies password,
 * never bumps sessionVersion, and never unlocks initial setup.
 */
async function retryRecoveryRevocationCore({
  db,
  auth,
  serverTimestamp,
  targetAdminUid = EXISTING_ADMIN_UID_DEFAULT,
  expectedEmail = null,
  expectedAdminCode = ADMIN_CODE,
  dryRun = false,
}) {
  const { userRecord, adminData } = await verifyExistingSparkAdminIdentity({
    db,
    auth,
    targetAdminUid,
    expectedEmail,
    expectedAdminCode,
  });

  const setupLockRef = db.collection(COLLECTION_SERVER_LOCKS).doc(DOC_ADMIN_SETUP_LOCK);
  const statusRef = db.collection(COLLECTION_APP_CONFIG).doc(DOC_ADMIN_PROVISIONING);

  const [lockSnap, statusSnap] = await Promise.all([setupLockRef.get(), statusRef.get()]);
  const lockData = lockSnap.exists ? lockSnap.data() || {} : null;
  const statusData = statusSnap.exists ? statusSnap.data() || {} : null;

  if (!isPermanentLockActive(lockData, statusData)) {
    throw new ProvisioningError(
      "SETUP_NOT_COMPLETED",
      409,
      "Initial one-time setup has not been completed yet."
    );
  }
  if (lockData && lockData.adminUid && lockData.adminUid !== userRecord.uid) {
    throw new ProvisioningError(
      "LOCK_OWNER_MISMATCH",
      403,
      "Permanent setup lock belongs to a different UID."
    );
  }

  if (dryRun) {
    return {
      status: "DRY_RUN_REVOCATION_RETRY_READY",
      uid: userRecord.uid,
      adminCode: adminData.adminCode || ADMIN_CODE,
      recoveryStatus: (lockData && lockData.recoveryStatus) || "COMPLETED",
      sessionVersion: Number(adminData.sessionVersion || 1),
      setupCompleted: true,
      setupLockPreserved: true,
    };
  }

  const operationId = newOperationId();
  await db.runTransaction(async (tx) => {
    const freshLockSnap = await tx.get(setupLockRef);
    const prevLock = freshLockSnap.exists ? freshLockSnap.data() || {} : {};
    if (prevLock.recoveryInProgress === true) {
      throw new ProvisioningError(
        "RECOVERY_IN_PROGRESS",
        409,
        "Another recovery or revocation operation is currently in progress."
      );
    }
    tx.set(
      setupLockRef,
      {
        ...prevLock,
        lockId: LOCK_ID,
        authMethod: prevLock.authMethod || AUTH_METHOD_EMAIL_PASSWORD,
        status: "COMPLETED",
        setupCompleted: true,
        adminUid: userRecord.uid,
        adminCode: adminData.adminCode || ADMIN_CODE,
        recoveryInProgress: true,
        recoveryOperationId: operationId,
        updatedAt: serverTimestamp(),
      },
      { merge: false }
    );
  });

  try {
    await auth.revokeRefreshTokens(userRecord.uid);
  } catch (err) {
    await db
      .runTransaction(async (tx) => {
        const snap = await tx.get(setupLockRef);
        const prevLock = snap.exists ? snap.data() || {} : {};
        if (prevLock.recoveryOperationId !== operationId) return;
        tx.set(
          setupLockRef,
          {
            ...prevLock,
            status: "COMPLETED",
            setupCompleted: true,
            recoveryInProgress: false,
            recoveryOperationId: null,
            recoveryStatus: "REVOCATION_PENDING",
            updatedAt: serverTimestamp(),
          },
          { merge: false }
        );
      })
      .catch(() => {});

    throw new ProvisioningError(
      "REVOCATION_PENDING",
      503,
      "Refresh-token revocation failed again. Permanent setup lock and sessionVersion remain intact; rerun with --retry-revocation."
    );
  }

  const nowTs = serverTimestamp();
  await db
    .runTransaction(async (tx) => {
      const [freshLockSnap, freshStatusSnap] = await Promise.all([
        tx.get(setupLockRef),
        tx.get(statusRef),
      ]);
      const prevLock = freshLockSnap.exists ? freshLockSnap.data() || {} : {};
      const prevStatus = freshStatusSnap.exists ? freshStatusSnap.data() || {} : null;
      tx.set(
        setupLockRef,
        {
          ...prevLock,
          lockId: LOCK_ID,
          authMethod: prevLock.authMethod || AUTH_METHOD_EMAIL_PASSWORD,
          status: "COMPLETED",
          setupCompleted: true,
          adminUid: userRecord.uid,
          adminCode: adminData.adminCode || ADMIN_CODE,
          recoveryInProgress: false,
          recoveryOperationId: null,
          recoveryStatus: "COMPLETED",
          revocationPendingForSessionVersion: null,
          lastRevokedAt: nowTs,
          updatedAt: nowTs,
        },
        { merge: false }
      );
      tx.set(statusRef, buildNonPiiPublicStatus(nowTs, prevStatus), { merge: false });
    })
    .catch(() => {});

  return {
    status: "REVOCATION_COMPLETED",
    uid: userRecord.uid,
    adminCode: adminData.adminCode || ADMIN_CODE,
    sessionVersion: Number(adminData.sessionVersion || 1),
    setupCompleted: true,
    setupLockPreserved: true,
  };
}

/**
 * Explicit developer recovery reset for an already-locked Spark Global Admin.
 * Rotates Firebase Auth password via `auth.updateUser`, safely increments `sessionVersion`,
 * preserves permanent `setupCompleted: true` lock, and revokes existing refresh tokens.
 * Tracks `recoveryStatus` (`UPDATING_AUTH`, `FIRESTORE_PENDING`, `REVOCATION_PENDING`, `COMPLETED`)
 * so every partial failure is recoverable without unlocking initial setup or corrupting sessionVersion.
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
  let validatedPassword = null;
  if (!dryRun) {
    validatedPassword = validatePasswordStrength(newPassword);
    if (typeof confirmPassword !== "string" || confirmPassword !== validatedPassword) {
      throw new ProvisioningError(
        "PASSWORD_MISMATCH",
        400,
        "Password and confirm password must match."
      );
    }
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
  const preLockData = lockSnap.exists ? lockSnap.data() || {} : null;
  const preStatusData = statusSnap.exists ? statusSnap.data() || {} : null;

  if (!isPermanentLockActive(preLockData, preStatusData)) {
    throw new ProvisioningError(
      "SETUP_NOT_COMPLETED",
      409,
      "Initial one-time setup has not been completed yet. Run normal setup first."
    );
  }
  if (preLockData && preLockData.adminUid && preLockData.adminUid !== userRecord.uid) {
    throw new ProvisioningError(
      "LOCK_OWNER_MISMATCH",
      403,
      "Permanent setup lock belongs to a different UID. Refusing recovery reset."
    );
  }

  if (dryRun) {
    return {
      status: "DRY_RUN_RECOVERY_READY",
      uid: userRecord.uid,
      adminCode: adminData.adminCode || ADMIN_CODE,
      recoveryStatus: (preLockData && preLockData.recoveryStatus) || "COMPLETED",
      recoveryInProgress: preLockData ? preLockData.recoveryInProgress === true : false,
      sessionVersion: Number(adminData.sessionVersion || 1),
      setupCompleted: true,
      setupLockPreserved: true,
    };
  }

  const operationId = newOperationId();
  const reserveTs = serverTimestamp();
  await db.runTransaction(async (tx) => {
    const [freshLockSnap, freshStatusSnap, freshAdminSnap] = await Promise.all([
      tx.get(setupLockRef),
      tx.get(statusRef),
      tx.get(adminRef),
    ]);
    const lockData = freshLockSnap.exists ? freshLockSnap.data() || {} : {};
    const statusData = freshStatusSnap.exists ? freshStatusSnap.data() || {} : null;

    if (!isPermanentLockActive(lockData, statusData)) {
      throw new ProvisioningError(
        "SETUP_NOT_COMPLETED",
        409,
        "Initial one-time setup has not been completed yet."
      );
    }
    if (lockData.adminUid && lockData.adminUid !== userRecord.uid) {
      throw new ProvisioningError(
        "LOCK_OWNER_MISMATCH",
        403,
        "Permanent setup lock belongs to a different UID."
      );
    }
    if (!freshAdminSnap.exists || (freshAdminSnap.data() || {}).status !== "ACTIVE" || (freshAdminSnap.data() || {}).active !== true) {
      throw new ProvisioningError(
        "EXISTING_ADMIN_INVALID",
        403,
        "Existing Global Admin Firestore profile is no longer ACTIVE."
      );
    }
    if (lockData.recoveryInProgress === true) {
      throw new ProvisioningError(
        "RECOVERY_IN_PROGRESS",
        409,
        "Another recovery password reset is currently in progress."
      );
    }

    tx.set(
      setupLockRef,
      {
        ...lockData,
        lockId: LOCK_ID,
        authMethod: lockData.authMethod || AUTH_METHOD_EMAIL_PASSWORD,
        status: "COMPLETED",
        setupCompleted: true,
        adminUid: userRecord.uid,
        adminCode: adminData.adminCode || ADMIN_CODE,
        recoveryInProgress: true,
        recoveryOperationId: operationId,
        recoveryStatus: "UPDATING_AUTH",
        recoveryStartedAt: reserveTs,
        updatedAt: reserveTs,
      },
      { merge: false }
    );
  });

  // Step 1: Rotate Firebase Auth password on the exact existing Admin UID.
  try {
    await auth.updateUser(userRecord.uid, { password: validatedPassword });
  } catch (err) {
    await db
      .runTransaction(async (tx) => {
        const snap = await tx.get(setupLockRef);
        const lockData = snap.exists ? snap.data() || {} : {};
        if (lockData.recoveryOperationId !== operationId) return;
        const fallbackStatus =
          lockData.revocationPendingForSessionVersion != null
            ? "REVOCATION_PENDING"
            : "AUTH_UPDATE_FAILED";
        tx.set(
          setupLockRef,
          {
            ...lockData,
            status: "COMPLETED",
            setupCompleted: true,
            recoveryInProgress: false,
            recoveryOperationId: null,
            recoveryStatus: fallbackStatus,
            updatedAt: serverTimestamp(),
          },
          { merge: false }
        );
      })
      .catch(() => {});
    throw err;
  }

  // Step 2: Atomically increment sessionVersion and preserve permanent lock.
  let nextSessionVersion = 2;
  const nowTs = serverTimestamp();
  try {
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
      nextSessionVersion = nextSafeSessionVersion(currentAdmin.sessionVersion);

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
          lockId: LOCK_ID,
          authMethod: prevLock.authMethod || AUTH_METHOD_EMAIL_PASSWORD,
          status: "COMPLETED",
          setupCompleted: true,
          adminUid: userRecord.uid,
          adminCode: currentAdmin.adminCode || ADMIN_CODE,
          recoveryInProgress: true,
          recoveryOperationId: operationId,
          recoveryStatus: "REVOCATION_PENDING",
          revocationPendingForSessionVersion: nextSessionVersion,
          lastRecoveryResetAt: nowTs,
          updatedAt: nowTs,
        },
        { merge: false }
      );

      const prevStatus = freshStatusSnap.exists ? freshStatusSnap.data() || {} : null;
      tx.set(statusRef, buildNonPiiPublicStatus(nowTs, prevStatus), { merge: false });
    });
  } catch (err) {
    // Best-effort clear recoveryInProgress so retry can safely reconcile Firestore + revocation.
    await db
      .runTransaction(async (tx) => {
        const snap = await tx.get(setupLockRef);
        const lockData = snap.exists ? snap.data() || {} : {};
        if (lockData.recoveryOperationId !== operationId) return;
        tx.set(
          setupLockRef,
          {
            ...lockData,
            status: "COMPLETED",
            setupCompleted: true,
            recoveryInProgress: false,
            recoveryOperationId: null,
            recoveryStatus: "FIRESTORE_PENDING",
            updatedAt: serverTimestamp(),
          },
          { merge: false }
        );
      })
      .catch(() => {});

    throw new ProvisioningError(
      "RECOVERY_FIRESTORE_PENDING",
      503,
      "Firebase Auth password was updated, but updating sessionVersion in Firestore failed. Permanent setup lock remains intact; rerun --recovery-reset-password to reconcile."
    );
  }

  // Step 3: Revoke existing Firebase refresh tokens.
  try {
    await auth.revokeRefreshTokens(userRecord.uid);
  } catch (err) {
    await db
      .runTransaction(async (tx) => {
        const snap = await tx.get(setupLockRef);
        const lockData = snap.exists ? snap.data() || {} : {};
        if (lockData.recoveryOperationId !== operationId) return;
        tx.set(
          setupLockRef,
          {
            ...lockData,
            status: "COMPLETED",
            setupCompleted: true,
            recoveryInProgress: false,
            recoveryOperationId: null,
            recoveryStatus: "REVOCATION_PENDING",
            revocationPendingForSessionVersion: nextSessionVersion,
            updatedAt: serverTimestamp(),
          },
          { merge: false }
        );
      })
      .catch(() => {});

    throw new ProvisioningError(
      "REVOCATION_PENDING",
      503,
      "Password reset and Firestore sessionVersion update succeeded, but refresh-token revocation failed. Rerun with --retry-revocation to finish without changing the password or sessionVersion."
    );
  }

  // Step 4: Mark recovery completed (permanent setup lock stays COMPLETED / setupCompleted: true).
  const doneTs = serverTimestamp();
  await db
    .runTransaction(async (tx) => {
      const snap = await tx.get(setupLockRef);
      const lockData = snap.exists ? snap.data() || {} : {};
      if (lockData.recoveryOperationId !== operationId) return;
      tx.set(
        setupLockRef,
        {
          ...lockData,
          status: "COMPLETED",
          setupCompleted: true,
          recoveryInProgress: false,
          recoveryOperationId: null,
          recoveryStatus: "COMPLETED",
          revocationPendingForSessionVersion: null,
          lastRevokedAt: doneTs,
          updatedAt: doneTs,
        },
        { merge: false }
      );
    })
    .catch(() => {});

  return {
    status: "PASSWORD_RECOVERED",
    uid: userRecord.uid,
    adminCode: adminData.adminCode || ADMIN_CODE,
    sessionVersion: nextSessionVersion,
    recoveryStatus: "COMPLETED",
    setupCompleted: true,
    setupLockPreserved: true,
  };
}

module.exports = {
  AUTH_METHOD_EMAIL_PASSWORD,
  verifyExistingSparkAdminIdentity,
  setupSparkAdminPasswordCore,
  recoveryResetSparkAdminPasswordCore,
  retryRecoveryRevocationCore,
};
