package dev.rippo.app.data.local.db

import androidx.room.ColumnInfo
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
    val viewedAtMillis: Long,
    /** 作者头像地址，供「我看过谁」访客记录展示真实头像；旧库迁移默认空串。 */
    @ColumnInfo(defaultValue = "''")
    val avatarUrl: String = ""
)
