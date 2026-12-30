package dev.rippo.app.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.designsystem.RippoNavRow
import dev.rippo.app.core.designsystem.RippoSectionDivider
import dev.rippo.app.core.designsystem.RippoSectionGroup
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.theme.RippoAccentPalette
import dev.rippo.app.core.theme.v4AccentDisplayName
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.ThemeMode
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Share 式设置分组（账号与常规 / 显示与习惯 / 过滤与关于）的 9 个入口。
 * [description] 仅保留数据用途（供搜索/无障碍等），设置首页不再逐行显示说明废话。
 */
enum class SettingsCategory(
    val title: String,
    val description: String
) {
    ACCOUNT(
        title = "账号与安全",
        description = "当前账号状态校验、退出、重授权、移除与多账号管理（与侧边栏同源）"
    ),
    APPEARANCE(
        title = "微博样式",
        description = "字体大小、行距、紧凑密度、时间与来源显示，顶部实时 PostCard 样张预览"
    ),
    NAVIGATION(
        title = "布局样式",
        description = "底部导航显示、默认启动页、双击首页刷新与顶栏自动收起"
    ),
    FILTER(
        title = "内容过滤与屏蔽",
        description = "纯净总开关、关键词/用户/话题/小尾巴四维屏蔽及 JSON 导入导出"
    ),
    MEDIA(
        title = "流量与媒体",
        description = "无水印保存原图、实况图自动播放、视频默认清晰度与倍速记忆"
    ),
    DATA_CACHE(
        title = "数据与缓存",
        description = "浏览历史保留天数、稍后再看管理与图片视频缓存一键清理"
    ),
    ABOUT(
        title = "关于与分享",
        description = "版本号、开源许可致谢与自动脱敏的诊断日志导出"
    ),
    BASIC(
        title = "基本设置",
        description = "二级页面滑动后退方向、防止重复保存图片、看图点击/拖拽返回与清除图片缓存"
    ),
    READING(
        title = "阅读习惯",
        description = "默认夜间主题、夜间模式跟随系统、图片夜间适配、长按点赞、自动刷新与评论楼中楼"
    )
}

/**
 * Share 式 3 个分组：账号与常规 / 显示与习惯 / 过滤与关于。
 */
private class SettingsGroup(val title: String, val categories: List<SettingsCategory>)

private val SETTINGS_GROUPS = listOf(
    SettingsGroup(
        title = "账号与常规",
        categories = listOf(
            SettingsCategory.ACCOUNT,
            SettingsCategory.BASIC,
            SettingsCategory.MEDIA,
        ),
    ),
    SettingsGroup(
        title = "显示与习惯",
        categories = listOf(
            SettingsCategory.READING,
            SettingsCategory.APPEARANCE,
            SettingsCategory.NAVIGATION,
        ),
    ),
    SettingsGroup(
        title = "过滤与关于",
        categories = listOf(
            SettingsCategory.FILTER,
            SettingsCategory.DATA_CACHE,
            SettingsCategory.ABOUT,
        ),
    ),
)

@Composable
fun SettingsHomeScreen(
    onBack: () -> Unit,
    onSelectCategory: (SettingsCategory) -> Unit,
    modifier: Modifier = Modifier,
    accountSummary: String = "未登录",
    filterSummary: String = "未配置屏蔽规则",
    cacheSizeText: String = "0 MB",
    preferences: RippoPreferencesState? = null,
    versionName: String = "v0.1.0",
    onOpenThemeStyle: () -> Unit = {},
) {
    SettingsScaffold(
        title = "设置",
        onBack = onBack,
        modifier = modifier
    ) { padding ->
        SettingsLazyColumn(
            contentPadding = padding,
            testTag = "settings_home_list"
        ) {
            SETTINGS_GROUPS.forEach { group ->
                item(key = "settings_group_${group.title}") {
                    RippoSectionGroup(
                        title = group.title,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        group.categories.forEachIndexed { index, category ->
                            if (index > 0) {
                                RippoSectionDivider()
                            }
                            RippoNavRow(
                                title = category.title,
                                icon = settingsCategoryIcon(category),
                                value = settingsCategoryBadge(
                                    category = category,
                                    preferences = preferences,
                                    accountSummary = accountSummary,
                                    filterSummary = filterSummary,
                                    cacheSizeText = cacheSizeText,
                                    versionName = versionName,
                                ),
                                onClick = { onSelectCategory(category) },
                                modifier = Modifier.testTag("settings_category_${category.name}"),
                            )
                            if (category == SettingsCategory.APPEARANCE) {
                                RippoSectionDivider()
                                val themeLabel = when (preferences?.themeMode) {
                                    ThemeMode.LIGHT -> "浅色"
                                    ThemeMode.DARK -> "深色"
                                    ThemeMode.AMOLED_BLACK -> "纯黑"
                                    ThemeMode.SYSTEM, null -> "跟随系统"
                                }
                                val paletteLabel = if (preferences == null) {
                                    v4AccentDisplayName(RippoAccentPalette.DEFAULT)
                                } else {
                                    v4AccentDisplayName(
                                        RippoAccentPalette.entries.firstOrNull {
                                            it.id == preferences.themeAccentPalette
                                        } ?: RippoAccentPalette.DEFAULT,
                                    )
                                }
                                RippoNavRow(
                                    title = "外观与黑白主题",
                                    icon = RippoIcons.ThemeMoon,
                                    value = "$themeLabel · $paletteLabel",
                                    onClick = onOpenThemeStyle,
                                    modifier = Modifier.testTag("settings_row_theme_style"),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun settingsCategoryIcon(category: SettingsCategory): ImageVector = when (category) {
    SettingsCategory.ACCOUNT -> RippoIcons.AccountSwitch
    SettingsCategory.BASIC -> RippoIcons.Settings
    SettingsCategory.APPEARANCE -> RippoIcons.ThemeSun
    SettingsCategory.NAVIGATION -> RippoIcons.Home
    SettingsCategory.FILTER -> RippoIcons.FilterOff
    SettingsCategory.MEDIA -> RippoIcons.Play
    SettingsCategory.DATA_CACHE -> RippoIcons.History
    SettingsCategory.ABOUT -> RippoIcons.Info
    SettingsCategory.READING -> RippoIcons.BookmarkOutline
}

/** 右侧实时状态值徽标：一律短文本，随 [preferences] 变化即时更新。 */
private fun settingsCategoryBadge(
    category: SettingsCategory,
    preferences: RippoPreferencesState?,
    accountSummary: String,
    filterSummary: String,
    cacheSizeText: String,
    versionName: String,
): String = when (category) {
    SettingsCategory.ACCOUNT -> shortAccountState(accountSummary)
    SettingsCategory.BASIC -> if (preferences == null) {
        "左右"
    } else {
        when {
            !preferences.predictiveBackEnabled -> "禁用"
            preferences.predictiveBackDirection == "BOTH" -> "左右"
            else -> "向右"
        }
    }
    SettingsCategory.APPEARANCE -> if (preferences == null) {
        "紧凑"
    } else {
        val density = when (preferences.densityMode) {
            DensityMode.COMPACT -> "紧凑"
            DensityMode.STANDARD -> "标准"
            DensityMode.COMFORTABLE -> "舒适"
        }
        val pct = (preferences.fontScale * 100f).roundToInt()
        "$density · $pct%"
    }
    SettingsCategory.NAVIGATION -> if (preferences == null) {
        "3 标签"
    } else {
        val bar = if (preferences.bottomBarIconOnly) "仅图标" else "图文"
        "${preferences.visibleTabs.size} 标签 · $bar"
    }
    SettingsCategory.FILTER -> shortFilterRuleBadge(filterSummary)
    SettingsCategory.MEDIA -> if (preferences == null) {
        "原图 · 实况"
    } else {
        val original = if (preferences.unwatermarkedOriginalSave) "原图" else "压缩图"
        val live = if (preferences.autoPlayLivePhoto) "实况" else "静态"
        val speed = String.format(Locale.US, "%.1fx", preferences.defaultVideoSpeed)
        "$original · $live · $speed"
    }
    SettingsCategory.DATA_CACHE -> "缓存 $cacheSizeText"
    SettingsCategory.ABOUT -> versionName
    SettingsCategory.READING -> "阅读 · 视频 · 互动"
}

/**
 * 账号徽标只展示登录态（已登录 / 未登录），即使调用方传入带加密细节的长摘要
 * 也不会把工程术语挤进 52dp 行为徽标。
 */
private fun shortAccountState(accountSummary: String): String {
    val summary = accountSummary.trim()
    return when {
        summary.isEmpty() -> "未登录"
        summary.contains("未登录") -> "未登录"
        summary.contains("已登录") -> "已登录"
        else -> summary
    }
}

/**
 * 内容过滤与屏蔽右侧徽标统一精简为 `${ruleCount} 条规则`：
 * 从调用方摘要（如「已配置 12 条屏蔽规则」）提取规则条数；无数字摘要按 0 条处理。
 * 短徽标不挤压左侧 7 字标题（360dp 窄屏单行不折行）。
 */
internal fun shortFilterRuleBadge(filterSummary: String): String {
    val count = FILTER_RULE_COUNT_REGEX.find(filterSummary)?.value?.toIntOrNull()
    return "${count ?: 0} 条规则"
}

private val FILTER_RULE_COUNT_REGEX = Regex("""\d+""")
