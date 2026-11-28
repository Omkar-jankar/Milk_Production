package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkType
import kotlinx.coroutines.flow.Flow

interface CustomerRepository {
    fun observeCustomers(query: CustomerFilterQuery): Flow<List<Customer>>
    fun observeFilteredCount(query: CustomerFilterQuery): Flow<Int>
    fun observeTotalCustomerCount(): Flow<Int>
    fun observeCustomerById(customerId: Long): Flow<Customer?>
    fun observeCustomerActivities(customerId: Long, limit: Int = 30): Flow<List<ActivityLogItem>>
    fun observeActiveCustomersForCollection(): Flow<List<Customer>>

    suspend fun getCustomerById(customerId: Long): Customer?
    suspend fun previewNextCustomerCode(): String

    suspend fun createCustomer(
        customerName: String,
        mobileNumber: String,
        village: String,
        fullAddress: String?,
        milkType: MilkType,
        accountStartDate: String,
        status: CustomerStatus,
        remarks: String?
    ): CustomerResult<Customer>

    suspend fun updateCustomer(
        customerId: Long,
        customerName: String,
        mobileNumber: String,
        village: String,
        fullAddress: String?,
        milkType: MilkType,
        accountStartDate: String,
        status: CustomerStatus,
        remarks: String?
    ): CustomerResult<Customer>

    suspend fun setCustomerStatus(
        customerId: Long,
        newStatus: CustomerStatus
    ): CustomerResult<Unit>

    suspend fun softDeleteCustomer(
        customerId: Long,
        reason: String
    ): CustomerResult<Unit>
}
