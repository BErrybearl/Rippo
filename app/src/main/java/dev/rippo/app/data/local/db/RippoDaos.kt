package dev.rippo.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface FilterRuleDao {

    @Query("SELECT * FROM filter_rules ORDER BY createdAtMillis DESC, id DESC")
    fun observeAll(): Flow<List<FilterRuleEntity>>

    @Query("SELECT * FROM filter_rules WHERE enabled = 1 ORDER BY createdAtMillis DESC, id DESC")
    fun observeEnabled(): Flow<List<FilterRuleEntity>>

    @Query("SELECT * FROM filter_rules WHERE ruleType = :ruleType ORDER BY createdAtMillis DESC, id DESC")
    suspend fun getByType(ruleType: FilterRuleType): List<FilterRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: FilterRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rules: List<FilterRuleEntity>)

    @Query("UPDATE filter_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM filter_rules WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM filter_rules")
    suspend fun deleteAll(): Int
}

@Dao
interface ReadLaterDao {

    @Query("SELECT * FROM read_later WHERE accountUid = :accountUid ORDER BY savedAtMillis DESC")
    fun observeByAccount(accountUid: String): Flow<List<ReadLaterEntity>>

    @Query("SELECT * FROM read_later WHERE accountUid = :accountUid AND postId = :postId LIMIT 1")
    suspend fun getByPostId(accountUid: String, postId: String): ReadLaterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ReadLaterEntity)

    @Query("DELETE FROM read_later WHERE accountUid = :accountUid AND postId = :postId")
    suspend fun deleteByPostId(accountUid: String, postId: String): Int

    @Query("DELETE FROM read_later WHERE accountUid = :accountUid")
    suspend fun clearByAccount(accountUid: String): Int
}

@Dao
interface BrowseHistoryDao {

    @Query(
        "SELECT * FROM browse_history " +
            "WHERE accountUid = :accountUid " +
            "ORDER BY viewedAtMillis DESC LIMIT :limit"
    )
    fun observeByAccount(accountUid: String, limit: Int = 200): Flow<List<BrowseHistoryEntity>>

    @Query(
        "SELECT * FROM browse_history " +
            "WHERE accountUid = :accountUid " +
            "AND (authorName LIKE '%' || :query || '%' OR excerpt LIKE '%' || :query || '%') " +
            "ORDER BY viewedAtMillis DESC"
    )
    suspend fun searchByAccount(accountUid: String, query: String): List<BrowseHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: BrowseHistoryEntity)

    @Query("DELETE FROM browse_history WHERE viewedAtMillis < :cutoffMillis")
    suspend fun pruneOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM browse_history WHERE accountUid = :accountUid")
    suspend fun clearByAccount(accountUid: String): Int
}

@Dao
interface DraftDao {

    @Query("SELECT * FROM drafts WHERE accountUid = :accountUid ORDER BY updatedAtMillis DESC, id DESC")
    fun observeByAccount(accountUid: String): Flow<List<DraftEntity>>

    @Query("SELECT * FROM drafts WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DraftEntity?

    @Query(
        "SELECT * FROM drafts " +
            "WHERE accountUid = :accountUid AND mode = :mode " +
            "AND ((:targetPostId IS NULL AND targetPostId IS NULL) OR targetPostId = :targetPostId) " +
            "ORDER BY updatedAtMillis DESC, id DESC LIMIT 1"
    )
    suspend fun getLatestAutosave(
        accountUid: String,
        mode: DraftMode,
        targetPostId: String?
    ): DraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(draft: DraftEntity): Long

    @Query("DELETE FROM drafts WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM drafts WHERE accountUid = :accountUid")
    suspend fun clearByAccount(accountUid: String): Int
}

@Dao
interface AccountDao {

    @Query("SELECT * FROM accounts ORDER BY lastUsedAtMillis DESC")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE isActive = 1 LIMIT 1")
    fun observeActive(): Flow<AccountEntity?>

    @Query("SELECT * FROM accounts WHERE isActive = 1 LIMIT 1")
    suspend fun getActive(): AccountEntity?

    @Query("SELECT * FROM accounts WHERE uid = :uid LIMIT 1")
    suspend fun getByUid(uid: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)

    @Query("UPDATE accounts SET isActive = 0 WHERE isActive = 1")
    suspend fun clearActiveFlags()

    @Query("UPDATE accounts SET isActive = 1, lastUsedAtMillis = :lastUsedAtMillis WHERE uid = :uid")
    suspend fun setActiveFlag(uid: String, lastUsedAtMillis: Long)

    @Transaction
    suspend fun switchActiveAccount(uid: String, nowMillis: Long): Boolean {
        if (getByUid(uid) == null) return false
        clearActiveFlags()
        setActiveFlag(uid = uid, lastUsedAtMillis = nowMillis)
        return true
    }

    @Query("DELETE FROM accounts WHERE uid = :uid")
    suspend fun deleteByUid(uid: String): Int
}
