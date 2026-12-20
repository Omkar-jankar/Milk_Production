package com.omkar.dairy.presentation.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apartment
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HomeWork
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.omkar.dairy.presentation.components.DairyFormTextField
import com.omkar.dairy.presentation.components.DairyPrimaryButton
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DairyProfileScreen(
    viewModel: DairyProfileViewModel,
    isEditMode: Boolean,
    onBack: (() -> Unit)? = null,
    onSaved: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        viewModel.onLogoPicked(uri)
    }

    LaunchedEffect(state.isSaved) {
        if (state.isSaved) {
            viewModel.consumeSavedEvent()
            onSaved()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (isEditMode) appString(R.string.dairy_edit_title)
                        else appString(R.string.dairy_setup_title)
                    )
                },
                navigationIcon = {
                    if (isEditMode && onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("dairy_profile_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = appString(R.string.action_back)
                            )
                        }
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 580.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .testTag("dairy_profile_screen"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = appString(R.string.dairy_setup_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Optional Dairy Logo Picker Card (zero-permission Android Photo Picker)
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        val file = state.logoPath?.let { File(it) }?.takeIf { it.exists() }
                        if (file != null) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = file,
                                    contentDescription = appString(R.string.cd_dairy_logo),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(androidx.compose.ui.graphics.Color.White),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_dairy_logo),
                                    contentDescription = appString(R.string.cd_dairy_logo),
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = appString(R.string.label_dairy_logo),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    modifier = Modifier.testTag("pick_dairy_logo_button")
                                ) {
                                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(appString(R.string.action_choose_logo))
                                }
                                if (state.logoPath != null) {
                                    TextButton(
                                        onClick = viewModel::removeLogo,
                                        modifier = Modifier.testTag("remove_dairy_logo_button")
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Text(appString(R.string.action_remove_logo))
                                    }
                                }
                            }
                        }
                    }
                }

                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DairyFormTextField(
                            value = state.dairyName,
                            onValueChange = viewModel::onDairyNameChange,
                            label = appString(R.string.label_dairy_name),
                            leadingIcon = Icons.Rounded.Storefront,
                            testTag = "dairy_name_input",
                            errorText = state.dairyNameError?.let { appString(it) }
                        )

                        DairyFormTextField(
                            value = state.dairyCode,
                            onValueChange = viewModel::onDairyCodeChange,
                            label = appString(R.string.label_dairy_code),
                            leadingIcon = Icons.Rounded.Badge,
                            testTag = "dairy_code_input"
                        )

                        DairyFormTextField(
                            value = state.ownerName,
                            onValueChange = viewModel::onOwnerNameChange,
                            label = appString(R.string.label_owner_name),
                            leadingIcon = Icons.Rounded.Person,
                            testTag = "dairy_owner_name_input",
                            errorText = state.ownerNameError?.let { appString(it) }
                        )

                        DairyFormTextField(
                            value = state.mobileNumber,
                            onValueChange = viewModel::onMobileChange,
                            label = appString(R.string.label_mobile_number),
                            leadingIcon = Icons.Rounded.PhoneAndroid,
                            keyboardType = KeyboardType.Number,
                            testTag = "dairy_mobile_input",
                            errorText = state.mobileError?.let { appString(it) }
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            DairyFormTextField(
                                value = state.village,
                                onValueChange = viewModel::onVillageChange,
                                label = appString(R.string.label_village),
                                leadingIcon = Icons.Rounded.HomeWork,
                                testTag = "dairy_village_input",
                                errorText = state.villageError?.let { appString(it) },
                                modifier = Modifier.weight(1f)
                            )
                            DairyFormTextField(
                                value = state.taluka,
                                onValueChange = viewModel::onTalukaChange,
                                label = appString(R.string.label_taluka),
                                leadingIcon = Icons.Rounded.LocationCity,
                                testTag = "dairy_taluka_input",
                                errorText = state.talukaError?.let { appString(it) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            DairyFormTextField(
                                value = state.district,
                                onValueChange = viewModel::onDistrictChange,
                                label = appString(R.string.label_district),
                                leadingIcon = Icons.Rounded.Map,
                                testTag = "dairy_district_input",
                                errorText = state.districtError?.let { appString(it) },
                                modifier = Modifier.weight(1f)
                            )
                            DairyFormTextField(
                                value = state.state,
                                onValueChange = viewModel::onStateChange,
                                label = appString(R.string.label_state),
                                leadingIcon = Icons.Rounded.Public,
                                testTag = "dairy_state_input",
                                errorText = state.stateError?.let { appString(it) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        DairyFormTextField(
                            value = state.address,
                            onValueChange = viewModel::onAddressChange,
                            label = appString(R.string.label_dairy_address),
                            leadingIcon = Icons.Rounded.LocationOn,
                            singleLine = false,
                            maxLines = 3,
                            testTag = "dairy_address_input",
                            errorText = state.addressError?.let { appString(it) }
                        )

                        state.formError?.let { errId ->
                            InfoBannerCard(
                                text = appString(errId),
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        DairyPrimaryButton(
                            text = appString(R.string.action_save_dairy_profile),
                            onClick = viewModel::saveProfile,
                            isLoading = state.isLoading,
                            testTag = "save_dairy_profile_button"
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
