package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.data.api.SuperTopicSummary
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.RippoPost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val SUPER_TOPIC_UNAVAILABLE_MESSAGE = "超话服务暂不可用，请稍后重试"
const val SUPER_TOPIC_MISSING_NAME_MESSAGE = "未提供超话信息，无法加载贴流"
const val SUPER_TOPIC_LOAD_ERROR_MESSAGE = "加载超话失败，请检查网络后重试"
const val SUPER_TOPIC_CHECKIN_SUCCESS_MESSAGE = "签到成功"
const val SUPER_TOPIC_CHECKIN_ERROR_MESSAGE = "签到失败，请稍后重试"
const val SUPER_TOPIC_FALLBACK_REASON_NOT_FOUND = "未找到我的超话，已展示相关微博；当前不可签到"
const val SUPER_TOPIC_FALLBACK_REASON_LOAD_FAILED = "读取我的超话失败，已展示相关微博；当前不可签到"

/** 超话贴流不可变状态：解析结果、帖子列表、签到态与错误态。 */
data class SuperTopicFeedUiState(
    val topicName: String = "超话",
    val containerId: String = "",
    val posts: List<RippoPost> = emptyList(),
    val hasResolved: Boolean = false,
    val isFallback: Boolean = false,
    val checkInDisabledReason: String? = null,
    val isCheckedIn: Boolean = false,
    val isCheckingIn: Boolean = false,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val checkInMessage: String? = null,
)

/** 超话贴流数据入口：与 [WeiboActionApi] 的公开读/签到方法一一对应，便于离线测试。 */
interface SuperTopicFeedDataSource {
    suspend fun fetchMySuperTopics(): List<SuperTopicSummary>

    suspend fun fetchSuperTopicFeed(containerId: String, sinceId: String? = null): List<RippoPost>

    suspend fun searchPosts(query: String, page: Int = 1): List<RippoPost>

    suspend fun checkInSuperTopic(containerId: String)
}

/** 生产适配器：仅转发到 [WeiboActionApi]，不在页面层拼 URL 或解析微博 JSON。 */
class WeiboSuperTopicFeedDataSource(
    private val actionApi: WeiboActionApi,
) : SuperTopicFeedDataSource {
    override suspend fun fetchMySuperTopics(): List<SuperTopicSummary> =
        actionApi.fetchMySuperTopics()

    override suspend fun fetchSuperTopicFeed(containerId: String, sinceId: String?): List<RippoPost> =
        actionApi.fetchSuperTopicFeed(containerId = containerId, sinceId = sinceId)

    override suspend fun searchPosts(query: String, page: Int): List<RippoPost> =
        actionApi.searchPosts(query = query, page = page)

    override suspend fun checkInSuperTopic(containerId: String) =
        actionApi.checkInSuperTopic(containerId)
}

/**
 * 超话贴流与一键签到状态管理。
 *
 * - [containerId] 非空时直接拉取 `fetchSuperTopicFeed`，并允许签到。
 * - [containerId] 为空时从 `fetchMySuperTopics` 按 [topicName] 规范化名称匹配；
 *   匹配不到（或读取我的超话失败）时安全回退到 `searchPosts("#name#")`，
 *   此时明确禁用签到并给出原因，绝不对未知/搜索结果 containerId 发签到请求。
 * - 签到只在 [SuperTopicFeedDataSource.checkInSuperTopic] 成功后置已签到；
 *   失败保留未签到并可重试，成功状态在同 containerId 刷新后仍保留。
 */
class SuperTopicFeedViewModel(
    private val dataSource: SuperTopicFeedDataSource?,
    private val containerId: String? = null,
    private val topicName: String = "",
    private val coroutineScope: CoroutineScope? = null,
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScope ?: viewModelScope

    private val inputTopicName: String = topicName.trim()
    private val _uiState = MutableStateFlow(
        SuperTopicFeedUiState(topicName = inputTopicName.ifBlank { "超话" })
    )
    val uiState: StateFlow<SuperTopicFeedUiState> = _uiState.asStateFlow()

    private var checkedInContainerId: String? = null

    init {
        refresh()
    }

    /** 重新解析超话并刷新贴流；已有内容时保留到新结果返回，失败时保留旧贴流并显示错误条。 */
    fun refresh() {
        val current = _uiState.value
        if (current.isLoading || current.isRefreshing) return

        val source = dataSource
        if (source == null) {
            _uiState.update {
                it.copy(
                    posts = emptyList(),
                    containerId = "",
                    hasResolved = false,
                    isFallback = false,
                    isCheckedIn = false,
                    isCheckingIn = false,
                    isLoading = false,
                    isRefreshing = false,
                    checkInDisabledReason = null,
                    checkInMessage = null,
                    errorMessage = SUPER_TOPIC_UNAVAILABLE_MESSAGE,
                )
            }
            return
        }

        val hasResolved = current.hasResolved
        _uiState.update {
            it.copy(
                isLoading = !hasResolved,
                isRefreshing = hasResolved,
                errorMessage = null,
                checkInMessage = null,
            )
        }

        scope.launch {
            try {
                when (val resolution = resolveTarget(source)) {
                    is SuperTopicResolution.Failure -> {
                        _uiState.update {
                            it.copy(
                                topicName = inputTopicName.ifBlank { "超话" },
                                containerId = "",
                                posts = emptyList(),
                                hasResolved = false,
                                isFallback = false,
                                isCheckedIn = false,
                                checkInDisabledReason = null,
                                errorMessage = resolution.message,
                            )
                        }
                    }

                    is SuperTopicResolution.Fallback -> {
                        val posts = source.searchPosts(query = resolution.query, page = 1)
                        _uiState.update {
                            it.copy(
                                topicName = inputTopicName.ifBlank { "超话" },
                                containerId = "",
                                posts = posts,
                                hasResolved = true,
                                isFallback = true,
                                isCheckedIn = false,
                                checkInDisabledReason = resolution.reason,
                                errorMessage = null,
                            )
                        }
                    }

                    is SuperTopicResolution.Resolved -> {
                        val posts = source.fetchSuperTopicFeed(
                            containerId = resolution.containerId,
                            sinceId = null,
                        )
                        _uiState.update {
                            it.copy(
                                topicName = inputTopicName.ifBlank {
                                    resolution.matchedName?.trim().orEmpty().ifBlank { "超话" }
                                },
                                containerId = resolution.containerId,
                                posts = posts,
                                hasResolved = true,
                                isFallback = false,
                                isCheckedIn = checkedInContainerId == resolution.containerId ||
                                    resolution.initialCheckedIn,
                                checkInDisabledReason = null,
                                errorMessage = null,
                            )
                        }
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                _uiState.update { it.copy(errorMessage = SUPER_TOPIC_LOAD_ERROR_MESSAGE) }
            } finally {
                _uiState.update { it.copy(isLoading = false, isRefreshing = false) }
            }
        }
    }

    /** 一键签到：仅在已解析出真实 containerId 且非回退态时允许；成功后更新已签到状态。 */
    fun checkIn() {
        val current = _uiState.value
        val source = dataSource ?: return
        val targetId = current.containerId.trim()
        if (targetId.isEmpty()) return
        if (current.isFallback || current.checkInDisabledReason != null) return
        if (current.isCheckedIn || current.isCheckingIn) return
        if (current.isLoading || current.isRefreshing) return

        _uiState.update { it.copy(isCheckingIn = true, checkInMessage = null) }
        scope.launch {
            try {
                source.checkInSuperTopic(targetId)
                checkedInContainerId = targetId
                _uiState.update {
                    if (it.containerId.trim() == targetId) {
                        it.copy(
                            isCheckedIn = true,
                            isCheckingIn = false,
                            checkInMessage = SUPER_TOPIC_CHECKIN_SUCCESS_MESSAGE,
                        )
                    } else {
                        it.copy(isCheckingIn = false)
                    }
                }
            } catch (cancellation: CancellationException) {
                _uiState.update { it.copy(isCheckingIn = false) }
                throw cancellation
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(
                        isCheckedIn = false,
                        isCheckingIn = false,
                        checkInMessage = SUPER_TOPIC_CHECKIN_ERROR_MESSAGE,
                    )
                }
            }
        }
    }

    private suspend fun resolveTarget(source: SuperTopicFeedDataSource): SuperTopicResolution {
        val directContainerId = containerId?.trim().orEmpty()
        if (directContainerId.isNotEmpty()) {
            return SuperTopicResolution.Resolved(
                containerId = directContainerId,
                matchedName = null,
                initialCheckedIn = false,
            )
        }

        val cleanName = topicName.trim().trim('#').trim()
        if (cleanName.isEmpty()) {
            return SuperTopicResolution.Failure(SUPER_TOPIC_MISSING_NAME_MESSAGE)
        }

        val topics: List<SuperTopicSummary>? = try {
            source.fetchMySuperTopics()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            null
        }
        val normalized = normalizeSuperTopicName(cleanName)
        val matched = topics?.firstOrNull { topic ->
            topic.id.isNotBlank() && normalizeSuperTopicName(topic.name) == normalized
        }
        if (matched != null) {
            return SuperTopicResolution.Resolved(
                containerId = matched.id.trim(),
                matchedName = matched.name,
                initialCheckedIn = matched.isCheckedIn,
            )
        }

        return SuperTopicResolution.Fallback(
            query = "#$cleanName#",
            reason = if (topics == null) {
                SUPER_TOPIC_FALLBACK_REASON_LOAD_FAILED
            } else {
                SUPER_TOPIC_FALLBACK_REASON_NOT_FOUND
            },
        )
    }

    private sealed interface SuperTopicResolution {
        data class Resolved(
            val containerId: String,
            val matchedName: String?,
            val initialCheckedIn: Boolean,
        ) : SuperTopicResolution
        data class Fallback(val query: String, val reason: String) : SuperTopicResolution
        data class Failure(val message: String) : SuperTopicResolution
    }
}

/** 超话名称规范化：去首尾空白与 # 并忽略大小写，用于 my-topics 精确匹配。 */
fun normalizeSuperTopicName(raw: String): String =
    raw.trim().trim('#').trim().lowercase()
