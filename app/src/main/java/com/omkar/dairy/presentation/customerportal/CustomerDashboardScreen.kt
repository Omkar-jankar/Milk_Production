package com.omkar.dairy.presentation.customerportal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.customers.CustomerStatusBadge
import com.omkar.dairy.presentation.customers.MilkTypeBadge
import com.omkar.dairy.presentation.theme.OmkarColors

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
    var showLogoutDialog by remember { mutableStateOf(false) }

    LaunchedEffect(loggedOut) {
        if (loggedOut) {
            viewModel.consumeLoggedOut()
            onLoggedOut()
        }
    }

    BackHandler {
        if (state.selectedTab != CustomerPortalTab.OVERVIEW) {
            viewModel.selectTab(CustomerPortalTab.OVERVIEW)
        } else {
            showLogoutDialog = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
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
                            text = appString(R.string.p12_cust_dash_readonly_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                actions = {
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
        }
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
                        .widthIn(max = 680.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("customer_dashboard_screen"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Persistent Read-Only Customer Identity Card
                    state.profile?.let { profile ->
                        val c = profile.customer
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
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
                                            text = c.customerCode,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        MilkTypeBadge(milkType = c.milkType)
                                        CustomerStatusBadge(status = c.status)
                                    }
                                }
                                Text(
                                    text = c.customerName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${c.mobileNumber} • ${c.village}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = OmkarColors.SuccessBg
                                ) {
                                    Text(
                                        text = appString(R.string.p12_cust_dash_readonly_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.SuccessGreen,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 7-Section Read-Only Navigation Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val tabs = listOf(
                            CustomerPortalTab.OVERVIEW to R.string.p12_cust_dash_tab_overview,
                            CustomerPortalTab.MILK_COLLECTION to R.string.p12_cust_dash_tab_milk,
                            CustomerPortalTab.PAYMENTS to R.string.p12_cust_dash_tab_payments,
                            CustomerPortalTab.LEDGER to R.string.p12_cust_dash_tab_ledger,
                            CustomerPortalTab.ADVANCE to R.string.p12_cust_dash_tab_advance,
                            CustomerPortalTab.ANIMAL_FEED to R.string.p13_cust_dash_tab_feed,
                            CustomerPortalTab.STATEMENTS to R.string.p12_cust_dash_tab_statements,
                            CustomerPortalTab.PROFILE to R.string.p12_cust_dash_tab_profile
                        )
                        tabs.forEach { (tab, labelRes) ->
                            FilterChip(
                                selected = state.selectedTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                label = { Text(appString(labelRes)) },
                                modifier = Modifier.testTag("customer_portal_tab_${tab.name}")
                            )
                        }
                    }

                    // Selected Section Body (Zero write/edit/delete mutations)
                    when (state.selectedTab) {
                        CustomerPortalTab.OVERVIEW -> CustomerOverviewSection(state.financialSummary)
                        CustomerPortalTab.MILK_COLLECTION -> CustomerMilkCollectionSection(state.profile, state.collections)
                        CustomerPortalTab.PAYMENTS -> CustomerPaymentsSection(state.payments)
                        CustomerPortalTab.LEDGER -> CustomerLedgerSection(state.ledgerTransactions)
                        CustomerPortalTab.ADVANCE -> CustomerAdvanceSection(state.advances, state.advanceAdjustments)
                        CustomerPortalTab.ANIMAL_FEED -> CustomerAnimalFeedSection(state.feedLedgerDetail)
                        CustomerPortalTab.STATEMENTS -> CustomerStatementsSection(
                            state = state,
                            langCode = settings.language.code,
                            onShiftMonth = viewModel::shiftMonth,
                            onSelectCycle = viewModel::selectCycle,
                            onReload = viewModel::loadStatementsAndSlip
                        )
                        CustomerPortalTab.PROFILE -> CustomerProfileSection(
                            profile = state.profile,
                            langCode = settings.language.code,
                            onRequestLogout = { showLogoutDialog = true },
                            onOpenSessionsAndDevices = onOpenSessionsAndDevices
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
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
}
