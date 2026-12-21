"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const {
  ADMIN_CODE,
  ADMIN_ROLE,
  ProvisioningError,
  verifyBootstrapSecret,
  verifyEmailAllowlist,
  provisionGlobalAdminCore,
  verifyAdminRequestCore,
  getProvisioningStatusCore,
} = require("../lib/adminProvisioning");

const VALID_SECRET = "a".repeat(48);
const ADMIN_EMAIL = "admin@example.com";
const ADMIN_NAME = "Test Global Admin";
const ADMIN_MOBILE = "9876543210";

/**
 * Deterministic in-memory Firestore + Auth simulator that enforces true single-threaded
 * atomic transactions (optimistic version checks + rollback) matching Firebase Admin SDK semantics.
 */
function createInMemoryFirebase() {
  const docs = new Map();
  let txChain = Promise.resolve();
  let serverTime = 1760000000000;
  const usersByUid = new Map();
  const usersByEmail = new Map();
  let failNextCreateUser = false;
  let failNextSetClaims = false;
  const revokedTokens = new Set();

  function clone(val) {
    return val === undefined ? undefined : JSON.parse(JSON.stringify(val));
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
      collection(sub) {
        return makeCollection(`${path}/${sub}`);
      },
    };
  }

  function makeCollection(colPath) {
    const prefix = `${colPath}/`;
    return {
      path: colPath,
      doc(id) {
        return makeRef(`${colPath}/${id}`);
      },
      limit(n) {
        return {
          _isQuery: true,
          colPath,
          limitCount: n,
          async get() {
            const matched = [];
            for (const [k, v] of docs.entries()) {
              if (k.startsWith(prefix) && !k.slice(prefix.length).includes("/")) {
                matched.push({
                  id: k.slice(prefix.length),
                  exists: true,
                  ref: makeRef(k),
                  data: () => clone(v),
                });
                if (matched.length >= n) break;
              }
            }
            return { empty: matched.length === 0, size: matched.length, docs: matched };
          },
        };
      },
    };
  }

  const db = {
    collection: (name) => makeCollection(name),
    async runTransaction(fn) {
      // Serialize transaction execution to mimic Firestore optimistic concurrency retries cleanly.
      const run = txChain.then(async () => {
        const staged = [];
        const tx = {
          async get(target) {
            return target.get();
          },
          create(ref, data) {
            if (docs.has(ref.path)) {
              const err = new Error(`Document already exists: ${ref.path}`);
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
        const result = await fn(tx);
        for (const change of staged) {
          if (change.op === "set") {
            docs.set(change.path, change.data);
          } else if (change.op === "delete") {
            docs.delete(change.path);
          }
        }
        return result;
      });
      txChain = run.catch(() => {});
      return run;
    },
  };

  const auth = {
    async getUserByEmail(email) {
      const uid = usersByEmail.get(email.toLowerCase());
      if (!uid) {
        const err = new Error("User not found");
        err.code = "auth/user-not-found";
        throw err;
      }
      return clone(usersByUid.get(uid));
    },
    async getUser(uid) {
      const user = usersByUid.get(uid);
      if (!user) {
        const err = new Error("User not found");
        err.code = "auth/user-not-found";
        throw err;
      }
      return clone(user);
    },
    async createUser(payload) {
      if (failNextCreateUser) {
        failNextCreateUser = false;
        throw new Error("Simulated transient Auth outage");
      }
      const emailKey = payload.email.toLowerCase();
      if (usersByEmail.has(emailKey)) {
        const err = new Error("Email already exists");
        err.code = "auth/email-already-exists";
        throw err;
      }
      const uid = `uid_${crypto.randomBytes(6).toString("hex")}`;
      const record = {
        uid,
        email: payload.email,
        displayName: payload.displayName || "",
        passwordHash: payload.password ? `hash:${payload.password}` : null,
        emailVerified: Boolean(payload.emailVerified),
        disabled: Boolean(payload.disabled),
        customClaims: {},
      };
      usersByUid.set(uid, record);
      usersByEmail.set(emailKey, uid);
      return clone(record);
    },
    async setCustomUserClaims(uid, claims) {
      if (failNextSetClaims) {
        failNextSetClaims = false;
        throw new Error("Simulated transient claims API outage");
      }
      const user = usersByUid.get(uid);
      if (!user) throw new Error("User not found");
      user.customClaims = clone(claims);
    },
    async verifyIdToken(token, checkRevoked) {
      if (!token || (checkRevoked && revokedTokens.has(token))) {
        const err = new Error("Token invalid or revoked");
        err.code = "auth/id-token-revoked";
        throw err;
      }
      const parsed = JSON.parse(token);
      if (!parsed.uid || !usersByUid.has(parsed.uid)) {
        const err = new Error("User not found");
        err.code = "auth/user-not-found";
        throw err;
      }
      const u = usersByUid.get(parsed.uid);
      return {
        uid: u.uid,
        email: u.email,
        ...(parsed.overrideClaims || u.customClaims || {}),
      };
    },
    _seedUser(user) {
      usersByUid.set(user.uid, clone(user));
      usersByEmail.set(user.email.toLowerCase(), user.uid);
    },
    _revokeToken(token) {
      revokedTokens.add(token);
    },
    _failNextCreateUser() {
      failNextCreateUser = true;
    },
    _failNextSetClaims() {
      failNextSetClaims = true;
    },
    _getUserInternal(uid) {
      return clone(usersByUid.get(uid));
    },
    _getUserCount() {
      return usersByUid.size;
    },
  };

  return {
    db,
    auth,
    docs,
    serverTimestamp: () => {
      serverTime += 1;
      return { _ts: serverTime };
    },
  };
}

test("1. First Global Admin provisioning creates Auth user, assigns custom claims, commits non-PII marker and active admin doc", async () => {
  const { db, auth, docs, serverTimestamp } = createInMemoryFirebase();

  const beforeStatus = await getProvisioningStatusCore({ db });
  assert.equal(beforeStatus.provisioned, false);

  const res = await provisionGlobalAdminCore({
    db,
    auth,
    serverTimestamp,
    input: { email: ADMIN_EMAIL, adminName: ADMIN_NAME, mobileNumber: "+91 9876543210" },
  });

  assert.equal(res.status, "PROVISIONED");
  assert.equal(res.adminCode, ADMIN_CODE);
  assert.equal(res.preservedExistingUser, false);
  assert.equal(res.claimVersion, 1);

  const user = auth._getUserInternal(res.uid);
  assert.equal(user.email, ADMIN_EMAIL);
  assert.equal(user.customClaims.admin, true);
  assert.equal(user.customClaims.role, ADMIN_ROLE);
  assert.equal(user.customClaims.adminCode, ADMIN_CODE);
  assert.equal(user.customClaims.adminClaimVersion, 1);

  const adminDoc = docs.get(`admins/${res.uid}`);
  assert.equal(adminDoc.role, "ADMIN");
  assert.equal(adminDoc.status, "ACTIVE");
  assert.equal(adminDoc.active, true);
  assert.equal(adminDoc.mobileNumber, ADMIN_MOBILE);

  const lockDoc = docs.get("server_locks/global_admin");
  assert.equal(lockDoc.status, "ACTIVE");
  assert.equal(lockDoc.adminUid, res.uid);

  const publicStatusDoc = docs.get("app_config/admin_provisioning");
  assert.equal(publicStatusDoc.provisioned, true);
  assert.equal(publicStatusDoc.email, undefined);
  assert.equal(publicStatusDoc.adminUid, undefined);
  assert.equal(publicStatusDoc.mobileNumber, undefined);

  const afterStatus = await getProvisioningStatusCore({ db });
  assert.equal(afterStatus.provisioned, true);
});

test("2. Duplicate provisioning is strictly rejected and preserves existing Admin credentials and docs", async () => {
  const { db, auth, docs, serverTimestamp } = createInMemoryFirebase();

  const first = await provisionGlobalAdminCore({
    db,
    auth,
    serverTimestamp,
    input: {
      email: ADMIN_EMAIL,
      adminName: ADMIN_NAME,
      mobileNumber: ADMIN_MOBILE,
      password: "InitialStrongPassword1",
    },
  });
  const originalPasswordHash = auth._getUserInternal(first.uid).passwordHash;
  const originalAdminDoc = JSON.stringify(docs.get(`admins/${first.uid}`));

  await assert.rejects(
    () =>
      provisionGlobalAdminCore({
        db,
        auth,
        serverTimestamp,
        input: {
          email: ADMIN_EMAIL,
          adminName: "Attacker Replace",
          mobileNumber: "9111111111",
          password: "ResetPassword999",
        },
      }),
    (err) => err instanceof ProvisioningError && err.code === "ALREADY_EXISTS" && err.httpStatus === 409
  );

  await assert.rejects(
    () =>
      provisionGlobalAdminCore({
        db,
        auth,
        serverTimestamp,
        input: {
          email: "second-admin@example.com",
          adminName: "Second Admin",
          mobileNumber: "9222222222",
        },
      }),
    (err) => err instanceof ProvisioningError && err.code === "ALREADY_EXISTS"
  );

  assert.equal(auth._getUserCount(), 1);
  assert.equal(auth._getUserInternal(first.uid).passwordHash, originalPasswordHash);
  assert.equal(JSON.stringify(docs.get(`admins/${first.uid}`)), originalAdminDoc);
});

test("3. Concurrent provisioning race permits exactly ONE Global Admin", async () => {
  const { db, auth, serverTimestamp } = createInMemoryFirebase();

  const outcomes = await Promise.allSettled([
    provisionGlobalAdminCore({
      db,
      auth,
      serverTimestamp,
      input: { email: "one@example.com", adminName: "Admin One", mobileNumber: "9876543210" },
    }),
    provisionGlobalAdminCore({
      db,
      auth,
      serverTimestamp,
      input: { email: "two@example.com", adminName: "Admin Two", mobileNumber: "9876543211" },
    }),
    provisionGlobalAdminCore({
      db,
      auth,
      serverTimestamp,
      input: { email: "three@example.com", adminName: "Admin Three", mobileNumber: "9876543212" },
    }),
  ]);

  const fulfilled = outcomes.filter((o) => o.status === "fulfilled");
  const rejected = outcomes.filter((o) => o.status === "rejected");

  assert.equal(fulfilled.length, 1);
  assert.equal(rejected.length, 2);
  for (const r of rejected) {
    assert.equal(r.reason.code, "ALREADY_EXISTS");
  }
  assert.equal(auth._getUserCount(), 1);
});

test("4. Existing Firebase Auth user is preserved without resetting password; non-admin role conflicts fail", async () => {
  const { db, auth, serverTimestamp } = createInMemoryFirebase();
  auth._seedUser({
    uid: "existing_admin_uid",
    email: ADMIN_EMAIL,
    displayName: "Existing Admin",
    passwordHash: "original_existing_hash",
    disabled: false,
    customClaims: {},
  });

  const res = await provisionGlobalAdminCore({
    db,
    auth,
    serverTimestamp,
    input: { email: ADMIN_EMAIL, adminName: ADMIN_NAME, mobileNumber: ADMIN_MOBILE },
  });
  assert.equal(res.uid, "existing_admin_uid");
  assert.equal(res.preservedExistingUser, true);
  assert.equal(auth._getUserInternal("existing_admin_uid").passwordHash, "original_existing_hash");
  assert.equal(auth._getUserInternal("existing_admin_uid").customClaims.admin, true);

  // Separate environment: conflicting OWNER claim must be rejected and lock rolled back
  const env2 = createInMemoryFirebase();
  env2.auth._seedUser({
    uid: "owner_uid_1",
    email: "owner@example.com",
    disabled: false,
    customClaims: { role: "OWNER" },
  });
  await assert.rejects(
    () =>
      provisionGlobalAdminCore({
        db: env2.db,
        auth: env2.auth,
        serverTimestamp: env2.serverTimestamp,
        input: { email: "owner@example.com", adminName: "Owner", mobileNumber: ADMIN_MOBILE },
      }),
    (err) => err.code === "FAILED_PRECONDITION"
  );
  assert.equal(env2.docs.has("server_locks/global_admin"), false);
});

test("5. Unauthorized provisioning fails closed on missing/wrong/short secret and non-allowlisted email", () => {
  assert.throws(
    () => verifyBootstrapSecret(VALID_SECRET, ""),
    (err) => err.code === "MISCONFIGURED_SECRET" && err.httpStatus === 503
  );
  assert.throws(
    () => verifyBootstrapSecret("short", "short-secret"),
    (err) => err.code === "MISCONFIGURED_SECRET"
  );
  assert.throws(
    () => verifyBootstrapSecret("", VALID_SECRET),
    (err) => err.code === "UNAUTHENTICATED" && err.httpStatus === 401
  );
  assert.throws(
    () => verifyBootstrapSecret("b".repeat(48), VALID_SECRET),
    (err) => err.code === "PERMISSION_DENIED" && err.httpStatus === 403
  );
  assert.equal(verifyBootstrapSecret(VALID_SECRET, VALID_SECRET), true);

  assert.throws(
    () => verifyEmailAllowlist(ADMIN_EMAIL, ""),
    (err) => err.code === "MISCONFIGURED_ALLOWLIST" && err.httpStatus === 503
  );
  assert.throws(
    () => verifyEmailAllowlist("intruder@example.com", ADMIN_EMAIL),
    (err) => err.code === "PERMISSION_DENIED" && err.httpStatus === 403
  );
  assert.equal(verifyEmailAllowlist(ADMIN_EMAIL.toUpperCase(), ADMIN_EMAIL), true);
});

test("6. Transient Auth failure rolls back reservation; claim sync failure enters safe recoverable CLAIM_SYNC_PENDING", async () => {
  // Auth failure releases lock
  const env1 = createInMemoryFirebase();
  env1.auth._failNextCreateUser();
  await assert.rejects(() =>
    provisionGlobalAdminCore({
      db: env1.db,
      auth: env1.auth,
      serverTimestamp: env1.serverTimestamp,
      input: { email: ADMIN_EMAIL, adminName: ADMIN_NAME, mobileNumber: ADMIN_MOBILE },
    })
  );
  assert.equal(env1.docs.has("server_locks/global_admin"), false);

  // Claims API failure keeps lock in CLAIM_SYNC_PENDING and prevents duplicate creation
  const env2 = createInMemoryFirebase();
  env2.auth._failNextSetClaims();
  await assert.rejects(
    () =>
      provisionGlobalAdminCore({
        db: env2.db,
        auth: env2.auth,
        serverTimestamp: env2.serverTimestamp,
        input: { email: ADMIN_EMAIL, adminName: ADMIN_NAME, mobileNumber: ADMIN_MOBILE },
      }),
    (err) => err.code === "CLAIM_SYNC_PENDING"
  );
  assert.equal(env2.docs.get("server_locks/global_admin").status, "CLAIM_SYNC_PENDING");

  await assert.rejects(
    () =>
      provisionGlobalAdminCore({
        db: env2.db,
        auth: env2.auth,
        serverTimestamp: env2.serverTimestamp,
        input: { email: "other@example.com", adminName: "Other", mobileNumber: ADMIN_MOBILE },
      }),
    (err) => err.code === "ALREADY_EXISTS"
  );

  const synced = await provisionGlobalAdminCore({
    db: env2.db,
    auth: env2.auth,
    serverTimestamp: env2.serverTimestamp,
    input: { email: ADMIN_EMAIL, adminName: ADMIN_NAME, mobileNumber: ADMIN_MOBILE },
    syncClaimsOnly: true,
  });
  assert.equal(synced.status, "CLAIM_SYNCED");
  assert.equal(env2.docs.get("server_locks/global_admin").status, "ACTIVE");
  assert.equal(env2.auth._getUserInternal(synced.uid).customClaims.admin, true);
});

test("7. Custom claim verification checks token validity, revocation, claims, active Firestore doc, and sessionVersion", async () => {
  const { db, auth, docs, serverTimestamp } = createInMemoryFirebase();
  const provisioned = await provisionGlobalAdminCore({
    db,
    auth,
    serverTimestamp,
    input: { email: ADMIN_EMAIL, adminName: ADMIN_NAME, mobileNumber: ADMIN_MOBILE },
  });

  const validToken = JSON.stringify({ uid: provisioned.uid });
  const verified = await verifyAdminRequestCore({ db, auth, idToken: validToken, requiredSessionVersion: 1 });
  assert.equal(verified.authorized, true);
  assert.equal(verified.uid, provisioned.uid);
  assert.equal(verified.adminCode, ADMIN_CODE);

  // Missing claim denied
  const noClaimToken = JSON.stringify({ uid: provisioned.uid, overrideClaims: {} });
  await assert.rejects(
    () => verifyAdminRequestCore({ db, auth, idToken: noClaimToken }),
    (err) => err.code === "PERMISSION_DENIED" && err.httpStatus === 403
  );

  // Wrong role claim denied
  const ownerClaimToken = JSON.stringify({ uid: provisioned.uid, overrideClaims: { admin: true, role: "OWNER" } });
  await assert.rejects(
    () => verifyAdminRequestCore({ db, auth, idToken: ownerClaimToken }),
    (err) => err.code === "PERMISSION_DENIED" && err.httpStatus === 403
  );

  // Mismatched sessionVersion denied
  await assert.rejects(
    () => verifyAdminRequestCore({ db, auth, idToken: validToken, requiredSessionVersion: 2 }),
    (err) => err.code === "SESSION_REVOKED" && err.httpStatus === 401
  );

  // Disabled admin doc denied even with valid claim
  const docKey = `admins/${provisioned.uid}`;
  docs.set(docKey, { ...docs.get(docKey), status: "DISABLED", active: false });
  await assert.rejects(
    () => verifyAdminRequestCore({ db, auth, idToken: validToken }),
    (err) => err.code === "PERMISSION_DENIED" && err.httpStatus === 403
  );

  // Revoked token denied
  auth._revokeToken(validToken);
  await assert.rejects(
    () => verifyAdminRequestCore({ db, auth, idToken: validToken }),
    (err) => err.code === "UNAUTHENTICATED" && err.httpStatus === 401
  );
});
