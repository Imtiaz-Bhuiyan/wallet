<div align="center">

<img src="docs/assets/wallet-icon.png" alt="Wallet App Icon" width="112" height="112" />

# Wallet

**A completely free, offline-first, privacy-focused native Android personal finance app.**

Built from scratch with **Kotlin, Jetpack Compose, Material 3, Room & Jetpack Glance** — combining Nothing OS-inspired dot-matrix details, expressive Bento layouts, and exact integer financial arithmetic.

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
  <a href="#-download"><strong>Download APK</strong></a> •
  <a href="#-screenshots"><strong>Screenshots</strong></a> •
  <a href="#-key-features"><strong>Features</strong></a> •
  <a href="#-architecture"><strong>Architecture</strong></a> •
  <a href="docs/CLOUD_SYNC.md"><strong>Encrypted Sync</strong></a> •
  <a href="#-build-locally"><strong>Build Locally</strong></a>
</p>

</div>

---

## ✨ Why Wallet?

Most personal finance apps lock basic features behind monthly subscriptions, inject ads, or require cloud accounts that harvest your transaction history. **Wallet does the opposite:**

- **100% Free Forever** — No subscriptions, no paywalled tiers, no ads, no artificial limits on accounts, budgets, categories, or transactions.
- **Offline-First & Private by Default** — Your ledger lives in a local Room SQLite database on your device. Zero analytics SDKs, zero trackers, zero mandatory sign-in.
- **Exact Financial Math** — Every monetary figure is stored in integer minor units (`Long`) and calculated with `BigDecimal` — never floating-point.
- **Expressive Native Performance** — Pure Jetpack Compose targeting 60fps / 120Hz scrolling with Paging 3, indexed SQL queries, and tested up to 50,000 transactions.

---

## 📱 Screenshots

All screenshots below are real, unedited captures from Wallet running on Android 14 with synthetic demo data in both **Dark Mode** and independently designed **Light Mode**.

### Dark Mode (Nothing Bento Kinetic)

| Home Dashboard | Quick Entry Keypad | Activity History | Analytics & Charts |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home-dark.png" alt="Home Dashboard Dark Mode" width="210" /> | <img src="docs/screenshots/add-transaction-dark.png" alt="Add Transaction Calculator Sheet" width="210" /> | <img src="docs/screenshots/activity-dark.png" alt="Activity History Dark Mode" width="210" /> | <img src="docs/screenshots/analytics-dark.png" alt="Analytics Charts Dark Mode" width="210" /> |

### Light Mode, Modules & Local Auto Capture

| Home Dashboard (Light) | Activity History (Light) | Appearance & Icons | Auto Capture Lab | More Hub |
| :---: | :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/home-light.png" alt="Home Dashboard Light Mode" width="170" /> | <img src="docs/screenshots/activity-light.png" alt="Activity History Light Mode" width="170" /> | <img src="docs/screenshots/appearance-light.png" alt="Appearance & Theme Customisation" width="170" /> | <img src="docs/screenshots/autocapture-dark.png" alt="Local Bank Notification Parser Lab" width="170" /> | <img src="docs/screenshots/more-dark.png" alt="More Modules Bento Grid" width="170" /> |

---

## 📦 Download

Signed release APKs are published automatically via GitHub Actions with SHA-256 checksums and built-in in-app updates (**More → App Updates**).

| Edition | APK File | Recommended For |
|---|---|---|
| **Standard** *(Recommended)* | [`wallet-standard-v2.2.1.apk`](https://github.com/Imtiaz-Bhuiyan/wallet-native-android/releases/latest) | **Most users.** Seamless direct Android installation without Google Play Protect notification-listener blocks. Includes every feature except automatic bank notification reading. |
| **Auto Capture** | [`wallet-autocapture-v2.2.1.apk`](https://github.com/Imtiaz-Bhuiyan/wallet-native-android/releases/latest) | **Power users.** Adds Android `NotificationListenerService` for local automatic bank notification capture (LHV, Swedbank, SEB, Revolut, Wise, Google Wallet). |

> Both editions share the same application ID (`app.imtiaz.wallet.v2`) and persistent release signing certificate (`SHA-1: FF:9F:BC:61:C0:7B:92:BB:0E:25:49:AB:46:F0:3A:DE:E8:09:4C:8E`), so you can upgrade or switch between them in place without losing any data.

---

## 🚀 Key Features

### Core Money Management
- **Nothing Bento Kinetic Dashboard** — Swipeable account balance carousel with live cubic Bézier sparkline, 2×2 pastel summary cards, local spending insights, privacy mask toggle, and reorderable sections.
- **Fast Transaction Entry** — Custom bottom sheet with built-in calculator keypad (`+`, `-`, `×`, `÷`), split transactions, templates, tags, reimbursable tracking, receipt photos, and instant snackbar undo.
- **Unlimited Accounts & Transfers** — Cash, Bank, Debit, Credit, Savings, Digital Wallet, Investment, and Custom accounts; atomic transfers with optional fees, cross-currency conversion (manual or opt-in free ECB/Frankfurter rates), and balance reconciliation.
- **Budgets, Goals & Recurring Payments** — Daily/weekly/monthly/yearly/custom budgets with rollover and 50/75/90/100% threshold alerts; savings goals with required monthly contribution tracking; WorkManager-backed recurring rules & subscription cost summaries.
- **Interactive Analytics & Financial Calendar** — Income vs. expenses bars, category donut chart (tap to drill down), balance trend line, daily spending heatmap, top merchants, weekday breakdown, and monthly calendar cashflow map.

### Automation, Sync & Privacy
- **Local Bank Notification Auto Capture** *(Auto Capture edition)* — Real Android `NotificationListenerService` supporting English & Estonian bank formats (LHV, Swedbank, SEB, Revolut, Wise, Google Wallet). Drops OTPs, logins, and declined charges immediately; prevents duplicates across bank + Google Wallet + recurring rules; includes a Review Inbox and live Parser Lab.
- **Optional Zero-Knowledge Encrypted Google Drive Sync** — End-to-end encrypted (`AES-256-GCM` + `PBKDF2-SHA256`) multi-device sync using Google Drive's private `appDataFolder` scope with Android Keystore passphrase sealing and Last-Write-Wins + delete tombstones. See [docs/CLOUD_SYNC.md](docs/CLOUD_SYNC.md).
- **On-Device Receipt Scanner** — Offline ML Kit OCR extracting merchant, date, and total with mandatory user review before saving.
- **Import, Export & Encrypted Backups** — Saldori CSV, Wallet CSV/JSON, custom CSV column-mapping wizard with full batch undo, legacy Wallet v1 migration, printable PDF financial reports, and scheduled SAF encrypted backups.
- **7 Native Jetpack Glance Widgets** — Small, Medium, Large, Quick Add, Savings Goal, Upcoming Bills, and Daily Allowance widgets that respect privacy mode and theme colours.
- **Security & Personalisation** — BiometricPrompt + salted PBKDF2 PIN lock, inactivity auto-lock, `FLAG_SECURE` screenshot/recents protection, Dark / Light / AMOLED / System / Dynamic Material You themes, 6 accent presets, and 4 switchable adaptive app icons.
- **Verified In-App Updater** — Checks public GitHub Releases and verifies SHA-256 checksum, package name, signing certificate digest, and `versionCode` before handing off to Android's system installer.

---

## 🏗 Architecture

Wallet uses **MVVM + Repository Pattern + Unidirectional Data Flow**, with Room as the single source of truth and strict isolation between offline financial logic and opt-in network features.

```mermaid
flowchart LR
    UI["Jetpack Compose UI\n(Dark / Light / AMOLED + 7 Glance Widgets)"] <--> VM["WalletAppViewModel\n(StateFlow & Paging 3)"]
    VM --> Repo["Repositories\n(Wallet • Capture • Backup • CloudSync • Update)"]
    Repo --> Domain["Pure Kotlin Domain Engines\n(MoneyMath • Budgets • Insights • Parsers • Crypto • Sync Merge)"]
    Repo --> Room[("Room SQLite v3\n19 Indexed Tables")]
    Repo --> DS[("Jetpack DataStore\nKeystore-Sealed Prefs")]
    Workers["WorkManager\n(Recurring • Alerts • Backups • Sync • Updates)"] --> Repo
    NLS["NotificationListenerService\n(Auto Capture Edition)"] --> Repo
```

### Project Modules

| Module | Responsibility |
|---|---|
| `:app` | Native Kotlin + Jetpack Compose application (`github`/`play` × `standard`/`autocapture` flavors) |
| `:test-bank-notifier` | Standalone synthetic bank notification generator APK for emulator & device Auto Capture QA |
| `:macrobenchmark` | AndroidX Macrobenchmark suite measuring cold startup (`StartupTimingMetric`) and frame jank (`FrameTimingMetric`) |

### Tech Stack

| Category | Technologies |
|---|---|
| **UI & Design** | Jetpack Compose, Material 3, Space Grotesk / Inter / Silkscreen bundled fonts, Jetpack Glance |
| **State & Concurrency** | Kotlin Coroutines, `StateFlow`, Navigation Compose, Paging 3 |
| **Persistence & Sync** | Room SQLite (schema v3 + migrations), Jetpack DataStore, Google Drive REST v3 (`drive.appdata`) |
| **Background & System** | WorkManager, `NotificationListenerService`, `BiometricPrompt`, Android Keystore, Storage Access Framework |
| **On-Device Intelligence** | Google ML Kit Text Recognition (offline OCR), local rule-based categorisation & insights engines |
| **Quality & Delivery** | JUnit 4, Robolectric, Truth, Compose UI Tests, Android Lint, GitHub Actions CI & Signed Releases |

---

## 🛠 Build Locally

### Prerequisites
- **JDK 17**
- **Android SDK 35** (`compileSdk = 35`, `minSdk = 26`)

### Commands

```bash
# Clone the repository
git clone https://github.com/Imtiaz-Bhuiyan/wallet-native-android.git
cd wallet-native-android

# Run all unit, parser, CSV, encryption, migration, cloud sync & 50k-row scale tests
./gradlew :app:testGithubStandardDebugUnitTest :app:testGithubAutocaptureDebugUnitTest

# Run Android Lint across both editions
./gradlew :app:lintGithubStandardDebug :app:lintGithubAutocaptureDebug

# Build debug APKs + synthetic bank notifier APK
./gradlew :app:assembleGithubStandardDebug :app:assembleGithubAutocaptureDebug :test-bank-notifier:assembleDebug

# Build signed release APKs (requires keystore env vars — see docs/RELEASE_AND_SIGNING.md)
./gradlew :app:assembleGithubStandardRelease :app:assembleGithubAutocaptureRelease
```

---

## 📚 Documentation

- **[Architecture & Database Design](docs/ARCHITECTURE.md)** — Layer separation, Room schema v3, flavor matrix, and legacy Wallet v1 migration
- **[Optional Encrypted Cloud Sync](docs/CLOUD_SYNC.md)** — Zero-knowledge AES-256-GCM design and free 3-minute Google Cloud OAuth setup
- **[Adding Bank Notification Parsers](docs/BANK_PARSERS.md)** — Extending Auto Capture for new banks and languages
- **[Signing Keys, CI & Automated Releases](docs/RELEASE_AND_SIGNING.md)** — Persistent keystore management, GitHub Actions secrets, and update verification
- **[Security & Privacy Policy](SECURITY.md)** — Cryptographic specs, signing certificate fingerprints, and vulnerability disclosure
- **[Changelog](CHANGELOG.md)** — Full semantic release history
- **[Contributing Guide](CONTRIBUTING.md)** — Guidelines, tests, and PR checklist

---

## 📄 License

Distributed under the **MIT License** — see [LICENSE](LICENSE) for details.  
Built with care by [Ahamed Imtiaz Bhuiyan](https://imtiazbhuiyan.com).
