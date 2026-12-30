package dev.rippo.app.core.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rippo.app.core.model.UiDensityMode

/** 系统字体放大叠乘上限（§3.1）：再大的系统字号也只放到 2.2 倍，避免版面崩坏。 */
const val RIPPO_MAX_FONT_SCALE = 2.2f
const val RIPPO_MIN_FONT_SCALE = 0.85f

fun rippoEffectiveFontScale(requested: Float): Float =
    if (!requested.isFinite()) {
        1f
    } else {
        requested.coerceIn(RIPPO_MIN_FONT_SCALE, RIPPO_MAX_FONT_SCALE)
    }

@Immutable
data class RippoDensityTokens(
    val mode: UiDensityMode,
    val avatarSize: Dp,
    val cardHorizontalPadding: Dp,
    val cardVerticalPadding: Dp,
    val itemSpacing: Dp,
    val mediaCornerRadius: Dp,
    val mediaGridSpacing: Dp,
    val bodyFontSize: TextUnit,
    val bodyLineHeight: TextUnit,
    val metaFontSize: TextUnit,
    // V4 设计系统底座统一尺寸：顶栏/设置行/分组圆角/操作条等固定节奏。
    val topBarHeight: Dp = 52.dp,
    val sectionGroupCornerRadius: Dp = 14.dp,
    val settingsRowHeight: Dp = 52.dp,
    val settingsRowIconSize: Dp = 20.dp,
    val actionBarHeight: Dp = 36.dp,
    val hairlineThickness: Dp = 0.5.dp,
    /** 经上限钳制后的实际生效字体缩放（由 RippoTheme 写入）。 */
    val fontScale: Float = 1f,
    /** 经钳制后的实际生效行高倍率（由 RippoTheme 写入）。 */
    val lineHeightMultiplier: Float = 1f,
)

fun densityTokensFor(mode: UiDensityMode): RippoDensityTokens = when (mode) {
    UiDensityMode.COMPACT -> RippoDensityTokens(
        mode = UiDensityMode.COMPACT,
        avatarSize = 36.dp,
        cardHorizontalPadding = 12.dp,
        cardVerticalPadding = 8.dp,
        itemSpacing = 6.dp,
        mediaCornerRadius = 6.dp,
        mediaGridSpacing = 4.dp,
        bodyFontSize = 14.sp,
        bodyLineHeight = 19.sp,
        metaFontSize = 11.sp,
    )

    UiDensityMode.STANDARD -> RippoDensityTokens(
        mode = UiDensityMode.STANDARD,
        avatarSize = 40.dp,
        cardHorizontalPadding = 14.dp,
        cardVerticalPadding = 10.dp,
        itemSpacing = 8.dp,
        mediaCornerRadius = 8.dp,
        mediaGridSpacing = 4.dp,
        bodyFontSize = 15.sp,
        bodyLineHeight = 21.sp,
        metaFontSize = 12.sp,
    )

    UiDensityMode.COMFORTABLE -> RippoDensityTokens(
        mode = UiDensityMode.COMFORTABLE,
        avatarSize = 44.dp,
        cardHorizontalPadding = 16.dp,
        cardVerticalPadding = 14.dp,
        itemSpacing = 10.dp,
        mediaCornerRadius = 8.dp,
        mediaGridSpacing = 6.dp,
        bodyFontSize = 16.sp,
        bodyLineHeight = 24.sp,
        metaFontSize = 13.sp,
    )
}

val LocalRippoDensity = staticCompositionLocalOf {
    densityTokensFor(UiDensityMode.COMPACT)
}
