package dev.rippo.app.ui.viewmodel

import dev.rippo.app.data.api.ChatMessage
import dev.rippo.app.data.api.OnlineException
import dev.rippo.app.data.api.OnlineFailureKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatThreadViewModelTest {

    @Test
    fun loadShowsPeerAndSelfBubblesAndEmptyState() = runTest {
        val fake = FakeChatDataSource(
            items = listOf(
                ChatMessage(id = "m1", text = "在吗", fromMe = false, createdAt = "2026-12-27 10:00:00"),
                ChatMessage(id = "m2", text = "在的", fromMe = true, createdAt = "2026-12-27 10:01:00"),
            )
        )
        val vm = ChatThreadViewModel("peer-1", fake, coroutineScope = this)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(ChatThreadLoadState.READY, state.loadState)
        assertNull(state.loadFailureKind)
        assertEquals(listOf("m1", "m2"), state.messages.map { it.id })
        assertFalse(state.messages[0].fromMe)
        assertTrue(state.messages[1].fromMe)
        assertEquals(listOf("peer-1"), fake.fetchedPeerUids)

        val emptyFake = FakeChatDataSource(items = emptyList())
        val emptyVm = ChatThreadViewModel("peer-1", emptyFake, coroutineScope = this)
        advanceUntilIdle()
        assertEquals(ChatThreadLoadState.EMPTY, emptyVm.uiState.value.loadState)
        assertNull(emptyVm.uiState.value.loadFailureKind)
        assertTrue(emptyVm.uiState.value.messages.isEmpty())
    }

    @Test
    fun loadFailureMapsKindAndRetryRecovers() = runTest {
        val fake = FakeChatDataSource(fetchError = OnlineException(OnlineFailureKind.NEED_LOGIN))
        val vm = ChatThreadViewModel("peer-2", fake, coroutineScope = this)
        advanceUntilIdle()

        assertEquals(OnlineFailureKind.NEED_LOGIN, vm.uiState.value.loadFailureKind)
        assertTrue(vm.uiState.value.messages.isEmpty())

        fake.fetchError = null
        fake.items = listOf(ChatMessage(id = "r1", text = "重新加载出来了", fromMe = false))
        vm.refresh()
        advanceUntilIdle()

        assertNull(vm.uiState.value.loadFailureKind)
        assertEquals(ChatThreadLoadState.READY, vm.uiState.value.loadState)
        assertEquals(listOf("r1"), vm.uiState.value.messages.map { it.id })
    }

    @Test
    fun sendSuccessAppendsSelfBubbleClearsInputAndBlocksDuplicateTap() = runTest {
        val gate = CompletableDeferred<Unit>()
        val fake = FakeChatDataSource(
            items = listOf(ChatMessage(id = "old-1", text = "历史消息", fromMe = false)),
            sendGate = gate,
        )
        val vm = ChatThreadViewModel("peer-3", fake, coroutineScope = this)
        advanceUntilIdle()

        vm.onInputChange("  新私信内容  ")
        vm.send()
        vm.send() // 发送中重复点击应被同步守卫拦截
        advanceUntilIdle()

        assertEquals(listOf("新私信内容"), fake.sentTexts)
        assertTrue(vm.uiState.value.isSending)
        assertEquals("新私信内容", vm.uiState.value.input)

        gate.complete(Unit)
        advanceUntilIdle()

        val after = vm.uiState.value
        assertFalse(after.isSending)
        assertEquals("", after.input)
        assertNull(after.sendErrorMessage)
        assertEquals(2, after.messages.size)
        val last = after.messages.last()
        assertTrue(last.fromMe)
        assertEquals("新私信内容", last.text)
        assertEquals("srv-id-1", last.id)
    }

    @Test
    fun sendFailureKeepsInputAndShowsRetryableMessage() = runTest {
        val fake = FakeChatDataSource(
            items = listOf(ChatMessage(id = "keep-1", text = "原有气泡", fromMe = true)),
            sendError = OnlineException(OnlineFailureKind.SERVER),
        )
        val vm = ChatThreadViewModel("peer-4", fake, coroutineScope = this)
        advanceUntilIdle()

        vm.onInputChange("发送失败后别丢我")
        vm.send()
        advanceUntilIdle()

        val failed = vm.uiState.value
        assertFalse(failed.isSending)
        assertEquals("发送失败后别丢我", failed.input)
        assertEquals(1, failed.messages.size)
        assertNotNull(failed.sendErrorMessage)
        assertTrue(failed.sendErrorMessage!!.contains("发送失败"))
        assertTrue(failed.sendErrorMessage!!.contains(OnlineFailureKind.SERVER.userMessage))

        // 再次点击发送重试成功
        fake.sendError = null
        vm.send()
        advanceUntilIdle()
        assertEquals("", vm.uiState.value.input)
        assertEquals(2, vm.uiState.value.messages.size)
        assertEquals(2, fake.sentTexts.size)
    }

    private class FakeChatDataSource(
        var items: List<ChatMessage> = emptyList(),
        var fetchError: Throwable? = null,
        private val sendGate: CompletableDeferred<Unit>? = null,
        var sendError: Throwable? = null,
    ) : ChatThreadDataSource {
        val fetchedPeerUids = mutableListOf<String>()
        val sentTexts = mutableListOf<String>()

        override suspend fun fetchMessages(peerUid: String, maxId: String?): List<ChatMessage> {
            fetchedPeerUids += peerUid
            fetchError?.let { throw it }
            return items
        }

        override suspend fun sendMessage(peerUid: String, text: String): String {
            sentTexts += text
            sendGate?.await()
            sendError?.let { throw it }
            return "srv-id-${sentTexts.size}"
        }
    }
}
