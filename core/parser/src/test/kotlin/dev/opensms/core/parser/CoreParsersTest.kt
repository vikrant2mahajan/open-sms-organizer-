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

    @Test
    fun `parses SBI implicit-INR UPI, HDFC VPA UPI, credit card due, and Google G-prefix OTP`() {
        val sbiUpi = FinanceParser.parse(
            messageId = 301L,
            rawSender = "JX-SBIUPI-S",
            body = "Dear UPI user A/C X1234 debited by 350.0 on date 29Nov26 trf to RAPIDO Refno 432109876543",
            timestampMillis = 1_764_300_000_000L,
        )
        assertNotNull(sbiUpi)
        assertEquals(TransactionType.DEBIT, sbiUpi!!.type)
        assertEquals(350.0, sbiUpi.amount, 0.001)
        assertEquals("INR", sbiUpi.currency)
        assertEquals("RAPIDO", sbiUpi.merchant)
        assertEquals(ExpenseCategory.TRAVEL_COMMUTE, sbiUpi.expenseCategory)

        val hdfcUpi = FinanceParser.parse(
            messageId = 302L,
            rawSender = "AD-HDFCBK-S",
            body = "Sent Rs.250.00 From HDFC Bank A/C *9876 To ZOMATO@okhdfcbank On 29/11/26",
            timestampMillis = 1_764_300_000_000L,
        )
        assertNotNull(hdfcUpi)
        assertEquals(TransactionType.DEBIT, hdfcUpi!!.type)
        assertEquals("ZOMATO", hdfcUpi.merchant)
        assertEquals(ExpenseCategory.FOOD_DINING, hdfcUpi.expenseCategory)
        assertEquals("9876", hdfcUpi.accountLast4)

        val ccBill = ReminderParser.extract(
            messageId = 303L,
            rawSender = "VM-ICICIB-S",
            body = "ICICI Bank Credit Card XX4321 Statement Generated. Total Amount Due: Rs.12,450.00 due by 05 Dec 2026.",
        )
        assertNotNull(ccBill)
        assertEquals(ReminderType.BILL_DUE, ccBill!!.type)
        assertEquals(12450.0, ccBill.amount!!, 0.001)

        val txnOtp = OtpParser.extract("OTP for txn of Rs. 499 at Zomato is 849201. Do not share.")
        assertNotNull(txnOtp)
        assertEquals("849201", txnOtp!!.code)

        val googleOtp = OtpParser.extract("G-731920 is your Google verification code.")
        assertNotNull(googleOtp)
        assertEquals("731920", googleOtp!!.code)
    }
}
