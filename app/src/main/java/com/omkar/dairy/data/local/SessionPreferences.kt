package com.omkar.dairy.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.omkar.dairy.domain.model.SessionRole
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "omkar_dairy_session"
)

data class SessionState(
    val isLoggedIn: Boolean = false,
    val role: SessionRole = SessionRole.NONE,
    val adminId: Long? = null,
    val ownerId: Long? = null,
    val dairyId: Long? = null,
    val customerId: Long? = null,
    val sessionVersion: Long = 0L,
    val sessionId: String? = null,
    val deviceId: String? = null,
    val lastActiveAtMillis: Long = 0L,
    val lockedByInactivity: Boolean = false,
    val tenantDairyId: String? = null,
    val ownerFirebaseUid: String? = null,
    val lastCloudVerifiedAtMillis: Long = 0L,
    val lastCloudVerifiedUid: String? = null
)

const val OWNER_OFFLINE_GRACE_MILLIS: Long = 72L * 60L * 60L * 1000L
const val OFFLINE_CLOCK_ROLLBACK_TOLERANCE_MILLIS: Long = 5L * 60L * 1000L

class SessionPreferences(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager,
    dataStoreOverride: DataStore<Preferences>? = null
) {
    private val store: DataStore<Preferences> by lazy {
        dataStoreOverride ?: context.sessionDataStore
    }
    private object Keys {
        val IS_LOGGED_IN = booleanPreferencesKey("is_logged_in")
        val SESSION_ROLE = stringPreferencesKey("session_role")
        val ADMIN_ID = longPreferencesKey("admin_id")
        val OWNER_ID = longPreferencesKey("owner_id")
        val DAIRY_ID = longPreferencesKey("dairy_id")
        val CUSTOMER_ID = longPreferencesKey("customer_id")
        val SESSION_VERSION = longPreferencesKey("session_version")
        val SESSION_ID = stringPreferencesKey("session_id")
        val INSTALLATION_DEVICE_ID = stringPreferencesKey("installation_device_id")
        val ENCRYPTED_SESSION_TOKEN = stringPreferencesKey("encrypted_session_token")
        val LAST_ACTIVE_AT = longPreferencesKey("last_active_at")
        val LOCKED_BY_INACTIVITY = booleanPreferencesKey("locked_by_inactivity")
        val TENANT_DAIRY_ID = stringPreferencesKey("tenant_dairy_id")
        val OWNER_FIREBASE_UID = stringPreferencesKey("owner_firebase_uid")
        val LAST_CLOUD_VERIFIED_AT = longPreferencesKey("last_cloud_verified_at")
        val LAST_CLOUD_VERIFIED_UID = stringPreferencesKey("last_cloud_verified_uid")
    }

    suspend fun getOrCreateInstallationDeviceId(): String {
        val existing = store.data.first()[Keys.INSTALLATION_DEVICE_ID]
        if (!existing.isNullOrBlank()) return existing
        val generated = "DEV-${UUID.randomUUID().toString().replace("-", "").take(12).uppercase()}"
        store.edit { prefs ->
            if (prefs[Keys.INSTALLATION_DEVICE_ID].isNullOrBlank()) {
                prefs[Keys.INSTALLATION_DEVICE_ID] = generated
            }
        }
        return store.data.first()[Keys.INSTALLATION_DEVICE_ID] ?: generated
    }

    val sessionStateFlow: Flow<SessionState> = store.data.map { prefs ->
        val tokenEncrypted = prefs[Keys.ENCRYPTED_SESSION_TOKEN]
        val decrypted = if (!tokenEncrypted.isNullOrBlank()) cryptoManager.decrypt(tokenEncrypted) else null
        val parts = decrypted?.split(":")
        val tokenRole = parts?.getOrNull(0)?.let { SessionRole.fromName(it) } ?: SessionRole.NONE
        val tokenActorId = parts?.getOrNull(1)?.toLongOrNull()

        val storedRole = SessionRole.fromName(prefs[Keys.SESSION_ROLE])
        val storedAdminId = prefs[Keys.ADMIN_ID]
        val storedOwnerId = prefs[Keys.OWNER_ID]
        val storedDairyId = prefs[Keys.DAIRY_ID]
        val storedCustomerId = prefs[Keys.CUSTOMER_ID]
        val storedSessionVersion = prefs[Keys.SESSION_VERSION] ?: 1L
        val storedSessionId = prefs[Keys.SESSION_ID]
        val storedDeviceId = prefs[Keys.INSTALLATION_DEVICE_ID]

        val roleMatches = decrypted != null &&
            tokenRole != SessionRole.NONE &&
            (storedRole == SessionRole.NONE || storedRole == tokenRole)
        val actorMatches = when (tokenRole) {
            SessionRole.ADMIN -> {
                val tokenSessionVersion = parts?.getOrNull(3)?.toLongOrNull()
                tokenActorId != null &&
                    tokenActorId == storedAdminId &&
                    tokenSessionVersion != null &&
                    tokenSessionVersion == storedSessionVersion
            }
            SessionRole.OWNER -> {
                val tokenDairyId = parts?.getOrNull(2)?.toLongOrNull()
                val tokenSessionVersion = parts?.getOrNull(3)?.toLongOrNull()
                tokenActorId != null &&
                    tokenActorId == storedOwnerId &&
                    tokenDairyId == (storedDairyId ?: 0L) &&
                    tokenSessionVersion != null &&
                    tokenSessionVersion == storedSessionVersion
            }
            SessionRole.CUSTOMER -> {
                val tokenOwnerId = parts?.getOrNull(2)?.toLongOrNull()
                val tokenDairyId = parts?.getOrNull(3)?.toLongOrNull()
                val tokenSessionVersion = parts?.getOrNull(4)?.toLongOrNull()
                tokenActorId != null &&
                    tokenActorId == storedCustomerId &&
                    storedOwnerId != null &&
                    tokenOwnerId == storedOwnerId &&
                    storedDairyId != null &&
                    tokenDairyId == storedDairyId &&
                    tokenSessionVersion != null &&
                    tokenSessionVersion == storedSessionVersion
            }
            SessionRole.NONE -> false
        }

        val loggedIn = (prefs[Keys.IS_LOGGED_IN] == true) && roleMatches && actorMatches
        SessionState(
            isLoggedIn = loggedIn,
            role = if (loggedIn) tokenRole else SessionRole.NONE,
            adminId = if (loggedIn && tokenRole == SessionRole.ADMIN) storedAdminId else null,
            ownerId = if (loggedIn && (tokenRole == SessionRole.OWNER || tokenRole == SessionRole.CUSTOMER)) storedOwnerId else null,
            dairyId = if (loggedIn && (tokenRole == SessionRole.OWNER || tokenRole == SessionRole.CUSTOMER)) storedDairyId else null,
            customerId = if (loggedIn && tokenRole == SessionRole.CUSTOMER) storedCustomerId else null,
            sessionVersion = if (loggedIn) storedSessionVersion else 0L,
            sessionId = if (loggedIn) storedSessionId else null,
            deviceId = storedDeviceId,
            lastActiveAtMillis = prefs[Keys.LAST_ACTIVE_AT] ?: 0L,
            lockedByInactivity = prefs[Keys.LOCKED_BY_INACTIVITY] == true,
            tenantDairyId = if (loggedIn && tokenRole == SessionRole.OWNER) prefs[Keys.TENANT_DAIRY_ID] else null,
            ownerFirebaseUid = if (loggedIn && tokenRole == SessionRole.OWNER) prefs[Keys.OWNER_FIREBASE_UID] else null,
            lastCloudVerifiedAtMillis = prefs[Keys.LAST_CLOUD_VERIFIED_AT] ?: 0L,
            lastCloudVerifiedUid = prefs[Keys.LAST_CLOUD_VERIFIED_UID]
        )
    }

    suspend fun getSessionState(): SessionState = sessionStateFlow.first()

    suspend fun startAdminSession(
        adminId: Long,
        nowMillis: Long = System.currentTimeMillis(),
        sessionVersion: Long = 1L,
        sessionId: String = UUID.randomUUID().toString()
    ) {
        val rawToken = "${SessionRole.ADMIN.name}:$adminId:0:$sessionVersion:$sessionId:$nowMillis"
        val encrypted = cryptoManager.encrypt(rawToken)
        store.edit { prefs ->
            prefs[Keys.IS_LOGGED_IN] = true
            prefs[Keys.SESSION_ROLE] = SessionRole.ADMIN.name
            prefs[Keys.ADMIN_ID] = adminId
            prefs.remove(Keys.OWNER_ID)
            prefs.remove(Keys.DAIRY_ID)
            prefs.remove(Keys.CUSTOMER_ID)
            prefs[Keys.SESSION_VERSION] = sessionVersion
            prefs[Keys.SESSION_ID] = sessionId
            prefs[Keys.ENCRYPTED_SESSION_TOKEN] = encrypted
            prefs[Keys.LAST_ACTIVE_AT] = nowMillis
            prefs[Keys.LOCKED_BY_INACTIVITY] = false
        }
    }

    suspend fun startOwnerSession(
        ownerId: Long,
        dairyId: Long?,
        nowMillis: Long = System.currentTimeMillis(),
        sessionVersion: Long = 1L,
        sessionId: String = UUID.randomUUID().toString(),
        tenantDairyId: String? = null,
        ownerFirebaseUid: String? = null,
        cloudVerifiedAtMillis: Long? = null
    ) {
        val rawToken = "${SessionRole.OWNER.name}:$ownerId:${dairyId ?: 0L}:$sessionVersion:$sessionId:$nowMillis"
        val encrypted = cryptoManager.encrypt(rawToken)
        store.edit { prefs ->
            prefs[Keys.IS_LOGGED_IN] = true
            prefs[Keys.SESSION_ROLE] = SessionRole.OWNER.name
            prefs.remove(Keys.ADMIN_ID)
            prefs[Keys.OWNER_ID] = ownerId
            if (dairyId != null) {
                prefs[Keys.DAIRY_ID] = dairyId
            } else {
                prefs.remove(Keys.DAIRY_ID)
            }
            prefs.remove(Keys.CUSTOMER_ID)
            prefs[Keys.SESSION_VERSION] = sessionVersion
            prefs[Keys.SESSION_ID] = sessionId
            prefs[Keys.ENCRYPTED_SESSION_TOKEN] = encrypted
            prefs[Keys.LAST_ACTIVE_AT] = nowMillis
            prefs[Keys.LOCKED_BY_INACTIVITY] = false
            if (!tenantDairyId.isNullOrBlank()) {
                prefs[Keys.TENANT_DAIRY_ID] = tenantDairyId
            } else {
                prefs.remove(Keys.TENANT_DAIRY_ID)
            }
            if (!ownerFirebaseUid.isNullOrBlank()) {
                val previousVerifiedUid = prefs[Keys.LAST_CLOUD_VERIFIED_UID]
                prefs[Keys.OWNER_FIREBASE_UID] = ownerFirebaseUid
                if (cloudVerifiedAtMillis != null && cloudVerifiedAtMillis > 0L) {
                    prefs[Keys.LAST_CLOUD_VERIFIED_AT] = cloudVerifiedAtMillis
                    prefs[Keys.LAST_CLOUD_VERIFIED_UID] = ownerFirebaseUid
                } else if (!previousVerifiedUid.isNullOrBlank() && previousVerifiedUid != ownerFirebaseUid) {
                    prefs.remove(Keys.LAST_CLOUD_VERIFIED_AT)
                    prefs.remove(Keys.LAST_CLOUD_VERIFIED_UID)
                }
            } else {
                prefs.remove(Keys.OWNER_FIREBASE_UID)
            }
        }
    }

    suspend fun startCustomerSession(
        customerId: Long,
        ownerId: Long,
        dairyId: Long,
        sessionVersion: Long,
        nowMillis: Long = System.currentTimeMillis(),
        sessionId: String = UUID.randomUUID().toString()
    ) {
        val rawToken = "${SessionRole.CUSTOMER.name}:$customerId:$ownerId:$dairyId:$sessionVersion:$sessionId:$nowMillis"
        val encrypted = cryptoManager.encrypt(rawToken)
        store.edit { prefs ->
            prefs[Keys.IS_LOGGED_IN] = true
            prefs[Keys.SESSION_ROLE] = SessionRole.CUSTOMER.name
            prefs.remove(Keys.ADMIN_ID)
            prefs[Keys.OWNER_ID] = ownerId
            prefs[Keys.DAIRY_ID] = dairyId
            prefs[Keys.CUSTOMER_ID] = customerId
            prefs[Keys.SESSION_VERSION] = sessionVersion
            prefs[Keys.SESSION_ID] = sessionId
            prefs[Keys.ENCRYPTED_SESSION_TOKEN] = encrypted
            prefs[Keys.LAST_ACTIVE_AT] = nowMillis
            prefs[Keys.LOCKED_BY_INACTIVITY] = false
        }
    }

    suspend fun startSession(ownerId: Long, nowMillis: Long = System.currentTimeMillis()) {
        startOwnerSession(ownerId = ownerId, dairyId = null, nowMillis = nowMillis)
    }

    suspend fun updateSessionVersion(newVersion: Long) {
        store.edit { prefs ->
            if (prefs[Keys.IS_LOGGED_IN] == true && !prefs[Keys.ENCRYPTED_SESSION_TOKEN].isNullOrBlank()) {
                prefs[Keys.SESSION_VERSION] = newVersion
                val role = SessionRole.fromName(prefs[Keys.SESSION_ROLE])
                val sid = prefs[Keys.SESSION_ID] ?: UUID.randomUUID().toString()
                val nowMillis = System.currentTimeMillis()
                val rawToken = when (role) {
                    SessionRole.ADMIN -> {
                        val aid = prefs[Keys.ADMIN_ID] ?: return@edit
                        "${SessionRole.ADMIN.name}:$aid:0:$newVersion:$sid:$nowMillis"
                    }
                    SessionRole.OWNER -> {
                        val oid = prefs[Keys.OWNER_ID] ?: return@edit
                        val did = prefs[Keys.DAIRY_ID] ?: 0L
                        "${SessionRole.OWNER.name}:$oid:$did:$newVersion:$sid:$nowMillis"
                    }
                    SessionRole.CUSTOMER -> {
                        val cid = prefs[Keys.CUSTOMER_ID] ?: return@edit
                        val oid = prefs[Keys.OWNER_ID] ?: return@edit
                        val did = prefs[Keys.DAIRY_ID] ?: return@edit
                        "${SessionRole.CUSTOMER.name}:$cid:$oid:$did:$newVersion:$sid:$nowMillis"
                    }
                    SessionRole.NONE -> return@edit
                }
                prefs[Keys.ENCRYPTED_SESSION_TOKEN] = cryptoManager.encrypt(rawToken)
            }
        }
    }

    suspend fun updateLastActive(nowMillis: Long = System.currentTimeMillis()) {
        store.edit { prefs ->
            if (prefs[Keys.IS_LOGGED_IN] == true) {
                prefs[Keys.LAST_ACTIVE_AT] = nowMillis
            }
        }
    }

    suspend fun clearSession(lockedByInactivity: Boolean = false) {
        store.edit { prefs ->
            prefs[Keys.IS_LOGGED_IN] = false
            prefs.remove(Keys.SESSION_ROLE)
            prefs.remove(Keys.ADMIN_ID)
            prefs.remove(Keys.OWNER_ID)
            prefs.remove(Keys.DAIRY_ID)
            prefs.remove(Keys.CUSTOMER_ID)
            prefs.remove(Keys.SESSION_VERSION)
            prefs.remove(Keys.SESSION_ID)
            prefs.remove(Keys.ENCRYPTED_SESSION_TOKEN)
            prefs.remove(Keys.TENANT_DAIRY_ID)
            prefs.remove(Keys.OWNER_FIREBASE_UID)
            prefs[Keys.LOCKED_BY_INACTIVITY] = lockedByInactivity
        }
    }

    suspend fun acknowledgeInactivityLockNotice() {
        store.edit { prefs ->
            prefs[Keys.LOCKED_BY_INACTIVITY] = false
        }
    }

    suspend fun recordCloudVerification(
        ownerFirebaseUid: String,
        verifiedAtMillis: Long = System.currentTimeMillis()
    ) {
        if (ownerFirebaseUid.isBlank() || verifiedAtMillis <= 0L) return
        store.edit { prefs ->
            prefs[Keys.LAST_CLOUD_VERIFIED_AT] = verifiedAtMillis
            prefs[Keys.LAST_CLOUD_VERIFIED_UID] = ownerFirebaseUid
        }
    }

    suspend fun clearCloudVerification() {
        store.edit { prefs ->
            prefs.remove(Keys.LAST_CLOUD_VERIFIED_AT)
            prefs.remove(Keys.LAST_CLOUD_VERIFIED_UID)
        }
    }

    suspend fun isOfflineGraceValidForOwner(
        ownerFirebaseUid: String,
        nowMillis: Long = System.currentTimeMillis(),
        graceMillis: Long = OWNER_OFFLINE_GRACE_MILLIS
    ): Boolean {
        if (ownerFirebaseUid.isBlank()) return false
        val prefs = store.data.first()
        val verifiedUid = prefs[Keys.LAST_CLOUD_VERIFIED_UID]
        val verifiedAt = prefs[Keys.LAST_CLOUD_VERIFIED_AT] ?: 0L
        return isOfflineGraceWindowValid(
            expectedUid = ownerFirebaseUid,
            verifiedUid = verifiedUid,
            verifiedAtMillis = verifiedAt,
            nowMillis = nowMillis,
            graceMillis = graceMillis
        )
    }

    fun isOfflineGraceExpired(
        session: SessionState,
        nowMillis: Long = System.currentTimeMillis(),
        graceMillis: Long = OWNER_OFFLINE_GRACE_MILLIS
    ): Boolean {
        val uid = session.ownerFirebaseUid ?: return false
        if (uid.isBlank()) return false
        return !isOfflineGraceWindowValid(
            expectedUid = uid,
            verifiedUid = session.lastCloudVerifiedUid,
            verifiedAtMillis = session.lastCloudVerifiedAtMillis,
            nowMillis = nowMillis,
            graceMillis = graceMillis
        )
    }

    private fun isOfflineGraceWindowValid(
        expectedUid: String,
        verifiedUid: String?,
        verifiedAtMillis: Long,
        nowMillis: Long,
        graceMillis: Long
    ): Boolean {
        if (verifiedUid.isNullOrBlank() || verifiedUid != expectedUid) return false
        if (verifiedAtMillis <= 0L) return false
        if (verifiedAtMillis - nowMillis > OFFLINE_CLOCK_ROLLBACK_TOLERANCE_MILLIS) return false
        return (nowMillis - verifiedAtMillis) <= graceMillis
    }
}
