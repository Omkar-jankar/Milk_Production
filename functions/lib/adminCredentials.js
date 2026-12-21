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

const EXISTING_ADMIN_UID_DEFAULT = "h9K4s20x5LOQ9tOHUBxreDj9GZU2";
const COLLECTION_ADMIN_CREDENTIALS = "admin_credentials";
const COLLECTION_ADMIN_USER_IDS = "admin_user_ids";
const COLLECTION_ADMIN_RATE_LIMITS = "admin_auth_rate_limits";
const DOC_ADMIN_SETUP_LOCK = "admin_setup";

const MIN_SETUP_CODE_LENGTH = 24;
const PASSWORD_ALGO = "scrypt-v1";
const SCRYPT_PARAMS = Object.freeze({ N: 16384, r: 8, p: 1, keylen: 64 });
const SALT_BYTES = 32;

const MAX_FAILED_ATTEMPTS = 5;
const BASE_LOCKOUT_MILLIS = 15 * 60 * 1000;
const MAX_LOCKOUT_MILLIS = 60 * 60 * 1000;
const IP_BURST_LIMIT = 20;
const IP_BURST_WINDOW_MILLIS = 15 * 60 * 1000;

const RESERVED_USER_ID_PREFIXES = ["own-", "cust-"];

// Per-process random dummy material for constant-work timing mitigation on unknown User IDs.
const DUMMY_SALT_HEX = crypto.randomBytes(SALT_BYTES).toString("hex");
const DUMMY_HASH_HEX = crypto
  .scryptSync(crypto.randomBytes(32).toString("hex"), Buffer.from(DUMMY_SALT_HEX, "hex"), SCRYPT_PARAMS.keylen, {
    N: SCRYPT_PARAMS.N,
    r: SCRYPT_PARAMS.r,
    p: SCRYPT_PARAMS.p,
    maxmem: 32 * 1024 * 1024,
  })
  .toString("hex");

function normalizeUserId(raw) {
  return String(raw || "").trim().toLowerCase();
}

function validateUserId(raw) {
  const display = String(raw || "").trim();
  const normalized = display.toLowerCase();
  if (display.length < 4 || display.length > 32) {
    throw new ProvisioningError(
      "INVALID_USER_ID",
      400,
      "User ID must be between 4 and 32 characters."
    );
  }
  if (!/^[a-zA-Z0-9][a-zA-Z0-9._-]{3,31}$/.test(display)) {
    throw new ProvisioningError(
      "INVALID_USER_ID",
      400,
      "User ID may only contain letters, numbers, dots, underscores, or hyphens and must start with a letter or number."
    );
  }
  if (RESERVED_USER_ID_PREFIXES.some((prefix) => normalized.startsWith(prefix))) {
    throw new ProvisioningError(
      "RESERVED_USER_ID",
      400,
      "This User ID prefix is reserved. Choose a different User ID."
    );
  }
  return { userIdDisplay: display, userIdNormalized: normalized };
}

function validatePasswordStrength(password) {
  if (typeof password !== "string" || password.length < 8 || password.length > 128) {
    throw new ProvisioningError(
      "WEAK_PASSWORD",
      400,
      "Password must be between 8 and 128 characters."
    );
  }
  if (password.trim().length === 0) {
    throw new ProvisioningError("WEAK_PASSWORD", 400, "Password cannot be blank.");
  }
  const hasUpper = /[A-Z]/.test(password);
  const hasLower = /[a-z]/.test(password);
  const hasDigit = /[0-9]/.test(password);
  const hasSpecial = /[^A-Za-z0-9\s]/.test(password);
  if (!hasUpper || !hasLower || !hasDigit || !hasSpecial) {
    throw new ProvisioningError(
      "WEAK_PASSWORD",
      400,
      "Password must include uppercase, lowercase, a number, and a special character."
    );
  }
  return password;
}

function sha256Hex(value) {
  return crypto.createHash("sha256").update(String(value), "utf8").digest("hex");
}

function sha256Buffer(value) {
  return crypto.createHash("sha256").update(String(value), "utf8").digest();
}

function scryptAsync(password, saltBuf, params = SCRYPT_PARAMS) {
  return new Promise((resolve, reject) => {
    crypto.scrypt(
      password,
      saltBuf,
      params.keylen,
      { N: params.N, r: params.r, p: params.p, maxmem: 32 * 1024 * 1024 },
      (err, derivedKey) => {
        if (err) reject(err);
        else resolve(derivedKey);
      }
    );
  });
}

async function hashPasswordScrypt(password) {
  const saltBuf = crypto.randomBytes(SALT_BYTES);
  const derivedKey = await scryptAsync(password, saltBuf, SCRYPT_PARAMS);
  return {
    passwordAlgo: PASSWORD_ALGO,
    passwordSalt: saltBuf.toString("hex"),
    passwordHash: derivedKey.toString("hex"),
    scryptParams: { ...SCRYPT_PARAMS },
  };
}

async function verifyPasswordScrypt(password, saltHex, expectedHashHex, params = SCRYPT_PARAMS) {
  if (
    typeof password !== "string" ||
    typeof saltHex !== "string" ||
    typeof expectedHashHex !== "string" ||
    saltHex.length === 0 ||
    expectedHashHex.length === 0
  ) {
    return false;
  }
  const safeParams = {
    N: Number(params.N) || SCRYPT_PARAMS.N,
    r: Number(params.r) || SCRYPT_PARAMS.r,
    p: Number(params.p) || SCRYPT_PARAMS.p,
    keylen: Number(params.keylen) || SCRYPT_PARAMS.keylen,
  };
  const saltBuf = Buffer.from(saltHex, "hex");
  const expectedBuf = Buffer.from(expectedHashHex, "hex");
  if (saltBuf.length === 0 || expectedBuf.length !== safeParams.keylen) {
    return false;
  }
  const actualBuf = await scryptAsync(password, saltBuf, safeParams);
  return crypto.timingSafeEqual(actualBuf, expectedBuf);
}

/**
 * Verifies the caller is authorized to execute the one-time credential setup for
 * the existing Global Admin UID. Accepts either:
 *  - A verified, unrevoked Firebase ID token belonging to `targetAdminUid` with `admin=true, role="ADMIN"`.
 *  - A developer-issued `setupCode` matching `configuredSetupCode` (min 24 chars, constant-time SHA-256 compare).
 * Fails closed when neither valid proof is supplied.
 */
async function verifySetupAuthorization({
  auth,
  targetAdminUid,
  providedSetupCode,
  configuredSetupCode,
  idToken,
}) {
  if (typeof idToken === "string" && idToken.trim().length > 0) {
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
    if (decoded.uid !== targetAdminUid || decoded.admin !== true || decoded.role !== ADMIN_ROLE) {
      throw new ProvisioningError(
        "PERMISSION_DENIED",
        403,
        "Only the existing Global Admin account can complete one-time setup."
      );
    }
    return { method: "FIREBASE_ID_TOKEN", uid: decoded.uid };
  }

  if (
    typeof configuredSetupCode !== "string" ||
    configuredSetupCode.trim().length < MIN_SETUP_CODE_LENGTH
  ) {
    throw new ProvisioningError(
      "MISCONFIGURED_SETUP_CODE",
      503,
      "Server-side ADMIN_SETUP_CODE is not configured safely."
    );
  }
  if (typeof providedSetupCode !== "string" || providedSetupCode.trim().length === 0) {
    throw new ProvisioningError(
      "UNAUTHENTICATED",
      401,
      "Authorization code is required to complete one-time setup."
    );
  }
  const providedDigest = sha256Buffer(providedSetupCode.trim());
  const expectedDigest = sha256Buffer(configuredSetupCode.trim());
  if (!crypto.timingSafeEqual(providedDigest, expectedDigest)) {
    throw new ProvisioningError(
      "PERMISSION_DENIED",
      403,
      "Invalid setup authorization code."
    );
  }
  return { method: "SETUP_CODE", uid: targetAdminUid };
}

/**
 * Verifies that the existing Global Admin Firebase Auth user is active and holds
 * `admin: true` and `role: "ADMIN"` custom claims without creating or replacing it.
 */
async function assertExistingGlobalAdminAuth(auth, targetAdminUid) {
  let userRecord;
  try {
    userRecord = await auth.getUser(targetAdminUid);
  } catch (err) {
    throw new ProvisioningError(
      "EXISTING_ADMIN_NOT_FOUND",
      404,
      "The existing Global Admin account was not found in Firebase Authentication."
    );
  }
  if (userRecord.disabled) {
    throw new ProvisioningError(
      "ACCOUNT_DISABLED",
      403,
      "The existing Global Admin account is disabled."
    );
  }
  const claims = userRecord.customClaims || {};
  if (claims.admin !== true || claims.role !== ADMIN_ROLE) {
    throw new ProvisioningError(
      "MISSING_ADMIN_CLAIM",
      403,
      "The existing Global Admin account is missing verified admin custom claims."
    );
  }
  return userRecord;
}

/**
 * Returns strictly non-PII setup lock status. Checks both `/server_locks/admin_setup`
 * and `/app_config/admin_provisioning`; if either records completion, setup is locked.
 */
async function getAdminSetupStatusCore({ db }) {
  const [lockSnap, statusSnap] = await Promise.all([
    db.collection(COLLECTION_SERVER_LOCKS).doc(DOC_ADMIN_SETUP_LOCK).get(),
    db.collection(COLLECTION_APP_CONFIG).doc(DOC_ADMIN_PROVISIONING).get(),
  ]);
  const lockData = lockSnap.exists ? lockSnap.data() || {} : {};
  const statusData = statusSnap.exists ? statusSnap.data() || {} : {};
  const setupCompleted =
    lockData.setupCompleted === true || statusData.setupCompleted === true;
  const provisioned = statusData.provisioned === true || setupCompleted;
  return {
    provisioned,
    setupCompleted,
    schemaVersion: Number(statusData.schemaVersion || (setupCompleted ? 2 : 1)),
  };
}

/**
 * Atomically binds a chosen User ID and strong scrypt-hashed Password to the
 * EXISTING Global Admin UID and sets a permanent server-side setup lock.
 */
async function completeAdminCredentialSetupCore({
  db,
  auth,
  serverTimestamp,
  targetAdminUid = EXISTING_ADMIN_UID_DEFAULT,
  input,
  authorization,
}) {
  const cleanUid = String(targetAdminUid || "").trim();
  if (!cleanUid) {
    throw new ProvisioningError(
      "MISCONFIGURED_ADMIN_UID",
      503,
      "Existing Global Admin UID is not configured."
    );
  }

  // Fast-fail if permanently locked before even checking secrets/hashing.
  const preStatus = await getAdminSetupStatusCore({ db });
  if (preStatus.setupCompleted) {
    throw new ProvisioningError(
      "SETUP_ALREADY_LOCKED",
      409,
      "One-time Global Admin setup is already permanently completed and locked."
    );
  }

  await verifySetupAuthorization({
    auth,
    targetAdminUid: cleanUid,
    providedSetupCode: authorization && authorization.setupCode,
    configuredSetupCode: authorization && authorization.configuredSetupCode,
    idToken: authorization && authorization.idToken,
  });

  const { userIdDisplay, userIdNormalized } = validateUserId(input && input.userId);
  const password = validatePasswordStrength(input && input.password);
  const confirmPassword = input && input.confirmPassword;
  if (typeof confirmPassword !== "string" || confirmPassword !== password) {
    throw new ProvisioningError(
      "PASSWORD_MISMATCH",
      400,
      "Password and confirm password must match."
    );
  }

  const userRecord = await assertExistingGlobalAdminAuth(auth, cleanUid);
  const hashed = await hashPasswordScrypt(password);

  const setupLockRef = db.collection(COLLECTION_SERVER_LOCKS).doc(DOC_ADMIN_SETUP_LOCK);
  const statusRef = db.collection(COLLECTION_APP_CONFIG).doc(DOC_ADMIN_PROVISIONING);
  const adminRef = db.collection(COLLECTION_ADMINS).doc(cleanUid);
  const credRef = db.collection(COLLECTION_ADMIN_CREDENTIALS).doc(cleanUid);
  const userIdRef = db.collection(COLLECTION_ADMIN_USER_IDS).doc(userIdNormalized);

  let resolvedAdminCode = ADMIN_CODE;
  const nowTs = serverTimestamp();

  await db.runTransaction(async (tx) => {
    const [lockSnap, statusSnap, adminSnap, credSnap, userIdSnap] = await Promise.all([
      tx.get(setupLockRef),
      tx.get(statusRef),
      tx.get(adminRef),
      tx.get(credRef),
      tx.get(userIdRef),
    ]);

    if (lockSnap.exists && lockSnap.data() && lockSnap.data().setupCompleted === true) {
      throw new ProvisioningError(
        "SETUP_ALREADY_LOCKED",
        409,
        "One-time Global Admin setup is permanently locked."
      );
    }
    if (statusSnap.exists && statusSnap.data() && statusSnap.data().setupCompleted === true) {
      throw new ProvisioningError(
        "SETUP_ALREADY_LOCKED",
        409,
        "One-time Global Admin setup is permanently locked."
      );
    }
    if (credSnap.exists) {
      throw new ProvisioningError(
        "SETUP_ALREADY_LOCKED",
        409,
        "Credentials are already configured for the Global Admin account."
      );
    }
    if (!adminSnap.exists) {
      throw new ProvisioningError(
        "EXISTING_ADMIN_NOT_FOUND",
        404,
        "Existing Global Admin Firestore profile was not found."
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
        "Existing Global Admin profile is not active."
      );
    }
    if (userIdSnap.exists) {
      throw new ProvisioningError(
        "USER_ID_TAKEN",
        409,
        "This User ID is already in use. Choose a different User ID."
      );
    }

    resolvedAdminCode = adminData.adminCode || ADMIN_CODE;
    const sessionVersion = Number(adminData.sessionVersion || 1);

    tx.create(credRef, {
      uid: cleanUid,
      adminCode: resolvedAdminCode,
      role: ADMIN_ROLE,
      userId: userIdNormalized,
      userIdDisplay,
      passwordAlgo: hashed.passwordAlgo,
      passwordSalt: hashed.passwordSalt,
      passwordHash: hashed.passwordHash,
      scryptParams: hashed.scryptParams,
      failedAttempts: 0,
      lockoutCount: 0,
      lockedUntilMillis: null,
      lastLoginAt: null,
      setupCompleted: true,
      setupCompletedAt: nowTs,
      sessionVersion,
      updatedAt: nowTs,
    });

    tx.create(userIdRef, {
      uid: cleanUid,
      adminCode: resolvedAdminCode,
      reservedAt: nowTs,
    });

    tx.create(setupLockRef, {
      lockId: "ADMIN_CREDENTIAL_SETUP_SINGLETON",
      setupCompleted: true,
      adminUid: cleanUid,
      adminCode: resolvedAdminCode,
      completedAt: nowTs,
      updatedAt: nowTs,
    });

    // Strictly non-PII marker: no UID, no User ID, no email, no mobile, no hash.
    tx.set(
      statusRef,
      {
        provisioned: true,
        setupCompleted: true,
        schemaVersion: 2,
        updatedAt: nowTs,
      },
      { merge: false }
    );
  });

  return {
    status: "SETUP_COMPLETED",
    setupCompleted: true,
    uid: userRecord.uid,
    adminCode: resolvedAdminCode,
  };
}

function computeLockoutDurationMillis(lockoutCount) {
  const factor = Math.pow(2, Math.max(0, lockoutCount - 1));
  return Math.min(BASE_LOCKOUT_MILLIS * factor, MAX_LOCKOUT_MILLIS);
}

async function checkAndIncrementIpBurst({ db, clientIp, nowMillis, serverTimestamp }) {
  if (!clientIp || typeof clientIp !== "string") return;
  const bucketRef = db
    .collection(COLLECTION_ADMIN_RATE_LIMITS)
    .doc(`ip_${sha256Hex(clientIp.trim())}`);

  await db.runTransaction(async (tx) => {
    const snap = await tx.get(bucketRef);
    const data = snap.exists ? snap.data() || {} : {};
    const windowStart = Number(data.windowStartMillis || 0);
    const inWindow = nowMillis - windowStart < IP_BURST_WINDOW_MILLIS;
    const count = inWindow ? Number(data.attempts || 0) : 0;

    if (inWindow && count >= IP_BURST_LIMIT) {
      throw new ProvisioningError(
        "RATE_LIMITED",
        429,
        "Too many authentication attempts. Please wait and try again later."
      );
    }

    tx.set(bucketRef, {
      bucketType: "IP",
      windowStartMillis: inWindow ? windowStart : nowMillis,
      attempts: count + 1,
      updatedAt: serverTimestamp(),
    });
  });
}

async function recordUserIdBucketFailure({ db, userIdNormalized, nowMillis, serverTimestamp }) {
  const bucketRef = db
    .collection(COLLECTION_ADMIN_RATE_LIMITS)
    .doc(`uid_${sha256Hex(userIdNormalized)}`);

  return db.runTransaction(async (tx) => {
    const snap = await tx.get(bucketRef);
    const data = snap.exists ? snap.data() || {} : {};
    const prevLocked = Number(data.lockedUntilMillis || 0);
    if (prevLocked > nowMillis) {
      return { locked: true, lockedUntilMillis: prevLocked };
    }
    const nextAttempts = Number(data.failedAttempts || 0) + 1;
    if (nextAttempts >= MAX_FAILED_ATTEMPTS) {
      const nextLockoutCount = Number(data.lockoutCount || 0) + 1;
      const lockedUntil = nowMillis + computeLockoutDurationMillis(nextLockoutCount);
      tx.set(bucketRef, {
        bucketType: "USER_ID",
        failedAttempts: 0,
        lockoutCount: nextLockoutCount,
        lockedUntilMillis: lockedUntil,
        updatedAt: serverTimestamp(),
      });
      return { locked: true, lockedUntilMillis: lockedUntil };
    }
    tx.set(bucketRef, {
      bucketType: "USER_ID",
      failedAttempts: nextAttempts,
      lockoutCount: Number(data.lockoutCount || 0),
      lockedUntilMillis: null,
      updatedAt: serverTimestamp(),
    });
    return { locked: false, lockedUntilMillis: null };
  });
}

/**
 * Authenticates the Global Admin strictly on the server via User ID + Password.
 * - Enforces IP burst rate limiting and per-User-ID progressive lockout.
 * - Verifies password with scrypt + timingSafeEqual.
 * - Re-verifies `/admins/{uid}` is ACTIVE and Firebase Auth custom claims remain valid.
 * - Mints a Firebase Auth custom token for the existing Admin UID.
 * - Never exposes password hashes, salts, or internal params to the client.
 */
async function loginAdminWithCredentialsCore({
  db,
  auth,
  serverTimestamp,
  nowMillis = Date.now(),
  clientIp = null,
  input,
}) {
  const userIdNormalized = normalizeUserId(input && input.userId);
  const password = input && typeof input.password === "string" ? input.password : "";

  if (
    userIdNormalized.length < 3 ||
    userIdNormalized.length > 64 ||
    password.length === 0 ||
    password.length > 128
  ) {
    throw new ProvisioningError(
      "INVALID_CREDENTIALS",
      401,
      "Invalid User ID or password."
    );
  }

  await checkAndIncrementIpBurst({ db, clientIp, nowMillis, serverTimestamp });

  const uidBucketRef = db
    .collection(COLLECTION_ADMIN_RATE_LIMITS)
    .doc(`uid_${sha256Hex(userIdNormalized)}`);
  const uidBucketSnap = await uidBucketRef.get();
  if (uidBucketSnap.exists) {
    const lockedUntil = Number((uidBucketSnap.data() || {}).lockedUntilMillis || 0);
    if (lockedUntil > nowMillis) {
      throw new ProvisioningError(
        "ACCOUNT_LOCKED",
        429,
        "Account is temporarily locked due to repeated failed attempts. Try again later."
      );
    }
  }

  const userIdSnap = await db.collection(COLLECTION_ADMIN_USER_IDS).doc(userIdNormalized).get();
  if (!userIdSnap.exists) {
    await verifyPasswordScrypt(password, DUMMY_SALT_HEX, DUMMY_HASH_HEX, SCRYPT_PARAMS);
    const failState = await recordUserIdBucketFailure({
      db,
      userIdNormalized,
      nowMillis,
      serverTimestamp,
    });
    if (failState.locked) {
      throw new ProvisioningError(
        "ACCOUNT_LOCKED",
        429,
        "Account is temporarily locked due to repeated failed attempts. Try again later."
      );
    }
    throw new ProvisioningError("INVALID_CREDENTIALS", 401, "Invalid User ID or password.");
  }

  const adminUid = String((userIdSnap.data() || {}).uid || "").trim();
  const credRef = db.collection(COLLECTION_ADMIN_CREDENTIALS).doc(adminUid);
  const credSnap = await credRef.get();
  if (!credSnap.exists || (credSnap.data() || {}).setupCompleted !== true) {
    await verifyPasswordScrypt(password, DUMMY_SALT_HEX, DUMMY_HASH_HEX, SCRYPT_PARAMS);
    throw new ProvisioningError("INVALID_CREDENTIALS", 401, "Invalid User ID or password.");
  }

  const credData = credSnap.data() || {};
  const credLockedUntil = Number(credData.lockedUntilMillis || 0);
  if (credLockedUntil > nowMillis) {
    throw new ProvisioningError(
      "ACCOUNT_LOCKED",
      429,
      "Account is temporarily locked due to repeated failed attempts. Try again later."
    );
  }

  const passwordValid = await verifyPasswordScrypt(
    password,
    credData.passwordSalt,
    credData.passwordHash,
    credData.scryptParams || SCRYPT_PARAMS
  );

  if (!passwordValid) {
    const failureOutcome = await db.runTransaction(async (tx) => {
      const snap = await tx.get(credRef);
      const current = snap.exists ? snap.data() || {} : credData;
      const nextAttempts = Number(current.failedAttempts || 0) + 1;
      if (nextAttempts >= MAX_FAILED_ATTEMPTS) {
        const nextLockoutCount = Number(current.lockoutCount || 0) + 1;
        const lockedUntil = nowMillis + computeLockoutDurationMillis(nextLockoutCount);
        tx.set(
          credRef,
          {
            ...current,
            failedAttempts: 0,
            lockoutCount: nextLockoutCount,
            lockedUntilMillis: lockedUntil,
            updatedAt: serverTimestamp(),
          },
          { merge: false }
        );
        return { shouldLock: true, lockedUntilMillis: lockedUntil };
      }
      tx.set(
        credRef,
        {
          ...current,
          failedAttempts: nextAttempts,
          updatedAt: serverTimestamp(),
        },
        { merge: false }
      );
      return { shouldLock: false, lockedUntilMillis: null };
    });

    await recordUserIdBucketFailure({
      db,
      userIdNormalized,
      nowMillis,
      serverTimestamp,
    });

    if (failureOutcome.shouldLock) {
      throw new ProvisioningError(
        "ACCOUNT_LOCKED",
        429,
        "Account is temporarily locked due to repeated failed attempts. Try again later."
      );
    }
    throw new ProvisioningError("INVALID_CREDENTIALS", 401, "Invalid User ID or password.");
  }

  // Re-verify existing Admin Firestore record and Firebase Auth custom claims.
  const adminRef = db.collection(COLLECTION_ADMINS).doc(adminUid);
  const adminSnap = await adminRef.get();
  if (!adminSnap.exists) {
    throw new ProvisioningError(
      "PERMISSION_DENIED",
      403,
      "Global Admin profile does not exist."
    );
  }
  const adminData = adminSnap.data() || {};
  if (
    adminData.uid !== adminUid ||
    adminData.role !== ADMIN_ROLE ||
    adminData.status !== "ACTIVE" ||
    adminData.active !== true
  ) {
    throw new ProvisioningError(
      "ACCOUNT_DISABLED",
      403,
      "Global Admin account is not active."
    );
  }

  const userRecord = await assertExistingGlobalAdminAuth(auth, adminUid);
  const resolvedAdminCode = adminData.adminCode || credData.adminCode || ADMIN_CODE;
  const claimVersion = Number((userRecord.customClaims || {}).adminClaimVersion || 1);
  const sessionVersion = Number(adminData.sessionVersion || 1);

  await db.runTransaction(async (tx) => {
    const snap = await tx.get(credRef);
    if (snap.exists) {
      const current = snap.data() || {};
      tx.set(
        credRef,
        {
          ...current,
          failedAttempts: 0,
          lockoutCount: 0,
          lockedUntilMillis: null,
          lastLoginAt: nowMillis,
          updatedAt: serverTimestamp(),
        },
        { merge: false }
      );
    }
    tx.delete(uidBucketRef);
  });

  const customToken = await auth.createCustomToken(adminUid, {
    admin: true,
    role: ADMIN_ROLE,
    adminCode: resolvedAdminCode,
    adminClaimVersion: claimVersion,
  });

  return {
    customToken,
    uid: adminUid,
    adminCode: resolvedAdminCode,
    adminName: adminData.adminName || "Global Admin",
    email: adminData.email || userRecord.email || "",
    mobileNumber: adminData.mobileNumber || "",
    sessionVersion,
    claimVersion,
  };
}

/**
 * Developer-only recovery helper: resets the password hash/salt and clears any lockout
 * for an already-setup Global Admin WITHOUT ever resetting the permanent setup lock.
 */
async function recoveryResetAdminPasswordCore({
  db,
  auth,
  serverTimestamp,
  targetAdminUid = EXISTING_ADMIN_UID_DEFAULT,
  newPassword,
  confirmPassword,
}) {
  const validatedPassword = validatePasswordStrength(newPassword);
  if (confirmPassword !== validatedPassword) {
    throw new ProvisioningError(
      "PASSWORD_MISMATCH",
      400,
      "Password and confirm password must match."
    );
  }
  await assertExistingGlobalAdminAuth(auth, targetAdminUid);
  const hashed = await hashPasswordScrypt(validatedPassword);
  const credRef = db.collection(COLLECTION_ADMIN_CREDENTIALS).doc(targetAdminUid);
  const adminRef = db.collection(COLLECTION_ADMINS).doc(targetAdminUid);

  let nextSessionVersion = 1;
  await db.runTransaction(async (tx) => {
    const [credSnap, adminSnap] = await Promise.all([tx.get(credRef), tx.get(adminRef)]);
    if (!credSnap.exists) {
      throw new ProvisioningError(
        "NOT_FOUND",
        404,
        "Admin credentials have not been set up yet. Complete one-time setup first."
      );
    }
    const currentCred = credSnap.data() || {};
    const currentAdmin = adminSnap.exists ? adminSnap.data() || {} : {};
    nextSessionVersion = Number(currentAdmin.sessionVersion || 1) + 1;

    tx.set(
      credRef,
      {
        ...currentCred,
        passwordAlgo: hashed.passwordAlgo,
        passwordSalt: hashed.passwordSalt,
        passwordHash: hashed.passwordHash,
        scryptParams: hashed.scryptParams,
        failedAttempts: 0,
        lockoutCount: 0,
        lockedUntilMillis: null,
        sessionVersion: nextSessionVersion,
        updatedAt: serverTimestamp(),
      },
      { merge: false }
    );
    if (adminSnap.exists) {
      tx.set(
        adminRef,
        {
          ...currentAdmin,
          sessionVersion: nextSessionVersion,
          updatedAt: serverTimestamp(),
        },
        { merge: false }
      );
    }
  });

  await auth.revokeRefreshTokens(targetAdminUid).catch(() => {});
  return {
    status: "PASSWORD_RECOVERED",
    uid: targetAdminUid,
    sessionVersion: nextSessionVersion,
    setupLockPreserved: true,
  };
}

module.exports = {
  EXISTING_ADMIN_UID_DEFAULT,
  COLLECTION_ADMIN_CREDENTIALS,
  COLLECTION_ADMIN_USER_IDS,
  COLLECTION_ADMIN_RATE_LIMITS,
  DOC_ADMIN_SETUP_LOCK,
  MIN_SETUP_CODE_LENGTH,
  PASSWORD_ALGO,
  SCRYPT_PARAMS,
  MAX_FAILED_ATTEMPTS,
  BASE_LOCKOUT_MILLIS,
  MAX_LOCKOUT_MILLIS,
  IP_BURST_LIMIT,
  normalizeUserId,
  validateUserId,
  validatePasswordStrength,
  hashPasswordScrypt,
  verifyPasswordScrypt,
  verifySetupAuthorization,
  assertExistingGlobalAdminAuth,
  getAdminSetupStatusCore,
  completeAdminCredentialSetupCore,
  loginAdminWithCredentialsCore,
  recoveryResetAdminPasswordCore,
};
