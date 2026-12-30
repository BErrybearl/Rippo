package dev.rippo.app.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Rippo local Room database storing filter rules, read-later items, browse history,
 * compose drafts, and multi-account metadata (encrypted token references only).
 */
@Database(
    entities = [
        FilterRuleEntity::class,
        ReadLaterEntity::class,
        BrowseHistoryEntity::class,
        DraftEntity::class,
        AccountEntity::class
    ],
    version = 5,
    exportSchema = true
)
@TypeConverters(RippoTypeConverters::class)
abstract class RippoDatabase : RoomDatabase() {

    abstract fun filterRuleDao(): FilterRuleDao
    abstract fun readLaterDao(): ReadLaterDao
    abstract fun browseHistoryDao(): BrowseHistoryDao
    abstract fun draftDao(): DraftDao
    abstract fun accountDao(): AccountDao

    companion object {
        const val DATABASE_NAME = "rippo_local.db"

        /** v1 -> v2 (#194 NB1): persisted verified follow/follower counts on accounts. */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN followCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE accounts ADD COLUMN followerCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v2 -> v3: rebuild `accounts` so followCount/followerCount carry an explicit
         * `DEFAULT 0` (matching @ColumnInfo). v2 databases created before that annotation
         * have no column default, which fails Room's schema validation on upgrade.
         * All existing rows and the other tables are preserved.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `accounts_migrated` (" +
                        "`uid` TEXT NOT NULL, " +
                        "`screenName` TEXT NOT NULL, " +
                        "`avatarUrl` TEXT NOT NULL, " +
                        "`encryptedTokenRef` TEXT NOT NULL, " +
                        "`isActive` INTEGER NOT NULL, " +
                        "`lastUsedAtMillis` INTEGER NOT NULL, " +
                        "`followCount` INTEGER NOT NULL DEFAULT 0, " +
                        "`followerCount` INTEGER NOT NULL DEFAULT 0, " +
                        "PRIMARY KEY(`uid`))"
                )
                db.execSQL(
                    "INSERT INTO `accounts_migrated` " +
                        "(`uid`, `screenName`, `avatarUrl`, `encryptedTokenRef`, `isActive`, " +
                        "`lastUsedAtMillis`, `followCount`, `followerCount`) " +
                        "SELECT `uid`, `screenName`, `avatarUrl`, `encryptedTokenRef`, `isActive`, " +
                        "`lastUsedAtMillis`, COALESCE(`followCount`, 0), COALESCE(`followerCount`, 0) " +
                        "FROM `accounts`"
                )
                db.execSQL("DROP TABLE `accounts`")
                db.execSQL("ALTER TABLE `accounts_migrated` RENAME TO `accounts`")
            }
        }

        /** v3 -> v4: persist profile weibo/statuses count alongside follow/follower counts. */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN weiboCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v4 -> v5: persist the author avatar URL on browse history so the
         * "我看过谁" visitor list can show real avatars. Purely additive:
         * existing rows keep all their data and default to an empty avatar.
         */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE browse_history ADD COLUMN avatarUrl TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        @Volatile
        private var persistentInstance: RippoDatabase? = null

        fun createPersistent(context: Context): RippoDatabase {
            return persistentInstance ?: synchronized(this) {
                persistentInstance ?: Room.databaseBuilder(
                    context.applicationContext,
                    RippoDatabase::class.java,
                    DATABASE_NAME
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build().also { persistentInstance = it }
            }
        }

        fun createInMemory(
            context: Context,
            allowMainThreadQueries: Boolean = false
        ): RippoDatabase {
            val builder = Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                RippoDatabase::class.java
            )
            if (allowMainThreadQueries) {
                builder.allowMainThreadQueries()
            }
            return builder.build()
        }
    }
}
