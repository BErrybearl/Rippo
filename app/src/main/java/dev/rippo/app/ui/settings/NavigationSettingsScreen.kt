package dev.rippo.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoSectionDivider
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.ui.navigation.DrawerCoverStyle

/**
 * 布局样式设置页（参考 Share「布局样式」清爽分组列表，V4 中性主题、零 M3 紫色）。
 *
 * 所有单项选择（侧栏封面、导航栏模式、首页FAB按钮、默认启动页）统一使用
 * [SettingsSingleChoiceRow] 弹出单选菜单，消除拥挤的 inline 胶囊墙。
 * R2-5：「重复点击首页 Tab 行为」自阅读习惯迁入「手势与滚动」。
 */
@Composable
fun NavigationSettingsScreen(
    preferences: RippoPreferencesState,
    onVisibleTabsChange: (List<BottomTab>) -> Unit,
    onStartupTabChange: (BottomTab) -> Unit,
    onDoubleTapHomeRefreshChange: (Boolean) -> Unit,
    // 旧签名兼容占位：V6.6 已移除「顶栏自动收起」开关，调用方仍传该参数但不再生效。
    @Suppress("UNUSED_PARAMETER")
    onAutoHideTopBarChange: (Boolean) -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onBottomBarIconOnlyChange: (Boolean) -> Unit = {},
    onNavBarModeChange: (String) -> Unit = {},
    onHideNavBarOnScrollChange: (Boolean) -> Unit = {},
    onKeepTitleOnScrollChange: (Boolean) -> Unit = {},
    onHomeFabModeChange: (String) -> Unit = {},
    onHideHotBlockChange: (Boolean) -> Unit = {},
    onHideHotSearchBlockChange: (Boolean) -> Unit = {},
    onBottomTabShowDiscoverChange: (Boolean) -> Unit = {},
    onBottomTabShowProfileChange: (Boolean) -> Unit = {},
    onDrawerFromLeftChange: (Boolean) -> Unit = {},
    onFabLeftChange: (Boolean) -> Unit = {},
    onDrawerCoverStyleChange: (String) -> Unit = {},
    onHideFrequentVisitsChange: (Boolean) -> Unit = {},
    onOpenDrawerMenuCustomize: () -> Unit = {},
    dualCapsuleTopBar: Boolean = false,
    onDualCapsuleTopBarChange: (Boolean) -> Unit = {},
    immersiveStatusBar: Boolean = true,
    onImmersiveStatusBarChange: (Boolean) -> Unit = {},
    navBarFollowThemeColor: Boolean = true,
    onNavBarFollowThemeColorChange: (Boolean) -> Unit = {},
    fastScrollEnabled: Boolean = false,
    onFastScrollEnabledChange: (Boolean) -> Unit = {},
    pipCloseButtonOnLeft: Boolean = false,
    onPipCloseButtonOnLeftChange: (Boolean) -> Unit = {},
    hideShareFriendList: Boolean = false,
    onHideShareFriendListChange: (Boolean) -> Unit = {},
    homeTabReselectAction: HomeTabReselectAction = HomeTabReselectAction.SCROLL_TO_TOP,
    onHomeTabReselectActionChange: (HomeTabReselectAction) -> Unit = {},
) {
    val showGroups = BottomTab.GROUPS in preferences.visibleTabs
    val showDiscover = BottomTab.DISCOVER in preferences.visibleTabs
    val showMessage = BottomTab.MESSAGE in preferences.visibleTabs
    val showProfile = BottomTab.PROFILE in preferences.visibleTabs

    // Keep "HIDDEN" as the stored key for drawer-only mode for compatibility with RippoNavGraph.
    val navBarModeOptions = listOf(
        SettingsChoiceOption("BOTTOM", "底栏", testTag = "nav_bar_mode_option_BOTTOM"),
        SettingsChoiceOption("TOP", "顶栏", testTag = "nav_bar_mode_option_TOP"),
        SettingsChoiceOption("HIDDEN", "仅侧栏", testTag = "nav_bar_mode_option_HIDDEN"),
    )
    val selectedNavBarMode = when (preferences.navBarMode.trim().uppercase()) {
        "TOP" -> "TOP"
        "HIDDEN", "DRAWER_ONLY" -> "HIDDEN"
        else -> "BOTTOM"
    }

    // Default in RippoPreferencesState remains "HIDDEN" (V4 default).
    val homeFabModeOptions = listOf(
        SettingsChoiceOption("HIDDEN", "隐藏", testTag = "home_fab_mode_option_HIDDEN"),
        SettingsChoiceOption("COMPOSE", "发微博", testTag = "home_fab_mode_option_COMPOSE"),
        SettingsChoiceOption("REFRESH", "刷新", testTag = "home_fab_mode_option_REFRESH"),
        SettingsChoiceOption("TOP", "回顶", testTag = "home_fab_mode_option_TOP"),
    )
    val selectedHomeFabMode = homeFabModeOptions
        .firstOrNull { it.value.equals(preferences.homeFabMode.trim(), ignoreCase = true) }
        ?.value ?: "HIDDEN"

    val drawerCoverOptions = DrawerCoverStyle.entries.map { style ->
        SettingsChoiceOption(
            value = style.key,
            label = style.label,
            testTag = "drawer_cover_style_option_${style.key}",
        )
    }
    val selectedDrawerCover = DrawerCoverStyle.fromKey(preferences.drawerCoverStyle).key

    val availableTabs = preferences.visibleTabs.ifEmpty {
        listOf(BottomTab.HOME, BottomTab.GROUPS, BottomTab.MESSAGE)
    }
    val startupTabOptions = availableTabs.map { tab ->
        SettingsChoiceOption(
            value = tab,
            label = tab.displayTitle(),
            testTag = "startup_tab_${tab.name}",
        )
    }
    val selectedStartupTab = availableTabs.firstOrNull { it == preferences.startupTab }
        ?: availableTabs.first()
    val reselectOptions = HomeTabReselectAction.entries.map { action ->
        SettingsChoiceOption(
            value = action,
            label = action.label,
            testTag = "home_tab_reselect_option_${action.name}",
        )
    }

    fun updateTabVisibility(tab: BottomTab, visible: Boolean) {
        val updated = BottomTab.entries.filter { candidate ->
            when (candidate) {
                BottomTab.HOME -> true
                tab -> visible
                else -> candidate in preferences.visibleTabs
            }
        }
        onVisibleTabsChange(updated)
        when (tab) {
            BottomTab.DISCOVER -> onBottomTabShowDiscoverChange(visible)
            BottomTab.PROFILE -> onBottomTabShowProfileChange(visible)
            else -> Unit
        }
        if (!visible && preferences.startupTab == tab) {
            onStartupTabChange(BottomTab.HOME)
        }
    }

    SettingsScaffold(
        title = "布局样式",
        onBack = onBack,
        modifier = modifier
    ) { padding ->
        SettingsLazyColumn(
            contentPadding = padding,
            testTag = "navigation_settings_list",
            listContentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(SettingsSectionSpacing),
        ) {
            // 1. 导航与外观
            item {
                RippoSectionGroup(
                    title = "导航与外观",
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    SettingsNavRow(
                        title = "侧栏菜单调整",
                        onClick = onOpenDrawerMenuCustomize,
                        modifier = Modifier.testTag("row_drawer_menu_customize"),
                    )
                    RippoSectionDivider()
                    SettingsSingleChoiceRow(
                        title = "侧栏封面",
                        options = drawerCoverOptions,
                        selectedValue = selectedDrawerCover,
                        dialogTestTag = "dialog_drawer_cover_style",
                        onSelect = onDrawerCoverStyleChange,
                        modifier = Modifier.testTag("row_drawer_cover_style"),
                    )
                    RippoSectionDivider()
                    SettingsSingleChoiceRow(
                        title = "导航栏模式",
                        options = navBarModeOptions,
                        selectedValue = selectedNavBarMode,
                        dialogTestTag = "dialog_nav_bar_mode",
                        onSelect = onNavBarModeChange,
                        modifier = Modifier.testTag("row_nav_bar_mode"),
                    )
                    RippoSectionDivider()
                    SettingsSingleChoiceRow(
                        title = "默认启动页",
                        options = startupTabOptions,
                        selectedValue = selectedStartupTab,
                        dialogTestTag = "dialog_startup_tab",
                        onSelect = onStartupTabChange,
                        modifier = Modifier.testTag("row_startup_tab"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "首页双胶囊顶栏",
                        subtitle = "以左右双胶囊样式呈现首页顶栏，释放更多内容视口",
                        checked = dualCapsuleTopBar,
                        onCheckedChange = onDualCapsuleTopBarChange,
                        switchTestTag = "toggle_dual_capsule_top_bar",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "滑动时隐藏导航栏",
                        checked = preferences.hideNavBarOnScroll,
                        onCheckedChange = onHideNavBarOnScrollChange,
                        switchTestTag = "toggle_hide_nav_bar_on_scroll",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "滑动时不隐藏标题",
                        checked = preferences.keepTitleOnScroll,
                        onCheckedChange = onKeepTitleOnScrollChange,
                        switchTestTag = "toggle_keep_title_on_scroll",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "沉浸式状态栏",
                        subtitle = "部分手机可能暂不支持关闭沉浸式状态栏",
                        checked = immersiveStatusBar,
                        onCheckedChange = onImmersiveStatusBarChange,
                        switchTestTag = "toggle_immersive_status_bar",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "虚拟导航栏跟随主题颜色",
                        checked = navBarFollowThemeColor,
                        onCheckedChange = onNavBarFollowThemeColorChange,
                        switchTestTag = "toggle_nav_bar_follow_theme_color",
                    )
                }
            }

            // 2. 抽屉与悬浮操作
            item {
                RippoSectionGroup(
                    title = "抽屉与悬浮操作",
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    SettingsToggleRow(
                        title = "首页抽屉菜单从左侧展开",
                        checked = preferences.drawerFromLeft,
                        onCheckedChange = onDrawerFromLeftChange,
                        switchTestTag = "toggle_drawer_from_left",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "FAB(右下按钮)左侧显示",
                        checked = preferences.fabLeft,
                        onCheckedChange = onFabLeftChange,
                        switchTestTag = "toggle_fab_left",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "开启快速拖动",
                        subtitle = "浏览首页微博时可用拖动条快速拖动",
                        checked = fastScrollEnabled,
                        onCheckedChange = onFastScrollEnabledChange,
                        switchTestTag = "toggle_fast_scroll_enabled",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "悬浮窗视频关闭按钮左侧显示",
                        checked = pipCloseButtonOnLeft,
                        onCheckedChange = onPipCloseButtonOnLeftChange,
                        switchTestTag = "toggle_pip_close_button_on_left",
                    )
                    RippoSectionDivider()
                    SettingsSingleChoiceRow(
                        title = "首页FAB按钮",
                        options = homeFabModeOptions,
                        selectedValue = selectedHomeFabMode,
                        dialogTestTag = "dialog_home_fab_mode",
                        onSelect = onHomeFabModeChange,
                        modifier = Modifier.testTag("row_home_fab_mode"),
                    )
                }
            }

            // 3. 内容模块隐藏
            item {
                RippoSectionGroup(
                    title = "内容模块隐藏",
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    SettingsToggleRow(
                        title = "隐藏热门板块",
                        checked = preferences.hideHotBlock,
                        onCheckedChange = onHideHotBlockChange,
                        switchTestTag = "toggle_hide_hot_block",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "隐藏热门搜索",
                        checked = preferences.hideHotSearchBlock,
                        onCheckedChange = onHideHotSearchBlockChange,
                        switchTestTag = "toggle_hide_hot_search_block",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "隐藏经常访问",
                        checked = preferences.hideFrequentVisits,
                        onCheckedChange = onHideFrequentVisitsChange,
                        switchTestTag = "toggle_hide_frequent_visits",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "隐藏分享菜单的好友列表",
                        checked = hideShareFriendList,
                        onCheckedChange = onHideShareFriendListChange,
                        switchTestTag = "toggle_hide_share_friend_list",
                    )
                }
            }

            // 4. 底部导航栏可见栏位与极简样式
            item {
                RippoSectionGroup(
                    title = "底部导航栏",
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    SettingsToggleRow(
                        title = "显示「分组」栏位",
                        subtitle = "好友圈、特别关注与自定义分组",
                        checked = showGroups,
                        onCheckedChange = { updateTabVisibility(BottomTab.GROUPS, it) },
                        switchTestTag = "tab_toggle_GROUPS",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "显示「消息」栏位",
                        subtitle = "私信、@我、评论与赞通知",
                        checked = showMessage,
                        onCheckedChange = { updateTabVisibility(BottomTab.MESSAGE, it) },
                        switchTestTag = "tab_toggle_MESSAGE",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "显示「发现」栏位",
                        subtitle = "热搜、实时搜索与超话入口",
                        checked = showDiscover,
                        onCheckedChange = { updateTabVisibility(BottomTab.DISCOVER, it) },
                        switchTestTag = "tab_toggle_DISCOVER",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "显示「我的」栏位",
                        subtitle = "个人主页、微博、相册、收藏与赞过",
                        checked = showProfile,
                        onCheckedChange = { updateTabVisibility(BottomTab.PROFILE, it) },
                        switchTestTag = "tab_toggle_PROFILE",
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "底栏仅显示图标",
                        subtitle = "40dp 极简纯图标底栏；关闭为 50dp 图标加文字",
                        checked = preferences.bottomBarIconOnly,
                        onCheckedChange = onBottomBarIconOnlyChange,
                        switchTestTag = "toggle_bottom_bar_icon_only",
                    )
                }
            }

            // 5. 手势与滚动
            item {
                RippoSectionGroup(
                    title = "手势与滚动",
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    SettingsToggleRow(
                        title = "双击「首页」图标回顶并刷新",
                        subtitle = "首页双击底栏首页图标，回到顶部并拉取最新微博",
                        checked = preferences.doubleTapHomeRefresh,
                        onCheckedChange = onDoubleTapHomeRefreshChange,
                        switchTestTag = "toggle_double_tap_refresh",
                    )
                    RippoSectionDivider()
                    SettingsSingleChoiceRow(
                        title = "重复点击首页 Tab 行为",
                        options = reselectOptions,
                        selectedValue = homeTabReselectAction,
                        dialogTestTag = "dialog_home_tab_reselect_action",
                        onSelect = onHomeTabReselectActionChange,
                        modifier = Modifier.testTag("row_home_tab_reselect_action"),
                    )
                }
            }
        }
    }
}

private fun BottomTab.displayTitle(): String = when (this) {
    BottomTab.HOME -> "首页"
    BottomTab.GROUPS -> "分组"
    BottomTab.DISCOVER -> "发现"
    BottomTab.MESSAGE -> "消息"
    BottomTab.PROFILE -> "我的"
}
