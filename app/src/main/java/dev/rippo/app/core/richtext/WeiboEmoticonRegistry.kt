package dev.rippo.app.core.richtext

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.rippo.app.media.WeiboMediaHeaders
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * 线程安全的微博表情 CDN 映射表（零内置 PNG 体积，运行时动态收集）。
 *
 * 数据来源：
 * 1. [harvestFromHtml]：解析微博接口 HTML 中的 `<img alt="[xxx]" src="...">`，即时生效；
 * 2. [registerFromConfigJson]：解析官方公开 `GET https://weibo.com/ajax/statuses/config`
 *    （及同构 `m.weibo.cn/api/config`）返回的 `data.emoticon`，覆盖仅含 `text_raw` 的帖子/评论。
 *
 * 每当有新增或变更条目时，[version] 递增，订阅中的 [dev.rippo.app.core.designsystem.RippoRichText]
 * 会自动重组并切换为内联图片渲染。
 */
object WeiboEmoticonRegistry {

    const val INLINE_EMOJI_ID_PREFIX = "weibo_emoji:"
    private const val MAX_PHRASE_CONTENT_LENGTH = 32
    private const val MAX_CONFIG_DEPTH = 8

    private val entries = ConcurrentHashMap<String, String>()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private val IMG_TAG_REGEX = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val ALT_ATTR_REGEX = Regex(
        """(?<![\w-])alt\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""",
        RegexOption.IGNORE_CASE,
    )
    private val SRC_ATTR_REGEX = Regex(
        """(?<![\w-])src\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""",
        RegexOption.IGNORE_CASE,
    )

    private val configJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /** 将 `"[笑cry]"` 或 `"笑cry"` 归一化为 `"[笑cry]"`；非法/空串返回 null。 */
    fun normalizePhrase(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val inner = if (trimmed.startsWith('[') && trimmed.endsWith(']')) {
            if (trimmed.length < 3) return null
            trimmed.substring(1, trimmed.length - 1).trim()
        } else {
            trimmed
        }
        if (inner.isEmpty() || inner.length > MAX_PHRASE_CONTENT_LENGTH) return null
        if (inner.any { it == '[' || it == ']' || it == '\n' || it == '\r' }) return null
        return "[$inner]"
    }

    /** 仅接受可升级为 `https://` 且命中微博 CDN 域名的表情图片链接。 */
    fun normalizeEmoticonUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it <= ' ' || it == '\u007F' || it == '\\' }) return null
        val upgraded = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            else -> return null
        }
        return upgraded.takeIf { WeiboMediaHeaders.isWeiboCdnUrl(it) }
    }

    fun inlineEmoticonId(phrase: String): String {
        val normalized = normalizePhrase(phrase) ?: phrase
        return "$INLINE_EMOJI_ID_PREFIX$normalized"
    }

    fun resolveUrl(phrase: String): String? {
        if (phrase.isEmpty()) return null
        entries[phrase]?.let { return it }
        val normalized = normalizePhrase(phrase) ?: return null
        return entries[normalized]
    }

    fun register(phrase: String, url: String): Boolean {
        val normalizedPhrase = normalizePhrase(phrase) ?: return false
        val normalizedUrl = normalizeEmoticonUrl(url) ?: return false
        val previous = entries.put(normalizedPhrase, normalizedUrl)
        if (previous != normalizedUrl) {
            _version.update { it + 1 }
            return true
        }
        return false
    }

    fun registerAll(mappings: Map<String, String>): Int {
        if (mappings.isEmpty()) return 0
        var changed = 0
        for ((phrase, url) in mappings) {
            val normalizedPhrase = normalizePhrase(phrase) ?: continue
            val normalizedUrl = normalizeEmoticonUrl(url) ?: continue
            val previous = entries.put(normalizedPhrase, normalizedUrl)
            if (previous != normalizedUrl) changed++
        }
        if (changed > 0) {
            _version.update { it + 1 }
        }
        return changed
    }

    /**
     * 从微博原生 HTML 中提取所有 `<img ... alt="[phrase]" ... src="...">` 映射
     * （兼容 `alt` 在前或 `src` 在前、单引号/双引号/无引号、`//` 协议相对及 `http://`）。
     */
    fun harvestFromHtml(rawHtml: String): Int {
        if (rawHtml.isEmpty() || !rawHtml.contains("<img", ignoreCase = true)) return 0
        val discovered = LinkedHashMap<String, String>()
        for (tagMatch in IMG_TAG_REGEX.findAll(rawHtml)) {
            val tag = tagMatch.value
            val rawAlt = ALT_ATTR_REGEX.find(tag)?.firstNonNullGroup()?.let(::decodeBasicEntities)?.trim()
                ?: continue
            if (!rawAlt.startsWith('[') || !rawAlt.endsWith(']') || rawAlt.length < 3) continue
            val rawSrc = SRC_ATTR_REGEX.find(tag)?.firstNonNullGroup()?.let(::decodeBasicEntities)?.trim()
                ?: continue
            val phrase = normalizePhrase(rawAlt) ?: continue
            val url = normalizeEmoticonUrl(rawSrc) ?: continue
            discovered[phrase] = url
        }
        return registerAll(discovered)
    }

    /**
     * 解析 `https://weibo.com/ajax/statuses/config`（或同构 `m.weibo.cn/api/config`）JSON，
     * 提取 `data.emoticon` 下所有 `{ "phrase": "[笑cry]", "url": "https://face.t.sinajs.cn/..." }`。
     * 若存在 `zh_CN` 分支则最后写入以保证简体中文优先。
     */
    fun registerFromConfigJson(json: String): Int {
        if (json.isBlank()) return 0
        val root = runCatching { configJson.parseToJsonElement(json) }.getOrNull() ?: return 0
        val rootObj = root as? JsonObject ?: return 0
        val dataObj = rootObj["data"] as? JsonObject
        val emoticonRoot = dataObj?.get("emoticon")
            ?: dataObj?.get("emoticons")
            ?: rootObj["emoticon"]
            ?: rootObj["emoticons"]
            ?: return 0

        val discovered = LinkedHashMap<String, String>()
        collectEmoticons(emoticonRoot, depth = 0, out = discovered)
        return registerAll(discovered)
    }

    /** 从任意包含 `<img ... alt="[xxx]">` 的 HTML 中替换为 `[xxx]`，非表情图剥离。 */
    fun replaceEmoticonImagesWithAlt(html: String): String {
        if (html.isEmpty() || !html.contains("<img", ignoreCase = true)) return html
        return IMG_TAG_REGEX.replace(html) { match ->
            val rawAlt = ALT_ATTR_REGEX.find(match.value)?.firstNonNullGroup()?.let(::decodeBasicEntities)?.trim()
                ?: return@replace ""
            if (rawAlt.startsWith('[') && rawAlt.endsWith(']') && rawAlt.length >= 3) {
                rawAlt
            } else {
                ""
            }
        }
    }

    internal fun clearForTest() {
        entries.clear()
        _version.value = 0
    }

    private fun collectEmoticons(
        element: JsonElement,
        depth: Int,
        out: MutableMap<String, String>,
    ) {
        if (depth > MAX_CONFIG_DEPTH) return
        when (element) {
            is JsonArray -> {
                for (item in element) {
                    collectEmoticons(item, depth + 1, out)
                }
            }
            is JsonObject -> {
                val rawPhrase = element.stringOrNull("phrase")
                    ?: element.stringOrNull("value")?.takeIf { it.startsWith('[') && it.endsWith(']') }
                val rawUrl = element.stringOrNull("url")
                if (!rawPhrase.isNullOrBlank() && !rawUrl.isNullOrBlank()) {
                    val phrase = normalizePhrase(rawPhrase)
                    val url = normalizeEmoticonUrl(rawUrl)
                    if (phrase != null && url != null) {
                        out[phrase] = url
                    }
                    return
                }
                if (element.containsKey("zh_CN")) {
                    for ((key, value) in element) {
                        if (key != "zh_CN") {
                            collectEmoticons(value, depth + 1, out)
                        }
                    }
                    element["zh_CN"]?.let { collectEmoticons(it, depth + 1, out) }
                } else {
                    for (value in element.values) {
                        collectEmoticons(value, depth + 1, out)
                    }
                }
            }
            else -> Unit
        }
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun MatchResult.firstNonNullGroup(): String? =
        groupValues.drop(1).firstOrNull { it.isNotEmpty() }

    private fun decodeBasicEntities(input: String): String {
        if (!input.contains('&')) return input
        return input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
    }
}

/**
 * 为给定的表情短语集合构建 Compose [InlineTextContent] 映射表。
 * 供 `RippoRichText` 及详情页楼中楼等富文本区域复用。
 */
fun buildWeiboInlineEmoticonContent(
    phrases: Collection<String>,
    fontSize: TextUnit = TextUnit.Unspecified,
): Map<String, InlineTextContent> {
    if (phrases.isEmpty()) return emptyMap()
    val result = LinkedHashMap<String, InlineTextContent>(phrases.size)
    for (rawPhrase in phrases) {
        val phrase = WeiboEmoticonRegistry.normalizePhrase(rawPhrase) ?: continue
        val url = WeiboEmoticonRegistry.resolveUrl(phrase) ?: continue
        val id = WeiboEmoticonRegistry.inlineEmoticonId(phrase)
        if (result.containsKey(id)) continue
        result[id] = InlineTextContent(
            placeholder = Placeholder(
                width = 1.22.em,
                height = 1.22.em,
                placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
            ),
            children = {
                WeiboInlineEmoticon(phrase = phrase, url = url, fontSize = fontSize)
            },
        )
    }
    return result
}

@Composable
private fun WeiboInlineEmoticon(
    phrase: String,
    url: String,
    fontSize: TextUnit,
) {
    var imageLoaded by remember(url) { mutableStateOf(false) }
    var imageFailed by remember(url) { mutableStateOf(false) }
    val fallbackSize = if (fontSize.isSpecified) fontSize * 0.48f else 7.sp
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        if (!imageLoaded || imageFailed) {
            Text(
                text = phrase,
                fontSize = fallbackSize,
                lineHeight = fallbackSize,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
        }
        if (!imageFailed) {
            AsyncImage(
                model = url,
                contentDescription = phrase,
                contentScale = ContentScale.Fit,
                onSuccess = {
                    imageLoaded = true
                    imageFailed = false
                },
                onError = {
                    imageFailed = true
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
