# Changelog

All notable changes to Growzer Browser are documented in this file.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

### Added
- Introduced an independent, IDM-inspired advanced download engine (`com.example.downloads`) built on standard HTTP Range requests.
- Added server capability detection using HTTP `HEAD` with a 1-byte `Range: bytes=0-0` `GET` fallback, capturing `Content-Length`, `Accept-Ranges`, `ETag`, `Last-Modified`, `Content-Disposition`, redirects, auth challenges, and optional checksum headers (`X-Checksum-Sha256`, `Digest`, `Content-MD5`).
- Added dynamic exact byte-offset file segmentation supporting configurable 4/8/12/16 connections (default 8, max 16) with mid-download tail splitting of the largest remaining range and minimum segment size guards.
- Added persistent Room v4 storage (`download_tasks` and `download_segments` via `MIGRATION_3_4`) with transactional metadata checkpoints and a single random-access `.growzerpart` temporary file using concurrent positional `FileChannel` writes.
- Added intelligent Pause and Resume with `If-Range` / `ETag` / `Last-Modified` / `Content-Length` revalidation so valid downloaded bytes are preserved and incompatible remote resources are never merged.
- Added automatic damaged-segment detection (`Content-Range` mismatch, short reads, I/O errors, or `INVALID` state) and range-only replacement with retry backoff without restarting valid completed segments.
- Added launch-time crash/process-termination recovery (`restoreUnfinishedDownloads()`) reconciling persisted offsets with the physical `.growzerpart` file.
- Added final byte-coverage verification, size verification, optional server checksum verification, and atomic rename to the final destination file.
- Added `DownloadForegroundService` (`foregroundServiceType="dataSync"`) so active downloads continue across tab switches and app minimization.
- Upgraded `DownloadsSheet` with live speed, ETA, active connection counts, multi-segment progress bar visualization, expandable per-segment byte-range details, connection selector chips, Retry, Share, Open, and SAF local file picker controls.
- Added direct local file navigation for `file://` and authorized `content://` URIs with percent-decoding (spaces and special characters), path traversal checks, and private app storage confinement.
- Added local media playback (MP4, WebM, 3GP, and runtime-dependent MKV/MOV video; MP3, WAV, OGG, M4A, AAC, FLAC, OPUS audio) via a token-gated virtual HTTPS origin (`LocalMediaServerBridge`) with true HTTP `Range` / `206 Partial Content` streaming while keeping global WebView `allowFileAccess` disabled.
- Added built-in local document viewers (`LocalFileViewerSheet`) for PDF (native `PdfRenderer` with zoom), TXT, CSV (scrollable table + raw toggle), JSON (formatted + raw), XML (formatted + raw), and sandboxed HTML/HTM (JS off by default with opt-in toggle and blocked external/file requests).
- Added Android Storage Access Framework (`ActivityResultContracts.OpenDocument`) integration with persistable read URI permissions and clear error states for denied, missing, or unsupported files.
- Added hybrid local media playback combining WebView HTML5 media with an AndroidX Media3 ExoPlayer native fallback (`MediaCapabilityDetector` + `NativeMediaPlayerView`), supporting automatic renderer selection for MKV/MOV/FLAC and unsupported codecs, audio focus management, lifecycle-aware pause/release, playback speed, aspect-ratio toggle, fullscreen controls, and actionable switching between WebView, Native Player, and external apps.
- Added a modular **Download Storage Manager** (`com.example.downloads.storage`) supporting configurable destinations: Default Growzer Storage (`Download/Growzer/Downloads/` on API 29+ scoped storage or `Growzer/Downloads/` on legacy permitted storage), Android Public Downloads (`Download/`), and custom SAF directories (including SD cards) without requesting `MANAGE_EXTERNAL_STORAGE`.
- Added multi-signal automatic file categorization (`DownloadFileCategorizer`) sorting completed files into `Archive/`, `Media/`, `Picture/`, and `Other/` folders using MIME type, `Content-Disposition` (including RFC 5987 UTF-8), URL-decoded filename/extension, server `Content-Type`, and safe `Other` fallback for unknown or ambiguous files.
- Added optional, user-authorized migration for completed legacy downloads from app-specific storage into the selected destination with duplicate-safe renaming, byte-size verification, database rollback safety, and delete-only-after-confirm protection.
- Added storage management UI (`DownloadStorageCard`, destination picker, storage info dialog, migration confirmation/summary banner) and category filter chips (`All Downloads`, `Archive`, `Media`, `Picture`, `Other`) inside `DownloadsSheet` while preserving segmented controls and history details.
- Added Room v5 (`MIGRATION_4_5`) download storage metadata columns (`category`, `storageMode`, `displayPath`, `targetTreeUri`, `publishError`, `isPendingPublish`) and DataStore persistence for download storage settings.

### Changed
- Extended `UrlUtils` with `InputScheme` classification (`HTTP`, `HTTPS`, `FILE`, `CONTENT`, `INTERNAL`, `SEARCH`), `isLocalFileUri()`, `decodeLocalDisplayName()`, and `file:/` handling in `normalizeInput()` while preserving existing website and search normalization.
- Upgraded `DownloadCoordinator` and `AdvancedDownloadEngine` to stage incomplete `.growzerpart` files privately under `.growzer_staging/`, publish verified files through `DownloadStorageManager` (via `MediaStore.Downloads` on API 29+, `DocumentsContract` for SAF, or direct file backend on permitted legacy storage), preserve verified temp files with zero-redownload Retry Save on publish failures, and handle `content://` URIs cleanly for open, share, and delete operations.
- Added a Download Storage shortcut row inside `SettingsSheet` linking directly to download storage management.
- Updated `GrowzerAddressBar` to display a local-file indicator for `file://`, `content://`, and virtual local media sessions.
- Updated `AndroidManifest.xml` with `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, and the `dataSync` foreground service declaration (no broad storage permissions requested).
- Updated `LocalPdfViewer` to open `PdfRenderer` asynchronously on `Dispatchers.IO`, cache rendered pages via a bounded `LruCache`, add Previous/Next page navigation, and use `BoxWithConstraints` for viewport-aware horizontal zoom panning.
- Updated `DownloadForegroundService` to throttle updates via `NotificationManager.notify()` while active and use `android.R.drawable.stat_sys_download` instead of a PiP pause icon.

### Fixed
- Fixed API 24/25 compatibility crashes (`NoClassDefFoundError`) by guarding `java.nio.file.Files.move` behind an API 26 check in `RandomAccessTempStorage` and replacing `java.util.Base64` in `SegmentValidator` with a pure-Kotlin RFC-4648 decoder.
- Fixed remote-to-local navigation exposure by blocking remote `http`/`https` pages from navigating or redirecting to `file://`, `content://`, or `local-media.growzer.invalid`, and rejecting cross-site `Sec-Fetch-Site` / foreign `Origin` requests on the virtual local media bridge.
- Fixed dead-end SAF/external error buttons across `LocalPdfViewer`, `LocalTextViewer`, `LocalCsvViewer`, and `LocalHtmlSandboxViewer`, and replaced generic codec/storage errors with actionable recovery actions.
- Fixed `WebView` memory leak in `LocalHtmlSandboxViewer` via `onRelease` cleanup and restricted intercepted `data:` subresources to `data:image/`.
- Fixed `openLocalExternally()` crashes when sharing non-`FileProvider` `file://` URIs by decoding paths safely and guiding users to re-select external files via SAF.
- Fixed `LocalFileResolver` to reject double-encoded/mixed traversal sequences and kernel pseudo-filesystems (`/proc/`, `/sys/`, `/dev/`) and support non-seekable `content://` fallback checks.
- Fixed `LocalDocumentFormatter` to trim incomplete trailing UTF-8 multibyte bytes on bounded truncation, disable XML `DOCDECL` processing, and escape attribute values when formatting XML.
- Fixed `AndroidWebViewVendor` to explicitly disable legacy `allowFileAccessFromFileURLs` and `allowUniversalAccessFromFileURLs` alongside `allowFileAccess = false`.
- Fixed cross-origin `Cookie` leakage on download redirects by tagging origin hosts in `ServerCapabilityDetector` and stripping `Cookie` on host changes in `DownloadCoordinator`.
- Fixed `DynamicSegmentScheduler` to remove unused temporary allocation during segment reconciliation.
- Fixed `LocalMediaServerBridge` non-seekable stream skip loop to guard against stalled reads.
- Fixed `UrlUtils.sanitizeFileName` to strip control characters, `..`, and leading dots.
- Fixed completed downloads being stuck inside private `Android/data/` storage and prevented silent overwrites of existing filenames during publishing or legacy migration.
- Prevented global WebView file access exposure when opening local media and HTML documents by serving media through a token-gated virtual origin and rendering HTML inside a sandboxed viewer.
- Prevented stale or incompatible remote bytes from being merged into resumed downloads when a server's `ETag`, `Last-Modified`, or `Content-Length` changes.

## [1.0] - 2026-12-31

### Added
- Universal Advertisement, Popup & Intrusive Content Protection Engine (Automatic, Manual, and Smart modes).
- Browser-level Private DNS (DoH/DoT) & Control D integration with local loopback proxy bridge and DNS diagnostics.
- Modular Ad Blocking & Filter Subscription Engine with Room v3 persistence and Privacy Dashboard metrics.
- Native Userscript Manager with nonce-gated bridge, permission review dialog, and isolated storage.
- Customizable homepage dashboard, top/bottom address bar placement, and floating 3-page action menu.
- Smart tab closing, parent-tab back navigation, and order-preserving session persistence.
- Native video-focused Picture-in-Picture isolation with `RemoteAction` play/pause controls.
- Hardened APK/AAB signing verification workflow and automated release patch catalog.
- Comprehensive functional audit report and targeted reliability fixes (`NetworkErrorClassifier`, sinkhole `403` accounting, `clearProxyOverride` shutdown ordering, QR scanner lifecycle/YUV stride fixes, and `DOCUMENT_IDLE` navigation guard).
