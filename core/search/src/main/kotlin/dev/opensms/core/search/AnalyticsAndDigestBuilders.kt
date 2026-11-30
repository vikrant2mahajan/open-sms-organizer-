package dev.opensms.core.search

import dev.opensms.core.model.AccountSummary
import dev.opensms.core.model.CategorySpend
import dev.opensms.core.model.DigestCard
import dev.opensms.core.model.DigestPriority
import dev.opensms.core.model.ExpenseCategory
import dev.opensms.core.model.ExpenseDashboard
import dev.opensms.core.model.ExpenseInsight
import dev.opensms.core.model.FinancialTransaction
import dev.opensms.core.model.MonthlySpend
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage
import dev.opensms.core.model.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs

data class RecurringCharge(
    val merchant: String,
    val typicalAmount: Double,
    val monthsObserved: Int,
    val messageIds: List<Long>,
)

object ExpenseDashboardBuilder {
    fun detectRecurringSubscriptions(messages: List<SmsMessage>): List<RecurringCharge> {
        val monthFormatter = DateTimeFormatter.ofPattern("yyyy-MM").withZone(ZoneOffset.UTC)
        val txs = messages.mapNotNull { it.transaction }.filter { it.isSpendDebit() }
        val byMerchant = txs.groupBy {
            (it.merchant?.takeIf { m -> m.isNotBlank() } ?: it.institution).trim()
        }
        val recurring = mutableListOf<RecurringCharge>()
        for ((merchant, list) in byMerchant) {
            val hasExplicitMandate = list.any {
                it.type == TransactionType.AUTOPAY_MANDATE || it.expenseCategory == ExpenseCategory.SUBSCRIPTIONS
            }
            val months = list.map { monthFormatter.format(Instant.ofEpochMilli(it.timestampMillis)) }.toSet()
            val sortedAmounts = list.map { it.amount }.sorted()
            val median = sortedAmounts[sortedAmounts.size / 2]
            val consistentAmount = sortedAmounts.all { abs(it - median) <= (median * 0.15).coerceAtLeast(25.0) }
            if (hasExplicitMandate || (months.size >= 2 && consistentAmount)) {
                recurring += RecurringCharge(
                    merchant = merchant,
                    typicalAmount = median,
                    monthsObserved = months.size.coerceAtLeast(1),
                    messageIds = list.map { it.messageId },
                )
            }
        }
        return recurring.sortedByDescending { it.typicalAmount }
    }

    fun build(
        messages: List<SmsMessage>,
        currency: String = "INR",
        nowMillis: Long = System.currentTimeMillis(),
    ): ExpenseDashboard {
        val allTxs = messages
            .mapNotNull { it.transaction }
            .filter { it.currency.equals(currency, ignoreCase = true) }

        val monthFormatter = DateTimeFormatter.ofPattern("yyyy-MM").withZone(ZoneOffset.UTC)
        val byMonth = allTxs.groupBy { monthFormatter.format(Instant.ofEpochMilli(it.timestampMillis)) }
        val sortedMonths = byMonth.keys.sorted()

        val monthlyTrend = mutableListOf<MonthlySpend>()
        var prevDebit: Double? = null
        for (ym in sortedMonths) {
            val txs = byMonth[ym].orEmpty()
            val debit = txs.filter { it.isSpendDebit() }.sumOf { it.amount }
            val credit = txs.filter { it.type == TransactionType.CREDIT || it.type == TransactionType.REFUND }.sumOf { it.amount }
            val delta = prevDebit?.takeIf { it > 0.0 }?.let { ((debit - it) / it) * 100.0 }
            monthlyTrend += MonthlySpend(
                yearMonth = ym,
                totalDebit = debit,
                totalCredit = credit,
                transactionCount = txs.size,
                deltaPercentVsPrevious = delta,
            )
            prevDebit = debit
        }

        val currentYm = sortedMonths.lastOrNull() ?: monthFormatter.format(Instant.ofEpochMilli(nowMillis))
        val currentMonthTxs = byMonth[currentYm].orEmpty().filter { it.isSpendDebit() }
        val currentSpend = currentMonthTxs.sumOf { it.amount }
        val prevSpend = monthlyTrend.dropLast(1).lastOrNull()?.totalDebit ?: 0.0
        val momDelta = if (prevSpend > 0.0) ((currentSpend - prevSpend) / prevSpend) * 100.0 else null

        val categoryBreakdown = currentMonthTxs
            .groupBy { it.expenseCategory }
            .map { (cat, list) ->
                val sum = list.sumOf { it.amount }
                CategorySpend(
                    category = cat,
                    totalAmount = sum,
                    transactionCount = list.size,
                    sharePercent = if (currentSpend > 0.0) (sum / currentSpend) * 100.0 else 0.0,
                )
            }
            .sortedByDescending { it.totalAmount }

        val accounts = allTxs
            .filter { !it.accountLast4.isNullOrBlank() }
            .groupBy { it.institution to it.accountLast4!! }
            .map { (key, list) ->
                val latest = list.maxByOrNull { it.timestampMillis }!!
                val latestWithBal = list.filter { it.availableBalance != null }.maxByOrNull { it.timestampMillis }
                AccountSummary(
                    institution = key.first,
                    accountLast4 = key.second,
                    latestBalance = latestWithBal?.availableBalance,
                    currency = currency,
                    lastUpdatedMillis = latest.timestampMillis,
                    recentTransactionCount = list.size,
                )
            }
            .sortedByDescending { it.lastUpdatedMillis }

        val insights = buildInsights(messages, allTxs, monthlyTrend, currentMonthTxs)

        return ExpenseDashboard(
            currency = currency,
            currentMonthSpend = currentSpend,
            previousMonthSpend = prevSpend,
            monthOverMonthDeltaPercent = momDelta,
            monthlyTrend = monthlyTrend,
            categoryBreakdown = categoryBreakdown,
            accounts = accounts,
            insights = insights,
        )
    }

    private fun buildInsights(
        messages: List<SmsMessage>,
        allTxs: List<FinancialTransaction>,
        monthlyTrend: List<MonthlySpend>,
        currentMonthDebits: List<FinancialTransaction>,
    ): List<ExpenseInsight> {
        val insights = mutableListOf<ExpenseInsight>()

        val latestDelta = monthlyTrend.lastOrNull()?.deltaPercentVsPrevious
        if (latestDelta != null && latestDelta >= 25.0) {
            insights += ExpenseInsight(
                id = "insight-mom-spike",
                title = "Higher spend this month",
                detail = "Spending is ${"%.0f".format(latestDelta)}% higher than last month.",
                sourceMessageIds = currentMonthDebits.map { it.messageId }.take(5),
            )
        }

        // Top merchant callout for current month
        val topMerchant = currentMonthDebits
            .groupBy { it.merchant?.takeIf { m -> m.isNotBlank() } ?: it.institution }
            .map { (name, list) -> Triple(name, list.sumOf { it.amount }, list) }
            .maxByOrNull { it.second }
        if (topMerchant != null && topMerchant.third.size >= 2) {
            insights += ExpenseInsight(
                id = "insight-top-merchant",
                title = "Top merchant: ${topMerchant.first}",
                detail = "₹${"%,.0f".format(topMerchant.second)} across ${topMerchant.third.size} transactions this month.",
                sourceMessageIds = topMerchant.third.map { it.messageId },
            )
        }

        // Recurring subscriptions / autopay burn
        val recurring = detectRecurringSubscriptions(messages)
        if (recurring.isNotEmpty()) {
            val totalRecurring = recurring.sumOf { it.typicalAmount }
            val names = recurring.take(3).joinToString(", ") { it.merchant }
            insights += ExpenseInsight(
                id = "insight-recurring",
                title = "${recurring.size} recurring charge${if (recurring.size == 1) "" else "s"} (~₹${"%,.0f".format(totalRecurring)}/mo)",
                detail = "Detected: $names",
                sourceMessageIds = recurring.flatMap { it.messageIds }.take(10),
            )
        }

        // High-value transaction anomaly alert
        if (currentMonthDebits.size >= 3) {
            val sortedAmounts = currentMonthDebits.map { it.amount }.sorted()
            val median = sortedAmounts[sortedAmounts.size / 2]
            val biggest = currentMonthDebits.maxByOrNull { it.amount }
            if (biggest != null && biggest.amount >= 5_000.0 && biggest.amount >= median * 3.0) {
                insights += ExpenseInsight(
                    id = "insight-high-value-${biggest.messageId}",
                    title = "Large transaction detected",
                    detail = "₹${"%,.0f".format(biggest.amount)} at ${biggest.merchant ?: biggest.institution} is over 3× your typical spend.",
                    sourceMessageIds = listOf(biggest.messageId),
                )
            }
        }

        val sortedDebits = allTxs.filter { it.isSpendDebit() }.sortedBy { it.timestampMillis }
        val tenMinutesMs = 10 * 60 * 1000L
        for (i in 1 until sortedDebits.size) {
            val prev = sortedDebits[i - 1]
            val curr = sortedDebits[i]
            val sameAmount = abs(prev.amount - curr.amount) < 0.01
            val samePlace = prev.institution.equals(curr.institution, ignoreCase = true) &&
                (prev.merchant == null || curr.merchant == null || prev.merchant.equals(curr.merchant, ignoreCase = true))
            if (sameAmount && samePlace && (curr.timestampMillis - prev.timestampMillis) in 0..tenMinutesMs) {
                insights += ExpenseInsight(
                    id = "insight-dup-${curr.messageId}",
                    title = "Possible duplicate charge",
                    detail = "${curr.currency} ${"%.2f".format(curr.amount)} charged twice at ${curr.merchant ?: curr.institution} within 10 minutes.",
                    sourceMessageIds = listOf(prev.messageId, curr.messageId),
                )
            }
        }

        val uncategorized = currentMonthDebits.filter { it.expenseCategory == ExpenseCategory.OTHER }
        if (uncategorized.size >= 3) {
            insights += ExpenseInsight(
                id = "insight-uncat",
                title = "${uncategorized.size} uncategorized expenses",
                detail = "Tap to classify them for sharper monthly insights.",
                sourceMessageIds = uncategorized.map { it.messageId },
            )
        }

        return insights
    }

    private fun FinancialTransaction.isSpendDebit(): Boolean =
        !isSelfTransfer && (type == TransactionType.DEBIT || type == TransactionType.ATM_WITHDRAWAL || type == TransactionType.AUTOPAY_MANDATE)
}

object DigestPrioritizer {
    fun build(
        messages: List<SmsMessage>,
        nowMillis: Long = System.currentTimeMillis(),
        maxItems: Int = 3,
        maskFinanceAmounts: Boolean = true,
        dismissedIds: Set<Long> = emptySet(),
    ): List<DigestCard> {
        val recent = messages.filter {
            it.category != SmsCategory.PROMOTION &&
                it.category != SmsCategory.SPAM &&
                !it.isArchived &&
                it.id !in dismissedIds
        }

        val cards = mutableListOf<Triple<Int, Long, DigestCard>>()
        val tenMinutesMs = 10 * 60 * 1000L
        val fortyEightHoursMs = 48 * 60 * 60 * 1000L
        val today = Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC).toLocalDate()
        val maxUpcomingDate = today.plusDays(14)

        for (msg in recent) {
            val ageMs = nowMillis - msg.timestampMillis
            if (ageMs < 0L) continue
            val senderLabel = msg.contactName ?: msg.normalizedEntity
            val threadKey = if (msg.threadId != 0L) msg.threadId else msg.id
            when {
                msg.otp != null && !msg.isRead && ageMs <= tenMinutesMs -> {
                    val otp = msg.otp!!
                    cards += Triple(
                        1,
                        threadKey,
                        DigestCard(
                            messageId = msg.id,
                            priority = DigestPriority.URGENT_OTP,
                            senderTitle = senderLabel,
                            summary = "${otp.contextLabel} OTP${otp.associatedAmount?.let { " · $it" } ?: ""}",
                            actionLabel = "Copy ${otp.code}",
                            otpCode = otp.code,
                            timestampMillis = msg.timestampMillis,
                        ),
                    )
                }
                msg.category == SmsCategory.PERSONAL && !msg.isRead && ageMs <= fortyEightHoursMs -> {
                    cards += Triple(
                        2,
                        threadKey,
                        DigestCard(
                            messageId = msg.id,
                            priority = DigestPriority.PERSONAL_UNREAD,
                            senderTitle = senderLabel,
                            summary = msg.body.take(90),
                            actionLabel = "Mark Read",
                            timestampMillis = msg.timestampMillis,
                        ),
                    )
                }
                msg.reminder != null && !msg.reminder!!.isCompleted -> {
                    val rem = msg.reminder!!
                    val parsedDue = rem.dueDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    val isFreshUpcoming = if (parsedDue != null) {
                        !parsedDue.isBefore(today) && !parsedDue.isAfter(maxUpcomingDate)
                    } else {
                        ageMs <= fortyEightHoursMs
                    }
                    if (isFreshUpcoming) {
                        val amountPart = rem.amount?.let {
                            if (maskFinanceAmounts) " · *****" else " · ${rem.currency} ${"%.0f".format(it)}"
                        } ?: ""
                        cards += Triple(
                            3,
                            threadKey,
                            DigestCard(
                                messageId = msg.id,
                                priority = DigestPriority.UPCOMING_REMINDER,
                                senderTitle = rem.title,
                                summary = "${rem.dueDateIso ?: "Upcoming"}$amountPart",
                                actionLabel = rem.actionLabel ?: "Open",
                                timestampMillis = msg.timestampMillis,
                            ),
                        )
                    }
                }
                msg.transaction != null && !msg.isRead && ageMs <= fortyEightHoursMs -> {
                    val tx = msg.transaction!!
                    val amountPart = if (maskFinanceAmounts) "*****" else "${tx.currency} ${"%.2f".format(tx.amount)}"
                    cards += Triple(
                        4,
                        threadKey,
                        DigestCard(
                            messageId = msg.id,
                            priority = DigestPriority.FINANCIAL_ALERT,
                            senderTitle = tx.institution,
                            summary = "${tx.type.name.lowercase().replaceFirstChar { it.uppercase() }} $amountPart${tx.merchant?.let { " at $it" } ?: ""}",
                            actionLabel = "Open",
                            timestampMillis = msg.timestampMillis,
                        ),
                    )
                }
            }
        }

        val seenThreads = mutableSetOf<Long>()
        return cards
            .sortedWith(compareBy<Triple<Int, Long, DigestCard>> { it.first }.thenByDescending { it.third.timestampMillis })
            .filter { seenThreads.add(it.second) }
            .map { it.third }
            .take(maxItems)
    }
}
