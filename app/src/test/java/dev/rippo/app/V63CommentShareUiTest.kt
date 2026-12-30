package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoAmoledThemeTokens
import dev.rippo.app.core.theme.RippoDarkThemeTokens
import dev.rippo.app.core.theme.RippoLightThemeTokens
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.detail.DetailTab
import dev.rippo.app.ui.detail.PostDetailCallbacks
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import dev.rippo.app.ui.detail.detailRootCommentHighlightColor
import dev.rippo.app.ui.detail.detailSubCommentHighlightColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.3 Item #7：评论区 Share 风格重塑（干净重写，V4 中性 token，零 M3 紫色）。
 *
 * 覆盖：
 * - Tab 栏顺序/文案 `转发 (N)` | `评论 (N)` | `赞 (N)` 与独立排序副栏（仅评论 Tab 展示，支持切换）
 * - 评论楼层双行头部：昵称 -> 时间/IP 属地 -> 正文，粉丝牌紧随昵称
 * - 点赞按钮 `[count] ♡` 且 `likesCount <= 0` 时隐藏数字与「赞」字（含楼中楼子页）
 * - 楼中楼「共 N 条回复」位于子评论灰底容器内部，点击进入子页
 * - 平静底栏：空闲态展示「说点什么吧……」+ 快捷赞/转发，输入或聚焦展开「同时转发」+ 发送
 * - Light / Dark / AMOLED token 合规与无 M3 紫色泄露
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class V63CommentShareUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePost(
        isEdited: Boolean = false,
        isLiked: Boolean = false,
    ) = RippoPost(
        id = "p_v63",
        author = RippoUser(id = "author_1", screenName = "原博作者"),
        text = "Share 风格详情页测试正文",
        createdAt = "2026-12-28T08:00:00Z",
        source = "Android",
        repostsCount = 4,
        commentsCount = 26,
        likesCount = 294,
        isEdited = isEdited,
        editCount = if (isEdited) 1 else 0,
        isLiked = isLiked,
    )

    private fun sampleComments() = listOf(
        RippoComment(
            id = "c_liked",
            author = RippoUser(id = "u1", screenName = "口罩的意外副作用受益者"),
            text = "女孩子们抱团取暖",
            createdAt = "23分钟前",
            regionName = "广东",
            fanBadgeText = "钻粉2",
            likesCount = 23,
            isLiked = false,
            subComments = listOf(
                RippoComment(
                    id = "s_zero",
                    author = RippoUser(id = "u_s1", screenName = "子评零赞"),
                    text = "赞同楼上",
                    createdAt = "10分钟前",
                    regionName = "上海",
                    likesCount = 0,
                ),
                RippoComment(
                    id = "s_pos",
                    author = RippoUser(id = "u_s2", screenName = "子评有赞"),
                    text = "确实如此",
                    createdAt = "5分钟前",
                    regionName = "北京",
                    likesCount = 6,
                ),
            ),
        ),
        RippoComment(
            id = "c_zero",
            author = RippoUser(id = "u2", screenName = "乌飞兔走只负尾生约"),
            text = "你看你看！！",
            createdAt = "17分钟前",
            regionName = "陕西",
            likesCount = 0,
            isLiked = false,
            image = RippoMedia(
                id = "cm1",
                type = MediaType.IMAGE,
                thumbnailUrl = "https://example.com/c.jpg",
                originalUrl = "https://example.com/c_orig.jpg",
            ),
        ),
    )

    @Test
    fun tabsUseShareOrderAndCounts_sortStripSitsBelowTabsAndOnlyOnCommentsTab() {
        var state by mutableStateOf(
            PostDetailUiState(
                post = samplePost(),
                comments = sampleComments(),
                selectedTab = DetailTab.COMMENTS,
                commentSort = CommentSort.HOT,
            )
        )
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                PostDetailScreen(
                    state = state,
                    callbacks = PostDetailCallbacks(
                        onSelectTab = { state = state.copy(selectedTab = it) },
                        onChangeCommentSort = { state = state.copy(commentSort = it) },
                    ),
                )
            }
        }
        composeRule.waitForIdle()

        // 文案与顺序：转发 (4) | 评论 (26) | 赞 (294)
        val repostsNode = composeRule.onNodeWithTag("detail_tab_REPOSTS")
        val commentsNode = composeRule.onNodeWithTag("detail_tab_COMMENTS")
        val likesNode = composeRule.onNodeWithTag("detail_tab_LIKES")
        repostsNode.assertTextContains("转发 (4)").assertHeightIsEqualTo(40.dp)
        commentsNode.assertTextContains("评论 (26)").assertHeightIsEqualTo(40.dp)
        likesNode.assertTextContains("赞 (294)").assertHeightIsEqualTo(40.dp)

        val repostsBounds = repostsNode.fetchSemanticsNode().boundsInRoot
        val commentsBounds = commentsNode.fetchSemanticsNode().boundsInRoot
        val likesBounds = likesNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "转发 tab 应在评论 tab 左侧：reposts=$repostsBounds comments=$commentsBounds",
            repostsBounds.left < commentsBounds.left,
        )
        assertTrue(
            "评论 tab 应在赞 tab 左侧：comments=$commentsBounds likes=$likesBounds",
            commentsBounds.left < likesBounds.left,
        )

        // 排序副栏独立置于 Tab 下方且高度为 36dp
        val stripNode = composeRule.onNodeWithTag("detail_comment_sort_strip")
        stripNode.assertIsDisplayed().assertHeightIsEqualTo(36.dp)
        val stripBounds = stripNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "排序副栏应位于 Tab 下方：strip=$stripBounds tab=$commentsBounds",
            stripBounds.top >= commentsBounds.bottom - 1f,
        )

        // 切换排序模式
        composeRule.onNodeWithTag("detail_comment_sort_toggle").assertTextContains("按热度")
        composeRule.onNodeWithTag("detail_comment_sort_toggle").performClick()
        assertEquals(CommentSort.TIME, state.commentSort)
        composeRule.onNodeWithTag("detail_comment_sort_toggle").assertTextContains("按时间")

        // 切到转发 / 赞 tab 时隐藏排序副栏
        repostsNode.performClick()
        composeRule.onNodeWithTag("detail_comment_sort_strip").assertDoesNotExist()
        likesNode.performClick()
        composeRule.onNodeWithTag("detail_comment_sort_strip").assertDoesNotExist()
    }

    @Test
    fun commentHeaderPlacesTimestampAndIpDirectlyUnderNicknameBeforeBody() {
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = samplePost(),
                        comments = sampleComments(),
                    ),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_comment_c_liked"))
        val authorBounds = composeRule.onNodeWithTag("detail_comment_author_c_liked", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val metaBounds = composeRule.onNodeWithTag("detail_comment_meta_c_liked", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val bodyBounds = composeRule.onNodeWithTag("detail_comment_text_c_liked", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            "时间/属地应位于昵称下方：author=$authorBounds meta=$metaBounds",
            metaBounds.top >= authorBounds.bottom - 1f,
        )
        assertTrue(
            "时间/属地应位于正文上方：meta=$metaBounds body=$bodyBounds",
            bodyBounds.top >= metaBounds.bottom - 1f,
        )
        composeRule.onNodeWithTag("detail_comment_meta_c_liked", useUnmergedTree = true)
            .assertTextContains("23分钟前 来自 广东")
        composeRule.onNodeWithTag("detail_comment_fan_badge_c_liked", useUnmergedTree = true)
            .assertTextContains("钻粉2")
    }

    @Test
    fun likeButtonSuppressesZeroCountAndShowsPositiveCountOnLeftInListAndThreadDialog() {
        val toggled = mutableListOf<String>()
        var longPressGuard by mutableStateOf(false)
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = samplePost(),
                        comments = sampleComments(),
                    ),
                    likeByLongPress = longPressGuard,
                    callbacks = PostDetailCallbacks(
                        onToggleCommentLike = { toggled += it.id },
                    ),
                )
            }
        }
        composeRule.waitForIdle()

        // 正数点赞：显示 23
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_comment_like_c_liked"))
        val likedBtn = composeRule.onNodeWithTag("detail_comment_like_c_liked")
        likedBtn.assertTextContains("23")

        // 零赞：隐藏 "0" 与 "赞"
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_comment_like_c_zero"))
        val zeroBtnNode = composeRule.onNodeWithTag("detail_comment_like_c_zero", useUnmergedTree = true)
            .fetchSemanticsNode()
        val zeroTexts = zeroBtnNode.config.getOrNull(SemanticsProperties.Text)
            .orEmpty().map { it.text }
        assertTrue("零赞评论不应显示 0 或 赞：$zeroTexts", zeroTexts.isEmpty())

        // 打开楼中楼子页：验证子评零赞抑制 & 正数显示
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_subcomments_entry_c_liked"))
        composeRule.onNodeWithTag("detail_subcomments_entry_c_liked", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_subcomments_thread").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_subcomment_like_s_pos").assertTextContains("6")
        val subZeroTexts = composeRule.onNodeWithTag("detail_subcomment_like_s_zero", useUnmergedTree = true)
            .fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Text)
            .orEmpty().map { it.text }
        assertTrue("楼中楼零赞不应显示 0 或 赞：$subZeroTexts", subZeroTexts.isEmpty())
        composeRule.onNodeWithTag("detail_subcomment_like_s_pos").performClick()
        assertEquals(listOf("s_pos"), toggled)
        composeRule.onNodeWithTag("detail_subcomments_back").performClick()
        composeRule.waitForIdle()

        // 验证长按防误触仍生效
        longPressGuard = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_comment_like_c_liked"))
        composeRule.onNodeWithTag("detail_comment_like_c_liked").performClick()
        assertEquals(listOf("s_pos"), toggled)
        composeRule.onNodeWithTag("detail_comment_like_c_liked").performTouchInput { longClick() }
        assertEquals(listOf("s_pos", "c_liked"), toggled)
    }

    @Test
    fun subCommentReplyEntrySitsInsideSubCommentContainer() {
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = samplePost(),
                        comments = sampleComments(),
                    ),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_subcomments_c_liked"))
        val containerBounds = composeRule.onNodeWithTag("detail_subcomments_c_liked")
            .fetchSemanticsNode().boundsInRoot
        val entryBounds = composeRule.onNodeWithTag("detail_subcomments_entry_c_liked", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        composeRule.onNodeWithText("子评零赞: 赞同楼上").assertIsDisplayed()
        composeRule.onNodeWithText("共 2 条回复").assertIsDisplayed()
        assertTrue(
            "「共 N 条回复」应位于子评论容器内部：entry=$entryBounds container=$containerBounds",
            entryBounds.top >= containerBounds.top - 1f &&
                entryBounds.bottom <= containerBounds.bottom + 1f &&
                entryBounds.left >= containerBounds.left - 1f &&
                entryBounds.right <= containerBounds.right + 1f,
        )
    }

    @Test
    fun bottomBarShowsCalmIdleActionsAndExpandsToComposeWithoutExtraTap() {
        var postLikes = 0
        val submissions = mutableListOf<Pair<String, Boolean>>()
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = samplePost(),
                        comments = sampleComments(),
                    ),
                    callbacks = PostDetailCallbacks(
                        onToggleLike = { postLikes += 1 },
                        onSubmitComment = { text, alsoRepost ->
                            submissions += text to alsoRepost
                            true
                        },
                    ),
                )
            }
        }
        composeRule.waitForIdle()

        // 空闲态：52dp、「说点什么吧……」占位、快捷赞 + 转发可见，隐藏「同时转发」和发送
        composeRule.onNodeWithTag("detail_quick_comment_bar").assertHeightIsEqualTo(52.dp)
        composeRule.onNodeWithText("说点什么吧……", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_quick_like_button").assertIsDisplayed().performClick()
        assertEquals(1, postLikes)
        composeRule.onNodeWithTag("detail_quick_repost_button").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_also_repost_toggle").assertDoesNotExist()
        composeRule.onNodeWithTag("detail_quick_comment_send").assertDoesNotExist()

        // 直接输入文字即可展开「同时转发」和发送并提交
        composeRule.onNodeWithTag("detail_quick_comment_input").performTextInput("写一条 Share 风评论")
        composeRule.onNodeWithTag("detail_also_repost_toggle").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("detail_quick_comment_send").assertIsDisplayed().performClick()
        assertEquals(listOf("写一条 Share 风评论" to true), submissions)
        composeRule.onNodeWithText("写一条 Share 风评论").assertDoesNotExist()
    }

    @Test
    fun bottomBarQuickRepostIconFocusesInputAndArmsAlsoRepost() {
        val submissions = mutableListOf<Pair<String, Boolean>>()
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = samplePost(),
                        comments = sampleComments(),
                    ),
                    callbacks = PostDetailCallbacks(
                        onSubmitComment = { text, alsoRepost ->
                            submissions += text to alsoRepost
                            true
                        },
                    ),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_quick_repost_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_quick_comment_input").assertIsFocused()
        composeRule.onNodeWithTag("detail_also_repost_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_quick_comment_input").performTextInput("转发一下")
        composeRule.onNodeWithTag("detail_quick_comment_send").performClick()
        assertEquals(listOf("转发一下" to true), submissions)
    }

    @Test
    fun editHistoryChipRemainsClickable() {
        var opened = 0
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = samplePost(isEdited = true),
                        comments = sampleComments(),
                    ),
                    onOpenEditHistory = { opened += 1 },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_edit_info").assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun v4TokensLightDarkAmoled_haveNoMaterialPurpleAndKeepDistinctHighlight() {
        val m3Purple = setOf(
            Color(0xFF6750A4),
            Color(0xFF6650A4),
            Color(0xFFD0BCFF),
            Color(0xFF625B71),
            Color(0xFFCCC2DC),
            Color(0xFF7D5260),
            Color(0xFFEFB8C8),
        )
        listOf(RippoLightThemeTokens, RippoDarkThemeTokens, RippoAmoledThemeTokens).forEach { tokens ->
            val palette = listOf(
                tokens.canvas,
                tokens.cardSurface,
                tokens.repostBlockBg,
                tokens.surfaceHigh,
                tokens.chrome,
                tokens.hairline,
                tokens.outline,
                tokens.textPrimary,
                tokens.textSecondary,
                tokens.textTertiary,
                tokens.accent,
                tokens.accentSoft,
            )
            palette.forEach { color ->
                assertFalse("Theme ${tokens.resolvedTheme} 不应包含 M3 紫色 $color", color in m3Purple)
            }
            assertNotEquals(tokens.cardSurface, detailRootCommentHighlightColor(tokens))
            assertNotEquals(tokens.repostBlockBg, detailSubCommentHighlightColor(tokens))
        }

        // 在 AMOLED 模式下渲染无崩溃，评论区核心节点均可见
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = samplePost(),
                        comments = sampleComments(),
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_comment_sort_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasText("口罩的意外副作用受益者"))
        composeRule.onNodeWithText("口罩的意外副作用受益者").assertIsDisplayed()
    }
}
