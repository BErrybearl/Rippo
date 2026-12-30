package dev.rippo.app.ui.detail

import android.view.View
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.core.designsystem.WeiboTimeFormatter
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.math.abs

/**
 * W2-3 专属单测：Tab 切换切数据源（真实状态回调）、空态、错误态人话文案与登录/重试回调、
 * 主微博媒体点击回调 index 透传，以及 metaLine/原博统计行的纯函数口径。
 * 既有 PostDetailScreenTest 不动；本文件只新增覆盖。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class PostDetailScreenW2Test {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleAuthor() = RippoUser(
        id = "u1",
        screenName = "详情作者",
        avatarUrl = "https://example.com/avatar/u1.jpg",
        verified = true
    )

    private fun samplePost(): RippoPost = RippoPost(
        id = "p1",
        author = sampleAuthor(),
        text = "这是 W2 详情正文 #话题#",
        createdAt = "2026-12-26T01:26:00Z",
        source = "iPhone",
        regionName = "上海",
        isEdited = true,
        isTop = true,
        commentsCount = 2,
        repostsCount = 1,
        likesCount = 3
    )

    private fun longPost(id: String = "p1"): RippoPost = samplePost().copy(
        id = id,
        text = "这是一段需要展开的短摘要",
        isLongText = true
    )

    private fun sampleMedia(): List<RippoMedia> = listOf(
        RippoMedia(
            id = "m1",
            type = MediaType.IMAGE,
            thumbnailUrl = "https://example.com/a.jpg",
            originalUrl = "https://example.com/a-orig.jpg",
            width = 800,
            height = 600
        ),
        RippoMedia(
            id = "m2",
            type = MediaType.VIDEO,
            thumbnailUrl = "https://example.com/b.jpg",
            originalUrl = "https://example.com/b.mp4",
            durationSec = 36
        )
    )

    private fun baseState(): PostDetailUiState = PostDetailUiState(
        post = samplePost().copy(media = sampleMedia()),
        comments = listOf(
            RippoComment(
                id = "c1",
                author = RippoUser(id = "u2", screenName = "评论员"),
                text = "评论内容一",
                createdAt = "2026-12-26T01:20:00Z"
            )
        ),
        reposts = listOf(
            DetailRepostItem(
                id = "r1",
                user = RippoUser(id = "u3", screenName = "转发员"),
                text = "转发内容一",
                createdAt = "2026-12-26T01:22:00Z"
            )
        ),
        likes = listOf(RippoUser(id = "u4", screenName = "点赞员"))
    )

    @Test
    fun tab_switch_reposts_and_likes_show_real_source_rows() {
        var state by mutableStateOf(baseState())
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = state,
                    callbacks = PostDetailCallbacks(
                        onSelectTab = { state = state.copy(selectedTab = it) }
                    )
                )
            }
        }

        composeRule.onNodeWithTag("detail_post_text").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_tab_REPOSTS").performClick()
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasText("转发内容一"))
        composeRule.onNodeWithText("转发内容一").assertIsDisplayed()
        composeRule.onNodeWithText("转发员").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_tab_LIKES").performClick()
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasText("点赞员"))
        composeRule.onNodeWithText("点赞员").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_tab_COMMENTS").performClick()
        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasText("评论内容一"))
        composeRule.onNodeWithText("评论内容一").assertIsDisplayed()
    }

    @Test
    fun empty_state_shows_unified_copy_instead_of_blank_area() {
        var state by mutableStateOf(
            baseState().copy(
                comments = emptyList(),
                reposts = emptyList(),
                likes = emptyList()
            )
        )
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = state,
                    callbacks = PostDetailCallbacks(
                        onSelectTab = { state = state.copy(selectedTab = it) }
                    )
                )
            }
        }

        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_empty_comments"))
        composeRule.onNodeWithTag("detail_empty_comments").assertIsDisplayed()
        composeRule.onNodeWithText("暂无评论").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_tab_REPOSTS").performClick()
        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_empty_reposts"))
        composeRule.onNodeWithTag("detail_empty_reposts").assertIsDisplayed()
        composeRule.onNodeWithText("暂无转发").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_tab_LIKES").performClick()
        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_empty_likes"))
        composeRule.onNodeWithTag("detail_empty_likes").assertIsDisplayed()
        composeRule.onNodeWithText("暂无点赞").assertIsDisplayed()
    }

    @Test
    fun load_failure_session_expired_shows_human_copy_retry_and_login_only() {
        var retried = false
        var loginClicked = false
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(loadFailure = OnlineFailureKind.NEED_LOGIN),
                    callbacks = PostDetailCallbacks(
                        onRetryLoad = { retried = true },
                        onLoginClick = { loginClicked = true }
                    )
                )
            }
        }

        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_error_state"))
        composeRule.onNodeWithTag("detail_error_state").assertIsDisplayed()
        composeRule.onNodeWithText("登录状态已失效").assertIsDisplayed()
        composeRule.onNodeWithText(OnlineFailureKind.NEED_LOGIN.userMessage).assertIsDisplayed()
        // 评论正文被错误卡替换，不透出原始评论行。
        composeRule.onNodeWithText("评论内容一").assertDoesNotExist()

        composeRule.onNodeWithText("去登录").performClick()
        assertTrue(loginClicked)
        composeRule.onNodeWithText("重试").performClick()
        assertTrue(retried)
    }

    @Test
    fun load_failure_network_shows_retry_without_login_button() {
        var retried = false
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(loadFailure = OnlineFailureKind.OFFLINE),
                    callbacks = PostDetailCallbacks(onRetryLoad = { retried = true })
                )
            }
        }

        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_error_state"))
        composeRule.onNodeWithTag("detail_error_state").assertIsDisplayed()
        composeRule.onNodeWithText(OnlineFailureKind.OFFLINE.userMessage).assertIsDisplayed()
        composeRule.onNodeWithText("去登录").assertDoesNotExist()

        composeRule.onNodeWithText("重试").performClick()
        assertTrue(retried)
    }

    @Test
    fun post_media_click_passes_list_and_index_to_callback() {
        val media = sampleMedia().take(1)
        var clicked: Pair<List<RippoMedia>, Int>? = null
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(post = samplePost().copy(media = media)),
                    callbacks = PostDetailCallbacks(
                        onPostMediaClick = { list, index -> clicked = list to index }
                    )
                )
            }
        }

        // 单图时网格根节点的中心就在图片点击区，performClick 会命中 RippoMediaGrid 的 onMediaClick。
        composeRule.onNodeWithTag("detail_post_media_grid").assertExists()
        composeRule.onNodeWithTag("detail_post_media_grid").performClick()
        val got = clicked
        assertTrue("expected media click callback, got null", got != null)
        assertEquals(media.map { it.id }, got!!.first.map { it.id })
        assertTrue(got.second in media.indices)
    }

    @Test
    fun meta_line_is_exact_timestamp_and_source_only() {
        val post = samplePost()
        val line = rippoDetailMetaLine(post)
        // W5A-2：详情页头栏改为精确日期时间 + 来源尾巴，不再挤入属地/置顶/已编辑。
        assertEquals("${WeiboTimeFormatter.formatFullTimestamp(post.createdAt)}  来自 iPhone", line)
        assertTrue(line.contains("2026-12-26"))
        assertFalse(line.contains("IP 属地"))
        assertFalse(line.contains("置顶"))
        assertFalse(line.contains("已编辑"))

        val withoutSource = rippoDetailMetaLine(post, showSourceTail = false)
        assertEquals(WeiboTimeFormatter.formatFullTimestamp(post.createdAt), withoutSource)
        assertFalse(withoutSource.contains("来自"))
    }

    @Test
    fun meta_line_doesNotDuplicateSourcePrefix() {
        val post = samplePost().copy(source = "来自 iPhone")
        val line = rippoDetailMetaLine(post)

        assertEquals(rippoDetailMetaLine(samplePost()), line)
        assertTrue(line.contains("来自 iPhone"))
        assertFalse(line.contains("来自 来自"))
        // 属地文案规范化由 WeiboDtoParser.normalizeRegionName 负责；详情头栏不再重复渲染属地。
        assertFalse(line.contains("IP 属地"))
    }

    @Test
    fun repost_stats_line_includes_counts_and_edited_flag() {
        val origin = samplePost()
        val line = rippoDetailRepostStatsLine(origin)
        assertEquals("转发 1 | 评论 2 | 点赞 3 已编辑", line)

        val plain = origin.copy(isEdited = false)
        assertEquals("转发 1 | 评论 2 | 点赞 3", rippoDetailRepostStatsLine(plain))
    }

    @Test
    fun sort_chip_toggles_hot_time_and_reports() {
        var state by mutableStateOf(baseState())
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = state,
                    callbacks = PostDetailCallbacks(
                        onChangeCommentSort = { state = state.copy(commentSort = it) }
                    )
                )
            }
        }

        composeRule.onNodeWithTag("detail_comment_sort_toggle").assertTextContains("按热度")
        composeRule.onNodeWithTag("detail_comment_sort_toggle").performClick()
        assertEquals(CommentSort.TIME, state.commentSort)
        composeRule.onNodeWithTag("detail_comment_sort_toggle").assertTextContains("按时间")
    }

    @Test
    fun sticky_tabs_are_40dp_and_quick_comment_bar_is_52dp() {
        composeRule.setContent {
            MaterialTheme { PostDetailScreen(state = baseState()) }
        }

        composeRule.onNodeWithTag("detail_tab_REPOSTS").assertHeightIsEqualTo(40.dp)
        composeRule.onNodeWithTag("detail_quick_comment_bar").assertHeightIsEqualTo(52.dp)
        composeRule.onNodeWithTag("detail_quick_comment_input").assertIsDisplayed()
    }

    @Test
    fun quickCommentBar_surfaceCoversNavigationInsetWhileContentStaysAbove() {
        var composeView: View? = null
        var density: Density? = null
        var navigationBarPx = 0
        composeRule.setContent {
            composeView = LocalView.current
            density = LocalDensity.current
            MaterialTheme { PostDetailScreen(state = baseState()) }
        }
        composeRule.waitForIdle()

        // 向 Compose 根视图派发 40dp 底部导航栏 inset：Surface 底色应延伸到窗口底部，
        // 输入内容仍停留在 inset 上方（padding 位于 Surface 内部 Row）。
        composeRule.runOnIdle {
            navigationBarPx = with(density!!) { 40.dp.roundToPx() }
            ViewCompat.dispatchApplyWindowInsets(
                composeView!!,
                WindowInsetsCompat.Builder()
                    .setInsets(
                        WindowInsetsCompat.Type.navigationBars(),
                        Insets.of(0, 0, 0, navigationBarPx)
                    )
                    .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                    .build()
            )
        }
        composeRule.waitForIdle()

        val surface = composeRule.onNodeWithTag("detail_quick_comment_surface")
            .fetchSemanticsNode().boundsInRoot
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "surface should reach window bottom: surface=${surface.bottom}, root=${root.bottom}",
            abs(surface.bottom - root.bottom) <= 1f
        )
        val input = composeRule.onNodeWithTag("detail_quick_comment_input")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "input should stay above navigation inset: input=${input.bottom}, surface=${surface.bottom}",
            input.bottom <= surface.bottom - navigationBarPx + 1f
        )
    }

    @Test
    fun meta_line_isAlwaysExactTimestamp_andShowAbsoluteTimeStillAppliesToRepostAndComment() {
        val futureMain = Instant.now().plusSeconds(3600).toString()
        val futureOrigin = Instant.now().plusSeconds(7200).toString()
        val futureComment = Instant.now().plusSeconds(5400).toString()
        val post = samplePost().copy(
            createdAt = futureMain,
            retweetedPost = RippoPost(
                id = "rp1",
                author = RippoUser(id = "u9", screenName = "原博作者"),
                text = "被转发的原博正文",
                createdAt = futureOrigin
            )
        )
        val state = baseState().copy(
            post = post,
            comments = listOf(
                RippoComment(
                    id = "c1",
                    author = RippoUser(id = "u2", screenName = "评论员"),
                    text = "评论内容一",
                    createdAt = futureComment
                )
            )
        )

        // 详情头栏恒为精确日期时间，不再是「刚刚」，也不受 showAbsoluteTime 影响。
        val meta = rippoDetailMetaLine(post)
        assertFalse(meta.startsWith("刚刚"))
        assertTrue(meta.startsWith(WeiboTimeFormatter.formatFullTimestamp(futureMain)))
        assertEquals(meta, rippoDetailMetaLine(post, showAbsoluteTime = true))

        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = state,
                    showAbsoluteTime = true
                )
            }
        }

        composeRule.onNodeWithTag("detail_repost_card").assertIsDisplayed()
        // 原博时间与评论时间按 showAbsoluteTime 偏好渲染；若漏传，未来时间会显示「刚刚」。
        composeRule.onNodeWithText("刚刚", substring = true).assertDoesNotExist()
    }

    @Test
    fun longText_loader_autoExpandsOnEntryWithoutManualClick() {
        val post = longPost()
        val fullText = "这是详情页加载后的完整长文全文"
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        var delivered = false
        val requestedIds = mutableListOf<String>()
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(post = post),
                    onLoadLongText = { postId ->
                        calls += 1
                        requestedIds += postId
                        gate.await()
                        delivered = true
                        fullText
                    }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 2_000) { calls == 1 }
        composeRule.waitForIdle()
        assertEquals(listOf("p1"), requestedIds)
        composeRule.onNodeWithText("正在展开全文…").assertIsDisplayed()
        composeRule.onNodeWithText("查看全文").assertDoesNotExist()
        assertEquals(1, calls)

        composeRule.runOnIdle { gate.complete(Unit) }
        composeRule.waitUntil(timeoutMillis = 2_000) { delivered }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fullText).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_expand_full_text").assertDoesNotExist()
        assertEquals(1, calls)
    }

    @Test
    fun longText_loadedFullTextSurvivesLazyItemRecycling() {
        val post = longPost()
        val fullText = "滚动离屏后仍应保留的完整全文"
        val comments = (1..30).map { index ->
            RippoComment(
                id = "c$index",
                author = RippoUser(id = "u$index", screenName = "评论员$index"),
                text = "评论$index",
                createdAt = "2026-12-26T01:20:00Z"
            )
        }
        var calls = 0
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(post = post, comments = comments),
                    onLoadLongText = {
                        calls += 1
                        fullText
                    }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 2_000) { calls == 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fullText).assertIsDisplayed()
        composeRule.onNodeWithText(post.text).assertDoesNotExist()

        // 滚到足够远的评论，让 main_post 离开 LazyColumn 组合并被回收。
        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_comment_c30"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_post_text").assertDoesNotExist()

        // 滚回主帖后全文仍在、展开按钮仍隐藏、加载器不重复调用。
        composeRule.onNodeWithTag("detail_list")
            .performScrollToNode(hasTestTag("detail_post_text"))
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fullText).assertIsDisplayed()
        composeRule.onNodeWithText(post.text).assertDoesNotExist()
        composeRule.onNodeWithTag("detail_expand_full_text").assertDoesNotExist()
        assertEquals(1, calls)
    }

    @Test
    fun longText_fullTextIsNotRestoredFromSavedState() {
        val post = longPost()
        val fullText = "不应写入 saved state 的完整长文"
        var calls = 0
        val restorationTester = StateRestorationTester(composeRule)
        restorationTester.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(post = post),
                    onLoadLongText = {
                        calls += 1
                        fullText
                    }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 2_000) { calls == 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fullText).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_expand_full_text").assertDoesNotExist()

        restorationTester.emulateSavedInstanceStateRestore()
        // 全文不在 saved state 中，但重新进入详情后会自动再次拉取并展示，无需手动点「查看全文」。
        composeRule.waitUntil(timeoutMillis = 2_000) { calls == 2 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fullText).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_expand_full_text").assertDoesNotExist()
        composeRule.onNodeWithText("查看全文").assertDoesNotExist()
    }

    @Test
    fun longText_expandedCopy_extractsPlainTextWithoutHtmlTags() {
        val post = longPost().copy(rawHtml = "<p>摘要 <b>HTML</b></p>")
        val fullHtml = "<p>完整<b>全文</b> &amp; 末尾</p>"
        val copied = mutableListOf<String>()
        var calls = 0
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(post = post),
                    callbacks = PostDetailCallbacks(onCopyText = { copied += it }),
                    onLoadLongText = {
                        calls += 1
                        fullHtml
                    }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 2_000) { calls == 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_expand_full_text").assertDoesNotExist()

        composeRule.onNodeWithTag("detail_post_text").performTouchInput { longClick() }
        composeRule.waitForIdle()

        assertEquals(listOf("完整全文 & 末尾"), copied)
        assertFalse(copied.single().contains("<"))
        assertFalse(copied.single().contains(">"))
    }

    @Test
    fun longText_loader_failureAndBlankStayRetryable() {
        val post = longPost()
        val fullText = "详情页失败和空白之后返回的完整全文"
        var attempts = 0
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(post = post),
                    onLoadLongText = {
                        attempts += 1
                        when (attempts) {
                            1 -> throw IllegalStateException("network failed")
                            2 -> "  \n\t "
                            else -> fullText
                        }
                    }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 2_000) { attempts == 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("重试加载全文").assertIsDisplayed()
        composeRule.onNodeWithText(post.text).assertIsDisplayed()
        composeRule.onNodeWithText(fullText).assertDoesNotExist()

        composeRule.onNodeWithTag("detail_expand_full_text").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) { attempts == 2 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("重试加载全文").assertIsDisplayed()
        composeRule.onNodeWithText(post.text).assertIsDisplayed()
        composeRule.onNodeWithText(fullText).assertDoesNotExist()

        composeRule.onNodeWithTag("detail_expand_full_text").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) { attempts == 3 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fullText).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_expand_full_text").assertDoesNotExist()
        assertEquals(3, attempts)
    }

    @Test
    fun longText_withoutLoader_expandsLocally() {
        val post = longPost()
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(state = baseState().copy(post = post))
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("查看全文").assertDoesNotExist()
        composeRule.onNodeWithTag("detail_expand_full_text").assertDoesNotExist()
        composeRule.onNodeWithText(post.text).assertIsDisplayed()
    }

    @Test
    fun longText_lengthOnly_doesNotShowExpandOrCallLoader() {
        val post = samplePost().copy(
            text = "这是一段很长但只需要本地展示的正文。".repeat(10),
            isLongText = false
        )
        var calls = 0
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(post = post),
                    onLoadLongText = {
                        calls += 1
                        "不应被请求的全文"
                    }
                )
            }
        }

        composeRule.onNodeWithTag("detail_expand_full_text").assertDoesNotExist()
        composeRule.onNodeWithText("查看全文").assertDoesNotExist()
        assertEquals(0, calls)
    }

    @Test
    fun longText_loaderCancellation_clearsLoadingAndAllowsRetry() {
        val post = longPost()
        val fullText = "详情页取消后重试成功加载的全文"
        var attempts = 0
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(post = post),
                    onLoadLongText = {
                        attempts += 1
                        if (attempts == 1) throw CancellationException("cancelled")
                        fullText
                    }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 2_000) { attempts == 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("正在展开全文…").assertDoesNotExist()
        composeRule.onNodeWithText("重试加载全文").assertIsDisplayed()

        composeRule.onNodeWithTag("detail_expand_full_text").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) { attempts == 2 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fullText).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_expand_full_text").assertDoesNotExist()
        assertEquals(2, attempts)
    }

    @Test
    fun superTopicTag_clickableAndUserMentionCallbacksRemainWired() {
        val post = samplePost().copy(text = "@张三", superTopicTag = "Rippo")
        val users = mutableListOf<String>()
        val mentions = mutableListOf<String>()
        val topics = mutableListOf<String>()
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(post = post),
                    callbacks = PostDetailCallbacks(
                        onUserClick = { users += it.id },
                        onMentionClick = { mentions += it },
                        onTopicClick = { topics += it },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("detail_super_topic", useUnmergedTree = true)
            .assertHasClickAction()
            .performClick()
        assertEquals(listOf("Rippo"), topics)

        // 正文 RippoRichText 带 fillMaxWidth，节点中心落在右侧空白；点左侧 @ 字形区域才命中链接。
        composeRule.onNodeWithText("@张三", useUnmergedTree = true).performTouchInput {
            click(Offset(12f, height / 2f))
        }
        assertEquals(listOf("张三"), mentions)

        composeRule.onNodeWithText("详情作者").performClick()
        assertEquals(listOf("u1"), users)
    }

    @Test
    fun superTopicTag_withoutTopicCallback_staysNonClickable() {
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = baseState().copy(
                        post = samplePost().copy(superTopicTag = "Rippo"),
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("detail_super_topic", useUnmergedTree = true)
            .assertHasNoClickAction()
    }
}
