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
 * with optional tenant-scoped subdirectories and canonical path confinement,
 * as well as Storage Access Framework (SAF) user-chosen export and import URIs without
 * requesting broad storage permissions.
 */
class LocalBackupService(private val context: Context) {

    fun getInternalBackupDir(scopeDirName: String? = null): File {
        val baseDir = File(context.filesDir, "backups").apply {
            if (!exists()) mkdirs()
        }
        if (scopeDirName.isNullOrBlank()) return baseDir
        val safeScope = scopeDirName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val scopedDir = File(baseDir, safeScope)
        val baseCanonical = baseDir.canonicalPath
        val scopedCanonical = scopedDir.canonicalPath
        if (!scopedCanonical.startsWith(baseCanonical + File.separator)) {
            throw SecurityException("Invalid backup scope directory")
        }
        if (!scopedDir.exists()) scopedDir.mkdirs()
        return scopedDir
    }

    suspend fun writeInternalBackup(
        fileName: String,
        encryptedBytes: ByteArray,
        scopeDirName: String? = null
    ): BackupResult<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                if (safeName.isBlank() || safeName.contains("..")) {
                    return@withContext BackupResult.Error(BackupError.ACCESS_DENIED, "Invalid backup file name")
                }
                val dir = getInternalBackupDir(scopeDirName)
                val target = File(dir, safeName)
                val dirCanonical = dir.canonicalPath
                if (!target.canonicalPath.startsWith(dirCanonical + File.separator)) {
                    return@withContext BackupResult.Error(BackupError.ACCESS_DENIED, "Invalid backup file path")
                }
                target.writeBytes(encryptedBytes)
                BackupResult.Success(target)
            }.getOrElse { err ->
                BackupResult.Error(BackupError.IO_ERROR, err.message)
            }
        }

    suspend fun readInternalBackup(
        pathOrName: String,
        scopeDirName: String? = null
    ): BackupResult<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                val allowedBase = getInternalBackupDir(scopeDirName)
                val allowedCanonical = allowedBase.canonicalPath
                val candidate = File(pathOrName).takeIf { it.isAbsolute }
                    ?: File(allowedBase, File(pathOrName).name)
                val candidateCanonical = candidate.canonicalPath
                if (!candidateCanonical.startsWith(allowedCanonical + File.separator)) {
                    return@withContext BackupResult.Error(
                        BackupError.ACCESS_DENIED,
                        "Backup file is outside the authorized backup directory"
                    )
                }
                if (!candidate.exists()) {
                    return@withContext BackupResult.Error(BackupError.IO_ERROR, "Local backup file not found")
                }
                BackupResult.Success(candidate.readBytes())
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
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        total += read
                        if (total > MAX_LOCAL_BACKUP_BYTES) {
                            return@withContext BackupResult.Error(
                                BackupError.IO_ERROR,
                                "Backup file exceeds 50 MB size limit"
                            )
                        }
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                } ?: return@withContext BackupResult.Error(BackupError.IO_ERROR, "Could not read selected file")
                val name = uri.lastPathSegment?.substringAfterLast('/') ?: "local_backup.omkarbak"
                BackupResult.Success(name to bytes)
            }.getOrElse { err ->
                BackupResult.Error(BackupError.IO_ERROR, err.message)
            }
        }

    companion object {
        const val MAX_LOCAL_BACKUP_BYTES = 50L * 1024L * 1024L
    }
}
