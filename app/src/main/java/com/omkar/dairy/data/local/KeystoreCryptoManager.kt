package com.omkar.dairy.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Manages AES-256-GCM encryption keys inside Android Keystore for protecting
 * sensitive session tokens and recovery passphrases stored in DataStore Preferences.
 *
 * Security guarantees (Phase 15):
 * - NEVER falls back to unencrypted plain Base64 encoding on device or in tests.
 * - Fails closed (`return null`) on corrupted/tampered `"KS:"` or `"SWGCM:"` payloads or decryption errors.
 * - On pure JVM/Robolectric test environments where `"AndroidKeyStore"` provider is unavailable,
 *   uses a dedicated AES-256-GCM cipher (`"SWGCM:"`) backed by an in-process key so tests remain
 *   encrypted without hardware keystore.
 */
class KeystoreCryptoManager {
    private val keyAlias = "omkar_dairy_session_aes_key"
    private val androidKeyStore = "AndroidKeyStore"
    private val transformation = "AES/GCM/NoPadding"

    private fun isAndroidKeyStorePresent(): Boolean {
        return runCatching {
            KeyStore.getInstance(androidKeyStore).apply { load(null) }
            true
        }.getOrDefault(false)
    }

    private fun getOrCreateHardwareKey(): SecretKey {
        val keyStore = KeyStore.getInstance(androidKeyStore).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            androidKeyStore
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encrypt(plainText: String): String {
        if (isAndroidKeyStorePresent()) {
            val key = runCatching { getOrCreateHardwareKey() }
                .getOrElse { throw SecurityException("AndroidKeyStore key unavailable", it) }
            val cipher = Cipher.getInstance(transformation)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val dataB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            return "KS:$ivB64:$dataB64"
        }

        // Pure JVM / Robolectric fallback when AndroidKeyStore provider is genuinely absent:
        // still encrypts with AES-256-GCM (never plain Base64).
        val swKey = getOrCreateSoftwareTestKey(keyAlias)
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(transformation)
        cipher.init(Cipher.ENCRYPT_MODE, swKey, GCMParameterSpec(128, iv))
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        return "SWGCM:$ivB64:$dataB64"
    }

    fun decrypt(encryptedPayload: String): String? {
        if (encryptedPayload.startsWith("KS:")) {
            val parts = encryptedPayload.split(":")
            if (parts.size != 3) return null
            val key = runCatching { getOrCreateHardwareKey() }.getOrNull() ?: return null
            return runCatching {
                val iv = Base64.decode(parts[1], Base64.NO_WRAP)
                val cipherBytes = Base64.decode(parts[2], Base64.NO_WRAP)
                val cipher = Cipher.getInstance(transformation)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
            }.getOrNull()
        }

        if (encryptedPayload.startsWith("SWGCM:") && !isAndroidKeyStorePresent()) {
            val parts = encryptedPayload.split(":")
            if (parts.size != 3) return null
            val swKey = getOrCreateSoftwareTestKey(keyAlias)
            return runCatching {
                val iv = Base64.decode(parts[1], Base64.NO_WRAP)
                val cipherBytes = Base64.decode(parts[2], Base64.NO_WRAP)
                val cipher = Cipher.getInstance(transformation)
                cipher.init(Cipher.DECRYPT_MODE, swKey, GCMParameterSpec(128, iv))
                String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
            }.getOrNull()
        }

        // Fail closed: reject unencrypted Base64 or unknown payload prefixes
        return null
    }

    companion object {
        private val softwareTestKeyMap = HashMap<String, SecretKey>()

        @Synchronized
        private fun getOrCreateSoftwareTestKey(alias: String): SecretKey {
            return softwareTestKeyMap.getOrPut(alias) {
                val seed = MessageDigest.getInstance("SHA-256")
                    .digest("omkar_jvm_test_cipher:$alias:${System.identityHashCode(this)}".toByteArray(Charsets.UTF_8))
                SecretKeySpec(seed, "AES")
            }
        }
    }
}
