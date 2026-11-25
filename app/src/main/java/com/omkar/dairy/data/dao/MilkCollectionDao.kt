package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.MilkCollectionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MilkCollectionDao {

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE collectionDate = :collectionDate
        ORDER BY createdAt DESC, collectionId DESC
        """
    )
    fun observeCollectionsForDate(collectionDate: String): Flow<List<MilkCollectionEntity>>

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE (:startDate = '' OR collectionDate >= :startDate)
          AND (:endDate = '' OR collectionDate <= :endDate)
          AND (:sessionFilter = 'ALL' OR session = :sessionFilter)
          AND (:milkTypeFilter = 'ALL' OR milkType = :milkTypeFilter)
          AND (:rateStatusFilter = 'ALL' OR rateStatus = :rateStatusFilter)
          AND (:customerIdFilter = 0 OR customerId = :customerIdFilter)
          AND (
            :query = ''
            OR customerNameSnapshot LIKE '%' || :query || '%' COLLATE NOCASE
            OR customerCodeSnapshot LIKE '%' || :query || '%' COLLATE NOCASE
            OR mobileNumberSnapshot LIKE '%' || :query || '%'
          )
        ORDER BY collectionDate DESC, createdAt DESC, collectionId DESC
        LIMIT :limit
        """
    )
    fun observeHistoryCollections(
        startDate: String,
        endDate: String,
        sessionFilter: String,
        milkTypeFilter: String,
        rateStatusFilter: String,
        customerIdFilter: Long,
        query: String,
        limit: Int
    ): Flow<List<MilkCollectionEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM milk_collections
        WHERE (:startDate = '' OR collectionDate >= :startDate)
          AND (:endDate = '' OR collectionDate <= :endDate)
          AND (:sessionFilter = 'ALL' OR session = :sessionFilter)
          AND (:milkTypeFilter = 'ALL' OR milkType = :milkTypeFilter)
          AND (:rateStatusFilter = 'ALL' OR rateStatus = :rateStatusFilter)
          AND (:customerIdFilter = 0 OR customerId = :customerIdFilter)
          AND (
            :query = ''
            OR customerNameSnapshot LIKE '%' || :query || '%' COLLATE NOCASE
            OR customerCodeSnapshot LIKE '%' || :query || '%' COLLATE NOCASE
            OR mobileNumberSnapshot LIKE '%' || :query || '%'
          )
        """
    )
    fun observeHistoryCount(
        startDate: String,
        endDate: String,
        sessionFilter: String,
        milkTypeFilter: String,
        rateStatusFilter: String,
        customerIdFilter: Long,
        query: String
    ): Flow<Int>

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE (:startDate = '' OR collectionDate >= :startDate)
          AND (:endDate = '' OR collectionDate <= :endDate)
          AND (:sessionFilter = 'ALL' OR session = :sessionFilter)
          AND (:milkTypeFilter = 'ALL' OR milkType = :milkTypeFilter)
          AND (:rateStatusFilter = 'ALL' OR rateStatus = :rateStatusFilter)
          AND (:customerIdFilter = 0 OR customerId = :customerIdFilter)
          AND (
            :query = ''
            OR customerNameSnapshot LIKE '%' || :query || '%' COLLATE NOCASE
            OR customerCodeSnapshot LIKE '%' || :query || '%' COLLATE NOCASE
            OR mobileNumberSnapshot LIKE '%' || :query || '%'
          )
        ORDER BY collectionDate DESC, createdAt DESC
        """
    )
    fun observeCollectionsForSummary(
        startDate: String,
        endDate: String,
        sessionFilter: String,
        milkTypeFilter: String,
        rateStatusFilter: String,
        customerIdFilter: Long,
        query: String
    ): Flow<List<MilkCollectionEntity>>

    @Query("SELECT * FROM milk_collections WHERE collectionId = :collectionId LIMIT 1")
    fun observeById(collectionId: Long): Flow<MilkCollectionEntity?>

    @Query("SELECT * FROM milk_collections WHERE collectionId = :collectionId LIMIT 1")
    suspend fun getById(collectionId: Long): MilkCollectionEntity?

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE customerId = :customerId
          AND collectionDate = :collectionDate
          AND session = :session
          AND milkType = :milkType
        LIMIT 1
        """
    )
    suspend fun findDuplicate(
        customerId: Long,
        collectionDate: String,
        session: String,
        milkType: String
    ): MilkCollectionEntity?

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE customerId = :customerId
          AND collectionDate = :collectionDate
          AND session = :session
          AND milkType = :milkType
          AND collectionId != :excludeCollectionId
        LIMIT 1
        """
    )
    suspend fun findDuplicateExcludingId(
        customerId: Long,
        collectionDate: String,
        session: String,
        milkType: String,
        excludeCollectionId: Long
    ): MilkCollectionEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MilkCollectionEntity): Long

    @Update
    suspend fun update(entity: MilkCollectionEntity)
}
