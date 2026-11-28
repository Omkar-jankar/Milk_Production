package com.omkar.dairy.data.sync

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

private val Context.syncPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "omkar_dairy_sync_prefs"
)

data class SyncPrefState(
    val lastSuccessfulSyncAt: Long? = null,
    val lastSyncAttemptAt: Long? = null,
    val currentSyncState: String = "IDLE",
    val lastSyncError: String? = null,
    val autoSyncEnabled: Boolean = true,
    val wifiOnlySync: Boolean = false
)

class SyncPreferences(
    private val context: Context
) {
    private object Keys {
        val LAST_SUCCESSFUL_SYNC_AT = longPreferencesKey("last_successful_sync_at")
        val LAST_SYNC_ATTEMPT_AT = longPreferencesKey("last_sync_attempt_at")
        val CURRENT_SYNC_STATE = stringPreferencesKey("current_sync_state")
        val LAST_SYNC_ERROR = stringPreferencesKey("last_sync_error")
        val AUTO_SYNC_ENABLED = booleanPreferencesKey("auto_sync_enabled")
        val WIFI_ONLY_SYNC = booleanPreferencesKey("wifi_only_sync")
    }

    val stateFlow: Flow<SyncPrefState> = context.syncPrefsDataStore.data.map { prefs ->
        SyncPrefState(
            lastSuccessfulSyncAt = prefs[Keys.LAST_SUCCESSFUL_SYNC_AT],
            lastSyncAttemptAt = prefs[Keys.LAST_SYNC_ATTEMPT_AT],
            currentSyncState = prefs[Keys.CURRENT_SYNC_STATE] ?: "IDLE",
            lastSyncError = prefs[Keys.LAST_SYNC_ERROR],
            autoSyncEnabled = prefs[Keys.AUTO_SYNC_ENABLED] ?: true,
            wifiOnlySync = prefs[Keys.WIFI_ONLY_SYNC] ?: false
        )
    }

    suspend fun getState(): SyncPrefState = stateFlow.first()

    suspend fun setSyncing(attemptAt: Long = System.currentTimeMillis()) {
        context.syncPrefsDataStore.edit { prefs ->
            prefs[Keys.LAST_SYNC_ATTEMPT_AT] = attemptAt
            prefs[Keys.CURRENT_SYNC_STATE] = "SYNCING"
            prefs.remove(Keys.LAST_SYNC_ERROR)
        }
    }

    suspend fun recordSyncResult(
        state: String,
        succeededAt: Long? = null,
        attemptAt: Long = System.currentTimeMillis(),
        errorMessage: String? = null
    ) {
        context.syncPrefsDataStore.edit { prefs ->
            prefs[Keys.LAST_SYNC_ATTEMPT_AT] = attemptAt
            prefs[Keys.CURRENT_SYNC_STATE] = state
            if (succeededAt != null) {
                prefs[Keys.LAST_SUCCESSFUL_SYNC_AT] = succeededAt
            }
            if (errorMessage.isNullOrBlank()) {
                prefs.remove(Keys.LAST_SYNC_ERROR)
            } else {
                prefs[Keys.LAST_SYNC_ERROR] = errorMessage.take(300)
            }
        }
    }

    suspend fun setAutoSyncEnabled(enabled: Boolean) {
        context.syncPrefsDataStore.edit { prefs ->
            prefs[Keys.AUTO_SYNC_ENABLED] = enabled
        }
    }

    suspend fun setWifiOnlySync(wifiOnly: Boolean) {
        context.syncPrefsDataStore.edit { prefs ->
            prefs[Keys.WIFI_ONLY_SYNC] = wifiOnly
        }
    }
}
