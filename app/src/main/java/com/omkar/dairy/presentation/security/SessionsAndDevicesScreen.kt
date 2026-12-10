package com.omkar.dairy.presentation.security

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsAndDevicesScreen(
    viewModel: SecurityDashboardViewModel,
    languageCode: String,
    onBack: () -> Unit,
    onLoggedOutCurrentDevice: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    BackHandler { onBack() }

    val snackMsg = uiState.feedback.messageRes?.let { resId ->
        val count = uiState.feedback.messageCountArg
        if (count != null) appString(resId, count) else appString(resId)
    }

    LaunchedEffect(snackMsg) {
        if (snackMsg != null) {
            snackbarHostState.showSnackbar(snackMsg)
            viewModel.consumeMessage()
        }
    }

    LaunchedEffect(uiState.feedback.currentDeviceLoggedOut) {
        if (uiState.feedback.currentDeviceLoggedOut) {
            viewModel.consumeCurrentDeviceLoggedOut()
            onLoggedOutCurrentDevice()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = appString(R.string.p15_sessions_devices_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = appString(R.string.p15_sessions_devices_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("sessions_devices_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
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
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .testTag("sessions_devices_screen"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                uiState.mySessions.firstOrNull()?.let { latest ->
                    item {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = OmkarColors.MintSurface),
                            border = BorderStroke(1.dp, OmkarColors.TealPrimary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = appString(
                                    R.string.p15_last_login_banner,
                                    DateTimeFormatterUtil.formatTimestamp(latest.createdAtMillis, languageCode),
                                    latest.deviceName
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = OmkarColors.NavyInk,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = viewModel::logoutAllOtherDevices,
                            enabled = !uiState.feedback.isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("sessions_logout_other_devices_button")
                        ) {
                            Text(appString(R.string.p15_btn_logout_other_devices))
                        }
                        OutlinedButton(
                            onClick = viewModel::logoutCurrentDevice,
                            enabled = !uiState.feedback.isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = OmkarColors.ErrorRed),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("sessions_logout_current_device_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text(appString(R.string.p15_btn_logout_current_device))
                        }
                    }
                }

                if (uiState.mySessions.isEmpty()) {
                    item { SecurityEmptyCard(appString(R.string.p15_empty_sessions)) }
                } else {
                    items(uiState.mySessions, key = { it.sessionId }) { session ->
                        SecuritySessionCard(
                            session = session,
                            languageCode = languageCode,
                            enabled = !uiState.feedback.isBusy,
                            onRevoke = { viewModel.revokeSession(session.sessionId) }
                        )
                    }
                }
            }
        }
    }
}
