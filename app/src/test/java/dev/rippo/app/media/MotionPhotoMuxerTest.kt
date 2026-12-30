package dev.rippo.app.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class MotionPhotoMuxerTest {

    @Test
    fun `muxJpeg injects official xmp and round-trips mp4 extraction`() {
        val jpeg = buildSyntheticJpeg(includeApp0 = true, includeExif = true)
        val mp4 = buildSyntheticMp4(payload = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05))

        val muxed = MotionPhotoMuxer.muxJpeg(
            jpegBytes = jpeg,
            mp4Bytes = mp4,
            presentationTimestampUs = 1_250_000L,
        )

        val validation = MotionPhotoMuxer.validate(muxed)
        assertTrue(validation.message, validation.isValid)
        assertEquals("image/jpeg", validation.imageMimeType)
        assertEquals(mp4.size, validation.mp4Length)
        assertEquals(muxed.size - mp4.size, validation.mp4Offset)

        val text = String(muxed, StandardCharsets.UTF_8)
        assertTrue(text.contains("""GCamera:MotionPhoto="1""""))
        assertTrue(text.contains("""GCamera:MotionPhotoVersion="1""""))
        assertTrue(text.contains("""GCamera:MotionPhotoPresentationTimestampUs="1250000""""))
        assertTrue(text.contains("""Item:Semantic="Primary""""))
        assertTrue(text.contains("""Item:Mime="image/jpeg""""))
        assertTrue(text.contains("""Item:Semantic="MotionPhoto""""))
        assertTrue(text.contains("""Item:Mime="video/mp4""""))
        assertTrue(text.contains("""Item:Length="${mp4.size}""""))

        val extracted = MotionPhotoMuxer.extractMp4(muxed)
        assertNotNull(extracted)
        assertArrayEquals(mp4, extracted)
    }

    @Test
    fun `muxJpeg replaces existing xmp segment while keeping exif`() {
        val oldXmp = "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta>old</x:xmpmeta>"
            .toByteArray(StandardCharsets.UTF_8)
        val jpeg = buildSyntheticJpeg(
            includeApp0 = false,
            includeExif = true,
            existingXmpPayload = oldXmp,
        )
        val mp4 = buildSyntheticMp4(payload = byteArrayOf(0x10, 0x20, 0x30))

        val muxed = MotionPhotoMuxer.muxJpeg(jpeg, mp4)
        val text = String(muxed, StandardCharsets.UTF_8)
        assertFalse(text.contains("<x:xmpmeta>old</x:xmpmeta>"))
        assertTrue(text.contains("Exif"))

        val validation = MotionPhotoMuxer.validate(muxed)
        assertTrue(validation.isValid)
        assertArrayEquals(mp4, MotionPhotoMuxer.extractMp4(muxed))
    }

    @Test
    fun `validate accepts heic still image with appended motion photo xmp and mp4`() {
        val mp4 = buildSyntheticMp4(payload = byteArrayOf(0x0A, 0x0B))
        val xmpBytes = MotionPhotoMuxer.buildXmp(
            imageMimeType = "image/heic",
            mp4Length = mp4.size.toLong(),
            presentationTimestampUs = 0L,
        ).toByteArray(StandardCharsets.UTF_8)
        val heic = ByteArrayOutputStream().apply {
            // 16-byte ftyp heic box + XMP packet + MP4
            write(byteArrayOf(0x00, 0x00, 0x00, 0x10))
            write("ftypheic".toByteArray(StandardCharsets.US_ASCII))
            write(byteArrayOf(0x00, 0x00, 0x00, 0x00))
            write(xmpBytes)
            write(mp4)
        }.toByteArray()

        val result = MotionPhotoMuxer.validate(heic)
        assertTrue(result.message, result.isValid)
        assertEquals("image/heic", result.imageMimeType)
        assertArrayEquals(mp4, MotionPhotoMuxer.extractMp4(heic))
    }

    @Test
    fun `validate and extract reject malformed motion photo data`() {
        val plainJpeg = buildSyntheticJpeg(includeApp0 = true, includeExif = false)
        val noXmpResult = MotionPhotoMuxer.validate(plainJpeg)
        assertFalse(noXmpResult.isValid)
        assertNull(MotionPhotoMuxer.extractMp4(plainJpeg))

        val mp4 = buildSyntheticMp4(payload = byteArrayOf(0x01, 0x02))
        val validMuxed = MotionPhotoMuxer.muxJpeg(plainJpeg, mp4)
        val truncated = validMuxed.copyOf(validMuxed.size - 1)
        val truncatedResult = MotionPhotoMuxer.validate(truncated)
        assertFalse(truncatedResult.isValid)
        assertNull(MotionPhotoMuxer.extractMp4(truncated))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `muxJpeg rejects non-jpeg input`() {
        MotionPhotoMuxer.muxJpeg(
            jpegBytes = byteArrayOf(0x00, 0x01, 0x02),
            mp4Bytes = buildSyntheticMp4(),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `muxJpeg rejects invalid mp4 without ftyp`() {
        MotionPhotoMuxer.muxJpeg(
            jpegBytes = buildSyntheticJpeg(includeApp0 = true, includeExif = false),
            mp4Bytes = byteArrayOf(0x00, 0x00, 0x00, 0x08, 0x6D, 0x64, 0x61, 0x74),
        )
    }

    @Test
    fun `muxJpeg rejects truncated jpeg without sos or eoi or with bad segment bounds`() {
        val validJpeg = buildSyntheticJpeg(includeApp0 = true, includeExif = true)
        val mp4 = buildSyntheticMp4(payload = byteArrayOf(0x01, 0x02))

        // Missing EOI (truncated right before FF D9)
        val missingEoi = validJpeg.copyOf(validJpeg.size - 2)
        assertThrowsIllegalArgument {
            MotionPhotoMuxer.muxJpeg(missingEoi, mp4)
        }

        // Missing SOS (SOI + APP0 + EOI)
        val missingSos = ByteArrayOutputStream().apply {
            write(0xFF)
            write(0xD8)
            writeSegment(this, 0xE0, "JFIF\u0000".toByteArray(StandardCharsets.US_ASCII))
            write(0xFF)
            write(0xD9)
        }.toByteArray()
        assertThrowsIllegalArgument {
            MotionPhotoMuxer.muxJpeg(missingSos, mp4)
        }

        // Segment length exceeding buffer
        val truncatedSegment = byteArrayOf(
            0xFF.toByte(),
            0xD8.toByte(),
            0xFF.toByte(),
            0xE0.toByte(),
            0x00,
            0x20,
            0x4A,
            0x46,
        )
        assertThrowsIllegalArgument {
            MotionPhotoMuxer.muxJpeg(truncatedSegment, mp4)
        }
    }

    @Test
    fun `muxJpeg and validate reject truncated mp4 containers while accepting ftyp plus moov`() {
        val jpeg = buildSyntheticJpeg(includeApp0 = true, includeExif = false)

        // ftyp only (no moov/mdat)
        val ftypOnly = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x00, 0x00, 0x00, 0x10))
            write("ftypisom".toByteArray(StandardCharsets.US_ASCII))
            write(byteArrayOf(0x00, 0x00, 0x02, 0x00))
        }.toByteArray()
        assertThrowsIllegalArgument {
            MotionPhotoMuxer.muxJpeg(jpeg, ftypOnly)
        }

        // ftyp + truncated mdat (declared 16 bytes, truncated to 12 bytes)
        val truncatedMp4 = buildSyntheticMp4(payload = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08))
            .let { it.copyOf(it.size - 4) }
        assertThrowsIllegalArgument {
            MotionPhotoMuxer.muxJpeg(jpeg, truncatedMp4)
        }

        // validate must also reject truncated MP4 even when XMP Item:Length matches truncated byte count
        val xmpWithTruncatedLen = MotionPhotoMuxer.buildXmp(
            imageMimeType = "image/jpeg",
            mp4Length = truncatedMp4.size.toLong(),
            presentationTimestampUs = 0L,
        ).toByteArray(StandardCharsets.UTF_8)
        val xmpPayload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII) + xmpWithTruncatedLen
        val corruptMotionPhoto = buildSyntheticJpeg(
            includeApp0 = true,
            includeExif = false,
            existingXmpPayload = xmpPayload,
        ) + truncatedMp4
        assertFalse(MotionPhotoMuxer.validate(corruptMotionPhoto).isValid)

        // ftyp + moov (without mdat) should be accepted
        val ftypPlusMoov = ByteArrayOutputStream().apply {
            write(ftypOnly)
            write(byteArrayOf(0x00, 0x00, 0x00, 0x08))
            write("moov".toByteArray(StandardCharsets.US_ASCII))
        }.toByteArray()
        val muxedMoov = MotionPhotoMuxer.muxJpeg(jpeg, ftypPlusMoov)
        assertTrue(MotionPhotoMuxer.validate(muxedMoov).isValid)
    }

    @Test
    fun `validate rejects motion photo whose jpeg portion is truncated before sos or eoi`() {
        val mp4 = buildSyntheticMp4(payload = byteArrayOf(0x01, 0x02))
        val xmpBytes = MotionPhotoMuxer.buildXmp(
            imageMimeType = "image/jpeg",
            mp4Length = mp4.size.toLong(),
            presentationTimestampUs = 0L,
        ).toByteArray(StandardCharsets.UTF_8)
        val xmpPayload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII) + xmpBytes
        val truncatedJpegWithXmp = ByteArrayOutputStream().apply {
            write(0xFF)
            write(0xD8)
            writeSegment(this, 0xE1, xmpPayload)
            // Missing SOS & EOI
            write(mp4)
        }.toByteArray()

        assertFalse(MotionPhotoMuxer.validate(truncatedJpegWithXmp).isValid)
    }

    @Test
    fun `buildXmp and muxJpeg write real utf8 bom in xpacket`() {
        val xmp = MotionPhotoMuxer.buildXmp(
            imageMimeType = "image/jpeg",
            mp4Length = 24L,
            presentationTimestampUs = 0L,
        )
        assertTrue(xmp.startsWith("<?xpacket begin=\"\uFEFF\" id=\""))
        assertFalse(xmp.contains("begin=\"?\""))

        val jpeg = buildSyntheticJpeg(includeApp0 = true, includeExif = true)
        val mp4 = buildSyntheticMp4(payload = byteArrayOf(0x01, 0x02))
        val muxed = MotionPhotoMuxer.muxJpeg(jpeg, mp4)
        val marker = "<?xpacket begin=\"".toByteArray(StandardCharsets.UTF_8)
        val markerIdx = findBytes(muxed, marker)
        assertTrue(markerIdx >= 0)
        val bomStart = markerIdx + marker.size
        assertEquals(0xEF.toByte(), muxed[bomStart])
        assertEquals(0xBB.toByte(), muxed[bomStart + 1])
        assertEquals(0xBF.toByte(), muxed[bomStart + 2])
    }

    @Test
    fun `muxJpeg inserts xmp app1 after leading app0 and exif app1 segments`() {
        val mp4 = buildSyntheticMp4(payload = byteArrayOf(0x01, 0x02))

        val withApp0AndExif = MotionPhotoMuxer.muxJpeg(
            buildSyntheticJpeg(includeApp0 = true, includeExif = true),
            mp4,
        )
        val app0Offset = findBytes(withApp0AndExif, "JFIF\u0000".toByteArray(StandardCharsets.US_ASCII))
        val exifOffset = findBytes(withApp0AndExif, "Exif\u0000\u0000".toByteArray(StandardCharsets.US_ASCII))
        val xmpOffset = findBytes(withApp0AndExif, "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII))
        assertTrue(app0Offset in 0 until exifOffset)
        assertTrue(exifOffset in 0 until xmpOffset)

        val exifOnly = MotionPhotoMuxer.muxJpeg(
            buildSyntheticJpeg(includeApp0 = false, includeExif = true),
            mp4,
        )
        val exifOnlyOffset = findBytes(exifOnly, "Exif\u0000\u0000".toByteArray(StandardCharsets.US_ASCII))
        val xmpAfterExifOffset = findBytes(exifOnly, "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII))
        assertEquals(6, exifOnlyOffset) // SOI(2) + FF E1 len(2) = 4 bytes before "Exif\0\0"
        assertTrue(exifOnlyOffset < xmpAfterExifOffset)
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    private fun findBytes(source: ByteArray, target: ByteArray): Int {
        for (index in 0..(source.size - target.size)) {
            var match = true
            for (offset in target.indices) {
                if (source[index + offset] != target[offset]) {
                    match = false
                    break
                }
            }
            if (match) return index
        }
        return -1
    }

    private fun buildSyntheticJpeg(
        includeApp0: Boolean,
        includeExif: Boolean,
        existingXmpPayload: ByteArray? = null,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        // SOI
        out.write(0xFF)
        out.write(0xD8)

        if (includeApp0) {
            val jfif = "JFIF\u0000\u0001\u0001\u0000\u0000\u0001\u0000\u0001\u0000\u0000"
                .toByteArray(StandardCharsets.US_ASCII)
            writeSegment(out, 0xE0, jfif)
        }
        if (includeExif) {
            val exif = "Exif\u0000\u0000II*\u0000".toByteArray(StandardCharsets.US_ASCII)
            writeSegment(out, 0xE1, exif)
        }
        if (existingXmpPayload != null) {
            writeSegment(out, 0xE1, existingXmpPayload)
        }

        // SOS marker + minimal entropy scan + EOI
        out.write(0xFF)
        out.write(0xDA)
        out.write(0x00)
        out.write(0x04)
        out.write(0x01)
        out.write(0x00)
        out.write(0xAA)
        out.write(0xBB)
        out.write(0xFF)
        out.write(0xD9)
        return out.toByteArray()
    }

    private fun writeSegment(out: ByteArrayOutputStream, marker: Int, payload: ByteArray) {
        val length = payload.size + 2
        out.write(0xFF)
        out.write(marker)
        out.write((length ushr 8) and 0xFF)
        out.write(length and 0xFF)
        out.write(payload)
    }

    private fun buildSyntheticMp4(payload: ByteArray = byteArrayOf(0x00)): ByteArray {
        val out = ByteArrayOutputStream()
        // 16-byte ftyp isom box
        out.write(byteArrayOf(0x00, 0x00, 0x00, 0x10))
        out.write("ftypisom".toByteArray(StandardCharsets.US_ASCII))
        out.write(byteArrayOf(0x00, 0x00, 0x02, 0x00))
        // mdat box containing payload
        val mdatSize = 8 + payload.size
        out.write((mdatSize ushr 24) and 0xFF)
        out.write((mdatSize ushr 16) and 0xFF)
        out.write((mdatSize ushr 8) and 0xFF)
        out.write(mdatSize and 0xFF)
        out.write("mdat".toByteArray(StandardCharsets.US_ASCII))
        out.write(payload)
        return out.toByteArray()
    }
}
