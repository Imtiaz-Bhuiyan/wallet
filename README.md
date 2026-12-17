<div align="center">

<a id="top"></a>
<img src="docs/assets/wallet-icon.png" alt="Wallet App Icon" width="112" height="112" />

# Wallet

**Offline-first, privacy-focused personal finance for Android — free forever.**

Native **Kotlin & Jetpack Compose** • Exact integer accounting • Zero ads, subscriptions, trackers, or mandatory accounts

<p>
  <a href="https://github.com/Imtiaz-Bhuiyan/wallet-native-android/releases/latest">
    <img src="https://img.shields.io/github/v/release/Imtiaz-Bhuiyan/wallet-native-android?style=for-the-badge&color=C0F902&labelColor=101010&label=Download%20APK" alt="Download Latest Release" />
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
  <img src="https://img.shields.io/badge/Kotlin-2.0-BCA7FF?style=flat-square&logo=kotlin&logoColor=101010&labelColor=1B1B1B" alt="Kotlin 2.0" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-D2F86A?style=flat-square&logo=jetpackcompose&logoColor=101010&labelColor=1B1B1B" alt="Jetpack Compose Material 3" />
  <a href="LICENSE">
    <img src="https://img.shields.io/github/license/Imtiaz-Bhuiyan/wallet-native-android?style=flat-square&color=FFD66B&labelColor=1B1B1B" alt="MIT License" />
  </a>
  <img src="https://img.shields.io/badge/Cost-Free%20Forever-68E5A1?style=flat-square&labelColor=1B1B1B" alt="Free Forever" />
</p>

<p>
  <a href="#screenshots"><strong>Screenshots</strong></a> ·
  <a href="#download-and-editions"><strong>Download</strong></a> ·
  <a href="#features-at-a-glance"><strong>Features</strong></a> ·
  <a href="#privacy-and-security"><strong>Privacy & Security</strong></a> ·
  <a href="#import-backup-and-sync"><strong>Import & Sync</strong></a> ·
  <a href="#faq-and-troubleshooting"><strong>FAQ</strong></a> ·
  <a href="#for-developers"><strong>Developers</strong></a> ·
  <a href="#documentation-hub"><strong>Docs</strong></a>
</p>

</div>

---

## Quick Navigation

| I want to… | Go directly to |
| :--- | :--- |
| **Download & install Wallet on Android** | [Download and Editions](#download-and-editions) · [Latest GitHub Release](https://github.com/Imtiaz-Bhuiyan/wallet-native-android/releases/latest) |
| **See the interface first** | [Screenshots (Dark & Light Mode)](#screenshots) |
| **Import from other apps or back up my data** | [Import, Backup and Sync](#import-backup-and-sync) · [Encrypted Cloud Sync Guide](docs/CLOUD_SYNC.md) |
| **Audit permissions, encryption & signing** | [Privacy and Security](#privacy-and-security) · [Security Policy](SECURITY.md) |
| **Build from source or contribute** | [For Developers](#for-developers) · [Contributing Guide](CONTRIBUTING.md) |

---

## Screenshots

Real, unedited **Wallet 3.0** captures running on Android 14 (API 34) with synthetic demo data in both **Dark Mode** and independently tuned **Light Mode**.

### Dark Mode — Nothing Bento Kinetic

| Home Dashboard | Quick Entry | Activity History | Analytics & Charts |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home-dark.png" alt="Home Dashboard Dark Mode" width="210" /> | <img src="docs/screenshots/add-transaction-dark.png" alt="Add Transaction Sheet" width="210" /> | <img src="docs/screenshots/activity-dark.png" alt="Activity History Dark Mode" width="210" /> | <img src="docs/screenshots/analytics-dark.png" alt="Analytics Charts Dark Mode" width="210" /> |

### Light Mode, Customisation & Auto Capture

| Home (Light) | Activity (Light) | Appearance & Icons | Auto Capture Lab | More Hub |
| :---: | :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home-light.png" alt="Home Dashboard Light Mode" width="170" /> | <img src="docs/screenshots/activity-light.png" alt="Activity History Light Mode" width="170" /> | <img src="docs/screenshots/appearance-light.png" alt="Appearance & Theme Customisation" width="170" /> | <img src="docs/screenshots/autocapture-dark.png" alt="Local Bank Notification Parser Lab" width="170" /> | <img src="docs/screenshots/more-dark.png" alt="More Modules Grid" width="170" /> |

---

## Download and Editions

Wallet publishes two signed APKs on [GitHub Releases](https://github.com/Imtiaz-Bhuiyan/wallet-native-android/releases/latest), plus a Google Play build variant:

| Edition | Best For | Bank Notification Auto Capture | In-App Verified Updates | Download |
| :--- | :--- | :---: | :---: | :---: |
| **Standard** *(Recommended)* | **Most users** — smooth install with no Play Protect notification-listener warnings | Omitted | Included | [`wallet-standard-v*.apk`](https://github.com/Imtiaz-Bhuiyan/wallet-native-android/releases/latest) |
| **Auto Capture** | **Power users** — automatic local capture from LHV, Swedbank, SEB, Revolut, Wise & Google Wallet alerts | Included *(opt-in)* | Included | [`wallet-autocapture-v*.apk`](https://github.com/Imtiaz-Bhuiyan/wallet-native-android/releases/latest) |
| **Play Standard** | Future Google Play Store distribution | Omitted | Google Play only | Source build variant |

### How to Install & Stay Updated

1. Open the [**Latest Release**](https://github.com/Imtiaz-Bhuiyan/wallet-native-android/releases/latest) page.
2. Download **`wallet-standard-v*.apk`** (or **`wallet-autocapture-v*.apk`** if you want local bank notification reading).
3. Tap the APK to install. Future updates can be checked and installed directly inside Wallet under **More → App Updates**.

> [!TIP]
> **Switching editions preserves all data.** Both `Standard` and `Auto Capture` share the exact same package ID (`app.imtiaz.wallet.v2`) and persistent release signing key, so installing one over the other keeps your entire ledger and settings intact.

> [!IMPORTANT]
> Never disable Google Play Protect or Android security controls to sideload an app. If your device blocks sideloading APKs that declare a notification listener, install the **Standard** edition instead.

<details>
<summary><strong>Verify APK Authenticity (SHA-256 & Signing Certificate)</strong></summary>

Every GitHub Release ships `.sha256` checksum files and signed APKs built with the same persistent 4096-bit RSA release key:

- **Package Name:** `app.imtiaz.wallet.v2`
- **Signing SHA-1:** `FF:9F:BC:61:C0:7B:92:BB:0E:25:49:AB:46:F0:3A:DE:E8:09:4C:8E`
- **Signing SHA-256:** `BD:BA:B9:E5:2F:BF:C5:AD:B1:0B:C2:D8:7D:A9:BE:5F:6F:85:72:8D:AD:17:B7:7F:63:F7:3D:2B:56:C8:8D:07`

Verify locally with `apksigner`:
```bash
apksigner verify --print-certs wallet-standard-v3.0.0.apk
```
In-app updates enforce **strict edition matching** (never falling back across editions), verify an exact 64-hex SHA-256 digest, check the package name, signing certificate, and strictly higher `versionCode`, then hand off to Android's system package installer.

</details>

---

## Features at a Glance

| Area | What You Get |
| :--- | :--- |
| **Daily Tracking** | Per-account balance carousel with true balance trends, multi-currency grouping, fast no-scroll transaction sheet with sticky Save bar, built-in calculator keypad, split categories, transfers with optional fees, templates, and complete atomic Undo. |
| **Budgets & Goals** | Unlimited overall, category, and account budgets with user-selectable Home Primary Budget, exact daily spending allowance, alert thresholds (`50% / 75% / 90% / 100%`), savings goals, recurring bills & subscriptions, and a financial calendar. |
| **Analytics & Reports** | Scoped `7D / 30D / 90D / YTD / 1Y` charts (donut, income vs expense, balance trend, weekday breakdown, top merchants) with interactive tap tooltips, previous-period comparisons, selectable Monthly Report, and paginated PDF financial reports. |
| **Automation & Widgets** | Local on-device bank notification parser with Review Inbox & duplicate protection *(Auto Capture edition)*, smart merchant categorisation rules, offline ML Kit receipt OCR + local Receipt Gallery, and **7 Jetpack Glance home screen widgets**. |
| **Backup, Sync & Integrity** | Other finance app CSV & Wallet CSV v3 import/export, full JSON and `AES-256-GCM` encrypted local backups, optional zero-knowledge Google Drive Sync, and a non-destructive **Ledger Health Audit** tool. |
| **Design & Security** | Dark, Light, AMOLED Black, custom accents, Material You dynamic colours, 4 adaptive app icons, customisable Home layout, PIN + Biometric lock, Privacy Mode (including widgets), and screenshot protection (`FLAG_SECURE`). |

<details>
<summary><strong>What's New in Wallet 3.0</strong></summary>

- **Centralised Integer `AccountingEngine`:** Consistent minor-unit (`Long`) math across manual entry, edits, splits, transfers, fees, budgets, alerts, analytics, insights, widgets, exports, PDF reports, and cloud sync — plus 3-decimal currencies (`KWD`, `BHD`, `OMR`).
- **Faster Daily Entry & Cleaner Home:** Sticky Save bar above keypad/keyboard, `Done` evaluates and advances to Merchant, per-account isolated cashflow & true trend curves, `SPENT TODAY`, single-card snapped Insights pager, Upcoming Bills card, and live Home layout customisation with Reset.
- **Hardened Auto Capture:** Approved-package filtering before reading extras, `Mutex` + Room idempotency, strict currency/card validation, and safe **Approve All** exclusions for duplicates, transfers, and ambiguous entries.
- **Uncapped PDF Reports, CSV v3 & Ledger Audit:** Multi-page reconciled PDF exports with no 400-row limit, full transfer/split/fee preservation in Wallet CSV v3, split sync in Google Drive E2EE Sync, local downsampled Receipt Gallery, and non-destructive Ledger Health Audit.

Read the full release notes in [CHANGELOG.md](CHANGELOG.md).

</details>

---

## Privacy and Security

Wallet is engineered so your financial history stays yours by default:

- **100% Free Forever:** No subscriptions, no paywalls, no ads, and no artificial limits.
- **Local-First Ledger:** Everything lives in an on-device Room SQLite database with zero analytics SDKs or telemetry.
- **Exact Financial Math:** Monetary values are stored in integer minor units (`Long`) with explicit `BigDecimal` boundaries — never floating-point.

### Permissions & Network Transparency

| Feature | Default State | Network / Permission Scope |
| :--- | :---: | :--- |
| **Core Ledger, Budgets, Analytics, OCR & Widgets** | Enabled | **100% offline.** Zero network calls. Receipt photos stay in private app storage. |
| **App Updates** *(GitHub editions)* | Opt-in / Configurable | Public GitHub Releases API only (`REQUEST_INSTALL_PACKAGES` omitted on `play` variant). |
| **Currency Exchange Rates** | Opt-in | Public ECB / Frankfurter rate lookup only — no personal or transaction data sent. |
| **Encrypted Google Drive Sync** | Off by default | Scoped strictly to private `drive.appdata`; encrypted client-side with `AES-256-GCM` + `PBKDF2-SHA256` (120k iterations) before upload. |
| **Bank Auto Capture** *(Auto Capture edition only)* | Off by default | Approved banking apps only via `NotificationListenerService`. Drops OTP/2FA/login/declined alerts immediately. **Never** requests SMS or Accessibility permissions. |

Read the complete security architecture and vulnerability disclosure policy in [SECURITY.md](SECURITY.md).

---

## Import, Backup and Sync

- **Finance apps CSV:** Direct import with UTF-8 BOM support, quoted values, decimal commas, duplicate detection, row-level diagnostics, opening balance prompts, and edit-preserving batch undo.
- **Wallet CSV v3:** Full transaction interchange preserving transfers, cross-currency credited amounts, fees, adjustments, external references, and split allocations.
- **Local & Encrypted Backups:** Versioned JSON or password-protected `AES-256-GCM` backups via Android Storage Access Framework, with pre-restore recovery snapshots and Merge/Replace modes.
- **Zero-Knowledge Google Drive Sync:** Optional multi-device sync using your own private Google Drive app folder — see [docs/CLOUD_SYNC.md](docs/CLOUD_SYNC.md).
- **PDF Financial Reports:** Paginated multi-currency statements generated locally on device.

> [!NOTE]
> Receipt image attachments remain privately on your device inside app storage. JSON backups and encrypted Google Drive sync store attachment metadata/paths rather than uploading raw photo bytes.

<details>
<summary><strong>CSV Format Reference & Migrating from Legacy Wallet</strong></summary>

#### Other finance app CSV Example
```csv
date,time,type,amount,category,account,payment_method,notes
2026-11-02,12:14,expense,173,Rent,"New account ",card,
2026-10-29,23:21,expense,1.78,Groceries and Food,"New account ",card,"Milk, bread"
```

#### Wallet CSV v3 Columns
```text
date,time,type,amount,currency,category,account,target_account,target_amount,target_currency,transfer_fee,payment_method,merchant,notes,tags,external_reference,splits
```
Uses RFC-4180 quoting (`""` for literal quotes) and semicolon-delimited split allocations (`Category:Amount|Note`).

#### Migrating from Legacy Wallet (`app.imtiaz.wallet`)
Wallet `v2.x / v3.x` uses `app.imtiaz.wallet.v2`, so it installs **side-by-side** with any older `app.imtiaz.wallet` app without overwriting it. Export JSON or CSV from your old install and import via **More → Import & Export**.

</details>

---

## FAQ and Troubleshooting

<details>
<summary><strong>Which APK should I install — Standard or Auto Capture?</strong></summary>

Install **Standard** unless you specifically want Wallet to read incoming bank app notifications automatically. Standard includes every other feature (manual tracking, splits, budgets, analytics, receipt OCR, widgets, CSV/JSON/PDF, and optional encrypted Drive sync) and avoids Play Protect notification-listener warnings.

</details>

<details>
<summary><strong>How do I update Wallet without losing my data?</strong></summary>

Open **More → App Updates → Check for Updates** (or download the newer APK of the same or alternate edition from [Releases](https://github.com/Imtiaz-Bhuiyan/wallet-native-android/releases/latest)). All releases share the same app ID and signing certificate, and Room runs tested database migrations automatically on launch.

</details>

<details>
<summary><strong>Auto Capture isn't detecting my bank notifications</strong></summary>

1. Confirm you installed the **Auto Capture** edition (`Standard` omits `NotificationListenerService`).
2. Enable **Notification Access** for Wallet in Android Settings.
3. Add your bank app under **More → Auto Capture → Apps** and map it to an account matching the notification's currency.
4. Use the built-in **Parser Lab** in Auto Capture to test sample alert text locally.

</details>

<details>
<summary><strong>Google Drive Sync returns an OAuth error</strong></summary>

Verify your Google Cloud Android OAuth client matches package `app.imtiaz.wallet.v2` and your APK's signing SHA-1 fingerprint. Follow the step-by-step free setup in [docs/CLOUD_SYNC.md](docs/CLOUD_SYNC.md).

</details>

<details>
<summary><strong>My CSV import flagged an ambiguous date</strong></summary>

When both day and month are `<= 12` (such as `03/04/2026`), Wallet flags the row with exact row/column diagnostics rather than guessing. Use ISO format (`YYYY-MM-DD`) or pick the date format during import mapping.

</details>

---

## For Developers

### Tech Stack

`Kotlin 2.0` · `Jetpack Compose` · `Material 3` · `Room SQLite (Schema v3)` · `Paging 3` · `Coroutines / StateFlow` · `DataStore` · `WorkManager` · `Jetpack Glance` · `BiometricPrompt` · `ML Kit Text Recognition` · `Gradle Kotlin DSL`

### Build, Test & Lint Locally

**Prerequisites:** **JDK 17** and **Android SDK 35** (`compileSdk = 35`, `minSdk = 26`).

```bash
git clone https://github.com/Imtiaz-Bhuiyan/wallet-native-android.git
cd wallet-native-android

# Run all 44 unit, accounting, regression, parser, CSV, backup, sync & 50k scale tests (both editions = 88 runs)
./gradlew :app:testGithubStandardDebugUnitTest :app:testGithubAutocaptureDebugUnitTest

# Run Android Lint across both editions (0 errors required)
./gradlew :app:lintGithubStandardDebug :app:lintGithubAutocaptureDebug

# Assemble GitHub Standard, GitHub AutoCapture, Play Standard & Synthetic Bank Notifier debug APKs
./gradlew :app:assembleGithubStandardDebug :app:assembleGithubAutocaptureDebug :app:assemblePlayStandardDebug :test-bank-notifier:assembleDebug
```

### Measured Benchmarks

Measured locally on **Windows 11 / JDK 17 / Robolectric SDK 34** via `RoomDatabaseAndPerformanceTest.benchmarkScale_100_1000_10000_50000_transactions` (synthetic data, Room in-memory SQLite):

| Scale (Rows) | Batch Insert | Account Balance Agg (Med / p95) | 500-Row Range Query (Med / p95) | Indexed Search (`LIMIT 40`) | Analytics Split Expand | JVM Heap Used |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **100** | 182 ms | 8 ms / 11 ms | 13 ms / 13 ms | 3 ms | 13 ms | 102 MB |
| **1,000** | 1,934 ms | 7 ms / 7 ms | 22 ms / 25 ms | 53 ms | 19 ms | 87 MB |
| **10,000** | 14,373 ms | 16 ms / 16 ms | 14 ms / 14 ms | 5 ms | 17 ms | 99 MB |
| **50,000** | 57,866 ms | 57 ms / 58 ms | 13 ms / 13 ms | 5 ms | 14 ms | 113 MB |

> [!NOTE]
> These figures measure Room SQLite query and domain aggregation latency in Robolectric JVM tests — **not** physical-device UI frame jank. Hardware frame-timing benchmarks (`WalletStartupAndScrollBenchmark` in `:macrobenchmark`, targeting `< 5%` janky frames on 50k-row Activity fling) run on physical Android devices or benchmark runners (see [`.github/workflows/benchmark.yml`](.github/workflows/benchmark.yml)).

---

## Documentation Hub

| Document | Description |
| :--- | :--- |
| [**Architecture & Database Design**](docs/ARCHITECTURE.md) | Layer separation, `AccountingEngine`, 19-table Room schema v3, and flavor matrix |
| [**Encrypted Google Drive Sync**](docs/CLOUD_SYNC.md) | Zero-knowledge `AES-256-GCM` sync protocol and free Google Cloud OAuth setup |
| [**Adding Bank Notification Parsers**](docs/BANK_PARSERS.md) | `BankNotificationParser` interface, safety exclusions, and unit test template |
| [**Signing Keys, CI & Automated Releases**](docs/RELEASE_AND_SIGNING.md) | Persistent release keystore management, GitHub Actions, and SHA-256 release metadata |
| [**Wallet 3.0 Implementation Checklist**](docs/WALLET_3_0_CHECKLIST.md) | Complete engineering & verification audit for the v3.0 release |
| [**Security & Privacy Policy**](SECURITY.md) | Cryptographic details, signing fingerprints, and responsible vulnerability reporting |
| [**Changelog**](CHANGELOG.md) | Full semantic version history from `v2.0.0` through `v3.0.0` |
| [**Contributing Guide**](CONTRIBUTING.md) | Ground rules, local verification commands, and PR checklist |

---

<div align="center">

Distributed under the **MIT License** — see [LICENSE](LICENSE).  
Built by [**Ahamed Imtiaz Bhuiyan**](https://imtiazbhuiyan.com) · [Back to top ↑](#top)

</div>
