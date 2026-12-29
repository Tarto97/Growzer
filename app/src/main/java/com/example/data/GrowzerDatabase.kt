package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookmarkEntity::class,
        HistoryEntity::class,
        SavedTabEntity::class,
        DownloadEntity::class,
        MenuConfigEntity::class,
        SitePolicyEntity::class,
        AdBlockRuleEntity::class,
        SavedPageEntity::class,
        HomepageShortcutEntity::class,
        MarkedAdEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class GrowzerDatabase : RoomDatabase() {
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun historyDao(): HistoryDao
    abstract fun savedTabDao(): SavedTabDao
    abstract fun downloadDao(): DownloadDao
    abstract fun menuConfigDao(): MenuConfigDao
    abstract fun sitePolicyDao(): SitePolicyDao
    abstract fun adBlockRuleDao(): AdBlockRuleDao
    abstract fun savedPageDao(): SavedPageDao
    abstract fun homepageShortcutDao(): HomepageShortcutDao
    abstract fun markedAdDao(): MarkedAdDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `homepage_shortcuts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `customIconText` TEXT,
                        `customColorHex` TEXT,
                        `faviconUrl` TEXT,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_homepage_shortcuts_sortOrder` ON `homepage_shortcuts` (`sortOrder`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `marked_ads` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `url` TEXT NOT NULL,
                        `domain` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `elementType` TEXT NOT NULL,
                        `markedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_marked_ads_url` ON `marked_ads` (`url`)"
                )
            }
        }

        @Volatile
        private var instance: GrowzerDatabase? = null

        fun getInstance(context: Context): GrowzerDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    GrowzerDatabase::class.java,
                    "growzer_browser.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
