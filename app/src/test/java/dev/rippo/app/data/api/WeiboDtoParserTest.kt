package dev.rippo.app.data.api

import dev.rippo.app.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeiboDtoParserTest {

    private val parser = WeiboDtoParser()

    private fun readFixture(name: String): String {
        val stream = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("fixtures/$name")
        ) { "Missing fixture: $name" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun parsesMobileFriendsTimelineMediaAdsAndHtmlStripping() {
        val page = parser.parseMobileFriendsTimeline(readFixture("m_weibo_friends.json"))
        assertEquals(3, page.posts.size)
        assertEquals("5001003", page.maxId)

        // Post 1: HTML stripped, topics extracted, Image + GIF + LivePhoto
        val p1 = page.posts[0]
        assertEquals("5001001", p1.id)
        assertEquals("AlphaAuthor", p1.author.screenName)
        assertEquals("Android Client", p1.source)
        assertEquals("Morning walk #DailyNotes# & coffee\nCheck out this view!", p1.text)
        assertEquals(listOf("DailyNotes"), p1.topics)
        assertFalse(p1.isAdOrPromoted)
        assertEquals(3, p1.media.size)

        assertEquals(MediaType.IMAGE, p1.media[0].type)
        assertEquals("https://wx1.sinaimg.cn/large/sample001.jpg", p1.media[0].originalUrl)

        assertEquals(MediaType.GIF, p1.media[1].type)
        assertEquals("https://wx2.sinaimg.cn/large/sample002.gif", p1.media[1].originalUrl)

        assertEquals(MediaType.LIVE_PHOTO, p1.media[2].type)
        assertEquals("https://wx3.sinaimg.cn/large/sample003.jpg", p1.media[2].originalUrl)
        assertEquals("https://video.weibo.com/mock/live_sample003.mov", p1.media[2].liveVideoUrl)

        // Post 2: strict ad detection
        val p2 = page.posts[1]
        assertEquals("5001002", p2.id)
        assertTrue(p2.isAdOrPromoted)

        // Post 3: repost with video page_info
        val p3 = page.posts[2]
        val repost = p3.retweetedPost
        assertNotNull(repost)
        assertEquals(1, repost!!.media.size)
        assertEquals(MediaType.VIDEO, repost.media[0].type)
        assertEquals("https://f.video.weibocdn.com/mock_hd.mp4", repost.media[0].originalUrl)
        assertEquals(125, repost.media[0].durationSec)
    }

    @Test
    fun parsesAjaxTimelineAndResolvesUnwatermarkedOriginalUrl() {
        val page = parser.parseAjaxTimeline(readFixture("ajax_friends_timeline.json"))
        assertTrue(page.hasMore)
        assertEquals("5002001", page.maxId)
        assertEquals(1, page.posts.size)

        val post = page.posts[0]
        assertEquals("Ajax timeline #Compose# post", post.text)
        assertEquals(listOf("Compose"), post.topics)
        assertEquals(1, post.media.size)
        assertEquals("https://wx1.sinaimg.cn/large/ajax001.jpg", post.media[0].originalUrl)
        assertEquals(2048, post.media[0].width)
    }

    @Test
    fun parsesGroupsList() {
        val groups = parser.parseGroups(readFixture("ajax_all_groups.json"))
        // W5C-2：新增「好友圈」段（4 个用户分组）；「热门频道」污染段被整段过滤。
        assertEquals(4, groups.size)
        assertEquals("全部关注", groups[0].title)
        assertTrue(groups[0].isSystem)
        assertEquals("技术圈", groups[2].title)
        assertFalse(groups[2].isSystem)
        assertEquals("好友圈", groups[3].title)
    }

    @Test
    fun parsesIsLikedIndependentlyFromIsFavorited() {
        val rawJson = """
            {
              "ok": 1,
              "statuses": [
                {
                  "idstr": "6001",
                  "text": "Liked only",
                  "created_at": "Tue Dec 24 12:00:00 +0800 2026",
                  "attitudes_status": 1,
                  "favorited": false
                },
                {
                  "idstr": "6002",
                  "text": "Favorited only",
                  "created_at": "Tue Dec 24 12:01:00 +0800 2026",
                  "attitudes_status": 0,
                  "favorited": true
                },
                {
                  "idstr": "6003",
                  "text": "Liked via is_liked flag",
                  "created_at": "Tue Dec 24 12:02:00 +0800 2026",
                  "is_liked": true,
                  "favorited": false
                },
                {
                  "idstr": "6004",
                  "text": "Favorited with is_liked false",
                  "created_at": "Tue Dec 24 12:03:00 +0800 2026",
                  "is_liked": false,
                  "favorited": true
                },
                {
                  "idstr": "6005",
                  "text": "Both liked and favorited",
                  "created_at": "Tue Dec 24 12:04:00 +0800 2026",
                  "attitudes_status": 2,
                  "favorited": true
                }
              ]
            }
        """.trimIndent()

        val page = parser.parseAjaxTimeline(rawJson)
        assertEquals(5, page.posts.size)

        assertTrue(page.posts[0].isLiked)
        assertFalse(page.posts[0].isFavorited)

        assertFalse(page.posts[1].isLiked)
        assertTrue(page.posts[1].isFavorited)

        assertTrue(page.posts[2].isLiked)
        assertFalse(page.posts[2].isFavorited)

        assertFalse(page.posts[3].isLiked)
        assertTrue(page.posts[3].isFavorited)

        assertTrue(page.posts[4].isLiked)
        assertTrue(page.posts[4].isFavorited)
    }

    @Test
    fun oneMalformedItemDoesNotZeroTheWholePage() {
        val rawJson = """
            {
              "ok": 1,
              "data": {
                "max_id": "7002",
                "statuses": [
                  {
                    "idstr": "7001",
                    "mid": "7001m",
                    "mblogid": "7001b",
                    "text": "First ok",
                    "created_at": "Tue Dec 24 10:00:00 +0800 2026",
                    "user": { "id": 2001, "screen_name": "First", "profile_image_url": "http://tvax1.sinaimg.cn/avatar.jpg" },
                    "reposts_count": "1,234",
                    "comments_count": "5",
                    "attitudes_count": 9
                  },
                  "this item is not an object",
                  {
                    "idstr": "7002",
                    "text": "Second ok",
                    "user": "broken user value"
                  }
                ]
              }
            }
        """.trimIndent()

        val page = parser.parseMobileFriendsTimeline(rawJson, previousMaxId = "7000")
        assertEquals(2, page.posts.size)
        assertEquals("7001", page.posts[0].id)
        assertEquals(1234, page.posts[0].repostsCount)
        assertEquals(5, page.posts[0].commentsCount)
        assertEquals(9, page.posts[0].likesCount)
        assertEquals("https://tvax1.sinaimg.cn/avatar.jpg", page.posts[0].author.avatarUrl)
        assertEquals("7002", page.posts[1].id)
        assertEquals("7002", page.maxId)
        assertTrue(page.hasMore)
    }

    @Test
    fun stringPagePicLivePhotoVariantsAndStringDurationAreHandled() {
        // page_pic as String + livephoto as List<String> + string duration/counts.
        val stringPicJson = """
            {
              "ok": 1,
              "statuses": [{
                "idstr": "8001",
                "text": "video post",
                "user": {"idstr": "3001", "screen_name": "Vid"},
                "reposts_count": "7",
                "page_info": {
                  "type": "video",
                  "object_type": "video",
                  "object_id": "vid8001",
                  "page_pic": "http://wx1.sinaimg.cn/large/cover8001.jpg",
                  "media_info": {
                    "stream_url": "http://f.video.weibocdn.com/sd8001.mp4",
                    "stream_url_hd": "https://f.video.weibocdn.com/hd8001.mp4",
                    "duration": "96"
                  }
                }
              }]
            }
        """.trimIndent()
        val videoPost = parser.parseAjaxTimeline(stringPicJson).posts.single()
        assertEquals(1, videoPost.media.size)
        assertEquals(MediaType.VIDEO, videoPost.media[0].type)
        assertEquals("https://wx1.sinaimg.cn/large/cover8001.jpg", videoPost.media[0].thumbnailUrl)
        assertEquals("https://f.video.weibocdn.com/hd8001.mp4", videoPost.media[0].originalUrl)
        assertEquals(96, videoPost.media[0].durationSec)
        assertEquals(7, videoPost.repostsCount)

        // livephoto as List<String> attaches by index; Boolean false is ignored.
        val liveStringJson = """
            {
              "ok": 1,
              "data": {"statuses": [{
                "idstr": "8002",
                "text": "live strings",
                "pics": [
                  {"pid": "p1", "url": "http://wx1.sinaimg.cn/orj360/live1.jpg", "type": "pic"},
                  {"pid": "p2", "url": "http://wx2.sinaimg.cn/orj360/live2.jpg", "type": "pic"}
                ],
                "livephoto": ["https://video.weibo.com/live1.mov", "https://video.weibo.com/live2.mov"]
              }]}
            }
        """.trimIndent()
        val livePost = parser.parseMobileFriendsTimeline(liveStringJson).posts.single()
        assertEquals(2, livePost.media.size)
        assertEquals(MediaType.LIVE_PHOTO, livePost.media[0].type)
        assertEquals("https://video.weibo.com/live1.mov", livePost.media[0].liveVideoUrl)
        assertEquals("https://wx1.sinaimg.cn/large/live1.jpg", livePost.media[0].originalUrl)
        assertEquals("https://video.weibo.com/live2.mov", livePost.media[1].liveVideoUrl)

        // livephoto as Boolean true marks photos live; object form still works (fixture p1).
        val liveBoolJson = """
            {
              "ok": 1,
              "data": {"statuses": [{
                "idstr": "8003",
                "text": "live bool",
                "pics": [{"pid": "pb", "url": "https://wx1.sinaimg.cn/large/bool.jpg", "type": "pic"}],
                "livephoto": true
              }]}
            }
        """.trimIndent()
        val boolPost = parser.parseMobileFriendsTimeline(liveBoolJson).posts.single()
        assertEquals(MediaType.LIVE_PHOTO, boolPost.media[0].type)

        // livephoto:false must NOT mark a photo live (the Boolean-false root-cause shape).
        val liveBoolFalseJson = """
            {
              "ok": 1,
              "data": {"statuses": [{
                "idstr": "8004",
                "text": "not live",
                "pics": [{"pid": "pf", "url": "https://wx1.sinaimg.cn/large/false.jpg", "type": "pic"}],
                "livephoto": false
              }]}
            }
        """.trimIndent()
        val falsePost = parser.parseMobileFriendsTimeline(liveBoolFalseJson).posts.single()
        assertEquals(MediaType.IMAGE, falsePost.media[0].type)
        assertTrue(falsePost.media[0].liveVideoUrl.isNullOrBlank())
    }

    @Test
    fun upgradeHttpsHandlesProtocolRelativeAndUppercaseHttp() {
        assertEquals("https://wx1.sinaimg.cn/a.jpg", WeiboDtoParser.upgradeHttps("//wx1.sinaimg.cn/a.jpg"))
        assertEquals("https://WX1.SINAIMG.CN/A.jpg", WeiboDtoParser.upgradeHttps("HTTP://WX1.SINAIMG.CN/A.jpg"))
        assertEquals("https://x.example/y.jpg", WeiboDtoParser.upgradeHttps("http://x.example/y.jpg"))
        assertEquals("https://x.example/y.jpg", WeiboDtoParser.upgradeHttps("https://x.example/y.jpg"))
        assertEquals("", WeiboDtoParser.upgradeHttps(""))
    }

    @Test
    fun onlyHttpVideoStreamUrlIsUpgradedToHttps() {
        val json = """
            {
              "ok": 1,
              "statuses": [{
                "idstr": "8010",
                "text": "http only video",
                "user": {"idstr": "3010", "screen_name": "Http"},
                "page_info": {
                  "type": "video",
                  "object_type": "video",
                  "object_id": "vid8010",
                  "page_pic": "http://wx1.sinaimg.cn/large/cover8010.jpg",
                  "media_info": {"stream_url": "http://f.video.weibocdn.com/sd8010.mp4"}
                }
              }]
            }
        """.trimIndent()
        val post = parser.parseAjaxTimeline(json).posts.single()
        assertEquals(1, post.media.size)
        assertEquals(MediaType.VIDEO, post.media[0].type)
        assertEquals("https://f.video.weibocdn.com/sd8010.mp4", post.media[0].originalUrl)
        assertEquals("https://wx1.sinaimg.cn/large/cover8010.jpg", post.media[0].thumbnailUrl)
    }

    @Test
    fun fullPostMetaFieldsArePopulated() {
        val rawJson = """
            {
              "ok": 1,
              "data": {"statuses": [{
                "idstr": "9001",
                "mid": "9001m",
                "mblogid": "9001b",
                "text": "full meta",
                "created_at": "Tue Dec 24 12:00:00 +0800 2026",
                "region_name": "广东",
                "isLongText": true,
                "isEdited": 1,
                "isTop": 1,
                "mblogtype": 0,
                "super_topic": {"tag_name": "Compose每日一练"},
                "user": {"idstr": "3009", "screen_name": "Meta", "profile_image_url": "http://tvax1.sinaimg.cn/m.jpg"},
                "page_info": {
                  "type": "article",
                  "object_type": "article",
                  "object_id": "card9001",
                  "page_title": "Linked article",
                  "page_pic": {"url": "http://wx1.sinaimg.cn/large/card.jpg"},
                  "page_url": "http://example.invalid/article"
                }
              }]}
            }
        """.trimIndent()

        val post = parser.parseMobileFriendsTimeline(rawJson).posts.single()
        assertEquals("9001m", post.mid)
        assertEquals("9001b", post.mblogid)
        assertTrue(post.isLongText)
        assertEquals("广东", post.regionName)
        assertTrue(post.isEdited)
        assertTrue(post.isTop)
        assertFalse(post.isAdOrPromoted)
        assertEquals("Compose每日一练", post.superTopicTag)
        assertNotNull(post.pageCard)
        assertEquals("Linked article", post.pageCard?.title)
        assertEquals("https://wx1.sinaimg.cn/large/card.jpg", post.pageCard?.pagePicUrl)
        assertEquals("https://example.invalid/article", post.pageCard?.pageUrl)
        assertEquals("https://tvax1.sinaimg.cn/m.jpg", post.author.avatarUrl)
    }

    @Test
    fun serverMaxIdZeroMinusOneAndDuplicateStopPaging() {
        fun pageWith(maxIdJson: String): String = """
            {"ok":1,"data":{"max_id":$maxIdJson,"statuses":[{"idstr":"9101","text":"t","mid":"9101"}]}}
        """.trimIndent()

        val zero = parser.parseMobileFriendsTimeline(pageWith("\"0\""), previousMaxId = "9000")
        assertNull(zero.maxId)
        assertFalse(zero.hasMore)

        val minusOne = parser.parseMobileFriendsTimeline(pageWith("\"-1\""), previousMaxId = "9000")
        assertNull(minusOne.maxId)
        assertFalse(minusOne.hasMore)

        val numericZero = parser.parseMobileFriendsTimeline(pageWith("0"), previousMaxId = "9000")
        assertNull(numericZero.maxId)
        assertFalse(numericZero.hasMore)

        val duplicate = parser.parseMobileFriendsTimeline(pageWith("\"9200\""), previousMaxId = "9200")
        assertEquals("9200", duplicate.maxId)
        assertFalse(duplicate.hasMore)

        val advance = parser.parseMobileFriendsTimeline(pageWith("\"9200\""), previousMaxId = "9100")
        assertEquals("9200", advance.maxId)
        assertTrue(advance.hasMore)

        // Ajax root max_id "0" also terminates (no fallback to last post id).
        val ajaxZero = parser.parseAjaxTimeline(
            """{"ok":1,"has_more":true,"max_id":"0","statuses":[{"idstr":"9301","text":"t"}]}"""
        )
        assertNull(ajaxZero.maxId)
        assertFalse(ajaxZero.hasMore)
    }

    @Test
    fun extractsUpToTwoHotCommentPreviewsAndDefaultsEmpty() {
        val rawJson = """
            {
              "ok": 1,
              "statuses": [
                {
                  "idstr": "9401",
                  "text": "Post with hot comments",
                  "created_at": "Tue Dec 24 12:00:00 +0800 2026",
                  "user": {"idstr": "1", "screen_name": "Poster"},
                  "hot_comments": [
                    {"user": {"screen_name": "Alice"}, "text": "<b>First</b><br/>hot reply"},
                    {"user": {"screen_name": "Bob"}, "text_raw": "Second reply"},
                    {"user": {"screen_name": "Carol"}, "text": "Third reply ignored"}
                  ]
                },
                {
                  "idstr": "9402",
                  "text": "Post with comments array fallback",
                  "created_at": "Tue Dec 24 12:01:00 +0800 2026",
                  "user": {"idstr": "2", "screen_name": "Poster2"},
                  "comments": [
                    {"user": {"screen_name": "Dave"}, "text": "Fallback comment"},
                    {"user": {"screen_name": "Eve"}, "text": "   "}
                  ]
                },
                {
                  "idstr": "9403",
                  "text": "Post without hot comments",
                  "created_at": "Tue Dec 24 12:02:00 +0800 2026",
                  "user": {"idstr": "3", "screen_name": "Poster3"}
                }
              ]
            }
        """.trimIndent()

        val page = parser.parseAjaxTimeline(rawJson)
        assertEquals(3, page.posts.size)
        assertEquals(
            listOf("Alice：First hot reply", "Bob：Second reply"),
            page.posts[0].hotCommentPreviews,
        )
        assertEquals(
            listOf("Dave：Fallback comment"),
            page.posts[1].hotCommentPreviews,
        )
        assertTrue(page.posts[2].hotCommentPreviews.isEmpty())
    }
}
