package dev.rippo.app.ui.navigation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens

/**
 * R1-6：本地加密会话记录解密/解析失败（例如系统备份恢复后 AndroidKeyStore 密钥失效）时的常驻提示条。
 * 与「未登录」区分开，文案说明原因并提供「重新登录」直达既有登录路由。
 */
@Composable
internal fun SessionDecryptFailedBanner(
    onRelogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("session_decrypt_failed_banner"),
        shape = RoundedCornerShape(14.dp),
        color = tokens.cardSurface,
        contentColor = tokens.textPrimary,
        border = BorderStroke(0.5.dp, tokens.semanticGold),
        shadowElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = RippoIcons.Warning,
                contentDescription = null,
                tint = tokens.semanticGold,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "登录凭据无法读取",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "本机保存的加密凭据解密失败，请重新登录以恢复账号。",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                )
            }
            TextButton(
                onClick = onRelogin,
                modifier = Modifier.testTag("session_decrypt_failed_relogin"),
            ) {
                Text(
                    text = "重新登录",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.accent,
                    maxLines = 1,
                )
            }
        }
    }
}
