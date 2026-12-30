package dev.rippo.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens

/** Standard airy Material / Share settings rhythm (V4 neutral tokens, zero M3 purple). */
internal val SettingsRowMinHeight = 56.dp
internal val SettingsRowSubtitleMinHeight = 60.dp
internal val SettingsRowHorizontalPadding = 16.dp
internal val SettingsRowVerticalPadding = 14.dp
internal val SettingsTitleSubtitleSpacing = 4.dp
internal val SettingsSectionSpacing = 16.dp
internal val SettingsTitleFontSize = 15.5.sp
internal val SettingsTitleLineHeight = 21.sp
internal val SettingsSubtitleFontSize = 13.sp
internal val SettingsSubtitleLineHeight = 18.sp

/**
 * Shared option model for [SettingsSingleChoiceRow] and [SettingsMultiChoiceRow].
 */
data class SettingsChoiceOption<T>(
    val value: T,
    val label: String,
    val subtitle: String? = null,
    val testTag: String? = null,
)

/**
 * Shared scaffold for Settings screens using unified RippoTopBar chrome and V4 canvas color.
 */
@Composable
fun SettingsScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit
) {
    val tokens = LocalRippoThemeTokens.current
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.canvas,
        topBar = {
            RippoTopBar(
                title = title,
                applyStatusBarInsets = true,
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = RippoIcons.ArrowBack,
                            contentDescription = "返回"
                        )
                    }
                }
            )
        },
        content = content
    )
}

@Composable
fun SettingsLazyColumn(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    testTag: String? = "settings_list",
    listContentPadding: PaddingValues = PaddingValues(vertical = 8.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(contentPadding)
            .let { if (testTag != null) it.testTag(testTag) else it },
        contentPadding = listContentPadding,
        verticalArrangement = verticalArrangement,
        content = content
    )
}

/**
 * Airy Material / Share navigation row:
 * - minHeight 56dp (60dp with subtitle)
 * - 16dp horizontal / 14dp vertical padding
 * - 4dp gap between title (15.5sp) and subtitle (13sp, up to 2 lines)
 */
@Composable
fun SettingsNavRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    enabled: Boolean = true,
    showChevron: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val hasSubtitle = !subtitle.isNullOrBlank()
    val minHeight = if (hasSubtitle) SettingsRowSubtitleMinHeight else SettingsRowMinHeight
    val titleColor = if (enabled) tokens.textPrimary else tokens.textTertiary

    var rowModifier = modifier
        .fillMaxWidth()
        .heightIn(min = minHeight)
    if (onClick != null) {
        rowModifier = rowModifier
            .semantics { role = Role.Button }
            .clickable(enabled = enabled, onClick = onClick)
    }
    rowModifier = rowModifier.padding(
        horizontal = SettingsRowHorizontalPadding,
        vertical = SettingsRowVerticalPadding,
    )

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(SettingsTitleSubtitleSpacing),
        ) {
            Text(
                text = title,
                fontSize = SettingsTitleFontSize,
                lineHeight = SettingsTitleLineHeight,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (hasSubtitle) {
                Text(
                    text = subtitle!!,
                    fontSize = SettingsSubtitleFontSize,
                    lineHeight = SettingsSubtitleLineHeight,
                    color = tokens.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                fontSize = SettingsSubtitleFontSize,
                lineHeight = SettingsSubtitleLineHeight,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
 * Airy Material / Share toggle row with explicit V4 Switch colors (zero M3 purple).
 */
@Composable
fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    subtitle: String? = null,
    switchTestTag: String? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val hasSubtitle = !subtitle.isNullOrBlank()
    val minHeight = if (hasSubtitle) SettingsRowSubtitleMinHeight else SettingsRowMinHeight
    val checkedThumb = if (tokens.isDark) Color(0xFF0B1526) else Color.White

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(
                horizontal = SettingsRowHorizontalPadding,
                vertical = SettingsRowVerticalPadding,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(SettingsTitleSubtitleSpacing),
        ) {
            Text(
                text = title,
                fontSize = SettingsTitleFontSize,
                lineHeight = SettingsTitleLineHeight,
                color = if (enabled) tokens.textPrimary else tokens.textTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (hasSubtitle) {
                Text(
                    text = subtitle!!,
                    fontSize = SettingsSubtitleFontSize,
                    lineHeight = SettingsSubtitleLineHeight,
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
            colors = SwitchDefaults.colors(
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
            ),
            modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier,
        )
    }
}

/**
 * Clean single-choice setting row matching Share's airy layout:
 * displays Title + current selected value subtitle (+ subtle chevron).
 * Tapping opens a V4 single-choice [AlertDialog] where ANY option can be chosen in one tap
 * and immediately dismisses.
 */
@Composable
fun <T> SettingsSingleChoiceRow(
    title: String,
    options: List<SettingsChoiceOption<T>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    dialogTitle: String = title,
    dialogDescription: String? = null,
    selectedLabelOverride: String? = null,
    dialogTestTag: String? = null,
    enabled: Boolean = true,
    showChevron: Boolean = true,
) {
    var showDialog by remember { mutableStateOf(false) }
    val selectedOption = options.firstOrNull { it.value == selectedValue }
    val displayValue = selectedLabelOverride?.takeIf { it.isNotBlank() }
        ?: selectedOption?.label
        ?: ""

    SettingsNavRow(
        title = title,
        subtitle = displayValue,
        enabled = enabled,
        showChevron = showChevron,
        onClick = { showDialog = true },
        modifier = modifier,
    )

    if (showDialog) {
        SettingsSingleChoiceDialog(
            title = dialogTitle,
            description = dialogDescription,
            options = options,
            selectedValue = selectedValue,
            dialogTestTag = dialogTestTag,
            onDismiss = { showDialog = false },
            onSelect = { value ->
                showDialog = false
                onSelect(value)
            },
        )
    }
}

/**
 * V4 single-choice popup dialog using [LocalRippoThemeTokens] (zero M3 purple).
 * Selecting any option invokes [onSelect] directly in one tap.
 */
@Composable
fun <T> SettingsSingleChoiceDialog(
    title: String,
    options: List<SettingsChoiceOption<T>>,
    selectedValue: T,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
    description: String? = null,
    dialogTestTag: String? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.cardSurface,
        titleContentColor = tokens.textPrimary,
        textContentColor = tokens.textSecondary,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text(
                text = title,
                fontSize = 17.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                if (!description.isNullOrBlank()) {
                    Text(
                        text = description,
                        fontSize = SettingsSubtitleFontSize,
                        lineHeight = SettingsSubtitleLineHeight,
                        color = tokens.textSecondary,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                options.forEach { option ->
                    val isSelected = option.value == selectedValue
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .let { mod ->
                                if (option.testTag != null) mod.testTag(option.testTag) else mod
                            }
                            .semantics {
                                role = Role.RadioButton
                                selected = isSelected
                            }
                            .clickable { onSelect(option.value) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(
                                selectedColor = tokens.accent,
                                unselectedColor = tokens.textTertiary,
                            ),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = option.label,
                                fontSize = 15.sp,
                                lineHeight = 21.sp,
                                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                color = if (isSelected) tokens.accent else tokens.textPrimary,
                            )
                            if (!option.subtitle.isNullOrBlank()) {
                                Text(
                                    text = option.subtitle,
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    color = tokens.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = tokens.accent)
            }
        },
        modifier = if (dialogTestTag != null) Modifier.testTag(dialogTestTag) else Modifier,
    )
}

/**
 * Clean multi-choice setting row: displays Title + summary subtitle (+ subtle chevron).
 * Tapping opens a V4 checkbox [AlertDialog] where options toggle immediately.
 */
@Composable
fun <T> SettingsMultiChoiceRow(
    title: String,
    options: List<SettingsChoiceOption<T>>,
    selectedValues: Set<T>,
    onToggle: (T) -> Unit,
    modifier: Modifier = Modifier,
    summaryText: String? = null,
    emptySummaryText: String = "未选择",
    dialogTitle: String = title,
    dialogDescription: String? = null,
    dialogTestTag: String? = null,
    enabled: Boolean = true,
) {
    var showDialog by remember { mutableStateOf(false) }
    val resolvedSummary = summaryText ?: options
        .filter { it.value in selectedValues }
        .joinToString("、") { it.label }
        .ifBlank { emptySummaryText }

    SettingsNavRow(
        title = title,
        subtitle = resolvedSummary,
        enabled = enabled,
        showChevron = true,
        onClick = { showDialog = true },
        modifier = modifier,
    )

    if (showDialog) {
        val tokens = LocalRippoThemeTokens.current
        val checkmarkColor = if (tokens.isDark) Color(0xFF0B1526) else Color.White
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = tokens.cardSurface,
            titleContentColor = tokens.textPrimary,
            textContentColor = tokens.textSecondary,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(16.dp),
            title = {
                Text(
                    text = dialogTitle,
                    fontSize = 17.sp,
                    lineHeight = 23.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (!dialogDescription.isNullOrBlank()) {
                        Text(
                            text = dialogDescription,
                            fontSize = SettingsSubtitleFontSize,
                            lineHeight = SettingsSubtitleLineHeight,
                            color = tokens.textSecondary,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    options.forEach { option ->
                        val isSelected = option.value in selectedValues
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .let { mod ->
                                    if (option.testTag != null) mod.testTag(option.testTag) else mod
                                }
                                .semantics {
                                    role = Role.Checkbox
                                    selected = isSelected
                                }
                                .clickable { onToggle(option.value) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = null,
                                colors = CheckboxDefaults.colors(
                                    checkedColor = tokens.accent,
                                    uncheckedColor = tokens.textTertiary,
                                    checkmarkColor = checkmarkColor,
                                ),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = option.label,
                                    fontSize = 15.sp,
                                    lineHeight = 21.sp,
                                    fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                    color = if (isSelected) tokens.accent else tokens.textPrimary,
                                )
                                if (!option.subtitle.isNullOrBlank()) {
                                    Text(
                                        text = option.subtitle,
                                        fontSize = 12.5.sp,
                                        lineHeight = 17.sp,
                                        color = tokens.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("完成", color = tokens.accent)
                }
            },
            modifier = if (dialogTestTag != null) Modifier.testTag(dialogTestTag) else Modifier,
        )
    }
}

@Composable
fun SimpleTextInputDialog(
    title: String,
    label: String,
    placeholder: String,
    confirmText: String = "添加",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    extraContent: @Composable ColumnScope.() -> Unit = {}
) {
    val tokens = LocalRippoThemeTokens.current
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.cardSurface,
        titleContentColor = tokens.textPrimary,
        textContentColor = tokens.textSecondary,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = tokens.textPrimary,
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(label) },
                    placeholder = { Text(placeholder) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_text_input")
                )
                extraContent()
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = input.trim()
                    if (trimmed.isNotEmpty()) {
                        onConfirm(trimmed)
                    }
                },
                enabled = input.trim().isNotEmpty(),
                modifier = Modifier.testTag("dialog_confirm_button")
            ) {
                Text(confirmText, color = tokens.accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = tokens.textSecondary)
            }
        }
    )
}
