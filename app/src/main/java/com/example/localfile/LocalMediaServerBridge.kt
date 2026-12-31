package com.example.localfile

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.example.downloads.SegmentValidator
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

/**
 * Intercepts requests exclusively for Growzer's token-gated virtual local media origin
 * (https://local-media.growzer.invalid/<token>/...), serving:
 * - An isolated HTML5 <video>/<audio> player page with native controls and codec error feedback.
 * - True streaming HTTP Range / 206 Partial Content media bytes backed by RandomAccessFile
 *   or ParcelFileDescriptor (never loading whole media files into memory).
 */
class LocalMediaServerBridge(
    private val context: Context,
    private val storageAccessManager: StorageAccessManager
) {

    fun isVirtualMediaUrl(url: String): Boolean =
        url.startsWith("https://${StorageAccessManager.VIRTUAL_MEDIA_HOST}/", ignoreCase = true)

    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url?.toString() ?: return null
        if (!isVirtualMediaUrl(url)) return null

        val headers = request.requestHeaders.orEmpty()
        val fetchSite = headers.entries.firstOrNull { it.key.equals("Sec-Fetch-Site", ignoreCase = true) }?.value
        if (fetchSite.equals("cross-site", ignoreCase = true)) {
            return forbiddenResponse()
        }
        val origin = headers.entries.firstOrNull { it.key.equals("Origin", ignoreCase = true) }?.value
        if (!origin.isNullOrBlank() &&
            !origin.equals("null", ignoreCase = true) &&
            !origin.startsWith("https://${StorageAccessManager.VIRTUAL_MEDIA_HOST}", ignoreCase = true)
        ) {
            return forbiddenResponse()
        }

        val path = request.url.path?.trimStart('/') ?: return notFoundResponse()
        val token = path.substringBefore('/')
        val remainder = path.substringAfter('/', "")
        val session = storageAccessManager.getSession(token) ?: return forbiddenResponse()

        if (remainder == "player.html") {
            val html = buildMediaPlayerHtml(session)
            return WebResourceResponse(
                "text/html",
                "UTF-8",
                200,
                "OK",
                mapOf(
                    "Cache-Control" to "no-store",
                    "X-Content-Type-Options" to "nosniff",
                    "X-Frame-Options" to "DENY",
                    "Referrer-Policy" to "no-referrer",
                    "Content-Security-Policy" to "default-src 'none'; media-src https://${StorageAccessManager.VIRTUAL_MEDIA_HOST}; style-src 'unsafe-inline'; script-src 'unsafe-inline'"
                ),
                ByteArrayInputStream(html.toByteArray(StandardCharsets.UTF_8))
            )
        }

        val rangeHeader = headers.entries
            .firstOrNull { it.key.equals("Range", ignoreCase = true) }
            ?.value

        return serveMediaStream(session.entry, rangeHeader)
    }

    internal fun serveMediaStream(entry: LocalFileEntry, rangeHeader: String?): WebResourceResponse {
        return try {
            val streamData = openSeekableSource(entry)
                ?: return notFoundResponse()
            val totalSize = streamData.sizeBytes
            if (totalSize <= 0L) {
                streamData.stream.close()
                return WebResourceResponse(
                    entry.mimeType,
                    null,
                    200,
                    "OK",
                    mapOf("Accept-Ranges" to "bytes", "Content-Length" to "0"),
                    ByteArrayInputStream(ByteArray(0))
                )
            }

            val parsedRange = parseMediaRangeHeader(rangeHeader, totalSize)
            if (parsedRange == null && !rangeHeader.isNullOrBlank()) {
                streamData.stream.close()
                return WebResourceResponse(
                    "text/plain",
                    "UTF-8",
                    416,
                    "Range Not Satisfiable",
                    mapOf("Content-Range" to "bytes */$totalSize"),
                    ByteArrayInputStream(ByteArray(0))
                )
            }

            if (parsedRange != null) {
                val (start, end) = parsedRange
                val len = end - start + 1L
                streamData.seek(start)
                val bounded = BoundedCloseableInputStream(streamData.stream, len, streamData.onClose)
                WebResourceResponse(
                    entry.mimeType,
                    null,
                    206,
                    "Partial Content",
                    mapOf(
                        "Accept-Ranges" to "bytes",
                        "Content-Range" to "bytes $start-$end/$totalSize",
                        "Content-Length" to "$len",
                        "Cache-Control" to "no-store",
                        "X-Content-Type-Options" to "nosniff",
                        "Referrer-Policy" to "no-referrer"
                    ),
                    bounded
                )
            } else {
                val bounded = BoundedCloseableInputStream(streamData.stream, totalSize, streamData.onClose)
                WebResourceResponse(
                    entry.mimeType,
                    null,
                    200,
                    "OK",
                    mapOf(
                        "Accept-Ranges" to "bytes",
                        "Content-Length" to "$totalSize",
                        "Cache-Control" to "no-store",
                        "X-Content-Type-Options" to "nosniff",
                        "Referrer-Policy" to "no-referrer"
                    ),
                    bounded
                )
            }
        } catch (_: SecurityException) {
            forbiddenResponse()
        } catch (_: Exception) {
            notFoundResponse()
        }
    }

    private fun openSeekableSource(entry: LocalFileEntry): SeekableSource? {
        return when (entry.sourceType) {
            LocalFileSourceType.FILE_URI -> {
                val path = entry.canonicalPath ?: return null
                val file = File(path)
                if (!file.exists() || !file.canRead()) return null
                val raf = RandomAccessFile(file, "r")
                val size = raf.length()
                val stream = object : InputStream() {
                    override fun read(): Int = raf.read()
                    override fun read(b: ByteArray, off: Int, len: Int): Int = raf.read(b, off, len)
                    override fun close() {
                        runCatching { raf.close() }
                    }
                }
                SeekableSource(
                    stream = stream,
                    sizeBytes = size,
                    seek = { pos -> raf.seek(pos) },
                    onClose = { runCatching { raf.close() } }
                )
            }
            LocalFileSourceType.CONTENT_URI, LocalFileSourceType.SAF_PICKER -> {
                val uri = Uri.parse(entry.uriString)
                val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
                val size = if (pfd.statSize >= 0L) pfd.statSize else entry.sizeBytes
                val fis = FileInputStream(pfd.fileDescriptor)
                SeekableSource(
                    stream = fis,
                    sizeBytes = size,
                    seek = { pos ->
                        try {
                            fis.channel.position(pos)
                        } catch (_: Exception) {
                            var remaining = pos
                            var stalled = 0
                            val skipBuf = ByteArray(16 * 1024)
                            while (remaining > 0L && stalled < 3) {
                                val skipped = fis.skip(remaining)
                                if (skipped > 0L) {
                                    remaining -= skipped
                                    stalled = 0
                                } else {
                                    val read = fis.read(skipBuf, 0, minOf(skipBuf.size.toLong(), remaining).toInt())
                                    if (read < 0) break
                                    if (read == 0) stalled++ else {
                                        remaining -= read
                                        stalled = 0
                                    }
                                }
                            }
                        }
                    },
                    onClose = {
                        runCatching { fis.close() }
                        runCatching { pfd.close() }
                    }
                )
            }
        }
    }

    private data class SeekableSource(
        val stream: InputStream,
        val sizeBytes: Long,
        val seek: (Long) -> Unit,
        val onClose: () -> Unit
    )

    private class BoundedCloseableInputStream(
        private val delegate: InputStream,
        private var remaining: Long,
        private val onCloseAction: () -> Unit
    ) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0L) return -1
            val b = delegate.read()
            if (b != -1) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val maxRead = minOf(len.toLong(), remaining).toInt()
            val n = delegate.read(b, off, maxRead)
            if (n > 0) remaining -= n
            return n
        }

        override fun close() {
            runCatching { delegate.close() }
            runCatching { onCloseAction() }
        }
    }

    private fun buildMediaPlayerHtml(session: LocalMediaSession): String {
        val safeTitle = escapeHtml(session.entry.displayName)
        val safeSrc = escapeHtml(session.mediaStreamUrl)
        val safeMime = escapeHtml(session.entry.mimeType)
        val isVideo = session.entry.category == LocalFileCategory.VIDEO
        val ext = MimeTypeResolver.extractExtension(session.entry.displayName)
        val codecNote = if (MimeTypeResolver.isMediaCodecBestEffort(ext)) {
            "Note: .$ext playback depends on codecs installed in this Android runtime."
        } else {
            ""
        }
        val safeToken = escapeHtml(session.token)
        val mediaTag = if (isVideo) {
            """<video id="m" controls playsinline preload="metadata" style="width:100%;max-height:74vh;background:#000;border-radius:10px;object-fit:contain;"><source src="$safeSrc" type="$safeMime"></video>"""
        } else {
            """<audio id="m" controls preload="metadata" style="width:100%;margin-top:24px;"><source src="$safeSrc" type="$safeMime"></audio>"""
        }
        return """
            <!doctype html>
            <html>
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1">
              <title>$safeTitle</title>
              <style>
                body{margin:0;padding:16px;background:#090D12;color:#E6EDF3;font-family:system-ui,-apple-system,sans-serif;display:flex;flex-direction:column;justify-content:center;min-height:92vh;box-sizing:border-box}
                h1{font-size:15px;font-weight:600;margin:0 0 8px 0;word-break:break-word}
                .meta{font-size:12px;color:#8B949E;margin-bottom:14px}
                .actions{display:flex;flex-wrap:wrap;gap:8px;margin-top:14px}
                .btn{display:inline-block;padding:10px 14px;border-radius:10px;font-size:13px;font-weight:600;text-decoration:none;border:1px solid #2D3748;color:#E6EDF3;background:#161B22}
                .btn-primary{background:#2E6F4E;border-color:#3D8B63;color:#FFFFFF}
                .err{display:none;margin-top:12px;padding:12px 14px;border-radius:10px;background:#3D181C;color:#FFB4BA;font-size:13px;line-height:1.4}
              </style>
            </head>
            <body>
              <h1>$safeTitle</h1>
              <div class="meta">$safeMime · WebView HTML5 Player ${if (codecNote.isNotEmpty()) "· $codecNote" else ""}</div>
              $mediaTag
              <div id="err" class="err">WebView cannot decode this media format. Try playing it with Growzer Native Player.</div>
              <div class="actions">
                <a class="btn btn-primary" href="growzer-player://native/$safeToken">Play in Growzer Native Player</a>
                <a class="btn" href="growzer-player://external/$safeToken">Open Externally</a>
              </div>
              <script>
                var m = document.getElementById('m');
                var err = document.getElementById('err');
                if (m) {
                  m.addEventListener('error', function(){ err.style.display='block'; }, true);
                  var src = m.querySelector('source');
                  if (src) src.addEventListener('error', function(){ err.style.display='block'; }, true);
                }
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun forbiddenResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0))
    )

    private fun notFoundResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0))
    )

    companion object {
        fun parseMediaRangeHeader(rangeHeader: String?, totalSize: Long): Pair<Long, Long>? {
            if (rangeHeader.isNullOrBlank() || totalSize <= 0L) return null
            val trimmed = rangeHeader.trim()
            if (!trimmed.startsWith("bytes=", ignoreCase = true)) return null
            val spec = trimmed.substring(6).substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash < 0) return null
            val startStr = spec.substring(0, dash).trim()
            val endStr = spec.substring(dash + 1).trim()
            val start: Long
            val end: Long
            if (startStr.isEmpty()) {
                val suffixLen = endStr.toLongOrNull() ?: return null
                if (suffixLen <= 0L) return null
                start = (totalSize - suffixLen).coerceAtLeast(0L)
                end = totalSize - 1L
            } else {
                start = startStr.toLongOrNull() ?: return null
                end = if (endStr.isEmpty()) {
                    totalSize - 1L
                } else {
                    (endStr.toLongOrNull() ?: return null).coerceAtMost(totalSize - 1L)
                }
            }
            if (start < 0L || start >= totalSize || end < start) return null
            return start to end
        }
    }
}
