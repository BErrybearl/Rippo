package dev.rippo.app.ui.discover

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.navigation.rippoAvatarStyleFromName

/**
 * 发现页实时微博搜索结果（原 `PlaceholderScreens.kt` 拆出，行为不变）。
 * 旧包 `dev.rippo.app.ui.navigation` 保留同名薄转发以兼容既有调用方。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverSearchResultsScreen(
    query: String,
    actionApi: WeiboActionApi?,
    hasValidSession: Boolean,
    showSourceTail: Boolean,
    onBack: () -> Unit,
    onPostClick: (RippoPost) -> Unit,
    showAbsoluteTime: Boolean = false,
    onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
    onCommentClick: (RippoPost) -> Unit = {},
    onLinkClick: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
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
) {
    var isLoading by remember(query) { mutableStateOf(true) }
    var isRefreshing by remember(query) { mutableStateOf(false) }
    var reloadToken by remember(query) { mutableIntStateOf(0) }
    var results by remember(query) { mutableStateOf<List<RippoPost>>(emptyList()) }
    var errorMessage by remember(query) { mutableStateOf<String?>(null) }

    LaunchedEffect(query, hasValidSession, reloadToken) {
        if (reloadToken > 0) isRefreshing = true
        isLoading = true
        errorMessage = null
        try {
            if (actionApi == null || !hasValidSession) {
                results = emptyList()
                errorMessage = if (hasValidSession) "搜索服务不可用" else "登录后可使用实时微博搜索"
                return@LaunchedEffect
            }
            runCatching { actionApi.searchPosts(query = query) }
                .onSuccess { results = it }
                .onFailure { errorMessage = it.message ?: "搜索失败" }
        } finally {
            isLoading = false
            isRefreshing = false
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("搜索：$query", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { reloadToken += 1 },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("discover_search_pull_to_refresh"),
        ) {
            when {
                isLoading && !isRefreshing -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                errorMessage != null || results.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = errorMessage ?: "未找到相关微博",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(results, key = { it.id }) { post ->
                            PostCard(
                                post = post,
                                showAbsoluteTime = showAbsoluteTime,
                                showSourceTail = showSourceTail,
                                onPostClick = { onPostClick(post) },
                                onCommentClick = { onCommentClick(post) },
                                onLinkClick = onLinkClick,
                                onOpenLongTextDetail = { onPostClick(post) },
                                onRetweetedPostClick = onRetweetedPostClick,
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
    }
}
