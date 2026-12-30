package com.omkar.dairy.presentation.collection

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors

@Composable
fun BulkCollectionSelectionBar(
    selectedCount: Int,
    totalSelectableCount: Int,
    isBusy: Boolean,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onRequestBulkDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OmkarColors.ErrorBg,
        border = BorderStroke(1.dp, OmkarColors.ErrorRed.copy(alpha = 0.4f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("bulk_selection_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onClearSelection,
                    modifier = Modifier.testTag("bulk_clear_selection_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = appString(R.string.action_clear_selection),
                        tint = OmkarColors.ErrorRed
                    )
                }
                Text(
                    text = appString(R.string.r6_selected_count, selectedCount),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.ErrorRed
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (selectedCount < totalSelectableCount) {
                    IconButton(
                        onClick = onSelectAll,
                        modifier = Modifier.testTag("bulk_select_all_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SelectAll,
                            contentDescription = appString(R.string.r6_select_all),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Button(
                    onClick = onRequestBulkDelete,
                    enabled = !isBusy && selectedCount > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = OmkarColors.ErrorRed),
                    modifier = Modifier.testTag("bulk_delete_trigger_btn")
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(appString(R.string.r6_bulk_delete_action))
                }
            }
        }
    }
}

@Composable
fun BulkCollectionDeleteDialog(
    selectedCount: Int,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (reason: String) -> Unit
) {
    var reason by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.r6_bulk_delete_confirm_title, selectedCount)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = appString(R.string.r6_bulk_delete_confirm_desc, selectedCount),
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = {
                        reason = it
                        showError = false
                    },
                    label = { Text(appString(R.string.r6_reason_label)) },
                    isError = showError,
                    supportingText = if (showError) {
                        { Text(appString(R.string.p9_dialog_reason_required)) }
                    } else null,
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bulk_delete_reason_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (reason.trim().isEmpty()) {
                        showError = true
                    } else {
                        onConfirm(reason.trim())
                    }
                },
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = OmkarColors.ErrorRed),
                modifier = Modifier.testTag("bulk_delete_confirm_btn")
            ) {
                Text(appString(R.string.r6_bulk_delete_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        }
    )
}
