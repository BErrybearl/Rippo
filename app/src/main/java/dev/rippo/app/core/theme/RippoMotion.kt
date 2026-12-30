package dev.rippo.app.core.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import kotlin.math.roundToInt

/**
 * Rippo全站动效令牌中心（Wave 5B-2）。
 *
 * 所有过渡曲线、时长与弹簧只从这里取值，避免各处动画各自为政。
 * 本文件不依赖 Android Context / 资源，可直接在纯 JVM 单测中引用。
 *
 * 动效速度缩放调用约定：
 * 1. `speedScale` 取 `RippoPreferencesState.animationSpeedScale`（0.75 快 / 1.0 标准 / 1.35 舒缓 / 0 关闭）。
 * 2. `systemScale` 取系统 `Settings.Global.ANIMATOR_DURATION_SCALE`（关闭系统动画时为 0）：
 *    `Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)`。
 * 3. 时长统一走 [motionDuration]：返回 0 表示「关闭动效 → 直接跳变」（不要再传 0 给 tween，**跳过动画**）；
 *    需要乘子时用 [motionScaleOrZero]。
 */

/* ---------------------------------------------------------------------------------------------
 * 统一曲线
 * ------------------------------------------------------------------------------------------- */

/** 标准二级页 Push/Pop 横滑过渡。 */
val EaseSlide = CubicBezierEasing(0.30f, 0.0f, 0.10f, 1.0f)

/** 展开/折叠类（抽屉、分组下拉）进场。 */
val EaseExpandIn = CubicBezierEasing(0.32f, 0.08f, 0.18f, 1.0f)

/** 顶/底控制栏入场（快速进入、缓出）。 */
val EaseChromeEnter = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

/** 顶/底控制栏退场（缓起、快出）。 */
val EaseChromeExit = CubicBezierEasing(0.40f, 0.0f, 0.20f, 1.0f)

/** 看图器拖拽关闭的非线性缩放/背景衰减曲线。 */
val EaseDragScale = CubicBezierEasing(0.0f, 0.0f, 0.40f, 1.0f)

/* ---------------------------------------------------------------------------------------------
 * 统一时长（毫秒，标准 1.0× 动效速度）
 * ------------------------------------------------------------------------------------------- */

/** 标准二级页推入/退出。 */
const val DurationSlide = 320

/** 主底栏 Tab 淡切。 */
const val DurationTabFade = 220

/** 模态页 / 面板进场（底部上滑 + 淡入）。 */
const val DurationSheetEnter = 280

/** 模态页 / 面板退场（下滑 + 淡出）。 */
const val DurationSheetExit = 240

/** 看图器双击缩放 / 提交关闭的缩放淡出。 */
const val DurationImageZoom = 440

/** 看图器入场：缩略图原位锚点放大到全屏。 */
const val DurationViewerEnter = 190

/** 看图器退场：从当前页缩放回缩略图原位。 */
const val DurationViewerExit = 180

/** 顶/底栏停滚后的自动吸附。 */
const val DurationBarSettle = 200

/* ---------------------------------------------------------------------------------------------
 * 统一弹簧（spring dsl 常量，可直接传给 Animatable.animateTo / animateFloatAsState）
 * ------------------------------------------------------------------------------------------- */

/** 拖拽关闭被取消（未达提交阈值 / 反向甩回）：承接松手速度弹回居中。 */
val SpringDismissCancel: SpringSpec<Float> = spring(dampingRatio = 0.78f, stiffness = 320f)

/** 拖拽关闭提交：沿拖动矢量加速甩出，不回弹（临界阻尼）。 */
val SpringDismissCommit: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 520f)

/** 预测性返回取消：从手指进度弹性回位。 */
val SpringBackCancel: SpringSpec<Float> = spring(dampingRatio = 0.80f, stiffness = 360f)

/* ---------------------------------------------------------------------------------------------
 * 动效速度缩放（可单测的纯函数）
 * ------------------------------------------------------------------------------------------- */

/** `RippoPreferenceBounds.MIN_ANIMATION_SPEED_SCALE` 的镜像，避免 core 层反向依赖 data 层。 */
const val MOTION_SPEED_SCALE_MIN = 0f

/** `RippoPreferenceBounds.MAX_ANIMATION_SPEED_SCALE` 的镜像。 */
const val MOTION_SPEED_SCALE_MAX = 1.35f

/**
 * 合并「应用内动效速度缩放」与「系统动画时长缩放」后的乘子。
 *
 * - 任一为 0 都视为关闭动效 → 返回 0f（调用方应跳过动画、直接设终值）。
 * - 0.75 → 时长 75%（更快）；1.35 → 时长 135%（更舒缓）；1.0 → 标准。
 * - 越界的 `speedScale` 钳制到 [MOTION_SPEED_SCALE_MIN, MOTION_SPEED_SCALE_MAX]。
 */
fun motionScaleOrZero(speedScale: Float, systemScale: Float = 1f): Float {
    if (speedScale <= 0f || systemScale <= 0f) return 0f
    val clampedSpeed = speedScale.coerceIn(MOTION_SPEED_SCALE_MIN, MOTION_SPEED_SCALE_MAX)
    return clampedSpeed * systemScale
}

/**
 * 计算实际动画时长（毫秒）：`base * speedScale * systemScale`，四舍五入。
 *
 * 返回 0 表示动效关闭（`animationSpeedScale == 0` 或系统 `ANIMATOR_DURATION_SCALE == 0`）：
 * 调用方必须**跳过动画直接设终值**（例如 `snapTo(target)` / 直接赋值），而不是把 0 传给 tween。
 * 只要缩放后仍 > 0ms，保证至少 1ms。
 */
fun motionDuration(base: Int, speedScale: Float = 1f, systemScale: Float = 1f): Int {
    if (base <= 0) return 0
    val scale = motionScaleOrZero(speedScale, systemScale)
    if (scale <= 0f) return 0
    return (base * scale).roundToInt().coerceAtLeast(1)
}

/** 动效是否开启：返回 false 时调用方直接跳变（等同 [motionDuration] 返回 0）。 */
fun isMotionEnabled(speedScale: Float, systemScale: Float = 1f): Boolean =
    motionScaleOrZero(speedScale, systemScale) > 0f

/* ---------------------------------------------------------------------------------------------
 * Wave 6A：根路由过渡的遮罩分级、严格 Z 轴层级与稳态 contentKey（纯规则，可直接 JVM 单测）
 * ------------------------------------------------------------------------------------------- */

/** 浅色模式的路由遮罩峰值：只做极轻的柔和暗化，绝不产生「截屏快门」黑闪。 */
const val ROUTE_SCRIM_ALPHA_LIGHT = 0.10f

/** 深色 / AMOLED 模式的路由遮罩峰值：底色本就深，略重一点维持层次。 */
const val ROUTE_SCRIM_ALPHA_DARK = 0.26f

/**
 * 按当前主题明暗取路由遮罩峰值：深色（含 AMOLED）`0.26f`，浅色 `0.10f`。
 *
 * 阶段 2 接线：在 `RippoNavGraph.kt` 取 `LocalRippoThemeTokens.current.isDark` 调本函数，
 * 替换固定的 `ROUTE_SCRIM_ALPHA = 0.45f`（含预测性返回底层遮罩与 routeScrim 两处）。
 */
fun routeScrimAlpha(isDark: Boolean): Float =
    if (isDark) ROUTE_SCRIM_ALPHA_DARK else ROUTE_SCRIM_ALPHA_LIGHT

/**
 * 根路由过渡的严格 Z 轴层级：返回本轮 `ContentTransform.targetContentZIndex` 应取的值。
 *
 * Compose 1.13 的 AnimatedContent 给每个内容挂的是它「入场时记住」的
 * `specOnEnter.targetContentZIndex`（`ZIndexModifierElement(specOnEnter.targetContentZIndex, stateForContent)`，
 * remember 只在 pendingTargetState 变化时重算）：退场页沿用自己入场时拿到的 z，本轮只有
 * 新的 target 用本轮 transitionSpec 的 targetContentZIndex。因此两个分支都取
 * `targetDepth`（本轮入场 target 的 depth）：
 * - Push：targetState.depth > initialState.depth → 新页压在旧页之上；
 * - Pop：targetState.depth（底层返回页）< initialState.depth（退场顶页入场时留下的 z）
 *   → 即将退出的顶页仍高于底层返回页。
 *
 * 不要对 Pop 取 initialState.depth：那会让返回页与退场页 z 相等，target 后放置反而盖住退场页。
 */
fun rippoRouteContentZIndex(push: Boolean, initialDepth: Int, targetDepth: Int): Float =
    targetDepth.toFloat()

/**
 * 根路由过渡的稳态 `contentKey`：depth + route simpleName + generation。
 *
 * 只含这三个稳定字段、不含任何 preferences —— 仅偏好变动（主题 / 字号等）导致的同层
 * 重组不改变 key，AnimatedContent 不会重建页面内容、也不会触发多余过渡。
 */
fun rippoNavContentKey(depth: Int, routeSimpleName: String, generation: Int): String =
    "$depth:$routeSimpleName:$generation"

/**
 * 该次路由过渡是否应当播放 Enter/Exit 动画。
 *
 * `motionEnabled == false`（动效关闭，motionDuration 为 0）、`isPredictiveCommit == true`
 * （预测性返回已从手势进度续播到 1f 后 pop）或 `skipExitMotion == true`
 * （看图器拖拽关闭已完成自身退场动画）都返回 false，
 * 调用方应直接返回 `EnterTransition.None togetherWith ExitTransition.None`，避免二次动画或闪回。
 */
fun rippoRouteTransitionAnimated(
    motionEnabled: Boolean,
    isPredictiveCommit: Boolean,
    skipExitMotion: Boolean = false,
): Boolean = motionEnabled && !isPredictiveCommit && !skipExitMotion

/**
 * 预测性返回位移只作用于手势发起时的那个顶页（按稳定 entryId 绑定），
 * 防止 pop 后 `routeStack.size` 立刻减 1 导致位移误切到返回页、退场页闪回 x=0。
 */
fun shouldApplyPredictiveBackTransform(frameEntryId: Int, activeEntryId: Int): Boolean =
    activeEntryId >= 0 && frameEntryId == activeEntryId

/**
 * 预测性返回协程 `finally` 块是否允许立刻 `snapTo(0f)`：
 * - 未提交（取消 / 拦截边缘）→ 允许立即复位；
 * - 已提交 → 必须保持 `progress = 1f` 与 `activeEntryId` 直到退场页 `onDispose`，
 *   避免在退场页离开组合前闪回一帧。
 */
fun shouldResetPredictiveBackInFinally(committed: Boolean): Boolean = !committed
