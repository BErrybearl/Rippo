package dev.rippo.app.ui.navigation

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.UiFeedGroup
import dev.rippo.app.core.model.UiMedia
import dev.rippo.app.core.model.UiMediaType
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.detail.DetailTab
import dev.rippo.app.ui.detail.PostDetailCallbacks
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import dev.rippo.app.ui.media.ImageViewerScreen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * W6E：退出微博图片查看器（及其它二级页返回）后保持阅读位置。
 *
 * 覆盖真实 [RippoMainShell] 路由栈：首页/详情滚动 → 打开图片查看器 → 关闭后仍在原位；
 * 同时覆盖 PostDetail 评论图（含单列与 Tab 滑动分页）以及新内容/重开详情不复用旧位置，
 * 并验证 6D「卡片评论图标直达评论区」返回后不重复跳转。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Wave6EImageScrollRestorationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val verticalList: SemanticsMatcher =
        SemanticsMatcher("vertical scrollable list") { node ->
            node.config.contains(SemanticsProperties.VerticalScrollAxisRange) &&
                node.config.contains(SemanticsProperties.CollectionInfo)
        } and hasScrollToIndexAction()

    private fun feedScrollValue(): Float =
        composeRule.onNode(verticalList).fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun scrollValue(tag: String): Float =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun waitForFeedLoaded() {
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("post_card_p1")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openDetailFromFeedBody(postId: String) {
        composeRule.onNodeWithTag("post_body_$postId", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("detail_list")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
    }

    private fun waitForViewer() {
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("image_viewer_root")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
    }

    private fun closeViewer() {
        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("image_viewer_root")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()
    }

    private fun clickFeedMedia(postId: String) {
        val nodes = composeRule.onAllNodes(
            hasClickAction() and hasAnyAncestor(hasTestTag("post_card_$postId")),
            useUnmergedTree = true,
        )
        val all = nodes.fetchSemanticsNodes()
        val index = all.indexOfFirst { node ->
            node.boundsInRoot.width > 180f && node.boundsInRoot.height > 80f
        }
        assertTrue("未找到 $postId 的图片点击区: " + all.map { it.boundsInRoot }, index >= 0)
        nodes[index].performClick()
    }

    @Test
    fun feedScrollPositionSurvivesImageViewerDismiss() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(repository = ManyImagePostsRepository(25))
            }
        }
        waitForFeedLoaded()
        composeRule.onNode(verticalList).performScrollToNode(hasTestTag("post_card_p14"))
        composeRule.waitForIdle()
        val before = feedScrollValue()
        assertTrue("首页应已滚动离开顶部（before=$before）", before > 0f)

        clickFeedMedia("p14")
        waitForViewer()
        closeViewer()

        val after = feedScrollValue()
        assertTrue("退出看图器后 Feed 阅读位置应保持（$before -> $after）", after >= before - 50f)
        composeRule.onNodeWithTag("post_card_p14").assertIsDisplayed()
    }

    @Test
    fun feedScrollPositionSurvivesDetailBack() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(repository = ManyImagePostsRepository(25))
            }
        }
        waitForFeedLoaded()
        composeRule.onNode(verticalList).performScrollToNode(hasTestTag("post_card_p14"))
        composeRule.waitForIdle()
        val before = feedScrollValue()
        assertTrue("首页应已滚动离开顶部（before=$before）", before > 0f)

        openDetailFromFeedBody("p14")
        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("detail_list")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()

        val after = feedScrollValue()
        assertTrue("进详情再返回后 Feed 阅读位置应保持（$before -> $after）", after >= before - 50f)
        composeRule.onNodeWithTag("post_card_p14").assertIsDisplayed()
    }

    @Test
    fun postDetailScrollPositionSurvivesImageViewerDismiss() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(repository = SingleLongImagePostRepository())
            }
        }
        waitForFeedLoaded()
        openDetailFromFeedBody("p1")
        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_post_media_grid"))
        composeRule.waitForIdle()
        val before = scrollValue("detail_list")
        assertTrue("详情页应已滚动到主帖图片（before=$before）", before > 0f)
        composeRule.onNodeWithTag("detail_post_media_grid").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_post_media_grid").performClick()
        waitForViewer()
        closeViewer()

        val after = scrollValue("detail_list")
        assertTrue("退出看图器后详情页主帖阅读位置应保持（$before -> $after）", after >= before - 50f)
        composeRule.onNodeWithTag("detail_post_media_grid").assertIsDisplayed()
    }

    @Test
    fun postDetailScrollSurvivesImageViewerWithTabSwipeEnabled() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(
                    repository = SingleLongImagePostRepository(),
                    preferences = RippoPreferences(
                        state = RippoPreferencesState(detailTabSwipeEnabled = true),
                    ),
                )
            }
        }
        waitForFeedLoaded()
        composeRule.onNodeWithTag("post_body_p1", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("detail_tab_list_COMMENTS"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("detail_tab_list_COMMENTS")
            .performScrollToNode(hasTestTag("detail_post_media_grid"))
        composeRule.waitForIdle()
        val before = scrollValue("detail_tab_list_COMMENTS")
        assertTrue("Tab 滑动模式下详情应已滚动到主帖图片（before=$before）", before > 0f)

        composeRule.onNodeWithTag("detail_post_media_grid").performClick()
        waitForViewer()
        closeViewer()

        val after = scrollValue("detail_tab_list_COMMENTS")
        assertTrue(
            "Tab 滑动模式退出看图器后详情阅读位置应保持（$before -> $after）",
            after >= before - 50f,
        )
        composeRule.onNodeWithTag("detail_post_media_grid").assertIsDisplayed()
    }

    @Test
    fun commentIconFocusDoesNotRetriggerAfterImageViewerDismiss() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(repository = SingleLongImagePostRepository())
            }
        }
        waitForFeedLoaded()
        // 6D：卡片评论图标直达评论区。
        composeRule.onNode(verticalList).performScrollToNode(hasTestTag("action_comment_p1"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_comment_p1").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("detail_list")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitUntil(5_000) { scrollValue("detail_list") > 0f }
        composeRule.waitForIdle()

        // 用户离开评论区滚回主帖图片，再打开/关闭看图器。
        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_post_media_grid"))
        composeRule.waitForIdle()
        val before = scrollValue("detail_list")
        assertTrue("详情应已滚动到主帖图片（before=$before）", before > 0f)

        composeRule.onNodeWithTag("detail_post_media_grid").performClick()
        waitForViewer()
        closeViewer()

        // 若返回时重复执行「直达评论区」，主帖图片会被滚出视口。
        composeRule.onNodeWithTag("detail_post_media_grid").assertIsDisplayed()
        val after = scrollValue("detail_list")
        assertTrue(
            "退出看图器后不应再次跳到评论区（$before -> $after）",
            after >= before - 50f,
        )
    }

    @Test
    fun newDetailForDifferentPostStartsAtTop() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(repository = TwoLongImagePostsRepository())
            }
        }
        waitForFeedLoaded()
        openDetailFromFeedBody("p1")
        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_post_media_grid"))
        composeRule.waitForIdle()
        val first = scrollValue("detail_list")
        assertTrue("第一篇详情应已滚动（first=$first）", first > 0f)

        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("detail_list")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNode(verticalList).performScrollToIndex(1)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("post_card_p2").assertIsDisplayed()
        openDetailFromFeedBody("p2")

        val second = scrollValue("detail_list")
        assertTrue("新帖详情应从顶部开始，不复用上一篇的滚动位置（second=$second）", second <= 50f)
        composeRule.onNodeWithTag("detail_post_text").assertIsDisplayed()
    }

    @Test
    fun reopenedDetailStartsAtTop() {
        composeRule.setContent {
            RippoTheme {
                RippoMainShell(repository = SingleLongImagePostRepository())
            }
        }
        waitForFeedLoaded()
        openDetailFromFeedBody("p1")
        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_post_media_grid"))
        composeRule.waitForIdle()
        assertTrue(scrollValue("detail_list") > 0f)

        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("detail_list")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()
        openDetailFromFeedBody("p1")

        val reopened = scrollValue("detail_list")
        assertTrue("重新打开详情应从顶部开始（reopened=$reopened）", reopened <= 50f)
        composeRule.onNodeWithTag("detail_post_text").assertIsDisplayed()
    }

    @Test
    fun commentImageScrollSurvivesViewerInSingleListMode() {
        val commentMedia = media("comment_img")
        val post = RippoPost(
            id = "comment_post",
            author = RippoUser(id = "author", screenName = "评论图博主"),
            text = "带评论图片的详情正文",
            createdAt = "2026-12-26T01:20:00Z",
            commentsCount = 30,
        )
        val comments = (1..30).map { index ->
            RippoComment(
                id = "c$index",
                author = RippoUser(id = "cu$index", screenName = "评论员$index"),
                text = "第 $index 条评论，用于撑开详情评论区。" + "\n".repeat(index % 3),
                createdAt = "2026-12-26T01:20:00Z",
                image = if (index == 20) commentMedia else null,
            )
        }
        val singleListState = LazyListState()
        val tabStates = DetailTab.entries.associateWith { LazyListState() }
        var viewing by mutableStateOf(false)
        composeRule.setContent {
            RippoTheme {
                if (viewing) {
                    ImageViewerScreen(
                        mediaList = listOf(commentMedia),
                        onDismiss = { viewing = false },
                    )
                } else {
                    PostDetailScreen(
                        state = PostDetailUiState(
                            post = post,
                            comments = comments,
                            commentSort = CommentSort.HOT,
                        ),
                        callbacks = PostDetailCallbacks(
                            onCommentMediaClick = { viewing = true },
                        ),
                        externalListState = singleListState,
                        externalTabListStates = tabStates,
                    )
                }
            }
        }
        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_comment_media_c20"))
        composeRule.waitForIdle()
        val before = scrollValue("detail_list")
        assertTrue("单列详情应已滚动到评论图（before=$before）", before > 0f)
        composeRule.onNodeWithTag("detail_comment_media_c20").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_comment_media_c20").performClick()
        waitForViewer()
        closeViewer()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("detail_list")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        val after = scrollValue("detail_list")
        assertTrue("退出看图器后评论图阅读位置应保持（$before -> $after）", after >= before - 50f)
        composeRule.onNodeWithTag("detail_comment_media_c20").assertIsDisplayed()
    }

    @Test
    fun commentImageScrollSurvivesViewerInTabSwipeMode() {
        val commentMedia = media("comment_img")
        val post = RippoPost(
            id = "comment_post",
            author = RippoUser(id = "author", screenName = "评论图博主"),
            text = "带评论图片的详情正文",
            createdAt = "2026-12-26T01:20:00Z",
            commentsCount = 30,
        )
        val comments = (1..30).map { index ->
            RippoComment(
                id = "c$index",
                author = RippoUser(id = "cu$index", screenName = "评论员$index"),
                text = "第 $index 条评论，用于撑开详情评论区。" + "\n".repeat(index % 3),
                createdAt = "2026-12-26T01:20:00Z",
                image = if (index == 20) commentMedia else null,
            )
        }
        val singleListState = LazyListState()
        val tabStates = DetailTab.entries.associateWith { LazyListState() }
        var viewing by mutableStateOf(false)
        composeRule.setContent {
            RippoTheme {
                if (viewing) {
                    ImageViewerScreen(
                        mediaList = listOf(commentMedia),
                        onDismiss = { viewing = false },
                    )
                } else {
                    PostDetailScreen(
                        state = PostDetailUiState(
                            post = post,
                            comments = comments,
                            commentSort = CommentSort.HOT,
                        ),
                        callbacks = PostDetailCallbacks(
                            onCommentMediaClick = { viewing = true },
                        ),
                        enableTabSwipe = true,
                        externalListState = singleListState,
                        externalTabListStates = tabStates,
                    )
                }
            }
        }
        composeRule.onNodeWithTag("detail_tab_list_COMMENTS")
            .performScrollToNode(hasTestTag("detail_comment_media_c20"))
        composeRule.waitForIdle()
        val before = scrollValue("detail_tab_list_COMMENTS")
        assertTrue("Tab 滑动评论页应已滚动到评论图（before=$before）", before > 0f)
        composeRule.onNodeWithTag("detail_comment_media_c20").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_comment_media_c20").performClick()
        waitForViewer()
        closeViewer()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("detail_tab_list_COMMENTS"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        val after = scrollValue("detail_tab_list_COMMENTS")
        assertTrue(
            "Tab 滑动模式退出看图器后评论图阅读位置应保持（$before -> $after）",
            after >= before - 50f,
        )
        composeRule.onNodeWithTag("detail_comment_media_c20").assertIsDisplayed()
    }

    private fun media(id: String): RippoMedia = RippoMedia(
        id = id,
        type = MediaType.IMAGE,
        thumbnailUrl = "https://example.invalid/$id.jpg",
        originalUrl = "https://example.invalid/$id.orig.jpg",
        width = 96,
        height = 96,
    )

    private class ManyImagePostsRepository(
        private val count: Int,
    ) : FeedRepository {
        override suspend fun getGroups(): List<UiFeedGroup> =
            listOf(UiFeedGroup(id = "all", title = "全部关注", isSystem = true))

        override suspend fun getTimeline(groupId: String, cursor: String?): List<UiPost> =
            (1..count).map { index ->
                UiPost(
                    id = "p$index",
                    author = UiUser(id = "u$index", screenName = "博主$index"),
                    text = "第 $index 条用于滚动复现的微博",
                    createdAt = "${index}分钟前",
                    source = "Android客户端",
                    media = listOf(
                        UiMedia(
                            id = "img$index",
                            type = UiMediaType.IMAGE,
                            thumbnailUrl = "https://example.invalid/$index.jpg",
                            originalUrl = "https://example.invalid/$index.orig.jpg",
                        )
                    ),
                )
            }
    }

    private class SingleLongImagePostRepository : FeedRepository {
        override suspend fun getGroups(): List<UiFeedGroup> =
            listOf(UiFeedGroup(id = "all", title = "全部关注", isSystem = true))

        override suspend fun getTimeline(groupId: String, cursor: String?): List<UiPost> =
            listOf(longImagePost("p1", 1))
    }

    private class TwoLongImagePostsRepository : FeedRepository {
        override suspend fun getGroups(): List<UiFeedGroup> =
            listOf(UiFeedGroup(id = "all", title = "全部关注", isSystem = true))

        override suspend fun getTimeline(groupId: String, cursor: String?): List<UiPost> =
            listOf(longImagePost("p1", 1), longImagePost("p2", 2))
    }
}

private fun longImagePost(id: String, index: Int): UiPost = UiPost(
    id = id,
    author = UiUser(id = "u$index", screenName = "长文博主$index"),
    text = (1..80).joinToString("\n\n") { "这是第 $it 段用于撑开详情页的正文内容。" },
    createdAt = "${index}分钟前",
    source = "Android客户端",
    media = listOf(
        UiMedia(
            id = "long_img_$id",
            type = UiMediaType.IMAGE,
            thumbnailUrl = "https://example.invalid/$id.jpg",
            originalUrl = "https://example.invalid/$id.orig.jpg",
        )
    ),
)
