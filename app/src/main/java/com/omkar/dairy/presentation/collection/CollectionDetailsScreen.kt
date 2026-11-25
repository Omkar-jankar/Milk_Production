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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.customers.MilkTypeBadge
import com.omkar.dairy.presentation.customers.milkTypeLabel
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
    onEditCollection: (Long) -> Unit
) {
    val detailsFlow = remember(collectionId) { viewModel.observeCollectionDetails(collectionId) }
    val state by detailsFlow.collectAsStateWithLifecycle(initialValue = CollectionDetailsUiState())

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
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                )
            )
        }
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

                                    Text(
                                        text = record.customerNameSnapshot,
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold
                                    )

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
                            Button(
                                onClick = { onEditCollection(record.collectionId) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("collection_details_edit_button")
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(appString(R.string.action_edit), fontWeight = FontWeight.Bold)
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
