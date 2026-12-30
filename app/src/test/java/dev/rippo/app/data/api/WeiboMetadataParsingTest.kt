package dev.rippo.app.data.api

import dev.rippo.app.domain.model.RippoPost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 5A-2 微博完整元信息解析单测：
 * region_name 前缀规范化、edit_count/edit_at、tag_struct POI+超话（数组 / JSON 字符串）、
 * title.text / visible.type / mblogtype==2 置顶、已删除 retweeted_status、user 扩展字段。
 * 真实微博 JSON 形状夹具见 resources/fixtures/m_weibo_status_meta.json 与 ajax_status_meta.json。
 */
class WeiboMetadataParsingTest {

    private val parser = WeiboDtoParser()

    private fun readFixture(name: String): String {
        val stream = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("fixtures/$name")
        ) { "Missing fixture: $name" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun parseSingle(statusJson: String): RippoPost =
        parser.parseMobileFriendsTimeline("""{"ok":1,"data":{"statuses":[$statusJson]}}""")
            .posts.single()

    private fun parseAjaxSingle(statusJson: String): RippoPost =
        parser.parseAjaxTimeline("""{"ok":1,"statuses":[$statusJson]}""").posts.single()

    // ---- region_name 前缀规范化 ----

    @Test
    fun regionNamePrefixesAreNormalizedToBarePlaceName() {
        val cases = linkedMapOf(
            "发布于 广东" to "广东",
            "IP属地：广东" to "广东",
            "IP 属地：广东" to "广东",
            "IP属地: 广东" to "广东",
            "广东" to "广东",
        )
        for ((raw, expected) in cases) {
            assertEquals(expected, WeiboDtoParser.normalizeRegionName(raw))
        }

        for ((raw, expected) in cases) {
            val post = parseSingle(
                """{"idstr":"r1","text":"t","user":{"idstr":"u1","screen_name":"n"},"region_name":"$raw"}"""
            )
            assertEquals(expected, post.regionName)
            assertFalse(post.regionName.startsWith("发布于"))
            assertFalse(post.regionName.startsWith("IP"))
        }

        val viaIpLocation = parseSingle(
            """{"idstr":"r2","text":"t","user":{"idstr":"u1","screen_name":"n"},"ip_location":"IP属地：浙江"}"""
        )
        assertEquals("浙江", viaIpLocation.regionName)
    }

    // ---- edit_count / edit_at ----

    @Test
    fun editCountAndEditAtAreParsedAndEditCountOverZeroImpliesEdited() {
        val edited = parseSingle(
            """{"idstr":"e1","text":"t","user":{"idstr":"u1","screen_name":"n"},
               "edit_count":3,"edit_at":"2026-12-27 10:30"}"""
        )
        assertEquals(3, edited.editCount)
        assertEquals("2026-12-27 10:30", edited.editAt)
        assertTrue(edited.isEdited)

        val untouched = parseSingle(
            """{"idstr":"e2","text":"t","user":{"idstr":"u1","screen_name":"n"},"edit_count":0}"""
        )
        assertEquals(0, untouched.editCount)
        assertFalse(untouched.isEdited)

        val legacyEdited = parseSingle(
            """{"idstr":"e3","text":"t","user":{"idstr":"u1","screen_name":"n"},"isEdited":1}"""
        )
        assertTrue(legacyEdited.isEdited)
    }

    // ---- tag_struct：POI + 超话，数组 / JSON 字符串两种形态 ----

    @Test
    fun tagStructArrayIdentifiesPoiAndSuperTopic() {
        val post = parseSingle(
            """
            {"idstr":"t1","text":"t","user":{"idstr":"u1","screen_name":"n"},
             "tag_struct":[
               {"oid":"1022:100101:poi1","tag_type":2,"name":"广州塔","url":"https://m.weibo.cn/poi/poi1"},
               {"oid":"1022:100808:st1","name":"羊城超话"}
             ]}
            """.trimIndent()
        )
        assertEquals("广州塔", post.poiName)
        assertEquals("https://m.weibo.cn/poi/poi1", post.poiUrl)
        assertEquals("羊城超话", post.superTopicTag)
    }

    @Test
    fun tagStructJsonStringFormIsParsedAndOidPrefixAndTagTypeFallbacksWork() {
        val jsonString = parseSingle(
            """{"idstr":"t2","text":"t","user":{"idstr":"u1","screen_name":"n"},"tag_struct":"[{\"oid\":\"1022:100101:poi2\",\"name\":\"沙面岛\"},{\"oid\":\"1022:100808:st2\",\"name\":\"广州打卡\"}]"}"""
        )
        assertEquals("沙面岛", jsonString.poiName)
        assertEquals("广州打卡", jsonString.superTopicTag)

        val byTagType = parseSingle(
            """{"idstr":"t3","text":"t","user":{"idstr":"u1","screen_name":"n"},"tag_struct":[{"tag_type":2,"name":"天河城"}]}"""
        )
        assertEquals("天河城", byTagType.poiName)

        val byOid = parseSingle(
            """{"idstr":"t4","text":"t","user":{"idstr":"u1","screen_name":"n"},"tag_struct":[{"oid":"1022:100101:poi4","name":"北京路"}]}"""
        )
        assertEquals("北京路", byOid.poiName)

        val pageInfoPlace = parseSingle(
            """{"idstr":"t5","text":"t","user":{"idstr":"u1","screen_name":"n"},
               "page_info":{"object_type":"place","page_title":"白云山","page_url":"https://m.weibo.cn/place/1"}}"""
        )
        assertEquals("白云山", pageInfoPlace.poiName)
        assertEquals("https://m.weibo.cn/place/1", pageInfoPlace.poiUrl)
    }

    // ---- title.text / visible.type / mblogtype==2 ----

    @Test
    fun titleTextAndMblogtype2MarkTopWithoutAdFalsePositive() {
        val pinnedByType = parseSingle(
            """{"idstr":"top1","text":"t","mblogtype":2,"user":{"idstr":"u1","screen_name":"n"}}"""
        )
        assertTrue(pinnedByType.isTop)
        assertFalse(pinnedByType.isAdOrPromoted)

        val pinnedByTitle = parseSingle(
            """{"idstr":"top2","text":"t","title":{"text":"置顶"},"user":{"idstr":"u1","screen_name":"n"}}"""
        )
        assertTrue(pinnedByTitle.isTop)
        assertEquals("置顶", pinnedByTitle.titleText)

        val hintOnly = parseSingle(
            """{"idstr":"top3","text":"t","title":{"text":"好友赞过"},"user":{"idstr":"u1","screen_name":"n"}}"""
        )
        assertFalse(hintOnly.isTop)
        assertEquals("好友赞过", hintOnly.titleText)

        val ad = parseSingle(
            """{"idstr":"ad1","text":"t","mblogtype":1,"user":{"idstr":"u1","screen_name":"n"}}"""
        )
        assertTrue(ad.isAdOrPromoted)

        val visible = parseSingle(
            """{"idstr":"v1","text":"t","visible":{"type":1},"user":{"idstr":"u1","screen_name":"n"}}"""
        )
        assertEquals(1, visible.visibleType)
        assertEquals(0, pinnedByType.visibleType)
    }

    // ---- 已删除 retweeted_status 守卫 ----

    @Test
    fun deletedRetweetedStatusFlagsAreParsedAndNotNavigable() {
        val deletedString = parseSingle(
            """{"idstr":"d1","text":"t","user":{"idstr":"u1","screen_name":"n"},
               "retweeted_status":{"idstr":"d10","text":"已删除","deleted":"1","user":{"idstr":"u2","screen_name":"原作者"}}}"""
        )
        val origin1 = deletedString.retweetedPost
        assertNotNull(origin1)
        assertTrue(origin1!!.isDeleted)
        assertFalse(origin1.isNavigable)

        val deletedBool = parseSingle(
            """{"idstr":"d2","text":"t","user":{"idstr":"u1","screen_name":"n"},
               "retweeted_status":{"idstr":"d11","text":"已删除","deleted":true,"user":{"idstr":"u2","screen_name":"原作者"}}}"""
        )
        assertTrue(deletedBool.retweetedPost!!.isDeleted)

        val state7 = parseSingle(
            """{"idstr":"d3","text":"t","user":{"idstr":"u1","screen_name":"n"},
               "retweeted_status":{"idstr":"d12","text":"状态异常","state":7,"user":{"idstr":"u2","screen_name":"原作者"}}}"""
        )
        assertTrue(state7.retweetedPost!!.isDeleted)
        assertFalse(state7.retweetedPost!!.isNavigable)

        val blankId = parseSingle(
            """{"idstr":"d4","text":"t","user":{"idstr":"u1","screen_name":"n"},
               "retweeted_status":{"idstr":"","text":"空 id","user":{"idstr":"u2","screen_name":"原作者"}}}"""
        )
        assertTrue(blankId.retweetedPost!!.isDeleted)
        assertFalse(blankId.retweetedPost!!.isNavigable)

        val noUser = parseSingle(
            """{"idstr":"d5","text":"t","user":{"idstr":"u1","screen_name":"n"},
               "retweeted_status":{"idstr":"d13","text":"无作者"}}"""
        )
        assertTrue(noUser.retweetedPost!!.isDeleted)
        assertFalse(noUser.retweetedPost!!.isNavigable)

        val normal = parseSingle(
            """{"idstr":"d6","text":"t","user":{"idstr":"u1","screen_name":"n"},
               "retweeted_status":{"idstr":"d14","text":"正常原博","user":{"idstr":"u2","screen_name":"原作者"}}}"""
        )
        assertFalse(normal.retweetedPost!!.isDeleted)
        assertTrue(normal.retweetedPost!!.isNavigable)
    }

    // ---- user 扩展字段 ----

    @Test
    fun userMetadataFieldsAndIconListVipFallbackAreParsed() {
        val post = parseSingle(
            """
            {"idstr":"u-meta","text":"t",
             "user":{"idstr":"u1","screen_name":"n","remark":"老友","verified":true,
                     "verified_type":0,"verified_type_ext":1,"mbrank":6,"mbtype":12,
                     "svip":1,"vvip":0}}
            """.trimIndent()
        )
        assertEquals("老友", post.author.remark)
        assertEquals(0, post.author.verifiedType)
        assertEquals(1, post.author.verifiedTypeExt)
        assertEquals(6, post.author.mbRank)
        assertEquals(12, post.author.mbType)
        assertEquals(1, post.author.svip)
        assertEquals(0, post.author.vvip)

        // 真实微博 mbrank==0 时从 user.icon_list 的 type=="vip" data.level 回退。
        val fallback = parseAjaxSingle(
            """
            {"idstr":"u-icon","text":"t",
             "user":{"idstr":"u2","screen_name":"n","mbrank":0,"mbtype":12,
                     "icon_list":[{"type":"vip","data":{"level":5}}]}}
            """.trimIndent()
        )
        assertEquals(5, fallback.author.mbRank)
        assertEquals(12, fallback.author.mbType)

        val noVerifiedType = parseSingle(
            """{"idstr":"u-none","text":"t","user":{"idstr":"u3","screen_name":"n"}}"""
        )
        assertEquals(-1, noVerifiedType.author.verifiedType)
        assertEquals("", noVerifiedType.author.remark)
    }

    // ---- 真实微博 JSON 形状夹具 ----

    @Test
    fun mWeiboShapedFixtureParsesFullMetadata() {
        val page = parser.parseMobileFriendsTimeline(readFixture("m_weibo_status_meta.json"))
        assertEquals(5, page.posts.size)

        val pinned = page.posts[0]
        assertEquals("广东", pinned.regionName)
        assertEquals(3, pinned.editCount)
        assertEquals("2026-12-27 10:30", pinned.editAt)
        assertTrue(pinned.isEdited)
        assertTrue(pinned.isTop)
        assertEquals("置顶", pinned.titleText)
        assertEquals("广州塔", pinned.poiName)
        assertEquals("https://m.weibo.cn/poi/poi001", pinned.poiUrl)
        assertEquals("羊城超话", pinned.superTopicTag)
        assertEquals("老友", pinned.author.remark)
        assertEquals(0, pinned.author.verifiedType)
        assertEquals(1, pinned.author.verifiedTypeExt)
        assertEquals(6, pinned.author.mbRank)
        assertEquals(12, pinned.author.mbType)
        assertEquals(1, pinned.author.svip)
        assertEquals("iPhone 16 Pro", pinned.source)

        val byType = page.posts[1]
        assertTrue(byType.isTop)
        assertFalse(byType.isAdOrPromoted)
        assertEquals("北京", byType.regionName)
        assertEquals("热门", byType.titleText)
        assertEquals(1, byType.visibleType)
        assertEquals("什刹海", byType.poiName)
        assertEquals("京城超话", byType.superTopicTag)

        val deletedOrigin = page.posts[2].retweetedPost!!
        assertTrue(deletedOrigin.isDeleted)
        assertFalse(deletedOrigin.isNavigable)
        assertEquals("好友赞过", page.posts[2].titleText)

        val state7Origin = page.posts[3].retweetedPost!!
        assertTrue(state7Origin.isDeleted)
        assertEquals(5, page.posts[3].author.mbRank)

        val navigableOrigin = page.posts[4].retweetedPost!!
        assertTrue(navigableOrigin.isNavigable)
        assertFalse(navigableOrigin.isDeleted)
    }

    @Test
    fun ajaxShapedFixtureParsesFullMetadata() {
        val page = parser.parseAjaxTimeline(readFixture("ajax_status_meta.json"))
        assertEquals(3, page.posts.size)

        val first = page.posts[0]
        assertEquals("上海", first.regionName)
        assertEquals(1, first.editCount)
        assertEquals("2026-12-27 11:15", first.editAt)
        assertTrue(first.isEdited)
        assertTrue(first.isTop)
        assertEquals("武康路", first.poiName)
        assertEquals("魔都超话", first.superTopicTag)
        assertEquals("阿佳", first.author.remark)
        assertEquals(4, first.author.mbRank)
        assertEquals(12, first.author.mbType)

        val second = page.posts[1]
        assertEquals("浙江", second.regionName)
        assertEquals("好友赞过", second.titleText)
        assertEquals("西湖", second.poiName)
        assertEquals("西湖超话", second.superTopicTag)
        assertFalse(second.isTop)

        val thirdOrigin = page.posts[2].retweetedPost!!
        assertTrue(thirdOrigin.isDeleted)
        assertFalse(thirdOrigin.isNavigable)
    }
}
