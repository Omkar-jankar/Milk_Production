# Security Summary

**Reviewed Files**: 22 (Manifest, backup/extraction rules, auth & Keystore crypto, Room database & DAOs, backup encryption & cloud/Drive services, Firestore & Storage rules, sync error handlers, and PDF/file sharing utilities)
**Issues Resolved**: 2

### Issues Resolved
| Area | File | Line | What Was Happening | Impact | Status | How It Was Fixed |
|---|---|---|---|---|---|---|
| Unencrypted OS Auto Backup | `app/src/main/AndroidManifest.xml` | 15 | `android:allowBackup="true"` and permissive XML rules allowed OS cloud/ADB backup of local SQLite database and DataStore files outside the app's PBKDF2 + AES-256-GCM encrypted backup flow. | Medium | Fixed | Set `android:allowBackup="false"` in `AndroidManifest.xml` and excluded `database`, `sharedpref`, and `file` domains in `backup_rules.xml` and `data_extraction_rules.xml`. |
| User PII Logged on Sync/Backup Errors | `app/src/main/java/com/omkar/dairy/data/sync/FirestoreErrorHandler.kt`, `app/src/main/java/com/omkar/dairy/data/backup/FirebaseBackupService.kt` | 32–42 / 359–369 | `handleFirestoreError` included `userId`, `email`, `emailVerified`, `tenantId`, and provider details inside JSON written to Android `Log.e("FirestoreError", ...)`. | Medium | Fixed | Redacted all user PII and provider metadata from error logs, retaining only `error`, `operationType`, `path`, and a boolean `isSignedIn` flag. |

### Safeguards Verified
| Area | File | How It's Protected |
|---|---|---|
| Owner Password & Recovery Key | `app/src/main/java/com/omkar/dairy/data/local/PasswordHasher.kt` | Uses PBKDF2-HMAC-SHA256 (`120,000` iterations) with 16-byte random `SecureRandom` per-secret salts and constant-time `MessageDigest.isEqual` verification. |
| Session & Passphrase Storage | `app/src/main/java/com/omkar/dairy/data/local/KeystoreCryptoManager.kt` | Wraps sensitive session/passphrase values with a 256-bit AES-GCM key stored in `AndroidKeyStore`. |
| Encrypted Backups | `app/src/main/java/com/omkar/dairy/data/backup/BackupEncryptionService.kt` | Derives 256-bit AES keys per archive via PBKDF2-HMAC-SHA256 (`65,536` iterations + random 16-byte salt), encrypts GZIP payloads with AES-256-GCM (12-byte random IV, 128-bit auth tag), and verifies plaintext SHA-256 checksums before restore. |
| SQL Queries & Migrations | `app/src/main/java/com/omkar/dairy/data/local/OmkarDairyDatabase.kt`, DAOs | All Room DAO queries use compile-time parameterized bindings (`:param`), and schema migrations v1–v9 run inside transactions preserving all customer, collection, rate, ledger, and audit data. |
| Cloud Data Access Control | `firestore.rules`, `storage.rules` | Default-deny rules restrict all Firestore sync/backup/audit/recycle-bin documents and Firebase Storage paths (`backups/{userId}/{fileName}`) strictly to `request.auth.uid == userId` with schema validation and financial deletion guards. |
| File Sharing & Permissions | `app/src/main/res/xml/file_paths.xml`, `app/src/main/AndroidManifest.xml` | Declares only `INTERNET` and `ACCESS_NETWORK_STATE`; shares generated PDF receipts/reports and `.omkarbak` backups solely via non-exported `FileProvider` scoped to app-private directories. |

---

## PoC Verification

### 1. OS Auto Backup Exclusion (`allowBackup=false`)

#### Summary
| Field | Value |
|---|---|
| Issue Type | Sensitive Local Data Exposure via Unencrypted OS Backup |
| Impact | Medium |
| Affected File | `app/src/main/AndroidManifest.xml:15` |
| Test Scenario | Inspect merged `ApplicationInfo.flags` (`FLAG_ALLOW_BACKUP`) and OS backup/transfer XML rules on SDK 36. |

#### How It Was Fixed
Disabled Android Auto Backup (`android:allowBackup="false"`) and explicitly excluded `database`, `sharedpref`, and `file` domains in `res/xml/backup_rules.xml` and `res/xml/data_extraction_rules.xml` so backups are only created intentionally through the owner's encrypted backup flow.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Android package manager parses `app/src/main/AndroidManifest.xml:15` | Reads `android:allowBackup="false"` |
| 2 | OS BackupManager / device-transfer queries `data_extraction_rules.xml` (`8–16`) & `backup_rules.xml` (`9–11`) | `database`, `sharedpref`, and `file` domains are excluded |
| 3 | Automated Robolectric manifest flag check asserts `(flags and FLAG_ALLOW_BACKUP) == 0` | **Handled Safely** |

#### Conclusion
**Fix Verified** - Local Room database and DataStore files cannot be silently extracted via unencrypted OS cloud backups or device transfers.

---

### 2. Redacted PII in Firestore Sync & Backup Error Logs

#### Summary
| Field | Value |
|---|---|
| Issue Type | Sensitive User PII Logged to System Logcat |
| Impact | Medium |
| Affected File | `app/src/main/java/com/omkar/dairy/data/sync/FirestoreErrorHandler.kt:32-42` |
| Test Scenario | Trigger `FirestoreErrorHandler.handleFirestoreError` with a `PERMISSION_DENIED` exception and inspect serialized JSON payload. |

#### How It Was Fixed
Removed `userId`, `email`, `emailVerified`, `tenantId`, and provider email arrays from the diagnostic JSON built in `FirestoreErrorHandler.handleFirestoreError` and `FirebaseBackupService.handleFirestoreError`, keeping only `error`, `operationType`, `path`, and `isSignedIn`.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Exception arrives at `FirestoreErrorHandler.handleFirestoreError(...)` (`FirestoreErrorHandler.kt:21`) | Root Firestore/runtime cause extracted |
| 2 | Diagnostic `JSONObject` constructed at `FirestoreErrorHandler.kt:33–38` | Only `error`, `operationType`, `path`, `isSignedIn` populated |
| 3 | Output JSON checked against `has("userId")`, `has("authInfo")`, `has("email")` | **Handled Safely** (`false` for all PII fields) |

#### Conclusion
**Fix Verified** - Sync and backup failures no longer expose owner emails, UIDs, or auth provider metadata into device logs.
