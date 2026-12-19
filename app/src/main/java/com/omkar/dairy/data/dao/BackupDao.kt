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

    @Query("SELECT * FROM backups WHERE fileName LIKE :filePrefix || '%' ORDER BY createdAtMillis DESC")
    fun observeBackupsForPrefix(filePrefix: String): Flow<List<BackupRecordEntity>>

    @Query("SELECT * FROM backups WHERE status = 'SUCCESSFUL' ORDER BY createdAtMillis DESC LIMIT 1")
    fun observeLatestSuccessfulBackup(): Flow<BackupRecordEntity?>

    @Query("SELECT * FROM backups WHERE status = 'SUCCESSFUL' AND fileName LIKE :filePrefix || '%' ORDER BY createdAtMillis DESC LIMIT 1")
    fun observeLatestSuccessfulBackupForPrefix(filePrefix: String): Flow<BackupRecordEntity?>

    @Query("SELECT * FROM backups WHERE status IN ('PENDING', 'IN_PROGRESS') ORDER BY createdAtMillis DESC")
    fun observePendingBackups(): Flow<List<BackupRecordEntity>>

    @Query("SELECT * FROM backups WHERE status IN ('PENDING', 'IN_PROGRESS') AND fileName LIKE :filePrefix || '%' ORDER BY createdAtMillis DESC")
    fun observePendingBackupsForPrefix(filePrefix: String): Flow<List<BackupRecordEntity>>

    @Query("SELECT * FROM backups ORDER BY createdAtMillis DESC LIMIT 1")
    fun observeLatestBackup(): Flow<BackupRecordEntity?>

    @Query("SELECT * FROM backups WHERE backupId = :backupId LIMIT 1")
    suspend fun getBackupById(backupId: String): BackupRecordEntity?

    @Query("SELECT * FROM backups WHERE status = 'SUCCESSFUL' ORDER BY createdAtMillis DESC LIMIT 1")
    suspend fun getLatestSuccessfulBackup(): BackupRecordEntity?

    @Query("SELECT * FROM backups WHERE status = 'SUCCESSFUL' AND fileName LIKE :filePrefix || '%' ORDER BY createdAtMillis DESC LIMIT 1")
    suspend fun getLatestSuccessfulBackupForPrefix(filePrefix: String): BackupRecordEntity?

    @Query("SELECT * FROM backups WHERE status IN ('PENDING', 'FAILED') AND location != 'LOCAL' ORDER BY createdAtMillis ASC")
    suspend fun getPendingCloudBackups(): List<BackupRecordEntity>

    @Query("SELECT * FROM backups WHERE status IN ('PENDING', 'FAILED') AND location != 'LOCAL' AND fileName LIKE :filePrefix || '%' ORDER BY createdAtMillis ASC")
    suspend fun getPendingCloudBackupsForPrefix(filePrefix: String): List<BackupRecordEntity>

    @Query(
        """
        SELECT * FROM backups
        WHERE location = :location
          AND sha256Checksum = :sha256Checksum
          AND status = 'SUCCESSFUL'
          AND remoteFileId IS NOT NULL
          AND remoteFileId != ''
          AND fileName LIKE :filePrefix || '%'
        ORDER BY createdAtMillis DESC
        LIMIT 1
        """
    )
    suspend fun findUploadedDuplicate(
        location: String,
        sha256Checksum: String,
        filePrefix: String
    ): BackupRecordEntity?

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
