package com.example.data

import com.example.core.BrowserSettings
import com.example.core.BrowserTab
import com.example.core.HomepageConfig
import com.example.core.HomepageDefaults
import com.example.privacy.adblock.AdBlockConfig
import com.example.privacy.adblock.FilterListCatalog
import com.example.privacy.adblock.PrivacyStatsSnapshot
import com.example.privacy.dns.DnsConfig
import com.example.downloads.storage.DownloadStorageConfig
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

class GrowzerRepository(
    private val db: GrowzerDatabase,
    private val settingsStore: SettingsStore
) {
    val bookmarks: Flow<List<BookmarkEntity>> = db.bookmarkDao().observeAll()
    val history: Flow<List<HistoryEntity>> = db.historyDao().observeAll()
    val downloads: Flow<List<DownloadEntity>> = db.downloadDao().observeAll()
    val savedPages: Flow<List<SavedPageEntity>> = db.savedPageDao().observeAll()
    val menuConfigs: Flow<List<MenuConfigEntity>> = db.menuConfigDao().observeAll()
    val sitePolicies: Flow<List<SitePolicyEntity>> = db.sitePolicyDao().observeAll()
    val adBlockRules: Flow<List<AdBlockRuleEntity>> = db.adBlockRuleDao().observeAll()
    val shortcuts: Flow<List<HomepageShortcutEntity>> = db.homepageShortcutDao().observeAll()
    val markedAds: Flow<List<MarkedAdEntity>> = db.markedAdDao().observeAll()
    val filterSubscriptions: Flow<List<FilterSubscriptionEntity>> = db.filterSubscriptionDao().observeAll()
    val whitelistedDomains: Flow<List<WhitelistedDomainEntity>> = db.whitelistedDomainDao().observeAll()
    val settings: Flow<BrowserSettings> = settingsStore.settingsFlow
    val homepageConfig: Flow<HomepageConfig> = settingsStore.homepageConfigFlow
    val dnsConfig: Flow<DnsConfig> = settingsStore.dnsConfigFlow
    val adBlockConfig: Flow<AdBlockConfig> = settingsStore.adBlockConfigFlow
    val downloadStorageConfig: Flow<DownloadStorageConfig> = settingsStore.downloadStorageConfigFlow

    suspend fun seedDefaultBookmarksIfEmpty() {
        if (db.bookmarkDao().count() == 0) {
            db.bookmarkDao().upsertAll(
                listOf(
                    BookmarkEntity(title = "Wikipedia", url = "https://www.wikipedia.org", folder = "Knowledge"),
                    BookmarkEntity(title = "DuckDuckGo", url = "https://duckduckgo.com", folder = "Search"),
                    BookmarkEntity(title = "MDN Web Docs", url = "https://developer.mozilla.org", folder = "Dev"),
                    BookmarkEntity(title = "GitHub", url = "https://github.com", folder = "Dev"),
                    BookmarkEntity(title = "Rust Lang", url = "https://www.rust-lang.org", folder = "Dev"),
                    BookmarkEntity(title = "Hacker News", url = "https://news.ycombinator.com", folder = "Reading")
                )
            )
        }
    }

    suspend fun addOrUpdateBookmark(bookmark: BookmarkEntity) = db.bookmarkDao().upsert(bookmark)
    suspend fun updateBookmark(bookmark: BookmarkEntity) = db.bookmarkDao().update(bookmark)
    suspend fun deleteBookmarkById(id: Long) = db.bookmarkDao().deleteById(id)
    suspend fun deleteBookmarkByUrl(url: String) = db.bookmarkDao().deleteByUrl(url)

    suspend fun exportBookmarksJson(bookmarks: List<BookmarkEntity>): String {
        val array = JSONArray()
        bookmarks.forEach { b ->
            array.put(
                JSONObject().apply {
                    put("title", b.title)
                    put("url", b.url)
                    put("folder", b.folder)
                    put("createdAt", b.createdAt)
                }
            )
        }
        return JSONObject().apply {
            put("browser", "Growzer")
            put("version", 1)
            put("bookmarks", array)
        }.toString(2)
    }

    suspend fun importBookmarksJson(json: String): Int {
        val root = JSONObject(json)
        val arr = root.getJSONArray("bookmarks")
        val list = mutableListOf<BookmarkEntity>()
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val url = item.optString("url").trim()
            val title = item.optString("title").ifBlank { url }
            val folder = item.optString("folder").ifBlank { "Imported" }
            if (url.startsWith("http://") || url.startsWith("https://")) {
                list.add(BookmarkEntity(title = title, url = url, folder = folder))
            }
        }
        if (list.isNotEmpty()) db.bookmarkDao().upsertAll(list)
        return list.size
    }

    suspend fun recordHistory(title: String, url: String) {
        if (url.isBlank() || url.startsWith("growzer://") || url == "about:blank") return
        db.historyDao().insert(
            HistoryEntity(
                title = title.ifBlank { url },
                url = url,
                visitedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteHistoryItem(id: Long) = db.historyDao().deleteById(id)
    suspend fun clearHistory() = db.historyDao().clearAll()

    suspend fun loadSavedTabs(): List<SavedTabEntity> = db.savedTabDao().getAll()

    suspend fun saveNonPrivateTabs(tabs: List<BrowserTab>, activeTabId: String) {
        val regularTabs = tabs.filter { !it.isPrivate }
        val entities = regularTabs.mapIndexed { idx, tab ->
            SavedTabEntity(
                id = tab.id,
                url = tab.url,
                title = tab.title,
                isDesktopMode = tab.isDesktopMode,
                showImages = tab.showImages,
                zoomPercent = tab.zoomPercent,
                sortOrder = idx,
                isActive = tab.id == activeTabId,
                updatedAt = tab.updatedAt
            )
        }
        db.savedTabDao().replaceAll(entities)
    }

    suspend fun upsertDownload(download: DownloadEntity) = db.downloadDao().upsert(download)
    suspend fun updateDownloadProgress(id: String, status: String, bytes: Long, total: Long, error: String? = null) =
        db.downloadDao().updateProgress(id, status, bytes, total, error)
    suspend fun updateDownloadLocation(
        id: String,
        fileName: String,
        localPath: String,
        category: String,
        storageMode: String,
        displayPath: String?
    ) = db.downloadDao().updateLocation(id, fileName, localPath, category, storageMode, displayPath)
    suspend fun deleteDownload(id: String) = db.downloadDao().deleteById(id)
    suspend fun clearFinishedDownloads() = db.downloadDao().clearFinished()

    fun observeAllDownloadSegments(): Flow<List<DownloadSegmentEntity>> =
        db.downloadSegmentDao().observeAllSegments()
    suspend fun getDownloadTaskMeta(downloadId: String): DownloadTaskMetaEntity? =
        db.downloadSegmentDao().getTaskMeta(downloadId)
    suspend fun getUnfinishedDownloadTasks(): List<DownloadTaskMetaEntity> =
        db.downloadSegmentDao().getUnfinishedTaskMetas()
    suspend fun getDownloadSegments(downloadId: String): List<DownloadSegmentEntity> =
        db.downloadSegmentDao().getSegments(downloadId)
    suspend fun checkpointDownloadTaskAndSegments(
        meta: DownloadTaskMetaEntity,
        segments: List<DownloadSegmentEntity>
    ) = db.downloadSegmentDao().checkpointTaskAndSegments(meta, segments)
    suspend fun deleteDownloadMetadata(downloadId: String) =
        db.downloadSegmentDao().deleteDownloadMetadata(downloadId)

    suspend fun saveMenuConfigs(items: List<MenuConfigEntity>) = db.menuConfigDao().upsertAll(items)
    suspend fun resetMenuConfigs() = db.menuConfigDao().clearAll()

    suspend fun upsertSitePolicy(policy: SitePolicyEntity) = db.sitePolicyDao().upsert(policy)
    suspend fun deleteSitePolicy(host: String) = db.sitePolicyDao().deleteByHost(host)
    suspend fun clearSitePolicies() = db.sitePolicyDao().clearAll()

    suspend fun addAdBlockRule(rule: AdBlockRuleEntity) = db.adBlockRuleDao().insert(rule)
    suspend fun setAdBlockRuleEnabled(id: Long, enabled: Boolean) = db.adBlockRuleDao().setEnabled(id, enabled)
    suspend fun deleteAdBlockRule(id: Long) = db.adBlockRuleDao().deleteById(id)
    suspend fun clearAdBlockRules() = db.adBlockRuleDao().clearAll()

    suspend fun addSavedPage(page: SavedPageEntity) = db.savedPageDao().insert(page)
    suspend fun deleteSavedPage(id: Long) = db.savedPageDao().deleteById(id)

    suspend fun seedDefaultShortcutsIfEmpty() {
        if (db.homepageShortcutDao().count() == 0) {
            db.homepageShortcutDao().upsertAll(HomepageDefaults.defaultShortcuts())
        }
    }

    suspend fun upsertShortcut(shortcut: HomepageShortcutEntity) = db.homepageShortcutDao().upsert(shortcut)
    suspend fun updateShortcutsOrder(shortcuts: List<HomepageShortcutEntity>) = db.homepageShortcutDao().updateAll(shortcuts)
    suspend fun deleteShortcut(id: Long) = db.homepageShortcutDao().deleteById(id)
    suspend fun resetShortcutsToDefault() {
        db.homepageShortcutDao().clearAll()
        db.homepageShortcutDao().upsertAll(HomepageDefaults.defaultShortcuts())
    }

    suspend fun upsertMarkedAd(ad: MarkedAdEntity) = db.markedAdDao().upsert(ad)
    suspend fun deleteMarkedAdById(id: Long) = db.markedAdDao().deleteById(id)
    suspend fun deleteMarkedAdByUrl(url: String) = db.markedAdDao().deleteByUrl(url)
    suspend fun clearMarkedAds() = db.markedAdDao().clearAll()

    suspend fun updateSettings(transform: (BrowserSettings) -> BrowserSettings) = settingsStore.update(transform)
    suspend fun updateHomepageConfig(transform: (HomepageConfig) -> HomepageConfig) =
        settingsStore.updateHomepageConfig(transform)
    suspend fun updateDnsConfig(transform: (DnsConfig) -> DnsConfig) = settingsStore.updateDnsConfig(transform)
    suspend fun updateAdBlockConfig(transform: (AdBlockConfig) -> AdBlockConfig) =
        settingsStore.updateAdBlockConfig(transform)
    suspend fun updateDownloadStorageConfig(transform: (DownloadStorageConfig) -> DownloadStorageConfig) =
        settingsStore.updateDownloadStorageConfig(transform)

    suspend fun seedBuiltInFilterListsIfEmpty() {
        if (db.filterSubscriptionDao().builtInCount() == 0) {
            db.filterSubscriptionDao().upsertAll(
                FilterListCatalog.builtInSubscriptions.map { preset ->
                    FilterSubscriptionEntity(
                        id = preset.id,
                        name = preset.name,
                        url = preset.url,
                        category = preset.category.id,
                        description = preset.description,
                        enabled = preset.defaultEnabled,
                        isBuiltIn = true
                    )
                }
            )
        }
    }

    suspend fun upsertFilterSubscription(sub: FilterSubscriptionEntity) = db.filterSubscriptionDao().upsert(sub)
    suspend fun setFilterSubscriptionEnabled(id: String, enabled: Boolean) = db.filterSubscriptionDao().setEnabled(id, enabled)
    suspend fun deleteFilterSubscription(id: String) = db.filterSubscriptionDao().deleteById(id)
    suspend fun deleteCustomFilterSubscriptions() = db.filterSubscriptionDao().deleteCustom()

    suspend fun upsertWhitelistedDomain(domain: String, isTemporary: Boolean, note: String = "") {
        val clean = domain.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').removePrefix("www.")
        if (clean.isBlank()) return
        db.whitelistedDomainDao().upsert(WhitelistedDomainEntity(domain = clean, isTemporary = isTemporary, note = note))
    }

    suspend fun removeWhitelistedDomain(domain: String) = db.whitelistedDomainDao().deleteByDomain(domain.lowercase().removePrefix("www."))
    suspend fun clearTemporaryWhitelist() = db.whitelistedDomainDao().clearTemporary()
    suspend fun clearAllWhitelist() = db.whitelistedDomainDao().clearAll()

    suspend fun loadPrivacyStats(): PrivacyStatsSnapshot {
        val row = db.privacyStatsDao().get() ?: return PrivacyStatsSnapshot()
        return PrivacyStatsSnapshot(
            totalBlocked = row.totalBlocked,
            adsBlocked = row.adsBlocked,
            trackersBlocked = row.trackersBlocked,
            analyticsBlocked = row.analyticsBlocked,
            maliciousBlocked = row.maliciousBlocked,
            socialBlocked = row.socialBlocked,
            annoyancesBlocked = row.annoyancesBlocked,
            cookieNoticesBlocked = row.cookieNoticesBlocked
        )
    }

    suspend fun savePrivacyStats(snapshot: PrivacyStatsSnapshot) {
        db.privacyStatsDao().upsert(
            PrivacyStatsEntity(
                id = 1,
                totalBlocked = snapshot.totalBlocked,
                adsBlocked = snapshot.adsBlocked,
                trackersBlocked = snapshot.trackersBlocked,
                analyticsBlocked = snapshot.analyticsBlocked,
                maliciousBlocked = snapshot.maliciousBlocked,
                socialBlocked = snapshot.socialBlocked,
                annoyancesBlocked = snapshot.annoyancesBlocked,
                cookieNoticesBlocked = snapshot.cookieNoticesBlocked,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearPrivacyStats() = db.privacyStatsDao().clear()
}
