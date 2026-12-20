package com.omkar.dairy.data.backup

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupSettingsState
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.RemoteBackupItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class FirebaseOperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

/**
 * Firebase Cloud Storage + Firestore Backup Service.
 *
 * Security & Compliance:
 * - Authenticates strictly via Google Sign-In + Jetpack Credential Manager (`GetGoogleIdOption`).
 * - Stores encrypted backup payloads strictly under private path `backups/{uid}/{fileName}`.
 * - Stores metadata in single provisioned database (`R.string.firestore_database_id`) under
 *   `/users/{uid}/backups/{backupId}` with `FieldValue.serverTimestamp()` and `.filterValues { it != null }`.
 * - Never generates or exposes public download URLs.
 */
class FirebaseBackupService(private val context: Context) {

    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    }
    private val storage: FirebaseStorage by lazy { FirebaseStorage.getInstance() }

    fun getCurrentUser(): FirebaseUser? = runCatching { auth.currentUser }.getOrNull()

    suspend fun signInWithGoogle(activity: Activity): BackupResult<FirebaseUser> {
        return try {
            val webClientIdResId = context.resources.getIdentifier(
                "default_web_client_id",
                "string",
                context.packageName
            )
            val webClientId = if (webClientIdResId != 0) context.getString(webClientIdResId) else ""
            if (webClientId.isBlank()) {
                return BackupResult.Error(
                    BackupError.CLOUD_NOT_CONFIGURED,
                    "Missing default_web_client_id in Firebase configuration"
                )
            }
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(webClientId)
                .setAutoSelectEnabled(false)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()

            val credentialManager = CredentialManager.create(activity)
            val result = credentialManager.getCredential(activity, request)
            val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(result.credential.data)
            val firebaseCredential = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
            val authResult = auth.signInWithCredential(firebaseCredential).await()
            val user = authResult.user
                ?: return BackupResult.Error(BackupError.AUTH_REQUIRED, "Firebase sign-in returned null user")
            BackupResult.Success(user)
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            BackupResult.Error(BackupError.AUTH_REQUIRED, "Google Sign-In cancelled")
        } catch (e: NoCredentialException) {
            BackupResult.Error(BackupError.AUTH_REQUIRED, e.localizedMessage ?: "No Google account available on device")
        } catch (e: Exception) {
            BackupResult.Error(BackupError.AUTH_REQUIRED, e.localizedMessage ?: "Google Sign-In failed")
        }
    }

    suspend fun signOut() {
        runCatching {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        }
        runCatching { auth.signOut() }
    }

    suspend fun uploadEncryptedBackup(
        backupId: String,
        fileName: String,
        backupType: BackupType,
        sha256Checksum: String,
        formatVersion: Int,
        schemaVersion: Int,
        recordCountSummary: String,
        createdAtMillis: Long,
        encryptedBytes: ByteArray,
        onProgress: (Float) -> Unit
    ): BackupResult<String> = withContext(Dispatchers.IO) {
        val user = getCurrentUser()
            ?: return@withContext BackupResult.Error(BackupError.AUTH_REQUIRED, "Sign in with Google for Firebase Backup")
        val uid = user.uid
        val sanitizedId = sanitizeFirestoreId(backupId)
        val safeFileName = fileName.replace("..", "_").replace(Regex("[^a-zA-Z0-9._-]"), "_")
        if (safeFileName.isBlank() || safeFileName.contains("..")) {
            return@withContext BackupResult.Error(BackupError.INTEGRITY_FAILED, "Invalid backup file name")
        }
        val storagePath = "backups/$uid/$safeFileName"
        val docPath = "users/$uid/backups/$sanitizedId"

        try {
            // 1. Write initial PENDING metadata document (matching firestore.rules exactly)
            val pendingDoc = mapOf<String, Any?>(
                "userId" to uid,
                "backupId" to sanitizedId,
                "backupType" to backupType.name,
                "location" to BackupLocation.FIREBASE.name,
                "storagePath" to storagePath,
                "fileName" to safeFileName,
                "fileSizeBytes" to encryptedBytes.size.toLong(),
                "formatVersion" to formatVersion,
                "schemaVersion" to schemaVersion,
                "sha256Checksum" to sha256Checksum,
                "recordCountsSummary" to recordCountSummary.take(500),
                "status" to BackupStatus.PENDING.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            firestore.document(docPath).set(pendingDoc).await()

            // 2. Upload private encrypted archive to Firebase Storage (NO public URL created)
            val metadata = StorageMetadata.Builder()
                .setContentType("application/octet-stream")
                .setCustomMetadata("backupId", sanitizedId)
                .setCustomMetadata("sha256", sha256Checksum)
                .setCustomMetadata("formatVersion", formatVersion.toString())
                .setCustomMetadata("schemaVersion", schemaVersion.toString())
                .setCustomMetadata("recordCounts", recordCountSummary.take(250))
                .setCustomMetadata("createdAtMillis", createdAtMillis.toString())
                .build()

            val ref = storage.reference.child(storagePath)
            val uploadTask = ref.putBytes(encryptedBytes, metadata)
            uploadTask.addOnProgressListener { snap ->
                if (snap.totalByteCount > 0) {
                    onProgress((snap.bytesTransferred.toFloat() / snap.totalByteCount.toFloat()).coerceIn(0f, 0.95f))
                }
            }
            uploadTask.await()

            // 3. Mark metadata SUCCESSFUL (terminal state)
            val updateDoc = mapOf<String, Any?>(
                "status" to BackupStatus.SUCCESSFUL.name,
                "fileSizeBytes" to encryptedBytes.size.toLong(),
                "sha256Checksum" to sha256Checksum,
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            firestore.document(docPath).update(updateDoc).await()

            onProgress(1f)
            BackupResult.Success(storagePath)
        } catch (e: CancellationException) {
            throw e
        } catch (se: StorageException) {
            markCloudMetadataFailed(docPath, se.localizedMessage)
            val mapped = when (se.errorCode) {
                StorageException.ERROR_NOT_AUTHENTICATED -> BackupError.AUTH_EXPIRED
                StorageException.ERROR_NOT_AUTHORIZED,
                StorageException.ERROR_BUCKET_NOT_FOUND,
                StorageException.ERROR_PROJECT_NOT_FOUND -> BackupError.CLOUD_NOT_CONFIGURED
                StorageException.ERROR_RETRY_LIMIT_EXCEEDED -> BackupError.NETWORK_UNAVAILABLE
                else -> BackupError.IO_ERROR
            }
            BackupResult.Error(mapped, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(se.localizedMessage))
        } catch (fe: FirebaseFirestoreException) {
            handleFirestoreError(fe, FirebaseOperationType.WRITE, docPath)
            val mapped = if (fe.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
                BackupError.NETWORK_UNAVAILABLE
            } else {
                BackupError.CLOUD_NOT_CONFIGURED
            }
            BackupResult.Error(mapped, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(fe.localizedMessage))
        } catch (t: Throwable) {
            markCloudMetadataFailed(docPath, t.localizedMessage)
            BackupResult.Error(BackupError.IO_ERROR, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage))
        }
    }

    suspend fun syncBackupSettingsMetadata(settings: BackupSettingsState): BackupResult<Unit> =
        withContext(Dispatchers.IO) {
            val uid = getCurrentUser()?.uid ?: return@withContext BackupResult.Error(BackupError.AUTH_REQUIRED)
            val docPath = "users/$uid/settings/backup"
            try {
                val payload = mapOf<String, Any?>(
                    "userId" to uid,
                    "autoBackupEnabled" to settings.autoBackupEnabled,
                    "frequency" to settings.frequency.name,
                    "driveEnabled" to settings.googleDriveEnabled,
                    "firebaseEnabled" to settings.firebaseEnabled,
                    "wifiOnly" to settings.wifiOnly,
                    "lastBackupAtMillis" to settings.lastSuccessfulBackupAt,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                firestore.document(docPath).set(payload, SetOptions.merge()).await()
                BackupResult.Success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                handleFirestoreError(t, FirebaseOperationType.WRITE, docPath)
                BackupResult.Error(BackupError.IO_ERROR, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage))
            }
        }

    suspend fun listBackups(): BackupResult<List<RemoteBackupItem>> = withContext(Dispatchers.IO) {
        val uid = getCurrentUser()?.uid
            ?: return@withContext BackupResult.Error(BackupError.AUTH_REQUIRED, "Sign in with Google for Firebase Backup")
        val collectionPath = "users/$uid/backups"
        try {
            val byPath = LinkedHashMap<String, RemoteBackupItem>()

            // 1. Read Firestore metadata documents scoped under owner UID
            val querySnap = runCatching {
                firestore.collection("users").document(uid).collection("backups").get().await()
            }.onFailure { err ->
                handleFirestoreError(err, FirebaseOperationType.LIST, collectionPath)
            }.getOrNull()

            if (querySnap != null) {
                for (doc in querySnap.documents) {
                    val data = doc.data ?: continue
                    val storagePath = (data["storagePath"] as? String)?.trimStart('/') ?: continue
                    if (!isSafeOwnerBackupStoragePath(uid, storagePath)) continue
                    val status = data["status"] as? String
                    if (status == BackupStatus.FAILED.name) continue
                    val tsMillis = doc.getTimestamp("createdAt")?.toDate()?.time ?: System.currentTimeMillis()
                    byPath[storagePath] = RemoteBackupItem(
                        remoteId = storagePath,
                        backupId = data["backupId"] as? String ?: doc.id,
                        location = BackupLocation.FIREBASE,
                        fileName = data["fileName"] as? String ?: storagePath.substringAfterLast('/'),
                        fileSizeBytes = (data["fileSizeBytes"] as? Number)?.toLong() ?: 0L,
                        createdAtMillis = tsMillis,
                        sha256Checksum = data["sha256Checksum"] as? String,
                        formatVersion = (data["formatVersion"] as? Number)?.toInt(),
                        schemaVersion = (data["schemaVersion"] as? Number)?.toInt(),
                        recordCountSummary = data["recordCountsSummary"] as? String
                    )
                }
            }

            // 2. Supplement from private Firebase Storage path backups/{uid}
            val listResult = runCatching {
                storage.reference.child("backups/$uid").listAll().await()
            }.getOrNull()

            if (listResult != null) {
                for (itemRef in listResult.items) {
                    val path = itemRef.path.trimStart('/')
                    if (!isSafeOwnerBackupStoragePath(uid, path)) continue
                    if (!byPath.containsKey(path)) {
                        val meta = runCatching { itemRef.metadata.await() }.getOrNull()
                        byPath[path] = RemoteBackupItem(
                            remoteId = path,
                            backupId = meta?.getCustomMetadata("backupId") ?: itemRef.name.removeSuffix(".omkarbak"),
                            location = BackupLocation.FIREBASE,
                            fileName = itemRef.name,
                            fileSizeBytes = meta?.sizeBytes ?: 0L,
                            createdAtMillis = meta?.getCustomMetadata("createdAtMillis")?.toLongOrNull()
                                ?: meta?.creationTimeMillis ?: System.currentTimeMillis(),
                            sha256Checksum = meta?.getCustomMetadata("sha256"),
                            formatVersion = meta?.getCustomMetadata("formatVersion")?.toIntOrNull(),
                            schemaVersion = meta?.getCustomMetadata("schemaVersion")?.toIntOrNull(),
                            recordCountSummary = meta?.getCustomMetadata("recordCounts")
                        )
                    }
                }
            }

            BackupResult.Success(byPath.values.sortedByDescending { it.createdAtMillis })
        } catch (e: CancellationException) {
            throw e
        } catch (se: StorageException) {
            BackupResult.Error(BackupError.CLOUD_NOT_CONFIGURED, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(se.localizedMessage))
        } catch (t: Throwable) {
            BackupResult.Error(BackupError.IO_ERROR, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage))
        }
    }

    suspend fun downloadBackup(
        storagePath: String,
        onProgress: (Float) -> Unit
    ): BackupResult<ByteArray> = withContext(Dispatchers.IO) {
        val uid = getCurrentUser()?.uid
            ?: return@withContext BackupResult.Error(BackupError.AUTH_REQUIRED)
        val normalizedPath = storagePath.trimStart('/')
        if (!isSafeOwnerBackupStoragePath(uid, normalizedPath)) {
            return@withContext BackupResult.Error(BackupError.INTEGRITY_FAILED, "Path outside owner scope")
        }
        try {
            onProgress(0.20f)
            val bytes = storage.reference.child(normalizedPath).getBytes(MAX_DOWNLOAD_BYTES).await()
            onProgress(1f)
            BackupResult.Success(bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (se: StorageException) {
            val mapped = when (se.errorCode) {
                StorageException.ERROR_NOT_AUTHENTICATED -> BackupError.AUTH_EXPIRED
                StorageException.ERROR_RETRY_LIMIT_EXCEEDED -> BackupError.NETWORK_UNAVAILABLE
                else -> BackupError.IO_ERROR
            }
            BackupResult.Error(mapped, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(se.localizedMessage))
        } catch (t: Throwable) {
            BackupResult.Error(BackupError.IO_ERROR, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage))
        }
    }

    private suspend fun markCloudMetadataFailed(docPath: String, errorMsg: String?) {
        runCatching {
            val safeDetails = com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(
                errorMsg ?: "Upload failed",
                maxLen = 300
            )
            firestore.document(docPath).update(
                mapOf<String, Any?>(
                    "status" to BackupStatus.FAILED.name,
                    "errorDetails" to safeDetails,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    private fun handleFirestoreError(
        exception: Throwable,
        operationType: FirebaseOperationType,
        path: String?
    ): String {
        val causes = generateSequence(exception) { it.cause }
        val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
            ?: causes.firstOrNull { it !is CancellationException }
            ?: exception

        val currentUser = runCatching { auth.currentUser }.getOrNull()
        val scrubbedMsg = com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(
            rootError.message ?: rootError.javaClass.simpleName
        )
        val scrubbedPath = com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(
            path ?: "unknown",
            maxLen = 180
        )
        val errorInfoJson = JSONObject().apply {
            put("error", scrubbedMsg)
            put("operationType", operationType.value)
            put("path", scrubbedPath)
            put("isSignedIn", currentUser != null)
        }

        val jsonString = errorInfoJson.toString()
        Log.e("FirestoreError", "Firestore Error: $jsonString")
        return jsonString
    }

    private fun sanitizeFirestoreId(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120).ifBlank { "backup_doc" }
    }

    companion object {
        private const val MAX_DOWNLOAD_BYTES = 50L * 1024L * 1024L
        private val BACKUP_FILE_NAME_REGEX = Regex("^[a-zA-Z0-9._-]+$")

        internal fun isSafeOwnerBackupStoragePath(uid: String, storagePath: String): Boolean {
            if (uid.isBlank() || storagePath.isBlank()) return false
            val normalizedPath = storagePath.trimStart('/')
            val expectedPrefix = "backups/$uid/"
            if (!normalizedPath.startsWith(expectedPrefix)) return false
            val fileName = normalizedPath.removePrefix(expectedPrefix)
            if (fileName.isEmpty() ||
                fileName.contains('/') ||
                fileName.contains('\\') ||
                fileName.contains("..")
            ) {
                return false
            }
            return BACKUP_FILE_NAME_REGEX.matches(fileName)
        }
    }
}
