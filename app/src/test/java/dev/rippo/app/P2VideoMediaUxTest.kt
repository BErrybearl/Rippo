package dev.rippo.app

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RIPPO_MEDIA_VIDEO_CORNER_RADIUS
import dev.rippo.app.core.designsystem.RIPPO_MEDIA_VIDEO_PILL_BG_ALPHA
import dev.rippo.app.core.designsystem.RIPPO_MEDIA_VIDEO_SCRIM_ALPHA
import dev.rippo.app.core.designsystem.RippoMediaGrid
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.ui.media.ImageViewerScreen
import dev.rippo.app.ui.media.VideoPlayerScreen
import dev.rippo.app.ui.media.VideoPlayerUiState
import dev.rippo.app.ui.media.resolveVideoScreenOrientation
import dev.rippo.app.ui.settings.MediaAndDataSettingsScreen
import dev.rippo.app.ui.settings.SettingsCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * P2 视频与看图体验优化回归测试：
 * - VideoPlayerScreen：disableAutoRotate（锁定方向 + 手动全屏切换 + 退出恢复）与 hideTopBarByDefault
 * - ImageViewerScreen：hideTopBarByDefault（默认无 chrome，单击呼出，不误触关闭）
 * - MediaAndDataSettingsScreen(MEDIA)：两个纯文字视频播放开关与回调（R2-5 自阅读习惯迁入）
 * - RippoMediaGrid：视频缩略图圆角/渐变暗角/右下角 tnum 时长胶囊与第 9 格 +N 抑制
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class P2VideoMediaUxTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleVideo() = RippoMedia(
        id = "p2-vid-1",
        type = MediaType.VIDEO,
        thumbnailUrl = "",
        originalUrl = "https://example.invalid/p2.mp4",
        width = 1600,
        height = 900,
        durationSec = 96,
    )

    private fun sampleImage() = RippoMedia(
        id = "p2-img-1",
        type = MediaType.IMAGE,
        thumbnailUrl = "https://example.invalid/t/p2.jpg",
        originalUrl = "https://example.invalid/o/p2.jpg",
        width = 1080,
        height = 1440,
    )

    // ---- 1. VideoPlayerScreen: disableAutoRotate & hideTopBarByDefault ----

    @Test
    fun resolveVideoScreenOrientation_handlesDisableAutoRotateAndManualToggle() {
        // 禁用自动旋转：初始锁定，手动切换在横屏/竖屏间确定切换
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_LOCKED,
            resolveVideoScreenOrientation(
                disableAutoRotate = true,
                isFullscreen = false,
                manualFullscreenToggled = false,
            ),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            resolveVideoScreenOrientation(
                disableAutoRotate = true,
                isFullscreen = true,
                manualFullscreenToggled = true,
            ),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            resolveVideoScreenOrientation(
                disableAutoRotate = true,
                isFullscreen = false,
                manualFullscreenToggled = true,
            ),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            resolveVideoScreenOrientation(
                disableAutoRotate = true,
                isFullscreen = true,
                manualFullscreenToggled = false,
            ),
        )

        // 允许自动旋转：全屏走感应横屏，非全屏跟随系统未指定
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            resolveVideoScreenOrientation(
                disableAutoRotate = false,
                isFullscreen = false,
                manualFullscreenToggled = false,
            ),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            resolveVideoScreenOrientation(
                disableAutoRotate = false,
                isFullscreen = true,
                manualFullscreenToggled = true,
            ),
        )
    }

    @Test
    fun videoPlayer_disableAutoRotate_locksOrientation_manualButtonStillRotates_andRestoresOnDispose() {
        var showPlayer by mutableStateOf(false)
        var capturedActivity: Activity? = null

        composeRule.setContent {
            capturedActivity = LocalContext.current as? Activity
            MaterialTheme {
                if (showPlayer) {
                    Box(modifier = Modifier.size(width = 400.dp, height = 720.dp)) {
                        VideoPlayerScreen(
                            state = VideoPlayerUiState(media = sampleVideo(), isPlaying = false),
                            applyPlatformSideEffects = true,
                            disableAutoRotate = true,
                            videoSurface = { _, mod ->
                                Box(mod.fillMaxSize().testTag("mock_video_surface"))
                            },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val activity = requireNotNull(capturedActivity)

        showPlayer = true
        composeRule.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED, activity.requestedOrientation)

        // 手动全屏按钮仍可切横屏 / 切回竖屏
        composeRule.onNodeWithTag("video_fullscreen_button").performClick()
        composeRule.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, activity.requestedOrientation)

        composeRule.onNodeWithTag("video_fullscreen_button").performClick()
        composeRule.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)

        // 退出播放器恢复为未指定
        showPlayer = false
        composeRule.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
    }

    @Test
    fun videoPlayer_hideTopBarByDefault_startsHiddenAndRevealsOnTap() {
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(width = 400.dp, height = 720.dp)) {
                    VideoPlayerScreen(
                        state = VideoPlayerUiState(media = sampleVideo(), isPlaying = false),
                        applyPlatformSideEffects = false,
                        hideTopBarByDefault = true,
                        videoSurface = { _, mod ->
                            Box(mod.fillMaxSize().testTag("mock_video_surface"))
                        },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_top_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("video_bottom_bar").assertDoesNotExist()

        composeRule.onNodeWithTag("video_gesture_layer").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("video_bottom_bar").assertIsDisplayed()
    }

    @Test
    fun videoPlayer_hideTopBarByDefault_keepsControlsVisibleWhenGesturesDisabled() {
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(width = 400.dp, height = 720.dp)) {
                    VideoPlayerScreen(
                        state = VideoPlayerUiState(media = sampleVideo(), isPlaying = false),
                        applyPlatformSideEffects = false,
                        hideTopBarByDefault = true,
                        gesturesEnabled = false,
                        videoSurface = { _, mod ->
                            Box(mod.fillMaxSize().testTag("mock_video_surface"))
                        },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_top_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("video_bottom_bar").assertIsDisplayed()
    }

    // ---- 2. ImageViewerScreen: hideTopBarByDefault ----

    @Test
    fun imageViewer_hideTopBarByDefault_startsHiddenAndRevealsOnTap_withoutClickToReturn() {
        var dismissed = 0
        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = listOf(sampleImage()),
                    clickToReturnEnabled = false,
                    hideTopBarByDefault = true,
                    onDismiss = { dismissed++ },
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_close_button").assertDoesNotExist()
        composeRule.onNodeWithTag("image_viewer_page_indicator").assertDoesNotExist()

        // 首次单击呼出顶/底栏
        composeRule.onNodeWithTag("image_viewer_page_0").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(0, dismissed)
        composeRule.onNodeWithTag("image_viewer_close_button").assertIsDisplayed()
        composeRule.onNodeWithTag("image_viewer_page_indicator").assertTextEquals("1/1")

        // 再次单击收起
        composeRule.onNodeWithTag("image_viewer_page_0").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(0, dismissed)
        composeRule.onNodeWithTag("image_viewer_close_button").assertDoesNotExist()
    }

    @Test
    fun imageViewer_hideTopBarByDefault_firstTapRevealsBeforeClickToReturnDismisses() {
        var dismissed = 0
        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = listOf(sampleImage()),
                    clickToReturnEnabled = true,
                    hideTopBarByDefault = true,
                    onDismiss = { dismissed++ },
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_close_button").assertDoesNotExist()

        // 开启默认隐藏顶栏时：首击先呼出工具条，不直接退出
        composeRule.onNodeWithTag("image_viewer_page_0").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(0, dismissed)
        composeRule.onNodeWithTag("image_viewer_close_button").assertIsDisplayed()

        // 工具条已显示后再单击 -> 触发点击返回
        composeRule.onNodeWithTag("image_viewer_page_0").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(1, dismissed)
    }

    // ---- 3. MediaAndDataSettingsScreen(MEDIA): 2 media toggles & callbacks ----

    @Test
    fun readingHabits_newMediaToggles_renderAndInvokeCallbacks() {
        var prefs by mutableStateOf(
            RippoPreferencesState(
                disableVideoAutoRotate = false,
                hideMediaTopBarByDefault = true,
            )
        )
        val autoRotateEvents = mutableListOf<Boolean>()
        val hideTopBarEvents = mutableListOf<Boolean>()

        composeRule.setContent {
            RippoTheme {
                MediaAndDataSettingsScreen(
                    preferences = prefs,
                    onUnwatermarkedOriginalSaveChange = {},
                    onAutoPlayLivePhotoChange = {},
                    onDefaultVideoSpeedChange = {},
                    onHistoryRetentionDaysChange = {},
                    onClearCache = {},
                    onExportDiagnosticLog = {},
                    onBack = {},
                    category = SettingsCategory.MEDIA,
                    onDisableVideoAutoRotateChange = {
                        autoRotateEvents += it
                        prefs = prefs.copy(disableVideoAutoRotate = it)
                    },
                    onHideMediaTopBarByDefaultChange = {
                        hideTopBarEvents += it
                        prefs = prefs.copy(hideMediaTopBarByDefault = it)
                    },
                )
            }
        }

        composeRule.onNodeWithTag("media_settings_list")
            .performScrollToNode(hasTestTag("row_disable_video_auto_rotate"))
        composeRule.onNodeWithText("禁用视频自动旋转").assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_disable_video_auto_rotate").assertIsOff()
        composeRule.onNodeWithTag("toggle_disable_video_auto_rotate").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(true), autoRotateEvents)
        composeRule.onNodeWithTag("toggle_disable_video_auto_rotate").assertIsOn()

        composeRule.onNodeWithTag("media_settings_list")
            .performScrollToNode(hasTestTag("row_hide_media_top_bar_by_default"))
        composeRule.onNodeWithText("看图/视频默认隐藏顶栏").assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_hide_media_top_bar_by_default").assertIsOn()
        composeRule.onNodeWithTag("toggle_hide_media_top_bar_by_default").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false), hideTopBarEvents)
        composeRule.onNodeWithTag("toggle_hide_media_top_bar_by_default").assertIsOff()
    }

    // ---- 4. RippoMediaGrid: rounded video container, scrim & bottom-right duration pill ----

    @Test
    fun mediaGrid_videoThumbnail_rendersScrimPlayIconAndBottomRightDurationPill() {
        assertEquals(10.dp, RIPPO_MEDIA_VIDEO_CORNER_RADIUS)
        assertEquals(0.48f, RIPPO_MEDIA_VIDEO_SCRIM_ALPHA, 0.001f)
        assertEquals(0.62f, RIPPO_MEDIA_VIDEO_PILL_BG_ALPHA, 0.001f)

        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    RippoMediaGrid(media = listOf(sampleVideo()))
                }
            }
        }
        composeRule.waitForIdle()

        val cellBounds = composeRule.onNodeWithTag("rippo_media_cell_0", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val pillNode = composeRule.onNodeWithTag("rippo_media_video_duration_pill", useUnmergedTree = true)
        pillNode.assertIsDisplayed().assertTextEquals("1:36")
        val pillBounds = pillNode.getUnclippedBoundsInRoot()

        val cellCenterX = (cellBounds.left + cellBounds.right) / 2
        val cellCenterY = (cellBounds.top + cellBounds.bottom) / 2
        assertTrue(
            "Duration pill should sit in the bottom-right quadrant (pill=$pillBounds, cell=$cellBounds)",
            pillBounds.left > cellCenterX && pillBounds.top > cellCenterY,
        )
        composeRule.onNodeWithTag("rippo_media_video_scrim", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("rippo_media_video_play_icon", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun mediaGrid_videoFoldedNinthCell_suppressesScrimDurationPillAndPlayIcon() {
        val mixedMedia = (1..12).map { index ->
            RippoMedia(
                id = "fold-$index",
                type = if (index == 9) MediaType.VIDEO else MediaType.IMAGE,
                thumbnailUrl = "",
                originalUrl = "",
                width = 100,
                height = 100,
                durationSec = if (index == 9) 42 else 0,
            )
        }
        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    RippoMediaGrid(media = mixedMedia, onMediaClick = { _, _ -> })
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("rippo_media_fold_badge", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("+3")
        composeRule.onNodeWithTag("rippo_media_video_scrim", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("rippo_media_video_duration_pill", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("rippo_media_video_play_icon", useUnmergedTree = true).assertDoesNotExist()
    }
}
