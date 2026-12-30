package com.omkar.dairy.presentation.collection

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Scale
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.domain.usecase.CollectionValidation
import com.omkar.dairy.domain.usecase.MetricVariationDetail
import com.omkar.dairy.domain.usecase.MilkVariationSummary
import com.omkar.dairy.domain.usecase.VariationStatus
import com.omkar.dairy.presentation.components.DairyFormTextField
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.customers.MilkTypeBadge
import com.omkar.dairy.presentation.customers.milkTypeLabel
import com.omkar.dairy.presentation.rates.pendingReasonLabel
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MilkCollectionFormScreen(
    viewModel: MilkCollectionViewModel,
    collectionId: Long?,
    initialDateIso: String?,
    initialSession: CollectionSession?,
    onBack: () -> Unit,
    onSavedSuccess: (Long) -> Unit,
    onOpenRateChart: () -> Unit = {}
) {
    val state by viewModel.formState.collectAsStateWithLifecycle()
    val activeCustomers by viewModel.activeCustomers.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showDatePicker by remember { mutableStateOf(false) }
    var showCustomerPicker by remember { mutableStateOf(false) }
    var customerSearchQuery by remember { mutableStateOf("") }

    LaunchedEffect(collectionId, initialDateIso, initialSession) {
        if (collectionId == null) {
            viewModel.prepareAddForm(
                initialDateIso = initialDateIso ?: DateTimeFormatterUtil.todayIsoDate(),
                initialSession = initialSession ?: CollectionSession.MORNING
            )
        } else {
            viewModel.loadCollectionForEdit(collectionId)
        }
    }

    LaunchedEffect(state.savedCollectionId) {
        val savedId = state.savedCollectionId
        if (savedId != null) {
            viewModel.consumeSavedEvent()
            onSavedSuccess(savedId)
        }
    }

    val snackMsg = state.snackbarMessageRes?.let { appString(it) }
    LaunchedEffect(snackMsg) {
        if (snackMsg != null) {
            snackbarHostState.showSnackbar(snackMsg)
            viewModel.consumeSnackbar()
        }
    }

    BackHandler {
        viewModel.requestDiscard(onBack)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (state.isEditMode) {
                            appString(R.string.collection_form_edit_title)
                        } else {
                            appString(R.string.collection_form_add_title)
                        }
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.requestDiscard(onBack) },
                        modifier = Modifier.testTag("collection_form_back_button")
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
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = viewModel::requestReset,
                        enabled = !state.isSaving && !state.isEvaluatingVariation,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("collection_reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = appString(R.string.action_reset_form),
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Button(
                        onClick = viewModel::submitForm,
                        enabled = !state.isSaving && !state.isEvaluatingVariation && !state.isLoadingRecord,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1.35f)
                            .height(52.dp)
                            .testTag("collection_save_button")
                    ) {
                        if (state.isSaving || state.isEvaluatingVariation) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Save,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (state.isEditMode) {
                                    appString(R.string.action_update_collection)
                                } else {
                                    appString(R.string.action_save_collection)
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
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
            if (state.isLoadingRecord) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 580.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("milk_collection_form_screen"),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // A. Date Field (DD/MM/YYYY)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = appString(R.string.label_collection_date),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (state.dateError != null) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable { showDatePicker = true }
                                .testTag("collection_date_picker")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CalendarMonth,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = DateTimeFormatterUtil.formatIndianDate(state.collectionDateIso),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = appString(R.string.action_change_customer),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        state.dateError?.let { errId ->
                            Text(
                                text = appString(errId),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }

                    // B. Collection Session (Morning / Evening)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = appString(R.string.label_collection_session),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SelectionTileCard(
                                label = appString(R.string.session_morning),
                                icon = Icons.Rounded.WbSunny,
                                selected = state.session == CollectionSession.MORNING,
                                enabled = true,
                                onClick = { viewModel.onSessionSelected(CollectionSession.MORNING) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("session_card_MORNING")
                            )
                            SelectionTileCard(
                                label = appString(R.string.session_evening),
                                icon = Icons.Rounded.NightsStay,
                                selected = state.session == CollectionSession.EVENING,
                                enabled = true,
                                onClick = { viewModel.onSessionSelected(CollectionSession.EVENING) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("session_card_EVENING")
                            )
                        }
                    }

                    // C. Customer Selection (Active customers search)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = appString(R.string.label_collection_customer),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val selected = state.selectedCustomer
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected != null) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                1.dp,
                                if (state.customerError != null) MaterialTheme.colorScheme.error
                                else if (selected != null) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable {
                                    customerSearchQuery = ""
                                    showCustomerPicker = true
                                }
                                .testTag("collection_customer_selector")
                        ) {
                            if (selected != null) {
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
                                            color = MaterialTheme.colorScheme.primary
                                        ) {
                                            Text(
                                                text = selected.customerCode,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            MilkTypeBadge(milkType = selected.milkType)
                                            Text(
                                                text = appString(R.string.action_change_customer),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    Text(
                                        text = selected.customerName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${selected.mobileNumber} • ${selected.village}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PersonSearch,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = appString(R.string.collection_customer_tap_to_select),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        state.customerError?.let { errId ->
                            Text(
                                text = appString(errId),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }

                    // D. Milk Type Selection (Enforced against customer registration)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = appString(R.string.label_collection_milk_type),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val selectedCustomer = state.selectedCustomer
                        val cowAllowed = selectedCustomer == null ||
                            CollectionValidation.isMilkTypeAllowedForCustomer(selectedCustomer.milkType, MilkType.COW)
                        val buffaloAllowed = selectedCustomer == null ||
                            CollectionValidation.isMilkTypeAllowedForCustomer(selectedCustomer.milkType, MilkType.BUFFALO)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SelectionTileCard(
                                label = appString(R.string.milk_type_cow),
                                icon = Icons.Rounded.WaterDrop,
                                selected = state.milkType == MilkType.COW,
                                enabled = cowAllowed,
                                onClick = { viewModel.onMilkTypeSelected(MilkType.COW) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("milk_type_card_COW")
                            )
                            SelectionTileCard(
                                label = appString(R.string.milk_type_buffalo),
                                icon = Icons.Rounded.WaterDrop,
                                selected = state.milkType == MilkType.BUFFALO,
                                enabled = buffaloAllowed,
                                onClick = { viewModel.onMilkTypeSelected(MilkType.BUFFALO) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("milk_type_card_BUFFALO")
                            )
                        }
                        if (selectedCustomer != null && selectedCustomer.milkType != MilkType.BOTH) {
                            Text(
                                text = appString(
                                    R.string.collection_milk_type_locked_note,
                                    milkTypeLabel(selectedCustomer.milkType)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                        state.milkTypeError?.let { errId ->
                            Text(
                                text = appString(errId),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }

                    // E. Quantity & Quality Card
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            DairyFormTextField(
                                value = state.litersText,
                                onValueChange = viewModel::onLitersChanged,
                                label = appString(R.string.label_milk_liters),
                                leadingIcon = Icons.Rounded.Scale,
                                keyboardType = KeyboardType.Decimal,
                                testTag = "collection_liters_input",
                                errorText = state.litersError?.let { appString(it) }
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                DairyFormTextField(
                                    value = state.fatText,
                                    onValueChange = viewModel::onFatChanged,
                                    label = appString(R.string.label_milk_fat),
                                    leadingIcon = Icons.Rounded.Science,
                                    keyboardType = KeyboardType.Decimal,
                                    testTag = "collection_fat_input",
                                    errorText = state.fatError?.let { appString(it) },
                                    modifier = Modifier.weight(1.18f)
                                )
                                DairyFormTextField(
                                    value = state.snfText,
                                    onValueChange = viewModel::onSnfChanged,
                                    label = appString(R.string.label_milk_snf),
                                    leadingIcon = Icons.Rounded.Science,
                                    keyboardType = KeyboardType.Decimal,
                                    testTag = "collection_snf_input",
                                    errorText = state.snfError?.let { appString(it) },
                                    modifier = Modifier.weight(0.82f)
                                )
                            }
                        }
                    }

                    // F. Rate & Total Amount Card (Phase 4 Ready Abstraction)
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("collection_rate_preview_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            when (val rate = state.ratePreview) {
                                is RateLookupResult.Pending -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = appString(R.string.label_rate_per_liter),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "--",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = appString(R.string.label_total_amount),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "--",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    val hasQualityInputs =
                                        CollectionValidation.parsePositiveDecimal(state.fatText) != null &&
                                            CollectionValidation.parsePositiveDecimal(state.snfText) != null
                                    if (hasQualityInputs) {
                                        Text(
                                            text = appString(R.string.err_rate_not_available_marathi),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.testTag("collection_rate_unavailable_alert")
                                        )
                                    } else {
                                        Text(
                                            text = appString(R.string.rate_chart_save_check_hint),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                is RateLookupResult.Calculated -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${milkTypeLabel(state.milkType)} • Fat ${state.fatText} • SNF ${state.snfText}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = rate.calculationVersion,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = appString(R.string.label_rate_per_liter),
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = CollectionMoneyCalculator.formatCurrency(rate.ratePerLiter),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = appString(R.string.label_total_amount),
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Text(
                                            text = state.previewTotalAmount?.let {
                                                CollectionMoneyCalculator.formatCurrency(it)
                                            } ?: appString(R.string.rate_status_pending),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = OmkarColors.SuccessGreen
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val showingInlineRateAlert = state.ratePreview is RateLookupResult.Pending &&
                        CollectionValidation.parsePositiveDecimal(state.fatText) != null &&
                        CollectionValidation.parsePositiveDecimal(state.snfText) != null
                    state.formError
                        ?.takeUnless { it == R.string.err_rate_not_available_marathi && showingInlineRateAlert }
                        ?.let { errId ->
                            InfoBannerCard(
                                text = appString(errId),
                                icon = Icons.Rounded.WarningAmber,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.testTag("collection_form_error_banner")
                            )
                        }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    // Active Customer Picker Modal Sheet
    if (showCustomerPicker) {
        val filteredCustomers = remember(activeCustomers, customerSearchQuery) {
            val q = customerSearchQuery.trim()
            if (q.isEmpty()) activeCustomers
            else activeCustomers.filter {
                it.customerName.contains(q, ignoreCase = true) ||
                    it.customerCode.contains(q, ignoreCase = true) ||
                    it.mobileNumber.contains(q, ignoreCase = true) ||
                    it.village.contains(q, ignoreCase = true)
            }
        }
        ModalBottomSheet(onDismissRequest = { showCustomerPicker = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = appString(R.string.action_select_customer),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = customerSearchQuery,
                    onValueChange = { customerSearchQuery = it },
                    placeholder = { Text(appString(R.string.collection_customer_search_hint)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (customerSearchQuery.isNotEmpty()) {
                            IconButton(onClick = { customerSearchQuery = "" }) {
                                Icon(Icons.Rounded.Clear, contentDescription = appString(R.string.cd_clear_search))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("customer_picker_search_input")
                )

                if (filteredCustomers.isEmpty()) {
                    Text(
                        text = appString(R.string.collection_customer_picker_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredCustomers, key = { it.customerId }) { customer ->
                            CustomerPickerRow(
                                customer = customer,
                                onClick = {
                                    viewModel.onCustomerSelected(customer)
                                    showCustomerPicker = false
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // Date Picker Dialog
    if (showDatePicker) {
        val todayMillis = System.currentTimeMillis()
        val initialMillis = DateTimeFormatterUtil.isoDateToEpochMillis(state.collectionDateIso) ?: todayMillis
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    if (settings.allowFutureCollectionDate) return true
                    val pickedIso = DateTimeFormatterUtil.todayIsoDate(utcTimeMillis)
                    return !DateTimeFormatterUtil.isFutureIsoDate(pickedIso)
                }
            }
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            viewModel.onDateSelected(DateTimeFormatterUtil.todayIsoDate(millis))
                        }
                        showDatePicker = false
                    }
                ) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    // Reset Confirmation Dialog
    if (state.showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissResetDialog,
            title = { Text(appString(R.string.confirm_reset_form_title)) },
            text = { Text(appString(R.string.confirm_reset_form_message)) },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmReset,
                    modifier = Modifier.testTag("confirm_reset_collection_button")
                ) {
                    Text(appString(R.string.action_reset_form))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissResetDialog) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }

    // Save-Time Rate Chart Unavailable Alert Dialog
    if (state.showRateChartMissingDialog) {
        val reasonText = state.missingRateReason?.let { pendingReasonLabel(it) }
        AlertDialog(
            onDismissRequest = viewModel::dismissRateChartMissingDialog,
            modifier = Modifier.testTag("collection_rate_chart_missing_dialog"),
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = OmkarColors.WarningAmber
                )
            },
            title = {
                Text(
                    text = appString(R.string.rate_chart_missing_dialog_title),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = appString(R.string.rate_chart_missing_dialog_body),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (!reasonText.isNullOrBlank()) {
                        Text(
                            text = reasonText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissRateChartMissingDialog()
                        onOpenRateChart()
                    },
                    modifier = Modifier.testTag("rate_missing_configure_button")
                ) {
                    Text(appString(R.string.action_configure_rate_chart))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissRateChartMissingDialog,
                    modifier = Modifier.testTag("rate_missing_cancel_button")
                ) {
                    Text(appString(R.string.action_cancel_and_correct))
                }
            }
        )
    }

    // Milk Variation Confirmation Dialog (Shown on Save click BEFORE saving)
    if (state.showVariationConfirmDialog) {
        MilkVariationConfirmDialog(
            customer = state.selectedCustomer,
            summary = state.variationSummary,
            isSaving = state.isSaving,
            onContinueSave = viewModel::confirmVariationAndSave,
            onCancelAndCorrect = viewModel::dismissVariationConfirmDialog
        )
    }

    // Discard Confirmation Dialog
    if (state.showDiscardDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDiscardDialog,
            title = { Text(appString(R.string.confirm_discard_title)) },
            text = { Text(appString(R.string.confirm_discard_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissDiscardDialog()
                        onBack()
                    },
                    modifier = Modifier.testTag("confirm_discard_collection_button")
                ) {
                    Text(appString(R.string.action_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDiscardDialog) {
                    Text(appString(R.string.action_keep_editing))
                }
            }
        )
    }
}

@Composable
private fun SelectionTileCard(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = when {
        !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun CustomerPickerRow(
    customer: Customer,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("picker_customer_${customer.customerCode}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = customer.customerCode,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.primary
                )
                MilkTypeBadge(milkType = customer.milkType)
            }
            Text(
                text = customer.customerName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${customer.mobileNumber} • ${customer.village}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun MilkVariationConfirmDialog(
    customer: Customer?,
    summary: MilkVariationSummary,
    isSaving: Boolean,
    periodContextText: String? = null,
    onContinueSave: () -> Unit,
    onCancelAndCorrect: () -> Unit
) {
    val qtyLabel = appString(R.string.variation_metric_qty)
    val fatLabel = appString(R.string.variation_metric_fat)
    val snfLabel = appString(R.string.variation_metric_snf)
    val highText = appString(R.string.variation_status_high)
    val lowText = appString(R.string.variation_status_low)

    val variedLabels = buildList {
        summary.quantity?.takeIf { it.status != VariationStatus.NORMAL }?.let {
            val s = if (it.status == VariationStatus.HIGH) highText else lowText
            add("$qtyLabel ($s)")
        }
        summary.fat?.takeIf { it.status != VariationStatus.NORMAL }?.let {
            val s = if (it.status == VariationStatus.HIGH) highText else lowText
            add("$fatLabel ($s)")
        }
        summary.snf?.takeIf { it.status != VariationStatus.NORMAL }?.let {
            val s = if (it.status == VariationStatus.HIGH) highText else lowText
            add("$snfLabel ($s)")
        }
    }

    val hasHigh = listOfNotNull(summary.quantity, summary.fat, summary.snf)
        .any { it.status == VariationStatus.HIGH }
    val headerTint = if (hasHigh) OmkarColors.ErrorRed else OmkarColors.SuccessGreen

    AlertDialog(
        onDismissRequest = { if (!isSaving) onCancelAndCorrect() },
        modifier = Modifier.testTag("collection_variation_confirm_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = headerTint
            )
        },
        title = {
            Text(
                text = appString(R.string.variation_card_title),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = appString(R.string.variation_confirm_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            if (customer != null) {
                                Text(
                                    text = "${customer.customerCode} • ${customer.customerName}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("variation_dialog_customer")
                                )
                            }
                            if (!periodContextText.isNullOrBlank()) {
                                Text(
                                    text = periodContextText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = appString(
                                    R.string.variation_sample_basis,
                                    milkTypeLabel(summary.milkType),
                                    summary.sampleCount
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        MilkTypeBadge(
                            milkType = summary.milkType,
                            modifier = Modifier.testTag("variation_dialog_milk_type")
                        )
                    }
                }

                if (variedLabels.isNotEmpty()) {
                    Text(
                        text = appString(
                            R.string.variation_varied_metrics_prefix,
                            variedLabels.joinToString(", ")
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = headerTint,
                        modifier = Modifier.testTag("variation_varied_summary")
                    )
                }

                summary.quantity?.let { detail ->
                    VariationMetricRow(
                        label = qtyLabel,
                        detail = detail,
                        isPercentage = true,
                        unitSuffix = " L",
                        testTag = "variation_metric_qty"
                    )
                }
                summary.fat?.let { detail ->
                    VariationMetricRow(
                        label = fatLabel,
                        detail = detail,
                        isPercentage = false,
                        unitSuffix = "",
                        testTag = "variation_metric_fat"
                    )
                }
                summary.snf?.let { detail ->
                    VariationMetricRow(
                        label = snfLabel,
                        detail = detail,
                        isPercentage = false,
                        unitSuffix = "",
                        testTag = "variation_metric_snf"
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onContinueSave,
                enabled = !isSaving,
                modifier = Modifier.testTag("confirm_variation_continue_save_button")
            ) {
                Text(
                    text = appString(R.string.action_continue_saving),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancelAndCorrect,
                enabled = !isSaving,
                modifier = Modifier.testTag("confirm_variation_cancel_button")
            ) {
                Text(appString(R.string.action_cancel_and_correct))
            }
        }
    )
}

@Composable
private fun VariationMetricRow(
    label: String,
    detail: MetricVariationDetail,
    isPercentage: Boolean,
    unitSuffix: String,
    testTag: String
) {
    val (textColor, bgColor, statusLabel) = when (detail.status) {
        VariationStatus.HIGH -> Triple(
            OmkarColors.ErrorRed,
            OmkarColors.ErrorBg,
            appString(R.string.variation_status_high)
        )
        VariationStatus.LOW -> Triple(
            OmkarColors.SuccessGreen,
            OmkarColors.SuccessBg,
            appString(R.string.variation_status_low)
        )
        VariationStatus.NORMAL -> Triple(
            OmkarColors.VariationNormalBlack,
            OmkarColors.VariationNormalBg,
            appString(R.string.variation_status_normal)
        )
    }

    val signPrefix = if (detail.delta > 0) "+" else ""
    val currentFormatted = String.format(java.util.Locale.US, "%.2f", detail.currentValue) + unitSuffix
    val avgFormatted = String.format(java.util.Locale.US, "%.2f", detail.averageValue) + unitSuffix
    val deltaText = if (isPercentage) {
        val pctFormatted = String.format(java.util.Locale.US, "%.1f", detail.percentDelta)
        "$signPrefix$pctFormatted%"
    } else {
        "$signPrefix${String.format(java.util.Locale.US, "%.2f", detail.delta)}"
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(1.dp, textColor.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$label • $statusLabel",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = textColor
                )
                Text(
                    text = appString(R.string.variation_entered_vs_avg, currentFormatted, avgFormatted),
                    style = MaterialTheme.typography.labelSmall,
                    color = textColor.copy(alpha = 0.88f)
                )
            }
            Text(
                text = deltaText,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                color = textColor
            )
        }
    }
}

