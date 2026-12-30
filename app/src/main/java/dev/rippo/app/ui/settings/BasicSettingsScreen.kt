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
import dev.rippo.app.data.media.SavePathOptions

/**
 * 「二级页面滑动后退」方向策略（§W5D-2）。
 *
 * [DISABLED] 对应既有 `predictive_back_enabled = false`；[RIGHT] / [BOTH] 为方向策略。
 */
enum class PredictiveBackMode(val label: String) {
    RIGHT("向右"),
    BOTH("左右"),
    DISABLED("禁用"),
}

/**
 * 「基本设置」子页的纯数据状态（不直接读 DataStore，由调用方映射 RippoPreferencesState）。
 */
data class BasicSettingsUiState(
    val predictiveBackMode: PredictiveBackMode = PredictiveBackMode.BOTH,
    /** 「防止重复保存图片」：MediaDownloadManager 按稳定文件名先查重。 */
    val preventDuplicateImageSave: Boolean = false,
    val clickImageToReturn: Boolean = true,
    val dragImageToReturn: Boolean = true,
    /** Coil 图片缓存实时体积文案（如 "12.3 MB"）。 */
    val imageCacheSizeText: String = "0 MB",
    val homeBackExitDirectly: Boolean = false,
    val imageSavePath: String = SavePathOptions.DEFAULT_IMAGE_PATH,
    val videoSavePath: String = SavePathOptions.DEFAULT_VIDEO_PATH,
    val useInAppBrowser: Boolean = false,
    val useCustomTabs: Boolean = false,
    val forceInAppBrowserNightMode: Boolean = false,
    val optimizeInAppBrowserShortLinks: Boolean = true,
)

/**
 * 「基本设置」子页（§W5D-2 / §W5E-3）。
 *
 * 纯 state + callbacks 组件：不直接读 DataStore / 不直接访问缓存。
 * 覆盖：二级页面滑动后退、首页直接退出、图片返回与防重、图片/视频保存路径、
 * 清除图片缓存以及内置浏览器 / Custom Tabs 偏好。
 */
@Composable
fun BasicSettingsScreen(
    state: BasicSettingsUiState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onPredictiveBackModeChange: (PredictiveBackMode) -> Unit = {},
    onPreventDuplicateImageSaveChange: (Boolean) -> Unit = {},
    onClickImageToReturnChange: (Boolean) -> Unit = {},
    onDragImageToReturnChange: (Boolean) -> Unit = {},
    onClearImageCache: () -> Unit = {},
    onHomeBackExitDirectlyChange: (Boolean) -> Unit = {},
    onImageSavePathChange: (String) -> Unit = {},
    onVideoSavePathChange: (String) -> Unit = {},
    onUseInAppBrowserChange: (Boolean) -> Unit = {},
    onUseCustomTabsChange: (Boolean) -> Unit = {},
    onForceInAppBrowserNightModeChange: (Boolean) -> Unit = {},
    onOptimizeInAppBrowserShortLinksChange: (Boolean) -> Unit = {},
) {
    val predictiveBackOptions = PredictiveBackMode.entries.map { mode ->
        SettingsChoiceOption(
            value = mode,
            label = mode.label,
            testTag = "predictive_back_option_${mode.name}",
        )
    }
    val imagePathOptions = SavePathOptions.imageOptions.map { option ->
        SettingsChoiceOption(
            value = option.relativePath,
            label = option.label,
            testTag = "image_save_path_option_${option.relativePath}",
        )
    }
    val videoPathOptions = SavePathOptions.videoOptions.map { option ->
        SettingsChoiceOption(
            value = option.relativePath,
            label = option.label,
            testTag = "video_save_path_option_${option.relativePath}",
        )
    }
    val resolvedImagePath = SavePathOptions.resolveImagePath(state.imageSavePath)
    val resolvedVideoPath = SavePathOptions.resolveVideoPath(state.videoSavePath)

    SettingsScaffold(
        title = "基本设置",
        onBack = onBack,
        modifier = modifier.testTag("basic_settings_screen"),
    ) { padding ->
        SettingsLazyColumn(
            contentPadding = padding,
            testTag = "basic_settings_list",
            listContentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(SettingsSectionSpacing),
        ) {
            item {
                RippoSectionGroup(
                    title = "返回手势与退出",
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    SettingsSingleChoiceRow(
                        title = "二级页面滑动后退",
                        options = predictiveBackOptions,
                        selectedValue = state.predictiveBackMode,
                        dialogTestTag = "dialog_predictive_back_mode",
                        onSelect = onPredictiveBackModeChange,
                        modifier = Modifier.testTag("row_predictive_back_mode"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "首页按返回键直接退出",
                        subtitle = "关闭后台驻留，在首页按返回键直接退出应用",
                        checked = state.homeBackExitDirectly,
                        onCheckedChange = onHomeBackExitDirectlyChange,
                        switchTestTag = "toggle_home_back_exit_directly",
                        modifier = Modifier.testTag("row_home_back_exit_directly"),
                    )
                }
            }

            item {
                RippoSectionGroup(
                    title = "图片",
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    SettingsToggleRow(
                        title = "防止重复保存图片",
                        subtitle = "按图片 ID / URL 哈希生成稳定文件名，已存在则复用，不再落盘副本",
                        checked = state.preventDuplicateImageSave,
                        onCheckedChange = onPreventDuplicateImageSaveChange,
                        switchTestTag = "toggle_prevent_duplicate_image_save",
                        modifier = Modifier.testTag("row_prevent_duplicate_image_save"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "点击图片返回",
                        subtitle = "看图时单击图片直接退出",
                        checked = state.clickImageToReturn,
                        onCheckedChange = onClickImageToReturnChange,
                        switchTestTag = "toggle_click_image_to_return",
                        modifier = Modifier.testTag("row_click_image_to_return"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "拖拽图片返回",
                        subtitle = "看图时下拉图片关闭",
                        checked = state.dragImageToReturn,
                        onCheckedChange = onDragImageToReturnChange,
                        switchTestTag = "toggle_drag_image_to_return",
                        modifier = Modifier.testTag("row_drag_image_to_return"),
                    )
                }
            }

            item {
                RippoSectionGroup(
                    title = "保存路径",
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    SettingsSingleChoiceRow(
                        title = "图片保存路径",
                        dialogDescription = "基于 MediaStore RELATIVE_PATH，无需外部存储权限",
                        options = imagePathOptions,
                        selectedValue = resolvedImagePath,
                        selectedLabelOverride = state.imageSavePath.ifBlank { resolvedImagePath },
                        dialogTestTag = "dialog_image_save_path",
                        onSelect = onImageSavePathChange,
                        modifier = Modifier.testTag("row_image_save_path"),
                    )
                    RippoSectionDivider()
                    SettingsSingleChoiceRow(
                        title = "视频保存路径",
                        dialogDescription = "基于 MediaStore RELATIVE_PATH，无需外部存储权限",
                        options = videoPathOptions,
                        selectedValue = resolvedVideoPath,
                        selectedLabelOverride = state.videoSavePath.ifBlank { resolvedVideoPath },
                        dialogTestTag = "dialog_video_save_path",
                        onSelect = onVideoSavePathChange,
                        modifier = Modifier.testTag("row_video_save_path"),
                    )
                }
            }

            item {
                RippoSectionGroup(
                    title = "浏览器",
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    SettingsToggleRow(
                        title = "使用内置浏览器",
                        subtitle = "在应用内轻量 WebView 中打开外部链接",
                        checked = state.useInAppBrowser,
                        onCheckedChange = onUseInAppBrowserChange,
                        switchTestTag = "toggle_use_in_app_browser",
                        modifier = Modifier.testTag("row_use_in_app_browser"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "使用 Custom Tabs",
                        subtitle = "调用外部浏览器时附加主题色标题栏",
                        checked = state.useCustomTabs,
                        onCheckedChange = onUseCustomTabsChange,
                        switchTestTag = "toggle_use_custom_tabs",
                        modifier = Modifier.testTag("row_use_custom_tabs"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "强制内置浏览器跟随夜间模式",
                        subtitle = "深色 / 纯黑主题下在内置浏览器中启用暗色渲染",
                        checked = state.forceInAppBrowserNightMode,
                        onCheckedChange = onForceInAppBrowserNightModeChange,
                        switchTestTag = "toggle_force_in_app_browser_night_mode",
                        modifier = Modifier.testTag("row_force_in_app_browser_night_mode"),
                    )
                    RippoSectionDivider()
                    SettingsToggleRow(
                        title = "优化内置浏览器短链跳转",
                        subtitle = "内置浏览器中自动规范化短链与微博网页地址",
                        checked = state.optimizeInAppBrowserShortLinks,
                        onCheckedChange = onOptimizeInAppBrowserShortLinksChange,
                        switchTestTag = "toggle_optimize_in_app_browser_short_links",
                        modifier = Modifier.testTag("row_optimize_in_app_browser_short_links"),
                    )
                }
            }
        }
    }
}
