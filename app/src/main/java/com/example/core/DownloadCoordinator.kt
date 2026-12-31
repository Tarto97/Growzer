package com.example.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import androidx.core.content.FileProvider
import com.example.data.DownloadEntity
import com.example.data.GrowzerRepository
import com.example.downloads.AdvancedDownloadEngine
import com.example.downloads.DownloadEngineConfig
import com.example.downloads.DownloadForegroundService
import com.example.downloads.DownloadLiveSnapshot
import com.example.downloads.DownloadRequestOptions
import com.example.downloads.RoomDownloadPersistence
import com.example.downloads.storage.DownloadStorageConfig
import com.example.downloads.storage.DownloadStorageManager
import com.example.downloads.storage.MigrationSummary
import com.example.downloads.storage.StorageDestinationInfo
import com.example.privacy.dns.PrivateDnsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Facade bridging Growzer's existing ViewModel download API to the IDM-inspired
 * [AdvancedDownloadEngine] and modular [DownloadStorageManager]. Stages temporary
 * `.growzerpart` files privately, publishes verified downloads to categorized public/SAF
 * folders, and routes all DNS through [PrivateDnsManager].
 */
class DownloadCoordinator(
    private val context: Context,
    private val repository: GrowzerRepository,
    private val scope: CoroutineScope,
    dnsManager: PrivateDnsManager
) {
    private val client: OkHttpClient = dnsManager.controlledHttpClient.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addNetworkInterceptor { chain ->
            val req = chain.request()
            val originHost = req.tag(String::class.java)
            val cleaned = if (!originHost.isNullOrBlank() &&
                !req.url.host.equals(originHost, ignoreCase = true) &&
                req.header("Cookie") != null
            ) {
                req.newBuilder().removeHeader("Cookie").build()
            } else {
                req
            }
            chain.proceed(cleaned)
        }
        .build()

    private val persistence = RoomDownloadPersistence(repository)

    val storageManager = DownloadStorageManager(context)

    val engine: AdvancedDownloadEngine = AdvancedDownloadEngine(
        downloadDirProvider = { storageManager.stagingDir() },
        persistence = persistence,
        scope = scope,
        clientProvider = { client },
        config = DownloadEngineConfig(),
        onActiveStateChanged = { count, label, pct ->
            DownloadForegroundService.updateStatus(context, count, label, pct)
        },
        filePublisher = { tempFile, fileName, mimeType, contentDisposition, sourceUrl, expectedSize ->
            storageManager.publishCompletedDownload(
                sourceTempFile = tempFile,
                fileName = fileName,
                mimeType = mimeType,
                contentDisposition = contentDisposition,
                sourceUrl = sourceUrl,
                expectedSizeBytes = expectedSize
            )
        },
        publishedFileDeleter = { uriOrPath ->
            storageManager.deleteStoredFile(uriOrPath)
        }
    )

    val liveSnapshots: StateFlow<Map<String, DownloadLiveSnapshot>> = engine.liveSnapshots

    var preferredConnections: Int
        get() = engine.defaultMaxConnections
        set(value) {
            engine.defaultMaxConnections = value.coerceIn(1, DownloadEngineConfig.MAX_CONNECTIONS)
        }

    fun applyStorageConfig(config: DownloadStorageConfig) {
        storageManager.updateConfig(config)
    }

    suspend fun inspectStorage(downloads: List<DownloadEntity>): StorageDestinationInfo =
        storageManager.inspectDestination(downloads)

    fun openDownloadDirectory(): Boolean = storageManager.openDownloadDirectory()

    fun takePersistableTreePermission(treeUri: Uri): Boolean =
        storageManager.takePersistableTreePermission(treeUri)

    fun formatTreeLabel(treeUri: Uri): String = storageManager.formatTreeLabel(treeUri)

    suspend fun migrateCompletedDownloads(downloads: List<DownloadEntity>): MigrationSummary {
        return storageManager.migrateCompletedDownloads(downloads) { entity, result ->
            val existingMeta = repository.getDownloadTaskMeta(entity.id)
            if (existingMeta != null) {
                val segs = persistence.getSegments(entity.id)
                persistence.checkpoint(
                    existingMeta.copy(
                        destinationPath = result.finalUri,
                        fileName = result.fileName,
                        category = result.category.id,
                        storageMode = result.storageMode.id,
                        isPendingPublish = false,
                        publishError = null,
                        updatedAt = System.currentTimeMillis()
                    ),
                    segs
                )
            }
            repository.updateDownloadLocation(
                id = entity.id,
                fileName = result.fileName,
                localPath = result.finalUri,
                category = result.category.id,
                storageMode = result.storageMode.id,
                displayPath = result.displayPath
            )
            true
        }
    }

    fun restoreUnfinished() {
        scope.launch(Dispatchers.IO) {
            runCatching { engine.restoreUnfinishedDownloads() }
        }
    }

    fun startDownload(
        url: String,
        contentDisposition: String? = null,
        mimeType: String? = null,
        userAgent: String? = null,
        referer: String? = null,
        onNotify: (String) -> Unit
    ) {
        val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        val options = DownloadRequestOptions(
            url = url,
            contentDisposition = contentDisposition,
            mimeType = mimeType,
            userAgent = userAgent,
            cookieHeader = cookies,
            referer = referer,
            preferredConnections = engine.defaultMaxConnections
        )
        engine.startDownload(options = options, onNotify = onNotify)
    }

    fun pauseDownload(id: String) = engine.pauseDownload(id)

    fun resumeDownload(entity: DownloadEntity, userAgent: String? = null) =
        engine.resumeDownload(entity, userAgentOverride = userAgent)

    fun retryDownload(entity: DownloadEntity, userAgent: String? = null) =
        engine.retryDownload(entity, userAgentOverride = userAgent)

    fun cancelDownload(entity: DownloadEntity) = engine.cancelDownload(entity)

    fun removeFromHistory(entity: DownloadEntity, deleteFile: Boolean = true) {
        scope.launch(Dispatchers.IO) {
            engine.removeFromHistory(entity, deleteFileOnDisk = deleteFile)
        }
    }

    fun openDownload(entity: DownloadEntity): Boolean {
        return try {
            val uri = resolveViewableUri(entity.localPath) ?: return false
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, entity.mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun shareDownload(entity: DownloadEntity): Boolean {
        return try {
            val uri = resolveViewableUri(entity.localPath) ?: return false
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = entity.mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share ${entity.fileName}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveViewableUri(localPath: String): Uri? {
        if (localPath.isBlank()) return null
        if (localPath.startsWith("content://", ignoreCase = true)) {
            return runCatching { Uri.parse(localPath) }.getOrNull()
        }
        val file = File(localPath)
        if (!file.exists()) return null
        return runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
        }.getOrNull()
    }
}
