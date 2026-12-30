package dev.rippo.app.ui.navigation

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.data.local.SessionSnapshot
import dev.rippo.app.domain.model.MediaType
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.discover.DiscoverCallbacks
import dev.rippo.app.ui.discover.DiscoverScreen
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.media.ImageViewerSource
import dev.rippo.app.ui.message.MessageScreen
import dev.rippo.app.ui.profile.ProfileCallbacks
import dev.rippo.app.ui.profile.ProfileScreen
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.launch

/**
 * R3-5：发现（DISCOVER）、消息（MESSAGE）、我的（PROFILE）主 Tab 内容（从 RippoNavGraph.kt 的 MainTabs 拆出）。
 */
@Composable
internal fun DiscoverTab(
    env: RippoRouteScope,
    contentModifier: Modifier,
    pageIsSettled: Boolean,
    isUnderlayPreview: Boolean,
    openDrawer: () -> Unit,
    navBarMode: RippoNavBarMode,
) {
    with(env) {
        DiscoverScreen(
                            state = discoverState.copy(
                                selectedTab = if (latestPrefs.state.hideHotBlock) {
                                    DiscoverTab.SUPER_TOPICS
                                } else {
                                    selectedDiscoverTab
                                },
                                hideHotSearch = discoverState.hideHotSearch || latestPrefs.state.hideHotSearchBlock,
                                hideHotBlock = latestPrefs.state.hideHotBlock,
                                recordHotSearchHistory = latestPrefs.state.recordHotSearchHistory,
                            ),
                            callbacks = DiscoverCallbacks(
                                onSearchQueryChange = { discoverViewModel.updateSearchQuery(it) },
                                onSearchSubmit = { query ->
                                    val clean = query.trim()
                                    if (clean.isNotEmpty()) {
                                        discoverViewModel.recordHotSearchItem(clean)
                                        if (container != null) {
                                            scope.launch {
                                                container.preferencesRepository.setHotSearchHistory(
                                                    discoverViewModel.uiState.value.hotSearchHistory
                                                )
                                            }
                                        }
                                        discoverViewModel.submitSearch()
                                        pushRoute(RippoRoute.DiscoverSearch(clean))
                                    }
                                },
                                onSelectTab = { tab ->
                                    selectedDiscoverTab = tab
                                    discoverViewModel.selectTab(tab)
                                },
                                onToggleHidePromoted = { hidden ->
                                    discoverViewModel.setHidePromoted(hidden)
                                },
                                onHotSearchClick = { item ->
                                    discoverViewModel.recordHotSearchItem(item.title)
                                    if (container != null) {
                                        scope.launch {
                                            container.preferencesRepository.setHotSearchHistory(
                                                discoverViewModel.uiState.value.hotSearchHistory
                                            )
                                        }
                                    }
                                    pushRoute(RippoRoute.DiscoverSearch(item.title))
                                },
                                onSuperTopicClick = { item ->
                                    pushRoute(
                                        RippoRoute.SuperTopicFeed(
                                            containerId = item.id.takeIf { it.isNotBlank() },
                                            topicName = item.name,
                                        )
                                    )
                                },
                                onCheckInSuperTopic = { topicId ->
                                    discoverViewModel.checkInSuperTopic(topicId)
                                },
                                onRefresh = { discoverViewModel.refresh() },
                            ),
                            hideHotBlock = latestPrefs.state.hideHotBlock,
                            recordHotSearchHistory = latestPrefs.state.recordHotSearchHistory,
                            hotSearchHistory = discoverState.hotSearchHistory,
                            motionEnabled = routeMotionEnabled,
                            errorMessage = discoverErrorMessage,
                            onRecordHotSearchItem = { term ->
                                discoverViewModel.recordHotSearchItem(term)
                                if (container != null) {
                                    scope.launch {
                                        container.preferencesRepository.setHotSearchHistory(
                                            discoverViewModel.uiState.value.hotSearchHistory
                                        )
                                    }
                                }
                            },
                            onClearHotSearchHistory = {
                                discoverViewModel.clearHotSearchHistory()
                                if (container != null) {
                                    scope.launch {
                                        container.preferencesRepository.setHotSearchHistory(emptyList())
                                    }
                                }
                            },
                            scrollToTopTrigger = if (!isUnderlayPreview && pageIsSettled) {
                                scrollToTopTriggers[UiBottomTab.DISCOVER] ?: 0
                            } else {
                                0
                            },
                            onOpenDrawer = openDrawer,
                            applyStatusBarInsets = navBarMode != RippoNavBarMode.TOP,
                            modifier = contentModifier,
        )
    }
}

@Composable
internal fun MessageTab(
    env: RippoRouteScope,
    contentModifier: Modifier,
    pageIsSettled: Boolean,
    isUnderlayPreview: Boolean,
    openDrawer: () -> Unit,
    navBarMode: RippoNavBarMode,
) {
    with(env) {
        MessageScreen(
                            state = messageState,
                            callbacks = buildMessageCallbacks(),
                            isRefreshing = messageRefreshing,
                            scrollToTopTrigger = if (!isUnderlayPreview && pageIsSettled) {
                                scrollToTopTriggers[UiBottomTab.MESSAGE] ?: 0
                            } else {
                                0
                            },
                            showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
                            showSourceTail = latestPrefs.state.showSourceTail,
                            onOpenDrawer = openDrawer,
                            onSearchClick = { pushRoute(RippoRoute.Discover(DiscoverTab.HOT_SEARCH)) },
                            badgeReminderCategories = badgeReminderCategories,
                            applyStatusBarInsets = navBarMode != RippoNavBarMode.TOP,
                            modifier = contentModifier,
        )
    }
}

@Composable
internal fun ProfileTab(
    env: RippoRouteScope,
    contentModifier: Modifier,
    pageIsSettled: Boolean,
    isUnderlayPreview: Boolean,
    openDrawer: () -> Unit,
    navBarMode: RippoNavBarMode,
) {
    with(env) {
        ProfileScreen(
                            state = profileState,
                            callbacks = ProfileCallbacks(
                                onOpenFollowing = {
                                    val currentUid = sessionSnapshot.uid
                                        ?.takeIf { it.isNotBlank() }
                                        ?: profileState.currentUser.id.takeIf { it.isNotBlank() }
                                        ?: ""
                                    if (currentUid.isNotBlank()) {
                                        pushRoute(
                                            RippoRoute.FollowList(
                                                uid = currentUid,
                                                screenName = profileState.currentUser.screenName,
                                                isFollowers = false,
                                                expectedTotalCount = profileState.followingCount.takeIf { it > 0 },
                                            )
                                        )
                                    } else {
                                        pushRoute(RippoRoute.Login)
                                    }
                                },
                                onOpenFollowers = {
                                    val currentUid = sessionSnapshot.uid
                                        ?.takeIf { it.isNotBlank() }
                                        ?: profileState.currentUser.id.takeIf { it.isNotBlank() }
                                        ?: ""
                                    if (currentUid.isNotBlank()) {
                                        pushRoute(
                                            RippoRoute.FollowList(
                                                uid = currentUid,
                                                screenName = profileState.currentUser.screenName,
                                                isFollowers = true,
                                                expectedTotalCount = profileState.followersCount.takeIf { it > 0 },
                                            )
                                        )
                                    } else {
                                        pushRoute(RippoRoute.Login)
                                    }
                                },
                                onOpenFavorites = { pushRoute(RippoRoute.Favorites) },
                                onOpenReadLater = { pushRoute(RippoRoute.ReadLater) },
                                onOpenHistory = { pushRoute(RippoRoute.BrowseHistory) },
                                onOpenVisitors = { pushRoute(RippoRoute.VisitorRecord) },
                                onOpenDrafts = { pushRoute(RippoRoute.Drafts) },
                                onOpenPost = { postId -> openPostById(postId) },
                                onRemoveReadLater = { postId -> profileViewModel.removeReadLater(postId) },
                                onClearHistory = { profileViewModel.clearBrowseHistory() },
                                onSwitchAccount = { uid -> profileViewModel.switchAccount(uid) },
                                onAddAccount = { pushRoute(RippoRoute.Login) },
                                onRefresh = { profileViewModel.refresh() },
                                onOpenDrawer = openDrawer,
                                onLoadMyPosts = { profileViewModel.loadMyPosts() },
                                onLoadAlbum = { profileViewModel.loadAlbum() },
                                onLoadFavorites = { profileViewModel.loadFavorites() },
                                onLoadLikes = { profileViewModel.loadLikes() },
                                onRetryMyPosts = { profileViewModel.loadMyPosts(force = true) },
                                onRetryAlbum = { profileViewModel.loadAlbum(force = true) },
                                onRetryFavorites = { profileViewModel.loadFavorites(force = true) },
                                onRetryLikes = { profileViewModel.loadLikes(force = true) },
                            ),
                            onOpenDrawer = openDrawer,
                            onSearchClick = { pushRoute(RippoRoute.Discover(DiscoverTab.HOT_SEARCH)) },
                            onOpenPostModel = { post ->
                                postCache[post.id] = post
                                pushRoute(RippoRoute.PostDetail(post))
                            },
                            onCommentClick = { post ->
                                pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                            },
                            onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                            onMediaClick = { mediaList, index ->
                                val safeIndex = index.coerceIn(0, (mediaList.size - 1).coerceAtLeast(0))
                                val clicked = mediaList.getOrNull(safeIndex)
                                if (clicked != null && clicked.type == MediaType.VIDEO) {
                                    pushRoute(
                                        RippoRoute.VideoPlayer(
                                            media = clicked,
                                            title = profileState.currentUser.screenName,
                                        )
                                    )
                                } else {
                                    val images = mediaList.filter { it.type != MediaType.VIDEO }
                                    if (images.isNotEmpty()) {
                                        val imgIndex = clicked?.let { c ->
                                            images.indexOfFirst { it.id == c.id }.coerceAtLeast(0)
                                        } ?: 0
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
                            isRefreshing = profileLoading,
                            scrollToTopTrigger = if (!isUnderlayPreview && pageIsSettled) {
                                scrollToTopTriggers[UiBottomTab.PROFILE] ?: 0
                            } else {
                                0
                            },
                            applyStatusBarInsets = navBarMode != RippoNavBarMode.TOP,
                            modifier = contentModifier,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeChange,
        )
    }
}
