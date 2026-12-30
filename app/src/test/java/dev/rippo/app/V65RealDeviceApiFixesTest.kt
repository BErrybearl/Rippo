package dev.rippo.app

import dev.rippo.app.data.api.CookieHeaderInterceptor
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboApiException
import dev.rippo.app.data.local.CipherEngine
import dev.rippo.app.data.local.CookieEntry
import dev.rippo.app.data.local.KeyValueStorage
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.media.WeiboMediaHeaders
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
import org.junit.Test

/**
 * V6.5 real-device API & media regression tests:
 * - Bug #1: Favorites returning totalCount=136 with empty posts (desktop status/favs keys,
 *   PHP numeric-keyed object, deleted `status: null`, retry without `with_total`, mobile `230259`).
 * - Bug #2: Group chat detection (`mod_type`, `scheme`/`gid=`, `粉丝群：` prefix, 13-20 digit id),
 *   `api.weibo.com` cookie lending, mobile `groupchat/list` fallback, and smart 1:1->group retry.
 * - Bug #3: Official customer service avatars (`sinaimg.com` / `sina.com.cn` CDN roots, `"null"` /
 *   `default_avatar` skipping, escaped `\/` slashes, legacy avatar field names).
 * - Bug #4: Followers short page returning 6/11 (empty page 2 falling back to mobile `231051_-_fans_-_`,
 *   boolean `next_cursor: true`).
 */
class V65RealDeviceApiFixesTest {

    private lateinit var server: MockWebServer
    private lateinit var api: WeiboActionApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("").toString().trimEnd('/')
        api = WeiboActionApi(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl,
            apiBaseUrl = baseUrl,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---- Bug #1: Favorites totalCount=136, empty posts ----

    @Test
    fun fetchFavoritesPage_parsesSingularStatusArrayAndNumericKeyedObjectAndSkipsDeletedNullStatus() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "total_number": 136,
                    "status": [
                      {
                        "id": 5000000000000001,
                        "mid": "5000000000000001",
                        "text_raw": "收藏一",
                        "user": { "id": 1001, "screen_name": "博主一" }
                      },
                      {
                        "status": null,
                        "favorited_time": "2026-12-20 12:00:00"
                      },
                      {
                        "status": {
                          "id": 5000000000000002,
                          "text_raw": "收藏二",
                          "user": { "id": 1002, "screen_name": "博主二" }
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val page1 = api.fetchFavoritesPage(page = 1, count = 20)
        assertEquals(136, page1.totalCount)
        assertTrue(page1.hasMore)
        assertEquals(listOf("5000000000000001", "5000000000000002"), page1.posts.map { it.id })
        server.takeRequest()

        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "total_number": 136,
                    "list": {
                      "0": { "id": 5000000000000010, "text_raw": "对象列表零", "user": { "id": 2001, "screen_name": "甲" } },
                      "1": { "id": 5000000000000011, "text_raw": "对象列表一", "user": { "id": 2002, "screen_name": "乙" } }
                    }
                  }
                }
                """.trimIndent()
            )
        )
        val page2 = api.fetchFavoritesPage(page = 2, count = 20)
        assertEquals(136, page2.totalCount)
        assertEquals(listOf("5000000000000010", "5000000000000011"), page2.posts.map { it.id })
    }

    @Test
    fun fetchFavoritesPage_whenDesktopReturnsTotal136WithEmptyPosts_retriesWithoutTotalThenMobile230259() = runTest {
        // 1. Desktop with_total=true returns 136 count but empty list
        server.enqueue(jsonResponse("""{"ok":1,"data":{"total_number":136,"list":[]}}"""))
        // 2. Retry desktop without with_total also returns empty
        server.enqueue(jsonResponse("""{"ok":1,"data":[]}"""))
        // 3. Mobile H5 container 230259 returns real favorited cards (numeric id only, no idstr/mid)
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {
                        "mblog": {
                          "id": 6000000000000001,
                          "text_raw": "来自230259容器的收藏",
                          "user": { "id": 3001, "screen_name": "收藏博主" }
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val page = api.fetchFavoritesPage(page = 1, count = 20)
        assertEquals(136, page.totalCount)
        assertTrue(page.hasMore)
        assertEquals(listOf("6000000000000001"), page.posts.map { it.id })
        assertEquals("来自230259容器的收藏", page.posts[0].text)

        val req1 = server.takeRequest()
        assertEquals("/ajax/favorites/all_fav", req1.requestUrl?.encodedPath)
        assertEquals("true", req1.requestUrl?.queryParameter("with_total"))

        val req2 = server.takeRequest()
        assertEquals("/ajax/favorites/all_fav", req2.requestUrl?.encodedPath)
        assertEquals(null, req2.requestUrl?.queryParameter("with_total"))

        val req3 = server.takeRequest()
        assertEquals("/api/container/getIndex", req3.requestUrl?.encodedPath)
        assertEquals("230259", req3.requestUrl?.queryParameter("containerid"))
        assertEquals("1", req3.requestUrl?.queryParameter("page"))
    }

    @Test
    fun fetchFavoritesPage_whenDesktopReturnsTotal136WithEmptyPosts_succeedsOnNoTotalRetry() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"total_number":136,"data":[]}"""))
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "id": 7000000000000001,
                      "text_raw": "去掉with_total后返回的收藏",
                      "user": { "id": 4001, "screen_name": "作者" }
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val page = api.fetchFavoritesPage(page = 1, count = 20)
        assertEquals(136, page.totalCount)
        assertTrue(page.hasMore)
        assertEquals(listOf("7000000000000001"), page.posts.map { it.id })
        assertEquals(2, server.requestCount)
    }

    // ---- Bug #2: Group chat detection, cookie lending & fallback ----

    @Test
    fun msglistDetectsFanGroupsViaModTypeSchemeAndPreviewPrefix() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "id": "1904178193",
                      "user": { "id": "1904178193", "screen_name": "普通客服" },
                      "last_message": { "text": "您好，请问有什么可以帮您" }
                    },
                    {
                      "id": "999888777",
                      "user": { "id": "999888777", "screen_name": "示例粉丝群" },
                      "text": "粉丝群：恭喜 Twok550 首位升级至LV5 活跃"
                    },
                    {
                      "id": "888777666",
                      "user": { "id": "888777666", "screen_name": "某博主粉丝群" },
                      "scheme": "https://m.weibo.cn/message/groupchat?gid=4859123456789012345",
                      "last_message": { "text": "大家晚上好" }
                    },
                    {
                      "id": "45000000000012",
                      "user": { "id": "1234567890", "screen_name": "14位ID群主建的群" },
                      "last_message": { "text": "欢迎进群" }
                    },
                    {
                      "id": "777666555",
                      "mod_type": "mod/groupchat",
                      "user": { "id": "777666555", "screen_name": "mod_type群" },
                      "last_message": { "text": "hi" }
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val chats = api.fetchChatList()
        assertEquals(5, chats.size)

        assertFalse(chats[0].isGroup)

        assertTrue(chats[1].isGroup)
        assertEquals("示例粉丝群", chats[1].user.screenName)

        assertTrue(chats[2].isGroup)
        assertEquals("4859123456789012345", chats[2].id)

        assertTrue(chats[3].isGroup)
        assertEquals("45000000000012", chats[3].id)

        assertTrue(chats[4].isGroup)
    }

    @Test
    fun secureCookieStoreLendsSubFromWeiboCnAndWeiboComToApiWeiboCom() {
        val store = SecureCookieStore(storage = InMemoryKvStorage(), cipher = IdentityCipher())
        store.saveEntries(
            uid = "1001",
            entries = listOf(
                CookieEntry(name = "SUB", value = "cn_sub_val", domain = ".weibo.cn", path = "/"),
                CookieEntry(name = "XSRF-TOKEN", value = "cn_xsrf_val", domain = ".weibo.cn", path = "/"),
            ),
        )
        val headerFromCn = store.getCookieHeaderFor(
            host = "api.weibo.com",
            path = "/webim/groupchat/query_messages.json",
            secure = true,
        )
        assertNotNull(headerFromCn)
        assertTrue(headerFromCn!!.contains("SUB=cn_sub_val"))
        assertFalse(headerFromCn.contains("XSRF-TOKEN"))

        // Host-only weibo.com bucket also lends SUB to api.weibo.com
        val storeHostOnly = SecureCookieStore(storage = InMemoryKvStorage(), cipher = IdentityCipher())
        storeHostOnly.saveEntries(
            uid = "1002",
            entries = listOf(
                CookieEntry(name = "SUB", value = "com_sub_val", domain = "weibo.com", path = "/"),
            ),
        )
        val headerFromHostOnly = storeHostOnly.getCookieHeaderFor(
            host = "api.weibo.com",
            path = "/webim/groupchat/query_messages.json",
            secure = true,
        )
        assertNotNull(headerFromHostOnly)
        assertTrue(headerFromHostOnly!!.contains("SUB=com_sub_val"))
        assertTrue(CookieHeaderInterceptor.isAllowedWeiboHost("api.weibo.com"))
    }

    @Test
    fun fetchChatMessages_groupFallsBackToMobileGroupchatList_andLongIdDmFallsBackToGroup() = runTest {
        // 1. isGroup=true: webim fails -> mobile /api/groupchat/list succeeds
        server.enqueue(jsonResponse("""{"ok":0}"""))
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "list": [
                      {
                        "id": "m1",
                        "text": "移动端群消息",
                        "time": 1735350000,
                        "from_uid": "u99",
                        "from_user": { "id": "u99", "screen_name": "群友A" }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val groupMsgs = api.fetchChatMessages(
            uid = "4859123456789012345",
            isGroup = true,
            myUid = "u_me",
        )
        assertEquals(1, groupMsgs.size)
        assertEquals("移动端群消息", groupMsgs[0].text)
        assertEquals("群友A", groupMsgs[0].senderName)

        val webimReq = server.takeRequest()
        assertEquals("/webim/groupchat/query_messages.json", webimReq.requestUrl?.encodedPath)
        assertEquals("https://api.weibo.com/chat/", webimReq.getHeader("Referer"))
        assertEquals("https://api.weibo.com", webimReq.getHeader("Origin"))
        assertEquals("XMLHttpRequest", webimReq.getHeader("X-Requested-With"))

        val mobileGroupReq = server.takeRequest()
        assertEquals("/api/groupchat/list", mobileGroupReq.requestUrl?.encodedPath)
        assertEquals("4859123456789012345", mobileGroupReq.requestUrl?.queryParameter("gid"))

        // 2. isGroup=false with 19-digit group id: 1:1 /api/chat/list returns ok=0 -> retries webim group chat
        server.enqueue(jsonResponse("""{"ok":0}"""))
        server.enqueue(
            jsonResponse(
                """
                {
                  "messages": [
                    {
                      "id": "gm99",
                      "content": "自动识别群消息",
                      "time": 1735350010,
                      "from_uid": "u77",
                      "from_user": { "id": "u77", "screen_name": "群友B" }
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        val smartFallback = api.fetchChatMessages(uid = "4859123456789012345", isGroup = false)
        assertEquals(1, smartFallback.size)
        assertEquals("自动识别群消息", smartFallback[0].text)
        assertEquals("/api/chat/list", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("/webim/groupchat/query_messages.json", server.takeRequest().requestUrl?.encodedPath)

        // 3. Direct fetchGroupChatMessages still throws mapped WeiboApiException on ok=0 with error_code
        server.enqueue(jsonResponse("""{"ok":0,"error_code":21327}"""))
        val err = runCatching { api.fetchGroupChatMessages("4859123456789012345") }.exceptionOrNull()
        assertTrue(err is WeiboApiException)
        assertEquals(OnlineFailureKind.NEED_LOGIN, (err as WeiboApiException).failureKind)
    }

    // ---- Bug #3: Customer service avatars ----

    @Test
    fun mediaHeadersAndAvatarExtractionHandleLegacyHostsEscapedSlashesAndPlaceholders() = runTest {
        assertTrue(WeiboMediaHeaders.isWeiboCdnHost("tvax1.sinaimg.com"))
        assertTrue(WeiboMediaHeaders.isWeiboCdnHost("image2.sina.com.cn"))
        assertEquals(
            "https://tvax1.sinaimg.com/crop.0.0.100.100.180/abc.jpg",
            WeiboMediaHeaders.upgradeToHttps("http://tvax1.sinaimg.com/crop.0.0.100.100.180/abc.jpg"),
        )
        assertEquals(
            "https://image2.sina.com.cn/dy/kefu.png",
            WeiboMediaHeaders.upgradeToHttps("//image2.sina.com.cn/dy/kefu.png"),
        )
        assertEquals("https://weibo.com/", WeiboMediaHeaders.headersFor("https://image2.sina.com.cn/dy/kefu.png")["Referer"])
        assertFalse(WeiboMediaHeaders.isWeiboCdnHost("weibo.com"))

        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "id": "1904178193",
                      "user": {
                        "id": "1904178193",
                        "screen_name": "微博客服",
                        "profile_image_url": "null",
                        "avatar_hd": "https:\/\/tvax1.sinaimg.com\/kefu.jpg"
                      },
                      "last_message": { "text": "您好" }
                    },
                    {
                      "id": "2222222222",
                      "user": {
                        "id": "2222222222",
                        "screen_name": "滴滴出行客服",
                        "profile_image_url": "https://tvax1.sinaimg.cn/default_avatar_male_180.gif",
                        "avatar_large": "http://image2.sina.com.cn/didi_kefu.png"
                      },
                      "last_message": { "text": "人工" }
                    },
                    {
                      "id": "3333333333",
                      "user": {
                        "id": "3333333333",
                        "screen_name": "无真实头像客服",
                        "profile_image_url": "http://tvax1.sinaimg.cn/default_avatar_female_50.gif"
                      },
                      "last_message": { "text": "hi" }
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val chats = api.fetchChatList()
        assertEquals("https://tvax1.sinaimg.com/kefu.jpg", chats[0].user.avatarUrl)
        assertEquals("https://image2.sina.com.cn/didi_kefu.png", chats[1].user.avatarUrl)
        assertEquals("https://tvax1.sinaimg.cn/default_avatar_female_50.gif", chats[2].user.avatarUrl)
    }

    // ---- Bug #4: Followers pagination 6 / 11 ----

    @Test
    fun fetchFollowList_desktopEmptyPage2FallsBackToMobileAndHandlesBooleanNextCursor() = runTest {
        // Page 1 desktop returns boolean next_cursor=true with 6 < 11 users
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "total_number": 11,
                  "next_cursor": true,
                  "users": [
                    { "id": 1, "screen_name": "f1" },
                    { "id": 2, "screen_name": "f2" }
                  ]
                }
                """.trimIndent()
            )
        )
        val page1 = api.fetchFollowList(uid = "uid-11", isFollowers = true, page = 1, preferDesktop = true)
        assertTrue(page1.usedDesktop)
        assertTrue(page1.hasMore)
        assertEquals(2, page1.nextPage)
        server.takeRequest()

        // Page 2 desktop returns empty list -> falls back to mobile page 1 preserving totalCount=11
        server.enqueue(jsonResponse("""{"ok":1,"total_number":11,"next_cursor":0,"users":[]}"""))
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cardlistInfo": { "since_id": "0" },
                    "cards": [
                      { "card_type": 10, "user": { "id": 1, "screen_name": "f1" } },
                      { "card_type": 10, "user": { "id": 3, "screen_name": "f3" } }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val page2 = api.fetchFollowList(uid = "uid-11", isFollowers = true, page = 2, preferDesktop = true)
        assertFalse(page2.usedDesktop)
        assertEquals(11, page2.totalCount)
        assertEquals(listOf("1", "3"), page2.users.map { it.id })

        val reqDesktop = server.takeRequest()
        assertEquals("/ajax/friendships/friends", reqDesktop.requestUrl?.encodedPath)
        assertEquals("2", reqDesktop.requestUrl?.queryParameter("page"))
        val reqMobile = server.takeRequest()
        assertEquals("/api/container/getIndex", reqMobile.requestUrl?.encodedPath)
        assertEquals("231051_-_fans_-_uid-11", reqMobile.requestUrl?.queryParameter("containerid"))
        assertEquals("1", reqMobile.requestUrl?.queryParameter("since_id"))
    }

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(body)

    private class InMemoryKvStorage : KeyValueStorage {
        private val map = HashMap<String, String>()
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

    private class IdentityCipher : CipherEngine {
        override fun encrypt(plain: ByteArray): ByteArray = plain.copyOf()
        override fun decrypt(cipher: ByteArray): ByteArray = cipher.copyOf()
    }
}
