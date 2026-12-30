package dev.rippo.app.ui.media

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import coil3.PlatformContext
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.compose.useExistingImageAsPlaceholder
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import coil3.request.crossfade
import dev.rippo.app.core.designsystem.ImageSourceBoundsRegistry
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.DurationImageZoom
import dev.rippo.app.core.theme.DurationViewerEnter
import dev.rippo.app.core.theme.DurationViewerExit
import dev.rippo.app.core.theme.EaseDragScale
import dev.rippo.app.core.theme.EaseSlide
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.SpringDismissCancel
import dev.rippo.app.core.theme.isMotionEnabled
import dev.rippo.app.core.theme.motionDuration
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.media.DownloadProgress
import dev.rippo.app.media.DownloadStatus
import dev.rippo.app.media.MediaDownloadManager
import dev.rippo.app.media.WeiboMediaHeaders
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 统一看图器启动来源，便于信息流、转发原博与评论配图共用同一套查看与保存交互。
 */
enum class ImageViewerSource(val label: String) {
    FEED("原博图片"),
    REPOST("转发图片"),
    COMMENT("评论图片"),
}

/** 「改善查看大图时的显示质量」内部下发标记（自定义 imageContent 不读取它，不受影响）。 */
private val LocalViewerHighQualityDecode = staticCompositionLocalOf { false }

fun RippoPost.viewerMedia(fromRepost: Boolean = false): List<RippoMedia> {
    val target = if (fromRepost) retweetedPost?.media.orEmpty() else media
    return target.filter { it.type != MediaType.VIDEO }
}

fun RippoComment.viewerMedia(): List<RippoMedia> = listOfNotNull(image)

internal const val TALL_IMAGE_ASPECT_RATIO_THRESHOLD = 2.2f
internal const val VIEWER_MIN_SCALE = 1f
internal const val VIEWER_DOUBLE_TAP_SCALE = 2.5f
internal const val VIEWER_MAX_SCALE = 4f
/** 拖拽关闭提交阈值：距离 ≥ 80.dp 或速度 ≥ 200 dp/s（且非反向甩回）。 */
internal val VIEWER_DISMISS_THRESHOLD_DP = 80.dp
internal val VIEWER_DISMISS_VELOCITY_DP = 200.dp
/** 拖拽关闭时经 EaseDragScale 非线性衰减后的最低缩放。 */
internal const val VIEWER_DISMISS_MIN_SCALE = 0.70f
/** V6.6 Share 级看图器打开缩放动画时长（ms）。 */
internal const val VIEWER_ENTER_DURATION_MS = DurationViewerEnter
/** V6.6 Share 级看图器关闭缩放动画时长（ms）。 */
internal const val VIEWER_EXIT_DURATION_MS = DurationViewerExit
/** 无缩略图坐标时的兜底轻缩放比例。 */
internal const val VIEWER_FALLBACK_SCALE = 0.92f

/**
 * 相对于看图器容器中心的几何变换（缩放 + 位移）。
 */
data class ImageZoomTransform(
    val scale: Float,
    val translationX: Float,
    val translationY: Float,
) {
    companion object {
        val Identity = ImageZoomTransform(scale = 1f, translationX = 0f, translationY = 0f)
    }
}

/**
 * 计算将全屏看图容器（root 左上角 [containerTopLeft]、尺寸 [containerSize]）映射到
 * 缩略图 [sourceRect]（root 坐标）的中心缩放与位移。
 *
 * 容器尺寸为空或 [sourceRect] 无效时返回 null（上层回退为 0.92x 轻缩放 + 透明淡入/淡出）。
 */
fun computeSourceZoomTransform(
    sourceRect: Rect?,
    containerSize: IntSize,
    containerTopLeft: Offset = Offset.Zero,
): ImageZoomTransform? {
    if (sourceRect == null) return null
    if (containerSize.width <= 0 || containerSize.height <= 0) return null
    if (sourceRect.isEmpty ||
        !sourceRect.left.isFinite() ||
        !sourceRect.top.isFinite() ||
        !sourceRect.right.isFinite() ||
        !sourceRect.bottom.isFinite() ||
        sourceRect.width <= 1f ||
        sourceRect.height <= 1f
    ) {
        return null
    }
    val containerW = containerSize.width.toFloat()
    val containerH = containerSize.height.toFloat()
    val scale = (sourceRect.width / containerW).coerceIn(0.05f, 1.5f)
    val containerCenterX = containerTopLeft.x + containerW / 2f
    val containerCenterY = containerTopLeft.y + containerH / 2f
    return ImageZoomTransform(
        scale = scale,
        translationX = sourceRect.center.x - containerCenterX,
        translationY = sourceRect.center.y - containerCenterY,
    )
}

/** 在两个 [ImageZoomTransform] 之间线性插值。 */
fun lerpImageZoomTransform(
    start: ImageZoomTransform,
    end: ImageZoomTransform,
    fraction: Float,
): ImageZoomTransform {
    val t = fraction.coerceIn(0f, 1f)
    return ImageZoomTransform(
        scale = start.scale + (end.scale - start.scale) * t,
        translationX = start.translationX + (end.translationX - start.translationX) * t,
        translationY = start.translationY + (end.translationY - start.translationY) * t,
    )
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/**
 * 判断是否属于需要“顶对齐适宽浏览”的超长图。
 */
fun isTallImage(media: RippoMedia): Boolean {
    if (media.width <= 0 || media.height <= 0) return false
    return (media.height.toFloat() / media.width.toFloat()) >= TALL_IMAGE_ASPECT_RATIO_THRESHOLD
}

/** 看图器主图地址：优先原图，原图缺失时回退缩略图。 */
internal fun viewerImagePrimaryUrl(media: RippoMedia): String =
    media.originalUrl.ifBlank { media.thumbnailUrl }

/**
 * 主图未就绪时的缩略图底层地址；缩略图为空或与主图地址相同则返回 null，避免重复请求。
 * 网格已缓存的缩略图通常先到，用于填补原图首帧下载/解码期间的黑色空白。
 */
internal fun viewerImageThumbnailUnderlayUrl(media: RippoMedia): String? {
    val primary = viewerImagePrimaryUrl(media)
    val thumbnail = media.thumbnailUrl
    return thumbnail.takeIf { it.isNotBlank() && it != primary }
}

/**
 * 构造看图器主图请求（仅用现有 Coil，无新依赖）：
 * - 高清开关开启：`ARGB_8888` 软件位图（避免硬件位图降精度）；关闭时保持默认硬件位图；
 * - 显式关闭 crossfade：图片成功即全不透明直接上屏，不做 opacity 0→1 淡入；
 * - `useExistingImageAsPlaceholder`：`highQualityDecode` 变化导致请求重建时，
 *   保留上一张已解码图作为占位，新图就绪后直接替换，不清空成黑底。
 */
@OptIn(ExperimentalCoilApi::class)
internal fun buildViewerImageRequest(
    context: PlatformContext,
    url: String,
    highQualityDecode: Boolean,
): ImageRequest = ImageRequest.Builder(context)
    .data(url)
    .apply {
        if (highQualityDecode) {
            bitmapConfig(Bitmap.Config.ARGB_8888)
            allowHardware(false)
        } else {
            allowHardware(true)
        }
    }
    .crossfade(false)
    .useExistingImageAsPlaceholder(true)
    .build()

internal fun computeDismissScale(dragOffsetY: Float, dismissThresholdPx: Float): Float {
    if (dragOffsetY <= 0f || dismissThresholdPx <= 0f) return 1f
    val progress = (dragOffsetY / (dismissThresholdPx * 2f)).coerceIn(0f, 1f)
    // 非线性（EaseDragScale）：拖得越远缩放越收敛，最低 0.70×。
    val eased = EaseDragScale.transform(progress)
    return 1f - eased * (1f - VIEWER_DISMISS_MIN_SCALE)
}

internal fun computeDismissBackdropAlpha(dragOffsetY: Float, dismissThresholdPx: Float): Float {
    if (dragOffsetY <= 0f || dismissThresholdPx <= 0f) return 1f
    val progress = (dragOffsetY / (dismissThresholdPx * 1.8f)).coerceIn(0f, 1f)
    val eased = EaseDragScale.transform(progress)
    return (1f - eased * 0.65f).coerceIn(0.35f, 1f)
}

/** 拖拽期间控制栏可见性同步衰减（1 → 0）。 */
internal fun computeViewerChromeAlpha(dragOffsetY: Float, dismissThresholdPx: Float): Float {
    if (dragOffsetY <= 0f || dismissThresholdPx <= 0f) return 1f
    val progress = (dragOffsetY / (dismissThresholdPx * 1.2f)).coerceIn(0f, 1f)
    return (1f - EaseDragScale.transform(progress)).coerceIn(0f, 1f)
}

internal fun shouldDismissOnDragRelease(dragOffsetY: Float, dismissThresholdPx: Float): Boolean {
    return dragOffsetY >= dismissThresholdPx
}

/**
 * 提交判定：距离 ≥ 阈值，或（非反向甩回时）速度 ≥ 阈值。
 * 向上甩回（velocityY < 0）视为取消，不算提交。
 */
internal fun shouldDismissOnDragRelease(
    dragOffsetY: Float,
    dismissThresholdPx: Float,
    velocityY: Float,
    velocityThresholdPx: Float,
): Boolean {
    if (dragOffsetY >= dismissThresholdPx) return true
    if (velocityY <= 0f) return false
    return velocityY >= velocityThresholdPx
}

internal fun clampZoomOffset(offset: Offset, scale: Float, containerSize: IntSize): Offset {
    if (scale <= 1.01f || containerSize.width <= 0 || containerSize.height <= 0) {
        return Offset.Zero
    }
    val maxX = ((containerSize.width * (scale - 1f)) / 2f).coerceAtLeast(0f)
    val maxY = ((containerSize.height * (scale - 1f)) / 2f).coerceAtLeast(0f)
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY),
    )
}

/**
 * Rippo纯黑沉浸统一看图器（适配信息流九宫格、转发原图与评论带图）。
 *
 * - 支持 `HorizontalPager` 滑动翻页与 `2/9` 极简页码
 * - 支持双击放大、双指捏合缩放与缩放后平移
 * - 支持长图自动顶对齐适宽（`FillWidth` + `TopCenter`）与纵向滚动
 * - 支持实况图播放状态切换角标、单张“存原图”与多图“批量存全部”
 * - 支持下滑跟手缩放关闭
 */
@Composable
fun ImageViewerScreen(
    mediaList: List<RippoMedia>,
    initialIndex: Int = 0,
    source: ImageViewerSource = ImageViewerSource.FEED,
    autoPlayLivePhoto: Boolean = true,
    /** 「点击图片返回」：true 时单击图片直接退场；false 时恢复旧行为（单击切换控制栏显隐）。 */
    clickToReturnEnabled: Boolean = true,
    /** 「拖拽图片返回」：false 时禁用下拉拖拽关闭。 */
    dragToReturnEnabled: Boolean = true,
    downloadManager: MediaDownloadManager? = null,
    preferUnwatermarked: Boolean = true,
    externalDownloadProgress: DownloadProgress? = null,
    onDismiss: () -> Unit = {},
    /** 拖拽关闭动画已完整退场（alpha=0f）后的专用回调；未提供时回退 [onDismiss]。 */
    onDragDismissed: (() -> Unit)? = null,
    /** 下拉拖拽关闭进行中回调，便于宿主保持底层 Feed/详情可见，避免淡出露出空白画布。 */
    onDragDismissActiveChange: ((Boolean) -> Unit)? = null,
    onSaveOriginal: ((RippoMedia) -> Unit)? = null,
    onSaveAll: ((List<RippoMedia>) -> Unit)? = null,
    onToggleLivePhoto: ((media: RippoMedia, playing: Boolean) -> Unit)? = null,
    /** §W5E-3「改善查看大图时的显示质量」：true 时默认图片槽位用 ARGB_8888 非硬件位图解码；默认 false = 现状。 */
    highQualityDecode: Boolean = false,
    /** P2「看图/视频默认隐藏顶栏」：true 时打开看图器默认隐藏顶栏与底栏工具条，单击屏幕呼出。 */
    hideTopBarByDefault: Boolean = false,
    /** V6.2「长按保存菜单触觉反馈」：默认开启，关闭时跳过 LongPress 震动。 */
    hapticFeedbackEnabled: Boolean = true,
    /** V6.2「长按菜单 · 保存图片」（标准/当前分辨率）：未提供时回退 [downloadManager] (`preferUnwatermarked = false`)。 */
    onSaveStandard: ((RippoMedia) -> Unit)? = null,
    /** V6.6 Share 级缩略图源位置查询器（默认读 [ImageSourceBoundsRegistry]）。 */
    sourceBoundsProvider: (RippoMedia) -> Rect? = ImageSourceBoundsRegistry::lookup,
    /** V6.6 是否启用打开/关闭缩放动画（false 时立即跳变/关闭，适用于关闭系统动效）。 */
    motionEnabled: Boolean = true,
    /** 全站动效速度倍率（`RippoPreferencesState.animationSpeedScale`）；0 表示关闭动效。 */
    motionSpeedScale: Float = 1f,
    /** V6.6 是否由看图器自身作为透明覆盖层承接进入/退出缩放与系统返回拦截。 */
    useOverlayHost: Boolean = true,
    imageContent: (@Composable (
        media: RippoMedia,
        isLivePlaying: Boolean,
        modifier: Modifier,
        contentScale: ContentScale,
        alignment: Alignment,
    ) -> Unit)? = null,
    liveVideoContent: (@Composable (
        streamUrl: String,
        isPlaying: Boolean,
        onPlaybackFailed: () -> Unit,
        modifier: Modifier,
    ) -> Unit)? = null,
) {
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { VIEWER_DISMISS_THRESHOLD_DP.toPx() }
    val dismissVelocityThresholdPx = with(density) { VIEWER_DISMISS_VELOCITY_DP.toPx() }
    val chromeHidePx = with(density) { 16.dp.toPx() }
    val scope = rememberCoroutineScope()
    val hapticFeedback = LocalHapticFeedback.current

    // V5.1：纯黑背景看图器强制白色状态栏图标，退出时恢复原值。
    val view = LocalView.current
    val context = LocalContext.current
    // 入退场时长统一走 RippoMotion：叠加应用内倍率与系统 ANIMATOR_DURATION_SCALE；0 = 关闭动效。
    val systemAnimationScale = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
    }
    val viewerEnterDurationMs = motionDuration(DurationViewerEnter, motionSpeedScale, systemAnimationScale)
    val viewerExitDurationMs = motionDuration(DurationViewerExit, motionSpeedScale, systemAnimationScale)
    val viewerZoomDurationMs = motionDuration(DurationImageZoom, motionSpeedScale, systemAnimationScale)
    val motionActive = motionEnabled && isMotionEnabled(motionSpeedScale, systemAnimationScale)
    if (!view.isInEditMode) {
        val window = remember(context) { context.findActivity()?.window }
        DisposableEffect(window, view) {
            val controller = window?.let { WindowInsetsControllerCompat(it, view) }
            val previousLightStatusBars = controller?.isAppearanceLightStatusBars
            if (controller != null) {
                controller.isAppearanceLightStatusBars = false
            }
            onDispose {
                if (controller != null && previousLightStatusBars != null) {
                    controller.isAppearanceLightStatusBars = previousLightStatusBars
                }
            }
        }
    }

    // 拖拽偏移与进出场动画状态：
    // - enterProgress: 0f（缩略图原位/透明）-> 1f（全屏黑底），RippoMotion DurationViewerEnter + EaseSlide；
    // - exitFraction:  0f（当前位置/拖拽位置）-> 1f（当前页缩略图原位/全透明），DurationViewerExit + EaseSlide。
    val dragOffsetX = remember { Animatable(0f) }
    val dragOffsetY = remember { Animatable(0f) }
    val enterProgress = remember { Animatable(if (motionActive && useOverlayHost) 0f else 1f) }
    val exitFraction = remember { Animatable(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var containerTopLeft by remember { mutableStateOf(Offset.Zero) }
    val hasContainerSize = containerSize.width > 0 && containerSize.height > 0
    val safeInitialIndex = if (mediaList.isEmpty()) 0 else initialIndex.coerceIn(0, mediaList.lastIndex)
    val enterSourceRect = remember(mediaList.getOrNull(safeInitialIndex)?.id, mediaList.size, safeInitialIndex) {
        mediaList.getOrNull(safeInitialIndex)?.let(sourceBoundsProvider)
    }
    val enterStartTransform = remember(enterSourceRect, containerSize, containerTopLeft) {
        computeSourceZoomTransform(enterSourceRect, containerSize, containerTopLeft)
    }
    // 仅在首次拿到有效容器尺寸后启动打开缩放，避免首帧闪现全屏黑底或 1x 原图。
    LaunchedEffect(hasContainerSize, motionActive, viewerEnterDurationMs, useOverlayHost, mediaList.isEmpty()) {
        if (!motionActive || viewerEnterDurationMs <= 0 || !useOverlayHost || mediaList.isEmpty()) {
            if (enterProgress.value < 1f) enterProgress.snapTo(1f)
            return@LaunchedEffect
        }
        if (hasContainerSize && enterProgress.value < 1f) {
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = viewerEnterDurationMs,
                    easing = EaseSlide,
                ),
            )
        }
    }

    var isExiting by remember { mutableStateOf(false) }
    var exitStartTransform by remember { mutableStateOf(ImageZoomTransform.Identity) }
    var exitTargetTransform by remember { mutableStateOf<ImageZoomTransform?>(null) }
    var exitStartScrimAlpha by remember { mutableStateOf(1f) }
    val currentMediaRef = remember { arrayOf<RippoMedia?>(null) }
    if (currentMediaRef[0] == null) {
        currentMediaRef[0] = mediaList.getOrNull(safeInitialIndex)
    }
    val latestSourceBoundsProvider by rememberUpdatedState(sourceBoundsProvider)
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestOnDragDismissed by rememberUpdatedState(onDragDismissed)
    val latestMotionActive by rememberUpdatedState(motionActive)
    val latestViewerExitDurationMs by rememberUpdatedState(viewerExitDurationMs)
    val latestUseOverlayHost by rememberUpdatedState(useOverlayHost)

    // 单次关闭门禁：防止双击/连点/拖拽/系统返回并发触发两次 onDismiss（双 pop），
    // 且退场提交后保持终态（alpha=0f），绝不在离开组合前复位回 0 造成闪回。
    var dismissCommitted by remember { mutableStateOf(false) }
    var dragUnderlayShown by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            if (dragUnderlayShown) {
                onDragDismissActiveChange?.invoke(false)
            }
        }
    }
    val triggerZoomDismiss: (fromDrag: Boolean) -> Unit = { fromDrag ->
        if (!dismissCommitted) {
            dismissCommitted = true
            val targetCallback = if (fromDrag) (latestOnDragDismissed ?: latestOnDismiss) else latestOnDismiss
            val mediaForExit = currentMediaRef[0]
            val resolvedTarget = if (mediaForExit != null) {
                computeSourceZoomTransform(
                    sourceRect = latestSourceBoundsProvider(mediaForExit),
                    containerSize = containerSize,
                    containerTopLeft = containerTopLeft,
                )
            } else {
                null
            }
            if (!latestMotionActive || latestViewerExitDurationMs <= 0 ||
                !latestUseOverlayHost || mediaForExit == null
            ) {
                isExiting = true
                exitStartTransform = ImageZoomTransform.Identity
                exitTargetTransform = resolvedTarget
                exitStartScrimAlpha = 0f
                scope.launch {
                    enterProgress.stop()
                    exitFraction.snapTo(1f)
                }
                targetCallback()
            } else {
                val startDistance = hypot(dragOffsetX.value, dragOffsetY.value)
                val enterT = enterProgress.value
                val enterSnapshot = if (!fromDrag && enterT < 1f) {
                    val enterBase = enterStartTransform ?: ImageZoomTransform(
                        scale = VIEWER_FALLBACK_SCALE,
                        translationX = 0f,
                        translationY = 0f,
                    )
                    lerpImageZoomTransform(enterBase, ImageZoomTransform.Identity, enterT)
                } else {
                    null
                }
                exitStartTransform = if (fromDrag) {
                    ImageZoomTransform(
                        scale = computeDismissScale(startDistance, dismissThresholdPx),
                        translationX = dragOffsetX.value,
                        translationY = dragOffsetY.value.coerceAtLeast(0f),
                    )
                } else {
                    enterSnapshot ?: ImageZoomTransform.Identity
                }
                exitTargetTransform = resolvedTarget
                exitStartScrimAlpha = if (fromDrag) {
                    computeDismissBackdropAlpha(startDistance, dismissThresholdPx)
                } else {
                    enterT.coerceIn(0f, 1f)
                }
                isExiting = true
                scope.launch {
                    enterProgress.stop()
                    exitFraction.snapTo(0f)
                    exitFraction.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = latestViewerExitDurationMs,
                            easing = EaseSlide,
                        ),
                    )
                    // 保持退出终态（exitFraction=1f、alpha=0f），绝不在宿主移除页面前复位造成闪回。
                    targetCallback()
                }
            }
        }
    }
    val requestImmediateDismiss: () -> Unit = { triggerZoomDismiss(false) }

    BackHandler(enabled = useOverlayHost && !dismissCommitted) {
        triggerZoomDismiss(false)
    }

    var showChrome by remember(hideTopBarByDefault) { mutableStateOf(!hideTopBarByDefault) }
    var internalProgress by remember { mutableStateOf<DownloadProgress?>(null) }
    val activeProgress = externalDownloadProgress ?: internalProgress

    val dragActive by remember(density) {
        derivedStateOf { hypot(dragOffsetX.value, dragOffsetY.value) > 0.5f }
    }
    val chromeVisible by remember(density) {
        derivedStateOf { hypot(dragOffsetX.value, dragOffsetY.value) < chromeHidePx }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    containerSize = coords.size
                    containerTopLeft = coords.positionInRoot()
                }
            }
            .drawBehind {
                val alpha = when {
                    isExiting -> exitStartScrimAlpha * (1f - exitFraction.value)
                    !hasContainerSize && motionActive && useOverlayHost && mediaList.isNotEmpty() -> 0f
                    else -> {
                        val distance = hypot(dragOffsetX.value, dragOffsetY.value)
                        computeDismissBackdropAlpha(distance, dismissThresholdPx) * enterProgress.value
                    }
                }.coerceIn(0f, 1f)
                drawRect(Color.Black.copy(alpha = alpha))
            }
            .testTag("image_viewer_root"),
    ) {
        if (mediaList.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(16.dp),
            ) {
                ViewerCloseButton(
                    onClick = requestImmediateDismiss,
                    modifier = Modifier.align(Alignment.TopStart),
                )
                Text(
                    text = "暂无可查看的图片",
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            return@Box
        }

        val safeInitial = initialIndex.coerceIn(0, mediaList.lastIndex)
        val mediaListIds = mediaList.map { it.id }
        key(mediaListIds, safeInitial) {
            val pagerState = rememberPagerState(
                initialPage = safeInitial,
                pageCount = { mediaList.size },
            )
            val liveItemStates = remember(mediaListIds) {
                mutableStateMapOf<String, LivePhotoItemPlaybackState>()
            }
            val currentPage = pagerState.currentPage.coerceIn(0, mediaList.lastIndex)
            val currentMedia = mediaList[currentPage]
            currentMediaRef[0] = currentMedia
            val currentItemState = liveItemStates[currentMedia.id] ?: LivePhotoItemPlaybackState()
            val isCurrentLivePlaying = isLivePhotoPlayingForPage(
                media = currentMedia,
                isCurrentPage = true,
                overridePlaying = currentItemState.overridePlaying,
                failed = currentItemState.failed,
                autoPlayLivePhoto = autoPlayLivePhoto,
            )
            val toggleLivePlayback: (RippoMedia) -> Unit = { target ->
                val currentState = liveItemStates[target.id] ?: LivePhotoItemPlaybackState()
                val currentlyPlaying = isLivePhotoPlayingForPage(
                    media = target,
                    isCurrentPage = true,
                    overridePlaying = currentState.overridePlaying,
                    failed = currentState.failed,
                    autoPlayLivePhoto = autoPlayLivePhoto,
                )
                val updated = reduceLivePhotoItemState(
                    currentState,
                    LivePhotoPlaybackAction.Toggle(currentlyPlaying),
                )
                liveItemStates[target.id] = updated
                onToggleLivePhoto?.invoke(target, updated.overridePlaying == true)
            }
            val onLivePlaybackFailed: (RippoMedia) -> Unit = { target ->
                val currentState = liveItemStates[target.id] ?: LivePhotoItemPlaybackState()
                liveItemStates[target.id] = reduceLivePhotoItemState(
                    currentState,
                    LivePhotoPlaybackAction.PlaybackFailed,
                )
                onToggleLivePhoto?.invoke(target, false)
            }
            var saveSheetTarget by remember { mutableStateOf<RippoMedia?>(null) }
            val saveStandardImage: (RippoMedia) -> Unit = { target ->
                if (onSaveStandard != null) {
                    onSaveStandard(target)
                } else if (downloadManager != null) {
                    scope.launch {
                        downloadManager.downloadSingle(
                            media = target,
                            preferUnwatermarked = false,
                            saveMotionPhoto = false,
                        ).collect { snapshot ->
                            internalProgress = snapshot
                        }
                    }
                }
            }
            val saveOriginalImage: (RippoMedia) -> Unit = { target ->
                if (onSaveOriginal != null) {
                    onSaveOriginal(target)
                } else if (downloadManager != null) {
                    scope.launch {
                        downloadManager.downloadSingle(
                            media = target,
                            preferUnwatermarked = true,
                            saveMotionPhoto = true,
                        ).collect { snapshot ->
                            internalProgress = snapshot
                        }
                    }
                }
            }
            val saveAllImages: () -> Unit = {
                if (onSaveAll != null) {
                    onSaveAll(mediaList)
                } else if (downloadManager != null) {
                    scope.launch {
                        downloadManager.downloadBatch(
                            mediaList = mediaList,
                            preferUnwatermarked = preferUnwatermarked,
                        ).collect { snapshot ->
                            internalProgress = snapshot
                        }
                    }
                }
            }

            CompositionLocalProvider(LocalViewerHighQualityDecode provides highQualityDecode) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val activeTransform = when {
                            isExiting -> {
                                val resolvedTarget = exitTargetTransform ?: ImageZoomTransform(
                                    scale = minOf(exitStartTransform.scale, VIEWER_FALLBACK_SCALE),
                                    translationX = exitStartTransform.translationX,
                                    translationY = exitStartTransform.translationY,
                                )
                                lerpImageZoomTransform(
                                    exitStartTransform,
                                    resolvedTarget,
                                    exitFraction.value,
                                )
                            }
                            enterProgress.value < 1f -> {
                                val start = enterStartTransform ?: ImageZoomTransform(
                                    scale = VIEWER_FALLBACK_SCALE,
                                    translationX = 0f,
                                    translationY = 0f,
                                )
                                lerpImageZoomTransform(
                                    start,
                                    ImageZoomTransform.Identity,
                                    enterProgress.value,
                                )
                            }
                            else -> {
                                val distance = hypot(dragOffsetX.value, dragOffsetY.value)
                                ImageZoomTransform(
                                    scale = computeDismissScale(distance, dismissThresholdPx),
                                    translationX = dragOffsetX.value,
                                    translationY = dragOffsetY.value.coerceAtLeast(0f),
                                )
                            }
                        }
                        translationX = activeTransform.translationX
                        translationY = activeTransform.translationY
                        scaleX = activeTransform.scale
                        scaleY = activeTransform.scale
                        alpha = when {
                            isExiting -> {
                                if (exitTargetTransform != null) {
                                    // 缩回目标缩略图期间保持清晰，落位最后阶段柔和溶入底图。
                                    (1f - ((exitFraction.value - 0.78f) / 0.22f).coerceIn(0f, 1f))
                                        .coerceIn(0f, 1f)
                                } else {
                                    (1f - exitFraction.value).coerceIn(0f, 1f)
                                }
                            }
                            !hasContainerSize && motionActive && useOverlayHost -> 0f
                            enterProgress.value < 1f -> {
                                if (enterStartTransform != null) {
                                    (0.65f + 0.35f * (enterProgress.value / 0.25f).coerceIn(0f, 1f))
                                        .coerceIn(0f, 1f)
                                } else {
                                    enterProgress.value.coerceIn(0f, 1f)
                                }
                            }
                            else -> 1f
                        }
                    }
                    .testTag("image_viewer_pager"),
            ) { page ->
                val safePage = page.coerceIn(0, mediaList.lastIndex)
                val media = mediaList[safePage]
                val itemState = liveItemStates[media.id] ?: LivePhotoItemPlaybackState()
                val pageLivePlaying = isLivePhotoPlayingForPage(
                    media = media,
                    isCurrentPage = safePage == currentPage,
                    overridePlaying = itemState.overridePlaying,
                    failed = itemState.failed,
                    autoPlayLivePhoto = autoPlayLivePhoto,
                )
                val liveStreamUrl = media.liveVideoUrl
                    ?.takeIf { it.isNotBlank() }
                    ?.let { WeiboMediaHeaders.upgradeToHttps(it) }

                key(media.id) {
                    ViewerImagePage(
                        media = media,
                        isLivePlaying = pageLivePlaying,
                        isPagerOrDragInteracting = pagerState.isScrollInProgress || dragActive,
                        dismissThresholdPx = dismissThresholdPx,
                        zoomDurationMs = viewerZoomDurationMs,
                        onTap = {
                            if (hideTopBarByDefault && !showChrome && !dismissCommitted) {
                                showChrome = true
                            } else if (clickToReturnEnabled) {
                                requestImmediateDismiss()
                            } else if (!dismissCommitted) {
                                showChrome = !showChrome
                            }
                        },
                        dragToReturnEnabled = dragToReturnEnabled,
                        onLongPress = {
                            if (!dismissCommitted && !dragActive && !pagerState.isScrollInProgress) {
                                if (hapticFeedbackEnabled) {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                saveSheetTarget = media
                            }
                        },
                        onVerticalDragDelta = { delta ->
                            if (!dismissCommitted) {
                                if (!dragUnderlayShown) {
                                    dragUnderlayShown = true
                                    onDragDismissActiveChange?.invoke(true)
                                }
                                scope.launch {
                                    if (!dismissCommitted) {
                                        dragOffsetX.snapTo(dragOffsetX.value + delta.x)
                                        dragOffsetY.snapTo((dragOffsetY.value + delta.y).coerceAtLeast(0f))
                                    }
                                }
                            }
                        },
                        onVerticalDragEnd = { velocity ->
                            if (dismissCommitted) return@ViewerImagePage
                            val distance = hypot(dragOffsetX.value, dragOffsetY.value)
                            if (
                                shouldDismissOnDragRelease(
                                    dragOffsetY = distance,
                                    dismissThresholdPx = dismissThresholdPx,
                                    velocityY = velocity.y,
                                    velocityThresholdPx = dismissVelocityThresholdPx,
                                )
                            ) {
                                triggerZoomDismiss(true)
                            } else {
                                scope.launch {
                                    coroutineScope {
                                        launch { dragOffsetX.animateTo(0f, SpringDismissCancel) }
                                        launch { dragOffsetY.animateTo(0f, SpringDismissCancel) }
                                    }
                                    if (!dismissCommitted && dragUnderlayShown) {
                                        dragUnderlayShown = false
                                        onDragDismissActiveChange?.invoke(false)
                                    }
                                }
                            }
                        },
                        imageContent = imageContent,
                        liveStreamUrl = liveStreamUrl,
                        liveVideoContent = liveVideoContent,
                        onLivePlaybackFailed = { onLivePlaybackFailed(media) },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("image_viewer_page_$safePage"),
                    )
                }
            }
            }

            // 顶部极简栏：关闭按钮、来源标签、长图/GIF 标识
            // 注意：退场瞬间通过 graphicsLayer alpha=0f 视觉隐藏，保留节点至宿主移除/拖拽收起，
            // 以维持 V5.2 rapidCloseClicks 单次门禁测试语义与零视觉残留。
            AnimatedVisibility(
                visible = showChrome && chromeVisible,
                enter = fadeIn(),
                exit = ExitTransition.None,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .graphicsLayer {
                        alpha = when {
                            isExiting || dismissCommitted -> 0f
                            enterProgress.value < 1f ->
                                ((enterProgress.value - 0.35f) / 0.65f).coerceIn(0f, 1f)
                            else -> computeViewerChromeAlpha(
                                hypot(dragOffsetX.value, dragOffsetY.value),
                                dismissThresholdPx,
                            )
                        }
                    },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ViewerCloseButton(onClick = requestImmediateDismiss)

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isTallImage(currentMedia)) {
                            ViewerStatusPill(
                                text = "长图",
                                modifier = Modifier.testTag("image_viewer_tall_badge"),
                            )
                        }
                        if (currentMedia.type == MediaType.GIF) {
                            ViewerStatusPill(
                                text = "GIF",
                                icon = {
                                    Icon(
                                        imageVector = RippoIcons.GifBadge,
                                        contentDescription = "GIF",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                modifier = Modifier.testTag("image_viewer_gif_badge"),
                            )
                        }
                        ViewerStatusPill(
                            text = source.label,
                            modifier = Modifier.testTag("image_viewer_source_badge"),
                        )
                    }
                }
            }

            // 底部极简悬浮工具条：页码、实况切换、存原图、批量存全部
            AnimatedVisibility(
                visible = showChrome && chromeVisible,
                enter = fadeIn(),
                exit = ExitTransition.None,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
                    .graphicsLayer {
                        alpha = when {
                            isExiting || dismissCommitted -> 0f
                            enterProgress.value < 1f ->
                                ((enterProgress.value - 0.35f) / 0.65f).coerceIn(0f, 1f)
                            else -> computeViewerChromeAlpha(
                                hypot(dragOffsetX.value, dragOffsetY.value),
                                dismissThresholdPx,
                            )
                        }
                    },
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (activeProgress != null && activeProgress.status != DownloadStatus.IDLE) {
                        DownloadFeedbackBanner(
                            progress = activeProgress,
                            modifier = Modifier.testTag("image_viewer_download_progress"),
                        )
                    }

                    Surface(
                        color = Color(0xCC121212),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 0.75.dp,
                                color = Color.White.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(24.dp),
                            ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${currentPage + 1}/${mediaList.size}",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.testTag("image_viewer_page_indicator"),
                            )

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (hasLivePhotoBadge(currentMedia)) {
                                    ViewerActionPill(
                                        label = livePhotoBadgeLabel(
                                            isPlaying = isCurrentLivePlaying,
                                            failed = currentItemState.failed,
                                        ),
                                        highlighted = isCurrentLivePlaying,
                                        onClick = { toggleLivePlayback(currentMedia) },
                                        icon = {
                                            Icon(
                                                imageVector = RippoIcons.LivePhoto,
                                                contentDescription = "实况切换",
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                        modifier = Modifier.testTag("image_viewer_live_badge"),
                                    )
                                }

                                ViewerActionPill(
                                    label = "存原图",
                                    onClick = {
                                        if (onSaveOriginal != null) {
                                            onSaveOriginal(currentMedia)
                                        } else if (downloadManager != null) {
                                            scope.launch {
                                                downloadManager.downloadSingle(
                                                    media = currentMedia,
                                                    preferUnwatermarked = preferUnwatermarked,
                                                ).collect { snapshot ->
                                                    internalProgress = snapshot
                                                }
                                            }
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = RippoIcons.Download,
                                            contentDescription = "存原图",
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    modifier = Modifier.testTag("image_viewer_save_single"),
                                )

                                if (mediaList.size > 1) {
                                    ViewerActionPill(
                                        label = "批量存全部",
                                        onClick = saveAllImages,
                                        icon = {
                                            Icon(
                                                imageVector = RippoIcons.BatchDownload,
                                                contentDescription = "批量存全部",
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                        modifier = Modifier.testTag("image_viewer_save_all"),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val sheetTarget = saveSheetTarget
            if (sheetTarget != null && !dismissCommitted) {
                val sheetIsLive = hasLivePhotoBadge(sheetTarget)
                val sheetItemState = liveItemStates[sheetTarget.id] ?: LivePhotoItemPlaybackState()
                val sheetLivePlaying = isLivePhotoPlayingForPage(
                    media = sheetTarget,
                    isCurrentPage = true,
                    overridePlaying = sheetItemState.overridePlaying,
                    failed = sheetItemState.failed,
                    autoPlayLivePhoto = autoPlayLivePhoto,
                )
                ImageViewerSaveActionSheet(
                    isLivePhoto = sheetIsLive,
                    isLivePlaying = sheetLivePlaying,
                    totalCount = mediaList.size,
                    onDismiss = { saveSheetTarget = null },
                    onSaveStandard = {
                        saveSheetTarget = null
                        saveStandardImage(sheetTarget)
                    },
                    onSaveOriginal = {
                        saveSheetTarget = null
                        saveOriginalImage(sheetTarget)
                    },
                    onSaveAll = {
                        saveSheetTarget = null
                        saveAllImages()
                    },
                    onToggleLive = {
                        saveSheetTarget = null
                        toggleLivePlayback(sheetTarget)
                    },
                )
            }
        }
    }
}

@Composable
private fun ViewerImagePage(
    media: RippoMedia,
    isLivePlaying: Boolean,
    isPagerOrDragInteracting: Boolean = false,
    dismissThresholdPx: Float,
    zoomDurationMs: Int = DurationImageZoom,
    dragToReturnEnabled: Boolean = true,
    onTap: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    onVerticalDragDelta: (Offset) -> Unit,
    onVerticalDragEnd: (Velocity) -> Unit,
    imageContent: (@Composable (
        media: RippoMedia,
        isLivePlaying: Boolean,
        modifier: Modifier,
        contentScale: ContentScale,
        alignment: Alignment,
    ) -> Unit)?,
    liveStreamUrl: String?,
    liveVideoContent: (@Composable (
        streamUrl: String,
        isPlaying: Boolean,
        onPlaybackFailed: () -> Unit,
        modifier: Modifier,
    ) -> Unit)?,
    onLivePlaybackFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tall = remember(media.id, media.width, media.height) { isTallImage(media) }
    val scrollState = key(media.id) { rememberScrollState() }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val scale = remember(media.id) { Animatable(VIEWER_MIN_SCALE) }
    val offset = remember(media.id) { Animatable(Offset.Zero, Offset.VectorConverter) }
    val pageScope = rememberCoroutineScope()
    val latestOnTap by rememberUpdatedState(onTap)
    val latestOnLongPress by rememberUpdatedState(onLongPress)
    val zoomedIn by remember {
        derivedStateOf { scale.value > 1.01f }
    }

    val gestureModifier = Modifier
        .onSizeChanged { containerSize = it }
        .pointerInput(media.id, containerSize) {
            detectTapGestures(
                onTap = { latestOnTap() },
                onLongPress = { latestOnLongPress?.invoke() },
                onDoubleTap = { tapOffset ->
                    pageScope.launch {
                        if (scale.value > 1.05f) {
                            if (zoomDurationMs <= 0) {
                                scale.snapTo(VIEWER_MIN_SCALE)
                                offset.snapTo(Offset.Zero)
                            } else {
                                launch {
                                    scale.animateTo(
                                        targetValue = VIEWER_MIN_SCALE,
                                        animationSpec = tween(zoomDurationMs, easing = EaseSlide),
                                    )
                                }
                                offset.animateTo(
                                    targetValue = Offset.Zero,
                                    animationSpec = tween(zoomDurationMs, easing = EaseSlide),
                                )
                            }
                        } else {
                            val targetScale = VIEWER_DOUBLE_TAP_SCALE
                            val center = Offset(
                                x = containerSize.width / 2f,
                                y = containerSize.height / 2f,
                            )
                            val rawOffset = (center - tapOffset) * (targetScale - 1f)
                            val targetOffset = clampZoomOffset(rawOffset, targetScale, containerSize)
                            if (zoomDurationMs <= 0) {
                                scale.snapTo(targetScale)
                                offset.snapTo(targetOffset)
                            } else {
                                launch {
                                    scale.animateTo(
                                        targetValue = targetScale,
                                        animationSpec = tween(zoomDurationMs, easing = EaseSlide),
                                    )
                                }
                                offset.animateTo(
                                    targetValue = targetOffset,
                                    animationSpec = tween(zoomDurationMs, easing = EaseSlide),
                                )
                            }
                        }
                    }
                },
            )
        }
        .pointerInput(media.id, tall, dismissThresholdPx, dragToReturnEnabled) {
            awaitEachGesture {
                val firstDown = awaitFirstDown(requireUnconsumed = false)
                var dismissingVertically = false
                val velocityTracker = VelocityTracker()
                velocityTracker.addPosition(firstDown.uptimeMillis, firstDown.position)
                do {
                    val event = awaitPointerEvent()
                    val pointerCount = event.changes.count { it.pressed }
                    val zoomChange = event.calculateZoom()
                    val panChange = event.calculatePan()
                    event.changes.firstOrNull()?.let { change ->
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                    }

                    if (pointerCount > 1 || scale.value > 1.01f) {
                        val nextScale = (scale.value * zoomChange).coerceIn(VIEWER_MIN_SCALE, VIEWER_MAX_SCALE)
                        val nextOffset = if (nextScale <= 1.01f) {
                            Offset.Zero
                        } else {
                            clampZoomOffset(offset.value + panChange, nextScale, containerSize)
                        }
                        pageScope.launch {
                            scale.snapTo(nextScale)
                            offset.snapTo(nextOffset)
                        }
                        event.changes.forEach { change ->
                            if (change.positionChanged()) {
                                change.consume()
                            }
                        }
                    } else {
                        val canDismissFromTop = !tall || scrollState.value == 0
                        val looksLikeDownDrag = panChange.y > 0f && abs(panChange.y) > abs(panChange.x) * 1.15f
                        if (dragToReturnEnabled && canDismissFromTop && (dismissingVertically || looksLikeDownDrag)) {
                            dismissingVertically = true
                            onVerticalDragDelta(Offset(panChange.x, panChange.y))
                            event.changes.forEach { change ->
                                if (change.positionChanged()) {
                                    change.consume()
                                }
                            }
                        }
                    }
                } while (event.changes.any { it.pressed })

                if (dismissingVertically) {
                    onVerticalDragEnd(velocityTracker.calculateVelocity())
                }
            }
        }

    val imageScale = if (tall) ContentScale.FillWidth else ContentScale.Fit
    val imageAlignment = if (tall) Alignment.TopCenter else Alignment.Center
    val transformModifier = Modifier.graphicsLayer {
        val currentScale = scale.value
        val currentOffset = offset.value
        scaleX = currentScale
        scaleY = currentScale
        translationX = currentOffset.x
        translationY = currentOffset.y
    }

    val effectiveLivePlaying = isLivePlaying && !isPagerOrDragInteracting && !zoomedIn

    Box(
        modifier = modifier.then(gestureModifier),
        contentAlignment = imageAlignment,
    ) {
        if (tall) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState, enabled = !zoomedIn),
                contentAlignment = Alignment.TopCenter,
            ) {
                ViewerImageSlot(
                    media = media,
                    isLivePlaying = effectiveLivePlaying,
                    imageContent = imageContent,
                    liveStreamUrl = liveStreamUrl,
                    liveVideoContent = liveVideoContent,
                    onLivePlaybackFailed = onLivePlaybackFailed,
                    contentScale = imageScale,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(transformModifier),
                )
            }
        } else {
            ViewerImageSlot(
                media = media,
                isLivePlaying = effectiveLivePlaying,
                imageContent = imageContent,
                liveStreamUrl = liveStreamUrl,
                liveVideoContent = liveVideoContent,
                onLivePlaybackFailed = onLivePlaybackFailed,
                contentScale = imageScale,
                alignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .then(transformModifier),
            )
        }
    }
}

@Composable
private fun ViewerImageSlot(
    media: RippoMedia,
    isLivePlaying: Boolean,
    imageContent: (@Composable (
        media: RippoMedia,
        isLivePlaying: Boolean,
        modifier: Modifier,
        contentScale: ContentScale,
        alignment: Alignment,
    ) -> Unit)?,
    liveStreamUrl: String?,
    liveVideoContent: (@Composable (
        streamUrl: String,
        isPlaying: Boolean,
        onPlaybackFailed: () -> Unit,
        modifier: Modifier,
    ) -> Unit)?,
    onLivePlaybackFailed: () -> Unit,
    contentScale: ContentScale,
    alignment: Alignment,
    modifier: Modifier = Modifier,
) {
    if (imageContent != null) {
        imageContent(media, isLivePlaying, modifier, contentScale, alignment)
    } else {
        val modelUrl = viewerImagePrimaryUrl(media)
        val thumbnailUnderlayUrl = remember(media.originalUrl, media.thumbnailUrl) {
            viewerImageThumbnailUnderlayUrl(media)
        }
        val context = LocalPlatformContext.current
        val highQualityDecode = LocalViewerHighQualityDecode.current
        val request = remember(modelUrl, context, highQualityDecode) {
            buildViewerImageRequest(context, modelUrl, highQualityDecode)
        }
        val thumbnailRequest = remember(thumbnailUnderlayUrl, context) {
            thumbnailUnderlayUrl?.let { url ->
                buildViewerImageRequest(context, url, highQualityDecode = false)
            }
        }
        // 主图成功后移除缩略图底层，避免多页常驻两份位图占用内存；
        // 主图失败时重新露出缩略图兜底。
        var primaryImageReady by remember(modelUrl) { mutableStateOf(false) }
        val imageLayerModifier = if (contentScale == ContentScale.FillWidth) {
            Modifier.fillMaxWidth()
        } else {
            Modifier.fillMaxSize()
        }
        Box(modifier = modifier, contentAlignment = alignment) {
            if (thumbnailRequest != null && !primaryImageReady) {
                AsyncImage(
                    model = thumbnailRequest,
                    contentDescription = null,
                    contentScale = contentScale,
                    alignment = alignment,
                    modifier = imageLayerModifier.testTag("image_viewer_thumb_${media.id}"),
                )
            }
            AsyncImage(
                model = request,
                contentDescription = "图片 ${media.id}",
                contentScale = contentScale,
                alignment = alignment,
                onSuccess = { primaryImageReady = true },
                onError = { primaryImageReady = false },
                modifier = imageLayerModifier.testTag("image_viewer_static_${media.id}"),
            )
            if (isLivePlaying && liveStreamUrl != null) {
                if (liveVideoContent != null) {
                    liveVideoContent(
                        liveStreamUrl,
                        isLivePlaying,
                        onLivePlaybackFailed,
                        Modifier.matchParentSize(),
                    )
                } else {
                    LivePhotoVideoLayer(
                        streamUrl = liveStreamUrl,
                        onPlaybackFailed = onLivePlaybackFailed,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewerCloseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(Color(0x99121212))
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .testTag("image_viewer_close_button"),
    ) {
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = "关闭看图器",
            tint = Color.White,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ViewerStatusPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x99121212))
            .border(0.75.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            icon()
        }
        Text(
            text = text,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun ViewerActionPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    icon: (@Composable () -> Unit)? = null,
) {
    val bgColor = if (highlighted) Color(0xFF2B6CB0) else Color.White.copy(alpha = 0.12f)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            icon()
            Spacer(modifier = Modifier.width(4.dp))
        }
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun DownloadFeedbackBanner(
    progress: DownloadProgress,
    modifier: Modifier = Modifier,
) {
    val message = when (progress.status) {
        DownloadStatus.IDLE -> ""
        DownloadStatus.RUNNING -> "正在保存 ${progress.processedCount}/${progress.totalCount}..."
        DownloadStatus.COMPLETED -> "已保存 ${progress.completedCount}/${progress.totalCount} 张原图"
        DownloadStatus.PARTIAL_FAILURE -> "保存完成 ${progress.completedCount}/${progress.totalCount}（${progress.failedCount} 张失败）"
        DownloadStatus.FAILED -> "保存失败（${progress.failedCount} 项）"
    }
    if (message.isBlank()) return

    Surface(
        color = Color(0xD91A1A1A),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.border(
            width = 0.75.dp,
            color = Color.White.copy(alpha = 0.16f),
            shape = RoundedCornerShape(16.dp),
        ),
    ) {
        Text(
            text = message,
            color = Color.White,
            fontSize = 12.sp,
            modifier = Modifier.padding(PaddingValues(horizontal = 12.dp, vertical = 6.dp)),
        )
    }
}

/**
 * V6.2 长按图片操作菜单（参考 Share / 微博原版保存逻辑）。
 *
 * 严格读取 [LocalRippoThemeTokens]：容器使用 `cardSurface`，`tonalElevation = 0.dp`，
 * 杜绝 Material3 默认紫色泄露，完整适配 Light / Dark / AMOLED 三套主题。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImageViewerSaveActionSheet(
    isLivePhoto: Boolean,
    isLivePlaying: Boolean,
    totalCount: Int,
    onDismiss: () -> Unit,
    onSaveStandard: () -> Unit,
    onSaveOriginal: () -> Unit,
    onSaveAll: () -> Unit,
    onToggleLive: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        containerColor = tokens.cardSurface,
        contentColor = tokens.textPrimary,
        scrimColor = Color.Black.copy(alpha = 0.45f),
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(tokens.outline),
                )
            }
        },
        modifier = Modifier.testTag("image_viewer_save_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 8.dp),
        ) {
            SaveSheetActionRow(
                label = "保存图片",
                icon = RippoIcons.Download,
                iconTint = tokens.textPrimary,
                textColor = tokens.textPrimary,
                onClick = onSaveStandard,
                modifier = Modifier.testTag("action_sheet_save_standard"),
            )
            HorizontalDivider(thickness = 0.5.dp, color = tokens.hairline)

            SaveSheetActionRow(
                label = if (isLivePhoto) "保存实况原图" else "保存原图",
                icon = RippoIcons.Download,
                iconTint = tokens.textPrimary,
                textColor = tokens.textPrimary,
                onClick = onSaveOriginal,
                modifier = Modifier.testTag("action_sheet_save_original"),
            )

            if (totalCount > 1) {
                HorizontalDivider(thickness = 0.5.dp, color = tokens.hairline)
                SaveSheetActionRow(
                    label = "保存全部图片（共 $totalCount 张）",
                    icon = RippoIcons.BatchDownload,
                    iconTint = tokens.textPrimary,
                    textColor = tokens.textPrimary,
                    onClick = onSaveAll,
                    modifier = Modifier.testTag("action_sheet_save_all"),
                )
            }

            if (isLivePhoto) {
                HorizontalDivider(thickness = 0.5.dp, color = tokens.hairline)
                SaveSheetActionRow(
                    label = if (isLivePlaying) "暂停实况" else "播放实况",
                    icon = RippoIcons.LivePhoto,
                    iconTint = if (isLivePlaying) tokens.accent else tokens.textPrimary,
                    textColor = tokens.textPrimary,
                    onClick = onToggleLive,
                    modifier = Modifier.testTag("action_sheet_toggle_live"),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .background(tokens.repostBlockBg),
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .testTag("action_sheet_cancel"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "取消",
                    color = tokens.textSecondary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun SaveSheetActionRow(
    label: String,
    icon: ImageVector,
    iconTint: Color,
    textColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            color = textColor,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
