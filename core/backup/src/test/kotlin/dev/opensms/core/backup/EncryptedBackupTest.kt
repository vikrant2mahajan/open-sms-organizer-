package dev.opensms.core.backup

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import javax.crypto.AEADBadTagException

class EncryptedBackupTest {
    // Use lower KDF iterations in unit tests for speed while exercising identical PBKDF2 + AES-256-GCM codepath.
    private val engine = EncryptedBackupEngine(kdfIterations = 10_000)

    @Test
    fun `encrypts and decrypts archive round-trip and rejects wrong passphrase`() {
        val archive = BackupArchive(
            exportedAtMillis = 1_760_000_000_000L,
            messages = listOf(
                BackupSmsRecord(
                    address = "AD-HDFCBK-S",
                    body = "Spent Rs.500 at Swiggy",
                    timestampMillis = 1_760_000_000_000L,
                    isStarred = true,
                ),
            ),
            userCategoryOverrides = mapOf("HDFC Bank" to "TRANSACTION"),
            blockedSenders = setOf("+919000000099"),
        )

        val encrypted = engine.exportEncrypted(archive, "correct-horse-battery".toCharArray())
        val restored = engine.importEncrypted(encrypted, "correct-horse-battery".toCharArray())

        assertEquals(archive, restored)
        assertThrows(AEADBadTagException::class.java) {
            engine.importEncrypted(encrypted, "wrong-passphrase".toCharArray())
        }
    }

    @Test
    fun `deduplicator skips existing and intra-archive duplicates idempotently`() {
        val existing = BackupSmsRecord("AD-HDFCBK-S", "Spent Rs.500", 1000L)
        val fresh = BackupSmsRecord("+919876543210", "See you at 6", 2000L)
        val existingSet = setOf(BackupDeduplicator.fingerprint(existing.address, existing.timestampMillis, existing.body))

        val (toImport, summary) = BackupDeduplicator.filterNewRecords(
            incoming = listOf(existing, fresh, fresh),
            existingFingerprints = existingSet,
        )

        assertEquals(1, toImport.size)
        assertEquals(fresh, toImport.first())
        assertEquals(3, summary.totalInArchive)
        assertEquals(1, summary.importedCount)
        assertEquals(2, summary.skippedDuplicates)
    }
}
