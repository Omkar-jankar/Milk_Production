package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.AuthSessionEntity
import com.omkar.dairy.data.entity.RateLimitBucketEntity
import com.omkar.dairy.data.entity.RegisteredDeviceEntity
import com.omkar.dairy.data.entity.RestoreHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface Phase15SecurityDao {

    // --- Sessions ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: AuthSessionEntity)

    @Query("SELECT * FROM auth_sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: String): AuthSessionEntity?

    @Query(
        """
        SELECT * FROM auth_sessions
        WHERE isRevoked = 0
        ORDER BY lastActiveAtMillis DESC
        """
    )
    fun observeAllActiveSessions(): Flow<List<AuthSessionEntity>>

    @Query(
        """
        SELECT * FROM auth_sessions
        WHERE actorRole = :actorRole AND actorId = :actorId AND isRevoked = 0
        ORDER BY lastActiveAtMillis DESC
        """
    )
    fun observeActiveSessionsForActor(actorRole: String, actorId: Long): Flow<List<AuthSessionEntity>>

    @Query(
        """
        SELECT * FROM auth_sessions
        WHERE dairyId = :dairyId AND isRevoked = 0
        ORDER BY lastActiveAtMillis DESC
        """
    )
    fun observeActiveSessionsForDairy(dairyId: Long): Flow<List<AuthSessionEntity>>

    @Query(
        """
        SELECT * FROM auth_sessions
        ORDER BY createdAtMillis DESC
        LIMIT :limit
        """
    )
    fun observeAllSessions(limit: Int = 200): Flow<List<AuthSessionEntity>>

    @Query(
        """
        SELECT * FROM auth_sessions
        WHERE dairyId = :dairyId
        ORDER BY createdAtMillis DESC
        LIMIT :limit
        """
    )
    fun observeSessionsForDairy(dairyId: Long, limit: Int = 200): Flow<List<AuthSessionEntity>>

    @Query(
        """
        SELECT * FROM auth_sessions
        WHERE actorRole = :actorRole AND actorId = :actorId AND isRevoked = 0
        ORDER BY lastActiveAtMillis DESC
        """
    )
    suspend fun getActiveSessionsForActor(actorRole: String, actorId: Long): List<AuthSessionEntity>

    @Query(
        """
        UPDATE auth_sessions
        SET isCurrentDevice = 0
        WHERE actorRole = :actorRole AND actorId = :actorId
        """
    )
    suspend fun clearCurrentDeviceFlagForActor(actorRole: String, actorId: Long)

    @Query(
        """
        UPDATE auth_sessions
        SET lastActiveAtMillis = :nowMillis
        WHERE sessionId = :sessionId AND isRevoked = 0
        """
    )
    suspend fun touchSessionActivity(sessionId: String, nowMillis: Long)

    @Query(
        """
        UPDATE auth_sessions
        SET isRevoked = 1,
            isCurrentDevice = 0,
            revokedAtMillis = :nowMillis,
            revokedReason = :reason
        WHERE sessionId = :sessionId AND isRevoked = 0
        """
    )
    suspend fun revokeSessionById(sessionId: String, nowMillis: Long, reason: String)

    @Query(
        """
        UPDATE auth_sessions
        SET isRevoked = 1,
            isCurrentDevice = 0,
            revokedAtMillis = :nowMillis,
            revokedReason = :reason
        WHERE actorRole = :actorRole AND actorId = :actorId AND isRevoked = 0
        """
    )
    suspend fun revokeAllSessionsForActor(actorRole: String, actorId: Long, nowMillis: Long, reason: String)

    @Query(
        """
        UPDATE auth_sessions
        SET isRevoked = 1,
            isCurrentDevice = 0,
            revokedAtMillis = :nowMillis,
            revokedReason = :reason
        WHERE actorRole = :actorRole AND actorId = :actorId
          AND sessionId != :keepSessionId AND isRevoked = 0
        """
    )
    suspend fun revokeOtherSessionsForActor(
        actorRole: String,
        actorId: Long,
        keepSessionId: String,
        nowMillis: Long,
        reason: String
    )

    @Query(
        """
        UPDATE auth_sessions
        SET isRevoked = 1,
            isCurrentDevice = 0,
            revokedAtMillis = :nowMillis,
            revokedReason = 'Session expired'
        WHERE isRevoked = 0 AND expiresAtMillis <= :nowMillis
        """
    )
    suspend fun expireOldSessions(nowMillis: Long)

    // --- Registered Devices ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDevice(device: RegisteredDeviceEntity)

    @Query("SELECT * FROM registered_devices WHERE deviceId = :deviceId LIMIT 1")
    suspend fun getDeviceById(deviceId: String): RegisteredDeviceEntity?

    @Query(
        """
        SELECT * FROM registered_devices
        WHERE actorRole = :actorRole AND actorId = :actorId
        ORDER BY lastSeenAtMillis DESC
        """
    )
    suspend fun getDevicesForActor(actorRole: String, actorId: Long): List<RegisteredDeviceEntity>

    @Query("SELECT * FROM registered_devices ORDER BY lastSeenAtMillis DESC LIMIT :limit")
    fun observeAllDevices(limit: Int = 200): Flow<List<RegisteredDeviceEntity>>

    @Query("SELECT * FROM registered_devices WHERE dairyId = :dairyId ORDER BY lastSeenAtMillis DESC LIMIT :limit")
    fun observeDevicesForDairy(dairyId: Long, limit: Int = 200): Flow<List<RegisteredDeviceEntity>>

    // --- Rate Limits ---
    @Query("SELECT * FROM rate_limit_buckets WHERE bucketKey = :bucketKey LIMIT 1")
    suspend fun getRateLimitBucket(bucketKey: String): RateLimitBucketEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRateLimitBucket(bucket: RateLimitBucketEntity)

    @Query("DELETE FROM rate_limit_buckets WHERE bucketKey = :bucketKey")
    suspend fun deleteRateLimitBucket(bucketKey: String)

    @Query("SELECT * FROM rate_limit_buckets WHERE lockedUntilMillis IS NOT NULL AND lockedUntilMillis > :nowMillis")
    fun observeActiveLockouts(nowMillis: Long): Flow<List<RateLimitBucketEntity>>

    // --- Restore History ---
    @Insert
    suspend fun insertRestoreHistory(entry: RestoreHistoryEntity): Long

    @Update
    suspend fun updateRestoreHistory(entry: RestoreHistoryEntity)

    @Query("SELECT * FROM restore_history ORDER BY restoredAtMillis DESC LIMIT :limit")
    fun observeRestoreHistory(limit: Int = 50): Flow<List<RestoreHistoryEntity>>

    @Query(
        """
        SELECT * FROM restore_history
        WHERE (:dairyId IS NULL OR dairyId = :dairyId OR dairyId IS NULL)
        ORDER BY restoredAtMillis DESC LIMIT :limit
        """
    )
    fun observeRestoreHistoryForScope(dairyId: Long?, limit: Int = 50): Flow<List<RestoreHistoryEntity>>
}
