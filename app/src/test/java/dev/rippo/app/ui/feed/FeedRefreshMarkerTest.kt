package dev.rippo.app.ui.feed

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.rippo.app.core.theme.RippoTheme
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
import dev.rippo.app.ui.viewmodel.FeedUiState
import dev.rippo.app.ui.viewmodel.FeedViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * P1-3a：关注流「上次刷到这里」与断档提示条的纯 Compose 渲染/点击回调。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FeedRefreshMarkerTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun refreshBoundary_rendersLabelAndInvokesCallback() {
        var clicked: FeedItem.RefreshBoundary? = null
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        selectedGroupId = "following",
                        items = listOf(
                            FeedItem.Post(samplePost("p2", "新的微博")),
                            FeedItem.RefreshBoundary(groupId = "following", anchorPostId = "p1"),
                            FeedItem.Post(samplePost("p1", "旧内容首条"))
                        )
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onRefreshBoundaryClick = { clicked = it },
                )
            }
        }

        composeRule.onNodeWithTag("feed_refresh_boundary").assertIsDisplayed()
        composeRule.onNodeWithText("上次刷到这里").assertIsDisplayed()
        composeRule.onNodeWithText("旧内容首条").assertIsDisplayed()

        composeRule.onNodeWithTag("feed_refresh_boundary").performClick()
        composeRule.waitForIdle()
        assertEquals("p1", clicked?.anchorPostId)
        assertEquals("following", clicked?.groupId)
    }

    @Test
    fun gapPrompt_rendersLabelAndInvokesFillCallback() {
        var clicked: FeedItem.GapPrompt? = null
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        selectedGroupId = "following",
                        items = listOf(
                            FeedItem.Post(samplePost("p3", "新微博")),
                            FeedItem.GapPrompt(groupId = "following", anchorPostId = "p1"),
                            FeedItem.Post(samplePost("p1", "旧内容首条"))
                        )
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onGapPromptClick = { clicked = it },
                )
            }
        }

        composeRule.onNodeWithTag("feed_gap_prompt").assertIsDisplayed()
        composeRule.onNodeWithText("中间仍有未加载微博 · 点此补齐").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_gap_fill_button", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("feed_gap_fill_button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals("p1", clicked?.anchorPostId)
    }

    @Test
    fun gapPrompt_withoutCallback_isShownAndClickDoesNotCrash() {
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        selectedGroupId = "following",
                        items = listOf(
                            FeedItem.GapPrompt(groupId = "following", anchorPostId = "p1"),
                            FeedItem.Post(samplePost("p1", "旧内容首条"))
                        )
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                )
            }
        }

        composeRule.onNodeWithTag("feed_gap_prompt").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_gap_fill_button", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
    }

    private fun samplePost(id: String, text: String): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u_$id", screenName = "博主$id"),
        text = text,
        createdAt = "2026-12-24T10:00:00Z"
    )
}

/**
 * P1-3a：FeedViewModel.fillGap 有界补拉（假 remoteSource，不联网）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FeedRefreshMarkerViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @get:Rule
    val mainDispatcherRule: TestWatcher = FeedMarkerMainDispatcherRule(testDispatcher)

    @Test
    fun fillGap_pullsAtMostFivePagesWhenGapRemains() = runTest(testDispatcher) {
        val remote = MarkerFakeRemote(initialPages())
        val repository = FeedRepository(remote, MarkerNoOpFilter(), MarkerReadPos())
        repository.refresh()

        remote.pages = mapOf(
            null to TimelinePage(
                posts = listOf(
                    samplePost("p6", "2026-12-24T15:00:00Z"),
                    samplePost("p5", "2026-12-24T14:00:00Z"),
                    samplePost("p4", "2026-12-24T13:00:00Z")
                ),
                nextMaxId = "gap_1",
                hasMore = true
            ),
            "gap_1" to gapPage(1, "gap_2"),
            "gap_2" to gapPage(2, "gap_3"),
            "gap_3" to gapPage(3, "gap_4"),
            "gap_4" to gapPage(4, "gap_5"),
            "gap_5" to gapPage(5, "gap_6")
        )

        val vm = FeedViewModel(repository = repository, autoRefreshOnLaunchProvider = { false })
        advanceUntilIdle()
        vm.refresh()
        advanceUntilIdle()
        assertTrue(repository.hasGap("following"))
        assertTrue(vm.state.value.items.any { it is FeedItem.GapPrompt })

        val callsBefore = remote.recordedCursors.size
        vm.fillGap("following")
        vm.fillGap("following") // 防重入：补拉进行中再次点击被忽略
        advanceUntilIdle()

        assertEquals(5, remote.recordedCursors.size - callsBefore)
        assertTrue(repository.hasGap("following"))
        assertTrue(vm.state.value.items.any { it is FeedItem.GapPrompt })
        assertFalse(vm.state.value.isLoadingMore)
    }

    @Test
    fun fillGap_resolvesGapAndTurnsPromptIntoRefreshBoundary() = runTest(testDispatcher) {
        val remote = MarkerFakeRemote(initialPages())
        val repository = FeedRepository(remote, MarkerNoOpFilter(), MarkerReadPos())
        repository.refresh()

        remote.pages = mapOf(
            null to TimelinePage(
                posts = listOf(
                    samplePost("p6", "2026-12-24T15:00:00Z"),
                    samplePost("p5", "2026-12-24T14:00:00Z"),
                    samplePost("p4", "2026-12-24T13:00:00Z")
                ),
                nextMaxId = "gap_1",
                hasMore = true
            ),
            "gap_1" to TimelinePage(
                posts = listOf(
                    samplePost("p3", "2026-12-24T12:00:00Z"),
                    samplePost("p2", "2026-12-24T11:00:00Z"),
                    samplePost("p1", "2026-12-24T10:00:00Z")
                ),
                nextMaxId = null,
                hasMore = false
            )
        )

        val vm = FeedViewModel(repository = repository, autoRefreshOnLaunchProvider = { false })
        advanceUntilIdle()
        vm.refresh()
        advanceUntilIdle()
        assertTrue(repository.hasGap("following"))

        val callsBefore = remote.recordedCursors.size
        vm.fillGap("following")
        advanceUntilIdle()

        assertEquals(1, remote.recordedCursors.size - callsBefore)
        assertFalse(repository.hasGap("following"))
        assertTrue(vm.state.value.items.any { it is FeedItem.RefreshBoundary })
        assertTrue(vm.state.value.items.none { it is FeedItem.GapPrompt })
        assertFalse(vm.state.value.isLoadingMore)
        assertEquals(
            listOf("p6", "p5", "p4", "p3", "p2", "p1"),
            vm.state.value.items.filterIsInstance<FeedItem.Post>().map { it.post.id }
        )
    }

    @Test
    fun fillGap_isNoOpWithoutGap() = runTest(testDispatcher) {
        val remote = MarkerFakeRemote(initialPages())
        val repository = FeedRepository(remote, MarkerNoOpFilter(), MarkerReadPos())
        repository.refresh()

        val vm = FeedViewModel(repository = repository, autoRefreshOnLaunchProvider = { false })
        advanceUntilIdle()

        val callsBefore = remote.recordedCursors.size
        vm.fillGap("following")
        advanceUntilIdle()

        assertEquals(0, remote.recordedCursors.size - callsBefore)
        assertFalse(vm.state.value.isLoadingMore)
    }

    @Test
    fun fillGap_failureClearsLoadingAndShowsRetryableMessage() = runTest(testDispatcher) {
        val remote = MarkerFakeRemote(initialPages())
        val repository = FeedRepository(remote, MarkerNoOpFilter(), MarkerReadPos())
        repository.refresh()

        remote.pages = mapOf(
            null to TimelinePage(
                posts = listOf(
                    samplePost("p6", "2026-12-24T15:00:00Z"),
                    samplePost("p5", "2026-12-24T14:00:00Z"),
                    samplePost("p4", "2026-12-24T13:00:00Z")
                ),
                nextMaxId = "gap_1",
                hasMore = true
            )
        )
        remote.failingCursors = setOf("gap_1")

        val vm = FeedViewModel(repository = repository, autoRefreshOnLaunchProvider = { false })
        advanceUntilIdle()
        vm.refresh()
        advanceUntilIdle()
        assertTrue(repository.hasGap("following"))

        vm.fillGap("following")
        advanceUntilIdle()

        assertFalse(vm.state.value.isLoadingMore)
        assertEquals("补齐未加载微博失败，请稍后重试", vm.state.value.errorMessage)
        assertTrue(repository.hasGap("following"))
    }

    private fun initialPages(): Map<String?, TimelinePage> = mapOf(
        null to TimelinePage(
            posts = listOf(
                samplePost("p3", "2026-12-24T12:00:00Z"),
                samplePost("p2", "2026-12-24T11:00:00Z"),
                samplePost("p1", "2026-12-24T10:00:00Z")
            ),
            nextMaxId = "cursor_p1",
            hasMore = true
        )
    )

    private fun gapPage(index: Int, next: String?): TimelinePage = TimelinePage(
        posts = listOf(samplePost("g$index", "2026-12-24T12:${50 - index}:00Z")),
        nextMaxId = next,
        hasMore = next != null
    )

    private fun samplePost(id: String, createdAt: String): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u_$id", screenName = "用户$id"),
        text = "微博$id",
        createdAt = createdAt
    )

    private class MarkerFakeRemote(
        var pages: Map<String?, TimelinePage>
    ) : TimelineRemoteSource {
        val recordedCursors = mutableListOf<String?>()
        var failingCursors: Set<String?> = emptySet()

        override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage {
            recordedCursors.add(maxId)
            if (maxId in failingCursors) throw java.io.IOException("boom")
            return pages[maxId] ?: TimelinePage(emptyList())
        }

        override suspend fun fetchGroups(): List<FeedGroup> = emptyList()

        override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage =
            fetchFollowing(maxId, count)
    }

    private class MarkerNoOpFilter : PostFilterEvaluator {
        override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean = false
    }

    private class MarkerReadPos : ReadPositionStore {
        private val map = mutableMapOf<String, String>()
        override suspend fun saveLastReadPostId(groupId: String, postId: String) {
            map[groupId] = postId
        }

        override suspend fun getLastReadPostId(groupId: String): String? = map[groupId]
        override suspend fun clearLastReadPostId(groupId: String) {
            map.remove(groupId)
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class FeedMarkerMainDispatcherRule(
    private val dispatcher: TestDispatcher
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
