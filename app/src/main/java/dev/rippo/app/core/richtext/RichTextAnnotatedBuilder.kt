package dev.rippo.app.core.richtext

import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * 将解析后的 [RichTextToken] 列表构建为带可点击注解与主题强调色的 Compose [AnnotatedString]。
 */
object RichTextAnnotatedBuilder {

    const val TAG_MENTION = "mention"
    const val TAG_TOPIC = "topic"
    const val TAG_URL = "url"

    /** 转发至 [WeiboRichTextParser.isDirectImageUrl]，便于富文本调用方直接分流「查看图片」等图片直链。 */
    fun isDirectImageUrl(url: String): Boolean = WeiboRichTextParser.isDirectImageUrl(url)

    fun buildFromHtml(
        html: String,
        accentColor: Color,
        mentionStyle: SpanStyle = SpanStyle(color = accentColor, fontWeight = FontWeight.Medium),
        topicStyle: SpanStyle = SpanStyle(color = accentColor, fontWeight = FontWeight.Medium),
        linkStyle: SpanStyle = SpanStyle(color = accentColor),
        emojiStyle: SpanStyle = SpanStyle(),
        emojiUrlResolver: (String) -> String? = WeiboEmoticonRegistry::resolveUrl,
    ): AnnotatedString = build(
        tokens = WeiboRichTextParser.parse(html),
        accentColor = accentColor,
        mentionStyle = mentionStyle,
        topicStyle = topicStyle,
        linkStyle = linkStyle,
        emojiStyle = emojiStyle,
        emojiUrlResolver = emojiUrlResolver,
    )

    fun build(
        tokens: List<RichTextToken>,
        accentColor: Color,
        mentionStyle: SpanStyle = SpanStyle(color = accentColor, fontWeight = FontWeight.Medium),
        topicStyle: SpanStyle = SpanStyle(color = accentColor, fontWeight = FontWeight.Medium),
        linkStyle: SpanStyle = SpanStyle(color = accentColor),
        emojiStyle: SpanStyle = SpanStyle(),
        emojiUrlResolver: (String) -> String? = WeiboEmoticonRegistry::resolveUrl,
    ): AnnotatedString {
        if (tokens.isEmpty()) return AnnotatedString("")

        return buildAnnotatedString {
            for (token in tokens) {
                when (token) {
                    is RichTextToken.PlainText -> append(token.text)
                    is RichTextToken.Mention -> {
                        pushStringAnnotation(tag = TAG_MENTION, annotation = token.screenName)
                        withStyle(mentionStyle) {
                            append('@')
                            append(token.screenName)
                        }
                        pop()
                    }
                    is RichTextToken.Topic -> {
                        pushStringAnnotation(tag = TAG_TOPIC, annotation = token.tag)
                        withStyle(topicStyle) {
                            append('#')
                            append(token.tag)
                            append('#')
                        }
                        pop()
                    }
                    is RichTextToken.Link -> {
                        val candidateUrl = if (
                            token.url.startsWith("//") &&
                            WeiboRichTextParser.isDirectImageUrl("https:${token.url}")
                        ) {
                            "https:${token.url}"
                        } else {
                            token.url
                        }
                        val safeUrl = WeiboRichTextParser.safeHttpUrlOrNull(candidateUrl)
                        if (safeUrl != null) {
                            pushStringAnnotation(tag = TAG_URL, annotation = safeUrl)
                            withStyle(linkStyle) {
                                append(token.label)
                            }
                            pop()
                        } else {
                            append(token.label)
                        }
                    }
                    is RichTextToken.Emoji -> {
                        val phrase = token.phrase
                        if (emojiUrlResolver(phrase) != null) {
                            appendInlineContent(
                                id = WeiboEmoticonRegistry.inlineEmoticonId(phrase),
                                alternateText = phrase,
                            )
                        } else {
                            withStyle(emojiStyle) {
                                append(phrase)
                            }
                        }
                    }
                    RichTextToken.LineBreak -> append('\n')
                }
            }
        }
    }
}
