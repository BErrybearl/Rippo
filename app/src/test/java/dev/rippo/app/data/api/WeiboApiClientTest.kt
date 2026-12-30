package dev.rippo.app.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class WeiboApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: WeiboApiClient

    private val cookieProvider = object : CookieProvider {
        override fun getCookieHeader(): String = "SUB=mock_sub; XSRF-TOKEN=mock_xsrf"
        override fun getXsrfToken(): String = "mock_xsrf"
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(CookieHeaderInterceptor(cookieProvider, allowLocalhostHttp = true))
            .build()
        val baseUrl = server.url("").toString().trimEnd('/')
        client = WeiboApiClient(
            httpClient = okHttp,
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun readFixture(name: String): String {
        val stream = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("fixtures/$name")
        ) { "Missing fixture: $name" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun fetchSessionConfigSendsAuthHeadersAndParsesResponse() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("m_weibo_config.json")))

        val config = client.fetchSessionConfig()
        assertTrue(config.isLoggedIn)
        assertEquals("100001", config.uid)
        assertEquals("mock_xsrf_token_9988", config.xsrfToken)

        val recorded = server.takeRequest()
        assertEquals("/api/config", recorded.path)
        assertEquals("SUB=mock_sub; XSRF-TOKEN=mock_xsrf", recorded.getHeader("Cookie"))
        assertEquals("mock_xsrf", recorded.getHeader("X-XSRF-TOKEN"))
        assertEquals("XMLHttpRequest", recorded.getHeader("X-Requested-With"))
    }

    @Test
    fun fetchFollowingTimelineAndGroupTimelineUseExpectedEndpoints() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("ajax_friends_timeline.json")))
        server.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("ajax_all_groups.json")))
        server.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("ajax_group_timeline.json")))

        val friendsPage = client.fetchFollowingTimeline(maxId = "5001999")
        assertEquals(1, friendsPage.posts.size)
        assertEquals("Ajax timeline #Compose# post", friendsPage.posts[0].text)
        val req1 = server.takeRequest()
        assertEquals("/ajax/feed/friendstimeline?count=20&max_id=5001999", req1.path)

        val groups = client.fetchGroups()
        assertEquals(4, groups.size)
        val req2 = server.takeRequest()
        assertEquals("/ajax/feed/allGroups?is_new_segment=1&fetch_hot=0", req2.path)

        val groupPage = client.fetchGroupTimeline(groupId = "20001", count = 20)
        assertFalse(groupPage.hasMore)
        assertEquals(1, groupPage.posts.size)
        assertEquals("Group timeline post from tech circle", groupPage.posts[0].text)
        val req3 = server.takeRequest()
        assertEquals("/ajax/feed/groupstimeline?list_id=20001&count=20", req3.path)
    }

    @Test
    fun httpErrorThrowsWeiboApiException() = runTest {
        // 桌面主路与移动回退都 403：校验请求顺序并向上抛出 403。
        server.enqueue(MockResponse().setResponseCode(403).setBody("Forbidden"))
        server.enqueue(MockResponse().setResponseCode(403).setBody("Forbidden"))

        var caught: WeiboApiException? = null
        try {
            client.fetchFollowingTimeline()
        } catch (e: WeiboApiException) {
            caught = e
        }
        assertEquals(403, caught?.httpStatus)
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, caught?.failureKind)
        assertEquals("/ajax/feed/friendstimeline?count=20", server.takeRequest().path)
        assertEquals("/feed/friends", server.takeRequest().path)
    }

    @Test
    fun followingTimelineFallsBackToMobileOnDesktopFailure() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":-100,"msg":"hidden"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("m_weibo_friends.json")))

        val page = client.fetchFollowingTimeline(maxId = "5001")
        assertEquals(3, page.posts.size)

        val desktopReq = server.takeRequest()
        assertEquals("/ajax/feed/friendstimeline?count=20&max_id=5001", desktopReq.path)
        val mobileReq = server.takeRequest()
        assertEquals("/feed/friends?max_id=5001", mobileReq.path)
    }

    @Test
    fun fetchFollowingTimelineMapsCountToBothSources() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":-100,"msg":"hidden"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("m_weibo_friends.json")))

        val page = client.fetchFollowingTimeline(maxId = "77", count = 30)

        assertEquals(3, page.posts.size)
        assertEquals(
            "/ajax/feed/friendstimeline?count=30&max_id=77",
            server.takeRequest().path
        )
        assertEquals(
            "/feed/friends?count=30&max_id=77",
            server.takeRequest().path
        )
    }

    @Test
    fun cancellationWhileDesktopPrimaryRequestIsInFlightIsRethrownWithoutFallback() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("m_weibo_friends.json")))

        val job = async(Dispatchers.IO) { client.fetchFollowingTimeline() }
        assertNotNull("first (desktop) request should arrive", server.takeRequest(2, TimeUnit.SECONDS))
        job.cancel()
        try {
            job.await()
            fail("expected CancellationException from the same call instance")
        } catch (expected: CancellationException) {
            // Rethrown unchanged: not converted to WeiboApiException and no fallback.
        }
        assertNull("no mobile fallback after cancellation", server.takeRequest(500, TimeUnit.MILLISECONDS))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun cancellationWhileMobileFallbackRequestIsInFlightIsRethrown() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":-100,"msg":"hidden"}"""))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val job = async(Dispatchers.IO) { client.fetchFollowingTimeline() }
        val primary = server.takeRequest(2, TimeUnit.SECONDS)
        assertNotNull("desktop primary request should arrive", primary)
        val fallback = server.takeRequest(2, TimeUnit.SECONDS)
        assertNotNull("mobile fallback request should arrive", fallback)
        job.cancel()
        try {
            job.await()
            fail("expected CancellationException from the same call instance")
        } catch (expected: CancellationException) {
            // Rethrown unchanged: not converted to WeiboApiException or swallowed.
        }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun desktopPrimaryRequestCarriesDesktopUserAgentAndReferer() = runTest {
        val captured = mutableListOf<Request>()
        val httpClient = OkHttpClient.Builder()
            .addInterceptor(CookieHeaderInterceptor(cookieProvider))
            .addInterceptor(Interceptor { chain ->
                val request = chain.request()
                captured.add(request)
                val isDesktop = request.url.host == "weibo.com"
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (isDesktop) 403 else 200)
                    .message("fake")
                    .body(
                        (if (isDesktop) "blocked" else readFixture("m_weibo_friends.json"))
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            })
            .build()
        val fakeClient = WeiboApiClient(httpClient = httpClient)

        val page = fakeClient.fetchFollowingTimeline()
        assertEquals(3, page.posts.size)
        assertEquals(2, captured.size)
        assertEquals("weibo.com", captured[0].url.host)
        assertEquals("m.weibo.cn", captured[1].url.host)
        assertEquals(CookieHeaderInterceptor.DEFAULT_DESKTOP_USER_AGENT, captured[0].header("User-Agent"))
        assertEquals(CookieHeaderInterceptor.DEFAULT_MOBILE_USER_AGENT, captured[1].header("User-Agent"))
        assertEquals("https://weibo.com/", captured[0].header("Referer"))
        assertEquals("https://m.weibo.cn/", captured[1].header("Referer"))
    }

    @Test
    fun followingTimelineFallsBackOnDesktopHtmlRiskPage() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("<html>verify</html>")
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("m_weibo_friends.json")))

        val page = client.fetchFollowingTimeline()
        assertEquals(3, page.posts.size)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun followingTimelineSurfacesDesktopErrorWhenBothSourcesFail() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("server error"))
        server.enqueue(MockResponse().setResponseCode(403).setBody("Forbidden"))

        var caught: WeiboApiException? = null
        try {
            client.fetchFollowingTimeline()
        } catch (e: WeiboApiException) {
            caught = e
        }

        // 主路非传输错误优先暴露主路 HTTP 失败。
        assertEquals(500, caught?.httpStatus)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun followingTimelineSurfacesMobileErrorWhenDesktopPrimaryIsOffline() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(MockResponse().setResponseCode(403).setBody("Forbidden"))

        var caught: WeiboApiException? = null
        try {
            client.fetchFollowingTimeline()
        } catch (e: WeiboApiException) {
            caught = e
        }

        // 主路离线（无响应）时，回退路的 403 更具指引性。
        assertEquals(403, caught?.httpStatus)
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, caught?.failureKind)
    }

    @Test
    fun nonWeiboHostsAndPlainHttpNeverReceiveAuthHeaders() = runTest {
        // 1. Plain HTTP against MockWebServer with default allowLocalhostHttp = false
        server.enqueue(MockResponse().setResponseCode(200).setBody(readFixture("m_weibo_config.json")))
        val strictLocalClient = WeiboApiClient(
            httpClient = OkHttpClient.Builder()
                .addInterceptor(CookieHeaderInterceptor(cookieProvider))
                .build(),
            mobileBaseUrl = server.url("").toString().trimEnd('/'),
            webBaseUrl = server.url("").toString().trimEnd('/')
        )
        strictLocalClient.fetchSessionConfig()
        val recordedLocal = server.takeRequest()
        assertNull(recordedLocal.getHeader("Cookie"))
        assertNull(recordedLocal.getHeader("X-XSRF-TOKEN"))

        // 2. Host allowlist & HTTPS checks without live network calls
        var capturedRequest: Request? = null
        val inspectClient = OkHttpClient.Builder()
            .addInterceptor(CookieHeaderInterceptor(cookieProvider))
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedRequest = req
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val blockedUrls = listOf(
            "http://m.weibo.cn/api/config",
            "http://weibo.com/ajax/feed/allGroups",
            "https://evil.example.com/collect",
            "https://weibo.com.evil.example/collect",
            "https://notweibo.com/collect",
            "https://weibo.cn/collect",
            "https://passport.weibo.cn/sso/login",
            "https://wx1.sinaimg.cn/large/a.jpg",
            // #194 NB3 / V6.2: only exact official API hosts are allowlisted (api.weibo.com added for group chat).
            "https://open.weibo.com/2/statuses/home_timeline.json",
            "https://h5.weibo.cn/profile"
        )
        for (url in blockedUrls) {
            inspectClient.newCall(Request.Builder().url(url).build()).execute().close()
            assertNull("Expected no Cookie header for $url", capturedRequest?.header("Cookie"))
            assertNull("Expected no X-XSRF-TOKEN header for $url", capturedRequest?.header("X-XSRF-TOKEN"))
        }

        val allowedUrls = listOf(
            "https://weibo.com/ajax/feed/allGroups",
            "https://m.weibo.cn/api/config",
            "https://www.weibo.com/ajax/feed/allGroups",
            "https://api.weibo.com/webim/groupchat/query_messages.json"
        )
        for (url in allowedUrls) {
            inspectClient.newCall(Request.Builder().url(url).build()).execute().close()
            assertEquals(
                "Expected Cookie header for $url",
                "SUB=mock_sub; XSRF-TOKEN=mock_xsrf",
                capturedRequest?.header("Cookie")
            )
            assertEquals(
                "Expected X-XSRF-TOKEN header for $url",
                "mock_xsrf",
                capturedRequest?.header("X-XSRF-TOKEN")
            )
        }
    }
}
