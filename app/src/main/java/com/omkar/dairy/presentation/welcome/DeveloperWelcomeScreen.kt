package com.omkar.dairy.presentation.welcome

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.omkar.dairy.data.local.FreshInstallWelcomeManager
import com.omkar.dairy.presentation.components.OmkarDairyLogo
import com.omkar.dairy.presentation.theme.OmkarColors

/**
 * One-time Marathi Developer Contact Welcome Card displayed exclusively for genuinely
 * fresh installations before the unified login screen.
 *
 * Uses bundled Noto Sans Devanagari explicitly so Marathi script renders cleanly
 * regardless of the device or app locale setting.
 */
@Composable
fun DeveloperWelcomeScreen(
    onContinueToLogin: () -> Unit
) {
    val context = LocalContext.current
    val devanagariFont = remember {
        FontFamily(Font(R.font.noto_sans_devanagari, FontWeight.Normal))
    }

    val welcomeTitle = stringResource(R.string.welcome_card_title)
    val developerLabel = stringResource(R.string.welcome_card_developer_label)
    val developerName = stringResource(R.string.welcome_card_developer_name)
    val contactLabel = stringResource(R.string.welcome_card_contact_label)
    val addressLabel = stringResource(R.string.welcome_card_address_label)
    val addressValue = stringResource(R.string.welcome_card_address_value)
    val btnCallPrimary = stringResource(R.string.welcome_btn_call_primary)
    val btnCallSecondary = stringResource(R.string.welcome_btn_call_secondary)
    val btnWhatsAppPrimary = stringResource(R.string.welcome_btn_whatsapp_primary)
    val btnWhatsAppSecondary = stringResource(R.string.welcome_btn_whatsapp_secondary)
    val btnContinue = stringResource(R.string.welcome_btn_continue)
    val whatsappUnavailableMsg = stringResource(R.string.welcome_msg_whatsapp_unavailable)
    val dialerUnavailableMsg = stringResource(R.string.welcome_msg_dialer_unavailable)

    BackHandler {
        onContinueToLogin()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        OmkarColors.MintSurface,
                        OmkarColors.MintSoftBackground,
                        OmkarColors.PureWhite
                    )
                )
            )
            .safeDrawingPadding()
            .testTag("developer_welcome_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Brand Header
            OmkarDairyLogo(
                emblemSize = 54.dp,
                titleOverride = stringResource(R.string.login_brand_name),
                showSubtitle = false,
                modifier = Modifier.testTag("welcome_brand_logo")
            )

            // Welcome Title Banner
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = OmkarColors.TealPrimary,
                shadowElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = welcomeTitle,
                    style = TextStyle(
                        fontFamily = devanagariFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        lineHeight = 32.sp
                    ),
                    color = OmkarColors.PureWhite,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                        .testTag("welcome_title_text")
                )
            }

            // Developer Details Card (Green & White Theme)
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("welcome_developer_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Developer Name Section
                    DeveloperInfoRow(
                        icon = Icons.Rounded.Person,
                        iconBg = OmkarColors.MintSurface,
                        iconTint = OmkarColors.TealPrimary,
                        label = developerLabel,
                        fontFamily = devanagariFont
                    ) {
                        Text(
                            text = developerName,
                            style = TextStyle(
                                fontFamily = devanagariFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                lineHeight = 24.sp
                            ),
                            color = OmkarColors.NavyInk,
                            modifier = Modifier.testTag("welcome_developer_name")
                        )
                    }

                    HorizontalDivider(color = OmkarColors.DividerStroke)

                    // Contact Numbers Section
                    DeveloperInfoRow(
                        icon = Icons.Rounded.Phone,
                        iconBg = OmkarColors.SuccessBg,
                        iconTint = OmkarColors.SuccessGreen,
                        label = contactLabel,
                        fontFamily = devanagariFont
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = FreshInstallWelcomeManager.MOBILE_PRIMARY,
                                style = TextStyle(
                                    fontFamily = devanagariFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    lineHeight = 24.sp
                                ),
                                color = OmkarColors.TealDark,
                                modifier = Modifier.testTag("welcome_mobile_primary")
                            )
                            Text(
                                text = FreshInstallWelcomeManager.MOBILE_SECONDARY,
                                style = TextStyle(
                                    fontFamily = devanagariFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    lineHeight = 24.sp
                                ),
                                color = OmkarColors.TealDark,
                                modifier = Modifier.testTag("welcome_mobile_secondary")
                            )
                        }
                    }

                    HorizontalDivider(color = OmkarColors.DividerStroke)

                    // Address Section (exact Marathi spelling preserved)
                    DeveloperInfoRow(
                        icon = Icons.Rounded.LocationOn,
                        iconBg = OmkarColors.MintSurface,
                        iconTint = OmkarColors.TealPrimary,
                        label = addressLabel,
                        fontFamily = devanagariFont
                    ) {
                        Text(
                            text = addressValue,
                            style = TextStyle(
                                fontFamily = devanagariFont,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                lineHeight = 24.sp
                            ),
                            color = OmkarColors.NavyInk,
                            modifier = Modifier.testTag("welcome_developer_address")
                        )
                    }
                }
            }

            // Contact Action Buttons Card
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                WelcomeActionButton(
                    text = btnCallPrimary,
                    icon = Icons.Rounded.Call,
                    fontFamily = devanagariFont,
                    containerColor = OmkarColors.PureWhite,
                    contentColor = OmkarColors.TealDark,
                    borderColor = OmkarColors.TealPrimary,
                    testTag = "welcome_call_primary_button",
                    onClick = {
                        val opened = FreshInstallWelcomeManager.openDialer(
                            context,
                            FreshInstallWelcomeManager.MOBILE_PRIMARY
                        )
                        if (!opened) {
                            Toast.makeText(context, dialerUnavailableMsg, Toast.LENGTH_SHORT).show()
                        }
                    }
                )

                WelcomeActionButton(
                    text = btnCallSecondary,
                    icon = Icons.Rounded.Call,
                    fontFamily = devanagariFont,
                    containerColor = OmkarColors.PureWhite,
                    contentColor = OmkarColors.TealDark,
                    borderColor = OmkarColors.TealPrimary,
                    testTag = "welcome_call_secondary_button",
                    onClick = {
                        val opened = FreshInstallWelcomeManager.openDialer(
                            context,
                            FreshInstallWelcomeManager.MOBILE_SECONDARY
                        )
                        if (!opened) {
                            Toast.makeText(context, dialerUnavailableMsg, Toast.LENGTH_SHORT).show()
                        }
                    }
                )

                WelcomeActionButton(
                    text = btnWhatsAppPrimary,
                    icon = Icons.AutoMirrored.Rounded.Chat,
                    fontFamily = devanagariFont,
                    containerColor = OmkarColors.SuccessBg,
                    contentColor = OmkarColors.SuccessGreen,
                    borderColor = OmkarColors.SuccessGreen.copy(alpha = 0.6f),
                    testTag = "welcome_whatsapp_primary_button",
                    onClick = {
                        val opened = FreshInstallWelcomeManager.openWhatsAppChat(
                            context,
                            FreshInstallWelcomeManager.MOBILE_PRIMARY
                        )
                        if (!opened) {
                            Toast.makeText(context, whatsappUnavailableMsg, Toast.LENGTH_LONG).show()
                        }
                    }
                )

                WelcomeActionButton(
                    text = btnWhatsAppSecondary,
                    icon = Icons.AutoMirrored.Rounded.Chat,
                    fontFamily = devanagariFont,
                    containerColor = OmkarColors.SuccessBg,
                    contentColor = OmkarColors.SuccessGreen,
                    borderColor = OmkarColors.SuccessGreen.copy(alpha = 0.6f),
                    testTag = "welcome_whatsapp_secondary_button",
                    onClick = {
                        val opened = FreshInstallWelcomeManager.openWhatsAppChat(
                            context,
                            FreshInstallWelcomeManager.MOBILE_SECONDARY
                        )
                        if (!opened) {
                            Toast.makeText(context, whatsappUnavailableMsg, Toast.LENGTH_LONG).show()
                        }
                    }
                )

                Spacer(modifier = Modifier.height(6.dp))

                Button(
                    onClick = onContinueToLogin,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OmkarColors.TealPrimary,
                        contentColor = OmkarColors.PureWhite
                    ),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .testTag("welcome_continue_button")
                ) {
                    Text(
                        text = btnContinue,
                        style = TextStyle(
                            fontFamily = devanagariFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            lineHeight = 22.sp
                        ),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DeveloperInfoRow(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    label: String,
    fontFamily: FontFamily,
    content: @Composable () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = iconBg,
            modifier = Modifier.size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = TextStyle(
                    fontFamily = fontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            content()
        }
    }
}

@Composable
private fun WelcomeActionButton(
    text: String,
    icon: ImageVector,
    fontFamily: FontFamily,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = text,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = text,
            style = TextStyle(
                fontFamily = fontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 20.sp
            ),
            textAlign = TextAlign.Center
        )
    }
}
