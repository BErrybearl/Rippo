package dev.rippo.app.ui.detail

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.NotificationItem
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.navigation.toCommentMessageItem
import dev.rippo.app.ui.navigation.toLikeMessageItem
import dev.rippo.app.ui.navigation.toMentionMessageItem
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * P1-4：通知点击高亮定位评论 + 楼中楼「查看原微博」。
 *
 * 覆盖：NotificationItem.commentId 解析（直取/嵌套/缺失/不误取 postId）、
 * message item 透传 commentId、定位纯函数、Compose 高亮与 1.5s 淡出、
 * 楼中楼入口 → 子页 → 「查看原微博」回主帖。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PostDetailNotificationHighlightTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ---- ① NotificationItem.commentId 解析 ----

    @Test
    fun notificationCommentId_parsesDirectNestedAndMissing_neverPostId() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("").toString().trimEnd('/')
            val api = WeiboActionApi(
                httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
                mobileBaseUrl = baseUrl,
                webBaseUrl = baseUrl,
                xsrfProvider = { "synthetic-mobile-st" },
                webXsrfProvider = { "synthetic-web-xsrf" },
            )

            // 顶层 comment_id
            server.enqueue(jsonResponse(notificationPage("""{"id":"n-1","user":{"id":1,"screen_name":"甲"},"mblog":{"id":"p-1","text_raw":"帖子"},"text":"评论了","comment_id":"c-101"}""")))
            val direct = api.fetchNotifications("comment").single()
            assertEquals("c-101", direct.commentId)
            assertEquals("p-1", direct.postId)

            // 顶层 cid 别名
            server.enqueue(jsonResponse(notificationPage("""{"id":"n-2","user":{"id":2,"screen_name":"乙"},"mblog":{"id":"p-2","text_raw":"帖子"},"text":"评论了","cid":"c-102"}""")))
            assertEquals("c-102", api.fetchNotifications("comment").single().commentId)

            // 嵌套 comment 对象（idstr）
            server.enqueue(jsonResponse(notificationPage("""{"id":"n-3","user":{"id":3,"screen_name":"丙"},"mblog":{"id":"p-3","text_raw":"帖子"},"text":"回复了","comment":{"idstr":"c-103","text":"嵌套评论"}}""")))
            assertEquals("c-103", api.fetchNotifications("comment").single().commentId)

            // 嵌套 target_comment 对象（数字 id）
            server.enqueue(jsonResponse(notificationPage("""{"id":"n-4","user":{"id":4,"screen_name":"丁"},"mblog":{"id":"p-4","text_raw":"帖子"},"text":"回复了","target_comment":{"id":104}}""")))
            assertEquals("104", api.fetchNotifications("comment").single().commentId)

            // 缺失：留空，绝不把 mblog 的帖子 id 当 commentId
            server.enqueue(jsonResponse(notificationPage("""{"id":"n-5","user":{"id":5,"screen_name":"戊"},"mblog":{"id":"p-5","text_raw":"帖子"},"text":"赞了你"}""")))
            val missing = api.fetchNotifications("like").single()
            assertEquals("", missing.commentId)
            assertEquals("p-5", missing.postId)

            // 空白 comment_id 回落 cid
            server.enqueue(jsonResponse(notificationPage("""{"id":"n-6","user":{"id":6,"screen_name":"己"},"mblog":{"id":"p-6","text_raw":"帖子"},"text":"评论了","comment_id":"","cid":"c-106"}""")))
            assertEquals("c-106", api.fetchNotifications("comment").single().commentId)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun notificationMessageItems_passThroughCommentId_withDefaultEmpty() {
        val sender = RippoUser(id = "sender-1", screenName = "博主")
        val item = NotificationItem(
            id = "n-1",
            sender = sender,
            text = "评论了你的微博",
            targetExcerpt = "原文",
            createdAt = "1 分钟前",
            postId = "p-1",
            unread = true,
            commentId = "c-9",
        )
        assertEquals("c-9", item.toCommentMessageItem().commentId)
        assertEquals("c-9", item.toMentionMessageItem().commentId)
        assertEquals("c-9", item.toLikeMessageItem().commentId)
        assertEquals("p-1", item.toCommentMessageItem().postId)

        // 旧构造（无 commentId）默认空串，保持旧测试/旧调用兼容。
        val old = NotificationItem(id = "n-2", sender = sender, text = "旧")
        assertEquals("", old.commentId)
        assertEquals("", old.toCommentMessageItem().commentId)
        assertEquals("", old.toLikeMessageItem().commentId)
        assertEquals("", old.toMentionMessageItem().commentId)
    }

    // ---- ② 定位纯函数 ----

    @Test
    fun detailTargetCommentPosition_findsRootSubAndMissing() {
        val comments = listOf(
            comment("c1"),
            comment(
                "c2",
                subComments = listOf(comment("c2_1"), comment("c2_2")),
            ),
            comment("c3"),
        )

        assertEquals(DetailTargetCommentPosition(rootIndex = 0), detailTargetCommentPosition(comments, "c1"))
        assertEquals(DetailTargetCommentPosition(rootIndex = 1, subIndex = 1), detailTargetCommentPosition(comments, "c2_2"))
        assertTrue(detailTargetCommentPosition(comments, "c2_2")!!.isSubComment)
        assertFalse(detailTargetCommentPosition(comments, "c2")!!.isSubComment)
        assertNull(detailTargetCommentPosition(comments, "does-not-exist"))
        assertNull(detailTargetCommentPosition(comments, null))
        assertNull(detailTargetCommentPosition(comments, "  "))

        assertEquals(1, detailTargetCommentIndex(comments, "c2_2"))
        assertEquals(-1, detailTargetCommentIndex(comments, "missing"))
        assertEquals(DETAIL_COMMENTS_SECTION_INDEX + 1, detailTargetCommentScrollIndex(comments, "c2_2"))
        assertEquals(-1, detailTargetCommentScrollIndex(comments, "missing"))
    }

    @Test
    fun detailTargetCommentHighlight_stateMachineIs1500ms() {
        assertTrue(detailTargetCommentHighlightActive(0))
        assertTrue(detailTargetCommentHighlightActive(DETAIL_TARGET_COMMENT_HIGHLIGHT_MS - 1))
        assertFalse(detailTargetCommentHighlightActive(DETAIL_TARGET_COMMENT_HIGHLIGHT_MS))
        assertFalse(detailTargetCommentHighlightActive(DETAIL_TARGET_COMMENT_HIGHLIGHT_MS + 1))
        assertFalse(detailTargetCommentHighlightActive(-1))
        assertEquals(DetailTargetCommentHighlightPhase.ACTIVE, detailTargetCommentHighlightPhase(0))
        assertEquals(
            DetailTargetCommentHighlightPhase.FADING,
            detailTargetCommentHighlightPhase(DETAIL_TARGET_COMMENT_HIGHLIGHT_MS),
        )
        assertEquals(
            DetailTargetCommentHighlightPhase.NONE,
            detailTargetCommentHighlightPhase(
                DETAIL_TARGET_COMMENT_HIGHLIGHT_MS + DETAIL_TARGET_COMMENT_FADE_MS
            ),
        )
    }

    // ---- ③ Compose：targetCommentId 定位 + 高亮 ----

    @Test
    fun targetCommentId_scrollsToTargetComment_andHighlightsThenFades() {
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = longPost(),
                        comments = numberedComments(),
                        targetCommentId = "c12",
                    )
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_comment_c12").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_comment_highlight_c12", useUnmergedTree = true).assertExists()

        composeRule.mainClock.advanceTimeBy(DETAIL_TARGET_COMMENT_HIGHLIGHT_MS + 500L)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_comment_highlight_c12", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun targetCommentId_waitsForAsyncCommentsThenLocates() {
        var state by mutableStateOf(
            PostDetailUiState(post = longPost(), comments = emptyList(), targetCommentId = "c12")
        )
        composeRule.setContent {
            RippoTheme { PostDetailScreen(state = state) }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_empty_comments").assertIsDisplayed()

        state = state.copy(comments = numberedComments())
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_comment_c12").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_comment_highlight_c12", useUnmergedTree = true).assertExists()
    }

    @Test
    fun targetCommentId_switchesFromOtherTabToCommentsThenLocates() {
        var state by mutableStateOf(
            PostDetailUiState(
                post = longPost(),
                comments = numberedComments(),
                selectedTab = DetailTab.REPOSTS,
                targetCommentId = "c12",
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
                        }
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        assertTrue("应自动切到评论页签", selectedTabs.isNotEmpty())
        assertEquals(DetailTab.COMMENTS, selectedTabs.first())
        composeRule.onNodeWithTag("detail_comment_c12").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_comment_highlight_c12", useUnmergedTree = true).assertExists()
    }

    @Test
    fun targetCommentId_missingCommentDoesNotScrollOrCrash() {
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = longPost(),
                        comments = numberedComments(),
                        targetCommentId = "missing-comment",
                    )
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_post_text").assertIsDisplayed()
        assertCommentNotOnScreen("detail_comment_c1")
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("detail_comment_highlight_c1", useUnmergedTree = true)
                .fetchSemanticsNodes().size,
        )
    }

    @Test
    fun targetCommentId_subCommentHighlightsRootAndSubRow() {
        val comments = listOf(
            RippoComment(
                id = "c1",
                author = RippoUser(id = "cu1", screenName = "评论甲"),
                text = "根评论一",
                createdAt = "2026-12-26T01:20:00Z",
                subComments = listOf(
                    RippoComment(
                        id = "c1_1",
                        author = RippoUser(id = "su1", screenName = "楼中楼乙"),
                        text = "楼中楼回复一",
                        createdAt = "2026-12-26T01:21:00Z",
                    ),
                    RippoComment(
                        id = "c1_2",
                        author = RippoUser(id = "su2", screenName = "楼中楼丙"),
                        text = "楼中楼回复二",
                        createdAt = "2026-12-26T01:22:00Z",
                    ),
                ),
            ),
            RippoComment(
                id = "c2",
                author = RippoUser(id = "cu2", screenName = "评论丁"),
                text = "根评论二",
                createdAt = "2026-12-26T01:23:00Z",
            ),
        )
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = longPost(),
                        comments = comments,
                        targetCommentId = "c1_2",
                    )
                )
            }
        }
        composeRule.waitForIdle()
        // 命中楼中楼子评：高亮根评论 + 对应子评行。
        composeRule.onNodeWithTag("detail_comment_highlight_c1", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("detail_subcomment_highlight_c1_2", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("detail_subcomment_highlight_c1_1", useUnmergedTree = true).assertDoesNotExist()
    }

    // ---- ④ 楼中楼子页 + 查看原微博 ----

    @Test
    fun subCommentEntry_opensThreadDialog_andViewOriginalScrollsBackToMainPost() {
        val listState = LazyListState()
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = longPost(), comments = threadComments()),
                    externalListState = listState,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_list").performScrollToIndex(DETAIL_COMMENTS_SECTION_INDEX)
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_subcomments_entry_c1"))
        composeRule.onNodeWithTag("detail_subcomments_c1").assertIsDisplayed()
        composeRule.onNodeWithText("楼中楼乙: 楼中楼回复一").assertIsDisplayed()
        composeRule.onNodeWithText("共 2 条回复").assertIsDisplayed()
        assertTrue("打开子页前列表应已滚离顶部", listState.firstVisibleItemIndex > 0)

        composeRule.onNodeWithTag("detail_subcomments_entry_c1", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_subcomments_thread").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_subcomments_view_original").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_subcomment_row_c1_1").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_subcomment_row_c1_2").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_subcomments_view_original").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_subcomments_thread").assertDoesNotExist()
        assertEquals(0, listState.firstVisibleItemIndex)
        composeRule.onNodeWithTag("detail_post_text").assertIsDisplayed()
    }

    @Test
    fun subCommentViewOriginal_switchesToCommentsWhenCurrentlyOnAnotherTab() {
        var state by mutableStateOf(
            PostDetailUiState(post = longPost(), comments = threadComments())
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
                        }
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_subcomments_entry_c1"))
        composeRule.onNodeWithTag("detail_subcomments_entry_c1", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        // 子页打开后模拟用户此刻在别的页签：点「查看原微博」应先切回 COMMENTS 再回主帖。
        state = state.copy(selectedTab = DetailTab.REPOSTS)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_subcomments_view_original").performClick()
        composeRule.waitForIdle()
        assertTrue(selectedTabs.contains(DetailTab.COMMENTS))
        assertEquals(DetailTab.COMMENTS, state.selectedTab)
        composeRule.onNodeWithTag("detail_subcomments_thread").assertDoesNotExist()
        composeRule.onNodeWithTag("detail_post_text").assertIsDisplayed()
    }

    @Test
    fun subCommentEntry_hiddenWhenCommentThreadDisplayDisabled() {
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = longPost(), comments = threadComments()),
                    commentThreadDisplay = false,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_comment_c1"))
        composeRule.onNodeWithTag("detail_comment_c1").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_subcomments_c1").assertDoesNotExist()
        composeRule.onNodeWithTag("detail_subcomments_entry_c1", useUnmergedTree = true).assertDoesNotExist()
    }

    // ---- helpers ----

    private fun notificationPage(itemJson: String): String =
        """{"ok":1,"data":{"list":[$itemJson]}}"""

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(body)

    private fun comment(
        id: String,
        subComments: List<RippoComment> = emptyList(),
    ): RippoComment = RippoComment(
        id = id,
        author = RippoUser(id = "u_$id", screenName = "评论员$id"),
        text = "评论 $id",
        createdAt = "2026-12-26T01:20:00Z",
        subComments = subComments,
    )

    private fun longPost(id: String = "p1"): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u1", screenName = "详情作者"),
        text = "带九宫格媒体的详情正文",
        createdAt = "2026-12-26T01:26:00Z",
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

    private fun numberedComments(prefix: String = "c"): List<RippoComment> = (1..30).map { index ->
        RippoComment(
            id = "$prefix$index",
            author = RippoUser(id = "cu$index", screenName = "评论员$index"),
            text = "评论内容 $index",
            createdAt = "2026-12-26T01:20:00Z",
        )
    }

    private fun threadComments(): List<RippoComment> = listOf(
        RippoComment(
            id = "c1",
            author = RippoUser(id = "cu1", screenName = "评论甲"),
            text = "根评论一",
            createdAt = "2026-12-26T01:20:00Z",
            subComments = listOf(
                RippoComment(
                    id = "c1_1",
                    author = RippoUser(id = "su1", screenName = "楼中楼乙"),
                    text = "楼中楼回复一",
                    createdAt = "2026-12-26T01:21:00Z",
                ),
                RippoComment(
                    id = "c1_2",
                    author = RippoUser(id = "su2", screenName = "楼中楼丙"),
                    text = "楼中楼回复二",
                    createdAt = "2026-12-26T01:22:00Z",
                ),
            ),
        ),
        RippoComment(
            id = "c2",
            author = RippoUser(id = "cu2", screenName = "评论丁"),
            text = "根评论二",
            createdAt = "2026-12-26T01:23:00Z",
        ),
    )

    /** 断言带 [tag] 的节点不在首屏（未组合，或虽组合但完全位于视口外）。 */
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
}
