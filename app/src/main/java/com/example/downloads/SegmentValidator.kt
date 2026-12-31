package com.example.downloads

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Base64

/**
 * Validates HTTP Range / Content-Range responses, remote resource identity (ETag/Last-Modified/size),
 * available disk space, and optional trusted cryptographic checksums.
 */
object SegmentValidator {

    private val CONTENT_RANGE_REGEX = Regex("""^\s*bytes\s+(\d+)-(\d+)/(\d+|\*)\s*$""", RegexOption.IGNORE_CASE)

    fun parseContentRange(header: String?): ContentRangeInfo? {
        if (header.isNullOrBlank()) return null
        val match = CONTENT_RANGE_REGEX.matchEntire(header) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        if (start < 0L || end < start) return null
        val totalToken = match.groupValues[3]
        val total = if (totalToken == "*") null else totalToken.toLongOrNull()?.takeIf { it > end } ?: return null
        return ContentRangeInfo(start = start, end = end, totalLength = total)
    }

    /**
     * Strictly validates a 206 Partial Content response for a requested byte range.
     * Returns null when valid, or a descriptive error reason when invalid.
     */
    fun validateRangeResponse(
        expectedStart: Long,
        expectedEnd: Long,
        expectedTotalBytes: Long,
        statusCode: Int,
        contentRangeHeader: String?,
        responseContentLength: Long,
        expectedEtag: String?,
        responseEtag: String?
    ): String? {
        if (statusCode != 206) {
            return "Expected HTTP 206 Partial Content, got HTTP $statusCode"
        }
        val range = parseContentRange(contentRangeHeader)
            ?: return "Invalid or missing Content-Range header: ${contentRangeHeader ?: "null"}"
        if (range.start != expectedStart || range.end != expectedEnd) {
            return "Content-Range mismatch: requested $expectedStart-$expectedEnd, got ${range.start}-${range.end}"
        }
        if (expectedTotalBytes > 0L && range.totalLength != null && range.totalLength != expectedTotalBytes) {
            return "Remote total size changed: expected $expectedTotalBytes, got ${range.totalLength}"
        }
        val expectedLen = expectedEnd - expectedStart + 1L
        if (responseContentLength >= 0L && responseContentLength != expectedLen) {
            return "Content-Length mismatch for segment: expected $expectedLen, got $responseContentLength"
        }
        if (!expectedEtag.isNullOrBlank() && !responseEtag.isNullOrBlank() &&
            normalizeEtag(expectedEtag) != normalizeEtag(responseEtag)
        ) {
            return "Remote ETag changed during download"
        }
        return null
    }

    fun isResourceIdentityCompatible(
        savedEtag: String?,
        savedLastModified: String?,
        savedTotalBytes: Long,
        probe: ServerCapability
    ): Boolean {
        if (savedTotalBytes > 0L && probe.contentLength > 0L && savedTotalBytes != probe.contentLength) {
            return false
        }
        if (!savedEtag.isNullOrBlank() && !probe.etag.isNullOrBlank()) {
            return normalizeEtag(savedEtag) == normalizeEtag(probe.etag)
        }
        if (!savedLastModified.isNullOrBlank() && !probe.lastModified.isNullOrBlank()) {
            return savedLastModified.trim() == probe.lastModified.trim()
        }
        return true
    }

    fun hasEnoughStorage(directory: File, requiredBytes: Long, marginBytes: Long = 2 * 1024 * 1024L): Boolean {
        if (requiredBytes <= 0L) return true
        val checkDir = if (directory.exists()) directory else (directory.parentFile ?: directory)
        val usable = checkDir.usableSpace
        // Some virtual/mock filesystems report 0; only fail when positive usable space is strictly below requirement
        return usable <= 0L || usable >= requiredBytes + marginBytes
    }

    fun computeFileHash(file: File, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm)
        FileInputStream(file).use { input ->
            val buf = ByteArray(32 * 1024)
            var read: Int
            while (input.read(buf).also { read = it } != -1) {
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyChecksumIfAvailable(
        file: File,
        expectedChecksum: String?,
        algorithm: String?
    ): VerificationStatus {
        if (expectedChecksum.isNullOrBlank() || algorithm.isNullOrBlank()) {
            return VerificationStatus.UNVERIFIED_NO_REMOTE_HASH
        }
        return try {
            val normalizedAlgo = when (algorithm.uppercase()) {
                "SHA256", "SHA-256" -> "SHA-256"
                "SHA1", "SHA-1" -> "SHA-1"
                "MD5" -> "MD5"
                else -> algorithm
            }
            val expectedNormalized = if (normalizedAlgo == "MD5" && !expectedChecksum.matches(Regex("^[0-9a-fA-F]{32}$"))) {
                // Handle Base64-encoded Content-MD5 headers
                Base64.getDecoder().decode(expectedChecksum.trim()).joinToString("") { "%02x".format(it) }
            } else {
                expectedChecksum.trim().lowercase()
            }
            val actual = computeFileHash(file, normalizedAlgo).lowercase()
            if (actual == expectedNormalized) {
                VerificationStatus.VERIFIED_CHECKSUM
            } else {
                VerificationStatus.FAILED
            }
        } catch (_: Exception) {
            VerificationStatus.FAILED
        }
    }

    fun extractChecksumHeader(
        digestHeader: String?,
        sha256Header: String?,
        contentMd5Header: String?
    ): Pair<String, String>? {
        if (!sha256Header.isNullOrBlank()) {
            val cleaned = sha256Header.trim()
            if (cleaned.matches(Regex("^[0-9a-fA-F]{64}$"))) {
                return cleaned to "SHA-256"
            }
        }
        if (!digestHeader.isNullOrBlank()) {
            // RFC 3230: SHA-256=<base64>
            val parts = digestHeader.split(",")
            for (part in parts) {
                val eq = part.indexOf('=')
                if (eq > 0) {
                    val algo = part.substring(0, eq).trim()
                    val raw = part.substring(eq + 1).trim()
                    if (algo.equals("SHA-256", ignoreCase = true)) {
                        runCatching {
                            val hex = Base64.getDecoder().decode(raw).joinToString("") { "%02x".format(it) }
                            return hex to "SHA-256"
                        }
                    }
                }
            }
        }
        if (!contentMd5Header.isNullOrBlank()) {
            return contentMd5Header.trim() to "MD5"
        }
        return null
    }

    private fun normalizeEtag(etag: String): String =
        etag.trim().removePrefix("W/").removePrefix("w/").trim('"')
}
