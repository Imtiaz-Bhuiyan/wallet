package app.imtiaz.wallet.core.database.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteQuery
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.CaptureStatus
import app.imtiaz.wallet.core.model.TransactionType
import kotlinx.coroutines.flow.Flow

data class AccountBalanceDelta(
    val accountId: Long,
    val deltaMinor: Long
)

data class CategorySpendRow(
    val categoryId: Long?,
    val totalMinor: Long,
    val txCount: Int
)

data class MerchantSpendRow(
    val merchant: String,
    val totalMinor: Long,
    val txCount: Int
)

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE isArchived = 0 ORDER BY isPinned DESC, sortOrder ASC, id ASC")
    fun observeActiveAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY isArchived ASC, isPinned DESC, sortOrder ASC, id ASC")
    fun observeAllAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY id ASC")
    suspend fun getAllAccountsSync(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun getById(id: Long): AccountEntity?

    @Query("SELECT * FROM accounts WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun findByName(name: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(account: AccountEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(accounts: List<AccountEntity>)

    @Update
    suspend fun update(account: AccountEntity)

    @Delete
    suspend fun delete(account: AccountEntity)

    @Query("DELETE FROM accounts")
    suspend fun deleteAll()
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE isArchived = 0 ORDER BY sortOrder ASC, name ASC")
    fun observeActiveCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY type ASC, isArchived ASC, sortOrder ASC, name ASC")
    fun observeAllCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY id ASC")
    suspend fun getAllSync(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun getById(id: Long): CategoryEntity?

    @Query("SELECT * FROM categories WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) AND type = :type LIMIT 1")
    suspend fun findByNameAndType(name: String, type: TransactionType): CategoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(category: CategoryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(categories: List<CategoryEntity>)

    @Update
    suspend fun update(category: CategoryEntity)

    @Delete
    suspend fun delete(category: CategoryEntity)

    @Query("DELETE FROM categories")
    suspend fun deleteAll()
}

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions ORDER BY timestampEpochMs DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 40): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE timestampEpochMs BETWEEN :startMs AND :endMs ORDER BY timestampEpochMs DESC, id DESC")
    fun observeInRange(startMs: Long, endMs: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE timestampEpochMs BETWEEN :startMs AND :endMs ORDER BY timestampEpochMs DESC, id DESC")
    suspend fun getInRangeSync(startMs: Long, endMs: Long): List<TransactionEntity>

    @RawQuery(observedEntities = [TransactionEntity::class])
    fun pagingFiltered(query: SupportSQLiteQuery): PagingSource<Int, TransactionEntity>

    @Query("SELECT * FROM transactions ORDER BY timestampEpochMs DESC, id DESC")
    suspend fun getAllSync(): List<TransactionEntity>

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun countAll(): Int

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getById(id: Long): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE transferGroupId = :groupId")
    suspend fun getByTransferGroup(groupId: String): List<TransactionEntity>

    @Query("""
        SELECT accountId AS accountId,
               SUM(CASE
                   WHEN type = 'INCOME' THEN amountMinor
                   WHEN type = 'EXPENSE' THEN -amountMinor
                   WHEN type = 'TRANSFER' THEN -(amountMinor + transferFeeMinor)
                   WHEN type = 'ADJUSTMENT' THEN amountMinor
                   ELSE 0
               END) AS deltaMinor
        FROM transactions
        GROUP BY accountId
    """)
    fun observeOutgoingAndDirectDeltas(): Flow<List<AccountBalanceDelta>>

    @Query("""
        SELECT targetAccountId AS accountId,
               SUM(COALESCE(targetAmountMinor, amountMinor)) AS deltaMinor
        FROM transactions
        WHERE type = 'TRANSFER' AND targetAccountId IS NOT NULL
        GROUP BY targetAccountId
    """)
    fun observeIncomingTransferDeltas(): Flow<List<AccountBalanceDelta>>

    @Query("""
        SELECT accountId AS accountId,
               SUM(CASE
                   WHEN type = 'INCOME' THEN amountMinor
                   WHEN type = 'EXPENSE' THEN -amountMinor
                   WHEN type = 'TRANSFER' THEN -(amountMinor + transferFeeMinor)
                   WHEN type = 'ADJUSTMENT' THEN amountMinor
                   ELSE 0
               END) AS deltaMinor
        FROM transactions
        GROUP BY accountId
    """)
    suspend fun getOutgoingAndDirectDeltasSync(): List<AccountBalanceDelta>

    @Query("""
        SELECT targetAccountId AS accountId,
               SUM(COALESCE(targetAmountMinor, amountMinor)) AS deltaMinor
        FROM transactions
        WHERE type = 'TRANSFER' AND targetAccountId IS NOT NULL
        GROUP BY targetAccountId
    """)
    suspend fun getIncomingTransferDeltasSync(): List<AccountBalanceDelta>

    @Query("""
        SELECT categoryId AS categoryId, SUM(amountMinor) AS totalMinor, COUNT(*) AS txCount
        FROM transactions
        WHERE type = :type AND currencyCode = :currencyCode AND timestampEpochMs BETWEEN :startMs AND :endMs
        GROUP BY categoryId
        ORDER BY totalMinor DESC
    """)
    fun observeCategoryTotals(type: TransactionType, currencyCode: String, startMs: Long, endMs: Long): Flow<List<CategorySpendRow>>

    @Query("""
        SELECT merchant AS merchant, SUM(amountMinor) AS totalMinor, COUNT(*) AS txCount
        FROM transactions
        WHERE type = 'EXPENSE' AND currencyCode = :currencyCode AND merchant != '' AND timestampEpochMs BETWEEN :startMs AND :endMs
        GROUP BY merchant
        ORDER BY totalMinor DESC
        LIMIT :limit
    """)
    fun observeTopMerchants(currencyCode: String, startMs: Long, endMs: Long, limit: Int = 10): Flow<List<MerchantSpendRow>>

    @Query("""
        SELECT * FROM transactions
        WHERE amountMinor = :amountMinor
          AND currencyCode = :currencyCode
          AND timestampEpochMs BETWEEN :startMs AND :endMs
        ORDER BY timestampEpochMs DESC
        LIMIT 25
    """)
    suspend fun findPotentialDuplicates(amountMinor: Long, currencyCode: String, startMs: Long, endMs: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE externalReference = :ref LIMIT 1")
    suspend fun findByExternalReference(ref: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE recurringRuleId = :ruleId AND timestampEpochMs BETWEEN :startMs AND :endMs LIMIT 1")
    suspend fun findRecurringMatchInWindow(ruleId: Long, startMs: Long, endMs: Long): TransactionEntity?

    @Query("SELECT DISTINCT merchant FROM transactions WHERE merchant != '' ORDER BY timestampEpochMs DESC LIMIT 40")
    fun observeRecentMerchants(): Flow<List<String>>

    @Query("SELECT * FROM transactions WHERE isReimbursable = 1 ORDER BY isReimbursed ASC, timestampEpochMs DESC")
    fun observeReimbursables(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE isFavorite = 1 ORDER BY timestampEpochMs DESC")
    fun observeFavorites(): Flow<List<TransactionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(tx: TransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(txs: List<TransactionEntity>): List<Long>

    @Update
    suspend fun update(tx: TransactionEntity)

    @Delete
    suspend fun delete(tx: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM transactions WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM transactions WHERE importBatchId = :batchId")
    suspend fun deleteByImportBatch(batchId: Long)

    @Query("UPDATE transactions SET categoryId = :categoryId, updatedAtEpochMs = :now WHERE id IN (:ids)")
    suspend fun bulkUpdateCategory(ids: List<Long>, categoryId: Long?, now: Long = System.currentTimeMillis())

    @Query("UPDATE transactions SET accountId = :accountId, updatedAtEpochMs = :now WHERE id IN (:ids)")
    suspend fun bulkUpdateAccount(ids: List<Long>, accountId: Long, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()
}

@Dao
interface TransactionSplitDao {
    @Query("SELECT * FROM transaction_splits")
    fun observeAll(): Flow<List<TransactionSplitEntity>>

    @Query("SELECT * FROM transaction_splits WHERE transactionId = :txId")
    suspend fun getForTransaction(txId: Long): List<TransactionSplitEntity>

    @Query("SELECT * FROM transaction_splits")
    suspend fun getAllSync(): List<TransactionSplitEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(splits: List<TransactionSplitEntity>)

    @Query("DELETE FROM transaction_splits WHERE transactionId = :txId")
    suspend fun deleteForTransaction(txId: Long)

    @Query("DELETE FROM transaction_splits")
    suspend fun deleteAll()
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets ORDER BY isActive DESC, id ASC")
    fun observeAll(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets WHERE isActive = 1 ORDER BY id ASC")
    suspend fun getActiveSync(): List<BudgetEntity>

    @Query("SELECT * FROM budgets")
    suspend fun getAllSync(): List<BudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(budget: BudgetEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(budgets: List<BudgetEntity>)

    @Update
    suspend fun update(budget: BudgetEntity)

    @Delete
    suspend fun delete(budget: BudgetEntity)

    @Query("DELETE FROM budgets")
    suspend fun deleteAll()
}

@Dao
interface SavingsGoalDao {
    @Query("SELECT * FROM savings_goals ORDER BY isCompleted ASC, createdAtEpochMs DESC")
    fun observeAll(): Flow<List<SavingsGoalEntity>>

    @Query("SELECT * FROM savings_goals")
    suspend fun getAllSync(): List<SavingsGoalEntity>

    @Query("SELECT * FROM savings_goals WHERE id = :id")
    suspend fun getById(id: Long): SavingsGoalEntity?

    @Query("SELECT * FROM goal_contributions WHERE goalId = :goalId ORDER BY timestampEpochMs DESC")
    fun observeContributions(goalId: Long): Flow<List<GoalContributionEntity>>

    @Query("SELECT * FROM goal_contributions")
    suspend fun getAllContributionsSync(): List<GoalContributionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(goal: SavingsGoalEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(goals: List<SavingsGoalEntity>)

    @Update
    suspend fun update(goal: SavingsGoalEntity)

    @Delete
    suspend fun delete(goal: SavingsGoalEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContribution(contribution: GoalContributionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllContributions(contributions: List<GoalContributionEntity>)

    @Query("DELETE FROM savings_goals")
    suspend fun deleteAll()
}

@Dao
interface RecurringDao {
    @Query("SELECT * FROM recurring_rules ORDER BY isPaused ASC, nextDueEpochDay ASC")
    fun observeAll(): Flow<List<RecurringRuleEntity>>

    @Query("SELECT * FROM recurring_rules WHERE isPaused = 0 AND nextDueEpochDay <= :epochDay")
    suspend fun getDueRules(epochDay: Long): List<RecurringRuleEntity>

    @Query("SELECT * FROM recurring_rules")
    suspend fun getAllSync(): List<RecurringRuleEntity>

    @Query("SELECT * FROM recurring_price_history WHERE ruleId = :ruleId ORDER BY changedAtEpochMs DESC")
    fun observePriceHistory(ruleId: Long): Flow<List<RecurringPriceHistoryEntity>>

    @Query("SELECT * FROM recurring_price_history")
    suspend fun getAllPriceHistorySync(): List<RecurringPriceHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: RecurringRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<RecurringRuleEntity>)

    @Update
    suspend fun update(rule: RecurringRuleEntity)

    @Delete
    suspend fun delete(rule: RecurringRuleEntity)

    @Query("DELETE FROM recurring_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM recurring_rules WHERE id = :id")
    suspend fun getById(id: Long): RecurringRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPriceHistory(entry: RecurringPriceHistoryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllPriceHistory(entries: List<RecurringPriceHistoryEntity>)

    @Query("DELETE FROM recurring_rules")
    suspend fun deleteAll()
}

@Dao
interface CategorisationRuleDao {
    @Query("SELECT * FROM categorisation_rules ORDER BY priority ASC, id ASC")
    fun observeAll(): Flow<List<CategorisationRuleEntity>>

    @Query("SELECT * FROM categorisation_rules WHERE isEnabled = 1 ORDER BY priority ASC, id ASC")
    suspend fun getEnabledSync(): List<CategorisationRuleEntity>

    @Query("SELECT * FROM categorisation_rules")
    suspend fun getAllSync(): List<CategorisationRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: CategorisationRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<CategorisationRuleEntity>)

    @Update
    suspend fun update(rule: CategorisationRuleEntity)

    @Delete
    suspend fun delete(rule: CategorisationRuleEntity)

    @Query("DELETE FROM categorisation_rules")
    suspend fun deleteAll()

    @Query("SELECT * FROM merchant_corrections WHERE merchantNormalized = :key")
    suspend fun getCorrection(key: String): MerchantCorrectionEntity?

    @Query("SELECT * FROM merchant_corrections WHERE dismissed = 0 AND correctionCount >= 2")
    fun observeRuleSuggestions(): Flow<List<MerchantCorrectionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCorrection(entry: MerchantCorrectionEntity)
}

@Dao
interface AutoCaptureDao {
    @Query("SELECT * FROM bank_app_configs ORDER BY isEnabled DESC, displayName ASC")
    fun observeBankApps(): Flow<List<BankAppConfigEntity>>

    @Query("SELECT * FROM bank_app_configs WHERE packageName = :pkg LIMIT 1")
    suspend fun getBankApp(pkg: String): BankAppConfigEntity?

    @Query("SELECT * FROM bank_app_configs")
    suspend fun getAllBankAppsSync(): List<BankAppConfigEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBankApp(config: BankAppConfigEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllBankApps(configs: List<BankAppConfigEntity>)

    @Delete
    suspend fun deleteBankApp(config: BankAppConfigEntity)

    @Query("SELECT * FROM captured_notifications ORDER BY createdAtEpochMs DESC LIMIT 300")
    fun observeCaptured(): Flow<List<CapturedNotificationEntity>>

    @Query("SELECT COUNT(*) FROM captured_notifications WHERE status IN ('PENDING', 'DUPLICATE', 'NEEDS_CLARIFICATION')")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT * FROM captured_notifications WHERE id = :id")
    suspend fun getCapturedById(id: Long): CapturedNotificationEntity?

    @Query("SELECT * FROM captured_notifications WHERE linkedTransactionId = :txId")
    suspend fun findByLinkedTransactionId(txId: Long): List<CapturedNotificationEntity>

    @Query("SELECT * FROM captured_notifications WHERE LOWER(reference) = LOWER(:ref) LIMIT 1")
    suspend fun findByReference(ref: String): CapturedNotificationEntity?

    @Query("SELECT * FROM captured_notifications WHERE notificationKey = :key AND createdAtEpochMs >= :sinceMs LIMIT 1")
    suspend fun findRecentByNotificationKey(key: String, sinceMs: Long): CapturedNotificationEntity?

    @Query("SELECT * FROM captured_notifications WHERE dedupeFingerprint = :fp AND createdAtEpochMs >= :sinceMs LIMIT 1")
    suspend fun findRecentByFingerprint(fp: String, sinceMs: Long): CapturedNotificationEntity?

    @Query("SELECT * FROM captured_notifications WHERE amountMinor = :amountMinor AND currencyCode = :currencyCode AND timestampEpochMs BETWEEN :startMs AND :endMs")
    suspend fun findCapturesInWindow(amountMinor: Long, currencyCode: String, startMs: Long, endMs: Long): List<CapturedNotificationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCaptured(item: CapturedNotificationEntity): Long

    @Update
    suspend fun updateCaptured(item: CapturedNotificationEntity)

    @Query("UPDATE captured_notifications SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: CaptureStatus)

    @Query("DELETE FROM captured_notifications")
    suspend fun deleteAllCaptureHistory()

    @Query("DELETE FROM bank_app_configs")
    suspend fun deleteAllBankApps()
}

@Dao
interface ExtrasDao {
    // Templates
    @Query("SELECT * FROM transaction_templates ORDER BY useCount DESC, name ASC")
    fun observeTemplates(): Flow<List<TransactionTemplateEntity>>

    @Query("SELECT * FROM transaction_templates")
    suspend fun getAllTemplatesSync(): List<TransactionTemplateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplate(template: TransactionTemplateEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllTemplates(templates: List<TransactionTemplateEntity>)

    @Delete
    suspend fun deleteTemplate(template: TransactionTemplateEntity)

    @Query("DELETE FROM transaction_templates WHERE id = :id")
    suspend fun deleteTemplateById(id: Long)

    @Query("SELECT * FROM transaction_templates WHERE id = :id")
    suspend fun getTemplateById(id: Long): TransactionTemplateEntity?

    @Query("DELETE FROM transaction_templates")
    suspend fun deleteAllTemplates()

    // Exchange rates
    @Query("SELECT * FROM exchange_rates")
    fun observeRates(): Flow<List<ExchangeRateEntity>>

    @Query("SELECT * FROM exchange_rates WHERE baseCurrency = :base AND targetCurrency = :target LIMIT 1")
    suspend fun getRate(base: String, target: String): ExchangeRateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRates(rates: List<ExchangeRateEntity>)

    // Backups
    @Query("SELECT * FROM backup_records ORDER BY createdAtEpochMs DESC")
    fun observeBackups(): Flow<List<BackupRecordEntity>>

    @Query("SELECT * FROM backup_records ORDER BY createdAtEpochMs DESC")
    suspend fun getAllBackupsSync(): List<BackupRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackup(record: BackupRecordEntity): Long

    @Delete
    suspend fun deleteBackup(record: BackupRecordEntity)

    // Debts (lent & borrowed)
    @Query("SELECT * FROM debt_entries ORDER BY isSettled ASC, createdAtEpochMs DESC")
    fun observeDebts(): Flow<List<DebtEntryEntity>>

    @Query("SELECT * FROM debt_entries")
    suspend fun getAllDebtsSync(): List<DebtEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDebt(entry: DebtEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllDebts(entries: List<DebtEntryEntity>)

    @Update
    suspend fun updateDebt(entry: DebtEntryEntity)

    @Delete
    suspend fun deleteDebt(entry: DebtEntryEntity)

    @Query("DELETE FROM debt_entries")
    suspend fun deleteAllDebts()

    // Import batches
    @Query("SELECT * FROM import_batches ORDER BY createdAtEpochMs DESC")
    fun observeImportBatches(): Flow<List<ImportBatchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertImportBatch(batch: ImportBatchEntity): Long

    @Query("UPDATE import_batches SET isUndone = 1 WHERE id = :id")
    suspend fun markBatchUndone(id: Long)

    // Sync Tombstones
    @Query("SELECT * FROM sync_tombstones")
    suspend fun getAllTombstonesSync(): List<SyncTombstoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTombstone(entry: SyncTombstoneEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllTombstones(entries: List<SyncTombstoneEntity>)

    @Query("DELETE FROM sync_tombstones")
    suspend fun deleteAllTombstones()

    @Query("DELETE FROM sync_tombstones WHERE entityType = :entityType AND syncUuid = :syncUuid")
    suspend fun deleteTombstone(entityType: String, syncUuid: String)
}
