package com.omkar.dairy.data.backup

import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupResult
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedEnvelopeHeader(
    val formatVersion: Int,
    val schemaVersion: Int,
    val backupId: String,
    val createdAtMillis: Long,
    val plaintextSha256: String,
    val plaintextSizeBytes: Long,
    val recordCountSummary: String,
    val backupScope: String = "LEGACY_FULL",
    val ownerId: Long? = null,
    val dairyId: Long? = null
)

data class DecryptedBackupPayload(
    val header: EncryptedEnvelopeHeader,
    val plaintextJson: String
)

/**
 * Pure Kotlin/JVM AES-256-GCM + PBKDF2WithHmacSHA256 + GZIP + SHA-256 backup crypto engine.
 *
 * Key Recovery Design:
 * - Each backup archive embeds a random 16-byte KDF salt (`saltB64`) and 12-byte GCM IV (`ivB64`).
 * - The 256-bit AES key is deterministically derived from the owner's Recovery Passphrase via
 *   PBKDF2WithHmacSHA256 (120,000 iterations; decrypts legacy envelopes using their stored iteration count).
 * - Therefore, even if the app is uninstalled or moved to a brand-new device (destroying local
 *   Android Keystore state), the owner can always decrypt and restore any backup using their
 *   Recovery Passphrase alone.
 */
object BackupEncryptionService {
    const val MAGIC_HEADER = "OMKAR_DAIRY_ENC_BACKUP"
    const val CURRENT_FORMAT_VERSION = 3
    const val CURRENT_DB_SCHEMA_VERSION = 17
    const val MIN_PASSPHRASE_LENGTH = 6
    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val KDF_ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    const val MAX_DECOMPRESSED_BYTES = 100L * 1024L * 1024L // 100 MB safety ceiling against zip bombs

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun encryptBackup(
        plaintextJson: String,
        passphrase: String,
        backupId: String,
        createdAtMillis: Long,
        schemaVersion: Int,
        recordCountSummary: String,
        backupScope: String = "ADMIN_FULL",
        ownerId: Long? = null,
        dairyId: Long? = null
    ): BackupResult<Pair<ByteArray, String>> {
        if (passphrase.length < MIN_PASSPHRASE_LENGTH) {
            return BackupResult.Error(BackupError.PASSPHRASE_TOO_SHORT)
        }
        return runCatching {
            val plaintextBytes = plaintextJson.toByteArray(Charsets.UTF_8)
            val plaintextSha256 = sha256Hex(plaintextBytes)
            val compressedBytes = gzipCompress(plaintextBytes)

            val rng = SecureRandom()
            val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
            val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }

            val keySpec = deriveKey(passphrase, salt, KDF_ITERATIONS)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(
                buildEnvelopeAad(
                    formatVersion = CURRENT_FORMAT_VERSION,
                    schemaVersion = schemaVersion,
                    backupId = backupId,
                    createdAtMillis = createdAtMillis,
                    plaintextSizeBytes = plaintextBytes.size.toLong(),
                    backupScope = backupScope,
                    ownerId = ownerId,
                    dairyId = dairyId
                )
            )
            val cipherBytes = cipher.doFinal(compressedBytes)

            val envelope = JSONObject().apply {
                put("magic", MAGIC_HEADER)
                put("formatVersion", CURRENT_FORMAT_VERSION)
                put("schemaVersion", schemaVersion)
                put("backupId", backupId)
                put("createdAtMillis", createdAtMillis)
                put("recordCountSummary", recordCountSummary)
                put("backupScope", backupScope)
                if (ownerId != null) put("ownerId", ownerId)
                if (dairyId != null) put("dairyId", dairyId)
                put("kdf", KDF_ALGORITHM)
                put("kdfIterations", KDF_ITERATIONS)
                put("saltB64", encodeBase64(salt))
                put("ivB64", encodeBase64(iv))
                put("plaintextSha256", plaintextSha256)
                put("plaintextSizeBytes", plaintextBytes.size.toLong())
                put("cipherTextB64", encodeBase64(cipherBytes))
            }
            val envelopeBytes = envelope.toString().toByteArray(Charsets.UTF_8)
            BackupResult.Success(envelopeBytes to plaintextSha256)
        }.getOrElse { err ->
            BackupResult.Error(BackupError.IO_ERROR, err.message)
        }
    }

    fun inspectEnvelope(rawBytes: ByteArray): BackupResult<EncryptedEnvelopeHeader> {
        val json = parseEnvelopeJson(rawBytes) ?: return BackupResult.Error(BackupError.CORRUPTED_FILE)
        val formatVersion = json.optInt("formatVersion", -1)
        val schemaVersion = json.optInt("schemaVersion", -1)
        val backupId = json.optString("backupId", "")
        val createdAtMillis = json.optLong("createdAtMillis", -1L)
        val sha = json.optString("plaintextSha256", "")
        val plaintextSize = json.optLong("plaintextSizeBytes", -1L)
        val summary = json.optString("recordCountSummary", "")
        val backupScope = json.optString("backupScope", "").ifBlank { "LEGACY_FULL" }
        val ownerId = if (json.has("ownerId") && !json.isNull("ownerId")) json.optLong("ownerId") else null
        val dairyId = if (json.has("dairyId") && !json.isNull("dairyId")) json.optLong("dairyId") else null

        if (formatVersion <= 0 || schemaVersion <= 0 || backupId.isBlank() || createdAtMillis <= 0L || sha.length != 64) {
            return BackupResult.Error(BackupError.CORRUPTED_FILE)
        }
        if (formatVersion > CURRENT_FORMAT_VERSION || schemaVersion > CURRENT_DB_SCHEMA_VERSION) {
            return BackupResult.Error(
                BackupError.UNSUPPORTED_VERSION,
                "format=$formatVersion schema=$schemaVersion"
            )
        }
        return BackupResult.Success(
            EncryptedEnvelopeHeader(
                formatVersion = formatVersion,
                schemaVersion = schemaVersion,
                backupId = backupId,
                createdAtMillis = createdAtMillis,
                plaintextSha256 = sha,
                plaintextSizeBytes = plaintextSize,
                recordCountSummary = summary,
                backupScope = backupScope,
                ownerId = ownerId,
                dairyId = dairyId
            )
        )
    }

    fun decryptAndVerify(rawBytes: ByteArray, passphrase: String): BackupResult<DecryptedBackupPayload> {
        if (passphrase.isBlank()) {
            return BackupResult.Error(BackupError.PASSPHRASE_NOT_SET)
        }
        val json = parseEnvelopeJson(rawBytes) ?: return BackupResult.Error(BackupError.CORRUPTED_FILE)
        val headerResult = inspectEnvelope(rawBytes)
        val header = when (headerResult) {
            is BackupResult.Success -> headerResult.data
            is BackupResult.Error -> return headerResult
        }

        val kdf = json.optString("kdf", "")
        val iterations = json.optInt("kdfIterations", -1)
        val saltB64 = json.optString("saltB64", "")
        val ivB64 = json.optString("ivB64", "")
        val cipherTextB64 = json.optString("cipherTextB64", "")

        if (kdf != KDF_ALGORITHM || iterations !in 10_000..1_000_000 || saltB64.isBlank() || ivB64.isBlank() || cipherTextB64.isBlank()) {
            return BackupResult.Error(BackupError.CORRUPTED_FILE)
        }

        val salt = runCatching { decodeBase64(saltB64) }.getOrNull()
            ?.takeIf { it.size == SALT_BYTES }
            ?: return BackupResult.Error(BackupError.CORRUPTED_FILE)
        val iv = runCatching { decodeBase64(ivB64) }.getOrNull()
            ?.takeIf { it.size == IV_BYTES }
            ?: return BackupResult.Error(BackupError.CORRUPTED_FILE)
        val cipherBytes = runCatching { decodeBase64(cipherTextB64) }.getOrNull()
            ?: return BackupResult.Error(BackupError.CORRUPTED_FILE)

        val compressedPlaintext = try {
            val keySpec = deriveKey(passphrase, salt, iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
            if (header.formatVersion >= 2) {
                cipher.updateAAD(
                    buildEnvelopeAad(
                        formatVersion = header.formatVersion,
                        schemaVersion = header.schemaVersion,
                        backupId = header.backupId,
                        createdAtMillis = header.createdAtMillis,
                        plaintextSizeBytes = header.plaintextSizeBytes,
                        backupScope = header.backupScope,
                        ownerId = header.ownerId,
                        dairyId = header.dairyId
                    )
                )
            }
            cipher.doFinal(cipherBytes)
        } catch (_: AEADBadTagException) {
            return BackupResult.Error(BackupError.WRONG_PASSPHRASE)
        } catch (t: Throwable) {
            return BackupResult.Error(BackupError.CORRUPTED_FILE, t.message)
        }

        val maxAllowedPlaintext = if (header.plaintextSizeBytes in 1..MAX_DECOMPRESSED_BYTES) {
            header.plaintextSizeBytes
        } else {
            MAX_DECOMPRESSED_BYTES
        }
        val plaintextBytes = try {
            gzipDecompress(compressedPlaintext, maxAllowedPlaintext)
        } catch (t: Throwable) {
            return BackupResult.Error(BackupError.CORRUPTED_FILE, t.message)
        }
        if (header.plaintextSizeBytes >= 0L && plaintextBytes.size.toLong() != header.plaintextSizeBytes) {
            return BackupResult.Error(BackupError.CHECKSUM_MISMATCH)
        }

        val actualSha = sha256Hex(plaintextBytes)
        val expectedShaLower = header.plaintextSha256.lowercase()
        if (!MessageDigest.isEqual(
                actualSha.toByteArray(Charsets.US_ASCII),
                expectedShaLower.toByteArray(Charsets.US_ASCII)
            )
        ) {
            return BackupResult.Error(BackupError.CHECKSUM_MISMATCH)
        }

        return BackupResult.Success(
            DecryptedBackupPayload(
                header = header,
                plaintextJson = String(plaintextBytes, Charsets.UTF_8)
            )
        )
    }

    private fun parseEnvelopeJson(rawBytes: ByteArray): JSONObject? {
        if (rawBytes.isEmpty()) return null
        val json = runCatching { JSONObject(String(rawBytes, Charsets.UTF_8)) }.getOrNull() ?: return null
        if (json.optString("magic", "") != MAGIC_HEADER) return null
        return json
    }

    private fun buildEnvelopeAad(
        formatVersion: Int,
        schemaVersion: Int,
        backupId: String,
        createdAtMillis: Long,
        plaintextSizeBytes: Long,
        backupScope: String = "LEGACY_FULL",
        ownerId: Long? = null,
        dairyId: Long? = null
    ): ByteArray {
        val base = "$MAGIC_HEADER|$formatVersion|$schemaVersion|$backupId|$createdAtMillis|$plaintextSizeBytes"
        val aad = if (formatVersion >= 3) {
            "$base|$backupScope|${ownerId ?: ""}|${dairyId ?: ""}"
        } else {
            base
        }
        return aad.toByteArray(Charsets.UTF_8)
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_LENGTH_BITS)
        val bytes = try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            SecretKeySpec(bytes, "AES")
        } finally {
            bytes.fill(0)
        }
    }

    private fun gzipCompress(input: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(input) }
        return bos.toByteArray()
    }

    private fun gzipDecompress(
        compressed: ByteArray,
        maxBytes: Long = MAX_DECOMPRESSED_BYTES
    ): ByteArray {
        val bis = ByteArrayInputStream(compressed)
        return GZIPInputStream(bis).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw SecurityException("Decompressed backup exceeds maximum allowed size")
                }
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }

    private const val BASE64_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    internal fun encodeBase64(data: ByteArray): String {
        val out = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val hasB1 = i + 1 < data.size
            val hasB2 = i + 2 < data.size
            val b1 = if (hasB1) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) data[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(BASE64_ALPHABET[(triple ushr 18) and 0x3F])
            out.append(BASE64_ALPHABET[(triple ushr 12) and 0x3F])
            out.append(if (hasB1) BASE64_ALPHABET[(triple ushr 6) and 0x3F] else '=')
            out.append(if (hasB2) BASE64_ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    internal fun decodeBase64(encoded: String): ByteArray {
        val clean = encoded.trim()
        require(clean.length % 4 == 0) { "Invalid Base64 length" }
        if (clean.isEmpty()) return ByteArray(0)
        val decodeTable = IntArray(128) { -1 }
        for (idx in BASE64_ALPHABET.indices) {
            decodeTable[BASE64_ALPHABET[idx].code] = idx
        }
        val padding = clean.count { it == '=' }
        val outLen = (clean.length / 4) * 3 - padding
        val out = ByteArray(outLen)
        var outIdx = 0
        var i = 0
        while (i < clean.length) {
            val c0 = decodeChar(clean[i], decodeTable)
            val c1 = decodeChar(clean[i + 1], decodeTable)
            val c2 = if (clean[i + 2] == '=') 0 else decodeChar(clean[i + 2], decodeTable)
            val c3 = if (clean[i + 3] == '=') 0 else decodeChar(clean[i + 3], decodeTable)
            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            if (outIdx < outLen) out[outIdx++] = ((triple ushr 16) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = ((triple ushr 8) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = (triple and 0xFF).toByte()
            i += 4
        }
        return out
    }

    private fun decodeChar(ch: Char, table: IntArray): Int {
        val code = ch.code
        require(code in 0..127 && table[code] >= 0) { "Invalid Base64 char" }
        return table[code]
    }
}
