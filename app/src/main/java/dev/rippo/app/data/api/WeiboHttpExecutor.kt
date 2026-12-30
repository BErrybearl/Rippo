package dev.rippo.app.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val JSON_ACCEPT_HEADER = "application/json, text/plain, */*"
internal val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/** 微博接口共享 HTTP 传输与响应根解析（原 `WeiboActionApi` 私有实现原样迁出）。 */
class WeiboHttpExecutor(
    private val httpClient: OkHttpClient,
    private val json: Json = WeiboDtoParser.defaultJson,
    private val webBaseUrl: String = WeiboApiClient.DEFAULT_WEB_BASE_URL,
    private val xsrfProvider: (suspend () -> String?)? = null,
    private val webXsrfProvider: (suspend () -> String?)? = null
) {

    fun parseCreatedId(rawBody: String): String {
        val root = parseRoot(rawBody)
        return when (val data = root["data"]) {
            is JsonPrimitive -> data.contentOrNull.orEmpty()
            is JsonObject -> data.stringValue("idstr", "id", "mid", "comment_id", "status_id", "mblogid")
            is JsonArray -> (data.firstOrNull() as? JsonObject)
                ?.stringValue("idstr", "id", "mid", "comment_id", "status_id")
                .orEmpty()
            else -> root.stringValue("idstr", "id", "mid")
        }
    }

    fun parseUploadedPicId(rawBody: String): String {
        val root = parseRoot(rawBody)
        return when (val data = root["data"]) {
            is JsonPrimitive -> data.contentOrNull.orEmpty()
            is JsonObject -> data.stringValue("pic_id", "picId", "pid", "idstr", "id", "mid")
            is JsonArray -> (data.firstOrNull() as? JsonObject)
                ?.stringValue("pic_id", "picId", "pid", "idstr", "id")
                .orEmpty()
            else -> root.stringValue("pic_id", "picId", "pid")
        }
    }

    fun parseActionResponse(rawBody: String): JsonObject = parseRoot(rawBody)

    fun parseFailure(cause: Throwable? = null): WeiboApiException =
        WeiboApiException(
            httpStatus = 200,
            message = OnlineFailureKind.PARSE_ERROR.generalUserMessage,
            failureKind = OnlineFailureKind.PARSE_ERROR,
            cause = cause,
            responseShape = OnlineResponseShape.JSON_OBJECT
        )

    fun parseJsonObject(rawBody: String): JsonObject {
        if (rawBody.isBlank()) throw parseFailure()
        val element = try {
            json.parseToJsonElement(rawBody)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw parseFailure(cause = e)
        }
        return element as? JsonObject ?: throw parseFailure()
    }

    fun parseRoot(rawBody: String): JsonObject {
        val root = parseJsonObject(rawBody)
        val ok = root["ok"]?.let { primitiveInt(it) }
        if (ok != null && ok != 1) {
            val kind = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, ok)
            throw WeiboApiException(
                httpStatus = 200,
                weiboOk = ok,
                message = kind.generalUserMessage,
                failureKind = kind,
                responseShape = OnlineResponseShape.JSON_OBJECT
            )
        }
        return root
    }

    fun parseWebImRoot(rawBody: String): JsonObject {
        val root = parseJsonObject(rawBody)
        val errorCode = root["error_code"]?.let { primitiveInt(it) }
            ?: root["errno"]?.let { primitiveInt(it) }
        if (errorCode != null && errorCode != 0) {
            val kind = when (errorCode) {
                21301, 21314, 21315, 21327, 21332, -100 -> OnlineFailureKind.NEED_LOGIN
                10022, 10023, 10024 -> OnlineFailureKind.RATE_LIMITED
                else -> OnlineFailureKind.SERVER
            }
            throw WeiboApiException(
                httpStatus = 200,
                weiboOk = errorCode,
                message = kind.generalUserMessage,
                failureKind = kind,
                responseShape = OnlineResponseShape.JSON_OBJECT
            )
        }
        val ok = root["ok"]?.let { primitiveInt(it) }
        if (ok != null && ok != 1) {
            val kind = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, ok)
            throw WeiboApiException(
                httpStatus = 200,
                weiboOk = ok,
                message = kind.generalUserMessage,
                failureKind = kind,
                responseShape = OnlineResponseShape.JSON_OBJECT
            )
        }
        if (root.hasAnyKey("result")) {
            val resultPrimitive = root["result"] as? JsonPrimitive
            if (resultPrimitive?.booleanOrNull == false) {
                val kind = OnlineFailureKind.SERVER
                throw WeiboApiException(
                    httpStatus = 200,
                    message = kind.generalUserMessage,
                    failureKind = kind,
                    responseShape = OnlineResponseShape.JSON_OBJECT
                )
            }
        }
        return root
    }

    // ---- transport ----

    suspend fun executeGet(url: String): String =
        awaitBody(Request.Builder().url(url).get().build())

    suspend fun executePost(
        url: String,
        body: RequestBody,
        headers: Map<String, String> = emptyMap()
    ): String {
        val builder = Request.Builder().url(url).post(body)
        headers.forEach { (name, value) -> builder.header(name, value) }
        return awaitBody(builder.build())
    }

    suspend fun executeFavoritesGet(
        url: String,
        headers: Map<String, String>
    ): String {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (name, value) -> builder.header(name, value) }
        return awaitBody(builder.build())
    }

    // ---- parsing: comments ----

    /**
     * Reads the `.weibo.cn` XSRF token for mobile write requests. A missing,
     * expired or failing provider fails closed before any request is sent.
     */
    suspend fun requireMobileXsrfToken(): String {
        val provider = xsrfProvider
        val token = if (provider == null) {
            null
        } else {
            try {
                provider()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        if (token.isNullOrBlank()) throw missingXsrfException()
        return token
    }

    fun missingXsrfException(): WeiboApiException = WeiboApiException(
        httpStatus = -1,
        message = OnlineFailureKind.NEED_LOGIN.authUserMessage,
        failureKind = OnlineFailureKind.NEED_LOGIN,
        responseShape = OnlineResponseShape.NO_RESPONSE
    )

    /**
     * Desktop writes need a `.weibo.com` XSRF token. If the injected provider
     * reports none (fresh mobile login, cleared bucket), fetch `weibo.com/`
     * once so the interceptor absorbs its `Set-Cookie` headers.
     */
    suspend fun prewarmWebXsrfIfMissing() {
        val provider = webXsrfProvider ?: return
        val current = try {
            provider()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (!current.isNullOrBlank()) return
        awaitDiscarding(Request.Builder().url("$webBaseUrl/").get().build())
    }

    /** Best-effort warm-up: HTTP failures/shapes are ignored, only cancellation propagates. */
    private suspend fun awaitDiscarding(request: Request) {
        suspendCancellableCoroutine { cont ->
            val call = httpClient.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.close()
                    if (cont.isActive) cont.resume(Unit)
                }
            })
        }
    }

    suspend fun awaitBody(request: Request): String = suspendCancellableCoroutine { cont ->
        val call = httpClient.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isActive) return
                val kind = OnlineFailureKind.fromThrowable(e)
                cont.resumeWithException(
                    WeiboApiException(
                        httpStatus = -1,
                        message = kind.generalUserMessage,
                        cause = e,
                        failureKind = kind,
                        responseShape = OnlineResponseShape.NO_RESPONSE
                    )
                )
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    val rawBody = try {
                        resp.body?.string().orEmpty()
                    } catch (e: IOException) {
                        if (cont.isActive) {
                            val kind = OnlineFailureKind.fromThrowable(e)
                            cont.resumeWithException(
                                WeiboApiException(
                                    httpStatus = -1,
                                    message = kind.generalUserMessage,
                                    cause = e,
                                    failureKind = kind,
                                    responseShape = OnlineResponseShape.NO_RESPONSE
                                )
                            )
                        }
                        return
                    }
                    val shape = OnlineFailureKind.detectResponseShape(
                        resp.code,
                        resp.header("Content-Type"),
                        rawBody
                    )
                    if (!resp.isSuccessful || shape == OnlineResponseShape.HTML) {
                        // Only error responses need the `ok` code; successful bodies are
                        // parsed once by the caller instead of being decoded twice here.
                        val bodyOk = if (!resp.isSuccessful && shape == OnlineResponseShape.JSON_OBJECT) {
                            runCatching {
                                val root = json.parseToJsonElement(rawBody) as? JsonObject
                                root?.get("ok")?.let { primitiveInt(it) }
                            }.getOrNull()
                        } else {
                            null
                        }
                        val kind = OnlineFailureKind.fromHttp(resp.code, shape, bodyOk)
                        // Keep the historical "HTTP <code>" prefix on non-2xx responses so
                        // existing message-based UI/tests (e.g. ExtraViewModelsTest) keep
                        // working; the body is never copied into the message.
                        val message = if (!resp.isSuccessful) {
                            "HTTP ${resp.code}：${kind.generalUserMessage}"
                        } else {
                            kind.generalUserMessage
                        }
                        if (cont.isActive) {
                            cont.resumeWithException(
                                WeiboApiException(
                                    httpStatus = resp.code,
                                    weiboOk = bodyOk,
                                    message = message,
                                    failureKind = kind,
                                    responseShape = shape
                                )
                            )
                        }
                        return
                    }
                    if (cont.isActive) {
                        cont.resume(rawBody)
                    }
                }
            }
        })
    }

    // ---- low-level JSON helpers ----
}
