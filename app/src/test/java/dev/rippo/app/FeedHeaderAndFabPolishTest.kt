package dev.rippo.app

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.feed.FeedScreen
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
 * 首页顶栏分组切换与发博 FAB 的回归测试：
 * 1) 顶栏「全部关注 ▼」的箭头必须紧贴标题，不得被 weight(1f) 推到搜索按钮旁；
 * 2) COMPOSE FAB 必须是紧凑圆形（48dp），下滑隐藏、上滑/回顶重现；
 * 3) 回顶 FAB 不得因下滑隐藏而失去作用。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FeedHeaderAndFabPolishTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun groupSwitcher_chevronStaysBesideTitle_andKeepsTapTargetAndSearchStable() {
        var selectedGroup: String? = null
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = sampleFeedState(title = "全部关注", itemCount = 1),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = { selectedGroup = it },
                    hasValidSession = true,
                )
            }
        }

        val title = composeRule.onNodeWithText("全部关注", useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val chevron = composeRule.onNodeWithContentDescription("切换分组", useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val search = composeRule.onNodeWithTag("feed_search_button")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val switcher = composeRule.onNodeWithTag("feed_group_switcher")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        val titleToChevronGap = (chevron.left - title.right).value
        assertTrue(
            "▼ 应紧贴分组标题（当前间距 ${titleToChevronGap}dp），而不是被 weight(1f) 推到最右",
            titleToChevronGap in 0f..8f,
        )
        val chevronToSearchGap = (search.left - chevron.right).value
        assertTrue(
            "分组热区右缘到搜索按钮之间应保留明显空白（当前 ${chevronToSearchGap}dp），否则 ▼ 已漂到搜索旁",
            chevronToSearchGap >= 48f,
        )
        assertTrue(
            "分组切换热区高度应 ≥48dp，改紧凑后点击面积不能缩水（当前 ${switcher.height.value}dp）",
            switcher.height.value >= 48f,
        )
        assertTrue(
            "分组切换热区必须同时包住标题与 ▼",
            switcher.left <= title.left && switcher.right >= chevron.right,
        )

        composeRule.onNodeWithTag("feed_group_switcher").performClick()
        composeRule.onNodeWithTag("feed_group_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_group_option_g2").performClick()
        assertEquals("g2", selectedGroup)
    }

    @Test
    fun groupSwitcher_longTitleEllipsizes_withoutPushingSearchOrComposeOffBar() {
        var searchClicks = 0
        var composeClicks = 0
        val longTitle = "一个非常非常非常长的分组名称用来验证省略号与右侧按钮稳定"
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = sampleFeedState(title = longTitle, itemCount = 1),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onSearchClick = { searchClicks++ },
                    onComposeClick = { composeClicks++ },
                    hasValidSession = true,
                )
            }
        }

        val topBar = composeRule.onNodeWithTag("feed_top_bar")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val chevron = composeRule.onNodeWithContentDescription("切换分组", useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val search = composeRule.onNodeWithTag("feed_search_button")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val compose = composeRule.onNodeWithTag("feed_compose_button")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        assertTrue(
            "超长分组名时 ▼ 不得压到搜索按钮（chevronRight=${chevron.right}, searchLeft=${search.left}）",
            chevron.right <= search.left,
        )
        assertTrue(
            "搜索按钮不得被挤出顶栏",
            search.left >= topBar.left && search.right <= topBar.right,
        )
        assertTrue(
            "发博按钮应稳定留在搜索按钮右侧且不出界",
            compose.left >= search.right && compose.right <= topBar.right,
        )

        composeRule.onNodeWithTag("feed_search_button").performClick()
        composeRule.onNodeWithTag("feed_compose_button").performClick()
        assertEquals(1, searchClicks)
        assertEquals(1, composeClicks)
    }

    @Test
    fun composeFab_isCompactCircle_andStillTriggersCompose() {
        var composeClicks = 0
        val listState = LazyListState()
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = sampleFeedState(itemCount = 6),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onComposeClick = { composeClicks++ },
                    homeFabMode = "COMPOSE",
                    externalListState = listState,
                )
            }
        }
        composeRule.waitForIdle()

        val fab = composeRule.onNodeWithTag("feed_home_fab")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertEquals("COMPOSE FAB 宽度应为紧凑 48dp", 48f, fab.width.value, 1f)
        assertEquals("COMPOSE FAB 高度应为紧凑 48dp", 48f, fab.height.value, 1f)

        composeRule.onNodeWithTag("feed_home_fab").performClick()
        assertEquals(1, composeClicks)
    }

    @Test
    fun composeFab_hidesOnScrollDown_andReturnsOnScrollUpAndBackToTop() {
        var composeClicks = 0
        val listState = LazyListState()
        var trigger by mutableIntStateOf(0)
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = sampleFeedState(itemCount = 40),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onComposeClick = { composeClicks++ },
                    homeFabMode = "COMPOSE",
                    externalListState = listState,
                    scrollToTopTrigger = trigger,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("feed_home_fab").assertIsDisplayed()

        // 向下滚动（内容上移）→ FAB 自动隐藏。
        composeRule.onNodeWithTag("feed_lazy_column")
            .performScrollToNode(hasTestTag("post_card_p20"))
        composeRule.waitForIdle()
        assertTrue(
            "应已滚到列表中段，实际 index=${listState.firstVisibleItemIndex}",
            listState.firstVisibleItemIndex >= 10,
        )
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("feed_home_fab").fetchSemanticsNodes().isEmpty()
        }
        assertTrue(composeRule.onAllNodesWithTag("feed_home_fab").fetchSemanticsNodes().isEmpty())

        // 上滑（手指向下）→ FAB 重现，且并未回到顶部。
        composeRule.onNodeWithTag("feed_lazy_column").performTouchInput {
            swipe(
                start = Offset(center.x, top + height * 0.35f),
                end = Offset(center.x, top + height * 0.65f),
                durationMillis = 300,
            )
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("feed_home_fab").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            "上滑只应小幅回滚，不应直接回到顶部（当前 index=${listState.firstVisibleItemIndex}）",
            listState.firstVisibleItemIndex > 0,
        )

        // 再次下滑隐藏后，显式回顶 → FAB 重现且列表回到 index 0。
        composeRule.onNodeWithTag("feed_lazy_column")
            .performScrollToNode(hasTestTag("post_card_p30"))
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("feed_home_fab").fetchSemanticsNodes().isEmpty()
        }
        composeRule.runOnIdle { trigger = 1 }
        composeRule.waitForIdle()
        composeRule.waitUntil(8_000) { listState.firstVisibleItemIndex == 0 }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("feed_home_fab").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("feed_home_fab").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_home_fab").performClick()
        assertEquals(1, composeClicks)
    }

    @Test
    fun composeFab_reappearsAtListBottom_soLastCardClearanceContractHolds() {
        val listState = LazyListState()
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = sampleFeedState(itemCount = 12),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    homeFabMode = "COMPOSE",
                    externalListState = listState,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            runBlocking { listState.scrollToItem(index = 11, scrollOffset = 10_000) }
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("feed_home_fab").fetchSemanticsNodes().isNotEmpty()
        }

        val fabBounds = composeRule.onNodeWithTag("feed_home_fab")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val lastCardBounds = composeRule.onNodeWithTag("post_card_p12")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue(
            "滚到底后 FAB 应重现，且末条卡片底部 (${lastCardBounds.bottom}) 必须位于 FAB 顶部 (${fabBounds.top}) 之上",
            lastCardBounds.bottom <= fabBounds.top,
        )
    }

    @Test
    fun backToTopFab_staysVisibleWhenScrollingDown_andStillScrollsToTop() {
        val listState = LazyListState()
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = sampleFeedState(itemCount = 30),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    homeFabMode = "TOP",
                    externalListState = listState,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("feed_lazy_column")
            .performScrollToNode(hasTestTag("post_card_p20"))
        composeRule.waitForIdle()
        assertTrue(
            "应已滚离顶部，实际 index=${listState.firstVisibleItemIndex}",
            listState.firstVisibleItemIndex > 0,
        )
        composeRule.onNodeWithTag("feed_home_fab").assertIsDisplayed()

        composeRule.onNodeWithTag("feed_home_fab").performClick()
        composeRule.waitUntil(8_000) { listState.firstVisibleItemIndex == 0 }
    }

    private fun sampleFeedState(
        title: String = "全部关注",
        itemCount: Int = 20,
    ): FeedUiState {
        val groups = listOf(
            FeedGroup(id = "following", title = title, isSystem = true),
            FeedGroup(id = "g2", title = "科技"),
        )
        val items = (1..itemCount).map { index ->
            FeedItem.Post(
                RippoPost(
                    id = "p$index",
                    author = RippoUser(id = "u$index", screenName = "博主$index"),
                    text = "第 $index 条微博，用于验证首页顶栏与发博 FAB 交互。\n第二行内容。",
                    createdAt = "2026-12-29T10:00:00Z",
                )
            )
        }
        return FeedUiState(
            groups = groups,
            selectedGroupId = "following",
            items = items,
        )
    }
}
