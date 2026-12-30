package dev.rippo.app.ui.navigation

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.local.SessionSnapshot
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.ui.media.ImageViewerSource
import dev.rippo.app.ui.message.ChatThreadRoute
import dev.rippo.app.ui.profile.BrowseHistoryScreen
import dev.rippo.app.ui.profile.DraftsRoute
import dev.rippo.app.ui.profile.FavoritesRoute
import dev.rippo.app.ui.profile.FollowListRoute
import dev.rippo.app.ui.profile.ReadLaterScreen
import dev.rippo.app.ui.profile.UserProfileRoute
import dev.rippo.app.ui.profile.VisitorRecordRoute
import dev.rippo.app.ui.settings.ChangelogScreen
import dev.rippo.app.ui.topic.SuperTopicFeedRoute
import dev.rippo.app.ui.viewmodel.FollowListViewModel
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import dev.rippo.app.ui.viewmodel.SuperTopicFeedViewModel
import dev.rippo.app.ui.viewmodel.UserProfileViewModel
import dev.rippo.app.ui.viewmodel.WeiboFollowListDataSource
import dev.rippo.app.ui.viewmodel.WeiboSuperTopicFeedDataSource
import dev.rippo.app.ui.viewmodel.WeiboUserProfileDataSource
import dev.rippo.app.ui.web.InAppBrowserScreen
import kotlinx.coroutines.launch

/**
 * R3-5：浏览历史 / 稍后再看 / 访客记录 / 抽屉菜单定制 / 私信会话 / 收藏 / 草稿 /
 * 用户主页 / 关注粉丝列表 / 超话 / 内置浏览器 / 更新日志路由内容（从 RippoNavGraph.kt 拆出）。
 * 用户主页、关注列表、超话 ViewModel 改由路由 entryId 的 RouteViewModelStoreOwner + viewModel() 持有
 * （不再传壳级 coroutineScope，viewModelScope 随 owner clear 取消）；列表滚动状态仍按 entryId 缓存。
 */
@Composable
internal fun BrowseHistoryRouteBody(env: RippoRouteScope) {
    with(env) {
            BrowseHistoryScreen(
                items = profileState.browseHistoryItems,
                onBack = { popRoute() },
                onOpenPost = { postId -> openPostById(postId) },
                onClearHistory = { profileViewModel.clearBrowseHistory() },
            )
    }
}

@Composable
internal fun ReadLaterRouteBody(env: RippoRouteScope) {
    with(env) {
            ReadLaterScreen(
                items = profileState.readLaterItems,
                onBack = { popRoute() },
                onOpenPost = { postId -> openPostById(postId) },
                onRemoveReadLater = { postId -> profileViewModel.removeReadLater(postId) },
            )
    }
}

@Composable
internal fun VisitorRecordRouteBody(env: RippoRouteScope) {
    with(env) {
            val myUid = sessionSnapshot.uid?.takeIf { it.isNotBlank() }
                ?: profileState.currentUser.id.takeIf { it.isNotBlank() }
                ?: ""
            val historyUid = myUid.ifBlank { "guest" }
            val historyEntries by remember(container, historyUid) {
                if (container != null) {
                    container.browseHistoryStore.observe(historyUid, limit = 200)
                } else {
                    kotlinx.coroutines.flow.emptyFlow()
                }
            }.collectAsStateWithLifecycle(initialValue = emptyList())
            var dismissedVisitorUids by rememberSaveable { mutableStateOf(emptyList<String>()) }
            var clearedVisitors by rememberSaveable { mutableStateOf(false) }
            val visitedProfiles = remember(historyEntries, dismissedVisitorUids, clearedVisitors) {
                aggregateVisitedProfilesFromHistory(
                    entries = historyEntries,
                    dismissedUids = dismissedVisitorUids.toSet(),
                    clearedAll = clearedVisitors,
                )
            }
            VisitorRecordRoute(
                myUid = myUid,
                actionApi = container?.weiboActionApi,
                visitedProfiles = visitedProfiles,
                onBack = { popRoute() },
                onOpenUser = { uid, name ->
                    if (uid.isNotBlank()) {
                        pushRoute(RippoRoute.UserProfile(uid = uid, screenName = name))
                    }
                },
                onRemoveVisited = { uid ->
                    dismissedVisitorUids = (dismissedVisitorUids + uid).distinct()
                },
                onClearVisited = {
                    clearedVisitors = true
                    dismissedVisitorUids = emptyList()
                },
            )
    }
}

@Composable
internal fun DrawerMenuCustomizeRouteBody(env: RippoRouteScope) {
    with(env) {
            DrawerMenuCustomizeScreen(
                order = drawerMenuOrder,
                hidden = drawerMenuHidden,
                onBack = { popRoute() },
                onSave = { order, hidden ->
                    val normalizedOrder = normalizeDrawerMenuOrder(order)
                    val normalizedHidden = normalizeDrawerMenuHidden(hidden)
                    drawerMenuOrder = normalizedOrder
                    drawerMenuHidden = normalizedHidden
                    if (container != null) {
                        val saveToken = ++drawerSaveToken
                        drawerSaveInFlight = true
                        scope.launch {
                            try {
                                container.preferencesRepository.setDrawerMenuConfig(
                                    order = normalizedOrder,
                                    hidden = normalizedHidden.toSet(),
                                )
                            } finally {
                                if (drawerSaveToken == saveToken) {
                                    drawerSaveInFlight = false
                                }
                            }
                        }
                    }
                    popRoute()
                },
            )
    }
}

@Composable
internal fun ChatThreadRouteBody(
    route: RippoRoute.ChatThread,
    env: RippoRouteScope,
) {
    with(env) {
            ChatThreadRoute(
                peerUid = route.peerUid,
                peerName = route.peerName,
                actionApi = container?.weiboActionApi,
                onBack = { popRoute() },
                enterToSendEnabled = preferences.state.directMessageEnterToSend,
                isGroup = route.isGroup,
                myUidProvider = { currentSessionSnapshot().uid },
            )
    }
}

@Composable
internal fun FavoritesRouteBody(env: RippoRouteScope) {
    with(env) {
            FavoritesRoute(
                actionApi = container?.weiboActionApi,
                onBack = { popRoute() },
                onOpenPost = { post ->
                    postCache[post.id] = post
                    pushRoute(RippoRoute.PostDetail(post))
                },
                onRetweetedPostClick = { target -> openPostDetail(target) },
                showSourceTail = preferences.state.showSourceTail,
                showAbsoluteTime = preferences.state.showAbsoluteTime,
                postCardStyle = preferences.state.postCardStyle,
                showPostActionButtons = preferences.state.showPostActionButtons,
                showPostFavoriteButton = preferences.state.showPostFavoriteButton,
                showPostNameIcons = preferences.state.showPostNameIcons,
                likeByLongPress = preferences.state.likeByLongPress,
                imageAdaptNightMode = preferences.state.imageAdaptNightMode,
                imageLoadQuality = preferences.state.imageLoadQuality,
                postAvatarStyle = preferences.state.postAvatarStyle,
                postLeftIndent = preferences.state.postLeftIndent,
                postNameBold = preferences.state.postNameBold,
                postNameFollowsTheme = preferences.state.postNameFollowsTheme,
                showRemarkWithName = preferences.state.showRemarkWithName,
                cardStyleDivider = preferences.state.cardStyleDivider,
            )
    }
}

@Composable
internal fun DraftsRouteBody(env: RippoRouteScope) {
    with(env) {
            DraftsRoute(
                accountUid = draftsAccountUid(sessionSnapshot.uid, profileState.currentUser.id),
                draftStore = container?.draftStore,
                onBack = { popRoute() },
                onContinueDraft = { draft ->
                    pushRoute(
                        RippoRoute.Compose(
                            mode = draftModeToComposeMode(draft.mode),
                            draft = draft,
                        )
                    )
                },
            )
    }
}

@Composable
internal fun UserProfileRouteBody(
    route: RippoRoute.UserProfile,
    routeEntryId: Int,
    env: RippoRouteScope,
) {
    with(env) {
            val userProfileRouteState = remember(routeEntryId) {
                userProfileRouteStates.getOrPut(routeEntryId) { UserProfileRouteState() }
            }
            val userProfileViewModel: UserProfileViewModel = viewModel(
                viewModelStoreOwner = routeViewModelOwner(routeEntryId),
                key = "user_profile",
                factory = remember(route.uid, route.screenName, container) {
                    viewModelFactory {
                        initializer {
                            UserProfileViewModel(
                                dataSource = container?.weiboActionApi?.let(::WeiboUserProfileDataSource),
                                uid = route.uid,
                                screenName = route.screenName,
                            )
                        }
                    }
                },
            )
            val currentActiveUid = sessionSnapshot.uid?.takeIf { it.isNotBlank() }
                ?: profileState.currentUser.id.takeIf { it.isNotBlank() }
            UserProfileRoute(
                uid = route.uid,
                screenName = route.screenName,
                actionApi = container?.weiboActionApi,
                onBack = { popRoute() },
                onOpenPost = { post ->
                    postCache[post.id] = post
                    pushRoute(RippoRoute.PostDetail(post))
                },
                onCommentClick = { post ->
                    pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                },
                onFollowingClick = {
                    val targetUid = route.uid?.trim().orEmpty()
                    if (targetUid.isNotEmpty()) {
                        pushRoute(
                            RippoRoute.FollowList(
                                uid = targetUid,
                                screenName = route.screenName.orEmpty(),
                                isFollowers = false,
                            )
                        )
                    }
                },
                onFollowersClick = {
                    val targetUid = route.uid?.trim().orEmpty()
                    if (targetUid.isNotEmpty()) {
                        pushRoute(
                            RippoRoute.FollowList(
                                uid = targetUid,
                                screenName = route.screenName.orEmpty(),
                                isFollowers = true,
                            )
                        )
                    }
                },
                onOpenChat = { targetUid, targetName ->
                    if (targetUid.isNotBlank()) {
                        pushRoute(RippoRoute.ChatThread(peerUid = targetUid, peerName = targetName))
                    }
                },
                currentUid = currentActiveUid,
                onMediaClick = { mediaList, index ->
                    val safeIndex = index.coerceIn(0, (mediaList.size - 1).coerceAtLeast(0))
                    val clicked = mediaList.getOrNull(safeIndex)
                    if (clicked != null && clicked.type == MediaType.VIDEO) {
                        pushRoute(RippoRoute.VideoPlayer(media = clicked, title = route.screenName.orEmpty()))
                    } else {
                        val images = mediaList.filter { it.type != MediaType.VIDEO }
                        if (images.isNotEmpty()) {
                            val imgIndex = clicked?.let { c -> images.indexOfFirst { it.id == c.id }.coerceAtLeast(0) } ?: 0
                            pushRoute(
                                RippoRoute.ImageViewer(
                                    mediaList = images,
                                    initialIndex = imgIndex,
                                    source = ImageViewerSource.FEED,
                                )
                            )
                        }
                    }
                },
                onLoadLongText = loadLongText,
                showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
                showSourceTail = latestPrefs.state.showSourceTail,
                postAvatarStyle = latestPrefs.state.postAvatarStyle,
                postLeftIndent = latestPrefs.state.postLeftIndent,
                postNameBold = latestPrefs.state.postNameBold,
                postNameFollowsTheme = latestPrefs.state.postNameFollowsTheme,
                showRemarkWithName = latestPrefs.state.showRemarkWithName,
                cardStyleDivider = latestPrefs.state.cardStyleDivider,
                postCardStyle = latestPrefs.state.postCardStyle,
                showPostActionButtons = latestPrefs.state.showPostActionButtons,
                showPostFavoriteButton = latestPrefs.state.showPostFavoriteButton,
                showPostNameIcons = latestPrefs.state.showPostNameIcons,
                likeByLongPress = latestPrefs.state.likeByLongPress,
                imageAdaptNightMode = latestPrefs.state.imageAdaptNightMode,
                imageLoadQuality = latestPrefs.state.imageLoadQuality,
                previewHotComments = latestPrefs.state.previewHotComments,
                ipLocationPosition = latestPrefs.state.ipLocationPosition,
                onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                onRetweetedPostClick = { target -> openPostDetail(target) },
                externalViewModel = userProfileViewModel,
                externalListState = userProfileRouteState.listState,
            )
    }
}

@Composable
internal fun FollowListRouteBody(
    route: RippoRoute.FollowList,
    routeEntryId: Int,
    env: RippoRouteScope,
) {
    with(env) {
            val followListRouteState = remember(routeEntryId) {
                followListRouteStates.getOrPut(routeEntryId) { FollowListRouteState() }
            }
            val followListViewModel: FollowListViewModel = viewModel(
                viewModelStoreOwner = routeViewModelOwner(routeEntryId),
                key = "follow_list",
                factory = remember(route.uid, route.isFollowers, route.expectedTotalCount, container) {
                    viewModelFactory {
                        initializer {
                            FollowListViewModel(
                                uid = route.uid,
                                isFollowers = route.isFollowers,
                                dataSource = container?.weiboActionApi?.let(::WeiboFollowListDataSource),
                                expectedTotalCount = route.expectedTotalCount,
                            )
                        }
                    }
                },
            )
            FollowListRoute(
                uid = route.uid,
                screenName = route.screenName,
                isFollowers = route.isFollowers,
                actionApi = container?.weiboActionApi,
                expectedTotalCount = route.expectedTotalCount,
                onBack = { popRoute() },
                onOpenUser = { user ->
                    pushRoute(
                        RippoRoute.UserProfile(
                            uid = user.id.takeIf { it.isNotBlank() },
                            screenName = user.screenName,
                        )
                    )
                },
                onLoginClick = { pushRoute(RippoRoute.Login) },
                externalViewModel = followListViewModel,
                externalListState = followListRouteState.listState,
            )
    }
}

@Composable
internal fun SuperTopicFeedRouteBody(
    route: RippoRoute.SuperTopicFeed,
    routeEntryId: Int,
    env: RippoRouteScope,
) {
    with(env) {
            val superTopicRouteState = remember(routeEntryId) {
                superTopicRouteStates.getOrPut(routeEntryId) { SuperTopicRouteState() }
            }
            val superTopicViewModel: SuperTopicFeedViewModel = viewModel(
                viewModelStoreOwner = routeViewModelOwner(routeEntryId),
                key = "super_topic",
                factory = remember(route.containerId, route.topicName, container) {
                    viewModelFactory {
                        initializer {
                            SuperTopicFeedViewModel(
                                dataSource = container?.weiboActionApi?.let(::WeiboSuperTopicFeedDataSource),
                                containerId = route.containerId,
                                topicName = route.topicName,
                            )
                        }
                    }
                },
            )
            SuperTopicFeedRoute(
                containerId = route.containerId,
                topicName = route.topicName,
                actionApi = container?.weiboActionApi,
                onBack = { popRoute() },
                onOpenPost = { post ->
                    postCache[post.id] = post
                    pushRoute(RippoRoute.PostDetail(post))
                },
                onCommentClick = { post ->
                    pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                },
                onMediaClick = { mediaList, index ->
                    val safeIndex = index.coerceIn(0, (mediaList.size - 1).coerceAtLeast(0))
                    val clicked = mediaList.getOrNull(safeIndex)
                    if (clicked != null && clicked.type == MediaType.VIDEO) {
                        pushRoute(RippoRoute.VideoPlayer(media = clicked, title = route.topicName))
                    } else {
                        val images = mediaList.filter { it.type != MediaType.VIDEO }
                        if (images.isNotEmpty()) {
                            val imgIndex = clicked?.let { c -> images.indexOfFirst { it.id == c.id }.coerceAtLeast(0) } ?: 0
                            pushRoute(
                                RippoRoute.ImageViewer(
                                    mediaList = images,
                                    initialIndex = imgIndex,
                                    source = ImageViewerSource.FEED,
                                )
                            )
                        }
                    }
                },
                onLoadLongText = loadLongText,
                showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
                showSourceTail = latestPrefs.state.showSourceTail,
                postAvatarStyle = latestPrefs.state.postAvatarStyle,
                postLeftIndent = latestPrefs.state.postLeftIndent,
                postNameBold = latestPrefs.state.postNameBold,
                postNameFollowsTheme = latestPrefs.state.postNameFollowsTheme,
                showRemarkWithName = latestPrefs.state.showRemarkWithName,
                cardStyleDivider = latestPrefs.state.cardStyleDivider,
                postCardStyle = latestPrefs.state.postCardStyle,
                showPostActionButtons = latestPrefs.state.showPostActionButtons,
                showPostFavoriteButton = latestPrefs.state.showPostFavoriteButton,
                showPostNameIcons = latestPrefs.state.showPostNameIcons,
                likeByLongPress = latestPrefs.state.likeByLongPress,
                imageAdaptNightMode = latestPrefs.state.imageAdaptNightMode,
                imageLoadQuality = latestPrefs.state.imageLoadQuality,
                previewHotComments = latestPrefs.state.previewHotComments,
                ipLocationPosition = latestPrefs.state.ipLocationPosition,
                onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                onRetweetedPostClick = { target -> openPostDetail(target) },
                externalViewModel = superTopicViewModel,
                externalListState = superTopicRouteState.listState,
            )
    }
}

@Composable
internal fun InAppBrowserRouteBody(
    route: RippoRoute.InAppBrowser,
    env: RippoRouteScope,
) {
    with(env) {
            InAppBrowserScreen(
                url = route.url,
                onBack = { popRoute() },
                forceNightMode = preferences.state.forceInAppBrowserNightMode,
                optimizeShortLinks = preferences.state.optimizeInAppBrowserShortLinks,
            )
    }
}

@Composable
internal fun ChangelogRouteBody(env: RippoRouteScope) {
    with(env) {
            ChangelogScreen(onBack = { popRoute() })
    }
}
