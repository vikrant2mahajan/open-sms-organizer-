# Open SMS

An open-source, 100% on-device, privacy-first Android SMS/MMS organizer designed for 2026 — built as a clean, minimalist successor to Microsoft SMS Organizer.

## Highlights

- **Zero `INTERNET` permission** in the core FOSS build — all classification, search indexing, expense analytics, and phishing inspection run 100% locally.
- **Content-First Smart Classification (`:core:classifier`)** — correctly separates Personal, Transactions (with OTPs/bank spends on `-S` DLT headers), Promotions, and Spam (including carrier spam warnings).
- **Privacy-Safe OTP & Phishing Protection (`:core:parser`)** — extracts 4–8 digit OTPs, marks clipboard entries `EXTRA_IS_SENSITIVE`, redacts lock-screen notifications (`VISIBILITY_PRIVATE`), and flags suspicious/shortened URLs and KYC/loan scams locally.
- **Central Embedded Search Store (`:core:search`)** — SQLite + **FTS5 BM25** full-text index + B-tree faceted filters (`sender`, `entity`, `category`, `date`, `OTP`, `expense category`, `account last-4`) with deterministic NL-to-SQL **Answer Cards** (`"How much did I spend on HDFC last month?"`, `"OTPs from today"`, `"LIC policy number"`) and a plug-in `LocalLlmSynthesizer` interface for optional on-device SLM synthesis.
- **Modern Expense Dashboard** — 12-category auto-classification, Month-on-Month spend trend charts, masked-by-default balances, spend-spike & duplicate-charge insights, and CSV export.
- **Jetpack Glance Prioritized Digest Widget** — surfaces high-signal SMS (fresh OTPs, unread Personal, upcoming Reminders, masked Financial alerts) right on the home screen.

## Project Architecture

| Module | Purpose |
| :--- | :--- |
| `:core:model` | Shared immutable domain models (SMS, OTP, Phishing, Finance, Reminders, Search, Analytics, Digest). |
| `:core:parser` | Sender/DLT normalization, OTP extractor, local Phishing URL inspector, Finance parser (12 categories), and Reminder extractor. |
| `:core:classifier` | Content-first deterministic classifier, `SmsEnricher`, opt-in `SmsHygieneEngine`, and custom category rules. |
| `:core:search` | SQLite FTS5 BM25 + faceted search store, NL-to-SQL `LocalQueryPlanner`, Month-on-Month `ExpenseDashboard`, CSV exporter, and `DigestPrioritizer`. |
| `:core:backup` | AES-256-GCM + PBKDF2 encrypted `.opensms.enc` backup/restore and idempotent `BackupDeduplicator`. |
| `:app` | Android Default SMS (`ROLE_SMS`) receivers, Android-native SQLite FTS5 store, Biometric Finance Lock, `WorkManager` hygiene worker, Material 3 Compose UI (`Inbox`, `Conversation`, `Search`, `Expenses`, `Reminders`, `Settings`), and interactive Jetpack Glance digest widget. |

See [`REQUIREMENTS.md`](REQUIREMENTS.md) for the complete 2026 product requirements document.

## Building & Testing

### Run Core Engine & SQLite FTS5 Tests (JVM — no Android SDK required)

```bash
./gradlew :core:model:test :core:parser:test :core:classifier:test :core:search:test
```

### Build Full Android Debug APK (requires Android SDK / `ANDROID_HOME`)

```bash
./gradlew :app:assembleDebug
```

## License

GPL-3.0-or-later