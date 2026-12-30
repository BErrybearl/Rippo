package dev.rippo.app.core.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.compose.ui.unit.dp
import dev.rippo.app.core.icons.RippoIcons
import dev.rippo.app.core.model.UiMedia
import dev.rippo.app.core.model.UiMediaType
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.richtext.RichTextAnnotatedBuilder
import dev.rippo.app.core.theme.RippoAmoledColors
import dev.rippo.app.core.theme.RippoDarkColors
import dev.rippo.app.core.theme.RippoLightColors
import dev.rippo.app.core.theme.RippoResolvedTheme
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.OnlineFailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RippoDesignSystemTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun topBar_rendersTitleAndNavigationIcon() {
        composeRule.setContent {
            RippoTheme {
                RippoTopBar(
                    title = "Rippo",
                    navigationIcon = {
                        IconButton(onClick = {}) {
                            Icon(RippoIcons.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        IconButton(onClick = {}) {
                            Icon(RippoIcons.MoreHoriz, contentDescription = "更多")
                        }
                    },
                )
            }
        }
        composeRule.onNodeWithText("Rippo").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("返回").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("更多").assertIsDisplayed()
    }

    @Test
    fun topBar_collapsesToZeroHeightWhenStateFullyCollapsed() {
        var stateRef: RippoScrollCollapseState? = null
        composeRule.setContent {
            RippoTheme {
                val state = rememberRippoScrollCollapseState()
                stateRef = state
                RippoTopBar(title = "Rippo", scrollState = state)
            }
        }
        composeRule.onNodeWithText("Rippo").assertIsDisplayed()
        stateRef!!.collapseFully()
        composeRule.waitForIdle()
        // 全收起：外层高度 0 + translationY 上移裁剪，标题不再可见（仍在语义树中）。
        composeRule.onNodeWithText("Rippo").assertIsNotDisplayed()
        stateRef!!.reset()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Rippo").assertIsDisplayed()
    }

    @Test
    fun topBar_actionsArePushedToRightEdge() {
        composeRule.setContent {
            RippoTheme {
                RippoTopBar(
                    title = "Rippo",
                    actions = {
                        IconButton(onClick = {}) {
                            Icon(RippoIcons.MoreHoriz, contentDescription = "更多操作")
                        }
                    },
                )
            }
        }
        val titleBounds = composeRule.onNodeWithText("Rippo").fetchSemanticsNode().boundsInRoot
        val actionBounds = composeRule.onNodeWithContentDescription("更多操作")
            .fetchSemanticsNode().boundsInRoot
        // 标题位 weight(1f) 占满剩余宽度：actions 必须位于标题右侧并贴近右边缘。
        assertTrue(actionBounds.left > titleBounds.right)
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.right
        assertTrue(actionBounds.right <= rootWidth)
        assertTrue(rootWidth - actionBounds.right < 200f)
    }

    @Test
    fun topBar_titleContentOverloadRendersCustomTitleWithoutDivider() {
        composeRule.setContent {
            RippoTheme {
                RippoTopBar(
                    titleContent = { Text("自定义标题") },
                    showDivider = false,
                    actions = {
                        IconButton(onClick = {}) {
                            Icon(RippoIcons.Search, contentDescription = "搜索")
                        }
                    },
                )
            }
        }
        composeRule.onNodeWithText("自定义标题").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("搜索").assertIsDisplayed()
    }

    @Test
    fun sectionGroup_rendersTitleAndChild() {
        composeRule.setContent {
            RippoTheme {
                RippoSectionGroup(title = "外观") {
                    RippoNavRow(title = "主题", value = "浅色")
                }
            }
        }
        composeRule.onNodeWithText("外观").assertIsDisplayed()
        composeRule.onNodeWithText("主题").assertIsDisplayed()
        composeRule.onNodeWithText("浅色").assertIsDisplayed()
    }

    @Test
    fun navRow_clickInvokesCallbackAndShowsValue() {
        var clicks = 0
        composeRule.setContent {
            RippoTheme {
                RippoNavRow(
                    title = "显示密度",
                    icon = RippoIcons.Settings,
                    value = "紧凑",
                    onClick = { clicks++ },
                )
            }
        }
        composeRule.onNodeWithText("紧凑").assertIsDisplayed()
        composeRule.onNodeWithText("显示密度").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun toggleRow_andSegmentedRowAndSliderRow_interact() {
        var checked by mutableStateOf(false)
        var selected by mutableIntStateOf(0)
        var sliderText: String? = null
        composeRule.setContent {
            RippoTheme {
                Column {
                    RippoToggleRow(title = "滑动隐藏底栏", checked = checked, onCheckedChange = { checked = it })
                    RippoSegmentedRow(
                        title = "列表密度",
                        options = listOf("紧凑", "标准"),
                        selectedIndex = selected,
                        onSelect = { selected = it },
                    )
                    RippoSliderRow(
                        title = "字体大小",
                        value = 0.8f,
                        onValueChange = { sliderText = "${(it * 100).toInt()}%" },
                        valueText = "80%",
                    )
                }
            }
        }
        composeRule.onNodeWithText("滑动隐藏底栏").assertIsDisplayed()
        composeRule.onNode(androidx.compose.ui.test.isToggleable()).performClick()
        assertTrue(checked)

        composeRule.onNodeWithText("标准").performClick()
        assertEquals(1, selected)
        composeRule.onNodeWithText("80%").assertIsDisplayed()
    }

    @Test
    fun avatar_fallbackLetterAndVerifiedBadge() {
        composeRule.setContent {
            RippoTheme {
                Column {
                    RippoAvatar(screenName = "Rippo观察", avatarUrl = "", size = 40.dp)
                    RippoAvatar(screenName = "无名氏", avatarUrl = " ", size = 40.dp, verified = true)
                }
            }
        }
        composeRule.onNodeWithText("R").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("已认证").assertIsDisplayed()
    }

    @Test
    fun mediaGrid_rendersBadgesAndInvokesClick() {
        var clickedIndex = -1
        val media = listOf(
            UiMedia(id = "1", type = UiMediaType.GIF, thumbnailUrl = "", originalUrl = ""),
            UiMedia(id = "2", type = UiMediaType.LIVE_PHOTO, thumbnailUrl = "", originalUrl = ""),
            UiMedia(id = "3", type = UiMediaType.VIDEO, thumbnailUrl = "", originalUrl = ""),
        )
        composeRule.setContent {
            RippoTheme {
                RippoMediaGrid(media = media, onMediaClick = { _, index -> clickedIndex = index })
            }
        }
        composeRule.onNodeWithText("GIF").assertIsDisplayed()
        composeRule.onNodeWithText("实况").assertIsDisplayed()
        composeRule.onNodeWithText("视频").assertIsDisplayed()
        composeRule.onNodeWithText("GIF").performClick()
        assertEquals(0, clickedIndex)
    }

    @Test
    fun mediaGridColumnsAndBadgeRules() {
        assertEquals(0, rippoMediaGridColumns(0))
        assertEquals(1, rippoMediaGridColumns(1))
        assertEquals(2, rippoMediaGridColumns(2))
        assertEquals(3, rippoMediaGridColumns(3))
        assertEquals(2, rippoMediaGridColumns(4))
        assertEquals(3, rippoMediaGridColumns(9))

        val long = UiMedia(
            id = "l", type = UiMediaType.IMAGE, thumbnailUrl = "", originalUrl = "",
            width = 100, height = 300,
        )
        assertTrue(rippoMediaIsLongImage(long))
        assertEquals("长图", rippoMediaBadgeLabel(long))
        val normal = long.copy(height = 150)
        assertTrue(!rippoMediaIsLongImage(normal))
        assertEquals(null, rippoMediaBadgeLabel(normal))
    }

    @Test
    fun richText_rendersMentionAndReportsClick() {
        var mentioned: String? = null
        composeRule.setContent {
            RippoTheme {
                RippoRichText(
                    html = "@张三",
                    onMentionClick = { mentioned = it },
                )
            }
        }
        composeRule.onNodeWithText("@张三").assertIsDisplayed()
        composeRule.onNodeWithText("@张三").performClick()
        assertEquals("张三", mentioned)
    }

    @Test
    fun richTextTargetAtResolvesAnnotations() {
        val annotated = RichTextAnnotatedBuilder.buildFromHtml(
            html = "@张三 你好 #话题# 链接",
            accentColor = androidx.compose.ui.graphics.Color.Blue,
        )
        val mentionOffset = annotated.text.indexOf("张三")
        assertEquals(RippoRichTextTarget.Mention("张三"), rippoRichTextTargetAt(annotated, mentionOffset))
        val topicOffset = annotated.text.indexOf("话题")
        assertEquals(RippoRichTextTarget.Topic("话题"), rippoRichTextTargetAt(annotated, topicOffset))
        assertEquals(null, rippoRichTextTargetAt(annotated, annotated.text.indexOf("你好")))
    }

    @Test
    fun emptyErrorState_retryAndLoginNeverLeaksCodes() {
        var retries = 0
        var logins = 0
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                Column {
                    RippoEmptyErrorState(
                        kind = RippoEmptyErrorStateKind.ERROR,
                        onRetryClick = { retries++ },
                    )
                    RippoOnlineErrorState(
                        failureKind = OnlineFailureKind.NEED_LOGIN,
                        onLoginClick = { logins++ },
                    )
                }
            }
        }
        composeRule.onNodeWithText("加载失败").assertIsDisplayed()
        composeRule.onNodeWithText("重试").performClick()
        assertEquals(1, retries)

        composeRule.onNodeWithText("登录状态已失效").assertIsDisplayed()
        composeRule.onNodeWithText(OnlineFailureKind.NEED_LOGIN.userMessage).assertIsDisplayed()
        composeRule.onNodeWithText("去登录").performClick()
        assertEquals(1, logins)

        // 状态卡绝不暴露服务端错误码原文。
        composeRule.onNodeWithText("ok=", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("-100", substring = true).assertDoesNotExist()
        assertTrue(composeRule.onRoot().printToString().contains("登录状态已失效"))
    }

    @Test
    fun nestedSurfaceColor_usesHighestOnlyInAmoled() {
        // AMOLED 外层分组卡/状态卡是 #121212，嵌套面必须抬到 surfaceContainerHighest (#1A1A1A)。
        assertEquals(
            RippoAmoledColors.surfaceContainerHighest,
            rippoNestedSurfaceColor(RippoResolvedTheme.AMOLED, RippoAmoledColors),
        )
        assertTrue(
            rippoNestedSurfaceColor(RippoResolvedTheme.AMOLED, RippoAmoledColors) !=
                RippoAmoledColors.surfaceContainerHigh,
        )
        // 其余主题维持原来的 surfaceContainerHigh 层级。
        assertEquals(
            RippoDarkColors.surfaceContainerHigh,
            rippoNestedSurfaceColor(RippoResolvedTheme.DARK, RippoDarkColors),
        )
        assertEquals(
            RippoLightColors.surfaceContainerHigh,
            rippoNestedSurfaceColor(RippoResolvedTheme.LIGHT, RippoLightColors),
        )
    }

    @Test
    fun avatarFallbackLetterRules() {
        assertEquals("R", rippoAvatarFallbackLetter("Rippo观察"))
        assertEquals("A", rippoAvatarFallbackLetter("  Alice"))
        assertEquals("微", rippoAvatarFallbackLetter(""))
        assertEquals("微", rippoAvatarFallbackLetter("   "))
    }
}
