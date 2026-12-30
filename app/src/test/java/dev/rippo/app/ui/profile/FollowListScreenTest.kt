package dev.rippo.app.ui.profile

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
import dev.rippo.app.data.api.FollowUserMeta
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.viewmodel.FollowListUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FollowListScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun followListScreen_showsTitleForFollowingAndFollowers_andStates() {
        var state by mutableStateOf(FollowListUiState(isLoading = true, hasLoaded = false))
        var isFollowers by mutableStateOf(false)
        var retries = 0
        var logins = 0

        composeRule.setContent {
            RippoTheme {
                FollowListScreen(
                    state = state,
                    isFollowers = isFollowers,
                    screenName = "测试号",
                    callbacks = FollowListCallbacks(
                        onRefresh = { retries++ },
                        onLoginClick = { logins++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithText("关注").assertIsDisplayed()
        composeRule.onNodeWithTag("follow_list_loading").assertIsDisplayed()

        composeRule.runOnIdle {
            isFollowers = true
            state = FollowListUiState(isLoading = false, hasLoaded = true)
        }
        composeRule.onNodeWithText("粉丝").assertIsDisplayed()
        composeRule.onNodeWithTag("follow_list_empty").assertIsDisplayed()
        composeRule.onNodeWithText("暂无粉丝").assertIsDisplayed()

        composeRule.runOnIdle {
            state = FollowListUiState(
                isLoading = false,
                hasLoaded = true,
                errorKind = OnlineFailureKind.NEED_LOGIN,
                errorMessage = OnlineFailureKind.NEED_LOGIN.userMessage,
            )
        }
        composeRule.onNodeWithTag("follow_list_error").assertIsDisplayed()
        composeRule.onNodeWithText(OnlineFailureKind.NEED_LOGIN.userMessage).assertIsDisplayed()
        composeRule.onNodeWithText("去登录").performClick()
        assertEquals(1, logins)
        composeRule.onNodeWithText("重试").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun followListScreen_rendersUsersAndHandlesClickAndLoadMoreError() {
        val u1 = RippoUser(id = "101", screenName = "关注者甲", verified = true)
        val u2 = RippoUser(id = "102", screenName = "关注者乙")
        val opened = mutableListOf<String>()
        var backs = 0
        var retryLoadMore = 0

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                FollowListScreen(
                    state = FollowListUiState(
                        users = listOf(u1, u2),
                        userMeta = mapOf(
                            "101" to FollowUserMeta(
                                description = "独立开发者",
                                followersCount = 12345,
                                followingCount = 88,
                            ),
                        ),
                        hasMore = true,
                        hasLoaded = true,
                        loadMoreErrorMessage = OnlineFailureKind.OFFLINE.userMessage,
                    ),
                    isFollowers = false,
                    callbacks = FollowListCallbacks(
                        onBack = { backs++ },
                        onOpenUser = { opened += it.id },
                        onRetryLoadMore = { retryLoadMore++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("follow_list").assertIsDisplayed()
        composeRule.onNodeWithTag("follow_user_name_101", useUnmergedTree = true)
            .assertTextEquals("关注者甲")
        composeRule.onNodeWithTag("follow_user_desc_101", useUnmergedTree = true)
            .assertTextEquals("独立开发者")
        composeRule.onNodeWithTag("follow_user_stats_101", useUnmergedTree = true)
            .assertTextEquals("粉丝 1.2万 · 关注 88")

        composeRule.onNodeWithTag("follow_user_row_102").performClick()
        assertEquals(listOf("102"), opened)

        composeRule.onNodeWithTag("follow_list_load_more_error").assertIsDisplayed()
        composeRule.onNodeWithTag("follow_list_load_more_retry").performClick()
        assertEquals(1, retryLoadMore)

        composeRule.onNodeWithTag("follow_list_back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun followListRoute_withoutApiShowsErrorAndBackWorks() {
        var backs = 0
        composeRule.setContent {
            RippoTheme {
                FollowListRoute(
                    uid = "u1",
                    isFollowers = true,
                    actionApi = null,
                    onBack = { backs++ },
                    onOpenUser = {},
                )
            }
        }

        composeRule.onNodeWithTag("follow_list_error").assertIsDisplayed()
        composeRule.onNodeWithTag("follow_list_back").performClick()
        assertEquals(1, backs)
    }
}
