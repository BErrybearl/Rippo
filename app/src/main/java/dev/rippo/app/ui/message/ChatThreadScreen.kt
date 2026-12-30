package dev.rippo.app.ui.message

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rippo.app.core.designsystem.RippoEmptyErrorState
import dev.rippo.app.core.designsystem.RippoEmptyErrorStateKind
import dev.rippo.app.core.designsystem.RippoOnlineErrorState
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.designsystem.WeiboTimeFormatter
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.RippoResolvedTheme
import dev.rippo.app.core.theme.LocalRippoDensity
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.data.api.ChatMessage
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.ui.viewmodel.ChatThreadDataSource
import dev.rippo.app.ui.viewmodel.ChatThreadLoadState
import dev.rippo.app.ui.viewmodel.ChatThreadUiState
import dev.rippo.app.ui.viewmodel.ChatThreadViewModel
import dev.rippo.app.ui.viewmodel.WeiboChatThreadDataSource

/**
 * 私信会话页入口（供 RippoNavGraph 路由直接调用）。
 * [actionApi] 为 null（无容器）时展示可重试错误态而不是崩溃。
 */
@Composable
fun ChatThreadRoute(
    peerUid: String,
    peerName: String,
    actionApi: WeiboActionApi?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** §W5E-3「私信回车发送消息」：由 RippoNavGraph 从 preferences.state.directMessageEnterToSend 传入。 */
    enterToSendEnabled: Boolean = false,
    isGroup: Boolean = false,
    myUidProvider: () -> String? = { null },
) {
    val scope = rememberCoroutineScope()
    val viewModel = remember(peerUid, peerName, actionApi, scope, isGroup) {
        val ds: ChatThreadDataSource? = actionApi?.let {
            WeiboChatThreadDataSource(actionApi = it, myUidProvider = myUidProvider)
        }
        ChatThreadViewModel(
            peerUid = peerUid,
            dataSource = ds,
            coroutineScope = scope,
            peerName = peerName,
            isGroup = isGroup,
        )
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ChatThreadScreen(
        state = state,
        onInputChange = viewModel::onInputChange,
        onSendClick = viewModel::send,
        onRetryClick = viewModel::refresh,
        onBack = onBack,
        modifier = modifier,
        enterToSendEnabled = enterToSendEnabled,
    )
}

@Composable
fun ChatThreadScreen(
    state: ChatThreadUiState,
    onInputChange: (String) -> Unit,
    onSendClick: () -> Unit,
    onRetryClick: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** §W5E-3「私信回车发送消息」：true 时 IME 回车键变为「发送」并触发 onSendClick。 */
    enterToSendEnabled: Boolean = false,
) {
    val tokens = LocalRippoThemeTokens.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvas)
            .testTag("chat_thread_screen"),
    ) {
        RippoTopBar(
            title = state.peerName.ifBlank { "私信" },
            applyStatusBarInsets = true,
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("chat_thread_back"),
                ) {
                    Icon(
                        imageVector = RippoIcons.ArrowBack,
                        contentDescription = "返回",
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = onRetryClick,
                    enabled = !state.isLoading,
                    modifier = Modifier.testTag("chat_thread_refresh"),
                ) {
                    Icon(
                        imageVector = RippoIcons.Refresh,
                        contentDescription = "刷新",
                    )
                }
            },
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.isLoading && state.messages.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("chat_thread_loading"),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(color = tokens.accent)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = if (state.isGroup) "加载群消息中…" else "加载私信中…",
                            color = tokens.textSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                state.loadFailureKind != null && state.messages.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        RippoOnlineErrorState(
                            failureKind = state.loadFailureKind,
                            onRetryClick = onRetryClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag("chat_thread_error"),
                        )
                    }
                }

                state.messages.isEmpty() && state.loadState == ChatThreadLoadState.EMPTY -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        RippoEmptyErrorState(
                            kind = RippoEmptyErrorStateKind.EMPTY,
                            title = if (state.isGroup) "暂无群消息" else "暂无私信消息",
                            message = if (state.isGroup) "发送第一条消息，参与群聊讨论。" else "发送第一条消息，开启和对方的对话。",
                            onRetryClick = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag("chat_thread_empty"),
                        )
                    }
                }

                else -> {
                    val listState = rememberLazyListState()
                    LaunchedEffect(state.messages.size) {
                        if (state.messages.isNotEmpty()) {
                            listState.scrollToItem(state.messages.lastIndex)
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("chat_thread_list"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(
                            items = state.messages,
                            key = { index, item -> "chat_item_${index}_${item.id}" },
                        ) { _, message ->
                            ChatMessageBubble(message = message, isGroup = state.isGroup)
                        }
                    }
                }
            }
        }

        // 顶部 0.5dp 细线与 Surface 底色延伸至手势区/键盘下方，内边距由内部 Column 消费 insets。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(LocalRippoDensity.current.hairlineThickness)
                .background(tokens.hairline),
        )
        Surface(
            color = tokens.cardSurface,
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_thread_input_bar"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .testTag("chat_thread_input_content"),
            ) {
                if (!state.sendErrorMessage.isNullOrBlank()) {
                    Text(
                        text = state.sendErrorMessage,
                        color = tokens.likeActiveText,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .testTag("chat_thread_send_error"),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BasicTextField(
                        value = state.input,
                        onValueChange = onInputChange,
                        textStyle = TextStyle(
                            color = tokens.textPrimary,
                            fontSize = 15.sp,
                        ),
                        cursorBrush = SolidColor(tokens.accent),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(
                            imeAction = if (enterToSendEnabled) ImeAction.Send else ImeAction.Default,
                        ),
                        keyboardActions = KeyboardActions(
                            onSend = { onSendClick() },
                        ),
                        modifier = Modifier
                            .testTag("chat_thread_input")
                            .weight(1f)
                            .background(tokens.repostBlockBg, RoundedCornerShape(20.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        decorationBox = { innerTextField ->
                            Box {
                                if (state.input.isEmpty()) {
                                    Text(
                                        text = if (state.isGroup) "发送群消息…" else "发送私信…",
                                        color = tokens.textTertiary,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                innerTextField()
                            }
                        },
                    )
                    Button(
                        onClick = onSendClick,
                        enabled = !state.isSending && state.input.isNotBlank(),
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.accent,
                            contentColor = Color.White,
                            disabledContainerColor = tokens.accentSoft,
                            disabledContentColor = tokens.textSecondary,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("chat_thread_send"),
                    ) {
                        Text(text = if (state.isSending) "发送中" else "发送")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(message: ChatMessage, isGroup: Boolean = false) {
    val tokens = LocalRippoThemeTokens.current
    val senderLabel = message.senderName.ifBlank { message.sender?.screenName.orEmpty() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_bubble_row_${message.id}"),
        horizontalArrangement = if (message.fromMe) Arrangement.End else Arrangement.Start,
    ) {
        Column(horizontalAlignment = if (message.fromMe) Alignment.End else Alignment.Start) {
            if (isGroup && !message.fromMe && senderLabel.isNotBlank()) {
                Text(
                    text = senderLabel,
                    color = tokens.textSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(start = 4.dp, bottom = 2.dp)
                        .testTag("chat_sender_${message.id}"),
                )
            }
            val bubbleColor = when {
                message.fromMe -> tokens.accentSoft
                tokens.resolvedTheme == RippoResolvedTheme.AMOLED ->
                    MaterialTheme.colorScheme.surfaceContainerHigh
                else -> tokens.cardSurface
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = bubbleColor,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .widthIn(max = 280.dp)
                    .testTag("chat_bubble_${message.id}"),
            ) {
                Text(
                    text = message.text,
                    color = tokens.textPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("chat_text_${message.id}"),
                )
            }
            if (message.createdAt.isNotBlank()) {
                Text(
                    text = WeiboTimeFormatter.format(message.createdAt),
                    color = tokens.textTertiary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}
