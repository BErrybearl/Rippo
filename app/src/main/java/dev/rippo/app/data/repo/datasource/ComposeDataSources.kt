package dev.rippo.app.data.repo.datasource

import android.content.ContentResolver
import android.net.Uri
import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.data.local.SecureCookieStore
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.media.ImageUploadCompressor
import dev.rippo.app.data.repo.RoomDraftStore
import dev.rippo.app.ui.compose.ComposeDraft
import dev.rippo.app.ui.compose.ComposeMode
import dev.rippo.app.ui.compose.ComposeVisibility
import dev.rippo.app.ui.viewmodel.ComposeDraftStore
import dev.rippo.app.ui.viewmodel.ComposePublisher
import dev.rippo.app.ui.viewmodel.ComposeSubmission
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 发微博草稿与发布器（原 `PlaceholderScreens.kt` 拆出，行为不变）：
 * Room 草稿自动保存、发帖/转发/评论三模式发布与选图压缩上传。
 */
class RoomComposeDraftStore(
    private val draftStore: RoomDraftStore,
    private val cookieStore: SecureCookieStore,
    private val targetPostId: String? = null,
) : ComposeDraftStore {
    override suspend fun save(draft: ComposeDraft) {
        val uid = cookieStore.sessionSnapshotFlow.value.uid ?: "guest"
        val mode = when (draft.mode) {
            ComposeMode.NEW_POST -> DraftMode.POST
            ComposeMode.REPOST -> DraftMode.REPOST
            ComposeMode.COMMENT -> DraftMode.COMMENT
        }
        val visibility = when (draft.visibility) {
            ComposeVisibility.PUBLIC -> "public"
            ComposeVisibility.FRIENDS -> "friends"
            ComposeVisibility.SELF -> "self"
        }
        draftStore.autosave(
            accountUid = uid,
            mode = mode,
            text = draft.text,
            targetPostId = targetPostId,
            imageUris = draft.imageUris,
            visibility = visibility,
        )
    }
}

class WeiboComposePublisher(
    private val actionApi: WeiboActionApi,
    private val targetPostId: String? = null,
    private val contentResolver: ContentResolver? = null,
) : ComposePublisher {
    override suspend fun publish(submission: ComposeSubmission) {
        when (submission.mode) {
            ComposeMode.NEW_POST -> {
                val picIds = if (submission.media.isEmpty()) {
                    emptyList()
                } else {
                    uploadSelectedImages(submission)
                }
                actionApi.postStatus(text = submission.text, picIds = picIds)
            }
            ComposeMode.REPOST -> actionApi.repostStatus(
                postId = requireNotNull(targetPostId) { "Repost targetPostId missing" },
                text = submission.text,
                commentAlso = submission.alsoComment,
            )
            ComposeMode.COMMENT -> actionApi.postComment(
                postId = requireNotNull(targetPostId) { "Comment targetPostId missing" },
                text = submission.text,
                repostAlso = submission.alsoRepost,
            )
        }
    }

    private suspend fun uploadSelectedImages(submission: ComposeSubmission): List<String> {
        val resolver = contentResolver
            ?: throw IllegalStateException("图片上传失败：缺少系统文件读取服务，请重试")
        val picIds = mutableListOf<String>()
        var lastError: String? = null
        for ((index, mediaItem) in submission.media.withIndex()) {
            val rawRead = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse(mediaItem.id)
                    val mimeType = resolver.getType(uri) ?: "image/jpeg"
                    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IOException("无法打开已选图片")
                    if (bytes.isEmpty()) throw IOException("已选图片内容为空")
                    bytes to mimeType
                }
            }
            val (rawBytes, mimeType) = rawRead.getOrElse { error ->
                if (error is CancellationException) throw error
                lastError = error.message ?: "无法读取已选图片"
                continue
            }
            val ext = when {
                mimeType.contains("gif", ignoreCase = true) -> "gif"
                mimeType.contains("png", ignoreCase = true) -> "png"
                mimeType.contains("webp", ignoreCase = true) -> "webp"
                else -> "jpg"
            }
            val compressed = withContext(Dispatchers.IO) {
                ImageUploadCompressor.compress(
                    rawBytes = rawBytes,
                    quality = submission.uploadQuality,
                    fileName = "upload_${index + 1}.$ext",
                    mimeType = mimeType,
                )
            }
            val uploadResult = try {
                Result.success(
                    actionApi.uploadPic(
                        imageBytes = compressed.bytes,
                        fileName = compressed.fileName,
                        mimeType = compressed.mimeType,
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            uploadResult
                .onSuccess { picId ->
                    if (picId.isNotBlank()) {
                        picIds += picId
                    } else {
                        lastError = "图片上传未返回有效 ID"
                    }
                }
                .onFailure { error ->
                    lastError = error.message ?: "图片上传失败"
                }
        }
        if (picIds.isEmpty()) {
            throw IllegalStateException("图片上传失败：${lastError ?: "无法读取或上传所选图片"}")
        }
        return picIds
    }
}
