package dev.rippo.app.ui.interact

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.rippo.app.core.designsystem.RippoShimmerBandFraction
import dev.rippo.app.core.designsystem.rippoShimmerBandStart
import dev.rippo.app.core.designsystem.rippoShimmerHighlightColor
import dev.rippo.app.core.designsystem.rippoSkeletonTitleFraction
import dev.rippo.app.core.theme.RippoDarkThemeTokens
import dev.rippo.app.core.theme.RippoLightThemeTokens
import dev.rippo.app.ui.discover.DISCOVER_HOT_SKELETON_ROWS
import dev.rippo.app.ui.discover.DiscoverCallbacks
import dev.rippo.app.ui.discover.DiscoverScreen
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.discover.DiscoverUiState
import dev.rippo.app.ui.discover.HotSearchItem
import dev.rippo.app.ui.discover.SuperTopicItem
import dev.rippo.app.ui.discover.shouldShowHotSearchSkeleton
import dev.rippo.app.ui.discover.shouldShowSuperTopicSkeleton
import dev.rippo.app.ui.viewmodel.DiscoverDataSource
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * P1-3b 发现页首帧扫光骨架屏测试：
 * 骨架只在「对应 tab 加载中且无数据」时出现，加载完成/失败/有缓存后回到正常列表或既有空态。
 * 注意：骨架的 rememberInfiniteTransition 会一直请求帧，Compose 测试里先关掉自动推进时钟，
 * 再手动 advanceTimeByFrame 断言节点存在（避免 waitForIdle 无限等帧）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiscoverSkeletonTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun hotSearch_loadingAndEmpty_showsSkeletonInsteadOfEmptyState() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MaterialTheme { DiscoverScreen(state = DiscoverUiState(isLoading = true)) }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithTag("discover_hot_skeleton").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_empty_hot").assertDoesNotExist()
        assertTrue(
            composeRule.onAllNodesWithTag("discover_skeleton_block").fetchSemanticsNodes().isNotEmpty()
        )
        assertTrue(DISCOVER_HOT_SKELETON_ROWS in 8..10)
    }

    @Test
    fun superTopics_loadingAndEmpty_showsSkeletonInsteadOfEmptyState() {
        composeRule.mainClock.autoAdvance = false
        var state by mutableStateOf(
            DiscoverUiState(
                selectedTab = DiscoverTab.SUPER_TOPICS,
                isLoading = true
            )
        )
        composeRule.setContent {
            MaterialTheme { DiscoverScreen(state = state) }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithTag("discover_super_topic_skeleton").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_empty_super_topics").assertDoesNotExist()
        composeRule.onNodeWithTag("discover_hot_skeleton").assertDoesNotExist()

        // 隐藏热门板块时同样用超话骨架替代「已隐藏热门板块」空态，避免先空态后内容。
        state = state.copy(hideHotBlock = true)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("discover_super_topic_skeleton").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_hot_block_hidden").assertDoesNotExist()
    }

    @Test
    fun notLoadingAndEmpty_keepsExistingEmptyStatesWithoutSkeleton() {
        var state by mutableStateOf(DiscoverUiState(isLoading = false))
        composeRule.setContent {
            MaterialTheme { DiscoverScreen(state = state) }
        }
        composeRule.onNodeWithTag("discover_empty_hot").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_hot_skeleton").assertDoesNotExist()

        state = state.copy(selectedTab = DiscoverTab.SUPER_TOPICS)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("discover_empty_super_topics").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_super_topic_skeleton").assertDoesNotExist()

        state = state.copy(selectedTab = DiscoverTab.HOT_SEARCH, isLoading = true, hideHotSearch = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("discover_hot_search_hidden").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_hot_skeleton").assertDoesNotExist()
    }

    @Test
    fun cachedDataPresent_whileLoading_showsListWithoutSkeleton() {
        var state by mutableStateOf(
            DiscoverUiState(
                isLoading = true,
                hotSearches = listOf(HotSearchItem(rank = 1, title = "有缓存热搜", heatText = "100")),
                superTopics = listOf(SuperTopicItem(id = "t1", name = "有缓存超话"))
            )
        )
        composeRule.setContent {
            MaterialTheme { DiscoverScreen(state = state) }
        }
        composeRule.onNodeWithText("有缓存热搜").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_hot_skeleton").assertDoesNotExist()
        composeRule.onNodeWithTag("discover_empty_hot").assertDoesNotExist()

        state = state.copy(selectedTab = DiscoverTab.SUPER_TOPICS)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("有缓存超话").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_super_topic_skeleton").assertDoesNotExist()
    }

    @Test
    fun tabSwitch_loadingEmpty_swapsSkeletonBetweenTabs() {
        composeRule.mainClock.autoAdvance = false
        var state by mutableStateOf(DiscoverUiState(isLoading = true))
        composeRule.setContent {
            MaterialTheme {
                DiscoverScreen(
                    state = state,
                    callbacks = DiscoverCallbacks(
                        onSelectTab = { state = state.copy(selectedTab = it) }
                    )
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("discover_hot_skeleton").assertIsDisplayed()

        composeRule.onNodeWithTag("discover_tab_${DiscoverTab.SUPER_TOPICS.name}").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("discover_super_topic_skeleton").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_hot_skeleton").assertDoesNotExist()

        composeRule.onNodeWithTag("discover_tab_${DiscoverTab.HOT_SEARCH.name}").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("discover_hot_skeleton").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_super_topic_skeleton").assertDoesNotExist()
    }

    @Test
    fun skeletonDecision_pureFunctions_coverAllBranches() {
        assertTrue(shouldShowHotSearchSkeleton(true, emptyList(), hideHotSearch = false))
        assertFalse(shouldShowHotSearchSkeleton(false, emptyList(), hideHotSearch = false))
        assertFalse(
            shouldShowHotSearchSkeleton(
                true,
                listOf(HotSearchItem(rank = 1, title = "有数据")),
                hideHotSearch = false
            )
        )
        assertFalse(shouldShowHotSearchSkeleton(true, emptyList(), hideHotSearch = true))
        assertTrue(shouldShowSuperTopicSkeleton(true, emptyList()))
        assertFalse(shouldShowSuperTopicSkeleton(false, emptyList()))
        assertFalse(
            shouldShowSuperTopicSkeleton(true, listOf(SuperTopicItem(id = "t1", name = "超话")))
        )
    }

    @Test
    fun shimmerPureHelpers_areNeutralBoundedAndDeterministic() {
        assertEquals(-RippoShimmerBandFraction, rippoShimmerBandStart(0f), 0.0001f)
        assertEquals(0.5f - RippoShimmerBandFraction / 2f, rippoShimmerBandStart(0.5f), 0.0001f)
        assertEquals(1f, rippoShimmerBandStart(1f), 0.0001f)
        assertEquals(rippoShimmerBandStart(0f), rippoShimmerBandStart(-1f), 0.0001f)
        assertEquals(rippoShimmerBandStart(1f), rippoShimmerBandStart(2f), 0.0001f)

        assertEquals(RippoLightThemeTokens.cardSurface, rippoShimmerHighlightColor(RippoLightThemeTokens))
        assertEquals(RippoDarkThemeTokens.outline, rippoShimmerHighlightColor(RippoDarkThemeTokens))
        assertTrue(
            rippoShimmerHighlightColor(RippoDarkThemeTokens) != RippoDarkThemeTokens.surfaceHigh
        )
        for (index in 0 until 12) {
            val fraction = rippoSkeletonTitleFraction(index)
            assertTrue(fraction in 0.5f..0.82f)
        }
        assertEquals(rippoSkeletonTitleFraction(0), rippoSkeletonTitleFraction(10))
        assertTrue(rippoSkeletonTitleFraction(-1) in 0.5f..0.82f)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun viewModel_refreshTogglesUiStateIsLoading_andKeepsCachedData() = runTest {
        val gate = CompletableDeferred<Unit>()
        val dataSource = GatedDiscoverDataSource().apply {
            hotSearches = listOf(HotSearchItem(rank = 1, title = "热词", heatText = "100"))
            superTopics = listOf(SuperTopicItem(id = "t1", name = "超话"))
            this.gate = gate
        }
        val viewModel = DiscoverViewModel(dataSource, coroutineScope = this)

        // init refresh 立刻进入 loading（此时无缓存 → 骨架可显示）
        assertTrue(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.isLoading.value)
        assertTrue(viewModel.uiState.value.hotSearches.isEmpty())
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoading)

        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isLoading)
        assertFalse(viewModel.isLoading.value)
        assertEquals(1, viewModel.uiState.value.hotSearches.size)
        assertEquals(1, viewModel.uiState.value.superTopics.size)

        // 有缓存再刷新：loading 为 true 但旧数据仍在（不应闪骨架）
        val secondGate = CompletableDeferred<Unit>()
        dataSource.gate = secondGate
        viewModel.refresh()
        assertTrue(viewModel.uiState.value.isLoading)
        assertEquals(1, viewModel.uiState.value.hotSearches.size)
        secondGate.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun viewModel_loadFailure_clearsUiStateIsLoading() = runTest {
        val dataSource = GatedDiscoverDataSource().apply {
            failure = IOException("网络失败")
        }
        val viewModel = DiscoverViewModel(dataSource, coroutineScope = this)
        assertTrue(viewModel.uiState.value.isLoading)

        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
        assertFalse(viewModel.isLoading.value)
        assertEquals("网络失败", viewModel.errorMessage.value)
        assertTrue(viewModel.uiState.value.hotSearches.isEmpty())
        // 失败后 isLoading=false && 空数据 → 走既有空态，不再显示骨架。
        assertFalse(
            shouldShowHotSearchSkeleton(
                isLoading = viewModel.uiState.value.isLoading,
                hotSearches = viewModel.uiState.value.hotSearches,
                hideHotSearch = viewModel.uiState.value.hideHotSearch
            )
        )
    }
}

/** 可控 gate 的假数据源：验证 DiscoverViewModel 的 isLoading 状态变化。 */
private class GatedDiscoverDataSource : DiscoverDataSource {
    var hotSearches: List<HotSearchItem> = emptyList()
    var superTopics: List<SuperTopicItem> = emptyList()
    var gate: CompletableDeferred<Unit>? = null
    var failure: Throwable? = null

    override suspend fun loadHotSearches(): List<HotSearchItem> {
        gate?.await()
        failure?.let { throw it }
        return hotSearches
    }

    override suspend fun loadSuperTopics(): List<SuperTopicItem> {
        gate?.await()
        return superTopics
    }

    override suspend fun checkInSuperTopic(topicId: String) = Unit
}
