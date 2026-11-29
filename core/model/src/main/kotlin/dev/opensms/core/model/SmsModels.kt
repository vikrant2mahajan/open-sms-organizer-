package dev.opensms.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class SmsCategory {
    PERSONAL,
    TRANSACTION,
    PROMOTION,
    SPAM,
}

@Serializable
enum class PhishingRiskLevel {
    NONE,
    LOW,
    MEDIUM,
    HIGH,
}

@Serializable
data class OtpInfo(
    val code: String,
    val contextLabel: String = "Verification",
    val associatedAmount: String? = null,
    val isHighRisk: Boolean = false,
)

@Serializable
data class PhishingAssessment(
    val riskLevel: PhishingRiskLevel,
    val reasons: List<String> = emptyList(),
    val suspiciousUrls: List<String> = emptyList(),
) {
    val shouldDisableLinks: Boolean
        get() = riskLevel == PhishingRiskLevel.MEDIUM || riskLevel == PhishingRiskLevel.HIGH
}

@Serializable
enum class TransactionType {
    DEBIT,
    CREDIT,
    BILL_DUE,
    AUTOPAY_MANDATE,
    REFUND,
    ATM_WITHDRAWAL,
    BALANCE_ALERT,
}

@Serializable
enum class ExpenseCategory(val displayName: String) {
    FOOD_DINING("Food & Dining"),
    GROCERIES("Groceries"),
    TRAVEL_COMMUTE("Travel & Commute"),
    SHOPPING("Shopping"),
    BILLS_UTILITIES("Bills & Utilities"),
    SUBSCRIPTIONS("Subscriptions & Autopay"),
    HEALTH("Health"),
    FUEL("Fuel"),
    RENT_EMI("Rent & EMI"),
    ENTERTAINMENT("Entertainment"),
    TRANSFERS_INVESTMENTS("Transfers & Investments"),
    OTHER("Other"),
}

@Serializable
data class FinancialTransaction(
    val messageId: Long,
    val type: TransactionType,
    val amount: Double,
    val currency: String = "INR",
    val institution: String,
    val accountLast4: String? = null,
    val merchant: String? = null,
    val expenseCategory: ExpenseCategory = ExpenseCategory.OTHER,
    val availableBalance: Double? = null,
    val timestampMillis: Long,
    val isSelfTransfer: Boolean = false,
)

@Serializable
enum class ReminderType {
    BILL_DUE,
    INSURANCE_PREMIUM,
    TRAVEL_BOOKING,
    PACKAGE_DELIVERY,
    APPOINTMENT,
    CUSTOM,
}

@Serializable
data class ReminderItem(
    val id: String,
    val sourceMessageId: Long?,
    val type: ReminderType,
    val title: String,
    val referenceNumber: String? = null,
    val amount: Double? = null,
    val currency: String = "INR",
    val dueDateIso: String? = null,
    val actionLabel: String? = null,
    val isCompleted: Boolean = false,
)

@Serializable
data class SenderInfo(
    val rawAddress: String,
    val normalizedEntity: String,
    val dltSuffix: Char? = null,
    val isAlphanumeric: Boolean = false,
)

@Serializable
data class ClassificationResult(
    val category: SmsCategory,
    val confidence: Double,
    val reason: String,
)

@Serializable
data class SmsMessage(
    val id: Long,
    val threadId: Long,
    val address: String,
    val normalizedEntity: String = address,
    val contactName: String? = null,
    val body: String,
    val timestampMillis: Long,
    val isIncoming: Boolean = true,
    val isRead: Boolean = false,
    val isStarred: Boolean = false,
    val isArchived: Boolean = false,
    val simSlot: Int = 0,
    val hasAttachments: Boolean = false,
    val category: SmsCategory = SmsCategory.PERSONAL,
    val categoryConfidence: Double = 1.0,
    val otp: OtpInfo? = null,
    val phishing: PhishingAssessment? = null,
    val transaction: FinancialTransaction? = null,
    val reminder: ReminderItem? = null,
)
