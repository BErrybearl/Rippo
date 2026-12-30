package dev.rippo.app.ui.media

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V5.2 看图器退出闪回回归测试：
 * - 拖拽关闭走专用 onDragDismissed 回调（跳过二次 Media 退场动画），且完成后不复位回可见态；
 * - 任意入口连点/并发手势最多触发一次关闭，避免双 pop。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V52ImageViewerExitFixTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val sampleMedia = listOf(
        RippoMedia(
            id = "v52-img-1",
            type = MediaType.IMAGE,
            thumbnailUrl = "https://example.invalid/t/v52.jpg",
            originalUrl = "https://example.invalid/o/v52.jpg",
            width = 1080,
            height = 1440,
        ),
    )

    @Test
    fun dragDismiss_invokesDedicatedCallbackOnce_andStaysHiddenWithoutSnapBack() {
        var immediateDismissCount = 0
        var dragDismissCount = 0
        val underlayEvents = mutableListOf<Boolean>()

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = sampleMedia,
                    onDismiss = { immediateDismissCount++ },
                    onDragDismissed = { dragDismissCount++ },
                    onDragDismissActiveChange = { underlayEvents += it },
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_close_button").assertIsDisplayed()
        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeDown() }
        composeRule.waitForIdle()

        assertEquals(0, immediateDismissCount)
        assertEquals(1, dragDismissCount)
        assertEquals(listOf(true), underlayEvents)
        // 退场终态不得复位回 0 导致控制栏或图片闪回。
        composeRule.onNodeWithTag("image_viewer_close_button").assertDoesNotExist()

        // 退出后再次点击或下滑不得二次触发关闭。
        composeRule.onNodeWithTag("image_viewer_pager").performClick()
        composeRule.onNodeWithTag("image_viewer_pager").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(0, immediateDismissCount)
        assertEquals(1, dragDismissCount)
    }

    @Test
    fun rapidCloseClicks_invokeOnDismissOnlyOnce() {
        var immediateDismissCount = 0

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = sampleMedia,
                    onDismiss = { immediateDismissCount++ },
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.onNodeWithTag("image_viewer_close_button").performClick()
        composeRule.onNodeWithTag("image_viewer_page_0").performClick()
        composeRule.waitForIdle()

        assertEquals(1, immediateDismissCount)
    }

    @Test
    fun tapToClose_invokesOnDismissOnlyOnce_andClickDisabledTogglesChrome() {
        var immediateDismissCount = 0

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = sampleMedia,
                    clickToReturnEnabled = true,
                    onDismiss = { immediateDismissCount++ },
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        // 单击后推进超过双击判定窗，再第二次单击模拟退场动画期间的重复点击。
        composeRule.onNodeWithTag("image_viewer_page_0").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(1, immediateDismissCount)

        composeRule.onNodeWithTag("image_viewer_page_0").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(1, immediateDismissCount)
    }

    @Test
    fun clickToReturnDisabled_togglesChromeWithoutDismissing() {
        var immediateDismissCount = 0

        composeRule.setContent {
            MaterialTheme {
                ImageViewerScreen(
                    mediaList = sampleMedia,
                    clickToReturnEnabled = false,
                    onDismiss = { immediateDismissCount++ },
                    imageContent = { media, _, modifier, _, _ ->
                        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(text = media.id)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("image_viewer_close_button").assertIsDisplayed()
        composeRule.onNodeWithTag("image_viewer_page_0").performClick()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        assertEquals(0, immediateDismissCount)
        composeRule.onNodeWithTag("image_viewer_close_button").assertDoesNotExist()
    }
}
