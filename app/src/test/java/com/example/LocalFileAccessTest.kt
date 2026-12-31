package com.example

import android.content.Context
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import com.example.core.SearchEngine
import com.example.core.UrlUtils
import com.example.localfile.LocalDocumentFormatter
import com.example.localfile.LocalFileAccessResult
import com.example.localfile.LocalFileCategory
import com.example.localfile.LocalFileResolver
import com.example.localfile.LocalMediaServerBridge
import com.example.localfile.MimeTypeResolver
import com.example.localfile.StorageAccessManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalFileAccessTest {

    private lateinit var context: Context
    private lateinit var resolver: LocalFileResolver
    private lateinit var storageManager: StorageAccessManager
    private lateinit var mediaBridge: LocalMediaServerBridge

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        resolver = LocalFileResolver(context)
        storageManager = StorageAccessManager(context)
        mediaBridge = LocalMediaServerBridge(context, storageManager)
    }

    @Test
    fun schemeClassification_distinguishesLocalAndWebUrls() {
        assertEquals(UrlUtils.InputScheme.FILE, UrlUtils.classifyInput("file:///storage/emulated/0/Movies/demo.mp4"))
        assertEquals(UrlUtils.InputScheme.CONTENT, UrlUtils.classifyInput("content://com.android.providers.downloads/document/1"))
        assertEquals(UrlUtils.InputScheme.HTTPS, UrlUtils.classifyInput("https://example.com"))
        assertEquals(UrlUtils.InputScheme.HTTP, UrlUtils.classifyInput("http://example.com"))
        assertEquals(UrlUtils.InputScheme.SEARCH, UrlUtils.classifyInput("growzer browser"))

        // Normal web navigation remains unchanged after local URI support
        assertEquals("https://example.com", UrlUtils.normalizeInput("example.com", SearchEngine.DUCKDUCKGO, true))
        assertEquals(
            "file:///storage/emulated/0/Download/my%20file.pdf",
            UrlUtils.normalizeInput("file:///storage/emulated/0/Download/my%20file.pdf", SearchEngine.DUCKDUCKGO, true)
        )
    }

    @Test
    fun mimeTypeResolver_mapsAllSupportedVideoAudioAndDocumentFormats() {
        listOf("a.mp4", "b.webm", "c.3gp", "d.mkv", "e.mov").forEach { name ->
            val mime = MimeTypeResolver.resolveMimeType(name)
            assertEquals("Expected VIDEO for $name ($mime)", LocalFileCategory.VIDEO, MimeTypeResolver.resolveCategory(mime, name))
        }
        listOf("a.mp3", "b.wav", "c.ogg", "d.m4a", "e.aac", "f.flac", "g.opus").forEach { name ->
            val mime = MimeTypeResolver.resolveMimeType(name)
            assertEquals("Expected AUDIO for $name ($mime)", LocalFileCategory.AUDIO, MimeTypeResolver.resolveCategory(mime, name))
        }
        assertEquals(LocalFileCategory.PDF, MimeTypeResolver.resolveCategory(MimeTypeResolver.resolveMimeType("doc.pdf"), "doc.pdf"))
        assertEquals(LocalFileCategory.TEXT, MimeTypeResolver.resolveCategory(MimeTypeResolver.resolveMimeType("readme.txt"), "readme.txt"))
        assertEquals(LocalFileCategory.HTML, MimeTypeResolver.resolveCategory(MimeTypeResolver.resolveMimeType("page.html"), "page.html"))
        assertEquals(LocalFileCategory.HTML, MimeTypeResolver.resolveCategory(MimeTypeResolver.resolveMimeType("page.htm"), "page.htm"))
        assertEquals(LocalFileCategory.CSV, MimeTypeResolver.resolveCategory(MimeTypeResolver.resolveMimeType("data.csv"), "data.csv"))
        assertEquals(LocalFileCategory.JSON, MimeTypeResolver.resolveCategory(MimeTypeResolver.resolveMimeType("cfg.json"), "cfg.json"))
        assertEquals(LocalFileCategory.XML, MimeTypeResolver.resolveCategory(MimeTypeResolver.resolveMimeType("feed.xml"), "feed.xml"))
        assertEquals(LocalFileCategory.UNSUPPORTED, MimeTypeResolver.resolveCategory(MimeTypeResolver.resolveMimeType("app.exe"), "app.exe"))
    }

    @Test
    fun resolver_handlesSpacesMissingUnsupportedTraversalAndPrivateDirs() {
        val downloadsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!.apply { mkdirs() }
        val spaced = File(downloadsDir, "my report 2026.txt").apply { writeText("Hello Growzer") }
        val encodedUri = "file://${spaced.absolutePath.replace(" ", "%20")}"

        val ok = resolver.resolve(encodedUri)
        assertTrue(ok is LocalFileAccessResult.Ready)
        assertEquals("my report 2026.txt", (ok as LocalFileAccessResult.Ready).entry.displayName)
        assertEquals(LocalFileCategory.TEXT, ok.entry.category)

        val missing = resolver.resolve("file://${downloadsDir.absolutePath}/missing_file.pdf")
        assertTrue(missing is LocalFileAccessResult.NotFound)

        val unsupported = File(downloadsDir, "archive.unknownext").apply { writeText("x") }
        val unsupResult = resolver.resolve(unsupported.toURI().toString())
        assertTrue(unsupResult is LocalFileAccessResult.Unsupported)

        // Security checks: traversal, encoded traversal, null bytes, and private DB directory
        assertTrue(resolver.resolve("file:///storage/emulated/0/Download/../../data/system") is LocalFileAccessResult.Denied)
        assertTrue(resolver.resolve("file:///storage/emulated/0/%2e%2e/secret.txt") is LocalFileAccessResult.Denied)
        assertTrue(resolver.resolve("file:///storage/emulated/0/test%00.txt") is LocalFileAccessResult.Denied)

        val privateDb = File(context.filesDir, "userscripts_secret.txt").apply { writeText("secret") }
        assertTrue(resolver.resolve(privateDb.toURI().toString()) is LocalFileAccessResult.Denied)
        privateDb.delete()
    }

    @Test
    fun mediaBridge_streamsExactHttpRangeBytesAndRejectsInvalidRanges() {
        val downloadsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!.apply { mkdirs() }
        val mediaFile = File(downloadsDir, "sample clip.mp4")
        val content = ByteArray(1024) { i -> (i % 256).toByte() }
        mediaFile.writeBytes(content)

        val resolved = resolver.resolve(mediaFile.toURI().toString()) as LocalFileAccessResult.Ready
        val session = storageManager.registerMediaSession(resolved.entry)
        assertTrue(mediaBridge.isVirtualMediaUrl(session.playerUrl))
        assertTrue(mediaBridge.isVirtualMediaUrl(session.mediaStreamUrl))

        val partial = mediaBridge.serveMediaStream(resolved.entry, "bytes=100-199")
        assertEquals(206, partial.statusCode)
        assertEquals("bytes 100-199/1024", partial.responseHeaders["Content-Range"])
        assertEquals("100", partial.responseHeaders["Content-Length"])
        val slice = partial.data.use { it.readBytes() }
        assertArrayEquals(content.copyOfRange(100, 200), slice)

        val badRange = mediaBridge.serveMediaStream(resolved.entry, "bytes=5000-6000")
        assertEquals(416, badRange.statusCode)
    }

    @Test
    fun documentFormatter_formatsJsonXmlCsvAndBoundsText() {
        val prettyJson = LocalDocumentFormatter.formatJson("""{"name":"Growzer","segments":8}""")
        assertTrue(prettyJson.contains("\n"))
        assertTrue(prettyJson.contains("\"name\": \"Growzer\""))

        val prettyXml = LocalDocumentFormatter.formatXml("<root><item id=\"1\">ok</item></root>")
        assertTrue(prettyXml.contains("  <item"))

        val csvRows = LocalDocumentFormatter.parseCsv("Name,Value\n\"Growzer, App\",8\nTest,16")
        assertEquals(3, csvRows.size)
        assertEquals("Growzer, App", csvRows[1][0])
        assertEquals("16", csvRows[2][1])

        val largeBytes = "a".repeat(2048).toByteArray()
        val bounded = LocalDocumentFormatter.readBoundedUtf8(ByteArrayInputStream(largeBytes), maxBytes = 512)
        assertTrue(bounded.truncated)
        assertEquals(512, bounded.bytesRead)
        assertFalse(bounded.content.length > 512)
    }

    @Test
    fun auditRegressions_traversalPseudoFsUtf8TruncationAndXmlEscaping() {
        // Double-encoded and mixed traversal + kernel pseudo-fs
        assertTrue(resolver.resolve("file:///storage/emulated/0/%252e%252e/secret.txt") is LocalFileAccessResult.Denied)
        assertTrue(resolver.resolve("file:///storage/emulated/0/.%2e/secret.txt") is LocalFileAccessResult.Denied)
        assertTrue(resolver.resolve("file:///storage/emulated/0/%2e./secret.txt") is LocalFileAccessResult.Denied)
        assertTrue(resolver.resolve("file:///proc/self/environ") is LocalFileAccessResult.Denied)
        assertTrue(resolver.resolve("file:///sys/kernel/notes") is LocalFileAccessResult.Denied)

        // Internal fallback downloads dir is allowed, sibling private files stay blocked
        val internalDownloads = File(context.filesDir, "downloads").apply { mkdirs() }
        val allowed = File(internalDownloads, "ok.txt").apply { writeText("safe") }
        assertTrue(resolver.resolve(allowed.toURI().toString()) is LocalFileAccessResult.Ready)
        allowed.delete()

        // XML attribute escaping prevents malformed output
        val escaped = LocalDocumentFormatter.formatXml("<item name=\"a&amp;b\" note=\"x&lt;y\">ok</item>")
        assertTrue(escaped.contains("name=\"a&amp;b\""))
        assertTrue(escaped.contains("note=\"x&lt;y\""))

        // Bounded UTF-8 truncation trims incomplete trailing multibyte sequences (no U+FFFD)
        val euro = "€" // 3 UTF-8 bytes
        val multibyte = ("a" + euro.repeat(10)).toByteArray(Charsets.UTF_8)
        val cut = LocalDocumentFormatter.readBoundedUtf8(ByteArrayInputStream(multibyte), maxBytes = 5)
        assertTrue(cut.truncated)
        assertFalse("Must not emit replacement character on split UTF-8 char", cut.content.contains('\uFFFD'))
        assertEquals("a€", cut.content)
    }

    @Test
    fun mediaCapabilityDetector_recommendsNativeMedia3ForContainerAndUnsupportedCodecs() {
        val mkv = com.example.localfile.LocalFileEntry(
            uriString = "content://doc/movie.mkv",
            displayName = "movie.mkv",
            mimeType = "video/x-matroska",
            category = LocalFileCategory.VIDEO,
            sizeBytes = 1000L,
            sourceType = com.example.localfile.LocalFileSourceType.SAF_PICKER
        )
        assertEquals(
            com.example.localfile.MediaRendererTarget.NATIVE_MEDIA3,
            com.example.localfile.MediaCapabilityDetector.evaluate(mkv) { true }.recommendedRenderer
        )

        val flac = mkv.copy(displayName = "song.flac", mimeType = "audio/flac", category = LocalFileCategory.AUDIO)
        assertEquals(
            com.example.localfile.MediaRendererTarget.NATIVE_MEDIA3,
            com.example.localfile.MediaCapabilityDetector.evaluate(flac) { true }.recommendedRenderer
        )

        val mp4 = mkv.copy(displayName = "clip.mp4", mimeType = "video/mp4", category = LocalFileCategory.VIDEO)
        assertEquals(
            com.example.localfile.MediaRendererTarget.WEBVIEW_HTML5,
            com.example.localfile.MediaCapabilityDetector.evaluate(mp4) { true }.recommendedRenderer
        )

        val unknownCodec = mkv.copy(displayName = "clip.custom", mimeType = "video/x-custom", category = LocalFileCategory.VIDEO)
        assertEquals(
            com.example.localfile.MediaRendererTarget.NATIVE_MEDIA3,
            com.example.localfile.MediaCapabilityDetector.evaluate(unknownCodec) { false }.recommendedRenderer
        )
    }

    @Test
    fun mediaBridge_enforcesSecurityHeadersAndExposesNativeFallbackAction() {
        val downloadsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!.apply { mkdirs() }
        val mediaFile = File(downloadsDir, "clip.mp4").apply { writeBytes(ByteArray(128)) }
        val resolved = resolver.resolve(mediaFile.toURI().toString()) as LocalFileAccessResult.Ready
        val session = storageManager.registerMediaSession(resolved.entry)

        val crossSiteReq = object : android.webkit.WebResourceRequest {
            override fun getUrl(): android.net.Uri = android.net.Uri.parse(session.mediaStreamUrl)
            override fun isForMainFrame(): Boolean = false
            override fun isRedirect(): Boolean = false
            override fun hasGesture(): Boolean = false
            override fun getMethod(): String = "GET"
            override fun getRequestHeaders(): Map<String, String> = mapOf("Sec-Fetch-Site" to "cross-site")
        }
        assertEquals(403, mediaBridge.intercept(crossSiteReq)?.statusCode)

        val playerReq = object : android.webkit.WebResourceRequest {
            override fun getUrl(): android.net.Uri = android.net.Uri.parse(session.playerUrl)
            override fun isForMainFrame(): Boolean = true
            override fun isRedirect(): Boolean = false
            override fun hasGesture(): Boolean = true
            override fun getMethod(): String = "GET"
            override fun getRequestHeaders(): Map<String, String> = mapOf("Sec-Fetch-Site" to "same-origin")
        }
        val playerResp = mediaBridge.intercept(playerReq)!!
        assertEquals(200, playerResp.statusCode)
        assertEquals("nosniff", playerResp.responseHeaders["X-Content-Type-Options"])
        assertEquals("DENY", playerResp.responseHeaders["X-Frame-Options"])
        assertEquals("no-referrer", playerResp.responseHeaders["Referrer-Policy"])
        val html = playerResp.data.use { String(it.readBytes(), Charsets.UTF_8) }
        assertTrue(html.contains("growzer-player://native/${session.token}"))
        assertTrue(html.contains("WebView cannot decode this media format"))
        mediaFile.delete()
    }
}
