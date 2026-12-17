# Wallet 3.0 Implementation & Verification Checklist

- **Baseline:** `v2.2.1` (`commit 9579284` on `main`)
- **Working Branch:** `feat/wallet-3.0`
- **Target Version:** `3.0.0` (`versionCode = 30000`)
- **Release Gate:** Local verification complete; **no release/tag/publishing without explicit user approval**.

---

## Batch Status Tracker

| Batch | Area | Status | Evidence / Tests |
|---|---|---|---|
| **0** | Baseline inspection, branch `feat/wallet-3.0`, checklist | Done | Inspected git, Gradle flavors, Room v2/v3 schemas, CI, repositories, engines |
| **1** | Accounting Core A & B: Transfers, Notification Capture/Approval, Duplicate Detection, Splits, Complete Undo, Ledger Audit/Repair | In Progress | `Wallet30AccountingRegressionTest` |
| **2** | Accounting Core C: Per-Slide Account Metrics & Sparkline, Multi-Currency All Accounts, Primary Budget & Daily Allowance Math, Checked MoneyMath (EUR/JPY/KWD), Injectable Clock & DST/Date Boundaries | Pending | `Wallet30BudgetCurrencyDateTest` |
| **3** | Data Integrity: Saldori CSV & Wallet CSV v3 (Transfers/Fees/Splits/Adjustments), JSON & Encrypted Backup Replace/Merge + Splits, Cloud Sync Splits, Uncapped Paginated Multi-Currency PDF Export | Pending | `Wallet30ImportBackupSyncPdfTest` |
| **4** | UI & Design Refresh: Home (v3 hierarchy, dotted trend fill, single-card snapped Insights, Upcoming Bills, Live Preview & Reset Layout), Fast No-Scroll Transaction Editor, Activity Duplicate & Persistence, Grouped Plain-Language More Hub, Receipt Gallery & Selectable Monthly Recap, Consistent Scoped Analytics + Text Equivalents, Semantic Tokens & Contrast/Accessibility | Pending | Unit + Compose UI + Emulator Screenshots |
| **5** | Architecture, Performance, Updater & CI: Scoped Queries & Typed Dashboard State, Strict Edition/Checksum `UpdateVerifier`, Play Manifest Stripping (`REQUEST_INSTALL_PACKAGES`), Hardened `run-emulator-tests.sh`, Macrobenchmark & 100/1k/10k/50k Profiling | Pending | `Wallet30UpdaterAndManifestTest`, `RoomDatabaseAndPerformanceTest`, `WalletStartupAndScrollBenchmark` |
| **6** | GitHub Presentation, Documentation Refresh & Handoff Summary | Pending | Updated `README.md`, `docs/*`, `CHANGELOG.md`, final 7-area review table |

---

## Mandatory 15 Regression Scenarios (Section 6)

| # | Scenario | Status | Test Method |
|---|---|---|---|
| 1 | Bank €500, cash €100, transfer €100 + €2 fee (and fee-free variant) | Pending | `scenario01_transferWithAndWithoutFee_balancesAndSpendingExact` |
| 2 | Cross-currency transfer €100 → USD $108 with €1 fee (no raw currency mixing) | Pending | `scenario02_crossCurrencyTransfer_preservesExactBookedAmounts` |
| 3 | Ambiguous internal transfer + 2 ordinary pending expenses → Approve All | Pending | `scenario03_bulkApprove_skipsAmbiguousTransferAndApprovesEligibleOnly` |
| 4 | Two concurrent approvals of one €12.50 capture + retry after restart | Pending | `scenario04_concurrentAndRestartedApproval_isStrictlyIdempotent` |
| 5 | Two €12.50 purchases at same merchant with distinct refs + reused key; replay known ref | Pending | `scenario05_distinctReferencesWithReusedKey_preservedAndReplayIgnored` |
| 6 | €50 split (€30 groceries + €20 household) vs €100/€60 budgets + delete/undo/restore/merge/sync | Pending | `scenario06_splitTransaction_budgetsUndoRestoreMergeAndSync` |
| 7 | Save monthly €15 expense + template, immediately undo, advance 1 cycle | Pending | `scenario07_createWithRecurringAndTemplate_undoRemovesOnlyNewArtifacts` |
| 8 | Two accounts (+€600 vs -€80) → separate per-account monthly nets & balance histories | Pending | `scenario08_perAccountMonthlyNetAndSparkline_areIsolated` |
| 9 | €441.71 remaining / 15 days incl. today → €29.44/day + €0.11 remainder; 0 at exhaustion | Pending | `scenario09_dailyAllowance_floorDivisionPreservesRemainderAndNoDivZero` |
| 10 | Saldori CSV import → €174.78 spending, rerun adds €0, undo restores balances | Pending | `scenario10_saldoriCsvImport_dedupesRerunAndBatchUndoRestores` |
| 11 | Wallet CSV round-trip (transfer, fee, split, negative adjustment, quoted multiline note) | Pending | `scenario11_walletCsvRoundTrip_preservesAllFieldsAndBlocksBrokenTransfer` |
| 12 | Export 501 transactions to PDF → all 501 across pages with reconciled totals | Pending | `scenario12_pdfExport501Transactions_paginatesAllWithReconciledTotals` |
| 13 | Unsupported, declined, login, OTP, unapproved notification → zero entry/storage | Pending | `scenario13_sensitiveAndUnapprovedNotifications_neverStored` |
| 14 | Auto Capture update with only Standard asset or mismatched SHA-256 → rejected | Pending | `scenario14_updateVerifier_enforcesStrictEditionAndDigest` |
| 15 | Upgrade populated v2.2.1 DB → v3.0.0, restart offline, re-run workers → no duplicates | Pending | `scenario15_upgradeFromV221_preservesDataAndWorkersAreIdempotent` |
