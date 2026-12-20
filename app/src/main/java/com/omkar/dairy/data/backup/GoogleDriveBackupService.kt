package com.omkar.dairy.data.backup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupScopeMode
import com.omkar.dairy.domain.model.RemoteBackupItem
import com.omkar.dairy.domain.model.TenantBackupScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

sealed interface DriveAuthResolution {
    data class Authorized(val accessToken: String, val accountEmail: String?) : DriveAuthResolution
    data class NeedsUserConsent(val pendingIntent: PendingIntent) : DriveAuthResolution
    data class Error(val backupError: BackupError, val detail: String? = null) : DriveAuthResolution
}

interface DriveAuthProvider {
    suspend fun authorize(): DriveAuthResolution
    fun extractTokenFromIntent(intent: Intent?): String?
    suspend fun clearLocalToken(accessToken: String?)
}

/**
 * Google Drive REST v3 backup client using modern Identity Services `AuthorizationClient`.
 * Requests only the least-privilege `drive.file` scope (plus `userinfo.email` to display connected account)
 * so the app can access ONLY backup files it creates, never unrelated Drive documents.
 *
 * Tenant isolation:
 * - Every backup is placed in a tenant-scoped Drive folder (`DairySphereBackups_O<ownerId>_D<dairyId>` or
 *   `DairySphereBackups_ADMIN_<adminId>`).
 * - Every backup carries `appProperties`: `omkarBackup`, `tenantScope`, `backupScope`, `ownerId`/`dairyId` (or `adminId`).
 * - `listBackups` enforces BOTH server-side Drive query filtering AND client-side metadata verification.
 *
 * Security:
 * - Access tokens are NEVER logged or included in URL query strings.
 * - `remoteFileId` is strictly validated before constructing download URLs.
 */
class GoogleDriveBackupService(
    private val context: Context,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val authProvider: DriveAuthProvider? = null
) {
    private val driveScopes = listOf(
        Scope(SCOPE_DRIVE_FILE),
        Scope(SCOPE_USER_EMAIL)
    )

    suspend fun authorizeSilentlyOrPrompt(): DriveAuthResolution {
        val rawResolution = if (authProvider != null) {
            authProvider.authorize()
        } else {
            authorizeWithPlayServices()
        }
        return when (rawResolution) {
            is DriveAuthResolution.Authorized -> {
                val email = rawResolution.accountEmail?.takeIf { it.isNotBlank() }
                    ?: fetchAccountEmail(rawResolution.accessToken)
                DriveAuthResolution.Authorized(rawResolution.accessToken, email)
            }
            else -> rawResolution
        }
    }

    private suspend fun authorizeWithPlayServices(): DriveAuthResolution {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val request = AuthorizationRequest.builder()
                    .setRequestedScopes(driveScopes)
                    .build()
                Identity.getAuthorizationClient(context)
                    .authorize(request)
                    .addOnSuccessListener { result ->
                        if (result.hasResolution() && result.pendingIntent != null) {
                            cont.resume(DriveAuthResolution.NeedsUserConsent(result.pendingIntent!!))
                        } else {
                            val token = result.accessToken
                            if (token.isNullOrBlank()) {
                                cont.resume(
                                    DriveAuthResolution.Error(
                                        BackupError.AUTH_REQUIRED,
                                        "No Google Drive access token granted"
                                    )
                                )
                            } else {
                                cont.resume(DriveAuthResolution.Authorized(token, null))
                            }
                        }
                    }
                    .addOnFailureListener { exc ->
                        cont.resume(
                            DriveAuthResolution.Error(
                                BackupError.AUTH_REQUIRED,
                                exc.localizedMessage ?: "Google Drive authorization unavailable"
                            )
                        )
                    }
            }
        }
    }

    fun extractTokenFromConsentResult(intent: Intent?): AuthorizationResult? {
        if (intent == null) return null
        return try {
            Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(intent)
        } catch (_: ApiException) {
            null
        }
    }

    fun extractAccessTokenFromIntent(intent: Intent?): String? {
        if (authProvider != null) return authProvider.extractTokenFromIntent(intent)
        return extractTokenFromConsentResult(intent)?.accessToken
    }

    /**
     * Revokes the OAuth grant via Google's RFC 7009 revocation endpoint and clears Play Services cached token.
     * Never logs the token. Returns true if remote revocation succeeded (or no token was present).
     */
    suspend fun revokeAccess(accessToken: String?): Boolean = withContext(Dispatchers.IO) {
        var remoteRevoked = false
        if (!accessToken.isNullOrBlank()) {
            remoteRevoked = runCatching {
                val formBody = FormBody.Builder()
                    .add("token", accessToken)
                    .build()
                val req = Request.Builder()
                    .url("https://oauth2.googleapis.com/revoke")
                    .post(formBody)
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    resp.isSuccessful || resp.code == 400
                }
            }.getOrDefault(false)
        }

        if (authProvider != null) {
            runCatching { authProvider.clearLocalToken(accessToken) }
        } else if (!accessToken.isNullOrBlank()) {
            runCatching {
                val clearReq = ClearTokenRequest.builder().setToken(accessToken).build()
                Identity.getAuthorizationClient(context).clearToken(clearReq)
            }
        }
        remoteRevoked
    }

    suspend fun fetchAccountEmail(accessToken: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://www.googleapis.com/oauth2/v3/userinfo")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                JSONObject(body).optString("email", "").takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    /**
     * Checks if a backup matching `backupId` or `sha256Checksum` already exists in Google Drive
     * for the exact tenant scope to prevent duplicate uploads during retries.
     */
    suspend fun findExistingBackup(
        accessToken: String,
        tenantScope: TenantBackupScope,
        backupId: String,
        sha256Checksum: String
    ): BackupResult<String?> = withContext(Dispatchers.IO) {
        when (val listRes = listBackups(accessToken, tenantScope)) {
            is BackupResult.Success -> {
                val match = listRes.data.firstOrNull { item ->
                    item.backupId == backupId ||
                        (!item.sha256Checksum.isNullOrBlank() && item.sha256Checksum.equals(sha256Checksum, ignoreCase = true))
                }
                BackupResult.Success(match?.remoteId)
            }
            is BackupResult.Error -> listRes
        }
    }

    suspend fun uploadEncryptedBackup(
        accessToken: String,
        fileName: String,
        backupId: String,
        sha256Checksum: String,
        formatVersion: Int,
        schemaVersion: Int,
        recordCountSummary: String,
        createdAtMillis: Long,
        encryptedBytes: ByteArray,
        tenantScope: TenantBackupScope? = null,
        onProgress: (Float) -> Unit
    ): BackupResult<String> = withContext(Dispatchers.IO) {
        try {
            onProgress(0.05f)
            val folderId = ensureBackupFolder(accessToken, tenantScope)
            onProgress(0.15f)

            val appProps = JSONObject().apply {
                put("omkarBackup", "true")
                put("backupId", backupId)
                put("sha256", sha256Checksum)
                put("formatVersion", formatVersion.toString())
                put("schemaVersion", schemaVersion.toString())
                put("recordCounts", recordCountSummary.take(80))
                put("createdAtMillis", createdAtMillis.toString())
                if (tenantScope != null && tenantScope.isValid()) {
                    put("tenantScope", tenantScope.scopeKey)
                    put("backupScope", tenantScope.mode.name)
                    if (tenantScope.mode == BackupScopeMode.OWNER_TENANT) {
                        put("ownerId", tenantScope.ownerId.toString())
                        put("dairyId", tenantScope.dairyId.toString())
                    } else {
                        put("adminId", tenantScope.adminId.toString())
                    }
                }
            }

            val metadata = JSONObject().apply {
                put("name", fileName)
                put("mimeType", "application/octet-stream")
                if (folderId != null) {
                    put("parents", JSONArray(listOf(folderId)))
                }
                put("appProperties", appProps)
            }

            val streamingMediaBody = object : RequestBody() {
                override fun contentType() = "application/octet-stream".toMediaType()
                override fun contentLength() = encryptedBytes.size.toLong()
                override fun writeTo(sink: BufferedSink) {
                    val total = encryptedBytes.size.coerceAtLeast(1)
                    var offset = 0
                    val chunkSize = 16 * 1024
                    while (offset < encryptedBytes.size) {
                        val count = minOf(chunkSize, encryptedBytes.size - offset)
                        sink.write(encryptedBytes, offset, count)
                        offset += count
                        val fraction = 0.15f + 0.80f * (offset.toFloat() / total.toFloat())
                        onProgress(fraction.coerceIn(0f, 0.95f))
                    }
                }
            }

            val multipartBody = MultipartBody.Builder()
                .setType("multipart/related".toMediaType())
                .addPart(
                    metadata.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                )
                .addPart(streamingMediaBody)
                .build()

            val req = Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,size")
                .header("Authorization", "Bearer $accessToken")
                .post(multipartBody)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                when {
                    resp.code == 401 -> BackupResult.Error(BackupError.AUTH_EXPIRED, "Google Drive session expired")
                    resp.code == 403 -> BackupResult.Error(
                        BackupError.CLOUD_NOT_CONFIGURED,
                        "Google Drive API access denied or API not enabled in Cloud Console"
                    )
                    !resp.isSuccessful -> BackupResult.Error(
                        BackupError.IO_ERROR,
                        "Drive upload failed (HTTP ${resp.code})"
                    )
                    else -> {
                        val json = JSONObject(resp.body?.string().orEmpty())
                        val remoteId = json.optString("id", "")
                        if (!REMOTE_ID_REGEX.matches(remoteId)) {
                            BackupResult.Error(BackupError.IO_ERROR, "Drive returned invalid file ID")
                        } else {
                            onProgress(1f)
                            BackupResult.Success(remoteId)
                        }
                    }
                }
            }
        } catch (io: IOException) {
            BackupResult.Error(BackupError.NETWORK_UNAVAILABLE, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(io.localizedMessage))
        } catch (t: Throwable) {
            BackupResult.Error(BackupError.IO_ERROR, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage))
        }
    }

    suspend fun listBackups(
        accessToken: String,
        tenantScope: TenantBackupScope? = null
    ): BackupResult<List<RemoteBackupItem>> =
        withContext(Dispatchers.IO) {
            try {
                val queryBuilder = StringBuilder(
                    "trashed = false and appProperties has { key='omkarBackup' and value='true' }"
                )
                if (tenantScope != null && tenantScope.isValid()) {
                    val safeScope = sanitizeQueryValue(tenantScope.scopeKey)
                    queryBuilder.append(" and appProperties has { key='tenantScope' and value='")
                    queryBuilder.append(safeScope)
                    queryBuilder.append("' }")
                }

                val url = HttpUrl.Builder()
                    .scheme("https")
                    .host("www.googleapis.com")
                    .addPathSegments("drive/v3/files")
                    .addQueryParameter("q", queryBuilder.toString())
                    .addQueryParameter("fields", "files(id,name,size,createdTime,appProperties)")
                    .addQueryParameter("orderBy", "createdTime desc")
                    .addQueryParameter("pageSize", "50")
                    .build()

                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $accessToken")
                    .get()
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    when {
                        resp.code == 401 -> BackupResult.Error(BackupError.AUTH_EXPIRED, "Drive session expired")
                        resp.code == 403 -> BackupResult.Error(
                            BackupError.CLOUD_NOT_CONFIGURED,
                            "Enable Google Drive API & OAuth consent in Google Cloud Console"
                        )
                        !resp.isSuccessful -> BackupResult.Error(
                            BackupError.IO_ERROR,
                            "Drive list failed (HTTP ${resp.code})"
                        )
                        else -> {
                            val json = JSONObject(resp.body?.string().orEmpty())
                            val arr = json.optJSONArray("files")
                            val list = mutableListOf<RemoteBackupItem>()
                            if (arr != null) {
                                for (i in 0 until arr.length()) {
                                    val obj = arr.optJSONObject(i) ?: continue
                                    val id = obj.optString("id", "")
                                    if (!REMOTE_ID_REGEX.matches(id)) continue
                                    val name = obj.optString("name", "")
                                    val size = obj.optString("size", "0").toLongOrNull() ?: 0L
                                    val props = obj.optJSONObject("appProperties")
                                    val itemTenantScope = props?.optString("tenantScope", null)?.takeIf { it.isNotBlank() }
                                    val itemBackupScope = props?.optString("backupScope", null)?.takeIf { it.isNotBlank() }
                                    val itemOwnerId = props?.optString("ownerId", "")?.toLongOrNull()
                                    val itemDairyId = props?.optString("dairyId", "")?.toLongOrNull()
                                    val itemAdminId = props?.optString("adminId", "")?.toLongOrNull()

                                    // Defense-in-depth client-side tenant verification
                                    if (tenantScope != null && tenantScope.isValid()) {
                                        if (itemTenantScope != tenantScope.scopeKey || itemBackupScope != tenantScope.mode.name) {
                                            continue
                                        }
                                        if (tenantScope.mode == BackupScopeMode.OWNER_TENANT &&
                                            (itemOwnerId != tenantScope.ownerId || itemDairyId != tenantScope.dairyId)
                                        ) {
                                            continue
                                        }
                                        if (tenantScope.mode == BackupScopeMode.ADMIN_FULL &&
                                            itemAdminId != tenantScope.adminId
                                        ) {
                                            continue
                                        }
                                    }

                                    val backupId = props?.optString("backupId", id) ?: id
                                    val createdMillis = props?.optString("createdAtMillis", "")?.toLongOrNull()
                                        ?: parseIsoTime(obj.optString("createdTime", ""))
                                    list.add(
                                        RemoteBackupItem(
                                            remoteId = id,
                                            backupId = backupId,
                                            location = BackupLocation.GOOGLE_DRIVE,
                                            fileName = name,
                                            fileSizeBytes = size,
                                            createdAtMillis = createdMillis,
                                            sha256Checksum = props?.optString("sha256", null),
                                            formatVersion = props?.optString("formatVersion", "")?.toIntOrNull(),
                                            schemaVersion = props?.optString("schemaVersion", "")?.toIntOrNull(),
                                            recordCountSummary = props?.optString("recordCounts", null),
                                            backupScope = itemBackupScope,
                                            ownerId = itemOwnerId,
                                            dairyId = itemDairyId,
                                            tenantScope = itemTenantScope
                                        )
                                    )
                                }
                            }
                            BackupResult.Success(list)
                        }
                    }
                }
            } catch (io: IOException) {
                BackupResult.Error(BackupError.NETWORK_UNAVAILABLE, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(io.localizedMessage))
            } catch (t: Throwable) {
                BackupResult.Error(BackupError.IO_ERROR, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage))
            }
        }

    suspend fun downloadBackup(
        accessToken: String,
        remoteFileId: String,
        onProgress: (Float) -> Unit
    ): BackupResult<ByteArray> = withContext(Dispatchers.IO) {
        if (!REMOTE_ID_REGEX.matches(remoteFileId)) {
            return@withContext BackupResult.Error(BackupError.ACCESS_DENIED, "Invalid Google Drive file ID")
        }
        try {
            onProgress(0.15f)
            val url = HttpUrl.Builder()
                .scheme("https")
                .host("www.googleapis.com")
                .addPathSegments("drive/v3/files")
                .addPathSegment(remoteFileId)
                .addQueryParameter("alt", "media")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                when {
                    resp.code == 401 -> BackupResult.Error(BackupError.AUTH_EXPIRED, "Drive session expired")
                    resp.code == 403 -> BackupResult.Error(
                        BackupError.CLOUD_NOT_CONFIGURED,
                        "Google Drive API access denied or API not enabled in Cloud Console"
                    )
                    !resp.isSuccessful -> BackupResult.Error(
                        BackupError.IO_ERROR,
                        "Drive download failed (HTTP ${resp.code})"
                    )
                    else -> {
                        val headerLen = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        if (headerLen > MAX_DOWNLOAD_BYTES) {
                            return@use BackupResult.Error(BackupError.IO_ERROR, "Drive backup exceeds 50 MB limit")
                        }
                        val body = resp.body
                            ?: return@use BackupResult.Error(BackupError.CORRUPTED_FILE, "Empty Drive file")
                        if (body.contentLength() > MAX_DOWNLOAD_BYTES) {
                            return@use BackupResult.Error(BackupError.IO_ERROR, "Drive backup exceeds 50 MB limit")
                        }
                        val out = java.io.ByteArrayOutputStream()
                        body.byteStream().use { input ->
                            val buf = ByteArray(16 * 1024)
                            var totalRead = 0L
                            while (true) {
                                val read = input.read(buf)
                                if (read < 0) break
                                totalRead += read
                                if (totalRead > MAX_DOWNLOAD_BYTES) {
                                    return@use BackupResult.Error(BackupError.IO_ERROR, "Drive backup exceeds 50 MB limit")
                                }
                                out.write(buf, 0, read)
                            }
                        }
                        val bytes = out.toByteArray()
                        if (bytes.isEmpty()) {
                            return@use BackupResult.Error(BackupError.CORRUPTED_FILE, "Empty Drive file")
                        }
                        onProgress(1f)
                        BackupResult.Success(bytes)
                    }
                }
            }
        } catch (io: IOException) {
            BackupResult.Error(BackupError.NETWORK_UNAVAILABLE, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(io.localizedMessage))
        } catch (t: Throwable) {
            BackupResult.Error(BackupError.IO_ERROR, com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage))
        }
    }

    private fun ensureBackupFolder(accessToken: String, tenantScope: TenantBackupScope?): String? {
        return runCatching {
            val folderName = tenantScope?.takeIf { it.isValid() }?.folderName ?: LEGACY_BACKUP_FOLDER_NAME
            val queryBuilder = StringBuilder(
                "mimeType = 'application/vnd.google-apps.folder' and trashed = false and appProperties has { key='omkarFolder' and value='true' }"
            )
            if (tenantScope != null && tenantScope.isValid()) {
                val safeScope = sanitizeQueryValue(tenantScope.scopeKey)
                queryBuilder.append(" and appProperties has { key='tenantScope' and value='")
                queryBuilder.append(safeScope)
                queryBuilder.append("' }")
            }
            val findUrl = HttpUrl.Builder()
                .scheme("https")
                .host("www.googleapis.com")
                .addPathSegments("drive/v3/files")
                .addQueryParameter("q", queryBuilder.toString())
                .addQueryParameter("fields", "files(id)")
                .addQueryParameter("pageSize", "1")
                .build()
            val findReq = Request.Builder()
                .url(findUrl)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(findReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val files = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files")
                    if (files != null && files.length() > 0) {
                        val existingId = files.optJSONObject(0)?.optString("id", "")
                        if (!existingId.isNullOrBlank() && REMOTE_ID_REGEX.matches(existingId)) return existingId
                    }
                }
            }

            val folderProps = JSONObject().apply {
                put("omkarFolder", "true")
                if (tenantScope != null && tenantScope.isValid()) {
                    put("tenantScope", tenantScope.scopeKey)
                    put("backupScope", tenantScope.mode.name)
                    if (tenantScope.mode == BackupScopeMode.OWNER_TENANT) {
                        put("ownerId", tenantScope.ownerId.toString())
                        put("dairyId", tenantScope.dairyId.toString())
                    } else {
                        put("adminId", tenantScope.adminId.toString())
                    }
                }
            }
            val folderMeta = JSONObject().apply {
                put("name", folderName)
                put("mimeType", "application/vnd.google-apps.folder")
                put("appProperties", folderProps)
            }
            val createReq = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files?fields=id")
                .header("Authorization", "Bearer $accessToken")
                .post(folderMeta.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(createReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    JSONObject(resp.body?.string().orEmpty()).optString("id", "")
                        .takeIf { it.isNotBlank() && REMOTE_ID_REGEX.matches(it) }
                } else null
            }
        }.getOrNull()
    }

    private fun sanitizeQueryValue(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_-]"), "")

    private fun parseIsoTime(iso: String): Long {
        if (iso.isBlank()) return System.currentTimeMillis()
        return runCatching {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            sdf.parse(iso)?.time ?: System.currentTimeMillis()
        }.getOrElse { System.currentTimeMillis() }
    }

    companion object {
        const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
        const val SCOPE_USER_EMAIL = "https://www.googleapis.com/auth/userinfo.email"
        private const val LEGACY_BACKUP_FOLDER_NAME = "OmkarDairyBackups"
        private const val MAX_DOWNLOAD_BYTES = 50L * 1024L * 1024L
        private val REMOTE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{3,200}$")

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
