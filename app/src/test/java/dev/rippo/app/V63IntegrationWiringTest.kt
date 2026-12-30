package dev.rippo.app

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.richtext.WeiboEmoticonRegistry
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.local.prefs.DataStoreRippoPreferencesRepository
import dev.rippo.app.data.local.prefs.toRippoPreferences
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.navigation.RippoBottomBar
import dev.rippo.app.ui.navigation.RippoNavBarMode
import dev.rippo.app.ui.profile.ProfileScreen
import dev.rippo.app.ui.profile.ProfileUiState
import dev.rippo.app.ui.viewmodel.FeedUiState
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V63IntegrationWiringTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        WeiboEmoticonRegistry.clearForTest()
    }

    @Test
    fun newFivePrefs_haveExactDefaultsAndRoundTripInDataStore() = runTest {
        val tempDir = Files.createTempDirectory("rippo_v63_prefs_").toFile()
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(tempDir, "prefs.preferences_pb") },
            )
            val repo = DataStoreRippoPreferencesRepository(dataStore)

            val defaults = emptyPreferences().toRippoPreferences().state
            assertTrue(defaults.immersiveStatusBar)
            assertTrue(defaults.navBarFollowThemeColor)
            assertFalse(defaults.fastScrollEnabled)
            assertFalse(defaults.pipCloseButtonOnLeft)
            assertFalse(defaults.hideShareFriendList)

            repo.setImmersiveStatusBar(false)
            repo.setNavBarFollowThemeColor(false)
            repo.setFastScrollEnabled(true)
            repo.setPipCloseButtonOnLeft(true)
            repo.setHideShareFriendList(true)

            val saved = repo.preferencesFlow.first().state
            assertFalse(saved.immersiveStatusBar)
            assertFalse(saved.navBarFollowThemeColor)
            assertTrue(saved.fastScrollEnabled)
            assertTrue(saved.pipCloseButtonOnLeft)
            assertTrue(saved.hideShareFriendList)

            val restored = RippoPreferencesState(
                immersiveStatusBar = saved.immersiveStatusBar,
                navBarFollowThemeColor = saved.navBarFollowThemeColor,
                fastScrollEnabled = saved.fastScrollEnabled,
                pipCloseButtonOnLeft = saved.pipCloseButtonOnLeft,
                hideShareFriendList = saved.hideShareFriendList,
            )
            assertEquals(saved.fastScrollEnabled, restored.fastScrollEnabled)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun setDrawerMenuConfig_persistsOrderAndHiddenAtomicallyInSingleEdit() = runTest {
        val tempDir = Files.createTempDirectory("rippo_v63_drawer_atomic_").toFile()
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { File(tempDir, "prefs.preferences_pb") },
            )
            val repo = DataStoreRippoPreferencesRepository(dataStore)
            val order = listOf("favorites", "hot_search", "drafts")
            val hidden = setOf("drafts", "super_topics")

            repo.setDrawerMenuConfig(order, hidden)
            val saved = repo.preferencesFlow.first().state
            assertEquals(order, saved.drawerMenuOrder)
            assertEquals(hidden, saved.drawerMenuHidden.toSet())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun navBarMode_routesBottomTopAndDrawerOnly() {
        var mode by mutableStateOf(RippoNavBarMode.BOTTOM)
        composeRule.setContent {
            RippoTheme {
                RippoBottomBar(
                    visibleTabs = listOf(UiBottomTab.HOME, UiBottomTab.GROUPS, UiBottomTab.MESSAGE),
                    selectedTab = UiBottomTab.HOME,
                    onTabSelected = {},
                    navBarMode = mode,
                )
            }
        }

        composeRule.onNodeWithTag("bottom_tab_HOME").assertIsDisplayed()

        composeRule.runOnIdle { mode = RippoNavBarMode.TOP }
        composeRule.onNodeWithTag("rippo_top_nav_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("top_tab_HOME").assertIsDisplayed()

        composeRule.runOnIdle { mode = RippoNavBarMode.DRAWER_ONLY }
        composeRule.onNodeWithTag("rippo_top_nav_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("bottom_tab_HOME").assertDoesNotExist()
    }

    @Test
    fun weiboActionApi_fetchEmoticonConfig_registersEmoticonsFromMockServer() = runBlocking {
        WeiboEmoticonRegistry.clearForTest()
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "ok": 1,
                      "data": {
                        "emoticon": {
                          "zh_CN": {
                            "默认": [
                              {"phrase": "[微笑]", "url": "https://face.t.sinajs.cn/t4/appstyle/expression/ext/normal/e3/2018new_weixioa02_org.png"}
                            ]
                          }
                        }
                      }
                    }
                    """.trimIndent()
                )
        )
        server.start()
        try {
            val base = server.url("").toString().trimEnd('/')
            val api = WeiboActionApi(
                httpClient = OkHttpClient(),
                mobileBaseUrl = base,
                webBaseUrl = base,
            )
            val count = api.fetchEmoticonConfig()
            val req = server.takeRequest()
            assertEquals("/ajax/statuses/config", req.path)
            assertEquals("XMLHttpRequest", req.getHeader("X-Requested-With"))
            assertTrue(count >= 1)
            assertNotNull(WeiboEmoticonRegistry.resolveUrl("[微笑]"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun profileScreen_exposesDrawerAccessAndNoInlineSettings() {
        var drawerClicks = 0
        composeRule.setContent {
            RippoTheme {
                ProfileScreen(
                    state = ProfileUiState(
                        currentUser = RippoUser(id = "u1", screenName = "测试博主"),
                    ),
                    onOpenDrawer = { drawerClicks++ },
                )
            }
        }
        composeRule.onNodeWithTag("profile_entry_settings").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_drawer_button").assertIsDisplayed().performClick()
        assertEquals(1, drawerClicks)
    }

    @Test
    fun feedRefresh_prependsNewPosts_scrollsToTop_andImageExitStaysScrolled() {
        val oldPosts = (1..20).map { idx ->
            FeedItem.Post(
                RippoPost(
                    id = "old_$idx",
                    author = RippoUser(id = "u_$idx", screenName = "作者$idx"),
                    text = "旧微博 $idx",
                    createdAt = "10分钟前",
                )
            )
        }
        val newPosts = (1..3).map { idx ->
            FeedItem.Post(
                RippoPost(
                    id = "new_$idx",
                    author = RippoUser(id = "nu_$idx", screenName = "新作者$idx"),
                    text = "新微博 $idx",
                    createdAt = "刚刚",
                )
            )
        }
        var feedState by mutableStateOf(
            FeedUiState(
                groups = listOf(FeedGroup("following", "全部关注", isSystem = true)),
                selectedGroupId = "following",
                items = oldPosts,
                refreshRequestId = 0L,
                isRefreshing = false,
            )
        )
        var showFeed by mutableStateOf(true)
        var hoistedListState: androidx.compose.foundation.lazy.LazyListState? = null

        composeRule.setContent {
            RippoTheme {
                val ls = rememberLazyListState()
                hoistedListState = ls
                if (showFeed) {
                    FeedScreen(
                        state = feedState,
                        externalListState = ls,
                        onRefresh = {},
                        onLoadMore = {},
                        onSelectGroup = {},
                    )
                }
            }
        }

        // Scroll mid-feed before refreshing
        composeRule.runOnIdle {
            runBlocking { hoistedListState!!.scrollToItem(10) }
        }
        composeRule.waitForIdle()
        assertEquals(10, hoistedListState!!.firstVisibleItemIndex)

        // Start refresh -> complete refresh with prepended new posts
        composeRule.runOnIdle {
            feedState = feedState.copy(isRefreshing = true, refreshRequestId = 1L)
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            feedState = feedState.copy(
                items = newPosts + oldPosts,
                isRefreshing = false,
                refreshRequestId = 1L,
            )
        }
        composeRule.waitForIdle()
        assertEquals(
            "刷新完成后必须自动回顶显示最新微博",
            0,
            hoistedListState!!.firstVisibleItemIndex,
        )

        // Item #6 regression: scroll down again, unmount/remount FeedScreen (simulate ImageViewer), stays put!
        composeRule.runOnIdle {
            runBlocking { hoistedListState!!.scrollToItem(12) }
        }
        composeRule.waitForIdle()
        assertEquals(12, hoistedListState!!.firstVisibleItemIndex)

        composeRule.runOnIdle { showFeed = false }
        composeRule.waitForIdle()
        composeRule.runOnIdle { showFeed = true }
        composeRule.waitForIdle()
        assertEquals(
            "退出看图器重新挂载后不得再回顶",
            12,
            hoistedListState!!.firstVisibleItemIndex,
        )
    }
}
