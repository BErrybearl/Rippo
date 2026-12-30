package dev.rippo.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.rippo.app.core.theme.rippoAccentPaletteByName
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.settings.BasicSettingsScreen
import dev.rippo.app.ui.settings.BasicSettingsUiState
import dev.rippo.app.ui.settings.PredictiveBackMode
import dev.rippo.app.ui.settings.ReadingHabitsScreen
import dev.rippo.app.ui.settings.ReadingHabitsUiState
import dev.rippo.app.ui.settings.RippoNightBackground
import dev.rippo.app.ui.settings.ThemeStyleScreen
import dev.rippo.app.ui.settings.ThemeStyleScreenState
import kotlinx.coroutines.launch

/**
 * R3-5：主题风格 / 基本设置 / 阅读习惯子页（原 RippoMainShell 内的局部 @Composable，拆出为同包顶层函数）。
 * state 由偏好映射、回调写回容器仓库；全部依赖经 RippoRouteScope 传入。
 */
@Composable
internal fun ThemeStyleRouteBody(env: RippoRouteScope) {
    with(env) {
        ThemeStyleScreen(
            state = ThemeStyleScreenState(
                accentPalette = rippoAccentPaletteByName(preferences.state.themeAccentPalette),
                normalAccentFollowsTheme = preferences.state.normalAccentFollowsTheme,
                normalTitleBarFollowsTheme = preferences.state.normalTitleBarFollowsTheme,
                nightBackground = RippoNightBackground.fromId(preferences.state.nightBackground),
                autoNightEnabled = preferences.state.autoNightEnabled,
                nightStartMinute = preferences.state.nightStartMinute,
                nightEndMinute = preferences.state.nightEndMinute,
            ),
            themeMode = preferences.state.themeMode,
            onThemeModeChange = { mode ->
                onThemeChange(mode.toUiThemeMode())
                if (container != null) {
                    scope.launch {
                        container.preferencesRepository.setThemeMode(mode)
                        container.preferencesRepository.setNightModeFollowSystem(mode == ThemeMode.SYSTEM)
                    }
                }
            },
            onAccentPaletteSelect = { palette ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setThemeAccentPalette(palette.id) }
                }
            },
            onNormalAccentFollowsThemeChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setNormalAccentFollowsTheme(enabled) }
                }
            },
            onNormalTitleBarFollowsThemeChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setNormalTitleBarFollowsTheme(enabled) }
                }
            },
            onNightBackgroundChange = { background ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setNightBackground(background.id) }
                }
            },
            onAutoNightEnabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setAutoNightEnabled(enabled) }
                }
            },
            onNightStartChange = { minute ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setNightStartMinute(minute) }
                }
            },
            onNightEndChange = { minute ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setNightEndMinute(minute) }
                }
            },
            onBack = { popRoute() },
        )
    }
}

@Composable
internal fun BasicSettingsRouteBody(env: RippoRouteScope) {
    with(env) {
        BasicSettingsScreen(
            state = BasicSettingsUiState(
                predictiveBackMode = when {
                    !preferences.state.predictiveBackEnabled ||
                        preferences.state.predictiveBackDirection.equals("DISABLED", ignoreCase = true) ->
                        PredictiveBackMode.DISABLED
                    preferences.state.predictiveBackDirection == "BOTH" -> PredictiveBackMode.BOTH
                    else -> PredictiveBackMode.RIGHT
                },
                preventDuplicateImageSave = preferences.state.preventDuplicateImageSave,
                clickImageToReturn = preferences.state.clickImageToReturn,
                dragImageToReturn = preferences.state.dragImageToReturn,
                homeBackExitDirectly = preferences.state.homeBackExitDirectly,
                imageSavePath = preferences.state.imageSavePath,
                videoSavePath = preferences.state.videoSavePath,
                useInAppBrowser = preferences.state.useInAppBrowser,
                useCustomTabs = preferences.state.useCustomTabs,
                forceInAppBrowserNightMode = preferences.state.forceInAppBrowserNightMode,
                optimizeInAppBrowserShortLinks = preferences.state.optimizeInAppBrowserShortLinks,
            ),
            onBack = { popRoute() },
            onPredictiveBackModeChange = { mode ->
                if (container != null) {
                    scope.launch {
                        when (mode) {
                            PredictiveBackMode.DISABLED -> {
                                container.preferencesRepository.setPredictiveBackEnabled(false)
                                container.preferencesRepository.setPredictiveBackDirection("DISABLED")
                            }

                            PredictiveBackMode.RIGHT -> {
                                container.preferencesRepository.setPredictiveBackEnabled(true)
                                container.preferencesRepository.setPredictiveBackDirection("RIGHT")
                            }

                            PredictiveBackMode.BOTH -> {
                                container.preferencesRepository.setPredictiveBackEnabled(true)
                                container.preferencesRepository.setPredictiveBackDirection("BOTH")
                            }
                        }
                    }
                }
            },
            onPreventDuplicateImageSaveChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setPreventDuplicateImageSave(enabled) }
                }
            },
            onClickImageToReturnChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setClickImageToReturn(enabled) }
                }
            },
            onDragImageToReturnChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setDragImageToReturn(enabled) }
                }
            },
            onHomeBackExitDirectlyChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setHomeBackExitDirectly(enabled) }
                }
            },
            onImageSavePathChange = { path ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setImageSavePath(path) }
                }
            },
            onVideoSavePathChange = { path ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setVideoSavePath(path) }
                }
            },
            onUseInAppBrowserChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setUseInAppBrowser(enabled) }
                }
            },
            onUseCustomTabsChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setUseCustomTabs(enabled) }
                }
            },
            onForceInAppBrowserNightModeChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setForceInAppBrowserNightMode(enabled) }
                }
            },
            onOptimizeInAppBrowserShortLinksChange = { enabled ->
                if (container != null) {
                    scope.launch {
                        container.preferencesRepository.setOptimizeInAppBrowserShortLinks(enabled)
                    }
                }
            },
        )
    }
}

@Composable
internal fun ReadingHabitsRouteBody(env: RippoRouteScope) {
    with(env) {
        ReadingHabitsScreen(
            state = ReadingHabitsUiState(
                imageAdaptNightMode = preferences.state.imageAdaptNightMode,
                likeByLongPress = preferences.state.likeByLongPress,
                showRecentlyLiked = preferences.state.showRecentlyLiked,
                autoRefreshOnLaunch = preferences.state.autoRefreshOnLaunch,
                autoRefreshOnGroupSwitch = preferences.state.autoRefreshOnGroupSwitch,
                commentThreadDisplay = preferences.state.commentThreadDisplay,
                hapticFeedbackEnabled = preferences.state.hapticFeedbackEnabled,
                likeFailureToastEnabled = preferences.state.likeFailureToastEnabled,
                commentThreadTimeFirst = preferences.state.commentThreadTimeFirst,
                detailTabSwipeEnabled = preferences.state.detailTabSwipeEnabled,
                detailCommentFocusOnEnter = preferences.state.detailCommentFocusOnEnter,
                quickRepostEnabled = preferences.state.quickRepostEnabled,
                directMessageEnterToSend = preferences.state.directMessageEnterToSend,
                blockSubscriptionMessages = preferences.state.blockSubscriptionMessages,
                badgeReminderTypes = preferences.state.badgeReminderTypes,
            ),
            onBack = { popRoute() },
            onImageAdaptNightModeChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setImageAdaptNightMode(enabled) }
                }
            },
            onLikeByLongPressChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setLikeByLongPress(enabled) }
                }
            },
            onShowRecentlyLikedChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setShowRecentlyLiked(enabled) }
                }
            },
            onAutoRefreshOnLaunchChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setAutoRefreshOnLaunch(enabled) }
                }
            },
            onAutoRefreshOnGroupSwitchChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setAutoRefreshOnGroupSwitch(enabled) }
                }
            },
            onCommentThreadDisplayChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setCommentThreadDisplay(enabled) }
                }
            },
            onHapticFeedbackEnabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setHapticFeedbackEnabled(enabled) }
                }
            },
            onLikeFailureToastEnabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setLikeFailureToastEnabled(enabled) }
                }
            },
            onCommentThreadTimeFirstChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setCommentThreadTimeFirst(enabled) }
                }
            },
            onDetailTabSwipeEnabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setDetailTabSwipeEnabled(enabled) }
                }
            },
            onDetailCommentFocusOnEnterChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setDetailCommentFocusOnEnter(enabled) }
                }
            },
            onQuickRepostEnabledChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setQuickRepostEnabled(enabled) }
                }
            },
            onDirectMessageEnterToSendChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setDirectMessageEnterToSend(enabled) }
                }
            },
            onBlockSubscriptionMessagesChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setBlockSubscriptionMessages(enabled) }
                }
            },
            onBadgeReminderTypesChange = { types ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setBadgeReminderTypes(types) }
                }
            },
            recordHotSearchHistory = preferences.state.recordHotSearchHistory,
            onRecordHotSearchHistoryChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setRecordHotSearchHistory(enabled) }
                }
            },
            previewHotComments = preferences.state.previewHotComments,
            onPreviewHotCommentsChange = { enabled ->
                if (container != null) {
                    scope.launch { container.preferencesRepository.setPreviewHotComments(enabled) }
                }
            },
        )
    }
}
