package dev.rippo.app.data.local.db

import androidx.room.Entity
import androidx.room.Index

/**
 * Local browse history record scoped by account UID and post ID.
 */
@Entity(
    tableName = "browse_history",
    primaryKeys = ["postId", "accountUid"],
    indices = [Index(value = ["accountUid", "viewedAtMillis"])]
)
data class BrowseHistoryEntity(
    val postId: String,
    val accountUid: String,
    val authorId: String,
    val authorName: String,
    val excerpt: String,
    val viewedAtMillis: Long
)
