package dev.rippo.app.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.data.media.SavePathOptions
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoPreferencesState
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
class Wave5SettingsCoreScreensTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun basicSettingsScreen_wave5eControls_fireCallbacksAndPickPaths() {
        var homeBackExit: Boolean? = null
        var imagePath: String? = null
        var videoPath: String? = null
        var useInApp: Boolean? = null
        var useCustomTabs: Boolean? = null
        var forceNight: Boolean? = null
        var optimizeShort: Boolean? = null

        composeRule.setContent {
            MaterialTheme {
                BasicSettingsScreen(
                    state = BasicSettingsUiState(),
                    onBack = {},
                    onHomeBackExitDirectlyChange = { homeBackExit = it },
                    onImageSavePathChange = { imagePath = it },
                    onVideoSavePathChange = { videoPath = it },
                    onUseInAppBrowserChange = { useInApp = it },
                    onUseCustomTabsChange = { useCustomTabs = it },
                    onForceInAppBrowserNightModeChange = { forceNight = it },
                    onOptimizeInAppBrowserShortLinksChange = { optimizeShort = it },
                )
            }
        }

        scrollAndClick("basic_settings_list", "toggle_home_back_exit_directly")
        assertEquals(true, homeBackExit)

        scrollAndClick("basic_settings_list", "row_image_save_path")
        composeRule.onNodeWithTag("dialog_image_save_path").assertIsDisplayed()
        composeRule.onNodeWithTag("image_save_path_option_${SavePathOptions.imageOptions[1].relativePath}")
            .performClick()
        assertEquals(SavePathOptions.imageOptions[1].relativePath, imagePath)

        scrollAndClick("basic_settings_list", "row_video_save_path")
        composeRule.onNodeWithTag("dialog_video_save_path").assertIsDisplayed()
        composeRule.onNodeWithTag("video_save_path_option_${SavePathOptions.videoOptions[1].relativePath}")
            .performClick()
        assertEquals(SavePathOptions.videoOptions[1].relativePath, videoPath)

        scrollAndClick("basic_settings_list", "toggle_use_in_app_browser")
        scrollAndClick("basic_settings_list", "toggle_use_custom_tabs")
        scrollAndClick("basic_settings_list", "toggle_force_in_app_browser_night_mode")
        scrollAndClick("basic_settings_list", "toggle_optimize_in_app_browser_short_links")

        assertEquals(true, useInApp)
        assertEquals(true, useCustomTabs)
        assertEquals(true, forceNight)
        assertEquals(false, optimizeShort)
    }

    @Test
    fun mediaAndDataSettingsScreen_wave5eMediaAndChangelog_fireCallbacks() {
        var timelineCount: String? = null
        var commentImages: String? = null
        var uploadQuality: String? = null
        var improveLarge: Boolean? = null
        var defaultFullscreen: Boolean? = null
        var gestureDisabled: Boolean? = null
        var autoCloseOnEnd: Boolean? = null
        var doubleTapSeek: Boolean? = null
        var disableVideoAutoRotate: Boolean? = null
        var hideMediaTopBar: Boolean? = null

        composeRule.setContent {
            MaterialTheme {
                MediaAndDataSettingsScreen(
                    preferences = RippoPreferencesState(),
                    onUnwatermarkedOriginalSaveChange = {},
                    onAutoPlayLivePhotoChange = {},
                    onDefaultVideoSpeedChange = {},
                    onHistoryRetentionDaysChange = {},
                    onClearCache = {},
                    onExportDiagnosticLog = {},
                    onBack = {},
                    category = SettingsCategory.MEDIA,
                    onHomeTimelineCountChange = { timelineCount = it },
                    onDisplayCommentImagesChange = { commentImages = it },
                    onUploadImageQualityChange = { uploadQuality = it },
                    onImproveLargeImageQualityChange = { improveLarge = it },
                    onVideoPlayDefaultFullscreenChange = { defaultFullscreen = it },
                    onVideoGestureControlDisabledChange = { gestureDisabled = it },
                    onVideoAutoCloseOnEndChange = { autoCloseOnEnd = it },
                    onVideoDoubleTapSeekEnabledChange = { doubleTapSeek = it },
                    onDisableVideoAutoRotateChange = { disableVideoAutoRotate = it },
                    onHideMediaTopBarByDefaultChange = { hideMediaTopBar = it },
                )
            }
        }

        scrollAndClick("media_settings_list", "row_home_timeline_count")
        composeRule.onNodeWithTag("home_timeline_count_option_30").performClick()
        assertEquals("30", timelineCount)

        scrollAndClick("media_settings_list", "row_display_comment_images")
        composeRule.onNodeWithTag("comment_image_option_WIFI_ONLY").performClick()
        assertEquals("WIFI_ONLY", commentImages)

        scrollAndClick("media_settings_list", "row_upload_image_quality")
        composeRule.onNodeWithTag("upload_image_quality_option_SAVER").performClick()
        assertEquals("SAVER", uploadQuality)

        scrollAndClick("media_settings_list", "toggle_improve_large_image_quality")
        assertEquals(true, improveLarge)

        // R2-5：视频播放组迁入媒体分类。
        scrollAndClick("media_settings_list", "toggle_video_play_default_fullscreen")
        scrollAndClick("media_settings_list", "toggle_video_gesture_control_disabled")
        scrollAndClick("media_settings_list", "toggle_video_auto_close_on_end")
        scrollAndClick("media_settings_list", "toggle_video_double_tap_seek_enabled")
        scrollAndClick("media_settings_list", "toggle_disable_video_auto_rotate")
        scrollAndClick("media_settings_list", "toggle_hide_media_top_bar_by_default")
        assertEquals(true, defaultFullscreen)
        assertEquals(true, gestureDisabled)
        assertEquals(true, autoCloseOnEnd)
        assertEquals(false, doubleTapSeek)
        assertEquals(true, disableVideoAutoRotate)
        assertEquals(true, hideMediaTopBar)
    }

    @Test
    fun mediaAndDataSettingsScreen_aboutChangelogRow_firesCallback() {
        var changelogOpened = false

        composeRule.setContent {
            MaterialTheme {
                MediaAndDataSettingsScreen(
                    preferences = RippoPreferencesState(),
                    onUnwatermarkedOriginalSaveChange = {},
                    onAutoPlayLivePhotoChange = {},
                    onDefaultVideoSpeedChange = {},
                    onHistoryRetentionDaysChange = {},
                    onClearCache = {},
                    onExportDiagnosticLog = {},
                    onBack = {},
                    category = SettingsCategory.ABOUT,
                    onOpenChangelog = { changelogOpened = true },
                )
            }
        }

        scrollAndClick("media_settings_list", "row_changelog")
        assertTrue(changelogOpened)
    }

    @Test
    fun readingHabitsScreen_wave5eControlsAndBadges_fireCallbacks() {
        var hapticEnabled: Boolean? = null
        var likeFailureToast: Boolean? = null
        var threadTimeFirst: Boolean? = null
        var detailTabSwipe: Boolean? = null
        var quickRepost: Boolean? = null
        var enterToSend: Boolean? = null
        var blockSub: Boolean? = null
        var recordHotHistory: Boolean? = null
        var previewHotComments: Boolean? = null
        var latestBadges: String? = null

        composeRule.setContent {
            MaterialTheme {
                ReadingHabitsScreen(
                    state = ReadingHabitsUiState(badgeReminderTypes = "COMMENTS,MENTIONS,LIKES"),
                    onBack = {},
                    onHapticFeedbackEnabledChange = { hapticEnabled = it },
                    onLikeFailureToastEnabledChange = { likeFailureToast = it },
                    onCommentThreadTimeFirstChange = { threadTimeFirst = it },
                    onDetailTabSwipeEnabledChange = { detailTabSwipe = it },
                    onQuickRepostEnabledChange = { quickRepost = it },
                    onDirectMessageEnterToSendChange = { enterToSend = it },
                    onBlockSubscriptionMessagesChange = { blockSub = it },
                    onBadgeReminderTypesChange = { latestBadges = it },
                    recordHotSearchHistory = true,
                    onRecordHotSearchHistoryChange = { recordHotHistory = it },
                    previewHotComments = false,
                    onPreviewHotCommentsChange = { previewHotComments = it },
                )
            }
        }

        scrollAndClick("reading_habits_list", "toggle_like_failure_toast_enabled")
        scrollAndClick("reading_habits_list", "toggle_quick_repost_enabled")
        scrollAndClick("reading_habits_list", "toggle_record_hot_search_history")
        scrollAndClick("reading_habits_list", "toggle_comment_thread_time_first")
        scrollAndClick("reading_habits_list", "toggle_detail_tab_swipe_enabled")
        scrollAndClick("reading_habits_list", "toggle_preview_hot_comments")
        scrollAndClick("reading_habits_list", "toggle_direct_message_enter_to_send")
        scrollAndClick("reading_habits_list", "toggle_block_subscription_messages")
        scrollAndClick("reading_habits_list", "toggle_haptic_feedback_enabled")

        assertEquals(true, likeFailureToast)
        assertEquals(true, quickRepost)
        assertEquals(false, recordHotHistory)
        assertEquals(true, threadTimeFirst)
        assertEquals(true, detailTabSwipe)
        assertEquals(true, previewHotComments)
        assertEquals(true, enterToSend)
        assertEquals(true, blockSub)
        assertEquals(false, hapticEnabled)

        scrollAndClick("reading_habits_list", "row_badge_reminder_types")
        composeRule.onNodeWithTag("badge_reminder_chip_DM").performClick()
        assertEquals("MENTIONS,COMMENTS,LIKES,DM", latestBadges)

        composeRule.onNodeWithTag("badge_reminder_chip_LIKES").performClick()
        assertEquals("MENTIONS,COMMENTS", latestBadges)
    }

    @Test
    fun badgeReminderTypeCodec_roundTripsCanonicalOrder() {
        val parsed = parseBadgeReminderTypes(" likes , dm , invalid , mentions ")
        assertEquals(
            setOf(BadgeReminderType.MENTIONS, BadgeReminderType.LIKES, BadgeReminderType.DM),
            parsed,
        )
        assertEquals("MENTIONS,LIKES,DM", encodeBadgeReminderTypes(parsed))
        assertFalse(BadgeReminderType.COMMENTS in parsed)
    }

    @Test
    fun readingHabitsScreen_detailCommentFocusOnEnter_reflectsStateAndFiresCallback() {
        var changed: Boolean? = null

        composeRule.setContent {
            MaterialTheme {
                ReadingHabitsScreen(
                    state = ReadingHabitsUiState(detailCommentFocusOnEnter = true),
                    onBack = {},
                    onDetailCommentFocusOnEnterChange = { changed = it },
                )
            }
        }

        composeRule.onNodeWithTag("reading_habits_list")
            .performScrollToNode(hasTestTag("row_detail_comment_focus_on_enter"))
        composeRule.onNodeWithTag("row_detail_comment_focus_on_enter").assertIsDisplayed()
        scrollAndClick("reading_habits_list", "toggle_detail_comment_focus_on_enter")
        assertEquals(false, changed)
    }

    @Test
    fun filterCenterScreen_officialPrivacyAndBlacklistRows_invokeCallback() {
        val opened = mutableListOf<Pair<String, String>>()

        composeRule.setContent {
            MaterialTheme {
                FilterCenterScreen(
                    filterConfig = FilterConfig(),
                    onHideAdsChange = {},
                    onHideHotSearchChange = {},
                    onHideRecommendationsChange = {},
                    onAddKeyword = {},
                    onToggleKeyword = { _, _ -> },
                    onRemoveKeyword = {},
                    onAddMutedUser = {},
                    onToggleMutedUser = { _, _ -> },
                    onRemoveMutedUser = {},
                    onAddMutedTopic = {},
                    onRemoveMutedTopic = {},
                    onAddMutedSource = {},
                    onRemoveMutedSource = {},
                    onExportJson = {},
                    onImportJson = {},
                    onBack = {},
                    onOpenPrivacyUrl = { title, url -> opened.add(title to url) },
                )
            }
        }

        scrollAndClick("filter_center_list", "row_official_privacy_settings")
        scrollAndClick("filter_center_list", "row_official_blacklist")

        assertEquals(
            listOf(
                "官方隐私设置" to WEIBO_OFFICIAL_PRIVACY_URL,
                "官方黑名单" to WEIBO_OFFICIAL_BLACKLIST_URL,
            ),
            opened,
        )
    }

    private fun scrollAndClick(listTag: String, targetTag: String) {
        composeRule.onNodeWithTag(listTag).performScrollToNode(hasTestTag(targetTag))
        composeRule.onNodeWithTag(targetTag).performScrollTo().performClick()
    }

    private fun scrollToAndClickText(listTag: String, label: String) {
        composeRule.onNodeWithTag(listTag).performScrollToNode(hasText(label))
        composeRule.onNodeWithText(label).performScrollTo().performClick()
    }
}
