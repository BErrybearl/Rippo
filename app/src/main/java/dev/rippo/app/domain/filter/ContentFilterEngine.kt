package dev.rippo.app.domain.filter

import dev.rippo.app.domain.model.FilterConfig
import dev.rippo.app.domain.model.FilterScope
import dev.rippo.app.domain.model.RippoComment
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser

/**
 * Pure-Kotlin 4-dimension content filter engine:
 * 1. Keyword rules (with post / repost / comment scopes)
 * 2. Muted users (by uid or fallback screenName)
 * 3. Muted topics (#topic#)
 * 4. Muted source tails
 * Plus ad/promoted item toggle.
 */
class ContentFilterEngine(
    private val config: FilterConfig,
    /**
     * 「显示最近赞过的微博」：默认 true（不过滤，保持旧行为）。
     * 为 false 时过滤 titleText 含「赞过」「打赏」的时间线条目。
     */
    private val showRecentlyLiked: Boolean = true,
) {
    private val enabledKeywords = config.keywords
        .filter { it.enabled && it.text.isNotBlank() }
        .map { it.copy(text = it.text.trim()) }

    private val enabledMutedUsers = config.mutedUsers
        .filter { it.enabled && (it.uid.isNotBlank() || it.name.isNotBlank()) }

    private val normalizedMutedTopics = config.mutedTopics
        .mapNotNull { normalizeTopic(it)?.lowercase() }
        .toSet()

    private val normalizedMutedSources = config.mutedSources
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }

    fun filterPosts(
        posts: List<RippoPost>,
        showRecentlyLiked: Boolean = this.showRecentlyLiked,
    ): List<RippoPost> =
        posts.filterNot { shouldHidePost(it, showRecentlyLiked) }

    fun filterComments(comments: List<RippoComment>): List<RippoComment> =
        comments.mapNotNull { comment ->
            if (shouldHideComment(comment)) {
                null
            } else {
                comment.copy(subComments = filterComments(comment.subComments))
            }
        }

    fun shouldHidePost(
        post: RippoPost,
        showRecentlyLiked: Boolean = this.showRecentlyLiked,
    ): Boolean {
        if (config.hideAds && post.isAdOrPromoted) return true
        if (config.hideRecommendations && isRecommendation(post)) return true
        if (!showRecentlyLiked && isRecentlyLikedEntry(post)) return true
        if (isUserMuted(post.author)) return true
        if (isSourceMuted(post.source)) return true
        if (hasMutedTopic(post)) return true
        if (matchesKeyword(post.text, FilterScope.POST)) return true

        val repost = post.retweetedPost
        if (repost != null) {
            if (config.hideAds && repost.isAdOrPromoted) return true
            if (config.hideRecommendations && isRecommendation(repost)) return true
            if (!showRecentlyLiked && isRecentlyLikedEntry(repost)) return true
            if (isUserMuted(repost.author)) return true
            if (isSourceMuted(repost.source)) return true
            if (hasMutedTopic(repost)) return true
            if (matchesKeyword(repost.text, FilterScope.REPOST)) return true
        }
        return false
    }

    /** 「隐藏推荐流与热门推荐卡片」：按 5A 解析的 titleText 识别推荐/热门提示卡片。 */
    private fun isRecommendation(post: RippoPost): Boolean {
        val title = post.titleText
        return title.contains("推荐") || title.contains("热门")
    }

    /** 「显示最近赞过的微博」关闭时命中的条目：titleText 含「赞过」或「打赏」。 */
    private fun isRecentlyLikedEntry(post: RippoPost): Boolean = isRecentlyLikedTitle(post.titleText)

    fun shouldHideComment(comment: RippoComment, source: String = ""): Boolean {
        if (isUserMuted(comment.author)) return true
        if (source.isNotBlank() && isSourceMuted(source)) return true
        if (hasMutedTopicInText(comment.text)) return true
        return matchesKeyword(comment.text, FilterScope.COMMENT)
    }

    fun shouldHideCommentText(
        text: String,
        author: RippoUser? = null,
        source: String = ""
    ): Boolean {
        if (author != null && isUserMuted(author)) return true
        if (source.isNotBlank() && isSourceMuted(source)) return true
        if (hasMutedTopicInText(text)) return true
        return matchesKeyword(text, FilterScope.COMMENT)
    }

    private fun matchesKeyword(text: String, scope: FilterScope): Boolean {
        if (text.isBlank() || enabledKeywords.isEmpty()) return false
        return enabledKeywords.any { rule ->
            scope in rule.scopes && text.contains(rule.text, ignoreCase = true)
        }
    }

    private fun isUserMuted(user: RippoUser): Boolean {
        if (enabledMutedUsers.isEmpty()) return false
        return enabledMutedUsers.any { muted ->
            val uidMatch = muted.uid.isNotBlank() && muted.uid == user.id
            val nameMatch = muted.uid.isBlank() &&
                muted.name.isNotBlank() &&
                muted.name.equals(user.screenName, ignoreCase = true)
            uidMatch || nameMatch
        }
    }

    private fun hasMutedTopic(post: RippoPost): Boolean {
        if (normalizedMutedTopics.isEmpty()) return false
        val postTopicMatch = post.topics.any { topic ->
            val norm = normalizeTopic(topic)?.lowercase()
            norm != null && norm in normalizedMutedTopics
        }
        if (postTopicMatch) return true
        return hasMutedTopicInText(post.text)
    }

    private fun hasMutedTopicInText(text: String): Boolean {
        if (normalizedMutedTopics.isEmpty() || text.isBlank()) return false
        val extracted = extractTopics(text)
        return extracted.any { it.lowercase() in normalizedMutedTopics }
    }

    private fun isSourceMuted(source: String): Boolean {
        if (normalizedMutedSources.isEmpty() || source.isBlank()) return false
        val lowerSource = source.lowercase()
        return normalizedMutedSources.any { lowerSource.contains(it) }
    }

    companion object {
        private val TOPIC_REGEX = Regex("#([^#\\r\\n]{1,80})#")

        /** 纯函数：titleText 是否为「最近赞过 / 打赏」类时间线条目。 */
        fun isRecentlyLikedTitle(titleText: String): Boolean =
            titleText.contains("赞过") || titleText.contains("打赏")

        fun normalizeTopic(raw: String): String? {
            val trimmed = raw.trim().trim('#').trim()
            return trimmed.takeIf { it.isNotEmpty() }
        }

        fun extractTopics(text: String): List<String> =
            TOPIC_REGEX.findAll(text)
                .mapNotNull { normalizeTopic(it.groupValues[1]) }
                .distinct()
                .toList()
    }
}
