package com.omkar.dairy.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "dairy_custom_expense_categories",
    indices = [
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["ownerId", "dairyId", "normalizedName"], unique = true)
    ]
)
data class CustomExpenseCategoryEntity(
    @PrimaryKey(autoGenerate = true)
    val categoryId: Long = 0L,
    val ownerId: Long,
    val dairyId: Long,
    val categoryName: String,
    val normalizedName: String,
    val description: String? = null,
    @ColumnInfo(defaultValue = "1")
    val isActive: Int = 1,
    @ColumnInfo(defaultValue = "0")
    val isDeleted: Int = 0,
    val createdBy: String,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

@Entity(
    tableName = "dairy_incomes",
    indices = [
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["ownerId", "incomeNumber"], unique = true),
        Index(value = ["incomeDate"]),
        Index(value = ["incomeCategory"]),
        Index(value = ["isDeleted"]),
        Index(value = ["transactionStatus"]),
        Index(value = ["ownerId", "dairyId", "incomeDate"])
    ]
)
data class DairyIncomeEntity(
    @PrimaryKey(autoGenerate = true)
    val incomeId: Long = 0L,
    val ownerId: Long,
    val dairyId: Long,
    val incomeNumber: String,
    val incomeTitle: String,
    val incomeCategory: String,
    val amount: String,
    val incomeDate: String,
    val paymentMode: String,
    val receivedFrom: String? = null,
    val description: String? = null,
    val referenceNumber: String? = null,
    val receiptAttachmentUri: String? = null,
    val createdBy: String,
    val createdAt: Long,
    val updatedBy: String,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "'POSTED'")
    val transactionStatus: String = "POSTED",
    @ColumnInfo(defaultValue = "0")
    val isDeleted: Int = 0,
    val deletedAt: Long? = null,
    val deletedBy: String? = null,
    val deletionReason: String? = null,
    val duplicateGuardKey: String? = null,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

@Entity(tableName = "finance_sequences")
data class FinanceSequenceEntity(
    @PrimaryKey
    val sequenceKey: String,
    val lastNumber: Long = 0L
)
