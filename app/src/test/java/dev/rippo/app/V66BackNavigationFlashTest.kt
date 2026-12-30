package dev.rippo.app

import androidx.compose.foundation.lazy.LazyListState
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
import dev.rippo.app.data.api.WeiboUserProfile
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.navigation.RippoMainShell
import dev.rippo.app.ui.profile.UserProfileRoute
import dev.rippo.app.ui.viewmodel.UserProfileDataSource
import dev.rippo.app.ui.viewmodel.UserProfileViewModel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
        val nav = navigationSource()
        val compact = nav.replace(Regex("\\s+"), " ")

        assertTrue(compact.contains("val navTransition = updateTransition( targetState = navFrame,"))
        assertTrue(compact.contains("saveableStateHolder.SaveableStateProvider(0) { RippoRouteBody(RippoRoute.MainTabs, 0, env) }"))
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

    @Test
    fun userProfileRoute_withHoistedViewModelAndListState_neverFlashesLoadingOrRefetchesOnReturn() {
        val fakeSource = CountingUserProfileDataSource()
        val hostScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val viewModel = UserProfileViewModel(
            dataSource = fakeSource,
            uid = "u_blogger",
            screenName = "测试博主",
            coroutineScope = hostScope,
        )
        val listState = LazyListState()
        var showUserProfile by mutableStateOf(true)
        var showPredictiveUnderlay by mutableStateOf(false)

        composeRule.setContent {
            RippoTheme {
                if (showPredictiveUnderlay) {
                    UserProfileRoute(
                        uid = "u_blogger",
                        screenName = "测试博主",
                        actionApi = null,
                        onBack = {},
                        onOpenPost = {},
                        externalViewModel = viewModel,
                        externalListState = listState,
                    )
                }
                if (showUserProfile) {
                    UserProfileRoute(
                        uid = "u_blogger",
                        screenName = "测试博主",
                        actionApi = null,
                        onBack = {},
                        onOpenPost = {},
                        externalViewModel = viewModel,
                        externalListState = listState,
                    )
                }
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("user_profile_name")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(1, fakeSource.profileCalls)
        assertEquals(1, fakeSource.postsCalls)

        // Scroll down inside the blogger's profile before opening a post.
        composeRule.runOnIdle { runBlocking { listState.scrollToItem(4, 24) } }
        composeRule.waitForIdle()
        val savedIndex = listState.firstVisibleItemIndex
        val savedOffset = listState.firstVisibleItemScrollOffset
        assertTrue("Profile list should be scrolled down", savedIndex > 0)

        // Simulate PostDetail pushed on top (UserProfile leaves composition).
        showUserProfile = false
        composeRule.waitForIdle()

        // Simulate predictive back underlay appearing during swipe.
        showPredictiveUnderlay = true
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("user_profile_loading").assertCountEqualsZero()
        composeRule.onNodeWithTag("user_profile_list").assertIsDisplayed()
        assertEquals(1, fakeSource.profileCalls)
        assertEquals(1, fakeSource.postsCalls)

        // Simulate predictive commit clearing underlay and mounting UserProfile again.
        showPredictiveUnderlay = false
        showUserProfile = true
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("user_profile_loading").assertCountEqualsZero()
        composeRule.onNodeWithTag("user_profile_list").assertIsDisplayed()
        assertEquals(1, fakeSource.profileCalls)
        assertEquals(1, fakeSource.postsCalls)
        assertEquals(savedIndex, listState.firstVisibleItemIndex)
        assertEquals(savedOffset, listState.firstVisibleItemScrollOffset)
    }

    @Test
    fun userProfileToPostDetail_backNeverFlashesHomeOrLoadingSpinner() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = BackFlashSampleRepository(),
                    visibleTabs = fullUiTabs,
                    preferences = RippoPreferences(
                        state = RippoPreferencesState(
                            visibleTabs = fullDomainTabs,
                            startupTab = BottomTab.HOME,
                            predictiveBackEnabled = true,
                        )
                    ),
                )
            }
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("post_card_p1")).fetchSemanticsNodes().isNotEmpty()
        }

        // Open PostDetail -> UserProfile.
        composeRule.onNodeWithTag("post_card_p1").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("detail_back_button")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("detail_author_name", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("user_profile_top_bar")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // Step frame-by-frame popping UserProfile back to PostDetail (verifies no HOME or loading flash).
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithTag("user_profile_back").performClick()
            repeat(24) {
                composeRule.mainClock.advanceTimeBy(16L)
                composeRule.onAllNodesWithTag("user_profile_loading").assertCountEqualsZero()
                composeRule.onAllNodesWithTag("post_card_p1").assertCountEqualsZero()
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_back_button").assertIsDisplayed()
    }

    @Test
    fun rippoNavGraph_hoistsUserProfileFollowListAndSuperTopicStatesByEntryId() {
        val nav = navigationSource()
        val compact = nav.replace(Regex("\\s+"), " ")

        // R3-5：路由状态改由 RippoNavigatorState 持有，ViewModel 改由路由级 owner + viewModel() 持有；
        // 按 entryId 缓存 UI 状态；pop 时标记 retiring，退出帧离开组合后经 releaseRouteOwner 清理 owner 与状态 map。
        assertTrue(compact.contains("val userProfileRouteStates = mutableMapOf<Int, UserProfileRouteState>()"))
        assertTrue(compact.contains("val followListRouteStates = mutableMapOf<Int, FollowListRouteState>()"))
        assertTrue(compact.contains("val superTopicRouteStates = mutableMapOf<Int, SuperTopicRouteState>()"))
        assertTrue(compact.contains("retiringEntryIds += poppedEntryId"))
        assertTrue(compact.contains("fun releaseRouteOwner(entryId: Int)"))
        assertTrue(compact.contains("userProfileRouteStates.remove(entryId)"))
        assertTrue(compact.contains("followListRouteStates.remove(entryId)"))
        assertTrue(compact.contains("superTopicRouteStates.remove(entryId)"))
        assertTrue(compact.contains("routeOwners.remove(entryId)?.clear()"))
        assertTrue(compact.contains("onRouteFrameDisposed(frame.generation)"))
        assertTrue(compact.contains("viewModelStoreOwner = routeViewModelOwner(routeEntryId)"))
        assertTrue(compact.contains("externalViewModel = userProfileViewModel,"))
        assertTrue(compact.contains("externalListState = userProfileRouteState.listState,"))
        assertTrue(compact.contains("externalViewModel = followListViewModel,"))
        assertTrue(compact.contains("externalListState = followListRouteState.listState,"))
        assertTrue(compact.contains("externalViewModel = superTopicViewModel,"))
        assertTrue(compact.contains("externalListState = superTopicRouteState.listState,"))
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

private class CountingUserProfileDataSource : UserProfileDataSource {
    var profileCalls = 0
    var postsCalls = 0

    override suspend fun fetchUserProfile(uid: String): WeiboUserProfile {
        profileCalls += 1
        return WeiboUserProfile(
            user = RippoUser(id = uid, screenName = "测试博主", verified = true),
            description = "测试简介",
            followersCount = 100,
            followingCount = 50,
            postsCount = 10,
            location = "北京",
        )
    }

    override suspend fun fetchUserPosts(uid: String, sinceId: String?): List<RippoPost> {
        postsCalls += 1
        return (1..10).map { idx ->
            RippoPost(
                id = "bp$idx",
                author = RippoUser(id = uid, screenName = "测试博主"),
                text = "博主微博内容 $idx",
                createdAt = "${idx}分钟前",
                source = "Android",
            )
        }
    }

    override suspend fun searchUsers(query: String): List<RippoUser> = emptyList()

    override suspend fun resolveUserUidByScreenName(screenName: String): String? = null
}
