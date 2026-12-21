package com.omkar.dairy.presentation.helper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors

/**
 * Renders an authentic, localized mobile screenshot preview mockup inside a clean phone bezel
 * so the dairy owner immediately recognizes each screen, button, badge, and layout.
 */
@Composable
fun HelperPhonePreviewFrame(
    item: HelperGuideItem,
    isExpanded: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = OmkarColors.NavyInk,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        tonalElevation = 2.dp,
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = if (isExpanded) 380.dp else 320.dp)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Top phone speaker pill + preview tag
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = appString(R.string.helper_badge_preview),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.78f)
                )
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.3f))
                )
                if (!isExpanded) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ZoomIn,
                            contentDescription = appString(R.string.helper_btn_zoom),
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = appString(R.string.helper_btn_zoom),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(42.dp))
                }
            }

            // Inner phone screen canvas
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Mini app header bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = appString(item.titleRes),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (item.id == "dashboard") {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Rounded.NotificationsNone, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                Icon(Icons.AutoMirrored.Rounded.HelpOutline, null, tint = OmkarColors.WarningBg, modifier = Modifier.size(14.dp))
                                Icon(Icons.Rounded.Settings, null, tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                        }
                    }

                    // Screen-specific authentic visual layout
                    when (item.id) {
                        "dashboard" -> PreviewDashboardBody()
                        "collection" -> PreviewCollectionBody()
                        "producers" -> PreviewProducersBody()
                        "rate_chart" -> PreviewRateChartBody()
                        "ledger" -> PreviewLedgerBody()
                        "advance" -> PreviewAdvanceBody()
                        "receipts" -> PreviewReceiptsBody()
                        "reports" -> PreviewReportsBody()
                        "backup" -> PreviewBackupBody()
                        "governance" -> PreviewGovernanceBody()
                        else -> PreviewSettingsBody()
                    }

                    // Annotated caption strip at bottom of screenshot
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = appString(item.captionRes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewDashboardBody() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PreviewMiniMetricBox(
                title = appString(R.string.card_cow_milk),
                value = "142.5 L",
                bg = OmkarColors.CowCardBg,
                fg = OmkarColors.CowAccent,
                modifier = Modifier.weight(1f)
            )
            PreviewMiniMetricBox(
                title = appString(R.string.card_buffalo_milk),
                value = "98.0 L",
                bg = OmkarColors.BuffaloCardBg,
                fg = OmkarColors.BuffaloAccent,
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PreviewTileChip(Icons.Rounded.WaterDrop, appString(R.string.module_collection), Modifier.weight(1f))
            PreviewTileChip(Icons.Rounded.Groups, appString(R.string.module_producers), Modifier.weight(1f))
            PreviewTileChip(Icons.Rounded.TableChart, appString(R.string.module_rate_chart), Modifier.weight(1f))
        }
    }
}

@Composable
private fun PreviewCollectionBody() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PreviewPill(
                text = appString(R.string.session_morning),
                icon = Icons.Rounded.WbSunny,
                highlighted = true,
                modifier = Modifier.weight(1f)
            )
            PreviewPill(
                text = appString(R.string.session_evening),
                icon = Icons.Rounded.NightsStay,
                highlighted = false,
                modifier = Modifier.weight(1f)
            )
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(appString(R.string.milk_type_cow), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = OmkarColors.CowAccent)
                    Text("Fat 4.2 • SNF 8.5", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("12.5 L × ₹38.00", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("₹ 475.00", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        PreviewActionBarButton(icon = Icons.Rounded.Add, label = appString(R.string.action_save_collection))
    }
}

@Composable
private fun PreviewProducersBody() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("#104 • R. Patil", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text("98XXXXXX10 • ${appString(R.string.milk_type_both)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Call, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Icon(Icons.Rounded.Share, null, tint = OmkarColors.SuccessGreen, modifier = Modifier.size(16.dp))
                }
            }
        }
        PreviewActionBarButton(icon = Icons.Rounded.Add, label = appString(R.string.action_save_customer))
    }
}

@Composable
private fun PreviewRateChartBody() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PreviewMiniMetricBox(appString(R.string.milk_type_cow), appString(R.string.rate_status_active_entry), OmkarColors.CowCardBg, OmkarColors.CowAccent, Modifier.weight(1f))
            PreviewMiniMetricBox(appString(R.string.milk_type_buffalo), appString(R.string.rate_status_active_entry), OmkarColors.BuffaloCardBg, OmkarColors.BuffaloAccent, Modifier.weight(1f))
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Fat 3.5 – 4.0", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Text("SNF 8.2 – 8.6", style = MaterialTheme.typography.labelSmall)
                    Text("₹ 36.50 / L", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Fat 6.0 – 6.5", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Text("SNF 9.0", style = MaterialTheme.typography.labelSmall)
                    Text("₹ 56.00 / L", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun PreviewLedgerBody() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PreviewMiniMetricBox(appString(R.string.label_total_amount), "₹ 14,200", OmkarColors.MintSurface, OmkarColors.TealPrimary, Modifier.weight(1f))
            PreviewMiniMetricBox(appString(R.string.module_advance), "- ₹ 2,000", OmkarColors.WarningBg, OmkarColors.WarningAmber, Modifier.weight(1f))
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OmkarColors.SuccessBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(appString(R.string.module_bill), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = OmkarColors.SuccessGreen)
                Text("₹ 12,200", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold, color = OmkarColors.SuccessGreen)
            }
        }
    }
}

@Composable
private fun PreviewAdvanceBody() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AccountBalanceWallet, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Text(appString(R.string.module_advance), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
                Text("₹ 3,000 • UPI", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = OmkarColors.WarningAmber)
            }
        }
        PreviewActionBarButton(icon = Icons.Rounded.Add, label = appString(R.string.module_advance))
    }
}

@Composable
private fun PreviewReceiptsBody() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.PictureAsPdf, null, tint = OmkarColors.ErrorRed, modifier = Modifier.size(22.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("DairySphere Management • BILL.pdf", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Text("PDF Ready", style = MaterialTheme.typography.labelSmall, color = OmkarColors.SuccessGreen)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PreviewPill(text = "WhatsApp", icon = Icons.Rounded.Share, highlighted = true, modifier = Modifier.weight(1f))
            PreviewPill(text = "SMS", icon = Icons.Rounded.Sms, highlighted = false, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun PreviewReportsBody() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PreviewTileChip(Icons.Rounded.WbSunny, appString(R.string.session_morning), Modifier.weight(1f))
            PreviewTileChip(Icons.Rounded.Assessment, appString(R.string.module_reports), Modifier.weight(1f))
            PreviewTileChip(Icons.Rounded.PictureAsPdf, "PDF", Modifier.weight(1f))
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("1,840.5 L", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("Avg Fat 4.6", style = MaterialTheme.typography.labelSmall)
                Text("₹ 78,420", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = OmkarColors.SuccessGreen)
            }
        }
    }
}

@Composable
private fun PreviewBackupBody() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PreviewPill("Drive", Icons.Rounded.CloudDone, highlighted = true, modifier = Modifier.weight(1f))
            PreviewPill("Firebase", Icons.Rounded.Backup, highlighted = false, modifier = Modifier.weight(1f))
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OmkarColors.SuccessBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.CheckCircle, null, tint = OmkarColors.SuccessGreen, modifier = Modifier.size(16.dp))
                Text("AES-256 Encrypted Backup OK", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = OmkarColors.SuccessGreen)
            }
        }
    }
}

@Composable
private fun PreviewGovernanceBody() {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        PreviewTileChip(Icons.Rounded.History, appString(R.string.p9_audit_history_title), Modifier.weight(1f))
        PreviewTileChip(Icons.Rounded.DeleteOutline, appString(R.string.p9_recycle_bin_title), Modifier.weight(1f))
        PreviewTileChip(Icons.Rounded.Sync, appString(R.string.p9_sync_status_title), Modifier.weight(1f))
    }
}

@Composable
private fun PreviewSettingsBody() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            PreviewPill(appString(R.string.lang_marathi), Icons.Rounded.Language, highlighted = true, modifier = Modifier.weight(1f))
            PreviewPill(appString(R.string.lang_english), Icons.Rounded.Language, highlighted = false, modifier = Modifier.weight(1f))
        }
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                Text(appString(R.string.settings_privacy_security), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PreviewMiniMetricBox(
    title: String,
    value: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.25f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(7.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = OmkarColors.NavyInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold, color = fg, maxLines = 1)
        }
    }
}

@Composable
private fun PreviewTileChip(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PreviewPill(
    text: String,
    icon: ImageVector,
    highlighted: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PreviewActionBarButton(
    icon: ImageVector,
    label: String
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
