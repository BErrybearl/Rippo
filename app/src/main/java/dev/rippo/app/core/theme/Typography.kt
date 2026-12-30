package dev.rippo.app.core.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 行高倍率允许范围：低于 1 会挤压中文行文，高于 2 已无阅读意义。 */
const val RIPPO_MIN_LINE_HEIGHT_MULTIPLIER = 0.9f
const val RIPPO_MAX_LINE_HEIGHT_MULTIPLIER = 2f

/** 偏好默认值（与设置滑杆 1.15–1.65 的中位一致）：归一化基准，不再叠乘到基础行高上。 */
const val RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER = 1.35f

fun rippoEffectiveLineHeightMultiplier(requested: Float): Float =
    if (!requested.isFinite()) {
        1f
    } else {
        requested.coerceIn(RIPPO_MIN_LINE_HEIGHT_MULTIPLIER, RIPPO_MAX_LINE_HEIGHT_MULTIPLIER)
    }

/**
 * 归一化因子：基础 TextStyle 的行高本身已含约 1.43x 设计倍率，
 * 直接再乘偏好倍率（默认 1.35）会得到约 27sp 的巨行距，故除以默认基准 1.35：
 * 偏好 1.35 时因子为 1.0（保持设计行高），偏好调大/调小才在此基础上缩放。
 */
fun rippoLineHeightFactor(requested: Float): Float =
    rippoEffectiveLineHeightMultiplier(requested) / RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER

/**
 * 全站排版阶梯（洁净自写数值）：信息流密度优先，
 * titleSmall 供博主名、bodyMedium 供正文、labelSmall 供时间/出处小字。
 * [lineHeightMultiplier] 经 [rippoLineHeightFactor] 归一后对每一级行高同倍缩放。
 */
fun rippoTypography(lineHeightMultiplier: Float = RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER): Typography {
    val factor = rippoLineHeightFactor(lineHeightMultiplier)

    fun scaled(base: TextStyle): TextStyle =
        base.copy(lineHeight = base.lineHeight * factor)

    return Typography(
        displayLarge = scaled(
            TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Normal)
        ),
        displayMedium = scaled(
            TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Normal)
        ),
        displaySmall = scaled(
            TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Normal)
        ),
        headlineLarge = scaled(
            TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
        ),
        headlineMedium = scaled(
            TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
        ),
        headlineSmall = scaled(
            TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
        ),
        titleLarge = scaled(
            TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
        ),
        titleMedium = scaled(
            TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
        ),
        titleSmall = scaled(
            TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
        ),
        bodyLarge = scaled(
            TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal)
        ),
        bodyMedium = scaled(
            TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal)
        ),
        bodySmall = scaled(
            TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal)
        ),
        labelLarge = scaled(
            TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
        ),
        labelMedium = scaled(
            TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
        ),
        labelSmall = scaled(
            TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
        ),
    )
}
