package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.navigation.DrawerCoverStyle
import dev.rippo.app.ui.navigation.RIPPO_COMPACT_TOP_NAV_BAR_HEIGHT
import dev.rippo.app.ui.navigation.RippoBottomBar
import dev.rippo.app.ui.navigation.RippoNavBarMode
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.ProfileCallbacks
import dev.rippo.app.ui.profile.ProfileScreen
import dev.rippo.app.ui.profile.ProfileUiState
import dev.rippo.app.ui.profile.extractAlbumMedia
import dev.rippo.app.ui.profile.isProfileLoggedOut
import dev.rippo.app.ui.settings.NavigationSettingsScreen
import dev.rippo.app.ui.viewmodel.ProfileAccountDetails
import dev.rippo.app.ui.viewmodel.ProfileDataSource
import dev.rippo.app.ui.viewmodel.ProfileLocalItems
import dev.rippo.app.ui.viewmodel.ProfileLocalStore
import dev.rippo.app.ui.viewmodel.ProfileSnapshot
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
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
class V63LayoutAndMeHubTest {

    @get:Rule
    val composeRule = createComposeRule()

    // -------------------------------------------------------------------------
    // Part A: Share-style「布局样式」controls
    // -------------------------------------------------------------------------

    @Test
    fun navigationSettings_exposesAllShareControls_andInvokesCallbacks() {
        var latestPrefs = RippoPreferencesState()
        var drawerCustomizeClicks = 0
        var dualCapsule = false
        var immersiveStatusBar = true
        var navBarFollowTheme = true
        var fastScroll = false
        var pipCloseLeft = false
        var hideShareFriends = false

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                var prefs by remember { mutableStateOf(RippoPreferencesState()) }
                NavigationSettingsScreen(
                    preferences = prefs,
                    onVisibleTabsChange = { prefs = prefs.copy(visibleTabs = it); latestPrefs = prefs },
                    onStartupTabChange = { prefs = prefs.copy(startupTab = it); latestPrefs = prefs },
                    onDoubleTapHomeRefreshChange = { prefs = prefs.copy(doubleTapHomeRefresh = it); latestPrefs = prefs },
                    onAutoHideTopBarChange = { prefs = prefs.copy(autoHideTopBar = it); latestPrefs = prefs },
                    onBack = {},
                    onNavBarModeChange = { prefs = prefs.copy(navBarMode = it); latestPrefs = prefs },
                    onHideNavBarOnScrollChange = { prefs = prefs.copy(hideNavBarOnScroll = it); latestPrefs = prefs },
                    onKeepTitleOnScrollChange = { prefs = prefs.copy(keepTitleOnScroll = it); latestPrefs = prefs },
                    onHomeFabModeChange = { prefs = prefs.copy(homeFabMode = it); latestPrefs = prefs },
                    onHideHotBlockChange = { prefs = prefs.copy(hideHotBlock = it); latestPrefs = prefs },
                    onHideHotSearchBlockChange = { prefs = prefs.copy(hideHotSearchBlock = it); latestPrefs = prefs },
                    onDrawerFromLeftChange = { prefs = prefs.copy(drawerFromLeft = it); latestPrefs = prefs },
                    onFabLeftChange = { prefs = prefs.copy(fabLeft = it); latestPrefs = prefs },
                    onDrawerCoverStyleChange = { prefs = prefs.copy(drawerCoverStyle = it); latestPrefs = prefs },
                    onHideFrequentVisitsChange = { prefs = prefs.copy(hideFrequentVisits = it); latestPrefs = prefs },
                    onOpenDrawerMenuCustomize = { drawerCustomizeClicks++ },
                    dualCapsuleTopBar = dualCapsule,
                    onDualCapsuleTopBarChange = { dualCapsule = it },
                    immersiveStatusBar = immersiveStatusBar,
                    onImmersiveStatusBarChange = { immersiveStatusBar = it },
                    navBarFollowThemeColor = navBarFollowTheme,
                    onNavBarFollowThemeColorChange = { navBarFollowTheme = it },
                    fastScrollEnabled = fastScroll,
                    onFastScrollEnabledChange = { fastScroll = it },
                    pipCloseButtonOnLeft = pipCloseLeft,
                    onPipCloseButtonOnLeftChange = { pipCloseLeft = it },
                    hideShareFriendList = hideShareFriends,
                    onHideShareFriendListChange = { hideShareFriends = it },
                )
            }
        }

        // Default FAB stays HIDDEN (V4 default).
        assertEquals("HIDDEN", latestPrefs.homeFabMode)

        scrollAndClick("navigation_settings_list", "row_drawer_menu_customize")
        assertEquals(1, drawerCustomizeClicks)

        scrollAndClick("navigation_settings_list", "row_drawer_cover_style")
        composeRule.onNodeWithTag("drawer_cover_style_option_SOLID").performClick()
        assertEquals(DrawerCoverStyle.SOLID.key, latestPrefs.drawerCoverStyle)

        scrollAndClick("navigation_settings_list", "row_nav_bar_mode")
        composeRule.onNodeWithTag("nav_bar_mode_option_BOTTOM").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_bar_mode_option_TOP").performClick()
        assertEquals("TOP", latestPrefs.navBarMode)
        scrollAndClick("navigation_settings_list", "row_nav_bar_mode")
        composeRule.onNodeWithTag("nav_bar_mode_option_HIDDEN").performClick()
        assertEquals("HIDDEN", latestPrefs.navBarMode)

        scrollAndClick("navigation_settings_list", "toggle_dual_capsule_top_bar")
        assertTrue(dualCapsule)

        scrollAndClick("navigation_settings_list", "toggle_hide_nav_bar_on_scroll")
        assertFalse(latestPrefs.hideNavBarOnScroll)

        scrollAndClick("navigation_settings_list", "toggle_keep_title_on_scroll")
        assertTrue(latestPrefs.keepTitleOnScroll)

        scrollAndClick("navigation_settings_list", "toggle_immersive_status_bar")
        assertFalse(immersiveStatusBar)

        scrollAndClick("navigation_settings_list", "toggle_nav_bar_follow_theme_color")
        assertFalse(navBarFollowTheme)

        scrollAndClick("navigation_settings_list", "toggle_drawer_from_left")
        assertFalse(latestPrefs.drawerFromLeft)

        scrollAndClick("navigation_settings_list", "toggle_fab_left")
        assertTrue(latestPrefs.fabLeft)

        scrollAndClick("navigation_settings_list", "toggle_fast_scroll_enabled")
        assertTrue(fastScroll)

        scrollAndClick("navigation_settings_list", "toggle_pip_close_button_on_left")
        assertTrue(pipCloseLeft)

        scrollAndClick("navigation_settings_list", "row_home_fab_mode")
        composeRule.onNodeWithText("发微博").performClick()
        assertEquals("COMPOSE", latestPrefs.homeFabMode)

        scrollAndClick("navigation_settings_list", "toggle_hide_hot_block")
        assertTrue(latestPrefs.hideHotBlock)

        scrollAndClick("navigation_settings_list", "toggle_hide_hot_search_block")
        assertTrue(latestPrefs.hideHotSearchBlock)

        scrollAndClick("navigation_settings_list", "toggle_hide_frequent_visits")
        assertTrue(latestPrefs.hideFrequentVisits)

        scrollAndClick("navigation_settings_list", "toggle_hide_share_friend_list")
        assertTrue(hideShareFriends)
    }

    @Test
    fun navBarMode_normalizesAliases() {
        assertEquals(RippoNavBarMode.BOTTOM, RippoNavBarMode.fromKey("BOTTOM"))
        assertEquals(RippoNavBarMode.BOTTOM, RippoNavBarMode.fromKey(null))
        assertEquals(RippoNavBarMode.TOP, RippoNavBarMode.fromKey("top"))
        assertEquals(RippoNavBarMode.DRAWER_ONLY, RippoNavBarMode.fromKey("HIDDEN"))
        assertEquals(RippoNavBarMode.DRAWER_ONLY, RippoNavBarMode.fromKey("DRAWER_ONLY"))
    }

    @Test
    fun rippoBottomBar_supportsTopModeDrawerOnlyAndVisibilityToggle() {
        var mode by mutableStateOf(RippoNavBarMode.BOTTOM)
        var visible by mutableStateOf(true)
        var selected: UiBottomTab? = null

        composeRule.setContent {
            RippoTheme {
                RippoBottomBar(
                    visibleTabs = listOf(UiBottomTab.HOME, UiBottomTab.GROUPS, UiBottomTab.MESSAGE),
                    selectedTab = UiBottomTab.HOME,
                    onTabSelected = { selected = it },
                    navBarMode = mode,
                    visible = visible,
                    motionEnabled = false,
                    followThemeColor = false,
                    applyNavigationBarInsets = false,
                )
            }
        }

        composeRule.onNodeWithTag("rippo_bottom_bar").assertIsDisplayed().assertHeightIsEqualTo(50.dp)

        // Hide with motion disabled collapses immediately to 0dp and removes tab nodes.
        composeRule.runOnIdle { visible = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rippo_bottom_bar").assertHeightIsEqualTo(0.dp)
        composeRule.onNodeWithTag("bottom_tab_HOME").assertDoesNotExist()

        // TOP mode renders compact top navigation strip.
        composeRule.runOnIdle {
            visible = true
            mode = RippoNavBarMode.TOP
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rippo_top_nav_bar")
            .assertIsDisplayed()
            .assertHeightIsEqualTo(RIPPO_COMPACT_TOP_NAV_BAR_HEIGHT)
        composeRule.onNodeWithTag("top_tab_MESSAGE").performClick()
        assertEquals(UiBottomTab.MESSAGE, selected)

        // DRAWER_ONLY renders nothing.
        composeRule.runOnIdle { mode = RippoNavBarMode.DRAWER_ONLY }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rippo_bottom_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("rippo_top_nav_bar").assertDoesNotExist()
    }

    // -------------------------------------------------------------------------
    // Part B: Hobo-style「我」hub (Settings unified in Drawer)
    // -------------------------------------------------------------------------

    @Test
    fun profileHub_rendersHoboLayout_tabsAndDrawerTrigger_withZeroSettingsRows() {
        val media1 = RippoMedia("m1", MediaType.IMAGE, "https://img/1t.jpg", "https://img/1.jpg")
        val media2 = RippoMedia("m2", MediaType.VIDEO, "https://img/2t.jpg", "https://img/2.mp4", durationSec = 75)
        val myPost = samplePost("p1", "我的第一条微博", media = listOf(media1, media2))
        var drawerOpened = 0
        var searchOpened = 0
        var followingOpened = 0
        var favoritesOpened = 0
        var loadMyPostsCalls = 0
        var loadFavoritesCalls = 0
        var loadLikesCalls = 0
        var copiedUrl: String? = null
        var clickedMediaIndex = -1

        val state = ProfileUiState(
            currentUser = RippoUser(id = "5733607042", screenName = "一碗面条九块半", verified = true),
            bio = "简洁阅读微博",
            gender = "m",
            location = "上海",
            followingCount = 292,
            followersCount = 11,
            weiboCount = 221,
            favoritesCount = 8,
            draftsCount = 2,
            accounts = listOf(AccountSummary("5733607042", "一碗面条九块半", isActive = true)),
            myPosts = listOf(myPost),
        )

        composeRule.setContent {
            RippoTheme {
                ProfileScreen(
                    state = state,
                    onOpenDrawer = { drawerOpened++ },
                    onSearchClick = { searchOpened++ },
                    onMediaClick = { _, index -> clickedMediaIndex = index },
                    callbacks = ProfileCallbacks(
                        onOpenFollowing = { followingOpened++ },
                        onOpenFavorites = { favoritesOpened++ },
                        onLoadMyPosts = { loadMyPostsCalls++ },
                        onLoadFavorites = { loadFavoritesCalls++ },
                        onLoadLikes = { loadLikesCalls++ },
                        onCopyProfileLink = { copiedUrl = it },
                    ),
                )
            }
        }

        // Header + utility actions (NO Settings icon/entries anywhere).
        composeRule.onNodeWithTag("profile_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_drawer_button").assertIsDisplayed().performClick()
        assertEquals(1, drawerOpened)
        composeRule.onNodeWithTag("profile_search_button").performClick()
        assertEquals(1, searchOpened)

        composeRule.onNodeWithTag("profile_settings_button").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_entry_settings").assertDoesNotExist()
        composeRule.onNodeWithText("全部设置").assertDoesNotExist()
        composeRule.onNodeWithText("快捷设置").assertDoesNotExist()
        composeRule.onNodeWithText("设置").assertDoesNotExist()

        // Identity + stats row.
        composeRule.onNodeWithTag("profile_user_name").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_gender_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_location").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("关注 292").performClick()
        assertEquals(1, followingOpened)
        composeRule.onNodeWithContentDescription("粉丝 11").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("微博 221").assertIsDisplayed()

        // 头部身份区轻量收归 UID（R2-6 去重：删除「关于」里重复的身份卡，UID/性别/简介/属地随头部展示）。
        composeRule.onNodeWithTag("profile_uid").assertIsDisplayed()
        composeRule.onNodeWithText("UID 5733607042").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_about_identity_card").assertDoesNotExist()

        // 「关于」tab 直接从工具卡开始（保留「访客记录」等工具，不重复「我的收藏」与「数据」卡）。
        composeRule.onNodeWithTag("profile_entry_favorites").assertDoesNotExist()
        scrollTo("profile_overview_list", "profile_entry_visitors")
        composeRule.onNodeWithTag("profile_entry_visitors").assertIsDisplayed()
        scrollAndClick("profile_overview_list", "profile_copy_link")
        assertEquals("https://weibo.com/u/5733607042", copiedUrl)

        // Pill tabs: 微博(221) -> 相册 -> 收藏 -> 赞过.
        scrollTo("profile_overview_list", "profile_hub_tab_bar")
        composeRule.onNodeWithTag("profile_tab_POSTS").performScrollTo().performClick()
        composeRule.onNodeWithTag("profile_overview_list").performScrollToNode(hasText("我的第一条微博"))
        composeRule.onNodeWithText("我的第一条微博").assertIsDisplayed()
        assertEquals(0, loadMyPostsCalls) // already populated

        scrollTo("profile_overview_list", "profile_hub_tab_bar")
        composeRule.onNodeWithTag("profile_tab_ALBUM").performScrollTo().performClick()
        scrollTo("profile_overview_list", "profile_album_item_1")
        composeRule.onNodeWithTag("profile_album_item_1").assertIsDisplayed().performClick()
        assertEquals(1, clickedMediaIndex)

        scrollTo("profile_overview_list", "profile_hub_tab_bar")
        composeRule.onNodeWithTag("profile_tab_FAVORITES").performScrollTo().performClick()
        assertEquals(1, loadFavoritesCalls)
        scrollTo("profile_overview_list", "profile_favorites_empty")
        composeRule.onNodeWithTag("profile_favorites_empty").assertIsDisplayed()

        scrollTo("profile_overview_list", "profile_hub_tab_bar")
        composeRule.onNodeWithTag("profile_tab_LIKES").performScrollTo().performClick()
        assertEquals(1, loadLikesCalls)
        scrollTo("profile_overview_list", "profile_likes_empty")
        composeRule.onNodeWithTag("profile_likes_empty").assertIsDisplayed()
    }

    @Test
    fun profileHub_loggedOutStateShowsSignInCardAndDrawerTrigger() {
        var drawerClicks = 0
        var loginClicks = 0
        val state = ProfileUiState(currentUser = RippoUser(id = "", screenName = "未登录"))
        assertTrue(isProfileLoggedOut(state))

        composeRule.setContent {
            RippoTheme {
                ProfileScreen(
                    state = state,
                    onOpenDrawer = { drawerClicks++ },
                    onLoginClick = { loginClicks++ },
                )
            }
        }

        composeRule.onNodeWithTag("profile_logged_out_view").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_drawer_button").performClick()
        composeRule.onNodeWithTag("profile_login_button").performClick()
        assertEquals(1, drawerClicks)
        assertEquals(1, loginClicks)
        composeRule.onNodeWithTag("profile_entry_settings").assertDoesNotExist()
    }

    @Test
    fun extractAlbumMedia_deduplicatesByIdAndUrl() {
        val m1 = RippoMedia("a1", MediaType.IMAGE, "t1", "u1")
        val m1Dup = RippoMedia("a1", MediaType.IMAGE, "t1", "u1")
        val m2 = RippoMedia("", MediaType.IMAGE, "t2", "u2")
        val posts = listOf(
            samplePost("p1", "one", media = listOf(m1, m2)),
            samplePost("p2", "two", media = listOf(m1Dup)),
        )
        assertEquals(listOf(m1, m2), extractAlbumMedia(posts))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun profileViewModel_lazyLoadsTabs_andClearsOnAccountSwitch() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val postU1 = samplePost("p_u1", "用户1的微博")
        val favU1 = samplePost("f_u1", "收藏的微博")
        val likeU1 = samplePost("l_u1", "赞过的微博")

        val dataSource = object : ProfileDataSource {
            override suspend fun loadAccount(accountUid: String?): ProfileSnapshot {
                val uid = accountUid ?: "u1"
                return ProfileSnapshot(
                    activeAccount = ProfileAccountDetails(
                        user = RippoUser(id = uid, screenName = "用户$uid"),
                        weiboCount = 10,
                        gender = "f",
                        location = "北京",
                    ),
                    accounts = listOf(
                        AccountSummary("u1", "用户u1", isActive = uid == "u1"),
                        AccountSummary("u2", "用户u2", isActive = uid == "u2"),
                    ),
                )
            }

            override suspend fun loadUserPosts(accountUid: String): List<RippoPost> =
                if (accountUid == "u1") listOf(postU1) else emptyList()

            override suspend fun loadFavoritePosts(accountUid: String): List<RippoPost> =
                if (accountUid == "u1") listOf(favU1) else emptyList()

            override suspend fun loadLikedPosts(accountUid: String): List<RippoPost> =
                if (accountUid == "u1") listOf(likeU1) else emptyList()
        }

        val localStore = object : ProfileLocalStore {
            override suspend fun loadItems(accountUid: String) = ProfileLocalItems()
            override suspend fun saveReadLater(accountUid: String, items: List<dev.rippo.app.ui.profile.ReadLaterItem>) {}
            override suspend fun saveBrowseHistory(accountUid: String, items: List<dev.rippo.app.ui.profile.BrowseHistoryItem>) {}
        }

        val vm = ProfileViewModel(dataSource, localStore, coroutineScope = scope)
        advanceUntilIdle()
        assertEquals("f", vm.uiState.value.gender)
        assertEquals("北京", vm.uiState.value.location)

        vm.loadMyPosts()
        vm.loadFavorites()
        vm.loadLikes()
        advanceUntilIdle()
        assertEquals(listOf(postU1), vm.uiState.value.myPosts)
        assertEquals(listOf(favU1), vm.uiState.value.favoritePosts)
        assertEquals(listOf(likeU1), vm.uiState.value.likedPosts)

        vm.switchAccount("u2")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.myPosts.isEmpty())
        assertTrue(vm.uiState.value.favoritePosts.isEmpty())
        assertTrue(vm.uiState.value.likedPosts.isEmpty())
    }

    private fun scrollTo(listTag: String, targetTag: String) {
        composeRule.onNodeWithTag(listTag).performScrollToNode(hasTestTag(targetTag))
    }

    private fun scrollAndClick(listTag: String, targetTag: String) {
        scrollTo(listTag, targetTag)
        composeRule.onNodeWithTag(targetTag).performClick()
    }

    private fun samplePost(
        id: String,
        text: String,
        media: List<RippoMedia> = emptyList(),
    ): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "5733607042", screenName = "一碗面条九块半"),
        text = text,
        createdAt = "2026-12-28T10:00:00Z",
        media = media,
    )
}
