package com.omkar.dairy.domain.repository

import android.net.Uri
import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.DashboardCollectionSummary
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.OwnerAccount
import com.omkar.dairy.domain.model.RegistrationSuccessPayload
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.domain.model.UnifiedLoginOutcome
import kotlinx.coroutines.flow.Flow

interface OwnerRepository {
    fun observeOwner(): Flow<OwnerAccount?>
    fun observeIsAdminInitialized(): Flow<Boolean>
    fun observeIsAdminSetupCompleted(): Flow<Boolean> = kotlinx.coroutines.flow.flowOf(true)
    suspend fun hasRegisteredOwner(): Boolean
    suspend fun evaluateStartupRoute(): AuthSessionDecision

    suspend fun login(mobileNumber: String, password: String): DomainResult<OwnerAccount>
    suspend fun loginUnified(userId: String, password: String): DomainResult<UnifiedLoginOutcome>
    suspend fun logout(lockedByInactivity: Boolean = false)
    suspend fun recordUserActivity()
    suspend fun isSessionTimedOut(): Boolean
    suspend fun acknowledgeInactivityNotice()

    suspend fun changePassword(
        currentPassword: String,
        newPassword: String
    ): DomainResult<Unit>

    suspend fun requestPasswordResetOtp(
        mobileNumber: String
    ): DomainResult<com.omkar.dairy.domain.model.OtpChallengeDispatch>

    suspend fun verifyPasswordResetOtp(
        mobileNumber: String,
        otpCode: String
    ): DomainResult<Unit>

    suspend fun completeOtpPasswordReset(
        mobileNumber: String,
        otpCode: String,
        newPassword: String
    ): DomainResult<Unit>

    suspend fun resetPasswordWithRecoveryKey(
        mobileNumber: String,
        recoveryKey: String,
        newPassword: String
    ): DomainResult<String>

    suspend fun regenerateRecoveryKey(): DomainResult<String>
}

interface DairyProfileRepository {
    fun observeDairyProfile(): Flow<DairyProfile?>
    suspend fun getDairyProfile(): DairyProfile?
    suspend fun saveDairyProfile(
        dairyName: String,
        dairyCode: String?,
        ownerName: String,
        mobileNumber: String,
        village: String,
        taluka: String,
        district: String,
        state: String,
        address: String,
        logoPath: String?
    ): DomainResult<DairyProfile>

    suspend fun importLogoFromPicker(uri: Uri): String?
}

interface SettingsRepository {
    fun observeSettings(): Flow<AppSettings>
    suspend fun ensureInitialized(): AppSettings
    suspend fun updateLanguage(language: AppLanguage)
    suspend fun updateThemeMode(themeMode: ThemeMode)
    suspend fun updateAutoLock(enabled: Boolean, timeoutMinutes: Int)
    suspend fun updateCollectionRules(
        allowFutureCollectionDate: Boolean,
        minFatLimit: Double?,
        maxFatLimit: Double?,
        minSnfLimit: Double?,
        maxSnfLimit: Double?,
        variationAlertsEnabled: Boolean = true,
        variationLookbackCount: Int = 10,
        variationMinSamples: Int = 3,
        qtyVariationPercent: Double = 25.0,
        fatVariationTolerance: Double = 0.5,
        snfVariationTolerance: Double = 0.5
    )
    suspend fun updateAdvanceDeductionSettings(
        mode: com.omkar.dairy.domain.model.AdvanceDeductionMode,
        fixedAmount: String
    )
    suspend fun markLocalDatabaseRefreshed()
}

interface DashboardRepository {
    fun observeTodaySummary(): Flow<DashboardCollectionSummary>
    fun observeRecentActivities(limit: Int = 30): Flow<List<ActivityLogItem>>
    suspend fun logActivity(action: String, description: String)
}
