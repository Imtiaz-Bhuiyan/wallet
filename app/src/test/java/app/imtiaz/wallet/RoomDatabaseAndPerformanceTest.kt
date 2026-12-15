package app.imtiaz.wallet

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.data.repository.CaptureRepository
import app.imtiaz.wallet.data.repository.WalletRepository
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
    fun benchmarkScale_100_1000_10000_50000_transactions() = runBlocking {
        val accId = db.accountDao().getAllAccountsSync().first().id
        val catId = db.categoryDao().getAllSync().first().id
        val baseMs = LocalDate.of(2025, 1, 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val scales = listOf(100, 1_000, 10_000, 50_000)
        var currentCount = 0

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

            val balanceQueryMs = measureTimeMillis {
                walletRepo.getAllAccountsWithBalancesSync()
            }
            val recentQueryMs = measureTimeMillis {
                db.transactionDao().getInRangeSync(baseMs + (target - 500).coerceAtLeast(0) * 60_000L, baseMs + target * 60_000L)
            }
            val usedMemMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024)
            println("BENCHMARK_SCALE=$target insertMs=$insertMs balanceAggMs=$balanceQueryMs rangeQueryMs=$recentQueryMs heapMb=$usedMemMb")

            assertThat(db.transactionDao().countAll()).isEqualTo(target)
        }
    }
}
