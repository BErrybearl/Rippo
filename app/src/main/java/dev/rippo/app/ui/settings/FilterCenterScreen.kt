package dev.rippo.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoNavRow
import dev.rippo.app.core.designsystem.RippoSectionDivider
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.core.designsystem.RippoToggleRow
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoDensity
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.FilterScope
import dev.rippo.app.domain.model.KeywordRule
import dev.rippo.app.domain.model.MutedUser

const val WEIBO_OFFICIAL_PRIVACY_URL = "https://m.weibo.cn/setting/privacy"
const val WEIBO_OFFICIAL_BLACKLIST_URL = "https://m.weibo.cn/setting/blacklist"

private enum class FilterDialogType {
    NONE, KEYWORD, USER, TOPIC, SOURCE
}

/**
 * 4-dimension Content Filter & Block Center, rebuilt on the Rippo design system
 * (RippoSectionGroup + RippoSettingsRows):
 * 1) Purity switches (ads / hot search / recommendations)
 * 2) Keywords with POST / REPOST / COMMENT scope
 * 3) Muted users
 * 4) Muted topics & source tails
 * + JSON Export / Import backup actions.
 */
@Composable
fun FilterCenterScreen(
    filterConfig: FilterConfig,
    onHideAdsChange: (Boolean) -> Unit,
    onHideHotSearchChange: (Boolean) -> Unit,
    onHideRecommendationsChange: (Boolean) -> Unit,
    onAddKeyword: (KeywordRule) -> Unit,
    onToggleKeyword: (String, Boolean) -> Unit,
    onRemoveKeyword: (String) -> Unit,
    onAddMutedUser: (MutedUser) -> Unit,
    onToggleMutedUser: (String, Boolean) -> Unit,
    onRemoveMutedUser: (String) -> Unit,
    onAddMutedTopic: (String) -> Unit,
    onRemoveMutedTopic: (String) -> Unit,
    onAddMutedSource: (String) -> Unit,
    onRemoveMutedSource: (String) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenPrivacyUrl: (String, String) -> Unit = { _, _ -> },
) {
    var activeDialog by remember { mutableStateOf(FilterDialogType.NONE) }

    SettingsScaffold(
        title = "内容过滤与屏蔽",
        onBack = onBack,
        modifier = modifier
    ) { padding ->
        SettingsLazyColumn(
            contentPadding = padding,
            testTag = "filter_center_list"
        ) {
            item(key = "filter_purity_group") {
                RippoSectionGroup(
                    title = "纯净总开关",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    RippoToggleRow(
                        title = "隐藏信息流广告与推广",
                        subtitle = "自动过滤微博信息流中的商业广告、推广卡片与营销干扰内容",
                        checked = filterConfig.hideAds,
                        onCheckedChange = onHideAdsChange,
                        switchTestTag = "filter_hide_ads",
                    )
                    RippoSectionDivider()
                    RippoToggleRow(
                        title = "隐藏热搜板块",
                        subtitle = "在发现页隐藏整个热搜榜板块（与「去推广」单条推广过滤互不影响）",
                        checked = filterConfig.hideHotSearch,
                        onCheckedChange = onHideHotSearchChange,
                        switchTestTag = "filter_hide_hot_search",
                    )
                    RippoSectionDivider()
                    RippoToggleRow(
                        title = "隐藏推荐流与热门推荐卡片",
                        subtitle = "过滤信息流中标题带「推荐」「热门」的推荐卡片，不再当空壳开关",
                        checked = filterConfig.hideRecommendations,
                        onCheckedChange = onHideRecommendationsChange,
                        switchTestTag = "filter_hide_recommendations",
                    )
                }
            }

            item(key = "filter_keyword_group") {
                RippoSectionGroup(
                    title = "关键词屏蔽 (${filterConfig.keywords.size})",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    if (filterConfig.keywords.isEmpty()) {
                        FilterEmptyHint("暂无屏蔽关键词，点击下方「添加关键词」")
                    }
                    filterConfig.keywords.forEachIndexed { index, rule ->
                        if (index > 0) RippoSectionDivider()
                        FilterToggleRuleRow(
                            title = rule.text,
                            subtitle = "作用域：${rule.scopes.toChineseLabel()}",
                            checked = rule.enabled,
                            onCheckedChange = { onToggleKeyword(rule.text, it) },
                            switchTestTag = "toggle_keyword_${rule.text}",
                            removeTestTag = "remove_keyword_${rule.text}",
                            removeContentDescription = "删除关键词",
                            onRemove = { onRemoveKeyword(rule.text) },
                        )
                    }
                    RippoSectionDivider()
                    RippoNavRow(
                        title = "添加关键词",
                        onClick = { activeDialog = FilterDialogType.KEYWORD },
                        modifier = Modifier.testTag("btn_add_keyword"),
                    )
                }
            }

            item(key = "filter_user_group") {
                RippoSectionGroup(
                    title = "屏蔽用户 (${filterConfig.mutedUsers.size})",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    if (filterConfig.mutedUsers.isEmpty()) {
                        FilterEmptyHint("本地静音指定博主，不会触发对方拉黑感知")
                    }
                    filterConfig.mutedUsers.forEachIndexed { index, user ->
                        if (index > 0) RippoSectionDivider()
                        FilterToggleRuleRow(
                            title = user.name,
                            subtitle = "UID: ${user.uid}",
                            checked = user.enabled,
                            onCheckedChange = { onToggleMutedUser(user.uid, it) },
                            switchTestTag = "toggle_user_${user.uid}",
                            removeTestTag = "remove_user_${user.uid}",
                            removeContentDescription = "移除屏蔽用户",
                            onRemove = { onRemoveMutedUser(user.uid) },
                        )
                    }
                    RippoSectionDivider()
                    RippoNavRow(
                        title = "添加用户",
                        onClick = { activeDialog = FilterDialogType.USER },
                        modifier = Modifier.testTag("btn_add_user"),
                    )
                }
            }

            item(key = "filter_topic_group") {
                RippoSectionGroup(
                    title = "屏蔽话题 (${filterConfig.mutedTopics.size})",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    if (filterConfig.mutedTopics.isEmpty()) {
                        FilterEmptyHint("包含指定 #话题# 的微博将在时间线自动隐藏")
                    }
                    filterConfig.mutedTopics.forEachIndexed { index, topic ->
                        if (index > 0) RippoSectionDivider()
                        FilterRemovableRow(
                            label = topic,
                            deleteTag = "remove_topic_$topic",
                            onDelete = { onRemoveMutedTopic(topic) },
                        )
                    }
                    RippoSectionDivider()
                    RippoNavRow(
                        title = "添加话题",
                        onClick = { activeDialog = FilterDialogType.TOPIC },
                        modifier = Modifier.testTag("btn_add_topic"),
                    )
                }
            }

            item(key = "filter_source_group") {
                RippoSectionGroup(
                    title = "来源小尾巴屏蔽 (${filterConfig.mutedSources.size})",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    if (filterConfig.mutedSources.isEmpty()) {
                        FilterEmptyHint("按发布客户端或设备来源关键词过滤（如某些营销工具尾巴）")
                    }
                    filterConfig.mutedSources.forEachIndexed { index, source ->
                        if (index > 0) RippoSectionDivider()
                        FilterRemovableRow(
                            label = source,
                            deleteTag = "remove_source_$source",
                            onDelete = { onRemoveMutedSource(source) },
                        )
                    }
                    RippoSectionDivider()
                    RippoNavRow(
                        title = "添加来源",
                        onClick = { activeDialog = FilterDialogType.SOURCE },
                        modifier = Modifier.testTag("btn_add_source"),
                    )
                }
            }

            item(key = "filter_backup_group") {
                RippoSectionGroup(
                    title = "规则与设置备份 (JSON)",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    RippoNavRow(
                        title = "导出 JSON",
                        value = "导出",
                        onClick = onExportJson,
                        modifier = Modifier.testTag("btn_export_json"),
                    )
                    RippoSectionDivider()
                    RippoNavRow(
                        title = "导入 JSON",
                        value = "导入",
                        onClick = onImportJson,
                        modifier = Modifier.testTag("btn_import_json"),
                    )
                }
            }

            item(key = "filter_official_privacy_group") {
                RippoSectionGroup(
                    title = "官方隐私与黑名单（只读快捷入口）",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    FilterEmptyHint("通过只读内置网页访问官方隐私与黑名单（需官方网页登录）；日常仍推荐上方本地屏蔽规则。")
                    RippoSectionDivider()
                    RippoNavRow(
                        title = "官方隐私设置",
                        subtitle = "m.weibo.cn · 只读快捷入口",
                        value = "打开",
                        onClick = { onOpenPrivacyUrl("官方隐私设置", WEIBO_OFFICIAL_PRIVACY_URL) },
                        modifier = Modifier.testTag("row_official_privacy_settings"),
                    )
                    RippoSectionDivider()
                    RippoNavRow(
                        title = "官方黑名单",
                        subtitle = "m.weibo.cn · 只读快捷入口",
                        value = "打开",
                        onClick = { onOpenPrivacyUrl("官方黑名单", WEIBO_OFFICIAL_BLACKLIST_URL) },
                        modifier = Modifier.testTag("row_official_blacklist"),
                    )
                }
            }
        }
    }

    when (activeDialog) {
        FilterDialogType.KEYWORD -> AddKeywordDialog(
            onDismiss = { activeDialog = FilterDialogType.NONE },
            onConfirm = { rule ->
                onAddKeyword(rule)
                activeDialog = FilterDialogType.NONE
            }
        )
        FilterDialogType.USER -> AddMutedUserDialog(
            onDismiss = { activeDialog = FilterDialogType.NONE },
            onConfirm = { user ->
                onAddMutedUser(user)
                activeDialog = FilterDialogType.NONE
            }
        )
        FilterDialogType.TOPIC -> SimpleTextInputDialog(
            title = "添加屏蔽话题",
            label = "话题名称",
            placeholder = "例如：#某话题#",
            onDismiss = { activeDialog = FilterDialogType.NONE },
            onConfirm = { topic ->
                onAddMutedTopic(topic)
                activeDialog = FilterDialogType.NONE
            }
        )
        FilterDialogType.SOURCE -> SimpleTextInputDialog(
            title = "添加来源小尾巴屏蔽",
            label = "来源关键词",
            placeholder = "例如：微博视频号",
            onDismiss = { activeDialog = FilterDialogType.NONE },
            onConfirm = { source ->
                onAddMutedSource(source)
                activeDialog = FilterDialogType.NONE
            }
        )
        FilterDialogType.NONE -> Unit
    }
}

@Composable
private fun FilterEmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = LocalRippoThemeTokens.current.textSecondary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

/**
 * 带开关的过滤规则行：RippoToggleRow 统一 52dp 高度与开关语义，
 * 右侧追加删除按钮（保留原 remove_* testTag）。
 */
@Composable
private fun FilterToggleRuleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTestTag: String,
    removeTestTag: String,
    removeContentDescription: String,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RippoToggleRow(
            title = title,
            subtitle = subtitle,
            checked = checked,
            onCheckedChange = onCheckedChange,
            switchTestTag = switchTestTag,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onRemove,
            modifier = Modifier
                .padding(end = 4.dp)
                .testTag(removeTestTag),
        ) {
            Icon(
                imageVector = RippoIcons.Close,
                contentDescription = removeContentDescription,
                tint = LocalRippoThemeTokens.current.textTertiary,
            )
        }
    }
}

/** 可删除的只读规则行（话题 / 来源小尾巴），52dp 单行高度。 */
@Composable
private fun FilterRemovableRow(
    label: String,
    deleteTag: String,
    onDelete: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = LocalRippoDensity.current.settingsRowHeight)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textPrimary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(
            onClick = onDelete,
            modifier = Modifier.testTag(deleteTag),
        ) {
            Icon(
                imageVector = RippoIcons.Close,
                contentDescription = "删除",
                tint = tokens.textTertiary,
            )
        }
    }
}

@Composable
private fun AddKeywordDialog(
    onDismiss: () -> Unit,
    onConfirm: (KeywordRule) -> Unit
) {
    var keyword by remember { mutableStateOf("") }
    var scopes by remember {
        mutableStateOf(setOf(FilterScope.POST, FilterScope.REPOST, FilterScope.COMMENT))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加屏蔽关键词", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    label = { Text("关键词") },
                    placeholder = { Text("输入需要屏蔽的词语") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_keyword_input")
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "生效范围（至少选一项）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterScope.entries.forEach { scope ->
                        val selected = scope in scopes
                        FilterChip(
                            selected = selected,
                            onClick = {
                                scopes = if (selected && scopes.size > 1) {
                                    scopes - scope
                                } else {
                                    scopes + scope
                                }
                            },
                            label = { Text(scope.chineseName()) },
                            modifier = Modifier.testTag("scope_chip_${scope.name}")
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = keyword.trim()
                    if (trimmed.isNotEmpty() && scopes.isNotEmpty()) {
                        onConfirm(KeywordRule(text = trimmed, scopes = scopes, enabled = true))
                    }
                },
                enabled = keyword.trim().isNotEmpty() && scopes.isNotEmpty(),
                modifier = Modifier.testTag("dialog_keyword_confirm")
            ) {
                Text("添加")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun AddMutedUserDialog(
    onDismiss: () -> Unit,
    onConfirm: (MutedUser) -> Unit
) {
    var uid by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加屏蔽用户", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = uid,
                    onValueChange = { uid = it },
                    label = { Text("用户 UID") },
                    placeholder = { Text("例如：123456789") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_user_uid_input")
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("用户昵称") },
                    placeholder = { Text("输入便于识别的昵称") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_user_name_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val cleanUid = uid.trim()
                    val cleanName = name.trim().ifEmpty { cleanUid }
                    if (cleanUid.isNotEmpty()) {
                        onConfirm(MutedUser(uid = cleanUid, name = cleanName, enabled = true))
                    }
                },
                enabled = uid.trim().isNotEmpty(),
                modifier = Modifier.testTag("dialog_user_confirm")
            ) {
                Text("添加")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

private fun FilterScope.chineseName(): String = when (this) {
    FilterScope.POST -> "正文"
    FilterScope.REPOST -> "转发"
    FilterScope.COMMENT -> "评论"
}

private fun Set<FilterScope>.toChineseLabel(): String =
    FilterScope.entries.filter { it in this }.joinToString(" / ") { it.chineseName() }
