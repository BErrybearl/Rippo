package dev.rippo.app.ui.components

import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.core.theme.densityTokensFor
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V5 Wave 6C：Share 风格全宽 5 按钮底栏、微缩 VIP 角标、IP 属地三档位置与无定位 Emoji 残留守卫。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Wave6CPostCardStyleTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun locationPost() = RippoPost(
        id = "w6c",
        author = RippoUser(
            id = "u1",
            screenName = "属地测试博主",
            verified = true,
            mbType = 12,
            mbRank = 6,
            svip = 1,
        ),
        text = "Wave 6C 卡片属地与底栏测试正文",
        createdAt = "5分钟前",
        source = "微博",
        regionName = "上海",
        isEdited = true,
        poiName = "广州塔",
        poiUrl = "https://m.weibo.cn/poi/1",
        likesCount = 10,
    )

    // ---- IP 属地三档 ----

    @Test
    fun ipLocationPosition_defaultsToHeaderSubline_regionInHeaderNotBottomBar() {
        composeRule.setContent { RippoTheme { PostCard(post = locationPost()) } }

        composeRule.onNodeWithTag("post_meta_w6c", useUnmergedTree = true)
            .assertTextEquals("5分钟前 · 上海 · 来自 微博")
        composeRule.onNodeWithTag("post_footer_meta_w6c", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_poi_w6c", useUnmergedTree = true).assertTextEquals("广州塔")
        composeRule.onNodeWithTag("post_edited_chip_w6c", useUnmergedTree = true).assertTextEquals("已编辑")
    }

    @Test
    fun ipLocationPosition_footerAbove_showsIndependentMetaRowWithPoiAndEdited() {
        composeRule.setContent {
            RippoTheme {
                PostCard(post = locationPost(), ipLocationPosition = IpLocationPosition.FOOTER_ABOVE)
            }
        }

        composeRule.onNodeWithTag("post_meta_w6c", useUnmergedTree = true)
            .assertTextEquals("5分钟前  来自 微博")
        composeRule.onNodeWithTag("post_footer_meta_w6c", useUnmergedTree = true)
            .assertTextEquals("上海 · 广州塔 · 已编辑")
        composeRule.onNodeWithTag("post_poi_w6c", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("post_edited_chip_w6c", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("广州塔", substring = true).assertIsDisplayed()
    }

    @Test
    fun ipLocationPosition_hidden_hidesRegion() {
        composeRule.setContent {
            RippoTheme {
                PostCard(post = locationPost(), ipLocationPosition = IpLocationPosition.HIDDEN)
            }
        }

        composeRule.onNodeWithTag("post_meta_w6c", useUnmergedTree = true)
            .assertTextEquals("5分钟前  来自 微博")
        composeRule.onNodeWithTag("post_footer_meta_w6c", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("上海", substring = true).assertDoesNotExist()
        // HIDDEN 只隐藏属地，POI 仍是独立的普通 POI 芯片。
        composeRule.onNodeWithTag("post_poi_w6c", useUnmergedTree = true).assertTextEquals("广州塔")
    }

    @Test
    fun headerLocationSubLine_ordersRegionBeforeSourceTail_andNormalizesPrefixes() {
        assertEquals("5分钟前 · 上海 · 来自 微博", postCardHeaderLocationSubLine("5分钟前", "微博", "上海"))
        assertEquals("5分钟前 · 上海", postCardHeaderLocationSubLine("5分钟前", "微博", "上海", showSourceTail = false))
        assertEquals("上海", postCardRegionLabel("发布于 上海"))
        assertEquals("广东", postCardRegionLabel("IP 属地：广东"))
        // 单行末尾截断时先丢来源尾巴：属地必须排在来源前。
        val line = postCardHeaderLocationSubLine("5分钟前", "超长设备名", "上海")
        assertTrue(line.indexOf("上海") < line.indexOf("来自 超长设备名"))
    }

    // ---- Share 风格全宽底栏 ----

    @Test
    fun actionBar_weightsAreFiveEqual_orFourEqualWithoutFavorite() {
        assertEquals(listOf(1f, 1f, 1f, 1f, 1f), postCardActionBarItemWeights(true))
        assertEquals(listOf(1f, 1f, 1f, 1f), postCardActionBarItemWeights(false))

        composeRule.setContent { RippoTheme { PostCard(post = locationPost()) } }
        val fiveTags = listOf(
            "action_repost_w6c",
            "action_comment_w6c",
            "action_like_w6c",
            "action_bookmark_w6c",
            "action_more_w6c",
        )
        val fiveWidths = fiveTags.map {
            composeRule.onNodeWithTag(it, useUnmergedTree = true).getUnclippedBoundsInRoot().width.value
        }
        assertTrue("5 个操作项的宽度应一致：$fiveWidths", fiveWidths.all { abs(it - fiveWidths.first()) <= 1.5f })
    }

    @Test
    fun actionBar_withoutFavorite_hasFourEqualItemsAndNoBookmark() {
        composeRule.setContent {
            RippoTheme { PostCard(post = locationPost(), showPostFavoriteButton = false) }
        }
        composeRule.onNodeWithTag("action_bookmark_w6c", useUnmergedTree = true).assertDoesNotExist()
        val fourTags = listOf(
            "action_repost_w6c",
            "action_comment_w6c",
            "action_like_w6c",
            "action_more_w6c",
        )
        val fourWidths = fourTags.map {
            composeRule.onNodeWithTag(it, useUnmergedTree = true).getUnclippedBoundsInRoot().width.value
        }
        assertTrue("4 个操作项的宽度应一致：$fourWidths", fourWidths.all { abs(it - fourWidths.first()) <= 1.5f })
    }

    @Test
    fun actionBar_specConstants_areShareGrade() {
        assertEquals(16.5f, POST_CARD_ACTION_ICON_SIZE.value, 0f)
        assertEquals(12f, POST_CARD_ACTION_COUNT_FONT_SIZE.value, 0f)
        assertEquals(4f, POST_CARD_ACTION_ICON_TEXT_GAP.value, 0f)
        assertEquals(36f, densityTokensFor(UiDensityMode.STANDARD).actionBarHeight.value, 0f)
        assertEquals(36f, densityTokensFor(UiDensityMode.COMPACT).actionBarHeight.value, 0f)
        assertEquals(40f, POST_CARD_AVATAR_SIZE_COMPACT.value, 0f)
        assertEquals(42f, POST_CARD_AVATAR_SIZE_STANDARD.value, 0f)
        assertEquals(2f, POST_CARD_AUTHOR_META_GAP.value, 0f)
        assertEquals(8f, POST_CARD_META_BODY_GAP.value, 0f)
        assertEquals(8f, POST_CARD_BODY_MEDIA_GAP.value, 0f)
        assertEquals(6f, POST_CARD_RETWEET_ACTION_GAP.value, 0f)
    }

    // ---- 微缩 VIP / 置顶 / 已编辑角标 ----

    @Test
    fun vipBadge_usesCompactNineSpFourteenDpSpec() {
        assertEquals(9f, POST_CARD_VIP_BADGE_FONT_SIZE.value, 0f)
        assertEquals(14f, POST_CARD_VIP_BADGE_MAX_HEIGHT.value, 0f)
        assertEquals(4f, POST_CARD_VIP_BADGE_CORNER_RADIUS.value, 0f)
        assertEquals(3.5f, POST_CARD_VIP_BADGE_HORIZONTAL_PADDING.value, 0f)
        assertEquals(0.5f, POST_CARD_VIP_BADGE_VERTICAL_PADDING.value, 0f)
        assertEquals(10f, POST_CARD_TAG_FONT_SIZE.value, 0f)
        assertEquals(4f, POST_CARD_TAG_CORNER_RADIUS.value, 0f)

        composeRule.setContent { RippoTheme { PostCard(post = locationPost()) } }
        val badgeHeight = composeRule.onNodeWithTag("post_vip_badge_w6c", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().height.value
        assertTrue("VIP 徽标高度应 ≤ 14dp（实际 $badgeHeight）", badgeHeight <= 14.5f)
        composeRule.onNodeWithTag("post_vip_badge_w6c", useUnmergedTree = true).assertTextEquals("SVIP")
    }

    // ---- LocationPin 与去 Emoji ----

    @Test
    fun locationPin_isSingleColourVectorWithNonEmptyPath() {
        val paths = RippoIcons.LocationPin.root.filterIsInstance<VectorPath>()
        assertTrue(paths.isNotEmpty())
        assertTrue(paths.any { it.pathData.isNotEmpty() })
    }

    @Test
    fun mainSourcesContainNoPinEmoji() {
        val banned = String(Character.toChars(0x1F4CD))
        val files = mainSourceFiles()
        assertTrue("应能找到 app/src/main 源码", files.isNotEmpty())
        files.forEach { file ->
            assertFalse(
                "源码不得残留字符 Emoji：${file.name}",
                file.readText(Charsets.UTF_8).contains(banned),
            )
        }
        val postCard = File(mainSourceDir(), "dev/rippo/app/ui/components/PostCard.kt").readText()
        val detail = File(mainSourceDir(), "dev/rippo/app/ui/detail/PostDetailScreen.kt").readText()
        assertTrue(postCard.contains("RippoIcons.LocationPin"))
        assertTrue(detail.contains("RippoIcons.LocationPin"))
        assertTrue(postCard.contains("fontFeatureSettings = \"tnum\""))
    }

    private fun mainSourceFiles(): List<File> =
        mainSourceDir().walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private fun mainSourceDir(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val appPath = File(dir, "app/src/main/java")
            if (appPath.isDirectory) return appPath
            val modulePath = File(dir, "src/main/java")
            if (modulePath.isDirectory) return modulePath
            dir = dir.parentFile ?: return@repeat
        }
        error("找不到 app/src/main/java，user.dir=${System.getProperty("user.dir")}")
    }
}
