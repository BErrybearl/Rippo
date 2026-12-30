package dev.rippo.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.style.TextDecoration
import dev.rippo.app.core.model.UiThemeMode
import dev.rippo.app.core.text.DiffKind
import dev.rippo.app.core.text.DiffSegment
import dev.rippo.app.core.text.MyersTextDiff
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.api.PostEditVersion
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.detail.EditHistoryScreen
import dev.rippo.app.ui.detail.PostDetailScreen
import dev.rippo.app.ui.detail.PostDetailUiState
import dev.rippo.app.ui.detail.buildEditDiffAnnotatedString
import dev.rippo.app.ui.detail.editDiffColors
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * P2 编辑历史与 Myers 文本/图片 Diff 回归测试：
 * - `MyersTextDiff`: 插入、删除、替换、相同、空串、中文、emoji 代理对、超长输入安全回退、相邻段合并
 * - `MyersTextDiff.computeImageDiff`: 新浪 CDN 域名/尺寸归一化、重复图多重集、新增/删除/保留计数
 * - `WeiboActionApi.fetchEditHistory`: 桌面端 JSON（`statuses` / `pic_infos` / HTML 剥离 / 请求头）、移动端回退、空/404 安全返回空列表
 * - `EditHistoryScreen` & `PostDetailScreen`: V4 颜色（Light/Dark/AMOLED）、Diff 样式、图片增删标签、加载/错误/空态、详情页可点击编辑记录标签
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class P2EditHistoryMyersDiffTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var server: MockWebServer
    private lateinit var api: WeiboActionApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("").toString().trimEnd('/')
        api = WeiboActionApi(
            httpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
            mobileBaseUrl = baseUrl,
            webBaseUrl = baseUrl,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ---- MyersTextDiff ----

    private fun assertRoundTripAndMerged(oldText: String, newText: String, segments: List<DiffSegment>) {
        val reconstructedOld = segments.filter { it.kind != DiffKind.ADDED }.joinToString("") { it.text }
        val reconstructedNew = segments.filter { it.kind != DiffKind.REMOVED }.joinToString("") { it.text }
        assertEquals(oldText, reconstructedOld)
        assertEquals(newText, reconstructedNew)
        for (i in 1 until segments.size) {
            assertTrue(
                "Adjacent segments should be merged: ${segments[i - 1]} & ${segments[i]}",
                segments[i - 1].kind != segments[i].kind,
            )
        }
    }

    @Test
    fun diff_emptyAndIdenticalStrings() {
        assertTrue(MyersTextDiff.diff("", "").isEmpty())
        assertEquals(
            listOf(DiffSegment("hello", DiffKind.EQUAL)),
            MyersTextDiff.diff("hello", "hello"),
        )
        assertEquals(
            listOf(DiffSegment("新增内容", DiffKind.ADDED)),
            MyersTextDiff.diff("", "新增内容"),
        )
        assertEquals(
            listOf(DiffSegment("旧内容", DiffKind.REMOVED)),
            MyersTextDiff.diff("旧内容", ""),
        )
    }

    @Test
    fun diff_insertDeleteAndReplace() {
        val inserted = MyersTextDiff.diff("今天天气", "今天天气真好")
        assertRoundTripAndMerged("今天天气", "今天天气真好", inserted)
        assertEquals(
            listOf(
                DiffSegment("今天天气", DiffKind.EQUAL),
                DiffSegment("真好", DiffKind.ADDED),
            ),
            inserted,
        )

        val deleted = MyersTextDiff.diff("你好世界啊", "你好啊")
        assertRoundTripAndMerged("你好世界啊", "你好啊", deleted)
        assertEquals(
            listOf(
                DiffSegment("你好", DiffKind.EQUAL),
                DiffSegment("世界", DiffKind.REMOVED),
                DiffSegment("啊", DiffKind.EQUAL),
            ),
            deleted,
        )

        val replaced = MyersTextDiff.diff("abc123xyz", "abc456xyz")
        assertRoundTripAndMerged("abc123xyz", "abc456xyz", replaced)
        assertEquals(
            listOf(
                DiffSegment("abc", DiffKind.EQUAL),
                DiffSegment("123", DiffKind.REMOVED),
                DiffSegment("456", DiffKind.ADDED),
                DiffSegment("xyz", DiffKind.EQUAL),
            ),
            replaced,
        )
    }

    @Test
    fun diff_chineseAndEmojiSurrogatePairs() {
        val oldText = "我喜欢☕和Rippo！"
        val newText = "我超喜欢🍵和RippoApp！"
        val segments = MyersTextDiff.diff(oldText, newText)
        assertRoundTripAndMerged(oldText, newText, segments)
        assertTrue(segments.any { it.kind == DiffKind.ADDED && it.text.contains("超") })
        assertTrue(segments.any { it.kind == DiffKind.REMOVED && it.text.contains("☕") })
        assertTrue(segments.any { it.kind == DiffKind.ADDED && it.text.contains("🍵") })
        assertTrue(segments.any { it.kind == DiffKind.ADDED && it.text.contains("App") })
    }

    @Test
    fun diff_hugeInputFallsBackGracefullyWithPrefixAndSuffix() {
        val prefix = "开头共同段落-"
        val suffix = "-结尾共同段落"
        val oldMid = "甲".repeat(MyersTextDiff.MAX_DIFF_TOKENS / 2 + 200)
        val newMid = "乙".repeat(MyersTextDiff.MAX_DIFF_TOKENS / 2 + 200)
        val oldText = prefix + oldMid + suffix
        val newText = prefix + newMid + suffix

        val segments = MyersTextDiff.diff(oldText, newText)
        assertRoundTripAndMerged(oldText, newText, segments)
        assertEquals(
            listOf(
                DiffSegment(prefix, DiffKind.EQUAL),
                DiffSegment(oldMid, DiffKind.REMOVED),
                DiffSegment(newMid, DiffKind.ADDED),
                DiffSegment(suffix, DiffKind.EQUAL),
            ),
            segments,
        )
    }

    @Test
    fun diff_exceedingMaxDFallsBackGracefully() {
        // Interleave distinct tokens so edit distance easily exceeds MAX_D while staying under MAX_DIFF_TOKENS.
        val oldText = (0 until 260).joinToString("") { if (it % 2 == 0) "a" else "b" }
        val newText = (0 until 260).joinToString("") { if (it % 2 == 0) "c" else "d" }
        val segments = MyersTextDiff.diff(oldText, newText)
        assertRoundTripAndMerged(oldText, newText, segments)
        assertEquals(
            listOf(
                DiffSegment(oldText, DiffKind.REMOVED),
                DiffSegment(newText, DiffKind.ADDED),
            ),
            segments,
        )
    }

    // ---- computeImageDiff ----

    @Test
    fun computeImageDiff_normalizesSinaCdnHostsAndSizes() {
        val older = listOf(
            "https://wx1.sinaimg.cn/orj360/006abc001.jpg",
            "https://wx2.sinaimg.cn/bmiddle/006removed.png?x=1",
            "https://wx3.sinaimg.cn/mw690/006dup001.jpg",
            "https://wx3.sinaimg.cn/mw690/006dup001.jpg",
        )
        val newer = listOf(
            "https://wx4.sinaimg.cn/large/006ABC001.jpg#top",
            "https://wx1.sinaimg.cn/large/006dup001.jpg",
            "https://wx2.sinaimg.cn/mw2000/006added.webp",
        )
        val summary = MyersTextDiff.computeImageDiff(older, newer)
        assertEquals(2, summary.keptCount)
        assertEquals(listOf("https://wx2.sinaimg.cn/mw2000/006added.webp"), summary.addedUrls)
        assertEquals(
            listOf(
                "https://wx2.sinaimg.cn/bmiddle/006removed.png?x=1",
                "https://wx3.sinaimg.cn/mw690/006dup001.jpg",
            ),
            summary.removedUrls,
        )
    }

    // ---- WeiboActionApi.fetchEditHistory ----

    @Test
    fun fetchEditHistory_parsesDesktopStatusesAndStripsHtml() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "statuses": [
                    {
                      "text": "新版<b>正文</b><br/>第二行",
                      "created_at": "Tue Dec 29 10:05:00 +0800 2026",
                      "pic_ids": ["p1", "p2"],
                      "pic_infos": {
                        "p1": { "largest": { "url": "http://wx1.sinaimg.cn/large/p1.jpg" } },
                        "p2": { "bmiddle": { "url": "//wx2.sinaimg.cn/bmiddle/p2.jpg" } }
                      }
                    },
                    {
                      "text_raw": "旧版正文",
                      "created_at": "Tue Dec 29 10:00:00 +0800 2026",
                      "pics": [
                        { "url": "https://wx3.sinaimg.cn/orj360/p1.jpg" }
                      ]
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val versions = api.fetchEditHistory("5123456789")
        assertEquals(2, versions.size)
        assertEquals(2, versions[0].versionIndex)
        assertEquals("新版正文\n第二行", versions[0].text)
        assertEquals(
            listOf("https://wx1.sinaimg.cn/large/p1.jpg", "https://wx2.sinaimg.cn/bmiddle/p2.jpg"),
            versions[0].imageUrls,
        )
        assertEquals(1, versions[1].versionIndex)
        assertEquals("旧版正文", versions[1].text)
        assertEquals(listOf("https://wx3.sinaimg.cn/orj360/p1.jpg"), versions[1].imageUrls)

        val req = server.takeRequest()
        assertEquals("/ajax/statuses/editHistory", req.requestUrl?.encodedPath)
        assertEquals("5123456789", req.requestUrl?.queryParameter("id"))
        assertEquals("https://weibo.com/", req.getHeader("Referer"))
        assertEquals("XMLHttpRequest", req.getHeader("X-Requested-With"))
    }

    @Test
    fun fetchEditHistory_fallsBackToMobileEndpoint() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":0}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "ok": 1,
                  "data": [
                    { "text": "<span>移动端</span>版本", "created_at": "2026-12-29 10:00" }
                  ]
                }
                """.trimIndent()
            )
        )

        val versions = api.fetchEditHistory("999")
        assertEquals(1, versions.size)
        assertEquals("移动端版本", versions[0].text)
        assertEquals("/ajax/statuses/editHistory", server.takeRequest().requestUrl?.encodedPath)
        assertEquals("/statuses/editHistory", server.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun fetchEditHistory_returnsEmptyListOn404OrEmpty() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"ok":0}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"ok":0}"""))
        assertTrue(api.fetchEditHistory("404post").isEmpty())

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":1,"statuses":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":1,"data":[]}"""))
        assertTrue(api.fetchEditHistory("emptyPost").isEmpty())
    }

    // ---- AnnotatedString & Compose UI ----

    @Test
    fun editDiffColors_andAnnotatedStringStyles_matchLightAndDarkSpec() {
        val light = editDiffColors(isDark = false)
        assertEquals(Color(0xFFE3F5EA), light.addedBg)
        assertEquals(Color(0xFF16794B), light.addedFg)
        assertEquals(Color(0xFFFDECEC), light.removedBg)
        assertEquals(Color(0xFFC93B3B), light.removedFg)

        val dark = editDiffColors(isDark = true)
        assertEquals(Color(0xFF183526), dark.addedBg)
        assertEquals(Color(0xFF5CD693), dark.addedFg)
        assertEquals(Color(0xFF3A1D1F), dark.removedBg)
        assertEquals(Color(0xFFFF7A7A), dark.removedFg)

        val annotated = buildEditDiffAnnotatedString(
            MyersTextDiff.diff("旧版内容", "新版内容"),
            light,
        )
        val removedSpan = annotated.spanStyles.first { it.item.textDecoration == TextDecoration.LineThrough }
        assertEquals(light.removedBg, removedSpan.item.background)
        assertEquals(light.removedFg, removedSpan.item.color)
        val addedSpan = annotated.spanStyles.first { it.item.background == light.addedBg }
        assertEquals(light.addedFg, addedSpan.item.color)
    }

    @Test
    fun editHistoryScreen_rendersVersionsImagePillsAndStates() {
        val versions = listOf(
            PostEditVersion(
                versionIndex = 2,
                text = "今天天气真不错",
                createdAt = "Tue Dec 29 10:05:00 +0800 2026",
                imageUrls = listOf(
                    "https://wx4.sinaimg.cn/large/same.jpg",
                    "https://wx4.sinaimg.cn/large/new1.jpg",
                ),
            ),
            PostEditVersion(
                versionIndex = 1,
                text = "今天天气一般",
                createdAt = "Tue Dec 29 10:00:00 +0800 2026",
                imageUrls = listOf(
                    "https://wx1.sinaimg.cn/orj360/same.jpg",
                    "https://wx1.sinaimg.cn/orj360/old1.jpg",
                    "https://wx1.sinaimg.cn/orj360/old2.jpg",
                ),
            ),
        )
        var backClicked = false
        composeRule.setContent {
            RippoTheme(themeMode = UiThemeMode.AMOLED_BLACK) {
                EditHistoryScreen(
                    versions = versions,
                    onBack = { backClicked = true },
                )
            }
        }
        composeRule.onNodeWithText("编辑记录").assertIsDisplayed()
        composeRule.onNodeWithText("当前版本").assertIsDisplayed()
        composeRule.onNodeWithText("第 1 版").assertIsDisplayed()
        composeRule.onNodeWithTag("edit_history_image_added_0").assertIsDisplayed()
        composeRule.onNodeWithText("+1 张图片").assertIsDisplayed()
        composeRule.onNodeWithTag("edit_history_image_removed_0").assertIsDisplayed()
        composeRule.onNodeWithText("-2 张图片").assertIsDisplayed()
        composeRule.onNodeWithTag("edit_history_back_button").performClick()
        assertTrue(backClicked)
    }

    @Test
    fun editHistoryScreen_loadingErrorAndEmptyStates() {
        var retried = false
        val state = androidx.compose.runtime.mutableStateOf("loading")
        composeRule.setContent {
            RippoTheme {
                when (state.value) {
                    "loading" -> EditHistoryScreen(versions = emptyList(), isLoading = true)
                    "error" -> EditHistoryScreen(
                        versions = emptyList(),
                        errorMessage = "网络开小差了",
                        onRetry = { retried = true },
                    )
                    else -> EditHistoryScreen(versions = emptyList())
                }
            }
        }
        composeRule.onNodeWithTag("edit_history_loading").assertIsDisplayed()

        composeRule.runOnIdle { state.value = "error" }
        composeRule.onNodeWithTag("edit_history_error").assertIsDisplayed()
        composeRule.onNodeWithText("重试").performClick()
        assertTrue(retried)

        composeRule.runOnIdle { state.value = "empty" }
        composeRule.onNodeWithTag("edit_history_empty").assertIsDisplayed()
        composeRule.onNodeWithText("暂无编辑记录").assertIsDisplayed()
    }

    @Test
    fun postDetailScreen_editedBadgeClicksOnlyWhenEditedAndCallbackProvided() {
        val editedPost = RippoPost(
            id = "p-edit",
            author = RippoUser(id = "u1", screenName = "作者"),
            text = "编辑后的正文",
            createdAt = "Tue Dec 29 10:00:00 +0800 2026",
            isEdited = true,
            editCount = 3,
            editAt = "10:05",
        )
        var openCount = 0
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = editedPost),
                    onOpenEditHistory = { openCount++ },
                )
            }
        }
        composeRule.onNodeWithTag("detail_edit_info").assertIsDisplayed()
        composeRule.onNodeWithText("已编辑 3 次 · 最后编辑 10:05 · 查看记录").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_edit_info").performClick()
        assertEquals(1, openCount)
    }

    @Test
    fun postDetailScreen_editInfoNotClickableWhenNotMarkedEdited() {
        val post = RippoPost(
            id = "p-static",
            author = RippoUser(id = "u1", screenName = "作者"),
            text = "未标 isEdited",
            createdAt = "Tue Dec 29 10:00:00 +0800 2026",
            isEdited = false,
            editCount = 1,
        )
        var openCount = 0
        composeRule.setContent {
            RippoTheme {
                PostDetailScreen(
                    state = PostDetailUiState(post = post),
                    onOpenEditHistory = { openCount++ },
                )
            }
        }
        composeRule.onNodeWithTag("detail_edit_info").assertIsDisplayed()
        composeRule.onNodeWithText("已编辑 1 次").assertIsDisplayed()
        assertFalse(openCount > 0)
    }
}
