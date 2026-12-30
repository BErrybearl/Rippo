package dev.rippo.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rippo.app.core.designsystem.RippoSectionDivider
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens

import kotlinx.coroutines.delay

/** 实时回调（若调用方提供）的合并防抖时长，避免连续点按触发 DataStore 写入风暴。 */
internal const val DRAWER_MENU_PERSIST_DEBOUNCE_MS = 120L

/**
 * 侧栏排序页的乐观本地状态（单调 revision + 脏标记）：
 * - 上移/下移/显隐/恢复默认在单帧内同步更新本地状态，零回弹；
 * - 外部 DataStore 延迟回显旧值时，若本地存在未确认编辑则直接忽略，绝不闪回；
 * - 外部回显与当前本地值一致时自动清除脏标记；
 * - 排序按稳定 id 查找当前下标，连点不会因捕获过期 index 而错位交换。
 */
@Stable
internal class DrawerMenuCustomizeState(
    initialOrder: List<String>,
    initialHidden: List<String>,
) {
    var workingOrder by mutableStateOf(normalizeDrawerMenuOrder(initialOrder))
        private set

    var hiddenIds by mutableStateOf(normalizeDrawerMenuHidden(initialHidden).toSet())
        private set

    var orderRevision by mutableLongStateOf(0L)
        private set

    var hiddenRevision by mutableLongStateOf(0L)
        private set

    private var orderDirty by mutableStateOf(false)
    private var hiddenDirty by mutableStateOf(false)

    val isOrderDirty: Boolean get() = orderDirty
    val isHiddenDirty: Boolean get() = hiddenDirty

    fun syncFromExternal(order: List<String>, hidden: List<String>) {
        val normalizedOrder = normalizeDrawerMenuOrder(order)
        if (!orderDirty) {
            if (normalizedOrder != workingOrder) {
                workingOrder = normalizedOrder
            }
        } else if (normalizedOrder == workingOrder) {
            orderDirty = false
        }

        val normalizedHidden = normalizeDrawerMenuHidden(hidden).toSet()
        if (!hiddenDirty) {
            if (normalizedHidden != hiddenIds) {
                hiddenIds = normalizedHidden
            }
        } else if (normalizedHidden == hiddenIds) {
            hiddenDirty = false
        }
    }

    fun moveById(id: String, delta: Int) {
        val next = moveDrawerMenuEntryById(workingOrder, id, delta)
        if (next == workingOrder) return
        workingOrder = next
        orderDirty = true
        orderRevision++
    }

    fun setVisible(id: String, visible: Boolean) {
        val entry = DRAWER_MENU_ENTRY_BY_ID[id] ?: return
        if (entry.locked) return
        val next = if (visible) hiddenIds - id else hiddenIds + id
        if (next == hiddenIds) return
        hiddenIds = next
        hiddenDirty = true
        hiddenRevision++
    }

    fun resetToDefault() {
        val defaultOrder = normalizeDrawerMenuOrder(emptyList())
        if (workingOrder != defaultOrder) {
            workingOrder = defaultOrder
            orderDirty = true
            orderRevision++
        }
        if (hiddenIds.isNotEmpty()) {
            hiddenIds = emptySet()
            hiddenDirty = true
            hiddenRevision++
        }
    }

    fun canonicalHiddenList(): List<String> =
        normalizeDrawerMenuHidden(workingOrder.filter { it in hiddenIds })
}

/**
 * 侧栏菜单调整页（Cobo 式三段排序布局：实时预览 → 排序与显隐 → 快捷操作）：
 * - 顶部实时菜单预览卡随上移/下移与显隐开关即时更新；
 * - 中段提供顺序调整（上移/下移）与非锁定项 Switch 显隐；
 * - 底部提供「恢复默认排序」快捷操作；
 * - 点右上「保存」把完整顺序与隐藏 id 列表交回调用方持久化；
 * - 可选 [onOrderChange] / [onHiddenIdsChange] 在编辑防抖后异步回写，不阻塞/不回弹本地 UI。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DrawerMenuCustomizeScreen(
    order: List<String> = emptyList(),
    hidden: List<String> = emptyList(),
    onBack: () -> Unit = {},
    onSave: (List<String>, List<String>) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    onOrderChange: ((List<String>) -> Unit)? = null,
    onHiddenIdsChange: ((List<String>) -> Unit)? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val listState = rememberLazyListState()
    val editorState = remember { DrawerMenuCustomizeState(order, hidden) }
    LaunchedEffect(order, hidden) {
        editorState.syncFromExternal(order, hidden)
    }

    LaunchedEffect(editorState.orderRevision, onOrderChange) {
        val callback = onOrderChange ?: return@LaunchedEffect
        if (editorState.orderRevision == 0L) return@LaunchedEffect
        delay(DRAWER_MENU_PERSIST_DEBOUNCE_MS)
        callback(editorState.workingOrder)
    }

    LaunchedEffect(editorState.hiddenRevision, onHiddenIdsChange) {
        val callback = onHiddenIdsChange ?: return@LaunchedEffect
        if (editorState.hiddenRevision == 0L) return@LaunchedEffect
        delay(DRAWER_MENU_PERSIST_DEBOUNCE_MS)
        callback(editorState.canonicalHiddenList())
    }

    val workingOrder = editorState.workingOrder
    val hiddenIds = editorState.hiddenIds
    val visibleEntries = remember(workingOrder, hiddenIds) {
        workingOrder.mapNotNull { id ->
            val entry = DRAWER_MENU_ENTRY_BY_ID[id] ?: return@mapNotNull null
            if (entry.locked || id !in hiddenIds) entry else null
        }
    }

    val onToggleVisible = remember(editorState) {
        { id: String, checked: Boolean -> editorState.setVisible(id, checked) }
    }
    val onMoveUp = remember(editorState) {
        { id: String -> editorState.moveById(id, -1) }
    }
    val onMoveDown = remember(editorState) {
        { id: String -> editorState.moveById(id, 1) }
    }
    val onReset = remember(editorState) {
        { editorState.resetToDefault() }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvas)
            .testTag("drawer_customize_screen")
    ) {
        RippoTopBar(
            title = "侧栏菜单调整",
            applyStatusBarInsets = true,
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("drawer_customize_back")
                ) {
                    Icon(RippoIcons.ArrowBack, contentDescription = "返回")
                }
            },
            actions = {
                TextButton(
                    onClick = { onSave(editorState.workingOrder, editorState.canonicalHiddenList()) },
                    modifier = Modifier.testTag("drawer_customize_save")
                ) {
                    Text("保存", fontWeight = FontWeight.SemiBold)
                }
            },
        )
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("drawer_customize_list"),
            contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "live_preview") {
                DrawerMenuLivePreviewSection(visibleEntries = visibleEntries)
            }

            item(key = "sort_and_visibility") {
                RippoSectionGroup(
                    title = "菜单排序与显隐",
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    workingOrder.forEachIndexed { index, id ->
                        val entry = DRAWER_MENU_ENTRY_BY_ID[id] ?: return@forEachIndexed
                        key(id) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (index > 0) {
                                    key("divider") {
                                        RippoSectionDivider(indentStart = 16.dp)
                                    }
                                }
                                key("row") {
                                    DrawerMenuSortRow(
                                        entry = entry,
                                        shown = id !in hiddenIds,
                                        canMoveUp = index > 0,
                                        canMoveDown = index < workingOrder.lastIndex,
                                        onToggleVisible = onToggleVisible,
                                        onMoveUp = onMoveUp,
                                        onMoveDown = onMoveDown,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "quick_actions") {
                DrawerMenuQuickActionsSection(onReset = onReset)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DrawerMenuLivePreviewSection(
    visibleEntries: List<DrawerMenuEntry>,
) {
    val tokens = LocalRippoThemeTokens.current
    RippoSectionGroup(
        title = "实时菜单预览",
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .testTag("drawer_customize_live_preview"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                visibleEntries.forEach { entry ->
                    key(entry.id) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(tokens.surfaceHigh)
                                .border(0.5.dp, tokens.hairline, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                                .testTag("drawer_customize_preview_chip_${entry.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = entry.icon,
                                contentDescription = null,
                                tint = tokens.textSecondary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = tokens.textPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Text(
                text = "当前显示 ${visibleEntries.size} / ${DrawerMenuEntry.entries.size} 项 · 调整后即时生效于上方预览",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textTertiary,
            )
        }
    }
}

@Composable
private fun DrawerMenuSortRow(
    entry: DrawerMenuEntry,
    shown: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggleVisible: (String, Boolean) -> Unit,
    onMoveUp: (String) -> Unit,
    onMoveDown: (String) -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val id = entry.id
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
            .testTag("drawer_customize_row_$id")
    ) {
        Icon(
            imageVector = RippoIcons.Menu,
            contentDescription = "排序项",
            tint = tokens.textTertiary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = entry.title,
            fontSize = 15.sp,
            color = if (entry.locked || shown) tokens.textPrimary else tokens.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (entry.locked) {
            Text(
                text = "锁定",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textTertiary,
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .testTag("drawer_customize_locked_$id")
            )
        } else {
            Switch(
                checked = shown,
                onCheckedChange = { checked -> onToggleVisible(id, checked) },
                modifier = Modifier.testTag("drawer_customize_toggle_$id")
            )
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(enabled = canMoveUp) { onMoveUp(id) }
                .testTag("drawer_customize_up_$id"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "↑",
                color = if (canMoveUp) tokens.textSecondary else tokens.textTertiary.copy(alpha = 0.4f),
            )
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(enabled = canMoveDown) { onMoveDown(id) }
                .testTag("drawer_customize_down_$id"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "↓",
                color = if (canMoveDown) tokens.textSecondary else tokens.textTertiary.copy(alpha = 0.4f),
            )
        }
    }
}

@Composable
private fun DrawerMenuQuickActionsSection(
    onReset: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    RippoSectionGroup(
        title = "快捷操作",
        modifier = Modifier.padding(horizontal = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .semantics { role = Role.Button }
                .clickable(onClick = onReset)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("drawer_customize_reset"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = RippoIcons.Refresh,
                contentDescription = null,
                tint = tokens.textSecondary,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "恢复默认排序",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textPrimary,
                )
                Text(
                    text = "恢复全部 ${DrawerMenuEntry.entries.size} 项菜单的默认顺序并全部显示",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
