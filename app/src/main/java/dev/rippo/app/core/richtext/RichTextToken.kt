package dev.rippo.app.core.richtext

/**
 * 微博富文本解析后的结构化片段，纯 Kotlin 无平台依赖。
 */
sealed interface RichTextToken {
    data class PlainText(val text: String) : RichTextToken
    data class Mention(val screenName: String) : RichTextToken
    data class Topic(val tag: String) : RichTextToken
    data class Link(val label: String, val url: String) : RichTextToken
    data class Emoji(val code: String) : RichTextToken {
        /** 完整方括号表情短语，如 `"[笑cry]"`。 */
        val phrase: String get() = "[$code]"
    }
    data object LineBreak : RichTextToken
}
