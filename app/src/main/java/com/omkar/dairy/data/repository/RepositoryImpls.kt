package com.omkar.dairy.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.DashboardCollectionSummary
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.OwnerAccount
import com.omkar.dairy.domain.model.RegistrationSuccessPayload
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.domain.repository.DairyProfileRepository
import com.omkar.dairy.domain.repository.DashboardRepository
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private fun OwnerEntity.toDomain() = OwnerAccount(
    ownerId = ownerId,
    ownerName = ownerName,
    mobileNumber = mobileNumber,
    email = email,
    createdAt = createdAt,
    updatedAt = updatedAt
)

private fun DairyProfileEntity.toDomain() = DairyProfile(
    dairyId = dairyId,
    ownerId = ownerId,
    dairyName = dairyName,
    dairyCode = dairyCode,
    ownerName = ownerName,
    mobileNumber = mobileNumber,
    address = address,
    village = village,
    taluka = taluka,
    district = district,
    state = state,
    logoPath = logoPath,
    createdAt = createdAt,
    updatedAt = updatedAt
)

private fun AppSettingsEntity.toDomain() = AppSettings(
    language = AppLanguage.fromCode(selectedLanguage),
    themeMode = ThemeMode.fromName(themeMode),
    autoLockEnabled = autoLockEnabled,
    autoLockTimeoutMinutes = autoLockTimeoutMinutes,
    lastLocalBackupAt = lastLocalBackupAt,
    lastCloudBackupAt = lastCloudBackupAt,
    cloudBackupStatus = cloudBackupStatus,
    allowFutureCollectionDate = allowFutureCollectionDate,
    minFatLimit = minFatLimit,
    maxFatLimit = maxFatLimit,
    minSnfLimit = minSnfLimit,
    maxSnfLimit = maxSnfLimit
)

class OwnerRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val sessionPreferences: SessionPreferences
) : OwnerRepository {

    private val ownerDao = database.ownerDao()
    private val dairyProfileDao = database.dairyProfileDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeOwner(): Flow<OwnerAccount?> {
        return ownerDao.observeOwner().map { it?.toDomain() }
    }

    override suspend fun hasRegisteredOwner(): Boolean = withContext(Dispatchers.IO) {
        ownerDao.getOwnerCount() > 0
    }

    override suspend fun evaluateStartupRoute(): AuthSessionDecision = withContext(Dispatchers.IO) {
        val owner = ownerDao.getOwner() ?: return@withContext AuthSessionDecision.NeedsRegistration
        val session = sessionPreferences.getSessionState()
        if (!session.isLoggedIn || session.ownerId != owner.ownerId) {
            return@withContext AuthSessionDecision.NeedsLogin(
                lockedByInactivity = session.lockedByInactivity
            )
        }
        val settings = settingsDao.getSettings()
        val autoLockEnabled = settings?.autoLockEnabled ?: true
        val timeoutMinutes = settings?.autoLockTimeoutMinutes ?: 5
        val elapsedMillis = System.currentTimeMillis() - session.lastActiveAtMillis
        if (autoLockEnabled && session.lastActiveAtMillis > 0L && elapsedMillis > timeoutMinutes * 60_000L) {
            sessionPreferences.clearSession(lockedByInactivity = true)
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = "AUTO_LOCK",
                    description = "Session locked automatically due to inactivity",
                    createdAt = System.currentTimeMillis()
                )
            )
            return@withContext AuthSessionDecision.NeedsLogin(lockedByInactivity = true)
        }
        sessionPreferences.updateLastActive()
        val dairyProfile = dairyProfileDao.getDairyProfile()
        if (dairyProfile == null) {
            AuthSessionDecision.NeedsDairyProfileSetup
        } else {
            AuthSessionDecision.Authenticated
        }
    }

    override suspend fun registerSingleOwner(
        ownerName: String,
        mobileNumber: String,
        email: String?,
        password: String
    ): DomainResult<RegistrationSuccessPayload> = withContext(Dispatchers.IO) {
        try {
            val now = System.currentTimeMillis()
            val recoveryKey = PasswordHasher.generateRecoveryKey()
            val passwordHash = PasswordHasher.hashSecret(password)
            val recoveryKeyHash = PasswordHasher.hashRecoveryKey(recoveryKey)

            val insertedOwner = database.withTransaction {
                if (ownerDao.getOwnerCount() > 0) {
                    return@withTransaction null
                }
                val entity = OwnerEntity(
                    ownerName = ownerName.trim(),
                    mobileNumber = mobileNumber.trim(),
                    email = email?.trim()?.takeIf { it.isNotEmpty() },
                    passwordHash = passwordHash,
                    recoveryKeyHash = recoveryKeyHash,
                    createdAt = now,
                    updatedAt = now
                )
                val id = ownerDao.insertOwner(entity)
                if (settingsDao.getSettings() == null) {
                    settingsDao.upsertSettings(
                        AppSettingsEntity(
                            settingId = 1L,
                            selectedLanguage = AppLanguage.MARATHI.code,
                            themeMode = ThemeMode.LIGHT.name,
                            autoLockEnabled = true,
                            autoLockTimeoutMinutes = 5,
                            lastLocalBackupAt = now,
                            lastCloudBackupAt = null,
                            cloudBackupStatus = null,
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                }
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "OWNER_REGISTERED",
                        description = "Single owner account created",
                        createdAt = now
                    )
                )
                entity.copy(ownerId = id)
            }

            if (insertedOwner == null) {
                DomainResult.Failure(AuthError.DUPLICATE_OWNER)
            } else {
                sessionPreferences.startSession(insertedOwner.ownerId, now)
                DomainResult.Success(
                    RegistrationSuccessPayload(
                        owner = insertedOwner.toDomain(),
                        oneTimeRecoveryKey = recoveryKey
                    )
                )
            }
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun login(
        mobileNumber: String,
        password: String
    ): DomainResult<OwnerAccount> = withContext(Dispatchers.IO) {
        try {
            val owner = ownerDao.getOwnerByMobile(mobileNumber.trim())
                ?: return@withContext DomainResult.Failure(AuthError.INVALID_CREDENTIALS)
            val verified = PasswordHasher.verifySecret(password, owner.passwordHash)
            if (!verified) {
                return@withContext DomainResult.Failure(AuthError.INVALID_CREDENTIALS)
            }
            val now = System.currentTimeMillis()
            sessionPreferences.startSession(owner.ownerId, now)
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = "OWNER_LOGIN",
                    description = "Owner signed in",
                    createdAt = now
                )
            )
            DomainResult.Success(owner.toDomain())
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun logout(lockedByInactivity: Boolean) = withContext(Dispatchers.IO) {
        sessionPreferences.clearSession(lockedByInactivity = lockedByInactivity)
        val now = System.currentTimeMillis()
        activityDao.insertActivity(
            ApplicationActivityEntity(
                action = if (lockedByInactivity) "AUTO_LOCK" else "OWNER_LOGOUT",
                description = if (lockedByInactivity) {
                    "Session locked after inactivity"
                } else {
                    "Owner signed out"
                },
                createdAt = now
            )
        )
        Unit
    }

    override suspend fun recordUserActivity() {
        sessionPreferences.updateLastActive()
    }

    override suspend fun isSessionTimedOut(): Boolean = withContext(Dispatchers.IO) {
        val session = sessionPreferences.getSessionState()
        if (!session.isLoggedIn) return@withContext false
        val settings = settingsDao.getSettings()
        val autoLockEnabled = settings?.autoLockEnabled ?: true
        if (!autoLockEnabled) return@withContext false
        val timeoutMinutes = settings?.autoLockTimeoutMinutes ?: 5
        val elapsed = System.currentTimeMillis() - session.lastActiveAtMillis
        session.lastActiveAtMillis > 0L && elapsed > timeoutMinutes * 60_000L
    }

    override suspend fun acknowledgeInactivityNotice() {
        sessionPreferences.acknowledgeInactivityLockNotice()
    }

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String
    ): DomainResult<Unit> = withContext(Dispatchers.IO) {
        try {
            val owner = ownerDao.getOwner() ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
            if (!PasswordHasher.verifySecret(currentPassword, owner.passwordHash)) {
                return@withContext DomainResult.Failure(AuthError.WRONG_CURRENT_PASSWORD)
            }
            val now = System.currentTimeMillis()
            val updated = owner.copy(
                passwordHash = PasswordHasher.hashSecret(newPassword),
                updatedAt = now
            )
            ownerDao.updateOwner(updated)
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = "PASSWORD_CHANGED",
                    description = "Owner login password updated",
                    createdAt = now
                )
            )
            DomainResult.Success(Unit)
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun resetPasswordWithRecoveryKey(
        mobileNumber: String,
        recoveryKey: String,
        newPassword: String
    ): DomainResult<String> = withContext(Dispatchers.IO) {
        try {
            val owner = ownerDao.getOwnerByMobile(mobileNumber.trim())
                ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
            if (!PasswordHasher.verifyRecoveryKey(recoveryKey, owner.recoveryKeyHash)) {
                return@withContext DomainResult.Failure(AuthError.RECOVERY_FAILED)
            }
            val now = System.currentTimeMillis()
            val nextRecoveryKey = PasswordHasher.generateRecoveryKey()
            val updated = owner.copy(
                passwordHash = PasswordHasher.hashSecret(newPassword),
                recoveryKeyHash = PasswordHasher.hashRecoveryKey(nextRecoveryKey),
                updatedAt = now
            )
            ownerDao.updateOwner(updated)
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = "PASSWORD_RESET",
                    description = "Password reset after recovery key verification",
                    createdAt = now
                )
            )
            DomainResult.Success(nextRecoveryKey)
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun regenerateRecoveryKey(): DomainResult<String> = withContext(Dispatchers.IO) {
        try {
            val owner = ownerDao.getOwner() ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
            val now = System.currentTimeMillis()
            val nextRecoveryKey = PasswordHasher.generateRecoveryKey()
            ownerDao.updateOwner(
                owner.copy(
                    recoveryKeyHash = PasswordHasher.hashRecoveryKey(nextRecoveryKey),
                    updatedAt = now
                )
            )
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = "RECOVERY_KEY_ROTATED",
                    description = "Owner generated a new recovery key",
                    createdAt = now
                )
            )
            DomainResult.Success(nextRecoveryKey)
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }
}

class DairyProfileRepositoryImpl(
    private val context: Context,
    private val database: OmkarDairyDatabase
) : DairyProfileRepository {

    private val ownerDao = database.ownerDao()
    private val profileDao = database.dairyProfileDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeDairyProfile(): Flow<DairyProfile?> {
        return profileDao.observeDairyProfile().map { it?.toDomain() }
    }

    override suspend fun getDairyProfile(): DairyProfile? = withContext(Dispatchers.IO) {
        profileDao.getDairyProfile()?.toDomain()
    }

    override suspend fun saveDairyProfile(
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
    ): DomainResult<DairyProfile> = withContext(Dispatchers.IO) {
        try {
            val owner = ownerDao.getOwner() ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
            val existing = profileDao.getDairyProfile()
            val now = System.currentTimeMillis()
            val entity = DairyProfileEntity(
                dairyId = 1L,
                ownerId = owner.ownerId,
                dairyName = dairyName.trim(),
                dairyCode = dairyCode?.trim()?.takeIf { it.isNotEmpty() },
                ownerName = ownerName.trim(),
                mobileNumber = mobileNumber.trim(),
                address = address.trim(),
                village = village.trim(),
                taluka = taluka.trim(),
                district = district.trim(),
                state = state.trim(),
                logoPath = logoPath?.takeIf { it.isNotBlank() },
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                recordVersion = (existing?.recordVersion ?: 0) + 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = existing?.syncUuid?.takeIf { it.isNotBlank() } ?: SyncQueueEnqueuer.newSyncUuid("DAIRY")
            )
            val prevMap = existing?.let {
                mapOf(
                    "dairyName" to it.dairyName,
                    "dairyCode" to it.dairyCode,
                    "ownerName" to it.ownerName,
                    "mobileNumber" to it.mobileNumber,
                    "village" to it.village,
                    "taluka" to it.taluka,
                    "district" to it.district,
                    "state" to it.state,
                    "address" to it.address
                )
            } ?: emptyMap()
            val nextMap = mapOf(
                "dairyName" to entity.dairyName,
                "dairyCode" to entity.dairyCode,
                "ownerName" to entity.ownerName,
                "mobileNumber" to entity.mobileNumber,
                "village" to entity.village,
                "taluka" to entity.taluka,
                "district" to entity.district,
                "state" to entity.state,
                "address" to entity.address
            )
            val diffs = AuditRecorder.computeFieldDiffs(prevMap, nextMap)
            database.withTransaction {
                profileDao.upsertDairyProfile(entity)
                SyncQueueEnqueuer.enqueueDairyProfile(
                    database = database,
                    entity = entity,
                    operationType = if (existing == null) "CREATE" else "UPDATE",
                    now = now
                )
                settingsDao.getSettings()?.let { settings ->
                    settingsDao.upsertSettings(
                        settings.copy(lastLocalBackupAt = now, updatedAt = now)
                    )
                }
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "DAIRY_PROFILE_SAVED",
                        description = "Dairy profile updated: ${entity.dairyName}",
                        createdAt = now
                    )
                )
                val auditEntry = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SETTINGS,
                    action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                    recordId = "DAIRY_PROFILE_1",
                    recordTitle = entity.dairyName,
                    previousValue = if (existing == null) null else AuditRecorder.snapshotJson(prevMap),
                    newValue = AuditRecorder.snapshotJson(nextMap),
                    diffSummary = AuditRecorder.formatDiffSummary(diffs, "Dairy profile saved: ${entity.dairyName}"),
                    performedByOverride = owner.ownerName,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
            }
            SyncScheduler.enqueueImmediateSync(context)
            DomainResult.Success(entity.toDomain())
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun importLogoFromPicker(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val logosDir = File(context.filesDir, "dairy_logos").apply { mkdirs() }
            val destFile = File(logosDir, "dairy_logo_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
            if (destFile.exists() && destFile.length() > 0L) destFile.absolutePath else null
        }.getOrNull()
    }
}

class SettingsRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val context: Context? = null
) : SettingsRepository {
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeSettings(): Flow<AppSettings> {
        return settingsDao.observeSettings().map { entity ->
            entity?.toDomain() ?: AppSettings()
        }
    }

    override suspend fun ensureInitialized(): AppSettings = withContext(Dispatchers.IO) {
        val existing = settingsDao.getSettings()
        if (existing != null) return@withContext existing.toDomain()
        val now = System.currentTimeMillis()
        val initial = AppSettingsEntity(
            settingId = 1L,
            selectedLanguage = AppLanguage.MARATHI.code,
            themeMode = ThemeMode.LIGHT.name,
            autoLockEnabled = true,
            autoLockTimeoutMinutes = 5,
            lastLocalBackupAt = now,
            lastCloudBackupAt = null,
            cloudBackupStatus = null,
            createdAt = now,
            updatedAt = now,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = SyncQueueEnqueuer.newSyncUuid("SETTINGS")
        )
        settingsDao.upsertSettings(initial)
        initial.toDomain()
    }

    override suspend fun updateLanguage(language: AppLanguage) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val current = ensureEntity()
            val updated = current.copy(
                selectedLanguage = language.code,
                updatedAt = now,
                recordVersion = current.recordVersion + 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = current.syncUuid.ifBlank { "SETTINGS_${current.settingId}" }
            )
            settingsDao.upsertSettings(updated)
            SyncQueueEnqueuer.enqueueAppSettings(database, updated, "UPDATE", now)
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = "LANGUAGE_CHANGED",
                    description = "App language changed to ${language.name}",
                    createdAt = now
                )
            )
            val auditEntry = AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SETTINGS,
                action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                recordId = "APP_SETTINGS_LANGUAGE",
                recordTitle = "App Language",
                previousValue = "selectedLanguage: ${current.selectedLanguage}",
                newValue = "selectedLanguage: ${language.code}",
                diffSummary = "selectedLanguage: ${current.selectedLanguage} -> ${language.code}",
                createdAtMillis = now
            )
            SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
        }
        SyncScheduler.enqueueImmediateSync(context)
        Unit
    }

    override suspend fun updateThemeMode(themeMode: ThemeMode) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val current = ensureEntity()
            val updated = current.copy(
                themeMode = themeMode.name,
                updatedAt = now,
                recordVersion = current.recordVersion + 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = current.syncUuid.ifBlank { "SETTINGS_${current.settingId}" }
            )
            settingsDao.upsertSettings(updated)
            SyncQueueEnqueuer.enqueueAppSettings(database, updated, "UPDATE", now)
            val auditEntry = AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SETTINGS,
                action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                recordId = "APP_SETTINGS_THEME",
                recordTitle = "Theme Mode",
                previousValue = "themeMode: ${current.themeMode}",
                newValue = "themeMode: ${themeMode.name}",
                diffSummary = "themeMode: ${current.themeMode} -> ${themeMode.name}",
                createdAtMillis = now
            )
            SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
        }
        SyncScheduler.enqueueImmediateSync(context)
        Unit
    }

    override suspend fun updateAutoLock(enabled: Boolean, timeoutMinutes: Int) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val coercedMinutes = timeoutMinutes.coerceIn(1, 60)
        database.withTransaction {
            val current = ensureEntity()
            val updated = current.copy(
                autoLockEnabled = enabled,
                autoLockTimeoutMinutes = coercedMinutes,
                updatedAt = now,
                recordVersion = current.recordVersion + 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = current.syncUuid.ifBlank { "SETTINGS_${current.settingId}" }
            )
            settingsDao.upsertSettings(updated)
            SyncQueueEnqueuer.enqueueAppSettings(database, updated, "UPDATE", now)
            val prevMap = mapOf(
                "autoLockEnabled" to current.autoLockEnabled,
                "autoLockTimeoutMinutes" to current.autoLockTimeoutMinutes
            )
            val nextMap = mapOf(
                "autoLockEnabled" to enabled,
                "autoLockTimeoutMinutes" to coercedMinutes
            )
            val diffs = AuditRecorder.computeFieldDiffs(prevMap, nextMap)
            val auditEntry = AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SETTINGS,
                action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                recordId = "APP_SETTINGS_AUTOLOCK",
                recordTitle = "Auto-Lock Security",
                previousValue = AuditRecorder.snapshotJson(prevMap),
                newValue = AuditRecorder.snapshotJson(nextMap),
                diffSummary = AuditRecorder.formatDiffSummary(diffs, "Auto-lock settings updated"),
                createdAtMillis = now
            )
            SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
        }
        SyncScheduler.enqueueImmediateSync(context)
        Unit
    }

    override suspend fun updateCollectionRules(
        allowFutureCollectionDate: Boolean,
        minFatLimit: Double?,
        maxFatLimit: Double?,
        minSnfLimit: Double?,
        maxSnfLimit: Double?
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val current = ensureEntity()
            val updated = current.copy(
                allowFutureCollectionDate = allowFutureCollectionDate,
                minFatLimit = minFatLimit,
                maxFatLimit = maxFatLimit,
                minSnfLimit = minSnfLimit,
                maxSnfLimit = maxSnfLimit,
                updatedAt = now,
                recordVersion = current.recordVersion + 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = current.syncUuid.ifBlank { "SETTINGS_${current.settingId}" }
            )
            settingsDao.upsertSettings(updated)
            SyncQueueEnqueuer.enqueueAppSettings(database, updated, "UPDATE", now)
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = "COLLECTION_RULES_UPDATED",
                    description = "Milk collection rules and validation limits updated",
                    createdAt = now
                )
            )
            val prevMap = mapOf(
                "allowFutureCollectionDate" to current.allowFutureCollectionDate,
                "minFatLimit" to current.minFatLimit,
                "maxFatLimit" to current.maxFatLimit,
                "minSnfLimit" to current.minSnfLimit,
                "maxSnfLimit" to current.maxSnfLimit
            )
            val nextMap = mapOf(
                "allowFutureCollectionDate" to allowFutureCollectionDate,
                "minFatLimit" to minFatLimit,
                "maxFatLimit" to maxFatLimit,
                "minSnfLimit" to minSnfLimit,
                "maxSnfLimit" to maxSnfLimit
            )
            val diffs = AuditRecorder.computeFieldDiffs(prevMap, nextMap)
            val auditEntry = AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SETTINGS,
                action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                recordId = "APP_SETTINGS_COLLECTION_RULES",
                recordTitle = "Milk Collection Rules",
                previousValue = AuditRecorder.snapshotJson(prevMap),
                newValue = AuditRecorder.snapshotJson(nextMap),
                diffSummary = AuditRecorder.formatDiffSummary(diffs, "Collection rules updated"),
                createdAtMillis = now
            )
            SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
        }
        SyncScheduler.enqueueImmediateSync(context)
        Unit
    }

    override suspend fun markLocalDatabaseRefreshed() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val current = ensureEntity()
        settingsDao.upsertSettings(
            current.copy(lastLocalBackupAt = now, updatedAt = now)
        )
        Unit
    }

    private suspend fun ensureEntity(): AppSettingsEntity {
        val existing = settingsDao.getSettings()
        if (existing != null) return existing
        val now = System.currentTimeMillis()
        val created = AppSettingsEntity(
            settingId = 1L,
            selectedLanguage = AppLanguage.MARATHI.code,
            themeMode = ThemeMode.LIGHT.name,
            autoLockEnabled = true,
            autoLockTimeoutMinutes = 5,
            lastLocalBackupAt = now,
            lastCloudBackupAt = null,
            cloudBackupStatus = null,
            createdAt = now,
            updatedAt = now
        )
        settingsDao.upsertSettings(created)
        return created
    }
}

class DashboardRepositoryImpl(
    private val database: OmkarDairyDatabase
) : DashboardRepository {
    private val statsDao = database.dashboardStatsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeTodaySummary(): Flow<DashboardCollectionSummary> {
        val today = DateTimeFormatterUtil.todayIsoDate()
        return combine(
            statsDao.observeTodayCollection(today),
            statsDao.observeActiveProducerCount()
        ) { collection, producerCount ->
            DashboardCollectionSummary(
                cowMilkLiters = collection.cowMilkLiters,
                buffaloMilkLiters = collection.buffaloMilkLiters,
                morningLiters = collection.morningLiters,
                eveningLiters = collection.eveningLiters,
                totalProducers = producerCount
            )
        }
    }

    override fun observeRecentActivities(limit: Int): Flow<List<ActivityLogItem>> {
        return activityDao.observeRecentActivities(limit).map { rows ->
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

    override suspend fun logActivity(action: String, description: String) = withContext(Dispatchers.IO) {
        activityDao.insertActivity(
            ApplicationActivityEntity(
                action = action,
                description = description,
                createdAt = System.currentTimeMillis()
            )
        )
        Unit
    }
}
