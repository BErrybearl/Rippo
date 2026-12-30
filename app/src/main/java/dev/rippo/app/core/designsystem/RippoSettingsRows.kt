package dev.rippo.app.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoDensity
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.RippoThemeTokens

/**
 * 设置中心统一视觉标准（V4）：导航行/开关行/分段行/滑杆行与设置页旧 API 适配共用这一套尺寸与字号，
 * 避免 52dp/14sp 与 56/60dp/15.5sp 两套标准继续漂移。
 */
val RippoSettingsRowMinHeight: Dp = 56.dp
val RippoSettingsRowSubtitleMinHeight: Dp = 60.dp
val RippoSettingsRowHorizontalPadding: Dp = 16.dp
// 垂直方向仅留 4dp：M3 Switch 自带 48dp 触控高度，配合 4dp*2 内边距正好得到 56/60dp 行高。
val RippoSettingsRowVerticalPadding: Dp = 4.dp
val RippoSettingsTitleSubtitleSpacing: Dp = 4.dp
val RippoSettingsTitleFontSize: TextUnit = 15.sp
val RippoSettingsTitleLineHeight: TextUnit = 21.sp
val RippoSettingsSubtitleFontSize: TextUnit = 13.sp
val RippoSettingsSubtitleLineHeight: TextUnit = 18.sp

/** 设置行左侧 20dp 单色线性图标（V4 方案 3A：去除淡蓝底方盒）。 */
@Composable
private fun RippoSettingsRowIcon(icon: ImageVector, contentDescription: String?) {
    val tokens = LocalRippoThemeTokens.current
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = tokens.textSecondary,
        modifier = Modifier.size(LocalRippoDensity.current.settingsRowIconSize),
    )
}

/**
 * 设置开关统一 V4 主题配色：开启轨道用主题强调色（accent）、关闭轨道用 surfaceHigh，
 * 深色主题下开启态缩略图用深墨色保证对比度；RippoToggleRow 与旧 SettingsToggleRow 共用。
 */
@Composable
fun rippoSettingsSwitchColors(
    tokens: RippoThemeTokens = LocalRippoThemeTokens.current,
): SwitchColors {
    val checkedThumb = if (tokens.isDark) Color(0xFF0B1526) else Color.White
    return SwitchDefaults.colors(
        checkedThumbColor = checkedThumb,
        checkedTrackColor = tokens.accent,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = tokens.textSecondary,
        uncheckedTrackColor = tokens.surfaceHigh,
        uncheckedBorderColor = tokens.outline,
        disabledCheckedThumbColor = checkedThumb.copy(alpha = 0.6f),
        disabledCheckedTrackColor = tokens.accent.copy(alpha = 0.38f),
        disabledUncheckedThumbColor = tokens.textTertiary,
        disabledUncheckedTrackColor = tokens.surfaceHigh.copy(alpha = 0.5f),
        disabledUncheckedBorderColor = tokens.hairline,
    )
}

/**
 * 设置导航行（统一标准）：单行最少 56dp、带副标题最少 60dp；
 * 左侧图标 + 标题 15sp（可选副标题 13sp）+ 右侧实时值徽标 + `›`。
 * 整行（含左右内边距）都是点击热区；[showChevron] 供不需要右箭头的场景关闭。
 */
@Composable
fun RippoNavRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconContentDescription: String? = null,
    subtitle: String? = null,
    value: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = true,
) {
    val tokens = LocalRippoThemeTokens.current
    val hasSubtitle = !subtitle.isNullOrBlank()
    val rowHeight = if (hasSubtitle) RippoSettingsRowSubtitleMinHeight else RippoSettingsRowMinHeight
    val titleColor = if (enabled) tokens.textPrimary else tokens.textTertiary

    var rowModifier = modifier
        .fillMaxWidth()
        .heightIn(min = rowHeight)
    if (onClick != null) {
        // clickable 在 padding 之前：整行（含左右内边距）都是热区。
        rowModifier = rowModifier
            .semantics { role = Role.Button }
            .clickable(enabled = enabled, onClick = onClick)
    }
    rowModifier = rowModifier.padding(
        horizontal = RippoSettingsRowHorizontalPadding,
        vertical = RippoSettingsRowVerticalPadding,
    )

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            RippoSettingsRowIcon(icon = icon, contentDescription = iconContentDescription)
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(RippoSettingsTitleSubtitleSpacing),
        ) {
            Text(
                text = title,
                fontSize = RippoSettingsTitleFontSize,
                lineHeight = RippoSettingsTitleLineHeight,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (hasSubtitle) {
                Text(
                    text = subtitle!!,
                    fontSize = RippoSettingsSubtitleFontSize,
                    lineHeight = RippoSettingsSubtitleLineHeight,
                    color = tokens.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                fontSize = RippoSettingsSubtitleFontSize,
                lineHeight = RippoSettingsSubtitleLineHeight,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(tokens.surfaceHigh)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        if (showChevron) {
            Icon(
                imageVector = RippoIcons.ChevronRight,
                contentDescription = null,
                tint = tokens.textTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * 设置开关行（统一标准）：单行最少 56dp、带副标题最少 60dp；
 * 标题 15sp（可选副标题 13sp）+ 右侧 V4 主题化开关（[rippoSettingsSwitchColors]）。
 * 整行可点切换（点击行任意区域翻转 [checked]，开关本身点击仍由开关消费不重复翻转）；
 * [switchTestTag] 非空时打到开关上，便于测试定位。
 */
@Composable
fun RippoToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconContentDescription: String? = null,
    enabled: Boolean = true,
    subtitle: String? = null,
    switchTestTag: String? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val hasSubtitle = !subtitle.isNullOrBlank()
    val rowHeight = if (hasSubtitle) RippoSettingsRowSubtitleMinHeight else RippoSettingsRowMinHeight
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = rowHeight)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(
                horizontal = RippoSettingsRowHorizontalPadding,
                vertical = RippoSettingsRowVerticalPadding,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            RippoSettingsRowIcon(icon = icon, contentDescription = iconContentDescription)
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(RippoSettingsTitleSubtitleSpacing),
        ) {
            Text(
                text = title,
                fontSize = RippoSettingsTitleFontSize,
                lineHeight = RippoSettingsTitleLineHeight,
                color = if (enabled) tokens.textPrimary else tokens.textTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (hasSubtitle) {
                Text(
                    text = subtitle!!,
                    fontSize = RippoSettingsSubtitleFontSize,
                    lineHeight = RippoSettingsSubtitleLineHeight,
                    color = tokens.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            enabled = enabled,
            colors = rippoSettingsSwitchColors(tokens),
            modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier,
        )
    }
}

/** 单个可点选胶囊：选中为 accentSoft 底 + accent 字 + 勾 + accent 描边。 */
@Composable
private fun RippoSegmentOptionCapsule(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) tokens.accentSoft
                else tokens.surfaceHigh
            )
            .then(
                if (selected) Modifier.border(1.dp, tokens.accent, RoundedCornerShape(50))
                else Modifier
            )
            .semantics { role = Role.RadioButton }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
    ) {
        if (selected) {
            Icon(
                imageVector = RippoIcons.Check,
                contentDescription = null,
                tint = tokens.accent,
                modifier = Modifier.size(13.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) tokens.accent else tokens.textSecondary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 单选分段行：短文案且 ≤2 项时标题与胶囊同行（胶囊靠右）；
 * >2 项或文案较长时标题在上、FlowRow 胶囊条在下一行自然排布/换行，
 * 避免 360dp 窄屏出现「纯黑 A…」「跟随…」等截断。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RippoSegmentedRow(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val tokens = LocalRippoThemeTokens.current
    val rowHeight = RippoSettingsRowMinHeight
    val useStackedLayout = options.size > 2 ||
        (title.length + options.sumOf { it.length }) > 12
    if (useStackedLayout) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = rowHeight)
                .padding(
                    horizontal = RippoSettingsRowHorizontalPadding,
                    vertical = RippoSettingsRowVerticalPadding,
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                fontSize = RippoSettingsTitleFontSize,
                lineHeight = RippoSettingsTitleLineHeight,
                color = if (enabled) tokens.textPrimary else tokens.textTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                options.forEachIndexed { index, label ->
                    RippoSegmentOptionCapsule(
                        label = label,
                        selected = index == selectedIndex,
                        enabled = enabled,
                        onClick = { onSelect(index) },
                    )
                }
            }
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = rowHeight)
                .padding(
                    horizontal = RippoSettingsRowHorizontalPadding,
                    vertical = RippoSettingsRowVerticalPadding,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                fontSize = RippoSettingsTitleFontSize,
                lineHeight = RippoSettingsTitleLineHeight,
                color = if (enabled) tokens.textPrimary else tokens.textTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            ) {
                options.forEachIndexed { index, label ->
                    RippoSegmentOptionCapsule(
                        label = label,
                        selected = index == selectedIndex,
                        enabled = enabled,
                        onClick = { onSelect(index) },
                    )
                }
            }
        }
    }
}

/**
 * 滑杆行（两行布局）：第一行标题 + 右侧实时值文本，第二行滑杆铺满整行；
 * [steps] 透传给 M3 Slider（0 = 连续拖动，>0 为离散档位步数）。
 */
@Composable
fun RippoSliderRow(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    valueText: String? = null,
    enabled: Boolean = true,
    steps: Int = 0,
) {
    val tokens = LocalRippoThemeTokens.current
    val rowHeight = RippoSettingsRowMinHeight
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = rowHeight)
            .padding(
                horizontal = RippoSettingsRowHorizontalPadding,
                vertical = RippoSettingsRowVerticalPadding,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                fontSize = RippoSettingsTitleFontSize,
                lineHeight = RippoSettingsTitleLineHeight,
                color = if (enabled) tokens.textPrimary else tokens.textTertiary,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (valueText != null) {
                Text(
                    text = valueText,
                    fontSize = RippoSettingsSubtitleFontSize,
                    lineHeight = RippoSettingsSubtitleLineHeight,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
