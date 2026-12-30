package dev.rippo.app.ui.navigation

import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.ui.compose.ComposeMode
import dev.rippo.app.ui.viewmodel.ComposeSubmission
import dev.rippo.app.ui.compose.ComposeVisibility
import java.net.URLDecoder
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * V5 Wave 6D：WeiboComposePublisher 把编辑页双发标记真正映射到 `dualPost=1/0`。
 * 仅合成数据与 MockWebServer，不触网。
 */
class WeiboComposePublisherWave6DTest {

    private lateinit var server: MockWebServer
    private lateinit var api: WeiboActionApi
    private val mobileSt = "synthetic-mobile-st"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("").toString().trimEnd('/')
        api = WeiboActionApi(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl,
            xsrfProvider = { mobileSt },
            webXsrfProvider = { "synthetic-web-xsrf" },
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun submission(
        mode: ComposeMode,
        text: String,
        alsoComment: Boolean = false,
        alsoRepost: Boolean = false,
    ) = ComposeSubmission(
        mode = mode,
        text = text,
        targetPreview = null,
        media = emptyList(),
        visibility = ComposeVisibility.PUBLIC,
        alsoComment = alsoComment,
        alsoRepost = alsoRepost,
    )

    @Test
    fun repostPublisher_mapsAlsoCommentToDualPostOneAndZero() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"r-1"}}"""))
        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"r-2"}}"""))
        val publisher = WeiboComposePublisher(api, targetPostId = "m-7100")

        publisher.publish(submission(ComposeMode.REPOST, "转发并评论", alsoComment = true))
        publisher.publish(submission(ComposeMode.REPOST, "仅转发", alsoComment = false))

        val on = server.takeRequest()
        assertEquals("POST", on.method)
        assertEquals("/api/statuses/repost", on.requestUrl?.encodedPath)
        assertEquals(
            mapOf(
                "id" to "m-7100",
                "mid" to "m-7100",
                "content" to "转发并评论",
                "dualPost" to "1",
                "st" to mobileSt,
            ),
            formParams(on),
        )

        val off = server.takeRequest()
        assertEquals("/api/statuses/repost", off.requestUrl?.encodedPath)
        val offForm = formParams(off)
        assertEquals("0", offForm["dualPost"])
        assertEquals("仅转发", offForm["content"])
    }

    @Test
    fun commentPublisher_mapsAlsoRepostToDualPostOneAndZero() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"c-1"}}"""))
        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"c-2"}}"""))
        val publisher = WeiboComposePublisher(api, targetPostId = "m-7200")

        publisher.publish(submission(ComposeMode.COMMENT, "评论并转发", alsoRepost = true))
        publisher.publish(submission(ComposeMode.COMMENT, "仅评论", alsoRepost = false))

        val on = server.takeRequest()
        assertEquals("POST", on.method)
        assertEquals("/api/comments/create", on.requestUrl?.encodedPath)
        assertEquals(
            mapOf(
                "id" to "m-7200",
                "mid" to "m-7200",
                "content" to "评论并转发",
                "dualPost" to "1",
                "st" to mobileSt,
            ),
            formParams(on),
        )

        val off = server.takeRequest()
        assertEquals("/api/comments/create", off.requestUrl?.encodedPath)
        val offForm = formParams(off)
        assertEquals("0", offForm["dualPost"])
        assertEquals("仅评论", offForm["content"])
    }

    @Test
    fun detailQuickCommentGateway_forwardsAlsoRepostToDualPostOne() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"c-9"}}"""))
        val gateway = WeiboPostInteractionGateway(api)

        gateway.submitComment(postId = "m-7300", text = "详情底栏评论", alsoRepost = true)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/comments/create", request.requestUrl?.encodedPath)
        val form = formParams(request)
        assertEquals("1", form["dualPost"])
        assertEquals("详情底栏评论", form["content"])
        assertEquals("m-7300", form["id"])
    }

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private fun formParams(request: RecordedRequest): Map<String, String> {
        val body = request.body.readUtf8()
        if (body.isBlank()) return emptyMap()
        return body.split("&").mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx < 0) {
                null
            } else {
                URLDecoder.decode(pair.substring(0, idx), "UTF-8") to
                    URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            }
        }.toMap()
    }
}
