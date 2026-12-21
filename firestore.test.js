const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_owner_01";
const BOB_UID = "bob_owner_02";
const VALID_SHA256 = "a".repeat(64);

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function buildValidBackupPayload(uid, backupId, status = "PENDING", now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    backupId: backupId,
    backupType: "MANUAL",
    location: "FIREBASE",
    storagePath: `backups/${uid}/omkar_backup_${backupId}.omkarbak`,
    fileName: `omkar_backup_${backupId}.omkarbak`,
    fileSizeBytes: 4096,
    formatVersion: 1,
    schemaVersion: 9,
    sha256Checksum: VALID_SHA256,
    recordCountsSummary: "customers=12, collections=48",
    status: status,
    createdAt: now,
    updatedAt: now,
  };
}

function buildValidSyncRecordPayload(uid, recordKey, financialProtected = false, version = 1, now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    recordKey: recordKey,
    entityType: financialProtected ? "LEDGER_TRANSACTION" : "CUSTOMER",
    localRecordId: 101,
    syncUuid: `uuid_${recordKey}`,
    recordVersion: version,
    deleted: false,
    financialProtected: financialProtected,
    checksumSha256: VALID_SHA256,
    payloadJson: '{"customerId":101,"customerName":"Ramesh Patil"}',
    lastOperationId: "op_101_v1",
    createdAt: now,
    updatedAt: now,
  };
}

function buildValidSyncOperationPayload(uid, operationId, now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    operationId: operationId,
    entityType: "CUSTOMER",
    localRecordId: 101,
    syncUuid: "uuid_cust_101",
    operationType: "CREATE",
    recordVersion: 1,
    appliedAt: now,
  };
}

function buildValidAuditDocPayload(uid, auditUuid, now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    auditUuid: auditUuid,
    auditId: 1,
    moduleName: "CUSTOMER",
    recordId: "101",
    actionType: "CUSTOMER_CREATED",
    actionDate: "2026-11-27",
    actionTime: "09:15:00",
    performedBy: "Omkar Jankar",
    newValue: '{"customerCode":"C001","customerName":"Ramesh"}',
    diffSummary: "Created customer C001",
    syncedAt: now,
  };
}

function buildValidRecycleDocPayload(uid, recycleUuid, status = "IN_BIN", now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    recycleUuid: recycleUuid,
    category: "CUSTOMER",
    entityType: "CUSTOMER",
    originalRecordId: 101,
    displayTitle: "Ramesh Patil (C001)",
    displaySubtitle: "9876543210 • Shirur",
    status: status,
    deletedBy: "Omkar Jankar",
    deletionReason: "Duplicate customer entry",
    deletedAtMillis: 1732700000000,
    updatedAt: now,
  };
}

test("Unauthenticated users cannot read or write backups or settings", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/backups`).get());
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/backups`).doc("BAK_001").set(
      buildValidBackupPayload(ALICE_UID, "BAK_001")
    )
  );
  await assertFails(unauthDb.doc(`users/${ALICE_UID}/settings/backup`).get());
});

test("Owner can create, update pending->successful, list, and delete own backups", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const docRef = aliceDb.collection(`users/${ALICE_UID}/backups`).doc("BAK_001");

  await assertSucceeds(docRef.set(buildValidBackupPayload(ALICE_UID, "BAK_001", "PENDING", created)));
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/backups`).get());

  await assertSucceeds(
    docRef.update({
      status: "SUCCESSFUL",
      fileSizeBytes: 8192,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    docRef.update({
      status: "FAILED",
      errorDetails: "Tampered",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/backups`).doc("BAK_002").set(
      buildValidBackupPayload(ALICE_UID, "BAK_002", "PENDING", new Date(Date.now() + 60000))
    )
  );

  await assertSucceeds(docRef.delete());
});

test("Cross-user access and shadow fields are strictly denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/backups`).doc("BAK_ALICE").set(
      buildValidBackupPayload(ALICE_UID, "BAK_ALICE")
    )
  );

  await assertFails(bobDb.collection(`users/${ALICE_UID}/backups`).doc("BAK_ALICE").get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/backups`).get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/backups`).doc("BAK_ALICE").update({
      status: "FAILED",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(bobDb.collection(`users/${ALICE_UID}/backups`).doc("BAK_ALICE").delete());

  const shadowPayload = {
    ...buildValidBackupPayload(BOB_UID, "BAK_BOB"),
    isAdmin: true,
  };
  await assertFails(bobDb.collection(`users/${BOB_UID}/backups`).doc("BAK_BOB").set(shadowPayload));
});

test("Backup settings doc allows owner write & blocks non-owner or invalid keys", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/settings/backup`).set({
      userId: ALICE_UID,
      autoBackupEnabled: true,
      frequency: "DAILY",
      driveEnabled: true,
      firebaseEnabled: true,
      wifiOnly: true,
      lastBackupAtMillis: 1700000000000,
      updatedAt: now,
    })
  );

  await assertFails(bobDb.doc(`users/${ALICE_UID}/settings/backup`).get());
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/settings/other`).set({
      userId: ALICE_UID,
      autoBackupEnabled: true,
      frequency: "DAILY",
      driveEnabled: true,
      firebaseEnabled: true,
      wifiOnly: true,
      updatedAt: now,
    })
  );
});

test("Phase 9 sync_records enforces owner isolation, version monotonicity, and financial delete guard", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const created = new Date(Date.now() - 10000);

  const custRef = aliceDb.collection(`users/${ALICE_UID}/sync_records`).doc("CUSTOMER_101");
  const ledgerRef = aliceDb.collection(`users/${ALICE_UID}/sync_records`).doc("LEDGER_TRANSACTION_201");

  await assertFails(unauthDb.collection(`users/${ALICE_UID}/sync_records`).get());
  await assertSucceeds(custRef.set(buildValidSyncRecordPayload(ALICE_UID, "CUSTOMER_101", false, 1, created)));
  await assertSucceeds(ledgerRef.set(buildValidSyncRecordPayload(ALICE_UID, "LEDGER_TRANSACTION_201", true, 1, created)));
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/sync_records`).get());

  // Cross-user isolation
  await assertFails(bobDb.collection(`users/${ALICE_UID}/sync_records`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/sync_records`).doc("CUSTOMER_101").get());

  // Version monotonic update succeeds
  await assertSucceeds(
    custRef.update({
      recordVersion: 2,
      deleted: true,
      lastOperationId: "op_101_v2",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Version downgrade rejected
  await assertFails(
    custRef.update({
      recordVersion: 1,
      lastOperationId: "op_101_downgrade",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Financial record delete rejected; non-financial permanent delete allowed
  await assertFails(ledgerRef.delete());
  await assertSucceeds(custRef.delete());
});

test("Phase 9 sync_operations and audit_history are strictly append-only and isolated", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const opRef = aliceDb.collection(`users/${ALICE_UID}/sync_operations`).doc("op_101_v1");
  await assertSucceeds(opRef.set(buildValidSyncOperationPayload(ALICE_UID, "op_101_v1")));
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/sync_operations`).get());
  await assertFails(opRef.update({ recordVersion: 2, appliedAt: new Date(Date.now() - 1000) }));
  await assertFails(opRef.delete());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/sync_operations`).doc("op_101_v1").get());

  const auditRef = aliceDb.collection(`users/${ALICE_UID}/audit_history`).doc("audit_uuid_1");
  await assertSucceeds(auditRef.set(buildValidAuditDocPayload(ALICE_UID, "audit_uuid_1")));
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/audit_history`).get());
  await assertFails(auditRef.update({ reasonRemark: "Tampered" }));
  await assertFails(auditRef.delete());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/audit_history`).get());
});

test("Phase 9 recycle_bin supports IN_BIN -> RESTORED/PERMANENTLY_DELETED once and forbids delete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const binRef = aliceDb.collection(`users/${ALICE_UID}/recycle_bin`).doc("rec_uuid_1");
  await assertSucceeds(binRef.set(buildValidRecycleDocPayload(ALICE_UID, "rec_uuid_1", "IN_BIN")));
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/recycle_bin`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/recycle_bin`).doc("rec_uuid_1").get());

  // Restore transition succeeds
  await assertSucceeds(
    binRef.update({
      status: "RESTORED",
      restoredAtMillis: 1732701000000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Subsequent state mutation locked once out of IN_BIN
  await assertFails(
    binRef.update({
      status: "PERMANENTLY_DELETED",
      permanentlyDeletedAtMillis: 1732702000000,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(binRef.delete());
});

test("Phase 15 supports WEEKLY backup setting, Feed/Finance sync entities, and immutable security_events", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/settings/backup`).set({
      userId: ALICE_UID,
      autoBackupEnabled: true,
      frequency: "WEEKLY",
      driveEnabled: false,
      firebaseEnabled: true,
      wifiOnly: true,
      updatedAt: now,
    })
  );

  const feedOrder = buildValidSyncRecordPayload(ALICE_UID, "FEED_ORDER_10", true, 1, now);
  feedOrder.entityType = "FEED_ORDER";
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/sync_records`).doc("FEED_ORDER_10").set(feedOrder)
  );

  const salarySlip = buildValidSyncRecordPayload(ALICE_UID, "SALARY_SLIP_21", true, 1, now);
  salarySlip.entityType = "SALARY_SLIP";
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/sync_records`).doc("SALARY_SLIP_21").set(salarySlip)
  );

  const secRef = aliceDb.collection(`users/${ALICE_UID}/security_events`).doc("sec_evt_1");
  await assertSucceeds(
    secRef.set({
      userId: ALICE_UID,
      eventId: "sec_evt_1",
      role: "OWNER",
      eventType: "LOGIN_SUCCESS",
      severity: "INFO",
      dairyId: 1,
      summary: "Owner login succeeded",
      occurredAt: now,
    })
  );
  await assertFails(secRef.update({ severity: "CRITICAL" }));
  await assertFails(secRef.delete());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/security_events`).get());
});

test("Phase 15 enforces customer_portal and admins multi-role isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const custDb = testEnv.authenticatedContext("cust_uid_1").firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  const portalRef = aliceDb.doc("dairies/DRY_00001/customer_portal/cust_uid_1");
  await assertSucceeds(
    portalRef.set({
      dairyId: "DRY_00001",
      customerUid: "cust_uid_1",
      ownerUid: ALICE_UID,
      customerCode: "C001",
      totalMilkLiters: 145.5,
      outstandingBalance: 1200,
      feedOutstanding: 450,
      updatedAt: now,
    })
  );

  // Customer can read own portal summary, cannot write or read other dairy
  await assertSucceeds(custDb.doc("dairies/DRY_00001/customer_portal/cust_uid_1").get());
  await assertFails(
    custDb.doc("dairies/DRY_00001/customer_portal/cust_uid_1").update({ outstandingBalance: 0, updatedAt: now })
  );
  // Other owner Bob strictly denied
  await assertFails(bobDb.doc("dairies/DRY_00001/customer_portal/cust_uid_1").get());

  // Admin collection: clients CANNOT self-promote or list; pre-provisioned admin can only read self
  const adminDb = testEnv.authenticatedContext("admin_uid_1").firestore();
  await assertFails(
    adminDb.doc("admins/admin_uid_1").set({
      adminUid: "admin_uid_1",
      role: "ADMIN",
      updatedAt: now,
    })
  );
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc("admins/admin_uid_1").set({
      adminUid: "admin_uid_1",
      role: "ADMIN",
      updatedAt: now,
    });
  });
  await assertSucceeds(adminDb.doc("admins/admin_uid_1").get());
  await assertFails(adminDb.doc("admins/admin_uid_1").update({ role: "ADMIN", updatedAt: now }));
  await assertFails(adminDb.doc("admins/admin_uid_1").delete());
  await assertFails(adminDb.collection("admins").get());
  await assertFails(bobDb.doc("admins/admin_uid_1").get());
  await assertFails(
    portalRef.update({
      outstandingBalance: 900,
      updatedAt: new Date(Date.now() - 500),
      injectedField: true,
    })
  );
});

test("Customer cloud PDF slips enforce owner write, customer read-only, and tenant isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const cust1Db = testEnv.authenticatedContext("cust_uid_1").firestore();
  const cust2Db = testEnv.authenticatedContext("cust_uid_2").firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const created = new Date(Date.now() - 5000);
  const updated = new Date(Date.now() - 1000);

  const slipRef = aliceDb.doc("dairies/DRY_00001/customer_slips/SLIP_101");
  await assertSucceeds(
    slipRef.set({
      slipId: "SLIP_101",
      dairyId: "DRY_00001",
      ownerId: 1,
      ownerUid: ALICE_UID,
      customerId: 101,
      customerCode: "C001",
      customerName: "Ramesh Patil",
      customerUid: "cust_uid_1",
      milkType: "COW",
      slipType: "TEN_DAY_SLIP",
      session: "ALL",
      periodStartDate: "2026-12-01",
      periodEndDate: "2026-12-10",
      storagePath: `customer_slips/${ALICE_UID}/cust_uid_1/SLIP_101.pdf`,
      fileName: "SLIP_101.pdf",
      checksumSha256: VALID_SHA256,
      fileSizeBytes: 12345,
      recordVersion: 1,
      syncStatus: "SYNCED",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Owning customer can read, cannot edit/delete
  await assertSucceeds(cust1Db.doc("dairies/DRY_00001/customer_slips/SLIP_101").get());
  await assertFails(
    cust1Db.doc("dairies/DRY_00001/customer_slips/SLIP_101").update({
      fileSizeBytes: 999,
      updatedAt: updated,
    })
  );
  await assertFails(cust1Db.doc("dairies/DRY_00001/customer_slips/SLIP_101").delete());

  // Other customer, other owner, and unauthenticated user strictly denied
  await assertFails(cust2Db.doc("dairies/DRY_00001/customer_slips/SLIP_101").get());
  await assertFails(bobDb.doc("dairies/DRY_00001/customer_slips/SLIP_101").get());
  await assertFails(unauthDb.doc("dairies/DRY_00001/customer_slips/SLIP_101").get());

  // Owner monotonic version update succeeds; version downgrade fails
  await assertSucceeds(
    slipRef.update({
      recordVersion: 2,
      fileSizeBytes: 15000,
      updatedAt: updated,
    })
  );
  await assertFails(
    slipRef.update({
      recordVersion: 1,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Storage path rules reject cross-UID and traversal paths for backups and slips", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Backup metadata: cross-UID, traversal, and subdirectory paths must fail
  const badBackupPaths = [
    `backups/${BOB_UID}/omkar_backup_b1.omkarbak`,
    `backups/${ALICE_UID}/../${BOB_UID}/omkar_backup_b1.omkarbak`,
    `backups/${ALICE_UID}/sub/omkar_backup_b1.omkarbak`,
    `backups/${ALICE_UID}/bad..name.omkarbak`,
  ];
  for (let i = 0; i < badBackupPaths.length; i++) {
    const id = `bad_bak_${i}`;
    const payload = buildValidBackupPayload(ALICE_UID, id, "PENDING", created);
    payload.storagePath = badBackupPaths[i];
    await assertFails(aliceDb.doc(`users/${ALICE_UID}/backups/${id}`).set(payload));
  }

  // Customer slip metadata: cross-owner, traversal, and non-PDF paths must fail
  const badSlipPaths = [
    `customer_slips/${BOB_UID}/cust_uid_1/SLIP_BAD.pdf`,
    `customer_slips/${ALICE_UID}/../${BOB_UID}/SLIP_BAD.pdf`,
    `customer_slips/${ALICE_UID}/cust_uid_1/SLIP..BAD.pdf`,
    `customer_slips/${ALICE_UID}/cust_uid_1/SLIP_BAD.exe`,
  ];
  for (let i = 0; i < badSlipPaths.length; i++) {
    const slipId = `SLIP_BAD_${i}`;
    await assertFails(
      aliceDb.doc(`dairies/DRY_00001/customer_slips/${slipId}`).set({
        slipId,
        dairyId: "DRY_00001",
        ownerId: 1,
        ownerUid: ALICE_UID,
        customerId: 101,
        customerCode: "C001",
        customerName: "Ramesh Patil",
        customerUid: "cust_uid_1",
        milkType: "COW",
        slipType: "TEN_DAY_SLIP",
        session: "ALL",
        storagePath: badSlipPaths[i],
        fileName: `${slipId}.pdf`,
        checksumSha256: VALID_SHA256,
        fileSizeBytes: 1024,
        recordVersion: 1,
        syncStatus: "SYNCED",
        createdAt: created,
        updatedAt: created,
      })
    );
  }
});

test("Hardened backup transitions, SHA-256 hex, financialProtected latch, and customerUid binding", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  // 1. Backup: non-hex SHA-256 rejected
  const badShaBackup = buildValidBackupPayload(ALICE_UID, "BAK_SHA", "PENDING", created);
  badShaBackup.sha256Checksum = "z".repeat(64);
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/backups/BAK_SHA`).set(badShaBackup));

  // 2. Backup: mismatched storagePath vs fileName rejected
  const mismatchBackup = buildValidBackupPayload(ALICE_UID, "BAK_MIS", "PENDING", created);
  mismatchBackup.fileName = "other_name.omkarbak";
  await assertFails(aliceDb.doc(`users/${ALICE_UID}/backups/BAK_MIS`).set(mismatchBackup));

  // 3. Backup: PENDING -> IN_PROGRESS allowed; IN_PROGRESS -> PENDING downgrade rejected; IN_PROGRESS -> SUCCESSFUL allowed
  const bakRef = aliceDb.doc(`users/${ALICE_UID}/backups/BAK_FLOW`);
  await assertSucceeds(bakRef.set(buildValidBackupPayload(ALICE_UID, "BAK_FLOW", "PENDING", created)));
  await assertSucceeds(bakRef.update({ status: "IN_PROGRESS", updatedAt: updated }));
  await assertFails(bakRef.update({ status: "PENDING", updatedAt: new Date(Date.now() - 500) }));
  await assertSucceeds(bakRef.update({ status: "SUCCESSFUL", updatedAt: new Date(Date.now() - 400) }));

  // 4. sync_records: financialProtected cannot be flipped from true -> false to bypass delete protection
  const finRef = aliceDb.doc(`users/${ALICE_UID}/sync_records/LEDGER_FIN_1`);
  await assertSucceeds(finRef.set(buildValidSyncRecordPayload(ALICE_UID, "LEDGER_FIN_1", true, 1, created)));
  await assertFails(finRef.update({ financialProtected: false, recordVersion: 2, updatedAt: updated }));
  await assertFails(finRef.delete());

  // 5. customer_slips: customerUid must match storagePath segment; linked customerUid cannot be reassigned
  const slipRef = aliceDb.doc("dairies/DRY_00001/customer_slips/SLIP_BIND");
  await assertFails(
    slipRef.set({
      slipId: "SLIP_BIND",
      dairyId: "DRY_00001",
      ownerId: 1,
      ownerUid: ALICE_UID,
      customerId: 101,
      customerCode: "C001",
      customerName: "Ramesh Patil",
      customerUid: "cust_uid_1",
      milkType: "COW",
      slipType: "TEN_DAY_SLIP",
      session: "ALL",
      storagePath: `customer_slips/${ALICE_UID}/cust_uid_OTHER/SLIP_BIND.pdf`,
      fileName: "SLIP_BIND.pdf",
      checksumSha256: VALID_SHA256,
      fileSizeBytes: 1024,
      recordVersion: 1,
      syncStatus: "SYNCED",
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    slipRef.set({
      slipId: "SLIP_BIND",
      dairyId: "DRY_00001",
      ownerId: 1,
      ownerUid: ALICE_UID,
      customerId: 101,
      customerCode: "C001",
      customerName: "Ramesh Patil",
      customerUid: "cust_uid_1",
      milkType: "COW",
      slipType: "TEN_DAY_SLIP",
      session: "ALL",
      storagePath: `customer_slips/${ALICE_UID}/cust_uid_1/SLIP_BIND.pdf`,
      fileName: "SLIP_BIND.pdf",
      checksumSha256: VALID_SHA256,
      fileSizeBytes: 1024,
      recordVersion: 1,
      syncStatus: "SYNCED",
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    slipRef.update({
      customerUid: "cust_uid_2",
      storagePath: `customer_slips/${ALICE_UID}/cust_uid_2/SLIP_BIND.pdf`,
      recordVersion: 2,
      updatedAt: updated,
    })
  );
  // 6. customer_slips: unlinked (customerUid: null) requires dairy_<dairyId>_cust_<customerId> path
  await assertSucceeds(
    aliceDb.doc("dairies/DRY_00001/customer_slips/SLIP_NULL").set({
      slipId: "SLIP_NULL",
      dairyId: "DRY_00001",
      ownerId: 1,
      ownerUid: ALICE_UID,
      customerId: 102,
      customerCode: "C002",
      customerName: "Suresh Kale",
      customerUid: null,
      milkType: "BUFFALO",
      slipType: "TEN_DAY_SLIP",
      session: "MORNING",
      storagePath: `customer_slips/${ALICE_UID}/dairy_DRY_00001_cust_102/SLIP_NULL.pdf`,
      fileName: "SLIP_NULL.pdf",
      checksumSha256: VALID_SHA256,
      fileSizeBytes: 2048,
      recordVersion: 1,
      syncStatus: "SYNCED",
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Global Admin-only /app_config/helpline access control & validation", async () => {
  const ADMIN_UID = "global_admin_01";
  const CUST_UID = "customer_01";
  const now = new Date(Date.now() - 2000);

  // Seed verified Global Admin via admin-bypassed rules context (clients cannot create /admins/{uid})
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`admins/${ADMIN_UID}`).set({
      uid: ADMIN_UID,
      role: "ADMIN",
      adminCode: "ADM-001",
      status: "ACTIVE",
      active: true,
    });
  });

  const anonDb = testEnv.unauthenticatedContext().firestore();
  const ownerDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUST_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { admin: true, role: "ADMIN" }).firestore();

  const validPayload = (uid = ADMIN_UID, num = "9876543210") => ({
    helplineNumber: num,
    updatedByUid: uid,
    updatedByAdminCode: "ADM-001",
    updatedAt: now,
  });

  // 1. Unauthenticated cannot read or write helpline
  await assertFails(anonDb.doc("app_config/helpline").get());
  await assertFails(anonDb.doc("app_config/helpline").set(validPayload("anon")));

  // 2. Owner and Customer cannot self-promote to /admins/{uid}
  await assertFails(ownerDb.doc(`admins/${ALICE_UID}`).set({ uid: ALICE_UID, role: "ADMIN" }));
  await assertFails(customerDb.doc(`admins/${CUST_UID}`).set({ uid: CUST_UID, role: "ADMIN" }));

  // 3. Owner and Customer cannot create/update/delete/list /app_config/helpline
  await assertFails(ownerDb.doc("app_config/helpline").set(validPayload(ALICE_UID)));
  await assertFails(customerDb.doc("app_config/helpline").set(validPayload(CUST_UID)));
  await assertFails(ownerDb.collection("app_config").get());
  await assertFails(adminDb.collection("app_config").get());

  // 4. Global Admin rejects invalid numbers, extra fields, and mismatched updatedByUid
  await assertFails(adminDb.doc("app_config/helpline").set(validPayload(ADMIN_UID, "+919876543210")));
  await assertFails(adminDb.doc("app_config/helpline").set(validPayload(ADMIN_UID, "12345")));
  await assertFails(adminDb.doc("app_config/helpline").set(validPayload(ADMIN_UID, "5999999999")));
  await assertFails(adminDb.doc("app_config/helpline").set(validPayload(ALICE_UID, "9876543210")));
  await assertFails(
    adminDb.doc("app_config/helpline").set({
      ...validPayload(ADMIN_UID, "9876543210"),
      extraField: "disallowed",
    })
  );

  // 5. Verified Global Admin can create and update valid normalized helpline
  await assertSucceeds(adminDb.doc("app_config/helpline").set(validPayload(ADMIN_UID, "9876543210")));
  await assertSucceeds(adminDb.doc("app_config/helpline").update(validPayload(ADMIN_UID, "9123456789")));

  // 6. Authenticated Owner & Customer can read, but still cannot update or delete
  await assertSucceeds(ownerDb.doc("app_config/helpline").get());
  await assertSucceeds(customerDb.doc("app_config/helpline").get());
  await assertFails(ownerDb.doc("app_config/helpline").update(validPayload(ALICE_UID, "9988776655")));
  await assertFails(customerDb.doc("app_config/helpline").update(validPayload(CUST_UID, "9988776655")));
  await assertFails(ownerDb.doc("app_config/helpline").delete());
  await assertFails(customerDb.doc("app_config/helpline").delete());

  // 7. Verified Global Admin can delete helpline
  await assertSucceeds(adminDb.doc("app_config/helpline").delete());
});

test("Server-only /admins/{uid} and /app_config/admin_provisioning forbid all client writes and role escalation", async () => {
  const ADMIN_UID = "global_admin_01";
  const OWNER_UID = "owner_01";
  const CUST_UID = "customer_01";
  const now = new Date(Date.now() - 2000);

  // Seed trusted server-side admin doc and provisioning marker (Admin SDK context)
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`admins/${ADMIN_UID}`).set({
      uid: ADMIN_UID,
      role: "ADMIN",
      adminCode: "ADM-001",
    });
    await ctx.firestore().doc("app_config/admin_provisioning").set({
      provisioned: true,
      updatedAt: now,
    });
  });

  const anonDb = testEnv.unauthenticatedContext().firestore();
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const customerDb = testEnv.authenticatedContext(CUST_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();

  // 1. Direct unauthorized /admins/{uid} creation is strictly denied for all clients
  await assertFails(anonDb.doc("admins/anon_uid").set({ uid: "anon_uid", role: "ADMIN" }));
  await assertFails(ownerDb.doc(`admins/${OWNER_UID}`).set({ uid: OWNER_UID, role: "ADMIN" }));
  await assertFails(customerDb.doc(`admins/${CUST_UID}`).set({ uid: CUST_UID, role: "ADMIN" }));
  await assertFails(adminDb.doc("admins/second_admin").set({ uid: "second_admin", role: "ADMIN" }));

  // 2. Direct unauthorized /admins/{uid} role modification, replacement, and deletion are denied
  await assertFails(ownerDb.doc(`admins/${ADMIN_UID}`).update({ role: "OWNER", uid: OWNER_UID }));
  await assertFails(customerDb.doc(`admins/${ADMIN_UID}`).update({ role: "CUSTOMER" }));
  await assertFails(adminDb.doc(`admins/${ADMIN_UID}`).update({ role: "SUPER_ADMIN" }));
  await assertFails(adminDb.doc(`admins/${ADMIN_UID}`).delete());
  await assertFails(ownerDb.doc(`admins/${ADMIN_UID}`).delete());

  // 3. Listing /admins is denied to prevent enumeration
  await assertFails(anonDb.collection("admins").get());
  await assertFails(ownerDb.collection("admins").get());
  await assertFails(customerDb.collection("admins").get());
  await assertFails(adminDb.collection("admins").get());

  // 4. Only the provisioned Admin can read their own /admins/{uid} document
  await assertSucceeds(adminDb.doc(`admins/${ADMIN_UID}`).get());
  await assertFails(ownerDb.doc(`admins/${ADMIN_UID}`).get());
  await assertFails(customerDb.doc(`admins/${ADMIN_UID}`).get());

  // 5. /app_config/admin_provisioning is non-PII read-only (get) for setup lock checks, never listable/writable/deletable by clients
  await assertSucceeds(anonDb.doc("app_config/admin_provisioning").get());
  await assertSucceeds(ownerDb.doc("app_config/admin_provisioning").get());
  await assertSucceeds(customerDb.doc("app_config/admin_provisioning").get());
  await assertSucceeds(adminDb.doc("app_config/admin_provisioning").get());
  await assertFails(anonDb.collection("app_config").get());

  await assertFails(anonDb.doc("app_config/admin_provisioning").set({ provisioned: false, updatedAt: now }));
  await assertFails(ownerDb.doc("app_config/admin_provisioning").set({ provisioned: false, updatedAt: now }));
  await assertFails(customerDb.doc("app_config/admin_provisioning").update({ provisioned: false, updatedAt: now }));
  await assertFails(adminDb.doc("app_config/admin_provisioning").update({ provisioned: false, updatedAt: now }));
  await assertFails(adminDb.doc("app_config/admin_provisioning").delete());
  await assertFails(ownerDb.doc("app_config/admin_provisioning").delete());
});

test("Phase 8 enforces dual verification (custom claim + active /admins doc) and locks /server_locks", async () => {
  const ADMIN_UID = "global_admin_active";
  const DISABLED_ADMIN_UID = "global_admin_disabled";
  const CLAIM_ONLY_UID = "claim_only_uid";
  const DOC_ONLY_UID = "doc_only_uid";
  const OWNER_UID = "owner_01";
  const now = new Date(Date.now() - 2000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`admins/${ADMIN_UID}`).set({
      uid: ADMIN_UID,
      role: "ADMIN",
      adminCode: "ADM-001",
      status: "ACTIVE",
      active: true,
    });
    await ctx.firestore().doc(`admins/${DISABLED_ADMIN_UID}`).set({
      uid: DISABLED_ADMIN_UID,
      role: "ADMIN",
      adminCode: "ADM-001",
      status: "DISABLED",
      active: false,
    });
    await ctx.firestore().doc(`admins/${DOC_ONLY_UID}`).set({
      uid: DOC_ONLY_UID,
      role: "ADMIN",
      adminCode: "ADM-001",
      status: "ACTIVE",
      active: true,
    });
    await ctx.firestore().doc("server_locks/global_admin").set({
      lockId: "GLOBAL_ADMIN_SINGLETON",
      status: "ACTIVE",
      adminUid: ADMIN_UID,
    });
  });

  const payload = (uid) => ({
    helplineNumber: "9876543210",
    updatedByUid: uid,
    updatedByAdminCode: "ADM-001",
    updatedAt: now,
  });

  const anonDb = testEnv.unauthenticatedContext().firestore();
  const ownerDb = testEnv.authenticatedContext(OWNER_UID).firestore();
  const claimOnlyDb = testEnv.authenticatedContext(CLAIM_ONLY_UID, { admin: true, role: "ADMIN" }).firestore();
  const docOnlyDb = testEnv.authenticatedContext(DOC_ONLY_UID).firestore();
  const disabledAdminDb = testEnv.authenticatedContext(DISABLED_ADMIN_UID, { admin: true, role: "ADMIN" }).firestore();
  const verifiedAdminDb = testEnv.authenticatedContext(ADMIN_UID, { admin: true, role: "ADMIN" }).firestore();

  // Claim without /admins doc -> denied
  await assertFails(claimOnlyDb.doc("app_config/helpline").set(payload(CLAIM_ONLY_UID)));
  // /admins doc without custom claim -> denied
  await assertFails(docOnlyDb.doc("app_config/helpline").set(payload(DOC_ONLY_UID)));
  // Disabled admin doc even with custom claim -> denied
  await assertFails(disabledAdminDb.doc("app_config/helpline").set(payload(DISABLED_ADMIN_UID)));
  // Verified admin with BOTH claim and active doc -> allowed
  await assertSucceeds(verifiedAdminDb.doc("app_config/helpline").set(payload(ADMIN_UID)));

  // /server_locks is strictly denied for ALL clients (including verified Global Admin)
  await assertFails(anonDb.doc("server_locks/global_admin").get());
  await assertFails(ownerDb.doc("server_locks/global_admin").get());
  await assertFails(verifiedAdminDb.doc("server_locks/global_admin").get());
  await assertFails(verifiedAdminDb.collection("server_locks").get());
  await assertFails(verifiedAdminDb.doc("server_locks/global_admin").delete());
  await assertFails(verifiedAdminDb.doc("server_locks/other").set({ status: "ACTIVE" }));
});

test("Server-only credential, User ID index, rate limit, and setup lock collections deny ALL client access", async () => {
  const ADMIN_UID = "global_admin_creds_01";
  const OWNER_UID = "owner_creds_01";
  const CUST_UID = "customer_creds_01";

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`admins/${ADMIN_UID}`).set({
      uid: ADMIN_UID,
      role: "ADMIN",
      adminCode: "ADM-001",
      status: "ACTIVE",
      active: true,
    });
    await ctx.firestore().doc(`admin_credentials/${ADMIN_UID}`).set({
      uid: ADMIN_UID,
      userId: "opsadmin",
      passwordAlgo: "scrypt-v1",
      passwordHash: "a".repeat(128),
      passwordSalt: "b".repeat(64),
      setupCompleted: true,
    });
    await ctx.firestore().doc("admin_user_ids/opsadmin").set({
      uid: ADMIN_UID,
      adminCode: "ADM-001",
    });
    await ctx.firestore().doc("admin_auth_rate_limits/ip_sample").set({
      bucketType: "IP",
      attempts: 3,
    });
    await ctx.firestore().doc("server_locks/admin_setup").set({
      lockId: "ADMIN_CREDENTIAL_SETUP_SINGLETON",
      setupCompleted: true,
      adminUid: ADMIN_UID,
    });
  });

  const contexts = [
    testEnv.unauthenticatedContext().firestore(),
    testEnv.authenticatedContext(OWNER_UID).firestore(),
    testEnv.authenticatedContext(CUST_UID).firestore(),
    testEnv.authenticatedContext(ADMIN_UID, { admin: true, role: "ADMIN" }).firestore(),
  ];

  for (const db of contexts) {
    // admin_credentials
    await assertFails(db.doc(`admin_credentials/${ADMIN_UID}`).get());
    await assertFails(db.collection("admin_credentials").get());
    await assertFails(db.doc(`admin_credentials/${ADMIN_UID}`).set({ hacked: true }));
    await assertFails(db.doc(`admin_credentials/${ADMIN_UID}`).update({ failedAttempts: 0 }));
    await assertFails(db.doc(`admin_credentials/${ADMIN_UID}`).delete());

    // admin_user_ids
    await assertFails(db.doc("admin_user_ids/opsadmin").get());
    await assertFails(db.collection("admin_user_ids").get());
    await assertFails(db.doc("admin_user_ids/other").set({ uid: OWNER_UID }));
    await assertFails(db.doc("admin_user_ids/opsadmin").delete());

    // admin_auth_rate_limits
    await assertFails(db.doc("admin_auth_rate_limits/ip_sample").get());
    await assertFails(db.collection("admin_auth_rate_limits").get());
    await assertFails(db.doc("admin_auth_rate_limits/ip_sample").delete());
    await assertFails(db.doc("admin_auth_rate_limits/ip_new").set({ attempts: 0 }));

    // server_locks/admin_setup
    await assertFails(db.doc("server_locks/admin_setup").get());
    await assertFails(db.doc("server_locks/admin_setup").update({ setupCompleted: false }));
    await assertFails(db.doc("server_locks/admin_setup").delete());
  }
});




