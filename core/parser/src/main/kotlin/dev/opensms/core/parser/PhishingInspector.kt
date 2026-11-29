package dev.opensms.core.parser

import dev.opensms.core.model.PhishingAssessment
import dev.opensms.core.model.PhishingRiskLevel

object PhishingInspector {
    private val urlRegex = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
    private val ipLiteralRegex = Regex("""https?://\d{1,3}(?:\.\d{1,3}){3}""", RegexOption.IGNORE_CASE)

    private val urlShorteners = setOf(
        "bit.ly", "tinyurl.com", "t.co", "rb.gy", "cutt.ly", "is.gd", "shorturl.at", "ow.ly", "rebrand.ly",
    )

    private val carrierSpamPrefix = Regex(
        """^\s*(?:airtel|jio|vi|bsnl)?\s*warning\s*:\s*spam\b""",
        RegexOption.IGNORE_CASE,
    )

    private val urgencyScamPatterns = listOf(
        Regex("""\bkyc\b.{0,40}\b(expire|suspend|block|deactivat|update\s+immediately)""", RegexOption.IGNORE_CASE) to "Urgent KYC suspension threat",
        Regex("""\b(electricity|power)\b.{0,40}\b(disconnect|cut\s*off)\b""", RegexOption.IGNORE_CASE) to "Utility disconnection scam pattern",
        Regex("""\b(digital\s+arrest|customs\s+fee|parcel\s+seized|legal\s+action\s+within)\b""", RegexOption.IGNORE_CASE) to "Impersonation/coercion scam pattern",
        Regex("""\b(won|winner|lottery|prize|cashback\s+reward)\b.{0,40}\b(claim|click|link)\b""", RegexOption.IGNORE_CASE) to "Unsolicited prize/lottery lure",
        Regex("""\b(account|card|sim)\b.{0,30}\b(blocked|suspended|frozen)\b.{0,40}\b(click|verify|update)\b""", RegexOption.IGNORE_CASE) to "Account suspension phishing lure",
    )

    fun isCarrierTaggedSpam(body: String): Boolean = carrierSpamPrefix.containsMatchIn(body)

    fun inspect(body: String, isSavedContact: Boolean = false): PhishingAssessment {
        val reasons = mutableListOf<String>()
        val suspiciousUrls = mutableListOf<String>()
        var score = 0

        if (isCarrierTaggedSpam(body)) {
            reasons += "Carrier flagged this message as SPAM"
            score += 3
        }

        val urls = urlRegex.findAll(body).map { it.value.trimEnd('.', ',', ')', ']') }.toList()
        for (url in urls) {
            val host = extractHost(url)
            if (host.startsWith("xn--") || host.contains(".xn--")) {
                reasons += "Punycode / lookalike internationalized domain ($host)"
                suspiciousUrls += url
                score += 3
            }
            if (ipLiteralRegex.containsMatchIn(url)) {
                reasons += "Direct IP address URL instead of a domain"
                suspiciousUrls += url
                score += 3
            }
            if (url.lowercase().endsWith(".apk") || url.lowercase().contains(".apk?")) {
                reasons += "Direct Android APK download link"
                suspiciousUrls += url
                score += 4
            }
            if (host in urlShorteners && !isSavedContact) {
                reasons += "Shortened URL hides final destination ($host)"
                suspiciousUrls += url
                score += 2
            }
        }

        if (!isSavedContact) {
            for ((pattern, reason) in urgencyScamPatterns) {
                if (pattern.containsMatchIn(body)) {
                    reasons += reason
                    score += 2
                }
            }
        }

        val risk = when {
            score >= 4 -> PhishingRiskLevel.HIGH
            score >= 2 -> PhishingRiskLevel.MEDIUM
            score >= 1 -> PhishingRiskLevel.LOW
            else -> PhishingRiskLevel.NONE
        }

        return PhishingAssessment(
            riskLevel = risk,
            reasons = reasons.distinct(),
            suspiciousUrls = suspiciousUrls.distinct(),
        )
    }

    private fun extractHost(url: String): String {
        val withoutScheme = url.substringAfter("://", url)
        return withoutScheme.substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
    }
}
