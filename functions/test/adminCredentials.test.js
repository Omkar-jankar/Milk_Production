"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const {
  EXISTING_ADMIN_UID_DEFAULT,
  COLLECTION_ADMIN_CREDENTIALS,
  COLLECTION_ADMIN_USER_IDS,
  COLLECTION_ADMIN_RATE_LIMITS,
  DOC_ADMIN_SETUP_LOCK,
  MAX_FAILED_ATTEMPTS,
  BASE_LOCKOUT_MILLIS,
  IP_BURST_LIMIT,
  getAdminSetupStatusCore,
  completeAdminCredentialSetupCore,
  loginAdminWithCredentialsCore,
  recoveryResetAdminPasswordCore,
  verifyPasswordScrypt,
} = require("../lib/adminCredentials");

const TEST_SETUP_CODE = "S".repeat(36);
const TEST_ADMIN_UID = EXISTING_ADMIN_UID_DEFAULT;
const TEST_ADMIN_EMAIL = "admin-test@example.com";
const TEST_ADMIN_MOBILE = "9876543210";
const TEST_CHOSEN_ID = "GlobalOps.01";
const TEST_PASSWORD = "Strong#AdminPassword2026!";
const TEST_NEW_PASSWORD = "Recovered#Password2027!";

function createInMemoryEnv() {
  const docs = new Map();
  const usersByUid = new Map();
  const revokedRefreshUids = [];
  let txChain = Promise.resolve();
  let clock = 1760000000000;

  const clone = (v) => (v === undefined ? undefined : JSON.parse(JSON.stringify(v)));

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
          create(ref, data) {
            if (docs.has(ref.path)) {
              const err = new Error(`Already exists: ${ref.path}`);
              err.code = 6;
              throw err;
            }
            staged.push({ op: "set", path: ref.path, data: clone(data) });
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
    async verifyIdToken(token) {
      const parsed = JSON.parse(token);
      const u = usersByUid.get(parsed.uid);
      if (!u) throw new Error("not found");
      return { uid: u.uid, ...(parsed.overrideClaims || u.customClaims || {}) };
    },
    async createCustomToken(uid, claims) {
      return `custom_tok_${uid}_${Buffer.from(JSON.stringify(claims)).toString("base64url")}`;
    },
    async revokeRefreshTokens(uid) {
      revokedRefreshUids.push(uid);
    },
    _setUser(user) {
      usersByUid.set(user.uid, clone(user));
    },
    _userCount() {
      return usersByUid.size;
    },
    _revokedRefreshUids() {
      return [...revokedRefreshUids];
    },
  };

  // Seed EXISTING Global Admin in Auth + Firestore (never creating a second Admin)
  auth._setUser({
    uid: TEST_ADMIN_UID,
    email: TEST_ADMIN_EMAIL,
    disabled: false,
    customClaims: { admin: true, role: "ADMIN", adminCode: "ADM-001", adminClaimVersion: 1 },
  });
  docs.set(`admins/${TEST_ADMIN_UID}`, {
    uid: TEST_ADMIN_UID,
    email: TEST_ADMIN_EMAIL,
    adminName: "Existing Global Admin",
    mobileNumber: TEST_ADMIN_MOBILE,
    adminCode: "ADM-001",
    role: "ADMIN",
    status: "ACTIVE",
    active: true,
    sessionVersion: 1,
  });
  docs.set("app_config/admin_provisioning", {
    provisioned: true,
    setupCompleted: false,
    schemaVersion: 1,
  });

  return {
    db,
    auth,
    docs,
    usersByUid,
    serverTimestamp: () => ({ _ts: ++clock }),
    now: () => clock,
    advanceClock: (ms) => {
      clock += ms;
    },
  };
}

test("1. One-time setup binds User ID + scrypt password to existing Admin UID, preserves Admin doc/claims, and permanently locks", async () => {
  const env = createInMemoryEnv();
  const originalAdminDoc = JSON.stringify(env.docs.get(`admins/${TEST_ADMIN_UID}`));

  const before = await getAdminSetupStatusCore({ db: env.db });
  assert.deepEqual(before, { provisioned: true, setupCompleted: false, schemaVersion: 1 });

  const result = await completeAdminCredentialSetupCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: TEST_ADMIN_UID,
    input: {
      userId: TEST_CHOSEN_ID,
      password: TEST_PASSWORD,
      confirmPassword: TEST_PASSWORD,
    },
    authorization: {
      setupCode: TEST_SETUP_CODE,
      configuredSetupCode: TEST_SETUP_CODE,
    },
  });

  assert.equal(result.status, "SETUP_COMPLETED");
  assert.equal(result.setupCompleted, true);
  assert.equal(result.uid, TEST_ADMIN_UID);
  assert.equal(result.adminCode, "ADM-001");
  assert.equal(env.auth._userCount(), 1);
  assert.equal(JSON.stringify(env.docs.get(`admins/${TEST_ADMIN_UID}`)), originalAdminDoc);

  // Verify credential record uses scrypt + unique random salt with zero plaintext password
  const cred = env.docs.get(`${COLLECTION_ADMIN_CREDENTIALS}/${TEST_ADMIN_UID}`);
  assert.equal(cred.passwordAlgo, "scrypt-v1");
  assert.equal(cred.userId, TEST_CHOSEN_ID.toLowerCase());
  assert.equal(cred.userIdDisplay, TEST_CHOSEN_ID);
  assert.equal(cred.passwordSalt.length, 64);
  assert.equal(cred.passwordHash.length, 128);
  assert.equal(JSON.stringify(cred).includes(TEST_PASSWORD), false);
  assert.equal(await verifyPasswordScrypt(TEST_PASSWORD, cred.passwordSalt, cred.passwordHash, cred.scryptParams), true);

  // Verify permanent server-side lock & strictly non-PII public status
  const lockDoc = env.docs.get(`server_locks/${DOC_ADMIN_SETUP_LOCK}`);
  assert.equal(lockDoc.setupCompleted, true);
  assert.equal(lockDoc.adminUid, TEST_ADMIN_UID);

  const publicStatus = env.docs.get("app_config/admin_provisioning");
  assert.equal(publicStatus.provisioned, true);
  assert.equal(publicStatus.setupCompleted, true);
  assert.equal(publicStatus.uid, undefined);
  assert.equal(publicStatus.adminUid, undefined);
  assert.equal(publicStatus.email, undefined);
  assert.equal(publicStatus.userId, undefined);
  assert.equal(publicStatus.passwordHash, undefined);

  const after = await getAdminSetupStatusCore({ db: env.db });
  assert.deepEqual(after, { provisioned: true, setupCompleted: true, schemaVersion: 2 });
});

test("2. Second and concurrent setup requests are permanently rejected with 409 SETUP_ALREADY_LOCKED", async () => {
  const env = createInMemoryEnv();

  const race = await Promise.allSettled([
    completeAdminCredentialSetupCore({
      db: env.db,
      auth: env.auth,
      serverTimestamp: env.serverTimestamp,
      targetAdminUid: TEST_ADMIN_UID,
      input: { userId: "FirstAdminId", password: TEST_PASSWORD, confirmPassword: TEST_PASSWORD },
      authorization: { setupCode: TEST_SETUP_CODE, configuredSetupCode: TEST_SETUP_CODE },
    }),
    completeAdminCredentialSetupCore({
      db: env.db,
      auth: env.auth,
      serverTimestamp: env.serverTimestamp,
      targetAdminUid: TEST_ADMIN_UID,
      input: { userId: "SecondAdminId", password: TEST_PASSWORD, confirmPassword: TEST_PASSWORD },
      authorization: { setupCode: TEST_SETUP_CODE, configuredSetupCode: TEST_SETUP_CODE },
    }),
  ]);

  assert.equal(race.filter((r) => r.status === "fulfilled").length, 1);
  assert.equal(race.filter((r) => r.status === "rejected" && r.reason.code === "SETUP_ALREADY_LOCKED").length, 1);

  await assert.rejects(
    () =>
      completeAdminCredentialSetupCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        targetAdminUid: TEST_ADMIN_UID,
        input: { userId: "ThirdAdminId", password: TEST_PASSWORD, confirmPassword: TEST_PASSWORD },
        authorization: { setupCode: TEST_SETUP_CODE, configuredSetupCode: TEST_SETUP_CODE },
      }),
    (err) => err.code === "SETUP_ALREADY_LOCKED" && err.httpStatus === 409
  );
  assert.equal(env.auth._userCount(), 1);
});

test("3. Setup validates authorization code, password strength/mismatch, reserved prefixes, and User ID uniqueness", async () => {
  const env = createInMemoryEnv();

  // Missing / wrong setup code
  await assert.rejects(
    () =>
      completeAdminCredentialSetupCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD, confirmPassword: TEST_PASSWORD },
        authorization: { setupCode: "", configuredSetupCode: TEST_SETUP_CODE },
      }),
    (err) => err.code === "UNAUTHENTICATED" && err.httpStatus === 401
  );
  await assert.rejects(
    () =>
      completeAdminCredentialSetupCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD, confirmPassword: TEST_PASSWORD },
        authorization: { setupCode: "X".repeat(36), configuredSetupCode: TEST_SETUP_CODE },
      }),
    (err) => err.code === "PERMISSION_DENIED" && err.httpStatus === 403
  );

  // Reserved prefixes
  for (const reserved of ["OWN-1234", "cust-0001"]) {
    await assert.rejects(
      () =>
        completeAdminCredentialSetupCore({
          db: env.db,
          auth: env.auth,
          serverTimestamp: env.serverTimestamp,
          input: { userId: reserved, password: TEST_PASSWORD, confirmPassword: TEST_PASSWORD },
          authorization: { setupCode: TEST_SETUP_CODE, configuredSetupCode: TEST_SETUP_CODE },
        }),
      (err) => err.code === "RESERVED_USER_ID"
    );
  }

  // Weak password & mismatch
  await assert.rejects(
    () =>
      completeAdminCredentialSetupCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        input: { userId: TEST_CHOSEN_ID, password: "weakpassword", confirmPassword: "weakpassword" },
        authorization: { setupCode: TEST_SETUP_CODE, configuredSetupCode: TEST_SETUP_CODE },
      }),
    (err) => err.code === "WEAK_PASSWORD"
  );
  await assert.rejects(
    () =>
      completeAdminCredentialSetupCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD, confirmPassword: "Different#Password1" },
        authorization: { setupCode: TEST_SETUP_CODE, configuredSetupCode: TEST_SETUP_CODE },
      }),
    (err) => err.code === "PASSWORD_MISMATCH"
  );

  // Duplicate User ID already reserved
  env.docs.set(`${COLLECTION_ADMIN_USER_IDS}/${TEST_CHOSEN_ID.toLowerCase()}`, {
    uid: "other_uid",
    adminCode: "ADM-999",
  });
  await assert.rejects(
    () =>
      completeAdminCredentialSetupCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD, confirmPassword: TEST_PASSWORD },
        authorization: { setupCode: TEST_SETUP_CODE, configuredSetupCode: TEST_SETUP_CODE },
      }),
    (err) => err.code === "USER_ID_TAKEN" && err.httpStatus === 409
  );
});

test("4. Login accepts case-insensitive chosen User ID + Password, mints custom token, and never exposes hashes/salts", async () => {
  const env = createInMemoryEnv();
  await completeAdminCredentialSetupCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD, confirmPassword: TEST_PASSWORD },
    authorization: { setupCode: TEST_SETUP_CODE, configuredSetupCode: TEST_SETUP_CODE },
  });

  const loginRes = await loginAdminWithCredentialsCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    nowMillis: env.now(),
    clientIp: "203.0.113.10",
    input: { userId: TEST_CHOSEN_ID.toUpperCase(), password: TEST_PASSWORD },
  });

  assert.equal(loginRes.uid, TEST_ADMIN_UID);
  assert.equal(loginRes.adminCode, "ADM-001");
  assert.ok(loginRes.customToken.startsWith(`custom_tok_${TEST_ADMIN_UID}_`));
  assert.equal(loginRes.passwordHash, undefined);
  assert.equal(loginRes.passwordSalt, undefined);
  assert.equal(loginRes.scryptParams, undefined);
});

test("5. Wrong passwords trigger progressive lockout; IP burst triggers RATE_LIMITED; disabled Auth/doc blocks login", async () => {
  const env = createInMemoryEnv();
  await completeAdminCredentialSetupCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD, confirmPassword: TEST_PASSWORD },
    authorization: { setupCode: TEST_SETUP_CODE, configuredSetupCode: TEST_SETUP_CODE },
  });

  // Trigger lockout after MAX_FAILED_ATTEMPTS consecutive wrong passwords
  for (let i = 0; i < MAX_FAILED_ATTEMPTS - 1; i++) {
    await assert.rejects(
      () =>
        loginAdminWithCredentialsCore({
          db: env.db,
          auth: env.auth,
          serverTimestamp: env.serverTimestamp,
          nowMillis: env.now(),
          clientIp: "198.51.100.1",
          input: { userId: TEST_CHOSEN_ID, password: "Wrong#Password9" },
        }),
      (err) => err.code === "INVALID_CREDENTIALS" && err.httpStatus === 401
    );
  }
  await assert.rejects(
    () =>
      loginAdminWithCredentialsCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        nowMillis: env.now(),
        clientIp: "198.51.100.1",
        input: { userId: TEST_CHOSEN_ID, password: "Wrong#Password9" },
      }),
    (err) => err.code === "ACCOUNT_LOCKED" && err.httpStatus === 429
  );

  // Even the correct password is blocked while locked
  await assert.rejects(
    () =>
      loginAdminWithCredentialsCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        nowMillis: env.now(),
        clientIp: "198.51.100.1",
        input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD },
      }),
    (err) => err.code === "ACCOUNT_LOCKED" && err.httpStatus === 429
  );

  // Advance past lockout -> succeeds and resets counters
  env.advanceClock(BASE_LOCKOUT_MILLIS + 1000);
  const recovered = await loginAdminWithCredentialsCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    nowMillis: env.now(),
    clientIp: "198.51.100.1",
    input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD },
  });
  assert.equal(recovered.uid, TEST_ADMIN_UID);

  // IP burst throttling
  const noisyIp = "192.0.2.99";
  for (let i = 0; i < IP_BURST_LIMIT; i++) {
    await loginAdminWithCredentialsCore({
      db: env.db,
      auth: env.auth,
      serverTimestamp: env.serverTimestamp,
      nowMillis: env.now(),
      clientIp: noisyIp,
      input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD },
    });
  }
  await assert.rejects(
    () =>
      loginAdminWithCredentialsCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        nowMillis: env.now(),
        clientIp: noisyIp,
        input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD },
      }),
    (err) => err.code === "RATE_LIMITED" && err.httpStatus === 429
  );

  // Inactive Firestore admin doc blocks login even with valid password
  const adminKey = `admins/${TEST_ADMIN_UID}`;
  env.docs.set(adminKey, { ...env.docs.get(adminKey), status: "DISABLED", active: false });
  await assert.rejects(
    () =>
      loginAdminWithCredentialsCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        nowMillis: env.now(),
        clientIp: "203.0.113.55",
        input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD },
      }),
    (err) => err.code === "ACCOUNT_DISABLED" && err.httpStatus === 403
  );

  // Restore active doc, revoke custom claim -> blocks login
  env.docs.set(adminKey, { ...env.docs.get(adminKey), status: "ACTIVE", active: true });
  env.auth._setUser({
    uid: TEST_ADMIN_UID,
    email: TEST_ADMIN_EMAIL,
    disabled: false,
    customClaims: { admin: false, role: "OWNER" },
  });
  await assert.rejects(
    () =>
      loginAdminWithCredentialsCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        nowMillis: env.now(),
        clientIp: "203.0.113.56",
        input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD },
      }),
    (err) => err.code === "MISSING_ADMIN_CLAIM" && err.httpStatus === 403
  );
});

test("6. Developer recovery password reset rotates scrypt hash, clears lockout, bumps sessionVersion, and keeps setupCompleted lock intact", async () => {
  const env = createInMemoryEnv();
  await completeAdminCredentialSetupCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD, confirmPassword: TEST_PASSWORD },
    authorization: { setupCode: TEST_SETUP_CODE, configuredSetupCode: TEST_SETUP_CODE },
  });

  // Lock the account first
  const credKey = `${COLLECTION_ADMIN_CREDENTIALS}/${TEST_ADMIN_UID}`;
  const prevSalt = env.docs.get(credKey).passwordSalt;
  env.docs.set(credKey, {
    ...env.docs.get(credKey),
    failedAttempts: 0,
    lockoutCount: 2,
    lockedUntilMillis: env.now() + 60 * 60 * 1000,
  });

  const reset = await recoveryResetAdminPasswordCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    targetAdminUid: TEST_ADMIN_UID,
    newPassword: TEST_NEW_PASSWORD,
    confirmPassword: TEST_NEW_PASSWORD,
  });

  assert.equal(reset.status, "PASSWORD_RECOVERED");
  assert.equal(reset.setupLockPreserved, true);
  assert.equal(reset.sessionVersion, 2);
  assert.deepEqual(env.auth._revokedRefreshUids(), [TEST_ADMIN_UID]);
  assert.notEqual(env.docs.get(credKey).passwordSalt, prevSalt);

  // Setup lock remains permanently true
  const statusAfter = await getAdminSetupStatusCore({ db: env.db });
  assert.equal(statusAfter.setupCompleted, true);
  assert.equal(env.docs.get(`server_locks/${DOC_ADMIN_SETUP_LOCK}`).setupCompleted, true);

  // Old password fails, new password succeeds immediately
  await assert.rejects(
    () =>
      loginAdminWithCredentialsCore({
        db: env.db,
        auth: env.auth,
        serverTimestamp: env.serverTimestamp,
        nowMillis: env.now(),
        clientIp: "203.0.113.70",
        input: { userId: TEST_CHOSEN_ID, password: TEST_PASSWORD },
      }),
    (err) => err.code === "INVALID_CREDENTIALS"
  );

  const loginOk = await loginAdminWithCredentialsCore({
    db: env.db,
    auth: env.auth,
    serverTimestamp: env.serverTimestamp,
    nowMillis: env.now(),
    clientIp: "203.0.113.70",
    input: { userId: TEST_CHOSEN_ID, password: TEST_NEW_PASSWORD },
  });
  assert.equal(loginOk.uid, TEST_ADMIN_UID);
  assert.equal(loginOk.sessionVersion, 2);
  // Ensure rate-limit docs were tracked only server-side
  assert.ok(env.docs.size > 0);
  const hasRateLimitKey = [...env.docs.keys()].some((k) => k.startsWith(`${COLLECTION_ADMIN_RATE_LIMITS}/`));
  assert.equal(hasRateLimitKey, true);
  // Confirm zero plaintext secrets leaked in any stored doc
  const allSerialized = JSON.stringify([...env.docs.values()]);
  assert.equal(allSerialized.includes(TEST_PASSWORD), false);
  assert.equal(allSerialized.includes(TEST_NEW_PASSWORD), false);
  assert.equal(allSerialized.includes(TEST_SETUP_CODE), false);
  // Ensure crypto import stays exercised for digest sanity
  assert.equal(crypto.createHash("sha256").update("ok").digest("hex").length, 64);
});
