package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.OwnerEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OwnerDao {
    @Query("SELECT * FROM owners ORDER BY ownerId ASC LIMIT 1")
    fun observeOwner(): Flow<OwnerEntity?>

    @Query("SELECT * FROM owners WHERE ownerId = :ownerId LIMIT 1")
    fun observeOwnerById(ownerId: Long): Flow<OwnerEntity?>

    @Query("SELECT * FROM owners ORDER BY ownerId DESC")
    fun observeAllOwners(): Flow<List<OwnerEntity>>

    @Query("SELECT * FROM owners ORDER BY ownerId ASC LIMIT 1")
    suspend fun getOwner(): OwnerEntity?

    @Query("SELECT * FROM owners WHERE ownerId = :ownerId LIMIT 1")
    suspend fun getOwnerById(ownerId: Long): OwnerEntity?

    @Query("SELECT COUNT(*) FROM owners")
    suspend fun getOwnerCount(): Int

    @Query("SELECT COALESCE(MAX(ownerId), 0) FROM owners")
    suspend fun getMaxOwnerId(): Long

    @Query("SELECT COUNT(*) FROM owners WHERE ownerCode = :ownerCode")
    suspend fun countByOwnerCode(ownerCode: String): Int

    @Query("SELECT * FROM owners WHERE mobileNumber = :mobileNumber LIMIT 1")
    suspend fun getOwnerByMobile(mobileNumber: String): OwnerEntity?

    @Query(
        """
        SELECT * FROM owners
        WHERE mobileNumber = :normalizedMobile OR ownerCode = :codeIdentifier COLLATE NOCASE
        LIMIT 1
        """
    )
    suspend fun findByIdentifier(normalizedMobile: String, codeIdentifier: String): OwnerEntity?

    @Query("SELECT * FROM owners WHERE mobileNumber = :mobileNumber AND ownerId != :excludeOwnerId LIMIT 1")
    suspend fun getOwnerByMobileExcludingId(mobileNumber: String, excludeOwnerId: Long): OwnerEntity?

    @Query("SELECT * FROM owners WHERE firebaseUid = :firebaseUid LIMIT 1")
    suspend fun getOwnerByFirebaseUid(firebaseUid: String): OwnerEntity?

    @Query("SELECT * FROM owners WHERE ownerCode = :ownerCode COLLATE NOCASE LIMIT 1")
    suspend fun getOwnerByCode(ownerCode: String): OwnerEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOwner(owner: OwnerEntity): Long

    @Update
    suspend fun updateOwner(owner: OwnerEntity)

    @Query("DELETE FROM owners WHERE ownerId = :ownerId")
    suspend fun deleteOwnerById(ownerId: Long)
}

@Dao
interface DairyProfileDao {
    @Query("SELECT * FROM dairy_profiles ORDER BY dairyId ASC LIMIT 1")
    fun observeDairyProfile(): Flow<DairyProfileEntity?>

    @Query("SELECT * FROM dairy_profiles WHERE ownerId = :ownerId LIMIT 1")
    fun observeDairyProfileByOwnerId(ownerId: Long): Flow<DairyProfileEntity?>

    @Query("SELECT * FROM dairy_profiles")
    fun observeAllDairyProfiles(): Flow<List<DairyProfileEntity>>

    @Query("SELECT * FROM dairy_profiles ORDER BY dairyId ASC LIMIT 1")
    suspend fun getDairyProfile(): DairyProfileEntity?

    @Query("SELECT * FROM dairy_profiles WHERE ownerId = :ownerId LIMIT 1")
    suspend fun getDairyProfileByOwnerId(ownerId: Long): DairyProfileEntity?

    @Query("SELECT COUNT(*) FROM dairy_profiles")
    suspend fun getDairyProfileCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDairyProfile(profile: DairyProfileEntity): Long

    @Query("DELETE FROM dairy_profiles WHERE ownerId = :ownerId")
    suspend fun deleteByOwnerId(ownerId: Long)
}

@Dao
interface AppSettingsDao {
    @Query("SELECT * FROM app_settings WHERE settingId = 1 LIMIT 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE settingId = 1 LIMIT 1")
    suspend fun getSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AppSettingsEntity)
}

@Dao
interface ApplicationActivityDao {
    @Query("SELECT * FROM application_activities ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecentActivities(limit: Int = 30): Flow<List<ApplicationActivityEntity>>

    @Query("SELECT * FROM application_activities WHERE customerId = :customerId ORDER BY createdAt DESC LIMIT :limit")
    fun observeCustomerActivities(customerId: Long, limit: Int = 30): Flow<List<ApplicationActivityEntity>>

    @Query("SELECT * FROM application_activities WHERE collectionId = :collectionId ORDER BY createdAt DESC LIMIT :limit")
    fun observeCollectionActivities(collectionId: Long, limit: Int = 50): Flow<List<ApplicationActivityEntity>>

    @Insert
    suspend fun insertActivity(activity: ApplicationActivityEntity): Long
}

data class TodayCollectionRow(
    val cowMilkLiters: Double,
    val buffaloMilkLiters: Double,
    val morningLiters: Double,
    val eveningLiters: Double
)

@Dao
interface DashboardStatsDao {
    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN milkType = 'COW' THEN liters ELSE 0.0 END), 0.0) AS cowMilkLiters,
            COALESCE(SUM(CASE WHEN milkType = 'BUFFALO' THEN liters ELSE 0.0 END), 0.0) AS buffaloMilkLiters,
            COALESCE(SUM(CASE WHEN session = 'MORNING' THEN liters ELSE 0.0 END), 0.0) AS morningLiters,
            COALESCE(SUM(CASE WHEN session = 'EVENING' THEN liters ELSE 0.0 END), 0.0) AS eveningLiters
        FROM milk_collections
        WHERE isDeleted = 0
          AND isReversed = 0
          AND collectionDate = :todayDate
        """
    )
    fun observeTodayCollection(todayDate: String): Flow<TodayCollectionRow>

    @Query("SELECT COUNT(*) FROM customers WHERE isDeleted = 0 AND status = 'ACTIVE'")
    fun observeActiveProducerCount(): Flow<Int>
}
