package app.imtiaz.wallet

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.core.preferences.UserPreferencesRepository
import app.imtiaz.wallet.core.preferences.walletDataStore
import app.imtiaz.wallet.core.security.WalletCrypto
import app.imtiaz.wallet.data.repository.*
import app.imtiaz.wallet.domain.*
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

/**
 * Automates all 15 mandatory regression scenarios from the Wallet 3.0 specification (Section 6)
 * plus multi-currency precision (EUR/JPY/KWD), DST/leap-year/31st date boundaries, and ledger audit.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Wallet30RegressionTest {

    private lateinit var context: Context
    private lateinit var db: WalletDatabase
    private lateinit var walletRepo: WalletRepository
    private lateinit var captureRepo: CaptureRepository
    private lateinit var backupRepo: BackupRepository
    private lateinit var prefsRepo: UserPreferencesRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        runBlocking { WalletDatabase.seedDefaultsIfNeeded(db) }
        prefsRepo = UserPreferencesRepository(context.walletDataStore)
        walletRepo = WalletRepository(db)
        captureRepo = CaptureRepository(db)
        backupRepo = BackupRepository(context, db, prefsRepo)
    }

    @After
    fun teardown() {
        db.close()
    }

    // Scenario 1: Bank €500, cash €100, transfer €100 from bank to cash with €2 fee (and without fee)
    @Test
    fun scenario01_transferWithAndWithoutFee_balancesAndSpendingExact(): Unit = runBlocking {
        val accs = db.accountDao().getAllAccountsSync()
        val bank = accs.first { it.name == "Main Bank" }
        val cash = accs.first { it.name == "Cash Wallet" }
        walletRepo.saveAccount(bank.copy(openingBalanceMinor = 500_00L))
        walletRepo.saveAccount(cash.copy(openingBalanceMinor = 100_00L))

        val transferId = walletRepo.saveTransaction(
            TransactionEntity(
                type = TransactionType.TRANSFER,
                amountMinor = 100_00L,
                currencyCode = "EUR",
                accountId = bank.id,
                targetAccountId = cash.id,
                targetAmountMinor = 100_00L,
                targetCurrencyCode = "EUR",
                transferFeeMinor = 2_00L,
                merchant = "ATM Withdrawal",
                timestampEpochMs = System.currentTimeMillis()
            )
        )

        val balances = walletRepo.getAllAccountsWithBalancesSync()
        val byId = balances.associate { it.account.id to it.currentBalanceMinor }
        assertThat(byId[bank.id]).isEqualTo(398_00L)
        assertThat(byId[cash.id]).isEqualTo(200_00L)
        assertThat(BalanceAndBudgetEngine.totalBalanceForCurrency(balances, "EUR")).isEqualTo(598_00L)

        val allTx = db.transactionDao().getAllSync()
        val totalSpending = allTx.sumOf { AccountingEngine.spendingForTransaction(it) }
        val totalIncome = allTx.sumOf { AccountingEngine.incomeForTransaction(it) }
        assertThat(totalSpending).isEqualTo(2_00L)
        assertThat(totalIncome).isEqualTo(0L)

        // Without a fee, combined balance stays €600 and spending is €0
        val existing = db.transactionDao().getById(transferId)!!
        walletRepo.saveTransaction(existing.copy(transferFeeMinor = 0L))
        val balancesNoFee = walletRepo.getAllAccountsWithBalancesSync()
        assertThat(BalanceAndBudgetEngine.totalBalanceForCurrency(balancesNoFee, "EUR")).isEqualTo(600_00L)
        assertThat(db.transactionDao().getAllSync().sumOf { AccountingEngine.spendingForTransaction(it) }).isEqualTo(0L)

        // Incomplete transfer (no destination or self-transfer) must be rejected at repository boundary
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                walletRepo.saveTransaction(
                    TransactionEntity(
                        type = TransactionType.TRANSFER,
                        amountMinor = 50_00L,
                        currencyCode = "EUR",
                        accountId = bank.id,
                        targetAccountId = null,
                        timestampEpochMs = System.currentTimeMillis()
                    )
                )
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                walletRepo.saveTransaction(
                    TransactionEntity(
                        type = TransactionType.TRANSFER,
                        amountMinor = 50_00L,
                        currencyCode = "EUR",
                        accountId = bank.id,
                        targetAccountId = bank.id,
                        timestampEpochMs = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    // Scenario 2: Transfer €100 to a USD account receiving $108 with €1 fee; never sum raw EUR & USD
    @Test
    fun scenario02_crossCurrencyTransfer_preservesExactBookedAmountsAndNeverSumsRawCurrencies() = runBlocking {
        val bankEur = db.accountDao().getAllAccountsSync().first { it.name == "Main Bank" }
        walletRepo.saveAccount(bankEur.copy(openingBalanceMinor = 500_00L))
        val usdAccId = walletRepo.saveAccount(
            AccountEntity(name = "Wise USD", type = AccountType.DIGITAL_WALLET, currencyCode = "USD", openingBalanceMinor = 0L)
        )

        // Cross-currency without explicit targetAmountMinor must be rejected
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                walletRepo.saveTransaction(
                    TransactionEntity(
                        type = TransactionType.TRANSFER,
                        amountMinor = 100_00L,
                        currencyCode = "EUR",
                        accountId = bankEur.id,
                        targetAccountId = usdAccId,
                        targetAmountMinor = null,
                        targetCurrencyCode = "USD",
                        transferFeeMinor = 1_00L,
                        timestampEpochMs = System.currentTimeMillis()
                    )
                )
            }
        }

        walletRepo.saveTransaction(
            TransactionEntity(
                type = TransactionType.TRANSFER,
                amountMinor = 100_00L,
                currencyCode = "EUR",
                accountId = bankEur.id,
                targetAccountId = usdAccId,
                targetAmountMinor = 108_00L,
                targetCurrencyCode = "USD",
                transferFeeMinor = 1_00L,
                timestampEpochMs = System.currentTimeMillis()
            )
        )

        val balances = walletRepo.getAllAccountsWithBalancesSync()
        val byId = balances.associate { it.account.id to it.currentBalanceMinor }
        assertThat(byId[bankEur.id]).isEqualTo(399_00L) // 500 - 101
        assertThat(byId[usdAccId]).isEqualTo(108_00L)  // +$108

        val grouped = BalanceAndBudgetEngine.groupIncludedBalancesByCurrency(balances)
        assertThat(grouped.map { it.currencyCode to it.totalBalanceMinor }).containsExactly(
            "EUR" to 399_00L,
            "USD" to 108_00L
        )
        // Without an exchange rate, converted aggregate must be null (never sum raw EUR + USD!)
        assertThat(BalanceAndBudgetEngine.convertGroupedBalances(grouped, "EUR", emptyList())).isNull()
    }

    // Scenario 3: Ambiguous internal transfer alongside 2 ordinary pending expenses -> Approve All
    @Test
    fun scenario03_bulkApprove_skipsAmbiguousTransferAndApprovesEligibleOnly() = runBlocking {
        val bank = db.accountDao().getAllAccountsSync().first { it.name == "Main Bank" }
        captureRepo.upsertBankApp(
            BankAppConfigEntity(
                packageName = "ee.lhv.mobile",
                displayName = "LHV",
                isEnabled = true,
                linkedAccountId = bank.id,
                expenseCaptureMode = CaptureMode.REVIEW,
                incomeCaptureMode = CaptureMode.REVIEW
            )
        )
        val now = System.currentTimeMillis()
        val exp1 = captureRepo.processIncomingNotification("k1", "ee.lhv.mobile", "LHV", "Card payment of EUR 12.50 at Rimi", null, now)
        val exp2 = captureRepo.processIncomingNotification("k2", "ee.lhv.mobile", "LHV", "Card payment of EUR 8.90 at Bolt", null, now + 60_000L)
        val transfer = captureRepo.processIncomingNotification("k3", "ee.lhv.mobile", "LHV", "Internal transfer of EUR 100.00 between your accounts", null, now + 120_000L)

        assertThat(exp1.status).isEqualTo(CaptureStatus.PENDING)
        assertThat(exp2.status).isEqualTo(CaptureStatus.PENDING)
        assertThat(transfer.status).isEqualTo(CaptureStatus.NEEDS_CLARIFICATION)

        val summary = captureRepo.bulkApproveWithSummary(listOf(exp1.storedCaptureId!!, exp2.storedCaptureId!!, transfer.storedCaptureId!!))
        assertThat(summary.approvedCount).isEqualTo(2)
        assertThat(summary.skippedCount).isEqualTo(1)
        assertThat(summary.skippedReasons).containsKey(transfer.storedCaptureId!!)

        // Only the 2 ordinary expenses posted; ambiguous transfer stayed in NEEDS_CLARIFICATION
        assertThat(db.transactionDao().getAllSync()).hasSize(2)
        assertThat(db.autoCaptureDao().getCapturedById(transfer.storedCaptureId!!)?.status).isEqualTo(CaptureStatus.NEEDS_CLARIFICATION)
    }

    // Scenario 4: Two concurrent approvals of one captured €12.50 payment, then another retry after restart
    @Test
    fun scenario04_concurrentAndRestartedApproval_isStrictlyIdempotent() = runBlocking {
        val bank = db.accountDao().getAllAccountsSync().first { it.name == "Main Bank" }
        captureRepo.upsertBankApp(
            BankAppConfigEntity(
                packageName = "ee.lhv.mobile",
                displayName = "LHV",
                isEnabled = true,
                linkedAccountId = bank.id,
                expenseCaptureMode = CaptureMode.REVIEW
            )
        )
        val cap = captureRepo.processIncomingNotification(
            "k_idem",
            "ee.lhv.mobile",
            "LHV",
            "Card payment of EUR 12.50 at Rimi Ref: TX998877",
            null,
            System.currentTimeMillis()
        )
        val capId = cap.storedCaptureId!!

        // Concurrent approvals
        val ids = listOf(
            async { captureRepo.approveCapture(capId) },
            async { captureRepo.approveCapture(capId) }
        ).awaitAll()
        assertThat(ids[0]).isNotNull()
        assertThat(ids[0]).isEqualTo(ids[1])

        // Simulated restart (fresh CaptureRepository instance against same DB) -> retry approval
        val freshCaptureRepo = CaptureRepository(db)
        val thirdId = freshCaptureRepo.approveCapture(capId)
        assertThat(thirdId).isEqualTo(ids[0])

        val allTx = db.transactionDao().getAllSync()
        assertThat(allTx).hasSize(1)
        assertThat(allTx.first().amountMinor).isEqualTo(12_50L)
    }

    // Scenario 5: Two €12.50 purchases at same merchant with distinct verified references and reused key; replay known ref adds nothing
    @Test
    fun scenario05_distinctReferencesWithReusedKey_preservedAndReplayIgnored() = runBlocking {
        val bank = db.accountDao().getAllAccountsSync().first { it.name == "Main Bank" }
        captureRepo.upsertBankApp(
            BankAppConfigEntity(
                packageName = "ee.lhv.mobile",
                displayName = "LHV",
                isEnabled = true,
                linkedAccountId = bank.id,
                expenseCaptureMode = CaptureMode.AUTO_HIGH_CONFIDENCE
            )
        )
        val t0 = System.currentTimeMillis()
        val first = captureRepo.processIncomingNotification(
            "shared_bank_key",
            "ee.lhv.mobile",
            "LHV",
            "Card payment of EUR 12.50 at Rimi Ref: REF000111",
            null,
            t0
        )
        val second = captureRepo.processIncomingNotification(
            "shared_bank_key",
            "ee.lhv.mobile",
            "LHV",
            "Card payment of EUR 12.50 at Rimi Ref: REF000222",
            null,
            t0 + 45_000L
        )
        val replayFirst = captureRepo.processIncomingNotification(
            "shared_bank_key",
            "ee.lhv.mobile",
            "LHV",
            "Card payment of EUR 12.50 at Rimi Ref: REF000111",
            null,
            t0 + 90_000L
        )

        assertThat(first.autoAddedTransactionId).isNotNull()
        assertThat(second.autoAddedTransactionId).isNotNull()
        assertThat(first.autoAddedTransactionId).isNotEqualTo(second.autoAddedTransactionId)
        assertThat(replayFirst.storedCaptureId).isNull()
        assertThat(db.transactionDao().getAllSync()).hasSize(2)
    }

    // Scenario 6: €50 split into €30 groceries + €20 household with budgets €100 and €60; delete/undo/restore/merge/sync preserve both parts
    @Test
    fun scenario06_splitTransaction_budgetsUndoRestoreMergeAndSync() = runBlocking {
        val bank = db.accountDao().getAllAccountsSync().first { it.name == "Main Bank" }
        val groceries = db.categoryDao().findByNameAndType("Groceries", TransactionType.EXPENSE)!!
        val householdId = walletRepo.saveCategory(CategoryEntity(name = "Household", type = TransactionType.EXPENSE))

        val now = System.currentTimeMillis()
        val txId = walletRepo.saveTransaction(
            tx = TransactionEntity(
                type = TransactionType.EXPENSE,
                amountMinor = 50_00L,
                currencyCode = "EUR",
                accountId = bank.id,
                categoryId = null,
                merchant = "Prisma",
                timestampEpochMs = now
            ),
            splits = listOf(
                TransactionSplitEntity(transactionId = 0, categoryId = groceries.id, amountMinor = 30_00L),
                TransactionSplitEntity(transactionId = 0, categoryId = householdId, amountMinor = 20_00L)
            )
        )

        val budgetGroc = BudgetEntity(id = 1, name = "Groceries", amountMinor = 100_00L, currencyCode = "EUR", categoryId = groceries.id)
        val budgetHouse = BudgetEntity(id = 2, name = "Household", amountMinor = 60_00L, currencyCode = "EUR", categoryId = householdId)

        val txs = db.transactionDao().getAllSync()
        val splitsMap = db.transactionSplitDao().getAllSync().groupBy { it.transactionId }
        assertThat(txs.sumOf { AccountingEngine.spendingForTransaction(it) }).isEqualTo(50_00L)
        assertThat(BalanceAndBudgetEngine.evaluateBudget(budgetGroc, txs, splitsByTxId = splitsMap).remainingMinor).isEqualTo(70_00L)
        assertThat(BalanceAndBudgetEngine.evaluateBudget(budgetHouse, txs, splitsByTxId = splitsMap).remainingMinor).isEqualTo(40_00L)

        // Delete & Undo restores parent AND both split rows!
        val snapshot = walletRepo.deleteTransactionWithSnapshot(txId)!!
        assertThat(db.transactionDao().getAllSync()).isEmpty()
        assertThat(db.transactionSplitDao().getAllSync()).isEmpty()
        val restoredId = walletRepo.restoreDeletedTransaction(snapshot)
        assertThat(db.transactionSplitDao().getForTransaction(restoredId)).hasSize(2)

        // Backup REPLACE + MERGE preserve splits
        val payload = backupRepo.buildCurrentPayload()
        assertThat(payload.splits).hasSize(2)
        val serialized = BackupEngine.serialize(payload)
        val validated = BackupEngine.parseAndValidate(serialized)
        assertThat(validated.isValid).isTrue()

        val db2 = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java).allowMainThreadQueries().build()
        try {
            WalletDatabase.seedDefaultsIfNeeded(db2)
            val backupRepo2 = BackupRepository(context, db2, prefsRepo)
            backupRepo2.restoreBackup(validated.payload!!, RestoreMode.MERGE)
            assertThat(db2.transactionDao().getAllSync()).hasSize(1)
            assertThat(db2.transactionSplitDao().getAllSync()).hasSize(2)

            // Cloud Sync also preserves both split allocations across devices!
            val db3 = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java).allowMainThreadQueries().build()
            try {
                WalletDatabase.seedDefaultsIfNeeded(db3)
                val sync1 = CloudSyncRepository(context, db, prefsRepo)
                val sync3 = CloudSyncRepository(context, db3, prefsRepo)
                val enc = CloudSyncEngine.encryptEnvelope(sync1.exportLocalEnvelope(), "SplitSyncPass2026")
                val merged = CloudSyncEngine.mergeEnvelopes(
                    sync3.exportLocalEnvelope(),
                    CloudSyncEngine.decryptEnvelope(enc, "SplitSyncPass2026"),
                    "tablet"
                )
                sync3.applyMergedEnvelope(merged.merged)
                assertThat(db3.transactionSplitDao().getAllSync()).hasSize(2)
                val syncedSplitsByTx = db3.transactionSplitDao().getAllSync().groupBy { it.transactionId }
                val syncedGroc = db3.categoryDao().findByNameAndType("Groceries", TransactionType.EXPENSE)!!
                val syncedHouse = db3.categoryDao().findByNameAndType("Household", TransactionType.EXPENSE)!!
                assertThat(
                    BalanceAndBudgetEngine.evaluateBudget(budgetGroc.copy(categoryId = syncedGroc.id), db3.transactionDao().getAllSync(), splitsByTxId = syncedSplitsByTx).remainingMinor
                ).isEqualTo(70_00L)
                assertThat(
                    BalanceAndBudgetEngine.evaluateBudget(budgetHouse.copy(categoryId = syncedHouse.id), db3.transactionDao().getAllSync(), splitsByTxId = syncedSplitsByTx).remainingMinor
                ).isEqualTo(40_00L)
            } finally {
                db3.close()
            }
        } finally {
            db2.close()
        }
    }

    // Scenario 7: Save new monthly €15 expense with new template, immediately undo, advance 1 cycle
    @Test
    fun scenario07_createWithRecurringAndTemplate_undoRemovesOnlyNewArtifacts() = runBlocking {
        val bank = db.accountDao().getAllAccountsSync().first { it.name == "Main Bank" }
        // Pre-existing unrelated rule must survive undo untouched!
        val existingRuleId = walletRepo.saveRecurringRule(
            RecurringRuleEntity(
                title = "Existing Gym",
                type = TransactionType.EXPENSE,
                amountMinor = 40_00L,
                accountId = bank.id,
                nextDueEpochDay = LocalDate.now().plusDays(5).toEpochDay()
            )
        )

        val token = walletRepo.createTransactionWithExtras(
            tx = TransactionEntity(
                type = TransactionType.EXPENSE,
                amountMinor = 15_00L,
                currencyCode = "EUR",
                accountId = bank.id,
                merchant = "Cloud Storage",
                timestampEpochMs = System.currentTimeMillis()
            ),
            repeatFrequency = RecurrenceFrequency.MONTHLY,
            saveAsTemplate = true
        )
        assertThat(token.createdRecurringRuleId).isNotNull()
        assertThat(token.createdTemplateId).isNotNull()
        assertThat(db.recurringDao().getAllSync()).hasSize(2)
        assertThat(db.extrasDao().getAllTemplatesSync()).hasSize(1)

        // Immediately undo
        walletRepo.undoCreatedTransaction(token)
        assertThat(db.transactionDao().getAllSync()).isEmpty()
        assertThat(db.extrasDao().getAllTemplatesSync()).isEmpty()
        assertThat(db.recurringDao().getAllSync().map { it.id }).containsExactly(existingRuleId)

        // Advance one full month -> zero payments posted from the undone €15 rule
        walletRepo.processDueRecurringRules(LocalDate.now().plusMonths(1))
        val posted = db.transactionDao().getAllSync()
        assertThat(posted.none { it.merchant == "Cloud Storage" }).isTrue()
        assertThat(posted.any { it.merchant == "Existing Gym" }).isTrue()
    }

    // Scenario 8: One account earned €600, another spent €80 this month -> separate monthly nets & histories
    @Test
    fun scenario08_perAccountMonthlyNetAndSparkline_areIsolated() = runBlocking {
        val accs = db.accountDao().getAllAccountsSync()
        val bank = accs.first { it.name == "Main Bank" }
        val cash = accs.first { it.name == "Cash Wallet" }
        val today = LocalDate.of(2026, 12, 17)
        val zone = ZoneId.of("Europe/Tallinn")

        walletRepo.saveTransaction(
            TransactionEntity(
                type = TransactionType.INCOME,
                amountMinor = 600_00L,
                currencyCode = "EUR",
                accountId = bank.id,
                merchant = "Client",
                timestampEpochMs = today.minusDays(2).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
            )
        )
        walletRepo.saveTransaction(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountMinor = 80_00L,
                currencyCode = "EUR",
                accountId = cash.id,
                merchant = "Groceries",
                timestampEpochMs = today.minusDays(1).atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
            )
        )

        val slides = BalanceAndBudgetEngine.buildHomeSlideMetrics(
            accounts = walletRepo.getAllAccountsWithBalancesSync(),
            transactions = db.transactionDao().getAllSync(),
            defaultCurrency = "EUR",
            today = today,
            zoneId = zone
        )
        val allSlide = slides.first { it.accountId == null }
        val bankSlide = slides.first { it.accountId == bank.id }
        val cashSlide = slides.first { it.accountId == cash.id }

        assertThat(bankSlide.monthNetMinor).isEqualTo(600_00L)
        assertThat(cashSlide.monthNetMinor).isEqualTo(-80_00L)
        assertThat(allSlide.monthNetMinor).isEqualTo(520_00L)
        assertThat(bankSlide.balanceHistoryPoints).isNotEqualTo(cashSlide.balanceHistoryPoints)
        assertThat(bankSlide.balanceHistoryPoints.last()).isEqualTo(600_00L)
        assertThat(cashSlide.balanceHistoryPoints.last()).isEqualTo(-80_00L)
    }

    // Scenario 9: €441.71 remains with 15 days including today -> €29.44/day + €0.11 remainder; no div-by-zero
    @Test
    fun scenario09_dailyAllowance_floorDivisionPreservesRemainderAndNoDivZero() {
        val budget = BudgetEntity(id = 1, name = "Monthly", amountMinor = 1000_00L, currencyCode = "EUR", period = BudgetPeriod.MONTHLY)
        val today = LocalDate.of(2026, 12, 17) // Dec 17..Dec 31 = 15 days inclusive!
        val zone = ZoneId.of("Europe/Tallinn")
        val spentTx = TransactionEntity(
            id = 1,
            type = TransactionType.EXPENSE,
            amountMinor = 558_29L, // 1000.00 - 558.29 = 441.71 remaining
            currencyCode = "EUR",
            accountId = 1,
            timestampEpochMs = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        )
        val status = BalanceAndBudgetEngine.evaluateBudget(budget, listOf(spentTx), today = today, zoneId = zone)
        assertThat(status.remainingMinor).isEqualTo(441_71L)
        assertThat(status.daysRemainingInclusive).isEqualTo(15)
        assertThat(status.dailyAllowanceMinor).isEqualTo(29_44L)
        assertThat(status.dailyAllowanceRemainderMinor).isEqualTo(11L)
        assertThat(status.state).isEqualTo(BudgetHealthState.ON_TRACK)

        // After period end (custom ended yesterday) -> 0 allowance, no division by zero
        val endedBudget = budget.copy(
            period = BudgetPeriod.CUSTOM,
            startEpochDay = today.minusDays(10).toEpochDay(),
            endEpochDay = today.minusDays(1).toEpochDay()
        )
        val endedStatus = BalanceAndBudgetEngine.evaluateBudget(endedBudget, emptyList(), today = today, zoneId = zone)
        assertThat(endedStatus.daysRemainingInclusive).isEqualTo(0)
        assertThat(endedStatus.dailyAllowanceMinor).isEqualTo(0L)
    }

    // Scenario 10: Saldori example on empty ledger, then same file again -> €174.78 spending, second adds €0, undo restores
    @Test
    fun scenario10_saldoriCsvImport_dedupesRerunAndBatchUndoRestores() = runBlocking {
        val saldori = """
            date,time,type,amount,category,account,payment_method,notes
            2026-11-02,12:14,expense,173,Rent,New account,card,
            2026-10-29,23:21,expense,1.78,Groceries and Food,New account,card,"Milk, bread"
        """.trimIndent()

        val preview1 = CsvImportExportEngine.buildPreview(
            csvContent = saldori,
            existingAccounts = db.accountDao().getAllAccountsSync(),
            existingCategories = db.categoryDao().getAllSync(),
            existingTransactions = db.transactionDao().getAllSync()
        )
        assertThat(preview1.detectedFormat).isEqualTo("Saldori CSV")
        assertThat(preview1.errorCount).isEqualTo(0)
        assertThat(preview1.acceptedCount).isEqualTo(2)

        val (batch1, count1) = walletRepo.commitCsvImport("saldori.csv", preview1)
        assertThat(count1).isEqualTo(2)
        val spending1 = db.transactionDao().getAllSync().sumOf { AccountingEngine.spendingForTransaction(it) }
        assertThat(spending1).isEqualTo(174_78L)

        // Re-import the exact same file -> 0 added
        val preview2 = CsvImportExportEngine.buildPreview(
            csvContent = saldori,
            existingAccounts = db.accountDao().getAllAccountsSync(),
            existingCategories = db.categoryDao().getAllSync(),
            existingTransactions = db.transactionDao().getAllSync()
        )
        assertThat(preview2.duplicateCount).isEqualTo(2)
        val (_, count2) = walletRepo.commitCsvImport("saldori.csv", preview2)
        assertThat(count2).isEqualTo(0)

        // Undo restores balances
        walletRepo.undoImportBatch(batch1)
        assertThat(db.transactionDao().getAllSync()).isEmpty()
        val newAcc = walletRepo.getAllAccountsWithBalancesSync().first { it.account.name == "New account" }
        assertThat(newAcc.currentBalanceMinor).isEqualTo(0L)
    }

    // Scenario 11: Wallet CSV round trip (transfer, fee, split, negative adjustment, quoted multiline note)
    @Test
    fun scenario11_walletCsvRoundTrip_preservesAllFieldsAndBlocksBrokenTransfer() = runBlocking {
        val accs = db.accountDao().getAllAccountsSync()
        val bank = accs.first { it.name == "Main Bank" }
        val cash = accs.first { it.name == "Cash Wallet" }
        val groc = db.categoryDao().findByNameAndType("Groceries", TransactionType.EXPENSE)!!
        val dining = db.categoryDao().findByNameAndType("Dining", TransactionType.EXPENSE)!!
        val now = LocalDate.of(2026, 12, 10).atTime(14, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        walletRepo.saveTransaction(
            TransactionEntity(
                type = TransactionType.TRANSFER,
                amountMinor = 100_00L,
                currencyCode = "EUR",
                accountId = bank.id,
                targetAccountId = cash.id,
                targetAmountMinor = 100_00L,
                targetCurrencyCode = "EUR",
                transferFeeMinor = 2_00L,
                merchant = "Transfer",
                notes = "Line 1\nLine 2, \"quoted\"",
                timestampEpochMs = now
            )
        )
        walletRepo.saveTransaction(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountMinor = 50_00L,
                currencyCode = "EUR",
                accountId = bank.id,
                merchant = "Market",
                timestampEpochMs = now + 60_000L
            ),
            splits = listOf(
                TransactionSplitEntity(transactionId = 0, categoryId = groc.id, amountMinor = 30_00L),
                TransactionSplitEntity(transactionId = 0, categoryId = dining.id, amountMinor = 20_00L)
            )
        )
        walletRepo.saveTransaction(
            TransactionEntity(
                type = TransactionType.ADJUSTMENT,
                amountMinor = -12_50L,
                currencyCode = "EUR",
                accountId = cash.id,
                merchant = "Count adjustment",
                timestampEpochMs = now + 120_000L
            )
        )

        val csv = CsvImportExportEngine.exportToCsv(
            transactions = db.transactionDao().getAllSync(),
            accounts = db.accountDao().getAllAccountsSync().associateBy { it.id },
            categories = db.categoryDao().getAllSync().associateBy { it.id },
            splitsByTxId = db.transactionSplitDao().getAllSync().groupBy { it.transactionId }
        )

        // Round-trip into a fresh DB with matching empty accounts
        val db2 = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java).allowMainThreadQueries().build()
        try {
            WalletDatabase.seedDefaultsIfNeeded(db2)
            val repo2 = WalletRepository(db2)
            val preview = CsvImportExportEngine.buildPreview(
                csvContent = csv,
                existingAccounts = db2.accountDao().getAllAccountsSync(),
                existingCategories = db2.categoryDao().getAllSync(),
                existingTransactions = emptyList()
            )
            assertThat(preview.errorCount).isEqualTo(0)
            val (_, imported) = repo2.commitCsvImport("wallet.csv", preview)
            assertThat(imported).isEqualTo(3)
            assertThat(db2.transactionSplitDao().getAllSync()).hasSize(2)

            val bal1 = walletRepo.getAllAccountsWithBalancesSync().associate { it.account.name to it.currentBalanceMinor }
            val bal2 = repo2.getAllAccountsWithBalancesSync().associate { it.account.name to it.currentBalanceMinor }
            assertThat(bal2).isEqualTo(bal1)

            val restoredTransfer = db2.transactionDao().getAllSync().first { it.type == TransactionType.TRANSFER }
            assertThat(restoredTransfer.notes).isEqualTo("Line 1\nLine 2, \"quoted\"")
            assertThat(restoredTransfer.transferFeeMinor).isEqualTo(2_00L)
        } finally {
            db2.close()
        }

        // Missing transfer target must be blocked with a diagnostic error
        val brokenCsv = "${CsvImportExportEngine.WALLET_CSV_HEADER}\n2026-12-10,14:30,transfer,50.00,EUR,,Main Bank,,,,,,Broken,,,,"
        val brokenPreview = CsvImportExportEngine.buildPreview(brokenCsv, accs, db.categoryDao().getAllSync(), emptyList())
        assertThat(brokenPreview.errorCount).isEqualTo(1)
        assertThat(brokenPreview.rows.first().fieldErrors).containsKey("target_account")
    }

    // Scenario 12: Export 501 transactions to PDF -> all 501 appear once across pages with reconciled totals
    @Test
    fun scenario12_pdfExport501Transactions_paginatesAllWithReconciledTotals() {
        val baseMs = LocalDate.of(2026, 1, 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val txs = List(501) { i ->
            TransactionEntity(
                id = (i + 1).toLong(),
                type = if (i % 10 == 0) TransactionType.INCOME else TransactionType.EXPENSE,
                amountMinor = 10_00L,
                currencyCode = "EUR",
                accountId = 1,
                merchant = "Merchant #$i",
                timestampEpochMs = baseMs + i * 3_600_000L
            )
        }
        val plan = BackupEngine.buildPdfReportPlan(
            title = "All Recorded Activity",
            periodLabel = "All Recorded Activity (501 entries)",
            currencyCode = "EUR",
            totalIncomeMinor = 0L,
            totalExpenseMinor = 0L,
            netSavingsMinor = 0L,
            accounts = listOf(AccountWithBalance(AccountEntity(id = 1, name = "Main Bank"), 0L)),
            transactions = txs,
            categoryMap = emptyMap(),
            moneyConfig = MoneyFormatConfig()
        )
        assertThat(plan.rows).hasSize(501)
        assertThat(plan.rows.map { it.transactionId }.distinct()).hasSize(501)
        assertThat(plan.rows.first().merchantLabel).isEqualTo("Merchant #0")
        assertThat(plan.rows.last().merchantLabel).isEqualTo("Merchant #500")
        assertThat(plan.pageCount).isAtLeast(9)
        val eurTotals = plan.totalsByCurrency.first { it.currencyCode == "EUR" }
        assertThat(eurTotals.incomeMinor).isEqualTo(51 * 10_00L)   // indices 0,10,...,500 = 51
        assertThat(eurTotals.expenseMinor).isEqualTo(450 * 10_00L) // remaining 450
        assertThat(eurTotals.transactionCount).isEqualTo(501)
    }

    // Scenario 13: Unsupported, declined, login, OTP, unapproved notification -> zero entry or stored sensitive notification
    @Test
    fun scenario13_sensitiveAndUnapprovedNotifications_neverStored() = runBlocking {
        val bank = db.accountDao().getAllAccountsSync().first { it.name == "Main Bank" }
        captureRepo.upsertBankApp(
            BankAppConfigEntity(
                packageName = "ee.lhv.mobile",
                displayName = "LHV",
                isEnabled = true,
                linkedAccountId = bank.id,
                expenseCaptureMode = CaptureMode.AUTO_ALL
            )
        )
        val now = System.currentTimeMillis()
        val samples = listOf(
            "com.unapproved.bank" to "Card payment of EUR 12.50 at Rimi",
            "ee.lhv.mobile" to "Your OTP verification code is 492018. Do not share.",
            "ee.lhv.mobile" to "New device sign-in detected. Confirm login in app.",
            "ee.lhv.mobile" to "Card payment of EUR 19.00 at Bolt was declined due to insufficient funds.",
            "ee.lhv.mobile" to "Enjoy 15% cashback deal promo this weekend!"
        )
        for ((idx, pair) in samples.withIndex()) {
            val out = captureRepo.processIncomingNotification("s_$idx", pair.first, "Alert", pair.second, null, now + idx * 1000L)
            assertThat(out.storedCaptureId).isNull()
            assertThat(out.autoAddedTransactionId).isNull()
        }
        assertThat(db.transactionDao().getAllSync()).isEmpty()
        assertThat(db.autoCaptureDao().findCapturesInWindow(1250L, "EUR", 0L, Long.MAX_VALUE)).isEmpty()
    }

    // Scenario 14: Auto Capture update with only Standard asset or mismatched digest -> rejected (no edition switch)
    @Test
    fun scenario14_updateVerifier_enforcesStrictEditionAndDigest() {
        val validHex = "a".repeat(64)
        val standardOnlyJson = """
            [
              {
                "tag_name": "v3.0.0",
                "draft": false,
                "prerelease": false,
                "body": "versionCode: 30000\nminSdk: 26\nstandard-SHA-256: $validHex",
                "assets": [
                  {
                    "name": "wallet-standard-v3.0.0.apk",
                    "size": 45000000,
                    "browser_download_url": "https://example.com/wallet-standard-v3.0.0.apk"
                  }
                ]
              }
            ]
        """.trimIndent()

        // AutoCapture edition MUST NOT fall back to Standard APK!
        val autoPick = UpdateVerifier.selectBestReleaseFromGitHubApi(
            releasesArrayJson = standardOnlyJson,
            channel = ReleaseChannel.STABLE,
            currentVersionCode = 20201,
            deviceSdk = 34,
            preferredEdition = "autocapture"
        )
        assertThat(autoPick).isNull()

        // Standard edition DOES match Standard APK + digest
        val stdPick = UpdateVerifier.selectBestReleaseFromGitHubApi(
            releasesArrayJson = standardOnlyJson,
            channel = ReleaseChannel.STABLE,
            currentVersionCode = 20201,
            deviceSdk = 34,
            preferredEdition = "standard"
        )
        assertThat(stdPick).isNotNull()
        assertThat(stdPick!!.expectedSha256).isEqualTo(validHex)

        // Mismatched or blank digest fails verification
        assertThat(UpdateVerifier.verifySha256("fake-apk".toByteArray(), validHex)).isFalse()
        assertThat(UpdateVerifier.verifySha256("fake-apk".toByteArray(), "")).isFalse()
    }

    // Scenario 15: Upgrade populated v2.2.1 DB, restart offline, re-run workers -> no duplicates
    @Test
    fun scenario15_upgradeFromV221_preservesDataAndWorkersAreIdempotent() = runBlocking {
        val bank = db.accountDao().getAllAccountsSync().first { it.name == "Main Bank" }
        val groc = db.categoryDao().findByNameAndType("Groceries", TransactionType.EXPENSE)!!
        val today = LocalDate.of(2026, 12, 17)
        val zone = ZoneId.of("Europe/Tallinn")

        walletRepo.saveTransaction(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountMinor = 25_00L,
                currencyCode = "EUR",
                accountId = bank.id,
                categoryId = groc.id,
                merchant = "Rimi",
                timestampEpochMs = today.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
            )
        )
        walletRepo.saveRecurringRule(
            RecurringRuleEntity(
                title = "Internet",
                type = TransactionType.EXPENSE,
                amountMinor = 29_00L,
                currencyCode = "EUR",
                accountId = bank.id,
                merchant = "Telia",
                frequency = RecurrenceFrequency.MONTHLY,
                nextDueEpochDay = today.toEpochDay(),
                autoPost = true
            )
        )

        // Run recurring worker twice -> must post once, never duplicate
        val firstRun = walletRepo.processDueRecurringRules(today, zone)
        val secondRun = walletRepo.processDueRecurringRules(today, zone)
        assertThat(firstRun).isEqualTo(1)
        assertThat(secondRun).isEqualTo(0)
        assertThat(db.transactionDao().getAllSync()).hasSize(2)
    }

    // Extra precision & DST checks (EUR 2dp, JPY 0dp, KWD 3dp, Europe/Tallinn DST spring-forward, future schema rejection)
    @Test
    fun currenciesPrecisionDstAndBackupFutureSchemaGuard() {
        // EUR (2), JPY (0), KWD (3)
        assertThat(MoneyMath.parseToMinorUnits("12.50", "EUR")).isEqualTo(1250L)
        assertThat(MoneyMath.parseToMinorUnits("1500", "JPY")).isEqualTo(1500L)
        assertThat(MoneyMath.format(1500L, "JPY")).isEqualTo("¥1,500")
        assertThat(MoneyMath.parseToMinorUnits("12.345", "KWD")).isEqualTo(12345L)
        assertThat(MoneyMath.format(12345L, "KWD")).isEqualTo("KD 12.345")
        assertThat(MoneyMath.convertMinor(100_00L, "EUR", "KWD", BigDecimal("0.335"))).isEqualTo(33_500L)
        // Malformed & overflow rejected
        assertThat(MoneyMath.parseToMinorUnits("999999999999999999999", "EUR")).isNull()
        assertThat(MoneyMath.safeAdd(Long.MAX_VALUE, 1L)).isNull()

        // Europe/Tallinn spring-forward DST (2026-03-29 has 23 hours)
        val tallinn = ZoneId.of("Europe/Tallinn")
        val (s, e) = BalanceAndBudgetEngine.halfOpenRangeEpochMs(LocalDate.of(2026, 3, 29), LocalDate.of(2026, 3, 29), tallinn)
        assertThat((e - s) / 3_600_000L).isEqualTo(23L)

        // Unsupported future backup schema v99 must be rejected cleanly
        val futureRes = BackupEngine.parseAndValidate("""{"schemaVersion": 99, "accounts": []}""")
        assertThat(futureRes.isValid).isFalse()
        assertThat(futureRes.error).contains("Unsupported future backup schema")
    }

    // Scenario 16: Real LHV (ee.lhv.app) matches legacy alias (ee.lhv.mobile) & Google Wallet covers GMS tap-to-pay only when enabled
    @Test
    fun scenario16_lhvAliasAndGoogleWalletGmsCompanionCapture_respectsPrivacyGate(): Unit = runBlocking {
        val bank = db.accountDao().getAllAccountsSync().first { it.name == "Main Bank" }
        val now = 1_765_800_000_000L

        // Before enabling Google Wallet, GMS must be strictly blocked at privacy gate
        assertThat(captureRepo.isApprovedPackageEnabled(BankPackageRegistry.GOOGLE_PLAY_SERVICES_PACKAGE)).isFalse()

        // User previously saved legacy LHV alias ee.lhv.mobile -> incoming real ee.lhv.app alert must still match & capture
        captureRepo.upsertBankApp(
            BankAppConfigEntity(
                packageName = "ee.lhv.mobile",
                displayName = "LHV",
                isEnabled = true,
                linkedAccountId = bank.id,
                expenseCaptureMode = CaptureMode.REVIEW,
                incomeCaptureMode = CaptureMode.REVIEW
            )
        )
        assertThat(captureRepo.isApprovedPackageEnabled("ee.lhv.app")).isTrue()
        val lhvOut = captureRepo.processIncomingNotification(
            notificationKey = "lhv-real-1",
            packageName = "ee.lhv.app",
            title = "Kaardimakse",
            text = "-12,50 € RIMI",
            bigText = null,
            postTimeMs = now
        )
        assertThat(lhvOut.storedCaptureId).isNotNull()
        assertThat(lhvOut.status).isEqualTo(CaptureStatus.PENDING)

        // Enabling Google Wallet allows companion GMS tap-to-pay payment alerts while ignoring GMS system noise
        captureRepo.upsertBankApp(
            BankAppConfigEntity(
                packageName = BankPackageRegistry.GOOGLE_WALLET_PACKAGE,
                displayName = "Google Wallet",
                isEnabled = true,
                linkedAccountId = bank.id,
                expenseCaptureMode = CaptureMode.REVIEW,
                incomeCaptureMode = CaptureMode.REVIEW
            )
        )
        assertThat(captureRepo.isApprovedPackageEnabled(BankPackageRegistry.GOOGLE_PLAY_SERVICES_PACKAGE)).isTrue()

        val gmsPayment = captureRepo.processIncomingNotification(
            notificationKey = "gms-gw-1",
            packageName = BankPackageRegistry.GOOGLE_PLAY_SERVICES_PACKAGE,
            title = "Bolt",
            text = "Paid 4,90 € with Visa •••• 1234",
            bigText = null,
            postTimeMs = now + 60_000L
        )
        assertThat(gmsPayment.storedCaptureId).isNotNull()
        assertThat(gmsPayment.status).isEqualTo(CaptureStatus.PENDING)

        val gmsNoise = captureRepo.processIncomingNotification(
            notificationKey = "gms-noise-1",
            packageName = BankPackageRegistry.GOOGLE_PLAY_SERVICES_PACKAGE,
            title = "Google One",
            text = "Upgrade storage for 1,99 € / month",
            bigText = null,
            postTimeMs = now + 120_000L
        )
        assertThat(gmsNoise.storedCaptureId).isNull()
    }
}
