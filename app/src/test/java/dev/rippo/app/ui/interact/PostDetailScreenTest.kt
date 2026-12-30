package dev.rippo.app.ui.interact

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.detail.DetailRepostItem
import dev.rippo.app.ui.detail.DetailTab
import dev.rippo.app.ui.detail.PostDetailCallbacks
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PostDetailScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleState(): PostDetailUiState {
        val author = RippoUser(id = "u1", screenName = "Rippo 测试员")
        val originAuthor = RippoUser(id = "u2", screenName = "原作者")
        val commentMedia = RippoMedia(
            id = "cm1",
            type = MediaType.IMAGE,
            thumbnailUrl = "https://example.com/thumb.jpg",
            originalUrl = "https://example.com/orig.jpg"
        )
        return PostDetailUiState(
            post = RippoPost(
                id = "p1",
                author = author,
                text = "这是详情页主微博正文",
                createdAt = "10分钟前",
                source = "Android",
                retweetedPost = RippoPost(
                    id = "p0",
                    author = originAuthor,
                    text = "这是被转发的原博",
                    createdAt = "1小时前"
                ),
                repostsCount = 3,
                commentsCount = 2,
                likesCount = 9
            ),
            comments = listOf(
                RippoComment(
                    id = "c1",
                    author = RippoUser(id = "u3", screenName = "评论甲"),
                    text = "第一条评论",
                    createdAt = "5分钟前",
                    likesCount = 12,
                    image = commentMedia,
                    subComments = listOf(
                        RippoComment(
                            id = "c1_1",
                            author = RippoUser(id = "u4", screenName = "楼中楼乙"),
                            text = "楼中楼回复内容",
                            createdAt = "2分钟前"
                        )
                    )
                )
            ),
            reposts = listOf(
                DetailRepostItem(
                    id = "r1",
                    user = RippoUser(id = "u5", screenName = "转发丙"),
                    text = "转发支持",
                    createdAt = "3分钟前"
                )
            ),
            likes = listOf(RippoUser(id = "u6", screenName = "点赞丁"))
        )
    }

    @Test
    fun detail_renders_repost_nested_floor_sort_media_copy_and_quick_comment() {
        var state by mutableStateOf(sampleState())
        var copiedText: String? = null
        var clickedMediaId: String? = null
        var submittedComment: Pair<String, Boolean>? = null

        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = state,
                    callbacks = PostDetailCallbacks(
                        onSelectTab = { state = state.copy(selectedTab = it) },
                        onChangeCommentSort = { state = state.copy(commentSort = it) },
                        onCommentMediaClick = { clickedMediaId = it.id },
                        onCopyText = { copiedText = it },
                        onSubmitComment = { text, alsoRepost ->
                            submittedComment = text to alsoRepost
                            true
                        }
                    )
                )
            }
        }

        // 1. 正文、转发块、楼中楼均可见
        composeRule.onNodeWithTag("detail_pull_to_refresh").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_post_text").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_repost_card").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_subcomments_c1"))
        composeRule.onNodeWithTag("detail_subcomments_c1").assertIsDisplayed()
        composeRule.onNodeWithText("楼中楼乙: 楼中楼回复内容").assertIsDisplayed()

        // 2. 切换评论排序（热度 -> 时间）
        composeRule.onNodeWithTag("detail_comment_sort_toggle").assertTextContains("按热度")
        composeRule.onNodeWithTag("detail_comment_sort_toggle").performClick()
        assertEquals(CommentSort.TIME, state.commentSort)
        composeRule.onNodeWithTag("detail_comment_sort_toggle").assertTextContains("按时间")

        // 3. 点击评论缩略图触发看图回调
        composeRule.onNodeWithTag("detail_comment_media_c1").performClick()
        assertEquals("cm1", clickedMediaId)

        // 4. 长按主微博正文触发复制回调
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_post_text"))
        composeRule.onNodeWithTag("detail_post_text").performTouchInput { longClick() }
        assertEquals("这是详情页主微博正文", copiedText)

        // 5. 切换转发/点赞标签页
        composeRule.onNodeWithTag("detail_tab_REPOSTS").performClick()
        composeRule.onNodeWithText("转发支持").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_tab_LIKES").performClick()
        composeRule.onNodeWithText("点赞丁").assertIsDisplayed()

        // 6. 底部快捷评论 + 同时转发
        composeRule.onNodeWithTag("detail_quick_comment_input").performTextInput("写一条快捷评论")
        composeRule.onNodeWithTag("detail_also_repost_toggle").performClick()
        composeRule.onNodeWithTag("detail_quick_comment_send").performClick()
        assertTrue(submittedComment != null)
        assertEquals("写一条快捷评论", submittedComment?.first)
        assertEquals(true, submittedComment?.second)
        composeRule.onNodeWithText("写一条快捷评论").assertDoesNotExist()
    }

    @Test
    fun detail_keys_comment_draft_by_post_id_and_retains_text_on_submit_failure() {
        var state by mutableStateOf(sampleState())
        var shouldSucceed = false
        val submissions = mutableListOf<Pair<String, Boolean>>()

        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = state,
                    callbacks = PostDetailCallbacks(
                        onSubmitComment = { text, alsoRepost ->
                            submissions += text to alsoRepost
                            shouldSucceed
                        }
                    )
                )
            }
        }

        // 1. 在 p1 输入草稿并勾选同时转发，提交失败时保留草稿
        composeRule.onNodeWithTag("detail_quick_comment_input").performTextInput("失败待保留评论")
        composeRule.onNodeWithTag("detail_also_repost_toggle").performClick()
        composeRule.onNodeWithTag("detail_quick_comment_send").performClick()
        assertEquals(listOf("失败待保留评论" to true), submissions)
        composeRule.onNodeWithTag("detail_quick_comment_input").assertTextContains("失败待保留评论")

        // 2. 切换到另一条微博 p2 后，草稿与转发勾选状态均不串帖
        val p2 = state.post.copy(id = "p2", text = "第二条微博正文")
        state = state.copy(post = p2)
        composeRule.onNodeWithText("失败待保留评论").assertDoesNotExist()

        // 3. 在 p2 提交成功后清空输入
        shouldSucceed = true
        composeRule.onNodeWithTag("detail_quick_comment_input").performTextInput("第二条评论")
        composeRule.onNodeWithTag("detail_quick_comment_send").performClick()
        assertEquals(listOf("失败待保留评论" to true, "第二条评论" to false), submissions)
        composeRule.onNodeWithText("第二条评论").assertDoesNotExist()
    }
}
