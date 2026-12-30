package dev.rippo.app.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.FilterScope
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.ThemeMode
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
class SettingsScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settingsHomeScreen_rendersAllSevenCategories_andTriggersSelection() {
        val selected = mutableListOf<SettingsCategory>()

        composeRule.setContent {
            MaterialTheme {
                SettingsHomeScreen(
                    onBack = {},
                    onSelectCategory = { selected.add(it) },
                    cacheSizeText = "12 MB"
                )
            }
        }

        SettingsCategory.entries.forEach { category ->
            val tag = "settings_category_${category.name}"
            composeRule.onNodeWithTag("settings_home_list")
                .performScrollToNode(hasTestTag(tag))
            composeRule.onNodeWithTag(tag)
                .assertIsDisplayed()
        }

        composeRule.onNodeWithTag("settings_home_list")
            .performScrollToNode(hasTestTag("settings_category_FILTER"))
        composeRule.onNodeWithTag("settings_category_FILTER")
            .performClick()

        assertEquals(listOf(SettingsCategory.FILTER), selected)
    }

    @Test
    fun appearanceSettingsScreen_themeDensityAndToggles_updateState() {
        var latestPrefs = RippoPreferencesState()

        composeRule.setContent {
            MaterialTheme {
                var prefs by remember { mutableStateOf(RippoPreferencesState()) }
                AppearanceSettingsScreen(
                    preferences = prefs,
                    onThemeModeChange = {
                        prefs = prefs.copy(themeMode = it)
                        latestPrefs = prefs
                    },
                    onDensityModeChange = {
                        prefs = prefs.copy(densityMode = it)
                        latestPrefs = prefs
                    },
                    onFontScaleChange = {
                        prefs = prefs.copy(fontScale = it)
                        latestPrefs = prefs
                    },
                    onLineHeightChange = {
                        prefs = prefs.copy(lineHeightMultiplier = it)
                        latestPrefs = prefs
                    },
                    onShowAbsoluteTimeChange = {
                        prefs = prefs.copy(showAbsoluteTime = it)
                        latestPrefs = prefs
                    },
                    onShowSourceTailChange = {
                        prefs = prefs.copy(showSourceTail = it)
                        latestPrefs = prefs
                    },
                    onBack = {}
                )
            }
        }

        // V6.6：主题模式统一单源收口到设置首页「外观与黑白主题」，外观页不再重复放置入口行。
        composeRule.onNodeWithTag("row_open_theme_style").assertDoesNotExist()
        scrollAndClick("appearance_settings_list", "row_density_mode")
        composeRule.onNodeWithText("舒适").performClick()
        scrollAndClick("appearance_settings_list", "toggle_absolute_time")
        scrollAndClick("appearance_settings_list", "toggle_source_tail")

        assertEquals(DensityMode.COMFORTABLE, latestPrefs.densityMode)
        assertTrue(latestPrefs.showAbsoluteTime)
        assertFalse(latestPrefs.showSourceTail)

        composeRule.onNodeWithTag("appearance_settings_list")
            .performScrollToNode(hasTestTag("slider_font_scale"))
        composeRule.onNodeWithTag("slider_font_scale").assertIsDisplayed()
        composeRule.onNodeWithTag("appearance_settings_list")
            .performScrollToNode(hasTestTag("slider_line_height"))
        composeRule.onNodeWithTag("slider_line_height").assertIsDisplayed()
    }

    @Test
    fun navigationSettingsScreen_tabVisibilityAndGestures_updateState() {
        var latestPrefs = RippoPreferencesState()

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
                    onDoubleTapHomeRefreshChange = {
                        prefs = prefs.copy(doubleTapHomeRefresh = it)
                        latestPrefs = prefs
                    },
                    onAutoHideTopBarChange = {
                        prefs = prefs.copy(autoHideTopBar = it)
                        latestPrefs = prefs
                    },
                    onBack = {}
                )
            }
        }

        // W5C-2：默认 3-Tab 为 首页 / 分组 / 消息，发现与我的默认关闭（可选栏位）。
        assertEquals(
            listOf(BottomTab.HOME, BottomTab.GROUPS, BottomTab.MESSAGE),
            latestPrefs.visibleTabs
        )

        scrollAndClick("navigation_settings_list", "tab_toggle_DISCOVER")
        scrollAndClick("navigation_settings_list", "toggle_double_tap_refresh")
        scrollAndClick("navigation_settings_list", "tab_toggle_PROFILE")
        scrollAndClick("navigation_settings_list", "row_startup_tab")
        composeRule.onNodeWithTag("startup_tab_PROFILE").performClick()

        assertTrue(BottomTab.DISCOVER in latestPrefs.visibleTabs)
        assertTrue(BottomTab.HOME in latestPrefs.visibleTabs)
        assertTrue(BottomTab.PROFILE in latestPrefs.visibleTabs)
        assertFalse(latestPrefs.doubleTapHomeRefresh)
        assertEquals(BottomTab.PROFILE, latestPrefs.startupTab)
    }

    @Test
    fun filterCenterScreen_addAndRemoveKeyword_andBackupCallbacks() {
        var latestFilter = FilterConfig(
            keywords = listOf(KeywordRule(text = "旧词", scopes = setOf(FilterScope.POST)))
        )
        var exportClicked = false
        var importClicked = false

        composeRule.setContent {
            MaterialTheme {
                var filter by remember { mutableStateOf(latestFilter) }
                FilterCenterScreen(
                    filterConfig = filter,
                    onHideAdsChange = {
                        filter = filter.copy(hideAds = it)
                        latestFilter = filter
                    },
                    onHideHotSearchChange = {
                        filter = filter.copy(hideHotSearch = it)
                        latestFilter = filter
                    },
                    onHideRecommendationsChange = {
                        filter = filter.copy(hideRecommendations = it)
                        latestFilter = filter
                    },
                    onAddKeyword = { rule ->
                        filter = filter.copy(keywords = filter.keywords + rule)
                        latestFilter = filter
                    },
                    onToggleKeyword = { text, enabled ->
                        filter = filter.copy(
                            keywords = filter.keywords.map {
                                if (it.text == text) it.copy(enabled = enabled) else it
                            }
                        )
                        latestFilter = filter
                    },
                    onRemoveKeyword = { text ->
                        filter = filter.copy(keywords = filter.keywords.filterNot { it.text == text })
                        latestFilter = filter
                    },
                    onAddMutedUser = { user ->
                        filter = filter.copy(mutedUsers = filter.mutedUsers + user)
                        latestFilter = filter
                    },
                    onToggleMutedUser = { _, _ -> },
                    onRemoveMutedUser = { _ -> },
                    onAddMutedTopic = { topic ->
                        filter = filter.copy(mutedTopics = filter.mutedTopics + topic)
                        latestFilter = filter
                    },
                    onRemoveMutedTopic = { topic ->
                        filter = filter.copy(mutedTopics = filter.mutedTopics - topic)
                        latestFilter = filter
                    },
                    onAddMutedSource = { source ->
                        filter = filter.copy(mutedSources = filter.mutedSources + source)
                        latestFilter = filter
                    },
                    onRemoveMutedSource = { source ->
                        filter = filter.copy(mutedSources = filter.mutedSources - source)
                        latestFilter = filter
                    },
                    onExportJson = { exportClicked = true },
                    onImportJson = { importClicked = true },
                    onBack = {}
                )
            }
        }

        // Remove existing keyword
        scrollAndClick("filter_center_list", "remove_keyword_旧词")
        assertTrue(latestFilter.keywords.isEmpty())

        // Add new keyword with REPOST deselected
        scrollAndClick("filter_center_list", "btn_add_keyword")
        composeRule.onNodeWithTag("dialog_keyword_input").performTextInput("热搜推广")
        composeRule.onNodeWithTag("scope_chip_REPOST").performClick()
        composeRule.onNodeWithTag("dialog_keyword_confirm").performClick()

        assertEquals(1, latestFilter.keywords.size)
        assertEquals("热搜推广", latestFilter.keywords.first().text)
        assertEquals(setOf(FilterScope.POST, FilterScope.COMMENT), latestFilter.keywords.first().scopes)

        // Trigger JSON Export / Import
        scrollAndClick("filter_center_list", "btn_export_json")
        scrollAndClick("filter_center_list", "btn_import_json")
        assertTrue(exportClicked)
        assertTrue(importClicked)
    }

    @Test
    fun mediaAndDataSettingsScreen_splitsByCategory_andKeepsCallbacks() {
        var latestPrefs = RippoPreferencesState()
        var clearedCache = false
        var exportedLog = false
        val categoryState = mutableStateOf(SettingsCategory.MEDIA)

        composeRule.setContent {
            MaterialTheme {
                var prefs by remember { mutableStateOf(RippoPreferencesState()) }
                MediaAndDataSettingsScreen(
                    preferences = prefs,
                    onUnwatermarkedOriginalSaveChange = {
                        prefs = prefs.copy(unwatermarkedOriginalSave = it)
                        latestPrefs = prefs
                    },
                    onAutoPlayLivePhotoChange = {
                        prefs = prefs.copy(autoPlayLivePhoto = it)
                        latestPrefs = prefs
                    },
                    onDefaultVideoSpeedChange = {
                        prefs = prefs.copy(defaultVideoSpeed = it)
                        latestPrefs = prefs
                    },
                    onHistoryRetentionDaysChange = {
                        prefs = prefs.copy(historyRetentionDays = it)
                        latestPrefs = prefs
                    },
                    onClearCache = { clearedCache = true },
                    onExportDiagnosticLog = { exportedLog = true },
                    onBack = {},
                    cacheSizeText = "24 MB",
                    appVersion = "0.1.0",
                    category = categoryState.value,
                )
            }
        }

        // MEDIA：只显示「媒体与下载」这一节。
        scrollAndClick("media_settings_list", "toggle_unwatermarked_save")
        scrollAndClick("media_settings_list", "row_default_video_speed")
        composeRule.onNodeWithTag("speed_option_1.5").performClick()
        assertFalse(latestPrefs.unwatermarkedOriginalSave)
        assertEquals(1.5f, latestPrefs.defaultVideoSpeed, 0.01f)
        composeRule.onNodeWithTag("retention_chip_90").assertDoesNotExist()
        composeRule.onNodeWithTag("row_about_version").assertDoesNotExist()

        // DATA_CACHE：只显示「本地记录与缓存」这一节。
        composeRule.runOnIdle { categoryState.value = SettingsCategory.DATA_CACHE }
        composeRule.waitForIdle()
        scrollAndClick("media_settings_list", "row_history_retention_days")
        composeRule.onNodeWithTag("retention_option_90").performClick()
        scrollAndClick("media_settings_list", "row_clear_cache")
        assertEquals(90, latestPrefs.historyRetentionDays)
        assertTrue(clearedCache)
        composeRule.onNodeWithTag("toggle_unwatermarked_save").assertDoesNotExist()
        composeRule.onNodeWithTag("row_about_version").assertDoesNotExist()

        // ABOUT：只显示「关于Rippo」这一节。
        composeRule.runOnIdle { categoryState.value = SettingsCategory.ABOUT }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_settings_list")
            .performScrollToNode(hasTestTag("row_about_version"))
        composeRule.onNodeWithText("v0.1.0").assertIsDisplayed()
        scrollAndClick("media_settings_list", "row_export_diagnostic_log")
        assertTrue(exportedLog)
        composeRule.onNodeWithTag("row_clear_cache").assertDoesNotExist()
    }

    private fun scrollAndClick(listTag: String, targetTag: String) {
        composeRule.onNodeWithTag(listTag).performScrollToNode(hasTestTag(targetTag))
        composeRule.onNodeWithTag(targetTag).performClick()
    }

    private fun scrollAndClickAppearanceOption(listTag: String, label: String) {
        composeRule.onNodeWithTag(listTag).performScrollToNode(hasText(label))
        composeRule.onNodeWithText(label).performClick()
    }
}
