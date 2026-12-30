package dev.rippo.app.ui.detail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V5 Wave 6D：卡片评论图标直达评论区——单列 / Tab 滑动 pager 真正滚动到评论区，
 * 可选自动聚焦底栏输入框；默认入口保持不滚动、不抢焦点。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Wave6DPostDetailFocusTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun longPost(id: String = "p1"): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u1", screenName = "详情作者"),
        text = "带九宫格媒体的详情正文",
        createdAt = "2026-12-26T01:26:00Z",
        // 3×3 媒体网格把主帖撑高，确保评论区初始在首屏之外（Robolectric 文本测量不保证多行高度）。
        media = (1..9).map { index ->
            RippoMedia(
                id = "m$index",
                type = MediaType.IMAGE,
                thumbnailUrl = "",
                originalUrl = "",
                width = 800,
                height = 800,
            )
        },
        commentsCount = 30,
        repostsCount = 2,
        likesCount = 5,
    )

    private fun comments(prefix: String = "c"): List<RippoComment> = (1..30).map { index ->
        RippoComment(
            id = "$prefix$index",
            author = RippoUser(id = "cu$index", screenName = "评论员$index"),
            text = "评论内容 $index",
            createdAt = "2026-12-26T01:20:00Z",
        )
    }

    /** 断言评论区首条当前不在首屏（未组合，或虽组合但完全位于视口外）。 */
    private fun assertCommentNotOnScreen(tag: String) {
        val nodes = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
        if (nodes.isEmpty()) return
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "评论区节点 $tag 不应出现在首屏：nodes=${nodes.map { it.boundsInRoot }}, root=$root",
            nodes.none { node ->
                node.boundsInRoot.top < root.bottom && node.boundsInRoot.bottom > root.top
            },
        )
    }

    @Test
    fun focusHelpers_commentSectionIndexAndOnceGate() {
        assertEquals(2, DETAIL_COMMENTS_SECTION_INDEX)
        assertEquals(2, detailCommentsScrollTargetIndex(hasLoadFailure = false))
        assertEquals(-1, detailCommentsScrollTargetIndex(hasLoadFailure = true))

        assertFalse(shouldHandleDetailCommentFocus(false, false, false))
        assertTrue(shouldHandleDetailCommentFocus(true, false, false))
        assertTrue(shouldHandleDetailCommentFocus(false, true, false))
        assertFalse("已处理过不得重复触发", shouldHandleDetailCommentFocus(true, true, true))
    }

    @Test
    fun defaultEntry_doesNotScrollOrFocusCommentInput() {
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = longPost(), comments = comments()),
                )
            }
        }
        composeRule.waitForIdle()

        // 主帖带九宫格：不定位时首条评论不在首屏
        composeRule.onNodeWithTag("detail_post_text").assertIsDisplayed()
        assertCommentNotOnScreen("detail_comment_c1")
        composeRule.onNodeWithTag("detail_quick_comment_input").assertIsNotFocused()
    }

    @Test
    fun focusCommentsOnEnter_scrollsSingleListToCommentSection_withoutStealingFocus() {
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = longPost(), comments = comments()),
                    focusCommentsOnEnter = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_comment_c1").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_quick_comment_input").assertIsNotFocused()
    }

    @Test
    fun autoFocusCommentInputOnEnter_focusesQuickCommentInput() {
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = longPost(), comments = comments()),
                    focusCommentsOnEnter = true,
                    autoFocusCommentInputOnEnter = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_comment_c1").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_quick_comment_input").assertIsFocused()
    }

    @Test
    fun focusCommentsOnEnter_withTabSwipe_switchesToCommentsPageAndScrollsItsList() {
        var state by mutableStateOf(
            PostDetailUiState(
                post = longPost(),
                comments = comments(),
                selectedTab = DetailTab.REPOSTS,
            )
        )
        val selectedTabs = mutableListOf<DetailTab>()

        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = state,
                    callbacks = PostDetailCallbacks(
                        onSelectTab = { tab ->
                            selectedTabs += tab
                            state = state.copy(selectedTab = tab)
                        },
                    ),
                    focusCommentsOnEnter = true,
                    enableTabSwipe = true,
                )
            }
        }
        composeRule.waitForIdle()

        assertTrue("应切换到评论页签", selectedTabs.isNotEmpty())
        assertEquals(DetailTab.COMMENTS, selectedTabs.first())
        assertTrue("不得回切其他页签：$selectedTabs", selectedTabs.all { it == DetailTab.COMMENTS })
        composeRule.onNodeWithTag("detail_tab_pager").assertIsDisplayed()
        // 不只是切 Tab：评论页的列表必须真正滚动到评论区
        composeRule.onNodeWithTag("detail_comment_c1").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_quick_comment_input").assertIsNotFocused()
    }

    @Test
    fun focusCommentsOnEnter_withTabSwipe_staysOnCommentsPageAndScrolls() {
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = longPost(),
                        comments = comments(),
                        selectedTab = DetailTab.COMMENTS,
                    ),
                    focusCommentsOnEnter = true,
                    enableTabSwipe = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_tab_pager").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_comment_c1").assertIsDisplayed()
    }

    @Test
    fun focusCommentsOnEnter_triggersAgainWhenPostIdChanges() {
        var state by mutableStateOf(
            PostDetailUiState(post = longPost("p1"), comments = comments("a"))
        )
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = state,
                    focusCommentsOnEnter = true,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_comment_a1").assertIsDisplayed()

        // 先手动回顶，确保再次定位确实是新触发的结果
        composeRule.onNodeWithTag("detail_list").performScrollToIndex(0)
        composeRule.waitForIdle()
        assertCommentNotOnScreen("detail_comment_a1")

        state = PostDetailUiState(post = longPost("p2"), comments = comments("b"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_comment_b1").assertIsDisplayed()
    }
}
