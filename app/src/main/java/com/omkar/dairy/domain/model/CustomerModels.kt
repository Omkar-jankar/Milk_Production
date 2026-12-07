package com.omkar.dairy.domain.model

enum class MilkType {
    COW,
    BUFFALO,
    BOTH;

    companion object {
        fun fromCode(code: String?): MilkType {
            return entries.firstOrNull { it.name == code } ?: COW
        }
    }
}

enum class CustomerStatus {
    ACTIVE,
    INACTIVE;

    companion object {
        fun fromCode(code: String?): CustomerStatus {
            return entries.firstOrNull { it.name == code } ?: ACTIVE
        }
    }
}

enum class CustomerFilterOption {
    ALL,
    ACTIVE,
    INACTIVE,
    COW,
    BUFFALO,
    BOTH
}

enum class CustomerSortOption {
    NAME_ASC,
    NAME_DESC,
    RECENT_FIRST,
    OLDEST_FIRST
}

data class Customer(
    val customerId: Long,
    val customerCode: String,
    val customerName: String,
    val mobileNumber: String,
    val normalizedMobileNumber: String,
    val village: String,
    val fullAddress: String?,
    val milkType: MilkType,
    val accountStartDate: String,
    val status: CustomerStatus,
    val remarks: String?,
    val createdAt: Long,
    val updatedAt: Long
)

data class CustomerFilterQuery(
    val searchQuery: String = "",
    val filterOption: CustomerFilterOption = CustomerFilterOption.ALL,
    val sortOption: CustomerSortOption = CustomerSortOption.RECENT_FIRST,
    val limit: Int = 30
)

enum class CustomerError {
    INVALID_NAME,
    INVALID_MOBILE,
    INVALID_VILLAGE,
    INVALID_ADDRESS,
    DUPLICATE_MOBILE,
    CUSTOMER_NOT_FOUND,
    CANNOT_DELETE_HAS_DEPENDENCIES,
    REASON_REQUIRED,
    UNAUTHORIZED_ACCESS,
    DATABASE_ERROR
}

sealed interface CustomerResult<out T> {
    data class Success<T>(val data: T) : CustomerResult<T>
    data class Failure(val error: CustomerError) : CustomerResult<Nothing>
}
