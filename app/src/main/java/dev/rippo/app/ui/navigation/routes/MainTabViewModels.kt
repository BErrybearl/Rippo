package dev.rippo.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.rippo.app.core.di.RippoContainer
import dev.rippo.app.core.model.FeedRepository
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.data.local.prefs.RippoPreferences
import dev.rippo.app.data.repo.FeedRepository as DomainFeedRepository
import dev.rippo.app.data.repo.PostFilterEvaluator
import dev.rippo.app.domain.filter.ContentFilterEngine
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import dev.rippo.app.ui.viewmodel.FeedViewModel
import dev.rippo.app.ui.viewmodel.FilterViewModel
import dev.rippo.app.ui.viewmodel.InMemoryMessageLocalStore
import dev.rippo.app.ui.viewmodel.SharedPreferencesMessageLocalStore
import dev.rippo.app.ui.viewmodel.MessageViewModel
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import dev.rippo.app.ui.viewmodel.SessionValidityOutcome
import dev.rippo.app.ui.viewmodel.resolveHomeTimelineCount
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

private val DEFAULT_RIPPO_PREFERENCES = RippoPreferences()

/** R3-5：五个主 Tab ViewModel，统一通过 `viewModel()` 挂到 ComponentActivity 的 ViewModelStoreOwner。 */
internal class MainTabViewModels(
    val feed: FeedViewModel,
    val discover: DiscoverViewModel,
    val message: MessageViewModel,
    val profile: ProfileViewModel,
    val filter: FilterViewModel,
    val effectivePreferences: RippoPreferences,
)

/**
 * R3-5：跨 Activity 配置变更存活的主 Tab 壳持有者（挂 Activity ViewModelStore）。
 *
 * 被复用的主 Tab ViewModel 工厂闭包只捕获本 holder，不捕获旧的组合对象：
 * - 每次组合把最新 preferences 与 MainActivity 回调写入 holder，重建后新组合立即覆盖；
 * - 若重建首帧在 DataStore 尚未发射时传入默认占位值，则保留已水合的偏好，避免覆盖真实用户设置；
 * - 偏好/过滤持久化使用 holder 的 viewModelScope（Activity 生命周期），不会随旧组合取消。
 */
internal class MainTabShellHolder : ViewModel() {
    var preferences: RippoPreferences = RippoPreferences()
    var hasHydratedPreferences: Boolean = false
    var onThemeChange: (UiThemeMode) -> Unit = {}
    var onDensityChange: (UiDensityMode) -> Unit = {}
    var onVisibleTabsChange: (List<UiBottomTab>) -> Unit = {}
}

/**
 * R3-5：主 Tab 5 个 ViewModel 的标准生命周期接线（替代原先 `remember { XxxViewModel(...) }`）。
 *
 * - `viewModel(key = …, factory = …)` 把实例挂到 `ComponentActivity`：重组/切 Tab 不重建，
 *   配置变更（Activity 重建）由 Activity 的 ViewModelStore 保留；宿主真正销毁时自动 onCleared + 取消 viewModelScope；
 * - 工厂保留原 `container` 依赖与无容器（预览/测试）回退分支，且只在首次创建时执行一次；
 * - 每个工厂/键都带上 container/repository 的身份，避免不同测试环境/容器在同一 Activity 内误复用。
 */
@Composable
internal fun rememberMainTabViewModels(
    container: RippoContainer?,
    repository: FeedRepository,
    preferences: RippoPreferences,
    onThemeChange: (UiThemeMode) -> Unit,
    onDensityChange: (UiDensityMode) -> Unit,
    onVisibleTabsChange: (List<UiBottomTab>) -> Unit,
): MainTabViewModels {
    val containerKey = System.identityHashCode(container)
    // R3-5：生产容器（Application 级）稳定；默认 repository 仅用于 container==null 的测试/预览兜底，
    // 不能进入生产 VM key，否则 Activity 配置变更重建时 remember 出的新默认实例会导致 VM 重建/旧键残留。
    val fallbackRepository = if (container == null) repository else null
    val fallbackRepositoryKey = fallbackRepository?.let { System.identityHashCode(it) } ?: 0
    val holder: MainTabShellHolder = viewModel(
        key = "rippo_main_shell_holder_${containerKey}_$fallbackRepositoryKey",
        factory = remember {
            viewModelFactory { initializer { MainTabShellHolder() } }
        },
    )
    // R3-5：Activity 重建首帧在 DataStore 尚未完成发射时，MainActivity 会传默认占位 RippoPreferences()。
    // 当容器存在且 holder 已经水合过真实偏好时，若仓库流尚未确认当前值为默认（null 或非默认），
    // 则保留 holder 中存活的用户偏好；真正的 resetToDefaults() 会由仓库流显式发射默认 RippoPreferences()。
    val repoPreferencesFlow = remember(container) {
        container?.preferencesRepository?.preferencesFlow ?: emptyFlow()
    }
    val repoPreferences by repoPreferencesFlow.collectAsStateWithLifecycle(initialValue = null)
    val isPlaceholderDefault = container != null &&
        holder.hasHydratedPreferences &&
        preferences == DEFAULT_RIPPO_PREFERENCES &&
        repoPreferences != DEFAULT_RIPPO_PREFERENCES
    val effectivePreferences = if (isPlaceholderDefault) holder.preferences else preferences
    holder.preferences = effectivePreferences
    if (preferences != DEFAULT_RIPPO_PREFERENCES || repoPreferences != null) {
        holder.hasHydratedPreferences = true
    }
    holder.onThemeChange = onThemeChange
    holder.onDensityChange = onDensityChange
    holder.onVisibleTabsChange = onVisibleTabsChange

    // 首页单一数据源：FeedViewModel 独占刷新入口。无容器（预览/测试）时用内存版
    // TimelineRemoteSource 适配旧的 FeedRepository，保证同一条 FeedScreen 接线仍可工作。
    val feedFactory = remember(container, fallbackRepository) {
        viewModelFactory {
            initializer {
                FeedViewModel(
                    repository = container?.feedRepository ?: DomainFeedRepository(
                        remoteSource = SampleTimelineRemoteSource(fallbackRepository ?: repository),
                        filterEvaluator = object : PostFilterEvaluator {
                            override fun shouldHide(post: RippoPost, config: FilterConfig): Boolean =
                                ContentFilterEngine(
                                    config,
                                    showRecentlyLiked = holder.preferences.state.showRecentlyLiked,
                                ).shouldHidePost(post)
                        },
                        readPositionStore = InMemoryReadPositionStore(),
                    ),
                    // 首刷门禁：与 MainActivity 冷启统一走 refreshSessionHeartbeat（未登录直接返回
                    // null、不空发请求；force=false 命中 8 分钟缓存即返回，心跳内部单飞互斥）。
                    // 无容器预览/测试时跳过。
                    sessionReadyGate = {
                        container?.refreshSessionHeartbeat(force = false)
                    },
                    // §W5E-3「首页加载微博时的条数」：每次拉流时读当前偏好（AUTO / 20 / 30 / 50）。
                    timelineCountProvider = {
                        resolveHomeTimelineCount(holder.preferences.state.homeTimelineCount)
                    },
                    autoRefreshOnLaunchProvider = {
                        holder.preferences.state.autoRefreshOnLaunch
                    },
                    autoRefreshOnGroupSwitchProvider = {
                        holder.preferences.state.autoRefreshOnGroupSwitch
                    },
                )
            }
        }
    }
    val feedViewModel: FeedViewModel = viewModel(
        key = "rippo_main_feed_${containerKey}_$fallbackRepositoryKey",
        factory = feedFactory,
    )

    val discoverFactory = remember(container) {
        viewModelFactory {
            initializer {
                DiscoverViewModel(
                    dataSource = if (container != null) {
                        WeiboDiscoverDataSource(container.weiboActionApi, container.cookieStore)
                    } else {
                        FallbackDiscoverDataSource()
                    },
                    initialHideHotBlock = holder.preferences.state.hideHotBlock,
                    initialRecordHotSearchHistory = holder.preferences.state.recordHotSearchHistory,
                    initialHotSearchHistory = holder.preferences.state.hotSearchHistory,
                )
            }
        }
    }
    val discoverViewModel: DiscoverViewModel = viewModel(
        key = "rippo_main_discover_$containerKey",
        factory = discoverFactory,
    )

    val messageFactory = remember(container) {
        viewModelFactory {
            initializer {
                MessageViewModel(
                    dataSource = if (container != null) {
                        WeiboMessageDataSource(container.weiboActionApi, container.cookieStore)
                    } else {
                        FallbackMessageDataSource()
                    },
                    localStore = if (container != null) {
                        SharedPreferencesMessageLocalStore(container.appContext)
                    } else {
                        InMemoryMessageLocalStore()
                    },
                )
            }
        }
    }
    val messageViewModel: MessageViewModel = viewModel(
        key = "rippo_main_message_$containerKey",
        factory = messageFactory,
    )

    val profileViewModelHolder = remember { arrayOfNulls<ProfileViewModel>(1) }
    val profileFactory = remember(container) {
        viewModelFactory {
            initializer {
                // Wave 6B：当前登录态有效性检查映射。无会话 → 未登录；心跳成功 → 在线；
                // 仅 NEED_LOGIN 判过期；网络/风控/服务异常等一律 FAILED（不据此自动登出）。
                val sessionValidityChecker: (suspend () -> SessionValidityOutcome)? = container?.let { activeContainer ->
                    val checker: suspend () -> SessionValidityOutcome = {
                        sessionValidityOutcomeFromHeartbeat(
                            activeContainer.refreshSessionHeartbeat(force = true)
                        )
                    }
                    checker
                }
                ProfileViewModel(
                    dataSource = if (container != null) {
                        RoomProfileDataSource(
                            accountRegistry = container.accountRegistry,
                            cookieStore = container.cookieStore,
                            profileFetcher = container.weiboActionApi::fetchUserProfile,
                            userPostsFetcher = { uid -> container.weiboActionApi.fetchUserPosts(uid) },
                            albumMediaFetcher = { uid -> container.weiboActionApi.fetchUserAlbumMedia(uid) },
                            favoritesFetcher = { container.weiboActionApi.fetchFavorites(page = 1) },
                            favoritesPageFetcher = { container.weiboActionApi.fetchFavoritesPage(page = 1) },
                            likesFetcher = { uid -> container.weiboActionApi.fetchLikedPosts(uid, page = 1) },
                        )
                    } else {
                        FallbackProfileDataSource()
                    },
                    localStore = if (container != null) {
                        RoomProfileLocalStore(container.readLaterStore, container.browseHistoryStore)
                    } else {
                        FallbackProfileLocalStore()
                    },
                    onAccountSwitched = {
                        runAfterAccountSwitched(
                            refreshHeartbeat = {
                                container?.refreshSessionHeartbeat(force = true)
                            },
                            onFeedRefresh = { feedViewModel.reloadAfterLogin() },
                            onProfileRefresh = { profileViewModelHolder[0]?.refresh() },
                            onDiscoverRefresh = { discoverViewModel.refresh() },
                            onMessageRefresh = { messageViewModel.refresh() },
                        )
                    },
                    // 移除账号后只刷新依赖账号的流、发现、消息；不回调 Profile 自身 refresh，避免循环。
                    onAccountRemoved = { _ ->
                        runAfterAccountRemoved(
                            onFeedRefresh = { feedViewModel.reloadAfterLogin() },
                            onDiscoverRefresh = { discoverViewModel.refresh() },
                            onMessageRefresh = { messageViewModel.refresh() },
                        )
                    },
                    sessionValidityChecker = sessionValidityChecker,
                )
            }
        }
    }
    val profileViewModel: ProfileViewModel = viewModel(
        key = "rippo_main_profile_${containerKey}_$fallbackRepositoryKey",
        factory = profileFactory,
    )
    profileViewModelHolder[0] = profileViewModel

    val filterFactory = remember(container, fallbackRepository) {
        viewModelFactory {
            initializer {
                FilterViewModel(
                    initialPreferences = holder.preferences.state,
                    backupCoordinator = container?.backupCoordinator ?: dev.rippo.app.data.repo.FilterBackupCoordinator(),
                    onPreferencesChanged = { newPrefs ->
                        holder.onThemeChange(newPrefs.themeMode.toUiThemeMode())
                        holder.onDensityChange(newPrefs.densityMode.toUiDensityMode())
                        holder.onVisibleTabsChange(newPrefs.visibleTabs.map { it.toUiBottomTab() })
                        if (container != null) {
                            holder.viewModelScope.launch {
                                container.preferencesRepository.applyState(newPrefs)
                            }
                        }
                    },
                    onFilterConfigChanged = { newConfig ->
                        feedViewModel.updateFilterConfig(newConfig)
                        discoverViewModel.setHideHotSearch(newConfig.hideHotSearch)
                        if (container != null) {
                            holder.viewModelScope.launch {
                                container.filterConfigStore.replaceAll(newConfig)
                            }
                        }
                    },
                )
            }
        }
    }
    val filterViewModel: FilterViewModel = viewModel(
        key = "rippo_main_filter_${containerKey}_$fallbackRepositoryKey",
        factory = filterFactory,
    )

    return MainTabViewModels(
        feed = feedViewModel,
        discover = discoverViewModel,
        message = messageViewModel,
        profile = profileViewModel,
        filter = filterViewModel,
        effectivePreferences = effectivePreferences,
    )
}
