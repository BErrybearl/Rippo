package dev.rippo.app.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.navigation.resolveMediaOpenTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * P1-2：RippoMediaGrid 列表超过 9 图折叠为 9 格 + "+N" 角标。
 *
 * 覆盖纯函数边界（0/1/9/10/12）、12 图只画 9 格并显示 "+3"、9 图不显示角标、
 * 第 9 格点击仍回调 index=8 且完整 12 条原图与真实序号可继续交给 ImageViewerScreen。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RippoMediaGridFoldTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun imageMedias(count: Int): List<RippoMedia> = (1..count).map { index ->
        RippoMedia(
            id = "m$index",
            type = MediaType.IMAGE,
            thumbnailUrl = "",
            originalUrl = "",
            width = 100,
            height = 100,
        )
    }

    @Test
    fun visibleCount_foldsOnlyAboveNine() {
        assertEquals(0, rippoMediaGridVisibleCount(0))
        assertEquals(1, rippoMediaGridVisibleCount(1))
        assertEquals(9, rippoMediaGridVisibleCount(9))
        assertEquals(9, rippoMediaGridVisibleCount(10))
        assertEquals(9, rippoMediaGridVisibleCount(12))
        assertEquals(0, rippoMediaGridVisibleCount(-1))
    }

    @Test
    fun overflowCount_andBadgeLabel_boundaries() {
        assertEquals(0, rippoMediaOverflowCount(0))
        assertEquals(0, rippoMediaOverflowCount(1))
        assertEquals(0, rippoMediaOverflowCount(9))
        assertEquals(1, rippoMediaOverflowCount(10))
        assertEquals(3, rippoMediaOverflowCount(12))
        assertEquals(0, rippoMediaOverflowCount(-1))

        assertNull(rippoMediaFoldBadgeLabel(0))
        assertNull(rippoMediaFoldBadgeLabel(1))
        assertNull(rippoMediaFoldBadgeLabel(9))
        assertEquals("+1", rippoMediaFoldBadgeLabel(10))
        assertEquals("+3", rippoMediaFoldBadgeLabel(12))
    }

    @Test
    fun twelveImages_rendersNineCells_andShowsPlusThreeBadge() {
        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    RippoMediaGrid(media = imageMedias(12), onMediaClick = { _, _ -> })
                }
            }
        }
        assertEquals(9, composeRule.onAllNodes(hasClickAction()).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("rippo_media_cell_0", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("rippo_media_cell_8", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("rippo_media_cell_9", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("rippo_media_fold_badge", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("+3")
    }

    @Test
    fun nineImages_hasNoFoldBadge() {
        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    RippoMediaGrid(media = imageMedias(9), onMediaClick = { _, _ -> })
                }
            }
        }
        assertEquals(9, composeRule.onAllNodes(hasClickAction()).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("rippo_media_cell_8", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("rippo_media_fold_badge", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun clickingNinthCell_callsIndexEight_andKeepsFullTwelveItemListReachable() {
        val media = imageMedias(12)
        var clicked: RippoMedia? = null
        var clickedIndex = -1
        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    RippoMediaGrid(
                        media = media,
                        onMediaClick = { item, index ->
                            clicked = item
                            clickedIndex = index
                        },
                    )
                }
            }
        }
        composeRule.onNodeWithTag("rippo_media_cell_8", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        assertEquals(8, clickedIndex)
        assertSame(media[8], clicked)
        // 点击后传给 ImageViewerScreen 的目标仍基于完整 12 条原图，定位真实序号 8。
        val target = resolveMediaOpenTarget(
            post = RippoPost(
                id = "p-fold",
                author = RippoUser(id = "u1", screenName = "折叠测试"),
                text = "12 图微博",
                createdAt = "刚刚",
                media = media,
            ),
            clickedList = media,
            index = clickedIndex,
        )
        assertEquals(12, target.viewerList.size)
        assertEquals(8, target.viewerIndex)
    }

    @Test
    fun postCard_twelveImages_clickNinthStillCarriesFullList() {
        val media = imageMedias(12)
        val post = RippoPost(
            id = "p-fold",
            author = RippoUser(id = "u1", screenName = "折叠测试"),
            text = "12 图微博",
            createdAt = "刚刚",
            media = media,
        )
        var clickedIds: List<String>? = null
        var clickedIndex = -1
        composeRule.setContent {
            RippoTheme {
                PostCard(
                    post = post,
                    onMediaClick = { list, index ->
                        clickedIds = list.map { it.id }
                        clickedIndex = index
                    },
                )
            }
        }
        composeRule.onNodeWithTag("rippo_media_cell_8", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        val ids = clickedIds.orEmpty()
        assertEquals(8, clickedIndex)
        assertEquals(12, ids.size)
        assertEquals("m9", ids.get(8))
        assertEquals("m12", ids.last())
    }
}
