package com.omkar.dairy.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.rememberedCredentialsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dairysphere_remembered_credentials"
)

/**
 * Decrypted login credentials restored strictly in memory for pre-filling the login form.
 * Overrides [toString] so accidental logging never exposes raw credentials.
 */
data class RememberedCredentials(
    val userId: String,
    val password: String
) {
    override fun toString(): String = "RememberedCredentials(userId=***, password=***)"
}

/**
 * Device-local, Android Keystore AES-256-GCM encrypted store for the
 * "Remember User ID & Password" Login Screen checkbox.
 *
 * Security guarantees:
 * - Isolated DataStore file (`dairysphere_remembered_credentials.preferences_pb`), never placed
 *   in Room, SharedPreferences, Firebase, or cloud backup snapshots.
 * - Both User ID and Password are encrypted using [KeystoreCryptoManager] (AES-256-GCM).
 * - Fails closed on tampered/corrupted payloads or keystore failures and clears invalid state.
 * - Never logs credentials or decryption details.
 */
class RememberedCredentialsStore(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager,
    dataStoreOverride: DataStore<Preferences>? = null
) {
    private val store: DataStore<Preferences> by lazy {
        dataStoreOverride ?: context.rememberedCredentialsDataStore
    }

    private object Keys {
        val REMEMBER_ENABLED = booleanPreferencesKey("remember_enabled")
        val ENCRYPTED_USER_ID = stringPreferencesKey("encrypted_user_id")
        val ENCRYPTED_PASSWORD = stringPreferencesKey("encrypted_password")
    }

    suspend fun load(): RememberedCredentials? {
        val prefs = runCatching { store.data.first() }.getOrNull() ?: return null
        if (prefs[Keys.REMEMBER_ENABLED] != true) return null

        val encUserId = prefs[Keys.ENCRYPTED_USER_ID]
        val encPassword = prefs[Keys.ENCRYPTED_PASSWORD]
        if (encUserId.isNullOrBlank() || encPassword.isNullOrBlank()) {
            clear()
            return null
        }

        val userId = cryptoManager.decrypt(encUserId)
        val password = cryptoManager.decrypt(encPassword)
        if (userId.isNullOrBlank() || password.isNullOrEmpty()) {
            // Fail closed: remove corrupted/undecryptable entries.
            clear()
            return null
        }

        return RememberedCredentials(userId = userId, password = password)
    }

    suspend fun save(userId: String, password: String): Boolean {
        val cleanUserId = userId.trim()
        if (cleanUserId.isEmpty() || password.isEmpty()) {
            return false
        }

        return runCatching {
            val encUserId = cryptoManager.encrypt(cleanUserId)
            val encPassword = cryptoManager.encrypt(password)
            store.edit { prefs ->
                prefs[Keys.REMEMBER_ENABLED] = true
                prefs[Keys.ENCRYPTED_USER_ID] = encUserId
                prefs[Keys.ENCRYPTED_PASSWORD] = encPassword
            }
            true
        }.getOrDefault(false)
    }

    suspend fun clear() {
        runCatching {
            store.edit { prefs ->
                prefs.remove(Keys.REMEMBER_ENABLED)
                prefs.remove(Keys.ENCRYPTED_USER_ID)
                prefs.remove(Keys.ENCRYPTED_PASSWORD)
            }
        }
    }
}
