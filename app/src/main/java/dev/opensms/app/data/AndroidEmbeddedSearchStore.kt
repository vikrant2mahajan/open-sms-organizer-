package dev.opensms.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.opensms.core.model.DigestCard
import dev.opensms.core.model.ExpenseCategory
import dev.opensms.core.model.ExpenseDashboard
import dev.opensms.core.model.FinancialTransaction
import dev.opensms.core.model.OtpInfo
import dev.opensms.core.model.PhishingAssessment
import dev.opensms.core.model.PhishingRiskLevel
import dev.opensms.core.model.ReminderItem
import dev.opensms.core.model.ReminderType
import dev.opensms.core.model.SearchFilter
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage
import dev.opensms.core.model.TransactionType
import dev.opensms.core.search.DigestPrioritizer
import dev.opensms.core.search.EmbeddedSearchSchema
import dev.opensms.core.search.EmbeddedSearchStore
import dev.opensms.core.search.ExpenseDashboardBuilder

/**
 * Android-native SQLite + FTS5 (BM25) + B-tree faceted embedded search store.
 * Uses Android's built-in SQLite engine directly (zero JDBC driver overhead) with the
 * exact same [EmbeddedSearchSchema] verified by JVM integration tests.
 */
class AndroidEmbeddedSearchStore(
    context: Context,
    dbName: String = "opensms_index.db",
) : SQLiteOpenHelper(context.applicationContext, dbName, null, DB_VERSION), EmbeddedSearchStore {

    override fun onCreate(db: SQLiteDatabase) {
        EmbeddedSearchSchema.statements.forEach { sql -> db.execSQL(sql) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS sms_fts")
        db.execSQL("DROP TABLE IF EXISTS sms_documents")
        onCreate(db)
    }

    override fun upsert(message: SmsMessage) = upsertAll(listOf(message))

    override fun upsertAll(messages: List<SmsMessage>) {
        if (messages.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (m in messages) {
                db.insertWithOnConflict("sms_documents", null, m.toContentValues(), SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun delete(messageId: Long) {
        writableDatabase.delete("sms_documents", "id = ?", arrayOf(messageId.toString()))
    }

    fun clearAll() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("sms_documents", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override fun search(filter: SearchFilter): List<SmsMessage> {
        val (whereClause, args, useFts) = buildWhere(filter)
        val sql = buildString {
            if (useFts) {
                append("SELECT d.* FROM sms_documents d JOIN sms_fts f ON f.rowid = d.id ")
            } else {
                append("SELECT d.* FROM sms_documents d ")
            }
            if (whereClause.isNotEmpty()) append("WHERE ").append(whereClause).append(' ')
            if (useFts) {
                append("ORDER BY bm25(sms_fts), d.timestamp_millis DESC ")
            } else {
                append("ORDER BY d.timestamp_millis DESC ")
            }
            append("LIMIT ?")
        }
        val allArgs = (args + filter.limit.toString()).toTypedArray()
        val out = mutableListOf<SmsMessage>()
        readableDatabase.rawQuery(sql, allArgs).use { c ->
            while (c.moveToNext()) out += c.toSmsMessage()
        }
        return out
    }

    override fun sumDebits(filter: SearchFilter): Pair<Double, List<Long>> {
        val (whereClause, args, useFts) = buildWhere(filter)
        val extra = "d.tx_type IN ('DEBIT', 'ATM_WITHDRAWAL', 'AUTOPAY_MANDATE') AND d.tx_is_self_transfer = 0 AND d.tx_amount IS NOT NULL"
        val combined = if (whereClause.isEmpty()) extra else "($whereClause) AND $extra"
        val sql = buildString {
            if (useFts) {
                append("SELECT d.id, d.tx_amount FROM sms_documents d JOIN sms_fts f ON f.rowid = d.id ")
            } else {
                append("SELECT d.id, d.tx_amount FROM sms_documents d ")
            }
            append("WHERE ").append(combined).append(" ORDER BY d.timestamp_millis DESC")
        }
        var total = 0.0
        val ids = mutableListOf<Long>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                ids += c.getLong(0)
                total += c.getDouble(1)
            }
        }
        return total to ids
    }

    override fun buildExpenseDashboard(currency: String, nowMillis: Long): ExpenseDashboard {
        val txMessages = search(SearchFilter(categories = setOf(SmsCategory.TRANSACTION), limit = 5000))
        return ExpenseDashboardBuilder.build(txMessages, currency, nowMillis)
    }

    override fun buildPrioritizedDigest(
        nowMillis: Long,
        maxItems: Int,
        maskFinanceAmounts: Boolean,
    ): List<DigestCard> = buildPrioritizedDigest(nowMillis, maxItems, maskFinanceAmounts, emptySet())

    fun buildPrioritizedDigest(
        nowMillis: Long = System.currentTimeMillis(),
        maxItems: Int = 10,
        maskFinanceAmounts: Boolean = true,
        dismissedIds: Set<Long> = emptySet(),
    ): List<DigestCard> {
        val recent = search(SearchFilter(limit = 200))
        return DigestPrioritizer.build(recent, nowMillis, maxItems, maskFinanceAmounts, dismissedIds)
    }

    private fun buildWhere(filter: SearchFilter): Triple<String, List<String>, Boolean> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        var useFts = false

        val cleanQuery = filter.query.trim()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
            .joinToString(" ") { "$it*" }

        if (cleanQuery.isNotEmpty()) {
            useFts = true
            clauses += "sms_fts MATCH ?"
            args += cleanQuery
        }
        if (filter.categories.isNotEmpty()) {
            clauses += "d.category IN (${filter.categories.joinToString(",") { "?" }})"
            filter.categories.forEach { args += it.name }
        }
        filter.sender?.let {
            clauses += "UPPER(d.address) LIKE UPPER(?)"
            args += "%$it%"
        }
        filter.normalizedEntity?.let {
            clauses += "UPPER(d.normalized_entity) LIKE UPPER(?)"
            args += "%$it%"
        }
        if (filter.unreadOnly) clauses += "d.is_read = 0"
        if (filter.starredOnly) clauses += "d.is_starred = 1"
        if (filter.hasOtpOnly) clauses += "d.otp_code IS NOT NULL"
        if (filter.hasAttachmentsOnly) clauses += "d.has_attachments = 1"
        filter.expenseCategory?.let {
            clauses += "d.tx_expense_category = ?"
            args += it.name
        }
        filter.accountLast4?.let {
            clauses += "d.tx_account_last4 = ?"
            args += it
        }
        filter.fromTimestampMillis?.let {
            clauses += "d.timestamp_millis >= ?"
            args += it.toString()
        }
        filter.toTimestampMillis?.let {
            clauses += "d.timestamp_millis <= ?"
            args += it.toString()
        }
        filter.simSlot?.let {
            clauses += "d.sim_slot = ?"
            args += it.toString()
        }
        if (filter.excludeFinanceLocked) clauses += "d.tx_type IS NULL"

        return Triple(clauses.joinToString(" AND "), args, useFts)
    }

    private fun SmsMessage.toContentValues(): ContentValues = ContentValues().apply {
        put("id", id)
        put("thread_id", threadId)
        put("address", address)
        put("normalized_entity", normalizedEntity)
        put("contact_name", contactName)
        put("body", body)
        put("timestamp_millis", timestampMillis)
        put("is_incoming", if (isIncoming) 1 else 0)
        put("is_read", if (isRead) 1 else 0)
        put("is_starred", if (isStarred) 1 else 0)
        put("is_archived", if (isArchived) 1 else 0)
        put("sim_slot", simSlot)
        put("has_attachments", if (hasAttachments) 1 else 0)
        put("category", category.name)
        put("category_confidence", categoryConfidence)

        put("otp_code", otp?.code)
        put("otp_context", otp?.contextLabel)
        put("otp_amount", otp?.associatedAmount)
        put("otp_high_risk", if (otp?.isHighRisk == true) 1 else 0)
        put("phishing_risk", (phishing?.riskLevel ?: PhishingRiskLevel.NONE).name)

        put("tx_type", transaction?.type?.name)
        put("tx_amount", transaction?.amount)
        put("tx_currency", transaction?.currency)
        put("tx_institution", transaction?.institution)
        put("tx_account_last4", transaction?.accountLast4)
        put("tx_merchant", transaction?.merchant)
        put("tx_expense_category", transaction?.expenseCategory?.name)
        put("tx_balance", transaction?.availableBalance)
        put("tx_is_self_transfer", if (transaction?.isSelfTransfer == true) 1 else 0)

        put("reminder_id", reminder?.id)
        put("reminder_type", reminder?.type?.name)
        put("reminder_title", reminder?.title)
        put("reminder_ref", reminder?.referenceNumber)
        put("reminder_amount", reminder?.amount)
        put("reminder_due_date", reminder?.dueDateIso)
        put("reminder_action", reminder?.actionLabel)
        put("reminder_completed", if (reminder?.isCompleted == true) 1 else 0)
    }

    private fun Cursor.toSmsMessage(): SmsMessage {
        fun str(col: String): String? = getColumnIndex(col).takeIf { it >= 0 && !isNull(it) }?.let { getString(it) }
        fun dbl(col: String): Double? = getColumnIndex(col).takeIf { it >= 0 && !isNull(it) }?.let { getDouble(it) }
        fun intVal(col: String): Int = getColumnIndex(col).takeIf { it >= 0 && !isNull(it) }?.let { getInt(it) } ?: 0
        fun lng(col: String): Long = getColumnIndex(col).takeIf { it >= 0 && !isNull(it) }?.let { getLong(it) } ?: 0L

        val id = lng("id")
        val otpCode = str("otp_code")
        val otp = otpCode?.let {
            OtpInfo(
                code = it,
                contextLabel = str("otp_context") ?: "Verification",
                associatedAmount = str("otp_amount"),
                isHighRisk = intVal("otp_high_risk") == 1,
            )
        }
        val phishingRisk = runCatching { PhishingRiskLevel.valueOf(str("phishing_risk") ?: "NONE") }
            .getOrDefault(PhishingRiskLevel.NONE)
        val txType = str("tx_type")
        val tx = txType?.let {
            FinancialTransaction(
                messageId = id,
                type = TransactionType.valueOf(it),
                amount = dbl("tx_amount") ?: 0.0,
                currency = str("tx_currency") ?: "INR",
                institution = str("tx_institution") ?: (str("normalized_entity") ?: ""),
                accountLast4 = str("tx_account_last4"),
                merchant = str("tx_merchant"),
                expenseCategory = str("tx_expense_category")?.let { c -> ExpenseCategory.valueOf(c) } ?: ExpenseCategory.OTHER,
                availableBalance = dbl("tx_balance"),
                timestampMillis = lng("timestamp_millis"),
                isSelfTransfer = intVal("tx_is_self_transfer") == 1,
            )
        }
        val remId = str("reminder_id")
        val rem = remId?.let {
            ReminderItem(
                id = it,
                sourceMessageId = id,
                type = ReminderType.valueOf(str("reminder_type") ?: ReminderType.CUSTOM.name),
                title = str("reminder_title") ?: "",
                referenceNumber = str("reminder_ref"),
                amount = dbl("reminder_amount"),
                dueDateIso = str("reminder_due_date"),
                actionLabel = str("reminder_action"),
                isCompleted = intVal("reminder_completed") == 1,
            )
        }
        return SmsMessage(
            id = id,
            threadId = lng("thread_id"),
            address = str("address") ?: "",
            normalizedEntity = str("normalized_entity") ?: "",
            contactName = str("contact_name"),
            body = str("body") ?: "",
            timestampMillis = lng("timestamp_millis"),
            isIncoming = intVal("is_incoming") == 1,
            isRead = intVal("is_read") == 1,
            isStarred = intVal("is_starred") == 1,
            isArchived = intVal("is_archived") == 1,
            simSlot = intVal("sim_slot"),
            hasAttachments = intVal("has_attachments") == 1,
            category = SmsCategory.valueOf(str("category") ?: SmsCategory.PERSONAL.name),
            categoryConfidence = dbl("category_confidence") ?: 1.0,
            otp = otp,
            phishing = PhishingAssessment(phishingRisk),
            transaction = tx,
            reminder = rem,
        )
    }

    companion object {
        private const val DB_VERSION = 1
    }
}
