package dev.rippo.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.sp
import dev.rippo.app.core.designsystem.RippoRichText
import dev.rippo.app.core.richtext.RichTextAnnotatedBuilder
import dev.rippo.app.core.richtext.WeiboEmoticonRegistry
import dev.rippo.app.core.richtext.buildWeiboInlineEmoticonContent
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.WeiboDtoParser
import dev.rippo.app.media.WeiboMediaHeaders
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V6.3 Item #8: 微博表情动态收集、CDN 请求头放行、富文本内联占位与重组回归测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V63WeiboEmoticonTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        WeiboEmoticonRegistry.clearForTest()
    }

    @After
    fun tearDown() {
        WeiboEmoticonRegistry.clearForTest()
    }

    @Test
    fun harvestFromHtml_extractsAllAttributeOrdersAndNormalizesUrls() {
        val html = """
            今天真开心
            <span class="url-icon"><img alt="[笑cry]" src="https://face.t.sinajs.cn/t4/appstyle/expression/ext/normal/4a/2018new_xiaoku_thumb.png" style="width:1em;height:1em;" /></span>
            <span class="url-icon"><img src='http://face.t.sinajs.cn/t4/appstyle/expression/ext/normal/71/2018new_yunbei_org.png' alt='[允悲]'/></span>
            <span class="url-icon"><img alt=[二哈] data-src="https://evil.example/fake.png" src="//h5.sinaimg.cn/m/emoticon/icon/default/d_erha-2f25f313e9.png"></span>
            <span class="url-icon"><img alt="网页链接" src="https://h5.sinaimg.cn/upload/2015/09/25/3/timeline_card_small_web_default.png"/></span>
            <img alt="[坏图]" src="https://evil.example/not-weibo.png"/>
        """.trimIndent()

        val v0 = WeiboEmoticonRegistry.version.value
        val added = WeiboEmoticonRegistry.harvestFromHtml(html)

        assertEquals(3, added)
        assertEquals(v0 + 1, WeiboEmoticonRegistry.version.value)
        assertEquals(
            "https://face.t.sinajs.cn/t4/appstyle/expression/ext/normal/4a/2018new_xiaoku_thumb.png",
            WeiboEmoticonRegistry.resolveUrl("[笑cry]"),
        )
        assertEquals(
            "https://face.t.sinajs.cn/t4/appstyle/expression/ext/normal/71/2018new_yunbei_org.png",
            WeiboEmoticonRegistry.resolveUrl("[允悲]"),
        )
        assertEquals(
            "https://h5.sinaimg.cn/m/emoticon/icon/default/d_erha-2f25f313e9.png",
            WeiboEmoticonRegistry.resolveUrl("[二哈]"),
        )
        assertEquals(
            "https://h5.sinaimg.cn/m/emoticon/icon/default/d_erha-2f25f313e9.png",
            WeiboEmoticonRegistry.resolveUrl("二哈"),
        )
        assertNull(WeiboEmoticonRegistry.resolveUrl("[网页链接]"))
        assertNull(WeiboEmoticonRegistry.resolveUrl("[坏图]"))
    }

    @Test
    fun registerFromConfigJson_parsesNestedAjaxConfigAndPrefersZhCn() {
        val json = """
            {
              "ok": 1,
              "data": {
                "emoticon": {
                  "zh_CN": {
                    "默认": [
                      { "phrase": "[笑cry]", "url": "http://face.t.sinajs.cn/zh_xiaoku.png" },
                      { "phrase": "[淡淡的]", "url": "https://face.t.sinajs.cn/dandande.png" },
                      { "phrase": "[doge]", "url": "//h5.sinaimg.cn/doge.png" },
                      { "phrase": "[非法域]", "url": "https://evil.example/x.png" }
                    ]
                  },
                  "en_US": {
                    "default": [
                      { "phrase": "[笑cry]", "url": "//face.t.sinajs.cn/en_xiaoku.png" }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val added = WeiboEmoticonRegistry.registerFromConfigJson(json)
        assertEquals(3, added)
        assertEquals("https://face.t.sinajs.cn/zh_xiaoku.png", WeiboEmoticonRegistry.resolveUrl("[笑cry]"))
        assertEquals("https://face.t.sinajs.cn/dandande.png", WeiboEmoticonRegistry.resolveUrl("[淡淡的]"))
        assertEquals("https://h5.sinaimg.cn/doge.png", WeiboEmoticonRegistry.resolveUrl("[doge]"))
        assertNull(WeiboEmoticonRegistry.resolveUrl("[非法域]"))
    }

    @Test
    fun stripHtml_harvestsAndPreservesBracketedEmoticonAltText() {
        val html = """太好笑了<img alt="[笑cry]" src="https://face.t.sinajs.cn/xiaoku.png"/><img alt="icon" src="https://h5.sinaimg.cn/icon.png"/>结束"""
        val stripped = WeiboDtoParser.stripHtml(html)

        assertEquals("太好笑了[笑cry]结束", stripped)
        assertEquals("https://face.t.sinajs.cn/xiaoku.png", WeiboEmoticonRegistry.resolveUrl("[笑cry]"))
    }

    @Test
    fun mapStatusObject_harvestsHtmlEvenWhenTextRawIsPresent() {
        val parser = WeiboDtoParser()
        val page = parser.parseAjaxTimeline(
            """
            {
              "ok": 1,
              "statuses": [
                {
                  "idstr": "1001",
                  "text_raw": "无语了[淡淡的]",
                  "text": "无语了<span class=\"url-icon\"><img alt=\"[淡淡的]\" src=\"//face.t.sinajs.cn/dandande.png\" /></span>",
                  "user": { "idstr": "42", "screen_name": "测试" }
                }
              ]
            }
            """.trimIndent(),
        )

        assertEquals("无语了[淡淡的]", page.posts.single().text)
        assertEquals("https://face.t.sinajs.cn/dandande.png", WeiboEmoticonRegistry.resolveUrl("[淡淡的]"))
    }

    @Test
    fun weiboMediaHeaders_allowsSinajsWithRefererAndHttpsUpgrade() {
        assertTrue(WeiboMediaHeaders.isWeiboCdnHost("face.t.sinajs.cn"))
        assertTrue(WeiboMediaHeaders.isWeiboCdnHost("img.t.sinajs.cn"))
        assertTrue(WeiboMediaHeaders.isWeiboCdnHost("sinajs.cn"))
        assertFalse(WeiboMediaHeaders.isWeiboCdnHost("evilsinajs.cn"))

        assertEquals(
            "https://face.t.sinajs.cn/a.png",
            WeiboMediaHeaders.upgradeToHttps("http://face.t.sinajs.cn/a.png"),
        )
        assertEquals(
            "https://face.t.sinajs.cn/a.png",
            WeiboMediaHeaders.upgradeToHttps("//face.t.sinajs.cn/a.png"),
        )

        val headers = WeiboMediaHeaders.headersFor("https://face.t.sinajs.cn/a.png")
        assertEquals("https://weibo.com/", headers["Referer"])
        assertEquals(WeiboMediaHeaders.USER_AGENT, headers["User-Agent"])
        assertFalse(headers.containsKey("Cookie"))
        assertFalse(headers.containsKey("X-XSRF-TOKEN"))
    }

    @Test
    fun richTextAnnotatedBuilder_emitsInlineContentOnlyForRegisteredEmojis() {
        WeiboEmoticonRegistry.register("[笑cry]", "https://face.t.sinajs.cn/xiaoku.png")

        val annotated = RichTextAnnotatedBuilder.buildFromHtml(
            html = "@小明 哈哈[笑cry] 还有[柯基] #话题#",
            accentColor = Color.Blue,
        )

        assertEquals("@小明 哈哈[笑cry] 还有[柯基] #话题#", annotated.text)

        val inlineAnnotations = annotated.getStringAnnotations(
            tag = "androidx.compose.foundation.text.inlineContent",
            start = 0,
            end = annotated.length,
        )
        assertEquals(1, inlineAnnotations.size)
        assertEquals("weibo_emoji:[笑cry]", inlineAnnotations.single().item)

        val mention = annotated.getStringAnnotations(RichTextAnnotatedBuilder.TAG_MENTION, 0, annotated.length)
        assertEquals("小明", mention.single().item)
        val topic = annotated.getStringAnnotations(RichTextAnnotatedBuilder.TAG_TOPIC, 0, annotated.length)
        assertEquals("话题", topic.single().item)

        val inlineMap = buildWeiboInlineEmoticonContent(listOf("[笑cry]", "[柯基]"), fontSize = 15.sp)
        assertEquals(setOf("weibo_emoji:[笑cry]"), inlineMap.keys)
        assertNotNull(inlineMap["weibo_emoji:[笑cry]"])
    }

    @Test
    fun rippoRichText_recomposesWhenRegistryUpdates() {
        composeRule.setContent {
            RippoTheme {
                RippoRichText(html = "无语[淡淡的]")
            }
        }

        // 未注册时为纯文本，不存在内联表情节点。
        composeRule.onNodeWithText("无语[淡淡的]").assertIsDisplayed()
        assertEquals(
            0,
            composeRule.onAllNodes(hasContentDescription("[淡淡的]"), useUnmergedTree = true)
                .fetchSemanticsNodes().size,
        )
        assertEquals(
            0,
            composeRule.onAllNodes(hasText("[淡淡的]", substring = false), useUnmergedTree = true)
                .fetchSemanticsNodes().size,
        )

        composeRule.runOnIdle {
            WeiboEmoticonRegistry.register("[淡淡的]", "https://face.t.sinajs.cn/dandande.png")
        }
        composeRule.waitForIdle()

        // 注册后自动重组并挂载内联表情节点（加载中/成功有 contentDescription，失败回退精确 Text("[淡淡的]")）。
        val hasInlineEmoji =
            composeRule.onAllNodes(hasContentDescription("[淡淡的]"), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodes(hasText("[淡淡的]", substring = false), useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
        assertTrue("注册后 RippoRichText 应重组并渲染内联表情节点", hasInlineEmoji)
    }
}
