package dev.rippo.app.data.repo

import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoPost
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * 首页时间线仓库：负责严格按时间倒序排列、按 `post.id` 去重、`max_id` 游标分页、
 * 屏蔽规则实时过滤，以及冷启动“已刷到上次看过的位置”标记注入。
 */
class FeedRepository(
    private val remoteSource: TimelineRemoteSource,
    private val filterEvaluator: PostFilterEvaluator,
    private val readPositionStore: ReadPositionStore,
    initialFilterConfig: FilterConfig = FilterConfig()
) {
    private data class GroupFeedState(
        val postsById: Map<String, RippoPost> = emptyMap(),
        val nextMaxId: String? = null,
        val hasMore: Boolean = false,
        val lastReadPostId: String? = null,
        val visitedCursors: Set<String> = emptySet(),
        /** 刷新前旧顶部帖 id：刷新带来新可见帖时记录，buildFeedItems 在其前插「上次刷到这里」。 */
        val refreshBoundaryPostId: String? = null,
        /** 新旧内容间是否仍有未加载的断档：buildFeedItems 用 GapPrompt 取代 RefreshBoundary。 */
        val gapPending: Boolean = false
    )

    private class GroupFeed {
        val stateFlow = MutableStateFlow(GroupFeedState())
        val stateMutex = Mutex()
        val loadMoreMutex = Mutex()
        val generation = AtomicLong(0L)
        var readRevision: Long = 0L
        /** 浏览期间静默写入的读位，留待下一次 refresh 时生效为分隔条，不实时移动分隔条。 */
        var pendingReadPostId: String? = null
    }

    private val groups = mutableMapOf<String, GroupFeed>()
    private val filterConfig = MutableStateFlow(initialFilterConfig)

    /**
     * 订阅指定分组的实时信息流；当过滤规则或阅读标记变化时立即重新计算并推送。
     */
    fun observeFeed(groupId: String = FOLLOWING_GROUP_ID): Flow<List<FeedItem>> {
        val group = groupFor(groupId)
        return combine(group.stateFlow, filterConfig) { state, config ->
            buildFeedItems(groupId = groupId, state = state, config = config)
        }
    }

    /**
     * 立即更新当前过滤配置，已加载的信息流无需重新请求网络即可即时隐藏命中条目。
     */
    fun updateFilterConfig(config: FilterConfig) {
        filterConfig.value = config
    }

    suspend fun fetchGroups(): List<FeedGroup> = remoteSource.fetchGroups()

    /** 服务端分页是否还有下一页（只读快照），供上层判定是否到底，避免整页被过滤时误判。 */
    fun hasMore(groupId: String = FOLLOWING_GROUP_ID): Boolean =
        groupFor(groupId).stateFlow.value.hasMore

    /** 当前分组的下一页分页游标（只读快照），供上层检测游标循环。 */
    fun nextCursor(groupId: String = FOLLOWING_GROUP_ID): String? =
        groupFor(groupId).stateFlow.value.nextMaxId

    /** 刷新后新旧内容之间是否仍有未加载的断档（只读快照），供 ViewModel 决定是否可补拉。 */
    fun hasGap(groupId: String = FOLLOWING_GROUP_ID): Boolean =
        groupFor(groupId).stateFlow.value.gapPending

    /** 当前分组是否存在刷新衔接边界（只读快照）。 */
    fun hasRefreshBoundary(groupId: String = FOLLOWING_GROUP_ID): Boolean =
        groupFor(groupId).stateFlow.value.refreshBoundaryPostId != null

    /** 当前刷新边界的锚点（刷新前旧顶部帖 id，只读快照）。 */
    fun refreshBoundaryPostId(groupId: String = FOLLOWING_GROUP_ID): String? =
        groupFor(groupId).stateFlow.value.refreshBoundaryPostId

    /**
     * 刷新指定分组第一页，并从本地读取上次阅读位置以在冷启动时恢复断点提示。
     *
     * 刷新采用“保留旧内容 + 游标保位”合并策略（见 [mergeRefreshedPage]）：
     * 无新可见微博时不覆盖已加载的深游标与 `hasMore`，有新微博时安全合并并选择不漏页的游标。
     */
    suspend fun refresh(
        groupId: String = FOLLOWING_GROUP_ID,
        count: Int = DEFAULT_PAGE_SIZE
    ): List<FeedItem> {
        val group = groupFor(groupId)
        val (token, readRevision) = group.stateMutex.withLock {
            group.generation.incrementAndGet() to group.readRevision
        }
        val lastReadId = readPositionStore.getLastReadPostId(groupId)
        val page = fetchPage(groupId = groupId, maxId = null, count = count)
        val state = group.stateMutex.withLock {
            if (group.generation.get() != token) {
                group.stateFlow.value
            } else {
                val latest = group.stateFlow.value
                val resolvedLastReadId = if (group.readRevision != readRevision) {
                    group.pendingReadPostId ?: latest.lastReadPostId
                } else {
                    lastReadId
                }
                val nextState = mergeRefreshedPage(latest, page)
                    .copy(lastReadPostId = resolvedLastReadId)
                group.stateFlow.value = nextState
                // 让刷新期间启动的 loadMore 请求失效，避免把旧页合并进新时间线。
                group.generation.incrementAndGet()
                nextState
            }
        }
        return buildFeedItems(groupId = groupId, state = state, config = filterConfig.value)
    }

    /**
     * 使用游标 `max_id` 加载下一页历史微博，并与已有数据按 `post.id` 去重合并。
     */
    suspend fun loadMore(
        groupId: String = FOLLOWING_GROUP_ID,
        count: Int = DEFAULT_PAGE_SIZE
    ): List<FeedItem> {
        val group = groupFor(groupId)
        return group.loadMoreMutex.withLock {
            val (token, current) = group.stateMutex.withLock {
                group.generation.get() to group.stateFlow.value
            }
            val cursor = current.nextMaxId
            if (!current.hasMore || cursor == null) {
                return@withLock buildFeedItems(groupId = groupId, state = current, config = filterConfig.value)
            }

            val page = fetchPage(groupId = groupId, maxId = cursor, count = count)
            val updatedState = group.stateMutex.withLock {
                if (group.generation.get() != token) {
                    group.stateFlow.value
                } else {
                    val latest = group.stateFlow.value
                    val merged = LinkedHashMap(latest.postsById)
                    for (post in page.posts) {
                        merged[post.id] = post
                    }
                    val updatedVisitedCursors = latest.visitedCursors + cursor
                    // 服务端若原样返回同一游标或进入 A -> B -> A 循环，立即停止并标记到底。
                    val nextCursor = page.nextMaxId
                    val stuckCursor = nextCursor != null && nextCursor in updatedVisitedCursors
                    val nextHasMore = page.hasMore && nextCursor != null && !stuckCursor
                    val coversBoundary = pageCoversRefreshBoundary(latest, page)
                    val nextState = latest.copy(
                        postsById = merged,
                        nextMaxId = nextCursor,
                        hasMore = nextHasMore,
                        visitedCursors = updatedVisitedCursors,
                        // 翻到的页覆盖/包含边界帖，或游标耗尽（hasMore=false）都说明断档不再存在。
                        gapPending = latest.gapPending && !coversBoundary && nextHasMore
                    )
                    group.stateFlow.value = nextState
                    nextState
                }
            }
            buildFeedItems(groupId = groupId, state = updatedState, config = filterConfig.value)
        }
    }

    /**
     * 记录指定分组的最新已读微博 ID。
     */
    suspend fun markRead(groupId: String = FOLLOWING_GROUP_ID, postId: String) {
        readPositionStore.saveLastReadPostId(groupId, postId)
        val group = groupFor(groupId)
        group.stateMutex.withLock {
            group.readRevision += 1
            group.stateFlow.value = group.stateFlow.value.copy(lastReadPostId = postId)
        }
    }

    /**
     * 浏览期间静默保存读位：只落盘并记为待生效读位，不改动当前 stateFlow，
     * 分隔条不会随滚动实时跳动；下一次 [refresh] 时读回并展示在该位置。
     */
    suspend fun saveReadPosition(groupId: String = FOLLOWING_GROUP_ID, postId: String) {
        readPositionStore.saveLastReadPostId(groupId, postId)
        val group = groupFor(groupId)
        group.stateMutex.withLock {
            group.readRevision += 1
            group.pendingReadPostId = postId
        }
    }

    /**
     * 清除指定分组的上次阅读位置标记。
     */
    suspend fun clearReadPosition(groupId: String = FOLLOWING_GROUP_ID) {
        readPositionStore.clearLastReadPostId(groupId)
        val group = groupFor(groupId)
        group.stateMutex.withLock {
            group.readRevision += 1
            // 待生效读位必须同步清空，否则 refresh 提交时会读到已清除的 pending 把分隔条复活。
            group.pendingReadPostId = null
            group.stateFlow.value = group.stateFlow.value.copy(lastReadPostId = null)
        }
    }

    private fun groupFor(groupId: String): GroupFeed {
        return synchronized(groups) {
            groups.getOrPut(groupId) { GroupFeed() }
        }
    }

    private suspend fun fetchPage(groupId: String, maxId: String?, count: Int): TimelinePage {
        return if (groupId == FOLLOWING_GROUP_ID) {
            remoteSource.fetchFollowing(maxId = maxId, count = count)
        } else {
            remoteSource.fetchGroupTimeline(groupId = groupId, maxId = maxId, count = count)
        }
    }

    /**
     * 刷新合并与游标保位规则（纯本地状态计算，不发起网络请求）：
     *
     * 1. 已加载内容一律按 `post.id` 去重合并保留，刷新不再用首屏替换整条列表，避免丢失已翻到的旧页。
     * 2. 首屏没有带来任何“新的可见微博”（全部是已加载旧帖、空页，或新增内容整页被当前过滤规则/
     *    广告屏蔽）时，保留旧游标与 `hasMore`：较浅的首屏 `nextMaxId` 不得覆盖已加载到底部的旧游标，
     *    已确认到底的 `hasMore=false` 也不得被刷新重新置为可翻页。
     * 3. 首屏带来新可见微博时，只要首屏已经覆盖到旧已加载区间（首屏最早一条不新于旧顶部），
     *    就没有未加载空档：若刷新页没有延伸到旧底部之外，保留更深的旧游标；若刷新页比旧底部更深，
     *    采用刷新页游标。若首屏最早一条仍新于旧顶部（新帖超过单页，可能存在空档），或刷新游标
     *    指向未加载位置，则采用刷新页游标继续翻页填补空档，靠 `post.id` 去重避免重复。
     * 4. 旧状态为空时直接采用首屏的帖子、游标与 `hasMore`。
     * 5. 刷新带来新可见帖时记录旧顶部为 `refreshBoundaryPostId`（在其前插「上次刷到这里」）；
     *    首屏最早一条仍新于旧顶部（无重叠）且刷新页仍有下一页时 `gapPending=true`（插断档提示）。
     */
    private fun mergeRefreshedPage(current: GroupFeedState, page: TimelinePage): GroupFeedState {
        val mergedPosts = LinkedHashMap(current.postsById)
        var addsNewVisiblePost = false
        val config = filterConfig.value
        for (post in page.posts) {
            if (post.id !in current.postsById && !filterEvaluator.shouldHide(post, config)) {
                addsNewVisiblePost = true
            }
            mergedPosts[post.id] = post
        }
        if (current.postsById.isEmpty()) {
            return GroupFeedState(
                postsById = mergedPosts,
                nextMaxId = page.nextMaxId,
                hasMore = page.hasMore && page.nextMaxId != null
            )
        }
        if (!addsNewVisiblePost) {
            return current.copy(postsById = mergedPosts)
        }
        val oldTop = current.postsById.values.minWithOrNull(CHRONOLOGICAL_COMPARATOR)
        val adoptRefreshCursor = shouldAdoptRefreshCursor(current, page)
        val pageBottom = page.posts.maxWithOrNull(CHRONOLOGICAL_COMPARATOR)
        // 新页最早一条仍新于旧顶部：新旧内容没有重叠，可能存在未加载空档。
        val pageReachesOldTop = pageBottom == null || oldTop == null ||
            CHRONOLOGICAL_COMPARATOR.compare(pageBottom, oldTop) >= 0
        val hasNextPage = page.hasMore && page.nextMaxId != null
        val gapPending = adoptRefreshCursor && !pageReachesOldTop && hasNextPage
        if (adoptRefreshCursor) {
            return GroupFeedState(
                postsById = mergedPosts,
                nextMaxId = page.nextMaxId,
                hasMore = hasNextPage,
                refreshBoundaryPostId = oldTop?.id,
                gapPending = gapPending
            )
        }
        if (current.gapPending) {
            // 已有未填补断档且本次刷新与当前顶部重叠：保留原 gapPending、锚点与补拉游标，仅合并新到达帖子。
            return current.copy(postsById = mergedPosts)
        }
        return current.copy(
            postsById = mergedPosts,
            refreshBoundaryPostId = oldTop?.id,
            gapPending = gapPending
        )
    }

    /** 本次翻到的页是否已覆盖/包含刷新边界锚点帖（用于清掉断档提示）。 */
    private fun pageCoversRefreshBoundary(current: GroupFeedState, page: TimelinePage): Boolean {
        val boundaryId = current.refreshBoundaryPostId ?: return false
        if (page.posts.any { it.id == boundaryId }) return true
        val boundaryPost = current.postsById[boundaryId] ?: return false
        val pageBottom = page.posts.maxWithOrNull(CHRONOLOGICAL_COMPARATOR) ?: return false
        return CHRONOLOGICAL_COMPARATOR.compare(pageBottom, boundaryPost) >= 0
    }

    private fun shouldAdoptRefreshCursor(current: GroupFeedState, page: TimelinePage): Boolean {
        val pageBottom = page.posts.maxWithOrNull(CHRONOLOGICAL_COMPARATOR) ?: return false
        val oldTop = current.postsById.values.minWithOrNull(CHRONOLOGICAL_COMPARATOR) ?: return true
        val pageReachesOldRange = CHRONOLOGICAL_COMPARATOR.compare(pageBottom, oldTop) >= 0
        if (pageReachesOldRange) {
            if (!current.hasMore) return false
            val oldBottom = current.postsById.values.maxWithOrNull(CHRONOLOGICAL_COMPARATOR)
                ?: return true
            // 刷新页最早一条比旧底部更旧：刷新页已延伸到更深位置，采用刷新游标。
            return CHRONOLOGICAL_COMPARATOR.compare(pageBottom, oldBottom) > 0
        }
        // 首屏最早一条仍新于旧顶部，可能存在未加载的新帖空档；
        // 若刷新游标正好指向已加载旧帖，说明空档为空，保留旧游标即可避免重复翻页。
        val refreshCursor = page.nextMaxId
        if (!refreshCursor.isNullOrBlank() && refreshCursor in current.postsById) return false
        return true
    }

    private fun buildFeedItems(
        groupId: String,
        state: GroupFeedState,
        config: FilterConfig
    ): List<FeedItem> {
        val visiblePosts = state.postsById.values
            .asSequence()
            .filterNot { filterEvaluator.shouldHide(it, config) }
            .sortedWith(CHRONOLOGICAL_COMPARATOR)
            .toList()

        if (visiblePosts.isEmpty()) return emptyList()

        val lastReadId = state.lastReadPostId
        val lastReadIndex = if (lastReadId != null) {
            visiblePosts.indexOfFirst { it.id == lastReadId }
        } else {
            -1
        }
        val boundaryIndex = resolveRefreshBoundaryIndex(visiblePosts, state)

        // 仅当上方存在更新的微博时，在上次看过的位置前插入分隔提示
        if (lastReadIndex <= 0 && boundaryIndex <= 0) {
            return visiblePosts.map { FeedItem.Post(it) }
        }

        val items = ArrayList<FeedItem>(visiblePosts.size + 2)
        visiblePosts.forEachIndexed { index, post ->
            when {
                // 边界提示与上次阅读分隔同位置时只保留一条（边界提示优先，避免两条分隔叠在一起）。
                index == boundaryIndex -> items.add(buildRefreshBoundaryItem(groupId, state))
                index == lastReadIndex -> items.add(
                    FeedItem.LastReadDivider(groupId = groupId, lastReadPostId = lastReadId!!)
                )
            }
            items.add(FeedItem.Post(post))
        }
        return items
    }

    /** 刷新边界锚点（旧顶部帖）在可见列表中的插入下标；锚点被过滤时按时间定位其后的首条旧帖。 */
    private fun resolveRefreshBoundaryIndex(visiblePosts: List<RippoPost>, state: GroupFeedState): Int {
        val boundaryId = state.refreshBoundaryPostId ?: return -1
        val directIndex = visiblePosts.indexOfFirst { it.id == boundaryId }
        if (directIndex > 0) return directIndex
        if (directIndex == 0) return -1
        val anchor = state.postsById[boundaryId] ?: return -1
        val fallbackIndex = visiblePosts.indexOfFirst { CHRONOLOGICAL_COMPARATOR.compare(it, anchor) >= 0 }
        return if (fallbackIndex > 0) fallbackIndex else -1
    }

    private fun buildRefreshBoundaryItem(groupId: String, state: GroupFeedState): FeedItem {
        val anchorPostId = state.refreshBoundaryPostId
            ?: error("refresh boundary requires anchor post id")
        return if (state.gapPending) {
            FeedItem.GapPrompt(groupId = groupId, anchorPostId = anchorPostId)
        } else {
            FeedItem.RefreshBoundary(groupId = groupId, anchorPostId = anchorPostId)
        }
    }

    companion object {
        const val FOLLOWING_GROUP_ID = "following"
        const val DEFAULT_PAGE_SIZE = 20

        private val WEIBO_DATE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss Z yyyy", Locale.ENGLISH)

        private val CHRONOLOGICAL_COMPARATOR: Comparator<RippoPost> =
            compareByDescending<RippoPost> { parseTimestampMillis(it.createdAt) }
                .thenByDescending { it.id }

        internal fun parseTimestampMillis(raw: String): Long {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return 0L

            trimmed.toLongOrNull()?.let { numeric ->
                return if (numeric in 1L..9_999_999_999L) numeric * 1000L else numeric
            }

            runCatching { return Instant.parse(trimmed).toEpochMilli() }.let { }
            runCatching { return OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }.let { }
            runCatching {
                return OffsetDateTime.parse(trimmed, WEIBO_DATE_FORMATTER).toInstant().toEpochMilli()
            }.let { }
            return 0L
        }
    }
}
