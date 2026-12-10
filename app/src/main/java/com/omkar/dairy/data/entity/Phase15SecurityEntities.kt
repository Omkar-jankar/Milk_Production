package com.omkar.dairy.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "auth_sessions",
    indices = [
        Index(value = ["actorRole", "actorId"]),
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["deviceId"]),
        Index(value = ["isRevoked"]),
        Index(value = ["lastActiveAtMillis"])
    ]
)
data class AuthSessionEntity(
    @PrimaryKey
    val sessionId: String,
    val actorRole: String, // ADMIN, OWNER, CUSTOMER
    val actorId: Long,
    val ownerId: Long? = null,
    val dairyId: Long? = null,
    val actorLabel: String,
    val deviceId: String,
    val deviceName: String,
    @ColumnInfo(defaultValue = "1")
    val sessionVersion: Long = 1L,
    val createdAtMillis: Long,
    val lastActiveAtMillis: Long,
    val expiresAtMillis: Long,
    @ColumnInfo(defaultValue = "0")
    val isCurrentDevice: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val isRevoked: Boolean = false,
    val revokedAtMillis: Long? = null,
    val revokedReason: String? = null,
    @ColumnInfo(defaultValue = "0")
    val suspiciousFlag: Boolean = false,
    val suspiciousReason: String? = null
)

@Entity(
    tableName = "registered_devices",
    indices = [
        Index(value = ["actorRole", "actorId"]),
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["lastSeenAtMillis"])
    ]
)
data class RegisteredDeviceEntity(
    @PrimaryKey
    val deviceId: String,
    val actorRole: String,
    val actorId: Long,
    val ownerId: Long? = null,
    val dairyId: Long? = null,
    val deviceName: String,
    val deviceModel: String,
    val osVersion: String,
    @ColumnInfo(defaultValue = "1")
    val isTrusted: Boolean = true,
    val firstSeenAtMillis: Long,
    val lastSeenAtMillis: Long,
    @ColumnInfo(defaultValue = "1")
    val loginCount: Int = 1
)

@Entity(
    tableName = "rate_limit_buckets",
    indices = [
        Index(value = ["scopeType", "actorRole"]),
        Index(value = ["lockedUntilMillis"])
    ]
)
data class RateLimitBucketEntity(
    @PrimaryKey
    val bucketKey: String,
    val scopeType: String, // LOGIN, OTP_REQUEST, OTP_VERIFY
    val actorRole: String,
    val identifierHash: String,
    val dairyId: Long? = null,
    @ColumnInfo(defaultValue = "0")
    val attemptCount: Int = 0,
    val windowStartMillis: Long,
    val lockedUntilMillis: Long? = null,
    @ColumnInfo(defaultValue = "0")
    val lockoutEscalationLevel: Int = 0,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "restore_history",
    indices = [
        Index(value = ["restoredAtMillis"]),
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["status"])
    ]
)
data class RestoreHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val restoreId: Long = 0L,
    val backupId: String? = null,
    val sourceLocation: String, // LOCAL, GOOGLE_DRIVE, FIREBASE
    val fileName: String,
    @ColumnInfo(defaultValue = "1")
    val formatVersion: Int = 1,
    @ColumnInfo(defaultValue = "15")
    val schemaVersion: Int = 15,
    val status: String, // SUCCESS, FAILED, REJECTED_TAMPERED, CANCELLED
    @ColumnInfo(defaultValue = "0")
    val restoredRecordCount: Int = 0,
    val summaryText: String,
    val errorDetails: String? = null,
    val performedBy: String,
    val ownerId: Long? = null,
    val dairyId: Long? = null,
    val restoredAtMillis: Long
)
