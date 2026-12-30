package dev.rippo.app.ui.navigation

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.rippo.app.data.api.PostEditVersion
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.api.WeiboLoginVerificationException
import dev.rippo.app.data.media.UploadQuality
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.ui.auth.LoginScreen
import dev.rippo.app.ui.auth.LoginSubmitOutcome
import dev.rippo.app.ui.compose.ComposeCallbacks
import dev.rippo.app.ui.compose.ComposeMediaItem
import dev.rippo.app.ui.compose.ComposePostScreen
import dev.rippo.app.ui.detail.CommentImageDisplay
import dev.rippo.app.ui.detail.DetailTab
import dev.rippo.app.ui.detail.EditHistoryScreen
import dev.rippo.app.ui.detail.PostDetailCallbacks
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import dev.rippo.app.ui.media.ImageViewerSource
import dev.rippo.app.ui.viewmodel.ComposeDraftStore
import dev.rippo.app.ui.viewmodel.ComposePublisher
import dev.rippo.app.ui.viewmodel.ComposeSubmitStatus
import dev.rippo.app.ui.viewmodel.ComposeViewModel
import dev.rippo.app.ui.viewmodel.DetailViewModel
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import dev.rippo.app.ui.viewmodel.FeedViewModel
import dev.rippo.app.ui.viewmodel.MessageViewModel
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * R3-5：登录 / 帖子详情 / 编辑记录 / 发帖路由内容（从 RippoNavGraph.kt 拆出）。
 * 详情与发帖 ViewModel 改由路由 entryId 的 RouteViewModelStoreOwner + viewModel() 持有；
 * 状态收集改用 collectAsStateWithLifecycle。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LoginRouteBody(env: RippoRouteScope) {
    with(env) {
            // 新契约（#198）：LoginScreen 先调 onLoginCandidate 做先验后存；
            // 失败返回 Failure(kind) 由登录页展示 kind.userMessage 且不清理 WebView；
            // 成功才由登录页跑清理门禁，清理完成经 onLoginCompleted 离页。无容器走旧路径。
            val loginCandidate: (suspend (String) -> LoginSubmitOutcome)? = container?.let { activeContainer ->
                { cookie ->
                    val failureKind = try {
                        activeContainer.saveLoginSession(cookie)
                        null
                    } catch (error: kotlinx.coroutines.CancellationException) {
                        throw error
                    } catch (error: WeiboLoginVerificationException) {
                        error.kind
                    }
                    if (failureKind != null) {
                        LoginSubmitOutcome.Failure(failureKind)
                    } else {
                        invalidatePostDetailCommentsForSessionChange()
                        onCookieSubmitted(cookie)
                        feedViewModel.reloadAfterLogin()
                        discoverViewModel.refresh()
                        messageViewModel.refresh()
                        profileViewModel.refresh()
                        LoginSubmitOutcome.Success
                    }
                }
            }
            LoginScreen(
                onLoginCandidate = loginCandidate,
                onLoginCompleted = { popRoute() },
                onCookieSubmitted = { cookie ->
                    onCookieSubmitted(cookie)
                    // 仅旧路径（onLoginCandidate==null，无容器预览/测试）到达这里：
                    // 登录页已跑完清理门禁，通知外层并离页。新契约路径的外层通知在
                    // onLoginCandidate 成功分支内发出，失败不冒报。
                    invalidatePostDetailCommentsForSessionChange()
                    popRoute()
                },
                onCancel = { popRoute() },
            )
    }
}

@Composable
internal fun PostDetailRouteBody(
    route: RippoRoute.PostDetail,
    routeEntryId: Int,
    env: RippoRouteScope,
) {
    with(env) {
            // 按路由栈项保留 UI 状态与 ViewModel：进图片查看器不重建 ViewModel/不丢评论与滚动位置；
            // pop 该详情项时 popRoute 清理状态并从 routeOwners 取出 owner.clear()（触发 onCleared + 取消 viewModelScope）。
            val detailRouteState = remember(routeEntryId) {
                detailRouteStates.getOrPut(routeEntryId) { PostDetailRouteState() }
            }
            val detailViewModel: DetailViewModel = viewModel(
                viewModelStoreOwner = routeViewModelOwner(routeEntryId),
                key = "post_detail",
                factory = remember(route.post.id, container) {
                    viewModelFactory {
                        initializer {
                            DetailViewModel(
                                initialPost = route.post,
                                initialFilterConfig = filterState.filterConfig,
                                interactionGateway = container?.let {
                                    WeiboPostInteractionGateway(it.weiboActionApi)
                                },
                            )
                        }
                    }
                },
            )
            val detailState by detailViewModel.state.collectAsStateWithLifecycle()
            val detailTab = detailRouteState.selectedTab.value
            val commentsLoadFailure = detailRouteState.commentsLoadFailure.value
            val commentsReloadToken = detailRouteState.commentsReloadToken.intValue
            val detailRefreshing = detailRouteState.refreshing.value

            LaunchedEffect(filterState.filterConfig) {
                detailViewModel.updateFilterConfig(filterState.filterConfig)
            }

            LaunchedEffect(route.post.id, container, commentsReloadToken) {
                if (detailRouteState.loadedToken == commentsReloadToken) return@LaunchedEffect
                if (commentsReloadToken > 0) detailRouteState.refreshing.value = true
                try {
                    if (container != null) {
                        val session = currentSessionSnapshot()
                        val uid = session.uid ?: "guest"
                        runCatching { container.browseHistoryStore.record(route.post, uid) }.let { }
                        if (session.hasValidSession) {
                            detailViewModel.loadPostIfPlaceholder(route.post.id)
                            detailRouteState.commentsLoadFailure.value = null
                            try {
                                val comments = container.weiboActionApi.fetchComments(
                                    postId = route.post.id,
                                    sort = detailState.commentSort,
                                )
                                detailViewModel.updateComments(comments)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                detailRouteState.commentsLoadFailure.value =
                                    onlineFailureKindOf(error)
                            }
                        }
                    }
                    detailRouteState.loadedToken = commentsReloadToken
                } finally {
                    detailRouteState.refreshing.value = false
                }
            }

            PostDetailScreen(
                state = PostDetailUiState(
                    post = detailState.post,
                    comments = detailState.comments,
                    commentSort = detailState.commentSort,
                    isSubmittingComment = detailState.isSubmittingComment,
                    selectedTab = detailTab,
                    loadFailure = commentsLoadFailure,
                    isRefreshing = detailRefreshing,
                    commentsReloadToken = commentsReloadToken,
                    likeErrorMessage = detailState.errorMessage?.takeIf { it.startsWith("点赞失败") },
                    targetCommentId = route.targetCommentId,
                ),
                callbacks = PostDetailCallbacks(
                    onBack = { popRoute() },
                    onSelectTab = { detailRouteState.selectedTab.value = it },
                    onChangeCommentSort = { sort ->
                        detailViewModel.setCommentSort(sort)
                        if (container != null && currentSessionSnapshot().hasValidSession) {
                            scope.launch {
                                detailRouteState.commentsLoadFailure.value = null
                                try {
                                    val comments = container.weiboActionApi.fetchComments(
                                        postId = route.post.id,
                                        sort = sort,
                                    )
                                    detailViewModel.updateComments(comments)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    detailRouteState.commentsLoadFailure.value =
                                        onlineFailureKindOf(error)
                                }
                            }
                        }
                    },
                    onPostMediaClick = { mediaList, index ->
                        val target = resolveMediaOpenTarget(detailState.post, mediaList, index)
                        val video = target.video
                        if (video != null) {
                            pushRoute(
                                RippoRoute.VideoPlayer(
                                    media = video,
                                    title = detailState.post.author.screenName,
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
                    onCommentMediaClick = { media ->
                        pushRoute(
                            RippoRoute.ImageViewer(
                                mediaList = listOf(media),
                                initialIndex = 0,
                                source = ImageViewerSource.COMMENT,
                            )
                        )
                    },
                    onSubmitComment = { text, alsoRepost ->
                        detailViewModel.submitComment(text = text, alsoRepost = alsoRepost)
                        true
                    },
                    onRetryLoad = {
                        detailRouteState.commentsReloadToken.intValue =
                            detailRouteState.commentsReloadToken.intValue + 1
                    },
                    onRefresh = {
                        detailRouteState.commentsReloadToken.intValue =
                            detailRouteState.commentsReloadToken.intValue + 1
                    },
                    onLoginClick = { pushRoute(RippoRoute.Login) },
                    onToggleLike = { detailViewModel.toggleLike() },
                    onToggleFavorite = { detailViewModel.toggleFavorite() },
                    onToggleCommentLike = { comment -> detailViewModel.toggleCommentLike(comment) },
                    onUserClick = { user ->
                        pushRoute(
                            RippoRoute.UserProfile(
                                uid = user.id.takeIf { it.isNotBlank() },
                                screenName = user.screenName,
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
                    onLinkClick = { link ->
                        openRichLink(link, ImageViewerSource.FEED)
                    },
                    onRetweetedPostClick = { origin -> openPostDetail(origin) },
                    isReadLater = route.post.id in readLaterIds,
                    onToggleReadLater = { toggleReadLater(detailState.post) },
                    onQuickRepost = { post ->
                        scope.launch {
                            val ok = runCatching {
                                container?.weiboActionApi?.repostStatus(post.id, text = "")
                            }.getOrNull() != null
                            Toast.makeText(
                                context,
                                if (ok) "已快转" else "快转失败，请稍后重试",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                ),
                showAbsoluteTime = preferences.state.showAbsoluteTime,
                showSourceTail = preferences.state.showSourceTail,
                onLoadLongText = loadLongText,
                commentImageDisplay = commentImageDisplayFromName(preferences.state.displayCommentImages),
                isWifi = isWifi,
                preferTimeSortedSubComments = preferences.state.commentThreadTimeFirst,
                enableTabSwipe = preferences.state.detailTabSwipeEnabled,
                likeFailureToastEnabled = preferences.state.likeFailureToastEnabled,
                quickRepostEnabled = preferences.state.quickRepostEnabled,
                commentThreadDisplay = preferences.state.commentThreadDisplay,
                likeByLongPress = preferences.state.likeByLongPress,
                imageAdaptNightMode = preferences.state.imageAdaptNightMode,
                imageLoadQuality = preferences.state.imageLoadQuality,
                // V5 Wave 6D：卡片评论图标直达评论区；开关进一步决定是否自动聚焦输入框并唤起键盘。
                focusCommentsOnEnter = route.focusComments,
                autoFocusCommentInputOnEnter =
                    route.focusComments && preferences.state.detailCommentFocusOnEnter,
                externalListState = detailRouteState.singleListState,
                externalTabListStates = detailRouteState.tabListStates,
                ipLocationPosition = preferences.state.ipLocationPosition.name,
                showPostNameIcons = preferences.state.showPostNameIcons,
                onOpenEditHistory = { pushRoute(RippoRoute.EditHistory(detailState.post.id)) },
            )
    }
}

@Composable
internal fun EditHistoryRouteBody(
    route: RippoRoute.EditHistory,
    env: RippoRouteScope,
) {
    with(env) {
            var versions by remember(route.postId, container) {
                mutableStateOf<List<PostEditVersion>>(emptyList())
            }
            var isLoading by remember(route.postId, container) { mutableStateOf(true) }
            var errorMessage by remember(route.postId, container) { mutableStateOf<String?>(null) }
            var reloadToken by remember(route.postId, container) { mutableIntStateOf(0) }

            LaunchedEffect(route.postId, container, reloadToken) {
                val api = container?.weiboActionApi
                if (api == null) {
                    isLoading = false
                    errorMessage = "当前环境无法加载编辑记录"
                    return@LaunchedEffect
                }
                isLoading = true
                errorMessage = null
                try {
                    versions = api.fetchEditHistory(route.postId)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    errorMessage = onlineFailureKindOf(error).userMessage
                } finally {
                    isLoading = false
                }
            }

            EditHistoryScreen(
                versions = versions,
                isLoading = isLoading,
                errorMessage = errorMessage,
                onBack = { popRoute() },
                onRetry = { reloadToken += 1 },
            )
    }
}

@Composable
internal fun ComposeRouteBody(
    route: RippoRoute.Compose,
    routeEntryId: Int,
    env: RippoRouteScope,
) {
    with(env) {
            val composeTargetPostId = composeTargetPostIdFor(route.targetPost, route.draft)
            val composeViewModel: ComposeViewModel = viewModel(
                viewModelStoreOwner = routeViewModelOwner(routeEntryId),
                key = "compose",
                factory = remember(route, container) {
                    viewModelFactory {
                        initializer {
                            ComposeViewModel(
                                draftStore = container?.let {
                                    RoomComposeDraftStore(it.draftStore, it.cookieStore, composeTargetPostId)
                                } ?: ComposeDraftStore {},
                                publisher = container?.let {
                                    WeiboComposePublisher(
                                        it.weiboActionApi,
                                        composeTargetPostId,
                                        contentResolver = context.contentResolver,
                                    )
                                } ?: ComposePublisher {},
                                initialState = composeDraftInitialState(route.mode, route.targetPost, route.draft),
                                uploadQualityProvider = {
                                    UploadQuality.fromStoredValue(latestPrefs.state.uploadImageQuality)
                                },
                            )
                        }
                    }
                },
            )
            val composeState by composeViewModel.uiState.collectAsStateWithLifecycle()
            val submitStatus by composeViewModel.submitStatus.collectAsStateWithLifecycle()

            val mediaPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 9),
            ) { uris ->
                uris.forEachIndexed { index, uri ->
                    composeViewModel.addMedia(
                        ComposeMediaItem(
                            id = uri.toString(),
                            label = "图片 ${composeState.selectedMedia.size + index + 1}",
                        )
                    )
                }
            }

            LaunchedEffect(submitStatus) {
                if (submitStatus is ComposeSubmitStatus.Success) {
                    val publishedDraftId = route.draft?.id
                    if (container != null && publishedDraftId != null && publishedDraftId > 0L) {
                        scope.launch {
                            try {
                                container.draftStore.delete(publishedDraftId)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Exception) {
                                // 发布已成功：草稿清理失败不回滚发布，草稿箱 Flow 下次手动删除即可。
                            }
                        }
                    }
                    feedViewModel.refresh()
                    popRoute()
                }
            }

            ComposePostScreen(
                state = composeState,
                callbacks = ComposeCallbacks(
                    onBack = { popRoute() },
                    onTextChange = { composeViewModel.updateText(it) },
                    onAddMediaClick = {
                        mediaPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onRemoveMedia = { composeViewModel.removeMedia(it) },
                    onVisibilityChange = { composeViewModel.setVisibility(it) },
                    onAlsoCommentChange = { composeViewModel.setAlsoComment(it) },
                    onAlsoRepostChange = { composeViewModel.setAlsoRepost(it) },
                    onPublish = { _, _ -> composeViewModel.submit() },
                ),
                submitErrorMessage = (submitStatus as? ComposeSubmitStatus.Failed)?.message,
            )
    }
}
