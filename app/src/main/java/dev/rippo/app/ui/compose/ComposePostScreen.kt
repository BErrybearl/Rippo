package dev.rippo.app.ui.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 发博/编辑模式 */
enum class ComposeMode(val title: String) {
    NEW_POST("发微博"),
    REPOST("转发微博"),
    COMMENT("发表评论")
}

/** 可见范围 */
enum class ComposeVisibility(val label: String) {
    PUBLIC("公开"),
    FRIENDS("好友圈"),
    SELF("仅自己可见")
}

/** 已选待上传图片条目 */
data class ComposeMediaItem(
    val id: String,
    val label: String
)

/** 草稿自动保存载荷 */
data class ComposeDraft(
    val mode: ComposeMode,
    val text: String,
    val visibility: ComposeVisibility,
    val mediaCount: Int,
    /** W5C-1：草稿图片 URI 列表（RoomComposeDraftStore 持久化到 RippoDraft.imageUris）。 */
    val imageUris: List<String> = emptyList()
)

/** 发博页不可变状态 */
data class ComposeUiState(
    val mode: ComposeMode = ComposeMode.NEW_POST,
    val text: String = "",
    val targetPreview: String? = null,
    val selectedMedia: List<ComposeMediaItem> = emptyList(),
    val visibility: ComposeVisibility = ComposeVisibility.PUBLIC,
    val isPublishing: Boolean = false,
    val maxImages: Int = 9,
    /** V5 Wave 6D：转发时同时评论（仅 REPOST 模式展示并生效，默认关）。 */
    val alsoComment: Boolean = false,
    /** V5 Wave 6D：评论时同时转发（仅 COMMENT 模式展示并生效，默认关）。 */
    val alsoRepost: Boolean = false
)

/** 发博页交互回调 */
data class ComposeCallbacks(
    val onBack: () -> Unit = {},
    val onTextChange: (String) -> Unit = {},
    val onAddMediaClick: () -> Unit = {},
    val onRemoveMedia: (String) -> Unit = {},
    val onVisibilityChange: (ComposeVisibility) -> Unit = {},
    val onDraftAutosave: (ComposeDraft) -> Unit = {},
    /** V5 Wave 6D：切换「同时评论」（REPOST）开关。 */
    val onAlsoCommentChange: (Boolean) -> Unit = {},
    /** V5 Wave 6D：切换「同时转发」（COMMENT）开关。 */
    val onAlsoRepostChange: (Boolean) -> Unit = {},
    val onPublish: (text: String, visibility: ComposeVisibility) -> Unit = { _, _ -> }
)

private val QUICK_EMOJIS = listOf("[微笑]", "[赞]", "[心]", "[吃瓜]", "[doge]")

/**
 * 轻量发博/转发/评论编辑页：正文编辑 + 多图条 + @/#/表情工具栏 + 可见范围 + 草稿自动保存。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposePostScreen(
    state: ComposeUiState,
    callbacks: ComposeCallbacks = ComposeCallbacks(),
    modifier: Modifier = Modifier,
    /** 发布失败原因（来自 ComposeViewModel.submitStatus）；非空时在编辑区明确展示。 */
    submitErrorMessage: String? = null
) {
    var showEmojiBar by rememberSaveable { mutableStateOf(false) }
    var showVisibilityMenu by rememberSaveable { mutableStateOf(false) }
    val latestState by rememberUpdatedState(state)
    val latestCallbacks by rememberUpdatedState(callbacks)
    val mediaSnapshot = state.selectedMedia.toList()
    var lastObservedMedia by remember { mutableStateOf(mediaSnapshot) }

    val emitDraftAutosave: (String, ComposeVisibility, Int) -> Unit = { text, visibility, mediaCount ->
        latestCallbacks.onDraftAutosave(
            ComposeDraft(
                mode = latestState.mode,
                text = text,
                visibility = visibility,
                mediaCount = mediaCount,
                imageUris = latestState.selectedMedia.map { it.id }
            )
        )
    }

    LaunchedEffect(mediaSnapshot) {
        if (mediaSnapshot != lastObservedMedia) {
            lastObservedMedia = mediaSnapshot
            emitDraftAutosave(
                latestState.text,
                latestState.visibility,
                mediaSnapshot.size
            )
        }
    }

    val updateTextAndAutosave: (String) -> Unit = { updated ->
        callbacks.onTextChange(updated)
        emitDraftAutosave(updated, state.visibility, state.selectedMedia.size)
    }
    // 勾选双发时正文必填：即使尚未输入正文也允许点击发布，由 ViewModel 给出明确的专属失败提示。
    val dualPostNeedsText =
        (state.mode == ComposeMode.REPOST && state.alsoComment) ||
            (state.mode == ComposeMode.COMMENT && state.alsoRepost)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(state.mode.title, style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(
                        onClick = callbacks.onBack,
                        modifier = Modifier.testTag("compose_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { callbacks.onPublish(state.text, state.visibility) },
                        enabled = !state.isPublishing &&
                            (
                                state.text.isNotBlank() ||
                                    state.selectedMedia.isNotEmpty() ||
                                    dualPostNeedsText
                                ),
                        modifier = Modifier.testTag("compose_publish_button")
                    ) {
                        Text(if (state.isPublishing) "发送中" else "发布")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 2.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (showEmojiBar) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("compose_emoji_strip")
                        ) {
                            QUICK_EMOJIS.forEach { emoji ->
                                FilterChip(
                                    selected = false,
                                    onClick = { updateTextAndAutosave(state.text + emoji) },
                                    label = { Text(emoji, style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp)
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { updateTextAndAutosave("${state.text}@") },
                                modifier = Modifier.testTag("compose_toolbar_mention")
                            ) {
                                Text("@")
                            }
                            TextButton(
                                onClick = { updateTextAndAutosave("${state.text}#话题#") },
                                modifier = Modifier.testTag("compose_toolbar_topic")
                            ) {
                                Text("#")
                            }
                            TextButton(
                                onClick = { showEmojiBar = !showEmojiBar },
                                modifier = Modifier.testTag("compose_toolbar_emoji")
                            ) {
                                Text("表情")
                            }
                        }

                        Box {
                            OutlinedButton(
                                onClick = { showVisibilityMenu = true },
                                modifier = Modifier.testTag("compose_visibility_button")
                            ) {
                                Text(state.visibility.label, style = MaterialTheme.typography.labelMedium)
                            }
                            DropdownMenu(
                                expanded = showVisibilityMenu,
                                onDismissRequest = { showVisibilityMenu = false }
                            ) {
                                ComposeVisibility.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label) },
                                        modifier = Modifier.testTag("compose_visibility_${option.name}"),
                                        onClick = {
                                            showVisibilityMenu = false
                                            callbacks.onVisibilityChange(option)
                                            emitDraftAutosave(
                                                state.text,
                                                option,
                                                state.selectedMedia.size
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(14.dp)
        ) {
            state.targetPreview?.takeIf { it.isNotBlank() }?.let { preview ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .testTag("compose_target_preview")
                ) {
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            OutlinedTextField(
                value = state.text,
                onValueChange = updateTextAndAutosave,
                placeholder = { Text("分享新鲜事...") },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("compose_editor_input")
            )

            Spacer(modifier = Modifier.height(6.dp))
            when (state.mode) {
                ComposeMode.REPOST -> ComposeDualPostToggle(
                    label = "同时评论",
                    checked = state.alsoComment,
                    enabled = !state.isPublishing,
                    onCheckedChange = callbacks.onAlsoCommentChange,
                    modifier = Modifier.testTag("compose_also_comment"),
                )
                ComposeMode.COMMENT -> ComposeDualPostToggle(
                    label = "同时转发",
                    checked = state.alsoRepost,
                    enabled = !state.isPublishing,
                    onCheckedChange = callbacks.onAlsoRepostChange,
                    modifier = Modifier.testTag("compose_also_repost"),
                )
                ComposeMode.NEW_POST -> Unit
            }
            submitErrorMessage?.takeIf { it.isNotBlank() }?.let { message ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("compose_submit_error"),
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "已自动存草稿",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${state.text.length} 字",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("compose_char_count")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("compose_media_strip")
            ) {
                state.selectedMedia.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .size(68.dp)
                            .testTag("compose_media_item_${item.id}")
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(4.dp)
                            )
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "移除图片",
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(20.dp)
                                    .padding(2.dp)
                                    .clickable { callbacks.onRemoveMedia(item.id) }
                                    .testTag("compose_media_remove_${item.id}")
                            )
                        }
                    }
                }

                if (state.selectedMedia.size < state.maxImages) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .size(68.dp)
                            .clickable(onClick = callbacks.onAddMediaClick)
                            .testTag("compose_add_media_button")
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "添加图片")
                            Text(
                                text = "${state.selectedMedia.size}/${state.maxImages}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.width(4.dp))
        }
    }
}

/** V5 Wave 6D：转发「同时评论」/ 评论「同时转发」开关行。 */
@Composable
private fun ComposeDualPostToggle(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
        )
    }
}
