package dev.rippo.app.core.designsystem

import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rippo.app.core.richtext.RichTextAnnotatedBuilder
import dev.rippo.app.core.richtext.RichTextToken
import dev.rippo.app.core.richtext.WeiboEmoticonRegistry
import dev.rippo.app.core.richtext.WeiboRichTextParser
import dev.rippo.app.core.richtext.buildWeiboInlineEmoticonContent
import dev.rippo.app.core.theme.LocalRippoThemeTokens

/** 富文本可点击目标（纯数据模型，便于单测命中逻辑）。 */
sealed interface RippoRichTextTarget {
    data class Mention(val screenName: String) : RippoRichTextTarget
    data class Topic(val tag: String) : RippoRichTextTarget
    data class Link(val url: String) : RippoRichTextTarget
}

/**
 * 在字符偏移处解析可点击目标：优先 @用户，其次 #话题#，最后安全链接。
 * 不安全链接在构建阶段已被 [RichTextAnnotatedBuilder] 降级为纯文本，这里不会命中。
 */
fun rippoRichTextTargetAt(annotated: AnnotatedString, offset: Int): RippoRichTextTarget? {
    val position = offset.coerceIn(0, annotated.text.length)
    // 点击落点可能恰好落在注解末尾边界（尤其文本末尾），回退探针到前一个字符。
    val probes = listOf(position, position - 1).filter { it >= 0 }.distinct()
    for (probe in probes) {
        annotated.getStringAnnotations(RichTextAnnotatedBuilder.TAG_MENTION, probe, probe)
            .firstOrNull()
            ?.let { return RippoRichTextTarget.Mention(it.item) }
        annotated.getStringAnnotations(RichTextAnnotatedBuilder.TAG_TOPIC, probe, probe)
            .firstOrNull()
            ?.let { return RippoRichTextTarget.Topic(it.item) }
        annotated.getStringAnnotations(RichTextAnnotatedBuilder.TAG_URL, probe, probe)
            .firstOrNull()
            ?.let { return RippoRichTextTarget.Link(it.item) }
    }
    return null
}

/**
 * 给已构建的 [AnnotatedString] 挂上 [LinkAnnotation.Clickable]：
 * 仅 @用户 / #话题# / 安全链接 三段标注成为可点链接；普通正文不带任何
 * clickable/annotation，点击与长按自然透传给外层 PostCard / PostDetailScreen。
 *
 * 每个 LinkAnnotation 的 tag 以类型+原文命名为 `mention:…` / `topic:…` / `url:…`
 * （同 tag 可重复，点击靠 [LinkAnnotation.Clickable.linkInteractionListener] 回传）。
 */
fun AnnotatedString.withRippoLinkAnnotations(
    onMentionClick: ((String) -> Unit)? = null,
    onTopicClick: ((String) -> Unit)? = null,
    onLinkClick: ((String) -> Unit)? = null,
): AnnotatedString {
    if (isEmpty()) return this
    val builder = AnnotatedString.Builder(this)
    getStringAnnotations(RichTextAnnotatedBuilder.TAG_MENTION, 0, length).forEach { range ->
        builder.addLink(
            LinkAnnotation.Clickable(
                tag = "mention:${range.item}",
                linkInteractionListener = { onMentionClick?.invoke(range.item) },
            ),
            range.start,
            range.end,
        )
    }
    getStringAnnotations(RichTextAnnotatedBuilder.TAG_TOPIC, 0, length).forEach { range ->
        builder.addLink(
            LinkAnnotation.Clickable(
                tag = "topic:${range.item}",
                linkInteractionListener = { onTopicClick?.invoke(range.item) },
            ),
            range.start,
            range.end,
        )
    }
    getStringAnnotations(RichTextAnnotatedBuilder.TAG_URL, 0, length).forEach { range ->
        builder.addLink(
            LinkAnnotation.Clickable(
                tag = "url:${range.item}",
                linkInteractionListener = { onLinkClick?.invoke(range.item) },
            ),
            range.start,
            range.end,
        )
    }
    return builder.toAnnotatedString()
}

/**
 * 微博富文本组件：正式接通 WeiboRichTextParser + RichTextAnnotatedBuilder，
 * 高亮 @用户、#话题# 与安全链接；已登记的微博表情（[WeiboEmoticonRegistry]）
 * 以内联图片渲染，未登记表情或加载中/失败时回退为 `[表情名]` 文本。
 */
@Composable
fun RippoRichText(
    html: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = LocalRippoThemeTokens.current.textPrimary,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    onMentionClick: ((String) -> Unit)? = null,
    onTopicClick: ((String) -> Unit)? = null,
    onLinkClick: ((String) -> Unit)? = null,
) {
    val tokens = LocalRippoThemeTokens.current
    val registryVersion by WeiboEmoticonRegistry.version.collectAsStateWithLifecycle()
    val parsedTokens = remember(html) { WeiboRichTextParser.parse(html) }
    val annotated = remember(parsedTokens, tokens.accent, registryVersion) {
        RichTextAnnotatedBuilder.build(tokens = parsedTokens, accentColor = tokens.accent)
    }
    val inlinePhrases = remember(parsedTokens, registryVersion) {
        collectRegisteredEmoticonPhrases(parsedTokens)
    }
    RippoRichText(
        annotated = annotated,
        inlinePhrases = inlinePhrases,
        registryVersion = registryVersion,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        onMentionClick = onMentionClick,
        onTopicClick = onTopicClick,
        onLinkClick = onLinkClick,
    )
}

/** 已解析 token 列表版本（供详情页等已有解析结果的调用方复用同一套渲染）。 */
@Composable
fun RippoRichText(
    tokens: List<RichTextToken>,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = LocalRippoThemeTokens.current.textPrimary,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    onMentionClick: ((String) -> Unit)? = null,
    onTopicClick: ((String) -> Unit)? = null,
    onLinkClick: ((String) -> Unit)? = null,
) {
    val themeTokens = LocalRippoThemeTokens.current
    val registryVersion by WeiboEmoticonRegistry.version.collectAsStateWithLifecycle()
    val annotated = remember(tokens, themeTokens.accent, registryVersion) {
        RichTextAnnotatedBuilder.build(tokens = tokens, accentColor = themeTokens.accent)
    }
    val inlinePhrases = remember(tokens, registryVersion) {
        collectRegisteredEmoticonPhrases(tokens)
    }
    RippoRichText(
        annotated = annotated,
        inlinePhrases = inlinePhrases,
        registryVersion = registryVersion,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        onMentionClick = onMentionClick,
        onTopicClick = onTopicClick,
        onLinkClick = onLinkClick,
    )
}

private fun collectRegisteredEmoticonPhrases(tokens: List<RichTextToken>): List<String> {
    if (tokens.isEmpty()) return emptyList()
    val seen = LinkedHashSet<String>()
    for (token in tokens) {
        if (token is RichTextToken.Emoji) {
            val phrase = token.phrase
            if (WeiboEmoticonRegistry.resolveUrl(phrase) != null) {
                seen += phrase
            }
        }
    }
    return if (seen.isEmpty()) emptyList() else seen.toList()
}

@Composable
private fun RippoRichText(
    annotated: AnnotatedString,
    inlinePhrases: List<String>,
    registryVersion: Int,
    modifier: Modifier,
    style: TextStyle,
    color: Color,
    maxLines: Int,
    overflow: TextOverflow,
    onMentionClick: ((String) -> Unit)?,
    onTopicClick: ((String) -> Unit)?,
    onLinkClick: ((String) -> Unit)?,
) {
    // 回调可能随重组变化：用 rememberUpdatedState 保证 LinkAnnotation 里读到最新闭包。
    val mention by rememberUpdatedState(onMentionClick)
    val topic by rememberUpdatedState(onTopicClick)
    val link by rememberUpdatedState(onLinkClick)
    val linked = remember(annotated) {
        annotated.withRippoLinkAnnotations(
            onMentionClick = { mention?.invoke(it) },
            onTopicClick = { topic?.invoke(it) },
            onLinkClick = { link?.invoke(it) },
        )
    }
    val inlineContent = remember(inlinePhrases, style.fontSize, registryVersion) {
        if (inlinePhrases.isEmpty()) {
            emptyMap()
        } else {
            buildWeiboInlineEmoticonContent(
                phrases = inlinePhrases,
                fontSize = style.fontSize,
            )
        }
    }
    // BasicText + LinkAnnotation（Compose 1.7+）：不再用已弃用的 ClickableText，
    // 只有链接段消费点击，普通正文的点击/长按会透传给外层。
    BasicText(
        text = linked,
        modifier = modifier,
        style = style.copy(color = color),
        maxLines = maxLines,
        overflow = overflow,
        inlineContent = inlineContent,
    )
}
