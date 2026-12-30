package dev.rippo.app.media

import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
import java.util.Locale

/**
 * 已解析的微博媒体地址。
 *
 * [originalUrl] 始终是主媒体地址；图片、动图和实况图会转换成尽量无水印的原图，
 * 视频则原样保留。[liveVideoUrl] 只用于实况图，解析过程不会修改其中的实况元数据。
 */
data class ResolvedWeiboMedia(
    val id: String,
    val type: MediaType,
    val originalUrl: String,
    val thumbnailUrl: String,
    val liveVideoUrl: String?,
) {
    val imageUrl: String get() = originalUrl

    val isGif: Boolean
        get() = type == MediaType.GIF || originalUrl.urlPath().endsWith(".gif", ignoreCase = true)

    val isLivePhoto: Boolean
        get() = type == MediaType.LIVE_PHOTO && !liveVideoUrl.isNullOrBlank()
}

/**
 * 将微博常见的图片尺寸路径转换为原图路径。
 *
 * 转换只作用于 sinaimg.cn 及其子域名，不修改查询参数和片段，因此实况图附带的
 * 元数据会被完整保留。GIF 统一使用 large 路径，避免部分节点不提供 oslarge 动图。
 */
object WeiboImageUrlResolver {
    private val sizeSegments = setOf(
        "thumbnail",
        "bmiddle",
        "mw690",
        "mw1024",
        "mw2000",
        "orj360",
        "orj480",
        "wap180",
        "wap240",
        "wap360",
        "wap720",
        "wap800",
        "small",
        "square",
        "thumb150",
        "thumb180",
        "thumb300",
        "large",
    )

    private val originalSegments = setOf("oslarge", "original", "largest")

    private val httpUrlPattern = Regex(
        """^([a-zA-Z][a-zA-Z0-9+.-]*:)?//([^/?#]+)(/[^?#]*)?(\?[^#]*)?(#.*)?$""",
    )

    fun resolveUrl(
        url: String,
        preferUnwatermarked: Boolean = true,
        isGifHint: Boolean = false,
    ): String {
        if (url.isBlank()) return url

        val match = httpUrlPattern.matchEntire(url) ?: return url
        val authority = match.groupValues[2]
        val host = authority
            .substringAfterLast('@')
            .substringBefore(':')
            .trim('[', ']')
            .lowercase(Locale.ROOT)
        if (host != "sinaimg.cn" && !host.endsWith(".sinaimg.cn")) return url

        val path = match.groupValues[3]
        if (path.isBlank()) return url

        val parts = path.split('/')
        val sizeIndex = parts.indexOfFirst { it.lowercase(Locale.ROOT) in sizeSegments }
        if (sizeIndex < 0) return url

        val currentSegment = parts[sizeIndex].lowercase(Locale.ROOT)
        if (currentSegment in originalSegments) return url

        val isGif = isGifHint || path.endsWith(".gif", ignoreCase = true)
        val targetSegment = when {
            isGif -> "large"
            preferUnwatermarked -> "oslarge"
            else -> "large"
        }
        if (currentSegment == targetSegment) return url

        val updatedParts = parts.toMutableList()
        updatedParts[sizeIndex] = targetSegment
        val updatedPath = updatedParts.joinToString("/")
        val prefix = buildString {
            append(match.groupValues[1])
            append("//")
            append(authority)
        }
        return buildString {
            append(prefix)
            append(updatedPath)
            append(match.groupValues[4])
            append(match.groupValues[5])
        }
    }

    fun resolveMedia(media: RippoMedia, preferUnwatermarked: Boolean = true): ResolvedWeiboMedia {
        val sourceUrl = media.originalUrl.ifBlank { media.thumbnailUrl }
        val resolvedOriginal = if (media.type == MediaType.VIDEO) {
            sourceUrl
        } else {
            resolveUrl(
                url = sourceUrl,
                preferUnwatermarked = preferUnwatermarked,
                isGifHint = media.type == MediaType.GIF,
            )
        }
        val resolvedThumbnail = resolveUrl(
            url = media.thumbnailUrl,
            preferUnwatermarked = preferUnwatermarked,
            isGifHint = media.type == MediaType.GIF,
        )
        val liveVideoUrl = when {
            media.type != MediaType.LIVE_PHOTO -> null
            else -> media.liveVideoUrl?.takeIf { it.isNotBlank() }
        }
        return ResolvedWeiboMedia(
            id = media.id,
            type = media.type,
            originalUrl = resolvedOriginal,
            thumbnailUrl = resolvedThumbnail,
            liveVideoUrl = liveVideoUrl,
        )
    }
}

private fun String.urlPath(): String {
    val withoutFragment = substringBefore('#')
    val queryIndex = withoutFragment.indexOf('?')
    val withoutQuery = if (queryIndex >= 0) withoutFragment.substring(0, queryIndex) else withoutFragment
    val hostStart = withoutQuery.indexOf("://")
    if (hostStart < 0) return withoutQuery
    val pathStart = withoutQuery.indexOf('/', hostStart + 3)
    return if (pathStart >= 0) withoutQuery.substring(pathStart) else ""
}
