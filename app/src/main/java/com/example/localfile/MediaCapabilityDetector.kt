package com.example.localfile

import android.media.MediaCodecList
import java.util.Locale

enum class MediaRendererTarget(val label: String) {
    WEBVIEW_HTML5("WebView Player"),
    NATIVE_MEDIA3("Growzer Native Player")
}

data class MediaCapabilityReport(
    val mimeType: String,
    val extension: String,
    val hasPlatformDecoder: Boolean,
    val recommendedRenderer: MediaRendererTarget,
    val reason: String
)

/**
 * Inspects container/MIME compatibility and Android's runtime [MediaCodecList] to choose
 * between Growzer's WebView HTML5 player and the native Media3 ExoPlayer fallback.
 * Never claims guaranteed playback for runtime-dependent codecs.
 */
object MediaCapabilityDetector {

    private val WEBVIEW_PREFERRED_EXTENSIONS = setOf("mp4", "m4v", "webm", "3gp", "3gpp", "mp3", "wav", "ogg", "oga", "m4a", "aac", "opus")
    private val NATIVE_PREFERRED_EXTENSIONS = setOf("mkv", "mov", "flac")

    private val CONTAINER_CODEC_PROBES = mapOf(
        "video/mp4" to listOf("video/avc", "video/hevc"),
        "video/webm" to listOf("video/x-vnd.on2.vp9", "video/x-vnd.on2.vp8", "video/av01"),
        "video/3gpp" to listOf("video/3gpp", "video/mp4v-es", "video/avc"),
        "video/x-matroska" to listOf("video/avc", "video/hevc", "video/x-vnd.on2.vp9"),
        "video/quicktime" to listOf("video/avc", "video/hevc"),
        "audio/mpeg" to listOf("audio/mpeg"),
        "audio/wav" to listOf("audio/raw"),
        "audio/ogg" to listOf("audio/vorbis", "audio/opus"),
        "audio/mp4" to listOf("audio/mp4a-latm"),
        "audio/aac" to listOf("audio/mp4a-latm"),
        "audio/flac" to listOf("audio/flac"),
        "audio/opus" to listOf("audio/opus")
    )

    fun evaluate(
        entry: LocalFileEntry,
        codecChecker: (String) -> Boolean = ::hasPlatformDecoder
    ): MediaCapabilityReport {
        val ext = MimeTypeResolver.extractExtension(entry.displayName)
        val mime = entry.mimeType.lowercase(Locale.ROOT).substringBefore(';').trim()
        val probeMimes = CONTAINER_CODEC_PROBES[mime] ?: listOf(mime)
        val decoderAvailable = probeMimes.any { codecChecker(it) }

        return when {
            ext in NATIVE_PREFERRED_EXTENSIONS || mime in setOf("video/x-matroska", "video/quicktime", "audio/flac") -> {
                MediaCapabilityReport(
                    mimeType = mime,
                    extension = ext,
                    hasPlatformDecoder = decoderAvailable,
                    recommendedRenderer = MediaRendererTarget.NATIVE_MEDIA3,
                    reason = ".$ext containers are better handled by Growzer Native Player (Media3)"
                )
            }
            !decoderAvailable && ext !in WEBVIEW_PREFERRED_EXTENSIONS -> {
                MediaCapabilityReport(
                    mimeType = mime,
                    extension = ext,
                    hasPlatformDecoder = false,
                    recommendedRenderer = MediaRendererTarget.NATIVE_MEDIA3,
                    reason = "No verified WebView decoder detected for $mime"
                )
            }
            else -> {
                MediaCapabilityReport(
                    mimeType = mime,
                    extension = ext,
                    hasPlatformDecoder = decoderAvailable,
                    recommendedRenderer = MediaRendererTarget.WEBVIEW_HTML5,
                    reason = "Compatible with WebView HTML5 media playback"
                )
            }
        }
    }

    /**
     * Checks Android's [MediaCodecList] for at least one non-encoder decoder matching [mimeType].
     * Returns true conservatively if the OS/JVM test environment throws when querying codecs.
     */
    fun hasPlatformDecoder(mimeType: String): Boolean {
        if (mimeType.isBlank()) return false
        return try {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            val infos = list.codecInfos ?: return true
            if (infos.isEmpty()) return true
            infos.any { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
            }
        } catch (_: Throwable) {
            true
        }
    }
}
