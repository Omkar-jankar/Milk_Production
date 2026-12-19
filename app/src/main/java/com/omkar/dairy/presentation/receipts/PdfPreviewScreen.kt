package com.omkar.dairy.presentation.receipts

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.data.receipt.PdfPrintHelper
import com.omkar.dairy.data.receipt.WhatsAppShareHelper
import com.omkar.dairy.domain.model.CloudSlipSyncStatus
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReceiptStatus
import com.omkar.dairy.domain.model.ReceiptType
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PdfPreviewScreen(
    viewModel: ReceiptViewModel,
    receiptId: Long,
    onBack: () -> Unit,
    onOpenSharePreview: (Long, ShareChannel) -> Unit
) {
    val state by viewModel.previewState.collectAsStateWithLifecycle()
    val errorRes by viewModel.errorRes.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()
    val language by viewModel.activeLanguage.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(receiptId) {
        viewModel.loadReceiptPreview(receiptId)
    }

    val errText = errorRes?.let { appString(it) }
    LaunchedEffect(errText) {
        if (errText != null) {
            snackbarHostState.showSnackbar(errText)
            viewModel.consumeError()
        }
    }

    val snackText = snackbarRes?.let { appString(it) }
    LaunchedEffect(snackText) {
        if (snackText != null) {
            snackbarHostState.showSnackbar(snackText)
            viewModel.consumeSnackbar()
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            viewModel.saveReceiptCopyToUri(receiptId, uri.toString())
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.title_pdf_preview)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("pdf_preview_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.regenerateActiveReceipt(receiptId) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("pdf_preview_regenerate_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = appString(R.string.action_regenerate_pdf)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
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
            when {
                state.isLoading -> {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = appString(R.string.pdf_generating_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                state.receipt == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(appString(R.string.err_receipt_not_found))
                    }
                }

                else -> {
                    val receipt = state.receipt!!
                    val pdfFile = receipt.fileUri?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                            .testTag("pdf_preview_screen"),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Receipt Header Metadata Card
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = receipt.receiptNumber,
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.ExtraBold
                                                ),
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                        ReceiptStatusBadge(status = receipt.status)
                                    }

                                    Text(
                                        text = receiptTypeLabel(receipt.receiptType),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${receipt.customerCode} • ${receipt.customerName}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = DateTimeFormatterUtil.formatTimestamp(receipt.generatedAt, language.code),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        val amtDisplay = when {
                                            receipt.rateStatusSnapshot == RateStatus.PENDING &&
                                                receipt.receiptType == ReceiptType.MILK_COLLECTION ->
                                                appString(R.string.rate_status_pending)

                                            receipt.amount != null ->
                                                CollectionMoneyCalculator.formatCurrency(receipt.amount)

                                            else -> ""
                                        }
                                        if (amtDisplay.isNotEmpty()) {
                                            Text(
                                                text = amtDisplay,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (receipt.rateStatusSnapshot == RateStatus.PENDING) {
                                                    OmkarColors.WarningAmber
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                }
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${appString(R.string.label_file_name)}: ${receipt.fileName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        // Action Buttons Row
                        item {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { viewModel.saveReceiptToCustomerAccount(receipt.receiptId) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("pdf_save_to_account_button")
                                ) {
                                    Icon(Icons.Rounded.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_save_to_account))
                                }

                                OutlinedButton(
                                    onClick = {
                                        if (pdfFile != null) {
                                            val ok = WhatsAppShareHelper.sharePdf(
                                                context = context,
                                                pdfFile = pdfFile,
                                                caption = "${receipt.receiptNumber} - ${receipt.customerName}",
                                                preferWhatsApp = true
                                            )
                                            if (ok) {
                                                viewModel.recordShareAction(
                                                    channel = ShareChannel.WHATSAPP,
                                                    customerId = receipt.customerId,
                                                    receiptId = receipt.receiptId,
                                                    mobile = receipt.customerMobile,
                                                    summary = "Shared PDF ${receipt.receiptNumber}"
                                                )
                                                viewModel.postSnackbar(R.string.msg_share_opened)
                                            } else {
                                                viewModel.postSnackbar(R.string.msg_share_open_failed)
                                            }
                                        } else {
                                            viewModel.postSnackbar(R.string.err_receipt_file_missing)
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("pdf_share_whatsapp_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_share_whatsapp))
                                }

                                OutlinedButton(
                                    onClick = {
                                        if (pdfFile != null) {
                                            val ok = WhatsAppShareHelper.sharePdf(
                                                context = context,
                                                pdfFile = pdfFile,
                                                caption = "${receipt.receiptNumber} - ${receipt.customerName}",
                                                preferWhatsApp = false
                                            )
                                            if (ok) {
                                                viewModel.recordShareAction(
                                                    channel = ShareChannel.CHOOSER,
                                                    customerId = receipt.customerId,
                                                    receiptId = receipt.receiptId,
                                                    mobile = receipt.customerMobile,
                                                    summary = "Shared PDF ${receipt.receiptNumber} via Sharesheet"
                                                )
                                                viewModel.postSnackbar(R.string.msg_share_opened)
                                            } else {
                                                viewModel.postSnackbar(R.string.msg_share_open_failed)
                                            }
                                        } else {
                                            viewModel.postSnackbar(R.string.err_receipt_file_missing)
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("pdf_share_chooser_button")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_share_pdf))
                                }

                                OutlinedButton(
                                    onClick = {
                                        onOpenSharePreview(receipt.receiptId, ShareChannel.SMS)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("pdf_share_sms_button")
                                ) {
                                    Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_share_sms))
                                }

                                OutlinedButton(
                                    onClick = {
                                        saveLauncher.launch(receipt.fileName)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("pdf_save_copy_button")
                                ) {
                                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_save_pdf_copy))
                                }

                                OutlinedButton(
                                    onClick = {
                                        if (pdfFile != null) {
                                            val ok = PdfPrintHelper.printPdfFile(
                                                context = context,
                                                pdfFile = pdfFile,
                                                jobName = receipt.receiptNumber
                                            )
                                            if (ok) {
                                                viewModel.postSnackbar(R.string.msg_print_opened)
                                            } else {
                                                viewModel.postSnackbar(R.string.msg_share_open_failed)
                                            }
                                        } else {
                                            viewModel.postSnackbar(R.string.err_receipt_file_missing)
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.testTag("pdf_print_button")
                                ) {
                                    Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_print_pdf))
                                }

                                OutlinedButton(
                                    onClick = { viewModel.regenerateActiveReceipt(receipt.receiptId) },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.testTag("pdf_regenerate_button")
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_regenerate_pdf))
                                }
                            }
                        }

                        // Multi-Page Rendered Bitmaps
                        if (state.pages.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = OmkarColors.WarningBg,
                                    border = BorderStroke(1.dp, OmkarColors.WarningAmber.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PictureAsPdf,
                                            contentDescription = null,
                                            tint = OmkarColors.WarningAmber,
                                            modifier = Modifier.size(36.dp)
                                        )
                                        Text(
                                            text = appString(R.string.pdf_render_unavailable),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = OmkarColors.NavyInk
                                        )
                                        Button(
                                            onClick = { viewModel.regenerateActiveReceipt(receipt.receiptId) }
                                        ) {
                                            Text(appString(R.string.action_regenerate_pdf))
                                        }
                                    }
                                }
                            }
                        } else {
                            itemsIndexed(state.pages) { idx, bmp ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.White,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    shadowElevation = 2.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pdf_page_card_${idx + 1}")
                                ) {
                                    Column {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "${receipt.receiptNumber} page ${idx + 1}",
                                            contentScale = ContentScale.FillWidth,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(
                                                    bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                                                )
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(OmkarColors.MintSoftBackground)
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = receipt.receiptNumber,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = "${idx + 1} / ${state.pages.size}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item { Spacer(modifier = Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
fun ReceiptStatusBadge(status: ReceiptStatus) {
    val (bg, fg, labelRes) = when (status) {
        ReceiptStatus.GENERATED -> Triple(OmkarColors.MintSurface, OmkarColors.TealPrimary, R.string.receipt_status_generated)
        ReceiptStatus.SAVED -> Triple(OmkarColors.SuccessBg, OmkarColors.SuccessGreen, R.string.receipt_status_saved)
        ReceiptStatus.SHARED -> Triple(OmkarColors.BuffaloCardBg, OmkarColors.BuffaloAccent, R.string.receipt_status_shared)
        ReceiptStatus.REGENERATED -> Triple(OmkarColors.WarningBg, OmkarColors.WarningAmber, R.string.receipt_status_regenerated)
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = bg
    ) {
        Text(
            text = appString(labelRes),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun receiptTypeLabel(type: ReceiptType): String = appString(receiptTypeStringRes(type))

@StringRes
fun receiptTypeStringRes(type: ReceiptType): Int = when (type) {
    ReceiptType.MILK_COLLECTION -> R.string.receipt_type_milk
    ReceiptType.PAYMENT -> R.string.receipt_type_payment
    ReceiptType.ADVANCE -> R.string.receipt_type_advance
    ReceiptType.CUSTOMER_LEDGER_STATEMENT -> R.string.receipt_type_ledger_statement
    ReceiptType.MONTHLY_STATEMENT -> R.string.receipt_type_monthly_statement
    ReceiptType.ANIMAL_FEED_SALE -> R.string.p13_receipt_type_feed_sale
    ReceiptType.ANIMAL_FEED_PAYMENT -> R.string.p13_receipt_type_feed_payment
}
