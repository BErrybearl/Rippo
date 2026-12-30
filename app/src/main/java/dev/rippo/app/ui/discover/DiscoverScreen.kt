package dev.rippo.app.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoShimmerBlock
import dev.rippo.app.core.designsystem.RippoShimmerListSkeleton
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.designsystem.rippoSkeletonTitleFraction
import dev.rippo.app.core.designsystem.rememberRippoShimmerProgress
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import java.util.Locale

/** P1-3b：发现页首帧骨架行数（约 8-10 行，轻量不刷屏）。 */
const val DISCOVER_HOT_SKELETON_ROWS = 10
const val DISCOVER_SUPER_TOPIC_SKELETON_ROWS = 6

/** 发现页子标签 */
enum class DiscoverTab(val label: String) {
    HOT_SEARCH("热搜榜"),
    SUPER_TOPICS("我的超话")
}

/** 热搜条目 */
data class HotSearchItem(
    val rank: Int,
    val title: String,
    val heatText: String = "",
    val badge: String = "",
    val isPromoted: Boolean = false
)

/** 超话条目 */
data class SuperTopicItem(
    val id: String,
    val name: String,
    val level: Int = 1,
    val memberCountText: String = "",
    val isCheckedIn: Boolean = false
)

/** 发现页不可变状态 */
data class DiscoverUiState(
    val searchQuery: String = "",
    val selectedTab: DiscoverTab = DiscoverTab.HOT_SEARCH,
    val hotSearches: List<HotSearchItem> = emptyList(),
    /** 纯净默认：默认隐藏带「荐」的商业推广热搜，用户仍可从榜单底部恢复显示。 */
    val hidePromoted: Boolean = true,
    val hideHotSearch: Boolean = false,
    val superTopics: List<SuperTopicItem> = emptyList(),
    val isRefreshing: Boolean = false,
    /** §W5D-2「隐藏热门板块」：为 true 时隐藏热搜标签/面板并直达超话。 */
    val hideHotBlock: Boolean = false,
    /** §W5E-3「记录热搜查看历史」开关。 */
    val recordHotSearchHistory: Boolean = true,
    /** §W5E-3 最近点击过的热搜记录（最新在前）。 */
    val hotSearchHistory: List<String> = emptyList(),
    /** P1-3b：首帧/刷新加载中；无缓存时展示扫光骨架，加载结束或失败后回 false。 */
    val isLoading: Boolean = false,
)

/** 发现页交互回调 */
data class DiscoverCallbacks(
    val onSearchQueryChange: (String) -> Unit = {},
    val onSearchSubmit: (String) -> Unit = {},
    val onSelectTab: (DiscoverTab) -> Unit = {},
    val onToggleHidePromoted: (Boolean) -> Unit = {},
    val onHotSearchClick: (HotSearchItem) -> Unit = {},
    val onSuperTopicClick: (SuperTopicItem) -> Unit = {},
    val onCheckInSuperTopic: (String) -> Unit = {},
    val onRefresh: () -> Unit = {}
)

/**
 * P1-3b：热搜榜骨架显隐（纯函数便于单测）。
 * 加载中且无任何热搜数据时显示；已有缓存数据时不显示（切 tab 不闪骨架），
 * 加载完成/失败后 isLoading=false 自然消失；已隐藏热搜板块时显示既有隐藏提示、不显示骨架。
 */
fun shouldShowHotSearchSkeleton(
    isLoading: Boolean,
    hotSearches: List<HotSearchItem>,
    hideHotSearch: Boolean,
): Boolean = isLoading && hotSearches.isEmpty() && !hideHotSearch

/** P1-3b：我的超话骨架显隐（纯函数便于单测）：加载中且无超话数据时显示。 */
fun shouldShowSuperTopicSkeleton(
    isLoading: Boolean,
    superTopics: List<SuperTopicItem>,
): Boolean = isLoading && superTopics.isEmpty()

/**
 * 把服务端原始热度（`2217000`、`221.7万`、`120万`）收敛成易读文案：
 * `221.7万`、`1.2亿`，不足一万保持整数；已经是不可解析的文字（如「荐」）原样返回。
 * 纯函数便于 JVM 单测固定断言。
 */
fun formatHotSearchHeat(raw: String): String {
    val text = raw.trim()
    if (text.isEmpty()) return ""
    val unitMultiplier = when {
        text.endsWith("亿") -> 100_000_000.0
        text.endsWith("万") -> 10_000.0
        else -> null
    }
    val numberText = if (unitMultiplier != null) text.dropLast(1).trim() else text
    val parsed = numberText.toDoubleOrNull() ?: return text
    if (!parsed.isFinite() || parsed < 0) return text
    val total = parsed * (unitMultiplier ?: 1.0)
    return when {
        total >= 100_000_000.0 -> "${formatOneDecimal(total / 100_000_000.0)}亿"
        total >= 10_000.0 -> "${formatOneDecimal(total / 10_000.0)}万"
        else -> formatOneDecimal(total)
    }
}

private fun formatOneDecimal(value: Double): String {
    val rounded = kotlin.math.round(value * 10.0) / 10.0
    return if (rounded == rounded.toLong().toDouble()) {
        rounded.toLong().toString()
    } else {
        String.format(Locale.US, "%.1f", rounded)
    }
}

/**
 * 发现页：统一 RippoTopBar（「发现」）+ 38dp 全圆 inset 胶囊搜索栏 + 38dp 标签行
 * + 热搜榜/超话列表。推广热搜默认隐藏，「去推广」胶囊仅在关闭过滤时出现，
 * 被隐藏的推广条目改由榜单底部的低调恢复入口重新显示。所有卡片色走主题 token，AMOLED 下不出现灰底或 M3 紫。
 * 支持下拉刷新（PullToRefreshBox）与底栏激活重击回顶（scrollToTopTrigger）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(
    state: DiscoverUiState,
    callbacks: DiscoverCallbacks = DiscoverCallbacks(),
    modifier: Modifier = Modifier,
    scrollToTopTrigger: Int = 0,
    /** §W5D-2「隐藏热门板块」：true 时隐藏热搜标签与面板，直接展示超话或空提示。 */
    hideHotBlock: Boolean = state.hideHotBlock,
    /** §W5E-3「记录热搜查看历史」开关。 */
    recordHotSearchHistory: Boolean = state.recordHotSearchHistory,
    /** §W5E-3 最近热搜记录列表（非空时在热搜榜顶部展示可清空芯片条）。 */
    hotSearchHistory: List<String> = state.hotSearchHistory,
    /** §W5E-3 点击热搜条目且开启记录时回调。 */
    onRecordHotSearchItem: (String) -> Unit = {},
    /** §W5E-3 清空最近热搜记录回调。 */
    onClearHotSearchHistory: () -> Unit = {},
    applyStatusBarInsets: Boolean = false,
    onOpenDrawer: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    /** P1-3b：是否启用骨架扫光动效；false 或系统动画缩放为 0 时渲染静态中性占位条。 */
    motionEnabled: Boolean = true,
    /** 加载失败文案：非空且非加载中、列表为空时展示错误重试卡，避免误导性「暂无热搜」。 */
    errorMessage: String? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val effectiveHideHotBlock = hideHotBlock || state.hideHotBlock
    val effectiveTab = if (effectiveHideHotBlock) DiscoverTab.SUPER_TOPICS else state.selectedTab
    val effectiveRecordHistory = recordHotSearchHistory && state.recordHotSearchHistory
    val effectiveHistory = if (hotSearchHistory.isNotEmpty()) hotSearchHistory else state.hotSearchHistory
    val hotListState = rememberLazyListState()
    val superTopicListState = rememberLazyListState()
    var lastHandledScrollToTopTrigger by rememberSaveable { mutableIntStateOf(scrollToTopTrigger) }
    LaunchedEffect(scrollToTopTrigger, effectiveTab) {
        if (scrollToTopTrigger > lastHandledScrollToTopTrigger) {
            lastHandledScrollToTopTrigger = scrollToTopTrigger
            when (effectiveTab) {
                DiscoverTab.HOT_SEARCH -> if (!state.hideHotSearch && state.hotSearches.isNotEmpty()) {
                    hotListState.animateScrollToItem(0)
                }
                DiscoverTab.SUPER_TOPICS -> if (state.superTopics.isNotEmpty()) {
                    superTopicListState.animateScrollToItem(0)
                }
            }
        }
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvas)
    ) {
        RippoTopBar(
            title = "发现",
            applyStatusBarInsets = applyStatusBarInsets,
            modifier = Modifier.testTag("discover_top_bar"),
            navigationIcon = when {
                onOpenDrawer != null -> {
                    {
                        IconButton(
                            onClick = onOpenDrawer,
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("discover_drawer_button"),
                        ) {
                            Icon(
                                imageVector = RippoIcons.Menu,
                                contentDescription = "打开侧边栏",
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                onBack != null -> {
                    {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("discover_back_button"),
                        ) {
                            Icon(
                                imageVector = RippoIcons.ArrowBack,
                                contentDescription = "返回",
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                else -> null
            },
        )
        DiscoverSearchBar(
            query = state.searchQuery,
            onQueryChange = callbacks.onSearchQueryChange,
            onSubmit = { callbacks.onSearchSubmit(state.searchQuery) }
        )
        DiscoverTabRow(
            selectedTab = effectiveTab,
            hidePromoted = state.hidePromoted,
            hideHotBlock = effectiveHideHotBlock,
            onSelectTab = callbacks.onSelectTab,
            onToggleHidePromoted = callbacks.onToggleHidePromoted
        )

        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = callbacks.onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .testTag("discover_pull_to_refresh"),
        ) {
            when (effectiveTab) {
                DiscoverTab.HOT_SEARCH -> {
                    if (state.hideHotSearch) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "已隐藏热搜板块（可在「内容过滤与屏蔽」中重新开启）",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textSecondary,
                                modifier = Modifier.testTag("discover_hot_search_hidden"),
                            )
                        }
                    } else {
                        val visibleHot = if (state.hidePromoted) {
                            state.hotSearches.filterNot { it.isPromoted }
                        } else {
                            state.hotSearches
                        }
                        val showHotSkeleton = shouldShowHotSearchSkeleton(
                            isLoading = state.isLoading,
                            hotSearches = state.hotSearches,
                            hideHotSearch = state.hideHotSearch
                        )
                        LazyColumn(
                            state = hotListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("discover_hot_list"),
                            contentPadding = PaddingValues(bottom = 8.dp)
                        ) {
                            if (effectiveRecordHistory && effectiveHistory.isNotEmpty()) {
                                item(key = "discover_hot_history") {
                                    HotSearchHistoryStrip(
                                        history = effectiveHistory,
                                        onItemClick = { term ->
                                            callbacks.onSearchQueryChange(term)
                                            callbacks.onSearchSubmit(term)
                                            onRecordHotSearchItem(term)
                                        },
                                        onClear = onClearHotSearchHistory,
                                    )
                                }
                            }
                            if (showHotSkeleton) {
                                item(key = "discover_hot_skeleton") {
                                    DiscoverHotSearchSkeleton(
                                        motionEnabled = motionEnabled,
                                        modifier = Modifier.testTag("discover_hot_skeleton")
                                    )
                                }
                            } else if (!state.isLoading && visibleHot.isEmpty() && !errorMessage.isNullOrBlank()) {
                                item(key = "discover_hot_error") {
                                    RippoEmptyErrorState(
                                        kind = RippoEmptyErrorStateKind.ERROR,
                                        title = "热搜加载失败",
                                        message = errorMessage,
                                        onRetryClick = callbacks.onRefresh,
                                        modifier = Modifier
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                            .testTag("discover_error_hot")
                                    )
                                }
                            } else if (visibleHot.isEmpty()) {
                                item(key = "discover_hot_empty") {
                                    RippoEmptyErrorState(
                                        kind = RippoEmptyErrorStateKind.EMPTY,
                                        title = "暂无热搜",
                                        message = "稍后再来看看，或换个关键词搜索。",
                                        modifier = Modifier
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                            .testTag("discover_empty_hot")
                                    )
                                }
                            } else {
                                items(visibleHot, key = { "${it.rank}_${it.title}" }) { item ->
                                    HotSearchRow(
                                        item = item,
                                        onClick = {
                                            if (effectiveRecordHistory) {
                                                onRecordHotSearchItem(item.title)
                                            }
                                            callbacks.onHotSearchClick(item)
                                        }
                                    )
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = tokens.hairline
                                    )
                                }
                            }
                            // 默认隐藏推广后，恢复入口收进榜单底部（避免右上角营销感「去推广」按钮）。
                            // 生产态 ViewModel 会先过滤掉推广项，state.hotSearches 里没有可数项，
                            // 因此不能以「计数 > 0」作为渲染前提，否则真机永远无法恢复显示。
                            if (!showHotSkeleton && !state.isLoading &&
                                errorMessage.isNullOrBlank() && state.hidePromoted
                            ) {
                                val hiddenPromotedCount = state.hotSearches.count { it.isPromoted }
                                item(key = "discover_promoted_hidden_entry") {
                                    DiscoverPromotedHiddenEntry(
                                        hiddenCount = hiddenPromotedCount,
                                        onShowPromoted = { callbacks.onToggleHidePromoted(false) },
                                    )
                                }
                            }
                        }
                    }
                }

                DiscoverTab.SUPER_TOPICS -> {
                    val showSuperTopicSkeleton = shouldShowSuperTopicSkeleton(
                        isLoading = state.isLoading,
                        superTopics = state.superTopics
                    )
                    LazyColumn(
                        state = superTopicListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("discover_super_topic_list"),
                        contentPadding = PaddingValues(bottom = 8.dp)
                    ) {
                        if (showSuperTopicSkeleton) {
                            item(key = "discover_super_topic_skeleton") {
                                DiscoverSuperTopicSkeleton(
                                    motionEnabled = motionEnabled,
                                    modifier = Modifier.testTag("discover_super_topic_skeleton")
                                )
                            }
                        } else if (!state.isLoading && state.superTopics.isEmpty() && !errorMessage.isNullOrBlank()) {
                            item(key = "discover_super_topic_error") {
                                RippoEmptyErrorState(
                                    kind = RippoEmptyErrorStateKind.ERROR,
                                    title = "超话加载失败",
                                    message = errorMessage,
                                    onRetryClick = callbacks.onRefresh,
                                    modifier = Modifier
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                        .testTag("discover_error_super_topics")
                                )
                            }
                        } else if (state.superTopics.isEmpty()) {
                            item(key = "discover_super_topic_empty") {
                                RippoEmptyErrorState(
                                    kind = RippoEmptyErrorStateKind.EMPTY,
                                    title = if (effectiveHideHotBlock) "已隐藏热门板块" else "还没有关注的超话",
                                    message = if (effectiveHideHotBlock) {
                                        "当前暂无关注的超话，可在「布局样式」中重新显示热搜榜。"
                                    } else {
                                        "去发现超话，和同好一起聊。"
                                    },
                                    modifier = Modifier
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                        .testTag(
                                            if (effectiveHideHotBlock) {
                                                "discover_hot_block_hidden"
                                            } else {
                                                "discover_empty_super_topics"
                                            }
                                        )
                                )
                            }
                        } else {
                            items(state.superTopics, key = { it.id }) { topic ->
                                SuperTopicRow(
                                    topic = topic,
                                    onClick = { callbacks.onSuperTopicClick(topic) },
                                    onCheckIn = { callbacks.onCheckInSuperTopic(topic.id) }
                                )
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = tokens.hairline
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * P1-3b：热搜榜首帧骨架（10 行 rank + 标题 + 热度占位，中性色水平扫光）。
 */
@Composable
private fun DiscoverHotSearchSkeleton(
    modifier: Modifier = Modifier,
    motionEnabled: Boolean = true,
) {
    RippoShimmerListSkeleton(
        modifier = modifier,
        rows = DISCOVER_HOT_SKELETON_ROWS,
        showRank = true,
        showHeat = true,
        motionEnabled = motionEnabled,
    )
}

/**
 * P1-3b：我的超话首帧骨架（6 行：名称 + 副标题 + 签到按钮占位，中性色水平扫光）。
 */
@Composable
private fun DiscoverSuperTopicSkeleton(
    modifier: Modifier = Modifier,
    motionEnabled: Boolean = true,
) {
    val progress = rememberRippoShimmerProgress(motionEnabled = motionEnabled)
    Column(modifier = modifier.fillMaxWidth()) {
        repeat(DISCOVER_SUPER_TOPIC_SKELETON_ROWS) { index ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    RippoShimmerBlock(
                        modifier = Modifier
                            .fillMaxWidth(rippoSkeletonTitleFraction(index))
                            .height(15.dp),
                        progress = progress
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    RippoShimmerBlock(
                        modifier = Modifier
                            .width(72.dp)
                            .height(10.dp),
                        progress = progress
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                RippoShimmerBlock(
                    modifier = Modifier
                        .width(56.dp)
                        .height(32.dp),
                    cornerRadius = 16.dp,
                    progress = progress
                )
            }
        }
    }
}

@Composable
private fun HotSearchHistoryStrip(
    history: List<String>,
    onItemClick: (String) -> Unit,
    onClear: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 4.dp)
            .testTag("discover_hot_history_strip")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp)
        ) {
            Text(
                text = "最近热搜记录",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = tokens.textSecondary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "清空",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClear)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("discover_hot_history_clear")
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(history, key = { index, term -> "${index}_$term" }) { index, term ->
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .height(28.dp)
                        .clip(CircleShape)
                        .background(tokens.repostBlockBg)
                        .border(0.5.dp, tokens.hairline, CircleShape)
                        .clickable { onItemClick(term) }
                        .padding(horizontal = 10.dp)
                        .testTag("discover_hot_history_chip_$index")
                ) {
                    Text(
                        text = term,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = tokens.hairline,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun DiscoverSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit
) {
    val tokens = LocalRippoThemeTokens.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .height(38.dp)
            .testTag("discover_search_bar"),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .clip(CircleShape)
                .background(tokens.repostBlockBg)
                .padding(start = 12.dp, end = 5.dp)
                .testTag("discover_search_pill")
        ) {
            Icon(
                imageVector = RippoIcons.Search,
                contentDescription = null,
                tint = tokens.textTertiary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = tokens.textPrimary),
                cursorBrush = SolidColor(tokens.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier
                    .weight(1f)
                    .testTag("discover_search_input"),
                decorationBox = { innerTextField ->
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                text = "搜索微博、用户或话题",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        innerTextField()
                    }
                }
            )
            if (query.isNotEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .clickable { onQueryChange("") }
                        .testTag("discover_search_clear")
                ) {
                    Icon(
                        imageVector = RippoIcons.Close,
                        contentDescription = "清空",
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(4.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(28.dp)
                    .clip(CircleShape)
                    .background(tokens.accent)
                    .clickable(onClick = onSubmit)
                    .semantics { contentDescription = "搜索" }
                    .testTag("discover_search_submit")
                    .padding(horizontal = 12.dp)
            ) {
                Text(
                    text = "搜索",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun DiscoverTabRow(
    selectedTab: DiscoverTab,
    hidePromoted: Boolean,
    hideHotBlock: Boolean,
    onSelectTab: (DiscoverTab) -> Unit,
    onToggleHidePromoted: (Boolean) -> Unit
) {
    val tokens = LocalRippoThemeTokens.current
    val tabs = if (hideHotBlock) {
        listOf(DiscoverTab.SUPER_TOPICS)
    } else {
        DiscoverTab.entries
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .padding(horizontal = 12.dp)
            .testTag("discover_tab_row")
    ) {
        tabs.forEach { tab ->
            val selected = selectedTab == tab
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(30.dp)
                    .clip(CircleShape)
                    .background(if (selected) tokens.accentSoft else Color.Transparent)
                    .selectable(
                        selected = selected,
                        role = Role.Tab,
                        onClick = { onSelectTab(tab) }
                    )
                    .testTag("discover_tab_${tab.name}")
                    .padding(horizontal = 12.dp)
            ) {
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) tokens.accent else tokens.textSecondary,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
        }
        // 默认隐藏推广时收起「去推广」胶囊；仅当过滤关闭时显示，作为重新开启过滤的入口。
        if (!hideHotBlock && !hidePromoted && selectedTab == DiscoverTab.HOT_SEARCH) {
            Spacer(modifier = Modifier.weight(1f))
            HidePromotedCapsule(
                checked = hidePromoted,
                onToggle = onToggleHidePromoted
            )
        }
    }
}

@Composable
private fun DiscoverPromotedHiddenEntry(
    hiddenCount: Int,
    onShowPromoted: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("discover_show_promoted_entry")
            .clickable(onClick = onShowPromoted)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = if (hiddenCount > 0) {
                "已隐藏 $hiddenCount 条推广热搜"
            } else {
                "已隐藏推广热搜"
            },
            style = MaterialTheme.typography.labelSmall,
            color = tokens.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "显示推广",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tokens.accent,
            maxLines = 1,
        )
    }
}

@Composable
private fun HidePromotedCapsule(
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val tokens = LocalRippoThemeTokens.current
    FilterChip(
        selected = checked,
        onClick = { onToggle(!checked) },
        label = {
            Text(
                text = "去推广",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                softWrap = false,
            )
        },
        leadingIcon = if (checked) {
            {
                Icon(
                    imageVector = RippoIcons.Check,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            }
        } else {
            null
        },
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = tokens.repostBlockBg,
            labelColor = tokens.textSecondary,
            selectedContainerColor = tokens.accentSoft,
            selectedLabelColor = tokens.accent,
            selectedLeadingIconColor = tokens.accent,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = checked,
            borderColor = tokens.hairline,
            selectedBorderColor = tokens.accent.copy(alpha = 0.4f),
            borderWidth = 0.5.dp,
            selectedBorderWidth = 0.5.dp,
        ),
        modifier = Modifier
            .height(30.dp)
            .testTag("discover_hide_promoted_switch"),
    )
}

@Composable
private fun HotSearchRow(
    item: HotSearchItem,
    onClick: () -> Unit
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("discover_hot_item_${item.rank}")
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Box(
            modifier = Modifier.width(26.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (item.isPromoted) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(tokens.accentSoft)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = "荐",
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.accent,
                        maxLines = 1
                    )
                }
            } else {
                Text(
                    text = item.rank.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (item.rank <= 3) tokens.likeActiveText else tokens.textTertiary,
                    maxLines = 1
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (item.badge.isNotBlank()) {
            Spacer(modifier = Modifier.width(6.dp))
            HotSearchBadge(badge = item.badge, rank = item.rank)
        }
        val heat = formatHotSearchHeat(item.heatText)
        if (heat.isNotBlank()) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = heat,
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textTertiary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun HotSearchBadge(
    badge: String,
    rank: Int
) {
    val tokens = LocalRippoThemeTokens.current
    val text = badge.trim()
    val fixedColors = when (text) {
        "爆" -> Color(0xFFD92D20) to Color.White
        "沸" -> Color(0xFFC2255C) to Color.White
        "热" -> Color(0xFFD9480F) to Color.White
        "新" -> Color(0xFF1971C2) to Color.White
        else -> null
    }
    val background = fixedColors?.first ?: tokens.accentSoft
    val foreground = fixedColors?.second ?: tokens.accent
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = foreground,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .padding(horizontal = 5.dp, vertical = 1.dp)
            .testTag("discover_hot_badge_$rank")
    )
}

@Composable
private fun SuperTopicRow(
    topic: SuperTopicItem,
    onClick: () -> Unit,
    onCheckIn: () -> Unit
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("discover_topic_item_${topic.id}")
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = topic.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = listOfNotNull(
                "Lv.${topic.level}",
                topic.memberCountText.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (topic.isCheckedIn) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(tokens.accentSoft)
                    .testTag("discover_checkin_btn_${topic.id}")
                    .semantics { disabled() }
                    .padding(horizontal = 14.dp)
            ) {
                Text(
                    text = "已签到",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = tokens.accent,
                    maxLines = 1,
                    softWrap = false
                )
            }
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(tokens.accent)
                    .clickable(onClick = onCheckIn)
                    .testTag("discover_checkin_btn_${topic.id}")
                    .padding(horizontal = 14.dp)
            ) {
                Text(
                    text = "签到",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
