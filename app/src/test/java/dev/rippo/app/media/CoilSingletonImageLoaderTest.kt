package dev.rippo.app.media

import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import dev.rippo.app.RippoApp
import kotlinx.coroutines.runBlocking
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * RippoApp 作为 Coil 3 SingletonImageLoader.Factory 的接线验证：
 * 工厂能构建出 ImageLoader、装上 AnimatedImageDecoder（API 28+ 优先）+
 * GifDecoder（回退）与 OkHttp 网络取数，
 * 且该网络取数复用的就是带 Referer 拦截器的独立媒体 client；
 * 单例入口两次取到同一实例；并经 MockWebServer 真实走一遍网络解码。
 *
 * 口径说明：Referer 只对 sinaimg.cn/weibocdn.com 主机生效，MockWebServer 在
 * 127.0.0.1 上无法冒充该主机名，故“Referer 穿透拦截器”由
 * [WeiboMediaHeadersTest] 的假 Chain 在拦截器层断言；此处断言 Coil 组件接线本身
 * （网络取数工厂内部挂的 OkHttpClient 即独立媒体 client：NO_COOKIES +
 * WeiboMediaHeaderInterceptor 应用层拦截 + 手动受控重定向）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CoilSingletonImageLoaderTest {

    @Test
    fun rippoAppFactory_buildsImageLoaderAndSingletonIsStable() {
        val context = ApplicationProvider.getApplicationContext<RippoApp>()

        val loader = context.newImageLoader(context)
        assertNotNull(loader)

        val first = SingletonImageLoader.get(context)
        val second = SingletonImageLoader.get(context)
        assertNotNull(first)
        assertSame(first, second)
    }

    @Test
    fun newImageLoader_installsAnimatedThenGifDecoderAndOkHttpNetworkFetcher() {
        val context = ApplicationProvider.getApplicationContext<RippoApp>()
        val loader = context.newImageLoader(context)

        // @Config(sdk=35) >= API 28：AnimatedImageDecoder.Factory 应在 GifDecoder 前
        val animatedIndex = loader.components.decoderFactories.indexOfFirst { it is AnimatedImageDecoder.Factory }
        val gifIndex = loader.components.decoderFactories.indexOfFirst { it is GifDecoder.Factory }
        assertTrue("decoderFactories 应含 AnimatedImageDecoder.Factory", animatedIndex >= 0)
        assertTrue(
            "decoderFactories 应含 GifDecoder.Factory",
            gifIndex > animatedIndex,
        )
        assertTrue(
            "fetcherFactories 应含 OkHttp 网络取数工厂（coil3.network.NetworkFetcher\$Factory）",
            loader.components.fetcherFactories.any { (factory, _) ->
                factory.javaClass.name.contains("NetworkFetcher")
            },
        )
    }

    @Test
    fun newImageLoader_networkFetcherUsesIsolatedMediaClientWithInterceptor() {
        val context = ApplicationProvider.getApplicationContext<RippoApp>()
        val loader = context.newImageLoader(context)

        val networkFactories = loader.components.fetcherFactories.map { it.first }
            .filter { it.javaClass.name.contains("NetworkFetcher") }
        val mediaClients = networkFactories.mapNotNull { networkClientCallFactoryOf(it) as? OkHttpClient }

        assertTrue("应能从网络取数工厂解析出 OkHttpClient", mediaClients.isNotEmpty())
        assertTrue(
            "应有一个网络 client 挂 WeiboMediaHeaderInterceptor（应用层逐跳加 Referer/升 https）",
            mediaClients.any { client ->
                client.interceptors.any { it is WeiboMediaHeaderInterceptor }
            },
        )
        val mediaClient = mediaClients.first { client ->
            client.interceptors.any { it is WeiboMediaHeaderInterceptor }
        }
        assertTrue("媒体 client 必须 NO_COOKIES", mediaClient.cookieJar === CookieJar.NO_COOKIES)
        // 手动受控重定向在拦截器内闭环，客户端自身不开自动跟随
        assertFalse("媒体 client 应关闭自动重定向（拦截器手控 ≤5 跳）", mediaClient.followRedirects)
        assertFalse(mediaClient.followSslRedirects)
    }

    @Test
    fun newImageLoader_executesNetworkRequestThroughCoil() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<RippoApp>()
        val loader = context.newImageLoader(context)
        val pngBytes = Base64.decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
            Base64.DEFAULT,
        )
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "image/png")
                    .setBody(okio.Buffer().write(pngBytes)),
            )
            val request = ImageRequest.Builder(context)
                .data(server.url("/pixel.png").toString())
                .memoryCachePolicy(CachePolicy.DISABLED)
                .diskCachePolicy(CachePolicy.DISABLED)
                .build()

            val result = loader.execute(request)

            assertTrue("应成功解码: $result", result is SuccessResult)
            assertNotNull((result as SuccessResult).image)
            val recorded = server.takeRequest()
            assertEquals("/pixel.png", recorded.path)
            assertEquals(null, recorded.getHeader("Cookie"))
        } finally {
            server.shutdown()
        }
    }

    /** 反射取 coil3.network.NetworkFetcher$Factory 的 networkClientLazy.value → CallFactoryNetworkClient.callFactory。 */
    private fun networkClientCallFactoryOf(factory: Any): Any? = runCatching {
        val lazyField = factory.javaClass.getDeclaredField("networkClientLazy").apply { isAccessible = true }
        val networkClient = (lazyField.get(factory) as Lazy<*>).value
        val cfField = networkClient!!.javaClass.declaredFields.first { it.name == "callFactory" }
            .apply { isAccessible = true }
        cfField.get(networkClient)
    }.getOrNull()
}
