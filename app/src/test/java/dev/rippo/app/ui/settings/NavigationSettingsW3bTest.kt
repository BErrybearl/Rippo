package dev.rippo.app.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.domain.model.RippoPreferencesState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NavigationSettingsW3bTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun navigationSettings_removesPermanentGreyTabSwitches() {
        composeRule.setContent {
            MaterialTheme {
                NavigationSettingsScreen(
                    preferences = RippoPreferencesState(),
                    onVisibleTabsChange = {},
                    onStartupTabChange = {},
                    onDoubleTapHomeRefreshChange = {},
                    onAutoHideTopBarChange = {},
                    onBack = {},
                )
            }
        }

        // HOME 固定常驻（无开关）；W5C-2 后 分组 / 消息 / 发现 / 我的 4 个可选栏位都有各自开关。
        composeRule.onNodeWithTag("tab_toggle_HOME").assertDoesNotExist()
        for (tag in listOf(
            "tab_toggle_GROUPS",
            "tab_toggle_MESSAGE",
            "tab_toggle_DISCOVER",
            "tab_toggle_PROFILE"
        )) {
            composeRule.onNodeWithTag("navigation_settings_list")
                .performScrollToNode(hasTestTag(tag))
            composeRule.onNodeWithTag(tag).assertExists()
        }
    }

    @Test
    fun navigationSettings_autoHideAndIconOnlyRealTogglesWork() {
        var latestPrefs = RippoPreferencesState()

        composeRule.setContent {
            MaterialTheme {
                var prefs by remember { mutableStateOf(RippoPreferencesState()) }
                NavigationSettingsScreen(
                    preferences = prefs,
                    onVisibleTabsChange = {},
                    onStartupTabChange = {},
                    onDoubleTapHomeRefreshChange = {},
                    onAutoHideTopBarChange = {
                        prefs = prefs.copy(autoHideTopBar = it)
                        latestPrefs = prefs
                    },
                    onBottomBarIconOnlyChange = {
                        prefs = prefs.copy(bottomBarIconOnly = it)
                        latestPrefs = prefs
                    },
                    onBack = {},
                )
            }
        }

        // V6.6：重复开关 toggle_auto_hide_topbar 已移除，由 hideNavBarOnScroll + keepTitleOnScroll 统一控制。
        composeRule.onNodeWithTag("toggle_auto_hide_topbar").assertDoesNotExist()
        composeRule.onNodeWithTag("navigation_settings_list")
            .performScrollToNode(hasTestTag("toggle_hide_nav_bar_on_scroll"))
        composeRule.onNodeWithTag("toggle_hide_nav_bar_on_scroll").assertIsDisplayed()
        composeRule.onNodeWithTag("navigation_settings_list")
            .performScrollToNode(hasTestTag("toggle_keep_title_on_scroll"))
        composeRule.onNodeWithTag("toggle_keep_title_on_scroll").assertIsDisplayed()

        // bottomBarIconOnly 默认为 false，点击后翻转为 true 并写回。
        composeRule.onNodeWithTag("navigation_settings_list")
            .performScrollToNode(hasTestTag("toggle_bottom_bar_icon_only"))
        composeRule.onNodeWithTag("toggle_bottom_bar_icon_only").performClick()
        assertTrue(latestPrefs.bottomBarIconOnly)
    }
}
