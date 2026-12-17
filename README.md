<div align="center">

<img src="docs/assets/wallet-icon.png" alt="Wallet Fold App Icon" width="112" height="112" />

# Wallet

**A completely free, offline-first, privacy-focused native Android personal finance app.**

Built from scratch with **Kotlin, Jetpack Compose, Material 3, Room, Paging 3 & Jetpack Glance** — combining Nothing OS-inspired dot-matrix details, expressive Bento layouts, and exact integer financial accounting.

<p>
  <a href="https://github.com/Imtiaz-Bhuiyan/wallet-native-android/releases/latest">
    <img src="https://img.shields.io/github/v/release/Imtiaz-Bhuiyan/wallet-native-android?style=for-the-badge&color=C0F902&labelColor=101010&label=Release" alt="Latest Release" />
  </a>
  <a href="https://github.com/Imtiaz-Bhuiyan/wallet-native-android/actions/workflows/ci.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/Imtiaz-Bhuiyan/wallet-native-android/ci.yml?branch=main&style=for-the-badge&labelColor=101010&label=Android%20CI" alt="Android CI" />
  </a>
  <a href="https://github.com/Imtiaz-Bhuiyan/wallet-native-android/actions/workflows/release.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/Imtiaz-Bhuiyan/wallet-native-android/release.yml?style=for-the-badge&labelColor=101010&label=Signed%20Releases" alt="Signed Releases" />
  </a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-68E5A1?style=flat-square&logo=android&logoColor=101010&labelColor=1B1B1B" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin-2.0-BCA7FF?style=flat-square&logo=kotlin&logoColor=101010&labelColor=1B1B1B" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-D2F86A?style=flat-square&logo=jetpackcompose&logoColor=101010&labelColor=1B1B1B" alt="Jetpack Compose" />
  <a href="LICENSE">
    <img src="https://img.shields.io/github/license/Imtiaz-Bhuiyan/wallet-native-android?style=flat-square&color=FFD66B&labelColor=1B1B1B" alt="MIT License" />
  </a>
  <img src="https://img.shields.io/badge/Cost-Free%20Forever-68E5A1?style=flat-square&labelColor=1B1B1B" alt="Free Forever" />
</p>

<p>
  <a href="#-editions--installation"><strong>Editions & Install</strong></a> •
  <a href="#-screenshots"><strong>Screenshots</strong></a> •
  <a href="#-key-features"><strong>Features</strong></a> •
  <a href="#-csv-import--backup-coverage"><strong>CSV & Backups</strong></a> •
  <a href="#-measured-benchmarks"><strong>Benchmarks</strong></a> •
  <a href="#-build-locally"><strong>Build Locally</strong></a>
</p>

</div>

---

## ✨ Why Wallet?

- **100% Free Forever** — No subscriptions, no paywalled tiers, no ads, and no artificial limits on accounts, budgets, categories, or transactions.
- **Offline-First & Local by Default** — Your ledger stays in a local Room SQLite database on your device. Zero analytics SDKs, zero trackers, and zero mandatory accounts.
- **Reproducible Integer Accounting (`AccountingEngine`)** — Every monetary value is stored in integer minor units (`Long`) with currency-specific precision (`EUR`, `USD`, `JPY`, `KWD`, etc.) and explicit `BigDecimal` conversion boundaries. Transfer fees are counted once in spending, internal transfer principals never inflate income/expenses, and split allocations reconcile identically across budgets, analytics, insights, widgets, exports, and sync.
- **Honest Privacy & Permissions** — Optional network features (GitHub update checks, ECB/Frankfurter exchange rates, and zero-knowledge encrypted Google Drive sync) are strictly opt-in.

---

## 📦 Editions & Installation

Wallet ships two GitHub Releases editions sharing the same package ID (`app.imtiaz.wallet.v2`) and persistent signing certificate (`SHA-1: FF:9F:BC:61:C0:7B:92:BB:0E:25:49:AB:46:F0:3A:DE:E8:09:4C:8E`), plus a Google Play build variant:

| Edition / Variant | Distribution | Notification Listener (`BIND_NOTIFICATION_LISTENER_SERVICE`) | APK Installer Permission (`REQUEST_INSTALL_PACKAGES`) | Recommended For |
|---|---|---|---|---|
| **Standard** *(Recommended)* | GitHub Releases | **Omitted** | Included (for in-app verified GitHub updates) | **Most users.** Smooth direct installation without notification-listener Play Protect warnings. Includes every feature except live bank notification reading. |
| **Auto Capture** | GitHub Releases | **Included** (opt-in via Android Settings) | Included (for in-app verified GitHub updates) | **Power users** who want on-device bank alert capture for LHV, Swedbank, SEB, Revolut, Wise, and Google Wallet. |
| **Play Standard** | Google Play variant | **Omitted** | **Omitted** (updates via Google Play only) | Future Google Play Store distribution. |

> **Important Security Note:** Never disable Google Play Protect or device security protections to sideload apps. If your device restricts sideloading APKs that declare `NotificationListenerService`, choose the **Standard** edition instead. Both editions share the same database and signing identity, so switching between them preserves your data.

### Supported Update Paths
- **GitHub Editions (`standard` & `autocapture`):** Built-in updater (**More → App Updates**) fetches public GitHub Release metadata, enforces **strict edition matching** (never silently falls back to the other edition's APK), verifies an exact edition-specific **SHA-256 digest**, checks package name, signing certificate digest, and strictly increasing `versionCode`, then hands off to Android's standard system installer for user confirmation.
- **Play Variant (`play`):** Omits `REQUEST_INSTALL_PACKAGES` and disables the GitHub APK updater completely.

---

## 📱 Screenshots

All images below are real Android 14 emulator captures populated with purely synthetic demo data (no personal financial data). *(Baseline v2.2.1 captures shown below; Wallet 3.0 refreshed captures are generated automatically by `.github/workflows/ci.yml` on Android 14 emulator runs.)*

### Dark Mode (Nothing Bento Kinetic)

| Home Dashboard | Quick Entry Sheet | Activity History | Analytics & Charts |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home-dark.png" alt="Home Dashboard Dark Mode" width="210" /> | <img src="docs/screenshots/add-transaction-dark.png" alt="Add Transaction Sheet" width="210" /> | <img src="docs/screenshots/activity-dark.png" alt="Activity History Dark Mode" width="210" /> | <img src="docs/screenshots/analytics-dark.png" alt="Analytics Charts Dark Mode" width="210" /> |

### Light Mode, Modules & Auto Capture

| Home Dashboard (Light) | Activity History (Light) | Appearance & Icons | Auto Capture Lab | More Hub |
| :---: | :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home-light.png" alt="Home Dashboard Light Mode" width="170" /> | <img src="docs/screenshots/activity-light.png" alt="Activity History Light Mode" width="170" /> | <img src="docs/screenshots/appearance-light.png" alt="Appearance & Theme Customisation" width="170" /> | <img src="docs/screenshots/autocapture-dark.png" alt="Local Bank Notification Parser Lab" width="170" /> | <img src="docs/screenshots/more-dark.png" alt="More Modules Grid" width="170" /> |

---

## 🚀 Key Features

### Money Management & Financial Accuracy
- **Per-Account Home Carousel** — Each slide computes its own isolated balance, monthly cash flow, balance delta, and true dotted-fill balance trend (including transfers, fees, and adjustments — never inventing fake curves on empty accounts). Multi-currency holdings stay grouped by currency unless an explicit rate exists.
- **Fast No-Scroll Transaction Entry** — Sticky primary Save bar pinned above keypad/keyboard, calculator keypad where `Done` evaluates and moves focus to Merchant (never silently saves), expandable Details/Splits/Options groups (auto-expanded when editing populated entries), live minor-unit split remainder feedback, `rememberSaveable` draft retention, and discard confirmation.
- **Complete Atomic Undo** — Undoing a newly created transaction with a recurring rule or template removes only the newly created records; undoing a delete restores the transaction, splits, capture links, and sync state atomically.
- **Splits, Transfers, Budgets & Ledger Audit** — Split transactions reconcile across budgets, alerts, analytics, insights, widgets, exports, and cloud sync; user-selectable primary Home budget with floor-divided daily allowance + remainder; non-destructive **Ledger Health Audit** (**More → Recap, Receipts & Audit**) inspecting broken links or incomplete transfers before user-confirmed repair.
- **Unified Scoped Analytics & Monthly Report** — Consistent `7D`/`30D`/`90D`/`YTD`/`1Y`, account, and currency filtering; daily/weekly/active-month bucketing; Income/Expense/Net comparisons with exact date labels and safe zero/negative baselines; tap tooltips + drill-down to Activity; accessible text equivalents; selectable Monthly Report sharing identical `AccountingEngine` calculations.

### Automation, Receipts, Sync & Privacy
- **Hardened Auto Capture** *(Auto Capture edition)* — Checks package approval *before* extracting notification extras, drops OTP/login/declined messages immediately, prevents concurrent/restarted double-approvals via `Mutex` + Room transaction, keeps ambiguous transfers/duplicates/currency conflicts out of **Approve All**, and distinguishes genuine repeated purchases using verified transaction references.
- **Local Receipt Scanner & Gallery** — Offline ML Kit OCR with mandatory review plus a local downsampled **Receipt Gallery** with view, replace, remove, and unavailable-file handling.
- **Optional Zero-Knowledge Encrypted Google Drive Sync** — End-to-end encrypted (`AES-256-GCM` + `PBKDF2-SHA256`) multi-device sync inside private `appDataFolder` including split allocations and delete tombstones. See [docs/CLOUD_SYNC.md](docs/CLOUD_SYNC.md).
- **7 Native Jetpack Glance Widgets** — Small, Medium, Large, Quick Add, Savings Goal, Upcoming Bills, and Daily Allowance widgets respecting privacy mode and theme colours.

---

## 📄 CSV Import & Backup Coverage

### Saldori CSV (Supported Directly)
```csv
date,time,type,amount,category,account,payment_method,notes
2026-11-02,12:14,expense,173,Rent,"New account ",card,
2026-10-29,23:21,expense,1.78,Groceries and Food,"New account ",card,"Milk, bread"
```
Handles UTF-8 BOM, trailing whitespace, quoted fields with embedded commas/newlines, decimal commas, `payment_method`/`payment`, duplicate detection (both in-file and account-scoped against existing rows), ambiguous slash-date diagnostics (`row`, `column`, `rawValue`, `suggestion`), opening balance prompts, and safe batch undo that preserves rows edited after import.

### Wallet CSV v3 (Transaction Interchange) vs Full JSON/Encrypted Backup
- **Wallet CSV v3** (`date,time,type,amount,currency,category,account,target_account,target_amount,target_currency,transfer_fee,payment_method,merchant,notes,tags,external_reference,splits`) uses RFC-4180 quoting (`""` for literal quotes) and preserves transfers, cross-currency credited amounts, fees, signed adjustments, external references, and semicolon-delimited split allocations (`Category:Amount|Note`).
- **Full JSON / AES-256-GCM Encrypted Backups** preserve the complete relational ledger (accounts, categories, transactions, splits, budgets, goals, contributions, recurring rules, categorisation rules, debts, and preferences) with schema validation, future-schema protection, pre-restore recovery snapshots, and Merge/Replace modes.
- **Attachment Coverage:** Receipt image files stay privately inside app storage on your device. JSON backups and encrypted Google Drive sync store attachment file paths/metadata, not raw photo bytes.

---

## 📊 Measured Benchmarks

Measured locally on **Windows 11 / JDK 17 / Robolectric SDK 34** via `RoomDatabaseAndPerformanceTest.benchmarkScale_100_1000_10000_50000_transactions` (synthetic data, Room in-memory SQLite):

| Scale (Rows) | Batch Insert | Account Balance Agg (Med / p95) | 500-Row Range Query (Med / p95) | Indexed Search (`LIMIT 40`) | Analytics Split Expand | JVM Heap Used |
|---:|---:|---:|---:|---:|---:|---:|
| **100** | 182 ms | 8 ms / 11 ms | 13 ms / 13 ms | 3 ms | 13 ms | 102 MB |
| **1,000** | 1,934 ms | 7 ms / 7 ms | 22 ms / 25 ms | 53 ms | 19 ms | 87 MB |
| **10,000** | 14,373 ms | 16 ms / 16 ms | 14 ms / 14 ms | 5 ms | 17 ms | 99 MB |
| **50,000** | 57,866 ms | 57 ms / 58 ms | 13 ms / 13 ms | 5 ms | 14 ms | 113 MB |

> **Honesty Note:** These figures measure Room SQLite query & domain aggregation latency in Robolectric JVM tests, **not** physical-device UI frame jank. Hardware frame-timing benchmarks (`WalletStartupAndScrollBenchmark` in `:macrobenchmark`, targeting `< 5%` janky frames on 50k-row Activity fling) require a connected physical Android device or benchmark runner (see `.github/workflows/benchmark.yml`).

---

## 🛠 Build Locally

### Prerequisites
- **JDK 17** and **Android SDK 35** (`compileSdk = 35`, `minSdk = 26`)

```bash
git clone https://github.com/Imtiaz-Bhuiyan/wallet-native-android.git
cd wallet-native-android

# Run all 44 unit, accounting, regression, parser, CSV, backup, sync & 50k scale tests across both editions
./gradlew :app:testGithubStandardDebugUnitTest :app:testGithubAutocaptureDebugUnitTest

# Run Android Lint across both editions
./gradlew :app:lintGithubStandardDebug :app:lintGithubAutocaptureDebug

# Build GitHub Standard, GitHub AutoCapture, Play Standard & Synthetic Bank Notifier debug APKs
./gradlew :app:assembleGithubStandardDebug :app:assembleGithubAutocaptureDebug :app:assemblePlayStandardDebug :test-bank-notifier:assembleDebug
```

### Troubleshooting
- **Auto Capture not detecting alerts:** Confirm you installed the **Auto Capture** edition (Standard intentionally omits the listener service), enabled Notification Access in Android Settings, added your bank app under **Auto Capture → Apps**, and mapped it to an account matching the alert's currency.
- **Google Drive Sync returns OAuth error:** Verify your Google Cloud Android OAuth client matches package `app.imtiaz.wallet.v2` and your APK's SHA-1 fingerprint (see [docs/CLOUD_SYNC.md](docs/CLOUD_SYNC.md)).
- **CSV row flagged as ambiguous date:** Use ISO dates (`YYYY-MM-DD`) when day and month are both `<= 12` (e.g., `03/04/2026`).

---

## 📚 Documentation

- **[Architecture & Database Design](docs/ARCHITECTURE.md)**
- **[Optional Encrypted Cloud Sync](docs/CLOUD_SYNC.md)**
- **[Adding Bank Notification Parsers](docs/BANK_PARSERS.md)**
- **[Signing Keys, CI & Automated Releases](docs/RELEASE_AND_SIGNING.md)**
- **[Wallet 3.0 Implementation Checklist](docs/WALLET_3_0_CHECKLIST.md)**
- **[Security & Privacy Policy](SECURITY.md)** • **[Changelog](CHANGELOG.md)** • **[Contributing](CONTRIBUTING.md)**

---

## 📄 License

Distributed under the **MIT License** — see [LICENSE](LICENSE).  
Built by [Ahamed Imtiaz Bhuiyan](https://imtiazbhuiyan.com).
