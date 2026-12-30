package dev.rippo.app

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.memory.MemoryCache
import dev.rippo.app.core.theme.RippoTheme
import dev.rippo.app.data.local.db.FilterRuleEntity
import dev.rippo.app.data.local.db.FilterRuleType
import dev.rippo.app.data.local.db.RippoDatabase
import dev.rippo.app.data.repo.RoomBrowseHistoryStore
import dev.rippo.app.domain.model.RippoPost
import dev.rippo.app.domain.model.RippoUser
import dev.rippo.app.ui.navigation.aggregateVisitedProfilesFromHistory
import dev.rippo.app.ui.profile.VisitorRecordCallbacks
import dev.rippo.app.ui.profile.VisitorRecordScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * R2-3 回归：
 * - v4 -> v5 只做增量 `ALTER TABLE browse_history ADD COLUMN avatarUrl`，旧数据保留、旧行默认空串；
 * - RoomBrowseHistoryStore 写入作者头像并在投影中还原，聚合“我看过谁”后 VisitorRecordScreen 渲染真实头像；
 * - 新库读写与旧数据（无头像）兼容，旧记录仍走首字兜底。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomMigrationAndVisitorAvatarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val avatarUrl = "https://example.invalid/avatar-blogger.jpg"

    @Test
    fun migrateV4ToV5PreservesBrowseHistoryAndDefaultsAvatarEmpty() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v4_to_v5_test.db"
        removeDatabaseFiles(context, dbName)

        // 先由当前 Room 建出其余表（v4 与 v5 的其它表结构一致），并放入一条其它表数据。
        val seed = Room.databaseBuilder(context, RippoDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        seed.filterRuleDao().upsert(
            FilterRuleEntity(
                ruleType = FilterRuleType.KEYWORD,
                pattern = "legacy-keyword",
                displayName = "Legacy",
                enabled = true,
                createdAtMillis = 1_000L,
            )
        )
        seed.close()

        // 把 browse_history 精确降回 v4 结构（没有 avatarUrl 列），并写入旧数据。
        val v4 = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        v4.execSQL("DROP TABLE IF EXISTS `browse_history`")
        v4.execSQL(
            "CREATE TABLE IF NOT EXISTS `browse_history` (" +
                "`postId` TEXT NOT NULL, `accountUid` TEXT NOT NULL, `authorId` TEXT NOT NULL, " +
                "`authorName` TEXT NOT NULL, `excerpt` TEXT NOT NULL, `viewedAtMillis` INTEGER NOT NULL, " +
                "PRIMARY KEY(`postId`, `accountUid`))"
        )
        v4.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_browse_history_accountUid_viewedAtMillis` " +
                "ON `browse_history` (`accountUid`, `viewedAtMillis`)"
        )
        v4.execSQL(
            "INSERT INTO `browse_history` " +
                "(`postId`, `accountUid`, `authorId`, `authorName`, `excerpt`, `viewedAtMillis`) " +
                "VALUES ('old-post-1', 'u1', 'author-old', '旧博主', '旧摘要', 4000)"
        )
        v4.version = 4
        v4.close()

        val migrated = Room.databaseBuilder(context, RippoDatabase::class.java, dbName)
            .addMigrations(RippoDatabase.MIGRATION_4_5)
            .allowMainThreadQueries()
            .build()
        try {
            // 旧数据原样保留，新列默认空串。
            val oldRow = migrated.browseHistoryDao().observeByAccount("u1").first().single()
            assertEquals("old-post-1", oldRow.postId)
            assertEquals("author-old", oldRow.authorId)
            assertEquals("旧博主", oldRow.authorName)
            assertEquals("旧摘要", oldRow.excerpt)
            assertEquals(4000L, oldRow.viewedAtMillis)
            assertEquals("", oldRow.avatarUrl)

            // 迁移后的列约束与默认值必须与实体声明一致（Room 打开时已做 schema 校验）。
            var foundColumn = false
            migrated.openHelper.readableDatabase
                .query("PRAGMA table_info(`browse_history`)")
                .use { cursor ->
                    val nameIdx = cursor.getColumnIndex("name")
                    val notNullIdx = cursor.getColumnIndex("notnull")
                    val defaultIdx = cursor.getColumnIndex("dflt_value")
                    while (cursor.moveToNext()) {
                        if (cursor.getString(nameIdx) == "avatarUrl") {
                            foundColumn = true
                            assertEquals(1, cursor.getInt(notNullIdx))
                            assertEquals("''", cursor.getString(defaultIdx))
                        }
                    }
                }
            assertTrue("browse_history 迁移后必须包含 avatarUrl 列", foundColumn)

            // 迁移是非破坏性的：其它表数据仍在。
            assertEquals(
                1,
                migrated.filterRuleDao().getByType(FilterRuleType.KEYWORD).size
            )

            // 新写入可持久化头像；旧行仍为空串；领域投影还原到 RippoUser.avatarUrl。
            val store = RoomBrowseHistoryStore(migrated.browseHistoryDao())
            store.record(
                post = samplePost("new-post", "author-new", "新博主", avatarUrl, "新摘要"),
                accountUid = "u1",
                viewedAtMillis = 5000L,
            )
            val rows = migrated.browseHistoryDao().observeByAccount("u1").first()
            assertEquals(listOf("new-post", "old-post-1"), rows.map { it.postId })
            assertEquals(avatarUrl, rows.first { it.postId == "new-post" }.avatarUrl)
            assertEquals("", rows.first { it.postId == "old-post-1" }.avatarUrl)

            val entries = store.observe("u1").first()
            assertEquals(
                avatarUrl,
                entries.first { it.post.id == "new-post" }.post.author.avatarUrl
            )
            assertEquals(
                "",
                entries.first { it.post.id == "old-post-1" }.post.author.avatarUrl
            )
        } finally {
            migrated.close()
            removeDatabaseFiles(context, dbName)
        }
    }

    @Test
    fun browseHistoryStoreProjectsAuthorAvatarThroughSearchAndAggregation() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
        try {
            val store = RoomBrowseHistoryStore(db.browseHistoryDao())
            store.record(
                post = samplePost("post-avatar", "author-avatar", "头像博主", avatarUrl, "带头像的浏览历史"),
                accountUid = "account-1",
                viewedAtMillis = 10_000L,
            )
            store.record(
                post = samplePost("post-legacy", "author-legacy", "无头像用户", "", "旧记录没有头像"),
                accountUid = "account-1",
                viewedAtMillis = 9_000L,
            )

            val entries = store.observe("account-1").first()
            assertEquals(2, entries.size)
            assertEquals(avatarUrl, entries.first { it.post.id == "post-avatar" }.post.author.avatarUrl)
            assertEquals("", entries.first { it.post.id == "post-legacy" }.post.author.avatarUrl)

            // 搜索路径同样带回头像。
            assertEquals(
                avatarUrl,
                store.search("account-1", "带头像").single().post.author.avatarUrl
            )

            val visited = aggregateVisitedProfilesFromHistory(entries)
            assertEquals(listOf("author-avatar", "author-legacy"), visited.map { it.uid })
            assertEquals(avatarUrl, visited.first().avatarUrl)
            assertEquals("", visited.last().avatarUrl)
        } finally {
            db.close()
        }
    }

    @Test
    fun visitorRecordScreenRendersRealAvatarFromHistoryProjection() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
        val visited = runBlocking {
            val store = RoomBrowseHistoryStore(db.browseHistoryDao())
            store.record(
                post = samplePost("post-avatar", "author-avatar", "头像博主", avatarUrl, "带头像的浏览历史"),
                accountUid = "account-1",
                viewedAtMillis = 10_000L,
            )
            store.record(
                post = samplePost("post-legacy", "author-legacy", "无头像用户", "", "旧记录没有头像"),
                accountUid = "account-1",
                viewedAtMillis = 9_000L,
            )
            aggregateVisitedProfilesFromHistory(store.observe("account-1").first())
        }
        try {
            assertEquals(2, visited.size)
            assertEquals(avatarUrl, visited.first().avatarUrl)

            // 离线内存缓存预置头像，避免测试联网；命中缓存时头像图直接代替首字兜底。
            installCacheOnlyLoader(avatarUrl)

            composeRule.setContent {
                RippoTheme {
                    VisitorRecordScreen(
                        visitedProfiles = visited,
                        callbacks = VisitorRecordCallbacks(),
                    )
                }
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("visitor_item_author-avatar").assertIsDisplayed()
            composeRule.onNodeWithTag("visitor_item_author-legacy").assertIsDisplayed()

            // 有头像的行渲染 Image 节点（contentDescription = 昵称），且不再出现首字兜底。
            composeRule.onNodeWithContentDescription("头像博主", useUnmergedTree = true)
                .assertExists()
            composeRule.onNodeWithText("头", useUnmergedTree = true).assertDoesNotExist()

            // 旧记录没有头像，仍诚实显示首字兜底（“无”）。
            composeRule.onNodeWithTag("rippo_avatar_fallback_text", useUnmergedTree = true)
                .assertExists()
                .assertTextEquals("无")
        } finally {
            db.close()
        }
    }

    private fun samplePost(
        id: String,
        authorId: String,
        authorName: String,
        authorAvatarUrl: String,
        text: String,
    ): RippoPost {
        return RippoPost(
            id = id,
            author = RippoUser(
                id = authorId,
                screenName = authorName,
                avatarUrl = authorAvatarUrl,
            ),
            text = text,
            createdAt = "2026-12-30",
        )
    }

    private fun installCacheOnlyLoader(cacheUrl: String) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val memoryCache = MemoryCache.Builder()
            .maxSizePercent(context, 0.25)
            .strongReferencesEnabled(true)
            .build()
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        memoryCache.set(
            MemoryCache.Key(cacheUrl),
            MemoryCache.Value(bitmap.asImage()),
        )
        val loader = ImageLoader.Builder(context)
            .components(ComponentRegistry())
            .memoryCache(memoryCache)
            .build()
        SingletonImageLoader.setUnsafe(loader)
    }

    private fun removeDatabaseFiles(context: Context, dbName: String) {
        val dbFile = context.getDatabasePath(dbName)
        listOf(
            dbFile,
            File(dbFile.path + "-wal"),
            File(dbFile.path + "-shm"),
            File(dbFile.path + "-journal"),
        ).forEach { it.delete() }
    }
}
