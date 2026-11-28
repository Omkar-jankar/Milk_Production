package com.omkar.dairy.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.omkar.dairy.data.entity.BackupRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BackupDao {
    @Query("SELECT * FROM backups ORDER BY createdAtMillis DESC")
    fun observeAllBackups(): Flow<List<BackupRecordEntity>>

    @Query("SELECT * FROM backups WHERE status = 'SUCCESSFUL' ORDER BY createdAtMillis DESC LIMIT 1")
    fun observeLatestSuccessfulBackup(): Flow<BackupRecordEntity?>

    @Query("SELECT * FROM backups WHERE status IN ('PENDING', 'IN_PROGRESS') ORDER BY createdAtMillis DESC")
    fun observePendingBackups(): Flow<List<BackupRecordEntity>>

    @Query("SELECT * FROM backups ORDER BY createdAtMillis DESC LIMIT 1")
    fun observeLatestBackup(): Flow<BackupRecordEntity?>

    @Query("SELECT * FROM backups WHERE backupId = :backupId LIMIT 1")
    suspend fun getBackupById(backupId: String): BackupRecordEntity?

    @Query("SELECT * FROM backups WHERE status = 'SUCCESSFUL' ORDER BY createdAtMillis DESC LIMIT 1")
    suspend fun getLatestSuccessfulBackup(): BackupRecordEntity?

    @Query("SELECT * FROM backups WHERE status IN ('PENDING', 'FAILED') AND location != 'LOCAL' ORDER BY createdAtMillis ASC")
    suspend fun getPendingCloudBackups(): List<BackupRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBackup(record: BackupRecordEntity)

    @Query(
        """
        UPDATE backups
        SET status = :status,
            fileSizeBytes = :fileSizeBytes,
            remoteFileId = COALESCE(:remoteFileId, remoteFileId),
            localUriOrPath = COALESCE(:localUriOrPath, localUriOrPath),
            errorDetails = :errorDetails,
            updatedAtMillis = :updatedAtMillis
        WHERE backupId = :backupId
        """
    )
    suspend fun updateBackupStatus(
        backupId: String,
        status: String,
        fileSizeBytes: Long,
        remoteFileId: String?,
        localUriOrPath: String?,
        errorDetails: String?,
        updatedAtMillis: Long
    )
}
