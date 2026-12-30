package dev.rippo.app.ui.message

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoOnlineErrorState
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.designsystem.WeiboTimeFormatter
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.viewmodel.DEFAULT_MESSAGE_BADGE_CATEGORIES
import dev.rippo.app.ui.viewmodel.MessageReadWatermark
import dev.rippo.app.ui.viewmodel.MessageUnreadCounts
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 旧 4-Tab 枚举：W5C-3 已彻底移除 Tab 切换条，此枚举仅保留源码兼容（旧单测/旧调用）。
 * 新 UI 的入口是 [MessageCategory]（@我 / 评论 / 赞 二级页）与私信会话流。
 */
enum class MessageTab(val label: String) {
    DM("私信"),
    MENTIONS("@我"),
    COMMENTS("评论"),
    LIKES("赞")
}

/** 私信会话条目。 */
data class DirectMessageConversation(
    val id: String,
    val peer: RippoUser,
    val lastMessage: String,
    val timeText: String,
    val unreadCount: Int = 0,
    /** 服务端可能给出的置顶字段（W5C-3：解析不存在的字段时默认 false，本地长按置顶另记）。 */
    val isPinned: Boolean = false,
    /** 是否为微博群聊会话（msglist 解析出 gid / group 等标记时为 true）。 */
    val isGroup: Boolean = false
)

/** @我 条目 */
data class MentionMessageItem(
    val id: String,
    val sender: RippoUser,
    val excerpt: String,
    val timeText: String,
    val postId: String,
    val isUnread: Boolean = false,
    /** P1-4：通知指向的评论 id（无则空串，旧构造兼容）。 */
    val commentId: String = ""
)

/** 评论通知条目 */
data class CommentMessageItem(
    val id: String,
    val sender: RippoUser,
    val commentText: String,
    val targetExcerpt: String,
    val timeText: String,
    val postId: String,
    val isUnread: Boolean = false,
    /** P1-4：通知指向的评论 id（无则空串，旧构造兼容）。 */
    val commentId: String = ""
)

/** 赞通知条目 */
data class LikeMessageItem(
    val id: String,
    val sender: RippoUser,
    val targetExcerpt: String,
    val timeText: String,
    val postId: String,
    val isUnread: Boolean = false,
    /** P1-4：通知指向的评论 id（无则空串，旧构造兼容）。 */
    val commentId: String = ""
)

/**
 * 消息页不可变状态；[loadFailure] 非空时显示统一错误态，默认 null 保持旧调用兼容。
 *
 * W5C-3 新增（全部有默认值，旧构造仍可编译）：
 * - [searchQuery]：离线搜索关键字（只过滤已加载数据）；
 * - [unreadCounts]：扣除本地已读水位后的有效未读数（3 顶置行的徽标用）；
 * - [readWatermark]：本地已读水位（条目级 ID 快照，跨重启）；
 * - [pinnedConversationIds]：本地置顶的私信会话 ID。
 * - [selectedTab] 仅为旧单测源码兼容保留，新统一消息页不读取。
 */
data class MessageUiState(
    val selectedTab: MessageTab = MessageTab.DM,
    val conversations: List<DirectMessageConversation> = emptyList(),
    val mentions: List<MentionMessageItem> = emptyList(),
    val comments: List<CommentMessageItem> = emptyList(),
    val likes: List<LikeMessageItem> = emptyList(),
    val loadFailure: OnlineFailureKind? = null,
    val searchQuery: String = "",
    val unreadCounts: MessageUnreadCounts = MessageUnreadCounts(),
    val readWatermark: MessageReadWatermark = MessageReadWatermark(),
    val pinnedConversationIds: Set<String> = emptySet(),
    /** §W5E-3 数字红点提醒类型（评论 / @我 / 点赞）；未包含的类别徽标强制归零。 */
    val badgeReminderCategories: Set<MessageCategory> = DEFAULT_MESSAGE_BADGE_CATEGORIES,
) {
    val isSearching: Boolean get() = searchQuery.isNotBlank()

    /** 私信会话是否置顶：服务端字段或本地长按置顶。 */
    fun isConversationPinned(conversation: DirectMessageConversation): Boolean =
        conversation.isPinned || conversation.id in pinnedConversationIds

    /** 私信有效未读数：本地已读水位压掉的会话显示 0。 */
    fun conversationUnreadCount(conversation: DirectMessageConversation): Int =
        if (conversation.id in readWatermark.conversationIds) 0 else conversation.unreadCount

    fun isMentionUnread(item: MentionMessageItem): Boolean =
        item.isUnread && item.id !in readWatermark.mentionIds

    fun isCommentUnread(item: CommentMessageItem): Boolean =
        item.isUnread && item.id !in readWatermark.commentIds

    fun isLikeUnread(item: LikeMessageItem): Boolean =
        item.isUnread && item.id !in readWatermark.likeIds

    /** 搜索过滤后的私信：按昵称与内容摘要匹配；置顶会话排在最前。 */
    val visibleConversations: List<DirectMessageConversation>
        get() = filterConversationsByQuery(conversations, searchQuery)
            .sortedByDescending { isConversationPinned(it) }

    val visibleMentions: List<MentionMessageItem>
        get() = filterMentionsByQuery(mentions, searchQuery)

    val visibleComments: List<CommentMessageItem>
        get() = filterCommentsByQuery(comments, searchQuery)

    val visibleLikes: List<LikeMessageItem>
        get() = filterLikesByQuery(likes, searchQuery)

    /** 搜索结果是否一条都没有（用于空态）。 */
    val hasSearchResults: Boolean
        get() = visibleConversations.isNotEmpty() || visibleMentions.isNotEmpty() ||
            visibleComments.isNotEmpty() || visibleLikes.isNotEmpty()

    /** 3 顶置行徽标：遵循 [badgeReminderCategories]，启用时优先用 ViewModel 扣完水位的计数，纯 UI 调用只给 isUnread 条目时也有兜底。 */
    val mentionBadgeCount: Int
        get() = if (MessageCategory.MENTIONS in badgeReminderCategories) {
            maxOf(unreadCounts.mentions, mentions.count { isMentionUnread(it) })
        } else 0
    val commentBadgeCount: Int
        get() = if (MessageCategory.COMMENTS in badgeReminderCategories) {
            maxOf(unreadCounts.comments, comments.count { isCommentUnread(it) })
        } else 0
    val likeBadgeCount: Int
        get() = if (MessageCategory.LIKES in badgeReminderCategories) {
            maxOf(unreadCounts.likes, likes.count { isLikeUnread(it) })
        } else 0
}

/** 消息页交互回调；新回调都有默认值，旧调用（RippoNavGraph）不改也能编译。 */
data class MessageCallbacks(
    /** 旧 4-Tab 回调：仅源码兼容，W5C-3 新 UI 不再调用。 */
    val onSelectTab: (MessageTab) -> Unit = {},
    val onConversationClick: (DirectMessageConversation) -> Unit = {},
    val onMentionClick: (MentionMessageItem) -> Unit = {},
    val onCommentClick: (CommentMessageItem) -> Unit = {},
    val onLikeClick: (LikeMessageItem) -> Unit = {},
    val onRetryLoad: () -> Unit = {},
    val onLoginClick: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    /** 搜索框输入（由 MessageViewModel.setSearchQuery 接收，本地过滤）。 */
    val onSearchQueryChange: (String) -> Unit = {},
    /** 扫帚「清理未读」确认后：由 MessageViewModel.clearAllUnread 写入本地已读水位。 */
    val onClearUnread: () -> Unit = {},
    /** 3 个固定顶置行点击：lead 在 RippoNavGraph 里 push RippoRoute.MessageCategory(category)。 */
    val onCategoryClick: (MessageCategory) -> Unit = {},
    /** 私信长按「置顶 / 取消置顶」：由 MessageViewModel.togglePinnedConversation 接收。 */
    val onTogglePinConversation: (DirectMessageConversation) -> Unit = {},
    /** 分类二级页「仅本类标记已读」：由 MessageViewModel.markCategoryRead 接收。 */
    val onMarkCategoryRead: (MessageCategory) -> Unit = {},
)

// ---- 离线搜索纯函数（MessageViewModel 只改 searchQuery，这里按昵称/摘要过滤已加载数据） ----

private fun queryMatches(query: String, vararg fields: String): Boolean {
    val needle = query.trim()
    if (needle.isEmpty()) return true
    return fields.any { it.contains(needle, ignoreCase = true) }
}

internal fun filterConversationsByQuery(
    items: List<DirectMessageConversation>,
    query: String
): List<DirectMessageConversation> =
    if (query.isBlank()) items
    else items.filter { queryMatches(query, it.peer.screenName, it.lastMessage) }

internal fun filterMentionsByQuery(
    items: List<MentionMessageItem>,
    query: String
): List<MentionMessageItem> =
    if (query.isBlank()) items
    else items.filter { queryMatches(query, it.sender.screenName, it.excerpt) }

internal fun filterCommentsByQuery(
    items: List<CommentMessageItem>,
    query: String
): List<CommentMessageItem> =
    if (query.isBlank()) items
    else items.filter { queryMatches(query, it.sender.screenName, it.commentText, it.targetExcerpt) }

internal fun filterLikesByQuery(
    items: List<LikeMessageItem>,
    query: String
): List<LikeMessageItem> =
    if (query.isBlank()) items
    else items.filter { queryMatches(query, it.sender.screenName, it.targetExcerpt) }

/**
 * W5C-3 Share 风格统一消息页：
 * RippoTopBar（≡ 抽屉 / 「消息」+ 内联扫帚 / 🔍 搜索）+ 单一 PullToRefreshBox + LazyColumn
 * （内嵌胶囊搜索栏 → 3 个 64.dp 固定顶置交互行 → 72.dp 私信会话流）。
 *
 * 旧的 4-Tab 切换条已彻底移除；`selectedTab` 只是 old-call 兼容字段。
 * `scrollToTopTrigger`（W5A-4）与下拉刷新保持原样。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageScreen(
    state: MessageUiState,
    callbacks: MessageCallbacks = MessageCallbacks(),
    modifier: Modifier = Modifier,
    isRefreshing: Boolean = false,
    scrollToTopTrigger: Int = 0,
    showAbsoluteTime: Boolean = false,
    showSourceTail: Boolean = true,
    onOpenDrawer: () -> Unit = {},
    onSearchClick: () -> Unit = {},
    /** §W5E-3 数字红点提醒类型覆盖；null 时使用 [MessageUiState.badgeReminderCategories]。 */
    badgeReminderCategories: Set<MessageCategory>? = null,
    applyStatusBarInsets: Boolean = false,
) {
    val effectiveState = if (badgeReminderCategories != null) {
        state.copy(badgeReminderCategories = badgeReminderCategories)
    } else {
        state
    }
    val tokens = LocalRippoThemeTokens.current
    val listState = rememberLazyListState()
    var showClearUnreadConfirm by remember { mutableStateOf(false) }

    var lastHandledScrollToTopTrigger by rememberSaveable { mutableIntStateOf(scrollToTopTrigger) }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > lastHandledScrollToTopTrigger) {
            lastHandledScrollToTopTrigger = scrollToTopTrigger
            if (state.loadFailure == null) {
                listState.animateScrollToItem(0)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        RippoTopBar(
            titleContent = {
                Text(
                    text = "消息",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = LocalContentColor.current,
                    maxLines = 1,
                    modifier = Modifier.testTag("message_topbar_title")
                )
            },
            navigationIcon = {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("message_topbar_drawer"),
                ) {
                    Icon(
                        imageVector = RippoIcons.Menu,
                        contentDescription = "打开侧边栏",
                        modifier = Modifier.size(22.dp)
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = { showClearUnreadConfirm = true },
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("message_topbar_clear_unread"),
                ) {
                    Icon(
                        imageVector = RippoIcons.Broom,
                        contentDescription = "清理未读",
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(
                    onClick = onSearchClick,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("message_topbar_search"),
                ) {
                    Icon(
                        imageVector = RippoIcons.Search,
                        contentDescription = "搜索",
                        modifier = Modifier.size(22.dp)
                    )
                }
            },
            applyStatusBarInsets = applyStatusBarInsets,
        )

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = callbacks.onRefresh,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("message_pull_to_refresh"),
        ) {
            val failure = state.loadFailure
            if (failure != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    RippoOnlineErrorState(
                        failureKind = failure,
                        modifier = Modifier.testTag("message_error_state"),
                        onRetryClick = callbacks.onRetryLoad,
                        onLoginClick = callbacks.onLoginClick
                    )
                }
            } else {
                MessageUnifiedList(
                    state = effectiveState,
                    callbacks = callbacks,
                    listState = listState,
                    showAbsoluteTime = showAbsoluteTime,
                )
            }
        }
    }

    if (showClearUnreadConfirm) {
        AlertDialog(
            onDismissRequest = { showClearUnreadConfirm = false },
            title = { Text("清理未读") },
            text = { Text("将本地未读红点与计数清零（只在本地记录已读水位，不请求服务器）。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearUnreadConfirm = false
                        callbacks.onClearUnread()
                    },
                    modifier = Modifier.testTag("message_clear_unread_confirm")
                ) { Text("清理") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearUnreadConfirm = false },
                    modifier = Modifier.testTag("message_clear_unread_cancel")
                ) { Text("取消") }
            },
            modifier = Modifier.testTag("message_clear_unread_dialog")
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageUnifiedList(
    state: MessageUiState,
    callbacks: MessageCallbacks,
    listState: androidx.compose.foundation.lazy.LazyListState,
    showAbsoluteTime: Boolean,
) {
    val isSearching = state.isSearching
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("message_list"),
        contentPadding = PaddingValues(bottom = 8.dp)
    ) {
        item(key = "message_search_bar") {
            MessageSearchBar(
                query = state.searchQuery,
                onQueryChange = callbacks.onSearchQueryChange
            )
        }

        // 3 个固定顶置交互行（64.dp）：不随搜索隐藏，始终固定在列表顶部。
        item(key = "message_category_mentions") {
            MessageCategoryEntry(
                category = MessageCategory.MENTIONS,
                unreadCount = state.mentionBadgeCount,
                onClick = { callbacks.onCategoryClick(MessageCategory.MENTIONS) }
            )
        }
        item(key = "message_category_comments") {
            MessageCategoryEntry(
                category = MessageCategory.COMMENTS,
                unreadCount = state.commentBadgeCount,
                onClick = { callbacks.onCategoryClick(MessageCategory.COMMENTS) }
            )
        }
        item(key = "message_category_likes") {
            MessageCategoryEntry(
                category = MessageCategory.LIKES,
                unreadCount = state.likeBadgeCount,
                onClick = { callbacks.onCategoryClick(MessageCategory.LIKES) }
            )
        }

        if (isSearching) {
            val conversations = state.visibleConversations
            val mentions = state.visibleMentions
            val comments = state.visibleComments
            val likes = state.visibleLikes
            if (!state.hasSearchResults) {
                item(key = "message_search_empty") {
                    MessageEmptyState(
                        title = "未找到相关消息",
                        message = "换个关键字试试，只搜索已加载的私信与通知。",
                        tag = "message_search_empty"
                    )
                }
            }
            if (conversations.isNotEmpty()) {
                item(key = "message_search_dm_header") {
                    MessageSectionHeader(text = "私信", tag = "message_search_dm_header")
                }
                items(conversations, key = { "search_dm_${it.id}" }) { conversation ->
                    MessageConversationRow(
                        item = conversation,
                        unreadCount = state.conversationUnreadCount(conversation),
                        pinned = state.isConversationPinned(conversation),
                        showAbsoluteTime = showAbsoluteTime,
                        onClick = { callbacks.onConversationClick(conversation) },
                        onLongClick = { callbacks.onTogglePinConversation(conversation) }
                    )
                }
            }
            if (mentions.isNotEmpty() || comments.isNotEmpty() || likes.isNotEmpty()) {
                item(key = "message_search_notice_header") {
                    MessageSectionHeader(text = "通知", tag = "message_search_notice_header")
                }
                items(mentions, key = { "search_mention_${it.id}" }) { item ->
                    MessageMentionRow(
                        item = item,
                        unread = state.isMentionUnread(item),
                        showAbsoluteTime = showAbsoluteTime,
                        onClick = { callbacks.onMentionClick(item) }
                    )
                }
                items(comments, key = { "search_comment_${it.id}" }) { item ->
                    MessageCommentRow(
                        item = item,
                        unread = state.isCommentUnread(item),
                        showAbsoluteTime = showAbsoluteTime,
                        onClick = { callbacks.onCommentClick(item) }
                    )
                }
                items(likes, key = { "search_like_${it.id}" }) { item ->
                    MessageLikeRow(
                        item = item,
                        unread = state.isLikeUnread(item),
                        showAbsoluteTime = showAbsoluteTime,
                        onClick = { callbacks.onLikeClick(item) }
                    )
                }
            }
        } else {
            item(key = "message_dm_header") {
                MessageSectionHeader(text = "私信", tag = "message_dm_header")
            }
            val conversations = state.visibleConversations
            if (conversations.isEmpty()) {
                item(key = "empty_DM") {
                    MessageEmptyState(
                        title = "暂无私信",
                        message = "还没有私信，去关注的人主页打个招呼吧。",
                        tag = "message_empty_DM"
                    )
                }
            } else {
                items(conversations, key = { "dm_${it.id}" }) { conversation ->
                    MessageConversationRow(
                        item = conversation,
                        unreadCount = state.conversationUnreadCount(conversation),
                        pinned = state.isConversationPinned(conversation),
                        showAbsoluteTime = showAbsoluteTime,
                        onClick = { callbacks.onConversationClick(conversation) },
                        onLongClick = { callbacks.onTogglePinConversation(conversation) }
                    )
                }
            }
        }
    }
}

/** 内嵌胶囊搜索栏：38.dp 高、全圆胶囊、repostBlockBg（inset）底色，与发现页 1:1 统一。 */
@Composable
private fun MessageSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .height(38.dp)
            .clip(CircleShape)
            .background(tokens.repostBlockBg)
            .padding(horizontal = 12.dp)
            .testTag("message_search_bar"),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = RippoIcons.Search,
                contentDescription = null,
                tint = tokens.textTertiary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = tokens.textPrimary),
                cursorBrush = SolidColor(tokens.accent),
                modifier = Modifier
                    .weight(1f)
                    .testTag("message_search_field"),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = "搜索消息或私信",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        innerTextField()
                    }
                }
            )
            if (query.isNotEmpty()) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable { onQueryChange("") }
                        .testTag("message_search_clear"),
                ) {
                    Icon(
                        imageVector = RippoIcons.Close,
                        contentDescription = "清空",
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageSectionHeader(text: String, tag: String) {
    val tokens = LocalRippoThemeTokens.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = tokens.textTertiary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp)
            .testTag(tag)
    )
}

/** 3 个固定顶置交互行之一：64.dp 行高 / 40.dp 柔底圆形容器 + 20.dp 矢量图标 / bodyLarge 标题 / 右徽标或箭头。 */
@Composable
private fun MessageCategoryEntry(
    category: MessageCategory,
    unreadCount: Int,
    onClick: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val (containerColor, iconTint, iconVector) = when (category) {
        MessageCategory.MENTIONS -> Triple(
            tokens.accentSoft,
            tokens.accent,
            RippoIcons.AtSign,
        )
        MessageCategory.COMMENTS -> Triple(
            if (tokens.isDark) Color(0xFF1A3330) else Color(0xFFE7F6F3),
            if (tokens.isDark) Color(0xFF56C7B3) else Color(0xFF148C78),
            RippoIcons.Comment,
        )
        MessageCategory.LIKES -> Triple(
            if (tokens.isDark) Color(0xFF3A1D1F) else Color(0xFFFDECEC),
            tokens.likeActiveIcon,
            RippoIcons.LikeFilled,
        )
    }
    Column(modifier = Modifier.fillMaxWidth().background(tokens.cardSurface)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clickable(onClick = onClick)
                .testTag("message_category_${category.name.lowercase()}")
                .padding(horizontal = 14.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(containerColor)
            ) {
                Icon(
                    imageVector = iconVector,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = category.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (unreadCount > 0) {
                Spacer(modifier = Modifier.width(8.dp))
                UnreadCountBadge(
                    count = unreadCount,
                    tag = "message_category_${category.name.lowercase()}_badge"
                )
            } else {
                Icon(
                    imageVector = RippoIcons.ChevronRight,
                    contentDescription = null,
                    tint = tokens.textTertiary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = tokens.hairline)
    }
}

/** 私信会话行：72.dp 行高，44.dp RippoAvatar + V 标 + 会话名 + 可选红色「置顶」+ 单行摘要 + 短日期 + 未读徽标。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageConversationRow(
    item: DirectMessageConversation,
    unreadCount: Int,
    pinned: Boolean,
    showAbsoluteTime: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val displayTime = messageDisplayTime(item.timeText, showAbsoluteTime)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .background(tokens.cardSurface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("message_dm_${item.id}")
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        RippoAvatar(
            screenName = item.peer.screenName,
            modifier = Modifier.testTag("message_avatar_dm_${item.id}"),
            avatarUrl = item.peer.avatarUrl.trim(),
            size = 44.dp,
            verified = item.peer.verified,
            verifiedType = item.peer.verifiedType,
            verifiedTypeExt = item.peer.verifiedTypeExt
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.peer.screenName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("message_title_dm_${item.id}")
                )
                if (item.isGroup) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "群聊",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.accent,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(tokens.accentSoft)
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                            .testTag("message_group_badge_dm_${item.id}")
                    )
                }
                if (pinned) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "置顶",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.likeActiveText,
                        maxLines = 1,
                        modifier = Modifier.testTag("message_pinned_dm_${item.id}")
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = displayTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.testTag("message_time_dm_${item.id}")
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.lastMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (unreadCount > 0) {
                    Spacer(modifier = Modifier.width(8.dp))
                    UnreadCountBadge(
                        count = unreadCount,
                        tag = "message_unread_badge_dm_${item.id}"
                    )
                }
            }
        }
    }
}

/** 私信时间：当天 HH:mm，否则 MM/dd（纯解析失败时原样返回）；showAbsoluteTime 时回退完整格式。 */
internal fun messageDisplayTime(raw: String, showAbsoluteTime: Boolean): String {
    if (showAbsoluteTime) return WeiboTimeFormatter.format(raw, showAbsoluteTime = true)
    val text = raw.trim()
    if (text.isEmpty()) return ""
    val parsed = WeiboTimeFormatter.parseToInstant(text, ZoneId.systemDefault()) ?: return text
    val dateTime = parsed.atZone(ZoneId.systemDefault())
    val now = Instant.now().atZone(ZoneId.systemDefault())
    return if (dateTime.toLocalDate() == now.toLocalDate()) {
        dateTime.format(DateTimeFormatter.ofPattern("HH:mm"))
    } else {
        dateTime.format(DateTimeFormatter.ofPattern("MM/dd"))
    }
}

@Composable
internal fun MessageMentionRow(
    item: MentionMessageItem,
    unread: Boolean,
    showAbsoluteTime: Boolean,
    onClick: () -> Unit,
) {
    MessageNotificationRow(
        user = item.sender,
        title = "${item.sender.screenName} @了我",
        subtitle = item.excerpt,
        timeText = item.timeText,
        unread = unread,
        itemKey = "mention_${item.id}",
        tag = "message_mention_${item.id}",
        showAbsoluteTime = showAbsoluteTime,
        onClick = onClick
    )
}

@Composable
internal fun MessageCommentRow(
    item: CommentMessageItem,
    unread: Boolean,
    showAbsoluteTime: Boolean,
    onClick: () -> Unit,
) {
    MessageNotificationRow(
        user = item.sender,
        title = "${item.sender.screenName}: ${item.commentText}",
        subtitle = "原内容: ${item.targetExcerpt}",
        timeText = item.timeText,
        unread = unread,
        itemKey = "comment_${item.id}",
        tag = "message_comment_${item.id}",
        showAbsoluteTime = showAbsoluteTime,
        onClick = onClick
    )
}

@Composable
internal fun MessageLikeRow(
    item: LikeMessageItem,
    unread: Boolean,
    showAbsoluteTime: Boolean,
    onClick: () -> Unit,
) {
    MessageNotificationRow(
        user = item.sender,
        title = "${item.sender.screenName} 赞了你的微博",
        subtitle = item.targetExcerpt,
        timeText = item.timeText,
        unread = unread,
        itemKey = "like_${item.id}",
        tag = "message_like_${item.id}",
        showAbsoluteTime = showAbsoluteTime,
        onClick = onClick
    )
}

/** 复用现有通知条目组件（@我 / 评论 / 赞）：头像 + 标题 + 摘要 + 时间 + 未读蓝点。 */
@Composable
internal fun MessageNotificationRow(
    user: RippoUser,
    title: String,
    subtitle: String,
    timeText: String,
    unread: Boolean,
    itemKey: String,
    tag: String,
    onClick: () -> Unit,
    showAbsoluteTime: Boolean = false,
) {
    val tokens = LocalRippoThemeTokens.current
    // 统一走 WeiboTimeFormatter：绝对/ISO 时间转相对或短日期；已是「12:30」等相对文案原样返回。
    val displayTime = WeiboTimeFormatter.format(timeText, showAbsoluteTime = showAbsoluteTime)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Box {
            RippoAvatar(
                screenName = user.screenName,
                modifier = Modifier.testTag("message_avatar_$itemKey"),
                avatarUrl = user.avatarUrl,
                size = 40.dp,
                verified = user.verified,
                verifiedType = user.verifiedType,
                verifiedTypeExt = user.verifiedTypeExt
            )
            if (unread) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(tokens.accent)
                        .border(1.5.dp, tokens.cardSurface, CircleShape)
                        .testTag("message_unread_dot_$itemKey")
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("message_title_$itemKey")
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = displayTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                    modifier = Modifier.testTag("message_time_$itemKey")
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
internal fun UnreadCountBadge(
    count: Int,
    tag: String
) {
    val tokens = LocalRippoThemeTokens.current
    val label = if (count > 99) "99+" else count.toString()
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(18.dp)
            .widthIn(min = 18.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(tokens.likeActiveIcon)
            .testTag(tag)
            .padding(horizontal = 5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
internal fun MessageEmptyState(
    title: String,
    message: String,
    tag: String
) {
    RippoEmptyErrorState(
        kind = RippoEmptyErrorStateKind.EMPTY,
        title = title,
        message = message,
        modifier = Modifier
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(tag)
    )
}
