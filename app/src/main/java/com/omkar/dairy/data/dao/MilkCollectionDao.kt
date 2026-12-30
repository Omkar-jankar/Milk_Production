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
        WHERE isDeleted = 0
          AND collectionDate = :collectionDate
        ORDER BY createdAt DESC, collectionId DESC
        """
    )
    fun observeCollectionsForDate(collectionDate: String): Flow<List<MilkCollectionEntity>>

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE isDeleted = 0
          AND isReversed = 0
          AND collectionDate = :collectionDate
        ORDER BY customerId ASC, session ASC
        """
    )
    fun observeValidCollectionsForDate(collectionDate: String): Flow<List<MilkCollectionEntity>>

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE isDeleted = 0
          AND isReversed = 0
          AND collectionDate = :collectionDate
        ORDER BY customerId ASC, session ASC
        """
    )
    suspend fun getValidCollectionsForDate(collectionDate: String): List<MilkCollectionEntity>

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE isDeleted = 0
          AND isReversed = 0
          AND collectionDate >= :startDate
          AND collectionDate <= :endDate
        ORDER BY collectionDate ASC, customerId ASC, session ASC
        """
    )
    suspend fun getValidCollectionsBetween(startDate: String, endDate: String): List<MilkCollectionEntity>

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE isDeleted = 0
          AND (:startDate = '' OR collectionDate >= :startDate)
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
        WHERE isDeleted = 0
          AND (:startDate = '' OR collectionDate >= :startDate)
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
        WHERE isDeleted = 0
          AND isReversed = 0
          AND (:startDate = '' OR collectionDate >= :startDate)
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
        WHERE isDeleted = 0
          AND isReversed = 0
          AND customerId = :customerId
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
        WHERE isDeleted = 0
          AND isReversed = 0
          AND customerId = :customerId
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

    @Query("SELECT * FROM milk_collections WHERE isDeleted = 0 AND isReversed = 0 AND rateStatus = 'PENDING' ORDER BY collectionDate DESC, createdAt DESC, collectionId DESC")
    fun observePendingCollections(): Flow<List<MilkCollectionEntity>>

    @Query("SELECT COUNT(*) FROM milk_collections WHERE isDeleted = 0 AND isReversed = 0 AND rateStatus = 'PENDING'")
    fun observePendingCollectionsCount(): Flow<Int>

    @Query("SELECT * FROM milk_collections WHERE isDeleted = 0 AND isReversed = 0 AND collectionId IN (:collectionIds) AND rateStatus = 'PENDING'")
    suspend fun getPendingCollectionsByIds(collectionIds: List<Long>): List<MilkCollectionEntity>

    @Query("SELECT COUNT(*) FROM milk_collections WHERE rateSourceId LIKE :chartSourcePrefix || '%'")
    suspend fun countCollectionsUsingRateChart(chartSourcePrefix: String): Int

    @Query("SELECT * FROM milk_collections WHERE isDeleted = 0 ORDER BY collectionDate DESC, createdAt DESC, collectionId DESC")
    fun observeAllCollections(): Flow<List<MilkCollectionEntity>>

    @Query("SELECT * FROM milk_collections WHERE isDeleted = 0 AND customerId = :customerId ORDER BY collectionDate DESC, createdAt DESC, collectionId DESC")
    fun observeCollectionsForCustomer(customerId: Long): Flow<List<MilkCollectionEntity>>

    @Query("SELECT COUNT(*) FROM receipts WHERE receiptType = 'MILK_COLLECTION' AND sourceTransactionId = :collectionId")
    suspend fun countReceiptsForCollection(collectionId: Long): Int

    @Query(
        """
        SELECT * FROM milk_collections
        WHERE isDeleted = 0
          AND isReversed = 0
          AND customerId = :customerId
          AND milkType = :milkType
          AND (:excludeCollectionId <= 0 OR collectionId != :excludeCollectionId)
        ORDER BY collectionDate DESC, createdAt DESC, collectionId DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentValidCollectionsForCustomerAndMilkType(
        customerId: Long,
        milkType: String,
        excludeCollectionId: Long = 0L,
        limit: Int = 10
    ): List<MilkCollectionEntity>

    @Query("DELETE FROM milk_collections WHERE collectionId = :collectionId")
    suspend fun deletePermanently(collectionId: Long)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: MilkCollectionEntity): Long

    @Update
    suspend fun update(entity: MilkCollectionEntity)
}
