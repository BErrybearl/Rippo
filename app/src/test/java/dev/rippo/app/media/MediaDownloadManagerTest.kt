package dev.rippo.app.media

import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MediaDownloadManagerTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `downloadSingle livePhoto uses default MotionPhotoMuxer and produces valid Motion Photo`() = runTest {
        val stillJpeg = buildSyntheticJpeg()
        val liveMp4 = buildSyntheticMp4(payload = byteArrayOf(0x11, 0x22, 0x33, 0x44))
        val stillUrl = "https://example.invalid/oslarge/live-default.jpg"
        val videoUrl = "https://example.invalid/live/live-default.mp4"

        val fetchedUrls = mutableListOf<String>()
        val savedRequests = mutableListOf<MediaSaveRequest>()
        val fetcher = MediaByteFetcher { url ->
            fetchedUrls += url
            when (url) {
                stillUrl -> stillJpeg
                videoUrl -> liveMp4
                else -> error("Unexpected url: $url")
            }
        }
        val sink = MediaSaveSink { request ->
            savedRequests += request
            SavedMediaResult(
                mediaId = request.mediaId,
                locationUri = "content://media/external_primary/images/media/1",
                fileName = request.fileName,
                mimeType = request.mimeType,
                byteCount = request.bytes.size.toLong(),
            )
        }

        val manager = MediaDownloadManager(fetcher = fetcher, sink = sink)
        val livePhoto = RippoMedia(
            id = "live-default",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://example.invalid/thumb/live-default.jpg",
            originalUrl = stillUrl,
            liveVideoUrl = videoUrl,
        )

        val emissions = manager.downloadSingle(livePhoto, saveMotionPhoto = true).toList()

        assertEquals(listOf(stillUrl, videoUrl), fetchedUrls)
        assertEquals(DownloadStatus.COMPLETED, emissions.last().status)

        val saved = savedRequests.single()
        assertEquals("MVIMG_live-default.jpg", saved.fileName)
        assertEquals("image/jpeg", saved.mimeType)

        val validation = MotionPhotoMuxer.validate(saved.bytes)
        assertTrue(validation.message, validation.isValid)
        assertArrayEquals(liveMp4, MotionPhotoMuxer.extractMp4(saved.bytes))
    }

    @Test
    fun `downloadSingle livePhoto with saveMotionPhoto false saves still jpeg without muxing`() = runTest {
        val stillJpeg = buildSyntheticJpeg()
        val stillUrl = "https://example.invalid/oslarge/live-still.jpg"
        val fetchedUrls = mutableListOf<String>()
        val savedRequests = mutableListOf<MediaSaveRequest>()

        val manager = MediaDownloadManager(
            fetcher = MediaByteFetcher { url ->
                fetchedUrls += url
                stillJpeg
            },
            sink = MediaSaveSink { request ->
                savedRequests += request
                SavedMediaResult(
                    mediaId = request.mediaId,
                    locationUri = "content://media/external_primary/images/media/2",
                    fileName = request.fileName,
                    mimeType = request.mimeType,
                    byteCount = request.bytes.size.toLong(),
                )
            },
        )
        val livePhoto = RippoMedia(
            id = "live-still",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://example.invalid/thumb/live-still.jpg",
            originalUrl = stillUrl,
            liveVideoUrl = "https://example.invalid/live/live-still.mp4",
        )

        val emissions = manager.downloadSingle(livePhoto, saveMotionPhoto = false).toList()

        assertEquals(listOf(stillUrl), fetchedUrls)
        assertEquals(DownloadStatus.COMPLETED, emissions.last().status)
        val saved = savedRequests.single()
        assertEquals("rippo_live-still.jpg", saved.fileName)
        assertArrayEquals(stillJpeg, saved.bytes)
        assertFalse(MotionPhotoMuxer.validate(saved.bytes).isValid)
    }

    @Test
    fun `okHttpMediaByteFetcher downloads bytes and throws IOException on http error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("hello-rippo-media"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("Not Found"))

        val fetcher = OkHttpMediaByteFetcher(OkHttpClient())
        val bytes = fetcher.fetchBytes(server.url("/media/1.jpg").toString())
        assertEquals("hello-rippo-media", bytes.decodeToString())

        var failure: IOException? = null
        try {
            fetcher.fetchBytes(server.url("/media/missing.jpg").toString())
        } catch (e: IOException) {
            failure = e
        }
        assertTrue(failure?.message?.contains("404") == true)
    }

    @Test
    fun `okHttpMediaByteFetcher cancels underlying OkHttp call when coroutine is cancelled`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val callStarted = CountDownLatch(1)
        val callCanceled = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .eventListener(object : EventListener() {
                override fun callStart(call: Call) {
                    callStarted.countDown()
                }

                override fun canceled(call: Call) {
                    callCanceled.countDown()
                }
            })
            .build()

        val fetcher = OkHttpMediaByteFetcher(client = client)
        val job = launch(Dispatchers.IO) {
            fetcher.fetchBytes(server.url("/slow-image.jpg").toString())
        }

        assertTrue("Expected OkHttp call to start", callStarted.await(5, TimeUnit.SECONDS))
        job.cancelAndJoin()
        assertTrue("Expected OkHttp call to be cancelled", callCanceled.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun `okHttpMediaByteFetcher cancels underlying OkHttp call mid-stream when coroutine is cancelled`() = runTest {
        val largePayload = "A".repeat(64 * 1024)
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(largePayload)
                .throttleBody(1024, 200, TimeUnit.MILLISECONDS),
        )

        val bodyStarted = CountDownLatch(1)
        val callCanceled = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .eventListener(object : EventListener() {
                override fun responseBodyStart(call: Call) {
                    bodyStarted.countDown()
                }

                override fun canceled(call: Call) {
                    callCanceled.countDown()
                }
            })
            .build()

        val fetcher = OkHttpMediaByteFetcher(client = client)
        val job = launch(Dispatchers.IO) {
            fetcher.fetchBytes(server.url("/throttled-video.mp4").toString())
        }

        assertTrue("Expected response body stream to start", bodyStarted.await(5, TimeUnit.SECONDS))
        job.cancelAndJoin()
        assertTrue("Expected OkHttp call to cancel during streaming", callCanceled.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun `downloadSingle cancellation aborts OkHttp call and does not mark batch failure`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val callStarted = CountDownLatch(1)
        val callCanceled = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .eventListener(object : EventListener() {
                override fun callStart(call: Call) {
                    callStarted.countDown()
                }

                override fun canceled(call: Call) {
                    callCanceled.countDown()
                }
            })
            .build()

        val savedRequests = mutableListOf<MediaSaveRequest>()
        val manager = MediaDownloadManager(
            fetcher = OkHttpMediaByteFetcher(client = client),
            sink = MediaSaveSink { request ->
                savedRequests += request
                SavedMediaResult(
                    mediaId = request.mediaId,
                    locationUri = "content://media/external_primary/images/media/3",
                    fileName = request.fileName,
                    mimeType = request.mimeType,
                    byteCount = request.bytes.size.toLong(),
                )
            },
        )
        val media = RippoMedia(
            id = "cancel-01",
            type = MediaType.IMAGE,
            thumbnailUrl = server.url("/thumb/cancel.jpg").toString(),
            originalUrl = server.url("/orig/cancel.jpg").toString(),
        )

        val job = launch(Dispatchers.IO) {
            manager.downloadSingle(media).collect { }
        }

        assertTrue("Expected download call to start", callStarted.await(5, TimeUnit.SECONDS))
        job.cancelAndJoin()

        assertTrue("Expected OkHttp call to be cancelled", callCanceled.await(5, TimeUnit.SECONDS))
        assertTrue(savedRequests.isEmpty())
        assertEquals(0, manager.progress.value.failedCount)
        assertEquals(DownloadStatus.RUNNING, manager.progress.value.status)
    }

    @Test
    fun `downloadSingle upgrades cdn http urls to https before fetching`() = runTest {
        val fetchedUrls = mutableListOf<String>()
        val manager = MediaDownloadManager(
            fetcher = MediaByteFetcher { url ->
                fetchedUrls += url
                byteArrayOf(0x01)
            },
            sink = MediaSaveSink { request ->
                SavedMediaResult(
                    mediaId = request.mediaId,
                    locationUri = "content://media/external_primary/images/media/9",
                    fileName = request.fileName,
                    mimeType = request.mimeType,
                    byteCount = request.bytes.size.toLong(),
                )
            },
        )
        val media = RippoMedia(
            id = "cdn-http-01",
            type = MediaType.IMAGE,
            thumbnailUrl = "http://wx1.sinaimg.cn/thumb/cdn-http-01.jpg",
            originalUrl = "http://wx1.sinaimg.cn/large/cdn-http-01.jpg",
        )

        manager.downloadSingle(media).toList()

        assertEquals(listOf("https://wx1.sinaimg.cn/large/cdn-http-01.jpg"), fetchedUrls)
        assertEquals(
            "https://wx1.sinaimg.cn/large/cdn-http-01.jpg",
            MediaDownloadManager.defaultDownloadUrl(media, preferUnwatermarked = true),
        )
    }

    /**
     * 生产 fetcher 对 sinaimg 形态 URL 的请求头穿透：用假 [Call.Factory] 捕获
     * fetcher 实际发出的 Request（离线、不真连 CDN），断言 Referer/UA、https 升级与无 Cookie。
     */
    @Test
    fun `okHttpMediaByteFetcher cdn request carries referer ua https and no cookie`() = runTest {
        val factory = CapturingCallFactory(body = "img-bytes")
        val fetcher = OkHttpMediaByteFetcher(client = factory)

        val bytes = fetcher.fetchBytes("http://wx1.sinaimg.cn/large/cdn-fetcher.jpg")

        assertEquals("img-bytes", bytes.decodeToString())
        val request = factory.capturedRequest
        assertEquals("https", request?.url?.scheme)
        assertEquals("wx1.sinaimg.cn", request?.url?.host)
        assertEquals("https://weibo.com/", request?.header("Referer"))
        assertEquals(WeiboMediaHeaders.USER_AGENT, request?.header("User-Agent"))
        assertEquals(null, request?.header("Cookie"))
        assertEquals(null, request?.header("X-XSRF-TOKEN"))
    }

    @Test
    fun `default fetcher follows redirects without leaking cookie to redirect target`() = runTest {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/media/final.jpg"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("final-bytes"))
        // 生产默认：独立媒体 client（应用拦截器逐跳剥头 + 手动受控跟随重定向到最终资源）
        val fetcher = OkHttpMediaByteFetcher()

        val bytes = fetcher.fetchBytes(server.url("/media/redir.jpg").toString())

        assertEquals("final-bytes", bytes.decodeToString())
        server.takeRequest()
        val secondHop = server.takeRequest()
        assertEquals("/media/final.jpg", secondHop.path)
        assertEquals(null, secondHop.getHeader("Cookie"))
        assertEquals(null, secondHop.getHeader("X-XSRF-TOKEN"))
        assertEquals(null, secondHop.getHeader("Referer"))
    }

    @Test
    fun `okHttpMediaByteFetcher sends no cookie header to mock server`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val fetcher = OkHttpMediaByteFetcher(OkHttpClient())

        fetcher.fetchBytes(server.url("/media/no-cookie.jpg").toString())

        val recorded = server.takeRequest()
        assertEquals(null, recorded.getHeader("Cookie"))
        assertEquals(null, recorded.getHeader("X-XSRF-TOKEN"))
    }

    private fun buildSyntheticJpeg(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0xFF)
        out.write(0xD8)

        val jfif = "JFIF\u0000\u0001\u0001\u0000\u0000\u0001\u0000\u0001\u0000\u0000"
            .toByteArray(StandardCharsets.US_ASCII)
        val app0Len = jfif.size + 2
        out.write(0xFF)
        out.write(0xE0)
        out.write((app0Len ushr 8) and 0xFF)
        out.write(app0Len and 0xFF)
        out.write(jfif)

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

    private fun buildSyntheticMp4(payload: ByteArray): ByteArray {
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
}

/** 离线假 [Call.Factory]：记录 fetcher 发出的 Request 并回固定响应。 */
private class CapturingCallFactory(private val body: String) : Call.Factory {
    var capturedRequest: Request? = null
        private set

    override fun newCall(request: Request): Call {
        capturedRequest = request
        return CapturingCall(request, body)
    }
}

private class CapturingCall(
    private val req: Request,
    private val body: String,
) : Call {
    override fun request(): Request = req

    override fun execute(): Response = Response.Builder()
        .request(req)
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(body.toResponseBody("application/octet-stream".toMediaType()))
        .build()

    override fun enqueue(responseCallback: Callback) {
        responseCallback.onResponse(this, execute())
    }

    override fun cancel() = Unit
    override fun isExecuted(): Boolean = true
    override fun isCanceled(): Boolean = false
    override fun timeout(): okio.Timeout = okio.Timeout.NONE
    override fun clone(): Call = CapturingCall(req, body)
}
