package dev.rippo.app.ui.auth

/**
 * 纯 Kotlin 微博登录跳转策略（无 Android 依赖，可直接 JVM 单测）。
 *
 * 白名单为精确主机名集合：禁止后缀通配、禁止子域放宽。依据真机实测的
 * 四段 SSO 回跳链路（login.sina.com.cn → passport.sina.cn →
 * passport.weibo.cn → m.weibo.cn），漏掉任一段都会中断登录并误报验证码错误。
 */
object WeiboLoginPolicy {

    const val LOGIN_URL: String = "https://passport.weibo.cn/signin/login?entry=mweibo"

    /** 精确允许在登录 WebView 内加载的主机名（仅 HTTPS、默认 443 端口）。 */
    val ALLOWED_HOSTS: Set<String> = setOf(
        "passport.weibo.cn",
        "m.weibo.cn",
        "weibo.cn",
        "weibo.com",
        "www.weibo.com",
        "passport.weibo.com",
        "login.sina.com.cn",
        "passport.sina.cn",
    )

    private val LOGIN_INTERMEDIATE_MARKERS: List<String> = listOf(
        "passport",
        "login",
        "signin",
        "signup",
        "register",
    )

    /** 微博客户端唤起协议：拦截以免 WebView 报 ERR_UNKNOWN_URL_SCHEME 或卡死。 */
    private val APP_LAUNCH_SCHEMES: Set<String> = setOf("sinaweibo", "weibo")

    /**
     * 登录/风控/验证码流程允许在 WebView 内加载的官方及 Geetest 域名后缀
     * （仅 HTTPS、默认 443 端口、无 userinfo）。不会扩大 [ALLOWED_HOSTS] 与
     * [canCaptureCookie] 的 Cookie 采集范围。
     */
    private val VERIFICATION_ALLOWED_SUFFIXES: List<String> = listOf(
        "weibo.com",
        "weibo.cn",
        "sina.com.cn",
        "sina.cn",
        "sinaimg.cn",
        "sinajs.cn",
        "geetest.com",
        "geetest.cn",
        "geevisit.com",
    )

    enum class UrlDecision {
        /** 白名单内官方 HTTPS 链接，允许在登录 WebView 内加载。 */
        ALLOW_IN_WEBVIEW,

        /** 白名单外 http(s) 链接，交外部浏览器打开，不在 WebView 内加载。 */
        OPEN_EXTERNAL,

        /** 非 http(s) 协议或其他畸形链接，直接拒绝。 */
        REJECT,
    }

    /**
     * WebView 导航决策（较 [UrlDecision] 细分了微博客户端唤起协议与验证码子域）：
     * - [ALLOW_IN_WEBVIEW]：白名单或官方验证/验证码 HTTPS 页面，在 WebView 内原生加载；
     * - [IGNORE_APP_SCHEME]：`sinaweibo://` / `weibo://` 客户端唤起协议，静默拦截防卡死；
     * - [OPEN_EXTERNAL]：其他 http(s) 外链，交外部浏览器打开；
     * - [REJECT]：其他非 http(s) 或畸形 URL，拒绝加载。
     */
    enum class NavigationDecision {
        ALLOW_IN_WEBVIEW,
        IGNORE_APP_SCHEME,
        OPEN_EXTERNAL,
        REJECT,
    }

    private data class ParsedUrl(
        val scheme: String,
        val host: String,
        val port: Int?,
        val hasUserinfo: Boolean,
        val path: String,
    )

    /**
     * 判断链接在登录 WebView 内的去向。
     *
     * 判定顺序：先拒绝控制字符/空格/反斜杠等畸形 URL 与非 http(s) scheme；
     * 再要求 HTTPS、无 userinfo、端口缺省或 443、主机精确命中白名单。
     */
    fun decideUrl(rawUrl: String?): UrlDecision {
        val parsed = parse(rawUrl) ?: return UrlDecision.REJECT
        if (parsed.scheme != "http" && parsed.scheme != "https") {
            return UrlDecision.REJECT
        }
        return if (isAllowedWebViewUrl(parsed)) {
            UrlDecision.ALLOW_IN_WEBVIEW
        } else {
            UrlDecision.OPEN_EXTERNAL
        }
    }

    fun isAllowedWebViewUrl(rawUrl: String?): Boolean =
        decideUrl(rawUrl) == UrlDecision.ALLOW_IN_WEBVIEW

    /** 是否为微博客户端唤起自定义协议（sinaweibo:// 或 weibo://）。 */
    fun isAppLaunchScheme(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrEmpty()) return false
        if (rawUrl.any { it <= ' ' || it == '\u007F' || it == '\\' }) return false
        val schemeEnd = rawUrl.indexOf("://")
        if (schemeEnd <= 0) return false
        return rawUrl.substring(0, schemeEnd).lowercase() in APP_LAUNCH_SCHEMES
    }

    /**
     * 是否为允许在登录 WebView 内加载的官方微博/新浪/Geetest 验证与验证码 HTTPS 地址。
     * 注意：此判定仅用于放行页面导航，绝不放宽 [canCaptureCookie] 的 Cookie 采集白名单。
     */
    fun isCaptchaOrVerificationUrl(rawUrl: String?): Boolean {
        val parsed = parse(rawUrl) ?: return false
        if (parsed.scheme != "https" || parsed.hasUserinfo) return false
        if (parsed.port != null && parsed.port != 443) return false
        return VERIFICATION_ALLOWED_SUFFIXES.any { suffix ->
            parsed.host == suffix || parsed.host.endsWith(".$suffix")
        }
    }

    /** 登录 WebView 实际导航策略：静默拦截客户端唤起协议，并原生放行官方验证/验证码页。 */
    fun decideNavigationUrl(rawUrl: String?): NavigationDecision {
        if (isAppLaunchScheme(rawUrl)) return NavigationDecision.IGNORE_APP_SCHEME
        return when (decideUrl(rawUrl)) {
            UrlDecision.ALLOW_IN_WEBVIEW -> NavigationDecision.ALLOW_IN_WEBVIEW
            UrlDecision.OPEN_EXTERNAL ->
                if (isCaptchaOrVerificationUrl(rawUrl)) {
                    NavigationDecision.ALLOW_IN_WEBVIEW
                } else {
                    NavigationDecision.OPEN_EXTERNAL
                }
            UrlDecision.REJECT -> NavigationDecision.REJECT
        }
    }

    /**
     * 是否为登录中间页（host 或 path 含 passport/login/signin/signup/register）。
     * 无法解析的链接按中间页处理（fail-closed，禁止据此读取 Cookie）。
     */
    fun isLoginIntermediatePage(rawUrl: String?): Boolean {
        val parsed = parse(rawUrl) ?: return true
        val haystack = (parsed.host + parsed.path).lowercase()
        return LOGIN_INTERMEDIATE_MARKERS.any { marker -> marker in haystack }
    }

    /**
     * onPageFinished 时是否允许读取 Cookie 捕获登录态：
     * 必须为主框架、落在白名单非登录中间页。
     */
    fun canCaptureCookie(rawUrl: String?, isForMainFrame: Boolean): Boolean =
        isForMainFrame &&
            decideUrl(rawUrl) == UrlDecision.ALLOW_IN_WEBVIEW &&
            !isLoginIntermediatePage(rawUrl)

    private fun isAllowedWebViewUrl(parsed: ParsedUrl): Boolean =
        parsed.scheme == "https" &&
            !parsed.hasUserinfo &&
            (parsed.port == null || parsed.port == 443) &&
            parsed.host in ALLOWED_HOSTS

    private fun parse(rawUrl: String?): ParsedUrl? {
        if (rawUrl.isNullOrEmpty()) return null
        // 控制字符、空格、反斜杠一律拒绝（防 URL 混淆绕过白名单）。
        if (rawUrl.any { it <= ' ' || it == '\u007F' || it == '\\' }) return null

        val schemeEnd = rawUrl.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = rawUrl.substring(0, schemeEnd).lowercase()
        if (!isValidScheme(scheme)) return null

        val rest = rawUrl.substring(schemeEnd + 3)
        if (rest.isEmpty()) return null

        val authorityEndCandidates = listOf('/', '?', '#')
            .mapNotNull { delimiter -> rest.indexOf(delimiter).takeIf { it >= 0 } }
        val authorityEnd = authorityEndCandidates.minOrNull() ?: rest.length
        val authority = rest.substring(0, authorityEnd)
        if (authority.isEmpty()) return null

        val hasUserinfo = '@' in authority
        val hostPort = if (hasUserinfo) authority.substringAfterLast('@') else authority
        if (hostPort.isEmpty()) return null

        val (host, port) = splitHostPort(hostPort)
        if (host.isEmpty()) return null

        val path = if (authorityEnd < rest.length && rest[authorityEnd] == '/') {
            rest.substring(authorityEnd).takeWhile { it != '?' && it != '#' }
        } else {
            ""
        }

        return ParsedUrl(
            scheme = scheme,
            host = host.lowercase(),
            port = port,
            hasUserinfo = hasUserinfo,
            path = path,
        )
    }

    /** 返回 host 与端口；端口非数字时以 -1 表示非法端口（不命中任何放行条件）。 */
    private fun splitHostPort(hostPort: String): Pair<String, Int?> {
        val colonIndex = hostPort.lastIndexOf(':')
        if (colonIndex < 0) return hostPort to null
        // IPv6 字面量等含多个冒号的 authority 直接整体作为 host，必然不命中白名单。
        if (hostPort.indexOf(':') != colonIndex) return hostPort to -1
        val host = hostPort.substring(0, colonIndex)
        val portText = hostPort.substring(colonIndex + 1)
        val port = portText.toIntOrNull() ?: -1
        return host to port
    }

    private fun isValidScheme(scheme: String): Boolean {
        if (scheme.isEmpty() || !scheme[0].isLetter()) return false
        return scheme.all { it.isLetterOrDigit() || it == '+' || it == '-' || it == '.' }
    }
}
