package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.profile.BrowseHistoryItem
import dev.rippo.app.ui.profile.ProfileHubTab
import dev.rippo.app.ui.profile.ProfileUiState
import dev.rippo.app.ui.profile.ReadLaterItem
import dev.rippo.app.ui.profile.extractAlbumMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 单个账号的公开资料和统计数据。 */
data class ProfileAccountDetails(
    val user: RippoUser,
    val bio: String = "",
    val followingCount: Int = 0,
    val followersCount: Int = 0,
    val favoritesCount: Int = 0,
    val draftsCount: Int = 0,
    val weiboCount: Int? = null,
    val gender: String? = null,
    val location: String = "",
)

/** 账号页的数据层返回值。 */
data class ProfileSnapshot(
    val activeAccount: ProfileAccountDetails,
    val accounts: List<AccountSummary> = emptyList()
)

/** 本地保存的两类内容列表。 */
data class ProfileLocalItems(
    val readLaterItems: List<ReadLaterItem> = emptyList(),
    val browseHistoryItems: List<BrowseHistoryItem> = emptyList()
)

/** V6.4「我」主页收藏列表结果，携带可选权威总数。 */
data class ProfileFavoritesResult(
    val posts: List<RippoPost>,
    val totalCount: Int? = null,
)

interface ProfileDataSource {
    /** accountUid 为空表示读取当前账号。 */
    suspend fun loadAccount(accountUid: String?): ProfileSnapshot

    /**
     * Wave 6B：移除一个真实账号的本地持久化（Room 账号行 + 该 uid 的加密 Cookie 桶）。
     *
     * 返回 `true` 表示已删除；`false` 表示没有可删除的本地记录（ViewModel 按失败处理并提示）。
     * 数据层异常直接抛出（中文消息），ViewModel 会保留删除前的界面状态并展示错误。
     * 默认实现不支持移除；阶段 2 由 RoomProfileDataSource 覆盖，具体实现点见
     * [ProfileViewModel.removeAccount] 的 KDoc。
     */
    suspend fun removeAccount(accountUid: String): Boolean =
        throw UnsupportedOperationException("当前数据源不支持移除账号")

    /**
     * Wave 6B：检查当前登录态有效性。默认返回 [SessionValidityOutcome.FAILED]（未接入，不伪造成功）。
     * 阶段 2 可由 RoomProfileDataSource 覆盖，或给 ProfileViewModel 注入 sessionValidityChecker。
     */
    suspend fun checkSessionValidity(): SessionValidityOutcome = SessionValidityOutcome.FAILED

    /** V6.3「我」主页：加载本人微博列表（默认空实现以兼容现有数据源）。 */
    suspend fun loadUserPosts(accountUid: String): List<RippoPost> = emptyList()

    /** V6.4「我」主页：加载本人相册媒体墙（默认空实现；空或失败时回退 extractAlbumMedia(myPosts)）。 */
    suspend fun loadAlbumMedia(accountUid: String): List<RippoMedia> = emptyList()

    /** V6.3「我」主页：加载收藏微博列表（默认空实现以兼容现有数据源）。 */
    suspend fun loadFavoritePosts(accountUid: String): List<RippoPost> = emptyList()

    /** V6.4「我」主页：加载收藏微博列表与可选权威总数（默认包装 [loadFavoritePosts] 以兼容旧数据源）。 */
    suspend fun loadFavoritesResult(accountUid: String): ProfileFavoritesResult =
        ProfileFavoritesResult(posts = loadFavoritePosts(accountUid), totalCount = null)

    /** V6.3「我」主页：加载赞过微博列表（默认空实现以兼容现有数据源）。 */
    suspend fun loadLikedPosts(accountUid: String): List<RippoPost> = emptyList()
}

interface ProfileLocalStore {
    suspend fun loadItems(accountUid: String): ProfileLocalItems

    suspend fun saveReadLater(accountUid: String, items: List<ReadLaterItem>)

    suspend fun saveBrowseHistory(accountUid: String, items: List<BrowseHistoryItem>)
}

/**
 * Wave 6B：会话有效性检查的诚实结论（由注入的检查器或 ProfileDataSource 返回）。
 * 只描述一次检查的结果，不代表任何自动登出行为。
 */
enum class SessionValidityOutcome {
    /** 登录态有效。 */
    ONLINE,

    /** 登录态已过期（本地有凭据但服务端拒绝）。 */
    EXPIRED,

    /** 当前未登录。 */
    LOGGED_OUT,

    /** 检查失败（网络/未知错误），不能据此判定登录态失效。 */
    FAILED,
}

/**
 * Wave 6B：界面展示的会话有效性状态：未检查 → 检测中 → 在线 / 已过期 / 未登录 / 失败。
 */
enum class SessionValidityStatus(val label: String) {
    UNCHECKED("未检查"),
    CHECKING("检测中"),
    ONLINE("在线"),
    EXPIRED("已过期"),
    LOGGED_OUT("未登录"),
    FAILED("失败"),
}

/**
 * 我的页面状态管理：当前账号、账号切换、稍后再看和浏览历史。
 *
 * 本地列表删除采用即时反馈；持久化失败时恢复被删内容。
 */
class ProfileViewModel(
    private val dataSource: ProfileDataSource,
    private val localStore: ProfileLocalStore,
    private val coroutineScope: CoroutineScope? = null,
    private val onAccountSwitched: suspend (String) -> Unit = {},
    private val onAccountRemoved: suspend (String) -> Unit = {},
    private val sessionValidityChecker: (suspend () -> SessionValidityOutcome)? = null,
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScope ?: viewModelScope

    private val _uiState = MutableStateFlow(
        ProfileUiState(currentUser = RippoUser(id = "", screenName = ""))
    )
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _switchingAccountUid = MutableStateFlow<String?>(null)
    val switchingAccountUid: StateFlow<String?> = _switchingAccountUid.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /** Wave 6B：正在移除的账号 uid（null = 空闲），界面可据此禁用重复操作。 */
    private val _removingAccountUid = MutableStateFlow<String?>(null)
    val removingAccountUid: StateFlow<String?> = _removingAccountUid.asStateFlow()

    /** Wave 6B：会话有效性检查的展示状态（未检查 / 检测中 / 在线 / 已过期 / 未登录 / 失败）。 */
    private val _sessionValidity = MutableStateFlow(SessionValidityStatus.UNCHECKED)
    val sessionValidity: StateFlow<SessionValidityStatus> = _sessionValidity.asStateFlow()

    private val persistenceMutex = Mutex()
    private var activeUid: String = ""
    private var loadedMyPostsUid: String? = null
    private var loadedAlbumUid: String? = null
    private var loadedFavoritesUid: String? = null
    private var loadedLikesUid: String? = null
    private var activeHubTab: ProfileHubTab? = null

    init {
        refresh()
    }

    fun refresh(refreshActiveTab: Boolean = false) {
        if (_isLoading.value) return
        _isLoading.value = true
        _errorMessage.value = null

        scope.launch {
            try {
                val snapshot = dataSource.loadAccount(null)
                val uid = snapshot.activeAccount.user.id
                val localItems = localStore.loadItems(uid)
                val sameAccount = activeUid == uid && !isPlaceholderAccountUid(uid)
                if (!sameAccount) {
                    loadedMyPostsUid = null
                    loadedAlbumUid = null
                    loadedFavoritesUid = null
                    loadedLikesUid = null
                    activeHubTab = null
                }
                activeUid = uid
                val baseState = snapshot.toUiState(localItems)
                _uiState.value = if (sameAccount) {
                    val previous = _uiState.value
                    val resolvedFavoritesCount = previous.favoritesTotalCount
                        ?: snapshot.activeAccount.favoritesCount.takeIf { it > 0 }
                        ?: previous.favoritesCount
                    baseState.copy(
                        favoritesCount = resolvedFavoritesCount,
                        favoritesTotalCount = previous.favoritesTotalCount,
                        myPosts = previous.myPosts,
                        isMyPostsLoading = previous.isMyPostsLoading,
                        myPostsError = previous.myPostsError,
                        myPostsLoaded = previous.myPostsLoaded,
                        albumMedia = previous.albumMedia,
                        isAlbumLoading = previous.isAlbumLoading,
                        albumError = previous.albumError,
                        albumLoaded = previous.albumLoaded,
                        favoritePosts = previous.favoritePosts,
                        isFavoritesLoading = previous.isFavoritesLoading,
                        favoritesError = previous.favoritesError,
                        favoritesLoaded = previous.favoritesLoaded,
                        likedPosts = previous.likedPosts,
                        isLikesLoading = previous.isLikesLoading,
                        likesError = previous.likesError,
                        likesLoaded = previous.likesLoaded,
                    )
                } else {
                    baseState
                }
                if (refreshActiveTab && sameAccount && !isPlaceholderAccountUid(uid)) {
                    refreshActiveHubTab()
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                _errorMessage.value = error.message?.takeIf { it.isNotBlank() }
                    ?: "加载账号信息失败"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun switchAccount(accountUid: String) {
        if (isPlaceholderAccountUid(accountUid)) return
        if (accountUid == activeUid || _switchingAccountUid.value != null || _removingAccountUid.value != null) return

        val previousAccounts = _uiState.value.accounts
        _switchingAccountUid.value = accountUid
        _errorMessage.value = null
        _uiState.update { current ->
            current.copy(
                accounts = current.accounts.map { account ->
                    account.copy(isActive = account.uid == accountUid)
                }
            )
        }

        scope.launch {
            var switchedUid: String? = null
            try {
                val snapshot = dataSource.loadAccount(accountUid)
                val uid = snapshot.activeAccount.user.id
                val localItems = localStore.loadItems(uid)
                persistenceMutex.withLock {
                    activeUid = uid
                    loadedMyPostsUid = null
                    loadedAlbumUid = null
                    loadedFavoritesUid = null
                    loadedLikesUid = null
                    activeHubTab = null
                    _uiState.value = snapshot.toUiState(localItems)
                }
                switchedUid = uid
                _sessionValidity.value = SessionValidityStatus.UNCHECKED
            } catch (cancellation: CancellationException) {
                restoreAccounts(previousAccounts)
                throw cancellation
            } catch (error: Throwable) {
                restoreAccounts(previousAccounts)
                _errorMessage.value = error.message?.takeIf { it.isNotBlank() }
                    ?: "切换账号失败"
            } finally {
                _switchingAccountUid.value = null
            }
            // 仅在数据源双切换与本地资料加载成功后回调；非取消异常不回滚已完成的账号切换。
            val completedUid = switchedUid
            if (completedUid != null) {
                try {
                    onAccountSwitched(completedUid)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // 忽略外部心跳/刷新回调异常，保留已切换状态。
                }
            }
        }
    }

    /**
     * Wave 6B：移除一个真实账号，并处理当前账号的自动切换 / 最后账号回退。
     *
     * 编排顺序：调用 [ProfileDataSource.removeAccount] →
     *  - 删除失败（false / 异常）：界面保持原样并给出错误提示，不回滚任何已成功状态；
     *  - 删除成功：旧账号的会话检查结论作废（sessionValidity 重置 UNCHECKED），界面立即去掉已删
     *    账号（已删事实不可回滚）；随后重读快照：若移除的是当前账号且还有其它账号，自动切到剩余
     *    列表的第一个账号（`dataSource.loadAccount(剩余 uid)`，成功后回调 [onAccountSwitched]）；
     *    若已是最后一个账号，`dataSource.loadAccount(null)` 回退到干净未登录态；
     *  - 删除成功但重读快照 / 自动切换失败：不回滚已删账号（无参快照校准，仍失败则保留去掉已删
     *    账号的界面态），保留错误提示并照常回调 [onAccountRemoved]。
     * 每次成功删除后回调 [onAccountRemoved]（外部刷新用）。
     *
     * 阶段 2 的 RoomProfileDataSource 需覆盖 [ProfileDataSource.removeAccount]：
     *  1. `accountRegistry.remove(accountUid)` 删 Room 账号行（被删的是活跃账号时 active 自动为空）；
     *  2. `cookieStore.clearUid(accountUid)` 清该 uid 的加密 Cookie 桶；
     *  3. 成功返回 true（没找到返回 false 或抛异常，ViewModel 会提示失败并保留原界面）。
     * 自动切换走既有的 `loadAccount(nextUid)` 双存储切换（CookieVault.switchUid + registry.switchTo）。
     */
    fun removeAccount(accountUid: String) {
        val uid = accountUid.trim()
        if (uid.isEmpty() || isPlaceholderAccountUid(uid)) return
        if (_removingAccountUid.value != null || _switchingAccountUid.value != null) return
        val previousState = _uiState.value
        val target = previousState.accounts.firstOrNull { it.uid == uid } ?: return
        if (!isRealAccount(target)) return

        _removingAccountUid.value = uid
        _errorMessage.value = null

        scope.launch {
            try {
                // 第一步：存储层删除。失败 = 什么都没发生，界面回原样 + 错误提示。
                val removed = try {
                    dataSource.removeAccount(uid)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Throwable) {
                    _uiState.value = previousState
                    _errorMessage.value = error.message?.takeIf { it.isNotBlank() } ?: "移除账号失败"
                    return@launch
                }
                if (!removed) {
                    _uiState.value = previousState
                    _errorMessage.value = "移除账号失败：未找到该账号的本地记录"
                    return@launch
                }

                // 第二步：删除已成功（不可撤销）。旧账号的会话检查结论作废（无论是否自动切换），
                // 界面先移除已删账号（已删事实不得回滚重新显示）。
                _sessionValidity.value = SessionValidityStatus.UNCHECKED
                _uiState.value = previousState.afterRemovedAccount(uid)

                var autoSwitchedUid: String? = null
                try {
                    val wasActive = target.isActive || previousState.currentUser.id == uid
                    val nextUid = if (wasActive) previousState.accounts.firstOrNull { it.uid != uid }?.uid else null
                    val snapshot = if (nextUid != null) dataSource.loadAccount(nextUid) else dataSource.loadAccount(null)
                    val newActiveUid = snapshot.activeAccount.user.id
                    val localItems = localStore.loadItems(newActiveUid)
                    persistenceMutex.withLock {
                        activeUid = newActiveUid
                        loadedMyPostsUid = null
                        loadedAlbumUid = null
                        loadedFavoritesUid = null
                        loadedLikesUid = null
                        activeHubTab = null
                        _uiState.value = snapshot.toUiState(localItems)
                    }
                    autoSwitchedUid = nextUid
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Throwable) {
                    // 删除已成功但重读快照 / 自动切换失败：不回滚已删账号，尽量用无参快照校准界面
                    //（仍失败则保留 afterRemovedAccount 状态），保留清晰错误提示并照常触发 onAccountRemoved。
                    reloadAfterRemovalFailure(previousState, uid)
                    _errorMessage.value = error.message?.takeIf { it.isNotBlank() }
                        ?: "移除账号失败：自动切换账号失败"
                }

                val switched = autoSwitchedUid
                if (switched != null) {
                    try {
                        onAccountSwitched(switched)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        // 忽略外部心跳/刷新回调异常，保留已完成的移除与自动切换。
                    }
                }
                try {
                    onAccountRemoved(uid)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    // 同上：外部回调失败不影响移除结果。
                }
            } finally {
                _removingAccountUid.value = null
            }
        }
    }

    /**
     * 删除成功后的快照重读 / 自动切换失败兜底：已删账号不得回滚显示。
     * 优先用无参快照校准界面（可能已回到未登录态）；无参快照也失败时保留去掉已删账号的内存态。
     */
    private suspend fun reloadAfterRemovalFailure(previousState: ProfileUiState, removedUid: String) {
        val fallback = try {
            dataSource.loadAccount(null)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            null
        }
        if (fallback == null) {
            _uiState.value = previousState.afterRemovedAccount(removedUid)
            return
        }
        val fallbackUid = fallback.activeAccount.user.id
        val items = try {
            localStore.loadItems(fallbackUid)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            ProfileLocalItems()
        }
        persistenceMutex.withLock {
            activeUid = fallbackUid
            loadedMyPostsUid = null
            loadedAlbumUid = null
            loadedFavoritesUid = null
            loadedLikesUid = null
            activeHubTab = null
            _uiState.value = fallback.toUiState(items)
        }
    }

    /**
     * Wave 6B：触发一次「检查当前登录态有效性」。
     * 状态：未检查 → 检测中 → 在线 / 已过期 / 未登录 / 失败。检查器可经构造函数注入
     * [sessionValidityChecker]（优先），否则回退 [ProfileDataSource.checkSessionValidity]。
     * 0 个真实账号时直接诚实显示「未登录」，不调用检查器。
     */
    fun checkSessionValidity() {
        if (_sessionValidity.value == SessionValidityStatus.CHECKING) return
        if (_uiState.value.accounts.isEmpty()) {
            _sessionValidity.value = SessionValidityStatus.LOGGED_OUT
            return
        }
        _sessionValidity.value = SessionValidityStatus.CHECKING
        scope.launch {
            try {
                val outcome = sessionValidityChecker?.invoke() ?: dataSource.checkSessionValidity()
                _sessionValidity.value = when (outcome) {
                    SessionValidityOutcome.ONLINE -> SessionValidityStatus.ONLINE
                    SessionValidityOutcome.EXPIRED -> SessionValidityStatus.EXPIRED
                    SessionValidityOutcome.LOGGED_OUT -> SessionValidityStatus.LOGGED_OUT
                    SessionValidityOutcome.FAILED -> SessionValidityStatus.FAILED
                }
            } catch (cancellation: CancellationException) {
                _sessionValidity.value = SessionValidityStatus.UNCHECKED
                throw cancellation
            } catch (_: Throwable) {
                _sessionValidity.value = SessionValidityStatus.FAILED
            }
        }
    }

    private fun refreshActiveHubTab() {
        when (activeHubTab) {
            ProfileHubTab.POSTS -> loadMyPosts(force = true)
            ProfileHubTab.ALBUM -> loadAlbum(force = true)
            ProfileHubTab.FAVORITES -> loadFavorites(force = true)
            ProfileHubTab.LIKES -> loadLikes(force = true)
            ProfileHubTab.ABOUT, null -> Unit
        }
    }

    /** V6.3/V6.4「我」主页：懒加载当前账号的微博列表；不永久缓存空结果或失败态。 */
    fun loadMyPosts(force: Boolean = false) {
        activeHubTab = ProfileHubTab.POSTS
        val uid = activeUid.trim()
        if (isPlaceholderAccountUid(uid)) return
        val current = _uiState.value
        if (current.isMyPostsLoading) return
        if (!force && loadedMyPostsUid == uid && current.myPosts.isNotEmpty() && current.myPostsError == null) return

        _uiState.update { it.copy(isMyPostsLoading = true, myPostsError = null) }
        scope.launch {
            try {
                val posts = dataSource.loadUserPosts(uid)
                if (activeUid == uid) {
                    loadedMyPostsUid = if (posts.isNotEmpty()) uid else null
                    _uiState.update {
                        it.copy(
                            myPosts = posts,
                            isMyPostsLoading = false,
                            myPostsError = null,
                            myPostsLoaded = true,
                        )
                    }
                }
            } catch (cancellation: CancellationException) {
                if (activeUid == uid) {
                    _uiState.update { it.copy(isMyPostsLoading = false) }
                }
                throw cancellation
            } catch (error: Throwable) {
                if (activeUid == uid) {
                    loadedMyPostsUid = null
                    _uiState.update {
                        it.copy(
                            isMyPostsLoading = false,
                            myPostsError = error.message?.takeIf { msg -> msg.isNotBlank() }
                                ?: "加载微博失败",
                            myPostsLoaded = false,
                        )
                    }
                }
            }
        }
    }

    /** V6.4「我」主页：独立加载相册媒体墙，空或失败时自动回退 extractAlbumMedia(myPosts)。 */
    fun loadAlbum(force: Boolean = false) {
        activeHubTab = ProfileHubTab.ALBUM
        val uid = activeUid.trim()
        if (isPlaceholderAccountUid(uid)) return
        val current = _uiState.value
        if (current.isAlbumLoading) return
        if (!force && loadedAlbumUid == uid && current.albumMedia.isNotEmpty() && current.albumError == null) return

        _uiState.update { it.copy(isAlbumLoading = true, albumError = null) }
        scope.launch {
            try {
                val directMedia = dataSource.loadAlbumMedia(uid)
                val resolvedMedia = if (directMedia.isNotEmpty()) {
                    directMedia
                } else {
                    resolveAlbumMediaFromPosts(uid = uid, forcePosts = force)
                }
                if (activeUid == uid) {
                    loadedAlbumUid = if (resolvedMedia.isNotEmpty()) uid else null
                    _uiState.update {
                        it.copy(
                            albumMedia = resolvedMedia,
                            isAlbumLoading = false,
                            albumError = null,
                            albumLoaded = true,
                        )
                    }
                }
            } catch (cancellation: CancellationException) {
                if (activeUid == uid) {
                    _uiState.update { it.copy(isAlbumLoading = false) }
                }
                throw cancellation
            } catch (error: Throwable) {
                val fallbackMedia = try {
                    resolveAlbumMediaFromPosts(uid = uid, forcePosts = force)
                } catch (cancellation: CancellationException) {
                    if (activeUid == uid) {
                        _uiState.update { it.copy(isAlbumLoading = false) }
                    }
                    throw cancellation
                } catch (_: Throwable) {
                    emptyList()
                }
                if (activeUid == uid) {
                    if (fallbackMedia.isNotEmpty()) {
                        loadedAlbumUid = uid
                        _uiState.update {
                            it.copy(
                                albumMedia = fallbackMedia,
                                isAlbumLoading = false,
                                albumError = null,
                                albumLoaded = true,
                            )
                        }
                    } else {
                        loadedAlbumUid = null
                        _uiState.update {
                            it.copy(
                                isAlbumLoading = false,
                                albumError = error.message?.takeIf { msg -> msg.isNotBlank() }
                                    ?: "加载相册失败",
                                albumLoaded = false,
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun resolveAlbumMediaFromPosts(uid: String, forcePosts: Boolean): List<RippoMedia> {
        val existingPosts = _uiState.value.myPosts
        val posts = if (existingPosts.isNotEmpty() && !forcePosts) {
            existingPosts
        } else {
            val fetched = dataSource.loadUserPosts(uid)
            if (activeUid == uid && fetched.isNotEmpty()) {
                loadedMyPostsUid = uid
                _uiState.update {
                    it.copy(
                        myPosts = fetched,
                        myPostsLoaded = true,
                        myPostsError = null,
                    )
                }
            }
            fetched
        }
        return extractAlbumMedia(posts)
    }

    /** V6.3/V6.4「我」主页：懒加载当前账号的收藏微博与真实总数；不永久缓存空结果或失败态。 */
    fun loadFavorites(force: Boolean = false) {
        activeHubTab = ProfileHubTab.FAVORITES
        val uid = activeUid.trim()
        if (isPlaceholderAccountUid(uid)) return
        val current = _uiState.value
        if (current.isFavoritesLoading) return
        if (!force && loadedFavoritesUid == uid && current.favoritePosts.isNotEmpty() && current.favoritesError == null) return

        _uiState.update { it.copy(isFavoritesLoading = true, favoritesError = null) }
        scope.launch {
            try {
                val result = dataSource.loadFavoritesResult(uid)
                if (activeUid == uid) {
                    loadedFavoritesUid = if (result.posts.isNotEmpty()) uid else null
                    val resolvedTotal = result.totalCount?.takeIf { it >= 0 }
                        ?: result.posts.size.takeIf { it > 0 }
                    _uiState.update {
                        it.copy(
                            favoritePosts = result.posts,
                            favoritesTotalCount = resolvedTotal,
                            favoritesCount = resolvedTotal ?: it.favoritesCount,
                            isFavoritesLoading = false,
                            favoritesError = null,
                            favoritesLoaded = true,
                        )
                    }
                }
            } catch (cancellation: CancellationException) {
                if (activeUid == uid) {
                    _uiState.update { it.copy(isFavoritesLoading = false) }
                }
                throw cancellation
            } catch (error: Throwable) {
                if (activeUid == uid) {
                    loadedFavoritesUid = null
                    _uiState.update {
                        it.copy(
                            isFavoritesLoading = false,
                            favoritesError = error.message?.takeIf { msg -> msg.isNotBlank() }
                                ?: "加载收藏失败",
                            favoritesLoaded = false,
                        )
                    }
                }
            }
        }
    }

    /** V6.3/V6.4「我」主页：懒加载当前账号的赞过微博列表；不永久缓存空结果或失败态。 */
    fun loadLikes(force: Boolean = false) {
        activeHubTab = ProfileHubTab.LIKES
        val uid = activeUid.trim()
        if (isPlaceholderAccountUid(uid)) return
        val current = _uiState.value
        if (current.isLikesLoading) return
        if (!force && loadedLikesUid == uid && current.likedPosts.isNotEmpty() && current.likesError == null) return

        _uiState.update { it.copy(isLikesLoading = true, likesError = null) }
        scope.launch {
            try {
                val posts = dataSource.loadLikedPosts(uid)
                if (activeUid == uid) {
                    loadedLikesUid = if (posts.isNotEmpty()) uid else null
                    _uiState.update {
                        it.copy(
                            likedPosts = posts,
                            isLikesLoading = false,
                            likesError = null,
                            likesLoaded = true,
                        )
                    }
                }
            } catch (cancellation: CancellationException) {
                if (activeUid == uid) {
                    _uiState.update { it.copy(isLikesLoading = false) }
                }
                throw cancellation
            } catch (error: Throwable) {
                if (activeUid == uid) {
                    loadedLikesUid = null
                    _uiState.update {
                        it.copy(
                            isLikesLoading = false,
                            likesError = error.message?.takeIf { msg -> msg.isNotBlank() }
                                ?: "加载赞过失败",
                            likesLoaded = false,
                        )
                    }
                }
            }
        }
    }

    /** 清除当前错误提示（界面关闭错误条时调用）。 */
    fun clearError() {
        _errorMessage.value = null
    }

    fun removeReadLater(postId: String) {
        val current = _uiState.value
        val removed = current.readLaterItems.firstOrNull { it.postId == postId } ?: return
        val originalIndex = current.readLaterItems.indexOf(removed)
        val uid = activeUid

        _uiState.update { state ->
            state.copy(readLaterItems = state.readLaterItems.filterNot { it.postId == postId })
        }
        _errorMessage.value = null

        scope.launch {
            persistenceMutex.withLock {
                if (activeUid != uid) return@withLock
                val updatedItems = _uiState.value.readLaterItems
                try {
                    localStore.saveReadLater(uid, updatedItems)
                } catch (cancellation: CancellationException) {
                    restoreReadLater(uid, removed, originalIndex)
                    throw cancellation
                } catch (error: Throwable) {
                    restoreReadLater(uid, removed, originalIndex)
                    _errorMessage.value = error.message?.takeIf { it.isNotBlank() }
                        ?: "移除稍后再看失败"
                }
            }
        }
    }

    fun clearBrowseHistory() {
        val current = _uiState.value
        if (current.browseHistoryItems.isEmpty()) return
        val previousItems = current.browseHistoryItems
        val uid = activeUid

        _uiState.update { it.copy(browseHistoryItems = emptyList()) }
        _errorMessage.value = null

        scope.launch {
            persistenceMutex.withLock {
                if (activeUid != uid) return@withLock
                try {
                    localStore.saveBrowseHistory(uid, emptyList())
                } catch (cancellation: CancellationException) {
                    restoreHistory(uid, previousItems)
                    throw cancellation
                } catch (error: Throwable) {
                    restoreHistory(uid, previousItems)
                    _errorMessage.value = error.message?.takeIf { it.isNotBlank() }
                        ?: "清空浏览历史失败"
                }
            }
        }
    }

    private fun restoreAccounts(accounts: List<AccountSummary>) {
        _uiState.update { it.copy(accounts = accounts) }
    }

    private fun restoreReadLater(uid: String, item: ReadLaterItem, index: Int) {
        if (activeUid != uid) return
        _uiState.update { current ->
            if (current.readLaterItems.any { it.postId == item.postId }) {
                current
            } else {
                val items = current.readLaterItems.toMutableList()
                items.add(index.coerceIn(0, items.size), item)
                current.copy(readLaterItems = items)
            }
        }
    }

    private fun restoreHistory(uid: String, items: List<BrowseHistoryItem>) {
        if (activeUid != uid) return
        _uiState.update { it.copy(browseHistoryItems = items) }
    }
}

private fun ProfileSnapshot.toUiState(localItems: ProfileLocalItems): ProfileUiState {
    val activeUid = activeAccount.user.id
    return ProfileUiState(
        currentUser = activeAccount.user,
        bio = activeAccount.bio,
        followingCount = activeAccount.followingCount,
        followersCount = activeAccount.followersCount,
        weiboCount = activeAccount.weiboCount,
        favoritesCount = activeAccount.favoritesCount,
        draftsCount = activeAccount.draftsCount,
        readLaterItems = localItems.readLaterItems,
        browseHistoryItems = localItems.browseHistoryItems,
        // Wave 6B：统一清洗入口——占位账号（guest / local / 空白 uid / 占位昵称）绝不进入账号列表。
        accounts = filterRealAccounts(accounts).map { it.copy(isActive = it.uid == activeUid) },
        gender = activeAccount.gender,
        location = activeAccount.location,
    )
}

/**
 * Wave 6B：删除成功后的即时界面态——已删账号不再显示（已删事实不得回滚）；
 * 若删的是当前账号，清空身份与当前标记，等待快照重读 / 自动切换结果填入。
 */
private fun ProfileUiState.afterRemovedAccount(removedUid: String): ProfileUiState {
    val removedWasActive = currentUser.id == removedUid
    return copy(
        currentUser = if (removedWasActive) RippoUser(id = "", screenName = "") else currentUser,
        accounts = accounts.filterNot { it.uid == removedUid }.map { account ->
            if (removedWasActive) account.copy(isActive = false) else account
        },
    )
}

/** 归一化账号 uid：去空白 + 小写（占位判断用）。 */
private fun normalizeAccountUid(uid: String): String = uid.trim().lowercase()

/** Wave 6B：是否占位（未登录 / 本地账户）账号 uid：空白、guest、local 及常见变体。 */
fun isPlaceholderAccountUid(uid: String): Boolean {
    val normalized = normalizeAccountUid(uid)
    return normalized.isEmpty() || normalized in PLACEHOLDER_ACCOUNT_UIDS
}

/** Wave 6B：是否占位昵称（未登录 / 本地账户等文案，去空白、小写归一后判断）。 */
fun isPlaceholderAccountName(screenName: String): Boolean {
    val normalized = screenName.trim().lowercase().filterNot { it.isWhitespace() }
    if (normalized.isEmpty()) return true
    if (normalized in PLACEHOLDER_ACCOUNT_NAMES) return true
    return PLACEHOLDER_ACCOUNT_NAME_PREFIXES.any { normalized.startsWith(it) }
}

/** Wave 6B：真实账号判定——uid 不是占位、昵称不是占位。 */
fun isRealAccount(account: AccountSummary): Boolean =
    !isPlaceholderAccountUid(account.uid) && !isPlaceholderAccountName(account.screenName)

/** Wave 6B：过滤占位账号，并按归一 uid 去重（保留原顺序）。 */
fun filterRealAccounts(accounts: List<AccountSummary>): List<AccountSummary> =
    accounts.filter(::isRealAccount).distinctBy { normalizeAccountUid(it.uid) }

private val PLACEHOLDER_ACCOUNT_UIDS = setOf(
    "guest", "local", "localaccount", "local_account", "local-account",
    "localuser", "local_user", "local-user", "anonymous", "anonymous_user",
    "未登录", "未登录用户",
)

private val PLACEHOLDER_ACCOUNT_NAMES = setOf(
    "未登录用户", "未登录", "未登录账号", "未登录账户", "未登录帐号", "未登录帐户",
    "本地账户", "本地帐号", "本地账号", "本地用户", "本地帐户",
    "guest", "guestuser", "localaccount", "localuser", "notloggedin",
)

private val PLACEHOLDER_ACCOUNT_NAME_PREFIXES = listOf(
    "未登录", "本地账", "本地帐", "guestuser", "localaccount", "localuser",
)
