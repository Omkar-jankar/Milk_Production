package com.omkar.dairy.presentation.customerportal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerPortalProfile
import com.omkar.dairy.domain.model.FeedCustomerLedgerDetail
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.LedgerTransactionWithBalance
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.customers.CustomerStatusBadge
import com.omkar.dairy.presentation.customers.MilkTypeBadge
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.util.Locale

private enum class SelfExpenseSubTab {
    FEED_AND_EXPENSES,
    FULL_LEDGER,
    BALANCE
}

private data class CustomerPortalMenuCardSpec(
    val tab: CustomerPortalTab,
    val titleRes: Int,
    val subtitleRes: Int,
    val icon: ImageVector,
    val testTag: String,
    val accentBg: Color,
    val accentTint: Color
)

@Composable
fun CustomerIdentityHeaderCard(profile: CustomerPortalProfile?) {
    val customer = profile?.customer ?: return
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_identity_card")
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
                        text = customer.customerCode,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MilkTypeBadge(milkType = customer.milkType)
                    CustomerStatusBadge(status = customer.status)
                }
            }
            Text(
                text = customer.customerName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${customer.mobileNumber} • ${customer.village}",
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

@Composable
fun CustomerDateSelectorCard(
    selectedDateIso: String,
    isToday: Boolean,
    onOpenDatePicker: () -> Unit,
    onSelectToday: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_date_selector_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = appString(R.string.cust_date_picker_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = DateTimeFormatterUtil.formatIndianDate(selectedDateIso),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("customer_selected_date_label")
                    )
                }
                if (isToday) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = appString(R.string.cust_date_today_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onOpenDatePicker,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("customer_date_picker_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarToday,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = appString(R.string.cust_date_select_btn),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                TextButton(
                    onClick = onSelectToday,
                    enabled = !isToday,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = if (isToday) {
                            MaterialTheme.colorScheme.surfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 88.dp, minHeight = 48.dp)
                        .testTag("customer_today_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Today,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = appString(R.string.cust_date_today_btn),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun CustomerCowMilkSummaryCard(summary: CustomerDateMilkSummary) {
    MilkSpeciesSummaryCard(
        title = appString(R.string.cust_cow_summary_title),
        morningLiters = summary.cowMorningLiters,
        eveningLiters = summary.cowEveningLiters,
        totalLiters = summary.cowTotalLiters,
        badgeBg = OmkarColors.CowCardBg,
        accentColor = OmkarColors.CowAccent,
        testTag = "customer_cow_summary_card"
    )
}

@Composable
fun CustomerBuffaloMilkSummaryCard(summary: CustomerDateMilkSummary) {
    MilkSpeciesSummaryCard(
        title = appString(R.string.cust_buffalo_summary_title),
        morningLiters = summary.buffaloMorningLiters,
        eveningLiters = summary.buffaloEveningLiters,
        totalLiters = summary.buffaloTotalLiters,
        badgeBg = OmkarColors.BuffaloCardBg,
        accentColor = OmkarColors.BuffaloAccent,
        testTag = "customer_buffalo_summary_card"
    )
}

@Composable
private fun MilkSpeciesSummaryCard(
    title: String,
    morningLiters: Double,
    eveningLiters: Double,
    totalLiters: Double,
    badgeBg: Color,
    accentColor: Color,
    testTag: String
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WaterDrop,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryStatTile(
                    label = appString(R.string.cust_summary_morning),
                    value = formatLiters(morningLiters),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                SummaryStatTile(
                    label = appString(R.string.cust_summary_evening),
                    value = formatLiters(eveningLiters),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                SummaryStatTile(
                    label = appString(R.string.cust_summary_total),
                    value = formatLiters(totalLiters),
                    valueColor = accentColor,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun CustomerOverallMilkSummaryCard(summary: CustomerDateMilkSummary) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_overall_summary_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = appString(R.string.cust_overall_summary_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryStatTile(
                    label = appString(R.string.cust_summary_cow_total),
                    value = formatLiters(summary.cowTotalLiters),
                    valueColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    modifier = Modifier.weight(1f)
                )
                SummaryStatTile(
                    label = appString(R.string.cust_summary_buffalo_total),
                    value = formatLiters(summary.buffaloTotalLiters),
                    valueColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    modifier = Modifier.weight(1f)
                )
                SummaryStatTile(
                    label = appString(R.string.cust_summary_total_qty),
                    value = formatLiters(summary.totalMilkLiters),
                    valueColor = MaterialTheme.colorScheme.primary,
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SummaryStatTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = valueColor,
                maxLines = 1
            )
        }
    }
}

@Composable
fun CustomerTodayMilkEntriesSection(summary: CustomerDateMilkSummary) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_today_entries_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = appString(R.string.cust_today_entries_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        if (!summary.hasAnyEntries) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("customer_today_empty_card")
            ) {
                Text(
                    text = if (summary.isToday) {
                        appString(R.string.cust_today_empty_milk)
                    } else {
                        appString(R.string.cust_selected_date_empty_milk)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(18.dp)
                )
            }
        } else {
            if (summary.cowEntries.isNotEmpty()) {
                Text(
                    text = appString(R.string.cust_cow_entries_header),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.CowAccent
                )
                summary.cowEntries.forEach { entry ->
                    TodayMilkEntryCard(
                        item = entry,
                        testTag = "customer_today_entry_cow_${entry.collectionId}"
                    )
                }
            }
            if (summary.buffaloEntries.isNotEmpty()) {
                Text(
                    text = appString(R.string.cust_buffalo_entries_header),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.BuffaloAccent
                )
                summary.buffaloEntries.forEach { entry ->
                    TodayMilkEntryCard(
                        item = entry,
                        testTag = "customer_today_entry_buffalo_${entry.collectionId}"
                    )
                }
            }
        }
    }
}

@Composable
private fun TodayMilkEntryCard(
    item: MilkCollection,
    testTag: String
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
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
                val sessionText = if (item.session == CollectionSession.MORNING) {
                    appString(R.string.session_morning)
                } else {
                    appString(R.string.session_evening)
                }
                Text(
                    text = "${DateTimeFormatterUtil.formatIndianDate(item.collectionDate)} • $sessionText",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                MilkTypeBadge(milkType = item.milkType)
            }
            Text(
                text = "${formatLiters(item.liters)}  •  Fat ${
                    formatDecimal2(item.fat)
                }  •  SNF ${formatDecimal2(item.snf)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val rateLabel = item.ratePerLiter?.let { "${formatRupees(it)}/L" }
                    ?: appString(R.string.rate_status_pending)
                Text(
                    text = rateLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (item.rateStatus == RateStatus.CALCULATED) {
                        OmkarColors.SuccessGreen
                    } else {
                        OmkarColors.WarningAmber
                    }
                )
                Text(
                    text = item.totalAmount?.let { formatRupees(it) } ?: "-",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
fun CustomerMenuGridSection(
    selectedTab: CustomerPortalTab,
    onSelectTab: (CustomerPortalTab) -> Unit
) {
    val menuItems = remember {
        listOf(
            CustomerPortalMenuCardSpec(
                tab = CustomerPortalTab.MILK_COLLECTION,
                titleRes = R.string.cust_menu_milk_collection,
                subtitleRes = R.string.cust_menu_milk_collection_desc,
                icon = Icons.Rounded.WaterDrop,
                testTag = "customer_menu_card_milk_collection",
                accentBg = OmkarColors.BuffaloCardBg,
                accentTint = OmkarColors.TealPrimary
            ),
            CustomerPortalMenuCardSpec(
                tab = CustomerPortalTab.PAYMENTS,
                titleRes = R.string.cust_menu_payment,
                subtitleRes = R.string.cust_menu_payment_desc,
                icon = Icons.Rounded.Payments,
                testTag = "customer_menu_card_payment",
                accentBg = OmkarColors.SuccessBg,
                accentTint = OmkarColors.SuccessGreen
            ),
            CustomerPortalMenuCardSpec(
                tab = CustomerPortalTab.SELF_EXPENSE,
                titleRes = R.string.cust_menu_self_expense,
                subtitleRes = R.string.cust_menu_self_expense_desc,
                icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                testTag = "customer_menu_card_self_expense",
                accentBg = OmkarColors.CowCardBg,
                accentTint = OmkarColors.CowAccent
            ),
            CustomerPortalMenuCardSpec(
                tab = CustomerPortalTab.ADVANCE,
                titleRes = R.string.cust_menu_self_advance,
                subtitleRes = R.string.cust_menu_self_advance_desc,
                icon = Icons.Rounded.AccountBalanceWallet,
                testTag = "customer_menu_card_self_advance",
                accentBg = OmkarColors.WarningBg,
                accentTint = OmkarColors.WarningAmber
            ),
            CustomerPortalMenuCardSpec(
                tab = CustomerPortalTab.STATEMENTS,
                titleRes = R.string.cust_menu_statement_slip,
                subtitleRes = R.string.cust_menu_statement_slip_desc,
                icon = Icons.Rounded.Description,
                testTag = "customer_menu_card_statement_slip",
                accentBg = OmkarColors.MintSurface,
                accentTint = OmkarColors.TealDark
            ),
            CustomerPortalMenuCardSpec(
                tab = CustomerPortalTab.PROFILE,
                titleRes = R.string.cust_menu_self_info,
                subtitleRes = R.string.cust_menu_self_info_desc,
                icon = Icons.Rounded.AccountCircle,
                testTag = "customer_menu_card_self_info",
                accentBg = OmkarColors.BuffaloCardBg,
                accentTint = OmkarColors.NavyInk
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_menu_grid_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = appString(R.string.cust_menu_grid_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 600.dp) 3 else 2
            val rows = menuItems.chunked(columns)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowItems.forEach { item ->
                            val isSelected = when (item.tab) {
                                CustomerPortalTab.SELF_EXPENSE ->
                                    selectedTab == CustomerPortalTab.SELF_EXPENSE ||
                                        selectedTab == CustomerPortalTab.ANIMAL_FEED ||
                                        selectedTab == CustomerPortalTab.LEDGER
                                else -> selectedTab == item.tab
                            }
                            CustomerMenuCard(
                                spec = item,
                                selected = isSelected,
                                onClick = { onSelectTab(item.tab) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(columns - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomerMenuCard(
    spec: CustomerPortalMenuCardSpec,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val borderStroke = if (selected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        tonalElevation = if (selected) 2.dp else 1.dp,
        shadowElevation = 1.dp,
        border = borderStroke,
        modifier = modifier
            .defaultMinSize(minHeight = 104.dp)
            .testTag(spec.testTag)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(spec.accentBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = appString(spec.titleRes),
                        tint = spec.accentTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
                if (selected) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = appString(R.string.cust_active_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = appString(spec.titleRes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = appString(spec.subtitleRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun CustomerSelfExpenseSection(
    summary: CustomerFinancialSummary?,
    feedLedgerDetail: FeedCustomerLedgerDetail?,
    ledgerTransactions: List<LedgerTransactionWithBalance>
) {
    var activeSubTab by remember { mutableStateOf(SelfExpenseSubTab.FEED_AND_EXPENSES) }

    val deductionDebits = remember(ledgerTransactions) {
        ledgerTransactions.filter { item ->
            val type = item.transaction.transactionType
            item.transaction.debitAmount > BigDecimal.ZERO &&
                (type == LedgerTransactionType.ANIMAL_FEED_DUES ||
                    type == LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT ||
                    type == LedgerTransactionType.ADVANCE_ADJUSTMENT ||
                    type == LedgerTransactionType.MANUAL_DEBIT_ADJUSTMENT)
        }.reversed()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_portal_self_expense_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = activeSubTab == SelfExpenseSubTab.FEED_AND_EXPENSES,
                onClick = { activeSubTab = SelfExpenseSubTab.FEED_AND_EXPENSES },
                label = { Text(appString(R.string.cust_self_expense_feed_tab)) },
                modifier = Modifier.testTag("customer_self_expense_tab_feed")
            )
            FilterChip(
                selected = activeSubTab == SelfExpenseSubTab.FULL_LEDGER,
                onClick = { activeSubTab = SelfExpenseSubTab.FULL_LEDGER },
                label = { Text(appString(R.string.cust_self_expense_ledger_tab)) },
                modifier = Modifier.testTag("customer_self_expense_tab_ledger")
            )
            FilterChip(
                selected = activeSubTab == SelfExpenseSubTab.BALANCE,
                onClick = { activeSubTab = SelfExpenseSubTab.BALANCE },
                label = { Text(appString(R.string.cust_self_expense_balance_tab)) },
                modifier = Modifier.testTag("customer_self_expense_tab_balance")
            )
        }

        when (activeSubTab) {
            SelfExpenseSubTab.FEED_AND_EXPENSES -> {
                summary?.let { fin ->
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = appString(R.string.cust_self_expense_summary_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                            ExpenseMetricLine(
                                appString(R.string.p12_cust_bal_feed_dues),
                                formatRupees(fin.totalAnimalFeedDues)
                            )
                            ExpenseMetricLine(
                                appString(R.string.p12_cust_bal_advance),
                                formatRupees(fin.remainingAdvanceBalance)
                            )
                            ExpenseMetricLine(
                                appString(R.string.p12_cust_bal_net_payable),
                                formatRupees(fin.netPayableAfterAdvance)
                            )
                        }
                    }
                }

                CustomerAnimalFeedSection(feedLedgerDetail)

                if (deductionDebits.isNotEmpty()) {
                    Text(
                        text = appString(R.string.cust_self_expense_debits_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    deductionDebits.forEach { item ->
                        val tx = item.transaction
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${DateTimeFormatterUtil.formatIndianDate(tx.transactionDate)} • ${tx.transactionType.name}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "-${formatRupees(tx.debitAmount)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.WarningAmber
                                    )
                                }
                                Text(
                                    text = tx.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else if (feedLedgerDetail == null && summary == null) {
                    Text(
                        text = appString(R.string.cust_self_expense_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            SelfExpenseSubTab.FULL_LEDGER -> CustomerLedgerSection(ledgerTransactions)
            SelfExpenseSubTab.BALANCE -> CustomerOverviewSection(summary)
        }
    }
}

@Composable
private fun ExpenseMetricLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun formatLiters(value: Double): String =
    String.format(Locale.US, "%.2f L", value)

private fun formatDecimal2(value: Double): String =
    String.format(Locale.US, "%.2f", value)

private fun formatRupees(amount: BigDecimal): String =
    String.format(Locale.US, "₹ %.2f", amount.toDouble())
