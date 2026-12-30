package dev.rippo.app.ui.components

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.rippo.app.core.designsystem.WeiboTimeFormatter
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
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
 * Wave 5A-2 PostCard 新元信息渲染：
 * 头栏第二行 postCardSubLine（时间 + 来源）/ HEADER_SUBLINE 时间的 属地 格式、底栏上方 post_footer_meta、
 * VIP 胶囊（post_vip_badge）、置顶胶囊（post_top_chip）、标题提示（post_title_hint）、
 * POI 芯片（post_poi）、作者备注名与 W5A-1 已删除原博导航守卫。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PostCardW5aMetaTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePost() = RippoPost(
        id = "p1",
        author = RippoUser(id = "u1", screenName = "测试博主", verified = true),
        text = "正文内容",
        createdAt = "5分钟前",
        source = "微博",
    )

    private fun metaPost() = samplePost().copy(
        author = RippoUser(
            id = "u1",
            screenName = "测试博主",
            verified = true,
            remark = "老友",
            mbType = 12,
            mbRank = 6,
            svip = 1,
        ),
        isTop = true,
        titleText = "好友赞过",
        poiName = "广州塔",
        poiUrl = "https://m.weibo.cn/poi/1",
        regionName = "广东",
        isEdited = true,
        editCount = 2,
    )

    // ---- 纯函数口径 ----

    @Test
    fun subLine_onlyTimeAndSourceTail() {
        assertEquals("5分钟前  来自 微博", postCardSubLine("5分钟前", "微博"))
        assertEquals("5分钟前", postCardSubLine("5分钟前", "微博", showSourceTail = false))
        assertEquals("5分钟前", postCardSubLine("5分钟前", ""))
        assertEquals("5分钟前  来自 iPhone", postCardSubLine("5分钟前", "来自 iPhone"))

        val iso = "2026-12-26T01:26:00Z"
        val expectedTime = WeiboTimeFormatter.format(iso, showAbsoluteTime = true)
        assertEquals("$expectedTime  来自 iPhone", postCardSubLine(iso, "iPhone", showAbsoluteTime = true))
        assertFalse(postCardSubLine(iso, "iPhone").startsWith("刚刚"))
    }

    @Test
    fun footerMetaLine_rendersRegionAndEditedOnly() {
        assertEquals("上海 · 已编辑", postCardFooterMetaLine("上海", true))
        assertEquals("上海", postCardFooterMetaLine("上海", false))
        assertEquals("已编辑", postCardFooterMetaLine("", true))
        assertEquals("", postCardFooterMetaLine("", false))
        assertEquals("广东", postCardFooterMetaLine("发布于 广东", false))
        assertEquals("广东", postCardFooterMetaLine("IP 属地：广东", false))
        assertEquals("广东 · 广州塔 · 已编辑", postCardFooterMetaLine("广东", true, "广州塔"))
    }

    @Test
    fun vipBadge_onlyWhenMbTypeAboveTwoAndRankPositive() {
        assertNull(postCardVipBadge(mbType = 2, mbRank = 6))
        assertNull(postCardVipBadge(mbType = 12, mbRank = 0))
        assertEquals("VIP", postCardVipBadge(mbType = 12, mbRank = 6))
        assertEquals("SVIP", postCardVipBadge(mbType = 12, mbRank = 6, svip = 1))
        assertEquals("VVIP", postCardVipBadge(mbType = 12, mbRank = 6, svip = 1, vvip = 1))
    }

    // ---- Compose 渲染 ----

    @Test
    fun rendersRemarkVipTopChipTitleHintPoiFooterAndSubLine() {
        var clickedLink: String? = null
        composeRule.setContent {
            RippoTheme {
                PostCard(post = metaPost(), onLinkClick = { clickedLink = it })
            }
        }

        composeRule.onNodeWithTag("post_author_name_p1", useUnmergedTree = true).assertTextEquals("老友")
        composeRule.onNodeWithTag("post_vip_badge_p1", useUnmergedTree = true).assertTextEquals("SVIP")
        composeRule.onNodeWithTag("post_top_chip_p1", useUnmergedTree = true).assertTextEquals("置顶")
        composeRule.onNodeWithTag("post_edited_chip_p1", useUnmergedTree = true).assertTextEquals("已编辑")
        composeRule.onNodeWithTag("post_title_hint_p1", useUnmergedTree = true).assertTextEquals("好友赞过")
        composeRule.onNodeWithTag("post_poi_p1", useUnmergedTree = true).assertTextEquals("广州塔")
        composeRule.onNodeWithTag("post_footer_meta_p1", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_meta_p1", useUnmergedTree = true)
            .assertTextEquals("5分钟前 · 广东 · 来自 微博")

        composeRule.onNodeWithTag("post_poi_p1", useUnmergedTree = true).performClick()
        assertEquals("https://m.weibo.cn/poi/1", clickedLink)
    }

    @Test
    fun pinnedTitleTextIsNotRenderedAsTitleHintAndLowTierHasNoVipBadge() {
        val post = samplePost().copy(
            isTop = true,
            titleText = "置顶",
            author = RippoUser(id = "u1", screenName = "测试博主", mbType = 2, mbRank = 10),
        )
        composeRule.setContent {
            RippoTheme { PostCard(post = post) }
        }

        composeRule.onNodeWithTag("post_top_chip_p1", useUnmergedTree = true).assertTextEquals("置顶")
        composeRule.onNodeWithTag("post_title_hint_p1", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_vip_badge_p1", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun footerMetaAndTopChipAbsentWhenNoRegionNoEditAndNotTop() {
        composeRule.setContent {
            RippoTheme { PostCard(post = samplePost()) }
        }

        composeRule.onNodeWithTag("post_footer_meta_p1", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_edited_chip_p1", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_top_chip_p1", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_poi_p1", useUnmergedTree = true).assertDoesNotExist()
    }

    // ---- W5A-1：已删除原博 / 空作者原博的导航守卫 ----

    @Test
    fun navigableRetweetBlockInvokesOnRetweetedPostClick() {
        val post = samplePost().copy(
            id = "p_nav",
            retweetedPost = RippoPost(
                id = "origin1",
                author = RippoUser(id = "ou1", screenName = "原博主"),
                text = "原博正文",
                createdAt = "10分钟前",
            ),
        )
        var clicked: String? = null
        composeRule.setContent {
            RippoTheme {
                PostCard(post = post, onRetweetedPostClick = { clicked = it.id })
            }
        }

        composeRule.onNodeWithTag("repost_block_origin1", useUnmergedTree = true)
            .assertHasClickAction()
            .performClick()
        assertEquals("origin1", clicked)
    }

    @Test
    fun deletedRetweetBlockIsNotClickable() {
        val deletedOrigin = RippoPost(
            id = "origin2",
            author = RippoUser(id = "ou2", screenName = "已删作者"),
            text = "已删除原博正文",
            createdAt = "10分钟前",
            isDeleted = true,
        )
        val post = samplePost().copy(id = "p_del", retweetedPost = deletedOrigin)
        var clicked = 0
        composeRule.setContent {
            RippoTheme {
                PostCard(post = post, onRetweetedPostClick = { clicked++ })
            }
        }

        composeRule.onNodeWithTag("repost_block_origin2", useUnmergedTree = true).assertHasNoClickAction()
        composeRule.onNodeWithTag("repost_block_origin2", useUnmergedTree = true).performClick()
        assertEquals(0, clicked)
    }

    @Test
    fun blankOriginScreenNameDropsAtPrefix() {
        // 空昵称原博不再拼出无主「@：」前缀。
        val blankAuthorPost = samplePost().copy(
            id = "p_blank",
            retweetedPost = RippoPost(
                id = "origin3",
                author = RippoUser(id = "ou3", screenName = ""),
                text = "无昵称原博",
                createdAt = "10分钟前",
            ),
        )
        composeRule.setContent {
            RippoTheme { PostCard(post = blankAuthorPost) }
        }
        composeRule.onNodeWithText("@：", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("无昵称原博", substring = true).assertIsDisplayed()
    }
}
