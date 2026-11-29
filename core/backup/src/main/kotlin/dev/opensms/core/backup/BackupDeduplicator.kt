package dev.opensms.core.backup

import java.security.MessageDigest

/**
 * Idempotent deduplicating restore helper.
 * Computes a deterministic fingerprint from normalized address, timestamp, and SHA-256(body)
 * so restoring over an existing inbox or resuming an interrupted restore never duplicates SMS.
 */
object BackupDeduplicator {
    fun fingerprint(address: String, timestampMillis: Long, body: String): String {
        val normalizedAddress = address.trim().uppercase()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$normalizedAddress|$timestampMillis|$body".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun filterNewRecords(
        incoming: List<BackupSmsRecord>,
        existingFingerprints: Set<String>,
    ): Pair<List<BackupSmsRecord>, RestoreSummary> {
        val seen = existingFingerprints.toMutableSet()
        val toImport = mutableListOf<BackupSmsRecord>()
        var skipped = 0

        for (record in incoming) {
            val fp = fingerprint(record.address, record.timestampMillis, record.body)
            if (seen.add(fp)) {
                toImport += record
            } else {
                skipped++
            }
        }

        val summary = RestoreSummary(
            totalInArchive = incoming.size,
            importedCount = toImport.size,
            skippedDuplicates = skipped,
        )
        return toImport to summary
    }
}
