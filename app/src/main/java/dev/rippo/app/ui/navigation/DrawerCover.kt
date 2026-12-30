package dev.rippo.app.ui.navigation

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.theme.LocalRippoThemeTokens

/**
 * W5E-2「侧栏封面」三种风格（与偏好 drawerCoverStyle 的取值一一对应）：
 * THEME 跟随主题 / SOLID 纯色 / GEOMETRIC 极简斜纹几何底纹。
 * 全部用 Canvas 现画，零位图资源。
 */
enum class DrawerCoverStyle(val key: String, val label: String) {
    THEME("THEME", "跟随主题"),
    SOLID("SOLID", "纯色"),
    GEOMETRIC("GEOMETRIC", "极简斜纹几何底纹"),
    ;

    companion object {
        /** 未知 / 空值回退默认「跟随主题」，大小写不敏感。 */
        fun fromKey(raw: String?): DrawerCoverStyle =
            entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: THEME
    }
}

/** 字符串风格的归一化入口（供设置页与单测使用）。 */
fun normalizeDrawerCoverStyle(raw: String?): DrawerCoverStyle = DrawerCoverStyle.fromKey(raw)

/**
 * 侧栏封面背景：纯 Canvas 绘制，零位图体积。
 *
 * 用作 MainDrawerContent 顶部头像区的底图；[modifier] 决定画布尺寸（通常 matchParentSize）。
 */
@Composable
fun DrawerCoverBackground(
    style: String = DrawerCoverStyle.THEME.key,
    modifier: Modifier = Modifier,
) {
    DrawerCoverBackground(style = DrawerCoverStyle.fromKey(style), modifier = modifier)
}

@Composable
fun DrawerCoverBackground(
    style: DrawerCoverStyle,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    val base = MaterialTheme.colorScheme.surfaceContainer
    val accent = tokens.accent
    val accentSoft = tokens.accentSoft
    Canvas(modifier = modifier) {
        when (style) {
            DrawerCoverStyle.SOLID -> drawRect(color = accentSoft)

            DrawerCoverStyle.GEOMETRIC -> {
                drawRect(color = base)
                val step = 18.dp.toPx()
                val stroke = 2.dp.toPx()
                var x = -size.height
                while (x < size.width + size.height) {
                    drawLine(
                        color = accent.copy(alpha = 0.12f),
                        start = Offset(x, size.height),
                        end = Offset(x + size.height, 0f),
                        strokeWidth = stroke,
                    )
                    x += step
                }
                drawCircle(
                    color = accent.copy(alpha = 0.08f),
                    radius = size.height * 0.85f,
                    center = Offset(size.width * 0.92f, 0f),
                )
                drawCircle(
                    color = accent.copy(alpha = 0.05f),
                    radius = size.height * 0.55f,
                    center = Offset(size.width * 0.76f, size.height * 0.12f),
                )
            }

            DrawerCoverStyle.THEME -> {
                drawRect(color = base)
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.16f),
                            accent.copy(alpha = 0.03f),
                            Color.Transparent,
                        ),
                    ),
                )
            }
        }
    }
}
