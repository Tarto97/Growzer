package com.example.privacy.popup

import org.json.JSONArray
import org.json.JSONObject

/**
 * Generates a lightweight, throttled, recursion-safe JavaScript agent for Android WebView
 * implementing multi-signal in-page ad detection, smart close-button dismissal,
 * invisible click-layer neutralization, video-ad overlay protection, meta-refresh checks,
 * reversible removal (Restore), and enhanced manual element inspection.
 */
object InPageProtectionScriptBuilder {

    const val BRIDGE_NAME = "GrowzerAdGuardBridge"

    fun buildAgentScript(
        token: String,
        host: String,
        config: PopupConfig,
        profile: DomainProtectionProfile?
    ): String {
        val allowInPage = !config.enabled || !config.blockInPageAds || profile?.allowInPageAds == true
        val allowOverlays = !config.enabled || (!config.detectFullScreenOverlays && !config.detectModalAds) || profile?.allowOverlays == true
        val allowBanners = !config.enabled || (!config.blockStickyAds && !config.blockFloatingBanners) || profile?.allowBanners == true
        val allowClickLayers = !config.enabled || !config.detectSuspiciousClickLayers || profile?.allowClickProtectionDisabled == true
        val allowVideoProtection = config.enabled && config.protectVideoAds && profile?.allowVideoAds != true
        val allowCloseButton = config.enabled && config.smartCloseButtonDetection

        val cfgJson = JSONObject().apply {
            put("mode", config.mode.id)
            put("host", host)
            put("enabled", config.enabled)
            put("detectInPage", !allowInPage)
            put("detectFullScreen", config.enabled && config.detectFullScreenOverlays && !allowOverlays)
            put("detectModals", config.enabled && config.detectModalAds && !allowOverlays)
            put("blockSticky", config.enabled && config.blockStickyAds && !allowBanners)
            put("blockFloating", config.enabled && config.blockFloatingBanners && !allowBanners)
            put("detectClickLayers", !allowClickLayers)
            put("detectWidgets", config.enabled && config.detectThirdPartyWidgets && !allowInPage)
            put("smartClose", allowCloseButton)
            put("protectVideoAds", allowVideoProtection)
            put("detectMetaRefresh", config.enabled && config.blockAutoRedirects && profile?.allowRedirects != true)
            put("learnedBlocked", JSONArray(config.learnedBlockedSignatures.toList()))
            put("learnedAllowed", JSONArray(config.learnedAllowedSignatures.toList()))
        }

        return """
            (function() {
              'use strict';
              var __tok = ${JSONObject.quote(token)};
              var __cfg = $cfgJson;
              window.__growzerAdGuardCfg = __cfg;
              window.__growzerRemovedElements = window.__growzerRemovedElements || [];
              window.__growzerAdGuardSeen = window.__growzerAdGuardSeen || new WeakSet();
              window.__growzerRepeatedCounts = window.__growzerRepeatedCounts || {};

              if (!__cfg.enabled) return;

              var __bridge = window.$BRIDGE_NAME;
              var __adHosts = [
                'doubleclick.net','googlesyndication.com','googleadservices.com','popads.net',
                'popcash.net','propellerads.com','adsterra.com','clickadu.com','exoclick.com',
                'trafficjunky.net','hilltopads.net','monetag.com','mgid.com','taboola.com',
                'outbrain.com','revcontent.com','adnxs.com','criteo.com','pubmatic.com',
                'rubiconproject.com','juicyads.com','ad-maven.com','onclickalgo.com'
              ];
              var __adTokens = /(^|[-_\s])(ad|ads|advert|advertisement|adbox|adunit|adslot|adsbygoogle|adbanner|banner[-_]ad|floating[-_]ad|sticky[-_]ad|modal[-_]ad|popup[-_]ad|popunder|interstitial|sponsored|sponsor[-_]box|taboola|outbrain|mgid|promo[-_]overlay|overlay[-_]ad|ad[-_]overlay)([-_\s]|$)/i;
              var __safeContextTokens = /(login|signin|sign-in|signup|sign-up|register|password|auth|oauth|checkout|payment|billing|stripe|paypal|cookie|consent|gdpr|privacy|nav|navbar|header|menu|dropdown|subtitle|caption|player[-_]control|video[-_]controls)/i;
              var __closeTokens = /(close|dismiss|skip|tutup|hide|cancel|btn[-_]close|close[-_]btn|modal[-_]close|ad[-_]close)/i;

              function getOriginHost(url) {
                try { return new URL(url, location.href).hostname.toLowerCase(); } catch (e) { return ''; }
              }
              function isKnownAdOrigin(url) {
                if (!url) return false;
                var h = getOriginHost(url);
                if (!h) return false;
                for (var i = 0; i < __adHosts.length; i++) {
                  if (h === __adHosts[i] || h.endsWith('.' + __adHosts[i])) return true;
                }
                return false;
              }
              function isThirdPartyUrl(url) {
                var h = getOriginHost(url);
                if (!h) return false;
                var cur = location.hostname.toLowerCase().replace(/^www\./, '');
                var target = h.replace(/^www\./, '');
                return target !== cur && !target.endsWith('.' + cur);
              }
              function buildSelector(el) {
                if (!el || !el.tagName) return '';
                if (el.id && /^[a-zA-Z0-9_-]{2,64}$/.test(el.id)) return '#' + el.id;
                var tag = el.tagName.toLowerCase();
                var cls = (typeof el.className === 'string' ? el.className : '')
                  .trim().split(/\s+/).filter(function(c){ return /^[a-zA-Z0-9_-]{2,48}$/.test(c); }).slice(0, 2);
                return cls.length ? (tag + '.' + cls.join('.')) : tag;
              }
              function getSignature(el) {
                var src = el.getAttribute && (el.getAttribute('src') || el.getAttribute('data-src') || '');
                return (__cfg.host + '|' + buildSelector(el) + '|' + getOriginHost(src)).toLowerCase();
              }
              function isSafeWebsiteUi(el) {
                if (!el || el.nodeType !== 1) return true;
                var tag = el.tagName.toLowerCase();
                if (tag === 'html' || tag === 'body' || tag === 'main' || tag === 'article' || tag === 'nav' || tag === 'header' || tag === 'form') return true;
                if (tag === 'video' || tag === 'audio') return true;
                var role = (el.getAttribute('role') || '').toLowerCase();
                if (role === 'navigation' || role === 'menu' || role === 'menubar' || role === 'listbox' || role === 'combobox') return true;
                if (el.querySelector && el.querySelector('input[type="password"], input[type="email"], input[name*="card"], input[name*="otp"], select, textarea')) return true;
                var idCls = ((el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '') + ' ' + (el.getAttribute('aria-label') || '')).toLowerCase();
                if (__safeContextTokens.test(idCls) && !__adTokens.test(idCls)) return true;
                // Protect real main video players (large video with controls or multiple source tracks)
                var vids = el.querySelectorAll ? el.querySelectorAll('video') : [];
                if (vids.length > 0 && !isKnownAdOrigin(el.getAttribute('src') || '')) {
                  for (var v = 0; v < vids.length; v++) {
                    var vr = vids[v].getBoundingClientRect();
                    if (vids[v].controls || (vr.width > 240 && vr.height > 140)) return true;
                  }
                }
                return false;
              }

              function findVerifiedCloseButton(container) {
                if (!container || !container.querySelectorAll) return null;
                var candidates = container.querySelectorAll('button, [role="button"], a, span, div, svg');
                for (var i = 0; i < candidates.length && i < 40; i++) {
                  var c = candidates[i];
                  var cr = c.getBoundingClientRect();
                  if (cr.width < 12 || cr.height < 12 || cr.width > 96 || cr.height > 96) continue;
                  var label = ((c.getAttribute('aria-label') || '') + ' ' + (c.getAttribute('title') || '') + ' ' + (c.id || '') + ' ' + (typeof c.className === 'string' ? c.className : '')).toLowerCase();
                  var txt = (c.textContent || '').trim();
                  var isCloseText = (txt === '×' || txt === '✕' || txt === '✖' || txt === 'x' || txt === 'X' || txt.toLowerCase() === 'close' || txt.toLowerCase() === 'tutup');
                  if (__closeTokens.test(label) || isCloseText) {
                    // Verify close button belongs visually near a corner or top of container
                    var pr = container.getBoundingClientRect();
                    if (cr.top <= pr.top + 120 || pr.width <= 0) {
                      return c;
                    }
                  }
                }
                return null;
              }

              function recordUndoAndHide(el, category, reason, classification, originHost) {
                var sig = getSignature(el);
                window.__growzerRemovedElements.push({
                  el: el,
                  prevDisplay: el.style.display,
                  prevVisibility: el.style.visibility,
                  prevPointerEvents: el.style.pointerEvents
                });
                if (window.__growzerRemovedElements.length > 60) window.__growzerRemovedElements.shift();
                el.style.setProperty('display', 'none', 'important');
                el.style.setProperty('visibility', 'hidden', 'important');
                el.setAttribute('data-growzer-ad-hidden', '1');
                window.__growzerRepeatedCounts[sig] = (window.__growzerRepeatedCounts[sig] || 0) + 1;
                var finalCat = window.__growzerRepeatedCounts[sig] >= 2 ? 'repeated_ad' : category;
                if (__bridge && __bridge.reportAction) {
                  __bridge.reportAction(__tok, finalCat, classification, originHost || __cfg.host, reason, 'Removed');
                }
              }

              function handleAdCandidate(el, category, score, reason, originHost, sig) {
                var classification = score >= 85 ? 'CONFIRMED_AD' : (score >= 65 ? 'HIGH_CONFIDENCE_AD' : 'SUSPICIOUS_AD');
                var mode = __cfg.mode;
                if (__cfg.learnedAllowed.indexOf(sig) !== -1) return;
                if (__cfg.learnedBlocked.indexOf(sig) !== -1) {
                  score = 95;
                  classification = 'CONFIRMED_AD';
                  reason = 'Learned site rule';
                }
                if (mode === 'manual') {
                  if (__bridge && __bridge.promptUncertain && score >= 45) {
                    __bridge.promptUncertain(__tok, category, buildSelector(el), originHost || __cfg.host, reason, sig);
                  }
                  return;
                }
                if (mode === 'smart' && score < 65) {
                  if (score >= 45 && __bridge && __bridge.promptUncertain) {
                    __bridge.promptUncertain(__tok, category, buildSelector(el), originHost || __cfg.host, reason, sig);
                  }
                  return;
                }

                // Try verified close button dismissal first for overlays/modals
                if (__cfg.smartClose && (category === 'overlay' || category === 'video_ad')) {
                  var closeBtn = findVerifiedCloseButton(el);
                  if (closeBtn) {
                    try {
                      closeBtn.click();
                      setTimeout(function() {
                        var stillVisible = document.body.contains(el) && getComputedStyle(el).display !== 'none' && getComputedStyle(el).visibility !== 'hidden' && el.getBoundingClientRect().height > 10;
                        if (!stillVisible) {
                          if (__bridge && __bridge.reportAction) {
                            __bridge.reportAction(__tok, 'overlay', classification, originHost || __cfg.host, reason + ' (dismissed via close control)', 'Dismissed');
                          }
                        } else {
                          recordUndoAndHide(el, category, reason + ' (close control ineffective)', classification, originHost);
                        }
                      }, 180);
                      return;
                    } catch (e) {}
                  }
                }

                recordUndoAndHide(el, category, reason, classification, originHost);
              }

              function evaluateElement(el) {
                if (!el || el.nodeType !== 1 || window.__growzerAdGuardSeen.has(el)) return;
                if (el.getAttribute && el.getAttribute('data-growzer-ad-hidden') === '1') return;
                if (isSafeWebsiteUi(el)) return;

                var rect = el.getBoundingClientRect();
                if (rect.width < 16 || rect.height < 16) return;
                var cs = window.getComputedStyle(el);
                if (cs.display === 'none' || cs.visibility === 'hidden') return;

                var idCls = ((el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '')).toLowerCase();
                var src = el.getAttribute('src') || el.getAttribute('data-src') || '';
                var hasAdAttr = el.hasAttribute('data-ad') || el.hasAttribute('data-adsbygoogle') || el.hasAttribute('data-ad-slot') || el.hasAttribute('data-zoneid') || el.hasAttribute('data-ad-client') || el.hasAttribute('data-google-query-id');
                var knownAdSrc = isKnownAdOrigin(src);
                var thirdPartySrc = src && isThirdPartyUrl(src);
                var vw = window.innerWidth || 360;
                var vh = window.innerHeight || 640;
                var coversPct = (rect.width * rect.height) / Math.max(1, vw * vh);
                var isFixedOrAbs = (cs.position === 'fixed' || cs.position === 'sticky' || cs.position === 'absolute');
                var z = parseInt(cs.zIndex, 10) || 0;
                var isTransparent = (parseFloat(cs.opacity) <= 0.08) || (cs.backgroundColor === 'rgba(0, 0, 0, 0)' && !el.textContent.trim() && el.children.length === 0);

                var score = 0;
                var signals = 0;
                var reasons = [];
                var category = 'in_page_ad';
                var originHost = getOriginHost(src) || __cfg.host;

                // Signal 1: Network / Origin signals
                if (knownAdSrc) { score += 65; signals++; reasons.push('Known ad network origin'); }
                else if (thirdPartySrc && el.tagName.toLowerCase() === 'iframe' && __cfg.detectWidgets) {
                  // Only mild signal unless paired with DOM/visual signals
                  score += 20; signals++; reasons.push('Third-party iframe widget');
                }

                // Signal 2: DOM signals
                if (hasAdAttr) { score += 50; signals++; reasons.push('Advertising element metadata'); }
                if (__adTokens.test(idCls)) { score += 38; signals++; reasons.push('Advertising class/id pattern'); }
                if (el.tagName.toLowerCase() === 'ins' && idCls.indexOf('adsbygoogle') !== -1) {
                  score += 60; signals++; reasons.push('AdSense slot');
                }

                // Signal 3: Visual & Behavioral signals (NEVER sufficient on their own!)
                if (isFixedOrAbs && z >= 100 && coversPct >= 0.45 && (__cfg.detectFullScreen || __cfg.detectModals)) {
                  score += 25; signals++; reasons.push('Full-screen/modal fixed layer');
                  category = 'overlay';
                } else if ((cs.position === 'fixed' || cs.position === 'sticky') && (rect.height >= 40 && rect.height <= 220) && rect.width >= vw * 0.7 && (__cfg.blockSticky || __cfg.blockFloating)) {
                  score += 22; signals++; reasons.push('Sticky/floating banner layout');
                  category = 'banner';
                }

                // Invisible click interception layer check
                if (__cfg.detectClickLayers && isFixedOrAbs && z >= 50 && coversPct >= 0.35 && isTransparent && cs.pointerEvents !== 'none') {
                  var hasLegitChild = el.querySelector && el.querySelector('form, input, video, nav, button, img');
                  if (!hasLegitChild) {
                    el.style.setProperty('pointer-events', 'none', 'important');
                    window.__growzerRemovedElements.push({
                      el: el,
                      prevDisplay: el.style.display,
                      prevVisibility: el.style.visibility,
                      prevPointerEvents: cs.pointerEvents
                    });
                    window.__growzerAdGuardSeen.add(el);
                    if (__bridge && __bridge.reportAction) {
                      __bridge.reportAction(__tok, 'click_layer', 'HIGH_CONFIDENCE_AD', originHost, 'Transparent interaction-blocking layer neutralized', 'Neutralized');
                    }
                    return;
                  }
                }

                // Video overlay ad check (preserve main <video>!)
                if (__cfg.protectVideoAds && isFixedOrAbs && (knownAdSrc || __adTokens.test(idCls) || hasAdAttr)) {
                  var pageVids = document.querySelectorAll('video');
                  for (var pv = 0; pv < pageVids.length; pv++) {
                    var pr = pageVids[pv].getBoundingClientRect();
                    var overlaps = !(rect.right < pr.left || rect.left > pr.right || rect.bottom < pr.top || rect.top > pr.bottom);
                    if (overlaps && pr.width > 160 && pr.height > 100 && !el.contains(pageVids[pv])) {
                      score += 30; signals++; reasons.push('Ad overlay obstructing video player');
                      category = 'video_ad';
                      break;
                    }
                  }
                }

                // Require multi-signal confirmation (unless learned or explicitly known ad network)
                var sig = getSignature(el);
                if (signals >= 2 && score >= 55 || knownAdSrc) {
                  window.__growzerAdGuardSeen.add(el);
                  handleAdCandidate(el, category, Math.min(100, score), reasons.join(' • '), originHost, sig);
                }
              }

              function scanMetaRefresh() {
                if (!__cfg.detectMetaRefresh) return;
                var metas = document.querySelectorAll('meta[http-equiv="refresh" i]');
                for (var i = 0; i < metas.length; i++) {
                  var content = metas[i].getAttribute('content') || '';
                  var m = content.match(/url\s*=\s*['"]?([^'";\s]+)/i);
                  if (m && m[1]) {
                    var target = m[1];
                    try { target = new URL(m[1], location.href).href; } catch (e) {}
                    if (isThirdPartyUrl(target) && __bridge && __bridge.reportMetaRefresh) {
                      __bridge.reportMetaRefresh(__tok, location.href, target);
                    }
                  }
                }
              }

              function scanBatch(nodes) {
                if (!__cfg.detectInPage && !__cfg.detectClickLayers && !__cfg.detectFullScreen && !__cfg.detectModals && !__cfg.blockSticky && !__cfg.blockFloating) return;
                for (var i = 0; i < nodes.length && i < 60; i++) {
                  var n = nodes[i];
                  if (n && n.nodeType === 1) {
                    evaluateElement(n);
                    if (n.querySelectorAll) {
                      var subs = n.querySelectorAll('iframe, ins.adsbygoogle, [data-ad], [data-ad-slot], [data-zoneid], div[style*="fixed"], div[style*="z-index"]');
                      for (var j = 0; j < subs.length && j < 25; j++) evaluateElement(subs[j]);
                    }
                  }
                }
              }

              if (!window.__growzerAdGuardInstalled) {
                window.__growzerAdGuardInstalled = true;
                var pendingNodes = [];
                var scheduled = false;
                var observer = new MutationObserver(function(mutations) {
                  for (var i = 0; i < mutations.length; i++) {
                    var added = mutations[i].addedNodes;
                    for (var j = 0; j < added.length; j++) {
                      if (added[j].nodeType === 1 && !added[j].hasAttribute('data-growzer-ad-hidden')) {
                        pendingNodes.push(added[j]);
                      }
                    }
                  }
                  if (!scheduled && pendingNodes.length > 0) {
                    scheduled = true;
                    setTimeout(function() {
                      var batch = pendingNodes.splice(0, 60);
                      scheduled = false;
                      scanBatch(batch);
                    }, 280);
                  }
                });
                observer.observe(document.documentElement || document.body, { childList: true, subtree: true });
                window.__growzerAdGuardObserver = observer;
              }

              // Initial lightweight targeted pass
              var initial = document.querySelectorAll('iframe, ins.adsbygoogle, [data-ad], [data-ad-slot], [data-zoneid], div, section, aside');
              var targeted = [];
              for (var k = 0; k < initial.length && targeted.length < 120; k++) {
                var e = initial[k];
                if (e.tagName === 'IFRAME' || e.tagName === 'INS' || e.hasAttribute('data-ad') || e.hasAttribute('data-ad-slot') || e.hasAttribute('data-zoneid')) {
                  targeted.push(e);
                } else {
                  var cls = ((e.id || '') + ' ' + (typeof e.className === 'string' ? e.className : '')).toLowerCase();
                  if (__adTokens.test(cls) || e.style.position === 'fixed' || e.style.position === 'sticky' || (parseInt(e.style.zIndex, 10) || 0) >= 100) {
                    targeted.push(e);
                  }
                }
              }
              scanBatch(targeted);
              scanMetaRefresh();
            })();
        """.trimIndent()
    }

    fun buildRestoreScript(): String = """
        (function() {
          var list = window.__growzerRemovedElements || [];
          var count = 0;
          while (list.length > 0) {
            var item = list.pop();
            if (item && item.el) {
              item.el.style.display = item.prevDisplay || '';
              item.el.style.visibility = item.prevVisibility || '';
              item.el.style.pointerEvents = item.prevPointerEvents || '';
              item.el.removeAttribute('data-growzer-ad-hidden');
              count++;
            }
          }
          return count;
        })();
    """.trimIndent()

    fun buildEnhancedPickerScript(token: String): String = """
        (function() {
          if (window.__growzerPickerHandler) return;
          var __tok = ${JSONObject.quote(token)};
          var __bridge = window.$BRIDGE_NAME;
          window.__growzerPickerHandler = function(e) {
            e.preventDefault();
            e.stopPropagation();
            var el = e.target;
            if (!el || el === document.body || el === document.documentElement) return;
            var tag = el.tagName.toLowerCase();
            var sel = tag;
            if (el.id && /^[a-zA-Z0-9_-]{2,64}$/.test(el.id)) {
              sel = '#' + el.id;
            } else if (el.className && typeof el.className === 'string') {
              var cls = el.className.trim().split(/\s+/).filter(function(c){ return /^[a-zA-Z0-9_-]{2,48}$/.test(c); }).slice(0, 2).join('.');
              if (cls) sel += '.' + cls;
            }
            var src = el.getAttribute('src') || el.getAttribute('href') || '';
            var origin = '';
            try { origin = src ? new URL(src, location.href).hostname : location.hostname; } catch (err) { origin = location.hostname; }
            var attrs = [];
            if (el.id) attrs.push('id=' + el.id);
            if (el.className && typeof el.className === 'string') attrs.push('class=' + el.className.slice(0, 48));
            if (el.getAttribute('role')) attrs.push('role=' + el.getAttribute('role'));
            el.setAttribute('data-growzer-preview-hidden', '1');
            el.style.setProperty('opacity', '0.18', 'important');
            el.style.setProperty('outline', '2px dashed #F59E0B', 'important');
            window.__growzerPreviewEl = el;
            document.removeEventListener('click', window.__growzerPickerHandler, true);
            window.__growzerPickerHandler = null;
            if (__bridge && __bridge.onElementInspected) {
              __bridge.onElementInspected(__tok, location.hostname, sel, tag, origin, attrs.join(' • '));
            } else {
              console.log('GROWZER_PICK_AD:' + sel);
            }
          };
          document.addEventListener('click', window.__growzerPickerHandler, true);
        })();
    """.trimIndent()

    fun buildCancelPreviewScript(): String = """
        (function() {
          if (window.__growzerPickerHandler) {
            document.removeEventListener('click', window.__growzerPickerHandler, true);
            window.__growzerPickerHandler = null;
          }
          if (window.__growzerPreviewEl) {
            window.__growzerPreviewEl.style.opacity = '';
            window.__growzerPreviewEl.style.outline = '';
            window.__growzerPreviewEl.removeAttribute('data-growzer-preview-hidden');
            window.__growzerPreviewEl = null;
          }
        })();
    """.trimIndent()

    fun buildConfirmPreviewHideScript(): String = """
        (function() {
          if (window.__growzerPreviewEl) {
            window.__growzerPreviewEl.style.opacity = '';
            window.__growzerPreviewEl.style.outline = '';
            window.__growzerPreviewEl.style.setProperty('display', 'none', 'important');
            window.__growzerPreviewEl.removeAttribute('data-growzer-preview-hidden');
            window.__growzerPreviewEl = null;
          }
        })();
    """.trimIndent()
}
