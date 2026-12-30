package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiFeedGroup
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.ui.navigation.RippoMainShell
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.6 Item #4 regression tests:
 * Returning from FollowList / secondary routes (via top-bar back or drawer launch)
 * must keep MainTabs mounted on the exact active tab with the drawer closed and
 * ZERO HOME-tab flash, blank frame, or wrong-tab jump.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V66BackNavigationFlashTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val fullUiTabs = listOf(
        UiBottomTab.HOME,
        UiBottomTab.GROUPS,
        UiBottomTab.MESSAGE,
        UiBottomTab.PROFILE,
    )

    private val fullDomainTabs = listOf(
        BottomTab.HOME,
        BottomTab.GROUPS,
        BottomTab.MESSAGE,
        BottomTab.PROFILE,
    )

    @Test
    fun profileTab_openFollowingFromDrawer_backNeverFlashesHomeOrDrawer() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = BackFlashSampleRepository(),
                    visibleTabs = fullUiTabs,
                    preferences = RippoPreferences(
                        state = RippoPreferencesState(
                            visibleTabs = fullDomainTabs,
                            startupTab = BottomTab.PROFILE,
                            predictiveBackEnabled = false,
                        )
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("profile_root").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tab_PROFILE").assertIsSelected()
        composeRule.onAllNodesWithTag("post_card_p1").assertCountEqualsZero()

        // Open drawer -> tap 我的关注 -> enters FollowList.
        composeRule.onNodeWithTag("profile_drawer_button").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("drawer_menu_following")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("drawer_menu_following").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("follow_list_top_bar")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // Step frame-by-frame across the full pop transition (320ms+).
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithTag("follow_list_back").performClick()
            repeat(24) {
                composeRule.mainClock.advanceTimeBy(16L)
                // Neither HOME feed nor an open drawer may flash on any transition frame.
                composeRule.onAllNodesWithTag("post_card_p1").assertCountEqualsZero()
                assertDrawerClosed()
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("profile_root").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tab_PROFILE").assertIsSelected()
        composeRule.onAllNodesWithTag("follow_list_top_bar").assertCountEqualsZero()
        composeRule.onAllNodesWithTag("post_card_p1").assertCountEqualsZero()
        assertDrawerClosed()
    }

    @Test
    fun startOnHome_switchToProfile_openFollowing_backStaysOnProfileWithoutHomeFlash() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = BackFlashSampleRepository(),
                    visibleTabs = fullUiTabs,
                    preferences = RippoPreferences(
                        state = RippoPreferencesState(
                            visibleTabs = fullDomainTabs,
                            startupTab = BottomTab.HOME,
                            predictiveBackEnabled = false,
                        )
                    ),
                )
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("post_card_p1")).fetchSemanticsNodes().isNotEmpty()
        }

        // Switch from HOME -> PROFILE so HOME is already visited in memory.
        composeRule.onNodeWithTag("bottom_tab_PROFILE").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("profile_root")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_tab_PROFILE").assertIsSelected()

        // Open drawer -> 我的关注 -> FollowList.
        composeRule.onNodeWithTag("profile_drawer_button").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("drawer_menu_following")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("drawer_menu_following").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("follow_list_top_bar")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // Pop back while inspecting transition frames: HOME card & open drawer must never appear.
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithTag("follow_list_back").performClick()
            repeat(24) {
                composeRule.mainClock.advanceTimeBy(16L)
                composeRule.onAllNodesWithTag("post_card_p1").assertCountEqualsZero()
                assertDrawerClosed()
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("profile_root").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tab_PROFILE").assertIsSelected()
        composeRule.onAllNodesWithTag("post_card_p1").assertCountEqualsZero()
        assertDrawerClosed()
    }

    @Test
    fun messageTab_multiLevelPostDetailToUserProfileAndBack_restoresExactTab() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = BackFlashSampleRepository(),
                    visibleTabs = fullUiTabs,
                    preferences = RippoPreferences(
                        state = RippoPreferencesState(
                            visibleTabs = fullDomainTabs,
                            startupTab = BottomTab.HOME,
                            predictiveBackEnabled = false,
                        )
                    ),
                )
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("post_card_p1")).fetchSemanticsNodes().isNotEmpty()
        }

        // Open PostDetail -> UserProfile -> back to PostDetail -> back to HOME.
        composeRule.onNodeWithTag("post_card_p1").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("detail_back_button")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_author_name", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("user_profile_top_bar")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // Pop UserProfile -> must land on PostDetail (not skip straight to HOME).
        composeRule.onNodeWithTag("user_profile_back").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("user_profile_top_bar")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_back_button").assertIsDisplayed()

        // Pop PostDetail -> must land cleanly back on HOME.
        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("detail_back_button")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("post_card_p1").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tab_HOME").assertIsSelected()
    }

    @Test
    fun visibleTabsChange_keepsSelectedProfileTabWithoutJumpingToMessageOrHome() {
        var tabs by mutableStateOf(fullUiTabs)
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = BackFlashSampleRepository(),
                    visibleTabs = tabs,
                    preferences = RippoPreferences(
                        state = RippoPreferencesState(
                            visibleTabs = fullDomainTabs,
                            startupTab = BottomTab.PROFILE,
                            predictiveBackEnabled = false,
                        )
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("profile_root").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tab_PROFILE").assertIsSelected()

        // Insert DISCOVER before MESSAGE, shifting PROFILE from index 3 -> index 4.
        composeRule.runOnIdle {
            tabs = listOf(
                UiBottomTab.HOME,
                UiBottomTab.GROUPS,
                UiBottomTab.DISCOVER,
                UiBottomTab.MESSAGE,
                UiBottomTab.PROFILE,
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("profile_root").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tab_PROFILE").assertIsSelected()
        composeRule.onAllNodesWithTag("post_card_p1").assertCountEqualsZero()
    }

    @Test
    fun rippoNavGraph_keepsMainTabsPersistentAndClosesDrawerImmediatelyOnNavigate() {
        val nav = mainSource("dev/rippo/app/ui/navigation/RippoNavGraph.kt")
        val compact = nav.replace(Regex("\\s+"), " ")

        assertTrue(compact.contains("val navTransition = updateTransition( targetState = navFrame,"))
        assertTrue(compact.contains("saveableStateHolder.SaveableStateProvider(0) { RippoRouteBody(RippoRoute.MainTabs, 0) }"))
        assertTrue(compact.contains("dragDismissUnderlay?.takeIf { it.route != RippoRoute.MainTabs }"))
        assertTrue(compact.contains("predictiveBackUnderlay?.takeIf { it.route != RippoRoute.MainTabs }"))
        assertTrue(compact.contains("if (baseStackEndIndex > 1 || activeImageViewerRoute != null) { Modifier.clearAndSetSemantics {} }"))
        assertTrue(compact.contains("val visitedMainTabKeys = remember {"))
        assertTrue(compact.contains("pushRoute(route) scope.launch { drawerState.snapTo(DrawerValue.Closed) }"))
        assertFalse(
            "drawerNavigate must not start a slow animateTo(Closed) race before pushing",
            compact.contains("fun drawerNavigate(route: RippoRoute) { closeDrawer() pushRoute(route) }"),
        )
    }

    private fun assertDrawerClosed() {
        val nodes = composeRule.onAllNodesWithTag("main_drawer_content").fetchSemanticsNodes()
        for (node in nodes) {
            assertTrue(
                "Drawer must stay closed/offscreen during back transition, got bounds=${node.boundsInRoot}",
                node.boundsInRoot.right <= 1f,
            )
        }
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountEqualsZero() {
        val count = fetchSemanticsNodes().size
        assertTrue("Expected 0 nodes, found $count", count == 0)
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
}

private class BackFlashSampleRepository : FeedRepository {
    private val posts = (1..8).map { idx ->
        UiPost(
            id = "p$idx",
            author = UiUser(id = "u$idx", screenName = "作者$idx"),
            text = "测试微博内容 $idx",
            createdAt = "${idx}分钟前",
            source = "Android客户端",
        )
    }

    override suspend fun getGroups(): List<UiFeedGroup> = listOf(
        UiFeedGroup(id = "all", title = "全部关注", isSystem = true),
    )

    override suspend fun getTimeline(groupId: String, cursor: String?): List<UiPost> = posts
}
