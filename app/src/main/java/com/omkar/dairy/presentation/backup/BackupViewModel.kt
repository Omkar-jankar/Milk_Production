package com.omkar.dairy.presentation.backup

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.data.backup.DriveAuthResolution
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupFrequency
import com.omkar.dairy.domain.model.BackupHeaderPreview
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupRecord
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupSettingsState
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.RemoteBackupItem
import com.omkar.dairy.domain.model.RestoreExecutionSummary
import com.omkar.dairy.domain.model.RestoreHistoryItem
import com.omkar.dairy.domain.repository.BackupRepository
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PendingDriveAction {
    NONE,
    CONNECT_ONLY,
    UPLOAD_BACKUP,
    BACKUP_NOW,
    LIST_BACKUPS,
    DOWNLOAD_AND_RESTORE,
    RETRY_UPLOAD
}

enum class HistoryFilter {
    ALL,
    LOCAL,
    GOOGLE_DRIVE,
    FIREBASE,
    ATTENTION
}

data class BackupDashboardDataState(
    val settings: BackupSettingsState = BackupSettingsState(),
    val history: List<BackupRecord> = emptyList(),
    val latestSuccessful: BackupRecord? = null,
    val pendingBackups: List<BackupRecord> = emptyList(),
    val restoreHistory: List<RestoreHistoryItem> = emptyList(),
    val isOnline: Boolean = true
)

data class PendingRestoreCandidate(
    val preview: BackupHeaderPreview,
    val rawBytes: ByteArray
)

data class BackupUiControlsState(
    val isBusy: Boolean = false,
    val progress: Float = 0f,
    val activeOperationLabelRes: Int? = null,
    val driveBackups: List<RemoteBackupItem> = emptyList(),
    val firebaseBackups: List<RemoteBackupItem> = emptyList(),
    val isLoadingDriveList: Boolean = false,
    val isLoadingFirebaseList: Boolean = false,
    val pendingRestoreCandidate: PendingRestoreCandidate? = null,
    val restorePassphraseInput: String = "",
    val allowDuplicateRestoreOverride: Boolean = false,
    val lastRestoreSummary: RestoreExecutionSummary? = null,
    val selectedHistoryRecord: BackupRecord? = null,
    val historyFilter: HistoryFilter = HistoryFilter.ALL,
    val showPassphraseDialog: Boolean = false,
    val passphraseInput: String = "",
    val passphraseConfirmInput: String = "",
    val passphraseHintInput: String = "",
    val showKeyRecoveryGuide: Boolean = false,
    val pendingDriveConsentIntent: PendingIntent? = null,
    val pendingDriveAction: PendingDriveAction = PendingDriveAction.NONE,
    val pendingDriveRestoreFileId: String? = null,
    val pendingDriveRestoreFileName: String? = null,
    val pendingDriveRetryBackupId: String? = null,
    val safExportPendingRecordNeeded: Boolean = false,
    @StringRes val statusMessageRes: Int? = null,
    val statusDetailText: String? = null,
    val isStatusError: Boolean = false
)

class BackupViewModel(
    private val backupRepository: BackupRepository,
    connectivityMonitor: ConnectivityMonitor
) : ViewModel() {

    val dataState: StateFlow<BackupDashboardDataState> = combine(
        combine(
            backupRepository.observeBackupSettings(),
            backupRepository.observeBackupHistory(),
            backupRepository.observeLatestSuccessfulBackup(),
            backupRepository.observePendingBackups(),
            connectivityMonitor.observeIsOnline()
        ) { settings, history, latest, pending, isOnline ->
            BackupDashboardDataState(
                settings = settings,
                history = history,
                latestSuccessful = latest,
                pendingBackups = pending,
                isOnline = isOnline
            )
        },
        backupRepository.observeRestoreHistory()
    ) { base, restoreHistory ->
        base.copy(restoreHistory = restoreHistory)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = BackupDashboardDataState()
    )

    private val _controls = MutableStateFlow(BackupUiControlsState())
    val controls: StateFlow<BackupUiControlsState> = _controls.asStateFlow()

    private var cachedDriveToken: String? = null

    init {
        viewModelScope.launch {
            var wasOnline: Boolean? = null
            connectivityMonitor.observeIsOnline().collect { isOnline ->
                val reconnected = wasOnline == false && isOnline
                wasOnline = isOnline
                if (reconnected && dataState.value.settings.googleDriveEnabled) {
                    val token = resolveCachedOrStoredDriveToken()
                    if (!token.isNullOrBlank()) {
                        when (val retryRes = backupRepository.retryEligiblePendingCloudBackups(token)) {
                            is BackupResult.Success -> if (retryRes.data > 0) {
                                setFeedback(
                                    R.string.p8_msg_retry_succeeded,
                                    detail = "${retryRes.data}",
                                    isError = false
                                )
                            }
                            is BackupResult.Error -> if (retryRes.error == BackupError.AUTH_EXPIRED) {
                                invalidateDriveToken()
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun resolveCachedOrStoredDriveToken(): String? {
        val current = cachedDriveToken
        if (!current.isNullOrBlank()) return current
        val stored = backupRepository.getValidStoredDriveToken()
        if (!stored.isNullOrBlank()) {
            cachedDriveToken = stored
        }
        return stored
    }

    private suspend fun invalidateDriveToken() {
        cachedDriveToken = null
        backupRepository.clearStoredDriveToken()
    }

    fun triggerBackupNow() {
        viewModelScope.launch {
            if (!dataState.value.settings.passphraseConfigured) {
                openPassphraseDialog()
                setFeedback(R.string.p8_err_passphrase_required, isError = true)
                return@launch
            }
            val driveEnabled = dataState.value.settings.googleDriveEnabled
            var token = if (driveEnabled) resolveCachedOrStoredDriveToken() else null
            if (driveEnabled && token.isNullOrBlank()) {
                when (val auth = backupRepository.authorizeGoogleDrive()) {
                    is DriveAuthResolution.Authorized -> {
                        token = auth.accessToken
                        cachedDriveToken = token
                    }
                    is DriveAuthResolution.NeedsUserConsent -> {
                        _controls.update {
                            it.copy(
                                pendingDriveConsentIntent = auth.pendingIntent,
                                pendingDriveAction = PendingDriveAction.BACKUP_NOW
                            )
                        }
                        return@launch
                    }
                    is DriveAuthResolution.Error -> {
                        invalidateDriveToken()
                        handleBackupError(auth.backupError, auth.detail)
                        return@launch
                    }
                }
            }

            setBusy(true, 0.05f, R.string.p8_op_backing_up_all)
            when (val res = backupRepository.backupNow(token) { p -> updateProgress(p) }) {
                is BackupResult.Success -> {
                    setBusy(false)
                    setFeedback(R.string.p8_msg_backup_completed, detail = "${res.data.size} target(s)", isError = false)
                }
                is BackupResult.Error -> {
                    if (res.error == BackupError.AUTH_EXPIRED) invalidateDriveToken()
                    setBusy(false)
                    handleBackupError(res.error, res.detail)
                }
            }
        }
    }

    fun triggerLocalBackup(safUri: Uri? = null) {
        viewModelScope.launch {
            if (!dataState.value.settings.passphraseConfigured) {
                openPassphraseDialog()
                setFeedback(R.string.p8_err_passphrase_required, isError = true)
                return@launch
            }
            setBusy(true, 0.05f, R.string.p8_op_local_backup)
            when (val res = backupRepository.createLocalBackup(BackupType.MANUAL, safUri) { p -> updateProgress(p) }) {
                is BackupResult.Success -> {
                    setBusy(false)
                    setFeedback(R.string.p8_msg_local_backup_saved, detail = res.data.fileName, isError = false)
                }
                is BackupResult.Error -> {
                    setBusy(false)
                    handleBackupError(res.error, res.detail)
                }
            }
        }
    }

    fun triggerGoogleDriveBackup() {
        viewModelScope.launch {
            if (!dataState.value.settings.passphraseConfigured) {
                openPassphraseDialog()
                setFeedback(R.string.p8_err_passphrase_required, isError = true)
                return@launch
            }
            when (val auth = backupRepository.authorizeGoogleDrive()) {
                is DriveAuthResolution.Authorized -> {
                    cachedDriveToken = auth.accessToken
                    runDriveUpload(auth.accessToken)
                }
                is DriveAuthResolution.NeedsUserConsent -> {
                    _controls.update {
                        it.copy(
                            pendingDriveConsentIntent = auth.pendingIntent,
                            pendingDriveAction = PendingDriveAction.UPLOAD_BACKUP
                        )
                    }
                }
                is DriveAuthResolution.Error -> handleBackupError(auth.backupError, auth.detail)
            }
        }
    }

    fun triggerFirebaseBackup(activity: Activity?) {
        viewModelScope.launch {
            if (!dataState.value.settings.passphraseConfigured) {
                openPassphraseDialog()
                setFeedback(R.string.p8_err_passphrase_required, isError = true)
                return@launch
            }
            if (dataState.value.settings.firebaseUserUid.isNullOrBlank()) {
                if (activity == null) {
                    setFeedback(R.string.p8_err_auth_required, isError = true)
                    return@launch
                }
                setBusy(true, 0.1f, R.string.p8_op_signing_in_firebase)
                when (val signInRes = backupRepository.connectFirebaseAccount(activity)) {
                    is BackupResult.Success -> Unit
                    is BackupResult.Error -> {
                        setBusy(false)
                        handleBackupError(signInRes.error, signInRes.detail)
                        return@launch
                    }
                }
            }
            setBusy(true, 0.1f, R.string.p8_op_firebase_backup)
            when (val res = backupRepository.backupToFirebase(BackupType.MANUAL) { p -> updateProgress(p) }) {
                is BackupResult.Success -> {
                    setBusy(false)
                    setFeedback(R.string.p8_msg_firebase_backup_saved, detail = res.data.fileName, isError = false)
                }
                is BackupResult.Error -> {
                    setBusy(false)
                    handleBackupError(res.error, res.detail)
                }
            }
        }
    }

    fun connectGoogleDriveAccount() {
        viewModelScope.launch {
            when (val auth = backupRepository.authorizeGoogleDrive()) {
                is DriveAuthResolution.Authorized -> {
                    cachedDriveToken = auth.accessToken
                    val current = dataState.value.settings
                    backupRepository.updateBackupSettings(
                        autoBackupEnabled = current.autoBackupEnabled,
                        frequency = current.frequency,
                        googleDriveEnabled = true,
                        firebaseEnabled = current.firebaseEnabled,
                        wifiOnly = current.wifiOnly,
                        backupReminderEnabled = current.backupReminderEnabled
                    )
                    setFeedback(R.string.p8_msg_drive_connected, isError = false)
                }
                is DriveAuthResolution.NeedsUserConsent -> {
                    _controls.update {
                        it.copy(
                            pendingDriveConsentIntent = auth.pendingIntent,
                            pendingDriveAction = PendingDriveAction.CONNECT_ONLY
                        )
                    }
                }
                is DriveAuthResolution.Error -> handleBackupError(auth.backupError, auth.detail)
            }
        }
    }

    fun onGoogleDriveConsentIntentResult(resultIntent: Intent?) {
        val currentControls = _controls.value
        val action = currentControls.pendingDriveAction
        val savedRestoreFileId = currentControls.pendingDriveRestoreFileId
        val savedRestoreFileName = currentControls.pendingDriveRestoreFileName
        val savedRetryBackupId = currentControls.pendingDriveRetryBackupId
        _controls.update {
            it.copy(
                pendingDriveConsentIntent = null,
                pendingDriveAction = PendingDriveAction.NONE,
                pendingDriveRestoreFileId = null,
                pendingDriveRestoreFileName = null,
                pendingDriveRetryBackupId = null
            )
        }
        viewModelScope.launch {
            when (val res = backupRepository.completeGoogleDriveConsent(resultIntent)) {
                is BackupResult.Success -> {
                    cachedDriveToken = res.data
                    when (action) {
                        PendingDriveAction.CONNECT_ONLY -> {
                            val current = dataState.value.settings
                            backupRepository.updateBackupSettings(
                                autoBackupEnabled = current.autoBackupEnabled,
                                frequency = current.frequency,
                                googleDriveEnabled = true,
                                firebaseEnabled = current.firebaseEnabled,
                                wifiOnly = current.wifiOnly,
                                backupReminderEnabled = current.backupReminderEnabled
                            )
                            setFeedback(R.string.p8_msg_drive_connected, isError = false)
                        }
                        PendingDriveAction.UPLOAD_BACKUP -> runDriveUpload(res.data)
                        PendingDriveAction.BACKUP_NOW -> triggerBackupNow()
                        PendingDriveAction.LIST_BACKUPS -> fetchDriveListWithToken(res.data)
                        PendingDriveAction.DOWNLOAD_AND_RESTORE -> {
                            if (!savedRestoreFileId.isNullOrBlank()) {
                                prepareRestoreFromDriveId(
                                    remoteFileId = savedRestoreFileId,
                                    fileName = savedRestoreFileName ?: "backup.omkarbak"
                                )
                            } else {
                                setFeedback(R.string.p8_err_file_missing, isError = true)
                            }
                        }
                        PendingDriveAction.RETRY_UPLOAD -> {
                            if (!savedRetryBackupId.isNullOrBlank()) {
                                runRetryBackupById(savedRetryBackupId, res.data)
                            } else {
                                runRetryAllPending(res.data)
                            }
                        }
                        PendingDriveAction.NONE -> Unit
                    }
                }
                is BackupResult.Error -> {
                    invalidateDriveToken()
                    handleBackupError(res.error, res.detail)
                }
            }
        }
    }

    fun consumePendingDriveIntentLaunched() {
        _controls.update { it.copy(pendingDriveConsentIntent = null) }
    }

    fun disconnectGoogleDrive() {
        viewModelScope.launch {
            cachedDriveToken = null
            backupRepository.disconnectGoogleDrive()
            setFeedback(R.string.p8_msg_drive_disconnected, isError = false)
        }
    }

    fun connectFirebaseAccount(activity: Activity) {
        viewModelScope.launch {
            setBusy(true, 0.2f, R.string.p8_op_signing_in_firebase)
            when (val res = backupRepository.connectFirebaseAccount(activity)) {
                is BackupResult.Success -> {
                    setBusy(false)
                    setFeedback(R.string.p8_msg_firebase_connected, detail = res.data, isError = false)
                }
                is BackupResult.Error -> {
                    setBusy(false)
                    handleBackupError(res.error, res.detail)
                }
            }
        }
    }

    fun disconnectFirebaseAccount() {
        viewModelScope.launch {
            backupRepository.disconnectFirebaseAccount()
            setFeedback(R.string.p8_msg_firebase_disconnected, isError = false)
        }
    }

    private suspend fun runDriveUpload(token: String) {
        setBusy(true, 0.1f, R.string.p8_op_drive_backup)
        when (val res = backupRepository.backupToGoogleDrive(token, BackupType.MANUAL) { p -> updateProgress(p) }) {
            is BackupResult.Success -> {
                setBusy(false)
                setFeedback(R.string.p8_msg_drive_backup_saved, detail = res.data.fileName, isError = false)
            }
            is BackupResult.Error -> {
                if (res.error == BackupError.AUTH_EXPIRED) invalidateDriveToken()
                setBusy(false)
                handleBackupError(res.error, res.detail)
            }
        }
    }

    fun retryBackup(record: BackupRecord) {
        viewModelScope.launch {
            if (record.location == BackupLocation.GOOGLE_DRIVE) {
                var token = resolveCachedOrStoredDriveToken()
                if (token.isNullOrBlank()) {
                    when (val auth = backupRepository.authorizeGoogleDrive()) {
                        is DriveAuthResolution.Authorized -> {
                            token = auth.accessToken
                            cachedDriveToken = token
                        }
                        is DriveAuthResolution.NeedsUserConsent -> {
                            _controls.update {
                                it.copy(
                                    pendingDriveConsentIntent = auth.pendingIntent,
                                    pendingDriveAction = PendingDriveAction.RETRY_UPLOAD,
                                    pendingDriveRetryBackupId = record.backupId
                                )
                            }
                            return@launch
                        }
                        is DriveAuthResolution.Error -> {
                            invalidateDriveToken()
                            handleBackupError(auth.backupError, auth.detail)
                            return@launch
                        }
                    }
                }
                runRetryBackupById(record.backupId, token)
            } else {
                runRetryBackupById(record.backupId, null)
            }
        }
    }

    fun retryAllPendingUploads() {
        viewModelScope.launch {
            val needsDrive = dataState.value.history.any {
                it.location == BackupLocation.GOOGLE_DRIVE &&
                    (it.status == BackupStatus.PENDING || it.status == BackupStatus.FAILED)
            } || dataState.value.pendingBackups.any { it.location == BackupLocation.GOOGLE_DRIVE }

            var token: String? = null
            if (needsDrive) {
                token = resolveCachedOrStoredDriveToken()
                if (token.isNullOrBlank()) {
                    when (val auth = backupRepository.authorizeGoogleDrive()) {
                        is DriveAuthResolution.Authorized -> {
                            token = auth.accessToken
                            cachedDriveToken = token
                        }
                        is DriveAuthResolution.NeedsUserConsent -> {
                            _controls.update {
                                it.copy(
                                    pendingDriveConsentIntent = auth.pendingIntent,
                                    pendingDriveAction = PendingDriveAction.RETRY_UPLOAD,
                                    pendingDriveRetryBackupId = null
                                )
                            }
                            return@launch
                        }
                        is DriveAuthResolution.Error -> {
                            invalidateDriveToken()
                            handleBackupError(auth.backupError, auth.detail)
                            return@launch
                        }
                    }
                }
            }
            runRetryAllPending(token)
        }
    }

    private suspend fun runRetryBackupById(backupId: String, driveToken: String?) {
        setBusy(true, 0.15f, R.string.p8_op_drive_backup)
        when (val res = backupRepository.retryBackupUpload(backupId, driveToken) { p -> updateProgress(p) }) {
            is BackupResult.Success -> {
                setBusy(false)
                setFeedback(R.string.p8_msg_retry_succeeded, detail = res.data.fileName, isError = false)
            }
            is BackupResult.Error -> {
                if (res.error == BackupError.AUTH_EXPIRED) invalidateDriveToken()
                setBusy(false)
                handleBackupError(res.error, res.detail)
            }
        }
    }

    private suspend fun runRetryAllPending(driveToken: String?) {
        setBusy(true, 0.15f, R.string.p8_op_drive_backup)
        when (val res = backupRepository.retryEligiblePendingCloudBackups(driveToken)) {
            is BackupResult.Success -> {
                setBusy(false)
                setFeedback(R.string.p8_msg_retry_succeeded, detail = "${res.data}", isError = false)
            }
            is BackupResult.Error -> {
                if (res.error == BackupError.AUTH_EXPIRED) invalidateDriveToken()
                setBusy(false)
                handleBackupError(res.error, res.detail)
            }
        }
    }

    fun loadGoogleDriveBackups() {
        viewModelScope.launch {
            val token = resolveCachedOrStoredDriveToken()
            if (token.isNullOrBlank()) {
                when (val auth = backupRepository.authorizeGoogleDrive()) {
                    is DriveAuthResolution.Authorized -> {
                        cachedDriveToken = auth.accessToken
                        fetchDriveListWithToken(auth.accessToken)
                    }
                    is DriveAuthResolution.NeedsUserConsent -> {
                        _controls.update {
                            it.copy(
                                pendingDriveConsentIntent = auth.pendingIntent,
                                pendingDriveAction = PendingDriveAction.LIST_BACKUPS
                            )
                        }
                    }
                    is DriveAuthResolution.Error -> {
                        invalidateDriveToken()
                        handleBackupError(auth.backupError, auth.detail)
                    }
                }
            } else {
                fetchDriveListWithToken(token)
            }
        }
    }

    private suspend fun fetchDriveListWithToken(token: String) {
        _controls.update { it.copy(isLoadingDriveList = true) }
        when (val res = backupRepository.listGoogleDriveBackups(token)) {
            is BackupResult.Success -> {
                _controls.update { it.copy(isLoadingDriveList = false, driveBackups = res.data) }
            }
            is BackupResult.Error -> {
                if (res.error == BackupError.AUTH_EXPIRED) invalidateDriveToken()
                _controls.update { it.copy(isLoadingDriveList = false) }
                handleBackupError(res.error, res.detail)
            }
        }
    }

    fun loadFirebaseBackups() {
        viewModelScope.launch {
            _controls.update { it.copy(isLoadingFirebaseList = true) }
            when (val res = backupRepository.listFirebaseBackups()) {
                is BackupResult.Success -> {
                    _controls.update { it.copy(isLoadingFirebaseList = false, firebaseBackups = res.data) }
                }
                is BackupResult.Error -> {
                    _controls.update { it.copy(isLoadingFirebaseList = false) }
                    handleBackupError(res.error, res.detail)
                }
            }
        }
    }

    fun prepareRestoreFromSafUri(uri: Uri) {
        viewModelScope.launch {
            setBusy(true, 0.2f, R.string.p8_op_inspecting_backup)
            when (val res = backupRepository.readSafBackupBytes(uri)) {
                is BackupResult.Success -> {
                    val (fileName, bytes) = res.data
                    inspectAndStageRestore(bytes, BackupLocation.LOCAL, fileName)
                }
                is BackupResult.Error -> {
                    setBusy(false)
                    handleBackupError(res.error, res.detail)
                }
            }
        }
    }

    fun prepareRestoreFromHistoryRecord(record: BackupRecord) {
        viewModelScope.launch {
            setBusy(true, 0.15f, R.string.p8_op_inspecting_backup)
            when (record.location) {
                BackupLocation.LOCAL -> {
                    val path = record.localUriOrPath
                    if (path.isNullOrBlank()) {
                        setBusy(false)
                        setFeedback(R.string.p8_err_file_missing, isError = true)
                        return@launch
                    }
                    when (val res = backupRepository.readLocalBackupBytes(path)) {
                        is BackupResult.Success -> inspectAndStageRestore(res.data, BackupLocation.LOCAL, record.fileName)
                        is BackupResult.Error -> {
                            setBusy(false)
                            handleBackupError(res.error, res.detail)
                        }
                    }
                }
                BackupLocation.FIREBASE -> {
                    val remotePath = record.remoteFileId
                    if (remotePath.isNullOrBlank()) {
                        val localPath = record.localUriOrPath
                        if (!localPath.isNullOrBlank()) {
                            when (val res = backupRepository.readLocalBackupBytes(localPath)) {
                                is BackupResult.Success -> {
                                    inspectAndStageRestore(res.data, BackupLocation.FIREBASE, record.fileName)
                                    return@launch
                                }
                                is BackupResult.Error -> Unit
                            }
                        }
                        setBusy(false)
                        setFeedback(R.string.p8_err_file_missing, isError = true)
                        return@launch
                    }
                    when (val dlRes = backupRepository.downloadFirebaseBackup(remotePath) { p -> updateProgress(p) }) {
                        is BackupResult.Success -> inspectAndStageRestore(dlRes.data, BackupLocation.FIREBASE, record.fileName)
                        is BackupResult.Error -> {
                            setBusy(false)
                            handleBackupError(dlRes.error, dlRes.detail)
                        }
                    }
                }
                BackupLocation.GOOGLE_DRIVE -> {
                    val remoteId = record.remoteFileId
                    if (remoteId.isNullOrBlank()) {
                        val localPath = record.localUriOrPath
                        if (!localPath.isNullOrBlank()) {
                            when (val res = backupRepository.readLocalBackupBytes(localPath)) {
                                is BackupResult.Success -> {
                                    inspectAndStageRestore(res.data, BackupLocation.GOOGLE_DRIVE, record.fileName)
                                    return@launch
                                }
                                is BackupResult.Error -> Unit
                            }
                        }
                        setBusy(false)
                        setFeedback(R.string.p8_err_file_missing, isError = true)
                        return@launch
                    }
                    prepareRestoreFromDriveId(remoteId, record.fileName)
                }
            }
        }
    }

    fun prepareRestoreFromRemoteItem(item: RemoteBackupItem) {
        viewModelScope.launch {
            when (item.location) {
                BackupLocation.GOOGLE_DRIVE -> prepareRestoreFromDriveId(item.remoteId, item.fileName)
                BackupLocation.FIREBASE -> {
                    setBusy(true, 0.1f, R.string.p8_op_downloading_backup)
                    when (val res = backupRepository.downloadFirebaseBackup(item.remoteId) { p -> updateProgress(p) }) {
                        is BackupResult.Success -> inspectAndStageRestore(res.data, BackupLocation.FIREBASE, item.fileName)
                        is BackupResult.Error -> {
                            setBusy(false)
                            handleBackupError(res.error, res.detail)
                        }
                    }
                }
                BackupLocation.LOCAL -> Unit
            }
        }
    }

    private suspend fun prepareRestoreFromDriveId(remoteFileId: String, fileName: String) {
        var token = resolveCachedOrStoredDriveToken()
        if (token.isNullOrBlank()) {
            when (val auth = backupRepository.authorizeGoogleDrive()) {
                is DriveAuthResolution.Authorized -> {
                    token = auth.accessToken
                    cachedDriveToken = token
                }
                is DriveAuthResolution.NeedsUserConsent -> {
                    setBusy(false)
                    _controls.update {
                        it.copy(
                            pendingDriveConsentIntent = auth.pendingIntent,
                            pendingDriveAction = PendingDriveAction.DOWNLOAD_AND_RESTORE,
                            pendingDriveRestoreFileId = remoteFileId,
                            pendingDriveRestoreFileName = fileName
                        )
                    }
                    return
                }
                is DriveAuthResolution.Error -> {
                    invalidateDriveToken()
                    setBusy(false)
                    handleBackupError(auth.backupError, auth.detail)
                    return
                }
            }
        }
        setBusy(true, 0.1f, R.string.p8_op_downloading_backup)
        when (val dlRes = backupRepository.downloadGoogleDriveBackup(token!!, remoteFileId) { p -> updateProgress(p) }) {
            is BackupResult.Success -> inspectAndStageRestore(dlRes.data, BackupLocation.GOOGLE_DRIVE, fileName)
            is BackupResult.Error -> {
                if (dlRes.error == BackupError.AUTH_EXPIRED) invalidateDriveToken()
                setBusy(false)
                handleBackupError(dlRes.error, dlRes.detail)
            }
        }
    }

    private suspend fun inspectAndStageRestore(
        rawBytes: ByteArray,
        location: BackupLocation,
        fileName: String
    ) {
        when (val inspectRes = backupRepository.inspectBackupBytes(rawBytes, location, fileName)) {
            is BackupResult.Success -> {
                val prefilledPassphrase = backupRepository.getRecoveryPassphrase().orEmpty()
                setBusy(false)
                _controls.update {
                    it.copy(
                        pendingRestoreCandidate = PendingRestoreCandidate(inspectRes.data, rawBytes),
                        restorePassphraseInput = prefilledPassphrase,
                        allowDuplicateRestoreOverride = false
                    )
                }
            }
            is BackupResult.Error -> {
                setBusy(false)
                handleBackupError(inspectRes.error, inspectRes.detail)
            }
        }
    }

    fun onRestorePassphraseChange(value: String) {
        _controls.update { it.copy(restorePassphraseInput = value) }
    }

    fun onAllowDuplicateRestoreChange(allow: Boolean) {
        _controls.update { it.copy(allowDuplicateRestoreOverride = allow) }
    }

    fun dismissRestoreDialog() {
        _controls.update {
            it.copy(
                pendingRestoreCandidate = null,
                restorePassphraseInput = "",
                allowDuplicateRestoreOverride = false
            )
        }
    }

    fun confirmExecuteRestore() {
        val candidate = _controls.value.pendingRestoreCandidate ?: return
        val passphrase = _controls.value.restorePassphraseInput
        val allowDuplicate = _controls.value.allowDuplicateRestoreOverride
        viewModelScope.launch {
            _controls.update { it.copy(pendingRestoreCandidate = null) }
            setBusy(true, 0.05f, R.string.p8_op_restoring_backup)
            val res = backupRepository.restoreFromBackupBytes(
                rawBytes = candidate.rawBytes,
                sourceLocation = candidate.preview.location,
                sourceFileName = candidate.preview.fileName,
                passphrase = passphrase,
                allowDuplicateRestore = allowDuplicate,
                onProgress = { p -> updateProgress(p) }
            )
            when (res) {
                is BackupResult.Success -> {
                    setBusy(false)
                    _controls.update { it.copy(lastRestoreSummary = res.data) }
                    setFeedback(
                        R.string.p8_msg_restore_completed,
                        detail = "${res.data.totalRecordsRestored} records",
                        isError = false
                    )
                }
                is BackupResult.Error -> {
                    setBusy(false)
                    handleBackupError(res.error, res.detail)
                }
            }
        }
    }

    fun dismissRestoreSummary() {
        _controls.update { it.copy(lastRestoreSummary = null) }
    }

    fun openPassphraseDialog() {
        _controls.update {
            it.copy(
                showPassphraseDialog = true,
                passphraseInput = "",
                passphraseConfirmInput = "",
                passphraseHintInput = dataState.value.settings.passphraseHint.orEmpty()
            )
        }
    }

    fun dismissPassphraseDialog() {
        _controls.update { it.copy(showPassphraseDialog = false) }
    }

    fun onPassphraseInputChange(v: String) = _controls.update { it.copy(passphraseInput = v) }
    fun onPassphraseConfirmChange(v: String) = _controls.update { it.copy(passphraseConfirmInput = v) }
    fun onPassphraseHintChange(v: String) = _controls.update { it.copy(passphraseHintInput = v) }

    fun saveRecoveryPassphrase() {
        val st = _controls.value
        if (st.passphraseInput.length < 6) {
            setFeedback(R.string.p8_err_passphrase_short, isError = true)
            return
        }
        if (st.passphraseInput != st.passphraseConfirmInput) {
            setFeedback(R.string.p8_err_passphrase_mismatch, isError = true)
            return
        }
        viewModelScope.launch {
            when (val res = backupRepository.saveRecoveryPassphrase(st.passphraseInput, st.passphraseHintInput)) {
                is BackupResult.Success -> {
                    _controls.update {
                        it.copy(
                            showPassphraseDialog = false,
                            passphraseInput = "",
                            passphraseConfirmInput = ""
                        )
                    }
                    setFeedback(R.string.p8_msg_passphrase_saved, isError = false)
                }
                is BackupResult.Error -> handleBackupError(res.error, res.detail)
            }
        }
    }

    fun openKeyRecoveryGuide() = _controls.update { it.copy(showKeyRecoveryGuide = true) }
    fun dismissKeyRecoveryGuide() = _controls.update { it.copy(showKeyRecoveryGuide = false) }

    fun selectHistoryFilter(filter: HistoryFilter) = _controls.update { it.copy(historyFilter = filter) }
    fun selectHistoryRecord(record: BackupRecord?) = _controls.update { it.copy(selectedHistoryRecord = record) }

    fun updateAutoBackupEnabled(enabled: Boolean) = updateSettings { s -> s.copy(autoBackupEnabled = enabled) }
    fun updateFrequency(freq: BackupFrequency) = updateSettings { s ->
        s.copy(
            frequency = freq,
            autoBackupEnabled = if (freq == BackupFrequency.MANUAL_ONLY) false else s.autoBackupEnabled
        )
    }
    fun updateGoogleDriveEnabled(enabled: Boolean) {
        if (enabled) {
            // Do not persist googleDriveEnabled=true until Drive OAuth succeeds.
            connectGoogleDriveAccount()
        } else {
            updateSettings { s -> s.copy(googleDriveEnabled = false) }
        }
    }
    fun updateFirebaseEnabled(enabled: Boolean) = updateSettings { s -> s.copy(firebaseEnabled = enabled) }
    fun updateWifiOnly(wifiOnly: Boolean) = updateSettings { s -> s.copy(wifiOnly = wifiOnly) }
    fun updateBackupReminder(enabled: Boolean) = updateSettings { s -> s.copy(backupReminderEnabled = enabled) }

    private fun updateSettings(transform: (BackupSettingsState) -> BackupSettingsState) {
        viewModelScope.launch {
            val next = transform(dataState.value.settings)
            backupRepository.updateBackupSettings(
                autoBackupEnabled = next.autoBackupEnabled,
                frequency = next.frequency,
                googleDriveEnabled = next.googleDriveEnabled,
                firebaseEnabled = next.firebaseEnabled,
                wifiOnly = next.wifiOnly,
                backupReminderEnabled = next.backupReminderEnabled
            )
            setFeedback(R.string.p8_msg_settings_saved, isError = false)
        }
    }

    fun clearFeedback() {
        _controls.update {
            it.copy(statusMessageRes = null, statusDetailText = null, isStatusError = false)
        }
    }

    private fun setBusy(busy: Boolean, progress: Float = 0f, @StringRes labelRes: Int? = null) {
        _controls.update {
            it.copy(isBusy = busy, progress = progress, activeOperationLabelRes = labelRes)
        }
    }

    private fun updateProgress(progress: Float) {
        _controls.update { it.copy(progress = progress.coerceIn(0f, 1f)) }
    }

    private fun setFeedback(@StringRes msgRes: Int, detail: String? = null, isError: Boolean) {
        _controls.update {
            it.copy(statusMessageRes = msgRes, statusDetailText = detail, isStatusError = isError)
        }
    }

    private fun handleBackupError(error: BackupError, detail: String?) {
        val msgRes = when (error) {
            BackupError.PASSPHRASE_NOT_SET -> R.string.p8_err_passphrase_required
            BackupError.PASSPHRASE_TOO_SHORT -> R.string.p8_err_passphrase_short
            BackupError.WRONG_PASSPHRASE -> R.string.p8_err_wrong_passphrase
            BackupError.CORRUPTED_FILE -> R.string.p8_err_corrupted_file
            BackupError.CHECKSUM_MISMATCH -> R.string.p8_err_checksum_mismatch
            BackupError.UNSUPPORTED_VERSION -> R.string.p8_err_unsupported_version
            BackupError.DUPLICATE_RESTORE -> R.string.p8_err_duplicate_restore
            BackupError.INTEGRITY_FAILED -> R.string.p8_err_integrity_failed
            BackupError.AUTH_REQUIRED -> R.string.p8_err_auth_required
            BackupError.AUTH_EXPIRED -> R.string.p8_err_auth_expired
            BackupError.NETWORK_UNAVAILABLE -> R.string.p8_err_network_unavailable
            BackupError.CLOUD_NOT_CONFIGURED -> R.string.p8_err_cloud_not_configured
            BackupError.ACCESS_DENIED -> R.string.p8_err_access_denied
            BackupError.FILE_TOO_LARGE -> R.string.p8_err_file_too_large
            BackupError.IO_ERROR -> R.string.p8_err_io_generic
        }
        setFeedback(msgRes, detail, isError = true)
    }

    class Factory(
        private val backupRepository: BackupRepository,
        private val connectivityMonitor: ConnectivityMonitor
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BackupViewModel(backupRepository, connectivityMonitor) as T
        }
    }
}
