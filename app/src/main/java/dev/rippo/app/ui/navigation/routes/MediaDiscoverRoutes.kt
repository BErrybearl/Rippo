package dev.rippo.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.local.SessionSnapshot
import dev.rippo.app.ui.discover.DiscoverCallbacks
import dev.rippo.app.ui.discover.DiscoverScreen
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.media.ImageViewerSource
import dev.rippo.app.ui.media.VideoPlayerCallbacks
import dev.rippo.app.ui.media.VideoPlayerScreen
import dev.rippo.app.ui.media.VideoPlayerUiState
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import kotlinx.coroutines.launch

/**
 * R3-5：视频播放 / 发现搜索 / 二级发现页路由内容（从 RippoNavGraph.kt 拆出）。
 * 状态与交互全部沿用原实现；所有依赖经 RippoRouteScope 传入。
 */
@Composable
internal fun VideoPlayerRouteBody(
    route: RippoRoute.VideoPlayer,
    env: RippoRouteScope,
) {
    with(env) {
            VideoPlayerScreen(
                state = VideoPlayerUiState(
                    media = route.media,
                    title = route.title,
                    selectedQuality = defaultVideoQuality,
                    playbackSpeed = preferences.state.defaultVideoSpeed,
                ),
                callbacks = VideoPlayerCallbacks(
                    onBack = { popRoute() },
                    onSpeedChanged = { speed ->
                        if (container != null) {
                            scope.launch { container.preferencesRepository.setDefaultVideoSpeed(speed) }
                        }
                    },
                    onDownloadClick = { media, _ ->
                        if (container != null) {
                            scope.launch {
                                container.mediaDownloadManager
                                    .downloadSingle(
                                        media = media,
                                        preferUnwatermarked = preferences.state.unwatermarkedOriginalSave,
                                    )
                                    .collect {}
                            }
                        }
                    },
                ),
                longPressBoostSpeed = preferences.state.longPressVideoSpeed,
                doubleTapSeekEnabled = preferences.state.videoDoubleTapSeekEnabled,
                startFullscreen = preferences.state.videoPlayDefaultFullscreen,
                gesturesEnabled = !preferences.state.videoGestureControlDisabled,
                autoCloseOnEnd = preferences.state.videoAutoCloseOnEnd,
                hapticFeedbackEnabled = preferences.state.hapticFeedbackEnabled,
                disableAutoRotate = preferences.state.disableVideoAutoRotate,
                hideTopBarByDefault = preferences.state.hideMediaTopBarByDefault,
            )
    }
}

@Composable
internal fun DiscoverSearchRouteBody(
    route: RippoRoute.DiscoverSearch,
    env: RippoRouteScope,
) {
    with(env) {
            DiscoverSearchResultsScreen(
                query = route.query,
                actionApi = container?.weiboActionApi,
                hasValidSession = sessionSnapshot.hasValidSession,
                showSourceTail = preferences.state.showSourceTail,
                showAbsoluteTime = preferences.state.showAbsoluteTime,
                postAvatarStyle = preferences.state.postAvatarStyle,
                postLeftIndent = preferences.state.postLeftIndent,
                postNameBold = preferences.state.postNameBold,
                postNameFollowsTheme = preferences.state.postNameFollowsTheme,
                showRemarkWithName = preferences.state.showRemarkWithName,
                cardStyleDivider = preferences.state.cardStyleDivider,
                postCardStyle = preferences.state.postCardStyle,
                showPostActionButtons = preferences.state.showPostActionButtons,
                showPostFavoriteButton = preferences.state.showPostFavoriteButton,
                showPostNameIcons = preferences.state.showPostNameIcons,
                likeByLongPress = preferences.state.likeByLongPress,
                imageAdaptNightMode = preferences.state.imageAdaptNightMode,
                imageLoadQuality = preferences.state.imageLoadQuality,
                previewHotComments = preferences.state.previewHotComments,
                ipLocationPosition = preferences.state.ipLocationPosition,
                onBack = { popRoute() },
                onPostClick = { post ->
                    postCache[post.id] = post
                    pushRoute(RippoRoute.PostDetail(post))
                },
                onCommentClick = { post ->
                    pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                },
                onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                onRetweetedPostClick = { target -> openPostDetail(target) },
            )
    }
}

@Composable
internal fun DiscoverRouteBody(
    route: RippoRoute.Discover,
    env: RippoRouteScope,
) {
    with(env) {
            // W5C-1/W5C-2：二级「发现」页复用 DiscoverScreen + DiscoverViewModel，顶部带返回键。
            var routeDiscoverTab by remember(route) { mutableStateOf(route.initialTab) }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .testTag("discover_route_screen")
            ) {
                DiscoverScreen(
                    onBack = { popRoute() },
                    applyStatusBarInsets = true,
                    state = discoverState.copy(
                        selectedTab = if (latestPrefs.state.hideHotBlock) DiscoverTab.SUPER_TOPICS else routeDiscoverTab,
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
                        onSelectTab = {
                            routeDiscoverTab = it
                            discoverViewModel.selectTab(it)
                        },
                        onToggleHidePromoted = { discoverViewModel.setHidePromoted(it) },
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
                        onCheckInSuperTopic = { topicId -> discoverViewModel.checkInSuperTopic(topicId) },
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
                            scope.launch { container.preferencesRepository.setHotSearchHistory(emptyList()) }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
    }
}
