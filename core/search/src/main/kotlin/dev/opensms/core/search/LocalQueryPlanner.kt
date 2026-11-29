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
    private val spendIntentRegex = Regex("""\b(how\s+much|total\s+spend|spent|spending|spend|expenses?|expense)\b""", RegexOption.IGNORE_CASE)
    private val otpIntentRegex = Regex("""\b(otp|otps|verification\s+codes?|passcode)\b""", RegexOption.IGNORE_CASE)
    private val billIntentRegex = Regex("""\b(upcoming\s+bills?|due\s+bills?|bills?\s+due|policy\s+number|pnr)\b""", RegexOption.IGNORE_CASE)
    private val timePhraseRegex = Regex(
        """\b(today|yesterday|this\s+week|last\s+week|last\s+7\s+days|this\s+month|last\s+month|last\s+30\s+days|this\s+year)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val stopWords = setOf(
        "show", "find", "search", "get", "list", "give", "tell", "me", "my", "all",
        "sms", "message", "messages", "text", "texts", "from", "for", "in", "on",
        "at", "to", "of", "the", "a", "an", "is", "are", "was", "were", "what",
        "did", "i", "with", "by", "about", "latest", "recent", "how", "much",
        "total", "spend", "spent", "spending", "expense", "expenses", "otp", "otps",
        "verification", "code", "codes",
    )

    suspend fun ask(
        naturalQuery: String,
        nowMillis: Long = System.currentTimeMillis(),
        financeLocked: Boolean = false,
        baseFilter: SearchFilter = SearchFilter(),
    ): SearchResponse {
        val q = naturalQuery.trim()
        val hasFacet = baseFilter.categories.isNotEmpty() ||
            baseFilter.hasOtpOnly ||
            baseFilter.unreadOnly ||
            baseFilter.starredOnly ||
            baseFilter.expenseCategory != null ||
            baseFilter.sender != null ||
            baseFilter.fromTimestampMillis != null
        if (q.isEmpty() && !hasFacet) return SearchResponse()
        if (q.isEmpty()) {
            val msgs = store.search(baseFilter.copy(excludeFinanceLocked = financeLocked))
            return SearchResponse(messages = msgs, totalMatches = msgs.size)
        }

        val (parsedFromMs, parsedToMs) = extractTimeRange(q, nowMillis)
        val fromMs = baseFilter.fromTimestampMillis ?: parsedFromMs
        val toMs = baseFilter.toTimestampMillis ?: parsedToMs
        val expenseCat = baseFilter.expenseCategory ?: detectExpenseCategory(q)
        val entity = baseFilter.normalizedEntity ?: detectKnownEntity(q)
        val residualQuery = extractResidualKeywords(q, entity, expenseCat)

        // 1. Spend / Expense Aggregation Intent
        if (spendIntentRegex.containsMatchIn(q) && !financeLocked) {
            val filter = baseFilter.copy(
                query = residualQuery,
                normalizedEntity = entity,
                expenseCategory = expenseCat,
                fromTimestampMillis = fromMs,
                toTimestampMillis = toMs,
                categories = setOf(SmsCategory.TRANSACTION),
                excludeFinanceLocked = false,
            )
            val (total, ids) = store.sumDebits(filter)
            val messages = store.search(filter)
            val label = listOfNotNull(
                entity,
                expenseCat?.displayName,
                residualQuery.takeIf { it.isNotBlank() },
            ).joinToString(" · ").ifEmpty { "Total Spend" }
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
            val filter = baseFilter.copy(
                query = residualQuery,
                normalizedEntity = entity,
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
            val cleanedTokens = q.replace(timePhraseRegex, " ")
                .replace(Regex("""\b(upcoming|due|bills?|number|what|is|my|show|find|all)\b""", RegexOption.IGNORE_CASE), " ")
                .trim()
            val filter = baseFilter.copy(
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

        // 4. Default: Faceted Full-Text Search with time-phrase & stopword cleanup
        val cleanedQuery = cleanDefaultQuery(q)
        val filter = baseFilter.copy(
            query = cleanedQuery,
            fromTimestampMillis = fromMs,
            toTimestampMillis = toMs,
            excludeFinanceLocked = financeLocked,
        )
        val messages = store.search(filter)
        return SearchResponse(messages = messages, totalMatches = messages.size)
    }

    private fun cleanDefaultQuery(q: String): String {
        val withoutTime = q.replace(timePhraseRegex, " ")
        val tokens = withoutTime
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
        val filtered = tokens.filterNot { it.lowercase() in setOf("show", "find", "search", "messages", "message", "sms", "from", "my", "all") }
        return (if (filtered.isNotEmpty()) filtered else tokens).joinToString(" ")
    }

    private fun extractResidualKeywords(q: String, entity: String?, expenseCat: ExpenseCategory?): String {
        val withoutTime = q.replace(timePhraseRegex, " ")
        val entityTokens = entity?.lowercase()?.split(Regex("""\s+"""))?.toSet().orEmpty()
        val categoryKeywords = when (expenseCat) {
            ExpenseCategory.FOOD_DINING -> setOf("food", "dining", "restaurant")
            ExpenseCategory.GROCERIES -> setOf("grocery", "groceries")
            ExpenseCategory.TRAVEL_COMMUTE -> setOf("travel", "commute", "flight", "train")
            ExpenseCategory.SHOPPING -> setOf("shopping")
            ExpenseCategory.BILLS_UTILITIES -> setOf("bill", "bills", "utility", "utilities", "electricity", "insurance")
            ExpenseCategory.SUBSCRIPTIONS -> setOf("subscription", "subscriptions", "autopay")
            else -> emptySet()
        }
        return withoutTime
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { token ->
                val lower = token.lowercase()
                lower.isNotBlank() &&
                    lower !in stopWords &&
                    lower !in entityTokens &&
                    lower !in categoryKeywords
            }
            .joinToString(" ")
    }

    private fun extractTimeRange(q: String, nowMillis: Long): Pair<Long?, Long?> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC).toLocalDate()
        return when {
            q.contains("today", ignoreCase = true) -> {
                val start = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                start to nowMillis
            }
            q.contains("yesterday", ignoreCase = true) -> {
                val y = today.minusDays(1)
                val start = y.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                val end = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() - 1
                start to end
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
            q.contains("this week", ignoreCase = true) || q.contains("last 7 days", ignoreCase = true) -> {
                val start = today.minusDays(7).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                start to nowMillis
            }
            q.contains("last week", ignoreCase = true) -> {
                val start = today.minusDays(14).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                val end = today.minusDays(7).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                start to end
            }
            q.contains("last 30 days", ignoreCase = true) -> {
                val start = today.minusDays(30).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                start to nowMillis
            }
            q.contains("this year", ignoreCase = true) -> {
                val start = LocalDate.of(today.year, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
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
