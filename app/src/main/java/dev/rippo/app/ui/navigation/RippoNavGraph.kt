package dev.rippo.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.rippo.app.core.di.RippoContainer
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.InMemorySampleFeedRepository
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.data.local.prefs.RippoPreferences

/**
 * R3-5：导航入口薄壳。公开签名保持不变（原调用方/测试无需改动）；实现拆分到：
 * - `RippoRoute.kt`：路由类型、导航帧、路由过渡/遮罩纯函数与只读映射；
 * - `RippoNavigator.kt`：导航栈、RouteViewModelStoreOwner、返回/预测性返回；
 * - `routes/` 下的路由文件：壳层状态与各路由内容（每文件 ≤800 行）。
 */
@Composable
fun RippoMainShell(
    repository: FeedRepository = remember { InMemorySampleFeedRepository() },
    themeMode: UiThemeMode = UiThemeMode.SYSTEM,
    densityMode: UiDensityMode = UiDensityMode.COMPACT,
    visibleTabs: List<UiBottomTab> = listOf(
        UiBottomTab.HOME,
        UiBottomTab.GROUPS,
        UiBottomTab.MESSAGE,
    ),
    onThemeChange: (UiThemeMode) -> Unit = {},
    onDensityChange: (UiDensityMode) -> Unit = {},
    onVisibleTabsChange: (List<UiBottomTab>) -> Unit = {},
    onCookieSubmitted: (String) -> Unit = {},
    container: RippoContainer? = null,
    preferences: RippoPreferences = RippoPreferences(),
) {
    RippoNavigatorShell(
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
}
