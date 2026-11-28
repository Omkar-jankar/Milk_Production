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
import com.omkar.dairy.domain.model.BackupFrequency
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupSettingsState
import com.omkar.dairy.domain.model.BackupStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.backupPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "omkar_dairy_backup_prefs"
)

/**
 * Persists backup configuration, schedule metadata, restore deduplication markers,
 * and the Android Keystore-wrapped backup passphrase outside Room DB.
 *
 * Keeping these preferences outside Room ensures:
 * 1) The backup decryption key is never stored solely inside the local database.
 * 2) Restoring an older database snapshot does not erase schedule settings or restored markers.
 * 3) Raw OAuth access tokens are NEVER persisted here.
 */
class BackupPreferences(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager
) {
    private object Keys {
        val AUTO_BACKUP_ENABLED = booleanPreferencesKey("auto_backup_enabled")
        val BACKUP_FREQUENCY = stringPreferencesKey("backup_frequency")
        val GOOGLE_DRIVE_ENABLED = booleanPreferencesKey("google_drive_enabled")
        val GOOGLE_DRIVE_EMAIL = stringPreferencesKey("google_drive_email")
        val FIREBASE_ENABLED = booleanPreferencesKey("firebase_enabled")
        val FIREBASE_UID = stringPreferencesKey("firebase_uid")
        val FIREBASE_EMAIL = stringPreferencesKey("firebase_email")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val BACKUP_REMINDER_ENABLED = booleanPreferencesKey("backup_reminder_enabled")
        val NEXT_SCHEDULED_AT = longPreferencesKey("next_scheduled_at")
        val PENDING_CLOUD_SYNC = booleanPreferencesKey("pending_cloud_sync")
        val WRAPPED_PASSPHRASE = stringPreferencesKey("wrapped_passphrase")
        val PASSPHRASE_HINT = stringPreferencesKey("passphrase_hint")
        val LAST_SUCCESS_AT = longPreferencesKey("last_success_at")
        val LAST_LOCATION = stringPreferencesKey("last_location")
        val LAST_SIZE_BYTES = longPreferencesKey("last_size_bytes")
        val LAST_STATUS = stringPreferencesKey("last_status")
        val RESTORED_SIGNATURES = stringSetPreferencesKey("restored_signatures")
    }

    val settingsFlow: Flow<BackupSettingsState> = context.backupPrefsDataStore.data.map { prefs ->
        BackupSettingsState(
            autoBackupEnabled = prefs[Keys.AUTO_BACKUP_ENABLED] == true,
            frequency = BackupFrequency.fromName(prefs[Keys.BACKUP_FREQUENCY]),
            googleDriveEnabled = prefs[Keys.GOOGLE_DRIVE_ENABLED] == true,
            googleDriveConnectedEmail = prefs[Keys.GOOGLE_DRIVE_EMAIL],
            firebaseEnabled = prefs[Keys.FIREBASE_ENABLED] == true,
            firebaseUserUid = prefs[Keys.FIREBASE_UID],
            firebaseUserEmail = prefs[Keys.FIREBASE_EMAIL],
            wifiOnly = prefs[Keys.WIFI_ONLY] ?: true,
            backupReminderEnabled = prefs[Keys.BACKUP_REMINDER_ENABLED] ?: true,
            nextScheduledBackupAt = prefs[Keys.NEXT_SCHEDULED_AT],
            pendingCloudSync = prefs[Keys.PENDING_CLOUD_SYNC] == true,
            passphraseConfigured = !prefs[Keys.WRAPPED_PASSPHRASE].isNullOrBlank(),
            passphraseHint = prefs[Keys.PASSPHRASE_HINT],
            lastSuccessfulBackupAt = prefs[Keys.LAST_SUCCESS_AT],
            lastBackupLocation = prefs[Keys.LAST_LOCATION]?.let { BackupLocation.fromName(it) },
            lastBackupSizeBytes = prefs[Keys.LAST_SIZE_BYTES],
            lastBackupStatus = prefs[Keys.LAST_STATUS]?.let { BackupStatus.fromName(it) }
        )
    }

    suspend fun getSettings(): BackupSettingsState = settingsFlow.first()

    suspend fun saveRecoveryPassphrase(passphrase: String, hint: String?) {
        val wrapped = cryptoManager.encrypt(passphrase)
        context.backupPrefsDataStore.edit { prefs ->
            prefs[Keys.WRAPPED_PASSPHRASE] = wrapped
            if (!hint.isNullOrBlank()) {
                prefs[Keys.PASSPHRASE_HINT] = hint.trim().take(80)
            } else {
                prefs.remove(Keys.PASSPHRASE_HINT)
            }
        }
    }

    suspend fun getRecoveryPassphrase(): String? {
        val prefs = context.backupPrefsDataStore.data.first()
        val wrapped = prefs[Keys.WRAPPED_PASSPHRASE] ?: return null
        return cryptoManager.decrypt(wrapped)
    }

    suspend fun updateScheduleSettings(
        autoBackupEnabled: Boolean,
        frequency: BackupFrequency,
        nextScheduledAtMillis: Long?
    ) {
        context.backupPrefsDataStore.edit { prefs ->
            prefs[Keys.AUTO_BACKUP_ENABLED] = autoBackupEnabled
            prefs[Keys.BACKUP_FREQUENCY] = frequency.name
            if (nextScheduledAtMillis != null) {
                prefs[Keys.NEXT_SCHEDULED_AT] = nextScheduledAtMillis
            } else {
                prefs.remove(Keys.NEXT_SCHEDULED_AT)
            }
        }
    }

    suspend fun setGoogleDriveEnabled(enabled: Boolean, email: String? = null) {
        context.backupPrefsDataStore.edit { prefs ->
            prefs[Keys.GOOGLE_DRIVE_ENABLED] = enabled
            if (!email.isNullOrBlank()) {
                prefs[Keys.GOOGLE_DRIVE_EMAIL] = email
            } else if (!enabled) {
                prefs.remove(Keys.GOOGLE_DRIVE_EMAIL)
            }
        }
    }

    suspend fun setFirebaseEnabled(enabled: Boolean, uid: String? = null, email: String? = null) {
        context.backupPrefsDataStore.edit { prefs ->
            prefs[Keys.FIREBASE_ENABLED] = enabled
            if (!uid.isNullOrBlank()) {
                prefs[Keys.FIREBASE_UID] = uid
            } else if (!enabled) {
                prefs.remove(Keys.FIREBASE_UID)
            }
            if (!email.isNullOrBlank()) {
                prefs[Keys.FIREBASE_EMAIL] = email
            } else if (!enabled) {
                prefs.remove(Keys.FIREBASE_EMAIL)
            }
        }
    }

    suspend fun setWifiOnly(wifiOnly: Boolean) {
        context.backupPrefsDataStore.edit { prefs ->
            prefs[Keys.WIFI_ONLY] = wifiOnly
        }
    }

    suspend fun setBackupReminderEnabled(enabled: Boolean) {
        context.backupPrefsDataStore.edit { prefs ->
            prefs[Keys.BACKUP_REMINDER_ENABLED] = enabled
        }
    }

    suspend fun setPendingCloudSync(pending: Boolean) {
        context.backupPrefsDataStore.edit { prefs ->
            prefs[Keys.PENDING_CLOUD_SYNC] = pending
        }
    }

    suspend fun recordBackupOutcome(
        timestampMillis: Long?,
        location: BackupLocation,
        sizeBytes: Long?,
        status: BackupStatus,
        pendingCloudSync: Boolean
    ) {
        context.backupPrefsDataStore.edit { prefs ->
            if (status == BackupStatus.SUCCESSFUL && timestampMillis != null) {
                prefs[Keys.LAST_SUCCESS_AT] = timestampMillis
            }
            prefs[Keys.LAST_LOCATION] = location.name
            if (sizeBytes != null) {
                prefs[Keys.LAST_SIZE_BYTES] = sizeBytes
            }
            prefs[Keys.LAST_STATUS] = status.name
            prefs[Keys.PENDING_CLOUD_SYNC] = pendingCloudSync
        }
    }

    suspend fun isBackupAlreadyRestored(backupId: String, sha256: String): Boolean {
        val signature = "$backupId:$sha256"
        val current = context.backupPrefsDataStore.data.first()[Keys.RESTORED_SIGNATURES].orEmpty()
        return signature in current
    }

    suspend fun markBackupRestored(backupId: String, sha256: String) {
        val signature = "$backupId:$sha256"
        context.backupPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.RESTORED_SIGNATURES].orEmpty()
            prefs[Keys.RESTORED_SIGNATURES] = current + signature
        }
    }

    suspend fun clearRestoredSignature(backupId: String, sha256: String) {
        val signature = "$backupId:$sha256"
        context.backupPrefsDataStore.edit { prefs ->
            val current = prefs[Keys.RESTORED_SIGNATURES].orEmpty()
            prefs[Keys.RESTORED_SIGNATURES] = current - signature
        }
    }
}
