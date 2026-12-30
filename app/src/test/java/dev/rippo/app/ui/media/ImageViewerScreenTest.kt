package dev.rippo.app.ui.media

import android.app.Application
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.useExistingImageAsPlaceholder
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import coil3.request.crossfadeMillis
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.media.DownloadProgress
import dev.rippo.app.media.DownloadStatus
import dev.rippo.app.media.MediaByteFetcher
import dev.rippo.app.media.MediaDownloadManager
import dev.rippo.app.media.MediaSaveRequest
import dev.rippo.app.media.MediaSaveSink
import dev.rippo.app.media.MediaStoreDownloadSink
import dev.rippo.app.media.SavedMediaResult
import dev.rippo.app.media.WeiboMediaHeaders
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImageViewerScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun downloadSingle_fetchesUnwatermarkedOriginal_andEmitsRunningThenCompleted() = runTest {
        val fetchedUrls = mutableListOf<String>()
        val savedRequests = mutableListOf<MediaSaveRequest>()
        val fetcher = MediaByteFetcher { url ->
            fetchedUrls += url
            "original-jpeg-bytes".toByteArray()
        }
        val sink = MediaSaveSink { request ->
            savedRequests += request
            SavedMediaResult(
                mediaId = request.mediaId,
                locationUri = "content://media/external_primary/images/media/101",
                fileName = request.fileName,
                mimeType = request.mimeType,
                byteCount = request.bytes.size.toLong(),
            )
        }
        val manager = MediaDownloadManager(fetcher = fetcher, sink = sink)
        val media = RippoMedia(
            id = "img-01",
            type = MediaType.IMAGE,
            thumbnailUrl = "https://example.invalid/thumb/img01.jpg",
            originalUrl = "https://example.invalid/large/img01.jpg",
            width = 1080,
            height = 1440,
        )

        val emissions = manager.downloadSingle(media, preferUnwatermarked = true).toList()

        assertEquals(listOf("https://example.invalid/large/img01.jpg"), fetchedUrls)
        assertEquals(2, emissions.size)
        assertEquals(DownloadStatus.RUNNING, emissions[0].status)
        assertEquals(0, emissions[0].processedCount)
        assertEquals(DownloadStatus.COMPLETED, emissions[1].status)
        assertEquals(1, emissions[1].completedCount)
        assertEquals(0, emissions[1].failedCount)
        assertEquals(1f, emissions[1].fraction, 0.001f)
        assertEquals("image/jpeg", savedRequests.single().mimeType)
        assertEquals("rippo_img-01.jpg", savedRequests.single().fileName)
    }

    @Test
    fun downloadSingle_livePhoto_fetchesStillAndVideo_andMuxesMotionPhoto() = runTest {
        val fetchedUrls = mutableListOf<String>()
        val savedRequests = mutableListOf<MediaSaveRequest>()
        var muxInvoked = false
        val fetcher = MediaByteFetcher { url ->
            fetchedUrls += url
            if (url.endsWith(".mp4")) "mp4-stream".toByteArray() else "jpeg-still".toByteArray()
        }
        val sink = MediaSaveSink { request ->
            savedRequests += request
            SavedMediaResult(
                mediaId = request.mediaId,
                locationUri = "content://media/external_primary/images/media/202",
                fileName = request.fileName,
                mimeType = request.mimeType,
                byteCount = request.bytes.size.toLong(),
            )
        }
        val manager = MediaDownloadManager(
            fetcher = fetcher,
            sink = sink,
            motionPhotoMuxer = { still, video ->
                muxInvoked = true
                still + "|".toByteArray() + video
            },
        )
        val livePhoto = RippoMedia(
            id = "live-01",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://example.invalid/thumb/live01.jpg",
            originalUrl = "https://example.invalid/large/live01.jpg",
            liveVideoUrl = "https://example.invalid/video/live01.mp4",
        )

        val emissions = manager.downloadSingle(livePhoto, saveMotionPhoto = true).toList()

        assertTrue(muxInvoked)
        assertEquals(
            listOf(
                "https://example.invalid/large/live01.jpg",
                "https://example.invalid/video/live01.mp4",
            ),
            fetchedUrls,
        )
        assertEquals(DownloadStatus.COMPLETED, emissions.last().status)
        val saved = savedRequests.single()
        assertEquals("MVIMG_live-01.jpg", saved.fileName)
        assertEquals("jpeg-still|mp4-stream", saved.bytes.decodeToString())
    }

    @Test
    fun downloadBatch_nineGrid_reportsIncrementalProgress_andIsolatesFailure() = runTest {
        val savedRequests = mutableListOf<MediaSaveRequest>()
        val fetcher = MediaByteFetcher { url ->
            if (url.contains("fail-item")) {
                throw IOException("simulated timeout")
            }
            "bytes:$url".toByteArray()
        }
        val sink = MediaSaveSink { request ->
            savedRequests += request
            SavedMediaResult(
                mediaId = request.mediaId,
                locationUri = "content://media/external_primary/images/media/${request.mediaId}",
                fileName = request.fileName,
                mimeType = request.mimeType,
                byteCount = request.bytes.size.toLong(),
            )
        }
        val manager = MediaDownloadManager(
            fetcher = fetcher,
            sink = sink,
            motionPhotoMuxer = { still, video -> still + video },
        )
        val nineGrid = (1..9).map { idx ->
            val type = when (idx) {
                2 -> MediaType.GIF
                3 -> MediaType.LIVE_PHOTO
                9 -> MediaType.VIDEO
                else -> MediaType.IMAGE
            }
            val id = if (idx == 5) "fail-item" else "grid-$idx"
            val ext = when (type) {
                MediaType.GIF -> "gif"
                MediaType.VIDEO -> "mp4"
                else -> "jpg"
            }
            RippoMedia(
                id = id,
                type = type,
                thumbnailUrl = "https://example.invalid/thumb/$id.$ext",
                originalUrl = "https://example.invalid/orig/$id.$ext",
                liveVideoUrl = if (type == MediaType.LIVE_PHOTO) "https://example.invalid/live/$id.mp4" else null,
            )
        }

        val emissions: List<DownloadProgress> = manager.downloadBatch(nineGrid).toList()

        assertEquals(10, emissions.size)
        assertEquals(DownloadStatus.RUNNING, emissions.first().status)
        assertEquals(9, emissions.first().totalCount)
        assertEquals(0, emissions.first().processedCount)

        for (step in 1..8) {
            assertEquals(DownloadStatus.RUNNING, emissions[step].status)
            assertEquals(step, emissions[step].processedCount)
        }

        val finalState = emissions.last()
        assertEquals(DownloadStatus.PARTIAL_FAILURE, finalState.status)
        assertEquals(8, finalState.completedCount)
        assertEquals(1, finalState.failedCount)
        assertEquals(9, finalState.results.size)
        assertEquals(8, savedRequests.size)
        assertFalse(finalState.results[4].success)
        assertEquals(1f, finalState.fraction, 0.001f)
    }

    @Test
    fun mediaStoreDownloadSink_writesBytesToMediaStoreOnSdk35() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val backingDir = tempFolder.newFolder("mediastore_fake")
        val provider = FakeMediaStoreProvider(backingDir)
        val providerInfo = ProviderInfo().apply {
            authority = MediaStore.AUTHORITY
        }
        provider.attachInfo(app, providerInfo)
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)

        val sink = MediaStoreDownloadSink(app, relativeSubDir = "RippoTest")
        val payload = "robolectric-image-bytes".toByteArray()

        val saved = sink.save(
            MediaSaveRequest(
                mediaId = "ms-1",
                fileName = "rippo_ms-1.jpg",
                mimeType = "image/jpeg",
                mediaType = MediaType.IMAGE,
                bytes = payload,
            ),
        )

        assertTrue(saved.locationUri.startsWith("content://media/"))
        assertEquals(payload.size.toLong(), saved.byteCount)
        val writtenFiles = backingDir.listFiles().orEmpty()
        assertEquals(1, writtenFiles.size)
        assertTrue(writtenFiles.single().readBytes().contentEquals(payload))
    }

    @Test
    fun viewer_nineGrid_displaysPageIndicator_andUpdatesOnSwipe() {
        val nineImages = (1..9).map { idx ->
            RippoMedia(
                id = "m-$idx",
                type = MediaType.IMAGE,
                thumbnailUrl = "https://example.invalid/t/$idx.jpg",
                originalUrl = "https://example.invalid/o/$idx.jpg",
                width = 1080,
                height = 1440,
            )
        }

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = nineImages,
                    initialIndex = 1,
                    imageContent = { media, _, modifier, _, _ ->
                        TestPlaceholderImage(media = media, modifier = modifier)
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_root").assertIsDisplayed()
        composeRule.onNodeWithTag("image_viewer_page_indicator").assertTextEquals("2/9")
        composeRule.onNodeWithTag("image_viewer_save_single").assertIsDisplayed()
        composeRule.onNodeWithTag("image_viewer_save_all").assertIsDisplayed()

        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_page_indicator").assertTextEquals("3/9")
    }

    @Test
    fun viewer_tallImage_showsBadge_andRespectsAspectThreshold() {
        val tall = RippoMedia(
            id = "tall-1",
            type = MediaType.IMAGE,
            thumbnailUrl = "https://example.invalid/t/tall.jpg",
            originalUrl = "https://example.invalid/o/tall.jpg",
            width = 1080,
            height = 4800,
        )
        val normal = tall.copy(id = "normal-1", width = 1080, height = 1440)
        assertTrue(isTallImage(tall))
        assertFalse(isTallImage(normal))

        var capturedScale: ContentScale? = null
        var capturedAlignment: Alignment? = null

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = listOf(tall),
                    imageContent = { media, _, modifier, scale, alignment ->
                        capturedScale = scale
                        capturedAlignment = alignment
                        TestPlaceholderImage(media = media, modifier = modifier)
                    },
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_tall_badge").assertIsDisplayed()
        assertEquals(ContentScale.FillWidth, capturedScale)
        assertEquals(Alignment.TopCenter, capturedAlignment)
    }

    @Test
    fun viewer_livePhotoBadge_togglesPlaybackState() {
        val live = RippoMedia(
            id = "live-ui-1",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://example.invalid/t/live.jpg",
            originalUrl = "https://example.invalid/o/live.jpg",
            liveVideoUrl = "https://example.invalid/v/live.mp4",
        )
        val toggleEvents = mutableListOf<Boolean>()

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = listOf(live),
                    autoPlayLivePhoto = false,
                    onToggleLivePhoto = { _, playing -> toggleEvents += playing },
                    imageContent = { media, _, modifier, _, _ ->
                        TestPlaceholderImage(media = media, modifier = modifier)
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_live_badge").assertIsDisplayed()
        composeRule.onNodeWithText("实况").assertIsDisplayed()

        composeRule.onNodeWithTag("image_viewer_live_badge").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("实况播放中").assertIsDisplayed()
        assertEquals(listOf(true), toggleEvents)
    }

    @Test
    fun viewer_saveOriginalAndBatchSaveAll_triggerDownloaderWithProgressBanner() {
        val savedIds = mutableListOf<String>()
        val manager = MediaDownloadManager(
            fetcher = MediaByteFetcher { url -> "img:$url".toByteArray() },
            sink = MediaSaveSink { request ->
                savedIds += request.mediaId
                SavedMediaResult(
                    mediaId = request.mediaId,
                    locationUri = "content://media/external_primary/images/media/${request.mediaId}",
                    fileName = request.fileName,
                    mimeType = request.mimeType,
                    byteCount = request.bytes.size.toLong(),
                )
            },
        )
        val post = RippoPost(
            id = "post-1",
            author = RippoUser(id = "u1", screenName = "测试用户"),
            text = "九宫格测试",
            createdAt = "刚刚",
            media = listOf(
                RippoMedia("p1", MediaType.IMAGE, "https://example.invalid/t/1.jpg", "https://example.invalid/o/1.jpg"),
                RippoMedia("p2", MediaType.IMAGE, "https://example.invalid/t/2.jpg", "https://example.invalid/o/2.jpg"),
                RippoMedia("p3", MediaType.GIF, "https://example.invalid/t/3.gif", "https://example.invalid/o/3.gif"),
            ),
        )

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = post.viewerMedia(),
                    source = ImageViewerSource.FEED,
                    downloadManager = manager,
                    imageContent = { media, _, modifier, _, _ ->
                        TestPlaceholderImage(media = media, modifier = modifier)
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_save_single").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) { savedIds.size == 1 }
        assertEquals(listOf("p1"), savedIds)

        composeRule.onNodeWithTag("image_viewer_save_all").performClick()
        composeRule.waitUntil(timeoutMillis = 3_000) { savedIds.size == 4 }
        assertEquals(listOf("p1", "p1", "p2", "p3"), savedIds)
        composeRule.onNodeWithTag("image_viewer_download_progress").assertIsDisplayed()
    }

    @Test
    fun viewer_reusableForCommentSingleImage_hidesBatchSave_andSupportsDismiss() {
        val comment = RippoComment(
            id = "c1",
            author = RippoUser(id = "u2", screenName = "评论用户"),
            text = "附图一条",
            createdAt = "1分钟前",
            image = RippoMedia(
                id = "c-img-1",
                type = MediaType.IMAGE,
                thumbnailUrl = "https://example.invalid/t/c1.jpg",
                originalUrl = "https://example.invalid/o/c1.jpg",
            ),
        )
        var dismissedCount = 0

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = comment.viewerMedia(),
                    source = ImageViewerSource.COMMENT,
                    onDismiss = { dismissedCount++ },
                    imageContent = { media, _, modifier, _, _ ->
                        TestPlaceholderImage(media = media, modifier = modifier)
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_page_indicator").assertTextEquals("1/1")
        composeRule.onNodeWithText("评论图片").assertIsDisplayed()
        composeRule.onNodeWithTag("image_viewer_save_single").assertIsDisplayed()
        composeRule.onNodeWithTag("image_viewer_save_all").assertDoesNotExist()

        // V5.2：下拉超过 80.dp 提交阈值 → 走提交淡出并单次回调 onDismiss，且保持退出终态不闪回。
        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(1, dismissedCount)
        composeRule.onNodeWithTag("image_viewer_close_button").assertDoesNotExist()
    }

    @Test
    fun viewer_closeButton_callsOnDismiss() {
        val media = RippoMedia(
            id = "close-btn",
            type = MediaType.IMAGE,
            thumbnailUrl = "https://example.invalid/t/close.jpg",
            originalUrl = "https://example.invalid/o/close.jpg",
        )
        var dismissedCount = 0
        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = listOf(media),
                    onDismiss = { dismissedCount++ },
                    imageContent = { m, _, modifier, _, _ ->
                        TestPlaceholderImage(media = m, modifier = modifier)
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_close_button").assertIsDisplayed()
        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, dismissedCount)
    }

    @Test
    fun viewer_dismissAndZoomMathHelpers_behaveWithinExpectedBounds() {
        assertEquals(1f, computeDismissScale(0f, 300f), 0.001f)
        assertTrue(computeDismissScale(300f, 300f) < 1f)
        assertTrue(computeDismissBackdropAlpha(300f, 300f) < 1f)
        assertFalse(shouldDismissOnDragRelease(120f, 300f))
        assertTrue(shouldDismissOnDragRelease(320f, 300f))

        assertEquals(
            Offset.Zero,
            clampZoomOffset(Offset(100f, 100f), scale = 1f, containerSize = IntSize(1080, 1920)),
        )
        val clamped = clampZoomOffset(
            offset = Offset(5000f, -5000f),
            scale = 2f,
            containerSize = IntSize(1000, 2000),
        )
        assertEquals(500f, clamped.x, 0.01f)
        assertEquals(-1000f, clamped.y, 0.01f)
    }

    @Test
    fun viewer_switchingToShorterMediaList_resetsSafelyWithoutCrashing() {
        val fiveImages = (1..5).map { idx ->
            RippoMedia(
                id = "shrink-$idx",
                type = MediaType.IMAGE,
                thumbnailUrl = "https://example.invalid/t/s$idx.jpg",
                originalUrl = "https://example.invalid/o/s$idx.jpg",
                width = 1080,
                height = 1440,
            )
        }
        val shorterTwoImages = fiveImages.take(2)
        val singleReplacement = listOf(
            RippoMedia(
                id = "other-single",
                type = MediaType.IMAGE,
                thumbnailUrl = "https://example.invalid/t/other.jpg",
                originalUrl = "https://example.invalid/o/other.jpg",
                width = 1080,
                height = 1440,
            ),
        )

        var activeList by mutableStateOf(fiveImages)
        var activeInitialIndex by mutableIntStateOf(3)

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = activeList,
                    initialIndex = activeInitialIndex,
                    imageContent = { media, _, modifier, _, _ ->
                        TestPlaceholderImage(media = media, modifier = modifier)
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_page_indicator").assertTextEquals("4/5")
        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_page_indicator").assertTextEquals("5/5")

        // Switch to a shorter list while initialIndex still exceeds new lastIndex
        composeRule.runOnIdle {
            activeList = shorterTwoImages
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_page_indicator").assertTextEquals("2/2")

        // Switch to an unrelated single-item list with initialIndex = 0
        composeRule.runOnIdle {
            activeInitialIndex = 0
            activeList = singleReplacement
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_page_indicator").assertTextEquals("1/1")
        composeRule.onNodeWithText("other-single").assertIsDisplayed()
    }

    @Composable
    private fun TestPlaceholderImage(media: RippoMedia, modifier: Modifier) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text = media.id)
        }
    }

    @Test
    fun livePhoto_pureRules_badgeStreamHeadersAndFailureReducer() {
        val typedOnlyNoVideo = RippoMedia(
            id = "no-video",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://example.invalid/t.jpg",
            originalUrl = "https://example.invalid/o.jpg",
            liveVideoUrl = null,
        )
        assertFalse(hasLivePhotoBadge(typedOnlyNoVideo))
        assertFalse(defaultLivePhotoPlaying(typedOnlyNoVideo, autoPlayLivePhoto = true))

        val imageWithLiveUrl = typedOnlyNoVideo.copy(
            id = "with-video",
            type = MediaType.IMAGE,
            liveVideoUrl = "http://wx1.sinaimg.cn/live/motion.mp4",
        )
        assertTrue(hasLivePhotoBadge(imageWithLiveUrl))
        assertTrue(defaultLivePhotoPlaying(imageWithLiveUrl, autoPlayLivePhoto = true))
        assertFalse(defaultLivePhotoPlaying(imageWithLiveUrl, autoPlayLivePhoto = false))

        val upgraded = WeiboMediaHeaders.upgradeToHttps(imageWithLiveUrl.liveVideoUrl!!)
        assertEquals("https://wx1.sinaimg.cn/live/motion.mp4", upgraded)
        val headers = mediaRequestPropertiesFor(upgraded)
        assertEquals("https://weibo.com/", headers["Referer"])
        assertFalse(headers.keys.any { it.equals("Cookie", ignoreCase = true) })
        assertFalse(headers.keys.any { it.equals("X-XSRF-TOKEN", ignoreCase = true) })

        assertTrue(
            isLivePhotoPlayingForPage(
                media = imageWithLiveUrl,
                isCurrentPage = true,
                overridePlaying = null,
                failed = false,
                autoPlayLivePhoto = true,
            )
        )
        assertFalse(
            isLivePhotoPlayingForPage(
                media = imageWithLiveUrl,
                isCurrentPage = false,
                overridePlaying = null,
                failed = false,
                autoPlayLivePhoto = true,
            )
        )

        var state = LivePhotoItemPlaybackState(overridePlaying = true, failed = false)
        state = reduceLivePhotoItemState(state, LivePhotoPlaybackAction.PlaybackFailed)
        assertEquals(LivePhotoItemPlaybackState(overridePlaying = false, failed = true), state)
        assertEquals("实况重试", livePhotoBadgeLabel(isPlaying = false, failed = state.failed))
        state = reduceLivePhotoItemState(state, LivePhotoPlaybackAction.Toggle(currentlyPlaying = false))
        assertEquals(LivePhotoItemPlaybackState(overridePlaying = true, failed = false), state)
    }

    @Test
    fun viewer_liveBadgeOnlyShownWhenLiveVideoUrlNonBlank() {
        val noUrl = RippoMedia(
            id = "no-url-live",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://example.invalid/t0.jpg",
            originalUrl = "https://example.invalid/o0.jpg",
            liveVideoUrl = null,
        )
        val withUrl = RippoMedia(
            id = "with-url-image",
            type = MediaType.IMAGE,
            thumbnailUrl = "https://example.invalid/t1.jpg",
            originalUrl = "https://example.invalid/o1.jpg",
            liveVideoUrl = "https://example.invalid/v1.mp4",
        )
        var current by mutableStateOf(listOf(noUrl))

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = current,
                    autoPlayLivePhoto = false,
                    imageContent = { media, _, modifier, _, _ ->
                        TestPlaceholderImage(media = media, modifier = modifier)
                    },
                )
            }
        }
        composeRule.onNodeWithTag("image_viewer_live_badge").assertDoesNotExist()

        composeRule.runOnIdle { current = listOf(withUrl) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_live_badge").assertIsDisplayed()
        composeRule.onNodeWithText("实况").assertIsDisplayed()
    }

    @Test
    fun viewer_livePhoto_clickAndLongPressToggleOverlayAndReleasePlayer() {
        val live = RippoMedia(
            id = "live-toggle",
            type = MediaType.IMAGE,
            thumbnailUrl = "https://example.invalid/t.jpg",
            originalUrl = "https://example.invalid/o.jpg",
            liveVideoUrl = "http://wx1.sinaimg.cn/live/motion.mp4",
        )
        val events = mutableListOf<Boolean>()
        val streams = mutableListOf<String>()
        var disposeCount = 0

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = listOf(live),
                    autoPlayLivePhoto = false,
                    onToggleLivePhoto = { _, playing -> events += playing },
                    liveVideoContent = { streamUrl, _, _, modifier ->
                        streams += streamUrl
                        DisposableEffect(Unit) {
                            onDispose { disposeCount++ }
                        }
                        Box(modifier = modifier.size(48.dp).testTag("test_live_overlay"))
                    },
                )
            }
        }

        composeRule.onNodeWithTag("test_live_overlay").assertDoesNotExist()
        composeRule.onNodeWithTag("image_viewer_live_badge").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_live_overlay").assertIsDisplayed()
        assertEquals("https://wx1.sinaimg.cn/live/motion.mp4", streams.last())
        assertEquals(listOf(true), events)

        // 停止后覆盖层离开组合，DisposableEffect onDispose 触发播放器释放逻辑
        composeRule.onNodeWithTag("image_viewer_live_badge").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_live_overlay").assertDoesNotExist()
        assertEquals(listOf(true, false), events)
        assertTrue(disposeCount >= 1)

        // 长按图片打开保存/操作菜单，点「播放实况 / 暂停实况」可播放 / 停止
        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_sheet_toggle_live").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_live_overlay").assertIsDisplayed()
        assertEquals(listOf(true, false, true), events)

        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_sheet_toggle_live").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_live_overlay").assertDoesNotExist()
        assertEquals(listOf(true, false, true, false), events)
    }

    @Test
    fun viewer_livePhoto_autoPlayAndPageSwitchReleasesPreviousOverlay() {
        val twoLive = listOf(
            RippoMedia(
                id = "p0",
                type = MediaType.LIVE_PHOTO,
                thumbnailUrl = "https://example.invalid/t0.jpg",
                originalUrl = "https://example.invalid/o0.jpg",
                liveVideoUrl = "https://example.invalid/v0.mp4",
            ),
            RippoMedia(
                id = "p1",
                type = MediaType.LIVE_PHOTO,
                thumbnailUrl = "https://example.invalid/t1.jpg",
                originalUrl = "https://example.invalid/o1.jpg",
                liveVideoUrl = "https://example.invalid/v1.mp4",
            ),
        )
        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = twoLive,
                    autoPlayLivePhoto = true,
                    liveVideoContent = { streamUrl, _, _, modifier ->
                        val key = if (streamUrl.endsWith("v0.mp4")) "overlay_v0" else "overlay_v1"
                        Box(modifier = modifier.testTag(key))
                    },
                )
            }
        }

        composeRule.onNodeWithTag("overlay_v0").assertExists()
        composeRule.onNodeWithTag("overlay_v1").assertDoesNotExist()

        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_page_indicator").assertTextEquals("2/2")
        composeRule.onNodeWithTag("overlay_v0").assertDoesNotExist()
        composeRule.onNodeWithTag("overlay_v1").assertExists()
    }

    @Test
    fun viewer_livePhoto_errorKeepsStaticImageAndSupportsRetry() {
        val live = RippoMedia(
            id = "live-err",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://example.invalid/te.jpg",
            originalUrl = "https://example.invalid/oe.jpg",
            liveVideoUrl = "https://example.invalid/ve.mp4",
        )
        var failFirstAttempt by mutableStateOf(true)
        val callbacks = mutableListOf<Boolean>()

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = listOf(live),
                    autoPlayLivePhoto = false,
                    onToggleLivePhoto = { _, playing -> callbacks += playing },
                    liveVideoContent = { _, _, onPlaybackFailed, modifier ->
                        if (failFirstAttempt) {
                            LaunchedEffect(Unit) { onPlaybackFailed() }
                        }
                        Box(modifier = modifier.testTag("test_live_overlay"))
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_live_badge").performClick()
        composeRule.waitForIdle()
        // 失败后回退：播放覆盖层消失、静态图仍在且标签可点重试
        composeRule.onNodeWithTag("test_live_overlay").assertDoesNotExist()
        composeRule.onNodeWithTag("image_viewer_static_live-err").assertIsDisplayed()
        composeRule.onNodeWithText("实况重试").assertIsDisplayed()
        assertEquals(listOf(true, false), callbacks)

        composeRule.runOnIdle { failFirstAttempt = false }
        composeRule.onNodeWithTag("image_viewer_live_badge").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_live_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("image_viewer_static_live-err").assertIsDisplayed()
        composeRule.onNodeWithText("实况播放中").assertIsDisplayed()
        assertEquals(listOf(true, false, true), callbacks)
    }

    @Test
    fun viewer_livePhoto_pausesDuringZoomAndVerticalDrag() {
        val live = RippoMedia(
            id = "live-interact",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://example.invalid/ti.jpg",
            originalUrl = "https://example.invalid/oi.jpg",
            liveVideoUrl = "https://example.invalid/vi.mp4",
        )
        var disposeCount = 0

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = listOf(live),
                    autoPlayLivePhoto = true,
                    liveVideoContent = { _, _, _, modifier ->
                        DisposableEffect(Unit) {
                            onDispose { disposeCount++ }
                        }
                        Box(modifier = modifier.testTag("test_live_overlay"))
                    },
                )
            }
        }

        // 初始自动播放
        composeRule.onNodeWithTag("test_live_overlay").assertExists()
        assertEquals(0, disposeCount)

        // 双击放大后暂停实况并释放覆盖层
        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { doubleClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_live_overlay").assertDoesNotExist()
        assertTrue(disposeCount >= 1)

        // 再次双击还原至 1x，恢复播放
        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { doubleClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_live_overlay").assertExists()

        // 下拉拖动交互中暂停实况；W5B-2 提交阈值为 80.dp / 200dp·s，小位移慢速松手仍属取消 → 弹回后恢复播放。
        val disposeBeforeDrag = disposeCount
        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput {
            down(center)
            moveBy(Offset(0f, 30f))
            advanceEventTime(1_000)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_live_overlay").assertDoesNotExist()
        assertTrue(disposeCount > disposeBeforeDrag)

        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { up() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_live_overlay").assertExists()
    }

    @Test
    fun viewerImageUrls_preferOriginal_andUnderlayOnlyWhenThumbnailDiffers() {
        val media = RippoMedia(
            id = "img-url-1",
            type = MediaType.IMAGE,
            thumbnailUrl = "https://example.invalid/t/url.jpg",
            originalUrl = "https://example.invalid/o/url.jpg",
        )
        assertEquals("https://example.invalid/o/url.jpg", viewerImagePrimaryUrl(media))
        assertEquals(
            "https://example.invalid/t/url.jpg",
            viewerImageThumbnailUnderlayUrl(media),
        )

        // 原图缺失：主图回退缩略图，此时不再叠一层相同地址的缩略图。
        val thumbnailOnly = media.copy(originalUrl = " ")
        assertEquals("https://example.invalid/t/url.jpg", viewerImagePrimaryUrl(thumbnailOnly))
        assertNull(viewerImageThumbnailUnderlayUrl(thumbnailOnly))

        // 主图与缩略图同址或缩略图为空时，不重复请求。
        assertNull(
            viewerImageThumbnailUnderlayUrl(
                media.copy(thumbnailUrl = "https://example.invalid/o/url.jpg"),
            ),
        )
        assertNull(viewerImageThumbnailUnderlayUrl(media.copy(thumbnailUrl = "")))
    }

    @Test
    @OptIn(ExperimentalCoilApi::class)
    fun viewerImageRequest_highLowConfigSelection_andNoFadeContract() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val url = "https://example.invalid/o/request.jpg"

        val highQuality = buildViewerImageRequest(context, url, highQualityDecode = true)
        assertEquals(url, highQuality.data)
        assertEquals(Bitmap.Config.ARGB_8888, highQuality.bitmapConfig)
        assertFalse(highQuality.allowHardware)
        // 无淡入黑闪：关闭 crossfade，且在请求重建时保留上一张已解码图直到新图就绪。
        assertEquals(0, highQuality.crossfadeMillis)
        assertTrue(highQuality.useExistingImageAsPlaceholder)

        val lowQuality = buildViewerImageRequest(context, url, highQualityDecode = false)
        assertEquals(url, lowQuality.data)
        // 低清沿用 Coil 默认硬件位图配置，不强制软件 ARGB_8888。
        assertEquals(Bitmap.Config.HARDWARE, lowQuality.bitmapConfig)
        assertTrue(lowQuality.allowHardware)
        assertEquals(0, lowQuality.crossfadeMillis)
        assertTrue(lowQuality.useExistingImageAsPlaceholder)
    }

    @Test
    fun viewer_highQualityToggle_keepsStaticThumbLayers_andLiveOverlayMounted() {
        val live = RippoMedia(
            id = "live-hq-toggle",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://example.invalid/t/live_hq.jpg",
            originalUrl = "https://example.invalid/o/live_hq.jpg",
            liveVideoUrl = "https://example.invalid/v/live_hq.mp4",
        )
        var highQuality by mutableStateOf(false)
        var liveDisposed = 0

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = listOf(live),
                    autoPlayLivePhoto = true,
                    highQualityDecode = highQuality,
                    liveVideoContent = { _, _, _, modifier ->
                        DisposableEffect(Unit) {
                            onDispose { liveDisposed++ }
                        }
                        Box(modifier = modifier.testTag("test_live_overlay_hq"))
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_static_live-hq-toggle").assertExists()
        composeRule.onNodeWithTag("image_viewer_thumb_live-hq-toggle").assertExists()
        composeRule.onNodeWithTag("test_live_overlay_hq").assertExists()

        composeRule.runOnIdle { highQuality = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_static_live-hq-toggle").assertExists()
        composeRule.onNodeWithTag("image_viewer_thumb_live-hq-toggle").assertExists()
        composeRule.onNodeWithTag("test_live_overlay_hq").assertExists()
        assertEquals(0, liveDisposed)

        composeRule.runOnIdle { highQuality = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_static_live-hq-toggle").assertExists()
        composeRule.onNodeWithTag("test_live_overlay_hq").assertExists()
        assertEquals(0, liveDisposed)
    }

    private class FakeMediaStoreProvider(
        private val rootDir: File,
    ) : ContentProvider() {
        private val nextId = AtomicInteger(1)
        private val fileMap = mutableMapOf<Uri, File>()

        override fun onCreate(): Boolean = true

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val id = nextId.getAndIncrement().toLong()
            val inserted = ContentUris.withAppendedId(uri, id)
            val name = values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME) ?: "item_$id.bin"
            fileMap[inserted] = File(rootDir, "${id}_$name")
            return inserted
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val target = fileMap[uri] ?: throw IOException("Unknown uri $uri")
            if (!target.exists()) target.createNewFile()
            return ParcelFileDescriptor.open(
                target,
                ParcelFileDescriptor.MODE_READ_WRITE or
                    ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_TRUNCATE,
            )
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = if (fileMap.containsKey(uri)) 1 else 0

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            val removed = fileMap.remove(uri)
            return if (removed != null && removed.delete()) 1 else 0
        }

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? = null

        override fun getType(uri: Uri): String = "application/octet-stream"
    }
}
