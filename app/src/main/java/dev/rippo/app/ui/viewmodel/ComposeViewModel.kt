package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.data.media.UploadQuality
import dev.rippo.app.ui.compose.ComposeDraft
import dev.rippo.app.ui.compose.ComposeMediaItem
import dev.rippo.app.ui.compose.ComposeMode
import dev.rippo.app.ui.compose.ComposeUiState
import dev.rippo.app.ui.compose.ComposeVisibility
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 发布微博时交给数据层的完整内容。 */
data class ComposeSubmission(
    val mode: ComposeMode,
    val text: String,
    val targetPreview: String?,
    val media: List<ComposeMediaItem>,
    val visibility: ComposeVisibility,
    /** §W5E-3「图片上传的默认质量」：随提交单传给发布器；默认 ORIGINAL = 原图现状。 */
    val uploadQuality: UploadQuality = UploadQuality.DEFAULT,
    /** V5 Wave 6D：转发时同时评论（REPOST 模式）；发布器映射为 `dualPost=1/0`。 */
    val alsoComment: Boolean = false,
    /** V5 Wave 6D：评论时同时转发（COMMENT 模式）；发布器映射为 `dualPost=1/0`。 */
    val alsoRepost: Boolean = false
)

fun interface ComposeDraftStore {
    suspend fun save(draft: ComposeDraft)
}

fun interface ComposePublisher {
    suspend fun publish(submission: ComposeSubmission)
}

/** 发布按钮对应的状态。 */
sealed class ComposeSubmitStatus {
    data object Idle : ComposeSubmitStatus()
    data object Publishing : ComposeSubmitStatus()
    data object Success : ComposeSubmitStatus()
    data class Failed(val message: String) : ComposeSubmitStatus()
}

/**
 * 发博页状态管理：维护正文、图片和可见范围，延迟保存草稿，并跟踪发布状态。
 */
class ComposeViewModel(
    private val draftStore: ComposeDraftStore,
    private val publisher: ComposePublisher,
    initialState: ComposeUiState = ComposeUiState(),
    private val autosaveDelayMillis: Long = 600L,
    private val coroutineScope: CoroutineScope? = null,
    /** 每次提交时读取当前上传质量档位，避免改设置后必须重建 ViewModel。 */
    private val uploadQualityProvider: () -> UploadQuality = { UploadQuality.DEFAULT }
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScope ?: viewModelScope

    private val _uiState = MutableStateFlow(initialState.copy(isPublishing = false))
    val uiState: StateFlow<ComposeUiState> = _uiState.asStateFlow()

    private val _submitStatus = MutableStateFlow<ComposeSubmitStatus>(ComposeSubmitStatus.Idle)
    val submitStatus: StateFlow<ComposeSubmitStatus> = _submitStatus.asStateFlow()

    private val _isDraftDirty = MutableStateFlow(false)
    val isDraftDirty: StateFlow<Boolean> = _isDraftDirty.asStateFlow()

    private val _lastSavedDraft = MutableStateFlow<ComposeDraft?>(null)
    val lastSavedDraft: StateFlow<ComposeDraft?> = _lastSavedDraft.asStateFlow()

    private val _draftErrorMessage = MutableStateFlow<String?>(null)
    val draftErrorMessage: StateFlow<String?> = _draftErrorMessage.asStateFlow()

    private var autosaveJob: Job? = null
    private var contentVersion: Long = 0L

    fun updateText(text: String) {
        if (_uiState.value.isPublishing) return
        mutateContent { it.copy(text = text) }
    }

    fun insertMention(userName: String = "") {
        val name = userName.trim()
        val token = if (name.isEmpty()) "@" else "@$name "
        updateText(_uiState.value.text + token)
    }

    fun insertTopic(topic: String = "话题") {
        val cleanTopic = topic.trim()
        val token = if (cleanTopic.isEmpty()) "#" else "#$cleanTopic# "
        updateText(_uiState.value.text + token)
    }

    fun addMedia(item: ComposeMediaItem) {
        val current = _uiState.value
        if (current.isPublishing || current.selectedMedia.size >= current.maxImages) return
        if (current.selectedMedia.any { it.id == item.id }) return
        mutateContent { it.copy(selectedMedia = it.selectedMedia + item) }
    }

    fun removeMedia(itemId: String) {
        val current = _uiState.value
        if (current.isPublishing || current.selectedMedia.none { it.id == itemId }) return
        mutateContent { state ->
            state.copy(selectedMedia = state.selectedMedia.filterNot { it.id == itemId })
        }
    }

    fun setVisibility(visibility: ComposeVisibility) {
        val current = _uiState.value
        if (current.isPublishing || current.visibility == visibility) return
        mutateContent { it.copy(visibility = visibility) }
    }

    /** V5 Wave 6D：「同时评论」（转发模式）开关。 */
    fun setAlsoComment(enabled: Boolean) {
        if (_uiState.value.isPublishing || _uiState.value.alsoComment == enabled) return
        _uiState.update { it.copy(alsoComment = enabled) }
        clearFailedStatus()
    }

    /** V5 Wave 6D：「同时转发」（评论模式）开关。 */
    fun setAlsoRepost(enabled: Boolean) {
        if (_uiState.value.isPublishing || _uiState.value.alsoRepost == enabled) return
        _uiState.update { it.copy(alsoRepost = enabled) }
        clearFailedStatus()
    }

    private fun clearFailedStatus() {
        if (_submitStatus.value is ComposeSubmitStatus.Failed) {
            _submitStatus.value = ComposeSubmitStatus.Idle
        }
    }

    fun submit() {
        val current = _uiState.value
        if (current.isPublishing) return
        // V5 Wave 6D：勾选双发时正文必填，给出专属失败并阻止请求；未勾选保持原行为。
        val dualPostError = when {
            current.mode == ComposeMode.REPOST && current.alsoComment && current.text.isBlank() ->
                "同时评论需要填写评论内容"
            current.mode == ComposeMode.COMMENT && current.alsoRepost && current.text.isBlank() ->
                "同时转发需要填写评论内容"
            else -> null
        }
        if (dualPostError != null) {
            _submitStatus.value = ComposeSubmitStatus.Failed(dualPostError)
            return
        }
        if (current.text.isBlank() && current.selectedMedia.isEmpty()) {
            _submitStatus.value = ComposeSubmitStatus.Failed("请输入内容或添加图片")
            return
        }

        autosaveJob?.cancel()
        _uiState.update { it.copy(isPublishing = true) }
        _submitStatus.value = ComposeSubmitStatus.Publishing

        scope.launch {
            try {
                publisher.publish(current.toSubmission(uploadQuality = uploadQualityProvider()))
                _submitStatus.value = ComposeSubmitStatus.Success
            } catch (cancellation: CancellationException) {
                _submitStatus.value = ComposeSubmitStatus.Idle
                throw cancellation
            } catch (error: Throwable) {
                _submitStatus.value = ComposeSubmitStatus.Failed(
                    error.message?.takeIf { it.isNotBlank() } ?: "发布失败，请稍后重试"
                )
                if (_isDraftDirty.value) scheduleAutosave()
            } finally {
                _uiState.update { it.copy(isPublishing = false) }
            }
        }
    }

    private fun mutateContent(transform: (ComposeUiState) -> ComposeUiState) {
        _uiState.update(transform)
        contentVersion += 1L
        if (_submitStatus.value !is ComposeSubmitStatus.Publishing) {
            _submitStatus.value = ComposeSubmitStatus.Idle
        }
        scheduleAutosave()
    }

    private fun scheduleAutosave() {
        _isDraftDirty.value = true
        _draftErrorMessage.value = null
        val version = contentVersion
        autosaveJob?.cancel()
        autosaveJob = scope.launch {
            delay(autosaveDelayMillis.coerceAtLeast(0L))
            val draft = _uiState.value.toDraft()
            try {
                draftStore.save(draft)
                _lastSavedDraft.value = draft
                if (version == contentVersion) {
                    _isDraftDirty.value = false
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                _draftErrorMessage.value = error.message?.takeIf { it.isNotBlank() }
                    ?: "草稿保存失败"
            }
        }
    }
}

private fun ComposeUiState.toDraft(): ComposeDraft = ComposeDraft(
    mode = mode,
    text = text,
    visibility = visibility,
    mediaCount = selectedMedia.size,
    imageUris = selectedMedia.map { it.id }
)

private fun ComposeUiState.toSubmission(uploadQuality: UploadQuality): ComposeSubmission = ComposeSubmission(
    mode = mode,
    text = text,
    targetPreview = targetPreview,
    media = selectedMedia,
    visibility = visibility,
    uploadQuality = uploadQuality,
    alsoComment = alsoComment,
    alsoRepost = alsoRepost
)
