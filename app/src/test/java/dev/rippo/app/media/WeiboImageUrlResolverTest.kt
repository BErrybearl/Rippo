package dev.rippo.app.media

import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeiboImageUrlResolverTest {

    @Test
    fun `resolves common weibo size segments to unwatermarked oslarge`() {
        val cases = listOf("thumbnail", "bmiddle", "orj360", "orj480", "mw690", "mw1024", "mw2000", "large")
        for (segment in cases) {
            val input = "https://wx1.sinaimg.cn/$segment/006abcly1hxyz.jpg"
            assertEquals(
                "https://wx1.sinaimg.cn/oslarge/006abcly1hxyz.jpg",
                WeiboImageUrlResolver.resolveUrl(input),
            )
        }
    }

    @Test
    fun `resolves to large when preferUnwatermarked is false`() {
        val input = "https://wx2.sinaimg.cn/orj360/006abcly1hxyz.jpg"
        assertEquals(
            "https://wx2.sinaimg.cn/large/006abcly1hxyz.jpg",
            WeiboImageUrlResolver.resolveUrl(input, preferUnwatermarked = false),
        )
    }

    @Test
    fun `preserves existing original and oslarge urls`() {
        val oslarge = "https://wx3.sinaimg.cn/oslarge/006abcly1hxyz.jpg"
        val original = "https://wx3.sinaimg.cn/original/006abcly1hxyz.jpg"
        assertEquals(oslarge, WeiboImageUrlResolver.resolveUrl(oslarge, preferUnwatermarked = false))
        assertEquals(original, WeiboImageUrlResolver.resolveUrl(original, preferUnwatermarked = true))
    }

    @Test
    fun `resolves gif urls to large to keep animation intact`() {
        val input = "https://wx4.sinaimg.cn/bmiddle/006abcly1hxyz.gif?KID=imgmini,tva"
        assertEquals(
            "https://wx4.sinaimg.cn/large/006abcly1hxyz.gif?KID=imgmini,tva",
            WeiboImageUrlResolver.resolveUrl(input, preferUnwatermarked = true),
        )
    }

    @Test
    fun `preserves query parameters fragment and protocol-relative urls`() {
        val input = "//wx1.sinaimg.cn/wap720/006abc.jpg?Expires=1700000000&ssig=abc#live"
        assertEquals(
            "//wx1.sinaimg.cn/oslarge/006abc.jpg?Expires=1700000000&ssig=abc#live",
            WeiboImageUrlResolver.resolveUrl(input),
        )
    }

    @Test
    fun `ignores non-sinaimg hosts and spoofed domains`() {
        val external = "https://example.com/thumbnail/photo.jpg"
        val spoofed = "https://wx1.sinaimg.cn.evil.com/orj360/photo.jpg"
        assertEquals(external, WeiboImageUrlResolver.resolveUrl(external))
        assertEquals(spoofed, WeiboImageUrlResolver.resolveUrl(spoofed))
    }

    @Test
    fun `resolveMedia preserves live photo metadata and video urls`() {
        val livePhoto = RippoMedia(
            id = "lp1",
            type = MediaType.LIVE_PHOTO,
            thumbnailUrl = "https://wx1.sinaimg.cn/orj360/lp1.jpg?KID=imgmini,tva",
            originalUrl = "https://wx1.sinaimg.cn/mw690/lp1.jpg?KID=imgmini,tva",
            liveVideoUrl = "https://livephoto.us.sinaimg.cn/004live123.mov?Expires=1700000000&ssig=sig",
        )
        val resolvedLive = WeiboImageUrlResolver.resolveMedia(livePhoto)
        assertTrue(resolvedLive.isLivePhoto)
        assertFalse(resolvedLive.isGif)
        assertEquals(
            "https://wx1.sinaimg.cn/oslarge/lp1.jpg?KID=imgmini,tva",
            resolvedLive.originalUrl,
        )
        assertEquals(
            "https://livephoto.us.sinaimg.cn/004live123.mov?Expires=1700000000&ssig=sig",
            resolvedLive.liveVideoUrl,
        )

        val video = RippoMedia(
            id = "v1",
            type = MediaType.VIDEO,
            thumbnailUrl = "https://wx2.sinaimg.cn/orj360/cover.jpg",
            originalUrl = "https://f.video.weibocdn.com/o0/clip.mp4?Expires=123",
        )
        val resolvedVideo = WeiboImageUrlResolver.resolveMedia(video)
        assertEquals("https://f.video.weibocdn.com/o0/clip.mp4?Expires=123", resolvedVideo.originalUrl)
        assertEquals("https://wx2.sinaimg.cn/oslarge/cover.jpg", resolvedVideo.thumbnailUrl)
        assertNull(resolvedVideo.liveVideoUrl)
    }

    @Test
    fun `resolveMedia forces large for gif media even without gif extension`() {
        val gifMedia = RippoMedia(
            id = "g1",
            type = MediaType.GIF,
            thumbnailUrl = "https://wx1.sinaimg.cn/thumbnail/anim",
            originalUrl = "https://wx1.sinaimg.cn/bmiddle/anim",
        )
        val resolved = WeiboImageUrlResolver.resolveMedia(gifMedia, preferUnwatermarked = true)
        assertTrue(resolved.isGif)
        assertEquals("https://wx1.sinaimg.cn/large/anim", resolved.originalUrl)
    }
}
