package dev.opensms.core.classifier

import dev.opensms.core.model.ClassificationResult
import dev.opensms.core.model.FinancialTransaction
import dev.opensms.core.model.OtpInfo
import dev.opensms.core.model.PhishingAssessment
import dev.opensms.core.model.PhishingRiskLevel
import dev.opensms.core.model.ReminderItem
import dev.opensms.core.model.SenderInfo
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.parser.PhishingInspector

class SmsClassifier(
    private val userOverrides: Map<String, SmsCategory> = emptyMap(),
    private val blockedSenders: Set<String> = emptySet(),
) {
    private val promoKeywords = Regex(
        """\b(off(?:er)?|discount|sale|cashback|coupon|promo\s*code|flat\s+\d+%|upto\s+\d+%|limited\s+period|shop\s+now|apply\s+now|pre-?approved|festive\s+season|win\s+exciting|unsubscribe|t&c\s+apply)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val transactionalKeywords = Regex(
        """\b(debited|credited|a/c|account|card\s+ending|upi|imps|neft|rtgs|statement|invoice|order\s*(?:id|#)|shipped|delivered|pnr|booking\s+confirmed|e-?mandate|sip|folio|e-?voting)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun classify(
        sender: SenderInfo,
        body: String,
        isSavedContact: Boolean,
        otp: OtpInfo?,
        phishing: PhishingAssessment,
        transaction: FinancialTransaction?,
        reminder: ReminderItem?,
    ): ClassificationResult {
        // 1. Explicit blocked senders
        if (sender.rawAddress.uppercase() in blockedSenders || sender.normalizedEntity.uppercase() in blockedSenders) {
            return ClassificationResult(SmsCategory.SPAM, 1.0, "Blocked sender")
        }

        // 2. Explicit user category overrides
        userOverrides[sender.rawAddress.uppercase()]?.let {
            return ClassificationResult(it, 1.0, "User override (raw sender)")
        }
        userOverrides[sender.normalizedEntity.uppercase()]?.let {
            return ClassificationResult(it, 1.0, "User override (entity)")
        }

        // 3. Carrier-injected spam prefix or high-risk phishing from non-contact
        if (PhishingInspector.isCarrierTaggedSpam(body)) {
            return ClassificationResult(SmsCategory.SPAM, 0.98, "Carrier-tagged spam")
        }
        if (!isSavedContact && phishing.riskLevel == PhishingRiskLevel.HIGH) {
            return ClassificationResult(SmsCategory.SPAM, 0.92, "High-risk phishing signal")
        }

        // 4. Content-first transactional signals (prevents -S service headers carrying spends/OTPs from falling into Promotions)
        if (otp != null) {
            return ClassificationResult(SmsCategory.TRANSACTION, 0.97, "OTP detected in body")
        }
        if (transaction != null) {
            return ClassificationResult(SmsCategory.TRANSACTION, 0.96, "Financial transaction detected")
        }
        if (reminder != null) {
            return ClassificationResult(SmsCategory.TRANSACTION, 0.92, "Actionable reminder/booking detected")
        }

        // 5. Saved contacts default to Personal
        if (isSavedContact) {
            return ClassificationResult(SmsCategory.PERSONAL, 0.95, "Saved contact")
        }

        // 6. Alphanumeric / DLT header heuristics
        if (sender.isAlphanumeric) {
            if (sender.dltSuffix == 'P') {
                return ClassificationResult(SmsCategory.PROMOTION, 0.92, "DLT promotional header (-P)")
            }
            if (promoKeywords.containsMatchIn(body) && !transactionalKeywords.containsMatchIn(body)) {
                return ClassificationResult(SmsCategory.PROMOTION, 0.88, "Promotional keywords")
            }
            if (sender.dltSuffix == 'T' || transactionalKeywords.containsMatchIn(body)) {
                return ClassificationResult(SmsCategory.TRANSACTION, 0.86, "Transactional header/keywords")
            }
            // -S (Service) or other alphanumeric senders without clear transactional content
            return ClassificationResult(SmsCategory.PROMOTION, 0.65, "Default service/brand sender (low confidence)")
        }

        // 7. Unknown numeric sender
        if (promoKeywords.containsMatchIn(body)) {
            return ClassificationResult(SmsCategory.PROMOTION, 0.72, "Promotional text from unsaved number")
        }

        return ClassificationResult(SmsCategory.PERSONAL, 0.75, "Unsaved numeric sender")
    }
}
