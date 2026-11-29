package dev.opensms.core.parser

import dev.opensms.core.model.ReminderItem
import dev.opensms.core.model.ReminderType

object ReminderParser {
    private val datePattern = Regex(
        """\b(\d{1,2}[\s/-](?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*[\s/-]\d{2,4}|\d{4}-\d{2}-\d{2}|\d{1,2}/\d{1,2}/\d{2,4})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val pnrPattern = Regex("""\b(?:pnr|booking\s*(?:id|ref|no\.?))\s*[:#-]?\s*([A-Z0-9]{5,12})\b""", RegexOption.IGNORE_CASE)
    private val policyPattern = Regex("""\b(?:policy|consumer|account|bill)\s*(?:no\.?|number|#)?\s*[:#-]?\s*([0-9]{6,14})\b""", RegexOption.IGNORE_CASE)
    private val amountPattern = Regex("""(rs\.?|inr|₹|\$|€|£)\s*([0-9,]+(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)

    private val billKeywords = Regex("""\b(bill\s*(?:due|amount)|total\s+(?:amount\s+)?due|min(?:imum)?\s+due|due\s*(?:date|on|by)|premium\s*due|emi\s+(?:of|due)|e-?mandate|will\s+be\s+deducted|statement\s+(?:due|generated)|plan\s+expires?|recharge\s+due|validity\s+expir)\b""", RegexOption.IGNORE_CASE)
    private val insuranceKeywords = Regex("""\b(lic|policy|premium|insurance)\b""", RegexOption.IGNORE_CASE)
    private val travelKeywords = Regex("""\b(pnr|flight|train\s*(?:no\.?|#)?|boarding|departure|check-?in|indigo|air\s*india|akasa|spicejet|irctc|redbus|makemytrip)\b""", RegexOption.IGNORE_CASE)
    private val deliveryKeywords = Regex("""\b(out\s+for\s+delivery|arriving\s+today|will\s+be\s+delivered|scheduled\s+for\s+delivery|package\s+from|order\s+.*deliver(?:y|ed)\s+today)\b""", RegexOption.IGNORE_CASE)

    fun extract(messageId: Long, rawSender: String, body: String): ReminderItem? {
        val sender = SenderNormalizer.normalize(rawSender)
        val dateStr = datePattern.find(body)?.groupValues?.get(1)
        val amountMatch = amountPattern.find(body)
        val amount = amountMatch?.groupValues?.get(2)?.replace(",", "")?.toDoubleOrNull()
        val currency = when (amountMatch?.groupValues?.get(1)?.lowercase()?.trimEnd('.')) {
            "$", "usd" -> "USD"
            "€", "eur" -> "EUR"
            "£", "gbp" -> "GBP"
            else -> "INR"
        }

        return when {
            travelKeywords.containsMatchIn(body) && (pnrPattern.containsMatchIn(body) || dateStr != null) -> {
                val pnr = pnrPattern.find(body)?.groupValues?.get(1)
                ReminderItem(
                    id = "rem-$messageId",
                    sourceMessageId = messageId,
                    type = ReminderType.TRAVEL_BOOKING,
                    title = "${sender.normalizedEntity} Travel",
                    referenceNumber = pnr,
                    dueDateIso = dateStr,
                    actionLabel = if (pnr != null) "Copy PNR" else "View details",
                )
            }
            billKeywords.containsMatchIn(body) && (amount != null || dateStr != null) -> {
                val isInsurance = insuranceKeywords.containsMatchIn(body) || sender.normalizedEntity.equals("LIC", ignoreCase = true)
                val ref = policyPattern.find(body)?.groupValues?.get(1)
                ReminderItem(
                    id = "rem-$messageId",
                    sourceMessageId = messageId,
                    type = if (isInsurance) ReminderType.INSURANCE_PREMIUM else ReminderType.BILL_DUE,
                    title = sender.normalizedEntity,
                    referenceNumber = ref,
                    amount = amount,
                    currency = currency,
                    dueDateIso = dateStr,
                    actionLabel = "Pay now",
                )
            }
            deliveryKeywords.containsMatchIn(body) -> {
                ReminderItem(
                    id = "rem-$messageId",
                    sourceMessageId = messageId,
                    type = ReminderType.PACKAGE_DELIVERY,
                    title = "${sender.normalizedEntity} Delivery",
                    dueDateIso = dateStr,
                    actionLabel = "Track",
                )
            }
            else -> null
        }
    }
}
