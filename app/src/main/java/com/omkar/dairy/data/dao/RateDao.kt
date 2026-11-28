package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omkar.dairy.data.entity.RateAuditEntity
import com.omkar.dairy.data.entity.RateChartEntity
import com.omkar.dairy.data.entity.RateEntryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RateChartDao {

    @Query("SELECT * FROM rate_charts WHERE isDeleted = 0 ORDER BY milkType ASC, chartVersion DESC")
    fun observeAllCharts(): Flow<List<RateChartEntity>>

    @Query("SELECT * FROM rate_charts WHERE isDeleted = 0 AND milkType = :milkType ORDER BY chartVersion DESC")
    fun observeChartsByMilkType(milkType: String): Flow<List<RateChartEntity>>

    @Query("SELECT * FROM rate_charts WHERE rateChartId = :rateChartId LIMIT 1")
    fun observeChartById(rateChartId: Long): Flow<RateChartEntity?>

    @Query("SELECT * FROM rate_charts WHERE rateChartId = :rateChartId LIMIT 1")
    suspend fun getChartById(rateChartId: Long): RateChartEntity?

    @Query("SELECT * FROM rate_charts WHERE isDeleted = 0 AND milkType = :milkType ORDER BY chartVersion DESC")
    suspend fun getChartsByMilkType(milkType: String): List<RateChartEntity>

    @Query(
        """
        SELECT * FROM rate_charts
        WHERE isDeleted = 0
          AND milkType = :milkType
          AND status = 'ACTIVE'
          AND effectiveFrom <= :collectionDate
          AND (effectiveTo IS NULL OR effectiveTo >= :collectionDate)
        ORDER BY effectiveFrom DESC, chartVersion DESC
        """
    )
    suspend fun getActiveChartsForDate(milkType: String, collectionDate: String): List<RateChartEntity>

    @Query("SELECT * FROM rate_charts WHERE isDeleted = 0 AND milkType = :milkType AND status = 'ACTIVE' ORDER BY chartVersion DESC")
    suspend fun getActiveChartsByMilkType(milkType: String): List<RateChartEntity>

    @Query("SELECT COALESCE(MAX(chartVersion), 0) FROM rate_charts WHERE milkType = :milkType")
    suspend fun getMaxVersionForMilkType(milkType: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertChart(chart: RateChartEntity): Long

    @Update
    suspend fun updateChart(chart: RateChartEntity)

    @Query("UPDATE rate_charts SET isLockedUsed = 1 WHERE rateChartId = :rateChartId")
    suspend fun markChartLockedUsed(rateChartId: Long)

    @Query("DELETE FROM rate_charts WHERE rateChartId = :rateChartId")
    suspend fun deleteChartPermanently(rateChartId: Long)
}

@Dao
interface RateEntryDao {

    @Query("SELECT * FROM rate_entries ORDER BY rateChartId DESC, rateEntryId ASC")
    fun observeAllEntries(): Flow<List<RateEntryEntity>>

    @Query("SELECT * FROM rate_entries WHERE rateChartId = :rateChartId ORDER BY status ASC, fatValue ASC, fatMin ASC, snfValue ASC, snfMin ASC, rateEntryId ASC")
    fun observeEntriesByChartId(rateChartId: Long): Flow<List<RateEntryEntity>>

    @Query("SELECT * FROM rate_entries WHERE rateEntryId = :rateEntryId LIMIT 1")
    fun observeEntryById(rateEntryId: Long): Flow<RateEntryEntity?>

    @Query("SELECT * FROM rate_entries WHERE rateEntryId = :rateEntryId LIMIT 1")
    suspend fun getEntryById(rateEntryId: Long): RateEntryEntity?

    @Query("SELECT * FROM rate_entries WHERE rateChartId = :rateChartId ORDER BY rateEntryId ASC")
    suspend fun getEntriesByChartId(rateChartId: Long): List<RateEntryEntity>

    @Query("SELECT * FROM rate_entries WHERE rateChartId = :rateChartId AND status = 'ACTIVE' ORDER BY rateEntryId ASC")
    suspend fun getActiveEntriesByChartId(rateChartId: Long): List<RateEntryEntity>

    @Query("SELECT COUNT(*) FROM rate_entries WHERE rateChartId = :rateChartId AND status = 'ACTIVE'")
    suspend fun getActiveEntryCount(rateChartId: Long): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEntry(entry: RateEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEntries(entries: List<RateEntryEntity>)

    @Update
    suspend fun updateEntry(entry: RateEntryEntity)

    @Query("DELETE FROM rate_entries WHERE rateChartId = :rateChartId")
    suspend fun deleteEntriesByChartId(rateChartId: Long)
}

@Dao
interface RateAuditDao {

    @Query("SELECT * FROM rate_audits ORDER BY createdAt DESC, auditId DESC LIMIT :limit")
    fun observeRecentAudits(limit: Int = 100): Flow<List<RateAuditEntity>>

    @Query("SELECT * FROM rate_audits WHERE milkType = :milkType ORDER BY createdAt DESC, auditId DESC LIMIT :limit")
    fun observeAuditsByMilkType(milkType: String, limit: Int = 100): Flow<List<RateAuditEntity>>

    @Query("SELECT * FROM rate_audits WHERE rateChartId = :rateChartId ORDER BY createdAt DESC, auditId DESC LIMIT :limit")
    fun observeAuditsForChart(rateChartId: Long, limit: Int = 100): Flow<List<RateAuditEntity>>

    @Insert
    suspend fun insertAudit(audit: RateAuditEntity): Long
}
