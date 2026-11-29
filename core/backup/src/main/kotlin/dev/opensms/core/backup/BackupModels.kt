package dev.opensms.core.backup

import dev.opensms.core.model.SmsCategory
import dev.opensms.core.model.SmsMessage
import kotlinx.serialization.Serializable

@Serializable
data class BackupArchive(
    val formatVersion: Int = 1,
    val exportedAtMillis: Long,
    val appVersion: String = "0.2.0-alpha",
    val messages: List<BackupSmsRecord>,
    val userCategoryOverrides: Map<String, String> = emptyMap(),
    val blockedSenders: Set<String> = emptySet(),
)

@Serializable
data class BackupSmsRecord(
    val address: String,
    val body: String,
    val timestampMillis: Long,
    val isIncoming: Boolean = true,
    val isRead: Boolean = true,
    val isStarred: Boolean = false,
    val isArchived: Boolean = false,
    val simSlot: Int = 0,
    val category: String = SmsCategory.PERSONAL.name,
) {
    companion object {
        fun fromSmsMessage(msg: SmsMessage): BackupSmsRecord = BackupSmsRecord(
            address = msg.address,
            body = msg.body,
            timestampMillis = msg.timestampMillis,
            isIncoming = msg.isIncoming,
            isRead = msg.isRead,
            isStarred = msg.isStarred,
            isArchived = msg.isArchived,
            simSlot = msg.simSlot,
            category = msg.category.name,
        )
    }
}

data class RestoreSummary(
    val totalInArchive: Int,
    val importedCount: Int,
    val skippedDuplicates: Int,
    val failedCount: Int = 0,
)
