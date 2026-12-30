package dev.rippo.app.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.RippoThemeTokens
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.viewmodel.filterRealAccounts

/**
 * 侧边栏 13 项菜单的稳定 id（也是 DataStore 中 drawerMenuOrder / drawerMenuHidden 的取值）。
 * locked = 不可隐藏（「我的关注」「草稿箱」「主题风格」「夜间模式」「设置」）。
 */
enum class DrawerMenuEntry(
    val id: String,
    val title: String,
    val locked: Boolean,
) {
    MY_PROFILE("my_profile", "我的主页", false),
    FAVORITES("favorites", "我的收藏", false),
    FOLLOWING("following", "我的关注", true),
    SUPER_TOPICS("super_topics", "超话社区", false),
    HOT_SEARCH("hot_search", "热搜榜 / 发现", false),
    VISITORS("visitors", "访客记录", false),
    BROWSE_HISTORY("browse_history", "浏览历史", false),
    READ_LATER("read_later", "稍后再看", false),
    CONTENT_FILTER("content_filter", "内容过滤与屏蔽", false),
    DRAFTS("drafts", "草稿箱", true),
    THEME_STYLE("theme_style", "主题风格", true),
    NIGHT_MODE("night_mode", "夜间模式", true),
    SETTINGS("settings", "设置", true),
}

val DrawerMenuEntry.icon: ImageVector
    get() = when (this) {
        DrawerMenuEntry.MY_PROFILE -> RippoIcons.Profile
        DrawerMenuEntry.FAVORITES -> RippoIcons.BookmarkOutline
        DrawerMenuEntry.FOLLOWING -> RippoIcons.GroupSwitch
        DrawerMenuEntry.SUPER_TOPICS -> RippoIcons.Discover
        DrawerMenuEntry.HOT_SEARCH -> RippoIcons.Search
        DrawerMenuEntry.VISITORS -> RippoIcons.AccountSwitch
        DrawerMenuEntry.BROWSE_HISTORY -> RippoIcons.History
        DrawerMenuEntry.READ_LATER -> RippoIcons.BookmarkAdd
        DrawerMenuEntry.CONTENT_FILTER -> RippoIcons.Shield
        DrawerMenuEntry.DRAFTS -> RippoIcons.Drafts
        DrawerMenuEntry.THEME_STYLE -> RippoIcons.ThemeSun
        DrawerMenuEntry.NIGHT_MODE -> RippoIcons.ThemeMoon
        DrawerMenuEntry.SETTINGS -> RippoIcons.Settings
    }

internal val DRAWER_MENU_ENTRY_BY_ID: Map<String, DrawerMenuEntry> =
    DrawerMenuEntry.entries.associateBy { it.id }

private val DRAWER_MENU_HIDEABLE_IDS: Set<String> =
    DrawerMenuEntry.entries.filterNot { it.locked }.map { it.id }.toSet()

/** 底部系统组（主题风格 / 夜间模式 / 设置）：业务入口与系统设置的分组边界。 */
internal val DRAWER_SYSTEM_GROUP_IDS: Set<String> = setOf(
    DrawerMenuEntry.THEME_STYLE.id,
    DrawerMenuEntry.NIGHT_MODE.id,
    DrawerMenuEntry.SETTINGS.id,
)

/**
 * 抽屉夜间模式 Switch 的 V4 主题色（与设置页 SettingsToggleRow 同一套映射）：
 * 选中轨道跟随强调色，关闭态用中性 surfaceHigh / outline，避免裸 M3 默认紫。
 */
@Composable
internal fun drawerNightSwitchColors(tokens: RippoThemeTokens): SwitchColors {
    val checkedThumb = if (tokens.isDark) Color(0xFF0B1526) else Color.White
    return SwitchDefaults.colors(
        checkedThumbColor = checkedThumb,
        checkedTrackColor = tokens.accent,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = tokens.textSecondary,
        uncheckedTrackColor = tokens.surfaceHigh,
        uncheckedBorderColor = tokens.outline,
    )
}

/**
 * 把持久化的顺序收敛成含全部 13 项的完整顺序：未知 id 丢弃。
 * 老用户 DataStore 里缺失的新增业务项（如「访客记录」）必须补在底部系统组之前，
 * 避免每加一个功能就把「设置」往上顶；缺失的系统项仍按默认顺序收在末尾。
 */
fun drawerMenuEntriesInOrder(order: List<String>): List<DrawerMenuEntry> {
    val ordered = order.mapNotNull { DRAWER_MENU_ENTRY_BY_ID[it.trim()] }.distinct()
    if (ordered.size == DrawerMenuEntry.entries.size) return ordered
    val missingBusiness = DrawerMenuEntry.entries.filter {
        it !in ordered && it.id !in DRAWER_SYSTEM_GROUP_IDS
    }
    val missingSystem = DrawerMenuEntry.entries.filter {
        it !in ordered && it.id in DRAWER_SYSTEM_GROUP_IDS
    }
    val firstSystemIndex = ordered.indexOfFirst { it.id in DRAWER_SYSTEM_GROUP_IDS }
    val insertionIndex = if (firstSystemIndex >= 0) firstSystemIndex else ordered.size
    return ordered.toMutableList().apply {
        addAll(insertionIndex, missingBusiness)
        addAll(missingSystem)
    }
}

/** 归一化后的顺序 id 列表（用于写回 DataStore）。 */
fun normalizeDrawerMenuOrder(order: List<String>): List<String> =
    drawerMenuEntriesInOrder(order).map { it.id }

/** 隐藏项收敛：未知 id 丢弃，锁定项永远不能被隐藏。 */
fun normalizeDrawerMenuHidden(hidden: List<String>): List<String> =
    hidden.map { it.trim() }.filter { it in DRAWER_MENU_HIDEABLE_IDS }.distinct()

/** 应用顺序与隐藏后的最终可见菜单（锁定项始终保留）。 */
fun visibleDrawerMenuEntries(order: List<String>, hidden: List<String>): List<DrawerMenuEntry> {
    val hiddenIds = normalizeDrawerMenuHidden(hidden).toSet()
    return drawerMenuEntriesInOrder(order).filter { it.locked || it.id !in hiddenIds }
}

/** 上移 / 下移一位（delta = -1 上移，+1 下移）；越界返回原列表。 */
fun moveDrawerMenuEntry(order: List<String>, index: Int, delta: Int): List<String> {
    val target = index + delta
    if (index !in order.indices || target !in order.indices) return order
    return order.toMutableList().also { list ->
        val moved = list.removeAt(index)
        list.add(target, moved)
    }
}

/** 按稳定 id 上移 / 下移一位，避免连点时闭包捕获过期下标导致错位。 */
fun moveDrawerMenuEntryById(order: List<String>, id: String, delta: Int): List<String> {
    val index = order.indexOf(id)
    if (index < 0) return order
    return moveDrawerMenuEntry(order, index, delta)
}

/** 侧栏「经常访问」的单个条目（W5E-2）。 */
data class DrawerFrequentVisit(
    val uid: String,
    val screenName: String,
)

/** 抽屉 UI 状态（由 RippoNavGraph 从 profileState / preferences 映射）。 */
data class MainDrawerUiState(
    val displayName: String = "微博用户",
    val avatarUrl: String = "",
    val accounts: List<AccountSummary> = emptyList(),
    val menuOrder: List<String> = emptyList(),
    val menuHidden: List<String> = emptyList(),
    val isNightMode: Boolean = false,
    /** W5E-2：侧栏「经常访问」条目；空列表 = 不显示（默认无变化）。 */
    val frequentVisits: List<DrawerFrequentVisit> = emptyList(),
)

/** 抽屉交互回调。 */
data class MainDrawerCallbacks(
    val onOpenMyProfile: () -> Unit = {},
    val onOpenFavorites: () -> Unit = {},
    val onOpenFollowing: () -> Unit = {},
    val onOpenSuperTopics: () -> Unit = {},
    val onOpenHotSearch: () -> Unit = {},
    val onOpenVisitors: () -> Unit = {},
    val onOpenBrowseHistory: () -> Unit = {},
    val onOpenReadLater: () -> Unit = {},
    val onOpenContentFilter: () -> Unit = {},
    val onOpenDrafts: () -> Unit = {},
    val onOpenThemeStyle: () -> Unit = {},
    val onNightModeChange: (Boolean) -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onSwitchAccount: (String) -> Unit = {},
    val onAddAccount: () -> Unit = {},
    /** 手动导入 Cookie 入口（与 onAddAccount 一起构成 0 账号空态的两个主入口）。 */
    val onImportCookie: () -> Unit = {},
    /** V6.6：打开完整的「账号管理」页（侧栏是多账号切换与管理的统一入口）。 */
    val onManageAccounts: () -> Unit = {},
    val onOpenMenuCustomize: () -> Unit = {},
    val onOpenFrequentVisit: (String) -> Unit = {},
)

private fun drawerMenuClick(entry: DrawerMenuEntry, callbacks: MainDrawerCallbacks): () -> Unit =
    when (entry) {
        DrawerMenuEntry.MY_PROFILE -> callbacks.onOpenMyProfile
        DrawerMenuEntry.FAVORITES -> callbacks.onOpenFavorites
        DrawerMenuEntry.FOLLOWING -> callbacks.onOpenFollowing
        DrawerMenuEntry.SUPER_TOPICS -> callbacks.onOpenSuperTopics
        DrawerMenuEntry.HOT_SEARCH -> callbacks.onOpenHotSearch
        DrawerMenuEntry.VISITORS -> callbacks.onOpenVisitors
        DrawerMenuEntry.BROWSE_HISTORY -> callbacks.onOpenBrowseHistory
        DrawerMenuEntry.READ_LATER -> callbacks.onOpenReadLater
        DrawerMenuEntry.CONTENT_FILTER -> callbacks.onOpenContentFilter
        DrawerMenuEntry.DRAFTS -> callbacks.onOpenDrafts
        DrawerMenuEntry.THEME_STYLE -> callbacks.onOpenThemeStyle
        DrawerMenuEntry.NIGHT_MODE -> ({})
        DrawerMenuEntry.SETTINGS -> callbacks.onOpenSettings
    }

/** V5.1：侧栏账号切换箭头旋转角度（收起 0° / 展开 180°）。 */
internal fun drawerAccountChevronRotation(expanded: Boolean): Float = if (expanded) 180f else 0f

/**
 * W5C-1 Share 风格统一侧边栏内容：
 * 状态栏留白 + 56dp 头像 / 16sp 昵称 / 右对齐 ▼ 内联多账号切换与管理 + 13 项菜单 + 底部「侧栏菜单调整」。
 * W5E-2：coverStyle 侧栏封面（默认跟随主题）、drawerFromLeft 抽屉方向（默认左）、hideFrequentVisits 常访显隐。
 */
@Composable
fun MainDrawerContent(
    state: MainDrawerUiState,
    callbacks: MainDrawerCallbacks = MainDrawerCallbacks(),
    modifier: Modifier = Modifier,
    // ---- W5E-2 布局样式进阶（默认 = 现状） ----
    coverStyle: String = DrawerCoverStyle.THEME.key,
    @Suppress("UNUSED_PARAMETER") drawerFromLeft: Boolean = true,
    hideFrequentVisits: Boolean = false,
) {
    val tokens = LocalRippoThemeTokens.current
    var accountsExpanded by rememberSaveable { mutableStateOf(false) }
    val drawerScrollState = rememberScrollState()
    // Wave 6B：对传入 accounts 再做一次防御性过滤，占位账号（guest / local / 空白 uid / 占位昵称）绝不显示。
    val visibleAccounts = remember(state.accounts) { filterRealAccounts(state.accounts) }
    val visibleMenuEntries = remember(state.menuOrder, state.menuHidden) {
        visibleDrawerMenuEntries(state.menuOrder, state.menuHidden)
    }
    val visibleFrequentVisits = remember(state.frequentVisits) {
        state.frequentVisits.distinctBy { it.uid }
    }

    // ModalNavigationDrawer handles left/right slide edge via outer LayoutDirection;
    // drawer contents always stay LTR so text, icons, avatars, and switches never mirror.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(tokens.cardSurface)
                .testTag("main_drawer_content")
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
            ) {
                DrawerCoverBackground(
                    style = coverStyle,
                    modifier = Modifier.matchParentSize(),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 8.dp, top = 18.dp, bottom = 14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RippoAvatar(
                            screenName = state.displayName,
                            avatarUrl = state.avatarUrl,
                            size = 56.dp,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = callbacks.onOpenMyProfile)
                                .testTag("drawer_avatar"),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { accountsExpanded = !accountsExpanded }
                                .testTag("drawer_account_toggle"),
                        ) {
                            Text(
                                text = state.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("drawer_user_name"),
                            )
                            val accountHint = if (visibleAccounts.isEmpty()) {
                                "尚未登录账号"
                            } else {
                                "已登录 ${visibleAccounts.count { it.isActive }} / ${visibleAccounts.size} 个账号"
                            }
                            Text(
                                text = accountHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.textSecondary,
                                maxLines = 1,
                                modifier = Modifier.testTag("drawer_account_hint"),
                            )
                        }
                        val chevronRotation by animateFloatAsState(
                            targetValue = drawerAccountChevronRotation(accountsExpanded),
                            label = "drawer_account_chevron_rotation",
                        )
                        IconButton(
                            onClick = { accountsExpanded = !accountsExpanded },
                            modifier = Modifier.testTag("drawer_account_switch_button"),
                        ) {
                            Icon(
                                imageVector = RippoIcons.ChevronDown,
                                contentDescription = if (accountsExpanded) "收起账号列表" else "切换账号",
                                tint = tokens.textSecondary,
                                modifier = Modifier
                                    .graphicsLayer { rotationZ = chevronRotation }
                                    .testTag("drawer_account_chevron"),
                            )
                        }
                    }

                    AnimatedVisibility(visible = accountsExpanded) {
                        Column(modifier = Modifier.padding(top = 8.dp)) {
                            if (visibleAccounts.isEmpty()) {
                                Text(
                                    text = "尚未登录账号",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tokens.textSecondary,
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp, vertical = 8.dp)
                                        .testTag("drawer_account_empty"),
                                )
                            } else {
                                visibleAccounts.forEach { account ->
                                    key(account.uid) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(44.dp)
                                                .clickable { callbacks.onSwitchAccount(account.uid) }
                                                .testTag("drawer_account_item_${account.uid}")
                                        ) {
                                            RippoAvatar(
                                                screenName = account.screenName,
                                                avatarUrl = account.avatarUrl,
                                                size = 28.dp,
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Text(
                                                text = account.screenName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = tokens.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (account.isActive) {
                                                Icon(
                                                    imageVector = RippoIcons.Check,
                                                    contentDescription = "当前账号",
                                                    tint = tokens.accent,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clickable(onClick = callbacks.onAddAccount)
                                    .testTag("drawer_add_account")
                            ) {
                                Icon(
                                    imageVector = RippoIcons.AccountSwitch,
                                    contentDescription = null,
                                    tint = tokens.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "+ 添加账号",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tokens.accent,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clickable(onClick = callbacks.onImportCookie)
                                    .testTag("drawer_account_import_cookie")
                            ) {
                                Icon(
                                    imageVector = RippoIcons.Shield,
                                    contentDescription = null,
                                    tint = tokens.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "手动导入 Cookie",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tokens.accent,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clickable(onClick = callbacks.onManageAccounts)
                                    .testTag("drawer_manage_accounts")
                            ) {
                                Icon(
                                    imageVector = RippoIcons.Settings,
                                    contentDescription = null,
                                    tint = tokens.textSecondary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "管理账号",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tokens.textPrimary,
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(drawerScrollState)
                    .padding(vertical = 8.dp)
            ) {
                val firstSystemEntryIndex = visibleMenuEntries.indexOfFirst {
                    it.id in DRAWER_SYSTEM_GROUP_IDS
                }
                visibleMenuEntries.forEachIndexed { index, entry ->
                    if (index == firstSystemEntryIndex && index > 0) {
                        // 业务入口与底部系统组之间用 0.5dp 细线分隔，明确「设置」锚底。
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = tokens.hairline,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .testTag("drawer_system_group_divider"),
                        )
                    }
                    key(entry.id) {
                        DrawerMenuRow(
                            entry = entry,
                            nightModeChecked = state.isNightMode,
                            callbacks = callbacks,
                        )
                    }
                }
                if (!hideFrequentVisits && visibleFrequentVisits.isNotEmpty()) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = tokens.hairline,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Text(
                        text = "经常访问",
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary,
                        modifier = Modifier
                            .padding(start = 16.dp, top = 4.dp, bottom = 4.dp)
                            .testTag("drawer_frequent_visits_title"),
                    )
                    visibleFrequentVisits.forEach { visit ->
                        key(visit.uid) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clickable { callbacks.onOpenFrequentVisit(visit.uid) }
                                    .padding(horizontal = 16.dp)
                                    .testTag("drawer_frequent_visit_${visit.uid}")
                            ) {
                                Text(
                                    text = visit.screenName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = tokens.hairline,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clickable(onClick = callbacks.onOpenMenuCustomize)
                        .padding(start = 16.dp, end = 16.dp)
                        .testTag("drawer_menu_customize")
                ) {
                    Icon(
                        imageVector = RippoIcons.Menu,
                        contentDescription = null,
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(28.dp))
                    Text(
                        text = "侧栏菜单调整",
                        style = MaterialTheme.typography.bodyLarge,
                        color = tokens.textPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerMenuRow(
    entry: DrawerMenuEntry,
    nightModeChecked: Boolean,
    callbacks: MainDrawerCallbacks,
) {
    val tokens = LocalRippoThemeTokens.current
    val onClick = drawerMenuClick(entry, callbacks)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(enabled = entry != DrawerMenuEntry.NIGHT_MODE, onClick = onClick)
            .padding(start = 16.dp, end = 16.dp)
            .testTag("drawer_menu_${entry.id}")
    ) {
        Icon(
            imageVector = entry.icon,
            contentDescription = null,
            tint = tokens.textSecondary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(28.dp))
        Text(
            text = entry.title,
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (entry == DrawerMenuEntry.NIGHT_MODE) {
            Switch(
                checked = nightModeChecked,
                onCheckedChange = callbacks.onNightModeChange,
                colors = drawerNightSwitchColors(tokens),
                modifier = Modifier.testTag("drawer_night_mode_switch"),
            )
        }
    }
}
