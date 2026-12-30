package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.discover.DiscoverUiState
import dev.rippo.app.ui.discover.HotSearchItem
import dev.rippo.app.ui.discover.SuperTopicItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 发现页需要的外部数据；由具体数据层负责网络或本地读取。 */
interface DiscoverDataSource {
    suspend fun loadHotSearches(): List<HotSearchItem>

    suspend fun loadSuperTopics(): List<SuperTopicItem>

    suspend fun checkInSuperTopic(topicId: String)
}

/**
 * 发现页状态管理：搜索词、热搜过滤和超话签到。
 *
 * 签到采用先更新界面、后提交请求的方式；提交失败时恢复签到前的状态。
 */
class DiscoverViewModel(
    private val dataSource: DiscoverDataSource,
    private val coroutineScope: CoroutineScope? = null,
    initialHideHotBlock: Boolean = false,
    initialRecordHotSearchHistory: Boolean = true,
    initialHotSearchHistory: List<String> = emptyList(),
    private val maxHotSearchHistorySize: Int = DEFAULT_MAX_HOT_SEARCH_HISTORY,
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        DiscoverUiState(
            selectedTab = if (initialHideHotBlock) DiscoverTab.SUPER_TOPICS else DiscoverTab.HOT_SEARCH,
            hideHotBlock = initialHideHotBlock,
            recordHotSearchHistory = initialRecordHotSearchHistory,
            hotSearchHistory = initialHotSearchHistory
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(maxHotSearchHistorySize.coerceAtLeast(1)),
        )
    )
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private val _hideHotSearch = MutableStateFlow(false)
    val hideHotSearch: StateFlow<Boolean> = _hideHotSearch.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _checkingTopicIds = MutableStateFlow<Set<String>>(emptySet())
    val checkingTopicIds: StateFlow<Set<String>> = _checkingTopicIds.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private var hotSearchCache: List<HotSearchItem> = emptyList()
    private var loadJob: Job? = null

    init {
        refresh()
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun submitSearch() {
        _uiState.update { it.copy(searchQuery = it.searchQuery.trim()) }
    }

    fun setHidePromoted(hidden: Boolean) {
        _uiState.update { current ->
            current.copy(
                hidePromoted = hidden,
                hotSearches = filterHotSearches(hotSearchCache, hidden, _hideHotSearch.value)
            )
        }
    }

    fun toggleHidePromoted() {
        setHidePromoted(!_uiState.value.hidePromoted)
    }

    fun setHideHotSearch(hidden: Boolean) {
        _hideHotSearch.value = hidden
        _uiState.update { current ->
            current.copy(
                hideHotSearch = hidden,
                hotSearches = filterHotSearches(hotSearchCache, current.hidePromoted, hidden)
            )
        }
    }

    fun toggleHideHotSearch() {
        setHideHotSearch(!_hideHotSearch.value)
    }

    /** 切换发现页子标签；当 [DiscoverUiState.hideHotBlock] 开启时禁止切回热搜榜。 */
    fun selectTab(tab: DiscoverTab) {
        _uiState.update { current ->
            val resolved = if (current.hideHotBlock && tab == DiscoverTab.HOT_SEARCH) {
                DiscoverTab.SUPER_TOPICS
            } else {
                tab
            }
            current.copy(selectedTab = resolved)
        }
    }

    /** §W5D-2「隐藏热门板块」：隐藏热搜标签/面板并自动切到超话。 */
    fun setHideHotBlock(hidden: Boolean) {
        _uiState.update { current ->
            current.copy(
                hideHotBlock = hidden,
                selectedTab = if (hidden) DiscoverTab.SUPER_TOPICS else current.selectedTab
            )
        }
    }

    /** §W5E-3「记录热搜查看历史」开关。 */
    fun setRecordHotSearchHistory(enabled: Boolean) {
        _uiState.update { current ->
            current.copy(recordHotSearchHistory = enabled)
        }
    }

    /** 记录一条点击过的热搜词（开关关闭或空白时忽略，去重并置顶，上限 [maxHotSearchHistorySize]）。 */
    fun recordHotSearchItem(title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        val limit = maxHotSearchHistorySize.coerceAtLeast(1)
        _uiState.update { current ->
            if (!current.recordHotSearchHistory) return@update current
            val nextHistory = (listOf(trimmed) + current.hotSearchHistory.filterNot { it == trimmed })
                .take(limit)
            current.copy(hotSearchHistory = nextHistory)
        }
    }

    /** 清空最近热搜记录。 */
    fun clearHotSearchHistory() {
        _uiState.update { current ->
            if (current.hotSearchHistory.isEmpty()) current
            else current.copy(hotSearchHistory = emptyList())
        }
    }

    fun refresh() {
        if (_isLoading.value) return
        _isLoading.value = true
        _errorMessage.value = null
        _uiState.update { it.copy(isRefreshing = true, isLoading = true) }
        loadJob = scope.launch {
            try {
                val hotSearches = dataSource.loadHotSearches()
                val superTopics = dataSource.loadSuperTopics()
                hotSearchCache = hotSearches
                _uiState.update { current ->
                    current.copy(
                        hotSearches = filterHotSearches(
                            items = hotSearches,
                            hidePromoted = current.hidePromoted,
                            hideHotSearch = _hideHotSearch.value
                        ),
                        hideHotSearch = _hideHotSearch.value,
                        superTopics = mergeCheckInState(current.superTopics, superTopics)
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                _errorMessage.value = error.readableMessage("加载发现页失败")
            } finally {
                _isLoading.value = false
                _uiState.update { it.copy(isRefreshing = false, isLoading = false) }
            }
        }
    }

    fun checkInSuperTopic(topicId: String) {
        val current = _uiState.value.superTopics.firstOrNull { it.id == topicId } ?: return
        if (current.isCheckedIn || topicId in _checkingTopicIds.value) return

        _checkingTopicIds.update { it + topicId }
        _errorMessage.value = null
        updateTopicCheckIn(topicId, checkedIn = true)

        scope.launch {
            try {
                dataSource.checkInSuperTopic(topicId)
            } catch (cancellation: CancellationException) {
                updateTopicCheckIn(topicId, checkedIn = false)
                throw cancellation
            } catch (error: Throwable) {
                updateTopicCheckIn(topicId, checkedIn = false)
                _errorMessage.value = error.readableMessage("签到失败，请稍后重试")
            } finally {
                _checkingTopicIds.update { it - topicId }
            }
        }
    }

    private fun updateTopicCheckIn(topicId: String, checkedIn: Boolean) {
        _uiState.update { current ->
            current.copy(
                superTopics = current.superTopics.map { topic ->
                    if (topic.id == topicId) topic.copy(isCheckedIn = checkedIn) else topic
                }
            )
        }
    }

    private fun filterHotSearches(
        items: List<HotSearchItem>,
        hidePromoted: Boolean,
        hideHotSearch: Boolean
    ): List<HotSearchItem> {
        if (hideHotSearch) return emptyList()
        return if (hidePromoted) items.filterNot { it.isPromoted } else items
    }

    private fun mergeCheckInState(
        previous: List<SuperTopicItem>,
        latest: List<SuperTopicItem>
    ): List<SuperTopicItem> {
        val checkedIds = previous.asSequence()
            .filter { it.isCheckedIn }
            .map { it.id }
            .toSet()
        return latest.map { topic ->
            if (topic.id in checkedIds) topic.copy(isCheckedIn = true) else topic
        }
    }

    companion object {
        const val DEFAULT_MAX_HOT_SEARCH_HISTORY = 12
    }
}

private fun Throwable.readableMessage(fallback: String): String {
    return message?.takeIf { it.isNotBlank() } ?: fallback
}
