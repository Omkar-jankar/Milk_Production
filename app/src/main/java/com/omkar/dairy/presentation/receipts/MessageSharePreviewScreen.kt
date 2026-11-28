package com.omkar.dairy.presentation.receipts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.data.receipt.SmsShareHelper
import com.omkar.dairy.data.receipt.WhatsAppShareHelper
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageSharePreviewScreen(
    viewModel: ReceiptViewModel,
    onBack: () -> Unit
) {
    val draftState by viewModel.shareDraftState.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val snackText = snackbarRes?.let { appString(it) }
    LaunchedEffect(snackText) {
        if (snackText != null) {
            snackbarHostState.showSnackbar(snackText)
            viewModel.consumeSnackbar()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.title_message_share_preview)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("share_preview_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            val state = draftState
            if (state == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(appString(R.string.err_receipt_not_found))
                }
            } else {
                val draft = state.draft
                val pdfFile = draft.pdfFileUri?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                        .testTag("message_share_preview_screen"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header Summary
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = draft.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = draft.customerName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = draft.sourceDescription,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Customer Mobile
                    item {
                        OutlinedTextField(
                            value = state.editedMobile,
                            onValueChange = viewModel::updateDraftMobile,
                            label = { Text(appString(R.string.label_recipient_mobile)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Phone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("share_preview_mobile_input")
                        )
                    }

                    // Language + Format Switcher
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = appString(R.string.label_message_language),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = state.language == AppLanguage.MARATHI,
                                    onClick = { viewModel.updateDraftLanguage(AppLanguage.MARATHI) },
                                    label = { Text("मराठी (Marathi)") },
                                    modifier = Modifier.testTag("share_lang_mr")
                                )
                                FilterChip(
                                    selected = state.language == AppLanguage.ENGLISH,
                                    onClick = { viewModel.updateDraftLanguage(AppLanguage.ENGLISH) },
                                    label = { Text("English") },
                                    modifier = Modifier.testTag("share_lang_en")
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = !state.useShortSmsFormat,
                                    onClick = { viewModel.updateDraftSmsFormat(false) },
                                    label = { Text("WhatsApp Full") },
                                    modifier = Modifier.testTag("share_format_full")
                                )
                                FilterChip(
                                    selected = state.useShortSmsFormat,
                                    onClick = { viewModel.updateDraftSmsFormat(true) },
                                    label = { Text(appString(R.string.label_sms_short_preview)) },
                                    modifier = Modifier.testTag("share_format_sms")
                                )
                            }
                        }
                    }

                    // Editable Message Draft
                    item {
                        OutlinedTextField(
                            value = state.editedMessage,
                            onValueChange = viewModel::updateDraftMessage,
                            label = { Text(appString(R.string.label_editable_message)) },
                            minLines = 7,
                            maxLines = 14,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("share_preview_message_input")
                        )
                    }

                    // Safety & Compliance Notice
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = OmkarColors.MintSurface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = appString(R.string.share_safety_disclosure_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = appString(R.string.share_safety_disclosure_body),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OmkarColors.NavyInk
                                    )
                                }
                            }
                        }
                    }

                    // Action Buttons
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    val msg = state.editedMessage.trim()
                                    val mobile = state.editedMobile.trim()
                                    val ok = WhatsAppShareHelper.shareText(
                                        context = context,
                                        recipientMobile = mobile,
                                        message = msg,
                                        preferWhatsApp = true
                                    )
                                    if (ok) {
                                        viewModel.recordShareAction(
                                            channel = ShareChannel.WHATSAPP,
                                            customerId = draft.customerId,
                                            receiptId = draft.sourceReceiptId,
                                            mobile = mobile,
                                            summary = draft.title
                                        )
                                        viewModel.postSnackbar(R.string.msg_share_opened)
                                    } else {
                                        viewModel.postSnackbar(R.string.msg_share_open_failed)
                                    }
                                },
                                enabled = state.editedMessage.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("share_send_whatsapp_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(appString(R.string.action_share_whatsapp), fontWeight = FontWeight.Bold)
                            }

                            if (pdfFile != null) {
                                OutlinedButton(
                                    onClick = {
                                        val ok = WhatsAppShareHelper.sharePdf(
                                            context = context,
                                            pdfFile = pdfFile,
                                            caption = state.editedMessage.trim(),
                                            preferWhatsApp = true
                                        )
                                        if (ok) {
                                            viewModel.recordShareAction(
                                                channel = ShareChannel.WHATSAPP,
                                                customerId = draft.customerId,
                                                receiptId = draft.sourceReceiptId,
                                                mobile = state.editedMobile.trim(),
                                                summary = "PDF + Message: ${draft.title}"
                                            )
                                            viewModel.postSnackbar(R.string.msg_share_opened)
                                        } else {
                                            viewModel.postSnackbar(R.string.msg_share_open_failed)
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("share_send_pdf_whatsapp_button")
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(appString(R.string.action_share_pdf))
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    val msg = state.editedMessage.trim()
                                    val mobile = state.editedMobile.trim()
                                    val ok = SmsShareHelper.openSmsComposer(
                                        context = context,
                                        recipientMobile = mobile,
                                        message = msg
                                    )
                                    if (ok) {
                                        viewModel.recordShareAction(
                                            channel = ShareChannel.SMS,
                                            customerId = draft.customerId,
                                            receiptId = draft.sourceReceiptId,
                                            mobile = mobile,
                                            summary = draft.title
                                        )
                                        viewModel.postSnackbar(R.string.msg_share_opened)
                                    } else {
                                        viewModel.postSnackbar(R.string.msg_share_open_failed)
                                    }
                                },
                                enabled = state.editedMessage.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("share_send_sms_button")
                            ) {
                                Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(appString(R.string.action_share_sms))
                            }

                            OutlinedButton(
                                onClick = {
                                    val msg = state.editedMessage.trim()
                                    val ok = WhatsAppShareHelper.shareTextViaChooser(context, msg)
                                    if (ok) {
                                        viewModel.recordShareAction(
                                            channel = ShareChannel.CHOOSER,
                                            customerId = draft.customerId,
                                            receiptId = draft.sourceReceiptId,
                                            mobile = state.editedMobile.trim(),
                                            summary = draft.title
                                        )
                                        viewModel.postSnackbar(R.string.msg_share_opened)
                                    } else {
                                        viewModel.postSnackbar(R.string.msg_share_open_failed)
                                    }
                                },
                                enabled = state.editedMessage.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("share_send_chooser_button")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(appString(R.string.action_share_via_chooser))
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(24.dp)) }
                }
            }
        }
    }
}
