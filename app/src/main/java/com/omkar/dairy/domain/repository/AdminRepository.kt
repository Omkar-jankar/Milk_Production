package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AdminAccount
import com.omkar.dairy.domain.model.AdminAuditLogItem
import com.omkar.dairy.domain.model.AdminOverviewStats
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.CustomerWithAuthAccount
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.OwnerFullRecord
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.OwnerUpdateRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

interface AdminRepository {
    fun observeIsAdminInitialized(): Flow<Boolean>
    suspend fun isAdminInitialized(): Boolean
    fun observeIsAdminSetupCompleted(): Flow<Boolean> = flowOf(true)
    suspend fun isAdminSetupCompleted(): Boolean = true
    fun observeAdminAccount(): Flow<AdminAccount?>
    suspend fun isActiveAdminSession(): Boolean

    suspend fun completeOneTimeAdminSetup(
        userId: String,
        password: String,
        confirmPassword: String,
        setupCode: String
    ): DomainResult<Unit> = DomainResult.Failure(AuthError.ADMIN_SETUP_ALREADY_LOCKED)

    @Deprecated("Client-side Global Admin provisioning is permanently disabled. Provision exclusively via trusted server-side Admin SDK.")
    suspend fun initializeGlobalAdmin(
        adminName: String,
        mobileNumber: String,
        email: String?,
        password: String
    ): DomainResult<AdminAccount>

    suspend fun loginAdmin(
        identifier: String,
        password: String
    ): DomainResult<AdminAccount>

    suspend fun loginAdminWithCredentials(
        userId: String,
        password: String
    ): DomainResult<AdminAccount> = loginAdmin(userId, password)

    /**
     * Authenticates the Global Admin strictly from a verified Firebase Auth ID token
     * carrying server-issued custom claims (`admin == true && role == "ADMIN"`) and an
     * active `/admins/{uid}` Firestore profile document.
     */
    suspend fun loginAdminWithVerifiedFirebase(): DomainResult<AdminAccount>

    suspend fun logoutAdmin(lockedByInactivity: Boolean = false)

    fun observeAllOwners(
        searchQuery: String = "",
        statusFilter: AccountStatus? = null
    ): Flow<List<OwnerFullRecord>>

    fun observeAdminOverviewStats(): Flow<AdminOverviewStats>
    fun observeAdminAuditLogs(limit: Int = 50): Flow<List<AdminAuditLogItem>>

    suspend fun getOwnerFullRecord(ownerId: Long): DomainResult<OwnerFullRecord>
    fun observeCustomersForOwner(ownerId: Long): Flow<List<CustomerWithAuthAccount>>
    suspend fun previewNextOwnerAndDairyCodes(): Pair<String, String>

    suspend fun registerOwner(request: OwnerRegistrationRequest): DomainResult<OwnerFullRecord>
    suspend fun updateOwner(request: OwnerUpdateRequest): DomainResult<OwnerFullRecord>

    suspend fun setOwnerAccountStatus(
        ownerId: Long,
        newStatus: AccountStatus,
        reason: String? = null
    ): DomainResult<Unit>

    suspend fun resetOwnerPasswordByAdmin(
        ownerId: Long,
        newPassword: String
    ): DomainResult<Unit>

    suspend fun deleteOwnerIfNoDependencies(
        ownerId: Long,
        reason: String
    ): DomainResult<Unit>

    suspend fun changeAdminPassword(
        currentPassword: String,
        newPassword: String
    ): DomainResult<Unit>
}
