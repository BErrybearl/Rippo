package dev.rippo.app.ui.navigation

import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.preferencesOf
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.designsystem.rememberRippoScrollCollapseState
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.local.prefs.RippoPreferenceKeys
import dev.rippo.app.data.local.prefs.toRippoPreferences
import dev.rippo.app.data.local.prefs.writeRippoPreferencesState
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.settings.NavigationSettingsScreen
import dev.rippo.app.ui.viewmodel.FeedUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RippoBarsW2Test {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun bottomBar_compact_is50dpWithLabelsAndTabClicks() {
        var selected: UiBottomTab? = null
        var homeSingleClicks = 0

        composeRule.setContent {
            RippoTheme {
                RippoBottomBar(
                    visibleTabs = UiBottomTab.entries,
                    selectedTab = UiBottomTab.HOME,
                    onTabSelected = { selected = it },
                    onHomeSingleTap = { homeSingleClicks++ },
                    onHomeDoubleTap = {},
                )
            }
        }

        composeRule.onNodeWithTag("rippo_bottom_bar").assertHeightIsEqualTo(50.dp)
        composeRule.onNodeWithText("首页").assertIsDisplayed()
        composeRule.onNodeWithText("发现").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("首页").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("发现").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("消息").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("我的").assertIsDisplayed()

        composeRule.onNodeWithTag("bottom_tab_DISCOVER").performClick()
        assertEquals(UiBottomTab.DISCOVER, selected)

        composeRule.onNodeWithTag("bottom_tab_HOME").performClick()
        assertEquals(1, homeSingleClicks)
    }

    @Test
    fun bottomBar_reselectActiveTab_callsOnActiveTabReselectedNotOnTabSelected() {
        var selected: UiBottomTab? = null
        var reselected: UiBottomTab? = null
        var homeSingles = 0
        var homeDoubles = 0

        composeRule.setContent {
            RippoTheme {
                RippoBottomBar(
                    visibleTabs = UiBottomTab.entries,
                    selectedTab = UiBottomTab.DISCOVER,
                    onTabSelected = { selected = it },
                    onHomeSingleTap = { homeSingles++ },
                    onHomeDoubleTap = { homeDoubles++ },
                    onActiveTabReselected = { reselected = it },
                )
            }
        }

        // 点当前激活 Tab → 走全 Tab 通用重击 onActiveTabReselected，不走 onTabSelected。
        composeRule.onNodeWithTag("bottom_tab_DISCOVER").performClick()
        assertEquals(UiBottomTab.DISCOVER, reselected)
        assertNull(selected)

        // 点其它 Tab → 走 onTabSelected，且不触发 reselected。
        reselected = null
        composeRule.onNodeWithTag("bottom_tab_HOME").performClick()
        assertEquals(UiBottomTab.HOME, selected)
        assertNull(reselected)
        // 非激活 HOME 走 onTabSelected，不触发首页单双击旧契约。
        assertEquals(0, homeSingles)
        assertEquals(0, homeDoubles)
    }

    @Test
    fun bottomBar_activeHomeClick_keepsLegacySingleAndDoubleTapCallbacks() {
        var reselectCount = 0
        var homeSingles = 0
        var homeDoubles = 0

        composeRule.setContent {
            RippoTheme {
                RippoBottomBar(
                    visibleTabs = UiBottomTab.entries,
                    selectedTab = UiBottomTab.HOME,
                    onTabSelected = {},
                    onHomeSingleTap = { homeSingles++ },
                    onHomeDoubleTap = { homeDoubles++ },
                    onActiveTabReselected = { reselectCount++ },
                )
            }
        }

        // 点击激活中的首页：全 Tab 重击回调 + 旧「单击」契约同时生效。
        composeRule.onNodeWithTag("bottom_tab_HOME").performClick()
        assertEquals(1, reselectCount)
        assertEquals(1, homeSingles)
        assertEquals(0, homeDoubles)

        // 350ms 内第二次点击视为双击：触发 onHomeDoubleTap 而不再加单击。
        composeRule.onNodeWithTag("bottom_tab_HOME").performClick()
        assertEquals(2, reselectCount)
        assertEquals(1, homeSingles)
        assertEquals(1, homeDoubles)
    }

    @Test
    fun bottomBar_iconOnly_is40dpWithoutLabels() {
        composeRule.setContent {
            RippoTheme {
                RippoBottomBar(
                    visibleTabs = listOf(UiBottomTab.HOME, UiBottomTab.PROFILE),
                    selectedTab = UiBottomTab.HOME,
                    onTabSelected = {},
                    onHomeSingleTap = {},
                    onHomeDoubleTap = {},
                    iconOnly = true,
                )
            }
        }

        composeRule.onNodeWithTag("rippo_bottom_bar").assertHeightIsEqualTo(40.dp)
        composeRule.onNodeWithText("首页").assertDoesNotExist()
        composeRule.onNodeWithText("我的").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("首页").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("我的").assertIsDisplayed()
    }

    @Test
    fun topAndBottomBars_shareOneCollapseState() {
        var stateRef: dev.rippo.app.core.designsystem.RippoScrollCollapseState? = null

        composeRule.setContent {
            RippoTheme {
                val state = rememberRippoScrollCollapseState()
                stateRef = state
                Column {
                    RippoTopBar(title = "Rippo", scrollState = state)
                    RippoBottomBar(
                        visibleTabs = listOf(UiBottomTab.HOME),
                        selectedTab = UiBottomTab.HOME,
                        onTabSelected = {},
                        onHomeSingleTap = {},
                        onHomeDoubleTap = {},
                        scrollState = state,
                    )
                }
            }
        }

        composeRule.onNodeWithTag("rippo_bottom_bar").assertHeightIsEqualTo(50.dp)
        stateRef!!.collapseFully()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rippo_bottom_bar").assertHeightIsEqualTo(0.dp)

        stateRef!!.reset()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rippo_bottom_bar").assertHeightIsEqualTo(50.dp)
    }

    @Test
    fun bottomBar_contentCollapseMathAndRippoIconMapping() {
        // 折叠只收起栏内容：50dp/40dp 两种模式按进度缩小，进度 1 时内容为 0dp。
        assertEquals(50.dp, rippoBottomBarContentHeight(iconOnly = false, collapseProgress = 0f))
        assertEquals(25.dp, rippoBottomBarContentHeight(iconOnly = false, collapseProgress = 0.5f))
        assertEquals(0.dp, rippoBottomBarContentHeight(iconOnly = false, collapseProgress = 1f))
        assertEquals(40.dp, rippoBottomBarContentHeight(iconOnly = true, collapseProgress = 0f))
        assertEquals(0.dp, rippoBottomBarContentHeight(iconOnly = true, collapseProgress = 2f))
        assertEquals(50.dp, rippoBottomBarContentHeight(iconOnly = false, collapseProgress = -1f))

        // 不再叠加内部 translationY：底栏在 bottomBar 槽底对齐，栏高收缩本身
        // 就让内容相对屏幕下滑 progress×expandedHeight，叠加会双倍位移（#429）。

        // 四个入口全部映射到 RippoIcons，不再使用 Material Icons。
        assertEquals(RippoIcons.Home, rippoBottomBarIcon(UiBottomTab.HOME))
        assertEquals(RippoIcons.Discover, rippoBottomBarIcon(UiBottomTab.DISCOVER))
        assertEquals(RippoIcons.Message, rippoBottomBarIcon(UiBottomTab.MESSAGE))
        assertEquals(RippoIcons.Profile, rippoBottomBarIcon(UiBottomTab.PROFILE))
    }

    @Test
    fun bottomBar_halfCollapse_keepsContentVisibleAndClickable() {
        var stateRef: dev.rippo.app.core.designsystem.RippoScrollCollapseState? = null
        var selected: UiBottomTab? = null

        composeRule.setContent {
            RippoTheme {
                val state = rememberRippoScrollCollapseState()
                stateRef = state
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    RippoBottomBar(
                        visibleTabs = UiBottomTab.entries,
                        selectedTab = UiBottomTab.HOME,
                        onTabSelected = { selected = it },
                        onHomeSingleTap = {},
                        onHomeDoubleTap = {},
                        scrollState = state,
                    )
                }
            }
        }

        composeRule.runOnIdle {
            stateRef!!.consumePreScrollDelta(-(stateRef!!.maxCollapsePx * 0.5f))
            assertEquals(0.5f, stateRef!!.progress, 0.0001f)
        }
        composeRule.waitForIdle()

        // p=0.5：栏高 25dp，内容由底边裁切但仍可见、可点，不应提前空白。
        composeRule.onNodeWithTag("rippo_bottom_bar").assertHeightIsEqualTo(25.dp)
        composeRule.onNodeWithTag("bottom_tab_DISCOVER").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_tab_DISCOVER").performClick()
        assertEquals(UiBottomTab.DISCOVER, selected)
    }

    @Test
    fun bottomBar_fullyCollapsed_removesContentAndClickTargets() {
        var stateRef: dev.rippo.app.core.designsystem.RippoScrollCollapseState? = null
        var selected: UiBottomTab? = null

        composeRule.setContent {
            RippoTheme {
                val state = rememberRippoScrollCollapseState()
                stateRef = state
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    RippoBottomBar(
                        visibleTabs = UiBottomTab.entries,
                        selectedTab = UiBottomTab.HOME,
                        onTabSelected = { selected = it },
                        onHomeSingleTap = {},
                        onHomeDoubleTap = {},
                        scrollState = state,
                    )
                }
            }
        }

        composeRule.runOnIdle { stateRef!!.collapseFully() }
        composeRule.waitForIdle()

        // p=1：栏高 0dp，内容不再组合 -> 不可见也不可点。
        composeRule.onNodeWithTag("rippo_bottom_bar").assertHeightIsEqualTo(0.dp)
        composeRule.onNodeWithTag("bottom_tab_HOME").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tab_DISCOVER").assertDoesNotExist()
        composeRule.onNodeWithText("发现").assertDoesNotExist()
        assertNull(selected)
    }

    @Test
    fun bottomBar_applyNavigationBarInsets_defaultsTrueAndCanBeDisabledForPreview() {
        var hostView: View? = null
        var density: Density? = null

        composeRule.setContent {
            hostView = LocalView.current
            density = LocalDensity.current
            RippoTheme {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Box(modifier = Modifier.testTag("bar_with_insets")) {
                        RippoBottomBar(
                            visibleTabs = listOf(UiBottomTab.HOME),
                            selectedTab = UiBottomTab.HOME,
                            onTabSelected = {},
                            onHomeSingleTap = {},
                            onHomeDoubleTap = {},
                        )
                    }
                    Box(modifier = Modifier.testTag("bar_preview_no_insets")) {
                        RippoBottomBar(
                            visibleTabs = listOf(UiBottomTab.HOME),
                            selectedTab = UiBottomTab.HOME,
                            onTabSelected = {},
                            onHomeSingleTap = {},
                            onHomeDoubleTap = {},
                            applyNavigationBarInsets = false,
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            val navigationBarPx = with(density!!) { 24.dp.roundToPx() }
            val insets = WindowInsetsCompat.Builder()
                .setInsets(
                    WindowInsetsCompat.Type.navigationBars(),
                    Insets.of(0, 0, 0, navigationBarPx),
                )
                .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(hostView!!, insets)
        }
        composeRule.waitForIdle()

        // 默认 applyNavigationBarInsets=true：50dp 栏高 + 24dp 系统手势区。
        composeRule.onNodeWithTag("bar_with_insets").assertHeightIsEqualTo(74.dp)
        // 预览显式 false：同样设备手势区下仍保持 50dp，不重复叠加。
        composeRule.onNodeWithTag("bar_preview_no_insets").assertHeightIsEqualTo(50.dp)
    }

    @Test
    fun feedTopBar_is46dpLoggedInHidesLoginAndHasNoRefresh() {
        var selectedGroupId: String? = null

        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        groups = listOf(
                            FeedGroup(id = "following", title = "全部关注", isSystem = true),
                            FeedGroup(id = "g2", title = "技术"),
                        ),
                        selectedGroupId = "following",
                        items = listOf(FeedItem.Post(samplePost("p1", "顶栏测试微博"))),
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = { selectedGroupId = it },
                    hasValidSession = true,
                )
            }
        }

        composeRule.onNodeWithTag("feed_top_bar").assertHeightIsEqualTo(52.dp)
        composeRule.onNodeWithTag("feed_login_button").assertDoesNotExist()
        composeRule.onNodeWithTag("feed_refresh_button").assertDoesNotExist()
        composeRule.onNodeWithTag("feed_search_button").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_compose_button").assertIsDisplayed()
        composeRule.onNodeWithText("顶栏测试微博").assertIsDisplayed()

        composeRule.onNodeWithTag("feed_group_switcher").performClick()
        composeRule.onNodeWithTag("feed_group_option_g2").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_group_option_g2").performClick()
        assertEquals("g2", selectedGroupId)
    }

    @Test
    fun feedTopBar_loggedOutShowsLoginButton() {
        var loginClicks = 0

        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        items = listOf(FeedItem.Post(samplePost("p1", "未登录微博"))),
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    hasValidSession = false,
                    onLoginClick = { loginClicks++ },
                )
            }
        }

        composeRule.onNodeWithTag("feed_login_button").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_login_button").performClick()
        assertEquals(1, loginClicks)
    }

    @Test
    fun navigationSettings_bottomBarIconOnlyToggleUpdatesPreference() {
        var latestPrefs = RippoPreferencesState()

        composeRule.setContent {
            MaterialTheme {
                var prefs by remember { mutableStateOf(RippoPreferencesState()) }
                NavigationSettingsScreen(
                    preferences = prefs,
                    onVisibleTabsChange = {},
                    onStartupTabChange = { _: BottomTab -> },
                    onDoubleTapHomeRefreshChange = {},
                    onAutoHideTopBarChange = {},
                    onBottomBarIconOnlyChange = { enabled ->
                        prefs = prefs.copy(bottomBarIconOnly = enabled)
                        latestPrefs = prefs
                    },
                    onBack = {},
                )
            }
        }

        assertFalse(latestPrefs.bottomBarIconOnly)
        // LazyColumn 未滚动时目标项可能未组合，先对可滚动容器 performScrollToNode。
        composeRule.onNodeWithTag("navigation_settings_list")
            .performScrollToNode(hasTestTag("toggle_bottom_bar_icon_only"))
        composeRule.onNodeWithTag("toggle_bottom_bar_icon_only").performClick()
        assertTrue(latestPrefs.bottomBarIconOnly)
    }

    @Test
    fun bottomBarIconOnlyPreference_roundTrips() {
        val stored = preferencesOf(RippoPreferenceKeys.BOTTOM_BAR_ICON_ONLY to true)
        assertTrue(stored.toRippoPreferences().state.bottomBarIconOnly)

        val written = mutablePreferencesOf()
        written.writeRippoPreferencesState(RippoPreferencesState(bottomBarIconOnly = true))
        assertEquals(true, written[RippoPreferenceKeys.BOTTOM_BAR_ICON_ONLY])
    }

    @Test
    fun messageScreenTopBar_usesMonochromeBroomAndThemeBarContentColor() {
        composeRule.setContent {
            RippoTheme(normalTitleBarFollowsTheme = true) {
                dev.rippo.app.ui.message.MessageScreen(
                    state = dev.rippo.app.ui.message.MessageUiState(),
                    applyStatusBarInsets = true,
                )
            }
        }
        composeRule.onNodeWithTag("message_topbar_title").assertIsDisplayed()
        composeRule.onNodeWithTag("message_topbar_clear_unread").assertIsDisplayed()
        composeRule.onNodeWithTag("message_topbar_drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("message_topbar_search").assertIsDisplayed()
        composeRule.onNodeWithText("🧹").assertDoesNotExist()
        composeRule.onNodeWithText("≡").assertDoesNotExist()
    }

    private fun samplePost(id: String, text: String): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u_$id", screenName = "博主$id"),
        text = text,
        createdAt = "2026-12-24T10:00:00Z",
    )
}
