package com.omkar.dairy.presentation.backup

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.BackupFrequency
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.RestoreExecutionSummary
import com.omkar.dairy.presentation.components.DairyPasswordField
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.util.Locale

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun formatBackupSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1.0) return "$bytes B"
    val mb = kb / 1024.0
    return if (mb < 1.0) {
        String.format(Locale.US, "%.1f KB", kb)
    } else {
        String.format(Locale.US, "%.2f MB", mb)
    }
}

@Composable
fun locationLabel(location: BackupLocation): String = when (location) {
    BackupLocation.LOCAL -> appString(R.string.p8_loc_local)
    BackupLocation.GOOGLE_DRIVE -> appString(R.string.p8_loc_google_drive)
    BackupLocation.FIREBASE -> appString(R.string.p8_loc_firebase)
}

@Composable
fun backupTypeLabel(type: BackupType): String = when (type) {
    BackupType.MANUAL -> appString(R.string.p8_type_manual)
    BackupType.AUTOMATIC -> appString(R.string.p8_type_automatic)
    BackupType.PRE_RESTORE_SAFETY -> appString(R.string.p8_type_safety)
}

@Composable
fun frequencyLabel(frequency: BackupFrequency): String = when (frequency) {
    BackupFrequency.DAILY -> appString(R.string.p8_freq_daily)
    BackupFrequency.WEEKLY -> appString(R.string.p15_backup_freq_weekly)
    BackupFrequency.EVERY_10_DAYS -> appString(R.string.p8_freq_10_days)
    BackupFrequency.MONTHLY -> appString(R.string.p8_freq_monthly)
    BackupFrequency.YEARLY -> appString(R.string.p8_freq_yearly)
    BackupFrequency.MANUAL_ONLY -> appString(R.string.p8_freq_manual)
}

@Composable
fun BackupStatusChip(status: BackupStatus, modifier: Modifier = Modifier) {
    val (bg, fg, icon, labelRes) = when (status) {
        BackupStatus.SUCCESSFUL -> Quad(
            OmkarColors.SuccessBg,
            OmkarColors.SuccessGreen,
            Icons.Rounded.CheckCircle,
            R.string.p8_status_successful
        )
        BackupStatus.PENDING -> Quad(
            OmkarColors.WarningBg,
            OmkarColors.WarningAmber,
            Icons.Rounded.Schedule,
            R.string.p8_status_pending
        )
        BackupStatus.IN_PROGRESS -> Quad(
            OmkarColors.MintSurface,
            OmkarColors.TealPrimary,
            Icons.Rounded.Sync,
            R.string.p8_status_in_progress
        )
        BackupStatus.FAILED -> Quad(
            OmkarColors.ErrorBg,
            OmkarColors.ErrorRed,
            Icons.Rounded.ErrorOutline,
            R.string.p8_status_failed
        )
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = bg,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = appString(labelRes),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
fun BackupConsentAndSnackbarEffect(
    controls: BackupUiControlsState,
    snackbarHostState: SnackbarHostState,
    viewModel: BackupViewModel
) {
    val driveConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onGoogleDriveConsentIntentResult(result.data)
    }

    LaunchedEffect(controls.pendingDriveConsentIntent) {
        val pending = controls.pendingDriveConsentIntent
        if (pending != null) {
            viewModel.consumePendingDriveIntentLaunched()
            driveConsentLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
        }
    }

    val statusBaseText = controls.statusMessageRes?.let { appString(it) }
    LaunchedEffect(controls.statusMessageRes, controls.statusDetailText) {
        if (statusBaseText != null) {
            val fullText = if (!controls.statusDetailText.isNullOrBlank()) {
                "$statusBaseText (${controls.statusDetailText})"
            } else {
                statusBaseText
            }
            snackbarHostState.showSnackbar(fullText)
            viewModel.clearFeedback()
        }
    }
}

@Composable
fun BackupProgressCard(controls: BackupUiControlsState) {
    if (!controls.isBusy) return
    val label = controls.activeOperationLabelRes?.let { appString(it) }
        ?: appString(R.string.p8_op_backing_up_all)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OmkarColors.MintSurface,
        border = BorderStroke(1.dp, OmkarColors.TealPrimary.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("backup_progress_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    color = OmkarColors.NavyInk,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${(controls.progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = OmkarColors.TealPrimary,
                    fontWeight = FontWeight.Bold
                )
            }
            LinearProgressIndicator(
                progress = { controls.progress.coerceIn(0.05f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = OmkarColors.TealPrimary,
                trackColor = OmkarColors.PureWhite
            )
        }
    }
}

@Composable
fun RecoveryPassphraseDialog(
    controls: BackupUiControlsState,
    viewModel: BackupViewModel
) {
    if (!controls.showPassphraseDialog) return
    var passVisible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = viewModel::dismissPassphraseDialog,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = OmkarColors.TealPrimary
            )
        },
        title = { Text(appString(R.string.p8_action_set_passphrase)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = appString(R.string.p8_key_recovery_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DairyPasswordField(
                    value = controls.passphraseInput,
                    onValueChange = viewModel::onPassphraseInputChange,
                    label = appString(R.string.p8_label_passphrase),
                    leadingIcon = Icons.Rounded.Lock,
                    passwordVisible = passVisible,
                    onToggleVisibility = { passVisible = !passVisible },
                    testTag = "backup_passphrase_input"
                )
                DairyPasswordField(
                    value = controls.passphraseConfirmInput,
                    onValueChange = viewModel::onPassphraseConfirmChange,
                    label = appString(R.string.p8_label_confirm_passphrase),
                    leadingIcon = Icons.Rounded.Lock,
                    passwordVisible = passVisible,
                    onToggleVisibility = { passVisible = !passVisible },
                    testTag = "backup_passphrase_confirm_input"
                )
                OutlinedTextField(
                    value = controls.passphraseHintInput,
                    onValueChange = viewModel::onPassphraseHintChange,
                    label = { Text(appString(R.string.p8_label_passphrase_hint)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_passphrase_hint_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = viewModel::saveRecoveryPassphrase,
                modifier = Modifier.testTag("save_passphrase_button")
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::dismissPassphraseDialog) {
                Text(appString(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun KeyRecoveryGuideDialog(
    show: Boolean,
    onDismiss: () -> Unit
) {
    if (!show) return
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = OmkarColors.TealPrimary
            )
        },
        title = { Text(appString(R.string.p8_key_recovery_title)) },
        text = {
            Text(
                text = appString(R.string.p8_key_recovery_body),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("key_recovery_guide_ok_button")
            ) {
                Text(appString(R.string.action_ok))
            }
        }
    )
}

@Composable
fun RestoreConfirmationDialog(
    controls: BackupUiControlsState,
    passphraseHint: String?,
    languageCode: String,
    viewModel: BackupViewModel
) {
    val candidate = controls.pendingRestoreCandidate ?: return
    val preview = candidate.preview
    var passVisible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = viewModel::dismissRestoreDialog,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Restore,
                contentDescription = null,
                tint = OmkarColors.TealPrimary
            )
        },
        title = { Text(appString(R.string.p8_restore_confirm_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = OmkarColors.MintSoftBackground,
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = preview.fileName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.NavyInk
                        )
                        Text(
                            text = "${appString(R.string.p8_label_backup_id)}: ${preview.backupId}",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            text = "${appString(R.string.p8_label_last_backup_date)}: ${
                                DateTimeFormatterUtil.formatTimestamp(preview.createdAtMillis, languageCode)
                            }",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            text = "${appString(R.string.p8_label_last_location)}: ${locationLabel(preview.location)} • ${
                                formatBackupSize(preview.fileSizeBytes)
                            }",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            text = "${appString(R.string.p8_label_version)}: v${preview.formatVersion} (DB v${preview.schemaVersion})",
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            text = "${appString(R.string.p8_label_checksum)}: ${preview.plaintextSha256.take(16)}…",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                        )
                    }
                }

                Text(
                    text = appString(R.string.p8_restore_warning_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!preview.isCompatible) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = OmkarColors.ErrorBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = appString(R.string.p8_err_unsupported_version),
                            style = MaterialTheme.typography.labelMedium,
                            color = OmkarColors.ErrorRed,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                if (preview.isAlreadyRestored) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = OmkarColors.WarningBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = OmkarColors.WarningAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = appString(R.string.p8_restore_duplicate_warning),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OmkarColors.WarningAmber
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Checkbox(
                                    checked = controls.allowDuplicateRestoreOverride,
                                    onCheckedChange = viewModel::onAllowDuplicateRestoreChange,
                                    modifier = Modifier.testTag("restore_duplicate_override_checkbox")
                                )
                                Text(
                                    text = appString(R.string.p8_restore_duplicate_override),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }

                DairyPasswordField(
                    value = controls.restorePassphraseInput,
                    onValueChange = viewModel::onRestorePassphraseChange,
                    label = appString(R.string.p8_label_passphrase),
                    leadingIcon = Icons.Rounded.Lock,
                    passwordVisible = passVisible,
                    onToggleVisibility = { passVisible = !passVisible },
                    testTag = "restore_passphrase_input"
                )
                if (!passphraseHint.isNullOrBlank()) {
                    Text(
                        text = "${appString(R.string.p8_label_passphrase_hint)}: $passphraseHint",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            val canConfirm = preview.isCompatible &&
                controls.restorePassphraseInput.isNotBlank() &&
                (!preview.isAlreadyRestored || controls.allowDuplicateRestoreOverride)
            Button(
                onClick = viewModel::confirmExecuteRestore,
                enabled = canConfirm,
                modifier = Modifier.testTag("confirm_execute_restore_button")
            ) {
                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(appString(R.string.p8_action_confirm_restore))
            }
        },
        dismissButton = {
            TextButton(onClick = viewModel::dismissRestoreDialog) {
                Text(appString(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun RestoreSuccessDialog(
    summary: RestoreExecutionSummary?,
    onDismiss: () -> Unit
) {
    if (summary == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = OmkarColors.SuccessGreen
            )
        },
        title = { Text(appString(R.string.p8_restore_success_title)) },
        text = {
            Text(
                text = appString(
                    R.string.p8_restore_success_body,
                    summary.totalRecordsRestored,
                    summary.safetyBackupId ?: "-"
                ),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("restore_success_ok_button")
            ) {
                Text(appString(R.string.action_ok))
            }
        }
    )
}
