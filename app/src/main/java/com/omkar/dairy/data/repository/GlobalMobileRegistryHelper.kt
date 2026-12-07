package com.omkar.dairy.data.repository

import com.omkar.dairy.data.entity.GlobalMobileRegistryEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.domain.model.SessionRole

/**
 * Atomic transaction-safe helper enforcing global mobile number uniqueness across
 * Global Admin, Dairy Owners, and Customers.
 */
object GlobalMobileRegistryHelper {

    suspend fun isMobileAvailableForActor(
        database: OmkarDairyDatabase,
        normalizedMobile: String,
        targetRole: SessionRole,
        excludeActorId: Long? = null
    ): Boolean {
        val registryEntry = database.globalMobileRegistryDao().getByMobile(normalizedMobile)
        if (registryEntry != null &&
            !(registryEntry.ownerRole == targetRole.name && registryEntry.actorId == excludeActorId)
        ) {
            return false
        }

        val admin = database.adminAccountDao().getAdmin()
        if (admin != null &&
            admin.mobileNumber == normalizedMobile &&
            !(targetRole == SessionRole.ADMIN && admin.adminId == excludeActorId)
        ) {
            return false
        }

        val ownerByMobile = database.ownerDao().getOwnerByMobile(normalizedMobile)
        if (ownerByMobile != null &&
            !(targetRole == SessionRole.OWNER && ownerByMobile.ownerId == excludeActorId)
        ) {
            return false
        }

        val ownerMapping = database.ownerAuthMappingDao().getByMobile(normalizedMobile)
        if (ownerMapping != null &&
            !(targetRole == SessionRole.OWNER && ownerMapping.ownerId == excludeActorId)
        ) {
            return false
        }

        val customerByMobile = database.customerDao().findByNormalizedMobile(normalizedMobile)
        if (customerByMobile != null &&
            !customerByMobile.isDeleted &&
            !(targetRole == SessionRole.CUSTOMER && customerByMobile.customerId == excludeActorId)
        ) {
            return false
        }

        val customerMapping = database.customerAuthMappingDao().getByMobile(normalizedMobile)
        if (customerMapping != null &&
            !(targetRole == SessionRole.CUSTOMER && customerMapping.customerId == excludeActorId)
        ) {
            return false
        }

        return true
    }

    suspend fun claimMobile(
        database: OmkarDairyDatabase,
        normalizedMobile: String,
        ownerRole: SessionRole,
        actorId: Long,
        ownerId: Long?,
        dairyId: Long?,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val registryDao = database.globalMobileRegistryDao()
        registryDao.deleteByActor(ownerRole.name, actorId)
        registryDao.insert(
            GlobalMobileRegistryEntity(
                normalizedMobile = normalizedMobile,
                ownerRole = ownerRole.name,
                actorId = actorId,
                ownerId = ownerId,
                dairyId = dairyId,
                updatedAt = nowMillis
            )
        )
    }

    suspend fun releaseActorMobile(
        database: OmkarDairyDatabase,
        ownerRole: SessionRole,
        actorId: Long
    ) {
        database.globalMobileRegistryDao().deleteByActor(ownerRole.name, actorId)
    }
}
