package dev.rippo.app.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.WeiboUserProfile
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.viewmodel.USER_PROFILE_NOT_FOUND_MESSAGE
import dev.rippo.app.ui.viewmodel.USER_PROFILE_POSTS_ERROR_MESSAGE
import dev.rippo.app.ui.viewmodel.USER_PROFILE_UNAVAILABLE_MESSAGE
import dev.rippo.app.ui.viewmodel.UserProfileUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UserProfileScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleUser(
        id: String = "u-1",
        name: String = "Rippo 用户",
    ): RippoUser = RippoUser(
        id = id,
        screenName = name,
        avatarUrl = "https://example.com/avatar.jpg",
        verified = true,
    )

    private fun sampleProfile(
        description: String = "真实简介\n第二行",
        postsCount: Int = 88,
        followingCount: Int = 12_345,
        followersCount: Int = 34_000,
        location: String = "上海",
    ): WeiboUserProfile = WeiboUserProfile(
        user = sampleUser(),
        description = description,
        followersCount = followersCount,
        followingCount = followingCount,
        postsCount = postsCount,
        location = location,
    )

    private fun samplePost(
        id: String = "p1",
        text: String = "第一条用户微博",
    ): RippoPost = RippoPost(
        id = id,
        author = sampleUser(),
        text = text,
        createdAt = "2026-12-27T10:00:00Z",
        likesCount = 3,
        commentsCount = 2,
        repostsCount = 1,
    )

    private fun profileState(
        posts: List<RippoPost> = listOf(samplePost()),
        profile: WeiboUserProfile = sampleProfile(),
    ): UserProfileUiState = UserProfileUiState(profile = profile, posts = posts)

    @Test
    fun userProfile_showsProfileStatsBioPosts_andForwardsActions() {
        var backCalls = 0
        var refreshCalls = 0
        var followingCalls = 0
        var followersCalls = 0
        var openedPost: RippoPost? = null

        composeRule.setContent {
            RippoTheme {
                UserProfileScreen(
                    state = profileState(),
                    callbacks = UserProfileCallbacks(
                        onBack = { backCalls++ },
                        onRefresh = { refreshCalls++ },
                        onOpenPost = { openedPost = it },
                        onFollowingClick = { followingCalls++ },
                        onFollowersClick = { followersCalls++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("user_profile_top_bar").assertIsDisplayed()
        composeRule.onNodeWithText("用户主页").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_name").assertTextEquals("Rippo 用户")
        composeRule.onNodeWithTag("user_profile_bio").assertTextEquals("真实简介 第二行")
        composeRule.onNodeWithTag("user_profile_avatar").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_stat_posts").assertContentDescriptionEquals("微博 88")
        composeRule.onNodeWithTag("user_profile_stat_following").assertContentDescriptionEquals("关注 1.2万")
        composeRule.onNodeWithTag("user_profile_stat_followers").assertContentDescriptionEquals("粉丝 3.4万")
        composeRule.onNodeWithText("88").assertIsDisplayed()
        composeRule.onNodeWithText("1.2万").assertIsDisplayed()
        composeRule.onNodeWithText("3.4万").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_posts_header").assertIsDisplayed()

        composeRule.onNodeWithTag("user_profile_back").performClick()
        composeRule.onNodeWithTag("user_profile_stat_following").performClick()
        composeRule.onNodeWithTag("user_profile_stat_followers").performClick()
        composeRule.waitForIdle()
        assertEquals(1, backCalls)
        assertEquals(1, followingCalls)
        assertEquals(1, followersCalls)
        assertEquals(0, refreshCalls)
        // W5A-4：顶栏手动刷新键已移除，刷新改由 PullToRefreshBox 下拉承载。
        composeRule.onNodeWithTag("user_profile_refresh").assertDoesNotExist()
        composeRule.onNodeWithTag("user_profile_pull_to_refresh").assertIsDisplayed()

        composeRule.onNodeWithTag("user_profile_list")
            .performScrollToNode(hasTestTag("user_profile_post_p1"))
        composeRule.onNodeWithTag("user_profile_post_p1").assertIsDisplayed()
        composeRule.onNodeWithText("第一条用户微博").assertIsDisplayed()
        composeRule.onNodeWithTag("post_card_p1").performClick()
        composeRule.waitForIdle()
        assertEquals("p1", openedPost?.id)
    }

    @Test
    fun userProfile_loadingStateShowsProgressAndHidesError() {
        composeRule.setContent {
            RippoTheme {
                UserProfileScreen(state = UserProfileUiState(isLoading = true))
            }
        }

        composeRule.onNodeWithTag("user_profile_loading").assertIsDisplayed()
        composeRule.onNodeWithText("正在加载用户主页…").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_error").assertDoesNotExist()
        composeRule.onNodeWithTag("user_profile_pull_to_refresh").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_refresh").assertDoesNotExist()
        composeRule.onNodeWithTag("user_profile_back").assertIsDisplayed()
    }

    @Test
    fun userProfile_commentIcon_forwardsCommentClickWithoutOpeningPost() {
        val post = samplePost(id = "p1")
        var openedPost: RippoPost? = null
        var commentPost: RippoPost? = null

        composeRule.setContent {
            RippoTheme {
                UserProfileScreen(
                    state = profileState(posts = listOf(post)),
                    callbacks = UserProfileCallbacks(
                        onOpenPost = { openedPost = it },
                        onCommentClick = { commentPost = it },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("user_profile_list")
            .performScrollToNode(hasTestTag("action_comment_p1"))
        composeRule.onNodeWithTag("action_comment_p1").performClick()
        composeRule.waitForIdle()

        assertEquals("p1", commentPost?.id)
        assertNull("评论图标不应触发帖子点击", openedPost)

        composeRule.onNodeWithTag("post_card_p1").performClick()
        composeRule.waitForIdle()
        assertEquals("p1", openedPost?.id)
        assertEquals("p1", commentPost?.id)
    }

    @Test
    fun userProfile_errorStateShowsUnderstandableMessageAndRetry() {
        var refreshCalls = 0
        var backCalls = 0
        composeRule.setContent {
            RippoTheme {
                UserProfileScreen(
                    state = UserProfileUiState(errorMessage = USER_PROFILE_NOT_FOUND_MESSAGE),
                    callbacks = UserProfileCallbacks(
                        onBack = { backCalls++ },
                        onRefresh = { refreshCalls++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("user_profile_error").assertIsDisplayed()
        composeRule.onNodeWithText("无法加载用户主页").assertIsDisplayed()
        composeRule.onNodeWithText(USER_PROFILE_NOT_FOUND_MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_pull_to_refresh").assertIsDisplayed()

        composeRule.onNodeWithText("重试").performClick()
        composeRule.onNodeWithTag("user_profile_back").performClick()
        composeRule.waitForIdle()
        assertEquals(1, refreshCalls)
        assertEquals(1, backCalls)
    }

    @Test
    fun userProfile_postsErrorKeepsProfile_andRetryOnlyReloadsPosts() {
        var refreshCalls = 0
        var retryPostsCalls = 0
        composeRule.setContent {
            RippoTheme {
                UserProfileScreen(
                    state = UserProfileUiState(
                        profile = sampleProfile(),
                        posts = emptyList(),
                        postsErrorMessage = USER_PROFILE_POSTS_ERROR_MESSAGE,
                    ),
                    callbacks = UserProfileCallbacks(
                        onRefresh = { refreshCalls++ },
                        onRetryPosts = { retryPostsCalls++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("user_profile_name").assertTextEquals("Rippo 用户")
        composeRule.onNodeWithTag("user_profile_list")
            .performScrollToNode(hasTestTag("user_profile_posts_error"))
        composeRule.onNodeWithTag("user_profile_posts_error").assertIsDisplayed()
        composeRule.onNodeWithText("微博加载失败").assertIsDisplayed()
        composeRule.onNodeWithText(USER_PROFILE_POSTS_ERROR_MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_posts_empty").assertDoesNotExist()

        composeRule.onNodeWithText("重试").performClick()
        composeRule.waitForIdle()
        assertEquals(1, retryPostsCalls)
        assertEquals(0, refreshCalls)
    }

    @Test
    fun userProfile_emptyPosts_showsEmptyStateWithProfileStillVisible() {
        composeRule.setContent {
            RippoTheme {
                UserProfileScreen(
                    state = profileState(
                        posts = emptyList(),
                        profile = sampleProfile(postsCount = 0),
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("user_profile_name").assertTextEquals("Rippo 用户")
        composeRule.onNodeWithTag("user_profile_list")
            .performScrollToNode(hasTestTag("user_profile_posts_empty"))
        composeRule.onNodeWithTag("user_profile_posts_empty").assertIsDisplayed()
        composeRule.onNodeWithText("暂无微博").assertIsDisplayed()
        composeRule.onNodeWithText("TA 还没有发布微博。").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_posts_error").assertDoesNotExist()
    }

    @Test
    fun userProfile_refreshing_usesPullToRefreshBoxInsteadOfRemovedTopBarButton() {
        composeRule.setContent {
            RippoTheme {
                UserProfileScreen(
                    state = profileState().copy(isRefreshing = true),
                )
            }
        }

        // W5A-4：LinearProgressIndicator 刷新条与顶栏刷新键均已移除，刷新态由 PullToRefreshBox 承载。
        composeRule.onNodeWithTag("user_profile_pull_to_refresh").assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_refresh").assertDoesNotExist()
        composeRule.onNodeWithTag("user_profile_refreshing").assertDoesNotExist()
        composeRule.onNodeWithTag("user_profile_name").assertTextEquals("Rippo 用户")
    }

    @Test
    fun userProfile_rendersUnderLightDarkAmoledThemes() {
        var themeMode by mutableStateOf(UiThemeMode.LIGHT)
        composeRule.setContent {
            RippoTheme(themeMode = themeMode) {
                UserProfileScreen(state = profileState())
            }
        }

        for (mode in listOf(UiThemeMode.LIGHT, UiThemeMode.DARK, UiThemeMode.AMOLED_BLACK)) {
            composeRule.runOnIdle { themeMode = mode }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("user_profile_name").assertTextEquals("Rippo 用户")
            composeRule.onNodeWithTag("user_profile_stat_followers")
                .assertContentDescriptionEquals("粉丝 3.4万")
            composeRule.onNodeWithTag("user_profile_pull_to_refresh").assertIsDisplayed()
        }
    }

    @Test
    fun userProfileRoute_withoutApi_showsServiceUnavailableErrorAndBackWorks() {
        var backCalls = 0
        var opened = 0
        composeRule.setContent {
            RippoTheme {
                UserProfileRoute(
                    uid = "u-1",
                    screenName = null,
                    actionApi = null,
                    onBack = { backCalls++ },
                    onOpenPost = { opened++ },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("user_profile_error").assertIsDisplayed()
        composeRule.onNodeWithText(USER_PROFILE_UNAVAILABLE_MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithTag("user_profile_back").performClick()
        composeRule.waitForIdle()
        assertEquals(1, backCalls)
        assertEquals(0, opened)
    }

    @Test
    fun bioText_collapsesWhitespaceAndFallsBackForBlank() {
        assertEquals("第一行 第二行", userProfileBioText(" 第一行\n\n第二行 "))
        assertEquals("还没有填写简介", userProfileBioText("  \n  "))
        assertTrue(userProfileBioText("普通简介").contains("简介"))
    }
}
