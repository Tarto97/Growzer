package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        BookmarkEntity::class,
        HistoryEntity::class,
        SavedTabEntity::class,
        DownloadEntity::class,
        MenuConfigEntity::class,
        SitePolicyEntity::class,
        AdBlockRuleEntity::class,
        SavedPageEntity::class
    ],
    version = 1,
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

    companion object {
        @Volatile
        private var instance: GrowzerDatabase? = null

        fun getInstance(context: Context): GrowzerDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    GrowzerDatabase::class.java,
                    "growzer_browser.db"
                ).build().also { instance = it }
            }
        }
    }
}
