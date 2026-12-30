package dev.rippo.app

import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dev.rippo.app.core.di.RippoContainer
import dev.rippo.app.media.createWeiboMediaOkHttpClient
import okio.Path.Companion.toOkioPath

/** 图片内存缓存上限占应用可用内存的比例（20%~25% 区间取 25%，减少信息流头像/缩略图重复解码）。 */
internal const val RIPPO_IMAGE_MEMORY_CACHE_PERCENT = 0.25

/** 图片磁盘缓存上限：256 MB。 */
internal const val RIPPO_IMAGE_DISK_CACHE_MAX_BYTES = 256L * 1024 * 1024

/** 图片磁盘缓存目录名（位于应用 cacheDir 下）。 */
internal const val RIPPO_IMAGE_DISK_CACHE_DIR_NAME = "rippo_image_cache"

/**
 * Application entry point for Rippo。
 *
 * 同时实现 Coil 3 的 [SingletonImageLoader.Factory]：全 App 共用同一 ImageLoader，
 * 网络层走独立的媒体 OkHttpClient（不带会话 Cookie），对 `*.sinaimg.cn` /
 * `*.weibocdn.com` 补 `Referer: https://weibo.com/` 并把 `http://` 升级为 `https://`，
 * 动图优先用平台 [AnimatedImageDecoder]（API 28+），其后回退 coil-gif 的
 * [GifDecoder]。
 *
 * 缓存策略在此显式配置（不依赖 Coil 默认值）：
 * - 内存缓存：可用内存的 [RIPPO_IMAGE_MEMORY_CACHE_PERCENT]（25%）并开启强引用，
 *   保证头像/缩略图在信息流滚动、页面重进时仍能直接命中；
 * - 磁盘缓存：上限 256 MB，统一落到 `cacheDir/rippo_image_cache`；
 * - 全局关闭 crossfade：图片成功即整图直接上屏，避免高刷信息流里淡入过渡造成“闪一下”。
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
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, RIPPO_IMAGE_MEMORY_CACHE_PERCENT)
                    .strongReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve(RIPPO_IMAGE_DISK_CACHE_DIR_NAME).toOkioPath())
                    .maxSizeBytes(RIPPO_IMAGE_DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .crossfade(false)
            .build()
    }
}
