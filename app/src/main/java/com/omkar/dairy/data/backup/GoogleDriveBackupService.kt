package com.omkar.dairy.data.backup

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.RemoteBackupItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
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

/**
 * Google Drive REST v3 backup client using modern Identity Services `AuthorizationClient`.
 * Requests only the least-privilege `drive.file` scope (plus `userinfo.email` to display connected account)
 * so the app can access ONLY backup files it creates, never unrelated Drive documents.
 *
 * Security: Access tokens are strictly held transiently in memory and NEVER logged or saved to Room/DataStore.
 */
class GoogleDriveBackupService(
    private val context: Context
) {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val driveScopes = listOf(
        Scope(SCOPE_DRIVE_FILE),
        Scope(SCOPE_USER_EMAIL)
    )

    suspend fun authorizeSilentlyOrPrompt(): DriveAuthResolution {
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
        onProgress: (Float) -> Unit
    ): BackupResult<String> = withContext(Dispatchers.IO) {
        try {
            onProgress(0.05f)
            val folderId = ensureBackupFolder(accessToken)
            onProgress(0.15f)

            val metadata = JSONObject().apply {
                put("name", fileName)
                put("mimeType", "application/octet-stream")
                if (folderId != null) {
                    put("parents", org.json.JSONArray(listOf(folderId)))
                }
                put("appProperties", JSONObject().apply {
                    put("omkarBackup", "true")
                    put("backupId", backupId)
                    put("sha256", sha256Checksum)
                    put("formatVersion", formatVersion.toString())
                    put("schemaVersion", schemaVersion.toString())
                    put("recordCounts", recordCountSummary.take(110))
                    put("createdAtMillis", createdAtMillis.toString())
                })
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
                        if (remoteId.isBlank()) {
                            BackupResult.Error(BackupError.IO_ERROR, "Drive returned empty file ID")
                        } else {
                            onProgress(1f)
                            BackupResult.Success(remoteId)
                        }
                    }
                }
            }
        } catch (io: IOException) {
            BackupResult.Error(BackupError.NETWORK_UNAVAILABLE, io.localizedMessage)
        } catch (t: Throwable) {
            BackupResult.Error(BackupError.IO_ERROR, t.localizedMessage)
        }
    }

    suspend fun listBackups(accessToken: String): BackupResult<List<RemoteBackupItem>> =
        withContext(Dispatchers.IO) {
            try {
                val query = "trashed = false and appProperties has { key='omkarBackup' and value='true' }"
                val url = okhttp3.HttpUrl.Builder()
                    .scheme("https")
                    .host("www.googleapis.com")
                    .addPathSegments("drive/v3/files")
                    .addQueryParameter("q", query)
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
                                    val name = obj.optString("name", "")
                                    val size = obj.optString("size", "0").toLongOrNull() ?: 0L
                                    val props = obj.optJSONObject("appProperties")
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
                                            recordCountSummary = props?.optString("recordCounts", null)
                                        )
                                    )
                                }
                            }
                            BackupResult.Success(list)
                        }
                    }
                }
            } catch (io: IOException) {
                BackupResult.Error(BackupError.NETWORK_UNAVAILABLE, io.localizedMessage)
            } catch (t: Throwable) {
                BackupResult.Error(BackupError.IO_ERROR, t.localizedMessage)
            }
        }

    suspend fun downloadBackup(
        accessToken: String,
        remoteFileId: String,
        onProgress: (Float) -> Unit
    ): BackupResult<ByteArray> = withContext(Dispatchers.IO) {
        try {
            onProgress(0.15f)
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$remoteFileId?alt=media")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                when {
                    resp.code == 401 -> BackupResult.Error(BackupError.AUTH_EXPIRED, "Drive session expired")
                    !resp.isSuccessful -> BackupResult.Error(
                        BackupError.IO_ERROR,
                        "Drive download failed (HTTP ${resp.code})"
                    )
                    else -> {
                        val bytes = resp.body?.bytes()
                            ?: return@use BackupResult.Error(BackupError.CORRUPTED_FILE, "Empty Drive file")
                        onProgress(1f)
                        BackupResult.Success(bytes)
                    }
                }
            }
        } catch (io: IOException) {
            BackupResult.Error(BackupError.NETWORK_UNAVAILABLE, io.localizedMessage)
        } catch (t: Throwable) {
            BackupResult.Error(BackupError.IO_ERROR, t.localizedMessage)
        }
    }

    private fun ensureBackupFolder(accessToken: String): String? {
        return runCatching {
            val query = "mimeType = 'application/vnd.google-apps.folder' and trashed = false and appProperties has { key='omkarFolder' and value='true' }"
            val findUrl = okhttp3.HttpUrl.Builder()
                .scheme("https")
                .host("www.googleapis.com")
                .addPathSegments("drive/v3/files")
                .addQueryParameter("q", query)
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
                        if (!existingId.isNullOrBlank()) return existingId
                    }
                }
            }

            val folderMeta = JSONObject().apply {
                put("name", BACKUP_FOLDER_NAME)
                put("mimeType", "application/vnd.google-apps.folder")
                put("appProperties", JSONObject().apply {
                    put("omkarFolder", "true")
                })
            }
            val createReq = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files?fields=id")
                .header("Authorization", "Bearer $accessToken")
                .post(folderMeta.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(createReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    JSONObject(resp.body?.string().orEmpty()).optString("id", "").takeIf { it.isNotBlank() }
                } else null
            }
        }.getOrNull()
    }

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
        private const val BACKUP_FOLDER_NAME = "OmkarDairyBackups"
    }
}
