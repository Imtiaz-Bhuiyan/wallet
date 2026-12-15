package app.imtiaz.wallet.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import app.imtiaz.wallet.core.database.dao.*
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.AccountType
import app.imtiaz.wallet.core.model.RuleMatchType
import app.imtiaz.wallet.core.model.TransactionType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Database(
    entities = [
        AccountEntity::class,
        CategoryEntity::class,
        TransactionEntity::class,
        TransactionSplitEntity::class,
        BudgetEntity::class,
        SavingsGoalEntity::class,
        GoalContributionEntity::class,
        RecurringRuleEntity::class,
        RecurringPriceHistoryEntity::class,
        CategorisationRuleEntity::class,
        MerchantCorrectionEntity::class,
        BankAppConfigEntity::class,
        CapturedNotificationEntity::class,
        TransactionTemplateEntity::class,
        ExchangeRateEntity::class,
        BackupRecordEntity::class,
        DebtEntryEntity::class,
        ImportBatchEntity::class
    ],
    version = 2,
    exportSchema = true
)
@TypeConverters(WalletTypeConverters::class)
abstract class WalletDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun transactionDao(): TransactionDao
    abstract fun transactionSplitDao(): TransactionSplitDao
    abstract fun budgetDao(): BudgetDao
    abstract fun savingsGoalDao(): SavingsGoalDao
    abstract fun recurringDao(): RecurringDao
    abstract fun categorisationRuleDao(): CategorisationRuleDao
    abstract fun autoCaptureDao(): AutoCaptureDao
    abstract fun extrasDao(): ExtrasDao

    companion object {
        const val DB_NAME = "wallet_native.db"

        /**
         * Tested migration from schema v1 -> v2 (adds isFavorite column to transactions and debt_entries table).
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS debt_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        personName TEXT NOT NULL,
                        direction TEXT NOT NULL,
                        amountMinor INTEGER NOT NULL,
                        settledAmountMinor INTEGER NOT NULL,
                        currencyCode TEXT NOT NULL,
                        accountId INTEGER,
                        dueEpochDay INTEGER,
                        note TEXT NOT NULL,
                        isSettled INTEGER NOT NULL,
                        createdAtEpochMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_debt_entries_isSettled_createdAtEpochMs ON debt_entries(isSettled, createdAtEpochMs)")
            }
        }

        private val seedMutex = Mutex()

        fun create(context: Context, @Suppress("UNUSED_PARAMETER") scope: CoroutineScope): WalletDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                WalletDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }

        suspend fun seedDefaultsIfNeeded(db: WalletDatabase) = seedMutex.withLock {
            db.withTransaction {
                deduplicateSeededDefaultsInternal(db)
                if (db.categoryDao().getAllSync().isEmpty()) {
                val defaultCategories = listOf(
                    // Expense categories
                    CategoryEntity(name = "Groceries", type = TransactionType.EXPENSE, iconKey = "groceries", colorHex = 0xFFD2F86A, isSystem = true, sortOrder = 1),
                    CategoryEntity(name = "Dining", type = TransactionType.EXPENSE, iconKey = "dining", colorHex = 0xFFFF856F, isSystem = true, sortOrder = 2),
                    CategoryEntity(name = "Transport", type = TransactionType.EXPENSE, iconKey = "transport", colorHex = 0xFF83B9FF, isSystem = true, sortOrder = 3),
                    CategoryEntity(name = "Rent", type = TransactionType.EXPENSE, iconKey = "rent", colorHex = 0xFFBCA7FF, isSystem = true, sortOrder = 4),
                    CategoryEntity(name = "Bills & Utilities", type = TransactionType.EXPENSE, iconKey = "utilities", colorHex = 0xFFFFD66B, isSystem = true, sortOrder = 5),
                    CategoryEntity(name = "Subscriptions", type = TransactionType.EXPENSE, iconKey = "subscriptions", colorHex = 0xFFE4C1F9, isSystem = true, sortOrder = 6),
                    CategoryEntity(name = "Education", type = TransactionType.EXPENSE, iconKey = "education", colorHex = 0xFF7BE8E3, isSystem = true, sortOrder = 7),
                    CategoryEntity(name = "Shopping", type = TransactionType.EXPENSE, iconKey = "shopping", colorHex = 0xFFFFA8D5, isSystem = true, sortOrder = 8),
                    CategoryEntity(name = "Health", type = TransactionType.EXPENSE, iconKey = "health", colorHex = 0xFF68E5A1, isSystem = true, sortOrder = 9),
                    CategoryEntity(name = "Coffee & Snacks", type = TransactionType.EXPENSE, iconKey = "coffee", colorHex = 0xFFFFB76B, isSystem = true, sortOrder = 10),
                    CategoryEntity(name = "Entertainment", type = TransactionType.EXPENSE, iconKey = "entertainment", colorHex = 0xFFBCA7FF, isSystem = true, sortOrder = 11),
                    CategoryEntity(name = "Travel", type = TransactionType.EXPENSE, iconKey = "travel", colorHex = 0xFF83B9FF, isSystem = true, sortOrder = 12),
                    CategoryEntity(name = "Other", type = TransactionType.EXPENSE, iconKey = "category", colorHex = 0xFFD6D6D6, isSystem = true, sortOrder = 99),
                    // Income categories
                    CategoryEntity(name = "Salary", type = TransactionType.INCOME, iconKey = "salary", colorHex = 0xFF68E5A1, isSystem = true, sortOrder = 1),
                    CategoryEntity(name = "Freelance", type = TransactionType.INCOME, iconKey = "freelance", colorHex = 0xFFD2F86A, isSystem = true, sortOrder = 2),
                    CategoryEntity(name = "Scholarship", type = TransactionType.INCOME, iconKey = "education", colorHex = 0xFF83B9FF, isSystem = true, sortOrder = 3),
                    CategoryEntity(name = "Gift", type = TransactionType.INCOME, iconKey = "gift", colorHex = 0xFFBCA7FF, isSystem = true, sortOrder = 4),
                    CategoryEntity(name = "Refund", type = TransactionType.INCOME, iconKey = "transfer", colorHex = 0xFFFFD66B, isSystem = true, sortOrder = 5),
                    CategoryEntity(name = "Other", type = TransactionType.INCOME, iconKey = "category", colorHex = 0xFFD6D6D6, isSystem = true, sortOrder = 99)
                )
                db.categoryDao().insertAll(defaultCategories)

                // Seed Estonian & European default local categorisation rules (Section 10)
                val cats = db.categoryDao().getAllSync()
                fun catId(name: String, type: TransactionType = TransactionType.EXPENSE): Long? =
                    cats.firstOrNull { it.name.equals(name, ignoreCase = true) && it.type == type }?.id

                val defaultRules = buildList {
                    catId("Groceries")?.let { id ->
                        listOf("rimi", "lidl", "prisma", "selver", "maxima", "coop", "grossi", "aldi").forEachIndexed { idx, kw ->
                            add(CategorisationRuleEntity(name = kw.replaceFirstChar { it.uppercase() }, matchType = RuleMatchType.CONTAINS, pattern = kw, categoryId = id, transactionType = TransactionType.EXPENSE, priority = 10 + idx))
                        }
                    }
                    catId("Dining")?.let { id ->
                        // Put Bolt Food BEFORE Bolt so Bolt Food maps to Dining, not Transport!
                        listOf("bolt food", "wolt", "mcdonald", "hesburger", "kfc", "subway", "pizza", "kebab").forEachIndexed { idx, kw ->
                            add(CategorisationRuleEntity(name = kw.replaceFirstChar { it.uppercase() }, matchType = RuleMatchType.CONTAINS, pattern = kw, categoryId = id, transactionType = TransactionType.EXPENSE, priority = 5 + idx))
                        }
                    }
                    catId("Transport")?.let { id ->
                        listOf("bolt", "uber", "elron", "tallinna transport", "lux express", "circle k", "alexela").forEachIndexed { idx, kw ->
                            add(CategorisationRuleEntity(name = kw.replaceFirstChar { it.uppercase() }, matchType = RuleMatchType.CONTAINS, pattern = kw, categoryId = id, transactionType = TransactionType.EXPENSE, priority = 25 + idx))
                        }
                    }
                    catId("Subscriptions")?.let { id ->
                        listOf("netflix", "spotify", "chatgpt", "openai", "youtube", "apple.com/bill", "google one", "icloud").forEachIndexed { idx, kw ->
                            add(CategorisationRuleEntity(name = kw.replaceFirstChar { it.uppercase() }, matchType = RuleMatchType.CONTAINS, pattern = kw, categoryId = id, transactionType = TransactionType.EXPENSE, priority = 35 + idx))
                        }
                    }
                    catId("Bills & Utilities")?.let { id ->
                        listOf("elisa", "telia", "tele2", "eesti energia", "enefit", "tallinna vesi").forEachIndexed { idx, kw ->
                            add(CategorisationRuleEntity(name = kw.replaceFirstChar { it.uppercase() }, matchType = RuleMatchType.CONTAINS, pattern = kw, categoryId = id, transactionType = TransactionType.EXPENSE, priority = 45 + idx))
                        }
                    }
                    catId("Education")?.let { id ->
                        listOf("taltech", "tallinna tehnika", "coursera", "udemy", "rahva raamat").forEachIndexed { idx, kw ->
                            add(CategorisationRuleEntity(name = kw.replaceFirstChar { it.uppercase() }, matchType = RuleMatchType.CONTAINS, pattern = kw, categoryId = id, transactionType = TransactionType.EXPENSE, priority = 55 + idx))
                        }
                    }
                }
                if (defaultRules.isNotEmpty()) {
                    db.categorisationRuleDao().insertAll(defaultRules)
                }
            }

            if (db.accountDao().getAllAccountsSync().isEmpty()) {
                db.accountDao().insertAll(
                    listOf(
                        AccountEntity(
                            name = "Main Bank",
                            type = AccountType.BANK,
                            iconKey = "bank",
                            colorHex = 0xFFD2F86A,
                            currencyCode = "EUR",
                            openingBalanceMinor = 0L,
                            includeInTotal = true,
                            isPinned = true,
                            sortOrder = 0
                        ),
                        AccountEntity(
                            name = "Cash Wallet",
                            type = AccountType.CASH,
                            iconKey = "cash",
                            colorHex = 0xFFBCA7FF,
                            currencyCode = "EUR",
                            openingBalanceMinor = 0L,
                            includeInTotal = true,
                            isPinned = false,
                            sortOrder = 1
                        )
                    )
                )
            }
            }
        }

        /**
         * Safely cleans up duplicate seeded categories, rules, and empty duplicate default accounts
         * if a prior v2.0.0 build seeded defaults twice concurrently.
         */
        private suspend fun deduplicateSeededDefaultsInternal(db: WalletDatabase) {
            val allCats = db.categoryDao().getAllSync()
            if (allCats.isNotEmpty()) {
                val grouped = allCats.groupBy { "${it.name.trim().lowercase()}|${it.type.name}" }
                val sqldb = db.openHelper.writableDatabase
                grouped.values.filter { it.size > 1 }.forEach { dupGroup ->
                    val sorted = dupGroup.sortedBy { it.id }
                    val keepId = sorted.first().id
                    sorted.drop(1).filter { it.isSystem }.forEach { dup ->
                        sqldb.execSQL("UPDATE transactions SET categoryId = ? WHERE categoryId = ?", arrayOf(keepId, dup.id))
                        sqldb.execSQL("UPDATE transaction_splits SET categoryId = ? WHERE categoryId = ?", arrayOf(keepId, dup.id))
                        sqldb.execSQL("UPDATE budgets SET categoryId = ? WHERE categoryId = ?", arrayOf(keepId, dup.id))
                        sqldb.execSQL("UPDATE recurring_rules SET categoryId = ? WHERE categoryId = ?", arrayOf(keepId, dup.id))
                        sqldb.execSQL("UPDATE categorisation_rules SET categoryId = ? WHERE categoryId = ?", arrayOf(keepId, dup.id))
                        sqldb.execSQL("UPDATE transaction_templates SET categoryId = ? WHERE categoryId = ?", arrayOf(keepId, dup.id))
                        sqldb.execSQL("UPDATE captured_notifications SET suggestedCategoryId = ? WHERE suggestedCategoryId = ?", arrayOf(keepId, dup.id))
                        db.categoryDao().delete(dup)
                    }
                }
            }

            val allRules = db.categorisationRuleDao().getAllSync()
            if (allRules.isNotEmpty()) {
                val groupedRules = allRules.groupBy {
                    "${it.pattern.trim().lowercase()}|${it.matchType.name}|${it.categoryId}|${it.transactionType?.name.orEmpty()}"
                }
                groupedRules.values.filter { it.size > 1 }.forEach { dupRules ->
                    dupRules.sortedBy { it.id }.drop(1).forEach { dup ->
                        db.categorisationRuleDao().delete(dup)
                    }
                }
            }

            val allAccs = db.accountDao().getAllAccountsSync()
            if (allAccs.size > 2) {
                val sqldb = db.openHelper.writableDatabase
                val groupedAccs = allAccs.groupBy { "${it.name.trim().lowercase()}|${it.type.name}|${it.currencyCode}" }
                groupedAccs.values.filter { it.size > 1 }.forEach { dupAccs ->
                    val sorted = dupAccs.sortedBy { it.id }
                    val keepId = sorted.first().id
                    sorted.drop(1).filter { it.openingBalanceMinor == 0L }.forEach { dup ->
                        sqldb.execSQL("UPDATE transactions SET accountId = ? WHERE accountId = ?", arrayOf(keepId, dup.id))
                        sqldb.execSQL("UPDATE transactions SET targetAccountId = ? WHERE targetAccountId = ?", arrayOf(keepId, dup.id))
                        sqldb.execSQL("UPDATE budgets SET accountId = ? WHERE accountId = ?", arrayOf(keepId, dup.id))
                        sqldb.execSQL("UPDATE recurring_rules SET accountId = ? WHERE accountId = ?", arrayOf(keepId, dup.id))
                        sqldb.execSQL("UPDATE bank_app_configs SET linkedAccountId = ? WHERE linkedAccountId = ?", arrayOf(keepId, dup.id))
                        db.accountDao().delete(dup)
                    }
                }
            }
        }
    }
}
