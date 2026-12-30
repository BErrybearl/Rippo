package dev.rippo.app.ui.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.EnterExitState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.rippo.app.core.theme.EaseSlide
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.rippoNavContentKey
import dev.rippo.app.core.theme.rippoRouteContentZIndex
import dev.rippo.app.core.theme.rippoRouteTransitionAnimated
import dev.rippo.app.core.theme.routeScrimAlpha
import dev.rippo.app.core.theme.shouldApplyPredictiveBackTransform
import dev.rippo.app.data.local.SessionStatus
import dev.rippo.app.data.repo.BackupImportResult
import dev.rippo.app.ui.media.ImageViewerScreen
import dev.rippo.app.ui.viewmodel.BackupUiStatus
import dev.rippo.app.ui.viewmodel.FilterViewModel
import kotlinx.coroutines.launch

/**
 * R3-5：导航壳渲染层（常驻 MainTabs 底层、预测性返回/拖拽预览、AnimatedContent 过渡、
 * ImageViewer 透明覆盖宿主、会话解密失败提示条、过滤备份/诊断弹窗）。从原 RippoMainShell
 * 尾部原样拆出；isUnderlay / routeScrim 改由 RippoRoute.kt 的纯函数派生。
 */
@Composable
internal fun RippoShellRender(
    nav: RippoNavigatorState,
    env: RippoRouteScope,
) {
    with(nav) {
        with(env) {
            // 路由帧/覆盖层基础快照（原 RippoMainShell 中段计算，拆出后在此派生）。
            val activeImageViewerRoute = routeStack.lastOrNull() as? RippoRoute.ImageViewer
            val activeImageViewerEntryId =
                if (activeImageViewerRoute != null) routeEntryIds.lastOrNull() ?: -1 else -1
            val baseStackEndIndex =
                if (activeImageViewerRoute != null) routeStack.lastIndex else routeStack.size
            val baseCurrentRoute = routeStack.getOrNull(baseStackEndIndex - 1) ?: RippoRoute.MainTabs
            val baseEntryId = routeEntryIds.getOrNull(baseStackEndIndex - 1) ?: 0
            val baseDepth = baseStackEndIndex.coerceAtLeast(1)
    val navFrame = RippoNavFrame(
        route = baseCurrentRoute,
        depth = baseDepth,
        generation = baseEntryId,
        transitionToken = if (activeImageViewerRoute != null) navGeneration - 1 else navGeneration,
        rootOverlayIsStandard = baseStackEndIndex >= 2 &&
            routeStack.getOrNull(1)?.motionKind() == RippoRouteMotionKind.Standard,
    )
    // Wave 6A：路由遮罩按主题明暗分级（浅色 0.10 / 深色 0.26），避免浅色切页黑闪。
    val routeScrimPeak = routeScrimAlpha(LocalRippoThemeTokens.current.isDark)
    // V6.6 #4：将 MainTabs 作为常驻底层保留在组合树内（不再随 push/pop 卸载重建），
    // 确保从「关注/粉丝/个人主页/收藏/设置/详情」回退时第 0 帧即呈现原 Tab、子页签、滚动位置与已关闭的抽屉，
    // 彻底消除重挂闪烁、误跳首页以及预测性返回松手后的状态跳变。
    val navTransition = updateTransition(
        targetState = navFrame,
        label = "RippoNavRouteTransition",
    )
    val isNavTransitionRunning = navTransition.currentState != navTransition.targetState
    val isPredictiveBackToMainTabs = predictiveBackUnderlay?.route == RippoRoute.MainTabs
    val isDragDismissToMainTabs = dragDismissUnderlay?.route == RippoRoute.MainTabs
    val mainTabsActiveInForeground =
        baseStackEndIndex == 1 ||
            (isNavTransitionRunning &&
                (navTransition.currentState.route == RippoRoute.MainTabs ||
                    navTransition.targetState.route == RippoRoute.MainTabs)) ||
            isPredictiveBackToMainTabs ||
            isDragDismissToMainTabs
    val mainTabsOverlayFactor = navTransition.animateFloat(
        transitionSpec = {
            val isStandardEdge =
                (initialState.depth == 1 && targetState.depth == 2 &&
                    targetState.route.motionKind() == RippoRouteMotionKind.Standard) ||
                    (initialState.depth == 2 && targetState.depth == 1 &&
                        initialState.route.motionKind() == RippoRouteMotionKind.Standard)
            val animated = isStandardEdge && rippoRouteTransitionAnimated(
                motionEnabled = routeMotionEnabled,
                isPredictiveCommit =
                    targetState.transitionToken == predictiveCommittedGeneration,
                skipExitMotion =
                    targetState.transitionToken == skipExitMotionGeneration,
            )
            if (animated) {
                tween(durationMillis = slideDurationMs.coerceAtLeast(1), easing = EaseSlide)
            } else {
                snap()
            }
        },
        label = "RippoMainTabsOverlayFactor",
    ) { frame ->
        if (frame.depth >= 2 && frame.rootOverlayIsStandard) 1f else 0f
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(LocalRippoThemeTokens.current.canvas)
    ) {
        // V6.6 #4：常驻 MainTabs 底层。仅在根路由显示、根部过渡、预测性返回或拖拽关闭看图器时可见；
        // 被二级页完全覆盖且静止时设 alpha=0f 并清空语义，零过度绘制、零无障碍/测试节点泄漏。
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (baseStackEndIndex > 1 || activeImageViewerRoute != null) {
                        Modifier.clearAndSetSemantics {}
                    } else {
                        Modifier
                    }
                )
                .graphicsLayer {
                    alpha = if (mainTabsActiveInForeground) 1f else 0f
                    val underProgress = when {
                        isPredictiveBackToMainTabs -> 1f - predictiveBackProgress.value
                        isDragDismissToMainTabs -> 0f
                        else -> mainTabsOverlayFactor.value
                    }
                    translationX = ROUTE_PARALLAX_FRACTION * size.width * underProgress
                }
        ) {
            saveableStateHolder.SaveableStateProvider(0) {
                RippoRouteBody(RippoRoute.MainTabs, 0, env)
            }
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        alpha = when {
                            isPredictiveBackToMainTabs ->
                                routeScrimPeak * (1f - predictiveBackProgress.value)
                            isDragDismissToMainTabs -> 0f
                            else -> routeScrimPeak * mainTabsOverlayFactor.value
                        }
                    }
                    .background(Color.Black)
            )
        }

        // 拖拽看图器关闭期间的底层页预览：底层为 MainTabs 时直接透出常驻层，不重复挂载；
        // 其余二级页不挂 SaveableStateProvider，复用已提升状态让退场始终透出真实内容。
        if (predictiveBackUnderlay == null) {
            dragDismissUnderlay?.takeIf { it.route != RippoRoute.MainTabs }?.let { underlay ->
                Box(Modifier.fillMaxSize()) {
                    RippoRouteBody(underlay.route, underlay.generation, env, isUnderlayPreview = true)
                }
            }
        }

        // 预测性返回手势期间的底层页预览：底层为 MainTabs 时直接驱动常驻层，不重复挂载；
        // 其余二级页仅在手势进行时组合，随 progress 从 -25% 视差回位。
        predictiveBackUnderlay?.takeIf { it.route != RippoRoute.MainTabs }?.let { underlay ->
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = ROUTE_PARALLAX_FRACTION *
                            size.width * (1f - predictiveBackProgress.value)
                    }
            ) {
                // W6E：底层预览不注册 SaveableStateProvider，避免与目标页抢同一 entryId；
                // 首页/分组的列表状态由路由层提升，预览仍显示离开前位置。
                RippoRouteBody(underlay.route, underlay.generation, env, isUnderlayPreview = true)
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { alpha = routeScrimPeak * (1f - predictiveBackProgress.value) }
                        .background(Color.Black)
                )
            }
        }

        navTransition.AnimatedContent(
            contentKey = {
                rippoNavContentKey(it.depth, it.route::class.simpleName.orEmpty(), it.generation)
            },
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val push = targetState.depth > initialState.depth
                val topKind = if (push) {
                    targetState.route.motionKind()
                } else {
                    initialState.route.motionKind()
                }
                rippoNavContentTransform(
                    push = push,
                    topKind = topKind,
                    motionEnabled = routeMotionEnabled,
                    isPredictiveCommit =
                        targetState.transitionToken == predictiveCommittedGeneration,
                    skipExitMotion =
                        targetState.transitionToken == skipExitMotionGeneration,
                    slideDurationMs = slideDurationMs,
                    sheetEnterDurationMs = sheetEnterDurationMs,
                    sheetExitDurationMs = sheetExitDurationMs,
                    mediaDurationMs = mediaDurationMs,
                ).apply {
                    targetContentZIndex = rippoRouteContentZIndex(
                        push = push,
                        initialDepth = initialState.depth,
                        targetDepth = targetState.depth,
                    )
                }
            },
        ) { frame ->
            if (frame.route == RippoRoute.MainTabs) {
                // MainTabs 已由常驻底层承载，此处仅保留透明占位槽以维持 AnimatedContent 的 depth/key 过渡契约。
                Box(Modifier.fillMaxSize())
            } else {
                // 底层 = Push 时被留在身后的旧页 / Pop 时将要回到的前一页：只给它加遮罩。
                val frameSegment = transition.segment
                val navSegment = navTransition.segment
                val framePhase = rippoFramePhase(
                    current = transition.currentState,
                    segmentInitial = frameSegment.initialState,
                    segmentTarget = frameSegment.targetState,
                )
                val isUnderlay = resolveIsUnderlay(
                    frameGeneration = frame.generation,
                    frameDepth = frame.depth,
                    framePhase = framePhase,
                    initialFrame = navSegment.initialState,
                    targetFrame = navSegment.targetState,
                )
                val routeScrim = transition.animateFloat(
                    transitionSpec = {
                        tween(durationMillis = slideDurationMs.coerceAtLeast(1), easing = EaseSlide)
                    },
                    label = "RippoNavRouteScrim",
                ) { state ->
                    // R3-5：遮罩目标值纯派生自本次过渡 segment（initial/target 帧）与本帧 EnterExitState，
                    // 不读任何会在重组前改写的时序标志，连按两次返回时不会错配底层/顶页。
                    resolveRouteScrim(
                        frameGeneration = frame.generation,
                        frameDepth = frame.depth,
                        frameMotionKind = frame.route.motionKind(),
                        framePhase = rippoFramePhase(
                            current = state,
                            segmentInitial = frameSegment.initialState,
                            segmentTarget = frameSegment.targetState,
                        ),
                        initialFrame = navSegment.initialState,
                        targetFrame = navSegment.targetState,
                        predictiveCommittedGeneration = predictiveCommittedGeneration,
                        skipExitMotionGeneration = skipExitMotionGeneration,
                        scrimPeak = routeScrimPeak,
                    )
                }
                DisposableEffect(frame.generation) {
                    onRouteFrameEntered(frame.generation)
                    onDispose {
                        onRouteFrameDisposed(frame.generation)
                        if (frame.generation == predictiveBackTopEntryId) {
                            predictiveBackTopEntryId = -1
                            scope.launch {
                                if (predictiveBackTopEntryId == -1) {
                                    predictiveBackProgress.snapTo(0f)
                                }
                            }
                        }
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .then(
                            if (activeImageViewerRoute != null) {
                                Modifier.clearAndSetSemantics {}
                            } else {
                                Modifier
                            }
                        )
                        .graphicsLayer {
                            // 预测性返回：位移仅锁定到发起手势的那一帧，避免 pop 后返回页或退场页闪回。
                            if (shouldApplyPredictiveBackTransform(frame.generation, predictiveBackTopEntryId)) {
                                translationX = predictiveBackProgress.value * size.width
                            }
                        }
                ) {
                    saveableStateHolder.SaveableStateProvider(frame.generation) {
                        RippoRouteBody(frame.route, frame.generation, env)
                    }
                    Box(
                        Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = routeScrim.value }
                            .background(Color.Black)
                    )
                }
            }
        }

        // V6.6 #6：ImageViewer 透明覆盖宿主，直接叠加在常驻 MainTabs / 二级页之上；
        // 关闭时立即 pop（skipExitMotion = true），由查看器自身按 RippoMotion 时长播放缩放回源图动效，零黑闪。
        activeImageViewerRoute?.let { viewerRoute ->
            key(activeImageViewerEntryId) {
                ImageViewerScreen(
                    mediaList = viewerRoute.mediaList,
                    initialIndex = viewerRoute.initialIndex,
                    source = viewerRoute.source,
                    autoPlayLivePhoto = preferences.state.autoPlayLivePhoto && allowAutoPlayMedia,
                    clickToReturnEnabled = preferences.state.clickImageToReturn,
                    dragToReturnEnabled = preferences.state.dragImageToReturn,
                    downloadManager = container?.mediaDownloadManager,
                    preferUnwatermarked = preferences.state.unwatermarkedOriginalSave,
                    highQualityDecode = preferences.state.improveLargeImageQuality,
                    hideTopBarByDefault = preferences.state.hideMediaTopBarByDefault,
                    hapticFeedbackEnabled = preferences.state.hapticFeedbackEnabled,
                    motionEnabled = routeMotionEnabled,
                    motionSpeedScale = routeMotionSpeedScale,
                    useOverlayHost = true,
                    onDismiss = { popRoute(skipExitMotion = true) },
                    onDragDismissed = { popRoute(skipExitMotion = true) },
                )
            }
        }

        // R1-6：凭据解密失败不是「退出登录」，不得静默当游客；给出可操作的重登提示条。
        // 已在登录页时收起，避免遮挡登录表单；重新登录写入新记录后会话状态变化，提示条自动消失。
        if (sessionStatus == SessionStatus.DECRYPT_FAILED && baseCurrentRoute != RippoRoute.Login) {
            SessionDecryptFailedBanner(
                onRelogin = { pushRoute(RippoRoute.Login) },
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }

    if (showBackupDialog) {
        val statusText = when (val status = filterState.backupStatus) {
            is BackupUiStatus.Exported -> "已导出（${status.exportedAt}）"
            is BackupUiStatus.ImportApplied -> "导入成功（${status.mode.name}）"
            is BackupUiStatus.Failed -> "失败：${status.reason}"
            BackupUiStatus.Idle -> null
        }
        FilterBackupDialog(
            initialExportJson = backupDialogInitialJson,
            statusMessage = statusText,
            onDismiss = { showBackupDialog = false },
            onImport = { rawJson, mode ->
                val result = filterViewModel.importJson(rawJson, mode)
                if (result is BackupImportResult.Success) {
                    showBackupDialog = false
                }
            },
        )
    }

    diagnosticSummary?.let { summary ->
        DiagnosticLogDialog(
            summaryText = summary,
            onDismiss = { diagnosticSummary = null },
        )
    }
        }
    }
}
