package dev.rippo.app.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.rippo.app.core.designsystem.RIPPO_MEDIA_NIGHT_DIM_SCALE
import dev.rippo.app.core.designsystem.rippoMediaNightColorFilter
import dev.rippo.app.core.designsystem.rippoMediaResolvedThumbnailUrl
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.feed.feedShouldLoadMore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * Wave 5D/5E PostCard、RippoMediaGrid 与 FeedScreen 预读行为单测。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PostCardWave5StyleTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePost() = RippoPost(
        id = "w5",
        author = RippoUser(
            id = "u1",
            screenName = "样式测试博主",
            verified = true,
            mbType = 12,
            mbRank = 6,
            svip = 1,
        ),
        text = "测试卡片样式与阅读习惯开关",
        createdAt = "3分钟前",
        source = "微博",
        regionName = "上海",
        isEdited = true,
        likesCount = 10,
    )

    @Test
    fun postCardStyle_cardVsFlatTagsAndDivider() {
        composeRule.setContent {
            RippoTheme {
                PostCard(post = samplePost(), postCardStyle = true)
            }
        }
        composeRule.onNodeWithTag("post_card_style_card_w5", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("post_card_style_flat_w5", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_card_divider_w5", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun postCardStyle_flatModeShowsFlatContainerAndDivider() {
        composeRule.setContent {
            RippoTheme {
                PostCard(post = samplePost(), postCardStyle = false)
            }
        }
        composeRule.onNodeWithTag("post_card_style_flat_w5", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("post_card_style_card_w5", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_card_divider_w5", useUnmergedTree = true).assertExists()
    }

    @Test
    fun showPostActionButtons_falseHidesActionBarButKeepsLocationMeta() {
        composeRule.setContent {
            RippoTheme {
                PostCard(post = samplePost(), showPostActionButtons = false)
            }
        }
        composeRule.onNodeWithTag("action_repost_w5", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("action_comment_w5", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("action_like_w5", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("action_bookmark_w5", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("action_more_w5", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_meta_w5", useUnmergedTree = true)
            .assertTextEquals("3分钟前 · 上海 · 来自 微博")
        composeRule.onNodeWithTag("post_footer_meta_w5", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun showPostFavoriteButton_togglesBookmarkActionVisibility() {
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = samplePost(),
                    showPostActionButtons = true,
                    showPostFavoriteButton = false,
                )
            }
        }
        composeRule.onNodeWithTag("action_like_w5", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("action_bookmark_w5", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun showPostNameIcons_falseHidesVipBadge() {
        composeRule.setContent {
            RippoTheme {
                PostCard(post = samplePost(), showPostNameIcons = false)
            }
        }
        composeRule.onNodeWithTag("post_verified_badge_w5", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_vip_badge_w5", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun likeByLongPress_guardsSingleTapAndTriggersOnLongClick() {
        assertTrue(postCardShouldTriggerLikeOnClick(likeByLongPress = false))
        assertFalse(postCardShouldTriggerLikeOnClick(likeByLongPress = true))

        var likes = 0
        var hints = 0
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = samplePost(),
                    likeByLongPress = true,
                    onLikeClick = { likes++ },
                    onLikeLongPressHint = { hints++ },
                )
            }
        }
        composeRule.onNodeWithTag("action_like_w5", useUnmergedTree = true).performClick()
        assertEquals(0, likes)
        assertEquals(1, hints)
        composeRule.onNodeWithText("10").assertIsDisplayed()

        composeRule.onNodeWithTag("action_like_w5", useUnmergedTree = true).performTouchInput {
            longClick()
        }
        composeRule.waitForIdle()
        assertEquals(1, likes)
        composeRule.onNodeWithText("11").assertIsDisplayed()
    }

    @Test
    fun likeByLongPress_withoutCustomHintShowsToast() {
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = samplePost(),
                    likeByLongPress = true,
                )
            }
        }
        composeRule.onNodeWithTag("action_like_w5", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(POST_CARD_LIKE_LONG_PRESS_HINT, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun previewHotComments_rendersUpToTwoLinesWhenEnabled() {
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = samplePost(),
                    previewHotComments = true,
                    hotCommentPreviews = listOf("热评一", "热评二", "热评三"),
                )
            }
        }
        composeRule.onNodeWithTag("post_hot_comments_w5", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("热评一").assertIsDisplayed()
        composeRule.onNodeWithText("热评二").assertIsDisplayed()
        composeRule.onNodeWithText("热评三").assertDoesNotExist()
    }

    @Test
    fun mediaHelpers_nightDimmingAndQualityUrlRewrite() {
        assertNull(rippoMediaNightColorFilter(imageAdaptNightMode = false, isDark = true))
        assertNull(rippoMediaNightColorFilter(imageAdaptNightMode = true, isDark = false))
        assertNotNull(rippoMediaNightColorFilter(imageAdaptNightMode = true, isDark = true))
        assertEquals(0.78f, RIPPO_MEDIA_NIGHT_DIM_SCALE, 0.0001f)

        val src = "https://wx1.sinaimg.cn/mw690/abc123.jpg"
        assertEquals(src, rippoMediaResolvedThumbnailUrl(src, "AUTO"))
        assertEquals("https://wx1.sinaimg.cn/orj360/abc123.jpg", rippoMediaResolvedThumbnailUrl(src, "SAVER"))
        assertEquals("https://wx1.sinaimg.cn/large/abc123.jpg", rippoMediaResolvedThumbnailUrl(src, "ORIGINAL"))
    }

    @Test
    fun feedShouldLoadMore_respectsPreloadEnabledAndThreshold() {
        assertFalse(feedShouldLoadMore(lastVisibleIndex = -1, totalItemsCount = 20, preloadEnabled = true, preloadThreshold = 5))
        assertTrue(feedShouldLoadMore(lastVisibleIndex = 15, totalItemsCount = 20, preloadEnabled = true, preloadThreshold = 5))
        assertFalse(feedShouldLoadMore(lastVisibleIndex = 14, totalItemsCount = 20, preloadEnabled = true, preloadThreshold = 5))
        // threshold < 1 coerced to 1
        assertTrue(feedShouldLoadMore(lastVisibleIndex = 19, totalItemsCount = 20, preloadEnabled = true, preloadThreshold = 0))
        assertFalse(feedShouldLoadMore(lastVisibleIndex = 18, totalItemsCount = 20, preloadEnabled = true, preloadThreshold = 0))
        // preloadEnabled = false falls back to bottom offset 2
        assertFalse(feedShouldLoadMore(lastVisibleIndex = 15, totalItemsCount = 20, preloadEnabled = false, preloadThreshold = 5))
        assertTrue(feedShouldLoadMore(lastVisibleIndex = 18, totalItemsCount = 20, preloadEnabled = false, preloadThreshold = 5))
    }
}
