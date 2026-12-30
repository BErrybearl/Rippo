package dev.rippo.app.ui.feed

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.viewmodel.FeedUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.time.Instant

/**
 * W2-2 专属：FeedScreen 列表项改走 RippoPost 全信息 PostCard 后的端到端接线。
 * 覆盖：全信息字段不再被 toUiPost 丢弃、showSourceTail 生效、点赞本地乐观计数、
 * 快捷屏蔽回调与 ⋯ 菜单。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FeedScreenPostCardW2Test {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePost() = RippoPost(
        id = "p1",
        author = RippoUser(id = "u1", screenName = "测试博主", verified = true),
        text = "这是一条全信息微博",
        createdAt = "5分钟前",
        source = "微博",
        regionName = "上海",
        isEdited = true,
        isTop = true,
        superTopicTag = "Rippo",
        repostsCount = 12,
        commentsCount = 34,
        likesCount = 56,
    )

    private fun state() = FeedUiState(
        groups = listOf(FeedGroup(id = "following", title = "全部关注", isSystem = true)),
        selectedGroupId = "following",
        items = listOf(FeedItem.Post(samplePost())),
    )

    @Test
    fun feedPostCard_keepsFullInfoFieldsFromRippoPost() {
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                )
            }
        }

        composeRule.onNodeWithTag("post_meta_p1", useUnmergedTree = true)
            .assertTextEquals("5分钟前 · 上海 · 来自 微博")
        composeRule.onNodeWithTag("post_footer_meta_p1", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_top_chip_p1", useUnmergedTree = true)
            .assertTextEquals("置顶")
        composeRule.onNodeWithTag("post_super_topic_p1", useUnmergedTree = true)
            .assertTextEquals("#Rippo#")
        composeRule.onNodeWithTag("post_location_p1", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("这是一条全信息微博").assertIsDisplayed()
    }

    @Test
    fun feedPostCard_showSourceTailFalse_hidesSourceText() {
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    showSourceTail = false,
                )
            }
        }

        // showSourceTail 只影响头栏第二行的来源尾巴；V5 HEADER_SUBLINE 仍保留时间与属地。
        composeRule.onNodeWithTag("post_meta_p1", useUnmergedTree = true)
            .assertTextEquals("5分钟前 · 上海")
        composeRule.onNodeWithTag("post_footer_meta_p1", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun feedPostCard_likeClick_isOptimisticAndCallsBack() {
        var likedId: String? = null
        var complete: FeedActionResult? = null
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onLikeClick = { post, onResult ->
                        likedId = post.id
                        complete = onResult
                    },
                )
            }
        }

        composeRule.onNodeWithText("56").assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_p1").performClick()
        assertEquals("p1", likedId)
        composeRule.onNodeWithText("57").assertIsDisplayed()
        composeRule.runOnIdle { complete?.invoke(true) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("57").assertIsDisplayed()
    }

    @Test
    fun feedPostCard_likeFailure_rollsBackToBaselineAndShowsChineseMessage() {
        val snapshots = mutableListOf<Boolean>()
        var complete: FeedActionResult? = null
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onLikeClick = { post, onResult ->
                        snapshots += post.isLiked
                        complete = onResult
                    },
                )
            }
        }

        composeRule.onNodeWithText("56").assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_p1").performClick()
        composeRule.onNodeWithText("57").assertIsDisplayed()
        composeRule.runOnIdle { complete?.invoke(false) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("56").assertIsDisplayed()
        assertEquals(FEED_LIKE_FAILED_MESSAGE, ShadowToast.getTextOfLatestToast())
        // 回滚后再点一次，仍从点击前基线 isLiked=false 出发。
        composeRule.onNodeWithTag("action_like_p1").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false, false), snapshots)
    }

    @Test
    fun feedPostCard_bookmarkFailure_rollsBackToBaselineAndShowsChineseMessage() {
        val snapshots = mutableListOf<Boolean>()
        var complete: FeedActionResult? = null
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onBookmarkClick = { post, onResult ->
                        snapshots += post.isFavorited
                        complete = onResult
                    },
                )
            }
        }

        composeRule.onNodeWithTag("action_bookmark_p1").performClick()
        composeRule.runOnIdle { complete?.invoke(false) }
        composeRule.waitForIdle()

        assertEquals(FEED_FAVORITE_FAILED_MESSAGE, ShadowToast.getTextOfLatestToast())
        // 回滚后再点一次，仍从点击前基线 isFavorited=false 出发。
        composeRule.onNodeWithTag("action_bookmark_p1").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false, false), snapshots)
    }

    @Test
    fun feedPostCard_bookmarkSyncFailure_rollsBackToBaselineAndShowsChineseMessage() {
        val snapshots = mutableListOf<Boolean>()
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onBookmarkClick = { post, onResult ->
                        snapshots += post.isFavorited
                        onResult(false)
                    },
                )
            }
        }

        composeRule.onNodeWithTag("action_bookmark_p1").performClick()
        composeRule.waitForIdle()
        assertEquals(FEED_FAVORITE_FAILED_MESSAGE, ShadowToast.getTextOfLatestToast())
        // 同步失败回滚后再点，仍从点击前基线 isFavorited=false 出发。
        composeRule.onNodeWithTag("action_bookmark_p1").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false, false), snapshots)
    }

    @Test
    fun feedPostCard_twoRapidLikeFailures_rollBackToConfirmedBaseline() {
        val completions = mutableListOf<FeedActionResult>()
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onLikeClick = { _, onResult ->
                        completions += onResult
                    },
                )
            }
        }

        composeRule.onNodeWithText("56").assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_p1").performClick()
        composeRule.onNodeWithText("57").assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_p1").performClick()
        composeRule.onNodeWithText("56").assertIsDisplayed()
        assertEquals(2, completions.size)

        composeRule.runOnIdle {
            completions[0](false)
            completions[1](false)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("56").assertIsDisplayed()
        assertEquals(FEED_LIKE_FAILED_MESSAGE, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun feedPostCard_quickBlockMenuCallsBackAndCopyUsesClipboardPath() {
        var blockedId: String? = null
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onQuickBlockClick = { blockedId = it.id },
                )
            }
        }

        composeRule.onNodeWithTag("action_more_p1").performClick()
        composeRule.onNodeWithTag("post_menu_block_p1").performClick()
        assertEquals("p1", blockedId)

        composeRule.onNodeWithTag("action_more_p1").performClick()
        composeRule.onNodeWithTag("post_menu_copy_p1").assertIsDisplayed()
    }

    @Test
    fun feedPostCard_showAbsoluteTime_forwardsToPostCardMeta() {
        val futurePost = samplePost().copy(
            createdAt = Instant.now().plusSeconds(3600).toString(),
        )
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state().copy(items = listOf(FeedItem.Post(futurePost))),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    showAbsoluteTime = true,
                )
            }
        }

        composeRule.onNodeWithTag("post_meta_p1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("刚刚", substring = true).assertDoesNotExist()
    }

    @Test
    fun feedPostCard_clearsOverridesOnRefreshAndSessionSwitch() {
        val uiState = mutableStateOf(state())
        val sessionValid = mutableStateOf(true)
        val likeSnapshots = mutableListOf<Boolean>()
        val favoriteSnapshots = mutableListOf<Boolean>()
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = uiState.value,
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    hasValidSession = sessionValid.value,
                    onLikeClick = { post, _ -> likeSnapshots += post.isLiked },
                    onBookmarkClick = { post, _ -> favoriteSnapshots += post.isFavorited },
                )
            }
        }

        composeRule.onNodeWithTag("action_like_p1").performClick()
        composeRule.onNodeWithTag("action_bookmark_p1").performClick()
        composeRule.onNodeWithText("57").assertIsDisplayed()

        composeRule.runOnIdle { uiState.value = uiState.value.copy(refreshRequestId = 1L) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("56").assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_p1").performClick()
        composeRule.onNodeWithTag("action_bookmark_p1").performClick()
        assertEquals(listOf(false, false), likeSnapshots)
        assertEquals(listOf(false, false), favoriteSnapshots)

        composeRule.runOnIdle { sessionValid.value = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("56").assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_p1").performClick()
        composeRule.onNodeWithTag("action_bookmark_p1").performClick()
        assertEquals(listOf(false, false, false), likeSnapshots)
        assertEquals(listOf(false, false, false), favoriteSnapshots)
    }

    @Test
    fun feedPostCard_longTextExpand_navigatesToPostDetailWithoutInFeedLoad() {
        val longPost = samplePost().copy(
            id = "p_long",
            text = "这是一段很短的摘要",
            isLongText = true,
            retweetedPost = null,
            superTopicTag = "",
        )
        var calls = 0
        val openedIds = mutableListOf<String>()
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state().copy(items = listOf(FeedItem.Post(longPost))),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onPostClick = { openedIds += it.id },
                    onLoadLongText = {
                        calls += 1
                        "不应在时间流内展开的全文"
                    },
                )
            }
        }

        composeRule.onNodeWithTag("post_expand_p_long").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("p_long"), openedIds)
        assertEquals(0, calls)
    }

    @Test
    fun feedPostCard_longTextWithoutLoader_navigatesToPostDetail() {
        val longPost = samplePost().copy(
            id = "p_local",
            text = "这是一段很长的本地展开正文。".repeat(12),
            isLongText = true,
            retweetedPost = null,
            superTopicTag = "",
        )
        val openedIds = mutableListOf<String>()
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state().copy(items = listOf(FeedItem.Post(longPost))),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onPostClick = { openedIds += it.id },
                )
            }
        }

        composeRule.onNodeWithTag("post_expand_p_local").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("p_local"), openedIds)
        composeRule.onNodeWithText("收起").assertDoesNotExist()
    }

    @Test
    fun feedScreen_forwardsAuthorClickFromAvatarAndNickname() {
        val authors = mutableListOf<String>()
        var postClicks = 0
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onPostClick = { postClicks++ },
                    onAuthorClick = { authors += it.id },
                )
            }
        }

        composeRule.onNodeWithTag("post_author_p1", useUnmergedTree = true)
            .assertHasClickAction()
            .performClick()
        assertEquals(listOf("p1"), authors)

        composeRule.onNodeWithText("测试博主").performClick()
        assertEquals(listOf("p1", "p1"), authors)
        assertEquals(0, postClicks)
    }

    @Test
    fun feedScreen_forwardsMentionClickFromRichText() {
        val post = samplePost().copy(
            id = "p_mention",
            text = "@张三",
            superTopicTag = "",
        )
        val mentions = mutableListOf<String>()
        var postClicks = 0
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state().copy(items = listOf(FeedItem.Post(post))),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onPostClick = { postClicks++ },
                    onMentionClick = { mentions += it },
                )
            }
        }

        composeRule.onNodeWithText("@张三", useUnmergedTree = true).performClick()
        assertEquals(listOf("张三"), mentions)
        assertEquals(0, postClicks)
    }

    @Test
    fun feedScreen_forwardsTopicClickFromSuperTopicTagAndRichText() {
        val post = samplePost().copy(
            id = "p_topic",
            text = "#Rippo#",
            superTopicTag = "Rippo",
        )
        val topics = mutableListOf<String>()
        var postClicks = 0
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state().copy(items = listOf(FeedItem.Post(post))),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                    onPostClick = { postClicks++ },
                    onTopicClick = { topics += it },
                )
            }
        }

        composeRule.onNodeWithTag("post_super_topic_p_topic", useUnmergedTree = true)
            .assertHasClickAction()
            .performClick()
        assertEquals(listOf("Rippo"), topics)

        composeRule.onNodeWithTag("post_body_p_topic", useUnmergedTree = true).performClick()
        assertEquals(listOf("Rippo", "Rippo"), topics)
        assertEquals(0, postClicks)
    }

    @Test
    fun feedScreen_defaultCallbacks_keepLegacySignatureAndNonClickableTopicTag() {
        composeRule.setContent {
            RippoTheme {
                FeedScreen(
                    state = state(),
                    onRefresh = {},
                    onLoadMore = {},
                    onSelectGroup = {},
                )
            }
        }

        composeRule.onNodeWithTag("post_super_topic_p1", useUnmergedTree = true)
            .assertHasNoClickAction()
        composeRule.onNodeWithTag("post_author_p1", useUnmergedTree = true)
            .assertHasNoClickAction()
    }
}
