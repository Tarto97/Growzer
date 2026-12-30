package com.example.userscripts

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Sandboxed userscript runtime engine with per-script session nonce validation,
 * strict origin + permission checks, SSRF-guarded GM_xmlhttpRequest,
 * duplicate execution protection, SPA navigation support, and try/catch isolation.
 */
class UserscriptExecutionEngine(
    private val storageStore: UserscriptStorageStore,
    private val scope: CoroutineScope,
    private val httpClientProvider: () -> OkHttpClient,
    private val onRequestOpenTab: (originUrl: String, targetUrl: String, active: Boolean) -> Unit,
    private val onRequestDownload: (url: String, fileName: String?) -> Unit,
    private val onCopyClipboard: (text: String) -> Unit,
    private val onNotify: (title: String, message: String) -> Unit,
    private val onMenuCommandRegistered: (UserscriptMenuCommand) -> Unit,
    private val onScriptError: (scriptId: String, error: String) -> Unit,
    private val onScriptExecuted: (scriptId: String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val secureRandom = SecureRandom()

    @Volatile
    private var settings: UserscriptSettings = UserscriptSettings()

    @Volatile
    private var installedScripts: List<UserscriptRecord> = emptyList()

    // Per-script random nonce tokens so arbitrary page JS cannot invoke privileged bridge methods
    private val sessionTokens = ConcurrentHashMap<String, String>()
    // Current page URL per tab so native bridge validates origin independently of JS arguments
    private val tabUrls = ConcurrentHashMap<String, String>()

    fun updateState(scripts: List<UserscriptRecord>, newSettings: UserscriptSettings) {
        installedScripts = scripts
        settings = newSettings
        val activeIds = scripts.mapTo(mutableSetOf()) { it.id }
        sessionTokens.keys.retainAll(activeIds)
    }

    fun updateTabUrl(tabId: String, url: String) {
        tabUrls[tabId] = url
    }

    fun removeTab(tabId: String) {
        tabUrls.remove(tabId)
    }

    fun createBridge(tabId: String, webView: WebView): GrowzerUserscriptBridge {
        return GrowzerUserscriptBridge(tabId, webView)
    }

    fun tokenForScript(scriptId: String): String {
        return sessionTokens.computeIfAbsent(scriptId) { generateNonce() }
    }

    fun isValidToken(scriptId: String, candidate: String): Boolean {
        val expected = sessionTokens[scriptId] ?: return false
        return MessageDigest.isEqual(
            expected.toByteArray(StandardCharsets.UTF_8),
            candidate.toByteArray(StandardCharsets.UTF_8)
        )
    }

    fun matchingScriptsFor(url: String, runAt: UserscriptRunAt): List<UserscriptRecord> {
        val cfg = settings
        if (!cfg.globalEnabled) return emptyList()
        if (UserscriptParser.isUrlOnDisabledHost(url, cfg.disabledHosts)) return emptyList()
        return installedScripts.filter { script ->
            script.enabled &&
                script.metadata.runAt == runAt &&
                !UserscriptParser.isUrlOnDisabledHost(url, script.disabledHosts) &&
                UserscriptParser.matchesUrl(script.metadata, url, cfg.allowOnInternalPages)
        }
    }

    fun buildWrappedScript(record: UserscriptRecord, currentUrl: String): String {
        val token = tokenForScript(record.id)
        val initialStoreObj = JSONObject().apply {
            storageStore.getAllValues(record.id).forEach { (k, v) -> put(k, v) }
        }
        val infoObj = JSONObject().apply {
            put("scriptHandler", "Growzer Userscripts")
            put("version", "1.0.0")
            put("script", JSONObject().apply {
                put("name", record.metadata.name)
                put("namespace", record.metadata.namespace)
                put("version", record.metadata.version)
                put("description", record.metadata.description)
                put("author", record.metadata.author)
                put("matches", JSONArray(record.metadata.matches))
                put("grants", JSONArray(record.metadata.grants))
                put("runAt", record.metadata.runAt.id)
            })
        }
        val safeScriptId = JSONObject.quote(record.id)
        val safeToken = JSONObject.quote(token)
        val safeName = JSONObject.quote(record.metadata.name)
        val noFramesGuard = if (record.metadata.noFrames) {
            "if (window.top !== window.self) return;"
        } else ""

        return """
            (function() {
              'use strict';
              $noFramesGuard
              var __gid = $safeScriptId;
              var __gtok = $safeToken;
              var __gname = $safeName;
              var __gurl = ${JSONObject.quote(currentUrl)};
              window.__growzerExecutedScripts = window.__growzerExecutedScripts || {};
              var __gExecKey = __gid + '|' + location.href;
              if (window.__growzerExecutedScripts[__gExecKey]) return;
              window.__growzerExecutedScripts[__gExecKey] = true;

              var __bridge = window.$BRIDGE_NAME;
              var __cache = ${initialStoreObj};
              var __xhrCallbacks = {};
              window.__growzerXhrCb = window.__growzerXhrCb || function(cbId, eventType, payloadJson) {
                var cb = __xhrCallbacks[cbId];
                if (!cb) return;
                try {
                  var p = JSON.parse(payloadJson || '{}');
                  if (eventType === 'load' && cb.onload) cb.onload(p);
                  else if (eventType === 'error' && cb.onerror) cb.onerror(p);
                  else if (eventType === 'timeout' && cb.ontimeout) cb.ontimeout(p);
                } catch (e) {}
                delete __xhrCallbacks[cbId];
              };

              var GM_info = $infoObj;
              function GM_log() {
                try {
                  var args = Array.prototype.slice.call(arguments);
                  console.log('[Userscript:' + __gname + ']', args.join(' '));
                } catch (e) {}
              }
              function GM_getValue(key, defVal) {
                var raw = __cache[String(key)];
                if (raw === undefined) return defVal;
                try { return JSON.parse(raw); } catch (e) { return defVal; }
              }
              function GM_setValue(key, val) {
                var json = JSON.stringify(val === undefined ? null : val);
                __cache[String(key)] = json;
                if (__bridge && __bridge.gmSetValue) __bridge.gmSetValue(__gid, __gtok, String(key), json);
              }
              function GM_deleteValue(key) {
                delete __cache[String(key)];
                if (__bridge && __bridge.gmDeleteValue) __bridge.gmDeleteValue(__gid, __gtok, String(key));
              }
              function GM_listValues() {
                return Object.keys(__cache);
              }
              function GM_addStyle(css) {
                if (__bridge && __bridge.gmCanUse && !__bridge.gmCanUse(__gid, __gtok, 'style')) return null;
                var el = document.createElement('style');
                el.setAttribute('data-growzer-script', __gid);
                el.textContent = String(css || '');
                (document.head || document.documentElement).appendChild(el);
                return el;
              }
              function GM_registerMenuCommand(caption, fn) {
                var cmdId = 'cmd_' + Math.random().toString(36).slice(2);
                window.__growzerMenuHandlers = window.__growzerMenuHandlers || {};
                window.__growzerMenuHandlers[__gid + ':' + cmdId] = fn;
                if (__bridge && __bridge.gmRegisterMenuCommand) {
                  __bridge.gmRegisterMenuCommand(__gid, __gtok, cmdId, String(caption || 'Command'));
                }
                return cmdId;
              }
              function GM_notification(details, title, image, onClick) {
                var text = '';
                var t = __gname;
                if (typeof details === 'object' && details) {
                  text = String(details.text || '');
                  t = String(details.title || __gname);
                } else {
                  text = String(details || '');
                  if (title) t = String(title);
                }
                if (__bridge && __bridge.gmNotification) __bridge.gmNotification(__gid, __gtok, t, text);
              }
              function GM_openInTab(url, options) {
                var active = !(options && (options.active === false || options === true));
                if (__bridge && __bridge.gmOpenInTab) __bridge.gmOpenInTab(__gid, __gtok, String(url || ''), active);
                return { close: function() {}, closed: false };
              }
              function GM_setClipboard(text) {
                if (__bridge && __bridge.gmSetClipboard) __bridge.gmSetClipboard(__gid, __gtok, String(text || ''));
              }
              function GM_download(urlOrOpts, name) {
                var u = typeof urlOrOpts === 'object' && urlOrOpts ? String(urlOrOpts.url || '') : String(urlOrOpts || '');
                var fn = typeof urlOrOpts === 'object' && urlOrOpts ? String(urlOrOpts.name || '') : String(name || '');
                if (__bridge && __bridge.gmDownload) __bridge.gmDownload(__gid, __gtok, u, fn);
              }
              function GM_xmlhttpRequest(details) {
                if (!details || !details.url) return { abort: function() {} };
                var cbId = 'xhr_' + Date.now() + '_' + Math.random().toString(36).slice(2);
                __xhrCallbacks[cbId] = details;
                if (__bridge && __bridge.gmXmlHttpRequest) {
                  __bridge.gmXmlHttpRequest(__gid, __gtok, cbId, JSON.stringify({
                    method: details.method || 'GET',
                    url: String(details.url),
                    headers: details.headers || {},
                    data: details.data !== undefined ? String(details.data) : null,
                    timeout: details.timeout || 15000
                  }));
                }
                return { abort: function() { delete __xhrCallbacks[cbId]; } };
              }

              var GM = {
                info: GM_info,
                getValue: function(k, d) { return Promise.resolve(GM_getValue(k, d)); },
                setValue: function(k, v) { GM_setValue(k, v); return Promise.resolve(); },
                deleteValue: function(k) { GM_deleteValue(k); return Promise.resolve(); },
                listValues: function() { return Promise.resolve(GM_listValues()); },
                addStyle: function(css) { return Promise.resolve(GM_addStyle(css)); },
                registerMenuCommand: function(c, fn) { return Promise.resolve(GM_registerMenuCommand(c, fn)); },
                notification: function(d, t) { GM_notification(d, t); return Promise.resolve(); },
                openInTab: function(u, o) { return Promise.resolve(GM_openInTab(u, o)); },
                setClipboard: function(t) { GM_setClipboard(t); return Promise.resolve(); },
                download: function(u, n) { GM_download(u, n); return Promise.resolve(); },
                xmlHttpRequest: function(details) {
                  return new Promise(function(resolve, reject) {
                    var copy = Object.assign({}, details, {
                      onload: resolve,
                      onerror: reject,
                      ontimeout: reject
                    });
                    GM_xmlhttpRequest(copy);
                  });
                }
              };

              try {
                ${record.code}
                if (__bridge && __bridge.reportExecuted) __bridge.reportExecuted(__gid, __gtok);
              } catch (err) {
                var msg = (err && err.message) ? err.message : String(err);
                if (__bridge && __bridge.reportError) __bridge.reportError(__gid, __gtok, msg);
                console.error('[Userscript Error:' + __gname + ']', msg);
              }
            })();
        """.trimIndent()
    }

    /**
     * Installs lightweight SPA navigation detection so History pushState/replaceState/popstate/hashchange
     * notifies Growzer to re-evaluate matching userscripts without recreating WebView.
     */
    fun buildSpaHookScript(): String = """
        (function() {
          if (window.__growzerSpaHooked) return;
          window.__growzerSpaHooked = true;
          var notify = function() {
            var b = window.$BRIDGE_NAME;
            if (b && b.onSpaNavigate) b.onSpaNavigate(location.href);
          };
          var origPush = history.pushState;
          history.pushState = function() {
            var r = origPush.apply(this, arguments);
            notify();
            return r;
          };
          var origReplace = history.replaceState;
          history.replaceState = function() {
            var r = origReplace.apply(this, arguments);
            notify();
            return r;
          };
          window.addEventListener('popstate', notify);
          window.addEventListener('hashchange', notify);
        })();
    """.trimIndent()

    fun injectForStage(webView: WebView, tabId: String, url: String, stage: UserscriptRunAt) {
        updateTabUrl(tabId, url)
        val scripts = matchingScriptsFor(url, stage)
        if (scripts.isEmpty() && stage != UserscriptRunAt.DOCUMENT_END) return

        if (stage == UserscriptRunAt.DOCUMENT_END && settings.globalEnabled) {
            webView.evaluateJavascript(buildSpaHookScript(), null)
        }
        scripts.forEach { script ->
            val wrapped = buildWrappedScript(script, url)
            webView.evaluateJavascript(wrapped, null)
        }
    }

    fun invokeMenuCommand(webView: WebView, scriptId: String, commandId: String) {
        val key = JSONObject.quote("$scriptId:$commandId")
        val js = "(function(){var h=window.__growzerMenuHandlers;if(h&&typeof h[$key]==='function'){try{h[$key]();}catch(e){}}})();"
        mainHandler.post { webView.evaluateJavascript(js, null) }
    }

    private fun generateNonce(): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun isSafeExternalHttpUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase()?.trim() ?: return false
        if (host.isEmpty()) return false
        if (host == "localhost" || host == "metadata.google.internal" || host.endsWith(".local")) {
            return false
        }
        return runCatching {
            val addresses = InetAddress.getAllByName(host)
            addresses.isNotEmpty() && addresses.none { addr ->
                addr.isAnyLocalAddress ||
                    addr.isLoopbackAddress ||
                    addr.isLinkLocalAddress ||
                    addr.isSiteLocalAddress ||
                    addr.isMulticastAddress ||
                    addr.hostAddress == "169.254.169.254"
            }
        }.getOrDefault(false)
    }

    inner class GrowzerUserscriptBridge(
        private val tabId: String,
        private val webView: WebView
    ) {
        private fun authorize(
            scriptId: String,
            token: String,
            requiredPermission: UserscriptPermission? = null
        ): UserscriptRecord? {
            if (!settings.globalEnabled) return null
            if (!isValidToken(scriptId, token)) return null
            val script = installedScripts.firstOrNull { it.id == scriptId } ?: return null
            if (!script.enabled) return null
            val url = tabUrls[tabId].orEmpty()
            if (url.isBlank()) return null
            if (UserscriptParser.isUrlOnDisabledHost(url, settings.disabledHosts)) return null
            if (UserscriptParser.isUrlOnDisabledHost(url, script.disabledHosts)) return null
            if (!UserscriptParser.matchesUrl(script.metadata, url, settings.allowOnInternalPages)) return null
            if (requiredPermission != null && settings.strictPermissionChecks &&
                requiredPermission !in script.grantedPermissions
            ) {
                return null
            }
            return script
        }

        @JavascriptInterface
        fun gmCanUse(scriptId: String, token: String, permissionId: String): Boolean {
            val perm = UserscriptPermission.fromId(permissionId) ?: return false
            return authorize(scriptId, token, perm) != null
        }

        @JavascriptInterface
        fun gmSetValue(scriptId: String, token: String, key: String, valueJson: String) {
            authorize(scriptId, token, UserscriptPermission.STORAGE) ?: return
            storageStore.setValue(scriptId, key, valueJson)
        }

        @JavascriptInterface
        fun gmDeleteValue(scriptId: String, token: String, key: String) {
            authorize(scriptId, token, UserscriptPermission.STORAGE) ?: return
            storageStore.deleteValue(scriptId, key)
        }

        @JavascriptInterface
        fun gmRegisterMenuCommand(scriptId: String, token: String, commandId: String, caption: String) {
            val script = authorize(scriptId, token, UserscriptPermission.MENU) ?: return
            onMenuCommandRegistered(
                UserscriptMenuCommand(
                    scriptId = script.id,
                    scriptName = script.metadata.name,
                    commandId = commandId,
                    caption = caption.take(80)
                )
            )
        }

        @JavascriptInterface
        fun gmNotification(scriptId: String, token: String, title: String, message: String) {
            authorize(scriptId, token, UserscriptPermission.NOTIFICATION) ?: return
            onNotify(title.take(60), message.take(180))
        }

        @JavascriptInterface
        fun gmOpenInTab(scriptId: String, token: String, url: String, active: Boolean) {
            authorize(scriptId, token, UserscriptPermission.OPEN_TAB) ?: return
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return
            val origin = tabUrls[tabId].orEmpty()
            mainHandler.post { onRequestOpenTab(origin, url, active) }
        }

        @JavascriptInterface
        fun gmSetClipboard(scriptId: String, token: String, text: String) {
            authorize(scriptId, token, UserscriptPermission.CLIPBOARD) ?: return
            mainHandler.post { onCopyClipboard(text.take(64_000)) }
        }

        @JavascriptInterface
        fun gmDownload(scriptId: String, token: String, url: String, fileName: String) {
            authorize(scriptId, token, UserscriptPermission.DOWNLOAD) ?: return
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return
            mainHandler.post { onRequestDownload(url, fileName.takeIf { it.isNotBlank() }) }
        }

        @JavascriptInterface
        fun gmXmlHttpRequest(scriptId: String, token: String, callbackId: String, reqJson: String) {
            authorize(scriptId, token, UserscriptPermission.NETWORK) ?: run {
                dispatchXhrEvent(callbackId, "error", JSONObject().put("error", "Permission denied").toString())
                return
            }
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val obj = JSONObject(reqJson)
                    val targetUrl = obj.optString("url")
                    if (!isSafeExternalHttpUrl(targetUrl)) {
                        dispatchXhrEvent(
                            callbackId,
                            "error",
                            JSONObject().put("error", "Blocked unsafe or local network URL").toString()
                        )
                        return@launch
                    }
                    val method = obj.optString("method", "GET").uppercase()
                    val data = if (obj.isNull("data")) null else obj.optString("data")
                    val headersObj = obj.optJSONObject("headers")
                    val reqBuilder = Request.Builder().url(targetUrl)
                    headersObj?.keys()?.forEach { h ->
                        val v = headersObj.optString(h)
                        if (h.isNotBlank() && v.isNotBlank() && !h.equals("host", true)) {
                            reqBuilder.header(h, v)
                        }
                    }
                    val contentType = headersObj?.optString("Content-Type")?.takeIf { it.isNotBlank() }
                        ?: "text/plain; charset=utf-8"
                    val body = if (method in setOf("POST", "PUT", "PATCH")) {
                        (data ?: "").toRequestBody(contentType.toMediaTypeOrNull())
                    } else null
                    reqBuilder.method(method, body)

                    httpClientProvider().newCall(reqBuilder.build()).execute().use { resp ->
                        val bytes = resp.body?.bytes() ?: ByteArray(0)
                        val safeBytes = if (bytes.size > MAX_XHR_BYTES) bytes.copyOf(MAX_XHR_BYTES) else bytes
                        val text = String(safeBytes, Charsets.UTF_8)
                        val respHeaders = resp.headers.joinToString("\r\n") { "${it.first}: ${it.second}" }
                        val payload = JSONObject().apply {
                            put("status", resp.code)
                            put("statusText", resp.message)
                            put("responseText", text)
                            put("finalUrl", resp.request.url.toString())
                            put("responseHeaders", respHeaders)
                        }
                        dispatchXhrEvent(callbackId, "load", payload.toString())
                    }
                }.onFailure { err ->
                    dispatchXhrEvent(
                        callbackId,
                        "error",
                        JSONObject().put("error", err.message ?: "Request failed").toString()
                    )
                }
            }
        }

        @JavascriptInterface
        fun onSpaNavigate(newUrl: String) {
            if (newUrl.isBlank()) return
            mainHandler.post {
                injectForStage(webView, tabId, newUrl, UserscriptRunAt.DOCUMENT_END)
                injectForStage(webView, tabId, newUrl, UserscriptRunAt.DOCUMENT_IDLE)
            }
        }

        @JavascriptInterface
        fun reportExecuted(scriptId: String, token: String) {
            authorize(scriptId, token) ?: return
            onScriptExecuted(scriptId)
        }

        @JavascriptInterface
        fun reportError(scriptId: String, token: String, message: String) {
            authorize(scriptId, token) ?: return
            onScriptError(scriptId, message.take(240))
        }

        private fun dispatchXhrEvent(callbackId: String, eventType: String, payloadJson: String) {
            val cb = JSONObject.quote(callbackId)
            val ev = JSONObject.quote(eventType)
            val pl = JSONObject.quote(payloadJson)
            val js = "window.__growzerXhrCb && window.__growzerXhrCb($cb,$ev,$pl);"
            mainHandler.post { webView.evaluateJavascript(js, null) }
        }
    }

    companion object {
        const val BRIDGE_NAME = "GrowzerUserscriptBridge"
        private const val MAX_XHR_BYTES = 2 * 1024 * 1024
    }
}
