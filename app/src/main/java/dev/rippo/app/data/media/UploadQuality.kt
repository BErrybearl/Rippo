package dev.rippo.app.data.media

import kotlin.math.roundToInt

/**
 * 「图片上传的默认质量」（§W5E-3）。
 *
 * - [ORIGINAL] 原图：不改分辨率、不重编码
 * - [HIGH] 高清：长边压到 2048px，JPEG 90
 * - [SAVER] 省流：长边压到 1280px，JPEG 75
 */
enum class UploadQuality(
    val label: String,
    /** 长边上限（px）；null 表示不缩放（原图）。 */
    val maxLongEdgePx: Int?,
    val jpegQuality: Int,
) {
    ORIGINAL("原图", null, 100),
    HIGH("高清", 2048, 90),
    SAVER("省流", 1280, 75);

    /** 是否需要发送前重编码（原图直传，不做有损重编码）。 */
    val requiresReencode: Boolean
        get() = this != ORIGINAL

    companion object {
        val DEFAULT: UploadQuality = ORIGINAL

        val optionLabels: List<String>
            get() = entries.map { it.label }

        /** 按存储值（枚举 name，大小写不敏感）还原档位；无法识别时回退 [DEFAULT]。 */
        fun fromStoredValue(raw: String?): UploadQuality =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/**
 * 纯 Kotlin 的上传质量计算 helper（不依赖 Android / 位图库，可 JVM 单测）。
 */
object UploadQualityPlan {
    /**
     * 按 [quality] 的长边上限计算目标尺寸（保持宽高比）；不需要缩放时返回 null。
     * 非法宽高返回 null。
     */
    fun targetSize(width: Int, height: Int, quality: UploadQuality): Pair<Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val limit = quality.maxLongEdgePx ?: return null
        val longEdge = maxOf(width, height)
        if (longEdge <= limit) return null
        val scale = limit.toDouble() / longEdge.toDouble()
        val scaledWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val scaledHeight = (height * scale).roundToInt().coerceAtLeast(1)
        return scaledWidth to scaledHeight
    }

    /** 上传时的 JPEG 质量（0..100）；原图档 100 = 不重编码（见 [UploadQuality.requiresReencode]）。 */
    fun jpegQualityFor(quality: UploadQuality): Int = quality.jpegQuality

    /** 该尺寸是否会被当前质量档压缩（会走 [targetSize]）。 */
    fun shouldDownscale(width: Int, height: Int, quality: UploadQuality): Boolean =
        targetSize(width, height, quality) != null
}
