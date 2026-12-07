package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.CustomerAuditLogEntity
import com.omkar.dairy.data.entity.CustomerAuthMappingEntity
import com.omkar.dairy.data.entity.CustomerOtpChallengeEntity
import com.omkar.dairy.data.entity.GlobalMobileRegistryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface GlobalMobileRegistryDao {
    @Query("SELECT * FROM global_mobile_registry WHERE normalizedMobile = :normalizedMobile LIMIT 1")
    suspend fun getByMobile(normalizedMobile: String): GlobalMobileRegistryEntity?

    @Query("SELECT * FROM global_mobile_registry WHERE ownerRole = :ownerRole AND actorId = :actorId")
    suspend fun getByActor(ownerRole: String, actorId: Long): List<GlobalMobileRegistryEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: GlobalMobileRegistryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: GlobalMobileRegistryEntity)

    @Query("DELETE FROM global_mobile_registry WHERE normalizedMobile = :normalizedMobile")
    suspend fun deleteByMobile(normalizedMobile: String)

    @Query("DELETE FROM global_mobile_registry WHERE ownerRole = :ownerRole AND actorId = :actorId")
    suspend fun deleteByActor(ownerRole: String, actorId: Long)
}

@Dao
interface CustomerAuthMappingDao {
    @Query("SELECT * FROM customer_auth_mappings WHERE customerId = :customerId LIMIT 1")
    fun observeByCustomerId(customerId: Long): Flow<CustomerAuthMappingEntity?>

    @Query("SELECT * FROM customer_auth_mappings WHERE customerId = :customerId LIMIT 1")
    suspend fun getByCustomerId(customerId: Long): CustomerAuthMappingEntity?

    @Query("SELECT * FROM customer_auth_mappings WHERE normalizedMobileNumber = :normalizedMobile LIMIT 1")
    suspend fun getByMobile(normalizedMobile: String): CustomerAuthMappingEntity?

    @Query("SELECT * FROM customer_auth_mappings WHERE ownerId = :ownerId ORDER BY updatedAt DESC")
    fun observeByOwnerId(ownerId: Long): Flow<List<CustomerAuthMappingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMapping(mapping: CustomerAuthMappingEntity): Long

    @Query("UPDATE customer_auth_mappings SET dairyNameSnapshot = :dairyName, updatedAt = :updatedAt WHERE ownerId = :ownerId")
    suspend fun updateDairyNameForOwner(ownerId: Long, dairyName: String, updatedAt: Long)

    @Query("DELETE FROM customer_auth_mappings WHERE customerId = :customerId")
    suspend fun deleteByCustomerId(customerId: Long)
}

@Dao
interface CustomerOtpChallengeDao {
    @Query(
        """
        SELECT * FROM customer_otp_challenges
        WHERE mobileNumber = :mobileNumber AND isConsumed = 0
        ORDER BY createdAtMillis DESC
        LIMIT 1
        """
    )
    suspend fun getLatestActiveChallenge(mobileNumber: String): CustomerOtpChallengeEntity?

    @Query("UPDATE customer_otp_challenges SET isConsumed = 1 WHERE customerId = :customerId AND isConsumed = 0")
    suspend fun invalidateActiveChallengesForCustomer(customerId: Long)

    @Insert
    suspend fun insertChallenge(challenge: CustomerOtpChallengeEntity): Long

    @Update
    suspend fun updateChallenge(challenge: CustomerOtpChallengeEntity)

    @Query("DELETE FROM customer_otp_challenges WHERE customerId = :customerId")
    suspend fun deleteByCustomerId(customerId: Long)
}

@Dao
interface CustomerAuditLogDao {
    @Query("SELECT * FROM customer_audit_logs WHERE customerId = :customerId ORDER BY createdAt DESC, auditId DESC LIMIT :limit")
    fun observeForCustomer(customerId: Long, limit: Int = 50): Flow<List<CustomerAuditLogEntity>>

    @Query("SELECT * FROM customer_audit_logs WHERE ownerId = :ownerId ORDER BY createdAt DESC, auditId DESC LIMIT :limit")
    fun observeForOwner(ownerId: Long, limit: Int = 100): Flow<List<CustomerAuditLogEntity>>

    @Insert
    suspend fun insertLog(log: CustomerAuditLogEntity): Long

    @Query("DELETE FROM customer_audit_logs WHERE customerId = :customerId")
    suspend fun deleteByCustomerId(customerId: Long)
}
