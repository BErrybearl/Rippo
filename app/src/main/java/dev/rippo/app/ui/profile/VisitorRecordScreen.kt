package dev.rippo.app.ui.profile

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.api.VisitorEntry
import dev.rippo.app.data.api.VisitorFetchResult
import dev.rippo.app.data.api.WeiboActionApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 本地「我看过谁」条目（可由常访/浏览历史聚合映射）。 */
data class LocalVisitedProfileItem(
    val uid: String,
    val screenName: String,
    val avatarUrl: String = "",
    val visitCount: Int = 1,
    val lastVisitedText: String = "",
    val verified: Boolean = false,
)

/** 访客记录页回调集合。 */
data class VisitorRecordCallbacks(
    val onBack: () -> Unit = {},
    val onOpenUser: (uid: String, screenName: String) -> Unit = { _, _ -> },
    val onRemoveVisited: (uid: String) -> Unit = {},
    val onClearVisited: () -> Unit = {},
    val onLoadOnlineVisitors: (suspend () -> VisitorFetchResult)? = null,
)

/** 访客记录路由入口：连接 [WeiboActionApi.fetchProfileVisitors] 与本地浏览过的主页列表。 */
@Composable
fun VisitorRecordRoute(
    myUid: String,
    actionApi: WeiboActionApi?,
    visitedProfiles: List<LocalVisitedProfileItem> = emptyList(),
    onBack: () -> Unit,
    onOpenUser: (uid: String, screenName: String) -> Unit,
    onRemoveVisited: (uid: String) -> Unit = {},
    onClearVisited: () -> Unit = {},
    initialTab: Int = 0,
    modifier: Modifier = Modifier,
) {
    val loader: (suspend () -> VisitorFetchResult)? = remember(actionApi, myUid) {
        if (actionApi == null || myUid.isBlank()) {
            null
        } else {
            { actionApi.fetchProfileVisitors(myUid) }
        }
    }
    VisitorRecordScreen(
        visitedProfiles = visitedProfiles,
        callbacks = VisitorRecordCallbacks(
            onBack = onBack,
            onOpenUser = onOpenUser,
            onRemoveVisited = onRemoveVisited,
            onClearVisited = onClearVisited,
            onLoadOnlineVisitors = loader,
        ),
        initialTab = initialTab,
        modifier = modifier,
    )
}

/**
 * V6.6 访客记录页（「我看过谁」本地历史 + 「谁看过我」在线访客）。
 *
 * 严格使用 Rippo 中性主题 token，适配 Light / Dark / AMOLED（零 M3 紫色）；
 * 微博对非 SVIP 账号限制在线访客时展示诚实提示，绝不伪造访客数据。
 */
@Composable
fun VisitorRecordScreen(
    visitedProfiles: List<LocalVisitedProfileItem> = emptyList(),
    callbacks: VisitorRecordCallbacks = VisitorRecordCallbacks(),
    initialTab: Int = 0,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    val scope = rememberCoroutineScope()
    var selectedTab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var showClearConfirm by remember { mutableStateOf(false) }

    var onlineLoaded by remember { mutableStateOf(false) }
    var onlineLoading by remember { mutableStateOf(false) }
    var onlineResult by remember { mutableStateOf<VisitorFetchResult?>(null) }

    fun loadOnlineVisitors() {
        val loader = callbacks.onLoadOnlineVisitors
        if (loader == null) {
            onlineLoaded = true
            onlineLoading = false
            onlineResult = VisitorFetchResult(
                visitors = emptyList(),
                notice = "登录后可查询微博在线访客记录（部分能力需微博 SVIP）。",
                requiresVip = false,
            )
            return
        }
        if (onlineLoading) return
        onlineLoading = true
        scope.launch {
            val result = try {
                loader()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                VisitorFetchResult(
                    visitors = emptyList(),
                    notice = WeiboActionApi.VISITOR_UNAVAILABLE_NOTICE,
                    requiresVip = false,
                )
            }
            onlineResult = result
            onlineLoaded = true
            onlineLoading = false
        }
    }

    LaunchedEffect(selectedTab, callbacks.onLoadOnlineVisitors) {
        if (selectedTab == 1 && !onlineLoaded && !onlineLoading) {
            loadOnlineVisitors()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.canvas,
        topBar = {
            RippoTopBar(
                title = "访客记录",
                applyStatusBarInsets = true,
                modifier = Modifier.testTag("visitor_top_bar"),
                navigationIcon = {
                    IconButton(
                        onClick = callbacks.onBack,
                        modifier = Modifier.testTag("visitor_back"),
                    ) {
                        Icon(
                            imageVector = RippoIcons.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                actions = {
                    if (selectedTab == 0 && visitedProfiles.isNotEmpty()) {
                        TextButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier.testTag("visitor_clear_button"),
                        ) {
                            Text(
                                text = "清空",
                                style = MaterialTheme.typography.labelLarge,
                                color = tokens.textSecondary,
                            )
                        }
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
            VisitorRecordTabBar(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.chrome)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
            HorizontalDivider(thickness = 0.5.dp, color = tokens.hairline)

            if (selectedTab == 0) {
                VisitedProfilesTab(
                    items = visitedProfiles,
                    onOpenUser = callbacks.onOpenUser,
                    onRemove = callbacks.onRemoveVisited,
                )
            } else {
                OnlineVisitorsTab(
                    isLoading = onlineLoading,
                    result = onlineResult,
                    onOpenUser = callbacks.onOpenUser,
                    onRetry = { loadOnlineVisitors() },
                )
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = tokens.cardSurface,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            title = { Text("清空浏览记录") },
            text = { Text("确定清空全部“我看过谁”的本地记录吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        callbacks.onClearVisited()
                    },
                    modifier = Modifier.testTag("visitor_clear_confirm"),
                ) {
                    Text("清空", color = tokens.likeActiveText)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("取消", color = tokens.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun VisitorRecordTabBar(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(tokens.surfaceHigh)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        VisitorTabChip(
            label = "我看过谁",
            selected = selectedTab == 0,
            tag = "visitor_tab_visited",
            onClick = { onSelectTab(0) },
            modifier = Modifier.weight(1f),
        )
        VisitorTabChip(
            label = "谁看过我",
            selected = selectedTab == 1,
            tag = "visitor_tab_visitors",
            onClick = { onSelectTab(1) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun VisitorTabChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) tokens.cardSurface else Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Tab, onClick = onClick)
            .testTag(tag),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) tokens.textPrimary else tokens.textSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun VisitedProfilesTab(
    items: List<LocalVisitedProfileItem>,
    onOpenUser: (uid: String, screenName: String) -> Unit,
    onRemove: (uid: String) -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    if (items.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            RippoEmptyErrorState(
                kind = RippoEmptyErrorStateKind.EMPTY,
                title = "暂无浏览记录",
                message = "访问过其他用户的主页后，这里会保留本地记录。",
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("visitor_visited_empty"),
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("visitor_visited_list"),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        items(items = items, key = { it.uid }) { item ->
            val displayName = item.screenName.ifBlank { "微博用户" }
            val subtitle = buildList {
                if (item.visitCount > 0) add("访问 ${item.visitCount} 次")
                if (item.lastVisitedText.isNotBlank()) add(item.lastVisitedText)
            }.joinToString(" · ")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.cardSurface)
                    .clickable(role = Role.Button) { onOpenUser(item.uid, displayName) }
                    .testTag("visitor_item_${item.uid}")
                    .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RippoAvatar(
                    screenName = displayName,
                    avatarUrl = item.avatarUrl,
                    size = 44.dp,
                    verified = item.verified,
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
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(
                    onClick = { onRemove(item.uid) },
                    modifier = Modifier.testTag("visitor_remove_${item.uid}"),
                ) {
                    Icon(
                        imageVector = RippoIcons.Close,
                        contentDescription = "移除记录",
                        tint = tokens.textTertiary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = tokens.hairline)
        }
    }
}

@Composable
private fun OnlineVisitorsTab(
    isLoading: Boolean,
    result: VisitorFetchResult?,
    onOpenUser: (uid: String, screenName: String) -> Unit,
    onRetry: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    when {
        isLoading && (result == null || result.visitors.isEmpty()) -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("visitor_online_loading"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = tokens.accent)
                Text(
                    text = "正在查询在线访客…",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }

        result != null && result.visitors.isNotEmpty() -> {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("visitor_online_list"),
                contentPadding = PaddingValues(bottom = 20.dp),
            ) {
                items(
                    items = result.visitors,
                    key = { it.user.id.ifBlank { it.user.screenName } },
                ) { entry ->
                    OnlineVisitorRow(
                        entry = entry,
                        onClick = {
                            onOpenUser(
                                entry.user.id,
                                entry.user.remark.ifBlank { entry.user.screenName }.ifBlank { "微博用户" },
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = tokens.hairline)
                }
            }
        }

        else -> {
            val requiresVip = result?.requiresVip == true
            val title = if (requiresVip) "需要 SVIP / 会员权限" else "暂无在线访客记录"
            val notice = result?.notice?.takeIf { it.isNotBlank() }
                ?: WeiboActionApi.VISITOR_EMPTY_NOTICE
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                contentAlignment = Alignment.Center,
            ) {
                RippoSectionGroup(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("visitor_online_notice"),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = RippoIcons.Info,
                            contentDescription = null,
                            tint = tokens.textTertiary,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.textPrimary,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = notice,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.surfaceHigh,
                                contentColor = tokens.textPrimary,
                            ),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("visitor_online_retry"),
                        ) {
                            Text("重试", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlineVisitorRow(
    entry: VisitorEntry,
    onClick: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val user = entry.user
    val displayName = user.remark.ifBlank { user.screenName }.ifBlank { "微博用户" }
    val tagId = user.id.ifBlank { displayName }
    val subtitle = buildList {
        if (entry.visitedAtText.isNotBlank()) add(entry.visitedAtText)
        if (entry.visitCount > 1) add("来访 ${entry.visitCount} 次")
        if (entry.source.isNotBlank()) add(entry.source)
    }.joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("visitor_item_$tagId")
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RippoAvatar(
            screenName = displayName,
            avatarUrl = user.avatarUrl,
            size = 44.dp,
            verified = user.verified,
            verifiedType = user.verifiedType,
            verifiedTypeExt = user.verifiedTypeExt,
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
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
