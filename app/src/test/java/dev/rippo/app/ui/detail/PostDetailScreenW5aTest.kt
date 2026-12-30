package dev.rippo.app.ui.detail

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.rippo.app.core.designsystem.WeiboTimeFormatter
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Wave 5A 详情页新元信息与交互：
 * 精确时间 meta line、已编辑次数、标题提示、POI、评论属地/粉丝牌、
 * ⋮ 菜单（复制微博链接 / 复制微博 ID / 微博元信息弹窗）、转发原博点击守卫。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PostDetailScreenW5aTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun samplePost() = RippoPost(
        id = "p1",
        mid = "m12345",
        mblogid = "Mw5aDetail",
        author = RippoUser(id = "u1", screenName = "详情作者", verifiedReason = "摄影博主"),
        text = "详情正文",
        createdAt = "2026-12-26T01:26:00Z",
        source = "iPhone",
        regionName = "广东",
    )

    // ---- 纯函数口径 ----

    @Test
    fun statusLinkAndStatusIdPreferMidAndFallBackToId() {
        val post = samplePost()
        assertEquals("https://m.weibo.cn/status/m12345", rippoPostStatusLink(post))
        assertEquals("m12345", rippoPostStatusId(post))

        val noMid = post.copy(mid = "")
        assertEquals("https://m.weibo.cn/status/p1", rippoPostStatusLink(noMid))
        assertEquals("p1", rippoPostStatusId(noMid))
    }

    @Test
    fun metaInfoLinesCollectAllAvailableFields() {
        val post = samplePost().copy(
            editCount = 2,
            editAt = "2026-12-27 10:30",
            author = RippoUser(id = "u1", screenName = "详情作者", verifiedReason = "摄影博主"),
        )
        val lines = rippoPostMetaInfoLines(post)

        assertEquals("mid：m12345", lines[0])
        assertEquals("mblogid：Mw5aDetail", lines[1])
        assertEquals("发布时间：${WeiboTimeFormatter.formatFullTimestamp(post.createdAt)}", lines[2])
        assertEquals("编辑次数：2 次 · 最后编辑 2026-12-27 10:30", lines[3])
        assertEquals("IP 属地：广东", lines[4])
        assertEquals("来源：iPhone", lines[5])
        assertEquals("作者认证：摄影博主", lines[6])

        // 未编辑 / 无属地 / 无来源 / 无认证时不出对应行。
        val bare = RippoPost(id = "p2", author = RippoUser(id = "u", screenName = "n"), text = "t", createdAt = "1小时前")
        val bareLines = rippoPostMetaInfoLines(bare)
        assertEquals(listOf("mid：p2", "发布时间：${WeiboTimeFormatter.formatFullTimestamp("1小时前")}"), bareLines)
        assertFalse(bareLines.any { it.startsWith("编辑次数") })
        assertFalse(bareLines.any { it.startsWith("IP 属地") })
    }

    // ---- Compose 渲染 ----

    @Test
    fun editInfoTitleHintAndPoiAreRendered() {
        val post = samplePost().copy(
            editCount = 2,
            editAt = "2026-12-27 10:30",
            titleText = "好友赞过",
            poiName = "广州塔",
        )
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(state = PostDetailUiState(post = post))
            }
        }

        composeRule.onNodeWithTag("detail_title_hint").assertTextEquals("好友赞过")
        composeRule.onNodeWithTag("detail_edit_info")
            .assertTextEquals("已编辑 2 次 · 最后编辑 2026-12-27 10:30")
        composeRule.onNodeWithTag("detail_poi").assertTextEquals("广州塔")
    }

    @Test
    fun commentRegionAndFanBadgeAreRendered() {
        val state = PostDetailUiState(
            post = samplePost(),
            comments = listOf(
                RippoComment(
                    id = "c1",
                    author = RippoUser(id = "u2", screenName = "评论员"),
                    text = "评论内容一",
                    createdAt = "2026-12-26T01:20:00Z",
                    regionName = "广东",
                    fanBadgeText = "铁粉",
                )
            )
        )
        composeRule.setContent {
            MaterialTheme { PostDetailScreen(state = state) }
        }

        composeRule.onNodeWithTag("detail_list").performScrollToNode(hasTestTag("detail_comment_c1"))
        composeRule.onNodeWithText("来自 广东", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_comment_fan_badge_c1", useUnmergedTree = true)
            .assertTextEquals("铁粉")
    }

    @Test
    fun moreMenuCopiesLinkIdAndOpensMetaDialog() {
        val copied = mutableListOf<String>()
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = samplePost()),
                    callbacks = PostDetailCallbacks(onCopyText = { copied += it })
                )
            }
        }

        composeRule.onNodeWithTag("detail_more_menu").performClick()
        composeRule.onNodeWithTag("detail_menu_copy_link").performClick()
        assertEquals("https://m.weibo.cn/status/m12345", copied.last())

        composeRule.onNodeWithTag("detail_more_menu").performClick()
        composeRule.onNodeWithTag("detail_menu_copy_id").performClick()
        assertEquals("m12345", copied.last())

        composeRule.onNodeWithTag("detail_more_menu").performClick()
        composeRule.onNodeWithTag("detail_menu_meta").performClick()
        composeRule.onNodeWithTag("detail_meta_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("IP 属地：广东", substring = true).assertIsDisplayed()
    }

    @Test
    fun navigableRepostClickInvokesOnRetweetedPostClick() {
        val origin = RippoPost(
            id = "origin1",
            author = RippoUser(id = "ou1", screenName = "原博主"),
            text = "原博正文",
            createdAt = "2026-12-26T01:20:00Z",
        )
        var clicked: String? = null
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = samplePost().copy(retweetedPost = origin)),
                    callbacks = PostDetailCallbacks(onRetweetedPostClick = { clicked = it.id })
                )
            }
        }

        composeRule.onNodeWithTag("detail_repost_text").performClick()
        assertEquals("origin1", clicked)
    }

    @Test
    fun deletedRepostIsNotNavigable() {
        val deletedOrigin = RippoPost(
            id = "origin2",
            author = RippoUser(id = "ou2", screenName = "原博主"),
            text = "已删除原博",
            createdAt = "2026-12-26T01:20:00Z",
            isDeleted = true,
        )
        var clicks = 0
        composeRule.setContent {
            MaterialTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = samplePost().copy(retweetedPost = deletedOrigin)),
                    callbacks = PostDetailCallbacks(onRetweetedPostClick = { clicks++ })
                )
            }
        }

        composeRule.onNodeWithTag("detail_repost_text").performClick()
        assertEquals(0, clicks)
        assertTrue(deletedOrigin.isDeleted)
        assertFalse(deletedOrigin.isNavigable)
    }
}
