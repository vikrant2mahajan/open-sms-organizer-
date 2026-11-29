package dev.opensms.core.search

object EmbeddedSearchSchema {
    val statements: List<String> = listOf(
        """
        CREATE TABLE IF NOT EXISTS sms_documents (
            id INTEGER PRIMARY KEY,
            thread_id INTEGER NOT NULL,
            address TEXT NOT NULL,
            normalized_entity TEXT NOT NULL,
            contact_name TEXT,
            body TEXT NOT NULL,
            timestamp_millis INTEGER NOT NULL,
            is_incoming INTEGER NOT NULL DEFAULT 1,
            is_read INTEGER NOT NULL DEFAULT 0,
            is_starred INTEGER NOT NULL DEFAULT 0,
            is_archived INTEGER NOT NULL DEFAULT 0,
            sim_slot INTEGER NOT NULL DEFAULT 0,
            has_attachments INTEGER NOT NULL DEFAULT 0,
            category TEXT NOT NULL,
            category_confidence REAL NOT NULL DEFAULT 1.0,
            otp_code TEXT,
            otp_context TEXT,
            otp_amount TEXT,
            otp_high_risk INTEGER NOT NULL DEFAULT 0,
            phishing_risk TEXT NOT NULL DEFAULT 'NONE',
            tx_type TEXT,
            tx_amount REAL,
            tx_currency TEXT,
            tx_institution TEXT,
            tx_account_last4 TEXT,
            tx_merchant TEXT,
            tx_expense_category TEXT,
            tx_balance REAL,
            tx_is_self_transfer INTEGER NOT NULL DEFAULT 0,
            reminder_id TEXT,
            reminder_type TEXT,
            reminder_title TEXT,
            reminder_ref TEXT,
            reminder_amount REAL,
            reminder_due_date TEXT,
            reminder_action TEXT,
            reminder_completed INTEGER NOT NULL DEFAULT 0
        )
        """.trimIndent(),
        "CREATE INDEX IF NOT EXISTS idx_sms_timestamp ON sms_documents(timestamp_millis DESC)",
        "CREATE INDEX IF NOT EXISTS idx_sms_category ON sms_documents(category, timestamp_millis DESC)",
        "CREATE INDEX IF NOT EXISTS idx_sms_entity ON sms_documents(normalized_entity, timestamp_millis DESC)",
        "CREATE INDEX IF NOT EXISTS idx_sms_flags ON sms_documents(is_read, is_starred, is_archived)",
        "CREATE INDEX IF NOT EXISTS idx_sms_finance ON sms_documents(tx_type, tx_expense_category, tx_account_last4, timestamp_millis DESC)",
        """
        CREATE VIRTUAL TABLE IF NOT EXISTS sms_fts USING fts5(
            body,
            contact_name,
            address,
            normalized_entity,
            tx_merchant,
            tx_institution,
            reminder_title,
            reminder_ref,
            content='sms_documents',
            content_rowid='id',
            tokenize='unicode61'
        )
        """.trimIndent(),
        """
        CREATE TRIGGER IF NOT EXISTS sms_documents_ai AFTER INSERT ON sms_documents BEGIN
            INSERT INTO sms_fts(rowid, body, contact_name, address, normalized_entity, tx_merchant, tx_institution, reminder_title, reminder_ref)
            VALUES (new.id, new.body, coalesce(new.contact_name,''), new.address, new.normalized_entity, coalesce(new.tx_merchant,''), coalesce(new.tx_institution,''), coalesce(new.reminder_title,''), coalesce(new.reminder_ref,''));
        END
        """.trimIndent(),
        """
        CREATE TRIGGER IF NOT EXISTS sms_documents_ad AFTER DELETE ON sms_documents BEGIN
            INSERT INTO sms_fts(sms_fts, rowid, body, contact_name, address, normalized_entity, tx_merchant, tx_institution, reminder_title, reminder_ref)
            VALUES ('delete', old.id, old.body, coalesce(old.contact_name,''), old.address, old.normalized_entity, coalesce(old.tx_merchant,''), coalesce(old.tx_institution,''), coalesce(old.reminder_title,''), coalesce(old.reminder_ref,''));
        END
        """.trimIndent(),
        """
        CREATE TRIGGER IF NOT EXISTS sms_documents_au AFTER UPDATE ON sms_documents BEGIN
            INSERT INTO sms_fts(sms_fts, rowid, body, contact_name, address, normalized_entity, tx_merchant, tx_institution, reminder_title, reminder_ref)
            VALUES ('delete', old.id, old.body, coalesce(old.contact_name,''), old.address, old.normalized_entity, coalesce(old.tx_merchant,''), coalesce(old.tx_institution,''), coalesce(old.reminder_title,''), coalesce(old.reminder_ref,''));
            INSERT INTO sms_fts(rowid, body, contact_name, address, normalized_entity, tx_merchant, tx_institution, reminder_title, reminder_ref)
            VALUES (new.id, new.body, coalesce(new.contact_name,''), new.address, new.normalized_entity, coalesce(new.tx_merchant,''), coalesce(new.tx_institution,''), coalesce(new.reminder_title,''), coalesce(new.reminder_ref,''));
        END
        """.trimIndent(),
    )
}
