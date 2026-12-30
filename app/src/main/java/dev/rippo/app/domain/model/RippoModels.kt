package dev.rippo.app.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED_BLACK }
enum class DensityMode { COMPACT, STANDARD, COMFORTABLE }
enum class BottomTab { HOME, GROUPS, MESSAGE, DISCOVER, PROFILE }
enum class MediaType { IMAGE, GIF, LIVE_PHOTO, VIDEO }
enum class FilterScope { POST, REPOST, COMMENT }
enum class CommentSort { HOT, TIME }

/**
 * R3-3 Compose 稳定性约定：RippoUser / RippoMedia / RippoPageCard / RippoPost / RippoComment
 * 全部字段为 val，`List` 字段（media/topics/hotCommentPreviews/subComments）一律只读且整体替换、
 * 不在原地增删，因此可安全标注 `@Immutable`（等价声明见 app/compose_compiler_config.conf）。
 * 序列化字段名与顺序保持不变。
 */
@Serializable
@Immutable
data class RippoUser(
    val id: String,
    val screenName: String,
    val avatarUrl: String = "",
    val verified: Boolean = false,
    val verifiedReason: String = "",
    /** 备注名（用户给作者设置的备注，非空时优先展示）。 */
    val remark: String = "",
    /** -1 = 无认证；0 = 个人认证（可配合 verifiedTypeExt 呈金 V）；1..8 = 机构蓝 V。 */
    val verifiedType: Int = -1,
    val verifiedTypeExt: Int = 0,
    /** 会员等级：mbType > 2 且 mbRank > 0 时展示 VIP/SVIP/VVIP 胶囊。 */
    val mbRank: Int = 0,
    val mbType: Int = 0,
    val svip: Int = 0,
    val vvip: Int = 0
)

@Serializable
@Immutable
data class RippoMedia(
    val id: String,
    val type: MediaType,
    val thumbnailUrl: String,
    val originalUrl: String,
    val liveVideoUrl: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val durationSec: Int = 0,
    /** 多码率视频流：空串表示该档位未下发，播放器回退 originalUrl。 */
    val sdStreamUrl: String = "",
    val hdStreamUrl: String = "",
    val fullHdStreamUrl: String = ""
)

@Serializable
@Immutable
data class RippoPageCard(
    val title: String = "",
    val pagePicUrl: String = "",
    val pageUrl: String = "",
    val objectType: String = ""
)

@Serializable
@Immutable
data class RippoPost(
    val id: String,
    val author: RippoUser,
    val text: String,
    val rawHtml: String = "",
    val createdAt: String,
    val source: String = "",
    val media: List<RippoMedia> = emptyList(),
    val retweetedPost: RippoPost? = null,
    val repostsCount: Int = 0,
    val commentsCount: Int = 0,
    val likesCount: Int = 0,
    val isLiked: Boolean = false,
    val isFavorited: Boolean = false,
    val isAdOrPromoted: Boolean = false,
    val topics: List<String> = emptyList(),
    val mid: String = "",
    val mblogid: String = "",
    val isLongText: Boolean = false,
    val regionName: String = "",
    val isEdited: Boolean = false,
    val isTop: Boolean = false,
    val pageCard: RippoPageCard? = null,
    val superTopicTag: String = "",
    /** 编辑次数 / 最后一次编辑时间。 */
    val editCount: Int = 0,
    val editAt: String = "",
    /** 定位 POI 名称与链接（tag_struct 的 POI 标签或 page_info place 兜底）。 */
    val poiName: String = "",
    val poiUrl: String = "",
    /** 标题提示（如「置顶」「好友赞过」「热门」）。 */
    val titleText: String = "",
    val visibleType: Int = 0,
    /** 已删除 / 不可查看的原博守卫：不压栈、不触发评论接口。 */
    val isDeleted: Boolean = false,
    /** 热评预览文案（最多 2 条，形如「昵称：内容」）。 */
    val hotCommentPreviews: List<String> = emptyList()
) {
    /** 可点进原博正文/评论区的原博守卫：已删除、空 id 或空作者均不可导航。 */
    val isNavigable: Boolean
        get() = !isDeleted && id.isNotBlank() && author.id.isNotBlank()
}

@Serializable
@Immutable
data class RippoComment(
    val id: String,
    val author: RippoUser,
    val text: String,
    val createdAt: String,
    val likesCount: Int = 0,
    val isLiked: Boolean = false,
    val image: RippoMedia? = null,
    val subComments: List<RippoComment> = emptyList(),
    /** 评论者 IP 属地（已规范化，不含「IP属地：」前缀）。 */
    val regionName: String = "",
    /** 粉丝牌文本（如 铁粉 / 金粉 / 钻粉），无则空。 */
    val fanBadgeText: String = ""
)

@Serializable
data class FeedGroup(
    val id: String,
    val title: String,
    val isSystem: Boolean = false
)

@Serializable
data class KeywordRule(
    val text: String,
    val scopes: Set<FilterScope> = setOf(FilterScope.POST, FilterScope.REPOST, FilterScope.COMMENT),
    val enabled: Boolean = true
)

@Serializable
data class MutedUser(
    val uid: String,
    val name: String,
    val enabled: Boolean = true
)

@Serializable
data class FilterConfig(
    val hideAds: Boolean = true,
    val hideHotSearch: Boolean = false,
    val hideRecommendations: Boolean = true,
    val keywords: List<KeywordRule> = emptyList(),
    val mutedUsers: List<MutedUser> = emptyList(),
    val mutedTopics: List<String> = emptyList(),
    val mutedSources: List<String> = emptyList()
)

@Serializable
data class RippoPreferencesState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val densityMode: DensityMode = DensityMode.COMPACT,
    val fontScale: Float = 1.0f,
    val lineHeightMultiplier: Float = 1.35f,
    val showAbsoluteTime: Boolean = false,
    val showSourceTail: Boolean = true,
    /** W5C-2：默认 3-Tab 重组为 首页 / 分组 / 消息（发现、我的改为默认关闭的可选栏位）。 */
    val visibleTabs: List<BottomTab> = listOf(BottomTab.HOME, BottomTab.GROUPS, BottomTab.MESSAGE),
    val startupTab: BottomTab = BottomTab.HOME,
    val autoHideTopBar: Boolean = true,
    /** 底栏 40dp Share 纯图标模式（默认 false = 50dp 紧凑栏，图标 + 文字）。 */
    val bottomBarIconOnly: Boolean = false,
    val doubleTapHomeRefresh: Boolean = true,
    val unwatermarkedOriginalSave: Boolean = true,
    val autoPlayLivePhoto: Boolean = true,
    val defaultVideoSpeed: Float = 1.0f,
    /** 默认视频画质（VideoQuality 的 name：SD / HD / FULL_HD）。 */
    val defaultVideoQuality: String = "HD",
    /** 长按视频加速倍速（2.0× 或 3.0×）。 */
    val longPressVideoSpeed: Float = 2.0f,
    /** 视频双击分区快进/暂停开关。 */
    val videoDoubleTapSeekEnabled: Boolean = true,
    /** 全站动效速度缩放（0.75 快 / 1.0 标准 / 1.35 舒缓 / 0 关闭）。 */
    val animationSpeedScale: Float = 1.0f,
    /** 预测性返回总开关（Android 14+）。 */
    val predictiveBackEnabled: Boolean = true,
    val historyRetentionDays: Int = 30,
    /** 侧边栏菜单自定义顺序（DrawerMenuEntry.id 列表；空 = 默认顺序）。 */
    val drawerMenuOrder: List<String> = emptyList(),
    /** 侧边栏菜单隐藏项（DrawerMenuEntry.id 列表；锁定项忽略）。 */
    val drawerMenuHidden: List<String> = emptyList(),

    // ---- W5D-2 基本设置 / 阅读习惯 ----
    /** 「防止重复保存图片」：按稳定文件名先查重，已存在则复用。 */
    val preventDuplicateImageSave: Boolean = false,
    /** 「点击图片返回」：看图时单击图片直接退出。 */
    val clickImageToReturn: Boolean = true,
    /** 「拖拽图片返回」：看图时下拉图片关闭。 */
    val dragImageToReturn: Boolean = true,
    /** 二级页面滑动后退方向策略：BOTH / RIGHT（predictiveBackEnabled=false 视为禁用）。 */
    val predictiveBackDirection: String = "BOTH",
    /** 默认夜间主题：DARK_SLATE / AMOLED_BLACK。 */
    val defaultNightTheme: String = "DARK_SLATE",
    val nightModeFollowSystem: Boolean = true,
    val imageAdaptNightMode: Boolean = false,
    val likeByLongPress: Boolean = false,
    val showRecentlyLiked: Boolean = true,
    val autoRefreshOnLaunch: Boolean = true,
    val autoRefreshOnGroupSwitch: Boolean = true,
    /** 重复点击首页 Tab 行为：SCROLL_TO_TOP / REFRESH。 */
    val homeTabReselectAction: String = "SCROLL_TO_TOP",
    val commentThreadDisplay: Boolean = true,
    /** 微博图片加载质量：AUTO / SAVER / HIGH / ORIGINAL。 */
    val imageLoadQuality: String = "AUTO",

    // ---- W5E-1 主题风格 ----
    val themeAccentPalette: String = "rippo_blue",
    val normalAccentFollowsTheme: Boolean = false,
    val normalTitleBarFollowsTheme: Boolean = false,
    val nightBackground: String = "slate",
    val autoNightEnabled: Boolean = false,
    val nightStartMinute: Int = 1320,
    val nightEndMinute: Int = 360,

    // ---- W5E-2 单手握持与微博样式进阶 ----
    /** 调整头像样式：CIRCLE / ROUNDED / HIDDEN。 */
    val postAvatarStyle: String = "CIRCLE",
    /** 微博左侧保留空白空间（正文与媒体对齐昵称列）。 */
    val postLeftIndent: Boolean = false,
    /** 微博名字加粗。 */
    val postNameBold: Boolean = false,
    /** 微博名字跟随主题颜色。 */
    val postNameFollowsTheme: Boolean = false,
    /** 同时显示备注和名字（`备注 (原名)`）。 */
    val showRemarkWithName: Boolean = false,
    /** 使用卡片风格的分割线。 */
    val cardStyleDivider: Boolean = false,

    // ---- W5E-3 浏览器、媒体进阶、阅读与消息细节 ----
    /** 视频播放默认全屏。 */
    val videoPlayDefaultFullscreen: Boolean = false,
    /** 禁止视频手势控制。 */
    val videoGestureControlDisabled: Boolean = false,
    /** 视频播放完毕后自动关闭。 */
    val videoAutoCloseOnEnd: Boolean = false,
    /** 图片保存相对路径（MediaStore RELATIVE_PATH）。 */
    val imageSavePath: String = "Pictures/Rippo",
    /** 视频保存相对路径（MediaStore RELATIVE_PATH）。 */
    val videoSavePath: String = "Movies/Rippo",
    /** 使用内置浏览器。 */
    val useInAppBrowser: Boolean = false,
    /** 使用 Custom Tabs（外部浏览器标题栏跟随主题色）。 */
    val useCustomTabs: Boolean = false,
    /** 强制内置浏览器跟随夜间模式。 */
    val forceInAppBrowserNightMode: Boolean = false,
    /** 优化内置浏览器短链跳转。 */
    val optimizeInAppBrowserShortLinks: Boolean = true,
    /** 图片上传的默认质量：ORIGINAL / HIGH / SAVER。 */
    val uploadImageQuality: String = "ORIGINAL",
    /** 显示评论图片：FOLLOW_POST / ALWAYS / WIFI_ONLY / NEVER。 */
    val displayCommentImages: String = "FOLLOW_POST",
    /** 楼中楼评论优先按时间排序。 */
    val commentThreadTimeFirst: Boolean = false,
    /** 首页按返回键直接退出。 */
    val homeBackExitDirectly: Boolean = false,

    // ---- W5D-2 剩余设置项：流量与媒体 / 微博样式 / 布局样式 ----
    /** 预读模式：接近列表底部时提前加载下一页。 */
    val preloadEnabled: Boolean = false,
    /** 预读阈值：剩余条数 <= 该值时提前预加载。 */
    val preloadThreshold: Int = 5,
    /** 自动播放视频和动图：NEVER / WIFI / ALWAYS。 */
    val autoPlayMediaMode: String = "WIFI",
    /** 微博使用卡片风格（圆角分组卡片 vs 紧凑平铺细分割线）。 */
    val postCardStyle: Boolean = true,
    /** 微博显示选项按钮（关闭后隐藏卡片底部转评赞条）。 */
    val showPostActionButtons: Boolean = true,
    /** 同时显示微博收藏按钮。 */
    val showPostFavoriteButton: Boolean = true,
    /** 微博名字后面显示图标（V 标与 VIP/SVIP/VVIP 胶囊总控）。 */
    val showPostNameIcons: Boolean = true,
    /** 导航栏模式：BOTTOM（底栏）/ HIDDEN（不显示）。 */
    val navBarMode: String = "BOTTOM",
    /** 滑动时隐藏导航栏。 */
    val hideNavBarOnScroll: Boolean = true,
    /** 滑动时不隐藏标题（滚动时顶栏标题常驻）。 */
    val keepTitleOnScroll: Boolean = false,
    /** 首页 FAB 按钮：COMPOSE / REFRESH / TOP / HIDDEN。 */
    val homeFabMode: String = "HIDDEN",
    /** 隐藏热门板块。 */
    val hideHotBlock: Boolean = false,
    /** 隐藏热门搜索。 */
    val hideHotSearchBlock: Boolean = false,
    /** 底栏可选标签：发现。 */
    val bottomTabShowDiscover: Boolean = false,
    /** 底栏可选标签：我的。 */
    val bottomTabShowProfile: Boolean = false,

    // ---- W5E-2b / W5E-3b 单手握持、媒体与消息进阶 ----
    /** 首页抽屉菜单从左侧展开（false = 从右侧单手呼出）。 */
    val drawerFromLeft: Boolean = true,
    /** 侧栏封面：THEME 跟随主题 / SOLID 纯色 / GEOMETRIC 极简斜纹几何底纹。 */
    val drawerCoverStyle: String = "THEME",
    /** FAB 左侧显示（左手握持友好）。 */
    val fabLeft: Boolean = false,
    /** 隐藏经常访问。 */
    val hideFrequentVisits: Boolean = false,
    /** 首页加载微博时的条数：AUTO / 20 / 30 / 50。 */
    val homeTimelineCount: String = "AUTO",
    /** 改善查看大图时的显示质量（ARGB_8888 高精度解码）。 */
    val improveLargeImageQuality: Boolean = false,
    /** 振动反馈总开关。 */
    val hapticFeedbackEnabled: Boolean = true,
    /** 开启点赞失败提示。 */
    val likeFailureToastEnabled: Boolean = false,
    /** 开启微博正文页 Tab 滑动切换。 */
    val detailTabSwipeEnabled: Boolean = false,
    /** 开启微博快转。 */
    val quickRepostEnabled: Boolean = false,
    /** 私信回车发送消息。 */
    val directMessageEnterToSend: Boolean = false,
    /** 消息页屏蔽订阅类私信。 */
    val blockSubscriptionMessages: Boolean = false,
    /** 数字红点提醒类型（CSV：COMMENTS,MENTIONS,LIKES）。 */
    val badgeReminderTypes: String = "COMMENTS,MENTIONS,LIKES",
    /** 记录热搜历史。 */
    val recordHotSearchHistory: Boolean = true,
    /** 信息流卡片预览热门评论（最多 2 条）。 */
    val previewHotComments: Boolean = false,
    /** 分组页置顶的自定义分组 ID 列表。 */
    val pinnedGroupIds: List<String> = emptyList(),
    /** 最近点击的热搜历史词条（最多 12 条）。 */
    val hotSearchHistory: List<String> = emptyList(),
    /** V5 Wave 6C：IP 属地显示位置（默认头栏元信息；由 RippoPreferences 持久化）。 */
    val ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    /** V5 Wave 6D：点卡片评论图标进详情页时自动聚焦评论输入框（默认关 = 仅定位评论区）。 */
    val detailCommentFocusOnEnter: Boolean = false,
    /** P2：禁用视频自动旋转（默认关）。 */
    val disableVideoAutoRotate: Boolean = false,
    /** P2：看图/视频默认隐藏顶栏（默认关）。 */
    val hideMediaTopBarByDefault: Boolean = false,
    /** P2：首页双胶囊顶栏（默认关）。 */
    val dualCapsuleTopBar: Boolean = false,
    /** V6.3：沉浸式状态栏（默认开）。 */
    val immersiveStatusBar: Boolean = true,
    /** V6.3：虚拟导航栏跟随主题颜色（默认开）。 */
    val navBarFollowThemeColor: Boolean = true,
    /** V6.3：开启快速拖动（默认关）。 */
    val fastScrollEnabled: Boolean = false,
    /** V6.3：悬浮窗视频关闭按钮左侧显示（默认关）。 */
    val pipCloseButtonOnLeft: Boolean = false,
    /** V6.3：隐藏分享菜单的好友列表（默认关）。 */
    val hideShareFriendList: Boolean = false,
)

@Serializable
data class BackupEnvelope(
    val schemaVersion: Int = 1,
    val exportedAt: String,
    val app: String = "Rippo",
    val preferences: RippoPreferencesState = RippoPreferencesState(),
    val filters: FilterConfig = FilterConfig()
)
