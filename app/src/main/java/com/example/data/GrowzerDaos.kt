package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(bookmark: BookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(bookmarks: List<BookmarkEntity>)

    @Update
    suspend fun update(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Query("SELECT COUNT(*) FROM bookmarks")
    suspend fun count(): Int
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT 500")
    fun observeAll(): Flow<List<HistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: HistoryEntity)

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM history")
    suspend fun clearAll()
}

@Dao
interface SavedTabDao {
    @Query("SELECT * FROM saved_tabs ORDER BY sortOrder ASC")
    suspend fun getAll(): List<SavedTabEntity>

    @Query("DELETE FROM saved_tabs")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tabs: List<SavedTabEntity>)

    @Transaction
    suspend fun replaceAll(tabs: List<SavedTabEntity>) {
        clearAll()
        if (tabs.isNotEmpty()) {
            upsertAll(tabs)
        }
    }
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(download: DownloadEntity)

    @Query("UPDATE downloads SET status = :status, bytesDownloaded = :bytes, totalBytes = :total, errorMessage = :error WHERE id = :id")
    suspend fun updateProgress(id: String, status: String, bytes: Long, total: Long, error: String?)

    @Query(
        "UPDATE downloads SET fileName = :fileName, localPath = :localPath, category = :category, storageMode = :storageMode, displayPath = :displayPath, errorMessage = NULL WHERE id = :id"
    )
    suspend fun updateLocation(
        id: String,
        fileName: String,
        localPath: String,
        category: String,
        storageMode: String,
        displayPath: String?
    )

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM downloads WHERE status IN ('COMPLETED', 'CANCELLED', 'FAILED')")
    suspend fun clearFinished()
}

@Dao
interface DownloadSegmentDao {
    @Query("SELECT * FROM download_tasks WHERE downloadId = :downloadId LIMIT 1")
    suspend fun getTaskMeta(downloadId: String): DownloadTaskMetaEntity?

    @Query("SELECT * FROM download_tasks ORDER BY createdAt DESC")
    suspend fun getAllTaskMetas(): List<DownloadTaskMetaEntity>

    @Query("SELECT * FROM download_tasks WHERE engineState NOT IN ('COMPLETED', 'CANCELLED') ORDER BY createdAt DESC")
    suspend fun getUnfinishedTaskMetas(): List<DownloadTaskMetaEntity>

    @Query("SELECT * FROM download_segments WHERE downloadId = :downloadId ORDER BY startOffset ASC")
    fun observeSegments(downloadId: String): Flow<List<DownloadSegmentEntity>>

    @Query("SELECT * FROM download_segments ORDER BY downloadId ASC, startOffset ASC")
    fun observeAllSegments(): Flow<List<DownloadSegmentEntity>>

    @Query("SELECT * FROM download_segments WHERE downloadId = :downloadId ORDER BY startOffset ASC")
    suspend fun getSegments(downloadId: String): List<DownloadSegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTaskMeta(meta: DownloadTaskMetaEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSegments(segments: List<DownloadSegmentEntity>)

    @Query("DELETE FROM download_segments WHERE downloadId = :downloadId")
    suspend fun deleteSegmentsForDownload(downloadId: String)

    @Query("DELETE FROM download_tasks WHERE downloadId = :downloadId")
    suspend fun deleteTaskMeta(downloadId: String)

    @Transaction
    suspend fun checkpointTaskAndSegments(
        meta: DownloadTaskMetaEntity,
        segments: List<DownloadSegmentEntity>
    ) {
        upsertTaskMeta(meta)
        deleteSegmentsForDownload(meta.downloadId)
        if (segments.isNotEmpty()) {
            upsertSegments(segments)
        }
    }

    @Transaction
    suspend fun deleteDownloadMetadata(downloadId: String) {
        deleteSegmentsForDownload(downloadId)
        deleteTaskMeta(downloadId)
    }
}

@Dao
interface MenuConfigDao {
    @Query("SELECT * FROM menu_config ORDER BY pageIndex ASC, positionIndex ASC")
    fun observeAll(): Flow<List<MenuConfigEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MenuConfigEntity>)

    @Query("DELETE FROM menu_config")
    suspend fun clearAll()
}

@Dao
interface SitePolicyDao {
    @Query("SELECT * FROM site_policies ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<SitePolicyEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(policy: SitePolicyEntity)

    @Query("DELETE FROM site_policies WHERE host = :host")
    suspend fun deleteByHost(host: String)

    @Query("DELETE FROM site_policies")
    suspend fun clearAll()
}

@Dao
interface AdBlockRuleDao {
    @Query("SELECT * FROM ad_block_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AdBlockRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: AdBlockRuleEntity)

    @Query("UPDATE ad_block_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM ad_block_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM ad_block_rules")
    suspend fun clearAll()
}

@Dao
interface SavedPageDao {
    @Query("SELECT * FROM saved_pages ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<SavedPageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(page: SavedPageEntity)

    @Query("DELETE FROM saved_pages WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface HomepageShortcutDao {
    @Query("SELECT * FROM homepage_shortcuts ORDER BY sortOrder ASC, createdAt ASC")
    fun observeAll(): Flow<List<HomepageShortcutEntity>>

    @Query("SELECT COUNT(*) FROM homepage_shortcuts")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(shortcut: HomepageShortcutEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(shortcuts: List<HomepageShortcutEntity>)

    @Update
    suspend fun updateAll(shortcuts: List<HomepageShortcutEntity>)

    @Query("DELETE FROM homepage_shortcuts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM homepage_shortcuts")
    suspend fun clearAll()
}

@Dao
interface MarkedAdDao {
    @Query("SELECT * FROM marked_ads ORDER BY markedAt DESC")
    fun observeAll(): Flow<List<MarkedAdEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(ad: MarkedAdEntity)

    @Query("DELETE FROM marked_ads WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM marked_ads WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Query("DELETE FROM marked_ads")
    suspend fun clearAll()
}

@Dao
interface FilterSubscriptionDao {
    @Query("SELECT * FROM filter_subscriptions ORDER BY isBuiltIn DESC, name ASC")
    fun observeAll(): Flow<List<FilterSubscriptionEntity>>

    @Query("SELECT * FROM filter_subscriptions")
    suspend fun getAll(): List<FilterSubscriptionEntity>

    @Query("SELECT COUNT(*) FROM filter_subscriptions WHERE isBuiltIn = 1")
    suspend fun builtInCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: FilterSubscriptionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FilterSubscriptionEntity>)

    @Query("UPDATE filter_subscriptions SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean)

    @Query("DELETE FROM filter_subscriptions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM filter_subscriptions WHERE isBuiltIn = 0")
    suspend fun deleteCustom()
}

@Dao
interface WhitelistedDomainDao {
    @Query("SELECT * FROM whitelisted_domains ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<WhitelistedDomainEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: WhitelistedDomainEntity)

    @Query("DELETE FROM whitelisted_domains WHERE domain = :domain")
    suspend fun deleteByDomain(domain: String)

    @Query("DELETE FROM whitelisted_domains WHERE isTemporary = 1")
    suspend fun clearTemporary()

    @Query("DELETE FROM whitelisted_domains")
    suspend fun clearAll()
}

@Dao
interface PrivacyStatsDao {
    @Query("SELECT * FROM privacy_stats WHERE id = 1")
    suspend fun get(): PrivacyStatsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(stats: PrivacyStatsEntity)

    @Query("DELETE FROM privacy_stats")
    suspend fun clear()
}
