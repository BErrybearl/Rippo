package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.repo.RippoDraft
import dev.rippo.app.data.repo.RoomDraftStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 草稿箱本地入口；生产由 [RoomDraftStore] 适配，测试可替换为离线假实现。 */
interface DraftsDataSource {
    fun observe(accountUid: String): Flow<List<RippoDraft>>

    suspend fun delete(id: Long): Boolean

    suspend fun clear(accountUid: String): Int
}

/** 把 [RoomDraftStore] 的当前账号草稿流与删除/清空接口适配给草稿箱。 */
class RoomDraftsDataSource(
    private val store: RoomDraftStore
) : DraftsDataSource {
    override fun observe(accountUid: String): Flow<List<RippoDraft>> =
        store.observe(accountUid)

    override suspend fun delete(id: Long): Boolean = store.delete(id)

    override suspend fun clear(accountUid: String): Int = store.clear(accountUid)
}

/** 草稿箱界面状态。 */
data class DraftsUiState(
    val drafts: List<RippoDraft> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val actionError: String? = null,
    val deletingIds: Set<Long> = emptySet(),
    val isClearing: Boolean = false,
)

/**
 * 草稿箱状态管理：只观察当前账号的 [RippoDraft] 流；单条删除与清空均落在当前账号，
 * 失败保留原有列表并展示固定人话提示。
 */
class DraftsViewModel(
    private val accountUid: String,
    private val dataSource: DraftsDataSource?,
    private val coroutineScope: CoroutineScope? = null,
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScope ?: viewModelScope

    private val _state = MutableStateFlow(DraftsUiState())
    val state: StateFlow<DraftsUiState> = _state.asStateFlow()

    private var observeJob: Job? = null

    init {
        observeDrafts()
    }

    fun retry() {
        if (_state.value.isLoading) return
        _state.update { it.copy(isLoading = true, errorMessage = null) }
        observeDrafts()
    }

    private fun observeDrafts() {
        observeJob?.cancel()
        val source = dataSource
        if (source == null) {
            _state.update {
                it.copy(
                    isLoading = false,
                    errorMessage = "草稿箱暂不可用，请稍后重试。",
                )
            }
            return
        }
        observeJob = scope.launch {
            try {
                source.observe(accountUid).collect { drafts ->
                    _state.update {
                        it.copy(
                            drafts = drafts,
                            isLoading = false,
                            errorMessage = null,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = error.draftErrorMessage("草稿加载失败，请稍后重试。"),
                    )
                }
            }
        }
    }

    fun deleteDraft(id: Long) {
        val current = _state.value
        if (id in current.deletingIds) return
        val source = dataSource
        if (source == null) {
            _state.update { it.copy(actionError = "删除草稿失败，请稍后重试。") }
            return
        }
        _state.update {
            it.copy(
                deletingIds = it.deletingIds + id,
                actionError = null,
            )
        }
        scope.launch {
            try {
                source.delete(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        actionError = error.draftErrorMessage("删除草稿失败，请稍后重试。")
                    )
                }
            } finally {
                _state.update {
                    it.copy(deletingIds = it.deletingIds - id)
                }
            }
        }
    }

    fun clearDrafts() {
        if (_state.value.isClearing) return
        val source = dataSource
        if (source == null) {
            _state.update { it.copy(actionError = "清空草稿失败，请稍后重试。") }
            return
        }
        _state.update {
            it.copy(
                isClearing = true,
                actionError = null,
            )
        }
        scope.launch {
            try {
                source.clear(accountUid)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        actionError = error.draftErrorMessage("清空草稿失败，请稍后重试。")
                    )
                }
            } finally {
                _state.update { it.copy(isClearing = false) }
            }
        }
    }

    fun dismissActionError() {
        _state.update { it.copy(actionError = null) }
    }

    private fun Throwable.draftErrorMessage(fallback: String): String {
        val kind = OnlineFailureKind.fromThrowable(this)
        return if (kind == OnlineFailureKind.UNKNOWN) fallback else kind.userMessage
    }
}
