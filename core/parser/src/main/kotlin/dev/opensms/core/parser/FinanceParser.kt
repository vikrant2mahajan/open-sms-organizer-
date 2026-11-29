package dev.opensms.core.parser

import dev.opensms.core.model.ExpenseCategory
import dev.opensms.core.model.FinancialTransaction
import dev.opensms.core.model.TransactionType

object FinanceParser {
    private val currencyAmountRegex = Regex(
        """(rs\.?|inr|₹|\$|usd|€|eur|£|gbp)\s*([0-9,]+(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE,
    )

    // SBI and several Indian UPI alerts omit the currency symbol: "debited by 350.0", "credited by 1500.00"
    private val implicitInrAmountRegex = Regex(
        """\b(?:debited|credited)\s+by\s+([0-9,]+(?:\.[0-9]{1,2})?)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val accountLast4Regex = Regex(
        """(?:a/c|acct|account|card|xx|\*{2,}|ending\s*(?:with|in)?)\s*[*xX-]*([0-9]{4})\b""",
        RegexOption.IGNORE_CASE,
    )

    private val availableBalanceRegex = Regex(
        """(?:avbl\s*(?:bal|lmt|limit)|avail(?:able)?\s*(?:bal(?:ance)?|limit)|clr\s*bal|bal(?:ance)?\s*(?:is|:))\s*(?:rs\.?|inr|₹|\$|€|£)?\s*([0-9,]+(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE,
    )

    private val merchantRegex = Regex(
        """(?:\btrf\s+to\b|\bto\s+vpa\b|\bvpa\b|\bat\b|\bto\b|\binfo[:\s]+(?:upi/|vpa/|imps/|neft/)?)\s+([A-Za-z0-9][A-Za-z0-9 @&._'-]{1,36})""",
        RegexOption.IGNORE_CASE,
    )

    private val onMerchantRegex = Regex(
        """\bon\s+(?!\d{1,2}[\s/-])([A-Za-z][A-Za-z0-9 &._'-]{2,32})""",
        RegexOption.IGNORE_CASE,
    )

    private val promoNoiseRegex = Regex(
        """\b(pre-?approved|apply\s+now|get\s+up\s*to|win\s+exciting|voucher\s+worth|cashback\s+up\s*to|offer\s+valid|instant\s+loan|personal\s+loan\s+of)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val debitKeywords = Regex("""\b(spent|debited|sent|paid|withdrawn|purchase|charged|deducted|txn\s+of|transaction\s+of|used\s+for)\b""", RegexOption.IGNORE_CASE)
    private val creditKeywords = Regex("""\b(credited|received|deposited|salary)\b""", RegexOption.IGNORE_CASE)
    private val refundKeywords = Regex("""\b(refund|reversed|reversal|cashback\s+credited)\b""", RegexOption.IGNORE_CASE)
    private val mandateKeywords = Regex("""\b(e-?mandate|autopay|auto-?debit|standing\s+instruction|sip\s+purchase|will\s+be\s+deducted|upcoming\s+debit)\b""", RegexOption.IGNORE_CASE)
    private val billDueKeywords = Regex("""\b(bill\s+(?:amount|due)|total\s+(?:amount\s+)?due|due\s+(?:on|date|by)|statement\s+generated|min(?:imum)?\s+due|premium\s+due|emi\s+(?:of|due))\b""", RegexOption.IGNORE_CASE)
    private val atmKeywords = Regex("""\b(atm\s+withdrawal|withdrawn\s+at\s+atm|cash\s+withdrawal)\b""", RegexOption.IGNORE_CASE)
    private val selfTransferKeywords = Regex("""\b(self\s*transfer|own\s*account|credit\s*card\s*bill\s*payment|payment\s+of\s+(?:rs\.?|inr|₹)?\s*[0-9,.]+\s+received\s+on\s+your\s+.*card)\b""", RegexOption.IGNORE_CASE)

    private val merchantCategoryRules: List<Pair<Regex, ExpenseCategory>> = listOf(
        Regex("""\b(swiggy|zomato|dominos|starbucks|mcdonald|kfc|cafe|restaurant|bakery|eatclub|barbeque|burger\s*king|pizza\s*hut|chai\s*point|third\s*wave|blue\s*tokai)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.FOOD_DINING,
        Regex("""\b(blinkit|zepto|instamart|bigbasket|dmart|supermarket|grocery|fresh|kirana|reliance\s*mart|jiomart|dunzo|milk\s*basket|country\s*delight)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.GROCERIES,
        Regex("""\b(uber|ola|rapido|indigo|air\s*india|vistara|akasa|spicejet|irctc|makemytrip|goibibo|redbus|metro|dmrc|bmrc|fastag|nhai|toll|flight|airline|hotel|oyo|airbnb)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.TRAVEL_COMMUTE,
        Regex("""\b(amazon|flipkart|myntra|ajio|nykaa|meesho|croma|apple|decathlon|ikea|zara|uniqlo|reliance\s*digital|tata\s*cliq|lenskart|firstcry|westside|trends)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.SHOPPING,
        Regex("""\b(airtel|jio|jiofiber|vi|bsnl|bescom|msedcl|bses|adani\s*electricity|tata\s*power|electricity|broadband|act\s*fibernet|hathway|water\s*bill|gas\s*bill|indane|hp\s*gas|bharat\s*gas|mahanagar\s*gas|igl|lic|insurance|urban\s*company)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.BILLS_UTILITIES,
        Regex("""\b(netflix|spotify|youtube|prime\s*video|hotstar|jio\s*cinema|sony\s*liv|apple\.com/bill|google\s*one|chatgpt|openai|github|subscription|e-?mandate|autopay|icloud)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.SUBSCRIPTIONS,
        Regex("""\b(apollo|pharmeasy|1mg|tata\s*1mg|netmeds|medplus|hospital|clinic|pharmacy|diagnostics|lab|practo|doctor|cult\.?fit)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.HEALTH,
        Regex("""\b(hpcl|bpcl|iocl|indian\s*oil|bharat\s*petroleum|shell|nayara|petrol|diesel|fuel)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.FUEL,
        Regex("""\b(rent|emi|home\s*loan|car\s*loan|nobroker|cred\s*rent|housing\.com)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.RENT_EMI,
        Regex("""\b(bookmyshow|pvr|inox|cinema|movie|concert|steam|playstation|xbox|district)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.ENTERTAINMENT,
        Regex("""\b(sip|mutual\s*fund|zerodha|groww|upstox|kuvera|coin|kite|epfo|ppf|nps|sbimf|iprumf|hdfcmf|icicipru)\b""", RegexOption.IGNORE_CASE) to ExpenseCategory.TRANSFERS_INVESTMENTS,
    )

    fun parse(
        messageId: Long,
        rawSender: String,
        body: String,
        timestampMillis: Long,
        merchantOverrides: Map<String, ExpenseCategory> = emptyMap(),
    ): FinancialTransaction? {
        // Ignore pure promotional loan/offer messages even if they contain Rs. amounts
        if (promoNoiseRegex.containsMatchIn(body) && !debitKeywords.containsMatchIn(body) && !creditKeywords.containsMatchIn(body)) {
            return null
        }

        val amountMatch = currencyAmountRegex.find(body)
        val (currency, amount) = if (amountMatch != null) {
            val curr = normalizeCurrency(amountMatch.groupValues[1])
            val amt = amountMatch.groupValues[2].replace(",", "").toDoubleOrNull() ?: return null
            curr to amt
        } else {
            val implicit = implicitInrAmountRegex.find(body) ?: return null
            val amt = implicit.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
            "INR" to amt
        }

        val type = when {
            mandateKeywords.containsMatchIn(body) -> TransactionType.AUTOPAY_MANDATE
            billDueKeywords.containsMatchIn(body) -> TransactionType.BILL_DUE
            refundKeywords.containsMatchIn(body) -> TransactionType.REFUND
            atmKeywords.containsMatchIn(body) -> TransactionType.ATM_WITHDRAWAL
            creditKeywords.containsMatchIn(body) && !debitKeywords.containsMatchIn(body) -> TransactionType.CREDIT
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
        val raw = merchantRegex.find(body)?.groupValues?.get(1)
            ?: onMerchantRegex.findAll(body)
                .map { it.groupValues[1] }
                .firstOrNull { !it.startsWith("your ", ignoreCase = true) && !it.contains("bank", ignoreCase = true) && !it.contains("card", ignoreCase = true) }
            ?: return null

        val candidate = raw
            .substringBefore(" on ")
            .substringBefore(" On ")
            .substringBefore(" Avbl")
            .substringBefore(" avbl")
            .substringBefore(" Ref")
            .substringBefore(" ref")
            .substringBefore(" (UPI")
            .substringBefore(" UPI")
            .substringBefore(" Not ")
            .substringBefore(" Call ")
            .substringBefore(" Bal")
            .substringBefore("@")
            .trim(' ', '.', ',', '-', ':', '/', '(')
        return candidate.takeIf {
            it.length >= 2 &&
                !it.equals("your", ignoreCase = true) &&
                !it.equals("hdfc bank", ignoreCase = true) &&
                !it.equals("icici bank", ignoreCase = true) &&
                !it.equals("sbi", ignoreCase = true) &&
                !it.equals("axis bank", ignoreCase = true)
        }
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
