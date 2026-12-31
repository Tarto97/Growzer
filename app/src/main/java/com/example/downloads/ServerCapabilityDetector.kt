package com.example.downloads

import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Probes server capabilities via HEAD (with fallback Range: bytes=0-0 GET when HEAD is
 * blocked or omits Accept-Ranges/Content-Length). Preserves cookies, auth, referer, and User-Agent.
 */
class ServerCapabilityDetector(private val client: OkHttpClient) {

    fun probe(options: DownloadRequestOptions): ServerCapability {
        var headError: String? = null
        var headCapability: ServerCapability? = null

        try {
            val headReq = applyHeaders(Request.Builder().url(options.url).head(), options).build()
            client.newCall(headReq).execute().use { resp ->
                if (resp.code == 401 || resp.code == 407) {
                    return ServerCapability(
                        finalUrl = resp.request.url.toString(),
                        statusCode = resp.code,
                        contentLength = -1L,
                        acceptsRanges = false,
                        etag = null,
                        lastModified = null,
                        contentDisposition = null,
                        mimeType = null,
                        authRequired = true,
                        probeError = "Authentication required (HTTP ${resp.code})"
                    )
                }
                if (resp.isSuccessful) {
                    val contentLen = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val acceptRanges = resp.header("Accept-Ranges")
                        ?.contains("bytes", ignoreCase = true) == true
                    val checksum = SegmentValidator.extractChecksumHeader(
                        digestHeader = resp.header("Digest"),
                        sha256Header = resp.header("X-Checksum-Sha256"),
                        contentMd5Header = resp.header("Content-MD5")
                    )
                    val cap = ServerCapability(
                        finalUrl = resp.request.url.toString(),
                        statusCode = resp.code,
                        contentLength = contentLen,
                        acceptsRanges = acceptRanges && contentLen > 0L,
                        etag = resp.header("ETag"),
                        lastModified = resp.header("Last-Modified"),
                        contentDisposition = resp.header("Content-Disposition"),
                        mimeType = resp.header("Content-Type")?.substringBefore(';')?.trim(),
                        expectedChecksum = options.expectedChecksum ?: checksum?.first,
                        expectedChecksumAlgorithm = options.expectedChecksumAlgorithm ?: checksum?.second
                    )
                    headCapability = cap
                    // If server explicitly declares byte range support + known length, no extra probe needed
                    if (cap.acceptsRanges && cap.contentLength > 0L) {
                        return cap
                    }
                    // If server explicitly declares Accept-Ranges: none, honor it directly
                    if (resp.header("Accept-Ranges")?.equals("none", ignoreCase = true) == true && contentLen >= 0L) {
                        return cap
                    }
                } else {
                    headError = "HEAD returned HTTP ${resp.code}"
                }
            }
        } catch (e: Exception) {
            headError = e.message ?: "HEAD probe failed"
        }

        // Fallback single-byte Range GET to accurately detect servers that block HEAD or omit Accept-Ranges
        return try {
            val rangeReq = applyHeaders(
                Request.Builder().url(headCapability?.finalUrl ?: options.url).get(),
                options
            )
                .header("Range", "bytes=0-0")
                .build()

            client.newCall(rangeReq).execute().use { resp ->
                if (resp.code == 401 || resp.code == 407) {
                    return ServerCapability(
                        finalUrl = resp.request.url.toString(),
                        statusCode = resp.code,
                        contentLength = -1L,
                        acceptsRanges = false,
                        etag = null,
                        lastModified = null,
                        contentDisposition = null,
                        mimeType = null,
                        authRequired = true,
                        probeError = "Authentication required (HTTP ${resp.code})"
                    )
                }
                val rangeInfo = SegmentValidator.parseContentRange(resp.header("Content-Range"))
                val rangeTotal = rangeInfo?.totalLength ?: 0L
                val supportsRanges = resp.code == 206 && rangeInfo?.start == 0L && rangeInfo.end == 0L && rangeTotal > 0L
                val totalLength = when {
                    supportsRanges -> rangeTotal
                    resp.code == 200 -> resp.header("Content-Length")?.toLongOrNull() ?: headCapability?.contentLength ?: -1L
                    else -> headCapability?.contentLength ?: -1L
                }
                val checksum = SegmentValidator.extractChecksumHeader(
                    digestHeader = resp.header("Digest"),
                    sha256Header = resp.header("X-Checksum-Sha256"),
                    contentMd5Header = resp.header("Content-MD5")
                )
                ServerCapability(
                    finalUrl = resp.request.url.toString(),
                    statusCode = resp.code,
                    contentLength = totalLength,
                    acceptsRanges = supportsRanges,
                    etag = resp.header("ETag") ?: headCapability?.etag,
                    lastModified = resp.header("Last-Modified") ?: headCapability?.lastModified,
                    contentDisposition = resp.header("Content-Disposition") ?: headCapability?.contentDisposition,
                    mimeType = resp.header("Content-Type")?.substringBefore(';')?.trim() ?: headCapability?.mimeType,
                    expectedChecksum = options.expectedChecksum ?: checksum?.first ?: headCapability?.expectedChecksum,
                    expectedChecksumAlgorithm = options.expectedChecksumAlgorithm ?: checksum?.second ?: headCapability?.expectedChecksumAlgorithm,
                    probeError = if (!resp.isSuccessful && resp.code != 206) "HTTP ${resp.code}" else null
                )
            }
        } catch (e: Exception) {
            headCapability ?: ServerCapability(
                finalUrl = options.url,
                statusCode = 0,
                contentLength = -1L,
                acceptsRanges = false,
                etag = null,
                lastModified = null,
                contentDisposition = null,
                mimeType = null,
                probeError = e.message ?: headError ?: "Could not reach server"
            )
        }
    }

    companion object {
        fun applyHeaders(builder: Request.Builder, options: DownloadRequestOptions): Request.Builder {
            val originHost = runCatching { java.net.URI(options.url).host }.getOrNull()
            if (!originHost.isNullOrBlank()) {
                builder.tag(String::class.java, originHost)
            }
            if (!options.userAgent.isNullOrBlank()) builder.header("User-Agent", options.userAgent)
            if (!options.cookieHeader.isNullOrBlank()) builder.header("Cookie", options.cookieHeader)
            if (!options.referer.isNullOrBlank()) builder.header("Referer", options.referer)
            if (!options.authHeader.isNullOrBlank()) builder.header("Authorization", options.authHeader)
            return builder
        }
    }
}
