package dev.rippo.app.media

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Connection
import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WeiboMediaHeadersTest {

    @Test
    fun isWeiboCdnHost_matchesSubdomainsAndBareRootsOnly() {
        assertTrue(WeiboMediaHeaders.isWeiboCdnHost("wx1.sinaimg.cn"))
        assertTrue(WeiboMediaHeaders.isWeiboCdnHost("sinaimg.cn"))
        assertTrue(WeiboMediaHeaders.isWeiboCdnHost("WX2.WEIBOCDN.COM"))
        assertTrue(WeiboMediaHeaders.isWeiboCdnHost("img.weibocdn.com."))
        assertTrue(WeiboMediaHeaders.isWeiboCdnHost("a.b.sinaimg.cn"))

        assertFalse(WeiboMediaHeaders.isWeiboCdnHost("evilsinaimg.cn"))
        assertFalse(WeiboMediaHeaders.isWeiboCdnHost("sinaimg.cn.evil.com"))
        assertFalse(WeiboMediaHeaders.isWeiboCdnHost("weibo.com"))
        assertFalse(WeiboMediaHeaders.isWeiboCdnHost("m.weibo.cn"))
        assertFalse(WeiboMediaHeaders.isWeiboCdnHost(""))
        assertFalse(WeiboMediaHeaders.isWeiboCdnHost(null))
    }

    @Test
    fun hostOf_extractsHostPastSchemeUserinfoAndPort() {
        assertEquals("wx1.sinaimg.cn", WeiboMediaHeaders.hostOf("https://wx1.sinaimg.cn/a/b.jpg"))
        assertEquals("img.weibocdn.com", WeiboMediaHeaders.hostOf("http://user@img.weibocdn.com:8080/a.jpg"))
        assertEquals("example.com", WeiboMediaHeaders.hostOf("https://example.com?x=1"))
        assertEquals("", WeiboMediaHeaders.hostOf("https:///a.jpg"))
        assertEquals("", WeiboMediaHeaders.hostOf(null))
        // 协议相对 URL 同样能取主机
        assertEquals("wx1.sinaimg.cn", WeiboMediaHeaders.hostOf("//wx1.sinaimg.cn/a.jpg"))
    }

    @Test
    fun headersFor_cdnGetsRefererAndUserAgent_withoutCookie() {
        val headers = WeiboMediaHeaders.headersFor("https://wx1.sinaimg.cn/large/abc.jpg")
        assertEquals("https://weibo.com/", headers["Referer"])
        assertEquals(WeiboMediaHeaders.USER_AGENT, headers["User-Agent"])
        assertFalse(headers.containsKey("Cookie"))
        assertFalse(headers.containsKey("X-XSRF-TOKEN"))

        val other = WeiboMediaHeaders.headersFor("https://example.com/pic.jpg")
        assertTrue(other.isEmpty())
        assertTrue(WeiboMediaHeaders.headersFor(null).isEmpty())
        assertTrue(WeiboMediaHeaders.headersFor("").isEmpty())
    }

    @Test
    fun upgradeToHttps_onlyUpgradesCdnHttpLinks() {
        assertEquals(
            "https://wx1.sinaimg.cn/large/abc.jpg?x=1",
            WeiboMediaHeaders.upgradeToHttps("http://wx1.sinaimg.cn/large/abc.jpg?x=1"),
        )
        assertEquals(
            "https://img.weibocdn.com/a/b.mp4",
            WeiboMediaHeaders.upgradeToHttps("HTTP://img.weibocdn.com/a/b.mp4"),
        )
        // 协议相对 // 链在 CDN 域升为 https:
        assertEquals(
            "https://wx1.sinaimg.cn/a.jpg",
            WeiboMediaHeaders.upgradeToHttps("//wx1.sinaimg.cn/a.jpg"),
        )
        assertEquals(
            "//example.com/a.jpg",
            WeiboMediaHeaders.upgradeToHttps("//example.com/a.jpg"),
        )
        // https 链不变
        assertEquals(
            "https://wx1.sinaimg.cn/a.jpg",
            WeiboMediaHeaders.upgradeToHttps("https://wx1.sinaimg.cn/a.jpg"),
        )
        // 非 CDN 的 http 链原样（本地 MockWebServer 等不受影响）
        assertEquals(
            "http://127.0.0.1:1234/media/1.jpg",
            WeiboMediaHeaders.upgradeToHttps("http://127.0.0.1:1234/media/1.jpg"),
        )
        assertEquals(
            "http://example.com/a.jpg",
            WeiboMediaHeaders.upgradeToHttps("http://example.com/a.jpg"),
        )
        assertEquals("", WeiboMediaHeaders.upgradeToHttps(""))
    }

    @Test
    fun interceptor_addsRefererUpgradesSchemeAndStripsSessionHeadersForCdn() {
        val original = Request.Builder()
            .url("http://wx1.sinaimg.cn/large/abc.jpg")
            .header("Cookie", "SUB=should-not-leak")
            .header("X-XSRF-TOKEN", "should-not-leak")
            .build()

        val proceeded = interceptWith(original)

        assertEquals("https", proceeded.url.scheme)
        assertEquals("https://weibo.com/", proceeded.header("Referer"))
        assertEquals(WeiboMediaHeaders.USER_AGENT, proceeded.header("User-Agent"))
        assertNull(proceeded.header("Cookie"))
        assertNull(proceeded.header("X-XSRF-TOKEN"))
    }

    @Test
    fun interceptor_nonCdnGetsNoRefererButStillStripsCookie() {
        val original = Request.Builder()
            .url("https://example.com/pic.jpg")
            .header("Cookie", "SUB=should-not-leak")
            .build()

        val proceeded = interceptWith(original)

        assertNull(proceeded.header("Referer"))
        assertNull(proceeded.header("Cookie"))
        assertEquals("https", proceeded.url.scheme)
    }

    @Test
    fun createWeiboMediaOkHttpClient_usesNoCookieJarAndMediaInterceptor() {
        val client = createWeiboMediaOkHttpClient()
        assertTrue(client.cookieJar === CookieJar.NO_COOKIES)
        // 应用层拦截器（不是网络层；网络层改 scheme 会让真实 OkHttp 抛异常）
        assertTrue(client.interceptors.any { it is WeiboMediaHeaderInterceptor })
        assertFalse(client.networkInterceptors.any { it is WeiboMediaHeaderInterceptor })
        // 自动重定向关闭：改由拦截器手动受控跟随（至多 5 跳）
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
    }

    /**
     * 假 Chain 多跳：重定向跳必须按新目标主机重判——跳到另一 CDN 时升级
     * http 并补 Referer；跳到非 CDN 时剥掉 Referer / Cookie。
     */
    @Test
    fun interceptor_redirectHopReJudgesHeadersAndUpgrades() {
        val cdnStart = Request.Builder()
            .url("https://wx1.sinaimg.cn/a.jpg")
            .header("Cookie", "SUB=should-not-leak")
            .build()
        val toOtherCdn = interceptSequence(
            cdnStart,
            listOf(302 to "http://img.weibocdn.com/b.jpg", 200 to null),
        )
        assertEquals(2, toOtherCdn.size)
        assertEquals("https://weibo.com/", toOtherCdn[0].header("Referer"))
        assertEquals("https", toOtherCdn[1].url.scheme)
        assertEquals("img.weibocdn.com", toOtherCdn[1].url.host)
        assertEquals("https://weibo.com/", toOtherCdn[1].header("Referer"))
        assertNull(toOtherCdn[1].header("Cookie"))

        val toNonCdn = interceptSequence(
            cdnStart,
            listOf(302 to "https://example.com/x.jpg", 200 to null),
        )
        assertNull(toNonCdn[1].header("Referer"))
        assertNull(toNonCdn[1].header("Cookie"))
        assertNull(toNonCdn[1].header("X-XSRF-TOKEN"))
    }

    /**
     * 真实 OkHttpClient + MockWebServer：http 首跳（回环非 CDN 不升级）遇 302
     * 后手动跟随到最终资源，两跳都不带 Cookie / XSRF / Referer。
     */
    @Test
    fun realClient_follows302ManuallyWithoutLeakingHeaders() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/final.jpg"))
            server.enqueue(MockResponse().setResponseCode(200).setBody("img-bytes"))
            val request = Request.Builder()
                .url(server.url("/start.jpg"))
                .header("Cookie", "SUB=should-not-leak")
                .header("X-XSRF-TOKEN", "should-not-leak")
                .get()
                .build()

            val body = createWeiboMediaOkHttpClient().newCall(request).execute().use { resp ->
                assertEquals(200, resp.code)
                resp.body?.string()
            }

            assertEquals("img-bytes", body)
            assertEquals(2, server.requestCount)
            val firstHop = server.takeRequest()
            val secondHop = server.takeRequest()
            assertEquals("/start.jpg", firstHop.path)
            assertEquals("/final.jpg", secondHop.path)
            listOf(firstHop, secondHop).forEach { recorded ->
                assertNull(recorded.getHeader("Cookie"))
                assertNull(recorded.getHeader("X-XSRF-TOKEN"))
                // 127.0.0.1 非 CDN：不注 Referer，也不升级 scheme（仍为明文回环）
                assertNull(recorded.getHeader("Referer"))
            }
        } finally {
            server.shutdown()
        }
    }

    /** 重定向成环时至多跟随 5 跳后抛 IOException（共 6 次真实请求），不无限跟随。 */
    @Test
    fun realClient_tooManyRedirectsFails() {
        val server = MockWebServer()
        server.start()
        try {
            repeat(10) {
                server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/loop.jpg"))
            }
            val request = Request.Builder().url(server.url("/loop.jpg")).get().build()

            assertThrows(IOException::class.java) {
                createWeiboMediaOkHttpClient().newCall(request).execute()
            }
            assertEquals(1 + WeiboMediaHeaderInterceptor.MAX_REDIRECTS, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    private fun interceptWith(request: Request): Request {
        var captured: Request? = null
        val chain = object : Interceptor.Chain {
            override fun request(): Request = request

            override fun proceed(request: Request): Response {
                captured = request
                return Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .build()
            }

            override fun connection(): Connection? = null
            override fun call(): Call = throw UnsupportedOperationException("not used in test")
            override fun connectTimeoutMillis(): Int = 0
            override fun readTimeoutMillis(): Int = 0
            override fun writeTimeoutMillis(): Int = 0
            override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
            override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
            override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        }
        WeiboMediaHeaderInterceptor().intercept(chain)
        return requireNotNull(captured)
    }

    /** 按 (状态码, Location?) 序列回放的假 Chain，捕获拦截器逐跳发出的每个 Request。 */
    private fun interceptSequence(
        request: Request,
        steps: List<Pair<Int, String?>>,
    ): List<Request> {
        val captured = mutableListOf<Request>()
        var index = 0
        val chain = object : Interceptor.Chain {
            override fun request(): Request = request

            override fun proceed(request: Request): Response {
                captured += request
                val (code, location) = steps[index++]
                return Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("step-$code")
                    .body("x".toResponseBody(null))
                    .apply { if (location != null) header("Location", location) }
                    .build()
            }

            override fun connection(): Connection? = null
            override fun call(): Call = throw UnsupportedOperationException("not used in test")
            override fun connectTimeoutMillis(): Int = 0
            override fun readTimeoutMillis(): Int = 0
            override fun writeTimeoutMillis(): Int = 0
            override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
            override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
            override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        }
        WeiboMediaHeaderInterceptor().intercept(chain)
        return captured
    }
}
