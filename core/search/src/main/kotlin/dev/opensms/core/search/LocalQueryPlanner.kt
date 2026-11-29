package dev.opensms.core.search

import dev.opensms.core.model.AnswerCard
import dev.opensms.core.model.ExpenseCategory
import dev.opensms.core.model.SearchFilter
import dev.opensms.core.model.SearchResponse
import dev.opensms.core.model.SmsCategory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Deterministic NL-to-Query planner over [EmbeddedSearchStore].
 * Computes exact totals/counts in SQLite (zero LLM hallucination) and optionally
 * delegates natural-language synthesis to [LocalLlmSynthesizer] when enabled in Phase 3.
 */
class LocalQueryPlanner(
    private val store: EmbeddedSearchStore,
    private val llmSynthesizer: LocalLlmSynthesizer? = null,
) {
    private val spendIntentRegex = Regex("""\b(how\s+much|total\s+spend|spent|spending|expenses?)\b""", RegexOption.IGNORE_CASE)
    private val otpIntentRegex = Regex("""\b(otp|otps|verification\s+codes?)\b""", RegexOption.IGNORE_CASE)
    private val billIntentRegex = Regex("""\b(upcoming\s+bills?|due\s+bills?|bills?\s+due|policy\s+number|pnr)\b""", RegexOption.IGNORE_CASE)

    suspend fun ask(
        naturalQuery: String,
        nowMillis: Long = System.currentTimeMillis(),
        financeLocked: Boolean = false,
    ): SearchResponse {
        val q = naturalQuery.trim()
        if (q.isEmpty()) return SearchResponse()

        val (fromMs, toMs) = extractTimeRange(q, nowMillis)
        val expenseCat = detectExpenseCategory(q)
        val entity = detectKnownEntity(q)

        // 1. Spend / Expense Aggregation Intent
        if (spendIntentRegex.containsMatchIn(q) && !financeLocked) {
            val filter = SearchFilter(
                normalizedEntity = entity,
                expenseCategory = expenseCat,
                fromTimestampMillis = fromMs,
                toTimestampMillis = toMs,
                categories = setOf(SmsCategory.TRANSACTION),
                excludeFinanceLocked = false,
            )
            val (total, ids) = store.sumDebits(filter)
            val messages = store.search(filter)
            val label = listOfNotNull(entity, expenseCat?.displayName).joinToString(" · ").ifEmpty { "Total Spend" }
            val formattedTotal = "₹${"%,.2f".format(total)}"
            val llmSummary = llmSynthesizer?.synthesizeAnswer(q, messages.take(8), formattedTotal)
            return SearchResponse(
                answerCard = AnswerCard(
                    title = label,
                    primaryValue = formattedTotal,
                    subtitle = llmSummary ?: "Across ${ids.size} transaction(s) from your SMS",
                    sourceMessageIds = ids,
                ),
                messages = messages,
                totalMatches = messages.size,
            )
        }

        // 2. OTP Lookup Intent
        if (otpIntentRegex.containsMatchIn(q)) {
            val filter = SearchFilter(
                hasOtpOnly = true,
                fromTimestampMillis = fromMs,
                toTimestampMillis = toMs,
                excludeFinanceLocked = financeLocked,
            )
            val messages = store.search(filter)
            val latest = messages.firstOrNull()
            val card = latest?.otp?.let {
                AnswerCard(
                    title = "Latest OTP (${latest.normalizedEntity})",
                    primaryValue = it.code,
                    subtitle = "${it.contextLabel} · ${messages.size} OTP(s) matched",
                    sourceMessageIds = listOf(latest.id),
                )
            }
            return SearchResponse(answerCard = card, messages = messages, totalMatches = messages.size)
        }

        // 3. Reminder / Bill / PNR Lookup
        if (billIntentRegex.containsMatchIn(q)) {
            val cleanedTokens = q.replace(Regex("""\b(upcoming|due|bills?|number|what|is|my|show)\b""", RegexOption.IGNORE_CASE), "").trim()
            val filter = SearchFilter(
                query = cleanedTokens,
                fromTimestampMillis = fromMs,
                toTimestampMillis = toMs,
                excludeFinanceLocked = financeLocked,
            )
            val messages = store.search(filter).filter { it.reminder != null }
            val top = messages.firstOrNull()?.reminder
            val card = top?.let {
                AnswerCard(
                    title = it.title,
                    primaryValue = it.referenceNumber ?: it.amount?.let { a -> "${it.currency} ${"%,.0f".format(a)}" } ?: it.dueDateIso.orEmpty(),
                    subtitle = listOfNotNull(it.dueDateIso?.let { d -> "Due $d" }, it.actionLabel).joinToString(" · "),
                    sourceMessageIds = messages.map { m -> m.id },
                )
            }
            return SearchResponse(answerCard = card, messages = messages, totalMatches = messages.size)
        }

        // 4. Default: Faceted BM25 Full-Text Search
        val filter = SearchFilter(
            query = q,
            fromTimestampMillis = fromMs,
            toTimestampMillis = toMs,
            excludeFinanceLocked = financeLocked,
        )
        val messages = store.search(filter)
        return SearchResponse(messages = messages, totalMatches = messages.size)
    }

    private fun extractTimeRange(q: String, nowMillis: Long): Pair<Long?, Long?> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC).toLocalDate()
        return when {
            q.contains("today", ignoreCase = true) -> {
                val start = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                start to nowMillis
            }
            q.contains("this month", ignoreCase = true) -> {
                val start = LocalDate.of(today.year, today.month, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                start to nowMillis
            }
            q.contains("last month", ignoreCase = true) -> {
                val prev = today.minusMonths(1)
                val start = LocalDate.of(prev.year, prev.month, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                val end = LocalDate.of(today.year, today.month, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() - 1
                start to end
            }
            q.contains("this week", ignoreCase = true) -> {
                val start = today.minusDays(7).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                start to nowMillis
            }
            else -> null to null
        }
    }

    private fun detectExpenseCategory(q: String): ExpenseCategory? = when {
        Regex("""\b(food|dining|swiggy|zomato|restaurant)\b""", RegexOption.IGNORE_CASE).containsMatchIn(q) -> ExpenseCategory.FOOD_DINING
        Regex("""\b(grocer|blinkit|zepto|instamart)\b""", RegexOption.IGNORE_CASE).containsMatchIn(q) -> ExpenseCategory.GROCERIES
        Regex("""\b(travel|flight|uber|ola|train)\b""", RegexOption.IGNORE_CASE).containsMatchIn(q) -> ExpenseCategory.TRAVEL_COMMUTE
        Regex("""\b(shopping|amazon|flipkart)\b""", RegexOption.IGNORE_CASE).containsMatchIn(q) -> ExpenseCategory.SHOPPING
        Regex("""\b(bill|utility|electricity|insurance)\b""", RegexOption.IGNORE_CASE).containsMatchIn(q) -> ExpenseCategory.BILLS_UTILITIES
        Regex("""\b(subscription|autopay|netflix|spotify)\b""", RegexOption.IGNORE_CASE).containsMatchIn(q) -> ExpenseCategory.SUBSCRIPTIONS
        else -> null
    }

    private fun detectKnownEntity(q: String): String? = when {
        q.contains("hdfc", ignoreCase = true) -> "HDFC Bank"
        q.contains("icici", ignoreCase = true) -> "ICICI Bank"
        q.contains("sbi", ignoreCase = true) -> "SBI"
        q.contains("axis", ignoreCase = true) -> "Axis Bank"
        q.contains("amex", ignoreCase = true) -> "American Express"
        q.contains("lic", ignoreCase = true) -> "LIC"
        else -> null
    }
}
