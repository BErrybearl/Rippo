package dev.rippo.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Compose draft mode.
 */
enum class DraftMode {
    POST,
    REPOST,
    COMMENT
}

/**
 * Local autosaved or manually saved compose draft.
 */
@Entity(
    tableName = "drafts",
    indices = [Index(value = ["accountUid", "updatedAtMillis"])]
)
data class DraftEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val accountUid: String,
    val mode: DraftMode = DraftMode.POST,
    val targetPostId: String? = null,
    val text: String,
    val imageUris: List<String> = emptyList(),
    val visibility: String = "public",
    val updatedAtMillis: Long
)
