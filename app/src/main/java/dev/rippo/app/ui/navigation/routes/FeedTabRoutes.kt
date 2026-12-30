package dev.rippo.app.ui.navigation

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.local.SessionSnapshot
import dev.rippo.app.data.repo.FeedRepository as DomainFeedRepository
import dev.rippo.app.ui.compose.ComposeMode
import dev.rippo.app.ui.discover.DiscoverTab
import dev.rippo.app.ui.feed.FeedScreen
import dev.rippo.app.ui.feed.GroupCapsuleBar
import dev.rippo.app.ui.media.ImageViewerSource
import dev.rippo.app.ui.viewmodel.FeedViewModel
import dev.rippo.app.ui.viewmodel.GroupFeedPageState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * R3-5：首页（HOME）与分组（GROUPS）主 Tab 内容（从 RippoNavGraph.kt 的 MainTabs 拆出）。
 * 列表状态、ViewModel、偏好与导航回调由 RippoRouteScope 提供；pageIsSettled 由 MainTabsScaffold 传入。
 */
@Composable
internal fun HomeFeedTab(
    env: RippoRouteScope,
    contentModifier: Modifier,
    pageIsSettled: Boolean,
    isUnderlayPreview: Boolean,
    openDrawer: () -> Unit,
    navBarMode: RippoNavBarMode,
) {
    with(env) {
        FeedScreen(
                            viewModel = feedViewModel,
                            externalListState = feedHomeListState,
                            homeFabMode = latestPrefs.state.homeFabMode,
                            fabLeft = latestPrefs.state.fabLeft,
                            hideFrequentVisits = latestPrefs.state.hideFrequentVisits,
                            scrollToTopTrigger = if (!isUnderlayPreview && pageIsSettled) {
                                scrollToTopTriggers[UiBottomTab.HOME] ?: 0
                            } else {
                                0
                            },
                            showSourceTail = latestPrefs.state.showSourceTail,
                            showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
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
                            preloadEnabled = latestPrefs.state.preloadEnabled,
                            preloadThreshold = latestPrefs.state.preloadThreshold,
                            hasValidSession = if (container != null) sessionSnapshot.hasValidSession else true,
                            onOpenDrawer = openDrawer,
                            readLaterIds = readLaterIds,
                            onToggleReadLater = { post -> toggleReadLater(post) },
                            // W5C-2：首页顶栏 🔍 直达二级「发现」页（初始热搜 tab），不再依赖是否启用 DISCOVER 底栏。
                            onSearchClick = { pushRoute(RippoRoute.Discover(DiscoverTab.HOT_SEARCH)) },
                            onComposeClick = { pushRoute(RippoRoute.Compose()) },
                            onLoginClick = { pushRoute(RippoRoute.Login) },
                            onPostClick = { domainPost ->
                                postCache[domainPost.id] = domainPost
                                pushRoute(RippoRoute.PostDetail(domainPost))
                            },
                            onLikeClick = { post, onResult ->
                                if (container != null && currentSessionSnapshot().hasValidSession) {
                                    scope.launch {
                                        try {
                                            WeiboPostInteractionGateway(container.weiboActionApi)
                                                .setLiked(post.id, !post.isLiked)
                                            onResult(true)
                                        } catch (error: CancellationException) {
                                            throw error
                                        } catch (error: Exception) {
                                            onResult(false)
                                        }
                                    }
                                } else {
                                    onResult(false)
                                }
                            },
                            onBookmarkClick = { post, onResult ->
                                if (container != null && currentSessionSnapshot().hasValidSession) {
                                    scope.launch {
                                        try {
                                            WeiboPostInteractionGateway(container.weiboActionApi)
                                                .setFavorited(post.id, !post.isFavorited)
                                            onResult(true)
                                        } catch (error: CancellationException) {
                                            throw error
                                        } catch (error: Exception) {
                                            onResult(false)
                                        }
                                    }
                                } else {
                                    onResult(false)
                                }
                            },
                            onRepostClick = { post ->
                                pushRoute(RippoRoute.Compose(ComposeMode.REPOST, post))
                            },
                            onCommentClick = { post ->
                                pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                            },
                            onMediaClick = { post, mediaList, index ->
                                val target = resolveMediaOpenTarget(post, mediaList, index)
                                val video = target.video
                                if (video != null) {
                                    pushRoute(
                                        RippoRoute.VideoPlayer(
                                            media = video,
                                            title = post.author.screenName,
                                        )
                                    )
                                } else {
                                    pushRoute(
                                        RippoRoute.ImageViewer(
                                            mediaList = target.viewerList,
                                            initialIndex = target.viewerIndex,
                                            source = target.source,
                                        )
                                    )
                                }
                            },
                            onPageCardClick = { _, card ->
                                pageCardExternalUrl(card.pageUrl)?.let { url -> openExternalUrl(url) }
                            },
                            modifier = contentModifier,
                            scrollState = topBarScrollCollapseState,
                            applyStatusBarInsets = navBarMode != RippoNavBarMode.TOP,
                            onLoadLongText = loadLongText,
                            onAuthorClick = { post ->
                                pushRoute(
                                    RippoRoute.UserProfile(
                                        uid = post.author.id.takeIf { it.isNotBlank() },
                                        screenName = post.author.screenName,
                                    )
                                )
                            },
                            onMentionClick = { rawName ->
                                val cleanName = cleanMentionScreenNameForRoute(rawName)
                                if (cleanName.isNotEmpty()) {
                                    pushRoute(RippoRoute.UserProfile(uid = null, screenName = cleanName))
                                }
                            },
                            onTopicClick = { rawTopic ->
                                val cleanTopic = cleanTopicNameForRoute(rawTopic)
                                if (cleanTopic.isNotEmpty()) {
                                    pushRoute(RippoRoute.SuperTopicFeed(containerId = null, topicName = cleanTopic))
                                }
                            },
                            onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                            onRetweetedPostClick = { target -> openPostDetail(target) },
                            dualCapsuleTopBar = latestPrefs.state.dualCapsuleTopBar,
        )
    }
}

@Composable
internal fun GroupsFeedTab(
    env: RippoRouteScope,
    contentModifier: Modifier,
    pageIsSettled: Boolean,
    isUnderlayPreview: Boolean,
    openDrawer: () -> Unit,
    navBarMode: RippoNavBarMode,
) {
    with(env) {
                            val groupsPageGroupId = feedState.groupsPageSelectedGroupId
                                .takeIf { it.isNotBlank() }
                                ?: feedState.groups.firstOrNull { it.id != DomainFeedRepository.FOLLOWING_GROUP_ID }?.id
                                ?: DomainFeedRepository.FOLLOWING_GROUP_ID
                            val groupsPage = feedState.groupPages[groupsPageGroupId] ?: GroupFeedPageState()
                            val groupsPageState = feedState.copy(
                                selectedGroupId = groupsPageGroupId,
                                items = groupsPage.items,
                                isRefreshing = groupsPage.isRefreshing,
                                isLoadingMore = groupsPage.isLoadingMore,
                                errorMessage = groupsPage.errorMessage,
                                needsLogin = groupsPage.needsLogin,
                                isEndReached = groupsPage.isEndReached,
                                scrollToTopRequestId = groupsPage.scrollToTopRequestId,
                                refreshRequestId = groupsPage.refreshRequestId
                            )
                            val groupsPageSettled = pageIsSettled
                            // 首次滑入才懒加载（beyondViewportPageCount=1 会预组合相邻页，不能只看组合）。
                            LaunchedEffect(groupsPageSettled, groupsPageGroupId, isUnderlayPreview) {
                                if (!isUnderlayPreview && groupsPageSettled) {
                                    feedViewModel.ensureGroupLoaded(groupsPageGroupId)
                                }
                            }
                            FeedScreen(
                                state = groupsPageState,
                                externalListState = feedGroupsListState,
                                onRefresh = { feedViewModel.refreshGroup(groupsPageGroupId) },
                                onLoadMore = { feedViewModel.loadMoreGroup(groupsPageGroupId) },
                                onSelectGroup = {},
                                onMarkRead = { postId -> feedViewModel.markRead(groupsPageGroupId, postId) },
                                onGapPromptClick = { feedViewModel.fillGap(groupsPageGroupId) },
                                scrollToTopTrigger = if (!isUnderlayPreview && groupsPageSettled) {
                                    scrollToTopTriggers[UiBottomTab.GROUPS] ?: 0
                                } else {
                                    0
                                },
                                showSourceTail = latestPrefs.state.showSourceTail,
                                showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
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
                                preloadEnabled = latestPrefs.state.preloadEnabled,
                                preloadThreshold = latestPrefs.state.preloadThreshold,
                                hasValidSession = if (container != null) sessionSnapshot.hasValidSession else true,
                                onOpenDrawer = openDrawer,
                                readLaterIds = readLaterIds,
                                onToggleReadLater = { post -> toggleReadLater(post) },
                                onSearchClick = { pushRoute(RippoRoute.Discover(DiscoverTab.HOT_SEARCH)) },
                                onComposeClick = { pushRoute(RippoRoute.Compose()) },
                                onLoginClick = { pushRoute(RippoRoute.Login) },
                                onPostClick = { domainPost ->
                                    postCache[domainPost.id] = domainPost
                                    pushRoute(RippoRoute.PostDetail(domainPost))
                                },
                                onLikeClick = { post, onResult ->
                                    if (container != null && currentSessionSnapshot().hasValidSession) {
                                        scope.launch {
                                            try {
                                                WeiboPostInteractionGateway(container.weiboActionApi)
                                                    .setLiked(post.id, !post.isLiked)
                                                onResult(true)
                                            } catch (error: CancellationException) {
                                                throw error
                                            } catch (error: Exception) {
                                                onResult(false)
                                            }
                                        }
                                    } else {
                                        onResult(false)
                                    }
                                },
                                onBookmarkClick = { post, onResult ->
                                    if (container != null && currentSessionSnapshot().hasValidSession) {
                                        scope.launch {
                                            try {
                                                WeiboPostInteractionGateway(container.weiboActionApi)
                                                    .setFavorited(post.id, !post.isFavorited)
                                                onResult(true)
                                            } catch (error: CancellationException) {
                                                throw error
                                            } catch (error: Exception) {
                                                onResult(false)
                                            }
                                        }
                                    } else {
                                        onResult(false)
                                    }
                                },
                                onRepostClick = { post ->
                                    pushRoute(RippoRoute.Compose(ComposeMode.REPOST, post))
                                },
                                onCommentClick = { post ->
                                    pushRoute(RippoRoute.PostDetail(post, focusComments = true))
                                },
                                onMediaClick = { post, mediaList, index ->
                                    val target = resolveMediaOpenTarget(post, mediaList, index)
                                    val video = target.video
                                    if (video != null) {
                                        pushRoute(
                                            RippoRoute.VideoPlayer(
                                                media = video,
                                                title = post.author.screenName,
                                            )
                                        )
                                    } else {
                                        pushRoute(
                                            RippoRoute.ImageViewer(
                                                mediaList = target.viewerList,
                                                initialIndex = target.viewerIndex,
                                                source = target.source,
                                            )
                                        )
                                    }
                                },
                                onPageCardClick = { _, card ->
                                    pageCardExternalUrl(card.pageUrl)?.let { url -> openExternalUrl(url) }
                                },
                                onQuickBlockClick = { post -> feedViewModel.quickBlockUser(post.author) },
                                onRetweetedPostClick = { target -> openPostDetail(target) },
                                modifier = contentModifier,
                                scrollState = topBarScrollCollapseState,
                                applyStatusBarInsets = navBarMode != RippoNavBarMode.TOP,
                                onLoadLongText = loadLongText,
                                onAuthorClick = { post ->
                                    pushRoute(
                                        RippoRoute.UserProfile(
                                            uid = post.author.id.takeIf { it.isNotBlank() },
                                            screenName = post.author.screenName,
                                        )
                                    )
                                },
                                onMentionClick = { rawName ->
                                    val cleanName = cleanMentionScreenNameForRoute(rawName)
                                    if (cleanName.isNotEmpty()) {
                                        pushRoute(RippoRoute.UserProfile(uid = null, screenName = cleanName))
                                    }
                                },
                                onTopicClick = { rawTopic ->
                                    val cleanTopic = cleanTopicNameForRoute(rawTopic)
                                    if (cleanTopic.isNotEmpty()) {
                                        pushRoute(RippoRoute.SuperTopicFeed(containerId = null, topicName = cleanTopic))
                                    }
                                },
                                onLinkClick = { link -> openRichLink(link, ImageViewerSource.FEED) },
                                topBarTitle = "分组",
                                showGroupSwitcher = false,
                                headerContent = {
                                    GroupCapsuleBar(
                                        groups = feedState.groups,
                                        selectedGroupId = groupsPageGroupId,
                                        onSelectGroup = { gid -> feedViewModel.selectGroupsPageGroup(gid) },
                                        friendsGroupId = feedState.friendsGroupId,
                                        pinnedGroupIds = latestPrefs.state.pinnedGroupIds,
                                        onTogglePinGroup = { gid ->
                                            val current = latestPrefs.state.pinnedGroupIds
                                            val next = if (gid in current) {
                                                current.filterNot { it == gid }
                                            } else {
                                                (current + gid).distinct()
                                            }
                                            if (container != null) {
                                                scope.launch {
                                                    container.preferencesRepository.setPinnedGroupIds(next)
                                                }
                                            }
                                            val pinned = gid in next
                                            Toast.makeText(
                                                context,
                                                if (pinned) "已置顶分组" else "已取消置顶",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        },
                                    )
                                },
                            )
    }
}
