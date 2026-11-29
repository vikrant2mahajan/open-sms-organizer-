package dev.opensms.core.classifier

import dev.opensms.core.model.ExpenseCategory
import dev.opensms.core.model.SmsMessage
import dev.opensms.core.parser.FinanceParser
import dev.opensms.core.parser.OtpParser
import dev.opensms.core.parser.PhishingInspector
import dev.opensms.core.parser.ReminderParser
import dev.opensms.core.parser.SenderNormalizer

class SmsEnricher(
    private val classifier: SmsClassifier = SmsClassifier(),
    private val merchantCategoryOverrides: Map<String, ExpenseCategory> = emptyMap(),
) {
    fun enrich(
        id: Long,
        threadId: Long,
        rawAddress: String,
        contactName: String?,
        body: String,
        timestampMillis: Long,
        isIncoming: Boolean = true,
        isRead: Boolean = false,
        isStarred: Boolean = false,
        isArchived: Boolean = false,
        simSlot: Int = 0,
        hasAttachments: Boolean = false,
    ): SmsMessage {
        val sender = SenderNormalizer.normalize(rawAddress)
        val isSavedContact = !contactName.isNullOrBlank()
        val otp = OtpParser.extract(body)
        val phishing = PhishingInspector.inspect(body, isSavedContact)
        val transaction = FinanceParser.parse(id, rawAddress, body, timestampMillis, merchantCategoryOverrides)
        val reminder = ReminderParser.extract(id, rawAddress, body)

        val classification = classifier.classify(
            sender = sender,
            body = body,
            isSavedContact = isSavedContact,
            otp = otp,
            phishing = phishing,
            transaction = transaction,
            reminder = reminder,
        )

        return SmsMessage(
            id = id,
            threadId = threadId,
            address = sender.rawAddress,
            normalizedEntity = sender.normalizedEntity,
            contactName = contactName,
            body = body,
            timestampMillis = timestampMillis,
            isIncoming = isIncoming,
            isRead = isRead,
            isStarred = isStarred,
            isArchived = isArchived,
            simSlot = simSlot,
            hasAttachments = hasAttachments,
            category = classification.category,
            categoryConfidence = classification.confidence,
            otp = otp,
            phishing = phishing,
            transaction = transaction,
            reminder = reminder,
        )
    }
}
