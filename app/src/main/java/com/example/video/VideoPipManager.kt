package com.example.video

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure PiP aspect-ratio calculation and API-version-guarded PictureInPictureParams builder.
 */
object PipParamsHelper {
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

    fun buildParams(state: PipVideoState): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val (num, den) = computeAspectRatio(state.videoWidth, state.videoHeight)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(num, den))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(state.shouldAutoEnterOnLeave)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    fun updateActivityPipParams(activity: Activity, state: PipVideoState) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupported(activity)) return
        val params = buildParams(state) ?: return
        try {
            activity.setPictureInPictureParams(params)
        } catch (_: IllegalStateException) {
            // Activity may be finishing or in invalid state during transitions
        } catch (_: IllegalArgumentException) {
            // Fallback safe 16:9 if OEM rejected a boundary ratio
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

    fun enterPip(activity: Activity, state: PipVideoState): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isPipSupported(activity)) return false
        val params = buildParams(state) ?: return false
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
 * Generates an event-driven (zero continuous polling) HTML5 video observer script
 * that reports real playback state and video dimensions over a nonce-gated native bridge.
 * Gracefully detects cross-origin iframes without falsely asserting playback access.
 */
object VideoPipScriptBuilder {
    const val BRIDGE_NAME = "GrowzerVideoPipBridge"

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
              var score = (isPlaying ? 10000000 : 0) + area;
              if (score > bestScore && (area >= 6400 || isPlaying || v.videoWidth > 0)) {
                best = v;
                bestScore = score;
              }
            }
            return best;
          }

          function hasCrossOriginVideoIframe() {
            var frames = document.querySelectorAll('iframe');
            for (var i = 0; i < frames.length; i++) {
              var src = (frames[i].getAttribute('src') || '').toLowerCase();
              if (!src) continue;
              if (src.indexOf('youtube.com/embed') !== -1 ||
                  src.indexOf('player.vimeo.com') !== -1 ||
                  src.indexOf('dailymotion.com/embed') !== -1 ||
                  src.indexOf('twitch.tv') !== -1 ||
                  src.indexOf('streamable.com') !== -1) {
                return true;
              }
            }
            return false;
          }

          function emit() {
            var v = pickPrimaryVideo();
            var hasVideo = !!v;
            var playing = !!(v && !v.paused && !v.ended && v.readyState >= 2);
            var w = (v && v.videoWidth > 0) ? v.videoWidth : (v ? Math.round(v.getBoundingClientRect().width) : 0);
            var h = (v && v.videoHeight > 0) ? v.videoHeight : (v ? Math.round(v.getBoundingClientRect().height) : 0);
            var crossOrigin = !hasVideo && hasCrossOriginVideoIframe();
            var key = [hasVideo, playing, w, h, crossOrigin].join('|');
            if (key === lastPayload) return;
            lastPayload = key;
            try {
              __bridge.reportVideoState(__tok, hasVideo, playing, w, h, crossOrigin);
            } catch (e) {}
          }

          function attachVideo(v) {
            if (!v || observed.has(v)) return;
            observed.add(v);
            var events = ['play', 'playing', 'pause', 'ended', 'loadedmetadata', 'resize', 'emptied'];
            for (var i = 0; i < events.length; i++) {
              v.addEventListener(events[i], emit, { passive: true });
            }
          }

          function scanVideos() {
            var videos = document.querySelectorAll('video');
            for (var i = 0; i < videos.length; i++) attachVideo(videos[i]);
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
              }, 260);
            }
          });
          if (document.documentElement || document.body) {
            mo.observe(document.documentElement || document.body, { childList: true, subtree: true });
          }
          document.addEventListener('fullscreenchange', emit, { passive: true });
          document.addEventListener('webkitfullscreenchange', emit, { passive: true });
          scanVideos();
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
