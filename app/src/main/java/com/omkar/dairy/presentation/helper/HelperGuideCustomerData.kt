package com.omkar.dairy.presentation.helper

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CurrencyRupee
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.ReceiptLong
import com.example.R

val CUSTOMER_HELPER_GUIDES: List<HelperGuideItem> = listOf(
    HelperGuideItem(
        id = "customer_login",
        role = HelperGuideRole.CUSTOMER,
        category = HelperCategory.LOGIN_DASH,
        icon = Icons.Outlined.Login,
        titleRes = R.string.help_c1_title,
        purposeRes = R.string.help_c1_purpose,
        navPathRes = R.string.help_c1_nav,
        stepsRes = listOf(
            R.string.help_c1_s1,
            R.string.help_c1_s2,
            R.string.help_c1_s3,
            R.string.help_c1_s4
        ),
        controlsRes = R.string.help_c1_controls,
        expectedResultRes = R.string.help_c1_expected,
        troubleshootingRes = R.string.help_c1_errors,
        captionRes = R.string.help_c1_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "customer_dashboard",
        role = HelperGuideRole.CUSTOMER,
        category = HelperCategory.LOGIN_DASH,
        icon = Icons.Outlined.Dashboard,
        titleRes = R.string.help_c2_title,
        purposeRes = R.string.help_c2_purpose,
        navPathRes = R.string.help_c2_nav,
        stepsRes = listOf(
            R.string.help_c2_s1,
            R.string.help_c2_s2,
            R.string.help_c2_s3,
            R.string.help_c2_s4
        ),
        controlsRes = R.string.help_c2_controls,
        expectedResultRes = R.string.help_c2_expected,
        troubleshootingRes = R.string.help_c2_errors,
        captionRes = R.string.help_c2_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "customer_milk_history",
        role = HelperGuideRole.CUSTOMER,
        category = HelperCategory.MILK_RATES,
        icon = Icons.Outlined.LocalDrink,
        titleRes = R.string.help_c3_title,
        purposeRes = R.string.help_c3_purpose,
        navPathRes = R.string.help_c3_nav,
        stepsRes = listOf(
            R.string.help_c3_s1,
            R.string.help_c3_s2,
            R.string.help_c3_s3
        ),
        controlsRes = R.string.help_c3_controls,
        expectedResultRes = R.string.help_c3_expected,
        troubleshootingRes = R.string.help_c3_errors,
        captionRes = R.string.help_c3_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "customer_payment_details",
        role = HelperGuideRole.CUSTOMER,
        category = HelperCategory.BILLING_FEED,
        icon = Icons.Outlined.Payments,
        titleRes = R.string.help_c4_title,
        purposeRes = R.string.help_c4_purpose,
        navPathRes = R.string.help_c4_nav,
        stepsRes = listOf(
            R.string.help_c4_s1,
            R.string.help_c4_s2,
            R.string.help_c4_s3
        ),
        controlsRes = R.string.help_c4_controls,
        expectedResultRes = R.string.help_c4_expected,
        troubleshootingRes = R.string.help_c4_errors,
        captionRes = R.string.help_c4_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "customer_self_expense",
        role = HelperGuideRole.CUSTOMER,
        category = HelperCategory.BILLING_FEED,
        icon = Icons.Outlined.ReceiptLong,
        titleRes = R.string.help_c5_title,
        purposeRes = R.string.help_c5_purpose,
        navPathRes = R.string.help_c5_nav,
        stepsRes = listOf(
            R.string.help_c5_s1,
            R.string.help_c5_s2,
            R.string.help_c5_s3
        ),
        controlsRes = R.string.help_c5_controls,
        expectedResultRes = R.string.help_c5_expected,
        troubleshootingRes = R.string.help_c5_errors,
        captionRes = R.string.help_c5_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "customer_self_advance",
        role = HelperGuideRole.CUSTOMER,
        category = HelperCategory.BILLING_FEED,
        icon = Icons.Outlined.CurrencyRupee,
        titleRes = R.string.help_c6_title,
        purposeRes = R.string.help_c6_purpose,
        navPathRes = R.string.help_c6_nav,
        stepsRes = listOf(
            R.string.help_c6_s1,
            R.string.help_c6_s2,
            R.string.help_c6_s3
        ),
        controlsRes = R.string.help_c6_controls,
        expectedResultRes = R.string.help_c6_expected,
        troubleshootingRes = R.string.help_c6_errors,
        captionRes = R.string.help_c6_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "customer_statements_slips",
        role = HelperGuideRole.CUSTOMER,
        category = HelperCategory.REPORTS_SLIPS,
        icon = Icons.Outlined.Description,
        titleRes = R.string.help_c7_title,
        purposeRes = R.string.help_c7_purpose,
        navPathRes = R.string.help_c7_nav,
        stepsRes = listOf(
            R.string.help_c7_s1,
            R.string.help_c7_s2,
            R.string.help_c7_s3,
            R.string.help_c7_s4
        ),
        controlsRes = R.string.help_c7_controls,
        expectedResultRes = R.string.help_c7_expected,
        troubleshootingRes = R.string.help_c7_errors,
        captionRes = R.string.help_c7_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "customer_personal_info",
        role = HelperGuideRole.CUSTOMER,
        category = HelperCategory.PEOPLE,
        icon = Icons.Outlined.Badge,
        titleRes = R.string.help_c8_title,
        purposeRes = R.string.help_c8_purpose,
        navPathRes = R.string.help_c8_nav,
        stepsRes = listOf(
            R.string.help_c8_s1,
            R.string.help_c8_s2,
            R.string.help_c8_s3,
            R.string.help_c8_s4
        ),
        controlsRes = R.string.help_c8_controls,
        expectedResultRes = R.string.help_c8_expected,
        troubleshootingRes = R.string.help_c8_errors,
        captionRes = R.string.help_c8_caption,
        targetRoute = HelperTargetRoute.NONE
    )
)
