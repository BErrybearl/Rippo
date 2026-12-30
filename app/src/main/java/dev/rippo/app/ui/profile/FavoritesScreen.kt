package dev.rippo.app.ui.profile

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.designsystem.RippoAvatarStyle
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoMediaGrid
import dev.rippo.app.core.designsystem.RippoShimmerListSkeleton
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.richtext.WeiboRichTextParser
import dev.rippo.app.core.theme.RippoResolvedTheme
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.ui.components.postCardContentLeftIndent
import dev.rippo.app.ui.components.postCardDisplayName
import dev.rippo.app.ui.components.postCardMetaLine
import dev.rippo.app.ui.components.postCardVipBadge
import dev.rippo.app.ui.navigation.rippoAvatarStyleFromName
import dev.rippo.app.ui.viewmodel.FavoritesUiState
import dev.rippo.app.ui.viewmodel.FavoritesViewModel
import dev.rippo.app.ui.viewmodel.WeiboFavoritesDataSource

/** 收藏页回调集合。 */
data class FavoritesCallbacks(
    val onBack: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onLoadMore: () -> Unit = {},
    val onRetryLoadMore: () -> Unit = onLoadMore,
    val onOpenPost: (RippoPost) -> Unit = {},
    val onRemoveFavorite: (RippoPost) -> Unit = {},
    val onDismissActionError: () -> Unit = {},
    val onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
)

/**
 * 收藏页入口：由 `RippoNavGraph` 传入当前容器的 [WeiboActionApi]（未登录时为 null）。
 * 收藏列表走 `fetchFavoritesPage(page = N)` 多页拉取，取消收藏走 `setFavorite(post.id, false)`。
 */
@Composable
fun FavoritesRoute(
    actionApi: WeiboActionApi?,
    onBack: () -> Unit,
    onOpenPost: (RippoPost) -> Unit,
    onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
    showSourceTail: Boolean = true,
    showAbsoluteTime: Boolean = false,
    // ---- W5D-2 / 阅读习惯（默认值与 RippoPreferencesState 对齐） ----
    postCardStyle: Boolean = true,
    showPostActionButtons: Boolean = true,
    showPostFavoriteButton: Boolean = true,
    showPostNameIcons: Boolean = true,
    likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    // ---- W5E-2 微博样式进阶 ----
    postAvatarStyle: String = "CIRCLE",
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val viewModel = remember(actionApi, scope) {
        FavoritesViewModel(
            dataSource = actionApi?.let(::WeiboFavoritesDataSource),
            coroutineScope = scope,
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    FavoritesScreen(
        state = state,
        callbacks = FavoritesCallbacks(
            onBack = onBack,
            onRefresh = viewModel::refresh,
            onLoadMore = viewModel::loadMore,
            onRetryLoadMore = viewModel::retryLoadMore,
            onOpenPost = onOpenPost,
            onRemoveFavorite = { post -> viewModel.removeFavorite(post.id) },
            onDismissActionError = viewModel::dismissActionError,
            onRetweetedPostClick = onRetweetedPostClick,
        ),
        showSourceTail = showSourceTail,
        showAbsoluteTime = showAbsoluteTime,
        postCardStyle = postCardStyle,
        showPostActionButtons = showPostActionButtons,
        showPostFavoriteButton = showPostFavoriteButton,
        showPostNameIcons = showPostNameIcons,
        likeByLongPress = likeByLongPress,
        imageAdaptNightMode = imageAdaptNightMode,
        imageLoadQuality = imageLoadQuality,
        postAvatarStyle = postAvatarStyle,
        postLeftIndent = postLeftIndent,
        postNameBold = postNameBold,
        postNameFollowsTheme = postNameFollowsTheme,
        showRemarkWithName = showRemarkWithName,
        cardStyleDivider = cardStyleDivider,
    )
}

/** 收藏页纯界面入口：加载/空/错态与列表展示，便于测试与预览。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    state: FavoritesUiState,
    callbacks: FavoritesCallbacks = FavoritesCallbacks(),
    modifier: Modifier = Modifier,
    showSourceTail: Boolean = true,
    showAbsoluteTime: Boolean = false,
    // ---- W5D-2 / 阅读习惯（默认值与 RippoPreferencesState 对齐） ----
    postCardStyle: Boolean = true,
    showPostActionButtons: Boolean = true,
    showPostFavoriteButton: Boolean = true,
    showPostNameIcons: Boolean = true,
    @Suppress("UNUSED_PARAMETER") likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    // ---- W5E-2 微博样式进阶 ----
    postAvatarStyle: String = "CIRCLE",
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
) {
    val tokens = LocalRippoThemeTokens.current
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.canvas,
        topBar = {
            RippoTopBar(
                title = "我的收藏",
                applyStatusBarInsets = true,
                navigationIcon = {
                    IconButton(
                        onClick = callbacks.onBack,
                        modifier = Modifier.testTag("favorites_back"),
                    ) {
                        Icon(RippoIcons.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            state.actionError?.let { message ->
                FavoritesBanner(
                    text = message,
                    actionLabel = "知道了",
                    onAction = callbacks.onDismissActionError,
                    tag = "favorites_action_error",
                )
            }
            if (state.errorMessage != null && state.posts.isNotEmpty()) {
                FavoritesBanner(
                    text = state.errorMessage.orEmpty(),
                    actionLabel = "重试",
                    onAction = callbacks.onRefresh,
                    tag = "favorites_refresh_error",
                )
            }
            PullToRefreshBox(
                isRefreshing = state.isLoading,
                onRefresh = callbacks.onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("favorites_pull_to_refresh"),
            ) {
            when {
                state.posts.isEmpty() &&
                    state.errorMessage == null &&
                    (state.isLoading || !state.hasLoaded) -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics { contentDescription = "正在加载" }
                            .testTag("favorites_loading"),
                    ) {
                        RippoShimmerListSkeleton(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            rows = 6,
                            showRank = false,
                            showHeat = false,
                        )
                    }
                }

                state.posts.isEmpty() && state.errorMessage != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        RippoEmptyErrorState(
                            kind = RippoEmptyErrorStateKind.ERROR,
                            title = "收藏加载失败",
                            message = state.errorMessage.orEmpty(),
                            onRetryClick = callbacks.onRefresh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("favorites_error"),
                        )
                    }
                }

                state.posts.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        RippoEmptyErrorState(
                            kind = RippoEmptyErrorStateKind.EMPTY,
                            title = "还没有收藏",
                            message = "收藏的微博会出现在这里。",
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("favorites_empty"),
                        )
                    }
                }

                else -> {
                    val listState = rememberLazyListState()
                    val shouldLoadMore by remember(
                        state.posts.size,
                        state.hasMore,
                        state.isLoading,
                        state.isLoadingMore,
                        state.loadMoreError,
                    ) {
                        derivedStateOf {
                            if (!state.hasMore ||
                                state.isLoading ||
                                state.isLoadingMore ||
                                state.loadMoreError != null
                            ) {
                                return@derivedStateOf false
                            }
                            val layoutInfo = listState.layoutInfo
                            val totalItems = layoutInfo.totalItemsCount
                            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                            totalItems > 0 && lastVisible >= totalItems - 3
                        }
                    }
                    LaunchedEffect(shouldLoadMore, state.posts.size) {
                        if (shouldLoadMore) {
                            callbacks.onLoadMore()
                        }
                    }

                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = 16.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("favorites_list"),
                    ) {
                        items(state.posts, key = { it.id }) { post ->
                            val avatarStyle = rippoAvatarStyleFromName(postAvatarStyle)
                            val contentLeftIndent = postCardContentLeftIndent(
                                avatarSize = 36.dp,
                                avatarStyle = avatarStyle,
                                postLeftIndent = postLeftIndent,
                            )
                            FavoritePostRow(
                                post = post,
                                removing = post.id in state.removingPostIds,
                                onOpen = { callbacks.onOpenPost(post) },
                                onRemove = { callbacks.onRemoveFavorite(post) },
                                onRetweetedPostClick = callbacks.onRetweetedPostClick?.let { handler ->
                                    { handler(post.retweetedPost ?: post) }
                                },
                                showSourceTail = showSourceTail,
                                showAbsoluteTime = showAbsoluteTime,
                                postCardStyle = postCardStyle,
                                showPostActionButtons = showPostActionButtons,
                                showPostFavoriteButton = showPostFavoriteButton,
                                showPostNameIcons = showPostNameIcons,
                                imageAdaptNightMode = imageAdaptNightMode,
                                imageLoadQuality = imageLoadQuality,
                                avatarStyle = avatarStyle,
                                postLeftIndent = postLeftIndent,
                                postNameBold = postNameBold,
                                postNameFollowsTheme = postNameFollowsTheme,
                                showRemarkWithName = showRemarkWithName,
                            )
                            if (!postCardStyle) {
                                HorizontalDivider(
                                    modifier = if (cardStyleDivider) {
                                        Modifier.padding(start = 14.dp + contentLeftIndent, end = 14.dp)
                                    } else {
                                        Modifier
                                    },
                                    thickness = 0.5.dp,
                                    color = tokens.hairline,
                                )
                            }
                        }

                        item(key = "favorites_footer") {
                            FavoritesFooter(
                                itemCount = state.posts.size,
                                isLoadingMore = state.isLoadingMore,
                                hasMore = state.hasMore,
                                loadMoreError = state.loadMoreError,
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
}

@Composable
private fun FavoritePostRow(
    post: RippoPost,
    removing: Boolean,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onRetweetedPostClick: (() -> Unit)? = null,
    showSourceTail: Boolean = true,
    showAbsoluteTime: Boolean = false,
    postCardStyle: Boolean = true,
    showPostActionButtons: Boolean = true,
    showPostFavoriteButton: Boolean = true,
    showPostNameIcons: Boolean = true,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    avatarStyle: RippoAvatarStyle = RippoAvatarStyle.CIRCLE,
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
) {
    val tokens = LocalRippoThemeTokens.current
    val contentLeftIndent = postCardContentLeftIndent(
        avatarSize = 36.dp,
        avatarStyle = avatarStyle,
        postLeftIndent = postLeftIndent,
    )
    val displayName = postCardDisplayName(
        remark = post.author.remark,
        screenName = post.author.screenName,
        showRemarkWithName = showRemarkWithName,
    )
    val vipBadge = if (showPostNameIcons) {
        postCardVipBadge(post.author.mbType, post.author.mbRank, post.author.svip, post.author.vvip)
    } else {
        null
    }
    val rowSurfaceColor = if (postCardStyle && tokens.resolvedTheme == RippoResolvedTheme.AMOLED) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        tokens.cardSurface
    }
    val rowShape = if (postCardStyle) RoundedCornerShape(12.dp) else RoundedCornerShape(0.dp)
    val rowBorder = if (postCardStyle) BorderStroke(0.5.dp, tokens.hairline) else null

    Surface(
        color = rowSurfaceColor,
        shape = rowShape,
        border = rowBorder,
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (postCardStyle) Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                else Modifier
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .testTag("favorite_item_${post.id}")
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (avatarStyle != RippoAvatarStyle.HIDDEN) {
                    RippoAvatar(
                        screenName = post.author.screenName,
                        avatarUrl = post.author.avatarUrl,
                        size = 36.dp,
                        verified = post.author.verified && showPostNameIcons,
                        verifiedType = post.author.verifiedType,
                        verifiedTypeExt = post.author.verifiedTypeExt,
                        avatarStyle = avatarStyle,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (postNameBold) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (postNameFollowsTheme) tokens.accent else tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .testTag("favorite_author_${post.id}"),
                        )
                        if (vipBadge != null) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = vipBadge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = tokens.accent,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.testTag("favorite_vip_${post.id}"),
                            )
                        }
                    }
                    val meta = postCardMetaLine(
                        createdAt = post.createdAt,
                        source = if (showSourceTail) post.source else "",
                        regionName = post.regionName,
                        isTop = post.isTop,
                        isEdited = post.isEdited,
                        showAbsoluteTime = showAbsoluteTime,
                    )
                    if (meta.isNotEmpty()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("favorite_meta_${post.id}"),
                        )
                    }
                }
                if (showPostActionButtons && showPostFavoriteButton) {
                    TextButton(
                        onClick = onRemove,
                        enabled = !removing,
                        modifier = Modifier.testTag("favorite_remove_${post.id}"),
                    ) {
                        Text(
                            text = if (removing) "取消中…" else "取消收藏",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = contentLeftIndent),
            ) {
                val summary = WeiboRichTextParser
                    .extractPlainText(post.rawHtml.ifBlank { post.text })
                    .ifBlank { "（无正文）" }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .testTag("favorite_text_${post.id}"),
                )
                if (post.media.isNotEmpty()) {
                    RippoMediaGrid(
                        media = post.media,
                        imageAdaptNightMode = imageAdaptNightMode,
                        imageLoadQuality = imageLoadQuality,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                post.retweetedPost?.let { origin ->
                    val originSummary = WeiboRichTextParser
                        .extractPlainText(origin.rawHtml.ifBlank { origin.text })
                        .ifBlank { "（无正文）" }
                    Text(
                        text = "@${origin.author.screenName}：$originSummary",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .then(
                                if (origin.isNavigable && onRetweetedPostClick != null) {
                                    Modifier.clickable(onClick = onRetweetedPostClick)
                                } else {
                                    Modifier
                                }
                            )
                            .testTag("favorite_retweet_${post.id}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun FavoritesFooter(
    itemCount: Int,
    isLoadingMore: Boolean,
    hasMore: Boolean,
    loadMoreError: String?,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp, horizontal = 14.dp)
            .testTag("favorites_footer"),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isLoadingMore -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("favorites_loading_more"),
                ) {
                    CircularProgressIndicator(
                        color = tokens.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "正在加载更多收藏…",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                    )
                }
            }

            loadMoreError != null -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("favorites_load_more_error"),
                ) {
                    Text(
                        text = loadMoreError,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                    )
                    TextButton(
                        onClick = onRetryLoadMore,
                        modifier = Modifier.testTag("favorites_load_more_retry"),
                    ) {
                        Text(text = "重试", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            hasMore -> {
                TextButton(
                    onClick = onLoadMore,
                    modifier = Modifier.testTag("favorites_load_more_button"),
                ) {
                    Text(
                        text = "加载更多",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary,
                    )
                }
            }

            itemCount > 0 -> {
                Text(
                    text = "已加载全部 $itemCount 条收藏",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    modifier = Modifier.testTag("favorites_end"),
                )
            }
        }
    }
}

@Composable
private fun FavoritesBanner(
    text: String,
    actionLabel: String,
    onAction: () -> Unit,
    tag: String,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.accentSoft)
            .testTag(tag)
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.textPrimary,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onAction,
            modifier = Modifier.testTag("${tag}_action"),
        ) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}
