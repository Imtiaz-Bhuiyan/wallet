# Wallet — Native Android Personal Finance

A completely free, offline-first, privacy-focused native Android personal finance application built from scratch in **Kotlin + Jetpack Compose + Room + Jetpack Glance**.

- **Zero subscriptions, zero ads, zero tracking, zero paid APIs, forever.**
- **100% local Room SQLite single source of truth** with exact integer minor-unit & `BigDecimal` arithmetic (never floating-point).
- **Real Android `NotificationListenerService`** for local bank notification Auto Capture (LHV, Swedbank, SEB, Revolut, Wise, Google Wallet) with strict OTP/declined rejection, cross-app duplicate prevention, and a Review Inbox.
- **7 Native Jetpack Glance Home Screen Widgets** (Small, Medium, Large, Quick Add, Savings Goal, Upcoming Bills, Daily Allowance).
- **On-device ML Kit OCR Receipt Scanner** (completely local, zero cloud).
- **Saldori CSV, Wallet CSV, Bank CSV Column Mapper, Legacy Wallet v1 JSON Migration, AES-256-GCM Encrypted Backups & Printable PDF Reports**.
- **Optional Zero-Knowledge Encrypted Google Drive Sync (`appDataFolder`)** for multi-device phone + tablet sync with AES-256-GCM client-side encryption and Last-Write-Wins + Tombstone merging.
- **SHA-256 & Signing-Certificate Verified Automatic Updates** via GitHub Releases (available in `standard` seamless-sideload and `autocapture` full notification-listener editions).

---

## Project Structure

- `:app` — Main native Android application (`app.imtiaz.wallet.v2` by default so it installs safely alongside legacy `app.imtiaz.wallet` without losing data; supports `github` and `play` product flavors).
- `:test-bank-notifier` — Separate synthetic test APK that fires realistic Estonian/English bank notifications for emulator & device Auto Capture QA.
- `:macrobenchmark` — AndroidX Macrobenchmark module measuring cold startup (`StartupTimingMetric`) and scrolling jank (`FrameTimingMetric`).

## Local Build & Testing

Requires **JDK 17** and **Android SDK 35** (`compileSdk = 35`, `minSdk = 26`).

```bash
# Run all unit, parser, CSV, encryption, migration, cloud sync & 50k-row performance tests
./gradlew :app:testGithubStandardDebugUnitTest :app:testGithubAutocaptureDebugUnitTest

# Run Android Lint
./gradlew :app:lintGithubStandardDebug :app:lintGithubAutocaptureDebug

# Build Debug APKs + Synthetic Bank Notifier APK
./gradlew :app:assembleGithubStandardDebug :app:assembleGithubAutocaptureDebug :test-bank-notifier:assembleDebug

# Build Signed Release APKs (see docs/RELEASE_AND_SIGNING.md)
./gradlew :app:assembleGithubStandardRelease :app:assembleGithubAutocaptureRelease
```

## Documentation

- [Architecture & Database Schema](docs/ARCHITECTURE.md)
- [Optional Encrypted Google Drive Sync](docs/CLOUD_SYNC.md)
- [Signing Key Management, GitHub Actions & Releases](docs/RELEASE_AND_SIGNING.md)
- [Adding Bank Notification Parsers](docs/BANK_PARSERS.md)
