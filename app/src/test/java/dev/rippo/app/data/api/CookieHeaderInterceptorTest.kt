package dev.rippo.app.data.api

import dev.rippo.app.media.WeiboMediaHeaderInterceptor
import dev.rippo.app.media.createWeiboMediaOkHttpClient
import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CookieHeaderInterceptorTest {

    private class RecordingProvider(
        private val byHost: Map<String, Pair<String, String>>
    ) : CookieProvider {
        val absorbed = mutableListOf<Triple<String, List<String>, String?>>()
        override fun getCookieHeader(): String = "SUB=legacy_sub"
        override fun getXsrfToken(): String = "legacy_xsrf"
        override fun getCookieHeaderFor(host: String, path: String?, secure: Boolean): String? =
            byHost[host]?.first
        override fun getXsrfTokenFor(host: String): String? = byHost[host]?.second
        override fun absorbSetCookies(host: String, setCookieHeaders: List<String>, requestPath: String?) {
            absorbed.add(Triple(host, setCookieHeaders, requestPath))
        }
    }

    private class Capture(private val interceptor: CookieHeaderInterceptor) {
        var lastRequest: Request? = null
        val client: OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                lastRequest = req
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        fun get(url: String, referer: String? = null): Request {
            lastRequest = null
            val builder = Request.Builder().url(url)
            if (referer != null) builder.header("Referer", referer)
            client.newCall(builder.build()).execute().close()
            return requireNotNull(lastRequest)
        }
    }

    private val provider = RecordingProvider(
        mapOf(
            "m.weibo.cn" to ("SUB=cn_sub; XSRF-TOKEN=cn_tok" to "cn_tok"),
            "weibo.com" to ("SUB=com_sub; XSRF-TOKEN=com_tok" to "com_tok")
        )
    )

    @Test
    fun mobileHostGetsCnCookiesMobileUaPwaAndReferer() {
        val capture = Capture(CookieHeaderInterceptor(provider))
        val req = capture.get("https://m.weibo.cn/feed/friends")
        assertEquals("SUB=cn_sub; XSRF-TOKEN=cn_tok", req.header("Cookie"))
        assertEquals("cn_tok", req.header("X-XSRF-TOKEN"))
        assertEquals(CookieHeaderInterceptor.DEFAULT_MOBILE_USER_AGENT, req.header("User-Agent"))
        assertEquals("https://m.weibo.cn/", req.header("Referer"))
        assertEquals("XMLHttpRequest", req.header("X-Requested-With"))
        assertEquals("1", req.header("MWeibo-Pwa"))
    }

    @Test
    fun desktopHostGetsComCookiesDesktopUaAndNoPwa() {
        val capture = Capture(CookieHeaderInterceptor(provider))
        val req = capture.get("https://weibo.com/ajax/feed/friendstimeline")
        assertEquals("SUB=com_sub; XSRF-TOKEN=com_tok", req.header("Cookie"))
        assertEquals("com_tok", req.header("X-XSRF-TOKEN"))
        assertEquals(CookieHeaderInterceptor.DEFAULT_DESKTOP_USER_AGENT, req.header("User-Agent"))
        assertTrue(req.header("User-Agent").orEmpty().contains("Windows"))
        assertEquals("https://weibo.com/", req.header("Referer"))
        assertEquals("XMLHttpRequest", req.header("X-Requested-With"))
        assertNull(req.header("MWeibo-Pwa"))
    }

    @Test
    fun explicitRefererIsPreservedWhileDefaultRefererIsStillInjected() {
        val capture = Capture(CookieHeaderInterceptor(provider))

        val fav = capture.get("https://weibo.com/ajax/statuses/createFavorites", "https://weibo.com/fav")
        assertEquals("https://weibo.com/fav", fav.header("Referer"))
        assertEquals("com_tok", fav.header("X-XSRF-TOKEN"))

        val mobileWrite = capture.get("https://m.weibo.cn/api/statuses/update", "https://m.weibo.cn/p/index")
        assertEquals("https://m.weibo.cn/p/index", mobileWrite.header("Referer"))

        val defaultDesktop = capture.get("https://weibo.com/ajax/feed/friendstimeline")
        assertEquals("https://weibo.com/", defaultDesktop.header("Referer"))

        val defaultMobile = capture.get("https://m.weibo.cn/feed/friends")
        assertEquals("https://m.weibo.cn/", defaultMobile.header("Referer"))

        val blankReferer = capture.get("https://weibo.com/ajax/feed/friendstimeline", "   ")
        assertEquals("https://weibo.com/", blankReferer.header("Referer"))
    }

    @Test
    fun mediaHostsGetOnlyRefererAndUaNeverSessionCookie() {
        val capture = Capture(CookieHeaderInterceptor(provider))
        for (url in listOf("https://wx1.sinaimg.cn/large/a.jpg", "https://f.video.weibocdn.com/v.mp4")) {
            val req = capture.get(url)
            assertNull("no cookie for $url", req.header("Cookie"))
            assertNull("no xsrf for $url", req.header("X-XSRF-TOKEN"))
            assertEquals("https://weibo.com/", req.header("Referer"))
            assertEquals(CookieHeaderInterceptor.DEFAULT_DESKTOP_USER_AGENT, req.header("User-Agent"))
        }
    }

    @Test
    fun nonOfficialAndPassportAndPlainHttpGetNoAuthHeaders() {
        val capture = Capture(CookieHeaderInterceptor(provider))
        for (url in listOf(
            "https://evil.example.com/collect",
            "https://passport.weibo.cn/sso/login",
            "https://passport.sina.cn/sso/crossdomain",
            "http://m.weibo.cn/api/config",
            "https://weibo.com.evil.example/collect"
        )) {
            val req = capture.get(url)
            assertNull("no cookie for $url", req.header("Cookie"))
            assertNull("no xsrf for $url", req.header("X-XSRF-TOKEN"))
            assertNull("no pwa for $url", req.header("MWeibo-Pwa"))
        }
    }

    @Test
    fun onlyExactOfficialApiHostsReceiveSessionCookies() {
        val exactProvider = RecordingProvider(
            mapOf(
                "www.weibo.com" to ("SUB=www_sub; XSRF-TOKEN=www_tok" to "www_tok"),
                "api.weibo.com" to ("SUB=api_sub" to "api_tok"),
                "open.weibo.com" to ("SUB=open_sub" to "open_tok"),
                "sub.m.weibo.cn" to ("SUB=sub_sub" to "sub_tok")
            )
        )
        val capture = Capture(CookieHeaderInterceptor(exactProvider))
        val wwwReq = capture.get("https://www.weibo.com/ajax/feed/friendstimeline")
        assertEquals("SUB=www_sub; XSRF-TOKEN=www_tok", wwwReq.header("Cookie"))
        assertEquals("www_tok", wwwReq.header("X-XSRF-TOKEN"))
        // V6.2: api.weibo.com is required for Weibo webim group chat and uses DESKTOP headers.
        val apiReq = capture.get("https://api.weibo.com/webim/groupchat/query_messages.json")
        assertEquals("SUB=api_sub", apiReq.header("Cookie"))
        assertEquals("api_tok", apiReq.header("X-XSRF-TOKEN"))
        assertEquals(CookieHeaderInterceptor.DEFAULT_DESKTOP_USER_AGENT, apiReq.header("User-Agent"))
        assertNull(apiReq.header("MWeibo-Pwa"))
        for (url in listOf("https://open.weibo.com/ajax/x", "https://sub.m.weibo.cn/feed")) {
            val req = capture.get(url)
            assertNull("no cookie for $url", req.header("Cookie"))
            assertNull("no xsrf for $url", req.header("X-XSRF-TOKEN"))
        }
    }

    @Test
    fun manualRedirectAbsorbsSetCookiePerHopAndRecomputesHeaders() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(302)
                    .setHeader("Location", "/final")
                    .addHeader("Set-Cookie", "SUB=rotated_sub; Path=/")
                    .addHeader("Set-Cookie", "XSRF-TOKEN=rotated_tok; Path=/")
            )
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

            val recording = RecordingProvider(mapOf("127.0.0.1" to ("SUB=old_sub" to "old_tok")))
            val client = CookieHeaderInterceptor.newOkHttpClient(recording, allowLocalhostHttp = true)
            val base = server.url("").toString()
            val response = client.newCall(Request.Builder().url("${base}start").build()).execute()
            assertEquals(200, response.code)
            response.close()

            assertEquals(2, server.requestCount)
            val first = server.takeRequest()
            assertEquals("/start", first.path)
            assertEquals(1, recording.absorbed.size)
            assertEquals(
                listOf("SUB=rotated_sub; Path=/", "XSRF-TOKEN=rotated_tok; Path=/"),
                recording.absorbed[0].second
            )
            assertEquals("/start", recording.absorbed[0].third)
            val second = server.takeRequest()
            assertEquals("/final", second.path)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun redirectsAreCappedAtFiveHops() {
        val server = MockWebServer()
        server.start()
        try {
            repeat(6) { index ->
                server.enqueue(
                    MockResponse().setResponseCode(302).setHeader("Location", "/hop${index + 1}")
                )
            }
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

            val client = CookieHeaderInterceptor.newOkHttpClient(
                RecordingProvider(emptyMap()), allowLocalhostHttp = true
            )
            val response = client.newCall(
                Request.Builder().url(server.url("/start").toString()).build()
            ).execute()
            assertEquals(302, response.code)
            response.close()

            // Initial request + exactly 5 followed hops; the 6th redirect is not followed.
            assertEquals(6, server.requestCount)
            val paths = (0 until 6).map { server.takeRequest().path }
            assertEquals(listOf("/start", "/hop1", "/hop2", "/hop3", "/hop4", "/hop5"), paths)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun redirectToNonOfficialHttpsHostIsNotFollowed() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(302)
                    .setHeader("Location", "https://evil.example.com/steal")
            )
            val client = CookieHeaderInterceptor.newOkHttpClient(
                RecordingProvider(emptyMap()), allowLocalhostHttp = true
            )
            val response = client.newCall(
                Request.Builder().url(server.url("/start").toString()).build()
            ).execute()
            assertEquals(302, response.code)
            response.close()
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun sharedHttpBaseClientsExposeExplicitTimeoutsAndAreReusedByAllCallers() {
        val authBase = RippoHttpClients.authBaseClient()
        assertEquals(15_000, authBase.connectTimeoutMillis)
        assertEquals(20_000, authBase.readTimeoutMillis)
        assertEquals(15_000, authBase.writeTimeoutMillis)
        assertEquals(30_000, authBase.callTimeoutMillis)
        assertFalse(authBase.followRedirects)
        assertFalse(authBase.followSslRedirects)
        assertTrue(authBase.interceptors.none { it is CookieHeaderInterceptor })

        // CookieHeaderInterceptor.newOkHttpClient 从认证基底派生：共享连接池/Dispatcher，
        // 继承显式超时，并挂上每个实例自己的 Cookie 拦截器。
        val cookieClient = CookieHeaderInterceptor.newOkHttpClient(provider)
        assertTrue(cookieClient.interceptors.any { it is CookieHeaderInterceptor })
        assertFalse(cookieClient.followRedirects)
        assertFalse(cookieClient.followSslRedirects)
        assertSame(authBase.connectionPool, cookieClient.connectionPool)
        assertSame(authBase.dispatcher, cookieClient.dispatcher)
        assertEquals(15_000, cookieClient.connectTimeoutMillis)
        assertEquals(20_000, cookieClient.readTimeoutMillis)
        assertEquals(30_000, cookieClient.callTimeoutMillis)

        // ALC 续期客户端保留 10s 收紧超时，但仍复用认证基底的连接池/Dispatcher。
        val alcClient = AlcSilentRenewal.defaultHttpClient()
        assertSame(authBase.connectionPool, alcClient.connectionPool)
        assertSame(authBase.dispatcher, alcClient.dispatcher)
        assertEquals(AlcSilentRenewal.REQUEST_TIMEOUT_MS, alcClient.connectTimeoutMillis.toLong())
        assertEquals(AlcSilentRenewal.REQUEST_TIMEOUT_MS, alcClient.readTimeoutMillis.toLong())
        assertEquals(AlcSilentRenewal.REQUEST_TIMEOUT_MS, alcClient.callTimeoutMillis.toLong())
        assertFalse(alcClient.followRedirects)
        assertFalse(alcClient.followSslRedirects)

        // 登录候选校验客户端同样派生自认证基底，继承 15/20/30s 超时。
        val verifierClient = WeiboLoginVerifier.defaultHttpClient()
        assertSame(authBase.connectionPool, verifierClient.connectionPool)
        assertSame(authBase.dispatcher, verifierClient.dispatcher)
        assertEquals(15_000, verifierClient.connectTimeoutMillis)
        assertEquals(20_000, verifierClient.readTimeoutMillis)
        assertEquals(30_000, verifierClient.callTimeoutMillis)
        assertFalse(verifierClient.followRedirects)
        assertFalse(verifierClient.followSslRedirects)

        // 媒体客户端独立于认证基底：NO_COOKIES + 媒体拦截器，但复用媒体基底连接池/Dispatcher。
        val mediaBaseClient = RippoHttpClients.mediaBaseClient()
        assertTrue(mediaBaseClient.cookieJar === CookieJar.NO_COOKIES)
        assertFalse(mediaBaseClient.followRedirects)
        assertFalse(mediaBaseClient.followSslRedirects)
        assertEquals(15_000, mediaBaseClient.connectTimeoutMillis)
        assertEquals(20_000, mediaBaseClient.readTimeoutMillis)
        assertEquals(30_000, mediaBaseClient.callTimeoutMillis)

        val mediaClient = createWeiboMediaOkHttpClient()
        assertTrue(mediaClient.cookieJar === CookieJar.NO_COOKIES)
        assertTrue(mediaClient.interceptors.any { it is WeiboMediaHeaderInterceptor })
        assertFalse(mediaClient.followRedirects)
        assertFalse(mediaClient.followSslRedirects)
        assertSame(mediaBaseClient.connectionPool, mediaClient.connectionPool)
        assertSame(mediaBaseClient.dispatcher, mediaClient.dispatcher)
        assertEquals(15_000, mediaClient.connectTimeoutMillis)
        assertEquals(20_000, mediaClient.readTimeoutMillis)
        assertEquals(30_000, mediaClient.callTimeoutMillis)
    }
}
