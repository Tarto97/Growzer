package com.example.localfile

import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.nio.charset.StandardCharsets

/**
 * Bounded readers and formatters for local TXT, CSV, JSON, and XML documents.
 * Prevents excessive memory allocation when opening very large files.
 */
object LocalDocumentFormatter {

    const val MAX_PREVIEW_BYTES = 1024 * 1024 // 1 MB bounded preview for text/docs

    data class ReadTextResult(
        val content: String,
        val truncated: Boolean,
        val bytesRead: Int
    )

    fun readBoundedUtf8(input: InputStream, maxBytes: Int = MAX_PREVIEW_BYTES): ReadTextResult {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        var truncated = false
        while (true) {
            val allowed = (maxBytes - total).coerceAtMost(buf.size)
            if (allowed <= 0) {
                val peek = input.read()
                if (peek != -1) truncated = true
                break
            }
            val read = input.read(buf, 0, allowed)
            if (read == -1) break
            out.write(buf, 0, read)
            total += read
        }
        val rawBytes = out.toByteArray()
        val safeLen = if (truncated) trimIncompleteUtf8Tail(rawBytes) else rawBytes.size
        return ReadTextResult(
            content = String(rawBytes, 0, safeLen, StandardCharsets.UTF_8),
            truncated = truncated,
            bytesRead = total
        )
    }

    private fun trimIncompleteUtf8Tail(bytes: ByteArray): Int {
        var end = bytes.size
        if (end == 0) return 0
        // Walk back up to 3 bytes to inspect the lead byte of the final codepoint
        var idx = end - 1
        var contCount = 0
        while (idx >= 0 && contCount < 3 && (bytes[idx].toInt() and 0xC0) == 0x80) {
            idx--
            contCount++
        }
        if (idx < 0) return end
        val lead = bytes[idx].toInt() and 0xFF
        val expectedLen = when {
            lead and 0x80 == 0 -> 1
            lead and 0xE0 == 0xC0 -> 2
            lead and 0xF0 == 0xE0 -> 3
            lead and 0xF8 == 0xF0 -> 4
            else -> 1
        }
        val actualLen = contCount + 1
        return if (actualLen < expectedLen) idx else end
    }

    fun formatJson(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return try {
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                else -> raw
            }
        } catch (_: Exception) {
            raw
        }
    }

    fun formatXml(raw: String): String {
        if (raw.isBlank()) return ""
        return try {
            val factory = XmlPullParserFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
            }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(raw))
            val sb = StringBuilder()
            var depth = 0
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        sb.append("  ".repeat(depth)).append('<').append(parser.name)
                        for (i in 0 until parser.attributeCount) {
                            val escapedVal = parser.getAttributeValue(i)
                                .replace("&", "&amp;")
                                .replace("\"", "&quot;")
                                .replace("<", "&lt;")
                                .replace(">", "&gt;")
                            sb.append(' ')
                                .append(parser.getAttributeName(i))
                                .append("=\"")
                                .append(escapedVal)
                                .append('"')
                        }
                        sb.append(">\n")
                        depth++
                    }
                    XmlPullParser.TEXT -> {
                        val txt = parser.text?.trim().orEmpty()
                        if (txt.isNotEmpty()) {
                            sb.append("  ".repeat(depth)).append(txt).append('\n')
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        depth = (depth - 1).coerceAtLeast(0)
                        sb.append("  ".repeat(depth)).append("</").append(parser.name).append(">\n")
                    }
                }
                event = parser.next()
            }
            val formatted = sb.toString().trimEnd()
            formatted.ifBlank { raw }
        } catch (_: Exception) {
            raw
        }
    }

    /**
     * RFC-4180-aware CSV parser producing rows of cells for tabular display.
     * Caps rows at [maxRows] to keep Compose lazy layout smooth and memory bounded.
     */
    fun parseCsv(raw: String, maxRows: Int = 500): List<List<String>> {
        if (raw.isEmpty()) return emptyList()
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < raw.length && rows.size < maxRows) {
            val c = raw[i]
            when {
                inQuotes -> {
                    if (c == '"') {
                        if (i + 1 < raw.length && raw[i + 1] == '"') {
                            cell.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        cell.append(c)
                    }
                }
                c == '"' -> inQuotes = true
                c == ',' -> {
                    currentRow.add(cell.toString())
                    cell.setLength(0)
                }
                c == '\r' || c == '\n' -> {
                    if (c == '\r' && i + 1 < raw.length && raw[i + 1] == '\n') i++
                    currentRow.add(cell.toString())
                    cell.setLength(0)
                    if (currentRow.any { it.isNotEmpty() }) {
                        rows.add(currentRow.toList())
                    }
                    currentRow.clear()
                }
                else -> cell.append(c)
            }
            i++
        }
        if (rows.size < maxRows && (cell.isNotEmpty() || currentRow.isNotEmpty())) {
            currentRow.add(cell.toString())
            if (currentRow.any { it.isNotEmpty() }) {
                rows.add(currentRow.toList())
            }
        }
        return rows
    }
}
