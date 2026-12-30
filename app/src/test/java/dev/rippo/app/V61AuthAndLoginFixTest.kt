package dev.rippo.app

import dev.rippo.app.data.api.AlcSilentRenewal
import dev.rippo.app.data.api.CookieHeaderInterceptor
import dev.rippo.app.data.api.SessionHeartbeat
import dev.rippo.app.data.api.WeiboDtoParser
import dev.rippo.app.data.api.WeiboLoginCookies
import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.auth.CAPTURE_URL_PASSPORT_WEIBO_CN
import dev.rippo.app.ui.auth.WeiboLoginPolicy
import dev.rippo.app.ui.auth.WeiboLoginPolicy.NavigationDecision
import dev.rippo.app.ui.auth.harvestWeiboLoginCandidate
import dev.rippo.app.ui.auth.shouldTriggerAutoCapture
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V6.1 regressions:
 * - P1 #1: Mid-renewal / mid-heartbeat account switch (`switchUid`) cookie isolation.
 * - P1 #2: Host-only `passport.weibo.com` `SUB` aligned with `canLendSiblingAuth` in `hasValidSession()`.
 * - P2: Broad non-official domain (`Domain=.com`) dropped in `absorbRestoreSetCookies`.
 * - P2: `WeiboDtoParser` single-object `pic.livephoto` without `fid` falls back to `nestedLiveMap["#0"]` at `index > 0`.
 * - Login WebView URL policy (`sinaweibo://` / `weibo://`, SSO/captcha/Geetest allow, evil reject), cookie harvesting & auto-capture trigger.
 */
class V61AuthAndLoginFixTest {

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

    private fun newStore(
        onSubInvalidated: (String) -> Unit = {},
    ): SecureCookieStore = SecureCookieStore(
        storage = InMemoryStorage(),
        cipher = PlainCipher(),
        nowMs = { 1_700_000_000_000L },
        onSubInvalidated = onSubInvalidated,
    )

    private fun seedTwoAccounts(store: SecureCookieStore) {
        store.saveEntries(
            "100001",
            listOf(
                CookieEntry("ALC", "alc_a", domain = ".sina.com.cn", path = "/"),
                CookieEntry("ALF", "alf_a", domain = ".sina.com.cn", path = "/"),
                CookieEntry("SUBP", "subp_a", domain = ".sina.com.cn", path = "/"),
            ),
        )
        store.saveEntries(
            "100002",
            listOf(
                CookieEntry("SUB", "sub_b", domain = ".weibo.cn", path = "/"),
                CookieEntry("ALC", "alc_b", domain = ".sina.com.cn", path = "/"),
                CookieEntry("SUBP", "subp_b", domain = ".sina.com.cn", path = "/"),
            ),
        )
    }

    // ---- P1 #1: Mid-renewal / mid-heartbeat account switch isolation ----

    @Test
    fun absorbRestoreSetCookiesForUidDropsCookiesAfterSwitchUid() {
        val store = newStore()
        seedTwoAccounts(store)
        assertTrue(store.switchUid("100001"))

        // Account switched from A -> B before A's restore Set-Cookie arrives.
        assertTrue(store.switchUid("100002"))
        val absorbed = store.absorbRestoreSetCookiesForUid(
            expectedUid = "100001",
            host = "passport.weibo.com",
            setCookieHeaders = listOf(
                "SUB=sub_a_from_inflight; Domain=.weibo.com; Path=/",
                "ALC=alc_a_from_inflight; Domain=.sina.com.cn; Path=/",
            ),
            requestPath = "/sso/v2/login",
        )
        assertEquals(0, absorbed)
        assertEquals("100002", store.getUid())
        assertTrue(store.entries().none { it.value.contains("from_inflight") })
        assertTrue(store.entries().any { it.name == "SUB" && it.value == "sub_b" })
        assertTrue(store.entries().any { it.name == "ALC" && it.value == "alc_b" })
    }

    @Test
    fun absorbSetCookiesForUidDropsCookiesAndSkipsInvalidationAfterSwitchUid() {
        val invalidated = mutableListOf<String>()
        val store = newStore(onSubInvalidated = { invalidated += it })
        seedTwoAccounts(store)
        assertTrue(store.switchUid("100001"))

        // Simulate switching to Account B before Account A's response arrives.
        assertTrue(store.switchUid("100002"))
        val absorbed = store.absorbSetCookiesForUid(
            expectedUid = "100001",
            host = "m.weibo.cn",
            setCookieHeaders = listOf(
                "SUB=deleted; Domain=.weibo.cn; Path=/",
                "SUBP=subp_a_inflight; Domain=.weibo.cn; Path=/",
            ),
            requestPath = "/api/config",
        )
        assertFalse(absorbed)
        assertTrue(invalidated.isEmpty())
        assertEquals("100002", store.getUid())
        assertTrue(store.entries().any { it.name == "SUB" && it.value == "sub_b" })
        assertTrue(store.entries().none { it.value == "subp_a_inflight" })
    }

    @Test
    fun alcSilentRenewalSwitchUidMidFlightNeverContaminatesAccountB() = runTest {
        val store = newStore()
        seedTwoAccounts(store)
        assertTrue(store.switchUid("100001"))

        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when {
                    path == "/" -> MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "text/html")
                        .setBody("<html>home</html>")
                    path == "/api/config" -> MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/json")
                        .setBody("""{"ok":1,"data":{"login":false,"uid":"","st":""}}""")
                    path == "/visitor/visitor" -> MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "text/html")
                        .setBody("""<script>var request_id = "req999"; cb=visitor_gray_callback&ver=20250916</script>""")
                    path == "/visitor/genvisitor2" -> MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "application/javascript")
                        .setBody("""visitor_gray_callback({"retcode":20000000,"data":{"alt":"alt_a"}})""")
                    path == "/sso/v2/login" -> {
                        // Switch active account to B right before A's final Set-Cookie response returns.
                        store.switchUid("100002")
                        MockResponse().setResponseCode(200)
                            .addHeader("Set-Cookie", "SUB=sub_a_leaked; Path=/")
                            .addHeader("Set-Cookie", "ALC=alc_a_leaked; Path=/")
                            .setBody("ok")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val baseUrl = server.url("").toString().trimEnd('/')
            val heartbeat = SessionHeartbeat(
                httpClient = OkHttpClient(),
                cookieStore = store,
                mobileBaseUrl = baseUrl,
            )
            val renewal = AlcSilentRenewal(
                heartbeat = heartbeat,
                cookieStore = store,
                passportBaseUrl = baseUrl,
                allowLocalhostHttp = true,
            )

            val result = renewal.renew()
            assertFalse(result.success)
            assertEquals("100002", store.getUid())
            assertTrue(store.entries().none { it.value.contains("leaked") })
            assertTrue(store.entries().any { it.name == "SUB" && it.value == "sub_b" })
            assertTrue(store.entries().any { it.name == "ALC" && it.value == "alc_b" })
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun sessionHeartbeatSwitchUidMidFlightNeverWritesAccountAXsrfOrCookiesToAccountB() = runTest {
        val store = newStore()
        seedTwoAccounts(store)
        assertTrue(store.switchUid("100001"))

        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.requestUrl?.encodedPath) {
                    "/" -> MockResponse().setResponseCode(200)
                        .setHeader("Content-Type", "text/html")
                        .setBody("<html>home</html>")
                    "/api/config" -> {
                        // Simulate account switch while Account A's /api/config is in flight.
                        store.switchUid("100002")
                        MockResponse().setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .addHeader("Set-Cookie", "SUB=sub_a_stale; Domain=.weibo.cn; Path=/")
                            .setBody("""{"ok":1,"data":{"login":true,"uid":"100001","st":"st_a_stale"}}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val heartbeat = SessionHeartbeat(
                httpClient = OkHttpClient(),
                cookieStore = store,
                mobileBaseUrl = server.url("").toString().trimEnd('/'),
            )
            val result = heartbeat.check(force = true)
            assertFalse(result.success)
            assertEquals("100002", store.getUid())
            assertNull(store.getXsrfTokenFor("m.weibo.cn"))
            assertTrue(store.entries().none { it.value == "sub_a_stale" })
            assertTrue(store.entries().any { it.name == "SUB" && it.value == "sub_b" })
        } finally {
            server.shutdown()
        }
    }

    // ---- P1 #2: Host-only passport.weibo.com SUB vs hasValidSession() ----

    @Test
    fun hostOnlyPassportWeiboComSubCountsAsValidSessionAlignedWithSiblingFill() {
        val store = newStore()
        store.saveEntries(
            "100001",
            listOf(CookieEntry("SUB", "passport_host_sub", domain = "passport.weibo.com", path = "/")),
        )
        assertTrue(store.hasValidSession())
        assertTrue(requireNotNull(store.headerFor("m.weibo.cn", "/", true)).contains("SUB=passport_host_sub"))

        // Deleted marker must not count as valid session.
        store.saveEntries(
            "100001",
            listOf(CookieEntry("SUB", "deleted", domain = "passport.weibo.com", path = "/")),
        )
        assertFalse(store.hasValidSession())

        // Sina SSO domain SUB still cannot be lent and must not count as valid session.
        store.saveEntries(
            "100001",
            listOf(CookieEntry("SUB", "sina_sub", domain = ".sina.com.cn", path = "/")),
        )
        assertFalse(store.hasValidSession())
    }

    // ---- P2: Overly broad Domain=.com dropped in production ----

    @Test
    fun absorbRestoreSetCookiesDropsOverlyBroadDotComDomainInProduction() {
        val store = newStore()
        store.saveEntries(
            "100001",
            listOf(
                CookieEntry("SUB", "orig_sub", domain = ".weibo.com", path = "/"),
                CookieEntry("ALC", "orig_alc", domain = ".sina.com.cn", path = "/"),
            ),
        )

        val prodAbsorbed = store.absorbRestoreSetCookies(
            host = "passport.weibo.com",
            setCookieHeaders = listOf("SUB=evil_broad; Domain=.com; Path=/"),
            requestPath = "/sso/v2/login",
            allowLocalhost = false,
        )
        assertEquals(0, prodAbsorbed)
        assertTrue(store.entries().none { it.value == "evil_broad" })
        assertTrue(store.entries().any { it.name == "SUB" && it.domain == ".weibo.com" && it.value == "orig_sub" })

        // Even with allowLocalhost = true, Domain=.com is NOT a loopback host and must be dropped.
        val localBroadAbsorbed = store.absorbRestoreSetCookies(
            host = "passport.weibo.com",
            setCookieHeaders = listOf("SUB=evil_broad_2; Domain=.com; Path=/"),
            requestPath = "/sso/v2/login",
            allowLocalhost = true,
        )
        assertEquals(0, localBroadAbsorbed)
        assertTrue(store.entries().none { it.value == "evil_broad_2" })

        // Loopback host-only cookies still rewrite cleanly when allowLocalhost = true.
        val loopbackAbsorbed = store.absorbRestoreSetCookies(
            host = "localhost",
            setCookieHeaders = listOf("SUB=local_new_sub; Path=/"),
            requestPath = "/sso/v2/login",
            allowLocalhost = true,
        )
        assertEquals(1, loopbackAbsorbed)
        assertTrue(store.entries().any { it.name == "SUB" && it.domain == ".weibo.com" && it.value == "local_new_sub" })
    }

    // ---- P2: WeiboDtoParser nestedLiveMap["#0"] fallback ----

    @Test
    fun weiboDtoParserFallsBackToNestedLiveMapZeroWhenSingleObjectHasNoFidAtIndexGreaterThanZero() {
        val parser = WeiboDtoParser()
        val json = """
            {
              "ok": 1,
              "data": {
                "statuses": [
                  {
                    "idstr": "900001",
                    "text": "mixed post",
                    "user": { "id": 100001, "screen_name": "tester" },
                    "pics": [
                      {
                        "pid": "pic_0",
                        "url": "https://wx1.sinaimg.cn/orj360/pic_0.jpg",
                        "large": { "url": "https://wx1.sinaimg.cn/large/pic_0.jpg" }
                      },
                      {
                        "pid": "pic_1",
                        "url": "https://wx1.sinaimg.cn/orj360/pic_1.jpg",
                        "large": { "url": "https://wx1.sinaimg.cn/large/pic_1.jpg" },
                        "livephoto": { "video": "https://video.weibo.com/live_index1.mp4" }
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val page = parser.parseMobileFriendsTimeline(json)
        assertEquals(1, page.posts.size)
        val media = page.posts.first().media
        assertEquals(2, media.size)
        assertEquals(MediaType.IMAGE, media[0].type)
        assertNull(media[0].liveVideoUrl)
        assertEquals(MediaType.LIVE_PHOTO, media[1].type)
        assertEquals("https://video.weibo.com/live_index1.mp4", media[1].liveVideoUrl)
    }

    @Test
    fun weiboDtoParserDoesNotMisbindSingleObjectLivePhotoWithMismatchedFid() {
        val parser = WeiboDtoParser()
        val json = """
            {
              "ok": 1,
              "data": {
                "statuses": [
                  {
                    "idstr": "900002",
                    "text": "fid mismatch",
                    "user": { "id": 100001, "screen_name": "tester" },
                    "pics": [
                      {
                        "pid": "pic_0",
                        "url": "https://wx1.sinaimg.cn/orj360/pic_0.jpg"
                      },
                      {
                        "pid": "pic_1",
                        "fid": "fid_actual",
                        "url": "https://wx1.sinaimg.cn/orj360/pic_1.jpg",
                        "livephoto": { "fid": "fid_other", "video": "https://video.weibo.com/wrong.mp4" }
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val page = parser.parseMobileFriendsTimeline(json)
        val media = page.posts.first().media
        assertEquals(2, media.size)
        assertEquals(MediaType.IMAGE, media[1].type)
        assertNull(media[1].liveVideoUrl)
    }

    // ---- LoginScreen URL policy & cookie harvesting ----

    @Test
    fun loginNavigationPolicyInterceptsAppSchemesAllowsOfficialSsoCaptchaAndBlocksEvil() {
        // App-launch schemes silently intercepted (no ERR_UNKNOWN_URL_SCHEME freeze).
        listOf(
            "sinaweibo://detail?id=123",
            "weibo://login",
            "SINAWEIBO://gotohome",
        ).forEach { url ->
            assertEquals(url, NavigationDecision.IGNORE_APP_SCHEME, WeiboLoginPolicy.decideNavigationUrl(url))
            assertTrue(url, WeiboLoginPolicy.isAppLaunchScheme(url))
        }

        // Official SSO + captcha + Geetest HTTPS URLs allowed natively inside WebView.
        listOf(
            "https://passport.weibo.cn/signin/login?entry=mweibo",
            "https://login.sina.com.cn/sso/v2/crossdomain",
            "https://passport.weibo.com/sso/v2/login",
            "https://passport.sina.cn/sso/crossdomain",
            "https://m.weibo.cn/",
            "https://captcha.weibo.com/verify",
            "https://security.weibo.com/captcha/show",
            "https://api.geetest.com/get.php",
            "https://gcaptcha4.geetest.com/load",
            "https://t.sinajs.cn/captcha.js",
        ).forEach { url ->
            assertEquals(url, NavigationDecision.ALLOW_IN_WEBVIEW, WeiboLoginPolicy.decideNavigationUrl(url))
        }

        // Evil / lookalike / insecure / non-443 / userinfo URLs must go external.
        listOf(
            "https://passport.weibo.cn.evil.com/",
            "https://evil.com/geetest.com",
            "https://notweibo.com/",
            "http://captcha.weibo.com/",
            "https://captcha.weibo.com:8443/",
            "https://m.weibo.cn@evil.com/",
        ).forEach { url ->
            assertEquals(url, NavigationDecision.OPEN_EXTERNAL, WeiboLoginPolicy.decideNavigationUrl(url))
        }

        // Non-http(s) / malformed schemes remain rejected.
        listOf(
            "javascript:alert(1)",
            "intent://m.weibo.cn/#Intent;scheme=https;end",
            "weixin://dl/chat",
            "data:text/html,<script>1</script>",
        ).forEach { url ->
            assertEquals(url, NavigationDecision.REJECT, WeiboLoginPolicy.decideNavigationUrl(url))
        }

        // Cookie capture allowlist must stay strictly narrow (never widened to captcha/Geetest).
        assertFalse(WeiboLoginPolicy.canCaptureCookie("https://api.geetest.com/", isForMainFrame = true))
        assertFalse(WeiboLoginPolicy.canCaptureCookie("https://captcha.weibo.com/", isForMainFrame = true))
        assertFalse(WeiboLoginPolicy.canCaptureCookie("https://passport.weibo.cn/signin/login", isForMainFrame = true))
        assertTrue(shouldTriggerAutoCapture("https://m.weibo.cn/", isForMainFrame = true, alreadySubmitted = false))
        assertFalse(shouldTriggerAutoCapture("https://m.weibo.cn/", isForMainFrame = true, alreadySubmitted = true))
        assertFalse(shouldTriggerAutoCapture("https://m.weibo.cn/", isForMainFrame = false, alreadySubmitted = false))
    }

    @Test
    fun harvestWeiboLoginCandidateCollectsPassportWeiboCnAndFiltersNoise() {
        val jar = mapOf(
            WeiboLoginCookies.CAPTURE_URL_WEIBO_CN to "NOISE=abc; SUBP=cn_subp",
            CAPTURE_URL_PASSPORT_WEIBO_CN to "SUB=passport_cn_sub; ALC=cn_alc; NOISE2=def",
            WeiboLoginCookies.CAPTURE_URL_WEIBO_COM to "SUB=com_sub; TRACK=xyz",
            WeiboLoginCookies.CAPTURE_URL_PASSPORT_WEIBO to "SUB=ignored_sso_sub; ALF=pw_alf",
            WeiboLoginCookies.CAPTURE_URL_LOGIN_SINA to "SUBP=sina_subp; ALC=sina_alc; OTHER=1",
        )
        val candidate = harvestWeiboLoginCandidate { url -> jar[url] }
        assertTrue(candidate.hasAnySub())
        val cn = requireNotNull(candidate.cnCookieHeader)
        assertTrue(cn.contains("SUB=passport_cn_sub"))
        assertTrue(cn.contains("SUBP=cn_subp"))
        assertTrue(cn.contains("ALC=cn_alc"))
        assertFalse(cn.contains("NOISE"))

        val com = requireNotNull(candidate.comCookieHeader)
        assertTrue(com.contains("SUB=com_sub"))
        assertFalse(com.contains("TRACK"))

        val sso = requireNotNull(candidate.sinaCookieHeader)
        assertTrue(sso.contains("ALC=sina_alc"))
        assertTrue(sso.contains("ALF=pw_alf"))
        assertTrue(sso.contains("SUBP=sina_subp"))
        assertFalse(sso.contains("ignored_sso_sub"))
        assertFalse(sso.contains("OTHER"))

        // m.weibo.cn SUB wins over passport.weibo.cn SUB when both are present.
        val preferCn = harvestWeiboLoginCandidate { url ->
            when (url) {
                WeiboLoginCookies.CAPTURE_URL_WEIBO_CN -> "SUB=main_cn_sub"
                CAPTURE_URL_PASSPORT_WEIBO_CN -> "SUB=passport_cn_sub; ALC=extra_alc"
                else -> null
            }
        }
        val preferCnHeader = requireNotNull(preferCn.cnCookieHeader)
        assertTrue(preferCnHeader.contains("SUB=main_cn_sub"))
        assertFalse(preferCnHeader.contains("passport_cn_sub"))
        assertTrue(preferCnHeader.contains("ALC=extra_alc"))

        // Verify CookieHeaderInterceptor default UA constant is a standard mobile Chrome UA without WebView `; wv)`.
        assertTrue(CookieHeaderInterceptor.DEFAULT_MOBILE_USER_AGENT.contains("Chrome/"))
        assertFalse(CookieHeaderInterceptor.DEFAULT_MOBILE_USER_AGENT.contains("; wv)"))
    }
}
