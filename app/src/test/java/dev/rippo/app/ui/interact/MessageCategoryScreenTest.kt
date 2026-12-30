package dev.rippo.app.ui.interact

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.message.CommentMessageItem
import dev.rippo.app.ui.message.LikeMessageItem
import dev.rippo.app.ui.message.MentionMessageItem
import dev.rippo.app.ui.message.MessageCallbacks
import dev.rippo.app.ui.message.MessageCategory
import dev.rippo.app.ui.message.MessageCategoryScreen
import dev.rippo.app.ui.message.MessageUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * W5C-3：统一消息页 3 个固定顶置分类入口打开的二级页（@我 / 评论 / 赞）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MessageCategoryScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleState() = MessageUiState(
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
                isUnread = true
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

    @Test
    fun mentionsCategory_showsMentionRowsAndDispatchesCallbacks() {
        var clickedMention: MentionMessageItem? = null
        var marked: MessageCategory? = null
        var backClicks = 0

        composeRule.setContent {
            MaterialTheme {
                MessageCategoryScreen(
                    category = MessageCategory.MENTIONS,
                    state = sampleState(),
                    callbacks = MessageCallbacks(
                        onMentionClick = { clickedMention = it },
                        onMarkCategoryRead = { marked = it }
                    ),
                    onBack = { backClicks++ }
                )
            }
        }

        composeRule.onNodeWithTag("message_category_pull_to_refresh").assertIsDisplayed()
        composeRule.onNodeWithTag("message_category_list_MENTIONS").assertIsDisplayed()
        composeRule.onNodeWithTag("message_mention_m1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("message_title_mention_m1", useUnmergedTree = true)
            .assertTextEquals("博主B @了我")
        composeRule.onNodeWithTag("message_unread_dot_mention_m1", useUnmergedTree = true)
            .assertIsDisplayed()

        composeRule.onNodeWithTag("message_mention_m1").performClick()
        assertEquals("m1", clickedMention?.id)

        composeRule.onNodeWithTag("message_category_mark_read").performClick()
        assertEquals(MessageCategory.MENTIONS, marked)

        composeRule.onNodeWithTag("message_category_back").performClick()
        assertEquals(1, backClicks)
    }

    @Test
    fun commentsCategory_showsOnlyCommentRowsWithExpectedTitle() {
        composeRule.setContent {
            MaterialTheme {
                MessageCategoryScreen(
                    category = MessageCategory.COMMENTS,
                    state = sampleState()
                )
            }
        }

        composeRule.onNodeWithTag("message_category_list_COMMENTS").assertIsDisplayed()
        composeRule.onNodeWithTag("message_comment_c1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("网友C: 说得太对了").assertIsDisplayed()
        composeRule.onNodeWithTag("message_mention_m1", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun emptyCategory_showsCategorySpecificEmptyState() {
        composeRule.setContent {
            MaterialTheme {
                MessageCategoryScreen(
                    category = MessageCategory.LIKES,
                    state = MessageUiState()
                )
            }
        }

        composeRule.onNodeWithTag("message_category_empty_LIKES").assertIsDisplayed()
        composeRule.onNodeWithText("暂无赞通知").assertIsDisplayed()
    }
}
