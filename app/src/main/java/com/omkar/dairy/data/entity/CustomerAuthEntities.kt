package com.omkar.dairy.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "global_mobile_registry",
    indices = [
        Index(value = ["ownerRole", "actorId"])
    ]
)
data class GlobalMobileRegistryEntity(
    @PrimaryKey
    val normalizedMobile: String,
    val ownerRole: String, // ADMIN, OWNER, CUSTOMER
    val actorId: Long,
    val ownerId: Long? = null,
    val dairyId: Long? = null,
    val updatedAt: Long
)

@Entity(
    tableName = "customer_auth_mappings",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["customerId"], unique = true),
        Index(value = ["normalizedMobileNumber"], unique = true),
        Index(value = ["customerCode"], unique = true),
        Index(value = ["ownerId"]),
        Index(value = ["dairyId"]),
        Index(value = ["accountStatus"])
    ]
)
data class CustomerAuthMappingEntity(
    @PrimaryKey(autoGenerate = true)
    val mappingId: Long = 0L,
    val customerId: Long,
    val ownerId: Long,
    val dairyId: Long,
    val customerCode: String,
    val dairyNameSnapshot: String,
    val normalizedMobileNumber: String,
    val passwordHash: String,
    val accountStatus: String, // ACTIVE, INACTIVE
    @ColumnInfo(defaultValue = "1")
    val loginEnabled: Boolean = true,
    @ColumnInfo(defaultValue = "0")
    val failedLoginAttempts: Int = 0,
    val lockedUntilMillis: Long? = null,
    val lastLoginAt: Long? = null,
    @ColumnInfo(defaultValue = "1")
    val sessionVersion: Long = 1L,
    val authUid: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "customer_otp_challenges",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["customerId"]),
        Index(value = ["mobileNumber"])
    ]
)
data class CustomerOtpChallengeEntity(
    @PrimaryKey(autoGenerate = true)
    val challengeId: Long = 0L,
    val customerId: Long,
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
    tableName = "customer_audit_logs",
    indices = [
        Index(value = ["customerId"]),
        Index(value = ["ownerId"]),
        Index(value = ["createdAt"])
    ]
)
data class CustomerAuditLogEntity(
    @PrimaryKey(autoGenerate = true)
    val auditId: Long = 0L,
    val customerId: Long,
    val customerCode: String,
    val ownerId: Long,
    val dairyId: Long,
    val actorRole: String, // OWNER, CUSTOMER, ADMIN, SYSTEM
    val actorId: Long,
    val action: String,
    val details: String,
    val createdAt: Long
)
