package dev.rippo.app.data.api

import dev.rippo.app.core.richtext.WeiboEmoticonRegistry
import dev.rippo.app.core.richtext.WeiboRichTextParser
import dev.rippo.app.domain.filter.ContentFilterEngine
import dev.rippo.app.domain.model.FeedGroup
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPageCard
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

data class WeiboSessionConfig(
    val isLoggedIn: Boolean,
    val uid: String,
    val xsrfToken: String
)

data class TimelinePage(
    val posts: List<RippoPost>,
    val maxId: String?,
    val hasMore: Boolean
)

/**
 * Defensive per-item parser for Weibo mobile-web (m.weibo.cn) and web-ajax
 * (weibo.com/ajax) JSON. Roots are decoded as [JsonObject] and every status is
 * mapped independently with `runCatching`, so one malformed post never zeroes
 * the whole page. String/number/boolean variants, string `page_pic`,
 * three-shape `livephoto` and `http://` media URLs are all tolerated.
 */
class WeiboDtoParser(
    private val json: Json = defaultJson
) {
    fun parseSessionConfig(rawJson: String): WeiboSessionConfig {
        val root = parseRootObject(rawJson)
        val ok = root.intFlexible("ok")
        if (ok != 1) {
            throw WeiboApiException(
                httpStatus = 200,
                weiboOk = ok,
                message = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, ok).userMessage,
                failureKind = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, ok)
            )
        }
        val data = root.obj("data") ?: JsonObject(emptyMap())
        val isLoggedIn = data.boolFlexible("login", "is_login")
        return WeiboSessionConfig(
            isLoggedIn = isLoggedIn,
            uid = data.strFlexible("uid", "idstr", "id", "user_id"),
            xsrfToken = data.strFlexible("st", "xsrf_token", "x_xsrf_token")
        )
    }

    fun parseMobileFriendsTimeline(rawJson: String, previousMaxId: String? = null): TimelinePage {
        val root = parseRootObject(rawJson)
        requireOk(root, rawJson)
        val data = root.obj("data") ?: JsonObject(emptyMap())
        val statuses = data.arr("statuses", "list", "items") ?: root.arr("statuses") ?: JsonArray(emptyList())
        val posts = mapStatuses(statuses)
        val serverMaxId = serverMaxId(data.strFlexibleOrNull("max_id", "next_max_id", "maxId"), present = data.hasKey("max_id", "next_max_id", "maxId"))
        return finishPage(posts, serverMaxId, previousMaxId, fallbackHasMore = posts.isNotEmpty())
    }

    fun parseAjaxTimeline(rawJson: String, previousMaxId: String? = null): TimelinePage {
        val root = parseRootObject(rawJson)
        requireOk(root, rawJson)
        val statuses = root.arr("statuses", "list", "items")
            ?: root.obj("data")?.arr("statuses", "list")
            ?: JsonArray(emptyList())
        val posts = mapStatuses(statuses)
        val serverRaw = root.strFlexibleOrNull("max_id", "next_max_id")
            ?: root.obj("data")?.strFlexibleOrNull("max_id", "next_max_id")
        val serverPresent = root.hasKey("max_id", "next_max_id") ||
            (root.obj("data")?.hasKey("max_id", "next_max_id") == true)
        val hasMoreFlag = root.boolFlexibleOrNull("has_more", "hasMore")
        val page = finishPage(posts, serverMaxId(serverRaw, serverPresent), previousMaxId, fallbackHasMore = posts.isNotEmpty())
        return if (hasMoreFlag == false) page.copy(hasMore = false) else page
    }

    fun parseGroups(rawJson: String): List<FeedGroup> {
        val root = parseRootObject(rawJson)
        requireOk(root, rawJson)
        val sections = root.arr("groups", "group") ?: JsonArray(emptyList())
        val result = mutableListOf<FeedGroup>()
        for (sectionElement in sections) {
            runCatching {
                val section = sectionElement.jsonObject
                // W5C-2：fetch_hot=1 时 groups 数组里会混入「热门频道」等推荐段，
                // 它们不是用户关注分组（title 含 热门/频道/推荐），整段跳过。
                val sectionTitle = section.strFlexible("title", "name", "section_name")
                if (isHotChannelGroupSection(sectionTitle) ||
                    section.boolFlexibleOrNull("is_hot", "hot") == true
                ) return@runCatching
                val items = section.arr("group", "items", "list") ?: JsonArray(emptyList())
                for (itemElement in items) {
                    runCatching {
                        val item = itemElement.jsonObject
                        if (isHotChannelGroupItem(item)) return@runCatching
                        val id = item.strFlexible("gid", "id", "idstr")
                        val title = item.strFlexible("title", "name")
                        if (id.isBlank() || title.isBlank()) return@runCatching
                        result.add(
                            FeedGroup(
                                id = id,
                                title = title,
                                isSystem = (item.intFlexibleOrNull("sysgroup", "is_system") ?: 0) > 0 ||
                                    item.boolFlexible("is_system", "system")
                            )
                        )
                    }.let { }
                }
            }.let { }
        }
        return result
    }

    /** W5C-2：热门/频道/推荐段（fetch_hot=1 污染物）整段过滤。 */
    private fun isHotChannelGroupSection(sectionTitle: String): Boolean {
        val title = sectionTitle.trim()
        if (title.isEmpty()) return false
        return GROUP_SECTION_HOT_KEYWORDS.any { title.contains(it) }
    }

    /** W5C-2：段内单项带 hot 标记时也过滤（只认显式字段，避免误伤名为「热门」的用户分组）。 */
    private fun isHotChannelGroupItem(item: JsonObject): Boolean {
        return item.boolFlexibleOrNull("is_hot", "hot") == true ||
            (item.intFlexibleOrNull("is_hot", "hot") ?: 0) != 0
    }

    /** Maps one status object. Lenient by design; failures skip only this item upstream. */
    fun mapStatusObject(status: JsonObject): RippoPost = mapStatusObject(status, parentPicInfos = null)

    private fun mapStatusObject(status: JsonObject, parentPicInfos: JsonObject?): RippoPost {
        val id = status.strFlexible("idstr", "id", "mid", "mblogid", "mblog_id")
        val midRaw = status.strFlexible("mid")
        val mblogidRaw = status.strFlexible("mblogid", "mblog_id")
        val mid = midRaw.ifBlank { id }
        val mblogid = mblogidRaw.ifBlank { midRaw.ifBlank { id } }
        val rawHtml = status.strFlexible("text")
        WeiboEmoticonRegistry.harvestFromHtml(rawHtml)
        val plainText = status.strFlexible("text_raw").ifBlank { stripHtml(rawHtml) }
            .ifBlank { stripHtml(status.strFlexible("textRaw")) }
        val resolvedRawHtml = resolveInlineImageLinks(
            rawHtml = rawHtml,
            plainText = plainText,
            status = status,
            fallbackPicInfos = parentPicInfos,
        )
        val pageInfo = status.obj("page_info", "pageInfo")
        val titleText = status.obj("title")?.strFlexible("text", "title").orEmpty()
            .ifBlank { status.strFlexible("title_text", "titleText") }
        val mblogType = status.intFlexibleOrNull("mblogtype", "mblog_type") ?: 0
        val isTop = status.boolFlexible("isTop", "is_top", "top", "is_top_status") ||
            (status.intFlexibleOrNull("isTop", "is_top") ?: 0) != 0 ||
            mblogType == 2 ||
            titleText.contains("置顶")
        val isLongText = status.boolFlexible("isLongText", "is_long_text", "long_text", "is_longtext")
        val author = mapUser(status.obj("user"))
        val editCount = status.intFlexible("edit_count", "editCount")
        val tagStruct = parseTagStruct(status)
        val poiName = tagStruct.poiName
            .ifBlank { status.obj("geo")?.strFlexible("poi_name", "name", "poiName").orEmpty() }
            .ifBlank { status.obj("place")?.strFlexible("poi_name", "name", "poiName", "title").orEmpty() }
            .ifBlank {
                if (pageInfo?.strFlexible("object_type", "objectType") == "place") {
                    pageInfo.strFlexible("page_title", "pageTitle", "title")
                } else {
                    ""
                }
            }
        val poiUrl = tagStruct.poiUrl.ifBlank {
            if (pageInfo?.strFlexible("object_type", "objectType") == "place") {
                pageInfo.strFlexible("page_url", "pageUrl", "url")
            } else {
                ""
            }
        }
        val isDeleted = status.boolFlexible("deleted") ||
            (status.intFlexibleOrNull("state") ?: 0) == 7 ||
            id.isBlank() ||
            status.obj("user") == null

        val retweetedPost = (status.obj("retweeted_status", "retweetedStatus", "retweeted"))
            ?.let {
                runCatching {
                    mapStatusObject(it, parentPicInfos = status.obj("pic_infos", "picInfos") ?: parentPicInfos)
                }.getOrNull()
            }
        val rawMedia = extractMedia(status, fallbackPicInfos = parentPicInfos)
        val media = if (retweetedPost != null && rawMedia.isNotEmpty() && retweetedPost.media.isNotEmpty()) {
            deduplicateRepostMedia(outerMedia = rawMedia, repostMedia = retweetedPost.media)
        } else {
            rawMedia
        }

        return RippoPost(
            id = id,
            author = author,
            text = plainText,
            rawHtml = resolvedRawHtml,
            createdAt = status.strFlexible("created_at", "createdAt", "time"),
            source = stripHtml(status.strFlexible("source", "source_text")),
            media = media,
            retweetedPost = retweetedPost,
            repostsCount = status.intFlexible("reposts_count", "repost_count", "reposts", "forward_count"),
            commentsCount = status.intFlexible("comments_count", "comment_count", "comments"),
            likesCount = status.intFlexible("attitudes_count", "like_count", "likes_count", "attitude_count"),
            isLiked = parseLikedFlag(status["attitudes_status"])
                ?: parseLikedFlag(status["is_liked"])
                ?: status.boolFlexible("liked", "isLiked"),
            isFavorited = status.boolFlexible("favorited", "is_favorited", "favourite", "collected"),
            isAdOrPromoted = detectAdOrPromoted(status, isTop),
            topics = ContentFilterEngine.extractTopics(plainText),
            mid = mid,
            mblogid = mblogid,
            isLongText = isLongText,
            regionName = normalizeRegionName(
                status.strFlexible("region_name", "regionName", "region", "ip_region", "ip_location")
            ),
            isEdited = status.boolFlexible("isEdited", "is_edited", "edited", "is_edit") ||
                (status.intFlexibleOrNull("isEdited", "is_edited", "edited") ?: 0) != 0 ||
                editCount > 0,
            isTop = isTop,
            pageCard = mapPageCard(pageInfo),
            superTopicTag = mapSuperTopicTag(status).ifBlank { tagStruct.superTopicTag },
            editCount = editCount,
            editAt = status.strFlexible("edit_at", "editAt"),
            poiName = poiName,
            poiUrl = poiUrl,
            titleText = titleText,
            visibleType = status.obj("visible")?.intFlexible("type") ?: status.intFlexible("visible_type", "visibleType"),
            isDeleted = isDeleted,
            hotCommentPreviews = extractHotCommentPreviews(status)
        )
    }

    /** 从 hot_comments / comments 数组提取最多 2 条简洁热评预览（"${userName}：${cleanText}"）。 */
    private fun extractHotCommentPreviews(status: JsonObject): List<String> {
        val array = status.arr("hot_comments", "hotComments")
            ?: (status["comments"] as? JsonArray)
            ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val commentHtml = obj.strFlexible("text")
            WeiboEmoticonRegistry.harvestFromHtml(commentHtml)
            val rawText = obj.strFlexible("text_raw").ifBlank { commentHtml }
            val cleanText = stripHtml(rawText).replace('\n', ' ').replace('\r', ' ').trim()
            if (cleanText.isEmpty()) return@mapNotNull null
            val userName = obj.obj("user")?.strFlexible("screen_name", "name").orEmpty()
                .ifBlank { obj.strFlexible("screen_name", "author") }
                .trim()
            if (userName.isNotEmpty()) "$userName：$cleanText" else cleanText
        }.take(2)
    }

    /** Compatibility entry point used by WeiboActionApi (DTO decoded elsewhere). */
    internal fun mapStatus(dto: StatusDto): RippoPost {
        val element = json.encodeToJsonElement(StatusDto.serializer(), dto)
        val obj = element as? JsonObject ?: JsonObject(emptyMap())
        return mapStatusObject(obj)
    }

    private fun mapStatuses(statuses: JsonArray): List<RippoPost> =
        statuses.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            runCatching { mapStatusObject(obj) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
        }

    private fun finishPage(
        posts: List<RippoPost>,
        serverMaxId: ServerMaxId,
        previousMaxId: String?,
        fallbackHasMore: Boolean
    ): TimelinePage {
        return when (serverMaxId) {
            ServerMaxId.Absent -> TimelinePage(
                posts = posts,
                maxId = posts.lastOrNull()?.id?.takeIf { it.isNotBlank() },
                hasMore = fallbackHasMore
            )
            ServerMaxId.End -> TimelinePage(posts = posts, maxId = null, hasMore = false)
            is ServerMaxId.Value -> {
                val duplicate = !previousMaxId.isNullOrBlank() && previousMaxId == serverMaxId.value
                TimelinePage(
                    posts = posts,
                    maxId = serverMaxId.value,
                    hasMore = !duplicate
                )
            }
        }
    }

    private sealed interface ServerMaxId {
        data object Absent : ServerMaxId
        data object End : ServerMaxId
        data class Value(val value: String) : ServerMaxId
    }

    private fun serverMaxId(raw: String?, present: Boolean): ServerMaxId {
        if (!present) return ServerMaxId.Absent
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value == "0" || value == "-1") return ServerMaxId.End
        return ServerMaxId.Value(value)
    }

    private fun parseRootObject(rawJson: String): JsonObject {
        val shape = OnlineFailureKind.detectResponseShape(200, "application/json", rawJson)
        if (shape == OnlineResponseShape.HTML) {
            throw WeiboApiException(
                httpStatus = 200,
                message = OnlineFailureKind.RISK_OR_CAPTCHA.userMessage,
                failureKind = OnlineFailureKind.RISK_OR_CAPTCHA,
                responseShape = shape
            )
        }
        val element = try {
            json.parseToJsonElement(rawJson)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw WeiboApiException(
                httpStatus = 200,
                message = OnlineFailureKind.PARSE_ERROR.userMessage,
                failureKind = OnlineFailureKind.PARSE_ERROR,
                responseShape = shape,
                cause = e
            )
        }
        return element as? JsonObject ?: throw WeiboApiException(
            httpStatus = 200,
            message = OnlineFailureKind.PARSE_ERROR.userMessage,
            failureKind = OnlineFailureKind.PARSE_ERROR,
            responseShape = OnlineFailureKind.detectResponseShape(200, "application/json", rawJson)
        )
    }

    private fun requireOk(root: JsonObject, @Suppress("UNUSED_PARAMETER") rawJson: String) {
        val ok = root.intFlexibleOrNull("ok") ?: 1
        if (ok != 1) {
            val kind = OnlineFailureKind.fromHttp(200, OnlineResponseShape.JSON_OBJECT, ok)
            throw WeiboApiException(
                httpStatus = 200,
                weiboOk = ok,
                message = kind.userMessage,
                failureKind = kind
            )
        }
    }

    private fun mapUser(user: JsonObject?): RippoUser {
        if (user == null) return RippoUser(id = "", screenName = "")
        val vip = resolveUserVip(user)
        return RippoUser(
            id = user.strFlexible("idstr", "id", "uid"),
            screenName = user.strFlexible("screen_name", "name", "nickname"),
            avatarUrl = pickAvatarUrl(user),
            verified = user.boolFlexible("verified", "is_verified") ||
                (user.intFlexibleOrNull("verified") ?: 0) != 0,
            verifiedReason = user.strFlexible("verified_reason", "verifiedReason", "reason"),
            remark = user.strFlexible("remark", "remark_name"),
            verifiedType = user.intFlexibleOrNull("verified_type", "verifiedType") ?: -1,
            verifiedTypeExt = user.intFlexible("verified_type_ext", "verifiedTypeExt"),
            mbRank = vip.mbRank,
            mbType = vip.mbType,
            svip = vip.svip,
            vvip = vip.vvip
        )
    }

    private data class TagStructInfo(
        val poiName: String = "",
        val poiUrl: String = "",
        val superTopicTag: String = "",
    )

    /** tag_struct 同时承载 POI 定位标签与超话标签，兼容数组 / JSON 字符串两种形态。 */
    private fun parseTagStruct(status: JsonObject): TagStructInfo {
        val raw = status["tag_struct"] ?: status["tagStruct"]
        val elements: List<JsonElement> = when (raw) {
            is JsonArray -> raw
            is JsonPrimitive -> runCatching {
                json.parseToJsonElement(raw.contentOrNull.orEmpty()) as? JsonArray
            }.getOrNull()?.toList() ?: emptyList()
            else -> emptyList()
        }
        if (elements.isEmpty()) return TagStructInfo()
        var poiName = ""
        var poiUrl = ""
        var superTopic = ""
        for (element in elements) {
            val item = element as? JsonObject ?: continue
            val oid = item.strFlexible("oid")
            val tagType = item.intFlexibleOrNull("tag_type", "tagType", "type") ?: 0
            val name = item.strFlexible("name", "tag_name", "title")
            val url = item.strFlexible("url", "link", "scheme")
            if ((tagType == 2 || oid.startsWith("1022:100101")) && poiName.isBlank()) {
                poiName = name
                poiUrl = url
            }
            if (oid.startsWith("1022:100808") && superTopic.isBlank()) {
                superTopic = name
            }
        }
        return TagStructInfo(poiName = poiName, poiUrl = poiUrl, superTopicTag = superTopic)
    }

    private fun extractMedia(status: JsonObject, fallbackPicInfos: JsonObject? = null): List<RippoMedia> {
        val items = mutableListOf<RippoMedia>()
        // m.weibo.cn 部分接口用 live_photo（带下划线）别名；两种键都认，避免整段实况视频地址丢失。
        val livePhotoElement = status["livephoto"]?.takeIf { it !is JsonNull } ?: status["live_photo"]
        val liveFromList = livePhotoMap(livePhotoElement) // fid -> video url (object list)
        val liveUrlsByIndex = livePhotoStringList(livePhotoElement)
        val liveBoolean = (livePhotoElement as? JsonPrimitive)?.booleanOrNull == true
            || status.boolFlexible("is_live_photo", "isLivePhoto")

        val pics = status.arr("pics", "pic", "images")
        pics?.forEachIndexed { index, element ->
            val pic = element as? JsonObject
            val thumbRaw = when (element) {
                is JsonPrimitive -> element.contentOrNull.orEmpty()
                is JsonObject -> listOf(
                    element.strFlexible("url", "thumbnail_url"),
                    element.obj("large")?.strFlexible("url"),
                    element.obj("largest")?.strFlexible("url"),
                    element.obj("mw2000")?.strFlexible("url")
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
                else -> ""
            }
            if (thumbRaw.isBlank() && pic == null) return@forEachIndexed
            val pid = pic?.strFlexible("pid", "idstr", "id")?.takeIf { it.isNotBlank() } ?: "pic_$index"
            val rawOriginal = pic?.let {
                listOf(
                    it.obj("largest")?.strFlexible("url"),
                    it.obj("mw2000")?.strFlexible("url"),
                    it.obj("large")?.strFlexible("url"),
                    it.obj("original")?.strFlexible("url"),
                    it.strFlexible("large_url", "original_url", "url")
                ).firstOrNull { !it.isNullOrBlank() }
            } ?: thumbRaw
            val original = resolveUnwatermarkedImageUrl(upgradeHttps(rawOriginal))
            val thumb = upgradeHttps(thumbRaw)
            val typeRaw = pic?.strFlexible("type").orEmpty()
            val fid = pic?.strFlexible("fid").orEmpty()
            val liveVideo = upgradeHttps(
                pic?.strFlexible("video", "live_video_url", "liveVideoUrl", "videoSrc")?.takeIf { it.isNotBlank() }
                    ?: liveFromList[fid]
                    ?: liveFromList["#$index"]
                    ?: liveUrlsByIndex.getOrNull(index)
                    ?: ""
            ).takeIf { it.isNotBlank() }
            val nestedLiveMap = pic?.let { livePhotoMap(it["livephoto"]) } ?: emptyMap()
            val nestedLive = nestedLiveMap[fid]
                ?: nestedLiveMap["#$index"]
                ?: nestedLiveMap["#0"]
                ?: pic?.strFlexible("livephoto")?.takeIf {
                    it.startsWith("http", ignoreCase = true) || it.startsWith("//")
                }
            val isLive = !liveVideo.isNullOrBlank() || !nestedLive.isNullOrBlank() ||
                typeRaw.equals("livephoto", ignoreCase = true) || liveBoolean
            val isGif = typeRaw.equals("gif", ignoreCase = true) || original.contains(".gif", ignoreCase = true)
            items.add(
                RippoMedia(
                    id = pid,
                    type = when {
                        isLive && (liveVideo != null || typeRaw.equals("livephoto", true) || liveBoolean || nestedLive != null) -> MediaType.LIVE_PHOTO
                        isLive -> MediaType.LIVE_PHOTO
                        isGif -> MediaType.GIF
                        else -> MediaType.IMAGE
                    },
                    thumbnailUrl = upgradeHttps(thumb),
                    originalUrl = original,
                    liveVideoUrl = liveVideo ?: nestedLive?.let { upgradeHttps(it) },
                    width = pic?.obj("geo")?.intFlexible("width") ?: pic?.intFlexible("width") ?: 0,
                    height = pic?.obj("geo")?.intFlexible("height") ?: pic?.intFlexible("height") ?: 0
                )
            )
        }

        if (items.isEmpty()) {
            val picInfos = status.obj("pic_infos", "picInfos") ?: fallbackPicInfos
            val orderedIds = status.arr("pic_ids", "picIds")?.mapNotNull {
                (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() }
            }?.takeIf { it.isNotEmpty() } ?: status.obj("pic_infos", "picInfos")?.keys?.toList().orEmpty()
            for ((index, pid) in orderedIds.withIndex()) {
                val info = (picInfos?.get(pid) as? JsonObject)
                    ?: (fallbackPicInfos?.get(pid) as? JsonObject)
                    ?: continue
                // 桌面 ajax pic_infos 的 thumbnail 是极小缩略图（~120-180px），bmiddle 常为 orj360；
                // 优先取 mw690 / large，再退回 bmiddle 与更高规格，最后才兜底 thumbnail。
                val thumb = upgradeHttps(
                    listOf(
                        info.obj("mw690")?.strFlexible("url"),
                        info.obj("large")?.strFlexible("url"),
                        info.obj("bmiddle")?.strFlexible("url"),
                        info.obj("mw2000")?.strFlexible("url"),
                        info.obj("largest")?.strFlexible("url"),
                        info.obj("original")?.strFlexible("url"),
                        info.strFlexible("url"),
                        info.obj("thumbnail")?.strFlexible("url")
                    ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
                )
                val rawOrig = listOf(
                    info.obj("largest")?.strFlexible("url"),
                    info.obj("mw2000")?.strFlexible("url"),
                    info.obj("original")?.strFlexible("url"),
                    info.obj("large")?.strFlexible("url"),
                    info.obj("mw690")?.strFlexible("url"),
                    info.obj("bmiddle")?.strFlexible("url"),
                    info.strFlexible("url"),
                    info.obj("thumbnail")?.strFlexible("url")
                ).firstOrNull { !it.isNullOrBlank() }.orEmpty()
                val original = resolveUnwatermarkedImageUrl(upgradeHttps(rawOrig))
                val liveVideo = upgradeHttps(
                    info.strFlexible("video", "live_video_url", "liveVideoUrl", "videoSrc")
                        .takeIf { it.isNotBlank() }
                        ?: liveFromList[pid]
                        ?: liveFromList["#$index"]
                        ?: liveUrlsByIndex.getOrNull(index)
                        ?: ""
                ).takeIf { it.isNotBlank() }
                val typeRaw = info.strFlexible("type")
                val isGif = typeRaw.equals("gif", ignoreCase = true) || original.contains(".gif", ignoreCase = true)
                val isLive = liveVideo != null || typeRaw.equals("livephoto", ignoreCase = true)
                val dimsObj = info.obj("largest") ?: info.obj("mw2000") ?: info.obj("original")
                    ?: info.obj("large") ?: info.obj("mw690") ?: info.obj("bmiddle")
                items.add(
                    RippoMedia(
                        id = pid,
                        type = when {
                            isLive -> MediaType.LIVE_PHOTO
                            isGif -> MediaType.GIF
                            else -> MediaType.IMAGE
                        },
                        thumbnailUrl = thumb,
                        originalUrl = original,
                        liveVideoUrl = liveVideo,
                        width = dimsObj?.intFlexible("width") ?: info.intFlexible("width"),
                        height = dimsObj?.intFlexible("height") ?: info.intFlexible("height")
                    )
                )
            }
        }

        val pageInfo = status.obj("page_info", "pageInfo")
        if (pageInfo != null) {
            val type = pageInfo.strFlexible("type")
            val objectType = pageInfo.strFlexible("object_type", "objectType")
            val mediaInfo = pageInfo.obj("media_info", "mediaInfo")
            val isVideo = type.equals("video", true) || objectType.equals("video", true) ||
                (mediaInfo != null && (mediaInfo.hasKey("stream_url", "stream_url_hd")))
            if (isVideo && mediaInfo != null) {
                val urls = pageInfo.obj("urls")
                // 多码率：优先 page_info.urls（mp4_720p_mp4 / mp4_hd_mp4 等），再回退 media_info 的 stream_url_*。
                fun pickStream(vararg keys: String): String {
                    val fromUrls = urls?.strFlexibleOrNull(*keys).orEmpty()
                    if (fromUrls.isNotBlank()) return upgradeHttps(fromUrls)
                    return upgradeHttps(mediaInfo.strFlexibleOrNull(*keys).orEmpty())
                }
                val fullHdStream = pickStream("mp4_1080p_mp4", "mp4_1080p", "stream_url_1080p")
                val hdStream = pickStream("mp4_720p_mp4", "mp4_hd_mp4", "stream_url_hd", "hd_stream_url")
                val sdStream = pickStream("mp4_sd_mp4", "mp4_ld_mp4", "stream_url_sd", "sd_stream_url")
                val videoUrl = hdStream.ifBlank {
                    upgradeHttps(mediaInfo.strFlexible("stream_url", "sd_stream_url"))
                }
                if (videoUrl.isNotBlank()) {
                    items.add(
                        RippoMedia(
                            id = pageInfo.strFlexible("object_id", "objectId").ifBlank { "video" },
                            type = MediaType.VIDEO,
                            thumbnailUrl = upgradeHttps(pagePicUrl(pageInfo)),
                            originalUrl = videoUrl,
                            width = mediaInfo.intFlexible("width"),
                            height = mediaInfo.intFlexible("height"),
                            durationSec = mediaInfo.doubleFlexible("duration", "duration_sec"),
                            sdStreamUrl = sdStream,
                            hdStreamUrl = hdStream,
                            fullHdStreamUrl = fullHdStream
                        )
                    )
                }
            }
        }
        return items
    }

    private fun mapPageCard(pageInfo: JsonObject?): RippoPageCard? {
        if (pageInfo == null) return null
        val type = pageInfo.strFlexible("type")
        val objectType = pageInfo.strFlexible("object_type", "objectType")
        if (type.equals("video", true) || objectType.equals("video", true)) return null
        val title = pageInfo.strFlexible("page_title", "pageTitle", "title")
        val pic = pagePicUrl(pageInfo)
        val url = pageInfo.strFlexible("page_url", "pageUrl", "object_url", "url", "scheme")
        if (title.isBlank() && pic.isBlank() && url.isBlank()) return null
        return RippoPageCard(
            title = title,
            pagePicUrl = upgradeHttps(pic),
            pageUrl = upgradeHttps(url),
            objectType = objectType.ifBlank { type }
        )
    }

    private fun pagePicUrl(pageInfo: JsonObject): String {
        return when (val value = pageInfo["page_pic"] ?: pageInfo["pagePic"]) {
            is JsonPrimitive -> value.contentOrNull.orEmpty()
            is JsonObject -> value.strFlexible("url", "large_url", "original_url")
            else -> ""
        }
    }

    private fun livePhotoMap(element: JsonElement?): Map<String, String> {
        val array = when (element) {
            is JsonArray -> element
            is JsonObject -> JsonArray(listOf(element))
            else -> return emptyMap()
        }
        val out = LinkedHashMap<String, String>()
        array.forEachIndexed { index, item ->
            val obj = item as? JsonObject ?: return@forEachIndexed
            val video = obj.strFlexible("video", "url", "live_video_url", "videoSrc")
            if (video.isBlank()) return@forEachIndexed
            val rawFid = obj.strFlexible("fid", "id", "pid")
            val fid = rawFid.ifBlank { index.toString() }
            out[fid] = video
            // 仅当该条 livephoto 没有自带 fid 时才允许按位置回退，避免把首条实况视频误绑到无 fid 的普通图。
            if (rawFid.isBlank()) out["#$index"] = video
        }
        return out
    }

    private fun livePhotoStringList(element: JsonElement?): List<String> {
        if (element is JsonPrimitive) {
            val text = element.contentOrNull?.takeIf { it.isNotBlank() } ?: return emptyList()
            return if (text.startsWith("http", ignoreCase = true) || text.startsWith("//")) {
                listOf(text)
            } else {
                emptyList()
            }
        }
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
    }

    private fun mapSuperTopicTag(status: JsonObject): String {
        val direct = status.strFlexible("super_topic_tag", "supertopic_tag", "superTopicTag", "topic_tag")
        if (direct.isNotBlank()) return direct
        val obj = status.obj("super_topic", "supertopic", "superTopic")
        if (obj != null) {
            return obj.strFlexible("tag_name", "topic_name", "name", "title", "tag")
        }
        val topicObj = status.obj("topic")
        if (topicObj != null) return topicObj.strFlexible("tag_name", "topic_name", "name", "title")
        return ""
    }

    private fun detectAdOrPromoted(status: JsonObject, isTop: Boolean): Boolean {
        val promotion = status["promotion"]
        if (promotion != null && promotion !is JsonNull) return true
        if ((status.intFlexibleOrNull("ad_state", "adState") ?: 0) != 0) return true
        val mblogType = status.intFlexibleOrNull("mblogtype", "mblog_type") ?: 0
        if (mblogType != 0 && !isTop) return true
        val pageObjType = status.obj("page_info", "pageInfo")?.strFlexible("object_type", "objectType").orEmpty()
        if (pageObjType.equals("ad", ignoreCase = true) || pageObjType.equals("promotion", ignoreCase = true)) return true
        return status.boolFlexible("is_ad", "is_promoted", "promoted")
    }

    companion object {
        private val BR_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
        private val TAG_REGEX = Regex("<[^>]+>")
        private val MULTI_NEWLINE_REGEX = Regex("\n{3,}")
        /** W5C-2：fetch_hot=1 污染段标题关键词（热门频道 / 推荐等）。 */
        private val GROUP_SECTION_HOT_KEYWORDS = listOf("热门", "频道", "推荐")
        internal val SVIP_MB_TYPES = setOf(12, 14, 17)

        internal data class ResolvedUserVip(
            val mbRank: Int,
            val mbType: Int,
            val svip: Int,
            val vvip: Int,
        )

        /**
         * 统一解析会员等级与 SVIP/VVIP 标记（供 WeiboDtoParser 与 WeiboActionApi 共用）。
         * 注意：不要用 icon URL 子串（如 CDN 的 `vvip_1.png` / `vvip_7.png`）推断 VVIP；
         * 仅接受显式 `vvip`/`vvip_level`/`is_vvip` 标记或未显式置 0 时的 `type == "vvip"`，
         * 避免首页信息流与个人主页 / 正文页出现徽标不一致。
         */
        internal fun resolveUserVip(user: JsonObject): ResolvedUserVip {
            var mbRank = user.intFlexible("mbrank", "mb_rank", "mbRank")
            var mbType = user.intFlexible("mbtype", "mb_type", "mbType")
            var svip = user.vipFlag("svip", "svip_level", "is_svip")
            var vvip = user.vipFlag("vvip", "vvip_level", "is_vvip")
            val userHasExplicitSvip = user.hasKey("svip", "svip_level", "is_svip")
            val userHasExplicitVvip = user.hasKey("vvip", "vvip_level", "is_vvip")
            val vipIcons = user.arr("icon_list")?.mapNotNull { it as? JsonObject }.orEmpty()
                .filter { item ->
                    val type = item.strFlexible("type").lowercase()
                    type == "vip" || type == "svip" || type == "vvip"
                }
            for (icon in vipIcons) {
                val type = icon.strFlexible("type").lowercase()
                val vipData = icon.obj("data")
                if (mbRank == 0 && vipData != null) {
                    mbRank = vipData.intFlexibleOrNull("level", "vip_level", "mbrank", "mb_rank", "mbRank") ?: 0
                }
                if (mbType == 0 && vipData != null) {
                    mbType = vipData.intFlexibleOrNull("mbtype", "mb_type", "mbType") ?: 0
                }
                if (svip == 0 && vipData != null) {
                    svip = vipData.vipFlag("svip", "svip_level", "is_svip")
                }
                if (vvip == 0 && vipData != null) {
                    vvip = vipData.vipFlag("vvip", "vvip_level", "is_vvip")
                }
                val dataHasExplicitVvip = vipData?.hasKey("vvip", "vvip_level", "is_vvip") == true
                val dataHasExplicitSvip = vipData?.hasKey("svip", "svip_level", "is_svip") == true
                if (vvip == 0 && type == "vvip" && !userHasExplicitVvip && !dataHasExplicitVvip) {
                    vvip = 1
                }
                if (svip == 0 && type == "svip" && !userHasExplicitSvip && !dataHasExplicitSvip) {
                    svip = 1
                }
            }
            if (svip == 0 && vvip == 0 && mbType in SVIP_MB_TYPES) {
                svip = 1
            }
            return ResolvedUserVip(mbRank = mbRank, mbType = mbType, svip = svip, vvip = vvip)
        }
        private val SINAIMG_SIZE_REGEX = Regex(
            "(https?://[^/]*sinaimg\\.cn/)(?:orj180|orj360|orj480|orj960|orj1080|bmiddle|thumbnail|mw690|wap180|wap360|thumb150|thumb180)(/)"
        )
        private val SINAIMG_DEDUP_SIZE_REGEX = Regex(
            "/\\b(?:orj180|orj360|orj480|orj960|orj1080|bmiddle|thumbnail|mw690|mw2000|largest|original|large|wap180|wap360|thumb150|thumb180)\\b/",
            RegexOption.IGNORE_CASE,
        )
        private val SINAIMG_HOST_REGEX = Regex(
            "^(?:wx|ww|w|tva|tvax)\\d*\\.sinaimg\\.(cn|com)$",
            RegexOption.IGNORE_CASE,
        )
        private val PLACEHOLDER_MEDIA_ID_REGEX = Regex("^(?:video|pic_\\d+)$", RegexOption.IGNORE_CASE)
        private val SAFE_PID_REGEX = Regex("^[A-Za-z0-9_-]{8,}$")
        private val ANCHOR_BLOCK_REGEX = Regex(
            "<a\\b([^>]*)>(.*?)</a>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val HREF_ATTR_REGEX = Regex(
            "\\bhref\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))",
            RegexOption.IGNORE_CASE,
        )
        private val DATA_URL_ATTR_REGEX = Regex(
            "\\bdata-url\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))",
            RegexOption.IGNORE_CASE,
        )
        private val VIEW_IMAGE_LABEL = "查看图片"

        /**
         * 转发微博去重：Weibo 经常把 `retweeted_status.page_info`（或同一媒体）镜像到外层转发帖上，
         * 按 `type` + 非占位 `id` + 归一化流/原图/视频封面 URL 从外层移除重复项，确保只在原博卡片渲染一次。
         */
        internal fun deduplicateRepostMedia(
            outerMedia: List<RippoMedia>,
            repostMedia: List<RippoMedia>,
        ): List<RippoMedia> {
            if (outerMedia.isEmpty() || repostMedia.isEmpty()) return outerMedia
            return outerMedia.filterNot { outer ->
                repostMedia.any { repost -> isSameRepostMedia(outer, repost) }
            }
        }

        private fun isSameRepostMedia(outer: RippoMedia, repost: RippoMedia): Boolean {
            if (outer.type != repost.type) return false
            val outerId = outer.id.trim()
            val repostId = repost.id.trim()
            if (outerId.isNotEmpty() &&
                repostId.isNotEmpty() &&
                !isPlaceholderMediaId(outerId) &&
                !isPlaceholderMediaId(repostId) &&
                outerId.equals(repostId, ignoreCase = true)
            ) {
                return true
            }
            if (outer.type == MediaType.VIDEO) {
                val outerStreams = videoStreamKeys(outer)
                val repostStreams = videoStreamKeys(repost)
                if (outerStreams.isNotEmpty() && outerStreams.any { it in repostStreams }) return true
                val outerThumb = normalizeImageUrlForDedup(outer.thumbnailUrl)
                val repostThumb = normalizeImageUrlForDedup(repost.thumbnailUrl)
                if (outerThumb.isNotEmpty() && outerThumb == repostThumb) return true
                return false
            }
            val outerOrig = normalizeImageUrlForDedup(outer.originalUrl)
            val repostOrig = normalizeImageUrlForDedup(repost.originalUrl)
            if (outerOrig.isNotEmpty() && outerOrig == repostOrig) return true
            if (outer.type == MediaType.LIVE_PHOTO) {
                val outerLive = normalizeStreamUrlForDedup(outer.liveVideoUrl.orEmpty())
                val repostLive = normalizeStreamUrlForDedup(repost.liveVideoUrl.orEmpty())
                if (outerLive.isNotEmpty() && outerLive == repostLive) return true
            }
            return false
        }

        private fun videoStreamKeys(media: RippoMedia): Set<String> = buildSet {
            listOf(media.originalUrl, media.hdStreamUrl, media.sdStreamUrl, media.fullHdStreamUrl)
                .map(::normalizeStreamUrlForDedup)
                .filter { it.isNotEmpty() }
                .forEach(::add)
        }

        private fun isPlaceholderMediaId(id: String): Boolean =
            id.isBlank() || PLACEHOLDER_MEDIA_ID_REGEX.matches(id.trim())

        private fun normalizeStreamUrlForDedup(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return ""
            val upgraded = upgradeHttps(trimmed)
            val withoutFrag = upgraded.substringBefore('#').substringBefore('?')
            val schemeEnd = withoutFrag.indexOf("://")
            if (schemeEnd < 0) return withoutFrag.trimEnd('/').lowercase()
            val scheme = withoutFrag.substring(0, schemeEnd).lowercase()
            val rest = withoutFrag.substring(schemeEnd + 3)
            val slashIdx = rest.indexOf('/')
            val host = (if (slashIdx >= 0) rest.substring(0, slashIdx) else rest).lowercase()
            val path = (if (slashIdx >= 0) rest.substring(slashIdx) else "").trimEnd('/')
            return "$scheme://$host$path"
        }

        private fun normalizeImageUrlForDedup(rawUrl: String): String {
            val base = normalizeStreamUrlForDedup(rawUrl)
            if (base.isEmpty()) return ""
            val schemeEnd = base.indexOf("://")
            if (schemeEnd < 0) return base
            val rest = base.substring(schemeEnd + 3)
            val slashIdx = rest.indexOf('/')
            val rawHost = if (slashIdx >= 0) rest.substring(0, slashIdx) else rest
            val rawPath = if (slashIdx >= 0) rest.substring(slashIdx) else ""
            val hostMatch = SINAIMG_HOST_REGEX.matchEntire(rawHost)
            val host = if (hostMatch != null) "sinaimg.${hostMatch.groupValues[1].lowercase()}" else rawHost
            val path = SINAIMG_DEDUP_SIZE_REGEX.replace(rawPath, "/large/").lowercase()
            return "https://$host$path"
        }

        /**
         * 解析并保留博文/转发评论/回复中「查看图片」等内联图片的 HTTPS 直链：
         * - 从 `url_struct` 提取 `ori_url` / `long_url` / `pic_infos` / `pic_ids` 映射 `short_url` 与「查看图片」候选；
         * - 在 `rawHtml` 的 `<a>` 标签中升级 `http://` / `//` 图片直链，并把 `t.cn` 或非直链 `href` 替换为解析后的直链；
         * - 若 `rawHtml` 为空或缺少 `<a>` 包裹，且 `plainText` 含「查看图片」或 `short_url`，则注入 `<a href="...">` 标签。
         */
        internal fun resolveInlineImageLinks(
            rawHtml: String,
            plainText: String,
            status: JsonObject,
            fallbackPicInfos: JsonObject? = null,
        ): String {
            val localPicInfos = status.obj("pic_infos", "picInfos") ?: fallbackPicInfos
            val shortUrlMap = LinkedHashMap<String, String>()
            val viewImageCandidates = ArrayList<String>()

            status.arr("url_struct", "urlStruct")?.forEach { element ->
                val entry = element as? JsonObject ?: return@forEach
                val resolvedUrl = resolveImageUrlFromUrlStruct(entry, localPicInfos, fallbackPicInfos)
                    ?: return@forEach
                val shortUrl = entry.strFlexible("short_url", "shortUrl").trim()
                if (shortUrl.isNotEmpty()) {
                    registerShortUrlKey(shortUrlMap, shortUrl, resolvedUrl)
                }
                val title = entry.strFlexible("url_title", "urlTitle", "title").trim()
                if (title.contains(VIEW_IMAGE_LABEL) || shortUrl.isEmpty()) {
                    viewImageCandidates.add(resolvedUrl)
                }
            }

            val hasAnchor = rawHtml.contains("<a", ignoreCase = true)
            val hasViewImageInPlain = plainText.contains(VIEW_IMAGE_LABEL)
            val hasViewImageInHtml = rawHtml.contains(VIEW_IMAGE_LABEL)
            if (!hasAnchor && shortUrlMap.isEmpty() && !hasViewImageInPlain && !hasViewImageInHtml) {
                return rawHtml
            }
            if (rawHtml.isNotBlank() && shortUrlMap.isEmpty() && viewImageCandidates.isEmpty()) {
                // 仅升级已有的 http:// 或 // 图片直链 href。
                return if (hasAnchor) rewriteAnchorsWithResolvedImages(rawHtml, shortUrlMap, emptyList()) else rawHtml
            }

            if (rawHtml.isNotBlank()) {
                var candidateCursor = 0
                val rewritten = if (hasAnchor) {
                    ANCHOR_BLOCK_REGEX.replace(rawHtml) { match ->
                        val attrs = match.groupValues[1]
                        val inner = match.groupValues[2]
                        val href = extractRegexAttrValue(HREF_ATTR_REGEX, attrs)
                        val dataUrl = extractRegexAttrValue(DATA_URL_ATTR_REGEX, attrs)
                        val innerLabel = stripHtml(inner)
                        val isViewImage = innerLabel.contains(VIEW_IMAGE_LABEL)

                        val mappedByShortUrl = lookupShortUrl(shortUrlMap, href)
                            ?: lookupShortUrl(shortUrlMap, dataUrl)
                        val upgradedDirect = href
                            .takeIf { it.isNotBlank() && WeiboRichTextParser.isDirectImageUrl(it) }
                            ?.let(::normalizeResolvedImageUrl)
                        val targetUrl = mappedByShortUrl
                            ?: upgradedDirect
                            ?: if (isViewImage && candidateCursor < viewImageCandidates.size) {
                                viewImageCandidates[candidateCursor++]
                            } else {
                                null
                            }

                        if (targetUrl != null && targetUrl != href) {
                            val updatedAttrs = replaceOrAppendHref(attrs, targetUrl)
                            "<a$updatedAttrs>$inner</a>"
                        } else {
                            match.value
                        }
                    }
                } else {
                    rawHtml
                }

                // 若仍有未被 <a> 包裹的纯文本 short_url 或「查看图片」，则安全注入链接。
                var result = rewritten
                for ((shortUrl, imageUrl) in shortUrlMap) {
                    if (result.contains(shortUrl) && !isInsideAnchorHrefOrText(result, shortUrl)) {
                        val label = if (isViewImageInStruct(status, shortUrl)) VIEW_IMAGE_LABEL else shortUrl
                        result = replaceOutsideTags(result, shortUrl, """<a href="${escapeHtmlAttr(imageUrl)}">$label</a>""")
                    }
                }
                if (result.contains(VIEW_IMAGE_LABEL) &&
                    candidateCursor < viewImageCandidates.size &&
                    !anchorAlreadyWrapsViewImage(result)
                ) {
                    val url = viewImageCandidates[candidateCursor]
                    result = replaceOutsideTags(
                        result,
                        VIEW_IMAGE_LABEL,
                        """<a href="${escapeHtmlAttr(url)}">$VIEW_IMAGE_LABEL</a>""",
                        firstOnly = true,
                    )
                }
                return result
            }

            if (plainText.isBlank() || (shortUrlMap.isEmpty() && viewImageCandidates.isEmpty())) {
                return rawHtml
            }
            var built = escapeHtmlText(plainText)
            for ((shortUrl, imageUrl) in shortUrlMap) {
                val escapedShort = escapeHtmlText(shortUrl)
                if (built.contains(escapedShort)) {
                    val label = if (isViewImageInStruct(status, shortUrl)) VIEW_IMAGE_LABEL else escapedShort
                    built = built.replace(escapedShort, """<a href="${escapeHtmlAttr(imageUrl)}">$label</a>""")
                }
            }
            if (built.contains(VIEW_IMAGE_LABEL) &&
                viewImageCandidates.isNotEmpty() &&
                !anchorAlreadyWrapsViewImage(built)
            ) {
                val url = viewImageCandidates.first()
                built = built.replaceFirst(
                    VIEW_IMAGE_LABEL,
                    """<a href="${escapeHtmlAttr(url)}">$VIEW_IMAGE_LABEL</a>""",
                )
            }
            return if (built.contains("<a href=")) built else rawHtml
        }

        private fun rewriteAnchorsWithResolvedImages(
            rawHtml: String,
            shortUrlMap: Map<String, String>,
            viewImageCandidates: List<String>,
        ): String {
            var cursor = 0
            return ANCHOR_BLOCK_REGEX.replace(rawHtml) { match ->
                val attrs = match.groupValues[1]
                val inner = match.groupValues[2]
                val href = extractRegexAttrValue(HREF_ATTR_REGEX, attrs)
                val dataUrl = extractRegexAttrValue(DATA_URL_ATTR_REGEX, attrs)
                val mapped = lookupShortUrl(shortUrlMap, href) ?: lookupShortUrl(shortUrlMap, dataUrl)
                val target = mapped
                    ?: href.takeIf { it.isNotBlank() && WeiboRichTextParser.isDirectImageUrl(it) }
                        ?.let(::normalizeResolvedImageUrl)
                    ?: if (stripHtml(inner).contains(VIEW_IMAGE_LABEL) && cursor < viewImageCandidates.size) {
                        viewImageCandidates[cursor++]
                    } else {
                        null
                    }
                if (target != null && target != href) {
                    "<a${replaceOrAppendHref(attrs, target)}>$inner</a>"
                } else {
                    match.value
                }
            }
        }

        private fun resolveImageUrlFromUrlStruct(
            entry: JsonObject,
            localPicInfos: JsonObject?,
            fallbackPicInfos: JsonObject?,
        ): String? {
            // 1. 直接链接字段
            for (key in listOf("ori_url", "oriUrl", "long_url", "longUrl", "url")) {
                val raw = entry.strFlexible(key).trim()
                if (raw.isNotEmpty() && WeiboRichTextParser.isDirectImageUrl(raw)) {
                    return normalizeResolvedImageUrl(raw)
                }
            }
            // 2. url_struct 自带的 pic_infos
            val structPicInfos = entry.obj("pic_infos", "picInfos")
            val structPicIds = entry.arr("pic_ids", "picIds")?.mapNotNull {
                (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { id -> id.isNotEmpty() }
            }.orEmpty()
            if (structPicInfos != null && structPicInfos.isNotEmpty()) {
                val ordered = structPicIds.ifEmpty { structPicInfos.keys.toList() }
                for (pid in ordered) {
                    val info = structPicInfos[pid] as? JsonObject ?: continue
                    bestUrlFromPicInfo(info)?.let { return normalizeResolvedImageUrl(it) }
                }
            }
            // 3. 在 status.pic_infos / parentPicInfos 中按 pic_ids 查找
            for (pid in structPicIds) {
                val info = (localPicInfos?.get(pid) as? JsonObject)
                    ?: (fallbackPicInfos?.get(pid) as? JsonObject)
                if (info != null) {
                    bestUrlFromPicInfo(info)?.let { return normalizeResolvedImageUrl(it) }
                }
            }
            // 4. 仅剩 pid 时拼接 sinaimg large HTTPS URL
            val fallbackPid = structPicIds.firstOrNull { SAFE_PID_REGEX.matches(it) }
                ?: entry.strFlexible("pic_id", "picId", "pid").trim().takeIf { SAFE_PID_REGEX.matches(it) }
            if (fallbackPid != null) {
                return "https://wx1.sinaimg.cn/large/$fallbackPid.jpg"
            }
            return null
        }

        private fun bestUrlFromPicInfo(info: JsonObject): String? = listOf(
            info.obj("largest")?.strFlexible("url"),
            info.obj("mw2000")?.strFlexible("url"),
            info.obj("original")?.strFlexible("url"),
            info.obj("large")?.strFlexible("url"),
            info.obj("mw690")?.strFlexible("url"),
            info.obj("bmiddle")?.strFlexible("url"),
            info.strFlexible("url"),
            info.obj("thumbnail")?.strFlexible("url"),
        ).firstOrNull { !it.isNullOrBlank() }

        private fun normalizeResolvedImageUrl(raw: String): String =
            resolveUnwatermarkedImageUrl(upgradeHttps(raw.trim()))

        private fun registerShortUrlKey(
            map: MutableMap<String, String>,
            shortUrl: String,
            resolvedUrl: String,
        ) {
            map[shortUrl] = resolvedUrl
            val upgraded = upgradeHttps(shortUrl)
            map[upgraded] = resolvedUrl
            if (shortUrl.startsWith("https://", ignoreCase = true)) {
                map["http://" + shortUrl.substring(8)] = resolvedUrl
            }
        }

        private fun lookupShortUrl(map: Map<String, String>, candidate: String): String? {
            if (candidate.isBlank() || map.isEmpty()) return null
            val trimmed = candidate.trim()
            return map[trimmed]
                ?: map[upgradeHttps(trimmed)]
                ?: if (trimmed.startsWith("https://", ignoreCase = true)) {
                    map["http://" + trimmed.substring(8)]
                } else {
                    null
                }
        }

        private fun extractRegexAttrValue(regex: Regex, attrs: String): String {
            val match = regex.find(attrs) ?: return ""
            val raw = match.groupValues[2].ifEmpty { match.groupValues[3] }.ifEmpty { match.groupValues[4] }
            return raw.replace("&amp;", "&").trim()
        }

        private fun replaceOrAppendHref(attrs: String, newHref: String): String {
            val escaped = escapeHtmlAttr(newHref)
            return if (HREF_ATTR_REGEX.containsMatchIn(attrs)) {
                HREF_ATTR_REGEX.replace(attrs) { """href="$escaped"""" }
            } else {
                """$attrs href="$escaped""""
            }
        }

        private fun isViewImageInStruct(status: JsonObject, shortUrl: String): Boolean {
            val structs = status.arr("url_struct", "urlStruct") ?: return false
            val norm = upgradeHttps(shortUrl.trim())
            return structs.any { element ->
                val obj = element as? JsonObject ?: return@any false
                val s = obj.strFlexible("short_url", "shortUrl").trim()
                upgradeHttps(s) == norm && obj.strFlexible("url_title", "urlTitle", "title").contains(VIEW_IMAGE_LABEL)
            }
        }

        private fun isInsideAnchorHrefOrText(html: String, target: String): Boolean =
            ANCHOR_BLOCK_REGEX.findAll(html).any { it.value.contains(target) }

        private fun anchorAlreadyWrapsViewImage(html: String): Boolean =
            ANCHOR_BLOCK_REGEX.findAll(html).any { match ->
                val href = extractRegexAttrValue(HREF_ATTR_REGEX, match.groupValues[1])
                stripHtml(match.groupValues[2]).contains(VIEW_IMAGE_LABEL) &&
                    WeiboRichTextParser.isDirectImageUrl(href)
            }

        private fun replaceOutsideTags(
            html: String,
            target: String,
            replacement: String,
            firstOnly: Boolean = false,
        ): String {
            if (target.isEmpty()) return html
            val sb = StringBuilder(html.length + replacement.length)
            var i = 0
            var replaced = false
            while (i < html.length) {
                if (firstOnly && replaced) {
                    sb.append(html, i, html.length)
                    break
                }
                val lt = html.indexOf('<', i)
                if (lt < 0) {
                    val segment = html.substring(i)
                    sb.append(if (firstOnly) segment.replaceFirst(target, replacement) else segment.replace(target, replacement))
                    break
                }
                if (lt > i) {
                    val segment = html.substring(i, lt)
                    if (segment.contains(target)) {
                        sb.append(if (firstOnly) segment.replaceFirst(target, replacement) else segment.replace(target, replacement))
                        replaced = true
                    } else {
                        sb.append(segment)
                    }
                }
                val gt = html.indexOf('>', lt)
                if (gt < 0) {
                    sb.append(html, lt, html.length)
                    break
                }
                sb.append(html, lt, gt + 1)
                i = gt + 1
            }
            return sb.toString()
        }

        private fun escapeHtmlText(text: String): String = text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

        private fun escapeHtmlAttr(value: String): String = value
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

        val defaultJson: Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

        fun stripHtml(html: String): String {
            if (html.isBlank()) return ""
            WeiboEmoticonRegistry.harvestFromHtml(html)
            val withEmoticonText = WeiboEmoticonRegistry.replaceEmoticonImagesWithAlt(html)
            val withNewlines = BR_REGEX.replace(withEmoticonText, "\n")
            val stripped = TAG_REGEX.replace(withNewlines, "")
            val decoded = stripped
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ")
            return MULTI_NEWLINE_REGEX.replace(decoded, "\n\n").trim()
        }

        fun resolveUnwatermarkedImageUrl(url: String): String {
            if (url.isBlank()) return ""
            return SINAIMG_SIZE_REGEX.replace(url) { match ->
                "${match.groupValues[1]}large${match.groupValues[2]}"
            }
        }

        fun upgradeHttps(url: String): String {
            val cleaned = url.trim().replace("\\/", "/")
            return when {
                cleaned.startsWith("//") -> "https:$cleaned"
                cleaned.startsWith("http://", ignoreCase = true) -> "https://" + cleaned.substring(7)
                else -> cleaned
            }
        }

        internal fun pickAvatarUrl(user: JsonObject?, extraKeys: List<String> = emptyList()): String {
            if (user == null) return ""
            val keys = extraKeys.ifEmpty { DEFAULT_AVATAR_KEYS }
            var fallbackUrl = ""
            for (key in keys) {
                val primitive = user[key] as? JsonPrimitive ?: continue
                val raw = primitive.contentOrNull?.trim()?.replace("\\/", "/").orEmpty()
                if (raw.isEmpty() || raw.equals("null", true) || raw.equals("none", true) || raw.equals("undefined", true)) {
                    continue
                }
                if (!(raw.startsWith("https://", true) || raw.startsWith("http://", true) || raw.startsWith("//"))) {
                    continue
                }
                val upgraded = upgradeHttps(raw)
                val isPlaceholder = upgraded.contains("default_avatar", ignoreCase = true)
                if (!isPlaceholder) return upgraded
                if (fallbackUrl.isEmpty()) fallbackUrl = upgraded
            }
            return fallbackUrl
        }

        private val DEFAULT_AVATAR_KEYS = listOf(
            "profile_image_url",
            "avatar_hd",
            "avatar_hd_url",
            "avatar_large",
            "profile_image_hd",
            "avatar_url",
            "avatar",
            "profile_image",
            "profile_pic",
            "head_img",
            "headimg",
            "head_icon",
            "group_avatar",
            "group_img",
            "cover_image",
            "user_avatar",
            "logo",
            "icon",
            "face",
            "big_avatar",
            "small_avatar"
        )

        /**
         * 规范化属地文案：去掉「发布于」「IP属地：」「IP 属地：」等前缀与多余空白，
         * 统一成裸地名（如「广东」），避免下游拼出「IP 属地：发布于 广东」双重前缀。
         */
        fun normalizeRegionName(raw: String): String {
            var text = raw.trim()
            val prefixes = listOf("IP属地", "IP 属地", "发布于")
            var changed = true
            while (changed && text.isNotEmpty()) {
                changed = false
                for (prefix in prefixes) {
                    if (text.startsWith(prefix)) {
                        text = text.removePrefix(prefix).trimStart(' ', ':', '：', '·').trim()
                        changed = true
                    }
                }
            }
            return text
        }

        private fun parseLikedFlag(element: JsonElement?): Boolean? {
            if (element == null || element is JsonNull) return null
            val primitive = element as? JsonPrimitive ?: return null
            primitive.booleanOrNull?.let { return it }
            primitive.intOrNull?.let { return it > 0 }
            primitive.contentOrNull?.trim()?.let { raw ->
                raw.toIntOrNull()?.let { return it > 0 }
                raw.toDoubleOrNull()?.let { return it > 0 }
                if (raw.equals("true", ignoreCase = true)) return true
                if (raw.equals("false", ignoreCase = true)) return false
            }
            return null
        }
    }
}

// ---- flexible JsonObject accessors used by the defensive parser ----

internal fun JsonObject.hasKey(vararg keys: String): Boolean = keys.any { containsKey(it) }

internal fun JsonObject.strFlexible(vararg keys: String): String = strFlexibleOrNull(*keys).orEmpty()

internal fun JsonObject.strFlexibleOrNull(vararg keys: String): String? {
    for (key in keys) {
        val value = this[key] ?: continue
        if (value is JsonNull) continue
        val primitive = value as? JsonPrimitive ?: continue
        val text = primitive.contentOrNull
        if (!text.isNullOrBlank()) return text
        if (text != null && text.isNotEmpty()) return text
    }
    return null
}

internal fun JsonObject.intFlexible(vararg keys: String): Int = intFlexibleOrNull(*keys) ?: 0

/** Parses VIP flags that may arrive as int level (`1`/`2`), string (`"1"`/`"true"`), or boolean (`true`). */
internal fun JsonObject.vipFlag(vararg keys: String): Int {
    for (key in keys) {
        val value = this[key] ?: continue
        val primitive = value as? JsonPrimitive ?: continue
        primitive.booleanOrNull?.let { if (it) return 1 else continue }
        primitive.intOrNull?.let { if (it > 0) return it else continue }
        primitive.doubleOrNull?.let { if (it > 0.0) return it.toInt().coerceAtLeast(1) else continue }
        val raw = primitive.contentOrNull?.trim()?.lowercase() ?: continue
        when (raw) {
            "true", "yes" -> return 1
            "false", "no", "" -> continue
        }
        raw.toDoubleOrNull()?.let { if (it > 0.0) return it.toInt().coerceAtLeast(1) }
    }
    return 0
}

internal fun JsonObject.intFlexibleOrNull(vararg keys: String): Int? {
    for (key in keys) {
        val value = this[key] ?: continue
        val primitive = value as? JsonPrimitive ?: continue
        primitive.intOrNull?.let { return it }
        primitive.doubleOrNull?.let { return it.toInt() }
        val raw = primitive.contentOrNull?.replace(",", "")?.trim() ?: continue
        raw.toDoubleOrNull()?.let { return it.toInt() }
    }
    return null
}

internal fun JsonObject.doubleFlexible(vararg keys: String): Int {
    for (key in keys) {
        val value = this[key] ?: continue
        val primitive = value as? JsonPrimitive ?: continue
        primitive.doubleOrNull?.let { return it.toInt() }
        val raw = primitive.contentOrNull?.replace(",", "")?.trim() ?: continue
        raw.toDoubleOrNull()?.let { return it.toInt() }
    }
    return 0
}

internal fun JsonObject.boolFlexible(vararg keys: String): Boolean = boolFlexibleOrNull(*keys) ?: false

internal fun JsonObject.boolFlexibleOrNull(vararg keys: String): Boolean? {
    for (key in keys) {
        val value = this[key] ?: continue
        val primitive = value as? JsonPrimitive ?: continue
        primitive.booleanOrNull?.let { return it }
        primitive.intOrNull?.let { return it != 0 }
        val raw = primitive.contentOrNull?.trim()?.lowercase() ?: continue
        when (raw) {
            "true", "1", "yes" -> return true
            "false", "0", "no" -> return false
        }
        raw.toDoubleOrNull()?.let { return it != 0.0 }
    }
    return null
}

internal fun JsonObject.obj(vararg keys: String): JsonObject? {
    for (key in keys) {
        val value = this[key] as? JsonObject ?: continue
        return value
    }
    return null
}

internal fun JsonObject.arr(vararg keys: String): JsonArray? {
    for (key in keys) {
        val value = this[key] as? JsonArray ?: continue
        return value
    }
    return null
}

@Serializable
internal data class MobileTimelineResponse(
    val ok: Int = 0,
    val msg: String? = null,
    val data: MobileTimelineData? = null
)

@Serializable
internal data class MobileTimelineData(
    val statuses: List<StatusDto> = emptyList()
)

@Serializable
internal data class AjaxTimelineResponse(
    val ok: Int = 0,
    val message: String? = null,
    val statuses: List<StatusDto> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean? = null,
    @SerialName("max_id") val maxId: JsonElement? = null
)

@Serializable
internal data class AjaxGroupsResponse(
    val ok: Int = 0,
    val groups: List<GroupSectionDto> = emptyList()
)

@Serializable
internal data class GroupSectionDto(
    val title: String = "",
    val group: List<GroupItemDto> = emptyList()
)

@Serializable
internal data class GroupItemDto(
    val gid: String = "",
    val title: String = "",
    val sysgroup: Int? = null
)

/**
 * Loose DTO kept for WeiboActionApi compatibility: problematic fields are
 * [JsonElement]s so string/number/object variants decode instead of failing.
 */
@Serializable
internal data class StatusDto(
    val id: JsonElement? = null,
    val idstr: String? = null,
    val mid: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val source: String? = null,
    val text: String? = null,
    @SerialName("text_raw") val textRaw: String? = null,
    val user: UserDto? = null,
    @SerialName("reposts_count") val repostsCount: JsonElement? = null,
    @SerialName("comments_count") val commentsCount: JsonElement? = null,
    @SerialName("attitudes_count") val attitudesCount: JsonElement? = null,
    @SerialName("attitudes_status") val attitudesStatus: JsonElement? = null,
    @SerialName("is_liked") val isLiked: JsonElement? = null,
    val favorited: JsonElement? = null,
    @SerialName("retweeted_status") val retweetedStatus: StatusDto? = null,
    val mblogtype: JsonElement? = null,
    val isTop: JsonElement? = null,
    val promotion: JsonElement? = null,
    @SerialName("ad_state") val adState: JsonElement? = null,
    val pics: List<MobilePicDto>? = null,
    val livephoto: JsonElement? = null,
    @SerialName("pic_ids") val picIds: List<String>? = null,
    @SerialName("pic_infos") val picInfos: Map<String, AjaxPicInfoDto>? = null,
    @SerialName("page_info") val pageInfo: PageInfoDto? = null
)

@Serializable
internal data class UserDto(
    val id: JsonElement? = null,
    val idstr: String? = null,
    @SerialName("screen_name") val screenName: String? = null,
    @SerialName("profile_image_url") val profileImageUrl: String? = null,
    val verified: JsonElement? = null,
    @SerialName("verified_reason") val verifiedReason: String? = null
)

@Serializable
internal data class MobilePicDto(
    val pid: String? = null,
    val url: String? = null,
    val type: String? = null,
    val fid: String? = null,
    val video: String? = null,
    val geo: PicGeoDto? = null,
    val large: PicUrlDto? = null,
    val largest: PicUrlDto? = null,
    val mw2000: PicUrlDto? = null
)

@Serializable
internal data class LivePhotoDto(
    val fid: String? = null,
    val video: String? = null
)

@Serializable
internal data class PicGeoDto(
    val width: Int = 0,
    val height: Int = 0
)

@Serializable
internal data class PicUrlDto(
    val url: String? = null,
    val width: Int = 0,
    val height: Int = 0
)

@Serializable
internal data class AjaxPicInfoDto(
    val type: String? = null,
    val video: String? = null,
    val thumbnail: PicUrlDto? = null,
    val bmiddle: PicUrlDto? = null,
    val large: PicUrlDto? = null,
    val largest: PicUrlDto? = null,
    val mw2000: PicUrlDto? = null,
    val original: PicUrlDto? = null
)

@Serializable
internal data class PageInfoDto(
    val type: String? = null,
    @SerialName("object_type") val objectType: String? = null,
    @SerialName("object_id") val objectId: String? = null,
    @SerialName("page_title") val pageTitle: String? = null,
    @SerialName("page_pic") val pagePic: JsonElement? = null,
    @SerialName("media_info") val mediaInfo: MediaInfoDto? = null
)

@Serializable
internal data class MediaInfoDto(
    @SerialName("stream_url") val streamUrl: String? = null,
    @SerialName("stream_url_hd") val streamUrlHd: String? = null,
    val duration: JsonElement? = null
)
