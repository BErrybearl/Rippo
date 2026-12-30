package dev.rippo.app.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.LayoutDirection
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.ui.navigation.DrawerCoverStyle
import dev.rippo.app.ui.navigation.MainDrawerContent
import dev.rippo.app.ui.navigation.MainDrawerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Wave5StyleNavScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun navigationSettingsScreen_removesDuplicateTabToggles_andSyncsCallbacks() {
        var latestPrefs = RippoPreferencesState()
        val discoverEvents = mutableListOf<Boolean>()
        val profileEvents = mutableListOf<Boolean>()

        composeRule.setContent {
            MaterialTheme {
                var prefs by remember { mutableStateOf(RippoPreferencesState()) }
                NavigationSettingsScreen(
                    preferences = prefs,
                    onVisibleTabsChange = {
                        prefs = prefs.copy(visibleTabs = it)
                        latestPrefs = prefs
                    },
                    onStartupTabChange = {
                        prefs = prefs.copy(startupTab = it)
                        latestPrefs = prefs
                    },
                    onDoubleTapHomeRefreshChange = {},
                    onAutoHideTopBarChange = {},
                    onBottomTabShowDiscoverChange = { discoverEvents.add(it) },
                    onBottomTabShowProfileChange = { profileEvents.add(it) },
                    onBack = {},
                )
            }
        }

        // Duplicate bottom-tab-optional toggles must be gone.
        composeRule.onNodeWithTag("toggle_bottom_tab_show_discover").assertDoesNotExist()
        composeRule.onNodeWithTag("toggle_bottom_tab_show_profile").assertDoesNotExist()

        scrollAndClick("navigation_settings_list", "tab_toggle_DISCOVER")
        scrollAndClick("navigation_settings_list", "tab_toggle_PROFILE")
        scrollAndClick("navigation_settings_list", "tab_toggle_DISCOVER")

        assertFalse(BottomTab.DISCOVER in latestPrefs.visibleTabs)
        assertTrue(BottomTab.PROFILE in latestPrefs.visibleTabs)
        assertEquals(listOf(true, false), discoverEvents)
        assertEquals(listOf(true), profileEvents)
    }

    @Test
    fun navigationSettingsScreen_drawerCustomizeAndCoverStylesFromEnum() {
        var customizeClicked = false
        var selectedCover = DrawerCoverStyle.THEME.key

        composeRule.setContent {
            MaterialTheme {
                var prefs by remember { mutableStateOf(RippoPreferencesState()) }
                NavigationSettingsScreen(
                    preferences = prefs,
                    onVisibleTabsChange = {},
                    onStartupTabChange = {},
                    onDoubleTapHomeRefreshChange = {},
                    onAutoHideTopBarChange = {},
                    onDrawerCoverStyleChange = {
                        selectedCover = it
                        prefs = prefs.copy(drawerCoverStyle = it)
                    },
                    onOpenDrawerMenuCustomize = { customizeClicked = true },
                    onBack = {},
                )
            }
        }

        scrollAndClick("navigation_settings_list", "row_drawer_menu_customize")
        assertTrue(customizeClicked)

        scrollAndClick("navigation_settings_list", "row_drawer_cover_style")
        DrawerCoverStyle.entries.forEach { style ->
            composeRule.onNodeWithTag("drawer_cover_style_option_${style.key}").assertIsDisplayed()
        }
        composeRule.onNodeWithTag("drawer_cover_style_option_GEOMETRIC").performClick()
        assertEquals(DrawerCoverStyle.GEOMETRIC.key, selectedCover)
    }

    @Test
    fun settingsHomeScreen_nullPreferencesUsesThreeTabFallback_andOpensThemeStyle() {
        var themeStyleClicked = false

        composeRule.setContent {
            MaterialTheme {
                SettingsHomeScreen(
                    onBack = {},
                    onSelectCategory = {},
                    preferences = null,
                    onOpenThemeStyle = { themeStyleClicked = true },
                )
            }
        }

        composeRule.onNodeWithTag("settings_home_list")
            .performScrollToNode(hasTestTag("settings_category_NAVIGATION"))
        composeRule.onNodeWithText("3 标签").assertIsDisplayed()
        composeRule.onNodeWithText("4 标签").assertDoesNotExist()

        scrollAndClick("settings_home_list", "settings_row_theme_style")
        assertTrue(themeStyleClicked)
    }

    @Test
    fun mainDrawerContent_forcesLtrEvenWhenOuterDirectionIsRtlForRightDrawer() {
        composeRule.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    MainDrawerContent(
                        state = MainDrawerUiState(displayName = "测试用户"),
                        drawerFromLeft = false,
                    )
                }
            }
        }

        val drawerDirection = composeRule
            .onNodeWithTag("main_drawer_content")
            .fetchSemanticsNode()
            .layoutInfo
            .layoutDirection
        assertEquals(LayoutDirection.Ltr, drawerDirection)
        composeRule.onNodeWithTag("drawer_user_name", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("drawer_menu_settings").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun appearanceSettingsScreen_themeStyleShortcutAndSixW5E2Controls_updateState() {
        var latestPrefs = RippoPreferencesState()
        var themeStyleClicked = false

        composeRule.setContent {
            MaterialTheme {
                var prefs by remember { mutableStateOf(RippoPreferencesState()) }
                AppearanceSettingsScreen(
                    preferences = prefs,
                    onThemeModeChange = {},
                    onDensityModeChange = {},
                    onFontScaleChange = {},
                    onLineHeightChange = {},
                    onShowAbsoluteTimeChange = {},
                    onShowSourceTailChange = {},
                    onBack = {},
                    onPostCardStyleChange = {
                        prefs = prefs.copy(postCardStyle = it)
                        latestPrefs = prefs
                    },
                    onShowPostActionButtonsChange = {
                        prefs = prefs.copy(showPostActionButtons = it)
                        latestPrefs = prefs
                    },
                    onShowPostFavoriteButtonChange = {
                        prefs = prefs.copy(showPostFavoriteButton = it)
                        latestPrefs = prefs
                    },
                    onShowPostNameIconsChange = {
                        prefs = prefs.copy(showPostNameIcons = it)
                        latestPrefs = prefs
                    },
                    onOpenThemeStyle = { themeStyleClicked = true },
                    onPostAvatarStyleChange = {
                        prefs = prefs.copy(postAvatarStyle = it)
                        latestPrefs = prefs
                    },
                    onPostLeftIndentChange = {
                        prefs = prefs.copy(postLeftIndent = it)
                        latestPrefs = prefs
                    },
                    onPostNameBoldChange = {
                        prefs = prefs.copy(postNameBold = it)
                        latestPrefs = prefs
                    },
                    onPostNameFollowsThemeChange = {
                        prefs = prefs.copy(postNameFollowsTheme = it)
                        latestPrefs = prefs
                    },
                    onShowRemarkWithNameChange = {
                        prefs = prefs.copy(showRemarkWithName = it)
                        latestPrefs = prefs
                    },
                    onCardStyleDividerChange = {
                        prefs = prefs.copy(cardStyleDivider = it)
                        latestPrefs = prefs
                    },
                )
            }
        }

        // V6.6：外观页不再重复放置「外观与黑白主题」入口（单源收口在设置首页与侧栏）。
        composeRule.onNodeWithTag("row_open_theme_style").assertDoesNotExist()
        assertTrue(!themeStyleClicked)

        scrollAndClick("appearance_settings_list", "row_post_avatar_style")
        composeRule.onNodeWithText("圆角方形").performClick()
        assertEquals("ROUNDED", latestPrefs.postAvatarStyle)

        scrollAndClick("appearance_settings_list", "row_post_avatar_style")
        composeRule.onNodeWithText("隐藏").performClick()
        assertEquals("HIDDEN", latestPrefs.postAvatarStyle)

        scrollAndClick("appearance_settings_list", "toggle_post_left_indent")
        scrollAndClick("appearance_settings_list", "toggle_post_name_bold")
        scrollAndClick("appearance_settings_list", "toggle_post_name_follows_theme")
        scrollAndClick("appearance_settings_list", "toggle_show_remark_with_name")
        scrollAndClick("appearance_settings_list", "toggle_card_style_divider")

        assertTrue(latestPrefs.postLeftIndent)
        assertTrue(latestPrefs.postNameBold)
        assertTrue(latestPrefs.postNameFollowsTheme)
        assertTrue(latestPrefs.showRemarkWithName)
        assertTrue(latestPrefs.cardStyleDivider)

        composeRule.onNodeWithText("小编 (Rippo小编)").assertIsDisplayed()

        // Verify W5D-2 live preview wiring for favorite and action bar toggles.
        composeRule.onNodeWithTag("action_bookmark_appearance_preview").assertIsDisplayed()
        scrollAndClick("appearance_settings_list", "toggle_show_post_favorite_button")
        assertFalse(latestPrefs.showPostFavoriteButton)
        composeRule.onNodeWithTag("action_bookmark_appearance_preview").assertDoesNotExist()

        scrollAndClick("appearance_settings_list", "toggle_show_post_action_buttons")
        assertFalse(latestPrefs.showPostActionButtons)
        composeRule.onNodeWithTag("action_repost_appearance_preview").assertDoesNotExist()

        scrollAndClick("appearance_settings_list", "toggle_post_card_style")
        scrollAndClick("appearance_settings_list", "toggle_show_post_name_icons")
        assertFalse(latestPrefs.postCardStyle)
        assertFalse(latestPrefs.showPostNameIcons)
    }

    @Test
    fun appearanceSettingsScreen_ipLocationPositionSelectorDrivesLivePreview() {
        var chosen: IpLocationPosition? = null
        composeRule.setContent {
            MaterialTheme {
                var position by remember { mutableStateOf(IpLocationPosition.HEADER_SUBLINE) }
                AppearanceSettingsScreen(
                    preferences = RippoPreferencesState(),
                    onDensityModeChange = {},
                    onFontScaleChange = {},
                    onLineHeightChange = {},
                    onShowAbsoluteTimeChange = {},
                    onShowSourceTailChange = {},
                    onBack = {},
                    ipLocationPosition = position,
                    onIpLocationPositionChange = {
                        position = it
                        chosen = it
                    },
                )
            }
        }

        // 默认 HEADER_SUBLINE：预览头栏元信息列出现属地。
        composeRule.onNodeWithText("上海", substring = true).assertIsDisplayed()

        scrollAndClick("appearance_settings_list", "row_ip_location_position")
        composeRule.onNodeWithText("底栏上方").performClick()
        assertEquals(IpLocationPosition.FOOTER_ABOVE, chosen)
        composeRule.onNodeWithTag("post_footer_meta_appearance_preview", useUnmergedTree = true)
            .assertIsDisplayed()

        scrollAndClick("appearance_settings_list", "row_ip_location_position")
        composeRule.onNodeWithText("隐藏属地").performClick()
        assertEquals(IpLocationPosition.HIDDEN, chosen)
        composeRule.onNodeWithTag("post_footer_meta_appearance_preview", useUnmergedTree = true)
            .assertDoesNotExist()
        composeRule.onNodeWithText("上海", substring = true).assertDoesNotExist()
    }

    private fun scrollAndClick(listTag: String, targetTag: String) {
        composeRule.onNodeWithTag(listTag).performScrollToNode(hasTestTag(targetTag))
        composeRule.onNodeWithTag(targetTag).performClick()
    }
}
