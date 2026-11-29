package dev.opensms.core.parser

import dev.opensms.core.model.ExpenseCategory
import dev.opensms.core.model.FinancialTransaction
import dev.opensms.core.model.TransactionType

object FinanceParser {
    private val currencyAmountRegex = Regex(
        """(rs\.?|inr|₹|\$|usd|€|eur|£|gbp)\s*([0-9,]+(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE,
    )

    private val accountLast4Regex = Regex(
        """(?:a/c|acct|account|card|xx|\*{2,}|ending\s*(?:with|in)?)\s*[*xX-]*([0-9]{4})\b""",
        RegexOption.IGNORE_CASE,
    )

    private val availableBalanceRegex = Regex(
        """(?:avbl\s*bal|avail(?:able)?\s*bal(?:ance)?|bal(?:ance)?\s*(?:is|:))\s*(?:rs\.?|inr|₹|\$|€|£)?\s*([0-9,]+(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE,
    )

    private val merchantRegex = Regex(
        """(?:\bat\b|\bto\b|\bon\b|\binfo[:\s]+(?:upi/|vpa/)?)\s+([A-Za-z0-9][A-Za-z0-9 &._'-]{1,32})""",
        RegexOption.IGNORE_CASE,
    )

    private val debitKeywords = Regex("""\b(spent|debited|sent|paid|withdrawn|purchase|charged|deducted)\b""", RegexOption.IGNORE_CASE)
    private val creditKeywords = Regex("""\b(credited|received|deposited|salary)\b""", RegexOption.IGNORE_CASE)
    private val refundKeywords = Regex("""\b(refund|reversed|reversal|cashback\s+credited)\b""", RegexOption.IGNORE_CASE)
    private val mandateKeywords = Regex("""\b(e-?mandate|autopay|auto-?debit|standing\s+instruction|sip\s+purchase|will\s+be\s+deducted)\b""", RegexOption.IGNORE_CASE)
    private val billDueKeywords = Regex("""\b(bill\s+(?:amount|due)|due\s+(?:on|date|by)|statement\s+generated|min(?:imum)?\s+due|premium\s+due)\b""", RegexOption.IGNORE_CASE)
    private val atmKeywords = Regex("""\b(atm\s+withdrawal|withdrawn\s+at\s+atm|cash\s+withdrawal)\b""", RegexOption.IGNORE_CASE)
    private val selfTransferKeywords = Regex("""\b(self\s*transfer|own\s*account|credit\s*card\s*bill\s*payment)\b""", RegexOption.IGNORE_CASE)

    private val merchantCategoryRules: List<Pair<Regex, ExpenseCategory>> = listOf(
        Regex("""\b(swiggy|zomato|dominos|starbucks|mcdonald|kfc|cafe|restaurant|bakery|eatclub|barbeque)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.FOOD_DINING,
        Regex("""\b(blinkit|zepto|instamart|bigbasket|dmart|supermarket|grocery|fresh|kirana|reliance\s*mart)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.GROCERIES,
        Regex("""\b(uber|ola|rapido|indigo|air\s*india|vistara|irctc|makemytrip|goibibo|redbus|metro|flight|airline|hotel)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.TRAVEL_COMMUTE,
        Regex("""\b(amazon|flipkart|myntra|ajio|nykaa|meesho|croma|apple|decathlon|ikea|zara|uniqlo)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.SHOPPING,
        Regex("""\b(airtel|jio|vi|bsnl|bescom|tata\s*power|electricity|broadband|act\s*fibernet|water\s*bill|gas\s*bill|lic|insurance)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.BILLS_UTILITIES,
        Regex("""\b(netflix|spotify|youtube|prime\s*video|hotstar|apple\.com/bill|google\s*one|chatgpt|openai|github|subscription|e-?mandate|autopay)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.SUBSCRIPTIONS,
        Regex("""\b(apollo|pharmeasy|1mg|netmeds|hospital|clinic|pharmacy|diagnostics|lab|practo|doctor)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.HEALTH,
        Regex("""\b(hpcl|bpcl|iocl|indian\s*oil|bharat\s*petroleum|shell|petrol|diesel|fuel)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.FUEL,
        Regex("""\b(rent|emi|home\s*loan|car\s*loan|nobroker|cred\s*rent)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.RENT_EMI,
        Regex("""\b(bookmyshow|pvr|inox|cinema|movie|concert|steam|playstation|xbox)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.ENTERTAINMENT,
        Regex("""\b(sip|mutual\s*fund|zerodha|groww|upstox|kuvera|epfo|ppf|nps|sbimf|iprumf)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.TRANSFERS_INVESTMENTS,
    )

    fun parse(
        messageId: Long,
        rawSender: String,
        body: String,
        timestampMillis: Long,
        merchantOverrides: Map<String, ExpenseCategory> = emptyMap(),
    ): FinancialTransaction? {
        // Ignore pure promotional loan/offer messages even if they contain Rs. amounts
        if (body.contains("pre-approved", ignoreCase = true) || body.contains("apply now", ignoreCase = true)) {
            return null
        }

        val amountMatch = currencyAmountRegex.find(body) ?: return null
        val currency = normalizeCurrency(amountMatch.groupValues[1])
        val amount = amountMatch.groupValues[2].replace(",", "").toDoubleOrNull() ?: return null

        val type = when {
            mandateKeywords.containsMatchIn(body) -> TransactionType.AUTOPAY_MANDATE
            billDueKeywords.containsMatchIn(body) -> TransactionType.BILL_DUE
            refundKeywords.containsMatchIn(body) -> TransactionType.REFUND
            atmKeywords.containsMatchIn(body) -> TransactionType.ATM_WITHDRAWAL
            debitKeywords.containsMatchIn(body) -> TransactionType.DEBIT
            creditKeywords.containsMatchIn(body) -> TransactionType.CREDIT
            availableBalanceRegex.containsMatchIn(body) -> TransactionType.BALANCE_ALERT
            else -> return null
        }

        val senderInfo = SenderNormalizer.normalize(rawSender)
        val accountLast4 = accountLast4Regex.find(body)?.groupValues?.get(1)
        val balance = availableBalanceRegex.find(body)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()
        val merchant = extractMerchant(body)
        val expenseCategory = classifyExpense(merchant, body, type, merchantOverrides)

        return FinancialTransaction(
            messageId = messageId,
            type = type,
            amount = amount,
            currency = currency,
            institution = senderInfo.normalizedEntity,
            accountLast4 = accountLast4,
            merchant = merchant,
            expenseCategory = expenseCategory,
            availableBalance = balance,
            timestampMillis = timestampMillis,
            isSelfTransfer = selfTransferKeywords.containsMatchIn(body),
        )
    }

    private fun extractMerchant(body: String): String? {
        val match = merchantRegex.find(body) ?: return null
        val candidate = match.groupValues[1]
            .substringBefore(" on ")
            .substringBefore(" Avbl")
            .substringBefore(" Ref")
            .substringBefore(" Not ")
            .trim(' ', '.', ',', '-', ':')
        return candidate.takeIf { it.length >= 2 && !it.equals("your", ignoreCase = true) && !it.equals("hdfc bank", ignoreCase = true) }
    }

    fun classifyExpense(
        merchant: String?,
        body: String,
        type: TransactionType,
        merchantOverrides: Map<String, ExpenseCategory> = emptyMap(),
    ): ExpenseCategory {
        if (merchant != null) {
            merchantOverrides.entries.firstOrNull { (k, _) ->
                merchant.contains(k, ignoreCase = true)
            }?.let { return it.value }
        }
        val haystack = listOfNotNull(merchant, body).joinToString(" ")
        for ((pattern, category) in merchantCategoryRules) {
            if (pattern.containsMatchIn(haystack)) return category
        }
        return when (type) {
            TransactionType.AUTOPAY_MANDATE -> ExpenseCategory.SUBSCRIPTIONS
            TransactionType.BILL_DUE -> ExpenseCategory.BILLS_UTILITIES
            else -> ExpenseCategory.OTHER
        }
    }

    private fun normalizeCurrency(symbol: String): String = when (symbol.lowercase().trimEnd('.')) {
        "rs", "inr", "₹" -> "INR"
        "$", "usd" -> "USD"
        "€", "eur" -> "EUR"
        "£", "gbp" -> "GBP"
        else -> symbol.uppercase()
    }
}
