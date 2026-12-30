package dev.rippo.app.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local account metadata for multi-account switching.
 * Stores only [encryptedTokenRef] (Keystore alias / encrypted reference), never plaintext tokens or cookies.
 */
@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey
    val uid: String,
    val screenName: String,
    val avatarUrl: String = "",
    val encryptedTokenRef: String,
    val isActive: Boolean = false,
    val lastUsedAtMillis: Long,
    @ColumnInfo(defaultValue = "0")
    val followCount: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val followerCount: Long = 0L,
    @ColumnInfo(defaultValue = "0")
    val weiboCount: Long = 0L
)
