package dev.rippo.app.media

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.rippo.app.data.api.WeiboDtoParser
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.media.ImageViewerScreen
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Rippo P1-5：实况图（LIVE_PHOTO / Motion Photo）与动图（GIF）保存不退化回归。
 *
 * 覆盖解析 -> 保存全链路：
 *  - WeiboDtoParser 各 livephoto 形状必须稳定保留 liveVideoUrl；
 *  - downloadSingle / downloadBatch 的默认 saveMotionPhoto=true 路径请求「原图 + liveVideoUrl」
 *    两个 URL（http 升级 https），输出 = MotionPhotoMuxer 的 XMP + 尾部视频字节，文件名 MVIMG_；
 *  - GIF 保持 .gif / image/gif / 原始字节；批量中 GIF 与 LIVE_PHOTO 混合互不污染；
 *  - ImageViewerScreen 默认「存原图」「批量存全部」按钮路径（真实 MediaDownloadManager）不退化。
 */
class LivePhotoSaveRegressionTest {

    @Test
    fun `downloadSingle live photo default path requests two urls and keeps motion photo bytes`() = runTest {
        val still = regressionJpeg()
        val video = regressionMp4(byteArrayOf(0x11, 0x22, 0x33, 0x44))
        val fetched = mutableListOf<String>()
        val saved = mutableListOf<MediaSaveRequest>()
        val manager = MediaDownloadManager(
            fetcher = MediaByteFetcher { url ->
                fetched += url
                when (url) {
                    "https://wx1.sinaimg.cn/large/live-alpha.jpg" -> still
                    "https://livephoto.us.sinaimg.cn/live/live-alpha.mov" -> video
                    else -> error("unexpected url: $url")
                }
            },
            sink = regressionSink(saved),
        )
        val live = RippoMedia(
            id = "live-alpha",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://wx1.sinaimg.cn/orj360/live-alpha.jpg",
            originalUrl = "http://wx1.sinaimg.cn/large/live-alpha.jpg",
            liveVideoUrl = "http://livephoto.us.sinaimg.cn/live/live-alpha.mov",
        )

        // 不显式传 saveMotionPhoto：默认必须为 true，不能退化只存 still。
        val emissions = manager.downloadSingle(live).toList()

        assertEquals(
            listOf(
                "https://wx1.sinaimg.cn/large/live-alpha.jpg",
                "https://livephoto.us.sinaimg.cn/live/live-alpha.mov",
            ),
            fetched,
        )
        assertEquals(DownloadStatus.COMPLETED, emissions.last().status)
        val request = saved.single()
        assertEquals("MVIMG_live-alpha.jpg", request.fileName)
        assertEquals("image/jpeg", request.mimeType)
        assertEquals(MediaType.LIVE_PHOTO, request.mediaType)
        val validation = MotionPhotoMuxer.validate(request.bytes)
        assertTrue(validation.message, validation.isValid)
        assertEquals(request.bytes.size - video.size, validation.mp4Offset)
        assertArrayEquals(video, MotionPhotoMuxer.extractMp4(request.bytes))
        assertTailEquals(video, request.bytes)
        assertTrue(String(request.bytes, StandardCharsets.ISO_8859_1).contains("GCamera:MotionPhoto"))
        assertTrue(request.bytes.size > still.size + video.size)
    }

    @Test
    fun `downloadBatch mixed live photo and gif keeps both intact without cross contamination`() = runTest {
        val stillA = regressionJpeg()
        val videoA = regressionMp4(byteArrayOf(0x01, 0x02, 0x03, 0x04))
        val stillB = regressionJpeg(includeExif = true)
        val videoB = regressionMp4(byteArrayOf(0x0A, 0x0B, 0x0C))
        val gifBytes = "GIF89a".toByteArray(StandardCharsets.US_ASCII) + ByteArray(24) { 0x2A }
        val imageBytes = regressionJpeg()
        val byUrl = mapOf(
            "https://wx1.sinaimg.cn/large/live-batch-a.jpg" to stillA,
            "https://livephoto.us.sinaimg.cn/live/live-batch-a.mov" to videoA,
            "https://wx2.sinaimg.cn/large/gif-batch-01.gif" to gifBytes,
            "https://wx1.sinaimg.cn/large/live-batch-b.jpg" to stillB,
            "https://livephoto.us.sinaimg.cn/live/live-batch-b.mov" to videoB,
            "https://wx3.sinaimg.cn/large/image-batch-01.jpg" to imageBytes,
        )
        val fetched = mutableListOf<String>()
        val saved = mutableListOf<MediaSaveRequest>()
        val manager = MediaDownloadManager(
            fetcher = MediaByteFetcher { url ->
                fetched += url
                byUrl.getValue(url)
            },
            sink = regressionSink(saved),
        )
        val list = listOf(
            RippoMedia(
                "live-batch-a", MediaType.LIVE_PHOTO,
                "https://wx1.sinaimg.cn/orj360/live-batch-a.jpg",
                "http://wx1.sinaimg.cn/large/live-batch-a.jpg",
                liveVideoUrl = "http://livephoto.us.sinaimg.cn/live/live-batch-a.mov",
            ),
            RippoMedia(
                "gif-batch-01", MediaType.GIF,
                "https://wx2.sinaimg.cn/orj360/gif-batch-01.gif",
                "http://wx2.sinaimg.cn/large/gif-batch-01.gif",
            ),
            RippoMedia(
                "live-batch-b", MediaType.LIVE_PHOTO,
                "https://wx1.sinaimg.cn/orj360/live-batch-b.jpg",
                "http://wx1.sinaimg.cn/large/live-batch-b.jpg",
                liveVideoUrl = "http://livephoto.us.sinaimg.cn/live/live-batch-b.mov",
            ),
            RippoMedia(
                "image-batch-01", MediaType.IMAGE,
                "https://wx3.sinaimg.cn/orj360/image-batch-01.jpg",
                "http://wx3.sinaimg.cn/large/image-batch-01.jpg",
            ),
        )

        val emissions = manager.downloadBatch(list).toList()

        assertEquals(DownloadStatus.COMPLETED, emissions.last().status)
        assertEquals(4, emissions.last().totalCount)
        assertEquals(4, saved.size)
        assertEquals(
            listOf("live-batch-a", "gif-batch-01", "live-batch-b", "image-batch-01"),
            saved.map { it.mediaId },
        )
        assertEquals(
            listOf(
                "https://wx1.sinaimg.cn/large/live-batch-a.jpg",
                "https://livephoto.us.sinaimg.cn/live/live-batch-a.mov",
                "https://wx2.sinaimg.cn/large/gif-batch-01.gif",
                "https://wx1.sinaimg.cn/large/live-batch-b.jpg",
                "https://livephoto.us.sinaimg.cn/live/live-batch-b.mov",
                "https://wx3.sinaimg.cn/large/image-batch-01.jpg",
            ),
            fetched,
        )

        val savedLiveA = saved[0]
        assertEquals("MVIMG_live-batch-a.jpg", savedLiveA.fileName)
        assertEquals("image/jpeg", savedLiveA.mimeType)
        assertTrue(MotionPhotoMuxer.validate(savedLiveA.bytes).isValid)
        assertArrayEquals(videoA, MotionPhotoMuxer.extractMp4(savedLiveA.bytes))

        val savedGif = saved[1]
        assertEquals("rippo_gif-batch-01.gif", savedGif.fileName)
        assertEquals("image/gif", savedGif.mimeType)
        assertEquals(MediaType.GIF, savedGif.mediaType)
        assertArrayEquals(gifBytes, savedGif.bytes)
        assertFalse(MotionPhotoMuxer.validate(savedGif.bytes).isValid)
        assertFalse(String(savedGif.bytes, StandardCharsets.ISO_8859_1).contains("ftyp"))

        val savedLiveB = saved[2]
        assertEquals("MVIMG_live-batch-b.jpg", savedLiveB.fileName)
        assertTrue(MotionPhotoMuxer.validate(savedLiveB.bytes).isValid)
        assertArrayEquals(videoB, MotionPhotoMuxer.extractMp4(savedLiveB.bytes))

        val savedImage = saved[3]
        assertEquals("rippo_image-batch-01.jpg", savedImage.fileName)
        assertEquals("image/jpeg", savedImage.mimeType)
        assertArrayEquals(imageBytes, savedImage.bytes)
    }

    @Test
    fun `gif save keeps gif extension mime and exact bytes`() = runTest {
        val gifBytes = "GIF89a".toByteArray(StandardCharsets.US_ASCII) + ByteArray(32) { 0x3C }
        val fetched = mutableListOf<String>()
        val saved = mutableListOf<MediaSaveRequest>()
        val manager = MediaDownloadManager(
            fetcher = MediaByteFetcher { url ->
                fetched += url
                gifBytes
            },
            sink = regressionSink(saved),
        )
        val gif = RippoMedia(
            id = "gif-only-01",
            type = MediaType.GIF,
            thumbnailUrl = "https://wx2.sinaimg.cn/orj360/gif-only-01.gif",
            originalUrl = "http://wx2.sinaimg.cn/large/gif-only-01.gif",
        )

        manager.downloadSingle(gif).toList()

        assertEquals(listOf("https://wx2.sinaimg.cn/large/gif-only-01.gif"), fetched)
        val request = saved.single()
        assertEquals("rippo_gif-only-01.gif", request.fileName)
        assertEquals("image/gif", request.mimeType)
        assertEquals(MediaType.GIF, request.mediaType)
        assertArrayEquals(gifBytes, request.bytes)
        assertFalse(MotionPhotoMuxer.validate(request.bytes).isValid)
        // 扩展名/MIME 由媒体类型决定，不能被 URL 后缀或默认 jpg 覆盖。
        assertEquals(
            "gif" to "image/gif",
            MediaDownloadManager.inferExtensionAndMime(MediaType.GIF, "https://wx2.sinaimg.cn/large/gif-only-01.jpg"),
        )
        assertEquals(
            "jpg" to "image/jpeg",
            MediaDownloadManager.inferExtensionAndMime(MediaType.LIVE_PHOTO, "https://wx1.sinaimg.cn/large/x.gif"),
        )
    }

    @Test
    fun `muxer xmp declares actual gCamera motion photo fields and full mp4 tail`() {
        val jpeg = regressionJpeg(includeExif = true)
        val mp4 = regressionMp4(byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05))

        val muxed = MotionPhotoMuxer.muxJpeg(
            jpegBytes = jpeg,
            mp4Bytes = mp4,
            presentationTimestampUs = 1_250_000L,
        )

        val validation = MotionPhotoMuxer.validate(muxed)
        assertTrue(validation.message, validation.isValid)
        assertEquals("image/jpeg", validation.imageMimeType)
        assertEquals(mp4.size, validation.mp4Length)
        assertEquals(muxed.size - mp4.size, validation.mp4Offset)
        assertArrayEquals(mp4, muxed.copyOfRange(muxed.size - mp4.size, muxed.size))

        // MotionPhotoMuxer 实际写的是 GCamera:MotionPhoto 新式字段（不是旧式 GCamera:MicroVideo）。
        val text = String(muxed, StandardCharsets.UTF_8)
        assertTrue(text.contains("""GCamera:MotionPhoto="1""""))
        assertTrue(text.contains("""GCamera:MotionPhotoVersion="1""""))
        assertTrue(text.contains("""GCamera:MotionPhotoPresentationTimestampUs="1250000""""))
        assertTrue(text.contains("Container:Directory"))
        assertTrue(text.contains("""Item:Semantic="Primary""""))
        assertTrue(text.contains("""Item:Semantic="MotionPhoto""""))
        assertTrue(text.contains("""Item:Mime="video/mp4""""))
        assertTrue(text.contains("""Item:Length="${mp4.size}""""))
    }

    @Test
    fun `preventDuplicateSave keeps MVIMG prefix and dedupes live photo deterministically`() = runTest {
        val still = regressionJpeg()
        val video = regressionMp4(byteArrayOf(0x21, 0x22))
        val fetched = mutableListOf<String>()
        val saved = mutableListOf<MediaSaveRequest>()
        val manager = MediaDownloadManager(
            fetcher = MediaByteFetcher { url ->
                fetched += url
                if (url.endsWith(".mov")) video else still
            },
            sink = regressionSink(saved),
        )
        manager.preventDuplicateSave = true
        val live = RippoMedia(
            id = "live-dedupe",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://wx1.sinaimg.cn/orj360/live-dedupe.jpg",
            originalUrl = "https://wx1.sinaimg.cn/large/live-dedupe.jpg",
            liveVideoUrl = "https://livephoto.us.sinaimg.cn/live-dedupe.mov",
        )

        manager.downloadSingle(live).toList()
        val second = manager.downloadSingle(live).toList()

        assertEquals("MVIMG_live-dedupe.jpg", saved.single().fileName)
        assertTrue(MotionPhotoMuxer.validate(saved.single().bytes).isValid)
        assertEquals(2, fetched.size)
        assertTrue(second.last().results.single().deduplicated)
        assertEquals(1, saved.size)
    }

    @Test
    fun `weiboDtoParser keeps liveVideoUrl from livephoto object list matched by fid`() {
        val post = parseSingleMobile(
            """{"idstr":"p-lp-obj","text":"live object","user":{"idstr":"u1","screen_name":"U1"},
               "pics":[{"pid":"p1","url":"http://wx1.sinaimg.cn/orj360/p-lp-obj.jpg","type":"livephoto","fid":"fid-lp-obj"}],
               "livephoto":[{"fid":"fid-lp-obj","video":"http://livephoto.us.sinaimg.cn/p-lp-obj.mov"}]}"""
        )
        val media = post.media.single()
        assertEquals(MediaType.LIVE_PHOTO, media.type)
        assertEquals("https://livephoto.us.sinaimg.cn/p-lp-obj.mov", media.liveVideoUrl)
    }

    @Test
    fun `weiboDtoParser keeps liveVideoUrl from livephoto object list without fid by index fallback`() {
        val post = parseSingleMobile(
            """{"idstr":"p-lp-idx","text":"live index","user":{"idstr":"u1","screen_name":"U1"},
               "pics":[{"pid":"p1","url":"http://wx1.sinaimg.cn/orj360/p-lp-idx.jpg","type":"livephoto"}],
               "livephoto":[{"video":"http://livephoto.us.sinaimg.cn/p-lp-idx.mov"}]}"""
        )
        val media = post.media.single()
        assertEquals(MediaType.LIVE_PHOTO, media.type)
        assertEquals("https://livephoto.us.sinaimg.cn/p-lp-idx.mov", media.liveVideoUrl)
    }

    @Test
    fun `weiboDtoParser keeps liveVideoUrl from livephoto string list and pic video aliases`() {
        val stringListPost = parseSingleMobile(
            """{"idstr":"p-lp-str","text":"live string","user":{"idstr":"u1","screen_name":"U1"},
               "pics":[{"pid":"p1","url":"http://wx1.sinaimg.cn/orj360/p-lp-str.jpg","type":"livephoto"}],
               "livephoto":["http://livephoto.us.sinaimg.cn/p-lp-str.mov"]}"""
        )
        assertEquals("https://livephoto.us.sinaimg.cn/p-lp-str.mov", stringListPost.media.single().liveVideoUrl)

        val fieldNames = listOf("video", "live_video_url", "liveVideoUrl", "videoSrc")
        for (field in fieldNames) {
            val fieldPost = parseSingleMobile(
                """{"idstr":"p-lp-field","text":"live field","user":{"idstr":"u1","screen_name":"U1"},
                   "pics":[{"pid":"p1","url":"http://wx1.sinaimg.cn/orj360/p-lp-field.jpg","type":"livephoto","$field":"http://livephoto.us.sinaimg.cn/$field.mov"}]}"""
            )
            val media = fieldPost.media.single()
            assertEquals("field=$field type", MediaType.LIVE_PHOTO, media.type)
            assertEquals("field=$field liveVideoUrl", "https://livephoto.us.sinaimg.cn/$field.mov", media.liveVideoUrl)
        }

        val nestedPost = parseSingleMobile(
            """{"idstr":"p-lp-nested","text":"live nested","user":{"idstr":"u1","screen_name":"U1"},
               "pics":[{"pid":"p1","url":"http://wx1.sinaimg.cn/orj360/p-lp-nested.jpg","livephoto":"http://livephoto.us.sinaimg.cn/p-lp-nested.mov"}]}"""
        )
        assertEquals("https://livephoto.us.sinaimg.cn/p-lp-nested.mov", nestedPost.media.single().liveVideoUrl)

        val snakeAliasPost = parseSingleMobile(
            """{"idstr":"p-lp-alias","text":"live alias","user":{"idstr":"u1","screen_name":"U1"},
               "pics":[{"pid":"p1","url":"http://wx1.sinaimg.cn/orj360/p-lp-alias.jpg","type":"livephoto"}],
               "live_photo":["http://livephoto.us.sinaimg.cn/p-lp-alias.mov"]}"""
        )
        assertEquals("https://livephoto.us.sinaimg.cn/p-lp-alias.mov", snakeAliasPost.media.single().liveVideoUrl)
    }

    @Test
    fun `weiboDtoParser ajax pic infos keeps liveVideoUrl for livephoto`() {
        val raw = """
            {"ok":1,"statuses":[{
              "idstr":"p-ajax-lp","text":"ajax live","user":{"idstr":"u1","screen_name":"U1"},
              "pic_ids":["pidAjax"],
              "pic_infos":{"pidAjax":{"type":"livephoto","video":"http://livephoto.us.sinaimg.cn/p-ajax-lp.mov",
                "largest":{"url":"https://wx1.sinaimg.cn/large/p-ajax-lp.jpg","width":800,"height":600}}}
            }]}
        """.trimIndent()
        val media = WeiboDtoParser().parseAjaxTimeline(raw).posts.single().media.single()
        assertEquals(MediaType.LIVE_PHOTO, media.type)
        assertEquals("https://livephoto.us.sinaimg.cn/p-ajax-lp.mov", media.liveVideoUrl)
    }

    @Test
    fun `parsed livephoto media flows into default save as valid motion photo`() = runTest {
        val json = """
            {"ok":1,"data":{"statuses":[{
              "idstr":"p-lp-e2e","text":"live e2e","user":{"idstr":"u1","screen_name":"U1"},
              "pics":[{"pid":"p1","url":"http://wx1.sinaimg.cn/orj360/p-lp-e2e.jpg","type":"livephoto","fid":"f1"}],
              "livephoto":[{"fid":"f1","video":"http://livephoto.us.sinaimg.cn/p-lp-e2e.mov"}]
            }]}}
        """.trimIndent()
        val media = WeiboDtoParser().parseMobileFriendsTimeline(json).posts.single().media.single()
        assertEquals(MediaType.LIVE_PHOTO, media.type)
        assertEquals("https://livephoto.us.sinaimg.cn/p-lp-e2e.mov", media.liveVideoUrl)
        assertEquals("https://wx1.sinaimg.cn/large/p-lp-e2e.jpg", media.originalUrl)

        val still = regressionJpeg()
        val video = regressionMp4(byteArrayOf(0x55, 0x66, 0x77))
        val fetched = mutableListOf<String>()
        val saved = mutableListOf<MediaSaveRequest>()
        val manager = MediaDownloadManager(
            fetcher = MediaByteFetcher { url ->
                fetched += url
                when (url) {
                    "https://wx1.sinaimg.cn/large/p-lp-e2e.jpg" -> still
                    "https://livephoto.us.sinaimg.cn/p-lp-e2e.mov" -> video
                    else -> error("unexpected url: $url")
                }
            },
            sink = regressionSink(saved),
        )

        manager.downloadSingle(media).toList()

        assertEquals(
            listOf(
                "https://wx1.sinaimg.cn/large/p-lp-e2e.jpg",
                "https://livephoto.us.sinaimg.cn/p-lp-e2e.mov",
            ),
            fetched,
        )
        assertTrue(MotionPhotoMuxer.validate(saved.single().bytes).isValid)
        assertArrayEquals(video, MotionPhotoMuxer.extractMp4(saved.single().bytes))
    }

    private fun parseSingleMobile(statusJson: String) =
        WeiboDtoParser().parseMobileFriendsTimeline("""{"ok":1,"data":{"statuses":[$statusJson]}}""").posts.single()
}

/**
 * ImageViewerScreen 默认「存原图」「批量存全部」按钮路径不退化。
 * 不 mock 具体类 MediaDownloadManager：用真实 manager + fake fetcher/sink。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LivePhotoSaveViewerRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun viewerSaveSingleAndSaveAllDefaultPathsKeepLivePhotoBytesAndGifBytes() {
        val still = regressionJpeg()
        val video = regressionMp4(byteArrayOf(0x11, 0x22, 0x33, 0x44))
        val gifBytes = "GIF89a".toByteArray(StandardCharsets.US_ASCII) + ByteArray(24) { 0x2A }
        val fetchedUrls = mutableListOf<String>()
        val savedRequests = mutableListOf<MediaSaveRequest>()
        val manager = MediaDownloadManager(
            fetcher = MediaByteFetcher { url ->
                fetchedUrls += url
                when {
                    url.endsWith(".mov") -> video
                    url.endsWith(".gif") -> gifBytes
                    else -> still
                }
            },
            sink = regressionSink(savedRequests),
        )
        val live = RippoMedia(
            id = "viewer-live-01",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://wx1.sinaimg.cn/orj360/viewer-live-01.jpg",
            originalUrl = "http://wx1.sinaimg.cn/large/viewer-live-01.jpg",
            liveVideoUrl = "http://livephoto.us.sinaimg.cn/viewer-live-01.mov",
        )
        val gif = RippoMedia(
            id = "viewer-gif-01",
            type = MediaType.GIF,
            thumbnailUrl = "https://wx2.sinaimg.cn/orj360/viewer-gif-01.gif",
            originalUrl = "http://wx2.sinaimg.cn/large/viewer-gif-01.gif",
        )

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = listOf(live, gif),
                    downloadManager = manager,
                    autoPlayLivePhoto = false,
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_save_single").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { savedRequests.size == 1 }

        assertEquals(
            listOf(
                "https://wx1.sinaimg.cn/large/viewer-live-01.jpg",
                "https://livephoto.us.sinaimg.cn/viewer-live-01.mov",
            ),
            fetchedUrls,
        )
        val single = savedRequests.single()
        assertEquals("viewer-live-01", single.mediaId)
        assertEquals("MVIMG_viewer-live-01.jpg", single.fileName)
        assertEquals("image/jpeg", single.mimeType)
        assertTrue(MotionPhotoMuxer.validate(single.bytes).isValid)
        assertArrayEquals(video, MotionPhotoMuxer.extractMp4(single.bytes))

        composeRule.onNodeWithTag("image_viewer_save_all").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { savedRequests.size == 3 }

        assertEquals(
            listOf("viewer-live-01", "viewer-live-01", "viewer-gif-01"),
            savedRequests.map { it.mediaId },
        )
        val batchLive = savedRequests[1]
        assertEquals("MVIMG_viewer-live-01.jpg", batchLive.fileName)
        assertTrue(MotionPhotoMuxer.validate(batchLive.bytes).isValid)
        assertArrayEquals(video, MotionPhotoMuxer.extractMp4(batchLive.bytes))

        val batchGif = savedRequests[2]
        assertEquals("rippo_viewer-gif-01.gif", batchGif.fileName)
        assertEquals("image/gif", batchGif.mimeType)
        assertArrayEquals(gifBytes, batchGif.bytes)
        assertEquals(5, fetchedUrls.size)
    }
}

private fun regressionSink(saved: MutableList<MediaSaveRequest>): MediaSaveSink = MediaSaveSink { request ->
    saved += request
    SavedMediaResult(
        mediaId = request.mediaId,
        locationUri = "content://media/external_primary/images/media/${request.mediaId}",
        fileName = request.fileName,
        mimeType = request.mimeType,
        byteCount = request.bytes.size.toLong(),
    )
}

private fun assertTailEquals(expected: ByteArray, actual: ByteArray) {
    assertTrue(actual.size >= expected.size)
    assertArrayEquals(expected, actual.copyOfRange(actual.size - expected.size, actual.size))
}

private fun regressionJpeg(includeExif: Boolean = false): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(0xFF)
    out.write(0xD8)

    val jfif = "JFIF\u0000\u0001\u0001\u0000\u0000\u0001\u0000\u0001\u0000\u0000".toByteArray(StandardCharsets.US_ASCII)
    val app0Len = jfif.size + 2
    out.write(0xFF)
    out.write(0xE0)
    out.write((app0Len ushr 8) and 0xFF)
    out.write(app0Len and 0xFF)
    out.write(jfif)

    if (includeExif) {
        val exif = "Exif\u0000\u0000II*\u0000".toByteArray(StandardCharsets.US_ASCII)
        val exifLen = exif.size + 2
        out.write(0xFF)
        out.write(0xE1)
        out.write((exifLen ushr 8) and 0xFF)
        out.write(exifLen and 0xFF)
        out.write(exif)
    }

    out.write(0xFF)
    out.write(0xDA)
    out.write(0x00)
    out.write(0x04)
    out.write(0x01)
    out.write(0x00)
    out.write(0xAA)
    out.write(0xBB)
    out.write(0xFF)
    out.write(0xD9)
    return out.toByteArray()
}

private fun regressionMp4(payload: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(byteArrayOf(0x00, 0x00, 0x00, 0x10))
    out.write("ftypisom".toByteArray(StandardCharsets.US_ASCII))
    out.write(byteArrayOf(0x00, 0x00, 0x02, 0x00))

    val mdatSize = 8 + payload.size
    out.write((mdatSize ushr 24) and 0xFF)
    out.write((mdatSize ushr 16) and 0xFF)
    out.write((mdatSize ushr 8) and 0xFF)
    out.write(mdatSize and 0xFF)
    out.write("mdat".toByteArray(StandardCharsets.US_ASCII))
    out.write(payload)
    return out.toByteArray()
}
