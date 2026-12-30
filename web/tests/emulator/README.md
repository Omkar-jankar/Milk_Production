# DairySphere Web – Local Firebase Emulator Testing

All tests inside `web/tests/emulator/` run **strictly against local loopback emulators** using the synthetic project ID `demo-dairysphere-test`. They **never** connect to production Firebase, never require real credentials, and fail closed if the emulator flag or JAR is missing.

## Read-Only Rules Fixture

- `fixtures/firestore.rules.test-copy` is a **byte-for-byte test-only copy** of the root `firestore.rules`.
- **Do NOT edit it and do NOT deploy it.**
- Unit test `Phase 11.4` verifies its SHA-256 hash matches root `firestore.rules` exactly.

## Running Automated Tests

### 1. Offline Unit Tests (no emulator required)
```bash
npm --prefix web test
```

### 2. Live Firestore Emulator Integration Tests
Automatically starts the local Cloud Firestore Emulator (`127.0.0.1:8085`), runs `tests/emulator/firestoreEmulator.test.ts`, and stops the emulator cleanly when finished:
```bash
npm --prefix web run test:emulator
```

### 3. Manual Start / Stop (optional debugging)
Start Firestore Emulator only:
```bash
java -jar /opt/firebase-emulators/cloud-firestore-emulator-v1.22.0.jar \
  --host 127.0.0.1 \
  --port 8085 \
  --project_id demo-dairysphere-test \
  --rules web/tests/emulator/fixtures/firestore.rules.test-copy
```
Stop it with `Ctrl+C` (or `kill <PID>`).

### 4. Connecting the Web App Manually to Local Emulators
Set these **local-only** environment variables when starting Vite (never set them in production builds):
```bash
VITE_USE_FIREBASE_EMULATORS=true \
VITE_EMULATOR_PROJECT_ID=demo-dairysphere-test \
VITE_FIREBASE_AUTH_EMULATOR_HOST=127.0.0.1:9099 \
VITE_FIREBASE_FIRESTORE_EMULATOR_HOST=127.0.0.1:8085 \
VITE_FIREBASE_STORAGE_EMULATOR_HOST=127.0.0.1:9199 \
npm --prefix web run dev
```
Guard behavior in `web/src/lib/firebaseEmulatorConfig.ts`:
- Disabled unless `VITE_USE_FIREBASE_EMULATORS === 'true'`.
- Allows loopback hosts only (`127.0.0.1`, `localhost`, `[::1]`).
- Requires a `demo-*` project ID (refuses production project IDs).
- Never falls back to `/__/firebase/init.json` or production Firebase.

## Environment Availability Matrix

| Component | Status | Notes |
| --- | --- | --- |
| Cloud Firestore Emulator (`cloud-firestore-emulator-v1.22.0.jar`) | Available | Pre-installed at `/opt/firebase-emulators/`; tested live with verbatim `firestore.rules` |
| Firebase Auth Emulator JAR | **Not cached** | Cannot run live password/token Auth Emulator sign-in flows offline without downloading emulator binaries |
| Firebase Storage Emulator JAR | **Not cached** | Cannot run live binary PDF upload/download Storage rules tests offline |
| Browser E2E (Playwright / Chromium) | **Not installed** | No headless browser available in container; UI E2E flows remain untested in a real browser |
| Root `firebase.json` | Untouched | Declares Firestore (8085) & Storage (9199) only; no Auth emulator port configured |
