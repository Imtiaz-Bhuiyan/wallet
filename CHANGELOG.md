# Changelog

All notable changes to **Wallet** are documented in this file.  
This project adheres to [Semantic Versioning](https://semver.org/) and increments Android `versionCode` monotonically (`major * 10000 + minor * 100 + patch`).

---

## [2.2.1] — 2026-12-16
### Changed
- Decluttered the Home Dashboard top header by removing redundant Privacy Eye and Auto Capture inbox buttons (privacy hide/reveal stays inside the Balance Card; Auto Capture remains in **More**).
- Added single-line overflow guards on the header date label so greetings and dates never clip or wrap on compact phone widths.

---

## [2.2.0] — 2026-12-16
### Added
- **Nothing Bento Kinetic UI Refresh** for both Dark Mode and independently tuned Light Mode:
  - Hero balance card with 3×6 Nothing OS dot-matrix corner grid, high-contrast obsidian monthly-net pill, and smooth cubic Bézier sparkline.
  - Circular monochrome Quick Action buttons (`Expense`, `Income`, `Transfer`, `Budget`).
  - Solid pastel 2×2 Bento financial summary cards (**Income**, **Expenses**, **Budget Left**, **Daily Allowance**) plus compact **Today / Net** bar.
  - Grouped **Recent Activity** rounded container card with hairline dividers and tabular numerals.
- **New Electric Lime Adaptive App Icon:** Tilted two-layer geometric wallet vector mark (`#C0F902` on `#000000`) with matching **Noir Lime**, **Lavender**, **Paper Mono**, and Android 13+ `<monochrome>` Material You themed icon variants.

---

## [2.1.0] — 2026-12-15
### Added
- **Optional Zero-Knowledge Encrypted Google Drive Sync (`appDataFolder`):**
  - Client-side `AES-256-GCM` + `PBKDF2WithHmacSHA256` encryption before upload (`wallet_sync_v3.walletenc`).
  - Sync passphrase sealed locally using Android Keystore — never stored in plain text.
  - Restricted strictly to `https://www.googleapis.com/auth/drive.appdata` (zero access to user Drive files).
  - Room schema **v2 → v3** migration (`MIGRATION_2_3`) adding `syncUuid`, `updatedAtEpochMs`, and `sync_tombstones` for conflict-safe two-way Last-Write-Wins + delete propagation across phones and tablets.
  - Manual, Wi-Fi-only, and Any-Network WorkManager background sync modes (debounced 15s after edits + hourly).
  - Dedicated **Cloud Sync** screen with OAuth setup helper and Pause / Delete Cloud Copy controls.

---

## [2.0.2] — 2026-12-15
### Added
- **Dual APK Editions** (`standard` & `autocapture`) sharing the same package ID (`app.imtiaz.wallet.v2`) and persistent release signing key:
  - `standard`: Strips `BIND_NOTIFICATION_LISTENER_SERVICE` for seamless direct installation without Google Play Protect Enhanced Fraud Protection blocks.
  - `autocapture`: Includes the full local `NotificationListenerService` for automatic bank notification reading.
- Edition-aware in-app GitHub Releases updater that matches the installed edition's APK and SHA-256 checksum automatically.

### Fixed
- Removed unused `QUERY_ALL_PACKAGES` permission.
- Polished `AppUpdatesScreen` version header layout and release notes formatting.

---

## [2.0.1] — 2026-12-15
### Fixed
- Fixed first-launch seeding race condition between Room `Callback.onCreate` and `WalletApplication.onCreate` using a `Mutex` + transaction + startup deduplication pass.
- Enabled deleting any category (including built-in defaults) with a confirmation dialog and safe foreign-key cleanup.

---

## [2.0.0] — 2026-12-15
### Added
- Complete ground-up native Android rebuild in **Kotlin, Jetpack Compose, Material 3, Room, Paging 3, DataStore, WorkManager, BiometricPrompt, ML Kit OCR, and Jetpack Glance**.
- Exact integer minor-unit (`Long`) & `BigDecimal` financial calculations (zero floating-point storage).
- Unlimited accounts, transfers (including cross-currency & fees), categories, budgets, savings goals, recurring schedules, smart categorisation rules, debts & reimbursements.
- Local bank notification Auto Capture (`NotificationListenerService`) with OTP/declined rejection, duplicate prevention, Review Inbox, and Parser Lab.
- 7 Jetpack Glance home screen widgets, on-device ML Kit Receipt Scanner, Saldori/Wallet/Bank CSV importer with batch undo, AES-256-GCM encrypted SAF backups, printable PDF reports, and SHA-256 + signing-certificate verified GitHub Releases updater.
