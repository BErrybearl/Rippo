package dev.rippo.app.data.local.prefs

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.ThemeMode

/**
 * Combined local preferences snapshot wrapping the shared [RippoPreferencesState]
 * and local feed/discover purity toggles.
 */
data class RippoPreferences(
    val state: RippoPreferencesState = RippoPreferencesState(),
)

object RippoPreferenceKeys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val DENSITY_MODE = stringPreferencesKey("density_mode")
    val FONT_SCALE = floatPreferencesKey("font_scale")
    val LINE_HEIGHT_MULTIPLIER = floatPreferencesKey("line_height_multiplier")
    val SHOW_ABSOLUTE_TIME = booleanPreferencesKey("show_absolute_time")
    val SHOW_SOURCE_TAIL = booleanPreferencesKey("show_source_tail")
    val VISIBLE_TABS = stringPreferencesKey("visible_tabs")
    val STARTUP_TAB = stringPreferencesKey("startup_tab")
    val AUTO_HIDE_TOP_BAR = booleanPreferencesKey("auto_hide_top_bar")
    val BOTTOM_BAR_ICON_ONLY = booleanPreferencesKey("bottom_bar_icon_only")
    val DOUBLE_TAP_HOME_REFRESH = booleanPreferencesKey("double_tap_home_refresh")
    val UNWATERMARKED_ORIGINAL_SAVE = booleanPreferencesKey("unwatermarked_original_save")
    val AUTO_PLAY_LIVE_PHOTO = booleanPreferencesKey("auto_play_live_photo")
    val DEFAULT_VIDEO_SPEED = floatPreferencesKey("default_video_speed")
    val DEFAULT_VIDEO_QUALITY = stringPreferencesKey("default_video_quality")
    val LONG_PRESS_VIDEO_SPEED = floatPreferencesKey("long_press_video_speed")
    val VIDEO_DOUBLE_TAP_SEEK_ENABLED = booleanPreferencesKey("video_double_tap_seek_enabled")
    val ANIMATION_SPEED_SCALE = floatPreferencesKey("animation_speed_scale")
    val PREDICTIVE_BACK_ENABLED = booleanPreferencesKey("predictive_back_enabled")
    val HISTORY_RETENTION_DAYS = intPreferencesKey("history_retention_days")
    val DRAWER_MENU_ORDER = stringPreferencesKey("drawer_menu_order")
    val DRAWER_MENU_HIDDEN = stringPreferencesKey("drawer_menu_hidden")

    // ---- W5D-2 基本设置 / 阅读习惯 ----
    val PREVENT_DUPLICATE_IMAGE_SAVE = booleanPreferencesKey("prevent_duplicate_image_save")
    val CLICK_IMAGE_TO_RETURN = booleanPreferencesKey("click_image_to_return")
    val DRAG_IMAGE_TO_RETURN = booleanPreferencesKey("drag_image_to_return")
    val PREDICTIVE_BACK_DIRECTION = stringPreferencesKey("predictive_back_direction")
    val DEFAULT_NIGHT_THEME = stringPreferencesKey("default_night_theme")
    val NIGHT_MODE_FOLLOW_SYSTEM = booleanPreferencesKey("night_mode_follow_system")
    val IMAGE_ADAPT_NIGHT_MODE = booleanPreferencesKey("image_adapt_night_mode")
    val LIKE_BY_LONG_PRESS = booleanPreferencesKey("like_by_long_press")
    val SHOW_RECENTLY_LIKED = booleanPreferencesKey("show_recently_liked")
    val AUTO_REFRESH_ON_LAUNCH = booleanPreferencesKey("auto_refresh_on_launch")
    val AUTO_REFRESH_ON_GROUP_SWITCH = booleanPreferencesKey("auto_refresh_on_group_switch")
    val HOME_TAB_RESELECT_ACTION = stringPreferencesKey("home_tab_reselect_action")
    val COMMENT_THREAD_DISPLAY = booleanPreferencesKey("comment_thread_display")
    val IMAGE_LOAD_QUALITY = stringPreferencesKey("image_load_quality")

    // ---- W5E-1 主题风格 ----
    val THEME_ACCENT_PALETTE = stringPreferencesKey("theme_accent_palette")
    val NORMAL_ACCENT_FOLLOWS_THEME = booleanPreferencesKey("normal_accent_follows_theme")
    val NORMAL_TITLE_BAR_FOLLOWS_THEME = booleanPreferencesKey("normal_title_bar_follows_theme")
    val NIGHT_BACKGROUND = stringPreferencesKey("night_background")
    val AUTO_NIGHT_ENABLED = booleanPreferencesKey("auto_night_enabled")
    val NIGHT_START_MINUTE = intPreferencesKey("night_start_minute")
    val NIGHT_END_MINUTE = intPreferencesKey("night_end_minute")

    // ---- W5E-2 微博样式进阶 ----
    val POST_AVATAR_STYLE = stringPreferencesKey("post_avatar_style")
    val POST_LEFT_INDENT = booleanPreferencesKey("post_left_indent")
    val POST_NAME_BOLD = booleanPreferencesKey("post_name_bold")
    val POST_NAME_FOLLOWS_THEME = booleanPreferencesKey("post_name_follows_theme")
    val SHOW_REMARK_WITH_NAME = booleanPreferencesKey("show_remark_with_name")
    val CARD_STYLE_DIVIDER = booleanPreferencesKey("card_style_divider")

    // ---- W5E-3 浏览器、媒体进阶、阅读与消息细节 ----
    val VIDEO_PLAY_DEFAULT_FULLSCREEN = booleanPreferencesKey("video_play_default_fullscreen")
    val VIDEO_GESTURE_CONTROL_DISABLED = booleanPreferencesKey("video_gesture_control_disabled")
    val VIDEO_AUTO_CLOSE_ON_END = booleanPreferencesKey("video_auto_close_on_end")
    val IMAGE_SAVE_PATH = stringPreferencesKey("image_save_path")
    val VIDEO_SAVE_PATH = stringPreferencesKey("video_save_path")
    val USE_IN_APP_BROWSER = booleanPreferencesKey("use_in_app_browser")
    val USE_CUSTOM_TABS = booleanPreferencesKey("use_custom_tabs")
    val FORCE_IN_APP_BROWSER_NIGHT_MODE = booleanPreferencesKey("force_in_app_browser_night_mode")
    val OPTIMIZE_IN_APP_BROWSER_SHORT_LINKS = booleanPreferencesKey("optimize_in_app_browser_short_links")
    val UPLOAD_IMAGE_QUALITY = stringPreferencesKey("upload_image_quality")
    val DISPLAY_COMMENT_IMAGES = stringPreferencesKey("display_comment_images")
    val COMMENT_THREAD_TIME_FIRST = booleanPreferencesKey("comment_thread_time_first")
    val HOME_BACK_EXIT_DIRECTLY = booleanPreferencesKey("home_back_exit_directly")

    // ---- W5D-2 剩余设置项：流量与媒体 / 微博样式 / 布局样式 ----
    val PRELOAD_ENABLED = booleanPreferencesKey("preload_enabled")
    val PRELOAD_THRESHOLD = intPreferencesKey("preload_threshold")
    val AUTO_PLAY_MEDIA_MODE = stringPreferencesKey("auto_play_media_mode")
    val POST_CARD_STYLE = booleanPreferencesKey("post_card_style")
    val SHOW_POST_ACTION_BUTTONS = booleanPreferencesKey("show_post_action_buttons")
    val SHOW_POST_FAVORITE_BUTTON = booleanPreferencesKey("show_post_favorite_button")
    val SHOW_POST_NAME_ICONS = booleanPreferencesKey("show_post_name_icons")
    val NAV_BAR_MODE = stringPreferencesKey("nav_bar_mode")
    val HIDE_NAV_BAR_ON_SCROLL = booleanPreferencesKey("hide_nav_bar_on_scroll")
    val KEEP_TITLE_ON_SCROLL = booleanPreferencesKey("keep_title_on_scroll")
    val HOME_FAB_MODE = stringPreferencesKey("home_fab_mode")
    val HIDE_HOT_BLOCK = booleanPreferencesKey("hide_hot_block")
    val HIDE_HOT_SEARCH_BLOCK = booleanPreferencesKey("hide_hot_search_block")
    val BOTTOM_TAB_SHOW_DISCOVER = booleanPreferencesKey("bottom_tab_show_discover")
    val BOTTOM_TAB_SHOW_PROFILE = booleanPreferencesKey("bottom_tab_show_profile")

    // ---- W5E-2b / W5E-3b 单手握持、媒体与消息进阶 ----
    val DRAWER_FROM_LEFT = booleanPreferencesKey("drawer_from_left")
    val DRAWER_COVER_STYLE = stringPreferencesKey("drawer_cover_style")
    val FAB_LEFT = booleanPreferencesKey("fab_left")
    val HIDE_FREQUENT_VISITS = booleanPreferencesKey("hide_frequent_visits")
    val HOME_TIMELINE_COUNT = stringPreferencesKey("home_timeline_count")
    val IMPROVE_LARGE_IMAGE_QUALITY = booleanPreferencesKey("improve_large_image_quality")
    val HAPTIC_FEEDBACK_ENABLED = booleanPreferencesKey("haptic_feedback_enabled")
    val LIKE_FAILURE_TOAST_ENABLED = booleanPreferencesKey("like_failure_toast_enabled")
    val DETAIL_TAB_SWIPE_ENABLED = booleanPreferencesKey("detail_tab_swipe_enabled")
    val QUICK_REPOST_ENABLED = booleanPreferencesKey("quick_repost_enabled")
    val DIRECT_MESSAGE_ENTER_TO_SEND = booleanPreferencesKey("direct_message_enter_to_send")
    val BLOCK_SUBSCRIPTION_MESSAGES = booleanPreferencesKey("block_subscription_messages")
    val BADGE_REMINDER_TYPES = stringPreferencesKey("badge_reminder_types")
    val RECORD_HOT_SEARCH_HISTORY = booleanPreferencesKey("record_hot_search_history")
    val PREVIEW_HOT_COMMENTS = booleanPreferencesKey("preview_hot_comments")
    val PINNED_GROUP_IDS = stringPreferencesKey("pinned_group_ids")
    val HOT_SEARCH_HISTORY = stringPreferencesKey("hot_search_history")

    // ---- V5 Wave 6C ----
    val IP_LOCATION_POSITION = stringPreferencesKey("ip_location_position")

    // ---- V5 Wave 6D ----
    val DETAIL_COMMENT_FOCUS_ON_ENTER = booleanPreferencesKey("detail_comment_focus_on_enter")

    // ---- V6.2 / P2 ----
    val DISABLE_VIDEO_AUTO_ROTATE = booleanPreferencesKey("disable_video_auto_rotate")
    val HIDE_MEDIA_TOP_BAR_BY_DEFAULT = booleanPreferencesKey("hide_media_top_bar_by_default")
    val DUAL_CAPSULE_TOP_BAR = booleanPreferencesKey("dual_capsule_top_bar")

    // ---- V6.3 ----
    val IMMERSIVE_STATUS_BAR = booleanPreferencesKey("immersive_status_bar")
    val NAV_BAR_FOLLOW_THEME_COLOR = booleanPreferencesKey("nav_bar_follow_theme_color")
    val FAST_SCROLL_ENABLED = booleanPreferencesKey("fast_scroll_enabled")
    val PIP_CLOSE_BUTTON_ON_LEFT = booleanPreferencesKey("pip_close_button_on_left")
    val HIDE_SHARE_FRIEND_LIST = booleanPreferencesKey("hide_share_friend_list")
}

internal object RippoPreferenceBounds {
    const val MIN_FONT_SCALE = 0.8f
    const val MAX_FONT_SCALE = 1.6f
    const val MIN_LINE_HEIGHT = 1.1f
    const val MAX_LINE_HEIGHT = 1.8f
    const val MIN_VIDEO_SPEED = 0.5f
    const val MAX_VIDEO_SPEED = 3.0f
    const val MIN_ANIMATION_SPEED_SCALE = 0f
    const val MAX_ANIMATION_SPEED_SCALE = 1.35f
    const val MIN_HISTORY_RETENTION_DAYS = 0
    const val MIN_PRELOAD_THRESHOLD = 1
    const val MAX_PRELOAD_THRESHOLD = 50
}

fun Preferences.toRippoPreferences(): RippoPreferences {
    val defaults = RippoPreferencesState()
    val themeMode = parseEnumOrDefault(this[RippoPreferenceKeys.THEME_MODE], defaults.themeMode)
    val densityMode = parseEnumOrDefault(this[RippoPreferenceKeys.DENSITY_MODE], defaults.densityMode)
    val fontScale = (this[RippoPreferenceKeys.FONT_SCALE] ?: defaults.fontScale)
        .coerceIn(RippoPreferenceBounds.MIN_FONT_SCALE, RippoPreferenceBounds.MAX_FONT_SCALE)
    val lineHeightMultiplier = (this[RippoPreferenceKeys.LINE_HEIGHT_MULTIPLIER] ?: defaults.lineHeightMultiplier)
        .coerceIn(RippoPreferenceBounds.MIN_LINE_HEIGHT, RippoPreferenceBounds.MAX_LINE_HEIGHT)
    val showAbsoluteTime = this[RippoPreferenceKeys.SHOW_ABSOLUTE_TIME] ?: defaults.showAbsoluteTime
    val showSourceTail = this[RippoPreferenceKeys.SHOW_SOURCE_TAIL] ?: defaults.showSourceTail
    val visibleTabs = parseVisibleTabs(this[RippoPreferenceKeys.VISIBLE_TABS], defaults.visibleTabs)
    val startupTab = parseEnumOrDefault(this[RippoPreferenceKeys.STARTUP_TAB], defaults.startupTab)
    val autoHideTopBar = this[RippoPreferenceKeys.AUTO_HIDE_TOP_BAR] ?: defaults.autoHideTopBar
    val bottomBarIconOnly = this[RippoPreferenceKeys.BOTTOM_BAR_ICON_ONLY] ?: defaults.bottomBarIconOnly
    val doubleTapHomeRefresh = this[RippoPreferenceKeys.DOUBLE_TAP_HOME_REFRESH] ?: defaults.doubleTapHomeRefresh
    val unwatermarkedOriginalSave =
        this[RippoPreferenceKeys.UNWATERMARKED_ORIGINAL_SAVE] ?: defaults.unwatermarkedOriginalSave
    val autoPlayLivePhoto = this[RippoPreferenceKeys.AUTO_PLAY_LIVE_PHOTO] ?: defaults.autoPlayLivePhoto
    val defaultVideoSpeed = (this[RippoPreferenceKeys.DEFAULT_VIDEO_SPEED] ?: defaults.defaultVideoSpeed)
        .coerceIn(RippoPreferenceBounds.MIN_VIDEO_SPEED, RippoPreferenceBounds.MAX_VIDEO_SPEED)
    val defaultVideoQuality = this[RippoPreferenceKeys.DEFAULT_VIDEO_QUALITY] ?: defaults.defaultVideoQuality
    val longPressVideoSpeed = (this[RippoPreferenceKeys.LONG_PRESS_VIDEO_SPEED] ?: defaults.longPressVideoSpeed)
        .coerceIn(RippoPreferenceBounds.MIN_VIDEO_SPEED, RippoPreferenceBounds.MAX_VIDEO_SPEED)
    val videoDoubleTapSeekEnabled =
        this[RippoPreferenceKeys.VIDEO_DOUBLE_TAP_SEEK_ENABLED] ?: defaults.videoDoubleTapSeekEnabled
    val animationSpeedScale = (this[RippoPreferenceKeys.ANIMATION_SPEED_SCALE] ?: defaults.animationSpeedScale)
        .coerceIn(RippoPreferenceBounds.MIN_ANIMATION_SPEED_SCALE, RippoPreferenceBounds.MAX_ANIMATION_SPEED_SCALE)
    val predictiveBackEnabled =
        this[RippoPreferenceKeys.PREDICTIVE_BACK_ENABLED] ?: defaults.predictiveBackEnabled
    val historyRetentionDays = (this[RippoPreferenceKeys.HISTORY_RETENTION_DAYS] ?: defaults.historyRetentionDays)
        .coerceAtLeast(RippoPreferenceBounds.MIN_HISTORY_RETENTION_DAYS)
    val drawerMenuOrder = parseCsvList(this[RippoPreferenceKeys.DRAWER_MENU_ORDER])
    val drawerMenuHidden = parseCsvList(this[RippoPreferenceKeys.DRAWER_MENU_HIDDEN])
    val preventDuplicateImageSave =
        this[RippoPreferenceKeys.PREVENT_DUPLICATE_IMAGE_SAVE] ?: defaults.preventDuplicateImageSave
    val clickImageToReturn =
        this[RippoPreferenceKeys.CLICK_IMAGE_TO_RETURN] ?: defaults.clickImageToReturn
    val dragImageToReturn =
        this[RippoPreferenceKeys.DRAG_IMAGE_TO_RETURN] ?: defaults.dragImageToReturn
    val predictiveBackDirection =
        this[RippoPreferenceKeys.PREDICTIVE_BACK_DIRECTION] ?: defaults.predictiveBackDirection
    val defaultNightTheme =
        this[RippoPreferenceKeys.DEFAULT_NIGHT_THEME] ?: defaults.defaultNightTheme
    val nightModeFollowSystem =
        this[RippoPreferenceKeys.NIGHT_MODE_FOLLOW_SYSTEM] ?: defaults.nightModeFollowSystem
    val imageAdaptNightMode =
        this[RippoPreferenceKeys.IMAGE_ADAPT_NIGHT_MODE] ?: defaults.imageAdaptNightMode
    val likeByLongPress =
        this[RippoPreferenceKeys.LIKE_BY_LONG_PRESS] ?: defaults.likeByLongPress
    val showRecentlyLiked =
        this[RippoPreferenceKeys.SHOW_RECENTLY_LIKED] ?: defaults.showRecentlyLiked
    val autoRefreshOnLaunch =
        this[RippoPreferenceKeys.AUTO_REFRESH_ON_LAUNCH] ?: defaults.autoRefreshOnLaunch
    val autoRefreshOnGroupSwitch =
        this[RippoPreferenceKeys.AUTO_REFRESH_ON_GROUP_SWITCH] ?: defaults.autoRefreshOnGroupSwitch
    val homeTabReselectAction =
        this[RippoPreferenceKeys.HOME_TAB_RESELECT_ACTION] ?: defaults.homeTabReselectAction
    val commentThreadDisplay =
        this[RippoPreferenceKeys.COMMENT_THREAD_DISPLAY] ?: defaults.commentThreadDisplay
    val imageLoadQuality =
        this[RippoPreferenceKeys.IMAGE_LOAD_QUALITY] ?: defaults.imageLoadQuality
    val themeAccentPalette =
        this[RippoPreferenceKeys.THEME_ACCENT_PALETTE] ?: defaults.themeAccentPalette
    val normalAccentFollowsTheme =
        this[RippoPreferenceKeys.NORMAL_ACCENT_FOLLOWS_THEME] ?: defaults.normalAccentFollowsTheme
    val normalTitleBarFollowsTheme =
        this[RippoPreferenceKeys.NORMAL_TITLE_BAR_FOLLOWS_THEME] ?: defaults.normalTitleBarFollowsTheme
    val nightBackground =
        this[RippoPreferenceKeys.NIGHT_BACKGROUND] ?: defaults.nightBackground
    val autoNightEnabled =
        this[RippoPreferenceKeys.AUTO_NIGHT_ENABLED] ?: defaults.autoNightEnabled
    val nightStartMinute =
        this[RippoPreferenceKeys.NIGHT_START_MINUTE] ?: defaults.nightStartMinute
    val nightEndMinute =
        this[RippoPreferenceKeys.NIGHT_END_MINUTE] ?: defaults.nightEndMinute
    val postAvatarStyle =
        this[RippoPreferenceKeys.POST_AVATAR_STYLE] ?: defaults.postAvatarStyle
    val postLeftIndent =
        this[RippoPreferenceKeys.POST_LEFT_INDENT] ?: defaults.postLeftIndent
    val postNameBold =
        this[RippoPreferenceKeys.POST_NAME_BOLD] ?: defaults.postNameBold
    val postNameFollowsTheme =
        this[RippoPreferenceKeys.POST_NAME_FOLLOWS_THEME] ?: defaults.postNameFollowsTheme
    val showRemarkWithName =
        this[RippoPreferenceKeys.SHOW_REMARK_WITH_NAME] ?: defaults.showRemarkWithName
    val cardStyleDivider =
        this[RippoPreferenceKeys.CARD_STYLE_DIVIDER] ?: defaults.cardStyleDivider
    val videoPlayDefaultFullscreen =
        this[RippoPreferenceKeys.VIDEO_PLAY_DEFAULT_FULLSCREEN] ?: defaults.videoPlayDefaultFullscreen
    val videoGestureControlDisabled =
        this[RippoPreferenceKeys.VIDEO_GESTURE_CONTROL_DISABLED] ?: defaults.videoGestureControlDisabled
    val videoAutoCloseOnEnd =
        this[RippoPreferenceKeys.VIDEO_AUTO_CLOSE_ON_END] ?: defaults.videoAutoCloseOnEnd
    val imageSavePath =
        this[RippoPreferenceKeys.IMAGE_SAVE_PATH] ?: defaults.imageSavePath
    val videoSavePath =
        this[RippoPreferenceKeys.VIDEO_SAVE_PATH] ?: defaults.videoSavePath
    val useInAppBrowser =
        this[RippoPreferenceKeys.USE_IN_APP_BROWSER] ?: defaults.useInAppBrowser
    val useCustomTabs =
        this[RippoPreferenceKeys.USE_CUSTOM_TABS] ?: defaults.useCustomTabs
    val forceInAppBrowserNightMode =
        this[RippoPreferenceKeys.FORCE_IN_APP_BROWSER_NIGHT_MODE] ?: defaults.forceInAppBrowserNightMode
    val optimizeInAppBrowserShortLinks =
        this[RippoPreferenceKeys.OPTIMIZE_IN_APP_BROWSER_SHORT_LINKS] ?: defaults.optimizeInAppBrowserShortLinks
    val uploadImageQuality =
        this[RippoPreferenceKeys.UPLOAD_IMAGE_QUALITY] ?: defaults.uploadImageQuality
    val displayCommentImages =
        this[RippoPreferenceKeys.DISPLAY_COMMENT_IMAGES] ?: defaults.displayCommentImages
    val commentThreadTimeFirst =
        this[RippoPreferenceKeys.COMMENT_THREAD_TIME_FIRST] ?: defaults.commentThreadTimeFirst
    val homeBackExitDirectly =
        this[RippoPreferenceKeys.HOME_BACK_EXIT_DIRECTLY] ?: defaults.homeBackExitDirectly
    val preloadEnabled =
        this[RippoPreferenceKeys.PRELOAD_ENABLED] ?: defaults.preloadEnabled
    val preloadThreshold = (this[RippoPreferenceKeys.PRELOAD_THRESHOLD] ?: defaults.preloadThreshold)
        .coerceIn(RippoPreferenceBounds.MIN_PRELOAD_THRESHOLD, RippoPreferenceBounds.MAX_PRELOAD_THRESHOLD)
    val autoPlayMediaMode =
        this[RippoPreferenceKeys.AUTO_PLAY_MEDIA_MODE] ?: defaults.autoPlayMediaMode
    val postCardStyle =
        this[RippoPreferenceKeys.POST_CARD_STYLE] ?: defaults.postCardStyle
    val showPostActionButtons =
        this[RippoPreferenceKeys.SHOW_POST_ACTION_BUTTONS] ?: defaults.showPostActionButtons
    val showPostFavoriteButton =
        this[RippoPreferenceKeys.SHOW_POST_FAVORITE_BUTTON] ?: defaults.showPostFavoriteButton
    val showPostNameIcons =
        this[RippoPreferenceKeys.SHOW_POST_NAME_ICONS] ?: defaults.showPostNameIcons
    val navBarMode =
        this[RippoPreferenceKeys.NAV_BAR_MODE] ?: defaults.navBarMode
    val hideNavBarOnScroll =
        this[RippoPreferenceKeys.HIDE_NAV_BAR_ON_SCROLL] ?: defaults.hideNavBarOnScroll
    val keepTitleOnScroll =
        this[RippoPreferenceKeys.KEEP_TITLE_ON_SCROLL] ?: defaults.keepTitleOnScroll
    val homeFabMode =
        this[RippoPreferenceKeys.HOME_FAB_MODE] ?: defaults.homeFabMode
    val hideHotBlock =
        this[RippoPreferenceKeys.HIDE_HOT_BLOCK] ?: defaults.hideHotBlock
    val hideHotSearchBlock =
        this[RippoPreferenceKeys.HIDE_HOT_SEARCH_BLOCK] ?: defaults.hideHotSearchBlock
    val bottomTabShowDiscover =
        this[RippoPreferenceKeys.BOTTOM_TAB_SHOW_DISCOVER] ?: defaults.bottomTabShowDiscover
    val bottomTabShowProfile =
        this[RippoPreferenceKeys.BOTTOM_TAB_SHOW_PROFILE] ?: defaults.bottomTabShowProfile
    val drawerFromLeft =
        this[RippoPreferenceKeys.DRAWER_FROM_LEFT] ?: defaults.drawerFromLeft
    val drawerCoverStyle =
        this[RippoPreferenceKeys.DRAWER_COVER_STYLE] ?: defaults.drawerCoverStyle
    val fabLeft =
        this[RippoPreferenceKeys.FAB_LEFT] ?: defaults.fabLeft
    val hideFrequentVisits =
        this[RippoPreferenceKeys.HIDE_FREQUENT_VISITS] ?: defaults.hideFrequentVisits
    val homeTimelineCount =
        this[RippoPreferenceKeys.HOME_TIMELINE_COUNT] ?: defaults.homeTimelineCount
    val improveLargeImageQuality =
        this[RippoPreferenceKeys.IMPROVE_LARGE_IMAGE_QUALITY] ?: defaults.improveLargeImageQuality
    val hapticFeedbackEnabled =
        this[RippoPreferenceKeys.HAPTIC_FEEDBACK_ENABLED] ?: defaults.hapticFeedbackEnabled
    val likeFailureToastEnabled =
        this[RippoPreferenceKeys.LIKE_FAILURE_TOAST_ENABLED] ?: defaults.likeFailureToastEnabled
    val detailTabSwipeEnabled =
        this[RippoPreferenceKeys.DETAIL_TAB_SWIPE_ENABLED] ?: defaults.detailTabSwipeEnabled
    val quickRepostEnabled =
        this[RippoPreferenceKeys.QUICK_REPOST_ENABLED] ?: defaults.quickRepostEnabled
    val directMessageEnterToSend =
        this[RippoPreferenceKeys.DIRECT_MESSAGE_ENTER_TO_SEND] ?: defaults.directMessageEnterToSend
    val blockSubscriptionMessages =
        this[RippoPreferenceKeys.BLOCK_SUBSCRIPTION_MESSAGES] ?: defaults.blockSubscriptionMessages
    val badgeReminderTypes =
        this[RippoPreferenceKeys.BADGE_REMINDER_TYPES] ?: defaults.badgeReminderTypes
    val recordHotSearchHistory =
        this[RippoPreferenceKeys.RECORD_HOT_SEARCH_HISTORY] ?: defaults.recordHotSearchHistory
    val previewHotComments =
        this[RippoPreferenceKeys.PREVIEW_HOT_COMMENTS] ?: defaults.previewHotComments
    val pinnedGroupIds = parseCsvList(this[RippoPreferenceKeys.PINNED_GROUP_IDS])
    val hotSearchHistory = parseHistoryList(this[RippoPreferenceKeys.HOT_SEARCH_HISTORY])
    val ipLocationPosition = IpLocationPosition.fromKey(
        this[RippoPreferenceKeys.IP_LOCATION_POSITION] ?: defaults.ipLocationPosition.key
    )
    val detailCommentFocusOnEnter =
        this[RippoPreferenceKeys.DETAIL_COMMENT_FOCUS_ON_ENTER] ?: defaults.detailCommentFocusOnEnter
    val disableVideoAutoRotate =
        this[RippoPreferenceKeys.DISABLE_VIDEO_AUTO_ROTATE] ?: defaults.disableVideoAutoRotate
    val hideMediaTopBarByDefault =
        this[RippoPreferenceKeys.HIDE_MEDIA_TOP_BAR_BY_DEFAULT] ?: defaults.hideMediaTopBarByDefault
    val dualCapsuleTopBar =
        this[RippoPreferenceKeys.DUAL_CAPSULE_TOP_BAR] ?: defaults.dualCapsuleTopBar
    val immersiveStatusBar =
        this[RippoPreferenceKeys.IMMERSIVE_STATUS_BAR] ?: defaults.immersiveStatusBar
    val navBarFollowThemeColor =
        this[RippoPreferenceKeys.NAV_BAR_FOLLOW_THEME_COLOR] ?: defaults.navBarFollowThemeColor
    val fastScrollEnabled =
        this[RippoPreferenceKeys.FAST_SCROLL_ENABLED] ?: defaults.fastScrollEnabled
    val pipCloseButtonOnLeft =
        this[RippoPreferenceKeys.PIP_CLOSE_BUTTON_ON_LEFT] ?: defaults.pipCloseButtonOnLeft
    val hideShareFriendList =
        this[RippoPreferenceKeys.HIDE_SHARE_FRIEND_LIST] ?: defaults.hideShareFriendList

    return RippoPreferences(
        state = RippoPreferencesState(
            themeMode = themeMode,
            densityMode = densityMode,
            fontScale = fontScale,
            lineHeightMultiplier = lineHeightMultiplier,
            showAbsoluteTime = showAbsoluteTime,
            showSourceTail = showSourceTail,
            visibleTabs = visibleTabs,
            startupTab = startupTab,
            autoHideTopBar = autoHideTopBar,
            bottomBarIconOnly = bottomBarIconOnly,
            doubleTapHomeRefresh = doubleTapHomeRefresh,
            unwatermarkedOriginalSave = unwatermarkedOriginalSave,
            autoPlayLivePhoto = autoPlayLivePhoto,
            defaultVideoSpeed = defaultVideoSpeed,
            defaultVideoQuality = defaultVideoQuality,
            longPressVideoSpeed = longPressVideoSpeed,
            videoDoubleTapSeekEnabled = videoDoubleTapSeekEnabled,
            animationSpeedScale = animationSpeedScale,
            predictiveBackEnabled = predictiveBackEnabled,
            historyRetentionDays = historyRetentionDays,
            drawerMenuOrder = drawerMenuOrder,
            drawerMenuHidden = drawerMenuHidden,
            preventDuplicateImageSave = preventDuplicateImageSave,
            clickImageToReturn = clickImageToReturn,
            dragImageToReturn = dragImageToReturn,
            predictiveBackDirection = predictiveBackDirection,
            defaultNightTheme = defaultNightTheme,
            nightModeFollowSystem = nightModeFollowSystem,
            imageAdaptNightMode = imageAdaptNightMode,
            likeByLongPress = likeByLongPress,
            showRecentlyLiked = showRecentlyLiked,
            autoRefreshOnLaunch = autoRefreshOnLaunch,
            autoRefreshOnGroupSwitch = autoRefreshOnGroupSwitch,
            homeTabReselectAction = homeTabReselectAction,
            commentThreadDisplay = commentThreadDisplay,
            imageLoadQuality = imageLoadQuality,
            themeAccentPalette = themeAccentPalette,
            normalAccentFollowsTheme = normalAccentFollowsTheme,
            normalTitleBarFollowsTheme = normalTitleBarFollowsTheme,
            nightBackground = nightBackground,
            autoNightEnabled = autoNightEnabled,
            nightStartMinute = nightStartMinute,
            nightEndMinute = nightEndMinute,
            postAvatarStyle = postAvatarStyle,
            postLeftIndent = postLeftIndent,
            postNameBold = postNameBold,
            postNameFollowsTheme = postNameFollowsTheme,
            showRemarkWithName = showRemarkWithName,
            cardStyleDivider = cardStyleDivider,
            videoPlayDefaultFullscreen = videoPlayDefaultFullscreen,
            videoGestureControlDisabled = videoGestureControlDisabled,
            videoAutoCloseOnEnd = videoAutoCloseOnEnd,
            imageSavePath = imageSavePath,
            videoSavePath = videoSavePath,
            useInAppBrowser = useInAppBrowser,
            useCustomTabs = useCustomTabs,
            forceInAppBrowserNightMode = forceInAppBrowserNightMode,
            optimizeInAppBrowserShortLinks = optimizeInAppBrowserShortLinks,
            uploadImageQuality = uploadImageQuality,
            displayCommentImages = displayCommentImages,
            commentThreadTimeFirst = commentThreadTimeFirst,
            homeBackExitDirectly = homeBackExitDirectly,
            preloadEnabled = preloadEnabled,
            preloadThreshold = preloadThreshold,
            autoPlayMediaMode = autoPlayMediaMode,
            postCardStyle = postCardStyle,
            showPostActionButtons = showPostActionButtons,
            showPostFavoriteButton = showPostFavoriteButton,
            showPostNameIcons = showPostNameIcons,
            navBarMode = navBarMode,
            hideNavBarOnScroll = hideNavBarOnScroll,
            keepTitleOnScroll = keepTitleOnScroll,
            homeFabMode = homeFabMode,
            hideHotBlock = hideHotBlock,
            hideHotSearchBlock = hideHotSearchBlock,
            bottomTabShowDiscover = bottomTabShowDiscover,
            bottomTabShowProfile = bottomTabShowProfile,
            drawerFromLeft = drawerFromLeft,
            drawerCoverStyle = drawerCoverStyle,
            fabLeft = fabLeft,
            hideFrequentVisits = hideFrequentVisits,
            homeTimelineCount = homeTimelineCount,
            improveLargeImageQuality = improveLargeImageQuality,
            hapticFeedbackEnabled = hapticFeedbackEnabled,
            likeFailureToastEnabled = likeFailureToastEnabled,
            detailTabSwipeEnabled = detailTabSwipeEnabled,
            quickRepostEnabled = quickRepostEnabled,
            directMessageEnterToSend = directMessageEnterToSend,
            blockSubscriptionMessages = blockSubscriptionMessages,
            badgeReminderTypes = badgeReminderTypes,
            recordHotSearchHistory = recordHotSearchHistory,
            previewHotComments = previewHotComments,
            pinnedGroupIds = pinnedGroupIds,
            hotSearchHistory = hotSearchHistory,
            ipLocationPosition = ipLocationPosition,
            detailCommentFocusOnEnter = detailCommentFocusOnEnter,
            disableVideoAutoRotate = disableVideoAutoRotate,
            hideMediaTopBarByDefault = hideMediaTopBarByDefault,
            dualCapsuleTopBar = dualCapsuleTopBar,
            immersiveStatusBar = immersiveStatusBar,
            navBarFollowThemeColor = navBarFollowThemeColor,
            fastScrollEnabled = fastScrollEnabled,
            pipCloseButtonOnLeft = pipCloseButtonOnLeft,
            hideShareFriendList = hideShareFriendList,
        )
    )
}

fun MutablePreferences.writeRippoPreferencesState(state: RippoPreferencesState) {
    this[RippoPreferenceKeys.THEME_MODE] = state.themeMode.name
    this[RippoPreferenceKeys.DENSITY_MODE] = state.densityMode.name
    this[RippoPreferenceKeys.FONT_SCALE] = state.fontScale
        .coerceIn(RippoPreferenceBounds.MIN_FONT_SCALE, RippoPreferenceBounds.MAX_FONT_SCALE)
    this[RippoPreferenceKeys.LINE_HEIGHT_MULTIPLIER] = state.lineHeightMultiplier
        .coerceIn(RippoPreferenceBounds.MIN_LINE_HEIGHT, RippoPreferenceBounds.MAX_LINE_HEIGHT)
    this[RippoPreferenceKeys.SHOW_ABSOLUTE_TIME] = state.showAbsoluteTime
    this[RippoPreferenceKeys.SHOW_SOURCE_TAIL] = state.showSourceTail
    this[RippoPreferenceKeys.VISIBLE_TABS] = encodeVisibleTabs(state.visibleTabs)
    this[RippoPreferenceKeys.STARTUP_TAB] = state.startupTab.name
    this[RippoPreferenceKeys.AUTO_HIDE_TOP_BAR] = state.autoHideTopBar
    this[RippoPreferenceKeys.BOTTOM_BAR_ICON_ONLY] = state.bottomBarIconOnly
    this[RippoPreferenceKeys.DOUBLE_TAP_HOME_REFRESH] = state.doubleTapHomeRefresh
    this[RippoPreferenceKeys.UNWATERMARKED_ORIGINAL_SAVE] = state.unwatermarkedOriginalSave
    this[RippoPreferenceKeys.AUTO_PLAY_LIVE_PHOTO] = state.autoPlayLivePhoto
    this[RippoPreferenceKeys.DEFAULT_VIDEO_SPEED] = state.defaultVideoSpeed
        .coerceIn(RippoPreferenceBounds.MIN_VIDEO_SPEED, RippoPreferenceBounds.MAX_VIDEO_SPEED)
    this[RippoPreferenceKeys.DEFAULT_VIDEO_QUALITY] = state.defaultVideoQuality
    this[RippoPreferenceKeys.LONG_PRESS_VIDEO_SPEED] = state.longPressVideoSpeed
        .coerceIn(RippoPreferenceBounds.MIN_VIDEO_SPEED, RippoPreferenceBounds.MAX_VIDEO_SPEED)
    this[RippoPreferenceKeys.VIDEO_DOUBLE_TAP_SEEK_ENABLED] = state.videoDoubleTapSeekEnabled
    this[RippoPreferenceKeys.ANIMATION_SPEED_SCALE] = state.animationSpeedScale
        .coerceIn(RippoPreferenceBounds.MIN_ANIMATION_SPEED_SCALE, RippoPreferenceBounds.MAX_ANIMATION_SPEED_SCALE)
    this[RippoPreferenceKeys.PREDICTIVE_BACK_ENABLED] = state.predictiveBackEnabled
    this[RippoPreferenceKeys.HISTORY_RETENTION_DAYS] = state.historyRetentionDays
        .coerceAtLeast(RippoPreferenceBounds.MIN_HISTORY_RETENTION_DAYS)
    this[RippoPreferenceKeys.DRAWER_MENU_ORDER] = encodeCsvList(state.drawerMenuOrder)
    this[RippoPreferenceKeys.DRAWER_MENU_HIDDEN] = encodeCsvList(state.drawerMenuHidden)
    this[RippoPreferenceKeys.PREVENT_DUPLICATE_IMAGE_SAVE] = state.preventDuplicateImageSave
    this[RippoPreferenceKeys.CLICK_IMAGE_TO_RETURN] = state.clickImageToReturn
    this[RippoPreferenceKeys.DRAG_IMAGE_TO_RETURN] = state.dragImageToReturn
    this[RippoPreferenceKeys.PREDICTIVE_BACK_DIRECTION] = state.predictiveBackDirection
    this[RippoPreferenceKeys.DEFAULT_NIGHT_THEME] = state.defaultNightTheme
    this[RippoPreferenceKeys.NIGHT_MODE_FOLLOW_SYSTEM] = state.nightModeFollowSystem
    this[RippoPreferenceKeys.IMAGE_ADAPT_NIGHT_MODE] = state.imageAdaptNightMode
    this[RippoPreferenceKeys.LIKE_BY_LONG_PRESS] = state.likeByLongPress
    this[RippoPreferenceKeys.SHOW_RECENTLY_LIKED] = state.showRecentlyLiked
    this[RippoPreferenceKeys.AUTO_REFRESH_ON_LAUNCH] = state.autoRefreshOnLaunch
    this[RippoPreferenceKeys.AUTO_REFRESH_ON_GROUP_SWITCH] = state.autoRefreshOnGroupSwitch
    this[RippoPreferenceKeys.HOME_TAB_RESELECT_ACTION] = state.homeTabReselectAction
    this[RippoPreferenceKeys.COMMENT_THREAD_DISPLAY] = state.commentThreadDisplay
    this[RippoPreferenceKeys.IMAGE_LOAD_QUALITY] = state.imageLoadQuality
    this[RippoPreferenceKeys.THEME_ACCENT_PALETTE] = state.themeAccentPalette
    this[RippoPreferenceKeys.NORMAL_ACCENT_FOLLOWS_THEME] = state.normalAccentFollowsTheme
    this[RippoPreferenceKeys.NORMAL_TITLE_BAR_FOLLOWS_THEME] = state.normalTitleBarFollowsTheme
    this[RippoPreferenceKeys.NIGHT_BACKGROUND] = state.nightBackground
    this[RippoPreferenceKeys.AUTO_NIGHT_ENABLED] = state.autoNightEnabled
    this[RippoPreferenceKeys.NIGHT_START_MINUTE] = state.nightStartMinute
    this[RippoPreferenceKeys.NIGHT_END_MINUTE] = state.nightEndMinute
    this[RippoPreferenceKeys.POST_AVATAR_STYLE] = state.postAvatarStyle
    this[RippoPreferenceKeys.POST_LEFT_INDENT] = state.postLeftIndent
    this[RippoPreferenceKeys.POST_NAME_BOLD] = state.postNameBold
    this[RippoPreferenceKeys.POST_NAME_FOLLOWS_THEME] = state.postNameFollowsTheme
    this[RippoPreferenceKeys.SHOW_REMARK_WITH_NAME] = state.showRemarkWithName
    this[RippoPreferenceKeys.CARD_STYLE_DIVIDER] = state.cardStyleDivider
    this[RippoPreferenceKeys.VIDEO_PLAY_DEFAULT_FULLSCREEN] = state.videoPlayDefaultFullscreen
    this[RippoPreferenceKeys.VIDEO_GESTURE_CONTROL_DISABLED] = state.videoGestureControlDisabled
    this[RippoPreferenceKeys.VIDEO_AUTO_CLOSE_ON_END] = state.videoAutoCloseOnEnd
    this[RippoPreferenceKeys.IMAGE_SAVE_PATH] = state.imageSavePath
    this[RippoPreferenceKeys.VIDEO_SAVE_PATH] = state.videoSavePath
    this[RippoPreferenceKeys.USE_IN_APP_BROWSER] = state.useInAppBrowser
    this[RippoPreferenceKeys.USE_CUSTOM_TABS] = state.useCustomTabs
    this[RippoPreferenceKeys.FORCE_IN_APP_BROWSER_NIGHT_MODE] = state.forceInAppBrowserNightMode
    this[RippoPreferenceKeys.OPTIMIZE_IN_APP_BROWSER_SHORT_LINKS] = state.optimizeInAppBrowserShortLinks
    this[RippoPreferenceKeys.UPLOAD_IMAGE_QUALITY] = state.uploadImageQuality
    this[RippoPreferenceKeys.DISPLAY_COMMENT_IMAGES] = state.displayCommentImages
    this[RippoPreferenceKeys.COMMENT_THREAD_TIME_FIRST] = state.commentThreadTimeFirst
    this[RippoPreferenceKeys.HOME_BACK_EXIT_DIRECTLY] = state.homeBackExitDirectly
    this[RippoPreferenceKeys.PRELOAD_ENABLED] = state.preloadEnabled
    this[RippoPreferenceKeys.PRELOAD_THRESHOLD] = state.preloadThreshold
        .coerceIn(RippoPreferenceBounds.MIN_PRELOAD_THRESHOLD, RippoPreferenceBounds.MAX_PRELOAD_THRESHOLD)
    this[RippoPreferenceKeys.AUTO_PLAY_MEDIA_MODE] = state.autoPlayMediaMode
    this[RippoPreferenceKeys.POST_CARD_STYLE] = state.postCardStyle
    this[RippoPreferenceKeys.SHOW_POST_ACTION_BUTTONS] = state.showPostActionButtons
    this[RippoPreferenceKeys.SHOW_POST_FAVORITE_BUTTON] = state.showPostFavoriteButton
    this[RippoPreferenceKeys.SHOW_POST_NAME_ICONS] = state.showPostNameIcons
    this[RippoPreferenceKeys.NAV_BAR_MODE] = state.navBarMode
    this[RippoPreferenceKeys.HIDE_NAV_BAR_ON_SCROLL] = state.hideNavBarOnScroll
    this[RippoPreferenceKeys.KEEP_TITLE_ON_SCROLL] = state.keepTitleOnScroll
    this[RippoPreferenceKeys.HOME_FAB_MODE] = state.homeFabMode
    this[RippoPreferenceKeys.HIDE_HOT_BLOCK] = state.hideHotBlock
    this[RippoPreferenceKeys.HIDE_HOT_SEARCH_BLOCK] = state.hideHotSearchBlock
    this[RippoPreferenceKeys.BOTTOM_TAB_SHOW_DISCOVER] = state.bottomTabShowDiscover
    this[RippoPreferenceKeys.BOTTOM_TAB_SHOW_PROFILE] = state.bottomTabShowProfile
    this[RippoPreferenceKeys.DRAWER_FROM_LEFT] = state.drawerFromLeft
    this[RippoPreferenceKeys.DRAWER_COVER_STYLE] = state.drawerCoverStyle
    this[RippoPreferenceKeys.FAB_LEFT] = state.fabLeft
    this[RippoPreferenceKeys.HIDE_FREQUENT_VISITS] = state.hideFrequentVisits
    this[RippoPreferenceKeys.HOME_TIMELINE_COUNT] = state.homeTimelineCount
    this[RippoPreferenceKeys.IMPROVE_LARGE_IMAGE_QUALITY] = state.improveLargeImageQuality
    this[RippoPreferenceKeys.HAPTIC_FEEDBACK_ENABLED] = state.hapticFeedbackEnabled
    this[RippoPreferenceKeys.LIKE_FAILURE_TOAST_ENABLED] = state.likeFailureToastEnabled
    this[RippoPreferenceKeys.DETAIL_TAB_SWIPE_ENABLED] = state.detailTabSwipeEnabled
    this[RippoPreferenceKeys.QUICK_REPOST_ENABLED] = state.quickRepostEnabled
    this[RippoPreferenceKeys.DIRECT_MESSAGE_ENTER_TO_SEND] = state.directMessageEnterToSend
    this[RippoPreferenceKeys.BLOCK_SUBSCRIPTION_MESSAGES] = state.blockSubscriptionMessages
    this[RippoPreferenceKeys.BADGE_REMINDER_TYPES] = state.badgeReminderTypes
    this[RippoPreferenceKeys.RECORD_HOT_SEARCH_HISTORY] = state.recordHotSearchHistory
    this[RippoPreferenceKeys.PREVIEW_HOT_COMMENTS] = state.previewHotComments
    this[RippoPreferenceKeys.PINNED_GROUP_IDS] = encodeCsvList(state.pinnedGroupIds)
    this[RippoPreferenceKeys.HOT_SEARCH_HISTORY] = encodeHistoryList(state.hotSearchHistory)
    this[RippoPreferenceKeys.IP_LOCATION_POSITION] = state.ipLocationPosition.key
    this[RippoPreferenceKeys.DETAIL_COMMENT_FOCUS_ON_ENTER] = state.detailCommentFocusOnEnter
    this[RippoPreferenceKeys.DISABLE_VIDEO_AUTO_ROTATE] = state.disableVideoAutoRotate
    this[RippoPreferenceKeys.HIDE_MEDIA_TOP_BAR_BY_DEFAULT] = state.hideMediaTopBarByDefault
    this[RippoPreferenceKeys.DUAL_CAPSULE_TOP_BAR] = state.dualCapsuleTopBar
    this[RippoPreferenceKeys.IMMERSIVE_STATUS_BAR] = state.immersiveStatusBar
    this[RippoPreferenceKeys.NAV_BAR_FOLLOW_THEME_COLOR] = state.navBarFollowThemeColor
    this[RippoPreferenceKeys.FAST_SCROLL_ENABLED] = state.fastScrollEnabled
    this[RippoPreferenceKeys.PIP_CLOSE_BUTTON_ON_LEFT] = state.pipCloseButtonOnLeft
    this[RippoPreferenceKeys.HIDE_SHARE_FRIEND_LIST] = state.hideShareFriendList
}

/**
 * 抽屉菜单顺序 / 隐藏项统一用 CSV 字符串存 DataStore：`a,b,c`。
 * 空串解析为空列表（调用方按默认顺序/全部显示处理）。
 */
internal fun encodeCsvList(items: List<String>): String =
    items.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")

internal fun parseCsvList(raw: String?): List<String> =
    raw?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.distinct()
        ?: emptyList()

/** 热搜历史使用换行符分隔，避免词条含英文逗号时被错误拆分。 */
internal fun encodeHistoryList(items: List<String>): String =
    items.map { it.replace('\n', ' ').replace('\r', ' ').trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .joinToString("\n")

internal fun parseHistoryList(raw: String?): List<String> =
    raw?.split('\n')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.distinct()
        ?: emptyList()

internal fun encodeVisibleTabs(tabs: List<BottomTab>): String {
    val normalized = tabs.ifEmpty { listOf(BottomTab.HOME) }.distinct()
    return normalized.joinToString(separator = ",") { it.name }
}

private fun parseVisibleTabs(raw: String?, fallback: List<BottomTab>): List<BottomTab> {
    if (raw.isNullOrBlank()) return fallback
    val parsed = raw.split(',')
        .mapNotNull { token ->
            val trimmed = token.trim()
            if (trimmed.isEmpty()) null
            else runCatching { BottomTab.valueOf(trimmed) }.getOrNull()
        }
        .distinct()
    return parsed.ifEmpty { fallback }
}

private inline fun <reified T : Enum<T>> parseEnumOrDefault(raw: String?, default: T): T {
    if (raw.isNullOrBlank()) return default
    return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
}
