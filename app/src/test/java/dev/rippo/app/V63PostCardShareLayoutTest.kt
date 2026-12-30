package dev.rippo.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.model.UiUser
import dev.rippo.app.core.theme.RippoAmoledThemeTokens
import dev.rippo.app.core.theme.RippoDarkThemeTokens
import dev.rippo.app.core.theme.RippoLightThemeTokens
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.components.POST_CARD_ACTION_BAR_MIN_HEIGHT
import dev.rippo.app.ui.components.POST_CARD_BANNER_HEADER_GAP
import dev.rippo.app.ui.components.POST_CARD_HEADER_BADGE_GAP
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.components.PostCardBannerKind
import dev.rippo.app.ui.components.postCardActionCountLabel
import dev.rippo.app.ui.components.postCardVipBadgeColors
import dev.rippo.app.ui.components.postCardVisibilityBanner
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

/**
 * V6.3 Item #3: Share-style breathable PostCard layout, dedicated visibility/context
 * header band with hairline divider, zero-count suppression on the 5-button action bar,
 * refined VIP/VVIP pill colors, header tap split, and Light/Dark/AMOLED token compliance.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V63PostCardShareLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun basePost(
        id: String = "v63",
        titleText: String = "",
        visibleType: Int = 0,
        isTop: Boolean = false,
        repostsCount: Int = 0,
        commentsCount: Int = 0,
        likesCount: Int = 0,
        vvip: Int = 0,
        svip: Int = 0,
    ) = RippoPost(
        id = id,
        author = RippoUser(
            id = "u1",
            screenName = "天秀bot",
            verified = true,
            verifiedType = 0,
            verifiedTypeExt = 1,
            mbType = 12,
            mbRank = 6,
            svip = svip,
            vvip = vvip,
        ),
        text = "居然还有，咖啡续上了",
        createdAt = "12分钟前",
        source = "",
        regionName = "四川",
        titleText = titleText,
        visibleType = visibleType,
        isTop = isTop,
        repostsCount = repostsCount,
        commentsCount = commentsCount,
        likesCount = likesCount,
    )

    // ---- Pure helper contract ----

    @Test
    fun visibilityBanner_resolvesTitleVisibilityAndPinnedKinds() {
        val followers = postCardVisibilityBanner(titleText = "仅粉丝可见", visibleType = 0, isTop = false)
        assertNotNull(followers)
        assertEquals("仅粉丝可见", followers?.label)
        assertEquals(PostCardBannerKind.FOLLOWERS_ONLY, followers?.kind)
        assertTrue(followers!!.isTitleHint)

        val friends = postCardVisibilityBanner(titleText = "好友圈可见", visibleType = 0, isTop = false)
        assertEquals(PostCardBannerKind.FRIENDS_CIRCLE, friends?.kind)

        val selfOnly = postCardVisibilityBanner(titleText = "仅自己可见", visibleType = 0, isTop = false)
        assertEquals(PostCardBannerKind.SELF_ONLY, selfOnly?.kind)

        val pinnedTitle = postCardVisibilityBanner(titleText = "置顶", visibleType = 0, isTop = true)
        assertEquals("置顶", pinnedTitle?.label)
        assertEquals(PostCardBannerKind.PINNED, pinnedTitle?.kind)
        assertFalse(pinnedTitle!!.isTitleHint)

        val pinnedFlag = postCardVisibilityBanner(titleText = "", visibleType = 0, isTop = true)
        assertEquals("置顶", pinnedFlag?.label)
        assertEquals(PostCardBannerKind.PINNED, pinnedFlag?.kind)
        assertFalse(pinnedFlag!!.isTitleHint)

        assertEquals("仅自己可见", postCardVisibilityBanner("", visibleType = 1, isTop = false)?.label)
        assertEquals("好友圈可见", postCardVisibilityBanner("", visibleType = 2, isTop = false)?.label)
        assertEquals("好友圈可见", postCardVisibilityBanner("", visibleType = 6, isTop = false)?.label)
        assertEquals("仅粉丝可见", postCardVisibilityBanner("", visibleType = 10, isTop = false)?.label)
        assertNull(postCardVisibilityBanner("", visibleType = 0, isTop = false))
    }

    @Test
    fun actionCountLabel_suppressesZeroAndFormatsPositive() {
        assertNull(postCardActionCountLabel(0))
        assertNull(postCardActionCountLabel(-3))
        assertEquals("2", postCardActionCountLabel(2))
        assertEquals("9999", postCardActionCountLabel(9999))
        assertEquals("1万", postCardActionCountLabel(10_000))
    }

    // ---- Visibility / Context Header Band ----

    @Test
    fun followersOnlyBanner_rendersOwnStripWithDividerAndBreathingGapAboveAvatar() {
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                PostCard(post = basePost(titleText = "仅粉丝可见", vvip = 1))
            }
        }

        val bannerNode = composeRule.onNodeWithTag("post_visibility_banner_v63", useUnmergedTree = true)
        val dividerNode = composeRule.onNodeWithTag("post_visibility_divider_v63", useUnmergedTree = true)
        val avatarNode = composeRule.onNodeWithTag("post_author_v63", useUnmergedTree = true)

        bannerNode.assertIsDisplayed()
        dividerNode.assertIsDisplayed()
        composeRule.onNodeWithTag("post_title_hint_v63", useUnmergedTree = true)
            .assertTextEquals("仅粉丝可见")

        val bannerBounds = bannerNode.getUnclippedBoundsInRoot()
        val dividerBounds = dividerNode.getUnclippedBoundsInRoot()
        val avatarBounds = avatarNode.getUnclippedBoundsInRoot()

        assertTrue(
            "Divider top (${dividerBounds.top}) must sit below banner bottom (${bannerBounds.bottom})",
            dividerBounds.top >= bannerBounds.bottom - 0.5.dp,
        )
        assertTrue(
            "Avatar top (${avatarBounds.top}) must have breathing gap below divider bottom (${dividerBounds.bottom})",
            avatarBounds.top - dividerBounds.bottom >= POST_CARD_BANNER_HEADER_GAP - 0.5.dp,
        )
    }

    @Test
    fun friendsCircleAndPinnedBanners_renderInDedicatedHeaderBand() {
        composeRule.setContent {
            RippoTheme {
                Column {
                    PostCard(post = basePost(id = "friends", titleText = "好友圈可见"))
                    PostCard(post = basePost(id = "pinned", titleText = "置顶", isTop = true))
                }
            }
        }

        composeRule.onNodeWithTag("post_visibility_banner_friends", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("post_visibility_divider_friends", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("post_title_hint_friends", useUnmergedTree = true)
            .assertTextEquals("好友圈可见")

        composeRule.onNodeWithTag("post_visibility_banner_pinned", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("post_visibility_divider_pinned", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("post_title_hint_pinned", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun noVisibilityOrPinLabel_hidesBannerAndDivider() {
        composeRule.setContent {
            RippoTheme {
                PostCard(post = basePost(id = "plain"))
            }
        }

        composeRule.onNodeWithTag("post_visibility_banner_plain", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_visibility_divider_plain", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_title_hint_plain", useUnmergedTree = true).assertDoesNotExist()
    }

    // ---- Zero-count suppression & action bar ergonomics ----

    @Test
    fun actionBar_suppressesZeroCounts_showsPositiveCounts_andMeetsTouchHeight() {
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = basePost(
                        id = "counts",
                        repostsCount = 0,
                        commentsCount = 0,
                        likesCount = 2,
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("action_repost_counts", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("action_comment_counts", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("action_like_counts", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("action_bookmark_counts", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("action_more_counts", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithText("0", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("2", useUnmergedTree = true).assertIsDisplayed()

        val actionHeight = composeRule.onNodeWithTag("action_repost_counts", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().height
        assertTrue(
            "Action item touch height ($actionHeight) should be >= $POST_CARD_ACTION_BAR_MIN_HEIGHT",
            actionHeight >= POST_CARD_ACTION_BAR_MIN_HEIGHT - 0.5.dp,
        )
    }

    @Test
    fun actionBar_optimisticLikeFromZero_togglesCountVisibility() {
        composeRule.setContent {
            RippoTheme {
                PostCard(post = basePost(id = "zero_like", likesCount = 0))
            }
        }

        composeRule.onNodeWithText("0", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("1", useUnmergedTree = true).assertDoesNotExist()

        composeRule.onNodeWithTag("action_like_zero_like").performClick()
        composeRule.onNodeWithText("1", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("action_like_zero_like").performClick()
        composeRule.onNodeWithText("1", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("0", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun uiPostCompat_suppressesZeroCountDigitsOnLegacyLabels() {
        val post = UiPost(
            id = "legacy",
            author = UiUser(id = "u1", screenName = "兼容作者"),
            text = "兼容模式零计数测试",
            createdAt = "刚刚",
            repostsCount = 0,
            commentsCount = 3,
            likesCount = 0,
        )
        composeRule.setContent {
            RippoTheme {
                PostCard(post = post)
            }
        }

        composeRule.onNodeWithText("转发", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("转发 0", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("评论 3", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("赞", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("赞 0", useUnmergedTree = true).assertDoesNotExist()
    }

    // ---- Header tap split & badge spacing ----

    @Test
    fun headerTapSplit_andBadgeBreathingRoom_preservedWithVisibilityBanner() {
        var authorClicks = 0
        var postClicks = 0
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = basePost(id = "tap", titleText = "仅粉丝可见", vvip = 1),
                    onAuthorClick = { authorClicks++ },
                    onPostClick = { postClicks++ },
                )
            }
        }

        val nameBounds = composeRule.onNodeWithTag("post_author_name_tap", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val verifiedBounds = composeRule.onNodeWithTag("post_verified_badge_tap", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Inline V should have breathing room after nickname",
            verifiedBounds.left - nameBounds.right >= POST_CARD_HEADER_BADGE_GAP - 0.5.dp,
        )

        composeRule.onNodeWithTag("post_author_tap", useUnmergedTree = true)
            .assertHasClickAction()
            .performClick()
        assertEquals(1, authorClicks)
        assertEquals(0, postClicks)

        composeRule.onNodeWithTag("post_author_name_tap", useUnmergedTree = true)
            .assertHasClickAction()
            .performClick()
        assertEquals(2, authorClicks)
        assertEquals(0, postClicks)

        composeRule.onNodeWithTag("post_meta_tap", useUnmergedTree = true)
            .assertHasNoClickAction()
            .performClick()
        assertEquals(2, authorClicks)
        assertEquals(1, postClicks)

        composeRule.onNodeWithTag("post_visibility_banner_tap", useUnmergedTree = true)
            .assertHasNoClickAction()
            .performClick()
        assertEquals(2, authorClicks)
        assertEquals(2, postClicks)
    }

    // ---- Light / Dark / AMOLED token compliance ----

    @Test
    fun vipBadgeColors_andThemeTokens_avoidPurpleAndKeepSoftBordersAcrossModes() {
        val allBadges = listOf("VVIP", "SVIP", "VIP").flatMap { label ->
            listOf(
                postCardVipBadgeColors(label, isDark = false),
                postCardVipBadgeColors(label, isDark = true),
            )
        }
        allBadges.forEach { palette ->
            assertNotPurple("vip badge bg", palette.background)
            assertNotPurple("vip badge border", palette.border)
            assertNotPurple("vip badge fg", palette.foreground)
        }
        listOf(RippoLightThemeTokens, RippoDarkThemeTokens, RippoAmoledThemeTokens).forEach { tokens ->
            assertNotPurple("textSecondary", tokens.textSecondary)
            assertNotPurple("hairline", tokens.hairline)
        }

        composeRule.setContent {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                listOf(UiThemeMode.LIGHT, UiThemeMode.DARK, UiThemeMode.AMOLED_BLACK).forEachIndexed { idx, mode ->
                    RippoTheme(themeMode = mode) {
                        PostCard(post = basePost(id = "mode_$idx", titleText = "仅粉丝可见", vvip = 1, svip = 1))
                    }
                }
            }
        }
        (0..2).forEach { idx ->
            val id = "mode_$idx"
            composeRule.onNodeWithTag("post_visibility_banner_$id", useUnmergedTree = true)
                .performScrollTo()
                .assertIsDisplayed()
            composeRule.onNodeWithTag("post_visibility_divider_$id", useUnmergedTree = true)
                .performScrollTo()
                .assertIsDisplayed()
            val vipHeight = composeRule.onNodeWithTag("post_vip_badge_$id", useUnmergedTree = true)
                .getUnclippedBoundsInRoot().height
            assertTrue("VIP badge height ($vipHeight) should be <= 14.5dp", vipHeight <= 14.5.dp)
        }
    }

    private fun assertNotPurple(name: String, color: Color) {
        val isM3Purple = color.blue > color.green + 0.12f && color.red > color.green + 0.04f
        assertFalse("$name ($color) must not leak Material3 purple", isM3Purple)
    }
}
