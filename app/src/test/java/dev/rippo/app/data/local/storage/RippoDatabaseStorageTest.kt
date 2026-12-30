package dev.rippo.app.data.local.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.rippo.app.data.local.db.AccountEntity
import dev.rippo.app.data.local.db.BrowseHistoryEntity
import dev.rippo.app.data.local.db.DraftEntity
import dev.rippo.app.data.local.db.DraftMode
import dev.rippo.app.data.local.db.FilterRuleEntity
import dev.rippo.app.data.local.db.FilterRuleType
import dev.rippo.app.data.local.db.RippoDatabase
import dev.rippo.app.data.local.db.ReadLaterEntity
import dev.rippo.app.domain.model.FilterScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RippoDatabaseStorageTest {

    private lateinit var db: RippoDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun filterRuleCrudAndScopesRoundTrip() = runTest {
        val dao = db.filterRuleDao()
        val insertedId = dao.upsert(
            FilterRuleEntity(
                ruleType = FilterRuleType.KEYWORD,
                pattern = "promotion",
                displayName = "Promotion",
                scopes = setOf(FilterScope.POST, FilterScope.COMMENT),
                enabled = true,
                createdAtMillis = 1_000L
            )
        )
        dao.upsert(
            FilterRuleEntity(
                ruleType = FilterRuleType.SOURCE,
                pattern = "BotClient",
                scopes = setOf(FilterScope.REPOST),
                enabled = true,
                createdAtMillis = 2_000L
            )
        )

        val all = dao.observeAll().first()
        assertEquals(2, all.size)
        val keywordRule = dao.getByType(FilterRuleType.KEYWORD).single()
        assertEquals(setOf(FilterScope.POST, FilterScope.COMMENT), keywordRule.scopes)

        dao.setEnabled(insertedId, enabled = false)
        val enabledOnly = dao.observeEnabled().first()
        assertEquals(1, enabledOnly.size)
        assertEquals(FilterRuleType.SOURCE, enabledOnly.single().ruleType)

        dao.deleteById(insertedId)
        assertEquals(1, dao.observeAll().first().size)
    }

    @Test
    fun readLaterCrudAndAccountIsolation() = runTest {
        val dao = db.readLaterDao()
        dao.upsert(
            ReadLaterEntity(
                postId = "p1",
                accountUid = "u1",
                authorId = "a1",
                authorName = "Alice",
                excerpt = "First saved post",
                savedAtMillis = 100L
            )
        )
        dao.upsert(
            ReadLaterEntity(
                postId = "p2",
                accountUid = "u2",
                authorId = "a2",
                authorName = "Bob",
                excerpt = "Second account post",
                savedAtMillis = 200L
            )
        )

        assertEquals(listOf("p1"), dao.observeByAccount("u1").first().map { it.postId })
        assertNotNull(dao.getByPostId("u2", "p2"))
        assertNull(dao.getByPostId("u1", "p2"))

        assertEquals(1, dao.deleteByPostId("u1", "p1"))
        assertNull(dao.getByPostId("u1", "p1"))
        assertEquals(1, dao.observeByAccount("u2").first().size)
    }

    @Test
    fun readLaterSamePostIdIsolatedAcrossAccounts() = runTest {
        val dao = db.readLaterDao()
        dao.upsert(
            ReadLaterEntity(
                postId = "shared-post",
                accountUid = "u1",
                authorId = "a1",
                authorName = "Alice",
                excerpt = "Saved by account 1",
                savedAtMillis = 100L
            )
        )
        dao.upsert(
            ReadLaterEntity(
                postId = "shared-post",
                accountUid = "u2",
                authorId = "a1",
                authorName = "Alice",
                excerpt = "Saved by account 2",
                savedAtMillis = 200L
            )
        )

        val u1Entry = dao.getByPostId("u1", "shared-post")
        val u2Entry = dao.getByPostId("u2", "shared-post")
        assertNotNull(u1Entry)
        assertNotNull(u2Entry)
        assertEquals("Saved by account 1", u1Entry?.excerpt)
        assertEquals("Saved by account 2", u2Entry?.excerpt)

        assertEquals(1, dao.deleteByPostId("u1", "shared-post"))
        assertNull(dao.getByPostId("u1", "shared-post"))
        assertNotNull(dao.getByPostId("u2", "shared-post"))
        assertEquals(0, dao.deleteByPostId("u1", "shared-post"))
        assertEquals(listOf("shared-post"), dao.observeByAccount("u2").first().map { it.postId })
    }

    @Test
    fun browseHistoryRetentionPruningAndSearch() = runTest {
        val dao = db.browseHistoryDao()
        dao.upsert(
            BrowseHistoryEntity(
                postId = "old-1",
                accountUid = "u1",
                authorId = "a1",
                authorName = "Alice",
                excerpt = "Expired post",
                viewedAtMillis = 1_000L
            )
        )
        dao.upsert(
            BrowseHistoryEntity(
                postId = "recent-1",
                accountUid = "u1",
                authorId = "a2",
                authorName = "Bob",
                excerpt = "Kotlin Compose guide",
                viewedAtMillis = 5_000L
            )
        )

        val prunedCount = dao.pruneOlderThan(cutoffMillis = 3_000L)
        assertEquals(1, prunedCount)

        val remaining = dao.observeByAccount("u1").first()
        assertEquals(listOf("recent-1"), remaining.map { it.postId })

        val searchMatches = dao.searchByAccount("u1", "Compose")
        assertEquals(1, searchMatches.size)
        assertEquals("recent-1", searchMatches.single().postId)
    }

    @Test
    fun draftAutosaveUpsertOverwriteAndDelete() = runTest {
        val dao = db.draftDao()
        val id = dao.upsert(
            DraftEntity(
                accountUid = "u1",
                mode = DraftMode.COMMENT,
                targetPostId = "post-42",
                text = "Initial reply",
                imageUris = listOf("content://media/1"),
                updatedAtMillis = 100L
            )
        )

        val updatedCountId = dao.upsert(
            DraftEntity(
                id = id,
                accountUid = "u1",
                mode = DraftMode.COMMENT,
                targetPostId = "post-42",
                text = "Edited autosave reply",
                imageUris = listOf("content://media/1", "content://media/2"),
                updatedAtMillis = 200L
            )
        )
        assertEquals(id, updatedCountId)

        val latest = dao.getLatestAutosave("u1", DraftMode.COMMENT, "post-42")
        assertNotNull(latest)
        assertEquals("Edited autosave reply", latest?.text)
        assertEquals(2, latest?.imageUris?.size)

        dao.deleteById(id)
        assertNull(dao.getById(id))
    }

    @Test
    fun accountSwitchAndEncryptedTokenRefOnly() = runTest {
        val dao = db.accountDao()
        dao.upsert(
            AccountEntity(
                uid = "u1",
                screenName = "User One",
                encryptedTokenRef = "keystore_alias_fixture_u1",
                isActive = true,
                lastUsedAtMillis = 100L
            )
        )
        dao.upsert(
            AccountEntity(
                uid = "u2",
                screenName = "User Two",
                encryptedTokenRef = "keystore_alias_fixture_u2",
                isActive = false,
                lastUsedAtMillis = 50L
            )
        )

        assertTrue(dao.switchActiveAccount(uid = "u2", nowMillis = 500L))

        val active = dao.getActive()
        assertNotNull(active)
        assertEquals("u2", active?.uid)
        assertEquals("keystore_alias_fixture_u2", active?.encryptedTokenRef)
        assertEquals(500L, active?.lastUsedAtMillis)

        val u1 = dao.getByUid("u1")
        assertNotNull(u1)
        assertFalse(u1!!.isActive)
        assertTrue(u1.encryptedTokenRef.startsWith("keystore_alias_fixture_"))
    }

    @Test
    fun accountFollowCountsPersistAndReadBack() = runTest {
        val dao = db.accountDao()
        dao.upsert(
            AccountEntity(
                uid = "u9",
                screenName = "User Nine",
                encryptedTokenRef = "{{SECRET_6n1p0xjd}}",
                isActive = true,
                lastUsedAtMillis = 900L,
                followCount = 123L,
                followerCount = 456L,
                weiboCount = 789L
            )
        )
        val loaded = dao.getByUid("u9")
        assertNotNull(loaded)
        assertEquals(123L, loaded!!.followCount)
        assertEquals(456L, loaded.followerCount)
        assertEquals(789L, loaded.weiboCount)
        assertEquals(123L, dao.getActive()?.followCount)
    }

    @Test
    fun accountSwitchToMissingUidKeepsCurrentActiveAccount() = runTest {
        val dao = db.accountDao()
        dao.upsert(
            AccountEntity(
                uid = "u1",
                screenName = "User One",
                encryptedTokenRef = "keystore_alias_fixture_u1",
                isActive = true,
                lastUsedAtMillis = 100L
            )
        )
        dao.upsert(
            AccountEntity(
                uid = "u2",
                screenName = "User Two",
                encryptedTokenRef = "keystore_alias_fixture_u2",
                isActive = false,
                lastUsedAtMillis = 50L
            )
        )

        assertFalse(dao.switchActiveAccount(uid = "missing-uid", nowMillis = 999L))

        val active = dao.getActive()
        assertNotNull(active)
        assertEquals("u1", active?.uid)
        assertEquals(100L, active?.lastUsedAtMillis)
        assertFalse(dao.getByUid("u2")!!.isActive)
    }

    private fun removeDatabaseFiles(dbName: String) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath(dbName)
        listOf(
            dbFile,
            File(dbFile.path + "-wal"),
            File(dbFile.path + "-shm"),
            File(dbFile.path + "-journal")
        ).forEach { it.delete() }
    }

    /**
     * Opens the current schema once through Room (giving room_master_table a valid
     * identity hash) and seeds rows into the four tables untouched by migrations.
     */
    private suspend fun seedCurrentSchemaWithOtherTables(dbName: String) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val seed = Room.databaseBuilder(context, RippoDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        seed.filterRuleDao().upsert(
            FilterRuleEntity(
                ruleType = FilterRuleType.KEYWORD,
                pattern = "legacy-rule",
                displayName = "Legacy",
                enabled = true,
                createdAtMillis = 1_000L
            )
        )
        seed.readLaterDao().upsert(
            ReadLaterEntity(
                postId = "p-legacy",
                accountUid = "legacy_user",
                authorId = "a1",
                authorName = "Alice",
                excerpt = "kept",
                savedAtMillis = 2_000L
            )
        )
        seed.draftDao().upsert(
            DraftEntity(
                accountUid = "legacy_user",
                text = "draft kept",
                updatedAtMillis = 3_000L
            )
        )
        seed.browseHistoryDao().upsert(
            BrowseHistoryEntity(
                postId = "p-legacy",
                accountUid = "legacy_user",
                authorId = "a1",
                authorName = "Alice",
                excerpt = "viewed",
                viewedAtMillis = 4_000L
            )
        )
        seed.accountDao().getByUid("seed")
        seed.close()
    }

    private suspend fun assertOtherTablesIntact(migrated: RippoDatabase) {
        assertEquals(1, migrated.filterRuleDao().getByType(FilterRuleType.KEYWORD).size)
        assertNotNull(migrated.readLaterDao().getByPostId("legacy_user", "p-legacy"))
        assertEquals(
            "draft kept",
            migrated.draftDao().observeByAccount("legacy_user").first().single().text
        )
        assertEquals(1, migrated.browseHistoryDao().observeByAccount("legacy_user").first().size)
    }

    @Test
    fun migrateV1ToV4PreservesRowsAndOtherTables() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v1_to_v3_test.db"
        removeDatabaseFiles(dbName)
        seedCurrentSchemaWithOtherTables(dbName)

        // Downgrade `accounts` to its v1 shape (no followCount/followerCount columns).
        val v1Db = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        v1Db.execSQL("DROP TABLE `accounts`")
        v1Db.execSQL(
            "CREATE TABLE `accounts` (`uid` TEXT NOT NULL, `screenName` TEXT NOT NULL, " +
                "`avatarUrl` TEXT NOT NULL, `encryptedTokenRef` TEXT NOT NULL, `isActive` INTEGER NOT NULL, " +
                "`lastUsedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`uid`))"
        )
        v1Db.execSQL(
            "INSERT INTO accounts (uid, screenName, avatarUrl, encryptedTokenRef, isActive, lastUsedAtMillis) " +
                "VALUES ('legacy_user', 'Legacy User', '', 'keystore_alias_fixture_legacy', 1, 4242)"
        )
        // 真实 v4 的 browse_history 尚无 avatarUrl 列：重建旧表并回插被保留的旧行。
        v1Db.execSQL("DROP TABLE `browse_history`")
        v1Db.execSQL(
            "CREATE TABLE `browse_history` (`postId` TEXT NOT NULL, `accountUid` TEXT NOT NULL, " +
                "`authorId` TEXT NOT NULL, `authorName` TEXT NOT NULL, `excerpt` TEXT NOT NULL, " +
                "`viewedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`postId`, `accountUid`))"
        )
        v1Db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_browse_history_accountUid_viewedAtMillis` " +
                "ON `browse_history` (`accountUid`, `viewedAtMillis`)"
        )
        v1Db.execSQL(
            "INSERT INTO browse_history (postId, accountUid, authorId, authorName, excerpt, viewedAtMillis) " +
                "VALUES ('p-legacy', 'legacy_user', 'a1', 'Alice', 'viewed', 4000)"
        )
        v1Db.version = 1
        v1Db.close()

        val migrated = Room.databaseBuilder(context, RippoDatabase::class.java, dbName)
            .addMigrations(
                RippoDatabase.MIGRATION_1_2,
                RippoDatabase.MIGRATION_2_3,
                RippoDatabase.MIGRATION_3_4,
                RippoDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()
        try {
            val loaded = migrated.accountDao().getByUid("legacy_user")
            assertNotNull(loaded)
            assertEquals("Legacy User", loaded!!.screenName)
            assertTrue(loaded.isActive)
            assertEquals(4242L, loaded.lastUsedAtMillis)
            assertEquals(0L, loaded.followCount)
            assertEquals(0L, loaded.followerCount)
            assertEquals(0L, loaded.weiboCount)

            migrated.accountDao().upsert(loaded.copy(followCount = 7L, followerCount = 8L))
            val updated = migrated.accountDao().getByUid("legacy_user")
            assertEquals(7L, updated?.followCount)
            assertEquals(8L, updated?.followerCount)
            assertOtherTablesIntact(migrated)
        } finally {
            migrated.close()
            removeDatabaseFiles(dbName)
        }
    }

    @Test
    fun migrateLegacyV2WithoutDefaultsToV4PreservesFollowCounts() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v2_to_v3_test.db"
        removeDatabaseFiles(dbName)
        seedCurrentSchemaWithOtherTables(dbName)

        // Old v2 `accounts` table: follow columns present but without DEFAULT clauses.
        val v2Db = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        v2Db.execSQL("DROP TABLE `accounts`")
        v2Db.execSQL(
            "CREATE TABLE `accounts` (`uid` TEXT NOT NULL, `screenName` TEXT NOT NULL, " +
                "`avatarUrl` TEXT NOT NULL, `encryptedTokenRef` TEXT NOT NULL, `isActive` INTEGER NOT NULL, " +
                "`lastUsedAtMillis` INTEGER NOT NULL, `followCount` INTEGER NOT NULL, " +
                "`followerCount` INTEGER NOT NULL, PRIMARY KEY(`uid`))"
        )
        v2Db.execSQL(
            "INSERT INTO accounts (uid, screenName, avatarUrl, encryptedTokenRef, isActive, lastUsedAtMillis, followCount, followerCount) " +
                "VALUES ('v2_user', 'V2 User', '', 'keystore_alias_fixture_v2', 1, 5555, 123, 456)"
        )
        // 真实 v4 的 browse_history 尚无 avatarUrl 列：重建旧表并回插被保留的旧行。
        v2Db.execSQL("DROP TABLE `browse_history`")
        v2Db.execSQL(
            "CREATE TABLE `browse_history` (`postId` TEXT NOT NULL, `accountUid` TEXT NOT NULL, " +
                "`authorId` TEXT NOT NULL, `authorName` TEXT NOT NULL, `excerpt` TEXT NOT NULL, " +
                "`viewedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`postId`, `accountUid`))"
        )
        v2Db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_browse_history_accountUid_viewedAtMillis` " +
                "ON `browse_history` (`accountUid`, `viewedAtMillis`)"
        )
        v2Db.execSQL(
            "INSERT INTO browse_history (postId, accountUid, authorId, authorName, excerpt, viewedAtMillis) " +
                "VALUES ('p-legacy', 'legacy_user', 'a1', 'Alice', 'viewed', 4000)"
        )
        v2Db.version = 2
        v2Db.close()

        val migrated = Room.databaseBuilder(context, RippoDatabase::class.java, dbName)
            .addMigrations(
                RippoDatabase.MIGRATION_1_2,
                RippoDatabase.MIGRATION_2_3,
                RippoDatabase.MIGRATION_3_4,
                RippoDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()
        try {
            val loaded = migrated.accountDao().getByUid("v2_user")
            assertNotNull(loaded)
            assertEquals("V2 User", loaded!!.screenName)
            assertTrue(loaded.isActive)
            assertEquals(5555L, loaded.lastUsedAtMillis)
            assertEquals(123L, loaded.followCount)
            assertEquals(456L, loaded.followerCount)
            assertEquals(0L, loaded.weiboCount)

            migrated.accountDao().upsert(loaded.copy(followCount = 124L))
            assertEquals(124L, migrated.accountDao().getByUid("v2_user")?.followCount)
            assertOtherTablesIntact(migrated)
        } finally {
            migrated.close()
            removeDatabaseFiles(dbName)
        }
    }

    @Test
    fun migrateV3ToV4AddsWeiboCountDefaultZeroAndPreservesRows() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v3_to_v4_test.db"
        removeDatabaseFiles(dbName)
        seedCurrentSchemaWithOtherTables(dbName)

        // v3 `accounts` table: follow columns with DEFAULT 0, no weiboCount column yet.
        val v3Db = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        v3Db.execSQL("DROP TABLE `accounts`")
        v3Db.execSQL(
            "CREATE TABLE `accounts` (`uid` TEXT NOT NULL, `screenName` TEXT NOT NULL, " +
                "`avatarUrl` TEXT NOT NULL, `encryptedTokenRef` TEXT NOT NULL, `isActive` INTEGER NOT NULL, " +
                "`lastUsedAtMillis` INTEGER NOT NULL, `followCount` INTEGER NOT NULL DEFAULT 0, " +
                "`followerCount` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`uid`))"
        )
        v3Db.execSQL(
            "INSERT INTO accounts (uid, screenName, avatarUrl, encryptedTokenRef, isActive, lastUsedAtMillis, followCount, followerCount) " +
                "VALUES ('v3_user', 'V3 User', 'https://example.invalid/a.jpg', 'keystore_alias_fixture_v3', 1, 6666, 321, 654)"
        )
        // 真实 v4 的 browse_history 尚无 avatarUrl 列：重建旧表并回插被保留的旧行。
        v3Db.execSQL("DROP TABLE `browse_history`")
        v3Db.execSQL(
            "CREATE TABLE `browse_history` (`postId` TEXT NOT NULL, `accountUid` TEXT NOT NULL, " +
                "`authorId` TEXT NOT NULL, `authorName` TEXT NOT NULL, `excerpt` TEXT NOT NULL, " +
                "`viewedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`postId`, `accountUid`))"
        )
        v3Db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_browse_history_accountUid_viewedAtMillis` " +
                "ON `browse_history` (`accountUid`, `viewedAtMillis`)"
        )
        v3Db.execSQL(
            "INSERT INTO browse_history (postId, accountUid, authorId, authorName, excerpt, viewedAtMillis) " +
                "VALUES ('p-legacy', 'legacy_user', 'a1', 'Alice', 'viewed', 4000)"
        )
        v3Db.version = 3
        v3Db.close()

        val migrated = Room.databaseBuilder(context, RippoDatabase::class.java, dbName)
            .addMigrations(RippoDatabase.MIGRATION_3_4, RippoDatabase.MIGRATION_4_5)
            .allowMainThreadQueries()
            .build()
        try {
            val loaded = migrated.accountDao().getByUid("v3_user")
            assertNotNull(loaded)
            assertEquals("V3 User", loaded!!.screenName)
            assertEquals("https://example.invalid/a.jpg", loaded.avatarUrl)
            assertTrue(loaded.isActive)
            assertEquals(6666L, loaded.lastUsedAtMillis)
            assertEquals(321L, loaded.followCount)
            assertEquals(654L, loaded.followerCount)
            assertEquals(0L, loaded.weiboCount)
            assertEquals("keystore_alias_fixture_v3", loaded.encryptedTokenRef)

            migrated.accountDao().upsert(loaded.copy(weiboCount = 2026L))
            assertEquals(2026L, migrated.accountDao().getByUid("v3_user")?.weiboCount)
            assertOtherTablesIntact(migrated)
        } finally {
            migrated.close()
            removeDatabaseFiles(dbName)
        }
    }

    @Test
    fun createPersistentReturnsProcessSingleton() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = RippoDatabase.createPersistent(context)
        val second = RippoDatabase.createPersistent(context.applicationContext)

        assertSame(first, second)
    }
}
