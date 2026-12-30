package dev.rippo.app.ui.feed

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.rippo.app.data.repo.FeedRepository
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.ui.viewmodel.FeedUiState

/**
 * W5C-2：「分组 / 好友圈」页顶部的紧凑横向分组胶囊条。
 * 顺序：好友圈 → 已置顶自定义分组 → 特别关注 → 其它自定义分组；「全部关注」不属于该页。
 * 长按自定义分组胶囊可切换置顶状态（若提供 [onTogglePinGroup]）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupCapsuleBar(
    groups: List<FeedGroup>,
    selectedGroupId: String,
    onSelectGroup: (String) -> Unit,
    friendsGroupId: String? = null,
    modifier: Modifier = Modifier,
    pinnedGroupIds: List<String> = emptyList(),
    onTogglePinGroup: ((String) -> Unit)? = null,
) {
    val ordered = remember(groups, friendsGroupId, pinnedGroupIds) {
        orderGroupCapsules(groups, friendsGroupId, pinnedGroupIds)
    }
    if (ordered.isEmpty()) return
    val pinnedSet = remember(pinnedGroupIds) { pinnedGroupIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet() }
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag("groups_capsule_bar"),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(ordered, key = { it.id }) { group ->
            val selected = group.id == selectedGroupId
            val isPinned = group.id in pinnedSet
            val background = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
            val contentColor = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(background)
                    .combinedClickable(
                        role = Role.Button,
                        onClick = { if (!selected) onSelectGroup(group.id) },
                        onLongClick = onTogglePinGroup?.let { toggle ->
                            { toggle(group.id) }
                        },
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("groups_capsule_${group.id}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (isPinned) "★ ${group.title}" else group.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 胶囊排序：好友圈第一 → 已置顶分组（按置顶顺序）→ 特别关注 → 其它自定义分组。 */
internal fun orderGroupCapsules(
    groups: List<FeedGroup>,
    friendsGroupId: String?,
    pinnedGroupIds: List<String> = emptyList(),
): List<FeedGroup> {
    val candidates = groups.filter { it.id != FeedRepository.FOLLOWING_GROUP_ID }
    val friends = candidates.firstOrNull { it.id == friendsGroupId }
        ?: candidates.firstOrNull { it.title.contains(FeedUiState.FRIENDS_GROUP_TITLE) }
    val byId = candidates.associateBy { it.id }
    val pinned = pinnedGroupIds
        .map { it.trim() }
        .filter { it.isNotEmpty() && it != friends?.id }
        .distinct()
        .mapNotNull { byId[it] }
    val pinnedIds = pinned.mapTo(mutableSetOf()) { it.id }
    val special = candidates.filter {
        it.id != friends?.id && it.id !in pinnedIds && it.title.contains("特别关注")
    }
    val rest = candidates.filter {
        it.id != friends?.id && it.id !in pinnedIds && it !in special
    }
    return listOfNotNull(friends) + pinned + special + rest
}
