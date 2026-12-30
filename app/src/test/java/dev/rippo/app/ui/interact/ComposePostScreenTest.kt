package dev.rippo.app.ui.interact

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.rippo.app.ui.compose.ComposeCallbacks
import dev.rippo.app.ui.compose.ComposeDraft
import dev.rippo.app.ui.compose.ComposeMediaItem
import dev.rippo.app.ui.compose.ComposePostScreen
import dev.rippo.app.ui.compose.ComposeUiState
import dev.rippo.app.ui.compose.ComposeVisibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ComposePostScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun compose_editor_toolbar_media_visibility_and_draft_autosave() {
        var state by mutableStateOf(
            ComposeUiState(
                selectedMedia = listOf(ComposeMediaItem("m1", "图1"))
            )
        )
        var lastDraft: ComposeDraft? = null
        var published: Pair<String, ComposeVisibility>? = null

        composeRule.setContent {
            MaterialTheme {
                ComposePostScreen(
                    state = state,
                    callbacks = ComposeCallbacks(
                        onTextChange = { state = state.copy(text = it) },
                        onAddMediaClick = {
                            val nextId = "m${state.selectedMedia.size + 1}"
                            state = state.copy(
                                selectedMedia = state.selectedMedia + ComposeMediaItem(nextId, "图2")
                            )
                        },
                        onRemoveMedia = { id ->
                            state = state.copy(
                                selectedMedia = state.selectedMedia.filterNot { it.id == id }
                            )
                        },
                        onVisibilityChange = { state = state.copy(visibility = it) },
                        onDraftAutosave = { lastDraft = it },
                        onPublish = { text, vis -> published = text to vis }
                    )
                )
            }
        }

        // 1. 输入正文触发字数与草稿自动保存
        composeRule.onNodeWithTag("compose_editor_input").performTextInput("今天天气不错")
        composeRule.onNodeWithTag("compose_char_count").assertTextContains("6 字")
        assertEquals("今天天气不错", lastDraft?.text)

        // 2. 工具栏插入 @、#、表情
        composeRule.onNodeWithTag("compose_toolbar_mention").performClick()
        composeRule.onNodeWithTag("compose_toolbar_topic").performClick()
        composeRule.onNodeWithTag("compose_toolbar_emoji").performClick()
        composeRule.onNodeWithTag("compose_emoji_strip").assertIsDisplayed()
        composeRule.onNodeWithText("[微笑]").performClick()
        assertTrue(state.text.contains("@#话题#[微笑]"))

        // 3. 多图条添加与删除均触发草稿自动保存
        composeRule.onNodeWithTag("compose_add_media_button").performClick()
        composeRule.onNodeWithTag("compose_media_item_m2").assertIsDisplayed()
        assertEquals(2, lastDraft?.mediaCount)
        composeRule.onNodeWithTag("compose_media_remove_m1").performClick()
        composeRule.onNodeWithTag("compose_media_item_m1").assertDoesNotExist()
        assertEquals(1, lastDraft?.mediaCount)

        // 4. 切换可见范围并发布
        composeRule.onNodeWithTag("compose_visibility_button").performClick()
        composeRule.onNodeWithTag("compose_visibility_FRIENDS").performClick()
        assertEquals(ComposeVisibility.FRIENDS, state.visibility)

        composeRule.onNodeWithTag("compose_publish_button").performClick()
        assertEquals(ComposeVisibility.FRIENDS, published?.second)
    }

    @Test
    fun compose_media_add_and_remove_trigger_draft_autosave() {
        var state by mutableStateOf(
            ComposeUiState(
                text = "带图微博",
                selectedMedia = listOf(ComposeMediaItem("m1", "图1"))
            )
        )
        val savedDrafts = mutableListOf<ComposeDraft>()

        composeRule.setContent {
            MaterialTheme {
                ComposePostScreen(
                    state = state,
                    callbacks = ComposeCallbacks(
                        onAddMediaClick = {
                            val nextId = "m${state.selectedMedia.size + 1}"
                            state = state.copy(
                                selectedMedia = state.selectedMedia + ComposeMediaItem(nextId, "图2")
                            )
                        },
                        onRemoveMedia = { id ->
                            state = state.copy(
                                selectedMedia = state.selectedMedia.filterNot { it.id == id }
                            )
                        },
                        onDraftAutosave = { savedDrafts += it }
                    )
                )
            }
        }

        assertTrue(savedDrafts.isEmpty())

        composeRule.onNodeWithTag("compose_add_media_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, savedDrafts.size)
        assertEquals(2, savedDrafts.last().mediaCount)
        assertEquals("带图微博", savedDrafts.last().text)

        composeRule.onNodeWithTag("compose_media_remove_m1").performClick()
        composeRule.waitForIdle()
        assertEquals(2, savedDrafts.size)
        assertEquals(1, savedDrafts.last().mediaCount)
        assertEquals("带图微博", savedDrafts.last().text)
    }
}
