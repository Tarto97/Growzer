package com.example.video

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import com.example.R
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.math.roundToInt

/**
 * Pure PiP aspect-ratio calculation, source-rect computation, native RemoteAction builder,
 * and API-version-guarded PictureInPictureParams builder.
 */
object PipParamsHelper {
    const val ACTION_PIP_TOGGLE_PLAY = "com.example.growzer.ACTION_PIP_TOGGLE_PLAY"
    private const val REQUEST_CODE_TOGGLE_PLAY = 9411
    private const val MIN_RATIO = 1.0 / 2.39
    private const val MAX_RATIO = 2.39

    fun isPipSupported(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return try {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Clamps raw video dimensions to Android's valid PiP aspect ratio range [1/2.39, 2.39/1].
     * Defaults to 16:9 when dimensions are invalid or zero.
     */
    fun computeAspectRatio(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 16 to 9
        val ratio = width.toDouble() / height.toDouble()
        return when {
            !ratio.isFinite() || ratio <= 0.0 -> 16 to 9
            ratio < MIN_RATIO -> 100 to 239
            ratio > MAX_RATIO -> 239 to 100
            else -> width.coerceAtMost(2390) to height.coerceAtMost(2390)
        }
    }

    /**
     * Converts a CSS-viewport video rect into a clamped Android window/screen Rect
     * for smooth PictureInPictureParams sourceRectHint animation.
     */
    fun computeSourceRectHint(
        videoRect: PipVideoRect,
        webViewLeftPx: Int,
        webViewTopPx: Int,
        webViewWidthPx: Int,
        webViewHeightPx: Int
    ): Rect? {
        if (!videoRect.isValid || webViewWidthPx <= 0 || webViewHeightPx <= 0) return null
        val scaleX = webViewWidthPx.toFloat() / videoRect.viewportWidth
        val scaleY = webViewHeightPx.toFloat() / videoRect.viewportHeight
        val l = (webViewLeftPx + videoRect.left * scaleX).roundToInt()
            .coerceIn(webViewLeftPx, webViewLeftPx + webViewWidthPx)
        val t = (webViewTopPx + videoRect.top * scaleY).roundToInt()
            .coerceIn(webViewTopPx, webViewTopPx + webViewHeightPx)
        val r = (webViewLeftPx + videoRect.right * scaleX).roundToInt()
            .coerceIn(l, webViewLeftPx + webViewWidthPx)
        val b = (webViewTopPx + videoRect.bottom * scaleY).roundToInt()
            .coerceIn(t, webViewTopPx + webViewHeightPx)
        return if (r - l >= 48 && b - t >= 48) Rect(l, t, r, b) else null
    }

    private fun buildPlaybackRemoteAction(context: Context, isPlaying: Boolean): RemoteAction? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val intent = Intent(ACTION_PIP_TOGGLE_PLAY).apply {
            setPackage(context.packageName)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_TOGGLE_PLAY,
            intent,
            flags
        )
        val iconRes = if (isPlaying) R.drawable.ic_pip_pause else R.drawable.ic_pip_play
        val title = context.getString(if (isPlaying) R.string.pip_action_pause else R.string.pip_action_play)
        val desc = context.getString(R.string.pip_action_toggle_desc)
        return RemoteAction(Icon.createWithResource(context, iconRes), title, desc, pendingIntent)
    }

    fun buildParams(
        context: Context,
        state: PipVideoState,
        sourceRectHint: Rect? = null
    ): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val (num, den) = computeAspectRatio(state.videoWidth, state.videoHeight)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(num, den))
        buildPlaybackRemoteAction(context, state.isPlaying)?.let { action ->
            builder.setActions(listOf(action))
        }
        if (sourceRectHint != null && !state.isInPipMode) {
            builder.setSourceRectHint(sourceRectHint)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(state.shouldAutoEnterOnLeave)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    fun updateActivityPipParams(
        activity: Activity,
        state: PipVideoState,
        sourceRectHint: Rect? = null
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupported(activity)) return
        val params = buildParams(activity, state, sourceRectHint) ?: return
        try {
            activity.setPictureInPictureParams(params)
        } catch (_: IllegalStateException) {
            // Activity may be finishing or transitioning
        } catch (_: IllegalArgumentException) {
            try {
                val safe = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                activity.setPictureInPictureParams(safe)
            } catch (_: Throwable) {
                // Ignore safely
            }
        }
    }

    fun enterPip(
        activity: Activity,
        state: PipVideoState,
        sourceRectHint: Rect? = null
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupported(activity)) return false
        val params = buildParams(activity, state, sourceRectHint) ?: return false
        return try {
            activity.enterPictureInPictureMode(params)
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}

/**
 * Generates event-driven (zero continuous polling) HTML5 video observer, pure-video DOM isolation,
 * restore, and playback-control scripts over a nonce-gated native bridge.
 *
 * Isolation keeps the live <video> element in its exact DOM node (preserving MSE buffers, audio,
 * playback position, and DRM/EME sessions without reloading or extracting streams) while breaking
 * ancestor transform/overflow/stacking traps and hiding all webpage navigation and controls.
 */
object VideoPipScriptBuilder {
    const val BRIDGE_NAME = "GrowzerVideoPipBridge"
    const val ISOLATION_STYLE_ID = "__growzer_pip_style"
    const val PIP_MODE_ATTR = "data-growzer-pip-mode"

    fun buildObserverScript(token: String): String = """
        (function() {
          'use strict';
          var __tok = ${JSONObject.quote(token)};
          var __bridge = window.$BRIDGE_NAME;
          if (!__bridge || !__bridge.reportVideoState) return;
          if (window.__growzerPipInstalled) {
            if (window.__growzerPipEmit) window.__growzerPipEmit();
            return;
          }
          window.__growzerPipInstalled = true;

          var observed = new WeakSet();
          var lastPayload = '';

          function pickPrimaryVideo() {
            var videos = document.querySelectorAll('video');
            var best = null;
            var bestScore = -1;
            for (var i = 0; i < videos.length; i++) {
              var v = videos[i];
              var rect = v.getBoundingClientRect();
              var area = Math.max(0, rect.width * rect.height);
              var isPlaying = !v.paused && !v.ended && v.readyState >= 2;
              var score = (isPlaying ? 10000000 : 0) + area + (v.videoWidth > 0 ? 1000 : 0);
              if (score > bestScore && (area >= 6400 || isPlaying || v.videoWidth > 0)) {
                best = v;
                bestScore = score;
              }
            }
            return best;
          }
          window.__growzerPickPrimaryVideo = pickPrimaryVideo;

          function hasCrossOriginVideoIframe() {
            var frames = document.querySelectorAll('iframe');
            for (var i = 0; i < frames.length; i++) {
              var f = frames[i];
              var src = (f.getAttribute('src') || '').toLowerCase();
              if (src && (
                  src.indexOf('youtube.com/embed') !== -1 ||
                  src.indexOf('youtube-nocookie.com/embed') !== -1 ||
                  src.indexOf('player.vimeo.com') !== -1 ||
                  src.indexOf('dailymotion.com/embed') !== -1 ||
                  src.indexOf('twitch.tv') !== -1 ||
                  src.indexOf('streamable.com') !== -1 ||
                  src.indexOf('player.') !== -1)) {
                return true;
              }
              var rect = f.getBoundingClientRect();
              if (rect.width >= 160 && rect.height >= 90) {
                try {
                  var doc = f.contentDocument;
                  if (!doc) return true;
                } catch (err) {
                  return true;
                }
              }
            }
            return false;
          }

          function emit() {
            var v = pickPrimaryVideo();
            var hasVideo = !!v;
            var playing = !!(v && !v.paused && !v.ended && v.readyState >= 2);
            var rect = v ? v.getBoundingClientRect() : null;
            var w = (v && v.videoWidth > 0) ? v.videoWidth : (rect ? Math.round(rect.width) : 0);
            var h = (v && v.videoHeight > 0) ? v.videoHeight : (rect ? Math.round(rect.height) : 0);
            var crossOrigin = !hasVideo && hasCrossOriginVideoIframe();
            var isDrm = !!(v && v.mediaKeys);
            var rL = rect ? Math.round(rect.left) : 0;
            var rT = rect ? Math.round(rect.top) : 0;
            var rR = rect ? Math.round(rect.right) : 0;
            var rB = rect ? Math.round(rect.bottom) : 0;
            var vw = Math.round(window.innerWidth || document.documentElement.clientWidth || 0);
            var vh = Math.round(window.innerHeight || document.documentElement.clientHeight || 0);
            var key = [hasVideo, playing, w, h, crossOrigin, isDrm, rL, rT, rR, rB, vw, vh].join('|');
            if (key === lastPayload) return;
            lastPayload = key;
            try {
              if (__bridge.reportVideoStateV2) {
                __bridge.reportVideoStateV2(__tok, hasVideo, playing, w, h, crossOrigin, isDrm, rL, rT, rR, rB, vw, vh);
              } else {
                __bridge.reportVideoState(__tok, hasVideo, playing, w, h, crossOrigin);
              }
            } catch (e) {}
          }

          function attachVideo(v) {
            if (!v || observed.has(v)) return;
            observed.add(v);
            var events = [
              'play', 'playing', 'pause', 'ended', 'loadedmetadata',
              'loadeddata', 'canplay', 'resize', 'emptied', 'seeked',
              'webkitpresentationmodechanged', 'enterpictureinpicture', 'leavepictureinpicture'
            ];
            for (var i = 0; i < events.length; i++) {
              v.addEventListener(events[i], emit, { passive: true });
            }
          }

          function scanVideos() {
            var videos = document.querySelectorAll('video');
            for (var i = 0; i < videos.length; i++) attachVideo(videos[i]);
            if (document.documentElement && document.documentElement.getAttribute('$PIP_MODE_ATTR') === '1') {
              if (window.__growzerReapplyPipIsolation) window.__growzerReapplyPipIsolation();
            }
            emit();
          }

          window.__growzerPipEmit = scanVideos;

          var scheduled = false;
          var mo = new MutationObserver(function(mutations) {
            var found = false;
            for (var i = 0; i < mutations.length && !found; i++) {
              var added = mutations[i].addedNodes;
              for (var j = 0; j < added.length; j++) {
                var n = added[j];
                if (n && n.nodeType === 1 && (n.tagName === 'VIDEO' || n.tagName === 'IFRAME' || (n.querySelector && n.querySelector('video')))) {
                  found = true;
                  break;
                }
              }
            }
            if (found && !scheduled) {
              scheduled = true;
              setTimeout(function() {
                scheduled = false;
                scanVideos();
              }, 220);
            }
          });
          if (document.documentElement || document.body) {
            mo.observe(document.documentElement || document.body, { childList: true, subtree: true });
          }
          document.addEventListener('fullscreenchange', emit, { passive: true });
          document.addEventListener('webkitfullscreenchange', emit, { passive: true });
          document.addEventListener('yt-navigate-finish', function() { setTimeout(scanVideos, 200); }, { passive: true });
          window.addEventListener('popstate', function() { setTimeout(scanVideos, 150); }, { passive: true });
          window.addEventListener('hashchange', function() { setTimeout(scanVideos, 150); }, { passive: true });
          window.addEventListener('resize', emit, { passive: true });
          scanVideos();
        })();
    """.trimIndent()

    /**
     * Isolates only the primary HTML5 <video> element inside the WebView viewport
     * without moving, cloning, or reloading the video DOM node.
     * Clears ancestor CSS transform/overflow/contain/z-index traps (e.g. YouTube mobile)
     * and hides every unrelated header, menu, thumbnail, comment, and control overlay.
     */
    fun buildIsolateVideoScript(): String = """
        (function() {
          'use strict';
          function pickVideo() {
            if (window.__growzerPickPrimaryVideo) return window.__growzerPickPrimaryVideo();
            var videos = document.querySelectorAll('video');
            var best = null;
            var bestScore = -1;
            for (var i = 0; i < videos.length; i++) {
              var v = videos[i];
              var rect = v.getBoundingClientRect();
              var area = Math.max(0, rect.width * rect.height);
              var isPlaying = !v.paused && !v.ended && v.readyState >= 2;
              var score = (isPlaying ? 10000000 : 0) + area + (v.videoWidth > 0 ? 1000 : 0);
              if (score > bestScore && (area >= 6400 || isPlaying || v.videoWidth > 0)) {
                best = v;
                bestScore = score;
              }
            }
            return best;
          }

          function clearTags() {
            var oldAnc = document.querySelectorAll('[data-growzer-pip-ancestor]');
            for (var i = 0; i < oldAnc.length; i++) oldAnc[i].removeAttribute('data-growzer-pip-ancestor');
            var oldVid = document.querySelectorAll('[data-growzer-pip-video]');
            for (var j = 0; j < oldVid.length; j++) oldVid[j].removeAttribute('data-growzer-pip-video');
          }

          function ensureStyle() {
            if (document.getElementById('$ISOLATION_STYLE_ID')) return;
            var style = document.createElement('style');
            style.id = '$ISOLATION_STYLE_ID';
            style.textContent = [
              'html[$PIP_MODE_ATTR="1"], html[$PIP_MODE_ATTR="1"] body {',
              '  margin: 0 !important;',
              '  padding: 0 !important;',
              '  width: 100vw !important;',
              '  height: 100vh !important;',
              '  max-width: 100vw !important;',
              '  max-height: 100vh !important;',
              '  overflow: hidden !important;',
              '  background: #000000 !important;',
              '}',
              'html[$PIP_MODE_ATTR="1"] body * {',
              '  visibility: hidden !important;',
              '}',
              'html[$PIP_MODE_ATTR="1"] [data-growzer-pip-ancestor="1"] {',
              '  position: static !important;',
              '  transform: none !important;',
              '  -webkit-transform: none !important;',
              '  filter: none !important;',
              '  perspective: none !important;',
              '  contain: none !important;',
              '  clip: auto !important;',
              '  clip-path: none !important;',
              '  mask: none !important;',
              '  -webkit-mask: none !important;',
              '  backdrop-filter: none !important;',
              '  -webkit-backdrop-filter: none !important;',
              '  overflow: visible !important;',
              '  z-index: auto !important;',
              '  visibility: visible !important;',
              '  opacity: 1 !important;',
              '  background: transparent !important;',
              '  width: auto !important;',
              '  height: auto !important;',
              '  max-width: none !important;',
              '  max-height: none !important;',
              '  min-width: 0 !important;',
              '  min-height: 0 !important;',
              '  margin: 0 !important;',
              '  padding: 0 !important;',
              '  border: 0 !important;',
              '  top: auto !important;',
              '  left: auto !important;',
              '  right: auto !important;',
              '  bottom: auto !important;',
              '}',
              'html[$PIP_MODE_ATTR="1"] [data-growzer-pip-video="1"] {',
              '  visibility: visible !important;',
              '  opacity: 1 !important;',
              '  display: block !important;',
              '  position: fixed !important;',
              '  top: 0 !important;',
              '  left: 0 !important;',
              '  right: 0 !important;',
              '  bottom: 0 !important;',
              '  width: 100vw !important;',
              '  height: 100vh !important;',
              '  max-width: 100vw !important;',
              '  max-height: 100vh !important;',
              '  min-width: 0 !important;',
              '  min-height: 0 !important;',
              '  margin: 0 !important;',
              '  padding: 0 !important;',
              '  transform: none !important;',
              '  -webkit-transform: none !important;',
              '  object-fit: contain !important;',
              '  background: #000000 !important;',
              '  z-index: 2147483647 !important;',
              '  pointer-events: none !important;',
              '}',
              'html[$PIP_MODE_ATTR="1"] video::backdrop { background: #000000 !important; }',
              'html[$PIP_MODE_ATTR="1"] .ytp-chrome-top, html[$PIP_MODE_ATTR="1"] .ytp-chrome-bottom,',
              'html[$PIP_MODE_ATTR="1"] .player-controls-content, html[$PIP_MODE_ATTR="1"] .ytp-gradient-top,',
              'html[$PIP_MODE_ATTR="1"] .ytp-gradient-bottom, html[$PIP_MODE_ATTR="1"] .ytm-custom-control,',
              'html[$PIP_MODE_ATTR="1"] .ytp-watermark, html[$PIP_MODE_ATTR="1"] .ytp-ce-element {',
              '  display: none !important;',
              '  visibility: hidden !important;',
              '}'
            ].join('\n');
            (document.head || document.documentElement).appendChild(style);
          }

          function apply() {
            var v = pickVideo();
            if (!v) return 'no_video';
            if (!window.__growzerPipSavedScroll) {
              window.__growzerPipSavedScroll = { x: window.scrollX || 0, y: window.scrollY || 0 };
            }
            ensureStyle();
            clearTags();
            var p = v.parentElement;
            while (p && p !== document.documentElement && p !== document.body) {
              p.setAttribute('data-growzer-pip-ancestor', '1');
              p = p.parentElement;
            }
            v.setAttribute('data-growzer-pip-video', '1');
            document.documentElement.setAttribute('$PIP_MODE_ATTR', '1');
            return 'ok';
          }

          window.__growzerReapplyPipIsolation = apply;
          return apply();
        })();
    """.trimIndent()

    /**
     * Removes pure-video PiP isolation and restores the exact original webpage layout and scroll position.
     */
    fun buildRestorePageScript(): String = """
        (function() {
          'use strict';
          if (document.documentElement) {
            document.documentElement.removeAttribute('$PIP_MODE_ATTR');
          }
          var oldAnc = document.querySelectorAll('[data-growzer-pip-ancestor]');
          for (var i = 0; i < oldAnc.length; i++) oldAnc[i].removeAttribute('data-growzer-pip-ancestor');
          var oldVid = document.querySelectorAll('[data-growzer-pip-video]');
          for (var j = 0; j < oldVid.length; j++) oldVid[j].removeAttribute('data-growzer-pip-video');
          var style = document.getElementById('$ISOLATION_STYLE_ID');
          if (style && style.parentNode) style.parentNode.removeChild(style);
          if (window.__growzerPipSavedScroll) {
            try { window.scrollTo(window.__growzerPipSavedScroll.x, window.__growzerPipSavedScroll.y); } catch (e) {}
            window.__growzerPipSavedScroll = null;
          }
          if (window.__growzerPipEmit) {
            setTimeout(window.__growzerPipEmit, 80);
          }
          return 'restored';
        })();
    """.trimIndent()

    /**
     * Toggles playback on the actual HTML5 <video> element from native PiP controls.
     */
    fun buildTogglePlaybackScript(): String = """
        (function() {
          'use strict';
          var v = window.__growzerPickPrimaryVideo ? window.__growzerPickPrimaryVideo() : document.querySelector('video');
          if (!v) return 'none';
          if (v.paused || v.ended) {
            var p = v.play();
            if (p && p.catch) p.catch(function(){});
            return 'playing';
          } else {
            v.pause();
            return 'paused';
          }
        })();
    """.trimIndent()

    /**
     * Pauses all playing HTML5 <video> elements when the user explicitly dismisses the PiP window.
     */
    fun buildPausePlaybackScript(): String = """
        (function() {
          'use strict';
          var videos = document.querySelectorAll('video');
          for (var i = 0; i < videos.length; i++) {
            try {
              if (!videos[i].paused) videos[i].pause();
            } catch (e) {}
          }
          return 'paused';
        })();
    """.trimIndent()
}

/**
 * Generates and verifies a per-session nonce token for the video PiP JS bridge.
 */
class VideoPipTokenGuard {
    private val nonce: String = run {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        bytes.joinToString("") { "%02x".format(it) }
    }

    fun token(): String = nonce

    fun isValid(candidate: String): Boolean = MessageDigest.isEqual(
        nonce.toByteArray(StandardCharsets.UTF_8),
        candidate.toByteArray(StandardCharsets.UTF_8)
    )
}
