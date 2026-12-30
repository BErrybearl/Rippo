package dev.rippo.app.data.media

/**
 * 「微博图片加载质量」的四个档位（§W5D-2）。
 *
 * - [AUTO]：自动 —— 不改写 URL，沿用调用方传入的地址
 * - [SAVER]：省流 —— sinaimg `orj360` 规格路径
 * - [HIGH]：高清 —— sinaimg `mw690` 规格路径
 * - [ORIGINAL]：原图 —— sinaimg `large` 规格路径（原图直链）
 */
enum class ImageQuality(val label: String, val spec: String?) {
    AUTO("自动", null),
    SAVER("省流", "orj360"),
    HIGH("高清", "mw690"),
    ORIGINAL("原图", "large"),
}

/**
 * 纯 Kotlin 的 sinaimg 规格路径映射（不依赖 Android / 网络，可 JVM 单测）。
 *
 * 只改写 sinaimg.cn 及其子域名 URL 的规格路径段（`orj360` / `mw690` / `large` …），
 * 不改查询参数与片段；非 sinaimg URL、找不到规格段时原样返回。
 * GIF 统一走 `large`（部分节点不提供 `orj360` 动图）。
 */
object ImageQualityUrls {
    private val SIZE_SEGMENTS = setOf(
        "thumbnail",
        "bmiddle",
        "mw690",
        "mw1024",
        "mw2000",
        "orj180",
        "orj360",
        "orj480",
        "orj960",
        "orj1080",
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
        "oslarge",
        "original",
        "largest",
    )

    private val URL_PATTERN = Regex(
        """^([a-zA-Z][a-zA-Z0-9+.-]*:)?//([^/?#]+)(/[^?#]*)?(\?[^#]*)?(#.*)?$""",
    )

    /** 按存储值（枚举 name，大小写不敏感）还原档位；无法识别时回退 [ImageQuality.AUTO]。 */
    fun fromStoredValue(raw: String?): ImageQuality =
        ImageQuality.entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
            ?: ImageQuality.AUTO

    /** 设置页「微博图片加载质量」单选行的选项文案（与枚举顺序一致）。 */
    val optionLabels: List<String> get() = ImageQuality.entries.map { it.label }

    /**
     * 把微博图片 URL 按 [quality] 改写成对应 sinaimg 规格路径。
     *
     * @return 改写后的 URL；[ImageQuality.AUTO]、非 sinaimg 域名或无法识别规格段时原样返回。
     */
    fun urlFor(url: String, quality: ImageQuality): String {
        if (url.isBlank()) return url
        val targetSpec = quality.spec ?: return url
        val match = URL_PATTERN.matchEntire(url) ?: return url
        val authority = match.groupValues[2]
        val host = authority
            .substringAfterLast('@')
            .substringBefore(':')
            .trim('[', ']')
            .lowercase()
        if (host != "sinaimg.cn" && !host.endsWith(".sinaimg.cn")) return url

        val path = match.groupValues[3]
        if (path.isBlank()) return url
        val parts = path.split('/')
        val sizeIndex = parts.indexOfFirst { it.lowercase() in SIZE_SEGMENTS }
        if (sizeIndex < 0) return url

        // GIF 动图只有 large 规格保证可动；其它档位一律走 large。
        val segment = if (path.endsWith(".gif", ignoreCase = true)) "large" else targetSpec
        if (parts[sizeIndex].equals(segment, ignoreCase = true)) return url
        val updatedParts = parts.toMutableList()
        updatedParts[sizeIndex] = segment

        return buildString {
            append(match.groupValues[1])
            append("//")
            append(authority)
            append(updatedParts.joinToString("/"))
            append(match.groupValues[4])
            append(match.groupValues[5])
        }
    }

    /** 便捷重载：直接传存储的枚举 name（如偏好字段的字符串值）。 */
    fun urlForStoredValue(rawQuality: String?, url: String): String = urlFor(url, fromStoredValue(rawQuality))
}
