package dev.rippo.app.ui.navigation

import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import dev.rippo.app.core.di.RippoContainer
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.EaseSlide
import dev.rippo.app.core.theme.SpringBackCancel
import dev.rippo.app.core.theme.shouldResetPredictiveBackInFinally
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.domain.model.RippoPost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * R3-5：路由级 ViewModelStoreOwner。
 *
 * 每个路由栈项（entryId）在 [RippoNavigatorState.ownerFor] 中对应一个 owner，路由内容通过
 * `viewModel(viewModelStoreOwner = owner, factory = …)` 创建 ViewModel。pop 该路由项或宿主销毁时
 * 调用 [clear]（幂等）→ `ViewModelStore.clear()`，真正触发各 ViewModel 的 `onCleared()` 并取消
 * `viewModelScope`（不再像旧实现那样把 ViewModel 放进手工 map 永久持有）。
 */
internal class RouteViewModelStoreOwner : ViewModelStoreOwner {
    private val store = ViewModelStore()

    /** 仅用于测试/诊断：owner 是否已执行过清理（幂等后仍为 true）。 */
    var isCleared: Boolean = false
        private set

    override val viewModelStore: ViewModelStore
        get() = store

    /** 幂等清理：重复调用不会再次触发 ViewModel.onCleared()。 */
    fun clear() {
        if (isCleared) return
        isCleared = true
        store.clear()
    }
}

/**
 * R3-5：路由栈与路由级 ViewModelStoreOwner 的唯一持有者。
 *
 * - routeStack / routeEntryIds 仍是唯一内存路由源；generation（栈项稳定 id）与 transitionToken 分离；
 * - 每个路由栈项按 entryId 缓存 [RouteViewModelStoreOwner]，pop 时取出并 clear；
 * - route UI 状态（详情页签/滚动/列表位置）仍按 entryId 缓存于对应 map，pop 时移除，但不再持有 ViewModel。
 *
 * 旧实现的 `lastNavWasPush` / `lastNavMotionKind` 时序标志已移除：过渡方向与底层/遮罩判定
 * 全部由 AnimatedContent 本次 `segment`（initial/target 帧快照）与内容项 EnterExitState 纯推导。
 */
internal class RippoNavigatorState(
    val saveableStateHolder: SaveableStateHolder = NoOpSaveableStateHolder,
) {
    val routeStack = mutableStateListOf<RippoRoute>(RippoRoute.MainTabs)

    // W6E：每个栈项一个稳定 entryId（MainTabs=0，新 push 递增），与过渡 token 分离。
    // 返回栈内已有页面时 contentKey 不变，AnimatedContent 才能复用保存态；新页面仍用新 key。
    val routeEntryIds = mutableStateListOf(0)
    var nextRouteEntryId by mutableIntStateOf(1)

    // W5B-2：navGeneration 每次 push/pop 递增作为过渡 token。
    var navGeneration by mutableIntStateOf(0)
    var predictiveCommittedGeneration by mutableIntStateOf(-1)
    var skipExitMotionGeneration by mutableIntStateOf(-1)

    /** 已加载过的微博缓存（供通知/历史/转发入口打开详情时复用）。 */
    val postCache = mutableMapOf<String, RippoPost>()

    /** 按路由 entryId 保存的 UI 状态（不含 ViewModel；ViewModel 由 routeOwners 持有并在 pop 时清理）。 */
    val detailRouteStates = mutableMapOf<Int, PostDetailRouteState>()
    val userProfileRouteStates = mutableMapOf<Int, UserProfileRouteState>()
    val followListRouteStates = mutableMapOf<Int, FollowListRouteState>()
    val superTopicRouteStates = mutableMapOf<Int, SuperTopicRouteState>()

    private val routeOwners = mutableMapOf<Int, RouteViewModelStoreOwner>()
    /** R3-5：已弹出但退出帧仍在组合中的 entryId；owner/UI 状态/保存态保留到退出帧离开组合。 */
    private val retiringEntryIds = mutableSetOf<Int>()
    /** 当前在 AnimatedContent 中实际组合的路由帧 entryId，用于判断 pop 后是否还有退出帧待清理。 */
    private val activeFrameEntryIds = mutableSetOf<Int>()

    // 预测性返回/拖拽看图器关闭的临时状态（只影响覆盖层与预览，不修改 routeStack 直到提交）。
    val predictiveBackProgress = Animatable(0f)
    var predictiveBackUnderlay by mutableStateOf<RippoNavFrame?>(null)
    var dragDismissUnderlay by mutableStateOf<RippoNavFrame?>(null)
    var predictiveBackTopEntryId by mutableIntStateOf(-1)

    fun pushRoute(route: RippoRoute) {
        val entryId = nextRouteEntryId
        nextRouteEntryId += 1
        routeStack.add(route)
        routeEntryIds.add(entryId)
        navGeneration += 1
    }

    fun popRoute(skipExitMotion: Boolean = false) {
        if (routeStack.size > 1) {
            val poppedEntryId = routeEntryIds.removeAt(routeEntryIds.lastIndex)
            val poppedRoute = routeStack.removeAt(routeStack.lastIndex)
            // R3-5：退出动画帧仍组合期间不得移除/清理 owner（否则退出帧重组会重建 owner/VM）；
            // 先标记为 retiring，由退出帧 DisposableEffect 的 onDispose 调 releaseRouteOwner 清理。
            retiringEntryIds += poppedEntryId
            if (poppedRoute is RippoRoute.ImageViewer || poppedEntryId !in activeFrameEntryIds) {
                // 看图器为透明覆盖层、不进入 AnimatedContent；未组合过帧的路由也没有退出帧可等。
                releaseRouteOwner(poppedEntryId)
            }
            val nextGeneration = navGeneration + 1
            if (skipExitMotion) {
                skipExitMotionGeneration = nextGeneration
            }
            navGeneration = nextGeneration
        }
    }

    /** AnimatedContent 路由帧进入组合（供退出帧生命周期跟踪）。 */
    fun onRouteFrameEntered(entryId: Int) {
        activeFrameEntryIds += entryId
    }

    /** AnimatedContent 路由帧离开组合：若该 entry 已弹出，则在此 remove+clear（恰好一次）。 */
    fun onRouteFrameDisposed(entryId: Int) {
        activeFrameEntryIds -= entryId
        releaseRouteOwner(entryId)
    }

    /**
     * R3-5：退出帧离开组合后释放路由 entry 的 owner 与 UI 状态/保存态。
     * 仅对已弹出（retiring）的 entry 生效，可重复调用；owner.clear() 幂等，onCleared 恰一次。
     */
    fun releaseRouteOwner(entryId: Int) {
        if (entryId !in retiringEntryIds) return
        retiringEntryIds.remove(entryId)
        detailRouteStates.remove(entryId)
        userProfileRouteStates.remove(entryId)
        followListRouteStates.remove(entryId)
        superTopicRouteStates.remove(entryId)
        routeOwners.remove(entryId)?.clear()
        saveableStateHolder.removeState(entryId)
    }

    // W6E：登录成功/切换账号会改变评论权限与可见评论；让栈内详情缓存失效，
    // 返回同一 detail entry 时自动重拉评论并清掉旧 NEED_LOGIN 等错误态。
    // 普通看图/二级页返回不调用，保持已加载结果与阅读位置不动。
    fun invalidatePostDetailCommentsForSessionChange() {
        detailRouteStates.forEach { (entryId, state) ->
            // R3-5：已弹出等待退场动画释放的详情项不再失效/重拉评论或写入浏览记录。
            if (entryId in retiringEntryIds) return@forEach
            state.loadedToken = -1
            state.commentsReloadToken.intValue = state.commentsReloadToken.intValue + 1
            state.commentsLoadFailure.value = null
        }
    }

    /** 取得（或创建）某路由 entry 的 ViewModelStoreOwner；pop 时统一 clear。 */
    internal var ownerForCallCount = 0
    internal var ownerCreatedCount = 0
    fun ownerFor(entryId: Int): RouteViewModelStoreOwner {
        ownerForCallCount += 1
        return routeOwners.getOrPut(entryId) {
            ownerCreatedCount += 1
            RouteViewModelStoreOwner()
        }
    }

    /** 宿主销毁（或测试模拟销毁）时清理所有仍存活路由的 ViewModelStore。 */
    fun clearAllRouteOwners() {
        routeOwners.values.forEach { it.clear() }
        routeOwners.clear()
        retiringEntryIds.clear()
        activeFrameEntryIds.clear()
    }

    internal fun ownerCount(): Int = routeOwners.size
}

/** 无 Compose 宿主（如路由状态机单测）时的默认保存态容器：仅透传内容、不缓存。 */
internal object NoOpSaveableStateHolder : SaveableStateHolder {
    @Composable
    override fun SaveableStateProvider(key: Any, content: @Composable () -> Unit) {
        content()
    }

    override fun removeState(key: Any) = Unit
}

@Composable
internal fun rememberRippoNavigator(): RippoNavigatorState {
    val saveableStateHolder = rememberSaveableStateHolder()
    val nav = remember(saveableStateHolder) { RippoNavigatorState(saveableStateHolder) }
    // 宿主销毁（Activity 真正结束/组合释放）时清理仍在栈内的路由 ViewModelStore。
    DisposableEffect(nav) {
        onDispose { nav.clearAllRouteOwners() }
    }
    return nav
}

/**
 * R3-5：导航壳（原 `RippoMainShell` 函数体的壳层部分）。`RippoMainShell` 仍保留在
 * `RippoNavGraph.kt` 作为同签名公开入口，委托到这里。
 */
@Composable
internal fun RippoNavigatorShell(
    repository: FeedRepository,
    themeMode: UiThemeMode,
    densityMode: UiDensityMode,
    visibleTabs: List<UiBottomTab>,
    onThemeChange: (UiThemeMode) -> Unit,
    onDensityChange: (UiDensityMode) -> Unit,
    onVisibleTabsChange: (List<UiBottomTab>) -> Unit,
    onCookieSubmitted: (String) -> Unit,
    container: RippoContainer?,
    preferences: RippoPreferences,
) {
    val nav = rememberRippoNavigator()
    val env = rememberRippoShellState(
        nav = nav,
        repository = repository,
        themeMode = themeMode,
        densityMode = densityMode,
        visibleTabs = visibleTabs,
        onThemeChange = onThemeChange,
        onDensityChange = onDensityChange,
        onVisibleTabsChange = onVisibleTabsChange,
        onCookieSubmitted = onCookieSubmitted,
        container = container,
        preferences = preferences,
    )
    RippoPredictiveBackEffect(nav, env)
    RippoShellRender(nav, env)
}

/**
 * W5B-2 预测性返回（Android 14+）：event.progress 只写进 graphicsLayer（不重组）——
 * 顶页右移 + 底层 -25% 视差回位 + 遮罩衰减；取消用 SpringBackCancel 回位，
 * 提交从当前进度续播到 1f 后 pop（该次 pop 的 AnimatedContent 过渡返回 None，免二次播放）。
 */
@Composable
internal fun RippoPredictiveBackEffect(
    nav: RippoNavigatorState,
    env: RippoRouteScope,
) {
    with(nav) {
        with(env) {
            val activeImageViewerRoute = routeStack.lastOrNull() as? RippoRoute.ImageViewer
            val baseStackEndIndex =
                if (activeImageViewerRoute != null) routeStack.lastIndex else routeStack.size
            val predictiveBackEnabled = preferences.state.predictiveBackEnabled
            val predictiveBackDirection = preferences.state.predictiveBackDirection.trim().uppercase()
            val predictiveBackActive = baseStackEndIndex > 1 &&
                activeImageViewerRoute == null &&
                predictiveBackEnabled &&
                predictiveBackDirection != "DISABLED" &&
                routeMotionEnabled
            PredictiveBackHandler(enabled = predictiveBackActive) { progressFlow ->
                val exitingEntryId = routeEntryIds.lastOrNull() ?: -1
                val underlayIndex = routeStack.lastIndex - 1
                var committed = false
                predictiveBackProgress.snapTo(0f)
                predictiveBackTopEntryId = exitingEntryId
                predictiveBackUnderlay = routeStack.getOrNull(underlayIndex)?.let { underlayRoute ->
                    RippoNavFrame(
                        route = underlayRoute,
                        depth = underlayIndex + 1,
                        generation = routeEntryIds.getOrElse(underlayIndex) { 0 },
                        transitionToken = navGeneration,
                    )
                }
                var edgeBlocked = false
                try {
                    progressFlow.collect { event ->
                        val isBlockedEdge = predictiveBackDirection == "RIGHT" &&
                            event.swipeEdge == BackEventCompat.EDGE_RIGHT
                        if (isBlockedEdge) {
                            edgeBlocked = true
                            predictiveBackProgress.snapTo(0f)
                            return@collect
                        }
                        edgeBlocked = false
                        predictiveBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
                    }
                    if (edgeBlocked) {
                        withContext(NonCancellable) { predictiveBackProgress.snapTo(0f) }
                        return@PredictiveBackHandler
                    }
                    // 手势提交：从当前进度平滑续播到退场终点后再 pop。
                    predictiveBackProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = slideDurationMs.coerceAtLeast(1),
                            easing = EaseSlide,
                        ),
                    )
                    // 预览层不用 provider，提交时与 popRoute 同步撤掉，避免与目标页抢列表状态/语义节点。
                    // 保持 predictiveBackTopEntryId 与 progress=1f 直到退场页 onDispose，绝不提前 snapTo(0f) 闪回。
                    committed = true
                    predictiveBackUnderlay = null
                    if (routeStack.size > 1) {
                        predictiveCommittedGeneration = navGeneration + 1
                        popRoute()
                    }
                } catch (cancelled: CancellationException) {
                    withContext(NonCancellable) {
                        predictiveBackProgress.animateTo(0f, SpringBackCancel)
                    }
                    throw cancelled
                } finally {
                    if (shouldResetPredictiveBackInFinally(committed)) {
                        predictiveBackUnderlay = null
                        if (predictiveBackTopEntryId == exitingEntryId) {
                            predictiveBackTopEntryId = -1
                        }
                        withContext(NonCancellable) { predictiveBackProgress.snapTo(0f) }
                    }
                }
            }

            BackHandler(
                enabled = baseStackEndIndex > 1 &&
                    activeImageViewerRoute == null &&
                    !predictiveBackActive
            ) {
                popRoute()
            }
        }
    }
}
