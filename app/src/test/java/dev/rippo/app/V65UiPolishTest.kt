package dev.rippo.app

import android.view.View
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.feed.FEED_HOME_FAB_BOTTOM_CLEARANCE
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.feed.isHomeFabVisible
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.ProfileHubTab
import dev.rippo.app.ui.profile.ProfileScreen
import dev.rippo.app.ui.profile.ProfileUiState
import dev.rippo.app.ui.viewmodel.FeedUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.5 真机 UI 细节修复回归测试：
 * 1. ProfileScreen「我」在 `applyStatusBarInsets = true` 时根节点应用状态栏安全区，
 *    上滑后列表内容与药丸标签栏均不与系统状态栏重叠，且 5 个等宽标签在 360dp 内不裁切。
 * 2. ProfileScreen「关于」页「我的收藏」行在总数或本地数量已知时直接显示数字，仅未知时显示「—」。
 * 3. FeedScreen 启用首页 FAB 时为底部预留净空，滚到底后末条卡片（含第 5 个「···」按钮）完全避开 FAB。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class V65UiPolishTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun profileScreen_appliesStatusBarPaddingOnRoot_andPreventsOverlapWhenScrolled() {
        var applyInsets by mutableStateOf(true)
        var hostView: View? = null
        val state = ProfileUiState(
            currentUser = RippoUser(id = "5733607042", screenName = "一碗面条九块半"),
            bio = "简洁阅读微博",
            followingCount = 292,
            followersCount = 11,
            weiboCount = 221,
            favoritesTotalCount = 136,
            accounts = listOf(AccountSummary("5733607042", "一碗面条九块半", isActive = true)),
        )

        composeRule.setContent {
            hostView = LocalView.current
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                ProfileScreen(
                    state = state,
                    applyStatusBarInsets = applyInsets,
                )
            }
        }
        composeRule.waitForIdle()

        // 注入 120px（xxhdpi 下 40dp）系统状态栏顶部 inset。
        val statusBarPx = 120
        val statusBarInsets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusBarPx, 0, 0))
            .build()
        composeRule.runOnIdle {
            val view = requireNotNull(hostView)
            ViewCompat.dispatchApplyWindowInsets(view, statusBarInsets)
        }
        composeRule.waitForIdle()

        val initialListTop = composeRule.onNodeWithTag("profile_overview_list")
            .getUnclippedBoundsInRoot().top
        assertTrue(
            "applyStatusBarInsets=true 时列表顶部应避开 40dp 状态栏，实际 top=$initialListTop",
            initialListTop >= 39.dp,
        )

        // 模拟 07b 上滑到「关于」底部功能区，列表顶部仍须严守状态栏下方。
        composeRule.onNodeWithTag("profile_overview_list")
            .performScrollToNode(hasTestTag("profile_features_section"))
        composeRule.waitForIdle()

        val scrolledListTop = composeRule.onNodeWithTag("profile_overview_list")
            .getUnclippedBoundsInRoot().top
        assertTrue(
            "上滑后列表顶部仍应避开 40dp 状态栏，实际 top=$scrolledListTop",
            scrolledListTop >= 39.dp,
        )

        // 校验等宽 5 标签在 360dp 内不裁切。
        composeRule.onNodeWithTag("profile_overview_list")
            .performScrollToNode(hasTestTag("profile_hub_tab_bar"))
        val barBounds = composeRule.onNodeWithTag("profile_hub_tab_bar").getUnclippedBoundsInRoot()
        assertTrue(barBounds.width <= 360.dp)
        ProfileHubTab.entries.forEach { tab ->
            val bounds = composeRule.onNodeWithTag("profile_tab_${tab.name}").getUnclippedBoundsInRoot()
            assertTrue(bounds.left >= barBounds.left - 1.dp && bounds.right <= barBounds.right + 1.dp)
        }

        // 关闭 applyStatusBarInsets（如顶部导航模式）时不得多加顶部留白。
        composeRule.runOnIdle { applyInsets = false }
        composeRule.waitForIdle()
        val unpaddedTop = composeRule.onNodeWithTag("profile_overview_list")
            .getUnclippedBoundsInRoot().top
        assertTrue(
            "applyStatusBarInsets=false 时不应叠加状态栏留白，实际 top=$unpaddedTop",
            unpaddedTop <= 1.dp,
        )
    }

    @Test
    fun profileScreen_aboutFavoritesRow_showsKnownCountsAndOnlyShowsDashWhenUnknown() {
        var state by mutableStateOf(
            ProfileUiState(
                currentUser = RippoUser(id = "5733607042", screenName = "一碗面条九块半"),
                accounts = listOf(AccountSummary("5733607042", "一碗面条九块半", isActive = true)),
                favoritesTotalCount = 136,
                favoritesCount = 0,
                favoritesLoaded = false,
            )
        )

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.DARK) {
                ProfileScreen(state = state)
            }
        }

        // V6.6：「关于」页已移除重复的「我的收藏」行；数量与空态改在顶部「收藏」标签下验证。
        composeRule.onNodeWithTag("profile_entry_favorites").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_overview_list")
            .performScrollToNode(hasTestTag("profile_hub_tab_bar"))
        composeRule.onNodeWithTag("profile_tab_FAVORITES").performScrollTo().performClick()
        composeRule.waitForIdle()

        fun assertFavoritesEmptyContains(expected: String) {
            composeRule.onNodeWithTag("profile_overview_list")
                .performScrollToNode(hasTestTag("profile_favorites_empty"))
            composeRule.onNodeWithTag("profile_favorites_empty")
                .assertIsDisplayed()
            composeRule.onNodeWithText(expected, substring = true).assertIsDisplayed()
        }

        // 1. 权威 favoritesTotalCount 优先显示。
        assertFavoritesEmptyContains("共 136 条收藏")

        // 2. totalCount 为空时回退到 > 0 的 favoritesCount。
        composeRule.runOnIdle {
            state = state.copy(favoritesTotalCount = null, favoritesCount = 24, favoritesLoaded = false)
        }
        composeRule.waitForIdle()
        assertFavoritesEmptyContains("共 24 条收藏")

        // 3. 已完成加载且为空时显示明确空态。
        composeRule.runOnIdle {
            state = state.copy(
                favoritesTotalCount = null,
                favoritesCount = 0,
                favoritePosts = emptyList(),
                favoritesLoaded = true,
            )
        }
        composeRule.waitForIdle()
        assertFavoritesEmptyContains("暂无收藏微博")

        // 4. 尚未加载且没有任何数量信息时不伪造 0。
        composeRule.runOnIdle {
            state = state.copy(
                favoritesTotalCount = null,
                favoritesCount = 0,
                favoritePosts = emptyList(),
                favoritesLoaded = false,
            )
        }
        composeRule.waitForIdle()
        assertFavoritesEmptyContains("可点击重试拉取收藏")
    }

    @Test
    fun feedScreen_whenHomeFabVisible_bottomCardScrollsClearOfFab() {
        assertTrue(isHomeFabVisible("COMPOSE"))
        assertTrue(isHomeFabVisible("REFRESH"))
        assertTrue(isHomeFabVisible("TOP"))
        assertTrue(isHomeFabVisible("BACK_TO_TOP"))
        assertFalse(isHomeFabVisible("HIDDEN"))
        assertTrue(FEED_HOME_FAB_BOTTOM_CLEARANCE >= 72.dp)

        val listState = LazyListState()
        val state = sampleFeedState(count = 8)

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                FeedScreen(
                    state = state,
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    homeFabMode = "COMPOSE",
                    externalListState = listState,
                )
            }
        }
        composeRule.waitForIdle()

        // 滚到真正的列表底部（含 bottom contentPadding）。
        composeRule.runOnIdle {
            runBlocking { listState.scrollToItem(index = 7, scrollOffset = 10_000) }
        }
        composeRule.waitForIdle()

        val fabBounds = composeRule.onNodeWithTag("feed_home_fab")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        val lastCardBounds = composeRule.onNodeWithTag("post_card_p8")
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()

        assertTrue(
            "滚到底后末条卡片底部 (${lastCardBounds.bottom}) 必须位于 FAB 顶部 (${fabBounds.top}) 之上",
            lastCardBounds.bottom <= fabBounds.top,
        )
    }

    @Test
    fun feedScreen_whenHomeFabHidden_hidesFabAndAddsNoExtraBottomPadding() {
        val listState = LazyListState()
        val state = sampleFeedState(count = 8)

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                FeedScreen(
                    state = state,
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    homeFabMode = "HIDDEN",
                    externalListState = listState,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("feed_home_fab").assertDoesNotExist()
        composeRule.runOnIdle {
            runBlocking { listState.scrollToItem(index = 7, scrollOffset = 10_000) }
        }
        composeRule.waitForIdle()

        val listBounds = composeRule.onNodeWithTag("feed_lazy_column").getUnclippedBoundsInRoot()
        val lastCardBounds = composeRule.onNodeWithTag("post_card_p8").getUnclippedBoundsInRoot()
        // PostCard 卡片模式外层带 vertical = 5.dp 间距，LazyColumn 本身 afterContentPadding 必须为 0。
        assertEquals(0, listState.layoutInfo.afterContentPadding)
        assertEquals(
            "隐藏 FAB 时末条卡片（含外层 5dp 垂直间距）应紧贴列表底部，无额外留白",
            listBounds.bottom.value - 5f,
            lastCardBounds.bottom.value,
            2f,
        )
    }

    private fun sampleFeedState(count: Int): FeedUiState {
        val groups = listOf(FeedGroup(id = "following", title = "全部关注", isSystem = true))
        val items = (1..count).map { index ->
            FeedItem.Post(
                RippoPost(
                    id = "p$index",
                    author = RippoUser(id = "u$index", screenName = "博主$index"),
                    text = "第 $index 条微博内容，用于验证首页 FAB 开启时底部滚动净空。\n第二行内容。",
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
