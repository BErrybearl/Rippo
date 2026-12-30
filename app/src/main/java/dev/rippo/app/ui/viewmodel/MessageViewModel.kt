package dev.rippo.app.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.ui.message.CommentMessageItem
import dev.rippo.app.ui.message.DirectMessageConversation
import dev.rippo.app.ui.message.LikeMessageItem
import dev.rippo.app.ui.message.MentionMessageItem
import dev.rippo.app.ui.message.MessageCategory
import dev.rippo.app.ui.message.MessageTab
import dev.rippo.app.ui.message.MessageUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 消息页各分区的未读数量。 */
data class MessageUnreadCounts(
    val directMessages: Int = 0,
    val mentions: Int = 0,
    val comments: Int = 0,
    val likes: Int = 0
) {
    val total: Int
        get() = directMessages + mentions + comments + likes

    fun countFor(tab: MessageTab): Int = when (tab) {
        MessageTab.DM -> directMessages
        MessageTab.MENTIONS -> mentions
        MessageTab.COMMENTS -> comments
        MessageTab.LIKES -> likes
    }

    /** W5C-3 消息分类二级页（@我 / 评论 / 赞）对应的未读数。 */
    fun countFor(category: MessageCategory): Int = when (category) {
        MessageCategory.MENTIONS -> mentions
        MessageCategory.COMMENTS -> comments
        MessageCategory.LIKES -> likes
    }
}

/** 一次消息刷新返回的列表和未读数。 */
data class MessageSnapshot(
    val conversations: List<DirectMessageConversation> = emptyList(),
    val mentions: List<MentionMessageItem> = emptyList(),
    val comments: List<CommentMessageItem> = emptyList(),
    val likes: List<LikeMessageItem> = emptyList(),
    val unreadCounts: MessageUnreadCounts = MessageUnreadCounts()
)

fun interface MessageDataSource {
    suspend fun load(): MessageSnapshot
}

/**
 * 本地已读水位（W5C-3）：
 *
 * - `*Ids` 是「清理未读」/「仅本类标记已读」时已经读过的条目 ID 快照，用于把条目上的
 *   蓝色未读点与私信未读数字压掉，跨重启保持；
 * - `clearedCounts` 是同一时刻服务端未读计数的基线：之后拉到的新快照用
 *   `serverCount - clearedCount` 的差值点亮「更新的消息」，避免旧未读被服务端再次
 *   返回时重新点亮；
 * - `lastReadAtEpochMillis` 是最近一次本地清理的时间戳（诊断/排序用）。
 *
 * 全部为本地状态：**不发送**任何远端 clearUnread 请求。
 */
data class MessageReadWatermark(
    val mentionIds: Set<String> = emptySet(),
    val commentIds: Set<String> = emptySet(),
    val likeIds: Set<String> = emptySet(),
    val conversationIds: Set<String> = emptySet(),
    val clearedCounts: MessageUnreadCounts = MessageUnreadCounts(),
    val lastReadAtEpochMillis: Long = 0L,
)

/** 消息页的本地状态（已读水位 + 私信置顶），由 [MessageLocalStore] 持久化。 */
data class MessageLocalState(
    val watermark: MessageReadWatermark = MessageReadWatermark(),
    val pinnedConversationIds: Set<String> = emptySet(),
)

/** 消息页本地状态存储接口；默认实现为 [InMemoryMessageLocalStore]，正式接 [SharedPreferencesMessageLocalStore]。 */
interface MessageLocalStore {
    fun load(): MessageLocalState
    fun save(state: MessageLocalState)
}

/** 仅内存实现（单测/无 Context 的默认回退；进程重启即丢，方便旧测试零改动）。 */
class InMemoryMessageLocalStore(initial: MessageLocalState = MessageLocalState()) : MessageLocalStore {
    private var state: MessageLocalState = initial
    override fun load(): MessageLocalState = state
    override fun save(state: MessageLocalState) {
        this.state = state
    }
}

/** SharedPreferences 版消息本地状态：已读水位与私信置顶跨重启保留。 */
class SharedPreferencesMessageLocalStore(context: Context) : MessageLocalStore {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): MessageLocalState = MessageLocalState(
        watermark = MessageReadWatermark(
            mentionIds = prefs.getStringSet(KEY_MENTION_IDS, emptySet()).orEmpty().toSet(),
            commentIds = prefs.getStringSet(KEY_COMMENT_IDS, emptySet()).orEmpty().toSet(),
            likeIds = prefs.getStringSet(KEY_LIKE_IDS, emptySet()).orEmpty().toSet(),
            conversationIds = prefs.getStringSet(KEY_CONVERSATION_IDS, emptySet()).orEmpty().toSet(),
            clearedCounts = MessageUnreadCounts(
                directMessages = prefs.getInt(KEY_CLEARED_DIRECT_MESSAGES, 0),
                mentions = prefs.getInt(KEY_CLEARED_MENTIONS, 0),
                comments = prefs.getInt(KEY_CLEARED_COMMENTS, 0),
                likes = prefs.getInt(KEY_CLEARED_LIKES, 0),
            ),
            lastReadAtEpochMillis = prefs.getLong(KEY_LAST_READ_AT, 0L),
        ),
        pinnedConversationIds = prefs.getStringSet(KEY_PINNED_CONVERSATION_IDS, emptySet()).orEmpty().toSet(),
    )

    override fun save(state: MessageLocalState) {
        prefs.edit()
            .putStringSet(KEY_MENTION_IDS, state.watermark.mentionIds)
            .putStringSet(KEY_COMMENT_IDS, state.watermark.commentIds)
            .putStringSet(KEY_LIKE_IDS, state.watermark.likeIds)
            .putStringSet(KEY_CONVERSATION_IDS, state.watermark.conversationIds)
            .putInt(KEY_CLEARED_DIRECT_MESSAGES, state.watermark.clearedCounts.directMessages)
            .putInt(KEY_CLEARED_MENTIONS, state.watermark.clearedCounts.mentions)
            .putInt(KEY_CLEARED_COMMENTS, state.watermark.clearedCounts.comments)
            .putInt(KEY_CLEARED_LIKES, state.watermark.clearedCounts.likes)
            .putLong(KEY_LAST_READ_AT, state.watermark.lastReadAtEpochMillis)
            .putStringSet(KEY_PINNED_CONVERSATION_IDS, state.pinnedConversationIds)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "rippo_message_local_state"
        const val KEY_MENTION_IDS = "watermark_mention_ids"
        const val KEY_COMMENT_IDS = "watermark_comment_ids"
        const val KEY_LIKE_IDS = "watermark_like_ids"
        const val KEY_CONVERSATION_IDS = "watermark_conversation_ids"
        const val KEY_CLEARED_DIRECT_MESSAGES = "cleared_direct_messages"
        const val KEY_CLEARED_MENTIONS = "cleared_mentions"
        const val KEY_CLEARED_COMMENTS = "cleared_comments"
        const val KEY_CLEARED_LIKES = "cleared_likes"
        const val KEY_LAST_READ_AT = "last_read_at"
        const val KEY_PINNED_CONVERSATION_IDS = "pinned_conversation_ids"
    }
}

/**
 * 远端「一键清理未读」的扩展接口（尚未接入，默认 null 不调用）。
 *
 * 微博当前没有经真机验证的 clearUnread 端点；W5C-3 明确**不伪造**该请求。
 * 后续实测确认端点后，把实现经 [MessageViewModel] 构造参数注入即可在本地已读水位
 * 生效后追加一次远端同步——本地 UI 行为与水位语义保持不变。
 */
fun interface MessageRemoteUnreadClearer {
    suspend fun clearUnread(categories: Set<MessageCategory>): Boolean
}

/**
 * 消息页状态管理（W5C-3 统一消息页）：
 * - 一次刷新拉回私信 + 三类通知；保持 `isRefreshing` / `errorMessage` / `loadFailure` 旧流程；
 * - 离线搜索：`setSearchQuery` 只改本地 state，由 [MessageUiState.visibleConversations] 等
 *   派生列表按昵称与内容摘要过滤，零 API 调用；
 * - 本地已读水位：`clearAllUnread`（扫帚）/ `markCategoryRead`（仅本类）立即清零本地红点与
 *   计数并写 [MessageLocalStore] 跨重启保持，直至新快照有更多未读再点亮；
 * - 私信置顶：`togglePinnedConversation` 本地排序用，服务端置顶字段由 model 的 `isPinned` 承载。
 */
class MessageViewModel(
    private val dataSource: MessageDataSource,
    private val coroutineScope: CoroutineScope? = null,
    private val localStore: MessageLocalStore = InMemoryMessageLocalStore(),
    private val remoteUnreadClearer: MessageRemoteUnreadClearer? = null,
    /** §W5E-3「私信回车发送消息」初始值；默认 false = 现状。 */
    initialEnterToSendEnabled: Boolean = false,
    /** §W5E-3「消息页屏蔽订阅类私信」初始值；默认 false = 现状。 */
    initialBlockSubscriptionMessages: Boolean = false,
    /** §W5E-3「数字红点提醒类型」初始集合；默认全选 = 现状。 */
    initialBadgeReminderCategories: Set<MessageCategory> = DEFAULT_MESSAGE_BADGE_CATEGORIES,
    /** 订阅类私信判定器；默认仅匹配明确的订阅服务账号/认证说明，避免误伤普通蓝 V 私信。 */
    private val subscriptionConversationPredicate: (DirectMessageConversation) -> Boolean =
        ::defaultIsSubscriptionConversation,
) : ViewModel() {
    private val scope: CoroutineScope
        get() = coroutineScope ?: viewModelScope

    private val _uiState = MutableStateFlow(MessageUiState())
    val uiState: StateFlow<MessageUiState> = _uiState.asStateFlow()

    private val _unreadCounts = MutableStateFlow(MessageUnreadCounts())
    val unreadCounts: StateFlow<MessageUnreadCounts> = _unreadCounts.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _enterToSendEnabled = MutableStateFlow(initialEnterToSendEnabled)
    val enterToSendEnabled: StateFlow<Boolean> = _enterToSendEnabled.asStateFlow()

    private val _blockSubscriptionMessages = MutableStateFlow(initialBlockSubscriptionMessages)
    val blockSubscriptionMessages: StateFlow<Boolean> = _blockSubscriptionMessages.asStateFlow()

    private val _badgeReminderCategories = MutableStateFlow(initialBadgeReminderCategories)
    val badgeReminderCategories: StateFlow<Set<MessageCategory>> = _badgeReminderCategories.asStateFlow()

    private var localState: MessageLocalState = MessageLocalState()

    /** 最近一次快照里服务端给的原始未读数（未扣本地已读水位）。 */
    private var serverUnreadCounts: MessageUnreadCounts = MessageUnreadCounts()
    private var latestSnapshot: MessageSnapshot? = null

    init {
        localState = runCatching { localStore.load() }.getOrElse { MessageLocalState() }
        _uiState.update {
            it.copy(
                readWatermark = localState.watermark,
                pinnedConversationIds = localState.pinnedConversationIds
            )
        }
        refresh()
    }

    /** 旧 4-Tab 的选中态只是源码兼容字段：W5C-3 已移除 Tab 切换条，新 UI 不再读取它。 */
    fun selectTab(tab: MessageTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    /** 离线搜索关键字（只过滤已加载数据，不触发任何网络请求）。 */
    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun refresh() {
        if (_isRefreshing.value) return
        _isRefreshing.value = true
        _errorMessage.value = null
        _uiState.update { it.copy(loadFailure = null) }

        scope.launch {
            try {
                val snapshot = dataSource.load()
                latestSnapshot = snapshot
                applySnapshot(snapshot)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                _errorMessage.value = error.message?.takeIf { it.isNotBlank() }
                    ?: "刷新消息失败，请稍后重试"
                _uiState.update { current ->
                    current.copy(loadFailure = OnlineFailureKind.fromThrowable(error))
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    /** 私信输入框回车发送开关（供 ChatThreadScreen 绑定）。 */
    fun setEnterToSendEnabled(enabled: Boolean) {
        _enterToSendEnabled.value = enabled
    }

    /** 屏蔽/恢复订阅类私信展示：使用最近缓存快照即时重算，不额外请求网络。 */
    fun setBlockSubscriptionMessages(enabled: Boolean) {
        if (_blockSubscriptionMessages.value == enabled) return
        _blockSubscriptionMessages.value = enabled
        latestSnapshot?.let(::applySnapshot) ?: recomputeUnreadCounts()
    }

    /** 设置数字红点提醒类型（评论 / @我 / 点赞多选）。 */
    fun setBadgeReminderCategories(categories: Set<MessageCategory>) {
        if (_badgeReminderCategories.value == categories) return
        _badgeReminderCategories.value = categories
        _uiState.update { it.copy(badgeReminderCategories = categories) }
        recomputeUnreadCounts()
    }

    private fun applySnapshot(snapshot: MessageSnapshot) {
        serverUnreadCounts = snapshot.unreadCounts
        val visibleConversations = filterConversationsForSubscription(
            conversations = snapshot.conversations,
            blockSubscription = _blockSubscriptionMessages.value,
            predicate = subscriptionConversationPredicate,
        )
        _uiState.update { current ->
            current.copy(
                conversations = visibleConversations,
                mentions = snapshot.mentions,
                comments = snapshot.comments,
                likes = snapshot.likes,
                loadFailure = null
            )
        }
        recomputeUnreadCounts()
    }

    /**
     * 扫帚「清理未读」：把当前全部未读记入本地水位并立即清零。
     * 只写本地 store（跨重启保持），不伪造远端 clearUnread 请求；
     * 若日后注入 [MessageRemoteUnreadClearer] 则顺手尝试一次远端同步。
     */
    fun clearAllUnread() {
        val state = _uiState.value
        val watermark = localState.watermark
        val nextWatermark = watermark.copy(
            mentionIds = watermark.mentionIds + state.mentions.map { it.id },
            commentIds = watermark.commentIds + state.comments.map { it.id },
            likeIds = watermark.likeIds + state.likes.map { it.id },
            conversationIds = watermark.conversationIds + state.conversations.map { it.id },
            clearedCounts = serverUnreadCounts,
            lastReadAtEpochMillis = System.currentTimeMillis(),
        )
        updateLocalState(localState.copy(watermark = nextWatermark))
        remoteUnreadClearer?.let { clearer ->
            scope.launch {
                try {
                    clearer.clearUnread(MessageCategory.entries.toSet())
                } catch (_: Throwable) {
                    // 远端扩展口失败不影响本地已读水位（默认未注入，不发送任何请求）。
                }
            }
        }
    }

    /** 消息分类二级页「仅本类标记已读」：只清当前这一类别的未读水位。 */
    fun markCategoryRead(category: MessageCategory) {
        val state = _uiState.value
        val watermark = localState.watermark
        val now = System.currentTimeMillis()
        val nextWatermark = when (category) {
            MessageCategory.MENTIONS -> watermark.copy(
                mentionIds = watermark.mentionIds + state.mentions.map { it.id },
                clearedCounts = watermark.clearedCounts.copy(mentions = serverUnreadCounts.mentions),
                lastReadAtEpochMillis = now,
            )

            MessageCategory.COMMENTS -> watermark.copy(
                commentIds = watermark.commentIds + state.comments.map { it.id },
                clearedCounts = watermark.clearedCounts.copy(comments = serverUnreadCounts.comments),
                lastReadAtEpochMillis = now,
            )

            MessageCategory.LIKES -> watermark.copy(
                likeIds = watermark.likeIds + state.likes.map { it.id },
                clearedCounts = watermark.clearedCounts.copy(likes = serverUnreadCounts.likes),
                lastReadAtEpochMillis = now,
            )
        }
        updateLocalState(localState.copy(watermark = nextWatermark))
    }

    /** 私信长按「置顶 / 取消置顶」：本地持久化排序，不改服务端。 */
    fun togglePinnedConversation(conversationId: String) {
        if (conversationId.isBlank()) return
        val pinned = localState.pinnedConversationIds
        val next = if (conversationId in pinned) pinned - conversationId else pinned + conversationId
        updateLocalState(localState.copy(pinnedConversationIds = next))
    }

    private fun updateLocalState(next: MessageLocalState) {
        localState = next
        _uiState.update {
            it.copy(
                readWatermark = next.watermark,
                pinnedConversationIds = next.pinnedConversationIds
            )
        }
        try {
            localStore.save(next)
        } catch (_: Throwable) {
            // 本地持久化失败不阻塞 UI 的已读水位生效。
        }
        recomputeUnreadCounts()
    }

    /** 有效未读 = 服务端快照未读 − 已读水位基线（下限 0）；新快照多了未读就会重新点亮。 */
    private fun recomputeUnreadCounts() {
        val cleared = localState.watermark.clearedCounts
        val hiddenSubscriptionDmUnread = if (_blockSubscriptionMessages.value) {
            latestSnapshot?.conversations
                .orEmpty()
                .filter(subscriptionConversationPredicate)
                .sumOf { it.unreadCount.coerceAtLeast(0) }
        } else {
            0
        }
        val effective = MessageUnreadCounts(
            directMessages = (
                serverUnreadCounts.directMessages - cleared.directMessages - hiddenSubscriptionDmUnread
                ).coerceAtLeast(0),
            mentions = (serverUnreadCounts.mentions - cleared.mentions).coerceAtLeast(0),
            comments = (serverUnreadCounts.comments - cleared.comments).coerceAtLeast(0),
            likes = (serverUnreadCounts.likes - cleared.likes).coerceAtLeast(0),
        ).filteredByMessageReminderCategories(_badgeReminderCategories.value)
        _unreadCounts.value = effective
        _uiState.update {
            it.copy(
                unreadCounts = effective,
                badgeReminderCategories = _badgeReminderCategories.value,
            )
        }
    }
}

/** 数字红点默认全选（评论 / @我 / 点赞）。 */
val DEFAULT_MESSAGE_BADGE_CATEGORIES: Set<MessageCategory> = setOf(
    MessageCategory.COMMENTS,
    MessageCategory.MENTIONS,
    MessageCategory.LIKES,
)

private val DEFAULT_SUBSCRIPTION_ACCOUNT_NAMES = setOf(
    "微博订阅",
    "订阅消息",
    "微博消息订阅",
)

/**
 * 默认订阅私信识别：仅命中明确的订阅服务账号名或认证说明里的「订阅服务 / 消息订阅」。
 * 因现有 [DirectMessageConversation] 没有服务端 msglist 类型字段，若后续解析出显式订阅标记，
 * 建议经构造参数注入更精确的 predicate。
 */
fun defaultIsSubscriptionConversation(conversation: DirectMessageConversation): Boolean {
    val name = conversation.peer.screenName.trim()
    val reason = conversation.peer.verifiedReason
    return name in DEFAULT_SUBSCRIPTION_ACCOUNT_NAMES ||
        "订阅服务" in reason ||
        "消息订阅" in reason
}

fun filterConversationsForSubscription(
    conversations: List<DirectMessageConversation>,
    blockSubscription: Boolean,
    predicate: (DirectMessageConversation) -> Boolean = ::defaultIsSubscriptionConversation,
): List<DirectMessageConversation> =
    if (blockSubscription) conversations.filterNot(predicate) else conversations

/** 未勾选的提醒类型数字清零；私信数字不受三类提醒多选影响。 */
fun MessageUnreadCounts.filteredByMessageReminderCategories(
    enabledCategories: Set<MessageCategory>,
): MessageUnreadCounts = copy(
    mentions = if (MessageCategory.MENTIONS in enabledCategories) mentions else 0,
    comments = if (MessageCategory.COMMENTS in enabledCategories) comments else 0,
    likes = if (MessageCategory.LIKES in enabledCategories) likes else 0,
)

/** 回车键触发私信发送的判定（供 ChatThreadScreen 的键盘回调直接调用）。 */
fun shouldSendDirectMessageOnEnter(
    enterToSendEnabled: Boolean,
    input: String,
    isSending: Boolean,
): Boolean = enterToSendEnabled && !isSending && input.isNotBlank()
