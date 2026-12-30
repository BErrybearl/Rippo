package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.data.api.OnlineException
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboApiException
import dev.rippo.app.data.repo.FeedItem
import dev.rippo.app.data.repo.FeedRepository
import dev.rippo.app.domain.filter.ContentFilterEngine
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.FilterScope
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MutedUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * W5C-2：单个分组（好友圈 / 特别关注 / 自定义分组）的独立信息流状态。
 *
 * 每个 groupId 一份，互不干扰：各自持有 items、刷新/加载更多进度、错误、登录态与到底标记。
 * 刷新/加载更多的协程 Job 与 generation 由 [FeedViewModel] 内部按 groupId 的 map 持有。
 */
data class GroupFeedPageState(
    val items: List<FeedItem> = emptyList(),
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    val needsLogin: Boolean = false,
    val isEndReached: Boolean = false,
    val refreshRequestId: Long = 0L,
    val scrollToTopRequestId: Long = 0L,
    /** 是否发起/完成过首次加载（首次滑入懒加载的判重标记）。 */
    val hasLoaded: Boolean = false
)

/** 首页信息流界面状态。 */
data class FeedUiState(
    val groups: List<FeedGroup> = listOf(
        FeedGroup(
            id = FeedRepository.FOLLOWING_GROUP_ID,
            title = "全部关注",
            isSystem = true
        )
    ),
    val selectedGroupId: String = FeedRepository.FOLLOWING_GROUP_ID,
    val items: List<FeedItem> = emptyList(),
    val filterConfig: FilterConfig = FilterConfig(),
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null,
    /** 登录态失效（如 ok=-100）时为 true，界面据此展示重新登录卡片而非裸错误信息。 */
    val needsLogin: Boolean = false,
    /** 已确认没有更多页（加载更多未带来新微博）时为 true，界面停止触底请求。 */
    val isEndReached: Boolean = false,
    val scrollToTopRequestId: Long = 0L,
    val refreshRequestId: Long = 0L,
    // ---- W5C-2：多分组独立状态 ----
    /**
     * 按 groupId 隔离的每页状态（首页当前组 + 「分组 / 好友圈」页的各个分组共用）。
     * 上方 selectedGroupId/items/isRefreshing/... 仍保留为「当前首页组」的镜像字段，兼容旧调用。
     */
    val groupPages: Map<String, GroupFeedPageState> = emptyMap(),
    /** 「分组 / 好友圈」页当前选中的分组 id（默认解析为好友圈；无好友圈回退首个分组）。 */
    val groupsPageSelectedGroupId: String = "",
    /** 解析到的好友圈分组 id（分组标题含「好友圈」）；无则 null。 */
    val friendsGroupId: String? = null
) {
    companion object {
        const val FRIENDS_GROUP_TITLE = "好友圈"
    }
}

/**
 * 首页时间线 ViewModel。
 *
 * W5C-2 起：分组状态升级为 `Map<String, GroupFeedPageState>`（按 groupId 隔离），
 * 首页当前组（selectedGroupId/items/...）保留为镜像字段；「分组 / 好友圈」页通过
 * [selectGroupsPageGroup] + [ensureGroupLoaded] 使用同一张表，首次滑入才懒加载。
 */
class FeedViewModel(
    private val repository: FeedRepository,
    initialFilterConfig: FilterConfig = FilterConfig(),
    /**
     * 首刷门禁：首次 refresh/loadGroups 拉网前挂起等待一次会话心跳
     * （生产接线为 sessionHeartbeat.check(force=false)，8 分钟内命中缓存立即返回；
     * 心跳在 SessionHeartbeat 内部单飞互斥）。默认空实现便于测试注入计数/门控假门禁。
     */
    private val sessionReadyGate: suspend () -> Unit = {},
    /**
     * §W5E-3「首页加载微博时的条数」：每次拉流/翻页时读取当前条数（20/30/50，其余回退 20）。
     * 默认 20 = 现状。
     */
    private val timelineCountProvider: () -> Int = { FeedRepository.DEFAULT_PAGE_SIZE },
    /**
     * §W5D-2「打开应用后自动刷新微博」：为 true 时启动必拉取最新网络流；
     * 为 false 时若仓库已有缓存条目则直接复用缓存，仅在冷空缓存时补拉首屏。
     */
    private val autoRefreshOnLaunchProvider: () -> Boolean = { false },
    /**
     * §W5D-2「切换分组自动刷新微博」：为 true 时即使目标分组已有缓存也重新拉取第一页；
     * 为 false 时仅在目标分组尚未加载过时拉取。
     */
    private val autoRefreshOnGroupSwitchProvider: () -> Boolean = { false },
) : ViewModel() {

    private val mutableState = MutableStateFlow(FeedUiState(filterConfig = initialFilterConfig))
    val state: StateFlow<FeedUiState> = mutableState.asStateFlow()

    // W5C-2：每个 groupId 独立持有协程 Job 与 generation，互不取消、互不覆盖。
    private val observeJobs = mutableMapOf<String, Job>()
    private val refreshJobs = mutableMapOf<String, Job>()
    private val loadMoreJobs = mutableMapOf<String, Job>()
    private val refreshGenerations = mutableMapOf<String, Long>()
    private val loadMoreGenerations = mutableMapOf<String, Long>()
    private val firstRefreshGateMutex = Mutex()
    private var firstRefreshGatePassed: Boolean = false

    init {
        repository.updateFilterConfig(initialFilterConfig)
        observeGroup(FeedRepository.FOLLOWING_GROUP_ID)
        loadGroups()
        if (autoRefreshOnLaunchProvider()) {
            refresh()
        } else {
            viewModelScope.launch {
                val cached = repository.observeFeed(FeedRepository.FOLLOWING_GROUP_ID).first()
                if (cached.isEmpty()) {
                    refresh()
                }
            }
        }
    }

    /** 切换首页当前分组（顶栏快速分组弹层），按 autoRefreshOnGroupSwitch 决定是否强刷已有缓存。 */
    fun selectGroup(groupId: String) {
        val current = mutableState.value
        if (groupId == current.selectedGroupId) return
        if (current.groups.none { it.id == groupId }) return

        mutableState.update { state -> state.withSelectedGroup(groupId) }
        observeGroup(groupId)
        val page = mutableState.value.groupPages[groupId]
        val hasCachedItems = page != null && (page.hasLoaded || page.items.isNotEmpty())
        if (autoRefreshOnGroupSwitchProvider() || !hasCachedItems) {
            refreshGroup(groupId)
        }
    }

    /**
     * 将用户钉选的自定义分组 ID 列表解析为有序的 [FeedGroup] 槽位，供导航层
     * 直接挂载为可横滑 pager 页。
     *
     * 保留钉选顺序、去重、忽略空白及已固定在首页槽位的 `following`；
     * 分组表尚未加载完毕或离线时保留占位条目，避免丢失钉选。
     */
    fun resolvePinnedGroups(
        pinnedIds: List<String>,
        availableGroups: List<FeedGroup> = mutableState.value.groups
    ): List<FeedGroup> {
        val byId = availableGroups.associateBy { it.id }
        return pinnedIds
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != FeedRepository.FOLLOWING_GROUP_ID }
            .distinct()
            .map { id ->
                byId[id] ?: FeedGroup(id = id, title = "分组 $id", isSystem = false)
            }
            .toList()
    }

    /** 刷新首页当前分组。每次调用都会递增该组的 refreshRequestId，供界面触发刷新指示。 */
    fun refresh() {
        refreshGroup(mutableState.value.selectedGroupId)
    }

    /**
     * W5C-2：刷新指定分组（首页或分组页共用）。每组的 generation 独立，旧组的迟到结果
     * 不会覆盖新状态。
     */
    fun refreshGroup(groupId: String) {
        if (groupId.isBlank()) return
        val generation = (refreshGenerations[groupId] ?: 0L) + 1L
        refreshGenerations[groupId] = generation
        loadMoreGenerations[groupId] = (loadMoreGenerations[groupId] ?: 0L) + 1L
        loadMoreJobs[groupId]?.cancel()
        refreshJobs[groupId]?.cancel()

        updateGroupPage(groupId) {
            it.copy(
                isRefreshing = true,
                isLoadingMore = false,
                errorMessage = null,
                needsLogin = false,
                isEndReached = false,
                refreshRequestId = it.refreshRequestId + 1L
            )
        }

        refreshJobs[groupId] = viewModelScope.launch {
            try {
                awaitFirstRefreshGate()
                val items = repository.refresh(
                    groupId = groupId,
                    count = sanitizeHomeTimelineCount(timelineCountProvider())
                )
                if (refreshGenerations[groupId] == generation) {
                    updateGroupPage(groupId) {
                        it.copy(
                            items = items,
                            isRefreshing = false,
                            errorMessage = null,
                            needsLogin = false,
                            isEndReached = false,
                            hasLoaded = true,
                        )
                    }
                    if (items.isEmpty() && repository.hasMore(groupId)) {
                        // 整页被过滤/广告时可见 items 为空，但仓库确认服务端仍有下一页：
                        // 按分页状态继续加载，绝不因可见列表为空误判到底。
                        loadMoreGroup(groupId)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (refreshGenerations[groupId] == generation) {
                    updateGroupPage(groupId) {
                        it.copy(
                            isRefreshing = false,
                            errorMessage = error.readableMessage("刷新失败，请稍后重试"),
                            needsLogin = error.isLoginExpired()
                        )
                    }
                }
            }
        }
    }

    /**
     * 登录成功后重载：先重新拉分组列表（登录后可见分组可能变化），再刷新当前分组首屏。
     * 仅靠 refresh 不会更新分组，故登录回调统一走这里。
     */
    fun reloadAfterLogin() {
        viewModelScope.launch {
            loadGroupsSuspend()
            refresh()
        }
    }

    /**
     * 首刷门禁：只等第一次（loadGroups 与 init refresh 并发时靠 Mutex 单飞，只跑一次门禁）。
     * 门禁失败不阻断首刷（心跳本身只报告、不登出），但 CancellationException 透传保持可取消、
     * 且不置 passed，被取消的那次刷新作废后下次仍会等门禁。等待期间不持有其它锁，无死锁环。
     */
    private suspend fun awaitFirstRefreshGate() {
        if (firstRefreshGatePassed) return
        firstRefreshGateMutex.withLock {
            if (firstRefreshGatePassed) return@withLock
            try {
                sessionReadyGate()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // fail-open：门禁异常不挡首刷，置 passed 避免每次刷新重复等同一个坏门禁。
            }
            currentCoroutineContext().ensureActive()
            firstRefreshGatePassed = true
        }
    }

    /** 加载首页当前分组下一页；刷新或加载进行中时不重复请求。 */
    fun loadMore() {
        loadMoreGroup(mutableState.value.selectedGroupId)
    }

    /** W5C-2：加载指定分组下一页（每组独立 guard / Job / generation）。 */
    fun loadMoreGroup(groupId: String) {
        val page = mutableState.value.groupPages[groupId] ?: GroupFeedPageState()
        if (
            page.isRefreshing ||
            page.isLoadingMore ||
            page.isEndReached ||
            loadMoreJobs[groupId]?.isActive == true
        ) {
            return
        }

        val generation = (loadMoreGenerations[groupId] ?: 0L) + 1L
        loadMoreGenerations[groupId] = generation
        updateGroupPage(groupId) { it.copy(isLoadingMore = true, errorMessage = null) }

        loadMoreJobs[groupId] = viewModelScope.launch {
            try {
                val count = sanitizeHomeTimelineCount(timelineCountProvider())
                val visitedCursors = mutableSetOf<String>()
                var consecutiveEmptyPages = 0
                while (true) {
                    val cursorBefore = repository.nextCursor(groupId)
                    if (cursorBefore != null && !visitedCursors.add(cursorBefore)) {
                        updateGroupPage(groupId) {
                            it.copy(
                                isLoadingMore = false,
                                isEndReached = true
                            )
                        }
                        break
                    }
                    val items = repository.loadMore(groupId = groupId, count = count)
                    if (loadMoreGenerations[groupId] != generation) return@launch
                    val hasMore = repository.hasMore(groupId)
                    val nextCursor = repository.nextCursor(groupId)
                    val cursorRepeated = nextCursor != null && nextCursor in visitedCursors
                    val emptyPage = items.isEmpty()
                    if (emptyPage) {
                        consecutiveEmptyPages += 1
                    } else {
                        consecutiveEmptyPages = 0
                    }
                    val hitEmptyCap = emptyPage && consecutiveEmptyPages >= MAX_CONSECUTIVE_EMPTY_LOAD_MORE_PAGES
                    // 只认仓库分页状态：整页被过滤/广告/重叠没有新 id 时不能误判到底；
                    // 可见 items 仍为空且服务端还有下一页时，在同一次加载里继续翻，但受游标去重与连续空页上限约束。
                    val continueEmptyPage = emptyPage && hasMore && !cursorRepeated && !hitEmptyCap
                    updateGroupPage(groupId) {
                        it.copy(
                            items = items,
                            isLoadingMore = continueEmptyPage,
                            errorMessage = null,
                            needsLogin = false,
                            isEndReached = !hasMore || cursorRepeated || hitEmptyCap
                        )
                    }
                    if (!continueEmptyPage) break
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (loadMoreGenerations[groupId] == generation) {
                    updateGroupPage(groupId) {
                        it.copy(
                            isLoadingMore = false,
                            errorMessage = error.readableMessage("加载更多失败，请稍后重试"),
                            needsLogin = error.isLoginExpired()
                        )
                    }
                }
            }
        }
    }

    /**
     * 断档补齐：刷新后新旧首屏之间仍有未加载微博（仓库 `hasGap`）时，点击 GapPrompt 触发有界补拉。
     * 最多前拉 [MAX_GAP_FILL_PAGES] 页，逐页调用 [FeedRepository.loadMore]，直到覆盖边界 /
     * 游标耗尽 / 达到页数上限即停。防重入：复用 isLoadingMore、loadMoreJobs 与 loadMoreGenerations。
     */
    fun fillGap(groupId: String = mutableState.value.selectedGroupId) {
        if (groupId.isBlank()) return
        val page = mutableState.value.groupPages[groupId] ?: GroupFeedPageState()
        if (
            page.isRefreshing ||
            page.isLoadingMore ||
            loadMoreJobs[groupId]?.isActive == true
        ) {
            return
        }
        if (!repository.hasGap(groupId)) return

        val generation = (loadMoreGenerations[groupId] ?: 0L) + 1L
        loadMoreGenerations[groupId] = generation
        updateGroupPage(groupId) {
            it.copy(isLoadingMore = true, errorMessage = null, needsLogin = false)
        }

        loadMoreJobs[groupId] = viewModelScope.launch {
            try {
                val count = sanitizeHomeTimelineCount(timelineCountProvider())
                val visitedCursors = mutableSetOf<String>()
                var pagesFilled = 0
                while (pagesFilled < MAX_GAP_FILL_PAGES && repository.hasGap(groupId)) {
                    if (!repository.hasMore(groupId)) break
                    val cursorBefore = repository.nextCursor(groupId)
                    if (cursorBefore != null && !visitedCursors.add(cursorBefore)) break
                    val items = repository.loadMore(groupId = groupId, count = count)
                    pagesFilled += 1
                    if (loadMoreGenerations[groupId] != generation) return@launch
                    val hasMore = repository.hasMore(groupId)
                    val nextCursor = repository.nextCursor(groupId)
                    val cursorRepeated = nextCursor != null && nextCursor in visitedCursors
                    updateGroupPage(groupId) {
                        it.copy(
                            items = items,
                            errorMessage = null,
                            needsLogin = false,
                            isEndReached = !hasMore || cursorRepeated
                        )
                    }
                    if (!hasMore || cursorRepeated) break
                }
                if (loadMoreGenerations[groupId] == generation) {
                    updateGroupPage(groupId) { it.copy(isLoadingMore = false) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (loadMoreGenerations[groupId] == generation) {
                    updateGroupPage(groupId) {
                        it.copy(
                            isLoadingMore = false,
                            errorMessage = error.readableMessage("补齐未加载微博失败，请稍后重试"),
                            needsLogin = error.isLoginExpired()
                        )
                    }
                }
            }
        }
    }

    // ---- W5C-2：「分组 / 好友圈」页 ----

    /** 「分组 / 好友圈」页：切换横向胶囊选中的分组，并首次滑入时懒加载。 */
    fun selectGroupsPageGroup(groupId: String) {
        if (mutableState.value.groups.none { it.id == groupId }) return
        mutableState.update { it.copy(groupsPageSelectedGroupId = groupId) }
        ensureGroupLoaded(groupId)
    }

    /** 首次滑入该分组（或选中胶囊）时的懒加载：只触发一次，不阻塞冷启动。 */
    fun ensureGroupLoaded(groupId: String) {
        if (groupId.isBlank()) return
        val page = mutableState.value.groupPages[groupId] ?: GroupFeedPageState()
        if (page.hasLoaded || page.isRefreshing) return
        observeGroup(groupId)
        refreshGroup(groupId)
    }

    /** 「分组 / 好友圈」页下拉刷新：刷新当前胶囊选中的分组（未选中时回退首个非关注分组或全部关注）。 */
    fun refreshGroupsPage() {
        val current = mutableState.value
        val groupId = current.groupsPageSelectedGroupId
            .takeIf { it.isNotBlank() }
            ?: current.friendsGroupId?.takeIf { it.isNotBlank() }
            ?: current.groups.firstOrNull { it.id != FeedRepository.FOLLOWING_GROUP_ID }?.id
            ?: FeedRepository.FOLLOWING_GROUP_ID
        refreshGroup(groupId)
    }

    /** 「分组 / 好友圈」页触底加载更多：加载当前胶囊选中的分组。 */
    fun loadMoreGroupsPage() {
        val groupId = mutableState.value.groupsPageSelectedGroupId
        if (groupId.isNotBlank()) loadMoreGroup(groupId)
    }

    /** 更新屏蔽规则并同步刷新当前列表；仓库侧也会收到同一份配置保证后续页生效。 */
    fun updateFilterConfig(config: FilterConfig) {
        applyFilterConfig(config)
    }

    private var lastMarkedGroupId: String? = null
    private var lastMarkedPostId: String? = null

    /**
     * 界面滚动时静默保存当前读位（同一条不重复写）。只落盘，不实时移动分隔条，
     * 下一次刷新/冷启时由仓库读回并展示 LastReadDivider。
     */
    fun markRead(postId: String) {
        markRead(mutableState.value.selectedGroupId, postId)
    }

    /** W5C-2：按 groupId 记录读位（分组 / 好友圈页用）。 */
    fun markRead(groupId: String, postId: String) {
        if (groupId.isBlank()) return
        if (groupId == lastMarkedGroupId && postId == lastMarkedPostId) return
        lastMarkedGroupId = groupId
        lastMarkedPostId = postId
        viewModelScope.launch {
            try {
                repository.saveReadPosition(groupId = groupId, postId = postId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // 读位只是断点提示，保存失败不打扰用户。
            }
        }
    }

    /** 立即屏蔽指定博主，并从当前列表同步移除命中条目。 */
    fun quickBlockUser(user: RippoUser) {
        val uid = user.id.trim()
        val name = user.screenName.trim()
        if (uid.isEmpty() && name.isEmpty()) return

        val current = mutableState.value.filterConfig
        val existingIndex = current.mutedUsers.indexOfFirst { muted ->
            if (uid.isNotEmpty()) {
                muted.uid == uid
            } else {
                muted.uid.isBlank() && muted.name.equals(name, ignoreCase = true)
            }
        }
        val mutedUsers = if (existingIndex >= 0) {
            current.mutedUsers.mapIndexed { index, muted ->
                if (index != existingIndex) {
                    muted
                } else {
                    muted.copy(
                        name = muted.name.ifBlank { name },
                        enabled = true
                    )
                }
            }
        } else {
            current.mutedUsers + MutedUser(uid = uid, name = name, enabled = true)
        }
        applyFilterConfig(current.copy(mutedUsers = mutedUsers))
    }

    /** 立即屏蔽指定话题；允许传入带或不带 `#` 的话题文本。 */
    fun quickBlockTopic(topic: String) {
        val normalized = ContentFilterEngine.normalizeTopic(topic) ?: return
        val current = mutableState.value.filterConfig
        if (current.mutedTopics.any { it.equals(normalized, ignoreCase = true) }) return
        applyFilterConfig(current.copy(mutedTopics = current.mutedTopics + normalized))
    }

    /** 立即添加关键词规则，并同步隐藏当前列表中命中的微博。 */
    fun quickAddKeyword(
        keyword: String,
        scopes: Set<FilterScope> = setOf(FilterScope.POST, FilterScope.REPOST, FilterScope.COMMENT)
    ) {
        val normalized = keyword.trim()
        if (normalized.isEmpty() || scopes.isEmpty()) return

        val current = mutableState.value.filterConfig
        val existingIndex = current.keywords.indexOfFirst {
            it.text.equals(normalized, ignoreCase = true)
        }
        val keywords = if (existingIndex >= 0) {
            current.keywords.mapIndexed { index, rule ->
                if (index != existingIndex) {
                    rule
                } else {
                    rule.copy(
                        text = normalized,
                        scopes = rule.scopes + scopes,
                        enabled = true
                    )
                }
            }
        } else {
            current.keywords + KeywordRule(
                text = normalized,
                scopes = scopes,
                enabled = true
            )
        }
        applyFilterConfig(current.copy(keywords = keywords))
    }

    /** 双击 Home：发出回顶信号并刷新当前分组。 */
    fun onHomeDoubleTap() {
        val groupId = mutableState.value.selectedGroupId
        updateGroupPage(groupId) {
            it.copy(scrollToTopRequestId = it.scrollToTopRequestId + 1L)
        }
        refreshGroup(groupId)
    }

    /** 单击 Home：仅发出回顶信号，不触发刷新（刷新只走 [refresh] 单一入口）。 */
    fun requestScrollToTop() {
        val groupId = mutableState.value.selectedGroupId
        updateGroupPage(groupId) {
            it.copy(scrollToTopRequestId = it.scrollToTopRequestId + 1L)
        }
    }

    private fun loadGroups() {
        viewModelScope.launch {
            if (loadGroupsSuspend()) {
                refresh()
            }
        }
    }

    /**
     * 拉取并合并分组；当前选中分组不存在时回退到「全部关注」并返回 true（调用方随后 refresh）。
     * 首刷前先过会话门禁；拉取失败只标记错误态、不抛（CancellationException 除外）。
     */
    private suspend fun loadGroupsSuspend(): Boolean {
        awaitFirstRefreshGate()
        return try {
            val groups = mergeGroups(repository.fetchGroups())
            val current = mutableState.value
            val friendsGroupId = groups.firstOrNull {
                it.title.trim().contains(FeedUiState.FRIENDS_GROUP_TITLE)
            }?.id
            val groupsPageSelected = current.groupsPageSelectedGroupId
                .takeIf { id -> groups.any { it.id == id } }
                ?: friendsGroupId
                ?: groups.firstOrNull { it.id != FeedRepository.FOLLOWING_GROUP_ID }?.id
                ?: FeedRepository.FOLLOWING_GROUP_ID
            val selectedExists = groups.any { it.id == current.selectedGroupId }
            if (selectedExists) {
                mutableState.update {
                    it.copy(
                        groups = groups,
                        friendsGroupId = friendsGroupId,
                        groupsPageSelectedGroupId = groupsPageSelected
                    )
                }
                false
            } else {
                val fallbackId = FeedRepository.FOLLOWING_GROUP_ID
                refreshGenerations[fallbackId] = (refreshGenerations[fallbackId] ?: 0L) + 1L
                loadMoreGenerations[fallbackId] = (loadMoreGenerations[fallbackId] ?: 0L) + 1L
                refreshJobs[fallbackId]?.cancel()
                loadMoreJobs[fallbackId]?.cancel()
                mutableState.update {
                    it.copy(
                        groups = groups,
                        friendsGroupId = friendsGroupId,
                        groupsPageSelectedGroupId = groupsPageSelected,
                        selectedGroupId = fallbackId
                    )
                }
                updateGroupPage(fallbackId) { GroupFeedPageState() }
                observeGroup(fallbackId)
                true
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            updateGroupPage(mutableState.value.selectedGroupId) {
                it.copy(
                    errorMessage = error.readableMessage("分组加载失败"),
                    needsLogin = error.isLoginExpired()
                )
            }
            false
        }
    }

    private fun mergeGroups(fetched: List<FeedGroup>): List<FeedGroup> {
        val merged = linkedMapOf<String, FeedGroup>()
        merged[FeedRepository.FOLLOWING_GROUP_ID] = FeedGroup(
            id = FeedRepository.FOLLOWING_GROUP_ID,
            title = "全部关注",
            isSystem = true
        )
        fetched.forEach { group ->
            // 演示/旧接口可能用 "all" 表示全部关注，统一映射到 following 并按 id 去重，
            // 保证「全部关注」在分组列表里只出现一次。
            val rawId = group.id.trim()
            val id = if (
                rawId == LEGACY_ALL_GROUP_ID || group.title.trim() == FOLLOWING_TITLE
            ) {
                FeedRepository.FOLLOWING_GROUP_ID
            } else {
                rawId
            }
            if (id.isNotEmpty()) {
                merged[id] = if (id == FeedRepository.FOLLOWING_GROUP_ID) {
                    group.copy(id = id, title = FOLLOWING_TITLE, isSystem = true)
                } else {
                    group.copy(id = id)
                }
            }
        }
        return merged.values.distinctBy { it.id }
    }

    private fun observeGroup(groupId: String) {
        if (observeJobs[groupId]?.isActive == true) return
        observeJobs[groupId]?.cancel()
        observeJobs[groupId] = viewModelScope.launch {
            try {
                repository.observeFeed(groupId).collect { items ->
                    // 刷新进行中且已有内容时跳过中间推送，避免仓库先写 stateFlow 触发
                    // LazyColumn key 锚定旧首项并滞留多帧；最终 items 与 isRefreshing=false
                    // 在 refreshGroup() 内原子发布。冷启/空列表仍立即展示缓存。
                    val refreshInFlight = refreshJobs[groupId]?.isActive == true
                    val hasExistingItems = mutableState.value.groupPages[groupId]?.items?.isNotEmpty() == true
                    if (refreshInFlight && hasExistingItems) {
                        return@collect
                    }
                    updateGroupPage(groupId) { it.copy(items = items) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                updateGroupPage(groupId) {
                    it.copy(
                        errorMessage = error.readableMessage("信息流更新失败"),
                        needsLogin = error.isLoginExpired()
                    )
                }
            }
        }
    }

    private fun applyFilterConfig(config: FilterConfig) {
        val evaluator = ContentFilterEngine(config)
        mutableState.update { current ->
            val filteredPages = current.groupPages.mapValues { (_, page) ->
                page.copy(
                    items = page.items.filterNot { item ->
                        item is FeedItem.Post && evaluator.shouldHidePost(item.post)
                    }
                )
            }
            val filteredItems = if (current.groupPages.isEmpty()) {
                current.items.filterNot { item ->
                    item is FeedItem.Post && evaluator.shouldHidePost(item.post)
                }
            } else {
                filteredPages[current.selectedGroupId]?.items ?: emptyList()
            }
            current.copy(
                filterConfig = config,
                groupPages = filteredPages,
                items = filteredItems
            )
        }
        repository.updateFilterConfig(config)
    }

    /** 把单个 groupId 的页面状态写回 map；若为首页当前组则同步刷新镜像字段。 */
    private fun updateGroupPage(
        groupId: String,
        transform: (GroupFeedPageState) -> GroupFeedPageState
    ) {
        mutableState.update { state ->
            val before = state.groupPages[groupId] ?: GroupFeedPageState()
            val after = transform(before)
            val pages = state.groupPages + (groupId to after)
            if (state.selectedGroupId == groupId) {
                state.copy(
                    groupPages = pages,
                    items = after.items,
                    isRefreshing = after.isRefreshing,
                    isLoadingMore = after.isLoadingMore,
                    errorMessage = after.errorMessage,
                    needsLogin = after.needsLogin,
                    isEndReached = after.isEndReached,
                    scrollToTopRequestId = after.scrollToTopRequestId,
                    refreshRequestId = after.refreshRequestId
                )
            } else {
                state.copy(groupPages = pages)
            }
        }
    }

    /** 切换首页当前组时把镜像字段切到该组自己的状态。 */
    private fun FeedUiState.withSelectedGroup(groupId: String): FeedUiState {
        val page = groupPages[groupId] ?: GroupFeedPageState()
        return copy(
            selectedGroupId = groupId,
            items = page.items,
            isRefreshing = page.isRefreshing,
            isLoadingMore = page.isLoadingMore,
            errorMessage = page.errorMessage,
            needsLogin = page.needsLogin,
            isEndReached = page.isEndReached,
            scrollToTopRequestId = page.scrollToTopRequestId,
            refreshRequestId = page.refreshRequestId
        )
    }

    /**
     * 把底层异常翻译成用户能懂的话：绝不把 `ok=-100` 之类的工程码原样抛给界面。
     * 登录失效、网络不畅分别归类，其余一律落回操作级兜底文案。
     */
    private fun Throwable.readableMessage(fallback: String): String {
        // 结构化失败优先：直接用 kind 的固定人话文案（含 NEED_LOGIN/RISK_OR_CAPTCHA 等）。
        structuredKind()?.let { kind ->
            return kind.userMessage
        }
        val raw = message.orEmpty()
        val lower = raw.lowercase()
        return when {
            isLoginExpiredByMessage() -> "登录可能已过期，请重新登录后重试"
            lower.contains("timeout") ||
                lower.contains("connect") ||
                lower.contains("network") ||
                lower.contains("unreachable") ||
                "网络" in raw -> "网络连接不畅，请检查网络后重试"
            else -> fallback
        }
    }

    /** 优先用结构化 failureKind 判定登录失效（新协议抛 OnlineException/WeiboApiException）。 */
    private fun Throwable.isLoginExpired(): Boolean =
        structuredKind() == OnlineFailureKind.NEED_LOGIN || isLoginExpiredByMessage()

    private fun Throwable.structuredKind(): OnlineFailureKind? {
        var current: Throwable? = this
        repeat(MAX_CAUSE_DEPTH) {
            when (val error = current) {
                null -> return null
                is OnlineException -> return error.kind
                is WeiboApiException -> return error.failureKind
                else -> current = error.cause
            }
        }
        return null
    }

    /** 字符串匹配仅作旧异常兜底，覆盖整条 cause 链的 message。 */
    private fun Throwable.isLoginExpiredByMessage(): Boolean {
        var current: Throwable? = this
        repeat(MAX_CAUSE_DEPTH) {
            val raw = current?.message.orEmpty()
            if (raw.isLoginExpiredMessage()) return true
            current = current?.cause
        }
        return false
    }

    private fun String.isLoginExpiredMessage(): Boolean {
        val raw = this
        val lower = raw.lowercase()
        return raw.contains("-100") ||
            raw.contains("401") ||
            raw.contains("403") && "登录" in raw ||
            lower.contains("unauthorized") ||
            ("登录" in raw && ("过期" in raw || "失效" in raw || "未登录" in raw))
    }

    internal companion object {
        const val MAX_CONSECUTIVE_EMPTY_LOAD_MORE_PAGES = 5
        /** 断档补齐一次最多前拉的页数（有界，避免无限请求）。 */
        const val MAX_GAP_FILL_PAGES = 5
        private const val LEGACY_ALL_GROUP_ID = "all"
        private const val FOLLOWING_TITLE = "全部关注"
        private const val MAX_CAUSE_DEPTH = 8
    }
}

/** §W5E-3 首页条数合法值集合。 */
val HOME_TIMELINE_COUNT_OPTIONS: List<Int> = listOf(20, 30, 50)

/** 仅接受 20 / 30 / 50，其余（含自动档）回退默认 20 条。 */
fun sanitizeHomeTimelineCount(count: Int): Int =
    if (count in HOME_TIMELINE_COUNT_OPTIONS) count else FeedRepository.DEFAULT_PAGE_SIZE

/** 把设置存储值（"AUTO" / "20" / "30" / "50"）解析为接口 `count` 参数。 */
fun resolveHomeTimelineCount(raw: String?): Int =
    sanitizeHomeTimelineCount(raw?.trim()?.toIntOrNull() ?: FeedRepository.DEFAULT_PAGE_SIZE)
