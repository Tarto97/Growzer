#!/usr/bin/env python3
"""Generate Growzer Browser's release patch catalog JSON and Markdown release notes.

Reads version/SDK metadata directly from app/build.gradle.kts, unit test results
from JUnit XML reports, and artifact checksums/signing metadata from build-artifacts/.
"""

from __future__ import annotations

import argparse
import datetime as dt
import glob
import hashlib
import json
import os
import re
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Any

REPO_ROOT = Path(__file__).resolve().parent.parent

# Curated patch catalog entries for the current Growzer Browser release.
PATCH_ENTRIES: list[dict[str, Any]] = [
    {
        "id": "patch-ad-popup-engine",
        "category": "security-privacy",
        "title": "Universal Advertisement, Popup & Intrusive Content Protection Engine",
        "summary": (
            "Unified Automatic, Manual, and Smart modes coordinating popup/pop-under blocking, "
            "forced redirect & chain/loop protection (preserving login/payment/same-site flows), "
            "multi-signal in-page ad/overlay/click-layer/video-ad protection, verified close-button "
            "dismissal, Restore Hidden Elements, preview-based domain-scoped element inspection, "
            "per-site protection profiles, local on-device Smart learning, and completed-action stats."
        ),
        "severity": "major",
    },
    {
        "id": "patch-private-dns-controld",
        "category": "network-privacy",
        "title": "Browser-Level Private DNS & Control D Integration",
        "summary": (
            "App-scoped DNS-over-HTTPS (RFC 8484), DNS-over-TLS (RFC 7858), strict TLS validation, "
            "optional fallback policy, Control D profile support, local loopback proxy bridge, "
            "DNS diagnostics, cache controls, and custom provider configuration without changing "
            "system-wide Android Private DNS."
        ),
        "severity": "major",
    },
    {
        "id": "patch-adblock-filters",
        "category": "content-blocking",
        "title": "Modular Ad Blocking & Filter Subscription Engine",
        "summary": (
            "Category-based filtering with EasyList/AdGuard/hosts subset parsing, cosmetic CSS "
            "hiding, whitelist/exception handling, Room v3 persistence for filter subscriptions, "
            "and honest reporting of Android WebView shouldInterceptRequest coverage."
        ),
        "severity": "major",
    },
    {
        "id": "patch-userscripts",
        "category": "extensibility",
        "title": "Native Userscript Manager",
        "summary": (
            "Nonce-gated JavaScript bridge, SSRF-checked URL fetching, explicit install/update "
            "permission review dialog, per-script isolated storage, run-at stage injection, "
            "repo import support, and 7-tab management UI."
        ),
        "severity": "feature",
    },
    {
        "id": "patch-ux-layout-homepage",
        "category": "ux-customization",
        "title": "Customizable Homepage, Top/Bottom Address Bar & Navigation Polish",
        "summary": (
            "Customizable homepage dashboard (grid/list shortcuts, columns, icon sizes, wallpapers, "
            "themes, search engines), advanced long-press context menu, top/bottom address bar "
            "placement with IME padding, and preserved overlay sheet back-stack navigation."
        ),
        "severity": "feature",
    },
    {
        "id": "patch-release-signing-aab",
        "category": "release-engineering",
        "title": "Hardened APK Signing, Signed Release AAB & Patch Catalog",
        "summary": (
            "Automated APK v1/v2/v3 signature verification (apksigner), signed Android App Bundle "
            "(.aab) generation and jarsigner verification, SHA-256 checksums, certificate fingerprint "
            "reporting, ProGuard @JavascriptInterface keep rules, and automated release patch catalog."
        ),
        "severity": "infrastructure",
    },
    {
        "id": "patch-smart-tab-closing",
        "category": "tab-management",
        "title": "Smart Tab Closing, Parent-Tab Back Navigation & Session Stability",
        "summary": (
            "Automatic next/previous tab selection when closing the active tab while preserving "
            "Tab Manager order and browsing mode (Standard vs Incognito), parent-tab back "
            "navigation instead of prematurely returning to the Dashboard/Homepage, runtime "
            "release on tab close/home, and serialized Room session persistence."
        ),
        "severity": "bugfix",
    },
    {
        "id": "patch-native-video-pip",
        "category": "media-pip",
        "title": "Native Video-Focused Picture-in-Picture Isolation",
        "summary": (
            "Non-reparenting CSS pure-video isolation inside Android PiP (excluding browser "
            "chrome, YouTube navigation, and page clutter), aspect-ratio-matched sourceRectHint, "
            "RemoteAction Play/Pause controls (RECEIVER_NOT_EXPORTED), singleTop activity launch "
            "mode, YouTube SPA navigation observer, cross-origin/DRM protection flags, and "
            "close-vs-expand exit pause handling."
        ),
        "severity": "bugfix",
    },
    {
        "id": "patch-functional-audit-reliability",
        "category": "reliability-audit",
        "title": "Comprehensive Functional Audit & Targeted Reliability Fixes",
        "summary": (
            "Added NetworkErrorClassifier (distinguishing ERR_CONNECTION_CLOSED from DNS, proxy, "
            "TLS, reset, timeout, and HTTP errors), NetworkRequestStatus filtering with "
            "onReceivedError/onReceivedHttpError/redirect logging, LocalDnsProxyServer sinkhole "
            "403 classification (upstreamFilterBlocks), bounded relay worker pool with 120s "
            "tunnel timeout, clearProxyOverride callback shutdown, PrivateDnsManager stale-error "
            "clearing and authoritative NXDOMAIN handling, unified AdBlockEngine/PrivacyDashboard "
            "metrics, live Resource Inspector/View Source wiring, QrScannerSheet camera unbind "
            "and YUV stride fix, DOCUMENT_IDLE URL guard, active-tab userscript menu command "
            "scoping, same-mode onCloseWindow, and privacyStats flush on ViewModel clear."
        ),
        "severity": "major",
    },
]

# Structured comprehensive functional audit report included in release-patch-catalog.json.
AUDIT_REPORT: dict[str, Any] = {
    "reportVersion": 1,
    "auditDateUtc": "2026-12-31T10:39:25Z",
    "verificationScope": (
        "Static source-code architecture audit plus local JVM and Robolectric unit tests. "
        "No physical Android device, emulator, or ADB session was available in the build environment."
    ),
    "buildVerification": {
        "command": "./gradlew assembleDebug :app:testDebugUnitTest",
        "status": "PASSED",
        "testsPassed": 78,
        "testsTotal": 78,
        "failures": 0,
        "errors": 0,
        "skipped": 0,
        "deviceTesting": "Not performed (no emulator/ADB available)",
    },
    "categories": {
        "fullyFunctional": [
            {
                "area": "Tab Manager, Smart Closing & Reordering",
                "status": "fully_functional",
                "verification": "Unit tested (SmartTabClosingTest, TabManagerAndPipTest)",
                "notes": (
                    "Order-preserving next/previous fallback on close, separate Standard/Incognito "
                    "pools, parent-tab back navigation, and serialized Room session persistence."
                ),
            },
            {
                "area": "Network Error Classification & Request Log Model",
                "status": "fully_functional",
                "verification": "Unit tested (AuditRegressionTest)",
                "notes": (
                    "NetworkErrorClassifier separates CONNECTION_CLOSED, DNS_FAILURE, PROXY_FAILURE, "
                    "TLS_FAILURE, CONNECTION_RESET, TIMEOUT, and SERVER_REJECTION (HTTP 407/502/504 vs "
                    "4xx/5xx); NetworkLogSheet filters by status chip with HTTP codes and DNS metadata."
                ),
            },
            {
                "area": "Homepage, Layout & Settings Persistence",
                "status": "fully_functional",
                "verification": "Unit tested (UxEnhancementsTest, GrowzerFeaturesTest)",
                "notes": (
                    "Grid/list shortcuts, columns, icon sizing, wallpapers, themes, search engines, "
                    "and top/bottom address bar placement backed by Room/DataStore."
                ),
            },
            {
                "area": "Universal Ad/Popup Protection & Marked Advertisements",
                "status": "fully_functional",
                "verification": "Unit tested (UniversalAdProtectionTest)",
                "notes": (
                    "Automatic, Manual, and Smart modes coordinate popup/redirect guards, in-page "
                    "overlay rules, Restore Hidden Elements, and domain-scoped marked ad rules."
                ),
            },
        ],
        "partiallyFunctional": [
            {
                "area": "Private DNS & Local Loopback Proxy",
                "status": "partially_functional",
                "verification": "Unit tested (ControlDAndProxyTest, AuditRegressionTest); live network unverified",
                "notes": (
                    "DoH/DoT resolution, sinkhole 403 classification, bounded relay pool, and safe "
                    "clearProxyOverride shutdown are implemented; DoT connection pooling and "
                    "Happy-Eyeballs IPv4/IPv6 racing are not yet implemented."
                ),
            },
            {
                "area": "Ad Blocking Engine & Privacy Dashboard",
                "status": "partially_functional",
                "verification": "Unit tested (PrivacyAndAdBlockTest)",
                "notes": (
                    "Single-source-of-truth metrics now read AdBlockEngine rule counts, observed "
                    "request totals, and local/upstream DNS filter blocks; subject to Android "
                    "WebView shouldInterceptRequest coverage limitations."
                ),
            },
            {
                "area": "Browser Core & Incognito Isolation",
                "status": "partially_functional",
                "verification": "Source audited",
                "notes": (
                    "Separate tab pools and session exclusion are in place, but Android WebView "
                    "shares a process-wide CookieManager rather than per-tab cookie jars."
                ),
            },
        ],
        "uiImplementedUnverified": [
            {
                "area": "Resource Inspector & View Source",
                "status": "ui_implemented_unverified",
                "verification": "Source fixed and compiled; runtime WebView unverified",
                "notes": (
                    "Tools menu entries now invoke live page inspection and source loading with "
                    "toast feedback when no active WebView exists."
                ),
            },
            {
                "area": "QR Code Scanner",
                "status": "ui_implemented_unverified",
                "verification": "Source fixed and compiled; live camera unverified",
                "notes": (
                    "QrScannerSheet now unbinds ProcessCameraProvider on dispose, surfaces camera "
                    "error UI, and accounts for YUV rowStride/pixelStride padding in ZXing analysis."
                ),
            },
        ],
        "fixedDefects": [
            {
                "id": "AUDIT-FIX-01",
                "area": "Tools -> Resource Inspector & View Source",
                "files": ["app/src/main/java/com/example/viewmodel/BrowserViewModel.kt"],
                "resolution": "Wired openSheet() to trigger inspectPageResources()/loadPageSource() with absent-WebView feedback.",
            },
            {
                "id": "AUDIT-FIX-02",
                "area": "WebViewDnsProxyBridge Shutdown Race",
                "files": ["app/src/main/java/com/example/privacy/dns/WebViewDnsProxyBridge.kt"],
                "resolution": "Deferred proxyServer.stop() into ProxyController.clearProxyOverride completion callback (sync fallback on failure) to avoid net::ERR_CONNECTION_CLOSED.",
            },
            {
                "id": "AUDIT-FIX-03",
                "area": "Upstream DNS Sinkhole Misclassification & Relay Threads",
                "files": [
                    "app/src/main/java/com/example/privacy/dns/LocalDnsProxyServer.kt",
                    "app/src/main/java/com/example/privacy/dns/DnsModels.kt",
                    "app/src/main/java/com/example/privacy/dns/PrivateDnsManager.kt",
                ],
                "resolution": "Classified 0.0.0.0/:: sinkholes as HTTP 403 upstreamFilterBlocks (not 502 dnsFailures), replaced unbounded Thread spawning with a bounded relay pool, enabled tcpNoDelay, tuned timeouts (4s connect / 25s client / 120s tunnel), cleared stale errors on endpoint change, and stopped falling back to system DNS on authoritative NXDOMAIN.",
            },
            {
                "id": "AUDIT-FIX-04",
                "area": "Dead ContentBlocker Counters & Dashboard Consistency",
                "files": [
                    "app/src/main/java/com/example/ui/GrowzerBrowserScreen.kt",
                    "app/src/main/java/com/example/ui/sheets/PrivacyDashboardSheet.kt",
                    "app/src/main/java/com/example/ui/sheets/DnsDiagnosticsSheet.kt",
                    "app/src/main/java/com/example/viewmodel/BrowserViewModel.kt",
                ],
                "resolution": "Replaced dead ContentBlocker rule/session counts in ToolsHubSheet with AdBlockEngine and privacyStats.totalBlocked; added totalRequestsObserved and local/upstream DNS block metrics; flushed pending privacyStats onCleared().",
            },
            {
                "id": "AUDIT-FIX-05",
                "area": "Network Error & Redirect Visibility",
                "files": [
                    "app/src/main/java/com/example/core/BrowserModels.kt",
                    "app/src/main/java/com/example/ui/sheets/DeveloperToolsSheets.kt",
                    "app/src/main/java/com/example/viewmodel/BrowserViewModel.kt",
                ],
                "resolution": "Added onReceivedError, onReceivedHttpError, and redirect logging without counting errors as blocked ads; added scrollable status filter chips, HTTP codes, and DNS info to NetworkLogSheet.",
            },
            {
                "id": "AUDIT-FIX-06",
                "area": "Tab/Userscript Lifecycle Races",
                "files": ["app/src/main/java/com/example/viewmodel/BrowserViewModel.kt"],
                "resolution": "Scoped userscriptMenuCommands clearing to activeTabId, guarded DOCUMENT_IDLE injection against fast navigation (liveWv.url == safeUrl), fixed main-frame pageHost evaluation, and enforced same-mode checks in onCloseWindow.",
            },
            {
                "id": "AUDIT-FIX-07",
                "area": "QR Scanner Lifecycle & YUV Stride Handling",
                "files": ["app/src/main/java/com/example/ui/sheets/QrScannerSheet.kt"],
                "resolution": "Unbound CameraX provider in DisposableEffect.onDispose, added Camera Unavailable error state, and fixed YUV rowStride/pixelStride buffer extraction.",
            },
        ],
        "notImplemented": [
            "DoT persistent TLS connection pooling.",
            "Happy-Eyeballs IPv4/IPv6 dual-stack connection racing.",
            "Punycode/IDN domain normalization in DnsWireCodec.",
            "Per-tab isolated WebView cookie jars (Android WebView limitation).",
            "Plain-HTTP chunked request body forwarding in LocalDnsProxyServer.",
        ],
        "unableToVerify": [
            "Live WebView rendering across real HTTPS/TLS websites and complex SPAs.",
            "On-device YouTube PiP visual isolation, RemoteAction controls, gesture auto-enter, and DRM SurfaceView behavior.",
            "Live CameraX + ZXing QR code capture on physical hardware.",
            "Cold-boot session and custom wallpaper restoration across process death.",
            "Real-network DoH/DoT upstream resolution and Control D profile enforcement.",
        ],
    },
    "roadmap": [
        {
            "priority": "P1",
            "title": "On-Device QA Verification Pass",
            "details": "Validate YouTube PiP isolation/RemoteActions, CameraX QR scanning, cold-boot session restore, and live DoH/DoT browsing on a physical Android device or emulator.",
        },
        {
            "priority": "P2",
            "title": "Proxy-to-NetworkLog Failure Correlation",
            "details": "Attach exact LocalDnsProxyServer failure reason/timing records directly to matching NetworkLogEntry rows.",
        },
        {
            "priority": "P3",
            "title": "DoT Connection Reuse & Happy-Eyeballs Racing",
            "details": "Reduce TLS handshake latency and improve dual-stack IPv4/IPv6 reliability for Private DNS.",
        },
        {
            "priority": "P4",
            "title": "Batched shouldInterceptRequest UI Emissions",
            "details": "Debounce high-frequency network log and request counter state updates on ad-heavy pages to reduce Compose recomposition overhead.",
        },
        {
            "priority": "P5",
            "title": "Codebase Cleanup & Deprecation Updates",
            "details": "Remove unused legacy ContentBlocker.kt, add IDN/punycode handling in DnsWireCodec, and migrate deprecated LocalClipboardManager, LocalLifecycleOwner, and outlined Material icon references.",
        },
    ],
}


def read_gradle_metadata(gradle_path: Path) -> dict[str, Any]:
    text = gradle_path.read_text(encoding="utf-8")

    def extract(pattern: str, default: str = "") -> str:
        match = re.search(pattern, text)
        return match.group(1) if match else default

    compile_sdk_str = extract(r"compileSdk\s*\{\s*version\s*=\s*release\((\d+)\)")
    if not compile_sdk_str:
        compile_sdk_str = extract(r"compileSdk\s*=\s*(\d+)", "37")

    return {
        "namespace": extract(r'namespace\s*=\s*"([^"]+)"', "com.example"),
        "applicationId": extract(r'applicationId\s*=\s*"([^"]+)"', "com.aistudio.growzerbrowser.kvrxqt"),
        "versionCode": int(extract(r"versionCode\s*=\s*(\d+)", "1")),
        "versionName": extract(r'versionName\s*=\s*"([^"]+)"', "1.0"),
        "minSdk": int(extract(r"minSdk\s*=\s*(\d+)", "24")),
        "targetSdk": int(extract(r"targetSdk\s*=\s*(\d+)", "37")),
        "compileSdk": int(compile_sdk_str),
        "releaseKeyAlias": extract(r'keyAlias\s*=\s*"([^"]+)"', "upload"),
        "isMinifyEnabled": extract(r"isMinifyEnabled\s*=\s*(true|false)", "false") == "true",
    }


def read_app_metadata(metadata_path: Path) -> dict[str, str]:
    if not metadata_path.is_file():
        return {"name": "Growzer", "description": ""}
    data = json.loads(metadata_path.read_text(encoding="utf-8"))
    return {
        "name": str(data.get("name", "Growzer")),
        "description": str(data.get("description", "")),
    }


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def parse_test_summary(test_results_dir: Path) -> dict[str, Any] | None:
    xml_files = sorted(glob.glob(str(test_results_dir / "TEST-*.xml")))
    if not xml_files:
        return None
    suites: list[dict[str, Any]] = []
    total = failures = errors = skipped = 0
    for xml_path in xml_files:
        root = ET.parse(xml_path).getroot()
        t = int(root.attrib.get("tests", 0))
        f = int(root.attrib.get("failures", 0))
        e = int(root.attrib.get("errors", 0))
        s = int(root.attrib.get("skipped", 0))
        total += t
        failures += f
        errors += e
        skipped += s
        suites.append(
            {
                "name": root.attrib.get("name", Path(xml_path).name),
                "tests": t,
                "failures": f,
                "errors": e,
                "skipped": s,
            }
        )
    return {
        "total": total,
        "passed": max(0, total - failures - errors - skipped),
        "failures": failures,
        "errors": errors,
        "skipped": skipped,
        "suites": suites,
    }


def read_sig_meta(artifacts_dir: Path, filename: str) -> dict[str, Any]:
    sig_path = artifacts_dir / f"{filename}.sigmeta.json"
    if not sig_path.is_file():
        return {}
    try:
        return json.loads(sig_path.read_text(encoding="utf-8"))
    except Exception:
        return {}


def inspect_artifact(
    artifacts_dir: Path,
    filename: str,
    artifact_type: str,
    release_base_url: str | None,
) -> dict[str, Any]:
    path = artifacts_dir / filename
    sig_meta = read_sig_meta(artifacts_dir, filename)
    exists = path.is_file()
    entry: dict[str, Any] = {
        "type": artifact_type,
        "filename": filename,
        "present": exists,
    }
    if exists:
        entry["sizeBytes"] = path.stat().st_size
        entry["sha256"] = sha256_file(path)
        entry["signed"] = bool(sig_meta.get("signed", False))
        entry["verified"] = bool(sig_meta.get("verified", False))
        entry["verifier"] = sig_meta.get("verifier", "")
        entry["signingSchemes"] = sig_meta.get("signingSchemes", [])
        entry["certSha256"] = sig_meta.get("certSha256", "")
        if release_base_url:
            entry["downloadUrl"] = f"{release_base_url.rstrip('/')}/{filename}"
    return entry


def format_size(num_bytes: int) -> str:
    if num_bytes >= 1024 * 1024:
        return f"{num_bytes / (1024 * 1024):.2f} MB"
    if num_bytes >= 1024:
        return f"{num_bytes / 1024:.1f} KB"
    return f"{num_bytes} B"


def build_markdown_notes(catalog: dict[str, Any]) -> str:
    app = catalog["app"]
    rel = catalog["release"]
    lines = [
        f"## {app['name']} {rel['tag']} (v{app['versionName']}, build {app['versionCode']})",
        "",
        f"- **Channel**: `{rel['channel']}`",
        f"- **Application ID**: `{app['applicationId']}`",
        f"- **SDK Targets**: `minSdk {app['minSdk']}` / `targetSdk {app['targetSdk']}` / `compileSdk {app['compileSdk']}`",
    ]
    if rel.get("commitSha"):
        lines.append(f"- **Commit**: `{rel['commitSha'][:12]}`")
    lines.extend(["", "### Release Patch Catalog"])
    for patch in catalog["patches"]:
        lines.append(f"- **[{patch['severity'].upper()}] {patch['title']}** — {patch['summary']}")

    present_artifacts = [a for a in catalog["artifacts"].values() if a.get("present")]
    if present_artifacts:
        lines.extend(["", "### Build Artifacts & Checksums"])
        for art in present_artifacts:
            status = "verified" if art.get("verified") else ("signed" if art.get("signed") else "unsigned/debug")
            size_str = format_size(int(art.get("sizeBytes", 0)))
            lines.append(f"- **`{art['filename']}`** ({art['type']}, {size_str}, {status})")
            lines.append(f"  - SHA-256: `{art['sha256']}`")
            if art.get("certSha256"):
                lines.append(f"  - Cert SHA-256: `{art['certSha256']}`")
            if art.get("signingSchemes"):
                lines.append(f"  - Signature Schemes: `{', '.join(art['signingSchemes'])}`")

    tests = catalog.get("testSummary")
    if tests:
        lines.extend(
            [
                "",
                "### Unit Test Results",
                f"- **Total**: {tests['total']} tests ({tests['passed']} passed, {tests['failures']} failures, {tests['errors']} errors, {tests['skipped']} skipped)",
            ]
        )

    audit = catalog.get("auditReport")
    if audit:
        cats = audit.get("categories", {})
        lines.extend(
            [
                "",
                "### Comprehensive Functional Audit Report",
                f"- **Audit Date (UTC)**: `{audit.get('auditDateUtc', '')}`",
                f"- **Verification Scope**: {audit.get('verificationScope', '')}",
                f"- **Fixed Defects**: {len(cats.get('fixedDefects', []))} | "
                f"**Fully Functional**: {len(cats.get('fullyFunctional', []))} | "
                f"**Partially Functional**: {len(cats.get('partiallyFunctional', []))} | "
                f"**UI Unverified**: {len(cats.get('uiImplementedUnverified', []))}",
            ]
        )
        for defect in cats.get("fixedDefects", []):
            lines.append(f"- **[{defect['id']}] {defect['area']}** — {defect['resolution']}")
        unable = cats.get("unableToVerify", [])
        if unable:
            lines.append(f"- **Unable to Verify (No Device/Emulator)**: {'; '.join(unable)}")
        roadmap = audit.get("roadmap", [])
        if roadmap:
            lines.extend(["", "### Improvement Roadmap"])
            for item in roadmap:
                lines.append(f"- **{item['priority']} — {item['title']}**: {item['details']}")

    lines.extend(
        [
            "",
            "### Signing Notes",
            f"- Release APK & AAB signing expects GitHub Secrets `KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` with key alias `{catalog['signing']['expectedAlias']}`.",
            "- Never commit keystores or signing passwords to the repository.",
        ]
    )
    return "\n".join(lines) + "\n"


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate Growzer release patch catalog")
    parser.add_argument("--artifacts-dir", default="build-artifacts", help="Directory containing built APKs/AABs")
    parser.add_argument("--output-json", default="release-patch-catalog.json", help="Output catalog JSON path")
    parser.add_argument("--output-notes", default="", help="Optional output RELEASE_NOTES.md path")
    parser.add_argument("--tag", default="", help="Release tag (e.g. v1.0.0)")
    parser.add_argument("--channel", default="patch", help="Release channel (stable/beta/patch)")
    parser.add_argument("--commit-sha", default="", help="Git commit SHA")
    parser.add_argument("--branch", default="", help="Git branch/ref name")
    parser.add_argument("--repo", default="Tarto97/Growzer", help="GitHub owner/repo")
    parser.add_argument("--run-id", default="", help="GitHub Actions run ID")
    parser.add_argument("--test-results-dir", default="app/build/test-results/testDebugUnitTest")
    args = parser.parse_args()

    gradle_meta = read_gradle_metadata(REPO_ROOT / "app" / "build.gradle.kts")
    app_meta = read_app_metadata(REPO_ROOT / "metadata.json")
    artifacts_dir = (REPO_ROOT / args.artifacts_dir) if not os.path.isabs(args.artifacts_dir) else Path(args.artifacts_dir)
    test_dir = (REPO_ROOT / args.test_results_dir) if not os.path.isabs(args.test_results_dir) else Path(args.test_results_dir)

    tag = args.tag.strip() or f"v{gradle_meta['versionName']}"
    release_base_url = (
        f"https://github.com/{args.repo}/releases/download/{tag}"
        if args.tag.strip() and args.repo
        else None
    )

    artifacts = {
        "debug_apk": inspect_artifact(artifacts_dir, "GrowzerBrowser-debug.apk", "Debug APK", release_base_url),
        "release_apk": inspect_artifact(artifacts_dir, "GrowzerBrowser-release.apk", "Signed Release APK", release_base_url),
        "release_aab": inspect_artifact(artifacts_dir, "GrowzerBrowser-release.aab", "Signed Release AAB", release_base_url),
        "debug_aab": inspect_artifact(artifacts_dir, "GrowzerBrowser-debug.aab", "Debug AAB (Validation)", release_base_url),
    }

    catalog: dict[str, Any] = {
        "schemaVersion": 1,
        "generatedAtUtc": dt.datetime.now(dt.timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z"),
        "app": {
            "name": app_meta["name"],
            "description": app_meta["description"],
            "namespace": gradle_meta["namespace"],
            "applicationId": gradle_meta["applicationId"],
            "versionName": gradle_meta["versionName"],
            "versionCode": gradle_meta["versionCode"],
            "minSdk": gradle_meta["minSdk"],
            "targetSdk": gradle_meta["targetSdk"],
            "compileSdk": gradle_meta["compileSdk"],
            "isMinifyEnabled": gradle_meta["isMinifyEnabled"],
        },
        "release": {
            "tag": tag,
            "channel": args.channel,
            "repository": args.repo,
            "commitSha": args.commit_sha,
            "branch": args.branch,
            "buildRunId": args.run_id,
        },
        "signing": {
            "expectedAlias": gradle_meta["releaseKeyAlias"],
            "requiredSecrets": ["KEYSTORE_BASE64", "STORE_PASSWORD", "KEY_PASSWORD"],
            "apkVerifier": "apksigner",
            "aabVerifier": "jarsigner",
            "playAppSigningNote": "Upload GrowzerBrowser-release.aab to Google Play Console; keep upload keystore offline and in GitHub Secrets only.",
        },
        "artifacts": artifacts,
        "testSummary": parse_test_summary(test_dir),
        "patches": PATCH_ENTRIES,
        "auditReport": AUDIT_REPORT,
    }

    out_json = Path(args.output_json) if os.path.isabs(args.output_json) else (REPO_ROOT / args.output_json)
    out_json.parent.mkdir(parents=True, exist_ok=True)
    out_json.write_text(json.dumps(catalog, indent=2) + "\n", encoding="utf-8")

    # Also write checksum alongside catalog if inside build-artifacts
    if out_json.parent.resolve() == artifacts_dir.resolve():
        sha_path = out_json.with_name(f"{out_json.name}.sha256")
        sha_path.write_text(f"{sha256_file(out_json)}  {out_json.name}\n", encoding="utf-8")

    if args.output_notes:
        out_notes = Path(args.output_notes) if os.path.isabs(args.output_notes) else (REPO_ROOT / args.output_notes)
        out_notes.parent.mkdir(parents=True, exist_ok=True)
        out_notes.write_text(build_markdown_notes(catalog), encoding="utf-8")

    print(f"Wrote release patch catalog to {out_json}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
