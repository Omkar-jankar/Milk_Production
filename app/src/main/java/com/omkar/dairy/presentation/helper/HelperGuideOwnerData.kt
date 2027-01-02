package com.omkar.dairy.presentation.helper

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Agriculture
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.CurrencyRupee
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.WaterDrop
import com.example.R

val OWNER_HELPER_GUIDES: List<HelperGuideItem> = listOf(
    HelperGuideItem(
        id = "owner_login",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.LOGIN_DASH,
        icon = Icons.Outlined.Login,
        titleRes = R.string.help_o1_title,
        purposeRes = R.string.help_o1_purpose,
        navPathRes = R.string.help_o1_nav,
        stepsRes = listOf(
            R.string.help_o1_s1,
            R.string.help_o1_s2,
            R.string.help_o1_s3,
            R.string.help_o1_s4
        ),
        controlsRes = R.string.help_o1_controls,
        expectedResultRes = R.string.help_o1_expected,
        troubleshootingRes = R.string.help_o1_errors,
        captionRes = R.string.help_o1_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "owner_dashboard",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.LOGIN_DASH,
        icon = Icons.Outlined.Dashboard,
        titleRes = R.string.help_o2_title,
        purposeRes = R.string.help_o2_purpose,
        navPathRes = R.string.help_o2_nav,
        stepsRes = listOf(
            R.string.help_o2_s1,
            R.string.help_o2_s2,
            R.string.help_o2_s3,
            R.string.help_o2_s4
        ),
        controlsRes = R.string.help_o2_controls,
        expectedResultRes = R.string.help_o2_expected,
        troubleshootingRes = R.string.help_o2_errors,
        captionRes = R.string.help_o2_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "owner_create_customer",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.PEOPLE,
        icon = Icons.Outlined.PersonAddAlt,
        titleRes = R.string.help_o3_title,
        purposeRes = R.string.help_o3_purpose,
        navPathRes = R.string.help_o3_nav,
        stepsRes = listOf(
            R.string.help_o3_s1,
            R.string.help_o3_s2,
            R.string.help_o3_s3,
            R.string.help_o3_s4
        ),
        controlsRes = R.string.help_o3_controls,
        expectedResultRes = R.string.help_o3_expected,
        troubleshootingRes = R.string.help_o3_errors,
        captionRes = R.string.help_o3_caption,
        targetRoute = HelperTargetRoute.CUSTOMER_ADD
    ),
    HelperGuideItem(
        id = "owner_customer_management",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.PEOPLE,
        icon = Icons.Outlined.Groups,
        titleRes = R.string.help_o4_title,
        purposeRes = R.string.help_o4_purpose,
        navPathRes = R.string.help_o4_nav,
        stepsRes = listOf(
            R.string.help_o4_s1,
            R.string.help_o4_s2,
            R.string.help_o4_s3,
            R.string.help_o4_s4
        ),
        controlsRes = R.string.help_o4_controls,
        expectedResultRes = R.string.help_o4_expected,
        troubleshootingRes = R.string.help_o4_errors,
        captionRes = R.string.help_o4_caption,
        targetRoute = HelperTargetRoute.PRODUCERS
    ),
    HelperGuideItem(
        id = "owner_milk_collection",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.MILK_RATES,
        icon = Icons.Outlined.LocalDrink,
        titleRes = R.string.help_o5_title,
        purposeRes = R.string.help_o5_purpose,
        navPathRes = R.string.help_o5_nav,
        stepsRes = listOf(
            R.string.help_o5_s1,
            R.string.help_o5_s2,
            R.string.help_o5_s3,
            R.string.help_o5_s4
        ),
        controlsRes = R.string.help_o5_controls,
        expectedResultRes = R.string.help_o5_expected,
        troubleshootingRes = R.string.help_o5_errors,
        captionRes = R.string.help_o5_caption,
        targetRoute = HelperTargetRoute.COLLECTION
    ),
    HelperGuideItem(
        id = "owner_cow_buffalo",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.MILK_RATES,
        icon = Icons.Outlined.WaterDrop,
        titleRes = R.string.help_o6_title,
        purposeRes = R.string.help_o6_purpose,
        navPathRes = R.string.help_o6_nav,
        stepsRes = listOf(
            R.string.help_o6_s1,
            R.string.help_o6_s2,
            R.string.help_o6_s3,
            R.string.help_o6_s4
        ),
        controlsRes = R.string.help_o6_controls,
        expectedResultRes = R.string.help_o6_expected,
        troubleshootingRes = R.string.help_o6_errors,
        captionRes = R.string.help_o6_caption,
        targetRoute = HelperTargetRoute.COLLECTION
    ),
    HelperGuideItem(
        id = "owner_rate_chart",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.MILK_RATES,
        icon = Icons.Outlined.TableChart,
        titleRes = R.string.help_o7_title,
        purposeRes = R.string.help_o7_purpose,
        navPathRes = R.string.help_o7_nav,
        stepsRes = listOf(
            R.string.help_o7_s1,
            R.string.help_o7_s2,
            R.string.help_o7_s3,
            R.string.help_o7_s4
        ),
        controlsRes = R.string.help_o7_controls,
        expectedResultRes = R.string.help_o7_expected,
        troubleshootingRes = R.string.help_o7_errors,
        captionRes = R.string.help_o7_caption,
        targetRoute = HelperTargetRoute.RATE_CHART
    ),
    HelperGuideItem(
        id = "owner_payments_settlements",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.BILLING_FEED,
        icon = Icons.Outlined.AccountBalanceWallet,
        titleRes = R.string.help_o8_title,
        purposeRes = R.string.help_o8_purpose,
        navPathRes = R.string.help_o8_nav,
        stepsRes = listOf(
            R.string.help_o8_s1,
            R.string.help_o8_s2,
            R.string.help_o8_s3,
            R.string.help_o8_s4
        ),
        controlsRes = R.string.help_o8_controls,
        expectedResultRes = R.string.help_o8_expected,
        troubleshootingRes = R.string.help_o8_errors,
        captionRes = R.string.help_o8_caption,
        targetRoute = HelperTargetRoute.LEDGER
    ),
    HelperGuideItem(
        id = "owner_advance_credit",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.BILLING_FEED,
        icon = Icons.Outlined.CurrencyRupee,
        titleRes = R.string.help_o9_title,
        purposeRes = R.string.help_o9_purpose,
        navPathRes = R.string.help_o9_nav,
        stepsRes = listOf(
            R.string.help_o9_s1,
            R.string.help_o9_s2,
            R.string.help_o9_s3,
            R.string.help_o9_s4
        ),
        controlsRes = R.string.help_o9_controls,
        expectedResultRes = R.string.help_o9_expected,
        troubleshootingRes = R.string.help_o9_errors,
        captionRes = R.string.help_o9_caption,
        targetRoute = HelperTargetRoute.ADVANCES
    ),
    HelperGuideItem(
        id = "owner_animal_feed",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.BILLING_FEED,
        icon = Icons.Outlined.Agriculture,
        titleRes = R.string.help_o10_title,
        purposeRes = R.string.help_o10_purpose,
        navPathRes = R.string.help_o10_nav,
        stepsRes = listOf(
            R.string.help_o10_s1,
            R.string.help_o10_s2,
            R.string.help_o10_s3,
            R.string.help_o10_s4
        ),
        controlsRes = R.string.help_o10_controls,
        expectedResultRes = R.string.help_o10_expected,
        troubleshootingRes = R.string.help_o10_errors,
        captionRes = R.string.help_o10_caption,
        targetRoute = HelperTargetRoute.ANIMAL_FEED
    ),
    HelperGuideItem(
        id = "owner_reports_statements",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.REPORTS_SLIPS,
        icon = Icons.Outlined.Assessment,
        titleRes = R.string.help_o11_title,
        purposeRes = R.string.help_o11_purpose,
        navPathRes = R.string.help_o11_nav,
        stepsRes = listOf(
            R.string.help_o11_s1,
            R.string.help_o11_s2,
            R.string.help_o11_s3,
            R.string.help_o11_s4
        ),
        controlsRes = R.string.help_o11_controls,
        expectedResultRes = R.string.help_o11_expected,
        troubleshootingRes = R.string.help_o11_errors,
        captionRes = R.string.help_o11_caption,
        targetRoute = HelperTargetRoute.REPORTS
    ),
    HelperGuideItem(
        id = "owner_backup_sync",
        role = HelperGuideRole.OWNER,
        category = HelperCategory.BACKUP_SECURITY,
        icon = Icons.Outlined.CloudUpload,
        titleRes = R.string.help_o12_title,
        purposeRes = R.string.help_o12_purpose,
        navPathRes = R.string.help_o12_nav,
        stepsRes = listOf(
            R.string.help_o12_s1,
            R.string.help_o12_s2,
            R.string.help_o12_s3,
            R.string.help_o12_s4
        ),
        controlsRes = R.string.help_o12_controls,
        expectedResultRes = R.string.help_o12_expected,
        troubleshootingRes = R.string.help_o12_errors,
        captionRes = R.string.help_o12_caption,
        targetRoute = HelperTargetRoute.BACKUP
    )
)
