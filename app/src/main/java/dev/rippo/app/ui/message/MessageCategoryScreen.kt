package dev.rippo.app.ui.message

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoOnlineErrorState
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens

/**
 * W5C-3 消息分类：统一消息页 3 个固定顶置行分别进入的二级页。
 * [name] 即 `RippoRoute.MessageCategory(category)` 承载的枚举值。
 */
enum class MessageCategory(val title: String) {
    MENTIONS("@我的微博和评论"),
    COMMENTS("收到的评论"),
    LIKES("收到的赞"),
}

internal val MessageCategory.emptyTitle: String
    get() = when (this) {
        MessageCategory.MENTIONS -> "暂无 @我"
        MessageCategory.COMMENTS -> "暂无评论通知"
        MessageCategory.LIKES -> "暂无赞通知"
    }

internal val MessageCategory.emptyMessage: String
    get() = when (this) {
        MessageCategory.MENTIONS -> "还没有人 @ 你，去首页逛逛吧。"
        MessageCategory.COMMENTS -> "还没有新的评论，去发布一条微博吧。"
        MessageCategory.LIKES -> "还没有新的赞，多发微博攒攒人气吧。"
    }

internal val MessageCategory.lowerName: String
    get() = name.lowercase()

/**
 * 消息分类二级页（@我 / 评论 / 赞）：
 * 独立 LazyColumn 列表，复用统一消息页的通知条目组件（MessageMentionRow 等）与
 * onPostClick 语义（onMentionClick/onCommentClick/onLikeClick），套 PullToRefreshBox，
 * 顶栏提供「仅本类标记已读」（本地已读水位，只影响本类）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageCategoryScreen(
    category: MessageCategory,
    state: MessageUiState,
    callbacks: MessageCallbacks = MessageCallbacks(),
    modifier: Modifier = Modifier,
    isRefreshing: Boolean = false,
    scrollToTopTrigger: Int = 0,
    showAbsoluteTime: Boolean = false,
    onBack: () -> Unit = {},
) {
    val tokens = LocalRippoThemeTokens.current
    val listState = rememberLazyListState()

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
            title = category.title,
            applyStatusBarInsets = true,
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("message_category_back"),
                ) {
                    Icon(
                        imageVector = RippoIcons.ArrowBack,
                        contentDescription = "返回",
                    )
                }
            },
            actions = {
                TextButton(
                    onClick = { callbacks.onMarkCategoryRead(category) },
                    modifier = Modifier.testTag("message_category_mark_read")
                ) {
                    Text(
                        text = "仅本类标记已读",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            },
        )

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = callbacks.onRefresh,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("message_category_pull_to_refresh"),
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
                        modifier = Modifier.testTag("message_category_error_state"),
                        onRetryClick = callbacks.onRetryLoad,
                        onLoginClick = callbacks.onLoginClick
                    )
                }
            } else {
                MessageCategoryList(
                    category = category,
                    state = state,
                    callbacks = callbacks,
                    showAbsoluteTime = showAbsoluteTime,
                    listState = listState,
                )
            }
        }
    }
}

@Composable
private fun MessageCategoryList(
    category: MessageCategory,
    state: MessageUiState,
    callbacks: MessageCallbacks,
    showAbsoluteTime: Boolean,
    listState: androidx.compose.foundation.lazy.LazyListState,
) {
    val mentions = if (category == MessageCategory.MENTIONS) state.mentions else emptyList()
    val comments = if (category == MessageCategory.COMMENTS) state.comments else emptyList()
    val likes = if (category == MessageCategory.LIKES) state.likes else emptyList()
    val isEmpty = mentions.isEmpty() && comments.isEmpty() && likes.isEmpty()

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("message_category_list_${category.name}"),
        contentPadding = PaddingValues(bottom = 8.dp)
    ) {
        if (isEmpty) {
            item(key = "message_category_empty") {
                RippoEmptyErrorState(
                    kind = RippoEmptyErrorStateKind.EMPTY,
                    title = category.emptyTitle,
                    message = category.emptyMessage,
                    modifier = Modifier
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("message_category_empty_${category.name}")
                )
            }
        }
        items(mentions, key = { "mention_${it.id}" }) { item ->
            MessageMentionRow(
                item = item,
                unread = state.isMentionUnread(item),
                showAbsoluteTime = showAbsoluteTime,
                onClick = { callbacks.onMentionClick(item) }
            )
        }
        items(comments, key = { "comment_${it.id}" }) { item ->
            MessageCommentRow(
                item = item,
                unread = state.isCommentUnread(item),
                showAbsoluteTime = showAbsoluteTime,
                onClick = { callbacks.onCommentClick(item) }
            )
        }
        items(likes, key = { "like_${it.id}" }) { item ->
            MessageLikeRow(
                item = item,
                unread = state.isLikeUnread(item),
                showAbsoluteTime = showAbsoluteTime,
                onClick = { callbacks.onLikeClick(item) }
            )
        }
    }
}
