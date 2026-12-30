package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.AttendanceReportData
import com.omkar.dairy.domain.model.CollectionFilterQuery
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CollectionSummary
import com.omkar.dairy.domain.model.CustomerAttendanceSummary
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.rate.RateLookupResult
import kotlinx.coroutines.flow.Flow

interface MilkCollectionRepository {
    fun observeCollectionsForDate(dateIso: String): Flow<List<MilkCollection>>
    fun observeSummaryForDate(dateIso: String): Flow<CollectionSummary>
    fun observeHistoryCollections(query: CollectionFilterQuery): Flow<List<MilkCollection>>
    fun observeHistoryCount(query: CollectionFilterQuery): Flow<Int>
    fun observeSummaryForQuery(query: CollectionFilterQuery): Flow<CollectionSummary>
    fun observeCollectionById(collectionId: Long): Flow<MilkCollection?>
    fun observeCollectionActivities(collectionId: Long, limit: Int = 50): Flow<List<ActivityLogItem>>

    suspend fun getCollectionById(collectionId: Long): MilkCollection?
    suspend fun previewRate(
        collectionDate: String,
        session: CollectionSession,
        milkType: MilkType,
        fat: Double,
        snf: Double
    ): RateLookupResult

    suspend fun saveCollection(
        customerId: Long,
        collectionDate: String,
        session: CollectionSession,
        milkType: MilkType,
        liters: Double,
        fat: Double,
        snf: Double
    ): CollectionResult<MilkCollection>

    suspend fun updateCollection(
        collectionId: Long,
        customerId: Long,
        collectionDate: String,
        session: CollectionSession,
        milkType: MilkType,
        liters: Double,
        fat: Double,
        snf: Double
    ): CollectionResult<MilkCollection>

    suspend fun softDeletePendingCollection(
        collectionId: Long,
        reason: String
    ): CollectionResult<Unit>

    suspend fun softDeleteCollection(
        collectionId: Long,
        reason: String
    ): CollectionResult<Unit>

    suspend fun softDeleteCollectionsBulk(
        collectionIds: List<Long>,
        reason: String
    ): CollectionResult<Int>

    fun observeAttendanceForDate(dateIso: String): Flow<CustomerAttendanceSummary>

    suspend fun getAttendanceForDate(dateIso: String): CustomerAttendanceSummary

    suspend fun getAttendanceReport(
        startDate: String,
        endDate: String
    ): AttendanceReportData

    suspend fun getRecentValidCollectionsForVariation(
        customerId: Long,
        milkType: MilkType,
        excludeCollectionId: Long = 0L,
        limit: Int = 10
    ): List<MilkCollection>

    suspend fun reverseOrCorrectCollection(
        collectionId: Long,
        reason: String,
        correctedLiters: Double? = null,
        correctedFat: Double? = null,
        correctedSnf: Double? = null
    ): CollectionResult<MilkCollection>
}
