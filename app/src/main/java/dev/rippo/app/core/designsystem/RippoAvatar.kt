package dev.rippo.app.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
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

/**
 * 圆形头像：有图用 Coil 真图，加载中/失败/无图显示中性兜底（绝不出现 M3 紫色默认头像）。
 * [verified] 为 true 时右下角显示认证角标：[verifiedType] == 0 为个人认证（橙 V，verifiedTypeExt==1
 * 金 V 强调），1..8 为机构蓝 V，缺省回退 accent 蓝。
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
    // 图片成功加载后隐藏底层首字母（透明 PNG 也不能露字）；失败/加载中/无图仍显示兜底字。
    var imageLoaded by remember(avatarUrl) { mutableStateOf(false) }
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
            if (!imageLoaded) {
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
            if (avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = screenName,
                    contentScale = ContentScale.Crop,
                    onSuccess = { imageLoaded = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        if (verified) {
            val badgeColor = when {
                verifiedType in 1..8 -> androidx.compose.ui.graphics.Color(0xFF3B82F6)
                verifiedType == 0 && verifiedTypeExt == 1 -> androidx.compose.ui.graphics.Color(0xFFC9962E)
                verifiedType == 0 -> androidx.compose.ui.graphics.Color(0xFFE58A1F)
                else -> tokens.accent
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 1.dp, y = (-1).dp)
                    .size((size * 0.42f).coerceAtLeast(12.dp))
                    .clip(CircleShape)
                    .background(badgeColor)
                    .padding(1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = RippoIcons.Check,
                    contentDescription = verifiedContentDescription,
                    tint = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
