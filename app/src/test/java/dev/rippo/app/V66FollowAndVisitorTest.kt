package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.FollowListPage
import dev.rippo.app.data.api.FollowUserMeta
import dev.rippo.app.data.api.VisitorEntry
import dev.rippo.app.data.api.VisitorFetchResult
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboUserProfile
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.profile.FollowListCallbacks
import dev.rippo.app.ui.profile.FollowListScreen
import dev.rippo.app.ui.profile.LocalVisitedProfileItem
import dev.rippo.app.ui.profile.UserProfileCallbacks
import dev.rippo.app.ui.profile.UserProfileScreen
import dev.rippo.app.ui.profile.VisitorRecordCallbacks
import dev.rippo.app.ui.profile.VisitorRecordScreen
import dev.rippo.app.ui.viewmodel.FollowListDataSource
import dev.rippo.app.ui.viewmodel.FollowListUiState
import dev.rippo.app.ui.viewmodel.FollowListViewModel
import dev.rippo.app.ui.viewmodel.UserProfileDataSource
import dev.rippo.app.ui.viewmodel.UserProfileUiState
import dev.rippo.app.ui.viewmodel.UserProfileViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.6 Items #1 (访客记录页) & #5 (关注/取消关注基础功能) 测试套件。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V66FollowAndVisitorTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var server: MockWebServer
    private lateinit var api: WeiboActionApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("").toString().trimEnd('/')
        api = WeiboActionApi(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl,
            xsrfProvider = { "mobile-st-token" },
            webXsrfProvider = { "web-xsrf-token" },
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---- MockWebServer API tests ----

    @Test
    fun setFollowUser_followUsesDesktopJsonPrimary() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":1}"""))

        val ok = api.setFollowUser("10086", follow = true)
        assertTrue(ok)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/ajax/friendships/create", request.path)
        assertEquals("https://weibo.com/u/10086", request.getHeader("Referer"))
        assertEquals("https://weibo.com", request.getHeader("Origin"))
        assertEquals("XMLHttpRequest", request.getHeader("X-Requested-With"))
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"friend_uid\":\"10086\""))
    }

    @Test
    fun setFollowUser_followFallsBackToMobileFormWithSt() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":1}"""))

        val ok = api.setFollowUser("20002", follow = true)
        assertTrue(ok)

        val desktopReq = server.takeRequest()
        assertEquals("/ajax/friendships/create", desktopReq.path)
        val mobileReq = server.takeRequest()
        assertEquals("POST", mobileReq.method)
        assertEquals("/api/friendships/create", mobileReq.path)
        val body = mobileReq.body.readUtf8()
        assertTrue(body.contains("uid=20002"))
        assertTrue(body.contains("st=mobile-st-token"))
    }

    @Test
    fun setFollowUser_unfollowUsesDesktopJsonPrimary() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":1}"""))

        val ok = api.setFollowUser("30003", follow = false)
        assertTrue(ok)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/ajax/friendships/destroy", request.path)
        assertEquals("https://weibo.com/u/30003", request.getHeader("Referer"))
        assertEquals("https://weibo.com", request.getHeader("Origin"))
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"uid\":\"30003\""))
    }

    @Test
    fun setFollowUser_unfollowFallsBackToMobileDestoryThenDestroy() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"ok":0}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"ok":0}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":1}"""))

        val ok = api.setFollowUser("40004", follow = false)
        assertTrue(ok)

        assertEquals("/ajax/friendships/destroy", server.takeRequest().path)
        val destoryReq = server.takeRequest()
        assertEquals("/api/friendships/destory", destoryReq.path)
        assertTrue(destoryReq.body.readUtf8().contains("st=mobile-st-token"))
        val destroyReq = server.takeRequest()
        assertEquals("/api/friendships/destroy", destroyReq.path)
        assertTrue(destroyReq.body.readUtf8().contains("uid=40004"))
    }

    @Test
    fun fetchUserProfileAndFollowList_parseFollowingAndFollowMeFlags() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "userInfo": {
                      "id": 12345,
                      "screen_name": "星河",
                      "followers_count": 500,
                      "follow_count": 88,
                      "statuses_count": 42,
                      "following": true,
                      "follow_me": true
                    }
                  }
                }
                """.trimIndent(),
            ),
        )
        val profile = api.fetchUserProfile("12345")
        assertTrue(profile.following)
        assertTrue(profile.followMe)

        // Desktop follow list
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "users": [
                    {"idstr": "u1", "screen_name": "互关好友", "following": true, "follow_me": true},
                    {"idstr": "u2", "screen_name": "单向粉丝", "following": false, "follow_me": true}
                  ],
                  "total_number": 2,
                  "next_cursor": 0
                }
                """.trimIndent(),
            ),
        )
        val desktopPage = api.fetchFollowList("12345", isFollowers = true, page = 1, preferDesktop = true)
        assertTrue(desktopPage.userMeta["u1"]?.following == true)
        assertTrue(desktopPage.userMeta["u1"]?.followMe == true)
        assertFalse(desktopPage.userMeta["u2"]?.following == true)
        assertTrue(desktopPage.userMeta["u2"]?.followMe == true)

        // Mobile follow list
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "cards": [
                      {
                        "card_type": 11,
                        "card_group": [
                          {"user": {"id": 901, "screen_name": "移动甲", "following": true, "follow_me": false}},
                          {"user": {"id": 902, "screen_name": "移动乙", "following": false, "follow_me": true}}
                        ]
                      }
                    ],
                    "cardlistInfo": {"since_id": "0"}
                  }
                }
                """.trimIndent(),
            ),
        )
        val mobilePage = api.fetchFollowList("12345", isFollowers = true, page = 1, preferDesktop = false)
        assertTrue(mobilePage.userMeta["901"]?.following == true)
        assertFalse(mobilePage.userMeta["901"]?.followMe == true)
        assertFalse(mobilePage.userMeta["902"]?.following == true)
        assertTrue(mobilePage.userMeta["902"]?.followMe == true)
    }

    @Test
    fun fetchProfileVisitors_handlesRealDataVipGateAndEmptyHonestly() = runTest {
        // Case 1: real desktop visitors
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": {
                    "visitors": [
                      {
                        "user": {"idstr": "v1", "screen_name": "来访者甲", "avatar_hd": "https://example.com/v1.jpg"},
                        "visited_at": "10分钟前",
                        "visit_count": 3,
                        "source": "来自主页"
                      }
                    ]
                  }
                }
                """.trimIndent(),
            ),
        )
        val realResult = api.fetchProfileVisitors("100")
        assertEquals(1, realResult.visitors.size)
        assertEquals("v1", realResult.visitors.first().user.id)
        assertEquals(3, realResult.visitors.first().visitCount)
        assertFalse(realResult.requiresVip)
        assertNull(realResult.notice)

        // Case 2: VIP gated on desktop + empty on mobile
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"ok": 0, "msg": "开通SVIP会员即可查看谁看过我"}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"ok": 1, "data": {"cards": []}}""",
            ),
        )
        val vipResult = api.fetchProfileVisitors("100")
        assertTrue(vipResult.visitors.isEmpty())
        assertTrue(vipResult.requiresVip)
        assertNotNull(vipResult.notice)
        assertTrue(vipResult.notice!!.contains("SVIP"))

        // Case 3: both empty, no VIP flag
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok": 1, "data": {"visitors": []}}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok": 1, "data": {"cards": []}}"""))
        val emptyResult = api.fetchProfileVisitors("100")
        assertTrue(emptyResult.visitors.isEmpty())
        assertFalse(emptyResult.requiresVip)
        assertNotNull(emptyResult.notice)
    }

    // ---- ViewModel optimistic update & rollback tests ----

    @Test
    fun userProfileViewModel_optimisticFollowAndRollbackOnFailure() = runTest {
        var shouldSucceed = true
        val initialProfile = WeiboUserProfile(
            user = RippoUser(id = "u7", screenName = "测试博主"),
            followersCount = 10,
            following = false,
            followMe = false,
        )
        val fakeSource = object : UserProfileDataSource {
            override suspend fun fetchUserProfile(uid: String) = initialProfile
            override suspend fun fetchUserPosts(uid: String, sinceId: String?) = emptyList<RippoPost>()
            override suspend fun searchUsers(query: String) = emptyList<RippoUser>()
            override suspend fun resolveUserUidByScreenName(screenName: String) = null
            override suspend fun setFollowUser(uid: String, follow: Boolean) = shouldSucceed
        }

        val vm = UserProfileViewModel(dataSource = fakeSource, uid = "u7", coroutineScope = this)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.profile!!.following)
        assertEquals(10, vm.uiState.value.profile!!.followersCount)

        // Success follow
        vm.setFollow(true)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.profile!!.following)
        assertEquals(11, vm.uiState.value.profile!!.followersCount)
        assertEquals("已关注", vm.uiState.value.actionMessage)

        // Failed unfollow rolls back
        shouldSucceed = false
        vm.setFollow(false)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.profile!!.following)
        assertEquals(11, vm.uiState.value.profile!!.followersCount)
        assertEquals("取消关注失败，请稍后重试", vm.uiState.value.actionMessage)
    }

    @Test
    fun followListViewModel_perRowFollowAndRollback() = runTest {
        var shouldSucceed = true
        val u1 = RippoUser(id = "f1", screenName = "粉丝一")
        val fakeSource = object : FollowListDataSource {
            override suspend fun fetchFollowList(uid: String, isFollowers: Boolean, page: Int) =
                FollowListPage(
                    users = listOf(u1),
                    nextPage = null,
                    hasMore = false,
                    userMeta = mapOf("f1" to FollowUserMeta(following = false, followMe = true)),
                )

            override suspend fun setFollow(uid: String, follow: Boolean) = shouldSucceed
        }

        val vm = FollowListViewModel(
            uid = "me",
            isFollowers = true,
            dataSource = fakeSource,
            coroutineScope = this,
        )
        advanceUntilIdle()
        assertFalse(vm.state.value.userMeta["f1"]!!.following)

        vm.setFollow("f1", true)
        advanceUntilIdle()
        assertTrue(vm.state.value.userMeta["f1"]!!.following)
        assertTrue(vm.state.value.userMeta["f1"]!!.followMe)

        shouldSucceed = false
        vm.setFollow("f1", false)
        advanceUntilIdle()
        assertTrue(vm.state.value.userMeta["f1"]!!.following)
        assertEquals("取消关注失败，请稍后重试", vm.state.value.actionMessage)
    }

    // ---- Compose UI tests ----

    @Test
    fun userProfileScreen_otherUserFollowConfirmDmAndSelfHidesActions() {
        var following by mutableStateOf(false)
        var followMe by mutableStateOf(true)
        var isSelf by mutableStateOf(false)
        var chatTarget: Pair<String, String>? = null
        val followCalls = mutableListOf<Boolean>()

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.DARK) {
                UserProfileScreen(
                    state = UserProfileUiState(
                        profile = WeiboUserProfile(
                            user = RippoUser(id = "u-other", screenName = "央央"),
                            followingCount = 165,
                            followersCount = 123_000,
                            following = following,
                            followMe = followMe,
                        ),
                    ),
                    isSelf = isSelf,
                    callbacks = UserProfileCallbacks(
                        onOpenChat = { uid, name -> chatTarget = uid to name },
                        onSetFollow = { followCalls += it },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("user_profile_dm_button").assertIsDisplayed().performClick()
        assertEquals("u-other" to "央央", chatTarget)

        composeRule.onNodeWithTag("user_profile_follow_button").performClick()
        assertEquals(listOf(true), followCalls)

        // Transition to mutual follow -> click opens confirm dialog
        composeRule.runOnIdle { following = true }
        composeRule.onNodeWithText("互相关注").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_follow_button").performClick()
        composeRule.onNodeWithText("确定不再关注 央央 吗？").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_unfollow_confirm").performClick()
        assertEquals(listOf(true, false), followCalls)

        // More menu exposes unfollow + copy link
        composeRule.onNodeWithTag("user_profile_follow_more").performClick()
        composeRule.onNodeWithTag("user_profile_more_unfollow").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_more_copy_link").assertIsDisplayed().performClick()

        // Self hides DM and follow controls
        composeRule.runOnIdle { isSelf = true }
        composeRule.onNodeWithTag("user_profile_dm_button").assertDoesNotExist()
        composeRule.onNodeWithTag("user_profile_follow_button").assertDoesNotExist()
    }

    @Test
    fun followListScreen_showsPerRowFollowLabelsAndUnfollowConfirm() {
        val calls = mutableListOf<Pair<String, Boolean>>()
        val users = listOf(
            RippoUser(id = "u1", screenName = "待回关"),
            RippoUser(id = "u2", screenName = "互关"),
            RippoUser(id = "u3", screenName = "陌生"),
        )
        composeRule.setContent {
            RippoTheme {
                FollowListScreen(
                    state = FollowListUiState(
                        users = users,
                        userMeta = mapOf(
                            "u1" to FollowUserMeta(following = false, followMe = true),
                            "u2" to FollowUserMeta(following = true, followMe = true),
                            "u3" to FollowUserMeta(following = false, followMe = false),
                        ),
                        hasLoaded = true,
                    ),
                    isFollowers = true,
                    callbacks = FollowListCallbacks(
                        onSetFollow = { uid, follow -> calls += uid to follow },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("follow_item_action_u1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("回关", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("互相关注", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("+ 关注", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("follow_item_action_u1").performClick()
        assertEquals(listOf("u1" to true), calls)

        composeRule.onNodeWithTag("follow_item_action_u2").performClick()
        composeRule.onNodeWithText("确定不再关注 互关 吗？").assertIsDisplayed()
        composeRule.onNodeWithTag("follow_unfollow_confirm").performClick()
        assertEquals(listOf("u1" to true, "u2" to false), calls)
    }

    @Test
    fun visitorRecordScreen_bothTabsWorkWithClearAndOnlineVipNotice() {
        var opened: Pair<String, String>? = null
        val removed = mutableListOf<String>()
        var cleared = 0
        var loadAttempts = 0

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                VisitorRecordScreen(
                    visitedProfiles = listOf(
                        LocalVisitedProfileItem(
                            uid = "p1",
                            screenName = "常看博主",
                            visitCount = 4,
                            lastVisitedText = "刚刚",
                        ),
                    ),
                    callbacks = VisitorRecordCallbacks(
                        onOpenUser = { uid, name -> opened = uid to name },
                        onRemoveVisited = { removed += it },
                        onClearVisited = { cleared++ },
                        onLoadOnlineVisitors = {
                            loadAttempts++
                            if (loadAttempts == 1) {
                                VisitorFetchResult(
                                    visitors = emptyList(),
                                    notice = WeiboActionApi.VISITOR_VIP_NOTICE,
                                    requiresVip = true,
                                )
                            } else {
                                VisitorFetchResult(
                                    visitors = listOf(
                                        VisitorEntry(
                                            user = RippoUser(id = "ov1", screenName = "在线访客"),
                                            visitedAtText = "5分钟前",
                                        ),
                                    ),
                                )
                            }
                        },
                    ),
                )
            }
        }

        // Tab 1: 我看过谁
        composeRule.onNodeWithTag("visitor_tab_visited").assertIsDisplayed()
        composeRule.onNodeWithTag("visitor_item_p1").assertIsDisplayed().performClick()
        assertEquals("p1" to "常看博主", opened)
        composeRule.onNodeWithTag("visitor_remove_p1").performClick()
        assertEquals(listOf("p1"), removed)

        composeRule.onNodeWithTag("visitor_clear_button").performClick()
        composeRule.onNodeWithTag("visitor_clear_confirm").performClick()
        assertEquals(1, cleared)

        // Tab 2: 谁看过我 -> VIP notice -> retry -> real visitor list
        composeRule.onNodeWithTag("visitor_tab_visitors").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("visitor_online_notice").assertIsDisplayed()
        composeRule.onNodeWithText("需要 SVIP / 会员权限").assertIsDisplayed()

        composeRule.onNodeWithTag("visitor_online_retry").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("visitor_online_list").assertIsDisplayed()
        composeRule.onNodeWithText("在线访客").assertIsDisplayed()
    }
}
