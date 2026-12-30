package dev.rippo.app.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 5A-1 原博守卫：RippoPost.isNavigable = !isDeleted && id 非空 && author.id 非空。
 */
class RippoPostNavigableTest {

    private val author = RippoUser(id = "u1", screenName = "作者")

    private fun post(
        id: String = "p1",
        isDeleted: Boolean = false,
        author: RippoUser = this.author,
    ) = RippoPost(
        id = id,
        author = author,
        text = "正文",
        createdAt = "刚刚",
        isDeleted = isDeleted,
    )

    @Test
    fun normalPostWithIdAndAuthorIsNavigable() {
        assertTrue(post().isNavigable)
    }

    @Test
    fun deletedOrBlankIdOrBlankAuthorIsNotNavigable() {
        assertFalse(post(isDeleted = true).isNavigable)
        assertFalse(post(id = "").isNavigable)
        assertFalse(post(id = "   ").isNavigable)
        assertFalse(post(author = author.copy(id = "")).isNavigable)
        assertFalse(post(author = RippoUser(id = "", screenName = "无 id 作者")).isNavigable)
    }

    @Test
    fun retweetedOriginUsesTheSameGuard() {
        val origin = post(id = "origin1")
        val wrapper = post(id = "wrapper").copy(retweetedPost = origin)
        assertTrue(wrapper.retweetedPost!!.isNavigable)

        val deletedOrigin = origin.copy(isDeleted = true)
        assertFalse(deletedOrigin.isNavigable)

        val blankAuthorOrigin = origin.copy(author = RippoUser(id = "", screenName = "匿名"))
        assertFalse(blankAuthorOrigin.isNavigable)
    }
}
