package com.omkar.dairy.presentation.helper

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Security
import com.example.R

val ADMIN_HELPER_GUIDES: List<HelperGuideItem> = listOf(
    HelperGuideItem(
        id = "admin_login",
        role = HelperGuideRole.ADMIN,
        category = HelperCategory.LOGIN_DASH,
        icon = Icons.Outlined.AdminPanelSettings,
        titleRes = R.string.help_a1_title,
        purposeRes = R.string.help_a1_purpose,
        navPathRes = R.string.help_a1_nav,
        stepsRes = listOf(
            R.string.help_a1_s1,
            R.string.help_a1_s2,
            R.string.help_a1_s3,
            R.string.help_a1_s4
        ),
        controlsRes = R.string.help_a1_controls,
        expectedResultRes = R.string.help_a1_expected,
        troubleshootingRes = R.string.help_a1_errors,
        captionRes = R.string.help_a1_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "admin_dashboard",
        role = HelperGuideRole.ADMIN,
        category = HelperCategory.LOGIN_DASH,
        icon = Icons.Outlined.Dashboard,
        titleRes = R.string.help_a2_title,
        purposeRes = R.string.help_a2_purpose,
        navPathRes = R.string.help_a2_nav,
        stepsRes = listOf(
            R.string.help_a2_s1,
            R.string.help_a2_s2,
            R.string.help_a2_s3,
            R.string.help_a2_s4
        ),
        controlsRes = R.string.help_a2_controls,
        expectedResultRes = R.string.help_a2_expected,
        troubleshootingRes = R.string.help_a2_errors,
        captionRes = R.string.help_a2_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "admin_create_owner",
        role = HelperGuideRole.ADMIN,
        category = HelperCategory.PEOPLE,
        icon = Icons.Outlined.PersonAdd,
        titleRes = R.string.help_a3_title,
        purposeRes = R.string.help_a3_purpose,
        navPathRes = R.string.help_a3_nav,
        stepsRes = listOf(
            R.string.help_a3_s1,
            R.string.help_a3_s2,
            R.string.help_a3_s3,
            R.string.help_a3_s4
        ),
        controlsRes = R.string.help_a3_controls,
        expectedResultRes = R.string.help_a3_expected,
        troubleshootingRes = R.string.help_a3_errors,
        captionRes = R.string.help_a3_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "admin_owner_management",
        role = HelperGuideRole.ADMIN,
        category = HelperCategory.PEOPLE,
        icon = Icons.Outlined.ManageAccounts,
        titleRes = R.string.help_a4_title,
        purposeRes = R.string.help_a4_purpose,
        navPathRes = R.string.help_a4_nav,
        stepsRes = listOf(
            R.string.help_a4_s1,
            R.string.help_a4_s2,
            R.string.help_a4_s3,
            R.string.help_a4_s4
        ),
        controlsRes = R.string.help_a4_controls,
        expectedResultRes = R.string.help_a4_expected,
        troubleshootingRes = R.string.help_a4_errors,
        captionRes = R.string.help_a4_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "admin_security",
        role = HelperGuideRole.ADMIN,
        category = HelperCategory.BACKUP_SECURITY,
        icon = Icons.Outlined.Security,
        titleRes = R.string.help_a5_title,
        purposeRes = R.string.help_a5_purpose,
        navPathRes = R.string.help_a5_nav,
        stepsRes = listOf(
            R.string.help_a5_s1,
            R.string.help_a5_s2,
            R.string.help_a5_s3,
            R.string.help_a5_s4
        ),
        controlsRes = R.string.help_a5_controls,
        expectedResultRes = R.string.help_a5_expected,
        troubleshootingRes = R.string.help_a5_errors,
        captionRes = R.string.help_a5_caption,
        targetRoute = HelperTargetRoute.NONE
    )
)
