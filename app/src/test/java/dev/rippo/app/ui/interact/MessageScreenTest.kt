package dev.rippo.app.ui.interact

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.message.CommentMessageItem
import dev.rippo.app.ui.message.DirectMessageConversation
import dev.rippo.app.ui.message.LikeMessageItem
import dev.rippo.app.ui.message.MentionMessageItem
import dev.rippo.app.ui.message.MessageCallbacks
import dev.rippo.app.ui.message.MessageCategory
import dev.rippo.app.ui.message.MessageScreen
import dev.rippo.app.ui.message.MessageUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.junit.Assert.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MessageScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun message_unifiedPage_showsThreeCategoryEntriesAndConversationRow() {
        var clickedCategory: MessageCategory? = null
        var clickedConversationId: String? = null
        val state = MessageUiState(
            conversations = listOf(
                DirectMessageConversation(
                    id = "dm1",
                    peer = RippoUser(id = "u1", screenName = "好友A"),
                    lastMessage = "晚上一起吃饭吗",
                    timeText = "12:30",
                    unreadCount = 2
                )
            ),
            mentions = listOf(
                MentionMessageItem(
                    id = "m1",
                    sender = RippoUser(id = "u2", screenName = "博主B"),
                    excerpt = "@你 快看这条微博",
                    timeText = "11:00",
                    postId = "p1"
                )
            ),
            comments = listOf(
                CommentMessageItem(
                    id = "c1",
                    sender = RippoUser(id = "u3", screenName = "网友C"),
                    commentText = "说得太对了",
                    targetExcerpt = "我的原微博",
                    timeText = "10:15",
                    postId = "p2"
                )
            ),
            likes = listOf(
                LikeMessageItem(
                    id = "l1",
                    sender = RippoUser(id = "u4", screenName = "同学D"),
                    targetExcerpt = "今日分享",
                    timeText = "09:00",
                    postId = "p3"
                )
            )
        )

        composeRule.setContent {
            MaterialTheme {
                MessageScreen(
                    state = state,
                    callbacks = MessageCallbacks(
                        onCategoryClick = { clickedCategory = it },
                        onConversationClick = { clickedConversationId = it.id }
                    )
                )
            }
        }

        // W5A-4：消息页统一包在 PullToRefreshBox 内。
        composeRule.onNodeWithTag("message_pull_to_refresh").assertIsDisplayed()

        // W5C-3：旧 4-Tab 切换条已移除，改为 3 个固定顶置分类入口（点击进入二级页）。
        composeRule.onNodeWithTag("message_topbar_title").assertTextEquals("消息")
        composeRule.onNodeWithTag("message_category_mentions").assertIsDisplayed()
        composeRule.onNodeWithTag("message_category_comments").assertIsDisplayed()
        composeRule.onNodeWithTag("message_category_likes").assertIsDisplayed()

        composeRule.onNodeWithTag("message_category_mentions").performClick()
        assertEquals(MessageCategory.MENTIONS, clickedCategory)
        composeRule.onNodeWithTag("message_category_comments").performClick()
        assertEquals(MessageCategory.COMMENTS, clickedCategory)
        composeRule.onNodeWithTag("message_category_likes").performClick()
        assertEquals(MessageCategory.LIKES, clickedCategory)

        // 私信会话流仍是默认列表；点击会话进入会话详情。
        composeRule.onNodeWithTag("message_list")
            .performScrollToNode(hasTestTag("message_dm_dm1"))
        composeRule.onNodeWithText("晚上一起吃饭吗").assertIsDisplayed()
        composeRule.onNodeWithTag("message_dm_dm1").performClick()
        assertEquals("dm1", clickedConversationId)
    }

    @Test
    fun message_rows_use_avatar_time_formatter_and_red_blue_unread_dots() {
        var state by mutableStateOf(
            MessageUiState(
                conversations = listOf(
                    DirectMessageConversation(
                        id = "dm1",
                        peer = RippoUser(
                            id = "u1",
                            screenName = "这是一个非常非常长的私信昵称",
                            verified = true
                        ),
                        lastMessage = "晚上一起吃饭吗",
                        timeText = "2020-01-02 03:04:00",
                        unreadCount = 12
                    )
                ),
                mentions = listOf(
                    MentionMessageItem(
                        id = "m1",
                        sender = RippoUser(id = "u2", screenName = "博主B"),
                        excerpt = "@你 快看这条微博",
                        timeText = "11:00",
                        postId = "p1",
                        isUnread = true
                    )
                ),
                comments = listOf(
                    CommentMessageItem(
                        id = "c1",
                        sender = RippoUser(id = "u3", screenName = "网友C"),
                        commentText = "说得太对了",
                        targetExcerpt = "我的原微博",
                        timeText = "10:15",
                        postId = "p2",
                        isUnread = false
                    )
                ),
                likes = listOf(
                    LikeMessageItem(
                        id = "l1",
                        sender = RippoUser(id = "u4", screenName = "同学D"),
                        targetExcerpt = "今日分享",
                        timeText = "09:00",
                        postId = "p3",
                        isUnread = true
                    )
                )
            )
        )

        composeRule.setContent {
            MaterialTheme {
                MessageScreen(state = state)
            }
        }

        // 私信：RippoAvatar + 短日期时间（messageDisplayTime: 非当天 MM/dd）+ 红色未读计数点。
        composeRule.onNodeWithTag("message_list").assertIsDisplayed()
        composeRule.onNodeWithTag("message_avatar_dm_dm1", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("message_title_dm_dm1", useUnmergedTree = true)
            .assertTextEquals("这是一个非常非常长的私信昵称")
        composeRule.onNodeWithTag("message_time_dm_dm1", useUnmergedTree = true)
            .assertTextEquals("01/02")
        composeRule.onNodeWithTag("message_unread_badge_dm_dm1", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("12", useUnmergedTree = true)
            .assertTextEquals("12")

        // 搜索态：@我 / 评论 / 赞 通知条目按关键字离线过滤出现（旧 4-Tab 切换已移除）。
        composeRule.runOnIdle { state = state.copy(searchQuery = "博主B") }
        composeRule.onNodeWithTag("message_mention_m1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("message_title_mention_m1", useUnmergedTree = true)
            .assertTextEquals("博主B @了我")
        composeRule.onNodeWithTag("message_time_mention_m1", useUnmergedTree = true)
            .assertTextEquals("11:00")
        composeRule.onNodeWithTag("message_unread_dot_mention_m1", useUnmergedTree = true)
            .assertIsDisplayed()

        // 评论：已读行不出现蓝色圆点；文案保持既有断言。
        composeRule.runOnIdle { state = state.copy(searchQuery = "网友C") }
        composeRule.onNodeWithTag("message_comment_c1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("网友C: 说得太对了").assertIsDisplayed()
        composeRule.onNodeWithTag("message_unread_dot_comment_c1", useUnmergedTree = true)
            .assertDoesNotExist()

        // 赞：未读蓝色圆点 + 文案保持既有断言。
        composeRule.runOnIdle { state = state.copy(searchQuery = "同学D") }
        composeRule.onNodeWithTag("message_like_l1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("同学D 赞了你的微博").assertIsDisplayed()
        composeRule.onNodeWithTag("message_unread_dot_like_l1", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun message_empty_and_error_states_are_unified_with_callbacks() {
        var retried = 0
        var loginClicked = 0
        var state by mutableStateOf(
            MessageUiState(loadFailure = OnlineFailureKind.OFFLINE)
        )

        composeRule.setContent {
            MaterialTheme {
                MessageScreen(
                    state = state,
                    callbacks = MessageCallbacks(
                        onRetryLoad = { retried++ },
                        onLoginClick = { loginClicked++ }
                    )
                )
            }
        }

        // 错误态走 RippoEmptyErrorState：重试 / 会话失效去登录。
        composeRule.onNodeWithTag("message_error_state").assertIsDisplayed()
        composeRule.onNodeWithText("重试").performClick()
        assertEquals(1, retried)

        composeRule.runOnIdle {
            state = state.copy(loadFailure = OnlineFailureKind.NEED_LOGIN)
        }
        composeRule.onNodeWithText("去登录").assertIsDisplayed().performClick()
        assertEquals(1, loginClicked)

        // 新 UI 空态：私信空态卡 + 3 个顶置分类入口仍常驻（分类空态在各自二级页）。
        composeRule.runOnIdle { state = MessageUiState() }
        composeRule.onNodeWithTag("message_empty_DM").assertIsDisplayed()
        composeRule.onNodeWithText("暂无私信").assertIsDisplayed()
        composeRule.onNodeWithTag("message_category_mentions").assertIsDisplayed()
        composeRule.onNodeWithTag("message_category_comments").assertIsDisplayed()
        composeRule.onNodeWithTag("message_category_likes").assertIsDisplayed()

        // 搜索无结果时显示统一「未找到相关消息」空态。
        composeRule.runOnIdle { state = state.copy(searchQuery = "没有任何匹配") }
        composeRule.onNodeWithTag("message_search_empty").assertIsDisplayed()
        composeRule.onNodeWithText("未找到相关消息").assertIsDisplayed()
    }

    @Test
    fun messageScreen_acceptsScrollToTopTrigger() {
        composeRule.setContent {
            MaterialTheme {
                MessageScreen(
                    state = MessageUiState(
                        conversations = listOf(
                            DirectMessageConversation(
                                id = "dm1",
                                peer = RippoUser(id = "u1", screenName = "好友A"),
                                lastMessage = "回顶测试消息",
                                timeText = "12:30",
                                unreadCount = 0
                            )
                        )
                    ),
                    scrollToTopTrigger = 1
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("回顶测试消息").assertIsDisplayed()
    }
}
