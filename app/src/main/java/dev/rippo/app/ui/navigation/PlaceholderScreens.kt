package dev.rippo.app.ui.navigation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.ui.discover.DiscoverSearchResultsScreen as DiscoverSearchResultsScreenImpl
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 原 `PlaceholderScreens.kt` 的极薄兼容层（R3-1 拆分后仅保留）：
 * - 已迁至 `dev.rippo.app.data.repo.datasource` 的 DataSource/网关/草稿/发布器的旧包 typealias；
 * - `DiscoverSearchResultsScreen` 的同签名薄转发（真实实现在 `dev.rippo.app.ui.discover`）；
 * - 缓存体积统计与清理工具（仍由导航层调用）。
 * 本文件不再承载任何类实现主体。
 */

// ---- 已迁至 dev.rippo.app.data.repo.datasource 的旧包类型别名 ----
typealias WeiboDiscoverDataSource = dev.rippo.app.data.repo.datasource.WeiboDiscoverDataSource
typealias WeiboMessageDataSource = dev.rippo.app.data.repo.datasource.WeiboMessageDataSource
typealias RoomProfileDataSource = dev.rippo.app.data.repo.datasource.RoomProfileDataSource
typealias RoomProfileLocalStore = dev.rippo.app.data.repo.datasource.RoomProfileLocalStore
typealias WeiboPostInteractionGateway = dev.rippo.app.data.repo.datasource.WeiboPostInteractionGateway
typealias RoomComposeDraftStore = dev.rippo.app.data.repo.datasource.RoomComposeDraftStore
typealias WeiboComposePublisher = dev.rippo.app.data.repo.datasource.WeiboComposePublisher
typealias FallbackDiscoverDataSource = dev.rippo.app.data.repo.datasource.FallbackDiscoverDataSource
typealias FallbackMessageDataSource = dev.rippo.app.data.repo.datasource.FallbackMessageDataSource
typealias FallbackProfileDataSource = dev.rippo.app.data.repo.datasource.FallbackProfileDataSource
typealias FallbackProfileLocalStore = dev.rippo.app.data.repo.datasource.FallbackProfileLocalStore

/** 发现页搜索结果：旧包同签名薄转发，真实实现在 `dev.rippo.app.ui.discover`。 */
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
    DiscoverSearchResultsScreenImpl(
        query = query,
        actionApi = actionApi,
        hasValidSession = hasValidSession,
        showSourceTail = showSourceTail,
        onBack = onBack,
        onPostClick = onPostClick,
        showAbsoluteTime = showAbsoluteTime,
        onRetweetedPostClick = onRetweetedPostClick,
        onCommentClick = onCommentClick,
        onLinkClick = onLinkClick,
        modifier = modifier,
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
    )
}

suspend fun computeCacheSizeLabel(context: Context): String = withContext(Dispatchers.IO) {
    val bytes = directorySizeBytes(context.cacheDir)
    val mb = bytes / (1024.0 * 1024.0)
    String.format(Locale.US, "%.1f MB", mb)
}

suspend fun clearAppCacheDir(context: Context) = withContext(Dispatchers.IO) {
    context.cacheDir.listFiles()?.forEach { child ->
        child.deleteRecursively()
    }
}

private fun directorySizeBytes(file: File?): Long {
    if (file == null || !file.exists()) return 0L
    if (file.isFile) return file.length()
    return file.listFiles()?.sumOf { directorySizeBytes(it) } ?: 0L
}
