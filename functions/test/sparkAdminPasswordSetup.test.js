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
} = require("../lib/sparkAdminPasswordSetup");

const EXISTING_UID = EXISTING_ADMIN_UID_DEFAULT;
const EXISTING_EMAIL = "omkarjankar0102@gmail.com";
const TEST_PASSWORD = "Spark#StrongPassword2026!";
const TEST_NEW_PASSWORD = "Spark#RecoveredPassword2027!";

function createSparkInMemoryEnv({
  adminClaims = { admin: true, role: ADMIN_ROLE },
  disabled = false,
  adminDocOverride = null,
  includeAdminDoc = true,
  failUpdateUserWith = null,
} = {}) {
  const docs = new Map();
  const usersByUid = new Map();
  const createUserCalls = [];
  const updateUserCalls = [];
  const revokedRefreshUids = [];
  let txChain = Promise.resolve();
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

  const db = {
    collection: (name) => ({
      path: name,
      doc: (id) => makeRef(`${name}/${id}`),
    }),
    async runTransaction(fn) {
      const run = txChain.then(async () => {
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
  };
}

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

  // Wrong UID
  await assert.rejects(
    () =>
      verifyExistingSparkAdminIdentity({
        db: env.db,
        auth: env.auth,
        targetAdminUid: "other_uid",
      }),
    (err) => err.code === "EXISTING_ADMIN_NOT_FOUND"
  );

  // Wrong expected email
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

  // Wrong expected admin code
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

  // Disabled Auth user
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

  // Missing custom claim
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

  // Inactive Firestore doc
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

test("setupSparkAdminPasswordCore dryRun validates without mutating Auth or Firestore", async () => {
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
    dryRun: true,
  });

  assert.equal(res.status, "DRY_RUN_READY");
  assert.equal(res.uid, EXISTING_UID);
  assert.equal(res.adminCode, ADMIN_CODE);
  assert.equal(res.setupCompleted, false);
  assert.equal(env.createUserCalls.length, 0);
  assert.equal(env.updateUserCalls.length, 0);
  assert.equal(env.docs.has(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`), false);
  assert.equal(env.docs.has(`${COLLECTION_APP_CONFIG}/${DOC_ADMIN_PROVISIONING}`), false);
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

  // Never created a second user; only password updated on existing UID.
  assert.equal(env.createUserCalls.length, 0);
  assert.equal(env.usersByUid.size, 1);
  assert.deepEqual(env.updateUserCalls, [{ uid: EXISTING_UID, keys: ["password"] }]);

  // Existing claims, email, and admin doc preserved intact.
  const user = env.usersByUid.get(EXISTING_UID);
  assert.equal(user.email, EXISTING_EMAIL);
  assert.deepEqual(user.customClaims, { admin: true, role: ADMIN_ROLE });
  const adminDoc = env.docs.get(`${COLLECTION_ADMINS}/${EXISTING_UID}`);
  assert.equal(adminDoc.adminCode, ADMIN_CODE);
  assert.equal(adminDoc.status, "ACTIVE");
  assert.equal(adminDoc.active, true);

  // Server lock completed permanently.
  const lockDoc = env.docs.get(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`);
  assert.equal(lockDoc.status, "COMPLETED");
  assert.equal(lockDoc.setupCompleted, true);
  assert.equal(lockDoc.adminUid, EXISTING_UID);
  assert.equal(lockDoc.adminCode, ADMIN_CODE);

  // Public provisioning doc is strictly non-PII.
  const pubDoc = env.docs.get(`${COLLECTION_APP_CONFIG}/${DOC_ADMIN_PROVISIONING}`);
  assert.equal(pubDoc.provisioned, true);
  assert.equal(pubDoc.setupCompleted, true);
  assert.equal(pubDoc.schemaVersion, 2);
  assert.equal("uid" in pubDoc, false);
  assert.equal("email" in pubDoc, false);
  assert.equal("adminCode" in pubDoc, false);
  assert.equal("password" in pubDoc, false);
  assert.equal("passwordHash" in pubDoc, false);

  // Repeated setup attempt permanently refused.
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

test("setupSparkAdminPasswordCore blocks concurrent race and rolls back IN_PROGRESS lock on Auth failure", async () => {
  // Concurrent race: only one succeeds, second sees SETUP_IN_PROGRESS or SETUP_ALREADY_LOCKED.
  const raceEnv = createSparkInMemoryEnv();
  const [r1, r2] = await Promise.allSettled([
    setupSparkAdminPasswordCore({
      db: raceEnv.db,
      auth: raceEnv.auth,
      serverTimestamp: raceEnv.serverTimestamp,
      targetAdminUid: EXISTING_UID,
      password: TEST_PASSWORD,
      confirmPassword: TEST_PASSWORD,
    }),
    setupSparkAdminPasswordCore({
      db: raceEnv.db,
      auth: raceEnv.auth,
      serverTimestamp: raceEnv.serverTimestamp,
      targetAdminUid: EXISTING_UID,
      password: TEST_PASSWORD,
      confirmPassword: TEST_PASSWORD,
    }),
  ]);
  const fulfilled = [r1, r2].filter((r) => r.status === "fulfilled");
  const rejected = [r1, r2].filter((r) => r.status === "rejected");
  assert.equal(fulfilled.length, 1);
  assert.equal(rejected.length, 1);
  assert.ok(["SETUP_IN_PROGRESS", "SETUP_ALREADY_LOCKED"].includes(rejected[0].reason.code));
  assert.equal(raceEnv.updateUserCalls.length, 1);

  // Transient Auth failure rolls back IN_PROGRESS reservation so retry succeeds.
  const retryEnv = createSparkInMemoryEnv({ failUpdateUserWith: new Error("transient network error") });
  await assert.rejects(
    () =>
      setupSparkAdminPasswordCore({
        db: retryEnv.db,
        auth: retryEnv.auth,
        serverTimestamp: retryEnv.serverTimestamp,
        targetAdminUid: EXISTING_UID,
        password: TEST_PASSWORD,
        confirmPassword: TEST_PASSWORD,
      }),
    /transient network error/
  );
  assert.equal(retryEnv.docs.has(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`), false);

  const retryRes = await setupSparkAdminPasswordCore({
    db: retryEnv.db,
    auth: retryEnv.auth,
    serverTimestamp: retryEnv.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    password: TEST_PASSWORD,
    confirmPassword: TEST_PASSWORD,
  });
  assert.equal(retryRes.status, "SETUP_COMPLETED");
});

test("recoveryResetSparkAdminPasswordCore requires prior lock, bumps sessionVersion, revokes tokens, and preserves lock", async () => {
  const env = createSparkInMemoryEnv();

  // Refused before initial setup completes.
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
    expectedEmail: EXISTING_EMAIL,
    password: TEST_PASSWORD,
    confirmPassword: TEST_PASSWORD,
  });

  // Dry-run recovery reset makes no mutations.
  const dry = await recoveryResetSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    newPassword: TEST_NEW_PASSWORD,
    confirmPassword: TEST_NEW_PASSWORD,
    dryRun: true,
  });
  assert.equal(dry.status, "DRY_RUN_RECOVERY_READY");
  assert.equal(dry.setupLockPreserved, true);
  assert.equal(env.revokedRefreshUids.length, 0);
  assert.equal(env.updateUserCalls.length, 1);

  // Real recovery reset rotates password, bumps sessionVersion, revokes tokens, preserves lock.
  const rec = await recoveryResetSparkAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: EXISTING_UID,
    expectedEmail: EXISTING_EMAIL,
    newPassword: TEST_NEW_PASSWORD,
    confirmPassword: TEST_NEW_PASSWORD,
  });
  assert.equal(rec.status, "PASSWORD_RECOVERED");
  assert.equal(rec.sessionVersion, 2);
  assert.equal(rec.setupCompleted, true);
  assert.equal(rec.setupLockPreserved, true);
  assert.deepEqual(env.revokedRefreshUids, [EXISTING_UID]);
  assert.equal(env.createUserCalls.length, 0);

  const adminDoc = env.docs.get(`${COLLECTION_ADMINS}/${EXISTING_UID}`);
  assert.equal(adminDoc.sessionVersion, 2);
  assert.equal(adminDoc.adminCode, ADMIN_CODE);
  assert.equal(adminDoc.email, EXISTING_EMAIL);

  const lockDoc = env.docs.get(`${COLLECTION_SERVER_LOCKS}/${DOC_ADMIN_SETUP_LOCK}`);
  assert.equal(lockDoc.setupCompleted, true);
  assert.equal(lockDoc.status, "COMPLETED");

  const pubDoc = env.docs.get(`${COLLECTION_APP_CONFIG}/${DOC_ADMIN_PROVISIONING}`);
  assert.equal(pubDoc.setupCompleted, true);
  assert.equal(pubDoc.provisioned, true);
});
