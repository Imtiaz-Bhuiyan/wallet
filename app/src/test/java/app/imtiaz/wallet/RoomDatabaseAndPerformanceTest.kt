package app.imtiaz.wallet

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.core.preferences.UserPreferencesRepository
import app.imtiaz.wallet.core.preferences.walletDataStore
import app.imtiaz.wallet.data.repository.CaptureRepository
import app.imtiaz.wallet.data.repository.CloudSyncRepository
import app.imtiaz.wallet.data.repository.WalletRepository
import app.imtiaz.wallet.domain.CloudSyncEngine
import app.imtiaz.wallet.domain.CsvImportExportEngine
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import kotlin.system.measureTimeMillis

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomDatabaseAndPerformanceTest {

    private lateinit var context: Context
    private lateinit var db: WalletDatabase
    private lateinit var walletRepo: WalletRepository
    private lateinit var captureRepo: CaptureRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        runBlocking { WalletDatabase.seedDefaultsIfNeeded(db) }
        walletRepo = WalletRepository(db)
        captureRepo = CaptureRepository(db)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun transferReconcileGoalAndCsvUndo_maintainExactAccountingBalances() = runBlocking {
        val accs = db.accountDao().getAllAccountsSync()
        val mainId = accs[0].id
        val cashId = accs[1].id

        // Set opening balance 1000 EUR on Main Bank
        walletRepo.saveAccount(accs[0].copy(openingBalanceMinor = 1000_00L))

        // Transfer 200 EUR + 1.50 fee from Main Bank -> Cash
        val transferId = walletRepo.saveTransaction(
            TransactionEntity(
                type = TransactionType.TRANSFER,
                amountMinor = 200_00L,
                currencyCode = "EUR",
                accountId = mainId,
                targetAccountId = cashId,
                targetAmountMinor = 200_00L,
                transferFeeMinor = 150L,
                timestampEpochMs = System.currentTimeMillis()
            )
        )
        var balances = walletRepo.getAllAccountsWithBalancesSync().associate { it.account.id to it.currentBalanceMinor }
        assertThat(balances[mainId]).isEqualTo(798_50L)
        assertThat(balances[cashId]).isEqualTo(200_00L)

        // Delete transfer atomically restores both sides
        walletRepo.deleteTransaction(transferId)
        balances = walletRepo.getAllAccountsWithBalancesSync().associate { it.account.id to it.currentBalanceMinor }
        assertThat(balances[mainId]).isEqualTo(1000_00L)
        assertThat(balances[cashId]).isEqualTo(0L)

        // Reconcile Cash to 42.50 EUR
        walletRepo.reconcileAccount(cashId, 42_50L, "Counted cash")
        balances = walletRepo.getAllAccountsWithBalancesSync().associate { it.account.id to it.currentBalanceMinor }
        assertThat(balances[cashId]).isEqualTo(42_50L)

        // CSV Import + Full Batch Undo
        val csv = "date,time,type,amount,category,account,payment_method,notes\n" +
            "2026-11-02,12:14,expense,17.30,Groceries,Main Bank,card,Weekly\n" +
            "2026-11-03,09:00,income,100.00,Salary,Main Bank,bank_transfer,Bonus\n"
        val preview = CsvImportExportEngine.buildPreview(
            csvContent = csv,
            existingAccounts = db.accountDao().getAllAccountsSync(),
            existingCategories = db.categoryDao().getAllSync(),
            existingTransactions = db.transactionDao().getAllSync()
        )
        val (batchId, count) = walletRepo.commitCsvImport("saldori.csv", preview)
        assertThat(count).isEqualTo(2)
        balances = walletRepo.getAllAccountsWithBalancesSync().associate { it.account.id to it.currentBalanceMinor }
        assertThat(balances[mainId]).isEqualTo(1082_70L)

        walletRepo.undoImportBatch(batchId)
        balances = walletRepo.getAllAccountsWithBalancesSync().associate { it.account.id to it.currentBalanceMinor }
        assertThat(balances[mainId]).isEqualTo(1000_00L)
    }

    @Test
    fun autoCapturePipeline_autoAddsApprovedBankDropsOtpAndPreventsRecurringDuplicates() = runBlocking {
        val mainId = db.accountDao().getAllAccountsSync().first().id
        captureRepo.upsertBankApp(
            BankAppConfigEntity(
                packageName = "ee.lhv.mobile",
                displayName = "LHV",
                isEnabled = true,
                linkedAccountId = mainId,
                expenseCaptureMode = CaptureMode.AUTO_HIGH_CONFIDENCE,
                incomeCaptureMode = CaptureMode.REVIEW
            )
        )

        val now = System.currentTimeMillis()
        // 1. Unapproved package must be ignored completely
        val ignoredPkg = captureRepo.processIncomingNotification("k0", "com.random.app", "Bank", "Card payment of EUR 10.00 at Rimi", null, now)
        assertThat(ignoredPkg.storedCaptureId).isNull()

        // 2. OTP from approved bank must be dropped without saving
        val otp = captureRepo.processIncomingNotification("k_otp", "ee.lhv.mobile", "LHV", "Your verification code is 918273. Do not share.", null, now)
        assertThat(otp.storedCaptureId).isNull()

        // 3. Valid high-confidence Rimi payment auto-adds + auto-categorises as Groceries
        val rimi = captureRepo.processIncomingNotification("k_rimi", "ee.lhv.mobile", "LHV", "Card payment of EUR 12.50 at Rimi", null, now)
        assertThat(rimi.status).isEqualTo(CaptureStatus.AUTO_ADDED)
        assertThat(rimi.autoAddedTransactionId).isNotNull()

        val addedTx = db.transactionDao().getById(rimi.autoAddedTransactionId!!)
        assertThat(addedTx?.amountMinor).isEqualTo(1250L)
        assertThat(addedTx?.merchant).isEqualTo("Rimi")
        val groceriesCat = db.categoryDao().findByNameAndType("Groceries", TransactionType.EXPENSE)
        assertThat(addedTx?.categoryId).isEqualTo(groceriesCat?.id)

        // 4. Recurring rule for same amount/merchant today must NOT double-post!
        walletRepo.saveRecurringRule(
            RecurringRuleEntity(
                title = "Rimi",
                merchant = "Rimi",
                type = TransactionType.EXPENSE,
                amountMinor = 1250L,
                currencyCode = "EUR",
                accountId = mainId,
                nextDueEpochDay = LocalDate.now().toEpochDay(),
                autoPost = true
            )
        )
        val postedCount = walletRepo.processDueRecurringRules(LocalDate.now())
        assertThat(postedCount).isEqualTo(0)
    }

    @Test
    fun databaseMigration_1_to_2_preservesTransactionsAndCreatesDebtTable() {
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null) // in-memory SQLite DB
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(sqldb: androidx.sqlite.db.SupportSQLiteDatabase) {
                        sqldb.execSQL(
                            """
                            CREATE TABLE transactions (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                type TEXT NOT NULL,
                                amountMinor INTEGER NOT NULL,
                                currencyCode TEXT NOT NULL,
                                accountId INTEGER NOT NULL,
                                merchant TEXT NOT NULL,
                                timestampEpochMs INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        sqldb.execSQL(
                            "INSERT INTO transactions (type, amountMinor, currencyCode, accountId, merchant, timestampEpochMs) VALUES ('EXPENSE', 1250, 'EUR', 1, 'Rimi', 1700000000000)"
                        )
                    }
                    override fun onUpgrade(sqldb: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val sqldb = helper.writableDatabase
        WalletDatabase.MIGRATION_1_2.migrate(sqldb)

        // Verify original row preserved with isFavorite = 0
        sqldb.query("SELECT merchant, amountMinor, isFavorite FROM transactions").use { c ->
            assertThat(c.moveToFirst()).isTrue()
            assertThat(c.getString(0)).isEqualTo("Rimi")
            assertThat(c.getLong(1)).isEqualTo(1250L)
            assertThat(c.getInt(2)).isEqualTo(0)
        }
        // Verify new debt_entries table works
        sqldb.execSQL(
            "INSERT INTO debt_entries (personName, direction, amountMinor, settledAmountMinor, currencyCode, note, isSettled, createdAtEpochMs) VALUES ('Alex', 'LENT', 2500, 0, 'EUR', 'Lunch', 0, 1700000000000)"
        )
        sqldb.query("SELECT personName, amountMinor FROM debt_entries").use { c ->
            assertThat(c.moveToFirst()).isTrue()
            assertThat(c.getString(0)).isEqualTo("Alex")
            assertThat(c.getLong(1)).isEqualTo(2500L)
        }
        helper.close()
    }

    @Test
    fun seededDefaults_deduplicatesAndAllowsDeletingAnyCategorySafely() = runBlocking {
        val initialCount = db.categoryDao().getAllSync().size
        assertThat(initialCount).isEqualTo(19)

        // Simulate duplicate system category + rule from prior concurrent seed
        val groceries = db.categoryDao().findByNameAndType("Groceries", TransactionType.EXPENSE)!!
        val dupId = db.categoryDao().insert(groceries.copy(id = 0))
        val accId = db.accountDao().getAllAccountsSync().first().id
        val txId = walletRepo.saveTransaction(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                amountMinor = 999L,
                accountId = accId,
                categoryId = dupId,
                merchant = "Rimi",
                timestampEpochMs = System.currentTimeMillis()
            )
        )

        // Re-running seedDefaultsIfNeeded deduplicates and re-points transactions to primary category
        WalletDatabase.seedDefaultsIfNeeded(db)
        assertThat(db.categoryDao().getAllSync().size).isEqualTo(19)
        assertThat(db.transactionDao().getById(txId)?.categoryId).isEqualTo(groceries.id)

        // Deleting even a built-in category succeeds and nullifies categoryId on linked transactions
        walletRepo.deleteCategory(groceries)
        assertThat(db.categoryDao().getById(groceries.id)).isNull()
        assertThat(db.transactionDao().getById(txId)?.categoryId).isNull()
    }

    @Test
    fun databaseMigration_2_to_3_backfillsCanonicalSyncUuidsAndCreatesTombstones() {
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(sqldb: androidx.sqlite.db.SupportSQLiteDatabase) {
                        sqldb.execSQL("CREATE TABLE accounts (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, type TEXT NOT NULL, iconKey TEXT NOT NULL, colorHex INTEGER NOT NULL, currencyCode TEXT NOT NULL, openingBalanceMinor INTEGER NOT NULL, linkedPackageName TEXT, maskedCardLast4 TEXT, includeInTotal INTEGER NOT NULL, isArchived INTEGER NOT NULL, isPinned INTEGER NOT NULL, sortOrder INTEGER NOT NULL, createdAtEpochMs INTEGER NOT NULL)")
                        sqldb.execSQL("CREATE TABLE categories (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, type TEXT NOT NULL, iconKey TEXT NOT NULL, colorHex INTEGER NOT NULL, isSystem INTEGER NOT NULL, isArchived INTEGER NOT NULL, sortOrder INTEGER NOT NULL)")
                        sqldb.execSQL("CREATE TABLE transactions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, type TEXT NOT NULL, amountMinor INTEGER NOT NULL, currencyCode TEXT NOT NULL, accountId INTEGER NOT NULL, merchant TEXT NOT NULL, timestampEpochMs INTEGER NOT NULL, updatedAtEpochMs INTEGER NOT NULL)")
                        sqldb.execSQL("CREATE TABLE budgets (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, amountMinor INTEGER NOT NULL)")
                        sqldb.execSQL("CREATE TABLE savings_goals (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, targetAmountMinor INTEGER NOT NULL)")
                        sqldb.execSQL("CREATE TABLE recurring_rules (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, amountMinor INTEGER NOT NULL)")
                        sqldb.execSQL("CREATE TABLE categorisation_rules (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, pattern TEXT NOT NULL)")
                        sqldb.execSQL("CREATE TABLE debt_entries (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, personName TEXT NOT NULL, amountMinor INTEGER NOT NULL)")

                        sqldb.execSQL("INSERT INTO accounts (name, type, iconKey, colorHex, currencyCode, openingBalanceMinor, includeInTotal, isArchived, isPinned, sortOrder, createdAtEpochMs) VALUES ('Main Bank', 'BANK', 'bank', 0, 'EUR', 50000, 1, 0, 1, 0, 1000)")
                        sqldb.execSQL("INSERT INTO categories (name, type, iconKey, colorHex, isSystem, isArchived, sortOrder) VALUES ('Groceries', 'EXPENSE', 'groceries', 0, 1, 0, 0)")
                        sqldb.execSQL("INSERT INTO transactions (type, amountMinor, currencyCode, accountId, merchant, timestampEpochMs, updatedAtEpochMs) VALUES ('EXPENSE', 1250, 'EUR', 1, 'Rimi', 1700000000000, 1700000000000)")
                    }
                    override fun onUpgrade(sqldb: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val sqldb = helper.writableDatabase
        WalletDatabase.MIGRATION_2_3.migrate(sqldb)

        sqldb.query("SELECT syncUuid FROM accounts WHERE name = 'Main Bank'").use { c ->
            assertThat(c.moveToFirst()).isTrue()
            assertThat(c.getString(0)).isEqualTo("sys-acc-main-bank")
        }
        sqldb.query("SELECT syncUuid FROM categories WHERE name = 'Groceries'").use { c ->
            assertThat(c.moveToFirst()).isTrue()
            assertThat(c.getString(0)).isEqualTo("sys-cat-expense-groceries")
        }
        sqldb.query("SELECT syncUuid FROM transactions WHERE merchant = 'Rimi'").use { c ->
            assertThat(c.moveToFirst()).isTrue()
            assertThat(c.getString(0)).isNotEmpty()
        }
        sqldb.execSQL("INSERT INTO sync_tombstones (entityType, syncUuid, deletedAtEpochMs) VALUES ('transaction', 'tx-123', 1700000005000)")
        sqldb.query("SELECT COUNT(*) FROM sync_tombstones").use { c ->
            assertThat(c.moveToFirst()).isTrue()
            assertThat(c.getInt(0)).isEqualTo(1)
        }
        helper.close()
    }

    @Test
    fun twoDeviceRoomSync_mergesEditsPropagatesDeletesAndDeduplicatesDefaults() = runBlocking {
        // Device B (Tablet) gets its own fresh Room DB seeded with identical canonical defaults
        val tabletDb = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            WalletDatabase.seedDefaultsIfNeeded(tabletDb)
            val tabletWalletRepo = WalletRepository(tabletDb)
            val prefsRepo = UserPreferencesRepository(context.walletDataStore)
            val phoneSync = CloudSyncRepository(context, db, prefsRepo)
            val tabletSync = CloudSyncRepository(context, tabletDb, prefsRepo)

            // Phone adds a €12.50 Rimi expense and a custom Revolut account
            val phoneMainAcc = db.accountDao().getAllAccountsSync().first { it.name == "Main Bank" }
            val phoneGroceries = db.categoryDao().findByNameAndType("Groceries", TransactionType.EXPENSE)!!
            val phoneTxId = walletRepo.saveTransaction(
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountMinor = 12_50L,
                    currencyCode = "EUR",
                    accountId = phoneMainAcc.id,
                    categoryId = phoneGroceries.id,
                    merchant = "Rimi",
                    timestampEpochMs = 1_700_000_000_000L
                )
            )
            walletRepo.saveAccount(
                AccountEntity(
                    name = "Revolut",
                    type = AccountType.DIGITAL_WALLET,
                    openingBalanceMinor = 250_00L
                )
            )

            // Tablet adds a €500.00 Salary income on its own Main Bank
            val tabletMainAcc = tabletDb.accountDao().getAllAccountsSync().first { it.name == "Main Bank" }
            val tabletSalary = tabletDb.categoryDao().findByNameAndType("Salary", TransactionType.INCOME)!!
            tabletWalletRepo.saveTransaction(
                TransactionEntity(
                    type = TransactionType.INCOME,
                    amountMinor = 500_00L,
                    currencyCode = "EUR",
                    accountId = tabletMainAcc.id,
                    categoryId = tabletSalary.id,
                    merchant = "TalTech",
                    timestampEpochMs = 1_700_000_060_000L
                )
            )

            // Simulate encrypted cloud handoff: Phone -> Cloud -> Tablet -> Cloud -> Phone
            val passphrase = "SyncTestPassphrase2026"
            val phoneBlob = CloudSyncEngine.encryptEnvelope(phoneSync.exportLocalEnvelope(), passphrase)
            val cloudOnTablet = CloudSyncEngine.decryptEnvelope(phoneBlob, passphrase)
            val mergedOnTablet = CloudSyncEngine.mergeEnvelopes(tabletSync.exportLocalEnvelope(), cloudOnTablet, "tablet")
            tabletSync.applyMergedEnvelope(mergedOnTablet.merged)

            // Tablet now must have exact 19 categories (no duplicates!), 3 accounts, 2 transactions
            assertThat(tabletDb.categoryDao().getAllSync()).hasSize(19)
            assertThat(tabletDb.accountDao().getAllAccountsSync()).hasSize(3)
            assertThat(tabletDb.transactionDao().getAllSync()).hasSize(2)
            val tabletMainBalance = tabletWalletRepo.getAllAccountsWithBalancesSync()
                .first { it.account.name == "Main Bank" }.currentBalanceMinor
            assertThat(tabletMainBalance).isEqualTo(487_50L) // +500 - 12.50

            // Sync back to Phone
            val tabletBlob = CloudSyncEngine.encryptEnvelope(tabletSync.exportLocalEnvelope(), passphrase)
            val mergedOnPhone = CloudSyncEngine.mergeEnvelopes(
                phoneSync.exportLocalEnvelope(),
                CloudSyncEngine.decryptEnvelope(tabletBlob, passphrase),
                "phone"
            )
            phoneSync.applyMergedEnvelope(mergedOnPhone.merged)
            assertThat(db.transactionDao().getAllSync()).hasSize(2)

            // Now Phone deletes Rimi transaction -> syncs to Tablet -> Rimi must disappear on Tablet!
            walletRepo.deleteTransaction(phoneTxId)
            val deleteBlob = CloudSyncEngine.encryptEnvelope(phoneSync.exportLocalEnvelope(), passphrase)
            val mergedAfterDelete = CloudSyncEngine.mergeEnvelopes(
                tabletSync.exportLocalEnvelope(),
                CloudSyncEngine.decryptEnvelope(deleteBlob, passphrase),
                "tablet"
            )
            tabletSync.applyMergedEnvelope(mergedAfterDelete.merged)
            assertThat(tabletDb.transactionDao().getAllSync()).hasSize(1)
            assertThat(tabletDb.transactionDao().getAllSync().first().merchant).isEqualTo("TalTech")
            val finalMainBalance = tabletWalletRepo.getAllAccountsWithBalancesSync()
                .first { it.account.name == "Main Bank" }.currentBalanceMinor
            assertThat(finalMainBalance).isEqualTo(500_00L)
        } finally {
            tabletDb.close()
        }
    }

    @Test
    fun benchmarkScale_100_1000_10000_50000_transactions() = runBlocking {
        val accId = db.accountDao().getAllAccountsSync().first().id
        val catId = db.categoryDao().getAllSync().first().id
        val baseMs = LocalDate.of(2025, 1, 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val scales = listOf(100, 1_000, 10_000, 50_000)
        var currentCount = 0

        fun percentile(sorted: List<Long>, p: Double): Long {
            if (sorted.isEmpty()) return 0L
            val idx = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.lastIndex)
            return sorted[idx]
        }

        for (target in scales) {
            val toInsert = target - currentCount
            val batch = List(toInsert) { idx ->
                val n = currentCount + idx
                TransactionEntity(
                    type = if (n % 10 == 0) TransactionType.INCOME else TransactionType.EXPENSE,
                    amountMinor = ((n % 500) + 1) * 100L,
                    currencyCode = "EUR",
                    accountId = accId,
                    categoryId = catId,
                    merchant = "Merchant ${n % 40}",
                    timestampEpochMs = baseMs + n * 60_000L
                )
            }
            val insertMs = measureTimeMillis {
                batch.chunked(2_000).forEach { db.transactionDao().insertAll(it) }
            }
            currentCount = target

            val balanceSamples = (1..5).map { measureTimeMillis { walletRepo.getAllAccountsWithBalancesSync() } }.sorted()
            val recentWindowStart = baseMs + (target - 500).coerceAtLeast(0) * 60_000L
            val recentWindowEnd = baseMs + target * 60_000L
            val rangeSamples = (1..5).map { measureTimeMillis { db.transactionDao().getInRangeSync(recentWindowStart, recentWindowEnd) } }.sorted()
            val searchMs = measureTimeMillis {
                val q = androidx.sqlite.db.SimpleSQLiteQuery(
                    "SELECT * FROM transactions WHERE merchant LIKE ? ORDER BY timestampEpochMs DESC LIMIT 40",
                    arrayOf("%Merchant 7%")
                )
                db.query(q).use { cursor -> assertThat(cursor.count).isAtLeast(1) }
            }
            val analyticsMs = measureTimeMillis {
                val slice = db.transactionDao().getInRangeSync(recentWindowStart, recentWindowEnd)
                app.imtiaz.wallet.domain.AccountingEngine.expandCategoryAllocations(slice, emptyMap(), TransactionType.EXPENSE)
            }
            val usedMemMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024)
            println(
                "BENCHMARK_SCALE=$target insertMs=$insertMs " +
                    "balanceMedMs=${percentile(balanceSamples, 0.5)} balanceP95Ms=${percentile(balanceSamples, 0.95)} " +
                    "rangeMedMs=${percentile(rangeSamples, 0.5)} rangeP95Ms=${percentile(rangeSamples, 0.95)} " +
                    "searchMs=$searchMs analyticsMs=$analyticsMs heapMb=$usedMemMb"
            )

            assertThat(db.transactionDao().countAll()).isEqualTo(target)
        }
    }
}
