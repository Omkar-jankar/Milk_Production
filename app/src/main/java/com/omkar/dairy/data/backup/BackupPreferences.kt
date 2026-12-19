package com.omkar.dairy.data.backup

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.domain.model.BackupFrequency
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupSettingsState
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.domain.model.SessionRole
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

private val Context.backupPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "omkar_dairy_backup_prefs"
)

data class StoredDriveToken(
    val accessToken: String,
    val expiresAtMillis: Long
)

/**
 * Persists backup configuration, schedule metadata, restore deduplication markers,
 * the Android Keystore-wrapped backup passphrase, and the Android Keystore-encrypted
 * Google Drive access token (with expiry metadata) strictly scoped per authenticated
 * Owner/Dairy or Admin session outside Room DB.
 *
 * Keeping these preferences outside Room and scoped by tenant key ensures:
 * 1) Owner A's passphrase, Google Drive email, token, schedule, and restore markers never leak to Owner B.
 * 2) Restoring an older database snapshot does not erase schedule settings or restored markers.
 * 3) OAuth tokens are never stored in plaintext or logged.
 */
class BackupPreferences(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager,
    private val sessionPreferences: SessionPreferences? = null
) {
    private object GlobalKeys {
        val LAST_ACTIVE_SCOPE = stringPreferencesKey("last_active_scope")
    }

    private fun scopedBool(scope: String, name: String) = booleanPreferencesKey("${scope}_$name")
    private fun scopedString(scope: String, name: String) = stringPreferencesKey("${scope}_$name")
    private fun scopedLong(scope: String, name: String) = longPreferencesKey("${scope}_$name")
    private fun scopedStringSet(scope: String, name: String) = stringSetPreferencesKey("${scope}_$name")

    suspend fun currentScopeKey(explicitScope: String? = null): String {
        if (!explicitScope.isNullOrBlank()) return explicitScope
        val sp = sessionPreferences ?: return LEGACY_GLOBAL_SCOPE
        val session = sp.getSessionState()
        return scopeKeyForSession(
            isLoggedIn = session.isLoggedIn,
            role = session.role,
            ownerId = session.ownerId,
            dairyId = session.dairyId,
            adminId = session.adminId
        ) ?: (context.backupPrefsDataStore.data.first()[GlobalKeys.LAST_ACTIVE_SCOPE] ?: LEGACY_GLOBAL_SCOPE)
    }

    suspend fun currentLoggedInScopeOrNull(): String? {
        val sp = sessionPreferences ?: return null
        val session = sp.getSessionState()
        return scopeKeyForSession(
            isLoggedIn = session.isLoggedIn,
            role = session.role,
            ownerId = session.ownerId,
            dairyId = session.dairyId,
            adminId = session.adminId
        )
    }

    /**
     * Remembers the last authenticated scope exclusively for background WorkManager fallback
     * when a device restarts and DataStore session check still needs scope selection.
     * Note: WorkManager re-validates scope existence before exporting.
     */
    suspend fun recordLastActiveScope(scopeKey: String) {
        context.backupPrefsDataStore.edit { prefs ->
            prefs[GlobalKeys.LAST_ACTIVE_SCOPE] = scopeKey
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val settingsFlow: Flow<BackupSettingsState> = if (sessionPreferences == null) {
        context.backupPrefsDataStore.data.map { prefs -> readSettings(prefs, LEGACY_GLOBAL_SCOPE) }
    } else {
        sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val scope = scopeKeyForSession(
                isLoggedIn = session.isLoggedIn,
                role = session.role,
                ownerId = session.ownerId,
                dairyId = session.dairyId,
                adminId = session.adminId
            ) ?: UNAUTHENTICATED_SCOPE
            context.backupPrefsDataStore.data.map { prefs ->
                if (scope == UNAUTHENTICATED_SCOPE) {
                    BackupSettingsState()
                } else {
                    readSettings(prefs, scope)
                }
            }
        }
    }

    private fun readSettings(prefs: Preferences, scope: String): BackupSettingsState {
        return BackupSettingsState(
            autoBackupEnabled = prefs[scopedBool(scope, "auto_backup_enabled")] == true,
            frequency = BackupFrequency.fromName(prefs[scopedString(scope, "backup_frequency")]),
            googleDriveEnabled = prefs[scopedBool(scope, "google_drive_enabled")] == true,
            googleDriveConnectedEmail = prefs[scopedString(scope, "google_drive_email")],
            firebaseEnabled = prefs[scopedBool(scope, "firebase_enabled")] == true,
            firebaseUserUid = prefs[scopedString(scope, "firebase_uid")],
            firebaseUserEmail = prefs[scopedString(scope, "firebase_email")],
            wifiOnly = prefs[scopedBool(scope, "wifi_only")] ?: true,
            backupReminderEnabled = prefs[scopedBool(scope, "backup_reminder_enabled")] ?: true,
            nextScheduledBackupAt = prefs[scopedLong(scope, "next_scheduled_at")],
            pendingCloudSync = prefs[scopedBool(scope, "pending_cloud_sync")] == true,
            passphraseConfigured = !prefs[scopedString(scope, "wrapped_passphrase")].isNullOrBlank(),
            passphraseHint = prefs[scopedString(scope, "passphrase_hint")],
            lastSuccessfulBackupAt = prefs[scopedLong(scope, "last_success_at")],
            lastBackupLocation = prefs[scopedString(scope, "last_location")]?.let { BackupLocation.fromName(it) },
            lastBackupSizeBytes = prefs[scopedLong(scope, "last_size_bytes")],
            lastBackupStatus = prefs[scopedString(scope, "last_status")]?.let { BackupStatus.fromName(it) }
        )
    }

    suspend fun getSettings(explicitScope: String? = null): BackupSettingsState {
        val scope = currentScopeKey(explicitScope)
        val prefs = context.backupPrefsDataStore.data.first()
        return readSettings(prefs, scope)
    }

    suspend fun saveRecoveryPassphrase(
        passphrase: String,
        hint: String?,
        explicitScope: String? = null
    ) {
        val scope = currentScopeKey(explicitScope)
        val wrapped = cryptoManager.encrypt(passphrase)
        context.backupPrefsDataStore.edit { prefs ->
            prefs[scopedString(scope, "wrapped_passphrase")] = wrapped
            if (!hint.isNullOrBlank()) {
                prefs[scopedString(scope, "passphrase_hint")] = hint.trim().take(80)
            } else {
                prefs.remove(scopedString(scope, "passphrase_hint"))
            }
            if (scope != LEGACY_GLOBAL_SCOPE && scope != UNAUTHENTICATED_SCOPE) {
                prefs[GlobalKeys.LAST_ACTIVE_SCOPE] = scope
            }
        }
    }

    suspend fun getRecoveryPassphrase(explicitScope: String? = null): String? {
        val scope = currentScopeKey(explicitScope)
        val prefs = context.backupPrefsDataStore.data.first()
        val wrapped = prefs[scopedString(scope, "wrapped_passphrase")] ?: return null
        return runCatching { cryptoManager.decrypt(wrapped) }.getOrNull()
    }

    /**
     * Securely persists the short-lived Google Drive OAuth access token encrypted with
     * Android Keystore (AES-256-GCM) scoped to the active tenant. Never stores plaintext tokens.
     */
    suspend fun saveGoogleDriveToken(
        accessToken: String,
        expiresAtMillis: Long = System.currentTimeMillis() + DEFAULT_TOKEN_TTL_MS,
        explicitScope: String? = null
    ) {
        if (accessToken.isBlank()) return
        val scope = currentScopeKey(explicitScope)
        val encrypted = cryptoManager.encrypt(accessToken)
        context.backupPrefsDataStore.edit { prefs ->
            prefs[scopedString(scope, "wrapped_drive_token")] = encrypted
            prefs[scopedLong(scope, "drive_token_expires_at")] = expiresAtMillis
        }
    }

    suspend fun getValidGoogleDriveToken(
        explicitScope: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): StoredDriveToken? {
        val scope = currentScopeKey(explicitScope)
        val prefs = context.backupPrefsDataStore.data.first()
        val encrypted = prefs[scopedString(scope, "wrapped_drive_token")] ?: return null
        val expiresAt = prefs[scopedLong(scope, "drive_token_expires_at")] ?: 0L
        if (expiresAt <= nowMillis + TOKEN_EXPIRY_BUFFER_MS) {
            return null
        }
        val decrypted = runCatching { cryptoManager.decrypt(encrypted) }.getOrNull()
        if (decrypted.isNullOrBlank()) return null
        return StoredDriveToken(accessToken = decrypted, expiresAtMillis = expiresAt)
    }

    suspend fun getAnyGoogleDriveTokenForRevoke(explicitScope: String? = null): String? {
        val scope = currentScopeKey(explicitScope)
        val prefs = context.backupPrefsDataStore.data.first()
        val encrypted = prefs[scopedString(scope, "wrapped_drive_token")] ?: return null
        return runCatching { cryptoManager.decrypt(encrypted) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    suspend fun clearGoogleDriveToken(explicitScope: String? = null) {
        val scope = currentScopeKey(explicitScope)
        context.backupPrefsDataStore.edit { prefs ->
            prefs.remove(scopedString(scope, "wrapped_drive_token"))
            prefs.remove(scopedLong(scope, "drive_token_expires_at"))
        }
    }

    suspend fun updateScheduleSettings(
        autoBackupEnabled: Boolean,
        frequency: BackupFrequency,
        nextScheduledAtMillis: Long?,
        explicitScope: String? = null
    ) {
        val scope = currentScopeKey(explicitScope)
        context.backupPrefsDataStore.edit { prefs ->
            prefs[scopedBool(scope, "auto_backup_enabled")] = autoBackupEnabled
            prefs[scopedString(scope, "backup_frequency")] = frequency.name
            if (nextScheduledAtMillis != null) {
                prefs[scopedLong(scope, "next_scheduled_at")] = nextScheduledAtMillis
            } else {
                prefs.remove(scopedLong(scope, "next_scheduled_at"))
            }
            if (scope != LEGACY_GLOBAL_SCOPE && scope != UNAUTHENTICATED_SCOPE) {
                prefs[GlobalKeys.LAST_ACTIVE_SCOPE] = scope
            }
        }
    }

    suspend fun setGoogleDriveEnabled(
        enabled: Boolean,
        email: String? = null,
        explicitScope: String? = null
    ) {
        val scope = currentScopeKey(explicitScope)
        context.backupPrefsDataStore.edit { prefs ->
            prefs[scopedBool(scope, "google_drive_enabled")] = enabled
            if (!email.isNullOrBlank()) {
                prefs[scopedString(scope, "google_drive_email")] = email
            } else if (!enabled) {
                prefs.remove(scopedString(scope, "google_drive_email"))
                prefs.remove(scopedString(scope, "wrapped_drive_token"))
                prefs.remove(scopedLong(scope, "drive_token_expires_at"))
            }
        }
    }

    suspend fun setFirebaseEnabled(
        enabled: Boolean,
        uid: String? = null,
        email: String? = null,
        explicitScope: String? = null
    ) {
        val scope = currentScopeKey(explicitScope)
        context.backupPrefsDataStore.edit { prefs ->
            prefs[scopedBool(scope, "firebase_enabled")] = enabled
            if (!uid.isNullOrBlank()) {
                prefs[scopedString(scope, "firebase_uid")] = uid
            } else if (!enabled) {
                prefs.remove(scopedString(scope, "firebase_uid"))
            }
            if (!email.isNullOrBlank()) {
                prefs[scopedString(scope, "firebase_email")] = email
            } else if (!enabled) {
                prefs.remove(scopedString(scope, "firebase_email"))
            }
        }
    }

    suspend fun setWifiOnly(wifiOnly: Boolean, explicitScope: String? = null) {
        val scope = currentScopeKey(explicitScope)
        context.backupPrefsDataStore.edit { prefs ->
            prefs[scopedBool(scope, "wifi_only")] = wifiOnly
        }
    }

    suspend fun setBackupReminderEnabled(enabled: Boolean, explicitScope: String? = null) {
        val scope = currentScopeKey(explicitScope)
        context.backupPrefsDataStore.edit { prefs ->
            prefs[scopedBool(scope, "backup_reminder_enabled")] = enabled
        }
    }

    suspend fun setPendingCloudSync(pending: Boolean, explicitScope: String? = null) {
        val scope = currentScopeKey(explicitScope)
        context.backupPrefsDataStore.edit { prefs ->
            prefs[scopedBool(scope, "pending_cloud_sync")] = pending
        }
    }

    suspend fun recordBackupOutcome(
        timestampMillis: Long?,
        location: BackupLocation,
        sizeBytes: Long?,
        status: BackupStatus,
        pendingCloudSync: Boolean,
        explicitScope: String? = null
    ) {
        val scope = currentScopeKey(explicitScope)
        context.backupPrefsDataStore.edit { prefs ->
            if (status == BackupStatus.SUCCESSFUL && timestampMillis != null) {
                prefs[scopedLong(scope, "last_success_at")] = timestampMillis
            }
            prefs[scopedString(scope, "last_location")] = location.name
            if (sizeBytes != null) {
                prefs[scopedLong(scope, "last_size_bytes")] = sizeBytes
            }
            prefs[scopedString(scope, "last_status")] = status.name
            prefs[scopedBool(scope, "pending_cloud_sync")] = pendingCloudSync
        }
    }

    suspend fun isBackupAlreadyRestored(
        backupId: String,
        sha256: String,
        explicitScope: String? = null
    ): Boolean {
        val scope = currentScopeKey(explicitScope)
        val signature = "$backupId:$sha256"
        val current = context.backupPrefsDataStore.data.first()[scopedStringSet(scope, "restored_signatures")].orEmpty()
        return signature in current
    }

    suspend fun markBackupRestored(
        backupId: String,
        sha256: String,
        explicitScope: String? = null
    ) {
        val scope = currentScopeKey(explicitScope)
        val signature = "$backupId:$sha256"
        context.backupPrefsDataStore.edit { prefs ->
            val key = scopedStringSet(scope, "restored_signatures")
            val current = prefs[key].orEmpty()
            prefs[key] = current + signature
        }
    }

    suspend fun clearRestoredSignature(
        backupId: String,
        sha256: String,
        explicitScope: String? = null
    ) {
        val scope = currentScopeKey(explicitScope)
        val signature = "$backupId:$sha256"
        context.backupPrefsDataStore.edit { prefs ->
            val key = scopedStringSet(scope, "restored_signatures")
            val current = prefs[key].orEmpty()
            prefs[key] = current - signature
        }
    }

    companion object {
        const val LEGACY_GLOBAL_SCOPE = "global"
        private const val UNAUTHENTICATED_SCOPE = "unauth"
        const val DEFAULT_TOKEN_TTL_MS = 50L * 60L * 1000L // 50 min (Google OAuth access tokens typically expire in 60 min)
        private const val TOKEN_EXPIRY_BUFFER_MS = 60L * 1000L

        fun scopeKeyForSession(
            isLoggedIn: Boolean,
            role: SessionRole,
            ownerId: Long?,
            dairyId: Long?,
            adminId: Long?
        ): String? {
            if (!isLoggedIn) return null
            return when (role) {
                SessionRole.OWNER -> if ((ownerId ?: 0L) > 0L && (dairyId ?: 0L) > 0L) {
                    "owner_${ownerId}_dairy_${dairyId}"
                } else null
                SessionRole.ADMIN -> if ((adminId ?: 0L) > 0L) {
                    "admin_${adminId}"
                } else null
                SessionRole.CUSTOMER, SessionRole.NONE -> null
            }
        }
    }
}
