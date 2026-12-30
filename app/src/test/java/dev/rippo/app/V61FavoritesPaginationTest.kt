package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.FavoritesPage
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboApiException
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.profile.FavoritesCallbacks
import dev.rippo.app.ui.profile.FavoritesScreen
import dev.rippo.app.ui.viewmodel.FavoritesDataSource
import dev.rippo.app.ui.viewmodel.FavoritesUiState
import dev.rippo.app.ui.viewmodel.FavoritesViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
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
import java.io.IOException

/**
 * V6.1 收藏多页拉取修复测试：
 * - Desktop `all_fav` 解析（wrapped `status` 与直接 status 混排、`with_total=true`、`total_number`、headers）
 * - Desktop 失败或首屏空数据时回退 `m.weibo.cn/api/favorites`
 * - `FavoritesViewModel` 6 页 >100 条连续加载、去重、单飞防重入、空页/全重复停止、失败锁与重试、refresh 复位
 * - `FavoritesScreen` footer 加载中 / 错误重试 / 已加载全部 / 触底自动触发翻页
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V61FavoritesPaginationTest {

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

    // ---- API parsing & fallback ----

    @Test
    fun fetchFavoritesPage_parsesWrappedAndDirectStatuses_withTotalAndHeaders() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "total_number": 120,
                    "favorites": [
                      {
                        "status": {
                          "idstr": "fav-1",
                          "text_raw": "包裹在 status 字段的收藏",
                          "user": { "idstr": "u1", "screen_name": "作者甲" },
                          "attitudes_count": 3
                        }
                      },
                      {
                        "idstr": "fav-2",
                        "text_raw": "直接作为 status 的收藏",
                        "user": { "idstr": "u2", "screen_name": "作者乙" },
                        "attitudes_count": 7
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val page = api.fetchFavoritesPage(page = 1, count = 2)

        assertEquals(1, page.page)
        assertEquals(120, page.totalCount)
        assertTrue(page.hasMore)
        assertEquals(listOf("fav-1", "fav-2"), page.posts.map { it.id })
        assertEquals("包裹在 status 字段的收藏", page.posts[0].text)
        assertEquals("直接作为 status 的收藏", page.posts[1].text)
        assertEquals(7, page.posts[1].likesCount)

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertEquals("/ajax/favorites/all_fav", req.requestUrl?.encodedPath)
        assertEquals("1", req.requestUrl?.queryParameter("page"))
        assertEquals("true", req.requestUrl?.queryParameter("with_total"))
        assertEquals("https://weibo.com/", req.getHeader("Referer"))
        assertEquals("XMLHttpRequest", req.getHeader("X-Requested-With"))
    }

    @Test
    fun fetchFavoritesPage_fallsBackToMobileEndpoint_whenDesktopFails() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "total_number": 42,
                    "list": [
                      {
                        "status": {
                          "idstr": "mob-1",
                          "text": "来自移动端回退的收藏",
                          "user": { "idstr": "u9", "screen_name": "回退作者" }
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val page = api.fetchFavoritesPage(page = 1, count = 20)

        assertEquals(1, page.page)
        assertEquals(42, page.totalCount)
        assertTrue(page.hasMore)
        assertEquals(listOf("mob-1"), page.posts.map { it.id })

        val firstReq = server.takeRequest()
        assertEquals("/ajax/favorites/all_fav", firstReq.requestUrl?.encodedPath)
        val secondReq = server.takeRequest()
        assertEquals("/api/favorites", secondReq.requestUrl?.encodedPath)
        assertEquals("1", secondReq.requestUrl?.queryParameter("page"))
    }

    @Test
    fun fetchFavoritesPage_fallsBackOnEmptyFirstPageWithoutTotalZero() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":1,"data":[]}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": [
                    {
                      "idstr": "mob-direct-1",
                      "text_raw": "首屏空回退",
                      "user": { "idstr": "u10", "screen_name": "作者十" }
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val page = api.fetchFavoritesPage(page = 1, count = 20)
        assertEquals(listOf("mob-direct-1"), page.posts.map { it.id })
        assertTrue(page.hasMore)
        assertEquals("/ajax/favorites/all_fav", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("/api/favorites", server.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun fetchFavoritesPage_doesNotFallbackWhenDesktopReportsTotalZero() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"ok":1,"data":{"total_number":0,"list":[]}}"""
            )
        )

        val page = api.fetchFavoritesPage(page = 1, count = 20)
        assertTrue(page.posts.isEmpty())
        assertEquals(0, page.totalCount)
        assertFalse(page.hasMore)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun fetchFavoritesPage_rethrowsOriginalDesktopError_whenBothEndpointsFail() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"ok":0}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"ok":0}"""))

        val error = try {
            api.fetchFavoritesPage(page = 1, count = 20)
            null
        } catch (e: WeiboApiException) {
            e
        }
        assertNotNull(error)
        assertEquals(503, error!!.httpStatus)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun fetchFavorites_backwardCompatibleOverload_returnsList() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "total_number": 1,
                    "favorites": [
                      {
                        "status": {
                          "idstr": "compat-1",
                          "text_raw": "兼容重载",
                          "user": { "idstr": "u1", "screen_name": "甲" }
                        }
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val posts = api.fetchFavorites(page = 1)
        assertEquals(listOf("compat-1"), posts.map { it.id })
    }

    // ---- ViewModel multi-page pagination ----

    @Test
    fun viewModel_loadsSixPagesOver100Items_withDeduplication() = runTest {
        val pages = (1..6).associateWith { pageNum ->
            val start = (pageNum - 1) * 20 + 1
            val list = buildList {
                // Inject a duplicate from the previous page starting at page 2.
                if (pageNum > 1) add(syntheticPost("p-${start - 1}"))
                for (i in start until start + 20) {
                    add(syntheticPost("p-$i"))
                }
            }
            FavoritesPage(
                posts = list,
                page = pageNum,
                totalCount = 120,
                hasMore = pageNum < 6,
            )
        }
        val source = PagedFakeFavoritesDataSource(pages)
        val viewModel = FavoritesViewModel(source, coroutineScope = this)
        advanceUntilIdle()

        assertEquals(20, viewModel.state.value.posts.size)
        assertEquals(120, viewModel.state.value.totalCount)
        assertTrue(viewModel.state.value.hasMore)

        repeat(5) {
            viewModel.loadMore()
            advanceUntilIdle()
        }

        val state = viewModel.state.value
        assertEquals(listOf(1, 2, 3, 4, 5, 6), source.requestedPages)
        assertEquals(6, state.currentPage)
        assertEquals(120, state.posts.size)
        assertEquals(120, state.items.size)
        assertEquals(120, state.posts.map { it.id }.toSet().size)
        assertFalse(state.hasMore)
        assertFalse(state.isLoadingMore)
        assertNull(state.loadMoreError)

        // Extra loadMore after exhaustion is a no-op.
        viewModel.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(1, 2, 3, 4, 5, 6), source.requestedPages)
    }

    @Test
    fun viewModel_stopsCleanlyOnEmptyPage_andOnAllDuplicatePage() = runTest {
        val emptySource = PagedFakeFavoritesDataSource(
            mapOf(
                1 to FavoritesPage(
                    posts = (1..20).map { syntheticPost("e-$it") },
                    page = 1,
                    totalCount = null,
                    hasMore = true,
                ),
                2 to FavoritesPage(posts = emptyList(), page = 2, totalCount = null, hasMore = false),
            )
        )
        val vmEmpty = FavoritesViewModel(emptySource, coroutineScope = this)
        advanceUntilIdle()
        vmEmpty.loadMore()
        advanceUntilIdle()
        assertEquals(20, vmEmpty.state.value.posts.size)
        assertFalse(vmEmpty.state.value.hasMore)

        val dupSource = PagedFakeFavoritesDataSource(
            mapOf(
                1 to FavoritesPage(
                    posts = (1..10).map { syntheticPost("d-$it") },
                    page = 1,
                    totalCount = 100,
                    hasMore = true,
                ),
                2 to FavoritesPage(
                    posts = (1..10).map { syntheticPost("d-$it") },
                    page = 2,
                    totalCount = 100,
                    hasMore = true,
                ),
            )
        )
        val vmDup = FavoritesViewModel(dupSource, coroutineScope = this)
        advanceUntilIdle()
        vmDup.loadMore()
        advanceUntilIdle()
        assertEquals(10, vmDup.state.value.posts.size)
        assertEquals(1, vmDup.state.value.currentPage)
        assertFalse(vmDup.state.value.hasMore)
    }

    @Test
    fun viewModel_singleFlightGuard_andLoadMoreErrorRetryLock_andRefreshReset() = runTest {
        val gate = CompletableDeferred<Unit>()
        val source = PagedFakeFavoritesDataSource(
            mapOf(
                1 to FavoritesPage(
                    posts = listOf(syntheticPost("p-1"), syntheticPost("p-2")),
                    page = 1,
                    totalCount = 4,
                    hasMore = true,
                ),
                2 to FavoritesPage(
                    posts = listOf(syntheticPost("p-3"), syntheticPost("p-4")),
                    page = 2,
                    totalCount = 4,
                    hasMore = false,
                ),
            )
        )
        val vm = FavoritesViewModel(source, coroutineScope = this)
        advanceUntilIdle()

        // Single-flight: rapid loadMore calls only fire page 2 once.
        source.pageGate = gate
        vm.loadMore()
        vm.loadMore()
        vm.loadMore()
        runCurrent()
        assertTrue(vm.state.value.isLoadingMore)
        assertEquals(listOf(1, 2), source.requestedPages)

        // Error on page 2 sets loadMoreError and locks auto-retry.
        source.pageError = IOException("timeout")
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.state.value.isLoadingMore)
        assertTrue(vm.state.value.hasMore)
        assertEquals(OnlineFailureKind.OFFLINE.userMessage, vm.state.value.loadMoreError)
        assertEquals(listOf("p-1", "p-2"), vm.state.value.posts.map { it.id })

        // Calling loadMore() directly while locked does nothing.
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(1, 2), source.requestedPages)

        // Explicit retryLoadMore() clears the lock and succeeds.
        source.pageGate = null
        source.pageError = null
        vm.retryLoadMore()
        advanceUntilIdle()
        assertEquals(listOf(1, 2, 2), source.requestedPages)
        assertEquals(listOf("p-1", "p-2", "p-3", "p-4"), vm.state.value.posts.map { it.id })
        assertNull(vm.state.value.loadMoreError)
        assertFalse(vm.state.value.hasMore)

        // removeFavorite decrements totalCount cleanly.
        vm.removeFavorite("p-2")
        advanceUntilIdle()
        assertEquals(listOf("p-1", "p-3", "p-4"), vm.state.value.posts.map { it.id })
        assertEquals(3, vm.state.value.totalCount)

        // refresh() resets to page 1 cleanly.
        vm.refresh()
        advanceUntilIdle()
        assertEquals(1, vm.state.value.currentPage)
        assertEquals(listOf("p-1", "p-2"), vm.state.value.posts.map { it.id })
        assertTrue(vm.state.value.hasMore)
        assertEquals(4, vm.state.value.totalCount)
    }

    // ---- FavoritesScreen footer & auto-pagination UI tests ----

    @Test
    fun favoritesScreen_footerStates_loadingErrorRetryAndEnd() {
        val sample = listOf(syntheticPost("s-1"), syntheticPost("s-2"))
        var state by mutableStateOf(
            FavoritesUiState(
                posts = sample,
                currentPage = 1,
                hasLoaded = true,
                hasMore = true,
                isLoadingMore = true,
            )
        )
        var loadMoreCalls = 0
        var retryCalls = 0

        composeRule.setContent {
            RippoTheme {
                FavoritesScreen(
                    state = state,
                    callbacks = FavoritesCallbacks(
                        onLoadMore = { loadMoreCalls++ },
                        onRetryLoadMore = { retryCalls++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("favorites_loading_more").assertIsDisplayed()
        composeRule.onNodeWithText("正在加载更多收藏…").assertIsDisplayed()

        composeRule.runOnIdle {
            state = state.copy(isLoadingMore = false, loadMoreError = "加载更多失败")
        }
        composeRule.onNodeWithTag("favorites_load_more_error").assertIsDisplayed()
        composeRule.onNodeWithTag("favorites_load_more_retry").performClick()
        assertEquals(1, retryCalls)

        composeRule.runOnIdle {
            state = state.copy(loadMoreError = null, hasMore = false)
        }
        composeRule.onNodeWithTag("favorites_end").assertIsDisplayed()
        composeRule.onNodeWithText("已加载全部 2 条收藏").assertIsDisplayed()
        assertEquals(0, loadMoreCalls)
    }

    @Test
    fun favoritesScreen_autoTriggersLoadMoreNearBottom() {
        val posts = (1..25).map { syntheticPost("auto-$it") }
        var loadMoreCalls = 0
        composeRule.setContent {
            RippoTheme {
                FavoritesScreen(
                    state = FavoritesUiState(
                        posts = posts,
                        currentPage = 1,
                        totalCount = 100,
                        hasLoaded = true,
                        hasMore = true,
                    ),
                    callbacks = FavoritesCallbacks(
                        onLoadMore = { loadMoreCalls++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("favorites_list").performScrollToIndex(24)
        composeRule.waitForIdle()
        assertTrue("Expected onLoadMore to fire near list bottom", loadMoreCalls >= 1)
    }

    private fun syntheticPost(id: String): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u-$id", screenName = "作者$id"),
        text = "收藏正文 $id",
        rawHtml = "收藏正文 $id",
        createdAt = "刚刚",
    )

    private class PagedFakeFavoritesDataSource(
        private val pages: Map<Int, FavoritesPage>,
    ) : FavoritesDataSource {
        val requestedPages = mutableListOf<Int>()
        var pageGate: CompletableDeferred<Unit>? = null
        var pageError: Throwable? = null

        override suspend fun loadFavorites(page: Int): List<RippoPost> =
            loadFavoritesPage(page).posts

        override suspend fun loadFavoritesPage(page: Int): FavoritesPage {
            requestedPages += page
            pageGate?.await()
            pageError?.let { throw it }
            return pages[page] ?: FavoritesPage(
                posts = emptyList(),
                page = page,
                totalCount = null,
                hasMore = false,
            )
        }

        override suspend fun unfavorite(postId: String) = Unit
    }
}
