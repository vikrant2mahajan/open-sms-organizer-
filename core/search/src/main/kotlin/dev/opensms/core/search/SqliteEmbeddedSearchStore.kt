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
import dev.opensms.core.model.OtpInfo
import dev.opensms.core.model.PhishingAssessment
import dev.opensms.core.model.PhishingRiskLevel
import dev.opensms.core.model.ReminderItem
import dev.opensms.core.model.ReminderType
import dev.opensms.core.model.SearchFilter
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage
import dev.opensms.core.model.TransactionType
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * Native SQLite + FTS5 (BM25) + B-tree faceted embedded search store.
 * Uses the exact same SQLite schema as Android Room/SQLite so indexing, BM25 ranking,
 * NL-to-SQL queries, and MoM expense analytics are 100% testable on JVM.
 */
class SqliteEmbeddedSearchStore(
    jdbcUrl: String = "jdbc:sqlite::memory:",
) : EmbeddedSearchStore, AutoCloseable {

    private val connection: Connection = DriverManager.getConnection(jdbcUrl).apply {
        createStatement().use { stmt ->
            EmbeddedSearchSchema.statements.forEach { sql -> stmt.execute(sql) }
        }
    }

    override fun upsert(message: SmsMessage) = upsertAll(listOf(message))

    override fun upsertAll(messages: List<SmsMessage>) {
        if (messages.isEmpty()) return
        val sql = """
            INSERT OR REPLACE INTO sms_documents (
                id, thread_id, address, normalized_entity, contact_name, body, timestamp_millis,
                is_incoming, is_read, is_starred, is_archived, sim_slot, has_attachments,
                category, category_confidence,
                otp_code, otp_context, otp_amount, otp_high_risk,
                phishing_risk,
                tx_type, tx_amount, tx_currency, tx_institution, tx_account_last4, tx_merchant,
                tx_expense_category, tx_balance, tx_is_self_transfer,
                reminder_id, reminder_type, reminder_title, reminder_ref, reminder_amount,
                reminder_due_date, reminder_action, reminder_completed
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """.trimIndent()

        val prevAutoCommit = connection.autoCommit
        connection.autoCommit = false
        try {
            connection.prepareStatement(sql).use { ps ->
                for (m in messages) {
                    bindMessage(ps, m)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            connection.commit()
        } catch (t: Throwable) {
            connection.rollback()
            throw t
        } finally {
            connection.autoCommit = prevAutoCommit
        }
    }

    override fun delete(messageId: Long) {
        connection.prepareStatement("DELETE FROM sms_documents WHERE id = ?").use { ps ->
            ps.setLong(1, messageId)
            ps.executeUpdate()
        }
    }

    override fun search(filter: SearchFilter): List<SmsMessage> {
        val (whereClause, params, useFts) = buildWhere(filter)
        val sql = buildString {
            if (useFts) {
                append("SELECT d.* FROM sms_documents d JOIN sms_fts f ON f.rowid = d.id ")
            } else {
                append("SELECT d.* FROM sms_documents d ")
            }
            if (whereClause.isNotEmpty()) {
                append("WHERE ").append(whereClause).append(' ')
            }
            if (useFts) {
                append("ORDER BY bm25(sms_fts), d.timestamp_millis DESC ")
            } else {
                append("ORDER BY d.timestamp_millis DESC ")
            }
            append("LIMIT ?")
        }

        connection.prepareStatement(sql).use { ps ->
            params.forEachIndexed { index, value -> bindParam(ps, index + 1, value) }
            ps.setInt(params.size + 1, filter.limit)
            ps.executeQuery().use { rs ->
                val results = mutableListOf<SmsMessage>()
                while (rs.next()) {
                    results += readMessage(rs)
                }
                return results
            }
        }
    }

    override fun sumDebits(filter: SearchFilter): Pair<Double, List<Long>> {
        val (whereClause, params, useFts) = buildWhere(filter)
        val extra = "d.tx_type IN ('DEBIT', 'ATM_WITHDRAWAL', 'AUTOPAY_MANDATE') AND d.tx_is_self_transfer = 0 AND d.tx_amount IS NOT NULL"
        val combinedWhere = if (whereClause.isEmpty()) extra else "($whereClause) AND $extra"
        val sql = buildString {
            if (useFts) {
                append("SELECT d.id, d.tx_amount FROM sms_documents d JOIN sms_fts f ON f.rowid = d.id ")
            } else {
                append("SELECT d.id, d.tx_amount FROM sms_documents d ")
            }
            append("WHERE ").append(combinedWhere).append(" ORDER BY d.timestamp_millis DESC")
        }

        var total = 0.0
        val ids = mutableListOf<Long>()
        connection.prepareStatement(sql).use { ps ->
            params.forEachIndexed { index, value -> bindParam(ps, index + 1, value) }
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    ids += rs.getLong("id")
                    total += rs.getDouble("tx_amount")
                }
            }
        }
        return total to ids
    }

    override fun buildExpenseDashboard(currency: String, nowMillis: Long): ExpenseDashboard {
        val allTxs = search(
            SearchFilter(
                categories = setOf(SmsCategory.TRANSACTION),
                limit = 5000,
            ),
        ).mapNotNull { it.transaction }.filter { it.currency.equals(currency, ignoreCase = true) }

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

        val insights = buildInsights(allTxs, monthlyTrend, currentMonthTxs)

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

    override fun buildPrioritizedDigest(
        nowMillis: Long,
        maxItems: Int,
        maskFinanceAmounts: Boolean,
    ): List<DigestCard> {
        val recent = search(SearchFilter(limit = 200))
            .filter { it.category != SmsCategory.PROMOTION && it.category != SmsCategory.SPAM && !it.isArchived }

        val cards = mutableListOf<Pair<Int, DigestCard>>()
        val tenMinutesMs = 10 * 60 * 1000L

        for (msg in recent) {
            val senderLabel = msg.contactName ?: msg.normalizedEntity
            when {
                msg.otp != null && !msg.isRead && (nowMillis - msg.timestampMillis) <= tenMinutesMs -> {
                    val otp = msg.otp!!
                    cards += 1 to DigestCard(
                        messageId = msg.id,
                        priority = DigestPriority.URGENT_OTP,
                        senderTitle = senderLabel,
                        summary = "${otp.contextLabel} OTP${otp.associatedAmount?.let { " · $it" } ?: ""}",
                        actionLabel = "Copy ${otp.code}",
                        otpCode = otp.code,
                        timestampMillis = msg.timestampMillis,
                    )
                }
                msg.category == SmsCategory.PERSONAL && !msg.isRead -> {
                    cards += 2 to DigestCard(
                        messageId = msg.id,
                        priority = DigestPriority.PERSONAL_UNREAD,
                        senderTitle = senderLabel,
                        summary = msg.body.take(90),
                        actionLabel = "Mark Read",
                        timestampMillis = msg.timestampMillis,
                    )
                }
                msg.reminder != null && !msg.reminder!!.isCompleted -> {
                    val rem = msg.reminder!!
                    val amountPart = rem.amount?.let {
                        if (maskFinanceAmounts) " · *****" else " · ${rem.currency} ${"%.0f".format(it)}"
                    } ?: ""
                    cards += 3 to DigestCard(
                        messageId = msg.id,
                        priority = DigestPriority.UPCOMING_REMINDER,
                        senderTitle = rem.title,
                        summary = "${rem.dueDateIso ?: "Upcoming"}$amountPart",
                        actionLabel = rem.actionLabel ?: "Open",
                        timestampMillis = msg.timestampMillis,
                    )
                }
                msg.transaction != null && !msg.isRead -> {
                    val tx = msg.transaction!!
                    val amountPart = if (maskFinanceAmounts) "*****" else "${tx.currency} ${"%.2f".format(tx.amount)}"
                    cards += 4 to DigestCard(
                        messageId = msg.id,
                        priority = DigestPriority.FINANCIAL_ALERT,
                        senderTitle = tx.institution,
                        summary = "${tx.type.name.lowercase().replaceFirstChar { it.uppercase() }} $amountPart${tx.merchant?.let { " at $it" } ?: ""}",
                        actionLabel = "Open",
                        timestampMillis = msg.timestampMillis,
                    )
                }
            }
        }

        return cards
            .sortedWith(compareBy<Pair<Int, DigestCard>> { it.first }.thenByDescending { it.second.timestampMillis })
            .map { it.second }
            .take(maxItems)
    }

    private fun buildInsights(
        allTxs: List<FinancialTransaction>,
        monthlyTrend: List<MonthlySpend>,
        currentMonthDebits: List<FinancialTransaction>,
    ): List<ExpenseInsight> {
        val insights = mutableListOf<ExpenseInsight>()

        // 1. Month-on-month spend spike detection
        val latestDelta = monthlyTrend.lastOrNull()?.deltaPercentVsPrevious
        if (latestDelta != null && latestDelta >= 25.0) {
            insights += ExpenseInsight(
                id = "insight-mom-spike",
                title = "Higher spend this month",
                detail = "Spending is ${"%.0f".format(latestDelta)}% higher than last month.",
                sourceMessageIds = currentMonthDebits.map { it.messageId }.take(5),
            )
        }

        // 2. Duplicate charge detection (same amount + same institution/merchant within 10 mins)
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

        // 3. Uncategorized cleanup nudge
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

    private fun buildWhere(filter: SearchFilter): Triple<String, List<Any>, Boolean> {
        val clauses = mutableListOf<String>()
        val params = mutableListOf<Any>()
        var useFts = false

        val cleanQuery = sanitizeFtsQuery(filter.query)
        if (cleanQuery.isNotEmpty()) {
            useFts = true
            clauses += "sms_fts MATCH ?"
            params += cleanQuery
        }
        if (filter.categories.isNotEmpty()) {
            val placeholders = filter.categories.joinToString(",") { "?" }
            clauses += "d.category IN ($placeholders)"
            filter.categories.forEach { params += it.name }
        }
        filter.sender?.let {
            clauses += "UPPER(d.address) LIKE UPPER(?)"
            params += "%$it%"
        }
        filter.normalizedEntity?.let {
            clauses += "UPPER(d.normalized_entity) LIKE UPPER(?)"
            params += "%$it%"
        }
        if (filter.unreadOnly) clauses += "d.is_read = 0"
        if (filter.starredOnly) clauses += "d.is_starred = 1"
        if (filter.hasOtpOnly) clauses += "d.otp_code IS NOT NULL"
        if (filter.hasAttachmentsOnly) clauses += "d.has_attachments = 1"
        filter.expenseCategory?.let {
            clauses += "d.tx_expense_category = ?"
            params += it.name
        }
        filter.accountLast4?.let {
            clauses += "d.tx_account_last4 = ?"
            params += it
        }
        filter.fromTimestampMillis?.let {
            clauses += "d.timestamp_millis >= ?"
            params += it
        }
        filter.toTimestampMillis?.let {
            clauses += "d.timestamp_millis <= ?"
            params += it
        }
        filter.simSlot?.let {
            clauses += "d.sim_slot = ?"
            params += it
        }
        if (filter.excludeFinanceLocked) {
            clauses += "d.tx_type IS NULL"
        }

        return Triple(clauses.joinToString(" AND "), params, useFts)
    }

    private fun sanitizeFtsQuery(raw: String): String {
        val tokens = raw.trim()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.isNotBlank() }
        return tokens.joinToString(" ") { "$it*" }
    }

    private fun bindMessage(ps: PreparedStatement, m: SmsMessage) {
        ps.setLong(1, m.id)
        ps.setLong(2, m.threadId)
        ps.setString(3, m.address)
        ps.setString(4, m.normalizedEntity)
        ps.setNullableString(5, m.contactName)
        ps.setString(6, m.body)
        ps.setLong(7, m.timestampMillis)
        ps.setInt(8, if (m.isIncoming) 1 else 0)
        ps.setInt(9, if (m.isRead) 1 else 0)
        ps.setInt(10, if (m.isStarred) 1 else 0)
        ps.setInt(11, if (m.isArchived) 1 else 0)
        ps.setInt(12, m.simSlot)
        ps.setInt(13, if (m.hasAttachments) 1 else 0)
        ps.setString(14, m.category.name)
        ps.setDouble(15, m.categoryConfidence)

        ps.setNullableString(16, m.otp?.code)
        ps.setNullableString(17, m.otp?.contextLabel)
        ps.setNullableString(18, m.otp?.associatedAmount)
        ps.setInt(19, if (m.otp?.isHighRisk == true) 1 else 0)
        ps.setString(20, (m.phishing?.riskLevel ?: PhishingRiskLevel.NONE).name)

        ps.setNullableString(21, m.transaction?.type?.name)
        ps.setNullableDouble(22, m.transaction?.amount)
        ps.setNullableString(23, m.transaction?.currency)
        ps.setNullableString(24, m.transaction?.institution)
        ps.setNullableString(25, m.transaction?.accountLast4)
        ps.setNullableString(26, m.transaction?.merchant)
        ps.setNullableString(27, m.transaction?.expenseCategory?.name)
        ps.setNullableDouble(28, m.transaction?.availableBalance)
        ps.setInt(29, if (m.transaction?.isSelfTransfer == true) 1 else 0)

        ps.setNullableString(30, m.reminder?.id)
        ps.setNullableString(31, m.reminder?.type?.name)
        ps.setNullableString(32, m.reminder?.title)
        ps.setNullableString(33, m.reminder?.referenceNumber)
        ps.setNullableDouble(34, m.reminder?.amount)
        ps.setNullableString(35, m.reminder?.dueDateIso)
        ps.setNullableString(36, m.reminder?.actionLabel)
        ps.setInt(37, if (m.reminder?.isCompleted == true) 1 else 0)
    }

    private fun readMessage(rs: ResultSet): SmsMessage {
        val id = rs.getLong("id")
        val otpCode = rs.getString("otp_code")
        val otp = otpCode?.let {
            OtpInfo(
                code = it,
                contextLabel = rs.getString("otp_context") ?: "Verification",
                associatedAmount = rs.getString("otp_amount"),
                isHighRisk = rs.getInt("otp_high_risk") == 1,
            )
        }
        val phishingRisk = runCatching { PhishingRiskLevel.valueOf(rs.getString("phishing_risk")) }
            .getOrDefault(PhishingRiskLevel.NONE)
        val txTypeStr = rs.getString("tx_type")
        val tx = txTypeStr?.let {
            val balObj = rs.getObject("tx_balance")
            FinancialTransaction(
                messageId = id,
                type = TransactionType.valueOf(it),
                amount = rs.getDouble("tx_amount"),
                currency = rs.getString("tx_currency") ?: "INR",
                institution = rs.getString("tx_institution") ?: rs.getString("normalized_entity"),
                accountLast4 = rs.getString("tx_account_last4"),
                merchant = rs.getString("tx_merchant"),
                expenseCategory = rs.getString("tx_expense_category")?.let { c -> ExpenseCategory.valueOf(c) } ?: ExpenseCategory.OTHER,
                availableBalance = (balObj as? Number)?.toDouble(),
                timestampMillis = rs.getLong("timestamp_millis"),
                isSelfTransfer = rs.getInt("tx_is_self_transfer") == 1,
            )
        }
        val remId = rs.getString("reminder_id")
        val rem = remId?.let {
            val amtObj = rs.getObject("reminder_amount")
            ReminderItem(
                id = it,
                sourceMessageId = id,
                type = ReminderType.valueOf(rs.getString("reminder_type")),
                title = rs.getString("reminder_title"),
                referenceNumber = rs.getString("reminder_ref"),
                amount = (amtObj as? Number)?.toDouble(),
                dueDateIso = rs.getString("reminder_due_date"),
                actionLabel = rs.getString("reminder_action"),
                isCompleted = rs.getInt("reminder_completed") == 1,
            )
        }
        return SmsMessage(
            id = id,
            threadId = rs.getLong("thread_id"),
            address = rs.getString("address"),
            normalizedEntity = rs.getString("normalized_entity"),
            contactName = rs.getString("contact_name"),
            body = rs.getString("body"),
            timestampMillis = rs.getLong("timestamp_millis"),
            isIncoming = rs.getInt("is_incoming") == 1,
            isRead = rs.getInt("is_read") == 1,
            isStarred = rs.getInt("is_starred") == 1,
            isArchived = rs.getInt("is_archived") == 1,
            simSlot = rs.getInt("sim_slot"),
            hasAttachments = rs.getInt("has_attachments") == 1,
            category = SmsCategory.valueOf(rs.getString("category")),
            categoryConfidence = rs.getDouble("category_confidence"),
            otp = otp,
            phishing = PhishingAssessment(phishingRisk),
            transaction = tx,
            reminder = rem,
        )
    }

    private fun bindParam(ps: PreparedStatement, index: Int, value: Any) {
        when (value) {
            is String -> ps.setString(index, value)
            is Int -> ps.setInt(index, value)
            is Long -> ps.setLong(index, value)
            is Double -> ps.setDouble(index, value)
            else -> ps.setString(index, value.toString())
        }
    }

    private fun PreparedStatement.setNullableString(index: Int, value: String?) {
        if (value == null) setNull(index, Types.VARCHAR) else setString(index, value)
    }

    private fun PreparedStatement.setNullableDouble(index: Int, value: Double?) {
        if (value == null) setNull(index, Types.DOUBLE) else setDouble(index, value)
    }

    override fun close() {
        connection.close()
    }
}
