# Architecture & Database Design

## Layer Separation

1. **Core (`app.imtiaz.wallet.core`)**
   - `model/`: Exact minor-unit `Long` monetary arithmetic (`MoneyMath`) + `BigDecimal` expression evaluator + `CurrencyCatalog`.
   - `designsystem/`: Custom Material 3 palette (Dark, Light, AMOLED, Custom Accent, Optional Dynamic Android Colors), bundled open-source fonts (`Space Grotesk`, `Inter`, `Silkscreen`), reusable Bento cards, custom themed pickers, calculator keypad, and WCAG AA contrast utilities.
   - `database/`: Room database (`WalletDatabase`, schema v2 with exported JSON schemas and tested `MIGRATION_1_2`) across 18 normalized tables with SQLite indexes for 50,000+ transactions and `PagingSource` queries.
   - `preferences/`: Jetpack DataStore preferences for theme, formatting, privacy, backup schedule, and update channels.
   - `security/`: PBKDF2WithHmacSHA256 salted PIN hashing, AES-256-GCM authenticated backup encryption, Android Keystore AES key helper, SHA-256 verification.

2. **Domain (`app.imtiaz.wallet.domain`)**
   - Pure Kotlin deterministic engines: `BalanceAndBudgetEngine`, `InsightsEngine`, `NotificationParserEngine`, `DuplicateDetector`, `CategorisationEngine`, `CsvImportExportEngine`, `BackupEngine`, `ReceiptOcrParser`, `UpdateVerifier`.

3. **Data & Services (`data/repository/`, `service/`, `widget/`)**
   - `WalletRepository`, `CaptureRepository`, `BackupRepository`, `UpdateRepository`, `ExchangeRateRepository`.
   - `WalletNotificationListenerService` (real independent Android notification listener).
   - WorkManager workers: `RecurringTransactionsWorker`, `BudgetAlertWorker`, `ScheduledBackupWorker`, `AppUpdateCheckWorker`.
   - 7 Jetpack Glance home screen widgets refreshed automatically on data changes.

4. **Features (`feature/`)**
   - Unidirectional data flow via `WalletAppViewModel` (`StateFlow` + `PagingData`) and Jetpack Compose screens.

## Legacy Wallet (`app.imtiaz.wallet`) Compatibility

Because the original WebView-based Wallet (`app.imtiaz.wallet`) signing keystore is not stored on this machine, Wallet 2.0 uses `applicationId = "app.imtiaz.wallet.v2"` by default so users can install Wallet 2.0 **side-by-side** without uninstalling the previous app first.

Users can export JSON or CSV from the old app and import it via **More → Import & Export → Wallet v1/v2 JSON** (or **Backups → Restore File**), where `BackupEngine.migrateLegacyV1Json` safely maps accounts, categories, opening balances, and transactions into Room.

If the original release keystore is later supplied, you can build with `-PwalletAppId=app.imtiaz.wallet` to preserve the original package ID.
