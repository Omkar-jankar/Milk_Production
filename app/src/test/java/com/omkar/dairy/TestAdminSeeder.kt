package com.omkar.dairy

import androidx.room.withTransaction
import com.omkar.dairy.data.entity.AdminAccountEntity
import com.omkar.dairy.data.entity.AdminAuditLogEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.GlobalMobileRegistryHelper
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AdminAccount
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.usecase.ValidationUseCases

import android.app.Activity
import com.omkar.dairy.data.admin.AdminCloudAuthVerifier
import com.omkar.dairy.data.admin.AdminCloudIdentity
import com.omkar.dairy.data.admin.AdminCloudVerificationResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * TEST-ONLY fake verifier simulating server-side Firebase Auth custom claim checks
 * inside isolated Robolectric/in-memory Room tests. Never present in `app/src/main/`.
 */
class TestAdminCloudAuthVerifier(
    initialResult: AdminCloudVerificationResult = AdminCloudVerificationResult.Verified(
        AdminCloudIdentity(
            uid = "test_global_admin_uid",
            email = "admin@example.com",
            adminName = "Admin",
            mobileNumber = "8623010275",
            adminCode = "ADM-001",
            claimVersion = 1L,
            serverSessionVersion = 1L
        )
    ),
    initialProvisioned: Boolean = true
) : AdminCloudAuthVerifier {
    var result: AdminCloudVerificationResult = initialResult
    var signOutCallCount: Int = 0
    private val _provisioned = MutableStateFlow(initialProvisioned)

    fun setProvisioned(provisioned: Boolean) {
        _provisioned.value = provisioned
    }

    override suspend fun verifyCurrentAdmin(forceRefresh: Boolean): AdminCloudVerificationResult = result

    override suspend fun isAdminProvisionedOnServer(): Boolean = _provisioned.value

    override fun observeAdminProvisionedOnServer(): Flow<Boolean> = _provisioned.asStateFlow()

    override suspend fun signInWithGoogle(activity: Activity): Result<AdminCloudIdentity> {
        return when (val r = result) {
            is AdminCloudVerificationResult.Verified -> Result.success(r.identity)
            else -> Result.failure(SecurityException("Not authorized as Global Admin"))
        }
    }

    override suspend fun signOut() {
        signOutCallCount++
    }

    override fun currentFirebaseUid(): String? = (result as? AdminCloudVerificationResult.Verified)?.identity?.uid
}

/**
 * TEST-ONLY helper simulating an already-provisioned Global Admin record inside
 * isolated Robolectric/in-memory Room databases. Production Android builds never
 * expose client-side Global Admin creation.
 */
object TestAdminSeeder {

    suspend fun seedAndLoginGlobalAdmin(
        database: OmkarDairyDatabase,
        sessionPreferences: SessionPreferences,
        adminName: String = "Admin",
        mobileNumber: String = "8623010275",
        email: String? = null,
        password: String = "AdminSecret1"
    ): DomainResult<AdminAccount> {
        val cleanName = adminName.trim()
        val normalizedMobile = ValidationUseCases.normalizeMobileNumber(mobileNumber)
        val cleanEmail = email?.trim()?.takeIf { it.isNotEmpty() }
        val now = System.currentTimeMillis()
        val passwordHash = PasswordHasher.hashSecret(password)

        val seeded = database.withTransaction {
            if (database.adminAccountDao().getAdminCount() > 0) {
                return@withTransaction DomainResult.Failure(AuthError.DUPLICATE_ADMIN)
            }
            if (!GlobalMobileRegistryHelper.isMobileAvailableForActor(
                    database = database,
                    normalizedMobile = normalizedMobile,
                    targetRole = SessionRole.ADMIN,
                    excludeActorId = 1L
                )
            ) {
                return@withTransaction DomainResult.Failure(AuthError.DUPLICATE_GLOBAL_MOBILE)
            }
            val entity = AdminAccountEntity(
                adminId = 1L,
                singletonGuard = 1,
                adminCode = "ADM-001",
                adminName = cleanName,
                mobileNumber = normalizedMobile,
                email = cleanEmail,
                passwordHash = passwordHash,
                failedAttempts = 0,
                lockedUntilMillis = null,
                lastLoginAt = now,
                createdAt = now,
                updatedAt = now
            )
            database.adminAccountDao().insertAdmin(entity)
            GlobalMobileRegistryHelper.claimMobile(
                database = database,
                normalizedMobile = normalizedMobile,
                ownerRole = SessionRole.ADMIN,
                actorId = 1L,
                ownerId = null,
                dairyId = null,
                nowMillis = now
            )
            database.adminAuditLogDao().insertLog(
                AdminAuditLogEntity(
                    adminId = 1L,
                    actorCode = "ADM-001",
                    action = "GLOBAL_ADMIN_PROVISIONED_TEST",
                    targetOwnerId = null,
                    targetOwnerCode = null,
                    details = "Test-only seeded Global Admin: $cleanName ($normalizedMobile)",
                    createdAt = now
                )
            )
            DomainResult.Success(entity)
        }

        return when (seeded) {
            is DomainResult.Success -> {
                val registeredSession = database.withTransaction {
                    SecurityCoordinator.registerLoginSession(
                        database = database,
                        sessionPreferences = sessionPreferences,
                        role = SessionRole.ADMIN,
                        actorId = seeded.data.adminId,
                        ownerId = null,
                        dairyId = null,
                        actorLabel = "${seeded.data.adminCode} (${seeded.data.adminName})",
                        sessionVersion = seeded.data.sessionVersion,
                        nowMillis = now
                    )
                }
                sessionPreferences.startAdminSession(
                    adminId = seeded.data.adminId,
                    nowMillis = now,
                    sessionVersion = seeded.data.sessionVersion,
                    sessionId = registeredSession.sessionId
                )
                DomainResult.Success(
                    AdminAccount(
                        adminId = seeded.data.adminId,
                        adminCode = seeded.data.adminCode,
                        adminName = seeded.data.adminName,
                        mobileNumber = seeded.data.mobileNumber,
                        email = seeded.data.email,
                        lastLoginAt = seeded.data.lastLoginAt,
                        createdAt = seeded.data.createdAt,
                        updatedAt = seeded.data.updatedAt
                    )
                )
            }
            is DomainResult.Failure -> seeded
        }
    }
}
