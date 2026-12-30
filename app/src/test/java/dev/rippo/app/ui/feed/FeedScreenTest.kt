package dev.rippo.app.ui.feed

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.viewmodel.FeedUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FeedScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersPostsDividerAndGroupSwitcher() {
        var clickedPostId: String? = null
        var selectedGroupId: String? = null

        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        groups = listOf(
                            FeedGroup(id = "following", title = "全部关注", isSystem = true),
                            FeedGroup(id = "g2", title = "技术")
                        ),
                        selectedGroupId = "following",
                        items = listOf(
                            FeedItem.Post(samplePost("p2", "更新的微博")),
                            FeedItem.LastReadDivider(
                                groupId = "following",
                                lastReadPostId = "p1"
                            ),
                            FeedItem.Post(samplePost("p1", "上次看过的微博"))
                        )
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = { selectedGroupId = it },
                    onPostClick = { clickedPostId = it.id }
                )
            }
        }

        composeRule.onNodeWithTag("feed_group_switcher").assertIsDisplayed()
        composeRule.onNodeWithText("更新的微博").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_last_read_divider").assertIsDisplayed()
        composeRule.onNodeWithText("已刷到上次看过的位置").assertIsDisplayed()
        composeRule.onNodeWithText("上次看过的微博").assertIsDisplayed()

        composeRule.onNodeWithTag("post_card_p2").performClick()
        assertEquals("p2", clickedPostId)

        composeRule.onNodeWithTag("feed_group_switcher").performClick()
        composeRule.onNodeWithTag("feed_group_option_following").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_group_option_g2").performClick()
        assertEquals("g2", selectedGroupId)
    }

    @Test
    fun errorState_showsHumanMessageAndRetry() {
        var retryCount = 0

        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(errorMessage = "网络连接不畅，请检查网络后重试"),
                    onRefresh = { retryCount++ },
                    onLoadMore = {},
                    onSelectGroup = {}
                )
            }
        }

        composeRule.onNodeWithTag("feed_error_card").assertIsDisplayed()
        composeRule.onNodeWithText("暂时加载失败").assertIsDisplayed()
        composeRule.onNodeWithText("网络连接不畅，请检查网络后重试").assertIsDisplayed()

        composeRule.onNodeWithTag("feed_retry_button").performClick()
        assertEquals(1, retryCount)
    }

    @Test
    fun needsLoginState_showsReloginCard() {
        var loginCount = 0

        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        errorMessage = "登录可能已过期，请重新登录后重试",
                        needsLogin = true
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onLoginClick = { loginCount++ }
                )
            }
        }

        composeRule.onNodeWithTag("feed_login_card").assertIsDisplayed()
        composeRule.onNodeWithText("登录后查看关注时间线").assertIsDisplayed()

        composeRule.onNodeWithTag("feed_login_card_button").performClick()
        assertEquals(1, loginCount)
    }

    @Test
    fun emptyState_showsEmptyCardWithRefresh() {
        var refreshCount = 0

        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(),
                    onRefresh = { refreshCount++ },
                    onLoadMore = {},
                    onSelectGroup = {}
                )
            }
        }

        composeRule.onNodeWithTag("feed_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("暂时还没有新微博").assertIsDisplayed()

        composeRule.onNodeWithTag("feed_retry_button").performClick()
        assertEquals(1, refreshCount)
    }

    @Test
    fun emptyVisibleItemsWhileLoadingMore_showsLoadingInsteadOfEmptyState() {
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(isLoadingMore = true),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {}
                )
            }
        }

        // 整页被过滤/广告时可见 items 为空但服务端仍有下一页（仓库 hasMore=true），
        // 界面必须显示翻页加载态，不得提前显示“暂时还没有新微博”的空态。
        composeRule.onNodeWithTag("feed_loading").assertIsDisplayed()
        composeRule.onNodeWithTag("feed_empty_state").assertDoesNotExist()
    }

    @Test
    fun groupOption_followingAppearsOnlyOnceInMenu() {
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        groups = listOf(
                            FeedGroup(id = "following", title = "全部关注", isSystem = true),
                            FeedGroup(id = "following", title = "全部关注", isSystem = true),
                            FeedGroup(id = "g2", title = "技术")
                        ),
                        items = listOf(FeedItem.Post(samplePost("p1", "唯一微博")))
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {}
                )
            }
        }

        composeRule.onNodeWithTag("feed_group_switcher").performClick()
        composeRule.onAllNodesWithTag("feed_group_option_following").let { nodes ->
            // 菜单内同 id 分组只渲染一次（语义树中应仅有一项）。
            assertEquals(1, nodes.fetchSemanticsNodes().size)
        }
    }

    @Test
    fun groupSheet_scrollsThroughFourteenPlusGroups() {
        var selectedGroupId: String? = null
        val groups = listOf(
            FeedGroup(id = "following", title = "全部关注", isSystem = true),
        ) + (1..14).map { index ->
            FeedGroup(id = "g$index", title = "分组$index")
        }

        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        groups = groups,
                        selectedGroupId = "following",
                        items = listOf(FeedItem.Post(samplePost("p1", "唯一微博"))),
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = { selectedGroupId = it },
                )
            }
        }

        composeRule.onNodeWithTag("feed_group_switcher").performClick()
        composeRule.onNodeWithTag("feed_group_list")
            .performScrollToNode(hasTestTag("feed_group_option_g14"))
        composeRule.onNodeWithTag("feed_group_option_g14")
            .assertIsDisplayed()
            .performClick()
        assertEquals("g14", selectedGroupId)
    }

    @Test
    fun scrollToTopTrigger_isAcceptedAndScreenRenders() {
        // W5A-4：底栏激活重击 → RippoNavGraph 递增 scrollToTopTrigger → FeedScreen 回顶。
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = FeedUiState(
                        groups = listOf(FeedGroup(id = "following", title = "全部关注", isSystem = true)),
                        selectedGroupId = "following",
                        items = listOf(FeedItem.Post(samplePost("p1", "回顶测试微博"))),
                    ),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    scrollToTopTrigger = 1,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("回顶测试微博").assertIsDisplayed()
    }

    private fun samplePost(id: String, text: String): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u_$id", screenName = "博主$id"),
        text = text,
        createdAt = "2026-12-24T10:00:00Z"
    )
}
