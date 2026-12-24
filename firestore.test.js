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

// --- Phase 17 Security Hardening Tests ---

const P17_ADMIN_UID = "h9K4s20x5LOQ9tOHUBxreDj9GZU2";
const P17_OWNER_A_UID = "owner_a_uid_01";
const P17_OWNER_B_UID = "owner_b_uid_02";
const P17_TENANT_A = "dairy_own_00001";
const P17_TENANT_B = "dairy_own_00002";
const P17_DIR_KEY_A = "0123456789abcdef0123456789abcdef";
const P17_DIR_KEY_B = "fedcba9876543210fedcba9876543210";

function pastDate(msAgo = 2000) {
  return new Date(Date.now() - msAgo);
}

function buildOwnerProfile(uid, ownerCode, tenantDairyId, status = "ACTIVE", now = pastDate()) {
  const emailLocal = ownerCode.toLowerCase().replace(/[^a-z0-9-]/g, "-");
  return {
    ownerUid: uid,
    ownerCode,
    tenantDairyId,
    authEmail: `${emailLocal}@owners.dairysphere.app`,
    ownerName: "Test Owner",
    mobileNumber: "9876543210",
    fullAddress: "Pune",
    village: "Baramati",
    taluka: "Baramati",
    district: "Pune",
    state: "Maharashtra",
    registrationDate: "2026-01-01",
    status,
    sessionVersion: 1,
    dairyName: "Test Dairy",
    dairyContactNumber: "9876543210",
    planType: "MONTHLY",
    validFrom: "2026-01-01",
    paymentStatus: "PAID",
    updatedAt: now,
  };
}

function buildAccessMeta(ownerUid, ownerCode, tenantDairyId, status = "ACTIVE", now = pastDate()) {
  return {
    ownerUid,
    ownerCode,
    tenantDairyId,
    status,
    updatedAt: now,
  };
}

function buildDeviceDoc(ownerUid, tenantDairyId, deviceId, overrides = {}) {
  const nowMs = Date.now() - 5000;
  return {
    deviceId,
    ownerUid,
    tenantDairyId,
    deviceName: "Pixel 8",
    deviceModel: "Google Pixel 8",
    osVersion: "Android 15",
    isTrusted: true,
    firstSeenAtMillis: nowMs,
    lastSeenAtMillis: nowMs,
    loginCount: 1,
    updatedAt: pastDate(),
    ...overrides,
  };
}

function buildSessionDoc(ownerUid, tenantDairyId, sessionId, deviceId, overrides = {}) {
  const nowMs = Date.now() - 5000;
  return {
    sessionId,
    ownerUid,
    tenantDairyId,
    deviceId,
    deviceName: "Pixel 8",
    sessionVersion: 1,
    createdAtMillis: nowMs,
    lastActiveAtMillis: nowMs,
    expiresAtMillis: nowMs + 86400000,
    isRevoked: false,
    updatedAt: pastDate(),
    ...overrides,
  };
}

function buildTenantSyncRecord(ownerUid, tenantDairyId, recordKey, overrides = {}) {
  const now = pastDate();
  return {
    tenantDairyId,
    ownerUid,
    recordKey,
    entityType: "CUSTOMER",
    localRecordId: 101,
    syncUuid: "cust-uuid-101",
    recordVersion: 1,
    deleted: false,
    financialProtected: false,
    checksumSha256: VALID_SHA256,
    payloadJson: '{"name":"Ramesh","code":"C001"}',
    lastOperationId: "op_001",
    clientUpdatedAtMillis: Date.now() - 2000,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function buildTenantSyncOperation(ownerUid, tenantDairyId, operationId, overrides = {}) {
  return {
    tenantDairyId,
    ownerUid,
    operationId,
    entityType: "CUSTOMER",
    localRecordId: 101,
    syncUuid: "cust-uuid-101",
    operationType: "CREATE",
    recordVersion: 1,
    appliedAt: pastDate(),
    ...overrides,
  };
}

async function seedPhase17Fixtures({ statusA = "ACTIVE", metaStatusA = statusA, statusB = "ACTIVE" } = {}) {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc(`admins/${P17_ADMIN_UID}`).set({
      uid: P17_ADMIN_UID,
      role: "ADMIN",
      adminCode: "ADM-001",
      status: "ACTIVE",
      active: true,
    });
    await db.doc(`owners/${P17_OWNER_A_UID}`).set(
      buildOwnerProfile(P17_OWNER_A_UID, "OWN-00001", P17_TENANT_A, statusA)
    );
    await db.doc(`dairies/${P17_TENANT_A}/meta/access`).set(
      buildAccessMeta(P17_OWNER_A_UID, "OWN-00001", P17_TENANT_A, metaStatusA)
    );
    await db.doc(`owner_login_directory/${P17_DIR_KEY_A}`).set({
      authEmail: "own-00001@owners.dairysphere.app",
      updatedAt: pastDate(),
    });
    await db.doc(`owners/${P17_OWNER_B_UID}`).set(
      buildOwnerProfile(P17_OWNER_B_UID, "OWN-00002", P17_TENANT_B, statusB)
    );
    await db.doc(`dairies/${P17_TENANT_B}/meta/access`).set(
      buildAccessMeta(P17_OWNER_B_UID, "OWN-00002", P17_TENANT_B, statusB)
    );
    await db.doc(`owner_login_directory/${P17_DIR_KEY_B}`).set({
      authEmail: "own-00002@owners.dairysphere.app",
      updatedAt: pastDate(),
    });
  });
}

test("Phase 17: Existing Global Admin manages owners, directory, and meta/access; non-admin denied", async () => {
  await seedPhase17Fixtures();
  const adminDb = testEnv.authenticatedContext(P17_ADMIN_UID, { admin: true, role: "ADMIN" }).firestore();
  const ownerDb = testEnv.authenticatedContext(P17_OWNER_A_UID).firestore();
  const fakeAdminDb = testEnv.authenticatedContext(P17_OWNER_A_UID, { admin: true, role: "ADMIN" }).firestore();

  // Admin self read & owner list
  await assertSucceeds(adminDb.doc(`admins/${P17_ADMIN_UID}`).get());
  await assertSucceeds(adminDb.collection("owners").get());

  // Admin creates owner profile + directory + access meta cleanly
  const newUid = "owner_c_uid_03";
  const newTenant = "dairy_own_00003";
  const newKey = "abcdef0123456789abcdef0123456789";
  await assertSucceeds(
    adminDb.doc(`owners/${newUid}`).set(buildOwnerProfile(newUid, "OWN-00003", newTenant, "ACTIVE"))
  );
  await assertSucceeds(
    adminDb.doc(`dairies/${newTenant}/meta/access`).set(buildAccessMeta(newUid, "OWN-00003", newTenant, "ACTIVE"))
  );
  await assertSucceeds(
    adminDb.doc(`owner_login_directory/${newKey}`).set({
      authEmail: "own-00003@owners.dairysphere.app",
      updatedAt: pastDate(),
    })
  );

  // Admin cannot store password fields or extra fields in owners or directory
  await assertFails(
    adminDb.doc(`owners/${P17_OWNER_A_UID}`).update({ passwordHash: "abc" })
  );
  await assertFails(
    adminDb.doc(`owners/${P17_OWNER_A_UID}`).update({ recoveryKey: "xyz" })
  );
  await assertFails(
    adminDb.doc(`owners/${P17_OWNER_A_UID}`).update({ ownerCode: "OWN-99999" })
  );
  await assertFails(
    adminDb.doc(`owners/${P17_OWNER_A_UID}`).delete()
  );

  // Non-admin and claim-spoofed user (missing /admins doc) denied
  await assertFails(ownerDb.collection("owners").get());
  await assertFails(ownerDb.doc(`owners/${P17_OWNER_A_UID}`).update({ status: "ACTIVE" }));
  await assertFails(fakeAdminDb.collection("owners").get());
  await assertFails(fakeAdminDb.doc(`owner_login_directory/${newKey}`).delete());
});

test("Phase 17: owner_login_directory blocks list, invalid keys, and status/tenant/password disclosure", async () => {
  await seedPhase17Fixtures();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const adminDb = testEnv.authenticatedContext(P17_ADMIN_UID, { admin: true, role: "ADMIN" }).firestore();

  // Valid 32-hex lookup succeeds and returns ONLY { authEmail, updatedAt }
  const snap = await assertSucceeds(unauthDb.doc(`owner_login_directory/${P17_DIR_KEY_A}`).get());
  const data = snap.data();
  if (!data || Object.keys(data).sort().join(",") !== "authEmail,updatedAt") {
    throw new Error(`Unexpected directory fields exposed: ${Object.keys(data || {}).join(",")}`);
  }

  // Listing / enumeration denied
  await assertFails(unauthDb.collection("owner_login_directory").get());
  await assertFails(adminDb.collection("owner_login_directory").get());

  // Non-32-hex key denied
  await assertFails(unauthDb.doc("owner_login_directory/9876543210").get());
  await assertFails(unauthDb.doc("owner_login_directory/OWN-00001").get());
  await assertFails(
    adminDb.doc("owner_login_directory/shortkey").set({
      authEmail: "own-00001@owners.dairysphere.app",
      updatedAt: pastDate(),
    })
  );

  // Even Global Admin cannot store status, ownerCode, tenantDairyId, or password fields in directory
  await assertFails(
    adminDb.doc(`owner_login_directory/${P17_DIR_KEY_A}`).set({
      authEmail: "own-00001@owners.dairysphere.app",
      status: "SUSPENDED",
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    adminDb.doc(`owner_login_directory/${P17_DIR_KEY_A}`).set({
      authEmail: "own-00001@owners.dairysphere.app",
      ownerCode: "OWN-00001",
      tenantDairyId: P17_TENANT_A,
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    adminDb.doc(`owner_login_directory/${P17_DIR_KEY_A}`).set({
      authEmail: "own-00001@owners.dairysphere.app",
      password: "secret",
      updatedAt: pastDate(),
    })
  );
});

test("Phase 17: Multiple active Owner devices, one-device logout, individual revocation, and one-way latch", async () => {
  await seedPhase17Fixtures();
  const ownerADb = testEnv.authenticatedContext(P17_OWNER_A_UID).firestore();
  const adminDb = testEnv.authenticatedContext(P17_ADMIN_UID, { admin: true, role: "ADMIN" }).firestore();

  // Register Device A & Session A, Device B & Session B simultaneously
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/devices/dev_a`).set(
      buildDeviceDoc(P17_OWNER_A_UID, P17_TENANT_A, "dev_a", { deviceName: "Phone A" })
    )
  );
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_a`).set(
      buildSessionDoc(P17_OWNER_A_UID, P17_TENANT_A, "sess_a", "dev_a", { deviceName: "Phone A" })
    )
  );
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/devices/dev_b`).set(
      buildDeviceDoc(P17_OWNER_A_UID, P17_TENANT_A, "dev_b", { deviceName: "Phone B" })
    )
  );
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_b`).set(
      buildSessionDoc(P17_OWNER_A_UID, P17_TENANT_A, "sess_b", "dev_b", { deviceName: "Phone B" })
    )
  );

  // Device A cannot be created with shadow fields or pre-revoked session
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_bad`).set(
      buildSessionDoc(P17_OWNER_A_UID, P17_TENANT_A, "sess_bad", "dev_a", { isRevoked: true })
    )
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/devices/dev_bad`).set(
      buildDeviceDoc(P17_OWNER_A_UID, P17_TENANT_A, "dev_bad", { extra: "x" })
    )
  );

  // One-device logout/revocation marks ONLY Session A as revoked
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_a`).update({
      isRevoked: true,
      revokedAtMillis: Date.now() - 1000,
      revokedReason: "LOGOUT",
      updatedAt: pastDate(),
    })
  );

  // Session B remains active and can send heartbeat update
  const sessBSnap = await assertSucceeds(ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_b`).get());
  if (sessBSnap.data().isRevoked !== false) {
    throw new Error("Logging out Device A must not revoke Device B");
  }
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_b`).update({
      lastActiveAtMillis: Date.now() - 500,
      updatedAt: pastDate(),
    })
  );

  // Revoked Session A cannot be unrevoked, mutated, or deleted (even by Admin!)
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_a`).update({
      isRevoked: false,
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    adminDb.doc(`dairies/${P17_TENANT_A}/sessions/sess_a`).update({
      isRevoked: false,
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_a`).update({
      deviceName: "Hijacked",
      updatedAt: pastDate(),
    })
  );
  await assertFails(ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_a`).delete());
  await assertFails(adminDb.doc(`dairies/${P17_TENANT_A}/sessions/sess_a`).delete());

  // Immutable session/device identifiers cannot be tampered with
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_b`).update({
      deviceId: "dev_a",
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_b`).update({
      sessionVersion: 99,
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/devices/dev_b`).update({
      firstSeenAtMillis: 0,
      updatedAt: pastDate(),
    })
  );
  await assertFails(ownerADb.doc(`dairies/${P17_TENANT_A}/devices/dev_b`).delete());
  await assertSucceeds(adminDb.doc(`dairies/${P17_TENANT_A}/devices/dev_b`).delete());
});

test("Phase 17: Cross-tenant access strictly denied for Owner B on Owner A resources", async () => {
  await seedPhase17Fixtures();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc(`dairies/${P17_TENANT_A}/devices/dev_a`).set(buildDeviceDoc(P17_OWNER_A_UID, P17_TENANT_A, "dev_a"));
    await db.doc(`dairies/${P17_TENANT_A}/sessions/sess_a`).set(buildSessionDoc(P17_OWNER_A_UID, P17_TENANT_A, "sess_a", "dev_a"));
    await db.doc(`dairies/${P17_TENANT_A}/sync_records/CUSTOMER_101`).set(
      buildTenantSyncRecord(P17_OWNER_A_UID, P17_TENANT_A, "CUSTOMER_101")
    );
  });

  const ownerBDb = testEnv.authenticatedContext(P17_OWNER_B_UID).firestore();
  await assertFails(ownerBDb.doc(`owners/${P17_OWNER_A_UID}`).get());
  await assertFails(ownerBDb.doc(`dairies/${P17_TENANT_A}/meta/access`).get());
  await assertFails(ownerBDb.doc(`dairies/${P17_TENANT_A}/devices/dev_a`).get());
  await assertFails(ownerBDb.collection(`dairies/${P17_TENANT_A}/devices`).get());
  await assertFails(ownerBDb.doc(`dairies/${P17_TENANT_A}/sessions/sess_a`).get());
  await assertFails(ownerBDb.doc(`dairies/${P17_TENANT_A}/sessions/sess_a`).update({ isRevoked: true, revokedAtMillis: Date.now(), updatedAt: pastDate() }));
  await assertFails(ownerBDb.doc(`dairies/${P17_TENANT_A}/sync_records/CUSTOMER_101`).get());
  await assertFails(ownerBDb.collection(`dairies/${P17_TENANT_A}/sync_records`).get());
  await assertFails(
    ownerBDb.doc(`dairies/${P17_TENANT_A}/sync_records/CUSTOMER_999`).set(
      buildTenantSyncRecord(P17_OWNER_B_UID, P17_TENANT_A, "CUSTOMER_999")
    )
  );
  await assertFails(
    ownerBDb.doc(`dairies/${P17_TENANT_A}/sync_operations/op_b`).set(
      buildTenantSyncOperation(P17_OWNER_B_UID, P17_TENANT_A, "op_b")
    )
  );
  await assertFails(ownerBDb.collection(`dairies/${P17_TENANT_A}/audit_history`).get());
  await assertFails(ownerBDb.collection(`dairies/${P17_TENANT_A}/recycle_bin`).get());
});

test("Phase 17: Suspended/Inactive Owner denied via meta/access OR /owners/{uid} status", async () => {
  // Case 1: Both SUSPENDED
  await seedPhase17Fixtures({ statusA: "SUSPENDED", metaStatusA: "SUSPENDED" });
  const ownerADb = testEnv.authenticatedContext(P17_OWNER_A_UID).firestore();
  await assertFails(ownerADb.collection(`dairies/${P17_TENANT_A}/sync_records`).get());
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/CUSTOMER_101`).set(
      buildTenantSyncRecord(P17_OWNER_A_UID, P17_TENANT_A, "CUSTOMER_101")
    )
  );
  await assertFails(ownerADb.collection(`dairies/${P17_TENANT_A}/devices`).get());
  await assertFails(ownerADb.collection(`dairies/${P17_TENANT_A}/sessions`).get());

  // Case 2: /owners/{uid} is SUSPENDED even when meta/access is stale ACTIVE
  await testEnv.clearFirestore();
  await seedPhase17Fixtures({ statusA: "SUSPENDED", metaStatusA: "ACTIVE" });
  await assertFails(ownerADb.collection(`dairies/${P17_TENANT_A}/sync_records`).get());
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/CUSTOMER_101`).set(
      buildTenantSyncRecord(P17_OWNER_A_UID, P17_TENANT_A, "CUSTOMER_101")
    )
  );

  // Case 3: meta/access is INACTIVE even when /owners/{uid} is ACTIVE
  await testEnv.clearFirestore();
  await seedPhase17Fixtures({ statusA: "ACTIVE", metaStatusA: "INACTIVE" });
  await assertFails(ownerADb.collection(`dairies/${P17_TENANT_A}/sync_records`).get());
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/CUSTOMER_101`).set(
      buildTenantSyncRecord(P17_OWNER_A_UID, P17_TENANT_A, "CUSTOMER_101")
    )
  );
});

test("Phase 17: Strict tenant sync_records, sync_operations, audit_history, and recycle_bin validation", async () => {
  await seedPhase17Fixtures();
  const ownerADb = testEnv.authenticatedContext(P17_OWNER_A_UID).firestore();

  // Valid create + financial protection update
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/MILK_101`).set(
      buildTenantSyncRecord(P17_OWNER_A_UID, P17_TENANT_A, "MILK_101", {
        entityType: "MILK_COLLECTION",
        financialProtected: true,
      })
    )
  );
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/MILK_101`).update({
      recordVersion: 2,
      payloadJson: '{"name":"Ramesh","liters":12.5}',
      lastOperationId: "op_002",
      clientUpdatedAtMillis: Date.now() - 1000,
      updatedAt: pastDate(),
    })
  );

  // Denied: ownerUid mismatch, shadow field, password field, version downgrade, unprotecting financial, immutable field change, delete
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/CUST_BAD1`).set(
      buildTenantSyncRecord(P17_OWNER_B_UID, P17_TENANT_A, "CUST_BAD1")
    )
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/CUST_BAD2`).set(
      buildTenantSyncRecord(P17_OWNER_A_UID, P17_TENANT_A, "CUST_BAD2", { extraAdminFlag: true })
    )
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/CUST_BAD3`).set(
      buildTenantSyncRecord(P17_OWNER_A_UID, P17_TENANT_A, "CUST_BAD3", { password: "leak" })
    )
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/MILK_101`).update({
      recordVersion: 1,
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/MILK_101`).update({
      financialProtected: false,
      recordVersion: 3,
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/MILK_101`).update({
      localRecordId: 999,
      recordVersion: 3,
      updatedAt: pastDate(),
    })
  );
  await assertFails(ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/MILK_101`).delete());

  // Immutable sync_operations
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_operations/op_001`).set(
      buildTenantSyncOperation(P17_OWNER_A_UID, P17_TENANT_A, "op_001")
    )
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_operations/op_bad`).set(
      buildTenantSyncOperation(P17_OWNER_A_UID, P17_TENANT_A, "op_bad", { extra: 1 })
    )
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_operations/op_001`).update({ recordVersion: 2 })
  );
  await assertFails(ownerADb.doc(`dairies/${P17_TENANT_A}/sync_operations/op_001`).delete());

  // Strict immutable audit_history
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/audit_history/aud_001`).set({
      tenantDairyId: P17_TENANT_A,
      ownerUid: P17_OWNER_A_UID,
      auditUuid: "aud_001",
      auditId: 1,
      moduleName: "CUSTOMER",
      recordId: "101",
      actionType: "CREATE",
      actionDate: "2026-12-22",
      actionTime: "10:00:00",
      performedBy: "Owner",
      syncedAt: pastDate(),
    })
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/audit_history/aud_001`).update({ actionType: "DELETE" })
  );
  await assertFails(ownerADb.doc(`dairies/${P17_TENANT_A}/audit_history/aud_001`).delete());

  // Strict recycle_bin lifecycle
  const rbRef = ownerADb.doc(`dairies/${P17_TENANT_A}/recycle_bin/rb_001`);
  await assertSucceeds(
    rbRef.set({
      tenantDairyId: P17_TENANT_A,
      ownerUid: P17_OWNER_A_UID,
      recycleUuid: "rb_001",
      category: "CUSTOMER",
      entityType: "CUSTOMER",
      originalRecordId: 101,
      displayTitle: "Ramesh",
      displaySubtitle: "C001",
      status: "IN_BIN",
      deletedBy: "Owner",
      deletedAtMillis: Date.now() - 5000,
      updatedAt: pastDate(),
    })
  );
  await assertSucceeds(
    rbRef.update({
      status: "RESTORED",
      restoredAtMillis: Date.now() - 1000,
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    rbRef.update({
      status: "IN_BIN",
      updatedAt: pastDate(),
    })
  );
  await assertFails(rbRef.delete());
});

test("Phase 17A: Legacy owner_login_directory merge fails and full overwrite strips extra fields", async () => {
  await seedPhase17Fixtures();
  const LEGACY_KEY = "11223344556677889900aabbccddeeff";
  const adminDb = testEnv.authenticatedContext(P17_ADMIN_UID, { admin: true, role: "ADMIN" }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  // Seed legacy document containing pre-hardening extra fields via rules-bypassed context
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`owner_login_directory/${LEGACY_KEY}`).set({
      authEmail: "own-00001@owners.dairysphere.app",
      ownerCode: "OWN-00001",
      tenantDairyId: P17_TENANT_A,
      status: "ACTIVE",
      updatedAt: pastDate(60000),
    });
  });

  // Merging only { authEmail, updatedAt } preserves legacy keys and MUST FAIL strict hasOnly rules
  await assertFails(
    adminDb.doc(`owner_login_directory/${LEGACY_KEY}`).set(
      {
        authEmail: "own-00001@owners.dairysphere.app",
        updatedAt: pastDate(1000),
      },
      { merge: true }
    )
  );

  // Full-document overwrite (no merge) MUST SUCCEED and strip all legacy fields
  await assertSucceeds(
    adminDb.doc(`owner_login_directory/${LEGACY_KEY}`).set({
      authEmail: "own-00001@owners.dairysphere.app",
      updatedAt: pastDate(1000),
    })
  );

  const overwrittenSnap = await assertSucceeds(
    unauthDb.doc(`owner_login_directory/${LEGACY_KEY}`).get()
  );
  const data = overwrittenSnap.data();
  const sortedKeys = Object.keys(data || {}).sort().join(",");
  if (sortedKeys !== "authEmail,updatedAt") {
    throw new Error(`Expected strictly authEmail,updatedAt after overwrite but got: ${sortedKeys}`);
  }
  if (data.ownerCode !== undefined || data.tenantDairyId !== undefined || data.status !== undefined) {
    throw new Error("Legacy fields were not stripped by full-document overwrite");
  }
});

test("Phase 17B: Skewed client wall-clock timestamps allow revoke, heartbeat, and device update while keeping server updatedAt and deviceModel enforced", async () => {
  await seedPhase17Fixtures();
  const ownerADb = testEnv.authenticatedContext(P17_OWNER_A_UID).firestore();
  const fastNow = Date.now() + 3600000; // Device A clock 1 hour ahead
  const slowNow = Date.now() - 3600000; // Device B clock 1 hour behind

  // Seed Device A and Session A created with a fast clock
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/devices/dev_skew_a`).set(
      buildDeviceDoc(P17_OWNER_A_UID, P17_TENANT_A, "dev_skew_a", {
        deviceName: "Phone A",
        deviceModel: "SM-S928B",
        firstSeenAtMillis: fastNow,
        lastSeenAtMillis: fastNow,
        updatedAt: pastDate(),
      })
    )
  );
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_skew_a`).set(
      buildSessionDoc(P17_OWNER_A_UID, P17_TENANT_A, "sess_skew_a", "dev_skew_a", {
        deviceName: "Phone A",
        createdAtMillis: fastNow,
        lastActiveAtMillis: fastNow,
        expiresAtMillis: fastNow + 86400000,
        updatedAt: pastDate(),
      })
    )
  );
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_skew_b`).set(
      buildSessionDoc(P17_OWNER_A_UID, P17_TENANT_A, "sess_skew_b", "dev_skew_a", {
        deviceName: "Phone B",
        createdAtMillis: fastNow,
        lastActiveAtMillis: fastNow,
        expiresAtMillis: fastNow + 86400000,
        updatedAt: pastDate(),
      })
    )
  );

  // Heartbeat with backward client wall-clock timestamp (>= 0) and valid server updatedAt SUCCEEDS
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_skew_b`).update({
      lastActiveAtMillis: slowNow,
      updatedAt: pastDate(),
    })
  );

  // Heartbeat with future server updatedAt MUST STILL FAIL
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_skew_b`).update({
      lastActiveAtMillis: Date.now() - 1000,
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Revoke from slow-clock Device B (revokedAtMillis < createdAtMillis, still >= 0) with valid updatedAt SUCCEEDS
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_skew_a`).update({
      isRevoked: true,
      revokedAtMillis: slowNow,
      revokedReason: "LOGOUT",
      updatedAt: pastDate(),
    })
  );

  // Negative revokedAtMillis MUST FAIL
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_skew_b`).update({
      isRevoked: true,
      revokedAtMillis: -1,
      revokedReason: "LOGOUT",
      updatedAt: pastDate(),
    })
  );

  // Device update with backward lastSeenAtMillis (>= 0) and valid updatedAt SUCCEEDS
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/devices/dev_skew_a`).update({
      lastSeenAtMillis: slowNow,
      updatedAt: pastDate(),
    })
  );

  // Device update with empty deviceModel MUST STILL FAIL
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/devices/dev_skew_a`).update({
      deviceModel: "",
      updatedAt: pastDate(),
    })
  );
});

test("Phase 17C: Cross-tenant device/session isolation, revoked session lock, UID spoofing, forbidden password fields, and immutable fields", async () => {
  await seedPhase17Fixtures();
  const ownerADb = testEnv.authenticatedContext(P17_OWNER_A_UID).firestore();
  const ownerBDb = testEnv.authenticatedContext(P17_OWNER_B_UID).firestore();

  // Seed valid device & session in Tenant A
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/devices/dev_17c_a`).set(
      buildDeviceDoc(P17_OWNER_A_UID, P17_TENANT_A, "dev_17c_a", { loginCount: 3 })
    )
  );
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_17c_a`).set(
      buildSessionDoc(P17_OWNER_A_UID, P17_TENANT_A, "sess_17c_a", "dev_17c_a")
    )
  );

  // 1. Cross-tenant device/session create, update, and list MUST FAIL
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_B}/devices/dev_x`).set(
      buildDeviceDoc(P17_OWNER_A_UID, P17_TENANT_B, "dev_x")
    )
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_B}/sessions/sess_x`).set(
      buildSessionDoc(P17_OWNER_A_UID, P17_TENANT_B, "sess_x", "dev_x")
    )
  );
  await assertFails(
    ownerBDb.doc(`dairies/${P17_TENANT_A}/devices/dev_17c_a`).update({ isTrusted: false, updatedAt: pastDate() })
  );
  await assertFails(
    ownerBDb.doc(`dairies/${P17_TENANT_A}/sessions/sess_17c_a`).update({
      isRevoked: true,
      revokedAtMillis: Date.now() - 1000,
      revokedReason: "Spoof",
      updatedAt: pastDate(),
    })
  );
  await assertFails(ownerBDb.collection(`dairies/${P17_TENANT_A}/devices`).get());
  await assertFails(ownerBDb.collection(`dairies/${P17_TENANT_A}/sessions`).get());

  // 2. Session creation with foreign ownerUid inside Tenant A MUST FAIL
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_spoof_uid`).set(
      buildSessionDoc(P17_OWNER_B_UID, P17_TENANT_A, "sess_spoof_uid", "dev_17c_a")
    )
  );

  // 3. Password/hash/salt fields MUST be rejected on devices, sessions, and sync_records
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/devices/dev_pwd`).set(
      buildDeviceDoc(P17_OWNER_A_UID, P17_TENANT_A, "dev_pwd", { password: "secret" })
    )
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_pwd`).set(
      buildSessionDoc(P17_OWNER_A_UID, P17_TENANT_A, "sess_pwd", "dev_17c_a", { passwordHash: "deadbeef" })
    )
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sync_records/CUSTOMER_pwd`).set(
      buildTenantSyncRecord(P17_OWNER_A_UID, P17_TENANT_A, "CUSTOMER_pwd", { passwordSalt: "salt123" })
    )
  );

  // 4. Device loginCount cannot be decremented
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/devices/dev_17c_a`).update({
      loginCount: 2,
      updatedAt: pastDate(),
    })
  );

  // 5. Immutable createdAtMillis and sessionVersion on session update MUST FAIL
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_17c_a`).update({
      createdAtMillis: 12345,
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_17c_a`).update({
      sessionVersion: 99,
      updatedAt: pastDate(),
    })
  );

  // 6. Revoke session, then verify heartbeat update & overwrite via set() MUST FAIL
  await assertSucceeds(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_17c_a`).update({
      isRevoked: true,
      revokedAtMillis: Date.now() - 1000,
      revokedReason: "LOGOUT",
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_17c_a`).update({
      lastActiveAtMillis: Date.now() - 500,
      updatedAt: pastDate(),
    })
  );
  await assertFails(
    ownerADb.doc(`dairies/${P17_TENANT_A}/sessions/sess_17c_a`).set(
      buildSessionDoc(P17_OWNER_A_UID, P17_TENANT_A, "sess_17c_a", "dev_17c_a", { isRevoked: false })
    )
  );
});
