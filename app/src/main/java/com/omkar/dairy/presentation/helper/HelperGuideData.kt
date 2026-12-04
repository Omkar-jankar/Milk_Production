package com.omkar.dairy.presentation.helper

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

enum class HelperCategory(@StringRes val labelRes: Int) {
    ALL(R.string.helper_cat_all),
    DAILY(R.string.helper_cat_daily),
    RATES_BILLING(R.string.helper_cat_rates_billing),
    REPORTS_SHARE(R.string.helper_cat_reports_share),
    BACKUP_SAFETY(R.string.helper_cat_backup_safety)
}

enum class HelperTargetRoute {
    NONE,
    COLLECTION,
    PRODUCERS,
    RATE_CHART,
    LEDGER,
    ADVANCES,
    RECEIPTS,
    REPORTS,
    BACKUP,
    AUDIT_HISTORY,
    SETTINGS
}

data class HelperGuideItem(
    val id: String,
    val category: HelperCategory,
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    @StringRes val purposeRes: Int,
    @StringRes val step1Res: Int,
    @StringRes val step2Res: Int,
    @StringRes val step3Res: Int,
    @StringRes val captionRes: Int,
    val targetRoute: HelperTargetRoute
)

val HELPER_GUIDE_ITEMS: List<HelperGuideItem> = listOf(
    HelperGuideItem(
        id = "dashboard",
        category = HelperCategory.DAILY,
        icon = Icons.Rounded.Dashboard,
        titleRes = R.string.helper_item_dashboard_title,
        purposeRes = R.string.helper_item_dashboard_purpose,
        step1Res = R.string.helper_item_dashboard_s1,
        step2Res = R.string.helper_item_dashboard_s2,
        step3Res = R.string.helper_item_dashboard_s3,
        captionRes = R.string.helper_item_dashboard_caption,
        targetRoute = HelperTargetRoute.NONE
    ),
    HelperGuideItem(
        id = "collection",
        category = HelperCategory.DAILY,
        icon = Icons.Rounded.WaterDrop,
        titleRes = R.string.helper_item_collection_title,
        purposeRes = R.string.helper_item_collection_purpose,
        step1Res = R.string.helper_item_collection_s1,
        step2Res = R.string.helper_item_collection_s2,
        step3Res = R.string.helper_item_collection_s3,
        captionRes = R.string.helper_item_collection_caption,
        targetRoute = HelperTargetRoute.COLLECTION
    ),
    HelperGuideItem(
        id = "producers",
        category = HelperCategory.DAILY,
        icon = Icons.Rounded.Groups,
        titleRes = R.string.helper_item_producers_title,
        purposeRes = R.string.helper_item_producers_purpose,
        step1Res = R.string.helper_item_producers_s1,
        step2Res = R.string.helper_item_producers_s2,
        step3Res = R.string.helper_item_producers_s3,
        captionRes = R.string.helper_item_producers_caption,
        targetRoute = HelperTargetRoute.PRODUCERS
    ),
    HelperGuideItem(
        id = "rate_chart",
        category = HelperCategory.RATES_BILLING,
        icon = Icons.Rounded.TableChart,
        titleRes = R.string.helper_item_rates_title,
        purposeRes = R.string.helper_item_rates_purpose,
        step1Res = R.string.helper_item_rates_s1,
        step2Res = R.string.helper_item_rates_s2,
        step3Res = R.string.helper_item_rates_s3,
        captionRes = R.string.helper_item_rates_caption,
        targetRoute = HelperTargetRoute.RATE_CHART
    ),
    HelperGuideItem(
        id = "ledger",
        category = HelperCategory.RATES_BILLING,
        icon = Icons.Rounded.ReceiptLong,
        titleRes = R.string.helper_item_ledger_title,
        purposeRes = R.string.helper_item_ledger_purpose,
        step1Res = R.string.helper_item_ledger_s1,
        step2Res = R.string.helper_item_ledger_s2,
        step3Res = R.string.helper_item_ledger_s3,
        captionRes = R.string.helper_item_ledger_caption,
        targetRoute = HelperTargetRoute.LEDGER
    ),
    HelperGuideItem(
        id = "advance",
        category = HelperCategory.RATES_BILLING,
        icon = Icons.Rounded.AccountBalanceWallet,
        titleRes = R.string.helper_item_advance_title,
        purposeRes = R.string.helper_item_advance_purpose,
        step1Res = R.string.helper_item_advance_s1,
        step2Res = R.string.helper_item_advance_s2,
        step3Res = R.string.helper_item_advance_s3,
        captionRes = R.string.helper_item_advance_caption,
        targetRoute = HelperTargetRoute.ADVANCES
    ),
    HelperGuideItem(
        id = "receipts",
        category = HelperCategory.REPORTS_SHARE,
        icon = Icons.Rounded.PictureAsPdf,
        titleRes = R.string.helper_item_receipts_title,
        purposeRes = R.string.helper_item_receipts_purpose,
        step1Res = R.string.helper_item_receipts_s1,
        step2Res = R.string.helper_item_receipts_s2,
        step3Res = R.string.helper_item_receipts_s3,
        captionRes = R.string.helper_item_receipts_caption,
        targetRoute = HelperTargetRoute.RECEIPTS
    ),
    HelperGuideItem(
        id = "reports",
        category = HelperCategory.REPORTS_SHARE,
        icon = Icons.Rounded.Assessment,
        titleRes = R.string.helper_item_reports_title,
        purposeRes = R.string.helper_item_reports_purpose,
        step1Res = R.string.helper_item_reports_s1,
        step2Res = R.string.helper_item_reports_s2,
        step3Res = R.string.helper_item_reports_s3,
        captionRes = R.string.helper_item_reports_caption,
        targetRoute = HelperTargetRoute.REPORTS
    ),
    HelperGuideItem(
        id = "backup",
        category = HelperCategory.BACKUP_SAFETY,
        icon = Icons.Rounded.Backup,
        titleRes = R.string.helper_item_backup_title,
        purposeRes = R.string.helper_item_backup_purpose,
        step1Res = R.string.helper_item_backup_s1,
        step2Res = R.string.helper_item_backup_s2,
        step3Res = R.string.helper_item_backup_s3,
        captionRes = R.string.helper_item_backup_caption,
        targetRoute = HelperTargetRoute.BACKUP
    ),
    HelperGuideItem(
        id = "governance",
        category = HelperCategory.BACKUP_SAFETY,
        icon = Icons.Rounded.VerifiedUser,
        titleRes = R.string.helper_item_governance_title,
        purposeRes = R.string.helper_item_governance_purpose,
        step1Res = R.string.helper_item_governance_s1,
        step2Res = R.string.helper_item_governance_s2,
        step3Res = R.string.helper_item_governance_s3,
        captionRes = R.string.helper_item_governance_caption,
        targetRoute = HelperTargetRoute.AUDIT_HISTORY
    ),
    HelperGuideItem(
        id = "settings",
        category = HelperCategory.BACKUP_SAFETY,
        icon = Icons.Rounded.Settings,
        titleRes = R.string.helper_item_settings_title,
        purposeRes = R.string.helper_item_settings_purpose,
        step1Res = R.string.helper_item_settings_s1,
        step2Res = R.string.helper_item_settings_s2,
        step3Res = R.string.helper_item_settings_s3,
        captionRes = R.string.helper_item_settings_caption,
        targetRoute = HelperTargetRoute.SETTINGS
    )
)
