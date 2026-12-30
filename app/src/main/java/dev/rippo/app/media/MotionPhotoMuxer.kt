package dev.rippo.app.media

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Motion Photo 的校验结果。
 *
 * [mp4Offset] 和 [mp4Length] 在有效时指向拼接在静态图末尾的 MP4 数据。
 */
data class ValidationResult(
    val isValid: Boolean,
    val message: String,
    val imageMimeType: String? = null,
    val mp4Offset: Int = -1,
    val mp4Length: Int = 0,
)

/**
 * 纯 Kotlin 的轻量 Motion Photo 封装器。
 *
 * 输出格式遵循 Android 相册常用的 XMP Motion Photo 约定：静态图在前，MP4 必须占据
 * 文件末尾的全部剩余字节。这里不解析视频编码，只负责容器拼接、XMP 写入和结构校验。
 */
object MotionPhotoMuxer {
    const val GCAMERA_NAMESPACE = "http://ns.google.com/photos/1.0/camera/"
    const val CONTAINER_NAMESPACE = "http://ns.google.com/photos/1.0/container/"
    const val ITEM_NAMESPACE = "http://ns.google.com/photos/1.0/container/item/"

    private const val XMP_APP1_HEADER = "http://ns.adobe.com/xap/1.0/"
    private const val XMP_BOM = "\uFEFF"
    private val XMP_APP1_IDENTIFIER = "$XMP_APP1_HEADER\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val EXIF_APP1_IDENTIFIER = "Exif\u0000\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val XMP_START = "<x:xmpmeta".toByteArray(StandardCharsets.US_ASCII)
    private val XMP_END = "</x:xmpmeta>".toByteArray(StandardCharsets.US_ASCII)

    private val motionPhotoFlagPattern =
        Regex("""GCamera:MotionPhoto\s*=\s*["']1["']""")
    private val itemPattern = Regex("""<Container:Item\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val semanticPattern =
        Regex("""Item:Semantic\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val lengthPattern =
        Regex("""Item:Length\s*=\s*["'](\d+)["']""", RegexOption.IGNORE_CASE)

    private data class JpegSegment(
        val start: Int,
        val end: Int,
        val marker: Int,
        val isXmp: Boolean,
        val isExif: Boolean,
    )

    private data class JpegHeader(
        val headerEnd: Int,
        val segments: List<JpegSegment>,
    )

    private sealed interface JpegParseResult {
        data class Valid(val header: JpegHeader) : JpegParseResult
        data class Invalid(val message: String) : JpegParseResult
    }

    fun muxJpeg(
        jpegBytes: ByteArray,
        mp4Bytes: ByteArray,
        presentationTimestampUs: Long = 0L,
    ): ByteArray {
        require(presentationTimestampUs >= 0L) { "实况图时间戳不能为负数" }
        val parsed = parseJpeg(jpegBytes)
        require(parsed is JpegParseResult.Valid) {
            (parsed as JpegParseResult.Invalid).message
        }
        require(isValidMp4Container(mp4Bytes, 0, mp4Bytes.size)) {
            "视频不是有效的完整 MP4 容器（需要 ftyp 及 moov/mdat）"
        }

        val header = parsed.header
        val xmpSegment = buildXmpSegment(
            imageMimeType = "image/jpeg",
            mp4Length = mp4Bytes.size.toLong(),
            presentationTimestampUs = presentationTimestampUs,
        )

        var leadingCount = 0
        while (leadingCount < header.segments.size) {
            val segment = header.segments[leadingCount]
            if (segment.marker == 0xE0 || segment.isExif || segment.isXmp) {
                leadingCount++
            } else {
                break
            }
        }

        val output = ByteArrayOutputStream(jpegBytes.size + xmpSegment.size + mp4Bytes.size)
        output.write(jpegBytes, 0, 2)
        for (index in 0 until leadingCount) {
            val segment = header.segments[index]
            if (!segment.isXmp) {
                output.write(jpegBytes, segment.start, segment.end - segment.start)
            }
        }
        output.write(xmpSegment)
        for (index in leadingCount until header.segments.size) {
            val segment = header.segments[index]
            if (!segment.isXmp) {
                output.write(jpegBytes, segment.start, segment.end - segment.start)
            }
        }
        if (header.headerEnd < jpegBytes.size) {
            output.write(jpegBytes, header.headerEnd, jpegBytes.size - header.headerEnd)
        }
        output.write(mp4Bytes)
        return output.toByteArray()
    }

    fun validate(motionPhotoBytes: ByteArray): ValidationResult {
        val imageMimeType = detectStillImageMimeType(motionPhotoBytes)
            ?: return ValidationResult(false, "文件开头不是受支持的 JPEG 或 HEIC 静态图")

        val xmp = extractXmp(motionPhotoBytes)
            ?: return ValidationResult(false, "未找到 Adobe XMP 元数据", imageMimeType)

        if (!motionPhotoFlagPattern.containsMatchIn(xmp)) {
            return ValidationResult(false, "XMP 未标记 MotionPhoto=\"1\"", imageMimeType)
        }

        val motionLength = findMotionPhotoLength(xmp)
            ?: return ValidationResult(false, "XMP 未提供有效的 MotionPhoto 长度", imageMimeType)
        if (motionLength <= 0L || motionLength > motionPhotoBytes.size.toLong()) {
            return ValidationResult(false, "MotionPhoto 长度超出文件范围", imageMimeType)
        }

        val length = motionLength.toInt()
        val offset = motionPhotoBytes.size - length
        if (imageMimeType == "image/jpeg") {
            val parsedJpeg = parseJpeg(motionPhotoBytes, limit = offset)
            if (parsedJpeg is JpegParseResult.Invalid) {
                return ValidationResult(false, parsedJpeg.message, imageMimeType)
            }
        }
        if (!isValidMp4Container(motionPhotoBytes, offset, length)) {
            return ValidationResult(false, "文件末尾不是有效的完整 MP4 容器", imageMimeType)
        }

        return ValidationResult(
            isValid = true,
            message = "有效的 Motion Photo",
            imageMimeType = imageMimeType,
            mp4Offset = offset,
            mp4Length = length,
        )
    }

    fun extractMp4(motionPhotoBytes: ByteArray): ByteArray? {
        val result = validate(motionPhotoBytes)
        if (!result.isValid || result.mp4Length <= 0) return null
        return motionPhotoBytes.copyOfRange(
            result.mp4Offset,
            result.mp4Offset + result.mp4Length,
        )
    }

    internal fun buildXmp(
        imageMimeType: String,
        mp4Length: Long,
        presentationTimestampUs: Long,
    ): String {
        return """
            <?xpacket begin="$XMP_BOM" id="W5M0MpCehiHzreSzNTczkc9d"?>
            <x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Rippo">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description rdf:about=""
                xmlns:GCamera="$GCAMERA_NAMESPACE"
                xmlns:Container="$CONTAINER_NAMESPACE"
                xmlns:Item="$ITEM_NAMESPACE"
                GCamera:MotionPhoto="1"
                GCamera:MotionPhotoVersion="1"
                GCamera:MotionPhotoPresentationTimestampUs="$presentationTimestampUs">
               <Container:Directory>
                <rdf:Seq>
                 <rdf:li rdf:parseType="Resource">
                  <Container:Item Item:Semantic="Primary" Item:Mime="$imageMimeType" Item:Length="0" Item:Padding="0"/>
                 </rdf:li>
                 <rdf:li rdf:parseType="Resource">
                  <Container:Item Item:Semantic="MotionPhoto" Item:Mime="video/mp4" Item:Length="$mp4Length" Item:Padding="0"/>
                 </rdf:li>
                </rdf:Seq>
               </Container:Directory>
              </rdf:Description>
             </rdf:RDF>
            </x:xmpmeta>
            <?xpacket end="w"?>
        """.trimIndent()
    }

    private fun buildXmpSegment(
        imageMimeType: String,
        mp4Length: Long,
        presentationTimestampUs: Long,
    ): ByteArray {
        val xmlBytes = buildXmp(
            imageMimeType = imageMimeType,
            mp4Length = mp4Length,
            presentationTimestampUs = presentationTimestampUs,
        ).toByteArray(StandardCharsets.UTF_8)
        val payloadSize = XMP_APP1_IDENTIFIER.size + xmlBytes.size
        val segmentLength = payloadSize + 2
        require(segmentLength <= 0xFFFF) { "XMP 元数据超过 JPEG APP1 段长度上限" }

        val output = ByteArrayOutputStream(segmentLength + 2)
        output.write(0xFF)
        output.write(0xE1)
        output.write((segmentLength ushr 8) and 0xFF)
        output.write(segmentLength and 0xFF)
        output.write(XMP_APP1_IDENTIFIER)
        output.write(xmlBytes)
        return output.toByteArray()
    }

    private fun parseJpeg(bytes: ByteArray, limit: Int = bytes.size): JpegParseResult {
        if (limit < 4 || limit > bytes.size || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) {
            return JpegParseResult.Invalid("静态图不是有效的 JPEG 数据")
        }

        val segments = mutableListOf<JpegSegment>()
        var cursor = 2
        var headerEnd = -1
        var seenSos = false
        var seenEoi = false

        while (cursor < limit) {
            if (bytes[cursor] != 0xFF.toByte()) {
                return JpegParseResult.Invalid("JPEG 头部存在无效标记")
            }

            while (cursor < limit && bytes[cursor] == 0xFF.toByte()) {
                cursor++
            }
            if (cursor >= limit) {
                return JpegParseResult.Invalid("JPEG 头部不完整")
            }

            val markerPosition = cursor - 1
            val marker = bytes[cursor].toInt() and 0xFF
            cursor++

            if (marker == 0x00) {
                return JpegParseResult.Invalid("JPEG 头部存在无效标记")
            }
            if (marker == 0xD8) {
                return JpegParseResult.Invalid("JPEG 中出现重复的 SOI")
            }
            if (marker == 0xD9) {
                if (!seenSos) {
                    return JpegParseResult.Invalid("JPEG 缺少 SOS 图像扫描数据")
                }
                seenEoi = true
                break
            }
            if (marker == 0x01 || marker in 0xD0..0xD7) {
                continue
            }

            if (cursor + 2 > limit) {
                return JpegParseResult.Invalid("JPEG 段缺少长度字段")
            }
            val segmentLength = ((bytes[cursor].toInt() and 0xFF) shl 8) or
                (bytes[cursor + 1].toInt() and 0xFF)
            if (segmentLength < 2) {
                return JpegParseResult.Invalid("JPEG 段长度无效")
            }
            val segmentEnd = cursor + segmentLength
            if (segmentEnd > limit) {
                return JpegParseResult.Invalid("JPEG 段超出文件范围")
            }

            if (!seenSos && marker != 0xDA) {
                val payloadStart = cursor + 2
                val isXmp = marker == 0xE1 && startsWith(
                    bytes,
                    payloadStart,
                    segmentEnd,
                    XMP_APP1_IDENTIFIER,
                )
                val isExif = marker == 0xE1 && startsWith(
                    bytes,
                    payloadStart,
                    segmentEnd,
                    EXIF_APP1_IDENTIFIER,
                )
                segments += JpegSegment(
                    start = markerPosition,
                    end = segmentEnd,
                    marker = marker,
                    isXmp = isXmp,
                    isExif = isExif,
                )
            }
            cursor = segmentEnd

            if (marker == 0xDA) {
                if (!seenSos) {
                    seenSos = true
                    headerEnd = markerPosition
                }
                var foundNextMarker = false
                while (cursor < limit) {
                    if (bytes[cursor] != 0xFF.toByte()) {
                        cursor++
                        continue
                    }
                    while (cursor < limit && bytes[cursor] == 0xFF.toByte()) {
                        cursor++
                    }
                    if (cursor >= limit) {
                        return JpegParseResult.Invalid("JPEG 扫描数据在标记处截断")
                    }
                    val nextMarker = bytes[cursor].toInt() and 0xFF
                    cursor++
                    if (nextMarker == 0x00 || nextMarker == 0x01 || nextMarker in 0xD0..0xD7) {
                        continue
                    }
                    cursor -= 2
                    foundNextMarker = true
                    break
                }
                if (!foundNextMarker) {
                    return JpegParseResult.Invalid("JPEG 缺少 EOI 结束标记")
                }
            }
        }

        if (!seenSos) {
            return JpegParseResult.Invalid("JPEG 缺少 SOS 图像扫描数据")
        }
        if (!seenEoi || headerEnd < 2) {
            return JpegParseResult.Invalid("JPEG 缺少 EOI 结束标记")
        }

        return JpegParseResult.Valid(
            JpegHeader(
                headerEnd = headerEnd,
                segments = segments,
            ),
        )
    }

    private fun extractXmp(bytes: ByteArray): String? {
        val identifierIndex = indexOf(bytes, XMP_APP1_IDENTIFIER)
        if (identifierIndex >= 4) {
            val markerStart = identifierIndex - 4
            val hasApp1Marker = bytes[markerStart] == 0xFF.toByte() &&
                bytes[markerStart + 1] == 0xE1.toByte()
            if (hasApp1Marker) {
                val segmentLength = ((bytes[markerStart + 2].toInt() and 0xFF) shl 8) or
                    (bytes[markerStart + 3].toInt() and 0xFF)
                val xmlStart = identifierIndex + XMP_APP1_IDENTIFIER.size
                val xmlEnd = markerStart + 2 + segmentLength
                if (segmentLength >= 2 && xmlStart < xmlEnd && xmlEnd <= bytes.size) {
                    return String(bytes, xmlStart, xmlEnd - xmlStart, StandardCharsets.UTF_8)
                }
            }
        }

        val xmpStart = indexOf(bytes, XMP_START)
        if (xmpStart >= 0) {
            val xmpEndIndex = indexOf(bytes, XMP_END, xmpStart + XMP_START.size)
            if (xmpEndIndex >= 0) {
                val xmlEnd = xmpEndIndex + XMP_END.size
                return String(bytes, xmpStart, xmlEnd - xmpStart, StandardCharsets.UTF_8)
            }
        }
        return null
    }

    private fun findMotionPhotoLength(xmp: String): Long? {
        for (match in itemPattern.findAll(xmp)) {
            val tag = match.value
            val semantic = semanticPattern.find(tag)?.groupValues?.getOrNull(1)
            if (!semantic.equals("MotionPhoto", ignoreCase = true)) continue
            return lengthPattern.find(tag)?.groupValues?.getOrNull(1)?.toLongOrNull()
        }
        return null
    }

    private fun detectStillImageMimeType(bytes: ByteArray): String? {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
            return "image/jpeg"
        }
        if (bytes.size >= 12 && asciiEquals(bytes, 4, "ftyp")) {
            val brand = String(bytes, 8, 4, StandardCharsets.US_ASCII).lowercase()
            if (brand == "heic" || brand == "heix" || brand == "hevc" ||
                brand == "hevx" || brand == "mif1" || brand == "msf1"
            ) {
                return "image/heic"
            }
        }
        return null
    }

    private fun isValidMp4Container(bytes: ByteArray, offset: Int, availableLength: Int): Boolean {
        if (offset < 0 || availableLength < 16 || offset + availableLength > bytes.size) return false
        val end = offset + availableLength
        var cursor = offset
        var isFirstBox = true
        var hasMoov = false
        var hasMdat = false

        while (cursor < end) {
            val remaining = (end - cursor).toLong()
            if (remaining < 8L) return false

            val size32 = readUInt32BigEndian(bytes, cursor)
            val isFtyp = asciiEquals(bytes, cursor + 4, "ftyp")
            val isMoov = asciiEquals(bytes, cursor + 4, "moov")
            val isMdat = asciiEquals(bytes, cursor + 4, "mdat")

            if (isFirstBox) {
                if (!isFtyp) return false
                isFirstBox = false
            }

            val boxSize = if (size32 == 1L) {
                if (remaining < 16L) return false
                val largeSize = readInt64BigEndian(bytes, cursor + 8)
                if (largeSize < 16L) return false
                largeSize
            } else {
                if (size32 < 8L) return false
                size32
            }

            if (boxSize > remaining) return false
            if (isMoov) hasMoov = true
            if (isMdat) hasMdat = true
            cursor += boxSize.toInt()
        }

        return !isFirstBox && (hasMoov || hasMdat)
    }

    private fun readUInt32BigEndian(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
    }

    private fun readInt64BigEndian(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xFF) shl 56) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 48) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 40) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 32) or
            ((bytes[offset + 4].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 5].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 6].toLong() and 0xFF) shl 8) or
            (bytes[offset + 7].toLong() and 0xFF)
    }

    private fun startsWith(
        source: ByteArray,
        start: Int,
        end: Int,
        prefix: ByteArray,
    ): Boolean {
        if (start < 0 || start + prefix.size > end) return false
        for (index in prefix.indices) {
            if (source[start + index] != prefix[index]) return false
        }
        return true
    }

    private fun indexOf(source: ByteArray, target: ByteArray, start: Int = 0): Int {
        if (target.isEmpty()) return start.coerceAtMost(source.size)
        val lastStart = source.size - target.size
        for (index in start.coerceAtLeast(0)..lastStart) {
            var matched = true
            for (offset in target.indices) {
                if (source[index + offset] != target[offset]) {
                    matched = false
                    break
                }
            }
            if (matched) return index
        }
        return -1
    }

    private fun asciiEquals(source: ByteArray, offset: Int, expected: String): Boolean {
        if (offset < 0 || offset + expected.length > source.size) return false
        for (index in expected.indices) {
            if ((source[offset + index].toInt() and 0xFF) != expected[index].code) return false
        }
        return true
    }
}
