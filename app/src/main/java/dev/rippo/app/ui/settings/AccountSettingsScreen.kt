package dev.rippo.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.designsystem.RippoNavRow
import dev.rippo.app.core.designsystem.RippoSectionDivider
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.ui.viewmodel.SessionValidityStatus
import dev.rippo.app.ui.viewmodel.isPlaceholderAccountName
import dev.rippo.app.ui.viewmodel.isPlaceholderAccountUid

/**
 * 账号设置页的展示条目。
 * [avatarUrl] 有值时 RippoAvatar 显示真实头像；为空时沿用 RippoAvatar 的昵称首字兜底（V4 规范占位）。
 */
data class AccountSettingsItem(
    val uid: String,
    val screenName: String,
    val avatarUrl: String = "",
    val isActive: Boolean = false,
)

/** 防御性过滤：占位账号（空白 uid / guest / local / 占位昵称）绝不显示，并按归一 uid 去重。 */
fun filterAccountSettingsItems(items: List<AccountSettingsItem>): List<AccountSettingsItem> =
    items.filter { !isPlaceholderAccountUid(it.uid) && !isPlaceholderAccountName(it.screenName) }
        .distinctBy { it.uid.trim().lowercase() }

/** 移除确认弹窗的说明文案：当前账号 → 自动切换 / 最后账号 → 未登录，其余为普通确认。 */
fun accountRemovalConfirmText(
    account: AccountSettingsItem,
    all: List<AccountSettingsItem>,
): String {
    val remaining = all.filter { it.uid != account.uid }
    return when {
        account.isActive && remaining.isNotEmpty() ->
            "移除当前账号「${account.screenName}」后，将自动切换到「${remaining.first().screenName}」，并永久清除该账号在本机的登录凭据。"
        account.isActive ->
            "移除最后一个账号「${account.screenName}」后，将回到未登录状态，并永久清除该账号在本机的登录凭据。"
        else ->
            "确定移除账号「${account.screenName}」吗？该账号的本机登录凭据会被永久清除。"
    }
}

/** 退出当前账号确认弹窗文案。 */
fun accountLogoutConfirmText(
    account: AccountSettingsItem,
    all: List<AccountSettingsItem>,
): String {
    val remaining = all.filter { it.uid != account.uid }
    return if (remaining.isNotEmpty()) {
        "退出当前账号「${account.screenName}」后，将清除其本机登录态并自动切换到「${remaining.first().screenName}」。"
    } else {
        "退出当前账号「${account.screenName}」后，将清除本机登录态并回到未登录状态。"
    }
}

/** 会话有效性状态的简短文案（未检查 / 检测中 / 在线 / 已过期 / 未登录 / 失败）。 */
fun sessionValidityLabel(status: SessionValidityStatus): String = status.label

/** 账号卡片顶部状态徽标文案：诚实区分「登录有效」与「需重新验证」。 */
fun accountStatusBadgeText(status: SessionValidityStatus): String = when (status) {
    SessionValidityStatus.ONLINE -> "登录有效"
    SessionValidityStatus.EXPIRED,
    SessionValidityStatus.FAILED,
    -> "需重新验证"
    SessionValidityStatus.CHECKING -> "检测中…"
    SessionValidityStatus.LOGGED_OUT -> "未登录"
    SessionValidityStatus.UNCHECKED -> "待检测"
}

/** 会话有效性状态的诚实说明文案。 */
fun sessionValidityDetail(status: SessionValidityStatus): String = when (status) {
    SessionValidityStatus.UNCHECKED -> "点击「检测并刷新」确认当前会话是否有效"
    SessionValidityStatus.CHECKING -> "正在检测当前登录态并刷新账号信息…"
    SessionValidityStatus.ONLINE -> "在线：当前登录态有效"
    SessionValidityStatus.EXPIRED -> "已过期：登录态已失效，请重新登录或刷新授权"
    SessionValidityStatus.LOGGED_OUT -> "未登录：当前没有已登录账号"
    SessionValidityStatus.FAILED -> "检测失败：无法确认登录态，请稍后重试或重新验证"
}

/**
 * V6.6 Share 风格多账号管理中心（V4 中性 Light/Dark/AMOLED token，零 M3 紫色），完全 stateless：
 * - 顶部「当前账号」状态卡：头像 / 昵称 / UID / 登录有效徽标 + 「检测并刷新」+「退出当前账号」（带确认）；
 * - 多账号时显示「已添加账号」管理列表（单账号时不重复展示当前账号行）：仅展示真实已登录账号（绝不渲染占坑行），点击切换 + 每行 `···` 菜单
 *   （「切换为此账号」「重新登录 / 刷新授权」「移除该账号」带二次确认）；
 * - 底部主操作：「+ 添加新微博账号」（追加模式，不清空已有账号）+「手动导入 Cookie」+ 可选「清理所有账号缓存」。
 */
@Composable
fun AccountSettingsScreen(
    accounts: List<AccountSettingsItem>,
    onBack: () -> Unit = {},
    onSwitchAccount: (String) -> Unit = {},
    onRemoveAccount: (String) -> Unit = {},
    onOpenLogin: () -> Unit = {},
    onImportCookie: () -> Unit = {},
    sessionValidity: SessionValidityStatus = SessionValidityStatus.UNCHECKED,
    onCheckSessionValidity: () -> Unit = {},
    removingAccountUid: String? = null,
    errorMessage: String? = null,
    onDismissError: () -> Unit = {},
    modifier: Modifier = Modifier,
    onReauthAccount: (String) -> Unit = { onOpenLogin() },
    onLogoutCurrent: (() -> Unit)? = null,
    onRefreshProfile: (() -> Unit)? = null,
    onClearAllCache: (() -> Unit)? = null,
    cacheSizeText: String? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val visibleAccounts = remember(accounts) { filterAccountSettingsItems(accounts) }
    val activeAccount = visibleAccounts.firstOrNull { it.isActive } ?: visibleAccounts.firstOrNull()
    val isBusy = removingAccountUid != null

    var pendingRemoveUid by remember { mutableStateOf<String?>(null) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }

    SettingsScaffold(title = "账号管理", onBack = onBack, modifier = modifier) { padding ->
        SettingsLazyColumn(
            contentPadding = padding,
            testTag = "account_settings_list",
        ) {
            if (!errorMessage.isNullOrBlank()) {
                item(key = "account_error") {
                    AccountErrorBar(message = errorMessage, onDismiss = onDismissError)
                }
            }

            if (visibleAccounts.isEmpty()) {
                item(key = "account_empty_group") {
                    RippoSectionGroup(
                        title = "账号",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
                            Text(
                                text = "尚未登录账号",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.textPrimary,
                                modifier = Modifier.testTag("account_empty_title"),
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "登录微博账号后，可在这里检测登录态、重新授权、切换或移除多个账号。",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary,
                                modifier = Modifier.testTag("account_empty_hint"),
                            )
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = onOpenLogin,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = tokens.accent,
                                    contentColor = Color.White,
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("account_add_new"),
                            ) {
                                Text("+ 添加新微博账号", fontWeight = FontWeight.Medium)
                            }
                        }
                        RippoSectionDivider()
                        AccountImportCookieRow(onClick = onImportCookie)
                    }
                }
            } else {
                if (activeAccount != null) {
                    item(key = "account_current_group") {
                        CurrentAccountStatusCard(
                            account = activeAccount,
                            sessionValidity = sessionValidity,
                            busy = isBusy,
                            onVerifyAndRefresh = {
                                onCheckSessionValidity()
                                onRefreshProfile?.invoke()
                            },
                            onRequestLogout = { showLogoutDialog = true },
                        )
                    }
                }

                if (visibleAccounts.size > 1) {
                    item(key = "account_list_group") {
                        RippoSectionGroup(
                            title = "已添加账号（${visibleAccounts.size}）",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            visibleAccounts.forEachIndexed { index, account ->
                                if (index > 0) RippoSectionDivider()
                                AccountRow(
                                    account = account,
                                    isRemoving = removingAccountUid == account.uid,
                                    busy = isBusy,
                                    onSwitch = { if (!account.isActive) onSwitchAccount(account.uid) },
                                    onReauth = { onReauthAccount(account.uid) },
                                    onRequestRemove = { pendingRemoveUid = account.uid },
                                )
                            }
                        }
                    }
                }

                item(key = "account_actions_group") {
                    RippoSectionGroup(
                        title = "添加与维护",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Button(
                                onClick = onOpenLogin,
                                enabled = !isBusy,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = tokens.accent,
                                    contentColor = Color.White,
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("account_add_new"),
                            ) {
                                Text("+ 添加新微博账号", fontWeight = FontWeight.Medium)
                            }
                        }
                        RippoSectionDivider()
                        AccountImportCookieRow(onClick = onImportCookie)
                        if (onClearAllCache != null) {
                            RippoSectionDivider()
                            RippoNavRow(
                                title = "清理所有账号缓存",
                                subtitle = "仅清图片与临时缓存",
                                icon = RippoIcons.Trash,
                                iconContentDescription = "清理所有账号缓存",
                                value = cacheSizeText.orEmpty(),
                                onClick = { showClearCacheDialog = true },
                                modifier = Modifier.testTag("account_clear_cache"),
                            )
                        }
                    }
                }
            }

            item(key = "account_security_group") {
                AccountSecurityNoteSection()
            }
        }
    }

    val pendingRemove = pendingRemoveUid?.let { uid -> visibleAccounts.firstOrNull { it.uid == uid } }
    if (pendingRemove != null) {
        AlertDialog(
            onDismissRequest = { if (!isBusy) pendingRemoveUid = null },
            containerColor = tokens.cardSurface,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textPrimary,
            title = { Text("移除该账号") },
            text = { Text(accountRemovalConfirmText(pendingRemove, visibleAccounts)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRemoveUid = null
                        onRemoveAccount(pendingRemove.uid)
                    },
                    enabled = !isBusy,
                    modifier = Modifier.testTag("account_remove_confirm"),
                ) {
                    Text("移除", color = tokens.likeActiveText)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRemoveUid = null },
                    modifier = Modifier.testTag("account_remove_cancel"),
                ) {
                    Text("取消", color = tokens.textSecondary)
                }
            },
            modifier = Modifier.testTag("account_remove_dialog"),
        )
    }

    if (showLogoutDialog && activeAccount != null) {
        AlertDialog(
            onDismissRequest = { if (!isBusy) showLogoutDialog = false },
            containerColor = tokens.cardSurface,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textPrimary,
            title = { Text("退出当前账号") },
            text = { Text(accountLogoutConfirmText(activeAccount, visibleAccounts)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutDialog = false
                        if (onLogoutCurrent != null) {
                            onLogoutCurrent()
                        } else {
                            onRemoveAccount(activeAccount.uid)
                        }
                    },
                    enabled = !isBusy,
                    modifier = Modifier.testTag("account_logout_confirm"),
                ) {
                    Text("退出登录", color = tokens.likeActiveText)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showLogoutDialog = false },
                    modifier = Modifier.testTag("account_logout_cancel"),
                ) {
                    Text("取消", color = tokens.textSecondary)
                }
            },
            modifier = Modifier.testTag("account_logout_dialog"),
        )
    }

    if (showClearCacheDialog && onClearAllCache != null) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            containerColor = tokens.cardSurface,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textPrimary,
            title = { Text("清理所有账号缓存") },
            text = {
                Text("将清理图片与临时缓存数据，已登录账号的凭据与本地收藏设置不会被清除。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCacheDialog = false
                        onClearAllCache()
                    },
                    modifier = Modifier.testTag("account_clear_cache_confirm"),
                ) {
                    Text("清理", color = tokens.accent)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearCacheDialog = false },
                    modifier = Modifier.testTag("account_clear_cache_cancel"),
                ) {
                    Text("取消", color = tokens.textSecondary)
                }
            },
            modifier = Modifier.testTag("account_clear_cache_dialog"),
        )
    }
}

@Composable
private fun CurrentAccountStatusCard(
    account: AccountSettingsItem,
    sessionValidity: SessionValidityStatus,
    busy: Boolean,
    onVerifyAndRefresh: () -> Unit,
    onRequestLogout: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val badgeBg = when (sessionValidity) {
        SessionValidityStatus.ONLINE -> tokens.accentSoft
        SessionValidityStatus.EXPIRED,
        SessionValidityStatus.FAILED,
        -> tokens.likeActiveText.copy(alpha = 0.14f)
        else -> tokens.surfaceHigh
    }
    val badgeFg = when (sessionValidity) {
        SessionValidityStatus.ONLINE -> tokens.accent
        SessionValidityStatus.EXPIRED,
        SessionValidityStatus.FAILED,
        -> tokens.likeActiveText
        else -> tokens.textSecondary
    }
    val checking = sessionValidity == SessionValidityStatus.CHECKING

    RippoSectionGroup(
        title = "当前账号",
        modifier = Modifier
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("account_current_card"),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RippoAvatar(
                    screenName = account.screenName,
                    avatarUrl = account.avatarUrl,
                    size = 52.dp,
                    modifier = Modifier.testTag("account_current_avatar"),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = account.screenName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = accountStatusBadgeText(sessionValidity),
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(badgeBg)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .testTag("account_session_status"),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "UID ${account.uid}",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = sessionValidityDetail(sessionValidity),
                style = MaterialTheme.typography.labelSmall,
                color = if (sessionValidity == SessionValidityStatus.EXPIRED ||
                    sessionValidity == SessionValidityStatus.FAILED
                ) {
                    tokens.likeActiveText
                } else {
                    tokens.textSecondary
                },
                modifier = Modifier.testTag("account_session_detail"),
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onVerifyAndRefresh,
                    enabled = !checking && !busy,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.8.dp, tokens.outline),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("account_verify_current"),
                ) {
                    Text(
                        text = if (checking) "检测中…" else "检测并刷新",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (!checking && !busy) tokens.textPrimary else tokens.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onRequestLogout,
                    enabled = !busy,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.8.dp, tokens.likeActiveText.copy(alpha = 0.55f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("account_logout_current"),
                ) {
                    Text(
                        text = "退出当前账号",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (!busy) tokens.likeActiveText else tokens.textTertiary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountRow(
    account: AccountSettingsItem,
    isRemoving: Boolean,
    busy: Boolean,
    onSwitch: () -> Unit,
    onReauth: () -> Unit,
    onRequestRemove: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !account.isActive && !busy, onClick = onSwitch)
            .testTag("account_row_${account.uid}")
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
    ) {
        RippoAvatar(
            screenName = account.screenName,
            avatarUrl = account.avatarUrl,
            size = 40.dp,
            modifier = Modifier.testTag("account_avatar_${account.uid}"),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = account.screenName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (account.isActive) FontWeight.SemiBold else FontWeight.Normal,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("account_name_${account.uid}"),
                )
                if (account.isActive) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "当前使用",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(tokens.accentSoft)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                            .testTag("account_active_badge_${account.uid}"),
                    )
                }
            }
            Text(
                text = if (isRemoving) "移除中…" else "UID ${account.uid}",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("account_uid_${account.uid}"),
            )
        }
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                enabled = !busy,
                modifier = Modifier.testTag("account_more_${account.uid}"),
            ) {
                Icon(
                    imageVector = RippoIcons.MoreHoriz,
                    contentDescription = "管理账号 ${account.screenName}",
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = tokens.cardSurface,
            ) {
                if (!account.isActive) {
                    DropdownMenuItem(
                        text = { Text("切换为此账号", color = tokens.textPrimary) },
                        onClick = {
                            menuExpanded = false
                            onSwitch()
                        },
                        modifier = Modifier.testTag("account_menu_switch_${account.uid}"),
                    )
                }
                DropdownMenuItem(
                    text = { Text("重新登录 / 刷新授权", color = tokens.textPrimary) },
                    onClick = {
                        menuExpanded = false
                        onReauth()
                    },
                    modifier = Modifier.testTag("account_menu_reauth_${account.uid}"),
                )
                DropdownMenuItem(
                    text = { Text("移除该账号", color = tokens.likeActiveText) },
                    onClick = {
                        menuExpanded = false
                        onRequestRemove()
                    },
                    modifier = Modifier.testTag("account_menu_remove_${account.uid}"),
                )
            }
        }
    }
}

@Composable
private fun AccountImportCookieRow(onClick: () -> Unit) {
    RippoNavRow(
        title = "手动导入 Cookie",
        subtitle = "追加导入，不覆盖已有账号",
        icon = RippoIcons.ShieldKey,
        iconContentDescription = "手动导入 Cookie",
        value = "导入",
        onClick = onClick,
        modifier = Modifier.testTag("account_add_cookie_row"),
    )
}

@Composable
private fun AccountSecurityNoteSection() {
    val tokens = LocalRippoThemeTokens.current
    RippoSectionGroup(
        title = "安全说明",
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = "凭据本机加密存储",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
                modifier = Modifier.testTag("account_security_title"),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "登录凭据（Cookie）仅保存在本机加密存储中，不会上传到任何第三方服务器。",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary,
                modifier = Modifier.testTag("account_security_note"),
            )
        }
    }
}

@Composable
private fun AccountErrorBar(message: String, onDismiss: () -> Unit) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(tokens.surfaceHigh)
            .clickable(onClick = onDismiss)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("account_error_message"),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.likeActiveText,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "知道了",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.accent,
        )
    }
}
