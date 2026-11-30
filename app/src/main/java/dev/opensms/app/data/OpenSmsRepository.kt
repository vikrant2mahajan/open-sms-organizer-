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
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import dev.opensms.core.backup.BackupArchive
import dev.opensms.core.backup.BackupDeduplicator
import dev.opensms.core.backup.BackupSmsRecord
import dev.opensms.core.backup.EncryptedBackupEngine
import dev.opensms.core.backup.RestoreSummary
import dev.opensms.core.classifier.HygienePolicy
import dev.opensms.core.classifier.SmsClassifier
import dev.opensms.core.classifier.SmsEnricher
import dev.opensms.core.classifier.SmsHygieneEngine
import dev.opensms.core.model.DigestCard
import dev.opensms.core.model.ExpenseDashboard
import dev.opensms.core.model.SearchFilter
import dev.opensms.core.model.SearchResponse
import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage
import dev.opensms.core.search.LocalQueryPlanner
import java.io.File

data class SimOption(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
)

/**
 * Synchronizes Android's authoritative Telephony provider into Open SMS's native
 * Android SQLite FTS5 search index, and orchestrates Phase 2 features:
 * reply/send, encrypted backups, opt-in hygiene cleanup, and Glance widget state.
 */
class OpenSmsRepository(
    private val context: Context,
) {
    private val store: AndroidEmbeddedSearchStore by lazy { AndroidEmbeddedSearchStore(context) }
    private val queryPlanner: LocalQueryPlanner by lazy { LocalQueryPlanner(store) }
    private val backupEngine = EncryptedBackupEngine()
    private val prefs by lazy { context.getSharedPreferences("opensms_prefs", Context.MODE_PRIVATE) }

    private fun buildEnricher(): SmsEnricher =
        SmsEnricher(
            classifier = SmsClassifier(
                userOverrides = getSenderOverrides(),
                blockedSenders = getBlockedSenders(),
            ),
        )

    fun hasReadSmsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasReadContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun queryContacts(query: String, limit: Int = 25): List<ContactEntry> {
        if (!hasReadContactsPermission()) return emptyList()
        val trimmed = query.trim()
        val results = mutableListOf<ContactEntry>()
        val seenNumbers = mutableSetOf<String>()
        runCatching {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            val selection: String?
            val selectionArgs: Array<String>?
            if (trimmed.isNotEmpty()) {
                selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ? OR ${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ?"
                val like = "%$trimmed%"
                selectionArgs = arrayOf(like, like)
            } else {
                selection = null
                selectionArgs = null
            }
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
            )?.use { cursor ->
                val idxName = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val idxNum = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && results.size < limit) {
                    val name = if (idxName >= 0) cursor.getString(idxName).orEmpty().trim() else ""
                    val rawNumber = if (idxNum >= 0) cursor.getString(idxNum).orEmpty().trim() else ""
                    if (name.isBlank() || rawNumber.isBlank()) continue
                    val normalized = rawNumber.filter { it.isDigit() || it == '+' }
                    if (normalized.isNotBlank() && seenNumbers.add(normalized)) {
                        results += ContactEntry(name = name, phoneNumber = rawNumber)
                    }
                }
            }
        }
        return results
    }

    fun getAppearanceSettings(): AppAppearanceSettings {
        val theme = prefs.getString(KEY_THEME_MODE, null)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM
        val font = prefs.getString(KEY_FONT_SCALE, null)
            ?.let { runCatching { FontScalePreset.valueOf(it) }.getOrNull() }
            ?: FontScalePreset.MEDIUM
        val swipeRight = prefs.getString(KEY_SWIPE_RIGHT, null)
            ?.let { runCatching { SwipeAction.valueOf(it) }.getOrNull() }
            ?: SwipeAction.ARCHIVE
        val swipeLeft = prefs.getString(KEY_SWIPE_LEFT, null)
            ?.let { runCatching { SwipeAction.valueOf(it) }.getOrNull() }
            ?: SwipeAction.DELETE
        val showSmartDigest = prefs.getBoolean(KEY_SHOW_SMART_DIGEST, true)
        return AppAppearanceSettings(
            themeMode = theme,
            fontScale = font,
            swipeRightAction = swipeRight,
            swipeLeftAction = swipeLeft,
            showSmartDigest = showSmartDigest,
        )
    }

    fun saveAppearanceSettings(settings: AppAppearanceSettings) {
        prefs.edit()
            .putString(KEY_THEME_MODE, settings.themeMode.name)
            .putString(KEY_FONT_SCALE, settings.fontScale.name)
            .putString(KEY_SWIPE_RIGHT, settings.swipeRightAction.name)
            .putString(KEY_SWIPE_LEFT, settings.swipeLeftAction.name)
            .putBoolean(KEY_SHOW_SMART_DIGEST, settings.showSmartDigest)
            .apply()
    }

    fun indexModeName(): String = store.indexMode.name

    fun getActiveSims(): List<SimOption> = runCatching {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val sm = context.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        sm.activeSubscriptionInfoList.orEmpty().map { info ->
            val label = info.displayName?.toString()?.takeIf { it.isNotBlank() }
                ?: info.carrierName?.toString()?.takeIf { it.isNotBlank() }
                ?: "SIM ${info.simSlotIndex + 1}"
            SimOption(
                subscriptionId = info.subscriptionId,
                slotIndex = info.simSlotIndex,
                displayName = "SIM ${info.simSlotIndex + 1} · $label",
            )
        }.sortedBy { it.slotIndex }
    }.getOrDefault(emptyList())

    fun syncFromTelephony(onProgress: ((indexed: Int, total: Int) -> Unit)? = null): List<SmsMessage> {
        val hasReadSms = hasReadSmsPermission()
        val enricher = buildEnricher()
        val starredIds = getStarredMessageIds()
        val archivedThreads = getArchivedThreadIds()

        if (!hasReadSms) {
            val demo = sampleMessages(enricher).map {
                it.copy(
                    isStarred = it.id in starredIds,
                    isArchived = it.threadId in archivedThreads,
                )
            }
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
                    isStarred = id in starredIds,
                    isArchived = threadId in archivedThreads,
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

    fun ingestIncomingSms(
        id: Long,
        threadId: Long,
        address: String,
        body: String,
        timestampMillis: Long,
        simSlot: Int = 0,
    ): SmsMessage {
        val enricher = buildEnricher()
        val hasReadContacts = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
        val contactName = if (hasReadContacts && address.isNotBlank()) lookupContactName(address) else null
        val enriched = enricher.enrich(
            id = id,
            threadId = threadId,
            rawAddress = address,
            contactName = contactName,
            body = body,
            timestampMillis = timestampMillis,
            isIncoming = true,
            isRead = false,
            simSlot = simSlot,
        )
        runCatching { store.upsert(enriched) }
        return enriched
    }

    fun markMessageRead(messageId: Long) {
        val existing = store.search(SearchFilter(limit = 2000)).firstOrNull { it.id == messageId }
        if (existing != null && !existing.isRead) {
            store.upsert(existing.copy(isRead = true))
        }
        runCatching {
            val values = ContentValues().apply { put(Telephony.Sms.READ, 1) }
            context.contentResolver.update(
                Telephony.Sms.CONTENT_URI,
                values,
                "${Telephony.Sms._ID} = ?",
                arrayOf(messageId.toString()),
            )
        }
    }

    fun markThreadRead(threadId: Long, isRead: Boolean = true) {
        val threadMsgs = getThreadMessages(threadId)
        if (threadMsgs.isNotEmpty()) {
            store.upsertAll(threadMsgs.map { it.copy(isRead = isRead) })
        }
        runCatching {
            val values = ContentValues().apply { put(Telephony.Sms.READ, if (isRead) 1 else 0) }
            context.contentResolver.update(
                Telephony.Sms.CONTENT_URI,
                values,
                "${Telephony.Sms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
            )
        }
    }

    fun getPinnedThreadIds(): Set<Long> =
        prefs.getStringSet(KEY_PINNED_THREADS, emptySet())
            .orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .toSet()

    fun togglePinThread(threadId: Long): Boolean {
        val current = getPinnedThreadIds().toMutableSet()
        val pinned = if (threadId in current) {
            current.remove(threadId)
            false
        } else {
            current.add(threadId)
            true
        }
        prefs.edit().putStringSet(KEY_PINNED_THREADS, current.map { it.toString() }.toSet()).apply()
        return pinned
    }

    fun getStarredMessageIds(): Set<Long> =
        prefs.getStringSet(KEY_STARRED_MESSAGES, emptySet())
            .orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .toSet()

    fun toggleStarMessage(messageId: Long): Boolean {
        val current = getStarredMessageIds().toMutableSet()
        val starred = if (messageId in current) {
            current.remove(messageId)
            false
        } else {
            current.add(messageId)
            true
        }
        prefs.edit().putStringSet(KEY_STARRED_MESSAGES, current.map { it.toString() }.toSet()).apply()
        val existing = store.search(SearchFilter(limit = 2000)).firstOrNull { it.id == messageId }
        if (existing != null) {
            store.upsert(existing.copy(isStarred = starred))
        }
        return starred
    }

    fun getArchivedThreadIds(): Set<Long> =
        prefs.getStringSet(KEY_ARCHIVED_THREADS, emptySet())
            .orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .toSet()

    fun toggleArchiveThread(threadId: Long): Boolean {
        val current = getArchivedThreadIds().toMutableSet()
        val archived = if (threadId in current) {
            current.remove(threadId)
            false
        } else {
            current.add(threadId)
            true
        }
        prefs.edit().putStringSet(KEY_ARCHIVED_THREADS, current.map { it.toString() }.toSet()).apply()
        val threadMsgs = getThreadMessages(threadId)
        if (threadMsgs.isNotEmpty()) {
            store.upsertAll(threadMsgs.map { it.copy(isArchived = archived) })
        }
        return archived
    }

    fun deleteThread(threadId: Long): Int {
        val threadMsgs = getThreadMessages(threadId)
        threadMsgs.forEach { store.delete(it.id) }
        return runCatching {
            context.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
            )
        }.getOrDefault(0)
    }

    fun deleteThreads(threadIds: Set<Long>): Int =
        threadIds.sumOf { deleteThread(it) }

    fun getSenderOverrides(): Map<String, SmsCategory> =
        prefs.getStringSet(KEY_SENDER_OVERRIDES, emptySet())
            .orEmpty()
            .mapNotNull { entry ->
                val idx = entry.lastIndexOf('=')
                if (idx <= 0) return@mapNotNull null
                val key = entry.substring(0, idx).uppercase()
                val cat = runCatching { SmsCategory.valueOf(entry.substring(idx + 1)) }.getOrNull()
                    ?: return@mapNotNull null
                key to cat
            }.toMap()

    fun getBlockedSenders(): Set<String> =
        prefs.getStringSet(KEY_BLOCKED_SENDERS, emptySet())
            .orEmpty()
            .map { it.uppercase() }
            .toSet()

    fun setSenderCategoryOverride(senderKey: String, category: SmsCategory) {
        val normalizedKey = senderKey.trim().uppercase()
        if (normalizedKey.isEmpty()) return

        val blocked = getBlockedSenders().toMutableSet()
        val overrides = getSenderOverrides().toMutableMap()
        if (category == SmsCategory.SPAM) {
            blocked.add(normalizedKey)
            overrides.remove(normalizedKey)
        } else {
            blocked.remove(normalizedKey)
            overrides[normalizedKey] = category
        }
        prefs.edit()
            .putStringSet(KEY_BLOCKED_SENDERS, blocked)
            .putStringSet(KEY_SENDER_OVERRIDES, overrides.entries.map { "${it.key}=${it.value.name}" }.toSet())
            .apply()

        val enricher = buildEnricher()
        val affected = store.search(SearchFilter(limit = 5000)).filter {
            it.address.equals(normalizedKey, ignoreCase = true) ||
                it.normalizedEntity.equals(normalizedKey, ignoreCase = true)
        }
        if (affected.isNotEmpty()) {
            val reEnriched = affected.map { msg ->
                enricher.enrich(
                    id = msg.id,
                    threadId = msg.threadId,
                    rawAddress = msg.address,
                    contactName = msg.contactName,
                    body = msg.body,
                    timestampMillis = msg.timestampMillis,
                    isIncoming = msg.isIncoming,
                    isRead = msg.isRead,
                    isStarred = msg.isStarred,
                    isArchived = msg.isArchived,
                    simSlot = msg.simSlot,
                    hasAttachments = msg.hasAttachments,
                )
            }
            store.upsertAll(reEnriched)
        }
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
        store.search(SearchFilter(limit = 2000))
            .filter { it.threadId == threadId }
            .sortedBy { it.timestampMillis }

    fun sendReply(
        address: String,
        threadId: Long,
        body: String,
        subscriptionId: Int? = null,
    ): SmsMessage {
        val trimmed = body.trim()
        val hasSendSms = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS,
        ) == PackageManager.PERMISSION_GRANTED

        val resolvedThreadId = if (threadId > 0L) {
            threadId
        } else {
            runCatching { Telephony.Threads.getOrCreateThreadId(context, address) }
                .getOrElse { address.hashCode().toLong() }
        }

        if (hasSendSms && address.isNotBlank() && trimmed.isNotEmpty()) {
            val smsManager = resolveSmsManager(subscriptionId)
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
        val outgoing = buildEnricher().enrich(
            id = now,
            threadId = resolvedThreadId,
            rawAddress = address,
            contactName = lookupContactName(address),
            body = trimmed,
            timestampMillis = now,
            isIncoming = false,
            isRead = true,
        )
        store.upsert(outgoing)
        return outgoing
    }

    @Suppress("DEPRECATION")
    private fun resolveSmsManager(subscriptionId: Int?): SmsManager {
        if (subscriptionId != null && subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java).createForSubscriptionId(subscriptionId)
            } else {
                SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
            }
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            SmsManager.getDefault()
        }
    }

    fun deleteMessagePermanently(messageId: Long): Int {
        store.delete(messageId)
        return runCatching {
            context.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms._ID} = ?",
                arrayOf(messageId.toString()),
            )
        }.getOrDefault(0)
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

    fun previewHygieneCleanupCount(
        policy: HygienePolicy = getHygienePolicy(),
        nowMillis: Long = System.currentTimeMillis(),
    ): Int {
        val all = store.search(SearchFilter(limit = 5000))
        return SmsHygieneEngine.findCleanupCandidates(all, policy, nowMillis).size
    }

    fun runHygieneCleanup(nowMillis: Long = System.currentTimeMillis()): HygieneRunResult {
        val policy = getHygienePolicy()
        val all = store.search(SearchFilter(limit = 5000))
        val candidates = SmsHygieneEngine.findCleanupCandidates(all, policy, nowMillis)
        var systemRows = 0
        candidates.forEach { systemRows += deleteMessagePermanently(it.messageId) }
        return HygieneRunResult(removedCount = candidates.size, systemDeletedRows = systemRows)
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
        val enricher = buildEnricher()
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

    private fun sampleMessages(enricher: SmsEnricher): List<SmsMessage> {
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
        private const val KEY_PINNED_THREADS = "pinned_thread_ids"
        private const val KEY_STARRED_MESSAGES = "starred_message_ids"
        private const val KEY_ARCHIVED_THREADS = "archived_thread_ids"
        private const val KEY_SENDER_OVERRIDES = "sender_category_overrides"
        private const val KEY_BLOCKED_SENDERS = "blocked_senders"
        private const val KEY_FINANCE_LOCK = "finance_biometric_lock"
        private const val KEY_HYGIENE_OTP_HOURS = "hygiene_otp_hours"
        private const val KEY_HYGIENE_PROMO_DAYS = "hygiene_promo_days"
        private const val KEY_HYGIENE_SPAM_DAYS = "hygiene_spam_days"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_FONT_SCALE = "font_scale"
        private const val KEY_SWIPE_RIGHT = "swipe_right_action"
        private const val KEY_SWIPE_LEFT = "swipe_left_action"
        private const val KEY_SHOW_SMART_DIGEST = "show_smart_digest"
    }
}
