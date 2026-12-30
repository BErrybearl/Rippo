package dev.rippo.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.ImageSourceBoundsRegistry
import dev.rippo.app.core.designsystem.RippoMediaGrid
import dev.rippo.app.core.model.UiMedia
import dev.rippo.app.core.model.UiMediaType
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.media.ImageViewerScreen
import dev.rippo.app.ui.media.ImageZoomTransform
import dev.rippo.app.ui.media.VIEWER_ENTER_DURATION_MS
import dev.rippo.app.ui.media.VIEWER_EXIT_DURATION_MS
import dev.rippo.app.ui.media.computeSourceZoomTransform
import dev.rippo.app.ui.media.lerpImageZoomTransform
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.6 Item #6 regression tests:
 * - [ImageSourceBoundsRegistry] record / multi-key lookup / validation / LRU eviction
 * - [RippoMediaGrid] root-bounds capture for both [RippoMedia] and [UiMedia]
 * - Share-grade open zoom-in & close zoom-back to the CURRENT swiped page's thumbnail rect
 * - Drag-dismiss zoom-back, `!motionEnabled` instant close, single-shot dismiss lock
 * - Preservation of V6.2 long-press save action sheet and bottom batch-save button
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V66ImageZoomTransitionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        ImageSourceBoundsRegistry.clearForTest()
    }

    @After
    fun tearDown() {
        ImageSourceBoundsRegistry.clearForTest()
    }

    private fun sampleMedia(index: Int): RippoMedia = RippoMedia(
        id = "v66-img-$index",
        type = MediaType.IMAGE,
        thumbnailUrl = "https://example.invalid/thumb/v66-$index.jpg",
        originalUrl = "https://example.invalid/orig/v66-$index.jpg",
        width = 1080,
        height = 1080,
    )

    @Test
    fun registry_recordAndLookupByIdOriginalAndThumbnailKeys() {
        val m = sampleMedia(1)
        val expected = Rect(left = 10f, top = 200f, right = 310f, bottom = 500f)
        ImageSourceBoundsRegistry.record(m, expected)

        assertEquals(1, ImageSourceBoundsRegistry.size())
        assertEquals(expected, ImageSourceBoundsRegistry.lookup(m))
        assertEquals(
            expected,
            ImageSourceBoundsRegistry.lookup(
                m.copy(id = "different-id", thumbnailUrl = "https://example.invalid/other.jpg"),
            ),
        )
        assertEquals(
            expected,
            ImageSourceBoundsRegistry.lookup(
                m.copy(id = "different-id-2", originalUrl = "https://example.invalid/other-orig.jpg"),
            ),
        )
    }

    @Test
    fun registry_ignoresEmptyAndNonFiniteBounds_andEvictsOldestBeyondMaxEntries() {
        val valid = sampleMedia(0)
        ImageSourceBoundsRegistry.record(valid, Rect.Zero)
        ImageSourceBoundsRegistry.record(valid, Rect(Float.NaN, 0f, 100f, 100f))
        assertEquals(0, ImageSourceBoundsRegistry.size())

        val total = ImageSourceBoundsRegistry.MAX_ENTRIES + 25
        for (i in 0 until total) {
            ImageSourceBoundsRegistry.record(
                sampleMedia(i),
                Rect(left = i.toFloat(), top = 10f, right = (i + 100).toFloat(), bottom = 110f),
            )
        }

        assertEquals(ImageSourceBoundsRegistry.MAX_ENTRIES, ImageSourceBoundsRegistry.size())
        // Oldest 25 entries evicted across id, originalUrl, and thumbnailUrl lookups
        assertNull(ImageSourceBoundsRegistry.lookup(sampleMedia(0)))
        assertNull(ImageSourceBoundsRegistry.lookup(sampleMedia(24)))
        assertNotNull(ImageSourceBoundsRegistry.lookup(sampleMedia(25)))
        assertNotNull(ImageSourceBoundsRegistry.lookup(sampleMedia(total - 1)))

        ImageSourceBoundsRegistry.clearForTest()
        assertEquals(0, ImageSourceBoundsRegistry.size())
        assertNull(ImageSourceBoundsRegistry.lookup(sampleMedia(total - 1)))
    }

    @Test
    fun sourceZoomMath_mapsCenterAndScaleAccurately_andRejectsInvalidRects() {
        val container = IntSize(1080, 2400)
        val thumb = Rect(left = 360f, top = 800f, right = 720f, bottom = 1160f)

        val transform = computeSourceZoomTransform(thumb, container, Offset.Zero)
        assertNotNull(transform)
        assertEquals(360f / 1080f, transform!!.scale, 0.001f)
        assertEquals(0f, transform.translationX, 0.01f)
        assertEquals(980f - 1200f, transform.translationY, 0.01f)

        val mid = lerpImageZoomTransform(transform, ImageZoomTransform.Identity, 0.5f)
        assertEquals((transform.scale + 1f) / 2f, mid.scale, 0.001f)
        assertEquals(transform.translationY / 2f, mid.translationY, 0.01f)

        assertNull(computeSourceZoomTransform(null, container))
        assertNull(computeSourceZoomTransform(Rect.Zero, container))
        assertNull(computeSourceZoomTransform(thumb, IntSize.Zero))
    }

    @Test
    fun mediaGrid_recordsImageCellBounds_forRippoMediaAndUiMedia_andSkipsVideo() {
        val rippoItems = listOf(
            sampleMedia(1),
            sampleMedia(2).copy(type = MediaType.VIDEO),
        )
        val uiItems = listOf(
            UiMedia(
                id = "ui-1",
                type = UiMediaType.IMAGE,
                thumbnailUrl = "https://example.invalid/thumb/ui-1.jpg",
                originalUrl = "https://example.invalid/orig/ui-1.jpg",
                width = 1080,
                height = 1080,
            ),
        )

        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    RippoMediaGrid(media = rippoItems)
                    RippoMediaGrid(media = uiItems)
                }
            }
        }
        composeRule.waitForIdle()

        assertNotNull(ImageSourceBoundsRegistry.lookup(rippoItems[0]))
        assertNull(ImageSourceBoundsRegistry.lookup(rippoItems[1]))
        assertNotNull(ImageSourceBoundsRegistry.lookup(uiItems[0]))
    }

    @Test
    fun viewer_openZoomsIn_andCloseZoomsBackToSwipedCurrentPageBounds() {
        val mediaList = listOf(sampleMedia(0), sampleMedia(1), sampleMedia(2))
        val queriedIds = mutableListOf<String>()
        val boundsById = mapOf(
            mediaList[0].id to Rect(0f, 300f, 200f, 500f),
            mediaList[1].id to Rect(220f, 300f, 420f, 500f),
            mediaList[2].id to Rect(440f, 300f, 640f, 500f),
        )
        var dismissCount = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = mediaList,
                    initialIndex = 0,
                    sourceBoundsProvider = { media ->
                        queriedIds += media.id
                        boundsById[media.id]
                    },
                    onDismiss = { dismissCount++ },
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        // Enter animation queries initial page 0 and settles after 190ms.
        composeRule.mainClock.advanceTimeBy(32)
        assertEquals(listOf(mediaList[0].id), queriedIds)
        composeRule.mainClock.advanceTimeBy(VIEWER_ENTER_DURATION_MS.toLong() + 40L)
        composeRule.waitForIdle()

        // Swipe from page 0 -> page 1 -> page 2.
        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeLeft() }
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_page_indicator").assertTextEquals("3/3")

        queriedIds.clear()
        // Tap close button -> must query page 2's bounds and wait 180ms before invoking onDismiss.
        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.mainClock.advanceTimeBy(60)
        assertEquals(listOf(mediaList[2].id), queriedIds)
        assertEquals(0, dismissCount)

        // Finish exit animation -> onDismiss fires exactly once.
        composeRule.mainClock.advanceTimeBy(VIEWER_EXIT_DURATION_MS.toLong() + 40L)
        composeRule.waitForIdle()
        assertEquals(1, dismissCount)
    }

    @Test
    fun viewer_dragDismiss_waitsForZoomBack_andInvokesDragCallbackOnce() {
        val mediaList = listOf(sampleMedia(0), sampleMedia(1))
        val queriedIds = mutableListOf<String>()
        var dismissCount = 0
        var dragDismissCount = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = mediaList,
                    initialIndex = 1,
                    sourceBoundsProvider = { media ->
                        queriedIds += media.id
                        Rect(200f, 300f, 400f, 500f)
                    },
                    onDismiss = { dismissCount++ },
                    onDragDismissed = { dragDismissCount++ },
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        composeRule.mainClock.advanceTimeBy(VIEWER_ENTER_DURATION_MS.toLong() + 60L)
        composeRule.waitForIdle()
        queriedIds.clear()

        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeDown() }
        composeRule.mainClock.advanceTimeBy(50)
        assertEquals(listOf(mediaList[1].id), queriedIds)
        assertEquals(0, dragDismissCount)
        assertEquals(0, dismissCount)

        composeRule.mainClock.advanceTimeBy(VIEWER_EXIT_DURATION_MS.toLong() + 60L)
        composeRule.waitForIdle()
        assertEquals(0, dismissCount)
        assertEquals(1, dragDismissCount)
    }

    @Test
    fun viewer_motionDisabled_dismissesImmediatelyWithoutDelay() {
        val media = sampleMedia(0)
        var dismissCount = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = listOf(media),
                    motionEnabled = false,
                    sourceBoundsProvider = { Rect(100f, 200f, 300f, 400f) },
                    onDismiss = { dismissCount++ },
                    imageContent = { m, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = m.id)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_close_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, dismissCount)
    }

    @Test
    fun viewer_rapidDismissDuringZoomBack_firesOnDismissOnlyOnce() {
        val media = sampleMedia(0)
        var dismissCount = 0

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = listOf(media),
                    sourceBoundsProvider = { Rect(100f, 200f, 300f, 400f) },
                    onDismiss = { dismissCount++ },
                    imageContent = { m, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = m.id)
                        }
                    },
                )
            }
        }

        composeRule.mainClock.advanceTimeBy(VIEWER_ENTER_DURATION_MS.toLong() + 60L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.mainClock.advanceTimeBy(40)
        composeRule.onNodeWithTag("image_viewer_page_0").performClick()
        composeRule.mainClock.advanceTimeBy(40)
        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeDown() }
        composeRule.mainClock.advanceTimeBy(VIEWER_EXIT_DURATION_MS.toLong() + 100L)
        composeRule.waitForIdle()

        assertEquals(1, dismissCount)
    }

    @Test
    fun viewer_preservesLongPressSaveSheetAndBottomBatchSaveButton() {
        val mediaList = listOf(sampleMedia(0), sampleMedia(1))
        val batchSizes = mutableListOf<Int>()
        val originalIds = mutableListOf<String>()

        composeRule.setContent {
            RippoTheme {
                ImageViewerScreen(
                    mediaList = mediaList,
                    onSaveOriginal = { originalIds += it.id },
                    onSaveAll = { batchSizes += it.size },
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_save_all").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(2), batchSizes)

        composeRule.onNodeWithTag("image_viewer_page_0").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("image_viewer_save_sheet").assertIsDisplayed()
        composeRule.onNodeWithText("保存图片").assertIsDisplayed()
        composeRule.onNodeWithText("保存原图").assertIsDisplayed()
        composeRule.onNodeWithText("保存全部图片（共 2 张）").assertIsDisplayed()
        composeRule.onNodeWithTag("action_sheet_save_original").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(mediaList[0].id), originalIds)
    }
}
