package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.data.api.FollowListPage
import dev.rippo.app.data.api.FollowUserMeta
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.RippoUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val FOLLOW_LIST_UNAVAILABLE_MESSAGE = "关注与粉丝列表暂不可用，请稍后重试。"
const val FOLLOW_LIST_MISSING_UID_MESSAGE = "缺少用户信息，无法加载列表。"

/** 关注/粉丝列表数据入口；生产由 [WeiboActionApi] 适配，测试可注入离线实现。 */
interface FollowListDataSource {
    suspend fun fetchFollowList(
        uid: String,
        isFollowers: Boolean,
        page: Int = 1,
    ): FollowListPage

    /**
     * 支持游标（如移动端 64 位 `since_id`）与桌面端优先策略的分页入口。
     * 默认委托 [fetchFollowList]，保持既有实现与测试替身兼容。
     */
    suspend fun fetchFollowListPage(
        uid: String,
        isFollowers: Boolean,
        page: Int = 1,
        cursor: String? = null,
        preferDesktop: Boolean = true,
    ): FollowListPage = fetchFollowList(
        uid = uid,
        isFollowers = isFollowers,
        page = page,
    )

    /** 关注或取消关注目标用户；默认返回 false，便于既有测试替身兼容。 */
    suspend fun setFollow(uid: String, follow: Boolean): Boolean = false
}

/** 生产适配器：优先走桌面端 `/ajax/friendships/friends`，失败或首屏空回退移动端容器接口。 */
class WeiboFollowListDataSource(
    private val actionApi: WeiboActionApi,
) : FollowListDataSource {
    override suspend fun fetchFollowList(
        uid: String,
        isFollowers: Boolean,
        page: Int,
    ): FollowListPage = actionApi.fetchFollowList(
        uid = uid,
        isFollowers = isFollowers,
        page = page,
        preferDesktop = true,
    )

    override suspend fun fetchFollowListPage(
        uid: String,
        isFollowers: Boolean,
        page: Int,
        cursor: String?,
        preferDesktop: Boolean,
    ): FollowListPage = actionApi.fetchFollowList(
        uid = uid,
        isFollowers = isFollowers,
        page = page,
        cursor = cursor,
        preferDesktop = preferDesktop,
    )

    override suspend fun setFollow(uid: String, follow: Boolean): Boolean =
        actionApi.setFollowUser(uid = uid, follow = follow)
}

/** 关注/粉丝列表不可变界面状态。 */
data class FollowListUiState(
    val users: List<RippoUser> = emptyList(),
    val userMeta: Map<String, FollowUserMeta> = emptyMap(),
    val totalCount: Int? = null,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val hasLoaded: Boolean = false,
    val errorKind: OnlineFailureKind? = null,
    val errorMessage: String? = null,
    val loadMoreErrorMessage: String? = null,
    val updatingFollowUids: Set<String> = emptySet(),
    val actionMessage: String? = null,
    val actionMessageId: Long = 0L,
)

/**
 * 关注/粉丝列表状态管理：
 * - 首次与下拉刷新请求第 1 页并重置分页游标、去重集与错误锁；
 * - 完整支持页码与非整型 `since_id` 游标续翻，不在短页（<20）或固定页数上限处提前截断；
 * - `loadMore()` 内置单飞、游标防环、零新增停止与错误循环锁（失败后须用户显式重试或下拉刷新）；
 * - 严格传播 [CancellationException]，失败只展示 [OnlineFailureKind] 固定人话文案。
 */
class FollowListViewModel(
    private val uid: String,
    private val isFollowers: Boolean,
    private val dataSource: FollowListDataSource?,
    private val coroutineScope: CoroutineScope? = null,
    private val expectedTotalCount: Int? = null,
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScope ?: viewModelScope

    private val _state = MutableStateFlow(FollowListUiState())
    val state: StateFlow<FollowListUiState> = _state.asStateFlow()

    private var nextPage: Int? = 1
    private var nextCursor: String? = null
    private var useDesktopForNext: Boolean = true
    private var loadMoreErrorLocked: Boolean = false
    private var refreshGeneration: Int = 0
    private val visitedCursors = HashSet<String>()

    init {
        refresh()
    }

    /** 刷新第 1 页；已有列表时保留现有内容并进入下拉刷新态。 */
    fun refresh() {
        val current = _state.value
        if (current.isLoading || current.isRefreshing) return

        val trimmedUid = uid.trim()
        if (trimmedUid.isEmpty()) {
            nextPage = null
            nextCursor = null
            visitedCursors.clear()
            loadMoreErrorLocked = false
            _state.update {
                it.copy(
                    isLoading = false,
                    isRefreshing = false,
                    isLoadingMore = false,
                    hasMore = false,
                    hasLoaded = true,
                    errorKind = OnlineFailureKind.UNKNOWN,
                    errorMessage = FOLLOW_LIST_MISSING_UID_MESSAGE,
                    loadMoreErrorMessage = null,
                )
            }
            return
        }

        val source = dataSource
        if (source == null) {
            nextPage = null
            nextCursor = null
            visitedCursors.clear()
            loadMoreErrorLocked = false
            _state.update {
                it.copy(
                    isLoading = false,
                    isRefreshing = false,
                    isLoadingMore = false,
                    hasMore = false,
                    hasLoaded = true,
                    errorKind = OnlineFailureKind.UNKNOWN,
                    errorMessage = FOLLOW_LIST_UNAVAILABLE_MESSAGE,
                    loadMoreErrorMessage = null,
                )
            }
            return
        }

        val hasExisting = current.users.isNotEmpty()
        val generation = ++refreshGeneration
        loadMoreErrorLocked = false
        nextCursor = null
        useDesktopForNext = true
        visitedCursors.clear()
        _state.update {
            it.copy(
                isLoading = !hasExisting,
                isRefreshing = hasExisting,
                isLoadingMore = false,
                errorKind = null,
                errorMessage = null,
                loadMoreErrorMessage = null,
            )
        }

        scope.launch {
            try {
                val page = source.fetchFollowListPage(
                    uid = trimmedUid,
                    isFollowers = isFollowers,
                    page = 1,
                    cursor = null,
                    preferDesktop = true,
                )
                if (generation != refreshGeneration) return@launch
                visitedCursors.add("page:1")
                val deduped = deduplicateUsers(page.users)
                val resolvedTotal = resolveTotalCount(page.totalCount, null)
                val resolvedNextCursor = page.nextCursor?.trim()?.takeIf { it.isNotEmpty() }
                val hasNextTarget = if (resolvedNextCursor != null) {
                    resolvedNextCursor != "1" && resolvedNextCursor !in visitedCursors
                } else {
                    page.nextPage != null && page.nextPage != 1
                }
                val canLoadMore = deduped.isNotEmpty() &&
                    page.hasMore &&
                    hasNextTarget &&
                    (resolvedTotal == null || resolvedTotal <= 0 || deduped.size < resolvedTotal)
                useDesktopForNext = page.usedDesktop
                nextPage = if (canLoadMore) (page.nextPage ?: 2) else null
                nextCursor = if (canLoadMore) resolvedNextCursor else null
                _state.update {
                    it.copy(
                        users = deduped,
                        userMeta = page.userMeta,
                        totalCount = resolvedTotal,
                        isLoading = false,
                        isRefreshing = false,
                        isLoadingMore = false,
                        hasMore = canLoadMore,
                        hasLoaded = true,
                        errorKind = null,
                        errorMessage = null,
                        loadMoreErrorMessage = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (generation != refreshGeneration) return@launch
                val kind = OnlineFailureKind.fromThrowable(error)
                _state.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        isLoadingMore = false,
                        hasLoaded = true,
                        errorKind = kind,
                        errorMessage = kind.userMessage,
                    )
                }
            }
        }
    }

    /** 加载下一页；受并发、无更多、游标防环与错误循环锁保护。 */
    fun loadMore() {
        val current = _state.value
        if (current.isLoading ||
            current.isRefreshing ||
            current.isLoadingMore ||
            !current.hasMore ||
            loadMoreErrorLocked
        ) {
            return
        }
        val pageToLoad = nextPage ?: return
        val cursorToLoad = nextCursor
        val trimmedUid = uid.trim()
        val source = dataSource ?: return
        if (trimmedUid.isEmpty()) return
        val generation = refreshGeneration

        _state.update {
            it.copy(
                isLoadingMore = true,
                loadMoreErrorMessage = null,
            )
        }

        scope.launch {
            try {
                val page = source.fetchFollowListPage(
                    uid = trimmedUid,
                    isFollowers = isFollowers,
                    page = pageToLoad,
                    cursor = cursorToLoad,
                    preferDesktop = useDesktopForNext,
                )
                if (generation != refreshGeneration) return@launch
                visitedCursors.add(cursorToLoad ?: "page:$pageToLoad")
                val latest = _state.value
                val existingKeys = latest.users.mapTo(LinkedHashSet(), ::userDedupKey)
                val merged = latest.users.toMutableList()
                var addedCount = 0
                for (user in page.users) {
                    if (user.id.isBlank() && user.screenName.isBlank()) continue
                    val key = userDedupKey(user)
                    if (existingKeys.add(key)) {
                        merged.add(user)
                        addedCount++
                    }
                }
                val mergedMeta = latest.userMeta + page.userMeta
                val resolvedTotal = resolveTotalCount(page.totalCount, latest.totalCount)
                val resolvedNextCursor = page.nextCursor?.trim()?.takeIf { it.isNotEmpty() }
                val hasNextTarget = if (resolvedNextCursor != null) {
                    resolvedNextCursor != cursorToLoad && resolvedNextCursor !in visitedCursors
                } else {
                    page.nextPage != null &&
                        page.nextPage != pageToLoad &&
                        "page:${page.nextPage}" !in visitedCursors
                }
                val canLoadMore = page.users.isNotEmpty() &&
                    addedCount > 0 &&
                    page.hasMore &&
                    hasNextTarget &&
                    (resolvedTotal == null || resolvedTotal <= 0 || merged.size < resolvedTotal)
                useDesktopForNext = page.usedDesktop
                nextPage = if (canLoadMore) (page.nextPage ?: (pageToLoad + 1)) else null
                nextCursor = if (canLoadMore) resolvedNextCursor else null
                _state.update {
                    it.copy(
                        users = merged,
                        userMeta = mergedMeta,
                        totalCount = resolvedTotal,
                        isLoadingMore = false,
                        hasMore = canLoadMore,
                        loadMoreErrorMessage = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (generation != refreshGeneration) return@launch
                val kind = OnlineFailureKind.fromThrowable(error)
                loadMoreErrorLocked = true
                _state.update {
                    it.copy(
                        isLoadingMore = false,
                        loadMoreErrorMessage = kind.userMessage,
                    )
                }
            }
        }
    }

    /** 解除翻页错误循环锁并显式重试当前下一页。 */
    fun retryLoadMore() {
        loadMoreErrorLocked = false
        loadMore()
    }

    /** 乐观更新单行关注状态；失败或返回 false 时立即回滚并给出提示文案。 */
    fun setFollow(targetUid: String, follow: Boolean) {
        val normalizedUid = targetUid.trim()
        if (normalizedUid.isEmpty()) return
        val source = dataSource ?: return
        val current = _state.value
        if (normalizedUid in current.updatingFollowUids) return

        val hadPreviousMeta = current.userMeta.containsKey(normalizedUid)
        val previousMeta = current.userMeta[normalizedUid]
        val updatedMeta = (previousMeta ?: FollowUserMeta()).copy(following = follow)
        _state.update { state ->
            state.copy(
                userMeta = state.userMeta + (normalizedUid to updatedMeta),
                updatingFollowUids = state.updatingFollowUids + normalizedUid,
            )
        }

        scope.launch {
            val failureMessage = try {
                val ok = source.setFollow(normalizedUid, follow)
                if (ok) null else if (follow) "关注失败，请稍后重试" else "取消关注失败，请稍后重试"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                when (OnlineFailureKind.fromThrowable(error)) {
                    OnlineFailureKind.NEED_LOGIN -> "登录状态已失效，请重新登录后重试"
                    OnlineFailureKind.OFFLINE -> "网络连接不可用，请检查网络后重试"
                    else -> if (follow) "关注失败，请稍后重试" else "取消关注失败，请稍后重试"
                }
            }

            _state.update { state ->
                val nextMeta = if (failureMessage == null) {
                    state.userMeta
                } else if (hadPreviousMeta && previousMeta != null) {
                    state.userMeta + (normalizedUid to previousMeta)
                } else {
                    state.userMeta - normalizedUid
                }
                state.copy(
                    userMeta = nextMeta,
                    updatingFollowUids = state.updatingFollowUids - normalizedUid,
                    actionMessage = failureMessage ?: if (follow) "已关注" else "已取消关注",
                    actionMessageId = state.actionMessageId + 1L,
                )
            }
        }
    }

    /** 消费一次性操作提示文案。 */
    fun clearActionMessage() {
        _state.update { it.copy(actionMessage = null) }
    }

    private fun resolveTotalCount(pageTotal: Int?, previousTotal: Int?): Int? {
        pageTotal?.takeIf { it > 0 }?.let { return it }
        previousTotal?.takeIf { it > 0 }?.let { return it }
        expectedTotalCount?.takeIf { it > 0 }?.let { return it }
        return null
    }

    private fun deduplicateUsers(users: List<RippoUser>): List<RippoUser> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<RippoUser>(users.size)
        for (user in users) {
            if (user.id.isBlank() && user.screenName.isBlank()) continue
            if (seen.add(userDedupKey(user))) {
                result.add(user)
            }
        }
        return result
    }

    private fun userDedupKey(user: RippoUser): String =
        user.id.ifBlank { "name:${user.screenName.lowercase()}" }
}
