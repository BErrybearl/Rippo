package dev.rippo.app.core.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.style.TextOverflow
import dev.rippo.app.core.richtext.RichTextAnnotatedBuilder
import dev.rippo.app.core.theme.RippoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * C1-3（W1-B5）RippoRichText：弃 ClickableText，用 Foundation BasicText +
 * LinkAnnotation.Clickable；仅 @用户 / #话题# / 链接消费点击，普通正文透传。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RippoRichTextC1Test {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun withRippoLinkAnnotations_addsClickableOnlyForAnnotatedRanges() {
        val annotated = RichTextAnnotatedBuilder.buildFromHtml(
            html = "@张三 你好 #话题# <a href=\"https://example.com/a\">链接</a>",
            accentColor = Color.Blue,
        )
        val linked = annotated.withRippoLinkAnnotations(
            onMentionClick = {},
            onTopicClick = {},
            onLinkClick = {},
        )
        val links = linked.getLinkAnnotations(0, linked.length).map { it.item }
        assertEquals(3, links.size)
        assertTrue(links.all { it is LinkAnnotation.Clickable })
        val tags = links.filterIsInstance<LinkAnnotation.Clickable>().map { it.tag }
        assertEquals(listOf("mention:张三", "topic:话题", "url:https://example.com/a"), tags)
        // 普通正文（「你好」）不在任何链接范围
        val plainAt = linked.text.indexOf("你好")
        assertTrue(linked.getLinkAnnotations(plainAt, plainAt + 1).isEmpty())
    }

    @Test
    fun linkAnnotationClickable_dispatchesToMatchingCallback() {
        val annotated = RichTextAnnotatedBuilder.buildFromHtml(
            html = "@张三 你好 #话题#",
            accentColor = Color.Blue,
        )
        var mentioned: String? = null
        var topic: String? = null
        val linked = annotated.withRippoLinkAnnotations(
            onMentionClick = { mentioned = it },
            onTopicClick = { topic = it },
        )
        val clickables = linked.getLinkAnnotations(0, linked.length)
            .map { it.item }
            .filterIsInstance<LinkAnnotation.Clickable>()
        clickables.first { it.tag.startsWith("mention:") }.linkInteractionListener
            ?.onClick(clickables.first { it.tag.startsWith("mention:") })
        clickables.first { it.tag.startsWith("topic:") }.linkInteractionListener
            ?.onClick(clickables.first { it.tag.startsWith("topic:") })
        assertEquals("张三", mentioned)
        assertEquals("话题", topic)
    }

    @Test
    fun richText_mentionClickInvokesCallback() {
        var mentioned: String? = null
        composeRule.setContent {
            RippoTheme {
                RippoRichText(html = "@张三", onMentionClick = { mentioned = it })
            }
        }
        composeRule.onNodeWithText("@张三").assertIsDisplayed()
        composeRule.onNodeWithText("@张三").performClick()
        assertEquals("张三", mentioned)
    }

    @Test
    fun richText_plainBodyTapFallsThroughToOuterClickable() {
        var outerClicks = 0
        composeRule.setContent {
            RippoTheme {
                Box(modifier = Modifier.clickable { outerClicks++ }) {
                    RippoRichText(html = "普通正文")
                }
            }
        }
        composeRule.onNodeWithText("普通正文").performClick()
        assertEquals(1, outerClicks)
    }

    @Test
    fun richText_acceptsMaxLinesAndOverflow() {
        composeRule.setContent {
            RippoTheme {
                RippoRichText(
                    html = "很长的文本",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        composeRule.onNodeWithText("很长的文本").assertIsDisplayed()
    }
}
