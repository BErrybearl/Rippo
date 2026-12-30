package dev.rippo.app.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 登录候选校验的失败归类（文案为本地固定常量，绝不回显服务端原文或凭据）。 */
enum class WeiboLoginFailureKind(val userMessage: String) {
    MISSING_SUB("未取到登录凭据，请重新登录。"),
    NETWORK("验证登录状态失败，请检查网络后重试。"),
    REJECTED("登录状态验证未通过，请重新登录。"),
    RISK_OR_CAPTCHA("微博要求进行安全验证，请稍后重试或前往官方页面完成验证。"),
    RATE_LIMITED("访问过于频繁，请稍等片刻再试。"),
    PARSE_ERROR("微博返回的数据格式异常，请稍后重试。"),
    SERVER("微博服务暂时不可用，请稍后重试。"),
    UNKNOWN("登录状态验证未完成，请重试。"),
}

class WeiboLoginVerificationException(
    val kind: WeiboLoginFailureKind,
    cause: Throwable? = null,
) : IOException(kind.userMessage, cause)

/** 校验通过后的真实账号资料。仅 uid 为强制项，其余字段拉取不到时为空。 */
data class WeiboVerifiedProfile(
    val uid: String,
    val screenName: String? = null,
    val avatarUrl: String = "",
    val followCount: Long? = null,
    val followerCount: Long? = null,
    val xsrfToken: String? = null,
) {
    /** 凭据脱敏：toString 永不回显 XSRF 令牌原文。 */
    override fun toString(): String =
        "WeiboVerifiedProfile(uid=$uid, screenName=$screenName, avatarUrl=$avatarUrl, " +
            "followCount=$followCount, followerCount=$followerCount, xsrfToken=<redacted>)"
}

/**
 * 登录候选校验器（洁净自写）：
 * 1) 用候选 Cookie 请求 `GET https://m.weibo.cn/api/config`，
 *    必须解析出非空 uid（且 login 不为 false）才算校验通过；
 * 2) 通过后尽力拉取真实昵称 / 头像 / 关注数 / 粉丝数，拉取失败不否定已校验的登录态，
 *    资料字段留空由调用方决定回退显示。
 *
 * 使用独立 OkHttpClient（关闭自动重定向、显式携带候选 Cookie 头），
 * 不依赖会话存储里的既有 Cookie，避免新旧账号凭据串扰。
 */
class WeiboLoginVerifier(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val configUrl: String = DEFAULT_CONFIG_URL,
    private val profileUrlForUid: (String) -> String = { uid ->
        "https://weibo.com/ajax/profile/info?uid=${URLEncoder.encode(uid, Charsets.UTF_8.name())}"
    },
    private val json: Json = Json { ignoreUnknownKeys = true },
) {

    suspend fun verifyCandidate(candidate: WeiboCookieCandidate): WeiboVerifiedProfile {
        val cookieHeader = candidate.verificationCookieHeader()
        if (!candidate.hasAnySub() || cookieHeader.isNullOrBlank()) {
            throw WeiboLoginVerificationException(WeiboLoginFailureKind.MISSING_SUB)
        }

        val (statusCode, body) = executeGet(
            url = configUrl,
            headers = mobileApiHeaders(cookieHeader),
        )
        throwForStatus(statusCode)
        val config = parseConfigBody(body)

        val uid = config.uid
        if (uid.isNullOrBlank() || uid == "0") {
            throw WeiboLoginVerificationException(WeiboLoginFailureKind.REJECTED)
        }

        val profile = fetchProfileBestEffort(candidate, uid)
        return WeiboVerifiedProfile(
            uid = uid,
            screenName = profile?.screenName ?: config.screenName,
            avatarUrl = profile?.avatarUrl?.takeIf { it.isNotBlank() }
                ?: config.avatarUrl,
            followCount = profile?.followCount ?: config.followCount,
            followerCount = profile?.followerCount ?: config.followerCount,
            xsrfToken = config.xsrfToken,
        )
    }

    // ---- /api/config 解析 ----

    private data class ParsedConfig(
        val uid: String?,
        val xsrfToken: String?,
        val screenName: String?,
        val avatarUrl: String,
        val followCount: Long?,
        val followerCount: Long?,
    )

    private fun parseConfigBody(body: String): ParsedConfig {
        val trimmed = body.trim()
        if (trimmed.startsWith("<")) {
            // 200 HTML 风控/登录页形状：不可解析为登录态，按解析失败保留可重试。
            throw WeiboLoginVerificationException(WeiboLoginFailureKind.PARSE_ERROR)
        }
        val root = try {
            json.parseToJsonElement(trimmed).jsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw WeiboLoginVerificationException(WeiboLoginFailureKind.PARSE_ERROR, e)
        }
        val ok = (root["ok"] as? JsonPrimitive)?.let { parseLongValue(it) }
        if (ok == null) {
            throw WeiboLoginVerificationException(WeiboLoginFailureKind.PARSE_ERROR)
        }
        if (ok != 1L) {
            throw WeiboLoginVerificationException(WeiboLoginFailureKind.REJECTED)
        }
        val data = root["data"] as? JsonObject
            ?: throw WeiboLoginVerificationException(WeiboLoginFailureKind.PARSE_ERROR)
        val loginFlag = (data["login"] as? JsonPrimitive)?.booleanOrNull
        if (loginFlag == false) {
            throw WeiboLoginVerificationException(WeiboLoginFailureKind.REJECTED)
        }
        val nestedUser = data["user"] as? JsonObject
        val nestedProfile = nestedUser?.let { parseProfileFields(it) }
        return ParsedConfig(
            uid = stringField(data, "uid"),
            xsrfToken = stringField(data, "st") ?: stringField(data, "xsrf_token"),
            screenName = nestedProfile?.screenName,
            avatarUrl = nestedProfile?.avatarUrl.orEmpty(),
            followCount = nestedProfile?.followCount,
            followerCount = nestedProfile?.followerCount,
        )
    }

    // ---- 资料补充拉取（best-effort） ----

    private data class ParsedProfile(
        val screenName: String?,
        val avatarUrl: String,
        val followCount: Long?,
        val followerCount: Long?,
    )

    private suspend fun fetchProfileBestEffort(
        candidate: WeiboCookieCandidate,
        uid: String,
    ): ParsedProfile? {
        val cookieHeader = candidate.profileCookieHeader() ?: return null
        return try {
            val (statusCode, body) = executeGet(
                url = profileUrlForUid(uid),
                headers = desktopApiHeaders(candidate, cookieHeader),
            )
            if (statusCode !in 200..299) return null
            parseProfileBody(body, uid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun parseProfileBody(body: String, expectedUid: String): ParsedProfile? {
        val root = try {
            json.parseToJsonElement(body).jsonObject
        } catch (e: Exception) {
            return null
        }
        val ok = (root["ok"] as? JsonPrimitive)?.let { parseLongValue(it) }
        if (ok != null && ok != 1L) return null
        val data = root["data"] as? JsonObject ?: root
        val user = (data["user"] as? JsonObject) ?: data
        // 服务端若回了他人资料则整段弃用，uid 以 /api/config 为准。
        val profileUid = stringField(user, "id") ?: stringField(user, "idstr") ?: stringField(user, "uid")
        if (profileUid != null && profileUid.isNotBlank() && profileUid != expectedUid) return null
        return parseProfileFields(user)
    }

    private fun parseProfileFields(user: JsonObject): ParsedProfile {
        val screenName = stringField(user, "screen_name")
            ?: stringField(user, "screenName")
            ?: stringField(user, "name")
        val avatarRaw = stringField(user, "avatar_hd")
            ?: stringField(user, "avatar")
            ?: stringField(user, "profile_image_url")
            ?: stringField(user, "profile_url")
            ?: ""
        return ParsedProfile(
            screenName = screenName?.takeIf { it.isNotBlank() },
            avatarUrl = upgradeToHttps(avatarRaw),
            followCount = longField(user, "friends_count", "follow_count", "following_count", "friend_count"),
            followerCount = longField(user, "followers_count", "follower_count", "fans_count"),
        )
    }

    // ---- HTTP ----

    private fun mobileApiHeaders(cookieHeader: String): Map<String, String> = linkedMapOf(
        "Cookie" to cookieHeader,
        "User-Agent" to MOBILE_USER_AGENT,
        "Referer" to "https://m.weibo.cn/",
        "X-Requested-With" to "XMLHttpRequest",
        "MWeibo-Pwa" to "1",
    )

    private fun desktopApiHeaders(
        candidate: WeiboCookieCandidate,
        cookieHeader: String,
    ): Map<String, String> {
        val headers = linkedMapOf(
            "Cookie" to cookieHeader,
            "User-Agent" to DESKTOP_USER_AGENT,
            "Referer" to "https://weibo.com/",
            "X-Requested-With" to "XMLHttpRequest",
        )
        val xsrf = WeiboLoginCookies.exactCookieValue(cookieHeader, "XSRF-TOKEN")
            ?: candidate.verificationCookieHeader()
                ?.let { WeiboLoginCookies.exactCookieValue(it, "XSRF-TOKEN") }
        if (!xsrf.isNullOrBlank()) {
            headers["X-XSRF-TOKEN"] = xsrf
        }
        return headers
    }

    private fun throwForStatus(statusCode: Int) {
        val kind = when {
            statusCode in 200..299 -> return
            statusCode == 418 || statusCode == 432 -> WeiboLoginFailureKind.RISK_OR_CAPTCHA
            statusCode == 429 -> WeiboLoginFailureKind.RATE_LIMITED
            statusCode in 300..399 -> WeiboLoginFailureKind.REJECTED
            statusCode in 500..599 -> WeiboLoginFailureKind.SERVER
            else -> WeiboLoginFailureKind.REJECTED
        }
        throw WeiboLoginVerificationException(kind)
    }

    private suspend fun executeGet(url: String, headers: Map<String, String>): Pair<Int, String> =
        suspendCancellableCoroutine { cont ->
            val requestBuilder = Request.Builder().url(url).get()
            headers.forEach { (name, value) -> requestBuilder.header(name, value) }
            val call = httpClient.newCall(requestBuilder.build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(
                            WeiboLoginVerificationException(WeiboLoginFailureKind.NETWORK, e)
                        )
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        val body = runCatching { resp.body?.string().orEmpty() }
                            .getOrDefault("")
                        if (cont.isActive) {
                            cont.resume(resp.code to body)
                        }
                    }
                }
            })
        }

    // ---- JSON 字段容错读取 ----

    private fun stringField(obj: JsonObject, vararg names: String): String? {
        for (name in names) {
            val element = obj[name] as? JsonPrimitive ?: continue
            val value = element.contentOrNull?.takeIf { it.isNotBlank() }
            if (value != null) return value
        }
        return null
    }

    private fun longField(obj: JsonObject, vararg names: String): Long? {
        for (name in names) {
            val element = obj[name] as? JsonPrimitive ?: continue
            parseLongValue(element)?.let { return it }
        }
        return null
    }

    /** 数字或数字字符串均可；带万等单位的字符串不臆测换算，返回 null。 */
    private fun parseLongValue(primitive: JsonPrimitive): Long? {
        val content = primitive.contentOrNull?.trim() ?: return null
        content.toLongOrNull()?.let { return it }
        return content.replace(",", "").toLongOrNull()
    }

    private fun upgradeToHttps(url: String): String =
        if (url.startsWith("http://", ignoreCase = true)) {
            "https://" + url.substring("http://".length)
        } else {
            url
        }

    companion object {
        const val DEFAULT_CONFIG_URL: String = "https://m.weibo.cn/api/config"

        const val MOBILE_USER_AGENT: String =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        const val DESKTOP_USER_AGENT: String =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
