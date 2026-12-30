package dev.rippo.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoTopBar
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.LocalRippoThemeTokens

/**
 * W5C-1：从 ProfileScreen 抽离的「稍后再看」独立页（RippoRoute.ReadLater）。
 * 数据仍来自 profileState.readLaterItems，回调复用 ProfileViewModel 的 removeReadLater / openPostById。
 */
@Composable
fun ReadLaterScreen(
    items: List<ReadLaterItem>,
    onBack: () -> Unit = {},
    onOpenPost: (String) -> Unit = {},
    onRemoveReadLater: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvas)
            .testTag("read_later_screen")
    ) {
        RippoTopBar(
            title = "稍后再看（${items.size}）",
            applyStatusBarInsets = true,
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("read_later_back")
                ) {
                    Icon(RippoIcons.ArrowBack, contentDescription = "返回")
                }
            },
        )
        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("read_later_empty"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "还没有稍后再看的内容",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("read_later_list")
            ) {
                items(items, key = { it.postId }) { item ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenPost(item.postId) }
                            .testTag("read_later_item_${item.postId}")
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.authorName,
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = item.excerpt,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = { onRemoveReadLater(item.postId) },
                            modifier = Modifier.testTag("read_later_remove_${item.postId}")
                        ) {
                            Text("移除")
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp)
                }
            }
        }
    }
}

/**
 * W5C-1：从 ProfileScreen 抽离的「浏览历史」独立页（RippoRoute.BrowseHistory）。
 */
@Composable
fun BrowseHistoryScreen(
    items: List<BrowseHistoryItem>,
    onBack: () -> Unit = {},
    onOpenPost: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val tokens = LocalRippoThemeTokens.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.canvas)
            .testTag("browse_history_screen")
    ) {
        RippoTopBar(
            title = "浏览历史（${items.size}）",
            applyStatusBarInsets = true,
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("browse_history_back")
                ) {
                    Icon(RippoIcons.ArrowBack, contentDescription = "返回")
                }
            },
            actions = {
                TextButton(
                    onClick = onClearHistory,
                    modifier = Modifier.testTag("browse_history_clear")
                ) {
                    Text("清空", style = MaterialTheme.typography.labelMedium)
                }
            },
        )
        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("browse_history_empty"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "还没有浏览历史",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("browse_history_list")
            ) {
                items(items, key = { it.postId }) { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenPost(item.postId) }
                            .testTag("browse_history_item_${item.postId}")
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = item.authorName,
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = item.viewedAtText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = item.excerpt,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp)
                }
            }
        }
    }
}
