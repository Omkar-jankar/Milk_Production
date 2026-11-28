package com.omkar.dairy.presentation.recyclebin

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.RecycleBinCategory
import com.omkar.dairy.domain.model.RecycleBinItem
import com.omkar.dairy.presentation.audit.SyncMiniStatusBadge
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors

private val BIN_FILTER_CATEGORIES = listOf(
    RecycleBinCategory.ALL,
    RecycleBinCategory.CUSTOMER,
    RecycleBinCategory.MILK_COLLECTION,
    RecycleBinCategory.RATE_CHART,
    RecycleBinCategory.NON_FINANCIAL
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecycleBinScreen(
    viewModel: RecycleBinViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var snapshotItem by remember { mutableStateOf<RecycleBinItem?>(null) }
    var itemToRestore by remember { mutableStateOf<RecycleBinItem?>(null) }
    var itemToPermDelete by remember { mutableStateOf<RecycleBinItem?>(null) }

    val feedbackMessage = feedback?.let { fb ->
        val base = appString(fb.messageRes)
        if (!fb.detail.isNullOrBlank()) "$base\n(${fb.detail})" else base
    }
    LaunchedEffect(feedbackMessage) {
        if (feedbackMessage != null) {
            snackbarHostState.showSnackbar(feedbackMessage)
            viewModel.consumeFeedback()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = appString(R.string.p9_recycle_bin_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = OmkarColors.NavyInk
                        )
                        Text(
                            text = appString(R.string.p9_recycle_bin_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = OmkarColors.NavyMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("recycle_bin_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back),
                            tint = OmkarColors.NavyInk
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .testTag("recycle_bin_screen"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = viewModel::setSearchQuery,
                        placeholder = { Text(appString(R.string.p9_bin_search_hint)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                    Icon(Icons.Rounded.Clear, contentDescription = appString(R.string.cd_clear_search))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("recycle_bin_search_input")
                    )
                }

                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(BIN_FILTER_CATEGORIES) { category ->
                            val selected = state.category == category
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.setCategory(category) },
                                label = { Text(recycleCategoryLabel(category)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = OmkarColors.TealPrimary,
                                    selectedLabelColor = Color.White
                                ),
                                modifier = Modifier.testTag("recycle_bin_cat_${category.name}")
                            )
                        }
                    }
                }

                if (state.isLoading) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = OmkarColors.TealPrimary)
                        }
                    }
                } else if (state.items.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("recycle_bin_empty_state")
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = OmkarColors.TealPrimary,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = appString(R.string.p9_bin_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = OmkarColors.NavyMuted
                                )
                            }
                        }
                    }
                } else {
                    items(state.items, key = { it.recycleId }) { item ->
                        RecycleBinItemCard(
                            item = item,
                            isProcessing = state.isProcessing,
                            onViewSnapshot = { snapshotItem = item },
                            onRestore = { itemToRestore = item },
                            onPermanentDelete = { itemToPermDelete = item }
                        )
                    }
                }
            }
        }
    }

    snapshotItem?.let { item ->
        AlertDialog(
            onDismissRequest = { snapshotItem = null },
            title = { Text(appString(R.string.p9_bin_snapshot_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = item.displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    Text(
                        text = "${item.entityTable} #${item.originalRecordId} (${item.recordCodeOrKey})",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = OmkarColors.NavyMuted
                    )
                    HorizontalDivider()
                    Text(
                        text = item.snapshotJson,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = OmkarColors.NavyInk
                    )
                }
            },
            confirmButton = {
                Button(onClick = { snapshotItem = null }) {
                    Text(appString(R.string.p9_common_close))
                }
            }
        )
    }

    itemToRestore?.let { item ->
        AlertDialog(
            onDismissRequest = { itemToRestore = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.RestoreFromTrash,
                    contentDescription = null,
                    tint = OmkarColors.TealPrimary
                )
            },
            title = { Text(appString(R.string.p9_bin_restore_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.displayTitle, fontWeight = FontWeight.Bold, color = OmkarColors.NavyInk)
                    Text(appString(R.string.p9_bin_restore_confirm_msg))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.restoreRecord(item.recycleId)
                        itemToRestore = null
                    },
                    modifier = Modifier.testTag("recycle_bin_confirm_restore_btn")
                ) {
                    Text(appString(R.string.p9_bin_restore_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToRestore = null }) {
                    Text(appString(R.string.p9_common_cancel))
                }
            }
        )
    }

    itemToPermDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { itemToPermDelete = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = OmkarColors.ErrorRed
                )
            },
            title = { Text(appString(R.string.p9_bin_perm_delete_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.displayTitle, fontWeight = FontWeight.Bold, color = OmkarColors.NavyInk)
                    Text(appString(R.string.p9_bin_perm_delete_confirm_msg))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.permanentDeleteRecord(item.recycleId)
                        itemToPermDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OmkarColors.ErrorRed),
                    modifier = Modifier.testTag("recycle_bin_confirm_perm_delete_btn")
                ) {
                    Text(appString(R.string.p9_bin_perm_delete_btn))
                }
            },
            dismissButton = {
                TextButton(onClick = { itemToPermDelete = null }) {
                    Text(appString(R.string.p9_common_cancel))
                }
            }
        )
    }
}

@Composable
private fun RecycleBinItemCard(
    item: RecycleBinItem,
    isProcessing: Boolean,
    onViewSnapshot: () -> Unit,
    onRestore: () -> Unit,
    onPermanentDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recycle_bin_card_${item.recycleId}")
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
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = OmkarColors.MintSurface
                ) {
                    Text(
                        text = recycleCategoryLabel(item.category),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.TealPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                SyncMiniStatusBadge(syncStatus = item.syncStatus)
            }

            Text(
                text = item.displayTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = OmkarColors.NavyInk
            )

            Text(
                text = item.displaySubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = OmkarColors.NavyMuted
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            Text(
                text = appString(R.string.p9_bin_deleted_at, item.deletedDate, item.deletedTime),
                style = MaterialTheme.typography.labelSmall,
                color = OmkarColors.NavyMuted
            )
            Text(
                text = appString(R.string.p9_bin_deleted_by, item.deletedBy),
                style = MaterialTheme.typography.labelSmall,
                color = OmkarColors.NavyMuted
            )
            item.deletionReason?.takeIf { it.isNotBlank() }?.let { reason ->
                Text(
                    text = appString(R.string.p9_bin_reason, reason),
                    style = MaterialTheme.typography.bodySmall,
                    color = OmkarColors.WarningAmber,
                    fontWeight = FontWeight.Medium
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onViewSnapshot,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("recycle_bin_snapshot_${item.recycleId}")
                ) {
                    Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = appString(R.string.p9_bin_view_snapshot_btn),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Button(
                    onClick = onRestore,
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("recycle_bin_restore_${item.recycleId}")
                ) {
                    Icon(Icons.Rounded.RestoreFromTrash, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = appString(R.string.p9_bin_restore_btn),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            OutlinedButton(
                onClick = onPermanentDelete,
                enabled = !isProcessing,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = OmkarColors.ErrorRed),
                border = BorderStroke(1.dp, OmkarColors.ErrorRed.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("recycle_bin_perm_delete_${item.recycleId}")
            ) {
                Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(appString(R.string.p9_bin_perm_delete_btn), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun recycleCategoryLabel(category: RecycleBinCategory): String = when (category) {
    RecycleBinCategory.ALL -> appString(R.string.p9_bin_cat_all)
    RecycleBinCategory.CUSTOMER -> appString(R.string.p9_bin_cat_customer)
    RecycleBinCategory.MILK_COLLECTION -> appString(R.string.p9_bin_cat_collection)
    RecycleBinCategory.RATE_CHART -> appString(R.string.p9_bin_cat_rate_chart)
    RecycleBinCategory.OTHER_MASTER, RecycleBinCategory.NON_FINANCIAL -> appString(R.string.p9_bin_cat_other)
}
