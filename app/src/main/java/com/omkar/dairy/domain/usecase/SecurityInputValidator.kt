package com.omkar.dairy.domain.usecase

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

enum class AttachmentKind {
    IMAGE_JPEG,
    IMAGE_PNG,
    IMAGE_WEBP,
    DOCUMENT_PDF
}

sealed interface AttachmentValidationResult {
    data class Valid(
        val detectedKind: AttachmentKind,
        val safeExtension: String,
        val byteSize: Long,
        val bytes: ByteArray
    ) : AttachmentValidationResult

    data class Invalid(val reason: String) : AttachmentValidationResult
}

/**
 * Phase 15 Security Input & Attachment Validator.
 * - Enforces URI scheme allowlists, path traversal prevention, MIME + extension + magic-byte checks,
 *   and strict file size limits for Dairy logos & expense/income receipt attachments.
 * - Scrubs credentials, bearer tokens, mobile numbers, emails, and query tokens from diagnostic logs.
 */
object SecurityInputValidator {

    const val MAX_LOGO_SIZE_BYTES = 5L * 1024L * 1024L // 5 MB
    const val MAX_RECEIPT_SIZE_BYTES = 10L * 1024L * 1024L // 10 MB

    private val ALLOWED_LOGO_KINDS = setOf(
        AttachmentKind.IMAGE_JPEG,
        AttachmentKind.IMAGE_PNG,
        AttachmentKind.IMAGE_WEBP
    )

    private val ALLOWED_RECEIPT_KINDS = setOf(
        AttachmentKind.IMAGE_JPEG,
        AttachmentKind.IMAGE_PNG,
        AttachmentKind.IMAGE_WEBP,
        AttachmentKind.DOCUMENT_PDF
    )

    private fun containsTraversalOrNull(raw: String): Boolean {
        val decoded = runCatching {
            java.net.URLDecoder.decode(raw, "UTF-8")
        }.getOrDefault(raw)
        val lowerRaw = raw.lowercase(Locale.US)
        val lowerDecoded = decoded.lowercase(Locale.US)
        return lowerRaw.contains("..") ||
            lowerRaw.contains('\u0000') ||
            lowerRaw.contains('\\') ||
            lowerRaw.contains("%2e%2e") ||
            lowerRaw.contains("%00") ||
            lowerRaw.contains("%5c") ||
            lowerDecoded.contains("..") ||
            lowerDecoded.contains('\u0000') ||
            lowerDecoded.contains('\\')
    }

    fun sanitizeAttachmentPathOrUri(rawUri: String?): String? {
        val cleaned = rawUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (containsTraversalOrNull(cleaned)) return null
        val lower = cleaned.lowercase(Locale.US)
        if (lower.startsWith("http://") || lower.startsWith("javascript:") || lower.startsWith("data:")) {
            return null
        }
        val parsed = runCatching { Uri.parse(cleaned) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase(Locale.US)
        val allowed = scheme == null || scheme == "content" || scheme == "file"
        if (!allowed) return null
        if (scheme == null) {
            val file = File(cleaned)
            val ext = file.extension.lowercase(Locale.US)
            if (ext.isNotBlank() && ext !in setOf("jpg", "jpeg", "png", "webp", "pdf")) {
                return null
            }
        }
        return cleaned.take(512)
    }

    fun validateLogoUri(context: Context, uri: Uri): AttachmentValidationResult {
        return validateUri(
            context = context,
            uri = uri,
            allowedKinds = ALLOWED_LOGO_KINDS,
            maxBytes = MAX_LOGO_SIZE_BYTES
        )
    }

    fun validateReceiptUri(context: Context, uri: Uri): AttachmentValidationResult {
        return validateUri(
            context = context,
            uri = uri,
            allowedKinds = ALLOWED_RECEIPT_KINDS,
            maxBytes = MAX_RECEIPT_SIZE_BYTES
        )
    }

    fun validateUri(
        context: Context,
        uri: Uri,
        allowedKinds: Set<AttachmentKind>,
        maxBytes: Long
    ): AttachmentValidationResult {
        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme !in setOf("content", "file")) {
            return AttachmentValidationResult.Invalid("Unsupported attachment URI scheme")
        }
        val rawStr = uri.toString()
        if (containsTraversalOrNull(rawStr)) {
            return AttachmentValidationResult.Invalid("Unsafe path segment in attachment URI")
        }

        val mime = runCatching { context.contentResolver.getType(uri)?.lowercase(Locale.US) }.getOrNull()
        val displayName = resolveDisplayName(context, uri)
        val ext = displayName?.substringAfterLast('.', "")?.lowercase(Locale.US).orEmpty()

        if (!isMimeAndExtensionCompatible(mime, ext, allowedKinds)) {
            return AttachmentValidationResult.Invalid("Attachment type not permitted")
        }

        val reportedSize = resolveReportedSize(context, uri)
        if (reportedSize != null && reportedSize > maxBytes) {
            return AttachmentValidationResult.Invalid("Attachment exceeds maximum allowed size")
        }

        val bytes = readBoundedBytes(context, uri, maxBytes)
            ?: return AttachmentValidationResult.Invalid("Attachment unreadable or exceeds size limit")
        if (bytes.isEmpty()) {
            return AttachmentValidationResult.Invalid("Attachment file is empty")
        }

        val detected = detectMagicKind(bytes)
            ?: return AttachmentValidationResult.Invalid("Invalid or unsupported file signature")
        if (detected !in allowedKinds) {
            return AttachmentValidationResult.Invalid("File content does not match allowed format")
        }

        val safeExt = when (detected) {
            AttachmentKind.IMAGE_JPEG -> "jpg"
            AttachmentKind.IMAGE_PNG -> "png"
            AttachmentKind.IMAGE_WEBP -> "webp"
            AttachmentKind.DOCUMENT_PDF -> "pdf"
        }

        return AttachmentValidationResult.Valid(
            detectedKind = detected,
            safeExtension = safeExt,
            byteSize = bytes.size.toLong(),
            bytes = bytes
        )
    }

    fun detectMagicKind(bytes: ByteArray): AttachmentKind? {
        if (bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
        ) {
            return AttachmentKind.IMAGE_JPEG
        }
        if (bytes.size >= 8 &&
            (bytes[0].toInt() and 0xFF) == 0x89 &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'N'.code.toByte() &&
            bytes[3] == 'G'.code.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
        ) {
            return AttachmentKind.IMAGE_PNG
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return AttachmentKind.IMAGE_WEBP
        }
        if (bytes.size >= 5 &&
            bytes[0] == '%'.code.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[4] == '-'.code.toByte()
        ) {
            return AttachmentKind.DOCUMENT_PDF
        }
        return null
    }

    private fun isMimeAndExtensionCompatible(
        mime: String?,
        ext: String,
        allowedKinds: Set<AttachmentKind>
    ): Boolean {
        if (!mime.isNullOrBlank()) {
            val kindFromMime = when (mime) {
                "image/jpeg", "image/jpg" -> AttachmentKind.IMAGE_JPEG
                "image/png" -> AttachmentKind.IMAGE_PNG
                "image/webp" -> AttachmentKind.IMAGE_WEBP
                "application/pdf" -> AttachmentKind.DOCUMENT_PDF
                else -> null
            }
            if (kindFromMime == null || kindFromMime !in allowedKinds) return false
        }
        if (ext.isNotBlank()) {
            val kindFromExt = when (ext) {
                "jpg", "jpeg" -> AttachmentKind.IMAGE_JPEG
                "png" -> AttachmentKind.IMAGE_PNG
                "webp" -> AttachmentKind.IMAGE_WEBP
                "pdf" -> AttachmentKind.DOCUMENT_PDF
                else -> null
            }
            if (kindFromExt == null || kindFromExt !in allowedKinds) return false
        }
        return true
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.lastPathSegment
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull() ?: uri.lastPathSegment
    }

    private fun resolveReportedSize(context: Context, uri: Uri): Long? {
        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            val f = File(path)
            return if (f.exists()) f.length() else null
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
                }
        }.getOrNull()
    }

    private fun readBoundedBytes(context: Context, uri: Uri, maxBytes: Long): ByteArray? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(8192)
                val out = ByteArrayOutputStream()
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) return@use null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        }.getOrNull()
    }

    fun scrubSensitiveError(raw: String?, maxLen: Int = 320): String {
        if (raw.isNullOrBlank()) return "Operation failed"
        var clean = raw.trim()
        clean = clean.replace(Regex("(?i)(bearer\\s+)[a-zA-Z0-9._~+/=-]+"), "$1[REDACTED]")
        clean = clean.replace(Regex("\\beyJ[a-zA-Z0-9_-]+\\.[a-zA-Z0-9_-]+\\.[a-zA-Z0-9_-]+\\b"), "[JWT_REDACTED]")
        clean = clean.replace(
            Regex("(?i)([?&](?:token|key|api_key|apikey|secret|code|otp|password|passphrase|pin|auth)=)[^&\\s]+"),
            "$1[REDACTED]"
        )
        clean = clean.replace(
            Regex("(?i)(\"(?:password|passwordHash|passphrase|otp|otpCode|otpHash|pin|token|accessToken|idToken|refreshToken|apiKey|authorization|secret|recoveryKey|recoveryKeyHash)\"\\s*:\\s*\")[^\"]*\""),
            "$1[REDACTED]\""
        )
        clean = clean.replace(Regex("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}"), "[EMAIL_REDACTED]")
        clean = clean.replace(Regex("\\b(?:\\+?91[- ]?)?[6-9]\\d{9}\\b"), "[PHONE_REDACTED]")
        return clean.take(maxLen)
    }
}
