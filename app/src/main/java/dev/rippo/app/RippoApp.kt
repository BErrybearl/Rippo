package dev.rippo.app

import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.rippo.app.core.di.RippoContainer
import dev.rippo.app.media.createWeiboMediaOkHttpClient

/**
 * Application entry point for Rippo。
 *
 * 同时实现 Coil 3 的 [SingletonImageLoader.Factory]：全 App 共用同一 ImageLoader，
 * 网络层走独立的媒体 OkHttpClient（不带会话 Cookie），对 `*.sinaimg.cn` /
 * `*.weibocdn.com` 补 `Referer: https://weibo.com/` 并把 `http://` 升级为 `https://`，
 * 动图优先用平台 [AnimatedImageDecoder]（API 28+），其后回退 coil-gif 的
 * [GifDecoder]。
 */
class RippoApp : Application(), SingletonImageLoader.Factory {

    val container: RippoContainer by lazy { RippoContainer(this) }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val mediaClient = createWeiboMediaOkHttpClient()
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { mediaClient }))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                }
                add(GifDecoder.Factory())
            }
            .build()
    }
}
