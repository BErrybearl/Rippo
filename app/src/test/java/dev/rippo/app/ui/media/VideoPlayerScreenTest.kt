package dev.rippo.app.ui.media

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.Window
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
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
class VideoPlayerScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleMedia() = RippoMedia(
        id = "vid_001",
        type = MediaType.VIDEO,
        thumbnailUrl = "https://example.com/thumb.jpg",
        originalUrl = "https://example.com/video_hd.mp4",
        durationSec = 120
    )

    private fun sampleState(initialSpeed: Float = 1.0f) = VideoPlayerUiState(
        media = sampleMedia(),
        title = "Rippo 测试视频",
        availableQualities = listOf(
            VideoQualitySource(VideoQuality.SD, "https://example.com/video_sd.mp4"),
            VideoQualitySource(VideoQuality.HD, "https://example.com/video_hd.mp4"),
            VideoQualitySource(VideoQuality.FULL_HD, "https://example.com/video_1080p.mp4")
        ),
        selectedQuality = VideoQuality.HD,
        playbackSpeed = initialSpeed,
        isPlaying = true,
        positionMs = 30_000L,
        durationMs = 120_000L,
        brightness = 0.5f,
        volume = 0.5f
    )

    // --------------------------------------------------------- 纯 JVM 手势数学与倍速记忆单测

    @Test
    fun gestureMath_zoneClassification_splitsLeftAndRightHalf() {
        assertEquals(GestureZone.LEFT, VideoGestureMath.resolveVerticalGestureZone(100f, 1000f))
        assertEquals(GestureZone.LEFT, VideoGestureMath.resolveVerticalGestureZone(499.9f, 1000f))
        assertEquals(GestureZone.RIGHT, VideoGestureMath.resolveVerticalGestureZone(500f, 1000f))
        assertEquals(GestureZone.RIGHT, VideoGestureMath.resolveVerticalGestureZone(950f, 1000f))
        assertEquals(GestureZone.LEFT, VideoGestureMath.resolveVerticalGestureZone(10f, 0f))
    }

    @Test
    fun gestureMath_brightnessAndVolume_clampToUnitRange() {
        // 上滑（负 deltaY）提高亮度与音量
        val brighter = VideoGestureMath.computeAdjustedBrightness(0.5f, dragDeltaYPx = -250f, containerHeightPx = 1000f)
        assertEquals(0.8f, brighter, 0.001f)

        // 下滑（正 deltaY）降低并封底 0f
        val darker = VideoGestureMath.computeAdjustedBrightness(0.1f, dragDeltaYPx = 500f, containerHeightPx = 1000f)
        assertEquals(0f, darker, 0.001f)

        // 上滑封顶 1f
        val louder = VideoGestureMath.computeAdjustedVolume(0.85f, dragDeltaYPx = -400f, containerHeightPx = 1000f)
        assertEquals(1f, louder, 0.001f)

        // 零高度安全兜底
        val safeVol = VideoGestureMath.computeAdjustedVolume(0.5f, dragDeltaYPx = 0f, containerHeightPx = 0f)
        assertEquals(0.5f, safeVol, 0.001f)
    }

    @Test
    fun gestureMath_horizontalSeek_computesClampedTargetMs() {
        // 时长 120s，maxSeekSpan = 90s；右滑半屏 -> +45s
        val forward = VideoGestureMath.computeSeekTargetMs(
            startPositionMs = 30_000L,
            durationMs = 120_000L,
            totalDragXPx = 500f,
            containerWidthPx = 1000f
        )
        assertEquals(75_000L, forward)

        // 左滑过界 -> 封底 0ms
        val backwardClamped = VideoGestureMath.computeSeekTargetMs(
            startPositionMs = 10_000L,
            durationMs = 120_000L,
            totalDragXPx = -500f,
            containerWidthPx = 1000f
        )
        assertEquals(0L, backwardClamped)

        // 右滑过界 -> 封顶 durationMs
        val forwardClamped = VideoGestureMath.computeSeekTargetMs(
            startPositionMs = 100_000L,
            durationMs = 120_000L,
            totalDragXPx = 500f,
            containerWidthPx = 1000f
        )
        assertEquals(120_000L, forwardClamped)

        // 未知总时长 -> 返回 0ms
        assertEquals(
            0L,
            VideoGestureMath.computeSeekTargetMs(5_000L, 0L, 200f, 1000f)
        )
    }

    @Test
    fun speedMemoryHelpers_clampAndFormatOptions() {
        assertEquals(0.5f, clampVideoSpeed(0.1f), 0.001f)
        // W5B-1：视频倍速上限放宽至 3.0x，速度档位新增 3.0x。
        assertEquals(3.0f, clampVideoSpeed(3.5f), 0.001f)
        assertEquals("3.0x", formatSpeedLabel(3.0f))
        assertEquals("0.5x", formatSpeedLabel(0.5f))
        assertEquals("0.75x", formatSpeedLabel(0.75f))
        assertEquals("1.0x", formatSpeedLabel(1.0f))
        assertEquals("1.25x", formatSpeedLabel(1.25f))
        assertEquals("1.5x", formatSpeedLabel(1.5f))
        assertEquals("2.0x", formatSpeedLabel(2.0f))
        assertEquals("00:30", formatDurationMs(30_000L))
        assertEquals("1:01:05", formatDurationMs(3_665_000L))
    }

    // --------------------------------------------------------- Robolectric 无头 Compose UI 测试

    @Test
    fun topBar_qualitySpeedMemoryAndDownload_triggerCallbacks() {
        var rememberedSpeed = 1.25f
        var state by mutableStateOf(sampleState(initialSpeed = rememberedSpeed))
        var selectedSource: VideoQualitySource? = null
        var downloadedPair: Pair<String, VideoQuality>? = null
        var backClicked = false

        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(width = 400.dp, height = 720.dp)) {
                    VideoPlayerScreen(
                        state = state,
                        applyPlatformSideEffects = false,
                        videoSurface = { _, mod ->
                            Box(mod.background(Color.DarkGray).testTag("mock_video_surface"))
                        },
                        callbacks = VideoPlayerCallbacks(
                            onBack = { backClicked = true },
                            onQualitySelected = { source ->
                                selectedSource = source
                                state = state.copy(selectedQuality = source.quality)
                            },
                            onSpeedChanged = { speed ->
                                rememberedSpeed = speed
                                state = state.copy(playbackSpeed = speed)
                            },
                            onDownloadClick = { media, quality ->
                                downloadedPair = media.id to quality
                            }
                        )
                    )
                }
            }
        }

        // 1. 验证初始记忆倍速展示为 1.25x 与默认清晰度 HD
        composeRule.onNodeWithTag("video_speed_button").assertTextContains("1.25x")
        composeRule.onNodeWithTag("video_quality_button").assertTextContains("HD")
        composeRule.onNodeWithTag("video_position_text").assertTextContains("00:30")
        composeRule.onNodeWithTag("video_duration_text").assertTextContains("02:00")

        // 2. 切换清晰度到 1080p
        composeRule.onNodeWithTag("video_quality_button").performClick()
        composeRule.onNodeWithTag("video_quality_option_FULL_HD").performClick()
        assertEquals(VideoQuality.FULL_HD, selectedSource?.quality)
        assertEquals("https://example.com/video_1080p.mp4", selectedSource?.url)
        composeRule.onNodeWithTag("video_quality_button").assertTextContains("1080p")

        // 3. 切换倍速到 1.5x 并验证倍速记忆回调
        composeRule.onNodeWithTag("video_speed_button").performClick()
        composeRule.onNodeWithTag("video_speed_option_1.5").performClick()
        assertEquals(1.5f, rememberedSpeed, 0.001f)
        composeRule.onNodeWithTag("video_speed_button").assertTextContains("1.5x")

        // 4. 点击一键下载按钮应带上当前媒体与已选清晰度
        composeRule.onNodeWithTag("video_download_button").performClick()
        assertEquals("vid_001" to VideoQuality.FULL_HD, downloadedPair)

        // 5. 返回按钮触发
        composeRule.onNodeWithTag("video_back_button").performClick()
        assertTrue(backClicked)
    }

    @Test
    fun gestures_leftBrightness_rightVolume_horizontalSeek_andPlayPause() {
        var state by mutableStateOf(sampleState())
        var latestBrightness = state.brightness
        var latestVolume = state.volume
        var latestSeekMs = -1L
        var latestPlaying = state.isPlaying

        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(width = 400.dp, height = 720.dp)) {
                    VideoPlayerScreen(
                        state = state,
                        applyPlatformSideEffects = false,
                        videoSurface = { _, mod ->
                            Box(mod.fillMaxSize().testTag("mock_video_surface"))
                        },
                        callbacks = VideoPlayerCallbacks(
                            onBrightnessChanged = { latestBrightness = it },
                            onVolumeChanged = { latestVolume = it },
                            onSeekTo = {
                                latestSeekMs = it
                                state = state.copy(positionMs = it)
                            },
                            onPlayPauseChange = {
                                latestPlaying = it
                                state = state.copy(isPlaying = it)
                            }
                        )
                    )
                }
            }
        }

        // 1. 左侧上滑 -> 亮度升高（右侧音量不变）
        val volumeInitial = latestVolume
        composeRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            val leftX = width * 0.2f
            swipe(
                start = Offset(leftX, height * 0.7f),
                end = Offset(leftX, height * 0.25f),
                durationMillis = 200
            )
        }
        assertTrue("左侧上滑应提高亮度，当前=$latestBrightness", latestBrightness > 0.5f)
        assertEquals(volumeInitial, latestVolume, 0.001f)

        // 2. 右侧下滑 -> 音量降低（左侧亮度不变）
        val brightnessAfterLeft = latestBrightness
        composeRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            val rightX = width * 0.8f
            swipe(
                start = Offset(rightX, height * 0.25f),
                end = Offset(rightX, height * 0.75f),
                durationMillis = 200
            )
        }
        assertTrue("右侧下滑应降低音量，before=$volumeInitial after=$latestVolume", latestVolume < volumeInitial)
        assertEquals(brightnessAfterLeft, latestBrightness, 0.001f)

        // 3. 横向向右滑动 -> 快进并回调 onSeekTo
        val positionBefore = state.positionMs
        composeRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            swipeRight(
                startX = width * 0.2f,
                endX = width * 0.7f,
                durationMillis = 200
            )
        }
        assertTrue("右滑应快进，before=$positionBefore after=$latestSeekMs", latestSeekMs > positionBefore)

        // 4. 横向向左滑动 -> 快退
        val positionBeforeLeft = latestSeekMs
        composeRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            swipeLeft(
                startX = width * 0.7f,
                endX = width * 0.3f,
                durationMillis = 200
            )
        }
        assertTrue("左滑应快退，before=$positionBeforeLeft after=$latestSeekMs", latestSeekMs < positionBeforeLeft)

        // 5. 底栏播放/暂停按钮与双击手势切换播放状态
        composeRule.onNodeWithTag("video_play_pause_button").assertIsDisplayed().performClick()
        assertFalse(latestPlaying)
        composeRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            doubleClick(center)
        }
        assertTrue(latestPlaying)

        // 6. 校验默认视频倍速选项全集均渲染可用
        composeRule.onNodeWithTag("video_speed_button").performClick()
        VIDEO_SPEED_OPTIONS.forEach { option ->
            composeRule.onNodeWithTag("video_speed_option_$option").assertIsDisplayed()
        }
    }

    @Test
    fun uiState_activeStreamUrl_resolvesSelectedQualityAndFallback() {
        val media = sampleMedia()
        val state = VideoPlayerUiState(
            media = media,
            availableQualities = listOf(
                VideoQualitySource(VideoQuality.SD, "https://example.com/sd.mp4"),
                VideoQualitySource(VideoQuality.FULL_HD, "https://example.com/1080p.mp4")
            ),
            selectedQuality = VideoQuality.FULL_HD,
            seekPreviewMs = 45_000L,
            positionMs = 10_000L
        )
        assertEquals("https://example.com/1080p.mp4", state.activeStreamUrl)
        assertEquals(45_000L, state.effectivePositionMs)

        val fallbackState = state.copy(selectedQuality = VideoQuality.HD, seekPreviewMs = null)
        assertEquals(media.originalUrl, fallbackState.activeStreamUrl)
        assertEquals(10_000L, fallbackState.effectivePositionMs)
    }

    @Test
    fun initialEntry_doesNotMutateSystemBrightnessOrVolume_untilGesture_andRestoresBrightnessOnDispose() {
        var showPlayer by mutableStateOf(false)
        var capturedWindow: Window? = null
        var capturedContext: Context? = null

        composeRule.setContent {
            val ctx = LocalContext.current
            capturedContext = ctx
            capturedWindow = (ctx as? Activity)?.window
            MaterialTheme {
                if (showPlayer) {
                    Box(modifier = Modifier.size(width = 400.dp, height = 720.dp)) {
                        VideoPlayerScreen(
                            state = VideoPlayerUiState(media = sampleMedia()),
                            applyPlatformSideEffects = true,
                            videoSurface = { _, mod ->
                                Box(mod.fillMaxSize().testTag("mock_video_surface"))
                            }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val window = requireNotNull(capturedWindow)
        val audioManager = requireNotNull(capturedContext)
            .getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val initialVol = (maxVol / 5).coerceAtLeast(1).coerceAtMost(maxVol)
        val initialBrightness = 0.25f

        composeRule.runOnUiThread {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, initialVol, 0)
            val params = window.attributes
            params.screenBrightness = initialBrightness
            window.attributes = params
        }

        // 进入视频页后，系统亮度与媒体音量均不应被 0.5 / 0.7 默认值覆盖
        showPlayer = true
        composeRule.waitForIdle()
        assertEquals(initialBrightness, window.attributes.screenBrightness, 0.001f)
        assertEquals(initialVol, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))

        // 左侧上滑手势应调节窗口亮度，但仍不改动系统音量
        composeRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            val leftX = width * 0.2f
            swipe(
                start = Offset(leftX, height * 0.7f),
                end = Offset(leftX, height * 0.25f),
                durationMillis = 200
            )
        }
        composeRule.waitForIdle()
        assertTrue(
            "左侧上滑应提高窗口亮度，当前=${window.attributes.screenBrightness}",
            window.attributes.screenBrightness > initialBrightness
        )
        assertEquals(initialVol, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))

        // 右侧上滑手势应从真实系统音量起步并调高媒体音量
        composeRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            val rightX = width * 0.8f
            swipe(
                start = Offset(rightX, height * 0.8f),
                end = Offset(rightX, height * 0.15f),
                durationMillis = 200
            )
        }
        composeRule.waitForIdle()
        assertTrue(
            "右侧上滑应提高媒体音量，before=$initialVol after=${audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)}",
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) > initialVol
        )

        // 退出视频页销毁时应恢复原始窗口亮度
        showPlayer = false
        composeRule.waitForIdle()
        assertEquals(initialBrightness, window.attributes.screenBrightness, 0.001f)
    }

    @Test
    fun switchingMediaId_resetsPositionQualityAndPlayingState() {
        val media1 = sampleMedia()
        val media2 = RippoMedia(
            id = "vid_002",
            type = MediaType.VIDEO,
            thumbnailUrl = "https://example.com/thumb2.jpg",
            originalUrl = "https://example.com/video_2_hd.mp4",
            durationSec = 90
        )
        var state by mutableStateOf(
            sampleState().copy(
                media = media1,
                positionMs = 30_000L,
                durationMs = 120_000L,
                selectedQuality = VideoQuality.HD,
                isPlaying = true
            )
        )

        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(width = 400.dp, height = 720.dp)) {
                    VideoPlayerScreen(
                        state = state,
                        applyPlatformSideEffects = false,
                        videoSurface = { uiState, mod ->
                            Box(
                                mod
                                    .fillMaxSize()
                                    .testTag(
                                        "mock_surface_${uiState.media.id}_pos_${uiState.positionMs}_playing_${uiState.isPlaying}"
                                    )
                            )
                        }
                    )
                }
            }
        }

        // 在第一条视频上切换清晰度为 1080p 并暂停播放
        composeRule.onNodeWithTag("video_quality_button").performClick()
        composeRule.onNodeWithTag("video_quality_option_FULL_HD").performClick()
        composeRule.onNodeWithTag("video_quality_button").assertTextContains("1080p")
        composeRule.onNodeWithTag("video_play_pause_button").performClick()
        composeRule.onNodeWithTag("video_position_text").assertTextContains("00:30")

        // 切换至新视频 media.id = "vid_002"
        composeRule.runOnUiThread {
            state = VideoPlayerUiState(
                media = media2,
                title = "第二个测试视频",
                selectedQuality = VideoQuality.HD,
                isPlaying = true,
                positionMs = 0L,
                durationMs = 90_000L
            )
        }
        composeRule.waitForIdle()

        // 验证进度归零、清晰度重置回 HD、播放状态恢复为 true
        composeRule.onNodeWithTag("video_position_text").assertTextContains("00:00")
        composeRule.onNodeWithTag("video_quality_button").assertTextContains("HD")
        composeRule.onNodeWithTag("mock_surface_vid_002_pos_0_playing_true").assertIsDisplayed()
    }

    @Test
    fun mediaRequestProperties_cdnGetsRefererAndUserAgent_otherHostsGetNone() {
        val cdnProps = mediaRequestPropertiesFor("https://wx1.sinaimg.cn/videos/abc.mp4")
        assertEquals("https://weibo.com/", cdnProps["Referer"])
        assertTrue(cdnProps["User-Agent"]?.contains("Mozilla") == true)
        assertFalse(cdnProps.containsKey("Cookie"))

        assertTrue(mediaRequestPropertiesFor("https://example.com/video.mp4").isEmpty())
        assertTrue(mediaRequestPropertiesFor("").isEmpty())
    }

    @Test
    fun defaultQualitySourcesAndActiveStreamUrl_upgradeCdnHttpToHttps() {
        val media = RippoMedia(
            id = "vid_cdn_http",
            type = MediaType.VIDEO,
            thumbnailUrl = "http://wx1.sinaimg.cn/thumb/clip.mp4",
            originalUrl = "http://wx1.sinaimg.cn/large/clip.mp4",
            liveVideoUrl = "http://img.weibocdn.com/live/clip.mp4"
        )

        val sources = defaultVideoQualitySources(media)
        assertEquals("https://wx1.sinaimg.cn/thumb/clip.mp4", sources[0].url)
        assertEquals("https://wx1.sinaimg.cn/large/clip.mp4", sources[1].url)
        assertEquals("https://wx1.sinaimg.cn/large/clip.mp4", sources[2].url)

        // 默认选中 HD：激活流应为原图 mp4 的 https 版
        val state = VideoPlayerUiState(media = media)
        assertEquals("https://wx1.sinaimg.cn/large/clip.mp4", state.activeStreamUrl)
    }

    @Test
    fun defaultVideoQualitySources_usePerQualityStreamFields() {
        val media = RippoMedia(
            id = "vid_multi",
            type = MediaType.VIDEO,
            thumbnailUrl = "https://example.com/multi_thumb.jpg",
            originalUrl = "https://example.com/multi_orig.mp4",
            sdStreamUrl = "https://example.com/multi_sd.mp4",
            hdStreamUrl = "https://example.com/multi_hd.mp4",
            fullHdStreamUrl = "https://example.com/multi_1080p.mp4",
        )
        val sources = defaultVideoQualitySources(media)

        assertEquals(
            listOf(VideoQuality.SD, VideoQuality.HD, VideoQuality.FULL_HD),
            sources.map { it.quality }
        )
        assertEquals("https://example.com/multi_sd.mp4", sources[0].url)
        assertEquals("https://example.com/multi_hd.mp4", sources[1].url)
        assertEquals("https://example.com/multi_1080p.mp4", sources[2].url)
        assertTrue(hasDistinctQualityStreams(sources))
        // 默认选中 HD → activeStreamUrl 用 hdStreamUrl 而非 originalUrl。
        assertEquals("https://example.com/multi_hd.mp4", VideoPlayerUiState(media = media).activeStreamUrl)
    }

    @Test
    fun defaultVideoQualitySources_fallBackToOriginalWhenStreamFieldMissing() {
        val media = RippoMedia(
            id = "vid_partial",
            type = MediaType.VIDEO,
            thumbnailUrl = "https://example.com/partial_thumb.jpg",
            originalUrl = "https://example.com/partial_orig.mp4",
            hdStreamUrl = "https://example.com/partial_hd.mp4",
        )
        val sources = defaultVideoQualitySources(media)

        assertEquals("https://example.com/partial_orig.mp4", sources[0].url) // SD 回退主地址
        assertEquals("https://example.com/partial_hd.mp4", sources[1].url)
        assertEquals("https://example.com/partial_hd.mp4", sources[2].url) // 1080p 回退 HD
        assertTrue(hasDistinctQualityStreams(sources))
    }

    @Test
    fun hasDistinctQualityStreams_isFalseForSameOrBlankUrls() {
        assertFalse(
            hasDistinctQualityStreams(
                listOf(
                    VideoQualitySource(VideoQuality.SD, "https://example.com/same.mp4"),
                    VideoQualitySource(VideoQuality.HD, "https://example.com/same.mp4"),
                    VideoQualitySource(VideoQuality.FULL_HD, "https://example.com/same.mp4"),
                )
            )
        )
        assertFalse(hasDistinctQualityStreams(emptyList()))
        assertFalse(
            hasDistinctQualityStreams(
                listOf(VideoQualitySource(VideoQuality.SD, ""), VideoQualitySource(VideoQuality.HD, ""))
            )
        )
        assertTrue(
            hasDistinctQualityStreams(
                listOf(
                    VideoQualitySource(VideoQuality.SD, "https://example.com/a.mp4"),
                    VideoQualitySource(VideoQuality.HD, "https://example.com/b.mp4"),
                )
            )
        )
    }

    @Test
    fun qualityMenu_showsSingleStreamHintOnlyWhenQualitySourcesShareOneUrl() {
        val media = RippoMedia(
            id = "vid_single",
            type = MediaType.VIDEO,
            thumbnailUrl = "https://example.com/single_thumb.jpg",
            originalUrl = "https://example.com/single.mp4",
        )
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(width = 400.dp, height = 720.dp)) {
                    VideoPlayerScreen(
                        state = VideoPlayerUiState(media = media),
                        applyPlatformSideEffects = false,
                        videoSurface = { _, mod -> Box(mod.fillMaxSize().testTag("mock_video_surface")) },
                    )
                }
            }
        }
        composeRule.onNodeWithTag("video_quality_button").performClick()
        composeRule.onNodeWithTag("video_quality_single_stream_hint").assertIsDisplayed()
        composeRule.onNodeWithText("当前仅单一码流，切换不改变画质").assertIsDisplayed()
    }

    @Test
    fun qualityMenu_hidesSingleStreamHintWhenQualityStreamsAreDistinct() {
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(width = 400.dp, height = 720.dp)) {
                    VideoPlayerScreen(
                        state = sampleState(),
                        applyPlatformSideEffects = false,
                        videoSurface = { _, mod -> Box(mod.fillMaxSize().testTag("mock_video_surface")) },
                    )
                }
            }
        }
        composeRule.onNodeWithTag("video_quality_button").performClick()
        composeRule.onNodeWithTag("video_quality_single_stream_hint").assertDoesNotExist()
    }

    @Test
    fun lifecycleOnPause_pausesPlayback() {
        val lifecycleOwner = object : LifecycleOwner {
            private val registry = LifecycleRegistry(this)
            override val lifecycle: Lifecycle get() = registry
            fun moveTo(event: Lifecycle.Event) {
                registry.handleLifecycleEvent(event)
            }
        }
        composeRule.runOnUiThread {
            lifecycleOwner.moveTo(Lifecycle.Event.ON_RESUME)
        }

        var latestPlaying: Boolean? = null
        val state = sampleState().copy(isPlaying = true)

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                MaterialTheme {
                    Box(modifier = Modifier.size(width = 400.dp, height = 720.dp)) {
                        VideoPlayerScreen(
                            state = state,
                            applyPlatformSideEffects = false,
                            videoSurface = { uiState, mod ->
                                Box(
                                    mod
                                        .fillMaxSize()
                                        .testTag("mock_surface_playing_${uiState.isPlaying}")
                                )
                            },
                            callbacks = VideoPlayerCallbacks(
                                onPlayPauseChange = { latestPlaying = it }
                            )
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithTag("mock_surface_playing_true").assertIsDisplayed()

        composeRule.runOnUiThread {
            lifecycleOwner.moveTo(Lifecycle.Event.ON_PAUSE)
        }
        composeRule.waitForIdle()

        assertEquals(false, latestPlaying)
        composeRule.onNodeWithTag("mock_surface_playing_false").assertIsDisplayed()
    }
}
