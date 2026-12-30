package dev.rippo.app.ui.viewmodel

import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.data.repo.FeedRepository
import dev.rippo.app.data.repo.PostFilterEvaluator
import dev.rippo.app.data.repo.ReadPositionStore
import dev.rippo.app.data.repo.TimelinePage
import dev.rippo.app.data.repo.TimelineRemoteSource
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.discover.HotSearchItem
import dev.rippo.app.ui.discover.SuperTopicItem
import dev.rippo.app.ui.message.CommentMessageItem
import dev.rippo.app.ui.message.LikeMessageItem
import dev.rippo.app.ui.message.MentionMessageItem
import dev.rippo.app.ui.message.MessageCategory
import dev.rippo.app.ui.message.MessageUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
class Wave5RuntimeVmTest {

    private val testDispatcher = StandardTestDispatcher()

    @get:Rule
    val mainDispatcherRule: TestWatcher = Wave5MainDispatcherRule(testDispatcher)

    // ---- FeedViewModel: autoRefreshOnLaunch / autoRefreshOnGroupSwitch / resolvePinnedGroups ----

    @Test
    fun autoRefreshOnLaunch_true_refreshesEvenWithWarmCache() = runTest(testDispatcher) {
        val remote = FakeRemote(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to TimelinePage(listOf(samplePost("p1", "cached")))
            )
        )
        val repository = FeedRepository(remote, NoOpFilter(), InMemoryReadPos())
        repository.refresh("following")
        val requestsBefore = remote.firstPageRequests["following"] ?: 0

        remote.pages = mapOf(
            "following" to TimelinePage(listOf(samplePost("p2", "fresh")))
        )
        val vm = FeedViewModel(
            repository = repository,
            autoRefreshOnLaunchProvider = { true }
        )
        advanceUntilIdle()

        assertEquals(requestsBefore + 1, remote.firstPageRequests["following"])
        // V5 游标保位：刷新合并保留缓存旧帖 p1，新帖 p2 置顶，不丢已加载内容。
        assertEquals(listOf("p2", "p1"), vm.state.value.items.postIds())
    }

    @Test
    fun autoRefreshOnLaunch_false_reusesWarmCacheWithoutNetworkRefresh() = runTest(testDispatcher) {
        val remote = FakeRemote(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to TimelinePage(listOf(samplePost("p1", "cached")))
            )
        )
        val repository = FeedRepository(remote, NoOpFilter(), InMemoryReadPos())
        repository.refresh("following")
        val requestsBefore = remote.firstPageRequests["following"] ?: 0

        remote.pages = mapOf(
            "following" to TimelinePage(listOf(samplePost("p2", "fresh")))
        )
        val vm = FeedViewModel(
            repository = repository,
            autoRefreshOnLaunchProvider = { false }
        )
        advanceUntilIdle()

        assertEquals(requestsBefore, remote.firstPageRequests["following"])
        assertEquals(listOf("p1"), vm.state.value.items.postIds())
    }

    @Test
    fun autoRefreshOnLaunch_false_stillLoadsWhenCacheIsEmpty() = runTest(testDispatcher) {
        val remote = FakeRemote(
            groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
            pages = mapOf(
                "following" to TimelinePage(listOf(samplePost("p1", "cold")))
            )
        )
        val repository = FeedRepository(remote, NoOpFilter(), InMemoryReadPos())

        val vm = FeedViewModel(
            repository = repository,
            autoRefreshOnLaunchProvider = { false }
        )
        advanceUntilIdle()

        assertEquals(1, remote.firstPageRequests["following"])
        assertEquals(listOf("p1"), vm.state.value.items.postIds())
    }

    @Test
    fun autoRefreshOnGroupSwitch_true_refreshesCachedGroup() = runTest(testDispatcher) {
        val remote = FakeRemote(
            groups = listOf(
                FeedGroup("following", "全部关注", isSystem = true),
                FeedGroup("g_tech", "科技")
            ),
            pages = mapOf(
                "following" to TimelinePage(listOf(samplePost("p_home", "home"))),
                "g_tech" to TimelinePage(listOf(samplePost("p_tech", "tech")))
            )
        )
        val vm = FeedViewModel(
            repository = FeedRepository(remote, NoOpFilter(), InMemoryReadPos()),
            autoRefreshOnLaunchProvider = { true },
            autoRefreshOnGroupSwitchProvider = { true }
        )
        advanceUntilIdle()
        val homeRequestsBefore = remote.firstPageRequests["following"] ?: 0

        vm.selectGroup("g_tech")
        advanceUntilIdle()
        assertEquals(1, remote.firstPageRequests["g_tech"])

        vm.selectGroup("following")
        advanceUntilIdle()
        assertEquals(homeRequestsBefore + 1, remote.firstPageRequests["following"])
    }

    @Test
    fun autoRefreshOnGroupSwitch_false_skipsRefreshOnCachedGroup() = runTest(testDispatcher) {
        val remote = FakeRemote(
            groups = listOf(
                FeedGroup("following", "全部关注", isSystem = true),
                FeedGroup("g_tech", "科技")
            ),
            pages = mapOf(
                "following" to TimelinePage(listOf(samplePost("p_home", "home"))),
                "g_tech" to TimelinePage(listOf(samplePost("p_tech", "tech")))
            )
        )
        val vm = FeedViewModel(
            repository = FeedRepository(remote, NoOpFilter(), InMemoryReadPos()),
            autoRefreshOnLaunchProvider = { true },
            autoRefreshOnGroupSwitchProvider = { false }
        )
        advanceUntilIdle()
        val homeRequestsBefore = remote.firstPageRequests["following"] ?: 0

        vm.selectGroup("g_tech")
        advanceUntilIdle()
        assertEquals(1, remote.firstPageRequests["g_tech"])

        vm.selectGroup("following")
        advanceUntilIdle()
        assertEquals(homeRequestsBefore, remote.firstPageRequests["following"])
        assertEquals(listOf("p_home"), vm.state.value.items.postIds())

        vm.selectGroup("g_tech")
        advanceUntilIdle()
        assertEquals(1, remote.firstPageRequests["g_tech"])
        assertEquals(listOf("p_tech"), vm.state.value.items.postIds())
    }

    @Test
    fun resolvePinnedGroups_preservesOrderDedupsSkipsFollowingAndKeepsPlaceholders() =
        runTest(testDispatcher) {
            val remote = FakeRemote(
                groups = listOf(
                    FeedGroup("following", "全部关注", isSystem = true),
                    FeedGroup("g_friends", "好友圈"),
                    FeedGroup("g_dev", "开发")
                ),
                pages = mapOf("following" to TimelinePage(emptyList()))
            )
            val vm = FeedViewModel(FeedRepository(remote, NoOpFilter(), InMemoryReadPos()))
            advanceUntilIdle()

            val resolved = vm.resolvePinnedGroups(
                listOf(" ", "following", "g_dev", "g_friends", "g_dev", "g_offline")
            )
            assertEquals(listOf("g_dev", "g_friends", "g_offline"), resolved.map { it.id })
            assertEquals(listOf("开发", "好友圈", "分组 g_offline"), resolved.map { it.title })
        }

    // ---- DiscoverViewModel: hideHotBlock / recordHotSearchHistory ----

    @Test
    fun discover_hideHotBlock_switchesToSuperTopicsAndBlocksHotTab() = runTest {
        val vm = DiscoverViewModel(
            dataSource = FakeDiscoverSource(),
            coroutineScope = this
        )
        runCurrent()
        assertEquals(DiscoverTab.HOT_SEARCH, vm.uiState.value.selectedTab)
        assertFalse(vm.uiState.value.hideHotBlock)

        vm.setHideHotBlock(true)
        assertTrue(vm.uiState.value.hideHotBlock)
        assertEquals(DiscoverTab.SUPER_TOPICS, vm.uiState.value.selectedTab)

        vm.selectTab(DiscoverTab.HOT_SEARCH)
        assertEquals(DiscoverTab.SUPER_TOPICS, vm.uiState.value.selectedTab)

        vm.setHideHotBlock(false)
        assertFalse(vm.uiState.value.hideHotBlock)
        vm.selectTab(DiscoverTab.HOT_SEARCH)
        assertEquals(DiscoverTab.HOT_SEARCH, vm.uiState.value.selectedTab)
    }

    @Test
    fun discover_hotSearchHistory_recordsRespectsToggleDedupsCapsAndClears() = runTest {
        val vm = DiscoverViewModel(
            dataSource = FakeDiscoverSource(),
            coroutineScope = this,
            initialRecordHotSearchHistory = true,
            maxHotSearchHistorySize = 3
        )
        runCurrent()

        vm.recordHotSearchItem("  词条A  ")
        vm.recordHotSearchItem("   ")
        vm.recordHotSearchItem("词条B")
        vm.recordHotSearchItem("词条C")
        vm.recordHotSearchItem("词条B")
        assertEquals(listOf("词条B", "词条C", "词条A"), vm.uiState.value.hotSearchHistory)

        vm.recordHotSearchItem("词条D")
        assertEquals(listOf("词条D", "词条B", "词条C"), vm.uiState.value.hotSearchHistory)

        vm.setRecordHotSearchHistory(false)
        vm.recordHotSearchItem("不应记录")
        assertEquals(listOf("词条D", "词条B", "词条C"), vm.uiState.value.hotSearchHistory)

        vm.clearHotSearchHistory()
        assertTrue(vm.uiState.value.hotSearchHistory.isEmpty())
    }

    // ---- MessageUiState: badge counts respect badgeReminderCategories ----

    @Test
    fun messageUiState_badgeCountsRespectReminderCategories() {
        val sender = RippoUser(id = "u1", screenName = "Tester")
        val state = MessageUiState(
            mentions = listOf(MentionMessageItem("m1", sender, "hi", "10:00", "p1", isUnread = true)),
            comments = listOf(CommentMessageItem("c1", sender, "nice", "src", "10:01", "p2", isUnread = true)),
            likes = listOf(LikeMessageItem("l1", sender, "src", "10:02", "p3", isUnread = true)),
            unreadCounts = MessageUnreadCounts(directMessages = 1, mentions = 3, comments = 2, likes = 4),
            badgeReminderCategories = setOf(MessageCategory.COMMENTS)
        )

        assertEquals(0, state.mentionBadgeCount)
        assertEquals(2, state.commentBadgeCount)
        assertEquals(0, state.likeBadgeCount)

        val fallbackState = MessageUiState(
            mentions = listOf(MentionMessageItem("m1", sender, "hi", "10:00", "p1", isUnread = true)),
            badgeReminderCategories = setOf(MessageCategory.MENTIONS)
        )
        assertEquals(1, fallbackState.mentionBadgeCount)
    }

    private fun samplePost(id: String, text: String): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u_$id", screenName = "用户$id"),
        text = text,
        createdAt = "2026-12-27T10:00:00Z"
    )

    private fun List<FeedItem>.postIds(): List<String> = mapNotNull { item ->
        (item as? FeedItem.Post)?.post?.id
    }

    private class FakeRemote(
        var groups: List<FeedGroup>,
        var pages: Map<String, TimelinePage>
    ) : TimelineRemoteSource {
        val firstPageRequests = mutableMapOf<String, Int>()

        override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage =
            fetchPage("following", maxId)

        override suspend fun fetchGroups(): List<FeedGroup> = groups

        override suspend fun fetchGroupTimeline(
            groupId: String,
            maxId: String?,
            count: Int
        ): TimelinePage = fetchPage(groupId, maxId)

        private fun fetchPage(groupId: String, maxId: String?): TimelinePage {
            if (maxId == null) {
                firstPageRequests[groupId] = (firstPageRequests[groupId] ?: 0) + 1
            }
            return pages[groupId] ?: TimelinePage(emptyList())
        }
    }

    private class NoOpFilter : PostFilterEvaluator {
        override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean = false
    }

    private class InMemoryReadPos : ReadPositionStore {
        private val map = mutableMapOf<String, String>()
        override suspend fun saveLastReadPostId(groupId: String, postId: String) {
            map[groupId] = postId
        }
        override suspend fun getLastReadPostId(groupId: String): String? = map[groupId]
        override suspend fun clearLastReadPostId(groupId: String) {
            map.remove(groupId)
        }
    }

    private class FakeDiscoverSource : DiscoverDataSource {
        override suspend fun loadHotSearches(): List<HotSearchItem> = listOf(
            HotSearchItem(rank = 1, title = "热搜一", heatText = "10万")
        )

        override suspend fun loadSuperTopics(): List<SuperTopicItem> = listOf(
            SuperTopicItem(id = "st1", name = "Kotlin 超话", level = 5)
        )

        override suspend fun checkInSuperTopic(topicId: String) = Unit
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class Wave5MainDispatcherRule(
    private val dispatcher: TestDispatcher
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
