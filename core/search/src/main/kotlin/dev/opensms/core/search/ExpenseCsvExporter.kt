package dev.opensms.core.search

import dev.opensms.core.model.FinancialTransaction
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

object ExpenseCsvExporter {
    private val isoFormatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME.withZone(ZoneOffset.UTC)

    fun export(transactions: List<FinancialTransaction>): String {
        val sb = StringBuilder()
        sb.appendLine("date_utc,type,amount,currency,institution,account_last4,merchant,category,balance,self_transfer")
        for (tx in transactions.sortedByDescending { it.timestampMillis }) {
            val date = isoFormatter.format(Instant.ofEpochMilli(tx.timestampMillis))
            sb.appendLine(
                listOf(
                    date,
                    tx.type.name,
                    "%.2f".format(tx.amount),
                    tx.currency,
                    csvEscape(tx.institution),
                    tx.accountLast4.orEmpty(),
                    csvEscape(tx.merchant.orEmpty()),
                    tx.expenseCategory.displayName,
                    tx.availableBalance?.let { "%.2f".format(it) }.orEmpty(),
                    tx.isSelfTransfer.toString(),
                ).joinToString(","),
            )
        }
        return sb.toString()
    }

    private fun csvEscape(value: String): String =
        if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
}
