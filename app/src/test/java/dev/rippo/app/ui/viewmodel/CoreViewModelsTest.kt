package dev.rippo.app.ui.viewmodel

import dev.rippo.app.domain.filter.BackupImportMode
import dev.rippo.app.data.repo.BackupImportResult
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.data.repo.FeedRepository
import dev.rippo.app.data.repo.PostFilterEvaluator
import dev.rippo.app.data.repo.ReadPositionStore
import dev.rippo.app.data.repo.TimelinePage
import dev.rippo.app.data.repo.TimelineRemoteSource
import dev.rippo.app.domain.filter.ContentFilterEngine
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.FilterScope
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.data.api.OnlineException
import dev.rippo.app.data.api.OnlineFailureKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class CoreViewModelsTest {

    private val testDispatcher = StandardTestDispatcher()

    @get:Rule
    val mainDispatcherRule: TestWatcher = MainDispatcherRule(testDispatcher)

    @Test
    fun quickBlockActions_hideMatchingPostsImmediately() = runTest(testDispatcher) {
        val keptPost = samplePost("p4", "u4", "keep", "2026-12-24T11:00:00Z")
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        posts = listOf(
                            samplePost("p1", "u1", "quiet author", "2026-12-24T15:00:00Z"),
                            samplePost("p2", "u2", "#Spoiler# update", "2026-12-24T14:00:00Z"),
                            samplePost("p3", "u3", "casino bonus", "2026-12-24T13:00:00Z"),
                            keptPost
                        )
                    )
                )
            )
        )
        val repository = FeedRepository(
            remoteSource = remote,
            filterEvaluator = FakePostFilterEvaluator(),
            readPositionStore = FakeReadPositionStore()
        )
        val viewModel = FeedViewModel(repository)
        advanceUntilIdle()
        assertEquals(4, viewModel.state.value.items.postIds().size)

        viewModel.quickBlockUser(sampleUser("u1"))
        assertEquals(listOf("p2", "p3", "p4"), viewModel.state.value.items.postIds())

        viewModel.quickBlockTopic("#Spoiler#")
        assertEquals(listOf("p3", "p4"), viewModel.state.value.items.postIds())

        viewModel.quickAddKeyword("casino", setOf(FilterScope.POST))
        assertEquals(listOf("p4"), viewModel.state.value.items.postIds())

        advanceUntilIdle()
        assertEquals(listOf("p4"), viewModel.state.value.items.postIds())
        assertTrue(viewModel.state.value.filterConfig.mutedUsers.any { it.uid == "u1" })
        assertEquals(listOf("Spoiler"), viewModel.state.value.filterConfig.mutedTopics)
        assertEquals("casino", viewModel.state.value.filterConfig.keywords.single().text)
    }

    @Test
    fun selectGroup_switchesObservedFeedAndLoadsSelectedGroup() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(
                FeedGroup("following", "全部关注", isSystem = true),
                FeedGroup("g2", "技术")
            ),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        listOf(samplePost("p1", "u1", "home", "2026-12-24T10:00:00Z"))
                    )
                ),
                "g2" to mapOf(
                    null to TimelinePage(
                        listOf(samplePost("p2", "u2", "group", "2026-12-24T11:00:00Z"))
                    )
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        )
        advanceUntilIdle()
        assertEquals(listOf("p1"), viewModel.state.value.items.postIds())

        viewModel.selectGroup("g2")
        assertEquals("g2", viewModel.state.value.selectedGroupId)
        assertTrue(viewModel.state.value.items.isEmpty())
        advanceUntilIdle()

        assertEquals(listOf("p2"), viewModel.state.value.items.postIds())
        assertEquals(1, remote.firstPageRequests["g2"])

        viewModel.selectGroup("following")
        advanceUntilIdle()
        assertEquals(listOf("p1"), viewModel.state.value.items.postIds())
    }

    @Test
    fun homeDoubleTap_requestsScrollToTopAndRefreshesCurrentGroup() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        listOf(samplePost("p1", "u1", "home", "2026-12-24T10:00:00Z"))
                    )
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        )
        advanceUntilIdle()
        val refreshCountBefore = remote.firstPageRequests["following"] ?: 0

        viewModel.onHomeDoubleTap()

        assertEquals(1L, viewModel.state.value.scrollToTopRequestId)
        assertTrue(viewModel.state.value.isRefreshing)
        advanceUntilIdle()
        assertEquals(refreshCountBefore + 1, remote.firstPageRequests["following"])
        assertEquals(2L, viewModel.state.value.refreshRequestId)
        assertFalse(viewModel.state.value.isRefreshing)
    }

    @Test
    fun refreshFailure_showsHumanLoginMessageAndRetryClearsIt() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        listOf(samplePost("p1", "u1", "home", "2026-12-24T10:00:00Z"))
                    )
                )
            )
        )
        remote.failure = IllegalStateException("Weibo API error ok=-100")
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        )
        advanceUntilIdle()

        val failed = viewModel.state.value
        assertTrue(failed.items.isEmpty())
        assertFalse(failed.isRefreshing)
        assertEquals("登录可能已过期，请重新登录后重试", failed.errorMessage)
        assertTrue(failed.needsLogin)

        remote.failure = null
        viewModel.refresh()
        assertTrue(viewModel.state.value.isRefreshing)
        advanceUntilIdle()

        val recovered = viewModel.state.value
        assertEquals(listOf("p1"), recovered.items.postIds())
        assertEquals(null, recovered.errorMessage)
        assertFalse(recovered.needsLogin)
        assertFalse(recovered.isRefreshing)
    }

    @Test
    fun structuredNeedLoginFailure_setsNeedsLoginWithoutRelyingOnMessage() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        listOf(samplePost("p1", "u1", "home", "2026-12-24T10:00:00Z"))
                    )
                )
            )
        )
        // 新协议结构化异常：message 是固定文案，不含 -100/401，只能靠 failureKind 判定。
        remote.failure = OnlineException(OnlineFailureKind.NEED_LOGIN)
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        )
        advanceUntilIdle()

        assertTrue(viewModel.state.value.needsLogin)
        // 结构化 kind 优先：直接保留 kind.userMessage 固定人话。
        assertEquals("登录状态验证未通过，请重新登录。", viewModel.state.value.errorMessage)
    }

    @Test
    fun refresh_mergesLatestFirstPageWithoutDroppingExistingPosts() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        listOf(samplePost("p1", "u1", "old", "2026-12-24T10:00:00Z"))
                    )
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        )
        advanceUntilIdle()
        assertEquals(listOf("p1"), viewModel.state.value.items.postIds())

        remote.pages = mapOf(
            "following" to mapOf(
                null to TimelinePage(
                    listOf(samplePost("p9", "u9", "new", "2026-12-24T12:00:00Z"))
                )
            )
        )
        viewModel.refresh()
        advanceUntilIdle()

        // V5：刷新首屏有 NEW 帖时安全合并，旧已加载帖 p1 保留在新帖下方，不丢已读内容。
        assertEquals(listOf("p9", "p1"), viewModel.state.value.items.postIds())
        assertFalse(viewModel.state.value.isEndReached)
    }

    @Test
    fun refresh_fullyFilteredFirstPage_autoContinuesUsingRepositoryHasMore() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        posts = listOf(samplePost("p3", "u3", "casino bonus", "2026-12-24T13:00:00Z")),
                        nextMaxId = "m2",
                        hasMore = true
                    ),
                    "m2" to TimelinePage(
                        posts = listOf(samplePost("p2", "u2", "casino again", "2026-12-24T12:00:00Z")),
                        nextMaxId = "m3",
                        hasMore = true
                    ),
                    "m3" to TimelinePage(
                        posts = listOf(samplePost("p1", "u1", "visible oldest", "2026-12-24T11:00:00Z")),
                        nextMaxId = null,
                        hasMore = false
                    )
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore()),
            initialFilterConfig = FilterConfig(keywords = listOf(KeywordRule(text = "casino")))
        )
        advanceUntilIdle()

        // 首屏与第二页整页被过滤，可见 items 一直为空；必须按仓库 hasMore 自动续翻到可见页，
        // 不能以可见 items 为空误判到底/停在空列表。
        assertEquals(listOf("p1"), viewModel.state.value.items.postIds())
        assertFalse(viewModel.state.value.isLoadingMore)
        assertTrue(viewModel.state.value.isEndReached)
        assertEquals(listOf<String?>(null, "m2", "m3"), remote.recordedCursors)
    }

    @Test
    fun loadMore_appendsNextPageAndMarksEndWhenNoNewPosts() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        posts = listOf(samplePost("p2", "u2", "newer", "2026-12-24T11:00:00Z")),
                        nextMaxId = "m2",
                        hasMore = true
                    ),
                    "m2" to TimelinePage(
                        posts = listOf(samplePost("p1", "u1", "older", "2026-12-24T10:00:00Z")),
                        nextMaxId = null,
                        hasMore = false
                    )
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        )
        advanceUntilIdle()
        assertEquals(listOf("p2"), viewModel.state.value.items.postIds())

        viewModel.loadMore()
        assertTrue(viewModel.state.value.isLoadingMore)
        advanceUntilIdle()

        assertEquals(listOf("p2", "p1"), viewModel.state.value.items.postIds())
        assertFalse(viewModel.state.value.isLoadingMore)
        // 第二页 hasMore=false：到这里就是服务端确认的最后一页。
        assertTrue(viewModel.state.value.isEndReached)

        // 已到底：再次触底应被 guard 拦下，不再发请求、不改变列表。
        viewModel.loadMore()
        advanceUntilIdle()
        assertTrue(viewModel.state.value.isEndReached)
        assertEquals(listOf("p2", "p1"), viewModel.state.value.items.postIds())
    }

    @Test
    fun loadMore_fullyFilteredPage_doesNotMarkEndAndNextPageReachable() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        posts = listOf(samplePost("p3", "u3", "newest", "2026-12-24T12:00:00Z")),
                        nextMaxId = "m2",
                        hasMore = true
                    ),
                    "m2" to TimelinePage(
                        posts = listOf(samplePost("p2", "u2", "casino bonus", "2026-12-24T11:00:00Z")),
                        nextMaxId = "m3",
                        hasMore = true
                    ),
                    "m3" to TimelinePage(
                        posts = listOf(samplePost("p1", "u1", "oldest", "2026-12-24T10:00:00Z")),
                        nextMaxId = null,
                        hasMore = false
                    )
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore()),
            initialFilterConfig = FilterConfig(keywords = listOf(KeywordRule(text = "casino")))
        )
        advanceUntilIdle()
        assertEquals(listOf("p3"), viewModel.state.value.items.postIds())

        // 第二页整页被关键词过滤：没有新帖，但服务端 hasMore=true，不能误判到底。
        viewModel.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("p3"), viewModel.state.value.items.postIds())
        assertFalse(viewModel.state.value.isEndReached)

        // 第三页可达且有新帖；其 hasMore=false 才标记到底。
        viewModel.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("p3", "p1"), viewModel.state.value.items.postIds())
        assertTrue(viewModel.state.value.isEndReached)
    }

    @Test
    fun init_requestsFirstPageOnlyOnce() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        listOf(samplePost("p1", "u1", "home", "2026-12-24T10:00:00Z"))
                    )
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        )
        advanceUntilIdle()

        assertEquals(listOf("p1"), viewModel.state.value.items.postIds())
        assertEquals(1, remote.firstPageRequests["following"])
    }

    @Test
    fun firstRefresh_waitsForSessionGateBeforeFetching() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        var gateCalls = 0
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(listOf(samplePost("p1", "u1", "home", "2026-12-24T10:00:00Z")))
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore()),
            sessionReadyGate = {
                gateCalls++
                gate.await()
            }
        )
        advanceUntilIdle()

        // 门禁未放行前：不发首屏请求（分组同样被门禁挡住）。
        assertEquals(0, remote.firstPageRequests["following"] ?: 0)
        assertTrue(viewModel.state.value.items.isEmpty())

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("p1"), viewModel.state.value.items.postIds())
        assertEquals(1, gateCalls)
    }

    @Test
    fun sessionGate_runsOnlyOnceAcrossRefreshAndReloadAfterLogin() = runTest(testDispatcher) {
        var gateCalls = 0
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(listOf(samplePost("p1", "u1", "home", "2026-12-24T10:00:00Z")))
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore()),
            sessionReadyGate = { gateCalls++ }
        )
        advanceUntilIdle()
        viewModel.refresh()
        advanceUntilIdle()
        viewModel.reloadAfterLogin()
        advanceUntilIdle()

        assertEquals(listOf("p1"), viewModel.state.value.items.postIds())
        assertEquals(1, gateCalls)
    }

    @Test
    fun sessionGateFailure_doesNotBlockFirstRefresh() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(listOf(samplePost("p1", "u1", "home", "2026-12-24T10:00:00Z")))
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore()),
            sessionReadyGate = { throw IllegalStateException("heartbeat boom") }
        )
        advanceUntilIdle()

        assertEquals(listOf("p1"), viewModel.state.value.items.postIds())
        assertEquals(null, viewModel.state.value.errorMessage)
    }

    @Test
    fun sessionGateCancelledRefresh_doesNotDeadlockNextRefresh() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(listOf(samplePost("p1", "u1", "home", "2026-12-24T10:00:00Z")))
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore()),
            sessionReadyGate = { gate.await() }
        )
        advanceUntilIdle()

        // 再次 refresh 取消挂在门禁上的旧 job；放行门禁后新刷新应能完成（不死锁）。
        viewModel.refresh()
        advanceUntilIdle()
        gate.complete(Unit)
        withTimeout(5_000) { advanceUntilIdle() }
        assertEquals(listOf("p1"), viewModel.state.value.items.postIds())
    }

    @Test
    fun reloadAfterLogin_reloadsGroupsAndRefreshesTimeline() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(listOf(samplePost("p1", "u1", "home", "2026-12-24T10:00:00Z")))
                ),
                "sports" to mapOf(
                    null to TimelinePage(listOf(samplePost("s1", "u2", "match", "2026-12-24T11:00:00Z")))
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        )
        advanceUntilIdle()
        assertEquals(listOf("following"), viewModel.state.value.groups.map { it.id })
        assertEquals(1, remote.firstPageRequests["following"])

        // 登录后服务端分组变了：reloadAfterLogin 必须重拉分组并刷新首屏。
        remote.groups = listOf(
            FeedGroup("following", "全部关注", isSystem = true),
            FeedGroup("sports", "体育")
        )
        viewModel.reloadAfterLogin()
        advanceUntilIdle()

        assertEquals(listOf("following", "sports"), viewModel.state.value.groups.map { it.id })
        assertEquals(listOf("p1"), viewModel.state.value.items.postIds())
        assertEquals(2, remote.firstPageRequests["following"])
    }

    @Test
    fun concurrentDoubleRefresh_staleResultDoesNotOverwriteNewerState() = runTest(testDispatcher) {
        fun page(id: String) = TimelinePage(
            listOf(samplePost(id, "u_$id", "post $id", "2026-12-24T10:00:00Z"))
        )
        val gate1 = CompletableDeferred<Unit>()
        val gate2 = CompletableDeferred<Unit>()
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf("following" to mapOf(null to page("unused")))
        )
        // init 的 refresh 占第一页（挂起），测试内显式 refresh 占第二页并先返回。
        remote.gatedFirstPages += gate1 to page("pStale")
        remote.gatedFirstPages += gate2 to page("pFresh")
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        )
        advanceUntilIdle()

        // 第二个 refresh 先返回新结果。
        viewModel.refresh()
        advanceUntilIdle()
        gate2.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("pFresh"), viewModel.state.value.items.postIds())
        assertFalse(viewModel.state.value.isRefreshing)

        // 第一个 refresh 后返回（NonCancellable 模拟不可取消的在途请求），结果不得覆盖新状态。
        gate1.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("pFresh"), viewModel.state.value.items.postIds())
        assertEquals(2, remote.firstPageRequests["following"])
    }

    @Test
    fun loadMoreFailure_keepsExistingItemsAndShowsRetryMessage() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        posts = listOf(samplePost("p2", "u2", "newer", "2026-12-24T11:00:00Z")),
                        nextMaxId = "m2",
                        hasMore = true
                    )
                )
            )
        )
        remote.failLoadMore = true
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        )
        advanceUntilIdle()
        assertEquals(listOf("p2"), viewModel.state.value.items.postIds())

        viewModel.loadMore()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertEquals(listOf("p2"), state.items.postIds())
        assertFalse(state.isLoadingMore)
        assertEquals("网络连接不畅，请检查网络后重试", state.errorMessage)
    }

    @Test
    fun loadGroups_deduplicatesFollowingGroupById() = runTest(testDispatcher) {
        val remote = FakeTimelineRemoteSource(
            groups = listOf(
                FeedGroup("following", "全部关注", isSystem = true),
                FeedGroup("following", "全部关注", isSystem = true),
                FeedGroup("all", "全部关注", isSystem = true),
                FeedGroup("g2", "技术"),
                FeedGroup("g2", "技术精选")
            ),
            pages = mapOf(
                "following" to mapOf(
                    null to TimelinePage(
                        listOf(samplePost("p1", "u1", "home", "2026-12-24T10:00:00Z"))
                    )
                )
            )
        )
        val viewModel = FeedViewModel(
            FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        )
        advanceUntilIdle()

        val groups = viewModel.state.value.groups
        assertEquals(listOf("following", "g2"), groups.map { it.id })
        assertEquals(1, groups.count { it.title == "全部关注" })
        assertEquals("following", viewModel.state.value.selectedGroupId)
    }

    @Test
    fun commentSortSwitch_reordersCommentsAndKeepsNestedCommentsFiltered() = runTest(testDispatcher) {
        val post = samplePost("p1", "u1", "detail", "2026-12-24T10:00:00Z")
        val hotComment = RippoComment(
            id = "c-hot",
            author = sampleUser("u2"),
            text = "热评",
            createdAt = "2026-12-24T10:00:00Z",
            likesCount = 20,
            subComments = listOf(
                RippoComment(
                    id = "c-sub-hidden",
                    author = sampleUser("u3"),
                    text = "需要隐藏的楼中楼",
                    createdAt = "2026-12-24T10:30:00Z",
                    likesCount = 8
                ),
                RippoComment(
                    id = "c-sub-visible",
                    author = sampleUser("u4"),
                    text = "保留的楼中楼",
                    createdAt = "2026-12-24T10:20:00Z",
                    likesCount = 4
                )
            )
        )
        val newComment = RippoComment(
            id = "c-new",
            author = sampleUser("u5"),
            text = "新评论",
            createdAt = "2026-12-24T11:00:00Z",
            likesCount = 2
        )
        val viewModel = DetailViewModel(
            initialPost = post,
            initialComments = listOf(hotComment, newComment),
            initialFilterConfig = FilterConfig(
                keywords = listOf(
                    KeywordRule(
                        text = "隐藏",
                        scopes = setOf(FilterScope.COMMENT)
                    )
                )
            )
        )

        assertEquals(listOf("c-hot", "c-new"), viewModel.state.value.comments.map { it.id })
        assertEquals(
            listOf("c-sub-visible"),
            viewModel.state.value.comments.first().subComments.map { it.id }
        )

        viewModel.setCommentSort(CommentSort.TIME)

        assertEquals(CommentSort.TIME, viewModel.state.value.commentSort)
        assertEquals(listOf("c-new", "c-hot"), viewModel.state.value.comments.map { it.id })
        assertEquals(
            listOf("c-sub-visible"),
            viewModel.state.value.comments.last().subComments.map { it.id }
        )
    }

    @Test
    fun detailQuickCommentAndReactions_updateOptimisticallyAndRollbackOnFailure() = runTest(testDispatcher) {
        val gateway = FakePostInteractionGateway()
        val post = samplePost("p1", "u1", "detail", "2026-12-24T10:00:00Z")
            .copy(likesCount = 2, isLiked = false, isFavorited = false)
        val viewModel = DetailViewModel(
            initialPost = post,
            interactionGateway = gateway
        )

        viewModel.toggleLike()
        assertTrue(viewModel.state.value.post.isLiked)
        assertEquals(3, viewModel.state.value.post.likesCount)
        assertTrue(viewModel.state.value.isUpdatingLike)
        advanceUntilIdle()
        assertFalse(viewModel.state.value.isUpdatingLike)

        gateway.failFavorite = true
        viewModel.toggleFavorite()
        assertTrue(viewModel.state.value.post.isFavorited)
        assertTrue(viewModel.state.value.isUpdatingFavorite)
        advanceUntilIdle()
        assertFalse(viewModel.state.value.post.isFavorited)
        assertFalse(viewModel.state.value.isUpdatingFavorite)

        gateway.failFavorite = false
        viewModel.submitComment("  快捷评论  ", alsoRepost = true)
        assertTrue(viewModel.state.value.isSubmittingComment)
        assertTrue(viewModel.state.value.isSubmittingRepost)
        advanceUntilIdle()

        assertEquals("快捷评论", gateway.submittedComment?.text)
        assertTrue(gateway.submittedComment?.alsoRepost == true)
        assertFalse(viewModel.state.value.isSubmittingComment)
        assertFalse(viewModel.state.value.isSubmittingRepost)
        assertEquals("快捷评论", viewModel.state.value.lastSubmittedComment)
    }

    @Test
    fun filterBackupExportAndImport_updateStateAndNotifyCallbacks() = runTest(testDispatcher) {
        var callbackFilters: FilterConfig? = null
        var callbackPreferences: RippoPreferencesState? = null
        val viewModel = FilterViewModel(
            initialPreferences = RippoPreferencesState(fontScale = 1.1f),
            initialFilterConfig = FilterConfig(hideHotSearch = true),
            onPreferencesChanged = { callbackPreferences = it },
            onFilterConfigChanged = { callbackFilters = it }
        )
        viewModel.addKeyword(
            KeywordRule(
                text = "导入词",
                scopes = setOf(FilterScope.POST, FilterScope.COMMENT),
                enabled = true
            )
        )
        viewModel.addMutedTopic("#备份话题#")
        viewModel.addMutedSource("旧客户端")
        assertEquals(viewModel.state.value.filterConfig, callbackFilters)

        val exportedAt = "2026-12-24T12:00:00Z"
        val exportedJson = viewModel.exportJson(exportedAt)

        assertTrue(exportedJson.contains("\"app\": \"Rippo\""))
        assertTrue(exportedJson.contains("导入词"))
        assertEquals(exportedJson, viewModel.state.value.exportedJson)
        assertEquals(BackupUiStatus.Exported(exportedAt), viewModel.state.value.backupStatus)

        val importedViewModel = FilterViewModel()
        val result = importedViewModel.importJson(exportedJson, BackupImportMode.REPLACE)

        assertTrue(result is BackupImportResult.Success)
        assertEquals(1.1f, importedViewModel.state.value.preferences.fontScale, 0.0f)
        assertTrue(importedViewModel.state.value.filterConfig.hideHotSearch)
        assertEquals(
            "导入词",
            importedViewModel.state.value.filterConfig.keywords.single().text
        )
        assertEquals(
            listOf("备份话题"),
            importedViewModel.state.value.filterConfig.mutedTopics
        )
        assertEquals(
            listOf("旧客户端"),
            importedViewModel.state.value.filterConfig.mutedSources
        )
        assertEquals(
            BackupUiStatus.ImportApplied(BackupImportMode.REPLACE, exportedAt),
            importedViewModel.state.value.backupStatus
        )

        val mergedViewModel = FilterViewModel(
            initialFilterConfig = FilterConfig(mutedTopics = listOf("原有话题")),
            onFilterConfigChanged = { callbackFilters = it }
        )
        val mergeResult = mergedViewModel.importJson(exportedJson, BackupImportMode.MERGE)

        assertTrue(mergeResult is BackupImportResult.Success)
        assertEquals(
            listOf("原有话题", "备份话题"),
            mergedViewModel.state.value.filterConfig.mutedTopics
        )
        assertEquals(mergedViewModel.state.value.filterConfig, callbackFilters)

        val badResult = mergedViewModel.importJson("{broken", BackupImportMode.REPLACE)
        assertTrue(badResult is BackupImportResult.Failure)
        assertTrue(mergedViewModel.state.value.backupStatus is BackupUiStatus.Failed)
        assertEquals(listOf("原有话题", "备份话题"), mergedViewModel.state.value.filterConfig.mutedTopics)
        assertEquals(null, callbackPreferences)
    }

    private fun samplePost(
        id: String,
        userId: String,
        text: String,
        createdAt: String
    ): RippoPost = RippoPost(
        id = id,
        author = sampleUser(userId),
        text = text,
        createdAt = createdAt
    )

    private fun sampleUser(id: String): RippoUser = RippoUser(
        id = id,
        screenName = "用户$id"
    )

    private fun List<FeedItem>.postIds(): List<String> = mapNotNull { item ->
        (item as? FeedItem.Post)?.post?.id
    }

    private class FakeTimelineRemoteSource(
        var groups: List<FeedGroup>,
        var pages: Map<String, Map<String?, TimelinePage>>
    ) : TimelineRemoteSource {
        val firstPageRequests = mutableMapOf<String, Int>()
        val recordedCursors = mutableListOf<String?>()
        /** 按序消费的门控首页：先在 NonCancellable 里等门，再返回指定页（模拟在途慢请求）。 */
        val gatedFirstPages = mutableListOf<Pair<CompletableDeferred<Unit>, TimelinePage>>()
        var failure: Throwable? = null
        var failLoadMore: Boolean = false

        override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
            return fetchPage("following", maxId)
        }

        override suspend fun fetchGroups(): List<FeedGroup> = groups

        override suspend fun fetchGroupTimeline(
            groupId: String,
            maxId: String?,
            count: Int
        ): TimelinePage {
            return fetchPage(groupId, maxId)
        }

        private suspend fun fetchPage(groupId: String, maxId: String?): TimelinePage {
            recordedCursors.add(maxId)
            if (maxId == null) {
                firstPageRequests[groupId] = (firstPageRequests[groupId] ?: 0) + 1
                if (gatedFirstPages.isNotEmpty()) {
                    val (gate, page) = gatedFirstPages.removeAt(0)
                    withContext(NonCancellable) { gate.await() }
                    return page
                }
                failure?.let { throw it }
            } else if (failLoadMore) {
                throw IllegalStateException("network timeout")
            }
            return pages[groupId]?.get(maxId) ?: TimelinePage(emptyList())
        }
    }

    private class FakePostFilterEvaluator : PostFilterEvaluator {
        override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean =
            ContentFilterEngine(config).shouldHidePost(post)
    }

    private class FakeReadPositionStore : ReadPositionStore {
        private val positions = mutableMapOf<String, String>()

        override suspend fun saveLastReadPostId(groupId: String, postId: String) {
            positions[groupId] = postId
        }

        override suspend fun getLastReadPostId(groupId: String): String? = positions[groupId]

        override suspend fun clearLastReadPostId(groupId: String) {
            positions.remove(groupId)
        }
    }

    private class FakePostInteractionGateway : PostInteractionGateway {
        var failFavorite: Boolean = false
        var submittedComment: SubmittedComment? = null

        override suspend fun submitComment(postId: String, text: String, alsoRepost: Boolean) {
            submittedComment = SubmittedComment(postId, text, alsoRepost)
        }

        override suspend fun setLiked(postId: String, liked: Boolean) = Unit

        override suspend fun setFavorited(postId: String, favorited: Boolean) {
            if (failFavorite) {
                throw IllegalStateException("offline")
            }
        }
    }

    private data class SubmittedComment(
        val postId: String,
        val text: String,
        val alsoRepost: Boolean
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
private class MainDispatcherRule(
    private val dispatcher: TestDispatcher
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
