package com.omkar.dairy.presentation.helper

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

/**
 * Role filter tabs separating Admin, Owner, and Customer Help guides.
 */
enum class HelperRoleFilter(@StringRes val labelRes: Int) {
    ALL(R.string.helper_role_all),
    ADMIN(R.string.helper_role_admin),
    OWNER(R.string.helper_role_owner),
    CUSTOMER(R.string.helper_role_customer)
}

/**
 * Role owner of an individual Help guide article.
 */
enum class HelperGuideRole(@StringRes val badgeRes: Int) {
    ADMIN(R.string.helper_badge_admin),
    OWNER(R.string.helper_badge_owner),
    CUSTOMER(R.string.helper_badge_customer);

    fun matches(filter: HelperRoleFilter): Boolean = when (filter) {
        HelperRoleFilter.ALL -> true
        HelperRoleFilter.ADMIN -> this == ADMIN
        HelperRoleFilter.OWNER -> this == OWNER
        HelperRoleFilter.CUSTOMER -> this == CUSTOMER
    }
}

/**
 * Topic categories aligned with the current DairySphere Management modules.
 */
enum class HelperCategory(@StringRes val labelRes: Int) {
    ALL(R.string.helper_cat_all),
    LOGIN_DASH(R.string.helper_cat_login_dash),
    PEOPLE(R.string.helper_cat_people),
    MILK_RATES(R.string.helper_cat_milk),
    BILLING_FEED(R.string.helper_cat_billing_feed),
    REPORTS_SLIPS(R.string.helper_cat_reports),
    BACKUP_SECURITY(R.string.helper_cat_backup_security)
}

/**
 * Deep-link destinations available from Help cards inside the Owner-authenticated Help route.
 */
enum class HelperTargetRoute {
    NONE,
    COLLECTION,
    COLLECTION_HISTORY,
    CUSTOMER_ATTENDANCE,
    PRODUCERS,
    CUSTOMER_ADD,
    RATE_CHART,
    LEDGER,
    ADVANCES,
    ANIMAL_FEED,
    MILK_SALES,
    DAIRY_EXPENSES,
    FINANCE_HUB,
    RECEIPTS,
    MONTHLY_STATEMENT,
    TEN_DAY_SLIP,
    REPORTS,
    ANALYTICS_DASHBOARD,
    BACKUP,
    AUDIT_HISTORY,
    RECYCLE_BIN,
    SYNC_STATUS,
    SECURITY_DASHBOARD,
    SETTINGS
}

/**
 * Structured Help article verified directly against current application source code.
 *
 * [screenshotCaptured] MUST stay false until genuine Android device/emulator screenshots
 * are added to res/drawable/. While false, the UI displays an honest "Layout Guide" diagram.
 */
data class HelperGuideItem(
    val id: String,
    val role: HelperGuideRole,
    val category: HelperCategory,
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    @StringRes val purposeRes: Int,
    @StringRes val navPathRes: Int,
    val stepsRes: List<Int>,
    @StringRes val controlsRes: Int,
    @StringRes val expectedResultRes: Int,
    @StringRes val troubleshootingRes: Int,
    @StringRes val captionRes: Int,
    val targetRoute: HelperTargetRoute = HelperTargetRoute.NONE,
    val screenshotCaptured: Boolean = false
)

val HELPER_GUIDE_ITEMS: List<HelperGuideItem> =
    ADMIN_HELPER_GUIDES + OWNER_HELPER_GUIDES + CUSTOMER_HELPER_GUIDES
