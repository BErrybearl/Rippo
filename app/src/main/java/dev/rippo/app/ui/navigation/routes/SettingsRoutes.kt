package dev.rippo.app.ui.navigation

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.rippo.app.BuildConfig
import dev.rippo.app.data.local.SessionSnapshot
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.media.VideoQuality
import dev.rippo.app.ui.message.MessageCategory
import dev.rippo.app.ui.message.MessageCategoryScreen
import dev.rippo.app.ui.profile.AccountSummary
import dev.rippo.app.ui.settings.AccountSettingsScreen
import dev.rippo.app.ui.settings.AppearanceSettingsScreen
import dev.rippo.app.ui.settings.FilterCenterScreen
import dev.rippo.app.ui.settings.HomeTabReselectAction
import dev.rippo.app.ui.settings.MediaAndDataSettingsScreen
import dev.rippo.app.ui.settings.NavigationSettingsScreen
import dev.rippo.app.ui.settings.SettingsCategory
import dev.rippo.app.ui.settings.SettingsHomeScreen
import dev.rippo.app.ui.viewmodel.FilterViewModel
import dev.rippo.app.ui.viewmodel.ProfileViewModel
import kotlinx.coroutines.launch

/**
 * R3-5：设置中心首页 / 设置分类二级页 / 消息分类路由内容（从 RippoNavGraph.kt 拆出）。
 * 主题风格、基本设置、阅读习惯子页在 SettingsSubPages.kt。
 */
@Composable
internal fun SettingsHomeRouteBody(env: RippoRouteScope) {
    with(env) {
            val activeRulesCount = filterState.filterConfig.keywords.count { it.enabled } +
                filterState.filterConfig.mutedUsers.count { it.enabled } +
                filterState.filterConfig.mutedTopics.size +
                filterState.filterConfig.mutedSources.size
            SettingsHomeScreen(
                onBack = { popRoute() },
                onSelectCategory = { category ->
                    pushRoute(RippoRoute.SettingsSection(category))
                },
                accountSummary = if (sessionSnapshot.hasValidSession) {
                    "已登录 ${profileState.currentUser.screenName} · 本机加密隔离保存"
                } else {
                    "未登录 · 凭据仅保存于本地加密存储"
                },
                filterSummary = "已配置 $activeRulesCount 条屏蔽规则",
                cacheSizeText = cacheSizeText,
                preferences = preferences.state,
                versionName = "v${BuildConfig.VERSION_NAME}",
                onOpenThemeStyle = { pushRoute(RippoRoute.ThemeStyle) },
            )
    }
}

@Composable
internal fun SettingsSectionRouteBody(
    route: RippoRoute.SettingsSection,
    env: RippoRouteScope,
) {
    with(env) {
            when (route.category) {
                SettingsCategory.ACCOUNT -> {
                    AccountSettingsScreen(
                        accounts = profileAccountsToSettingsItems(profileState.accounts),
                        onOpenLogin = { pushRoute(RippoRoute.Login) },
                        onImportCookie = { pushRoute(RippoRoute.Login) },
                        onSwitchAccount = { uid -> profileViewModel.switchAccount(uid) },
                        onRemoveAccount = { uid -> profileViewModel.removeAccount(uid) },
                        onReauthAccount = { _ -> pushRoute(RippoRoute.Login) },
                        onLogoutCurrent = {
                            profileState.currentUser.id
                                .takeIf { it.isNotBlank() }
                                ?.let { profileViewModel.removeAccount(it) }
                        },
                        onRefreshProfile = { profileViewModel.refresh() },
                        onClearAllCache = {
                            scope.launch {
                                clearAppCacheDir(context)
                                cacheSizeText = computeCacheSizeLabel(context)
                            }
                        },
                        cacheSizeText = cacheSizeText,
                        sessionValidity = profileSessionValidity,
                        onCheckSessionValidity = { profileViewModel.checkSessionValidity() },
                        removingAccountUid = profileRemovingAccountUid,
                        errorMessage = profileErrorMessage,
                        onDismissError = { profileViewModel.clearError() },
                        onBack = { popRoute() },
                    )
                }

                SettingsCategory.BASIC -> BasicSettingsRouteBody(env)

                SettingsCategory.READING -> ReadingHabitsRouteBody(env)

                SettingsCategory.APPEARANCE -> {
                    AppearanceSettingsScreen(
                        preferences = preferences.state.copy(
                            themeMode = themeMode.toDomainThemeMode(),
                            densityMode = densityMode.toDomainDensityMode(),
                        ),
                        ipLocationPosition = preferences.state.ipLocationPosition,
                        onIpLocationPositionChange = { position ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setIpLocationPosition(position)
                                }
                            }
                        },
                        onThemeModeChange = { mode ->
                            onThemeChange(mode.toUiThemeMode())
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setThemeMode(mode) }
                            }
                        },
                        onDensityModeChange = { mode ->
                            onDensityChange(mode.toUiDensityMode())
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDensityMode(mode) }
                            }
                        },
                        onFontScaleChange = { scale ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setFontScale(scale) }
                            }
                        },
                        onLineHeightChange = { multiplier ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setLineHeightMultiplier(multiplier)
                                }
                            }
                        },
                        onShowAbsoluteTimeChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setShowAbsoluteTime(enabled) }
                            }
                        },
                        onShowSourceTailChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setShowSourceTail(enabled) }
                            }
                        },
                        onPostCardStyleChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPostCardStyle(enabled) }
                            }
                        },
                        onShowPostActionButtonsChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setShowPostActionButtons(enabled)
                                }
                            }
                        },
                        onShowPostFavoriteButtonChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setShowPostFavoriteButton(enabled)
                                }
                            }
                        },
                        onShowPostNameIconsChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setShowPostNameIcons(enabled) }
                            }
                        },
                        onOpenThemeStyle = { pushRoute(RippoRoute.ThemeStyle) },
                        onPostAvatarStyleChange = { style ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPostAvatarStyle(style) }
                            }
                        },
                        onPostLeftIndentChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPostLeftIndent(enabled) }
                            }
                        },
                        onPostNameBoldChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPostNameBold(enabled) }
                            }
                        },
                        onPostNameFollowsThemeChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPostNameFollowsTheme(enabled) }
                            }
                        },
                        onShowRemarkWithNameChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setShowRemarkWithName(enabled) }
                            }
                        },
                        onCardStyleDividerChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setCardStyleDivider(enabled) }
                            }
                        },
                        onBack = { popRoute() },
                    )
                }

                SettingsCategory.NAVIGATION -> {
                    NavigationSettingsScreen(
                        preferences = preferences.state.copy(
                            visibleTabs = visibleTabs.map { it.toDomainBottomTab() },
                        ),
                        onVisibleTabsChange = { tabs ->
                            onVisibleTabsChange(tabs.map { it.toUiBottomTab() })
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setVisibleTabs(tabs) }
                            }
                        },
                        onStartupTabChange = { tab ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setStartupTab(tab) }
                            }
                        },
                        onDoubleTapHomeRefreshChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setDoubleTapHomeRefresh(enabled)
                                }
                            }
                        },
                        onBottomBarIconOnlyChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setBottomBarIconOnly(enabled)
                                }
                            }
                        },
                        onNavBarModeChange = { mode ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setNavBarMode(mode) }
                            }
                        },
                        onHideNavBarOnScrollChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setHideNavBarOnScroll(enabled)
                                }
                            }
                        },
                        onKeepTitleOnScrollChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setKeepTitleOnScroll(enabled)
                                }
                            }
                        },
                        onHomeFabModeChange = { mode ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setHomeFabMode(mode) }
                            }
                        },
                        onHideHotBlockChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setHideHotBlock(enabled) }
                            }
                        },
                        onHideHotSearchBlockChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setHideHotSearchBlock(enabled)
                                }
                            }
                        },
                        onBottomTabShowDiscoverChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setBottomTabShowDiscover(enabled)
                                }
                            }
                        },
                        onBottomTabShowProfileChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setBottomTabShowProfile(enabled)
                                }
                            }
                        },
                        onDrawerFromLeftChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDrawerFromLeft(enabled) }
                            }
                        },
                        onFabLeftChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setFabLeft(enabled) }
                            }
                        },
                        onDrawerCoverStyleChange = { style ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDrawerCoverStyle(style) }
                            }
                        },
                        onHideFrequentVisitsChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setHideFrequentVisits(enabled) }
                            }
                        },
                        onOpenDrawerMenuCustomize = { pushRoute(RippoRoute.DrawerMenuCustomize) },
                        dualCapsuleTopBar = preferences.state.dualCapsuleTopBar,
                        onDualCapsuleTopBarChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDualCapsuleTopBar(enabled) }
                            }
                        },
                        immersiveStatusBar = preferences.state.immersiveStatusBar,
                        onImmersiveStatusBarChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setImmersiveStatusBar(enabled) }
                            }
                        },
                        navBarFollowThemeColor = preferences.state.navBarFollowThemeColor,
                        onNavBarFollowThemeColorChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setNavBarFollowThemeColor(enabled) }
                            }
                        },
                        fastScrollEnabled = preferences.state.fastScrollEnabled,
                        onFastScrollEnabledChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setFastScrollEnabled(enabled) }
                            }
                        },
                        pipCloseButtonOnLeft = preferences.state.pipCloseButtonOnLeft,
                        onPipCloseButtonOnLeftChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPipCloseButtonOnLeft(enabled) }
                            }
                        },
                        hideShareFriendList = preferences.state.hideShareFriendList,
                        onHideShareFriendListChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setHideShareFriendList(enabled) }
                            }
                        },
                        homeTabReselectAction = if (preferences.state.homeTabReselectAction == "REFRESH") {
                            HomeTabReselectAction.REFRESH
                        } else {
                            HomeTabReselectAction.SCROLL_TO_TOP
                        },
                        onHomeTabReselectActionChange = { action ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setHomeTabReselectAction(action.name) }
                            }
                        },
                        onBack = { popRoute() },
                    )
                }

                SettingsCategory.FILTER -> {
                    FilterCenterScreen(
                        filterConfig = filterState.filterConfig,
                        onHideAdsChange = { filterViewModel.setHideAds(it) },
                        onHideHotSearchChange = { filterViewModel.setHideHotSearch(it) },
                        onHideRecommendationsChange = { filterViewModel.setHideRecommendations(it) },
                        onAddKeyword = { filterViewModel.addKeyword(it) },
                        onToggleKeyword = { text, enabled -> filterViewModel.toggleKeyword(text, enabled) },
                        onRemoveKeyword = { filterViewModel.removeKeyword(it) },
                        onAddMutedUser = { filterViewModel.addMutedUser(it) },
                        onToggleMutedUser = { uid, enabled -> filterViewModel.toggleMutedUser(uid, enabled) },
                        onRemoveMutedUser = { filterViewModel.removeMutedUser(it) },
                        onAddMutedTopic = { filterViewModel.addMutedTopic(it) },
                        onRemoveMutedTopic = { filterViewModel.removeMutedTopic(it) },
                        onAddMutedSource = { filterViewModel.addMutedSource(it) },
                        onRemoveMutedSource = { filterViewModel.removeMutedSource(it) },
                        onExportJson = {
                            backupDialogInitialJson = filterViewModel.exportJson()
                            showBackupDialog = true
                        },
                        onImportJson = {
                            backupDialogInitialJson = null
                            showBackupDialog = true
                        },
                        onOpenPrivacyUrl = { _, url ->
                            pushRoute(RippoRoute.InAppBrowser(url))
                        },
                        onBack = { popRoute() },
                    )
                }

                SettingsCategory.MEDIA,
                SettingsCategory.DATA_CACHE,
                SettingsCategory.ABOUT,
                -> {
                    MediaAndDataSettingsScreen(
                        preferences = preferences.state,
                        onUnwatermarkedOriginalSaveChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setUnwatermarkedOriginalSave(enabled)
                                }
                            }
                        },
                        onAutoPlayLivePhotoChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setAutoPlayLivePhoto(enabled)
                                }
                            }
                        },
                        onDefaultVideoSpeedChange = { speed ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setDefaultVideoSpeed(speed)
                                }
                            }
                        },
                        onPreloadEnabledChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setPreloadEnabled(enabled) }
                            }
                        },
                        onPreloadThresholdChange = { threshold ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setPreloadThreshold(threshold)
                                }
                            }
                        },
                        onAutoPlayMediaModeChange = { mode ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setAutoPlayMediaMode(mode) }
                            }
                        },
                        onImageLoadQualityChange = { quality ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setImageLoadQuality(quality) }
                            }
                        },
                        onLongPressVideoSpeedChange = { speed ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setLongPressVideoSpeed(speed)
                                }
                            }
                        },
                        onHomeTimelineCountChange = { count ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setHomeTimelineCount(count)
                                }
                            }
                        },
                        onDisplayCommentImagesChange = { display ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setDisplayCommentImages(display)
                                }
                            }
                        },
                        onUploadImageQualityChange = { quality ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setUploadImageQuality(quality)
                                }
                            }
                        },
                        onImproveLargeImageQualityChange = { enabled ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setImproveLargeImageQuality(enabled)
                                }
                            }
                        },
                        onOpenChangelog = { pushRoute(RippoRoute.Changelog) },
                        onHistoryRetentionDaysChange = { days ->
                            if (container != null) {
                                scope.launch {
                                    container.preferencesRepository.setHistoryRetentionDays(days)
                                    if (days > 0) {
                                        container.browseHistoryStore.pruneExpired(days)
                                    }
                                }
                            }
                        },
                        onClearCache = {
                            scope.launch {
                                clearAppCacheDir(context)
                                cacheSizeText = computeCacheSizeLabel(context)
                            }
                        },
                        onExportDiagnosticLog = {
                            diagnosticSummary = buildRedactedDiagnosticSummary(
                                preferences = preferences,
                                filterConfig = filterState.filterConfig,
                                hasValidSession = currentSessionSnapshot().hasValidSession,
                                cacheSizeText = cacheSizeText,
                            )
                        },
                        onBack = { popRoute() },
                        defaultVideoQualityLabel = defaultVideoQuality.label,
                        onDefaultVideoQualityChange = { name ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDefaultVideoQuality(name) }
                            } else {
                                localVideoQuality = videoQualityFromName(name)
                            }
                        },
                        onCycleVideoQuality = {
                            val entries = VideoQuality.entries
                            val next = entries[(defaultVideoQuality.ordinal + 1) % entries.size]
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDefaultVideoQuality(next.name) }
                            } else {
                                localVideoQuality = next
                            }
                        },
                        onVideoPlayDefaultFullscreenChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setVideoPlayDefaultFullscreen(enabled) }
                            }
                        },
                        onVideoGestureControlDisabledChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setVideoGestureControlDisabled(enabled) }
                            }
                        },
                        onVideoAutoCloseOnEndChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setVideoAutoCloseOnEnd(enabled) }
                            }
                        },
                        onVideoDoubleTapSeekEnabledChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setVideoDoubleTapSeekEnabled(enabled) }
                            }
                        },
                        onDisableVideoAutoRotateChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setDisableVideoAutoRotate(enabled) }
                            }
                        },
                        onHideMediaTopBarByDefaultChange = { enabled ->
                            if (container != null) {
                                scope.launch { container.preferencesRepository.setHideMediaTopBarByDefault(enabled) }
                            }
                        },
                        cacheSizeText = cacheSizeText,
                        appVersion = BuildConfig.VERSION_NAME,
                        screenTitle = route.category.title,
                        category = route.category,
                    )
                }
            }
    }
}

@Composable
internal fun MessageCategoryRouteBody(
    route: RippoRoute.MessageCategory,
    env: RippoRouteScope,
) {
    with(env) {
            MessageCategoryScreen(
                category = route.category,
                state = messageState,
                callbacks = buildMessageCallbacks(),
                isRefreshing = messageRefreshing,
                showAbsoluteTime = latestPrefs.state.showAbsoluteTime,
                onBack = { popRoute() },
            )
    }
}
