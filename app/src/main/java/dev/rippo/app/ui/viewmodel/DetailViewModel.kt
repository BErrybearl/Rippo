package dev.rippo.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.rippo.app.domain.filter.ContentFilterEngine
import dev.rippo.app.domain.model.CommentSort
import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoPost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 详情页远端互动入口，测试时可替换为离线假实现。 */
interface PostInteractionGateway {
    suspend fun submitComment(postId: String, text: String, alsoRepost: Boolean)
    suspend fun setLiked(postId: String, liked: Boolean)
    suspend fun setFavorited(postId: String, favorited: Boolean)
    suspend fun setCommentLiked(commentId: String, liked: Boolean): Boolean = true
    suspend fun fetchPost(postId: String): RippoPost? = null
}

/** 微博详情页界面状态。 */
data class DetailUiState(
    val post: RippoPost,
    val comments: List<RippoComment> = emptyList(),
    val commentSort: CommentSort = CommentSort.HOT,
    val draftComment: String = "",
    val alsoRepost: Boolean = false,
    val isSubmittingComment: Boolean = false,
    val isSubmittingRepost: Boolean = false,
    val isUpdatingLike: Boolean = false,
    val isUpdatingFavorite: Boolean = false,
    val lastSubmittedComment: String? = null,
    val errorMessage: String? = null,
    val commentLikeInFlightIds: Set<String> = emptySet()
)

/**
 * 微博详情页 ViewModel。
 *
 * 评论会按当前规则递归过滤楼中楼，并在热度与时间排序之间切换；点赞、收藏先改界面状态，失败再回滚。
 */
class DetailViewModel(
    initialPost: RippoPost,
    initialComments: List<RippoComment> = emptyList(),
    initialFilterConfig: FilterConfig = FilterConfig(),
    initialSort: CommentSort = CommentSort.HOT,
    private val interactionGateway: PostInteractionGateway? = null
) : ViewModel() {

    private var sourceComments: List<RippoComment> = initialComments
    private var filterConfig: FilterConfig = initialFilterConfig
    private var commentRequestId: Long = 0L
    private var likeRequestId: Long = 0L
    private var favoriteRequestId: Long = 0L
    private val commentLikeRequestIds = mutableMapOf<String, Long>()

    private val mutableState = MutableStateFlow(
        DetailUiState(
            post = initialPost,
            comments = buildComments(
                comments = initialComments,
                sort = initialSort,
                filterConfig = initialFilterConfig
            ),
            commentSort = initialSort
        )
    )
    val state: StateFlow<DetailUiState> = mutableState.asStateFlow()

    /** 切换评论排序，同时重排每一层楼中楼。 */
    fun setCommentSort(sort: CommentSort) {
        if (mutableState.value.commentSort == sort) return
        mutableState.update {
            it.copy(
                commentSort = sort,
                comments = buildComments(sourceComments, sort, filterConfig)
            )
        }
    }

    /** 更新远端返回的评论，并沿用当前过滤规则与排序方式。 */
    fun updateComments(comments: List<RippoComment>) {
        sourceComments = comments
        val current = mutableState.value
        mutableState.update {
            it.copy(comments = buildComments(comments, current.commentSort, filterConfig))
        }
    }

    /** 更新过滤规则，立即递归移除命中的评论与楼中楼。 */
    fun updateFilterConfig(config: FilterConfig) {
        filterConfig = config
        val current = mutableState.value
        mutableState.update {
            it.copy(comments = buildComments(sourceComments, current.commentSort, config))
        }
    }

    /** 用最新微博数据替换正文，保留当前评论状态。 */
    fun updatePost(post: RippoPost) {
        mutableState.update { it.copy(post = post) }
    }

    fun updateDraftComment(text: String) {
        mutableState.update { it.copy(draftComment = text) }
    }

    fun setAlsoRepost(enabled: Boolean) {
        mutableState.update { it.copy(alsoRepost = enabled) }
    }

    fun toggleAlsoRepost() {
        mutableState.update { it.copy(alsoRepost = !it.alsoRepost) }
    }

    /** 快捷提交评论；`alsoRepost` 为 true 时同时标记转发提交状态。 */
    fun submitComment(
        text: String,
        alsoRepost: Boolean = mutableState.value.alsoRepost
    ) {
        val normalized = text.trim()
        val current = mutableState.value
        if (normalized.isEmpty() || current.isSubmittingComment) return

        val requestId = ++commentRequestId
        mutableState.update {
            it.copy(
                draftComment = normalized,
                alsoRepost = alsoRepost,
                isSubmittingComment = true,
                isSubmittingRepost = alsoRepost,
                errorMessage = null
            )
        }

        viewModelScope.launch {
            try {
                interactionGateway?.submitComment(
                    postId = current.post.id,
                    text = normalized,
                    alsoRepost = alsoRepost
                )
                if (requestId == commentRequestId) {
                    mutableState.update {
                        it.copy(
                            draftComment = "",
                            isSubmittingComment = false,
                            isSubmittingRepost = false,
                            lastSubmittedComment = normalized,
                            errorMessage = null
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestId == commentRequestId) {
                    mutableState.update {
                        it.copy(
                            isSubmittingComment = false,
                            isSubmittingRepost = false,
                            errorMessage = error.readableMessage("评论发送失败，草稿已保留")
                        )
                    }
                }
            }
        }
    }

    /** 点赞乐观切换：先更新状态和计数，远端失败后恢复原值。 */
    fun toggleLike() {
        val current = mutableState.value
        if (current.isUpdatingLike) return

        val previous = current.post
        val targetLiked = !previous.isLiked
        val countDelta = if (targetLiked) 1 else -1
        val requestId = ++likeRequestId
        mutableState.update {
            it.copy(
                post = previous.copy(
                    isLiked = targetLiked,
                    likesCount = (previous.likesCount + countDelta).coerceAtLeast(0)
                ),
                isUpdatingLike = true,
                errorMessage = null
            )
        }

        viewModelScope.launch {
            try {
                interactionGateway?.setLiked(postId = previous.id, liked = targetLiked)
                if (requestId == likeRequestId) {
                    mutableState.update { it.copy(isUpdatingLike = false, errorMessage = null) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestId == likeRequestId) {
                    mutableState.update { latest ->
                        latest.copy(
                            post = latest.post.copy(
                                isLiked = previous.isLiked,
                                likesCount = previous.likesCount
                            ),
                            isUpdatingLike = false,
                            errorMessage = error.readableMessage("点赞失败，已恢复原状态")
                        )
                    }
                }
            }
        }
    }

    /** 若当前正文是通知跳转生成的占位对象，则按 postId 远端拉取真实原微博。 */
    fun loadPostIfPlaceholder(postId: String = mutableState.value.post.id) {
        val normalizedId = postId.trim()
        val current = mutableState.value.post
        val isPlaceholder = current.author.id.isBlank() || current.text.startsWith("微博正文 #")
        if (normalizedId.isEmpty() || !isPlaceholder) return
        val gateway = interactionGateway ?: return
        viewModelScope.launch {
            try {
                val loaded = gateway.fetchPost(normalizedId) ?: return@launch
                mutableState.update { it.copy(post = loaded) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(errorMessage = error.readableMessage("原微博加载失败，请重试"))
                }
            }
        }
    }

    /** 收藏乐观切换：先更新状态，远端失败后恢复原值。 */
    fun toggleFavorite() {
        val current = mutableState.value
        if (current.isUpdatingFavorite) return

        val previous = current.post
        val targetFavorited = !previous.isFavorited
        val requestId = ++favoriteRequestId
        mutableState.update {
            it.copy(
                post = previous.copy(isFavorited = targetFavorited),
                isUpdatingFavorite = true,
                errorMessage = null
            )
        }

        viewModelScope.launch {
            try {
                interactionGateway?.setFavorited(
                    postId = previous.id,
                    favorited = targetFavorited
                )
                if (requestId == favoriteRequestId) {
                    mutableState.update {
                        it.copy(isUpdatingFavorite = false, errorMessage = null)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestId == favoriteRequestId) {
                    mutableState.update { latest ->
                        latest.copy(
                            post = latest.post.copy(isFavorited = previous.isFavorited),
                            isUpdatingFavorite = false,
                            errorMessage = error.readableMessage("收藏失败，已恢复原状态")
                        )
                    }
                }
            }
        }
    }

    /** 评论点赞乐观切换（支持根评论与楼中楼子评论）：失败或返回 false 时恢复原值并提示。 */
    fun toggleCommentLike(comment: RippoComment) {
        toggleCommentLike(comment.id)
    }

    fun toggleCommentLike(commentId: String) {
        val normalizedId = commentId.trim()
        if (normalizedId.isEmpty()) return
        val current = mutableState.value
        if (normalizedId in current.commentLikeInFlightIds) return
        val previous = findCommentById(current.comments, normalizedId)
            ?: findCommentById(sourceComments, normalizedId)
            ?: return
        val targetLiked = !previous.isLiked
        val countDelta = if (targetLiked) 1 else -1
        val nextCount = (previous.likesCount + countDelta).coerceAtLeast(0)
        val requestId = (commentLikeRequestIds[normalizedId] ?: 0L) + 1L
        commentLikeRequestIds[normalizedId] = requestId

        sourceComments = updateCommentById(sourceComments, normalizedId) {
            it.copy(isLiked = targetLiked, likesCount = nextCount)
        }
        mutableState.update { latest ->
            latest.copy(
                comments = updateCommentById(latest.comments, normalizedId) {
                    it.copy(isLiked = targetLiked, likesCount = nextCount)
                },
                commentLikeInFlightIds = latest.commentLikeInFlightIds + normalizedId,
                errorMessage = null
            )
        }

        viewModelScope.launch {
            try {
                val succeeded = interactionGateway?.setCommentLiked(
                    commentId = normalizedId,
                    liked = targetLiked
                ) ?: true
                if (commentLikeRequestIds[normalizedId] == requestId) {
                    if (succeeded) {
                        mutableState.update { latest ->
                            latest.copy(
                                commentLikeInFlightIds = latest.commentLikeInFlightIds - normalizedId,
                                errorMessage = null
                            )
                        }
                    } else {
                        rollbackCommentLike(
                            commentId = normalizedId,
                            previousLiked = previous.isLiked,
                            previousCount = previous.likesCount,
                            errorMessage = "评论点赞失败，已恢复原状态"
                        )
                    }
                }
            } catch (error: CancellationException) {
                if (commentLikeRequestIds[normalizedId] == requestId) {
                    mutableState.update { latest ->
                        latest.copy(commentLikeInFlightIds = latest.commentLikeInFlightIds - normalizedId)
                    }
                }
                throw error
            } catch (error: Exception) {
                if (commentLikeRequestIds[normalizedId] == requestId) {
                    rollbackCommentLike(
                        commentId = normalizedId,
                        previousLiked = previous.isLiked,
                        previousCount = previous.likesCount,
                        errorMessage = error.readableMessage("评论点赞失败，已恢复原状态")
                    )
                }
            }
        }
    }

    private fun rollbackCommentLike(
        commentId: String,
        previousLiked: Boolean,
        previousCount: Int,
        errorMessage: String
    ) {
        sourceComments = updateCommentById(sourceComments, commentId) {
            it.copy(isLiked = previousLiked, likesCount = previousCount)
        }
        mutableState.update { latest ->
            latest.copy(
                comments = updateCommentById(latest.comments, commentId) {
                    it.copy(isLiked = previousLiked, likesCount = previousCount)
                },
                commentLikeInFlightIds = latest.commentLikeInFlightIds - commentId,
                errorMessage = errorMessage
            )
        }
    }

    private fun findCommentById(comments: List<RippoComment>, targetId: String): RippoComment? {
        for (comment in comments) {
            if (comment.id == targetId) return comment
            findCommentById(comment.subComments, targetId)?.let { return it }
        }
        return null
    }

    private fun updateCommentById(
        comments: List<RippoComment>,
        targetId: String,
        transform: (RippoComment) -> RippoComment
    ): List<RippoComment> = comments.map { comment ->
        val updated = if (comment.id == targetId) transform(comment) else comment
        if (updated.subComments.isEmpty()) {
            updated
        } else {
            updated.copy(subComments = updateCommentById(updated.subComments, targetId, transform))
        }
    }

    private fun Throwable.readableMessage(fallback: String): String =
        message?.takeIf { it.isNotBlank() } ?: fallback

    private companion object {
        val WEIBO_DATE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss Z yyyy", Locale.ENGLISH)

        fun buildComments(
            comments: List<RippoComment>,
            sort: CommentSort,
            filterConfig: FilterConfig
        ): List<RippoComment> {
            val evaluator = ContentFilterEngine(filterConfig)

            fun filterAndSort(items: List<RippoComment>): List<RippoComment> {
                val filtered = evaluator.filterComments(items).map { comment ->
                    comment.copy(subComments = filterAndSort(comment.subComments))
                }
                return when (sort) {
                    CommentSort.HOT -> filtered.sortedWith(
                        compareByDescending<RippoComment> { it.likesCount }
                            .thenByDescending { parseTimestampMillis(it.createdAt) }
                    )
                    CommentSort.TIME -> filtered.sortedWith(
                        compareByDescending<RippoComment> { parseTimestampMillis(it.createdAt) }
                    )
                }
            }

            return filterAndSort(comments)
        }

        fun parseTimestampMillis(raw: String): Long {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return 0L

            trimmed.toLongOrNull()?.let { numeric ->
                return if (numeric in 1L..9_999_999_999L) numeric * 1000L else numeric
            }
            runCatching { Instant.parse(trimmed) }.getOrNull()?.let { return it.toEpochMilli() }
            runCatching { OffsetDateTime.parse(trimmed) }.getOrNull()?.let {
                return it.toInstant().toEpochMilli()
            }
            runCatching { OffsetDateTime.parse(trimmed, WEIBO_DATE_FORMATTER) }.getOrNull()?.let {
                return it.toInstant().toEpochMilli()
            }
            return 0L
        }
    }
}
