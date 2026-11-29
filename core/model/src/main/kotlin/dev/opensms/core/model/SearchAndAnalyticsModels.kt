package dev.opensms.core.model

import kotlinx.serialization.Serializable

@Serializable
data class SearchFilter(
    val query: String = "",
    val categories: Set<SmsCategory> = emptySet(),
    val sender: String? = null,
    val normalizedEntity: String? = null,
    val unreadOnly: Boolean = false,
    val starredOnly: Boolean = false,
    val hasOtpOnly: Boolean = false,
    val hasAttachmentsOnly: Boolean = false,
    val expenseCategory: ExpenseCategory? = null,
    val accountLast4: String? = null,
    val fromTimestampMillis: Long? = null,
    val toTimestampMillis: Long? = null,
    val simSlot: Int? = null,
    val excludeFinanceLocked: Boolean = false,
    val limit: Int = 50,
)

@Serializable
data class AnswerCard(
    val title: String,
    val primaryValue: String,
    val subtitle: String,
    val sourceMessageIds: List<Long>,
)

@Serializable
data class SearchResponse(
    val answerCard: AnswerCard? = null,
    val messages: List<SmsMessage> = emptyList(),
    val totalMatches: Int = messages.size,
)

@Serializable
data class MonthlySpend(
    val yearMonth: String,
    val totalDebit: Double,
    val totalCredit: Double,
    val transactionCount: Int,
    val deltaPercentVsPrevious: Double? = null,
)

@Serializable
data class CategorySpend(
    val category: ExpenseCategory,
    val totalAmount: Double,
    val transactionCount: Int,
    val sharePercent: Double,
)

@Serializable
data class AccountSummary(
    val institution: String,
    val accountLast4: String,
    val latestBalance: Double?,
    val currency: String,
    val lastUpdatedMillis: Long,
    val recentTransactionCount: Int,
)

@Serializable
data class ExpenseInsight(
    val id: String,
    val title: String,
    val detail: String,
    val sourceMessageIds: List<Long>,
)

@Serializable
data class ExpenseDashboard(
    val currency: String,
    val currentMonthSpend: Double,
    val previousMonthSpend: Double,
    val monthOverMonthDeltaPercent: Double?,
    val monthlyTrend: List<MonthlySpend>,
    val categoryBreakdown: List<CategorySpend>,
    val accounts: List<AccountSummary>,
    val insights: List<ExpenseInsight>,
)

@Serializable
enum class DigestPriority {
    URGENT_OTP,
    PERSONAL_UNREAD,
    UPCOMING_REMINDER,
    FINANCIAL_ALERT,
}

@Serializable
data class DigestCard(
    val messageId: Long,
    val priority: DigestPriority,
    val senderTitle: String,
    val summary: String,
    val actionLabel: String?,
    val otpCode: String? = null,
    val timestampMillis: Long,
)
