package dev.rippo.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.designsystem.RippoAvatarStyle
import dev.rippo.app.core.designsystem.RippoMediaGrid
import dev.rippo.app.core.designsystem.RippoRichText
import dev.rippo.app.core.designsystem.WeiboTimeFormatter
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.model.UiDensityMode
import dev.rippo.app.core.model.UiMedia
import dev.rippo.app.core.model.UiPost
import dev.rippo.app.core.theme.RippoResolvedTheme
import dev.rippo.app.core.theme.LocalRippoDensity
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPageCard
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.net.URI

/**
 * Share 级全信息微博卡片（REBUILD_PLAN_V2 §3.3）：
 * 1) 两行头栏：RippoAvatar（含认证角标）+ 粗体昵称；次行时间 + 属地 + 来源小尾巴（V5 三档属地，默认头栏）；
 * 2) RippoRichText 正文（长文折叠「…查看全文」展开）+ 正文下方紧凑单行超话标签；
 * 3) RippoMediaGrid 媒体（点击回调直开看图器/视频页）+ pageCard 精炼链接/文章卡（有则显）；
 * 4) 转发原博浅底圆角块：原博昵称前缀 + 富文本 + 媒体/卡片 + 底部紧凑统计（转发 | 评论 | 点赞 + 已编辑）；
 * 5) 36dp 全宽 5 等分操作条：转发 / 评论 / 点赞 / 收藏 / ⋯（点击或长按呼出快捷屏蔽与复制）。
 *
 * 双重载共用同一实现：领域版 [PostCard]（RippoPost）是信息流主路径，字段最全；
 * UiPost 版为兼容重载（搜索结果页/样例/既有测试仍在用），UiPost 模型缺失的
 * regionName/isEdited/isTop/pageCard/superTopicTag/isLongText/rawHtml/视频时长
 * 在该路径下取默认空值，操作条保留旧「转发 N」文字契约。
 */

/** 头栏次行元信息：时间 · 来自 X · IP 属地：Y · 置顶 · 已编辑（空项自动省略）。 */
fun postCardMetaLine(
    createdAt: String,
    source: String,
    regionName: String,
    isTop: Boolean,
    isEdited: Boolean,
    showAbsoluteTime: Boolean = false,
): String {
    val parts = mutableListOf<String>()
    val time = WeiboTimeFormatter.format(createdAt, showAbsoluteTime = showAbsoluteTime).trim()
    if (time.isNotEmpty()) parts += time
    val src = source.trim()
    if (src.isNotEmpty()) parts += if (src.startsWith("来自")) src else "来自 $src"
    if (regionName.isNotBlank()) {
        val region = regionName.trim()
        parts += if (region.startsWith("发布于")) region else "IP 属地：$region"
    }
    if (isTop) parts += "置顶"
    if (isEdited) parts += "已编辑"
    return parts.joinToString(" · ")
}

fun postCardMetaLine(post: RippoPost, showAbsoluteTime: Boolean = false): String =
    postCardMetaLine(
        createdAt = post.createdAt,
        source = post.source,
        regionName = post.regionName,
        isTop = post.isTop,
        isEdited = post.isEdited,
        showAbsoluteTime = showAbsoluteTime,
    )

/**
 * 头栏第 2 行（严格防挤压）：只渲染 `<时间>  来自 <设备>`，受 showSourceTail 控制。
 * 该函数为 HEADER_SUBLINE 之外档位（FOOTER_ABOVE / HIDDEN）的兼容行。
 */
fun postCardSubLine(
    createdAt: String,
    source: String,
    showAbsoluteTime: Boolean = false,
    showSourceTail: Boolean = true,
): String {
    val time = WeiboTimeFormatter.format(createdAt, showAbsoluteTime = showAbsoluteTime).trim()
    val src = source.trim()
    if (!showSourceTail || src.isEmpty()) return time
    val sourceText = if (src.startsWith("来自")) src else "来自 $src"
    return if (time.isEmpty()) sourceText else "$time  $sourceText"
}

/** W6C：属地文案清洗（去掉「发布于 / IP 属地：」前缀，返回裸属地名）。 */
fun postCardRegionLabel(regionName: String): String {
    var region = regionName.trim()
    listOf("发布于", "IP 属地：", "IP属地：", "IP 属地:", "IP属地:").forEach { prefix ->
        if (region.startsWith(prefix)) region = region.removePrefix(prefix).trim()
    }
    return region
}

/**
 * W6C HEADER_SUBLINE 头栏第二行：`时间 · 属地 · 来自 设备`。
 * 属地排在来源尾巴之前：单行 Ellipsis 时先截掉长设备名，保住时间与属地。
 */
fun postCardHeaderLocationSubLine(
    createdAt: String,
    source: String,
    regionName: String,
    showAbsoluteTime: Boolean = false,
    showSourceTail: Boolean = true,
): String {
    val time = WeiboTimeFormatter.format(createdAt, showAbsoluteTime = showAbsoluteTime).trim()
    val region = postCardRegionLabel(regionName)
    val src = source.trim()
    val sourceText = if (src.isEmpty()) "" else if (src.startsWith("来自")) src else "来自 $src"
    return listOfNotNull(
        time.ifEmpty { null },
        region.ifEmpty { null },
        sourceText.takeIf { showSourceTail && it.isNotEmpty() },
    ).joinToString(" · ")
}

/**
 * W6C 底栏上方元信息行文案：`属地 · POI · 已编辑`（无内容返回空串；pin 图标由 UI 另画）。
 * POI 与「已编辑」按 V5 文档归属该行，避免与头栏/独立 POI 芯片重复展示。
 */
fun postCardFooterMetaLine(
    regionName: String,
    isEdited: Boolean,
    poiName: String = "",
): String {
    val parts = mutableListOf<String>()
    val region = postCardRegionLabel(regionName)
    if (region.isNotEmpty()) parts += region
    val poi = poiName.trim()
    if (poi.isNotEmpty()) parts += poi
    if (isEdited) parts += "已编辑"
    return parts.joinToString(" · ")
}

/** 会员等级胶囊文案：仅 mbType > 2 且 mbRank > 0 显示，优先级 VVIP > SVIP > VIP。 */
fun postCardVipBadge(mbType: Int, mbRank: Int, svip: Int = 0, vvip: Int = 0): String? {
    if (mbType <= 2 || mbRank <= 0) return null
    return when {
        vvip > 0 -> "VVIP"
        svip > 0 -> "SVIP"
        else -> "VIP"
    }
}

/** 转发块底部紧凑统计：转发 7 | 评论 3 | 点赞 18（+ 置顶 / 已编辑）。 */
fun postCardRetweetStatsLine(
    repostsCount: Int,
    commentsCount: Int,
    likesCount: Int,
    isTop: Boolean,
    isEdited: Boolean,
): String {
    val base = "转发 ${postCardFormatCount(repostsCount)} | 评论 ${postCardFormatCount(commentsCount)} | 点赞 ${postCardFormatCount(likesCount)}"
    return buildString {
        append(base)
        if (isTop) append(" 置顶")
        if (isEdited) append(" 已编辑")
    }
}

fun postCardRetweetStatsLine(origin: RippoPost): String =
    postCardRetweetStatsLine(
        repostsCount = origin.repostsCount,
        commentsCount = origin.commentsCount,
        likesCount = origin.likesCount,
        isTop = origin.isTop,
        isEdited = origin.isEdited,
    )

/** 乐观赞计数：本地状态与服务端快照不一致时按差值增减，结果不低于 0。 */
fun postCardLikeDisplayedCount(serverCount: Int, serverLiked: Boolean, localLiked: Boolean): Int {
    val delta = when {
        localLiked == serverLiked -> 0
        localLiked -> 1
        else -> -1
    }
    return (serverCount + delta).coerceAtLeast(0)
}

/** 超话标签展示文案：统一成 `#话题#` 形态（已有井号则原样保留）。 */
fun postCardSuperTopicLabel(superTopicTag: String): String {
    val trimmed = superTopicTag.trim()
    if (trimmed.isEmpty()) return ""
    val bare = trimmed.trim('#').trim()
    return if (bare.isEmpty()) trimmed else "#$bare#"
}

/**
 * 头栏昵称文案（W5E-2「同时显示备注和名字」）：默认沿用现状（备注优先，无备注用原名）；
 * 开启后两者并存显示 `备注 (原名)`（备注或原名缺失、两者相同时退回现状）。
 */
fun postCardDisplayName(remark: String, screenName: String, showRemarkWithName: Boolean = false): String {
    if (showRemarkWithName && remark.isNotBlank() && screenName.isNotBlank() && remark != screenName) {
        return "$remark ($screenName)"
    }
    return remark.ifBlank { screenName }
}

/**
 * W5E-2「微博左侧保留空白空间」的正文左缩进：与昵称列对齐（头像宽 + 头像/昵称间距）。
 * 隐藏头像时昵称列回到最左，不再缩进。
 */
fun postCardContentLeftIndent(
    avatarSize: Dp,
    avatarStyle: RippoAvatarStyle = RippoAvatarStyle.CIRCLE,
    postLeftIndent: Boolean = false,
): Dp = if (postLeftIndent && avatarStyle != RippoAvatarStyle.HIDDEN) avatarSize + POST_CARD_AVATAR_GAP else 0.dp

/** 点赞防误触守卫：开启「点赞通过长按触发」时单击不触发点赞。 */
fun postCardShouldTriggerLikeOnClick(likeByLongPress: Boolean): Boolean = !likeByLongPress

internal const val POST_CARD_LIKE_LONG_PRESS_HINT = "已开启长按点赞防误触"

/** 头像列与昵称列之间的固定间距（头栏 Spacer 与左侧留白共用同一基准，对齐 Share 10–12dp 节奏）。 */
val POST_CARD_AVATAR_GAP: Dp = 10.dp

// ---- V5 Wave 6C：Share 级卡片节奏 / 微缩角标 / 全宽底栏规格（仅此卡片刻度，不扩散到其它组件） ----
val POST_CARD_AVATAR_SIZE_COMPACT: Dp = 40.dp
val POST_CARD_AVATAR_SIZE_STANDARD: Dp = 42.dp
val POST_CARD_AUTHOR_META_GAP: Dp = 2.dp
val POST_CARD_META_BODY_GAP: Dp = 8.dp
val POST_CARD_BODY_MEDIA_GAP: Dp = 8.dp
val POST_CARD_RETWEET_ACTION_GAP: Dp = 6.dp
val POST_CARD_ACTION_ICON_SIZE: Dp = 16.5.dp
val POST_CARD_ACTION_ICON_TEXT_GAP: Dp = 4.dp
val POST_CARD_ACTION_COUNT_FONT_SIZE = 12.sp
// V5.1：360dp 宽 + 字体放大场景下 5 等分槽位防折行（保留上方公开常量兼容既有测试契约）。
internal val POST_CARD_ACTION_ITEM_HORIZONTAL_PADDING: Dp = 2.dp
internal val POST_CARD_ACTION_ITEM_ICON_TEXT_GAP: Dp = 3.dp
internal val POST_CARD_ACTION_ITEM_COUNT_FONT_SIZE = 11.sp
val POST_CARD_VIP_BADGE_FONT_SIZE = 9.sp
val POST_CARD_VIP_BADGE_MAX_HEIGHT: Dp = 14.dp
val POST_CARD_VIP_BADGE_CORNER_RADIUS: Dp = 4.dp
val POST_CARD_VIP_BADGE_HORIZONTAL_PADDING: Dp = 3.5.dp
val POST_CARD_VIP_BADGE_VERTICAL_PADDING: Dp = 0.5.dp
val POST_CARD_TAG_FONT_SIZE = 10.sp
val POST_CARD_TAG_CORNER_RADIUS: Dp = 4.dp
val POST_CARD_LOCATION_ICON_SIZE: Dp = 12.dp
val POST_CARD_FOOTER_META_FONT_SIZE = 11.sp

// ---- V6.3 Share 级透气版式节奏（新增独立常量，保留上方既有公开常量以兼容既有契约） ----
internal val POST_CARD_CONTENT_HORIZONTAL_PADDING: Dp = 16.dp
internal val POST_CARD_TOP_PADDING_NO_BANNER: Dp = 14.dp
internal val POST_CARD_BOTTOM_PADDING_WITH_ACTIONS: Dp = 6.dp
internal val POST_CARD_BOTTOM_PADDING_NO_ACTIONS: Dp = 14.dp
internal val POST_CARD_BANNER_VERTICAL_PADDING: Dp = 10.dp
internal val POST_CARD_BANNER_ICON_SIZE: Dp = 15.dp
internal val POST_CARD_BANNER_ICON_TEXT_GAP: Dp = 6.dp
internal val POST_CARD_BANNER_FONT_SIZE = 12.5.sp
internal val POST_CARD_BANNER_HEADER_GAP: Dp = 12.dp
internal val POST_CARD_HEADER_BODY_GAP: Dp = 11.dp
internal val POST_CARD_CONTENT_SECTION_GAP: Dp = 10.dp
internal val POST_CARD_CONTENT_ACTION_GAP: Dp = 10.dp
internal val POST_CARD_HEADER_BADGE_GAP: Dp = 6.dp
internal val POST_CARD_ACTION_BAR_MIN_HEIGHT: Dp = 44.dp

// ---- V6.4 字体与 UI 图标比例联动（保持上方公开常量不变以兼容既有测试契约） ----
internal const val POST_CARD_BASELINE_BODY_SP: Float = 15f
internal const val POST_CARD_SCALED_ACTION_ICON_BASE_DP: Float = 19f
internal const val POST_CARD_SCALED_ACTION_COUNT_BASE_SP: Float = 13f
internal const val POST_CARD_ACTION_BAR_HORIZONTAL_PADDING_DP: Float = 8f

internal data class PostCardScaleMetrics(
    val effectiveBodySp: Float,
    val spDivisor: Float,
    val rawScale: Float,
    val uiScale: Float,
    val avatarScale: Float,
    val bodyFontSizeSp: Float,
    val actionIconSize: Dp,
    val actionCountFontSizeSp: Float,
    val actionIconTextGap: Dp,
    val actionBarHeight: Dp,
    val authorFontSizeSp: Float,
    val metaFontSizeSp: Float,
    val bannerFontSizeSp: Float,
    val bannerIconSize: Dp,
    val verifiedBadgeSize: Dp,
    val vipBadgeFontSizeSp: Float,
    val vipBadgeMaxHeight: Dp,
    val locationIconSize: Dp,
    val footerMetaFontSizeSp: Float,
    val repostBodyFontSizeSp: Float,
    val avatarSize: Dp,
)

/**
 * V6.4：基于正文字号（基准 15sp）的和谐缩放比例，驱动底部 5 按钮图标、计数、头像、昵称、
 * 元信息与可见性横幅同比缩放，并避免在 LocalDensity.fontScale 之上对 sp 二次叠乘。
 */
internal fun postCardScaleMetrics(
    baseBodySp: Float,
    densityFontScale: Float,
    explicitFontSizeSp: Float? = null,
    baseAvatarSize: Dp = POST_CARD_AVATAR_SIZE_COMPACT,
    baseActionBarHeight: Dp = POST_CARD_ACTION_BAR_MIN_HEIGHT,
): PostCardScaleMetrics {
    val spDivisor = if (densityFontScale.isFinite() && densityFontScale > 0f) {
        densityFontScale.coerceIn(0.85f, 2.2f)
    } else {
        1f
    }
    val hasExplicit = explicitFontSizeSp != null && explicitFontSizeSp.isFinite() && explicitFontSizeSp > 0f
    val effectiveBodySp = if (hasExplicit) {
        explicitFontSizeSp!!.coerceIn(12f, 26f)
    } else {
        (baseBodySp * spDivisor).coerceIn(12f, 34f)
    }
    val rawScale = (effectiveBodySp / POST_CARD_BASELINE_BODY_SP).coerceIn(0.86f, 1.35f)
    val uiScale = (1f + (rawScale - 1f) * 0.85f).coerceIn(0.88f, 1.30f)
    val avatarScale = (1f + (rawScale - 1f) * 0.45f).coerceIn(0.90f, 1.20f)
    val badgeScale = if (rawScale <= 1f) 1f else (1f + (rawScale - 1f) * 0.5f).coerceAtMost(1.20f)
    val bodySp = if (hasExplicit) effectiveBodySp / spDivisor else baseBodySp
    val repostEffectiveSp = (effectiveBodySp - 1f).coerceAtLeast(12f)
    return PostCardScaleMetrics(
        effectiveBodySp = effectiveBodySp,
        spDivisor = spDivisor,
        rawScale = rawScale,
        uiScale = uiScale,
        avatarScale = avatarScale,
        bodyFontSizeSp = bodySp,
        actionIconSize = (POST_CARD_SCALED_ACTION_ICON_BASE_DP * uiScale).dp,
        actionCountFontSizeSp = (POST_CARD_SCALED_ACTION_COUNT_BASE_SP * uiScale) / spDivisor,
        actionIconTextGap = (3.5f * uiScale).coerceIn(3f, 5f).dp,
        actionBarHeight = maxOf(
            baseActionBarHeight,
            POST_CARD_ACTION_BAR_MIN_HEIGHT,
            (44f * uiScale).dp,
        ),
        authorFontSizeSp = (15f * uiScale) / spDivisor,
        metaFontSizeSp = (12f * uiScale) / spDivisor,
        bannerFontSizeSp = (12.5f * uiScale) / spDivisor,
        bannerIconSize = (15f * uiScale).dp,
        verifiedBadgeSize = (14f * badgeScale).dp,
        vipBadgeFontSizeSp = (POST_CARD_VIP_BADGE_FONT_SIZE.value * badgeScale) / spDivisor,
        vipBadgeMaxHeight = (POST_CARD_VIP_BADGE_MAX_HEIGHT.value * badgeScale).dp,
        locationIconSize = (12f * uiScale).dp,
        footerMetaFontSizeSp = (11f * uiScale) / spDivisor,
        repostBodyFontSizeSp = repostEffectiveSp / spDivisor,
        avatarSize = (baseAvatarSize.value * avatarScale).coerceIn(36f, 48f).dp,
    )
}

private val GENERIC_MEDIA_IDS = setOf("0", "1", "video", "image", "img", "media")

private fun normalizeMediaUrlKey(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val noQuery = trimmed.substringBefore('#').substringBefore('?')
    val schemeNormalized = when {
        noQuery.startsWith("http://", ignoreCase = true) -> "https://" + noQuery.substring(7)
        noQuery.startsWith("//") -> "https:$noQuery"
        else -> noQuery
    }
    return schemeNormalized.lowercase()
}

private fun RippoMedia.identityKeys(): Set<String> = buildSet {
    val cleanId = id.trim().lowercase()
    if (cleanId.isNotEmpty() && cleanId !in GENERIC_MEDIA_IDS) {
        add("id:$cleanId")
    }
    listOfNotNull(
        originalUrl,
        thumbnailUrl,
        liveVideoUrl,
        sdStreamUrl,
        hdStreamUrl,
        fullHdStreamUrl,
    ).forEach { url ->
        normalizeMediaUrlKey(url)?.let { add("url:$it") }
    }
}

/**
 * V6.4 Issue #3 防御性去重：转发帖外层 media 与原博 media 存在相同视频/图片时，
 * 过滤掉外层重复项，保证原博媒体只在转发引用块内渲染一次。
 */
internal fun deduplicateOuterRepostMedia(
    outerMedia: List<RippoMedia>,
    repostMedia: List<RippoMedia>,
): List<RippoMedia> {
    if (outerMedia.isEmpty() || repostMedia.isEmpty()) return outerMedia
    val repostKeys = HashSet<String>(repostMedia.size * 3)
    repostMedia.forEach { item -> repostKeys.addAll(item.identityKeys()) }
    if (repostKeys.isEmpty()) return outerMedia
    return outerMedia.filter { item ->
        val keys = item.identityKeys()
        keys.isEmpty() || keys.none { it in repostKeys }
    }
}

/** W6C 底栏各操作项权重：收藏可见时 5 项等分；隐藏时其余 4 项等分全宽。 */
fun postCardActionBarItemWeights(showFavoriteButton: Boolean): List<Float> =
    List(if (showFavoriteButton) 5 else 4) { 1f }

/** W6C 头像尺寸：紧凑 40dp / 标准 42dp（舒适档沿用传入的密度 token）。 */
fun postCardAvatarSize(mode: UiDensityMode, fallback: Dp): Dp = when (mode) {
    UiDensityMode.COMPACT -> POST_CARD_AVATAR_SIZE_COMPACT
    UiDensityMode.STANDARD -> POST_CARD_AVATAR_SIZE_STANDARD
    UiDensityMode.COMFORTABLE -> fallback
}

/** pageCard 链接域名（无合法 host 时为空串，界面不展示副行）。 */
fun rippoPageCardHost(pageUrl: String): String =
    runCatching { URI(pageUrl.trim()).host }.getOrNull().orEmpty()

/** 计数文案：<=0 显示 0，>=10000 显示「N万」，其余原数。 */
fun postCardFormatCount(count: Int): String = when {
    count <= 0 -> "0"
    count >= 10_000 -> "${count / 10_000}万"
    else -> count.toString()
}

/**
 * V6.3 Share 风格操作条计数文案：count <= 0 时返回 null（仅渲染图标，不显示噪声 `0`），
 * count > 0 时返回格式化数字（如 `2`、`1万`）。
 */
internal fun postCardActionCountLabel(count: Int): String? =
    if (count > 0) postCardFormatCount(count) else null

internal enum class PostCardBannerKind {
    FOLLOWERS_ONLY,
    FRIENDS_CIRCLE,
    SELF_ONLY,
    PINNED,
    CONTEXT,
}

internal data class PostCardBannerInfo(
    val label: String,
    val kind: PostCardBannerKind,
    /** 非置顶的 titleText 仍挂 `post_title_hint_<id>` 以兼容既有测试契约。 */
    val isTitleHint: Boolean,
)

/**
 * V6.3 卡片顶部可见范围 / 上下文提示带文案与图标类型解析。
 * 优先级：非空 titleText > isTop（「置顶」） > visibleType（1 仅自己 / 2,6 好友圈 / 10 仅粉丝）。
 */
internal fun postCardVisibilityBanner(
    titleText: String,
    visibleType: Int,
    isTop: Boolean,
): PostCardBannerInfo? {
    val trimmedTitle = titleText.trim()
    val rawLabel = when {
        trimmedTitle.isNotEmpty() -> trimmedTitle
        isTop -> "置顶"
        visibleType == 1 -> "仅自己可见"
        visibleType == 2 || visibleType == 6 -> "好友圈可见"
        visibleType == 10 -> "仅粉丝可见"
        else -> ""
    }
    if (rawLabel.isEmpty()) return null
    val isPinnedLabel = rawLabel == "置顶"
    val kind = when {
        rawLabel.contains("粉丝") -> PostCardBannerKind.FOLLOWERS_ONLY
        rawLabel.contains("好友圈") || rawLabel.contains("密友") || rawLabel.contains("仅好友") ->
            PostCardBannerKind.FRIENDS_CIRCLE
        rawLabel.contains("仅自己") -> PostCardBannerKind.SELF_ONLY
        isPinnedLabel -> PostCardBannerKind.PINNED
        else -> PostCardBannerKind.CONTEXT
    }
    return PostCardBannerInfo(
        label = rawLabel,
        kind = kind,
        isTitleHint = trimmedTitle.isNotEmpty() && !isPinnedLabel,
    )
}

/** 长文判定：服务端标记 isLongText 或纯文本达到折叠阈值。 */
fun postCardNeedsExpand(isLongText: Boolean, textLength: Int): Boolean =
    isLongText || textLength >= POST_CARD_EXPAND_TEXT_THRESHOLD

const val POST_CARD_EXPAND_TEXT_THRESHOLD = 120

/** 卡片内部统一数据（两套入参模型收口到此，媒体统一成 RippoMedia 以保留视频时长）。 */
private data class PostCardData(
    val id: String,
    val mid: String,
    val mblogid: String,
    val authorId: String,
    val screenName: String,
    val avatarUrl: String,
    val verified: Boolean,
    val verifiedReason: String,
    val verifiedType: Int,
    val verifiedTypeExt: Int,
    val remark: String,
    val mbRank: Int,
    val mbType: Int,
    val svip: Int,
    val vvip: Int,
    val text: String,
    val rawHtml: String,
    val createdAt: String,
    val source: String,
    val media: List<RippoMedia>,
    val retweeted: PostCardData?,
    val repostsCount: Int,
    val commentsCount: Int,
    val likesCount: Int,
    val isLiked: Boolean,
    val isFavorited: Boolean,
    val regionName: String,
    val isEdited: Boolean,
    val isTop: Boolean,
    val pageCard: RippoPageCard?,
    val superTopicTag: String,
    val isLongText: Boolean,
    val showAbsoluteTime: Boolean,
    val legacyActionLabels: Boolean,
    val editCount: Int,
    val editAt: String,
    val poiName: String,
    val poiUrl: String,
    val titleText: String,
    val visibleType: Int,
    val isDeleted: Boolean,
    // ---- W5E-2 微博样式进阶（默认值 = 现状） ----
    val postLeftIndent: Boolean = false,
    val boldName: Boolean = false,
    val nameFollowsTheme: Boolean = false,
    val showRemarkWithName: Boolean = false,
    val cardStyleDivider: Boolean = false,
    val avatarStyle: RippoAvatarStyle = RippoAvatarStyle.CIRCLE,
    // ---- W5D-2 / 阅读习惯（默认值与 RippoPreferencesState 对齐） ----
    val postCardStyle: Boolean = true,
    val showPostActionButtons: Boolean = true,
    val showPostFavoriteButton: Boolean = true,
    val showPostNameIcons: Boolean = true,
    val likeByLongPress: Boolean = false,
    val imageAdaptNightMode: Boolean = false,
    val imageLoadQuality: String = "AUTO",
    val previewHotComments: Boolean = false,
    val hotCommentPreviews: List<String> = emptyList(),
    val ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    // ---- V6.4 字号与行距显式透传（null 时跟随 LocalRippoDensity / LocalDensity） ----
    val fontSizeSp: Float? = null,
    val lineSpacingExtraSp: Float? = null,
) {
    /** 原博块可导航守卫：已删除、空 id 或空作者都不允许跳转。 */
    val isNavigable: Boolean
        get() = !isDeleted && id.isNotBlank() && authorId.isNotBlank()
}

private fun RippoPost.toCardData(showAbsoluteTime: Boolean): PostCardData {
    val retweetedData = retweetedPost?.toCardData(showAbsoluteTime)
    val effectiveMedia = if (retweetedData != null && media.isNotEmpty() && retweetedData.media.isNotEmpty()) {
        deduplicateOuterRepostMedia(media, retweetedData.media)
    } else {
        media
    }
    return PostCardData(
    id = id,
    mid = mid,
    mblogid = mblogid,
    authorId = author.id,
    screenName = author.screenName,
    avatarUrl = author.avatarUrl,
    verified = author.verified,
    verifiedReason = author.verifiedReason,
    verifiedType = author.verifiedType,
    verifiedTypeExt = author.verifiedTypeExt,
    remark = author.remark,
    mbRank = author.mbRank,
    mbType = author.mbType,
    svip = author.svip,
    vvip = author.vvip,
    text = text,
    rawHtml = rawHtml,
    createdAt = createdAt,
    source = source,
    media = effectiveMedia,
    retweeted = retweetedData,
    repostsCount = repostsCount,
    commentsCount = commentsCount,
    likesCount = likesCount,
    isLiked = isLiked,
    isFavorited = isFavorited,
    regionName = regionName,
    isEdited = isEdited,
    isTop = isTop,
    pageCard = pageCard,
    superTopicTag = superTopicTag,
    isLongText = isLongText,
    showAbsoluteTime = showAbsoluteTime,
    legacyActionLabels = false,
    editCount = editCount,
    editAt = editAt,
    poiName = poiName,
    poiUrl = poiUrl,
    titleText = titleText,
    visibleType = visibleType,
    isDeleted = isDeleted,
)
}

private fun UiMedia.toCardMedia(): RippoMedia = RippoMedia(
    id = id,
    type = MediaType.valueOf(type.name),
    thumbnailUrl = thumbnailUrl,
    originalUrl = originalUrl,
    width = width,
    height = height,
)

/** UiPost 兼容路径：缺失字段取默认空（见文件头注释），操作条保留旧文字契约。 */
private fun UiPost.toCardData(): PostCardData {
    val retweetedData = retweetedPost?.toCardData()
    val rawMedia = media.map { it.toCardMedia() }
    val effectiveMedia = if (retweetedData != null && rawMedia.isNotEmpty() && retweetedData.media.isNotEmpty()) {
        deduplicateOuterRepostMedia(rawMedia, retweetedData.media)
    } else {
        rawMedia
    }
    return PostCardData(
    id = id,
    mid = "",
    mblogid = "",
    authorId = author.id,
    screenName = author.screenName,
    avatarUrl = author.avatarUrl,
    verified = author.verified,
    verifiedReason = "",
    verifiedType = -1,
    verifiedTypeExt = 0,
    remark = "",
    mbRank = 0,
    mbType = 0,
    svip = 0,
    vvip = 0,
    text = text,
    rawHtml = "",
    createdAt = createdAt,
    source = source,
    media = effectiveMedia,
    retweeted = retweetedData,
    repostsCount = repostsCount,
    commentsCount = commentsCount,
    likesCount = likesCount,
    isLiked = isLiked,
    isFavorited = isFavorited,
    regionName = "",
    isEdited = false,
    isTop = false,
    pageCard = null,
    superTopicTag = "",
    isLongText = false,
    showAbsoluteTime = false,
    legacyActionLabels = true,
    editCount = 0,
    editAt = "",
    poiName = "",
    poiUrl = "",
    titleText = "",
    visibleType = 0,
    isDeleted = false,
)
}

/**
 * PostCard 显示配置（R3-3 参数收敛）：只承载影响渲染的样式与状态开关，
 * 每个字段的默认值都与旧 [PostCard] 平铺参数的默认值一致，不传即旧行为。
 *
 * [likedOverride] / [favoritedOverride] 是宿主的乐观赞/藏展示原语：非空时覆盖
 * [RippoPost.isLiked] / [RippoPost.isFavorited] 的展示态（赞计数差值仍以 [RippoPost.isLiked]
 * 为服务端基线计算），供 FeedScreen 等宿主在不重建 `post.copy(...)` 的前提下驱动乐观态，
 * 配合 [PostCardActions.externallyControlledInteractions] = true 使用。
 */
@Immutable
data class PostCardDisplayOptions(
    val showAbsoluteTime: Boolean = false,
    val showSourceTail: Boolean = true,
    /** 是否已加入稍后再看（⋯ 菜单「加入/移出稍后再看」的文案开关）。 */
    val isReadLater: Boolean = false,
    /** 非空时覆盖赞的展示态；null 时取 [RippoPost.isLiked]。 */
    val likedOverride: Boolean? = null,
    /** 非空时覆盖收藏的展示态；null 时取 [RippoPost.isFavorited]。 */
    val favoritedOverride: Boolean? = null,
    // ---- W5E-2 微博样式进阶（全部默认 = 现状，不传则渲染与旧版完全一致） ----
    /** 微博左侧保留空白空间：正文与媒体对齐昵称列（头像宽 + 8dp）。 */
    val postLeftIndent: Boolean = false,
    /** 微博名字加粗（SemiBold → Bold）。 */
    val boldName: Boolean = false,
    /** 微博名字跟随主题强调色。 */
    val nameFollowsTheme: Boolean = false,
    /** 同时显示备注和名字：`备注 (原名)`。 */
    val showRemarkWithName: Boolean = false,
    /** 使用卡片风格的分割线（内缩圆角细线，替代全宽默认分割线）。 */
    val cardStyleDivider: Boolean = false,
    /** 调整头像样式：圆形（默认）/ 圆角方形 / 隐藏头像。 */
    val avatarStyle: RippoAvatarStyle = RippoAvatarStyle.CIRCLE,
    // ---- W5D-2 / 阅读习惯 ----
    /** true = 圆角卡片（带间距与细边框）；false = 紧凑平铺全宽面 + 分割线。 */
    val postCardStyle: Boolean = true,
    /** false 时隐藏卡片底部转评赞/收藏/更多操作条（属地/已编辑仍按 ipLocationPosition 显示）。 */
    val showPostActionButtons: Boolean = true,
    /** 操作条可见时是否同时显示收藏按钮（默认 true 与 RippoPreferencesState 及既有测试契约一致）。 */
    val showPostFavoriteButton: Boolean = true,
    /** false 时隐藏头像认证 V 标与昵称旁 VIP/SVIP/VVIP 胶囊。 */
    val showPostNameIcons: Boolean = true,
    /** true 时点赞仅支持长按触发，单击不切换赞态并提示防误触。 */
    val likeByLongPress: Boolean = false,
    /** 夜间图片适配护眼滤镜，透传至主帖与转发块 RippoMediaGrid。 */
    val imageAdaptNightMode: Boolean = false,
    /** 微博图片加载质量（AUTO/SAVER/HIGH/ORIGINAL），透传至主帖与转发块 RippoMediaGrid。 */
    val imageLoadQuality: String = "AUTO",
    /** 是否展示热门评论精简预览块。 */
    val previewHotComments: Boolean = false,
    /** 热门评论预览文案列表（最多渲染前 2 条非空项）。 */
    val hotCommentPreviews: List<String> = emptyList(),
    /** W6C IP 属地显示位置（默认头栏元信息列）。 */
    val ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    /** V6.4 显式正文字号（sp）；null 时跟随 LocalRippoDensity / LocalDensity。 */
    val fontSizeSp: Float? = null,
    /** V6.4 显式额外行距（sp/dp，0..10）；null 时跟随 LocalRippoDensity.bodyLineHeight。 */
    val lineSpacingExtraSp: Float? = null,
)

/**
 * PostCard 交互回调集合（R3-3 参数收敛）：字段与旧 [PostCard] 回调参数同名同型同默认值，
 * 卡片内部仍以传入的 [RippoPost] 回调宿主，既有回调契约不变。
 */
@Stable
data class PostCardActions(
    val onPostClick: (RippoPost) -> Unit = {},
    val onAuthorClick: ((RippoPost) -> Unit)? = null,
    val onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
    val onMediaClick: ((List<RippoMedia>, Int) -> Unit)? = null,
    val onPageCardClick: ((RippoPageCard) -> Unit)? = null,
    val onMentionClick: ((String) -> Unit)? = null,
    val onTopicClick: ((String) -> Unit)? = null,
    val onLinkClick: ((String) -> Unit)? = null,
    // 保留参数兼容既有调用；顶部 ⋯ 已移除，快捷操作统一由底部操作条菜单提供。
    val onMoreClick: (RippoPost) -> Unit = {},
    val onRepostClick: (RippoPost) -> Unit = {},
    val onCommentClick: (RippoPost) -> Unit = {},
    val onLikeClick: (RippoPost) -> Unit = {},
    val onBookmarkClick: (RippoPost) -> Unit = {},
    val onQuickBlockClick: ((RippoPost) -> Unit)? = null,
    val onCopyClick: ((RippoPost) -> Unit)? = null,
    /**
     * true 时赞/藏展示态完全取传入 [RippoPost] 的 isLiked/isFavorited（可再被
     * [PostCardDisplayOptions.likedOverride] / [PostCardDisplayOptions.favoritedOverride] 覆盖），
     * 卡片不做本地乐观翻转；供 FeedScreen 等自行维护乐观态与失败回滚的宿主使用。默认 false 保持原行为。
     */
    val externallyControlledInteractions: Boolean = false,
    /**
     * isLongText 主帖的全文加载器：点击展开时按帖子 id 请求一次，成功后用返回全文替换正文并展开；
     * 返回空白或抛错时保留摘要并展示可重试失败态。null 时保持旧的本地展开行为。
     */
    val onLoadLongText: (suspend (String) -> String)? = null,
    /**
     * V6.4：非空时，长微博卡片点击「…查看全文」直接跳转详情页自动展开，
     * 不再在时间流内就地展开或重复请求全文。
     */
    val onOpenLongTextDetail: (() -> Unit)? = null,
    /** 非空时 ⋯ 菜单出现「加入/移出稍后再看」项。 */
    val onToggleReadLater: ((RippoPost) -> Unit)? = null,
    /** 开启「点赞通过长按触发」时单击的自定义提示回调；null 时弹默认 Toast。 */
    val onLikeLongPressHint: (() -> Unit)? = null,
)

/** 显示配置 → 卡片内部数据：与旧版「toCardData(...) + copy(样式项)」逐步等价。 */
private fun RippoPost.toCardData(options: PostCardDisplayOptions): PostCardData {
    val base = toCardData(options.showAbsoluteTime)
    val withSource = if (options.showSourceTail) {
        base
    } else {
        base.copy(source = "", retweeted = base.retweeted?.copy(source = ""))
    }
    return withSource.copy(
        postLeftIndent = options.postLeftIndent,
        boldName = options.boldName,
        nameFollowsTheme = options.nameFollowsTheme,
        showRemarkWithName = options.showRemarkWithName,
        cardStyleDivider = options.cardStyleDivider,
        avatarStyle = options.avatarStyle,
        postCardStyle = options.postCardStyle,
        showPostActionButtons = options.showPostActionButtons,
        showPostFavoriteButton = options.showPostFavoriteButton,
        showPostNameIcons = options.showPostNameIcons,
        likeByLongPress = options.likeByLongPress,
        imageAdaptNightMode = options.imageAdaptNightMode,
        imageLoadQuality = options.imageLoadQuality,
        previewHotComments = options.previewHotComments,
        hotCommentPreviews = options.hotCommentPreviews,
        ipLocationPosition = options.ipLocationPosition,
        fontSizeSp = options.fontSizeSp,
        lineSpacingExtraSp = options.lineSpacingExtraSp,
    )
}

/**
 * Share 级全信息卡片（分组参数版，R3-3）：显示配置与回调分组传入，取代 36 个平铺参数。
 * 旧参数重载见下方同名函数，内部委托到本实现，两者渲染与回调完全一致。
 */
@Composable
fun PostCard(
    post: RippoPost,
    displayOptions: PostCardDisplayOptions,
    actions: PostCardActions,
    modifier: Modifier = Modifier,
) {
    val data = remember(post, displayOptions) { post.toCardData(displayOptions) }
    PostCardImpl(
        data = data,
        modifier = modifier,
        onPostClick = { actions.onPostClick(post) },
        onAuthorClick = actions.onAuthorClick?.let { handler -> { handler(post) } },
        onRetweetedPostClick = actions.onRetweetedPostClick?.let { handler ->
            { post.retweetedPost?.let(handler) }
        },
        onMediaClick = actions.onMediaClick,
        onPageCardClick = actions.onPageCardClick,
        onMentionClick = actions.onMentionClick,
        onTopicClick = actions.onTopicClick,
        onLinkClick = actions.onLinkClick,
        onRepostClick = { actions.onRepostClick(post) },
        onCommentClick = { actions.onCommentClick(post) },
        onLikeClick = { actions.onLikeClick(post) },
        onLikeLongPressHint = actions.onLikeLongPressHint,
        onBookmarkClick = { actions.onBookmarkClick(post) },
        onQuickBlockClick = actions.onQuickBlockClick?.let { handler -> { handler(post) } },
        onCopyClick = actions.onCopyClick?.let { handler -> { handler(post) } },
        externallyControlledInteractions = actions.externallyControlledInteractions,
        onLoadLongText = actions.onLoadLongText,
        onOpenLongTextDetail = actions.onOpenLongTextDetail,
        isReadLater = displayOptions.isReadLater,
        onToggleReadLater = actions.onToggleReadLater?.let { handler -> { handler(post) } },
        likedOverride = displayOptions.likedOverride,
        favoritedOverride = displayOptions.favoritedOverride,
    )
}

/**
 * Share 级全信息卡片（领域模型主路径）· 旧 36 参数兼容重载。
 * 参数顺序与默认值保持不变（既有调用与测试不改也编译），内部组装
 * [PostCardDisplayOptions] / [PostCardActions] 后委托给同名分组重载；新代码优先用分组重载。
 */
/** Share 级全信息卡片（领域模型主路径）。 */
@Composable
fun PostCard(
    post: RippoPost,
    modifier: Modifier = Modifier,
    showAbsoluteTime: Boolean = false,
    showSourceTail: Boolean = true,
    onPostClick: (RippoPost) -> Unit = {},
    onAuthorClick: ((RippoPost) -> Unit)? = null,
    onRetweetedPostClick: ((RippoPost) -> Unit)? = null,
    onMediaClick: ((List<RippoMedia>, Int) -> Unit)? = null,
    onPageCardClick: ((RippoPageCard) -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    onTopicClick: ((String) -> Unit)? = null,
    onLinkClick: ((String) -> Unit)? = null,
    // 保留参数兼容既有调用；顶部 ⋯ 已移除，快捷操作统一由底部操作条菜单提供。
    onMoreClick: (RippoPost) -> Unit = {},
    onRepostClick: (RippoPost) -> Unit = {},
    onCommentClick: (RippoPost) -> Unit = {},
    onLikeClick: (RippoPost) -> Unit = {},
    onBookmarkClick: (RippoPost) -> Unit = {},
    onQuickBlockClick: ((RippoPost) -> Unit)? = null,
    onCopyClick: ((RippoPost) -> Unit)? = null,
    /**
     * true 时赞/藏展示态完全取传入 [post] 的 isLiked/isFavorited，卡片不做本地乐观翻转；
     * 供 FeedScreen 等自行维护乐观态与失败回滚的宿主使用。默认 false 保持原行为。
     */
    externallyControlledInteractions: Boolean = false,
    /**
     * isLongText 主帖的全文加载器：点击展开时按帖子 id 请求一次，成功后用返回全文替换正文并展开；
     * 返回空白或抛错时保留摘要并展示可重试失败态。null 时保持旧的本地展开行为。
     */
    onLoadLongText: (suspend (String) -> String)? = null,
    /**
     * V6.4：非空时，长微博卡片点击「…查看全文」直接跳转详情页自动展开，
     * 不再在时间流内就地展开或重复请求全文。
     */
    onOpenLongTextDetail: (() -> Unit)? = null,
    /** 是否已加入稍后再看（W5C-1 ⋯ 菜单「加入/移出稍后再看」的文案开关）。 */
    isReadLater: Boolean = false,
    /** 非空时 ⋯ 菜单出现「加入/移出稍后再看」项。 */
    onToggleReadLater: ((RippoPost) -> Unit)? = null,
    // ---- W5E-2 微博样式进阶（全部默认 = 现状，不传则渲染与旧版完全一致） ----
    /** 微博左侧保留空白空间：正文与媒体对齐昵称列（头像宽 + 8dp）。 */
    postLeftIndent: Boolean = false,
    /** 微博名字加粗（SemiBold → Bold）。 */
    boldName: Boolean = false,
    /** 微博名字跟随主题强调色。 */
    nameFollowsTheme: Boolean = false,
    /** 同时显示备注和名字：`备注 (原名)`。 */
    showRemarkWithName: Boolean = false,
    /** 使用卡片风格的分割线（内缩圆角细线，替代全宽默认分割线）。 */
    cardStyleDivider: Boolean = false,
    /** 调整头像样式：圆形（默认）/ 圆角方形 / 隐藏头像。 */
    avatarStyle: RippoAvatarStyle = RippoAvatarStyle.CIRCLE,
    // ---- W5D-2 / 阅读习惯 ----
    /** true = 圆角卡片（带间距与细边框）；false = 紧凑平铺全宽面 + 分割线。 */
    postCardStyle: Boolean = true,
    /** false 时隐藏卡片底部转评赞/收藏/更多操作条（属地/已编辑仍按 ipLocationPosition 显示）。 */
    showPostActionButtons: Boolean = true,
    /** 操作条可见时是否同时显示收藏按钮（默认 true 与 RippoPreferencesState 及既有测试契约一致）。 */
    showPostFavoriteButton: Boolean = true,
    /** false 时隐藏头像认证 V 标与昵称旁 VIP/SVIP/VVIP 胶囊。 */
    showPostNameIcons: Boolean = true,
    /** true 时点赞仅支持长按触发，单击不切换赞态并提示防误触。 */
    likeByLongPress: Boolean = false,
    /** 开启「点赞通过长按触发」时单击的自定义提示回调；null 时弹默认 Toast。 */
    onLikeLongPressHint: (() -> Unit)? = null,
    /** 夜间图片适配护眼滤镜，透传至主帖与转发块 RippoMediaGrid。 */
    imageAdaptNightMode: Boolean = false,
    /** 微博图片加载质量（AUTO/SAVER/HIGH/ORIGINAL），透传至主帖与转发块 RippoMediaGrid。 */
    imageLoadQuality: String = "AUTO",
    /** 是否展示热门评论精简预览块。 */
    previewHotComments: Boolean = false,
    /** 热门评论预览文案列表（最多渲染前 2 条非空项）。 */
    hotCommentPreviews: List<String> = emptyList(),
    /** W6C IP 属地显示位置（默认头栏元信息列）。 */
    ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    /** V6.4 显式正文字号（sp）；null 时跟随 LocalRippoDensity / LocalDensity。 */
    fontSizeSp: Float? = null,
    /** V6.4 显式额外行距（sp/dp，0..10）；null 时跟随 LocalRippoDensity.bodyLineHeight。 */
    lineSpacingExtraSp: Float? = null,
) {
    PostCard(
        post = post,
        displayOptions = PostCardDisplayOptions(
            showAbsoluteTime = showAbsoluteTime,
            showSourceTail = showSourceTail,
            isReadLater = isReadLater,
            postLeftIndent = postLeftIndent,
            boldName = boldName,
            nameFollowsTheme = nameFollowsTheme,
            showRemarkWithName = showRemarkWithName,
            cardStyleDivider = cardStyleDivider,
            avatarStyle = avatarStyle,
            postCardStyle = postCardStyle,
            showPostActionButtons = showPostActionButtons,
            showPostFavoriteButton = showPostFavoriteButton,
            showPostNameIcons = showPostNameIcons,
            likeByLongPress = likeByLongPress,
            imageAdaptNightMode = imageAdaptNightMode,
            imageLoadQuality = imageLoadQuality,
            previewHotComments = previewHotComments,
            hotCommentPreviews = hotCommentPreviews,
            ipLocationPosition = ipLocationPosition,
            fontSizeSp = fontSizeSp,
            lineSpacingExtraSp = lineSpacingExtraSp,
        ),
        actions = PostCardActions(
            onPostClick = onPostClick,
            onAuthorClick = onAuthorClick,
            onRetweetedPostClick = onRetweetedPostClick,
            onMediaClick = onMediaClick,
            onPageCardClick = onPageCardClick,
            onMentionClick = onMentionClick,
            onTopicClick = onTopicClick,
            onLinkClick = onLinkClick,
            onMoreClick = onMoreClick,
            onRepostClick = onRepostClick,
            onCommentClick = onCommentClick,
            onLikeClick = onLikeClick,
            onBookmarkClick = onBookmarkClick,
            onQuickBlockClick = onQuickBlockClick,
            onCopyClick = onCopyClick,
            externallyControlledInteractions = externallyControlledInteractions,
            onLoadLongText = onLoadLongText,
            onOpenLongTextDetail = onOpenLongTextDetail,
            onToggleReadLater = onToggleReadLater,
            onLikeLongPressHint = onLikeLongPressHint,
        ),
        modifier = modifier,
    )
}

/**
 * UiPost 兼容重载：签名与旧版完全兼容（既有调用含搜索结果页、样例测试照常编译），
 * 新增回调均带默认值、追加在旧参数之后。
 */
@Composable
fun PostCard(
    post: UiPost,
    modifier: Modifier = Modifier,
    onPostClick: (UiPost) -> Unit = {},
    // 保留参数兼容既有调用；顶部 ⋯ 已移除，快捷操作统一由底部操作条菜单提供。
    onMoreClick: (UiPost) -> Unit = {},
    onRepostClick: (UiPost) -> Unit = {},
    onCommentClick: (UiPost) -> Unit = {},
    onLikeClick: (UiPost) -> Unit = {},
    onBookmarkClick: (UiPost) -> Unit = {},
    showAbsoluteTime: Boolean = false,
    onAuthorClick: ((UiPost) -> Unit)? = null,
    onRetweetedPostClick: ((UiPost) -> Unit)? = null,
    onMediaClick: ((List<RippoMedia>, Int) -> Unit)? = null,
    onPageCardClick: ((RippoPageCard) -> Unit)? = null,
    onMentionClick: ((String) -> Unit)? = null,
    onTopicClick: ((String) -> Unit)? = null,
    onLinkClick: ((String) -> Unit)? = null,
    onQuickBlockClick: ((UiPost) -> Unit)? = null,
    onCopyClick: ((UiPost) -> Unit)? = null,
    externallyControlledInteractions: Boolean = false,
    // ---- W5E-2 微博样式进阶（与 RippoPost 版同名同义，默认 = 现状） ----
    postLeftIndent: Boolean = false,
    boldName: Boolean = false,
    nameFollowsTheme: Boolean = false,
    showRemarkWithName: Boolean = false,
    cardStyleDivider: Boolean = false,
    avatarStyle: RippoAvatarStyle = RippoAvatarStyle.CIRCLE,
    // ---- W5D-2 / 阅读习惯（与 RippoPost 版同名同义） ----
    postCardStyle: Boolean = true,
    showPostActionButtons: Boolean = true,
    showPostFavoriteButton: Boolean = true,
    showPostNameIcons: Boolean = true,
    likeByLongPress: Boolean = false,
    onLikeLongPressHint: (() -> Unit)? = null,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    previewHotComments: Boolean = false,
    hotCommentPreviews: List<String> = emptyList(),
    /** W6C IP 属地显示位置（与 RippoPost 版同名同义）。 */
    ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    /** V6.4 显式正文字号（sp，与 RippoPost 版同名同义）。 */
    fontSizeSp: Float? = null,
    /** V6.4 显式额外行距（sp/dp，与 RippoPost 版同名同义）。 */
    lineSpacingExtraSp: Float? = null,
) {
    // UiPost 模型本身不带字段级时间偏好，showAbsoluteTime 仅在调用方显式传入时生效于元信息行；
    // 数据层仍按默认相对时间（createdAt 已是相对文案时会原样返回）。
    val data = post.toCardData().copy(
        showAbsoluteTime = showAbsoluteTime,
        postLeftIndent = postLeftIndent,
        boldName = boldName,
        nameFollowsTheme = nameFollowsTheme,
        showRemarkWithName = showRemarkWithName,
        cardStyleDivider = cardStyleDivider,
        avatarStyle = avatarStyle,
        postCardStyle = postCardStyle,
        showPostActionButtons = showPostActionButtons,
        showPostFavoriteButton = showPostFavoriteButton,
        showPostNameIcons = showPostNameIcons,
        likeByLongPress = likeByLongPress,
        imageAdaptNightMode = imageAdaptNightMode,
        imageLoadQuality = imageLoadQuality,
        previewHotComments = previewHotComments,
        hotCommentPreviews = hotCommentPreviews,
        ipLocationPosition = ipLocationPosition,
        fontSizeSp = fontSizeSp,
        lineSpacingExtraSp = lineSpacingExtraSp,
    )
    PostCardImpl(
        data = data,
        modifier = modifier,
        onPostClick = { onPostClick(post) },
        onAuthorClick = onAuthorClick?.let { handler -> { handler(post) } },
        onRetweetedPostClick = onRetweetedPostClick?.let { handler ->
            { post.retweetedPost?.let(handler) }
        },
        onMediaClick = onMediaClick,
        onPageCardClick = onPageCardClick,
        onMentionClick = onMentionClick,
        onTopicClick = onTopicClick,
        onLinkClick = onLinkClick,
        onRepostClick = { onRepostClick(post) },
        onCommentClick = { onCommentClick(post) },
        onLikeClick = { onLikeClick(post) },
        onLikeLongPressHint = onLikeLongPressHint,
        onBookmarkClick = { onBookmarkClick(post) },
        onQuickBlockClick = onQuickBlockClick?.let { handler -> { handler(post) } },
        onCopyClick = onCopyClick?.let { handler -> { handler(post) } },
        externallyControlledInteractions = externallyControlledInteractions,
        onLoadLongText = null,
        onOpenLongTextDetail = null,
        isReadLater = false,
        onToggleReadLater = null,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PostCardImpl(
    data: PostCardData,
    modifier: Modifier = Modifier,
    onPostClick: () -> Unit,
    onAuthorClick: (() -> Unit)?,
    onRetweetedPostClick: (() -> Unit)?,
    onMediaClick: ((List<RippoMedia>, Int) -> Unit)?,
    onPageCardClick: ((RippoPageCard) -> Unit)?,
    onMentionClick: ((String) -> Unit)?,
    onTopicClick: ((String) -> Unit)?,
    onLinkClick: ((String) -> Unit)?,
    onRepostClick: () -> Unit,
    onCommentClick: () -> Unit,
    onLikeClick: () -> Unit,
    onLikeLongPressHint: (() -> Unit)?,
    onBookmarkClick: () -> Unit,
    onQuickBlockClick: (() -> Unit)?,
    onCopyClick: (() -> Unit)?,
    externallyControlledInteractions: Boolean,
    onLoadLongText: (suspend (String) -> String)?,
    onOpenLongTextDetail: (() -> Unit)?,
    isReadLater: Boolean,
    onToggleReadLater: (() -> Unit)?,
    /** 非空时覆盖赞的展示态（宿主乐观态原语，不重建 [RippoPost]）。 */
    likedOverride: Boolean? = null,
    /** 非空时覆盖收藏的展示态（宿主乐观态原语，不重建 [RippoPost]）。 */
    favoritedOverride: Boolean? = null,
) {
    val density = LocalRippoDensity.current
    val composeDensity = LocalDensity.current
    val tokens = LocalRippoThemeTokens.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val metrics = postCardScaleMetrics(
        baseBodySp = density.bodyFontSize.value,
        densityFontScale = composeDensity.fontScale,
        explicitFontSizeSp = data.fontSizeSp,
        baseAvatarSize = postCardAvatarSize(density.mode, density.avatarSize),
        baseActionBarHeight = density.actionBarHeight,
    )
    val contentLeftIndent = postCardContentLeftIndent(
        avatarSize = metrics.avatarSize,
        avatarStyle = data.avatarStyle,
        postLeftIndent = data.postLeftIndent,
    )

    var expanded by remember(data.id) { mutableStateOf(false) }
    var loadedLongText by remember(data.id) { mutableStateOf<String?>(null) }
    var longTextLoading by remember(data.id) { mutableStateOf(false) }
    var longTextFailed by remember(data.id) { mutableStateOf(false) }
    val longTextScope = rememberCoroutineScope()
    var menuExpanded by remember(data.id) { mutableStateOf(false) }
    var showMetaDialog by remember(data.id) { mutableStateOf(false) }
    // 乐观赞/藏：本地先行翻转并回调宿主落盘；宿主回填新快照（isLiked/likesCount 变化）时按新种子重同步，不双计。
    // 外部受控时（FeedScreen）由宿主单一维护乐观态与失败回滚，卡片不再本地翻转。
    var localLiked by remember(data.id, data.isLiked) { mutableStateOf(data.isLiked) }
    var localFavorited by remember(data.id, data.isFavorited) { mutableStateOf(data.isFavorited) }
    val controlledLiked = if (externallyControlledInteractions) data.isLiked else localLiked
    val controlledFavorited = if (externallyControlledInteractions) data.isFavorited else localFavorited
    // 宿主乐观覆盖优先（FeedScreen 不再每帧 post.copy(...)），否则沿用既有受控/本地态。
    val liked = likedOverride ?: controlledLiked
    val favorited = favoritedOverride ?: controlledFavorited

    fun copyPostText() {
        val custom = onCopyClick
        if (custom != null) {
            custom()
        } else {
            val raw = loadedLongText ?: data.text
            val plain = dev.rippo.app.core.richtext.WeiboRichTextParser.extractPlainText(raw).ifBlank { raw }
            clipboard.setText(AnnotatedString(plain))
        }
    }

    val cardSurfaceColor = if (data.postCardStyle && tokens.resolvedTheme == RippoResolvedTheme.AMOLED) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val cardShape = if (data.postCardStyle) RoundedCornerShape(14.dp) else RoundedCornerShape(0.dp)
    val cardBorder = if (data.postCardStyle) {
        BorderStroke(density.hairlineThickness, tokens.hairline)
    } else {
        null
    }
    val triggerLike: () -> Unit = {
        if (!externallyControlledInteractions) localLiked = !localLiked
        onLikeClick()
    }
    val triggerLikeHint: () -> Unit = {
        if (onLikeLongPressHint != null) {
            onLikeLongPressHint()
        } else {
            Toast.makeText(context, POST_CARD_LIKE_LONG_PRESS_HINT, Toast.LENGTH_SHORT).show()
        }
    }

    val cardContent: @Composable () -> Unit = {
        Surface(
            color = cardSurfaceColor,
            shape = cardShape,
            border = cardBorder,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("post_card_${data.id}")
                .combinedClickable(
                    onLongClickLabel = "更多操作",
                    onLongClick = { menuExpanded = true },
                    onClick = onPostClick,
                ),
        ) {
            val banner = postCardVisibilityBanner(
                titleText = data.titleText,
                visibleType = data.visibleType,
                isTop = data.isTop,
            )
            val bottomPadding = if (data.showPostActionButtons) {
                POST_CARD_BOTTOM_PADDING_WITH_ACTIONS
            } else {
                POST_CARD_BOTTOM_PADDING_NO_ACTIONS
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                if (banner != null) {
                    PostCardVisibilityBanner(
                        postId = data.id,
                        banner = banner,
                        metrics = metrics,
                    )
                    HorizontalDivider(
                        modifier = Modifier
                            .padding(horizontal = POST_CARD_CONTENT_HORIZONTAL_PADDING)
                            .testTag("post_visibility_divider_${data.id}"),
                        thickness = 0.5.dp,
                        color = tokens.hairline,
                    )
                    Spacer(modifier = Modifier.height(POST_CARD_BANNER_HEADER_GAP))
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = POST_CARD_CONTENT_HORIZONTAL_PADDING,
                            end = POST_CARD_CONTENT_HORIZONTAL_PADDING,
                            top = if (banner == null) POST_CARD_TOP_PADDING_NO_BANNER else 0.dp,
                        ),
                ) {
                    PostCardHeader(
                        data = data,
                        metrics = metrics,
                        onAuthorClick = onAuthorClick,
                    )
                    Spacer(modifier = Modifier.height(POST_CARD_HEADER_BODY_GAP))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (data.postLeftIndent) Modifier.testTag("post_card_left_indent_${data.id}")
                                else Modifier
                            )
                            .padding(start = contentLeftIndent),
                        verticalArrangement = Arrangement.spacedBy(POST_CARD_CONTENT_SECTION_GAP),
                    ) {
                    val bodyHtml = loadedLongText
                        ?: data.rawHtml.takeIf { it.isNotBlank() }
                        ?: data.text
                    val needsExpand = postCardNeedsExpand(data.isLongText, data.text.length)
                    val longTextLoader = onLoadLongText.takeIf { data.isLongText }
                    val extraSpacingSp = data.lineSpacingExtraSp?.takeIf { it.isFinite() && it >= 0f }
                        ?.coerceIn(0f, 16f)
                    val bodyLineHeight = when {
                        extraSpacingSp != null ->
                            (metrics.bodyFontSizeSp + (6f + extraSpacingSp) / metrics.spDivisor).sp
                        data.fontSizeSp != null ->
                            (metrics.bodyFontSizeSp * 1.42f).sp
                        else -> density.bodyLineHeight
                    }
                    RippoRichText(
                        html = bodyHtml,
                        maxLines = if (needsExpand && !expanded) POST_CARD_COLLAPSED_MAX_LINES else Int.MAX_VALUE,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = metrics.bodyFontSizeSp.sp,
                            lineHeight = bodyLineHeight,
                        ),
                        onMentionClick = onMentionClick,
                        onTopicClick = onTopicClick,
                        onLinkClick = onLinkClick,
                        modifier = Modifier.testTag("post_body_${data.id}"),
                    )
                    if (needsExpand) {
                        val openDetailForLongText = onOpenLongTextDetail.takeIf { data.isLongText }
                        val expandLabel = when {
                            openDetailForLongText != null -> "…查看全文"
                            longTextLoader != null && longTextLoading -> "加载中…"
                            longTextLoader != null && longTextFailed -> "加载失败，点击重试"
                            expanded -> "收起"
                            else -> "…查看全文"
                        }
                        Text(
                            text = expandLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    when {
                                        openDetailForLongText != null -> openDetailForLongText()
                                        longTextLoader != null && longTextLoading -> Unit
                                        longTextLoader != null && loadedLongText == null -> {
                                            val loader = longTextLoader
                                            longTextLoading = true
                                            longTextFailed = false
                                            longTextScope.launch {
                                                try {
                                                    val fullText = loader(data.id)
                                                    if (fullText.isBlank()) {
                                                        longTextFailed = true
                                                        expanded = false
                                                    } else {
                                                        loadedLongText = fullText
                                                        longTextFailed = false
                                                        expanded = true
                                                    }
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (_: Exception) {
                                                    longTextFailed = true
                                                    expanded = false
                                                } finally {
                                                    longTextLoading = false
                                                }
                                            }
                                        }
                                        else -> {
                                            longTextFailed = false
                                            expanded = !expanded
                                        }
                                    }
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("post_expand_${data.id}"),
                        )
                    }

                    if (data.superTopicTag.isNotBlank()) {
                        Text(
                            text = postCardSuperTopicLabel(data.superTopicTag),
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(tokens.accentSoft)
                                .then(
                                    onTopicClick?.let { onTopic ->
                                        Modifier.clickable { onTopic(data.superTopicTag) }
                                    } ?: Modifier
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("post_super_topic_${data.id}"),
                        )
                    }

                    if (data.poiName.isNotBlank() && data.ipLocationPosition != IpLocationPosition.FOOTER_ABOVE) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(tokens.repostBlockBg)
                                .then(
                                    if (data.poiUrl.isNotBlank() && onLinkClick != null) {
                                        Modifier.clickable { onLinkClick(data.poiUrl) }
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = RippoIcons.LocationPin,
                                contentDescription = "位置",
                                tint = tokens.textSecondary,
                                modifier = Modifier.size(metrics.locationIconSize),
                            )
                            Text(
                                text = data.poiName,
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("post_poi_${data.id}"),
                            )
                        }
                    }

                    if (data.media.isNotEmpty()) {
                        RippoMediaGrid(
                            media = data.media,
                            onMediaClick = onMediaClick?.let { handler ->
                                { _, index -> handler(data.media, index) }
                            },
                            imageAdaptNightMode = data.imageAdaptNightMode,
                            imageLoadQuality = data.imageLoadQuality,
                        )
                    }

                    PostCardPageCard(
                        card = data.pageCard,
                        ownerPostId = data.id,
                        onPageCardClick = onPageCardClick,
                    )

                    data.retweeted?.let { origin ->
                        PostCardRetweetBlock(
                            origin = origin,
                            metrics = metrics,
                            lineSpacingExtraSp = data.lineSpacingExtraSp,
                            imageAdaptNightMode = data.imageAdaptNightMode,
                            imageLoadQuality = data.imageLoadQuality,
                            onRetweetedPostClick = onRetweetedPostClick,
                            onMediaClick = onMediaClick,
                            onPageCardClick = onPageCardClick,
                            onMentionClick = onMentionClick,
                            onTopicClick = onTopicClick,
                            onLinkClick = onLinkClick,
                        )
                    }

                    if (data.previewHotComments) {
                        val previews = data.hotCommentPreviews.map { it.trim() }.filter { it.isNotEmpty() }.take(2)
                        if (previews.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(tokens.repostBlockBg)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("post_hot_comments_${data.id}"),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                previews.forEach { comment ->
                                    Text(
                                        text = comment,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                }

                if (data.ipLocationPosition == IpLocationPosition.FOOTER_ABOVE) {
                    val footerAboveMeta = postCardFooterMetaLine(
                        regionName = data.regionName,
                        isEdited = data.isEdited,
                        poiName = data.poiName,
                    )
                    if (footerAboveMeta.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(POST_CARD_META_BODY_GAP))
                        PostCardFooterAboveMeta(data = data, text = footerAboveMeta, metrics = metrics)
                    }
                }
                }

                if (data.showPostActionButtons) {
                    Spacer(modifier = Modifier.height(POST_CARD_CONTENT_ACTION_GAP))
                    PostCardActionBar(
                        data = data,
                        metrics = metrics,
                        liked = liked,
                        favorited = favorited,
                        menuExpanded = menuExpanded,
                        onMenuExpandedChange = { menuExpanded = it },
                        onMenuCopy = { copyPostText() },
                        onMenuCopyLink = { clipboard.setText(AnnotatedString(postCardStatusLink(data))) },
                        onMenuCopyId = { clipboard.setText(AnnotatedString(postCardStatusId(data))) },
                        onMenuShowMeta = { showMetaDialog = true },
                        isReadLater = isReadLater,
                        onToggleReadLater = onToggleReadLater,
                        onRepostClick = onRepostClick,
                        onCommentClick = onCommentClick,
                        onLikeClick = triggerLike,
                        onLikeLongPressHint = triggerLikeHint,
                        onBookmarkClick = {
                            if (!externallyControlledInteractions) localFavorited = !localFavorited
                            onBookmarkClick()
                        },
                        onQuickBlockClick = onQuickBlockClick,
                        modifier = Modifier.padding(
                            start = POST_CARD_ACTION_BAR_HORIZONTAL_PADDING_DP.dp,
                            end = POST_CARD_ACTION_BAR_HORIZONTAL_PADDING_DP.dp,
                            bottom = bottomPadding,
                        ),
                    )
                } else {
                    if (menuExpanded) {
                        PostCardOverflowMenu(
                            data = data,
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            onMenuCopy = { copyPostText() },
                            onMenuCopyLink = { clipboard.setText(AnnotatedString(postCardStatusLink(data))) },
                            onMenuCopyId = { clipboard.setText(AnnotatedString(postCardStatusId(data))) },
                            onMenuShowMeta = { showMetaDialog = true },
                            isReadLater = isReadLater,
                            onToggleReadLater = onToggleReadLater,
                            onQuickBlockClick = onQuickBlockClick,
                        )
                    }
                    Spacer(modifier = Modifier.height(bottomPadding))
                }
            }
        }
    }

    if (data.postCardStyle) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .background(tokens.canvas)
                .padding(horizontal = 12.dp, vertical = 5.dp)
                .testTag("post_card_style_card_${data.id}"),
        ) {
            cardContent()
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .testTag("post_card_style_flat_${data.id}"),
        ) {
            cardContent()
            if (data.cardStyleDivider) {
                HorizontalDivider(
                    modifier = Modifier
                        .padding(
                            start = POST_CARD_CONTENT_HORIZONTAL_PADDING + contentLeftIndent,
                            end = POST_CARD_CONTENT_HORIZONTAL_PADDING,
                        )
                        .testTag("post_card_card_style_divider_${data.id}"),
                    thickness = 0.5.dp,
                    color = tokens.hairline,
                )
            } else {
                HorizontalDivider(
                    modifier = Modifier.testTag("post_card_divider_${data.id}"),
                    thickness = 0.5.dp,
                    color = tokens.hairline,
                )
            }
        }
    }
    if (showMetaDialog) {
        PostCardMetaDialog(data = data, onDismiss = { showMetaDialog = false })
    }
}

private const val POST_CARD_COLLAPSED_MAX_LINES = 6

@Composable
private fun PostCardVisibilityBanner(
    postId: String,
    banner: PostCardBannerInfo,
    metrics: PostCardScaleMetrics,
) {
    val tokens = LocalRippoThemeTokens.current
    val iconVector = when (banner.kind) {
        PostCardBannerKind.FOLLOWERS_ONLY -> PostCardBannerIcons.FollowersOnly
        PostCardBannerKind.FRIENDS_CIRCLE -> PostCardBannerIcons.FriendsCircle
        PostCardBannerKind.SELF_ONLY -> PostCardBannerIcons.SelfOnly
        PostCardBannerKind.PINNED -> PostCardBannerIcons.Pinned
        PostCardBannerKind.CONTEXT -> RippoIcons.Info
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = POST_CARD_CONTENT_HORIZONTAL_PADDING,
                vertical = POST_CARD_BANNER_VERTICAL_PADDING,
            )
            .testTag("post_visibility_banner_$postId"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(POST_CARD_BANNER_ICON_TEXT_GAP),
    ) {
        Icon(
            imageVector = iconVector,
            contentDescription = null,
            tint = tokens.textSecondary,
            modifier = Modifier.size(metrics.bannerIconSize),
        )
        Text(
            text = banner.label,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = metrics.bannerFontSizeSp.sp,
                lineHeight = (metrics.bannerFontSizeSp * 1.25f).sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
            fontWeight = FontWeight.Normal,
            color = tokens.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (banner.isTitleHint) {
                Modifier.testTag("post_title_hint_$postId")
            } else {
                Modifier
            },
        )
    }
}

/** V6.3 clean-room 顶部提示带中性线稿图标集（与 RippoIcons 24×24 描边风格一致，零外部资源复用）。 */
private object PostCardBannerIcons {
    val FollowersOnly: ImageVector by lazy {
        bannerIcon("PostBannerFollowersOnly") {
            bannerStroke {
                bannerCircle(9.5f, 7.8f, 3.3f)
                moveTo(3.2f, 19.6f)
                curveTo(3.2f, 16.0f, 6.0f, 13.6f, 9.5f, 13.6f)
                curveTo(10.9f, 13.6f, 12.1f, 14.0f, 13.1f, 14.7f)
            }
            bannerStroke(1.5f) {
                moveTo(17.5f, 20.3f)
                curveTo(16.7f, 19.6f, 14.3f, 18.0f, 14.3f, 16.2f)
                curveTo(14.3f, 15.1f, 15.1f, 14.3f, 16.1f, 14.3f)
                curveTo(16.7f, 14.3f, 17.2f, 14.6f, 17.5f, 15.1f)
                curveTo(17.8f, 14.6f, 18.3f, 14.3f, 18.9f, 14.3f)
                curveTo(19.9f, 14.3f, 20.7f, 15.1f, 20.7f, 16.2f)
                curveTo(20.7f, 18.0f, 18.3f, 19.6f, 17.5f, 20.3f)
                close()
            }
        }
    }

    val FriendsCircle: ImageVector by lazy {
        bannerIcon("PostBannerFriendsCircle") {
            bannerStroke {
                bannerCircle(9.0f, 8.2f, 3.1f)
                moveTo(3.0f, 19.4f)
                curveTo(3.0f, 16.0f, 5.7f, 13.7f, 9.0f, 13.7f)
                curveTo(12.3f, 13.7f, 15.0f, 16.0f, 15.0f, 19.4f)
                moveTo(15.2f, 6.4f)
                curveTo(16.6f, 6.4f, 17.7f, 7.5f, 17.7f, 8.9f)
                curveTo(17.7f, 10.3f, 16.6f, 11.4f, 15.2f, 11.4f)
                moveTo(16.8f, 14.2f)
                curveTo(19.2f, 14.8f, 21.0f, 16.7f, 21.0f, 19.2f)
            }
        }
    }

    val SelfOnly: ImageVector by lazy {
        bannerIcon("PostBannerSelfOnly") {
            bannerStroke {
                moveTo(7.2f, 10.6f)
                horizontalLineTo(16.8f)
                curveTo(18.0f, 10.6f, 19.0f, 11.6f, 19.0f, 12.8f)
                verticalLineTo(18.0f)
                curveTo(19.0f, 19.2f, 18.0f, 20.2f, 16.8f, 20.2f)
                horizontalLineTo(7.2f)
                curveTo(6.0f, 20.2f, 5.0f, 19.2f, 5.0f, 18.0f)
                verticalLineTo(12.8f)
                curveTo(5.0f, 11.6f, 6.0f, 10.6f, 7.2f, 10.6f)
                close()
                moveTo(8.3f, 10.6f)
                verticalLineTo(7.9f)
                curveTo(8.3f, 5.6f, 9.9f, 3.8f, 12.0f, 3.8f)
                curveTo(14.1f, 3.8f, 15.7f, 5.6f, 15.7f, 7.9f)
                verticalLineTo(10.6f)
                moveTo(12.0f, 14.2f)
                verticalLineTo(16.8f)
            }
        }
    }

    val Pinned: ImageVector by lazy {
        bannerIcon("PostBannerPinned") {
            bannerStroke {
                moveTo(14.2f, 3.8f)
                lineTo(20.2f, 9.8f)
                moveTo(15.2f, 4.8f)
                lineTo(10.0f, 10.0f)
                lineTo(6.8f, 10.6f)
                lineTo(13.4f, 17.2f)
                lineTo(14.0f, 14.0f)
                lineTo(19.2f, 8.8f)
                moveTo(10.1f, 13.9f)
                lineTo(4.2f, 19.8f)
            }
        }
    }
}

private fun bannerIcon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

private fun ImageVector.Builder.bannerStroke(
    width: Float = 1.7f,
    block: PathBuilder.() -> Unit,
) {
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        block()
    }
}

private fun PathBuilder.bannerCircle(cx: Float, cy: Float, radius: Float) {
    moveTo(cx - radius, cy)
    arcTo(radius, radius, 0f, true, true, cx + radius, cy)
    arcTo(radius, radius, 0f, true, true, cx - radius, cy)
    close()
}

@Composable
private fun PostCardHeader(
    data: PostCardData,
    metrics: PostCardScaleMetrics,
    onAuthorClick: (() -> Unit)?,
) {
    val tokens = LocalRippoThemeTokens.current
    val displayName = postCardDisplayName(data.remark, data.screenName, data.showRemarkWithName)
    val vipBadge = postCardVipBadge(data.mbType, data.mbRank, data.svip, data.vvip)
    val headerSubLine = if (data.ipLocationPosition == IpLocationPosition.HEADER_SUBLINE) {
        postCardHeaderLocationSubLine(
            createdAt = data.createdAt,
            source = data.source,
            regionName = data.regionName,
            showAbsoluteTime = data.showAbsoluteTime,
            showSourceTail = true,
        )
    } else {
        postCardSubLine(
            createdAt = data.createdAt,
            source = data.source,
            showAbsoluteTime = data.showAbsoluteTime,
            showSourceTail = true,
        )
    }
    // Hobo 式头栏热区分离：仅头像与昵称本体触发 onAuthorClick（不套 minimumInteractiveComponentSize
    // 防止纵向扩热区吞掉元信息行）；空白区域、徽标与元信息副行保持无 clickable，点击透传给外层卡片 onPostClick。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("post_header_${data.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (data.avatarStyle != RippoAvatarStyle.HIDDEN) {
            val avatarClickShape = if (data.avatarStyle == RippoAvatarStyle.ROUNDED) {
                RoundedCornerShape(8.dp)
            } else {
                CircleShape
            }
            val avatarModifier = if (onAuthorClick != null) {
                Modifier
                    .clip(avatarClickShape)
                    .clickable(
                        onClickLabel = "查看作者主页",
                        role = Role.Button,
                        onClick = onAuthorClick,
                    )
            } else {
                Modifier
            }
            // Share 风格：头像保持纯净无角标，认证 V 内联紧随昵称后。
            RippoAvatar(
                screenName = data.screenName,
                avatarUrl = data.avatarUrl,
                verified = false,
                size = metrics.avatarSize,
                avatarStyle = data.avatarStyle,
                modifier = avatarModifier.testTag("post_author_${data.id}"),
            )

            Spacer(modifier = Modifier.width(POST_CARD_AVATAR_GAP))
        }

        val isVerified = postCardIsVerified(data.verified, data.verifiedType)
        val authorTextStyle = MaterialTheme.typography.titleSmall
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f, fill = false)) {
                    PostCardNameTag(if (data.boldName) "post_card_name_bold_${data.id}" else null) {
                        PostCardNameTag(if (data.nameFollowsTheme) "post_card_name_theme_${data.id}" else null) {
                            PostCardNameTag(if (data.showRemarkWithName) "post_card_name_remark_${data.id}" else null) {
                                Text(
                                    text = displayName,
                                    style = authorTextStyle.copy(
                                        fontSize = metrics.authorFontSizeSp.sp,
                                        lineHeight = (metrics.authorFontSizeSp * 1.15f).sp,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    ),
                                    fontWeight = if (data.boldName) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (data.nameFollowsTheme) {
                                        tokens.accent
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .then(
                                            if (onAuthorClick != null) {
                                                Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .clickable(
                                                        onClickLabel = "查看作者主页",
                                                        role = Role.Button,
                                                        onClick = onAuthorClick,
                                                    )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .testTag("post_author_name_${data.id}"),
                                )
                            }
                        }
                    }
                }
                if (data.showPostNameIcons && isVerified) {
                    Spacer(modifier = Modifier.width(POST_CARD_HEADER_BADGE_GAP))
                    RippoInlineVerifiedBadge(
                        verifiedType = data.verifiedType,
                        verifiedTypeExt = data.verifiedTypeExt,
                        tag = "post_verified_badge_${data.id}",
                        badgeSize = metrics.verifiedBadgeSize,
                    )
                }
                if (data.showPostNameIcons && vipBadge != null) {
                    Spacer(modifier = Modifier.width(POST_CARD_HEADER_BADGE_GAP))
                    PostCardVipBadge(
                        label = vipBadge,
                        tag = "post_vip_badge_${data.id}",
                        metrics = metrics,
                    )
                }
                if (data.isTop) {
                    Spacer(modifier = Modifier.width(POST_CARD_HEADER_BADGE_GAP))
                    PostCardTinyChip(text = "置顶", tag = "post_top_chip_${data.id}")
                }
                if (data.isEdited && data.ipLocationPosition != IpLocationPosition.FOOTER_ABOVE) {
                    Spacer(modifier = Modifier.width(POST_CARD_HEADER_BADGE_GAP))
                    PostCardTinyChip(text = "已编辑", tag = "post_edited_chip_${data.id}")
                }
            }
            Text(
                text = headerSubLine,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = metrics.metaFontSizeSp.sp,
                    lineHeight = (metrics.metaFontSizeSp * 1.2f).sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("post_meta_${data.id}"),
            )
        }

    }
}

@Composable
private fun PostCardNameTag(tag: String?, content: @Composable () -> Unit) {
    if (tag == null) content() else Box(modifier = Modifier.testTag(tag)) { content() }
}

internal fun postCardIsVerified(verified: Boolean, verifiedType: Int): Boolean =
    verified || verifiedType >= 0

internal fun postCardVerifiedBadgeColor(
    verifiedType: Int,
    verifiedTypeExt: Int,
    fallback: Color,
): Color = when {
    verifiedType in 1..8 -> Color(0xFF1A84E8)
    verifiedType == 0 && verifiedTypeExt == 1 -> Color(0xFFF59E0B)
    verifiedType == 0 -> Color(0xFFE67E22)
    else -> fallback
}

/** Share 风格内联圆形认证 V 标（基准 14dp，随正文字号温和缩放），矢量化绘制 V 保证不同缩放下居中锐利。 */
@Composable
internal fun RippoInlineVerifiedBadge(
    verifiedType: Int,
    verifiedTypeExt: Int,
    tag: String,
    modifier: Modifier = Modifier,
    badgeSize: Dp = 14.dp,
) {
    val tokens = LocalRippoThemeTokens.current
    val badgeColor = postCardVerifiedBadgeColor(verifiedType, verifiedTypeExt, tokens.accent)
    val canvasSize = badgeSize * (8f / 14f)
    Box(
        modifier = modifier
            .size(badgeSize)
            .clip(CircleShape)
            .background(badgeColor)
            .semantics { contentDescription = "已认证" }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(canvasSize)) {
            val w = size.width
            val h = size.height
            val path = Path().apply {
                moveTo(w * 0.14f, h * 0.18f)
                lineTo(w * 0.50f, h * 0.84f)
                lineTo(w * 0.86f, h * 0.18f)
            }
            drawPath(
                path = path,
                color = Color.White,
                style = Stroke(
                    width = (1.6f * (badgeSize.value / 14f)).dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}

@Composable
private fun PostCardVipBadge(
    label: String,
    tag: String,
    metrics: PostCardScaleMetrics,
) {
    val tokens = LocalRippoThemeTokens.current
    val colors = postCardVipBadgeColors(label, tokens.isDark)
    val shape = RoundedCornerShape(POST_CARD_VIP_BADGE_CORNER_RADIUS)
    Box(
        modifier = Modifier
            .heightIn(max = metrics.vipBadgeMaxHeight)
            .clip(shape)
            .background(colors.background)
            .border(0.5.dp, colors.border, shape)
            .padding(
                horizontal = POST_CARD_VIP_BADGE_HORIZONTAL_PADDING,
                vertical = POST_CARD_VIP_BADGE_VERTICAL_PADDING,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = metrics.vipBadgeFontSizeSp.sp,
                lineHeight = (metrics.vipBadgeFontSizeSp + 1f).sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
            fontWeight = FontWeight.SemiBold,
            color = colors.foreground,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.testTag(tag),
        )
    }
}

internal data class PostCardBadgeColors(
    val background: Color,
    val border: Color,
    val foreground: Color,
)

/** V6.3 微缩 VIP 徽标配色：柔和底色 + 细描边，克制精致不压昵称（Light/Dark/AMOLED 零紫色）。 */
internal fun postCardVipBadgeColors(label: String, isDark: Boolean): PostCardBadgeColors =
    if (isDark) {
        when (label) {
            "VVIP" -> PostCardBadgeColors(Color(0xFF2E281C), Color(0xFF5A4A2B), Color(0xFFE8C678))
            "SVIP" -> PostCardBadgeColors(Color(0xFF332022), Color(0xFF5C3538), Color(0xFFF09D9A))
            else -> PostCardBadgeColors(Color(0xFF2B2223), Color(0xFF4A383A), Color(0xFFD9A3A0))
        }
    } else {
        when (label) {
            "VVIP" -> PostCardBadgeColors(Color(0xFFFAF3E3), Color(0xFFE5D2A8), Color(0xFF8C6214))
            "SVIP" -> PostCardBadgeColors(Color(0xFFFBEBEB), Color(0xFFEBC6C6), Color(0xFFB33B38))
            else -> PostCardBadgeColors(Color(0xFFF7EFEF), Color(0xFFE4D0D0), Color(0xFF9C4D4A))
        }
    }

@Composable
private fun PostCardTinyChip(text: String, tag: String) {
    val tokens = LocalRippoThemeTokens.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = POST_CARD_TAG_FONT_SIZE,
            lineHeight = 12.sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
        ),
        fontWeight = FontWeight.Medium,
        color = tokens.textSecondary,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(RoundedCornerShape(POST_CARD_TAG_CORNER_RADIUS))
            .background(tokens.surfaceHigh)
            .padding(horizontal = 4.dp, vertical = 1.dp)
            .testTag(tag),
    )
}

@Composable
private fun PostCardFooterAboveMeta(
    data: PostCardData,
    text: String,
    metrics: PostCardScaleMetrics,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = RippoIcons.LocationPin,
            contentDescription = "位置",
            tint = tokens.textTertiary,
            modifier = Modifier.size(metrics.locationIconSize),
        )
        Text(
            text = text,
            fontSize = metrics.footerMetaFontSizeSp.sp,
            color = tokens.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("post_footer_meta_${data.id}"),
        )
    }
}

@Composable
private fun PostCardPageCard(
    card: RippoPageCard?,
    ownerPostId: String,
    onPageCardClick: ((RippoPageCard) -> Unit)?,
) {
    if (card == null) return
    if (card.title.isBlank() && card.pagePicUrl.isBlank() && card.pageUrl.isBlank()) return
    val tokens = LocalRippoThemeTokens.current
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(
                if (onPageCardClick != null) {
                    Modifier.clickable { onPageCardClick(card) }
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag("page_card_$ownerPostId"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (card.pagePicUrl.isNotBlank()) {
            AsyncImage(
                model = card.pagePicUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(6.dp)),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            if (card.title.isNotBlank()) {
                Text(
                    text = card.title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val host = rippoPageCardHost(card.pageUrl)
            if (host.isNotBlank()) {
                Text(
                    text = host,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PostCardRetweetBlock(
    origin: PostCardData,
    metrics: PostCardScaleMetrics,
    lineSpacingExtraSp: Float?,
    imageAdaptNightMode: Boolean,
    imageLoadQuality: String,
    onRetweetedPostClick: (() -> Unit)?,
    onMediaClick: ((List<RippoMedia>, Int) -> Unit)?,
    onPageCardClick: ((RippoPageCard) -> Unit)?,
    onMentionClick: ((String) -> Unit)?,
    onTopicClick: ((String) -> Unit)?,
    onLinkClick: ((String) -> Unit)?,
) {
    val tokens = LocalRippoThemeTokens.current
    val shape = RoundedCornerShape(10.dp)
    val navigable = origin.isNavigable && origin.screenName.isNotBlank()
    val extraSpacingSp = lineSpacingExtraSp?.takeIf { it.isFinite() && it >= 0f }?.coerceIn(0f, 16f)
    val repostLineHeight = when {
        extraSpacingSp != null ->
            (metrics.repostBodyFontSizeSp + (5.5f + extraSpacingSp) / metrics.spDivisor).sp
        else -> (metrics.repostBodyFontSizeSp * 1.42f).sp
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.repostBlockBg)
            .then(
                if (navigable && onRetweetedPostClick != null) {
                    Modifier.clickable(onClick = onRetweetedPostClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("repost_block_${origin.id}"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // 原博昵称前缀与原博富文本同一段渲染：首行即「@昵称：正文」，与 Share 转发块一致。
        val originHtml = origin.rawHtml.takeIf { it.isNotBlank() } ?: origin.text
        // 原博不可导航或昵称为空时不再拼出无主「@：」前缀。
        val prefixedHtml = if (origin.screenName.isNotBlank()) {
            "@${origin.screenName}：$originHtml"
        } else {
            originHtml
        }
        RippoRichText(
            html = prefixedHtml,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = metrics.repostBodyFontSizeSp.sp,
                lineHeight = repostLineHeight,
            ),
            onMentionClick = onMentionClick,
            onTopicClick = onTopicClick,
            onLinkClick = onLinkClick,
        )
        if (origin.media.isNotEmpty()) {
            RippoMediaGrid(
                media = origin.media,
                onMediaClick = onMediaClick?.let { handler ->
                    { _, index -> handler(origin.media, index) }
                },
                imageAdaptNightMode = imageAdaptNightMode,
                imageLoadQuality = imageLoadQuality,
            )
        }
        PostCardPageCard(
            card = origin.pageCard,
            ownerPostId = origin.id,
            onPageCardClick = onPageCardClick,
        )
        Text(
            text = postCardRetweetStatsLine(
                repostsCount = origin.repostsCount,
                commentsCount = origin.commentsCount,
                likesCount = origin.likesCount,
                isTop = origin.isTop,
                isEdited = origin.isEdited,
            ),
            style = MaterialTheme.typography.labelSmall,
            color = tokens.textTertiary,
            modifier = Modifier.testTag("repost_stats_${origin.id}"),
        )
    }
}

@Composable
private fun PostCardActionBar(
    data: PostCardData,
    metrics: PostCardScaleMetrics,
    liked: Boolean,
    favorited: Boolean,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onMenuCopy: () -> Unit,
    onMenuCopyLink: () -> Unit,
    onMenuCopyId: () -> Unit,
    onMenuShowMeta: () -> Unit,
    isReadLater: Boolean,
    onToggleReadLater: (() -> Unit)?,
    onRepostClick: () -> Unit,
    onCommentClick: () -> Unit,
    onLikeClick: () -> Unit,
    onLikeLongPressHint: () -> Unit,
    onBookmarkClick: () -> Unit,
    onQuickBlockClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    val metaColor = tokens.textSecondary
    val barHeight = metrics.actionBarHeight
    val iconSize = metrics.actionIconSize
    val countFontSize = metrics.actionCountFontSizeSp.sp
    val iconTextGap = metrics.actionIconTextGap
    val displayedLikes = postCardLikeDisplayedCount(
        serverCount = data.likesCount,
        serverLiked = data.isLiked,
        localLiked = liked,
    )
    val weights = postCardActionBarItemWeights(data.showPostFavoriteButton)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
            .testTag("post_action_bar_${data.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PostCardActionItem(
            modifier = Modifier.weight(weights[0]),
            barHeight = barHeight,
            testTag = "action_repost_${data.id}",
            countText = if (data.legacyActionLabels) {
                postCardActionCountLabel(data.repostsCount)?.let { "转发 $it" } ?: "转发"
            } else {
                postCardActionCountLabel(data.repostsCount)
            },
            countColor = metaColor,
            countFontSize = countFontSize,
            iconTextGap = iconTextGap,
            icon = {
                Icon(
                    imageVector = RippoIcons.Repost,
                    contentDescription = "转发",
                    tint = metaColor,
                    modifier = Modifier
                        .size(iconSize)
                        .testTag("action_repost_icon_${data.id}"),
                )
            },
            onClick = onRepostClick,
        )
        PostCardActionItem(
            modifier = Modifier.weight(weights[1]),
            barHeight = barHeight,
            testTag = "action_comment_${data.id}",
            countText = if (data.legacyActionLabels) {
                postCardActionCountLabel(data.commentsCount)?.let { "评论 $it" } ?: "评论"
            } else {
                postCardActionCountLabel(data.commentsCount)
            },
            countColor = metaColor,
            countFontSize = countFontSize,
            iconTextGap = iconTextGap,
            icon = {
                Icon(
                    imageVector = RippoIcons.Comment,
                    contentDescription = "评论",
                    tint = metaColor,
                    modifier = Modifier
                        .size(iconSize)
                        .testTag("action_comment_icon_${data.id}"),
                )
            },
            onClick = onCommentClick,
        )
        PostCardActionItem(
            modifier = Modifier.weight(weights[2]),
            barHeight = barHeight,
            testTag = "action_like_${data.id}",
            countText = if (data.legacyActionLabels) {
                postCardActionCountLabel(displayedLikes)?.let { "赞 $it" } ?: "赞"
            } else {
                postCardActionCountLabel(displayedLikes)
            },
            countColor = if (liked) tokens.likeActiveText else metaColor,
            countFontSize = countFontSize,
            iconTextGap = iconTextGap,
            icon = {
                Icon(
                    imageVector = if (liked) RippoIcons.LikeFilled else RippoIcons.LikeOutline,
                    contentDescription = "赞",
                    tint = if (liked) tokens.likeActiveIcon else metaColor,
                    modifier = Modifier
                        .size(iconSize)
                        .testTag("action_like_icon_${data.id}"),
                )
            },
            onClick = {
                if (postCardShouldTriggerLikeOnClick(data.likeByLongPress)) {
                    onLikeClick()
                } else {
                    onLikeLongPressHint()
                }
            },
            onLongClick = if (data.likeByLongPress) onLikeClick else null,
            onLongClickLabel = if (data.likeByLongPress) "长按点赞" else null,
        )
        if (data.showPostFavoriteButton) {
            PostCardActionItem(
                modifier = Modifier.weight(weights[3]),
                barHeight = barHeight,
                testTag = "action_bookmark_${data.id}",
                countText = null,
                countFontSize = countFontSize,
                iconTextGap = iconTextGap,
                icon = {
                    Icon(
                        imageVector = if (favorited) RippoIcons.BookmarkFilled else RippoIcons.BookmarkOutline,
                        contentDescription = "收藏或稍后再看",
                        tint = if (favorited) tokens.accent else metaColor,
                        modifier = Modifier
                            .size(iconSize)
                            .testTag("action_bookmark_icon_${data.id}"),
                    )
                },
                onClick = onBookmarkClick,
            )
        }

        Box(modifier = Modifier.weight(weights.last()), contentAlignment = Alignment.Center) {
            PostCardActionItem(
                modifier = Modifier.fillMaxWidth(),
                barHeight = barHeight,
                testTag = "action_more_${data.id}",
                countText = null,
                countFontSize = countFontSize,
                iconTextGap = iconTextGap,
                icon = {
                    Icon(
                        imageVector = RippoIcons.MoreHoriz,
                        contentDescription = "更多操作",
                        tint = metaColor,
                        modifier = Modifier
                            .size(iconSize)
                            .testTag("action_more_icon_${data.id}"),
                    )
                },
                onClick = { onMenuExpandedChange(true) },
            )
            PostCardOverflowMenu(
                data = data,
                expanded = menuExpanded,
                onDismissRequest = { onMenuExpandedChange(false) },
                onMenuCopy = onMenuCopy,
                onMenuCopyLink = onMenuCopyLink,
                onMenuCopyId = onMenuCopyId,
                onMenuShowMeta = onMenuShowMeta,
                isReadLater = isReadLater,
                onToggleReadLater = onToggleReadLater,
                onQuickBlockClick = onQuickBlockClick,
            )
        }
    }
}

@Composable
private fun PostCardOverflowMenu(
    data: PostCardData,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onMenuCopy: () -> Unit,
    onMenuCopyLink: () -> Unit,
    onMenuCopyId: () -> Unit,
    onMenuShowMeta: () -> Unit,
    isReadLater: Boolean,
    onToggleReadLater: (() -> Unit)?,
    onQuickBlockClick: (() -> Unit)?,
) {
    val tokens = LocalRippoThemeTokens.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
    ) {
        if (onQuickBlockClick != null) {
            DropdownMenuItem(
                text = { Text("屏蔽博主") },
                leadingIcon = {
                    Icon(
                        imageVector = RippoIcons.Shield,
                        contentDescription = null,
                        tint = tokens.textSecondary,
                        modifier = Modifier
                            .size(18.dp)
                            .testTag("post_menu_icon_block_${data.id}"),
                    )
                },
                onClick = {
                    onDismissRequest()
                    onQuickBlockClick()
                },
                modifier = Modifier.testTag("post_menu_block_${data.id}"),
            )
        }
        DropdownMenuItem(
            text = { Text("复制文本") },
            leadingIcon = {
                Icon(
                    imageVector = RippoIcons.Copy,
                    contentDescription = null,
                    tint = tokens.textSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .testTag("post_menu_icon_copy_${data.id}"),
                )
            },
            onClick = {
                onDismissRequest()
                onMenuCopy()
            },
            modifier = Modifier.testTag("post_menu_copy_${data.id}"),
        )
        DropdownMenuItem(
            text = { Text("复制微博链接") },
            leadingIcon = {
                Icon(
                    imageVector = RippoIcons.Link,
                    contentDescription = null,
                    tint = tokens.textSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .testTag("post_menu_icon_copy_link_${data.id}"),
                )
            },
            onClick = {
                onDismissRequest()
                onMenuCopyLink()
            },
            modifier = Modifier.testTag("post_menu_copy_link_${data.id}"),
        )
        DropdownMenuItem(
            text = { Text("复制微博 ID") },
            leadingIcon = {
                Icon(
                    imageVector = RippoIcons.Hash,
                    contentDescription = null,
                    tint = tokens.textSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .testTag("post_menu_icon_copy_id_${data.id}"),
                )
            },
            onClick = {
                onDismissRequest()
                onMenuCopyId()
            },
            modifier = Modifier.testTag("post_menu_copy_id_${data.id}"),
        )
        DropdownMenuItem(
            text = { Text("微博元信息") },
            leadingIcon = {
                Icon(
                    imageVector = RippoIcons.Info,
                    contentDescription = null,
                    tint = tokens.textSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .testTag("post_menu_icon_meta_${data.id}"),
                )
            },
            onClick = {
                onDismissRequest()
                onMenuShowMeta()
            },
            modifier = Modifier.testTag("post_menu_meta_${data.id}"),
        )
        if (onToggleReadLater != null) {
            DropdownMenuItem(
                text = { Text(if (isReadLater) "移出稍后再看" else "加入稍后再看") },
                leadingIcon = {
                    Icon(
                        imageVector = if (isReadLater) {
                            RippoIcons.BookmarkFilled
                        } else {
                            RippoIcons.BookmarkAdd
                        },
                        contentDescription = null,
                        tint = tokens.textSecondary,
                        modifier = Modifier
                            .size(18.dp)
                            .testTag("post_menu_icon_read_later_${data.id}"),
                    )
                },
                onClick = {
                    onDismissRequest()
                    onToggleReadLater()
                },
                modifier = Modifier.testTag("post_menu_read_later_${data.id}"),
            )
        }
    }
}

/** 卡片 ⋯ 菜单「复制微博链接」：优先 mid，回退内部 id。 */
private fun postCardStatusLink(data: PostCardData): String =
    "https://m.weibo.cn/status/${data.mid.ifBlank { data.id }}"

/** 卡片 ⋯ 菜单「复制微博 ID」：优先 mid，回退 id。 */
private fun postCardStatusId(data: PostCardData): String = data.mid.ifBlank { data.id }

/** 卡片 ⋯ 菜单「微博元信息」弹窗的逐行文案。 */
private fun postCardMetaInfoLines(data: PostCardData): List<String> = buildList {
    if (data.mid.isNotBlank()) add("mid：${data.mid}")
    if (data.mblogid.isNotBlank()) add("mblogid：${data.mblogid}")
    if (data.createdAt.isNotBlank()) add("完整发布时间：${data.createdAt}")
    if (data.editCount > 0) {
        add("编辑次数：${data.editCount} 次" + if (data.editAt.isNotBlank()) " · 最后编辑 ${data.editAt}" else "")
    }
    if (data.regionName.isNotBlank()) add("IP 属地：${data.regionName}")
    if (data.source.isNotBlank()) add("来源：${data.source}")
    if (data.verifiedReason.isNotBlank()) add("作者认证：${data.verifiedReason}")
}

@Composable
private fun PostCardMetaDialog(data: PostCardData, onDismiss: () -> Unit) {
    val tokens = LocalRippoThemeTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("post_meta_dialog_${data.id}"),
        title = { Text("微博元信息") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                postCardMetaInfoLines(data).forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textPrimary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PostCardActionItem(
    modifier: Modifier = Modifier,
    barHeight: Dp,
    testTag: String,
    countText: String?,
    countColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurfaceVariant,
    countFontSize: androidx.compose.ui.unit.TextUnit = POST_CARD_ACTION_ITEM_COUNT_FONT_SIZE,
    iconTextGap: Dp = POST_CARD_ACTION_ITEM_ICON_TEXT_GAP,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    Row(
        modifier = modifier
            .testTag(testTag)
            .height(barHeight)
            .clip(RoundedCornerShape(6.dp))
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                        onLongClickLabel = onLongClickLabel,
                    )
                } else {
                    Modifier.clickable(onClick = onClick)
                }
            )
            .padding(horizontal = POST_CARD_ACTION_ITEM_HORIZONTAL_PADDING),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(
            iconTextGap,
            Alignment.CenterHorizontally,
        ),
    ) {
        icon()
        if (countText != null) {
            Text(
                text = countText,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = countFontSize,
                    fontFeatureSettings = "tnum",
                ),
                color = countColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
