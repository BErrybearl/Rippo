package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.data.api.FavoritesPage
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.RippoPost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 收藏页远端入口；生产由 [WeiboActionApi] 适配，测试可替换为离线假实现。 */
interface FavoritesDataSource {
    suspend fun loadFavorites(page: Int): List<RippoPost>

    /** 分页加载入口；默认包装 [loadFavorites] 以兼容既有实现与测试替身。 */
    suspend fun loadFavoritesPage(page: Int): FavoritesPage {
        val posts = loadFavorites(page)
        return FavoritesPage(
            posts = posts,
            page = page,
            totalCount = null,
            hasMore = posts.isNotEmpty(),
        )
    }

    suspend fun unfavorite(postId: String)
}

/** 把 [WeiboActionApi] 的收藏分页/取消收藏接口适配给收藏页。 */
class WeiboFavoritesDataSource(
    private val actionApi: WeiboActionApi
) : FavoritesDataSource {
    override suspend fun loadFavorites(page: Int): List<RippoPost> =
        actionApi.fetchFavorites(page = page)

    override suspend fun loadFavoritesPage(page: Int): FavoritesPage =
        actionApi.fetchFavoritesPage(page = page)

    override suspend fun unfavorite(postId: String) {
        actionApi.setFavorite(postId = postId, favorite = false)
    }
}

/** 收藏页界面状态；`hasLoaded` 区分首屏加载与真实空态。 */
data class FavoritesUiState(
    val posts: List<RippoPost> = emptyList(),
    val currentPage: Int = 0,
    val totalCount: Int? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val hasLoaded: Boolean = false,
    val errorMessage: String? = null,
    val loadMoreError: String? = null,
    val removingPostIds: Set<String> = emptySet(),
    val actionError: String? = null,
) {
    /** 与 [posts] 同源的只读别名，便于分页调用方读取。 */
    val items: List<RippoPost>
        get() = posts
}

/**
 * 收藏页状态管理：
 * - `refresh()` 从第 1 页重置加载，支持多页继续拉取（无页数/条数硬上限）；
 * - `loadMore()` 内置单飞保护、按 `post.id` 去重、空页/零新增停止与错误循环锁；
 * - 取消收藏成功后即时从列表移除并扣减总数，失败保留原条目并用固定人话文案提示。
 */
class FavoritesViewModel(
    private val dataSource: FavoritesDataSource?,
    private val coroutineScope: CoroutineScope? = null,
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScope ?: viewModelScope

    private val _state = MutableStateFlow(FavoritesUiState())
    val state: StateFlow<FavoritesUiState> = _state.asStateFlow()

    private var refreshGeneration: Int = 0
    private var loadMoreErrorLocked: Boolean = false

    init {
        refresh()
    }

    fun refresh() {
        if (_state.value.isLoading) return
        val source = dataSource
        if (source == null) {
            loadMoreErrorLocked = false
            _state.update {
                it.copy(
                    currentPage = 0,
                    totalCount = null,
                    isLoading = false,
                    isLoadingMore = false,
                    hasMore = false,
                    hasLoaded = true,
                    errorMessage = "收藏功能暂不可用，请稍后重试。",
                    loadMoreError = null,
                )
            }
            return
        }
        val generation = ++refreshGeneration
        loadMoreErrorLocked = false
        _state.update {
            it.copy(
                isLoading = true,
                isLoadingMore = false,
                errorMessage = null,
                loadMoreError = null,
            )
        }
        scope.launch {
            try {
                val page = source.loadFavoritesPage(page = 1)
                if (generation != refreshGeneration) return@launch
                val deduped = deduplicatePosts(page.posts)
                val resolvedTotal = page.totalCount?.takeIf { it >= 0 }
                val canLoadMore = deduped.isNotEmpty() &&
                    page.hasMore &&
                    (resolvedTotal == null || resolvedTotal == 0 || deduped.size < resolvedTotal)
                _state.update {
                    it.copy(
                        posts = deduped,
                        currentPage = 1,
                        totalCount = resolvedTotal,
                        isLoading = false,
                        isLoadingMore = false,
                        hasMore = canLoadMore,
                        hasLoaded = true,
                        errorMessage = null,
                        loadMoreError = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (generation != refreshGeneration) return@launch
                _state.update {
                    it.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        hasLoaded = true,
                        errorMessage = error.favoriteErrorMessage("收藏加载失败，请稍后重试。"),
                    )
                }
            }
        }
    }

    /** 加载下一页收藏；受单飞锁、无更多、零新增保护与翻页错误锁约束。 */
    fun loadMore() {
        val current = _state.value
        if (current.isLoading ||
            current.isLoadingMore ||
            !current.hasMore ||
            loadMoreErrorLocked
        ) {
            return
        }
        val source = dataSource ?: return
        val nextPage = (current.currentPage.coerceAtLeast(1)) + 1
        val generation = refreshGeneration

        _state.update {
            it.copy(
                isLoadingMore = true,
                loadMoreError = null,
            )
        }
        scope.launch {
            try {
                val page = source.loadFavoritesPage(page = nextPage)
                if (generation != refreshGeneration) return@launch
                _state.update { latest ->
                    val seen = latest.posts.mapTo(LinkedHashSet()) { it.id }
                    val merged = ArrayList<RippoPost>(latest.posts.size + page.posts.size)
                    merged.addAll(latest.posts)
                    var addedCount = 0
                    for (post in page.posts) {
                        if (post.id.isBlank()) continue
                        if (seen.add(post.id)) {
                            merged.add(post)
                            addedCount++
                        }
                    }
                    val resolvedTotal = page.totalCount?.takeIf { it >= 0 } ?: latest.totalCount
                    val canLoadMore = page.posts.isNotEmpty() &&
                        addedCount > 0 &&
                        page.hasMore &&
                        (resolvedTotal == null || resolvedTotal == 0 || merged.size < resolvedTotal)
                    latest.copy(
                        posts = merged,
                        currentPage = if (addedCount > 0) nextPage else latest.currentPage,
                        totalCount = resolvedTotal,
                        isLoadingMore = false,
                        hasMore = canLoadMore,
                        loadMoreError = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (generation != refreshGeneration) return@launch
                loadMoreErrorLocked = true
                _state.update {
                    it.copy(
                        isLoadingMore = false,
                        loadMoreError = error.favoriteErrorMessage("加载更多收藏失败，请稍后重试。"),
                    )
                }
            }
        }
    }

    /** 解除翻页错误锁并重试当前下一页。 */
    fun retryLoadMore() {
        loadMoreErrorLocked = false
        loadMore()
    }

    fun removeFavorite(postId: String) {
        if (postId.isBlank()) return
        val current = _state.value
        if (postId in current.removingPostIds) return
        if (current.posts.none { it.id == postId }) return
        val source = dataSource
        if (source == null) {
            _state.update { it.copy(actionError = "取消收藏失败，请稍后重试。") }
            return
        }
        _state.update {
            it.copy(
                removingPostIds = it.removingPostIds + postId,
                actionError = null,
            )
        }
        scope.launch {
            try {
                source.unfavorite(postId)
                _state.update { state ->
                    val filtered = state.posts.filterNot { it.id == postId }
                    val removed = filtered.size != state.posts.size
                    state.copy(
                        posts = filtered,
                        totalCount = if (removed) {
                            state.totalCount?.let { (it - 1).coerceAtLeast(filtered.size) }
                        } else {
                            state.totalCount
                        },
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        actionError = error.favoriteErrorMessage("取消收藏失败，请稍后重试。")
                    )
                }
            } finally {
                _state.update {
                    it.copy(removingPostIds = it.removingPostIds - postId)
                }
            }
        }
    }

    fun dismissActionError() {
        _state.update { it.copy(actionError = null) }
    }

    private fun deduplicatePosts(posts: List<RippoPost>): List<RippoPost> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<RippoPost>(posts.size)
        for (post in posts) {
            if (post.id.isBlank()) continue
            if (seen.add(post.id)) {
                result.add(post)
            }
        }
        return result
    }

    private fun Throwable.favoriteErrorMessage(fallback: String): String {
        val kind = OnlineFailureKind.fromThrowable(this)
        return if (kind == OnlineFailureKind.UNKNOWN) fallback else kind.userMessage
    }
}
