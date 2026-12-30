package dev.rippo.app

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.UiFeedGroup
import dev.rippo.app.core.model.UiMedia
import dev.rippo.app.core.model.UiMediaType
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.navigation.RippoMainShell
import dev.rippo.app.ui.viewmodel.FeedUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.3 Item #6 回归测试：退出微博图片查看器（及底层预览重新挂载 / pager 往返）后，
 * 首页与分组信息流不得因为陈旧的 `scrollToTopTrigger` / `scrollToTopRequestId`
 * 而自动滚回顶端；同时确保显式新增回顶操作仍然正常回顶。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V63ImageExitScrollTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val verticalList: SemanticsMatcher =
        SemanticsMatcher("vertical scrollable list") { node ->
            node.config.contains(SemanticsProperties.VerticalScrollAxisRange) &&
                node.config.contains(SemanticsProperties.CollectionInfo)
        } and hasScrollToIndexAction()

    private fun sampleFeedState(
        groupId: String = "following",
        count: Int = 30,
        scrollToTopRequestId: Long = 0L,
    ): FeedUiState {
        val groups = listOf(
            FeedGroup(id = "following", title = "全部关注", isSystem = true),
            FeedGroup(id = "g2", title = "技术"),
        )
        val items = (1..count).map { index ->
            FeedItem.Post(
                RippoPost(
                    id = "p$index",
                    author = RippoUser(id = "u$index", screenName = "博主$index"),
                    text = "第 $index 条微博内容，用于验证退出图片后保持滚动位置。\n第二行内容。",
                    createdAt = "2026-12-29T01:00:00Z",
                )
            )
        }
        return FeedUiState(
            groups = groups,
            selectedGroupId = groupId,
            items = items,
            scrollToTopRequestId = scrollToTopRequestId,
        )
    }

    @Test
    fun remountWithNonZeroScrollToTopTrigger_preservesExactIndexAndOffset() {
        val listState = LazyListState()
        var showFeed by mutableStateOf(true)
        var trigger by mutableIntStateOf(0)
        val state = sampleFeedState()

        composeRule.setContent {
            RippoTheme {
                if (showFeed) {
                    FeedScreen(
                        state = state,
                        onRefresh = {},
                        onLoadMore = {},
                        onSelectGroup = {},
                        scrollToTopTrigger = trigger,
                        externalListState = listState,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 模拟用户曾单击 Home 回顶，之后滑到第 12 条 + 140px 偏移。
        trigger = 1
        composeRule.waitForIdle()
        composeRule.runOnIdle { runBlocking { listState.scrollToItem(12, 140) } }
        composeRule.waitForIdle()
        val savedIndex = listState.firstVisibleItemIndex
        val savedOffset = listState.firstVisibleItemScrollOffset
        assertTrue("预期已离开顶部，实际 index=$savedIndex", savedIndex > 0)

        // 模拟打开看图器（卸载 FeedScreen）并退出重新挂载（或 dragDismissUnderlay 首次挂载）。
        showFeed = false
        composeRule.waitForIdle()
        showFeed = true
        composeRule.waitForIdle()

        assertEquals("退出看图器重新挂载后 firstVisibleItemIndex 不应回顶", savedIndex, listState.firstVisibleItemIndex)
        assertEquals("退出看图器重新挂载后 firstVisibleItemScrollOffset 应保持精确像素", savedOffset, listState.firstVisibleItemScrollOffset)
    }

    @Test
    fun remountWithNonZeroScrollToTopRequestId_preservesExactIndexAndOffset() {
        val listState = LazyListState()
        var showFeed by mutableStateOf(true)
        val state = sampleFeedState(groupId = "g2", scrollToTopRequestId = 2L)

        composeRule.setContent {
            RippoTheme {
                if (showFeed) {
                    FeedScreen(
                        state = state,
                        onRefresh = {},
                        onLoadMore = {},
                        onSelectGroup = {},
                        externalListState = listState,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle { runBlocking { listState.scrollToItem(10, 96) } }
        composeRule.waitForIdle()
        val savedIndex = listState.firstVisibleItemIndex
        val savedOffset = listState.firstVisibleItemScrollOffset
        assertTrue("预期已离开顶部，实际 index=$savedIndex", savedIndex > 0)

        showFeed = false
        composeRule.waitForIdle()
        showFeed = true
        composeRule.waitForIdle()

        assertEquals("非零 scrollToTopRequestId 重新挂载后不应回顶", savedIndex, listState.firstVisibleItemIndex)
        assertEquals("非零 scrollToTopRequestId 重新挂载后偏移应保持", savedOffset, listState.firstVisibleItemScrollOffset)
    }

    @Test
    fun scrollToTopTriggerDipToZeroAndBack_preservesScrollPosition() {
        val listState = LazyListState()
        var trigger by mutableIntStateOf(0)
        val state = sampleFeedState()

        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state,
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    scrollToTopTrigger = trigger,
                    externalListState = listState,
                )
            }
        }
        composeRule.waitForIdle()

        trigger = 1
        composeRule.waitForIdle()
        composeRule.runOnIdle { runBlocking { listState.scrollToItem(9, 88) } }
        composeRule.waitForIdle()
        val savedIndex = listState.firstVisibleItemIndex
        val savedOffset = listState.firstVisibleItemScrollOffset
        assertTrue(savedIndex > 0)

        // 模拟 HorizontalPager 切到邻页（pageIsSettled=false -> 传入 0）再切回首页（1）。
        trigger = 0
        composeRule.waitForIdle()
        trigger = 1
        composeRule.waitForIdle()

        assertEquals("pager 切回导致 0->1 回弹时不应回顶", savedIndex, listState.firstVisibleItemIndex)
        assertEquals("pager 切回时像素偏移应保持", savedOffset, listState.firstVisibleItemScrollOffset)
    }

    @Test
    fun saveableHolderRemount_preservesPositionAndAllowsExplicitNewTapToScrollToTop() {
        val listState = LazyListState()
        var showFeed by mutableStateOf(true)
        var trigger by mutableIntStateOf(0)
        val state = sampleFeedState()

        composeRule.setContent {
            RippoTheme {
                val holder = rememberSaveableStateHolder()
                if (showFeed) {
                    holder.SaveableStateProvider("main_tabs") {
                        FeedScreen(
                            state = state,
                            onRefresh = {},
                            onLoadMore = {},
                            onSelectGroup = {},
                            scrollToTopTrigger = trigger,
                            externalListState = listState,
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // 第一次单击 Home：从滚动位置回到顶部。
        composeRule.runOnIdle { runBlocking { listState.scrollToItem(8, 60) } }
        composeRule.waitForIdle()
        assertTrue(listState.firstVisibleItemIndex > 0)
        trigger = 1
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) { listState.firstVisibleItemIndex == 0 }

        // 再次下拉到第 11 条 + 120px，模拟进出看图器。
        composeRule.runOnIdle { runBlocking { listState.scrollToItem(11, 120) } }
        composeRule.waitForIdle()
        val savedIndex = listState.firstVisibleItemIndex
        val savedOffset = listState.firstVisibleItemScrollOffset
        assertTrue(savedIndex > 0)

        showFeed = false
        composeRule.waitForIdle()
        showFeed = true
        composeRule.waitForIdle()

        assertEquals("SaveableStateHolder 重挂后不应回顶", savedIndex, listState.firstVisibleItemIndex)
        assertEquals("SaveableStateHolder 重挂后偏移应保持", savedOffset, listState.firstVisibleItemScrollOffset)

        // 显式第二次单击 Home（trigger=2）：必须正常回顶。
        trigger = 2
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) { listState.firstVisibleItemIndex == 0 }
        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun explicitNewScrollToTopRequestId_stillScrollsToTopAfterRemount() {
        val listState = LazyListState()
        var showFeed by mutableStateOf(true)
        var state by mutableStateOf(sampleFeedState(scrollToTopRequestId = 2L))

        composeRule.setContent {
            RippoTheme {
                if (showFeed) {
                    FeedScreen(
                        state = state,
                        onRefresh = {},
                        onLoadMore = {},
                        onSelectGroup = {},
                        externalListState = listState,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle { runBlocking { listState.scrollToItem(10, 80) } }
        composeRule.waitForIdle()
        val savedIndex = listState.firstVisibleItemIndex
        val savedOffset = listState.firstVisibleItemScrollOffset
        assertTrue(savedIndex > 0)

        showFeed = false
        composeRule.waitForIdle()
        showFeed = true
        composeRule.waitForIdle()

        assertEquals(savedIndex, listState.firstVisibleItemIndex)
        assertEquals(savedOffset, listState.firstVisibleItemScrollOffset)

        // 新增 scrollToTopRequestId（2 -> 3）：必须正常回顶。
        state = state.copy(scrollToTopRequestId = 3L)
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) { listState.firstVisibleItemIndex == 0 }
        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun dualCapsuleTopBar_preservesScrollPositionAcrossRemount() {
        val listState = LazyListState()
        var showFeed by mutableStateOf(true)
        val state = sampleFeedState()

        composeRule.setContent {
            RippoTheme {
                if (showFeed) {
                    FeedScreen(
                        state = state,
                        onRefresh = {},
                        onLoadMore = {},
                        onSelectGroup = {},
                        scrollToTopTrigger = 1,
                        externalListState = listState,
                        dualCapsuleTopBar = true,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("feed_dual_capsule_top_bar").assertIsDisplayed()

        composeRule.runOnIdle { runBlocking { listState.scrollToItem(12, 72) } }
        composeRule.waitForIdle()
        val savedIndex = listState.firstVisibleItemIndex
        val savedOffset = listState.firstVisibleItemScrollOffset

        showFeed = false
        composeRule.waitForIdle()
        showFeed = true
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("feed_dual_capsule_top_bar").assertIsDisplayed()
        assertEquals(savedIndex, listState.firstVisibleItemIndex)
        assertEquals(savedOffset, listState.firstVisibleItemScrollOffset)
    }

    @Test
    fun rippoMainShell_feedScrollSurvivesImageViewerAfterHomeTabReselect() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(repository = ScrollTestImagePostsRepository(25))
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("post_card_p1")).fetchSemanticsNodes().isNotEmpty()
        }

        // 先滚动再轻微回拉展开自动隐藏的底栏，然后点一次 Home 底栏图标，使 scrollToTopTriggers[HOME] 变成 1。
        composeRule.onNode(verticalList).performScrollToNode(hasTestTag("post_card_p8"))
        composeRule.waitForIdle()
        composeRule.onNode(verticalList).performTouchInput {
            swipe(
                start = androidx.compose.ui.geometry.Offset(center.x, top + height * 0.25f),
                end = androidx.compose.ui.geometry.Offset(center.x, top + height * 0.75f),
            )
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("bottom_tab_HOME")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("bottom_tab_HOME").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onNode(verticalList).fetchSemanticsNode()
                .config[SemanticsProperties.VerticalScrollAxisRange].value() <= 50f
        }
        composeRule.waitForIdle()

        // 再次滚动到 p14，打开看图器并退出。
        composeRule.onNode(verticalList).performScrollToNode(hasTestTag("post_card_p14"))
        composeRule.waitForIdle()
        val before = composeRule.onNode(verticalList).fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertTrue("首页应已滚动离开顶部（before=$before）", before > 0f)

        val mediaNodes = composeRule.onAllNodes(
            hasClickAction() and hasAnyAncestor(hasTestTag("post_card_p14")),
            useUnmergedTree = true,
        )
        val all = mediaNodes.fetchSemanticsNodes()
        val mediaIndex = all.indexOfFirst { node ->
            node.boundsInRoot.width > 180f && node.boundsInRoot.height > 80f
        }
        assertTrue("未找到 p14 的图片点击区: " + all.map { it.boundsInRoot }, mediaIndex >= 0)
        mediaNodes[mediaIndex].performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("image_viewer_root")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("image_viewer_root")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()

        val after = composeRule.onNode(verticalList).fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertTrue(
            "单击 Home 回顶后再打开/退出看图器，Feed 不应自动回顶（$before -> $after）",
            after >= before - 50f,
        )
        composeRule.onNodeWithTag("post_card_p14").assertIsDisplayed()
    }
}

private class ScrollTestImagePostsRepository(count: Int) : FeedRepository {
    private val posts = (1..count).map { index ->
        UiPost(
            id = "p$index",
            author = UiUser(id = "u$index", screenName = "博主$index"),
            text = "第 $index 条带图微博，用于验证 V6.3 退出看图器后保持阅读位置。",
            createdAt = "${index}分钟前",
            source = "Android客户端",
            media = listOf(
                UiMedia(
                    id = "m$index",
                    type = UiMediaType.IMAGE,
                    thumbnailUrl = "https://example.invalid/thumb_$index.jpg",
                    originalUrl = "https://example.invalid/orig_$index.jpg",
                )
            ),
        )
    }

    override suspend fun getGroups(): List<UiFeedGroup> = listOf(
        UiFeedGroup(id = "all", title = "全部关注", isSystem = true),
    )

    override suspend fun getTimeline(groupId: String, cursor: String?): List<UiPost> = posts
}
