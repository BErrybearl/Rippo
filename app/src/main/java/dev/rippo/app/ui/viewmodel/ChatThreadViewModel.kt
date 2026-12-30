package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.data.api.ChatMessage
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 私信会话页加载三态。 */
enum class ChatThreadLoadState {
    LOADING,
    READY,
    EMPTY,
}

data class ChatThreadUiState(
    val peerUid: String,
    val peerName: String = "",
    val isGroup: Boolean = false,
    val messages: List<ChatMessage> = emptyList(),
    val input: String = "",
    val loadState: ChatThreadLoadState = ChatThreadLoadState.LOADING,
    val loadFailureKind: OnlineFailureKind? = null,
    val isSending: Boolean = false,
    val sendErrorMessage: String? = null,
) {
    val isLoading: Boolean get() = loadState == ChatThreadLoadState.LOADING
}

/** 私信会话数据源抽象，便于离线单测不触网。 */
interface ChatThreadDataSource {
    suspend fun fetchMessages(peerUid: String, maxId: String? = null): List<ChatMessage>

    suspend fun fetchMessages(peerUid: String, maxId: String? = null, isGroup: Boolean): List<ChatMessage> =
        fetchMessages(peerUid, maxId)

    suspend fun sendMessage(peerUid: String, text: String): String

    suspend fun sendMessage(peerUid: String, text: String, isGroup: Boolean): String =
        sendMessage(peerUid, text)
}

class WeiboChatThreadDataSource(
    private val actionApi: WeiboActionApi,
    private val myUidProvider: () -> String? = { null },
) : ChatThreadDataSource {
    override suspend fun fetchMessages(peerUid: String, maxId: String?): List<ChatMessage> =
        actionApi.fetchChatMessages(peerUid, maxId)

    override suspend fun fetchMessages(peerUid: String, maxId: String?, isGroup: Boolean): List<ChatMessage> =
        actionApi.fetchChatMessages(
            uid = peerUid,
            maxId = maxId,
            isGroup = isGroup,
            myUid = myUidProvider(),
        )

    override suspend fun sendMessage(peerUid: String, text: String): String =
        actionApi.sendChatMessage(peerUid, text)

    override suspend fun sendMessage(peerUid: String, text: String, isGroup: Boolean): String =
        actionApi.sendChatMessage(uid = peerUid, text = text, isGroup = isGroup)
}

class ChatThreadViewModel(
    private val peerUid: String,
    private val dataSource: ChatThreadDataSource?,
    private val coroutineScope: CoroutineScope? = null,
    private val peerName: String = "",
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val isGroup: Boolean = false,
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        ChatThreadUiState(peerUid = peerUid, peerName = peerName, isGroup = isGroup)
    )
    val uiState: StateFlow<ChatThreadUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        if (loadJob?.isActive == true) return
        if (peerUid.isBlank() || dataSource == null) {
            _uiState.update {
                it.copy(
                    loadState = ChatThreadLoadState.EMPTY,
                    loadFailureKind = OnlineFailureKind.UNKNOWN,
                    messages = emptyList(),
                )
            }
            return
        }
        _uiState.update { it.copy(loadState = ChatThreadLoadState.LOADING, loadFailureKind = null) }
        loadJob = scope.launch {
            try {
                val list = dataSource.fetchMessages(peerUid, null, isGroup = isGroup)
                _uiState.update { current ->
                    current.copy(
                        messages = list,
                        loadState = if (list.isEmpty()) ChatThreadLoadState.EMPTY else ChatThreadLoadState.READY,
                        loadFailureKind = null,
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                _uiState.update { current ->
                    current.copy(
                        loadState = ChatThreadLoadState.EMPTY,
                        loadFailureKind = OnlineFailureKind.fromThrowable(error),
                    )
                }
            }
        }
    }

    fun onInputChange(value: String) {
        _uiState.update { it.copy(input = value, sendErrorMessage = null) }
    }

    fun send() {
        val current = _uiState.value
        val text = current.input.trim()
        if (text.isEmpty() || current.isSending) return
        if (peerUid.isBlank() || dataSource == null) {
            _uiState.update { it.copy(sendErrorMessage = "私信服务暂不可用，请稍后重试") }
            return
        }
        // 同步置位防止连点重复发送，并把输入框对齐到本次发送的 trim 后文本
        _uiState.update { it.copy(input = text, isSending = true, sendErrorMessage = null) }
        scope.launch {
            try {
                val serverId = dataSource.sendMessage(peerUid, text, isGroup = isGroup)
                val sent = ChatMessage(
                    id = serverId.ifBlank { "local_${nowMillis()}" },
                    text = text,
                    fromMe = true,
                    createdAt = nowMillis().toString(),
                )
                _uiState.update { state ->
                    val nextMessages = state.messages.toMutableList()
                    if (state.messages.none { m -> m.id == sent.id }) {
                        nextMessages += sent
                    }
                    state.copy(
                        messages = nextMessages,
                        input = "",
                        isSending = false,
                        sendErrorMessage = null,
                    )
                }
            } catch (cancellation: CancellationException) {
                _uiState.update { it.copy(isSending = false) }
                throw cancellation
            } catch (error: Throwable) {
                val kind = OnlineFailureKind.fromThrowable(error)
                _uiState.update { state ->
                    state.copy(
                        isSending = false,
                        sendErrorMessage = "发送失败：${kind.userMessage}",
                    )
                }
            }
        }
    }
}
