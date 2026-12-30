package dev.rippo.app.ui.detail

import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.rippo.app.core.designsystem.RippoAvatar
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoMediaGrid
import dev.rippo.app.core.designsystem.RippoOnlineErrorState
import dev.rippo.app.core.designsystem.RippoRichText
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.designsystem.WeiboTimeFormatter
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.richtext.RichTextAnnotatedBuilder
import dev.rippo.app.core.richtext.RichTextToken
import dev.rippo.app.core.richtext.WeiboEmoticonRegistry
import dev.rippo.app.core.richtext.WeiboRichTextParser
import dev.rippo.app.core.richtext.buildWeiboInlineEmoticonContent
import dev.rippo.app.core.theme.RippoThemeTokens
import dev.rippo.app.core.theme.LocalRippoAccentTokens
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.api.OnlineFailureKind
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPageCard
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.components.RippoInlineVerifiedBadge
import dev.rippo.app.ui.components.POST_CARD_LOCATION_ICON_SIZE
import dev.rippo.app.ui.components.POST_CARD_TAG_CORNER_RADIUS
import dev.rippo.app.ui.components.POST_CARD_TAG_FONT_SIZE
import dev.rippo.app.ui.components.POST_CARD_VIP_BADGE_CORNER_RADIUS
import dev.rippo.app.ui.components.POST_CARD_VIP_BADGE_FONT_SIZE
import dev.rippo.app.ui.components.POST_CARD_VIP_BADGE_HORIZONTAL_PADDING
import dev.rippo.app.ui.components.POST_CARD_VIP_BADGE_MAX_HEIGHT
import dev.rippo.app.ui.components.POST_CARD_VIP_BADGE_VERTICAL_PADDING
import dev.rippo.app.ui.components.postCardIsVerified
import dev.rippo.app.ui.components.postCardMetaLine
import dev.rippo.app.ui.components.postCardRegionLabel
import dev.rippo.app.ui.components.postCardVipBadge
import dev.rippo.app.ui.components.postCardVipBadgeColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 详情页底部吸顶切换栏标签 */
enum class DetailTab(val label: String) {
    COMMENTS("评论"),
    REPOSTS("转发"),
    LIKES("点赞")
}

/** V6.4：进入详情页后是否需要自动拉取全文（显式 isLongText 或明确截断尾标）。 */
internal fun postNeedsLongTextAutoLoad(post: RippoPost): Boolean {
    if (post.isLongText) return true
    val trimmed = post.text.trimEnd()
    return trimmed.endsWith("…全文") ||
        trimmed.endsWith("...全文") ||
        trimmed.endsWith("…展开") ||
        trimmed.endsWith("...展开")
}

/** §W5E-3「显示评论图片」四档。 */
enum class CommentImageDisplay(val label: String) {
    FOLLOW_POST("跟随微博图片"),
    ALWAYS("始终"),
    WIFI_ONLY("仅 Wi-Fi"),
    NEVER("不显示"),
}

/**
 * 「显示评论图片」判定：FOLLOW_POST 跟随微博图片（[feedImagesVisible]），
 * WIFI_ONLY 仅 Wi-Fi 下显示，NEVER 不显示。
 */
fun shouldShowCommentImage(
    display: CommentImageDisplay,
    isWifi: Boolean = true,
    feedImagesVisible: Boolean = true,
): Boolean = when (display) {
    CommentImageDisplay.FOLLOW_POST -> feedImagesVisible
    CommentImageDisplay.ALWAYS -> true
    CommentImageDisplay.WIFI_ONLY -> isWifi
    CommentImageDisplay.NEVER -> false
}

/**
 * §W5E-3「楼中楼评论优先按时间排序」：按 createdAt 升序（旧→新）。
 * 无法解析时间的条目排在最后并保持原相对顺序（sortedWith 稳定排序）。不修改入参。
 */
fun sortSubCommentsByTime(subComments: List<RippoComment>): List<RippoComment> {
    val zoneId = java.time.ZoneId.systemDefault()
    return subComments.sortedWith(
        compareBy<RippoComment> { comment ->
            WeiboTimeFormatter.parseToInstant(comment.createdAt, zoneId)?.toEpochMilli() ?: Long.MAX_VALUE
        }
    )
}

/**
 * V5 Wave 6D：详情列表里评论区首项 index（main_post=0、sticky_tabs=1，之后即首条评论/评论区空态）。
 */
const val DETAIL_COMMENTS_SECTION_INDEX: Int = 2

/**
 * V5 Wave 6D：进入详情页定位评论区时的滚动目标 index。
 * 加载失败时列表只有错误态（index 0），返回 -1 表示无需滚动。
 */
fun detailCommentsScrollTargetIndex(hasLoadFailure: Boolean): Int =
    if (hasLoadFailure) -1 else DETAIL_COMMENTS_SECTION_INDEX

/**
 * V5 Wave 6D：进入详情页是否需要执行一次评论定位/聚焦。
 * `alreadyHandled=true` 时不再重复触发（避免重组或评论异步到达时反复滚动/抢焦点）。
 */
fun shouldHandleDetailCommentFocus(
    focusCommentsOnEnter: Boolean,
    autoFocusCommentInputOnEnter: Boolean,
    alreadyHandled: Boolean,
): Boolean = !alreadyHandled && (focusCommentsOnEnter || autoFocusCommentInputOnEnter)

/** P1-4：通知点击定位评论后的柔和中性底色高亮时长（毫秒），到时淡出。 */
const val DETAIL_TARGET_COMMENT_HIGHLIGHT_MS: Long = 1_500L

/** P1-4：目标评论高亮淡出动画时长（毫秒）。 */
const val DETAIL_TARGET_COMMENT_FADE_MS: Int = 300

/** P1-4：目标评论在评论列表中的位置：根评论索引 + （命中楼中楼时）子评索引。 */
data class DetailTargetCommentPosition(
    val rootIndex: Int,
    val subIndex: Int = -1,
) {
    val isSubComment: Boolean get() = subIndex >= 0
}

/**
 * P1-4：在 [comments] 中定位 [targetId]。
 *
 * 命中根评论 id → `rootIndex` 且 `subIndex = -1`；命中根评论 `subComments`
 * （楼中楼）的 id → 对应根索引 + 子评索引；空/空白/未命中 → null。
 * 纯函数，不改动入参、不滚动、不崩溃。
 */
fun detailTargetCommentPosition(
    comments: List<RippoComment>,
    targetId: String?,
): DetailTargetCommentPosition? {
    val id = targetId?.trim().orEmpty()
    if (id.isEmpty()) return null
    comments.forEachIndexed { index, comment ->
        if (comment.id == id) return DetailTargetCommentPosition(index)
        val subIndex = detailSubCommentIndex(comment.subComments, id, 0)
        if (subIndex >= 0) return DetailTargetCommentPosition(index, subIndex)
    }
    return null
}

private fun detailSubCommentIndex(subComments: List<RippoComment>, id: String, depth: Int): Int {
    if (depth > 2) return -1
    subComments.forEachIndexed { index, sub ->
        if (sub.id == id) return index
        if (detailSubCommentIndex(sub.subComments, id, depth + 1) >= 0) return index
    }
    return -1
}

/** P1-4：目标评论所在根评论索引；未找到返回 -1。 */
fun detailTargetCommentIndex(comments: List<RippoComment>, targetId: String?): Int =
    detailTargetCommentPosition(comments, targetId)?.rootIndex ?: -1

/** P1-4：目标评论的列表滚动目标 index（= 2 + 根评论索引）；未找到返回 -1。 */
fun detailTargetCommentScrollIndex(comments: List<RippoComment>, targetId: String?): Int =
    detailTargetCommentPosition(comments, targetId)
        ?.let { DETAIL_COMMENTS_SECTION_INDEX + it.rootIndex } ?: -1

/**
 * P1-4：目标评论高亮状态机——从触发起 [elapsedMs] 毫秒内为高亮期，
 * 到达 [DETAIL_TARGET_COMMENT_HIGHLIGHT_MS] 后淡出结束（不再活跃）。
 */
fun detailTargetCommentHighlightActive(elapsedMs: Long): Boolean =
    elapsedMs in 0L until DETAIL_TARGET_COMMENT_HIGHLIGHT_MS

/** P1-4：目标评论高亮阶段（ACTIVE = 1500ms 高亮期，FADING = 淡出动画期，NONE = 结束）。 */
enum class DetailTargetCommentHighlightPhase { ACTIVE, FADING, NONE }

fun detailTargetCommentHighlightPhase(elapsedMs: Long): DetailTargetCommentHighlightPhase = when {
    elapsedMs < 0 ||
        elapsedMs >= DETAIL_TARGET_COMMENT_HIGHLIGHT_MS + DETAIL_TARGET_COMMENT_FADE_MS -> {
        DetailTargetCommentHighlightPhase.NONE
    }
    elapsedMs < DETAIL_TARGET_COMMENT_HIGHLIGHT_MS -> DetailTargetCommentHighlightPhase.ACTIVE
    else -> DetailTargetCommentHighlightPhase.FADING
}

/**
 * P2-1：评论 Tab 计数口径统一：服务端有总数时以总数为准（含未加载/翻页），
 * 总数为 0 但已加载到评论时回退到已加载数量，避免详情顶部与评论列表口径不一致。
 */
internal fun detailCommentTabLabel(totalCommentsCount: Int, loadedCommentsCount: Int): String {
    val count = when {
        totalCommentsCount > 0 -> totalCommentsCount
        loadedCommentsCount > 0 -> loadedCommentsCount
        else -> 0
    }
    return "评论 ($count)"
}

/** 已加载评论总数（根评论 + 各级楼中楼），用于与微博总数比较判断是否还有未加载评论。 */
fun detailLoadedCommentCount(comments: List<RippoComment>): Int =
    comments.sumOf { comment -> 1 + detailLoadedCommentCount(comment.subComments) }

/**
 * P1：通知定位目标评论的实时可见性判定（仅基于页面已持有的数据，不臆断被某条规则屏蔽）。
 * - VISIBLE：目标已在当前已加载列表内；
 * - LOAD_FAILED：评论加载失败，无法定位；
 * - PENDING：占位入口（评论尚未拉取：列表空、总数 0、无失败）——静默等待，不误报过滤/删除；
 * - NOT_LOADED：已加载评论总数少于服务端总数，目标可能在后续分页/回复中；
 * - MISSING：已加载覆盖总数但目标仍缺失（可能被过滤规则隐藏、已删除或暂不可见）。
 */
enum class DetailTargetCommentVisibility {
    NONE,
    VISIBLE,
    LOAD_FAILED,
    PENDING,
    NOT_LOADED,
    MISSING,
}

fun detailTargetCommentVisibility(
    comments: List<RippoComment>,
    targetId: String?,
    totalCommentsCount: Int,
    loadFailure: OnlineFailureKind?,
): DetailTargetCommentVisibility {
    val normalized = targetId?.trim().orEmpty()
    if (normalized.isEmpty()) return DetailTargetCommentVisibility.NONE
    if (loadFailure != null) return DetailTargetCommentVisibility.LOAD_FAILED
    if (detailTargetCommentPosition(comments, normalized) != null) {
        return DetailTargetCommentVisibility.VISIBLE
    }
    val total = totalCommentsCount.coerceAtLeast(0)
    val loaded = detailLoadedCommentCount(comments)
    return when {
        comments.isEmpty() -> {
            if (total > 0) {
                DetailTargetCommentVisibility.NOT_LOADED
            } else {
                DetailTargetCommentVisibility.PENDING
            }
        }
        total <= 0 || total > loaded -> DetailTargetCommentVisibility.NOT_LOADED
        else -> DetailTargetCommentVisibility.MISSING
    }
}

/**
 * 目标评论定位失败时的提示文案：
 * - 加载失败：明确提示重试，不误报屏蔽；
 * - 已加载数 < 服务端总数：可能只是尚未加载到底，不臆断删除/屏蔽；
 * - 已加载覆盖总数仍缺失：可能被过滤规则隐藏，也可能已删除/暂不可见，文案保持克制。
 */
fun detailTargetCommentNoticeMessage(status: DetailTargetCommentVisibility): String? = when (status) {
    DetailTargetCommentVisibility.LOAD_FAILED -> "评论加载失败，下拉刷新重试"
    DetailTargetCommentVisibility.NOT_LOADED -> "该评论可能尚未加载到，下拉刷新重试"
    DetailTargetCommentVisibility.MISSING -> "该评论可能已被过滤规则隐藏，或已删除/暂不可见"
    DetailTargetCommentVisibility.VISIBLE,
    DetailTargetCommentVisibility.NONE,
    DetailTargetCommentVisibility.PENDING -> null
}

/** P1-4：根评论高亮底色（V4 中性 surfaceHigh，相对 canvas 在浅/深/AMOLED 下均清晰可辨）。 */
fun detailRootCommentHighlightColor(tokens: RippoThemeTokens): Color = tokens.surfaceHigh

/** P1-4：楼中楼子评论高亮底色（V4 中性 surfaceHigh，相对父级 repostBlockBg 清晰可辨，消除 0 RGB 差）。 */
fun detailSubCommentHighlightColor(tokens: RippoThemeTokens): Color = tokens.surfaceHigh

/** 详情页转发记录简化条目 */
data class DetailRepostItem(
    val id: String,
    val user: RippoUser,
    val text: String,
    val createdAt: String
)

/** 微博详情页不可变状态 */
data class PostDetailUiState(
    val post: RippoPost,
    val comments: List<RippoComment> = emptyList(),
    val reposts: List<DetailRepostItem> = emptyList(),
    val likes: List<RippoUser> = emptyList(),
    val selectedTab: DetailTab = DetailTab.COMMENTS,
    val commentSort: CommentSort = CommentSort.HOT,
    val isSubmittingComment: Boolean = false,
    /** 评论加载失败（7 类在线失败）；非空时列表区统一走 RippoEmptyErrorState 人话文案。 */
    val loadFailure: OnlineFailureKind? = null,
    /** 下拉刷新进行中（由详情页 commentsReloadToken 触发的评论重载）。 */
    val isRefreshing: Boolean = false,
    /** 评论重载令牌：每次下拉刷新递增，驱动 RippoNavGraph 的评论拉取 LaunchedEffect。 */
    val commentsReloadToken: Int = 0,
    /** 点赞失败信息（由 DetailUiState.errorMessage 过滤后传入），供「开启点赞失败提示」Toast 展示。 */
    val likeErrorMessage: String? = null,
    /** P1-4：通知点击带入的目标评论 id；非空时进入详情自动定位该评论并短暂高亮。 */
    val targetCommentId: String? = null,
)

/** 微博详情页交互回调 */
data class PostDetailCallbacks(
    val onBack: () -> Unit = {},
    val onSelectTab: (DetailTab) -> Unit = {},
    val onChangeCommentSort: (CommentSort) -> Unit = {},
    val onPostMediaClick: (List<RippoMedia>, Int) -> Unit = { _, _ -> },
    val onCommentMediaClick: (RippoMedia) -> Unit = {},
    val onCopyText: (String) -> Unit = {},
    val onSubmitComment: (text: String, alsoRepost: Boolean) -> Boolean = { _, _ -> true },
    val onUserClick: (RippoUser) -> Unit = {},
    val onMentionClick: (String) -> Unit = {},
    val onTopicClick: ((String) -> Unit)? = null,
    val onLinkClick: (String) -> Unit = {},
    val onRetryLoad: () -> Unit = {},
    val onLoginClick: () -> Unit = {},
    val onToggleLike: () -> Unit = {},
    val onToggleFavorite: () -> Unit = {},
    val onRetweetedPostClick: (RippoPost) -> Unit = {},
    val onRefresh: () -> Unit = {},
    /** 是否已加入稍后再看（W5C-1 ⋮ 菜单「加入/移出稍后再看」的文案开关）。 */
    val isReadLater: Boolean = false,
    /** 非空时 ⋮ 菜单出现「加入/移出稍后再看」项。 */
    val onToggleReadLater: (() -> Unit)? = null,
    /** 「快转」直接转发（不带附加文本）回调，由外部调用 repostStatus(post.id, text = "")。 */
    val onQuickRepost: ((RippoPost) -> Unit)? = null,
    /** 评论/楼中楼点赞切换回调（默认空实现兼容旧调用）。 */
    val onToggleCommentLike: (RippoComment) -> Unit = {},
)

/**
 * 详情页头栏元信息：精确日期时间（不再只停留在模糊相对时间）+ 来源小尾巴。
 * 注意：按既有单测契约（PostDetailScreenW2Test），详情头栏恒显示完整时间戳，不受
 * [showAbsoluteTime] 影响；评论/转发原博/转发记录行则按 [showAbsoluteTime] 渲染。
 */
fun rippoDetailMetaLine(
    post: RippoPost,
    @Suppress("UNUSED_PARAMETER") showAbsoluteTime: Boolean = false,
    showSourceTail: Boolean = true,
): String {
    val time = WeiboTimeFormatter.formatFullTimestamp(post.createdAt)
    val source = post.source.trim()
    if (!showSourceTail || source.isEmpty()) return time
    val src = if (source.startsWith("来自")) source else "来自 $source"
    return if (time.isEmpty()) src else "$time  $src"
}

/** 详情页「复制微博链接」用的规范地址。 */
fun rippoPostStatusLink(post: RippoPost): String =
    "https://m.weibo.cn/status/${post.mid.ifBlank { post.id }}"

/** 详情页「复制微博 ID」：优先 mid，回退 id。 */
fun rippoPostStatusId(post: RippoPost): String = post.mid.ifBlank { post.id }

/** 详情页「微博元信息」弹窗逐行文案：mid / mblogid / 完整时间 / 编辑 / 属地 / 来源 / 作者认证。 */
fun rippoPostMetaInfoLines(post: RippoPost): List<String> = buildList {
    add("mid：${post.mid.ifBlank { post.id }}")
    if (post.mblogid.isNotBlank()) add("mblogid：${post.mblogid}")
    add("发布时间：${WeiboTimeFormatter.formatFullTimestamp(post.createdAt)}")
    if (post.editCount > 0) {
        add("编辑次数：${post.editCount} 次" + if (post.editAt.isNotBlank()) " · 最后编辑 ${post.editAt}" else "")
    }
    if (post.regionName.isNotBlank()) add("IP 属地：${post.regionName}")
    if (post.source.isNotBlank()) add("来源：${post.source}")
    if (post.author.verifiedReason.isNotBlank()) add("作者认证：${post.author.verifiedReason}")
}

/** 转发原博底部一行 Share 式紧凑统计（转发 7 | 评论 3 | 点赞 18 已编辑）。 */
fun rippoDetailRepostStatsLine(origin: RippoPost): String {
    val base = "转发 ${origin.repostsCount} | 评论 ${origin.commentsCount} | 点赞 ${origin.likesCount}"
    return if (origin.isEdited) "$base 已编辑" else base
}

/**
 * 微博详情页（V6.3 Share 风格重塑）：RippoAvatar / RippoRichText / RippoMediaGrid 统一组件，
 * 40dp 吸顶三栏 Tab（转发 / 评论 / 赞）+ 36dp 独立排序副栏，
 * 52dp 平静底栏（空闲态「说点什么吧……」+ 赞/转发，聚焦或输入态平滑展开同时转发 + 发送），
 * 错误/空态统一 RippoEmptyErrorState。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PostDetailScreen(
    state: PostDetailUiState,
    callbacks: PostDetailCallbacks = PostDetailCallbacks(),
    modifier: Modifier = Modifier,
    showAbsoluteTime: Boolean = false,
    showSourceTail: Boolean = true,
    /**
     * isLongText 主帖的全文加载器：点击「查看全文」时按帖子 id 请求一次，成功后替换正文并展开；
     * 返回空白或抛错时保留摘要并展示可重试失败态。null 时保持旧的本地展开行为。
     */
    onLoadLongText: (suspend (String) -> String)? = null,
    /** §W5E-3「显示评论图片」：默认跟随微博图片（现状=始终显示）。 */
    commentImageDisplay: CommentImageDisplay = CommentImageDisplay.FOLLOW_POST,
    isWifi: Boolean = true,
    feedImagesVisible: Boolean = true,
    /** §W5E-3「楼中楼评论优先按时间排序」：true 时楼中楼按时间升序（旧→新）。 */
    preferTimeSortedSubComments: Boolean = false,
    /** §W5E-3「开启微博正文页 Tab 滑动切换」：默认 false 保持单 LazyColumn（长截图友好）。 */
    enableTabSwipe: Boolean = false,
    /** §W5E-3「开启点赞失败提示」：true 且 likeErrorMessage 非空时弹 Toast；默认 false = 现状。 */
    likeFailureToastEnabled: Boolean = false,
    /** §W5E-3「开启微博快转」：true 且提供 onQuickRepost 时 ⋮ 菜单展示「快转」；默认 false = 现状。 */
    quickRepostEnabled: Boolean = false,
    /** §W5D-2「微博评论楼中楼显示」：false 时隐藏评论行下的嵌套子回复楼中楼。 */
    commentThreadDisplay: Boolean = true,
    /** §W5D-2「点赞通过长按触发」：true 时详情页点赞按钮改为长按触发、单击弹提示防误触。 */
    likeByLongPress: Boolean = false,
    /** §W5D-2「图片适配夜间模式」：透传给 RippoMediaGrid（主帖/转发原博/评论配图）。 */
    imageAdaptNightMode: Boolean = false,
    /** §W5D-2「微博图片加载质量」：透传给 RippoMediaGrid。 */
    imageLoadQuality: String = "AUTO",
    /** V5 Wave 6D：进入详情页直接定位评论区（卡片评论图标入口 = true；其余入口默认 false 保持原行为）。 */
    focusCommentsOnEnter: Boolean = false,
    /** V5 Wave 6D：定位评论区后自动聚焦底栏输入框并唤起键盘（需配合 [focusCommentsOnEnter]）。 */
    autoFocusCommentInputOnEnter: Boolean = false,
    /** W6E：路由层持有单列滚动状态，退出图片查看器等二级页返回后保持阅读位置。 */
    externalListState: LazyListState? = null,
    /** W6E：路由层持有分页各页滚动状态（COMMENTS / REPOSTS / LIKES）。 */
    externalTabListStates: Map<DetailTab, LazyListState>? = null,
    /** V5.1：IP 属地显示位置（默认 HEADER_SUBLINE；HIDDEN 时隐藏详情头栏属地）。 */
    ipLocationPosition: String = "HEADER_SUBLINE",
    /** V5.1：控制详情头栏昵称后的内联认证 V 标与 VIP 徽标显示。 */
    showPostNameIcons: Boolean = true,
    /** P2：非空且 [PostDetailUiState.post] 已编辑时，点击「已编辑」提示打开编辑历史页。 */
    onOpenEditHistory: (() -> Unit)? = null,
) {
    val clipboard = LocalClipboardManager.current
    val tokens = LocalRippoThemeTokens.current
    val context = LocalContext.current
    var draftComment by rememberSaveable(state.post.id) { mutableStateOf("") }
    var alsoRepost by rememberSaveable(state.post.id) { mutableStateOf(false) }
    // 全文可能很大，不写入 saved state（避免 TransactionTooLargeException）；但必须放在 LazyColumn 外，
    // 使主帖项离屏回收后滚回时仍能读回全文。
    var loadedLongText by remember(state.post.id) { mutableStateOf("") }
    var loadedRepostLongText by remember(state.post.id, state.post.retweetedPost?.id) { mutableStateOf("") }
    var detailMenuExpanded by remember(state.post.id) { mutableStateOf(false) }
    var showMetaDialog by remember(state.post.id) { mutableStateOf(false) }
    // V5 Wave 6D：卡片评论图标直达评论区。单列与 pager 评论页各自持有列表 state；
    // 是否已处理按帖子 id 记忆，post.id 变化时重置并允许再次触发。
    val defaultSingleListState = rememberLazyListState()
    val singleListState = externalListState ?: defaultSingleListState
    val defaultCommentsListState = rememberLazyListState()
    val commentsListState =
        externalTabListStates?.get(DetailTab.COMMENTS) ?: defaultCommentsListState
    val detailPagerState = rememberPagerState(
        initialPage = state.selectedTab.ordinal.coerceIn(0, DetailTab.entries.lastIndex),
        pageCount = { DetailTab.entries.size },
    )
    val commentInputFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    // W6E：保存到路由项状态，图片查看器退出返回详情时不重复跳转评论区/抢焦点。
    var commentFocusHandled by rememberSaveable(state.post.id) { mutableStateOf(false) }
    // P1-4：通知点击定位评论。按（post.id + targetCommentId）记忆是否已触发，防重组/返回重复滚动。
    val targetCommentId = state.targetCommentId?.trim()?.takeIf { it.isNotEmpty() }
    var targetCommentHandled by rememberSaveable(state.post.id, targetCommentId) {
        mutableStateOf(false)
    }
    var highlightedCommentId by remember(state.post.id) { mutableStateOf<String?>(null) }
    var highlightedSubCommentId by remember(state.post.id) { mutableStateOf<String?>(null) }
    var targetCommentVisibility by remember(state.post.id, targetCommentId) {
        mutableStateOf(DetailTargetCommentVisibility.NONE)
    }
    var subCommentThreadId by rememberSaveable(state.post.id) { mutableStateOf<String?>(null) }
    val subCommentThreadRoot =
        subCommentThreadId?.let { id -> state.comments.firstOrNull { it.id == id } }
    val detailScope = rememberCoroutineScope()
    val latestSelectedTab = rememberUpdatedState(state.selectedTab)
    val latestLoadFailure = rememberUpdatedState(state.loadFailure)
    val latestComments = rememberUpdatedState(state.comments)
    val latestCommentsCount = rememberUpdatedState(state.post.commentsCount)
    val latestFocusCommentsOnEnter = rememberUpdatedState(focusCommentsOnEnter)
    val latestCallbacks = rememberUpdatedState(callbacks)

    LaunchedEffect(state.post.id, focusCommentsOnEnter, autoFocusCommentInputOnEnter) {
        // P1-4：带目标评论的入口由下方 targetCommentId 定位接管，避免两处滚动互相取消。
        if (targetCommentId != null) return@LaunchedEffect
        if (!shouldHandleDetailCommentFocus(
                focusCommentsOnEnter = focusCommentsOnEnter,
                autoFocusCommentInputOnEnter = autoFocusCommentInputOnEnter,
                alreadyHandled = commentFocusHandled,
            )
        ) {
            return@LaunchedEffect
        }
        commentFocusHandled = true
        // 评论区属于 COMMENTS 页签：先切页签，避免只滚动当前页而没落在评论区。
        if (latestSelectedTab.value != DetailTab.COMMENTS) {
            latestCallbacks.value.onSelectTab(DetailTab.COMMENTS)
        }
        if (enableTabSwipe) {
            // pager 模式：页切换由 DetailSwipeableTabPager 的 selectedTab 同步 effect 负责；
            // 此处等待评论页真正停稳（该页 LazyColumn 已挂载）后再滚动，避免与切换动画相互取消。
            if (detailPagerState.settledPage != DetailTab.COMMENTS.ordinal) {
                snapshotFlow { detailPagerState.settledPage }
                    .first { it == DetailTab.COMMENTS.ordinal }
            }
        }
        if (latestFocusCommentsOnEnter.value) {
            val targetIndex = detailCommentsScrollTargetIndex(latestLoadFailure.value != null)
            if (targetIndex >= 0) {
                val targetListState = if (enableTabSwipe) commentsListState else singleListState
                targetListState.animateScrollToItem(targetIndex)
            }
        }
        if (autoFocusCommentInputOnEnter) {
            commentInputFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    LaunchedEffect(
        state.post.id,
        targetCommentId,
        state.comments,
        state.post.commentsCount,
        state.loadFailure,
        state.selectedTab,
    ) {
        if (targetCommentId == null) {
            targetCommentVisibility = DetailTargetCommentVisibility.NONE
            return@LaunchedEffect
        }
        // P1：等一帧布局/状态稳定，再按最新评论列表与失败态做实时可见性校验（避免误报屏蔽/删除）。
        withFrameNanos { }
        val visibility = detailTargetCommentVisibility(
            comments = latestComments.value,
            targetId = targetCommentId,
            totalCommentsCount = latestCommentsCount.value,
            loadFailure = latestLoadFailure.value,
        )
        if (visibility != DetailTargetCommentVisibility.VISIBLE) {
            targetCommentVisibility = visibility
            if (targetCommentHandled) {
                // 定位完成后评论被刷新/过滤/删除：实时撤掉高亮并保留准确提示。
                highlightedCommentId = null
                highlightedSubCommentId = null
                if (state.selectedTab == DetailTab.COMMENTS) {
                    // 提示条在评论区顶部；回到评论区开头让用户看得到准确原因。
                    val targetListState = if (enableTabSwipe) commentsListState else singleListState
                    targetListState.animateScrollToItem(DETAIL_COMMENTS_SECTION_INDEX)
                }
                return@LaunchedEffect
            }
            if (visibility == DetailTargetCommentVisibility.LOAD_FAILED) return@LaunchedEffect
            if (latestComments.value.isEmpty()) {
                // 评论尚未加载到：先定位到评论区（显示空态/加载位），评论到达后 effect 会重跑。
                if (state.selectedTab == DetailTab.COMMENTS) {
                    val targetListState = if (enableTabSwipe) commentsListState else singleListState
                    targetListState.animateScrollToItem(DETAIL_COMMENTS_SECTION_INDEX)
                } else {
                    latestCallbacks.value.onSelectTab(DetailTab.COMMENTS)
                }
            } else if (state.selectedTab != DetailTab.COMMENTS) {
                latestCallbacks.value.onSelectTab(DetailTab.COMMENTS)
            }
            return@LaunchedEffect
        }

        targetCommentVisibility = DetailTargetCommentVisibility.NONE
        if (targetCommentHandled) return@LaunchedEffect
        if (state.selectedTab != DetailTab.COMMENTS) {
            latestCallbacks.value.onSelectTab(DetailTab.COMMENTS)
            return@LaunchedEffect
        }
        if (enableTabSwipe && detailPagerState.settledPage != DetailTab.COMMENTS.ordinal) {
            snapshotFlow { detailPagerState.settledPage }
                .first { it == DetailTab.COMMENTS.ordinal }
        }
        // 切页/等待停稳期间列表可能再次刷新：解析前再等一帧并重新校验。
        withFrameNanos { }
        val settledComments = latestComments.value
        val settledVisibility = detailTargetCommentVisibility(
            comments = settledComments,
            targetId = targetCommentId,
            totalCommentsCount = latestCommentsCount.value,
            loadFailure = latestLoadFailure.value,
        )
        val position = if (settledVisibility == DetailTargetCommentVisibility.VISIBLE) {
            detailTargetCommentPosition(settledComments, targetCommentId)
        } else {
            null
        }
        if (position == null) {
            targetCommentVisibility = settledVisibility
            return@LaunchedEffect
        }
        val targetListState = if (enableTabSwipe) commentsListState else singleListState
        targetListState.animateScrollToItem(DETAIL_COMMENTS_SECTION_INDEX + position.rootIndex)
        // 滚动完成后再校验一次：目标若刚刚消失/移位则不高亮，改给提示或更新滚动位置。
        withFrameNanos { }
        val finalComments = latestComments.value
        val finalVisibility = detailTargetCommentVisibility(
            comments = finalComments,
            targetId = targetCommentId,
            totalCommentsCount = latestCommentsCount.value,
            loadFailure = latestLoadFailure.value,
        )
        val finalPosition = if (finalVisibility == DetailTargetCommentVisibility.VISIBLE) {
            detailTargetCommentPosition(finalComments, targetCommentId)
        } else {
            null
        }
        if (finalPosition == null) {
            targetCommentVisibility = finalVisibility
            return@LaunchedEffect
        }
        if (finalPosition != position) {
            targetListState.animateScrollToItem(DETAIL_COMMENTS_SECTION_INDEX + finalPosition.rootIndex)
        }
        targetCommentHandled = true
        val finalRoot = finalComments[finalPosition.rootIndex]
        highlightedCommentId = finalRoot.id
        highlightedSubCommentId = if (finalPosition.isSubComment) {
            finalRoot.subComments.getOrNull(finalPosition.subIndex)?.id
        } else {
            null
        }
    }

    LaunchedEffect(highlightedCommentId) {
        val activeId = highlightedCommentId ?: return@LaunchedEffect
        delay(DETAIL_TARGET_COMMENT_HIGHLIGHT_MS)
        if (highlightedCommentId == activeId) {
            highlightedCommentId = null
            highlightedSubCommentId = null
        }
    }

    LaunchedEffect(likeFailureToastEnabled, state.likeErrorMessage, state.post.id) {
        val message = state.likeErrorMessage
        if (likeFailureToastEnabled && !message.isNullOrBlank()) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    val handleCopy: (String) -> Unit = { text ->
        clipboard.setText(AnnotatedString(text))
        callbacks.onCopyText(text)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.canvas,
        topBar = {
            RippoTopBar(
                title = "微博正文",
                applyStatusBarInsets = true,
                navigationIcon = {
                    IconButton(
                        onClick = callbacks.onBack,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    val likeContentDesc = if (state.post.isLiked) "取消点赞" else "点赞"
                    if (likeByLongPress) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .combinedClickable(
                                    role = Role.Button,
                                    onClick = {
                                        Toast.makeText(
                                            context,
                                            "已开启长按点赞防误触",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    onLongClick = callbacks.onToggleLike,
                                )
                                .semantics { contentDescription = likeContentDesc }
                                .testTag("detail_like_toggle")
                        ) {
                            Icon(
                                imageVector = if (state.post.isLiked) RippoIcons.LikeFilled else RippoIcons.LikeOutline,
                                contentDescription = null,
                                tint = if (state.post.isLiked) tokens.likeActiveIcon else tokens.textSecondary
                            )
                        }
                    } else {
                        IconButton(
                            onClick = callbacks.onToggleLike,
                            modifier = Modifier.testTag("detail_like_toggle")
                        ) {
                            Icon(
                                imageVector = if (state.post.isLiked) RippoIcons.LikeFilled else RippoIcons.LikeOutline,
                                contentDescription = likeContentDesc,
                                tint = if (state.post.isLiked) tokens.likeActiveIcon else tokens.textSecondary
                            )
                        }
                    }
                    IconButton(
                        onClick = callbacks.onToggleFavorite,
                        modifier = Modifier.testTag("detail_favorite_toggle")
                    ) {
                        Icon(
                            imageVector = if (state.post.isFavorited) RippoIcons.BookmarkFilled else RippoIcons.BookmarkOutline,
                            contentDescription = if (state.post.isFavorited) "取消收藏" else "收藏",
                            tint = if (state.post.isFavorited) tokens.accent else tokens.textSecondary
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { detailMenuExpanded = true },
                            modifier = Modifier.testTag("detail_more_menu")
                        ) {
                            Icon(
                                imageVector = RippoIcons.MoreHoriz,
                                contentDescription = "更多",
                                tint = tokens.textSecondary
                            )
                        }
                        DropdownMenu(
                            expanded = detailMenuExpanded,
                            onDismissRequest = { detailMenuExpanded = false }
                        ) {
                            if (quickRepostEnabled && callbacks.onQuickRepost != null) {
                                DropdownMenuItem(
                                    text = { Text("快转") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = RippoIcons.Repost,
                                            contentDescription = null,
                                            tint = tokens.textSecondary,
                                            modifier = Modifier
                                                .size(18.dp)
                                                .testTag("detail_menu_icon_quick_repost"),
                                        )
                                    },
                                    onClick = {
                                        detailMenuExpanded = false
                                        callbacks.onQuickRepost.invoke(state.post)
                                    },
                                    modifier = Modifier.testTag("detail_menu_quick_repost")
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("复制微博链接") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = RippoIcons.Link,
                                        contentDescription = null,
                                        tint = tokens.textSecondary,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .testTag("detail_menu_icon_copy_link"),
                                    )
                                },
                                onClick = {
                                    detailMenuExpanded = false
                                    handleCopy(rippoPostStatusLink(state.post))
                                },
                                modifier = Modifier.testTag("detail_menu_copy_link")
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
                                            .testTag("detail_menu_icon_copy_id"),
                                    )
                                },
                                onClick = {
                                    detailMenuExpanded = false
                                    handleCopy(rippoPostStatusId(state.post))
                                },
                                modifier = Modifier.testTag("detail_menu_copy_id")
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
                                            .testTag("detail_menu_icon_meta"),
                                    )
                                },
                                onClick = {
                                    detailMenuExpanded = false
                                    showMetaDialog = true
                                },
                                modifier = Modifier.testTag("detail_menu_meta")
                            )
                            if (callbacks.onToggleReadLater != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(if (callbacks.isReadLater) "移出稍后再看" else "加入稍后再看")
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (callbacks.isReadLater) {
                                                RippoIcons.BookmarkFilled
                                            } else {
                                                RippoIcons.BookmarkAdd
                                            },
                                            contentDescription = null,
                                            tint = tokens.textSecondary,
                                            modifier = Modifier
                                                .size(18.dp)
                                                .testTag("detail_menu_icon_read_later"),
                                        )
                                    },
                                    onClick = {
                                        detailMenuExpanded = false
                                        callbacks.onToggleReadLater.invoke()
                                    },
                                    modifier = Modifier.testTag("detail_menu_read_later")
                                )
                            }
                        }
                    }
                },
                containerColor = tokens.cardSurface,
                contentColor = tokens.textPrimary
            )
        },
        bottomBar = {
            QuickCommentBar(
                text = draftComment,
                alsoRepost = alsoRepost,
                isSubmitting = state.isSubmittingComment,
                isLiked = state.post.isLiked,
                likeByLongPress = likeByLongPress,
                onTextChange = { draftComment = it },
                onToggleAlsoRepost = { alsoRepost = !alsoRepost },
                onToggleLike = callbacks.onToggleLike,
                onQuickRepostIntent = {
                    alsoRepost = true
                    commentInputFocusRequester.requestFocus()
                    keyboardController?.show()
                },
                onSubmit = {
                    val trimmed = draftComment.trim()
                    if (trimmed.isNotEmpty() && callbacks.onSubmitComment(trimmed, alsoRepost)) {
                        draftComment = ""
                    }
                },
                inputFocusRequester = commentInputFocusRequester,
            )
        }
    ) { innerPadding ->
        if (enableTabSwipe) {
            DetailSwipeableTabPager(
                state = state,
                callbacks = callbacks,
                pagerState = detailPagerState,
                commentsListState = commentsListState,
                commentImageDisplay = commentImageDisplay,
                isWifi = isWifi,
                feedImagesVisible = feedImagesVisible,
                preferTimeSortedSubComments = preferTimeSortedSubComments,
                commentThreadDisplay = commentThreadDisplay,
                likeByLongPress = likeByLongPress,
                imageAdaptNightMode = imageAdaptNightMode,
                imageLoadQuality = imageLoadQuality,
                showAbsoluteTime = showAbsoluteTime,
                showSourceTail = showSourceTail,
                highlightedCommentId = highlightedCommentId,
                highlightedSubCommentId = highlightedSubCommentId,
                targetCommentVisibility = targetCommentVisibility,
                onOpenSubCommentThread = { comment -> subCommentThreadId = comment.id },
                onLoadLongText = onLoadLongText,
                loadedLongText = loadedLongText,
                onLoadedLongTextChange = { loadedLongText = it },
                loadedRepostLongText = loadedRepostLongText,
                onLoadedRepostLongTextChange = { loadedRepostLongText = it },
                handleCopy = handleCopy,
                externalTabListStates = externalTabListStates,
                ipLocationPosition = ipLocationPosition,
                showPostNameIcons = showPostNameIcons,
                onOpenEditHistory = onOpenEditHistory,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        } else {
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = callbacks.onRefresh,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .testTag("detail_pull_to_refresh"),
            ) {
                LazyColumn(
                    state = singleListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("detail_list"),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    item(key = "main_post") {
                        DetailPostHeaderAndBody(
                            post = state.post,
                            onPostMediaClick = callbacks.onPostMediaClick,
                            onCopyText = handleCopy,
                            onUserClick = callbacks.onUserClick,
                            onMentionClick = callbacks.onMentionClick,
                            onTopicClick = callbacks.onTopicClick,
                            onLinkClick = callbacks.onLinkClick,
                            showAbsoluteTime = showAbsoluteTime,
                            showSourceTail = showSourceTail,
                            onRetweetedPostClick = callbacks.onRetweetedPostClick,
                            onLoadLongText = onLoadLongText,
                            loadedLongText = loadedLongText,
                            onLoadedLongTextChange = { loadedLongText = it },
                            loadedRepostLongText = loadedRepostLongText,
                            onLoadedRepostLongTextChange = { loadedRepostLongText = it },
                            imageAdaptNightMode = imageAdaptNightMode,
                            imageLoadQuality = imageLoadQuality,
                            ipLocationPosition = ipLocationPosition,
                            showPostNameIcons = showPostNameIcons,
                            onOpenEditHistory = onOpenEditHistory,
                        )
                    }

                    stickyHeader(key = "sticky_tabs") {
                        DetailStickyTabBar(
                            post = state.post,
                            selectedTab = state.selectedTab,
                            commentSort = state.commentSort,
                            onSelectTab = callbacks.onSelectTab,
                            onChangeCommentSort = callbacks.onChangeCommentSort,
                            showSortStrip = state.loadFailure == null,
                            loadedCommentsCount = state.comments.size,
                        )
                    }

                    detailTabContentItems(
                        state = state,
                        tab = state.selectedTab,
                        callbacks = callbacks,
                        handleCopy = handleCopy,
                        commentImageDisplay = commentImageDisplay,
                        isWifi = isWifi,
                        feedImagesVisible = feedImagesVisible,
                        preferTimeSortedSubComments = preferTimeSortedSubComments,
                        commentThreadDisplay = commentThreadDisplay,
                        likeByLongPress = likeByLongPress,
                        imageAdaptNightMode = imageAdaptNightMode,
                        imageLoadQuality = imageLoadQuality,
                        showAbsoluteTime = showAbsoluteTime,
                        highlightedCommentId = highlightedCommentId,
                        highlightedSubCommentId = highlightedSubCommentId,
                        targetCommentVisibility = targetCommentVisibility,
                        onOpenSubCommentThread = { comment -> subCommentThreadId = comment.id },
                    )
                }
            }
        }
    }

    if (showMetaDialog) {
        AlertDialog(
            onDismissRequest = { showMetaDialog = false },
            title = { Text("微博元信息") },
            text = {
                Column {
                    rippoPostMetaInfoLines(state.post).forEach { line ->
                        Text(text = line, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMetaDialog = false }) { Text("关闭") }
            },
            modifier = Modifier.testTag("detail_meta_dialog")
        )
    }

    if (commentThreadDisplay) {
        subCommentThreadRoot?.let { root ->
            DetailSubCommentThreadDialog(
                comment = root,
                subComments = if (preferTimeSortedSubComments) {
                    sortSubCommentsByTime(root.subComments)
                } else {
                    root.subComments
                },
                onDismiss = { subCommentThreadId = null },
                onViewOriginal = {
                    subCommentThreadId = null
                    if (state.selectedTab != DetailTab.COMMENTS) {
                        latestCallbacks.value.onSelectTab(DetailTab.COMMENTS)
                    }
                    detailScope.launch {
                        if (enableTabSwipe &&
                            detailPagerState.settledPage != DetailTab.COMMENTS.ordinal
                        ) {
                            snapshotFlow { detailPagerState.settledPage }
                                .first { it == DetailTab.COMMENTS.ordinal }
                        }
                        val targetListState =
                            if (enableTabSwipe) commentsListState else singleListState
                        targetListState.animateScrollToItem(0)
                    }
                },
                onCopyText = handleCopy,
                showAbsoluteTime = showAbsoluteTime,
                onToggleCommentLike = callbacks.onToggleCommentLike,
                likeByLongPress = likeByLongPress,
            )
        }
    }
}

@Composable
private fun DetailStickyTabBar(
    post: RippoPost,
    selectedTab: DetailTab,
    commentSort: CommentSort,
    onSelectTab: (DetailTab) -> Unit,
    onChangeCommentSort: (CommentSort) -> Unit,
    showSortStrip: Boolean = true,
    loadedCommentsCount: Int = 0,
) {
    val tokens = LocalRippoThemeTokens.current
    Surface(color = tokens.cardSurface) {
        Column {
            DetailStickyTabs(
                post = post,
                selectedTab = selectedTab,
                onSelectTab = onSelectTab,
                loadedCommentsCount = loadedCommentsCount,
            )
            HorizontalDivider(thickness = 0.5.dp, color = tokens.hairline)
            if (selectedTab == DetailTab.COMMENTS && showSortStrip) {
                DetailCommentSortStrip(
                    commentSort = commentSort,
                    onChangeCommentSort = onChangeCommentSort,
                )
            }
        }
    }
}

private fun LazyListScope.detailTabContentItems(
    state: PostDetailUiState,
    tab: DetailTab,
    callbacks: PostDetailCallbacks,
    handleCopy: (String) -> Unit,
    commentImageDisplay: CommentImageDisplay,
    isWifi: Boolean,
    feedImagesVisible: Boolean,
    preferTimeSortedSubComments: Boolean,
    commentThreadDisplay: Boolean = true,
    likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    showAbsoluteTime: Boolean,
    highlightedCommentId: String? = null,
    highlightedSubCommentId: String? = null,
    targetCommentVisibility: DetailTargetCommentVisibility = DetailTargetCommentVisibility.NONE,
    onOpenSubCommentThread: ((RippoComment) -> Unit)? = null,
) {
    val failure = state.loadFailure
    if (failure != null) {
        if (tab == DetailTab.COMMENTS) {
            detailTargetCommentNoticeMessage(targetCommentVisibility)?.let { notice ->
                item(key = "detail_target_comment_notice") {
                    DetailTargetCommentNotice(message = notice)
                }
            }
        }
        item(key = "detail_load_error") {
            DetailLoadErrorState(
                failureKind = failure,
                onRetryClick = callbacks.onRetryLoad,
                onLoginClick = callbacks.onLoginClick
            )
        }
        return
    }
    when (tab) {
        DetailTab.COMMENTS -> {
            detailTargetCommentNoticeMessage(targetCommentVisibility)?.let { notice ->
                item(key = "detail_target_comment_notice") {
                    DetailTargetCommentNotice(message = notice)
                }
            }
            if (state.comments.isEmpty()) {
                item(key = "empty_comments") {
                    DetailEmptyState(
                        testTag = "detail_empty_comments",
                        title = "暂无评论",
                        message = "还没有评论，来抢沙发吧。"
                    )
                }
            } else {
                items(state.comments, key = { "c_${it.id}" }) { comment ->
                    CommentFloorItem(
                        comment = comment,
                        onCommentMediaClick = callbacks.onCommentMediaClick,
                        onCopyText = handleCopy,
                        onUserClick = callbacks.onUserClick,
                        onMentionClick = callbacks.onMentionClick,
                        onTopicClick = callbacks.onTopicClick ?: {},
                        onLinkClick = callbacks.onLinkClick,
                        showAbsoluteTime = showAbsoluteTime,
                        showCommentImage = shouldShowCommentImage(
                            display = commentImageDisplay,
                            isWifi = isWifi,
                            feedImagesVisible = feedImagesVisible,
                        ),
                        preferTimeSortedSubComments = preferTimeSortedSubComments,
                        commentThreadDisplay = commentThreadDisplay,
                        likeByLongPress = likeByLongPress,
                        imageAdaptNightMode = imageAdaptNightMode,
                        imageLoadQuality = imageLoadQuality,
                        highlighted = highlightedCommentId == comment.id,
                        highlightedSubCommentId = highlightedSubCommentId,
                        onOpenSubCommentThread = onOpenSubCommentThread?.let { open ->
                            { open(comment) }
                        },
                        onToggleCommentLike = callbacks.onToggleCommentLike,
                    )
                    DetailInsetHairlineDivider(startPadding = 62.dp)
                }
            }
        }

        DetailTab.REPOSTS -> {
            if (state.reposts.isEmpty()) {
                item(key = "empty_reposts") {
                    DetailEmptyState(
                        testTag = "detail_empty_reposts",
                        title = "暂无转发",
                        message = "还没有人转发这条微博。"
                    )
                }
            } else {
                items(state.reposts, key = { "r_${it.id}" }) { repost ->
                    DetailRepostRow(
                        item = repost,
                        onUserClick = callbacks.onUserClick,
                        showAbsoluteTime = showAbsoluteTime
                    )
                    DetailInsetHairlineDivider(startPadding = 54.dp)
                }
            }
        }

        DetailTab.LIKES -> {
            if (state.likes.isEmpty()) {
                item(key = "empty_likes") {
                    DetailEmptyState(
                        testTag = "detail_empty_likes",
                        title = "暂无点赞",
                        message = "还没有人点赞这条微博。"
                    )
                }
            } else {
                items(state.likes, key = { "l_${it.id}" }) { user ->
                    DetailLikeRow(user = user, onUserClick = callbacks.onUserClick)
                    DetailInsetHairlineDivider(startPadding = 54.dp)
                }
            }
        }
    }
}

/** §W5E-3 可选开启的转发/评论/赞 HorizontalPager：每个页签各自持有滚动列表，主帖与 Tab 栏随页展示。 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun DetailSwipeableTabPager(
    state: PostDetailUiState,
    callbacks: PostDetailCallbacks,
    pagerState: PagerState,
    commentsListState: LazyListState,
    commentImageDisplay: CommentImageDisplay,
    isWifi: Boolean,
    feedImagesVisible: Boolean,
    preferTimeSortedSubComments: Boolean,
    commentThreadDisplay: Boolean = true,
    likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    showAbsoluteTime: Boolean,
    showSourceTail: Boolean,
    highlightedCommentId: String? = null,
    highlightedSubCommentId: String? = null,
    targetCommentVisibility: DetailTargetCommentVisibility = DetailTargetCommentVisibility.NONE,
    onOpenSubCommentThread: ((RippoComment) -> Unit)? = null,
    onLoadLongText: (suspend (String) -> String)?,
    loadedLongText: String,
    onLoadedLongTextChange: (String) -> Unit,
    loadedRepostLongText: String,
    onLoadedRepostLongTextChange: (String) -> Unit,
    handleCopy: (String) -> Unit,
    externalTabListStates: Map<DetailTab, LazyListState>? = null,
    ipLocationPosition: String = "HEADER_SUBLINE",
    showPostNameIcons: Boolean = true,
    onOpenEditHistory: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val defaultRepostsListState = rememberLazyListState()
    val repostsListState =
        externalTabListStates?.get(DetailTab.REPOSTS) ?: defaultRepostsListState
    val defaultLikesListState = rememberLazyListState()
    val likesListState =
        externalTabListStates?.get(DetailTab.LIKES) ?: defaultLikesListState
    val latestSelectedTab by rememberUpdatedState(state.selectedTab)
    val latestOnSelectTab by rememberUpdatedState(callbacks.onSelectTab)

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            val tab = DetailTab.entries[page]
            if (tab != latestSelectedTab) {
                latestOnSelectTab(tab)
            }
        }
    }
    LaunchedEffect(state.selectedTab, pagerState) {
        val target = state.selectedTab.ordinal.coerceIn(0, DetailTab.entries.lastIndex)
        if (pagerState.currentPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = callbacks.onRefresh,
        modifier = modifier.testTag("detail_pull_to_refresh"),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("detail_tab_pager"),
        ) { page ->
            val tab = DetailTab.entries[page]
            val pageListState = when (tab) {
                DetailTab.COMMENTS -> commentsListState
                DetailTab.REPOSTS -> repostsListState
                DetailTab.LIKES -> likesListState
            }
            LazyColumn(
                state = pageListState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("detail_tab_list_${tab.name}"),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                item(key = "main_post") {
                    DetailPostHeaderAndBody(
                        post = state.post,
                        onPostMediaClick = callbacks.onPostMediaClick,
                        onCopyText = handleCopy,
                        onUserClick = callbacks.onUserClick,
                        onMentionClick = callbacks.onMentionClick,
                        onTopicClick = callbacks.onTopicClick,
                        onLinkClick = callbacks.onLinkClick,
                        showAbsoluteTime = showAbsoluteTime,
                        showSourceTail = showSourceTail,
                        onRetweetedPostClick = callbacks.onRetweetedPostClick,
                        onLoadLongText = onLoadLongText,
                        loadedLongText = loadedLongText,
                        onLoadedLongTextChange = onLoadedLongTextChange,
                        loadedRepostLongText = loadedRepostLongText,
                        onLoadedRepostLongTextChange = onLoadedRepostLongTextChange,
                        imageAdaptNightMode = imageAdaptNightMode,
                        imageLoadQuality = imageLoadQuality,
                        ipLocationPosition = ipLocationPosition,
                        showPostNameIcons = showPostNameIcons,
                        onOpenEditHistory = onOpenEditHistory,
                    )
                }

                stickyHeader(key = "sticky_tabs") {
                    DetailStickyTabBar(
                        post = state.post,
                        selectedTab = tab,
                        commentSort = state.commentSort,
                        onSelectTab = callbacks.onSelectTab,
                        onChangeCommentSort = callbacks.onChangeCommentSort,
                        showSortStrip = state.loadFailure == null,
                        loadedCommentsCount = state.comments.size,
                    )
                }

                detailTabContentItems(
                    state = state,
                    tab = tab,
                    callbacks = callbacks,
                    handleCopy = handleCopy,
                    commentImageDisplay = commentImageDisplay,
                    isWifi = isWifi,
                    feedImagesVisible = feedImagesVisible,
                    preferTimeSortedSubComments = preferTimeSortedSubComments,
                    commentThreadDisplay = commentThreadDisplay,
                    likeByLongPress = likeByLongPress,
                    imageAdaptNightMode = imageAdaptNightMode,
                    imageLoadQuality = imageLoadQuality,
                    showAbsoluteTime = showAbsoluteTime,
                    highlightedCommentId = highlightedCommentId,
                    highlightedSubCommentId = highlightedSubCommentId,
                    targetCommentVisibility = targetCommentVisibility,
                    onOpenSubCommentThread = onOpenSubCommentThread,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailPostHeaderAndBody(
    post: RippoPost,
    onPostMediaClick: (List<RippoMedia>, Int) -> Unit,
    onCopyText: (String) -> Unit,
    onUserClick: (RippoUser) -> Unit,
    onMentionClick: (String) -> Unit,
    onTopicClick: ((String) -> Unit)?,
    onLinkClick: (String) -> Unit,
    showAbsoluteTime: Boolean = false,
    showSourceTail: Boolean = true,
    onRetweetedPostClick: (RippoPost) -> Unit = {},
    onLoadLongText: (suspend (String) -> String)? = null,
    loadedLongText: String = "",
    onLoadedLongTextChange: (String) -> Unit = {},
    loadedRepostLongText: String = "",
    onLoadedRepostLongTextChange: (String) -> Unit = {},
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
    ipLocationPosition: String = "HEADER_SUBLINE",
    showPostNameIcons: Boolean = true,
    onOpenEditHistory: (() -> Unit)? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val needsLongText = postNeedsLongTextAutoLoad(post)
    val longTextLoader = onLoadLongText.takeIf { needsLongText }
    val hasLoadedLongText = loadedLongText.isNotEmpty()
    val longTextScope = rememberCoroutineScope()
    val latestLongTextLoader by rememberUpdatedState(longTextLoader)
    val latestOnLoadedLongTextChange by rememberUpdatedState(onLoadedLongTextChange)
    var longTextLoading by remember(post.id) { mutableStateOf(false) }
    var longTextFailed by remember(post.id) { mutableStateOf(false) }
    var longTextAutoStarted by remember(post.id) { mutableStateOf(false) }

    suspend fun runLongTextLoad() {
        val loader = latestLongTextLoader ?: return
        if (hasLoadedLongText || longTextLoading) return
        longTextLoading = true
        longTextFailed = false
        try {
            val fullText = loader(post.id)
            if (fullText.isBlank()) {
                longTextFailed = true
            } else {
                latestOnLoadedLongTextChange(fullText)
                longTextFailed = false
            }
        } catch (cancelled: CancellationException) {
            if (!currentCoroutineContext().isActive) throw cancelled
            longTextFailed = true
        } catch (_: Exception) {
            longTextFailed = true
        } finally {
            longTextLoading = false
        }
    }

    LaunchedEffect(post.id, needsLongText, hasLoadedLongText) {
        if (!needsLongText || latestLongTextLoader == null || hasLoadedLongText || longTextAutoStarted) {
            return@LaunchedEffect
        }
        longTextAutoStarted = true
        runLongTextLoad()
    }
    // V6.4：进入详情页自动展开全文；无 loader 时直接本地全量展示，有 loader 时等全文返回或失败重试。
    val isShowingFullText = !needsLongText || longTextLoader == null || hasLoadedLongText
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        if (post.titleText.isNotBlank() && post.titleText.trim() != "置顶") {
            Text(
                text = post.titleText.trim(),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("detail_title_hint")
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onUserClick(post.author) }
        ) {
            // Share 风格：详情头栏头像保持纯净无角标，认证 V 与 VIP 徽标紧随昵称内联展示。
            RippoAvatar(
                screenName = post.author.screenName,
                avatarUrl = post.author.avatarUrl,
                size = 40.dp,
                verified = false,
            )
            Spacer(modifier = Modifier.width(10.dp))
            val authorTextStyle = MaterialTheme.typography.titleSmall
            val metaTextStyle = MaterialTheme.typography.labelSmall
            val isVerified = postCardIsVerified(post.author.verified, post.author.verifiedType)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = post.author.remark.ifBlank { post.author.screenName },
                        style = authorTextStyle.copy(
                            lineHeight = authorTextStyle.fontSize * 1.15f,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag("detail_author_name"),
                    )
                    if (showPostNameIcons && isVerified) {
                        Spacer(modifier = Modifier.width(4.dp))
                        RippoInlineVerifiedBadge(
                            verifiedType = post.author.verifiedType,
                            verifiedTypeExt = post.author.verifiedTypeExt,
                            tag = "detail_verified_badge",
                        )
                    }
                    val vipBadge = postCardVipBadge(
                        post.author.mbType,
                        post.author.mbRank,
                        post.author.svip,
                        post.author.vvip
                    )
                    if (showPostNameIcons && vipBadge != null) {
                        Spacer(modifier = Modifier.width(4.dp))
                        DetailVipBadge(label = vipBadge)
                    }
                    if (post.isTop) {
                        Spacer(modifier = Modifier.width(4.dp))
                        DetailTinyChip(text = "置顶", tag = "detail_top_chip")
                    }
                }
                val meta = rippoDetailMetaLine(post, showSourceTail = showSourceTail)
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = metaTextStyle.copy(
                            lineHeight = metaTextStyle.fontSize * 1.2f,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val regionLabel = postCardRegionLabel(post.regionName)
                if (regionLabel.isNotEmpty() && ipLocationPosition != "HIDDEN") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .semantics(mergeDescendants = true) {}
                            .testTag("detail_header_location"),
                    ) {
                        Icon(
                            imageVector = RippoIcons.LocationPin,
                            contentDescription = "IP 属地",
                            tint = tokens.textTertiary,
                            modifier = Modifier.size(POST_CARD_LOCATION_ICON_SIZE),
                        )
                        Text(
                            text = regionLabel,
                            style = metaTextStyle.copy(
                                lineHeight = metaTextStyle.fontSize * 1.2f,
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                            color = tokens.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("detail_header_location_text"),
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 正文：RippoRichText（LinkAnnotation 只消费 @/#/链接 点击），
        // 外层 combinedClickable 承接连按复制；长按透传由 BasicText 不消费非链接区实现。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("detail_post_text")
                .combinedClickable(
                    onClick = {},
                    onLongClick = {
                        val bodyText = if (hasLoadedLongText) {
                            loadedLongText
                        } else {
                            post.rawHtml.ifBlank { post.text }
                        }
                        onCopyText(WeiboRichTextParser.extractPlainText(bodyText))
                    }
                )
        ) {
            RippoRichText(
                html = if (hasLoadedLongText) loadedLongText else post.rawHtml.ifBlank { post.text },
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textPrimary,
                maxLines = if (needsLongText && !isShowingFullText) 6 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                onMentionClick = onMentionClick,
                onTopicClick = onTopicClick,
                onLinkClick = onLinkClick
            )
        }
        if (post.isEdited || post.editCount > 0) {
            val openHistory = onOpenEditHistory?.takeIf { post.isEdited }
            val editLabel = buildString {
                if (post.editCount > 0) {
                    append("已编辑 ${post.editCount} 次")
                } else {
                    append("已编辑")
                }
                if (post.editAt.isNotBlank()) append(" · 最后编辑 ${post.editAt}")
                if (openHistory != null) append(" · 查看记录")
            }
            if (openHistory != null) {
                Text(
                    text = editLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.accent,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(tokens.accentSoft)
                        .clickable(role = Role.Button, onClick = openHistory)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("detail_edit_info")
                )
            } else {
                Text(
                    text = editLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("detail_edit_info")
                )
            }
        }
        if (needsLongText && longTextLoader != null && !hasLoadedLongText) {
            if (longTextFailed) {
                TextButton(
                    onClick = { longTextScope.launch { runLongTextLoad() } },
                    modifier = Modifier.testTag("detail_expand_full_text")
                ) {
                    Text("重试加载全文")
                }
            } else {
                Text(
                    text = "正在展开全文…",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .testTag("detail_expand_full_text")
                )
            }
        }

        if (post.superTopicTag.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "超话 · ${post.superTopicTag}",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .then(
                        onTopicClick?.let { onTopic ->
                            Modifier.clickable { onTopic(post.superTopicTag) }
                        } ?: Modifier
                    )
                    .testTag("detail_super_topic")
            )
        }

        if (post.poiName.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .testTag("detail_poi")
                    .semantics(mergeDescendants = true) {}
            ) {
                Icon(
                    imageVector = RippoIcons.LocationPin,
                    contentDescription = "位置",
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = post.poiName,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (post.media.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            RippoMediaGrid(
                media = post.media,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("detail_post_media_grid"),
                onMediaClick = { _, index -> onPostMediaClick(post.media, index) },
                imageAdaptNightMode = imageAdaptNightMode,
                imageLoadQuality = imageLoadQuality,
            )
        }

        post.pageCard?.let { card ->
            Spacer(modifier = Modifier.height(8.dp))
            DetailPageCard(card = card)
        }

        post.retweetedPost?.let { origin ->
            Spacer(modifier = Modifier.height(8.dp))
            DetailRepostCard(
                origin = origin,
                onPostMediaClick = onPostMediaClick,
                onCopyText = onCopyText,
                onUserClick = onUserClick,
                onMentionClick = onMentionClick,
                onTopicClick = onTopicClick ?: {},
                onLinkClick = onLinkClick,
                showAbsoluteTime = showAbsoluteTime,
                onRetweetedPostClick = onRetweetedPostClick,
                onLoadLongText = onLoadLongText,
                loadedLongText = loadedRepostLongText,
                onLoadedLongTextChange = onLoadedRepostLongTextChange,
                imageAdaptNightMode = imageAdaptNightMode,
                imageLoadQuality = imageLoadQuality
            )
        }
    }
}

@Composable
private fun DetailPageCard(card: RippoPageCard) {
    val tokens = LocalRippoThemeTokens.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = tokens.repostBlockBg,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("detail_page_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(8.dp)
        ) {
            if (card.pagePicUrl.isNotBlank()) {
                AsyncImage(
                    model = card.pagePicUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                if (card.title.isNotBlank()) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = tokens.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (card.objectType.isNotBlank()) {
                    Text(
                        text = card.objectType,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailRepostCard(
    origin: RippoPost,
    onPostMediaClick: (List<RippoMedia>, Int) -> Unit,
    onCopyText: (String) -> Unit,
    onUserClick: (RippoUser) -> Unit,
    onMentionClick: (String) -> Unit,
    onTopicClick: (String) -> Unit,
    onLinkClick: (String) -> Unit,
    showAbsoluteTime: Boolean = false,
    onRetweetedPostClick: (RippoPost) -> Unit = {},
    onLoadLongText: (suspend (String) -> String)? = null,
    loadedLongText: String = "",
    onLoadedLongTextChange: (String) -> Unit = {},
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
) {
    val tokens = LocalRippoThemeTokens.current
    val navigable = origin.isNavigable
    val needsLongText = postNeedsLongTextAutoLoad(origin)
    val longTextLoader = onLoadLongText.takeIf { needsLongText }
    val hasLoadedLongText = loadedLongText.isNotEmpty()
    val longTextScope = rememberCoroutineScope()
    val latestLongTextLoader by rememberUpdatedState(longTextLoader)
    val latestOnLoadedLongTextChange by rememberUpdatedState(onLoadedLongTextChange)
    var longTextLoading by remember(origin.id) { mutableStateOf(false) }
    var longTextFailed by remember(origin.id) { mutableStateOf(false) }
    var longTextAutoStarted by remember(origin.id) { mutableStateOf(false) }

    suspend fun runRepostLongTextLoad() {
        val loader = latestLongTextLoader ?: return
        if (hasLoadedLongText || longTextLoading) return
        longTextLoading = true
        longTextFailed = false
        try {
            val fullText = loader(origin.id)
            if (fullText.isBlank()) {
                longTextFailed = true
            } else {
                latestOnLoadedLongTextChange(fullText)
                longTextFailed = false
            }
        } catch (cancelled: CancellationException) {
            if (!currentCoroutineContext().isActive) throw cancelled
            longTextFailed = true
        } catch (_: Exception) {
            longTextFailed = true
        } finally {
            longTextLoading = false
        }
    }

    LaunchedEffect(origin.id, needsLongText, hasLoadedLongText) {
        if (!needsLongText || latestLongTextLoader == null || hasLoadedLongText || longTextAutoStarted) {
            return@LaunchedEffect
        }
        longTextAutoStarted = true
        runRepostLongTextLoad()
    }
    val isShowingFullText = !needsLongText || longTextLoader == null || hasLoadedLongText
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = tokens.repostBlockBg,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (navigable) Modifier.clickable { onRetweetedPostClick(origin) } else Modifier)
            .testTag("detail_repost_card")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { onUserClick(origin.author) }
            ) {
                RippoAvatar(
                    screenName = origin.author.screenName,
                    avatarUrl = origin.author.avatarUrl,
                    size = 20.dp,
                    verified = origin.author.verified
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "@${origin.author.screenName}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = WeiboTimeFormatter.format(
                        origin.createdAt,
                        showAbsoluteTime = showAbsoluteTime
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textTertiary,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("detail_repost_text")
                    .combinedClickable(
                        onClick = { if (navigable) onRetweetedPostClick(origin) },
                        onLongClick = { onCopyText(origin.text) }
                    )
            ) {
                RippoRichText(
                    html = if (hasLoadedLongText) loadedLongText else origin.rawHtml.ifBlank { origin.text },
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textPrimary,
                    maxLines = if (needsLongText && !isShowingFullText) 6 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                    onMentionClick = onMentionClick,
                    onTopicClick = onTopicClick,
                    onLinkClick = onLinkClick
                )
            }
            if (needsLongText && longTextLoader != null && !hasLoadedLongText) {
                if (longTextFailed) {
                    TextButton(
                        onClick = { longTextScope.launch { runRepostLongTextLoad() } },
                        modifier = Modifier.testTag("detail_repost_expand_full_text")
                    ) {
                        Text("重试加载全文")
                    }
                } else {
                    Text(
                        text = "正在展开全文…",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textTertiary,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .testTag("detail_repost_expand_full_text")
                    )
                }
            }

            if (origin.media.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                RippoMediaGrid(
                    media = origin.media,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_repost_media_grid"),
                    onMediaClick = { _, index -> onPostMediaClick(origin.media, index) },
                    imageAdaptNightMode = imageAdaptNightMode,
                    imageLoadQuality = imageLoadQuality,
                )
            }

            origin.pageCard?.let { card ->
                Spacer(modifier = Modifier.height(6.dp))
                DetailPageCard(card = card)
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = rippoDetailRepostStatsLine(origin),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val SHARE_TAB_DISPLAY_ORDER = listOf(
    DetailTab.REPOSTS,
    DetailTab.COMMENTS,
    DetailTab.LIKES,
)

@Composable
private fun DetailInsetHairlineDivider(
    startPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(tokens.cardSurface),
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = tokens.hairline,
            modifier = Modifier.padding(start = startPadding),
        )
    }
}

private val DetailSortLinesIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DetailSortLines",
        defaultWidth = 16.dp,
        defaultHeight = 16.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            // Downward sort arrow on the left
            moveTo(6.5f, 5f)
            verticalLineTo(19f)
            moveTo(3.5f, 15.5f)
            lineTo(6.5f, 19f)
            lineTo(9.5f, 15.5f)
            // Three stacked horizontal lines (descending width)
            moveTo(12.5f, 7f)
            horizontalLineTo(20.5f)
            moveTo(12.5f, 12f)
            horizontalLineTo(18.5f)
            moveTo(12.5f, 17f)
            horizontalLineTo(16f)
        }
    }.build()
}

@Composable
private fun DetailStickyTabs(
    post: RippoPost,
    selectedTab: DetailTab,
    onSelectTab: (DetailTab) -> Unit,
    loadedCommentsCount: Int = 0,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        SHARE_TAB_DISPLAY_ORDER.forEach { tab ->
            val label = when (tab) {
                DetailTab.REPOSTS -> "转发 (${post.repostsCount})"
                DetailTab.COMMENTS -> detailCommentTabLabel(post.commentsCount, loadedCommentsCount)
                DetailTab.LIKES -> "赞 (${post.likesCount})"
            }
            val selected = selectedTab == tab
            Box(
                modifier = Modifier
                    .height(40.dp)
                    .testTag("detail_tab_${tab.name}")
                    .clickable { onSelectTab(tab) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 14.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) tokens.textPrimary else tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .width(44.dp)
                            .height(2.5.dp)
                            .background(tokens.accent),
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailCommentSortStrip(
    commentSort: CommentSort,
    onChangeCommentSort: (CommentSort) -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(tokens.repostBlockBg)
            .testTag("detail_comment_sort_strip")
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .testTag("detail_comment_sort_toggle")
                .clickable {
                    onChangeCommentSort(
                        if (commentSort == CommentSort.HOT) CommentSort.TIME else CommentSort.HOT
                    )
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Text(
                text = if (commentSort == CommentSort.HOT) "按热度" else "按时间",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
                fontWeight = FontWeight.Medium,
                color = tokens.accent,
                maxLines = 1,
            )
            Icon(
                imageVector = DetailSortLinesIcon,
                contentDescription = null,
                tint = tokens.accent,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun DetailTargetCommentNotice(message: String) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.surfaceHigh)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("detail_target_comment_notice"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = RippoIcons.Info,
            contentDescription = null,
            tint = tokens.textSecondary,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = message,
            style = MaterialTheme.typography.labelMedium,
            color = tokens.textSecondary,
        )
    }
}

@Composable
private fun DetailEmptyState(
    testTag: String,
    title: String,
    message: String
) {
    RippoEmptyErrorState(
        kind = RippoEmptyErrorStateKind.EMPTY,
        title = title,
        message = message,
        modifier = Modifier
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag(testTag)
    )
}

@Composable
private fun DetailLoadErrorState(
    failureKind: OnlineFailureKind,
    onRetryClick: () -> Unit,
    onLoginClick: () -> Unit
) {
    RippoOnlineErrorState(
        failureKind = failureKind,
        modifier = Modifier
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .testTag("detail_error_state"),
        onRetryClick = onRetryClick,
        onLoginClick = onLoginClick
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CommentFloorItem(
    comment: RippoComment,
    onCommentMediaClick: (RippoMedia) -> Unit,
    onCopyText: (String) -> Unit,
    onUserClick: (RippoUser) -> Unit,
    onMentionClick: (String) -> Unit = {},
    onTopicClick: (String) -> Unit = {},
    onLinkClick: (String) -> Unit = {},
    showAbsoluteTime: Boolean = false,
    showCommentImage: Boolean = true,
    preferTimeSortedSubComments: Boolean = false,
    commentThreadDisplay: Boolean = true,
    highlighted: Boolean = false,
    highlightedSubCommentId: String? = null,
    onOpenSubCommentThread: (() -> Unit)? = null,
    onToggleCommentLike: (RippoComment) -> Unit = {},
    likeByLongPress: Boolean = false,
    imageAdaptNightMode: Boolean = false,
    imageLoadQuality: String = "AUTO",
) {
    val tokens = LocalRippoThemeTokens.current
    val emoticonRegistryVersion by WeiboEmoticonRegistry.version.collectAsStateWithLifecycle()
    val highlightColor by animateColorAsState(
        targetValue = if (highlighted) detailRootCommentHighlightColor(tokens) else tokens.cardSurface,
        animationSpec = tween(durationMillis = DETAIL_TARGET_COMMENT_FADE_MS),
        label = "detailCommentHighlight",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(highlightColor)
            .testTag("detail_comment_${comment.id}")
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (highlighted) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .testTag("detail_comment_highlight_${comment.id}")
            )
        }
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth(),
        ) {
            RippoAvatar(
                screenName = comment.author.screenName,
                avatarUrl = comment.author.avatarUrl,
                size = 36.dp,
                verified = comment.author.verified,
                modifier = Modifier.clickable { onUserClick(comment.author) },
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = comment.author.screenName,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.sp,
                                    lineHeight = 18.sp,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                ),
                                fontWeight = FontWeight.Medium,
                                color = tokens.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .testTag("detail_comment_author_${comment.id}"),
                            )
                            if (comment.fanBadgeText.isNotBlank()) {
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = comment.fanBadgeText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        lineHeight = 12.sp,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    ),
                                    color = tokens.accent,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(tokens.accentSoft)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                        .testTag("detail_comment_fan_badge_${comment.id}"),
                                )
                            }
                        }
                        val timeText = WeiboTimeFormatter.format(
                            comment.createdAt,
                            showAbsoluteTime = showAbsoluteTime,
                        )
                        val metaText = if (comment.regionName.isNotBlank()) {
                            "$timeText 来自 ${comment.regionName}"
                        } else {
                            timeText
                        }
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                            color = tokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("detail_comment_meta_${comment.id}"),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    CommentLikeButton(
                        comment = comment,
                        onToggle = onToggleCommentLike,
                        likeByLongPress = likeByLongPress,
                        testTag = "detail_comment_like_${comment.id}",
                    )
                }

                Spacer(modifier = Modifier.height(7.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {},
                            onLongClick = { onCopyText(comment.text) },
                        ),
                ) {
                    RippoRichText(
                        html = comment.text,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_comment_text_${comment.id}"),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.sp,
                            lineHeight = 22.sp,
                        ),
                        color = tokens.textPrimary,
                        onMentionClick = onMentionClick,
                        onTopicClick = onTopicClick,
                        onLinkClick = onLinkClick,
                    )
                }

                if (showCommentImage) {
                    comment.image?.let { img ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .width(116.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .testTag("detail_comment_media_${comment.id}")
                                .clickable { onCommentMediaClick(img) },
                        ) {
                            RippoMediaGrid(
                                media = listOf(img),
                                modifier = Modifier.fillMaxWidth(),
                                imageAdaptNightMode = imageAdaptNightMode,
                                imageLoadQuality = imageLoadQuality,
                            )
                        }
                    }
                }

                val subComments = if (preferTimeSortedSubComments) {
                    sortSubCommentsByTime(comment.subComments)
                } else {
                    comment.subComments
                }
                if (commentThreadDisplay && subComments.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = tokens.repostBlockBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_subcomments_${comment.id}"),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        ) {
                            subComments.forEach { sub ->
                                val subHighlighted = highlightedSubCommentId == sub.id
                                val subHighlightColor by animateColorAsState(
                                    targetValue = if (subHighlighted) {
                                        detailSubCommentHighlightColor(tokens)
                                    } else {
                                        Color.Transparent
                                    },
                                    animationSpec = tween(durationMillis = DETAIL_TARGET_COMMENT_FADE_MS),
                                    label = "detailSubCommentHighlight",
                                )
                                val subParsedTokens = remember(sub.text) {
                                    WeiboRichTextParser.parse(sub.text)
                                }
                                val subPhrases = remember(subParsedTokens, emoticonRegistryVersion) {
                                    subParsedTokens
                                        .filterIsInstance<RichTextToken.Emoji>()
                                        .map { it.phrase }
                                        .filter { WeiboEmoticonRegistry.resolveUrl(it) != null }
                                        .distinct()
                                }
                                val subInlineContent = remember(subPhrases) {
                                    buildWeiboInlineEmoticonContent(subPhrases, fontSize = 13.5.sp)
                                }
                                val subAnnotated = remember(
                                    sub.author.screenName,
                                    subParsedTokens,
                                    emoticonRegistryVersion,
                                    tokens.accent,
                                    tokens.textPrimary,
                                ) {
                                    buildAnnotatedString {
                                        withStyle(
                                            SpanStyle(
                                                color = tokens.accent,
                                                fontWeight = FontWeight.Medium,
                                            )
                                        ) {
                                            append(sub.author.screenName)
                                        }
                                        withStyle(SpanStyle(color = tokens.textPrimary)) {
                                            append(": ")
                                            append(
                                                RichTextAnnotatedBuilder.build(
                                                    tokens = subParsedTokens,
                                                    accentColor = tokens.accent,
                                                    mentionStyle = SpanStyle(color = tokens.textPrimary),
                                                    topicStyle = SpanStyle(color = tokens.textPrimary),
                                                    linkStyle = SpanStyle(color = tokens.textPrimary),
                                                )
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = subAnnotated,
                                    inlineContent = subInlineContent,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 13.5.sp,
                                        lineHeight = 19.sp,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(subHighlightColor)
                                        .then(
                                            if (subHighlighted) {
                                                Modifier.testTag("detail_subcomment_highlight_${sub.id}")
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .combinedClickable(
                                            onClick = {},
                                            onLongClick = { onCopyText(sub.text) },
                                        ),
                                )
                            }
                            if (onOpenSubCommentThread != null) {
                                Text(
                                    text = "共 ${subComments.size} 条回复",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    ),
                                    color = tokens.accent,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .testTag("detail_subcomments_entry_${comment.id}")
                                        .clickable { onOpenSubCommentThread() }
                                        .padding(vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * P1-4：楼中楼子页（应用内全屏 Dialog，自包含在详情页内，不新增导航路由）。
 * 顶栏 = 返回/关闭 + 标题「楼中楼」+ 快捷动作「查看原微博」；正文列出全部子回复。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailSubCommentThreadDialog(
    comment: RippoComment,
    subComments: List<RippoComment>,
    onDismiss: () -> Unit,
    onViewOriginal: () -> Unit,
    onCopyText: (String) -> Unit,
    showAbsoluteTime: Boolean = false,
    onToggleCommentLike: (RippoComment) -> Unit = {},
    likeByLongPress: Boolean = false,
) {
    val tokens = LocalRippoThemeTokens.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("detail_subcomments_thread"),
            color = tokens.canvas,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                RippoTopBar(
                    title = "楼中楼",
                    applyStatusBarInsets = true,
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("detail_subcomments_back"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = onViewOriginal,
                            modifier = Modifier.testTag("detail_subcomments_view_original"),
                        ) {
                            Text(
                                text = "查看原微博",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    },
                    containerColor = tokens.cardSurface,
                    contentColor = tokens.textPrimary,
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(tokens.cardSurface)
                        .testTag("detail_subcomments_thread_list"),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    items(subComments, key = { "sub_${comment.id}_${it.id}" }) { sub ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(tokens.cardSurface)
                                .testTag("detail_subcomment_row_${sub.id}")
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = { onCopyText(sub.text) },
                                )
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            RippoAvatar(
                                screenName = sub.author.screenName,
                                avatarUrl = sub.author.avatarUrl,
                                size = 36.dp,
                                verified = sub.author.verified,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = sub.author.screenName,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 14.sp,
                                                lineHeight = 18.sp,
                                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                            ),
                                            fontWeight = FontWeight.Medium,
                                            color = tokens.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val timeText = WeiboTimeFormatter.format(
                                            sub.createdAt,
                                            showAbsoluteTime = showAbsoluteTime,
                                        )
                                        val metaText = if (sub.regionName.isNotBlank()) {
                                            "$timeText 来自 ${sub.regionName}"
                                        } else {
                                            timeText
                                        }
                                        Text(
                                            text = metaText,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 12.sp,
                                                lineHeight = 16.sp,
                                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                            ),
                                            color = tokens.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    CommentLikeButton(
                                        comment = sub,
                                        onToggle = onToggleCommentLike,
                                        likeByLongPress = likeByLongPress,
                                        testTag = "detail_subcomment_like_${sub.id}",
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                RippoRichText(
                                    html = sub.text,
                                    modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 15.sp,
                                        lineHeight = 22.sp,
                                    ),
                                    color = tokens.textPrimary,
                                )
                            }
                        }
                        DetailInsetHairlineDivider(startPadding = 62.dp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CommentLikeButton(
    comment: RippoComment,
    onToggle: (RippoComment) -> Unit,
    likeByLongPress: Boolean,
    testTag: String,
) {
    val tokens = LocalRippoThemeTokens.current
    val context = LocalContext.current
    val contentDesc = if (comment.isLiked) "取消点赞" else "点赞"
    val tint = if (comment.isLiked) tokens.likeActiveIcon else tokens.textTertiary
    val textColor = if (comment.isLiked) tokens.likeActiveText else tokens.textTertiary
    val clickModifier = if (likeByLongPress) {
        Modifier.combinedClickable(
            role = Role.Button,
            onClick = {
                Toast.makeText(context, "已开启长按点赞防误触", Toast.LENGTH_SHORT).show()
            },
            onLongClick = { onToggle(comment) },
        )
    } else {
        Modifier.clickable(
            role = Role.Button,
            onClick = { onToggle(comment) },
        )
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .then(clickModifier)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .semantics { contentDescription = contentDesc }
            .testTag(testTag),
    ) {
        if (comment.likesCount > 0) {
            Text(
                text = "${comment.likesCount}",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 12.sp,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
                color = textColor,
            )
        }
        Icon(
            imageVector = if (comment.isLiked) RippoIcons.LikeFilled else RippoIcons.LikeOutline,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun DetailRepostRow(
    item: DetailRepostItem,
    onUserClick: (RippoUser) -> Unit,
    showAbsoluteTime: Boolean = false
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .clickable { onUserClick(item.user) }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        RippoAvatar(
            screenName = item.user.screenName,
            avatarUrl = item.user.avatarUrl,
            size = 32.dp,
            verified = item.user.verified
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.user.screenName,
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = WeiboTimeFormatter.format(item.createdAt, showAbsoluteTime = showAbsoluteTime),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textSecondary
                )
            }
            Text(
                text = item.text,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textPrimary
            )
        }
    }
}

@Composable
private fun DetailLikeRow(
    user: RippoUser,
    onUserClick: (RippoUser) -> Unit
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .clickable { onUserClick(user) }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        RippoAvatar(
            screenName = user.screenName,
            avatarUrl = user.avatarUrl,
            size = 32.dp,
            verified = user.verified
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = user.screenName,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textPrimary
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickCommentBar(
    text: String,
    alsoRepost: Boolean,
    isSubmitting: Boolean,
    isLiked: Boolean,
    likeByLongPress: Boolean,
    onTextChange: (String) -> Unit,
    onToggleAlsoRepost: () -> Unit,
    onToggleLike: () -> Unit,
    onQuickRepostIntent: () -> Unit,
    onSubmit: () -> Unit,
    inputFocusRequester: FocusRequester,
) {
    val tokens = LocalRippoThemeTokens.current
    val context = LocalContext.current
    var isFocused by remember { mutableStateOf(false) }
    val showComposeActions = isFocused || text.isNotEmpty() || alsoRepost || isSubmitting
    Surface(
        color = tokens.chrome,
        modifier = Modifier.testTag("detail_quick_comment_surface"),
    ) {
        Column {
            HorizontalDivider(thickness = 0.5.dp, color = tokens.hairline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .height(52.dp)
                    .testTag("detail_quick_comment_bar")
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (text.isEmpty() && !isFocused) {
                        Icon(
                            imageVector = RippoIcons.Compose,
                            contentDescription = null,
                            tint = tokens.textTertiary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        singleLine = true,
                        cursorBrush = SolidColor(tokens.accent),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.sp,
                            color = tokens.textPrimary,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(inputFocusRequester)
                            .onFocusChanged { isFocused = it.isFocused }
                            .testTag("detail_quick_comment_input"),
                        decorationBox = { innerTextField ->
                            Box(
                                contentAlignment = Alignment.CenterStart,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                if (text.isEmpty()) {
                                    Text(
                                        text = "说点什么吧……",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                                        color = tokens.textTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                }
                if (showComposeActions) {
                    Spacer(modifier = Modifier.width(6.dp))
                    // 可点性：轻量切换胶囊 + 小圆选框，选中态用 accentSoft 底 / accent 字。
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .testTag("detail_also_repost_toggle")
                            .height(30.dp)
                            .clip(CircleShape)
                            .background(if (alsoRepost) tokens.accentSoft else Color.Transparent)
                            .border(
                                width = 0.5.dp,
                                color = if (alsoRepost) Color.Transparent else tokens.hairline,
                                shape = CircleShape,
                            )
                            .toggleable(
                                value = alsoRepost,
                                role = Role.Checkbox,
                                onValueChange = { onToggleAlsoRepost() },
                            )
                            .padding(horizontal = 10.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(if (alsoRepost) tokens.accent else Color.Transparent)
                                .border(
                                    width = 1.dp,
                                    color = if (alsoRepost) tokens.accent else tokens.outline,
                                    shape = CircleShape,
                                )
                                .testTag("detail_also_repost_checkbox"),
                        ) {
                            if (alsoRepost) {
                                Icon(
                                    imageVector = RippoIcons.Check,
                                    contentDescription = null,
                                    tint = LocalRippoAccentTokens.current.onAccent,
                                    modifier = Modifier.size(10.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "同时转发",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (alsoRepost) tokens.accent else tokens.textSecondary,
                            maxLines = 1,
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .testTag("detail_quick_comment_send")
                            .size(40.dp)
                            .clickable(
                                enabled = !isSubmitting && text.isNotBlank(),
                                onClick = onSubmit,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "发送评论",
                            tint = if (isSubmitting || text.isBlank()) tokens.textTertiary else tokens.accent,
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(4.dp))
                    val likeContentDesc = if (isLiked) "取消点赞" else "点赞"
                    val likeModifier = if (likeByLongPress) {
                        Modifier.combinedClickable(
                            role = Role.Button,
                            onClick = {
                                Toast.makeText(context, "已开启长按点赞防误触", Toast.LENGTH_SHORT).show()
                            },
                            onLongClick = onToggleLike,
                        )
                    } else {
                        Modifier.clickable(
                            role = Role.Button,
                            onClick = onToggleLike,
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .then(likeModifier)
                            .semantics { contentDescription = likeContentDesc }
                            .testTag("detail_quick_like_button"),
                    ) {
                        Icon(
                            imageVector = if (isLiked) RippoIcons.LikeFilled else RippoIcons.LikeOutline,
                            contentDescription = null,
                            tint = if (isLiked) tokens.likeActiveIcon else tokens.textSecondary,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .clickable(
                                role = Role.Button,
                                onClick = onQuickRepostIntent,
                            )
                            .semantics { contentDescription = "转发" }
                            .testTag("detail_quick_repost_button"),
                    ) {
                        Icon(
                            imageVector = RippoIcons.Repost,
                            contentDescription = null,
                            tint = tokens.textSecondary,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailVipBadge(label: String) {
    val tokens = LocalRippoThemeTokens.current
    val colors = postCardVipBadgeColors(label, tokens.isDark)
    Box(
        modifier = Modifier
            .heightIn(max = POST_CARD_VIP_BADGE_MAX_HEIGHT)
            .clip(RoundedCornerShape(POST_CARD_VIP_BADGE_CORNER_RADIUS))
            .background(colors.background)
            .padding(
                horizontal = POST_CARD_VIP_BADGE_HORIZONTAL_PADDING,
                vertical = POST_CARD_VIP_BADGE_VERTICAL_PADDING,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = POST_CARD_VIP_BADGE_FONT_SIZE,
                lineHeight = 10.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            ),
            fontWeight = FontWeight.Bold,
            color = colors.foreground,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.testTag("detail_vip_badge"),
        )
    }
}

@Composable
private fun DetailTinyChip(text: String, tag: String) {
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
            .testTag(tag)
    )
}
