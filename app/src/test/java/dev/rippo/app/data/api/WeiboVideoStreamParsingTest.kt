package dev.rippo.app.data.api

import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 5A 补记：多码率视频流解析。
 * page_info.urls（mp4_1080p_mp4 / mp4_720p_mp4 / mp4_hd_mp4 / mp4_sd_mp4 / mp4_ld_mp4 等）
 * 优先于 media_info.stream_url_*，全部升级 https，并写入 RippoMedia 的 sd/hd/fullHdStreamUrl。
 */
class WeiboVideoStreamParsingTest {

    private val parser = WeiboDtoParser()

    private fun parseAjax(statusJson: String): RippoMedia =
        parser.parseAjaxTimeline("""{"ok":1,"statuses":[$statusJson]}""").posts.single().media.single()

    private fun parseMobile(statusJson: String): RippoMedia =
        parser.parseMobileFriendsTimeline("""{"ok":1,"data":{"statuses":[$statusJson]}}""")
            .posts.single().media.single()

    @Test
    fun pageInfoUrlsWinOverMediaInfoAndAreUpgradedToHttps() {
        val media = parseAjax(
            """
            {
              "idstr": "6001",
              "text": "多码率视频",
              "user": {"idstr": "3501", "screen_name": "Vid"},
              "page_info": {
                "type": "video",
                "object_type": "video",
                "object_id": "vid6001",
                "page_pic": "http://wx1.sinaimg.cn/large/cover6001.jpg",
                "urls": {
                  "mp4_1080p_mp4": "http://f.video.weibocdn.com/fhd6001.mp4",
                  "mp4_720p_mp4": "http://f.video.weibocdn.com/hd6001.mp4",
                  "mp4_sd_mp4": "http://f.video.weibocdn.com/sd6001.mp4"
                },
                "media_info": {
                  "stream_url": "http://f.video.weibocdn.com/stream6001.mp4",
                  "stream_url_hd": "http://f.video.weibocdn.com/streamhd6001.mp4",
                  "stream_url_1080p": "http://f.video.weibocdn.com/streamfhd6001.mp4"
                }
              }
            }
            """.trimIndent()
        )

        assertEquals(MediaType.VIDEO, media.type)
        // urls 表优先于 media_info；originalUrl 取 HD 档。
        assertEquals("https://f.video.weibocdn.com/hd6001.mp4", media.originalUrl)
        assertEquals("https://f.video.weibocdn.com/sd6001.mp4", media.sdStreamUrl)
        assertEquals("https://f.video.weibocdn.com/hd6001.mp4", media.hdStreamUrl)
        assertEquals("https://f.video.weibocdn.com/fhd6001.mp4", media.fullHdStreamUrl)
        assertEquals("https://wx1.sinaimg.cn/large/cover6001.jpg", media.thumbnailUrl)
    }

    @Test
    fun mediaInfoStreamUrlFallbackIsUsedWhenPageInfoUrlsMissing() {
        val media = parseMobile(
            """
            {
              "idstr": "6002",
              "text": "media_info 多码率",
              "user": {"idstr": "3502", "screen_name": "Vid"},
              "page_info": {
                "type": "video",
                "object_type": "video",
                "object_id": "vid6002",
                "media_info": {
                  "stream_url": "http://f.video.weibocdn.com/stream6002.mp4",
                  "stream_url_hd": "http://f.video.weibocdn.com/hd6002.mp4",
                  "stream_url_1080p": "http://f.video.weibocdn.com/fhd6002.mp4",
                  "stream_url_sd": "http://f.video.weibocdn.com/sd6002.mp4"
                }
              }
            }
            """.trimIndent()
        )

        assertEquals("https://f.video.weibocdn.com/hd6002.mp4", media.originalUrl)
        assertEquals("https://f.video.weibocdn.com/sd6002.mp4", media.sdStreamUrl)
        assertEquals("https://f.video.weibocdn.com/hd6002.mp4", media.hdStreamUrl)
        assertEquals("https://f.video.weibocdn.com/fhd6002.mp4", media.fullHdStreamUrl)
    }

    @Test
    fun urlAliasKeysAndLdKeyMapToQualitySlots() {
        val media = parseAjax(
            """
            {
              "idstr": "6003",
              "text": "别名码率键",
              "user": {"idstr": "3503", "screen_name": "Vid"},
              "page_info": {
                "type": "video",
                "object_type": "video",
                "object_id": "vid6003",
                "page_pic": "https://wx1.sinaimg.cn/large/cover6003.jpg",
                "urls": {
                  "mp4_hd_mp4": "http://f.video.weibocdn.com/alias-hd6003.mp4",
                  "mp4_ld_mp4": "http://f.video.weibocdn.com/alias-ld6003.mp4"
                },
                "media_info": {"duration": 88}
              }
            }
            """.trimIndent()
        )

        // mp4_hd_mp4 映射 HD，mp4_ld_mp4 映射 SD；未下发的 1080p 留空串。
        assertEquals("https://f.video.weibocdn.com/alias-hd6003.mp4", media.hdStreamUrl)
        assertEquals("https://f.video.weibocdn.com/alias-ld6003.mp4", media.sdStreamUrl)
        assertEquals("", media.fullHdStreamUrl)
        assertEquals("https://f.video.weibocdn.com/alias-hd6003.mp4", media.originalUrl)
    }

    @Test
    fun videoWithoutMultiStreamFieldsLeavesStreamFieldsEmpty() {
        val media = parseAjax(
            """
            {
              "idstr": "6004",
              "text": "只有 stream_url",
              "user": {"idstr": "3504", "screen_name": "Vid"},
              "page_info": {
                "type": "video",
                "object_type": "video",
                "object_id": "vid6004",
                "page_pic": "https://wx1.sinaimg.cn/large/cover6004.jpg",
                "media_info": {"stream_url": "http://f.video.weibocdn.com/only6004.mp4"}
              }
            }
            """.trimIndent()
        )

        assertEquals("https://f.video.weibocdn.com/only6004.mp4", media.originalUrl)
        assertEquals("", media.sdStreamUrl)
        assertEquals("", media.hdStreamUrl)
        assertEquals("", media.fullHdStreamUrl)
    }

    @Test
    fun pageInfoUrlsUseStrFlexibleAndIgnoreBlankValues() {
        val media = parseAjax(
            """
            {
              "idstr": "6005",
              "text": "空白值跳过",
              "user": {"idstr": "3505", "screen_name": "Vid"},
              "page_info": {
                "type": "video",
                "object_type": "video",
                "object_id": "vid6005",
                "urls": {"mp4_720p_mp4": "   ", "mp4_sd_mp4": "https://f.video.weibocdn.com/sd6005.mp4"},
                "media_info": {"stream_url_hd": "https://f.video.weibocdn.com/hd6005.mp4"}
              }
            }
            """.trimIndent()
        )

        assertEquals("https://f.video.weibocdn.com/hd6005.mp4", media.hdStreamUrl)
        assertEquals("https://f.video.weibocdn.com/sd6005.mp4", media.sdStreamUrl)
        assertTrue(media.fullHdStreamUrl.isEmpty())
    }
}
