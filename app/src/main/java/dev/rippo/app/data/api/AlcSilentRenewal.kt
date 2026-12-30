package dev.rippo.app.data.api

import dev.rippo.app.data.local.SecureCookieStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 一次受控 ALC 恢复尝试的归因结果（只含枚举与数字，不含任何凭据原文）。 */
internal data class AlcRestoreOutcome(
    val success: Boolean,
    val failureKind: OnlineFailureKind? = null,
    val httpStatus: Int? = null,
    val responseShape: OnlineResponseShape = OnlineResponseShape.UNKNOWN,
) {
    override fun toString(): String =
        "AlcRestoreOutcome(success=$success, failureKind=$failureKind, " +
            "httpStatus=$httpStatus, responseShape=$responseShape)"
}

/**
 * 受控的「基于 ALC 的静默续期」实现（干净室设计，仅依据公开可观察的协议事实）。
 *
 * 流程（[renew]）：
 * 1. 既有已验证心跳优先：`SessionHeartbeat.check(force = true)`（`GET /` → `GET /api/config`）；
 * 2. 心跳失败且「无有效 SUB 但仍有 ALC」时，走近官方 passport 的访客恢复链路：
 *    - `GET  {passport}/visitor/visitor?...` 从页面里取 `request_id` 与回调版本；
 *    - `POST {passport}/visitor/genvisitor2` 用 `request_id` 换一次性 `alt` 恢复票据；
 *    - `GET  {passport}/sso/v2/login?source=visitor_restore&alt=...` 完成恢复并吸收 Set-Cookie；
 * 3. 恢复后必须再经 `SessionHeartbeat.check(force = true)` 的 `/api/config` 复核 uid 才算成功。
 *
 * 安全边界：
 * - 所有请求仅限 HTTPS 的 weibo.com / weibo.cn / sina.com.cn / sina.cn 官方族
 *   （仅测试可显式 `allowLocalhostHttp = true` 走 MockWebServer）；
 * - 每次请求有 [REQUEST_TIMEOUT_MS] 超时，整条流程有 [TOTAL_TIMEOUT_MS] 上限与
 *   [MAX_REDIRECT_HOPS] 跳转上限，响应体上限 [MAX_RESPONSE_BYTES]；
 * - 只向官方主机携带受控的 ALC/ALF/SUBP 三个字段（经
 *   [SecureCookieStore.restoreAuthHeaderFor]），不携带 SUB / XSRF / 任意 Cookie；
 * - 只吸收受控字段的 Set-Cookie（经 [SecureCookieStore.absorbRestoreSetCookies]）；
 * - 任何失败只返回 [OnlineFailureKind]，绝不清空 SecureCookieStore 的任何条目。
 *
 * 未验证说明：`visitor → genvisitor2 → sso/v2/login?source=visitor_restore` 的顺序与
 * 关键字段来自公开协议说明；各步响应细节（如页面里 request_id 的写法、JSONP 包
 * 装、retcode）可能随官方页面改版，默认实现按保守解析执行并在解析失败时返回
 * PARSE_ERROR，绝不伪报成功。真实账号下的 SUB 轮换仍需真机验证。
 */
class AlcSilentRenewal(
    private val heartbeat: SessionHeartbeat,
    private val cookieStore: SecureCookieStore,
    private val passportBaseUrl: String = DEFAULT_PASSPORT_BASE_URL,
    private val visitorReturnUrl: String = DEFAULT_VISITOR_RETURN_URL,
    private val loginReturnUrl: String = DEFAULT_LOGIN_RETURN_URL,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val allowLocalhostHttp: Boolean = false,
) : SessionRenewal {

    override suspend fun renew(): HeartbeatResult {
        val expectedUid = SecureCookieStore.normalizeUid(cookieStore.getUid())
        // 1) 既有已验证心跳优先（/ + /api/config）。
        val first = heartbeat.check(force = true)
        if (first.success) return first
        if (SecureCookieStore.normalizeUid(cookieStore.getUid()) != expectedUid) {
            return HeartbeatResult(success = false, failureKind = OnlineFailureKind.UNKNOWN)
        }

        // 2) 没有 ALC，或 SUB 仍有效（不是「无有效 SUB」场景）：不发动 ALC 恢复，
        //    避免白耗一次性 ALC 凭据。
        if (!cookieStore.hasAlc() || cookieStore.hasValidSession()) return first

        val outcome = try {
            withContext(Dispatchers.IO) {
                withTimeout(TOTAL_TIMEOUT_MS) { restoreFromAlc(expectedUid) }
            }
        } catch (e: TimeoutCancellationException) {
            AlcRestoreOutcome(success = false, failureKind = OnlineFailureKind.OFFLINE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AlcRestoreOutcome(success = false, failureKind = OnlineFailureKind.fromThrowable(e))
        }
        if (!outcome.success) {
            OnlineDiagnostics.logDebug(
                "alc_restore",
                outcome.failureKind ?: OnlineFailureKind.UNKNOWN,
                httpStatus = outcome.httpStatus,
                responseShape = outcome.responseShape,
            )
            return HeartbeatResult(
                success = false,
                failureKind = outcome.failureKind ?: OnlineFailureKind.UNKNOWN,
                httpStatus = outcome.httpStatus,
                responseShape = outcome.responseShape,
            )
        }
        if (SecureCookieStore.normalizeUid(cookieStore.getUid()) != expectedUid) {
            return HeartbeatResult(success = false, failureKind = OnlineFailureKind.UNKNOWN)
        }
        // 3) 恢复流程只负责吸收受控 Set-Cookie；是否真成功以 /api/config 的 uid 为准。
        return heartbeat.check(force = true)
    }

    override fun toString(): String = "AlcSilentRenewal(passport=<redacted>)"

    // ---- 受控 visitor → genvisitor2 → sso/v2/login?source=visitor_restore 链路 ----

    private suspend fun restoreFromAlc(expectedUid: String?): AlcRestoreOutcome {
        val base = passportBaseUrl.trimEnd('/')
        val budget = HopBudget()
        val deadlineAtMs = nowMs() + TOTAL_TIMEOUT_MS

        val visitorUrl = buildVisitorPageUrl(base)
            ?: return failure(OnlineFailureKind.UNKNOWN)
        if (!isAllowedRestoreUrl(visitorUrl)) return failure(OnlineFailureKind.UNKNOWN)

        val page = followRedirects(visitorUrl, "GET", null, null, budget, deadlineAtMs, expectedUid)
        val pageResponse = page.response ?: return page.asFailure()
        if (!isSuccessStatus(pageResponse.code)) return httpFailure(pageResponse)

        val requestId = REQUEST_ID_PATTERN.find(pageResponse.body)?.groupValues?.getOrNull(1).orEmpty()
        if (requestId.isEmpty()) return failure(OnlineFailureKind.PARSE_ERROR, pageResponse.code, pageResponse.shape())
        val version = VISITOR_VERSION_PATTERN.find(pageResponse.body)?.groupValues?.getOrNull(1)
            ?: DEFAULT_VISITOR_VERSION

        val genVisitorUrl = passportUrl(base, "visitor", "genvisitor2")
            ?: return failure(OnlineFailureKind.UNKNOWN)
        val genBody = buildGenVisitorForm(requestId, version)
        val gen = followRedirects(genVisitorUrl, "POST", genBody, visitorUrl.toString(), budget, deadlineAtMs, expectedUid)
        val genResponse = gen.response ?: return gen.asFailure()
        if (!isSuccessStatus(genResponse.code)) return httpFailure(genResponse)

        val ticket = parseRestoreTicket(genResponse.body)
        if (ticket.failureKind != null) {
            return failure(ticket.failureKind, genResponse.code, genResponse.shape())
        }
        val alt = ticket.alt.orEmpty()

        val loginUrl = buildLoginUrl(base, alt) ?: return failure(OnlineFailureKind.UNKNOWN)
        val login = followRedirects(loginUrl, "GET", null, visitorUrl.toString(), budget, deadlineAtMs, expectedUid)
        val loginResponse = login.response ?: return login.asFailure()
        if (!isSuccessStatus(loginResponse.code)) return httpFailure(loginResponse)

        return AlcRestoreOutcome(
            success = true,
            httpStatus = loginResponse.code,
            responseShape = loginResponse.shape(),
        )
    }

    private class HopBudget {
        private var used: Int = 0

        fun consume(): Boolean {
            if (used >= MAX_REDIRECT_HOPS) return false
            used++
            return true
        }
    }

    private class RawHttpResponse(
        val code: Int,
        val body: String,
        val contentType: String?,
        val setCookies: List<String>,
        val location: String?,
    ) {
        fun shape(): OnlineResponseShape =
            OnlineFailureKind.detectResponseShape(code, contentType, body)
    }

    private class FollowResult(
        val response: RawHttpResponse? = null,
        val failureKind: OnlineFailureKind? = null,
        val httpStatus: Int? = null,
        val responseShape: OnlineResponseShape = OnlineResponseShape.UNKNOWN,
    ) {
        fun asFailure(): AlcRestoreOutcome = AlcRestoreOutcome(
            success = false,
            failureKind = failureKind ?: OnlineFailureKind.UNKNOWN,
            httpStatus = httpStatus,
            responseShape = responseShape,
        )
    }

    /**
     * 发送一步请求并手动跟随最多 [MAX_REDIRECT_HOPS] 次跳转（全程只用共享预算）。
     * 每一跳：只能落到 [isAllowedRestoreUrl] 的官方主机；响应 Set-Cookie 立即受控吸收。
     */
    private suspend fun followRedirects(
        startUrl: HttpUrl,
        method: String,
        body: String?,
        referer: String?,
        budget: HopBudget,
        deadlineAtMs: Long,
        expectedUid: String?,
    ): FollowResult {
        var url = startUrl
        var currentMethod = method
        var currentBody = body
        while (true) {
            if (nowMs() > deadlineAtMs) return FollowResult(failureKind = OnlineFailureKind.OFFLINE)
            if (SecureCookieStore.normalizeUid(cookieStore.getUid()) != expectedUid) {
                return FollowResult(failureKind = OnlineFailureKind.UNKNOWN)
            }
            val request = try {
                buildRestoreRequest(url, currentMethod, currentBody, referer)
            } catch (e: Exception) {
                return FollowResult(failureKind = OnlineFailureKind.UNKNOWN)
            }
            val response = try {
                executeOnce(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return FollowResult(failureKind = OnlineFailureKind.fromThrowable(e))
            }
            // 受控 Set-Cookie 吸收：只认官方域名 + SUB/SUBP/ALF/ALC 四个字段，
            // 且仅在活跃 uid 仍为发起续期时的 expectedUid 时写入，防跨账号串桶。
            runCatching {
                cookieStore.absorbRestoreSetCookiesForUid(
                    expectedUid = expectedUid,
                    host = url.host,
                    setCookieHeaders = response.setCookies,
                    requestPath = url.encodedPath,
                    allowLocalhost = allowLocalhostHttp,
                )
            }.let { }
            if (SecureCookieStore.normalizeUid(cookieStore.getUid()) != expectedUid) {
                return FollowResult(failureKind = OnlineFailureKind.UNKNOWN)
            }

            if (response.code in REDIRECT_CODES) {
                val location = response.location
                if (location.isNullOrBlank()) {
                    return FollowResult(
                        failureKind = OnlineFailureKind.UNKNOWN,
                        httpStatus = response.code,
                        responseShape = response.shape(),
                    )
                }
                if (!budget.consume()) return FollowResult(failureKind = OnlineFailureKind.UNKNOWN)
                val next = url.resolve(location)
                    ?: return FollowResult(failureKind = OnlineFailureKind.UNKNOWN)
                if (!isAllowedRestoreUrl(next)) return FollowResult(failureKind = OnlineFailureKind.UNKNOWN)
                if (response.code != 307 && response.code != 308) {
                    currentMethod = "GET"
                    currentBody = null
                }
                url = next
                continue
            }
            return FollowResult(response = response)
        }
    }

    private fun buildRestoreRequest(
        url: HttpUrl,
        method: String,
        body: String?,
        referer: String?,
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_USER_AGENT)
        if (body == null) {
            builder.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        } else {
            builder.header("Accept", "*/*")
        }
        if (!referer.isNullOrBlank()) builder.header("Referer", referer)
        val cookie = cookieStore.restoreAuthHeaderFor(url.host, allowLocalhostHttp)
        if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
        if (body != null) {
            builder
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Origin", originOf(url))
                .method(method, body.toRequestBody(FORM_MEDIA_TYPE))
        } else {
            builder.method(method, null)
        }
        return builder.build()
    }

    private suspend fun executeOnce(request: Request): RawHttpResponse = suspendCancellableCoroutine { cont ->
        val call = httpClient.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    val setCookies = resp.headers.values("Set-Cookie")
                    val location = resp.header("Location")
                    val contentType = resp.header("Content-Type")
                    val body = readBodyLimited(resp)
                    if (cont.isActive) {
                        if (body == null) {
                            cont.resumeWithException(IOException("alc restore response too large"))
                        } else {
                            cont.resume(
                                RawHttpResponse(
                                    code = resp.code,
                                    body = body,
                                    contentType = contentType,
                                    setCookies = setCookies,
                                    location = location,
                                )
                            )
                        }
                    }
                }
            }
        })
    }

    /** 读取至多 [MAX_RESPONSE_BYTES] 的响应体；超限返回 null（调用方按失败归因）。 */
    private fun readBodyLimited(response: Response): String? {
        val body = response.body ?: return ""
        val source = body.source()
        source.request(MAX_RESPONSE_BYTES.toLong() + 1L)
        val buffer = source.buffer
        if (buffer.size > MAX_RESPONSE_BYTES) return null
        return buffer.readString(Charsets.UTF_8)
    }

    private fun buildVisitorPageUrl(base: String): HttpUrl? =
        passportUrl(base, "visitor", "visitor")?.newBuilder()
            ?.addQueryParameter("entry", "miniblog")
            ?.addQueryParameter("a", "enter")
            ?.addQueryParameter("url", visitorReturnUrl)
            ?.addQueryParameter("domain", "weibo.com")
            ?.addQueryParameter("ua", DESKTOP_USER_AGENT)
            ?.addQueryParameter("_rand", randomParam())
            ?.addQueryParameter("sudaref", "")
            ?.build()

    private fun buildLoginUrl(base: String, alt: String): HttpUrl? =
        passportUrl(base, "sso", "v2", "login")?.newBuilder()
            ?.addQueryParameter("entry", "sso")
            ?.addQueryParameter("source", "visitor_restore")
            ?.addQueryParameter("type", "3")
            ?.addQueryParameter("alt", alt)
            ?.addQueryParameter("url", loginReturnUrl)
            ?.build()

    private fun passportUrl(base: String, vararg pathSegments: String): HttpUrl? {
        val root = base.toHttpUrlOrNull() ?: return null
        val builder = root.newBuilder()
        for (segment in pathSegments) builder.addPathSegment(segment)
        return builder.build()
    }

    private fun buildGenVisitorForm(requestId: String, version: String): String = formEncode(
        listOf(
            "cb" to VISITOR_CALLBACK,
            "ver" to version,
            "request_id" to requestId,
            "tid" to "",
            "from" to "weibo",
            "webdriver" to "false",
            "rid" to nowMs().toString(),
            "return_url" to visitorReturnUrl,
        )
    )

    private fun formEncode(params: List<Pair<String, String>>): String =
        params.joinToString("&") { (key, value) ->
            URLEncoder.encode(key, "UTF-8") + "=" + URLEncoder.encode(value, "UTF-8")
        }

    private fun randomParam(): String = (nowMs() / 1000.0).toString()

    private fun originOf(url: HttpUrl): String {
        val defaultPort = if (url.scheme == "https") 443 else 80
        return if (url.port == defaultPort) "${url.scheme}://${url.host}"
        else "${url.scheme}://${url.host}:${url.port}"
    }

    private fun parseRestoreTicket(raw: String): TicketParse {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('(')
        val end = trimmed.lastIndexOf(')')
        val jsonText = if (start >= 0 && end > start) trimmed.substring(start + 1, end) else trimmed
        val root = runCatching { Json.parseToJsonElement(jsonText) as? JsonObject }.getOrNull()
            ?: return TicketParse(failureKind = OnlineFailureKind.PARSE_ERROR)
        val retcode = root["retcode"]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
        if (retcode != RESTORE_SUCCESS_CODE) {
            return TicketParse(failureKind = OnlineFailureKind.NEED_LOGIN)
        }
        val data = root["data"] as? JsonObject
        val alt = data?.get("alt")?.let {
            runCatching { it.jsonPrimitive.contentOrNull }.getOrNull()
        }.orEmpty()
        if (alt.isBlank()) return TicketParse(failureKind = OnlineFailureKind.NEED_LOGIN)
        return TicketParse(alt = alt)
    }

    private data class TicketParse(
        val alt: String? = null,
        val failureKind: OnlineFailureKind? = null,
    )

    private fun isSuccessStatus(code: Int): Boolean = code in 200..299

    private fun httpFailure(response: RawHttpResponse): AlcRestoreOutcome = AlcRestoreOutcome(
        success = false,
        failureKind = OnlineFailureKind.fromHttp(response.code, response.shape()),
        httpStatus = response.code,
        responseShape = response.shape(),
    )

    private fun failure(
        kind: OnlineFailureKind,
        httpStatus: Int? = null,
        responseShape: OnlineResponseShape = OnlineResponseShape.UNKNOWN,
    ): AlcRestoreOutcome = AlcRestoreOutcome(
        success = false,
        failureKind = kind,
        httpStatus = httpStatus,
        responseShape = responseShape,
    )

    private fun isAllowedRestoreUrl(url: HttpUrl): Boolean {
        if (allowLocalhostHttp && isLoopbackHost(url.host)) return true
        if (!url.isHttps || url.port != 443) return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        val host = url.host.lowercase()
        return host == "weibo.com" || host.endsWith(".weibo.com") ||
            host == "weibo.cn" || host.endsWith(".weibo.cn") ||
            host == "sina.com.cn" || host.endsWith(".sina.com.cn") ||
            host == "sina.cn" || host.endsWith(".sina.cn")
    }

    private fun isLoopbackHost(host: String): Boolean =
        host == "localhost" || host == "127.0.0.1" || host == "::1"

    companion object {
        const val DEFAULT_PASSPORT_BASE_URL: String = "https://passport.weibo.com"
        const val DEFAULT_VISITOR_RETURN_URL: String = "https://weibo.com/"
        const val DEFAULT_LOGIN_RETURN_URL: String = "https://m.weibo.cn/"
        const val DEFAULT_VISITOR_VERSION: String = "20250916"
        const val MAX_REDIRECT_HOPS: Int = 10
        const val MAX_RESPONSE_BYTES: Int = 2 * 1024 * 1024
        const val REQUEST_TIMEOUT_MS: Long = 10_000L
        const val TOTAL_TIMEOUT_MS: Long = 30_000L

        /** 从 visitor 页面里取 request_id（只接受字母数字，防注入到后续表单）。 */
        private val REQUEST_ID_PATTERN = Regex("""request_id\s*=\s*["']([0-9A-Za-z]+)["']""")
        private val VISITOR_VERSION_PATTERN = Regex("""cb=visitor_gray_callback(?:&amp;|&)ver=(\d+)""")

        private const val VISITOR_CALLBACK = "visitor_gray_callback"
        private const val RESTORE_SUCCESS_CODE = "20000000"
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        private val DESKTOP_USER_AGENT: String = CookieHeaderInterceptor.DEFAULT_DESKTOP_USER_AGENT
        private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded".toMediaType()

        /**
         * 专用于 ALC 恢复链路的无 Cookie 拦截器客户端：从共享认证基底派生以复用
         * Dispatcher/连接池，保留手动跟随跳转；请求链路沿用收紧的 [REQUEST_TIMEOUT_MS]
         * 10s 超时（基底默认为 connect=15s/read=20s/call=30s）。
         */
        fun defaultHttpClient(): OkHttpClient = RippoHttpClients.authBaseClient().newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }
}
