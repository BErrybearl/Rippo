package dev.rippo.app.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Contract for reading and mutating local user preferences.
 */
interface RippoPreferencesRepository {
    val preferencesFlow: Flow<RippoPreferences>

    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setDensityMode(mode: DensityMode)
    suspend fun setFontScale(scale: Float)
    suspend fun setLineHeightMultiplier(multiplier: Float)
    suspend fun setShowAbsoluteTime(enabled: Boolean)
    suspend fun setShowSourceTail(enabled: Boolean)
    suspend fun setVisibleTabs(tabs: List<BottomTab>)
    suspend fun setStartupTab(tab: BottomTab)
    suspend fun setAutoHideTopBar(enabled: Boolean)
    suspend fun setBottomBarIconOnly(enabled: Boolean)
    suspend fun setDoubleTapHomeRefresh(enabled: Boolean)
    suspend fun setUnwatermarkedOriginalSave(enabled: Boolean)
    suspend fun setAutoPlayLivePhoto(enabled: Boolean)
    suspend fun setDefaultVideoSpeed(speed: Float)
    suspend fun setDefaultVideoQuality(quality: String)
    suspend fun setLongPressVideoSpeed(speed: Float)
    suspend fun setVideoDoubleTapSeekEnabled(enabled: Boolean)
    suspend fun setAnimationSpeedScale(scale: Float)
    suspend fun setPredictiveBackEnabled(enabled: Boolean)
    suspend fun setHistoryRetentionDays(days: Int)
    suspend fun setDrawerMenuOrder(order: List<String>)
    suspend fun setDrawerMenuHidden(hidden: List<String>)
    suspend fun setDrawerMenuConfig(order: List<String>, hidden: Set<String>)
    suspend fun setPreventDuplicateImageSave(enabled: Boolean)
    suspend fun setClickImageToReturn(enabled: Boolean)
    suspend fun setDragImageToReturn(enabled: Boolean)
    suspend fun setPredictiveBackDirection(direction: String)
    suspend fun setDefaultNightTheme(theme: String)
    suspend fun setNightModeFollowSystem(enabled: Boolean)
    suspend fun setImageAdaptNightMode(enabled: Boolean)
    suspend fun setLikeByLongPress(enabled: Boolean)
    suspend fun setShowRecentlyLiked(enabled: Boolean)
    suspend fun setAutoRefreshOnLaunch(enabled: Boolean)
    suspend fun setAutoRefreshOnGroupSwitch(enabled: Boolean)
    suspend fun setHomeTabReselectAction(action: String)
    suspend fun setCommentThreadDisplay(enabled: Boolean)
    suspend fun setImageLoadQuality(quality: String)
    suspend fun setThemeAccentPalette(palette: String)
    suspend fun setNormalAccentFollowsTheme(enabled: Boolean)
    suspend fun setNormalTitleBarFollowsTheme(enabled: Boolean)
    suspend fun setNightBackground(background: String)
    suspend fun setAutoNightEnabled(enabled: Boolean)
    suspend fun setNightStartMinute(minute: Int)
    suspend fun setNightEndMinute(minute: Int)
    suspend fun setPostAvatarStyle(style: String)
    suspend fun setPostLeftIndent(enabled: Boolean)
    suspend fun setPostNameBold(enabled: Boolean)
    suspend fun setPostNameFollowsTheme(enabled: Boolean)
    suspend fun setShowRemarkWithName(enabled: Boolean)
    suspend fun setCardStyleDivider(enabled: Boolean)
    suspend fun setVideoPlayDefaultFullscreen(enabled: Boolean)
    suspend fun setVideoGestureControlDisabled(enabled: Boolean)
    suspend fun setVideoAutoCloseOnEnd(enabled: Boolean)
    suspend fun setImageSavePath(path: String)
    suspend fun setVideoSavePath(path: String)
    suspend fun setUseInAppBrowser(enabled: Boolean)
    suspend fun setUseCustomTabs(enabled: Boolean)
    suspend fun setForceInAppBrowserNightMode(enabled: Boolean)
    suspend fun setOptimizeInAppBrowserShortLinks(enabled: Boolean)
    suspend fun setUploadImageQuality(quality: String)
    suspend fun setDisplayCommentImages(display: String)
    suspend fun setCommentThreadTimeFirst(enabled: Boolean)
    suspend fun setHomeBackExitDirectly(enabled: Boolean)
    suspend fun setPreloadEnabled(enabled: Boolean)
    suspend fun setPreloadThreshold(threshold: Int)
    suspend fun setAutoPlayMediaMode(mode: String)
    suspend fun setPostCardStyle(enabled: Boolean)
    suspend fun setShowPostActionButtons(enabled: Boolean)
    suspend fun setShowPostFavoriteButton(enabled: Boolean)
    suspend fun setShowPostNameIcons(enabled: Boolean)
    suspend fun setNavBarMode(mode: String)
    suspend fun setHideNavBarOnScroll(enabled: Boolean)
    suspend fun setKeepTitleOnScroll(enabled: Boolean)
    suspend fun setHomeFabMode(mode: String)
    suspend fun setHideHotBlock(enabled: Boolean)
    suspend fun setHideHotSearchBlock(enabled: Boolean)
    suspend fun setBottomTabShowDiscover(enabled: Boolean)
    suspend fun setBottomTabShowProfile(enabled: Boolean)
    suspend fun setDrawerFromLeft(enabled: Boolean)
    suspend fun setDrawerCoverStyle(style: String)
    suspend fun setFabLeft(enabled: Boolean)
    suspend fun setHideFrequentVisits(enabled: Boolean)
    suspend fun setHomeTimelineCount(count: String)
    suspend fun setImproveLargeImageQuality(enabled: Boolean)
    suspend fun setHapticFeedbackEnabled(enabled: Boolean)
    suspend fun setLikeFailureToastEnabled(enabled: Boolean)
    suspend fun setDetailTabSwipeEnabled(enabled: Boolean)
    suspend fun setQuickRepostEnabled(enabled: Boolean)
    suspend fun setDirectMessageEnterToSend(enabled: Boolean)
    suspend fun setBlockSubscriptionMessages(enabled: Boolean)
    suspend fun setBadgeReminderTypes(types: String)
    suspend fun setRecordHotSearchHistory(enabled: Boolean)
    suspend fun setPreviewHotComments(enabled: Boolean)
    suspend fun setPinnedGroupIds(ids: List<String>)
    suspend fun setHotSearchHistory(history: List<String>)
    suspend fun setIpLocationPosition(position: IpLocationPosition)
    suspend fun setDetailCommentFocusOnEnter(enabled: Boolean)
    suspend fun setDisableVideoAutoRotate(enabled: Boolean)
    suspend fun setHideMediaTopBarByDefault(enabled: Boolean)
    suspend fun setDualCapsuleTopBar(enabled: Boolean)
    suspend fun setImmersiveStatusBar(enabled: Boolean)
    suspend fun setNavBarFollowThemeColor(enabled: Boolean)
    suspend fun setFastScrollEnabled(enabled: Boolean)
    suspend fun setPipCloseButtonOnLeft(enabled: Boolean)
    suspend fun setHideShareFriendList(enabled: Boolean)
    suspend fun applyState(state: RippoPreferencesState)
    suspend fun resetToDefaults()
}

/**
 * DataStore-backed implementation of [RippoPreferencesRepository].
 */
class DataStoreRippoPreferencesRepository(
    private val dataStore: DataStore<Preferences>
) : RippoPreferencesRepository {

    override val preferencesFlow: Flow<RippoPreferences> =
        dataStore.data.map { prefs -> prefs.toRippoPreferences() }

    override suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[RippoPreferenceKeys.THEME_MODE] = mode.name }
    }

    override suspend fun setDensityMode(mode: DensityMode) {
        dataStore.edit { it[RippoPreferenceKeys.DENSITY_MODE] = mode.name }
    }

    override suspend fun setFontScale(scale: Float) {
        dataStore.edit {
            it[RippoPreferenceKeys.FONT_SCALE] = scale.coerceIn(
                RippoPreferenceBounds.MIN_FONT_SCALE,
                RippoPreferenceBounds.MAX_FONT_SCALE
            )
        }
    }

    override suspend fun setLineHeightMultiplier(multiplier: Float) {
        dataStore.edit {
            it[RippoPreferenceKeys.LINE_HEIGHT_MULTIPLIER] = multiplier.coerceIn(
                RippoPreferenceBounds.MIN_LINE_HEIGHT,
                RippoPreferenceBounds.MAX_LINE_HEIGHT
            )
        }
    }

    override suspend fun setShowAbsoluteTime(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.SHOW_ABSOLUTE_TIME] = enabled }
    }

    override suspend fun setShowSourceTail(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.SHOW_SOURCE_TAIL] = enabled }
    }

    override suspend fun setVisibleTabs(tabs: List<BottomTab>) {
        dataStore.edit { it[RippoPreferenceKeys.VISIBLE_TABS] = encodeVisibleTabs(tabs) }
    }

    override suspend fun setStartupTab(tab: BottomTab) {
        dataStore.edit { it[RippoPreferenceKeys.STARTUP_TAB] = tab.name }
    }

    override suspend fun setAutoHideTopBar(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.AUTO_HIDE_TOP_BAR] = enabled }
    }

    override suspend fun setBottomBarIconOnly(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.BOTTOM_BAR_ICON_ONLY] = enabled }
    }

    override suspend fun setDoubleTapHomeRefresh(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.DOUBLE_TAP_HOME_REFRESH] = enabled }
    }

    override suspend fun setUnwatermarkedOriginalSave(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.UNWATERMARKED_ORIGINAL_SAVE] = enabled }
    }

    override suspend fun setAutoPlayLivePhoto(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.AUTO_PLAY_LIVE_PHOTO] = enabled }
    }

    override suspend fun setDefaultVideoSpeed(speed: Float) {
        dataStore.edit {
            it[RippoPreferenceKeys.DEFAULT_VIDEO_SPEED] = speed.coerceIn(
                RippoPreferenceBounds.MIN_VIDEO_SPEED,
                RippoPreferenceBounds.MAX_VIDEO_SPEED
            )
        }
    }

    override suspend fun setDefaultVideoQuality(quality: String) {
        dataStore.edit { it[RippoPreferenceKeys.DEFAULT_VIDEO_QUALITY] = quality }
    }

    override suspend fun setLongPressVideoSpeed(speed: Float) {
        dataStore.edit {
            it[RippoPreferenceKeys.LONG_PRESS_VIDEO_SPEED] = speed.coerceIn(
                RippoPreferenceBounds.MIN_VIDEO_SPEED,
                RippoPreferenceBounds.MAX_VIDEO_SPEED
            )
        }
    }

    override suspend fun setVideoDoubleTapSeekEnabled(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.VIDEO_DOUBLE_TAP_SEEK_ENABLED] = enabled }
    }

    override suspend fun setAnimationSpeedScale(scale: Float) {
        dataStore.edit {
            it[RippoPreferenceKeys.ANIMATION_SPEED_SCALE] = scale.coerceIn(
                RippoPreferenceBounds.MIN_ANIMATION_SPEED_SCALE,
                RippoPreferenceBounds.MAX_ANIMATION_SPEED_SCALE
            )
        }
    }

    override suspend fun setPredictiveBackEnabled(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.PREDICTIVE_BACK_ENABLED] = enabled }
    }

    override suspend fun setHistoryRetentionDays(days: Int) {
        dataStore.edit {
            it[RippoPreferenceKeys.HISTORY_RETENTION_DAYS] = days.coerceAtLeast(
                RippoPreferenceBounds.MIN_HISTORY_RETENTION_DAYS
            )
        }
    }

    override suspend fun setDrawerMenuOrder(order: List<String>) {
        dataStore.edit { it[RippoPreferenceKeys.DRAWER_MENU_ORDER] = encodeCsvList(order) }
    }

    override suspend fun setDrawerMenuHidden(hidden: List<String>) {
        dataStore.edit { it[RippoPreferenceKeys.DRAWER_MENU_HIDDEN] = encodeCsvList(hidden) }
    }

    override suspend fun setDrawerMenuConfig(order: List<String>, hidden: Set<String>) {
        dataStore.edit {
            it[RippoPreferenceKeys.DRAWER_MENU_ORDER] = encodeCsvList(order)
            it[RippoPreferenceKeys.DRAWER_MENU_HIDDEN] = encodeCsvList(hidden.toList())
        }
    }

    override suspend fun setPreventDuplicateImageSave(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.PREVENT_DUPLICATE_IMAGE_SAVE] = enabled }
    }

    override suspend fun setClickImageToReturn(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.CLICK_IMAGE_TO_RETURN] = enabled }
    }

    override suspend fun setDragImageToReturn(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.DRAG_IMAGE_TO_RETURN] = enabled }
    }

    override suspend fun setPredictiveBackDirection(direction: String) {
        dataStore.edit { it[RippoPreferenceKeys.PREDICTIVE_BACK_DIRECTION] = direction }
    }

    override suspend fun setDefaultNightTheme(theme: String) {
        val isAmoled = isAmoledNightPref(theme)
        dataStore.edit {
            it[RippoPreferenceKeys.DEFAULT_NIGHT_THEME] = theme
            it[RippoPreferenceKeys.NIGHT_BACKGROUND] = if (isAmoled) "amoled" else "slate"
        }
    }

    override suspend fun setNightModeFollowSystem(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.NIGHT_MODE_FOLLOW_SYSTEM] = enabled }
    }

    override suspend fun setImageAdaptNightMode(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.IMAGE_ADAPT_NIGHT_MODE] = enabled }
    }

    override suspend fun setLikeByLongPress(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.LIKE_BY_LONG_PRESS] = enabled }
    }

    override suspend fun setShowRecentlyLiked(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.SHOW_RECENTLY_LIKED] = enabled }
    }

    override suspend fun setAutoRefreshOnLaunch(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.AUTO_REFRESH_ON_LAUNCH] = enabled }
    }

    override suspend fun setAutoRefreshOnGroupSwitch(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.AUTO_REFRESH_ON_GROUP_SWITCH] = enabled }
    }

    override suspend fun setHomeTabReselectAction(action: String) {
        dataStore.edit { it[RippoPreferenceKeys.HOME_TAB_RESELECT_ACTION] = action }
    }

    override suspend fun setCommentThreadDisplay(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.COMMENT_THREAD_DISPLAY] = enabled }
    }

    override suspend fun setImageLoadQuality(quality: String) {
        dataStore.edit { it[RippoPreferenceKeys.IMAGE_LOAD_QUALITY] = quality }
    }

    override suspend fun setThemeAccentPalette(palette: String) {
        dataStore.edit { it[RippoPreferenceKeys.THEME_ACCENT_PALETTE] = palette }
    }

    override suspend fun setNormalAccentFollowsTheme(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.NORMAL_ACCENT_FOLLOWS_THEME] = enabled }
    }

    override suspend fun setNormalTitleBarFollowsTheme(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.NORMAL_TITLE_BAR_FOLLOWS_THEME] = enabled }
    }

    override suspend fun setNightBackground(background: String) {
        val isAmoled = isAmoledNightPref(background)
        dataStore.edit {
            it[RippoPreferenceKeys.NIGHT_BACKGROUND] = background
            it[RippoPreferenceKeys.DEFAULT_NIGHT_THEME] = if (isAmoled) "AMOLED_BLACK" else "DARK_SLATE"
        }
    }

    override suspend fun setAutoNightEnabled(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.AUTO_NIGHT_ENABLED] = enabled }
    }

    override suspend fun setNightStartMinute(minute: Int) {
        dataStore.edit { it[RippoPreferenceKeys.NIGHT_START_MINUTE] = minute }
    }

    override suspend fun setNightEndMinute(minute: Int) {
        dataStore.edit { it[RippoPreferenceKeys.NIGHT_END_MINUTE] = minute }
    }

    override suspend fun setPostAvatarStyle(style: String) {
        dataStore.edit { it[RippoPreferenceKeys.POST_AVATAR_STYLE] = style }
    }

    override suspend fun setPostLeftIndent(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.POST_LEFT_INDENT] = enabled }
    }

    override suspend fun setPostNameBold(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.POST_NAME_BOLD] = enabled }
    }

    override suspend fun setPostNameFollowsTheme(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.POST_NAME_FOLLOWS_THEME] = enabled }
    }

    override suspend fun setShowRemarkWithName(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.SHOW_REMARK_WITH_NAME] = enabled }
    }

    override suspend fun setCardStyleDivider(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.CARD_STYLE_DIVIDER] = enabled }
    }

    override suspend fun setVideoPlayDefaultFullscreen(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.VIDEO_PLAY_DEFAULT_FULLSCREEN] = enabled }
    }

    override suspend fun setVideoGestureControlDisabled(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.VIDEO_GESTURE_CONTROL_DISABLED] = enabled }
    }

    override suspend fun setVideoAutoCloseOnEnd(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.VIDEO_AUTO_CLOSE_ON_END] = enabled }
    }

    override suspend fun setImageSavePath(path: String) {
        dataStore.edit { it[RippoPreferenceKeys.IMAGE_SAVE_PATH] = path }
    }

    override suspend fun setVideoSavePath(path: String) {
        dataStore.edit { it[RippoPreferenceKeys.VIDEO_SAVE_PATH] = path }
    }

    override suspend fun setUseInAppBrowser(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.USE_IN_APP_BROWSER] = enabled }
    }

    override suspend fun setUseCustomTabs(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.USE_CUSTOM_TABS] = enabled }
    }

    override suspend fun setForceInAppBrowserNightMode(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.FORCE_IN_APP_BROWSER_NIGHT_MODE] = enabled }
    }

    override suspend fun setOptimizeInAppBrowserShortLinks(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.OPTIMIZE_IN_APP_BROWSER_SHORT_LINKS] = enabled }
    }

    override suspend fun setUploadImageQuality(quality: String) {
        dataStore.edit { it[RippoPreferenceKeys.UPLOAD_IMAGE_QUALITY] = quality }
    }

    override suspend fun setDisplayCommentImages(display: String) {
        dataStore.edit { it[RippoPreferenceKeys.DISPLAY_COMMENT_IMAGES] = display }
    }

    override suspend fun setCommentThreadTimeFirst(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.COMMENT_THREAD_TIME_FIRST] = enabled }
    }

    override suspend fun setHomeBackExitDirectly(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.HOME_BACK_EXIT_DIRECTLY] = enabled }
    }

    override suspend fun setPreloadEnabled(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.PRELOAD_ENABLED] = enabled }
    }

    override suspend fun setPreloadThreshold(threshold: Int) {
        dataStore.edit {
            it[RippoPreferenceKeys.PRELOAD_THRESHOLD] = threshold.coerceIn(
                RippoPreferenceBounds.MIN_PRELOAD_THRESHOLD,
                RippoPreferenceBounds.MAX_PRELOAD_THRESHOLD
            )
        }
    }

    override suspend fun setAutoPlayMediaMode(mode: String) {
        dataStore.edit { it[RippoPreferenceKeys.AUTO_PLAY_MEDIA_MODE] = mode }
    }

    override suspend fun setPostCardStyle(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.POST_CARD_STYLE] = enabled }
    }

    override suspend fun setShowPostActionButtons(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.SHOW_POST_ACTION_BUTTONS] = enabled }
    }

    override suspend fun setShowPostFavoriteButton(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.SHOW_POST_FAVORITE_BUTTON] = enabled }
    }

    override suspend fun setShowPostNameIcons(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.SHOW_POST_NAME_ICONS] = enabled }
    }

    override suspend fun setNavBarMode(mode: String) {
        dataStore.edit { it[RippoPreferenceKeys.NAV_BAR_MODE] = mode }
    }

    override suspend fun setHideNavBarOnScroll(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.HIDE_NAV_BAR_ON_SCROLL] = enabled }
    }

    override suspend fun setKeepTitleOnScroll(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.KEEP_TITLE_ON_SCROLL] = enabled }
    }

    override suspend fun setHomeFabMode(mode: String) {
        dataStore.edit { it[RippoPreferenceKeys.HOME_FAB_MODE] = mode }
    }

    override suspend fun setHideHotBlock(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.HIDE_HOT_BLOCK] = enabled }
    }

    override suspend fun setHideHotSearchBlock(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.HIDE_HOT_SEARCH_BLOCK] = enabled }
    }

    override suspend fun setBottomTabShowDiscover(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.BOTTOM_TAB_SHOW_DISCOVER] = enabled }
    }

    override suspend fun setBottomTabShowProfile(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.BOTTOM_TAB_SHOW_PROFILE] = enabled }
    }

    override suspend fun setDrawerFromLeft(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.DRAWER_FROM_LEFT] = enabled }
    }

    override suspend fun setDrawerCoverStyle(style: String) {
        dataStore.edit { it[RippoPreferenceKeys.DRAWER_COVER_STYLE] = style }
    }

    override suspend fun setFabLeft(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.FAB_LEFT] = enabled }
    }

    override suspend fun setHideFrequentVisits(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.HIDE_FREQUENT_VISITS] = enabled }
    }

    override suspend fun setHomeTimelineCount(count: String) {
        dataStore.edit { it[RippoPreferenceKeys.HOME_TIMELINE_COUNT] = count }
    }

    override suspend fun setImproveLargeImageQuality(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.IMPROVE_LARGE_IMAGE_QUALITY] = enabled }
    }

    override suspend fun setHapticFeedbackEnabled(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.HAPTIC_FEEDBACK_ENABLED] = enabled }
    }

    override suspend fun setLikeFailureToastEnabled(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.LIKE_FAILURE_TOAST_ENABLED] = enabled }
    }

    override suspend fun setDetailTabSwipeEnabled(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.DETAIL_TAB_SWIPE_ENABLED] = enabled }
    }

    override suspend fun setQuickRepostEnabled(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.QUICK_REPOST_ENABLED] = enabled }
    }

    override suspend fun setDirectMessageEnterToSend(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.DIRECT_MESSAGE_ENTER_TO_SEND] = enabled }
    }

    override suspend fun setBlockSubscriptionMessages(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.BLOCK_SUBSCRIPTION_MESSAGES] = enabled }
    }

    override suspend fun setBadgeReminderTypes(types: String) {
        dataStore.edit { it[RippoPreferenceKeys.BADGE_REMINDER_TYPES] = types }
    }

    override suspend fun setRecordHotSearchHistory(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.RECORD_HOT_SEARCH_HISTORY] = enabled }
    }

    override suspend fun setPreviewHotComments(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.PREVIEW_HOT_COMMENTS] = enabled }
    }

    override suspend fun setPinnedGroupIds(ids: List<String>) {
        dataStore.edit { it[RippoPreferenceKeys.PINNED_GROUP_IDS] = encodeCsvList(ids) }
    }

    override suspend fun setHotSearchHistory(history: List<String>) {
        dataStore.edit { it[RippoPreferenceKeys.HOT_SEARCH_HISTORY] = encodeHistoryList(history) }
    }

    override suspend fun setIpLocationPosition(position: IpLocationPosition) {
        dataStore.edit { it[RippoPreferenceKeys.IP_LOCATION_POSITION] = position.key }
    }

    override suspend fun setDetailCommentFocusOnEnter(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.DETAIL_COMMENT_FOCUS_ON_ENTER] = enabled }
    }

    override suspend fun setDisableVideoAutoRotate(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.DISABLE_VIDEO_AUTO_ROTATE] = enabled }
    }

    override suspend fun setHideMediaTopBarByDefault(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.HIDE_MEDIA_TOP_BAR_BY_DEFAULT] = enabled }
    }

    override suspend fun setDualCapsuleTopBar(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.DUAL_CAPSULE_TOP_BAR] = enabled }
    }

    override suspend fun setImmersiveStatusBar(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.IMMERSIVE_STATUS_BAR] = enabled }
    }

    override suspend fun setNavBarFollowThemeColor(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.NAV_BAR_FOLLOW_THEME_COLOR] = enabled }
    }

    override suspend fun setFastScrollEnabled(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.FAST_SCROLL_ENABLED] = enabled }
    }

    override suspend fun setPipCloseButtonOnLeft(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.PIP_CLOSE_BUTTON_ON_LEFT] = enabled }
    }

    override suspend fun setHideShareFriendList(enabled: Boolean) {
        dataStore.edit { it[RippoPreferenceKeys.HIDE_SHARE_FRIEND_LIST] = enabled }
    }

    override suspend fun applyState(state: RippoPreferencesState) {
        dataStore.edit { it.writeRippoPreferencesState(state) }
    }

    override suspend fun resetToDefaults() {
        dataStore.edit { it.clear() }
    }

    private fun isAmoledNightPref(raw: String): Boolean {
        val normalized = raw.trim().uppercase()
        return normalized == "AMOLED" || normalized == "AMOLED_BLACK" || normalized == "PURE_BLACK"
    }
}

object RippoPreferencesDataStoreFactory {
    private const val PREFS_FILE_NAME = "rippo_preferences"
    private val lock = Any()
    private val instances = mutableMapOf<String, DataStore<Preferences>>()

    fun create(context: Context): DataStore<Preferences> {
        val appContext = context.applicationContext
        val targetFile = appContext.preferencesDataStoreFile(PREFS_FILE_NAME)
        val pathKey = runCatching { targetFile.canonicalPath }.getOrElse { targetFile.absolutePath }
        return synchronized(lock) {
            instances.getOrPut(pathKey) {
                PreferenceDataStoreFactory.create(
                    produceFile = { targetFile }
                )
            }
        }
    }
}
