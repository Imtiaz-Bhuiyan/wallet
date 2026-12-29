# Changelog

All notable changes to **Wallet** are documented in this file.  
This project adheres to [Semantic Versioning](https://semver.org/) and increments Android `versionCode` monotonically (`major * 10000 + minor * 100 + patch`).

---

## [3.0.2] — 2026-12-29
### Added
- **Actionable Auto Capture Notifications & In-App Review Prompt:**
  - Each pending captured transaction now posts its own notification (`Approve €X.XX at Merchant?`) with **Approve**, **Edit**, and **Reject** actions, private lock-screen redaction, and direct `wallet://open/capture/{captureId}` deep linking.
  - Safe, unambiguous captures can be approved or rejected directly from the notification (strictly idempotent via `CaptureNotificationActionReceiver`, omitted from Standard & Play manifests); unsafe captures (missing account, duplicate, transfer, currency conflict, or clarification needed) open the Edit/review sheet instead of guessing.
  - Added an oldest-first in-app **Confirm Captured Transaction** bottom sheet (`1 OF N`) shown after unlocking whenever pending captures were ignored or dismissed, with **Approve**, **Edit**, **Reject**, and session-only **Later** snooze.
  - Added a clear **Notification Actions Off** banner in Auto Capture when Android `POST_NOTIFICATIONS` permission is not granted.
- **Dedicated Monthly Expenses Page:**
  - Tapping the red/coral **EXPENSES** (`This month ›`) card on Home now opens a dedicated Monthly Expenses screen with previous/next financial-month navigation, exact Home-reconciled total, split-aware category breakdown, labeled transfer fees, multi-currency isolation, daily spending bar chart, top merchants, search/category/account filters, and direct tap-to-edit transactions.

### Changed
- Removed the redundant `Balance Δ` line from the Home balance card while preserving internal sparkline and balance-change calculations.
- Configured Robolectric unit tests to fetch Android runtime jars from Google's Maven Central mirror to prevent CI `HTTP 429` rate limits.

---

## [3.0.1] — 2026-12-25
### Fixed
- **Auto Capture for LHV, Estonian Banks & Google Wallet:**
  - Added verified Play Store package IDs (`ee.lhv.app`, `ee.swedbank.bank`, `com.seb.estonia.mobile.android`, `ee.cooppank.mobilebank`, `ee.luminor.mobile`) and automatic alias matching so existing saved bank configs (`ee.lhv.mobile`, etc.) match real installed apps immediately without reconfiguring.
  - Added strictly guarded Google Play Services (`com.google.android.gms`) companion matching when **Google Wallet** is enabled so tap-to-pay alerts are captured reliably while non-payment Play Services alerts remain ignored.
  - Fixed the trailing currency symbol regex bug (`€\b`) that prevented European alerts formatted as `12,50 €` or `8.45 €` from matching, and added Unicode non-breaking space (`\u00A0`) and minus sign (`−`) normalization.
  - Expanded notification extraction to include `EXTRA_TITLE_BIG`, `EXTRA_TEXT_LINES`, and `EXTRA_SUB_TEXT`, and skipped empty notification group summaries.
  - Filtered the Auto Capture App Picker to show only apps actually installed on the device, added automatic `ON_RESUME` status refresh + a `Reconnect` rebind button, and added a privacy-safe **Last signal** diagnostic line (never storing raw text, amounts, or merchants).

### Changed
- Streamlined GitHub Release asset attachments to publish only the two signed APKs (`wallet-standard-v*.apk` and `wallet-autocapture-v*.apk`), while retaining full SHA-256 verification metadata in the release notes and GitHub's native asset digests.

---

## [3.0.0] — 2026-12-17
### Financial Integrity & Accounting Core
- Introduced centralized **`AccountingEngine`** shared across manual entry, edits, imports, captures, recurring rules, undo, analytics, insights, budgets, widgets, PDF reports, and sync:
  - Enforces strict transfer validation at the repository boundary (distinct source/destination accounts, currency matching, explicit cross-currency credited amounts, non-negative transfer fees).
  - Counts transfer fees once in spending and excludes internal transfer principals from income/spending totals.
  - Reconciles split allocations across budgets, budget alerts, analytics, insights, category filters, exports, and widgets, including uncategorised amounts.
  - Adds non-destructive **Ledger Health Audit** (`auditLedger`) with previewed, user-confirmed repairs.
- Hardened **Auto Capture & Duplicate Detection**:
  - Checks approved package status before extracting notification extras.
  - Serializes ingestion and approvals via `Mutex` + Room transactions for strict idempotency (prevents concurrent or post-restart double-posting).
  - Never falls back to the first account on unmatched cards, ambiguous last-4 digits, or currency conflicts.
  - Excludes `NEEDS_CLARIFICATION`, `DUPLICATE`, `TRANSFER`, unmatched accounts, and currency conflicts from **Approve All** in both UI and repository.
  - Distinguishes repeated purchases with distinct verified references even when Android reuses a `notificationKey`.
- **Complete Atomic Undo:** Undoing a newly created transaction with a recurring rule or template removes only the newly created records; undoing a deletion restores parent, splits, capture links, and sync tombstones atomically.
- **Balances, Budgets & Currencies:**
  - Isolated per-account monthly cash flow, balance change, and true balance history sparkline on every Home carousel slide.
  - Multi-currency `All Accounts` grouping (never sums raw EUR + USD without an explicit rate).
  - User-selectable Primary Home Budget with `NO_BUDGET` / `ON_TRACK` / `EXHAUSTED` / `OVERSPENT` states and exact floor-divided daily allowance + remainder preservation.
  - Added 3-decimal currencies (`KWD`, `BHD`, `OMR`), checked minor-unit arithmetic (`safeAdd`/`safeSubtract`/`safeMultiply`), and DST/midnight half-open date ranges.

### Imports, Backups, Cloud Sync & Exports
- Upgraded **CSV Import/Export** to backward-compatible **Wallet CSV v3** preserving transfer targets, cross-currency amounts, fees, signed adjustments, references, and splits while keeping **Saldori CSV** working identically; added in-file & account-scoped duplicate detection, ambiguous date diagnostics (`row`/`column`/`value`/`suggestion`), and post-import edit preservation on batch undo.
- Hardened **Backup & Restore** (`schemaVersion = 3`): rejects unsupported future schemas, distinguishes same-name multi-currency accounts during Merge, remaps splits/budgets/goals/rules/debts cleanly, and preserves existing ledgers on failed restores.
- Added **split allocation sync** (`SyncSplitDto`) to **Encrypted Google Drive Sync**.
- Removed the silent 400-row cutoff from **PDF Financial Reports**, paginating all rows with reconciled per-currency totals and emitting export success only after closing the output stream cleanly.

### UI, UX, Accessibility & Release Hardening
- **Home:** Toned-down Dark Mode summary card saturation, removed duplicate monthly net from bottom bar, renamed `TODAY` to `SPENT TODAY`, default section order brings Recent Activity above Insights for new users (preserving existing users' saved layouts), dotted fill under true balance trends (flat baseline when empty), single-card snapped Insights pager with dots, optional Upcoming Bills card, live layout preview + **Reset layout** + Primary Budget selector + opt-in Pixel Wallet mascot.
- **Transaction Entry, Activity, More, Receipts & Analytics:** Sticky Save bar for no-scroll purchase entry, `Done` advances focus to Merchant, expandable groups, live split remainder feedback, `rememberSaveable` draft retention, discard confirmation; visible Activity overflow menu (Edit/Duplicate/Delete) & split portion labels; grouped plain-language More hub; local downsampled **Receipt Gallery**, selectable **Monthly Report**, and **Ledger Audit**; unified scoped Analytics with tap tooltips, Income/Expense/Net period comparisons, and text equivalents.
- **Updater, Manifests & CI:** Strict edition & SHA-256 verification in `UpdateVerifier` (zero cross-edition fallback), stripped `REQUEST_INSTALL_PACKAGES` from `play` manifests, added merged-manifest assertions and end-to-end synthetic `NotificationListenerService` + 501-row PDF emulator verification to CI, plus reproducible `.github/workflows/benchmark.yml`.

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
