package dev.rippo.app.core.richtext

/**
 * 纯 Kotlin 微博富文本解析器（不依赖 Android 框架，支持纯 JVM 单测）。
 * 支持 `<br/>`、`<a>`、`<span class="url-icon">`、HTML 实体解码、
 * `@用户`、`#话题#`、`[表情]` 以及畸形/嵌套 HTML 容错。
 */
object WeiboRichTextParser {

    private const val MAX_EMOJI_CODE_LENGTH = 32
    private val CLASS_TOKEN_SEPARATOR = Regex("\\s+")
    private val KNOWN_HTML_TAGS = setOf(
        "a", "abbr", "b", "blockquote", "br", "code", "div", "em", "i", "img",
        "li", "ol", "p", "pre", "s", "small", "span", "strong", "sub", "sup", "u", "ul",
    )

    fun parse(html: String): List<RichTextToken> {
        if (html.isEmpty()) return emptyList()

        val tokens = mutableListOf<RichTextToken>()
        val length = html.length
        var index = 0

        while (index < length) {
            val tagStart = html.indexOf('<', index)
            if (tagStart < 0) {
                appendPlainSegment(html.substring(index), tokens)
                break
            }

            if (tagStart > index) {
                appendPlainSegment(html.substring(index, tagStart), tokens)
            }

            val tagEnd = findTagEnd(html, tagStart)
            if (tagEnd < 0) {
                // 畸形 HTML：未闭合的 '<' 当作普通文本处理
                appendPlainSegment(html.substring(tagStart), tokens)
                break
            }

            val rawTag = html.substring(tagStart + 1, tagEnd)
            if (!isGenuineTag(rawTag)) {
                appendPlainText("<", tokens)
                index = tagStart + 1
                continue
            }
            val tagName = extractTagName(rawTag)

            when {
                tagName == "br" -> {
                    tokens += RichTextToken.LineBreak
                    index = tagEnd + 1
                }
                tagName == "img" -> {
                    val alt = decodeEntities(extractAttribute(rawTag, "alt").orEmpty()).trim()
                    val className = decodeEntities(extractAttribute(rawTag, "class").orEmpty()).trim()
                    val emojiCode = extractImageEmojiCode(alt, className)
                    if (emojiCode != null) tokens += RichTextToken.Emoji(emojiCode)
                    index = tagEnd + 1
                }
                tagName == "a" && !rawTag.trimStart().startsWith("/") -> {
                    val closeEnd = findClosingTag(html, tagEnd + 1, "a")
                    val innerHtml = if (closeEnd != null) {
                        html.substring(tagEnd + 1, closeEnd.contentEnd)
                    } else {
                        // 未闭合的 <a> 容错：截取到结尾
                        html.substring(tagEnd + 1)
                    }
                    val href = decodeEntities(extractAttribute(rawTag, "href").orEmpty()).trim()
                    val label = extractInnerText(innerHtml).trim()
                    appendAnchorToken(label = label, href = href, out = tokens)
                    index = closeEnd?.afterTag ?: length
                }
                tagName.isEmpty() -> {
                    // 形如 "< " 的孤立 '<'，保留字面量
                    appendPlainText("<", tokens)
                    index = tagStart + 1
                }
                else -> {
                    // 剥离其他普通/嵌套 HTML 标签（如 <span>、<b>、<img>、</p>）
                    index = tagEnd + 1
                }
            }
        }

        return mergeAdjacentPlainText(tokens)
    }

    fun extractPlainText(html: String): String = extractPlainText(parse(html))

    fun extractPlainText(tokens: List<RichTextToken>): String {
        if (tokens.isEmpty()) return ""
        return buildString {
            for (token in tokens) {
                when (token) {
                    is RichTextToken.PlainText -> append(token.text)
                    is RichTextToken.Mention -> append('@').append(token.screenName)
                    is RichTextToken.Topic -> append('#').append(token.tag).append('#')
                    is RichTextToken.Link -> append(token.label)
                    is RichTextToken.Emoji -> append('[').append(token.code).append(']')
                    RichTextToken.LineBreak -> append('\n')
                }
            }
        }
    }

    fun extractTopics(html: String): List<String> = extractTopics(parse(html))

    fun extractTopics(tokens: List<RichTextToken>): List<String> {
        if (tokens.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        for (token in tokens) {
            if (token is RichTextToken.Topic && token.tag.isNotBlank()) {
                seen += token.tag
            }
        }
        return seen.toList()
    }

    private data class ClosingTagMatch(val contentEnd: Int, val afterTag: Int)

    private fun appendAnchorToken(
        label: String,
        href: String,
        out: MutableList<RichTextToken>,
    ) {
        when {
            label.startsWith("@") && label.length > 1 -> {
                val screenName = label.substring(1).trim()
                if (screenName.isNotEmpty()) {
                    out += RichTextToken.Mention(screenName)
                    return
                }
            }
            label.startsWith("#") && label.endsWith("#") && label.length > 2 -> {
                val tag = label.substring(1, label.length - 1).trim()
                if (tag.isNotEmpty()) {
                    out += RichTextToken.Topic(tag)
                    return
                }
            }
        }

        val normalizedHref = if (href.startsWith("//") && isDirectImageUrl("https:$href")) {
            "https:$href"
        } else {
            href
        }
        val safeHref = safeHttpUrlOrNull(normalizedHref)
        if (safeHref != null) {
            val resolvedLabel = label.ifEmpty { safeHref }
            out += RichTextToken.Link(label = resolvedLabel, url = safeHref)
        } else if (label.isNotEmpty()) {
            appendPlainText(label, out)
        }
    }

    private fun extractInnerText(innerHtml: String): String {
        if (innerHtml.isEmpty()) return ""
        val sb = StringBuilder(innerHtml.length)
        var i = 0
        while (i < innerHtml.length) {
            val tagStart = innerHtml.indexOf('<', i)
            if (tagStart < 0) {
                sb.append(decodeEntities(innerHtml.substring(i)))
                break
            }
            if (tagStart > i) {
                sb.append(decodeEntities(innerHtml.substring(i, tagStart)))
            }
            val tagEnd = findTagEnd(innerHtml, tagStart)
            if (tagEnd < 0) {
                sb.append(decodeEntities(innerHtml.substring(tagStart)))
                break
            }
            val rawTag = innerHtml.substring(tagStart + 1, tagEnd)
            if (!isGenuineTag(rawTag)) {
                sb.append('<')
                i = tagStart + 1
                continue
            }
            val tagName = extractTagName(rawTag)
            if (tagName == "br") {
                sb.append(' ')
            } else if (tagName.isEmpty()) {
                sb.append('<')
                i = tagStart + 1
                continue
            }
            i = tagEnd + 1
        }
        return sb.toString()
    }

    private fun appendPlainSegment(rawSegment: String, out: MutableList<RichTextToken>) {
        if (rawSegment.isEmpty()) return
        val decoded = decodeEntities(rawSegment)
        var i = 0
        val len = decoded.length
        while (i < len) {
            val ch = decoded[i]
            if (ch == '\r') {
                if (i + 1 < len && decoded[i + 1] == '\n') i++
                out += RichTextToken.LineBreak
                i++
                continue
            }
            if (ch == '\n') {
                out += RichTextToken.LineBreak
                i++
                continue
            }

            // 识别 @用户
            if (ch == '@') {
                val end = scanMentionEnd(decoded, i + 1)
                if (end > i + 1) {
                    out += RichTextToken.Mention(decoded.substring(i + 1, end))
                    i = end
                    continue
                }
            }

            // 识别 #话题#（忽略紧跟在 & 后的 HTML 数字实体前缀 &#）
            if (ch == '#' && (i == 0 || decoded[i - 1] != '&')) {
                val close = findClosingCharOnLine(decoded, '#', i + 1)
                if (close > i + 1) {
                    val tag = decoded.substring(i + 1, close)
                    if (tag.isNotBlank()) {
                        out += RichTextToken.Topic(tag)
                        i = close + 1
                        continue
                    }
                }
            }

            // 识别 [表情]
            if (ch == '[') {
                val close = findClosingBracket(decoded, i + 1)
                if (close > i + 1) {
                    val code = decoded.substring(i + 1, close)
                    if (code.isNotBlank()) {
                        out += RichTextToken.Emoji(code)
                        i = close + 1
                        continue
                    }
                }
            }

            val nextSpecial = findNextInlineSpecial(decoded, i + 1)
            appendPlainText(decoded.substring(i, nextSpecial), out)
            i = nextSpecial
        }
    }

    private fun scanMentionEnd(text: String, start: Int): Int {
        var i = start
        while (i < text.length) {
            val ch = text[i]
            if (ch.isLetterOrDigit() || ch == '_' || ch == '-') {
                i++
            } else {
                break
            }
        }
        return i
    }

    private fun findClosingCharOnLine(text: String, target: Char, start: Int): Int {
        var i = start
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\n' || ch == '\r') return -1
            if (ch == target && !(target == '#' && i > 0 && text[i - 1] == '&')) return i
            i++
        }
        return -1
    }

    private fun findClosingBracket(text: String, start: Int): Int {
        val limit = minOf(text.length, start + MAX_EMOJI_CODE_LENGTH)
        var i = start
        while (i < limit) {
            val ch = text[i]
            if (ch == '\n' || ch == '\r' || ch == '[') return -1
            if (ch == ']') return i
            i++
        }
        return -1
    }

    private fun findNextInlineSpecial(text: String, start: Int): Int {
        var i = start
        while (i < text.length) {
            when (text[i]) {
                '\r', '\n', '@', '#', '[' -> return i
                else -> i++
            }
        }
        return text.length
    }

    private fun appendPlainText(text: String, out: MutableList<RichTextToken>) {
        if (text.isEmpty()) return
        val last = out.lastOrNull()
        if (last is RichTextToken.PlainText) {
            out[out.lastIndex] = RichTextToken.PlainText(last.text + text)
        } else {
            out += RichTextToken.PlainText(text)
        }
    }

    private fun mergeAdjacentPlainText(tokens: List<RichTextToken>): List<RichTextToken> {
        if (tokens.size <= 1) return tokens
        val merged = ArrayList<RichTextToken>(tokens.size)
        for (token in tokens) {
            val last = merged.lastOrNull()
            if (token is RichTextToken.PlainText && last is RichTextToken.PlainText) {
                merged[merged.lastIndex] = RichTextToken.PlainText(last.text + token.text)
            } else {
                merged += token
            }
        }
        return merged
    }

    private val IMAGE_EXTENSIONS = setOf(
        ".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp", ".heic", ".avif",
    )
    private val NON_IMAGE_EXTENSIONS = setOf(
        ".mp4", ".mov", ".m3u8", ".webm", ".flv", ".avi", ".mp3", ".wav",
        ".js", ".css", ".html", ".htm", ".json", ".xml", ".pdf", ".zip", ".txt",
    )
    private val WEIBOCDN_IMAGE_PATH_HINTS = listOf(
        "/large/", "/mw", "/orj", "/bmiddle/", "/thumbnail/", "/wap",
    )

    /**
     * 判断链接是否为可直接用图片查看器打开的直链（`*.sinaimg.cn`、`*.sinaimg.com`、
     * 非视频子域的 `*.weibocdn.com` 图片路径，以及常见图片扩展名 URL）。
     * 支持 `http://`、`https://` 与协议相对 `//`；拒绝非 http(s) scheme 与伪造后缀域名。
     */
    fun isDirectImageUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val normalized = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
        val safeUrl = safeHttpUrlOrNull(normalized) ?: return false
        val schemeEnd = safeUrl.indexOf("://")
        if (schemeEnd < 0) return false
        val afterScheme = safeUrl.substring(schemeEnd + 3)
        val authorityEnd = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }
            .let { if (it < 0) afterScheme.length else it }
        val authority = afterScheme.substring(0, authorityEnd)
        if (authority.isEmpty() || authority.contains('@')) return false
        val host = authority.substringBefore(':').lowercase()
        if (host.isEmpty()) return false

        val pathAndTail = afterScheme.substring(authorityEnd)
        val pathEnd = pathAndTail.indexOfFirst { it == '?' || it == '#' }
            .let { if (it < 0) pathAndTail.length else it }
        val path = pathAndTail.substring(0, pathEnd).lowercase()

        if (NON_IMAGE_EXTENSIONS.any { path.endsWith(it) }) return false
        if (IMAGE_EXTENSIONS.any { path.endsWith(it) }) return true
        if (
            host == "sinaimg.cn" || host.endsWith(".sinaimg.cn") ||
            host == "sinaimg.com" || host.endsWith(".sinaimg.com")
        ) {
            return true
        }
        val isWeiboCdn = host == "weibocdn.com" || host.endsWith(".weibocdn.com")
        val isVideoHost = host.startsWith("f.video.") ||
            host.startsWith("video.") ||
            host.contains(".video.")
        if (isWeiboCdn && !isVideoHost && WEIBOCDN_IMAGE_PATH_HINTS.any { path.contains(it) }) {
            return true
        }
        return false
    }

    internal fun safeHttpUrlOrNull(url: String): String? {
        val trimmed = url.trim()
        // 仅放行干净的 http/https：拒绝任何内部空白、控制字符、DEL 与反斜杠，防止绕过 scheme 白名单。
        if (
            trimmed.isEmpty() ||
            trimmed.any { it <= ' ' || it == '\u007F' || it == '\\' || it.isWhitespace() }
        ) {
            return null
        }
        val rest = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
            else -> return null
        }
        return if (rest.isNotEmpty() && !rest.startsWith("/")) trimmed else null
    }

    private fun extractImageEmojiCode(alt: String, className: String): String? {
        if (alt.length > 2 && alt.startsWith('[') && alt.endsWith(']')) {
            val code = alt.substring(1, alt.length - 1).trim()
            if (code.isNotEmpty()) return code
        }
        val hasFaceClass = className
            .split(CLASS_TOKEN_SEPARATOR)
            .any { it.equals("face", ignoreCase = true) }
        if (hasFaceClass) {
            val code = alt.removeSurrounding("[", "]").trim()
            if (code.isNotEmpty()) return code
        }
        return null
    }

    private fun isGenuineTag(rawTag: String): Boolean {
        if (rawTag.isEmpty()) return false
        val closing = rawTag[0] == '/'
        val nameStart = if (closing) 1 else 0
        if (nameStart >= rawTag.length || !isAsciiLetter(rawTag[nameStart])) return false

        var index = nameStart + 1
        while (index < rawTag.length && isTagNamePart(rawTag[index])) index++
        val tagName = rawTag.substring(nameStart, index).lowercase()
        val remainder = rawTag.substring(index)

        if (closing) return tagName in KNOWN_HTML_TAGS && remainder.isBlank()
        if (remainder.isBlank() || remainder.trim() == "/") {
            return tagName in KNOWN_HTML_TAGS
        }
        if (!remainder[0].isWhitespace()) return false
        return hasBalancedAttributes(remainder)
    }

    private fun hasBalancedAttributes(fragment: String): Boolean {
        var index = 0
        var sawAttribute = false
        while (index < fragment.length) {
            val beforeWhitespace = index
            while (index < fragment.length && fragment[index].isWhitespace()) index++
            if (index >= fragment.length) break

            if (fragment[index] == '/') {
                index++
                while (index < fragment.length && fragment[index].isWhitespace()) index++
                return sawAttribute && index == fragment.length
            }
            if (sawAttribute && index == beforeWhitespace) return false
            if (!isAttributeNameStart(fragment[index])) return false

            sawAttribute = true
            index++
            while (index < fragment.length && isAttributeNamePart(fragment[index])) index++

            val afterName = index
            var equalsIndex = index
            while (equalsIndex < fragment.length && fragment[equalsIndex].isWhitespace()) equalsIndex++
            if (equalsIndex >= fragment.length || fragment[equalsIndex] != '=') {
                index = afterName
                continue
            }

            index = equalsIndex + 1
            while (index < fragment.length && fragment[index].isWhitespace()) index++
            if (index >= fragment.length) return false

            val quote = fragment[index]
            if (quote == '"' || quote == '\'') {
                index++
                while (index < fragment.length && fragment[index] != quote) index++
                if (index >= fragment.length) return false
                index++
            } else {
                val valueStart = index
                while (
                    index < fragment.length &&
                    !fragment[index].isWhitespace() &&
                    fragment[index] != '"' &&
                    fragment[index] != '\'' &&
                    fragment[index] != '<'
                ) {
                    index++
                }
                if (index == valueStart) return false
                if (
                    index < fragment.length &&
                    (fragment[index] == '"' || fragment[index] == '\'' || fragment[index] == '<')
                ) {
                    return false
                }
            }
        }
        return sawAttribute
    }

    private fun isAsciiLetter(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z'

    private fun isTagNamePart(ch: Char): Boolean =
        isAsciiLetter(ch) || ch in '0'..'9' || ch == '-'

    private fun isAttributeNameStart(ch: Char): Boolean =
        isAsciiLetter(ch) || ch == '_' || ch == ':'

    private fun isAttributeNamePart(ch: Char): Boolean =
        isAttributeNameStart(ch) || ch in '0'..'9' || ch == '-' || ch == '.'

    private fun findTagEnd(html: String, tagStart: Int): Int {
        var quote: Char? = null
        var i = tagStart + 1
        while (i < html.length) {
            val ch = html[i]
            if (quote != null) {
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '"', '\'' -> quote = ch
                    '>' -> return i
                    '<' -> return -1 // 遇到新 '<' 说明前一个标签未闭合
                }
            }
            i++
        }
        return -1
    }

    private fun extractTagName(rawTag: String): String {
        val trimmed = rawTag.trim()
        if (trimmed.isEmpty()) return ""
        val start = if (trimmed.startsWith("/")) 1 else 0
        var end = start
        while (end < trimmed.length) {
            val ch = trimmed[end]
            if (ch.isLetterOrDigit()) end++ else break
        }
        return trimmed.substring(start, end).lowercase()
    }

    private fun findClosingTag(html: String, fromIndex: Int, tagName: String): ClosingTagMatch? {
        var i = fromIndex
        while (i < html.length) {
            val lt = html.indexOf('<', i)
            if (lt < 0) return null
            val gt = findTagEnd(html, lt)
            if (gt < 0) return null
            val raw = html.substring(lt + 1, gt)
            if (raw.startsWith("/") && isGenuineTag(raw)) {
                val name = extractTagName(raw)
                if (name == tagName) {
                    return ClosingTagMatch(contentEnd = lt, afterTag = gt + 1)
                }
            }
            i = gt + 1
        }
        return null
    }

    private fun extractAttribute(rawTag: String, attrName: String): String? {
        var i = 0
        val len = rawTag.length
        while (i < len) {
            while (i < len && rawTag[i].isWhitespace()) i++
            if (i >= len) break
            if (rawTag[i] == '/') { i++; continue }

            val nameStart = i
            while (i < len && !rawTag[i].isWhitespace() && rawTag[i] != '=' && rawTag[i] != '/') {
                i++
            }
            if (i == nameStart) { i++; continue }
            val currentName = rawTag.substring(nameStart, i).lowercase()
            while (i < len && rawTag[i].isWhitespace()) i++

            if (i < len && rawTag[i] == '=') {
                i++
                while (i < len && rawTag[i].isWhitespace()) i++
                if (i >= len) break

                val quote = rawTag[i]
                val value = if (quote == '"' || quote == '\'') {
                    i++
                    val valStart = i
                    val valEnd = rawTag.indexOf(quote, i)
                    if (valEnd < 0) {
                        i = len
                        rawTag.substring(valStart)
                    } else {
                        i = valEnd + 1
                        rawTag.substring(valStart, valEnd)
                    }
                } else {
                    val valStart = i
                    while (i < len && !rawTag[i].isWhitespace() && rawTag[i] != '/') i++
                    rawTag.substring(valStart, i)
                }

                if (currentName == attrName.lowercase()) return value
            }
        }
        return null
    }

    internal fun decodeEntities(input: String): String {
        if (!input.contains('&')) return input
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val amp = input.indexOf('&', i)
            if (amp < 0) {
                sb.append(input, i, input.length)
                break
            }
            if (amp > i) sb.append(input, i, amp)

            val semi = input.indexOf(';', amp + 1)
            if (semi > amp + 1 && semi - amp <= 16) {
                val decoded = decodeSingleEntity(input.substring(amp + 1, semi))
                if (decoded != null) {
                    sb.append(decoded)
                    i = semi + 1
                    continue
                }
            }
            sb.append('&')
            i = amp + 1
        }
        return sb.toString()
    }

    private fun decodeSingleEntity(body: String): String? {
        return when (body) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            "nbsp" -> "\u00A0"
            else -> if (body.startsWith("#")) decodeNumericEntity(body.substring(1)) else null
        }
    }

    private fun decodeNumericEntity(numPart: String): String? {
        if (numPart.isEmpty()) return null
        val codePoint = if (numPart[0] == 'x' || numPart[0] == 'X') {
            numPart.substring(1).toIntOrNull(16)
        } else {
            numPart.toIntOrNull(10)
        } ?: return null

        if (
            !Character.isValidCodePoint(codePoint) ||
            codePoint == 0 ||
            codePoint in 0xD800..0xDFFF
        ) {
            return null
        }
        return String(Character.toChars(codePoint))
    }
}
