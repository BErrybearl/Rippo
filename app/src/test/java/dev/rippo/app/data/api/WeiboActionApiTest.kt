package dev.rippo.app.data.api

import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.MediaType
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Offline protocol-alignment tests for [WeiboActionApi] driven by MockWebServer.
 * Every id, nickname, token and body below is synthetic fixture data (no real content).
 */
class WeiboActionApiTest {

    private lateinit var server: MockWebServer
    private lateinit var client: WeiboActionApi

    private val mobileSt = "synthetic-mobile-st"
    private val webXsrf = "synthetic-web-xsrf"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("").toString().trimEnd('/')
        client = WeiboActionApi(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl,
            xsrfProvider = { mobileSt },
            webXsrfProvider = { webXsrf }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---- likes / favorites ----

    @Test
    fun likeAndUnlikeUseMobileAttitudeEndpointsWithSt() = runTest {
        server.enqueue(jsonResponse("""{"ok":1}"""))
        server.enqueue(jsonResponse("""{"ok":1}"""))

        client.setLike(postId = "m-5001", like = true)
        client.setLike(postId = "m-5001", like = false)

        val create = server.takeRequest()
        assertEquals("POST", create.method)
        assertEquals("/api/attitudes/create", create.requestUrl?.encodedPath)
        assertEquals(
            mapOf("id" to "m-5001", "attitude" to "heart", "st" to mobileSt),
            formParams(create)
        )

        val destroy = server.takeRequest()
        assertEquals("POST", destroy.method)
        assertEquals("/api/attitudes/destroy", destroy.requestUrl?.encodedPath)
        assertEquals(
            mapOf("id" to "m-5001", "attitude" to "heart", "st" to mobileSt),
            formParams(destroy)
        )
    }

    @Test
    fun favoriteAndUnfavoriteUseWebJsonWithRefererOriginAndNoPrewarmWhenXsrfPresent() = runTest {
        server.enqueue(jsonResponse("""{"ok":1}"""))
        server.enqueue(jsonResponse("""{"ok":1}"""))

        client.setFavorite(postId = "m-6001", favorite = true)
        client.setFavorite(postId = "m-6001", favorite = false)

        val create = server.takeRequest()
        assertEquals("POST", create.method)
        assertEquals("/ajax/statuses/createFavorites", create.requestUrl?.encodedPath)
        assertTrue(create.getHeader("Content-Type").orEmpty().startsWith("application/json"))
        assertEquals("""{"id":"m-6001"}""", create.body.readUtf8())
        assertEquals(WeiboActionApi.FAVORITES_REFERER, create.getHeader("Referer"))
        assertEquals("https://weibo.com/fav", create.getHeader("Referer"))
        assertEquals(WeiboActionApi.WEB_ORIGIN, create.getHeader("Origin"))
        assertEquals("https://weibo.com", create.getHeader("Origin"))

        val destroy = server.takeRequest()
        assertEquals("POST", destroy.method)
        // Official Weibo endpoint spelling: destoryFavorites.
        assertEquals("/ajax/statuses/destoryFavorites", destroy.requestUrl?.encodedPath)
        assertTrue(destroy.getHeader("Content-Type").orEmpty().startsWith("application/json"))
        assertEquals("""{"id":"m-6001"}""", destroy.body.readUtf8())
        assertEquals("https://weibo.com/fav", destroy.getHeader("Referer"))
        assertEquals("https://weibo.com", destroy.getHeader("Origin"))

        // webXsrfProvider reported a token, so no extra GET weibo.com/ warm-up happened.
        assertEquals(2, server.requestCount)
    }

    @Test
    fun favoritePrewarmsWebHomeWhenComXsrfIsMissing() = runTest {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), PassthroughCipherEngine())
        store.saveEntries(
            "uid-fixture",
            listOf(
                CookieEntry(name = "SUB", value = "synthetic_com_sub", domain = ".weibo.com", path = "/")
            )
        )
        val recorded = mutableListOf<Request>()
        val bridge = Interceptor { chain ->
            val request = chain.request()
            recorded.add(request)
            val target = server.url(request.url.encodedPath).newBuilder()
                .encodedQuery(request.url.encodedQuery)
                .build()
            chain.proceed(request.newBuilder().url(target).build())
        }
        val okHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(CookieHeaderInterceptor(store))
            .addInterceptor(bridge)
            .build()
        val api = WeiboActionApi(
            httpClient = okHttp,
            mobileBaseUrl = "https://m.weibo.cn",
            webBaseUrl = "https://weibo.com",
            xsrfProvider = { store.getXsrfTokenFor(WeiboActionApi.MOBILE_XSRF_HOST) },
            webXsrfProvider = {
                store.getXsrfTokenFor(WeiboActionApi.WEB_XSRF_HOST)?.takeIf { it.isNotBlank() }
            }
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .addHeader("Set-Cookie", "XSRF-TOKEN=synthetic-com-xsrf; Domain=.weibo.com; Path=/")
                .setBody("<html><body>合成首页</body></html>")
        )
        server.enqueue(jsonResponse("""{"ok":1}"""))

        api.setFavorite("m-7001", true)

        assertEquals(2, recorded.size)
        val warm = recorded[0]
        assertEquals("GET", warm.method)
        assertEquals("https://weibo.com/", warm.url.toString())
        assertNull(warm.header("X-XSRF-TOKEN"))

        val favorite = recorded[1]
        assertEquals("POST", favorite.method)
        assertEquals("https://weibo.com/ajax/statuses/createFavorites", favorite.url.toString())
        assertEquals("https://weibo.com/fav", favorite.header("Referer"))
        assertEquals("https://weibo.com", favorite.header("Origin"))
        assertEquals("synthetic-com-xsrf", favorite.header("X-XSRF-TOKEN"))
        assertTrue(favorite.header("Cookie").orEmpty().contains("SUB=synthetic_com_sub"))
        assertTrue(favorite.header("Cookie").orEmpty().contains("XSRF-TOKEN=synthetic-com-xsrf"))

        val serverWarm = server.takeRequest()
        assertEquals("GET", serverWarm.method)
        assertEquals("/", serverWarm.requestUrl?.encodedPath)
        val serverFavorite = server.takeRequest()
        assertEquals("POST", serverFavorite.method)
        assertEquals("/ajax/statuses/createFavorites", serverFavorite.requestUrl?.encodedPath)
        assertEquals("""{"id":"m-7001"}""", serverFavorite.body.readUtf8())
        assertEquals("synthetic-com-xsrf", serverFavorite.getHeader("X-XSRF-TOKEN"))
    }

    // ---- publishing ----

    @Test
    fun postStatusAndUploadPicUseMobileStatusesEndpointsWithSt() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"new-1","idstr":"new-1","mid":"new-1","mblogid":"mb-1"}}"""))
        val createdId = client.postStatus(
            text = "合成发布正文",
            picIds = listOf("pic-1", "pic-2")
        )
        assertEquals("new-1", createdId)

        val update = server.takeRequest()
        assertEquals("POST", update.method)
        assertEquals("/api/statuses/update", update.requestUrl?.encodedPath)
        val updateForm = formParams(update)
        assertEquals("合成发布正文", updateForm["content"])
        assertEquals("pic-1,pic-2", updateForm["picId"])
        assertEquals("0", updateForm["visible"])
        assertEquals(mobileSt, updateForm["st"])
        assertFalse(updateForm.containsKey("pic_ids"))

        server.enqueue(jsonResponse("""{"ok":1,"data":{"pic_id":"pic-9"}}"""))
        val picId = client.uploadPic(
            imageBytes = byteArrayOf(1, 2, 3, 4, 5),
            fileName = "synthetic-test.jpg",
            mimeType = "image/jpeg"
        )
        assertEquals("pic-9", picId)

        val upload = server.takeRequest()
        assertEquals("POST", upload.method)
        assertEquals("/api/statuses/uploadPic", upload.requestUrl?.encodedPath)
        val contentType = upload.getHeader("Content-Type").orEmpty()
        assertTrue(contentType.startsWith("multipart/form-data"))
        val rawBody = upload.body.readUtf8()
        assertTrue(rawBody.contains("name=\"type\""))
        assertTrue(rawBody.contains("name=\"st\""))
        assertTrue(rawBody.contains(mobileSt))
        assertTrue(rawBody.contains("name=\"pic\""))
        assertTrue(rawBody.contains("filename=\"synthetic-test.jpg\""))
        assertTrue(rawBody.contains("Content-Type: image/jpeg"))
    }

    @Test
    fun repostAndCommentAndReplyUseRealMobileFormFields() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"r-1"}}"""))
        val repostId = client.repostStatus(
            postId = "m-7001",
            text = "合成转发语",
            commentAlso = true
        )
        assertEquals("r-1", repostId)
        val repost = server.takeRequest()
        assertEquals("POST", repost.method)
        assertEquals("/api/statuses/repost", repost.requestUrl?.encodedPath)
        val repostForm = formParams(repost)
        assertEquals(
            mapOf(
                "id" to "m-7001",
                "mid" to "m-7001",
                "content" to "合成转发语",
                "dualPost" to "1",
                "st" to mobileSt
            ),
            repostForm
        )
        assertFalse(repostForm.containsKey("is_comment"))

        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"c-1"}}"""))
        val commentId = client.postComment(
            postId = "m-7001",
            text = "合成评论内容",
            repostAlso = true
        )
        assertEquals("c-1", commentId)
        val comment = server.takeRequest()
        assertEquals("POST", comment.method)
        assertEquals("/api/comments/create", comment.requestUrl?.encodedPath)
        val commentForm = formParams(comment)
        assertEquals(
            mapOf(
                "id" to "m-7001",
                "mid" to "m-7001",
                "content" to "合成评论内容",
                "dualPost" to "1",
                "st" to mobileSt
            ),
            commentForm
        )
        assertFalse(commentForm.containsKey("comment"))
        assertFalse(commentForm.containsKey("is_repost"))

        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"r-2"}}"""))
        val replyId = client.replyComment(
            commentId = "c-1",
            text = "合成楼中楼回复",
            postId = "m-7001"
        )
        assertEquals("r-2", replyId)
        val reply = server.takeRequest()
        assertEquals("POST", reply.method)
        assertEquals("/api/comments/reply", reply.requestUrl?.encodedPath)
        val replyForm = formParams(reply)
        assertEquals(
            mapOf(
                "cid" to "c-1",
                "id" to "m-7001",
                "mid" to "m-7001",
                "content" to "合成楼中楼回复",
                "st" to mobileSt
            ),
            replyForm
        )
        assertFalse(replyForm.containsKey("comment"))
    }

    @Test
    fun repostAndCommentDefaultDualPostIsZero() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"r-0"}}"""))
        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"c-0"}}"""))

        client.repostStatus(postId = "m-7002", text = "仅转发")
        client.postComment(postId = "m-7002", text = "仅评论")

        val repostForm = formParams(server.takeRequest())
        assertEquals("0", repostForm["dualPost"])
        assertEquals("m-7002", repostForm["id"])
        assertEquals("仅转发", repostForm["content"])

        val commentForm = formParams(server.takeRequest())
        assertEquals("0", commentForm["dualPost"])
        assertEquals("m-7002", commentForm["id"])
        assertEquals("仅评论", commentForm["content"])
    }

    // ---- comments: buildComments flow sort / hotFlowChild ----

    @Test
    fun hotCommentsUseBuildCommentsWithFlowZeroAndRepliesUseHotFlowChild() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "max_id": "9002",
                  "max_id_type": 0,
                  "data": [
                    {
                      "id": "c1",
                      "text": "<b>顶楼评论</b>",
                      "created_at": "2026-12-26",
                      "like_counts": 12,
                      "user": {
                        "id": 10,
                        "screen_name": "合成甲",
                        "profile_image_url": "http://avatar.example/a.jpg"
                      },
                      "pic": {
                        "pid": "p1",
                        "url": "http://wx1.sinaimg.cn/orj360/comment.jpg",
                        "large": {
                          "url": "http://wx1.sinaimg.cn/large/comment.jpg",
                          "width": 1200,
                          "height": 800
                        },
                        "geo": {"width": 1200, "height": 800}
                      },
                      "comments": [
                        {
                          "id": "c1-1",
                          "text_raw": "楼中楼回复",
                          "created_at": "2026-12-26",
                          "like_counts": 2,
                          "user": {"id": 11, "screen_name": "合成乙"}
                        }
                      ]
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val page = client.fetchCommentsPage(
            postId = "5001",
            sort = CommentSort.HOT,
            maxId = "9001",
            mid = "mid-5001"
        )

        assertEquals(1, page.comments.size)
        assertEquals("9002", page.maxId)
        assertEquals(0, page.maxIdType)
        assertTrue(page.hasMore)
        val comment = page.comments.single()
        assertEquals("c1", comment.id)
        assertEquals("顶楼评论", comment.text)
        assertEquals("合成甲", comment.author.screenName)
        assertEquals("https://avatar.example/a.jpg", comment.author.avatarUrl)
        assertEquals(12, comment.likesCount)
        assertNotNull(comment.image)
        assertEquals("https://wx1.sinaimg.cn/large/comment.jpg", comment.image?.originalUrl)
        assertEquals(MediaType.IMAGE, comment.image?.type)
        assertEquals(1200, comment.image?.width)
        assertEquals(1, comment.subComments.size)
        assertEquals("c1-1", comment.subComments.single().id)
        assertEquals("楼中楼回复", comment.subComments.single().text)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/ajax/statuses/buildComments", request.requestUrl?.encodedPath)
        assertEquals("5001", request.requestUrl?.queryParameter("id"))
        assertEquals("0", request.requestUrl?.queryParameter("flow"))
        assertEquals("2", request.requestUrl?.queryParameter("is_show_bulletin"))
        assertEquals("0", request.requestUrl?.queryParameter("is_mix"))
        assertEquals("1", request.requestUrl?.queryParameter("is_reload"))
        assertEquals("20", request.requestUrl?.queryParameter("count"))
        assertEquals("9001", request.requestUrl?.queryParameter("max_id"))
        assertEquals("0", request.requestUrl?.queryParameter("max_id_type"))
        assertNull(request.requestUrl?.queryParameter("mid"))

        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "data": [
                      {
                        "id": "c1-1",
                        "text_raw": "楼中楼回复",
                        "created_at": "2026-12-26",
                        "like_counts": 2,
                        "user": {"id": 11, "screen_name": "合成乙"}
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val replies = client.fetchCommentReplies(commentId = "c1", maxId = "r-100")
        assertEquals(1, replies.size)
        assertEquals("c1-1", replies.single().id)
        assertEquals("楼中楼回复", replies.single().text)

        val repliesRequest = server.takeRequest()
        assertEquals("GET", repliesRequest.method)
        assertEquals("/comments/hotFlowChild", repliesRequest.requestUrl?.encodedPath)
        assertEquals("c1", repliesRequest.requestUrl?.queryParameter("cid"))
        assertEquals("r-100", repliesRequest.requestUrl?.queryParameter("max_id"))
        assertEquals("0", repliesRequest.requestUrl?.queryParameter("max_id_type"))
    }

    @Test
    fun timeCommentsUseBuildCommentsWithFlowOneAndCursor() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "max_id": "7770",
                  "max_id_type": 1,
                  "data": [
                    {
                      "id": "t1",
                      "text": "<i>时间序评论</i>",
                      "created_at": "2026-12-26",
                      "like_counts": "7",
                      "user": {"id": 20, "screen_name": "合成丙"},
                      "comments": [
                        {
                          "id": "t1-1",
                          "text_raw": "时间序子回复",
                          "user": {"id": 21, "screen_name": "合成丁"}
                        }
                      ]
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val page = client.fetchCommentsPage(
            postId = "5001",
            sort = CommentSort.TIME,
            maxId = "777",
            midType = 1
        )

        assertEquals(1, page.comments.size)
        assertEquals("7770", page.maxId)
        assertEquals(1, page.maxIdType)
        val comment = page.comments.single()
        assertEquals("t1", comment.id)
        assertEquals("时间序评论", comment.text)
        assertEquals(7, comment.likesCount)
        assertEquals("合成丙", comment.author.screenName)
        assertEquals(1, comment.subComments.size)
        assertEquals("时间序子回复", comment.subComments.single().text)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/ajax/statuses/buildComments", request.requestUrl?.encodedPath)
        assertEquals("5001", request.requestUrl?.queryParameter("id"))
        assertEquals("1", request.requestUrl?.queryParameter("flow"))
        assertEquals("2", request.requestUrl?.queryParameter("is_show_bulletin"))
        assertEquals("0", request.requestUrl?.queryParameter("is_mix"))
        assertEquals("1", request.requestUrl?.queryParameter("is_reload"))
        assertEquals("20", request.requestUrl?.queryParameter("count"))
        assertEquals("777", request.requestUrl?.queryParameter("max_id"))
        assertEquals("1", request.requestUrl?.queryParameter("max_id_type"))
    }

    @Test
    fun commentRegionNameAndFanBadgeAreParsedFromMobileAndSourceFallbacks() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "id": "c-region-1",
                      "text": "评论正文一",
                      "created_at": "2026-12-26",
                      "like_counts": 1,
                      "region_name": "发布于 广东",
                      "fan_badge_text": "铁粉",
                      "user": {"id": 30, "screen_name": "属地甲"}
                    },
                    {
                      "id": "c-region-2",
                      "text": "评论正文二",
                      "created_at": "2026-12-26",
                      "ip_location": "IP属地：北京",
                      "user": {"id": 31, "screen_name": "属地乙", "fan_badge_text": "金粉"}
                    },
                    {
                      "id": "c-region-3",
                      "text": "评论正文三",
                      "created_at": "2026-12-26",
                      "source": "来自 上海",
                      "user": {"id": 32, "screen_name": "属地丙"}
                    },
                    {
                      "id": "c-region-4",
                      "text": "评论正文四",
                      "created_at": "2026-12-26",
                      "source": "iPhone客户端",
                      "user": {"id": 33, "screen_name": "设备甲"}
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val page = client.fetchCommentsPage(postId = "5001", sort = CommentSort.HOT)
        assertEquals(4, page.comments.size)

        assertEquals("广东", page.comments[0].regionName)
        assertEquals("铁粉", page.comments[0].fanBadgeText)

        assertEquals("北京", page.comments[1].regionName)
        assertEquals("金粉", page.comments[1].fanBadgeText)

        // region_name / ip_location 都缺时回退 comment.source 的短地域文本。
        assertEquals("上海", page.comments[2].regionName)
        assertEquals("", page.comments[2].fanBadgeText)

        // 纯设备串（iPhone客户端）不当作属地。
        assertEquals("", page.comments[3].regionName)
        server.takeRequest()
    }

    @Test
    fun regionFromCommentSourceFiltersDeviceTokensAndNormalizesPrefixes() {
        assertEquals("广东", regionFromCommentSource("来自 广东"))
        assertEquals("上海", regionFromCommentSource("来自 上海 · iPhone客户端"))
        assertEquals("北京", regionFromCommentSource("IP属地：北京"))
        assertEquals("", regionFromCommentSource("iPhone客户端"))
        assertEquals("", regionFromCommentSource("Android客户端"))
        assertEquals("", regionFromCommentSource(""))
    }

    @Test
    fun longTextUsesStatusesExtend() = runTest {
        server.enqueue(
            jsonResponse(
                """{"ok":1,"data":{"longTextContent":"<p>第一段合成长文</p><br/>第二段合成长文"}}"""
            )
        )

        val text = client.fetchLongText("m-8001")

        assertEquals("第一段合成长文\n第二段合成长文", text)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/statuses/extend", request.requestUrl?.encodedPath)
        assertEquals("m-8001", request.requestUrl?.queryParameter("id"))
    }

    // ---- super topics ----

    @Test
    fun superTopicsAndCheckInUseFollowsuperAndNewGetAjSuperCheckin() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {
                        "card_type": "11",
                        "card_group": [
                          {
                            "containerid": "100808RIPPO001",
                            "title": "合成超话甲",
                            "desc1": "等级 5",
                            "desc2": "粉丝 1.2万",
                            "is_sign": 0
                          },
                          {
                            "containerid": "100808RIPPO002",
                            "topic_name": "合成超话乙",
                            "level_num": 3,
                            "followers_count": 4567,
                            "is_checkin": 1
                          }
                        ]
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val topics = client.fetchMySuperTopics()
        assertEquals(2, topics.size)
        val first = topics[0]
        assertEquals("100808RIPPO001", first.id)
        assertEquals("合成超话甲", first.name)
        assertEquals(5, first.level)
        assertEquals("1.2万", first.memberCountText)
        assertFalse(first.isCheckedIn)
        val second = topics[1]
        assertEquals("100808RIPPO002", second.id)
        assertEquals("合成超话乙", second.name)
        assertEquals(3, second.level)
        assertEquals("4567", second.memberCountText)
        assertTrue(second.isCheckedIn)

        val listRequest = server.takeRequest()
        assertEquals("GET", listRequest.method)
        assertEquals("/api/container/getIndex", listRequest.requestUrl?.encodedPath)
        assertEquals(
            WeiboActionApi.FOLLOW_SUPER_CONTAINER_ID,
            listRequest.requestUrl?.queryParameter("containerid")
        )

        server.enqueue(jsonResponse("""{"code":"100000","msg":"签到成功","data":{}}"""))
        client.checkInSuperTopic("100808RIPPO001")

        val checkIn = server.takeRequest()
        assertEquals("GET", checkIn.method)
        assertEquals("/p/aj/general/button", checkIn.requestUrl?.encodedPath)
        assertEquals("6", checkIn.requestUrl?.queryParameter("ajwvr"))
        assertEquals(
            "http://i.huati.weibo.com/aj/super/checkin",
            checkIn.requestUrl?.queryParameter("api")
        )
        assertEquals(WeiboActionApi.SUPER_TOPIC_CHECKIN_API, checkIn.requestUrl?.queryParameter("api"))
        assertEquals("100808RIPPO001", checkIn.requestUrl?.queryParameter("id"))
        assertEquals("0", checkIn.requestUrl?.queryParameter("status"))
        assertEquals("签到", checkIn.requestUrl?.queryParameter("texta"))
        assertEquals("已签到", checkIn.requestUrl?.queryParameter("textb"))
    }

    // ---- notifications / messages ----

    @Test
    fun notificationsUseMobileMessageEndpoints() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {
                        "id": "n-1",
                        "user": {"id": 31, "screen_name": "合成通知人"},
                        "mblog": {"id": "p-1", "text_raw": "被提及的合成帖子"},
                        "text": "<b>@合成用户</b> 来看",
                        "created_at": "2026-12-26",
                        "unread": true
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val mentions = client.fetchNotifications("mentions")
        assertEquals(1, mentions.size)
        val mention = mentions.single()
        assertEquals("n-1", mention.id)
        assertEquals("合成通知人", mention.sender.screenName)
        assertEquals("@合成用户 来看", mention.text)
        assertEquals("被提及的合成帖子", mention.targetExcerpt)
        assertEquals("p-1", mention.postId)
        assertEquals("2026-12-26", mention.createdAt)
        assertTrue(mention.unread)
        val mentionRequest = server.takeRequest()
        assertEquals("GET", mentionRequest.method)
        assertEquals("/message/mentionsAt", mentionRequest.requestUrl?.encodedPath)
        assertEquals("1", mentionRequest.requestUrl?.queryParameter("page"))

        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "list": [
                      {
                        "id": "n-2",
                        "user": {"id": 32, "screen_name": "合成评论人"},
                        "mblog": {"id": "p-2", "text_raw": "被评论的合成帖子"},
                        "text": "评论了你的微博",
                        "created_at": "2026-12-26",
                        "read": true
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val comments = client.fetchNotifications("comment")
        assertEquals(1, comments.size)
        assertEquals("评论了你的微博", comments.single().text)
        assertFalse(comments.single().unread)
        assertEquals("/message/cmt", server.takeRequest().requestUrl?.encodedPath)

        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "list": [
                      {
                        "id": "n-3",
                        "user": {"id": 33, "screen_name": "合成点赞人"},
                        "target": {"id": "p-3", "text_raw": "被点赞的合成帖子"},
                        "text": "赞了你",
                        "created_at": "2026-12-26",
                        "unread": 1
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val likes = client.fetchNotifications("like")
        assertEquals(1, likes.size)
        assertEquals("被点赞的合成帖子", likes.single().targetExcerpt)
        assertTrue(likes.single().unread)
        assertEquals("/message/attitude", server.takeRequest().requestUrl?.encodedPath)

        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "id": "conv-1",
                      "user": {"id": 34, "screen_name": "合成私信人"},
                      "messages": [
                        {"text": "<b>最后一条合成私信</b>", "created_at": "2026-12-26 12:00"}
                      ],
                      "unread_count": 2
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        val conversations = client.fetchNotifications("msglist")
        assertEquals(1, conversations.size)
        assertEquals("conv-1", conversations.single().id)
        assertEquals("最后一条合成私信", conversations.single().text)
        assertTrue(conversations.single().unread)
        assertEquals("/message/msglist", server.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun chatListUsesMessageMsglistDataArrayAndMapsUnreadCount() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "id": "conv-9",
                      "user": {"id": 41, "screen_name": "合成聊天对象"},
                      "last_message": {
                        "text": "<b>你好</b>",
                        "created_at": "2026-12-26 11:00"
                      },
                      "unread": 3
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        val conversations = client.fetchChatList(page = 2)
        assertEquals(1, conversations.size)
        val conversation = conversations.single()
        assertEquals("conv-9", conversation.id)
        assertEquals("合成聊天对象", conversation.user.screenName)
        assertEquals("你好", conversation.lastMessage)
        assertEquals("2026-12-26 11:00", conversation.updatedAt)
        assertEquals(3, conversation.unreadCount)

        val listRequest = server.takeRequest()
        assertEquals("GET", listRequest.method)
        assertEquals("/message/msglist", listRequest.requestUrl?.encodedPath)
        assertEquals("2", listRequest.requestUrl?.queryParameter("page"))
    }

    @Test
    fun fetchChatMessagesUsesApiChatListWithMandatoryUid() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "data": [
                      {
                        "id": "msg-1",
                        "text": "合成自己消息",
                        "created_at": "2026-12-26 10:00",
                        "from_uid": "uid-me",
                        "from_user": {"id": "uid-me", "screen_name": "合成自己"}
                      },
                      {
                        "id": "msg-2",
                        "text": "<b>对方消息</b>",
                        "created_at": "2026-12-26 10:01",
                        "from_uid": "uid-41",
                        "from_user": {"id": "uid-41", "screen_name": "合成聊天对象"}
                      }
                    ],
                    "max_id": "9001"
                  }
                }
                """.trimIndent()
            )
        )

        val messages = client.fetchChatMessages(uid = "uid-41", maxId = "9000")

        assertEquals(2, messages.size)
        val mine = messages[0]
        assertEquals("msg-1", mine.id)
        assertEquals("合成自己消息", mine.text)
        assertTrue(mine.fromMe)
        assertEquals("合成自己", mine.sender?.screenName)
        assertEquals("2026-12-26 10:00", mine.createdAt)
        val peer = messages[1]
        assertEquals("msg-2", peer.id)
        assertEquals("对方消息", peer.text)
        assertFalse(peer.fromMe)
        assertEquals("uid-41", peer.sender?.id)
        assertEquals("合成聊天对象", peer.sender?.screenName)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/chat/list", request.requestUrl?.encodedPath)
        assertEquals("uid-41", request.requestUrl?.queryParameter("uid"))
        assertEquals("9000", request.requestUrl?.queryParameter("max_id"))

        val blankUid = runCatching { client.fetchChatMessages(uid = "   ") }.exceptionOrNull()
        assertTrue(blankUid is IllegalArgumentException)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun sendChatMessageUsesMobileChatSendWithSt() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"id":"msg-9"}}"""))
        val sentId = client.sendChatMessage(uid = "uid-41", text = "下午好合成消息")
        assertEquals("msg-9", sentId)
        val send = server.takeRequest()
        assertEquals("POST", send.method)
        assertEquals("/api/chat/send", send.requestUrl?.encodedPath)
        assertEquals(
            mapOf("uid" to "uid-41", "content" to "下午好合成消息", "st" to mobileSt),
            formParams(send)
        )
    }

    // ---- profile / favorites ----

    @Test
    fun userProfileUsesContainerGetIndexAndParsesHumanizedCounts() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "userInfo": {
                      "id": 123,
                      "idstr": "uid-7",
                      "screen_name": "合成统计用户",
                      "profile_image_url": "http://tvax1.sinaimg.cn/crop.0.0.1.1.50.jpg",
                      "verified": true,
                      "verified_reason": "合成认证",
                      "description": "<b>合成简介</b>",
                      "followers_count": "1.2万",
                      "follow_count": "3,456",
                      "statuses_count": "1.5万",
                      "location": "合成属地"
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val profile = client.fetchUserProfile("uid-7")

        assertEquals("uid-7", profile.user.id)
        assertEquals("合成统计用户", profile.user.screenName)
        assertEquals("https://tvax1.sinaimg.cn/crop.0.0.1.1.50.jpg", profile.user.avatarUrl)
        assertTrue(profile.user.verified)
        assertEquals("合成认证", profile.user.verifiedReason)
        assertEquals("合成简介", profile.description)
        assertEquals(12_000, profile.followersCount)
        assertEquals(3_456, profile.followingCount)
        assertEquals(15_000, profile.postsCount)
        assertEquals("合成属地", profile.location)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/container/getIndex", request.requestUrl?.encodedPath)
        assertEquals("uid", request.requestUrl?.queryParameter("type"))
        assertEquals("uid-7", request.requestUrl?.queryParameter("value"))
        assertEquals("100505uid-7", request.requestUrl?.queryParameter("containerid"))
    }

    @Test
    fun favoritesListUsesWebEndpoint() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "favorites": [
                      {
                        "status": {
                          "id": "p-9",
                          "idstr": "p-9",
                          "mid": "p-9",
                          "created_at": "2026-12-26",
                          "text_raw": "收藏的合成帖子",
                          "user": {"id": 51, "screen_name": "合成收藏作者"},
                          "attitudes_count": 5,
                          "comments_count": 2,
                          "reposts_count": 1
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val favorites = client.fetchFavorites(page = 1)

        assertEquals(1, favorites.size)
        assertEquals("p-9", favorites.single().id)
        assertEquals("收藏的合成帖子", favorites.single().text)
        assertEquals("合成收藏作者", favorites.single().author.screenName)
        assertEquals(5, favorites.single().likesCount)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/ajax/favorites/all_fav", request.requestUrl?.encodedPath)
        assertEquals("1", request.requestUrl?.queryParameter("page"))
    }

    // ---- failure classification ----

    @Test
    fun mobileWritesFailClosedWithoutXsrfToken() = runTest {
        val noToken = WeiboActionApi(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            mobileBaseUrl = server.url("").toString().trimEnd('/'),
            webBaseUrl = server.url("").toString().trimEnd('/'),
            xsrfProvider = { null },
            webXsrfProvider = { null }
        )
        val writes: List<suspend () -> Unit> = listOf(
            { noToken.setLike("m-1", true) },
            { noToken.postStatus("合成正文") },
            { noToken.uploadPic(byteArrayOf(1, 2)) },
            { noToken.repostStatus("m-1", "合成转发") },
            { noToken.postComment("m-1", "合成评论") },
            { noToken.replyComment("c-1", "合成回复", "m-1") },
            { noToken.sendChatMessage("uid-1", "合成私信") }
        )
        for (write in writes) {
            val error = expectApiFailure { write() }
            assertEquals(OnlineFailureKind.NEED_LOGIN, error.failureKind)
            assertEquals(OnlineFailureKind.NEED_LOGIN.userMessage, error.message)
            assertEquals(-1, error.httpStatus)
            assertEquals(OnlineResponseShape.NO_RESPONSE, error.responseShape)
        }
        assertEquals(0, server.requestCount)

        val throwing = WeiboActionApi(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            mobileBaseUrl = server.url("").toString().trimEnd('/'),
            webBaseUrl = server.url("").toString().trimEnd('/'),
            xsrfProvider = { throw IllegalStateException("synthetic provider failure") }
        )
        val providerError = expectApiFailure { throwing.setLike("m-1", true) }
        assertEquals(OnlineFailureKind.NEED_LOGIN, providerError.failureKind)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun errorsClassifyIntoOnlineFailureKindsWithFixedMessages() = runTest {
        // 200 HTML risk/captcha page (must never be treated as logged out).
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .setBody("<html><body>合成风控页</body></html>")
        )
        val htmlError = expectApiFailure { client.setLike("m-1", true) }
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, htmlError.failureKind)
        assertEquals(200, htmlError.httpStatus)
        assertEquals(OnlineResponseShape.HTML, htmlError.responseShape)
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA.userMessage, htmlError.message)
        server.takeRequest()

        // ok=-100 means session verification rejected.
        server.enqueue(jsonResponse("""{"ok":-100,"msg":"服务端提示不应泄入异常文案"}"""))
        val loginError = expectApiFailure { client.fetchHotSearch() }
        assertEquals(OnlineFailureKind.NEED_LOGIN, loginError.failureKind)
        assertEquals(200, loginError.httpStatus)
        assertEquals(-100, loginError.weiboOk)
        assertEquals(OnlineFailureKind.NEED_LOGIN.userMessage, loginError.message)
        assertFalse(loginError.message.contains("服务端提示"))
        server.takeRequest()

        // 418 / 432 risk control.
        for (status in listOf(418, 432)) {
            server.enqueue(
                MockResponse()
                    .setResponseCode(status)
                    .setHeader("Content-Type", "text/html")
                    .setBody("<html>合成限风控</html>")
            )
            val risk = expectApiFailure { client.setLike("m-1", true) }
            assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, risk.failureKind)
            assertEquals(status, risk.httpStatus)
            assertEquals(OnlineResponseShape.HTML, risk.responseShape)
            assertTrue(risk.message.contains("HTTP $status"))
            assertTrue(risk.message.contains(OnlineFailureKind.RISK_OR_CAPTCHA.userMessage))
            assertFalse(risk.message.contains("合成限风控"))
            server.takeRequest()
        }

        // 429 rate limited.
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Content-Type", "text/plain")
                .setBody("slow down")
        )
        val rateLimited = expectApiFailure { client.fetchHotSearch() }
        assertEquals(OnlineFailureKind.RATE_LIMITED, rateLimited.failureKind)
        assertEquals(429, rateLimited.httpStatus)
        assertTrue(rateLimited.message.contains("HTTP 429"))
        assertTrue(rateLimited.message.contains(OnlineFailureKind.RATE_LIMITED.userMessage))
        server.takeRequest()

        // 5xx server failure.
        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setHeader("Content-Type", "text/plain")
                .setBody("server error")
        )
        val serverError = expectApiFailure { client.setLike("m-1", true) }
        assertEquals(OnlineFailureKind.SERVER, serverError.failureKind)
        assertEquals(500, serverError.httpStatus)
        assertTrue(serverError.message.contains("HTTP 500"))
        assertTrue(serverError.message.contains(OnlineFailureKind.SERVER.userMessage))
        assertFalse(serverError.message.contains("server error"))
        server.takeRequest()

        // Malformed JSON on HTTP 200 -> parse error with fixed message.
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("{this is not json")
        )
        val parseError = expectApiFailure { client.fetchHotSearch() }
        assertEquals(OnlineFailureKind.PARSE_ERROR, parseError.failureKind)
        assertEquals(OnlineFailureKind.PARSE_ERROR.userMessage, parseError.message)
        server.takeRequest()

        // Transport IOException -> OFFLINE (dead localhost endpoint after server shutdown).
        val deadServer = MockWebServer()
        deadServer.start()
        val deadUrl = deadServer.url("").toString().trimEnd('/')
        deadServer.shutdown()
        val offlineApi = WeiboActionApi(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            mobileBaseUrl = deadUrl,
            webBaseUrl = deadUrl,
            xsrfProvider = { mobileSt },
            webXsrfProvider = { webXsrf }
        )
        val offline = expectApiFailure { offlineApi.fetchHotSearch() }
        assertEquals(OnlineFailureKind.OFFLINE, offline.failureKind)
        assertEquals(OnlineFailureKind.OFFLINE.userMessage, offline.message)
    }

    // ---- CookieHeaderInterceptor integration ----

    @Test
    fun cookieHeaderInterceptorInjectsMobileAndDesktopCookiesStAndHeaders() = runTest {
        val store = SecureCookieStore(InMemoryKeyValueStorage(), PassthroughCipherEngine())
        store.saveEntries(
            "uid-fixture",
            listOf(
                CookieEntry(name = "SUB", value = "synthetic_cn_sub", domain = ".weibo.cn", path = "/"),
                CookieEntry(name = "XSRF-TOKEN", value = "synthetic_cn_xsrf", domain = ".weibo.cn", path = "/"),
                CookieEntry(name = "SUB", value = "synthetic_com_sub", domain = ".weibo.com", path = "/"),
                CookieEntry(name = "XSRF-TOKEN", value = "synthetic_com_xsrf", domain = ".weibo.com", path = "/")
            )
        )

        val recorded = mutableListOf<Request>()
        // Captures the interceptor-built request (official https host + headers) and
        // bridges it to the MockWebServer that actually answers.
        val bridge = Interceptor { chain ->
            val request = chain.request()
            recorded.add(request)
            val target = server.url(request.url.encodedPath).newBuilder()
                .encodedQuery(request.url.encodedQuery)
                .build()
            chain.proceed(request.newBuilder().url(target).build())
        }
        val okHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(CookieHeaderInterceptor(store))
            .addInterceptor(bridge)
            .build()
        val api = WeiboActionApi(
            httpClient = okHttp,
            mobileBaseUrl = "https://m.weibo.cn",
            webBaseUrl = "https://weibo.com",
            xsrfProvider = { store.getXsrfTokenFor(WeiboActionApi.MOBILE_XSRF_HOST) },
            webXsrfProvider = { store.getXsrfTokenFor(WeiboActionApi.WEB_XSRF_HOST) }
        )

        server.enqueue(jsonResponse("""{"ok":1}"""))
        api.setLike("m-9001", true)
        server.enqueue(jsonResponse("""{"ok":1}"""))
        api.setFavorite("m-9001", true)

        assertEquals(2, recorded.size)

        val mobile = recorded[0]
        assertEquals("https://m.weibo.cn/api/attitudes/create", mobile.url.toString())
        assertEquals("POST", mobile.method)
        assertEquals("SUB=synthetic_cn_sub; XSRF-TOKEN=synthetic_cn_xsrf", mobile.header("Cookie"))
        assertEquals("synthetic_cn_xsrf", mobile.header("X-XSRF-TOKEN"))
        assertEquals(CookieHeaderInterceptor.DEFAULT_MOBILE_USER_AGENT, mobile.header("User-Agent"))
        assertEquals("https://m.weibo.cn/", mobile.header("Referer"))
        assertEquals("XMLHttpRequest", mobile.header("X-Requested-With"))
        assertEquals("1", mobile.header("MWeibo-Pwa"))
        val mobileServer = server.takeRequest()
        assertEquals(
            mapOf("id" to "m-9001", "attitude" to "heart", "st" to "synthetic_cn_xsrf"),
            formParams(mobileServer)
        )

        val desktop = recorded[1]
        assertEquals("https://weibo.com/ajax/statuses/createFavorites", desktop.url.toString())
        assertEquals("POST", desktop.method)
        assertEquals("SUB=synthetic_com_sub; XSRF-TOKEN=synthetic_com_xsrf", desktop.header("Cookie"))
        assertEquals("synthetic_com_xsrf", desktop.header("X-XSRF-TOKEN"))
        assertEquals(CookieHeaderInterceptor.DEFAULT_DESKTOP_USER_AGENT, desktop.header("User-Agent"))
        assertEquals("https://weibo.com/fav", desktop.header("Referer"))
        assertEquals("https://weibo.com", desktop.header("Origin"))
        assertEquals("XMLHttpRequest", desktop.header("X-Requested-With"))
        assertNull(desktop.header("MWeibo-Pwa"))
        val desktopServer = server.takeRequest()
        assertEquals("""{"id":"m-9001"}""", desktopServer.body.readUtf8())
    }

    // ---- W4-2 read endpoints: user feed, user search, super-topic feed, chat variants ----

    @Test
    fun fetchUserPostsUsesUidContainerAndParsesMblogs() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {
                        "card_type": "11",
                        "mblog": {
                          "id": "p-101",
                          "idstr": "p-101",
                          "mid": "p-101",
                          "created_at": "2026-12-27",
                          "text_raw": "用户微博甲",
                          "user": {
                            "id": 61,
                            "screen_name": "合成博主",
                            "profile_image_url": "http://tvax1.sinaimg.cn/a.jpg"
                          },
                          "attitudes_count": 8,
                          "comments_count": 3,
                          "reposts_count": 2
                        }
                      },
                      {
                        "card_type": "11",
                        "card_group": [
                          {
                            "mblog": {
                              "id": "p-102",
                              "idstr": "p-102",
                              "mid": "p-102",
                              "created_at": "2026-12-27",
                              "text": "<b>用户微博乙</b>",
                              "user": {"id": 61, "screen_name": "合成博主"},
                              "attitudes_count": "11",
                              "comments_count": 0,
                              "reposts_count": 1
                            }
                          }
                        ]
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val posts = client.fetchUserPosts(uid = "uid-77", sinceId = "since-9")

        assertEquals(2, posts.size)
        assertEquals("p-101", posts[0].id)
        assertEquals("用户微博甲", posts[0].text)
        assertEquals("合成博主", posts[0].author.screenName)
        assertEquals("https://tvax1.sinaimg.cn/a.jpg", posts[0].author.avatarUrl)
        assertEquals(8, posts[0].likesCount)
        assertEquals(3, posts[0].commentsCount)
        assertEquals(2, posts[0].repostsCount)
        assertEquals("p-102", posts[1].id)
        assertEquals("用户微博乙", posts[1].text)
        assertEquals(11, posts[1].likesCount)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/container/getIndex", request.requestUrl?.encodedPath)
        assertEquals("uid", request.requestUrl?.queryParameter("type"))
        assertEquals("uid-77", request.requestUrl?.queryParameter("value"))
        assertEquals("107603uid-77", request.requestUrl?.queryParameter("containerid"))
        assertEquals("since-9", request.requestUrl?.queryParameter("since_id"))

        server.enqueue(jsonResponse("""{"ok":1,"data":{"cards":[]}}"""))
        val empty = client.fetchUserPosts("uid-77")
        assertTrue(empty.isEmpty())
        val emptyRequest = server.takeRequest()
        assertEquals("107603uid-77", emptyRequest.requestUrl?.queryParameter("containerid"))
        assertNull(emptyRequest.requestUrl?.queryParameter("since_id"))

        val blankUid = runCatching { client.fetchUserPosts("   ") }.exceptionOrNull()
        assertTrue(blankUid is IllegalArgumentException)
    }

    @Test
    fun searchUsersCollectsNestedUsersAndResolveMatchesScreenNameExactly() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {
                        "card_type": "10",
                        "user": {
                          "id": 201,
                          "idstr": "uid-201",
                          "screen_name": "合成用户甲",
                          "profile_image_url": "http://tp.example/a.jpg",
                          "verified": true,
                          "verified_reason": "合成认证"
                        }
                      },
                      {
                        "card_type": "11",
                        "card_group": [
                          {
                            "card_type": "10",
                            "user": {"id": 202, "idstr": "uid-202", "screen_name": "RippoFan"}
                          },
                          {
                            "card_type": "10",
                            "user": {"id": 202, "idstr": "uid-202", "screen_name": "RippoFan"}
                          }
                        ]
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val users = client.searchUsers("  @合成用户甲  ")

        assertEquals(2, users.size)
        val first = users[0]
        assertEquals("uid-201", first.id)
        assertEquals("合成用户甲", first.screenName)
        assertEquals("https://tp.example/a.jpg", first.avatarUrl)
        assertTrue(first.verified)
        assertEquals("合成认证", first.verifiedReason)
        assertEquals("uid-202", users[1].id)
        assertEquals("RippoFan", users[1].screenName)
        val searchRequest = server.takeRequest()
        assertEquals("GET", searchRequest.method)
        assertEquals("/api/container/getIndex", searchRequest.requestUrl?.encodedPath)
        assertEquals("100103type=3&q=合成用户甲", searchRequest.requestUrl?.queryParameter("containerid"))
        assertEquals("searchall", searchRequest.requestUrl?.queryParameter("page_type"))

        // resolveUserUidByScreenName strips "@"/whitespace and matches case-insensitively, exactly.
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {"user": {"id": 301, "idstr": "uid-301", "screen_name": "RippoFan"}},
                      {"user": {"id": 201, "idstr": "uid-201", "screen_name": "合成用户甲"}}
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        assertEquals("uid-301", client.resolveUserUidByScreenName("  @rippofan  "))
        val resolveRequest = server.takeRequest()
        assertEquals("100103type=3&q=rippofan", resolveRequest.requestUrl?.queryParameter("containerid"))
        assertEquals("searchall", resolveRequest.requestUrl?.queryParameter("page_type"))

        // A non-exact query must not fall back to a prefix/partial match.
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {"user": {"id": 301, "idstr": "uid-301", "screen_name": "RippoFan"}},
                      {"user": {"id": 201, "idstr": "uid-201", "screen_name": "合成用户甲"}}
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        assertNull(client.resolveUserUidByScreenName("合成用户"))
        val missRequest = server.takeRequest()
        assertEquals("100103type=3&q=合成用户", missRequest.requestUrl?.queryParameter("containerid"))

        val requestCountBeforeBlank = server.requestCount
        assertNull(client.resolveUserUidByScreenName("  @  "))
        val blankQuery = runCatching { client.searchUsers("   ") }.exceptionOrNull()
        assertTrue(blankQuery is IllegalArgumentException)
        assertEquals(requestCountBeforeBlank, server.requestCount)
    }

    @Test
    fun fetchSuperTopicFeedUsesContainerQueryAndParsesCardsAndRawStatuses() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {
                        "card_type": "11",
                        "card_group": [
                          {
                            "mblog": {
                              "id": "p-201",
                              "idstr": "p-201",
                              "mid": "p-201",
                              "created_at": "2026-12-27",
                              "text_raw": "超话帖子甲",
                              "user": {"id": 71, "screen_name": "合成超话友甲"},
                              "attitudes_count": 4,
                              "comments_count": 1,
                              "reposts_count": 0
                            }
                          },
                          {
                            "mblog": {
                              "id": "p-202",
                              "idstr": "p-202",
                              "mid": "p-202",
                              "created_at": "2026-12-27",
                              "text_raw": "超话帖子乙",
                              "user": {"id": 71, "screen_name": "合成超话友甲"},
                              "attitudes_count": 9,
                              "comments_count": 2,
                              "reposts_count": 5
                            }
                          }
                        ]
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val posts = client.fetchSuperTopicFeed(containerId = "100808TOPIC", sinceId = "h-5")

        assertEquals(2, posts.size)
        assertEquals("p-201", posts[0].id)
        assertEquals("超话帖子甲", posts[0].text)
        assertEquals("合成超话友甲", posts[0].author.screenName)
        assertEquals(4, posts[0].likesCount)
        assertEquals("p-202", posts[1].id)
        assertEquals("超话帖子乙", posts[1].text)
        assertEquals(5, posts[1].repostsCount)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/container/getIndex", request.requestUrl?.encodedPath)
        assertEquals("100808TOPIC", request.requestUrl?.queryParameter("containerid"))
        assertEquals("h-5", request.requestUrl?.queryParameter("since_id"))
        assertNull(request.requestUrl?.queryParameter("type"))
        assertNull(request.requestUrl?.queryParameter("value"))

        // Raw status arrays (no mblog wrapper) are accepted as posts too.
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "statuses": [
                      {
                        "id": "p-203",
                        "idstr": "p-203",
                        "mid": "p-203",
                        "created_at": "2026-12-27",
                        "text_raw": "超话原帖",
                        "user": {"id": 72, "screen_name": "合成超话友乙"},
                        "attitudes_count": 6,
                        "comments_count": 0,
                        "reposts_count": 1
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val rawStatuses = client.fetchSuperTopicFeed("100808TOPIC")
        assertEquals(1, rawStatuses.size)
        assertEquals("p-203", rawStatuses.single().id)
        assertEquals("超话原帖", rawStatuses.single().text)
        assertEquals("合成超话友乙", rawStatuses.single().author.screenName)
        val secondRequest = server.takeRequest()
        assertEquals("100808TOPIC", secondRequest.requestUrl?.queryParameter("containerid"))
        assertNull(secondRequest.requestUrl?.queryParameter("since_id"))

        server.enqueue(jsonResponse("""{"ok":1,"data":{"cards":[]}}"""))
        assertTrue(client.fetchSuperTopicFeed("100808TOPIC").isEmpty())
        server.takeRequest()

        val blankError = runCatching { client.fetchSuperTopicFeed("   ") }.exceptionOrNull()
        assertTrue(blankError is IllegalArgumentException)
    }

    @Test
    fun fetchChatMessagesHandlesTopLevelDataAndSenderFallbacks() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "id": "m-1",
                      "content": "<p>自己发的</p>",
                      "createdAt": "2026-12-27 09:00",
                      "fromMe": true,
                      "sender": {"id": "uid-me", "screen_name": "合成自己"}
                    },
                    {
                      "id": "m-2",
                      "text": "对方发来",
                      "created_at": "2026-12-27 09:01",
                      "is_me": false,
                      "sender": {"id": "uid-41", "screen_name": "合成对象"}
                    },
                    {
                      "id": "m-3",
                      "text": "无 sender 消息",
                      "created_at": "2026-12-27 09:02",
                      "from_uid": "uid-me"
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val messages = client.fetchChatMessages(uid = "uid-41")

        assertEquals(3, messages.size)
        assertEquals("m-1", messages[0].id)
        assertEquals("自己发的", messages[0].text)
        assertTrue(messages[0].fromMe)
        assertEquals("uid-me", messages[0].sender?.id)
        assertEquals("合成自己", messages[0].sender?.screenName)
        assertEquals("2026-12-27 09:00", messages[0].createdAt)
        assertEquals("m-2", messages[1].id)
        assertEquals("对方发来", messages[1].text)
        assertFalse(messages[1].fromMe)
        assertEquals("uid-41", messages[1].sender?.id)
        assertEquals("2026-12-27 09:01", messages[1].createdAt)
        assertEquals("m-3", messages[2].id)
        assertEquals("无 sender 消息", messages[2].text)
        assertTrue(messages[2].fromMe)
        assertNull(messages[2].sender)
        assertEquals("2026-12-27 09:02", messages[2].createdAt)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/chat/list", request.requestUrl?.encodedPath)
        assertEquals("uid-41", request.requestUrl?.queryParameter("uid"))
        assertNull(request.requestUrl?.queryParameter("max_id"))
    }

    @Test
    fun newReadEndpointsKeepFailureClassification() = runTest {
        val callNames = listOf(
            "fetchUserPosts",
            "searchUsers",
            "resolveUserUidByScreenName",
            "fetchSuperTopicFeed"
        )
        val calls: List<suspend () -> Unit> = listOf(
            { client.fetchUserPosts("uid-77").let { } },
            { client.searchUsers("合成用户甲").let { } },
            { client.resolveUserUidByScreenName("合成用户甲").let { } },
            { client.fetchSuperTopicFeed("100808TOPIC").let { } }
        )
        for (index in calls.indices) {
            val name = callNames[index]
            val call = calls[index]
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/html; charset=utf-8")
                    .setBody("<html><body>合成风控页</body></html>")
            )
            val htmlError = expectApiFailure { call() }
            assertEquals("$name HTML kind", OnlineFailureKind.RISK_OR_CAPTCHA, htmlError.failureKind)
            assertEquals(200, htmlError.httpStatus)
            assertEquals(OnlineResponseShape.HTML, htmlError.responseShape)
            assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA.userMessage, htmlError.message)
            server.takeRequest()

            server.enqueue(jsonResponse("""{"ok":-100,"msg":"服务端提示不应泄入异常文案"}"""))
            val loginError = expectApiFailure { call() }
            assertEquals("$name ok=-100 kind", OnlineFailureKind.NEED_LOGIN, loginError.failureKind)
            assertEquals(200, loginError.httpStatus)
            assertEquals(-100, loginError.weiboOk)
            assertEquals(OnlineFailureKind.NEED_LOGIN.userMessage, loginError.message)
            assertFalse(loginError.message.contains("服务端提示"))
            server.takeRequest()
        }

        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setHeader("Content-Type", "text/plain")
                .setBody("server error")
        )
        val serverError = expectApiFailure { client.fetchUserPosts("uid-77") }
        assertEquals(OnlineFailureKind.SERVER, serverError.failureKind)
        assertEquals(500, serverError.httpStatus)
        assertTrue(serverError.message.contains("HTTP 500"))
        assertFalse(serverError.message.contains("server error"))
        server.takeRequest()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("{broken")
        )
        val parseError = expectApiFailure { client.fetchSuperTopicFeed("100808TOPIC") }
        assertEquals(OnlineFailureKind.PARSE_ERROR, parseError.failureKind)
        assertEquals(OnlineFailureKind.PARSE_ERROR.userMessage, parseError.message)
        server.takeRequest()

        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Content-Type", "text/plain")
                .setBody("slow down")
        )
        val rateLimited = expectApiFailure { client.resolveUserUidByScreenName("合成用户甲") }
        assertEquals(OnlineFailureKind.RATE_LIMITED, rateLimited.failureKind)
        assertEquals(429, rateLimited.httpStatus)
        assertTrue(rateLimited.message.contains("HTTP 429"))
        server.takeRequest()
    }

    // ---- follow list ----

    @Test
    fun fetchFollowList_followingUsesFollowersContainerAndPageParam() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {
                        "card_type": 11,
                        "card_group": [
                          {
                            "card_type": 10,
                            "desc1": "卡片简介甲",
                            "user": {
                              "id": 1001,
                              "screen_name": "合成关注甲",
                              "profile_image_url": "http://tvax1.sinaimg.cn/a.jpg",
                              "description": "<b>用户简介甲</b>",
                              "verified": true,
                              "verified_reason": "合成认证理由",
                              "followers_count": "1.2万",
                              "follow_count": 321
                            }
                          },
                          {
                            "card_type": 10,
                            "user": {
                              "id": 1001,
                              "screen_name": "合成关注甲"
                            }
                          }
                        ]
                      },
                      {
                        "card_type": 10,
                        "desc1": "顶层卡片简介乙",
                        "user": {
                          "idstr": "1002",
                          "screen_name": "合成关注乙",
                          "profile_image_url": "https://tvax2.sinaimg.cn/b.jpg",
                          "verified": false,
                          "followers_count": 45,
                          "follow_count": 12
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val page = client.fetchFollowList(uid = "uid-99", isFollowers = false, page = 2)

        assertEquals(2, page.users.size)
        assertTrue(page.hasMore)
        assertEquals(3, page.nextPage)
        val first = page.users[0]
        assertEquals("1001", first.id)
        assertEquals("合成关注甲", first.screenName)
        assertEquals("https://tvax1.sinaimg.cn/a.jpg", first.avatarUrl)
        assertTrue(first.verified)
        assertEquals("合成认证理由", first.verifiedReason)
        assertEquals("用户简介甲", page.userMeta["1001"]?.description)
        assertEquals(12000, page.userMeta["1001"]?.followersCount)
        assertEquals(321, page.userMeta["1001"]?.followingCount)

        val second = page.users[1]
        assertEquals("1002", second.id)
        assertEquals("合成关注乙", second.screenName)
        assertEquals("顶层卡片简介乙", page.userMeta["1002"]?.description)
        assertEquals(45, page.userMeta["1002"]?.followersCount)
        assertEquals(12, page.userMeta["1002"]?.followingCount)

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/api/container/getIndex", req.requestUrl?.encodedPath)
        assertEquals("231051_-_followers_-_uid-99", req.requestUrl?.queryParameter("containerid"))
        assertEquals("2", req.requestUrl?.queryParameter("page"))
        assertNull(req.requestUrl?.queryParameter("since_id"))
    }

    @Test
    fun fetchFollowList_followersUsesFansContainerAndSinceIdParam() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cardlistInfo": { "since_id": "3" },
                    "cards": [
                      {
                        "card_type": 11,
                        "card_group": [
                          {
                            "card_type": 10,
                            "user": {
                              "id": 2001,
                              "screen_name": "合成粉丝甲",
                              "profile_image_url": "http://tvax3.sinaimg.cn/c.jpg",
                              "followers_count": 88,
                              "follow_count": 9
                            }
                          }
                        ]
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val page = client.fetchFollowList(uid = "uid-99", isFollowers = true, page = 1)
        assertEquals(1, page.users.size)
        assertEquals("2001", page.users[0].id)
        assertEquals("https://tvax3.sinaimg.cn/c.jpg", page.users[0].avatarUrl)
        assertEquals(3, page.nextPage)
        assertTrue(page.hasMore)

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/api/container/getIndex", req.requestUrl?.encodedPath)
        assertEquals("231051_-_fans_-_uid-99", req.requestUrl?.queryParameter("containerid"))
        assertEquals("1", req.requestUrl?.queryParameter("since_id"))
        assertNull(req.requestUrl?.queryParameter("page"))

        // Last page with explicit empty/zero cursor stops pagination.
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cardlistInfo": { "since_id": "" },
                    "cards": [
                      { "user": { "id": 2002, "screen_name": "合成粉丝乙" } }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val last = client.fetchFollowList(uid = "uid-99", isFollowers = true, page = 3)
        assertEquals(1, last.users.size)
        assertFalse(last.hasMore)
        assertNull(last.nextPage)
        server.takeRequest()
    }

    @Test
    fun fetchFollowList_emptyAndErrorsPropagateFailureKind() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"data":{"cards":[]}}"""))
        val empty = client.fetchFollowList(uid = "uid-99", isFollowers = false, page = 1)
        assertTrue(empty.users.isEmpty())
        assertFalse(empty.hasMore)
        assertNull(empty.nextPage)
        server.takeRequest()

        server.enqueue(jsonResponse("""{"ok":-100,"msg":"服务端文案不应泄露"}"""))
        val loginError = expectApiFailure {
            client.fetchFollowList(uid = "uid-99", isFollowers = true, page = 1)
        }
        assertEquals(OnlineFailureKind.NEED_LOGIN, loginError.failureKind)
        assertEquals(OnlineFailureKind.NEED_LOGIN.userMessage, loginError.message)
        assertFalse(loginError.message.contains("服务端文案"))
        server.takeRequest()

        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setHeader("Content-Type", "text/plain")
                .setBody("boom")
        )
        val serverError = expectApiFailure {
            client.fetchFollowList(uid = "uid-99", isFollowers = false, page = 1)
        }
        assertEquals(OnlineFailureKind.SERVER, serverError.failureKind)
        assertFalse(serverError.message.contains("boom"))
        server.takeRequest()

        val blankUid = runCatching {
            client.fetchFollowList(uid = "  ", isFollowers = false, page = 1)
        }.exceptionOrNull()
        assertTrue(blankUid is IllegalArgumentException)
    }

    // ---- helpers ----

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(body)

    private fun formParams(request: RecordedRequest): Map<String, String> {
        val body = request.body.readUtf8()
        if (body.isBlank()) return emptyMap()
        return body.split("&").associate { pair ->
            val parts = pair.split("=", limit = 2)
            val key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8.name())
            val value = URLDecoder.decode(parts.getOrElse(1) { "" }, StandardCharsets.UTF_8.name())
            key to value
        }
    }

    private suspend fun expectApiFailure(block: suspend () -> Unit): WeiboApiException {
        try {
            block()
        } catch (e: WeiboApiException) {
            return e
        }
        throw AssertionError("Expected WeiboApiException")
    }

    private class InMemoryKeyValueStorage : KeyValueStorage {
        private val map = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
        override fun clear() {
            map.clear()
        }
    }

    private class PassthroughCipherEngine : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain
        override fun decrypt(cipher: ByteArray): ByteArray = cipher
    }
}
