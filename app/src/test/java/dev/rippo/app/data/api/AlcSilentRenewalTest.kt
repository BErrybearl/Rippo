package dev.rippo.app.data.api

import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * P1-1 受控 ALC 静默续期（AlcSilentRenewal）：
 * 心跳优先 → 无有效 SUB 且有 ALC 时走 visitor → genvisitor2 → sso/v2/login?source=visitor_restore。
 * 全部用 MockWebServer 注入，不联网真实站点。
 */
class AlcSilentRenewalTest {

    private class InMemoryStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun clear() { map.clear() }
    }

    private class PlainCipher : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain
        override fun decrypt(cipher: ByteArray): ByteArray = cipher
    }

    private var now = 1_700_000_000_000L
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

    private fun storeWithAlcOnly(uid: String = "100001"): SecureCookieStore {
        val store = SecureCookieStore(InMemoryStorage(), PlainCipher(), nowMs = { now })
        store.saveEntries(
            uid,
            listOf(
                CookieEntry("ALC", "alc_secret", domain = ".sina.com.cn", path = "/"),
                CookieEntry("ALF", "alf_secret", domain = ".sina.com.cn", path = "/"),
                CookieEntry("SUBP", "subp_secret", domain = ".sina.com.cn", path = "/"),
            ),
        )
        return store
    }

    private fun storeWithValidSubAndAlc(uid: String = "100001"): SecureCookieStore {
        val store = SecureCookieStore(InMemoryStorage(), PlainCipher(), nowMs = { now })
        store.saveEntries(
            uid,
            listOf(
                CookieEntry("SUB", "site_sub", domain = ".weibo.cn", path = "/"),
                CookieEntry("ALC", "alc_secret", domain = ".sina.com.cn", path = "/"),
            ),
        )
        return store
    }

    private fun heartbeatFor(store: SecureCookieStore): SessionHeartbeat = SessionHeartbeat(
        httpClient = CookieHeaderInterceptor.newOkHttpClient(store, allowLocalhostHttp = true),
        cookieStore = store,
        mobileBaseUrl = server.url("").toString().trimEnd('/'),
        nowMs = { now },
    )

    private fun renewalFor(store: SecureCookieStore): AlcSilentRenewal = AlcSilentRenewal(
        heartbeat = heartbeatFor(store),
        cookieStore = store,
        passportBaseUrl = server.url("").toString().trimEnd('/'),
        allowLocalhostHttp = true,
        nowMs = { now },
    )

    private fun configJson(uid: String, st: String): String =
        """{"ok":1,"data":{"login":true,"uid":"$uid","st":"$st"}}"""

    private fun notLoggedInConfigJson(): String =
        """{"ok":1,"data":{"login":false,"uid":"","st":""}}"""

    private fun enqueueHomeHtml() {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("<html>home</html>")
        )
    }

    private fun enqueueConfig(body: String) {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(body)
        )
    }

    @Test
    fun alcRestoreSuccessAbsorbsControlledCookiesAndVerifiesUid() = runTest {
        val store = storeWithAlcOnly()
        assertFalse(store.hasValidSession())
        assertTrue(store.hasAlc())
        val renewal = renewalFor(store)

        // 1) 心跳快检失败（/ 正常 HTML，/api/config 未登录）
        enqueueHomeHtml()
        enqueueConfig(notLoggedInConfigJson())
        // 2) visitor 页面：含 request_id 与回调版本
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody(
                    """<html><script>var request_id = "req12345"; var u = "x?cb=visitor_gray_callback&ver=20250916";</script></html>"""
                )
        )
        // 3) genvisitor2：返回一次性 alt 恢复票据（JSONP）
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "application/javascript")
                .setBody("""visitor_gray_callback({"retcode":20000000,"data":{"alt":"alt_ticket_1"}})""")
        )
        // 4) sso/v2/login?source=visitor_restore：Set-Cookie 只应吸收受控四字段
        server.enqueue(
            MockResponse().setResponseCode(200)
                .addHeader("Set-Cookie", "SUB=new_sub; Path=/")
                .addHeader("Set-Cookie", "SUBP=new_subp; Path=/")
                .addHeader("Set-Cookie", "ALF=new_alf; Path=/")
                .addHeader("Set-Cookie", "ALC=new_alc; Path=/")
                .addHeader("Set-Cookie", "XSRF-TOKEN=must_not_absorb; Path=/")
                .addHeader("Set-Cookie", "EVIL=noise; Path=/")
                .setBody("ok")
        )
        // 5) 恢复后 /api/config 复核 uid 并刷新 st
        enqueueHomeHtml()
        enqueueConfig(configJson("100001", "renewed_st"))

        val result = renewal.renew()

        assertTrue(result.success)
        assertEquals("100001", result.uid)
        assertEquals("renewed_st", result.xsrfToken)
        assertEquals("renewed_st", store.getXsrfTokenFor("m.weibo.cn"))

        // 受控吸收：四字段进入，XSRF-TOKEN / 任意字段被拒。
        val cookies = store.getCookies()
        assertEquals("new_sub", cookies["SUB"])
        assertEquals("new_subp", cookies["SUBP"])
        assertEquals("new_alf", cookies["ALF"])
        assertEquals("new_alc", cookies["ALC"])
        assertTrue(store.entries().none { it.value == "must_not_absorb" })
        assertTrue(store.entries().none { it.name == "EVIL" })
        assertTrue(store.hasAlc())
        assertEquals("100001", store.getUid())

        assertEquals(7, server.requestCount)
        val r1 = server.takeRequest()
        assertEquals("/", r1.requestUrl?.encodedPath)
        val r2 = server.takeRequest()
        assertEquals("/api/config", r2.requestUrl?.encodedPath)

        val visitor = server.takeRequest()
        assertEquals("GET", visitor.method)
        assertEquals("/visitor/visitor", visitor.requestUrl?.encodedPath)
        assertEquals("miniblog", visitor.requestUrl?.queryParameter("entry"))
        assertEquals("enter", visitor.requestUrl?.queryParameter("a"))
        assertEquals("https://weibo.com/", visitor.requestUrl?.queryParameter("url"))
        assertEquals("weibo.com", visitor.requestUrl?.queryParameter("domain"))
        val visitorCookie = visitor.getHeader("Cookie").orEmpty()
        assertTrue(visitorCookie.contains("ALC=alc_secret"))
        assertTrue(visitorCookie.contains("ALF=alf_secret"))
        assertTrue(visitorCookie.contains("SUBP=subp_secret"))
        // 只带受控三字段：绝不带站点 SUB / XSRF。
        assertFalse(visitorCookie.split("; ").any { it.startsWith("SUB=") })
        assertFalse(visitorCookie.contains("XSRF"))

        val gen = server.takeRequest()
        assertEquals("POST", gen.method)
        assertEquals("/visitor/genvisitor2", gen.requestUrl?.encodedPath)
        val genBody = gen.body.readUtf8()
        assertTrue(genBody.contains("cb=visitor_gray_callback"))
        assertTrue(genBody.contains("request_id=req12345"))
        assertTrue(genBody.contains("ver=20250916"))
        assertTrue(gen.getHeader("Content-Type").orEmpty().startsWith("application/x-www-form-urlencoded"))

        val login = server.takeRequest()
        assertEquals("/sso/v2/login", login.requestUrl?.encodedPath)
        assertEquals("visitor_restore", login.requestUrl?.queryParameter("source"))
        assertEquals("alt_ticket_1", login.requestUrl?.queryParameter("alt"))
        assertEquals("3", login.requestUrl?.queryParameter("type"))

        assertEquals("/", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("/api/config", server.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun validSubUsesExistingHeartbeatAndNeverStartsAlcRestore() = runTest {
        val store = storeWithValidSubAndAlc()
        val renewal = renewalFor(store)

        enqueueHomeHtml()
        enqueueConfig(configJson("100001", "fresh_st"))

        val result = renewal.renew()
        assertTrue(result.success)
        assertEquals("fresh_st", result.xsrfToken)
        assertEquals(2, server.requestCount)
        assertEquals("/", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("/api/config", server.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun validSubHeartbeatFailureDoesNotBurnAlcRestore() = runTest {
        val store = storeWithValidSubAndAlc()
        val before = store.entries().toSet()
        val renewal = renewalFor(store)
        enqueueHomeHtml()
        server.enqueue(
            MockResponse().setResponseCode(418)
                .setHeader("Content-Type", "text/html")
                .setBody("<html>risk</html>")
        )

        val result = renewal.renew()
        assertFalse(result.success)
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, result.failureKind)
        assertEquals(2, server.requestCount)
        assertEquals(before, store.entries().toSet())
    }

    @Test
    fun alcRestoreParseFailureIsAttributedAndNeverClearsStore() = runTest {
        val store = storeWithAlcOnly()
        val before = store.entries().toSet()
        val renewal = renewalFor(store)

        enqueueHomeHtml()
        enqueueConfig(notLoggedInConfigJson())
        // visitor 页面改版：没有 request_id → 只归因，不清任何凭据。
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("<html>no request id here</html>")
        )

        val result = renewal.renew()
        assertFalse(result.success)
        assertEquals(OnlineFailureKind.PARSE_ERROR, result.failureKind)
        assertEquals(3, server.requestCount)
        assertEquals(before, store.entries().toSet())
        assertTrue(store.hasAlc())
        assertEquals("100001", store.getUid())
        assertFalse(store.hasValidSession())
    }

    @Test
    fun alcRestoreTicketFailureIsAttributedAndNeverClearsStore() = runTest {
        val store = storeWithAlcOnly()
        val before = store.entries().toSet()
        val renewal = renewalFor(store)

        enqueueHomeHtml()
        enqueueConfig(notLoggedInConfigJson())
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("""<script>var request_id = "req777"; cb=visitor_gray_callback&ver=20250916</script>""")
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""visitor_gray_callback({"retcode":100000,"data":{}})""")
        )

        val result = renewal.renew()
        assertFalse(result.success)
        assertEquals(OnlineFailureKind.NEED_LOGIN, result.failureKind)
        assertEquals(4, server.requestCount)
        assertEquals(before, store.entries().toSet())
        assertTrue(store.hasAlc())
        assertEquals("100001", store.getUid())
    }

    @Test
    fun noAlcStillOnlyUsesHeartbeatAndNeverAttemptsRestore() = runTest {
        val store = SecureCookieStore(InMemoryStorage(), PlainCipher(), nowMs = { now })
        store.saveEntries(
            "100001",
            listOf(CookieEntry("SUBP", "subp_only", domain = ".sina.com.cn", path = "/")),
        )
        assertFalse(store.hasAlc())
        val renewal = renewalFor(store)

        enqueueHomeHtml()
        enqueueConfig(notLoggedInConfigJson())

        val result = renewal.renew()
        assertFalse(result.success)
        assertEquals(OnlineFailureKind.NEED_LOGIN, result.failureKind)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun alcRestoreRejectsNonOfficialRedirectTargetAndStopsWithoutClearing() = runTest {
        val store = storeWithAlcOnly()
        val before = store.entries().toSet()
        val renewal = renewalFor(store)

        enqueueHomeHtml()
        enqueueConfig(notLoggedInConfigJson())
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("""<script>var request_id = "req888"; cb=visitor_gray_callback&ver=20250916</script>""")
        )
        // genvisitor2 成功拿到 alt，但 sso 登录跳转到非官方域：必须拒绝。
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""visitor_gray_callback({"retcode":20000000,"data":{"alt":"alt_bad"}})""")
        )
        server.enqueue(
            MockResponse().setResponseCode(302)
                .setHeader("Location", "https://evil.example.com/steal")
        )

        val result = renewal.renew()
        assertFalse(result.success)
        assertEquals(5, server.requestCount)
        assertEquals(before, store.entries().toSet())
        // 未跟随到第三方域（没有该域名请求可记录：仍在同一个 MockWebServer，只计数）。
        assertFalse(result.toString().contains("alt_bad"))
    }
}
