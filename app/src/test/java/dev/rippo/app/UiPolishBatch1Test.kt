package dev.rippo.app

import androidx.compose.material3.SwitchColors
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.LocalRippoThemeTokens
import dev.rippo.app.core.theme.RippoAccentPalette
import dev.rippo.app.core.theme.RippoDarkThemeTokens
import dev.rippo.app.core.theme.RippoLightThemeTokens
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.core.theme.RippoThemeTokens
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoPreferencesState
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.detail.PostDetailCallbacks
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import dev.rippo.app.ui.discover.DiscoverCallbacks
import dev.rippo.app.ui.discover.DiscoverScreen
import dev.rippo.app.ui.discover.DiscoverUiState
import dev.rippo.app.ui.discover.HotSearchItem
import dev.rippo.app.ui.discover.SuperTopicItem
import dev.rippo.app.ui.navigation.DrawerMenuEntry
import dev.rippo.app.ui.navigation.MainDrawerCallbacks
import dev.rippo.app.ui.navigation.MainDrawerContent
import dev.rippo.app.ui.navigation.MainDrawerUiState
import dev.rippo.app.ui.navigation.drawerMenuEntriesInOrder
import dev.rippo.app.ui.navigation.drawerNightSwitchColors
import dev.rippo.app.ui.navigation.moveDrawerMenuEntryById
import dev.rippo.app.ui.navigation.normalizeDrawerMenuOrder
import dev.rippo.app.ui.navigation.visibleDrawerMenuEntries
import dev.rippo.app.ui.settings.AppearanceSettingsScreen
import dev.rippo.app.ui.settings.appearancePreviewAccentPalette
import dev.rippo.app.ui.viewmodel.DiscoverDataSource
import dev.rippo.app.ui.viewmodel.DiscoverViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 第 1 轮 Wave 1A · R1-3 精修回归：
 * 1) 抽屉缺失的新菜单项必须插入底部系统组之前，系统组前有分割线，夜间 Switch 跟随 V4 强调色；
 * 2) 外观实时预览透传用户强调色板，不再固定回退默认蓝；
 * 3) 发现页默认隐藏推广热搜，但保留可恢复显示的入口与重新隐藏的「去推广」胶囊；
 * 4) 详情页「同时转发」是带小圆选框、可切换（Checkbox 语义）的轻量胶囊。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UiPolishBatch1Test {

    @get:Rule
    val composeRule = createComposeRule()

    // ---------------------------------------------------------------- 1. 抽屉

    @Test
    fun drawerMenuEntries_missingNewEntriesInsertedBeforeSystemGroup() {
        val legacyOrder = DrawerMenuEntry.entries.map { it.id }
            .filterNot { it == DrawerMenuEntry.VISITORS.id || it == DrawerMenuEntry.READ_LATER.id }

        val ordered = drawerMenuEntriesInOrder(legacyOrder)
        val ids = ordered.map { it.id }

        assertEquals("补齐后应含全部抽屉项", DrawerMenuEntry.entries.size, ordered.size)
        val themeIndex = ids.indexOf(DrawerMenuEntry.THEME_STYLE.id)
        val visitorsIndex = ids.indexOf(DrawerMenuEntry.VISITORS.id)
        val readLaterIndex = ids.indexOf(DrawerMenuEntry.READ_LATER.id)
        assertTrue("访客记录应插入系统组之前，而不是追加到设置之后", visitorsIndex in 0 until themeIndex)
        assertTrue("稍后再看应插入系统组之前", readLaterIndex in 0 until themeIndex)
        assertTrue("缺失业务项按默认枚举顺序补入", visitorsIndex < readLaterIndex)
        assertTrue(
            "设置必须仍排在访客记录之后",
            ids.indexOf(DrawerMenuEntry.SETTINGS.id) > visitorsIndex,
        )
        assertEquals(
            "底部系统组保持 主题风格 / 夜间模式 / 设置",
            listOf(
                DrawerMenuEntry.THEME_STYLE.id,
                DrawerMenuEntry.NIGHT_MODE.id,
                DrawerMenuEntry.SETTINGS.id,
            ),
            ids.takeLast(3),
        )

        // 只缺「访客记录」的老顺序（12 项）也紧贴系统组之前补入。
        val legacyOnlyVisitors = DrawerMenuEntry.entries.map { it.id }
            .filterNot { it == DrawerMenuEntry.VISITORS.id }
        val orderedOnlyVisitors = drawerMenuEntriesInOrder(legacyOnlyVisitors)
        assertEquals(
            1,
            orderedOnlyVisitors.indexOf(DrawerMenuEntry.THEME_STYLE) -
                orderedOnlyVisitors.indexOf(DrawerMenuEntry.VISITORS),
        )

        // 隐藏项过滤后，系统组顺序与新入口位置不回退。
        val visible = visibleDrawerMenuEntries(
            legacyOnlyVisitors,
            listOf(DrawerMenuEntry.FAVORITES.id, DrawerMenuEntry.SETTINGS.id),
        )
        assertTrue("锁定项设置不可被隐藏", DrawerMenuEntry.SETTINGS in visible)
        assertFalse("可隐藏项收藏应被过滤", DrawerMenuEntry.FAVORITES in visible)
        assertTrue(
            "访客记录仍位于设置之前",
            visible.indexOf(DrawerMenuEntry.VISITORS) < visible.indexOf(DrawerMenuEntry.SETTINGS),
        )
    }

    @Test
    fun drawerMenuEntries_fullCustomOrderIsPreserved() {
        val defaultOrder = normalizeDrawerMenuOrder(emptyList())
        val customOrder = moveDrawerMenuEntryById(
            defaultOrder,
            DrawerMenuEntry.SETTINGS.id,
            -1,
        )

        assertEquals("完整自定义顺序不改写", customOrder, normalizeDrawerMenuOrder(customOrder))
        assertEquals(
            "完整自定义顺序不改写",
            customOrder,
            drawerMenuEntriesInOrder(customOrder).map { it.id },
        )
    }

    @Test
    fun mainDrawerContent_rendersNewEntryAboveSystemDividerAndHandlesNightSwitch() {
        val legacyOrder = DrawerMenuEntry.entries.map { it.id }
            .filterNot { it == DrawerMenuEntry.VISITORS.id }
        var nightToggled: Boolean? = null

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.DARK) {
                MainDrawerContent(
                    state = MainDrawerUiState(
                        displayName = "测试用户",
                        menuOrder = legacyOrder,
                        isNightMode = false,
                    ),
                    callbacks = MainDrawerCallbacks(
                        onNightModeChange = { nightToggled = it },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("drawer_menu_settings").performScrollTo()
        val visitors = composeRule.onNodeWithTag("drawer_menu_visitors")
            .fetchSemanticsNode().boundsInRoot
        val divider = composeRule.onNodeWithTag("drawer_system_group_divider")
            .fetchSemanticsNode().boundsInRoot
        val themeStyle = composeRule.onNodeWithTag("drawer_menu_theme_style")
            .fetchSemanticsNode().boundsInRoot
        val settings = composeRule.onNodeWithTag("drawer_menu_settings")
            .fetchSemanticsNode().boundsInRoot

        assertTrue("访客记录应在系统组分割线之上", visitors.bottom <= divider.top)
        assertTrue("分割线应在主题风格之上", divider.bottom <= themeStyle.top)
        assertTrue("设置应保持在系统组末尾", themeStyle.top < settings.top)

        composeRule.onNodeWithTag("drawer_night_mode_switch").performScrollTo().performClick()
        assertEquals("夜间 Switch 仍可切换", true, nightToggled)
    }

    @Test
    fun drawerNightSwitch_colorsFollowV4AccentTokensInLightAndDark() {
        val captured = mutableMapOf<String, Pair<RippoThemeTokens, SwitchColors>>()
        composeRule.setContent {
            RippoTheme(
                themeMode = UiThemeMode.LIGHT,
                accentPalette = RippoAccentPalette.ITO_ORANGE,
            ) {
                val tokens = LocalRippoThemeTokens.current
                captured["light"] = tokens to drawerNightSwitchColors(tokens)
            }
            RippoTheme(
                themeMode = UiThemeMode.DARK,
                accentPalette = RippoAccentPalette.TEAL_DUCK,
            ) {
                val tokens = LocalRippoThemeTokens.current
                captured["dark"] = tokens to drawerNightSwitchColors(tokens)
            }
        }
        composeRule.waitForIdle()

        val (lightTokens, lightColors) = requireNotNull(captured["light"])
        val (darkTokens, darkColors) = requireNotNull(captured["dark"])

        assertNotEquals(
            "测试前提：浅色强调色板应覆盖默认蓝",
            RippoLightThemeTokens.accent,
            lightTokens.accent,
        )
        assertEquals("选中轨道跟随主题强调色", lightTokens.accent, lightColors.checkedTrackColor)
        assertEquals(Color.White, lightColors.checkedThumbColor)
        assertEquals(Color.Transparent, lightColors.checkedBorderColor)
        assertEquals(lightTokens.surfaceHigh, lightColors.uncheckedTrackColor)
        assertEquals(lightTokens.textSecondary, lightColors.uncheckedThumbColor)
        assertEquals(lightTokens.outline, lightColors.uncheckedBorderColor)

        assertNotEquals(
            "测试前提：深色强调色板应覆盖默认蓝",
            RippoDarkThemeTokens.accent,
            darkTokens.accent,
        )
        assertEquals("深色选中轨道同样跟随强调色", darkTokens.accent, darkColors.checkedTrackColor)
        assertEquals("深色选中滑块使用深色前景", Color(0xFF0B1526), darkColors.checkedThumbColor)
        assertEquals(darkTokens.surfaceHigh, darkColors.uncheckedTrackColor)
    }

    // ---------------------------------------------------------------- 2. 外观预览

    @Test
    fun appearanceLivePreview_resolvesAndPassesAccentPalette() {
        assertEquals(
            RippoAccentPalette.ITO_ORANGE,
            appearancePreviewAccentPalette(
                RippoPreferencesState(themeAccentPalette = RippoAccentPalette.ITO_ORANGE.id),
            ),
        )
        assertEquals(
            RippoAccentPalette.BRONZE_BROWN,
            appearancePreviewAccentPalette(RippoPreferencesState(themeAccentPalette = "bronze_brown")),
        )
        assertEquals(
            "未知色板安全回退默认色板",
            RippoAccentPalette.DEFAULT,
            appearancePreviewAccentPalette(RippoPreferencesState(themeAccentPalette = "not_a_palette")),
        )
        assertEquals(
            RippoAccentPalette.DEFAULT,
            appearancePreviewAccentPalette(RippoPreferencesState()),
        )

        // 预览的 RippoTheme 必须显式透传解析结果，否则永远回退默认蓝。
        val source = mainSource("dev/rippo/app/ui/settings/AppearanceSettingsScreen.kt")
        assertTrue(
            "找不到 AppearanceLivePreview 定义",
            source.contains("private fun AppearanceLivePreview("),
        )
        val previewBlock = source
            .substringAfter("private fun AppearanceLivePreview(")
            .substringBefore("private fun AppearanceSectionCard(")
        assertTrue(
            "AppearanceLivePreview 的 RippoTheme 必须透传 accentPalette",
            previewBlock.contains("accentPalette = appearancePreviewAccentPalette(preferences)"),
        )

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                AppearanceSettingsScreen(
                    preferences = RippoPreferencesState(
                        themeAccentPalette = RippoAccentPalette.BRONZE_BROWN.id,
                        postNameFollowsTheme = true,
                    ),
                    onDensityModeChange = {},
                    onFontScaleChange = {},
                    onLineHeightChange = {},
                    onShowAbsoluteTimeChange = {},
                    onShowSourceTailChange = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithTag("appearance_preview").assertIsDisplayed()
    }

    // ---------------------------------------------------------------- 3. 发现页

    @Test
    fun discover_defaultsToHidingPromotedWithRecoveryAndRehideEntry() {
        assertTrue("DiscoverUiState 默认应隐藏推广热搜", DiscoverUiState().hidePromoted)

        var state by mutableStateOf(
            DiscoverUiState(
                hotSearches = listOf(
                    HotSearchItem(rank = 1, title = "普通热搜词条", heatText = "120万"),
                    HotSearchItem(rank = 2, title = "商业推广词条", heatText = "荐", isPromoted = true),
                ),
            ),
        )
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                DiscoverScreen(
                    state = state,
                    callbacks = DiscoverCallbacks(
                        onToggleHidePromoted = { state = state.copy(hidePromoted = it) },
                    ),
                )
            }
        }

        composeRule.onNodeWithText("普通热搜词条").assertIsDisplayed()
        composeRule.onNodeWithText("商业推广词条").assertDoesNotExist()
        composeRule.onNodeWithTag("discover_hide_promoted_switch").assertDoesNotExist()
        composeRule.onNodeWithText("去推广").assertDoesNotExist()
        composeRule.onNodeWithText("已隐藏 1 条推广热搜").assertIsDisplayed()

        // 恢复入口：点击榜单底部入口后可重新看到推广条目。
        composeRule.onNodeWithTag("discover_show_promoted_entry").performClick()
        composeRule.onNodeWithText("商业推广词条").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_show_promoted_entry").assertDoesNotExist()

        // 关闭过滤后「去推广」才出现，可再次隐藏。
        composeRule.onNodeWithTag("discover_hide_promoted_switch").assertIsDisplayed()
        composeRule.onNodeWithText("去推广").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_hide_promoted_switch").performClick()
        composeRule.onNodeWithText("商业推广词条").assertDoesNotExist()
        composeRule.onNodeWithTag("discover_show_promoted_entry").assertIsDisplayed()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun discoverViewModel_startsWithPromotedFilteredAndCanRestore() = runTest {
        val dataSource = object : DiscoverDataSource {
            override suspend fun loadHotSearches(): List<HotSearchItem> = listOf(
                HotSearchItem(rank = 1, title = "普通热搜", heatText = "100"),
                HotSearchItem(rank = 2, title = "推广热搜", heatText = "荐", isPromoted = true),
            )

            override suspend fun loadSuperTopics(): List<SuperTopicItem> = emptyList()

            override suspend fun checkInSuperTopic(topicId: String) = Unit
        }
        val viewModel = DiscoverViewModel(dataSource, coroutineScope = this)
        runCurrent()

        assertTrue("ViewModel 初始态应默认隐藏推广", viewModel.uiState.value.hidePromoted)
        assertEquals(
            listOf("普通热搜"),
            viewModel.uiState.value.hotSearches.map { it.title },
        )

        viewModel.toggleHidePromoted()
        assertFalse(viewModel.uiState.value.hidePromoted)
        assertEquals(
            listOf("普通热搜", "推广热搜"),
            viewModel.uiState.value.hotSearches.map { it.title },
        )
    }

    @Test
    fun discoverViewModelToScreen_showsRecoveryEntryEvenAfterVmFilteredPromoted() {
        val dataSource = object : DiscoverDataSource {
            override suspend fun loadHotSearches(): List<HotSearchItem> = listOf(
                HotSearchItem(rank = 1, title = "普通热搜", heatText = "100"),
                HotSearchItem(rank = 2, title = "推广热搜", heatText = "荐", isPromoted = true),
            )

            override suspend fun loadSuperTopics(): List<SuperTopicItem> = emptyList()

            override suspend fun checkInSuperTopic(topicId: String) = Unit
        }
        // 真实 ViewModel 驱动：Unconfined 下 init refresh 同步完成，无网络。
        val viewModel = DiscoverViewModel(
            dataSource = dataSource,
            coroutineScope = CoroutineScope(Dispatchers.Unconfined),
        )
        val loaded = viewModel.uiState.value
        assertTrue(loaded.hidePromoted)
        assertEquals(listOf("普通热搜"), loaded.hotSearches.map { it.title })
        assertTrue(
            "生产态 VM 已把推广项过滤掉，页面拿不到隐藏计数",
            loaded.hotSearches.none { it.isPromoted },
        )

        composeRule.setContent {
            val state by viewModel.uiState.collectAsState()
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                DiscoverScreen(
                    state = state,
                    callbacks = DiscoverCallbacks(
                        onToggleHidePromoted = { viewModel.setHidePromoted(it) },
                    ),
                )
            }
        }

        // 默认隐藏推广，但恢复入口必须出现（不能依赖页面内的隐藏计数）。
        composeRule.onNodeWithText("普通热搜").assertIsDisplayed()
        composeRule.onNodeWithText("推广热搜").assertDoesNotExist()
        composeRule.onNodeWithTag("discover_hide_promoted_switch").assertDoesNotExist()
        composeRule.onNodeWithText("已隐藏推广热搜").assertIsDisplayed()
        composeRule.onNodeWithText("显示推广").assertIsDisplayed()

        // 点击恢复入口后，ViewModel 从缓存恢复推广条目，页面展示推广与「去推广」胶囊。
        composeRule.onNodeWithTag("discover_show_promoted_entry").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("推广热搜").assertIsDisplayed()
        composeRule.onNodeWithTag("discover_show_promoted_entry").assertDoesNotExist()
        composeRule.onNodeWithTag("discover_hide_promoted_switch").assertIsDisplayed()
        composeRule.onNodeWithText("去推广").assertIsDisplayed()
    }

    // ---------------------------------------------------------------- 4. 详情页

    @Test
    fun detailAlsoRepost_isToggleablePillWithRoundCheckboxAndRole() {
        val post = RippoPost(
            id = "p1",
            author = RippoUser(id = "u1", screenName = "Rippo 测试员"),
            text = "详情页正文",
            createdAt = "10分钟前",
        )
        var submittedAlsoRepost: Boolean? = null

        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.LIGHT) {
                PostDetailScreen(
                    state = PostDetailUiState(post = post),
                    callbacks = PostDetailCallbacks(
                        onSubmitComment = { _, alsoRepost ->
                            submittedAlsoRepost = alsoRepost
                            true
                        },
                    ),
                )
            }
        }

        composeRule.onNodeWithTag("detail_quick_comment_input").performTextInput("写一条评论")
        composeRule.waitForIdle()

        val toggleNode = composeRule.onNodeWithTag("detail_also_repost_toggle")
            .assertIsDisplayed()
            .assertHeightIsEqualTo(30.dp)
            .assertIsOff()
            .fetchSemanticsNode()
        assertEquals(
            "同时转发应以复选框语义暴露选中态",
            Role.Checkbox,
            toggleNode.config[SemanticsProperties.Role],
        )
        composeRule.onNodeWithTag("detail_also_repost_checkbox", useUnmergedTree = true)
            .assertIsDisplayed()

        composeRule.onNodeWithTag("detail_also_repost_toggle").performClick()
        composeRule.onNodeWithTag("detail_also_repost_toggle").assertIsOn()
        composeRule.onNodeWithTag("detail_quick_comment_send").performClick()
        assertEquals(true, submittedAlsoRepost)
    }

    // ---------------------------------------------------------------- 辅助

    private fun mainSource(relativePath: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val appPath = File(dir, "app/src/main/java")
            if (appPath.isDirectory) return File(appPath, relativePath).readText(Charsets.UTF_8)
            val modulePath = File(dir, "src/main/java")
            if (modulePath.isDirectory) return File(modulePath, relativePath).readText(Charsets.UTF_8)
            dir = dir.parentFile ?: return@repeat
        }
        error("找不到 app/src/main/java，user.dir=${System.getProperty("user.dir")}")
    }
}
