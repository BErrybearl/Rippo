package dev.rippo.app.core.richtext

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

class WeiboRichTextParserTest {

    @Test
    fun `empty and blank strings`() {
        assertEquals(emptyList<RichTextToken>(), WeiboRichTextParser.parse(""))
        assertEquals("", WeiboRichTextParser.extractPlainText(""))
        assertEquals(emptyList<String>(), WeiboRichTextParser.extractTopics(""))

        assertEquals(listOf(RichTextToken.PlainText("   ")), WeiboRichTextParser.parse("   "))
        assertEquals("   ", WeiboRichTextParser.extractPlainText("   "))
    }

    @Test
    fun `decodes named and numeric html entities`() {
        val html = "A &amp; B &lt; C &gt; D &quot;E&quot; &#39;F&#39; &apos;G&apos; X&nbsp;Y &#65; &#x42; &#x1F600;"
        val expected = "A & B < C > D \"E\" 'F' 'G' X\u00A0Y A B \uD83D\uDE00"
        assertEquals(listOf(RichTextToken.PlainText(expected)), WeiboRichTextParser.parse(html))
        assertEquals(expected, WeiboRichTextParser.extractPlainText(html))
    }

    @Test
    fun `keeps unknown or malformed entities literal`() {
        val html = "x &unknown; y &#xZZ; z &# ; &"
        assertEquals(listOf(RichTextToken.PlainText(html)), WeiboRichTextParser.parse(html))
    }

    @Test
    fun `parses br variants and newline characters`() {
        val html = "一<br>二<br/>三<br />四\r\n五\n六\r七<BR>八"
        assertEquals(
            listOf(
                RichTextToken.PlainText("一"),
                RichTextToken.LineBreak,
                RichTextToken.PlainText("二"),
                RichTextToken.LineBreak,
                RichTextToken.PlainText("三"),
                RichTextToken.LineBreak,
                RichTextToken.PlainText("四"),
                RichTextToken.LineBreak,
                RichTextToken.PlainText("五"),
                RichTextToken.LineBreak,
                RichTextToken.PlainText("六"),
                RichTextToken.LineBreak,
                RichTextToken.PlainText("七"),
                RichTextToken.LineBreak,
                RichTextToken.PlainText("八"),
            ),
            WeiboRichTextParser.parse(html),
        )
        assertEquals("一\n二\n三\n四\n五\n六\n七\n八", WeiboRichTextParser.extractPlainText(html))
    }

    @Test
    fun `parses plain text mentions including unicode names`() {
        val html = "你好 @张三 和 @alice_01，还有 @Bob-2!"
        assertEquals(
            listOf(
                RichTextToken.PlainText("你好 "),
                RichTextToken.Mention("张三"),
                RichTextToken.PlainText(" 和 "),
                RichTextToken.Mention("alice_01"),
                RichTextToken.PlainText("，还有 "),
                RichTextToken.Mention("Bob-2"),
                RichTextToken.PlainText("!"),
            ),
            WeiboRichTextParser.parse(html),
        )
    }

    @Test
    fun `parses anchor mentions and anchor topics`() {
        val html = "<a href=\"/n/RippoDev\">@RippoDev</a> 发布了 <a href=\"https://m.weibo.cn/k/Rippo\">#Rippo#</a>"
        val tokens = WeiboRichTextParser.parse(html)
        assertEquals(
            listOf(
                RichTextToken.Mention("RippoDev"),
                RichTextToken.PlainText(" 发布了 "),
                RichTextToken.Topic("Rippo"),
            ),
            tokens,
        )
        assertEquals(listOf("Rippo"), WeiboRichTextParser.extractTopics(tokens))
        assertEquals("@RippoDev 发布了 #Rippo#", WeiboRichTextParser.extractPlainText(tokens))
    }

    @Test
    fun `parses topics and deduplicates extracted topic list`() {
        val html = "#安卓原生# 今日分享 #开源项目# 再提一次 #安卓原生# 以及 #未闭合话题"
        val tokens = WeiboRichTextParser.parse(html)
        assertEquals(
            listOf(
                RichTextToken.Topic("安卓原生"),
                RichTextToken.PlainText(" 今日分享 "),
                RichTextToken.Topic("开源项目"),
                RichTextToken.PlainText(" 再提一次 "),
                RichTextToken.Topic("安卓原生"),
                RichTextToken.PlainText(" 以及 #未闭合话题"),
            ),
            tokens,
        )
        assertEquals(listOf("安卓原生", "开源项目"), WeiboRichTextParser.extractTopics(tokens))
    }

    @Test
    fun `parses anchor links with url-icon and surl-text nested spans`() {
        val html = """
            点击查看 <a data-url="http://t.cn/A6test" href="https://example.com/a?x=1&amp;y=2" target="_blank"><span class="url-icon"><img style="width: 1em;" src="https://h5.sinaimg.cn/upload/2015/09/25/3/timeline_card_small_web_default.png"/></span><span class="surl-text">网页链接</span></a> 详情
        """.trimIndent()

        assertEquals(
            listOf(
                RichTextToken.PlainText("点击查看 "),
                RichTextToken.Link(label = "网页链接", url = "https://example.com/a?x=1&y=2"),
                RichTextToken.PlainText(" 详情"),
            ),
            WeiboRichTextParser.parse(html),
        )
    }

    @Test
    fun `parses image markup as emoji`() {
        val html = """<img class="face" alt="[doge]">"""
        assertEquals(listOf(RichTextToken.Emoji("doge")), WeiboRichTextParser.parse(html))
        assertEquals("[doge]", WeiboRichTextParser.extractPlainText(html))
    }

    @Test
    fun `matches face class by token so surface is not treated as emoji`() {
        val html = """前<img class="surface" alt="surface"><img class="icon face-sm" alt="smile">后<img class="icon FACE" alt="doge">"""
        assertEquals(
            listOf(
                RichTextToken.PlainText("前后"),
                RichTextToken.Emoji("doge"),
            ),
            WeiboRichTextParser.parse(html),
        )
        assertEquals("前后[doge]", WeiboRichTextParser.extractPlainText(html))
    }

    @Test
    fun `blocks unsafe anchor url schemes`() {
        val html = listOf(
            """<a href="javascript:alert(1)">脚本</a>""",
            """<a href="intent://scan/#Intent;scheme=zxing;end">打开</a>""",
            """<a href="data:text/html,test">数据</a>""",
            """<a href="file:///tmp/a">文件</a>""",
            """<a href="https://example.com">安全</a>""",
        ).joinToString(" ")
        val tokens = WeiboRichTextParser.parse(html)
        assertEquals(
            listOf(
                RichTextToken.PlainText("脚本 打开 数据 文件 "),
                RichTextToken.Link(label = "安全", url = "https://example.com"),
            ),
            tokens,
        )
        assertTrue(
            tokens.filterIsInstance<RichTextToken.Link>().all {
                it.url.startsWith("https://") || it.url.startsWith("http://")
            },
        )
    }

    @Test
    fun `preserves less than and greater than in plain text`() {
        val html = "1 < 2 and 3 > 2"
        assertEquals(listOf(RichTextToken.PlainText(html)), WeiboRichTextParser.parse(html))
        assertEquals(html, WeiboRichTextParser.extractPlainText(html))
    }

    @Test
    fun `rejects surrogate numeric entities`() {
        val html = "&#55296; &#xD800; &#xDFFF;"
        assertEquals(listOf(RichTextToken.PlainText(html)), WeiboRichTextParser.parse(html))
    }

    @Test
    fun `parses emoji codes and ignores unclosed brackets`() {
        val html = "开心[doge] 捂脸[允悲] 普通[未闭合"
        assertEquals(
            listOf(
                RichTextToken.PlainText("开心"),
                RichTextToken.Emoji("doge"),
                RichTextToken.PlainText(" 捂脸"),
                RichTextToken.Emoji("允悲"),
                RichTextToken.PlainText(" 普通[未闭合"),
            ),
            WeiboRichTextParser.parse(html),
        )
    }

    @Test
    fun `handles nested tags and malformed html safely`() {
        val html = "<div><span><b>加粗</b></span> <a href='https://example.com'>未闭合链接 &amp; < 文本"
        val tokens = WeiboRichTextParser.parse(html)
        assertTrue(tokens.isNotEmpty())
        assertEquals(
            listOf(
                RichTextToken.PlainText("加粗 "),
                RichTextToken.Link(label = "未闭合链接 & < 文本", url = "https://example.com"),
            ),
            tokens,
        )
    }

    @Test(timeout = 3000)
    fun `self-closing tags without target attribute terminate quickly`() {
        val cases = listOf(
            """<img alt="[doge]" src="https://face.t.sinajs.cn/x.png" />""",
            """<img src="x"/>""",
            """<img src="x" />""",
            """<a href="https://weibo.com" />""",
            """<a name="anchor-only" />正文</a>""",
            """<img width="20" height="20" />""",
            """<img src="x" alt="[doge]"/>""",
        )
        val elapsedMs = measureTimeMillis {
            repeat(200) {
                for (html in cases) {
                    WeiboRichTextParser.parse(html)
                    WeiboRichTextParser.extractPlainText(html)
                }
            }
        }
        assertTrue("自闭合标签解析耗时异常: ${elapsedMs}ms", elapsedMs < 2000L)

        assertEquals(
            listOf(RichTextToken.Emoji("doge")),
            WeiboRichTextParser.parse("""<img alt="[doge]" src="https://face.t.sinajs.cn/x.png" />"""),
        )
        assertEquals(emptyList<RichTextToken>(), WeiboRichTextParser.parse("""<img src="x"/>"""))
        assertEquals(
            listOf(RichTextToken.Link(label = "https://weibo.com", url = "https://weibo.com")),
            WeiboRichTextParser.parse("""<a href="https://weibo.com" />"""),
        )
        assertEquals(
            listOf(RichTextToken.PlainText("正文")),
            WeiboRichTextParser.parse("""<a name="anchor-only" />正文</a>"""),
        )
    }

    @Test
    fun `safeHttpUrlOrNull rejects control whitespace backslash and non-http schemes`() {
        assertEquals("https://example.com/a?x=1&y=2", WeiboRichTextParser.safeHttpUrlOrNull(" https://example.com/a?x=1&y=2 "))
        assertEquals("http://example.com", WeiboRichTextParser.safeHttpUrlOrNull("http://example.com"))
        assertEquals("HTTPS://EXAMPLE.COM/a", WeiboRichTextParser.safeHttpUrlOrNull("HTTPS://EXAMPLE.COM/a"))

        val unsafe = listOf(
            "",
            "   ",
            "sinaweibo://weibo.com/post/1",
            "intent://scan/#Intent;scheme=zxing;end",
            "file:///android_asset/a.html",
            "javascript:alert(1)",
            "tel:10086",
            "data:text/html,hello",
            "https://",
            "http:///path-only",
            "https://example.com\n.evil",
            "https://exa mple.com/page",
            "https://example.com\tpath",
            "java\u0000script:alert(1)",
            "https://example.com\\@evil.com",
            "https://evil.com\\@example.com",
            "https://example.com\u007F",
        )
        for (url in unsafe) {
            assertNull("应拒绝链接: $url", WeiboRichTextParser.safeHttpUrlOrNull(url))
        }
    }
}
