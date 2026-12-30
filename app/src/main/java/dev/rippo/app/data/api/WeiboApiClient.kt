package dev.rippo.app.data.api

import dev.rippo.app.domain.model.FeedGroup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class WeiboApiException(
    val httpStatus: Int,
    val weiboOk: Int? = null,
    override val message: String,
    override val cause: Throwable? = null,
    val failureKind: OnlineFailureKind = OnlineFailureKind.fromHttp(
        httpStatus.takeIf { it >= 0 },
        OnlineResponseShape.UNKNOWN,
        weiboOk
    ),
    val responseShape: OnlineResponseShape = OnlineResponseShape.UNKNOWN
) : IOException(message, cause)

/**
 * Clean-room Weibo mobile-web and ajax HTTP client using OkHttp + kotlinx.serialization.
 *
 * The following timeline is dual-source: the strictly chronological desktop
 * `weibo.com/ajax/feed/friendstimeline` is requested first, and on any failure
 * (except cancellation) it automatically falls back to
 * `m.weibo.cn/feed/friends`. Failures are classified into [OnlineFailureKind]s
 * and never swallowed into empty pages.
 *
 * 文案口径：`fetchSessionConfig` 属于会话校验路径，使用 [OnlineFailureKind.authUserMessage]；
 * 时间线、分组等普通数据请求使用 [OnlineFailureKind.generalUserMessage]，断网不再误报“验证登录状态失败”。
 */
class WeiboApiClient(
    private val httpClient: OkHttpClient,
    private val parser: WeiboDtoParser = WeiboDtoParser(),
    private val mobileBaseUrl: String = DEFAULT_MOBILE_BASE_URL,
    private val webBaseUrl: String = DEFAULT_WEB_BASE_URL
) {
    suspend fun fetchSessionConfig(): WeiboSessionConfig {
        // 会话配置校验属于登录/心跳路径，保留认证文案。
        val result = executeGet("$mobileBaseUrl/api/config", authPath = true)
        return parser.parseSessionConfig(result.body)
    }

    /**
     * 优先请求桌面域严格时间序 `weibo.com/ajax/feed/friendstimeline`，非取消异常时回退
     * 移动域 `m.weibo.cn/feed/friends`；`max_id`/`count` 参数与解析结果按各自数据源映射。
     *
     * @param count 可选单页条数；null（默认）时桌面主路用默认条数、移动回退路不追加 count，
     * 显式传入正数时同时映射到桌面主路与移动回退路的 `count` 参数。
     */
    suspend fun fetchFollowingTimeline(
        maxId: String? = null,
        count: Int? = null
    ): TimelinePage {
        val explicitCount = count?.takeIf { it > 0 }?.coerceAtMost(MAX_FOLLOWING_COUNT)
        // 主路：桌面域严格时间序 friendstimeline（桌面 UA / Referer 由拦截器按域注入）。
        val desktopError: WeiboApiException
        try {
            return fetchAjaxFollowingTimeline(
                maxId = maxId,
                count = explicitCount ?: DEFAULT_FOLLOWING_COUNT
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            desktopError = e.toFollowingTimelineError()
        }
        // 回退：移动域 feed/friends，保留原有参数映射与解析。
        return try {
            val urlBuilder = "$mobileBaseUrl/feed/friends".toHttpUrl().newBuilder()
            if (explicitCount != null) {
                urlBuilder.addQueryParameter("count", explicitCount.toString())
            }
            if (!maxId.isNullOrBlank()) {
                urlBuilder.addQueryParameter("max_id", maxId)
            }
            val body = executeGet(urlBuilder.build().toString()).body
            parser.parseMobileFriendsTimeline(body, previousMaxId = maxId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val fallbackError = e.toFollowingTimelineError()
            OnlineDiagnostics.logDebug(
                stage = "following_timeline_fallback",
                kind = fallbackError.failureKind,
                throwable = fallbackError,
                httpStatus = fallbackError.httpStatus.takeIf { it >= 0 },
                responseShape = fallbackError.responseShape
            )
            // 主路非传输错误优先暴露主路失败；主路离线时回退失败更具指引性。
            throw if (desktopError.failureKind == OnlineFailureKind.OFFLINE) fallbackError else desktopError
        }
    }

    private fun Exception.toFollowingTimelineError(): WeiboApiException = when (this) {
        is WeiboApiException -> this
        else -> {
            val kind = OnlineFailureKind.fromThrowable(this)
            WeiboApiException(
                httpStatus = -1,
                message = kind.generalUserMessage,
                cause = this,
                failureKind = kind
            )
        }
    }

    suspend fun fetchAjaxFollowingTimeline(
        maxId: String? = null,
        count: Int = 20
    ): TimelinePage {
        val urlBuilder = "$webBaseUrl/ajax/feed/friendstimeline".toHttpUrl().newBuilder()
            .addQueryParameter("count", count.toString())
        if (!maxId.isNullOrBlank()) {
            urlBuilder.addQueryParameter("max_id", maxId)
        }
        val body = executeGet(urlBuilder.build().toString()).body
        return parser.parseAjaxTimeline(body, previousMaxId = maxId)
    }

    suspend fun fetchGroups(): List<FeedGroup> {
        val url = "$webBaseUrl/ajax/feed/allGroups".toHttpUrl().newBuilder()
            .addQueryParameter("is_new_segment", "1")
            // W5C-2：fetch_hot=1 会把「热门频道」等推荐段混进 groups（污染分组列表），
            // 固定传 0；WeiboDtoParser.parseGroups 再做一层段过滤兜底。
            .addQueryParameter("fetch_hot", "0")
            .build()
            .toString()
        return parser.parseGroups(executeGet(url).body)
    }

    suspend fun fetchGroupTimeline(
        groupId: String,
        maxId: String? = null,
        count: Int = 20
    ): TimelinePage {
        require(groupId.isNotBlank()) { "groupId must not be blank" }
        val urlBuilder = "$webBaseUrl/ajax/feed/groupstimeline".toHttpUrl().newBuilder()
            .addQueryParameter("list_id", groupId)
            .addQueryParameter("count", count.toString())
        if (!maxId.isNullOrBlank()) {
            urlBuilder.addQueryParameter("max_id", maxId)
        }
        return parser.parseAjaxTimeline(executeGet(urlBuilder.build().toString()).body, previousMaxId = maxId)
    }

    internal data class GetResult(
        val body: String,
        val httpStatus: Int,
        val responseShape: OnlineResponseShape
    )

    internal suspend fun executeGet(
        url: String,
        authPath: Boolean = false
    ): GetResult = suspendCancellableCoroutine { cont ->
        val request = Request.Builder()
            .url(url)
            .get()
            .build()
        val call = httpClient.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    val kind = OnlineFailureKind.OFFLINE
                    cont.resumeWithException(
                        WeiboApiException(
                            httpStatus = -1,
                            message = kind.messageFor(authPath),
                            cause = e,
                            failureKind = kind,
                            responseShape = OnlineResponseShape.NO_RESPONSE
                        )
                    )
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    val rawBody = resp.body?.string().orEmpty()
                    val shape = OnlineFailureKind.detectResponseShape(
                        resp.code,
                        resp.header("Content-Type"),
                        rawBody
                    )
                    if (!resp.isSuccessful) {
                        if (cont.isActive) {
                            val kind = OnlineFailureKind.fromHttp(resp.code, shape)
                            cont.resumeWithException(
                                WeiboApiException(
                                    httpStatus = resp.code,
                                    message = kind.messageFor(authPath),
                                    failureKind = kind,
                                    responseShape = shape
                                )
                            )
                        }
                        return
                    }
                    // HTTP 200 with an HTML body is a risk-control page, not data
                    // and not a logout verdict.
                    if (shape == OnlineResponseShape.HTML) {
                        if (cont.isActive) {
                            val kind = OnlineFailureKind.RISK_OR_CAPTCHA
                            cont.resumeWithException(
                                WeiboApiException(
                                    httpStatus = resp.code,
                                    message = kind.messageFor(authPath),
                                    failureKind = kind,
                                    responseShape = shape
                                )
                            )
                        }
                        return
                    }
                    if (cont.isActive) {
                        cont.resume(GetResult(rawBody, resp.code, shape))
                    }
                }
            }
        })
    }

    companion object {
        const val DEFAULT_MOBILE_BASE_URL = "https://m.weibo.cn"
        const val DEFAULT_WEB_BASE_URL = "https://weibo.com"
        const val DEFAULT_FOLLOWING_COUNT = 20
        const val MAX_FOLLOWING_COUNT = 50
    }
}
