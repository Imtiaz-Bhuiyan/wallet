# Wallet 3.0 Implementation & Verification Checklist

- **Baseline:** `v2.2.1` (`commit 9579284` on `main`)
- **Working Branch:** `feat/wallet-3.0`
- **Target Version:** `3.0.0` (`versionCode = 30000`)
- **Release Gate:** Local verification complete; **no release, tag, push, or external publishing performed (awaiting explicit user approval)**.

---

## Batch Status Tracker

| Batch | Area | Status | Evidence / Tests |
|---|---|---|---|
| **0** | Baseline inspection, branch `feat/wallet-3.0`, checklist | **Done** | Inspected git, Gradle flavors, Room v2/v3 schemas, CI, repositories, engines |
| **1** | Accounting Core A & B: Transfers, Notification Capture/Approval, Duplicate Detection, Splits, Complete Undo, Ledger Audit/Repair | **Done** | `AccountingEngine`, `DuplicateDetector`, `CaptureRepository`, `WalletRepository`, `Wallet30RegressionTest` scenarios 1–7, 13 (all passing) |
| **2** | Accounting Core C: Per-Slide Account Metrics & Sparkline, Multi-Currency All Accounts, Primary Budget & Daily Allowance Math, Checked MoneyMath (EUR/JPY/KWD), Injectable Clock & DST/Date Boundaries | **Done** | `BalanceAndBudgetEngine`, `MoneyMath`, `UserPreferences`, `Wallet30RegressionTest` scenarios 8, 9 + `currenciesPrecisionDstAndBackupFutureSchemaGuard` (all passing) |
| **3** | Data Integrity: Saldori CSV & Wallet CSV v3 (Transfers/Fees/Splits/Adjustments), JSON & Encrypted Backup Replace/Merge + Splits, Cloud Sync Splits, Uncapped Paginated Multi-Currency PDF Export | **Done** | `CsvImportExportEngine`, `BackupEngine`, `BackupRepository`, `CloudSyncEngine`, `CloudSyncRepository`, `Wallet30RegressionTest` scenarios 6, 10–12, 15 (all passing) |
| **4** | UI & Design Refresh: Home (reduced dark-mode card saturation, dotted true trend fill, single-card snapped Insights, Upcoming Bills, Live Preview & Reset Layout, Primary Budget, opt-in Pixel Mascot), Fast No-Scroll Transaction Editor, Activity Duplicate/Split Labels/Persistence, Grouped Plain-Language More Hub, Receipt Gallery, Selectable Monthly Report & Ledger Audit, Unified Scoped Analytics + Text Equivalents | **Done** | `WalletColors`, `WalletComponents`, `WalletPickers`, `WalletAppViewModel`, `HomeDashboardScreen`, `TransactionEditorSheet`, `ActivityHistoryScreen`, `AutoCaptureScreen`, `MoreHubScreen`, `PersonalisationExtrasScreen`, `AnalyticsScreen`, `ImportExportScreen`, `BackupRestoreScreen`, `AppUpdatesScreen`, `MainActivity`; 0 lint errors across both editions |
| **5** | Architecture, Performance, Updater & CI: Destination-scoped flow collection, Typed Dashboard State, Strict Edition/Checksum `UpdateVerifier`, Play Manifest Stripping (`REQUEST_INSTALL_PACKAGES`), Hardened `run-emulator-tests.sh`, `WalletInstrumentedUiTest` real listener + 501-row PDF test, `WalletStartupAndScrollBenchmark`, `.github/workflows/ci.yml` + `benchmark.yml` | **Done (Local)** | Merged manifests verified (`standard` omits `BIND_NOTIFICATION_LISTENER_SERVICE`; `play` omits `REQUEST_INSTALL_PACKAGES`); 44×2=88 unit tests pass; 0 lint errors; all debug + androidTest + benchmark APKs build cleanly. *Hardware emulator & 120Hz device runs require CI runner / physical phone.* |
| **6** | GitHub Presentation, Documentation Refresh & Handoff Summary | **Done** | Updated `README.md`, `CHANGELOG.md`, `docs/ARCHITECTURE.md`, `docs/CLOUD_SYNC.md`, `docs/RELEASE_AND_SIGNING.md`, `docs/WALLET_3_0_CHECKLIST.md` |

---

## Mandatory 15 Regression Scenarios (Section 6)

| # | Scenario | Status | Verified Test Method |
|---|---|---|---|
| 1 | Bank €500, cash €100, transfer €100 + €2 fee (and fee-free variant) | **PASS** | `Wallet30RegressionTest.scenario01_transferWithAndWithoutFee_balancesAndSpendingExact` |
| 2 | Cross-currency transfer €100 → USD $108 with €1 fee (no raw currency mixing) | **PASS** | `Wallet30RegressionTest.scenario02_crossCurrencyTransfer_preservesExactBookedAmountsAndNeverSumsRawCurrencies` |
| 3 | Ambiguous internal transfer + 2 ordinary pending expenses → Approve All | **PASS** | `Wallet30RegressionTest.scenario03_bulkApprove_skipsAmbiguousTransferAndApprovesEligibleOnly` |
| 4 | Two concurrent approvals of one €12.50 capture + retry after restart | **PASS** | `Wallet30RegressionTest.scenario04_concurrentAndRestartedApproval_isStrictlyIdempotent` |
| 5 | Two €12.50 purchases at same merchant with distinct refs + reused key; replay known ref | **PASS** | `Wallet30RegressionTest.scenario05_distinctReferencesWithReusedKey_preservedAndReplayIgnored` |
| 6 | €50 split (€30 groceries + €20 household) vs €100/€60 budgets + delete/undo/restore/merge/sync | **PASS** | `Wallet30RegressionTest.scenario06_splitTransaction_budgetsUndoRestoreMergeAndSync` |
| 7 | Save monthly €15 expense + template, immediately undo, advance 1 cycle | **PASS** | `Wallet30RegressionTest.scenario07_createWithRecurringAndTemplate_undoRemovesOnlyNewArtifacts` |
| 8 | Two accounts (+€600 vs -€80) → separate per-account monthly nets & balance histories | **PASS** | `Wallet30RegressionTest.scenario08_perAccountMonthlyNetAndSparkline_areIsolated` |
| 9 | €441.71 remaining / 15 days incl. today → €29.44/day + €0.11 remainder; 0 at exhaustion | **PASS** | `Wallet30RegressionTest.scenario09_dailyAllowance_floorDivisionPreservesRemainderAndNoDivZero` |
| 10 | Saldori CSV import → €174.78 spending, rerun adds €0, undo restores balances | **PASS** | `Wallet30RegressionTest.scenario10_saldoriCsvImport_dedupesRerunAndBatchUndoRestores` |
| 11 | Wallet CSV round-trip (transfer, fee, split, negative adjustment, quoted multiline note) | **PASS** | `Wallet30RegressionTest.scenario11_walletCsvRoundTrip_preservesAllFieldsAndBlocksBrokenTransfer` |
| 12 | Export 501 transactions to PDF → all 501 across pages with reconciled totals | **PASS** | `Wallet30RegressionTest.scenario12_pdfExport501Transactions_paginatesAllWithReconciledTotals` (layout plan on JVM) + `WalletInstrumentedUiTest.pdfExport_501Transactions_writesValidMultiPagePdfBytes` (Android `PdfDocument`, compiles cleanly; executes on Android emulator/device) |
| 13 | Unsupported, declined, login, OTP, unapproved notification → zero entry/storage | **PASS** | `Wallet30RegressionTest.scenario13_sensitiveAndUnapprovedNotifications_neverStored` |
| 14 | Auto Capture update with only Standard asset or mismatched SHA-256 → rejected | **PASS** | `Wallet30RegressionTest.scenario14_updateVerifier_enforcesStrictEditionAndDigest` |
| 15 | Upgrade populated v2.2.1 DB → v3.0.0, restart offline, re-run workers → no duplicates | **PASS** | `Wallet30RegressionTest.scenario15_upgradeFromV221_preservesDataAndWorkersAreIdempotent` |

---

## Remaining Device / Emulator Checks (Not Available on Local Windows Host)
1. **GitHub Actions Android 14 Emulator Run (`ci.yml`):** Capture updated Wallet 3.0 Light/Dark screenshots, run `WalletInstrumentedUiTest.syntheticNotificationListener_capturesApprovedPaymentAndDropsSensitiveMessages`, and execute Android `PdfDocument` 501-row byte test.
2. **Physical Reference Device QA (e.g. Samsung Galaxy @ 120Hz):** Run `:macrobenchmark:connectedBenchmarkAndroidTest` on a populated 50,000-row database to measure actual cold start, p95 frame time, and `< 5%` janky-frame target; manually verify 320/360/412dp & tablet layouts, 100%/130%/200% font scaling, TalkBack traversal, gesture vs 3-button navigation, and real bank notifications.
