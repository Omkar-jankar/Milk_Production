package com.omkar.dairy.data.backup

import android.content.Context
import android.net.Uri
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Handles encrypted local backup archive storage inside app-private filesDir (`backups/`)
 * as well as Storage Access Framework (SAF) user-chosen export and import URIs without
 * requesting broad storage permissions.
 */
class LocalBackupService(private val context: Context) {

    fun getInternalBackupDir(): File {
        return File(context.filesDir, "backups").apply {
            if (!exists()) mkdirs()
        }
    }

    suspend fun writeInternalBackup(fileName: String, encryptedBytes: ByteArray): BackupResult<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val target = File(getInternalBackupDir(), safeName)
                target.writeBytes(encryptedBytes)
                BackupResult.Success(target)
            }.getOrElse { err ->
                BackupResult.Error(BackupError.IO_ERROR, err.message)
            }
        }

    suspend fun readInternalBackup(pathOrName: String): BackupResult<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(pathOrName).takeIf { it.isAbsolute && it.exists() }
                    ?: File(getInternalBackupDir(), File(pathOrName).name)
                if (!file.exists()) {
                    return@withContext BackupResult.Error(BackupError.IO_ERROR, "Local backup file not found")
                }
                BackupResult.Success(file.readBytes())
            }.getOrElse { err ->
                BackupResult.Error(BackupError.IO_ERROR, err.message)
            }
        }

    suspend fun exportToSafUri(uri: Uri, encryptedBytes: ByteArray): BackupResult<Long> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(encryptedBytes)
                    out.flush()
                } ?: return@withContext BackupResult.Error(BackupError.IO_ERROR, "Could not open output stream")
                BackupResult.Success(encryptedBytes.size.toLong())
            }.getOrElse { err ->
                BackupResult.Error(BackupError.IO_ERROR, err.message)
            }
        }

    suspend fun readFromSafUri(uri: Uri): BackupResult<Pair<String, ByteArray>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    input.readBytes()
                } ?: return@withContext BackupResult.Error(BackupError.IO_ERROR, "Could not read selected file")
                val name = uri.lastPathSegment?.substringAfterLast('/') ?: "local_backup.omkarbak"
                BackupResult.Success(name to bytes)
            }.getOrElse { err ->
                BackupResult.Error(BackupError.IO_ERROR, err.message)
            }
        }
}
