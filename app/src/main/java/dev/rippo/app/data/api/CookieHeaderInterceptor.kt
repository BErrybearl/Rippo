package dev.rippo.app.data.api

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Provides session cookies and XSRF token for Weibo HTTP requests.
 *
 * Legacy providers only implement [getCookieHeader]/[getXsrfToken]; the
 * per-host methods default to those. [SecureCookieStore] overrides them with
 * strict `.weibo.cn` / `.weibo.com` isolation and absorbs `Set-Cookie`.
 */
interface CookieProvider {
    fun getCookieHeader(): String?
    fun getXsrfToken(): String?

    fun getCookieHeaderFor(host: String, path: String?, secure: Boolean): String? = getCookieHeader()
    fun getXsrfTokenFor(host: String): String? = getXsrfToken()
    fun absorbSetCookies(host: String, setCookieHeaders: List<String>, requestPath: String? = null) {}
}

/**
 * Injects per-domain Weibo headers and absorbs `Set-Cookie` on every hop.
 *
 * Routing (HTTPS only, exact official API hosts):
 * - `m.weibo.cn`: only `.weibo.cn` cookies (plus SUB/SUBP/ALF/ALC sibling fill
 *   from the store), mobile UA, `Referer: https://m.weibo.cn/`,
 *   `X-Requested-With: XMLHttpRequest`, `MWeibo-Pwa: 1`, `X-XSRF-TOKEN`.
 * - `weibo.com` / `www.weibo.com`: only `.weibo.com` cookies (plus auth
 *   sibling fill, including controlled ALC), desktop UA, `Referer: https://weibo.com/`,
 *   `X-Requested-With`, `X-XSRF-TOKEN`.
 * - `*.sinaimg.cn` / `*.weibocdn.com`: only `Referer: https://weibo.com/` + UA,
 *   never any session cookie or XSRF token.
 * - anything else (incl. `passport.*` / `login.*` SSO hosts and non-HTTPS):
 *   no auth headers; SSO-captured ALC/ALF/SUBP never leave the store here.
 *
 * Redirects are followed manually (at most [MAX_REDIRECTS] hops, official
 * HTTPS:443 hosts only; localhost hops only when [allowLocalhostHttp]).
 * Build clients with [followRedirectsDisabled] (e.g. [newOkHttpClient]) so
 * each hop is visible here; on every hop cookies are recomputed for the new
 * host/path and that hop's `Set-Cookie` headers are absorbed in raw order
 * immediately after the response arrives.
 *
 * [allowLocalhostHttp] exists for MockWebServer tests: localhost requests then
 * use the legacy provider header (mobile-style headers) over http/https.
 */
class CookieHeaderInterceptor(
    private val cookieProvider: CookieProvider,
    private val userAgent: String = DEFAULT_MOBILE_USER_AGENT,
    private val allowLocalhostHttp: Boolean = false,
    private val desktopUserAgent: String = DEFAULT_DESKTOP_USER_AGENT
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = buildRequest(chain.request())
        var response = chain.proceed(request)
        absorb(request.url, response)

        var hops = 0
        while (isRedirect(response.code)) {
            val location = response.header("Location") ?: break
            if (hops >= MAX_REDIRECTS) break
            val target = request.url.resolve(location) ?: break
            if (!isAllowedRedirectTarget(target)) break
            hops++
            val nextRequest = buildRedirectRequest(request, target, response.code)
            response.close()
            request = nextRequest
            response = chain.proceed(request)
            absorb(request.url, response)
        }
        return response
    }

    private fun absorb(url: HttpUrl, response: Response) {
        val setCookies = response.headers.values("Set-Cookie")
        if (setCookies.isNotEmpty()) {
            runCatching {
                cookieProvider.absorbSetCookies(url.host, setCookies, url.encodedPath)
            }.let { }
        }
    }

    private fun buildRequest(original: Request): Request {
        val url = original.url
        val host = normalizeHost(url.host)
        val kind = classify(url, host)
        // Callers may pin a more specific Referer (e.g. https://weibo.com/fav for
        // desktop favorites); only fall back to the host default when absent.
        val explicitReferer = original.header("Referer")?.takeIf { it.isNotBlank() }

        val builder = original.newBuilder()
            // Fail-closed: never forward a caller/previous-hop Cookie or token.
            .removeHeader("Cookie")
            .removeHeader("X-XSRF-TOKEN")
            .removeHeader("MWeibo-Pwa")

        when (kind) {
            AuthKind.NONE -> {
                builder.header("User-Agent", userAgent)
                builder.header("Accept", "application/json, text/plain, */*")
            }
            AuthKind.MEDIA -> {
                builder
                    .header("User-Agent", desktopUserAgent)
                    .header("Referer", explicitReferer ?: "https://weibo.com/")
                    .removeHeader("X-Requested-With")
            }
            AuthKind.MOBILE -> {
                builder
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Referer", explicitReferer ?: "https://m.weibo.cn/")
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("MWeibo-Pwa", "1")
                attachCookies(builder, url, host, legacyFallback = false)
            }
            AuthKind.DESKTOP -> {
                builder
                    .header("User-Agent", desktopUserAgent)
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Referer", explicitReferer ?: "https://weibo.com/")
                    .header("X-Requested-With", "XMLHttpRequest")
                attachCookies(builder, url, host, legacyFallback = false)
            }
            AuthKind.LOCAL_TEST -> {
                builder
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Referer", explicitReferer ?: "https://m.weibo.cn/")
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("MWeibo-Pwa", "1")
                attachCookies(builder, url, host, legacyFallback = true)
            }
        }
        return builder.build()
    }

    private fun attachCookies(
        builder: Request.Builder,
        url: HttpUrl,
        host: String,
        legacyFallback: Boolean
    ) {
        val cookieHeader = if (legacyFallback) {
            cookieProvider.getCookieHeaderFor(host, url.encodedPath, url.isHttps)
                ?: cookieProvider.getCookieHeader()
        } else {
            cookieProvider.getCookieHeaderFor(host, url.encodedPath, url.isHttps)
        }
        if (!cookieHeader.isNullOrBlank()) {
            builder.header("Cookie", cookieHeader)
        }
        val xsrf = if (legacyFallback) {
            cookieProvider.getXsrfTokenFor(host) ?: cookieProvider.getXsrfToken()
        } else {
            cookieProvider.getXsrfTokenFor(host)
        }
        if (!xsrf.isNullOrBlank()) {
            builder.header("X-XSRF-TOKEN", xsrf)
        }
    }

    private fun buildRedirectRequest(current: Request, target: HttpUrl, statusCode: Int): Request {
        val builder = current.newBuilder().url(target)
        val method = current.method
        val dropsBody = statusCode == 303 ||
            ((statusCode == 301 || statusCode == 302) && method != "GET" && method != "HEAD")
        if (dropsBody && method != "GET" && method != "HEAD") {
            builder.method("GET", null)
        }
        // Strip hop-specific headers; buildRequest re-derives them for the new host.
        builder
            .removeHeader("Host")
            .removeHeader("Content-Length")
            .removeHeader("Content-Type")
            .removeHeader("Transfer-Encoding")
            .removeHeader("Cookie")
            .removeHeader("X-XSRF-TOKEN")
            .removeHeader("Referer")
            .removeHeader("MWeibo-Pwa")
            .removeHeader("User-Agent")
            .removeHeader("X-Requested-With")
        return buildRequest(builder.build())
    }

    private fun classify(url: HttpUrl, host: String): AuthKind {
        if (isLocalhost(host)) {
            return if (allowLocalhostHttp) AuthKind.LOCAL_TEST else AuthKind.NONE
        }
        if (!url.isHttps) return AuthKind.NONE
        if (isMediaHost(host)) return AuthKind.MEDIA
        if (isPassportHost(host)) return AuthKind.NONE
        return when {
            // Exact official API hosts only (#194 NB3): other subdomains of
            // weibo.cn / weibo.com get no session cookies from this interceptor.
            host == "m.weibo.cn" -> AuthKind.MOBILE
            host == "weibo.com" || host == "www.weibo.com" || host == "api.weibo.com" -> AuthKind.DESKTOP
            else -> AuthKind.NONE
        }
    }

    private fun isAllowedRedirectTarget(target: HttpUrl): Boolean {
        val host = normalizeHost(target.host)
        if (isLocalhost(host)) return allowLocalhostHttp
        if (!target.isHttps || target.port != 443) return false
        if (target.username.isNotEmpty() || target.password.isNotEmpty()) return false
        return isMediaHost(host) || isOfficialWeiboHost(host)
    }

    private fun isRedirect(code: Int): Boolean = code in REDIRECT_CODES

    private enum class AuthKind { NONE, MOBILE, DESKTOP, MEDIA, LOCAL_TEST }

    companion object {
        const val DEFAULT_MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        const val DEFAULT_DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val MAX_REDIRECTS = 5

        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val LOCALHOST_HOSTS = setOf("localhost", "127.0.0.1", "::1")

        /** OkHttp clients used with this interceptor must not auto-follow redirects. */
        fun followRedirectsDisabled(builder: OkHttpClient.Builder): OkHttpClient.Builder =
            builder.followRedirects(false).followSslRedirects(false)

        fun newOkHttpClient(cookieProvider: CookieProvider, allowLocalhostHttp: Boolean = false): OkHttpClient =
            followRedirectsDisabled(
                RippoHttpClients.authBaseClient().newBuilder()
                    .addInterceptor(CookieHeaderInterceptor(cookieProvider, allowLocalhostHttp = allowLocalhostHttp))
            ).build()

        internal fun normalizeHost(host: String): String = host.lowercase().trimEnd('.')

        internal fun isMediaHost(host: String): Boolean {
            val normalized = normalizeHost(host)
            return normalized == "sinaimg.cn" || normalized.endsWith(".sinaimg.cn") ||
                normalized == "weibocdn.com" || normalized.endsWith(".weibocdn.com")
        }

        internal fun isPassportHost(host: String): Boolean {
            val normalized = normalizeHost(host)
            return normalized.startsWith("passport.") ||
                normalized.startsWith("login.") ||
                normalized == "passport.weibo.com" ||
                normalized.contains("passport")
        }

        internal fun isOfficialWeiboHost(host: String): Boolean {
            val normalized = normalizeHost(host)
            return normalized == "weibo.cn" || normalized.endsWith(".weibo.cn") ||
                normalized == "weibo.com" || normalized.endsWith(".weibo.com") ||
                normalized == "sina.com.cn" || normalized.endsWith(".sina.com.cn") ||
                normalized == "sina.cn" || normalized.endsWith(".sina.cn")
        }

        /** Exact official API hosts that receive session cookies (#194 NB3). */
        internal val OFFICIAL_API_HOSTS: Set<String> =
            setOf("m.weibo.cn", "weibo.com", "www.weibo.com", "api.weibo.com")

        /** Backwards-compatible helper (allowlist check used by older tests/callers). */
        internal fun isAllowedWeiboHost(host: String): Boolean {
            val normalized = normalizeHost(host)
            if (normalized.isEmpty() || isPassportHost(normalized)) return false
            return normalized in OFFICIAL_API_HOSTS
        }

        internal fun isLocalhost(host: String): Boolean = normalizeHost(host) in LOCALHOST_HOSTS
    }
}
