package dev.opensms.app.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import dev.opensms.core.backup.BackupArchive
import dev.opensms.core.backup.BackupDeduplicator
import dev.opensms.core.backup.BackupSmsRecord
import dev.opensms.core.backup.EncryptedBackupEngine
import dev.opensms.core.backup.RestoreSummary
import dev.opensms.core.classifier.HygienePolicy
import dev.opensms.core.classifier.SmsEnricher
import dev.opensms.core.classifier.SmsHygieneEngine
import dev.opensms.core.model.DigestCard
import dev.opensms.core.model.ExpenseDashboard
import dev.opensms.core.model.SearchFilter
import dev.opensms.core.model.SearchResponse
import dev.opensms.core.model.SmsMessage
import dev.opensms.core.search.LocalQueryPlanner
import java.io.File

/**
 * Synchronizes Android's authoritative Telephony provider into Open SMS's native
 * Android SQLite FTS5 search index, and orchestrates Phase 2 features:
 * reply/send, encrypted backups, opt-in hygiene cleanup, and Glance widget state.
 */
class OpenSmsRepository(
    private val context: Context,
) {
    private val enricher = SmsEnricher()
    private val store: AndroidEmbeddedSearchStore by lazy { AndroidEmbeddedSearchStore(context) }
    private val queryPlanner: LocalQueryPlanner by lazy { LocalQueryPlanner(store) }
    private val backupEngine = EncryptedBackupEngine()
    private val prefs by lazy { context.getSharedPreferences("opensms_prefs", Context.MODE_PRIVATE) }

    fun hasReadSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun indexModeName(): String = store.indexMode.name

    fun syncFromTelephony(onProgress: ((indexed: Int, total: Int) -> Unit)? = null): List<SmsMessage> {
        val hasReadSms = hasReadSmsPermission()

        if (!hasReadSms) {
            val demo = sampleMessages()
            store.upsertAll(demo)
            prefs.edit().putBoolean(KEY_USING_DEMO_DATA, true).apply()
            return store.search(SearchFilter(limit = 500))
        }

        // Clear preview/demo records the first time real Telephony SMS access is granted.
        if (prefs.getBoolean(KEY_USING_DEMO_DATA, false)) {
            store.clearAll()
            prefs.edit().putBoolean(KEY_USING_DEMO_DATA, false).apply()
        }

        val hasReadContacts = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
        val contactCache = mutableMapOf<String, String?>()

        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.READ,
            Telephony.Sms.TYPE,
        )
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            projection,
            null,
            null,
            "${Telephony.Sms.DATE} DESC",
        )?.use { cursor ->
            val total = cursor.count
            onProgress?.invoke(0, total)
            val idxId = cursor.getColumnIndex(Telephony.Sms._ID)
            val idxThread = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
            val idxAddr = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
            val idxBody = cursor.getColumnIndex(Telephony.Sms.BODY)
            val idxDate = cursor.getColumnIndex(Telephony.Sms.DATE)
            val idxRead = cursor.getColumnIndex(Telephony.Sms.READ)
            val idxType = cursor.getColumnIndex(Telephony.Sms.TYPE)

            val batch = ArrayList<SmsMessage>(SYNC_BATCH_SIZE)
            var indexed = 0
            while (cursor.moveToNext()) {
                val id = if (idxId >= 0) cursor.getLong(idxId) else (indexed + 1L)
                val threadId = if (idxThread >= 0) cursor.getLong(idxThread) else 0L
                val addr = if (idxAddr >= 0) cursor.getString(idxAddr).orEmpty() else ""
                val body = if (idxBody >= 0) cursor.getString(idxBody).orEmpty() else ""
                val date = if (idxDate >= 0) cursor.getLong(idxDate) else System.currentTimeMillis()
                val isRead = if (idxRead >= 0) cursor.getInt(idxRead) == 1 else true
                val isIncoming = if (idxType >= 0) cursor.getInt(idxType) == Telephony.Sms.MESSAGE_TYPE_INBOX else true

                val contactName = if (hasReadContacts && addr.isNotBlank()) {
                    contactCache.getOrPut(addr) { lookupContactName(addr) }
                } else {
                    null
                }
                batch += enricher.enrich(
                    id = id,
                    threadId = threadId,
                    rawAddress = addr,
                    contactName = contactName,
                    body = body,
                    timestampMillis = date,
                    isIncoming = isIncoming,
                    isRead = isRead,
                )
                if (batch.size >= SYNC_BATCH_SIZE) {
                    store.upsertAll(batch)
                    indexed += batch.size
                    batch.clear()
                    onProgress?.invoke(indexed, total)
                }
            }
            if (batch.isNotEmpty()) {
                store.upsertAll(batch)
                indexed += batch.size
                onProgress?.invoke(indexed, total)
            }
        }
        return store.search(SearchFilter(limit = 2000))
    }

    private fun lookupContactName(address: String): String? = runCatching {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
        context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    fun rebuildIndex(): List<SmsMessage> {
        store.clearAll()
        return syncFromTelephony()
    }

    fun getThreadMessages(threadId: Long): List<SmsMessage> =
        store.search(SearchFilter(limit = 500))
            .filter { it.threadId == threadId }
            .sortedBy { it.timestampMillis }

    fun sendReply(address: String, threadId: Long, body: String): SmsMessage {
        val trimmed = body.trim()
        val hasSendSms = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS,
        ) == PackageManager.PERMISSION_GRANTED

        if (hasSendSms && address.isNotBlank() && trimmed.isNotEmpty()) {
            val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            val parts = smsManager.divideMessage(trimmed)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(address, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(address, null, trimmed, null, null)
            }
            runCatching {
                val values = ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, address)
                    put(Telephony.Sms.BODY, trimmed)
                    put(Telephony.Sms.DATE, System.currentTimeMillis())
                    put(Telephony.Sms.READ, 1)
                    put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT)
                }
                context.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, values)
            }
        }

        val now = System.currentTimeMillis()
        val outgoing = enricher.enrich(
            id = now,
            threadId = threadId,
            rawAddress = address,
            contactName = null,
            body = trimmed,
            timestampMillis = now,
            isIncoming = false,
            isRead = true,
        )
        store.upsert(outgoing)
        return outgoing
    }

    fun deleteMessagePermanently(messageId: Long) {
        store.delete(messageId)
        runCatching {
            context.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms._ID} = ?",
                arrayOf(messageId.toString()),
            )
        }
    }

    fun dismissFromDigest(messageId: Long) {
        val current = getDismissedDigestIds().toMutableSet()
        current += messageId
        prefs.edit().putStringSet(KEY_DISMISSED_DIGEST, current.map { it.toString() }.toSet()).apply()
    }

    fun getDismissedDigestIds(): Set<Long> =
        prefs.getStringSet(KEY_DISMISSED_DIGEST, emptySet())
            .orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .toSet()

    fun isFinanceBiometricEnabled(): Boolean = prefs.getBoolean(KEY_FINANCE_LOCK, false)

    fun setFinanceBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FINANCE_LOCK, enabled).apply()
    }

    fun getHygienePolicy(): HygienePolicy = HygienePolicy(
        autoDeleteReadOtpAfterHours = prefs.getInt(KEY_HYGIENE_OTP_HOURS, -1).takeIf { it > 0 },
        autoDeletePromotionsAfterDays = prefs.getInt(KEY_HYGIENE_PROMO_DAYS, -1).takeIf { it > 0 },
        autoDeleteSpamAfterDays = prefs.getInt(KEY_HYGIENE_SPAM_DAYS, -1).takeIf { it > 0 },
    )

    fun saveHygienePolicy(policy: HygienePolicy) {
        prefs.edit()
            .putInt(KEY_HYGIENE_OTP_HOURS, policy.autoDeleteReadOtpAfterHours ?: -1)
            .putInt(KEY_HYGIENE_PROMO_DAYS, policy.autoDeletePromotionsAfterDays ?: -1)
            .putInt(KEY_HYGIENE_SPAM_DAYS, policy.autoDeleteSpamAfterDays ?: -1)
            .apply()
    }

    fun runHygieneCleanup(nowMillis: Long = System.currentTimeMillis()): Int {
        val policy = getHygienePolicy()
        val all = store.search(SearchFilter(limit = 5000))
        val candidates = SmsHygieneEngine.findCleanupCandidates(all, policy, nowMillis)
        candidates.forEach { deleteMessagePermanently(it.messageId) }
        return candidates.size
    }

    fun exportEncryptedBackup(passphrase: CharArray, outFile: File): Int {
        val all = store.search(SearchFilter(limit = 10_000))
        val archive = BackupArchive(
            exportedAtMillis = System.currentTimeMillis(),
            messages = all.map { BackupSmsRecord.fromSmsMessage(it) },
        )
        val encrypted = backupEngine.exportEncrypted(archive, passphrase)
        outFile.parentFile?.mkdirs()
        outFile.writeBytes(encrypted)
        return all.size
    }

    fun restoreEncryptedBackup(inFile: File, passphrase: CharArray): RestoreSummary {
        val archive = backupEngine.importEncrypted(inFile.readBytes(), passphrase)
        val existing = store.search(SearchFilter(limit = 10_000))
        val existingFps = existing.map {
            BackupDeduplicator.fingerprint(it.address, it.timestampMillis, it.body)
        }.toSet()
        val (newRecords, summary) = BackupDeduplicator.filterNewRecords(archive.messages, existingFps)
        val enriched = newRecords.mapIndexed { idx, rec ->
            enricher.enrich(
                id = rec.timestampMillis + idx + 1,
                threadId = rec.address.hashCode().toLong(),
                rawAddress = rec.address,
                contactName = null,
                body = rec.body,
                timestampMillis = rec.timestampMillis,
                isIncoming = rec.isIncoming,
                isRead = rec.isRead,
                isStarred = rec.isStarred,
                isArchived = rec.isArchived,
                simSlot = rec.simSlot,
            )
        }
        store.upsertAll(enriched)
        return summary
    }

    fun search(filter: SearchFilter): List<SmsMessage> = store.search(filter)

    suspend fun ask(
        query: String,
        financeLocked: Boolean = false,
        baseFilter: SearchFilter = SearchFilter(),
    ): SearchResponse =
        queryPlanner.ask(query, financeLocked = financeLocked, baseFilter = baseFilter)

    fun expenseDashboard(): ExpenseDashboard = store.buildExpenseDashboard()

    fun prioritizedDigest(maskFinance: Boolean = true): List<DigestCard> =
        store.buildPrioritizedDigest(
            maskFinanceAmounts = maskFinance,
            dismissedIds = getDismissedDigestIds(),
        )

    private fun sampleMessages(): List<SmsMessage> {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        return listOf(
            enricher.enrich(101, 1, "TX-SWIGGY-S", null, "Swiggy Instamart: Use 6363 to access your account.", now - 120_000, isRead = false),
            enricher.enrich(102, 2, "+919876543210", "Aarav", "Hey! Are we still on for coffee at 5?", now - 1_800_000, isRead = false),
            enricher.enrich(103, 3, "AD-HDFCBK-S", null, "Spent Rs.1450.00 On HDFC Bank Card XX1234 at Zomato. Avbl bal Rs.48550.00", now - 2 * day, isRead = true),
            enricher.enrich(104, 3, "AD-HDFCBK-S", null, "Spent Rs.890.00 On HDFC Bank Card XX1234 at Swiggy. Avbl bal Rs.50000.00", now - 35 * day, isRead = true),
            enricher.enrich(105, 4, "JD-LICIND-S", null, "LIC Policy No 504478000 premium due Rs.15,000 due on 19 Dec 2026.", now - 3 * day, isRead = false),
            enricher.enrich(106, 5, "VK-OFFERS-P", null, "Flat 60% OFF mega festive sale! Shop now at shop.example.com", now - 4 * day, isRead = true),
            enricher.enrich(107, 6, "+919000000099", null, "Airtel Warning: SPAM | Claim instant loan http://bit.ly/fake-kyc-urgent", now - 5 * day, isRead = true),
        )
    }

    companion object {
        private const val SYNC_BATCH_SIZE = 500
        private const val KEY_USING_DEMO_DATA = "using_demo_data"
        private const val KEY_DISMISSED_DIGEST = "dismissed_digest_ids"
        private const val KEY_FINANCE_LOCK = "finance_biometric_lock"
        private const val KEY_HYGIENE_OTP_HOURS = "hygiene_otp_hours"
        private const val KEY_HYGIENE_PROMO_DAYS = "hygiene_promo_days"
        private const val KEY_HYGIENE_SPAM_DAYS = "hygiene_spam_days"
    }
}
