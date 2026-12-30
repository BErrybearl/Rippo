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

/** 「默认夜间主题」的两种可选夜间底色。 */
enum class NightThemeOption(val label: String) {
    DARK_SLATE("深色石板灰"),
    AMOLED_BLACK("纯黑 AMOLED"),
}

/** 「重复点击首页 Tab 行为」：回顶 / 上次位置 vs 直接刷新。 */
enum class HomeTabReselectAction(val label: String) {
    SCROLL_TO_TOP("回顶 / 上次位置"),
    REFRESH("直接刷新"),
}

/** 数字红点提醒类型（CSV 存储于 `RippoPreferencesState.badgeReminderTypes`）。 */
enum class BadgeReminderType(val token: String, val label: String) {
    MENTIONS("MENTIONS", "@我"),
    COMMENTS("COMMENTS", "评论"),
    LIKES("LIKES", "点赞"),
    DM("DM", "私信"),
}

/** 解析 `badgeReminderTypes` CSV 字符串为有序集合，忽略空值与未知项。 */
fun parseBadgeReminderTypes(raw: String): Set<BadgeReminderType> {
    val tokens = raw.split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
    return BadgeReminderType.entries.filterTo(linkedSetOf()) { it.token in tokens }
}

/** 将选中项编码为规范顺序 CSV 字符串。 */
fun encodeBadgeReminderTypes(selected: Set<BadgeReminderType>): String =
    BadgeReminderType.entries.filter { it in selected }.joinToString(",") { it.token }

/**
 * 「阅读习惯」子页的纯数据状态（不直接读 DataStore，由调用方映射 RippoPreferencesState）。
 */
data class ReadingHabitsUiState(
    val defaultNightTheme: NightThemeOption = NightThemeOption.DARK_SLATE,
    val nightModeFollowSystem: Boolean = true,
    val imageAdaptNightMode: Boolean = false,
    val likeByLongPress: Boolean = false,
    val showRecentlyLiked: Boolean = true,
    val autoRefreshOnLaunch: Boolean = true,
    val autoRefreshOnGroupSwitch: Boolean = true,
    val homeTabReselectAction: HomeTabReselectAction = HomeTabReselectAction.SCROLL_TO_TOP,
    val commentThreadDisplay: Boolean = true,
    // ---- W5E-3 视频 / 互动 / 评论 / 消息 / 触觉 ----
    val videoPlayDefaultFullscreen: Boolean = false,
    val videoGestureControlDisabled: Boolean = false,
    val videoAutoCloseOnEnd: Boolean = false,
    val videoDoubleTapSeekEnabled: Boolean = true,
    val hapticFeedbackEnabled: Boolean = true,
    val likeFailureToastEnabled: Boolean = false,
    val commentThreadTimeFirst: Boolean = false,
    val detailTabSwipeEnabled: Boolean = false,
    val quickRepostEnabled: Boolean = false,
    val directMessageEnterToSend: Boolean = false,
    val blockSubscriptionMessages: Boolean = false,
    val badgeReminderTypes: String = "COMMENTS,MENTIONS,LIKES",
    /** V5 Wave 6D：点卡片评论图标进详情页时自动聚焦评论输入框（默认关 = 仅定位评论区）。 */
    val detailCommentFocusOnEnter: Boolean = false,
)

/**
 * 「阅读习惯」子页（§W5D-2 / §W5E-3）。
 *
 * 纯 state + callbacks 组件：不直接读 DataStore。
 * 使用清爽 Material/Share 分组行，单选与多选均走弹窗选择器。
 */
@Composable
fun ReadingHabitsScreen(
    state: ReadingHabitsUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onDefaultNightThemeChange: (NightThemeOption) -> Unit = {},
    onNightModeFollowSystemChange: (Boolean) -> Unit = {},
    onImageAdaptNightModeChange: (Boolean) -> Unit = {},
    onLikeByLongPressChange: (Boolean) -> Unit = {},
    onShowRecentlyLikedChange: (Boolean) -> Unit = {},
    onAutoRefreshOnLaunchChange: (Boolean) -> Unit = {},
    onAutoRefreshOnGroupSwitchChange: (Boolean) -> Unit = {},
    onHomeTabReselectActionChange: (HomeTabReselectAction) -> Unit = {},
    onCommentThreadDisplayChange: (Boolean) -> Unit = {},
    onVideoPlayDefaultFullscreenChange: (Boolean) -> Unit = {},
    onVideoGestureControlDisabledChange: (Boolean) -> Unit = {},
    onVideoAutoCloseOnEndChange: (Boolean) -> Unit = {},
    onVideoDoubleTapSeekEnabledChange: (Boolean) -> Unit = {},
    onHapticFeedbackEnabledChange: (Boolean) -> Unit = {},
    onLikeFailureToastEnabledChange: (Boolean) -> Unit = {},
    onCommentThreadTimeFirstChange: (Boolean) -> Unit = {},
    onDetailTabSwipeEnabledChange: (Boolean) -> Unit = {},
    onDetailCommentFocusOnEnterChange: (Boolean) -> Unit = {},
    onQuickRepostEnabledChange: (Boolean) -> Unit = {},
    onDirectMessageEnterToSendChange: (Boolean) -> Unit = {},
    onBlockSubscriptionMessagesChange: (Boolean) -> Unit = {},
    onBadgeReminderTypesChange: (String) -> Unit = {},
    recordHotSearchHistory: Boolean = true,
    onRecordHotSearchHistoryChange: (Boolean) -> Unit = {},
    previewHotComments: Boolean = false,
    onPreviewHotCommentsChange: (Boolean) -> Unit = {},
    disableVideoAutoRotate: Boolean = false,
    onDisableVideoAutoRotateChange: (Boolean) -> Unit = {},
    hideMediaTopBarByDefault: Boolean = false,
    onHideMediaTopBarByDefaultChange: (Boolean) -> Unit = {},
    onOpenThemeStyle: () -> Unit = {},
) {
    val selectedBadges = parseBadgeReminderTypes(state.badgeReminderTypes)
    val reselectOptions = HomeTabReselectAction.entries.map { action ->
        SettingsChoiceOption(
            value = action,
            label = action.label,
            testTag = "home_tab_reselect_option_${action.name}",
        )
    }
    val badgeReminderOptions = BadgeReminderType.entries.map { type ->
        SettingsChoiceOption(
            value = type,
            label = type.label,
            testTag = "badge_reminder_chip_${type.token}",
        )
    }

    SettingsScaffold(
        title = "阅读习惯",
        onBack = onBack,
        modifier = modifier.testTag("reading_habits_screen"),
    ) { padding ->
        SettingsLazyColumn(
            contentPadding = padding,
            testTag = "reading_habits_list",
            listContentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(SettingsSectionSpacing),
        ) {
            item {
                RippoSectionGroup(
                    title = "夜间与显示",
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    SettingsToggleRow(
                        title = "图片适配夜间模式",
                        subtitle = "深色 / AMOLED 下给缩略图叠加低亮度护眼滤镜，看图器内还原原色",
                        checked = state.imageAdaptNightMode,
                        onCheckedChange = onImageAdaptNightModeChange,
                        switchTestTag = "toggle_image_adapt_night_mode",
                        modifier = Modifier.testTag("row_image_adapt_night_mode"),
                    )
                }
            }

            item {
                RippoSectionGroup(
                    title = "点赞与时间线",
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    SettingsToggleRow(
                        title = "点赞通过长按触发",
                        subtitle = "防误触：长按点赞键点赞，单击提示「已开启长按点赞防误触」",
                        checked = state.likeByLongPress,
                        onCheckedChange = onLikeByLongPressChange,
                        switchTestTag = "toggle_like_by_long_press",
                        modifier = Modifier.testTag("row_like_by_long_press"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "开启点赞失败提示",
                        subtitle = "点赞请求失败时弹出明确提示文案",
                        checked = state.likeFailureToastEnabled,
                        onCheckedChange = onLikeFailureToastEnabledChange,
                        switchTestTag = "toggle_like_failure_toast_enabled",
                        modifier = Modifier.testTag("row_like_failure_toast_enabled"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "显示最近赞过的微博",
                        subtitle = "关闭后过滤标题含「赞过」「打赏」的条目",
                        checked = state.showRecentlyLiked,
                        onCheckedChange = onShowRecentlyLikedChange,
                        switchTestTag = "toggle_show_recently_liked",
                        modifier = Modifier.testTag("row_show_recently_liked"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "开启微博快转",
                        subtitle = "转发操作支持一键快速转发当前微博",
                        checked = state.quickRepostEnabled,
                        onCheckedChange = onQuickRepostEnabledChange,
                        switchTestTag = "toggle_quick_repost_enabled",
                        modifier = Modifier.testTag("row_quick_repost_enabled"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "记录热搜查看历史",
                        subtitle = "本地保存点击过的热搜词条，便于回看",
                        checked = recordHotSearchHistory,
                        onCheckedChange = onRecordHotSearchHistoryChange,
                        switchTestTag = "toggle_record_hot_search_history",
                        modifier = Modifier.testTag("row_record_hot_search_history"),
                    )
                }
            }

            item {
                RippoSectionGroup(
                    title = "刷新",
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    SettingsToggleRow(
                        title = "打开应用后自动刷新微博",
                        subtitle = "冷启动后自动拉取最新微博",
                        checked = state.autoRefreshOnLaunch,
                        onCheckedChange = onAutoRefreshOnLaunchChange,
                        switchTestTag = "toggle_auto_refresh_on_launch",
                        modifier = Modifier.testTag("row_auto_refresh_on_launch"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "切换分组自动刷新微博",
                        subtitle = "切换关注分组后自动刷新该分组",
                        checked = state.autoRefreshOnGroupSwitch,
                        onCheckedChange = onAutoRefreshOnGroupSwitchChange,
                        switchTestTag = "toggle_auto_refresh_on_group_switch",
                        modifier = Modifier.testTag("row_auto_refresh_on_group_switch"),
                    )
                    RippoSectionDivider()
                    SettingsSingleChoiceRow(
                        title = "重复点击首页 Tab 行为",
                        options = reselectOptions,
                        selectedValue = state.homeTabReselectAction,
                        dialogTestTag = "dialog_home_tab_reselect_action",
                        onSelect = onHomeTabReselectActionChange,
                        modifier = Modifier.testTag("row_home_tab_reselect_action"),
                    )
                }
            }

            item {
                RippoSectionGroup(
                    title = "评论与详情",
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    SettingsToggleRow(
                        title = "微博评论楼中楼显示",
                        subtitle = "在评论中以嵌套缩进展示楼中楼回复",
                        checked = state.commentThreadDisplay,
                        onCheckedChange = onCommentThreadDisplayChange,
                        switchTestTag = "toggle_comment_thread_display",
                        modifier = Modifier.testTag("row_comment_thread_display"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "楼中楼评论优先按时间排序",
                        subtitle = "开启后子评论按发布时间正序排列，方便按上下文阅读",
                        checked = state.commentThreadTimeFirst,
                        onCheckedChange = onCommentThreadTimeFirstChange,
                        switchTestTag = "toggle_comment_thread_time_first",
                        modifier = Modifier.testTag("row_comment_thread_time_first"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "点评论图标时直唤评论输入框",
                        subtitle = "从卡片点的评论图标进入正文页并定位评论区后，自动聚焦底栏输入框并唤起键盘",
                        checked = state.detailCommentFocusOnEnter,
                        onCheckedChange = onDetailCommentFocusOnEnterChange,
                        switchTestTag = "toggle_detail_comment_focus_on_enter",
                        modifier = Modifier.testTag("row_detail_comment_focus_on_enter"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "开启微博正文页 Tab 滑动切换",
                        subtitle = "在评论 / 转发 / 点赞之间左右横滑切换（默认关，避免影响长截图）",
                        checked = state.detailTabSwipeEnabled,
                        onCheckedChange = onDetailTabSwipeEnabledChange,
                        switchTestTag = "toggle_detail_tab_swipe_enabled",
                        modifier = Modifier.testTag("row_detail_tab_swipe_enabled"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "预览热门微博评论",
                        subtitle = "接口附带热评时，在时间线卡片下展示精简热评预览",
                        checked = previewHotComments,
                        onCheckedChange = onPreviewHotCommentsChange,
                        switchTestTag = "toggle_preview_hot_comments",
                        modifier = Modifier.testTag("row_preview_hot_comments"),
                    )
                }
            }

            item {
                RippoSectionGroup(
                    title = "视频播放",
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    SettingsToggleRow(
                        title = "视频播放默认全屏",
                        subtitle = "打开视频播放器时自动进入全屏播放模式",
                        checked = state.videoPlayDefaultFullscreen,
                        onCheckedChange = onVideoPlayDefaultFullscreenChange,
                        switchTestTag = "toggle_video_play_default_fullscreen",
                        modifier = Modifier.testTag("row_video_play_default_fullscreen"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "禁止视频手势控制",
                        subtitle = "关闭播放器内的亮度 / 音量 / 进度滑动手势，防止误触",
                        checked = state.videoGestureControlDisabled,
                        onCheckedChange = onVideoGestureControlDisabledChange,
                        switchTestTag = "toggle_video_gesture_control_disabled",
                        modifier = Modifier.testTag("row_video_gesture_control_disabled"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "视频播放完毕后自动关闭",
                        subtitle = "视频自然播放结束后自动退出播放器",
                        checked = state.videoAutoCloseOnEnd,
                        onCheckedChange = onVideoAutoCloseOnEndChange,
                        switchTestTag = "toggle_video_auto_close_on_end",
                        modifier = Modifier.testTag("row_video_auto_close_on_end"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "双击分区快进 / 快退",
                        subtitle = "左 1/3 后退 5 秒、中 1/3 播放/暂停、右 1/3 前进 5 秒",
                        checked = state.videoDoubleTapSeekEnabled,
                        onCheckedChange = onVideoDoubleTapSeekEnabledChange,
                        switchTestTag = "toggle_video_double_tap_seek_enabled",
                        modifier = Modifier.testTag("row_video_double_tap_seek_enabled"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "禁用视频自动旋转",
                        subtitle = "关闭随设备倾斜自动横竖屏，保留底栏手动全屏旋转按钮",
                        checked = disableVideoAutoRotate,
                        onCheckedChange = onDisableVideoAutoRotateChange,
                        switchTestTag = "toggle_disable_video_auto_rotate",
                        modifier = Modifier.testTag("row_disable_video_auto_rotate"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "看图/视频默认隐藏顶栏",
                        subtitle = "打开图片或视频时默认隐去顶栏与工具条，单击屏幕呼出",
                        checked = hideMediaTopBarByDefault,
                        onCheckedChange = onHideMediaTopBarByDefaultChange,
                        switchTestTag = "toggle_hide_media_top_bar_by_default",
                        modifier = Modifier.testTag("row_hide_media_top_bar_by_default"),
                    )
                }
            }

            item {
                RippoSectionGroup(
                    title = "消息与反馈",
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    SettingsToggleRow(
                        title = "私信回车发送消息",
                        subtitle = "在私信输入框按下键盘发送 / 回车键时直接发出",
                        checked = state.directMessageEnterToSend,
                        onCheckedChange = onDirectMessageEnterToSendChange,
                        switchTestTag = "toggle_direct_message_enter_to_send",
                        modifier = Modifier.testTag("row_direct_message_enter_to_send"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "消息页屏蔽订阅类私信",
                        subtitle = "隐藏明确的订阅服务类私信会话并排除其未读计数",
                        checked = state.blockSubscriptionMessages,
                        onCheckedChange = onBlockSubscriptionMessagesChange,
                        switchTestTag = "toggle_block_subscription_messages",
                        modifier = Modifier.testTag("row_block_subscription_messages"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "振动反馈",
                        subtitle = "统一控制长按加速、交互确认等触觉反馈",
                        checked = state.hapticFeedbackEnabled,
                        onCheckedChange = onHapticFeedbackEnabledChange,
                        switchTestTag = "toggle_haptic_feedback_enabled",
                        modifier = Modifier.testTag("row_haptic_feedback_enabled"),
                    )
                    RippoSectionDivider()
                    SettingsMultiChoiceRow(
                        title = "数字红点提醒类型",
                        dialogDescription = "选择需要计入应用内数字红点提醒的消息类别",
                        options = badgeReminderOptions,
                        selectedValues = selectedBadges,
                        emptySummaryText = "未启用",
                        dialogTestTag = "dialog_badge_reminder_types",
                        onToggle = { type ->
                            val next = if (type in selectedBadges) {
                                selectedBadges - type
                            } else {
                                selectedBadges + type
                            }
                            onBadgeReminderTypesChange(encodeBadgeReminderTypes(next))
                        },
                        modifier = Modifier.testTag("row_badge_reminder_types"),
                    )
                }
            }
        }
    }
}
