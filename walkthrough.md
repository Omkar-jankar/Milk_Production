# Security Summary

**Reviewed Areas**: Android Manifest and extraction rules, authentication and session handling, password hashing and Keystore encryption, Firestore and Storage security rules, local/Firebase/Google Drive backup services, customer cloud PDF slips, sync engine, CSV report exports, Gradle dependencies, ProGuard rules, and CI workflow.
**Issues Resolved in Final Hardening Pass**: 10 code/config hardening improvements (plus 2 earlier baseline fixes preserved).

### Issues Resolved
| Area | File | What Was Happening | Impact | Status | How It Was Fixed |
|---|---|---|---|---|---|
| Unencrypted OS Auto Backup (Earlier Fix) | `app/src/main/AndroidManifest.xml`, `res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml` | Permissive OS backup settings risked exposing local Room database and DataStore files outside the encrypted backup flow. | Medium | Fixed | Set `android:allowBackup="false"` and excluded `database`, `sharedpref`, and `file` domains. |
| User PII in Sync/Backup Logs (Earlier Fix) | `data/sync/FirestoreErrorHandler.kt`, `data/backup/FirebaseBackupService.kt` | Error logs previously serialized user IDs, emails, and provider metadata. | Medium | Fixed | Removed user PII fields from diagnostic logs and retained only sanitized operation context. |
| Admin Self-Promotion Risk (Earlier Fix) | `firestore.rules` | Previously needed explicit lock-down against client-side `/admins/{uid}` writes. | High | Fixed | Blocked client `create`, `update`, `delete`, and `list` on `/admins/{adminUid}`; only server-side Admin SDK can manage admin documents. |
| Storage Delete & Size Guardrails (Earlier Fix) | `storage.rules` | Delete paths and missing file-size checks needed strict enforcement. | High | Fixed | Explicit `allow delete: if false`, non-null/positive size checks, size caps, content-type validation, and `..` rejection on all paths. |
| Unbounded Backup Decompression & Timing/Key Hygiene | `data/backup/BackupEncryptionService.kt` | Decompression had no hard upper bound, salt/IV lengths were not strictly validated, SHA-256 comparison wasn't constant-time, and PBKDF2 key buffers were not cleared. | High | Fixed | Enforced `100 MB` streaming decompression cap, exact `16`-byte salt / `12`-byte IV checks, plaintext size match, `MessageDigest.isEqual`, and zeroed password/key arrays in `finally`. |
| Unbounded Password Verification Parameters | `data/local/PasswordHasher.kt` | `verifySecret` accepted arbitrary stored iteration counts, salt lengths, and hash sizes. | Medium | Fixed | Bounded `iterations` to `10,000..1,000,000`, `salt.size >= 8`, and expected hash length to `16..64` bytes. |
| Encoded Path Traversal Bypass | `domain/usecase/SecurityInputValidator.kt` | URI/attachment path validation checked raw strings without checking decoded traversal sequences, backslashes, or null bytes. | Medium | Fixed | Added `containsTraversalOrNull` checking raw and URL-decoded lowercase strings for `..`, `\u0000`, `\`, `%2e%2e`, `%00`, and `%5c`. |
| Deterministic JVM Test Key Fallback | `data/local/KeystoreCryptoManager.kt` | Software fallback for non-Android JVM tests derived a key from a fixed seed string. | Low | Fixed | Replaced fixed seed with a random 256-bit AES key generated via `KeyGenerator` and `SecureRandom`. |
| Oversized Local Backup & Traversal Filenames | `data/backup/LocalBackupService.kt` | Internal backup filenames did not explicitly reject `..`/blank names and SAF imports lacked a streaming size cap. | Medium | Fixed | Rejected blank/`..` filenames and enforced a `50 MB` streaming read limit on SAF imports. |
| Cloud Slip Integrity & Path Validation | `data/receipt/CustomerCloudSlipService.kt` | Cloud PDF slip downloads lacked strict storage-path prefix validation, SHA-256 verification on download, and a `10 MB` read cap on upload/sync. | Medium | Fixed | Enforced `MAX_SLIP_PDF_BYTES = 10 MB`, `isSafeSlipStoragePath`, constant-time SHA-256 verification (`verifyChecksumIfPresent`), filename sanitization, and scrubbed upload errors. |
| Firebase Backup Storage Path & Error Scrubbing | `data/backup/FirebaseBackupService.kt` | Storage fallback listing and error returns needed strict path filtering and secret scrubbing. | Medium | Fixed | Rejected `..` in `safeFileName`, validated Storage `listAll()` items via `isSafeOwnerBackupStoragePath`, and scrubbed exception messages before returning errors. |
| Sync Immutability Latch & Error Scrubbing | `data/sync/FirestoreSyncService.kt` | Client push needed a one-way `financialProtected` latch against accidental downgrade, and raw exceptions were persisted to `sync_queue.lastError`. | Medium | Fixed | Enforced `effectiveProtected = remoteProtected || localProtected` and scrubbed exception messages before storing `lastError`. |
| Google Drive Folder ID Validation & Error Scrubbing | `data/backup/GoogleDriveBackupService.kt` | Newly created Drive folder IDs were not re-checked against the expected ID format and I/O errors were returned raw. | Low | Fixed | Validated created folder IDs against `REMOTE_ID_REGEX` and scrubbed error messages with `SecurityInputValidator.scrubSensitiveError`. |
| Keystore File Git Hygiene | `.gitignore` | `.jks` and `.keystore` patterns were not explicitly listed in `.gitignore`. | Low | Fixed | Added `*.jks` and `*.keystore` to `.gitignore` without modifying existing `debug.keystore` or `debug.keystore.base64`. |

### Safeguards Verified
| Area | File | How It's Protected |
|---|---|---|
| Role & Session Binding | `SessionPreferences.kt`, `SecurityCoordinator.kt` | Binds active session tokens to `tokenSessionVersion`, `tokenOwnerId`, and `tokenDairyId` across Admin, Owner, and Customer roles; blocks stale/revoked tokens. |
| Multi-Tenant Cloud Rules | `firestore.rules`, `storage.rules` | Verified against Firebase Emulator (`16/16` passing): cross-owner reads/writes, admin self-promotion, deletes, and oversized uploads (>10 MB slips/receipts) are denied. |
| Parameterized Local Database | `BackupSnapshotSerializer.kt`, Room DAOs | SQL queries use explicit allowlisted table names and `?` bind parameters; schema version 16 preserved. |
| Report CSV Export Safety | `ReportCsvGenerator.kt`, `DairyFinanceValidation.kt` | Neutralizes spreadsheet formula prefixes (`=`, `+`, `-`, `@`, `\t`, `\r`) while preserving legitimate negative numbers. |
| Debug-Only App Check Debug Provider | `app/build.gradle.kts`, `OmkarDairyApplication.kt` | `firebase-appcheck-debug` is scoped to `debugImplementation` and loaded reflectively only when `BuildConfig.DEBUG` is true. |

---

## PoC Verification

### 1. Encrypted Backup & Password Parameter Hardening
- **Issue Type**: Oversized decompression, invalid crypto parameters, and non-constant-time digest checks.
- **Affected Files**: `BackupEncryptionService.kt`, `PasswordHasher.kt`, `LocalBackupService.kt`.
- **Verification**: Robolectric unit tests in `FinalSecurityHardeningAuditTest.kt` (`8/8` passing) confirm that invalid salt/IV lengths, inflated plaintext size metadata, excessive/low PBKDF2 iterations, short salts, traversal backup filenames, and >50 MB SAF imports are all rejected cleanly.
- **Conclusion**: **Fix Verified**.

### 2. Encoded Traversal, Cloud Slip Integrity, and Error Scrubbing
- **Issue Type**: Encoded path traversal bypasses, tampered/cross-tenant cloud PDF slip paths, and raw error detail leakage.
- **Affected Files**: `SecurityInputValidator.kt`, `CustomerCloudSlipService.kt`, `FirebaseBackupService.kt`, `FirestoreSyncService.kt`, `GoogleDriveBackupService.kt`.
- **Verification**: `FinalSecurityHardeningAuditTest.kt` confirms URL-encoded traversal (`%2e%2e`), backslashes, null bytes, unsafe schemes, non-owner/traversal slip paths, invalid `.exe` slip extensions, and tampered SHA-256 digests are rejected, while `scrubSensitiveError` strips sensitive values.
- **Conclusion**: **Fix Verified**.

### 3. Storage Rules Size Limits & Delete Denial
- **Issue Type**: Oversized uploads and unauthorized file deletion in Firebase Storage.
- **Affected Files**: `storage.rules`, `storage.test.js`.
- **Verification**: Firebase Emulator suite (`firestore.test.js` + `storage.test.js`) passed `16/16`, confirming >10 MB PDF slip uploads, >10 MB receipt uploads, and cross-owner delete attempts on backups/receipts/slips are denied.
- **Conclusion**: **Fix Verified**.

### 4. Session Binding, Cross-Owner Revocation & CSV Safety
- **Issue Type**: Token replay across session versions, cross-owner revocation, and CSV formula injection.
- **Affected Files**: `SessionPreferences.kt`, `KeystoreCryptoManager.kt`, `ReportCsvGenerator.kt`, `DairyFinanceValidation.kt`.
- **Verification**: `FinalSecurityHardeningAuditTest.kt` and `11` targeted security regression suites (`83/83` passing, `91/91` total freshly run JVM/Robolectric tests) confirm unique AES-GCM ciphertexts, fail-closed decryption, session-version invalidation, cross-owner revocation blocking, and CSV formula neutralization.
- **Conclusion**: **Fix Verified**.

### Remaining Manual Actions Before Production
- Deploy `firestore.rules` and `storage.rules` manually to the live Firebase project (`firebase deploy --only firestore:rules,storage`).
- Provision `/admins/{uid}` documents exclusively via a trusted server-side Admin SDK process.
- Resolve the release App Check provider mismatch (`app/build.gradle.kts` bundles `firebase-appcheck-recaptcha` while `OmkarDairyApplication.kt` loads `PlayIntegrityAppCheckProviderFactory` reflectively).
- Supply a production upload keystore (`my-upload-key.jks` + CI signing secrets) to generate a signed release APK/AAB.
- Upgrade `okhttp` from `4.10.0` to `4.12.0+` and test `isMinifyEnabled = true` with R8 before release.
- Complete physical-device testing of Google Sign-In, Google Drive backup/restore, WorkManager scheduling, and PDF slip upload/download.
