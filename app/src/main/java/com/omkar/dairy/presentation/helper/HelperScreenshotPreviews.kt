package com.omkar.dairy.presentation.helper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ZoomIn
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

/**
 * Renders an honest screen Layout Guide diagram inside a miniature phone frame.
 * Never claims to be a captured device screenshot while [HelperGuideItem.screenshotCaptured] is false.
 */
@Composable
fun HelperPhonePreviewFrame(
    item: HelperGuideItem,
    isExpanded: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val label = stringResource(R.string.helper_label_layout_preview)
    val badgeColor = when (item.role) {
        HelperGuideRole.ADMIN -> MaterialTheme.colorScheme.tertiaryContainer
        HelperGuideRole.OWNER -> MaterialTheme.colorScheme.primaryContainer
        HelperGuideRole.CUSTOMER -> MaterialTheme.colorScheme.secondaryContainer
    }
    val badgeTextColor = when (item.role) {
        HelperGuideRole.ADMIN -> MaterialTheme.colorScheme.onTertiaryContainer
        HelperGuideRole.OWNER -> MaterialTheme.colorScheme.onPrimaryContainer
        HelperGuideRole.CUSTOMER -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    val clickableMod = if (onClick != null) {
        modifier
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("helper_preview_${item.id}")
    } else {
        modifier.testTag("helper_preview_${item.id}")
    }

    Surface(
        modifier = clickableMod,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            width = if (isExpanded) 2.dp else 1.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        ),
        shadowElevation = if (isExpanded) 6.dp else 2.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Top phone bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    color = badgeColor,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = stringResource(item.role.badgeRes),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (isExpanded) 10.sp else 8.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = badgeTextColor,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .width(if (isExpanded) 38.dp else 26.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
                )
                if (!isExpanded && onClick != null) {
                    Icon(
                        imageVector = Icons.Outlined.ZoomIn,
                        contentDescription = stringResource(R.string.helper_btn_zoom),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                } else {
                    Spacer(modifier = Modifier.width(14.dp))
                }
            }

            // Screen layout body
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(if (isExpanded) 14.dp else 8.dp),
                verticalArrangement = Arrangement.spacedBy(if (isExpanded) 8.dp else 5.dp)
            ) {
                LayoutBodyForGuide(item.id, isExpanded)
            }

            // Honest status strip at bottom of preview
            if (!item.screenshotCaptured) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 8.dp, vertical = if (isExpanded) 6.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(if (isExpanded) 14.dp else 10.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(
                            if (isExpanded) R.string.helper_screenshot_pending_tag
                            else R.string.helper_badge_layout
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (isExpanded) 11.sp else 9.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun LayoutBodyForGuide(id: String, expanded: Boolean) {
    when (id) {
        // Admin (5)
        "admin_login" -> LoginMock("Sign In", "Admin Email", "Password", "Sign In", expanded)
        "admin_dashboard" -> {
            MiniHeader("Admin Control Center", expanded, showIcons = false)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MiniStat("Owners", "6 Stats", MaterialTheme.colorScheme.primaryContainer, expanded, Modifier.weight(1f))
                MiniStat("Active", "Dairies", MaterialTheme.colorScheme.secondaryContainer, expanded, Modifier.weight(1f))
            }
            MiniRow("All-Dairy Finance & P&L", "Read-Only", expanded)
            MiniRow("Global Security • Analytics", "Helpline", expanded)
            MiniChips(listOf("Owners", "Audit Logs"), 0, expanded)
        }
        "admin_create_owner" -> {
            MiniHeader("Register Owner", expanded, showIcons = false)
            MiniField("Owner ID & Dairy ID (Auto)", expanded)
            MiniField("Personal + Dairy Info", expanded)
            MiniChips(listOf("Active", "Monthly", "Paid"), 0, expanded)
            MiniButton("Register Owner", expanded)
        }
        "admin_owner_management" -> {
            MiniHeader("Owner Details", expanded, showIcons = false)
            MiniChips(listOf("All", "Active", "Suspended"), 1, expanded)
            MiniRow("Dairy Profile & Counts", "Customers", expanded)
            MiniRow("Edit • Status • Reset Pwd", "Delete", expanded)
            MiniButton("Manage Lifecycle", expanded)
        }
        "admin_security" -> {
            MiniHeader("Global Security", expanded, showIcons = false)
            MiniRow("Active Sessions & Devices", "Monitor", expanded)
            MiniRow("Admin Audit Logs", "Logged", expanded)
            MiniRow("Helpline (Admin Edit Only)", "Read-Only", expanded)
            MiniNotice("Public Admin signup disabled", expanded)
        }

        // Owner (12)
        "owner_login" -> LoginMock("Sign In", "Owner Code / Mobile", "Password", "Sign In", expanded)
        "owner_dashboard" -> {
            MiniHeader("Owner Dashboard", expanded, showIcons = true)
            MiniBanner("Dairy Profile • Edit", "Attendance", expanded)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MiniStat("Cow / Buff", "AM / PM", MaterialTheme.colorScheme.primaryContainer, expanded, Modifier.weight(1f))
                MiniStat("9 Modules", "Active", MaterialTheme.colorScheme.secondaryContainer, expanded, Modifier.weight(1f))
            }
            MiniChips(listOf("Feed", "Finance", "Slips"), 0, expanded)
            MiniRow("Audit • Recycle Bin • Sync", "Backup", expanded)
        }
        "owner_create_customer" -> {
            MiniHeader("Add Customer", expanded, showIcons = false)
            MiniField("CUST-00001 (Auto)", expanded)
            MiniField("Name • Mobile • Village", expanded)
            MiniField("Portal Password (Optional)", expanded)
            MiniChips(listOf("Cow", "Buffalo", "Both"), 2, expanded)
            MiniButton("Save Customer", expanded)
        }
        "owner_customer_management" -> {
            MiniHeader("Producers", expanded, showIcons = false)
            MiniField("Search Name / Code / Village", expanded)
            MiniRow("Producer Card • Call", "WhatsApp", expanded)
            MiniRow("Edit • Active / Inactive", "Login", expanded)
        }
        "owner_milk_collection" -> {
            MiniHeader("Milk Collection", expanded, showIcons = false)
            MiniChips(listOf("All", "AM", "PM"), 1, expanded)
            MiniChips(listOf("Cow", "Buffalo"), 0, expanded)
            MiniRow("Qty • Fat • SNF • Rate", "₹ Total", expanded)
            MiniNotice("Variation Alert (±25% / ±0.5)", expanded)
        }
        "owner_cow_buffalo" -> {
            MiniHeader("Cow & Buffalo", expanded, showIcons = false)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MiniStat("Cow Milk", "Chart", MaterialTheme.colorScheme.primaryContainer, expanded, Modifier.weight(1f))
                MiniStat("Buffalo", "Chart", MaterialTheme.colorScheme.tertiaryContainer, expanded, Modifier.weight(1f))
            }
            MiniChips(listOf("Cow", "Buffalo", "Both"), 2, expanded)
            MiniRow("Split Dashboard & Reports", "Active", expanded)
        }
        "owner_rate_chart" -> {
            MiniHeader("Rate Chart", expanded, showIcons = false)
            MiniChips(listOf("Cow Chart", "Buffalo Chart"), 0, expanded)
            MiniRow("Exact / Slab Fat + SNF", "Matrix", expanded)
            MiniRow("Past Charts Locked", "Safe", expanded)
            MiniButton("Pending Rates", expanded)
        }
        "owner_payments_settlements" -> {
            MiniHeader("Ledger & Payments", expanded, showIcons = false)
            MiniBanner("Net Payable Balance", "Decimal", expanded)
            MiniRow("Milk Bill • Feed • Advance", "Deductions", expanded)
            MiniChips(listOf("Cash", "UPI", "Bank"), 1, expanded)
            MiniButton("Record Payment", expanded)
        }
        "owner_advance_credit" -> {
            MiniHeader("Advances (Uchal)", expanded, showIcons = false)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MiniStat("Issued", "Track", MaterialTheme.colorScheme.secondaryContainer, expanded, Modifier.weight(1f))
                MiniStat("Balance", "Due", MaterialTheme.colorScheme.errorContainer, expanded, Modifier.weight(1f))
            }
            MiniChips(listOf("Auto Deduct", "Fixed"), 0, expanded)
            MiniButton("New Advance", expanded)
        }
        "owner_animal_feed" -> {
            MiniHeader("Animal Feed", expanded, showIcons = false)
            MiniChips(listOf("Overview", "Stock", "Sales", "Ledger"), 2, expanded)
            MiniRow("Products • Purchases", "Adjust", expanded)
            MiniRow("Record Payment • PDF", "Receipt", expanded)
            MiniButton("Deduct from Bill", expanded)
        }
        "owner_reports_statements" -> {
            MiniHeader("Reports & Slips", expanded, showIcons = false)
            MiniChips(listOf("Reports", "Finance", "Slips"), 0, expanded)
            MiniRow("Milk Sales • Expenses • P&L", "Hub", expanded)
            MiniRow("Monthly & 10-Day Salary Slip", "PDF", expanded)
            MiniButton("Export / Share PDF", expanded)
        }
        "owner_backup_sync" -> {
            MiniHeader("Backup & Sync", expanded, showIcons = false)
            MiniNotice("AES-256 Encrypted Backup", expanded)
            MiniRow("Drive • Firebase • .omkarbak", "Local", expanded)
            MiniRow("Audit • Recycle Bin • Sync", "Restore", expanded)
            MiniButton("Backup Now", expanded)
        }

        // Customer (8)
        "customer_login" -> LoginMock("Customer Login", "Mobile / Code", "Password", "Sign In", expanded, readOnly = true)
        "customer_dashboard" -> {
            MiniHeader("Customer Portal", expanded, showIcons = false)
            MiniBanner("Identity Card • Read-Only", "Today", expanded)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MiniStat("Milk", "Payment", MaterialTheme.colorScheme.primaryContainer, expanded, Modifier.weight(1f))
                MiniStat("Expense", "Advance", MaterialTheme.colorScheme.secondaryContainer, expanded, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MiniStat("Slip", "Self Info", MaterialTheme.colorScheme.tertiaryContainer, expanded, Modifier.weight(1f))
            }
        }
        "customer_milk_history" -> {
            MiniHeader("Milk Collection", expanded, showIcons = false)
            MiniField("Date Selector", expanded)
            MiniRow("AM • Cow • Liters", "Fat/SNF", expanded)
            MiniRow("PM • Buffalo • Rate", "₹ Total", expanded)
            MiniNotice("Read-Only history", expanded)
        }
        "customer_payment_details" -> {
            MiniHeader("Payment Details", expanded, showIcons = false)
            MiniBanner("Paid & Pending Balance", "Read-Only", expanded)
            MiniRow("Date • Cash / UPI / Bank", "₹ Paid", expanded)
            MiniRow("Matched with Dairy Ledger", "Verified", expanded)
        }
        "customer_self_expense" -> {
            MiniHeader("Self Expense", expanded, showIcons = false)
            MiniChips(listOf("Feed & Exp", "Ledger", "Balance"), 0, expanded)
            MiniRow("Feed Dues & Deductions", "₹", expanded)
            MiniRow("Advance & Net Payable", "Read-Only", expanded)
        }
        "customer_self_advance" -> {
            MiniHeader("Self Advance", expanded, showIcons = false)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MiniStat("Issued", "Uchal", MaterialTheme.colorScheme.secondaryContainer, expanded, Modifier.weight(1f))
                MiniStat("Remaining", "Due", MaterialTheme.colorScheme.errorContainer, expanded, Modifier.weight(1f))
            }
            MiniRow("Adjusted on Bill / Slip", "Read-Only", expanded)
        }
        "customer_statements_slips" -> {
            MiniHeader("Statement Slip", expanded, showIcons = false)
            MiniChips(listOf("1–10", "11–20", "21–End"), 0, expanded)
            MiniRow("Monthly Statement Totals", "₹ Net", expanded)
            MiniRow("My Receipts • Save Copy", "Preview", expanded)
            MiniButton("Load Slip", expanded)
        }
        "customer_personal_info" -> {
            MiniHeader("Self Info", expanded, showIcons = false)
            MiniRow("Code • Mobile • Village", "Read-Only", expanded)
            MiniRow("Dairy Name & Last Login", "Info", expanded)
            MiniRow("Helpline: Call / Copy", "Support", expanded)
            MiniButton("Active Sessions", expanded)
        }
    }
}

@Composable
private fun LoginMock(
    title: String,
    userHint: String,
    pwdHint: String,
    btnText: String,
    expanded: Boolean,
    readOnly: Boolean = false
) {
    MiniHeader(title, expanded, showIcons = false)
    MiniField(userHint, expanded)
    MiniField(pwdHint, expanded)
    if (readOnly) {
        MiniNotice("Read-Only Portal", expanded)
    }
    MiniButton(btnText, expanded)
}

@Composable
private fun MiniHeader(title: String, expanded: Boolean, showIcons: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = if (expanded) 8.dp else 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (expanded) 12.sp else 9.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (showIcons) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Notifications,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(if (expanded) 13.dp else 9.dp)
                )
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(if (expanded) 13.dp else 9.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniBanner(left: String, right: String, expanded: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = if (expanded) 7.dp else 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = left,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontSize = if (expanded) 11.sp else 8.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = right,
                color = MaterialTheme.colorScheme.primary,
                fontSize = if (expanded) 10.sp else 8.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun MiniStat(
    title: String,
    subtitle: String,
    bgColor: Color,
    expanded: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = bgColor,
        shape = RoundedCornerShape(7.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = if (expanded) 6.dp else 4.dp)) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = if (expanded) 10.sp else 8.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = if (expanded) 9.sp else 7.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MiniField(label: String, expanded: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = if (expanded) 10.sp else 8.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = if (expanded) 6.dp else 4.dp)
        )
    }
}

@Composable
private fun MiniRow(label: String, badge: String, expanded: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = if (expanded) 6.dp else 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = if (expanded) 10.sp else 7.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = badge,
                color = MaterialTheme.colorScheme.primary,
                fontSize = if (expanded) 9.sp else 7.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun MiniChips(items: List<String>, selectedIndex: Int, expanded: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEachIndexed { idx, chip ->
            Surface(
                color = if (idx == selectedIndex) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = chip,
                    color = if (idx == selectedIndex) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontSize = if (expanded) 9.5.sp else 7.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = if (expanded) 4.dp else 2.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniNotice(text: String, expanded: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = if (expanded) 5.dp else 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(if (expanded) 12.dp else 9.dp)
            )
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                fontSize = if (expanded) 10.sp else 7.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MiniButton(text: String, expanded: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primary,
        shape = RoundedCornerShape(7.dp)
    ) {
        Box(
            modifier = Modifier.padding(vertical = if (expanded) 7.dp else 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = if (expanded) 11.sp else 8.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}
