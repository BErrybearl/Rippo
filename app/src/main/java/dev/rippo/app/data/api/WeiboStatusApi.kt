package dev.rippo.app.data.api

import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

private val ALBUM_PID_REGEX = Regex("^[A-Za-z0-9_-]{8,}$")

/**
 * 微博正文与发布域（自 `WeiboActionApi` 按业务域拆出，行为不变）：发博/转发/图片上传/单条正文/长文/编辑历史/用户微博/赞过/相册。
 */
class WeiboStatusApi(
    private val http: WeiboHttpExecutor,
    private val parser: WeiboDtoParser = WeiboDtoParser(),
    private val mobileBaseUrl: String = WeiboApiClient.DEFAULT_MOBILE_BASE_URL,
    private val webBaseUrl: String = WeiboApiClient.DEFAULT_WEB_BASE_URL
) {

    /** New post via `POST m.weibo.cn/api/statuses/update`; returns the created id. */
    suspend fun postStatus(text: String, picIds: List<String> = emptyList()): String {
        require(text.isNotBlank() || picIds.isNotEmpty()) { "text or picIds is required" }
        val st = http.requireMobileXsrfToken()
        val form = FormBody.Builder()
            .add("content", text)
            .add("visible", "0")
            .apply {
                if (picIds.isNotEmpty()) add("picId", picIds.joinToString(","))
            }
            .add("st", st)
            .build()
        return http.parseCreatedId(http.executePost("$mobileBaseUrl/api/statuses/update", form))
    }

    /** Uploads one image through `POST m.weibo.cn/api/statuses/uploadPic`; returns the pic id. */
    suspend fun uploadPic(
        imageBytes: ByteArray,
        fileName: String = "upload.jpg",
        mimeType: String = "image/jpeg"
    ): String {
        require(imageBytes.isNotEmpty()) { "imageBytes must not be empty" }
        require(fileName.isNotBlank()) { "fileName must not be blank" }
        val st = http.requireMobileXsrfToken()
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("type", "json")
            .addFormDataPart("st", st)
            .addFormDataPart(
                "pic",
                fileName,
                imageBytes.toRequestBody(mimeType.toMediaTypeOrNull())
            )
            .build()
        return http.parseUploadedPicId(http.executePost("$mobileBaseUrl/api/statuses/uploadPic", body))
    }

    /** Repost via `POST m.weibo.cn/api/statuses/repost`. */
    suspend fun repostStatus(
        postId: String,
        text: String = "",
        commentAlso: Boolean = false
    ): String {
        require(postId.isNotBlank()) { "postId must not be blank" }
        val st = http.requireMobileXsrfToken()
        val form = FormBody.Builder()
            .add("id", postId)
            .add("mid", postId)
            .add("content", text)
            .add("dualPost", if (commentAlso) "1" else "0")
            .add("st", st)
            .build()
        return http.parseCreatedId(http.executePost("$mobileBaseUrl/api/statuses/repost", form))
    }

    /**
     * Fetches a single post by numeric `id`/`mid` or alphanumeric `mblogid`.
     * Tries mobile `GET m.weibo.cn/statuses/show?id=` then falls back to desktop
     * `GET weibo.com/ajax/statuses/show?id=`.
     */
    suspend fun fetchPostById(postId: String): RippoPost {
        val normalized = postId.trim()
        require(normalized.isNotBlank()) { "postId must not be blank" }
        val mobileUrl = "$mobileBaseUrl/statuses/show".toHttpUrl().newBuilder()
            .addQueryParameter("id", normalized)
            .build()
        val mobileError: Throwable? = try {
            val root = http.parseRoot(http.executeGet(mobileUrl.toString()))
            val statusObj = root.objValue("data") ?: root
            return parser.mapStatusObject(statusObj)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            error
        }

        val webUrl = "$webBaseUrl/ajax/statuses/show".toHttpUrl().newBuilder()
            .addQueryParameter("id", normalized)
            .build()
        return try {
            val root = http.parseRoot(
                http.executeFavoritesGet(
                    webUrl.toString(),
                    mapOf(
                        "Referer" to "${WeiboActionApi.WEB_ORIGIN}/",
                        "X-Requested-With" to "XMLHttpRequest"
                    )
                )
            )
            val statusObj = root.objValue("data") ?: root
            parser.mapStatusObject(statusObj)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (desktopError: Throwable) {
            throw mobileError ?: desktopError
        }
    }

    /** Long-text expansion via `GET m.weibo.cn/statuses/extend?id=`; returns plain text. */
    suspend fun fetchLongText(postId: String): String {
        require(postId.isNotBlank()) { "postId must not be blank" }
        val url = "$mobileBaseUrl/statuses/extend".toHttpUrl().newBuilder()
            .addQueryParameter("id", postId)
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        val data = root["data"]
        val raw = when (data) {
            is JsonPrimitive -> data.contentOrNull.orEmpty()
            is JsonObject -> data.stringValue("longTextContent", "longText", "content", "text")
            else -> ""
        }.ifBlank {
            root.stringValue("longTextContent", "longText", "content", "text")
        }
        return WeiboDtoParser.stripHtml(raw)
    }

    /**
     * Edit history revisions for [postId] (ordered newest-first).
     * Tries desktop `GET weibo.com/ajax/statuses/editHistory?mid=<postId>&id=<postId>&page=1`
     * with `Referer: https://weibo.com/`, `X-Requested-With: XMLHttpRequest`, and `Accept`,
     * then falls back to mobile `GET m.weibo.cn/statuses/editHistory?id=<postId>&page=1`.
     * When both fail with non-404 errors: resolves numeric `mid` via [fetchPostById] if
     * [postId] is an alphanumeric `mblogid` (retrying desktop + mobile with `mid`), then tries
     * `m.weibo.cn/api/statuses/editHistory` and the mobile container
     * `231095_-_edithistory_-_<id>`.
     * Returns an empty list safely when the endpoint returns empty or HTTP 404.
     */
    suspend fun fetchEditHistory(postId: String): List<PostEditVersion> {
        val normalized = postId.trim()
        require(normalized.isNotBlank()) { "postId must not be blank" }

        val desktopResult = tryFetchEditHistoryDesktop(normalized)
        desktopResult.getOrNull()?.let { versions ->
            if (versions.isNotEmpty()) return versions
        }

        val mobileResult = tryFetchEditHistoryMobile(
            path = "/statuses/editHistory",
            postId = normalized,
            refererId = normalized,
        )
        mobileResult.getOrNull()?.let { return it }

        val desktopError = desktopResult.exceptionOrNull()
        val mobileError = mobileResult.exceptionOrNull()
        if (desktopError == null) {
            // Desktop returned empty and mobile failed; treat safely as empty list.
            return emptyList()
        }
        if ((desktopError as? WeiboApiException)?.httpStatus == 404 ||
            (mobileError as? WeiboApiException)?.httpStatus == 404
        ) {
            return emptyList()
        }

        // Fallback ladder only runs after both primary endpoints returned non-404 errors.
        var effectiveId = normalized
        if (!isNumericPostId(normalized)) {
            val resolvedMid = try {
                fetchPostById(normalized).mid.trim()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                ""
            }
            if (resolvedMid.isNotBlank() && resolvedMid != normalized) {
                effectiveId = resolvedMid
                val retryDesktop = tryFetchEditHistoryDesktop(effectiveId)
                retryDesktop.getOrNull()?.let { versions ->
                    if (versions.isNotEmpty()) return versions
                }
                val retryMobile = tryFetchEditHistoryMobile(
                    path = "/statuses/editHistory",
                    postId = effectiveId,
                    refererId = effectiveId,
                )
                retryMobile.getOrNull()?.let { versions ->
                    if (versions.isNotEmpty()) return versions
                }
                if (retryDesktop.getOrNull() != null || retryMobile.getOrNull() != null) {
                    return emptyList()
                }
            }
        }

        val mobileApiAlias = tryFetchEditHistoryMobile(
            path = "/api/statuses/editHistory",
            postId = effectiveId,
            refererId = effectiveId,
        )
        mobileApiAlias.getOrNull()?.let { versions ->
            if (versions.isNotEmpty()) return versions
        }
        if ((mobileApiAlias.exceptionOrNull() as? WeiboApiException)?.httpStatus == 404) {
            return emptyList()
        }

        val containerResult = tryFetchEditHistoryContainer(effectiveId)
        containerResult.getOrNull()?.let { return it }
        if ((containerResult.exceptionOrNull() as? WeiboApiException)?.httpStatus == 404) {
            return emptyList()
        }

        throw desktopError
    }

    private suspend fun tryFetchEditHistoryDesktop(postId: String): Result<List<PostEditVersion>> {
        val webUrl = "$webBaseUrl/ajax/statuses/editHistory".toHttpUrl().newBuilder()
            .addQueryParameter("mid", postId)
            .addQueryParameter("id", postId)
            .addQueryParameter("page", "1")
            .build()
        val webHeaders = mapOf(
            "Referer" to "${WeiboActionApi.WEB_ORIGIN}/",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        return try {
            val root = http.parseRoot(http.executeFavoritesGet(webUrl.toString(), webHeaders))
            Result.success(parseEditHistoryVersions(root))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    private suspend fun tryFetchEditHistoryMobile(
        path: String,
        postId: String,
        refererId: String,
    ): Result<List<PostEditVersion>> {
        val mobileUrl = "$mobileBaseUrl$path".toHttpUrl().newBuilder()
            .addQueryParameter("id", postId)
            .addQueryParameter("page", "1")
            .build()
        val mobileHeaders = mapOf(
            "Referer" to "${WeiboActionApi.MOBILE_ORIGIN}/detail/$refererId",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        return try {
            val root = http.parseRoot(http.executeFavoritesGet(mobileUrl.toString(), mobileHeaders))
            Result.success(parseEditHistoryVersions(root))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    private suspend fun tryFetchEditHistoryContainer(postId: String): Result<List<PostEditVersion>> {
        val containerUrl = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("containerid", "231095_-_edithistory_-_$postId")
            .build()
        val mobileHeaders = mapOf(
            "Referer" to "${WeiboActionApi.MOBILE_ORIGIN}/detail/$postId",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        return try {
            val root = http.parseRoot(http.executeFavoritesGet(containerUrl.toString(), mobileHeaders))
            Result.success(parseEditHistoryVersions(root))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    private fun isNumericPostId(id: String): Boolean =
        id.isNotEmpty() && id.all { it in '0'..'9' }

    private fun parseEditHistoryVersions(root: JsonObject): List<PostEditVersion> {
        val data = root["data"]
        val directArray = root["statuses"] as? JsonArray
            ?: (data as? JsonArray)
            ?: (data as? JsonObject)?.let { obj ->
                obj["statuses"] as? JsonArray
                    ?: obj["list"] as? JsonArray
                    ?: obj["data"] as? JsonArray
                    ?: obj["items"] as? JsonArray
                    ?: obj["versions"] as? JsonArray
            }

        val objects: List<JsonObject> = if (directArray != null) {
            directArray.mapNotNull { entry ->
                val obj = entry as? JsonObject ?: return@mapNotNull null
                obj.objValue("mblog", "status") ?: obj
            }
        } else {
            val mblogs = mutableListOf<JsonObject>()
            val cardsSource = (data as? JsonObject)?.get("cards") ?: root["cards"]
            if (cardsSource != null) {
                collectMblogs(cardsSource, mblogs)
            }
            mblogs
        }
        if (objects.isEmpty()) return emptyList()
        val total = objects.size
        return objects.mapIndexed { index, item ->
            val explicitVersion = item.intValue("version", "version_index", "versionIndex")
            val versionIndex = if (explicitVersion > 0) explicitVersion else (total - index)
            val textRaw = item.stringValue("text_raw")
            val text = textRaw.ifBlank {
                WeiboDtoParser.stripHtml(
                    item.stringValue("text", "content", "longTextContent", "longText")
                )
            }
            val createdAt = item.stringValue("created_at", "createdAt", "edit_at", "editAt", "time")
            PostEditVersion(
                versionIndex = versionIndex,
                text = text,
                createdAt = createdAt,
                imageUrls = extractEditVersionImageUrls(item)
            )
        }
    }

    private fun extractEditVersionImageUrls(item: JsonObject): List<String> {
        val urls = ArrayList<String>()
        val picInfos = item["pic_infos"] as? JsonObject
        if (picInfos != null && picInfos.isNotEmpty()) {
            val orderedIds = (item["pic_ids"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { id -> id.isNotBlank() } }
                ?.takeIf { it.isNotEmpty() }
                ?: picInfos.keys.toList()
            for (picId in orderedIds) {
                val info = picInfos[picId] as? JsonObject ?: continue
                val url = bestImageUrlFromObject(info)
                if (url.isNotBlank()) urls.add(WeiboDtoParser.upgradeHttps(url))
            }
            if (urls.isNotEmpty()) return urls
        }

        val picsArray = item["pics"] as? JsonArray ?: item["pic_urls"] as? JsonArray
        if (picsArray != null && picsArray.isNotEmpty()) {
            for (entry in picsArray) {
                val url = when (entry) {
                    is JsonPrimitive -> entry.contentOrNull.orEmpty()
                    is JsonObject -> bestImageUrlFromObject(entry)
                    else -> ""
                }
                if (url.isNotBlank()) urls.add(WeiboDtoParser.upgradeHttps(url))
            }
            if (urls.isNotEmpty()) return urls
        }

        val single = item.stringValue("original_pic", "bmiddle_pic", "thumbnail_pic")
        if (single.isNotBlank()) urls.add(WeiboDtoParser.upgradeHttps(single))
        return urls
    }

    private fun bestImageUrlFromObject(obj: JsonObject): String = listOf(
        obj["largest"],
        obj["original"],
        obj["mw2000"],
        obj["large"],
        obj["mw690"],
        obj["bmiddle"],
        obj["thumbnail"],
        obj["url"]
    )
        .map(::nestedUrl)
        .firstOrNull { it.isNotBlank() }
        .orEmpty()
        .ifBlank { obj.stringValue("original_pic", "bmiddle_pic", "thumbnail_pic") }

    /**
     * Fetch a user's liked posts via desktop endpoint `GET weibo.com/ajax/statuses/likelist`,
     * falling back to mobile `GET m.weibo.cn/api/container/getIndex?containerid=231093_-_selflike_-_<uid>`
     * when the desktop endpoint fails or returns empty on page 1.
     */
    suspend fun fetchLikedPosts(uid: String, page: Int = 1): List<RippoPost> {
        val normalizedUid = uid.trim()
        require(normalizedUid.isNotBlank()) { "uid must not be blank" }
        require(page > 0) { "page must be positive" }
        val webUrl = "$webBaseUrl/ajax/statuses/likelist".toHttpUrl().newBuilder()
            .addQueryParameter("uid", normalizedUid)
            .addQueryParameter("page", page.toString())
            .build()
        val webHeaders = mapOf(
            "Referer" to "${WeiboActionApi.WEB_ORIGIN}/u/$normalizedUid",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        val desktopResult: Result<List<RippoPost>> = try {
            val root = http.parseRoot(http.executeFavoritesGet(webUrl.toString(), webHeaders))
            val mblogs = mutableListOf<JsonObject>()
            collectMblogs(root["data"] ?: root["list"] ?: root["statuses"], mblogs)
            Result.success(mblogs.mapNotNull { mapPostSafely(parser, it) })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }

        desktopResult.getOrNull()?.let { posts ->
            if (posts.isNotEmpty() || page > 1) return posts
        }

        val mobilePosts = try {
            val mobileUrl = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
                .addQueryParameter("containerid", "231093_-_selflike_-_$normalizedUid")
                .addQueryParameter("page", page.toString())
                .build()
            val mobileHeaders = mapOf(
                "Referer" to "${WeiboActionApi.MOBILE_ORIGIN}/u/$normalizedUid",
                "X-Requested-With" to "XMLHttpRequest",
                "Accept" to JSON_ACCEPT_HEADER,
            )
            val root = http.parseRoot(http.executeFavoritesGet(mobileUrl.toString(), mobileHeaders))
            val mblogs = mutableListOf<JsonObject>()
            collectMblogs(root["data"] ?: root["list"] ?: root["statuses"], mblogs)
            mblogs.mapNotNull { mapPostSafely(parser, it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
        if (mobilePosts != null && (mobilePosts.isNotEmpty() || desktopResult.isFailure)) {
            return mobilePosts
        }
        desktopResult.getOrNull()?.let { return it }
        throw desktopResult.exceptionOrNull()!!
    }

    /**
     * Fetches a user's album media wall via desktop
     * `GET weibo.com/ajax/profile/getImageWall?uid=<uid>&sinceid=0&has_album=true`.
     * Falls back to extracting deduplicated media from [fetchUserPosts] when the desktop
     * endpoint fails or returns empty on page 1.
     */
    suspend fun fetchUserAlbumMedia(uid: String, page: Int = 1): List<RippoMedia> {
        val normalizedUid = uid.trim()
        require(normalizedUid.isNotBlank()) { "uid must not be blank" }
        require(page > 0) { "page must be positive" }
        val webUrl = "$webBaseUrl/ajax/profile/getImageWall".toHttpUrl().newBuilder()
            .addQueryParameter("uid", normalizedUid)
            .addQueryParameter("sinceid", "0")
            .addQueryParameter("has_album", "true")
            .apply {
                if (page > 1) addQueryParameter("page", page.toString())
            }
            .build()
        val webHeaders = mapOf(
            "Referer" to "${WeiboActionApi.WEB_ORIGIN}/u/$normalizedUid",
            "X-Requested-With" to "XMLHttpRequest",
            "Accept" to JSON_ACCEPT_HEADER,
        )
        val desktopResult: Result<List<RippoMedia>> = try {
            val root = http.parseRoot(http.executeFavoritesGet(webUrl.toString(), webHeaders))
            Result.success(parseImageWallMedia(root))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Result.failure(error)
        }

        desktopResult.getOrNull()?.let { items ->
            if (items.isNotEmpty() || page > 1) return items
        }

        val fallbackMedia = try {
            extractAlbumMediaFromPosts(fetchUserPosts(normalizedUid))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
        if (fallbackMedia != null && (fallbackMedia.isNotEmpty() || desktopResult.isFailure)) {
            return fallbackMedia
        }
        desktopResult.getOrNull()?.let { return it }
        throw desktopResult.exceptionOrNull()!!
    }

    private fun parseImageWallMedia(root: JsonObject): List<RippoMedia> {
        val dataObj = root.objValue("data")
        val rawList = dataObj?.get("list") as? JsonArray
            ?: dataObj?.get("pic_list") as? JsonArray
            ?: dataObj?.get("items") as? JsonArray
            ?: root["list"] as? JsonArray
            ?: return emptyList()
        val seen = LinkedHashSet<String>()
        val result = ArrayList<RippoMedia>(rawList.size)
        for (entry in rawList) {
            val obj = entry as? JsonObject ?: continue
            val media = parseImageWallItem(obj) ?: continue
            val dedupKey = media.id.ifBlank { media.originalUrl.ifBlank { media.thumbnailUrl } }
            if (dedupKey.isNotBlank() && seen.add(dedupKey)) {
                result.add(media)
            }
        }
        return result
    }

    private fun parseImageWallItem(item: JsonObject): RippoMedia? {
        val pid = item.stringValue("pid", "pic_id", "picId", "idstr", "id").trim()
        val typeRaw = item.stringValue("type").lowercase()
        val liveVideo = item.stringValue("video", "live_video_url", "liveVideoUrl", "videoSrc")
            .takeIf { it.isNotBlank() }
            ?.let(WeiboDtoParser::upgradeHttps)
        val explicitOrig = bestImageUrlFromObject(item)
            .takeIf { it.isNotBlank() }
            ?.let { WeiboDtoParser.resolveUnwatermarkedImageUrl(WeiboDtoParser.upgradeHttps(it)) }
        val explicitThumb = listOf(
            item["mw690"],
            item["bmiddle"],
            item["large"],
            item["thumbnail"],
            item["url"],
        )
            .map(::nestedUrl)
            .firstOrNull { it.isNotBlank() }
            ?.let(WeiboDtoParser::upgradeHttps)
        val isGif = typeRaw == "gif" || explicitOrig?.contains(".gif", ignoreCase = true) == true
        val isVideo = typeRaw == "video"
        val isLive = !liveVideo.isNullOrBlank() || typeRaw == "livephoto"

        val ext = if (isGif) "gif" else "jpg"
        val originalUrl = explicitOrig?.takeIf { it.isNotBlank() }
            ?: pid.takeIf { ALBUM_PID_REGEX.matches(it) }?.let { "https://wx1.sinaimg.cn/large/$it.$ext" }
            ?: return null
        val thumbnailUrl = explicitThumb?.takeIf { it.isNotBlank() }
            ?: pid.takeIf { ALBUM_PID_REGEX.matches(it) }?.let { "https://wx1.sinaimg.cn/mw690/$it.$ext" }
            ?: originalUrl
        return RippoMedia(
            id = pid.ifBlank { originalUrl },
            type = when {
                isVideo -> MediaType.VIDEO
                isLive -> MediaType.LIVE_PHOTO
                isGif -> MediaType.GIF
                else -> MediaType.IMAGE
            },
            thumbnailUrl = thumbnailUrl,
            originalUrl = originalUrl,
            liveVideoUrl = liveVideo,
            width = item.intValue("width"),
            height = item.intValue("height"),
        )
    }

    private fun extractAlbumMediaFromPosts(posts: List<RippoPost>): List<RippoMedia> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<RippoMedia>()
        for (post in posts) {
            for (media in post.media) {
                val key = media.id.ifBlank { media.originalUrl.ifBlank { media.thumbnailUrl } }
                if (key.isNotBlank() && seen.add(key)) {
                    result.add(media)
                }
            }
        }
        return result
    }

    /**
     * One user's post feed via `GET m.weibo.cn/api/container/getIndex`
     * with `type=uid&value=<uid>&containerid=107603<uid>`; [sinceId] adds `since_id`.
     */
    suspend fun fetchUserPosts(uid: String, sinceId: String? = null): List<RippoPost> {
        require(uid.isNotBlank()) { "uid must not be blank" }
        val url = "$mobileBaseUrl/api/container/getIndex".toHttpUrl().newBuilder()
            .addQueryParameter("type", "uid")
            .addQueryParameter("value", uid)
            .addQueryParameter("containerid", "107603$uid")
            .apply {
                if (!sinceId.isNullOrBlank()) addQueryParameter("since_id", sinceId)
            }
            .build()
        val root = http.parseRoot(http.executeGet(url.toString()))
        val mblogs = mutableListOf<JsonObject>()
        collectMblogs(root["data"], mblogs)
        return mblogs.mapNotNull { mapPostSafely(parser, it) }
    }
}
