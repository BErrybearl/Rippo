package dev.rippo.app.ui.navigation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoScrollCollapseState
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.theme.LocalRippoDensity
import dev.rippo.app.core.theme.LocalRippoThemeTokens

/** 导航栏模式：底栏 / 顶栏 / 仅侧栏。 */
enum class RippoNavBarMode(val key: String, val label: String) {
    BOTTOM("BOTTOM", "底栏"),
    TOP("TOP", "顶栏"),
    DRAWER_ONLY("HIDDEN", "仅侧栏");

    companion object {
        fun fromKey(raw: String?): RippoNavBarMode = when (raw?.trim()?.uppercase()) {
            "TOP" -> TOP
            "HIDDEN", "DRAWER_ONLY" -> DRAWER_ONLY
            else -> BOTTOM
        }
    }
}

/** 紧凑底栏总高（含顶部 0.5dp 细线，不含系统手势区）。 */
val RIPPO_COMPACT_BOTTOM_BAR_HEIGHT = 50.dp

/** Share 极简纯图标底栏总高（含顶部 0.5dp 细线，不含系统手势区）。 */
val RIPPO_ICON_ONLY_BOTTOM_BAR_HEIGHT = 40.dp

/** 顶栏模式紧凑切换条高度（含底部 0.5dp 细线）。 */
val RIPPO_COMPACT_TOP_NAV_BAR_HEIGHT = 40.dp

/** 栏内容高度（不含系统手势区）：按折叠进度收起 50dp/40dp 栏，进度 1 时内容高度为 0。 */
fun rippoBottomBarContentHeight(iconOnly: Boolean, collapseProgress: Float): Dp {
    val expanded = if (iconOnly) RIPPO_ICON_ONLY_BOTTOM_BAR_HEIGHT else RIPPO_COMPACT_BOTTOM_BAR_HEIGHT
    return expanded * (1f - collapseProgress.coerceIn(0f, 1f))
}

/** 顶栏导航条内容高度。 */
fun rippoTopNavBarContentHeight(collapseProgress: Float): Dp =
    RIPPO_COMPACT_TOP_NAV_BAR_HEIGHT * (1f - collapseProgress.coerceIn(0f, 1f))

/**
 * 底栏入口统一用 RippoIcons，避免与 Rippo 设计系统其余图标风格不一致。
 * [selected] 为 true 时返回对应实心（Filled）变体，未选中保持线性图标；默认 false 兼容旧调用。
 */
fun rippoBottomBarIcon(tab: UiBottomTab, selected: Boolean = false): ImageVector = when (tab) {
    UiBottomTab.HOME -> if (selected) RippoIcons.HomeFilled else RippoIcons.Home
    UiBottomTab.GROUPS -> if (selected) RippoIcons.GroupsFilled else RippoIcons.GroupSwitch
    UiBottomTab.DISCOVER -> if (selected) RippoIcons.DiscoverFilled else RippoIcons.Discover
    UiBottomTab.MESSAGE -> if (selected) RippoIcons.MessageFilled else RippoIcons.Message
    UiBottomTab.PROFILE -> if (selected) RippoIcons.ProfileFilled else RippoIcons.Profile
}

/**
 * 主框架导航栏：支持 [RippoNavBarMode.BOTTOM]（底栏）、[RippoNavBarMode.TOP]（紧凑顶栏切换条）
 * 与 [RippoNavBarMode.DRAWER_ONLY]（隐藏导航栏，仅保留侧栏入口）。
 *
 * 不用 Material3 NavigationBarItem，避免紫色选中药丸；选中态只改变图标/文字颜色（顶栏附 2dp 细指示条）。
 * [visible] 支持滑动自动显隐动画（尊重 [motionEnabled]），并与 [scrollState] 折叠进度合并。
 * [followThemeColor] 为 true 时使用中性 V4 `tokens.chrome`，false 时使用系统 `surface`。
 */
@Composable
fun RippoBottomBar(
    visibleTabs: List<UiBottomTab>,
    selectedTab: UiBottomTab,
    onTabSelected: (UiBottomTab) -> Unit,
    onHomeSingleTap: () -> Unit = {},
    onHomeDoubleTap: () -> Unit = {},
    onActiveTabReselected: (UiBottomTab) -> Unit = {},
    iconOnly: Boolean = false,
    scrollState: RippoScrollCollapseState? = null,
    modifier: Modifier = Modifier,
    applyNavigationBarInsets: Boolean = true,
    navBarMode: RippoNavBarMode = RippoNavBarMode.BOTTOM,
    visible: Boolean = true,
    motionEnabled: Boolean = true,
    followThemeColor: Boolean = true,
) {
    if (navBarMode == RippoNavBarMode.DRAWER_ONLY) return

    var lastHomeTapMs by remember { mutableLongStateOf(0L) }
    val densityTokens = LocalRippoDensity.current
    val themeTokens = LocalRippoThemeTokens.current
    val barBackground = if (followThemeColor) {
        themeTokens.chrome
    } else {
        MaterialTheme.colorScheme.surface
    }

    val visibilityFraction by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (motionEnabled) tween(durationMillis = 180) else snap(),
        label = "rippo_nav_bar_visibility",
    )
    val scrollCollapseProgress = (scrollState?.progress ?: 0f).coerceIn(0f, 1f)
    val effectiveCollapse = maxOf(scrollCollapseProgress, 1f - visibilityFraction.coerceIn(0f, 1f))

    fun handleTabClick(tab: UiBottomTab) {
        if (tab == selectedTab) {
            onActiveTabReselected(tab)
            if (tab == UiBottomTab.HOME) {
                val now = System.currentTimeMillis()
                if (now - lastHomeTapMs in 1L..350L) {
                    onHomeDoubleTap()
                    lastHomeTapMs = 0L
                } else {
                    onHomeSingleTap()
                    lastHomeTapMs = now
                }
            }
        } else {
            onTabSelected(tab)
        }
    }

    if (navBarMode == RippoNavBarMode.TOP) {
        val contentHeight = rippoTopNavBarContentHeight(effectiveCollapse)
        Box(
            modifier = modifier
                .fillMaxWidth()
                .background(barBackground)
                .testTag("rippo_top_nav_bar"),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(contentHeight)
                    .clipToBounds(),
            ) {
                if (contentHeight > 0.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .requiredHeight(RIPPO_COMPACT_TOP_NAV_BAR_HEIGHT),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(RIPPO_COMPACT_TOP_NAV_BAR_HEIGHT - densityTokens.hairlineThickness),
                        ) {
                            visibleTabs.forEach { tab ->
                                val selected = selectedTab == tab
                                val tint = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .selectable(
                                            selected = selected,
                                            role = Role.Tab,
                                        ) { handleTabClick(tab) }
                                        .testTag("top_tab_${tab.name}"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Icon(
                                            imageVector = rippoBottomBarIcon(tab, selected = selected),
                                            contentDescription = tab.label,
                                            tint = tint,
                                            modifier = Modifier
                                                .size(16.dp)
                                                .testTag(
                                                    if (selected) {
                                                        "top_tab_icon_filled_${tab.name}"
                                                    } else {
                                                        "top_tab_icon_line_${tab.name}"
                                                    }
                                                ),
                                        )
                                        if (!iconOnly) {
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = tab.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = tint,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                    if (selected) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .width(24.dp)
                                                .height(2.dp)
                                                .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                                                .background(MaterialTheme.colorScheme.primary),
                                        )
                                    }
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(densityTokens.hairlineThickness)
                                .background(themeTokens.hairline),
                        )
                    }
                }
            }
        }
        return
    }

    val expandedHeight = if (iconOnly) {
        RIPPO_ICON_ONLY_BOTTOM_BAR_HEIGHT
    } else {
        RIPPO_COMPACT_BOTTOM_BAR_HEIGHT
    }
    val contentHeight = rippoBottomBarContentHeight(iconOnly, effectiveCollapse)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(barBackground)
            .then(if (applyNavigationBarInsets) Modifier.navigationBarsPadding() else Modifier)
            .testTag("rippo_bottom_bar"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(contentHeight)
                .clipToBounds(),
        ) {
            // 完全收起（内容高 0）时不再组合栏内容，避免屏幕外残留可点语义节点。
            if (contentHeight > 0.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .requiredHeight(expandedHeight),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(densityTokens.hairlineThickness)
                            .background(themeTokens.hairline),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(expandedHeight - densityTokens.hairlineThickness),
                    ) {
                        visibleTabs.forEach { tab ->
                            val selected = selectedTab == tab
                            val tint = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .selectable(
                                        selected = selected,
                                        role = Role.Tab,
                                    ) { handleTabClick(tab) }
                                    .testTag("bottom_tab_${tab.name}"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = rippoBottomBarIcon(tab, selected = selected),
                                    contentDescription = tab.label,
                                    tint = tint,
                                    modifier = Modifier
                                        .size(if (iconOnly) 24.dp else 22.dp)
                                        .testTag(
                                            if (selected) {
                                                "bottom_tab_icon_filled_${tab.name}"
                                            } else {
                                                "bottom_tab_icon_line_${tab.name}"
                                            }
                                        ),
                                )
                                if (!iconOnly) {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tint,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 顶栏模式导航条快捷入口（复用 [RippoBottomBar] 全部交互与主题契约）。 */
@Composable
fun RippoTopNavBar(
    visibleTabs: List<UiBottomTab>,
    selectedTab: UiBottomTab,
    onTabSelected: (UiBottomTab) -> Unit,
    onHomeSingleTap: () -> Unit = {},
    onHomeDoubleTap: () -> Unit = {},
    onActiveTabReselected: (UiBottomTab) -> Unit = {},
    iconOnly: Boolean = false,
    scrollState: RippoScrollCollapseState? = null,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    motionEnabled: Boolean = true,
    followThemeColor: Boolean = true,
) {
    RippoBottomBar(
        visibleTabs = visibleTabs,
        selectedTab = selectedTab,
        onTabSelected = onTabSelected,
        onHomeSingleTap = onHomeSingleTap,
        onHomeDoubleTap = onHomeDoubleTap,
        onActiveTabReselected = onActiveTabReselected,
        iconOnly = iconOnly,
        scrollState = scrollState,
        modifier = modifier,
        applyNavigationBarInsets = false,
        navBarMode = RippoNavBarMode.TOP,
        visible = visible,
        motionEnabled = motionEnabled,
        followThemeColor = followThemeColor,
    )
}
