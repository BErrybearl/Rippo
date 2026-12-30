package dev.rippo.app.media

import android.content.ContentValues
import android.content.Context
import android.content.ContentUris
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import dev.rippo.app.data.media.SavePathOptions
import dev.rippo.app.domain.model.RippoMedia
import dev.rippo.app.domain.model.MediaType
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 媒体字节抓取接口，便于在单测中注入离线数据源。
 */
fun interface MediaByteFetcher {
    suspend fun fetchBytes(url: String): ByteArray
}

/**
 * 基于 OkHttp 的默认媒体字节抓取实现，支持协程取消时中止底层请求与流式读取。
 *
 * 默认客户端是独立的媒体客户端（[createWeiboMediaOkHttpClient]，不带会话 Cookie）；
 * 无论注入哪个客户端，请求构建时都会剥掉 Cookie / XSRF 头、给微博 CDN 链补
 * `Referer: https://weibo.com/` + UA，并把 CDN 的 `http://` 链接升级为 `https://`。
 */
class OkHttpMediaByteFetcher(
    private val client: Call.Factory = createWeiboMediaOkHttpClient(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : MediaByteFetcher {
    override suspend fun fetchBytes(url: String): ByteArray = withContext(ioDispatcher) {
        coroutineContext.ensureActive()
        val upgradedUrl = WeiboMediaHeaders.upgradeToHttps(url)
        val request = WeiboMediaHeaders.applyTo(
            Request.Builder().url(upgradedUrl).get(),
            upgradedUrl,
        ).build()
        val call = client.newCall(request)
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation {
                call.cancel()
            }
            if (!continuation.isActive) {
                call.cancel()
                return@suspendCancellableCoroutine
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { resp ->
                            if (!resp.isSuccessful) {
                                throw IOException("Download failed with HTTP ${resp.code} for $url")
                            }
                            val body = resp.body ?: throw IOException("Empty response body for $url")
                            val bytes = readBodyWithCancellation(body, continuation, call)
                            if (continuation.isActive) {
                                continuation.resume(bytes)
                            }
                        }
                    } catch (t: Throwable) {
                        if (t is CancellationException) {
                            call.cancel()
                            if (continuation.isActive) {
                                continuation.cancel(t)
                            }
                        } else if (continuation.isActive) {
                            continuation.resumeWithException(t)
                        }
                    }
                }
            })
        }
    }

    private fun readBodyWithCancellation(
        body: ResponseBody,
        continuation: CancellableContinuation<ByteArray>,
        call: Call,
    ): ByteArray {
        val contentLength = body.contentLength()
        val initialCapacity = if (contentLength in 1L..MAX_INITIAL_BUFFER_BYTES) {
            contentLength.toInt()
        } else {
            DEFAULT_STREAM_CHUNK_SIZE
        }
        val output = ByteArrayOutputStream(initialCapacity)
        val buffer = ByteArray(DEFAULT_STREAM_CHUNK_SIZE)
        body.byteStream().use { input ->
            while (true) {
                if (!continuation.isActive || call.isCanceled()) {
                    throw CancellationException("Download cancelled")
                }
                val read = input.read(buffer)
                if (read == -1) break
                if (!continuation.isActive || call.isCanceled()) {
                    throw CancellationException("Download cancelled")
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray()
    }

    private companion object {
        const val DEFAULT_STREAM_CHUNK_SIZE = 8 * 1024
        const val MAX_INITIAL_BUFFER_BYTES = 16 * 1024 * 1024
    }
}

/**
 * 待落盘的媒体写入请求（纯 Kotlin 模型，便于无头单测校验内容与元数据）。
 */
data class MediaSaveRequest(
    val mediaId: String,
    val fileName: String,
    val mimeType: String,
    val mediaType: MediaType,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MediaSaveRequest) return false
        return mediaId == other.mediaId &&
            fileName == other.fileName &&
            mimeType == other.mimeType &&
            mediaType == other.mediaType &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = mediaId.hashCode()
        result = 31 * result + fileName.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + mediaType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

/**
 * 单条媒体保存结果。
 */
data class SavedMediaResult(
    val mediaId: String,
    val locationUri: String,
    val fileName: String,
    val mimeType: String,
    val byteCount: Long,
)

/**
 * 纯 Kotlin 媒体保存接收器抽象；生产环境由 [MediaStoreDownloadSink] 实现。
 */
fun interface MediaSaveSink {
    suspend fun save(request: MediaSaveRequest): SavedMediaResult
}

/**
 * 「图片保存路径 / 视频保存路径」可配置能力（§W5E-3）。
 * [MediaStoreDownloadSink] 实现；其它自定义 [MediaSaveSink] 可选实现（不实现则路径设置不生效）。
 */
interface MediaSavePathConfigurable {
    var imageRelativePath: String?
    var videoRelativePath: String?
}

/**
 * 「防止重复保存图片」的已存在文件查询。
 *
 * 传入按稳定文件名构造的名字（[MediaDownloadManager.stableImageFileName]），
 * 命中返回已存在文件的 [SavedMediaResult]（mediaId 会被管理器改写为当前 media.id），
 * 未命中返回 null。生产实现可由 [MediaStoreDownloadSink.findExisting] 提供。
 */
fun interface MediaDuplicateLookup {
    suspend fun findExisting(fileName: String): SavedMediaResult?
}

enum class DownloadStatus {
    IDLE,
    RUNNING,
    COMPLETED,
    PARTIAL_FAILURE,
    FAILED,
}

data class DownloadItemResult(
    val mediaId: String,
    val success: Boolean,
    val saved: SavedMediaResult? = null,
    val errorMessage: String? = null,
    /** 命中「防止重复保存图片」查重、复用了已存在文件时为 true。 */
    val deduplicated: Boolean = false,
)

/**
 * 单张与批量九宫格保存进度快照。
 */
data class DownloadProgress(
    val totalCount: Int = 0,
    val completedCount: Int = 0,
    val failedCount: Int = 0,
    val currentMediaId: String? = null,
    val status: DownloadStatus = DownloadStatus.IDLE,
    val results: List<DownloadItemResult> = emptyList(),
) {
    val processedCount: Int
        get() = completedCount + failedCount

    val fraction: Float
        get() = if (totalCount <= 0) 0f else (processedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)
}

/**
 * 基于系统 MediaStore 的媒体保存器：支持图片、GIF、实况图（Motion Photo）及视频。
 */
class MediaStoreDownloadSink(
    context: Context,
    private val relativeSubDir: String = DEFAULT_SUBDIR,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** 「图片保存路径」完整 MediaStore RELATIVE_PATH（如 `Pictures/Rippo`）；null = 沿用 relativeSubDir 旧行为。 */
    imageRelativePath: String? = null,
    /** 「视频保存路径」完整 MediaStore RELATIVE_PATH（如 `Movies/Rippo`）；null = 沿用 relativeSubDir 旧行为。 */
    videoRelativePath: String? = null,
) : MediaSaveSink, MediaSavePathConfigurable {
    private val appContext = context.applicationContext

    /** 可在偏好变化时更新：null 表示沿用 [relativeSubDir] 旧行为。 */
    override var imageRelativePath: String? = imageRelativePath

    /** 可在偏好变化时更新：null 表示沿用 [relativeSubDir] 旧行为。 */
    override var videoRelativePath: String? = videoRelativePath

    /** 当前生效的 MediaStore RELATIVE_PATH（含 `Pictures/` 或 `Movies/` 根）。 */
    fun relativePathFor(isVideo: Boolean): String {
        val configured = if (isVideo) videoRelativePath else imageRelativePath
        if (!configured.isNullOrBlank()) {
            return if (isVideo) SavePathOptions.resolveVideoPath(configured)
            else SavePathOptions.resolveImagePath(configured)
        }
        val baseDir = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        return "$baseDir/$relativeSubDir"
    }

    override suspend fun save(request: MediaSaveRequest): SavedMediaResult = withContext(ioDispatcher) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveWithMediaStoreQ(request)
        } else {
            saveLegacyExternal(request)
        }
    }

    private fun saveWithMediaStoreQ(request: MediaSaveRequest): SavedMediaResult {
        val resolver = appContext.contentResolver
        val isVideo = request.mediaType == MediaType.VIDEO
        val collectionUri = if (isVideo) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relativePath = relativePathFor(isVideo)

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, request.fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, request.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri: Uri = resolver.insert(collectionUri, values)
            ?: throw IOException("MediaStore insert returned null for ${request.fileName}")

        try {
            resolver.openOutputStream(itemUri)?.use { output ->
                output.write(request.bytes)
                output.flush()
            } ?: throw IOException("Unable to open MediaStore output stream for $itemUri")

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, publishValues, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }.let { }
            throw t
        }

        return SavedMediaResult(
            mediaId = request.mediaId,
            locationUri = itemUri.toString(),
            fileName = request.fileName,
            mimeType = request.mimeType,
            byteCount = request.bytes.size.toLong(),
        )
    }

    @Suppress("DEPRECATION")
    private fun saveLegacyExternal(request: MediaSaveRequest): SavedMediaResult {
        val baseType = if (request.mediaType == MediaType.VIDEO) {
            Environment.DIRECTORY_MOVIES
        } else {
            Environment.DIRECTORY_PICTURES
        }
        val subDir = SavePathOptions.subDirectory(relativePathFor(request.mediaType == MediaType.VIDEO))
        val parentDir = File(Environment.getExternalStoragePublicDirectory(baseType), subDir)
        if (!parentDir.exists() && !parentDir.mkdirs()) {
            throw IOException("Failed to create target directory: ${parentDir.absolutePath}")
        }
        val targetFile = File(parentDir, request.fileName)
        targetFile.writeBytes(request.bytes)

        MediaScannerConnection.scanFile(
            appContext,
            arrayOf(targetFile.absolutePath),
            arrayOf(request.mimeType),
            null,
        )

        return SavedMediaResult(
            mediaId = request.mediaId,
            locationUri = Uri.fromFile(targetFile).toString(),
            fileName = request.fileName,
            mimeType = request.mimeType,
            byteCount = request.bytes.size.toLong(),
        )
    }

    /**
     * 「防止重复保存图片」查重：按展示名在图片集合中查找已存在的条目。
     * 只读查询，不修改 MediaStore；命中返回对应的 [SavedMediaResult]，否则 null。
     */
    suspend fun findExisting(fileName: String): SavedMediaResult? = withContext(ioDispatcher) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            findExistingMediaStoreQ(fileName)
        } else {
            findExistingLegacy(fileName)
        }
    }

    private fun findExistingMediaStoreQ(fileName: String): SavedMediaResult? {
        val resolver = appContext.contentResolver
        val collectionUri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE)
        resolver.query(
            collectionUri,
            projection,
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
            arrayOf(fileName),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val rowId = cursor.getLong(0)
                val mimeType = cursor.getString(1) ?: "image/jpeg"
                val itemUri = ContentUris.withAppendedId(collectionUri, rowId)
                return SavedMediaResult(
                    mediaId = "",
                    locationUri = itemUri.toString(),
                    fileName = fileName,
                    mimeType = mimeType,
                    byteCount = 0L,
                )
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun findExistingLegacy(fileName: String): SavedMediaResult? {
        val subDir = SavePathOptions.subDirectory(relativePathFor(isVideo = false))
        val parentDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), subDir)
        val targetFile = File(parentDir, fileName)
        if (!targetFile.isFile) return null
        return SavedMediaResult(
            mediaId = "",
            locationUri = Uri.fromFile(targetFile).toString(),
            fileName = fileName,
            mimeType = "image/jpeg",
            byteCount = targetFile.length(),
        )
    }

    companion object {
        const val DEFAULT_SUBDIR = "Rippo"
    }
}

/**
 * Rippo媒体下载与批量保存管理器。
 *
 * 通过注入 [MediaByteFetcher]、[MediaSaveSink] 与可选的实况图封装函数，
 * 保证在无头 JVM / Robolectric 环境下也能完整测试进度流与错误隔离逻辑。
 */
class MediaDownloadManager(
    private val fetcher: MediaByteFetcher,
    private val sink: MediaSaveSink,
    private val urlResolver: (media: RippoMedia, preferUnwatermarked: Boolean) -> String = ::defaultDownloadUrl,
    private val motionPhotoMuxer: (stillBytes: ByteArray, liveVideoBytes: ByteArray) -> ByteArray = { imageBytes, videoBytes ->
        MotionPhotoMuxer.muxJpeg(imageBytes, videoBytes)
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** 「防止重复保存图片」开关：开启后先按稳定文件名查重，命中则复用已存在文件不再落盘。可在偏好变化时更新。 */
    var preventDuplicateSave: Boolean = false,
    /** 已存在文件查询；null 时即使 [preventDuplicateSave] 开启也无法查重（等同关闭）。 */
    private val duplicateLookup: MediaDuplicateLookup? = null,
) {
    private val _progress = MutableStateFlow(DownloadProgress())
    val progress: StateFlow<DownloadProgress> = _progress.asStateFlow()
    /** 「防止重复保存图片」的内存索引：本次进程内成功保存过的稳定文件名 → 结果。 */
    private val savedFileIndex = java.util.concurrent.ConcurrentHashMap<String, SavedMediaResult>()

    /** W5E-3：把「图片/视频保存路径」偏好同步给可配置的 sink（非 MediaStore sink 自动忽略）。 */
    fun updateSavePaths(imageRelativePath: String?, videoRelativePath: String?) {
        val configurable = sink as? MediaSavePathConfigurable ?: return
        configurable.imageRelativePath = imageRelativePath
        configurable.videoRelativePath = videoRelativePath
    }

    /**
     * 下载并保存单条媒体（原图 / GIF / 实况图 / 视频）。
     */
    fun downloadSingle(
        media: RippoMedia,
        preferUnwatermarked: Boolean = true,
        saveMotionPhoto: Boolean = true,
    ): Flow<DownloadProgress> = downloadBatch(
        mediaList = listOf(media),
        preferUnwatermarked = preferUnwatermarked,
        saveMotionPhoto = saveMotionPhoto,
    )

    /**
     * 批量下载并保存多条媒体（如九宫格全部原图），逐条发射实时进度。
     */
    fun downloadBatch(
        mediaList: List<RippoMedia>,
        preferUnwatermarked: Boolean = true,
        saveMotionPhoto: Boolean = true,
    ): Flow<DownloadProgress> = flow {
        if (mediaList.isEmpty()) {
            val done = DownloadProgress(
                totalCount = 0,
                completedCount = 0,
                failedCount = 0,
                status = DownloadStatus.COMPLETED,
                results = emptyList(),
            )
            _progress.value = done
            emit(done)
            return@flow
        }

        val total = mediaList.size
        val results = mutableListOf<DownloadItemResult>()
        var completed = 0
        var failed = 0

        val initial = DownloadProgress(
            totalCount = total,
            completedCount = 0,
            failedCount = 0,
            currentMediaId = mediaList.first().id,
            status = DownloadStatus.RUNNING,
            results = emptyList(),
        )
        _progress.value = initial
        emit(initial)

        for ((index, media) in mediaList.withIndex()) {
            currentCoroutineContext().ensureActive()
            val itemResult = runCatching {
                saveOne(
                    media = media,
                    index = index,
                    preferUnwatermarked = preferUnwatermarked,
                    saveMotionPhoto = saveMotionPhoto,
                )
            }.getOrElse { error ->
                if (error is CancellationException) throw error
                DownloadItemResult(
                    mediaId = media.id,
                    success = false,
                    errorMessage = error.message ?: error::class.java.simpleName,
                )
            }

            results += itemResult
            if (itemResult.success) {
                completed++
            } else {
                failed++
            }

            val isLast = index == mediaList.lastIndex
            val nextMediaId = mediaList.getOrNull(index + 1)?.id
            val nextStatus = when {
                !isLast -> DownloadStatus.RUNNING
                failed == 0 -> DownloadStatus.COMPLETED
                completed == 0 -> DownloadStatus.FAILED
                else -> DownloadStatus.PARTIAL_FAILURE
            }
            val snapshot = DownloadProgress(
                totalCount = total,
                completedCount = completed,
                failedCount = failed,
                currentMediaId = if (isLast) null else nextMediaId,
                status = nextStatus,
                results = results.toList(),
            )
            _progress.value = snapshot
            emit(snapshot)
        }
    }.flowOn(ioDispatcher)

    /**
     * 保存单条媒体：开启「防止重复保存图片」时先按稳定文件名查重，
     * 命中则直接复用已存在文件（[DownloadItemResult.deduplicated] = true），不再调用 [sink]。
     */
    private suspend fun saveOne(
        media: RippoMedia,
        index: Int,
        preferUnwatermarked: Boolean,
        saveMotionPhoto: Boolean,
    ): DownloadItemResult {
        var stableName: String? = null
        if (preventDuplicateSave) {
            val targetUrl = urlResolver(media, preferUnwatermarked)
            require(targetUrl.isNotBlank()) { "Media ${media.id} has blank download url" }
            val extension = inferExtensionAndMime(media.type, targetUrl).first
            val prefix = if (media.type == MediaType.LIVE_PHOTO && saveMotionPhoto) "MVIMG" else "rippo"
            val candidateName = stableImageFileName(media.id, targetUrl, extension, prefix)
            stableName = candidateName
            val existing = if (duplicateLookup != null) {
                duplicateLookup.findExisting(candidateName)
            } else {
                savedFileIndex[candidateName]
            }
            if (existing != null) {
                return DownloadItemResult(
                    mediaId = media.id,
                    success = true,
                    saved = existing.copy(mediaId = media.id),
                    deduplicated = true,
                )
            }
        }
        val request = prepareSaveRequest(
            media = media,
            index = index,
            preferUnwatermarked = preferUnwatermarked,
            saveMotionPhoto = saveMotionPhoto,
        )
        val saved = sink.save(request)
        if (stableName != null) {
            savedFileIndex[stableName] = saved
        }
        return DownloadItemResult(
            mediaId = media.id,
            success = true,
            saved = saved,
        )
    }

    private suspend fun prepareSaveRequest(
        media: RippoMedia,
        index: Int,
        preferUnwatermarked: Boolean,
        saveMotionPhoto: Boolean,
    ): MediaSaveRequest {
        val targetUrl = urlResolver(media, preferUnwatermarked)
        require(targetUrl.isNotBlank()) { "Media ${media.id} has blank download url" }

        val rawBytes = fetcher.fetchBytes(targetUrl)
        val finalBytes = if (
            media.type == MediaType.LIVE_PHOTO &&
            saveMotionPhoto &&
            !media.liveVideoUrl.isNullOrBlank()
        ) {
            val videoBytes = fetcher.fetchBytes(
                WeiboMediaHeaders.upgradeToHttps(media.liveVideoUrl.orEmpty()),
            )
            motionPhotoMuxer(rawBytes, videoBytes)
        } else {
            rawBytes
        }

        val (extension, mimeType) = inferExtensionAndMime(media.type, targetUrl)
        val prefix = if (media.type == MediaType.LIVE_PHOTO && saveMotionPhoto) "MVIMG" else "rippo"
        val fileName = if (preventDuplicateSave) {
            stableImageFileName(media.id, targetUrl, extension, prefix)
        } else {
            val safeId = sanitizeFileSegment(media.id.ifBlank { "media_${index + 1}" })
            "${prefix}_${safeId}.$extension"
        }

        return MediaSaveRequest(
            mediaId = media.id,
            fileName = fileName,
            mimeType = mimeType,
            mediaType = media.type,
            bytes = finalBytes,
        )
    }

    companion object {
        /**
         * 「防止重复保存图片」去重键：优先图片 ID（`id:<mediaId>`），
         * ID 缺失时退化为 URL 的 SHA-256 前 16 位（`url:<hash>`）。
         * 同一张图多次保存必须得到同一个键。
         */
        fun imageDedupeKey(mediaId: String, url: String): String {
            val id = mediaId.trim()
            if (id.isNotEmpty()) return "id:$id"
            val canonical = url.trim().substringBefore('#')
            return "url:" + sha256Hex(canonical).take(16)
        }

        /** [imageDedupeKey] 的短别名（测试友好）。 */
        fun dedupeKey(mediaId: String, url: String): String = imageDedupeKey(mediaId, url)

        /**
         * 「防止重复保存图片」稳定文件名（不含时间戳）：`<prefix>_<id 或 URL 哈希>.<ext>`。
         * 同一张图每次保存得到同一名字（[imageDedupeKey] 决定主体）。
         */
        fun stableImageFileName(
            mediaId: String,
            url: String,
            extension: String,
            prefix: String = "rippo",
        ): String {
            val ext = extension.trim().trim('.').lowercase().ifBlank { "jpg" }
            val id = mediaId.trim()
            val stem = if (id.isNotEmpty()) {
                sanitizeFileSegment(id)
            } else {
                sha256Hex(url.trim().substringBefore('#')).take(16)
            }
            return "${prefix}_${stem}.${ext}"
        }

        /** 便捷重载：按媒体类型与 URL 推断扩展名后生成稳定文件名。 */
        fun stableImageFileName(media: RippoMedia, url: String): String {
            val (extension, _) = inferExtensionAndMime(media.type, url)
            return stableImageFileName(media.id, url, extension)
        }

        private fun sha256Hex(input: String): String =
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }

        fun defaultDownloadUrl(media: RippoMedia, preferUnwatermarked: Boolean): String {
            val raw = if (preferUnwatermarked) {
                media.originalUrl.ifBlank { media.thumbnailUrl }
            } else {
                media.thumbnailUrl.ifBlank { media.originalUrl }
            }
            return WeiboMediaHeaders.upgradeToHttps(raw)
        }

        internal fun inferExtensionAndMime(mediaType: MediaType, url: String): Pair<String, String> {
            return when (mediaType) {
                MediaType.GIF -> "gif" to "image/gif"
                MediaType.VIDEO -> "mp4" to "video/mp4"
                MediaType.LIVE_PHOTO -> "jpg" to "image/jpeg"
                MediaType.IMAGE -> {
                    val pathLower = url.substringBefore('?').substringBefore('#').lowercase()
                    when {
                        pathLower.endsWith(".png") -> "png" to "image/png"
                        pathLower.endsWith(".webp") -> "webp" to "image/webp"
                        pathLower.endsWith(".heic") -> "heic" to "image/heic"
                        else -> "jpg" to "image/jpeg"
                    }
                }
            }
        }

        internal fun sanitizeFileSegment(raw: String): String {
            val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_')
            return cleaned.ifBlank { "rippo_media" }
        }
    }
}
