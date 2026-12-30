package dev.rippo.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.designsystem.WeiboTimeFormatter
import dev.rippo.app.core.text.DiffKind
import dev.rippo.app.core.text.DiffSegment
import dev.rippo.app.core.text.MyersTextDiff
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.api.PostEditVersion

/**
 * Semantic highlight colors for edit-history additions and removals (Light vs Dark/AMOLED).
 */
data class EditDiffColors(
    val addedBg: Color,
    val addedFg: Color,
    val removedBg: Color,
    val removedFg: Color,
)

fun editDiffColors(isDark: Boolean): EditDiffColors = if (isDark) {
    EditDiffColors(
        addedBg = Color(0xFF183526),
        addedFg = Color(0xFF5CD693),
        removedBg = Color(0xFF3A1D1F),
        removedFg = Color(0xFFFF7A7A),
    )
} else {
    EditDiffColors(
        addedBg = Color(0xFFE3F5EA),
        addedFg = Color(0xFF16794B),
        removedBg = Color(0xFFFDECEC),
        removedFg = Color(0xFFC93B3B),
    )
}

/**
 * Renders [segments] into a styled [AnnotatedString] highlighting additions in soft green
 * and removals in soft red with strikethrough.
 */
fun buildEditDiffAnnotatedString(
    segments: List<DiffSegment>,
    colors: EditDiffColors,
): AnnotatedString = buildAnnotatedString {
    for (segment in segments) {
        if (segment.text.isEmpty()) continue
        val start = length
        append(segment.text)
        when (segment.kind) {
            DiffKind.EQUAL -> Unit
            DiffKind.ADDED -> addStyle(
                style = SpanStyle(
                    color = colors.addedFg,
                    background = colors.addedBg,
                ),
                start = start,
                end = length,
            )
            DiffKind.REMOVED -> addStyle(
                style = SpanStyle(
                    color = colors.removedFg,
                    background = colors.removedBg,
                    textDecoration = TextDecoration.LineThrough,
                ),
                start = start,
                end = length,
            )
        }
    }
}

/**
 * V4 neutral Edit History screen displaying post versions newest-first.
 * Each version `i` is diffed against the immediately older version `i + 1` via [MyersTextDiff].
 */
@Composable
fun EditHistoryScreen(
    versions: List<PostEditVersion>,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    onBack: () -> Unit = {},
    onRetry: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    val diffColors = remember(tokens.isDark) { editDiffColors(tokens.isDark) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.canvas,
        topBar = {
            RippoTopBar(
                title = "编辑记录",
                applyStatusBarInsets = true,
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("edit_history_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                containerColor = tokens.chrome,
                contentColor = tokens.textPrimary,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                isLoading && versions.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .testTag("edit_history_loading"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp,
                            color = tokens.accent,
                        )
                        Text(
                            text = "正在加载编辑记录…",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary,
                        )
                    }
                }

                !errorMessage.isNullOrBlank() && versions.isEmpty() -> {
                    Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp)) {
                        RippoEmptyErrorState(
                            kind = RippoEmptyErrorStateKind.ERROR,
                            title = "编辑记录加载失败",
                            message = errorMessage,
                            onRetryClick = onRetry,
                            modifier = Modifier.testTag("edit_history_error"),
                        )
                    }
                }

                versions.isEmpty() -> {
                    Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp)) {
                        RippoEmptyErrorState(
                            kind = RippoEmptyErrorStateKind.EMPTY,
                            title = "暂无编辑记录",
                            message = "这条微博没有可查看的历史编辑版本（可能未编辑或微博未公开历史记录）。",
                            modifier = Modifier.testTag("edit_history_empty"),
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("edit_history_list"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(
                            items = versions,
                            key = { index, item -> "${item.versionIndex}_${item.createdAt}_$index" },
                        ) { index, version ->
                            val older = versions.getOrNull(index + 1)
                            EditHistoryVersionCard(
                                index = index,
                                totalCount = versions.size,
                                version = version,
                                olderVersion = older,
                                diffColors = diffColors,
                            )
                        }
                        if (versions.size == 1) {
                            item(key = "single_version_notice") {
                                RippoEmptyErrorState(
                                    kind = RippoEmptyErrorStateKind.EMPTY,
                                    title = "暂无更早编辑记录",
                                    message = "当前仅返回 1 个版本，微博可能未公开更早的历史编辑内容。",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp)
                                        .testTag("edit_history_single_version_notice"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditHistoryVersionCard(
    index: Int,
    totalCount: Int,
    version: PostEditVersion,
    olderVersion: PostEditVersion?,
    diffColors: EditDiffColors,
) {
    val tokens = LocalRippoThemeTokens.current
    val isCurrent = index == 0
    val isOriginal = totalCount > 1 && index == totalCount - 1
    val versionLabel = when {
        isCurrent -> "当前版本"
        version.versionIndex > 0 -> "第 ${version.versionIndex} 版"
        else -> "第 ${totalCount - index} 版"
    }
    val secondaryLabel = when {
        isCurrent && version.versionIndex > 0 -> "第 ${version.versionIndex} 版"
        isOriginal -> "原始版本"
        else -> null
    }
    val timestampText = remember(version.createdAt) {
        WeiboTimeFormatter.formatFullTimestamp(version.createdAt).ifBlank { version.createdAt }
    }
    val diffAnnotated = remember(version.text, olderVersion?.text, diffColors) {
        if (olderVersion != null) {
            buildEditDiffAnnotatedString(
                segments = MyersTextDiff.diff(olderVersion.text, version.text),
                colors = diffColors,
            )
        } else {
            null
        }
    }
    val imageDiff = remember(version.imageUrls, olderVersion?.imageUrls) {
        if (olderVersion != null) {
            MyersTextDiff.computeImageDiff(olderVersion.imageUrls, version.imageUrls)
        } else {
            null
        }
    }

    RippoSectionGroup(
        modifier = Modifier.testTag("edit_history_card_$index"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = versionLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isCurrent) tokens.accent else tokens.textPrimary,
                    maxLines = 1,
                )
                if (!secondaryLabel.isNullOrBlank()) {
                    Text(
                        text = secondaryLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(tokens.surfaceHigh)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (timestampText.isNotBlank()) {
                    Text(
                        text = timestampText,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (diffAnnotated != null) {
                Text(
                    text = diffAnnotated,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textPrimary,
                    modifier = Modifier.testTag("edit_history_diff_text_$index"),
                )
            } else {
                Text(
                    text = version.text.ifBlank { "（无文字内容）" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textPrimary,
                    modifier = Modifier.testTag("edit_history_diff_text_$index"),
                )
            }

            val hasImagePills = (imageDiff != null &&
                (imageDiff.addedUrls.isNotEmpty() || imageDiff.removedUrls.isNotEmpty())) ||
                (olderVersion == null && version.imageUrls.isNotEmpty())
            if (hasImagePills) {
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (imageDiff != null) {
                        if (imageDiff.addedUrls.isNotEmpty()) {
                            EditDiffPill(
                                text = "+${imageDiff.addedUrls.size} 张图片",
                                background = diffColors.addedBg,
                                foreground = diffColors.addedFg,
                                tag = "edit_history_image_added_$index",
                            )
                        }
                        if (imageDiff.removedUrls.isNotEmpty()) {
                            EditDiffPill(
                                text = "-${imageDiff.removedUrls.size} 张图片",
                                background = diffColors.removedBg,
                                foreground = diffColors.removedFg,
                                tag = "edit_history_image_removed_$index",
                            )
                        }
                    } else if (version.imageUrls.isNotEmpty()) {
                        EditDiffPill(
                            text = "共 ${version.imageUrls.size} 张图片",
                            background = tokens.surfaceHigh,
                            foreground = tokens.textSecondary,
                            tag = "edit_history_image_total_$index",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditDiffPill(
    text: String,
    background: Color,
    foreground: Color,
    tag: String,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
        color = foreground,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .testTag(tag),
    )
}
