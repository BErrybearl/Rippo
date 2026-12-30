package dev.rippo.app.data.api

import dev.rippo.app.data.local.SecureCookieStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Result of one session heartbeat. A failing heartbeat is only a verdict
 * for display/diagnostics: it never clears the stored session by itself
 * (risk-control pages must not be mistaken for a logout).
 */
data class HeartbeatResult(
    val success: Boolean,
    val uid: String? = null,
    val xsrfToken: String? = null,
    val failureKind: OnlineFailureKind? = null,
    val httpStatus: Int? = null,
    val responseShape: OnlineResponseShape = OnlineResponseShape.UNKNOWN
) {
    /** Never print the token: keep the default data-class shape but redact it. */
    override fun toString(): String =
        "HeartbeatResult(success=$success, uid=$uid, xsrfToken=<redacted>, " +
            "failureKind=$failureKind, httpStatus=$httpStatus, responseShape=$responseShape)"
}

/**
 * Cold-start / foreground session heartbeat:
 *   1. `GET <mobileBase>/` — absorbs rotated `Set-Cookie` headers in order.
 *   2. `GET <mobileBase>/api/config` — requires a non-blank `uid` and refreshes
 *      the `st` XSRF token with an 8-minute TTL in the cookie vault.
 *
 * HTTP 200 HTML, 418, 432 and `ok == -100` are classified via [OnlineFailureKind]
 * and reported, never treated here as a logout. [CancellationException] is
 * rethrown unchanged.
 *
 * [check] with `force = true` is also the verified chain behind
 * [HeartbeatSessionRenewal] / [AlcSilentRenewal] / [SessionRenewalCoordinator];
 * the coordinator adds ALC gating, single-flight and failure backoff without
 * changing this class's fresh-window or single-flight behaviour.
 */
class SessionHeartbeat(
    private val httpClient: OkHttpClient,
    private val cookieStore: SecureCookieStore? = null,
    private val parser: WeiboDtoParser = WeiboDtoParser(),
    private val mobileBaseUrl: String = WeiboApiClient.DEFAULT_MOBILE_BASE_URL,
    private val cookieProvider: CookieProvider? = null,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    @Volatile
    private var lastSuccessAtMs: Long = 0L

    /** Uid of the last successful check; a switched account must not reuse it. */
    @Volatile
    private var lastSuccessUid: String? = null

    /** Single-flight: serialises concurrent [check] calls and shares one outcome. */
    private val checkMutex = Mutex()

    @Volatile
    private var lastResult: HeartbeatResult? = null

    @Volatile
    private var checkEpoch: Long = 0L

    fun shouldRefresh(now: Long = nowMs()): Boolean {
        val trackedUid = lastSuccessUid
        val currentUid = cookieStore?.getUid()
        if (!trackedUid.isNullOrBlank() && !currentUid.isNullOrBlank() && currentUid != trackedUid) {
            return true
        }
        return lastSuccessAtMs == 0L || now - lastSuccessAtMs >= FRESH_WINDOW_MS
    }

    suspend fun check(force: Boolean = true): HeartbeatResult {
        if (!force && !shouldRefresh()) {
            return HeartbeatResult(success = true)
        }
        val epochAtCall = checkEpoch
        return checkMutex.withLock {
            // A concurrent caller waited for an in-flight check: merge onto its
            // outcome instead of issuing a second round of requests. Without this
            // last-writer-wins could let an older response overwrite the newer st.
            val merged = lastResult
            if (checkEpoch != epochAtCall && merged != null) {
                return@withLock merged
            }
            val result = checkLocked()
            lastResult = result
            checkEpoch++
            result
        }
    }

    private suspend fun checkLocked(): HeartbeatResult {
        val base = mobileBaseUrl.trimEnd('/')
        val expectedUid = SecureCookieStore.normalizeUid(cookieStore?.getUid())

        // Hop 1: root page (also absorbs any rotated cookies via interceptor
        // and, when built without one, directly here in header order).
        val first = try {
            executeRaw("$base/")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val kind = OnlineFailureKind.fromThrowable(e)
            OnlineDiagnostics.logDebug("session_heartbeat_root", kind, e)
            return HeartbeatResult(
                success = false,
                failureKind = kind,
                httpStatus = null,
                responseShape = OnlineResponseShape.NO_RESPONSE
            )
        }
        absorbDirectly(first, expectedUid)

        // Hop 2: config verification (runs even if hop 1 was a risk page, so a
        // transient interstitial does not overwrite a still-valid session verdict).
        val configResponse = try {
            executeRaw("$base/api/config")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val kind = OnlineFailureKind.fromThrowable(e)
            OnlineDiagnostics.logDebug("session_heartbeat_config", kind, e)
            return HeartbeatResult(
                success = false,
                failureKind = kind,
                httpStatus = null,
                responseShape = OnlineResponseShape.NO_RESPONSE
            )
        }
        absorbDirectly(configResponse, expectedUid)

        if (configResponse.httpStatus == 418 || configResponse.httpStatus == 432 ||
            configResponse.httpStatus == 429 || configResponse.httpStatus >= 500 ||
            configResponse.httpStatus == 401 || configResponse.httpStatus == 403
        ) {
            val kind = OnlineFailureKind.fromHttp(configResponse.httpStatus, configResponse.responseShape)
            OnlineDiagnostics.logDebug(
                "session_heartbeat_config", kind,
                httpStatus = configResponse.httpStatus,
                responseShape = configResponse.responseShape
            )
            return HeartbeatResult(
                success = false,
                failureKind = kind,
                httpStatus = configResponse.httpStatus,
                responseShape = configResponse.responseShape
            )
        }
        if (configResponse.responseShape == OnlineResponseShape.HTML) {
            val kind = OnlineFailureKind.RISK_OR_CAPTCHA
            OnlineDiagnostics.logDebug(
                "session_heartbeat_config", kind,
                httpStatus = configResponse.httpStatus,
                responseShape = configResponse.responseShape
            )
            return HeartbeatResult(
                success = false,
                failureKind = kind,
                httpStatus = configResponse.httpStatus,
                responseShape = configResponse.responseShape
            )
        }

        val config = try {
            parser.parseSessionConfig(configResponse.body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: WeiboApiException) {
            OnlineDiagnostics.logDebug(
                "session_heartbeat_config", e.failureKind, e,
                httpStatus = e.httpStatus,
                responseShape = e.responseShape
            )
            return HeartbeatResult(
                success = false,
                failureKind = e.failureKind,
                httpStatus = e.httpStatus,
                responseShape = e.responseShape
            )
        } catch (e: Exception) {
            val kind = OnlineFailureKind.fromThrowable(e)
            OnlineDiagnostics.logDebug("session_heartbeat_config", kind, e)
            return HeartbeatResult(
                success = false,
                failureKind = kind,
                httpStatus = configResponse.httpStatus,
                responseShape = configResponse.responseShape
            )
        }

        if (config.uid.isBlank()) {
            return HeartbeatResult(
                success = false,
                failureKind = OnlineFailureKind.NEED_LOGIN,
                httpStatus = configResponse.httpStatus,
                responseShape = configResponse.responseShape
            )
        }

        if (cookieStore != null &&
            SecureCookieStore.normalizeUid(cookieStore.getUid()) != expectedUid
        ) {
            return HeartbeatResult(
                success = false,
                failureKind = OnlineFailureKind.UNKNOWN,
                httpStatus = configResponse.httpStatus,
                responseShape = configResponse.responseShape
            )
        }

        if (config.xsrfToken.isNotBlank()) {
            cookieStore?.saveXsrfToken(config.xsrfToken, uid = config.uid)
        }
        lastSuccessAtMs = nowMs()
        lastSuccessUid = config.uid
        return HeartbeatResult(
            success = true,
            uid = config.uid,
            xsrfToken = config.xsrfToken.takeIf { it.isNotBlank() },
            httpStatus = configResponse.httpStatus,
            responseShape = configResponse.responseShape
        )
    }

    private fun absorbDirectly(result: RawResponse, expectedUid: String?) {
        if (result.setCookies.isEmpty()) return
        val provider = cookieProvider ?: cookieStore ?: return
        runCatching {
            when {
                provider is SecureCookieStore ->
                    provider.absorbSetCookiesForUid(
                        expectedUid = expectedUid,
                        host = result.host,
                        setCookieHeaders = result.setCookies,
                        requestPath = result.path,
                    )
                cookieStore != null &&
                    SecureCookieStore.normalizeUid(cookieStore.getUid()) != expectedUid ->
                    Unit
                else ->
                    provider.absorbSetCookies(result.host, result.setCookies, result.path)
            }
        }.let { }
    }

    internal data class RawResponse(
        val body: String,
        val httpStatus: Int,
        val responseShape: OnlineResponseShape,
        val setCookies: List<String>,
        val host: String,
        val path: String
    )

    private suspend fun executeRaw(url: String): RawResponse = suspendCancellableCoroutine { cont ->
        val request = Request.Builder().url(url).get().build()
        val call = httpClient.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    // Absorb-able headers are captured before reading the body,
                    // in original header order.
                    val setCookies = resp.headers.values("Set-Cookie")
                    val body = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                    val shape = OnlineFailureKind.detectResponseShape(
                        resp.code, resp.header("Content-Type"), body
                    )
                    if (cont.isActive) {
                        cont.resume(
                            RawResponse(
                                body = body,
                                httpStatus = resp.code,
                                responseShape = shape,
                                setCookies = setCookies,
                                host = resp.request.url.host,
                                path = resp.request.url.encodedPath
                            )
                        )
                    }
                }
            }
        })
    }

    companion object {
        const val FRESH_WINDOW_MS: Long = SecureCookieStore.XSRF_TTL_MS
    }
}
