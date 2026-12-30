package dev.rippo.app.ui.media

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.provider.Settings
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.EaseChromeEnter
import dev.rippo.app.core.theme.EaseChromeExit
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.media.WeiboMediaHeaders
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 视频清晰度档位 */
enum class VideoQuality(val label: String, val shortLabel: String) {
    SD("流畅 480P", "SD"),
    HD("高清 720P", "HD"),
    FULL_HD("超清 1080P", "1080p")
}

/** 单个清晰度播放流描述 */
data class VideoQualitySource(
    val quality: VideoQuality,
    val url: String
)

/** 播放器当前激活的手势类型 */
enum class ActiveGestureKind {
    NONE,
    BRIGHTNESS,
    VOLUME,
    SEEK,
    SPEED_BOOST
}

/** 垂直滑动手势所属屏幕分区（左半区调亮度，右半区调音量） */
enum class GestureZone {
    LEFT,
    RIGHT
}

/** 双击手势分区：左 1/3 快退 5s、中 1/3 播放/暂停、右 1/3 快进 5s */
enum class VideoDoubleTapZone {
    LEFT,
    CENTER,
    RIGHT
}

/** 支持的视频倍速档位（0.5x ~ 3.0x） */
val VIDEO_SPEED_OPTIONS: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f)

const val MIN_VIDEO_SPEED: Float = 0.5f
const val MAX_VIDEO_SPEED: Float = 3.0f

/** 双击快进/快退步长 */
const val VIDEO_DOUBLE_TAP_SEEK_STEP_MS: Long = 5_000L

/** 长按加速期间下滑锁存所需位移 */
const val VIDEO_LONG_PRESS_LOCK_DRAG_DP: Float = 48f

/** 控制条无操作自动隐藏延时 */
const val VIDEO_CONTROLS_AUTO_HIDE_MS: Long = 3_000L

/**
 * 轻量视频播放器纯状态模型（无硬件编解码器依赖，便于 JVM/Robolectric 单测）。
 */
data class VideoPlayerUiState(
    val media: RippoMedia,
    val title: String = "",
    val availableQualities: List<VideoQualitySource> = emptyList(),
    val selectedQuality: VideoQuality = VideoQuality.HD,
    val playbackSpeed: Float = 1.0f,
    val isPlaying: Boolean = true,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val brightness: Float = 0.5f,
    val volume: Float = 0.7f,
    val controlsVisible: Boolean = true,
    val isFullscreen: Boolean = false,
    val activeGesture: ActiveGestureKind = ActiveGestureKind.NONE,
    val seekPreviewMs: Long? = null,
    val seekRequestToken: Long = 0L,
    val errorMessage: String? = null,
    /** 直播流：禁用全部倍速/快进手势，effectivePlaybackSpeed 恒为 1.0x */
    val isLive: Boolean = false,
    /** 长按加速按住中（松手即回落原本倍速） */
    val longPressBoostActive: Boolean = false,
    /** 长按加速已锁存（松手后仍保持 boostSpeed，直到主动解锁） */
    val longPressBoostLocked: Boolean = false,
    /** 长按加速倍速（来自 longPressVideoSpeed 偏好，默认 2.0x） */
    val longPressBoostSpeed: Float = 2.0f,
    /** 横滑进度拖拽中（用于清理兜底） */
    val scrubbing: Boolean = false
) {
    /** 当前选中清晰度对应的流地址（回退至 originalUrl / liveVideoUrl）；微博 CDN 的 http 链升 https */
    val activeStreamUrl: String
        get() = WeiboMediaHeaders.upgradeToHttps(
            resolvedQualitySources().firstOrNull { it.quality == selectedQuality }?.url
                ?: media.originalUrl.ifBlank { media.liveVideoUrl.orEmpty() }
        )

    /** 展示用进度位置（横滑拖拽中优先显示预览进度） */
    val effectivePositionMs: Long
        get() = seekPreviewMs ?: positionMs

    /**
     * 实际播放倍速：直播恒 1.0x；长按加速按住或已锁存期间用 boostSpeed；
     * 其余时间用用户选择的 playbackSpeed。长按加速绝不写回 onSpeedChanged。
     */
    val effectivePlaybackSpeed: Float
        get() = when {
            isLive -> 1f
            longPressBoostActive || longPressBoostLocked -> clampVideoSpeed(longPressBoostSpeed)
            else -> clampVideoSpeed(playbackSpeed)
        }

    /** 返回补齐后的清晰度列表，确保始终可切换 SD / HD / 1080p */
    fun resolvedQualitySources(): List<VideoQualitySource> {
        if (availableQualities.isNotEmpty()) return availableQualities
        return defaultVideoQualitySources(media)
    }
}

/** 播放器交互回调 */
data class VideoPlayerCallbacks(
    val onBack: () -> Unit = {},
    val onQualitySelected: (VideoQualitySource) -> Unit = {},
    val onSpeedChanged: (Float) -> Unit = {},
    val onDownloadClick: (RippoMedia, VideoQuality) -> Unit = { _, _ -> },
    val onPlayPauseChange: (Boolean) -> Unit = {},
    val onSeekTo: (Long) -> Unit = {},
    val onBrightnessChanged: (Float) -> Unit = {},
    val onVolumeChanged: (Float) -> Unit = {},
    val onFullscreenToggle: (Boolean) -> Unit = {},
    val onProgressChanged: (positionMs: Long, durationMs: Long) -> Unit = { _, _ -> }
)

/** 生成默认 SD / HD / 1080p 清晰度列表（基于 RippoMedia 现有地址回退；微博 CDN 的 http 链升 https） */
fun defaultVideoQualitySources(media: RippoMedia): List<VideoQualitySource> {
    val primaryUrl = WeiboMediaHeaders.upgradeToHttps(
        media.originalUrl.ifBlank { media.liveVideoUrl.orEmpty() }
    )
    val hdUrl = WeiboMediaHeaders.upgradeToHttps(media.hdStreamUrl).ifBlank { primaryUrl }
    val fullHdUrl = WeiboMediaHeaders.upgradeToHttps(media.fullHdStreamUrl).ifBlank { hdUrl }
    val sdUrl = WeiboMediaHeaders.upgradeToHttps(media.sdStreamUrl).ifBlank {
        WeiboMediaHeaders.upgradeToHttps(
            media.thumbnailUrl.takeIf { it.endsWith(".mp4", ignoreCase = true) } ?: primaryUrl
        )
    }
    return listOf(
        VideoQualitySource(VideoQuality.SD, sdUrl),
        VideoQualitySource(VideoQuality.HD, hdUrl),
        VideoQualitySource(VideoQuality.FULL_HD, fullHdUrl)
    )
}

/** 清晰度列表是否真的对应多路不同码流（全部指向同一地址即视为单一码流，用于诚实提示）。 */
fun hasDistinctQualityStreams(sources: List<VideoQualitySource>): Boolean =
    sources.map { it.url }.filter { it.isNotBlank() }.distinct().size > 1

/**
 * ExoPlayer 拉流应带的请求头：微博 CDN（sinaimg.cn / weibocdn.com）返回
 * `Referer: https://weibo.com/` + UA，其余链返回空表；绝不带会话 Cookie。
 */
fun mediaRequestPropertiesFor(url: String): Map<String, String> =
    WeiboMediaHeaders.headersFor(url)

/** 将倍速限制在 0.5x ~ 3.0x 合法区间 */
fun clampVideoSpeed(speed: Float): Float = speed.coerceIn(MIN_VIDEO_SPEED, MAX_VIDEO_SPEED)

/** 格式化倍速文案（例如 `1.0x`、`1.25x`） */
fun formatSpeedLabel(speed: Float): String {
    val clamped = clampVideoSpeed(speed)
    val roundedTwo = (clamped * 100f).roundToInt()
    return when {
        roundedTwo % 100 == 0 -> "${roundedTwo / 100}.0x"
        roundedTwo % 10 == 0 -> "${roundedTwo / 100}.${(roundedTwo / 10) % 10}x"
        else -> "${roundedTwo / 100}.${(roundedTwo % 100).toString().padStart(2, '0')}x"
    }
}

/** 将毫秒时长格式化为 `mm:ss` 或 `h:mm:ss` */
fun formatDurationMs(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

/**
 * 纯 Kotlin 手势数学工具：亮度、音量与横滑进度计算，可直接在 JVM 下单测。
 */
object VideoGestureMath {

    /** 根据触摸起点 X 坐标判定左侧（亮度）或右侧（音量）区域 */
    fun resolveVerticalGestureZone(startX: Float, containerWidthPx: Float): GestureZone {
        if (containerWidthPx <= 0f) return GestureZone.LEFT
        return if (startX < containerWidthPx / 2f) GestureZone.LEFT else GestureZone.RIGHT
    }

    /** 根据垂直拖拽增量计算新亮度（上滑变亮，下滑变暗，限制在 0f..1f） */
    fun computeAdjustedBrightness(
        currentBrightness: Float,
        dragDeltaYPx: Float,
        containerHeightPx: Float,
        sensitivity: Float = 1.2f
    ): Float = computeVerticalRatio(currentBrightness, dragDeltaYPx, containerHeightPx, sensitivity)

    /** 根据垂直拖拽增量计算新音量（上滑增大，下滑减小，限制在 0f..1f） */
    fun computeAdjustedVolume(
        currentVolume: Float,
        dragDeltaYPx: Float,
        containerHeightPx: Float,
        sensitivity: Float = 1.2f
    ): Float = computeVerticalRatio(currentVolume, dragDeltaYPx, containerHeightPx, sensitivity)

    private fun computeVerticalRatio(
        current: Float,
        dragDeltaYPx: Float,
        containerHeightPx: Float,
        sensitivity: Float
    ): Float {
        val safeHeight = containerHeightPx.coerceAtLeast(1f)
        val delta = (-dragDeltaYPx / safeHeight) * sensitivity
        return (current + delta).coerceIn(0f, 1f)
    }

    /**
     * 根据水平累计位移计算目标播放进度（右滑快进，左滑快退，限制在 0L..durationMs）。
     * 单次横跨屏幕最大调节跨度默认封顶 90 秒，兼顾长视频精度与短视频顺手度。
     */
    fun computeSeekTargetMs(
        startPositionMs: Long,
        durationMs: Long,
        totalDragXPx: Float,
        containerWidthPx: Float,
        maxSeekSpanMs: Long = 90_000L
    ): Long {
        if (durationMs <= 0L) return 0L
        val safeWidth = containerWidthPx.coerceAtLeast(1f)
        val spanMs = minOf(durationMs, maxSeekSpanMs.coerceAtLeast(1L))
        val deltaMs = ((totalDragXPx / safeWidth) * spanMs).toLong()
        return (startPositionMs + deltaMs).coerceIn(0L, durationMs)
    }

    /** 3 分区双击：左 1/3 快退、中 1/3 播放暂停、右 1/3 快进 */
    fun resolveDoubleTapZone(clickX: Float, containerWidthPx: Float): VideoDoubleTapZone {
        if (containerWidthPx <= 0f) return VideoDoubleTapZone.CENTER
        val third = containerWidthPx / 3f
        return when {
            clickX < third -> VideoDoubleTapZone.LEFT
            clickX > containerWidthPx - third -> VideoDoubleTapZone.RIGHT
            else -> VideoDoubleTapZone.CENTER
        }
    }

    /** 双击快进/快退目标位置（夹在 0..durationMs） */
    fun computeDoubleTapSeekTargetMs(
        currentPositionMs: Long,
        durationMs: Long,
        forward: Boolean,
        stepMs: Long = VIDEO_DOUBLE_TAP_SEEK_STEP_MS
    ): Long {
        if (durationMs <= 0L) return 0L
        val delta = if (forward) stepMs else -stepMs
        return (currentPositionMs + delta).coerceIn(0L, durationMs)
    }

    /** 实际播放倍速：直播恒 1.0x；长按加速按住/锁存期间用 boostSpeed；否则回 playbackSpeed */
    fun computeEffectivePlaybackSpeed(
        isLive: Boolean,
        longPressBoostActive: Boolean,
        longPressBoostLocked: Boolean,
        boostSpeed: Float,
        playbackSpeed: Float
    ): Float = when {
        isLive -> 1f
        longPressBoostActive || longPressBoostLocked -> clampVideoSpeed(boostSpeed)
        else -> clampVideoSpeed(playbackSpeed)
    }
}

/**
 * Rippo轻量视频播放页：基于 AndroidX Media3 `ExoPlayer` + `PlayerView`。
 * - 左半屏上下滑调亮度、右半屏上下滑调音量、横滑调进度
 * - 顶栏提供清晰度选择（SD / HD / 1080p）、倍速选择（0.5x..3.0x 并触发倍速记忆回调）与一键下载按钮
 * - 支持传入自定义 [videoSurface] 以便无头 Robolectric 测试跳过硬件编解码器
 */
@Composable
fun VideoPlayerScreen(
    state: VideoPlayerUiState,
    callbacks: VideoPlayerCallbacks = VideoPlayerCallbacks(),
    modifier: Modifier = Modifier,
    applyPlatformSideEffects: Boolean = true,
    videoSurface: (@Composable (VideoPlayerUiState, Modifier) -> Unit)? = null,
    longPressBoostSpeed: Float = 2.0f,
    doubleTapSeekEnabled: Boolean = true,
    isLive: Boolean = false,
    /** W5E-3「视频播放默认全屏」：进入时 isFullscreen 初始为 true（底栏仍可手动切回）。 */
    startFullscreen: Boolean = false,
    /** W5E-3「禁止视频手势控制」：false 时禁用双击/拖动/长按手势，仅保留底栏/顶栏按钮且控制栏不自动隐藏。 */
    gesturesEnabled: Boolean = true,
    /** W5E-3「视频播放完毕后自动关闭」：播放到结尾时调用 callbacks.onBack()。 */
    autoCloseOnEnd: Boolean = false,
    /** §W5E-3「振动反馈」总开关：false 时关闭长按加速/锁存触觉反馈；默认 true = 现状。 */
    hapticFeedbackEnabled: Boolean = true,
    /** P2「禁用视频自动旋转」：true 时锁定当前屏幕方向禁用自动横竖屏，保留底栏手动全屏/旋转按钮。 */
    disableAutoRotate: Boolean = false,
    /** P2「看图/视频默认隐藏顶栏」：true 时视频打开默认隐藏顶栏/控制条，单击屏幕呼出（禁手势时仍常显）。 */
    hideTopBarByDefault: Boolean = false
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val boostSpeed = clampVideoSpeed(longPressBoostSpeed)
    val initialBrightness = remember(context, applyPlatformSideEffects) {
        if (applyPlatformSideEffects) {
            readCurrentWindowBrightness(context) ?: state.brightness
        } else {
            state.brightness
        }
    }
    val initialVolume = remember(context, applyPlatformSideEffects) {
        if (applyPlatformSideEffects) {
            readCurrentMediaStreamVolume(context) ?: state.volume
        } else {
            state.volume
        }
    }
    var uiState by remember {
        mutableStateOf(
            state.copy(
                brightness = initialBrightness,
                volume = initialVolume,
                longPressBoostSpeed = boostSpeed,
                isFullscreen = state.isFullscreen || startFullscreen,
                controlsVisible = when {
                    !gesturesEnabled -> true
                    hideTopBarByDefault -> false
                    else -> state.controlsVisible
                }
            )
        )
    }
    val liveStream = isLive || uiState.isLive
    var prevExternalState by remember { mutableStateOf(state) }
    var prevHideTopBarByDefault by remember { mutableStateOf(hideTopBarByDefault) }
    var manualFullscreenToggled by remember { mutableStateOf(false) }
    var hasAppliedOrientation by remember { mutableStateOf(false) }
    var hasBrightnessGesture by remember { mutableStateOf(false) }
    var hasVolumeGesture by remember { mutableStateOf(false) }

    var showQualityMenu by remember { mutableStateOf(false) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var transientHudMessage by remember { mutableStateOf<String?>(null) }
    var transientHudTick by remember { mutableStateOf(0) }
    var controlsInteractionTick by remember { mutableStateOf(0) }

    LaunchedEffect(transientHudTick) {
        if (transientHudMessage != null) {
            delay(1_500L)
            transientHudMessage = null
        }
    }

    // 3000ms 无操作自动隐藏；暂停 / 拖拽 / 菜单展开时挂起
    LaunchedEffect(
        uiState.controlsVisible,
        uiState.isPlaying,
        uiState.activeGesture,
        showQualityMenu,
        showSpeedMenu,
        controlsInteractionTick,
        gesturesEnabled
    ) {
        if (uiState.controlsVisible && uiState.isPlaying &&
            uiState.activeGesture == ActiveGestureKind.NONE &&
            !showQualityMenu && !showSpeedMenu && gesturesEnabled
        ) {
            delay(VIDEO_CONTROLS_AUTO_HIDE_MS)
            uiState = uiState.copy(controlsVisible = false)
        }
    }

    // 「禁止视频手势控制」开启时：控制栏常显，不再自动隐藏，用户仍可用顶栏/底栏按钮操作。
    LaunchedEffect(gesturesEnabled) {
        if (!gesturesEnabled && !uiState.controlsVisible) {
            uiState = uiState.copy(controlsVisible = true)
        }
    }

    LaunchedEffect(hideTopBarByDefault, gesturesEnabled) {
        if (hideTopBarByDefault != prevHideTopBarByDefault) {
            prevHideTopBarByDefault = hideTopBarByDefault
            if (gesturesEnabled) {
                uiState = uiState.copy(controlsVisible = !hideTopBarByDefault)
            }
        }
    }

    LaunchedEffect(longPressBoostSpeed) {
        uiState = uiState.copy(longPressBoostSpeed = clampVideoSpeed(longPressBoostSpeed))
    }

    // 仅同步外部受控状态中实际发生变更的字段，避免覆盖手势调节的本地亮度/音量/控制栏状态；
    // 切换视频（media.id 或 originalUrl 变化）时强制清零进度并重置播放状态与清晰度选择
    LaunchedEffect(state) {
        val prev = prevExternalState
        prevExternalState = state
        val mediaChanged = state.media.id != prev.media.id ||
            state.media.originalUrl != prev.media.originalUrl
        uiState = if (mediaChanged) {
            showQualityMenu = false
            showSpeedMenu = false
            uiState.copy(
                media = state.media,
                title = state.title,
                availableQualities = state.availableQualities,
                selectedQuality = state.selectedQuality,
                playbackSpeed = state.playbackSpeed,
                isPlaying = state.isPlaying,
                isBuffering = state.isBuffering,
                positionMs = 0L,
                durationMs = state.durationMs,
                brightness = if (state.brightness != prev.brightness) state.brightness else uiState.brightness,
                volume = if (state.volume != prev.volume) state.volume else uiState.volume,
                controlsVisible = if (state.controlsVisible != prev.controlsVisible) state.controlsVisible else uiState.controlsVisible,
                isFullscreen = if (state.isFullscreen != prev.isFullscreen) state.isFullscreen else uiState.isFullscreen,
                activeGesture = ActiveGestureKind.NONE,
                seekPreviewMs = null,
                errorMessage = state.errorMessage,
                isLive = state.isLive,
                longPressBoostActive = false,
                longPressBoostLocked = false,
                scrubbing = false
            )
        } else {
            uiState.copy(
                media = state.media,
                title = state.title,
                availableQualities = state.availableQualities,
                selectedQuality = if (state.selectedQuality != prev.selectedQuality) state.selectedQuality else uiState.selectedQuality,
                playbackSpeed = if (state.playbackSpeed != prev.playbackSpeed) state.playbackSpeed else uiState.playbackSpeed,
                isPlaying = if (state.isPlaying != prev.isPlaying) state.isPlaying else uiState.isPlaying,
                isBuffering = state.isBuffering,
                positionMs = if (state.positionMs != prev.positionMs) state.positionMs else uiState.positionMs,
                durationMs = if (state.durationMs != prev.durationMs) state.durationMs else uiState.durationMs,
                brightness = if (state.brightness != prev.brightness) state.brightness else uiState.brightness,
                volume = if (state.volume != prev.volume) state.volume else uiState.volume,
                controlsVisible = if (state.controlsVisible != prev.controlsVisible) state.controlsVisible else uiState.controlsVisible,
                isFullscreen = if (state.isFullscreen != prev.isFullscreen) state.isFullscreen else uiState.isFullscreen,
                errorMessage = state.errorMessage,
                isLive = state.isLive
            )
        }
    }

    if (applyPlatformSideEffects) {
        val hostWindow = remember(context) { context.findActivity()?.window }
        val originalScreenBrightness = remember(hostWindow) {
            hostWindow?.attributes?.screenBrightness
        }
        DisposableEffect(hostWindow, originalScreenBrightness) {
            onDispose {
                if (hostWindow != null && originalScreenBrightness != null) {
                    restoreWindowBrightness(hostWindow, originalScreenBrightness)
                }
            }
        }
        LaunchedEffect(uiState.brightness, hasBrightnessGesture) {
            if (hasBrightnessGesture) {
                applyWindowBrightness(context, uiState.brightness)
            }
        }
        LaunchedEffect(uiState.volume, hasVolumeGesture) {
            if (hasVolumeGesture) {
                applyMediaStreamVolume(context, uiState.volume)
            }
        }
        LaunchedEffect(disableAutoRotate, uiState.isFullscreen, manualFullscreenToggled) {
            if (disableAutoRotate || uiState.isFullscreen || hasAppliedOrientation) {
                hasAppliedOrientation = true
                val targetOrientation = resolveVideoScreenOrientation(
                    disableAutoRotate = disableAutoRotate,
                    isFullscreen = uiState.isFullscreen,
                    manualFullscreenToggled = manualFullscreenToggled
                )
                applyRequestedScreenOrientation(context, targetOrientation)
            }
        }
    }

    val latestState by rememberUpdatedState(uiState)
    val latestCallbacks by rememberUpdatedState(callbacks)
    val latestDoubleTapSeekEnabled by rememberUpdatedState(doubleTapSeekEnabled)
    val latestIsLiveStream by rememberUpdatedState(liveStream)
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                uiState = uiState.copy(
                    longPressBoostActive = false,
                    scrubbing = false,
                    activeGesture = ActiveGestureKind.NONE
                )
                if (applyPlatformSideEffects) {
                    resetWindowBrightnessOverride(context)
                    resetRequestedScreenOrientation(context)
                }
                if (uiState.isPlaying) {
                    uiState = uiState.copy(isPlaying = false)
                    latestCallbacks.onPlayPauseChange(false)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            uiState = uiState.copy(
                longPressBoostActive = false,
                scrubbing = false,
                activeGesture = ActiveGestureKind.NONE
            )
            if (applyPlatformSideEffects) {
                resetWindowBrightnessOverride(context)
                resetRequestedScreenOrientation(context)
            }
        }
    }

    val qualitySources = remember(uiState.availableQualities, uiState.media) {
        uiState.resolvedQualitySources()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("video_player_root")
    ) {
        // 1. 媒体渲染层（生产走 Media3 ExoPlayer + PlayerView，单测可注入轻量占位面）
        if (videoSurface != null) {
            videoSurface(uiState, Modifier.fillMaxSize())
        } else {
            Media3VideoSurface(
                mediaKey = "${uiState.media.id}|${uiState.media.originalUrl}",
                streamUrl = uiState.activeStreamUrl,
                isPlaying = uiState.isPlaying,
                playbackSpeed = uiState.effectivePlaybackSpeed,
                seekPositionMs = uiState.positionMs,
                seekRequestToken = uiState.seekRequestToken,
                onProgressChanged = { pos, dur ->
                    uiState = uiState.copy(positionMs = pos, durationMs = dur)
                    latestCallbacks.onProgressChanged(pos, dur)
                },
                onBufferingChanged = { buffering ->
                    uiState = uiState.copy(isBuffering = buffering)
                },
                onPlayerPlayingChanged = { playing ->
                    if (uiState.isPlaying != playing) {
                        uiState = uiState.copy(isPlaying = playing)
                        latestCallbacks.onPlayPauseChange(playing)
                    }
                },
                onPlayerError = { msg ->
                    uiState = uiState.copy(isBuffering = false, errorMessage = msg)
                },
                onPlaybackEnded = { if (autoCloseOnEnd) latestCallbacks.onBack() },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. 全屏手势层：单击显隐控制栏、3 分区双击（-5s / 播放暂停 / +5s）、
        //    左亮度 / 右音量 / 横滑进度 / 长按加速（下滑 48dp 锁存）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("video_gesture_layer")
                .pointerInput(gesturesEnabled) {
                    if (!gesturesEnabled) return@pointerInput
                    detectTapGestures(
                        onTap = {
                            uiState = uiState.copy(controlsVisible = !latestState.controlsVisible)
                            controlsInteractionTick += 1
                        },
                        onDoubleTap = { offset ->
                            val zone = if (latestDoubleTapSeekEnabled) {
                                VideoGestureMath.resolveDoubleTapZone(offset.x, size.width.toFloat())
                            } else {
                                VideoDoubleTapZone.CENTER
                            }
                            when (zone) {
                                VideoDoubleTapZone.CENTER -> {
                                    val nextPlaying = !latestState.isPlaying
                                    uiState = uiState.copy(isPlaying = nextPlaying)
                                    latestCallbacks.onPlayPauseChange(nextPlaying)
                                    transientHudMessage = if (nextPlaying) "继续播放" else "已暂停"
                                    transientHudTick += 1
                                }

                                VideoDoubleTapZone.LEFT, VideoDoubleTapZone.RIGHT -> {
                                    if (latestIsLiveStream) {
                                        transientHudMessage = "直播不支持快进"
                                        transientHudTick += 1
                                    } else {
                                        val forward = zone == VideoDoubleTapZone.RIGHT
                                        val target = VideoGestureMath.computeDoubleTapSeekTargetMs(
                                            currentPositionMs = latestState.positionMs,
                                            durationMs = latestState.durationMs,
                                            forward = forward
                                        )
                                        uiState = uiState.copy(
                                            positionMs = target,
                                            seekPreviewMs = null,
                                            seekRequestToken = latestState.seekRequestToken + 1L
                                        )
                                        latestCallbacks.onSeekTo(target)
                                        transientHudMessage = if (forward) "快进 5 秒" else "快退 5 秒"
                                        transientHudTick += 1
                                    }
                                }
                            }
                        }
                    )
                }
                .pointerInput(gesturesEnabled, hapticFeedbackEnabled) {
                    if (!gesturesEnabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        val widthPx = size.width.toFloat()
                        val heightPx = size.height.toFloat()
                        val touchSlop = viewConfiguration.touchSlop

                        var lockedKind = ActiveGestureKind.NONE
                        var totalDx = 0f
                        var totalDy = 0f
                        var seekStartMs = latestState.positionMs
                        var latestPreviewMs = seekStartMs
                        var lastDeltaY = 0f
                        var crossedSlop = false

                        // 阶段一：长按计时窗口。超时前抬手 -> 交还 detectTapGestures；位移超 touchSlop -> 转常规手势。
                        val withinTimeout = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull { it.pressed }
                                    ?: return@withTimeoutOrNull false
                                if (!change.pressed) return@withTimeoutOrNull false
                                val delta = change.positionChange()
                                totalDx += delta.x
                                totalDy += delta.y
                                lastDeltaY = delta.y
                                if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                                    crossedSlop = true
                                    change.consume()
                                    return@withTimeoutOrNull true
                                }
                            }
                            @Suppress("UNREACHABLE_CODE")
                            true
                        }

                        if (withinTimeout == false) return@awaitEachGesture

                        if (withinTimeout == null && !crossedSlop) {
                            // ---- 长按超时命中 ----
                            if (latestIsLiveStream) return@awaitEachGesture
                            if (latestState.longPressBoostLocked) {
                                // 「再次长按」解锁：清除锁定并消费到松手
                                uiState = uiState.copy(longPressBoostLocked = false)
                                if (hapticFeedbackEnabled) {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                while (true) {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { it.consume() }
                                    if (event.changes.none { it.pressed }) break
                                }
                                return@awaitEachGesture
                            }
                            // ---- 长按加速：锁 SPEED_BOOST，按住期间消费一切指针变更 ----
                            uiState = uiState.copy(
                                longPressBoostActive = true,
                                activeGesture = ActiveGestureKind.SPEED_BOOST
                            )
                            if (hapticFeedbackEnabled) {
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            val anchorY = startPos.y
                            val lockThresholdPx = VIDEO_LONG_PRESS_LOCK_DRAG_DP.dp.toPx()
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { it.consume() }
                                    if (event.changes.none { it.pressed }) break
                                    val primary = event.changes.firstOrNull { it.id == down.id && it.pressed }
                                        ?: event.changes.firstOrNull { it.pressed }
                                        ?: continue
                                    if (!uiState.longPressBoostLocked &&
                                        primary.position.y - anchorY >= lockThresholdPx
                                    ) {
                                        uiState = uiState.copy(longPressBoostLocked = true)
                                        if (hapticFeedbackEnabled) {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                    }
                                }
                            } finally {
                                uiState = uiState.copy(
                                    longPressBoostActive = false,
                                    activeGesture = ActiveGestureKind.NONE
                                )
                            }
                            return@awaitEachGesture
                        }

                        // 阶段二：常规亮度 / 音量 / 进度手势
                        lockedKind = if (abs(totalDx) > abs(totalDy)) {
                            if (latestIsLiveStream) {
                                ActiveGestureKind.NONE
                            } else {
                                seekStartMs = uiState.positionMs
                                latestPreviewMs = seekStartMs
                                ActiveGestureKind.SEEK
                            }
                        } else {
                            when (VideoGestureMath.resolveVerticalGestureZone(startPos.x, widthPx)) {
                                GestureZone.LEFT -> {
                                    if (applyPlatformSideEffects && !hasBrightnessGesture) {
                                        readCurrentWindowBrightness(context)?.let { current ->
                                            uiState = uiState.copy(brightness = current)
                                        }
                                    }
                                    hasBrightnessGesture = true
                                    ActiveGestureKind.BRIGHTNESS
                                }
                                GestureZone.RIGHT -> {
                                    if (applyPlatformSideEffects) {
                                        readCurrentMediaStreamVolume(context)?.let { current ->
                                            uiState = uiState.copy(volume = current)
                                        }
                                    }
                                    hasVolumeGesture = true
                                    ActiveGestureKind.VOLUME
                                }
                            }
                        }
                        uiState = uiState.copy(
                            activeGesture = lockedKind,
                            scrubbing = lockedKind == ActiveGestureKind.SEEK
                        )
                        var pendingDeltaY = lastDeltaY

                        var completedNormally = false
                        try {
                            while (true) {
                                when (lockedKind) {
                                    ActiveGestureKind.BRIGHTNESS -> {
                                        val nextBrightness = VideoGestureMath.computeAdjustedBrightness(
                                            currentBrightness = uiState.brightness,
                                            dragDeltaYPx = pendingDeltaY,
                                            containerHeightPx = heightPx
                                        )
                                        uiState = uiState.copy(
                                            brightness = nextBrightness,
                                            activeGesture = ActiveGestureKind.BRIGHTNESS
                                        )
                                        latestCallbacks.onBrightnessChanged(nextBrightness)
                                    }

                                    ActiveGestureKind.VOLUME -> {
                                        val nextVolume = VideoGestureMath.computeAdjustedVolume(
                                            currentVolume = uiState.volume,
                                            dragDeltaYPx = pendingDeltaY,
                                            containerHeightPx = heightPx
                                        )
                                        uiState = uiState.copy(
                                            volume = nextVolume,
                                            activeGesture = ActiveGestureKind.VOLUME
                                        )
                                        latestCallbacks.onVolumeChanged(nextVolume)
                                    }

                                    ActiveGestureKind.SEEK -> {
                                        latestPreviewMs = VideoGestureMath.computeSeekTargetMs(
                                            startPositionMs = seekStartMs,
                                            durationMs = uiState.durationMs,
                                            totalDragXPx = totalDx,
                                            containerWidthPx = widthPx
                                        )
                                        uiState = uiState.copy(
                                            activeGesture = ActiveGestureKind.SEEK,
                                            seekPreviewMs = latestPreviewMs
                                        )
                                    }

                                    else -> Unit
                                }

                                val event = awaitPointerEvent()
                                val activeChanges = event.changes.filter { it.pressed }
                                if (activeChanges.isEmpty()) break
                                val change = activeChanges.firstOrNull { it.id == down.id } ?: activeChanges.first()
                                change.consume()
                                val delta = change.positionChange()
                                totalDx += delta.x
                                totalDy += delta.y
                                pendingDeltaY = delta.y
                            }
                            completedNormally = true
                        } finally {
                            if (lockedKind == ActiveGestureKind.SEEK && completedNormally) {
                                uiState = uiState.copy(
                                    positionMs = latestPreviewMs,
                                    seekPreviewMs = null,
                                    activeGesture = ActiveGestureKind.NONE,
                                    scrubbing = false,
                                    seekRequestToken = latestState.seekRequestToken + 1L
                                )
                                latestCallbacks.onSeekTo(latestPreviewMs)
                            } else {
                                uiState = uiState.copy(
                                    activeGesture = ActiveGestureKind.NONE,
                                    scrubbing = false
                                )
                            }
                        }
                    }
                }
        )

        // 3. 中央缓冲指示 / 手势调节 HUD / 错误提示
        if (uiState.isBuffering && uiState.activeGesture == ActiveGestureKind.NONE) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .testTag("video_buffering_indicator")
            )
        }

        VideoTopHudCapsuleHost(
            content = resolveVideoHudContent(
                state = uiState,
                boostSpeed = boostSpeed,
                transientMessage = transientHudMessage
            ),
            onUnlock = { uiState = uiState.copy(longPressBoostLocked = false) },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        uiState.errorMessage?.let { message ->
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .testTag("video_error_banner")
            ) {
                Text(
                    text = message,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }
        }

        // 4. 顶栏与底栏控制条
        AnimatedVisibility(
            visible = uiState.controlsVisible,
            enter = fadeIn(animationSpec = tween(300, easing = EaseChromeEnter)) +
                slideInVertically(
                    animationSpec = tween(340, easing = EaseChromeEnter),
                    initialOffsetY = { -it / 4 }
                ),
            exit = fadeOut(animationSpec = tween(480, easing = EaseChromeExit)) +
                slideOutVertically(
                    animationSpec = tween(520, easing = EaseChromeExit),
                    targetOffsetY = { -it / 5 }
                ),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            VideoTopBar(
                title = uiState.title,
                selectedQuality = uiState.selectedQuality,
                playbackSpeed = uiState.playbackSpeed,
                qualitySources = qualitySources,
                showQualityMenu = showQualityMenu,
                showSpeedMenu = showSpeedMenu,
                onBack = { latestCallbacks.onBack() },
                onToggleQualityMenu = { showQualityMenu = it },
                onSelectQuality = { source ->
                    showQualityMenu = false
                    uiState = uiState.copy(selectedQuality = source.quality, errorMessage = null)
                    latestCallbacks.onQualitySelected(source)
                },
                onToggleSpeedMenu = { showSpeedMenu = it },
                onSelectSpeed = { speed ->
                    showSpeedMenu = false
                    val clamped = clampVideoSpeed(speed)
                    // 速度选择器任选一档同时解除长按加速锁存
                    uiState = uiState.copy(playbackSpeed = clamped, longPressBoostLocked = false)
                    latestCallbacks.onSpeedChanged(clamped)
                },
                onDownloadClick = {
                    latestCallbacks.onDownloadClick(uiState.media, uiState.selectedQuality)
                }
            )
        }

        AnimatedVisibility(
            visible = uiState.controlsVisible,
            enter = fadeIn(animationSpec = tween(300, easing = EaseChromeEnter)) +
                slideInVertically(
                    animationSpec = tween(340, easing = EaseChromeEnter),
                    initialOffsetY = { it / 4 }
                ),
            exit = fadeOut(animationSpec = tween(480, easing = EaseChromeExit)) +
                slideOutVertically(
                    animationSpec = tween(520, easing = EaseChromeExit),
                    targetOffsetY = { it / 5 }
                ),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            VideoBottomBar(
                isPlaying = uiState.isPlaying,
                positionMs = uiState.effectivePositionMs,
                durationMs = uiState.durationMs,
                isFullscreen = uiState.isFullscreen,
                onTogglePlayPause = {
                    val nextPlaying = !uiState.isPlaying
                    uiState = uiState.copy(isPlaying = nextPlaying)
                    latestCallbacks.onPlayPauseChange(nextPlaying)
                },
                onSeekTo = { targetMs ->
                    val clamped = targetMs.coerceIn(0L, uiState.durationMs.coerceAtLeast(0L))
                    uiState = uiState.copy(
                        positionMs = clamped,
                        seekPreviewMs = null,
                        seekRequestToken = uiState.seekRequestToken + 1L
                    )
                    latestCallbacks.onSeekTo(clamped)
                },
                onToggleFullscreen = {
                    val nextFullscreen = !uiState.isFullscreen
                    manualFullscreenToggled = true
                    uiState = uiState.copy(isFullscreen = nextFullscreen)
                    latestCallbacks.onFullscreenToggle(nextFullscreen)
                }
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Media3VideoSurface(
    mediaKey: String,
    streamUrl: String,
    isPlaying: Boolean,
    playbackSpeed: Float,
    seekPositionMs: Long,
    seekRequestToken: Long,
    onProgressChanged: (Long, Long) -> Unit,
    onBufferingChanged: (Boolean) -> Unit,
    onPlayerPlayingChanged: (Boolean) -> Unit,
    onPlayerError: (String) -> Unit,
    onPlaybackEnded: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val exoPlayer = remember(context) {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus= */ true)
            .build()
    }
    var lastAppliedSeekToken by remember { mutableLongStateOf(0L) }
    var lastPreparedMediaKey by remember { mutableStateOf("") }
    var lastPreparedUrl by remember { mutableStateOf("") }
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestOnProgressChanged by rememberUpdatedState(onProgressChanged)
    val latestOnBufferingChanged by rememberUpdatedState(onBufferingChanged)
    val latestOnPlayerPlayingChanged by rememberUpdatedState(onPlayerPlayingChanged)
    val latestOnPlayerError by rememberUpdatedState(onPlayerError)
    val latestOnPlaybackEnded by rememberUpdatedState(onPlaybackEnded)

    LaunchedEffect(mediaKey, streamUrl) {
        val upgradedUrl = WeiboMediaHeaders.upgradeToHttps(streamUrl)
        if (upgradedUrl.isNotBlank() && (mediaKey != lastPreparedMediaKey || upgradedUrl != lastPreparedUrl)) {
            val isSameMediaQualitySwitch = mediaKey == lastPreparedMediaKey && lastPreparedUrl.isNotBlank()
            val resumeMs = if (isSameMediaQualitySwitch) {
                exoPlayer.currentPosition.coerceAtLeast(seekPositionMs).coerceAtLeast(0L)
            } else {
                0L
            }
            lastPreparedMediaKey = mediaKey
            lastPreparedUrl = upgradedUrl
            // 按当前流 URL 的主机决定请求头：微博 CDN 带 Referer+UA，其余链不带头、更不带 Cookie
            val dataSourceFactory = DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(mediaRequestPropertiesFor(upgradedUrl))
                .setAllowCrossProtocolRedirects(true)
            val mediaSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(upgradedUrl))
            exoPlayer.setMediaSource(mediaSource)
            exoPlayer.seekTo(resumeMs)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = latestIsPlaying
        }
    }

    LaunchedEffect(isPlaying) {
        exoPlayer.playWhenReady = isPlaying
    }

    LaunchedEffect(playbackSpeed) {
        exoPlayer.playbackParameters = PlaybackParameters(clampVideoSpeed(playbackSpeed))
    }

    LaunchedEffect(seekRequestToken) {
        if (seekRequestToken > lastAppliedSeekToken) {
            lastAppliedSeekToken = seekRequestToken
            exoPlayer.seekTo(seekPositionMs.coerceAtLeast(0L))
        }
    }

    LaunchedEffect(exoPlayer, isPlaying) {
        while (isPlaying) {
            val dur = exoPlayer.duration.takeIf { it > 0L } ?: 0L
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            latestOnProgressChanged(pos, dur)
            delay(500L)
        }
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                latestOnBufferingChanged(playbackState == Player.STATE_BUFFERING)
                val dur = exoPlayer.duration.takeIf { it > 0L } ?: 0L
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                latestOnProgressChanged(pos, dur)
                if (playbackState == Player.STATE_ENDED) {
                    latestOnPlayerPlayingChanged(false)
                    latestOnPlaybackEnded()
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                latestOnPlayerPlayingChanged(playing)
            }

            override fun onPlayerError(error: PlaybackException) {
                latestOnPlayerError(error.localizedMessage ?: "视频播放出错")
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    AndroidView(
        modifier = modifier.testTag("media3_player_view"),
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                player = exoPlayer
            }
        },
        update = { view ->
            if (view.player !== exoPlayer) {
                view.player = exoPlayer
            }
        }
    )
}

@Composable
private fun VideoTopBar(
    title: String,
    selectedQuality: VideoQuality,
    playbackSpeed: Float,
    qualitySources: List<VideoQualitySource>,
    showQualityMenu: Boolean,
    showSpeedMenu: Boolean,
    onBack: () -> Unit,
    onToggleQualityMenu: (Boolean) -> Unit,
    onSelectQuality: (VideoQualitySource) -> Unit,
    onToggleSpeedMenu: (Boolean) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onDownloadClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("video_top_bar"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("video_back_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
                tint = Color.White
            )
        }

        Text(
            text = title.ifBlank { "视频播放" },
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 4.dp)
        )

        // 清晰度选择器
        Box {
            TextButton(
                onClick = { onToggleQualityMenu(true) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.testTag("video_quality_button")
            ) {
                Text(
                    text = selectedQuality.shortLabel,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            DropdownMenu(
                expanded = showQualityMenu,
                onDismissRequest = { onToggleQualityMenu(false) }
            ) {
                if (!hasDistinctQualityStreams(qualitySources)) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "当前仅单一码流，切换不改变画质",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        onClick = {},
                        enabled = false,
                        modifier = Modifier.testTag("video_quality_single_stream_hint")
                    )
                }
                qualitySources.forEach { source ->
                    val isCurrent = source.quality == selectedQuality
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isCurrent) "✓ ${source.quality.label}" else source.quality.label,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = { onSelectQuality(source) },
                        modifier = Modifier.testTag("video_quality_option_${source.quality.name}")
                    )
                }
            }
        }

        // 倍速选择器（0.5x..3.0x，联动倍速记忆回调）
        Box {
            TextButton(
                onClick = { onToggleSpeedMenu(true) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.testTag("video_speed_button")
            ) {
                Text(
                    text = formatSpeedLabel(playbackSpeed),
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge
                )
            }
            DropdownMenu(
                expanded = showSpeedMenu,
                onDismissRequest = { onToggleSpeedMenu(false) }
            ) {
                VIDEO_SPEED_OPTIONS.forEach { option ->
                    val isCurrent = abs(clampVideoSpeed(playbackSpeed) - option) < 0.01f
                    val label = formatSpeedLabel(option)
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isCurrent) "✓ $label" else label,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = { onSelectSpeed(option) },
                        modifier = Modifier.testTag("video_speed_option_$option")
                    )
                }
            }
        }

        // 一键下载视频按钮
        IconButton(
            onClick = onDownloadClick,
            modifier = Modifier.testTag("video_download_button")
        ) {
            Icon(
                imageVector = RippoIcons.Download,
                contentDescription = "下载视频",
                tint = Color.White
            )
        }
    }
}

@Composable
private fun VideoBottomBar(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    isFullscreen: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleFullscreen: () -> Unit
) {
    val safeDuration = durationMs.coerceAtLeast(0L)
    val sliderMax = safeDuration.coerceAtLeast(1L).toFloat()
    val sliderValue = positionMs.coerceIn(0L, safeDuration).toFloat()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag("video_bottom_bar"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onTogglePlayPause,
            modifier = Modifier.testTag("video_play_pause_button")
        ) {
            if (isPlaying) {
                PauseGlyph(modifier = Modifier.size(22.dp))
            } else {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "播放",
                    tint = Color.White
                )
            }
        }

        Text(
            text = formatDurationMs(positionMs),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier
                .padding(end = 6.dp)
                .testTag("video_position_text")
        )

        Slider(
            value = sliderValue,
            onValueChange = { onSeekTo(it.toLong()) },
            valueRange = 0f..sliderMax,
            enabled = safeDuration > 0L,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.35f)
            ),
            modifier = Modifier
                .weight(1f)
                .testTag("video_seek_slider")
        )

        Text(
            text = formatDurationMs(safeDuration),
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier
                .padding(start = 6.dp)
                .testTag("video_duration_text")
        )

        Box(
            modifier = Modifier
                .padding(start = 4.dp)
                .clickable(onClick = onToggleFullscreen)
                .padding(8.dp)
                .testTag("video_fullscreen_button"),
            contentAlignment = Alignment.Center
        ) {
            FullscreenGlyph(isFullscreen = isFullscreen, modifier = Modifier.size(20.dp))
        }
    }
}

private data class VideoHudContent(
    val text: String,
    val accent: Boolean = false,
    val locked: Boolean = false,
    val unlockable: Boolean = false
)

/**
 * 顶部统一 HUD 胶囊文案，按优先级取：加速/已锁定提示 > 水平拖动进度 > 亮度/音量百分比 > 瞬态提示。
 */
private fun resolveVideoHudContent(
    state: VideoPlayerUiState,
    boostSpeed: Float,
    transientMessage: String?
): VideoHudContent? {
    if (state.longPressBoostLocked) {
        return VideoHudContent(
            text = "已锁定 ${formatSpeedLabel(boostSpeed)} · 点击解锁",
            accent = true,
            locked = true,
            unlockable = true
        )
    }
    if (state.longPressBoostActive) {
        return VideoHudContent(text = "${formatSpeedLabel(boostSpeed)} 加速中")
    }
    when (state.activeGesture) {
        ActiveGestureKind.SEEK -> {
            val target = state.effectivePositionMs
            val duration = state.durationMs.coerceAtLeast(0L)
            return VideoHudContent(text = "${formatDurationMs(target)} / ${formatDurationMs(duration)}")
        }

        ActiveGestureKind.BRIGHTNESS -> {
            val percent = (state.brightness.coerceIn(0f, 1f) * 100f).roundToInt()
            return VideoHudContent(text = "亮度 $percent%")
        }

        ActiveGestureKind.VOLUME -> {
            val percent = (state.volume.coerceIn(0f, 1f) * 100f).roundToInt()
            return VideoHudContent(text = "音量 $percent%")
        }

        else -> Unit
    }
    return transientMessage?.let { VideoHudContent(text = it) }
}

@Composable
private fun VideoTopHudCapsuleHost(
    content: VideoHudContent?,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
            .padding(top = 56.dp)
            .padding(horizontal = 16.dp)
            .testTag("video_top_hud"),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedContent(
            targetState = content,
            transitionSpec = {
                fadeIn(animationSpec = tween(120)) togetherWith
                    fadeOut(animationSpec = tween(240, easing = EaseChromeExit))
            },
            label = "videoTopHudCapsule"
        ) { hud ->
            if (hud != null) {
                Surface(
                    color = if (hud.accent) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.92f)
                    } else {
                        Color.Black.copy(alpha = 0.72f)
                    },
                    shape = RoundedCornerShape(17.dp),
                    contentColor = Color.White,
                    modifier = Modifier
                        .height(34.dp)
                        .then(if (hud.unlockable) Modifier.clickable(onClick = onUnlock) else Modifier)
                        .testTag("video_hud_capsule")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (hud.locked) {
                            LockGlyph(modifier = Modifier.size(14.dp))
                        }
                        Text(
                            text = hud.text,
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.testTag("video_hud_text")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LockGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.8f
        drawArc(
            color = Color.White,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.25f, h * 0.04f),
            size = Size(w * 0.5f, h * 0.46f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawLine(
            color = Color.White,
            start = Offset(w * 0.25f, h * 0.27f),
            end = Offset(w * 0.25f, h * 0.42f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White,
            start = Offset(w * 0.75f, h * 0.27f),
            end = Offset(w * 0.75f, h * 0.42f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.16f, h * 0.42f),
            size = Size(w * 0.68f, h * 0.52f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f)
        )
    }
}

/** 轻量自绘暂停图标（避免引入庞大 material-icons-extended） */
@Composable
private fun PauseGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val barWidth = size.width * 0.24f
        val barHeight = size.height * 0.72f
        val top = (size.height - barHeight) / 2f
        val radius = CornerRadius(barWidth * 0.35f, barWidth * 0.35f)
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(size.width * 0.20f, top),
            size = Size(barWidth, barHeight),
            cornerRadius = radius
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(size.width * 0.56f, top),
            size = Size(barWidth, barHeight),
            cornerRadius = radius
        )
    }
}

@Composable
private fun BrightnessGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val innerR = size.minDimension * 0.22f
        val rayStart = size.minDimension * 0.34f
        val rayEnd = size.minDimension * 0.46f
        drawCircle(color = Color.White, radius = innerR, center = center, style = Stroke(width = 2.2f))
        for (i in 0 until 8) {
            val angle = i * (Math.PI / 4.0)
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            drawLine(
                color = Color.White,
                start = Offset(center.x + rayStart * cosA, center.y + rayStart * sinA),
                end = Offset(center.x + rayEnd * cosA, center.y + rayEnd * sinA),
                strokeWidth = 2f,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun VolumeGlyph(muted: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val speaker = Path().apply {
            moveTo(w * 0.14f, h * 0.38f)
            lineTo(w * 0.34f, h * 0.38f)
            lineTo(w * 0.56f, h * 0.20f)
            lineTo(w * 0.56f, h * 0.80f)
            lineTo(w * 0.34f, h * 0.62f)
            lineTo(w * 0.14f, h * 0.62f)
            close()
        }
        drawPath(path = speaker, color = Color.White)
        if (muted) {
            drawLine(
                color = Color.White,
                start = Offset(w * 0.68f, h * 0.35f),
                end = Offset(w * 0.88f, h * 0.65f),
                strokeWidth = 2.2f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color.White,
                start = Offset(w * 0.88f, h * 0.35f),
                end = Offset(w * 0.68f, h * 0.65f),
                strokeWidth = 2.2f,
                cap = StrokeCap.Round
            )
        } else {
            drawArc(
                color = Color.White,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(w * 0.46f, h * 0.26f),
                size = Size(w * 0.36f, h * 0.48f),
                style = Stroke(width = 2.2f, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun FullscreenGlyph(isFullscreen: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = 2.2f
        val arm = w * 0.28f
        if (!isFullscreen) {
            // 四角外扩
            drawLine(Color.White, Offset(0f, arm), Offset(0f, 0f), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(0f, 0f), Offset(arm, 0f), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(w - arm, 0f), Offset(w, 0f), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(w, 0f), Offset(w, arm), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(0f, h - arm), Offset(0f, h), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(0f, h), Offset(arm, h), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(w - arm, h), Offset(w, h), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(w, h - arm), Offset(w, h), stroke, StrokeCap.Round)
        } else {
            // 四角内收
            drawLine(Color.White, Offset(arm, 0f), Offset(arm, arm), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(0f, arm), Offset(arm, arm), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(w - arm, 0f), Offset(w - arm, arm), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(w - arm, arm), Offset(w, arm), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(0f, h - arm), Offset(arm, h - arm), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(arm, h - arm), Offset(arm, h), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(w - arm, h - arm), Offset(w, h - arm), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(w - arm, h - arm), Offset(w - arm, h), stroke, StrokeCap.Round)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun readCurrentWindowBrightness(context: Context): Float? {
    val windowBrightness = context.findActivity()?.window?.attributes?.screenBrightness
    if (windowBrightness != null && windowBrightness >= 0f) {
        return windowBrightness.coerceIn(0.01f, 1f)
    }
    return runCatching {
        val sysBrightness = Settings.System.getInt(
            context.contentResolver,
            Settings.System.SCREEN_BRIGHTNESS
        )
        if (sysBrightness > 0) (sysBrightness / 255f).coerceIn(0.01f, 1f) else null
    }.getOrNull()
}

private fun restoreWindowBrightness(window: Window, originalBrightness: Float) {
    runCatching {
        val params = window.attributes
        params.screenBrightness = originalBrightness
        window.attributes = params
    }.let { }
}

/** 清理兜底：把窗口亮度恢复为系统默认（BRIGHTNESS_OVERRIDE_NONE = -1f） */
private fun resetWindowBrightnessOverride(context: Context) {
    runCatching {
        val window = context.findActivity()?.window ?: return
        val params = window.attributes
        params.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = params
    }.let { }
}

/**
 * 根据「禁用视频自动旋转」与手动全屏状态解析目标 `ActivityInfo.SCREEN_ORIENTATION_*`：
 * - 禁用自动旋转时：初始锁定当前方向，点击手动全屏/旋转按钮在横屏与竖屏间确定切换；
 * - 允许自动旋转时：全屏走感应横屏，非全屏恢复未指定（跟随系统）。
 */
internal fun resolveVideoScreenOrientation(
    disableAutoRotate: Boolean,
    isFullscreen: Boolean,
    manualFullscreenToggled: Boolean
): Int = when {
    disableAutoRotate -> when {
        isFullscreen -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        manualFullscreenToggled -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
    }
    isFullscreen -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
}

private fun applyRequestedScreenOrientation(context: Context, orientation: Int) {
    runCatching {
        context.findActivity()?.requestedOrientation = orientation
    }.let { }
}

/** 清理兜底：恢复屏幕方向为未指定 */
private fun resetRequestedScreenOrientation(context: Context) {
    applyRequestedScreenOrientation(context, ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
}

private fun readCurrentMediaStreamVolume(context: Context): Float? {
    return runCatching {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (maxVol <= 0) return null
        val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        (currentVol.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
    }.getOrNull()
}

private fun applyWindowBrightness(context: Context, brightness: Float) {
    runCatching {
        val window = context.findActivity()?.window ?: return
        val params = window.attributes
        params.screenBrightness = brightness.coerceIn(0.01f, 1f)
        window.attributes = params
    }.let { }
}

private fun applyMediaStreamVolume(context: Context, volumeRatio: Float) {
    runCatching {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (maxVol > 0) {
            val target = (volumeRatio.coerceIn(0f, 1f) * maxVol).roundToInt().coerceIn(0, maxVol)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }.let { }
}
