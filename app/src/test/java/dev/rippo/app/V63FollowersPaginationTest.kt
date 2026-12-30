package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.FollowListPage
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboApiException
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.profile.FollowListCallbacks
import dev.rippo.app.ui.profile.FollowListScreen
import dev.rippo.app.ui.viewmodel.FollowListDataSource
import dev.rippo.app.ui.viewmodel.FollowListUiState
import dev.rippo.app.ui.viewmodel.FollowListViewModel
import dev.rippo.app.ui.viewmodel.WeiboFollowListDataSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.3 Item #2「关注我的人加载不全」回归测试：
 * - Desktop `weibo.com/ajax/friendships/friends?relate=fans` 参数、header、`total_number` /
 *   `display_total_number` / `next_cursor` 与短页续翻（<20 人不提前截断）
 * - Desktop 失败或首屏空数据回退移动端 `m.weibo.cn/api/container/getIndex?containerid=231051_-_fans_-_`
 * - Mobile 多 `card_type == 11` 分组与嵌套 `card_group` 递归提取 + `uid` 去重 + 64 位 `since_id` 游标续翻
 * - `FollowListViewModel` 通过 [WeiboFollowListDataSource] 端到端翻页、来源锁定与防环
 * - `FollowListScreen` 计数头、手动「加载更多」按钮、加载中/错重试/结束态与触底自动翻页
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V63FollowersPaginationTest {

    @get:Rule
    val composeRule = createComposeRule()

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
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---- Desktop API & fallback ----

    @Test
    fun fetchFollowList_desktopFollowers_parsesMultiPageShortPagesAndHeaders() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "total_number": 5,
                  "display_total_number": 5,
                  "next_cursor": 2,
                  "users": [
                    {
                      "id": 101,
                      "screen_name": "粉丝甲",
                      "profile_image_url": "http://tvax1.sinaimg.cn/101.jpg",
                      "description": "<b>简介甲</b>",
                      "followers_count": 20,
                      "friends_count": 10
                    },
                    {
                      "idstr": "102",
                      "screen_name": "粉丝乙",
                      "verified": true,
                      "followers_count": 30,
                      "friends_count": 15
                    },
                    {
                      "id": 101,
                      "screen_name": "粉丝甲重复"
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "total_number": 5,
                  "next_cursor": 0,
                  "users": [
                    { "idstr": "102", "screen_name": "粉丝乙重复" },
                    { "idstr": "103", "screen_name": "粉丝丙" },
                    { "idstr": "104", "screen_name": "粉丝丁" },
                    { "idstr": "105", "screen_name": "粉丝戊" }
                  ]
                }
                """.trimIndent()
            )
        )

        val page1 = api.fetchFollowList(
            uid = "uid-77",
            isFollowers = true,
            page = 1,
            preferDesktop = true,
        )
        assertTrue(page1.usedDesktop)
        assertEquals(listOf("101", "102"), page1.users.map { it.id })
        assertEquals("https://tvax1.sinaimg.cn/101.jpg", page1.users[0].avatarUrl)
        assertEquals("简介甲", page1.userMeta["101"]?.description)
        assertEquals(20, page1.userMeta["101"]?.followersCount)
        assertEquals(10, page1.userMeta["101"]?.followingCount)
        assertEquals(5, page1.totalCount)
        assertTrue(page1.hasMore)
        assertEquals(2, page1.nextPage)

        val req1 = server.takeRequest()
        assertEquals("GET", req1.method)
        assertEquals("/ajax/friendships/friends", req1.requestUrl?.encodedPath)
        assertEquals("fans", req1.requestUrl?.queryParameter("relate"))
        assertEquals("1", req1.requestUrl?.queryParameter("page"))
        assertEquals("uid-77", req1.requestUrl?.queryParameter("uid"))
        assertEquals("all", req1.requestUrl?.queryParameter("type"))
        assertEquals("0", req1.requestUrl?.queryParameter("newFollowerCount"))
        assertEquals("https://weibo.com/u/page/follow/uid-77?relate=fans", req1.getHeader("Referer"))
        assertEquals("XMLHttpRequest", req1.getHeader("X-Requested-With"))

        val page2 = api.fetchFollowList(
            uid = "uid-77",
            isFollowers = true,
            page = 2,
            preferDesktop = true,
        )
        assertTrue(page2.usedDesktop)
        assertEquals(listOf("102", "103", "104", "105"), page2.users.map { it.id })
        assertEquals(5, page2.totalCount)
        assertFalse(page2.hasMore)
        assertNull(page2.nextPage)

        val req2 = server.takeRequest()
        assertEquals("2", req2.requestUrl?.queryParameter("page"))
    }

    @Test
    fun fetchFollowList_desktopShortPageWithZeroNextCursorContinuesWhenTotalUnmet() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "total_number": 35,
                  "next_cursor": 0,
                  "users": [
                    { "id": 1, "screen_name": "u1" },
                    { "id": 2, "screen_name": "u2" },
                    { "id": 3, "screen_name": "u3" }
                  ]
                }
                """.trimIndent()
            )
        )

        val page = api.fetchFollowList(
            uid = "uid-88",
            isFollowers = true,
            page = 1,
            preferDesktop = true,
        )
        assertTrue(page.usedDesktop)
        assertEquals(3, page.users.size)
        assertEquals(35, page.totalCount)
        assertTrue(page.hasMore)
        assertEquals(2, page.nextPage)
    }

    @Test
    fun fetchFollowList_desktopFollowingUsesPageAndUidWithoutRelateFans() = runTest {
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "display_total_number": 292,
                    "next_cursor": 20,
                    "users": [
                      { "idstr": "201", "screen_name": "关注甲" }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val page = api.fetchFollowList(
            uid = "uid-99",
            isFollowers = false,
            page = 1,
            preferDesktop = true,
        )
        assertTrue(page.usedDesktop)
        assertEquals(listOf("201"), page.users.map { it.id })
        assertEquals(292, page.totalCount)
        assertTrue(page.hasMore)
        assertEquals(2, page.nextPage)

        val req = server.takeRequest()
        assertEquals("/ajax/friendships/friends", req.requestUrl?.encodedPath)
        assertNull(req.requestUrl?.queryParameter("relate"))
        assertEquals("1", req.requestUrl?.queryParameter("page"))
        assertEquals("uid-99", req.requestUrl?.queryParameter("uid"))
        assertEquals("https://weibo.com/u/page/follow/uid-99", req.getHeader("Referer"))
    }

    @Test
    fun fetchFollowList_fallsBackToMobileNestedCardGroups_onDesktopFailureOrEmpty() = runTest {
        // Desktop fails with 500 -> falls back to mobile.
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cardlistInfo": {
                      "since_id": "9007199254740993",
                      "total": 4
                    },
                    "cards": [
                      {
                        "card_type": 11,
                        "title": "最近关注",
                        "card_group": [
                          { "card_type": 10, "user": { "id": 301, "screen_name": "最近粉丝" } }
                        ]
                      },
                      {
                        "card_type": 11,
                        "title": "全部粉丝",
                        "card_group": [
                          {
                            "card_type": 11,
                            "card_group": [
                              { "card_type": 10, "user": { "id": 301, "screen_name": "重复粉丝" } },
                              { "card_type": 10, "user": { "id": 302, "screen_name": "嵌套粉丝甲" } },
                              { "card_type": 10, "user": { "id": 303, "screen_name": "嵌套粉丝乙" } }
                            ]
                          }
                        ]
                      },
                      {
                        "card_type": 10,
                        "user": { "id": 304, "screen_name": "顶层粉丝" }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val page = api.fetchFollowList(
            uid = "uid-100",
            isFollowers = true,
            page = 1,
            preferDesktop = true,
        )
        assertFalse(page.usedDesktop)
        assertEquals(listOf("301", "302", "303", "304"), page.users.map { it.id })
        assertEquals(4, page.totalCount)
        assertEquals("9007199254740993", page.nextCursor)
        assertEquals(2, page.nextPage)
        assertTrue(page.hasMore)

        assertEquals("/ajax/friendships/friends", server.takeRequest().requestUrl?.encodedPath)
        val mobileReq = server.takeRequest()
        assertEquals("/api/container/getIndex", mobileReq.requestUrl?.encodedPath)
        assertEquals("231051_-_fans_-_uid-100", mobileReq.requestUrl?.queryParameter("containerid"))
        assertEquals("1", mobileReq.requestUrl?.queryParameter("since_id"))

        // Desktop returns empty without total_number=0 -> falls back to mobile.
        server.enqueue(jsonResponse("""{"ok":1,"users":[]}"""))
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cardlistInfo": { "since_id": "0" },
                    "cards": [
                      { "card_type": 10, "user": { "id": 401, "screen_name": "回退粉丝" } }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        val emptyFallback = api.fetchFollowList(
            uid = "uid-100",
            isFollowers = true,
            page = 1,
            preferDesktop = true,
        )
        assertEquals(listOf("401"), emptyFallback.users.map { it.id })
        assertFalse(emptyFallback.usedDesktop)
        assertFalse(emptyFallback.hasMore)
        server.takeRequest()
        server.takeRequest()
    }

    @Test
    fun fetchFollowList_doesNotFallbackWhenDesktopTotalZero_andRethrowsOriginalErrorWhenBothFail() = runTest {
        server.enqueue(jsonResponse("""{"ok":1,"total_number":0,"next_cursor":0,"users":[]}"""))
        val zeroPage = api.fetchFollowList(
            uid = "uid-zero",
            isFollowers = true,
            page = 1,
            preferDesktop = true,
        )
        assertTrue(zeroPage.users.isEmpty())
        assertEquals(0, zeroPage.totalCount)
        assertFalse(zeroPage.hasMore)
        assertEquals(1, server.requestCount)
        server.takeRequest()

        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"ok":0}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"ok":0}"""))
        val err = try {
            api.fetchFollowList(
                uid = "uid-fail",
                isFollowers = true,
                page = 1,
                preferDesktop = true,
            )
            null
        } catch (e: WeiboApiException) {
            e
        }
        assertNotNull(err)
        assertEquals(503, err!!.httpStatus)
        assertEquals(3, server.requestCount)
    }

    // ---- ViewModel end-to-end pagination & source locking ----

    @Test
    fun viewModel_fallsBackToMobileAndCarriesOpaqueCursorWithoutRehittingDesktop() = kotlinx.coroutines.runBlocking {
        // Page 1 desktop fails -> mobile returns opaque 64-bit since_id cursor.
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cardlistInfo": { "since_id": "9007199254740993", "total": 3 },
                    "cards": [
                      {
                        "card_type": 11,
                        "card_group": [
                          { "card_type": 10, "user": { "id": 501, "screen_name": "粉丝一" } },
                          { "card_type": 10, "user": { "id": 502, "screen_name": "粉丝二" } }
                        ]
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )
        // Page 2 goes directly to mobile with since_id=9007199254740993.
        server.enqueue(
            jsonResponse(
                """
                {
                  "ok": 1,
                  "data": {
                    "cardlistInfo": { "since_id": "0", "total": 3 },
                    "cards": [
                      {
                        "card_type": 11,
                        "card_group": [
                          { "card_type": 10, "user": { "id": 502, "screen_name": "粉丝二重复" } },
                          { "card_type": 10, "user": { "id": 503, "screen_name": "粉丝三" } }
                        ]
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val vm = FollowListViewModel(
            uid = "uid-500",
            isFollowers = true,
            dataSource = WeiboFollowListDataSource(api),
            coroutineScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO),
            expectedTotalCount = 11,
        )
        runBlockingWait { vm.state.value.hasLoaded && !vm.state.value.isLoading }

        assertEquals(listOf("501", "502"), vm.state.value.users.map { it.id })
        assertEquals(3, vm.state.value.totalCount)
        assertTrue(vm.state.value.hasMore)

        vm.loadMore()
        runBlockingWait { !vm.state.value.isLoadingMore && vm.state.value.users.size >= 3 }

        assertEquals(listOf("501", "502", "503"), vm.state.value.users.map { it.id })
        assertFalse(vm.state.value.hasMore)
        assertEquals(3, server.requestCount)
        assertEquals("/ajax/friendships/friends", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("/api/container/getIndex", server.takeRequest().requestUrl?.encodedPath)
        val req3 = server.takeRequest()
        assertEquals("/api/container/getIndex", req3.requestUrl?.encodedPath)
        assertEquals("9007199254740993", req3.requestUrl?.queryParameter("since_id"))
    }

    @Test
    fun viewModel_usesExpectedTotalFallbackAndStopsOnStuckOpaqueCursor() = runTest {
        val fakeSource = object : FollowListDataSource {
            private var call = 0
            override suspend fun fetchFollowList(
                uid: String,
                isFollowers: Boolean,
                page: Int,
            ): FollowListPage = error("not used")

            override suspend fun fetchFollowListPage(
                uid: String,
                isFollowers: Boolean,
                page: Int,
                cursor: String?,
                preferDesktop: Boolean,
            ): FollowListPage {
                call++
                return when (call) {
                    1 -> FollowListPage(
                        users = listOf(RippoUser(id = "1", screenName = "甲")),
                        nextPage = 2,
                        hasMore = true,
                        totalCount = null,
                        nextCursor = "cursor-A",
                        usedDesktop = false,
                    )
                    else -> FollowListPage(
                        users = listOf(RippoUser(id = "2", screenName = "乙")),
                        nextPage = 3,
                        hasMore = true,
                        totalCount = null,
                        nextCursor = "cursor-A",
                        usedDesktop = false,
                    )
                }
            }
        }

        val vm = FollowListViewModel(
            uid = "u-1",
            isFollowers = true,
            dataSource = fakeSource,
            coroutineScope = this,
            expectedTotalCount = 11,
        )
        advanceUntilIdle()
        assertEquals(11, vm.state.value.totalCount)
        assertTrue(vm.state.value.hasMore)

        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("1", "2"), vm.state.value.users.map { it.id })
        assertFalse(vm.state.value.hasMore)
    }

    // ---- UI header, footer & auto-pagination ----

    @Test
    fun followListScreen_showsCountHeaderManualLoadMoreAndEndStates() {
        val users = listOf(
            RippoUser(id = "1", screenName = "粉丝一"),
            RippoUser(id = "2", screenName = "粉丝二"),
        )
        var state by mutableStateOf(
            FollowListUiState(
                users = users,
                totalCount = 11,
                hasLoaded = true,
                hasMore = true,
                isLoadingMore = false,
            )
        )
        var loadMoreCalls = 0
        var retryCalls = 0

        composeRule.setContent {
            RippoTheme {
                FollowListScreen(
                    state = state,
                    isFollowers = true,
                    callbacks = FollowListCallbacks(
                        onLoadMore = { loadMoreCalls++ },
                        onRetryLoadMore = { retryCalls++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("follow_list_count_header").assertTextEquals("已加载 2 / 11")
        composeRule.onNodeWithTag("follow_list_load_more_button").assertIsDisplayed()
        val beforeManualClick = loadMoreCalls
        composeRule.onNodeWithTag("follow_list_load_more_button").performClick()
        assertEquals(beforeManualClick + 1, loadMoreCalls)

        composeRule.runOnIdle {
            state = state.copy(isLoadingMore = true)
        }
        composeRule.onNodeWithTag("follow_list_loading_more").assertIsDisplayed()

        composeRule.runOnIdle {
            state = state.copy(isLoadingMore = false, loadMoreErrorMessage = "加载失败")
        }
        composeRule.onNodeWithTag("follow_list_load_more_retry").performClick()
        assertEquals(1, retryCalls)

        composeRule.runOnIdle {
            state = state.copy(loadMoreErrorMessage = null, hasMore = false)
        }
        composeRule.onNodeWithTag("follow_list_end")
            .assertTextEquals("已加载 2 / 11（没有更多可展示）")

        composeRule.runOnIdle {
            state = state.copy(totalCount = 2)
        }
        composeRule.onNodeWithTag("follow_list_count_header").assertTextEquals("已加载 2 / 2")
        composeRule.onNodeWithTag("follow_list_end").assertTextEquals("已加载全部 2 人")
    }

    @Test
    fun followListScreen_autoTriggersLoadMoreNearBottom() {
        val users = (1..25).map { RippoUser(id = "f-$it", screenName = "粉丝$it") }
        var loadMoreCalls = 0
        composeRule.setContent {
            RippoTheme {
                FollowListScreen(
                    state = FollowListUiState(
                        users = users,
                        totalCount = 100,
                        hasLoaded = true,
                        hasMore = true,
                    ),
                    isFollowers = true,
                    callbacks = FollowListCallbacks(
                        onLoadMore = { loadMoreCalls++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("follow_list").performScrollToIndex(25)
        composeRule.waitForIdle()
        assertTrue("Expected onLoadMore to fire near list bottom", loadMoreCalls >= 1)
    }

    private suspend fun runBlockingWait(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(15L)
        }
    }

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(body)
}
