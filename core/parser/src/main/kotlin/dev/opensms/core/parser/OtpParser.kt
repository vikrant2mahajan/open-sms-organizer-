package dev.opensms.core.parser

import dev.opensms.core.model.OtpInfo

object OtpParser {
    private val otpTriggerKeywords = Regex(
        """\b(otp|one[\s-]*time[\s-]*(?:password|passcode|pin|code)|verification\s*code|security\s*code|login\s*code|auth(?:entication)?\s*code|passcode|use\s+\d{4,8}\s+to\s+(?:access|verify|login|sign\s*in|confirm))\b""",
        RegexOption.IGNORE_CASE,
    )

    // Matches explicit code patterns like "OTP is 482910", "OTP for txn of Rs. 499 at Zomato is 849201", "Use 6363 to access", "G-123456 is your Google verification code"
    private val codeAfterKeyword = Regex(
        """(?:otp|one[\s-]*time[\s-]*(?:password|passcode|pin|code)|verification\s*code|security\s*code|login\s*code|passcode|code|use)\s*(?:(?:for\s+.{1,60}?)?\s*is\b|:|-)?\s*[:\-]?\s*(?:[A-Z]-)?([0-9]{4,8})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val codeBeforeKeyword = Regex(
        """\b(?:[A-Z]-)?([0-9]{4,8})\s+(?:is\s+(?:your|the)\s+)?(?:[A-Za-z]+\s+)?(?:otp|one[\s-]*time|verification\s*code|security\s*code|login\s*code|passcode)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val amountPattern = Regex(
        """(?:rs\.?|inr|₹|\$|€|£)\s*([0-9,]+(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE,
    )

    private val highRiskKeywords = Regex(
        """\b(transfer|payment|transaction|txn|debit|upi|card|bank|aadhaar|kyc|sim\s*swap|beneficiary|add\s*payee)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val yearRange = 1990..2035

    fun extract(body: String): OtpInfo? {
        if (!otpTriggerKeywords.containsMatchIn(body)) return null

        val candidate = codeAfterKeyword.find(body)?.groupValues?.get(1)
            ?: codeBeforeKeyword.find(body)?.groupValues?.get(1)
            ?: return null

        // Guard against matching a calendar year as a 4-digit OTP unless preceded by explicit "OTP"
        if (candidate.length == 4 && candidate.toIntOrNull() in yearRange && !body.contains("otp", ignoreCase = true) && !body.contains("use $candidate", ignoreCase = true)) {
            return null
        }

        val amountMatch = amountPattern.find(body)
        val amountText = amountMatch?.value?.trim()
        val isHighRisk = highRiskKeywords.containsMatchIn(body) || amountText != null

        val contextLabel = when {
            body.contains("upi", ignoreCase = true) -> "UPI Verification"
            amountText != null -> "Payment OTP"
            body.contains("card", ignoreCase = true) -> "Card Transaction"
            body.contains("login", ignoreCase = true) || body.contains("sign in", ignoreCase = true) -> "Login"
            body.contains("delivery", ignoreCase = true) -> "Delivery"
            else -> "Verification"
        }

        return OtpInfo(
            code = candidate,
            contextLabel = contextLabel,
            associatedAmount = amountText,
            isHighRisk = isHighRisk,
        )
    }
}
