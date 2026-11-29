package dev.opensms.core.classifier

import dev.opensms.core.model.SmsCategory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class SmsClassifierTest {
    private val enricher = SmsEnricher()

    @Test
    fun `routes carrier-tagged spam out of Personal into SPAM`() {
        val msg = enricher.enrich(
            id = 1L,
            threadId = 10L,
            rawAddress = "+919000000001",
            contactName = null,
            body = "Airtel Warning: SPAM | Connect with us for instant loan",
            timestampMillis = 1_764_000_000_000L,
        )
        assertEquals(SmsCategory.SPAM, msg.category)
    }

    @Test
    fun `content-first classification catches card spend and OTP on service headers`() {
        val cardSpend = enricher.enrich(
            id = 2L,
            threadId = 11L,
            rawAddress = "JD-HDFCBK-S",
            contactName = null,
            body = "Spent Rs.315.72 On HDFC Bank Card XX1234 at Zomato",
            timestampMillis = 1_764_000_000_000L,
        )
        assertEquals(SmsCategory.TRANSACTION, cardSpend.category)
        assertNotNull(cardSpend.transaction)

        val otpMsg = enricher.enrich(
            id = 3L,
            threadId = 12L,
            rawAddress = "TX-SWIGGY-S",
            contactName = null,
            body = "Swiggy Instamart: Use 6363 to access your account.",
            timestampMillis = 1_764_000_000_000L,
        )
        assertEquals(SmsCategory.TRANSACTION, otpMsg.category)
        assertNotNull(otpMsg.otp)
    }

    @Test
    fun `respects user overrides over automatic heuristics`() {
        val customEnricher = SmsEnricher(
            classifier = SmsClassifier(userOverrides = mapOf("VA-AMEXIN-S" to SmsCategory.TRANSACTION)),
        )
        val msg = customEnricher.enrich(
            id = 4L,
            threadId = 13L,
            rawAddress = "VA-AMEXIN-S",
            contactName = null,
            body = "Stay safe this festive season. Exclusive offer awaits!",
            timestampMillis = 1_764_000_000_000L,
        )
        assertEquals(SmsCategory.TRANSACTION, msg.category)
    }
}
