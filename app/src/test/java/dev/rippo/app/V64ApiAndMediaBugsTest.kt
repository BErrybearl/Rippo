package dev.rippo.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.rippo.app.core.richtext.RichTextAnnotatedBuilder
import dev.rippo.app.core.richtext.RichTextToken
import dev.rippo.app.core.richtext.WeiboRichTextParser
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.PostEditVersion
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboDtoParser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.detail.EditHistoryScreen
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.4 API & media bug fixes regression tests:
 * - Issue #1: `WeiboActionApi.fetchEditHistory` (`mid`+`id`+`page`, defensive JSON shapes,
 *   mblogid -> mid resolution, mobile container fallback) & `EditHistoryScreen` single-version notice.
 * - Issue #2: `"查看图片"` inline image URL resolution (`WeiboDtoParser`, `WeiboActionApi.parseComment`),
 *   `WeiboRichTextParser.isDirectImageUrl`, protocol-relative `//` upgrade, and `RichTextAnnotatedBuilder`.
 * - Issue #3: Repost video deduplication when Weibo mirrors `retweeted_status.page_info` onto outer status.
 * - Issue #4: `fetchUserAlbumMedia` (`getImageWall` + `fetchUserPosts` fallback), `fetchLikedPosts`
 *   mobile fallback, and `fetchFavoritesPage` defensive `cards`/top-level shapes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V64ApiAndMediaBugsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var server: MockWebServer
    private lateinit var api: WeiboActionApi
    private val parser = WeiboDtoParser()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("").toString().trimEnd('/')
        api = WeiboActionApi(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            parser = parser,
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---- Issue #1: Edit History ----

    @Test
    fun fetchEditHistory_sendsMidIdPageAndAcceptHeaders_andParsesDataList() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "list": [
                      { "text_raw": "最新版本", "created_at": "Tue Dec 29 10:10:00 +0800 2026" },
                      { "text": "旧版<b>内容</b>", "created_at": "Tue Dec 29 10:00:00 +0800 2026" }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val versions = api.fetchEditHistory("5123456789012345")
        assertEquals(2, versions.size)
        assertEquals("最新版本", versions[0].text)
        assertEquals("旧版内容", versions[1].text)

        val req = server.takeRequest()
        assertEquals("/ajax/statuses/editHistory", req.requestUrl?.encodedPath)
        assertEquals("5123456789012345", req.requestUrl?.queryParameter("mid"))
        assertEquals("5123456789012345", req.requestUrl?.queryParameter("id"))
        assertEquals("1", req.requestUrl?.queryParameter("page"))
        assertEquals("https://weibo.com/", req.getHeader("Referer"))
        assertEquals("XMLHttpRequest", req.getHeader("X-Requested-With"))
        assertEquals("application/json, text/plain, */*", req.getHeader("Accept"))
    }

    @Test
    fun fetchEditHistory_resolvesMblogidToNumericMidAndRetries() = runTest {
        // 1. Primary desktop fails (500)
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        // 2. Primary mobile fails (500)
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        // 3. fetchPostById(mblogid) returns numeric mid
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "id": "5199999999999999",
                    "idstr": "5199999999999999",
                    "mid": "5199999999999999",
                    "mblogid": "P3abc123",
                    "text_raw": "当前内容",
                    "user": { "id": 1, "screen_name": "作者" }
                  }
                }
                """.trimIndent()
            )
        )
        // 4. Retry desktop with numeric mid succeeds
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "statuses": [
                      { "text_raw": "修订版", "created_at": "2026-12-29 10:10" },
                      { "text_raw": "初始版", "created_at": "2026-12-29 10:00" }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val versions = api.fetchEditHistory("P3abc123")
        assertEquals(2, versions.size)
        assertEquals("修订版", versions[0].text)
        assertEquals("初始版", versions[1].text)

        assertEquals("/ajax/statuses/editHistory", server.takeRequest().requestUrl?.encodedPath)
        val firstMobile = server.takeRequest()
        assertEquals("/statuses/editHistory", firstMobile.requestUrl?.encodedPath)
        assertEquals("https://m.weibo.cn/detail/P3abc123", firstMobile.getHeader("Referer"))
        assertEquals("XMLHttpRequest", firstMobile.getHeader("X-Requested-With"))
        val showReq = server.takeRequest()
        assertEquals("/statuses/show", showReq.requestUrl?.encodedPath)
        assertEquals("P3abc123", showReq.requestUrl?.queryParameter("id"))
        val retryDesktop = server.takeRequest()
        assertEquals("/ajax/statuses/editHistory", retryDesktop.requestUrl?.encodedPath)
        assertEquals("5199999999999999", retryDesktop.requestUrl?.queryParameter("mid"))
    }

    @Test
    fun fetchEditHistory_fallsBackToMobileContainerCards() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      { "mblog": { "text_raw": "容器新版", "created_at": "2026-12-29 12:00" } },
                      { "card_group": [ { "mblog": { "text_raw": "容器旧版", "created_at": "2026-12-29 11:00" } } ] }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val versions = api.fetchEditHistory("5123456789")
        assertEquals(2, versions.size)
        assertEquals("容器新版", versions[0].text)
        assertEquals("容器旧版", versions[1].text)

        assertEquals("/ajax/statuses/editHistory", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("/statuses/editHistory", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("/api/statuses/editHistory", server.takeRequest().requestUrl?.encodedPath)
        val containerReq = server.takeRequest()
        assertEquals("/api/container/getIndex", containerReq.requestUrl?.encodedPath)
        assertEquals("231095_-_edithistory_-_5123456789", containerReq.requestUrl?.queryParameter("containerid"))
    }

    @Test
    fun editHistoryScreen_singleVersionShowsCardAndClearNotice() {
        composeRule.setContent {
            RippoTheme {
                EditHistoryScreen(
                    versions = listOf(
                        PostEditVersion(
                            versionIndex = 1,
                            text = "仅有当前版本",
                            createdAt = "Tue Dec 29 10:00:00 +0800 2026",
                        )
                    )
                )
            }
        }
        composeRule.onNodeWithTag("edit_history_card_0").assertIsDisplayed()
        composeRule.onNodeWithText("仅有当前版本").assertIsDisplayed()
        composeRule.onNodeWithTag("edit_history_single_version_notice").assertIsDisplayed()
        composeRule.onNodeWithText("暂无更早编辑记录").assertIsDisplayed()
    }

    // ---- Issue #2: "查看图片" inline image URLs ----

    @Test
    fun isDirectImageUrl_recognizesSinaAndImageHostsAndRejectsNonImages() {
        assertTrue(WeiboRichTextParser.isDirectImageUrl("https://wx1.sinaimg.cn/large/006abc001.jpg"))
        assertTrue(WeiboRichTextParser.isDirectImageUrl("http://wx3.sinaimg.cn/orj360/006abc001"))
        assertTrue(WeiboRichTextParser.isDirectImageUrl("//wx2.sinaimg.cn/mw690/006abc001.jpg?KID=imgbed"))
        assertTrue(WeiboRichTextParser.isDirectImageUrl("https://tvax1.sinaimg.cn/crop.0.0.100.100.180/abc.jpg"))
        assertTrue(WeiboRichTextParser.isDirectImageUrl("https://img.weibocdn.com/large/006abc.webp"))
        assertTrue(RichTextAnnotatedBuilder.isDirectImageUrl("https://example.com/photo.PNG?size=full"))

        assertFalse(WeiboRichTextParser.isDirectImageUrl("https://f.video.weibocdn.com/large/clip.mp4"))
        assertFalse(WeiboRichTextParser.isDirectImageUrl("https://video.weibocdn.com/large/stream.m3u8"))
        assertFalse(WeiboRichTextParser.isDirectImageUrl("https://wx1.sinaimg.cn.evil.com/page"))
        assertFalse(WeiboRichTextParser.isDirectImageUrl("https://weibo.com/1234567/status"))
        assertFalse(WeiboRichTextParser.isDirectImageUrl("javascript:alert('x.jpg')"))
        assertFalse(WeiboRichTextParser.isDirectImageUrl("file:///tmp/a.jpg"))
        assertFalse(WeiboRichTextParser.isDirectImageUrl(""))
        assertFalse(WeiboRichTextParser.isDirectImageUrl("https://wx1.sinaimg.cn/large/bad url.jpg"))
    }

    @Test
    fun richTextParserAndBuilder_preserveExactFullImageUrlAndUpgradeProtocolRelative() {
        val html = """北京147➡️28，上海133➡️52，广州27➡️8。<a href="//wx1.sinaimg.cn/large/006flight.jpg?KID=imgbed">查看图片</a>"""
        val tokens = WeiboRichTextParser.parse(html)
        val link = tokens.filterIsInstance<RichTextToken.Link>().single()
        assertEquals("查看图片", link.label)
        assertEquals("https://wx1.sinaimg.cn/large/006flight.jpg?KID=imgbed", link.url)

        val annotated = RichTextAnnotatedBuilder.buildFromHtml(html, accentColor = Color(0xFF7A5230))
        val urlAnn = annotated.getStringAnnotations(RichTextAnnotatedBuilder.TAG_URL, 0, annotated.length).single()
        assertEquals("https://wx1.sinaimg.cn/large/006flight.jpg?KID=imgbed", urlAnn.item)
    }

    @Test
    fun dtoParser_resolvesViewImageShortUrlFromUrlStructAndPicInfos() {
        val json = """
            {
              "ok": 1,
              "statuses": [
                {
                  "idstr": "r1",
                  "text_raw": "北京147➡️28，上海133➡️52，广州27➡️8。查看图片",
                  "text": "北京147➡️28，上海133➡️52，广州27➡️8。<a data-url=\"http://t.cn/A6img1\" href=\"http://t.cn/A6img1\">查看图片</a>",
                  "user": { "id": 10, "screen_name": "牛津-小裁缝" },
                  "url_struct": [
                    {
                      "url_title": "查看图片",
                      "short_url": "http://t.cn/A6img1",
                      "pic_ids": ["006flightpid1"],
                      "pic_infos": {
                        "006flightpid1": {
                          "largest": { "url": "http://wx2.sinaimg.cn/orj360/006flightpid1.jpg" }
                        }
                      }
                    }
                  ]
                },
                {
                  "idstr": "r2",
                  "text_raw": "纯文本查看图片",
                  "user": { "id": 11, "screen_name": "测试用户" },
                  "url_struct": [
                    {
                      "url_title": "查看图片",
                      "ori_url": "https://wx3.sinaimg.cn/large/006oriimage1.png"
                    }
                  ]
                },
                {
                  "idstr": "r3",
                  "text": "无pic_infos仅pid <a href=\"https://photo.weibo.com/10/wbphotos/1\">查看图片</a>",
                  "user": { "id": 12, "screen_name": "测试用户2" },
                  "url_struct": [
                    {
                      "url_title": "查看图片",
                      "pic_ids": ["006onlypid123"]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val posts = parser.parseAjaxTimeline(json).posts
        assertEquals(3, posts.size)

        val link1 = WeiboRichTextParser.parse(posts[0].rawHtml).filterIsInstance<RichTextToken.Link>().single()
        assertEquals("查看图片", link1.label)
        assertEquals("https://wx2.sinaimg.cn/large/006flightpid1.jpg", link1.url)

        val link2 = WeiboRichTextParser.parse(posts[1].rawHtml).filterIsInstance<RichTextToken.Link>().single()
        assertEquals("查看图片", link2.label)
        assertEquals("https://wx3.sinaimg.cn/large/006oriimage1.png", link2.url)

        val link3 = WeiboRichTextParser.parse(posts[2].rawHtml).filterIsInstance<RichTextToken.Link>().single()
        assertEquals("查看图片", link3.label)
        assertEquals("https://wx1.sinaimg.cn/large/006onlypid123.jpg", link3.url)
    }

    @Test
    fun fetchComments_extractsInlineViewImageLinkIntoCommentImageWhenPicMissing() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "idstr": "c1",
                      "text": "看这个图 <a href=\"http://wx4.sinaimg.cn/orj360/006cmt001.jpg\">查看图片</a>",
                      "user": { "id": 99, "screen_name": "评论者" },
                      "created_at": "Tue Dec 29 10:00:00 +0800 2026"
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val comments = api.fetchComments("p1")
        assertEquals(1, comments.size)
        val image = comments.single().image
        assertNotNull(image)
        assertEquals(MediaType.IMAGE, image!!.type)
        assertEquals("https://wx4.sinaimg.cn/large/006cmt001.jpg", image.originalUrl)
    }

    // ---- Issue #3: Repost video deduplication ----

    @Test
    fun dtoParser_deduplicatesMirroredRepostVideoByObjectIdStreamOrThumbnail() {
        val json = """
            {
              "ok": 1,
              "statuses": [
                {
                  "idstr": "outer_same_oid",
                  "text_raw": "转发评论",
                  "user": { "id": 1, "screen_name": "转发者" },
                  "page_info": {
                    "type": "video",
                    "object_type": "video",
                    "object_id": "1034:5123456789",
                    "page_pic": "https://wx1.sinaimg.cn/orj480/cover1.jpg",
                    "media_info": {
                      "stream_url_hd": "https://f.video.weibocdn.com/outer_copy.mp4?Expires=111",
                      "duration": 5
                    }
                  },
                  "retweeted_status": {
                    "idstr": "orig_1",
                    "text_raw": "齐鲁晚报原博",
                    "user": { "id": 2, "screen_name": "齐鲁晚报" },
                    "page_info": {
                      "type": "video",
                      "object_type": "video",
                      "object_id": "1034:5123456789",
                      "page_pic": "https://wx2.sinaimg.cn/large/cover1.jpg",
                      "media_info": {
                        "stream_url_hd": "https://f.video.weibocdn.com/orig.mp4?Expires=222",
                        "duration": 5
                      }
                    }
                  }
                },
                {
                  "idstr": "outer_same_stream",
                  "text_raw": "转发评论2",
                  "user": { "id": 1, "screen_name": "转发者" },
                  "page_info": {
                    "type": "video",
                    "object_type": "video",
                    "media_info": {
                      "stream_url_hd": "http://f.video.weibocdn.com/shared_clip.mp4?Expires=111&ssig=aaa",
                      "duration": 5
                    }
                  },
                  "retweeted_status": {
                    "idstr": "orig_2",
                    "text_raw": "原博2",
                    "user": { "id": 2, "screen_name": "齐鲁晚报" },
                    "page_info": {
                      "type": "video",
                      "object_type": "video",
                      "media_info": {
                        "stream_url_hd": "https://f.video.weibocdn.com/shared_clip.mp4?Expires=999&ssig=bbb",
                        "duration": 5
                      }
                    }
                  }
                },
                {
                  "idstr": "outer_distinct_video",
                  "text_raw": "我自己的视频",
                  "user": { "id": 1, "screen_name": "转发者" },
                  "page_info": {
                    "type": "video",
                    "object_type": "video",
                    "object_id": "1034:9999999999",
                    "page_pic": "https://wx1.sinaimg.cn/large/my_cover.jpg",
                    "media_info": {
                      "stream_url_hd": "https://f.video.weibocdn.com/my_video.mp4",
                      "duration": 12
                    }
                  },
                  "retweeted_status": {
                    "idstr": "orig_3",
                    "text_raw": "别人的视频",
                    "user": { "id": 2, "screen_name": "原博主" },
                    "page_info": {
                      "type": "video",
                      "object_type": "video",
                      "object_id": "1034:1111111111",
                      "page_pic": "https://wx1.sinaimg.cn/large/other_cover.jpg",
                      "media_info": {
                        "stream_url_hd": "https://f.video.weibocdn.com/other_video.mp4",
                        "duration": 5
                      }
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val posts = parser.parseAjaxTimeline(json).posts
        assertEquals(3, posts.size)

        // Same object_id -> removed from outer, kept on repost
        assertTrue(posts[0].media.isEmpty())
        assertEquals(1, posts[0].retweetedPost!!.media.size)
        assertEquals(MediaType.VIDEO, posts[0].retweetedPost!!.media[0].type)

        // Different query params on same stream -> removed from outer, kept on repost
        assertTrue(posts[1].media.isEmpty())
        assertEquals(1, posts[1].retweetedPost!!.media.size)

        // Genuinely distinct video -> both outer and repost keep their own videos
        assertEquals(1, posts[2].media.size)
        assertEquals("1034:9999999999", posts[2].media[0].id)
        assertEquals(1, posts[2].retweetedPost!!.media.size)
        assertEquals("1034:1111111111", posts[2].retweetedPost!!.media[0].id)
    }

    // ---- Issue #4: Album, Likes & Favorites API support ----

    @Test
    fun fetchUserAlbumMedia_parsesImageWallAndFallsBackToUserPosts() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "since_id": "next_1",
                    "list": [
                      { "pid": "006pic000001", "type": "pic" },
                      { "pid": "006pic000001", "type": "pic" },
                      { "pid": "006gif000002", "type": "gif" },
                      { "pid": "006live00003", "type": "livephoto", "video": "http://video.weibo.com/live3.mov" }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val album = api.fetchUserAlbumMedia("123456")
        assertEquals(3, album.size)
        assertEquals(MediaType.IMAGE, album[0].type)
        assertEquals("https://wx1.sinaimg.cn/mw690/006pic000001.jpg", album[0].thumbnailUrl)
        assertEquals("https://wx1.sinaimg.cn/large/006pic000001.jpg", album[0].originalUrl)
        assertEquals(MediaType.GIF, album[1].type)
        assertEquals("https://wx1.sinaimg.cn/large/006gif000002.gif", album[1].originalUrl)
        assertEquals(MediaType.LIVE_PHOTO, album[2].type)
        assertEquals("https://video.weibo.com/live3.mov", album[2].liveVideoUrl)

        val req = server.takeRequest()
        assertEquals("/ajax/profile/getImageWall", req.requestUrl?.encodedPath)
        assertEquals("123456", req.requestUrl?.queryParameter("uid"))
        assertEquals("0", req.requestUrl?.queryParameter("sinceid"))
        assertEquals("true", req.requestUrl?.queryParameter("has_album"))
        assertEquals("https://weibo.com/u/123456", req.getHeader("Referer"))
        assertEquals("XMLHttpRequest", req.getHeader("X-Requested-With"))
        assertEquals("application/json, text/plain, */*", req.getHeader("Accept"))

        // Fallback to fetchUserPosts when getImageWall fails
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {
                        "mblog": {
                          "idstr": "mp1",
                          "text_raw": "带图微博",
                          "user": { "id": 123456, "screen_name": "博主" },
                          "pics": [
                            { "pid": "006fallback1", "url": "https://wx1.sinaimg.cn/orj360/006fallback1.jpg" }
                          ]
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val fallbackAlbum = api.fetchUserAlbumMedia("123456")
        assertEquals(1, fallbackAlbum.size)
        assertEquals("006fallback1", fallbackAlbum[0].id)
        assertEquals("/ajax/profile/getImageWall", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("/api/container/getIndex", server.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun fetchLikedPosts_fallsBackToMobileContainer() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {
                        "mblog": {
                          "idstr": "like1",
                          "text_raw": "赞过的微博",
                          "user": { "id": 88, "screen_name": "点赞作者" }
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val liked = api.fetchLikedPosts("123456", page = 1)
        assertEquals(1, liked.size)
        assertEquals("like1", liked[0].id)
        assertEquals("赞过的微博", liked[0].text)

        val desktopReq = server.takeRequest()
        assertEquals("/ajax/statuses/likelist", desktopReq.requestUrl?.encodedPath)
        assertEquals("https://weibo.com/u/123456", desktopReq.getHeader("Referer"))
        val mobileReq = server.takeRequest()
        assertEquals("/api/container/getIndex", mobileReq.requestUrl?.encodedPath)
        assertEquals("231093_-_selflike_-_123456", mobileReq.requestUrl?.queryParameter("containerid"))
    }

    @Test
    fun fetchFavoritesPage_parsesMobileCardsFallbackShape() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "total_number": 5,
                    "cards": [
                      {
                        "mblog": {
                          "idstr": "fav_card_1",
                          "text_raw": "卡片收藏微博",
                          "user": { "id": 77, "screen_name": "收藏作者" }
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val page = api.fetchFavoritesPage(page = 1, count = 20)
        assertEquals(1, page.posts.size)
        assertEquals("fav_card_1", page.posts[0].id)
        assertEquals(5, page.totalCount)
        assertTrue(page.hasMore)
    }
}
