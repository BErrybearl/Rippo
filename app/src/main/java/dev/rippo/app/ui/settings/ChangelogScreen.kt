package dev.rippo.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.rippo.app.BuildConfig
import dev.rippo.app.core.theme.LocalRippoThemeTokens

/** 「历史版本」（更新日志）单条。纯本地静态数据，不联网。 */
data class ChangelogEntry(
    val version: String,
    val date: String,
    val title: String,
    val highlights: List<String>,
)

/** Rippo 本地更新日志（「关于与分享 → 历史版本」）。 */
val RIPPO_CHANGELOG: List<ChangelogEntry> = listOf(
    ChangelogEntry(
        version = "0.0.2",
        date = "2026-12-31",
        title = "体验精修、设置瘦身与架构升级",
        highlights = listOf(
            "修复首页及底部栏回顶/顶刷、时间流顶部刷新防回弹与退出博主博文防闪加载页",
            "修复顶栏箭头漂移、头像刷新闪首字占位、白图内描边、FAB 滚隐与抽屉排序",
            "设置中心瘦身重组与样式统一、重绘图标与实心底栏、访客头像与骨架屏升级",
            "凭据内存缓存、收藏/点赞/通知接口容错与标准生命周期/模块化架构升级",
        ),
    ),
    ChangelogEntry(
        version = "0.0.1",
        date = "2026-12-30",
        title = "Rippo 首次发布",
        highlights = listOf(
            "关注流、详情页、发现页、消息页与个人主页基础体验",
            "夜间模式与 AMOLED 纯黑、主题强调色、密度与单手握持设置",
            "高清多码率视频播放、原图与实况图保存、内置浏览器与本地草稿收藏",
        ),
    ),
)

/**
 * 「历史版本」页：本地更新日志列表，当前版本带「当前版本」徽标。
 * 接线：在「关于与分享」页加一行入口并新增对应 RippoRoute。
 */
@Composable
fun ChangelogScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    entries: List<ChangelogEntry> = RIPPO_CHANGELOG,
    currentVersion: String = BuildConfig.VERSION_NAME,
) {
    SettingsScaffold(
        title = "历史版本",
        onBack = onBack,
        modifier = modifier.testTag("changelog_screen"),
    ) { padding ->
        SettingsLazyColumn(contentPadding = padding, testTag = "changelog_list") {
            item(key = "changelog_header") {
                Text(
                    text = "Rippo 更新日志 · 仅本地记录，不联网",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalRippoThemeTokens.current.textSecondary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(entries, key = { it.version }) { entry ->
                ChangelogEntryCard(entry = entry, isCurrent = entry.version == currentVersion)
            }
        }
    }
}

@Composable
private fun ChangelogEntryCard(entry: ChangelogEntry, isCurrent: Boolean) {
    val tokens = LocalRippoThemeTokens.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = tokens.cardSurface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("changelog_entry_${entry.version}"),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "v${entry.version}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                    modifier = Modifier.testTag("changelog_version_${entry.version}"),
                )
                if (isCurrent) {
                    Text(
                        text = "当前版本",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.accent,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .testTag("changelog_current_badge"),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = entry.date,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textSecondary,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textPrimary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            entry.highlights.forEach { line ->
                Text(
                    text = "· $line",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                )
            }
        }
    }
}
