# Architecture & Database Design

## Layer Separation

Wallet follows **MVVM + Unidirectional Data Flow (UDF)** with a strict single source of truth in Room SQLite and clear separation between offline financial logic and opt-in network components:

1. **Core (`app.imtiaz.wallet.core`)**
   - `model/`: Exact minor-unit `Long` monetary arithmetic (`MoneyMath`), `BigDecimal` expression evaluator, `CurrencyCatalog`, and domain enums (`ThemeMode`, `AccentPreset`, `CloudSyncMode`, `AppIconChoice`).
   - `designsystem/`: Custom Material 3 palette (**Nothing Bento Kinetic** Dark, independently tuned Light, AMOLED Black, Custom Accents, Optional Dynamic Android Colors), bundled open-source fonts (`Space Grotesk`, `Inter`, `Silkscreen`), Bento cards, custom themed pickers, calculator keypad, and WCAG AA contrast helpers.
   - `database/`: Room database (`WalletDatabase`, **schema v3** with exported JSON schemas and tested `MIGRATION_1_2` + `MIGRATION_2_3`) across 19 normalized tables (`accounts`, `categories`, `transactions`, `transaction_splits`, `budgets`, `savings_goals`, `goal_contributions`, `recurring_rules`, `recurring_price_history`, `categorisation_rules`, `merchant_corrections`, `bank_app_configs`, `captured_notifications`, `transaction_templates`, `import_batches`, `backup_records`, `exchange_rates`, `debt_entries`, `sync_tombstones`) with indexed queries for 50,000+ transactions and Paging 3 support.
   - `preferences/`: Jetpack DataStore preferences for appearance, formatting, privacy, backup schedule, cloud sync settings, and update channels.
   - `security/`: Salted `PBKDF2WithHmacSHA256` PIN hashing, `AES-256-GCM` authenticated backup/sync encryption, Android Keystore AES key sealing (`sealWithKeystore` / `unsealWithKeystore`), and SHA-256 APK verification.

2. **Domain (`app.imtiaz.wallet.domain`)**
   - Pure Kotlin, zero-Android-dependency engines:
     - `AccountingEngine` (shared validation, transfer/fee accounting, split allocation expansion, non-destructive ledger audit)
     - `BalanceAndBudgetEngine` (per-slide balance history, multi-currency grouping, primary budget selection, floor-divided daily allowance + remainder, upcoming bills, half-open DST-safe date ranges)
     - `InsightsEngine`
     - `NotificationParserEngine` & `DuplicateDetector`
     - `CategorisationEngine`
     - `CsvImportExportEngine` (Saldori CSV + Wallet CSV v3 interchange)
     - `BackupEngine` (schema v3 validation, future-schema guard, uncapped multi-page PDF plan & writer)
     - `CloudSyncEngine` (AES-256-GCM envelope crypto + deterministic Last-Write-Wins, split sync & tombstone merge)
     - `ReceiptOcrParser`
     - `UpdateVerifier` (strict edition + SHA-256 verification)

3. **Data, Services & Widgets (`data/repository/`, `service/`, `widget/`)**
   - Repositories: `WalletRepository`, `CaptureRepository`, `BackupRepository`, `CloudSyncRepository`, `UpdateRepository`, `ExchangeRateRepository`.
   - `WalletNotificationListenerService` (included in `autocapture` edition; cleanly stripped from `standard` edition via flavor manifest).
   - WorkManager workers: `RecurringTransactionsWorker`, `BudgetAlertWorker`, `ScheduledBackupWorker`, `CloudSyncWorker`, `AppUpdateCheckWorker`.
   - 7 Jetpack Glance home screen widgets refreshed automatically after local edits or cloud sync pulls.

4. **Features (`feature/`)**
   - Reactive `WalletAppViewModel` exposing strictly typed `StateFlow` & `PagingData` streams (no unchecked array casts), collected at each NavHost destination to avoid unnecessary root recompositions, with adaptive navigation (`WalletFloatingBottomBar` on phones, `WalletAdaptiveNavRail` on tablets/landscape `>= 600dp`).

## Dual Edition & Distribution Flavor Matrix

Gradle builds combine two product flavor dimensions (`distribution` × `edition`):

- `distribution`: `github` (in-app SHA-256 verified GitHub Releases updater) vs `play` (Google Play variant with `app/src/play/AndroidManifest.xml` removing `REQUEST_INSTALL_PACKAGES` and disabling GitHub self-updates).
- `edition`: `standard` (omits `BIND_NOTIFICATION_LISTENER_SERVICE`) vs `autocapture` (full local bank notification listener).

Both `standard` and `autocapture` share `applicationId = "app.imtiaz.wallet.v2"` and the exact same release signing certificate so users can switch editions in place without losing data. CI verifies all merged manifests automatically.

## Legacy Wallet (`app.imtiaz.wallet`) Compatibility

Because Wallet 2.x/3.x uses `applicationId = "app.imtiaz.wallet.v2"` by default, users can install it **side-by-side** alongside any legacy `app.imtiaz.wallet` install without uninstalling first. Export JSON or CSV from the legacy app and import via **More → Import & Export** (`BackupEngine.migrateLegacyV1Json`).
