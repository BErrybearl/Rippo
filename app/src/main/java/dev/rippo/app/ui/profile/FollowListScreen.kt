package dev.rippo.app.ui.profile

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoOnlineErrorState
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.api.FollowUserMeta
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.viewmodel.FollowListViewModel
import dev.rippo.app.ui.viewmodel.FollowListUiState
import dev.rippo.app.ui.viewmodel.WeiboFollowListDataSource

/** 关注/粉丝列表页回调集合。 */
data class FollowListCallbacks(
    val onBack: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onLoadMore: () -> Unit = {},
    val onRetryLoadMore: () -> Unit = {},
    val onOpenUser: (RippoUser) -> Unit = {},
    val onSetFollow: (uid: String, follow: Boolean) -> Unit = { _, _ -> },
    val onClearActionMessage: () -> Unit = {},
    val onLoginClick: (() -> Unit)? = null,
)

/**
 * 关注/粉丝列表路由入口：由 `RippoNavGraph` 传入 [WeiboActionApi]（未登录/无容器时为 null）。
 */
@Composable
fun FollowListRoute(
    uid: String,
    screenName: String = "",
    isFollowers: Boolean = false,
    actionApi: WeiboActionApi?,
    onBack: () -> Unit,
    onOpenUser: (RippoUser) -> Unit,
    onLoginClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    expectedTotalCount: Int? = null,
    externalViewModel: FollowListViewModel? = null,
    externalListState: LazyListState? = null,
) {
    val scope = rememberCoroutineScope()
    val viewModel = remember(externalViewModel, uid, isFollowers, actionApi, scope, expectedTotalCount) {
        externalViewModel ?: FollowListViewModel(
            uid = uid,
            isFollowers = isFollowers,
            dataSource = actionApi?.let(::WeiboFollowListDataSource),
            coroutineScope = scope,
            expectedTotalCount = expectedTotalCount,
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    FollowListScreen(
        state = state,
        isFollowers = isFollowers,
        screenName = screenName,
        callbacks = FollowListCallbacks(
            onBack = onBack,
            onRefresh = viewModel::refresh,
            onLoadMore = viewModel::loadMore,
            onRetryLoadMore = viewModel::retryLoadMore,
            onOpenUser = onOpenUser,
            onSetFollow = viewModel::setFollow,
            onClearActionMessage = viewModel::clearActionMessage,
            onLoginClick = onLoginClick,
        ),
        modifier = modifier,
        externalListState = externalListState,
    )
}

/**
 * 关注/粉丝列表纯界面：复用 Wave 1 `RippoTopBar`/`RippoAvatar`/`RippoEmptyErrorState`/
 * `RippoOnlineErrorState` 与 `PullToRefreshBox`，全程使用主题 token（零 M3 紫色，兼容 AMOLED）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowListScreen(
    state: FollowListUiState,
    isFollowers: Boolean,
    screenName: String = "",
    callbacks: FollowListCallbacks = FollowListCallbacks(),
    modifier: Modifier = Modifier,
    externalListState: LazyListState? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val context = LocalContext.current
    val title = if (isFollowers) "粉丝" else "关注"
    var pendingUnfollowUser by remember { mutableStateOf<RippoUser?>(null) }
    LaunchedEffect(state.actionMessageId) {
        val message = state.actionMessage
        if (!message.isNullOrBlank()) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            callbacks.onClearActionMessage()
        }
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.canvas,
        topBar = {
            RippoTopBar(
                title = title,
                applyStatusBarInsets = true,
                modifier = Modifier.testTag("follow_list_top_bar"),
                navigationIcon = {
                    IconButton(
                        onClick = callbacks.onBack,
                        modifier = Modifier.testTag("follow_list_back"),
                    ) {
                        Icon(
                            imageVector = RippoIcons.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
        ) {
            if (state.users.isNotEmpty() && state.errorMessage != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tokens.accentSoft)
                        .testTag("follow_list_refresh_error")
                        .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = callbacks.onRefresh,
                        modifier = Modifier.testTag("follow_list_refresh_error_retry"),
                    ) {
                        Text(text = "重试", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = callbacks.onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("follow_list_pull_to_refresh"),
            ) {
                when {
                    state.users.isEmpty() &&
                        state.errorMessage == null &&
                        state.errorKind == null &&
                        (state.isLoading || !state.hasLoaded) -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("follow_list_loading"),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = tokens.accent)
                        }
                    }

                    state.users.isEmpty() && (state.errorKind != null || state.errorMessage != null) -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val failureKind = state.errorKind
                            if (failureKind != null && failureKind != OnlineFailureKind.UNKNOWN) {
                                RippoOnlineErrorState(
                                    failureKind = failureKind,
                                    onRetryClick = callbacks.onRefresh,
                                    onLoginClick = callbacks.onLoginClick,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("follow_list_error"),
                                )
                            } else {
                                RippoEmptyErrorState(
                                    kind = RippoEmptyErrorStateKind.ERROR,
                                    title = if (isFollowers) "粉丝列表加载失败" else "关注列表加载失败",
                                    message = state.errorMessage ?: "网络或服务暂时不可用，请稍后重试。",
                                    onRetryClick = callbacks.onRefresh,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("follow_list_error"),
                                )
                            }
                        }
                    }

                    state.users.isEmpty() -> {
                        val subject = screenName.trim().takeIf { it.isNotEmpty() }
                        val emptyMessage = when {
                            isFollowers && subject != null -> "$subject 暂时还没有粉丝。"
                            isFollowers -> "暂时还没有粉丝。"
                            subject != null -> "$subject 暂时还没有关注任何人。"
                            else -> "暂时还没有关注任何人。"
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            RippoEmptyErrorState(
                                kind = RippoEmptyErrorStateKind.EMPTY,
                                title = if (isFollowers) "暂无粉丝" else "暂无关注",
                                message = emptyMessage,
                                onRetryClick = callbacks.onRefresh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("follow_list_empty"),
                            )
                        }
                    }

                    else -> {
                        val defaultListState = rememberLazyListState()
                        val listState = externalListState ?: defaultListState
                        val shouldLoadMore by remember(
                            state.users.size,
                            state.hasMore,
                            state.isLoading,
                            state.isRefreshing,
                            state.isLoadingMore,
                            state.loadMoreErrorMessage,
                        ) {
                            derivedStateOf {
                                if (!state.hasMore ||
                                    state.isLoading ||
                                    state.isRefreshing ||
                                    state.isLoadingMore ||
                                    state.loadMoreErrorMessage != null
                                ) {
                                    return@derivedStateOf false
                                }
                                val layoutInfo = listState.layoutInfo
                                val totalItems = layoutInfo.totalItemsCount
                                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                                totalItems > 0 && lastVisible >= totalItems - 3
                            }
                        }
                        LaunchedEffect(shouldLoadMore, state.users.size) {
                            if (shouldLoadMore) {
                                callbacks.onLoadMore()
                            }
                        }

                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("follow_list"),
                            contentPadding = PaddingValues(bottom = 16.dp),
                        ) {
                            item(key = "follow_list_count_header") {
                                val countHeaderText = when {
                                    state.totalCount != null && state.totalCount > 0 ->
                                        "已加载 ${state.users.size} / ${state.totalCount}"
                                    else ->
                                        "已加载 ${state.users.size} 人"
                                }
                                Text(
                                    text = countHeaderText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tokens.textSecondary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(tokens.canvas)
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                        .testTag("follow_list_count_header"),
                                )
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = tokens.hairline,
                                )
                            }

                            itemsIndexed(
                                items = state.users,
                                key = { index, user ->
                                    user.id.ifBlank { "name_${user.screenName}_$index" }
                                },
                            ) { index, user ->
                                val key = user.id.ifBlank { "name_${user.screenName}_$index" }
                                val meta = state.userMeta[user.id]
                                    ?: state.userMeta["name:${user.screenName.lowercase()}"]
                                FollowUserRow(
                                    user = user,
                                    meta = meta,
                                    isFollowersList = isFollowers,
                                    isUpdatingFollow = user.id in state.updatingFollowUids,
                                    tagKey = key,
                                    onClick = { callbacks.onOpenUser(user) },
                                    onFollowClick = {
                                        val isFollowing = meta?.following == true
                                        if (isFollowing) {
                                            pendingUnfollowUser = user
                                        } else {
                                            callbacks.onSetFollow(user.id, true)
                                        }
                                    },
                                )
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = tokens.hairline,
                                )
                            }

                            item(key = "follow_list_footer") {
                                FollowListFooter(
                                    loadedCount = state.users.size,
                                    totalCount = state.totalCount,
                                    isLoadingMore = state.isLoadingMore,
                                    hasMore = state.hasMore,
                                    loadMoreErrorMessage = state.loadMoreErrorMessage,
                                    onLoadMore = callbacks.onLoadMore,
                                    onRetryLoadMore = callbacks.onRetryLoadMore,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingUnfollowUser?.let { target ->
        val displayName = target.screenName.ifBlank { "微博用户" }
        AlertDialog(
            onDismissRequest = { pendingUnfollowUser = null },
            containerColor = tokens.cardSurface,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = { Text("取消关注") },
            text = { Text("确定不再关注 $displayName 吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingUnfollowUser = null
                        callbacks.onSetFollow(target.id, false)
                    },
                    modifier = Modifier.testTag("follow_unfollow_confirm"),
                ) {
                    Text("取消关注", color = tokens.likeActiveText)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingUnfollowUser = null },
                    modifier = Modifier.testTag("follow_unfollow_cancel"),
                ) {
                    Text("再想想", color = tokens.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun FollowUserRow(
    user: RippoUser,
    meta: FollowUserMeta?,
    isFollowersList: Boolean,
    isUpdatingFollow: Boolean,
    tagKey: String,
    onClick: () -> Unit,
    onFollowClick: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val displayName = user.screenName.ifBlank { "微博用户" }
    val subtitle = meta?.description?.takeIf { it.isNotBlank() }
        ?: user.verifiedReason.takeIf { it.isNotBlank() }
    val statsParts = buildList {
        meta?.followersCount?.let { add("粉丝 ${profileStatCountText(it)}") }
        meta?.followingCount?.let { add("关注 ${profileStatCountText(it)}") }
    }
    val following = meta?.following == true
    val followMe = meta?.followMe == true
    val actionLabel = when {
        following && followMe -> "互相关注"
        following -> "已关注"
        followMe && isFollowersList -> "回关"
        else -> "+ 关注"
    }
    val actionBg = if (following) tokens.surfaceHigh else tokens.accent
    val actionFg = if (following) tokens.textPrimary else Color.White
    val actionBorder = if (following) BorderStroke(0.5.dp, tokens.outline) else null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("follow_user_row_$tagKey")
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RippoAvatar(
            screenName = displayName,
            avatarUrl = user.avatarUrl,
            size = 44.dp,
            verified = user.verified,
            modifier = Modifier.testTag("follow_user_avatar_$tagKey"),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("follow_user_name_$tagKey"),
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("follow_user_desc_$tagKey"),
                )
            }
            if (statsParts.isNotEmpty()) {
                Text(
                    text = statsParts.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("follow_user_stats_$tagKey"),
                )
            }
        }
        if (user.id.isNotBlank()) {
            Spacer(modifier = Modifier.width(10.dp))
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = actionBg,
                border = actionBorder,
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(
                        enabled = !isUpdatingFollow,
                        role = Role.Button,
                        onClick = onFollowClick,
                    )
                    .testTag("follow_item_action_${user.id}"),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isUpdatingFollow) {
                        CircularProgressIndicator(
                            color = actionFg,
                            strokeWidth = 1.6.dp,
                            modifier = Modifier.size(12.dp),
                        )
                    } else {
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = actionFg,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowListFooter(
    loadedCount: Int,
    totalCount: Int?,
    isLoadingMore: Boolean,
    hasMore: Boolean,
    loadMoreErrorMessage: String?,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp, horizontal = 14.dp)
            .testTag("follow_list_footer"),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isLoadingMore -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("follow_list_loading_more"),
                ) {
                    CircularProgressIndicator(
                        color = tokens.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "正在加载更多…",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                    )
                }
            }

            loadMoreErrorMessage != null -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("follow_list_load_more_error"),
                ) {
                    Text(
                        text = loadMoreErrorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                    )
                    TextButton(
                        onClick = onRetryLoadMore,
                        modifier = Modifier.testTag("follow_list_load_more_retry"),
                    ) {
                        Text(text = "重试", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            hasMore -> {
                TextButton(
                    onClick = onLoadMore,
                    modifier = Modifier.testTag("follow_list_load_more_button"),
                ) {
                    Text(
                        text = "加载更多",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary,
                    )
                }
            }

            else -> {
                val endText = when {
                    totalCount != null && totalCount > 0 && loadedCount < totalCount ->
                        "已加载 $loadedCount / $totalCount（没有更多可展示）"
                    loadedCount > 0 ->
                        "已加载全部 $loadedCount 人"
                    else ->
                        "没有更多了"
                }
                Text(
                    text = endText,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    modifier = Modifier.testTag("follow_list_end"),
                )
            }
        }
    }
}
