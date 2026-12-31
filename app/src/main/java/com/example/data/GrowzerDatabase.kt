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
        PrivacyStatsEntity::class,
        DownloadTaskMetaEntity::class,
        DownloadSegmentEntity::class
    ],
    version = 5,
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
    abstract fun downloadSegmentDao(): DownloadSegmentDao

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

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_tasks` (
                        `downloadId` TEXT NOT NULL PRIMARY KEY,
                        `originalUrl` TEXT NOT NULL,
                        `finalUrl` TEXT NOT NULL,
                        `destinationPath` TEXT NOT NULL,
                        `tempFilePath` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `totalBytes` INTEGER NOT NULL,
                        `supportsRanges` INTEGER NOT NULL,
                        `etag` TEXT,
                        `lastModified` TEXT,
                        `expectedChecksum` TEXT,
                        `expectedChecksumAlgorithm` TEXT,
                        `preferredConnections` INTEGER NOT NULL,
                        `activeConnections` INTEGER NOT NULL,
                        `userAgent` TEXT,
                        `cookieHeader` TEXT,
                        `referer` TEXT,
                        `authHeader` TEXT,
                        `engineState` TEXT NOT NULL,
                        `verificationStatus` TEXT NOT NULL,
                        `bytesCommitted` INTEGER NOT NULL,
                        `lastCheckpointAt` INTEGER NOT NULL,
                        `errorMessage` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_segments` (
                        `segmentId` TEXT NOT NULL PRIMARY KEY,
                        `downloadId` TEXT NOT NULL,
                        `startOffset` INTEGER NOT NULL,
                        `endOffset` INTEGER NOT NULL,
                        `committedBytes` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `lastError` TEXT,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_download_segments_downloadId` ON `download_segments` (`downloadId`)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `downloads` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'other'")
                db.execSQL("ALTER TABLE `downloads` ADD COLUMN `storageMode` TEXT NOT NULL DEFAULT 'APP_INTERNAL'")
                db.execSQL("ALTER TABLE `downloads` ADD COLUMN `displayPath` TEXT")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'other'")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `storageMode` TEXT NOT NULL DEFAULT 'growzer_default'")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `targetTreeUri` TEXT")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `publishError` TEXT")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `isPendingPublish` INTEGER NOT NULL DEFAULT 0")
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
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
