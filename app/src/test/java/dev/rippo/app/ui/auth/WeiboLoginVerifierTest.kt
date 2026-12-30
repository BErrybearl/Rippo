package dev.rippo.app.ui.auth

import dev.rippo.app.data.api.WeiboCookieCandidate
import dev.rippo.app.data.api.WeiboLoginCookies
import dev.rippo.app.data.api.WeiboLoginFailureKind
import dev.rippo.app.data.api.WeiboLoginVerificationException
import dev.rippo.app.data.api.WeiboLoginVerifier
import dev.rippo.app.data.api.WeiboVerifiedProfile
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class WeiboLoginVerifierTest {

    private lateinit var server: MockWebServer
    private lateinit var verifier: WeiboLoginVerifier

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        verifier = WeiboLoginVerifier(
            configUrl = server.url("/api/config").toString(),
            profileUrlForUid = { uid -> server.url("/ajax/profile/info?uid=$uid").toString() },
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun candidate(cnSub: String = "cn-sub", comSub: String? = null): WeiboCookieCandidate =
        WeiboLoginCookies.buildCandidate(
            cnHeader = "SUB=$cnSub; SUBP=cn-subp",
            comHeader = comSub?.let { "SUB=$it; SUBP=com-subp; XSRF-TOKEN=com-st" },
        )

    private fun jsonResponse(body: String, code: Int = 200): MockResponse =
        MockResponse()
            .setResponseCode(code)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    private suspend fun expectFailureKind(
        block: suspend () -> Unit,
    ): WeiboLoginFailureKind {
        return try {
            block()
            fail("期望抛出 WeiboLoginVerificationException")
            WeiboLoginFailureKind.UNKNOWN
        } catch (e: WeiboLoginVerificationException) {
            e.kind
        }
    }

    @Test
    fun validConfigUidVerifiesAndFetchesRealProfile() = runTest {
        server.enqueue(
            jsonResponse("""{"ok":1,"data":{"login":true,"uid":"12345","st":"st-token-1"}}""")
        )
        server.enqueue(
            jsonResponse(
                """{"ok":1,"data":{"user":{"id":"12345","screen_name":"测试昵称",""" +
                    """"avatar_hd":"http://wx1.sinaimg.cn/a.jpg","friends_count":321,"followers_count":"4321"}}}"""
            )
        )

        val profile = verifier.verifyCandidate(candidate(cnSub = "cn-sub", comSub = "com-sub"))

        assertEquals("12345", profile.uid)
        assertEquals("测试昵称", profile.screenName)
        assertEquals("https://wx1.sinaimg.cn/a.jpg", profile.avatarUrl)
        assertEquals(321L, profile.followCount)
        assertEquals(4321L, profile.followerCount)
        assertEquals("st-token-1", profile.xsrfToken)

        val configRequest = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)) {
            "未收到 /api/config 请求"
        }
        assertTrue(configRequest.path.orEmpty().startsWith("/api/config"))
        assertTrue(configRequest.getHeader("Cookie").orEmpty().contains("SUB=cn-sub"))
        assertEquals("1", configRequest.getHeader("MWeibo-Pwa"))

        val profileRequest = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)) {
            "未收到资料请求"
        }
        assertTrue(profileRequest.path.orEmpty().contains("uid=12345"))
        assertTrue(profileRequest.getHeader("Cookie").orEmpty().contains("SUB=com-sub"))
        assertEquals("com-st", profileRequest.getHeader("X-XSRF-TOKEN"))
    }

    @Test
    fun profileFetchFailureDoesNotRejectVerifiedLogin() = runTest {
        server.enqueue(
            jsonResponse("""{"ok":1,"data":{"login":true,"uid":"12345","st":"st-token-1"}}""")
        )
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))

        val profile = verifier.verifyCandidate(candidate())

        assertEquals("12345", profile.uid)
        assertNull(profile.screenName)
        assertEquals("", profile.avatarUrl)
        assertNull(profile.followCount)
        assertNull(profile.followerCount)
        assertEquals("st-token-1", profile.xsrfToken)
    }

    @Test
    fun profileOfDifferentUidIsIgnored() = runTest {
        server.enqueue(
            jsonResponse("""{"ok":1,"data":{"login":true,"uid":"12345","st":"st"}}""")
        )
        server.enqueue(
            jsonResponse(
                """{"ok":1,"data":{"user":{"id":"99999","screen_name":"他人昵称","friends_count":1,"followers_count":2}}}"""
            )
        )

        val profile = verifier.verifyCandidate(candidate())

        assertEquals("12345", profile.uid)
        assertNull(profile.screenName)
        assertNull(profile.followCount)
    }

    @Test
    fun nonOkConfigIsRejected() = runTest {
        server.enqueue(jsonResponse("""{"ok":0,"data":{"login":false,"uid":""}}"""))
        val kind = expectFailureKind { verifier.verifyCandidate(candidate()) }
        assertEquals(WeiboLoginFailureKind.REJECTED, kind)
    }

    @Test
    fun blankUidIsRejectedEvenWhenOk() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"login":true,"uid":"","st":"st"}}"""))
        val kind = expectFailureKind { verifier.verifyCandidate(candidate()) }
        assertEquals(WeiboLoginFailureKind.REJECTED, kind)
    }

    @Test
    fun loginFalseIsRejectedEvenWithUid() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"login":false,"uid":"12345","st":"st"}}"""))
        val kind = expectFailureKind { verifier.verifyCandidate(candidate()) }
        assertEquals(WeiboLoginFailureKind.REJECTED, kind)
    }

    @Test
    fun numericUidIsAcceptedAsString() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"login":true,"uid":67890,"st":"st"}}"""))
        server.enqueue(MockResponse().setResponseCode(500))
        val profile = verifier.verifyCandidate(candidate())
        assertEquals("67890", profile.uid)
    }

    @Test
    fun riskStatusCodesMapToRiskKind() = runTest {
        server.enqueue(MockResponse().setResponseCode(418).setBody("<html>risk</html>"))
        assertEquals(
            WeiboLoginFailureKind.RISK_OR_CAPTCHA,
            expectFailureKind { verifier.verifyCandidate(candidate()) },
        )
        server.enqueue(MockResponse().setResponseCode(432).setBody("<html>risk</html>"))
        assertEquals(
            WeiboLoginFailureKind.RISK_OR_CAPTCHA,
            expectFailureKind { verifier.verifyCandidate(candidate()) },
        )
    }

    @Test
    fun rateLimitedAndServerStatusesMapToTheirKinds() = runTest {
        server.enqueue(MockResponse().setResponseCode(429))
        assertEquals(
            WeiboLoginFailureKind.RATE_LIMITED,
            expectFailureKind { verifier.verifyCandidate(candidate()) },
        )
        server.enqueue(MockResponse().setResponseCode(503))
        assertEquals(
            WeiboLoginFailureKind.SERVER,
            expectFailureKind { verifier.verifyCandidate(candidate()) },
        )
    }

    @Test
    fun htmlBodyOn200IsParseErrorNotSuccess() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("<html><body>login page</body></html>")
        )
        val kind = expectFailureKind { verifier.verifyCandidate(candidate()) }
        assertEquals(WeiboLoginFailureKind.PARSE_ERROR, kind)
    }

    @Test
    fun missingSubFailsWithoutAnyHttpCall() = runTest {
        val kind = expectFailureKind {
            verifier.verifyCandidate(WeiboCookieCandidate(cnCookieHeader = "SUBP=only-subp"))
        }
        assertEquals(WeiboLoginFailureKind.MISSING_SUB, kind)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun comOnlyCandidateIsUsedForConfigVerification() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"login":true,"uid":"222","st":"st"}}"""))
        server.enqueue(MockResponse().setResponseCode(404))

        val profile = verifier.verifyCandidate(
            WeiboCookieCandidate(comCookieHeader = "SUB=com-only-sub")
        )

        assertEquals("222", profile.uid)
        val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)) {
            "未收到 /api/config 请求"
        }
        assertTrue(request.getHeader("Cookie").orEmpty().contains("SUB=com-only-sub"))
    }

    @Test
    fun verifiedProfileToStringRedactsXsrfToken() {
        val profile = WeiboVerifiedProfile(
            uid = "12345",
            screenName = "测试昵称",
            xsrfToken = "secret-xsrf-token",
        )
        val rendered = profile.toString()
        assertFalse(rendered.contains("secret-xsrf-token"))
        assertTrue(rendered.contains("<redacted>"))
        assertTrue(rendered.contains("12345"))
    }
}
