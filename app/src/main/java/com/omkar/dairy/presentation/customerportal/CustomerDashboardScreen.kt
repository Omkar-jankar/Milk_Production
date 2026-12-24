package com.omkar.dairy.presentation.customerportal

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import com.omkar.dairy.data.receipt.PdfGenerator
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.CustomerCloudSlipMetadata
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.helper.dialHelplineNumber
import com.omkar.dairy.presentation.ledger.LedgerIsoDatePickerDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerDashboardScreen(
    viewModel: CustomerDashboardViewModel,
    settings: AppSettings,
    onLoggedOut: () -> Unit,
    onOpenSessionsAndDevices: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val loggedOut by viewModel.loggedOut.collectAsStateWithLifecycle()
    val helplineConfig by viewModel.helplineConfig.collectAsStateWithLifecycle()
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var previewSlipMeta by remember { mutableStateOf<CustomerCloudSlipMetadata?>(null) }
    var previewPages by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var pendingSaveSlip by remember { mutableStateOf<CustomerCloudSlipMetadata?>(null) }
    val scrollState = rememberScrollState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val downloadFailedMsg = appString(R.string.msg_cloud_slip_download_failed)
    val savedCopyMsg = appString(R.string.msg_receipt_saved_copy)
    val saveFailedMsg = appString(R.string.err_receipt_save_failed)
    val activeHelpline = helplineConfig?.number?.trim()?.takeIf { it.isNotEmpty() }
    val helplineCopiedMsg = activeHelpline?.let { appString(R.string.helpline_copied_msg, it) }.orEmpty()
    val helplineDialErrorMsg = activeHelpline?.let { appString(R.string.helpline_dial_error, it) }.orEmpty()

    val saveCopyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val slip = pendingSaveSlip
        pendingSaveSlip = null
        if (uri != null && slip != null) {
            viewModel.exportCloudSlipCopy(context, slip.slipId, uri) { ok ->
                scope.launch {
                    snackbarHostState.showSnackbar(if (ok) savedCopyMsg else saveFailedMsg)
                }
            }
        }
    }

    LaunchedEffect(loggedOut) {
        if (loggedOut) {
            viewModel.consumeLoggedOut()
            onLoggedOut()
        }
    }

    LaunchedEffect(state.selectedTab) {
        scrollState.scrollTo(0)
    }

    BackHandler {
        if (state.selectedTab != CustomerPortalTab.OVERVIEW) {
            viewModel.navigateHomeToOverview()
        } else {
            showLogoutDialog = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (state.selectedTab != CustomerPortalTab.OVERVIEW) {
                        IconButton(
                            onClick = { viewModel.navigateHomeToOverview() },
                            modifier = Modifier.testTag("customer_dashboard_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = appString(R.string.action_back)
                            )
                        }
                    }
                },
                title = {
                    Column {
                        Text(
                            text = state.profile?.dairyProfile?.dairyName
                                ?: state.profile?.authAccount?.dairyName
                                ?: appString(R.string.p12_cust_dash_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (state.selectedTab == CustomerPortalTab.OVERVIEW) {
                                appString(R.string.p12_cust_dash_readonly_badge)
                            } else {
                                appString(sectionTitleRes(state.selectedTab))
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.triggerManualRefresh() },
                        enabled = !state.isSyncing,
                        modifier = Modifier.testTag("customer_dashboard_refresh_button")
                    ) {
                        if (state.isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = appString(R.string.cust_sync_refresh)
                            )
                        }
                    }
                    IconButton(
                        onClick = { showLogoutDialog = true },
                        modifier = Modifier.testTag("customer_dashboard_logout_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = appString(R.string.settings_logout)
                        )
                    }
                }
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
            if (state.isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 720.dp)
                        .verticalScroll(scrollState)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("customer_dashboard_screen"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Customer Name and Profile Information
                    CustomerIdentityHeaderCard(profile = state.profile)

                    if (state.selectedTab == CustomerPortalTab.OVERVIEW) {
                        // 2. Today's Date and Date Picker
                        CustomerDateSelectorCard(
                            selectedDateIso = state.selectedDateIso,
                            isToday = state.dateMilkSummary.isToday,
                            onOpenDatePicker = { showDatePicker = true },
                            onSelectToday = viewModel::selectToday
                        )

                        // 3. Today's Cow Milk Summary
                        CustomerCowMilkSummaryCard(summary = state.dateMilkSummary)

                        // 4. Today's Buffalo Milk Summary
                        CustomerBuffaloMilkSummaryCard(summary = state.dateMilkSummary)

                        // 5. Total Milk Collection Summary
                        CustomerOverallMilkSummaryCard(summary = state.dateMilkSummary)

                        // 6. Today's Morning and Evening Milk Entry Details
                        CustomerTodayMilkEntriesSection(summary = state.dateMilkSummary)

                        // 7. Six Professional Icon-Based Clickable Menu Cards
                        CustomerMenuGridSection(
                            selectedTab = state.selectedTab,
                            onSelectTab = viewModel::selectTab
                        )
                    } else {
                        // Selected Read-Only Menu Screen Body (zero write/edit/delete mutations)
                        when (state.selectedTab) {
                            CustomerPortalTab.MILK_COLLECTION ->
                                CustomerMilkCollectionSection(state.profile, state.collections)

                            CustomerPortalTab.PAYMENTS ->
                                CustomerPaymentsSection(state.payments)

                            CustomerPortalTab.SELF_EXPENSE ->
                                CustomerSelfExpenseSection(
                                    summary = state.financialSummary,
                                    feedLedgerDetail = state.feedLedgerDetail,
                                    ledgerTransactions = state.ledgerTransactions
                                )

                            CustomerPortalTab.LEDGER ->
                                CustomerLedgerSection(state.ledgerTransactions)

                            CustomerPortalTab.ADVANCE ->
                                CustomerAdvanceSection(state.advances, state.advanceAdjustments)

                            CustomerPortalTab.ANIMAL_FEED ->
                                CustomerAnimalFeedSection(state.feedLedgerDetail)

                            CustomerPortalTab.STATEMENTS ->
                                CustomerStatementsSection(
                                    state = state,
                                    langCode = settings.language.code,
                                    onShiftMonth = viewModel::shiftMonth,
                                    onSelectCycle = viewModel::selectCycle,
                                    onReload = { viewModel.loadStatementsAndSlip(refreshCloudSlips = true) },
                                    onViewCloudSlipPdf = { slip ->
                                        viewModel.downloadAndOpenCloudSlip(slip.slipId) { file ->
                                            if (file != null && file.exists()) {
                                                scope.launch {
                                                    val pages = withContext(Dispatchers.IO) {
                                                        PdfGenerator.renderPdfPagesToBitmaps(file)
                                                    }
                                                    previewSlipMeta = slip
                                                    previewPages = pages
                                                }
                                            } else {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(downloadFailedMsg)
                                                }
                                            }
                                        }
                                    },
                                    onSaveCloudSlipCopy = { slip ->
                                        pendingSaveSlip = slip
                                        saveCopyLauncher.launch(slip.fileName)
                                    }
                                )

                            CustomerPortalTab.PROFILE ->
                                CustomerProfileSection(
                                    profile = state.profile,
                                    langCode = settings.language.code,
                                    onRequestLogout = { showLogoutDialog = true },
                                    onOpenSessionsAndDevices = onOpenSessionsAndDevices,
                                    helplineNumber = activeHelpline,
                                    onCallHelpline = { num ->
                                        if (!dialHelplineNumber(context, num)) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar(helplineDialErrorMsg)
                                            }
                                        }
                                    },
                                    onCopyHelpline = { num ->
                                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        cm.setPrimaryClip(android.content.ClipData.newPlainText("helpline", num))
                                        scope.launch {
                                            snackbarHostState.showSnackbar(helplineCopiedMsg)
                                        }
                                    }
                                )

                            CustomerPortalTab.OVERVIEW -> Unit
                        }

                        // Persistent 6 Icon Menu Cards with Active Selected Highlight
                        CustomerMenuGridSection(
                            selectedTab = state.selectedTab,
                            onSelectTab = viewModel::selectTab
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = state.selectedDateIso,
            onDateSelected = { pickedIso ->
                viewModel.selectDate(pickedIso)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false }
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text(appString(R.string.p12_cust_dash_logout_title)) },
            text = { Text(appString(R.string.p12_cust_dash_logout_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutDialog = false
                        viewModel.logout()
                    },
                    modifier = Modifier.testTag("customer_logout_confirm_button")
                ) {
                    Text(appString(R.string.settings_logout))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }

    previewSlipMeta?.let { slip ->
        AlertDialog(
            onDismissRequest = {
                previewSlipMeta = null
                previewPages = emptyList()
            },
            modifier = Modifier.testTag("customer_cloud_slip_preview_dialog"),
            title = {
                Text(
                    text = slip.receiptNumber.ifBlank { slip.fileName },
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                if (previewPages.isEmpty()) {
                    Text(appString(R.string.pdf_render_unavailable))
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(400.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(previewPages) { idx, bmp ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.White,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "${slip.fileName} page ${idx + 1}",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat())
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingSaveSlip = slip
                        saveCopyLauncher.launch(slip.fileName)
                    },
                    modifier = Modifier.testTag("customer_cloud_preview_save_copy_btn")
                ) {
                    Text(appString(R.string.action_save_pdf_copy))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        previewSlipMeta = null
                        previewPages = emptyList()
                    }
                ) {
                    Text(appString(R.string.action_close))
                }
            }
        )
    }
}

private fun sectionTitleRes(tab: CustomerPortalTab): Int {
    return when (tab) {
        CustomerPortalTab.OVERVIEW -> R.string.p12_cust_dash_title
        CustomerPortalTab.MILK_COLLECTION -> R.string.cust_menu_milk_collection
        CustomerPortalTab.PAYMENTS -> R.string.cust_menu_payment
        CustomerPortalTab.SELF_EXPENSE -> R.string.cust_menu_self_expense
        CustomerPortalTab.LEDGER -> R.string.p12_cust_dash_tab_ledger
        CustomerPortalTab.ADVANCE -> R.string.cust_menu_self_advance
        CustomerPortalTab.ANIMAL_FEED -> R.string.p13_cust_dash_tab_feed
        CustomerPortalTab.STATEMENTS -> R.string.cust_menu_statement_slip
        CustomerPortalTab.PROFILE -> R.string.cust_menu_self_info
    }
}
