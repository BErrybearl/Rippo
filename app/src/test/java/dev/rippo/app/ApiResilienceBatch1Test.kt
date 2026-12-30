package dev.rippo.app

import dev.rippo.app.data.api.FavoritesPage
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboApiClient
import dev.rippo.app.data.api.WeiboApiException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * R1-5 接口容错批次 1：收藏分页 rawSize/total_page、评论点赞终态早停、
 * 通知 `data: false` 容错，以及 OnlineFailureKind 认证/通用文案拆分。
 * 全部走本地 MockWebServer 或纯内存对象，不联网、不读写真实状态。
 */
class ApiResilienceBatch1Test {

    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String

    private val mobileSt = "synthetic-mobile-st"
    private val webXsrf = "synthetic-web-xsrf"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("").toString().trimEnd('/')
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(body)

    private fun actionApi(): WeiboActionApi = WeiboActionApi(
        httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
        mobileBaseUrl = baseUrl,
        webBaseUrl = baseUrl,
        xsrfProvider = { mobileSt },
        webXsrfProvider = { webXsrf }
    )

    private fun clientApi(): WeiboApiClient = WeiboApiClient(
        httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
        mobileBaseUrl = baseUrl,
        webBaseUrl = baseUrl
    )

    private suspend fun expectApiFailure(block: suspend () -> Unit): WeiboApiException {
        try {
            block()
        } catch (e: WeiboApiException) {
            return e
        }
        throw AssertionError("Expected WeiboApiException")
    }

    // ---- ④ OnlineFailureKind 认证 / 通用文案拆分 ----

    @Test
    fun offlineKindSplitsAuthAndGeneralMessagesWithCompatibleUserMessageAlias() {
        val offline = OnlineFailureKind.OFFLINE
        assertEquals("验证登录状态失败，请检查网络后重试。", offline.authUserMessage)
        assertEquals("网络连接失败，请检查网络后重试。", offline.generalUserMessage)
        assertFalse(offline.generalUserMessage.contains("登录"))
        // 兼容别名继续指向普通请求文案，既有时间线/收藏 UI 断言不变。
        assertEquals(offline.generalUserMessage, offline.userMessage)
        assertEquals(offline.authUserMessage, offline.messageFor(authPath = true))
        assertEquals(offline.generalUserMessage, offline.messageFor(authPath = false))

        val unknown = OnlineFailureKind.UNKNOWN
        assertEquals("登录状态验证未完成，请重试。", unknown.authUserMessage)
        assertNotEquals(unknown.authUserMessage, unknown.generalUserMessage)
        assertFalse(unknown.generalUserMessage.contains("登录"))
    }

    @Test
    fun sevenKindsKeepDistinctFixedGeneralMessages() {
        val kinds = OnlineFailureKind.entries
        assertEquals(7, kinds.size)
        assertEquals(7, kinds.map { it.generalUserMessage }.toSet().size)
        kinds.forEach { kind ->
            assertTrue(kind.authUserMessage.isNotBlank())
            assertTrue(kind.generalUserMessage.isNotBlank())
            assertEquals(kind.generalUserMessage, kind.userMessage)
            assertFalse(kind.generalUserMessage.contains("http"))
            assertFalse(kind.generalUserMessage.contains("ok="))
        }
        assertEquals("访问过于频繁，请稍等片刻再试。", OnlineFailureKind.RATE_LIMITED.generalUserMessage)
        assertEquals(OnlineFailureKind.OFFLINE, OnlineFailureKind.fromThrowable(java.io.IOException("x")))
        assertEquals(OnlineFailureKind.PARSE_ERROR, OnlineFailureKind.fromThrowable(
            kotlinx.serialization.SerializationException("bad")
        ))
    }

    @Test
    fun followingTimelineOfflineShowsGeneralMessageInsteadOfAuthWording() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        val error = expectApiFailure { clientApi().fetchFollowingTimeline() }

        assertEquals(OnlineFailureKind.OFFLINE, error.failureKind)
        assertEquals(OnlineFailureKind.OFFLINE.generalUserMessage, error.message)
        assertNotEquals(OnlineFailureKind.OFFLINE.authUserMessage, error.message)
        assertFalse(error.message.contains("验证登录状态失败"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun fetchSessionConfigOfflineKeepsAuthWording() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        val error = expectApiFailure { clientApi().fetchSessionConfig() }

        assertEquals(OnlineFailureKind.OFFLINE, error.failureKind)
        assertEquals(OnlineFailureKind.OFFLINE.authUserMessage, error.message)
        assertTrue(error.message.contains("验证登录状态失败"))
        assertEquals(1, server.requestCount)
    }

    // ---- ① 收藏合并 rawSize + total_page ----

    @Test
    fun favoritesFallbackUsesRawSizeSoFilteredEntriesStillCountAsLoaded() = runTest {
        // 桌面端带总数但空列表 -> 触发无 total 重试；重试页 5 条原始条目里 2 条已删除（解析时被过滤）。
        server.enqueue(jsonResponse("""{"ok":1,"data":{"total_number":5,"list":[]}}"""))
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {"idstr": "fav-1", "text_raw": "收藏一", "user": {"idstr": "u1", "screen_name": "甲"}},
                    {"status": null},
                    {"idstr": "fav-2", "text_raw": "收藏二", "user": {"idstr": "u2", "screen_name": "乙"}},
                    {"status": null},
                    {"idstr": "fav-3", "text_raw": "收藏三", "user": {"idstr": "u3", "screen_name": "丙"}}
                  ]
                }
                """.trimIndent()
            )
        )

        val page = actionApi().fetchFavoritesPage(page = 1, count = 20)

        assertEquals(5, page.totalCount)
        assertEquals(3, page.posts.size)
        // 过滤前原始条目为 5，等于总数 -> 已到末页，不再多发一页。
        assertEquals(5, page.rawSize)
        assertFalse(page.hasMore)

        val first = server.takeRequest()
        assertEquals("/ajax/favorites/all_fav", first.requestUrl?.encodedPath)
        assertEquals("true", first.requestUrl?.queryParameter("with_total"))
        val second = server.takeRequest()
        assertEquals("/ajax/favorites/all_fav", second.requestUrl?.encodedPath)
        assertEquals(null, second.requestUrl?.queryParameter("with_total"))
    }

    @Test
    fun favoritesFallbackPrefersTotalPageOverTotalCount() = runTest {
        // 第 2 页：桌面返回总数 60 但空列表；回退容器返回 2 条并声明 total_page=2。
        server.enqueue(jsonResponse("""{"ok":1,"data":{"total_number":60,"list":[]}}"""))
        server.enqueue(jsonResponse("""{"ok":1,"data":[]}"""))
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "total_number": 60,
                    "total_page": 2,
                    "cards": [
                      {"mblog": {"idstr": "fav-c1", "text_raw": "卡片一", "user": {"idstr": "u1", "screen_name": "甲"}}},
                      {"mblog": {"idstr": "fav-c2", "text_raw": "卡片二", "user": {"idstr": "u2", "screen_name": "乙"}}}
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val page = actionApi().fetchFavoritesPage(page = 2, count = 20)

        assertEquals(60, page.totalCount)
        assertEquals(2, page.totalPage)
        assertEquals(2, page.posts.size)
        assertEquals(2, page.rawSize)
        // total_page=2 表示已是末页；只按 totalCount 会误判还有更多。
        assertFalse(page.hasMore)
        assertEquals("/ajax/favorites/all_fav", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("/ajax/favorites/all_fav", server.takeRequest().requestUrl?.encodedPath)
        val containerReq = server.takeRequest()
        assertEquals("/api/container/getIndex", containerReq.requestUrl?.encodedPath)
        assertEquals("230259", containerReq.requestUrl?.queryParameter("containerid"))
    }

    @Test
    fun favoritesFallbackUsesDesktopTotalPageWhenFallbackOmitsIt() = runTest {
        server.enqueue(
            jsonResponse("""{"ok":1,"data":{"total_number":30,"total_page":1,"list":[]}}""")
        )
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {"idstr": "fav-only", "text_raw": "唯一一页", "user": {"idstr": "u1", "screen_name": "甲"}}
                  ]
                }
                """.trimIndent()
            )
        )

        val page = actionApi().fetchFavoritesPage(page = 1, count = 20)

        assertEquals(30, page.totalCount)
        assertEquals(1, page.totalPage)
        assertEquals(1, page.rawSize)
        // 回退页没带 total_page，继承桌面 total_page=1 -> 末页。
        assertFalse(page.hasMore)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun favoritesPageKeepsOldConstructorDefaults() {
        val posts = listOf(
            dev.rippo.app.domain.model.RippoPost(
                id = "p-1",
                author = dev.rippo.app.domain.model.RippoUser(id = "u-1", screenName = "甲"),
                text = "旧构造兼容",
                createdAt = "2026-12-30",
            )
        )
        val page = FavoritesPage(posts = posts, page = 1, totalCount = 9, hasMore = true)
        assertEquals(1, page.rawSize)
        assertEquals(null, page.totalPage)
        assertEquals(page.posts, page.copy(hasMore = false).posts)
    }

    // ---- ② setCommentLike 终态早停 ----

    @Test
    fun commentLikeStopsOnRateLimitedWithoutTouchingMobileChannel() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Content-Type", "text/plain")
                .setBody("slow down")
        )

        val error = expectApiFailure { actionApi().setCommentLike("c-1", liked = true) }

        assertEquals(OnlineFailureKind.RATE_LIMITED, error.failureKind)
        assertEquals(429, error.httpStatus)
        assertEquals(1, server.requestCount)
        val req = server.takeRequest()
        assertEquals("/ajax/statuses/setLike", req.requestUrl?.encodedPath)
        assertEquals("POST", req.method)
    }

    @Test
    fun commentLikeStopsOnRiskPageAndNeedLoginWithoutFallback() = runTest {
        // 风控/验证码页：桌面端 200 HTML -> RISK_OR_CAPTCHA 早停。
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .setBody("<html><body>合成安全验证页</body></html>")
        )
        val risk = expectApiFailure { actionApi().setCommentLike("c-2", liked = false) }
        assertEquals(OnlineFailureKind.RISK_OR_CAPTCHA, risk.failureKind)
        assertEquals(1, server.requestCount)
        assertEquals("/ajax/statuses/cancelLike", server.takeRequest().requestUrl?.encodedPath)

        // ok=-100 -> NEED_LOGIN 早停，保留原始桌面通道错误。
        val beforeLogin = server.requestCount
        server.enqueue(jsonResponse("""{"ok":-100,"msg":"服务端提示不应泄入异常文案"}"""))
        val login = expectApiFailure { actionApi().setCommentLike("c-3", liked = true) }
        assertEquals(OnlineFailureKind.NEED_LOGIN, login.failureKind)
        assertEquals(OnlineFailureKind.NEED_LOGIN.authUserMessage, login.message)
        assertFalse(login.message.contains("服务端提示"))
        assertEquals(beforeLogin + 1, server.requestCount)
        assertEquals("/ajax/statuses/setLike", server.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun commentLikeStillFallsBackOnServerErrorAndSucceedsOnMobile() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        server.enqueue(jsonResponse("""{"ok":1}"""))

        val liked = actionApi().setCommentLike("c-4", liked = true)

        assertTrue(liked)
        assertEquals(2, server.requestCount)
        assertEquals("/ajax/statuses/setLike", server.takeRequest().requestUrl?.encodedPath)
        val mobile = server.takeRequest()
        assertEquals("/api/attitudes/create", mobile.requestUrl?.encodedPath)
        val body = mobile.body.readUtf8()
        assertTrue(body.contains("id=c-4"))
        assertTrue(body.contains("type=comment"))
        assertTrue(body.contains("st=$mobileSt"))
    }

    // ---- ③ 通知 data: false 布尔容错 ----

    @Test
    fun notificationsWithBooleanFalseDataReturnEmptyListForEveryTab() = runTest {
        val cases = listOf(
            "mentions" to "/message/mentionsAt",
            "comment" to "/message/cmt",
            "like" to "/message/attitude",
            "msglist" to "/message/msglist",
        )
        val api = actionApi()
        for ((tab, path) in cases) {
            server.enqueue(jsonResponse("""{"ok":1,"data":false}"""))
            val items = api.fetchNotifications(tab)
            assertTrue("tab=$tab should be empty", items.isEmpty())
            assertEquals(path, server.takeRequest().requestUrl?.encodedPath)
        }
    }

    @Test
    fun notificationsTolerateOtherScalarDataAndStillParseRealLists() = runTest {
        val api = actionApi()
        server.enqueue(jsonResponse("""{"ok":1,"data":0}"""))
        assertTrue(api.fetchNotifications("mentions").isEmpty())
        server.takeRequest()

        server.enqueue(jsonResponse("""{"ok":1,"data":null}"""))
        assertTrue(api.fetchNotifications("comment").isEmpty())
        server.takeRequest()

        // 对照：正常对象列表仍可解析，避免把容错写成“一律空列表”。
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {
                        "id": "n-1",
                        "user": {"id": "u-1", "screen_name": "通知人"},
                        "mblog": {"id": "p-1", "text_raw": "被提及的帖子"},
                        "text": "<b>@合成用户</b> 来看",
                        "created_at": "2026-12-30",
                        "unread": true
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val list = api.fetchNotifications("mentions")
        assertEquals(1, list.size)
        assertEquals("n-1", list.single().id)
        assertEquals("p-1", list.single().postId)
        assertTrue(list.single().unread)
    }
}
