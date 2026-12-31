package com.example.localfile

enum class LocalFileCategory(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio"),
    PDF("PDF Document"),
    TEXT("Text Document"),
    HTML("Local HTML"),
    CSV("CSV Spreadsheet"),
    JSON("JSON Document"),
    XML("XML Document"),
    UNSUPPORTED("Unsupported File")
}

enum class LocalFileSourceType {
    FILE_URI,
    CONTENT_URI,
    SAF_PICKER
}

data class LocalFileEntry(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val category: LocalFileCategory,
    val sizeBytes: Long,
    val sourceType: LocalFileSourceType,
    val canonicalPath: String? = null,
    val lastModified: Long = 0L,
    val isAppOwnedSafeFile: Boolean = false
)

sealed class LocalFileAccessResult {
    data class Ready(val entry: LocalFileEntry) : LocalFileAccessResult()
    data class Denied(val uriString: String, val reason: String) : LocalFileAccessResult()
    data class NotFound(val uriString: String, val reason: String) : LocalFileAccessResult()
    data class Unsupported(val uriString: String, val mimeType: String, val reason: String) : LocalFileAccessResult()
}

data class LocalMediaSession(
    val token: String,
    val entry: LocalFileEntry,
    val playerUrl: String,
    val mediaStreamUrl: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class LocalViewerState(
    val uriString: String,
    val accessResult: LocalFileAccessResult,
    val allowLocalHtmlJs: Boolean = false,
    val activeMediaRenderer: MediaRendererTarget = MediaRendererTarget.NATIVE_MEDIA3,
    val mediaNote: String? = null
)
