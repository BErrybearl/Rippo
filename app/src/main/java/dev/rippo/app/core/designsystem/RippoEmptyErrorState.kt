package dev.rippo.app.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.RippoResolvedTheme
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.api.OnlineFailureKind

/** 空态 / 错误态 / 会话过期态三态。 */
enum class RippoEmptyErrorStateKind {
    EMPTY,
    ERROR,
    SESSION_EXPIRED,
}

fun rippoEmptyErrorStateIcon(kind: RippoEmptyErrorStateKind): ImageVector = when (kind) {
    RippoEmptyErrorStateKind.EMPTY -> RippoIcons.Drafts
    RippoEmptyErrorStateKind.ERROR -> RippoIcons.Warning
    RippoEmptyErrorStateKind.SESSION_EXPIRED -> RippoIcons.Shield
}

fun rippoDefaultEmptyErrorTitle(kind: RippoEmptyErrorStateKind): String = when (kind) {
    RippoEmptyErrorStateKind.EMPTY -> "暂无内容"
    RippoEmptyErrorStateKind.ERROR -> "加载失败"
    RippoEmptyErrorStateKind.SESSION_EXPIRED -> "登录状态已失效"
}

fun rippoDefaultEmptyErrorMessage(kind: RippoEmptyErrorStateKind): String = when (kind) {
    RippoEmptyErrorStateKind.EMPTY -> "还没有可显示的内容，换个分组看看。"
    RippoEmptyErrorStateKind.ERROR -> "网络或服务暂时不可用，请稍后重试。"
    RippoEmptyErrorStateKind.SESSION_EXPIRED -> OnlineFailureKind.NEED_LOGIN.userMessage
}

/** 7 类在线失败到状态卡的映射：仅 NEED_LOGIN 走会话过期（去登录），其余走错误重试。 */
fun rippoEmptyErrorStateKindForFailure(kind: OnlineFailureKind): RippoEmptyErrorStateKind =
    if (kind == OnlineFailureKind.NEED_LOGIN) {
        RippoEmptyErrorStateKind.SESSION_EXPIRED
    } else {
        RippoEmptyErrorStateKind.ERROR
    }

/**
 * 嵌套在分组卡/状态卡里的次级面底色：AMOLED 外层卡面为 #121212，
 * 次级面需抬到 surfaceContainerHighest (#1A1A1A) 才可见；其余主题保持 surfaceContainerHigh。
 */
fun rippoNestedSurfaceColor(
    resolvedTheme: RippoResolvedTheme,
    colorScheme: ColorScheme,
): Color = if (resolvedTheme == RippoResolvedTheme.AMOLED) {
    colorScheme.surfaceContainerHighest
} else {
    colorScheme.surfaceContainerHigh
}

/**
 * 统一空态/错误态/会话过期态卡片：只展示人话文案与重试/去登录按钮，
 * 绝不暴露服务端错误码或原始异常文本。
 */
@Composable
fun RippoEmptyErrorState(
    kind: RippoEmptyErrorStateKind,
    modifier: Modifier = Modifier,
    title: String = rippoDefaultEmptyErrorTitle(kind),
    message: String = rippoDefaultEmptyErrorMessage(kind),
    icon: ImageVector = rippoEmptyErrorStateIcon(kind),
    onRetryClick: (() -> Unit)? = null,
    retryText: String = "重试",
    onLoginClick: (() -> Unit)? = null,
    loginText: String = "去登录",
) {
    val tokens = LocalRippoThemeTokens.current
    // 卡面色与 RippoSectionGroup 一致：AMOLED 纯黑底上走 #121212 分组卡面，其余主题走 surface。
    val cardColor = if (tokens.resolvedTheme == RippoResolvedTheme.AMOLED) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surface
    }
    val nestedSurfaceColor = rippoNestedSurfaceColor(tokens.resolvedTheme, MaterialTheme.colorScheme)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cardColor)
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(nestedSurfaceColor)
                .padding(11.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
        Row(
            modifier = Modifier.padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (kind == RippoEmptyErrorStateKind.SESSION_EXPIRED && onLoginClick != null) {
                Button(onClick = onLoginClick) {
                    Text(loginText)
                }
                if (onRetryClick != null) {
                    OutlinedButton(onClick = onRetryClick) {
                        Text(retryText)
                    }
                }
            } else if (onRetryClick != null) {
                Button(onClick = onRetryClick) {
                    Text(retryText)
                }
            }
        }
    }
}

/**
 * 在线失败专用入口：直接采用对应 [OnlineFailureKind] 的固定人话文案，
 * NEED_LOGIN 时主按钮切换为「去登录」。
 */
@Composable
fun RippoOnlineErrorState(
    failureKind: OnlineFailureKind,
    modifier: Modifier = Modifier,
    onRetryClick: (() -> Unit)? = null,
    onLoginClick: (() -> Unit)? = null,
) {
    val kind = rippoEmptyErrorStateKindForFailure(failureKind)
    RippoEmptyErrorState(
        kind = kind,
        modifier = modifier,
        message = failureKind.userMessage,
        onRetryClick = onRetryClick,
        onLoginClick = onLoginClick,
    )
}
