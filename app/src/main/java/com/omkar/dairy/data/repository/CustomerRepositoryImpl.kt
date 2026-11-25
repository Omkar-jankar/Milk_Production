package com.omkar.dairy.data.repository

import androidx.room.withTransaction
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerSequenceEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerError
import com.omkar.dairy.domain.model.CustomerFilterOption
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Locale

private fun CustomerEntity.toDomain() = Customer(
    customerId = customerId,
    customerCode = customerCode,
    customerName = customerName,
    mobileNumber = mobileNumber,
    normalizedMobileNumber = normalizedMobileNumber,
    village = village,
    fullAddress = fullAddress,
    milkType = MilkType.fromCode(milkType),
    accountStartDate = accountStartDate,
    status = CustomerStatus.fromCode(status),
    remarks = remarks,
    createdAt = createdAt,
    updatedAt = updatedAt
)

class CustomerRepositoryImpl(
    private val database: OmkarDairyDatabase
) : CustomerRepository {

    private val customerDao = database.customerDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeCustomers(query: CustomerFilterQuery): Flow<List<Customer>> {
        val (statusFilter, milkFilter) = resolveFilters(query.filterOption)
        return customerDao.observeFilteredCustomers(
            query = query.searchQuery.trim(),
            statusFilter = statusFilter,
            milkTypeFilter = milkFilter,
            sortBy = query.sortOption.name,
            limit = query.limit.coerceAtLeast(1)
        ).map { list -> list.map { it.toDomain() } }
    }

    override fun observeFilteredCount(query: CustomerFilterQuery): Flow<Int> {
        val (statusFilter, milkFilter) = resolveFilters(query.filterOption)
        return customerDao.observeFilteredCustomerCount(
            query = query.searchQuery.trim(),
            statusFilter = statusFilter,
            milkTypeFilter = milkFilter
        )
    }

    override fun observeTotalCustomerCount(): Flow<Int> {
        return customerDao.observeTotalCustomerCount()
    }

    override fun observeCustomerById(customerId: Long): Flow<Customer?> {
        return customerDao.observeCustomerById(customerId).map { it?.toDomain() }
    }

    override fun observeCustomerActivities(
        customerId: Long,
        limit: Int
    ): Flow<List<ActivityLogItem>> {
        return activityDao.observeCustomerActivities(customerId, limit).map { rows ->
            rows.map {
                ActivityLogItem(
                    activityId = it.activityId,
                    action = it.action,
                    description = it.description,
                    createdAt = it.createdAt
                )
            }
        }
    }

    override fun observeActiveCustomersForCollection(): Flow<List<Customer>> {
        return customerDao.observeActiveCustomersForCollection().map { list ->
            list.map { it.toDomain() }
        }
    }

    override suspend fun getCustomerById(customerId: Long): Customer? = withContext(Dispatchers.IO) {
        customerDao.getCustomerById(customerId)?.toDomain()
    }

    override suspend fun previewNextCustomerCode(): String = withContext(Dispatchers.IO) {
        val seq = customerDao.getSequence()?.lastNumber ?: 0L
        val maxId = customerDao.getMaxCustomerId()
        var candidate = maxOf(seq, maxId) + 1L
        var code = formatCustomerCode(candidate)
        while (customerDao.countByCustomerCode(code) > 0) {
            candidate++
            code = formatCustomerCode(candidate)
        }
        code
    }

    override suspend fun createCustomer(
        customerName: String,
        mobileNumber: String,
        village: String,
        fullAddress: String?,
        milkType: MilkType,
        accountStartDate: String,
        status: CustomerStatus,
        remarks: String?
    ): CustomerResult<Customer> = withContext(Dispatchers.IO) {
        val cleanName = customerName.trim()
        val normalizedMobile = ValidationUseCases.normalizeMobileNumber(mobileNumber)
        val cleanVillage = village.trim()

        if (!ValidationUseCases.validateCustomerName(cleanName)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_NAME)
        }
        if (!ValidationUseCases.validateMobileNumber(normalizedMobile)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_MOBILE)
        }
        if (!ValidationUseCases.validateNonEmptyField(cleanVillage)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_VILLAGE)
        }

        try {
            database.withTransaction {
                val existingByMobile = customerDao.findByNormalizedMobile(normalizedMobile)
                if (existingByMobile != null) {
                    return@withTransaction CustomerResult.Failure(CustomerError.DUPLICATE_MOBILE)
                }

                val code = allocateNextUniqueCustomerCodeLocked()
                val now = System.currentTimeMillis()
                val entity = CustomerEntity(
                    customerCode = code,
                    customerName = cleanName,
                    mobileNumber = normalizedMobile,
                    normalizedMobileNumber = normalizedMobile,
                    village = cleanVillage,
                    fullAddress = fullAddress?.trim()?.takeIf { it.isNotEmpty() },
                    milkType = milkType.name,
                    accountStartDate = accountStartDate.trim(),
                    status = status.name,
                    remarks = remarks?.trim()?.takeIf { it.isNotEmpty() },
                    createdAt = now,
                    updatedAt = now
                )
                val insertedId = customerDao.insertCustomer(entity)
                markLocalUpdateLocked(now)
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "CUSTOMER_CREATED",
                        description = "Customer registered: $code - $cleanName",
                        createdAt = now,
                        customerId = insertedId
                    )
                )
                CustomerResult.Success(entity.copy(customerId = insertedId).toDomain())
            }
        } catch (e: Exception) {
            CustomerResult.Failure(CustomerError.DATABASE_ERROR)
        }
    }

    override suspend fun updateCustomer(
        customerId: Long,
        customerName: String,
        mobileNumber: String,
        village: String,
        fullAddress: String?,
        milkType: MilkType,
        accountStartDate: String,
        status: CustomerStatus,
        remarks: String?
    ): CustomerResult<Customer> = withContext(Dispatchers.IO) {
        val cleanName = customerName.trim()
        val normalizedMobile = ValidationUseCases.normalizeMobileNumber(mobileNumber)
        val cleanVillage = village.trim()

        if (!ValidationUseCases.validateCustomerName(cleanName)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_NAME)
        }
        if (!ValidationUseCases.validateMobileNumber(normalizedMobile)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_MOBILE)
        }
        if (!ValidationUseCases.validateNonEmptyField(cleanVillage)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_VILLAGE)
        }

        try {
            database.withTransaction {
                val existing = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction CustomerResult.Failure(CustomerError.CUSTOMER_NOT_FOUND)

                val duplicate = customerDao.findByNormalizedMobileExcludingId(
                    normalizedMobile = normalizedMobile,
                    excludeCustomerId = customerId
                )
                if (duplicate != null) {
                    return@withTransaction CustomerResult.Failure(CustomerError.DUPLICATE_MOBILE)
                }

                val now = System.currentTimeMillis()
                val updated = existing.copy(
                    customerName = cleanName,
                    mobileNumber = normalizedMobile,
                    normalizedMobileNumber = normalizedMobile,
                    village = cleanVillage,
                    fullAddress = fullAddress?.trim()?.takeIf { it.isNotEmpty() },
                    milkType = milkType.name,
                    accountStartDate = accountStartDate.trim(),
                    status = status.name,
                    remarks = remarks?.trim()?.takeIf { it.isNotEmpty() },
                    updatedAt = now
                )
                customerDao.updateCustomer(updated)
                markLocalUpdateLocked(now)

                val details = buildString {
                    append("Customer updated: ${existing.customerCode} - $cleanName")
                    if (existing.normalizedMobileNumber != normalizedMobile) {
                        append(" (Mobile updated)")
                    }
                    if (existing.status != status.name) {
                        append(" (Status: ${status.name})")
                    }
                }
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "CUSTOMER_UPDATED",
                        description = details,
                        createdAt = now,
                        customerId = customerId
                    )
                )
                CustomerResult.Success(updated.toDomain())
            }
        } catch (e: Exception) {
            CustomerResult.Failure(CustomerError.DATABASE_ERROR)
        }
    }

    override suspend fun setCustomerStatus(
        customerId: Long,
        newStatus: CustomerStatus
    ): CustomerResult<Unit> = withContext(Dispatchers.IO) {
        try {
            database.withTransaction {
                val existing = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction CustomerResult.Failure(CustomerError.CUSTOMER_NOT_FOUND)
                if (existing.status == newStatus.name) {
                    return@withTransaction CustomerResult.Success(Unit)
                }
                val now = System.currentTimeMillis()
                customerDao.updateStatus(customerId, newStatus.name, now)
                markLocalUpdateLocked(now)
                val action = if (newStatus == CustomerStatus.ACTIVE) {
                    "CUSTOMER_ACTIVATED"
                } else {
                    "CUSTOMER_DEACTIVATED"
                }
                val verb = if (newStatus == CustomerStatus.ACTIVE) "activated" else "deactivated"
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = action,
                        description = "Customer $verb: ${existing.customerCode} - ${existing.customerName}",
                        createdAt = now,
                        customerId = customerId
                    )
                )
                CustomerResult.Success(Unit)
            }
        } catch (e: Exception) {
            CustomerResult.Failure(CustomerError.DATABASE_ERROR)
        }
    }

    private suspend fun allocateNextUniqueCustomerCodeLocked(): String {
        val seq = customerDao.getSequence()?.lastNumber ?: 0L
        val maxId = customerDao.getMaxCustomerId()
        var nextNumber = maxOf(seq, maxId) + 1L
        var code = formatCustomerCode(nextNumber)
        while (customerDao.countByCustomerCode(code) > 0) {
            nextNumber++
            code = formatCustomerCode(nextNumber)
        }
        customerDao.upsertSequence(CustomerSequenceEntity(seqId = 1L, lastNumber = nextNumber))
        return code
    }

    private suspend fun markLocalUpdateLocked(now: Long) {
        settingsDao.getSettings()?.let { settings ->
            settingsDao.upsertSettings(
                settings.copy(lastLocalBackupAt = now, updatedAt = now)
            )
        }
    }

    private fun resolveFilters(option: CustomerFilterOption): Pair<String, String> {
        return when (option) {
            CustomerFilterOption.ALL -> "ALL" to "ALL"
            CustomerFilterOption.ACTIVE -> "ACTIVE" to "ALL"
            CustomerFilterOption.INACTIVE -> "INACTIVE" to "ALL"
            CustomerFilterOption.COW -> "ALL" to "COW"
            CustomerFilterOption.BUFFALO -> "ALL" to "BUFFALO"
            CustomerFilterOption.BOTH -> "ALL" to "BOTH"
        }
    }

    private fun formatCustomerCode(number: Long): String {
        return String.format(Locale.US, "CUST-%05d", number)
    }
}
