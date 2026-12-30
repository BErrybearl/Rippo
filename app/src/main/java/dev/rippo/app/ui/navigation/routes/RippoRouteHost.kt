package dev.rippo.app.ui.navigation

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable

/**
 * R3-5：路由内容分发（原 RippoNavGraph.kt 内 RippoRouteBody 的 when(route) 分支）。
 * 各路由实现见 routes 目录下的路由文件；ViewModel 由对应 RippoRouteScope.routeViewModelOwner(entryId) 持有。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RippoRouteBody(
    route: RippoRoute,
    routeEntryId: Int,
    env: RippoRouteScope,
    isUnderlayPreview: Boolean = false,
) {
    when (route) {
        RippoRoute.MainTabs -> MainTabsRouteBody(env, isUnderlayPreview)
        RippoRoute.Login -> LoginRouteBody(env)
        is RippoRoute.PostDetail -> PostDetailRouteBody(route, routeEntryId, env)
        is RippoRoute.EditHistory -> EditHistoryRouteBody(route, env)
        is RippoRoute.Compose -> ComposeRouteBody(route, routeEntryId, env)
        is RippoRoute.ImageViewer -> Unit
        is RippoRoute.VideoPlayer -> VideoPlayerRouteBody(route, env)
        is RippoRoute.DiscoverSearch -> DiscoverSearchRouteBody(route, env)
        is RippoRoute.Discover -> DiscoverRouteBody(route, env)
        RippoRoute.BrowseHistory -> BrowseHistoryRouteBody(env)
        RippoRoute.ReadLater -> ReadLaterRouteBody(env)
        RippoRoute.VisitorRecord -> VisitorRecordRouteBody(env)
        RippoRoute.DrawerMenuCustomize -> DrawerMenuCustomizeRouteBody(env)
        is RippoRoute.ChatThread -> ChatThreadRouteBody(route, env)
        RippoRoute.Favorites -> FavoritesRouteBody(env)
        RippoRoute.Drafts -> DraftsRouteBody(env)
        is RippoRoute.UserProfile -> UserProfileRouteBody(route, routeEntryId, env)
        is RippoRoute.FollowList -> FollowListRouteBody(route, routeEntryId, env)
        is RippoRoute.SuperTopicFeed -> SuperTopicFeedRouteBody(route, routeEntryId, env)
        is RippoRoute.InAppBrowser -> InAppBrowserRouteBody(route, env)
        RippoRoute.Changelog -> ChangelogRouteBody(env)
        RippoRoute.SettingsHome -> SettingsHomeRouteBody(env)
        is RippoRoute.SettingsSection -> SettingsSectionRouteBody(route, env)
        RippoRoute.ThemeStyle -> ThemeStyleRouteBody(env)
        RippoRoute.BasicSettings -> BasicSettingsRouteBody(env)
        RippoRoute.ReadingHabits -> ReadingHabitsRouteBody(env)
        is RippoRoute.MessageCategory -> MessageCategoryRouteBody(route, env)
    }
}
