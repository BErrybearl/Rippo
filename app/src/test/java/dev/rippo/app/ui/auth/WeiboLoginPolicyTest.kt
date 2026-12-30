package dev.rippo.app.ui.auth

import dev.rippo.app.ui.auth.WeiboLoginPolicy.UrlDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeiboLoginPolicyTest {

    // ---- 四段实测 SSO 回跳正例 ----

    @Test
    fun fourHopSsoChainIsAllowedInWebView() {
        val hops = listOf(
            "https://login.sina.com.cn/sso/v2/crossdomain",
            "https://passport.sina.cn/sso/crossdomain",
            "https://passport.weibo.cn/sso/crossdomain",
            "https://m.weibo.cn/",
        )
        hops.forEach { url ->
            assertEquals(url, UrlDecision.ALLOW_IN_WEBVIEW, WeiboLoginPolicy.decideUrl(url))
        }
    }

    @Test
    fun ssoIntermediateHopsAreLoginIntermediatePagesButLandingIsNot() {
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage("https://login.sina.com.cn/sso/v2/crossdomain"))
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage("https://passport.sina.cn/sso/crossdomain"))
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage("https://passport.weibo.cn/sso/crossdomain"))
        assertFalse(WeiboLoginPolicy.isLoginIntermediatePage("https://m.weibo.cn/"))
    }

    @Test
    fun landingPageCanCaptureCookieOnlyOnMainFrame() {
        assertTrue(WeiboLoginPolicy.canCaptureCookie("https://m.weibo.cn/", isForMainFrame = true))
        assertTrue(WeiboLoginPolicy.canCaptureCookie("https://weibo.com/u/100001", isForMainFrame = true))
        assertFalse(WeiboLoginPolicy.canCaptureCookie("https://m.weibo.cn/", isForMainFrame = false))
    }

    @Test
    fun loginEntryUrlIsIntermediatePage() {
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage(WeiboLoginPolicy.LOGIN_URL))
        assertEquals(
            UrlDecision.ALLOW_IN_WEBVIEW,
            WeiboLoginPolicy.decideUrl(WeiboLoginPolicy.LOGIN_URL),
        )
        assertFalse(
            WeiboLoginPolicy.canCaptureCookie(
                WeiboLoginPolicy.LOGIN_URL,
                isForMainFrame = true,
            )
        )
    }

    // ---- 白名单负例：evil 子域 / 相似后缀 ----

    @Test
    fun evilSubdomainAndSuffixLookalikesGoExternal() {
        val evilUrls = listOf(
            "https://passport.weibo.cn.evil.com/signin/login",
            "https://m.weibo.cn.evil.com/",
            "https://weibo.com.evil.com/",
            "https://sub.m.weibo.cn/",
            "https://fakem.weibo.cn/",
            "https://weibo.cn.evil-example.com/",
            "https://notweibo.com/",
            "https://m.weibo.cn./",
        )
        evilUrls.forEach { url ->
            assertEquals(url, UrlDecision.OPEN_EXTERNAL, WeiboLoginPolicy.decideUrl(url))
        }
    }

    @Test
    fun allEightWhitelistedHostsAreAllowedOverHttps() {
        WeiboLoginPolicy.ALLOWED_HOSTS.forEach { host ->
            assertEquals(
                host,
                UrlDecision.ALLOW_IN_WEBVIEW,
                WeiboLoginPolicy.decideUrl("https://$host/"),
            )
        }
        assertEquals(8, WeiboLoginPolicy.ALLOWED_HOSTS.size)
    }

    // ---- 协议 / 端口 / userinfo 负例 ----

    @Test
    fun plainHttpGoesExternalEvenForWhitelistedHost() {
        assertEquals(
            UrlDecision.OPEN_EXTERNAL,
            WeiboLoginPolicy.decideUrl("http://m.weibo.cn/"),
        )
        assertEquals(
            UrlDecision.OPEN_EXTERNAL,
            WeiboLoginPolicy.decideUrl("http://passport.weibo.cn/signin/login"),
        )
    }

    @Test
    fun nonDefaultPortGoesExternalButExplicit443IsAllowed() {
        assertEquals(
            UrlDecision.OPEN_EXTERNAL,
            WeiboLoginPolicy.decideUrl("https://m.weibo.cn:8443/"),
        )
        assertEquals(
            UrlDecision.OPEN_EXTERNAL,
            WeiboLoginPolicy.decideUrl("https://m.weibo.cn:4433/api/config"),
        )
        assertEquals(
            UrlDecision.ALLOW_IN_WEBVIEW,
            WeiboLoginPolicy.decideUrl("https://m.weibo.cn:443/"),
        )
        assertEquals(
            UrlDecision.OPEN_EXTERNAL,
            WeiboLoginPolicy.decideUrl("https://m.weibo.cn:notaport/"),
        )
    }

    @Test
    fun userinfoUrlsGoExternal() {
        assertEquals(
            UrlDecision.OPEN_EXTERNAL,
            WeiboLoginPolicy.decideUrl("https://user@m.weibo.cn/"),
        )
        assertEquals(
            UrlDecision.OPEN_EXTERNAL,
            WeiboLoginPolicy.decideUrl("https://user:pass@m.weibo.cn/"),
        )
        // 看似官方主机但 userinfo 冒充官方子域的也必须拦截在 WebView 外。
        assertEquals(
            UrlDecision.OPEN_EXTERNAL,
            WeiboLoginPolicy.decideUrl("https://m.weibo.cn@evil.com/"),
        )
    }

    @Test
    fun schemeAndHostCaseAreNormalized() {
        assertEquals(
            UrlDecision.ALLOW_IN_WEBVIEW,
            WeiboLoginPolicy.decideUrl("HTTPS://M.WEIBO.CN/"),
        )
        assertEquals(
            UrlDecision.ALLOW_IN_WEBVIEW,
            WeiboLoginPolicy.decideUrl("https://Passport.Weibo.CN/sso/crossdomain"),
        )
    }

    // ---- 非 http(s) 与畸形 URL 一律拒绝 ----

    @Test
    fun nonHttpSchemesAreRejected() {
        val rejected = listOf(
            "javascript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "file:///etc/hosts",
            "intent://m.weibo.cn/#Intent;scheme=https;end",
            "weixin://dl/chat",
            "alipays://platformapi/startapp",
            "tel:10086",
        )
        rejected.forEach { url ->
            assertEquals(url, UrlDecision.REJECT, WeiboLoginPolicy.decideUrl(url))
        }
    }

    @Test
    fun malformedAndControlCharUrlsAreRejected() {
        assertEquals(UrlDecision.REJECT, WeiboLoginPolicy.decideUrl(null))
        assertEquals(UrlDecision.REJECT, WeiboLoginPolicy.decideUrl(""))
        assertEquals(UrlDecision.REJECT, WeiboLoginPolicy.decideUrl("m.weibo.cn/"))
        assertEquals(UrlDecision.REJECT, WeiboLoginPolicy.decideUrl("//m.weibo.cn/"))
        assertEquals(UrlDecision.REJECT, WeiboLoginPolicy.decideUrl("https://m.weibo.cn/\nhttps://evil.com/"))
        assertEquals(UrlDecision.REJECT, WeiboLoginPolicy.decideUrl("https://m.weibo.cn/abc def"))
        assertEquals(UrlDecision.REJECT, WeiboLoginPolicy.decideUrl("https:\\\\m.weibo.cn\\"))
        assertEquals(UrlDecision.REJECT, WeiboLoginPolicy.decideUrl("https://"))
    }

    // ---- 登录中间页判定 ----

    @Test
    fun intermediateMarkersInHostOrPathAreDetected() {
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage("https://passport.weibo.com/"))
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage("https://m.weibo.cn/login"))
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage("https://weibo.com/signin"))
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage("https://weibo.cn/signup"))
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage("https://m.weibo.cn/register/step"))
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage("https://m.weibo.cn/SignIn/Login"))
    }

    @Test
    fun queryMarkersDoNotMakeLandingPageIntermediate() {
        // 仅 query 带 login 字样、host/path 干净的落地页仍可捕获。
        val url = "https://m.weibo.cn/?next=login"
        assertFalse(WeiboLoginPolicy.isLoginIntermediatePage(url))
        assertTrue(WeiboLoginPolicy.canCaptureCookie(url, isForMainFrame = true))
    }

    @Test
    fun unparseableUrlIsTreatedAsIntermediateFailClosed() {
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage(null))
        assertTrue(WeiboLoginPolicy.isLoginIntermediatePage("not a url"))
        assertFalse(WeiboLoginPolicy.canCaptureCookie("https://evil.com/", isForMainFrame = true))
        assertFalse(WeiboLoginPolicy.canCaptureCookie(null, isForMainFrame = true))
    }

    @Test
    fun loginUrlConstantCarriesMweiboEntry() {
        assertEquals(
            "https://passport.weibo.cn/signin/login?entry=mweibo",
            WeiboLoginPolicy.LOGIN_URL,
        )
    }
}
