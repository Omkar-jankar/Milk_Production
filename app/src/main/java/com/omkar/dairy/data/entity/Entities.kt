package com.omkar.dairy.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "owners",
    indices = [
        Index(value = ["mobileNumber"], unique = true)
    ]
)
data class OwnerEntity(
    @PrimaryKey(autoGenerate = true)
    val ownerId: Long = 0L,
    val ownerName: String,
    val mobileNumber: String,
    val email: String? = null,
    val passwordHash: String,
    val recoveryKeyHash: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "dairy_profiles",
    foreignKeys = [
        ForeignKey(
            entity = OwnerEntity::class,
            parentColumns = ["ownerId"],
            childColumns = ["ownerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["ownerId"], unique = true)
    ]
)
data class DairyProfileEntity(
    @PrimaryKey
    val dairyId: Long = 1L,
    val ownerId: Long,
    val dairyName: String,
    val dairyCode: String? = null,
    val ownerName: String,
    val mobileNumber: String,
    val address: String,
    val village: String,
    val taluka: String,
    val district: String,
    val state: String,
    val logoPath: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey
    val settingId: Long = 1L,
    val selectedLanguage: String = "mr",
    val themeMode: String = "LIGHT",
    val autoLockEnabled: Boolean = true,
    val autoLockTimeoutMinutes: Int = 5,
    val lastLocalBackupAt: Long? = null,
    val lastCloudBackupAt: Long? = null,
    val cloudBackupStatus: String? = null,
    val allowFutureCollectionDate: Boolean = false,
    val minFatLimit: Double? = null,
    val maxFatLimit: Double? = null,
    val minSnfLimit: Double? = null,
    val maxSnfLimit: Double? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "application_activities",
    indices = [
        Index(value = ["createdAt"]),
        Index(value = ["customerId"]),
        Index(value = ["collectionId"])
    ]
)
data class ApplicationActivityEntity(
    @PrimaryKey(autoGenerate = true)
    val activityId: Long = 0L,
    val action: String,
    val description: String,
    val createdAt: Long,
    val customerId: Long? = null,
    val collectionId: Long? = null,
    val previousValue: String? = null,
    val newValue: String? = null
)

/**
 * Legacy Phase 1 structural table retained for non-destructive Room migration compatibility.
 */
@Entity(
    tableName = "milk_producers",
    indices = [
        Index(value = ["producerCode"], unique = true),
        Index(value = ["isActive"])
    ]
)
data class MilkProducerEntity(
    @PrimaryKey(autoGenerate = true)
    val producerId: Long = 0L,
    val producerCode: String,
    val fullName: String,
    val mobileNumber: String? = null,
    val isActive: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * Phase 3 Milk Collection record linked to CustomerEntity with snapshot identity,
 * duplicate protection on (customerId, collectionDate, session, milkType), and
 * Phase 4-ready rate fields stored as exact decimal strings.
 */
@Entity(
    tableName = "milk_collections",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(
            value = ["customerId", "collectionDate", "session", "milkType"],
            unique = true
        ),
        Index(value = ["collectionDate"]),
        Index(value = ["session"]),
        Index(value = ["milkType"]),
        Index(value = ["rateStatus"]),
        Index(value = ["customerId"])
    ]
)
data class MilkCollectionEntity(
    @PrimaryKey(autoGenerate = true)
    val collectionId: Long = 0L,
    val customerId: Long,
    val customerCodeSnapshot: String,
    val customerNameSnapshot: String,
    val mobileNumberSnapshot: String,
    val collectionDate: String, // ISO YYYY-MM-DD
    val session: String,        // "MORNING" or "EVENING"
    val milkType: String,       // "COW" or "BUFFALO"
    val liters: Double,
    val fat: Double,
    val snf: Double,
    val ratePerLiter: String? = null, // Exact BigDecimal string when rate is resolved
    val totalAmount: String? = null,  // Exact BigDecimal string when rate is resolved
    val rateStatus: String,           // "PENDING" or "CALCULATED"
    val rateSourceId: String? = null,
    val calculationVersion: String? = null,
    val createdAt: Long,
    val modifiedAt: Long
)

@Entity(
    tableName = "customers",
    indices = [
        Index(value = ["customerCode"], unique = true),
        Index(value = ["normalizedMobileNumber"], unique = true),
        Index(value = ["status"]),
        Index(value = ["milkType"])
    ]
)
data class CustomerEntity(
    @PrimaryKey(autoGenerate = true)
    val customerId: Long = 0L,
    val customerCode: String,
    val customerName: String,
    val mobileNumber: String,
    val normalizedMobileNumber: String,
    val village: String,
    val fullAddress: String? = null,
    val milkType: String, // "COW", "BUFFALO", "BOTH"
    val accountStartDate: String, // ISO YYYY-MM-DD
    val status: String, // "ACTIVE", "INACTIVE"
    val remarks: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(tableName = "customer_sequences")
data class CustomerSequenceEntity(
    @PrimaryKey
    val seqId: Long = 1L,
    val lastNumber: Long = 0L
)
