package com.omkar.dairy.presentation.reports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.data.receipt.PdfPrintHelper
import com.omkar.dairy.data.receipt.WhatsAppShareHelper
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportPdfPreviewScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.pdfPreviewState.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()
    val language by viewModel.activeLanguage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            viewModel.saveActiveReportPdfToUri(uri.toString())
        }
    }

    val snackbarText = snackbarRes?.let { appString(it) }
    LaunchedEffect(snackbarRes) {
        if (snackbarText != null) {
            snackbarHostState.showSnackbar(snackbarText)
            viewModel.consumeSnackbar()
        }
    }

    val shareFailedMsg = appString(R.string.msg_share_open_failed)
    val printOpenedMsg = appString(R.string.msg_print_opened)

    ReportScaffold(
        title = appString(R.string.p7_pdf_preview_title),
        onBack = onBack,
        showPdfExport = false,
        snackbarHostState = snackbarHostState
    ) {
        when {
            state.isGenerating || state.isRendering -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Text(
                            text = appString(R.string.p7_pdf_generating),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            state.errorText != null || state.pdf == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ReportEmptyCard(message = state.errorText ?: appString(R.string.p7_empty_report))
                }
            }

            else -> {
                val pdf = state.pdf!!
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("report_pdf_preview_screen"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = OmkarColors.MintSurface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = reportCategoryTitle(pdf.reportCategory),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                                Text(
                                    text = "${pdf.dateRangeLabel} • ${DateTimeFormatterUtil.formatTimestamp(pdf.generatedAtMillis, language.code)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${pdf.fileName} (${pdf.pageCount} pages)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    item {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { saveLauncher.launch(pdf.fileName) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("report_pdf_save_button")
                            ) {
                                Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(appString(R.string.action_save_pdf))
                            }

                            OutlinedButton(
                                onClick = {
                                    val ok = WhatsAppShareHelper.sharePdf(
                                        context = context,
                                        pdfFile = pdf.file,
                                        caption = "${pdf.fileName} (${pdf.dateRangeLabel})",
                                        preferWhatsApp = false
                                    )
                                    if (ok) {
                                        viewModel.logReportShareOrPrint("REPORT_PDF_SHARED")
                                    } else {
                                        scope.launch { snackbarHostState.showSnackbar(shareFailedMsg) }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("report_pdf_share_button")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(appString(R.string.action_share_pdf))
                            }

                            OutlinedButton(
                                onClick = {
                                    val ok = WhatsAppShareHelper.sharePdf(
                                        context = context,
                                        pdfFile = pdf.file,
                                        caption = "${pdf.fileName} (${pdf.dateRangeLabel})",
                                        preferWhatsApp = true
                                    )
                                    if (ok) {
                                        viewModel.logReportShareOrPrint("REPORT_PDF_WHATSAPP_SHARED")
                                    } else {
                                        scope.launch { snackbarHostState.showSnackbar(shareFailedMsg) }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("report_pdf_whatsapp_button")
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(appString(R.string.p15_action_share_whatsapp))
                            }

                            OutlinedButton(
                                onClick = {
                                    val ok = PdfPrintHelper.printPdfFile(
                                        context = context,
                                        pdfFile = pdf.file,
                                        jobName = pdf.fileName
                                    )
                                    if (ok) {
                                        viewModel.logReportShareOrPrint("REPORT_PDF_PRINTED")
                                        scope.launch { snackbarHostState.showSnackbar(printOpenedMsg) }
                                    } else {
                                        scope.launch { snackbarHostState.showSnackbar(shareFailedMsg) }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("report_pdf_print_button")
                            ) {
                                Icon(Icons.Rounded.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(appString(R.string.action_print_pdf))
                            }
                        }
                    }

                    if (state.pageBitmaps.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = OmkarColors.WarningBg,
                                border = BorderStroke(1.dp, OmkarColors.WarningAmber.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PictureAsPdf,
                                        contentDescription = null,
                                        tint = OmkarColors.WarningAmber
                                    )
                                    Text(
                                        text = appString(R.string.pdf_render_unavailable),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = OmkarColors.NavyInk
                                    )
                                }
                            }
                        }
                    } else {
                        itemsIndexed(state.pageBitmaps) { idx, bmp ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.White,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("report_pdf_page_${idx + 1}")
                            ) {
                                Column {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "${pdf.fileName} page ${idx + 1}",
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
                                            text = pdf.fileName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "${idx + 1} / ${state.pageBitmaps.size}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(20.dp)) }
                }
            }
        }
    }
}
