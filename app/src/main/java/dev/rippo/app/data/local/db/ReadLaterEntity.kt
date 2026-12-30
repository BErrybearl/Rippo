package dev.rippo.app.data.local.db

import androidx.room.Entity
import androidx.room.Index

/**
 * Local "Read Later" bookmark independent of remote Weibo favorites.
 */
@Entity(
    tableName = "read_later",
    primaryKeys = ["accountUid", "postId"],
    indices = [Index(value = ["accountUid", "savedAtMillis"])]
)
data class ReadLaterEntity(
    val postId: String,
    val accountUid: String,
    val authorId: String,
    val authorName: String,
    val authorAvatarUrl: String = "",
    val excerpt: String,
    val createdAtText: String = "",
    val savedAtMillis: Long
)
