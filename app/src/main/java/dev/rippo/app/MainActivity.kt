package dev.rippo.app

import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rippo.app.core.display.DisplayRefreshMode
import dev.rippo.app.core.display.selectHighRefreshModeId
import dev.rippo.app.core.theme.RippoAccentPalette
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.rippoAccentPaletteByName
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.navigation.RippoMainShell
import dev.rippo.app.ui.navigation.toDomainBottomTab
import dev.rippo.app.ui.navigation.toDomainDensityMode
import dev.rippo.app.ui.navigation.toDomainThemeMode
import dev.rippo.app.ui.navigation.toUiBottomTab
import dev.rippo.app.ui.navigation.toUiDensityMode
import dev.rippo.app.ui.navigation.toUiThemeMode
import dev.rippo.app.ui.settings.rippoNightWindowContains
import java.util.Calendar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 前台恢复周期续期检查的最小间隔：只做一次时钟比较，不挂定时器或后台循环。 */
private const val FOREGROUND_RENEWAL_CHECK_INTERVAL_MS: Long = 15 * 60 * 1000L

/**
 * Pure, unit-testable theme resolver combining auto-night time windows,
 * system-following night mode, and explicit manual theme choice.
 */
fun resolveEffectiveThemeMode(
    prefs: RippoPreferences,
    isSystemDark: Boolean,
    nowMinuteOfDay: Int,
): ThemeMode {
    val state = prefs.state
    if (state.autoNightEnabled &&
        rippoNightWindowContains(nowMinuteOfDay, state.nightStartMinute, state.nightEndMinute)
    ) {
        return resolveNightThemeMode(prefs)
    }
    if (state.nightModeFollowSystem) {
        return if (isSystemDark) resolveNightThemeMode(prefs) else ThemeMode.LIGHT
    }
    return when (state.themeMode) {
        ThemeMode.LIGHT -> ThemeMode.LIGHT
        ThemeMode.DARK -> resolveNightThemeMode(prefs)
        ThemeMode.AMOLED_BLACK -> ThemeMode.AMOLED_BLACK
        ThemeMode.SYSTEM -> if (isSystemDark) resolveNightThemeMode(prefs) else ThemeMode.LIGHT
    }
}

private fun resolveNightThemeMode(prefs: RippoPreferences): ThemeMode {
    val state = prefs.state
    val isAmoled = isAmoledNightValue(state.nightBackground) ||
        isAmoledNightValue(state.defaultNightTheme)
    return if (isAmoled) ThemeMode.AMOLED_BLACK else ThemeMode.DARK
}

private fun isAmoledNightValue(raw: String): Boolean {
    val normalized = raw.trim().uppercase()
    return normalized == "AMOLED" || normalized == "AMOLED_BLACK" || normalized == "PURE_BLACK"
}

private fun currentMinuteOfDay(): Int {
    val calendar = Calendar.getInstance()
    return calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
}

/**
 * W5E-3「首页按返回键直接退出」：由 lead 在 setContent 里按偏好布尔值调用。
 * 启用时在首页根栈按返回键直接 `finish()`（关闭后台驻留提示）；默认 false 保持现状。
 */
@androidx.compose.runtime.Composable
fun HomeBackExitDirectlyEffect(enabled: Boolean) {
    if (!enabled) return
    val activity = LocalContext.current as? ComponentActivity ?: return
    BackHandler { activity.finish() }
}

class MainActivity : ComponentActivity() {

    /** 上次前台触发 24h 周期续期检查的时间戳（冷启心跳或 ON_RESUME）。 */
    private var lastForegroundRenewalCheckAtMs: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            applyHighRefreshRateIfSupported()
        }
        enableEdgeToEdge()
        val container = (application as RippoApp).container

        setContent {
            val preferences by container.preferencesRepository.preferencesFlow
                .collectAsStateWithLifecycle(initialValue = RippoPreferences())
            val scope = rememberCoroutineScope()
            val isSystemDark = isSystemInDarkTheme()
            var nowMinuteOfDay by remember { mutableIntStateOf(currentMinuteOfDay()) }

            // Refresh minute-of-day every 60s when auto-night scheduling is enabled.
            LaunchedEffect(preferences.state.autoNightEnabled) {
                nowMinuteOfDay = currentMinuteOfDay()
                while (preferences.state.autoNightEnabled) {
                    delay(60_000L)
                    nowMinuteOfDay = currentMinuteOfDay()
                }
            }

            // 冷启会话心跳：仅本地有登录态时经 /api/config 校验并刷新 st（8 分钟 TTL）。
            // 与前台恢复统一走 force=false（NB-A）：新鲜窗口/账号未切换时跳过重复请求；
            // 心跳失败只归因不清会话、绝不阻断启动；CancellationException 照常由协程取消传播。
            LaunchedEffect(container) {
                // 冷启心跳内部已按 24h 周期判定（refreshSessionHeartbeat → maybeRenewIfDue），
                // 记录检查时间戳，避免紧接着的首个 ON_RESUME 重复触发周期检查。
                lastForegroundRenewalCheckAtMs = System.currentTimeMillis()
                try {
                    container.refreshSessionHeartbeat(force = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 忽略：心跳为尽力而为的会话保活，不影响首屏渲染。
                }
            }

            // 冷启动一次性清理过期浏览历史：按 historyRetentionDays 执行（不只依赖设置变更时清理）。
            LaunchedEffect(container) {
                runCatching {
                    val days = container.preferencesRepository.preferencesFlow.first().state.historyRetentionDays
                    if (days > 0) container.browseHistoryStore.pruneExpired(days)
                }
            }

            // 前台恢复心跳（#194 B3）：ON_RESUME 时非阻塞 check(force=false)，
            // 新鲜窗口/账号未切换时直接跳过请求；失败同样只归因不清会话。
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner, container) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        nowMinuteOfDay = currentMinuteOfDay()
                        val nowMs = System.currentTimeMillis()
                        val renewalCheckDue = lastForegroundRenewalCheckAtMs == 0L ||
                            nowMs - lastForegroundRenewalCheckAtMs >= FOREGROUND_RENEWAL_CHECK_INTERVAL_MS
                        if (renewalCheckDue) {
                            lastForegroundRenewalCheckAtMs = nowMs
                            // 只有到检查间隔才非阻塞触发一次 24h 周期续期检查（无后台循环）。
                            container.maybeRenewSessionIfDueOnForeground()
                        }
                        scope.launch {
                            try {
                                container.refreshSessionHeartbeat(force = false)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                // 忽略：恢复心跳为尽力而为，不影响前台交互。
                            }
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val uiThemeMode = resolveEffectiveThemeMode(
                prefs = preferences,
                isSystemDark = isSystemDark,
                nowMinuteOfDay = nowMinuteOfDay,
            ).toUiThemeMode()
            val uiDensityMode = preferences.state.densityMode.toUiDensityMode()
            val uiVisibleTabs = preferences.state.visibleTabs.map { it.toUiBottomTab() }

            // W5E-3「首页按返回键直接退出」：按偏好启用。
            HomeBackExitDirectlyEffect(enabled = preferences.state.homeBackExitDirectly)

            RippoTheme(
                themeMode = uiThemeMode,
                densityMode = uiDensityMode,
                fontScale = preferences.state.fontScale,
                lineHeightMultiplier = preferences.state.lineHeightMultiplier,
                accentPalette = rippoAccentPaletteByName(preferences.state.themeAccentPalette),
                normalTitleBarFollowsTheme = false,
            ) {
                val themeTokens = LocalRippoThemeTokens.current
                val immersiveStatusBar = preferences.state.immersiveStatusBar
                val navBarFollowThemeColor = preferences.state.navBarFollowThemeColor
                LaunchedEffect(
                    themeTokens.isDark,
                    themeTokens.chrome,
                    immersiveStatusBar,
                    navBarFollowThemeColor,
                ) {
                    runCatching {
                        WindowCompat.setDecorFitsSystemWindows(window, !immersiveStatusBar)
                        val controller = WindowInsetsControllerCompat(window, window.decorView)
                        val lightBars = !themeTokens.isDark
                        controller.isAppearanceLightStatusBars = lightBars
                        controller.isAppearanceLightNavigationBars = lightBars
                        @Suppress("DEPRECATION")
                        window.statusBarColor = if (immersiveStatusBar) {
                            android.graphics.Color.TRANSPARENT
                        } else {
                            themeTokens.chrome.toArgb()
                        }
                        @Suppress("DEPRECATION")
                        window.navigationBarColor = if (navBarFollowThemeColor) {
                            themeTokens.chrome.toArgb()
                        } else {
                            android.graphics.Color.TRANSPARENT
                        }
                    }
                }
                RippoMainShell(
                    container = container,
                    preferences = preferences,
                    themeMode = uiThemeMode,
                    densityMode = uiDensityMode,
                    visibleTabs = uiVisibleTabs,
                    onThemeChange = { mode ->
                        scope.launch {
                            val domainMode = mode.toDomainThemeMode()
                            container.preferencesRepository.setThemeMode(domainMode)
                            container.preferencesRepository.setNightModeFollowSystem(
                                domainMode == ThemeMode.SYSTEM
                            )
                        }
                    },
                    onDensityChange = { mode ->
                        scope.launch {
                            container.preferencesRepository.setDensityMode(mode.toDomainDensityMode())
                        }
                    },
                    onVisibleTabsChange = { tabs ->
                        scope.launch {
                            container.preferencesRepository.setVisibleTabs(tabs.map { it.toDomainBottomTab() })
                        }
                    },
                )
            }
        }
    }

    /**
     * 6D-120 Android 11+ 智能高刷：设备存在与当前分辨率一致的高刷显示模式时，
     * 把窗口首选显示模式切到其中最高刷新率（如 60Hz → 120Hz）；普通 60Hz 屏、
     * 低刷屏或没有同分辨率高刷模式时完全不改窗口属性，无副作用。
     *
     * 只在 `onCreate`、`setContent` 之前执行一次；`preferredDisplayModeId`
     * 不需要任何权限，也不强行改变分辨率/宽高比。任何异常静默回退系统默认。
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun applyHighRefreshRateIfSupported() {
        try {
            val currentDisplay = display ?: return
            val activeMode = currentDisplay.mode ?: return
            val modes = currentDisplay.supportedModes.orEmpty().map { mode ->
                DisplayRefreshMode(
                    modeId = mode.modeId,
                    width = mode.physicalWidth,
                    height = mode.physicalHeight,
                    refreshRate = mode.refreshRate,
                )
            }
            val targetModeId = selectHighRefreshModeId(modes, activeMode.modeId) ?: return
            val attrs = window.attributes
            attrs.preferredDisplayModeId = targetModeId
            window.attributes = attrs
        } catch (_: Exception) {
            // 读取显示模式失败时保持系统默认窗口属性，不影响启动与主题。
        }
    }
}
