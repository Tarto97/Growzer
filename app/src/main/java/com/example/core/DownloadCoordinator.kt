package com.example.core

import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.core.content.FileProvider
import com.example.data.DownloadEntity
import com.example.data.GrowzerRepository
import com.example.privacy.dns.PrivateDnsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Real HTTP/HTTPS file downloader storing files in app-scoped external storage
 * (no broad storage permissions required). Supports progress, pause/resume via
 * HTTP Range header, cancel, and FileProvider opening.
 * Routes all DNS resolution through Growzer's [PrivateDnsManager].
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
        .build()

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val pausedIds = ConcurrentHashMap.newKeySet<String>()

    private fun downloadDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun startDownload(
        url: String,
        contentDisposition: String? = null,
        mimeType: String? = null,
        userAgent: String? = null,
        onNotify: (String) -> Unit
    ) {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            onNotify("Unsupported download scheme")
            return
        }
        val id = UUID.randomUUID().toString()
        val rawName = UrlUtils.extractFileName(url, contentDisposition, mimeType)
        val file = ensureUniqueFile(File(downloadDir(), rawName))
        val entity = DownloadEntity(
            id = id,
            fileName = file.name,
            url = url,
            localPath = file.absolutePath,
            mimeType = mimeType ?: "application/octet-stream",
            bytesDownloaded = 0L,
            totalBytes = -1L,
            status = DownloadEntity.STATUS_QUEUED
        )
        scope.launch(Dispatchers.IO) {
            repository.upsertDownload(entity)
            launchDownloadJob(entity, userAgent, resumeFromBytes = 0L)
        }
        onNotify("Downloading ${file.name}")
    }

    fun pauseDownload(id: String) {
        pausedIds.add(id)
        activeJobs[id]?.cancel()
        scope.launch(Dispatchers.IO) {
            activeJobs.remove(id)
        }
    }

    fun resumeDownload(entity: DownloadEntity, userAgent: String? = null) {
        pausedIds.remove(entity.id)
        val file = File(entity.localPath)
        val existingBytes = if (file.exists()) file.length() else 0L
        launchDownloadJob(entity, userAgent, resumeFromBytes = existingBytes)
    }

    fun cancelDownload(entity: DownloadEntity) {
        pausedIds.remove(entity.id)
        activeJobs.remove(entity.id)?.cancel()
        scope.launch(Dispatchers.IO) {
            File(entity.localPath).delete()
            repository.updateDownloadProgress(
                entity.id,
                DownloadEntity.STATUS_CANCELLED,
                0L,
                entity.totalBytes,
                null
            )
        }
    }

    fun openDownload(entity: DownloadEntity): Boolean {
        val file = File(entity.localPath)
        if (!file.exists()) return false
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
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

    private fun launchDownloadJob(entity: DownloadEntity, userAgent: String?, resumeFromBytes: Long) {
        val job = scope.launch(Dispatchers.IO) {
            var downloaded = resumeFromBytes
            var total = entity.totalBytes
            try {
                val requestBuilder = Request.Builder().url(entity.url)
                if (!userAgent.isNullOrBlank()) requestBuilder.header("User-Agent", userAgent)
                if (resumeFromBytes > 0L) requestBuilder.header("Range", "bytes=$resumeFromBytes-")

                client.newCall(requestBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        repository.updateDownloadProgress(
                            entity.id,
                            DownloadEntity.STATUS_FAILED,
                            downloaded,
                            total,
                            "HTTP ${response.code}"
                        )
                        return@launch
                    }
                    val append = response.code == 206 && resumeFromBytes > 0L
                    if (!append) downloaded = 0L
                    val body = response.body ?: run {
                        repository.updateDownloadProgress(
                            entity.id,
                            DownloadEntity.STATUS_FAILED,
                            downloaded,
                            total,
                            "Empty response body"
                        )
                        return@launch
                    }
                    val contentLength = body.contentLength()
                    total = if (contentLength > 0L) {
                        if (append) downloaded + contentLength else contentLength
                    } else -1L

                    repository.updateProgressSafe(entity.id, DownloadEntity.STATUS_DOWNLOADING, downloaded, total)

                    val file = File(entity.localPath)
                    var lastEmit = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(file, append).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                if (pausedIds.contains(entity.id)) {
                                    repository.updateProgressSafe(entity.id, DownloadEntity.STATUS_PAUSED, downloaded, total)
                                    return@launch
                                }
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmit > 250L) {
                                    lastEmit = now
                                    repository.updateProgressSafe(entity.id, DownloadEntity.STATUS_DOWNLOADING, downloaded, total)
                                }
                            }
                            output.flush()
                        }
                    }
                    repository.updateProgressSafe(entity.id, DownloadEntity.STATUS_COMPLETED, downloaded, if (total < 0L) downloaded else total)
                }
            } catch (_: CancellationException) {
                val status = if (pausedIds.contains(entity.id)) DownloadEntity.STATUS_PAUSED else DownloadEntity.STATUS_CANCELLED
                repository.updateDownloadProgress(entity.id, status, downloaded, total, null)
            } catch (e: Exception) {
                repository.updateDownloadProgress(
                    entity.id,
                    DownloadEntity.STATUS_FAILED,
                    downloaded,
                    total,
                    e.message ?: "Download error"
                )
            } finally {
                activeJobs.remove(entity.id)
            }
        }
        activeJobs[entity.id] = job
    }

    private suspend fun GrowzerRepository.updateProgressSafe(id: String, status: String, bytes: Long, total: Long) {
        updateDownloadProgress(id, status, bytes, total, null)
    }

    private fun ensureUniqueFile(target: File): File {
        if (!target.exists()) return target
        val dot = target.name.lastIndexOf('.')
        val base = if (dot > 0) target.name.substring(0, dot) else target.name
        val ext = if (dot > 0) target.name.substring(dot) else ""
        var counter = 1
        while (true) {
            val candidate = File(target.parentFile, "${base}_$counter$ext")
            if (!candidate.exists()) return candidate
            counter++
        }
    }
}
