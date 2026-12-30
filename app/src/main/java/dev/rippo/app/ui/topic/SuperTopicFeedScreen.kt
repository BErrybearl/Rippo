package dev.rippo.app.ui.topic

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.navigation.rippoAvatarStyleFromName
import dev.rippo.app.ui.viewmodel.SUPER_TOPIC_CHECKIN_SUCCESS_MESSAGE
import dev.rippo.app.ui.viewmodel.SuperTopicFeedUiState
import dev.rippo.app.ui.viewmodel.SuperTopicFeedViewModel
import dev.rippo.app.ui.viewmodel.WeiboSuperTopicFeedDataSource

/** 超话贴流页回调集合；纯界面测试可直接注入。 */
data class SuperTopicFeedCallbacks(
    val onBack: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onCheckIn: () -> Unit = {},
    val onOpenPost: (RippoPost) -> Unit = {},
    val onCommentClick: (RippoPost) -> Unit = {},
    val onMediaClick: ((List<RippoMedia>, Int) -> Unit)? = null,
    val onLinkClick: ((String) -> Unit)? = null,
    val onLoadLongText: (suspend (String) -> String)? = null,
    val onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
)

/**
 * 超话贴流路由入口（供 `RippoNavGraph` 直接调用）。
 *
 * [containerId] 为空时经真实 API 从我的超话按 [topicName] 解析；解析不到回退到
 * `searchPosts("#name#")` 并禁用签到。 [actionApi] 为 null 时展示可重试错误态。
 */
@Composable
fun SuperTopicFeedRoute(
    containerId: String?,
    topicName: String,
    actionApi: WeiboActionApi?,
    onBack: () -> Unit,
    onOpenPost: (RippoPost) -> Unit,
    onCommentClick: (RippoPost) -> Unit = {},
    onMediaClick: ((List<RippoMedia>, Int) -> Unit)? = null,
    onLinkClick: ((String) -> Unit)? = null,
    onLoadLongText: (suspend (String) -> String)? = null,
    showAbsoluteTime: Boolean = false,
    onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
    showSourceTail: Boolean = true,
    // ---- W5E-2 微博样式进阶（默认 = 现状） ----
    postAvatarStyle: String = "CIRCLE",
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
    // ---- W5D-2 / 阅读习惯（默认值与 RippoPreferencesState 对齐） ----
    postCardStyle: Boolean = true,
    showPostActionButtons: Boolean = true,
    showPostFavoriteButton: Boolean = true,
    showPostNameIcons: Boolean = true,
    likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    previewHotComments: Boolean = false,
    ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    externalViewModel: SuperTopicFeedViewModel? = null,
    externalListState: LazyListState? = null,
) {
    val scope = rememberCoroutineScope()
    val viewModel = remember(externalViewModel, containerId, topicName, actionApi, scope) {
        externalViewModel ?: SuperTopicFeedViewModel(
            dataSource = actionApi?.let(::WeiboSuperTopicFeedDataSource),
            containerId = containerId,
            topicName = topicName,
            coroutineScope = scope,
        )
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SuperTopicFeedScreen(
        state = state,
        callbacks = SuperTopicFeedCallbacks(
            onBack = onBack,
            onRefresh = viewModel::refresh,
            onCheckIn = viewModel::checkIn,
            onOpenPost = onOpenPost,
            onCommentClick = onCommentClick,
            onMediaClick = onMediaClick,
            onLinkClick = onLinkClick,
            onLoadLongText = onLoadLongText,
            onRetweetedPostClick = onRetweetedPostClick,
        ),
        showAbsoluteTime = showAbsoluteTime,
        showSourceTail = showSourceTail,
        postAvatarStyle = postAvatarStyle,
        postLeftIndent = postLeftIndent,
        postNameBold = postNameBold,
        postNameFollowsTheme = postNameFollowsTheme,
        showRemarkWithName = showRemarkWithName,
        cardStyleDivider = cardStyleDivider,
        postCardStyle = postCardStyle,
        showPostActionButtons = showPostActionButtons,
        showPostFavoriteButton = showPostFavoriteButton,
        showPostNameIcons = showPostNameIcons,
        likeByLongPress = likeByLongPress,
        imageAdaptNightMode = imageAdaptNightMode,
        imageLoadQuality = imageLoadQuality,
        previewHotComments = previewHotComments,
        ipLocationPosition = ipLocationPosition,
        externalListState = externalListState,
    )
}

/**
 * 超话贴流纯界面：超话头部 + 一键签到 + 帖子列表；回退态明确显示原因并禁用签到，
 * 覆盖加载/空/错/刷新状态；全部颜色来自 Rippo 主题 token 与设计系统组件。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuperTopicFeedScreen(
    state: SuperTopicFeedUiState,
    callbacks: SuperTopicFeedCallbacks = SuperTopicFeedCallbacks(),
    modifier: Modifier = Modifier,
    showAbsoluteTime: Boolean = false,
    showSourceTail: Boolean = true,
    // ---- W5E-2 微博样式进阶（默认 = 现状） ----
    postAvatarStyle: String = "CIRCLE",
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
    // ---- W5D-2 / 阅读习惯（默认值与 RippoPreferencesState 对齐） ----
    postCardStyle: Boolean = true,
    showPostActionButtons: Boolean = true,
    showPostFavoriteButton: Boolean = true,
    showPostNameIcons: Boolean = true,
    likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    previewHotComments: Boolean = false,
    ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    externalListState: LazyListState? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.canvas,
        topBar = {
            RippoTopBar(
                title = "超话",
                applyStatusBarInsets = true,
                modifier = Modifier.testTag("super_topic_top_bar"),
                navigationIcon = {
                    IconButton(
                        onClick = callbacks.onBack,
                        modifier = Modifier.testTag("super_topic_back"),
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
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = callbacks.onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("super_topic_pull_to_refresh"),
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("super_topic_body"),
        ) {
            when {
                !state.hasResolved && state.errorMessage != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        RippoEmptyErrorState(
                            kind = RippoEmptyErrorStateKind.ERROR,
                            title = "无法加载超话",
                            message = state.errorMessage,
                            onRetryClick = callbacks.onRefresh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("super_topic_error"),
                        )
                    }
                }

                !state.hasResolved -> {
                    SuperTopicLoading()
                }

                else -> {
                    SuperTopicFeedContent(
                        state = state,
                        callbacks = callbacks,
                        showAbsoluteTime = showAbsoluteTime,
                        showSourceTail = showSourceTail,
                        postAvatarStyle = postAvatarStyle,
                        postLeftIndent = postLeftIndent,
                        postNameBold = postNameBold,
                        postNameFollowsTheme = postNameFollowsTheme,
                        showRemarkWithName = showRemarkWithName,
                        cardStyleDivider = cardStyleDivider,
                        postCardStyle = postCardStyle,
                        showPostActionButtons = showPostActionButtons,
                        showPostFavoriteButton = showPostFavoriteButton,
                        showPostNameIcons = showPostNameIcons,
                        likeByLongPress = likeByLongPress,
                        imageAdaptNightMode = imageAdaptNightMode,
                        imageLoadQuality = imageLoadQuality,
                        previewHotComments = previewHotComments,
                        ipLocationPosition = ipLocationPosition,
                        externalListState = externalListState,
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun SuperTopicLoading() {
    val tokens = LocalRippoThemeTokens.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("super_topic_loading"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = tokens.accent)
        Text(
            text = "正在加载超话…",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.textSecondary,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

@Composable
private fun SuperTopicFeedContent(
    state: SuperTopicFeedUiState,
    callbacks: SuperTopicFeedCallbacks,
    showAbsoluteTime: Boolean,
    showSourceTail: Boolean = true,
    postAvatarStyle: String = "CIRCLE",
    postLeftIndent: Boolean = false,
    postNameBold: Boolean = false,
    postNameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
    postCardStyle: Boolean = true,
    showPostActionButtons: Boolean = true,
    showPostFavoriteButton: Boolean = true,
    showPostNameIcons: Boolean = true,
    likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    previewHotComments: Boolean = false,
    ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    externalListState: LazyListState? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val defaultListState = rememberLazyListState()
    val listState = externalListState ?: defaultListState
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("super_topic_list"),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.errorMessage != null) {
            item(key = "refresh_error") {
                SuperTopicBanner(
                    text = state.errorMessage,
                    actionLabel = "重试",
                    onAction = callbacks.onRefresh,
                    tag = "super_topic_refresh_error",
                )
            }
        }

        item(key = "header") {
            SuperTopicHeader(
                state = state,
                onCheckIn = callbacks.onCheckIn,
                modifier = Modifier
                    .padding(horizontal = 14.dp)
                    .testTag("super_topic_header"),
            )
        }

        if (state.posts.isEmpty()) {
            item(key = "empty") {
                RippoEmptyErrorState(
                    kind = RippoEmptyErrorStateKind.EMPTY,
                    title = if (state.isFallback) "暂无相关微博" else "暂无超话微博",
                    message = if (state.isFallback) {
                        "没有找到相关微博，稍后再试或换个超话看看。"
                    } else {
                        "这个超话还没有微博，稍后再来看看。"
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .testTag("super_topic_empty"),
                )
            }
        } else {
            itemsIndexed(
                items = state.posts,
                key = { index, post ->
                    "super_topic_post_${post.id}_${post.mid}_$index"
                },
            ) { index, post ->
                val postKey = post.id.ifBlank { post.mid.ifBlank { "index_$index" } }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("super_topic_post_$postKey"),
                ) {
                    PostCard(
                        post = post,
                        modifier = Modifier.fillMaxWidth(),
                        showAbsoluteTime = showAbsoluteTime,
                        showSourceTail = showSourceTail,
                        onPostClick = { callbacks.onOpenPost(it) },
                        onCommentClick = { callbacks.onCommentClick(it) },
                        onMediaClick = callbacks.onMediaClick,
                        onLinkClick = callbacks.onLinkClick,
                        onLoadLongText = callbacks.onLoadLongText,
                        onOpenLongTextDetail = { callbacks.onOpenPost(post) },
                        onRetweetedPostClick = callbacks.onRetweetedPostClick,
                        postLeftIndent = postLeftIndent,
                        boldName = postNameBold,
                        nameFollowsTheme = postNameFollowsTheme,
                        showRemarkWithName = showRemarkWithName,
                        cardStyleDivider = cardStyleDivider,
                        avatarStyle = rippoAvatarStyleFromName(postAvatarStyle),
                        postCardStyle = postCardStyle,
                        showPostActionButtons = showPostActionButtons,
                        showPostFavoriteButton = showPostFavoriteButton,
                        showPostNameIcons = showPostNameIcons,
                        likeByLongPress = likeByLongPress,
                        imageAdaptNightMode = imageAdaptNightMode,
                        imageLoadQuality = imageLoadQuality,
                        previewHotComments = previewHotComments,
                        ipLocationPosition = ipLocationPosition,
                        hotCommentPreviews = post.hotCommentPreviews,
                    )
                }
            }
        }
    }
}

@Composable
private fun SuperTopicHeader(
    state: SuperTopicFeedUiState,
    onCheckIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    RippoSectionGroup(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.topicName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("super_topic_name"),
                    )
                    val subtitle = when {
                        state.isFallback -> "相关微博"
                        state.posts.isNotEmpty() -> "共 ${state.posts.size} 条微博"
                        else -> ""
                    }
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .testTag(
                                    if (state.isFallback) "super_topic_fallback_hint"
                                    else "super_topic_post_count"
                                ),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                SuperTopicCheckInButton(state = state, onCheckIn = onCheckIn)
            }

            state.checkInDisabledReason?.let { reason ->
                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .testTag("super_topic_checkin_disabled_reason"),
                )
            }

            state.checkInMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (message == SUPER_TOPIC_CHECKIN_SUCCESS_MESSAGE) {
                        tokens.accent
                    } else {
                        tokens.likeActiveText
                    },
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .testTag("super_topic_checkin_message"),
                )
            }
        }
    }
}

@Composable
private fun SuperTopicCheckInButton(
    state: SuperTopicFeedUiState,
    onCheckIn: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val canCheckIn = !state.isFallback &&
        state.checkInDisabledReason == null &&
        state.containerId.isNotBlank() &&
        !state.isCheckedIn &&
        !state.isCheckingIn &&
        !state.isLoading &&
        !state.isRefreshing
    val background = when {
        state.isCheckedIn -> tokens.accentSoft
        canCheckIn -> tokens.accent
        else -> tokens.hairline
    }
    val textColor = when {
        state.isCheckedIn -> tokens.accent
        canCheckIn -> Color.White
        else -> tokens.textTertiary
    }
    val label = when {
        state.isCheckedIn -> "已签到"
        state.isCheckingIn -> "签到中…"
        else -> "签到"
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .clickable(enabled = canCheckIn, role = Role.Button, onClick = onCheckIn)
            .semantics { if (!canCheckIn) disabled() }
            .testTag("super_topic_checkin_button")
            .padding(horizontal = 14.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun SuperTopicBanner(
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
