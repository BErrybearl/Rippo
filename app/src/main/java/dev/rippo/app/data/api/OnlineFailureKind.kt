package dev.rippo.app.data.api

import android.util.Log
import dev.rippo.app.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import java.io.IOException

/**
 * Response-shape bucket derived only from status / Content-Type / first body
 * character. Body content itself is never retained for diagnostics.
 */
enum class OnlineResponseShape {
    NO_RESPONSE,
    UNKNOWN,
    EMPTY,
    HTML,
    JSON_OBJECT,
    JSON_OTHER,
    OTHER_TEXT
}

/**
 * The 7-way online failure taxonomy. [userMessage] values are fixed local
 * constants and never contain server text, URLs, headers or cookie material.
 */
enum class OnlineFailureKind(
    val userMessage: String,
    /** Login-flow alias used by the §2.4 mapping table. */
    val authKindName: String
) {
    OFFLINE("验证登录状态失败，请检查网络后重试。", "NETWORK"),
    NEED_LOGIN("登录状态验证未通过，请重新登录。", "VERIFICATION_REJECTED"),
    RISK_OR_CAPTCHA("微博要求进行安全验证，请稍后重试或前往官方页面完成验证。", "RISK_OR_CAPTCHA"),
    RATE_LIMITED("访问过于频繁，请稍等片刻再试。", "RATE_LIMITED"),
    PARSE_ERROR("微博返回的数据格式异常，请稍后重试。", "RESPONSE_INVALID"),
    SERVER("微博服务暂时不可用或返回异常页面，请稍后重试。", "SERVICE_ERROR"),
    UNKNOWN("登录状态验证未完成，请重试。", "UNAVAILABLE");

    companion object {
        /**
         * Classifies by HTTP status, response shape and Weibo `ok` code.
         * Only transport [IOException]s are OFFLINE (see [fromThrowable]).
         */
        fun fromHttp(
            httpStatus: Int?,
            responseShape: OnlineResponseShape = OnlineResponseShape.UNKNOWN,
            weiboOk: Int? = null
        ): OnlineFailureKind {
            if (weiboOk == -100) return NEED_LOGIN
            return when (httpStatus) {
                null -> UNKNOWN
                401 -> NEED_LOGIN
                418, 432 -> RISK_OR_CAPTCHA
                403 -> RISK_OR_CAPTCHA
                429 -> RATE_LIMITED
                in 500..599 -> SERVER
                200, 201, 204 -> when (responseShape) {
                    OnlineResponseShape.HTML -> RISK_OR_CAPTCHA
                    OnlineResponseShape.JSON_OBJECT,
                    OnlineResponseShape.JSON_OTHER,
                    OnlineResponseShape.EMPTY,
                    OnlineResponseShape.OTHER_TEXT,
                    OnlineResponseShape.UNKNOWN,
                    OnlineResponseShape.NO_RESPONSE -> UNKNOWN
                }
                else -> if (weiboOk != null && weiboOk != 1) SERVER else UNKNOWN
            }
        }

        /**
         * Maps a throwable to a kind reading only types and already-classified
         * fields — never exception messages or causes' messages.
         * [CancellationException] is rethrown unchanged.
         */
        fun fromThrowable(throwable: Throwable): OnlineFailureKind {
            if (throwable is CancellationException) throw throwable
            return when (throwable) {
                is OnlineException -> throwable.kind
                is WeiboApiException -> throwable.failureKind
                is SerializationException -> PARSE_ERROR
                is IOException -> OFFLINE
                else -> UNKNOWN
            }
        }

        fun detectResponseShape(
            httpStatus: Int?,
            contentType: String?,
            bodyPreview: String?
        ): OnlineResponseShape {
            if (httpStatus == null) return OnlineResponseShape.NO_RESPONSE
            val preview = bodyPreview?.trimStart()
            val type = contentType?.lowercase().orEmpty()
            if (preview.isNullOrEmpty()) {
                return if (type.contains("html")) OnlineResponseShape.HTML
                else OnlineResponseShape.EMPTY
            }
            return when {
                preview.first() == '<' || type.contains("html") -> OnlineResponseShape.HTML
                preview.first() == '{' -> OnlineResponseShape.JSON_OBJECT
                preview.first() == '[' -> OnlineResponseShape.JSON_OTHER
                type.contains("json") -> OnlineResponseShape.JSON_OTHER
                else -> OnlineResponseShape.OTHER_TEXT
            }
        }
    }
}

/** Typed online failure. The message is always the fixed [OnlineFailureKind.userMessage]. */
class OnlineException(
    val kind: OnlineFailureKind,
    val httpStatus: Int? = null,
    val responseShape: OnlineResponseShape = OnlineResponseShape.UNKNOWN,
    cause: Throwable? = null
) : IOException(kind.userMessage, cause)

/**
 * Whitelist diagnostic line (Debug only, exactly 7 fields):
 * `stage=… authKind=… onlineKind=… exception=… cause=… httpStatus=… responseShape=…`
 *
 * Only this formatter is used for logging; it never reads throwable messages,
 * URLs, headers, cookies or bodies, and logging failures are swallowed.
 */
object OnlineDiagnostics {

    fun format(
        stage: String,
        kind: OnlineFailureKind,
        throwable: Throwable?,
        httpStatus: Int?,
        responseShape: OnlineResponseShape
    ): String {
        val safeStage = stage.filter { it.isLetterOrDigit() || it == '_' }.ifBlank { "unknown" }
        val exceptionName = throwable?.javaClass?.simpleName?.ifBlank { "none" } ?: "none"
        val causeName = divergentCauseName(throwable)
        val status = httpStatus?.toString() ?: "none"
        return "stage=$safeStage authKind=${kind.authKindName} onlineKind=${kind.name} " +
            "exception=$exceptionName cause=$causeName httpStatus=$status responseShape=${responseShape.name}"
    }

    fun logDebug(
        stage: String,
        kind: OnlineFailureKind,
        throwable: Throwable? = null,
        httpStatus: Int? = null,
        responseShape: OnlineResponseShape = OnlineResponseShape.UNKNOWN
    ) {
        if (!BuildConfig.DEBUG) return
        try {
            Log.w(TAG, format(stage, kind, throwable, httpStatus, responseShape))
        } catch (_: Throwable) {
            // Diagnostics must never crash the caller (e.g. unmocked Log on JVM).
        }
    }

    /** Simple name of the nearest cause of a *different* class, walking at most 8 steps. */
    internal fun divergentCauseName(throwable: Throwable?): String {
        if (throwable == null) return "none"
        var current: Throwable? = throwable.cause
        var steps = 0
        while (current != null && steps < 8) {
            if (current.javaClass != throwable.javaClass) {
                return current.javaClass.simpleName.ifBlank { "none" }
            }
            current = current.cause
            steps++
        }
        return "none"
    }

    private const val TAG = "RippoOnline"
}
