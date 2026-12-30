package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoAmoledThemeTokens
import dev.rippo.app.core.theme.RippoDarkThemeTokens
import dev.rippo.app.core.theme.RippoLightThemeTokens
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.media.SavePathOptions
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.ui.media.VideoQuality
import dev.rippo.app.ui.navigation.DrawerCoverStyle
import dev.rippo.app.ui.settings.BasicSettingsScreen
import dev.rippo.app.ui.settings.BasicSettingsUiState
import dev.rippo.app.ui.settings.HomeTabReselectAction
import dev.rippo.app.ui.settings.MediaAndDataSettingsScreen
import dev.rippo.app.ui.settings.NavigationSettingsScreen
import dev.rippo.app.ui.settings.PredictiveBackMode
import dev.rippo.app.ui.settings.ReadingHabitsScreen
import dev.rippo.app.ui.settings.ReadingHabitsUiState
import dev.rippo.app.ui.settings.SettingsCategory
import dev.rippo.app.ui.settings.SettingsRowMinHeight
import dev.rippo.app.ui.settings.SettingsRowSubtitleMinHeight
import dev.rippo.app.ui.settings.SettingsSectionSpacing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V64SettingsMenuUxTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun mediaSettings_singleChoicePopups_selectDirectly_andNoInlineChipWalls() {
        var latestPrefs = RippoPreferencesState()

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                var prefs by remember { mutableStateOf(RippoPreferencesState()) }
                MediaAndDataSettingsScreen(
                    preferences = prefs,
                    onUnwatermarkedOriginalSaveChange = {
                        prefs = prefs.copy(unwatermarkedOriginalSave = it); latestPrefs = prefs
                    },
                    onAutoPlayLivePhotoChange = {
                        prefs = prefs.copy(autoPlayLivePhoto = it); latestPrefs = prefs
                    },
                    onDefaultVideoSpeedChange = {
                        prefs = prefs.copy(defaultVideoSpeed = it); latestPrefs = prefs
                    },
                    onHistoryRetentionDaysChange = {
                        prefs = prefs.copy(historyRetentionDays = it); latestPrefs = prefs
                    },
                    onClearCache = {},
                    onExportDiagnosticLog = {},
                    onBack = {},
                    category = SettingsCategory.MEDIA,
                    defaultVideoQualityLabel = VideoQuality.entries
                        .firstOrNull { it.name == prefs.defaultVideoQuality }?.label ?: "高清 720P",
                    onDefaultVideoQualityChange = {
                        prefs = prefs.copy(defaultVideoQuality = it); latestPrefs = prefs
                    },
                    onPreloadThresholdChange = {
                        prefs = prefs.copy(preloadThreshold = it); latestPrefs = prefs
                    },
                    onAutoPlayMediaModeChange = {
                        prefs = prefs.copy(autoPlayMediaMode = it); latestPrefs = prefs
                    },
                    onImageLoadQualityChange = {
                        prefs = prefs.copy(imageLoadQuality = it); latestPrefs = prefs
                    },
                    onLongPressVideoSpeedChange = {
                        prefs = prefs.copy(longPressVideoSpeed = it); latestPrefs = prefs
                    },
                    onHomeTimelineCountChange = {
                        prefs = prefs.copy(homeTimelineCount = it); latestPrefs = prefs
                    },
                    onDisplayCommentImagesChange = {
                        prefs = prefs.copy(displayCommentImages = it); latestPrefs = prefs
                    },
                    onUploadImageQualityChange = {
                        prefs = prefs.copy(uploadImageQuality = it); latestPrefs = prefs
                    },
                )
            }
        }

        // Inline chip walls are completely gone.
        composeRule.onNodeWithTag("preload_threshold_chip_5").assertDoesNotExist()
        composeRule.onNodeWithTag("comment_image_chip_WIFI_ONLY").assertDoesNotExist()
        composeRule.onNodeWithTag("speed_chip_1.5").assertDoesNotExist()
        composeRule.onNodeWithTag("long_press_speed_chip_3.0").assertDoesNotExist()

        // Video quality opens popup and directly picks SD (not cycling to FULL_HD!).
        scrollAndOpen("media_settings_list", "row_video_quality", "dialog_video_quality")
        composeRule.onNodeWithTag("video_quality_option_SD").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("dialog_video_quality").assertDoesNotExist()
        assertEquals("SD", latestPrefs.defaultVideoQuality)

        // Auto-play media mode.
        scrollAndOpen("media_settings_list", "row_auto_play_media_mode", "dialog_auto_play_media_mode")
        composeRule.onNodeWithTag("auto_play_media_option_NEVER").performClick()
        assertEquals("NEVER", latestPrefs.autoPlayMediaMode)

        // Image load quality.
        scrollAndOpen("media_settings_list", "row_image_load_quality", "dialog_image_load_quality")
        composeRule.onNodeWithTag("image_load_quality_option_ORIGINAL").performClick()
        assertEquals("ORIGINAL", latestPrefs.imageLoadQuality)

        // Comment images.
        scrollAndOpen("media_settings_list", "row_display_comment_images", "dialog_display_comment_images")
        composeRule.onNodeWithTag("comment_image_option_WIFI_ONLY").performClick()
        assertEquals("WIFI_ONLY", latestPrefs.displayCommentImages)

        // Upload quality.
        scrollAndOpen("media_settings_list", "row_upload_image_quality", "dialog_upload_image_quality")
        composeRule.onNodeWithTag("upload_image_quality_option_SAVER").performClick()
        assertEquals("SAVER", latestPrefs.uploadImageQuality)

        // Preload threshold.
        scrollAndOpen("media_settings_list", "row_preload_threshold", "dialog_preload_threshold")
        composeRule.onNodeWithTag("preload_threshold_option_10").performClick()
        assertEquals(10, latestPrefs.preloadThreshold)

        // Home timeline count.
        scrollAndOpen("media_settings_list", "row_home_timeline_count", "dialog_home_timeline_count")
        composeRule.onNodeWithTag("home_timeline_count_option_30").performClick()
        assertEquals("30", latestPrefs.homeTimelineCount)

        // Default video speed.
        scrollAndOpen("media_settings_list", "row_default_video_speed", "dialog_default_video_speed")
        composeRule.onNodeWithTag("speed_option_1.5").performClick()
        assertEquals(1.5f, latestPrefs.defaultVideoSpeed, 0.01f)

        // Long press speed.
        scrollAndOpen("media_settings_list", "row_long_press_video_speed", "dialog_long_press_video_speed")
        composeRule.onNodeWithTag("long_press_speed_option_3.0").performClick()
        assertEquals(3.0f, latestPrefs.longPressVideoSpeed, 0.01f)
    }

    @Test
    fun mediaSettings_videoQualityLegacyCycleBridge_reachesNonAdjacentTarget() {
        var latestQuality = VideoQuality.HD
        var cycleCalls = 0

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.DARK) {
                var quality by remember { mutableStateOf(VideoQuality.HD) }
                MediaAndDataSettingsScreen(
                    preferences = RippoPreferencesState(defaultVideoQuality = quality.name),
                    onUnwatermarkedOriginalSaveChange = {},
                    onAutoPlayLivePhotoChange = {},
                    onDefaultVideoSpeedChange = {},
                    onHistoryRetentionDaysChange = {},
                    onClearCache = {},
                    onExportDiagnosticLog = {},
                    onBack = {},
                    category = SettingsCategory.MEDIA,
                    defaultVideoQualityLabel = quality.label,
                    onCycleVideoQuality = {
                        cycleCalls++
                        val entries = VideoQuality.entries
                        quality = entries[(quality.ordinal + 1) % entries.size]
                        latestQuality = quality
                    },
                )
            }
        }

        // HD (1) -> SD (0) requires 2 cycle steps (1 -> 2 -> 0) and should arrive automatically.
        scrollAndOpen("media_settings_list", "row_video_quality", "dialog_video_quality")
        composeRule.onNodeWithTag("video_quality_option_SD").performClick()
        composeRule.waitForIdle()
        assertEquals(VideoQuality.SD, latestQuality)
        assertEquals(2, cycleCalls)
    }

    @Test
    fun dataCacheSettings_retentionUsesPopupPicker() {
        var retention = 30

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                var days by remember { mutableStateOf(30) }
                MediaAndDataSettingsScreen(
                    preferences = RippoPreferencesState(historyRetentionDays = days),
                    onUnwatermarkedOriginalSaveChange = {},
                    onAutoPlayLivePhotoChange = {},
                    onDefaultVideoSpeedChange = {},
                    onHistoryRetentionDaysChange = { days = it; retention = it },
                    onClearCache = {},
                    onExportDiagnosticLog = {},
                    onBack = {},
                    category = SettingsCategory.DATA_CACHE,
                )
            }
        }

        composeRule.onNodeWithTag("retention_chip_90").assertDoesNotExist()
        scrollAndOpen("media_settings_list", "row_history_retention_days", "dialog_history_retention_days")
        composeRule.onNodeWithTag("retention_option_90").performClick()
        assertEquals(90, retention)
    }

    @Test
    fun navigationSettings_allSelectorsUsePopupMenus() {
        var latestPrefs = RippoPreferencesState()

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                var prefs by remember { mutableStateOf(RippoPreferencesState()) }
                NavigationSettingsScreen(
                    preferences = prefs,
                    onVisibleTabsChange = { prefs = prefs.copy(visibleTabs = it); latestPrefs = prefs },
                    onStartupTabChange = { prefs = prefs.copy(startupTab = it); latestPrefs = prefs },
                    onDoubleTapHomeRefreshChange = {},
                    onAutoHideTopBarChange = {},
                    onNavBarModeChange = { prefs = prefs.copy(navBarMode = it); latestPrefs = prefs },
                    onHomeFabModeChange = { prefs = prefs.copy(homeFabMode = it); latestPrefs = prefs },
                    onDrawerCoverStyleChange = { prefs = prefs.copy(drawerCoverStyle = it); latestPrefs = prefs },
                    onBack = {},
                )
            }
        }

        scrollAndOpen("navigation_settings_list", "row_drawer_cover_style", "dialog_drawer_cover_style")
        composeRule.onNodeWithTag("drawer_cover_style_option_${DrawerCoverStyle.GEOMETRIC.key}").performClick()
        assertEquals(DrawerCoverStyle.GEOMETRIC.key, latestPrefs.drawerCoverStyle)

        scrollAndOpen("navigation_settings_list", "row_nav_bar_mode", "dialog_nav_bar_mode")
        composeRule.onNodeWithTag("nav_bar_mode_option_TOP").performClick()
        assertEquals("TOP", latestPrefs.navBarMode)

        scrollAndOpen("navigation_settings_list", "row_startup_tab", "dialog_startup_tab")
        composeRule.onNodeWithTag("startup_tab_MESSAGE").performClick()
        assertEquals(BottomTab.MESSAGE, latestPrefs.startupTab)

        scrollAndOpen("navigation_settings_list", "row_home_fab_mode", "dialog_home_fab_mode")
        composeRule.onNodeWithTag("home_fab_mode_option_COMPOSE").performClick()
        assertEquals("COMPOSE", latestPrefs.homeFabMode)

        // Check airy row height on single-choice row (subtitle present -> >= 60dp).
        composeRule.onNodeWithTag("row_home_fab_mode").assertHeightIsAtLeast(SettingsRowSubtitleMinHeight)
    }

    @Test
    fun readingHabits_usesPopupMenus_andAiryHeights() {
        var reselect = HomeTabReselectAction.SCROLL_TO_TOP
        var badges = "COMMENTS,MENTIONS,LIKES"

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                var readingState by remember { mutableStateOf(ReadingHabitsUiState(badgeReminderTypes = badges)) }
                ReadingHabitsScreen(
                    state = readingState,
                    onBack = {},
                    onHomeTabReselectActionChange = {
                        reselect = it
                        readingState = readingState.copy(homeTabReselectAction = it)
                    },
                    onBadgeReminderTypesChange = {
                        badges = it
                        readingState = readingState.copy(badgeReminderTypes = it)
                    },
                )
            }
        }

        scrollAndOpen("reading_habits_list", "row_home_tab_reselect_action", "dialog_home_tab_reselect_action")
        composeRule.onNodeWithTag("home_tab_reselect_option_REFRESH").performClick()
        assertEquals(HomeTabReselectAction.REFRESH, reselect)

        // Inline multi-select chip wall is gone; opens checkbox dialog instead.
        composeRule.onNodeWithTag("badge_reminder_types_row").assertDoesNotExist()
        scrollAndOpen("reading_habits_list", "row_badge_reminder_types", "dialog_badge_reminder_types")
        composeRule.onNodeWithTag("badge_reminder_chip_DM").performClick()
        assertEquals("MENTIONS,COMMENTS,LIKES,DM", badges)
        composeRule.onNodeWithText("完成").performClick()
        composeRule.onNodeWithTag("dialog_badge_reminder_types").assertDoesNotExist()

        composeRule.onNodeWithTag("row_badge_reminder_types").assertHeightIsAtLeast(SettingsRowSubtitleMinHeight)
        assertTrue(SettingsRowMinHeight >= 56.dp)
        assertEquals(16.dp, SettingsSectionSpacing)
    }

    @Test
    fun basicSettings_allSelectorsUsePopupMenus() {
        var backMode = PredictiveBackMode.BOTH
        var imagePath = SavePathOptions.DEFAULT_IMAGE_PATH
        var videoPath = SavePathOptions.DEFAULT_VIDEO_PATH

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.DARK) {
                var basicState by remember { mutableStateOf(BasicSettingsUiState()) }
                BasicSettingsScreen(
                    state = basicState,
                    onBack = {},
                    onPredictiveBackModeChange = {
                        backMode = it
                        basicState = basicState.copy(predictiveBackMode = it)
                    },
                    onImageSavePathChange = {
                        imagePath = it
                        basicState = basicState.copy(imageSavePath = it)
                    },
                    onVideoSavePathChange = {
                        videoPath = it
                        basicState = basicState.copy(videoSavePath = it)
                    },
                )
            }
        }

        scrollAndOpen("basic_settings_list", "row_predictive_back_mode", "dialog_predictive_back_mode")
        composeRule.onNodeWithTag("predictive_back_option_RIGHT").performClick()
        assertEquals(PredictiveBackMode.RIGHT, backMode)

        scrollAndOpen("basic_settings_list", "row_image_save_path", "dialog_image_save_path")
        composeRule.onNodeWithTag("image_save_path_option_${SavePathOptions.imageOptions[1].relativePath}")
            .performClick()
        assertEquals(SavePathOptions.imageOptions[1].relativePath, imagePath)

        scrollAndOpen("basic_settings_list", "row_video_save_path", "dialog_video_save_path")
        composeRule.onNodeWithTag("video_save_path_option_${SavePathOptions.videoOptions[1].relativePath}")
            .performClick()
        assertEquals(SavePathOptions.videoOptions[1].relativePath, videoPath)
    }

    @Test
    fun v4Themes_haveNonPurpleAccent_andDistinctSurfaces() {
        val themes = listOf(RippoLightThemeTokens, RippoDarkThemeTokens, RippoAmoledThemeTokens)
        themes.forEach { tokens ->
            // M3 default purple is around 0xFF6750A4 / 0xFFD0BCFF (blue+red > green significantly).
            // Rippo V4 neutral blue accent has blue > green > red.
            assertTrue(
                "Expected non-purple accent for ${tokens.resolvedTheme}, got ${tokens.accent}",
                tokens.accent.blue > tokens.accent.green && tokens.accent.green > tokens.accent.red,
            )
            assertTrue(
                "Expected cardSurface distinct from canvas for ${tokens.resolvedTheme}",
                tokens.cardSurface != tokens.canvas,
            )
        }
    }

    private fun scrollAndOpen(listTag: String, rowTag: String, dialogTag: String) {
        composeRule.onNodeWithTag(listTag).performScrollToNode(hasTestTag(rowTag))
        composeRule.onNodeWithTag(rowTag).performClick()
        composeRule.onNodeWithTag(dialogTag).assertIsDisplayed()
    }
}
