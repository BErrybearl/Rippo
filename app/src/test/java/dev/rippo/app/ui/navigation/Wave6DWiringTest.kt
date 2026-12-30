package dev.rippo.app.ui.navigation

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * V5 Wave 6D 接线守卫（补充实际行为单测）：
 * - 卡片评论图标全部改走 PostDetail(focusComments = true)，不再进入 Compose(COMMENT)；
 * - 双发标记从 ComposeCallbacks → ComposeViewModel → WeiboComposePublisher → dualPost；
 * - detailCommentFocusOnEnter 偏好贯穿模型 / DataStore / 仓库 / 阅读习惯 / 详情页路由。
 */
class Wave6DWiringTest {

    @Test
    fun cardCommentClickEntries_allOpenPostDetailWithFocusComments() {
        val nav = navSource()
        val compactNav = nav.replace(Regex("\\s+"), " ")

        assertFalse(
            "卡片评论图标不得再进入 Compose(Comment) 编辑页",
            nav.contains("RippoRoute.Compose(ComposeMode.COMMENT"),
        )
        val commentCardEntries = Regex(
            "onCommentClick = \\{ post -> pushRoute\\(RippoRoute\\.PostDetail\\(post, focusComments = true\\)\\) \\}"
        ).findAll(compactNav).count()
        assertEquals(
            "所有卡片评论图标入口（首页/分组 Feed、用户主页、超话、搜索结果、我的主页）都应带 focusComments = true",
            6,
            commentCardEntries,
        )
        assertTrue(
            "其余详情入口（缓存/占位/原博）仍用默认 focusComments=false",
            nav.contains("pushRoute(RippoRoute.PostDetail(cached, targetCommentId = targetCommentId))") &&
                nav.contains("pushRoute(RippoRoute.PostDetail(placeholderPost, targetCommentId = targetCommentId))") &&
                nav.contains("pushRoute(RippoRoute.PostDetail(target))"),
        )
        assertTrue("PostDetail 路由需带 focusComments 默认 false", nav.contains("val focusComments: Boolean = false"))
    }

    @Test
    fun userProfileSuperTopicAndSearchCards_wireCommentClickToFocusComments() {
        val compactNav = navSource().replace(Regex("\\s+"), " ")
        val commentWiring =
            "onCommentClick = { post -> pushRoute(RippoRoute.PostDetail(post, focusComments = true)) }"
        val focusCommentsOnEnter = "PostDetail(post, focusComments = true)"

        listOf(
            "fun DiscoverSearchRouteBody(",
            "fun UserProfileRouteBody(",
            "fun SuperTopicFeedRouteBody(",
        ).forEach { marker ->
            val block = routeBlock(compactNav, marker)
            assertTrue("$marker 应将卡片评论图标接到 focusComments=true", block.contains(commentWiring))
            assertTrue("$marker 评论入口必须带 focusComments = true", block.contains(focusCommentsOnEnter))
        }
    }

    private fun routeBlock(compactNav: String, marker: String): String {
        val start = compactNav.indexOf(marker)
        assertTrue("缺少路由块 $marker", start >= 0)
        // R3-5：路由内容拆为独立 @Composable 函数，按下一个 @Composable 作为块边界。
        val next = compactNav.indexOf("@Composable", start + marker.length)
        return compactNav.substring(start, if (next > start) next else compactNav.length)
    }

    @Test
    fun postDetailRoute_wiresFocusCommentsAndPreferenceToScreen() {
        val nav = navSource()
        val compactNav = nav.replace(Regex("\\s+"), " ")

        assertTrue(nav.contains("focusCommentsOnEnter = route.focusComments"))
        assertTrue(
            compactNav.contains(
                "autoFocusCommentInputOnEnter = route.focusComments && preferences.state.detailCommentFocusOnEnter"
            )
        )
        assertTrue(nav.contains("detailCommentFocusOnEnter = preferences.state.detailCommentFocusOnEnter"))
        assertTrue(nav.contains("onDetailCommentFocusOnEnterChange = { enabled ->"))
        assertTrue(nav.contains("container.preferencesRepository.setDetailCommentFocusOnEnter(enabled)"))
    }

    @Test
    fun composeRoute_wiresDualTogglesAndExplicitFailureMessage() {
        val nav = navSource()
        assertTrue(nav.contains("onAlsoCommentChange = { composeViewModel.setAlsoComment(it) }"))
        assertTrue(nav.contains("onAlsoRepostChange = { composeViewModel.setAlsoRepost(it) }"))
        assertTrue(nav.contains("submitErrorMessage = (submitStatus as? ComposeSubmitStatus.Failed)?.message"))
        val screens = mainSource("dev/rippo/app/ui/compose/ComposePostScreen.kt")
        assertTrue(screens.contains("onAlsoCommentChange: (Boolean) -> Unit = {}"))
        assertTrue(screens.contains("onAlsoRepostChange: (Boolean) -> Unit = {}"))
        assertTrue(screens.contains("testTag(\"compose_also_comment\")"))
        assertTrue(screens.contains("testTag(\"compose_also_repost\")"))
    }

    @Test
    fun weiboComposePublisher_forwardsDualFlagsIntoActionApi() {
        val placeholder = mainSource("dev/rippo/app/data/repo/datasource/ComposeDataSources.kt")
        val start = placeholder.indexOf("class WeiboComposePublisher")
        val end = placeholder.indexOf("private suspend fun uploadSelectedImages", start)
        assertTrue("WeiboComposePublisher 段应存在", start > 0 && end > start)
        val publisher = placeholder.substring(start, end)

        assertTrue(publisher.contains("commentAlso = submission.alsoComment"))
        assertTrue(publisher.contains("repostAlso = submission.alsoRepost"))
    }

    @Test
    fun detailCommentFocusPreference_plumbedThroughModelDataStoreRepositoryAndSettings() {
        val models = mainSource("dev/rippo/app/domain/model/RippoModels.kt")
        val prefs = mainSource("dev/rippo/app/data/local/prefs/RippoPreferences.kt")
        val repo = mainSource("dev/rippo/app/data/local/prefs/RippoPreferencesRepository.kt")
        val settings = mainSource("dev/rippo/app/ui/settings/ReadingHabitsScreen.kt")

        assertTrue(models.contains("val detailCommentFocusOnEnter: Boolean = false"))
        assertTrue(prefs.contains("booleanPreferencesKey(\"detail_comment_focus_on_enter\")"))
        assertTrue(prefs.contains("this[RippoPreferenceKeys.DETAIL_COMMENT_FOCUS_ON_ENTER]"))
        assertTrue(prefs.contains("detailCommentFocusOnEnter = detailCommentFocusOnEnter"))
        assertEquals(
            "仓库接口与 DataStore 实现都应提供 setter",
            2,
            Regex("fun setDetailCommentFocusOnEnter\\(enabled: Boolean\\)").findAll(repo).count(),
        )
        assertTrue(settings.contains("val detailCommentFocusOnEnter: Boolean = false"))
        assertTrue(settings.contains("onDetailCommentFocusOnEnterChange: (Boolean) -> Unit = {}"))
        assertTrue(settings.contains("toggle_detail_comment_focus_on_enter"))
        assertTrue(settings.contains("row_detail_comment_focus_on_enter"))
    }

    private fun mainSource(relativePath: String): String =
        File(mainSourceDir(), relativePath).readText(Charsets.UTF_8)

    /** R3-5：导航实现拆分到 RippoRoute.kt / RippoNavigator.kt / routes 目录，校验时合并读取。 */
    private fun navSource(): String {
        val root = File(mainSourceDir(), "dev/rippo/app/ui/navigation")
        val base = listOf("RippoNavGraph.kt", "RippoRoute.kt", "RippoNavigator.kt").map { File(root, it) }
        val routes = File(root, "routes")
            .listFiles { file -> file.isFile && file.extension == "kt" }
            .orEmpty()
            .sortedBy { it.name }
        return (base + routes).joinToString("\n") { it.readText(Charsets.UTF_8) }
    }

    private fun mainSourceDir(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(6) {
            val appPath = File(dir, "app/src/main/java")
            if (appPath.isDirectory) return appPath
            val modulePath = File(dir, "src/main/java")
            if (modulePath.isDirectory) return modulePath
            dir = dir.parentFile ?: return@repeat
        }
        error("找不到 app/src/main/java，user.dir=${System.getProperty("user.dir")}")
    }
}
