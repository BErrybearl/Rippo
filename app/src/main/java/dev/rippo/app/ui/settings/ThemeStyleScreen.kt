package dev.rippo.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoNavRow
import dev.rippo.app.core.designsystem.RippoSectionDivider
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.core.designsystem.RippoSegmentedRow
import dev.rippo.app.core.designsystem.RippoToggleRow
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.RippoAccentPalette
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.V4_CURATED_ACCENTS
import dev.rippo.app.core.theme.rippoAccentTokensFor
import dev.rippo.app.core.theme.v4AccentDisplayName
import dev.rippo.app.domain.model.ThemeMode
import java.util.Locale

/** 「默认夜间底色」：深色石板灰（DARK）或纯黑 AMOLED。 */
enum class RippoNightBackground(
    val id: String,
    val label: String,
) {
    SLATE("slate", "深色石板灰"),
    AMOLED("amoled", "纯黑 AMOLED"),
    ;

    companion object {
        val DEFAULT: RippoNightBackground = SLATE

        /** 按持久化 id 安全解析（未知值回退默认）。 */
        fun fromId(id: String?): RippoNightBackground =
            entries.firstOrNull { it.id == id?.trim()?.lowercase() } ?: DEFAULT
    }
}

/** 自定义夜间时间段默认值：22:00 – 06:00。 */
const val RIPPO_NIGHT_DEFAULT_START_MINUTE: Int = 22 * 60
const val RIPPO_NIGHT_DEFAULT_END_MINUTE: Int = 6 * 60

/**
 * 「主题风格」页的纯数据状态（不直接读 DataStore，由调用方从偏好映射）。
 */
@Immutable
data class ThemeStyleScreenState(
    val accentPalette: RippoAccentPalette = RippoAccentPalette.DEFAULT,
    val normalAccentFollowsTheme: Boolean = true,
    val normalTitleBarFollowsTheme: Boolean = true,
    val nightBackground: RippoNightBackground = RippoNightBackground.DEFAULT,
    val autoNightEnabled: Boolean = false,
    val nightStartMinute: Int = RIPPO_NIGHT_DEFAULT_START_MINUTE,
    val nightEndMinute: Int = RIPPO_NIGHT_DEFAULT_END_MINUTE,
)

// ---------------------------------------------------------------------------
// 定时夜间模式的纯函数（JVM 单测可直接用）
// ---------------------------------------------------------------------------

private const val RIPPO_MINUTES_PER_DAY = 24 * 60

/** 把任意分钟数归一到 0..1439（支持负数 / 超 24 小时）。 */
fun rippoNormalizeMinuteOfDay(minuteOfDay: Int): Int =
    ((minuteOfDay % RIPPO_MINUTES_PER_DAY) + RIPPO_MINUTES_PER_DAY) % RIPPO_MINUTES_PER_DAY

/** 把分钟数格式化为 HH:mm（24 小时制）。 */
fun rippoFormatNightClock(minuteOfDay: Int): String {
    val normalized = rippoNormalizeMinuteOfDay(minuteOfDay)
    return String.format(Locale.US, "%02d:%02d", normalized / 60, normalized % 60)
}

/**
 * 判断 [minuteOfDay] 是否落在 [startMinute, endMinute) 的夜间时段内。
 * 支持跨零点（如 22:00 – 06:00：start > end）；start == end 视为空时段，恒 false。
 */
fun rippoNightWindowContains(
    minuteOfDay: Int,
    startMinute: Int = RIPPO_NIGHT_DEFAULT_START_MINUTE,
    endMinute: Int = RIPPO_NIGHT_DEFAULT_END_MINUTE,
): Boolean {
    val m = rippoNormalizeMinuteOfDay(minuteOfDay)
    val start = rippoNormalizeMinuteOfDay(startMinute)
    val end = rippoNormalizeMinuteOfDay(endMinute)
    if (start == end) return false
    return if (start < end) m >= start && m < end else m >= start || m < end
}

/** 把分钟数按 [stepMinutes] 步进并归一。 */
fun rippoStepMinuteOfDay(minuteOfDay: Int, stepMinutes: Int): Int =
    rippoNormalizeMinuteOfDay(minuteOfDay + stepMinutes)

private val APPEARANCE_MODE_LABELS = listOf("跟随系统", "浅色（白）", "深色（黑）")

/**
 * V4「主题风格」统一外观页（黑白外观模式 + 点缀强调色，4 合 1 单源真相）。
 *
 * 旧参数（normalAccentFollowsTheme / normalTitleBarFollowsTheme / onOpenNightDetail）
 * 保留为可选默认参数以便 Stage-2 前现有调用方无缝编译。
 */
@Composable
fun ThemeStyleScreen(
    state: ThemeStyleScreenState,
    onAccentPaletteSelect: (RippoAccentPalette) -> Unit,
    onNightBackgroundChange: (RippoNightBackground) -> Unit,
    onAutoNightEnabledChange: (Boolean) -> Unit,
    onNightStartChange: (Int) -> Unit,
    onNightEndChange: (Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    @Suppress("UNUSED_PARAMETER")
    onNormalAccentFollowsThemeChange: (Boolean) -> Unit = {},
    @Suppress("UNUSED_PARAMETER")
    onNormalTitleBarFollowsThemeChange: (Boolean) -> Unit = {},
    @Suppress("UNUSED_PARAMETER")
    onOpenNightDetail: (() -> Unit)? = null,
) {
    var showNightTimeDialog by remember { mutableStateOf(false) }

    val selectedAppearanceIndex = when (themeMode) {
        ThemeMode.SYSTEM -> 0
        ThemeMode.LIGHT -> 1
        ThemeMode.DARK, ThemeMode.AMOLED_BLACK -> 2
    }
    val amoledEnabled = state.nightBackground == RippoNightBackground.AMOLED ||
        themeMode == ThemeMode.AMOLED_BLACK
    val isLegacyPalette = state.accentPalette !in V4_CURATED_ACCENTS

    SettingsScaffold(
        title = "外观与黑白主题",
        onBack = onBack,
        modifier = modifier.testTag("theme_style_screen"),
    ) { padding ->
        SettingsLazyColumn(
            contentPadding = padding,
            testTag = "theme_style_list",
        ) {
            item(key = "theme_style_appearance_group") {
                RippoSectionGroup(
                    title = "黑白外观模式",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    RippoSegmentedRow(
                        title = "外观模式",
                        options = APPEARANCE_MODE_LABELS,
                        selectedIndex = selectedAppearanceIndex,
                        onSelect = { index ->
                            val target = when (index) {
                                0 -> ThemeMode.SYSTEM
                                1 -> ThemeMode.LIGHT
                                else -> if (amoledEnabled) {
                                    ThemeMode.AMOLED_BLACK
                                } else {
                                    ThemeMode.DARK
                                }
                            }
                            onThemeModeChange(target)
                        },
                        modifier = Modifier.testTag("theme_style_appearance_mode"),
                    )
                    RippoSectionDivider()
                    RippoToggleRow(
                        title = "深色纯黑模式（AMOLED）",
                        subtitle = "深色场景下将画布与顶底栏压至纯黑，保留卡片层级",
                        checked = amoledEnabled,
                        onCheckedChange = { checked ->
                            onNightBackgroundChange(
                                if (checked) RippoNightBackground.AMOLED else RippoNightBackground.SLATE,
                            )
                            if (themeMode == ThemeMode.DARK || themeMode == ThemeMode.AMOLED_BLACK) {
                                onThemeModeChange(
                                    if (checked) ThemeMode.AMOLED_BLACK else ThemeMode.DARK,
                                )
                            }
                        },
                        switchTestTag = "theme_style_night_background_toggle",
                        modifier = Modifier.testTag("theme_style_night_background"),
                    )
                    RippoSectionDivider()
                    RippoToggleRow(
                        title = "定时自动深色",
                        subtitle = "在设定时间段内自动切换至深色模式",
                        checked = state.autoNightEnabled,
                        onCheckedChange = onAutoNightEnabledChange,
                        switchTestTag = "theme_style_auto_night_switch_toggle",
                        modifier = Modifier.testTag("theme_style_auto_night_switch"),
                    )
                    if (state.autoNightEnabled) {
                        RippoSectionDivider()
                        RippoNavRow(
                            title = "定时时间段",
                            subtitle = "支持跨零点，点击调整起止时刻",
                            value = "${rippoFormatNightClock(state.nightStartMinute)} - ${rippoFormatNightClock(state.nightEndMinute)}",
                            onClick = { showNightTimeDialog = true },
                            modifier = Modifier.testTag("theme_style_night_time_row"),
                        )
                    }
                }
            }
            item(key = "theme_style_accent_group") {
                val tokens = LocalRippoThemeTokens.current
                RippoSectionGroup(
                    title = "点缀强调色",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "仅用于链接、话题与激活控件，不染色顶栏",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                    V4_CURATED_ACCENTS.forEach { palette ->
                        RippoSectionDivider()
                        ThemeStyleAccentSwatchRow(
                            palette = palette,
                            displayName = v4AccentDisplayName(palette),
                            selected = palette == state.accentPalette,
                            onClick = { onAccentPaletteSelect(palette) },
                        )
                    }
                    if (isLegacyPalette) {
                        RippoSectionDivider()
                        Text(
                            text = "当前沿用旧色板：${state.accentPalette.displayName}（可随时切换上方预设）",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textTertiary,
                            modifier = Modifier
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("theme_style_legacy_palette_hint"),
                        )
                    }
                }
            }
        }
    }

    if (showNightTimeDialog) {
        NightTimeRangePickerDialog(
            initialStartMinute = state.nightStartMinute,
            initialEndMinute = state.nightEndMinute,
            onDismiss = { showNightTimeDialog = false },
            onConfirm = { start, end ->
                showNightTimeDialog = false
                onNightStartChange(start)
                onNightEndChange(end)
            },
        )
    }
}

/**
 * 40dp 圆形色块行：色块（当前主题下的 accent）+ 颜色名 + 当前勾选态。
 * 整行可点选（RadioButton 语义），testTag = theme_style_accent_<palette.id>。
 */
@Composable
private fun ThemeStyleAccentSwatchRow(
    palette: RippoAccentPalette,
    displayName: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    val accentTokens = rippoAccentTokensFor(palette, tokens.resolvedTheme)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .testTag("theme_style_accent_${palette.id}")
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(accentTokens.accent)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) tokens.textPrimary else tokens.hairline,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = RippoIcons.Check,
                    contentDescription = "已选",
                    tint = accentTokens.onAccent,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Text(
            text = displayName,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Text(
                text = "当前",
                style = MaterialTheme.typography.labelMedium,
                color = tokens.accent,
            )
        }
    }
}

@Composable
private fun NightTimeRangePickerDialog(
    initialStartMinute: Int,
    initialEndMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (startMinute: Int, endMinute: Int) -> Unit,
) {
    val normalizedStart = rippoNormalizeMinuteOfDay(initialStartMinute)
    val normalizedEnd = rippoNormalizeMinuteOfDay(initialEndMinute)
    var startHour by remember { mutableIntStateOf(normalizedStart / 60) }
    var startMin by remember { mutableIntStateOf(normalizedStart % 60) }
    var endHour by remember { mutableIntStateOf(normalizedEnd / 60) }
    var endMin by remember { mutableIntStateOf(normalizedEnd % 60) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "设置定时深色时间段",
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                HourMinuteStepperRow(
                    label = "开始时间",
                    hour = startHour,
                    minute = startMin,
                    tagPrefix = "night_picker_start",
                    onHourChange = { startHour = (it + 24) % 24 },
                    onMinuteChange = { startMin = (it + 60) % 60 },
                )
                HourMinuteStepperRow(
                    label = "结束时间",
                    hour = endHour,
                    minute = endMin,
                    tagPrefix = "night_picker_end",
                    onHourChange = { endHour = (it + 24) % 24 },
                    onMinuteChange = { endMin = (it + 60) % 60 },
                )
                Text(
                    text = "支持跨零点（例如 22:00 - 06:00）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalRippoThemeTokens.current.textSecondary,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(startHour * 60 + startMin, endHour * 60 + endMin)
                },
                modifier = Modifier.testTag("night_picker_confirm"),
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("night_picker_cancel"),
            ) {
                Text("取消")
            }
        },
        modifier = Modifier.testTag("dialog_night_time_picker"),
    )
}

@Composable
private fun HourMinuteStepperRow(
    label: String,
    hour: Int,
    minute: Int,
    tagPrefix: String,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tokens.textSecondary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TimeStepperUnit(
                value = String.format(Locale.US, "%02d", hour),
                unitLabel = "时",
                decTag = "${tagPrefix}_hour_dec",
                incTag = "${tagPrefix}_hour_inc",
                onDecrement = { onHourChange(hour - 1) },
                onIncrement = { onHourChange(hour + 1) },
            )
            Text(
                text = ":",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textSecondary,
            )
            TimeStepperUnit(
                value = String.format(Locale.US, "%02d", minute),
                unitLabel = "分",
                decTag = "${tagPrefix}_min_dec",
                incTag = "${tagPrefix}_min_inc",
                onDecrement = { onMinuteChange(minute - 15) },
                onIncrement = { onMinuteChange(minute + 15) },
            )
        }
    }
}

@Composable
private fun TimeStepperUnit(
    value: String,
    unitLabel: String,
    decTag: String,
    incTag: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StepperPillButton(text = "-", tag = decTag, onClick = onDecrement)
        Column(
            modifier = Modifier.width(38.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
            )
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = unitLabel,
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textTertiary,
            )
        }
        StepperPillButton(text = "+", tag = incTag, onClick = onIncrement)
    }
}

@Composable
private fun StepperPillButton(
    text: String,
    tag: String,
    onClick: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = tokens.accent,
        )
    }
}
