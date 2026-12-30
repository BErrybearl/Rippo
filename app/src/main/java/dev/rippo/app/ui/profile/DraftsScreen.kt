package dev.rippo.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.repo.RippoDraft
import dev.rippo.app.data.repo.RoomDraftStore
import dev.rippo.app.ui.viewmodel.DraftsUiState
import dev.rippo.app.ui.viewmodel.DraftsViewModel
import dev.rippo.app.ui.viewmodel.RoomDraftsDataSource
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 草稿模式中文标签。 */
fun draftModeLabel(mode: DraftMode): String = when (mode) {
    DraftMode.POST -> "发博"
    DraftMode.REPOST -> "转发"
    DraftMode.COMMENT -> "评论"
}

/** 草稿更新时间（本地时区，精确到分钟）。 */
fun formatDraftUpdatedAt(updatedAtMillis: Long): String {
    if (updatedAtMillis <= 0L) return ""
    return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(updatedAtMillis))
}

/** 草稿箱回调集合。 */
data class DraftsCallbacks(
    val onBack: () -> Unit = {},
    val onContinueDraft: (RippoDraft) -> Unit = {},
    val onDeleteDraft: (Long) -> Unit = {},
    val onClearDrafts: () -> Unit = {},
    val onDismissActionError: () -> Unit = {},
    val onRetry: () -> Unit = {},
)

/**
 * 草稿箱入口：按当前账号 [accountUid] 观察 [RoomDraftStore]；点击条目以完整 [RippoDraft]
 * 回调继续编辑，单条删除/清空只影响当前账号。
 */
@Composable
fun DraftsRoute(
    accountUid: String,
    draftStore: RoomDraftStore?,
    onBack: () -> Unit,
    onContinueDraft: (RippoDraft) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val viewModel = remember(accountUid, draftStore, scope) {
        DraftsViewModel(
            accountUid = accountUid,
            dataSource = draftStore?.let(::RoomDraftsDataSource),
            coroutineScope = scope,
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    DraftsScreen(
        state = state,
        callbacks = DraftsCallbacks(
            onBack = onBack,
            onContinueDraft = onContinueDraft,
            onDeleteDraft = viewModel::deleteDraft,
            onClearDrafts = viewModel::clearDrafts,
            onDismissActionError = viewModel::dismissActionError,
            onRetry = viewModel::retry,
        ),
    )
}

/** 草稿箱纯界面入口：加载/空/错态与草稿列表展示，便于测试与预览。 */
@Composable
fun DraftsScreen(
    state: DraftsUiState,
    callbacks: DraftsCallbacks = DraftsCallbacks(),
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = tokens.canvas,
        topBar = {
            RippoTopBar(
                title = "草稿箱（${state.drafts.size}）",
                applyStatusBarInsets = true,
                navigationIcon = {
                    IconButton(
                        onClick = callbacks.onBack,
                        modifier = Modifier.testTag("drafts_back"),
                    ) {
                        Icon(RippoIcons.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(
                        onClick = callbacks.onClearDrafts,
                        enabled = state.drafts.isNotEmpty() && !state.isClearing,
                        modifier = Modifier.testTag("drafts_clear_all"),
                    ) {
                        Text(
                            text = if (state.isClearing) "清空中…" else "清空",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                },
                containerColor = tokens.cardSurface,
                contentColor = tokens.textPrimary,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            state.actionError?.let { message ->
                DraftsBanner(
                    text = message,
                    onDismiss = callbacks.onDismissActionError,
                )
            }
            when {
                state.isLoading && state.drafts.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("drafts_loading"),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = tokens.accent)
                    }
                }

                state.errorMessage != null && state.drafts.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        RippoEmptyErrorState(
                            kind = RippoEmptyErrorStateKind.ERROR,
                            title = "草稿加载失败",
                            message = state.errorMessage.orEmpty(),
                            onRetryClick = callbacks.onRetry,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("drafts_error"),
                        )
                    }
                }

                state.drafts.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        RippoEmptyErrorState(
                            kind = RippoEmptyErrorStateKind.EMPTY,
                            title = "还没有草稿",
                            message = "发博、转发或评论的草稿会保存在这里。",
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("drafts_empty"),
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("drafts_list"),
                    ) {
                        items(state.drafts, key = { it.id }) { draft ->
                            DraftRow(
                                draft = draft,
                                deleting = draft.id in state.deletingIds,
                                onContinue = { callbacks.onContinueDraft(draft) },
                                onDelete = { callbacks.onDeleteDraft(draft.id) },
                            )
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = tokens.hairline,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftRow(
    draft: RippoDraft,
    deleting: Boolean,
    onContinue: () -> Unit,
    onDelete: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onContinue)
            .testTag("draft_item_${draft.id}")
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = draftModeLabel(draft.mode),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(tokens.accentSoft)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("draft_mode_${draft.id}"),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = formatDraftUpdatedAt(draft.updatedAtMillis),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary,
                modifier = Modifier
                    .weight(1f)
                    .testTag("draft_time_${draft.id}"),
            )
            TextButton(
                onClick = onDelete,
                enabled = !deleting,
                modifier = Modifier.testTag("draft_delete_${draft.id}"),
            ) {
                Text(
                    text = if (deleting) "删除中…" else "删除",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Text(
            text = draft.text.ifBlank { "（无正文）" },
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(top = 4.dp)
                .testTag("draft_text_${draft.id}"),
        )
        if (draft.imageUris.isNotEmpty()) {
            Text(
                text = "图片 ${draft.imageUris.size} 张",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.textSecondary,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .testTag("draft_images_${draft.id}"),
            )
        }
    }
}

@Composable
private fun DraftsBanner(
    text: String,
    onDismiss: () -> Unit,
) {
    val tokens = LocalRippoThemeTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.accentSoft)
            .testTag("drafts_action_error")
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.textPrimary,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.testTag("drafts_action_error_action"),
        ) {
            Text(
                text = "知道了",
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}
