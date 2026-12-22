package com.omkar.dairy.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "admin_accounts",
    indices = [
        Index(value = ["singletonGuard"], unique = true),
        Index(value = ["adminCode"], unique = true),
        Index(value = ["mobileNumber"], unique = true)
    ]
)
data class AdminAccountEntity(
    @PrimaryKey
    val adminId: Long = 1L,
    @ColumnInfo(defaultValue = "1")
    val singletonGuard: Int = 1,
    val adminCode: String = "ADM-001",
    val adminName: String,
    val mobileNumber: String,
    val email: String? = null,
    val passwordHash: String,
    @ColumnInfo(defaultValue = "0")
    val failedAttempts: Int = 0,
    val lockedUntilMillis: Long? = null,
    val lastLoginAt: Long? = null,
    @ColumnInfo(defaultValue = "1")
    val sessionVersion: Long = 1L,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "owner_sequences")
data class OwnerSequenceEntity(
    @PrimaryKey
    val seqId: Long = 1L,
    val lastNumber: Long = 0L
)

@Entity(
    tableName = "owner_subscriptions",
    foreignKeys = [
        ForeignKey(
            entity = OwnerEntity::class,
            parentColumns = ["ownerId"],
            childColumns = ["ownerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["ownerId"], unique = true),
        Index(value = ["paymentStatus"])
    ]
)
data class OwnerSubscriptionEntity(
    @PrimaryKey(autoGenerate = true)
    val subscriptionId: Long = 0L,
    val ownerId: Long,
    val planType: String, // MONTHLY, YEARLY, LIFETIME
    val validFrom: String, // ISO YYYY-MM-DD
    val validTill: String? = null,
    val paymentStatus: String, // PAID, PENDING, NOT_APPLICABLE
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "owner_auth_mappings",
    foreignKeys = [
        ForeignKey(
            entity = OwnerEntity::class,
            parentColumns = ["ownerId"],
            childColumns = ["ownerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["ownerId"], unique = true),
        Index(value = ["mobileNumber"], unique = true),
        Index(value = ["ownerCode"], unique = true),
        Index(value = ["tenantDairyId"]),
        Index(value = ["firebaseUid"])
    ]
)
data class OwnerAuthMappingEntity(
    @PrimaryKey(autoGenerate = true)
    val mappingId: Long = 0L,
    val ownerId: Long,
    val ownerCode: String,
    val dairyId: Long,
    val tenantDairyId: String,
    val mobileNumber: String,
    val accountStatus: String, // ACTIVE, INACTIVE, SUSPENDED
    val updatedAt: Long,
    val firebaseUid: String? = null
)

@Entity(
    tableName = "owner_otp_challenges",
    foreignKeys = [
        ForeignKey(
            entity = OwnerEntity::class,
            parentColumns = ["ownerId"],
            childColumns = ["ownerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["ownerId"]),
        Index(value = ["mobileNumber"])
    ]
)
data class OwnerOtpChallengeEntity(
    @PrimaryKey(autoGenerate = true)
    val challengeId: Long = 0L,
    val ownerId: Long,
    val mobileNumber: String,
    val otpHash: String,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    @ColumnInfo(defaultValue = "5")
    val attemptsRemaining: Int = 5,
    @ColumnInfo(defaultValue = "1")
    val resendCount: Int = 1,
    @ColumnInfo(defaultValue = "0")
    val isVerified: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val isConsumed: Boolean = false
)

@Entity(
    tableName = "admin_audit_logs",
    indices = [
        Index(value = ["adminId"]),
        Index(value = ["targetOwnerId"]),
        Index(value = ["createdAt"])
    ]
)
data class AdminAuditLogEntity(
    @PrimaryKey(autoGenerate = true)
    val auditId: Long = 0L,
    val adminId: Long,
    val actorCode: String,
    val action: String,
    val targetOwnerId: Long? = null,
    val targetOwnerCode: String? = null,
    val details: String,
    val createdAt: Long
)
