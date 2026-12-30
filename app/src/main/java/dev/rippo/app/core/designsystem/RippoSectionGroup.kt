package dev.rippo.app.core.designsystem

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.theme.LocalRippoDensity
import dev.rippo.app.core.theme.LocalRippoThemeTokens

/**
 * V4 统一分组卡：14dp 圆角、卡面走 tokens.cardSurface（AMOLED 为抬升 #121417）、0.5dp hairline 描边。
 * 调用方按 V4 标尺提供 12dp 水平外边距（与现有设置页一致，避免组件内重复叠加）；
 * 分区小标题放在卡外上方。
 */
@Composable
fun RippoSectionGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    titleColor: Color = LocalRippoThemeTokens.current.textTertiary,
    content: @Composable ColumnScope.() -> Unit,
) {
    val densityTokens = LocalRippoDensity.current
    val tokens = LocalRippoThemeTokens.current
    val shape = RoundedCornerShape(densityTokens.sectionGroupCornerRadius)
    val cardColor = tokens.cardSurface

    Column(modifier = modifier.fillMaxWidth()) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = titleColor,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
            )
        }
        androidx.compose.material3.Surface(
            color = cardColor,
            tonalElevation = 0.dp,
            shape = shape,
            modifier = Modifier
                .fillMaxWidth()
                .border(densityTokens.hairlineThickness, tokens.hairline, shape),
        ) {
            Column(content = content)
        }
    }
}

/** 组内缩进细线：默认左边距 16dp（与 V4 设置行内容对齐），0.5dp。 */
@Composable
fun RippoSectionDivider(
    modifier: Modifier = Modifier,
    indentStart: Dp = 16.dp,
) {
    val tokens = LocalRippoThemeTokens.current
    Box(modifier = modifier.fillMaxWidth().padding(start = indentStart)) {
        HorizontalDivider(
            thickness = LocalRippoDensity.current.hairlineThickness,
            color = tokens.hairline,
        )
    }
}
