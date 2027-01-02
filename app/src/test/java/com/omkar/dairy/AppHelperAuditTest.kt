package com.omkar.dairy

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.helper.ADMIN_HELPER_GUIDES
import com.omkar.dairy.presentation.helper.AppHelperScreen
import com.omkar.dairy.presentation.helper.CUSTOMER_HELPER_GUIDES
import com.omkar.dairy.presentation.helper.HELPER_GUIDE_ITEMS
import com.omkar.dairy.presentation.helper.HelperGuideRole
import com.omkar.dairy.presentation.helper.HelperTargetRoute
import com.omkar.dairy.presentation.helper.OWNER_HELPER_GUIDES
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppHelperAuditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun localizedContext(languageTag: String): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(languageTag))
        return base.createConfigurationContext(config)
    }

    @Test
    fun guideCountsAndIds_matchRequiredRoleSeparation() {
        assertEquals(25, HELPER_GUIDE_ITEMS.size)
        assertEquals(5, ADMIN_HELPER_GUIDES.size)
        assertEquals(12, OWNER_HELPER_GUIDES.size)
        assertEquals(8, CUSTOMER_HELPER_GUIDES.size)

        val uniqueIds = HELPER_GUIDE_ITEMS.map { it.id }.toSet()
        assertEquals(25, uniqueIds.size)

        assertTrue(ADMIN_HELPER_GUIDES.all { it.role == HelperGuideRole.ADMIN })
        assertTrue(OWNER_HELPER_GUIDES.all { it.role == HelperGuideRole.OWNER })
        assertTrue(CUSTOMER_HELPER_GUIDES.all { it.role == HelperGuideRole.CUSTOMER })

        // Cross-role routes must remain disabled inside Owner-protected APP_HELPER.
        assertTrue(ADMIN_HELPER_GUIDES.all { it.targetRoute == HelperTargetRoute.NONE })
        assertTrue(CUSTOMER_HELPER_GUIDES.all { it.targetRoute == HelperTargetRoute.NONE })

        // Genuine screenshots cannot be captured in headless build container.
        assertTrue(HELPER_GUIDE_ITEMS.all { !it.screenshotCaptured })
    }

    @Test
    fun allGuideStrings_resolveNonEmptyInEnglishAndMarathi_andNoOutdatedUpcomingClaims() {
        val locales = listOf("en", "mr")
        locales.forEach { tag ->
            val ctx = localizedContext(tag)
            HELPER_GUIDE_ITEMS.forEach { item ->
                val allText = buildString {
                    listOf(
                        item.titleRes,
                        item.purposeRes,
                        item.navPathRes,
                        item.controlsRes,
                        item.expectedResultRes,
                        item.troubleshootingRes,
                        item.captionRes
                    ).forEach { resId ->
                        val str = ctx.getString(resId)
                        assertTrue("Empty resource $resId for ${item.id} ($tag)", str.isNotBlank())
                        append(str).append(' ')
                    }
                    assertTrue("Missing steps for ${item.id}", item.stepsRes.size >= 3)
                    item.stepsRes.forEach { stepRes ->
                        val str = ctx.getString(stepRes)
                        assertTrue("Empty step $stepRes for ${item.id} ($tag)", str.isNotBlank())
                        append(str).append(' ')
                    }
                }.lowercase()

                assertFalse(
                    "Outdated upcoming claim found in ${item.id} ($tag)",
                    allText.contains("reserved for future updates") ||
                        allText.contains("पुढील अपडेटसाठी राखीव")
                )
            }
        }
    }

    @Test
    fun appHelperScreen_roleFiltersAndSearchWork_andOpenFeatureEmitsAnimalFeed() {
        var openedTarget: HelperTargetRoute? = null

        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    AppHelperScreen(
                        onBack = {},
                        onOpenFeature = { openedTarget = it },
                        helplineNumber = null
                    )
                }
            }
        }

        // Honest screenshot banner visible
        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_screenshot_status_banner"))
        composeRule.onNodeWithTag("helper_screenshot_status_banner").assertIsDisplayed()

        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_results_count"))
        composeRule.onNodeWithText("25 guides shown").assertIsDisplayed()

        // Filter to Admin Help (5)
        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_role_admin"))
        composeRule.onNodeWithTag("helper_role_admin").performClick()
        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_results_count"))
        composeRule.onNodeWithText("5 guides shown").assertIsDisplayed()

        // Filter to Customer Help (8)
        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_role_customer"))
        composeRule.onNodeWithTag("helper_role_customer").performClick()
        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_results_count"))
        composeRule.onNodeWithText("8 guides shown").assertIsDisplayed()

        // Filter to Owner Help (12)
        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_role_owner"))
        composeRule.onNodeWithTag("helper_role_owner").performClick()
        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_results_count"))
        composeRule.onNodeWithText("12 guides shown").assertIsDisplayed()

        // Deep search for "Deduct from Bill" inside Owner Animal Feed guide
        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_search_input"))
        composeRule.onNodeWithTag("helper_search_input").performTextInput("Deduct from Bill")
        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_results_count"))
        composeRule.onNodeWithText("1 guides shown").assertIsDisplayed()

        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_open_owner_animal_feed"))
        composeRule.onNodeWithTag("helper_open_owner_animal_feed")
            .performScrollTo()
            .performClick()

        assertEquals(HelperTargetRoute.ANIMAL_FEED, openedTarget)
    }

    @Test
    fun appHelperScreen_searchFindsVariationAlertAndSelfExpense() {
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    AppHelperScreen(
                        onBack = {},
                        onOpenFeature = {},
                        helplineNumber = null
                    )
                }
            }
        }

        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_search_input"))
        composeRule.onNodeWithTag("helper_search_input").performTextInput("Milk Variation Alert")
        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_card_owner_milk_collection"))
        composeRule.onNodeWithTag("helper_card_owner_milk_collection").assertExists()

        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_search_clear_button"))
        composeRule.onNodeWithTag("helper_search_clear_button").performClick()
        composeRule.onNodeWithTag("helper_search_input").performTextInput("Self Expense")
        composeRule.onNodeWithTag("helper_guide_list")
            .performScrollToNode(hasTestTag("helper_card_customer_self_expense"))
        composeRule.onNodeWithTag("helper_card_customer_self_expense").assertExists()
    }
}
