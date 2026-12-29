package com.example.privacy.adblock

/**
 * Safe, untrusted-input filter list parser supporting common ABP, AdGuard-compatible,
 * and hosts-file syntax.
 *
 * Security guarantees:
 * - Never executes or stores scriptlet / JS injection rules (`#%#`, `##+js(`, `javascript:`).
 * - Rejects CSS payloads containing `<`, `>`, `{`, `}`, `;`, `url(`, `@import`, or `expression(`.
 * - Caps rule count per subscription to prevent OOM on hostile/corrupt lists.
 * - Deduplicates identical rules using canonical signatures.
 */
object FilterRuleParser {

    const val DEFAULT_MAX_RULES_PER_LIST = 60_000

    private val domainRegex = Regex(
        "^(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}$"
    )
    private val hostsLineRegex = Regex(
        "^(?:0\\.0\\.0\\.0|127\\.0\\.0\\.1)\\s+([a-zA-Z0-9.-]+)(?:\\s.*)?$"
    )
    private val unsafeCssTokens = listOf("<", ">", "{", "}", ";", "url(", "@import", "expression(", "javascript:")

    fun parseList(
        rawText: String,
        category: FilterCategory,
        sourceId: String,
        maxRules: Int = DEFAULT_MAX_RULES_PER_LIST
    ): ParseResult {
        val networkRules = mutableListOf<NetworkRule>()
        val cosmeticRules = mutableListOf<CosmeticRule>()
        val seenKeys = HashSet<String>(minOf(rawText.length / 28, 4096).coerceAtLeast(64))

        var skipped = 0
        var duplicates = 0
        var unsafeSkipped = 0

        val lines = rawText.lineSequence()
        for (rawLine in lines) {
            if (networkRules.size + cosmeticRules.size >= maxRules) {
                skipped++
                continue
            }
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("[Adblock", ignoreCase = true)) {
                skipped++
                continue
            }

            // Explicitly reject scriptlet/JS injection directives as untrusted
            if (isUnsafeScriptRule(line)) {
                unsafeSkipped++
                continue
            }

            // Hosts-file entry (0.0.0.0 domain.com / 127.0.0.1 domain.com)
            val hostsMatch = hostsLineRegex.matchEntire(line)
            if (hostsMatch != null) {
                val host = hostsMatch.groupValues[1].lowercase().removePrefix("www.")
                if (host == "localhost" || host == "localhost.localdomain" || !domainRegex.matches(host)) {
                    skipped++
                    continue
                }
                val key = "D|B|$host"
                if (!seenKeys.add(key)) {
                    duplicates++
                    continue
                }
                networkRules.add(
                    NetworkRule(
                        rawRule = line,
                        domain = host,
                        domainAnchored = true,
                        category = category,
                        sourceId = sourceId
                    )
                )
                continue
            }

            // Plain comment starting with '#' (after checking cosmetic syntax below)
            if (line.startsWith("#") && !line.startsWith("##") && !line.startsWith("#@#")) {
                skipped++
                continue
            }

            // Cosmetic rule (`##selector` or `domain.com##selector` or `domain.com#@#selector`)
            if (line.contains("#@#") || line.contains("##")) {
                val cosmetic = parseCosmeticRule(line, category, sourceId)
                if (cosmetic == null) {
                    if (line.contains("javascript:", ignoreCase = true) || unsafeCssTokens.any { line.contains(it, ignoreCase = true) }) {
                        unsafeSkipped++
                    } else {
                        skipped++
                    }
                    continue
                }
                val key = "C|${if (cosmetic.isException) "E" else "B"}|${cosmetic.includeDomains.sorted()}|${cosmetic.excludeDomains.sorted()}|${cosmetic.selector}"
                if (!seenKeys.add(key)) {
                    duplicates++
                    continue
                }
                cosmeticRules.add(cosmetic)
                continue
            }

            // Network rule (ABP / AdGuard subset)
            val net = parseNetworkRule(line, category, sourceId)
            if (net == null) {
                skipped++
                continue
            }
            val key = "N|${if (net.isException) "E" else "B"}|${net.domain ?: ""}|${net.urlPattern ?: ""}|${net.thirdPartyOnly}|${net.firstPartyOnly}|${net.includeDomains.sorted()}|${net.excludeDomains.sorted()}"
            if (!seenKeys.add(key)) {
                duplicates++
                continue
            }
            networkRules.add(net)
        }

        return ParseResult(
            networkRules = networkRules,
            cosmeticRules = cosmeticRules,
            skippedCount = skipped,
            duplicateCount = duplicates,
            unsafeSkippedCount = unsafeSkipped
        )
    }

    fun validateCustomRule(rawInput: String): RuleValidationResult {
        val line = rawInput.trim()
        if (line.isEmpty()) {
            return RuleValidationResult(false, errorMessage = "Rule cannot be empty.")
        }
        if (line.startsWith("!") || line.startsWith("[Adblock", ignoreCase = true)) {
            return RuleValidationResult(false, errorMessage = "Comments are not executable rules.")
        }
        if (isUnsafeScriptRule(line)) {
            return RuleValidationResult(false, errorMessage = "Scriptlet / JS injection rules are blocked for security.")
        }
        if (line.contains("#@#") || line.contains("##")) {
            val cosmetic = parseCosmeticRule(line, FilterCategory.CUSTOM_LISTS, "custom")
                ?: return RuleValidationResult(false, errorMessage = "Invalid or unsafe CSS cosmetic selector.")
            val mode = if (cosmetic.isException) "Cosmetic exception" else "Element hiding"
            val scope = if (cosmetic.includeDomains.isEmpty()) "all sites" else cosmetic.includeDomains.joinToString(", ")
            return RuleValidationResult(true, ruleSummary = "$mode on $scope: ${cosmetic.selector}")
        }
        val hostsMatch = hostsLineRegex.matchEntire(line)
        if (hostsMatch != null) {
            val host = hostsMatch.groupValues[1].lowercase()
            return if (domainRegex.matches(host)) {
                RuleValidationResult(true, ruleSummary = "Hosts block domain: $host")
            } else {
                RuleValidationResult(false, errorMessage = "Invalid domain in hosts entry.")
            }
        }
        val net = parseNetworkRule(line, FilterCategory.CUSTOM_LISTS, "custom")
            ?: return RuleValidationResult(false, errorMessage = "Unsupported or invalid filter syntax. Try ||ads.example.com^, @@||site.com^, or example.com##.banner")
        val action = if (net.isException) "Allow exception" else "Block"
        val target = net.domain ?: net.urlPattern ?: ""
        val flags = buildList {
            if (net.thirdPartyOnly) add("third-party")
            if (net.firstPartyOnly) add("first-party")
            if (net.includeDomains.isNotEmpty()) add("on ${net.includeDomains.joinToString(",")}")
        }.joinToString(", ")
        return RuleValidationResult(
            isValid = true,
            ruleSummary = if (flags.isNotEmpty()) "$action: $target ($flags)" else "$action: $target"
        )
    }

    fun parseSingleRule(
        rawLine: String,
        category: FilterCategory,
        sourceId: String
    ): ParseResult = parseList(rawLine, category, sourceId, maxRules = 1)

    private fun isUnsafeScriptRule(line: String): Boolean {
        val lower = line.lowercase()
        return lower.contains("#%#") ||
            lower.contains("#$#") ||
            lower.contains("#@$#") ||
            lower.contains("##+js(") ||
            lower.contains("#@#+js(") ||
            lower.contains("javascript:") ||
            lower.contains("<script")
    }

    private fun parseCosmeticRule(
        line: String,
        category: FilterCategory,
        sourceId: String
    ): CosmeticRule? {
        val isException: Boolean
        val separator: String
        when {
            line.contains("#@#") -> {
                isException = true
                separator = "#@#"
            }
            line.contains("#?#") -> {
                // Extended CSS pseudo-classes (:has, :-abp-*) not executed in standard stylesheet injection
                return null
            }
            line.contains("##") -> {
                isException = false
                separator = "##"
            }
            else -> return null
        }

        val sepIdx = line.indexOf(separator)
        val domainsPart = line.substring(0, sepIdx).trim()
        val selector = line.substring(sepIdx + separator.length).trim()

        if (selector.isEmpty() || selector.length > 260) return null
        if (unsafeCssTokens.any { selector.contains(it, ignoreCase = true) }) return null

        val includes = mutableSetOf<String>()
        val excludes = mutableSetOf<String>()
        if (domainsPart.isNotEmpty()) {
            domainsPart.split(',').forEach { entry ->
                val token = entry.trim().lowercase()
                if (token.startsWith("~")) {
                    val d = token.removePrefix("~").removePrefix("www.")
                    if (domainRegex.matches(d)) excludes.add(d)
                } else {
                    val d = token.removePrefix("www.")
                    if (domainRegex.matches(d)) includes.add(d)
                }
            }
        }

        return CosmeticRule(
            rawRule = line,
            selector = selector,
            includeDomains = includes,
            excludeDomains = excludes,
            isException = isException,
            category = category,
            sourceId = sourceId
        )
    }

    private fun parseNetworkRule(
        rawLine: String,
        category: FilterCategory,
        sourceId: String
    ): NetworkRule? {
        var working = rawLine
        val isException = working.startsWith("@@")
        if (isException) working = working.removePrefix("@@")

        var thirdPartyOnly = false
        var firstPartyOnly = false
        val includeDomains = mutableSetOf<String>()
        val excludeDomains = mutableSetOf<String>()

        // Split ABP options after last unescaped '$'
        val dollarIdx = working.indexOf('$')
        if (dollarIdx != -1) {
            val optionsPart = working.substring(dollarIdx + 1).trim()
            working = working.substring(0, dollarIdx).trim()
            if (optionsPart.isNotEmpty()) {
                val options = optionsPart.split(',')
                for (opt in options) {
                    val cleanOpt = opt.trim().lowercase()
                    when {
                        cleanOpt == "third-party" || cleanOpt == "3p" -> thirdPartyOnly = true
                        cleanOpt == "~third-party" || cleanOpt == "first-party" || cleanOpt == "1p" -> firstPartyOnly = true
                        cleanOpt.startsWith("domain=") -> {
                            cleanOpt.removePrefix("domain=").split('|').forEach { dRaw ->
                                val token = dRaw.trim()
                                if (token.startsWith("~")) {
                                    val d = token.removePrefix("~").removePrefix("www.")
                                    if (domainRegex.matches(d)) excludeDomains.add(d)
                                } else {
                                    val d = token.removePrefix("www.")
                                    if (domainRegex.matches(d)) includeDomains.add(d)
                                }
                            }
                        }
                        // Ignore unsupported modifier flags safely without failing the rule if core pattern is valid
                        cleanOpt == "badfilter" || cleanOpt == "csp" || cleanOpt == "redirect" || cleanOpt.startsWith("redirect=") -> {
                            return null
                        }
                    }
                }
            }
        }

        if (working.isEmpty() || working.length > 300) return null

        // Regex literal rules `/.../` are skipped to keep evaluation fast & safe from ReDoS
        if (working.startsWith("/") && working.endsWith("/") && working.length > 2) {
            return null
        }

        // Domain-anchored rule: `||example.com^` or `||ads.example.com/path`
        if (working.startsWith("||")) {
            val body = working.removePrefix("||")
            val sepEnd = body.indexOfAny(charArrayOf('^', '/', '*', '?'))
            val candidateDomain = (if (sepEnd == -1) body else body.substring(0, sepEnd))
                .lowercase()
                .removePrefix("www.")
            val remainder = if (sepEnd == -1) "" else body.substring(sepEnd)

            if (domainRegex.matches(candidateDomain)) {
                val pureDomain = remainder.isEmpty() || remainder == "^"
                return NetworkRule(
                    rawRule = rawLine,
                    domain = candidateDomain,
                    urlPattern = if (pureDomain) null else normalizeSimplePattern(body),
                    domainAnchored = true,
                    category = category,
                    thirdPartyOnly = thirdPartyOnly,
                    firstPartyOnly = firstPartyOnly,
                    includeDomains = includeDomains,
                    excludeDomains = excludeDomains,
                    isException = isException,
                    sourceId = sourceId
                )
            }
        }

        // Pure bare domain typed by user (e.g. `doubleclick.net`)
        val maybeDomain = working.lowercase().removePrefix("www.").removeSuffix("^")
        if (domainRegex.matches(maybeDomain)) {
            return NetworkRule(
                rawRule = rawLine,
                domain = maybeDomain,
                domainAnchored = true,
                category = category,
                thirdPartyOnly = thirdPartyOnly,
                firstPartyOnly = firstPartyOnly,
                includeDomains = includeDomains,
                excludeDomains = excludeDomains,
                isException = isException,
                sourceId = sourceId
            )
        }

        // General URL substring/wildcard pattern
        val normalized = normalizeSimplePattern(working.removePrefix("|"))
        if (normalized.length < 4) return null

        return NetworkRule(
            rawRule = rawLine,
            urlPattern = normalized,
            domainAnchored = false,
            category = category,
            thirdPartyOnly = thirdPartyOnly,
            firstPartyOnly = firstPartyOnly,
            includeDomains = includeDomains,
            excludeDomains = excludeDomains,
            isException = isException,
            sourceId = sourceId
        )
    }

    private fun normalizeSimplePattern(raw: String): String =
        raw.trim().lowercase().trimEnd('^')
}
