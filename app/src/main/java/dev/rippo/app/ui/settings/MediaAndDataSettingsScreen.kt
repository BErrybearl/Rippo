package dev.rippo.app.ui.settings

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoSectionDivider
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.media.ImageQuality
import dev.rippo.app.data.media.UploadQuality
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.ui.detail.CommentImageDisplay
import dev.rippo.app.ui.media.VideoQuality
import kotlin.math.abs

/**
 * Media & Download / Local Data & Cache / About Rippo settings sub-screens.
 *
 * Each [SettingsCategory] renders only its own section(s) (MEDIA, DATA_CACHE or ABOUT).
 * All single-choice preferences use airy [SettingsSingleChoiceRow] popups (zero tap-to-cycle
 * and zero inline chip walls).
 */
@Composable
fun MediaAndDataSettingsScreen(
    preferences: RippoPreferencesState,
    onUnwatermarkedOriginalSaveChange: (Boolean) -> Unit,
    onAutoPlayLivePhotoChange: (Boolean) -> Unit,
    onDefaultVideoSpeedChange: (Float) -> Unit,
    onHistoryRetentionDaysChange: (Int) -> Unit,
    onClearCache: () -> Unit,
    onExportDiagnosticLog: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    defaultVideoQualityLabel: String = "高清优先",
    onCycleVideoQuality: () -> Unit = {},
    cacheSizeText: String = "0 MB",
    appVersion: String = "0.1.0",
    screenTitle: String = "",
    category: SettingsCategory = SettingsCategory.MEDIA,
    onPreloadEnabledChange: (Boolean) -> Unit = {},
    onPreloadThresholdChange: (Int) -> Unit = {},
    onAutoPlayMediaModeChange: (String) -> Unit = {},
    onImageLoadQualityChange: (String) -> Unit = {},
    onLongPressVideoSpeedChange: (Float) -> Unit = {},
    onHomeTimelineCountChange: (String) -> Unit = {},
    onDisplayCommentImagesChange: (String) -> Unit = {},
    onUploadImageQualityChange: (String) -> Unit = {},
    onImproveLargeImageQualityChange: (Boolean) -> Unit = {},
    onOpenChangelog: () -> Unit = {},
    onDefaultVideoQualityChange: ((String) -> Unit)? = null,
    // R2-5：自「阅读习惯」迁入的视频播放开关。
    onVideoPlayDefaultFullscreenChange: (Boolean) -> Unit = {},
    onVideoGestureControlDisabledChange: (Boolean) -> Unit = {},
    onVideoAutoCloseOnEndChange: (Boolean) -> Unit = {},
    onVideoDoubleTapSeekEnabledChange: (Boolean) -> Unit = {},
    onDisableVideoAutoRotateChange: (Boolean) -> Unit = {},
    onHideMediaTopBarByDefaultChange: (Boolean) -> Unit = {},
) {
    var showLicense by remember { mutableStateOf(false) }
    if (showLicense) {
        OpenSourceLicenseScreen(onBack = { showLicense = false })
        return
    }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val videoQualityEntries = VideoQuality.entries
    val videoQualityOptions = videoQualityEntries.map { quality ->
        SettingsChoiceOption(
            value = quality,
            label = quality.label,
            testTag = "video_quality_option_${quality.name}",
        )
    }
    val selectedVideoQualityIndex = videoQualityEntries
        .indexOfFirst { it.label == defaultVideoQualityLabel }
        .takeIf { it >= 0 }
        ?: videoQualityEntries
            .indexOfFirst { it.name.equals(preferences.defaultVideoQuality.trim(), ignoreCase = true) }
            .coerceAtLeast(0)
    val selectedVideoQuality = videoQualityEntries[selectedVideoQualityIndex]

    // Compatibility bridge for legacy callers that only supply onCycleVideoQuality():
    // selecting a non-adjacent VideoQuality advances step-by-step once the caller updates state.
    // Callers passing onDefaultVideoQualityChange get an immediate direct write instead.
    var pendingVideoQualityTarget by remember { mutableStateOf<VideoQuality?>(null) }
    var lastCycledFromIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(selectedVideoQualityIndex, pendingVideoQualityTarget) {
        val target = pendingVideoQualityTarget ?: return@LaunchedEffect
        if (onDefaultVideoQualityChange != null || selectedVideoQuality == target) {
            pendingVideoQualityTarget = null
            lastCycledFromIndex = -1
        } else if (selectedVideoQualityIndex != lastCycledFromIndex) {
            lastCycledFromIndex = selectedVideoQualityIndex
            onCycleVideoQuality()
        }
    }

    val preloadThresholdOptions = listOf(3, 5, 10, 15).map { threshold ->
        SettingsChoiceOption(
            value = threshold,
            label = "剩余 $threshold 条",
            testTag = "preload_threshold_option_$threshold",
        )
    }
    val selectedPreloadThreshold = preloadThresholdOptions
        .firstOrNull { it.value == preferences.preloadThreshold }?.value ?: 5

    val autoPlayMediaOptions = listOf(
        SettingsChoiceOption("NEVER", "从不", testTag = "auto_play_media_option_NEVER"),
        SettingsChoiceOption("WIFI", "仅 Wi-Fi", testTag = "auto_play_media_option_WIFI"),
        SettingsChoiceOption("ALWAYS", "始终", testTag = "auto_play_media_option_ALWAYS"),
    )
    val selectedAutoPlayMedia = autoPlayMediaOptions
        .firstOrNull { it.value.equals(preferences.autoPlayMediaMode.trim(), ignoreCase = true) }
        ?.value ?: "WIFI"

    val imageQualityOptions = ImageQuality.entries.map { quality ->
        SettingsChoiceOption(
            value = quality.name,
            label = quality.label,
            testTag = "image_load_quality_option_${quality.name}",
        )
    }
    val selectedImageQuality = imageQualityOptions
        .firstOrNull { it.value.equals(preferences.imageLoadQuality.trim(), ignoreCase = true) }
        ?.value ?: ImageQuality.AUTO.name

    val homeTimelineCountOptions = listOf(
        SettingsChoiceOption("AUTO", "自动(0)", testTag = "home_timeline_count_option_AUTO"),
        SettingsChoiceOption("20", "20 条", testTag = "home_timeline_count_option_20"),
        SettingsChoiceOption("30", "30 条", testTag = "home_timeline_count_option_30"),
        SettingsChoiceOption("50", "50 条", testTag = "home_timeline_count_option_50"),
    )
    val selectedHomeTimelineCount = when (val raw = preferences.homeTimelineCount.trim().uppercase()) {
        "0", "AUTO", "" -> "AUTO"
        "20", "30", "50" -> raw
        else -> "AUTO"
    }

    val commentImageOptions = CommentImageDisplay.entries.map { option ->
        SettingsChoiceOption(
            value = option.name,
            label = option.label,
            testTag = "comment_image_option_${option.name}",
        )
    }
    val selectedCommentImage = commentImageOptions
        .firstOrNull { it.value.equals(preferences.displayCommentImages.trim(), ignoreCase = true) }
        ?.value ?: CommentImageDisplay.FOLLOW_POST.name

    val uploadQualityOptions = UploadQuality.entries.map { quality ->
        SettingsChoiceOption(
            value = quality.name,
            label = quality.label,
            testTag = "upload_image_quality_option_${quality.name}",
        )
    }
    val selectedUploadQuality = UploadQuality.fromStoredValue(preferences.uploadImageQuality).name

    val speedValues = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    val speedOptions = speedValues.map { speed ->
        SettingsChoiceOption(
            value = speed,
            label = "${speed}x",
            testTag = "speed_option_$speed",
        )
    }
    val selectedSpeed = speedValues.minByOrNull { abs(preferences.defaultVideoSpeed - it) } ?: 1.0f

    val longPressSpeedValues = listOf(2.0f, 3.0f)
    val longPressSpeedOptions = longPressSpeedValues.map { speed ->
        SettingsChoiceOption(
            value = speed,
            label = "${speed}×",
            testTag = "long_press_speed_option_$speed",
        )
    }
    val selectedLongPressSpeed = longPressSpeedValues
        .minByOrNull { abs(preferences.longPressVideoSpeed - it) } ?: 2.0f

    val retentionOptions = listOf(
        SettingsChoiceOption(7, "7 天", testTag = "retention_option_7"),
        SettingsChoiceOption(30, "30 天", testTag = "retention_option_30"),
        SettingsChoiceOption(90, "90 天", testTag = "retention_option_90"),
        SettingsChoiceOption(0, "永久保留", testTag = "retention_option_0"),
    )
    val selectedRetention = retentionOptions
        .firstOrNull { it.value == preferences.historyRetentionDays }?.value ?: 30

    val resolvedTitle = screenTitle.ifBlank { category.title }

    SettingsScaffold(
        title = resolvedTitle,
        onBack = onBack,
        modifier = modifier
    ) { padding ->
        SettingsLazyColumn(
            contentPadding = padding,
            testTag = "media_settings_list",
            listContentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(SettingsSectionSpacing),
        ) {
            when (category) {
                SettingsCategory.MEDIA -> {
                    item {
                        RippoSectionGroup(
                            title = "图片与视频",
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            SettingsToggleRow(
                                title = "保存图片时默认保存原图",
                                subtitle = "存图与批量保存时优先解析无水印原图地址",
                                checked = preferences.unwatermarkedOriginalSave,
                                onCheckedChange = onUnwatermarkedOriginalSaveChange,
                                switchTestTag = "toggle_unwatermarked_save",
                            )
                            RippoSectionDivider()
                            SettingsToggleRow(
                                title = "实况图自动播放",
                                subtitle = "看图器中自动播放微博 Live Photo 动态效果",
                                checked = preferences.autoPlayLivePhoto,
                                onCheckedChange = onAutoPlayLivePhotoChange,
                                switchTestTag = "toggle_autoplay_live_photo",
                            )
                            RippoSectionDivider()
                            SettingsSingleChoiceRow(
                                title = "视频播放优先质量",
                                dialogDescription = "视频播放时优先选择的清晰度档位",
                                options = videoQualityOptions,
                                selectedValue = selectedVideoQuality,
                                dialogTestTag = "dialog_video_quality",
                                onSelect = { chosen ->
                                    if (onDefaultVideoQualityChange != null) {
                                        onDefaultVideoQualityChange(chosen.name)
                                    } else if (chosen != selectedVideoQuality) {
                                        pendingVideoQualityTarget = chosen
                                        lastCycledFromIndex = selectedVideoQualityIndex
                                        onCycleVideoQuality()
                                    }
                                },
                                modifier = Modifier.testTag("row_video_quality"),
                            )
                            RippoSectionDivider()
                            SettingsSingleChoiceRow(
                                title = "自动播放视频和动图",
                                options = autoPlayMediaOptions,
                                selectedValue = selectedAutoPlayMedia,
                                dialogTestTag = "dialog_auto_play_media_mode",
                                onSelect = onAutoPlayMediaModeChange,
                                modifier = Modifier.testTag("row_auto_play_media_mode"),
                            )
                            RippoSectionDivider()
                            SettingsSingleChoiceRow(
                                title = "微博图片加载质量",
                                options = imageQualityOptions,
                                selectedValue = selectedImageQuality,
                                dialogTestTag = "dialog_image_load_quality",
                                onSelect = onImageLoadQualityChange,
                                modifier = Modifier.testTag("row_image_load_quality"),
                            )
                            RippoSectionDivider()
                            SettingsSingleChoiceRow(
                                title = "显示评论图片",
                                options = commentImageOptions,
                                selectedValue = selectedCommentImage,
                                dialogTestTag = "dialog_display_comment_images",
                                onSelect = onDisplayCommentImagesChange,
                                modifier = Modifier.testTag("row_display_comment_images"),
                            )
                            RippoSectionDivider()
                            SettingsSingleChoiceRow(
                                title = "图片上传的默认质量",
                                options = uploadQualityOptions,
                                selectedValue = selectedUploadQuality,
                                dialogTestTag = "dialog_upload_image_quality",
                                onSelect = onUploadImageQualityChange,
                                modifier = Modifier.testTag("row_upload_image_quality"),
                            )
                            RippoSectionDivider()
                            SettingsToggleRow(
                                title = "改善查看大图时的显示质量",
                                subtitle = "启用 ARGB_8888 高精度解码，提升细节锐度（略增内存）",
                                checked = preferences.improveLargeImageQuality,
                                onCheckedChange = onImproveLargeImageQualityChange,
                                switchTestTag = "toggle_improve_large_image_quality",
                                modifier = Modifier.testTag("row_improve_large_image_quality"),
                            )
                        }
                    }
                    item {
                        RippoSectionGroup(
                            title = "预读与加载",
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            SettingsToggleRow(
                                title = "预读模式",
                                subtitle = "接近列表底部时提前加载下一页",
                                checked = preferences.preloadEnabled,
                                onCheckedChange = onPreloadEnabledChange,
                                switchTestTag = "toggle_preload_enabled",
                            )
                            RippoSectionDivider()
                            SettingsSingleChoiceRow(
                                title = "预读阈值（剩余条数）",
                                options = preloadThresholdOptions,
                                selectedValue = selectedPreloadThreshold,
                                dialogTestTag = "dialog_preload_threshold",
                                onSelect = onPreloadThresholdChange,
                                modifier = Modifier.testTag("row_preload_threshold"),
                            )
                            RippoSectionDivider()
                            SettingsSingleChoiceRow(
                                title = "首页加载微博条数",
                                options = homeTimelineCountOptions,
                                selectedValue = selectedHomeTimelineCount,
                                dialogTestTag = "dialog_home_timeline_count",
                                onSelect = onHomeTimelineCountChange,
                                modifier = Modifier.testTag("row_home_timeline_count"),
                            )
                        }
                    }
                    item {
                        RippoSectionGroup(
                            title = "播放倍速",
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            SettingsSingleChoiceRow(
                                title = "默认播放倍速",
                                dialogDescription = "新建视频播放时自动应用当前记住的倍速（0.5x – 2.0x）",
                                options = speedOptions,
                                selectedValue = selectedSpeed,
                                dialogTestTag = "dialog_default_video_speed",
                                onSelect = onDefaultVideoSpeedChange,
                                modifier = Modifier.testTag("row_default_video_speed"),
                            )
                            RippoSectionDivider()
                            SettingsSingleChoiceRow(
                                title = "长按加速倍速",
                                dialogDescription = "按住视频期间使用加速倍速，松手后恢复当前播放倍速",
                                options = longPressSpeedOptions,
                                selectedValue = selectedLongPressSpeed,
                                dialogTestTag = "dialog_long_press_video_speed",
                                onSelect = onLongPressVideoSpeedChange,
                                modifier = Modifier.testTag("row_long_press_video_speed"),
                            )
                        }
                    }
                    item {
                        RippoSectionGroup(
                            title = "视频播放",
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            SettingsToggleRow(
                                title = "视频播放默认全屏",
                                subtitle = "打开视频播放器时自动进入全屏播放模式",
                                checked = preferences.videoPlayDefaultFullscreen,
                                onCheckedChange = onVideoPlayDefaultFullscreenChange,
                                switchTestTag = "toggle_video_play_default_fullscreen",
                                modifier = Modifier.testTag("row_video_play_default_fullscreen"),
                            )
                            RippoSectionDivider()
                            SettingsToggleRow(
                                title = "禁止视频手势控制",
                                subtitle = "关闭播放器内的亮度 / 音量 / 进度滑动手势，防止误触",
                                checked = preferences.videoGestureControlDisabled,
                                onCheckedChange = onVideoGestureControlDisabledChange,
                                switchTestTag = "toggle_video_gesture_control_disabled",
                                modifier = Modifier.testTag("row_video_gesture_control_disabled"),
                            )
                            RippoSectionDivider()
                            SettingsToggleRow(
                                title = "视频播放完毕后自动关闭",
                                subtitle = "视频自然播放结束后自动退出播放器",
                                checked = preferences.videoAutoCloseOnEnd,
                                onCheckedChange = onVideoAutoCloseOnEndChange,
                                switchTestTag = "toggle_video_auto_close_on_end",
                                modifier = Modifier.testTag("row_video_auto_close_on_end"),
                            )
                            RippoSectionDivider()
                            SettingsToggleRow(
                                title = "双击分区快进 / 快退",
                                subtitle = "左 1/3 后退 5 秒、中 1/3 播放/暂停、右 1/3 前进 5 秒",
                                checked = preferences.videoDoubleTapSeekEnabled,
                                onCheckedChange = onVideoDoubleTapSeekEnabledChange,
                                switchTestTag = "toggle_video_double_tap_seek_enabled",
                                modifier = Modifier.testTag("row_video_double_tap_seek_enabled"),
                            )
                            RippoSectionDivider()
                            SettingsToggleRow(
                                title = "禁用视频自动旋转",
                                subtitle = "关闭随设备倾斜自动横竖屏，保留底栏手动全屏旋转按钮",
                                checked = preferences.disableVideoAutoRotate,
                                onCheckedChange = onDisableVideoAutoRotateChange,
                                switchTestTag = "toggle_disable_video_auto_rotate",
                                modifier = Modifier.testTag("row_disable_video_auto_rotate"),
                            )
                            RippoSectionDivider()
                            SettingsToggleRow(
                                title = "看图/视频默认隐藏顶栏",
                                subtitle = "打开图片或视频时默认隐去顶栏与工具条，单击屏幕呼出",
                                checked = preferences.hideMediaTopBarByDefault,
                                onCheckedChange = onHideMediaTopBarByDefaultChange,
                                switchTestTag = "toggle_hide_media_top_bar_by_default",
                                modifier = Modifier.testTag("row_hide_media_top_bar_by_default"),
                            )
                        }
                    }
                }

                SettingsCategory.DATA_CACHE -> {
                    item {
                        RippoSectionGroup(
                            title = "数据与缓存",
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            SettingsSingleChoiceRow(
                                title = "本地浏览历史保留天数",
                                dialogDescription = "超出所选天数的本地浏览记录将自动清理，仅保存在手机本地",
                                options = retentionOptions,
                                selectedValue = selectedRetention,
                                dialogTestTag = "dialog_history_retention_days",
                                onSelect = onHistoryRetentionDaysChange,
                                modifier = Modifier.testTag("row_history_retention_days"),
                            )
                            RippoSectionDivider()
                            SettingsNavRow(
                                title = "清理图片与视频缓存",
                                value = cacheSizeText,
                                onClick = onClearCache,
                                modifier = Modifier.testTag("row_clear_cache"),
                            )
                        }
                    }
                }

                SettingsCategory.ABOUT -> {
                    item {
                        RippoSectionGroup(
                            title = "关于与分享",
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            SettingsNavRow(
                                title = "Rippo 版本",
                                value = "v$appVersion",
                                onClick = {
                                    clipboard.setText(
                                        AnnotatedString("Rippo v$appVersion · 构建信息：$appVersion")
                                    )
                                    Toast.makeText(context, "已复制版本信息", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.testTag("row_about_version"),
                            )
                            RippoSectionDivider()
                            SettingsNavRow(
                                title = "历史版本",
                                subtitle = "查看本地更新日志",
                                value = "查看",
                                onClick = onOpenChangelog,
                                modifier = Modifier.testTag("row_changelog"),
                            )
                            RippoSectionDivider()
                            SettingsNavRow(
                                title = "开源许可与第三方声明",
                                value = "查看",
                                onClick = { showLicense = true },
                                modifier = Modifier.testTag("row_open_source_license"),
                            )
                            RippoSectionDivider()
                            SettingsNavRow(
                                title = "导出脱敏诊断日志",
                                value = "导出",
                                onClick = onExportDiagnosticLog,
                                modifier = Modifier.testTag("row_export_diagnostic_log"),
                            )
                            RippoSectionDivider()
                            SettingsNavRow(
                                title = "分享 Rippo",
                                subtitle = "通过系统分享把 Rippo 推荐给朋友",
                                value = "分享",
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(
                                            Intent.EXTRA_TEXT,
                                            "Rippo — 轻巧流畅的微博客户端，推荐你也试试。"
                                        )
                                    }
                                    runCatching {
                                        context.startActivity(
                                            Intent.createChooser(shareIntent, "分享 Rippo")
                                        )
                                    }.onFailure {
                                        Toast.makeText(context, "未找到可用的分享应用", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.testTag("row_share_rippo"),
                            )
                        }
                    }
                }

                else -> Unit
            }
        }
    }
}

@Composable
private fun OpenSourceLicenseScreen(onBack: () -> Unit) {
    SettingsScaffold(title = "开源许可与第三方声明", onBack = onBack) { padding ->
        SettingsLazyColumn(
            contentPadding = padding,
            testTag = "license_list",
            listContentPadding = PaddingValues(vertical = 12.dp),
        ) {
            item {
                Text(
                    text = "下列第三方开源组件通过公开依赖独立接入，仍适用各自许可证，版权归原作者所有。",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalRippoThemeTokens.current.textPrimary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            item {
                Text(
                    text = "洁净室说明：Rippo 的业务实现与视觉素材独立编写、绘制；未复制、改写或反编译其他微博客户端的源码、资源或安装包。",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalRippoThemeTokens.current.textSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            item {
                Text(
                    text = "第三方组件：Kotlin（Apache-2.0）、Jetpack Compose / AndroidX（Apache-2.0）、OkHttp（Apache-2.0）、kotlinx.serialization（Apache-2.0）、Coil 3（Apache-2.0）、AndroidX Media3（Apache-2.0）、Room（Apache-2.0）、DataStore（Apache-2.0）、Robolectric（MIT，仅测试依赖）。许可证以组件随附文件及上游发布信息为准。",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalRippoThemeTokens.current.textPrimary,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("license_notice_text"),
                )
            }
        }
    }
}
