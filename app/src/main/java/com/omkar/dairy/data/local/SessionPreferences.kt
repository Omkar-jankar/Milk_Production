package com.omkar.dairy.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "omkar_dairy_session"
)

data class SessionState(
    val isLoggedIn: Boolean = false,
    val ownerId: Long? = null,
    val lastActiveAtMillis: Long = 0L,
    val lockedByInactivity: Boolean = false
)

class SessionPreferences(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager
) {
    private object Keys {
        val IS_LOGGED_IN = booleanPreferencesKey("is_logged_in")
        val OWNER_ID = longPreferencesKey("owner_id")
        val ENCRYPTED_SESSION_TOKEN = stringPreferencesKey("encrypted_session_token")
        val LAST_ACTIVE_AT = longPreferencesKey("last_active_at")
        val LOCKED_BY_INACTIVITY = booleanPreferencesKey("locked_by_inactivity")
    }

    val sessionStateFlow: Flow<SessionState> = context.sessionDataStore.data.map { prefs ->
        val tokenEncrypted = prefs[Keys.ENCRYPTED_SESSION_TOKEN]
        val hasValidToken = !tokenEncrypted.isNullOrBlank() && cryptoManager.decrypt(tokenEncrypted) != null
        val loggedIn = (prefs[Keys.IS_LOGGED_IN] == true) && hasValidToken
        SessionState(
            isLoggedIn = loggedIn,
            ownerId = prefs[Keys.OWNER_ID],
            lastActiveAtMillis = prefs[Keys.LAST_ACTIVE_AT] ?: 0L,
            lockedByInactivity = prefs[Keys.LOCKED_BY_INACTIVITY] == true
        )
    }

    suspend fun getSessionState(): SessionState = sessionStateFlow.first()

    suspend fun startSession(ownerId: Long, nowMillis: Long = System.currentTimeMillis()) {
        val rawToken = "${ownerId}:${UUID.randomUUID()}:$nowMillis"
        val encrypted = cryptoManager.encrypt(rawToken)
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.IS_LOGGED_IN] = true
            prefs[Keys.OWNER_ID] = ownerId
            prefs[Keys.ENCRYPTED_SESSION_TOKEN] = encrypted
            prefs[Keys.LAST_ACTIVE_AT] = nowMillis
            prefs[Keys.LOCKED_BY_INACTIVITY] = false
        }
    }

    suspend fun updateLastActive(nowMillis: Long = System.currentTimeMillis()) {
        context.sessionDataStore.edit { prefs ->
            if (prefs[Keys.IS_LOGGED_IN] == true) {
                prefs[Keys.LAST_ACTIVE_AT] = nowMillis
            }
        }
    }

    suspend fun clearSession(lockedByInactivity: Boolean = false) {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.IS_LOGGED_IN] = false
            prefs.remove(Keys.ENCRYPTED_SESSION_TOKEN)
            prefs.remove(Keys.OWNER_ID)
            prefs[Keys.LOCKED_BY_INACTIVITY] = lockedByInactivity
        }
    }

    suspend fun acknowledgeInactivityLockNotice() {
        context.sessionDataStore.edit { prefs ->
            prefs[Keys.LOCKED_BY_INACTIVITY] = false
        }
    }
}
