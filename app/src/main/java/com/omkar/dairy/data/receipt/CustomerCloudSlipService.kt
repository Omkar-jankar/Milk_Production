package com.omkar.dairy.data.receipt

import android.content.Context
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.CloudSlipSaveOutcome
import com.omkar.dairy.domain.model.CloudSlipSyncStatus
import com.omkar.dairy.domain.model.CloudSlipType
import com.omkar.dairy.domain.model.CustomerCloudSlipMetadata
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.usecase.SecurityInputValidator
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Private Firebase Storage + Firestore service linking generated PDF slips directly to
 * each Customer Account under strict tenant (`dairyId`) and customer isolation.
 *
 * Security & Reliability Guarantees:
 * - Zero public download URLs; objects live under private `customer_slips/{ownerUid}/{customerKey}/{fileName}`.
 * - Per-`slipId` Mutex + SHA-256 deduplication prevents duplicate uploads on rapid taps.
 * - Offline or unauthenticated sessions durably queue `PENDING_UPLOAD` / `AUTH_REQUIRED` locally
 *   and never report false cloud upload success.
 */
class CustomerCloudSlipService(
    private val context: Context,
    private val database: OmkarDairyDatabase,
    private val connectivityMonitor: ConnectivityMonitor? = null,
    val store: CustomerCloudSlipStore = CustomerCloudSlipStore(context)
) {
    private val slipLocks = ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(slipId: String): Mutex = slipLocks.getOrPut(slipId) { Mutex() }

    private fun currentFirebaseUser(): FirebaseUser? =
        runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()

    private fun firestoreOrNull(): FirebaseFirestore? = runCatching {
        FirebaseFirestore.getInstance(
            FirebaseApp.getInstance(),
            context.getString(R.string.firestore_database_id)
        )
    }.getOrNull()

    private fun storageOrNull(): FirebaseStorage? =
        runCatching { FirebaseStorage.getInstance() }.getOrNull()

    fun observeCustomerSlips(dairyId: Long, customerId: Long): Flow<List<CustomerCloudSlipMetadata>> {
        return store.observeForCustomer(dairyId, customerId)
    }

    fun observeDairySlips(dairyId: Long): Flow<List<CustomerCloudSlipMetadata>> {
        return store.observeForDairy(dairyId)
    }

    suspend fun saveOrSyncSlip(
        slipId: String,
        dairyId: Long,
        dairyCode: String,
        ownerId: Long,
        customerId: Long,
        customerCode: String,
        customerName: String,
        customerUid: String?,
        receipt: ReceiptRecord?,
        slipType: CloudSlipType,
        milkTypeCode: String,
        sessionCode: String,
        collectionDate: String?,
        periodStartDate: String?,
        periodEndDate: String?,
        sourcePdfFile: File
    ): CloudSlipSaveOutcome = withContext(Dispatchers.IO) {
        val cleanSlipId = sanitizeId(slipId)
        mutexFor(cleanSlipId).withLock {
            val bytes = if (sourcePdfFile.exists() && sourcePdfFile.length() in 1L..MAX_SLIP_PDF_BYTES) {
                sourcePdfFile.readBytes()
            } else {
                ByteArray(0)
            }
            val now = System.currentTimeMillis()
            val safeDairyCode = sanitizeId(dairyCode.ifBlank { "DRY_${dairyId.toString().padStart(5, '0')}" })
            val safeFileName = sanitizePdfFileName("${cleanSlipId}.pdf")
            val persistentLocalFile = writePersistentLocalCopy(
                dairyCode = safeDairyCode,
                customerId = customerId,
                fileName = safeFileName,
                bytes = bytes
            )
            val checksum = CustomerCloudSlipStore.computeSha256(bytes)
            val existing = store.getBySlipId(cleanSlipId)

            if (existing != null &&
                existing.checksumSha256 == checksum &&
                existing.syncStatus == CloudSlipSyncStatus.SYNCED &&
                existing.storagePath.isNotBlank()
            ) {
                return@withLock CloudSlipSaveOutcome(
                    metadata = existing.copy(
                        localFilePath = persistentLocalFile?.absolutePath ?: existing.localFilePath,
                        receiptId = receipt?.receiptId ?: existing.receiptId,
                        receiptNumber = receipt?.receiptNumber?.ifBlank { existing.receiptNumber } ?: existing.receiptNumber
                    ).also { store.upsert(it) },
                    receipt = receipt,
                    uploadedToCloudNow = false
                )
            }

            val nextVersion = when {
                existing == null -> 1
                existing.checksumSha256 == checksum -> existing.recordVersion
                else -> existing.recordVersion + 1
            }

            val normalizedMilkType = milkTypeCode.uppercase().let {
                if (it in setOf("COW", "BUFFALO", "BOTH")) it else "BOTH"
            }
            val normalizedSession = sessionCode.uppercase().let {
                if (it in setOf("MORNING", "EVENING", "ALL")) it else "ALL"
            }
            val cleanCustomerUid = customerUid?.trim()?.takeIf { it.matches(Regex("^[a-zA-Z0-9_-]{1,128}$")) }

            val baseMeta = CustomerCloudSlipMetadata(
                slipId = cleanSlipId,
                dairyId = dairyId,
                dairyCode = safeDairyCode,
                ownerId = ownerId.coerceAtLeast(1L),
                ownerUid = existing?.ownerUid ?: "",
                customerId = customerId.coerceAtLeast(1L),
                customerCode = customerCode.ifBlank { "CUST-$customerId" }.take(40),
                customerName = customerName.ifBlank { "Customer" }.take(120),
                customerUid = cleanCustomerUid ?: existing?.customerUid,
                receiptId = receipt?.receiptId ?: existing?.receiptId,
                receiptNumber = receipt?.receiptNumber ?: existing?.receiptNumber ?: cleanSlipId,
                slipType = slipType,
                milkTypeCode = normalizedMilkType,
                sessionCode = normalizedSession,
                collectionDate = collectionDate,
                periodStartDate = periodStartDate,
                periodEndDate = periodEndDate,
                localFilePath = persistentLocalFile?.absolutePath ?: sourcePdfFile.absolutePath,
                storagePath = existing?.storagePath ?: "",
                fileName = safeFileName,
                checksumSha256 = checksum,
                fileSizeBytes = bytes.size.toLong(),
                recordVersion = nextVersion,
                syncStatus = CloudSlipSyncStatus.PENDING_UPLOAD,
                lastError = null,
                createdAtMillis = existing?.createdAtMillis ?: now,
                updatedAtMillis = now
            )

            attemptUploadInternal(baseMeta, bytes, receipt)
        }
    }

    suspend fun syncPendingCloudSlips(): Int = withContext(Dispatchers.IO) {
        val pending = store.getAll().filter {
            it.syncStatus != CloudSlipSyncStatus.SYNCED
        }
        if (pending.isEmpty()) return@withContext 0
        var syncedCount = 0
        for (item in pending) {
            val file = item.localFilePath?.let { File(it) }
            if (file == null || !file.exists() || file.length() <= 0L) continue
            val outcome = mutexFor(item.slipId).withLock {
                attemptUploadInternal(item, file.readBytes(), null)
            }
            if (outcome.uploadedToCloudNow || outcome.metadata.syncStatus == CloudSlipSyncStatus.SYNCED) {
                syncedCount++
            }
        }
        syncedCount
    }

    suspend fun pullCustomerSlipsIfSignedIn(
        dairyId: Long,
        dairyCode: String,
        customerId: Long,
        customerUid: String?
    ): Int = withContext(Dispatchers.IO) {
        val user = currentFirebaseUser() ?: return@withContext 0
        val online = connectivityMonitor?.isCurrentlyOnline() ?: true
        if (!online) return@withContext 0
        val firestore = firestoreOrNull() ?: return@withContext 0

        val safeDairyCode = sanitizeId(dairyCode.ifBlank { "DRY_${dairyId.toString().padStart(5, '0')}" })
        return@withContext runCatching {
            val colRef = firestore.collection("dairies")
                .document(safeDairyCode)
                .collection("customer_slips")
            val querySnap = if (!customerUid.isNullOrBlank() && user.uid == customerUid) {
                colRef.whereEqualTo("customerUid", customerUid).get().await()
            } else {
                colRef.whereEqualTo("ownerUid", user.uid)
                    .whereEqualTo("customerId", customerId)
                    .get()
                    .await()
            }
            var pulled = 0
            for (doc in querySnap.documents) {
                val slipId = doc.getString("slipId") ?: continue
                val existing = store.getBySlipId(slipId)
                val remoteVersion = (doc.getLong("recordVersion") ?: 1L).toInt()
                val remoteChecksum = doc.getString("checksumSha256") ?: ""
                val rawRemoteStoragePath = doc.getString("storagePath") ?: ""
                val remoteOwnerUid = doc.getString("ownerUid") ?: ""
                val remoteCustomerUid = doc.getString("customerUid")
                val safeRemoteStoragePath = if (isSafeSlipStoragePath(remoteOwnerUid, remoteCustomerUid, rawRemoteStoragePath)) {
                    rawRemoteStoragePath.trimStart('/')
                } else {
                    ""
                }
                val safeRemoteFileName = sanitizePdfFileName(doc.getString("fileName") ?: "$slipId.pdf")
                val localStillFresh = existing != null &&
                    existing.recordVersion >= remoteVersion &&
                    existing.checksumSha256 == remoteChecksum
                val resolvedLocalPath = when {
                    localStillFresh -> existing.localFilePath
                    safeRemoteStoragePath.isNotBlank() && remoteChecksum.isNotBlank() -> null
                    else -> existing?.localFilePath
                }
                val merged = CustomerCloudSlipMetadata(
                    slipId = slipId,
                    dairyId = dairyId,
                    dairyCode = doc.getString("dairyId") ?: safeDairyCode,
                    ownerId = doc.getLong("ownerId") ?: 1L,
                    ownerUid = remoteOwnerUid,
                    customerId = doc.getLong("customerId") ?: customerId,
                    customerCode = doc.getString("customerCode") ?: "",
                    customerName = doc.getString("customerName") ?: "",
                    customerUid = remoteCustomerUid,
                    receiptId = existing?.receiptId,
                    receiptNumber = existing?.receiptNumber ?: slipId,
                    slipType = CloudSlipType.fromCode(doc.getString("slipType")),
                    milkTypeCode = doc.getString("milkType") ?: "BOTH",
                    sessionCode = doc.getString("session") ?: "ALL",
                    collectionDate = doc.getString("collectionDate"),
                    periodStartDate = doc.getString("periodStartDate"),
                    periodEndDate = doc.getString("periodEndDate"),
                    localFilePath = resolvedLocalPath,
                    storagePath = safeRemoteStoragePath,
                    fileName = safeRemoteFileName,
                    checksumSha256 = remoteChecksum,
                    fileSizeBytes = doc.getLong("fileSizeBytes") ?: 0L,
                    recordVersion = remoteVersion,
                    syncStatus = CloudSlipSyncStatus.fromCode(doc.getString("syncStatus")),
                    lastError = null,
                    createdAtMillis = doc.getTimestamp("createdAt")?.toDate()?.time
                        ?: existing?.createdAtMillis
                        ?: System.currentTimeMillis(),
                    updatedAtMillis = doc.getTimestamp("updatedAt")?.toDate()?.time
                        ?: existing?.updatedAtMillis
                        ?: System.currentTimeMillis()
                )
                store.upsert(merged)
                pulled++
            }
            pulled
        }.getOrDefault(0)
    }

    suspend fun downloadSlipPdf(slipId: String): File? = withContext(Dispatchers.IO) {
        val meta = store.getBySlipId(slipId) ?: return@withContext null
        val existingLocal = meta.localFilePath?.let { File(it) }
        if (existingLocal != null && existingLocal.exists() && existingLocal.length() > 0L) {
            return@withContext existingLocal
        }
        val storage = storageOrNull() ?: return@withContext null
        if (meta.storagePath.isBlank()) return@withContext null
        val user = currentFirebaseUser() ?: return@withContext null
        if (user.uid != meta.ownerUid && user.uid != meta.customerUid) {
            return@withContext null
        }
        val normalizedPath = meta.storagePath.trimStart('/')
        if (!isSafeSlipStoragePath(meta.ownerUid, meta.customerUid, normalizedPath)) {
            return@withContext null
        }
        val online = connectivityMonitor?.isCurrentlyOnline() ?: true
        if (!online) return@withContext null

        return@withContext runCatching {
            val bytes = storage.reference
                .child(normalizedPath)
                .getBytes(MAX_SLIP_PDF_BYTES)
                .await()
            if (bytes.isEmpty()) return@runCatching null
            if (!verifyChecksumIfPresent(bytes, meta.checksumSha256)) {
                return@runCatching null
            }
            val file = writePersistentLocalCopy(
                dairyCode = meta.dairyCode,
                customerId = meta.customerId,
                fileName = sanitizePdfFileName(meta.fileName),
                bytes = bytes
            )
            if (file != null) {
                store.upsert(meta.copy(localFilePath = file.absolutePath))
            }
            file
        }.getOrNull()
    }

    private suspend fun attemptUploadInternal(
        meta: CustomerCloudSlipMetadata,
        bytes: ByteArray,
        receipt: ReceiptRecord?
    ): CloudSlipSaveOutcome {
        if (bytes.isEmpty()) {
            val failed = meta.copy(
                syncStatus = CloudSlipSyncStatus.FAILED,
                lastError = "Empty PDF payload"
            )
            store.upsert(failed)
            return CloudSlipSaveOutcome(failed, receipt, uploadedToCloudNow = false)
        }

        val firebaseUser = currentFirebaseUser()
        if (firebaseUser == null) {
            val authNeeded = meta.copy(
                syncStatus = CloudSlipSyncStatus.AUTH_REQUIRED,
                lastError = "Google Sign-In required for Firebase Cloud sync"
            )
            store.upsert(authNeeded)
            return CloudSlipSaveOutcome(authNeeded, receipt, uploadedToCloudNow = false)
        }

        val isOnline = connectivityMonitor?.isCurrentlyOnline() ?: true
        if (!isOnline) {
            val offlineQueued = meta.copy(
                ownerUid = firebaseUser.uid,
                syncStatus = CloudSlipSyncStatus.PENDING_UPLOAD,
                lastError = "Offline; queued for cloud upload"
            )
            store.upsert(offlineQueued)
            runCatching { SyncScheduler.enqueueImmediateSync(context) }
            return CloudSlipSaveOutcome(offlineQueued, receipt, uploadedToCloudNow = false)
        }

        val storage = storageOrNull()
        val firestore = firestoreOrNull()
        if (storage == null || firestore == null) {
            val queued = meta.copy(
                ownerUid = firebaseUser.uid,
                syncStatus = CloudSlipSyncStatus.PENDING_UPLOAD,
                lastError = "Firebase Storage/Firestore unavailable"
            )
            store.upsert(queued)
            return CloudSlipSaveOutcome(queued, receipt, uploadedToCloudNow = false)
        }

        return try {
            val ownerUid = firebaseUser.uid
            val customerKey = meta.customerUid?.takeIf { it.isNotBlank() }
                ?: "dairy_${meta.dairyCode}_cust_${meta.customerId}"
            val storagePath = "customer_slips/$ownerUid/$customerKey/${meta.fileName}"

            val storageMetadata = StorageMetadata.Builder()
                .setContentType("application/pdf")
                .setCustomMetadata("slipId", meta.slipId)
                .setCustomMetadata("customerId", meta.customerId.toString())
                .setCustomMetadata("dairyId", meta.dairyCode)
                .setCustomMetadata("slipType", meta.slipType.name)
                .setCustomMetadata("milkType", meta.milkTypeCode)
                .setCustomMetadata("session", meta.sessionCode)
                .setCustomMetadata("checksumSha256", meta.checksumSha256)
                .build()

            storage.reference
                .child(storagePath)
                .putBytes(bytes, storageMetadata)
                .await()

            val docRef = firestore.collection("dairies")
                .document(meta.dairyCode)
                .collection("customer_slips")
                .document(meta.slipId)

            val existingSnap = runCatching { docRef.get().await() }.getOrNull()
            val payload = mutableMapOf<String, Any?>(
                "slipId" to meta.slipId,
                "dairyId" to meta.dairyCode,
                "ownerId" to meta.ownerId,
                "ownerUid" to ownerUid,
                "customerId" to meta.customerId,
                "customerCode" to meta.customerCode,
                "customerName" to meta.customerName,
                "customerUid" to meta.customerUid,
                "milkType" to meta.milkTypeCode,
                "slipType" to meta.slipType.name,
                "session" to meta.sessionCode,
                "collectionDate" to meta.collectionDate,
                "periodStartDate" to meta.periodStartDate,
                "periodEndDate" to meta.periodEndDate,
                "storagePath" to storagePath,
                "fileName" to meta.fileName,
                "checksumSha256" to meta.checksumSha256,
                "fileSizeBytes" to bytes.size.toLong(),
                "recordVersion" to meta.recordVersion,
                "syncStatus" to "SYNCED",
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingSnap != null && existingSnap.exists()) {
                val createdAtVal = existingSnap.getTimestamp("createdAt")
                payload["createdAt"] = createdAtVal ?: FieldValue.serverTimestamp()
                val existingVersion = (existingSnap.getLong("recordVersion") ?: 1L).toInt()
                if (meta.recordVersion < existingVersion) {
                    payload["recordVersion"] = existingVersion + 1
                }
            } else {
                payload["createdAt"] = FieldValue.serverTimestamp()
            }

            docRef.set(payload).await()

            val synced = meta.copy(
                ownerUid = ownerUid,
                storagePath = storagePath,
                syncStatus = CloudSlipSyncStatus.SYNCED,
                lastError = null,
                updatedAtMillis = System.currentTimeMillis()
            )
            store.upsert(synced)
            CloudSlipSaveOutcome(synced, receipt, uploadedToCloudNow = true)
        } catch (e: Exception) {
            val safeError = SecurityInputValidator.scrubSensitiveError(e.localizedMessage ?: "Cloud upload queued")
            val queued = meta.copy(
                ownerUid = firebaseUser.uid,
                syncStatus = CloudSlipSyncStatus.PENDING_UPLOAD,
                lastError = safeError
            )
            store.upsert(queued)
            runCatching { SyncScheduler.enqueueImmediateSync(context) }
            CloudSlipSaveOutcome(queued, receipt, uploadedToCloudNow = false)
        }
    }

    private fun writePersistentLocalCopy(
        dairyCode: String,
        customerId: Long,
        fileName: String,
        bytes: ByteArray
    ): File? {
        if (bytes.isEmpty()) return null
        return runCatching {
            val dir = File(context.filesDir, "customer_account_slips/${dairyCode}_${customerId}")
            dir.mkdirs()
            val out = File(dir, fileName)
            if (!out.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
                return@runCatching null
            }
            out.writeBytes(bytes)
            out
        }.getOrNull()
    }

    private fun sanitizeId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            .trim('_')
            .take(120)
        return cleaned.ifBlank { "SLIP_${System.currentTimeMillis()}" }
    }

    private fun sanitizePdfFileName(raw: String): String {
        val stem = raw.removeSuffix(".pdf")
            .replace("..", "_")
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .take(140)
            .ifBlank { "slip_${System.currentTimeMillis()}" }
        return "$stem.pdf"
    }

    companion object {
        const val MAX_SLIP_PDF_BYTES = 10L * 1024L * 1024L
        private val SLIP_PATH_REGEX = Regex("^customer_slips/[a-zA-Z0-9_-]+/[a-zA-Z0-9._-]+/[a-zA-Z0-9._-]+\\.pdf$")
        private val SHA256_HEX_REGEX = Regex("^[a-fA-F0-9]{64}$")

        internal fun isSafeSlipStoragePath(
            ownerUid: String,
            customerUid: String?,
            storagePath: String
        ): Boolean {
            if (ownerUid.isBlank() || storagePath.isBlank()) return false
            val normalizedPath = storagePath.trimStart('/')
            if (normalizedPath.contains("..") || normalizedPath.contains('\\') || normalizedPath.contains('\u0000')) {
                return false
            }
            if (!normalizedPath.startsWith("customer_slips/$ownerUid/")) return false
            if (!SLIP_PATH_REGEX.matches(normalizedPath)) return false
            val segments = normalizedPath.split('/')
            if (segments.size != 4) return false
            val customerKey = segments[2]
            if (!customerUid.isNullOrBlank() && customerKey != customerUid) return false
            return true
        }

        internal fun verifyChecksumIfPresent(bytes: ByteArray, expectedSha256Hex: String): Boolean {
            val expected = expectedSha256Hex.trim().lowercase()
            if (expected.isEmpty()) return true
            if (!SHA256_HEX_REGEX.matches(expected)) return false
            val actual = CustomerCloudSlipStore.computeSha256(bytes).lowercase()
            return MessageDigest.isEqual(
                actual.toByteArray(Charsets.US_ASCII),
                expected.toByteArray(Charsets.US_ASCII)
            )
        }
    }
}
