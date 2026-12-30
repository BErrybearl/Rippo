package dev.rippo.app.core.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.theme.RippoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * C1-4 设计系统 NB 收口回归：设置行整行热区/Toggle 整行+副标题/Segmented 多项两行/
 * Slider 两行、AMOLED 空态卡、头像兜底字。本文件为本任务专属，不改共享测试文件。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RippoSettingsRowsNbTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun navRow_clickInPaddingAreaStillInvokesCallback() {
        var clicks = 0
        composeRule.setContent {
            RippoTheme {
                RippoNavRow(title = "显示密度", onClick = { clicks++ })
            }
        }
        // 点击行左缘内边距区（标题文本左侧）：clickable 在 padding 之前才命中整行热区。
        val bounds = composeRule.onNode(hasClickAction()).fetchSemanticsNode().boundsInRoot
        composeRule.onRoot().performTouchInput {
            down(Offset(bounds.left + 1f, bounds.center.y))
            up()
        }
        assertEquals(1, clicks)
    }

    @Test
    fun toggleRow_wholeRowClickTogglesAndShowsSubtitleAndSwitchTag() {
        var checked by mutableStateOf(false)
        composeRule.setContent {
            RippoTheme {
                RippoToggleRow(
                    title = "滑动隐藏底栏",
                    checked = checked,
                    onCheckedChange = { checked = it },
                    subtitle = "上滑时自动隐藏",
                    switchTestTag = "toggle_row_switch",
                )
            }
        }
        composeRule.onNodeWithText("上滑时自动隐藏").assertIsDisplayed()

        // 点标题（非开关区域）整行翻转。
        composeRule.onNodeWithText("滑动隐藏底栏").performClick()
        assertTrue(checked)

        // 点开关本身再翻转回来（开关消费点击，不与整行双翻）。
        composeRule.onNodeWithTag("toggle_row_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_row_switch").performClick()
        assertFalse(checked)
    }

    @Test
    fun segmentedRow_moreThanTwoOptions_titleAboveEqualWidthStrip() {
        var selected by mutableIntStateOf(0)
        composeRule.setContent {
            RippoTheme {
                RippoSegmentedRow(
                    title = "列表密度",
                    options = listOf("紧凑", "标准", "宽松", "最大"),
                    selectedIndex = selected,
                    onSelect = { selected = it },
                )
            }
        }
        val titleTop = composeRule.onNodeWithText("列表密度")
            .fetchSemanticsNode().boundsInRoot.top
        val lastOptionTop = composeRule.onNodeWithText("最大")
            .fetchSemanticsNode().boundsInRoot.top
        assertTrue("多项时选项条应在标题下方", lastOptionTop > titleTop)

        composeRule.onNodeWithText("最大").performClick()
        assertEquals(3, selected)
    }

    @Test
    fun segmentedRow_twoLongOptions_stacksBelowTitle() {
        var selected by mutableIntStateOf(0)
        composeRule.setContent {
            RippoTheme {
                RippoSegmentedRow(
                    title = "默认夜间底色",
                    options = listOf("深色石板灰", "纯黑 AMOLED"),
                    selectedIndex = selected,
                    onSelect = { selected = it },
                )
            }
        }
        val titleTop = composeRule.onNodeWithText("默认夜间底色")
            .fetchSemanticsNode().boundsInRoot.top
        val amoledTop = composeRule.onNodeWithText("纯黑 AMOLED")
            .fetchSemanticsNode().boundsInRoot.top
        assertTrue("长文案双选项应换行到标题下方避免截断", amoledTop > titleTop)

        composeRule.onNodeWithText("纯黑 AMOLED").performClick()
        assertEquals(1, selected)
    }

    @Test
    fun sliderRow_twoRowLayoutWithStepsAndValueText() {
        var value by mutableFloatStateOf(0.5f)
        composeRule.setContent {
            RippoTheme {
                RippoSliderRow(
                    title = "字体大小",
                    value = value,
                    onValueChange = { value = it },
                    valueText = "100%",
                    steps = 4,
                )
            }
        }
        composeRule.onNodeWithText("100%").assertIsDisplayed()
        val titleTop = composeRule.onNodeWithText("字体大小")
            .fetchSemanticsNode().boundsInRoot.top
        val sliderTop = composeRule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .fetchSemanticsNode().boundsInRoot.top
        assertTrue("两行布局下控件应在标题下方", sliderTop > titleTop)
    }

    @Test
    fun emptyErrorState_amoledRendersAndRetryClicks() {
        var retries = 0
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                RippoEmptyErrorState(
                    kind = RippoEmptyErrorStateKind.ERROR,
                    onRetryClick = { retries++ },
                )
            }
        }
        composeRule.onNodeWithText("加载失败").assertIsDisplayed()
        composeRule.onNodeWithText("重试").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun avatar_fallbackLetterShownWhenImageUnavailable() {
        composeRule.setContent {
            RippoTheme {
                RippoAvatar(
                    screenName = "Rippo观察",
                    avatarUrl = "http://127.0.0.1:1/avatar.png",
                    size = 40.dp,
                )
            }
        }
        // 图片加载失败（不可达）时兜底首字母仍在；成功后隐藏由 onSuccess 置位（静态链路）。
        composeRule.onNodeWithText("R").assertIsDisplayed()
    }
}
