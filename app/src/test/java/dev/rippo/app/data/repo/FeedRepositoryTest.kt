package dev.rippo.app.data.repo

import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FeedRepositoryTest {

    @Test
    fun refresh_sortsStrictlyChronologicallyNewestFirst() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p1", "2026-12-24T10:00:00Z", "oldest"),
                        samplePost("p3", "2026-12-24T12:00:00Z", "newest"),
                        samplePost("p2", "2026-12-24T11:00:00Z", "middle")
                    )
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())

        val items = repo.refresh()

        val postIds = items.filterIsInstance<FeedItem.Post>().map { it.post.id }
        assertEquals(listOf("p3", "p2", "p1"), postIds)
    }

    @Test
    fun loadMore_deduplicatesByPostIdAndRespectsCursorPagination() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p4", "2026-12-24T13:00:00Z", "four"),
                        samplePost("p3", "2026-12-24T12:00:00Z", "three")
                    ),
                    nextMaxId = "cursor_p3"
                ),
                "cursor_p3" to TimelinePage(
                    posts = listOf(
                        samplePost("p3", "2026-12-24T12:00:00Z", "three-dup"),
                        samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "one")
                    ),
                    nextMaxId = null
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())

        repo.refresh()
        val afterPage2 = repo.loadMore()
        val postIds = afterPage2.filterIsInstance<FeedItem.Post>().map { it.post.id }

        assertEquals(listOf("p4", "p3", "p2", "p1"), postIds)
        assertEquals(listOf<String?>(null, "cursor_p3"), remote.recordedCursors)

        // 游标耗尽后再次 loadMore 不再触发远端请求
        repo.loadMore()
        assertEquals(2, remote.recordedCursors.size)
    }

    @Test
    fun refresh_withoutNewPosts_keepsDeepCursorAndHasMore() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p4", "2026-12-24T13:00:00Z", "four"),
                        samplePost("p3", "2026-12-24T12:00:00Z", "three")
                    ),
                    nextMaxId = "cursor_p3",
                    hasMore = true
                ),
                "cursor_p3" to TimelinePage(
                    posts = listOf(
                        samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "one")
                    ),
                    nextMaxId = "cursor_p1",
                    hasMore = true
                ),
                "cursor_p1" to TimelinePage(
                    posts = listOf(samplePost("p0", "2026-12-24T09:00:00Z", "zero")),
                    nextMaxId = null,
                    hasMore = false
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()
        repo.loadMore()
        assertEquals(listOf("p4", "p3", "p2", "p1"), repo.observeFeed().first().postIds())

        // 刷新首屏全是旧帖：较浅的 cursor_p3 不得覆盖已翻到的 cursor_p1。
        val afterRefresh = repo.refresh()

        assertEquals(listOf("p4", "p3", "p2", "p1"), afterRefresh.postIds())
        assertTrue(repo.hasMore())
        repo.loadMore()
        assertEquals(
            listOf("p4", "p3", "p2", "p1", "p0"),
            repo.observeFeed().first().postIds()
        )
        assertFalse(repo.hasMore())
        assertEquals(listOf(null, "cursor_p3", null, "cursor_p1"), remote.recordedCursors)
    }

    @Test
    fun refresh_whenAlreadyAtBottomWithoutNewPosts_keepsBottomAndDoesNotRefetchOldPages() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p3", "2026-12-24T12:00:00Z", "three"),
                        samplePost("p2", "2026-12-24T11:00:00Z", "two")
                    ),
                    nextMaxId = "cursor_p2",
                    hasMore = true
                ),
                "cursor_p2" to TimelinePage(
                    posts = listOf(samplePost("p1", "2026-12-24T10:00:00Z", "one")),
                    nextMaxId = null,
                    hasMore = false
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()
        repo.loadMore()
        assertFalse(repo.hasMore())

        // 首屏仍返回较浅游标与 hasMore=true，但旧状态已确认到底：不得复活翻页。
        val afterRefresh = repo.refresh()

        assertEquals(listOf("p3", "p2", "p1"), afterRefresh.postIds())
        assertFalse(repo.hasMore())
        repo.loadMore()
        assertEquals(listOf(null, "cursor_p2", null), remote.recordedCursors)
    }

    @Test
    fun refresh_withNewPosts_mergesByPostIdAndKeepsDeeperCursor() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p4", "2026-12-24T13:00:00Z", "four"),
                        samplePost("p3", "2026-12-24T12:00:00Z", "three")
                    ),
                    nextMaxId = "cursor_p3",
                    hasMore = true
                ),
                "cursor_p3" to TimelinePage(
                    posts = listOf(
                        samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "one")
                    ),
                    nextMaxId = "cursor_p1",
                    hasMore = true
                ),
                "cursor_p1" to TimelinePage(
                    posts = listOf(samplePost("p0", "2026-12-24T09:00:00Z", "zero")),
                    nextMaxId = null,
                    hasMore = false
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()
        repo.loadMore()

        // 正常刷新带来新帖 p6/p5，并在重叠处重复返回旧帖 p4；刷新游标 cursor_p4 比旧游标浅。
        remote.followingPages = remote.followingPages + (
            null to TimelinePage(
                posts = listOf(
                    samplePost("p6", "2026-12-24T15:00:00Z", "six"),
                    samplePost("p5", "2026-12-24T14:00:00Z", "five"),
                    samplePost("p4", "2026-12-24T13:00:00Z", "four-dup")
                ),
                nextMaxId = "cursor_p4",
                hasMore = true
            )
        )
        val merged = repo.refresh()

        assertEquals(listOf("p6", "p5", "p4", "p3", "p2", "p1"), merged.postIds())
        assertTrue(repo.hasMore())
        // 续翻仍从更深的 cursor_p1 继续，不跳过 p0，也不重复翻旧页。
        repo.loadMore()
        assertEquals(
            listOf("p6", "p5", "p4", "p3", "p2", "p1", "p0"),
            repo.observeFeed().first().postIds()
        )
        assertFalse(repo.hasMore())
        assertEquals(listOf(null, "cursor_p3", null, "cursor_p1"), remote.recordedCursors)
    }

    @Test
    fun refresh_withNewPostsBeyondFirstPage_adoptsRefreshCursorToFillGap() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p4", "2026-12-24T13:00:00Z", "four"),
                        samplePost("p3", "2026-12-24T12:00:00Z", "three")
                    ),
                    nextMaxId = "cursor_p3",
                    hasMore = true
                ),
                "cursor_p3" to TimelinePage(
                    posts = listOf(
                        samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "one")
                    ),
                    nextMaxId = "cursor_p1",
                    hasMore = true
                ),
                "cursor_p1" to TimelinePage(
                    posts = listOf(samplePost("p0", "2026-12-24T09:00:00Z", "zero")),
                    nextMaxId = null,
                    hasMore = false
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()
        repo.loadMore()

        // 新帖超过单页：首屏 p7/p6/p5 与旧顶部 p4 之间可能还有未加载的 p5b，必须从刷新游标继续。
        remote.followingPages = remote.followingPages + mapOf(
            null to TimelinePage(
                posts = listOf(
                    samplePost("p7", "2026-12-24T17:00:00Z", "seven"),
                    samplePost("p6", "2026-12-24T16:00:00Z", "six"),
                    samplePost("p5", "2026-12-24T15:00:00Z", "five")
                ),
                nextMaxId = "cursor_p5",
                hasMore = true
            ),
            "cursor_p5" to TimelinePage(
                posts = listOf(
                    samplePost("p5b", "2026-12-24T14:00:00Z", "five-b"),
                    samplePost("p4", "2026-12-24T13:00:00Z", "four-dup"),
                    samplePost("p3", "2026-12-24T12:00:00Z", "three-dup")
                ),
                nextMaxId = "cursor_p3",
                hasMore = true
            )
        )
        val afterRefresh = repo.refresh()

        assertEquals(listOf("p7", "p6", "p5", "p4", "p3", "p2", "p1"), afterRefresh.postIds())
        repo.loadMore()
        assertEquals(
            listOf("p7", "p6", "p5", "p5b", "p4", "p3", "p2", "p1"),
            repo.observeFeed().first().postIds()
        )
        repo.loadMore()
        repo.loadMore()
        assertEquals(
            listOf("p7", "p6", "p5", "p5b", "p4", "p3", "p2", "p1", "p0"),
            repo.observeFeed().first().postIds()
        )
        assertEquals(
            listOf(null, "cursor_p3", null, "cursor_p5", "cursor_p3", "cursor_p1"),
            remote.recordedCursors
        )
    }

    @Test
    fun refresh_withOnlyNewFilteredAdPosts_keepsDeepCursorAndHasMore() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p4", "2026-12-24T13:00:00Z", "four"),
                        samplePost("p3", "2026-12-24T12:00:00Z", "three")
                    ),
                    nextMaxId = "cursor_p3",
                    hasMore = true
                ),
                "cursor_p3" to TimelinePage(
                    posts = listOf(
                        samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "one")
                    ),
                    nextMaxId = "cursor_p1",
                    hasMore = true
                ),
                "cursor_p1" to TimelinePage(
                    posts = listOf(samplePost("p0", "2026-12-24T09:00:00Z", "zero")),
                    nextMaxId = null,
                    hasMore = false
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()
        repo.loadMore()

        remote.followingPages = remote.followingPages + (
            null to TimelinePage(
                posts = listOf(
                    samplePost("ad2", "2026-12-24T16:00:00Z", "ad two").copy(isAdOrPromoted = true),
                    samplePost("ad1", "2026-12-24T15:00:00Z", "ad one").copy(isAdOrPromoted = true)
                ),
                nextMaxId = "cursor_ad",
                hasMore = true
            )
        )
        val refreshed = repo.refresh()

        // 首屏全是新广告，对可见流等于没有新帖：保留深游标 cursor_p1 与 hasMore。
        assertEquals(listOf("p4", "p3", "p2", "p1"), refreshed.postIds())
        assertTrue(repo.hasMore())
        repo.loadMore()
        assertEquals(
            listOf("p4", "p3", "p2", "p1", "p0"),
            repo.observeFeed().first().postIds()
        )
        assertFalse(repo.hasMore())
        assertEquals(listOf(null, "cursor_p3", null, "cursor_p1"), remote.recordedCursors)

        // 广告帖仍被合并保留，关闭广告屏蔽后可见（不丢数据）。
        repo.updateFilterConfig(FilterConfig(hideAds = false))
        assertEquals(
            listOf("ad2", "ad1", "p4", "p3", "p2", "p1", "p0"),
            repo.observeFeed().first().postIds()
        )
    }

    @Test
    fun loadMore_wholeFilteredAdPageAdvancesCursorAndKeepsHasMore() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p3", "2026-12-24T12:00:00Z", "three"),
                        samplePost("p2", "2026-12-24T11:00:00Z", "two")
                    ),
                    nextMaxId = "cursor_p2",
                    hasMore = true
                ),
                "cursor_p2" to TimelinePage(
                    posts = listOf(
                        samplePost("ad2", "2026-12-24T10:30:00Z", "ad two").copy(isAdOrPromoted = true),
                        samplePost("ad1", "2026-12-24T10:15:00Z", "ad one").copy(isAdOrPromoted = true)
                    ),
                    nextMaxId = "cursor_p1",
                    hasMore = true
                ),
                "cursor_p1" to TimelinePage(
                    posts = listOf(samplePost("p1", "2026-12-24T10:00:00Z", "one")),
                    nextMaxId = null,
                    hasMore = false
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()

        // 第二页整页是广告（可见流没有新 id），但服务端 hasMore=true 且游标前进，不能误判到底。
        repo.loadMore()
        assertEquals(listOf("p3", "p2"), repo.observeFeed().first().postIds())
        assertTrue(repo.hasMore())

        repo.loadMore()
        assertEquals(listOf("p3", "p2", "p1"), repo.observeFeed().first().postIds())
        assertFalse(repo.hasMore())
        assertEquals(listOf(null, "cursor_p2", "cursor_p1"), remote.recordedCursors)
    }

    @Test
    fun refresh_withNewPostsWhenOldTimelineIsAtBottom_keepsBottomWhenPageOverlapsOldRange() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p3", "2026-12-24T12:00:00Z", "three"),
                        samplePost("p2", "2026-12-24T11:00:00Z", "two")
                    ),
                    nextMaxId = "cursor_p2",
                    hasMore = true
                ),
                "cursor_p2" to TimelinePage(
                    posts = listOf(samplePost("p1", "2026-12-24T10:00:00Z", "one")),
                    nextMaxId = null,
                    hasMore = false
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()
        repo.loadMore()
        assertFalse(repo.hasMore())

        // 新帖 p4 与旧区间重叠（刷新页覆盖到旧底部 p1），已确认到底的状态不得被浅游标复活。
        remote.followingPages = remote.followingPages + (
            null to TimelinePage(
                posts = listOf(
                    samplePost("p4", "2026-12-24T13:00:00Z", "four"),
                    samplePost("p3", "2026-12-24T12:00:00Z", "three-dup"),
                    samplePost("p2", "2026-12-24T11:00:00Z", "two-dup"),
                    samplePost("p1", "2026-12-24T10:00:00Z", "one-dup")
                ),
                nextMaxId = "cursor_p1",
                hasMore = true
            )
        )
        val refreshed = repo.refresh()

        assertEquals(listOf("p4", "p3", "p2", "p1"), refreshed.postIds())
        assertFalse(repo.hasMore())
        repo.loadMore()
        assertEquals(listOf(null, "cursor_p2", null), remote.recordedCursors)
    }

    @Test
    fun refreshFailure_keepsLoadedPostsDeepCursorAndHasMore() = runTest {
        val remote = ScriptedTimelineRemoteSource { maxId, callIndex ->
            if (maxId == null && callIndex > 0) throw java.io.IOException("refresh boom")
            when (maxId) {
                null -> TimelinePage(
                    posts = listOf(
                        samplePost("p4", "2026-12-24T13:00:00Z", "four"),
                        samplePost("p3", "2026-12-24T12:00:00Z", "three")
                    ),
                    nextMaxId = "cursor_p3",
                    hasMore = true
                )
                "cursor_p3" -> TimelinePage(
                    posts = listOf(
                        samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "one")
                    ),
                    nextMaxId = "cursor_p1",
                    hasMore = true
                )
                "cursor_p1" -> TimelinePage(
                    posts = listOf(samplePost("p0", "2026-12-24T09:00:00Z", "zero")),
                    nextMaxId = null,
                    hasMore = false
                )
                else -> TimelinePage(emptyList())
            }
        }
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()
        repo.loadMore()

        var failed = false
        try {
            repo.refresh()
        } catch (expected: java.io.IOException) {
            failed = true
        }
        assertTrue(failed)

        // 失败刷新不得清空已加载帖子、深游标或 hasMore。
        assertEquals(listOf("p4", "p3", "p2", "p1"), repo.observeFeed().first().postIds())
        assertTrue(repo.hasMore())
        repo.loadMore()
        assertEquals(
            listOf("p4", "p3", "p2", "p1", "p0"),
            repo.observeFeed().first().postIds()
        )
        assertFalse(repo.hasMore())
        assertEquals(listOf(null, "cursor_p3", null, "cursor_p1"), remote.recordedCursors)
    }

    @Test
    fun loadMoreFailure_keepsExistingCursorAndHasMoreForRetry() = runTest {
        var failOnce = true
        val remote = ScriptedTimelineRemoteSource { maxId, _ ->
            when (maxId) {
                null -> TimelinePage(
                    posts = listOf(
                        samplePost("p3", "2026-12-24T12:00:00Z", "three"),
                        samplePost("p2", "2026-12-24T11:00:00Z", "two")
                    ),
                    nextMaxId = "cursor_p2",
                    hasMore = true
                )
                "cursor_p2" -> {
                    if (failOnce) {
                        failOnce = false
                        throw java.io.IOException("load more boom")
                    }
                    TimelinePage(
                        posts = listOf(samplePost("p1", "2026-12-24T10:00:00Z", "one")),
                        nextMaxId = null,
                        hasMore = false
                    )
                }
                else -> TimelinePage(emptyList())
            }
        }
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()

        var failed = false
        try {
            repo.loadMore()
        } catch (expected: java.io.IOException) {
            failed = true
        }
        assertTrue(failed)
        assertEquals(listOf("p3", "p2"), repo.observeFeed().first().postIds())
        assertTrue(repo.hasMore())

        // 重试仍从原游标 cursor_p2 继续。
        repo.loadMore()
        assertEquals(
            listOf("p3", "p2", "p1"),
            repo.observeFeed().first().postIds()
        )
        assertFalse(repo.hasMore())
        assertEquals(listOf(null, "cursor_p2", "cursor_p2"), remote.recordedCursors)
    }

    @Test
    fun cancellationOfRefreshAndLoadMoreLeavesStateUntouched() = runTest {
        val refreshStarted = CompletableDeferred<Unit>()
        val refreshGate = CompletableDeferred<Unit>()
        val loadMoreStarted = CompletableDeferred<Unit>()
        val loadMoreGate = CompletableDeferred<Unit>()
        val remote = ScriptedTimelineRemoteSource { maxId, callIndex ->
            when (maxId) {
                null -> if (callIndex == 0) {
                    TimelinePage(
                        posts = listOf(
                            samplePost("p4", "2026-12-24T13:00:00Z", "four"),
                            samplePost("p3", "2026-12-24T12:00:00Z", "three")
                        ),
                        nextMaxId = "cursor_p3",
                        hasMore = true
                    )
                } else {
                    refreshStarted.complete(Unit)
                    refreshGate.await()
                    TimelinePage(
                        posts = listOf(samplePost("pNew", "2026-12-24T15:00:00Z", "new")),
                        nextMaxId = null,
                        hasMore = false
                    )
                }
                "cursor_p3" -> {
                    if (!loadMoreStarted.isCompleted) {
                        loadMoreStarted.complete(Unit)
                        loadMoreGate.await()
                    }
                    TimelinePage(
                        posts = listOf(
                            samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                            samplePost("p1", "2026-12-24T10:00:00Z", "one")
                        ),
                        nextMaxId = "cursor_p1",
                        hasMore = true
                    )
                }
                else -> TimelinePage(emptyList())
            }
        }
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()

        val refreshJob = async { repo.refresh() }
        refreshStarted.await()
        refreshJob.cancel()
        try {
            refreshJob.await()
            fail("expected CancellationException from refresh")
        } catch (expected: CancellationException) {
            // 取消原样抛出，不落任何半成品状态。
        }
        assertEquals(listOf("p4", "p3"), repo.observeFeed().first().postIds())
        assertTrue(repo.hasMore())

        val loadMoreJob = async { repo.loadMore() }
        loadMoreStarted.await()
        loadMoreJob.cancel()
        try {
            loadMoreJob.await()
            fail("expected CancellationException from loadMore")
        } catch (expected: CancellationException) {
            // 同上：取消不得推进游标或污染帖子集合。
        }
        assertEquals(listOf("p4", "p3"), repo.observeFeed().first().postIds())
        assertTrue(repo.hasMore())

        // 取消后旧游标仍可用，下一次 loadMore 正常前进。
        repo.loadMore()
        assertEquals(
            listOf("p4", "p3", "p2", "p1"),
            repo.observeFeed().first().postIds()
        )
        assertEquals(
            listOf(null, null, "cursor_p3", "cursor_p3"),
            remote.recordedCursors
        )
    }

    @Test
    fun updateFilterConfig_immediatelyHidesMatchingPostsInObservedFeed() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p2", "2026-12-24T11:00:00Z", "Kotlin compose tips"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "Sponsored promo noise")
                    )
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()

        val initialIds = repo.observeFeed().first().filterIsInstance<FeedItem.Post>().map { it.post.id }
        assertEquals(listOf("p2", "p1"), initialIds)

        repo.updateFilterConfig(
            FilterConfig(keywords = listOf(KeywordRule(text = "promo")))
        )

        val filteredIds = repo.observeFeed().first().filterIsInstance<FeedItem.Post>().map { it.post.id }
        assertEquals(listOf("p2"), filteredIds)
    }

    @Test
    fun refresh_injectsLastReadDividerAboveLastReadPostWhenNewerPostsExist() = runTest {
        val store = FakeReadPositionStore().apply {
            saveLastReadPostId("g1", "p2")
        }
        val remote = FakeTimelineRemoteSource(
            groupPages = mapOf(
                "g1" to mapOf(
                    null to TimelinePage(
                        posts = listOf(
                            samplePost("p3", "2026-12-24T12:00:00Z", "new"),
                            samplePost("p2", "2026-12-24T11:00:00Z", "last read"),
                            samplePost("p1", "2026-12-24T10:00:00Z", "older")
                        )
                    )
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), store)

        val items = repo.refresh(groupId = "g1")

        assertEquals(4, items.size)
        assertEquals("p3", (items[0] as FeedItem.Post).post.id)
        val divider = items[1] as FeedItem.LastReadDivider
        assertEquals("g1", divider.groupId)
        assertEquals("p2", divider.lastReadPostId)
        assertEquals("已刷到上次看过的位置", divider.label)
        assertEquals("p2", (items[2] as FeedItem.Post).post.id)
        assertEquals("p1", (items[3] as FeedItem.Post).post.id)

        repo.clearReadPosition("g1")
        val afterClear = repo.observeFeed("g1").first()
        assertTrue(afterClear.none { it is FeedItem.LastReadDivider })
    }

    @Test
    fun clearReadPositionDuringRefresh_clearsPendingReadPosition() = runTest {
        // NB-6a：浏览中静默保存的 pendingReadPostId 若不在 clear 时同步清空，
        // 在途 refresh 提交时会把它当作 lastRead 复活分隔条。
        val gate = CompletableDeferred<Unit>()
        fun page() = TimelinePage(
            posts = listOf(
                samplePost("p3", "2026-12-24T12:00:00Z", "new"),
                samplePost("p2", "2026-12-24T11:00:00Z", "middle"),
                samplePost("p1", "2026-12-24T10:00:00Z", "last read")
            )
        )
        val remote = ScriptedTimelineRemoteSource { _, callIndex ->
            if (callIndex == 0) {
                page()
            } else {
                gate.await()
                page()
            }
        }
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()
        repo.saveReadPosition(postId = "p1")

        val refreshing = async { repo.refresh() }
        yield()
        runCurrent()
        // refresh 在途（挂在门禁页上）时清读位：pending 必须同步清空。
        repo.clearReadPosition()
        gate.complete(Unit)

        val items = refreshing.await()
        assertTrue(items.none { it is FeedItem.LastReadDivider })
        assertEquals(listOf("p3", "p2", "p1"), items.filterIsInstance<FeedItem.Post>().map { it.post.id })
    }

    @Test
    fun loadMore_doesNotFetchAfterPageReportsNoMore() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(samplePost("p3", "2026-12-24T12:00:00Z", "three")),
                    nextMaxId = "cursor_1",
                    hasMore = true
                ),
                "cursor_1" to TimelinePage(
                    posts = listOf(samplePost("p2", "2026-12-24T11:00:00Z", "two")),
                    nextMaxId = "cursor_should_not_be_used",
                    hasMore = false
                ),
                "cursor_should_not_be_used" to TimelinePage(
                    posts = listOf(samplePost("p1", "2026-12-24T10:00:00Z", "one")),
                    nextMaxId = null,
                    hasMore = false
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())

        repo.refresh()
        repo.loadMore()
        val items = repo.loadMore()

        assertEquals(
            listOf("p3", "p2"),
            items.filterIsInstance<FeedItem.Post>().map { it.post.id }
        )
        assertEquals(listOf<String?>(null, "cursor_1"), remote.recordedCursors)
    }

    @Test
    fun refresh_staleResponseDoesNotOverwriteNewerRefresh() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val remote = ScriptedTimelineRemoteSource { _, callIndex ->
            if (callIndex == 0) {
                firstStarted.complete(Unit)
                releaseFirst.await()
                TimelinePage(
                    posts = listOf(samplePost("old", "2026-12-24T10:00:00Z", "old")),
                    nextMaxId = null
                )
            } else {
                TimelinePage(
                    posts = listOf(samplePost("new", "2026-12-24T12:00:00Z", "new")),
                    nextMaxId = null
                )
            }
        }
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())

        val firstRefresh = async { repo.refresh() }
        firstStarted.await()
        repo.refresh()
        releaseFirst.complete(Unit)
        val staleResult = firstRefresh.await()

        val observedIds = repo.observeFeed().first()
            .filterIsInstance<FeedItem.Post>()
            .map { it.post.id }
        val staleResultIds = staleResult
            .filterIsInstance<FeedItem.Post>()
            .map { it.post.id }
        assertEquals(listOf("new"), observedIds)
        assertEquals(listOf("new"), staleResultIds)
    }

    @Test
    fun refresh_preservesMarkReadMadeWhileRequestIsInFlight() = runTest {
        val requestStarted = CompletableDeferred<Unit>()
        val releaseRequest = CompletableDeferred<Unit>()
        val remote = ScriptedTimelineRemoteSource { _, _ ->
            requestStarted.complete(Unit)
            releaseRequest.await()
            TimelinePage(
                posts = listOf(
                    samplePost("p3", "2026-12-24T12:00:00Z", "three"),
                    samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                    samplePost("p1", "2026-12-24T10:00:00Z", "one")
                ),
                nextMaxId = null
            )
        }
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())

        val refreshJob = async { repo.refresh() }
        requestStarted.await()
        repo.markRead(postId = "p2")
        releaseRequest.complete(Unit)
        refreshJob.await()

        val items = repo.observeFeed().first()
        val divider = items.filterIsInstance<FeedItem.LastReadDivider>().single()
        assertEquals("p2", divider.lastReadPostId)
        assertEquals(
            listOf("p3", "p2", "p1"),
            items.filterIsInstance<FeedItem.Post>().map { it.post.id }
        )
    }

    @Test
    fun loadMore_concurrentCallsAreSerializedWithoutDuplicatePageFetches() = runTest {
        val firstPageStarted = CompletableDeferred<Unit>()
        val releaseFirstPage = CompletableDeferred<Unit>()
        val secondPageStarted = CompletableDeferred<Unit>()
        val remote = ScriptedTimelineRemoteSource { maxId, _ ->
            when (maxId) {
                null -> TimelinePage(
                    posts = listOf(samplePost("p4", "2026-12-24T13:00:00Z", "four")),
                    nextMaxId = "cursor_1",
                    hasMore = true
                )
                "cursor_1" -> {
                    firstPageStarted.complete(Unit)
                    releaseFirstPage.await()
                    TimelinePage(
                        posts = listOf(samplePost("p3", "2026-12-24T12:00:00Z", "three")),
                        nextMaxId = "cursor_2",
                        hasMore = true
                    )
                }
                "cursor_2" -> {
                    secondPageStarted.complete(Unit)
                    TimelinePage(
                        posts = listOf(samplePost("p2", "2026-12-24T11:00:00Z", "two")),
                        nextMaxId = null,
                        hasMore = false
                    )
                }
                else -> TimelinePage(posts = emptyList())
            }
        }
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()

        val firstLoadMore = async { repo.loadMore() }
        firstPageStarted.await()
        val secondLoadMore = async { repo.loadMore() }
        yield()
        assertFalse(secondPageStarted.isCompleted)
        releaseFirstPage.complete(Unit)
        firstLoadMore.await()
        secondLoadMore.await()

        val postIds = repo.observeFeed().first()
            .filterIsInstance<FeedItem.Post>()
            .map { it.post.id }
        assertEquals(listOf("p4", "p3", "p2"), postIds)
        assertEquals(listOf<String?>(null, "cursor_1", "cursor_2"), remote.recordedCursors)
    }

    @Test
    fun fetchGroups_delegatesToRemoteSource() = runTest {
        val expected = listOf(FeedGroup("g1", "Tech"), FeedGroup("g2", "Special", isSystem = true))
        val remote = FakeTimelineRemoteSource(groups = expected)
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())

        assertEquals(expected, repo.fetchGroups())
    }

    @Test
    fun refresh_withOverlap_createsRefreshBoundaryWithoutGap() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p3", "2026-12-24T12:00:00Z", "three"),
                        samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "one")
                    ),
                    nextMaxId = "cursor_p1",
                    hasMore = true
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()

        // 刷新首屏 p5/p4 为新帖，并重复返回旧顶部 p3：新旧内容重叠，不存在空档。
        remote.followingPages = remote.followingPages + (
            null to TimelinePage(
                posts = listOf(
                    samplePost("p5", "2026-12-24T14:00:00Z", "five"),
                    samplePost("p4", "2026-12-24T13:00:00Z", "four"),
                    samplePost("p3", "2026-12-24T12:00:00Z", "three-dup")
                ),
                nextMaxId = "cursor_p3",
                hasMore = true
            )
        )
        val items = repo.refresh()

        assertFalse(repo.hasGap())
        assertTrue(repo.hasRefreshBoundary())
        assertEquals("p3", repo.refreshBoundaryPostId())
        val boundaryIndex = items.indexOfFirst { it is FeedItem.RefreshBoundary }
        assertTrue(boundaryIndex > 0)
        val boundary = items[boundaryIndex] as FeedItem.RefreshBoundary
        assertEquals("p3", boundary.anchorPostId)
        assertEquals("上次刷到这里", boundary.label)
        assertEquals("p3", (items[boundaryIndex + 1] as FeedItem.Post).post.id)
        assertTrue(items.none { it is FeedItem.GapPrompt })
        assertEquals(listOf("p5", "p4", "p3", "p2", "p1"), items.postIds())
    }

    @Test
    fun refresh_withoutOverlap_marksGapPendingAndShowsGapPrompt_untilLoadMoreCoversBoundary() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p3", "2026-12-24T12:00:00Z", "three"),
                        samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "one")
                    ),
                    nextMaxId = "cursor_p1",
                    hasMore = true
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()

        // 刷新首屏全比旧顶部 p3 新：无重叠，且刷新游标仍指向未加载区 → 存在空档。
        remote.followingPages = mapOf(
            null to TimelinePage(
                posts = listOf(
                    samplePost("p6", "2026-12-24T15:00:00Z", "six"),
                    samplePost("p5", "2026-12-24T14:00:00Z", "five"),
                    samplePost("p4", "2026-12-24T13:00:00Z", "four")
                ),
                nextMaxId = "cursor_p4",
                hasMore = true
            ),
            "cursor_p4" to TimelinePage(
                posts = listOf(
                    samplePost("p3", "2026-12-24T12:00:00Z", "three-dup"),
                    samplePost("p2", "2026-12-24T11:00:00Z", "two-dup"),
                    samplePost("p1", "2026-12-24T10:00:00Z", "one-dup")
                ),
                nextMaxId = null,
                hasMore = false
            )
        )
        val items = repo.refresh()

        assertTrue(repo.hasGap())
        assertTrue(repo.hasRefreshBoundary())
        assertEquals("p3", repo.refreshBoundaryPostId())
        val gapIndex = items.indexOfFirst { it is FeedItem.GapPrompt }
        assertTrue(gapIndex > 0)
        val gap = items[gapIndex] as FeedItem.GapPrompt
        assertEquals("p3", gap.anchorPostId)
        assertEquals("中间仍有未加载微博 · 点此补齐", gap.label)
        assertEquals("p3", (items[gapIndex + 1] as FeedItem.Post).post.id)
        assertTrue(items.none { it is FeedItem.RefreshBoundary })
        assertEquals(listOf("p6", "p5", "p4", "p3", "p2", "p1"), items.postIds())

        // 继续翻页覆盖到边界帖 p3 后，gap 清理并回到普通「上次刷到这里」分隔。
        val afterLoadMore = repo.loadMore()
        assertFalse(repo.hasGap())
        assertTrue(afterLoadMore.none { it is FeedItem.GapPrompt })
        val boundary = afterLoadMore.filterIsInstance<FeedItem.RefreshBoundary>().single()
        assertEquals("p3", boundary.anchorPostId)
        assertEquals(listOf("p6", "p5", "p4", "p3", "p2", "p1"), afterLoadMore.postIds())
    }

    @Test
    fun loadMore_cursorExhaustedWithoutReachingBoundary_clearsGapPending() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p3", "2026-12-24T12:00:00Z", "three"),
                        samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "one")
                    ),
                    nextMaxId = "cursor_p1",
                    hasMore = true
                )
            )
        )
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), FakeReadPositionStore())
        repo.refresh()

        remote.followingPages = remote.followingPages + mapOf(
            null to TimelinePage(
                posts = listOf(
                    samplePost("p6", "2026-12-24T15:00:00Z", "six"),
                    samplePost("p5", "2026-12-24T14:00:00Z", "five"),
                    samplePost("p4", "2026-12-24T13:00:00Z", "four")
                ),
                nextMaxId = "cursor_p4",
                hasMore = true
            ),
            "cursor_p4" to TimelinePage(
                posts = listOf(samplePost("p4b", "2026-12-24T13:30:00Z", "four-b")),
                nextMaxId = null,
                hasMore = false
            )
        )
        repo.refresh()
        assertTrue(repo.hasGap())

        repo.loadMore()

        // 游标耗尽（hasMore=false）即不再有空档可补：gap 清理，边界分隔仍保留。
        assertFalse(repo.hasGap())
        assertTrue(repo.hasRefreshBoundary())
        assertTrue(repo.observeFeed().first().none { it is FeedItem.GapPrompt })
    }

    @Test
    fun refreshBoundary_doesNotDuplicateLastReadDividerAtSamePosition() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p3", "2026-12-24T12:00:00Z", "three"),
                        samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "one")
                    ),
                    nextMaxId = "cursor_p1",
                    hasMore = true
                )
            )
        )
        val store = FakeReadPositionStore().apply { saveLastReadPostId("following", "p3") }
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), store)
        repo.refresh()

        // 刷新边界与上次阅读位置都指向旧顶部 p3：同位置只保留一条边界提示。
        remote.followingPages = remote.followingPages + (
            null to TimelinePage(
                posts = listOf(
                    samplePost("p5", "2026-12-24T14:00:00Z", "five"),
                    samplePost("p4", "2026-12-24T13:00:00Z", "four"),
                    samplePost("p3", "2026-12-24T12:00:00Z", "three-dup")
                ),
                nextMaxId = "cursor_p3",
                hasMore = true
            )
        )
        val items = repo.refresh()

        assertEquals(1, items.count { it is FeedItem.RefreshBoundary })
        assertEquals(0, items.count { it is FeedItem.LastReadDivider })
        assertEquals(listOf("p5", "p4", "p3", "p2", "p1"), items.postIds())
    }

    @Test
    fun refreshBoundary_keepsLastReadDividerWhenPositionsDiffer() = runTest {
        val remote = FakeTimelineRemoteSource(
            followingPages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        samplePost("p3", "2026-12-24T12:00:00Z", "three"),
                        samplePost("p2", "2026-12-24T11:00:00Z", "two"),
                        samplePost("p1", "2026-12-24T10:00:00Z", "one")
                    ),
                    nextMaxId = "cursor_p1",
                    hasMore = true
                )
            )
        )
        val store = FakeReadPositionStore().apply { saveLastReadPostId("following", "p2") }
        val repo = FeedRepository(remote, FakePostFilterEvaluator(), store)
        repo.refresh()

        remote.followingPages = remote.followingPages + (
            null to TimelinePage(
                posts = listOf(
                    samplePost("p5", "2026-12-24T14:00:00Z", "five"),
                    samplePost("p4", "2026-12-24T13:00:00Z", "four"),
                    samplePost("p3", "2026-12-24T12:00:00Z", "three-dup")
                ),
                nextMaxId = "cursor_p3",
                hasMore = true
            )
        )
        val items = repo.refresh()

        // 边界在 p3 前、上次阅读分隔在 p2 前：两条都在，位置不同且不相邻冲突。
        assertEquals(1, items.count { it is FeedItem.RefreshBoundary })
        assertEquals(1, items.count { it is FeedItem.LastReadDivider })
        val boundaryIndex = items.indexOfFirst { it is FeedItem.RefreshBoundary }
        val lastReadIndex = items.indexOfFirst { it is FeedItem.LastReadDivider }
        assertTrue(boundaryIndex < lastReadIndex)
        assertEquals("p3", (items[boundaryIndex + 1] as FeedItem.Post).post.id)
        assertEquals("p2", (items[lastReadIndex + 1] as FeedItem.Post).post.id)
    }

    private fun samplePost(id: String, createdAt: String, text: String): RippoPost {
        return RippoPost(
            id = id,
            author = RippoUser(id = "u1", screenName = "Tester"),
            text = text,
            createdAt = createdAt
        )
    }

    private fun List<FeedItem>.postIds(): List<String> =
        filterIsInstance<FeedItem.Post>().map { it.post.id }

    private class ScriptedTimelineRemoteSource(
        private val onFetchFollowing: suspend (maxId: String?, callIndex: Int) -> TimelinePage
    ) : TimelineRemoteSource {
        val recordedCursors = mutableListOf<String?>()
        private var followingCallCount = 0

        override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
            val callIndex = followingCallCount++
            recordedCursors.add(maxId)
            return onFetchFollowing(maxId, callIndex)
        }

        override suspend fun fetchGroups(): List<FeedGroup> = emptyList()

        override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage {
            return fetchFollowing(maxId, count)
        }
    }

    private class FakeTimelineRemoteSource(
        var followingPages: Map<String?, TimelinePage> = emptyMap(),
        private val groupPages: Map<String, Map<String?, TimelinePage>> = emptyMap(),
        private val groups: List<FeedGroup> = emptyList()
    ) : TimelineRemoteSource {
        val recordedCursors = mutableListOf<String?>()

        override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
            recordedCursors.add(maxId)
            return followingPages[maxId] ?: TimelinePage(emptyList())
        }

        override suspend fun fetchGroups(): List<FeedGroup> = groups

        override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage {
            recordedCursors.add(maxId)
            return groupPages[groupId]?.get(maxId) ?: TimelinePage(emptyList())
        }
    }

    private class FakePostFilterEvaluator : PostFilterEvaluator {
        override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean {
            if (config.hideAds && post.isAdOrPromoted) return true
            return config.keywords.any { rule ->
                rule.enabled && post.text.contains(rule.text, ignoreCase = true)
            }
        }
    }

    private class FakeReadPositionStore : ReadPositionStore {
        private val store = mutableMapOf<String, String>()

        override suspend fun saveLastReadPostId(groupId: String, postId: String) {
            store[groupId] = postId
        }

        override suspend fun getLastReadPostId(groupId: String): String? = store[groupId]

        override suspend fun clearLastReadPostId(groupId: String) {
            store.remove(groupId)
        }
    }
}
