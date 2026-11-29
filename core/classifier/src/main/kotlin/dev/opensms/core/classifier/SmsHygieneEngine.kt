package dev.opensms.core.classifier

import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage

/**
 * Opt-in SMS hygiene policy (FR-08).
 * All auto-deletion rules default to disabled (null) so Open SMS never deletes
 * user messages without explicit consent. Starred messages are always protected.
 */
data class HygienePolicy(
    val autoDeleteReadOtpAfterHours: Int? = null,
    val autoDeletePromotionsAfterDays: Int? = null,
    val autoDeleteSpamAfterDays: Int? = null,
    val protectStarred: Boolean = true,
)

data class HygieneCandidate(
    val messageId: Long,
    val reason: String,
)

data class CustomCategoryRule(
    val id: String,
    val senderContains: String? = null,
    val bodyContains: String? = null,
    val targetCategory: SmsCategory,
)

object SmsHygieneEngine {
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 86_400_000L

    fun findCleanupCandidates(
        messages: List<SmsMessage>,
        policy: HygienePolicy,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<HygieneCandidate> {
        val candidates = mutableListOf<HygieneCandidate>()

        for (msg in messages) {
            if (policy.protectStarred && msg.isStarred) continue
            val ageMs = (nowMillis - msg.timestampMillis).coerceAtLeast(0L)

            val otpHours = policy.autoDeleteReadOtpAfterHours
            if (otpHours != null && msg.otp != null && msg.isRead && ageMs >= otpHours * HOUR_MS) {
                candidates += HygieneCandidate(msg.id, "Read OTP older than ${otpHours}h")
                continue
            }

            val promoDays = policy.autoDeletePromotionsAfterDays
            if (promoDays != null && msg.category == SmsCategory.PROMOTION && ageMs >= promoDays * DAY_MS) {
                candidates += HygieneCandidate(msg.id, "Promotion older than ${promoDays}d")
                continue
            }

            val spamDays = policy.autoDeleteSpamAfterDays
            if (spamDays != null && msg.category == SmsCategory.SPAM && ageMs >= spamDays * DAY_MS) {
                candidates += HygieneCandidate(msg.id, "Spam older than ${spamDays}d")
                continue
            }
        }
        return candidates
    }

    fun applyCustomRules(
        message: SmsMessage,
        rules: List<CustomCategoryRule>,
    ): SmsMessage {
        for (rule in rules) {
            val senderMatches = rule.senderContains.isNullOrBlank() ||
                message.address.contains(rule.senderContains, ignoreCase = true) ||
                message.normalizedEntity.contains(rule.senderContains, ignoreCase = true)
            val bodyMatches = rule.bodyContains.isNullOrBlank() ||
                message.body.contains(rule.bodyContains, ignoreCase = true)

            if (senderMatches && bodyMatches && (!rule.senderContains.isNullOrBlank() || !rule.bodyContains.isNullOrBlank())) {
                return message.copy(
                    category = rule.targetCategory,
                    categoryConfidence = 1.0,
                )
            }
        }
        return message
    }
}
