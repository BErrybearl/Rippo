package dev.rippo.app.ui.interact

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.BrowseHistoryItem
import dev.rippo.app.ui.profile.ProfileCallbacks
import dev.rippo.app.ui.profile.ProfileScreen
import dev.rippo.app.ui.profile.ProfileUiState
import dev.rippo.app.ui.profile.ReadLaterItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProfileScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun scrollTo(tag: String) {
        composeRule.onNodeWithTag("profile_overview_list").performScrollToNode(hasTestTag(tag))
    }

    @Test
    fun profile_local_lists_settings_and_account_switcher() {
        var state by mutableStateOf(
            ProfileUiState(
                currentUser = RippoUser(id = "u1", screenName = "主账号"),
                bio = "轻量化阅读微博",
                followingCount = 88,
                followersCount = 120,
                favoritesCount = 15,
                draftsCount = 2,
                readLaterItems = listOf(
                    ReadLaterItem(
                        postId = "rl1",
                        authorName = "科普博主",
                        excerpt = "稍后再看的深度长文",
                        savedAtText = "今天"
                    )
                ),
                browseHistoryItems = listOf(
                    BrowseHistoryItem(
                        postId = "bh1",
                        authorName = "科技资讯",
                        excerpt = "刚刚看过的动态",
                        viewedAtText = "5分钟前"
                    )
                ),
                accounts = listOf(
                    AccountSummary(uid = "u1", screenName = "主账号", isActive = true),
                    AccountSummary(uid = "u2", screenName = "小号", isActive = false)
                )
            )
        )
        var drawerOpened = false
        var switchedToUid: String? = null

        composeRule.setContent {
            RippoTheme {
                ProfileScreen(
                    state = state,
                    onOpenDrawer = { drawerOpened = true },
                    callbacks = ProfileCallbacks(
                        onRemoveReadLater = { id ->
                            state = state.copy(
                                readLaterItems = state.readLaterItems.filterNot { it.postId == id }
                            )
                        },
                        onClearHistory = {
                            state = state.copy(browseHistoryItems = emptyList())
                        },
                        onSwitchAccount = { uid -> switchedToUid = uid }
                    )
                )
            }
        }

        // 1. Hobo「我」主页：头部 + 侧栏入口 + 统计条内容（无独立设置页入口）
        composeRule.onNodeWithTag("profile_drawer_button").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_entry_settings").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_drawer_button").performClick()
        assertTrue(drawerOpened)
        composeRule.onNodeWithTag("profile_pull_to_refresh").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_user_name").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("关注 88").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("粉丝 120").assertIsDisplayed()

        // 2. 打开稍后再看并移除一条
        scrollTo("profile_entry_read_later")
        composeRule.onNodeWithTag("profile_entry_read_later").performClick()
        composeRule.onNodeWithText("稍后再看的深度长文").assertIsDisplayed()
        composeRule.onNodeWithTag("read_later_remove_rl1").performClick()
        composeRule.onNodeWithText("稍后再看的深度长文").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_subview_back").performClick()

        // 3. 打开浏览历史并清空
        scrollTo("profile_entry_history")
        composeRule.onNodeWithTag("profile_entry_history").performClick()
        composeRule.onNodeWithText("刚刚看过的动态").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_subview_action").performClick()
        composeRule.onNodeWithText("刚刚看过的动态").assertDoesNotExist()
        composeRule.onNodeWithTag("profile_subview_back").performClick()

        // 4. V6.6：账号切换与管理已统一收归侧栏，本页「关于」不再重复展示账号管理入口
        composeRule.onNodeWithTag("profile_quick_accounts").assertDoesNotExist()
        assertEquals(null, switchedToUid)
    }

    @Test
    fun profileScreen_acceptsScrollToTopTrigger() {
        composeRule.setContent {
            RippoTheme {
                ProfileScreen(
                    state = ProfileUiState(currentUser = RippoUser(id = "u1", screenName = "主账号")),
                    scrollToTopTrigger = 1,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("profile_drawer_button").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_pull_to_refresh").assertIsDisplayed()
    }
}
