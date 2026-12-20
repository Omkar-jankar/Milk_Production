package com.omkar.dairy.data.local

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Cryptographic password and recovery-key hashing utility using PBKDF2-HMAC-SHA256
 * with per-secret random salts and constant-time verification.
 */
object PasswordHasher {
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16
    private const val RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    fun hashSecret(secret: String): String {
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        val derived = pbkdf2(secret.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        val hashB64 = Base64.encodeToString(derived, Base64.NO_WRAP)
        derived.fill(0)
        return "$ITERATIONS:$saltB64:$hashB64"
    }

    fun verifySecret(secret: String, storedHash: String): Boolean {
        val parts = storedHash.split(":")
        if (parts.size != 3) return false
        val iterations = parts[0].toIntOrNull() ?: return false
        if (iterations !in 10_000..1_000_000) return false
        val salt = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull() ?: return false
        val expected = runCatching { Base64.decode(parts[2], Base64.NO_WRAP) }.getOrNull() ?: return false
        if (salt.size < 8 || expected.size !in 16..64) return false
        val actual = pbkdf2(secret.toCharArray(), salt, iterations, expected.size * 8)
        val matches = MessageDigest.isEqual(actual, expected)
        actual.fill(0)
        return matches
    }

    fun generateRecoveryKey(): String {
        val chars = CharArray(16) {
            RECOVERY_ALPHABET[secureRandom.nextInt(RECOVERY_ALPHABET.length)]
        }
        val raw = String(chars)
        return "${raw.substring(0, 4)}-${raw.substring(4, 8)}-${raw.substring(8, 12)}-${raw.substring(12, 16)}"
    }

    fun normalizeRecoveryKey(input: String): String {
        return input.trim().uppercase().replace("-", "").replace(" ", "")
    }

    fun hashRecoveryKey(recoveryKey: String): String {
        return hashSecret(normalizeRecoveryKey(recoveryKey))
    }

    fun verifyRecoveryKey(inputKey: String, storedHash: String): Boolean {
        val normalized = normalizeRecoveryKey(inputKey)
        if (normalized.length != 16) return false
        return verifySecret(normalized, storedHash)
    }

    fun generateNumericOtp(digits: Int = 6): String {
        val sb = StringBuilder(digits)
        repeat(digits) {
            sb.append(secureRandom.nextInt(10))
        }
        return sb.toString()
    }

    private fun pbkdf2(
        chars: CharArray,
        salt: ByteArray,
        iterations: Int,
        keyLengthBits: Int
    ): ByteArray {
        val spec = PBEKeySpec(chars, salt, iterations, keyLengthBits)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
