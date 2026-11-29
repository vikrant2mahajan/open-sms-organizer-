package dev.opensms.core.classifier

import dev.opensms.core.model.SmsCategory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SmsHygieneEngineTest {
    private val enricher = SmsEnricher()
    private val now = 1_760_000_000_000L
    private val hour = 3_600_000L
    private val day = 86_400_000L

    @Test
    fun `default opt-in policy selects zero messages for deletion`() {
        val oldOtp = enricher.enrich(1, 1, "TX-SWIGGY-S", null, "Use 6363 as OTP", now - 48 * hour, isRead = true)
        val oldPromo = enricher.enrich(2, 2, "VK-OFFERS-P", null, "Flat 50% OFF mega sale!", now - 90 * day, isRead = true)

        val candidates = SmsHygieneEngine.findCleanupCandidates(listOf(oldOtp, oldPromo), HygienePolicy(), now)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `opt-in policy cleans expired read OTPs and promos while protecting unread and starred`() {
        val readOldOtp = enricher.enrich(1, 1, "TX-SWIGGY-S", null, "Use 6363 as OTP", now - 25 * hour, isRead = true)
        val unreadOldOtp = enricher.enrich(2, 1, "TX-SWIGGY-S", null, "Use 9999 as OTP", now - 25 * hour, isRead = false)
        val starredOldPromo = enricher.enrich(3, 2, "VK-OFFERS-P", null, "Flat 50% OFF mega sale!", now - 40 * day, isRead = true, isStarred = true)
        val oldPromo = enricher.enrich(4, 2, "VK-OFFERS-P", null, "Flat 50% OFF mega sale!", now - 40 * day, isRead = true)

        val policy = HygienePolicy(
            autoDeleteReadOtpAfterHours = 24,
            autoDeletePromotionsAfterDays = 30,
        )
        val candidates = SmsHygieneEngine.findCleanupCandidates(
            listOf(readOldOtp, unreadOldOtp, starredOldPromo, oldPromo),
            policy,
            now,
        )

        assertEquals(setOf(1L, 4L), candidates.map { it.messageId }.toSet())
    }

    @Test
    fun `custom category rule overrides default classification`() {
        val msg = enricher.enrich(10, 1, "VK-SOCIETY-P", null, "Monthly maintenance receipt generated", now)
        val rule = CustomCategoryRule(id = "r1", senderContains = "SOCIETY", targetCategory = SmsCategory.PERSONAL)
        val updated = SmsHygieneEngine.applyCustomRules(msg, listOf(rule))
        assertEquals(SmsCategory.PERSONAL, updated.category)
    }
}
