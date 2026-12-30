package dev.rippo.app.media

import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * 微博 CDN 媒体请求头纯逻辑（Coil / 下载 / 播放器共用，便于 JVM 单测）。
 *
 * 规则（见 docs/REBUILD_PLAN_V2.md §1.1 第 5 点、§2.1）：
 * - 仅 `*.sinaimg.cn` / `*.sinaimg.com` / `*.weibocdn.com` / `*.sinajs.cn` / `*.sina.com.cn`（含裸根域）加 `Referer: https://weibo.com/` 与常规 UA；
 * - 媒体客户端绝不附带会话 Cookie（也不带 `X-XSRF-TOKEN`），与带 Cookie 的业务客户端严格隔离；
 * - `http://` 与协议相对 `//` 的媒体链在 CDN 域上升级为 `https://`（`usesCleartextTraffic=false` 时明文链会被拦）；
 *   非 CDN 的 `http://`（如本地 MockWebServer）原样保留，避免误伤测试与第三方链。
 */
object WeiboMediaHeaders {

    const val REFERER: String = "https://weibo.com/"

    /** 常规桌面端 UA，避免带任何账号/设备标识。 */
    const val USER_AGENT: String =
        "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val CDN_ROOTS = listOf("sinaimg.cn", "sinaimg.com", "weibocdn.com", "sinajs.cn", "sina.com.cn")

    /** 主机名归一化：小写、去尾点；空白返回空串。 */
    fun normalizeHost(host: String?): String =
        host?.trim()?.lowercase()?.trimEnd('.').orEmpty()

    /** 是否为微博图片/表情 CDN 主机：`sinaimg.cn` / `sinaimg.com` / `weibocdn.com` / `sinajs.cn` / `sina.com.cn` 本身或其任意子域。 */
    fun isWeiboCdnHost(host: String?): Boolean {
        val normalized = normalizeHost(host)
        if (normalized.isEmpty()) return false
        return CDN_ROOTS.any { root -> normalized == root || normalized.endsWith(".$root") }
    }

    /** 从 URL 中取出主机名（去 userinfo / 端口）；无法解析时返回空串。纯字符串实现，不依赖 Android。 */
    fun hostOf(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val schemeEnd = url.indexOf("://")
        val authorityStart = when {
            schemeEnd >= 0 -> schemeEnd + 3
            url.startsWith("//") -> 2 // 协议相对 URL，如 //wx1.sinaimg.cn/a.jpg
            else -> 0
        }
        // 必须从 authority 起点之后找分隔符，否则会先命中 scheme 的 "://" 斜杠
        val rest = url.substring(authorityStart)
        val authorityEndInRest = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
            .let { if (it < 0) rest.length else it }
        if (authorityEndInRest <= 0) return ""
        val authority = rest.substring(0, authorityEndInRest)
        val hostPort = authority.substringAfterLast('@')
        val host = if (hostPort.startsWith("[")) {
            hostPort.substringBefore(']').trimStart('[')
        } else {
            hostPort.substringBefore(':')
        }
        return normalizeHost(host)
    }

    fun isWeiboCdnUrl(url: String?): Boolean = isWeiboCdnHost(hostOf(url))

    /**
     * CDN 域上的 `http://` 与协议相对 `//` 链接升为 `https://`（大小写不敏感地识别 scheme）；
     * 其余链接原样返回，`https://` 不做任何改动。
     */
    fun upgradeToHttps(url: String): String {
        if (!isWeiboCdnUrl(url)) return url
        return when {
            url.startsWith("//") -> "https:$url"
            url.length >= 7 && url.regionMatches(0, "http://", 0, 7, ignoreCase = true) ->
                "https://" + url.substring(7)
            else -> url
        }
    }

    /** 某媒体 URL 应携带的请求头：CDN 域返回 Referer + UA，其余返回空表（绝不含 Cookie）。 */
    fun headersFor(url: String?): Map<String, String> {
        if (!isWeiboCdnUrl(url)) return emptyMap()
        return linkedMapOf(
            "Referer" to REFERER,
            "User-Agent" to USER_AGENT,
        )
    }

    /** 把媒体请求头写入 OkHttp [Request.Builder]；同时剥掉任何既存 Cookie / XSRF 头。 */
    fun applyTo(builder: Request.Builder, url: String): Request.Builder {
        builder.removeHeader("Cookie")
        builder.removeHeader("X-XSRF-TOKEN")
        headersFor(url).forEach { (name, value) -> builder.header(name, value) }
        return builder
    }
}

/**
 * 媒体专用 OkHttp 拦截器（**应用层**使用，见 [createWeiboMediaOkHttpClient]）：
 *
 * 为何不用网络层拦截器：网络拦截器在连接已建立后改写 scheme（http→https）会让
 * 真实 OkHttp 直接抛异常；且 followRedirects 自动跟实时拦截器只见首跳。因此
 * 客户端关掉自动重定向（followRedirects/followSslRedirects=false），重定向改
 * 由本拦截器手动受控跟随（至多 [MAX_REDIRECTS] 跳）：
 * - 每一跳发出前先升级 http:// 与协议相对 // 链（仅 CDN 域）到 https://；
 * - CDN 域补 Referer + UA，非 CDN 跳则剥掉 Referer；
 * - 每一跳都剥掉 Cookie / X-XSRF-TOKEN，不带任何会话凭据；
 * - 超过跳数上限抛 [IOException]，绝不无限跟随。
 *
 * 仅对 GET/HEAD 跟随重定向（Coil / 下载都是 GET）；其它方法遇 3xx 原样返回，
 * 由调用方决定。相对 Location 以当前请求 URL 为基准解析，协议相对
 * Location（//host/...）按上一步 scheme 再走升级判定。
 */
class WeiboMediaHeaderInterceptor : Interceptor {

    companion object {
        /** 手动重定向上限：允许跟随 5 跳，第 6 跳响应不再跟随而抛错。 */
        const val MAX_REDIRECTS: Int = 5
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = prepare(chain.request())
        var response = chain.proceed(request)
        var redirects = 0
        while (isRedirect(response.code) && request.method in REDIRECTABLE_METHODS) {
            val location = response.header("Location") ?: break
            // 关 body 以便连接复用；无 body 的响应直接 close() 会抛 IllegalStateException
            response.body?.close()
            if (redirects >= MAX_REDIRECTS) {
                throw IOException("Too many media redirects (limit $MAX_REDIRECTS)")
            }
            val nextUrl = request.url.resolve(location)
                ?: throw IOException("Invalid media redirect Location: $location")
            val nextUpgraded = WeiboMediaHeaders.upgradeToHttps(nextUrl.toString())
            request = prepare(request.newBuilder().url(nextUpgraded).build())
            response = chain.proceed(request)
            redirects++
        }
        return response
    }

    /** 出发前一跳归一：升级 scheme、剥会话头、按当前目标主机重判 Referer。 */
    private fun prepare(request: Request): Request {
        val upgradedUrl = WeiboMediaHeaders.upgradeToHttps(request.url.toString())
        val builder = request.newBuilder()
            .url(upgradedUrl)
            .removeHeader("Cookie")
            .removeHeader("X-XSRF-TOKEN")
        val mediaHeaders = WeiboMediaHeaders.headersFor(upgradedUrl)
        if (mediaHeaders.isEmpty()) {
            builder.removeHeader("Referer")
        } else {
            mediaHeaders.forEach { (name, value) -> builder.header(name, value) }
        }
        return builder.build()
    }

    private fun isRedirect(code: Int): Boolean =
        code == 301 || code == 302 || code == 303 || code == 307 || code == 308

    private val REDIRECTABLE_METHODS = setOf("GET", "HEAD")
}

/**
 * 独立的媒体 OkHttpClient：禁用 CookieJar、不挂业务 Cookie 拦截器。
 * 应用拦截器 [WeiboMediaHeaderInterceptor] 逐跳处理媒体头并手动受控跟随重定向
 * （至多 5 跳）；客户端本身关掉自动重定向（followRedirects/followSslRedirects
 * 均为 false），避免绕过手控逻辑。无 CookieJar 且拦截器逐跳剥头，不会向跳转
 * 目标转发任何会话 Cookie。
 * 切勿与 RippoContainer 的会话客户端共用。
 */
fun createWeiboMediaOkHttpClient(): OkHttpClient =
    OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(WeiboMediaHeaderInterceptor())
        .build()
