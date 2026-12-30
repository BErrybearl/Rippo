package dev.rippo.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.model.UiBottomTab
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.ui.navigation.RippoBottomBar
import dev.rippo.app.ui.navigation.RippoTopNavBar
import dev.rippo.app.ui.navigation.rippoBottomBarIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * R2-2 图标重绘与底栏选中态实心变体的语义级验证。
 *
 * 不靠源码字符串断言：直接读取编译后的 [ImageVector] 路径节点（坐标 / 描边 / 填充 / 填充规则），
 * 再在 Compose 里真实渲染 [RippoBottomBar] / [RippoTopNavBar]，断言随 tab 切换的实心 ↔ 线性 testTag 之换。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RippoIconsAndBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ---------- 6 个语义线性图标：viewport / 线宽 / 端帽 / 坐标范围 ----------

    @Test
    fun lineIcons_use24ViewportAndUniformRoundedStroke() {
        val icons = listOf(
            "Broom" to RippoIcons.Broom,
            "ShieldKey" to RippoIcons.ShieldKey,
            "Footprint" to RippoIcons.Footprint,
            "Palette" to RippoIcons.Palette,
            "LayoutGrid" to RippoIcons.LayoutGrid,
            "Trash" to RippoIcons.Trash,
        )
        assertEquals("应有 6 个语义线性图标", 6, icons.size)
        assertEquals("图标名不得重复", icons.size, icons.map { it.second.name }.toSet().size)

        icons.forEach { (propertyName, vector) ->
            assertEquals("图标名应与属性名一致", propertyName, vector.name)
            assertEquals("$propertyName 默认宽 24dp", 24f, vector.defaultWidth.value, 0f)
            assertEquals("$propertyName 默认高 24dp", 24f, vector.defaultHeight.value, 0f)
            assertEquals("$propertyName viewport 宽 24", 24f, vector.viewportWidth, 0f)
            assertEquals("$propertyName viewport 高 24", 24f, vector.viewportHeight, 0f)

            val paths = vector.root.filterIsInstance<VectorPath>()
            val strokePaths = paths.filter { it.stroke != null }
            assertTrue("$propertyName 必须至少有 1 条描边路径", strokePaths.isNotEmpty())

            strokePaths.forEach { path ->
                assertEquals("$propertyName 描边线宽统一 1.8", 1.8f, path.strokeLineWidth, 0f)
                assertEquals("$propertyName 端帽统一圆形", StrokeCap.Round, path.strokeLineCap)
                assertEquals("$propertyName 拐角统一圆角", StrokeJoin.Round, path.strokeLineJoin)
                assertTrue("$propertyName 描边路径数据不为空", path.pathData.isNotEmpty())
            }
            paths.filter { it.fill != null }.forEach { path ->
                assertTrue("$propertyName 填充路径数据不为空", path.pathData.isNotEmpty())
                assertNull("$propertyName 填充路径不应同时描边", path.stroke)
            }

            // 显式声明的坐标（含控件点与圆弧端点）都落在 24×24 viewport 内。
            paths.forEach { path ->
                val parsed = parsePath(path)
                parsed.points.forEach { point ->
                    assertTrue(
                        "$propertyName 坐标越界: (${point.x}, ${point.y})",
                        point.x in 0f..24f && point.y in 0f..24f,
                    )
                }
                assertTrue("$propertyName 圆弧半径异常: ${parsed.maxArcRadius}", parsed.maxArcRadius <= 12f)
            }
        }
    }

    // ---------- Broom：不再像斜刀，而是竖直手柄 + 扫帚头 ----------

    @Test
    fun broom_isUprightBroom_notDiagonalBlade() {
        val paths = strokePaths(RippoIcons.Broom)
        val segments = paths.flatMap { parsePath(it).straightSegments }
        val points = paths.flatMap { parsePath(it).points }

        // 旧 Broom 的斜刀刃：一条从 (20,4) 长斜线切到 (12.5,11.5)，dx 与 dy 同时很大。
        val diagonals = segments.filter { abs(it.dx) > 3f && abs(it.dy) > 3f }
        assertTrue("Broom 不应再有斜刀式长斜线: $diagonals", diagonals.isEmpty())
        assertTrue(
            "Broom 不应再出现旧斜刀端点 (20,4): $points",
            points.none { abs(it.x - 20f) <= 0.05f && abs(it.y - 4f) <= 0.05f },
        )

        // 竖直手柄：近竖直、长度 ≥ 5、位于中央偏上。
        val handle = segments.firstOrNull {
            abs(it.dx) <= 0.05f && abs(it.dy) >= 5f &&
                it.x1 in 11f..14f && minOf(it.y1, it.y2) <= 4.5f
        }
        assertTrue("Broom 应有竖直手柄: $segments", handle != null)

        // 刷头：底部（y ≥ 20）存在较宽的水平边，证明扫帚头朝下并贴近底部。
        val headBottom = segments.filter {
            it.isHorizontal && it.length >= 4.5f && abs(it.y1 - it.y2) <= 0.05f && it.y1 >= 20f
        }
        assertTrue("Broom 刷头底边应够宽且位于 y≥20: $segments", headBottom.isNotEmpty())

        // 刷头顶部（10~11）比手柄宽。
        val headTop = segments.filter {
            it.isHorizontal && it.length >= 5f && it.y1 in 10f..11f
        }
        assertTrue("Broom 刷头顶部横边应宽于手柄: $segments", headTop.isNotEmpty())

        // 所有直线的两端 y 跨度：整体是最高的竖杆，而非横斜的刀。
        val maxY = points.maxOf { it.y }
        val minY = points.minOf { it.y }
        assertTrue("Broom 纵向跨度应接近满高: ${minY}..${maxY}", maxY - minY >= 15f)
    }

    @Test
    fun broom_hasBindingTieAndBristleTicks() {
        val segments = strokePaths(RippoIcons.Broom).flatMap { parsePath(it).straightSegments }

        // 捆扎线：y≈13 的横线，宽度 ≥ 5。
        val binding = segments.filter {
            it.isHorizontal && abs(it.y1 - 13f) <= 0.2f && it.length >= 5f
        }
        assertTrue("Broom 应有 y≈13 的捆扎线: $segments", binding.isNotEmpty())

        // 刷毛刻线：≥2 条近竖直短线（|dx|≤0.6、dy≥3），位于刷头内部。
        val ticks = segments.filter {
            abs(it.dx) <= 0.6f && abs(it.dy) >= 3f &&
                it.x1 in 8f..16f && it.x2 in 8f..16f &&
                minOf(it.y1, it.y2) >= 14f && maxOf(it.y1, it.y2) <= 20f
        }
        assertTrue("Broom 需有 ≥2 条刷毛刻线，实际 ${ticks.size}: $ticks", ticks.size >= 2)

        // 刷头轮廓闭合（梯形匝口收口）。
        val brushesClosed = strokePaths(RippoIcons.Broom).any { parsePath(it).closeCount >= 1 }
        assertTrue("Broom 刷头轮廓应为闭合路径", brushesClosed)
    }

    // ---------- 语义区分：不与旧图标撞形 ----------

    @Test
    fun semanticIcons_differFromLookalikeIcons() {
        val pairs = listOf(
            "ShieldKey vs Shield" to (RippoIcons.ShieldKey to RippoIcons.Shield),
            "Footprint vs AccountSwitch" to (RippoIcons.Footprint to RippoIcons.AccountSwitch),
            "Palette vs ThemeSun" to (RippoIcons.Palette to RippoIcons.ThemeSun),
            "LayoutGrid vs Home" to (RippoIcons.LayoutGrid to RippoIcons.Home),
            "Trash vs Broom" to (RippoIcons.Trash to RippoIcons.Broom),
            "Broom vs Compose" to (RippoIcons.Broom to RippoIcons.Compose),
        )
        pairs.forEach { (label, pair) ->
            assertNotEquals("$label 不应是同一路径图形", signature(pair.first), signature(pair.second))
            assertNotEquals("$label 不应共用同一 ImageVector", pair.first, pair.second)
        }
        // 原有盾牌图标（内容过滤 / 会话过期）保持原样，仅新增 ShieldKey 供账号与安全使用。
        assertEquals("Shield", RippoIcons.Shield.name)
        assertEquals("AccountSwitch", RippoIcons.AccountSwitch.name)
        assertEquals("ThemeSun", RippoIcons.ThemeSun.name)
        assertEquals("Home", RippoIcons.Home.name)
    }

    // ---------- 各语义图标的关键结构 ----------

    @Test
    fun shieldKey_hasClosedShieldAndKeyhole() {
        val paths = RippoIcons.ShieldKey.root.filterIsInstance<VectorPath>()
        assertEquals("ShieldKey 仅描边", 0, paths.count { it.fill != null })
        val parsed = parsePath(paths.single())
        assertTrue("盾牌轮廓应闭合", parsed.closeCount >= 1)
        assertTrue("应有钥匙孔圆 + 钥匙杆 + 横档，子路径 ≥ 4", parsed.subpathStarts.size >= 4)
        assertEquals("钥匙孔为 1 个圆（2 段弧）", 2, parsed.arcCount)
    }

    @Test
    fun footprint_hasPalmOutlineAndFiveToeDots() {
        val paths = RippoIcons.Footprint.root.filterIsInstance<VectorPath>()
        val strokePaths = paths.filter { it.stroke != null }
        val fillPaths = paths.filter { it.fill != null }
        assertEquals(1, strokePaths.size)
        assertEquals(1, fillPaths.size)

        val palm = parsePath(strokePaths.single())
        assertTrue("脚掌轮廓应闭合", palm.closeCount >= 1)

        val toes = parsePath(fillPaths.single())
        assertEquals("脚印应有 5 个脚趾点", 5, toes.subpathStarts.size)
        assertTrue("每个脚趾点为圆形（5×2 段弧）", toes.arcCount >= 10)
    }

    @Test
    fun palette_hasPaletteOutlineThumbHoleAndThreeTintDots() {
        val paths = RippoIcons.Palette.root.filterIsInstance<VectorPath>()
        val strokePaths = paths.filter { it.stroke != null }
        val fillPaths = paths.filter { it.fill != null }
        assertEquals(1, strokePaths.size)
        assertEquals(1, fillPaths.size)

        val paletteBody = parsePath(strokePaths.single())
        assertTrue("调色盘盘体应闭合", paletteBody.closeCount >= 1)
        assertTrue("盘体应有曲线转折", paletteBody.curveCount >= 3)
        assertTrue("拇指孔应为圆形（弧）", paletteBody.arcCount >= 2)

        val dots = parsePath(fillPaths.single())
        assertEquals("应有 3 枚颜料点", 3, dots.subpathStarts.size)
        assertTrue("颜料点为圆点（3×2 段弧）", dots.arcCount >= 6)
    }

    @Test
    fun layoutGrid_hasFrameAndTwoDividers() {
        val paths = RippoIcons.LayoutGrid.root.filterIsInstance<VectorPath>()
        assertEquals("布局网格仅描边", 0, paths.count { it.fill != null })
        val parsed = parsePath(paths.single())
        assertEquals("外框 + 1 纵 + 1 横 = 3 条子路径", 3, parsed.subpathStarts.size)
        assertTrue("外框闭合", parsed.closeCount >= 1)

        val horizontal = parsed.straightSegments.filter { it.isHorizontal && it.length >= 15f }
        val vertical = parsed.straightSegments.filter { it.isVertical && it.length >= 15f }
        assertTrue("应有贯通横分隔线", horizontal.size >= 2) // 外框上/下 + 中间横线
        assertTrue("应有贯通竖分隔线", vertical.size >= 2) // 外框左/右 + 中间竖线
    }

    @Test
    fun trash_hasLidHandleBodyAndTwoTicks() {
        val paths = RippoIcons.Trash.root.filterIsInstance<VectorPath>()
        assertEquals("垃圾桶仅描边", 0, paths.count { it.fill != null })
        val parsed = parsePath(paths.single())
        assertEquals("桶盖 + 盖钮 + 桶身 + 2 竖纹 = 5 条子路径", 5, parsed.subpathStarts.size)

        val lid = parsed.straightSegments.filter {
            it.isHorizontal && abs(it.y1 - 6.6f) <= 0.2f && it.length >= 15f
        }
        assertTrue("桶盖应是 y≈6.6 的长横线", lid.isNotEmpty())

        val handle = parsed.straightSegments.filter {
            it.isHorizontal && abs(it.y1 - 4.6f) <= 0.2f && it.length >= 4f
        }
        assertTrue("盖钮应有短横梁", handle.isNotEmpty())

        val ticks = parsed.straightSegments.filter {
            abs(it.dx) <= 0.5f && abs(it.dy) >= 5f &&
                minOf(it.y1, it.y2) >= 10f && maxOf(it.y1, it.y2) <= 18f
        }
        assertTrue("桶身应有 2 条竖纹，实际 ${ticks.size}", ticks.size >= 2)
    }

    // ---------- 底栏实心变体：映射、纯填充、镂空规则 ----------

    @Test
    fun filledVariants_coverAllTabsAsDistinctSolidIcons() {
        val expected = mapOf(
            UiBottomTab.HOME to RippoIcons.HomeFilled,
            UiBottomTab.GROUPS to RippoIcons.GroupsFilled,
            UiBottomTab.DISCOVER to RippoIcons.DiscoverFilled,
            UiBottomTab.MESSAGE to RippoIcons.MessageFilled,
            UiBottomTab.PROFILE to RippoIcons.ProfileFilled,
        )
        assertEquals("应覆盖全部 5 个主 Tab", UiBottomTab.entries.size, expected.size)
        assertEquals("expected 应恰好覆盖全部主 Tab", UiBottomTab.entries.toSet(), expected.keys)

        val lines = mutableListOf<ImageVector>()
        val filleds = mutableListOf<ImageVector>()
        UiBottomTab.entries.forEach { tab ->
            val line = rippoBottomBarIcon(tab, selected = false)
            val filled = rippoBottomBarIcon(tab, selected = true)
            assertEquals("默认调用应保持线性图标兼容", line, rippoBottomBarIcon(tab))
            assertEquals("${tab.name} 选中态应为对应 Filled 变体", expected.getValue(tab), filled)
            assertTrue("${tab.name} 实心变体名应以 Filled 结尾", filled.name.endsWith("Filled"))
            assertNotEquals("${tab.name} 实心与线性不得是同一图标", line, filled)

            assertEquals(filled.name, 24f, filled.defaultWidth.value, 0f)
            assertEquals(filled.name, 24f, filled.defaultHeight.value, 0f)
            assertEquals(filled.name, 24f, filled.viewportWidth, 0f)
            assertEquals(filled.name, 24f, filled.viewportHeight, 0f)

            val paths = filled.root.filterIsInstance<VectorPath>()
            assertTrue("${filled.name} 应为纯填充（无描边）", paths.none { it.stroke != null })
            val fills = paths.filter { it.fill != null }
            assertEquals("${filled.name} 应有 1 条实心填充路径", 1, fills.size)
            assertTrue("${filled.name} 填充路径不可为空", fills.single().pathData.isNotEmpty())
            parsePath(fills.single()).points.forEach { point ->
                assertTrue(
                    "${filled.name} 坐标越界: (${point.x}, ${point.y})",
                    point.x in 0f..24f && point.y in 0f..24f,
                )
            }
            lines += line
            filleds += filled
        }

        assertEquals("线性图标各 tab 不应撞形", 5, lines.toSet().size)
        assertEquals("实心图标各 tab 不应撞形", 5, filleds.toSet().size)
        assertEquals("通用图标不应与实心变体重名", 5, filleds.map { it.name }.toSet().size)
    }

    @Test
    fun filledVariants_useCutoutFillRulesAndMultipleSubpaths() {
        val evenOddIcons = listOf(
            "HomeFilled" to RippoIcons.HomeFilled,
            "DiscoverFilled" to RippoIcons.DiscoverFilled,
            "MessageFilled" to RippoIcons.MessageFilled,
        )
        val expectedSubpaths = mapOf(
            "HomeFilled" to 2, // 屋形 + 门洞
            "DiscoverFilled" to 2, // 实心圆 + 指针镂空
            "MessageFilled" to 4, // 气泡 + 3 个圆点
        )
        evenOddIcons.forEach { (name, vector) ->
            val fillPaths = vector.root.filterIsInstance<VectorPath>().filter { it.fill != null }
            assertEquals("$name 应只有 1 条填充路径", 1, fillPaths.size)
            assertEquals(
                "$name 镂空需使用 EvenOdd 填充规则",
                PathFillType.EvenOdd,
                fillPaths.single().pathFillType,
            )
            val parsed = parsePath(fillPaths.single())
            assertEquals("$name 子路径数", expectedSubpaths.getValue(name), parsed.subpathStarts.size)
            assertEquals(
                "$name 每个镂空子路径都需闭合，EvenOdd 才会挖洞",
                parsed.subpathStarts.size,
                parsed.closeCount,
            )
        }

        // GroupsFilled / ProfileFilled 用 NonZero 叠实心，仍须是多子路径的剪影。
        listOf(
            "GroupsFilled" to (RippoIcons.GroupsFilled to 4), // 2 头 + 2 身
            "ProfileFilled" to (RippoIcons.ProfileFilled to 2), // 头 + 肩
        ).forEach { (name, pair) ->
            val (vector, expectedCount) = pair
            val fillPaths = vector.root.filterIsInstance<VectorPath>().filter { it.fill != null }
            assertEquals("$name 应只有 1 条填充路径", 1, fillPaths.size)
            assertEquals(
                "$name 叠实心剪影使用 NonZero 规则",
                PathFillType.NonZero,
                fillPaths.single().pathFillType,
            )
            val parsed = parsePath(fillPaths.single())
            assertEquals("$name 子路径数", expectedCount, parsed.subpathStarts.size)
            assertEquals("$name 子路径应全部闭合", expectedCount, parsed.closeCount)
        }
    }

    // ---------- Compose 行为：底栏 / 顶栏随选中 tab 切换实心与线性 testTag ----------

    @Test
    fun bottomBar_selectedTabShowsFilledIcon_andClickSwapsIt() {
        composeRule.setContent {
            RippoTheme {
                var selected by remember { mutableStateOf(UiBottomTab.HOME) }
                RippoBottomBar(
                    visibleTabs = UiBottomTab.entries,
                    selectedTab = selected,
                    onTabSelected = { selected = it },
                )
            }
        }

        assertTabIconTags("bottom", UiBottomTab.HOME)
        composeRule.onNodeWithTag("bottom_tab_icon_filled_HOME", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertWidthIsEqualTo(22.dp)

        composeRule.onNodeWithTag("bottom_tab_DISCOVER").performClick()
        composeRule.waitForIdle()
        assertTabIconTags("bottom", UiBottomTab.DISCOVER)

        composeRule.onNodeWithTag("bottom_tab_MESSAGE").performClick()
        composeRule.waitForIdle()
        assertTabIconTags("bottom", UiBottomTab.MESSAGE)
    }

    @Test
    fun topNavBar_selectedTabShowsFilledIcon_andClickSwapsIt() {
        composeRule.setContent {
            RippoTheme {
                var selected by remember { mutableStateOf(UiBottomTab.HOME) }
                RippoTopNavBar(
                    visibleTabs = UiBottomTab.entries,
                    selectedTab = selected,
                    onTabSelected = { selected = it },
                )
            }
        }

        composeRule.onNodeWithTag("rippo_top_nav_bar").assertExists()
        assertTabIconTags("top", UiBottomTab.HOME)

        composeRule.onNodeWithTag("top_tab_DISCOVER").performClick()
        composeRule.waitForIdle()
        assertTabIconTags("top", UiBottomTab.DISCOVER)
    }

    @Test
    fun bottomBar_iconOnly_keepsFilledSelectedIconAt24dp() {
        composeRule.setContent {
            RippoTheme {
                RippoBottomBar(
                    visibleTabs = UiBottomTab.entries,
                    selectedTab = UiBottomTab.PROFILE,
                    onTabSelected = {},
                    iconOnly = true,
                )
            }
        }

        assertTabIconTags("bottom", UiBottomTab.PROFILE)
        composeRule.onNodeWithTag("bottom_tab_icon_filled_PROFILE", useUnmergedTree = true)
            .assertWidthIsEqualTo(24.dp)
        composeRule.onNodeWithTag("bottom_tab_icon_line_HOME", useUnmergedTree = true)
            .assertWidthIsEqualTo(24.dp)
    }

    // ---------- 辅助 ----------

    private fun assertTabIconTags(prefix: String, selected: UiBottomTab) {
        UiBottomTab.entries.forEach { tab ->
            val expectedSuffix = if (tab == selected) "filled" else "line"
            val unexpectedSuffix = if (tab == selected) "line" else "filled"
            val expectedTag = "${prefix}_tab_icon_${expectedSuffix}_${tab.name}"
            val unexpectedTag = "${prefix}_tab_icon_${unexpectedSuffix}_${tab.name}"
            composeRule.onNodeWithTag(expectedTag, useUnmergedTree = true).assertExists()
            composeRule.onNodeWithTag(unexpectedTag, useUnmergedTree = true).assertDoesNotExist()
        }
    }

    private fun strokePaths(vector: ImageVector): List<VectorPath> {
        val strokes = vector.root.filterIsInstance<VectorPath>().filter { it.stroke != null }
        assertTrue("${vector.name} 应有描边路径", strokes.isNotEmpty())
        return strokes
    }

    private fun signature(vector: ImageVector): String =
        vector.root.filterIsInstance<VectorPath>().joinToString("|") { path ->
            val paint = if (path.fill != null) "F" else "S"
            val rule = if (path.pathFillType == PathFillType.EvenOdd) "eo" else "nz"
            "$paint:$rule:${path.pathData}"
        }

    private data class Point(val x: Float, val y: Float)

    private data class StraightSegment(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
    ) {
        val dx: Float get() = x2 - x1
        val dy: Float get() = y2 - y1
        val length: Float get() = sqrt(dx * dx + dy * dy)
        val isHorizontal: Boolean get() = abs(dy) <= 0.05f
        val isVertical: Boolean get() = abs(dx) <= 0.05f
    }

    private data class ParsedPath(
        val points: List<Point>,
        val straightSegments: List<StraightSegment>,
        val subpathStarts: List<Point>,
        val arcCount: Int,
        val curveCount: Int,
        val closeCount: Int,
        val maxArcRadius: Float,
    )

    private fun parsePath(path: VectorPath): ParsedPath {
        val points = mutableListOf<Point>()
        val segments = mutableListOf<StraightSegment>()
        val starts = mutableListOf<Point>()
        var arcs = 0
        var curves = 0
        var closes = 0
        var maxArcRadius = 0f
        var cx = 0f
        var cy = 0f
        var sx = 0f
        var sy = 0f

        fun lineTo(x: Float, y: Float) {
            segments += StraightSegment(cx, cy, x, y)
            cx = x
            cy = y
            points += Point(x, y)
        }

        path.pathData.forEach { node ->
            when (node) {
                is PathNode.MoveTo -> {
                    cx = node.x
                    cy = node.y
                    sx = cx
                    sy = cy
                    starts += Point(cx, cy)
                    points += Point(cx, cy)
                }
                is PathNode.LineTo -> lineTo(node.x, node.y)
                is PathNode.HorizontalTo -> lineTo(node.x, cy)
                is PathNode.VerticalTo -> lineTo(cx, node.y)
                is PathNode.CurveTo -> {
                    curves++
                    points += Point(node.x1, node.y1)
                    points += Point(node.x2, node.y2)
                    points += Point(node.x3, node.y3)
                    cx = node.x3
                    cy = node.y3
                }
                is PathNode.QuadTo -> {
                    curves++
                    points += Point(node.x1, node.y1)
                    points += Point(node.x2, node.y2)
                    cx = node.x2
                    cy = node.y2
                }
                is PathNode.ArcTo -> {
                    arcs++
                    maxArcRadius = maxOf(
                        maxArcRadius,
                        abs(node.horizontalEllipseRadius),
                        abs(node.verticalEllipseRadius),
                    )
                    cx = node.arcStartX
                    cy = node.arcStartY
                    points += Point(cx, cy)
                }
                is PathNode.Close -> {
                    closes++
                    segments += StraightSegment(cx, cy, sx, sy)
                    cx = sx
                    cy = sy
                }
                else -> Unit
            }
        }
        return ParsedPath(
            points = points,
            straightSegments = segments,
            subpathStarts = starts,
            arcCount = arcs,
            curveCount = curves,
            closeCount = closes,
            maxArcRadius = maxArcRadius,
        )
    }
}
