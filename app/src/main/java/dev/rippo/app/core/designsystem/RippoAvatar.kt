package dev.rippo.app.core.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoDensity
import dev.rippo.app.core.theme.LocalRippoThemeTokens

/**
 * 头像兜底文字：昵称首字（去空白后首字符）；昵称为空时返回「微」。
 * 纯函数，便于单测（列名/昵称挤压回归都在此处收口）。
 */
fun rippoAvatarFallbackLetter(screenName: String): String {
    val trimmed = screenName.trim()
    return if (trimmed.isEmpty()) "微" else trimmed.first().toString()
}

/** 头像样式（W5E-2 `调整头像样式`）：圆形（默认，现状） / 圆角方形 / 隐藏头像。 */
enum class RippoAvatarStyle { CIRCLE, ROUNDED, HIDDEN }

/** 认证角标相对头像边长的比例（原 0.42f 偏大，缩小到 0.32f 避免糊在头像上）。 */
internal const val RIPPO_AVATAR_VERIFIED_BADGE_SCALE = 0.32f

/** 认证角标最小边长（小头像也保持勾可辨）。 */
internal val RIPPO_AVATAR_VERIFIED_BADGE_MIN_SIZE: Dp = 12.dp

/** 认证角标最大边长（大头像上限 14dp）。 */
internal val RIPPO_AVATAR_VERIFIED_BADGE_MAX_SIZE: Dp = 14.dp

/** 认证角标描边环宽度（与所在面同色，让角标与头像图之间留出干净隔边）。 */
internal val RIPPO_AVATAR_VERIFIED_BADGE_RING_WIDTH: Dp = 1.5.dp

/** 头像认证角标边长：按头像边长 0.32 倍缩放，并限制在 12–14dp。 */
internal fun rippoAvatarVerifiedBadgeSize(avatarSize: Dp): Dp =
    (avatarSize * RIPPO_AVATAR_VERIFIED_BADGE_SCALE)
        .coerceIn(RIPPO_AVATAR_VERIFIED_BADGE_MIN_SIZE, RIPPO_AVATAR_VERIFIED_BADGE_MAX_SIZE)

/** 认证角标底色：机构蓝 V / 金 V / 个人橙 V / 缺省回退主题强调色。 */
internal fun rippoAvatarVerifiedBadgeColor(
    verifiedType: Int,
    verifiedTypeExt: Int,
    accent: Color,
): Color = when {
    verifiedType in 1..8 -> Color(0xFF3B82F6)
    verifiedType == 0 && verifiedTypeExt == 1 -> Color(0xFFC9962E)
    verifiedType == 0 -> Color(0xFFE58A1F)
    else -> accent
}

/**
 * 构造头像专用的稳定图片请求（调用方按 avatarUrl + 目标像素尺寸 remember，重组合不重建）：
 * - `memoryCacheKey(avatarUrl)` 固定取头像地址：同一头像在不同入口/尺寸之间共享内存缓存命中；
 * - `crossfade(false)` 关闭淡入：命中缓存后整图直接上屏，不再做 opacity 过渡造成“闪一下”；
 * - `size(sizePx)` 按头像实际像素解码，减少信息流里的大图解码占用。
 */
internal fun buildRippoAvatarImageRequest(
    context: PlatformContext,
    avatarUrl: String,
    sizePx: Int,
): ImageRequest = ImageRequest.Builder(context)
    .data(avatarUrl)
    .size(sizePx.coerceAtLeast(1))
    .memoryCacheKey(avatarUrl)
    .crossfade(false)
    .build()

/** 头像是否已在 Coil 内存缓存命中（与请求里的 `memoryCacheKey(avatarUrl)` 对齐）。 */
internal fun rippoAvatarCachedInMemory(
    imageLoader: ImageLoader,
    avatarUrl: String,
): Boolean {
    if (avatarUrl.isBlank()) return false
    return imageLoader.memoryCache?.get(MemoryCache.Key(avatarUrl)) != null
}

/**
 * 是否已可显示头像图（决定是否隐藏底层兜底首字）：
 * - Coil 内存缓存命中 → 首帧即按“已加载”处理，避免重进页面/刷新时先闪一帧首字占位；
 * - 否则等 [AsyncImagePainter.State.Success] 再隐藏兜底字。
 */
internal fun rippoAvatarImageReady(
    avatarUrl: String,
    painterState: AsyncImagePainter.State,
    cachedInMemory: Boolean,
): Boolean {
    if (avatarUrl.isBlank()) return false
    return cachedInMemory || painterState is AsyncImagePainter.State.Success
}

@Composable
private fun BoxScope.RippoAvatarFallbackLetter(screenName: String) {
    val tokens = LocalRippoThemeTokens.current
    val baseStyle = MaterialTheme.typography.titleSmall
    Text(
        text = rippoAvatarFallbackLetter(screenName),
        style = baseStyle.copy(
            lineHeight = baseStyle.fontSize,
            textAlign = TextAlign.Center,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
        ),
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        color = tokens.textSecondary,
        modifier = Modifier
            .align(Alignment.Center)
            .testTag("rippo_avatar_fallback_text"),
    )
}

/**
 * 圆形头像：有图用 Coil 真图，加载中/失败/无图显示中性兜底（绝不出现 M3 紫色默认头像）。
 * [verified] 为 true 时右下角显示认证角标：[verifiedType] == 0 为个人认证（橙 V，verifiedTypeExt==1
 * 金 V 强调），1..8 为机构蓝 V，缺省回退 accent 蓝。
 *
 * 图片成功判定不再使用每次组合都重置为 false 的布尔标志 + onSuccess 回调：改为“内存缓存命中预查 +
 * [AsyncImagePainter.State.Success]”，并复用按 (avatarUrl, size) remember 的稳定 [ImageRequest]，
 * 避免重进页面/下拉刷新时先画一帧兜底首字再翻成真图。
 *
 * [avatarStyle] 默认 [RippoAvatarStyle.CIRCLE] 与现状一致；[RippoAvatarStyle.ROUNDED] 改圆角方形；
 * [RippoAvatarStyle.HIDDEN] 不渲染任何内容（调用方也不再占位）。
 */
@Composable
fun RippoAvatar(
    screenName: String,
    modifier: Modifier = Modifier,
    avatarUrl: String = "",
    size: Dp = LocalRippoDensity.current.avatarSize,
    verified: Boolean = false,
    verifiedContentDescription: String = "已认证",
    verifiedType: Int = -1,
    verifiedTypeExt: Int = 0,
    avatarStyle: RippoAvatarStyle = RippoAvatarStyle.CIRCLE,
) {
    if (avatarStyle == RippoAvatarStyle.HIDDEN) return
    val tokens = LocalRippoThemeTokens.current
    val avatarShape = if (avatarStyle == RippoAvatarStyle.ROUNDED) RoundedCornerShape(8.dp) else CircleShape
    val platformContext = LocalPlatformContext.current
    val sizePx = with(LocalDensity.current) { size.roundToPx() }
    // 稳定请求：仅头像地址或目标像素尺寸变化时重建，普通重组复用同一 ImageRequest。
    val avatarRequest = remember(avatarUrl, sizePx) {
        if (avatarUrl.isBlank()) {
            null
        } else {
            buildRippoAvatarImageRequest(platformContext, avatarUrl, sizePx)
        }
    }
    // 内存缓存命中预查：命中时首帧即隐藏兜底首字（否则等异步回调必然先闪一帧文字）。
    val cachedInMemory = remember(avatarUrl) {
        avatarRequest != null &&
            rippoAvatarCachedInMemory(SingletonImageLoader.get(platformContext), avatarUrl)
    }
    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(avatarShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(
                    if (avatarStyle == RippoAvatarStyle.ROUNDED) Modifier.testTag("rippo_avatar_rounded") else Modifier
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (avatarRequest != null) {
                val painter = rememberAsyncImagePainter(
                    model = avatarRequest,
                    contentScale = ContentScale.Crop,
                )
                val painterState by painter.state.collectAsStateWithLifecycle()
                val imageLoaded = rippoAvatarImageReady(avatarUrl, painterState, cachedInMemory)
                if (!imageLoaded) {
                    RippoAvatarFallbackLetter(screenName = screenName)
                }
                Image(
                    painter = painter,
                    contentDescription = screenName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                RippoAvatarFallbackLetter(screenName = screenName)
            }
        }
        if (verified) {
            val badgeColor = rippoAvatarVerifiedBadgeColor(verifiedType, verifiedTypeExt, tokens.accent)
            val badgeSize = rippoAvatarVerifiedBadgeSize(size)
            // 描边环取“所在面”同色（卡片面 surface），让角标与头像图/卡片面之间有干净隔边。
            val badgeRingColor = MaterialTheme.colorScheme.surface
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 1.dp, y = (-1).dp)
                    .size(badgeSize)
                    .clip(CircleShape)
                    .background(badgeColor)
                    .border(RIPPO_AVATAR_VERIFIED_BADGE_RING_WIDTH, badgeRingColor, CircleShape)
                    .testTag("rippo_avatar_verified_badge")
                    .padding(RIPPO_AVATAR_VERIFIED_BADGE_RING_WIDTH),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = RippoIcons.Check,
                    contentDescription = verifiedContentDescription,
                    tint = Color.White,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
