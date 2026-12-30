package dev.rippo.app.ui.interact

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.rippo.app.ui.compose.ComposeCallbacks
import dev.rippo.app.ui.compose.ComposeMode
import dev.rippo.app.ui.compose.ComposePostScreen
import dev.rippo.app.ui.compose.ComposeUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V5 Wave 6D：编辑页双发开关只在对应模式显示、切换生效，且空双发可触发专属失败提示。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Wave6DComposeDualPostUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun repostMode_showsOnlyAlsoComment_andTogglesCallback() {
        var state by mutableStateOf(
            ComposeUiState(mode = ComposeMode.REPOST, text = "转发语")
        )
        var changed: Boolean? = null

        composeRule.setContent {
            MaterialTheme {
                ComposePostScreen(
                    state = state,
                    callbacks = ComposeCallbacks(
                        onAlsoCommentChange = {
                            changed = it
                            state = state.copy(alsoComment = it)
                        },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("compose_also_comment").assertIsDisplayed()
        composeRule.onNodeWithTag("compose_also_repost").assertDoesNotExist()
        composeRule.onNodeWithTag("compose_also_comment").assertIsOff()

        composeRule.onNodeWithTag("compose_also_comment").performClick()
        assertTrue("点击后回调应传 true", changed == true)
        assertTrue(state.alsoComment)
        composeRule.onNodeWithTag("compose_also_comment").assertIsOn()

        composeRule.onNodeWithTag("compose_also_comment").performClick()
        assertFalse("再次点击应关闭", state.alsoComment)
        composeRule.onNodeWithTag("compose_also_comment").assertIsOff()
    }

    @Test
    fun commentMode_showsOnlyAlsoRepost_andTogglesCallback() {
        var state by mutableStateOf(
            ComposeUiState(mode = ComposeMode.COMMENT, text = "评论内容")
        )
        var changed: Boolean? = null

        composeRule.setContent {
            MaterialTheme {
                ComposePostScreen(
                    state = state,
                    callbacks = ComposeCallbacks(
                        onAlsoRepostChange = {
                            changed = it
                            state = state.copy(alsoRepost = it)
                        },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("compose_also_repost").assertIsDisplayed()
        composeRule.onNodeWithTag("compose_also_comment").assertDoesNotExist()
        composeRule.onNodeWithTag("compose_also_repost").assertIsOff()

        composeRule.onNodeWithTag("compose_also_repost").performClick()
        assertTrue("点击后回调应传 true", changed == true)
        assertTrue(state.alsoRepost)
        composeRule.onNodeWithTag("compose_also_repost").assertIsOn()
    }

    @Test
    fun newPostMode_neverShowsDualTogglesEvenIfStateFlagsAreSet() {
        composeRule.setContent {
            MaterialTheme {
                ComposePostScreen(
                    state = ComposeUiState(
                        mode = ComposeMode.NEW_POST,
                        text = "普通微博",
                        alsoComment = true,
                        alsoRepost = true,
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("compose_also_comment").assertDoesNotExist()
        composeRule.onNodeWithTag("compose_also_repost").assertDoesNotExist()
    }

    @Test
    fun repostWithAlsoComment_blankText_keepsPublishClickable_whileDualOffStaysDisabled() {
        var publishCount = 0
        var state by mutableStateOf(ComposeUiState(mode = ComposeMode.REPOST, text = ""))

        composeRule.setContent {
            MaterialTheme {
                ComposePostScreen(
                    state = state,
                    callbacks = ComposeCallbacks(
                        onPublish = { _, _ -> publishCount += 1 },
                    ),
                )
            }
        }

        // 未勾选双发且正文/图片皆空：保持原行为（发布按钮禁用）。
        composeRule.onNodeWithTag("compose_publish_button").assertIsNotEnabled()

        // 勾选「同时评论」后可点击发布，由 ViewModel 给出专属失败（明确失败而非无响应）。
        state = state.copy(alsoComment = true)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose_publish_button").assertIsEnabled().performClick()
        assertEquals(1, publishCount)
    }

    @Test
    fun submitErrorMessage_isShownOnlyWhenProvided() {
        var error by mutableStateOf<String?>(null)
        composeRule.setContent {
            MaterialTheme {
                ComposePostScreen(
                    state = ComposeUiState(mode = ComposeMode.REPOST, alsoComment = true),
                    submitErrorMessage = error,
                )
            }
        }

        composeRule.onNodeWithTag("compose_submit_error").assertDoesNotExist()

        error = "同时评论需要填写评论内容"
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose_submit_error")
            .assertIsDisplayed()
            .assertTextEquals("同时评论需要填写评论内容")

        error = null
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose_submit_error").assertDoesNotExist()
    }
}
