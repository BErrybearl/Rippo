package dev.rippo.app.data.media

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * Target bounding and JPEG compression settings for an upload quality tier.
 */
data class UploadCompressionSpec(
    /** Maximum allowed long side in pixels, or null to keep original bytes untouched. */
    val maxSidePx: Int?,
    /** JPEG compression quality in `0..100`. */
    val jpegQuality: Int,
)

/**
 * Output payload produced by [ImageUploadCompressor].
 */
data class CompressedUploadImage(
    val bytes: ByteArray,
    val fileName: String,
    val mimeType: String,
)

/**
 * Pure-Kotlin spec lookup supporting both Wave 5E names (`ORIGINAL` / `HIGH` / `STANDARD`)
 * and [UploadQuality] enum names (`SAVER`).
 */
fun uploadCompressionSpec(quality: String): UploadCompressionSpec =
    when (quality.trim().uppercase()) {
        "HIGH" -> UploadCompressionSpec(maxSidePx = 1920, jpegQuality = 85)
        "STANDARD", "SAVER" -> UploadCompressionSpec(maxSidePx = 1280, jpegQuality = 72)
        else -> UploadCompressionSpec(maxSidePx = null, jpegQuality = 95)
    }

/**
 * Pure-Kotlin helper that computes target `(width, height)` preserving aspect ratio
 * without ever upscaling.
 *
 * - `"ORIGINAL"` -> original dimensions unchanged
 * - `"HIGH"` -> max side 1920px (JPEG 85)
 * - `"STANDARD"` / `"SAVER"` -> max side 1280px (JPEG 72)
 */
fun computeScaledDimensions(
    width: Int,
    height: Int,
    quality: String,
): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return 0 to 0
    val maxSide = uploadCompressionSpec(quality).maxSidePx ?: return width to height
    val longest = maxOf(width, height)
    if (longest <= maxSide) return width to height
    val scale = maxSide.toDouble() / longest.toDouble()
    val scaledWidth = (width * scale).roundToInt().coerceAtLeast(1)
    val scaledHeight = (height * scale).roundToInt().coerceAtLeast(1)
    return scaledWidth to scaledHeight
}

/**
 * Android bitmap-backed image compressor for Weibo status uploads.
 * Never re-encodes `"ORIGINAL"` or animated GIFs; safely falls back to raw bytes
 * if decoding fails.
 */
object ImageUploadCompressor {

    fun computeScaledDimensions(
        width: Int,
        height: Int,
        quality: String,
    ): Pair<Int, Int> = dev.rippo.app.data.media.computeScaledDimensions(width, height, quality)

    fun jpegQualityFor(quality: String): Int = uploadCompressionSpec(quality).jpegQuality

    fun compress(
        rawBytes: ByteArray,
        quality: UploadQuality,
        fileName: String = "upload.jpg",
        mimeType: String = "image/jpeg",
    ): CompressedUploadImage = compress(
        rawBytes = rawBytes,
        quality = quality.name,
        fileName = fileName,
        mimeType = mimeType,
    )

    fun compress(
        rawBytes: ByteArray,
        quality: String,
        fileName: String = "upload.jpg",
        mimeType: String = "image/jpeg",
    ): CompressedUploadImage {
        val original = CompressedUploadImage(rawBytes, fileName, mimeType)
        if (rawBytes.isEmpty()) return original
        val spec = uploadCompressionSpec(quality)
        if (spec.maxSidePx == null) return original
        if (mimeType.equals("image/gif", ignoreCase = true)) return original

        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            val srcWidth = bounds.outWidth
            val srcHeight = bounds.outHeight
            if (srcWidth <= 0 || srcHeight <= 0) return@runCatching original

            val (targetWidth, targetHeight) = computeScaledDimensions(srcWidth, srcHeight, quality)
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(srcWidth, srcHeight, targetWidth, targetHeight)
            }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
                ?: return@runCatching original
            var scaled: Bitmap? = null
            try {
                val outputBitmap = if (decoded.width != targetWidth || decoded.height != targetHeight) {
                    Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true).also {
                        scaled = it
                    }
                } else {
                    decoded
                }
                val output = ByteArrayOutputStream()
                val compressedOk = outputBitmap.compress(
                    Bitmap.CompressFormat.JPEG,
                    spec.jpegQuality,
                    output,
                )
                if (!compressedOk) return@runCatching original
                val encoded = output.toByteArray()
                if (encoded.isEmpty()) return@runCatching original
                CompressedUploadImage(
                    bytes = encoded,
                    fileName = ensureJpgExtension(fileName),
                    mimeType = "image/jpeg",
                )
            } finally {
                val createdScaled = scaled
                if (createdScaled != null && createdScaled !== decoded && !createdScaled.isRecycled) {
                    createdScaled.recycle()
                }
                if (!decoded.isRecycled) {
                    decoded.recycle()
                }
            }
        }.getOrDefault(original)
    }

    fun compressFromUri(
        contentResolver: ContentResolver,
        uri: Uri,
        quality: String,
        fallbackName: String = "upload.jpg",
    ): Result<CompressedUploadImage> = runCatching {
        val mimeType = contentResolver.getType(uri) ?: "image/jpeg"
        val rawBytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("无法打开已选图片")
        require(rawBytes.isNotEmpty()) { "已选图片内容为空" }
        compress(
            rawBytes = rawBytes,
            quality = quality,
            fileName = fallbackName,
            mimeType = mimeType,
        )
    }

    private fun computeInSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        reqWidth: Int,
        reqHeight: Int,
    ): Int {
        var inSampleSize = 1
        if (srcHeight > reqHeight || srcWidth > reqWidth) {
            val halfHeight = srcHeight / 2
            val halfWidth = srcWidth / 2
            while ((halfHeight / inSampleSize) >= reqHeight &&
                (halfWidth / inSampleSize) >= reqWidth
            ) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun ensureJpgExtension(fileName: String): String {
        val base = fileName.substringBeforeLast('.', missingDelimiterValue = fileName)
            .ifBlank { "upload" }
        return "$base.jpg"
    }
}
