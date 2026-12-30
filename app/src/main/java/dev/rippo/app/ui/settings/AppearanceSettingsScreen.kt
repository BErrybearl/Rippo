package dev.rippo.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.RippoAccentPalette
import dev.rippo.app.core.theme.rippoAccentPaletteByName
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.IpLocationPosition
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.ThemeMode
import dev.rippo.app.ui.components.POST_CARD_BASELINE_BODY_SP
import dev.rippo.app.ui.components.PostCard
import dev.rippo.app.ui.navigation.rippoAvatarStyleFromName
import dev.rippo.app.ui.navigation.toUiDensityMode
import dev.rippo.app.ui.navigation.toUiThemeMode
import kotlin.math.roundToInt

/** 实时预览样张：不依赖网络（空头像走首字母兜底），含转评赞计数以呈现图标比例联动。 */
private val APPEARANCE_PREVIEW_POST = RippoPost(
    id = "appearance_preview",
    author = RippoUser(
        id = "rippo_preview",
        screenName = "Rippo小编",
        avatarUrl = "",
        verified = true,
        verifiedType = 0,
        remark = "小编",
        mbRank = 1,
        mbType = 12,
    ),
    text = "实时预览样张：调整字号、行距、头像或卡片风格，正文与底部图标会同步按比例重排。",
    createdAt = "2026-12-26 14:25:00",
    source = "来自 Rippo 客户端",
    regionName = "上海",
    isEdited = true,
    poiName = "广州塔",
    repostsCount = 6,
    commentsCount = 14,
    likesCount = 57,
)

internal const val APPEARANCE_MIN_FONT_SIZE_SP: Float = 13f
internal const val APPEARANCE_MAX_FONT_SIZE_SP: Float = 22f
internal const val APPEARANCE_MIN_LINE_SPACING: Float = 0f
internal const val APPEARANCE_MAX_LINE_SPACING: Float = 10f
private const val LINE_SPACING_STEP_MULTIPLIER: Float = 0.045f

private val DENSITY_MODE_OPTIONS = listOf(
    DensityMode.COMPACT,
    DensityMode.STANDARD,
    DensityMode.COMFORTABLE,
)
private val DENSITY_MODE_LABELS = listOf("紧凑", "标准", "舒适")
private val POST_AVATAR_STYLE_OPTIONS = listOf("CIRCLE", "ROUNDED", "HIDDEN")
private val POST_AVATAR_STYLE_LABELS = listOf("圆形", "圆角方形", "隐藏")
private val IP_LOCATION_POSITION_OPTIONS = IpLocationPosition.entries.toList()
private val IP_LOCATION_POSITION_LABELS = IP_LOCATION_POSITION_OPTIONS.map { it.label }

/** fontScale（基准 1.0f = 15sp） -> 滑杆展示字号（13..22 pt）。 */
internal fun appearanceFontSizeSpFromScale(fontScale: Float): Float =
    (fontScale * POST_CARD_BASELINE_BODY_SP).coerceIn(APPEARANCE_MIN_FONT_SIZE_SP, APPEARANCE_MAX_FONT_SIZE_SP)

/** 滑杆字号（13..22 pt） -> 持久化 fontScale。 */
internal fun appearanceFontScaleFromSizeSp(fontSizeSp: Float): Float =
    (fontSizeSp / POST_CARD_BASELINE_BODY_SP).coerceIn(0.85f, 1.50f)

/** 行高倍率（默认 1.35f） -> 额外行距档位（0..10）。 */
internal fun appearanceLineSpacingFromMultiplier(multiplier: Float): Float =
    ((multiplier - RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER) / LINE_SPACING_STEP_MULTIPLIER)
        .coerceIn(APPEARANCE_MIN_LINE_SPACING, APPEARANCE_MAX_LINE_SPACING)

/** 额外行距档位（0..10） -> 持久化行高倍率（1.1..1.8）。 */
internal fun appearanceLineHeightMultiplierFromSpacing(spacing: Float): Float =
    (RIPPO_DEFAULT_LINE_HEIGHT_MULTIPLIER + spacing.coerceIn(APPEARANCE_MIN_LINE_SPACING, APPEARANCE_MAX_LINE_SPACING) * LINE_SPACING_STEP_MULTIPLIER)
        .coerceIn(1.1f, 1.8f)

/**
 * V6.4 统一「字体与卡片样式」设置页（Share 式顶部实时 PostCard 预览 + 舒展分组列表）：
 * - 顶部固定实时 PostCard 样张（正文、头栏与 5 按钮底栏图标同比缩放）；
 * - 字体大小（13..22 pt）与行距（0..10）使用连续滑杆并显式套用 V4 tokens.accent（零 M3 紫色）；
 * - 头像样式、信息流密度、IP 属地位置统一改为干净的 V4 单选弹窗（无拥挤内联芯片墙、无点击轮选）。
 */
@Composable
fun AppearanceSettingsScreen(
    preferences: RippoPreferencesState,
    onDensityModeChange: (DensityMode) -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onLineHeightChange: (Float) -> Unit,
    onShowAbsoluteTimeChange: (Boolean) -> Unit,
    onShowSourceTailChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    onPostCardStyleChange: (Boolean) -> Unit = {},
    onShowPostActionButtonsChange: (Boolean) -> Unit = {},
    onShowPostFavoriteButtonChange: (Boolean) -> Unit = {},
    onShowPostNameIconsChange: (Boolean) -> Unit = {},
    onOpenThemeStyle: () -> Unit = {},
    onPostAvatarStyleChange: (String) -> Unit = {},
    onPostLeftIndentChange: (Boolean) -> Unit = {},
    onPostNameBoldChange: (Boolean) -> Unit = {},
    onPostNameFollowsThemeChange: (Boolean) -> Unit = {},
    onShowRemarkWithNameChange: (Boolean) -> Unit = {},
    onCardStyleDividerChange: (Boolean) -> Unit = {},
    /** V5 Wave 6C：IP 属地显示位置。 */
    ipLocationPosition: IpLocationPosition = IpLocationPosition.HEADER_SUBLINE,
    onIpLocationPositionChange: (IpLocationPosition) -> Unit = {},
) {
    val tokens = LocalRippoThemeTokens.current
    var previewIpLocationPosition by remember(ipLocationPosition) { mutableStateOf(ipLocationPosition) }
    var showAvatarDialog by remember { mutableStateOf(false) }
    var showDensityDialog by remember { mutableStateOf(false) }
    var showIpLocationDialog by remember { mutableStateOf(false) }

    val fontSizeSp = appearanceFontSizeSpFromScale(preferences.fontScale)
    val fontSizePtLabel = "${fontSizeSp.roundToInt()} pt"
    val lineSpacing = appearanceLineSpacingFromMultiplier(preferences.lineHeightMultiplier)
    val lineSpacingLabel = lineSpacing.roundToInt().toString()

    val avatarStyleIndex = POST_AVATAR_STYLE_OPTIONS
        .indexOfFirst { it.equals(preferences.postAvatarStyle.trim(), ignoreCase = true) }
        .coerceAtLeast(0)
    val densityIndex = DENSITY_MODE_OPTIONS.indexOf(preferences.densityMode).coerceAtLeast(0)
    val ipLocationIndex = IP_LOCATION_POSITION_OPTIONS.indexOf(previewIpLocationPosition).coerceAtLeast(0)

    SettingsScaffold(
        title = "字体与卡片样式",
        onBack = onBack,
        modifier = modifier,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.canvas)
                .padding(padding),
        ) {
            AppearanceLivePreview(
                preferences = preferences,
                ipLocationPosition = previewIpLocationPosition,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 6.dp)
                    .testTag("appearance_preview"),
            )
            HorizontalDivider(thickness = 0.5.dp, color = tokens.hairline)

            SettingsLazyColumn(
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                testTag = "appearance_settings_list",
                modifier = Modifier
                    .weight(1f)
                    .background(tokens.canvas),
            ) {
                item(key = "appearance_font_and_card_core") {
                    AppearanceSectionCard(title = "基础样式") {
                        AppearanceSliderRow(
                            title = "微博字体大小调整",
                            value = fontSizeSp,
                            valueRange = APPEARANCE_MIN_FONT_SIZE_SP..APPEARANCE_MAX_FONT_SIZE_SP,
                            steps = 8,
                            valueText = fontSizePtLabel,
                            onValueChange = { sp ->
                                onFontScaleChange(appearanceFontScaleFromSizeSp(sp.roundToInt().toFloat()))
                            },
                            modifier = Modifier.testTag("slider_font_scale"),
                        )
                        AppearanceRowDivider()
                        AppearanceSliderRow(
                            title = "微博字体行距调整",
                            value = lineSpacing,
                            valueRange = APPEARANCE_MIN_LINE_SPACING..APPEARANCE_MAX_LINE_SPACING,
                            steps = 9,
                            valueText = lineSpacingLabel,
                            onValueChange = { extra ->
                                onLineHeightChange(
                                    appearanceLineHeightMultiplierFromSpacing(extra.roundToInt().toFloat())
                                )
                            },
                            modifier = Modifier.testTag("slider_line_height"),
                        )
                        AppearanceRowDivider()
                        AppearanceChoiceRow(
                            title = "调整头像样式",
                            selectedLabel = POST_AVATAR_STYLE_LABELS[avatarStyleIndex],
                            onClick = { showAvatarDialog = true },
                            modifier = Modifier.testTag("row_post_avatar_style"),
                        )
                        AppearanceRowDivider()
                        AppearanceToggleRow(
                            title = "微博使用卡片风格",
                            subtitle = "圆角分组卡片；关闭为紧凑平铺细分割线",
                            checked = preferences.postCardStyle,
                            onCheckedChange = onPostCardStyleChange,
                            switchTestTag = "toggle_post_card_style",
                            modifier = Modifier.testTag("row_post_card_style"),
                        )
                        AppearanceRowDivider()
                        AppearanceToggleRow(
                            title = "微博名字后面显示图标",
                            subtitle = "总控认证 V 标与 VIP / SVIP / VVIP 徽标",
                            checked = preferences.showPostNameIcons,
                            onCheckedChange = onShowPostNameIconsChange,
                            switchTestTag = "toggle_show_post_name_icons",
                            modifier = Modifier.testTag("row_show_post_name_icons"),
                        )
                    }
                }

                item(key = "appearance_theme_density_group") {
                    AppearanceSectionCard(title = "密度") {
                        AppearanceChoiceRow(
                            title = "信息流密度",
                            selectedLabel = DENSITY_MODE_LABELS[densityIndex],
                            onClick = { showDensityDialog = true },
                            modifier = Modifier.testTag("row_density_mode"),
                        )
                    }
                }

                item(key = "appearance_meta_group") {
                    AppearanceSectionCard(title = "卡片元信息与操作栏") {
                        AppearanceChoiceRow(
                            title = "IP 属地显示位置",
                            selectedLabel = IP_LOCATION_POSITION_LABELS[ipLocationIndex],
                            onClick = { showIpLocationDialog = true },
                            modifier = Modifier.testTag("row_ip_location_position"),
                        )
                        AppearanceRowDivider()
                        AppearanceToggleRow(
                            title = "显示绝对时间",
                            subtitle = "显示具体发布时间，关闭则显示相对时间",
                            checked = preferences.showAbsoluteTime,
                            onCheckedChange = onShowAbsoluteTimeChange,
                            modifier = Modifier.testTag("toggle_absolute_time"),
                        )
                        AppearanceRowDivider()
                        AppearanceToggleRow(
                            title = "显示来源小尾巴",
                            subtitle = "在微博头栏显示客户端来源",
                            checked = preferences.showSourceTail,
                            onCheckedChange = onShowSourceTailChange,
                            modifier = Modifier.testTag("toggle_source_tail"),
                        )
                        AppearanceRowDivider()
                        AppearanceToggleRow(
                            title = "微博显示选项按钮",
                            subtitle = "关闭后隐藏卡片底部转评赞操作条",
                            checked = preferences.showPostActionButtons,
                            onCheckedChange = onShowPostActionButtonsChange,
                            switchTestTag = "toggle_show_post_action_buttons",
                            modifier = Modifier.testTag("row_show_post_action_buttons"),
                        )
                        AppearanceRowDivider()
                        AppearanceToggleRow(
                            title = "同时显示微博收藏按钮",
                            subtitle = "在卡片底部同时显示收藏按钮",
                            checked = preferences.showPostFavoriteButton,
                            onCheckedChange = onShowPostFavoriteButtonChange,
                            switchTestTag = "toggle_show_post_favorite_button",
                            modifier = Modifier.testTag("row_show_post_favorite_button"),
                        )
                    }
                }

                item(key = "appearance_layout_advanced_group") {
                    AppearanceSectionCard(title = "排版进阶") {
                        AppearanceToggleRow(
                            title = "微博左侧保留空白空间",
                            subtitle = "正文与媒体对齐昵称列，经典缩进排版",
                            checked = preferences.postLeftIndent,
                            onCheckedChange = onPostLeftIndentChange,
                            switchTestTag = "toggle_post_left_indent",
                            modifier = Modifier.testTag("row_post_left_indent"),
                        )
                        AppearanceRowDivider()
                        AppearanceToggleRow(
                            title = "微博名字加粗",
                            subtitle = "昵称使用更醒目的粗体字重",
                            checked = preferences.postNameBold,
                            onCheckedChange = onPostNameBoldChange,
                            switchTestTag = "toggle_post_name_bold",
                            modifier = Modifier.testTag("row_post_name_bold"),
                        )
                        AppearanceRowDivider()
                        AppearanceToggleRow(
                            title = "微博名字跟随主题颜色",
                            subtitle = "使用当前主题强调色突出昵称",
                            checked = preferences.postNameFollowsTheme,
                            onCheckedChange = onPostNameFollowsThemeChange,
                            switchTestTag = "toggle_post_name_follows_theme",
                            modifier = Modifier.testTag("row_post_name_follows_theme"),
                        )
                        AppearanceRowDivider()
                        AppearanceToggleRow(
                            title = "同时显示备注和名字",
                            subtitle = "存在备注时显示为「备注 (原名)」",
                            checked = preferences.showRemarkWithName,
                            onCheckedChange = onShowRemarkWithNameChange,
                            switchTestTag = "toggle_show_remark_with_name",
                            modifier = Modifier.testTag("row_show_remark_with_name"),
                        )
                        AppearanceRowDivider()
                        AppearanceToggleRow(
                            title = "使用卡片风格的分割线",
                            subtitle = "内缩圆角细线，替代默认全宽分割线",
                            checked = preferences.cardStyleDivider,
                            onCheckedChange = onCardStyleDividerChange,
                            switchTestTag = "toggle_card_style_divider",
                            modifier = Modifier.testTag("row_card_style_divider"),
                        )
                    }
                }
            }
        }
    }

    if (showAvatarDialog) {
        AppearanceSingleChoiceDialog(
            title = "调整头像样式",
            options = POST_AVATAR_STYLE_LABELS,
            selectedIndex = avatarStyleIndex,
            optionTagPrefix = "dialog_option_avatar_style_",
            onSelect = { index ->
                onPostAvatarStyleChange(POST_AVATAR_STYLE_OPTIONS[index])
                showAvatarDialog = false
            },
            onDismiss = { showAvatarDialog = false },
            dialogTestTag = "dialog_post_avatar_style",
        )
    }

    if (showDensityDialog) {
        AppearanceSingleChoiceDialog(
            title = "信息流密度",
            options = DENSITY_MODE_LABELS,
            selectedIndex = densityIndex,
            optionTagPrefix = "dialog_option_density_",
            onSelect = { index ->
                onDensityModeChange(DENSITY_MODE_OPTIONS[index])
                showDensityDialog = false
            },
            onDismiss = { showDensityDialog = false },
            dialogTestTag = "dialog_density_mode",
        )
    }

    if (showIpLocationDialog) {
        AppearanceSingleChoiceDialog(
            title = "IP 属地显示位置",
            options = IP_LOCATION_POSITION_LABELS,
            selectedIndex = ipLocationIndex,
            optionTagPrefix = "dialog_option_ip_location_",
            onSelect = { index ->
                val next = IP_LOCATION_POSITION_OPTIONS[index]
                previewIpLocationPosition = next
                onIpLocationPositionChange(next)
                showIpLocationDialog = false
            },
            onDismiss = { showIpLocationDialog = false },
            dialogTestTag = "dialog_ip_location_position",
        )
    }
}

/** 预览强调色解析：取用户持久化的强调色板 id；未知/空值安全回退默认色板。 */
internal fun appearancePreviewAccentPalette(preferences: RippoPreferencesState): RippoAccentPalette =
    rippoAccentPaletteByName(preferences.themeAccentPalette)

/**
 * 顶部固定实时预览：用与真实信息流同一套 [RippoTheme] 与 [PostCard] 渲染。
 * 先还原系统原始 fontScale 再套 [RippoTheme]，避免预览字号被二次放大。
 */
@Composable
private fun AppearanceLivePreview(
    preferences: RippoPreferencesState,
    ipLocationPosition: IpLocationPosition,
    modifier: Modifier = Modifier,
) {
    val parentDensity = LocalDensity.current
    val systemFontScale = LocalContext.current.resources.configuration.fontScale
    CompositionLocalProvider(
        LocalDensity provides Density(
            density = parentDensity.density,
            fontScale = if (systemFontScale.isFinite() && systemFontScale > 0f) systemFontScale else 1f,
        )
    ) {
        RippoTheme(
            themeMode = preferences.themeMode.toUiThemeMode(),
            densityMode = preferences.densityMode.toUiDensityMode(),
            fontScale = preferences.fontScale,
            lineHeightMultiplier = preferences.lineHeightMultiplier,
            // 与主界面同源：显式透传强调色板，预览不再固定回退成默认蓝。
            accentPalette = appearancePreviewAccentPalette(preferences),
        ) {
            Column(modifier = modifier) {
                PostCard(
                    post = APPEARANCE_PREVIEW_POST,
                    modifier = Modifier.fillMaxWidth(),
                    showAbsoluteTime = preferences.showAbsoluteTime,
                    showSourceTail = preferences.showSourceTail,
                    postCardStyle = preferences.postCardStyle,
                    showPostActionButtons = preferences.showPostActionButtons,
                    showPostFavoriteButton = preferences.showPostFavoriteButton,
                    showPostNameIcons = preferences.showPostNameIcons,
                    postLeftIndent = preferences.postLeftIndent,
                    boldName = preferences.postNameBold,
                    nameFollowsTheme = preferences.postNameFollowsTheme,
                    showRemarkWithName = preferences.showRemarkWithName,
                    cardStyleDivider = preferences.cardStyleDivider,
                    avatarStyle = rippoAvatarStyleFromName(preferences.postAvatarStyle),
                    ipLocationPosition = ipLocationPosition,
                )
            }
        }
    }
}

@Composable
private fun AppearanceSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = tokens.textSecondary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = tokens.cardSurface,
            tonalElevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun AppearanceRowDivider() {
    val tokens = LocalRippoThemeTokens.current
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = tokens.hairline,
    )
}

@Composable
private fun AppearanceSliderRow(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
            color = tokens.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = valueText,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 13.sp,
                fontFeatureSettings = "tnum",
            ),
            color = tokens.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = tokens.accent,
                activeTrackColor = tokens.accent,
                inactiveTrackColor = tokens.surfaceHigh,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AppearanceChoiceRow(
    title: String,
    selectedLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .semantics { role = Role.Button }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = selectedLabel,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = tokens.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = RippoIcons.ChevronRight,
            contentDescription = null,
            tint = tokens.textTertiary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun AppearanceNavRow(
    title: String,
    subtitle: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .semantics { role = Role.Button }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = tokens.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (value.isNotBlank()) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(tokens.surfaceHigh)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        Icon(
            imageVector = RippoIcons.ChevronRight,
            contentDescription = null,
            tint = tokens.textTertiary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun AppearanceToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    switchTestTag: String? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (subtitle.isNullOrBlank()) 56.dp else 60.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = tokens.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = tokens.accent,
                checkedBorderColor = tokens.accent,
                uncheckedThumbColor = tokens.textSecondary,
                uncheckedTrackColor = tokens.surfaceHigh,
                uncheckedBorderColor = tokens.outline,
            ),
            modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier,
        )
    }
}

@Composable
private fun AppearanceSingleChoiceDialog(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    optionTagPrefix: String,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    dialogTestTag: String,
) {
    val tokens = LocalRippoThemeTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.cardSurface,
        titleContentColor = tokens.textPrimary,
        textContentColor = tokens.textPrimary,
        modifier = Modifier.testTag(dialogTestTag),
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = tokens.textPrimary,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, label ->
                    val selected = index == selectedIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(index) }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .testTag("$optionTagPrefix$index"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(
                                selectedColor = tokens.accent,
                                unselectedColor = tokens.textSecondary,
                            ),
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 15.5.sp,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                            ),
                            color = if (selected) tokens.accent else tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = tokens.textSecondary)
            }
        },
    )
}
