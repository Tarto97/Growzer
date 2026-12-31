package com.example.downloads

import java.util.UUID

/**
 * Exact byte-offset dynamic segmentation planner and reconciler.
 * Never calculates boundaries from floating-point percentages and enforces
 * minimum segment sizes so parallel workers never overlap or thrash small ranges.
 */
object DynamicSegmentScheduler {

    fun computeConnectionCount(
        totalBytes: Long,
        requestedConnections: Int,
        supportsRanges: Boolean,
        minSegmentBytes: Long = DownloadEngineConfig.DEFAULT_MIN_SEGMENT_BYTES,
        maxConnections: Int = DownloadEngineConfig.MAX_CONNECTIONS
    ): Int {
        if (!supportsRanges || totalBytes <= 0L) return 1
        val clampedRequested = requestedConnections.coerceIn(1, maxConnections.coerceIn(1, DownloadEngineConfig.MAX_CONNECTIONS))
        val effectiveMin = minSegmentBytes.coerceAtLeast(1L)
        // Only spin up multiple connections when each gets a meaningful chunk
        val maxUseful = (totalBytes / effectiveMin).coerceAtLeast(1L).toInt()
        return minOf(clampedRequested, maxUseful).coerceAtLeast(1)
    }

    fun createInitialSegments(
        downloadId: String,
        totalBytes: Long,
        targetConnections: Int,
        minSegmentBytes: Long = DownloadEngineConfig.DEFAULT_MIN_SEGMENT_BYTES
    ): List<SegmentState> {
        if (totalBytes <= 0L) return emptyList()
        val count = computeConnectionCount(
            totalBytes = totalBytes,
            requestedConnections = targetConnections,
            supportsRanges = targetConnections > 1,
            minSegmentBytes = minSegmentBytes
        )
        val baseSize = totalBytes / count
        val remainder = totalBytes % count
        val result = ArrayList<SegmentState>(count)
        var cursor = 0L
        val now = System.currentTimeMillis()
        for (i in 0 until count) {
            val len = baseSize + if (i < remainder) 1L else 0L
            val end = cursor + len - 1L
            result.add(
                SegmentState(
                    segmentId = "${downloadId}_seg_$i",
                    downloadId = downloadId,
                    startOffset = cursor,
                    endOffset = end,
                    committedBytes = 0L,
                    status = SegmentStatus.PENDING,
                    updatedAt = now
                )
            )
            cursor = end + 1L
        }
        return result
    }

    /**
     * Picks the largest segment whose remaining un-downloaded tail can be cleanly halved
     * without making either half smaller than [minSplitBytes].
     */
    fun findLargestSplittableSegment(
        segments: List<SegmentState>,
        minSplitBytes: Long = DownloadEngineConfig.DEFAULT_MIN_SPLIT_BYTES
    ): SegmentState? {
        val threshold = (minSplitBytes.coerceAtLeast(1L)) * 2L
        return segments
            .filter {
                (it.status == SegmentStatus.DOWNLOADING || it.status == SegmentStatus.PENDING || it.status == SegmentStatus.RECOVERING) &&
                    it.remainingBytes >= threshold
            }
            .maxByOrNull { it.remainingBytes }
    }

    /**
     * Splits [target]'s remaining bytes [nextByteOffset..endOffset] into two strictly disjoint ranges.
     * Returns Pair(updatedTarget, newPendingTailSegment) or null if the remaining tail is too small.
     */
    fun splitSegment(
        target: SegmentState,
        minSplitBytes: Long = DownloadEngineConfig.DEFAULT_MIN_SPLIT_BYTES
    ): Pair<SegmentState, SegmentState>? {
        val minSize = minSplitBytes.coerceAtLeast(1L)
        val remainingStart = target.nextByteOffset
        val remaining = target.endOffset - remainingStart + 1L
        if (remaining < minSize * 2L) return null

        val firstHalfLen = remaining / 2L
        val newTargetEnd = remainingStart + firstHalfLen - 1L
        val tailStart = newTargetEnd + 1L
        if (tailStart <= remainingStart || tailStart > target.endOffset) return null

        val now = System.currentTimeMillis()
        val updatedTarget = target.copy(
            endOffset = newTargetEnd,
            updatedAt = now
        )
        val tailSegment = SegmentState(
            segmentId = "${target.downloadId}_dyn_${UUID.randomUUID().toString().take(8)}",
            downloadId = target.downloadId,
            startOffset = tailStart,
            endOffset = target.endOffset,
            committedBytes = 0L,
            status = SegmentStatus.PENDING,
            updatedAt = now
        )
        return updatedTarget to tailSegment
    }

    /**
     * Reconciles persisted segments against [totalBytes] and physical file length:
     * - Preserves every valid completed byte range untouched.
     * - Clamps any segment whose committed bytes exceed physical file length or segment bounds.
     * - Replaces gaps, INVALID, FAILED, and incomplete ranges with clean PENDING/RECOVERING segments.
     */
    fun reconcileSegments(
        downloadId: String,
        existingSegments: List<SegmentState>,
        totalBytes: Long,
        physicalFileLength: Long
    ): List<SegmentState> {
        if (totalBytes <= 0L) return emptyList()
        if (existingSegments.isEmpty()) {
            return createInitialSegments(downloadId, totalBytes, DownloadEngineConfig.DEFAULT_CONNECTIONS)
        }

        val now = System.currentTimeMillis()
        val validCompleted = mutableListOf<LongRange>()
        val keptIncomplete = mutableListOf<SegmentState>()

        existingSegments
            .sortedBy { it.startOffset }
            .forEach { seg ->
                if (seg.startOffset < 0L || seg.endOffset >= totalBytes || seg.startOffset > seg.endOffset) {
                    return@forEach // invalid bounds -> will be reconstructed as a gap
                }
                if (seg.status == SegmentStatus.INVALID || seg.status == SegmentStatus.FAILED) {
                    return@forEach // force re-download of damaged/failed range only
                }
                val maxPossibleByFile = if (physicalFileLength <= seg.startOffset) {
                    0L
                } else {
                    (physicalFileLength - seg.startOffset).coerceAtMost(seg.totalLength)
                }
                val safeCommitted = seg.committedBytes.coerceIn(0L, maxPossibleByFile)
                if (safeCommitted == seg.totalLength && seg.status == SegmentStatus.COMPLETED) {
                    validCompleted.add(seg.startOffset..seg.endOffset)
                } else if (safeCommitted > 0L) {
                    // Preserve safely written prefix of an interrupted segment
                    val prefixEnd = seg.startOffset + safeCommitted - 1L
                    validCompleted.add(seg.startOffset..prefixEnd)
                    keptIncomplete.add(
                        seg.copy(
                            startOffset = prefixEnd + 1L,
                            committedBytes = 0L,
                            status = SegmentStatus.PENDING,
                            updatedAt = now
                        )
                    )
                }
            }

        // Merge valid completed intervals to eliminate any accidental overlap
        val mergedCompleted = mergeRanges(validCompleted)
        val result = mutableListOf<SegmentState>()
        var cursor = 0L
        var idx = 0

        for (range in mergedCompleted) {
            if (range.first > cursor) {
                result.add(
                    SegmentState(
                        segmentId = "${downloadId}_rec_${idx++}_${UUID.randomUUID().toString().take(6)}",
                        downloadId = downloadId,
                        startOffset = cursor,
                        endOffset = range.first - 1L,
                        committedBytes = 0L,
                        status = SegmentStatus.PENDING,
                        updatedAt = now
                    )
                )
            }
            result.add(
                SegmentState(
                    segmentId = "${downloadId}_ok_${idx++}_${range.first}",
                    downloadId = downloadId,
                    startOffset = range.first,
                    endOffset = range.last,
                    committedBytes = range.last - range.first + 1L,
                    status = SegmentStatus.COMPLETED,
                    updatedAt = now
                )
            )
            cursor = range.last + 1L
        }

        if (cursor < totalBytes) {
            result.add(
                SegmentState(
                    segmentId = "${downloadId}_rec_${idx}_${UUID.randomUUID().toString().take(6)}",
                    downloadId = downloadId,
                    startOffset = cursor,
                    endOffset = totalBytes - 1L,
                    committedBytes = 0L,
                    status = SegmentStatus.PENDING,
                    updatedAt = now
                )
            )
        }

        return result.sortedBy { it.startOffset }
    }

    /**
     * Proves exact, gap-free, non-overlapping coverage from byte 0 to [totalBytes] - 1
     * with every segment marked COMPLETED and committedBytes matching exact range length.
     */
    fun verifyFullCoverage(segments: List<SegmentState>, totalBytes: Long): Boolean {
        if (totalBytes <= 0L || segments.isEmpty()) return false
        val sorted = segments.sortedBy { it.startOffset }
        var expectedStart = 0L
        for (seg in sorted) {
            if (seg.status != SegmentStatus.COMPLETED) return false
            if (seg.startOffset != expectedStart) return false
            if (seg.endOffset < seg.startOffset) return false
            val expectedLen = seg.endOffset - seg.startOffset + 1L
            if (seg.committedBytes != expectedLen) return false
            expectedStart = seg.endOffset + 1L
        }
        return expectedStart == totalBytes
    }

    private fun mergeRanges(ranges: List<LongRange>): List<LongRange> {
        if (ranges.isEmpty()) return emptyList()
        val sorted = ranges.sortedBy { it.first }
        val merged = mutableListOf(sorted.first())
        for (i in 1 until sorted.size) {
            val prev = merged.last()
            val cur = sorted[i]
            if (cur.first <= prev.last + 1L) {
                merged[merged.lastIndex] = prev.first..maxOf(prev.last, cur.last)
            } else {
                merged.add(cur)
            }
        }
        return merged
    }
}
