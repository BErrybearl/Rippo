package dev.rippo.app

import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.rippo.app.core.theme.DurationViewerEnter
import dev.rippo.app.core.theme.DurationViewerExit
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.core.theme.isMotionEnabled
import dev.rippo.app.core.theme.motionDuration
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.detail.DetailTargetCommentVisibility
import dev.rippo.app.ui.detail.DetailTab
import dev.rippo.app.ui.detail.PostDetailCallbacks
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import dev.rippo.app.ui.detail.detailCommentTabLabel
import dev.rippo.app.ui.detail.detailTargetCommentNoticeMessage
import dev.rippo.app.ui.detail.detailTargetCommentVisibility
import dev.rippo.app.ui.detail.rippoPostStatusLink
import dev.rippo.app.ui.media.ImageViewerScreen
import dev.rippo.app.ui.media.VIEWER_ENTER_DURATION_MS
import dev.rippo.app.ui.media.VIEWER_EXIT_DURATION_MS
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * R2-4：动效统一 + 详情评论计数/定位 + 菜单单线图标。
 *
 * 覆盖：
 * - RippoMotion 看图入退场时长令牌响应应用倍率/系统缩放/关闭；
 * - ImageViewerScreen 真实时钟下退场时长随 motionSpeedScale 变化、0 倍率与系统关闭即时完成；
 * - 评论 Tab 计数口径（有总数用总数，无总数回退已加载数）；
 * - 目标评论实时可见性判定与克制提示文案（加载失败/未加载到/缺失）；
 * - 目标评论定位后实时消失：撤高亮并显示准确提示；
 * - PostCard ⋯/长按菜单与详情 ⋮ 菜单左侧单线图标存在且原点击行为不变。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MotionDetailMenuPolishTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        val context = RuntimeEnvironment.getApplication()
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }

    // ------------------------------------------------------------ ① 动效令牌

    @Test
    fun viewerMotionTokens_scaleWithAppSpeedAndSystemScale_andZeroDisables() {
        assertEquals(190, DurationViewerEnter)
        assertEquals(180, DurationViewerExit)
        // 常量兼容旧测试：默认 1.0× 时长与令牌一致。
        assertEquals(DurationViewerEnter, VIEWER_ENTER_DURATION_MS)
        assertEquals(DurationViewerExit, VIEWER_EXIT_DURATION_MS)

        assertEquals(143, motionDuration(DurationViewerEnter, 0.75f, 1f))
        assertEquals(257, motionDuration(DurationViewerEnter, 1.35f, 1f))
        assertEquals(135, motionDuration(DurationViewerExit, 0.75f, 1f))
        assertEquals(243, motionDuration(DurationViewerExit, 1.35f, 1f))
        assertEquals(90, motionDuration(DurationViewerExit, 1f, 0.5f))

        assertEquals(0, motionDuration(DurationViewerExit, 0f, 1f))
        assertEquals(0, motionDuration(DurationViewerExit, 1f, 0f))
        assertFalse(isMotionEnabled(0f, 1f))
        assertFalse(isMotionEnabled(1f, 0f))
        assertTrue(isMotionEnabled(0.75f, 1f))
        assertTrue(isMotionEnabled(1.35f, 1f))
    }

    @Test
    fun viewerExit_withFasterAppScale_finishesEarlierThanDefault() {
        var dismissCount = 0
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = listOf(viewerMedia()),
                    motionSpeedScale = 0.75f,
                    sourceBoundsProvider = { Rect(100f, 200f, 300f, 400f) },
                    onDismiss = { dismissCount++ },
                    imageContent = viewerContent,
                )
            }
        }
        val enterMs = motionDuration(DurationViewerEnter, 0.75f)
        composeRule.mainClock.advanceTimeBy(enterMs + 60L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.mainClock.advanceTimeBy(80L)
        composeRule.waitForIdle()
        assertEquals("0.75× 退场 135ms：80ms 时不应结束", 0, dismissCount)
        composeRule.mainClock.advanceTimeBy(80L)
        composeRule.waitForIdle()
        assertEquals("0.75× 退场应在 160ms 内完成", 1, dismissCount)
    }

    @Test
    fun viewerExit_withSlowerAppScale_waitsLongerThanDefault() {
        var dismissCount = 0
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = listOf(viewerMedia()),
                    motionSpeedScale = 1.35f,
                    sourceBoundsProvider = { Rect(100f, 200f, 300f, 400f) },
                    onDismiss = { dismissCount++ },
                    imageContent = viewerContent,
                )
            }
        }
        val enterMs = motionDuration(DurationViewerEnter, 1.35f)
        composeRule.mainClock.advanceTimeBy(enterMs + 60L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.mainClock.advanceTimeBy(180L)
        composeRule.waitForIdle()
        assertEquals("1.35× 退场 243ms：180ms 时不应结束", 0, dismissCount)
        composeRule.mainClock.advanceTimeBy(100L)
        composeRule.waitForIdle()
        assertEquals("1.35× 退场应在 280ms 内完成", 1, dismissCount)
    }

    @Test
    fun viewer_zeroSpeedScale_dismissesImmediatelyWithoutAnimation() {
        var dismissCount = 0
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = listOf(viewerMedia()),
                    motionSpeedScale = 0f,
                    sourceBoundsProvider = { Rect(100f, 200f, 300f, 400f) },
                    onDismiss = { dismissCount++ },
                    imageContent = viewerContent,
                )
            }
        }
        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, dismissCount)
    }

    @Test
    fun viewer_systemAnimatorScaleZero_dismissesImmediately() {
        val context = RuntimeEnvironment.getApplication()
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )
        var dismissCount = 0
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = listOf(viewerMedia()),
                    sourceBoundsProvider = { Rect(100f, 200f, 300f, 400f) },
                    onDismiss = { dismissCount++ },
                    imageContent = viewerContent,
                )
            }
        }
        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, dismissCount)
    }

    // ------------------------------------------------------------ ② 评论计数

    @Test
    fun commentTabLabel_prefersServerTotal_andFallsBackToLoadedCount() {
        assertEquals("评论 (26)", detailCommentTabLabel(totalCommentsCount = 26, loadedCommentsCount = 1))
        assertEquals("评论 (9)", detailCommentTabLabel(totalCommentsCount = 9, loadedCommentsCount = 12))
        assertEquals("评论 (5)", detailCommentTabLabel(totalCommentsCount = 0, loadedCommentsCount = 5))
        assertEquals("评论 (0)", detailCommentTabLabel(totalCommentsCount = 0, loadedCommentsCount = 0))
        assertEquals("评论 (0)", detailCommentTabLabel(totalCommentsCount = -1, loadedCommentsCount = 0))
    }

    @Test
    fun detailTab_usesLoadedCountWhenServerTotalIsZero() {
        val post = shortPost(commentsCount = 0)
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = post,
                        comments = listOf(comment("c1"), comment("c2")),
                    )
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_tab_COMMENTS").assertTextContains("评论 (2)")
    }

    @Test
    fun detailTab_keepsServerTotalWhenAvailable() {
        val post = shortPost(commentsCount = 26)
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = post,
                        comments = listOf(comment("c1")),
                    )
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_tab_COMMENTS").assertTextContains("评论 (26)")
    }

    // ------------------------------------------------------------ ③ 目标评论可见性

    @Test
    fun targetCommentVisibility_distinguishesVisibleLoadingFailedNotLoadedAndMissing() {
        val comments = listOf(
            comment("c1"),
            comment("c2", subComments = listOf(comment("c2_1"))),
        )
        assertEquals(
            DetailTargetCommentVisibility.NONE,
            detailTargetCommentVisibility(comments, null, 2, null),
        )
        assertEquals(
            DetailTargetCommentVisibility.NONE,
            detailTargetCommentVisibility(comments, "  ", 2, null),
        )
        assertEquals(
            DetailTargetCommentVisibility.VISIBLE,
            detailTargetCommentVisibility(comments, "c2_1", 2, null),
        )
        assertEquals(
            DetailTargetCommentVisibility.LOAD_FAILED,
            detailTargetCommentVisibility(comments, "c2", 2, OnlineFailureKind.OFFLINE),
        )
        // 已加载 3 条（c1 + c2 + 楼中楼 c2_1），服务端总数 30 → 尚未加载到底。
        assertEquals(
            DetailTargetCommentVisibility.NOT_LOADED,
            detailTargetCommentVisibility(comments, "missing", 30, null),
        )
        // 占位入口：评论还没拉取（空列表 + 总数 0 + 无失败）→ 静默等待，不得误报缺失。
        assertEquals(
            DetailTargetCommentVisibility.PENDING,
            detailTargetCommentVisibility(emptyList(), "missing", 0, null),
        )
        assertEquals(
            DetailTargetCommentVisibility.NOT_LOADED,
            detailTargetCommentVisibility(emptyList(), "missing", 5, null),
        )
        // 已加载覆盖总数仍找不到 → 缺失（可能过滤/删除/不可见）。
        assertEquals(
            DetailTargetCommentVisibility.MISSING,
            detailTargetCommentVisibility(comments, "missing", 3, null),
        )
    }

    @Test
    fun targetCommentNoticeMessages_areAccurateAndNeverAssertBlockedAsFact() {
        assertNull(detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.NONE))
        assertNull(detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.VISIBLE))
        assertNull(detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.PENDING))

        val failed = detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.LOAD_FAILED)!!
        val notLoaded = detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.NOT_LOADED)!!
        val missing = detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.MISSING)!!

        assertEquals(3, setOf(failed, notLoaded, missing).size)
        assertTrue(failed.contains("加载失败"))
        assertTrue(notLoaded.contains("尚未加载"))
        assertFalse(notLoaded.contains("屏蔽"))
        assertTrue(missing.contains("可能"))
        assertTrue(missing.contains("过滤"))
        assertTrue(missing.contains("删除"))
        assertFalse("不得把猜测写成已命中屏蔽规则", missing.contains("已被屏蔽规则隐藏"))
    }

    @Test
    fun targetComment_missingWithMoreServerComments_showsNotLoadedNotice() {
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = shortPost(commentsCount = 30),
                        comments = listOf(comment("c1"), comment("c2")),
                        targetCommentId = "c-missing",
                    )
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_target_comment_notice").assertIsDisplayed()
        composeRule.onNodeWithText(
            detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.NOT_LOADED)!!
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_comment_highlight_c1", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun targetComment_loadFailure_showsFailedNotice() {
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = shortPost(commentsCount = 5),
                        comments = listOf(comment("c1")),
                        targetCommentId = "c2",
                        loadFailure = OnlineFailureKind.OFFLINE,
                    )
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_target_comment_notice").assertIsDisplayed()
        composeRule.onNodeWithText(
            detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.LOAD_FAILED)!!
        ).assertIsDisplayed()
    }

    @Test
    fun targetComment_placeholderBeforeCommentsLoad_staysPendingWithoutFalseNotice() {
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(
                        post = shortPost(commentsCount = 0),
                        comments = emptyList(),
                        targetCommentId = "c-target",
                    )
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(
            DetailTargetCommentVisibility.PENDING,
            detailTargetCommentVisibility(
                comments = emptyList(),
                targetId = "c-target",
                totalCommentsCount = 0,
                loadFailure = null,
            ),
        )
        assertNull(detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.PENDING))
        composeRule.onNodeWithTag("detail_target_comment_notice").assertDoesNotExist()
        composeRule.onNodeWithText("已被过滤规则隐藏", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("已删除", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("暂不可见", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("尚未加载到", substring = true).assertDoesNotExist()
    }

    @Test
    fun targetComment_noticeRecalculatesWhenCommentsCountChangesWithSameList() {
        val loaded = listOf(comment("c1"))
        var state by mutableStateOf(
            PostDetailUiState(
                post = shortPost(commentsCount = 0),
                comments = loaded,
                targetCommentId = "c-target",
            )
        )
        composeRule.setContent {
            RippoTheme { PostDetailScreen(state = state) }
        }
        composeRule.waitForIdle()
        val notLoaded = detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.NOT_LOADED)!!
        val missing = detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.MISSING)!!

        // 总数 0 + 已加载 1 条但目标缺失 → 尚未加载到（不得判缺失）。
        composeRule.onNodeWithText(notLoaded).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_target_comment_notice").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_comment_c1").assertIsDisplayed()

        // 同一 comments 列表，总数 0 → 1（覆盖已加载数仍无目标）→ 缺失提示。
        state = state.copy(post = state.post.copy(commentsCount = 1))
        composeRule.waitForIdle()
        composeRule.onNodeWithText(missing).assertIsDisplayed()
        composeRule.onNodeWithText(notLoaded).assertDoesNotExist()

        // 总数 1 → 30（目标可能在后续分页）→ 回到尚未加载到。
        state = state.copy(post = state.post.copy(commentsCount = 30))
        composeRule.waitForIdle()
        composeRule.onNodeWithText(notLoaded).assertIsDisplayed()
        composeRule.onNodeWithText(missing).assertDoesNotExist()
        composeRule.onNodeWithTag("detail_comment_c1").assertIsDisplayed()
    }

    @Test
    fun targetComment_removedInRealtime_clearsHighlightAndShowsAccurateNotice() {
        var state by mutableStateOf(
            PostDetailUiState(
                post = shortPost(commentsCount = 3),
                comments = listOf(comment("c1"), comment("c2"), comment("c3")),
                targetCommentId = "c2",
            )
        )
        composeRule.setContent {
            RippoTheme { PostDetailScreen(state = state) }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_comment_highlight_c2", useUnmergedTree = true)
            .assertExists()

        // 实时刷新后目标评论消失，但服务端总数/已加载数量仍覆盖 → 缺失提示且高亮撤除。
        state = state.copy(
            comments = listOf(comment("c1"), comment("c3"), comment("c4")),
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_comment_highlight_c2", useUnmergedTree = true)
            .assertDoesNotExist()
        composeRule.onNodeWithTag("detail_target_comment_notice").assertIsDisplayed()
        composeRule.onNodeWithText(
            detailTargetCommentNoticeMessage(DetailTargetCommentVisibility.MISSING)!!
        ).assertIsDisplayed()
    }

    // ------------------------------------------------------------ ④ 菜单图标

    @Test
    fun postCardOverflowMenu_showsSingleLineLeadingIcons_andKeepsActions() {
        var copied = 0
        var readLater = 0
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = cardPost("p-menu"),
                    onCopyClick = { copied++ },
                    onToggleReadLater = { readLater++ },
                    onQuickBlockClick = {},
                )
            }
        }
        composeRule.onNodeWithTag("action_more_p-menu").performClick()
        listOf(
            "post_menu_icon_block_p-menu",
            "post_menu_icon_copy_p-menu",
            "post_menu_icon_copy_link_p-menu",
            "post_menu_icon_copy_id_p-menu",
            "post_menu_icon_meta_p-menu",
            "post_menu_icon_read_later_p-menu",
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag, useUnmergedTree = true).assertExists()
        }
        composeRule.onNodeWithTag("post_menu_copy_p-menu").performClick()
        assertEquals(1, copied)

        composeRule.onNodeWithTag("action_more_p-menu").performClick()
        composeRule.onNodeWithTag("post_menu_read_later_p-menu").performClick()
        assertEquals(1, readLater)
    }

    @Test
    fun postCardLongPressMenu_showsSameLeadingIcons() {
        val post = cardPost("p-long-menu")
        composeRule.setContent {
            RippoTheme { PostCard(post = post) }
        }
        composeRule.onNodeWithTag("post_card_p-long-menu").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("post_menu_icon_copy_p-long-menu", useUnmergedTree = true)
            .assertExists()
        composeRule.onNodeWithTag("post_menu_icon_copy_link_p-long-menu", useUnmergedTree = true)
            .assertExists()
        composeRule.onNodeWithTag("post_menu_icon_meta_p-long-menu", useUnmergedTree = true)
            .assertExists()
    }

    @Test
    fun detailOverflowMenu_showsSingleLineLeadingIcons_andKeepsCopyAction() {
        val post = shortPost(id = "p-detail-menu")
        val copiedTexts = mutableListOf<String>()
        var quickReposts = 0
        var readLater = 0
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = post),
                    callbacks = PostDetailCallbacks(
                        onCopyText = { copiedTexts += it },
                        onQuickRepost = { quickReposts++ },
                        onToggleReadLater = { readLater++ },
                    ),
                    quickRepostEnabled = true,
                )
            }
        }
        composeRule.onNodeWithTag("detail_more_menu").performClick()
        listOf(
            "detail_menu_icon_quick_repost",
            "detail_menu_icon_copy_link",
            "detail_menu_icon_copy_id",
            "detail_menu_icon_meta",
            "detail_menu_icon_read_later",
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag, useUnmergedTree = true).assertExists()
        }
        composeRule.onNodeWithTag("detail_menu_copy_link").performClick()
        assertEquals(listOf(rippoPostStatusLink(post)), copiedTexts)

        composeRule.onNodeWithTag("detail_more_menu").performClick()
        composeRule.onNodeWithTag("detail_menu_quick_repost").performClick()
        assertEquals(1, quickReposts)

        composeRule.onNodeWithTag("detail_more_menu").performClick()
        composeRule.onNodeWithTag("detail_menu_read_later").performClick()
        assertEquals(1, readLater)
    }

    // ------------------------------------------------------------ helpers

    private val viewerContent: @androidx.compose.runtime.Composable (
        RippoMedia,
        Boolean,
        Modifier,
        androidx.compose.ui.layout.ContentScale,
        Alignment,
    ) -> Unit = { media, _, modifier, _, _ ->
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text = media.id)
        }
    }

    private fun viewerMedia(): RippoMedia = RippoMedia(
        id = "motion-img-1",
        type = MediaType.IMAGE,
        thumbnailUrl = "https://example.invalid/thumb.jpg",
        originalUrl = "https://example.invalid/orig.jpg",
        width = 1080,
        height = 1080,
    )

    private fun comment(id: String, subComments: List<RippoComment> = emptyList()): RippoComment =
        RippoComment(
            id = id,
            author = RippoUser(id = "u_$id", screenName = "评论员$id"),
            text = "评论 $id",
            createdAt = "2026-12-26T01:20:00Z",
            subComments = subComments,
        )

    private fun shortPost(
        id: String = "p-detail",
        commentsCount: Int = 3,
    ): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u1", screenName = "详情作者"),
        text = "短微博正文",
        createdAt = "2026-12-26T01:26:00Z",
        commentsCount = commentsCount,
        repostsCount = 1,
        likesCount = 2,
    )

    private fun cardPost(id: String): RippoPost = RippoPost(
        id = id,
        author = RippoUser(id = "u1", screenName = "卡片博主"),
        text = "卡片正文",
        createdAt = "5分钟前",
        commentsCount = 1,
        repostsCount = 2,
        likesCount = 3,
    )
}
