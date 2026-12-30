package dev.rippo.app.ui.viewmodel

import dev.rippo.app.ui.compose.ComposeMode
import dev.rippo.app.ui.compose.ComposeUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5 Wave 6D：编辑页转发「同时评论」/ 评论「同时转发」双发开关的 ViewModel 契约。
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class Wave6DDualPostViewModelTest {

    private class RecordingPublisher : ComposePublisher {
        val submissions = mutableListOf<ComposeSubmission>()

        override suspend fun publish(submission: ComposeSubmission) {
            submissions += submission
        }
    }

    private fun viewModel(
        publisher: RecordingPublisher,
        initialState: ComposeUiState,
        scope: CoroutineScope,
    ): ComposeViewModel = ComposeViewModel(
        draftStore = ComposeDraftStore {},
        publisher = publisher,
        initialState = initialState,
        autosaveDelayMillis = 10_000L,
        coroutineScope = scope,
    )

    @Test
    fun repost_alsoCommentFlowsIntoSubmission_andDefaultsStayOff() = runTest {
        val publisher = RecordingPublisher()
        val viewModel = viewModel(
            publisher,
            ComposeUiState(mode = ComposeMode.REPOST, text = "转发语"),
            this,
        )

        assertFalse(viewModel.uiState.value.alsoComment)
        assertFalse(viewModel.uiState.value.alsoRepost)

        viewModel.setAlsoComment(true)
        assertTrue(viewModel.uiState.value.alsoComment)
        assertFalse(viewModel.uiState.value.alsoRepost)

        viewModel.submit()
        advanceUntilIdle()

        val submission = publisher.submissions.single()
        assertEquals(ComposeMode.REPOST, submission.mode)
        assertEquals("转发语", submission.text)
        assertTrue(submission.alsoComment)
        assertFalse(submission.alsoRepost)
        assertEquals(ComposeSubmitStatus.Success, viewModel.submitStatus.value)
    }

    @Test
    fun comment_alsoRepostFlowsIntoSubmission_andCanBeToggledBackOff() = runTest {
        val publisher = RecordingPublisher()
        val viewModel = viewModel(
            publisher,
            ComposeUiState(mode = ComposeMode.COMMENT, text = "评论内容"),
            this,
        )

        viewModel.setAlsoRepost(true)
        assertTrue(viewModel.uiState.value.alsoRepost)
        viewModel.setAlsoRepost(false)
        assertFalse(viewModel.uiState.value.alsoRepost)
        viewModel.setAlsoRepost(true)

        viewModel.submit()
        advanceUntilIdle()

        val submission = publisher.submissions.single()
        assertEquals(ComposeMode.COMMENT, submission.mode)
        assertEquals("评论内容", submission.text)
        assertTrue(submission.alsoRepost)
        assertFalse(submission.alsoComment)
    }

    @Test
    fun repostWithAlsoComment_blankTextFailsExplicitlyWithoutPublishing() = runTest {
        val publisher = RecordingPublisher()
        val viewModel = viewModel(
            publisher,
            ComposeUiState(mode = ComposeMode.REPOST, text = "   "),
            this,
        )

        viewModel.setAlsoComment(true)
        viewModel.submit()
        advanceUntilIdle()

        assertEquals(
            ComposeSubmitStatus.Failed("同时评论需要填写评论内容"),
            viewModel.submitStatus.value,
        )
        assertTrue("空双发不得发出请求", publisher.submissions.isEmpty())
        assertFalse(viewModel.uiState.value.isPublishing)

        // 取消勾选后回到既有空内容校验口径
        viewModel.setAlsoComment(false)
        assertEquals(ComposeSubmitStatus.Idle, viewModel.submitStatus.value)
        viewModel.submit()
        assertEquals(
            ComposeSubmitStatus.Failed("请输入内容或添加图片"),
            viewModel.submitStatus.value,
        )
        assertTrue(publisher.submissions.isEmpty())
    }

    @Test
    fun commentWithAlsoRepost_blankTextFailsExplicitlyWithoutPublishing() = runTest {
        val publisher = RecordingPublisher()
        val viewModel = viewModel(
            publisher,
            ComposeUiState(mode = ComposeMode.COMMENT, text = ""),
            this,
        )

        viewModel.setAlsoRepost(true)
        viewModel.submit()
        advanceUntilIdle()

        assertEquals(
            ComposeSubmitStatus.Failed("同时转发需要填写评论内容"),
            viewModel.submitStatus.value,
        )
        assertTrue("空双发不得发出请求", publisher.submissions.isEmpty())
    }

    @Test
    fun blankTextWithoutDualFlags_keepsLegacyFailure() = runTest {
        val publisher = RecordingPublisher()
        val viewModel = viewModel(
            publisher,
            ComposeUiState(mode = ComposeMode.NEW_POST, text = ""),
            this,
        )

        viewModel.submit()
        advanceUntilIdle()

        assertEquals(
            ComposeSubmitStatus.Failed("请输入内容或添加图片"),
            viewModel.submitStatus.value,
        )
        assertTrue(publisher.submissions.isEmpty())
    }

    @Test
    fun newPost_ignoresDualFlagsInSubmissionValidation() = runTest {
        val publisher = RecordingPublisher()
        val viewModel = viewModel(
            publisher,
            ComposeUiState(mode = ComposeMode.NEW_POST, text = "普通微博"),
            this,
        )

        // NEW_POST 展示层不提供双发开关；即便初始态带了标记也不触发双发专属校验。
        viewModel.setAlsoComment(true)
        viewModel.setAlsoRepost(true)
        viewModel.submit()
        advanceUntilIdle()

        val submission = publisher.submissions.single()
        assertEquals(ComposeMode.NEW_POST, submission.mode)
        assertEquals("普通微博", submission.text)
        assertEquals(ComposeSubmitStatus.Success, viewModel.submitStatus.value)
    }
}
