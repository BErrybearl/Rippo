package dev.rippo.app.ui.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.richtext.WeiboRichTextParser
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPageCard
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

/**
 * W2-2 专属单测：§3.3 五项渲染（两行头栏 meta、长文展开、超话标签、pageCard、
 * 转发块紧凑统计、纯图标操作条乐观赞与 ⋯ 菜单屏蔽/复制）与 UiPost 兼容重载回归。
 * 既有 RippoUiShellTest / FeedScreenTest 不动。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PostCardW2Test {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePost() = RippoPost(
        id = "p1",
        author = RippoUser(
            id = "u1",
            screenName = "测试博主",
            avatarUrl = "",
            verified = true,
        ),
        text = "这是正文内容",
        createdAt = "5分钟前",
        source = "微博",
        regionName = "上海",
        isEdited = true,
        isTop = true,
        superTopicTag = "Rippo",
        pageCard = RippoPageCard(
            title = "精炼文章标题",
            pagePicUrl = "",
            pageUrl = "https://example.com/article/1",
        ),
        retweetedPost = RippoPost(
            id = "p0",
            author = RippoUser(id = "u0", screenName = "原博主"),
            text = "原博正文",
            createdAt = "10分钟前",
            isEdited = true,
            repostsCount = 7,
            commentsCount = 3,
            likesCount = 18,
        ),
        repostsCount = 12,
        commentsCount = 34,
        likesCount = 56,
    )

    private fun longPost(id: String = "p_long") = samplePost().copy(
        id = id,
        text = "这是一段很短的摘要",
        isLongText = true,
        retweetedPost = null,
        pageCard = null,
        superTopicTag = "",
    )

    // ---- 纯函数口径 ----

    @Test
    fun metaLine_joinsAllPartsAndOmitsEmptyOnes() {
        assertEquals(
            "5分钟前 · 来自 微博 · IP 属地：上海 · 置顶 · 已编辑",
            postCardMetaLine(samplePost()),
        )
        val bare = RippoPost(
            id = "b1",
            author = RippoUser(id = "u", screenName = "n"),
            text = "t",
            createdAt = "刚刚",
        )
        assertEquals("刚刚", postCardMetaLine(bare))
        assertEquals(
            "5分钟前 · 来自 微博 · 发布于 上海 · 置顶 · 已编辑",
            postCardMetaLine(samplePost().copy(regionName = "发布于 上海")),
        )
    }

    @Test
    fun metaLine_showAbsoluteTime_doesNotKeepFutureAsJustNow() {
        val future = samplePost().copy(createdAt = Instant.now().plusSeconds(3600).toString())
        assertTrue(postCardMetaLine(future).startsWith("刚刚"))
        assertFalse(postCardMetaLine(future, showAbsoluteTime = true).startsWith("刚刚"))
    }

    @Test
    fun retweetStatsLine_andLikeDelta_andLabels() {
        assertEquals(
            "转发 7 | 评论 3 | 点赞 18 已编辑",
            postCardRetweetStatsLine(samplePost().retweetedPost!!),
        )
        assertEquals(11, postCardLikeDisplayedCount(serverCount = 10, serverLiked = false, localLiked = true))
        assertEquals(9, postCardLikeDisplayedCount(serverCount = 10, serverLiked = true, localLiked = false))
        assertEquals(0, postCardLikeDisplayedCount(serverCount = 0, serverLiked = true, localLiked = false))
        assertEquals(10, postCardLikeDisplayedCount(serverCount = 10, serverLiked = true, localLiked = true))
        assertEquals("#Rippo#", postCardSuperTopicLabel("Rippo"))
        assertEquals("#Rippo#", postCardSuperTopicLabel("#Rippo#"))
        assertEquals("", postCardSuperTopicLabel("  "))
        assertEquals("weibo.com", rippoPageCardHost("https://weibo.com/a/b?x=1"))
        assertEquals("", rippoPageCardHost(""))
        assertEquals("", rippoPageCardHost("not a url"))
        assertEquals("0", postCardFormatCount(0))
        assertEquals("9999", postCardFormatCount(9999))
        assertEquals("1万", postCardFormatCount(10_000))
        assertTrue(postCardNeedsExpand(isLongText = true, textLength = 1))
        assertFalse(postCardNeedsExpand(isLongText = false, textLength = 119))
        assertTrue(postCardNeedsExpand(isLongText = false, textLength = 120))
    }

    // ---- Compose 渲染与交互 ----

    @Test
    fun fullInfo_rendersMetaSuperTopicPageCardRetweetStatsAndPureIconCounts() {
        composeRule.setContent {
            RippoTheme {
                PostCard(post = samplePost())
            }
        }

        composeRule.onNodeWithText("测试博主").assertIsDisplayed()
        // 头栏第 2 行只保留「时间  来自 设备」；属地/已编辑迁到卡片底栏左侧元信息槽，置顶是独立胶囊。
        composeRule.onNodeWithTag("post_meta_p1", useUnmergedTree = true)
            .assertTextEquals("5分钟前 · 上海 · 来自 微博")
        composeRule.onNodeWithTag("post_footer_meta_p1", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_edited_chip_p1", useUnmergedTree = true)
            .assertTextEquals("已编辑")
        composeRule.onNodeWithTag("post_top_chip_p1", useUnmergedTree = true)
            .assertTextEquals("置顶")
        composeRule.onNodeWithTag("post_super_topic_p1", useUnmergedTree = true).assertTextEquals("#Rippo#")
        // 属地只保留头栏副标题一处，正文下不再重复渲染。
        composeRule.onNodeWithTag("post_location_p1", useUnmergedTree = true).assertDoesNotExist()
        // 顶部无绑定 ⋯ 已移除，仅底部操作条保留唯一「更多操作」。
        assertEquals(
            1,
            composeRule.onAllNodesWithContentDescription("更多操作", useUnmergedTree = true)
                .fetchSemanticsNodes().size,
        )
        composeRule.onNodeWithTag("page_card_p1", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("精炼文章标题", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("example.com", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("repost_block_p0", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("repost_stats_p0", useUnmergedTree = true)
            .assertTextEquals("转发 7 | 评论 3 | 点赞 18 已编辑")
        // 领域版纯图标操作条：只显示数字计数。
        composeRule.onNodeWithText("12").assertIsDisplayed()
        composeRule.onNodeWithText("34").assertIsDisplayed()
        composeRule.onNodeWithText("56").assertIsDisplayed()
    }

    @Test
    fun pageCardAndRetweetBlockClicksInvokeCallbacks() {
        var pageCardTitle: String? = null
        var retweetedId: String? = null
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = samplePost(),
                    onPageCardClick = { pageCardTitle = it.title },
                    onRetweetedPostClick = { retweetedId = it.id },
                )
            }
        }

        composeRule.onNodeWithTag("page_card_p1").performClick()
        assertEquals("精炼文章标题", pageCardTitle)

        composeRule.onNodeWithTag("repost_block_p0").performClick()
        assertEquals("p0", retweetedId)
    }

    @Test
    fun longText_showsExpandToggleAndExpands() {
        val longPost = samplePost().copy(
            id = "p_long",
            text = "这是一段很长的正文内容。".repeat(12),
            isLongText = true,
            retweetedPost = null,
            pageCard = null,
            superTopicTag = "",
        )
        composeRule.setContent {
            RippoTheme {
                PostCard(post = longPost)
            }
        }

        composeRule.onNodeWithTag("post_expand_p_long").assertIsDisplayed()
        composeRule.onNodeWithText("…查看全文").assertIsDisplayed()
        composeRule.onNodeWithTag("post_expand_p_long").performClick()
        composeRule.onNodeWithText("收起").assertIsDisplayed()
    }

    @Test
    fun longText_loader_showsLoadingLoadsFullTextOnceAndReusesCache() {
        val post = longPost()
        val fullText = "这是加载后的完整长文全文"
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        var delivered = false
        val requestedIds = mutableListOf<String>()
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = post,
                    onLoadLongText = { postId ->
                        calls += 1
                        requestedIds += postId
                        gate.await()
                        delivered = true
                        fullText
                    },
                )
            }
        }

        composeRule.onNodeWithTag("post_expand_p_long").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) { calls == 1 }
        composeRule.waitForIdle()
        assertEquals(listOf("p_long"), requestedIds)
        composeRule.onNodeWithText("加载中…").assertIsDisplayed()

        // 加载中重复点击不得再发请求。
        composeRule.onNodeWithTag("post_expand_p_long").performClick()
        composeRule.waitForIdle()
        assertEquals(1, calls)

        composeRule.runOnIdle { gate.complete(Unit) }
        composeRule.waitUntil(timeoutMillis = 2_000) { delivered }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fullText).assertIsDisplayed()
        composeRule.onNodeWithText("收起").assertIsDisplayed()
        assertEquals(1, calls)

        // 收起后再次展开使用已缓存全文，不重复调用加载器。
        composeRule.onNodeWithTag("post_expand_p_long").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("…查看全文").assertIsDisplayed()
        composeRule.onNodeWithTag("post_expand_p_long").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("收起").assertIsDisplayed()
        assertEquals(1, calls)
    }

    @Test
    fun longText_loader_failureAndBlankStayRetryable() {
        val post = longPost()
        val fullText = "失败和空白之后才返回的完整全文"
        var attempts = 0
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = post,
                    onLoadLongText = {
                        attempts += 1
                        when (attempts) {
                            1 -> throw IllegalStateException("network failed")
                            2 -> "   \n\t  "
                            else -> fullText
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("post_expand_p_long").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) { attempts == 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("post_expand_p_long").assertTextEquals("加载失败，点击重试")
        composeRule.onNodeWithText(fullText).assertDoesNotExist()

        composeRule.onNodeWithTag("post_expand_p_long").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) { attempts == 2 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("post_expand_p_long").assertTextEquals("加载失败，点击重试")
        composeRule.onNodeWithText(fullText).assertDoesNotExist()

        composeRule.onNodeWithTag("post_expand_p_long").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) { attempts == 3 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fullText).assertIsDisplayed()
        composeRule.onNodeWithTag("post_expand_p_long").assertTextEquals("收起")
        assertEquals(3, attempts)
    }

    @Test
    fun longText_lengthOnlyCollapse_doesNotCallLoader() {
        val post = samplePost().copy(
            id = "p_len",
            text = "这是一段很长的正文内容。".repeat(12),
            isLongText = false,
            retweetedPost = null,
            pageCard = null,
            superTopicTag = "",
        )
        var calls = 0
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = post,
                    onLoadLongText = {
                        calls += 1
                        "不应被请求的全文"
                    },
                )
            }
        }

        composeRule.onNodeWithText("…查看全文").assertIsDisplayed()
        composeRule.onNodeWithTag("post_expand_p_len").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("收起").assertIsDisplayed()
        assertEquals(0, calls)
    }

    @Test
    fun longText_loaderCancellation_clearsLoadingAndAllowsRetry() {
        val post = longPost()
        val fullText = "取消后重试成功加载的全文"
        var attempts = 0
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = post,
                    onLoadLongText = {
                        attempts += 1
                        if (attempts == 1) throw CancellationException("cancelled")
                        fullText
                    },
                )
            }
        }

        composeRule.onNodeWithTag("post_expand_p_long").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) { attempts == 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("加载中…").assertDoesNotExist()
        composeRule.onNodeWithTag("post_expand_p_long").assertTextEquals("…查看全文")

        composeRule.onNodeWithTag("post_expand_p_long").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) { attempts == 2 }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(fullText).assertIsDisplayed()
        assertEquals(2, attempts)
    }

    @Test
    fun likeClick_isOptimisticAndInvokesCallback() {
        var likedPostId: String? = null
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = samplePost(),
                    onLikeClick = { likedPostId = it.id },
                )
            }
        }

        composeRule.onNodeWithText("56").assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_p1").performClick()
        assertEquals("p1", likedPostId)
        composeRule.onNodeWithText("57").assertIsDisplayed()
    }

    @Test
    fun likeClick_externallyControlled_doesNotFlipLocally() {
        var likedPostId: String? = null
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = samplePost(),
                    onLikeClick = { likedPostId = it.id },
                    externallyControlledInteractions = true,
                )
            }
        }

        composeRule.onNodeWithText("56").assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_p1").performClick()
        assertEquals("p1", likedPostId)
        composeRule.onNodeWithText("56").assertIsDisplayed()
    }

    @Test
    fun moreMenu_quickBlockAndCopyCallbacks() {
        var blockedPostId: String? = null
        var copiedPostId: String? = null
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = samplePost(),
                    onQuickBlockClick = { blockedPostId = it.id },
                    onCopyClick = { copiedPostId = it.id },
                )
            }
        }

        composeRule.onNodeWithTag("action_more_p1").performClick()
        composeRule.onNodeWithText("屏蔽博主").assertIsDisplayed()
        composeRule.onNodeWithTag("post_menu_block_p1").performClick()
        assertEquals("p1", blockedPostId)

        composeRule.onNodeWithTag("action_more_p1").performClick()
        composeRule.onNodeWithTag("post_menu_copy_p1").performClick()
        assertEquals("p1", copiedPostId)
    }

    @Test
    fun videoMedia_rendersDurationBadge() {
        val mediaPost = samplePost().copy(
            id = "p_video",
            media = listOf(
                RippoMedia(
                    id = "m1",
                    type = MediaType.VIDEO,
                    thumbnailUrl = "",
                    originalUrl = "https://example.com/v.mp4",
                    durationSec = 96,
                ),
            ),
            retweetedPost = null,
            pageCard = null,
            superTopicTag = "",
        )
        composeRule.setContent {
            RippoTheme {
                PostCard(post = mediaPost)
            }
        }

        composeRule.onNodeWithText("1:36").assertIsDisplayed()
    }

    @Test
    fun uiPostCompat_rendersLegacyActionLabelsAndCombinedRetweetLine() {
        val uiPost = UiPost(
            id = "p42",
            author = UiUser(id = "u1", screenName = "测试博主"),
            text = "这是一条紧凑信息流测试微博",
            createdAt = "3分钟前",
            source = "Rippo",
            retweetedPost = UiPost(
                id = "p41",
                author = UiUser(id = "u2", screenName = "原博主"),
                text = "被转发的原博正文",
                createdAt = "10分钟前",
            ),
            repostsCount = 12,
            commentsCount = 34,
            likesCount = 56,
        )
        composeRule.setContent {
            RippoTheme {
                PostCard(post = uiPost)
            }
        }

        composeRule.onNodeWithText("这是一条紧凑信息流测试微博").assertIsDisplayed()
        composeRule.onNodeWithText("@原博主：被转发的原博正文").assertIsDisplayed()
        composeRule.onNodeWithText("转发 12").assertIsDisplayed()
        composeRule.onNodeWithText("评论 34").assertIsDisplayed()
        composeRule.onNodeWithText("赞 56").assertIsDisplayed()
    }

    @Test
    fun superTopicTag_withOnTopicClick_dispatchesRawTagWithoutOpeningCard() {
        var topic: String? = null
        var postClicks = 0
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = samplePost(),
                    onPostClick = { postClicks++ },
                    onTopicClick = { topic = it },
                )
            }
        }

        composeRule.onNodeWithTag("post_super_topic_p1", useUnmergedTree = true)
            .assertHasClickAction()
            .performClick()
        assertEquals("Rippo", topic)
        assertEquals(0, postClicks)
    }

    @Test
    fun superTopicTag_withoutOnTopicClick_staysNonClickable() {
        composeRule.setContent {
            RippoTheme {
                PostCard(post = samplePost())
            }
        }

        composeRule.onNodeWithTag("post_super_topic_p1", useUnmergedTree = true)
            .assertHasNoClickAction()
        composeRule.onNodeWithTag("post_author_p1", useUnmergedTree = true)
            .assertHasNoClickAction()
    }

    @Test
    fun authorAvatarAndNickname_andMention_forwardCallbacks() {
        val authors = mutableListOf<String>()
        val mentions = mutableListOf<String>()
        var postClicks = 0
        val post = samplePost().copy(
            id = "p_at",
            text = "@张三",
            retweetedPost = null,
            pageCard = null,
            superTopicTag = "",
        )
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = post,
                    onPostClick = { postClicks++ },
                    onAuthorClick = { authors += it.id },
                    onMentionClick = { mentions += it },
                )
            }
        }

        composeRule.onNodeWithTag("post_author_p_at", useUnmergedTree = true)
            .assertHasClickAction()
            .performClick()
        assertEquals(listOf("p_at"), authors)

        composeRule.onNodeWithText("测试博主").performClick()
        assertEquals(listOf("p_at", "p_at"), authors)

        composeRule.onNodeWithText("@张三", useUnmergedTree = true).performClick()
        assertEquals(listOf("张三"), mentions)
        assertEquals(0, postClicks)
    }

    @Test
    fun copyPostText_stripsHtmlFromExpandedLongText() {
        val fullHtml = "<a href=\"https://example.com\">#Rippo#</a> 完整长文 &amp; <b>加粗内容</b><br/>第二行"
        val expectedPlain = WeiboRichTextParser.extractPlainText(fullHtml)
        var copiedText: String? = null
        var loaded = false
        val fakeClipboard = object : ClipboardManager {
            override fun setText(annotatedString: AnnotatedString) {
                copiedText = annotatedString.text
            }

            override fun getText(): AnnotatedString? = copiedText?.let { AnnotatedString(it) }
        }
        val post = longPost(id = "p_long_copy")

        composeRule.setContent {
            CompositionLocalProvider(LocalClipboardManager provides fakeClipboard) {
                RippoTheme {
                    PostCard(
                        post = post,
                        onLoadLongText = {
                            loaded = true
                            fullHtml
                        },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("post_expand_p_long_copy").performClick()
        composeRule.waitUntil(timeoutMillis = 2_000) { loaded }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("收起").assertIsDisplayed()

        composeRule.onNodeWithTag("action_more_p_long_copy").performClick()
        composeRule.onNodeWithTag("post_menu_copy_p_long_copy").performClick()
        composeRule.waitForIdle()

        assertEquals(expectedPlain, copiedText)
        assertFalse(copiedText.orEmpty().contains("<a"))
        assertFalse(copiedText.orEmpty().contains("<b>"))
        assertFalse(copiedText.orEmpty().contains("<br"))
        assertFalse(copiedText.orEmpty().contains("&amp;"))
    }
}
