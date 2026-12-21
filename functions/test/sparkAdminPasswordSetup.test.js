"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const {
  EXISTING_ADMIN_UID_DEFAULT,
  DOC_ADMIN_SETUP_LOCK,
} = require("../lib/adminCredentials");
const {
  COLLECTION_ADMINS,
  COLLECTION_APP_CONFIG,
  DOC_ADMIN_PROVISIONING,
  COLLECTION_SERVER_LOCKS,
  ADMIN_CODE,
  ADMIN_ROLE,
} = require("../lib/adminProvisioning");
const {
  AUTH_METHOD_EMAIL_PASSWORD,
  verifyExistingSparkAdminIdentity,
  setupSparkAdminPasswordCore,
  recoveryResetSparkAdminPasswordCore,
  retryRecoveryRevocationCore,
} = require("../lib/sparkAdminPasswordSetup");
const { parseArgs } = require("../scripts/setup-admin-credentials");

const EXISTING_UID = EXISTING_ADMIN_UID_DEFAULT;
const OTHER_UID = "unauthorized_other_uid_999";
const EXISTING_EMAIL = "omkarjankar0102@gmail.com";
const TEST_PASSWORD = "Spark#StrongPassword2026!";
const TEST_RESUME_PASSWORD = "Spark#ResumedPassword2026!";
const TEST_NEW_PASSWORD = "Spark#RecoveredPassword2027!";
const TEST_NEW_PASSWORD_2 = "Spark#RecoveredPassword2028!";

function assertNoSecretsInFirestore(docs, secrets = []) {
  for (const [path, value] of docs.entries()) {
    const serialized = JSON.stringify(value || {});
    const lower = serialized.toLowerCase();
    assert.equal(lower.includes("passwordhash"), false, `Unexpected passwordHash field in ${path}`);
    assert.equal(lower.includes('"password"'), false, `Unexpected password field in ${path}`);
    assert.equal(lower.includes("scrypt"), false, `Unexpected scrypt data in ${path}`);
    for (const secret of secrets) {
      if (secret) {
        assert.equal(serialized.includes(secret), false, `Plaintext secret leaked in ${path}`);
      }
    }
  }
}

function assertPublicStatusStrictlyNonPii(docs) {
  const pubDoc = docs.get(`${COLLECTION_APP_CONFIG}/${DOC_ADMIN_PROVISIONING}`);
  if (!pubDoc) return;
  assert.deepEqual(Object.keys(pubDoc).sort(), [
    "provisioned",
    "schemaVersion",
    "setupCompleted",
    "updatedAt",
  ]);
  assert.equal(pubDoc.provisioned, true);
  assert.equal(pubDoc.setupCompleted, true);
  assert.equal(pubDoc.schemaVersion, 2);
}

function assertAdminIdentityPreserved(env, expectedSessionVersion = null) {
  assert.equal(env.createUserCalls.length, 0);
  assert.equal(env.usersByUid.size, 1);

  const authUser = env.usersByUid.get(EXISTING_UID);
  assert.ok(authUser);
  assert.equal(authUser.uid, EXISTING_UID);
  assert.equal(authUser.email, EXISTING_EMAIL);
  assert.deepEqual(authUser.customClaims, { admin: true, role: ADMIN_ROLE });

  const adminDoc = env.docs.get(`${COLLECTION_ADMINS}/${EXISTING_UID}`);
  assert.ok(adminDoc);
  assert.equal(adminDoc.uid, EXISTING_UID);
  assert.equal(adminDoc.email, EXISTING_EMAIL);
  assert.equal(adminDoc.adminCode, ADMIN_CODE);
  assert.equal(adminDoc.role, ADMIN_ROLE);
  assert.equal(adminDoc.status, "ACTIVE");
  assert.equal(adminDoc.active, true);
  if (expectedSessionVersion !== null) {
    assert.equal(adminDoc.sessionVersion, expectedSessionVersion);
  }
}

function createSparkInMemoryEnv({
  adminClaims = { admin: true, role: ADMIN_ROLE },
  disabled = false,
  adminDocOverride = null,
  includeAdminDoc = true,
  failUpdateUserWith = null,
  failRevokeWith = null,
  failTransactionPredicate = null,
  onUpdateUser = null,
} = {}) {
  const docs = new Map();
  const usersByUid = new Map();
  const createUserCalls = [];
  const updateUserCalls = [];
  const revokedRefreshUids = [];
  let txChain = Promise.resolve();
  let txCounter = 0;
  let clock = 1760000000000;

  const clone = (v) => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));

  usersByUid.set(EXISTING_UID, {
    uid: EXISTING_UID,
    email: EXISTING_EMAIL,
    disabled,
    customClaims: clone(adminClaims),
    passwordHash: "initial-unset",
  });

  if (includeAdminDoc) {
    docs.set(
      `${COLLECTION_ADMINS}/${EXISTING_UID}`,
      clone(
        adminDocOverride || {
          uid: EXISTING_UID,
          email: EXISTING_EMAIL,
          adminName: "Global Admin",
          adminCode: ADMIN_CODE,
          role: ADMIN_ROLE,
          status: "ACTIVE",
          active: true,
          sessionVersion: 1,
        }
      )
    );
  }

  function makeRef(path) {
    return {
      path,
      id: path.split("/").pop(),
      async get() {
        const data = docs.get(path);
        return {
          exists: data !== undefined,
          id: path.split("/").pop(),
          ref: makeRef(path),
          data: () => clone(data),
        };
      },
    };
  }

  let currentTxFailPredicate = failTransactionPredicate;
  const db = {
    collection: (name) => ({
      path: name,
      doc: (id) => makeRef(`${name}/${id}`),
    }),
    async runTransaction(fn) {
      const run = txChain.then(async () => {
        txCounter += 1;
        const txIndex = txCounter;
        const staged = [];
        const tx = {
          async get(ref) {
            return ref.get();
          },
          set(ref, data, options = {}) {
            if (options && options.merge && docs.has(ref.path)) {
              staged.push({
                op: "set",
                path: ref.path,
                data: { ...clone(docs.get(ref.path)), ...clone(data) },
              });
            } else {
              staged.push({ op: "set", path: ref.path, data: clone(data) });
            }
          },
          delete(ref) {
            staged.push({ op: "delete", path: ref.path });
          },
        };
        const out = await fn(tx);
        if (currentTxFailPredicate) {
          const failure = currentTxFailPredicate({ txIndex, staged });
          if (failure) {
            throw failure;
          }
        }
        for (const c of staged) {
          if (c.op === "set") docs.set(c.path, c.data);
          if (c.op === "delete") docs.delete(c.path);
        }
        return out;
      });
      txChain = run.catch(() => {});
      return run;
    },
  };

  let remainingUpdateFailure = failUpdateUserWith;
  let remainingRevokeFailure = failRevokeWith;
  const auth = {
    async getUser(uid) {
      const u = usersByUid.get(uid);
      if (!u) {
        const err = new Error("User not found");
        err.code = "auth/user-not-found";
        throw err;
      }
      return clone(u);
    },
    async createUser(payload) {
      createUserCalls.push(clone(payload));
      throw new Error("createUser must never be called in Spark password setup");
    },
    async updateUser(uid, payload) {
      updateUserCalls.push({ uid, keys: Object.keys(payload || {}) });
      if (onUpdateUser) {
        await onUpdateUser({ uid, payload });
      }
      if (remainingUpdateFailure) {
        const err = remainingUpdateFailure;
        remainingUpdateFailure = null;
        throw err;
      }
      const u = usersByUid.get(uid);
      if (!u) throw new Error("auth/user-not-found");
      if (payload && typeof payload.password === "string") {
        u.passwordHash = `updated:${payload.password.length}`;
      }
      return clone(u);
    },
    async revokeRefreshTokens(uid) {
      if (remainingRevokeFailure) {
        const err = remainingRevokeFailure;
        remainingRevokeFailure = null;
        throw err;
      }
      revokedRefreshUids.push(uid);
    },
  };

  return {
    db,
    auth,
    docs,
    usersByUid,
    createUserCalls,
    updateUserCalls,
    revokedRefreshUids,
    serverTimestamp: () => ++clock,
    setUpdateFailure(err) {
      remainingUpdateFailure = err;
    },
    setRevokeFailure(err) {
      remainingRevokeFailure = err;
    },
    setTransactionFailPredicate(fn) {
      currentTxFailPredicate = fn;
    },
  };
}

const ALL_TEST_SECRETS = [
  TEST_PASSWORD,
  TEST_RESUME_PASSWORD,
  TEST_NEW_PASSWORD,
  TEST_NEW_PASSWORD_2,
];

test("verifyExistingSparkAdminIdentity verifies existing Admin and rejects mismatches", async () => {
  const env = createSparkInMemoryEnv();
  const ok = await verifyExistingSparkAdminIdentity({
    db: env.db,
    auth: env.auth,
    targetAdminUid: EXISTING_UID,
    expectedEmail: EXISTING_EMAIL,
    expectedAdminCode: ADMIN_CODE,
  });
  assert.equal(ok.userRecord.uid, EXISTING_UID);
  assert.equal(ok.adminData.adminCode, ADMIN_CODE);

  await assert.rejects(
    () =>
      verifyExistingSparkAdminIdentity({
        db: env.db,
        auth: env.auth,
        targetAdminUid: OTHER_UID,
      }),
    (err) => err.code === "EXISTING_ADMIN_NOT_FOUND"
  );
  await assert.rejects(
    () =>
      verifyExistingSparkAdminIdentity({
        db: env.db,
        auth: env.auth,
        targetAdminUid: EXISTING_UID,
        expectedEmail: "wrong@example.com",
      }),
    (err) => err.code === "EXISTING_ADMIN_EMAIL_MISMATCH"
  );
  await assert.rejects(
    () =>
      verifyExistingSparkAdminIdentity({
        db: env.db,
        auth: env.auth,
        targetAdminUid: EXISTING_UID,
        expectedAdminCode: "ADM-999",
      }),
    (err) => err.code === "ADMIN_CODE_MISMATCH"
  );

  const disabledEnv = createSparkInMemoryEnv({ disabled: true });
  await assert.rejects(
    () =>
      verifyExistingSparkAdminIdentity({
        db: disabledEnv.db,
        auth: disabledEnv.auth,
        targetAdminUid: EXISTING_UID,
      }),
    (err) => err.code === "ACCOUNT_DISABLED"
  );

  const noClaimEnv = createSparkInMemoryEnv({ adminClaims: { role: "OWNER" } });
  await assert.rejects(
    () =>
      verifyExistingSparkAdminIdentity({
        db: noClaimEnv.db,
        auth: noClaimEnv.auth,
        targetAdminUid: EXISTING_UID,
      }),
    (err) => err.code === "MISSING_ADMIN_CLAIM"
  );

  const inactiveEnv = createSparkInMemoryEnv({
    adminDocOverride: {
      uid: EXISTING_UID,
      email: EXISTING_EMAIL,
      adminCode: ADMIN_CODE,
      role: ADMIN_ROLE,
      status: "SUSPENDED",
      active: false,
      sessionVersion: 1,
    },
  });
  await assert.rejects(
    () =>
      verifyExistingSparkAdminIdentity({
        db: inactiveEnv.db,
        auth: inactiveEnv.auth,
        targetAdminUid: EXISTING_UID,
      }),
    (err) => err.code === "EXISTING_ADMIN_INVALID"
  );
});

test("CLI parseArgs supports passwordless dry-run, resume, and retry-revocation while rejecting secret flags", () => {
  const dry = parseArgs(["--dry-run"]);
  assert.equal(dry.dryRun, true);
  assert.equal(dry.resumeInterruptedSetup, false);
  assert.equal(dry.recoveryResetPassword, false);
  assert.equal(dry.retryRevocation, false);

  const resume = parseArgs(["--resume-interrupted-setup", "--dry-run"]);
  assert.equal(resume.resumeInterruptedSetup, true);
  assert.equal(resume.dryRun, true);

  const retryRev = parseArgs(["--retry-revocation"]);
  assert.equal(retryRev.retryRevocation, true);

  assert.throws(() => parseArgs(["--password=secret"]), /forbidden/i);
  assert.throws(() => parseArgs(["--new-password=secret"]), /forbidden/i);
  assert.throws(() => parseArgs(["--confirm-password=secret"]), /forbidden/i);
  assert.throws(
    () => parseArgs(["--resume-interrupted-setup", "--recovery-reset-password"]),
    /only one mode flag/i
  );
});

test("setupSparkAdminPasswordCore dryRun validates without password and without mutating Auth or Firestore", async () => {
  const env = createSparkInMemoryEnv();
  const res = await setupSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    expectedEmail: EXISTING_EMAIL,
    expectedAdminCode: ADMIN_CODE,
    dryRun: true,
  });

  assert.equal(res.status, "DRY_RUN_READY");
  assert.equal(res.lockStatus, "UNLOCKED");
  assert.equal(res.uid, EXISTING_UID);
  assert.equal(res.adminCode, ADMIN_CODE);
  assert.equal(res.setupCompleted, false);
  assert.equal(env.updateUserCalls.length, 0);
  assert.equal(env.docs.has(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`), false);
  assert.equal(env.docs.has(`${COLLECTION_APP_CONFIG}/${DOC_ADMIN_PROVISIONING}`), false);
  assertAdminIdentityPreserved(env, 1);
});

test("setupSparkAdminPasswordCore updates existing Admin only, writes permanent non-PII lock, and blocks repeat setup", async () => {
  const env = createSparkInMemoryEnv();
  const res = await setupSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    expectedEmail: EXISTING_EMAIL,
    expectedAdminCode: ADMIN_CODE,
    password: TEST_PASSWORD,
    confirmPassword: TEST_PASSWORD,
  });

  assert.equal(res.status, "SETUP_COMPLETED");
  assert.equal(res.authMethod, AUTH_METHOD_EMAIL_PASSWORD);
  assert.equal(res.uid, EXISTING_UID);
  assert.equal(res.adminCode, ADMIN_CODE);
  assert.equal(res.setupCompleted, true);
  assert.equal(res.lockPermanent, true);
  assert.deepEqual(env.updateUserCalls, [{ uid: EXISTING_UID, keys: ["password"] }]);

  const lockDoc = env.docs.get(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`);
  assert.equal(lockDoc.status, "COMPLETED");
  assert.equal(lockDoc.setupCompleted, true);
  assert.equal(lockDoc.adminUid, EXISTING_UID);
  assert.equal(lockDoc.adminCode, ADMIN_CODE);

  assertAdminIdentityPreserved(env, 1);
  assertPublicStatusStrictlyNonPii(env.docs);
  assertNoSecretsInFirestore(env.docs, ALL_TEST_SECRETS);

  // Repeated setup attempt is permanently refused.
  await assert.rejects(
    () =>
      setupSparkAdminPasswordCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        targetAdminUid: EXISTING_UID,
        password: TEST_NEW_PASSWORD,
        confirmPassword: TEST_NEW_PASSWORD,
      }),
    (err) => err.code === "SETUP_ALREADY_LOCKED" && err.httpStatus === 409
  );
  assert.equal(env.updateUserCalls.length, 1);
});

test("failure simulation: initial Firestore reservation transaction failure aborts cleanly without Auth call", async () => {
  const env = createSparkInMemoryEnv({
    failTransactionPredicate: ({ staged }) =>
      staged.some((c) => c.path === `${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}` && c.data && c.data.status === "IN_PROGRESS")
        ? new Error("firestore reservation unavailable")
        : null,
  });

  await assert.rejects(
    () =>
      setupSparkAdminPasswordCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        targetAdminUid: EXISTING_UID,
        password: TEST_PASSWORD,
        confirmPassword: TEST_PASSWORD,
      }),
    /firestore reservation unavailable/
  );

  assert.equal(env.updateUserCalls.length, 0);
  assert.equal(env.docs.has(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`), false);
  assert.equal(env.docs.has(`${COLLECTION_APP_CONFIG}/${DOC_ADMIN_PROVISIONING}`), false);
  assertAdminIdentityPreserved(env, 1);
  assertNoSecretsInFirestore(env.docs, ALL_TEST_SECRETS);
});

test("failure simulation: Auth password update failure releases owned IN_PROGRESS lock for safe retry", async () => {
  const env = createSparkInMemoryEnv({
    failUpdateUserWith: new Error("transient auth network error"),
  });

  await assert.rejects(
    () =>
      setupSparkAdminPasswordCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        targetAdminUid: EXISTING_UID,
        password: TEST_PASSWORD,
        confirmPassword: TEST_PASSWORD,
      }),
    /transient auth network error/
  );

  assert.equal(env.docs.has(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`), false);
  assert.equal(env.docs.has(`${COLLECTION_APP_CONFIG}/${DOC_ADMIN_PROVISIONING}`), false);
  assertAdminIdentityPreserved(env, 1);

  // Retry succeeds cleanly.
  const retryRes = await setupSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    password: TEST_PASSWORD,
    confirmPassword: TEST_PASSWORD,
  });
  assert.equal(retryRes.status, "SETUP_COMPLETED");
  assertPublicStatusStrictlyNonPii(env.docs);
  assertNoSecretsInFirestore(env.docs, ALL_TEST_SECRETS);
});

test("failure simulation: final Firestore completion transaction failure enters AWAITING_FINALIZATION and supports safe UID-pinned resume", async () => {
  const env = createSparkInMemoryEnv({
    failTransactionPredicate: ({ staged }) =>
      staged.some((c) => c.path === `${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}` && c.data && c.data.status === "COMPLETED")
        ? new Error("final firestore commit failed")
        : null,
  });

  await assert.rejects(
    () =>
      setupSparkAdminPasswordCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        targetAdminUid: EXISTING_UID,
        expectedEmail: EXISTING_EMAIL,
        password: TEST_PASSWORD,
        confirmPassword: TEST_PASSWORD,
      }),
    (err) => err.code === "FINALIZATION_FAILED" && err.httpStatus === 503
  );

  const interrupted = env.docs.get(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`);
  assert.equal(interrupted.status, "AWAITING_FINALIZATION");
  assert.equal(interrupted.setupCompleted, false);
  assert.equal(interrupted.adminUid, EXISTING_UID);
  assert.equal(interrupted.resumeInProgress, false);
  assert.equal(env.docs.has(`${COLLECTION_APP_CONFIG}/${DOC_ADMIN_PROVISIONING}`), false);
  assertNoSecretsInFirestore(env.docs, ALL_TEST_SECRETS);

  // Normal setup refuses to overwrite interrupted lock.
  await assert.rejects(
    () =>
      setupSparkAdminPasswordCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        targetAdminUid: EXISTING_UID,
        password: TEST_RESUME_PASSWORD,
        confirmPassword: TEST_RESUME_PASSWORD,
      }),
    (err) => err.code === "SETUP_AWAITING_FINALIZATION" && err.httpStatus === 409
  );

  // Dry-run without password clearly reports resumable interrupted state.
  const dry = await setupSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    dryRun: true,
    resumeInterruptedSetup: true,
  });
  assert.equal(dry.status, "DRY_RUN_INTERRUPTED_RESUMABLE");
  assert.equal(dry.lockStatus, "AWAITING_FINALIZATION");

  // Another UID can never take over interrupted setup.
  env.usersByUid.set(OTHER_UID, {
    uid: OTHER_UID,
    email: "other@example.com",
    disabled: false,
    customClaims: { admin: true, role: ADMIN_ROLE },
  });
  env.docs.set(`${COLLECTION_ADMINS}/${OTHER_UID}`, {
    uid: OTHER_UID,
    email: "other@example.com",
    adminCode: ADMIN_CODE,
    role: ADMIN_ROLE,
    status: "ACTIVE",
    active: true,
    sessionVersion: 1,
  });
  await assert.rejects(
    () =>
      setupSparkAdminPasswordCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        targetAdminUid: OTHER_UID,
        password: TEST_RESUME_PASSWORD,
        confirmPassword: TEST_RESUME_PASSWORD,
        resumeInterruptedSetup: true,
      }),
    (err) => err.code === "LOCK_OWNER_MISMATCH" && err.httpStatus === 403
  );
  env.usersByUid.delete(OTHER_UID);
  env.docs.delete(`${COLLECTION_ADMINS}/${OTHER_UID}`);

  // Restore Firestore and resume safely with developer-supplied password.
  env.setTransactionFailPredicate(null);
  const resumed = await setupSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    expectedEmail: EXISTING_EMAIL,
    password: TEST_RESUME_PASSWORD,
    confirmPassword: TEST_RESUME_PASSWORD,
    resumeInterruptedSetup: true,
  });

  assert.equal(resumed.status, "SETUP_RESUMED_AND_COMPLETED");
  assert.equal(resumed.setupCompleted, true);
  assert.equal(resumed.lockPermanent, true);
  assert.equal(resumed.resumedFromInterrupted, true);
  assert.equal(env.updateUserCalls.length, 2);

  const lockDoc = env.docs.get(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`);
  assert.equal(lockDoc.status, "COMPLETED");
  assert.equal(lockDoc.setupCompleted, true);
  assert.equal(lockDoc.resumeInProgress, false);

  assertAdminIdentityPreserved(env, 1);
  assertPublicStatusStrictlyNonPii(env.docs);
  assertNoSecretsInFirestore(env.docs, ALL_TEST_SECRETS);
});

test("failure simulation: concurrent resume attempts allow exactly one winner and never corrupt permanent lock", async () => {
  const env = createSparkInMemoryEnv({
    onUpdateUser: async () => {
      await new Promise((resolve) => setTimeout(resolve, 15));
    },
  });

  // Seed interrupted lock owned by EXISTING_UID (simulating crash where lock remained IN_PROGRESS).
  env.docs.set(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`, {
    lockId: "ADMIN_CREDENTIAL_SETUP_SINGLETON",
    authMethod: AUTH_METHOD_EMAIL_PASSWORD,
    status: "IN_PROGRESS",
    setupCompleted: false,
    adminUid: EXISTING_UID,
    adminCode: ADMIN_CODE,
    operationId: "crashed-op-id",
    resumeInProgress: false,
  });

  const [r1, r2] = await Promise.allSettled([
    setupSparkAdminPasswordCore({
      db: env.db,
      auth: env.auth,
      serverTimestamp: env.serverTimestamp,
      targetAdminUid: EXISTING_UID,
      password: TEST_RESUME_PASSWORD,
      confirmPassword: TEST_RESUME_PASSWORD,
      resumeInterruptedSetup: true,
    }),
    setupSparkAdminPasswordCore({
      db: env.db,
      auth: env.auth,
      serverTimestamp: env.serverTimestamp,
      targetAdminUid: EXISTING_UID,
      password: TEST_RESUME_PASSWORD,
      confirmPassword: TEST_RESUME_PASSWORD,
      resumeInterruptedSetup: true,
    }),
  ]);

  const fulfilled = [r1, r2].filter((r) => r.status === "fulfilled");
  const rejected = [r1, r2].filter((r) => r.status === "rejected");
  assert.equal(fulfilled.length, 1);
  assert.equal(rejected.length, 1);
  assert.ok(
    ["SETUP_RESUME_IN_PROGRESS", "SETUP_ALREADY_LOCKED"].includes(rejected[0].reason.code)
  );
  assert.equal(env.updateUserCalls.length, 1);

  const lockDoc = env.docs.get(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`);
  assert.equal(lockDoc.status, "COMPLETED");
  assert.equal(lockDoc.setupCompleted, true);
  assert.equal(lockDoc.resumeInProgress, false);

  assertAdminIdentityPreserved(env, 1);
  assertPublicStatusStrictlyNonPii(env.docs);
  assertNoSecretsInFirestore(env.docs, ALL_TEST_SECRETS);
});

test("failure simulation: recovery Auth update failure preserves permanent lock and sessionVersion", async () => {
  const env = createSparkInMemoryEnv();
  await setupSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    password: TEST_PASSWORD,
    confirmPassword: TEST_PASSWORD,
  });

  env.setUpdateFailure(new Error("auth recovery outage"));
  await assert.rejects(
    () =>
      recoveryResetSparkAdminPasswordCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        targetAdminUid: EXISTING_UID,
        newPassword: TEST_NEW_PASSWORD,
        confirmPassword: TEST_NEW_PASSWORD,
      }),
    /auth recovery outage/
  );

  const lockDoc = env.docs.get(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`);
  assert.equal(lockDoc.status, "COMPLETED");
  assert.equal(lockDoc.setupCompleted, true);
  assert.equal(lockDoc.recoveryInProgress, false);
  assert.equal(lockDoc.recoveryStatus, "AUTH_UPDATE_FAILED");
  assert.equal(env.revokedRefreshUids.length, 0);
  assertAdminIdentityPreserved(env, 1);
  assertPublicStatusStrictlyNonPii(env.docs);
  assertNoSecretsInFirestore(env.docs, ALL_TEST_SECRETS);
});

test("failure simulation: recovery Firestore transaction failure marks FIRESTORE_PENDING and reconciles safely", async () => {
  const env = createSparkInMemoryEnv();
  await setupSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    password: TEST_PASSWORD,
    confirmPassword: TEST_PASSWORD,
  });

  env.setTransactionFailPredicate(({ staged }) =>
    staged.some((c) => c.path === `${COLLECTION_ADMINS}/${EXISTING_UID}`)
      ? new Error("firestore sessionVersion write failed")
      : null
  );

  await assert.rejects(
    () =>
      recoveryResetSparkAdminPasswordCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        targetAdminUid: EXISTING_UID,
        newPassword: TEST_NEW_PASSWORD,
        confirmPassword: TEST_NEW_PASSWORD,
      }),
    (err) => err.code === "RECOVERY_FIRESTORE_PENDING" && err.httpStatus === 503
  );

  const pendingLock = env.docs.get(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`);
  assert.equal(pendingLock.status, "COMPLETED");
  assert.equal(pendingLock.setupCompleted, true);
  assert.equal(pendingLock.recoveryInProgress, false);
  assert.equal(pendingLock.recoveryStatus, "FIRESTORE_PENDING");
  assert.equal(env.revokedRefreshUids.length, 0);
  assertAdminIdentityPreserved(env, 1);

  // Retry succeeds and reconciles sessionVersion + revocation while preserving permanent lock.
  env.setTransactionFailPredicate(null);
  const reconciled = await recoveryResetSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    newPassword: TEST_NEW_PASSWORD,
    confirmPassword: TEST_NEW_PASSWORD,
  });
  assert.equal(reconciled.status, "PASSWORD_RECOVERED");
  assert.equal(reconciled.sessionVersion, 2);
  assert.equal(reconciled.recoveryStatus, "COMPLETED");
  assert.equal(reconciled.setupLockPreserved, true);
  assert.deepEqual(env.revokedRefreshUids, [EXISTING_UID]);
  assertAdminIdentityPreserved(env, 2);
  assertPublicStatusStrictlyNonPii(env.docs);
  assertNoSecretsInFirestore(env.docs, ALL_TEST_SECRETS);
});

test("failure simulation: refresh-token revocation failure leaves REVOCATION_PENDING and retries without bumping sessionVersion", async () => {
  const env = createSparkInMemoryEnv();
  await setupSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    password: TEST_PASSWORD,
    confirmPassword: TEST_PASSWORD,
  });

  env.setRevokeFailure(new Error("token revocation outage"));
  await assert.rejects(
    () =>
      recoveryResetSparkAdminPasswordCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        targetAdminUid: EXISTING_UID,
        newPassword: TEST_NEW_PASSWORD,
        confirmPassword: TEST_NEW_PASSWORD,
      }),
    (err) => err.code === "REVOCATION_PENDING" && err.httpStatus === 503
  );

  const pendingLock = env.docs.get(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`);
  assert.equal(pendingLock.status, "COMPLETED");
  assert.equal(pendingLock.setupCompleted, true);
  assert.equal(pendingLock.recoveryInProgress, false);
  assert.equal(pendingLock.recoveryStatus, "REVOCATION_PENDING");
  assert.equal(pendingLock.revocationPendingForSessionVersion, 2);
  assertAdminIdentityPreserved(env, 2);

  // Dry-run revocation retry requires no password.
  const dryRetry = await retryRecoveryRevocationCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    dryRun: true,
  });
  assert.equal(dryRetry.status, "DRY_RUN_REVOCATION_RETRY_READY");
  assert.equal(dryRetry.recoveryStatus, "REVOCATION_PENDING");
  assert.equal(dryRetry.sessionVersion, 2);

  // Retry revocation without password: does NOT change password or increment sessionVersion again.
  const updatesBeforeRetry = env.updateUserCalls.length;
  const retryDone = await retryRecoveryRevocationCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
  });
  assert.equal(retryDone.status, "REVOCATION_COMPLETED");
  assert.equal(retryDone.sessionVersion, 2);
  assert.equal(retryDone.setupCompleted, true);
  assert.equal(retryDone.setupLockPreserved, true);
  assert.equal(env.updateUserCalls.length, updatesBeforeRetry);
  assert.deepEqual(env.revokedRefreshUids, [EXISTING_UID]);

  const finalLock = env.docs.get(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`);
  assert.equal(finalLock.status, "COMPLETED");
  assert.equal(finalLock.setupCompleted, true);
  assert.equal(finalLock.recoveryStatus, "COMPLETED");
  assert.equal(finalLock.recoveryInProgress, false);
  assert.equal(finalLock.revocationPendingForSessionVersion, null);

  assertAdminIdentityPreserved(env, 2);
  assertPublicStatusStrictlyNonPii(env.docs);
  assertNoSecretsInFirestore(env.docs, ALL_TEST_SECRETS);
});

test("repeated recovery resets increment sessionVersion monotonically and always preserve permanent lock", async () => {
  const env = createSparkInMemoryEnv();

  // Recovery refused before initial setup completes.
  await assert.rejects(
    () =>
      recoveryResetSparkAdminPasswordCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        targetAdminUid: EXISTING_UID,
        newPassword: TEST_NEW_PASSWORD,
        confirmPassword: TEST_NEW_PASSWORD,
      }),
    (err) => err.code === "SETUP_NOT_COMPLETED" && err.httpStatus === 409
  );

  await setupSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    password: TEST_PASSWORD,
    confirmPassword: TEST_PASSWORD,
  });

  // Passwordless dry-run recovery check.
  const dry = await recoveryResetSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    dryRun: true,
  });
  assert.equal(dry.status, "DRY_RUN_RECOVERY_READY");
  assert.equal(dry.sessionVersion, 1);
  assert.equal(dry.setupLockPreserved, true);

  // Repeated recovery resets: 1 -> 2 -> 3 -> 4.
  for (const [pw, expectedVersion] of [
    [TEST_NEW_PASSWORD, 2],
    [TEST_NEW_PASSWORD_2, 3],
    [TEST_PASSWORD, 4],
  ]) {
    const rec = await recoveryResetSparkAdminPasswordCore({
      db: env.db,
      auth: env.auth,
      serverTimestamp: env.serverTimestamp,
      targetAdminUid: EXISTING_UID,
      expectedEmail: EXISTING_EMAIL,
      newPassword: pw,
      confirmPassword: pw,
    });
    assert.equal(rec.status, "PASSWORD_RECOVERED");
    assert.equal(rec.sessionVersion, expectedVersion);
    assert.equal(rec.setupCompleted, true);
    assert.equal(rec.setupLockPreserved, true);
    assert.equal(rec.recoveryStatus, "COMPLETED");

    const lockDoc = env.docs.get(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`);
    assert.equal(lockDoc.status, "COMPLETED");
    assert.equal(lockDoc.setupCompleted, true);
    assertAdminIdentityPreserved(env, expectedVersion);
    assertPublicStatusStrictlyNonPii(env.docs);
    assertNoSecretsInFirestore(env.docs, ALL_TEST_SECRETS);
  }

  assert.equal(env.revokedRefreshUids.length, 3);
});
