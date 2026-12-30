package dev.rippo.app.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.rippo.app.core.model.UiMedia
import dev.rippo.app.core.model.UiMediaType
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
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
 * C1-3（W1-B4）RippoMediaGrid：竖图高度优先布局、时长角标、密度令牌间距。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RippoMediaGridC1Test {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun durationLabel_formatsMinutesAndSeconds() {
        assertEquals("1:36", rippoMediaDurationLabel(96))
        assertEquals("0:59", rippoMediaDurationLabel(59))
        assertEquals("60:00", rippoMediaDurationLabel(3600))
        assertNull(rippoMediaDurationLabel(0))
        assertNull(rippoMediaDurationLabel(-1))
    }

    @Test
    fun badgeLabel_videoPrefersDurationAndFallsBackToVideoWord() {
        assertEquals("1:36", rippoMediaBadgeLabel(UiMediaType.VIDEO, isLongImage = false, durationSec = 96))
        assertEquals("视频", rippoMediaBadgeLabel(UiMediaType.VIDEO, isLongImage = false, durationSec = 0))
        assertEquals("GIF", rippoMediaBadgeLabel(UiMediaType.GIF, isLongImage = false, durationSec = 0))
        assertEquals("实况", rippoMediaBadgeLabel(UiMediaType.LIVE_PHOTO, isLongImage = false, durationSec = 0))
        assertEquals("长图", rippoMediaBadgeLabel(UiMediaType.IMAGE, isLongImage = true, durationSec = 0))
        assertNull(rippoMediaBadgeLabel(UiMediaType.IMAGE, isLongImage = false, durationSec = 0))
    }

    @Test
    fun singleAspectRatio_clampsAndPrefersHeightFirstForPortrait() {
        assertEquals(400f / 600f, rippoMediaSingleAspectRatio(400, 600), 0.0001f)
        assertEquals(4f / 3f, rippoMediaSingleAspectRatio(0, 0), 0.0001f)
        // 钳到 [0.5, 2.5]
        assertEquals(0.5f, rippoMediaSingleAspectRatio(100, 1000), 0.0001f)
        assertEquals(2.5f, rippoMediaSingleAspectRatio(1000, 100), 0.0001f)

        assertTrue("竖图（ratio<1）必须先定高再定宽", rippoMediaSingleHeightFirst(400f / 600f))
        assertFalse("横图仍按宽铺满", rippoMediaSingleHeightFirst(1.6f))
    }

    @Test
    fun rippoMediaListOverload_showsVideoDurationBadge() {
        composeRule.setContent {
            RippoTheme {
                RippoMediaGrid(
                    media = listOf(
                        RippoMedia(
                            id = "v1",
                            type = MediaType.VIDEO,
                            thumbnailUrl = "",
                            originalUrl = "",
                            durationSec = 96,
                        ),
                    ),
                )
            }
        }
        composeRule.onNodeWithText("1:36").assertIsDisplayed()
    }

    @Test
    fun singlePortrait_isHeightBoundedNotWideCroppedBox() {
        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(300.dp)) {
                    RippoMediaGrid(
                        media = listOf(
                            UiMedia(
                                id = "p",
                                type = UiMediaType.IMAGE,
                                thumbnailUrl = "",
                                originalUrl = "",
                                width = 400,
                                height = 600,
                            ),
                        ),
                        onMediaClick = { _, _ -> },
                    )
                }
            }
        }
        val bounds = composeRule.onNode(hasClickAction()).getUnclippedBoundsInRoot()
        assertTrue("竖图单图高度应 ≤240dp，实际 ${bounds.height}", bounds.height.value <= 241f)
        assertTrue("竖图单图不应铺满 300dp 宽，实际 ${bounds.width}", bounds.width.value < 300f)
        // 竖比保持约 400:600，不被裁成 336x240 的横盒
        assertEquals(400f / 600f, bounds.width.value / bounds.height.value, 0.05f)
    }

    @Test
    fun singleFitConstraints_clampsNearSquareImageWithoutVerticalOverflow() {
        // device regression: 320dp wide * 3.5 = 1120px, maxH = 240dp * 3.5 = 840px, ratio = 1.13
        val (w, h) = rippoMediaFitSingleConstraints(maxWidthPx = 1120, maxHeightPx = 840, ratio = 1.13f)
        assertEquals(840, h)
        assertTrue("Expected width <= 1120 and fitted to ratio, got $w", w in 945..955)

        // Wide landscape fits width-first cleanly
        val (wWide, hWide) = rippoMediaFitSingleConstraints(maxWidthPx = 1120, maxHeightPx = 840, ratio = 16f / 9f)
        assertEquals(1120, wWide)
        assertTrue("Expected height <= 840 for 16:9, got $hWide", hWide in 625..635)
    }

    @Test
    fun singleNearSquare_layoutHeightDoesNotExceed240dp() {
        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    RippoMediaGrid(
                        media = listOf(
                            UiMedia(
                                id = "ns",
                                type = UiMediaType.IMAGE,
                                thumbnailUrl = "",
                                originalUrl = "",
                                width = 1130,
                                height = 1000,
                            ),
                        ),
                        onMediaClick = { _, _ -> },
                    )
                }
            }
        }
        val bounds = composeRule.onNode(hasClickAction()).getUnclippedBoundsInRoot()
        assertTrue("近方图单图高度不得超过 240dp，实际 ${bounds.height}", bounds.height.value <= 241f)
        assertEquals(1.13f, bounds.width.value / bounds.height.value, 0.05f)
    }
}
