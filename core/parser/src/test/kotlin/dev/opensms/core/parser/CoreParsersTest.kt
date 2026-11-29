package dev.opensms.core.parser

import dev.opensms.core.model.ExpenseCategory
import dev.opensms.core.model.PhishingRiskLevel
import dev.opensms.core.model.ReminderType
import dev.opensms.core.model.TransactionType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoreParsersTest {
    @Test
    fun `normalizes TRAI DLT headers to unified entity while preserving suffix`() {
        val hdfcS = SenderNormalizer.normalize("JM-HDFCBK-S")
        val hdfcT = SenderNormalizer.normalize("AD-HDFCBK-T")
        assertEquals("HDFC Bank", hdfcS.normalizedEntity)
        assertEquals('S', hdfcS.dltSuffix)
        assertEquals("HDFC Bank", hdfcT.normalizedEntity)
        assertEquals('T', hdfcT.dltSuffix)
    }

    @Test
    fun `extracts OTP and high-risk payment context without false positives`() {
        val paymentOtp = OtpParser.extract("482910 is your OTP for Rs.50,000.00 UPI transfer on HDFC Bank. Do not share.")
        assertNotNull(paymentOtp)
        assertEquals("482910", paymentOtp!!.code)
        assertTrue(paymentOtp.isHighRisk)
        assertNotNull(paymentOtp.associatedAmount)

        val instamartOtp = OtpParser.extract("Swiggy Instamart: Use 6363 to access your account.")
        assertNotNull(instamartOtp)
        assertEquals("6363", instamartOtp!!.code)

        val notAnOtp = OtpParser.extract("Spent Rs.1343 On HDFC Bank Card ending 1234 at Swiggy on 28 Nov 2026.")
        assertNull(notAnOtp)
    }

    @Test
    fun `detects phishing URLs, APK lures, and carrier spam warnings locally`() {
        val apkScam = PhishingInspector.inspect(
            "Your KYC is suspended! Click http://192.168.1.50/update-kyc.apk immediately to avoid account block.",
            isSavedContact = false,
        )
        assertEquals(PhishingRiskLevel.HIGH, apkScam.riskLevel)
        assertTrue(apkScam.shouldDisableLinks)
        assertTrue(apkScam.suspiciousUrls.isNotEmpty())

        val carrierSpam = PhishingInspector.inspect("Airtel Warning: SPAM | Connect with our loan desk now", isSavedContact = false)
        assertTrue(PhishingInspector.isCarrierTaggedSpam("Airtel Warning: SPAM | Connect now"))
        assertTrue(carrierSpam.riskLevel >= PhishingRiskLevel.MEDIUM)
    }

    @Test
    fun `parses bank debit, balance, and classifies merchant into expense category`() {
        val tx = FinanceParser.parse(
            messageId = 101L,
            rawSender = "AD-HDFCBK-S",
            body = "Spent Rs.1,343.50 On HDFC Bank Card XX1234 at Swiggy on 28 Nov. Avbl bal Rs.45,200.00",
            timestampMillis = 1_764_300_000_000L,
        )
        assertNotNull(tx)
        assertEquals(TransactionType.DEBIT, tx!!.type)
        assertEquals(1343.50, tx.amount, 0.001)
        assertEquals("INR", tx.currency)
        assertEquals("HDFC Bank", tx.institution)
        assertEquals("1234", tx.accountLast4)
        assertEquals(ExpenseCategory.FOOD_DINING, tx.expenseCategory)
        assertEquals(45200.0, tx.availableBalance!!, 0.001)
    }

    @Test
    fun `extracts insurance premium and flight PNR reminders`() {
        val lic = ReminderParser.extract(
            messageId = 201L,
            rawSender = "JD-LICIND-S",
            body = "LIC Policy No 504478000 premium due Rs.15,000 due on 19 Dec 2026.",
        )
        assertNotNull(lic)
        assertEquals(ReminderType.INSURANCE_PREMIUM, lic!!.type)
        assertEquals(15000.0, lic.amount!!, 0.001)
        assertEquals("504478000", lic.referenceNumber)
        assertEquals("Pay now", lic.actionLabel)

        val flight = ReminderParser.extract(
            messageId = 202L,
            rawSender = "AX-INDIGO-S",
            body = "IndiGo Flight 6E-204 confirmed. PNR: AB12CD departure on 22 Dec 2026.",
        )
        assertNotNull(flight)
        assertEquals(ReminderType.TRAVEL_BOOKING, flight!!.type)
        assertEquals("AB12CD", flight.referenceNumber)
        assertEquals("Copy PNR", flight.actionLabel)
    }
}
