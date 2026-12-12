package com.omkar.dairy.presentation.collection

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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.customers.MilkTypeBadge
import com.omkar.dairy.presentation.customers.milkTypeLabel
import com.omkar.dairy.presentation.rates.pendingReasonLabel
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionDetailsScreen(
    viewModel: MilkCollectionViewModel,
    collectionId: Long,
    settings: AppSettings,
    onBack: () -> Unit,
    onEditCollection: (Long) -> Unit,
    onGenerateReceiptPdf: (Long) -> Unit = {},
    onShareCollection: (Long) -> Unit = {},
    onOpenCorrectedCollection: (Long) -> Unit = {}
) {
    val detailsFlow = remember(collectionId) { viewModel.observeCollectionDetails(collectionId) }
    val state by detailsFlow.collectAsStateWithLifecycle(initialValue = CollectionDetailsUiState())
    val detailsFeedback by viewModel.detailsFeedback.collectAsStateWithLifecycle()
    val detailsBusy by viewModel.detailsBusy.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showSoftDeleteDialog by remember { mutableStateOf(false) }
    var softDeleteReason by remember { mutableStateOf("") }
    var softDeleteReasonError by remember { mutableStateOf(false) }

    var showReverseDialog by remember { mutableStateOf(false) }
    var createCorrectionEntry by remember { mutableStateOf(false) }
    var correctedLitersText by remember { mutableStateOf("") }
    var correctedFatText by remember { mutableStateOf("") }
    var correctedSnfText by remember { mutableStateOf("") }
    var reverseReason by remember { mutableStateOf("") }
    var reverseReasonError by remember { mutableStateOf(false) }

    val feedbackText = detailsFeedback?.let { appString(it) }
    LaunchedEffect(feedbackText) {
        if (feedbackText != null) {
            snackbarHostState.showSnackbar(feedbackText)
            viewModel.consumeDetailsFeedback()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.collection_details_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("collection_details_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    state.collection?.let { record ->
                        if (!record.isReversed) {
                            IconButton(
                                onClick = { onEditCollection(record.collectionId) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("collection_details_edit_icon_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = appString(R.string.action_edit)
                                )
                            }
                        }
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
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }

                state.collection == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(appString(R.string.err_collection_not_found))
                    }
                }

                else -> {
                    val record = state.collection!!
                    val langCode = settings.language.code

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 620.dp)
                            .testTag("collection_details_screen"),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.8f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = record.customerCodeSnapshot,
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.ExtraBold
                                                ),
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            SessionBadge(session = record.session)
                                            MilkTypeBadge(milkType = record.milkType)
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = record.customerNameSnapshot,
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (record.isReversed) {
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = OmkarColors.ErrorBg,
                                                border = BorderStroke(1.dp, OmkarColors.ErrorRed.copy(alpha = 0.5f)),
                                                modifier = Modifier.testTag("collection_reversed_badge")
                                            ) {
                                                Text(
                                                    text = appString(R.string.p9_status_reversed),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = OmkarColors.ErrorRed,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (record.isReversed) {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = OmkarColors.ErrorBg,
                                            border = BorderStroke(1.dp, OmkarColors.ErrorRed.copy(alpha = 0.4f)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("collection_reversed_banner")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.WarningAmber,
                                                    contentDescription = null,
                                                    tint = OmkarColors.ErrorRed,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = record.reversedReason?.takeIf { it.isNotBlank() }?.let {
                                                        "${appString(R.string.p9_status_reversed)}: $it"
                                                    } ?: appString(R.string.p9_status_reversed),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = OmkarColors.ErrorRed
                                                )
                                            }
                                        }
                                    }

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                                    DetailPair(
                                        appString(R.string.label_collection_date),
                                        DateTimeFormatterUtil.formatIndianDate(record.collectionDate)
                                    )
                                    DetailPair(
                                        appString(R.string.label_customer_mobile),
                                        record.mobileNumberSnapshot
                                    )
                                    DetailPair(
                                        appString(R.string.label_collection_session),
                                        sessionLabel(record.session)
                                    )
                                    DetailPair(
                                        appString(R.string.label_collection_milk_type),
                                        milkTypeLabel(record.milkType)
                                    )
                                    DetailPair(
                                        appString(R.string.label_milk_liters),
                                        appString(R.string.unit_liters_format, record.liters)
                                    )
                                    DetailPair(
                                        appString(R.string.label_milk_fat),
                                        String.format(Locale.US, "%.2f", record.fat)
                                    )
                                    DetailPair(
                                        appString(R.string.label_milk_snf),
                                        String.format(Locale.US, "%.2f", record.snf)
                                    )

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = appString(R.string.label_rate_status),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        RateStatusBadge(rateStatus = record.rateStatus)
                                    }

                                    if (record.rateStatus == RateStatus.CALCULATED &&
                                        record.ratePerLiter != null &&
                                        record.totalAmount != null
                                    ) {
                                        DetailPair(
                                            appString(R.string.label_rate_per_liter),
                                            CollectionMoneyCalculator.formatCurrency(record.ratePerLiter)
                                        )
                                        DetailPair(
                                            appString(R.string.label_total_amount),
                                            CollectionMoneyCalculator.formatCurrency(record.totalAmount),
                                            valueColor = OmkarColors.SuccessGreen
                                        )
                                        record.rateSourceId?.let { src ->
                                            DetailPair(appString(R.string.label_rate_source), src)
                                        }
                                        record.calculationVersion?.let { ver ->
                                            DetailPair(appString(R.string.label_calculation_version), ver)
                                        }
                                    } else {
                                        DetailPair(
                                            appString(R.string.label_rate_per_liter),
                                            appString(R.string.rate_chart_unavailable),
                                            valueColor = OmkarColors.WarningAmber
                                        )
                                        DetailPair(
                                            appString(R.string.label_total_amount),
                                            appString(R.string.rate_status_pending),
                                            valueColor = OmkarColors.WarningAmber
                                        )
                                        DetailPair(
                                            appString(R.string.label_pending_reason),
                                            pendingReasonLabel(record.pendingReason),
                                            valueColor = OmkarColors.WarningAmber
                                        )
                                    }

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                                    DetailPair(
                                        appString(R.string.label_created_date),
                                        DateTimeFormatterUtil.formatTimestamp(record.createdAt, langCode)
                                    )
                                    DetailPair(
                                        appString(R.string.label_last_modified_date),
                                        DateTimeFormatterUtil.formatTimestamp(record.modifiedAt, langCode)
                                    )
                                }
                            }
                        }

                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { onGenerateReceiptPdf(record.collectionId) },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(50.dp)
                                            .testTag("collection_details_pdf_button")
                                    ) {
                                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(appString(R.string.action_generate_receipt_pdf), fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { onShareCollection(record.collectionId) },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(50.dp)
                                            .testTag("collection_details_share_button")
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(appString(R.string.action_share_summary), fontWeight = FontWeight.Bold)
                                    }
                                }
                                OutlinedButton(
                                    onClick = { onEditCollection(record.collectionId) },
                                    enabled = !record.isReversed && !detailsBusy,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("collection_details_edit_button")
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(appString(R.string.action_edit), fontWeight = FontWeight.Bold)
                                }

                                if (!record.isReversed) {
                                    if (record.rateStatus == RateStatus.CALCULATED) {
                                        OutlinedButton(
                                            onClick = {
                                                createCorrectionEntry = false
                                                correctedLitersText = String.format(Locale.US, "%.2f", record.liters)
                                                correctedFatText = String.format(Locale.US, "%.2f", record.fat)
                                                correctedSnfText = String.format(Locale.US, "%.2f", record.snf)
                                                reverseReason = ""
                                                reverseReasonError = false
                                                showReverseDialog = true
                                            },
                                            enabled = !detailsBusy,
                                            shape = RoundedCornerShape(14.dp),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error
                                            ),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.7f)),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("collection_reverse_correct_button")
                                        ) {
                                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(appString(R.string.p9_action_reverse_correct_collection), fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            softDeleteReason = ""
                                            softDeleteReasonError = false
                                            showSoftDeleteDialog = true
                                        },
                                        enabled = !detailsBusy,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = MaterialTheme.colorScheme.error
                                        ),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.7f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("collection_soft_delete_button")
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(appString(R.string.action_delete), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        // Audit Log
                        item {
                            Text(
                                text = appString(R.string.section_collection_audit),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    if (state.activities.isEmpty()) {
                                        Text(
                                            text = appString(R.string.activity_empty),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        state.activities.forEachIndexed { idx, item ->
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.History,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = item.description,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                        Text(
                                                            text = DateTimeFormatterUtil.formatTimestamp(
                                                                item.createdAt,
                                                                langCode
                                                            ),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                                item.previousValue?.let { prev ->
                                                    Text(
                                                        text = "${appString(R.string.label_previous_value)}: $prev",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = OmkarColors.ErrorRed
                                                    )
                                                }
                                                item.newValue?.let { next ->
                                                    Text(
                                                        text = "${appString(R.string.label_new_value)}: $next",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = OmkarColors.SuccessGreen
                                                    )
                                                }
                                            }
                                            if (idx < state.activities.lastIndex) {
                                                HorizontalDivider(
                                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    if (showSoftDeleteDialog) {
                        AlertDialog(
                            onDismissRequest = { showSoftDeleteDialog = false },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            title = { Text(appString(R.string.delete_milk_entry_title)) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = appString(R.string.confirm_delete_milk_entry_question),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            DetailPair(
                                                appString(R.string.label_collection_customer),
                                                "${record.customerNameSnapshot} (${record.customerCodeSnapshot})"
                                            )
                                            DetailPair(
                                                appString(R.string.label_collection_date),
                                                DateTimeFormatterUtil.formatIndianDate(record.collectionDate)
                                            )
                                            DetailPair(
                                                appString(R.string.label_collection_milk_type),
                                                milkTypeLabel(record.milkType)
                                            )
                                            DetailPair(
                                                appString(R.string.label_milk_liters),
                                                appString(R.string.unit_liters_format, record.liters)
                                            )
                                        }
                                    }
                                    OutlinedTextField(
                                        value = softDeleteReason,
                                        onValueChange = {
                                            softDeleteReason = it
                                            softDeleteReasonError = false
                                        },
                                        label = { Text(appString(R.string.label_delete_reason_optional)) },
                                        maxLines = 2,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("collection_soft_delete_reason_input")
                                    )
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        val clean = softDeleteReason.trim()
                                        showSoftDeleteDialog = false
                                        viewModel.softDeleteCollection(record.collectionId, clean) {
                                            onBack()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.testTag("confirm_collection_soft_delete_button")
                                ) {
                                    Text(appString(R.string.action_delete))
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showSoftDeleteDialog = false }) {
                                    Text(appString(R.string.p9_common_cancel))
                                }
                            }
                        )
                    }

                    if (showReverseDialog) {
                        AlertDialog(
                            onDismissRequest = { showReverseDialog = false },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Restore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            title = { Text(appString(R.string.p9_dialog_reverse_collection_title)) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        RadioButton(
                                            selected = !createCorrectionEntry,
                                            onClick = { createCorrectionEntry = false }
                                        )
                                        Text(
                                            text = appString(R.string.p9_dialog_reverse_only),
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        RadioButton(
                                            selected = createCorrectionEntry,
                                            onClick = { createCorrectionEntry = true }
                                        )
                                        Text(
                                            text = appString(R.string.p9_dialog_reverse_and_correct),
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    if (createCorrectionEntry) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = correctedLitersText,
                                                onValueChange = { correctedLitersText = it },
                                                label = { Text(appString(R.string.label_milk_liters)) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = correctedFatText,
                                                onValueChange = { correctedFatText = it },
                                                label = { Text(appString(R.string.label_milk_fat)) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            OutlinedTextField(
                                                value = correctedSnfText,
                                                onValueChange = { correctedSnfText = it },
                                                label = { Text(appString(R.string.label_milk_snf)) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }

                                    OutlinedTextField(
                                        value = reverseReason,
                                        onValueChange = {
                                            reverseReason = it
                                            reverseReasonError = false
                                        },
                                        label = { Text(appString(R.string.p9_dialog_reason_label)) },
                                        isError = reverseReasonError,
                                        supportingText = if (reverseReasonError) {
                                            { Text(appString(R.string.p9_dialog_reason_required)) }
                                        } else null,
                                        maxLines = 3,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("collection_reverse_reason_input")
                                    )
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        if (reverseReason.trim().isEmpty()) {
                                            reverseReasonError = true
                                        } else {
                                            val clean = reverseReason.trim()
                                            showReverseDialog = false
                                            viewModel.reverseOrCorrectCollection(
                                                collectionId = record.collectionId,
                                                reason = clean,
                                                createCorrectionEntry = createCorrectionEntry,
                                                correctedLitersText = correctedLitersText,
                                                correctedFatText = correctedFatText,
                                                correctedSnfText = correctedSnfText
                                            ) { returnedId ->
                                                if (returnedId != record.collectionId) {
                                                    onOpenCorrectedCollection(returnedId)
                                                }
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.testTag("confirm_collection_reverse_button")
                                ) {
                                    Text(appString(R.string.p9_common_confirm))
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showReverseDialog = false }) {
                                    Text(appString(R.string.p9_common_cancel))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailPair(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            modifier = Modifier.weight(0.55f)
        )
    }
}
