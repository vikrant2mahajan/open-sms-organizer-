# Open SMS — Product Requirements Document (PRD)

> **Status:** Draft v2.0 (2026 Edition — Refined & Peer-Reviewed)  
> **App Name:** **Open SMS**  
> **Repository:** `vikrant2mahajan/open-sms-organizer-`  
> **Approach:** Clean-room, open-source Android SMS/MMS client inspired by the best ideas of Microsoft SMS Organizer (which began sunsetting in 2026), redesigned from the ground up with a minimalist 2026 Material 3 UX, strict privacy-by-default engineering, and modern Android 15/16+ platform standards.

---

## 1. Vision & Design Philosophy

Microsoft SMS Organizer proved that an SMS inbox can be calm and useful instead of noisy. **Open SMS** carries that mission forward as a fast, modern, open-source Android app—shedding legacy clutter and elevating security, reliability, and visual craft.

### Core Principles
1. **Minimalist, Calm 2026 UX:** Breathable Material 3 layout, clear hierarchy, quiet defaults for noise (promotions & spam), zero bloat, and adaptive layouts across phones, foldables, and tablets.
2. **100% On-Device Intelligence:** Classification, OTP detection, phishing link checks, reminders, and financial parsing run locally. Message content is **never** sent to any server (the only optional network transfer is user-initiated, client-side-encrypted backup to a user-chosen destination).
3. **FOSS & Zero Telemetry:** No ads, no trackers, no analytics, no account required. Core builds require no `INTERNET` permission and support reproducible F-Droid builds.
4. **System-Native Reliability:** Android's Telephony provider (`content://sms`, `content://mms`) is the single source of truth; Open SMS's local database is a rebuildable, idempotently synced index so user messages are never trapped or corrupted.

---

## 2. Explicit Non-Goals (What We Intentionally Cut)

To keep **Open SMS** fast, clean, and maintainable, the following legacy or out-of-scope features are **excluded**:
- **No Offers / Deals / Coupon Hub:** Feels ad-like and adds clutter.
- **No Live Train GPS Tracker / Third-Party Travel Portals:** Out of scope for a focused messaging client.
- **No Legacy UI Toggles:** No "Classic vs. New UX", "Swap menu bar positions", or "Invite friends" prompts.
- **No Message Signatures:** Dated SMS convention that adds settings noise.
- **No Theme Proliferation:** Support System, Light, Dark, Pure AMOLED Black, and Material You Dynamic Color—not dozens of custom skins.
- **No RCS:** Android does not provide a public third-party API for Google/carrier RCS. Open SMS is an SMS/MMS client and communicates this clearly.

---

## 3. Information Architecture & 2026 Minimalist UX

### Navigation Structure
- **Bottom Navigation Bar:**
  - **Messages** (default home)
  - **Reminders** (optional—can be hidden in Settings for a pure minimalist inbox)
  - **Finance** (optional—can be hidden in Settings for a pure minimalist inbox)
- **Messages Home:**
  - **Top Bar:** Prominent pill-style **Search** bar (or instant search icon) + minimal 3-dot overflow menu (`Mark All As Read`, `Archive`, `Blocked`, `Settings`; `Rebuild message index` placed in Settings/Troubleshooting rather than daily chrome).
  - **Filter Chip Row:** Horizontal, clean filter chips:
    - Primary categories: **All**, **Personal**, **Transactions**, **Promotions** (with subtle unread indicator dots).
    - Quick state chips: **Unread** and **Starred** (one-tap filters—not buried inside an overflow menu).
  - **Thread List:** Clean spacing, circular avatar (contact photo, monogram, or `#` for unsaved numbers), sender name, concise 2-line preview, relative timestamp, unread count pill, and subtle SIM badge on dual-SIM devices.
  - **Floating Action Button:** Single clean Compose FAB.
- **Conversation View:**
  - Distraction-free chat bubbles with clear typography and generous breathing room.
  - **Inline Parsed Cards (Collapsible):** For OTPs, transactions, bills, or deliveries, show a clean, compact action chip/card directly on the message (e.g., `Copy OTP`, `₹1,250 · Card XX1234`, `Due 19 Dec · Add to Calendar`) while keeping the full raw SMS immediately readable.
- **Adaptive & Accessible Layouts:**
  - Phone: standard list → detail navigation with Android predictive back and edge-to-edge insets.
  - Tablets & Foldables: Material 3 adaptive **two-pane list-detail** layout with hinge/fold awareness.
  - Full TalkBack semantics, WCAG 2.1 AA contrast, dynamic font scaling (`sp`), RTL layout support, and keyboard navigation.

---

## 4. Feature Roadmap Overview

| Feature Area | Priority | Target Phase |
|---|---|---|
| Default SMS/MMS Client, Dual-SIM & Authoritative Telephony Sync | P0 (Must-have) | Phase 1 (MVP) |
| Minimalist Inbox (All / Personal / Transactions / Promotions + Unread / Starred) | P0 (Must-have) | Phase 1 (MVP) |
| Privacy-Safe OTP Detection, Lock-Screen Redaction & Quick Copy | P0 (Must-have) | Phase 1 (MVP) |
| Local Phishing Link Warnings & Carrier/Heuristic Spam Blocking | P0 (Must-have) | Phase 1 (MVP) |
| Instant Full-Text Search (FTS5) & Minimalist Material 3 Theme | P0 (Must-have) | Phase 1 (MVP) |
| Opt-In Auto-Delete Hygiene Rules (with Dry-Run & Confidence Guard) | P1 (High) | Phase 2 (v1.0) |
| Source-Linked Reminders (Bills, Policies, Travel, Deliveries, Custom) | P1 (High) | Phase 2 (v1.0) |
| Modern Expense & Finance Dashboard (Classification, MoM Charts, Insights, Lock) | P1 (High) | Phase 2 (v1.0) |
| Smart Local Queries (Natural-Language-to-SQL Answer Cards over Embedded DB) | P1 (High) | Phase 2 (v1.0) |
| Encrypted Local Backup, Resilient Restore & Open XML/JSON Export | P1 (High) | Phase 2 (v1.0) |
| Optional DLT Display Grouping & Adaptive Tablet/Foldable Layout | P1 (High) | Phase 2 (v1.0) |
| Jetpack Glance Prioritized SMS Digest Widget (Carousel & Quick Actions) | P1 (High) | Phase 2 (v1.0) |
| Optional On-Device Embedded LLM & Semantic Vector Search (Local RAG) | P2 (Medium) | Phase 3 (v1.5) |
| Opt-In Encrypted Cloud Backup (WebDAV / Nextcloud / Google Drive) | P2 (Medium) | Phase 3 (v1.5) |
| Scheduled SMS (with Explicit Exact-Alarm / Reboot / Retry Semantics) | P2 (Medium) | Phase 3 (v1.5) |
| Community Parser Packs & Multi-Language SMS Parsing | P3 (Expansion) | Phase 4 (v2.0) |

---

## 5. Functional Requirements

### FR-01: Core SMS/MMS Messaging & Telephony Reliability
- **FR-01.1 Default SMS Role Lifecycle:** Request `ROLE_SMS` (`RoleManager` on Android 10+) *before* requesting runtime SMS permissions. Explicitly handle denial, revocation, and role loss (switching cleanly to a read-only banner with a one-tap prompt to restore default status).
- **FR-01.2 Authoritative System Sync:** Treat Android's Telephony provider (`content://sms`, `content://mms`, `content://mms-sms/conversations`) as the **authoritative store** and Room as a **rebuildable index**. Implement idempotent reconciliation triggered by `ContentObserver`, app resume, SIM changes, and restores so missed broadcasts never cause drift.
- **FR-01.3 Reliable Send, MMS & Failure States:**
  - Support standard SMS, concatenated multi-part SMS (tracking per-part `SENT` / `DELIVERED` `PendingIntent` callbacks), and MMS (images, audio, vCards, group MMS).
  - Enforce carrier MMS attachment size limits with automatic image compression before send.
  - Surface clear, actionable failure states (e.g., APN/carrier MMS failure, no signal, SIM unavailable) with one-tap **Retry** and draft preservation.
  - Support **Group Messaging** mode setting: **Bulk SMS** (individual replies) vs. **Group MMS** (group thread).
- **FR-01.4 Dual-SIM / Multi-SIM:** Display SIM badges, support global **Default SIM** and per-thread SIM selection, handle hot-swapped/disabled SIMs gracefully, and allow manual **Phone number (SIM1 / SIM2)** entry when the carrier reports `Unknown`.
- **FR-01.5 Thread & Message Actions:**
  - Thread: Pin, Archive, Mute, Mark Read/Unread, **Mark All As Read**, Block, Multi-select bulk actions.
  - Message: Star (long-press → Star), Copy, Forward, Share, Delete, View Details (raw sender, timestamp, SIM, delivery status).
  - *Delete consistency:* Delete from Telephony provider first; reconcile Room immediately on success (never assume cross-DB atomicity).
- **FR-01.6 Notifications & Quick Replies:** Per-category notification channels (Promotions silent by default), Direct Reply (`RemoteInput`), Mark as Read, and an optional **Show quick replies** toggle for on-device reply chips.

### FR-02: Smart On-Device Inbox Categorization
- **FR-02.1 Hybrid Classification Pipeline:**
  1. **User Overrides (Highest Priority):** Explicit sender/thread category assignments ("Always move sender `X` to `Y`").
  2. **Content-First Signal Extraction:** Detect strong transactional, OTP, bill, or delivery patterns in the body so service headers (e.g., `-S` senders delivering card spends or OTPs) are classified accurately rather than misfiled into Promotions.
  3. **Deterministic Rules Engine:** Contact lookup (saved contacts default to Personal), sender-ID heuristics (alphanumeric headers, India TRAI DLT `-T`/`-S`/`-P`/`-G` suffixes—used as weak signals, never as proof of trust), and curated regex/keyword rules.
  4. **Optional On-Device ML Classifier (Phase 3):** Compact offline **LiteRT** (formerly TFLite) model evaluated against labeled regional fixtures with strict false-positive thresholds and a low-confidence fallback to deterministic rules. *Note: Device-specific APIs like Gemini Nano / AICore may be explored only as optional enhancements, never as required dependencies, preserving F-Droid compatibility.*
- **FR-02.2 Optional DLT Display Grouping:** Because telecom routing splits one institution across multiple operator prefixes (e.g., `AD-BANK-S`, `JM-BANK-S`, `JX-BANK-T`), provide an opt-in **Group by Sender Entity** display mode. Grouping is strictly visual: raw sender IDs remain preserved on every message, reply routing stays separate, and user overrides always win.
- **FR-02.3 Fast Non-Blocking Indexing:** Index existing SMS history in the background on first launch with a subtle progress indicator while keeping the inbox immediately interactive.

### FR-03: Privacy-First OTP Detection & Quick Copy
- **FR-03.1 Accurate Extraction:** Extract 4–8 digit and alphanumeric verification codes across global and regional templates while filtering out false positives (account numbers, amounts, dates, reference IDs).
- **FR-03.2 Lock-Screen & Notification Privacy (Default Safe):**
  - Default OTP notifications to **redacted on the lock screen** (`VISIBILITY_PRIVATE`), respecting Android 15/16 sensitive notification protections.
  - When unlocked, provide a prominent one-tap **Copy OTP** action (marks code as copied with `ClipDescription.EXTRA_IS_SENSITIVE` on Android 13+ so it's masked in clipboard previews) and **Mark as Read**.
  - **No destructive default:** Do **not** auto-delete OTPs upon copy by default (avoiding accidental loss when a code must be re-entered); users may optionally enable delayed cleanup via Message Rules.
- **FR-03.3 In-Thread OTP Chip:** Show a clean one-tap copy chip directly on OTP messages inside the conversation.

### FR-04: Phishing Protection, Spam Blocking & Safe Hygiene Rules
- **FR-04.1 Local Phishing & Link Warning (2026 Essential):**
  - Inspect URLs locally before opening any link from an unknown/unsaved sender.
  - Warn on suspicious indicators: punycode/IDN homographs, IP-literal URLs, known URL shorteners, lookalike banking/government domains, and unsolicited payment/KYC links.
  - Display the full destination URL in a clean confirmation sheet with an option to proceed or cancel—**zero remote URL lookups by default**.
  - Treat all sender IDs (including DLT headers) as potentially spoofable.
- **FR-04.2 Carrier-Tagged & Heuristic Spam Filtering:**
  - Automatically detect carrier-injected spam prefixes (e.g., `"Airtel Warning: SPAM |"`, `"SPAM |"`) and route them out of Personal into **Blocked / Spam** (configurable for saved contacts).
  - Allow blocking by phone number, sender ID, prefix, or custom keyword, with one-tap "Not Spam" recovery.
- **FR-04.3 Opt-In Auto-Delete Hygiene Rules:**
  - Disabled by default; users opt in per category with configurable retention windows:
    - **OTPs:** 24 hours / 3 days / 7 days / 30 days.
    - **Promotions:** 7 days / 30 days / 90 days.
    - **Blocked / Spam:** 7 days / 30 days.
  - **Safety Invariants:** Always exclude **Starred** messages, **Reminder-linked** messages, and **low-confidence** classifications from automatic deletion. Always display a **dry-run preview** ("X messages will be deleted") before enabling or running cleanup.

### FR-05: Source-Linked Reminders & Delivery Cards
- **FR-05.1 On-Device Event Extraction:** Parse SMS locally with confidence scoring to generate optional, source-linked cards for:
  - **Bills & Recurring Payments:** Utility bills, credit card statements, insurance premiums, e-Mandates / UPI Autopay / subscription renewals (biller, policy/account ref, amount, due date).
  - **Travel:** Flights, trains, buses, hotel bookings (PNR/booking ref, date/time, route, seat/coach).
  - **Package Deliveries:** Courier/order delivery alerts and delivery OTPs/tracking numbers (opt-in status link only when user taps).
  - **Appointments & Tickets:** Movies, clinic visits, reservations.
- **FR-05.2 Clean Reminders Hub:** Dedicated tab (hideable in Settings) with **Upcoming** and **History** pills, crisp minimal cards (icon, title, reference, due date, amount, and one contextual action pill like **Pay now**, **Copy PNR**, or **Add to Calendar**), plus a `+` FAB for custom manual reminders. Every auto-extracted card links directly to its source SMS and allows one-tap edit or dismissal.
- **FR-05.3 Reminder Timing:** Use `AlarmManager` (with graceful degradation if exact-alarm permission is not granted) for user-facing due-date alerts, supporting snooze and Mark as Paid/Done.

### FR-06: Modern Personal Finance & Expense Dashboard (Privacy-First)
- **FR-06.1 Structured Financial Parsing:** Extract transactions on-device from bank, credit/debit card, UPI, e-wallet, e-Mandate/autopay, and retirement/PF (e.g., EPFO) SMS:
  - Type (Debit, Credit, Bill Due, Autopay/E-Mandate, Refund, ATM, Balance Update), amount & currency (`₹`, `$`, `€`, `£`, etc.), institution + masked last-4 digits (`BANK XX1234`), merchant/counterparty, timestamp, and reported balance + date (`Avbl bal on 29 Nov`).
- **FR-06.2 Automatic Expense Classification:**
  - Classify every debit into clean, structured categories: **Food & Dining**, **Groceries**, **Travel & Commute**, **Shopping**, **Bills & Utilities**, **Subscriptions & Autopay**, **Health**, **Fuel**, **Rent & EMI**, **Entertainment**, **Transfers / Investments**, and **Other**.
  - Support a local merchant-to-category dictionary (community-extensible) plus one-tap user reclassification that remembers *"Always classify Merchant X as Y"* and automatically excludes internal self-transfers and refunds from net spend.
- **FR-06.3 Minimalist Expense Dashboard & Visual Charts:**
  - **Masked by Default:** Top-level **Show balance / amounts** toggle (OFF by default → displays `*****`), accompanied by an explicit disclaimer (`"Derived from SMS; actuals may vary"`) and last-updated timestamp.
  - **Month-on-Month (MoM) Spend Trend Chart:** Clean bar/line chart comparing monthly spend across the last 6–12 months with percentage delta vs. prior month and 3-month rolling average.
  - **Category Breakdown Chart:** Interactive donut / horizontal-bar chart by category; tapping any slice filters directly to its underlying transactions.
  - **Accounts & Payment Modes:** Grouped list of detected accounts/cards (`BANK XX1234`, `EPFO XX1234`) showing recent-activity dot, last balance update date, spend-by-instrument breakdown (Credit Card vs. UPI/Debit), and tap-to-open account passbook.
  - **Recurring & Autopay Tracker:** Dedicated section listing detected recurring subscriptions, e-Mandates, and EMIs with next expected debit date.
  - **Optional Monthly Budgets & CSV Export:** Set simple monthly total or per-category budget caps with calm progress indicators, and export filtered expenses to CSV for spreadsheets/tax prep.
- **FR-06.4 On-Device Smart Suggestions & Insights:**
  - Generate calm, verifiable, 100% local insights (zero ads, zero financial-product upsells), each linking to source transactions:
    - **Spend Spike Alerts:** e.g., *"Food & Dining is 34% above your 3-month average."*
    - **Duplicate Charge Detection:** e.g., *"Possible duplicate ₹499 debit at Merchant X within 5 minutes."*
    - **Subscription Price-Hike & Renewal Alerts:** e.g., *"Recurring charge for Service Y rose from ₹199 to ₹299"* or *"3 autopay mandates due this week."*
    - **Cycle / Bill Nudges:** e.g., *"Card XX1234 spend is ₹X this cycle; statement due in 5 days."*
    - **Quick Cleanup Prompts:** *"4 uncategorized transactions—tap to classify."*
- **FR-06.5 User Corrections & Deduplication:** Recategorize merchants, add notes, mark/hide self-transfers, merge duplicate alerts (e.g., Bank SMS + UPI SMS for the same payment), and manually add/adjust entries when an SMS was missed.
- **FR-06.6 Finance Privacy Lock & Clear Boundaries:**
  - Optional **Enable security for Finance** toggle (`BiometricPrompt` `BIOMETRIC_STRONG` / device credential) + `FLAG_SECURE` to block screenshots and recents previews in Finance.
  - *Transparency note:* Finance lock protects the Finance tab UI and hides Finance-card previews from search/widgets when locked, while the underlying raw SMS remains accessible in the system SMS store unless the entire app or device is locked.

### FR-07: Central Embedded Search Engine & On-Device LLM ("Ask My Inbox")
An **Elasticsearch-style embedded document & search store** on the device acts as the central query backbone for Search, Inbox filters, Finance aggregations, Reminders, Glance widgets, and the embedded local LLM:
- **FR-07.1 Central Indexed Document Store (On-Device Elasticsearch Equivalent):**
  - Mirror every SMS as a rich, indexed document inside a single native embedded store (**Room/SQLite + FTS5 BM25 + B-tree faceted indexes + optional `sqlite-vec` vector index**, with optional SQLCipher encryption at rest).
  - **Indexed Document Schema & Facets:**
    - *Full-Text (BM25):* `body`, `contact_name`, `raw_sender`, `normalized_entity`, `merchant`, `biller`, `pnr_or_ref`.
    - *Structured Filters & Range Facets:* `timestamp` (date ranges), `classification` (`PERSONAL`, `TRANSACTION`, `PROMOTION`, `SPAM`), `sender`, `normalized_entity`, `sim_slot`, `is_unread`, `is_starred`, `is_archived`, `has_attachments`, `has_otp`, `tx_type`, `amount`, `currency`, `expense_category`, `account_last4`.
    - *Semantic Vectors (Phase 3):* Quantized local embeddings (`sqlite-vec`) for hybrid BM25 + vector retrieval (Reciprocal Rank Fusion).
  - *Consistency Invariant:* Android's Telephony provider remains the authoritative SMS store; the central search store is idempotently synced and fully rebuildable.
- **FR-07.2 Tier 1 — Faceted Full-Text Search (Phase 1):**
  - Sub-100ms BM25 search with composable filter chips (`Date range`, `Classification`, `Sender`, `Unread`, `Starred`, `Has Attachments`, `SIM`) and highlighted matching snippets.
- **FR-07.3 Tier 2 — Structured Query Planner & Exact Answer Cards (Phase 2):**
  - Deterministic NL-to-Query parser translating natural queries (`"HDFC spends last month"`, `"LIC policy number"`, `"upcoming bills"`, `"OTPs from today"`) into exact faceted filters and SQLite aggregations (`SUM`, `COUNT`, `GROUP BY`).
  - Exact math/totals are **always** computed by the search store (never by LLM arithmetic) and shown as Answer Cards with clickable source SMS citations.
- **FR-07.4 Tier 3 — Lightweight Embedded Local LLM Leveraging the Search Store (Phase 3):**
  - **Tool-Calling / Query-Driven Local RAG:** A compact quantized SLM (0.5B–1.7B params via `llama.cpp` GGUF or LiteRT-LM, plus optional AICore/Gemini Nano where available) queries the central search store using structured filters (date, classification, sender, keywords, semantic similarity, aggregations) and synthesizes a concise, natural answer strictly grounded in the retrieved SMS documents—always citing source messages.
  - **On-Demand Model Pack:** Base APK stays lean (<25 MB); users explicitly opt in to download (Wi-Fi, SHA-256 verified) or sideload the local model pack + tiny embedding model (~20–30 MB). Automatically gated by device RAM/thermal state, falling back cleanly to Tier 1 + Tier 2 on lower-spec devices.
  - **Additional Local LLM Assist:** Fallback JSON extraction for unseen bank/bill/scam SMS templates, 1-line thread/widget digest summaries, and offline contextual quick replies.
- **FR-07.5 Privacy Boundary:** All indexing, search, embeddings, and LLM inference run 100% offline. When `Enable security for Finance` is locked, Finance-tagged documents and aggregates are excluded from search and LLM retrieval until authenticated.

### FR-08: Backup, Resilient Restore & Migration
- **FR-08.1 Encrypted Local Backup:** AES-256-GCM encrypted archives (key derived via Argon2id/PBKDF2 from user passphrase) containing SMS, MMS attachments, stars, user rules, reminders, and finance corrections.
- **FR-08.2 Resilient Restore Semantics:**
  - **Duplicate Detection:** Deduplicate messages during restore using normalized address + timestamp window + body/attachment hash.
  - **Metadata Remapping:** Remap app metadata (stars, categories, finance edits, reminders) to the newly assigned Telephony provider `_id`s upon restore.
  - **Attachment Integrity & Interrupt Safety:** Verify attachment checksums and support resumable/idempotent restores if interrupted.
  - **Clear Error Handling:** Explicit feedback for wrong passphrase, corrupted archive, or insufficient storage.
- **FR-08.3 Open Formats & Migration:** Import/export standard SMS XML (compatible with common Android SMS backup tools) and documented JSON. Onboarding clearly explains that existing SMS/MMS are automatically indexed from Android's system database, while RCS chats and another app's private metadata cannot be read automatically.
- **FR-08.4 Optional Encrypted Cloud Backup (Phase 3):** Client-side-encrypted upload to user-chosen storage (WebDAV / Nextcloud / Google Drive `appDataFolder` / SAF folder) with Wi-Fi and charging constraints.

### FR-09: Minimalist Settings & Personalization
Clean, logically grouped Settings screen (no legacy clutter):
- **Status:** `Default SMS app` status indicator & switcher.
- **Appearance:** `Theme` (System / Light / Dark / AMOLED Black) + `Material You Dynamic Color` toggle + `Font size`.
- **Inbox & Navigation:** `Show Reminders tab` toggle, `Show Finance tab` toggle, `Group by sender entity (DLT)` toggle, `Swipe actions` (Tab change vs. Archive / Delete / Mark Read), `Show quick replies`.
- **Rules & Safety:** `Message rules` (auto-delete & custom category rules), `Blocked senders`, `Phishing link warnings`.
- **Messaging & SIM:** `Notifications`, `Default SIM`, `Group Messaging` (Bulk SMS / Group MMS), `Phone number (SIM1 / SIM2)`.
- **Data & Privacy:** `Enable security for Finance`, `Backup & restore`, `Rebuild message index` (troubleshooting).
- **General:** `Language` (Android Per-App Language Preferences), `About` (version, open-source license, GitHub repository & issue tracker).

### FR-10: Scheduled SMS (Phase 3)
- Compose and schedule SMS for a future date/time with explicit delivery semantics:
  - Uses `AlarmManager` (exact alarm when permitted; clearly warns if inexact/Doze delay may apply).
  - Persists schedule queue in Room across device reboots (`BOOT_COMPLETED` rescheduling).
  - Enforces idempotency tokens to prevent duplicate sends on retry/crash, and notifies the user if a scheduled send fails (e.g., airplane mode / SIM missing).

### FR-11: Jetpack Glance Prioritized SMS Digest Widget (Phase 2)
- **FR-11.1 On-Device Prioritization Engine:** Surface only high-signal items on the home screen, ranked by urgency and recency:
  1. Fresh unread **OTPs** (time-bounded, auto-expire from widget after e.g. 10 minutes).
  2. **Urgent / Unread Personal** messages (saved contacts prioritized).
  3. **Upcoming Reminders & Deliveries** (due bills, travel departures, out-for-delivery alerts).
  4. **Key Financial Alerts** (debits/credits/autopay; amounts masked when Finance privacy masking is enabled).
  - Promotions and Blocked/Spam messages are excluded by default (configurable in widget settings).
- **FR-11.2 Carousel & Adaptive Digest Layouts (Jetpack Glance):**
  - **Carousel Mode (Compact/Medium sizes):** Step through prioritized digest cards one at a time (Prev / Next controls or `AdapterViewFlipper` cycling) showing sender, concise summary, and one contextual action (e.g., `Copy OTP`, `Mark Read`, `Open`).
  - **Digest List Mode (Expanded sizes):** Scrollable Glance `LazyColumn` showing the top prioritized items at a glance.
  - *Platform note:* Because Android home-screen launchers intercept horizontal swipes for page switching (and `RemoteViews`/Glance does not reliably support horizontal swipe-to-dismiss), card cycling and removal use crisp tap controls (`Prev`/`Next`, `Dismiss`, `Delete`) rather than fragile horizontal swipe gestures on the widget surface; full swipe gestures remain supported inside the app.
- **FR-11.3 Safe Dismiss vs. Permanent Delete:**
  - **Dismiss (Remove from Digest):** Immediately hides the card from the widget without deleting the underlying SMS (default quick action).
  - **Permanent Delete (Opt-In / Guarded):** Optional widget action to permanently delete the SMS from Android's Telephony provider, protected by a lightweight two-step inline confirmation (`Tap again to delete` / `Undo` window) to prevent accidental home-screen deletions.
- **FR-11.4 Widget Privacy Controls:** Per-widget toggle to hide OTP codes and financial amounts until unlocked/opened, respecting `Enable security for Finance`.

---

## 6. Non-Functional Requirements (NFR)

### NFR-01: Privacy, Permissions & Distribution
- **Zero-Internet Core:** Core FOSS build declares **no** `android.permission.INTERNET`. Optional cloud backup lives in a clean flavor/module with explicit user consent.
- **Complete Permission Audit:** Only request permissions strictly required for default SMS/MMS handling (`ROLE_SMS`, `SEND_SMS`, `RECEIVE_SMS`, `RECEIVE_MMS`, `RECEIVE_WAP_PUSH`, `READ_SMS`, `READ_PHONE_STATE` / `READ_PHONE_NUMBERS` for multi-SIM, `READ_CONTACTS`, `POST_NOTIFICATIONS`, `USE_BIOMETRIC`).
- **Private Space Awareness:** Do not promise uninterrupted background SMS delivery inside a locked Android 15+ Private Space profile (locked profiles suspend apps/notifications by OS design); document this clearly if tested.
- **Dual Distribution:** Maintain clean separation between FOSS dependencies (F-Droid) and optional Play-specific adapters (e.g., Google Drive backup), testing both flavors from the first release.

### NFR-02: Performance & Efficiency
- **Cold Start:** < 400 ms to first interactive inbox frame on mid-range devices.
- **Initial Indexing:** Process 10,000 SMS in < 5 seconds off the main thread.
- **Search Latency:** < 100 ms across 50,000 messages via SQLite FTS5.
- **Battery:** Event-driven receivers + `WorkManager` for periodic maintenance; zero persistent foreground services.

### NFR-03: Platform Compatibility & Quality
- **Minimum SDK:** Android 8.0 (API 26) · **Target SDK:** Android 16 (API 36).
- **Testing:** >85% unit-test coverage on classification, OTP, phishing-URL, reminder, and finance parsers using anonymized regional test corpora (tracking both precision and false-positive rates).
- **CI/CD:** GitHub Actions for build, `ktlint`/`detekt`, unit & instrumentation tests, and reproducible APK builds.

---

## 7. Recommended Technical Architecture

### Tech Stack
- **Language:** Kotlin 2.x (100%)
- **UI:** Jetpack Compose + Material 3 (Adaptive Navigation Suite for phone/tablet/foldable)
- **Architecture:** Clean Architecture + MVI/MVVM (`StateFlow` / Coroutines)
- **Persistence & Embedded Datastore:** Room (SQLite + FTS5 + `sqlite-vec`) as a native, rebuildable local datastore mirroring every SMS, structured entity, and quantized vector embedding over Android's authoritative `Telephony` ContentProvider (with optional SQLCipher encryption at rest)
- **On-Device AI (Optional Phase 3):** Lightweight embedded SLM runtime (`llama.cpp` GGUF or LiteRT-LM, 0.5B–1.7B quantized, user-downloaded/sideloadable) + tiny local embedding model for offline RAG, fallback extraction, and summarization
- **Background & Scheduling:** `WorkManager` (cleanup, indexing, backups) + `AlarmManager` (exact reminders / scheduled SMS)
- **DI:** Hilt (or Koin)
- **Security:** AndroidX `BiometricPrompt`, Android Keystore, AES-256-GCM (`javax.crypto` / Tink)

### Modular Project Structure
```text
open-sms/
├── app/                     # Entry point, adaptive nav, DI graph, Default SMS/MMS receivers
├── core/
│   ├── telephony/           # Authoritative SMS/MMS provider bridge, ContentObserver, APN/retry
│   ├── database/            # Native embedded datastore (Room + FTS5 + sqlite-vec), sync/reconciliation
│   ├── classifier/          # Hybrid categorization (Overrides → Content → Rules → optional local AI)
│   ├── ai/                  # Optional on-device SLM runtime (llama.cpp / LiteRT-LM), embeddings, RAG
│   ├── parser/              # Declarative JSON parser engine (OTP, Finance, Reminders, Phishing URLs)
│   ├── backup/              # AES-256-GCM local/cloud backup, deduplicating restore, XML/JSON
│   └── designsystem/        # Minimalist Material 3 theme, adaptive components, a11y helpers
└── feature/
    ├── inbox/               # Unified inbox, category/state chips, DLT display grouping
    ├── conversation/        # Clean chat view, MMS composer, inline OTP/receipt/warning cards
    ├── reminders/           # Source-linked bills, travel, deliveries & custom reminders
    ├── finance/             # Masked accounts, passbook ledger, spend insights, biometric lock
    ├── search/              # Global FTS5 search & composable filter chips
    ├── widget/              # Jetpack Glance prioritized digest & carousel home widget
    └── settings/            # Minimalist grouped settings, rules, SIM, backup, language
```

---

## 8. Open Decisions to Finalize Before Phase 1 Coding

1. **Open-Source License:** `GPL-3.0-or-later` (strong copyleft, F-Droid standard) vs. `Apache-2.0` (permissive).
2. **Initial Parser Region Priority:** India (TRAI DLT, Indian banks, UPI, LIC/EPFO, major couriers) + Global English first, followed by community JSON packs.
3. **Package ID:** e.g., `dev.opensms.app` or `io.github.vikrant2mahajan.opensms`.
