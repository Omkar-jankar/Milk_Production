const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_owner_01";
const BOB_UID = "bob_owner_02";
const CUST1_UID = "cust_uid_1";
const CUST2_UID = "cust_uid_2";

const [storageHost, storagePortStr] = (process.env.FIREBASE_STORAGE_EMULATOR_HOST || "127.0.0.1:9199").split(":");
const storagePort = parseInt(storagePortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./storage.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    storage: {
      rules,
      host: storageHost,
      port: storagePort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

test("Backups enforce owner-only upload/read, size bounds, traversal rejection, and no delete", async () => {
  const aliceStorage = testEnv.authenticatedContext(ALICE_UID).storage();
  const bobStorage = testEnv.authenticatedContext(BOB_UID).storage();
  const unauthStorage = testEnv.unauthenticatedContext().storage();

  const payload = new Uint8Array([1, 2, 3, 4]);
  const aliceRef = aliceStorage.ref(`backups/${ALICE_UID}/ds_o1_d1_b1.omkarbak`);

  await assertSucceeds(aliceRef.put(payload, { contentType: "application/octet-stream" }));
  await assertSucceeds(aliceRef.getMetadata());

  // Cross-owner and unauthenticated access denied
  await assertFails(bobStorage.ref(`backups/${ALICE_UID}/ds_o1_d1_b1.omkarbak`).getMetadata());
  await assertFails(bobStorage.ref(`backups/${ALICE_UID}/evil.omkarbak`).put(payload));
  await assertFails(unauthStorage.ref(`backups/${ALICE_UID}/ds_o1_d1_b1.omkarbak`).getMetadata());

  // Empty upload and traversal filenames denied
  await assertFails(aliceStorage.ref(`backups/${ALICE_UID}/empty.omkarbak`).put(new Uint8Array(0)));
  await assertFails(aliceStorage.ref(`backups/${ALICE_UID}/bad..name.omkarbak`).put(payload));
  await assertFails(aliceStorage.ref(`backups/${ALICE_UID}/bad name.omkarbak`).put(payload));

  // Client delete denied
  await assertFails(aliceRef.delete());
});

test("Receipts enforce owner isolation, content types, traversal rejection, and no delete", async () => {
  const aliceStorage = testEnv.authenticatedContext(ALICE_UID).storage();
  const bobStorage = testEnv.authenticatedContext(BOB_UID).storage();

  const payload = new Uint8Array([0x25, 0x50, 0x44, 0x46]);
  const validReceipt = aliceStorage.ref(`receipts/${ALICE_UID}/inv_001.pdf`);
  await assertSucceeds(validReceipt.put(payload, { contentType: "application/pdf" }));
  await assertSucceeds(validReceipt.getMetadata());

  // Disallowed content type or extension denied
  await assertFails(
    aliceStorage.ref(`receipts/${ALICE_UID}/script.exe`).put(payload, { contentType: "application/octet-stream" })
  );
  await assertFails(
    aliceStorage.ref(`receipts/${ALICE_UID}/fake.pdf`).put(payload, { contentType: "text/html" })
  );
  await assertFails(
    aliceStorage.ref(`receipts/${ALICE_UID}/bad..inv.pdf`).put(payload, { contentType: "application/pdf" })
  );

  // Cross-owner and delete denied
  await assertFails(bobStorage.ref(`receipts/${ALICE_UID}/inv_001.pdf`).getMetadata());
  await assertFails(validReceipt.delete());
});

test("Customer slips enforce owner write, owning-customer read-only, PDF type, traversal block, and no delete", async () => {
  const aliceStorage = testEnv.authenticatedContext(ALICE_UID).storage();
  const bobStorage = testEnv.authenticatedContext(BOB_UID).storage();
  const cust1Storage = testEnv.authenticatedContext(CUST1_UID).storage();
  const cust2Storage = testEnv.authenticatedContext(CUST2_UID).storage();
  const unauthStorage = testEnv.unauthenticatedContext().storage();

  const pdfBytes = new Uint8Array([0x25, 0x50, 0x44, 0x46, 0x2d]);
  const slipPath = `customer_slips/${ALICE_UID}/${CUST1_UID}/SLIP_101.pdf`;

  await assertSucceeds(aliceStorage.ref(slipPath).put(pdfBytes, { contentType: "application/pdf" }));
  await assertSucceeds(cust1Storage.ref(slipPath).getMetadata());

  // Customer cannot overwrite or delete; other customer, other owner, and unauth cannot read
  await assertFails(cust1Storage.ref(slipPath).put(pdfBytes, { contentType: "application/pdf" }));
  await assertFails(cust1Storage.ref(slipPath).delete());
  await assertFails(aliceStorage.ref(slipPath).delete());
  await assertFails(cust2Storage.ref(slipPath).getMetadata());
  await assertFails(bobStorage.ref(slipPath).getMetadata());
  await assertFails(unauthStorage.ref(slipPath).getMetadata());

  // Non-PDF content type, non-PDF extension, traversal segments denied
  await assertFails(
    aliceStorage.ref(`customer_slips/${ALICE_UID}/${CUST1_UID}/SLIP_BAD.txt`).put(pdfBytes, { contentType: "text/plain" })
  );
  await assertFails(
    aliceStorage.ref(`customer_slips/${ALICE_UID}/${CUST1_UID}/SLIP_BAD.pdf`).put(pdfBytes, { contentType: "image/png" })
  );
  await assertFails(
    aliceStorage.ref(`customer_slips/${ALICE_UID}/${CUST1_UID}/SLIP..101.pdf`).put(pdfBytes, { contentType: "application/pdf" })
  );
  await assertFails(
    aliceStorage.ref(`customer_slips/${ALICE_UID}/bad..key/SLIP_101.pdf`).put(pdfBytes, { contentType: "application/pdf" })
  );

  // Unknown paths denied by default
  await assertFails(aliceStorage.ref(`public/anything.pdf`).put(pdfBytes, { contentType: "application/pdf" }));
});

test("Oversized uploads (>10 MB) and cross-owner deletes are strictly denied", async () => {
  const aliceStorage = testEnv.authenticatedContext(ALICE_UID).storage();
  const bobStorage = testEnv.authenticatedContext(BOB_UID).storage();
  const oversized = new Uint8Array(10 * 1024 * 1024 + 1024);

  // Oversized PDF slip (>10 MB) denied
  await assertFails(
    aliceStorage.ref(`customer_slips/${ALICE_UID}/${CUST1_UID}/SLIP_HUGE.pdf`).put(oversized, {
      contentType: "application/pdf",
    })
  );

  // Oversized receipt (>10 MB) denied
  await assertFails(
    aliceStorage.ref(`receipts/${ALICE_UID}/huge_receipt.pdf`).put(oversized, {
      contentType: "application/pdf",
    })
  );

  // Cross-owner delete attempts denied on backups, receipts, and customer slips
  await assertFails(bobStorage.ref(`backups/${ALICE_UID}/ds_o1_d1_b1.omkarbak`).delete());
  await assertFails(bobStorage.ref(`receipts/${ALICE_UID}/inv_001.pdf`).delete());
  await assertFails(bobStorage.ref(`customer_slips/${ALICE_UID}/${CUST1_UID}/SLIP_101.pdf`).delete());
});
