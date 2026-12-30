package dev.rippo.app

import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import dev.rippo.app.core.designsystem.RIPPO_MEDIA_FOLD_SCRIM_ALPHA
import dev.rippo.app.core.designsystem.RippoMediaGrid
import dev.rippo.app.core.designsystem.RippoShimmerBlockTestTag
import dev.rippo.app.core.designsystem.RippoShimmerListSkeleton
import dev.rippo.app.core.designsystem.isRippoShimmerSystemMotionEnabled
import dev.rippo.app.core.designsystem.rememberRippoShimmerProgress
import dev.rippo.app.core.theme.RippoAmoledThemeTokens
import dev.rippo.app.core.theme.RippoDarkThemeTokens
import dev.rippo.app.core.theme.RippoLightThemeTokens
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
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.detail.detailRootCommentHighlightColor
import dev.rippo.app.ui.detail.detailSubCommentHighlightColor
import dev.rippo.app.ui.discover.DiscoverCallbacks
import dev.rippo.app.ui.discover.DiscoverScreen
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.discover.DiscoverUiState
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.viewmodel.FeedUiState
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.1 UI P1 审计修复回归测试：
 * - P1 #3：根评论与楼中楼子评论高亮色在 Light/Dark/AMOLED 下相对各自底色清晰可辨
 * - P1 #4：断档开启期间二次重叠刷新保留 gapPending / refreshBoundaryPostId / nextMaxId；
 *          错误横幅重试走 onGapPromptClick；GapPromptRow 整行可点且触控高度 ≥ 48dp
 * - P1 #5：RippoShimmerSkeleton 支持 motionEnabled=false 与系统 ANIMATOR_DURATION_SCALE=0；
 *          DiscoverScreen 空列表且带 errorMessage 时渲染错误重试卡而非「暂无热搜」
 * - P2：RippoMediaGrid 第 9 格 +N 遮罩 0.55f、a11y contentDescription，且混合媒体视频格不叠加播放图标
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V61UiP1FixTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ---- P1 #3: Comment highlight colors ----

    @Test
    fun commentHighlights_areDistinctFromParentBackgroundsAcrossAllThemes() {
        val themes = listOf(
            "LIGHT" to RippoLightThemeTokens,
            "DARK" to RippoDarkThemeTokens,
            "AMOLED" to RippoAmoledThemeTokens,
        )
        themes.forEach { (name, tokens) ->
            val rootHighlight = detailRootCommentHighlightColor(tokens)
            val subHighlight = detailSubCommentHighlightColor(tokens)

            assertEquals("$name root highlight should use surfaceHigh", tokens.surfaceHigh, rootHighlight)
            assertEquals("$name sub highlight should use surfaceHigh", tokens.surfaceHigh, subHighlight)
            assertTrue(
                "$name root highlight must be visually distinct from canvas (delta=${maxRgbDelta(rootHighlight, tokens.canvas)})",
                maxRgbDelta(rootHighlight, tokens.canvas) >= 6,
            )
            assertTrue(
                "$name sub highlight must be visually distinct from repostBlockBg (delta=${maxRgbDelta(subHighlight, tokens.repostBlockBg)})",
                maxRgbDelta(subHighlight, tokens.repostBlockBg) >= 8,
            )
        }
    }

    // ---- P1 #4: FeedRepository gap preservation + FeedScreen error retry + GapPromptRow touch target ----

    @Test
    fun secondOverlappingRefresh_whileGapOpen_preservesGapPendingBoundaryAndCursor() = runTest {
        val remote = FakeRemote(
            pages = mapOf(
                null to TimelinePage(
                    posts = listOf(
                        post("p3", "2026-12-24T12:00:00Z"),
                        post("p2", "2026-12-24T11:00:00Z"),
                        post("p1", "2026-12-24T10:00:00Z"),
                    ),
                    nextMaxId = "c1",
                    hasMore = true,
                ),
            ),
        )
        val repo = FeedRepository(remote, NoOpFilter(), InMemoryReadStore())
        repo.refresh()

        // Refresh 1：无重叠，开启断档，boundary=p3, nextMaxId=c8。
        remote.pages = mapOf(
            null to TimelinePage(
                posts = listOf(
                    post("p10", "2026-12-24T19:00:00Z"),
                    post("p9", "2026-12-24T18:00:00Z"),
                    post("p8", "2026-12-24T17:00:00Z"),
                ),
                nextMaxId = "c8",
                hasMore = true,
            ),
            "c8" to TimelinePage(
                posts = listOf(
                    post("p5", "2026-12-24T14:00:00Z"),
                    post("p3", "2026-12-24T12:00:00Z"),
                ),
                nextMaxId = null,
                hasMore = false,
            ),
        )
        repo.refresh()
        assertTrue(repo.hasGap())
        assertEquals("p3", repo.refreshBoundaryPostId())
        assertEquals("c8", repo.nextCursor())

        // Refresh 2：返回 p11/p10/p9，与当前顶部 p10 重叠（adoptRefreshCursor=false）。
        // 必须保留 gapPending=true、boundary=p3、nextMaxId=c8，并把 p11 合并到顶部。
        remote.pages = remote.pages + (
            null to TimelinePage(
                posts = listOf(
                    post("p11", "2026-12-24T20:00:00Z"),
                    post("p10", "2026-12-24T19:00:00Z"),
                    post("p9", "2026-12-24T18:00:00Z"),
                ),
                nextMaxId = "c9",
                hasMore = true,
            )
        )
        val afterSecondRefresh = repo.refresh()

        assertTrue("Second overlapping refresh must preserve gapPending", repo.hasGap())
        assertEquals("p3", repo.refreshBoundaryPostId())
        assertEquals("c8", repo.nextCursor())
        val gap = afterSecondRefresh.filterIsInstance<FeedItem.GapPrompt>().single()
        assertEquals("p3", gap.anchorPostId)
        assertEquals(
            listOf("p11", "p10", "p9", "p8", "p3", "p2", "p1"),
            afterSecondRefresh.filterIsInstance<FeedItem.Post>().map { it.post.id },
        )

        // 随后通过游标 c8 补拉覆盖 p3，断档才被正常清除。
        val afterFill = repo.loadMore()
        assertFalse(repo.hasGap())
        assertEquals("p3", repo.refreshBoundaryPostId())
        assertEquals(1, afterFill.count { it is FeedItem.RefreshBoundary })
        assertTrue(afterFill.none { it is FeedItem.GapPrompt })
        assertEquals(
            listOf("p11", "p10", "p9", "p8", "p5", "p3", "p2", "p1"),
            repo.observeFeed().first().filterIsInstance<FeedItem.Post>().map { it.post.id },
        )
    }

    @Test
    fun gapPromptRow_hasAtLeast48dpHeight_andFullRowTriggersClick() {
        var clicked: FeedItem.GapPrompt? = null
        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    FeedScreen(
                        state = FeedUiState(
                            selectedGroupId = "following",
                            items = listOf(
                                FeedItem.Post(post("p3", "2026-12-24T12:00:00Z")),
                                FeedItem.GapPrompt(groupId = "following", anchorPostId = "p1"),
                                FeedItem.Post(post("p1", "2026-12-24T10:00:00Z")),
                            ),
                        ),
                        onRefresh = {},
                        onLoadMore = {},
                        onSelectGroup = {},
                        onGapPromptClick = { clicked = it },
                    )
                }
            }
        }
        val rowNode = composeRule.onNodeWithTag("feed_gap_prompt")
        rowNode.assertIsDisplayed()
        val bounds = rowNode.getUnclippedBoundsInRoot()
        assertTrue(
            "GapPromptRow height (${bounds.height}) must be >= 48dp",
            bounds.height >= 48.dp,
        )
        rowNode.performClick()
        composeRule.waitForIdle()
        assertEquals("p1", clicked?.anchorPostId)
    }

    @Test
    fun feedErrorBannerRetry_callsOnGapPromptClickWhenGapIsOpen() {
        var refreshCount = 0
        var gapRetryAnchor: String? = null
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        selectedGroupId = "following",
                        errorMessage = "补拉失败",
                        items = listOf(
                            FeedItem.Post(post("p3", "2026-12-24T12:00:00Z")),
                            FeedItem.GapPrompt(groupId = "following", anchorPostId = "p1"),
                            FeedItem.Post(post("p1", "2026-12-24T10:00:00Z")),
                        ),
                    ),
                    onRefresh = { refreshCount++ },
                    onLoadMore = {},
                    onSelectGroup = {},
                    onGapPromptClick = { gapRetryAnchor = it.anchorPostId },
                )
            }
        }
        composeRule.onNodeWithTag("feed_error_banner_retry").performClick()
        composeRule.waitForIdle()
        assertEquals("p1", gapRetryAnchor)
        assertEquals(0, refreshCount)
    }

    // ---- P1 #5: RippoShimmerSkeleton reduced motion + DiscoverScreen error state ----

    @Test
    fun shimmerProgress_returnsStaticZeroWhenMotionDisabledOrSystemScaleZero() {
        var explicitDisabledProgress = -1f
        var systemDisabledProgress = -1f
        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        val previousScale = Settings.Global.getFloat(
            appContext.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
        try {
            Settings.Global.putFloat(
                appContext.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                0f,
            )
            assertFalse(isRippoShimmerSystemMotionEnabled(appContext))
            composeRule.setContent {
                RippoTheme {
                    explicitDisabledProgress = rememberRippoShimmerProgress(motionEnabled = false)
                    systemDisabledProgress = rememberRippoShimmerProgress(motionEnabled = true)
                    RippoShimmerListSkeleton(rows = 2, motionEnabled = false)
                }
            }
            composeRule.mainClock.advanceTimeBy(600L)
            composeRule.waitForIdle()
            assertEquals(0f, explicitDisabledProgress, 0f)
            assertEquals(0f, systemDisabledProgress, 0f)
            composeRule.onAllNodes(
                androidx.compose.ui.test.hasTestTag(RippoShimmerBlockTestTag),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().let { nodes ->
                assertTrue("Expected static skeleton placeholder blocks", nodes.isNotEmpty())
            }
        } finally {
            Settings.Global.putFloat(
                appContext.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                previousScale,
            )
        }
    }

    @Test
    fun discoverScreen_showsErrorRetryCardInsteadOfEmptyWhenErrorMessagePresent() {
        var refreshCount = 0
        composeRule.setContent {
            RippoTheme {
                DiscoverScreen(
                    state = DiscoverUiState(
                        selectedTab = DiscoverTab.HOT_SEARCH,
                        isLoading = false,
                        hotSearches = emptyList(),
                    ),
                    callbacks = DiscoverCallbacks(onRefresh = { refreshCount++ }),
                    motionEnabled = false,
                    errorMessage = "网络连接超时",
                )
            }
        }
        composeRule.onNodeWithTag("discover_error_hot").assertIsDisplayed()
        composeRule.onNodeWithText("热搜加载失败").assertIsDisplayed()
        composeRule.onNodeWithText("网络连接超时").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_empty_hot").assertDoesNotExist()
        composeRule.onNodeWithText("暂无热搜").assertDoesNotExist()
        composeRule.onNodeWithText("重试").performClick()
        composeRule.waitForIdle()
        assertEquals(1, refreshCount)
    }

    // ---- P2: RippoMediaGrid +N overlay polish & video play icon suppression ----

    @Test
    fun mediaGrid_foldBadge_hasScrimAndA11yDescription_andSuppressesVideoPlayIconOnNinthCell() {
        assertEquals(0.55f, RIPPO_MEDIA_FOLD_SCRIM_ALPHA, 0f)
        val mixedMedia = (1..12).map { index ->
            RippoMedia(
                id = "m$index",
                type = if (index == 9) MediaType.VIDEO else MediaType.IMAGE,
                thumbnailUrl = "",
                originalUrl = "",
                width = 100,
                height = 100,
                durationSec = if (index == 9) 42 else 0,
            )
        }
        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    RippoMediaGrid(media = mixedMedia, onMediaClick = { _, _ -> })
                }
            }
        }
        composeRule.onNodeWithTag("rippo_media_fold_badge", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("+3")
            .assertContentDescriptionEquals("还有 3 张图片")
        // 第 9 格虽为视频，但叠加 "+3" 时不得在中心渲染视频播放图标，避免重叠。
        composeRule.onNodeWithTag("rippo_media_video_play_icon", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    private fun maxRgbDelta(a: Color, b: Color): Int {
        val dr = abs((a.red * 255f).toInt() - (b.red * 255f).toInt())
        val dg = abs((a.green * 255f).toInt() - (b.green * 255f).toInt())
        val db = abs((a.blue * 255f).toInt() - (b.blue * 255f).toInt())
        return maxOf(dr, dg, db)
    }

    private fun post(id: String, createdAt: String): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u1", screenName = "Tester"),
        text = "post $id",
        createdAt = createdAt,
    )

    private class FakeRemote(var pages: Map<String?, TimelinePage>) : TimelineRemoteSource {
        override suspend fun fetchFollowing(maxId: String?, count: Int): TimelinePage =
            pages[maxId] ?: TimelinePage(emptyList())

        override suspend fun fetchGroups(): List<FeedGroup> = emptyList()

        override suspend fun fetchGroupTimeline(groupId: String, maxId: String?, count: Int): TimelinePage =
            fetchFollowing(maxId, count)
    }

    private class NoOpFilter : PostFilterEvaluator {
        override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean = false
    }

    private class InMemoryReadStore : ReadPositionStore {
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
