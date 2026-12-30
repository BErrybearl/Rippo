package dev.rippo.app

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiFeedGroup
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.ui.navigation.HOME_REFRESH_DEDUP_WINDOW_MS
import dev.rippo.app.ui.navigation.HOME_TOP_OFFSET_THRESHOLD_PX
import dev.rippo.app.ui.navigation.HomeReselectPlan
import dev.rippo.app.ui.navigation.RippoMainShell
import dev.rippo.app.ui.navigation.SCROLL_TO_TOP_TRIGGERS_SAVER
import dev.rippo.app.ui.navigation.resolveHomeReselectPlan
import dev.rippo.app.ui.navigation.shouldFireDedupedRefresh
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NavTabReselectTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun resolveHomeReselectPlan_scrolledDown_scrollsToTopWithoutSurpriseRefresh() {
        val plan = resolveHomeReselectPlan(
            firstVisibleItemIndex = 3,
            firstVisibleItemScrollOffset = 40,
            homeTabReselectAction = "SCROLL_TO_TOP",
        )
        assertEquals(
            HomeReselectPlan(
                shouldRefresh = false,
                shouldScrollToTop = true,
                shouldResetCollapse = true,
            ),
            plan,
        )
    }

    @Test
    fun resolveHomeReselectPlan_atTop_alwaysRefreshesEvenWithScrollToTopDefault() {
        val planAtZero = resolveHomeReselectPlan(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffset = 0,
            homeTabReselectAction = "SCROLL_TO_TOP",
        )
        assertEquals(
            HomeReselectPlan(
                shouldRefresh = true,
                shouldScrollToTop = false,
                shouldResetCollapse = false,
            ),
            planAtZero,
        )

        val planNearTop = resolveHomeReselectPlan(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffset = HOME_TOP_OFFSET_THRESHOLD_PX,
            homeTabReselectAction = "SCROLL_TO_TOP",
        )
        assertTrue(planNearTop.shouldRefresh)
        assertFalse(planNearTop.shouldScrollToTop)
    }

    @Test
    fun resolveHomeReselectPlan_scrolledDownWithRefreshPref_scrollsAndRefreshes() {
        val plan = resolveHomeReselectPlan(
            firstVisibleItemIndex = 2,
            firstVisibleItemScrollOffset = 10,
            homeTabReselectAction = "REFRESH",
        )
        assertTrue(plan.shouldRefresh)
        assertTrue(plan.shouldScrollToTop)
        assertTrue(plan.shouldResetCollapse)
    }

    @Test
    fun resolveHomeReselectPlan_doubleTapRespectsDoubleTapRefreshPref() {
        val enabled = resolveHomeReselectPlan(
            firstVisibleItemIndex = 4,
            firstVisibleItemScrollOffset = 0,
            homeTabReselectAction = "SCROLL_TO_TOP",
            fromDoubleTap = true,
            doubleTapHomeRefresh = true,
        )
        assertTrue(enabled.shouldRefresh)
        assertTrue(enabled.shouldScrollToTop)

        val disabled = resolveHomeReselectPlan(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffset = 0,
            homeTabReselectAction = "SCROLL_TO_TOP",
            fromDoubleTap = true,
            doubleTapHomeRefresh = false,
        )
        assertFalse(disabled.shouldRefresh)
        assertFalse(disabled.shouldScrollToTop)
    }

    @Test
    fun shouldFireDedupedRefresh_deduplicatesWithinWindowAndAllowsAfterWindow() {
        assertTrue(shouldFireDedupedRefresh(lastTriggerMs = 0L, nowMs = 100L))
        assertFalse(shouldFireDedupedRefresh(lastTriggerMs = 1_000L, nowMs = 1_150L))
        assertFalse(
            shouldFireDedupedRefresh(
                lastTriggerMs = 1_000L,
                nowMs = 1_000L + HOME_REFRESH_DEDUP_WINDOW_MS - 1L,
            ),
        )
        assertTrue(
            shouldFireDedupedRefresh(
                lastTriggerMs = 1_000L,
                nowMs = 1_000L + HOME_REFRESH_DEDUP_WINDOW_MS,
            ),
        )
    }

    @Test
    fun scrollToTopTriggersSaver_preservesCountsAcrossSaveAndRestore() {
        val original = mutableStateMapOf(
            UiBottomTab.HOME to 4,
            UiBottomTab.GROUPS to 1,
            UiBottomTab.DISCOVER to 2,
            UiBottomTab.MESSAGE to 5,
            UiBottomTab.PROFILE to 3,
        )
        val allowAll = SaverScope { true }
        val saved = with(SCROLL_TO_TOP_TRIGGERS_SAVER) { allowAll.save(original) }
        val restored = SCROLL_TO_TOP_TRIGGERS_SAVER.restore(saved!!)!!

        assertEquals(4, restored[UiBottomTab.HOME])
        assertEquals(1, restored[UiBottomTab.GROUPS])
        assertEquals(2, restored[UiBottomTab.DISCOVER])
        assertEquals(5, restored[UiBottomTab.MESSAGE])
        assertEquals(3, restored[UiBottomTab.PROFILE])
    }

    @Test
    fun homeReselect_scrolledDownReturnsToTopAndAtTopRefreshesOnceOnDoubleTap() {
        val repo = CountingNavSampleRepository(20)
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = repo,
                    visibleTabs = listOf(
                        UiBottomTab.HOME,
                        UiBottomTab.GROUPS,
                        UiBottomTab.DISCOVER,
                        UiBottomTab.MESSAGE,
                        UiBottomTab.PROFILE,
                    ),
                    preferences = RippoPreferences(
                        state = RippoPreferencesState(
                            visibleTabs = BottomTab.entries,
                            startupTab = BottomTab.HOME,
                            homeTabReselectAction = "SCROLL_TO_TOP",
                            doubleTapHomeRefresh = true,
                            autoHideTopBar = false,
                        ),
                    ),
                )
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("post_card_p1")).fetchSemanticsNodes().isNotEmpty()
        }
        val initialCalls = repo.timelineCalls

        // Scroll down and tap HOME once -> scrolls to top, no surprise refresh.
        val verticalList = hasTestTag("feed_lazy_column")
        composeRule.onNode(verticalList).performScrollToNode(hasTestTag("post_card_p10"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tab_HOME").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onNode(verticalList).fetchSemanticsNode()
                .config[SemanticsProperties.VerticalScrollAxisRange].value() <= 50f
        }
        composeRule.waitForIdle()
        assertEquals(initialCalls, repo.timelineCalls)

        // At top, tap HOME once -> refreshes immediately.
        composeRule.onNodeWithTag("bottom_tab_HOME").performClick()
        composeRule.waitUntil(5_000) { repo.timelineCalls == initialCalls + 1 }
        composeRule.waitForIdle()
        assertEquals(initialCalls + 1, repo.timelineCalls)
    }

    @Test
    fun rippoNavGraph_wiresSaveableTriggersAndSmartReselectForAllTabs() {
        val nav = navigationSource()
        val compact = nav.replace(Regex("\\s+"), " ")

        assertTrue(compact.contains("rememberSaveable(saver = SCROLL_TO_TOP_TRIGGERS_SAVER)"))
        assertTrue(compact.contains("resolveHomeReselectPlan("))
        assertTrue(compact.contains("shouldFireDedupedRefresh("))
        assertTrue(compact.contains("UiBottomTab.GROUPS -> { feedScrollCollapseState.reset() feedViewModel.refreshGroupsPage()"))
        assertTrue(compact.contains("UiBottomTab.DISCOVER -> { feedScrollCollapseState.reset() discoverViewModel.refresh()"))
        assertTrue(compact.contains("UiBottomTab.MESSAGE -> { feedScrollCollapseState.reset() messageViewModel.refresh()"))
        assertTrue(compact.contains("UiBottomTab.PROFILE -> { feedScrollCollapseState.reset() profileViewModel.refresh(refreshActiveTab = true)"))
    }

    @Test
    fun homeDoubleTap_atTop_deduplicatesIntoSingleRefresh() {
        val repo = CountingNavSampleRepository(20)
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = repo,
                    visibleTabs = listOf(UiBottomTab.HOME, UiBottomTab.GROUPS, UiBottomTab.MESSAGE),
                    preferences = RippoPreferences(
                        state = RippoPreferencesState(
                            visibleTabs = listOf(BottomTab.HOME, BottomTab.GROUPS, BottomTab.MESSAGE),
                            startupTab = BottomTab.HOME,
                            homeTabReselectAction = "SCROLL_TO_TOP",
                            doubleTapHomeRefresh = true,
                            autoHideTopBar = false,
                        ),
                    ),
                )
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("post_card_p1")).fetchSemanticsNodes().isNotEmpty()
        }
        val initialCalls = repo.timelineCalls

        // Double tap HOME rapidly at top (same frame window).
        composeRule.onNodeWithTag("bottom_tab_HOME").performClick()
        composeRule.onNodeWithTag("bottom_tab_HOME").performClick()
        composeRule.waitUntil(5_000) { repo.timelineCalls >= initialCalls + 1 }
        composeRule.waitForIdle()
        assertEquals(initialCalls + 1, repo.timelineCalls)
    }

    private fun mainSource(relativePath: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val appPath = File(dir, "app/src/main/java/$relativePath")
            if (appPath.isFile) return appPath.readText(Charsets.UTF_8)
            val modulePath = File(dir, "src/main/java/$relativePath")
            if (modulePath.isFile) return modulePath.readText(Charsets.UTF_8)
            dir = dir.parentFile ?: return@repeat
        }
        error("Cannot find $relativePath from ${System.getProperty("user.dir")}")
    }

    /** R3-5：导航实现拆分到 RippoRoute.kt / RippoNavigator.kt / routes 目录，校验时合并读取。 */
    private fun navigationSource(): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val navRoot = File(dir, "app/src/main/java/dev/rippo/app/ui/navigation")
            if (navRoot.isDirectory) {
                val base = listOf("RippoNavGraph.kt", "RippoRoute.kt", "RippoNavigator.kt")
                    .map { File(navRoot, it) }
                val routes = File(navRoot, "routes")
                    .listFiles { file -> file.isFile && file.extension == "kt" }
                    .orEmpty()
                    .sortedBy { it.name }
                return (base + routes).joinToString("\n") { it.readText(Charsets.UTF_8) }
            }
            dir = dir.parentFile ?: return@repeat
        }
        error("Cannot find navigation sources from ${System.getProperty("user.dir")}")
    }
}

private class CountingNavSampleRepository(count: Int) : FeedRepository {
    var timelineCalls = 0
    private val posts = (1..count).map { idx ->
        UiPost(
            id = "p$idx",
            author = UiUser(id = "u$idx", screenName = "作者$idx"),
            text = "测试微博内容 $idx",
            createdAt = "${idx}分钟前",
            source = "Android",
        )
    }

    override suspend fun getGroups(): List<UiFeedGroup> = listOf(
        UiFeedGroup(id = "all", title = "全部关注", isSystem = true),
    )

    override suspend fun getTimeline(groupId: String, cursor: String?): List<UiPost> {
        timelineCalls += 1
        return posts
    }
}
