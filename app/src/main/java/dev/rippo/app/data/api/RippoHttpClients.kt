package dev.rippo.app.data.api

import okhttp3.CookieJar
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 全仓共享的 OkHttp 基底（R3-2 收口）：
 *
 * 1. **认证 API 基底** [authBaseClient]：不挂 Cookie 拦截器（由调用方按需
 *    `newBuilder().addInterceptor(...)` 派生），关闭自动重定向，统一
 *    connect=15s / read=20s / write=15s / call=30s；
 * 2. **无 Cookie 媒体基底** [mediaBaseClient]：`CookieJar.NO_COOKIES`、关闭自动
 *    重定向、同样 15/20/15/30s 超时，供图片/下载/播放器派生独立媒体客户端。
 *
 * `OkHttpClient.newBuilder()` 会复用基底的 Dispatcher 与 ConnectionPool，因此
 * 5 个调用点收敛后不再各自新建线程池与连接池；两套基底本身保持严格隔离
 * （媒体客户端绝不共享认证客户端的 CookieJar/拦截器）。
 */
object RippoHttpClients {

    const val CONNECT_TIMEOUT_SECONDS: Long = 15L
    const val READ_TIMEOUT_SECONDS: Long = 20L
    const val WRITE_TIMEOUT_SECONDS: Long = 15L
    const val CALL_TIMEOUT_SECONDS: Long = 30L

    private val authBase: OkHttpClient by lazy { buildAuthBase() }
    private val mediaBase: OkHttpClient by lazy { buildMediaBase() }

    /** 认证 API 共享基底：不含 Cookie 拦截器，关闭自动重定向。 */
    fun authBaseClient(): OkHttpClient = authBase

    /** 无 Cookie 媒体共享基底：NO_COOKIES，关闭自动重定向。 */
    fun mediaBaseClient(): OkHttpClient = mediaBase

    private fun buildAuthBase(): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    private fun buildMediaBase(): OkHttpClient = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()
}
