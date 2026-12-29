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
        MarkedAdEntity::class,
        FilterSubscriptionEntity::class,
        WhitelistedDomainEntity::class,
        PrivacyStatsEntity::class
    ],
    version = 3,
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
    abstract fun filterSubscriptionDao(): FilterSubscriptionDao
    abstract fun whitelistedDomainDao(): WhitelistedDomainDao
    abstract fun privacyStatsDao(): PrivacyStatsDao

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

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `filter_subscriptions` (
                        `id` TEXT NOT NULL PRIMARY KEY,
                        `name` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `isBuiltIn` INTEGER NOT NULL,
                        `ruleCount` INTEGER NOT NULL,
                        `duplicateCount` INTEGER NOT NULL,
                        `lastUpdatedAt` INTEGER NOT NULL,
                        `lastStatus` TEXT NOT NULL,
                        `lastError` TEXT,
                        `filePath` TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `whitelisted_domains` (
                        `domain` TEXT NOT NULL PRIMARY KEY,
                        `isTemporary` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `privacy_stats` (
                        `id` INTEGER NOT NULL PRIMARY KEY,
                        `totalBlocked` INTEGER NOT NULL,
                        `adsBlocked` INTEGER NOT NULL,
                        `trackersBlocked` INTEGER NOT NULL,
                        `analyticsBlocked` INTEGER NOT NULL,
                        `maliciousBlocked` INTEGER NOT NULL,
                        `socialBlocked` INTEGER NOT NULL,
                        `annoyancesBlocked` INTEGER NOT NULL,
                        `cookieNoticesBlocked` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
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
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
