package dev.rippo.app

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.data.repo.FeedRepository
import dev.rippo.app.data.repo.PostFilterEvaluator
import dev.rippo.app.data.repo.ReadPositionStore
import dev.rippo.app.data.repo.TimelinePage
import dev.rippo.app.data.repo.TimelineRemoteSource
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.viewmodel.FeedUiState
import dev.rippo.app.ui.viewmodel.FeedViewModel
import dev.rippo.app.ui.viewmodel.ProfileAccountDetails
import dev.rippo.app.ui.viewmodel.ProfileDataSource
import dev.rippo.app.ui.viewmodel.ProfileFavoritesResult
import dev.rippo.app.ui.viewmodel.ProfileLocalItems
import dev.rippo.app.ui.viewmodel.ProfileLocalStore
import dev.rippo.app.ui.viewmodel.ProfileSnapshot
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FeedRefreshTopAnchorTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun refresh_doesNotBumpScrollToTopRequestId_andDeliversPrependedItemsAtomically() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        var callCount = 0
        val remote = object : TimelineRemoteSource {
            override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
                callCount += 1
                return if (callCount == 1) {
                    TimelinePage(
                        posts = listOf(
                            samplePost("old_2", "2026-12-30T10:02:00Z"),
                            samplePost("old_1", "2026-12-30T10:01:00Z"),
                        ),
                        nextMaxId = "c_old",
                        hasMore = true,
                    )
                } else {
                    gate.await()
                    TimelinePage(
                        posts = listOf(
                            samplePost("new_2", "2026-12-30T10:12:00Z"),
                            samplePost("new_1", "2026-12-30T10:11:00Z"),
                            samplePost("old_2", "2026-12-30T10:02:00Z"),
                        ),
                        nextMaxId = "c_new",
                        hasMore = true,
                    )
                }
            }

            override suspend fun fetchGroups(): List<FeedGroup> = listOf(
                FeedGroup(FeedRepository.FOLLOWING_GROUP_ID, "全部关注", isSystem = true)
            )

            override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage =
                fetchFollowing(maxId, count)
        }
        val repo = FeedRepository(remote, NoOpFilterEvaluator, InMemoryReadPosStore())
        val vm = FeedViewModel(repository = repo, autoRefreshOnLaunchProvider = { true })
        advanceUntilIdle()

        assertEquals(0L, vm.state.value.scrollToTopRequestId)
        assertEquals(listOf("old_2", "old_1"), vm.state.value.items.postIds())

        val emissions = mutableListOf<FeedUiState>()
        val collectJob = launch { vm.state.collect { emissions.add(it) } }
        advanceUntilIdle()

        vm.refresh()
        advanceUntilIdle()
        // 刷新进行中允许 repo 先写 stateFlow 的中间态：observeGroup 必须抑制覆盖。
        assertTrue(vm.state.value.isRefreshing)

        gate.complete(Unit)
        advanceUntilIdle()
        collectJob.cancel()

        assertFalse(vm.state.value.isRefreshing)
        assertEquals(
            "普通 refresh() 完成不得再递增 scrollToTopRequestId（避免与 refreshRequestId 双重 animateScrollToItem）",
            0L,
            vm.state.value.scrollToTopRequestId,
        )
        assertEquals(
            listOf("new_2", "new_1", "old_2", "old_1"),
            vm.state.value.items.postIds(),
        )
        val leakedWhileRefreshing = emissions.any { state ->
            state.isRefreshing && state.items.postIds().any { it.startsWith("new_") }
        }
        assertFalse(
            "isRefreshing=true 期间不得提前推送前置新微博（防止 LazyColumn key 锚定旧顶项滞留多帧）",
            leakedWhileRefreshing,
        )
    }

    @Test
    fun refreshGroupsPage_whenBlank_fallsBackToFirstNonFollowingOrFollowing() = runTest(testDispatcher) {
        val requestedGroups = mutableListOf<String>()
        val remoteWithCustom = object : TimelineRemoteSource {
            override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
                requestedGroups += FeedRepository.FOLLOWING_GROUP_ID
                return TimelinePage(emptyList())
            }

            override suspend fun fetchGroups(): List<FeedGroup> = listOf(
                FeedGroup(FeedRepository.FOLLOWING_GROUP_ID, "全部关注", isSystem = true),
                FeedGroup("g_tech", "科技"),
            )

            override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage {
                requestedGroups += groupId
                return TimelinePage(listOf(samplePost("gp_1", "2026-12-30T10:00:00Z")))
            }
        }
        val vm = FeedViewModel(
            repository = FeedRepository(remoteWithCustom, NoOpFilterEvaluator, InMemoryReadPosStore()),
            autoRefreshOnLaunchProvider = { false },
        )
        // groupsPageSelectedGroupId 尚为空（未等 loadGroupsSuspend 完成）
        assertEquals("", vm.state.value.groupsPageSelectedGroupId)
        vm.refreshGroupsPage()
        advanceUntilIdle()
        assertTrue(
            "空白 groupsPageSelectedGroupId 仍应回退到 following 或首个自定义分组发起刷新",
            requestedGroups.isNotEmpty(),
        )

        // 模拟仅存在 following 分组时空白回退
        val onlyFollowingRequested = mutableListOf<String>()
        val remoteOnlyFollowing = object : TimelineRemoteSource {
            override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
                onlyFollowingRequested += FeedRepository.FOLLOWING_GROUP_ID
                return TimelinePage(emptyList())
            }

            override suspend fun fetchGroups(): List<FeedGroup> = listOf(
                FeedGroup(FeedRepository.FOLLOWING_GROUP_ID, "全部关注", isSystem = true)
            )

            override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage =
                TimelinePage(emptyList())
        }
        val vm2 = FeedViewModel(
            repository = FeedRepository(remoteOnlyFollowing, NoOpFilterEvaluator, InMemoryReadPosStore()),
            autoRefreshOnLaunchProvider = { false },
        )
        vm2.refreshGroupsPage()
        advanceUntilIdle()
        assertTrue(onlyFollowingRequested.contains(FeedRepository.FOLLOWING_GROUP_ID))
    }

    @Test
    fun feedScreen_prependWithRefreshBoundary_staysAtTopWithoutJumping_andRemountKeepsScroll() {
        val oldPosts = (1..20).map { idx ->
            FeedItem.Post(samplePost("old_$idx", "2026-12-30T10:${(30 - idx).coerceAtLeast(0).toString().padStart(2, '0')}:00Z"))
        }
        val newPosts = (1..5).map { idx ->
            FeedItem.Post(samplePost("new_$idx", "2026-12-30T11:${(10 - idx).toString().padStart(2, '0')}:00Z"))
        }
        val refreshedItems = newPosts +
            FeedItem.RefreshBoundary(groupId = FeedRepository.FOLLOWING_GROUP_ID, anchorPostId = "old_1") +
            oldPosts

        var feedState by mutableStateOf(
            FeedUiState(
                groups = listOf(FeedGroup(FeedRepository.FOLLOWING_GROUP_ID, "全部关注", isSystem = true)),
                selectedGroupId = FeedRepository.FOLLOWING_GROUP_ID,
                items = oldPosts,
                refreshRequestId = 0L,
                isRefreshing = false,
            )
        )
        var showFeed by mutableStateOf(true)
        var listStateRef: LazyListState? = null
        val observedIndicesAfterRefresh = mutableListOf<Int>()

        composeRule.setContent {
            RippoTheme {
                val ls = remember { LazyListState() }
                listStateRef = ls
                if (showFeed) {
                    FeedScreen(
                        state = feedState,
                        externalListState = ls,
                        onRefresh = {},
                        onLoadMore = {},
                        onSelectGroup = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals(0, listStateRef!!.firstVisibleItemIndex)

        // 模拟顶部下拉刷新开始 -> 完成后原子带回 5 条新微博 + RefreshBoundary
        composeRule.runOnIdle {
            feedState = feedState.copy(isRefreshing = true, refreshRequestId = 1L)
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            feedState = feedState.copy(
                items = refreshedItems,
                isRefreshing = false,
                refreshRequestId = 1L,
            )
        }
        composeRule.runOnIdle { observedIndicesAfterRefresh += listStateRef!!.firstVisibleItemIndex }
        composeRule.waitForIdle()
        observedIndicesAfterRefresh += listStateRef!!.firstVisibleItemIndex

        assertTrue(
            "刷新落稳首帧与稳定帧都必须直接停在 index 0（无先跳到 old_1 再回顶）：$observedIndicesAfterRefresh",
            observedIndicesAfterRefresh.all { it == 0 },
        )

        // 退图不回顶回归：滚动到 index 9，卸载再重挂载必须保留原位置。
        composeRule.runOnIdle { runBlocking { listStateRef!!.scrollToItem(9, 48) } }
        composeRule.waitForIdle()
        val savedIndex = listStateRef!!.firstVisibleItemIndex
        val savedOffset = listStateRef!!.firstVisibleItemScrollOffset
        assertTrue(savedIndex > 0)

        composeRule.runOnIdle { showFeed = false }
        composeRule.waitForIdle()
        composeRule.runOnIdle { showFeed = true }
        composeRule.waitForIdle()

        assertEquals(savedIndex, listStateRef!!.firstVisibleItemIndex)
        assertEquals(savedOffset, listStateRef!!.firstVisibleItemScrollOffset)
    }

    @Test
    fun profileViewModel_refreshReloadsOnlyActiveHubTab() = runTest(testDispatcher) {
        val dataSource = CountingProfileDataSource()
        val vm = ProfileViewModel(
            dataSource = dataSource,
            localStore = EmptyProfileLocalStore(),
            coroutineScope = TestScope(testDispatcher),
        )
        advanceUntilIdle()
        assertEquals(1, dataSource.accountCalls)
        assertEquals(0, dataSource.myPostsCalls)
        assertEquals(0, dataSource.albumCalls)
        assertEquals(0, dataSource.favoritesCalls)
        assertEquals(0, dataSource.likesCalls)

        // ABOUT（默认无 sub-tab）：refresh 不触发任何子页请求
        vm.refresh(refreshActiveTab = true)
        advanceUntilIdle()
        assertEquals(2, dataSource.accountCalls)
        assertEquals(0, dataSource.myPostsCalls)

        // 切换到 POSTS：默认 refresh() 不重刷已加载子页（兼容 V64ProfileHubFixTest 契约）
        vm.loadMyPosts()
        advanceUntilIdle()
        assertEquals(1, dataSource.myPostsCalls)
        vm.refresh()
        advanceUntilIdle()
        assertEquals(1, dataSource.myPostsCalls)
        // 显式 refresh(refreshActiveTab = true)（底栏重击）重刷当前活动子页 POSTS
        vm.refresh(refreshActiveTab = true)
        advanceUntilIdle()
        assertEquals(2, dataSource.myPostsCalls)
        assertEquals(0, dataSource.favoritesCalls)

        // 切换到 ALBUM：refresh(refreshActiveTab = true) 重刷 album，不再刷 myPosts
        vm.loadAlbum()
        advanceUntilIdle()
        assertEquals(1, dataSource.albumCalls)
        vm.refresh(refreshActiveTab = true)
        advanceUntilIdle()
        assertEquals(2, dataSource.albumCalls)
        assertEquals(2, dataSource.myPostsCalls)

        // 切换到 FAVORITES：refresh(refreshActiveTab = true) 重刷 favorites
        vm.loadFavorites()
        advanceUntilIdle()
        assertEquals(1, dataSource.favoritesCalls)
        vm.refresh(refreshActiveTab = true)
        advanceUntilIdle()
        assertEquals(2, dataSource.favoritesCalls)

        // 切换到 LIKES：refresh(refreshActiveTab = true) 重刷 likes
        vm.loadLikes()
        advanceUntilIdle()
        assertEquals(1, dataSource.likesCalls)
        vm.refresh(refreshActiveTab = true)
        advanceUntilIdle()
        assertEquals(2, dataSource.likesCalls)
    }

    private fun List<FeedItem>.postIds(): List<String> =
        filterIsInstance<FeedItem.Post>().map { it.post.id }

    private fun samplePost(id: String, createdAt: String): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u_$id", screenName = "博主$id"),
        text = "测试微博 $id",
        createdAt = createdAt,
    )

    private object NoOpFilterEvaluator : PostFilterEvaluator {
        override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean = false
    }

    private class InMemoryReadPosStore : ReadPositionStore {
        private val map = mutableMapOf<String, String>()
        override suspend fun saveLastReadPostId(groupId: String, postId: String) {
            map[groupId] = postId
        }

        override suspend fun getLastReadPostId(groupId: String): String? = map[groupId]
        override suspend fun clearLastReadPostId(groupId: String) {
            map.remove(groupId)
        }
    }

    private class CountingProfileDataSource : ProfileDataSource {
        var accountCalls = 0
        var myPostsCalls = 0
        var albumCalls = 0
        var favoritesCalls = 0
        var likesCalls = 0

        override suspend fun loadAccount(accountUid: String?): ProfileSnapshot {
            accountCalls += 1
            return ProfileSnapshot(
                activeAccount = ProfileAccountDetails(
                    user = RippoUser(id = "u100", screenName = "测试号"),
                    followingCount = 10,
                    followersCount = 20,
                    favoritesCount = 5,
                ),
                accounts = listOf(AccountSummary(uid = "u100", screenName = "测试号", isActive = true)),
            )
        }

        override suspend fun loadUserPosts(accountUid: String): List<RippoPost> {
            myPostsCalls += 1
            return listOf(
                RippoPost(
                    id = "mp_$myPostsCalls",
                    author = RippoUser(id = "u100", screenName = "测试号"),
                    text = "我的微博 $myPostsCalls",
                    createdAt = "2026-12-30T10:00:00Z",
                )
            )
        }

        override suspend fun loadAlbumMedia(accountUid: String): List<RippoMedia> {
            albumCalls += 1
            return listOf(
                RippoMedia(
                    id = "m_$albumCalls",
                    type = MediaType.IMAGE,
                    thumbnailUrl = "https://example.invalid/t_$albumCalls.jpg",
                    originalUrl = "https://example.invalid/o_$albumCalls.jpg",
                )
            )
        }

        override suspend fun loadFavoritesResult(accountUid: String): ProfileFavoritesResult {
            favoritesCalls += 1
            return ProfileFavoritesResult(
                posts = listOf(
                    RippoPost(
                        id = "fav_$favoritesCalls",
                        author = RippoUser(id = "u100", screenName = "测试号"),
                        text = "收藏 $favoritesCalls",
                        createdAt = "2026-12-30T10:00:00Z",
                    )
                ),
                totalCount = favoritesCalls,
            )
        }

        override suspend fun loadLikedPosts(accountUid: String): List<RippoPost> {
            likesCalls += 1
            return listOf(
                RippoPost(
                    id = "like_$likesCalls",
                    author = RippoUser(id = "u100", screenName = "测试号"),
                    text = "赞过 $likesCalls",
                    createdAt = "2026-12-30T10:00:00Z",
                )
            )
        }
    }

    private class EmptyProfileLocalStore : ProfileLocalStore {
        override suspend fun loadItems(accountUid: String): ProfileLocalItems = ProfileLocalItems()
        override suspend fun saveReadLater(accountUid: String, items: List<dev.rippo.app.ui.profile.ReadLaterItem>) = Unit
        override suspend fun saveBrowseHistory(accountUid: String, items: List<dev.rippo.app.ui.profile.BrowseHistoryItem>) = Unit
    }
}
