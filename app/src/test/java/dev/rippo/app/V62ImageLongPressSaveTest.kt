package dev.rippo.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.media.MediaByteFetcher
import dev.rippo.app.media.MediaDownloadManager
import dev.rippo.app.media.MediaSaveRequest
import dev.rippo.app.media.MediaSaveSink
import dev.rippo.app.media.SavedMediaResult
import dev.rippo.app.ui.media.ImageViewerScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.2 长按图片保存操作菜单（Share / 微博原版风格）回归测试：
 * - 单图长按打开 `image_viewer_save_sheet`：展示「保存图片」「保存原图」，隐藏「保存全部图片」
 * - 多图长按展示「保存图片」「保存原图」「保存全部图片（共 N 张）」，并精确区分保存模式
 * - 底栏原有「批量存全部」按钮保持存在且可用
 * - 实况图长按不阻塞保存，同时提供「播放/暂停实况」与「保存实况原图 / 保存图片」
 * - 触觉反馈开关、P2 默认隐藏顶栏以及单击/下滑返回均无手势冲突
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V62ImageLongPressSaveTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleImage(index: Int) = RippoMedia(
        id = "img-$index",
        type = MediaType.IMAGE,
        thumbnailUrl = "https://example.invalid/thumb/img-$index.jpg",
        originalUrl = "https://example.invalid/orig/img-$index.jpg",
        width = 1080,
        height = 1440,
    )

    private fun sampleLivePhoto() = RippoMedia(
        id = "live-1",
        type = MediaType.LIVE_PHOTO,
        thumbnailUrl = "https://example.invalid/thumb/live-1.jpg",
        originalUrl = "https://example.invalid/orig/live-1.jpg",
        liveVideoUrl = "https://example.invalid/live/live-1.mp4",
        width = 1080,
        height = 1440,
    )

    private fun createRecordingManager(
        fetchedUrls: MutableList<String>,
        savedRequests: MutableList<MediaSaveRequest>,
        muxCalls: MutableList<Boolean> = mutableListOf(),
    ): MediaDownloadManager = MediaDownloadManager(
        fetcher = MediaByteFetcher { url ->
            fetchedUrls += url
            "bytes:$url".toByteArray()
        },
        sink = MediaSaveSink { request ->
            savedRequests += request
            SavedMediaResult(
                mediaId = request.mediaId,
                locationUri = "content://media/external_primary/images/media/${request.mediaId}",
                fileName = request.fileName,
                mimeType = request.mimeType,
                byteCount = request.bytes.size.toLong(),
            )
        },
        motionPhotoMuxer = { still, video ->
            muxCalls += true
            still + "|".toByteArray() + video
        },
    )

    @Test
    fun singleImage_longPress_opensSheetWithStandardAndOriginal_hidesSaveAll() {
        val image = sampleImage(1)
        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = listOf(image),
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_save_sheet").assertDoesNotExist()
        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("image_viewer_save_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("action_sheet_save_standard").assertIsDisplayed()
        composeRule.onNodeWithText("保存图片").assertIsDisplayed()
        composeRule.onNodeWithTag("action_sheet_save_original").assertIsDisplayed()
        composeRule.onNodeWithText("保存原图").assertIsDisplayed()
        composeRule.onNodeWithTag("action_sheet_save_all").assertDoesNotExist()
        composeRule.onNodeWithTag("action_sheet_toggle_live").assertDoesNotExist()
        composeRule.onNodeWithTag("action_sheet_cancel").assertIsDisplayed()

        // 取消按钮收起弹窗
        composeRule.onNodeWithTag("action_sheet_cancel").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_save_sheet").assertDoesNotExist()
    }

    @Test
    fun multiImage_longPressSheet_dispatchesStandardOriginalAndBatchModesDistinctly() {
        val mediaList = listOf(sampleImage(1), sampleImage(2), sampleImage(3))
        val fetchedUrls = mutableListOf<String>()
        val savedRequests = mutableListOf<MediaSaveRequest>()
        val manager = createRecordingManager(fetchedUrls, savedRequests)

        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = mediaList,
                    downloadManager = manager,
                    preferUnwatermarked = true,
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        // 翻到第 2 张，确保操作针对当前浏览页
        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_page_indicator").assertTextContains("2/3")

        // 1. 「保存图片」 -> preferUnwatermarked = false（标准/缩略地址）
        composeRule.onNodeWithTag("image_viewer_page_1").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_save_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("action_sheet_save_all").assertIsDisplayed()
        composeRule.onNodeWithText("保存全部图片（共 3 张）").assertIsDisplayed()
        composeRule.onNodeWithTag("action_sheet_save_standard").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) { savedRequests.size == 1 }
        assertEquals(listOf("https://example.invalid/thumb/img-2.jpg"), fetchedUrls)
        composeRule.onNodeWithTag("image_viewer_save_sheet").assertDoesNotExist()

        // 2. 「保存原图」 -> preferUnwatermarked = true（高清原图地址）
        composeRule.onNodeWithTag("image_viewer_page_1").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_sheet_save_original").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) { savedRequests.size == 2 }
        assertEquals("https://example.invalid/orig/img-2.jpg", fetchedUrls.last())

        // 3. 「保存全部图片（共 3 张）」 -> 批量保存全部
        fetchedUrls.clear()
        composeRule.onNodeWithTag("image_viewer_page_1").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_sheet_save_all").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) { savedRequests.size == 5 }
        assertEquals(
            listOf(
                "https://example.invalid/orig/img-1.jpg",
                "https://example.invalid/orig/img-2.jpg",
                "https://example.invalid/orig/img-3.jpg",
            ),
            fetchedUrls,
        )
    }

    @Test
    fun multiImage_bottomBarSaveAllButton_remainsPresentAndWorksAlongsideCallbacks() {
        val mediaList = listOf(sampleImage(1), sampleImage(2))
        val standardIds = mutableListOf<String>()
        val originalIds = mutableListOf<String>()
        val batchSizes = mutableListOf<Int>()

        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = mediaList,
                    onSaveStandard = { standardIds += it.id },
                    onSaveOriginal = { originalIds += it.id },
                    onSaveAll = { batchSizes += it.size },
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        // 底栏原有批量保存按钮保留并可用
        composeRule.onNodeWithTag("image_viewer_save_all").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(2), batchSizes)

        // 长按菜单三个回调互不干扰
        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_sheet_save_standard").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("img-1"), standardIds)

        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_sheet_save_original").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("img-1"), originalIds)

        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_sheet_save_all").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(2, 2), batchSizes)
    }

    @Test
    fun livePhoto_longPressSheet_allowsTogglingPlaybackAndSavingMotionOrStill() {
        val live = sampleLivePhoto()
        val fetchedUrls = mutableListOf<String>()
        val savedRequests = mutableListOf<MediaSaveRequest>()
        val muxCalls = mutableListOf<Boolean>()
        val manager = createRecordingManager(fetchedUrls, savedRequests, muxCalls)
        val liveEvents = mutableListOf<Boolean>()

        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = listOf(live),
                    autoPlayLivePhoto = false,
                    downloadManager = manager,
                    onToggleLivePhoto = { _, playing -> liveEvents += playing },
                    liveVideoContent = { _, _, _, modifier ->
                        Box(modifier = modifier.testTag("test_live_video_overlay"))
                    },
                )
            }
        }

        // 长按实况图：打开操作面板，既有播放实况又有保存实况原图 / 保存图片
        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_save_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("保存图片").assertIsDisplayed()
        composeRule.onNodeWithText("保存实况原图").assertIsDisplayed()
        composeRule.onNodeWithText("播放实况").assertIsDisplayed()

        // 播放实况
        composeRule.onNodeWithTag("action_sheet_toggle_live").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(true), liveEvents)
        composeRule.onNodeWithTag("test_live_video_overlay").assertIsDisplayed()

        // 再次长按：标签切换为「暂停实况」
        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("暂停实况").assertIsDisplayed()
        composeRule.onNodeWithTag("action_sheet_toggle_live").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(true, false), liveEvents)
        composeRule.onNodeWithTag("test_live_video_overlay").assertDoesNotExist()

        // 「保存图片」 -> 仅保存静态图（不合成 Motion Photo，不拉原图）
        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_sheet_save_standard").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) { savedRequests.size == 1 }
        assertTrue(muxCalls.isEmpty())
        assertEquals(listOf("https://example.invalid/thumb/live-1.jpg"), fetchedUrls)
        assertTrue(savedRequests.single().fileName.startsWith("rippo_"))

        // 「保存实况原图」 -> 拉取原图 + 视频并合成 MVIMG Motion Photo
        fetchedUrls.clear()
        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_sheet_save_original").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) { savedRequests.size == 2 }
        assertEquals(1, muxCalls.size)
        assertEquals(
            listOf(
                "https://example.invalid/orig/live-1.jpg",
                "https://example.invalid/live/live-1.mp4",
            ),
            fetchedUrls,
        )
        assertTrue(savedRequests.last().fileName.startsWith("MVIMG_"))

        // 底部原有实况角标按钮仍可直接点按切换
        composeRule.onNodeWithTag("image_viewer_live_badge").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(true, false, true), liveEvents)
        composeRule.onNodeWithTag("test_live_video_overlay").assertIsDisplayed()
    }

    @Test
    fun longPress_respectsHapticFeedbackEnabledFlag() {
        val haptics = mutableListOf<HapticFeedbackType>()
        val recordingHaptic = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                haptics += hapticFeedbackType
            }
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides recordingHaptic) {
                RippoTheme {
                    ImageViewerScreen(
                        mediaList = listOf(sampleImage(1)),
                        hapticFeedbackEnabled = true,
                        imageContent = { media, _, modifier, _, _ ->
                            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(text = media.id)
                            }
                        },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals(listOf(HapticFeedbackType.LongPress), haptics)
    }

    @Test
    fun longPress_withHapticDisabled_skipsVibrationAndStillOpensSheet() {
        val haptics = mutableListOf<HapticFeedbackType>()
        val recordingHaptic = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                haptics += hapticFeedbackType
            }
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides recordingHaptic) {
                RippoTheme {
                    ImageViewerScreen(
                        mediaList = listOf(sampleImage(1)),
                        hapticFeedbackEnabled = false,
                        imageContent = { media, _, modifier, _, _ ->
                            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(text = media.id)
                            }
                        },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertTrue(haptics.isEmpty())
        composeRule.onNodeWithTag("image_viewer_save_sheet").assertIsDisplayed()
    }

    @Test
    fun gestures_hideTopBarAndDragDismiss_doNotConflictWithLongPressSheet() {
        var dismissed = 0
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                ImageViewerScreen(
                    mediaList = listOf(sampleImage(1)),
                    hideTopBarByDefault = true,
                    clickToReturnEnabled = true,
                    onDismiss = { dismissed++ },
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        // 默认隐藏顶栏时，长按仍可打开保存菜单，且不误触发退出
        composeRule.onNodeWithTag("image_viewer_close_button").assertDoesNotExist()
        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals(0, dismissed)
        composeRule.onNodeWithTag("image_viewer_save_sheet").assertIsDisplayed()

        // 取消菜单后，单击呼出顶/底栏，不误打开菜单
        composeRule.onNodeWithTag("action_sheet_cancel").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_page_0").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(0, dismissed)
        composeRule.onNodeWithTag("image_viewer_close_button").assertIsDisplayed()
        composeRule.onNodeWithTag("image_viewer_save_sheet").assertDoesNotExist()

        // 下拉关闭正常提交退出，不打开菜单
        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(1, dismissed)
        composeRule.onNodeWithTag("image_viewer_save_sheet").assertDoesNotExist()
        assertFalse(dismissed > 1)
    }
}
