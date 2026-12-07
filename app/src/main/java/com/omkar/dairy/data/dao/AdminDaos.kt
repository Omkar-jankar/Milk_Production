package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.AdminAccountEntity
import com.omkar.dairy.data.entity.AdminAuditLogEntity
import com.omkar.dairy.data.entity.OwnerAuthMappingEntity
import com.omkar.dairy.data.entity.OwnerOtpChallengeEntity
import com.omkar.dairy.data.entity.OwnerSequenceEntity
import com.omkar.dairy.data.entity.OwnerSubscriptionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AdminAccountDao {
    @Query("SELECT * FROM admin_accounts WHERE singletonGuard = 1 LIMIT 1")
    fun observeAdmin(): Flow<AdminAccountEntity?>

    @Query("SELECT * FROM admin_accounts WHERE singletonGuard = 1 LIMIT 1")
    suspend fun getAdmin(): AdminAccountEntity?

    @Query("SELECT COUNT(*) FROM admin_accounts")
    suspend fun getAdminCount(): Int

    @Query("SELECT COUNT(*) > 0 FROM admin_accounts")
    fun observeIsAdminInitialized(): Flow<Boolean>

    @Query(
        """
        SELECT * FROM admin_accounts
        WHERE mobileNumber = :identifier OR adminCode = :identifier COLLATE NOCASE
        LIMIT 1
        """
    )
    suspend fun findByIdentifier(identifier: String): AdminAccountEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAdmin(admin: AdminAccountEntity): Long

    @Update
    suspend fun updateAdmin(admin: AdminAccountEntity)
}

@Dao
interface OwnerSequenceDao {
    @Query("SELECT * FROM owner_sequences WHERE seqId = 1 LIMIT 1")
    suspend fun getSequence(): OwnerSequenceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSequence(seq: OwnerSequenceEntity)
}

@Dao
interface OwnerSubscriptionDao {
    @Query("SELECT * FROM owner_subscriptions")
    fun observeAllSubscriptions(): Flow<List<OwnerSubscriptionEntity>>

    @Query("SELECT * FROM owner_subscriptions WHERE ownerId = :ownerId LIMIT 1")
    suspend fun getByOwnerId(ownerId: Long): OwnerSubscriptionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubscription(subscription: OwnerSubscriptionEntity): Long

    @Query("DELETE FROM owner_subscriptions WHERE ownerId = :ownerId")
    suspend fun deleteByOwnerId(ownerId: Long)
}

@Dao
interface OwnerAuthMappingDao {
    @Query("SELECT * FROM owner_auth_mappings WHERE mobileNumber = :mobileNumber LIMIT 1")
    suspend fun getByMobile(mobileNumber: String): OwnerAuthMappingEntity?

    @Query("SELECT * FROM owner_auth_mappings WHERE ownerId = :ownerId LIMIT 1")
    suspend fun getByOwnerId(ownerId: Long): OwnerAuthMappingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMapping(mapping: OwnerAuthMappingEntity): Long

    @Query("DELETE FROM owner_auth_mappings WHERE ownerId = :ownerId")
    suspend fun deleteByOwnerId(ownerId: Long)
}

@Dao
interface OwnerOtpChallengeDao {
    @Query(
        """
        SELECT * FROM owner_otp_challenges
        WHERE mobileNumber = :mobileNumber AND isConsumed = 0
        ORDER BY createdAtMillis DESC
        LIMIT 1
        """
    )
    suspend fun getLatestActiveChallenge(mobileNumber: String): OwnerOtpChallengeEntity?

    @Query("UPDATE owner_otp_challenges SET isConsumed = 1 WHERE ownerId = :ownerId AND isConsumed = 0")
    suspend fun invalidateActiveChallengesForOwner(ownerId: Long)

    @Insert
    suspend fun insertChallenge(challenge: OwnerOtpChallengeEntity): Long

    @Update
    suspend fun updateChallenge(challenge: OwnerOtpChallengeEntity)

    @Query("DELETE FROM owner_otp_challenges WHERE ownerId = :ownerId")
    suspend fun deleteByOwnerId(ownerId: Long)
}

@Dao
interface AdminAuditLogDao {
    @Query("SELECT * FROM admin_audit_logs ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 50): Flow<List<AdminAuditLogEntity>>

    @Insert
    suspend fun insertLog(log: AdminAuditLogEntity): Long
}
