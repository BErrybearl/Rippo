package dev.rippo.app.data.repo.datasource

import dev.rippo.app.data.api.WeiboActionApi
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.ui.viewmodel.PostInteractionGateway

/** 微博互动网关（原 `PlaceholderScreens.kt` 拆出，行为不变）：评论 / 赞 / 收藏 / 取单条。 */
class WeiboPostInteractionGateway(
    private val actionApi: WeiboActionApi,
) : PostInteractionGateway {
    override suspend fun submitComment(postId: String, text: String, alsoRepost: Boolean) {
        actionApi.postComment(postId = postId, text = text, repostAlso = alsoRepost)
    }

    override suspend fun setLiked(postId: String, liked: Boolean) {
        actionApi.setLike(postId = postId, like = liked)
    }

    override suspend fun setFavorited(postId: String, favorited: Boolean) {
        actionApi.setFavorite(postId = postId, favorite = favorited)
    }

    override suspend fun setCommentLiked(commentId: String, liked: Boolean): Boolean =
        actionApi.setCommentLike(commentId = commentId, liked = liked)

    override suspend fun fetchPost(postId: String): RippoPost? =
        actionApi.fetchPostById(postId)
}
