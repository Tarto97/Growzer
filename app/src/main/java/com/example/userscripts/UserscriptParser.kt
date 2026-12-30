package com.example.userscripts

import com.example.core.UrlUtils

/**
 * Parses ==UserScript== metadata blocks, evaluates URL matching rules,
 * maps @grant entries to Growzer permissions, and compares semver versions.
 */
object UserscriptParser {

    private val blockRegex = Regex(
        pattern = """//\s*==UserScript==([\s\S]*?)//\s*==/UserScript==""",
        options = setOf(RegexOption.IGNORE_CASE)
    )
    private val lineRegex = Regex("""^\s*//\s*@([\w-]+)\s*(.*)$""")

    fun parseMetadata(rawCode: String): UserscriptMetadata {
        val block = blockRegex.find(rawCode)?.groupValues?.getOrNull(1).orEmpty()
        var name = "Untitled Script"
        var namespace = "growzer.local"
        var version = "1.0.0"
        var description = ""
        var author = ""
        val matches = mutableListOf<String>()
        val includes = mutableListOf<String>()
        val excludes = mutableListOf<String>()
        var runAt = UserscriptRunAt.DOCUMENT_END
        val grants = mutableListOf<String>()
        val requires = mutableListOf<String>()
        val resources = linkedMapOf<String, String>()
        var updateUrl: String? = null
        var downloadUrl: String? = null
        var noFrames = false

        block.lineSequence().forEach { rawLine ->
            val match = lineRegex.find(rawLine) ?: return@forEach
            val tag = match.groupValues[1].lowercase()
            val value = match.groupValues[2].trim()
            when (tag) {
                "name" -> if (value.isNotEmpty()) name = value
                "namespace" -> if (value.isNotEmpty()) namespace = value
                "version" -> if (value.isNotEmpty()) version = value
                "description" -> if (value.isNotEmpty()) description = value
                "author" -> if (value.isNotEmpty()) author = value
                "match" -> if (value.isNotEmpty()) matches.add(value)
                "include" -> if (value.isNotEmpty()) includes.add(value)
                "exclude" -> if (value.isNotEmpty()) excludes.add(value)
                "run-at" -> runAt = UserscriptRunAt.fromId(value)
                "grant" -> if (value.isNotEmpty()) grants.add(value)
                "require" -> if (value.isNotEmpty()) requires.add(value)
                "resource" -> {
                    val parts = value.split(Regex("\\s+"), limit = 2)
                    if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        resources[parts[0]] = parts[1].trim()
                    }
                }
                "updateurl" -> if (value.startsWith("http://", true) || value.startsWith("https://", true)) {
                    updateUrl = value
                }
                "downloadurl" -> if (value.startsWith("http://", true) || value.startsWith("https://", true)) {
                    downloadUrl = value
                }
                "noframes" -> noFrames = true
            }
        }

        return UserscriptMetadata(
            name = name,
            namespace = namespace,
            version = version,
            description = description,
            author = author,
            matches = matches,
            includes = includes,
            excludes = excludes,
            runAt = runAt,
            grants = grants.distinct(),
            requires = requires.distinct(),
            resources = resources,
            updateUrl = updateUrl,
            downloadUrl = downloadUrl,
            noFrames = noFrames
        )
    }

    fun mapPermissions(grants: List<String>): Set<UserscriptPermission> {
        val result = linkedSetOf<UserscriptPermission>()
        grants.forEach { raw ->
            val g = raw.trim().lowercase()
            if (g == "none" || g.isEmpty() || g == "gm_info" || g == "gm.info" || g == "gm_log") {
                return@forEach
            }
            when {
                g in setOf(
                    "gm_getvalue", "gm_setvalue", "gm_deletevalue", "gm_listvalues",
                    "gm.getvalue", "gm.setvalue", "gm.deletevalue", "gm.listvalues"
                ) -> result.add(UserscriptPermission.STORAGE)
                g in setOf("gm_xmlhttprequest", "gm.xmlhttprequest") ->
                    result.add(UserscriptPermission.NETWORK)
                g in setOf("gm_addstyle", "gm.addstyle") ->
                    result.add(UserscriptPermission.STYLE)
                g in setOf("gm_registermenucommand", "gm.registermenucommand") ->
                    result.add(UserscriptPermission.MENU)
                g in setOf("gm_notification", "gm.notification") ->
                    result.add(UserscriptPermission.NOTIFICATION)
                g in setOf("gm_openintab", "gm.openintab") ->
                    result.add(UserscriptPermission.OPEN_TAB)
                g in setOf("gm_setclipboard", "gm.setclipboard") ->
                    result.add(UserscriptPermission.CLIPBOARD)
                g in setOf("gm_download", "gm.download") ->
                    result.add(UserscriptPermission.DOWNLOAD)
            }
        }
        return result
    }

    fun matchesUrl(
        metadata: UserscriptMetadata,
        url: String,
        allowOnInternalPages: Boolean = false
    ): Boolean {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return false
        val isHttp = trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)
        if (!isHttp && !allowOnInternalPages) return false

        // Explicit @exclude always wins
        if (metadata.excludes.any { matchPattern(it, trimmed) }) {
            return false
        }

        // Must satisfy at least one @match or @include
        val rules = metadata.matches + metadata.includes
        if (rules.isEmpty()) return false
        return rules.any { matchPattern(it, trimmed) }
    }

    fun matchesHost(metadata: UserscriptMetadata, host: String): Boolean {
        if (host.isBlank()) return false
        return matchesUrl(metadata, "https://$host/")
    }

    fun isUrlOnDisabledHost(url: String, disabledHosts: Set<String>): Boolean {
        if (disabledHosts.isEmpty()) return false
        val host = UrlUtils.extractHost(url).lowercase().removePrefix("www.")
        if (host.isBlank()) return false
        return disabledHosts.any { raw ->
            val d = raw.trim().lowercase().removePrefix("www.")
            d.isNotEmpty() && (host == d || host.endsWith(".$d"))
        }
    }

    fun isUserscriptUrl(url: String): Boolean {
        val clean = url.substringBefore('#').substringBefore('?').lowercase()
        return clean.endsWith(".user.js")
    }

    fun matchPattern(pattern: String, url: String): Boolean {
        val p = pattern.trim()
        if (p.isEmpty()) return false
        if (p == "<all_urls>" || p == "*") {
            return url.startsWith("http://", true) || url.startsWith("https://", true)
        }
        // Regex literal /pattern/
        if (p.length >= 2 && p.startsWith("/") && p.endsWith("/")) {
            return runCatching {
                Regex(p.substring(1, p.length - 1), RegexOption.IGNORE_CASE).containsMatchIn(url)
            }.getOrDefault(false)
        }
        // Chrome/Userscript match pattern: scheme://host/path
        val schemeSplit = p.indexOf("://")
        if (schemeSplit > 0) {
            val schemePattern = p.substring(0, schemeSplit).lowercase()
            val rest = p.substring(schemeSplit + 3)
            val pathStart = rest.indexOf('/')
            val hostPattern = (if (pathStart >= 0) rest.substring(0, pathStart) else rest).lowercase()
            val pathPattern = if (pathStart >= 0) rest.substring(pathStart) else "/*"

            val urlScheme = url.substringBefore("://", "").lowercase()
            val urlRest = url.substringAfter("://", "")
            val urlHost = urlRest.substringBefore('/').substringBefore(':').lowercase()
            val urlPath = "/" + urlRest.substringAfter('/', "")

            val schemeOk = when (schemePattern) {
                "*" -> urlScheme == "http" || urlScheme == "https"
                else -> urlScheme == schemePattern
            }
            if (!schemeOk) return false

            val hostOk = when {
                hostPattern == "*" -> true
                hostPattern.startsWith("*.") -> {
                    val base = hostPattern.removePrefix("*.")
                    urlHost == base || urlHost.endsWith(".$base")
                }
                else -> wildcardToRegex(hostPattern).matches(urlHost)
            }
            if (!hostOk) return false

            return wildcardToRegex(pathPattern).matches(urlPath)
        }

        // Generic @include wildcard match
        return wildcardToRegex(p).matches(url)
    }

    private fun wildcardToRegex(pattern: String): Regex {
        val sb = StringBuilder("^")
        pattern.forEach { ch ->
            when (ch) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                '.', '+', '(', ')', '[', ']', '{', '}', '^', '$', '|', '\\' -> sb.append('\\').append(ch)
                else -> sb.append(ch)
            }
        }
        sb.append('$')
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }

    /**
     * Returns true if [remote] represents a strictly newer version than [installed].
     */
    fun isNewerVersion(remote: String, installed: String): Boolean {
        val rParts = parseVersionParts(remote)
        val iParts = parseVersionParts(installed)
        val maxLen = maxOf(rParts.size, iParts.size)
        for (idx in 0 until maxLen) {
            val r = rParts.getOrElse(idx) { 0 }
            val i = iParts.getOrElse(idx) { 0 }
            if (r != i) return r > i
        }
        return false
    }

    private fun parseVersionParts(version: String): List<Int> {
        val cleaned = version.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-').substringBefore('+')
        return cleaned.split('.').mapNotNull { seg ->
            seg.takeWhile { it.isDigit() }.toIntOrNull()
        }.ifEmpty { listOf(0) }
    }

    fun formatMetadataTemplate(
        name: String = "My Growzer Script",
        matchUrl: String = "https://*/*",
        version: String = "1.0.0",
        description: String = "Custom page enhancement",
        author: String = "You"
    ): String = """
        // ==UserScript==
        // @name         $name
        // @namespace    growzer.local
        // @version      $version
        // @description  $description
        // @author       $author
        // @match        $matchUrl
        // @run-at       document-end
        // @grant        GM_getValue
        // @grant        GM_setValue
        // @grant        GM_addStyle
        // ==/UserScript==

        (function() {
            'use strict';
            GM_log('Running ' + GM_info.script.name);
        })();
    """.trimIndent()
}
