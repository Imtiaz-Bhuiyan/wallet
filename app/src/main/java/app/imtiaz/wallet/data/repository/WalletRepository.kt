package app.imtiaz.wallet.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

data class TransactionFilter(
    val query: String = "",
    val accountId: Long? = null,
    val categoryId: Long? = null,
    val type: TransactionType? = null,
    val paymentMethod: PaymentMethod? = null,
    val tag: String? = null,
    val minAmountMinor: Long? = null,
    val maxAmountMinor: Long? = null,
    val startEpochMs: Long? = null,
    val endEpochMs: Long? = null,
    val autoCapturedOnly: Boolean? = null, // true = auto, false = manual, null = all
    val sortByAmountDesc: Boolean = false
)

class WalletRepository(private val db: WalletDatabase) {

    val accountDao = db.accountDao()
    val categoryDao = db.categoryDao()
    val transactionDao = db.transactionDao()
    val splitDao = db.transactionSplitDao()
    val budgetDao = db.budgetDao()
    val goalDao = db.savingsGoalDao()
    val recurringDao = db.recurringDao()
    val ruleDao = db.categorisationRuleDao()
    val extrasDao = db.extrasDao()

    fun observeActiveAccountsWithBalances(): Flow<List<AccountWithBalance>> = combine(
        accountDao.observeActiveAccounts(),
        transactionDao.observeOutgoingAndDirectDeltas(),
        transactionDao.observeIncomingTransferDeltas()
    ) { accounts, direct, incoming ->
        BalanceAndBudgetEngine.computeAccountBalances(accounts, direct, incoming)
    }

    fun observeAllAccountsWithBalances(): Flow<List<AccountWithBalance>> = combine(
        accountDao.observeAllAccounts(),
        transactionDao.observeOutgoingAndDirectDeltas(),
        transactionDao.observeIncomingTransferDeltas()
    ) { accounts, direct, incoming ->
        BalanceAndBudgetEngine.computeAccountBalances(accounts, direct, incoming)
    }

    suspend fun getAllAccountsWithBalancesSync(): List<AccountWithBalance> =
        BalanceAndBudgetEngine.computeAccountBalances(
            accountDao.getAllAccountsSync(),
            transactionDao.getOutgoingAndDirectDeltasSync(),
            transactionDao.getIncomingTransferDeltasSync()
        )

    fun observeActiveCategories(): Flow<List<CategoryEntity>> = categoryDao.observeActiveCategories()
    fun observeAllCategories(): Flow<List<CategoryEntity>> = categoryDao.observeAllCategories()
    fun observeRecentTransactions(limit: Int = 40): Flow<List<TransactionEntity>> = transactionDao.observeRecent(limit)
    fun observeTransactionsInRange(startMs: Long, endMs: Long): Flow<List<TransactionEntity>> =
        transactionDao.observeInRange(startMs, endMs)
    fun observeRecentMerchants(): Flow<List<String>> = transactionDao.observeRecentMerchants()
    fun observeBudgets(): Flow<List<BudgetEntity>> = budgetDao.observeAll()
    fun observeGoals(): Flow<List<SavingsGoalEntity>> = goalDao.observeAll()
    fun observeGoalContributions(goalId: Long): Flow<List<GoalContributionEntity>> = goalDao.observeContributions(goalId)
    fun observeRecurringRules(): Flow<List<RecurringRuleEntity>> = recurringDao.observeAll()
    fun observePriceHistory(ruleId: Long): Flow<List<RecurringPriceHistoryEntity>> = recurringDao.observePriceHistory(ruleId)
    fun observeCategorisationRules(): Flow<List<CategorisationRuleEntity>> = ruleDao.observeAll()
    fun observeRuleSuggestions(): Flow<List<MerchantCorrectionEntity>> = ruleDao.observeRuleSuggestions()
    fun observeTemplates(): Flow<List<TransactionTemplateEntity>> = extrasDao.observeTemplates()
    fun observeDebts(): Flow<List<DebtEntryEntity>> = extrasDao.observeDebts()
    fun observeImportBatches(): Flow<List<ImportBatchEntity>> = extrasDao.observeImportBatches()
    fun observeReimbursables(): Flow<List<TransactionEntity>> = transactionDao.observeReimbursables()
    fun observeFavorites(): Flow<List<TransactionEntity>> = transactionDao.observeFavorites()
    fun observeExchangeRates(): Flow<List<ExchangeRateEntity>> = extrasDao.observeRates()

    /**
     * Indexed Paging 3 stream supporting 50,000+ transactions without loading all rows into memory.
     */
    fun pagingTransactions(filter: TransactionFilter): Flow<PagingData<TransactionEntity>> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<Any>()

        if (filter.query.isNotBlank()) {
            val like = "%${filter.query.trim()}%"
            clauses += "(merchant LIKE ? OR notes LIKE ? OR tagsCsv LIKE ?)"
            args += like; args += like; args += like
        }
        filter.accountId?.let {
            clauses += "(accountId = ? OR targetAccountId = ?)"
            args += it; args += it
        }
        filter.categoryId?.let {
            clauses += "categoryId = ?"
            args += it
        }
        filter.type?.let {
            clauses += "type = ?"
            args += it.name
        }
        filter.paymentMethod?.let {
            clauses += "paymentMethod = ?"
            args += it.name
        }
        filter.tag?.takeIf { it.isNotBlank() }?.let {
            clauses += "tagsCsv LIKE ?"
            args += "%${it.trim()}%"
        }
        filter.minAmountMinor?.let {
            clauses += "amountMinor >= ?"
            args += it
        }
        filter.maxAmountMinor?.let {
            clauses += "amountMinor <= ?"
            args += it
        }
        filter.startEpochMs?.let {
            clauses += "timestampEpochMs >= ?"
            args += it
        }
        filter.endEpochMs?.let {
            clauses += "timestampEpochMs <= ?"
            args += it
        }
        filter.autoCapturedOnly?.let { auto ->
            clauses += "isAutoCaptured = ?"
            args += if (auto) 1 else 0
        }

        val where = if (clauses.isEmpty()) "" else " WHERE ${clauses.joinToString(" AND ")}"
        val orderBy = if (filter.sortByAmountDesc) {
            " ORDER BY amountMinor DESC, timestampEpochMs DESC"
        } else {
            " ORDER BY timestampEpochMs DESC, id DESC"
        }

        val sql = "SELECT * FROM transactions$where$orderBy"
        val query = SimpleSQLiteQuery(sql, args.toTypedArray())

        return Pager(
            config = PagingConfig(pageSize = 40, prefetchDistance = 20, enablePlaceholders = false),
            pagingSourceFactory = { transactionDao.pagingFiltered(query) }
        ).flow
    }

    suspend fun saveTransaction(
        tx: TransactionEntity,
        splits: List<TransactionSplitEntity> = emptyList(),
        previousCategoryId: Long? = null
    ): Long = db.withTransaction {
        val normalized = if (tx.type == TransactionType.TRANSFER && tx.transferGroupId == null) {
            tx.copy(transferGroupId = UUID.randomUUID().toString(), updatedAtEpochMs = System.currentTimeMillis())
        } else {
            tx.copy(updatedAtEpochMs = System.currentTimeMillis())
        }
        val id = transactionDao.insert(normalized)

        splitDao.deleteForTransaction(id)
        if (splits.isNotEmpty()) {
            splitDao.insertAll(splits.map { it.copy(id = 0, transactionId = id) })
        }

        // Learn merchant category corrections for smart rule suggestions (Section 10)
        if (tx.merchant.isNotBlank() && tx.categoryId != null && previousCategoryId != null && previousCategoryId != tx.categoryId) {
            val normKey = DuplicateDetector.normalizeMerchant(tx.merchant)
            if (normKey.isNotBlank()) {
                val existing = ruleDao.getCorrection(normKey)
                val nextCount = if (existing?.lastCategoryId == tx.categoryId) existing.correctionCount + 1 else 1
                ruleDao.upsertCorrection(
                    MerchantCorrectionEntity(
                        merchantNormalized = normKey,
                        lastCategoryId = tx.categoryId,
                        correctionCount = nextCount,
                        dismissed = false
                    )
                )
            }
        }
        id
    }

    suspend fun deleteTransaction(id: Long): TransactionEntity? = db.withTransaction {
        val existing = transactionDao.getById(id) ?: return@withTransaction null
        val now = System.currentTimeMillis()
        if (!existing.transferGroupId.isNullOrBlank()) {
            transactionDao.getByTransferGroup(existing.transferGroupId).forEach {
                extrasDao.upsertTombstone(SyncTombstoneEntity("TRANSACTION", it.syncUuid, now))
                transactionDao.deleteById(it.id)
            }
        } else {
            extrasDao.upsertTombstone(SyncTombstoneEntity("TRANSACTION", existing.syncUuid, now))
            transactionDao.deleteById(id)
        }
        existing
    }

    suspend fun duplicateTransaction(tx: TransactionEntity): Long = saveTransaction(
        tx.copy(
            id = 0,
            syncUuid = newSyncUuid(),
            timestampEpochMs = System.currentTimeMillis(),
            isAutoCaptured = false,
            externalReference = null,
            transferGroupId = if (tx.type == TransactionType.TRANSFER) UUID.randomUUID().toString() else null,
            createdAtEpochMs = System.currentTimeMillis(),
            updatedAtEpochMs = System.currentTimeMillis()
        )
    )

    suspend fun bulkDeleteTransactions(ids: List<Long>) = db.withTransaction {
        val now = System.currentTimeMillis()
        ids.forEach { id ->
            transactionDao.getById(id)?.let {
                extrasDao.upsertTombstone(SyncTombstoneEntity("TRANSACTION", it.syncUuid, now))
            }
        }
        transactionDao.deleteByIds(ids)
    }

    suspend fun bulkUpdateCategory(ids: List<Long>, categoryId: Long?) {
        transactionDao.bulkUpdateCategory(ids, categoryId)
    }

    suspend fun bulkUpdateAccount(ids: List<Long>, accountId: Long) {
        transactionDao.bulkUpdateAccount(ids, accountId)
    }

    suspend fun getSplitsForTransaction(txId: Long): List<TransactionSplitEntity> =
        splitDao.getForTransaction(txId)

    /**
     * Reconciles an account to a real bank balance by creating an explicit ADJUSTMENT entry.
     */
    suspend fun reconcileAccount(accountId: Long, targetBalanceMinor: Long, note: String = "Balance reconciliation"): Long? =
        db.withTransaction {
            val all = getAllAccountsWithBalancesSync()
            val current = all.firstOrNull { it.account.id == accountId } ?: return@withTransaction null
            val diff = targetBalanceMinor - current.currentBalanceMinor
            if (diff == 0L) return@withTransaction null
            transactionDao.insert(
                TransactionEntity(
                    type = TransactionType.ADJUSTMENT,
                    amountMinor = diff,
                    currencyCode = current.account.currencyCode,
                    accountId = accountId,
                    merchant = "Balance adjustment",
                    notes = note,
                    paymentMethod = PaymentMethod.OTHER,
                    timestampEpochMs = System.currentTimeMillis()
                )
            )
        }

    suspend fun saveAccount(account: AccountEntity): Long = accountDao.insert(account.copy(updatedAtEpochMs = System.currentTimeMillis()))
    suspend fun deleteAccount(account: AccountEntity) = db.withTransaction {
        extrasDao.upsertTombstone(SyncTombstoneEntity("ACCOUNT", account.syncUuid, System.currentTimeMillis()))
        accountDao.delete(account)
    }

    suspend fun saveCategory(category: CategoryEntity): Long = categoryDao.insert(category.copy(updatedAtEpochMs = System.currentTimeMillis()))
    suspend fun deleteCategory(category: CategoryEntity) = db.withTransaction {
        val sqldb = db.openHelper.writableDatabase
        sqldb.execSQL("UPDATE transactions SET categoryId = NULL WHERE categoryId = ?", arrayOf(category.id))
        sqldb.execSQL("UPDATE budgets SET categoryId = NULL WHERE categoryId = ?", arrayOf(category.id))
        sqldb.execSQL("UPDATE recurring_rules SET categoryId = NULL WHERE categoryId = ?", arrayOf(category.id))
        sqldb.execSQL("UPDATE transaction_templates SET categoryId = NULL WHERE categoryId = ?", arrayOf(category.id))
        sqldb.execSQL("UPDATE captured_notifications SET suggestedCategoryId = NULL WHERE suggestedCategoryId = ?", arrayOf(category.id))
        sqldb.execSQL("DELETE FROM categorisation_rules WHERE categoryId = ?", arrayOf(category.id))
        extrasDao.upsertTombstone(SyncTombstoneEntity("CATEGORY", category.syncUuid, System.currentTimeMillis()))
        categoryDao.delete(category)
    }

    suspend fun saveBudget(budget: BudgetEntity): Long = budgetDao.insert(budget.copy(updatedAtEpochMs = System.currentTimeMillis()))
    suspend fun deleteBudget(budget: BudgetEntity) = db.withTransaction {
        extrasDao.upsertTombstone(SyncTombstoneEntity("BUDGET", budget.syncUuid, System.currentTimeMillis()))
        budgetDao.delete(budget)
    }

    suspend fun saveGoal(goal: SavingsGoalEntity): Long = goalDao.insert(goal.copy(updatedAtEpochMs = System.currentTimeMillis()))
    suspend fun deleteGoal(goal: SavingsGoalEntity) = db.withTransaction {
        extrasDao.upsertTombstone(SyncTombstoneEntity("GOAL", goal.syncUuid, System.currentTimeMillis()))
        goalDao.delete(goal)
    }

    /**
     * Contributes to or withdraws from a savings goal.
     * If linked to a source account and a destination savings account, records a TRANSFER so
     * moving money into savings never inflates expenses!
     */
    suspend fun recordGoalContribution(
        goalId: Long,
        amountMinor: Long,
        isWithdrawal: Boolean,
        sourceAccountId: Long? = null,
        note: String = ""
    ) = db.withTransaction {
        val goal = goalDao.getById(goalId) ?: return@withTransaction
        val nextSaved = if (isWithdrawal) {
            (goal.currentAmountMinor - amountMinor).coerceAtLeast(0L)
        } else {
            goal.currentAmountMinor + amountMinor
        }
        val completed = nextSaved >= goal.targetAmountMinor && goal.targetAmountMinor > 0L

        var txId: Long? = null
        if (sourceAccountId != null && goal.linkedAccountId != null && sourceAccountId != goal.linkedAccountId) {
            txId = transactionDao.insert(
                TransactionEntity(
                    type = TransactionType.TRANSFER,
                    amountMinor = amountMinor,
                    currencyCode = goal.currencyCode,
                    accountId = if (isWithdrawal) goal.linkedAccountId else sourceAccountId,
                    targetAccountId = if (isWithdrawal) sourceAccountId else goal.linkedAccountId,
                    targetAmountMinor = amountMinor,
                    targetCurrencyCode = goal.currencyCode,
                    transferGroupId = UUID.randomUUID().toString(),
                    merchant = goal.name,
                    notes = note.ifBlank { if (isWithdrawal) "Savings goal withdrawal" else "Savings goal contribution" },
                    paymentMethod = PaymentMethod.BANK_TRANSFER,
                    timestampEpochMs = System.currentTimeMillis()
                )
            )
        }

        goalDao.update(goal.copy(currentAmountMinor = nextSaved, isCompleted = completed))
        goalDao.insertContribution(
            GoalContributionEntity(
                goalId = goalId,
                amountMinor = amountMinor,
                isWithdrawal = isWithdrawal,
                accountId = sourceAccountId,
                transactionId = txId,
                note = note
            )
        )
    }

    suspend fun saveRecurringRule(rule: RecurringRuleEntity, previousAmountMinor: Long? = null, priceChangeNote: String = ""): Long =
        db.withTransaction {
            val id = recurringDao.insert(rule.copy(updatedAtEpochMs = System.currentTimeMillis()))
            if (previousAmountMinor != null && previousAmountMinor != rule.amountMinor && rule.id != 0L) {
                recurringDao.insertPriceHistory(
                    RecurringPriceHistoryEntity(
                        ruleId = id,
                        oldAmountMinor = previousAmountMinor,
                        newAmountMinor = rule.amountMinor,
                        note = priceChangeNote
                    )
                )
            }
            id
        }

    suspend fun deleteRecurringRule(rule: RecurringRuleEntity) = db.withTransaction {
        extrasDao.upsertTombstone(SyncTombstoneEntity("RECURRING", rule.syncUuid, System.currentTimeMillis()))
        recurringDao.delete(rule)
    }

    suspend fun skipNextRecurringOccurrence(rule: RecurringRuleEntity) {
        val next = BalanceAndBudgetEngine.nextDueDate(
            LocalDate.ofEpochDay(rule.nextDueEpochDay),
            rule.frequency,
            rule.intervalCount
        )
        recurringDao.update(rule.copy(nextDueEpochDay = next.toEpochDay()))
    }

    /**
     * Catches up all due recurring rules up to [today], checking for notification-captured duplicates
     * before posting so the same payment is never recorded twice (Section 15).
     */
    suspend fun processDueRecurringRules(today: LocalDate = LocalDate.now(), zoneId: ZoneId = ZoneId.systemDefault()): Int =
        db.withTransaction {
            val dueRules = recurringDao.getDueRules(today.toEpochDay())
            var posted = 0
            for (rule in dueRules) {
                var cursor = LocalDate.ofEpochDay(rule.nextDueEpochDay)
                var guard = 0
                while (!cursor.isAfter(today) && guard < 36) {
                    guard++
                    if (rule.endEpochDay != null && cursor.toEpochDay() > rule.endEpochDay) {
                        recurringDao.update(rule.copy(isPaused = true))
                        break
                    }
                    if (rule.autoPost) {
                        val dayStartMs = cursor.atStartOfDay(zoneId).toInstant().toEpochMilli()
                        val dayEndMs = cursor.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
                        val windowStart = cursor.minusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                        val windowEnd = cursor.plusDays(2).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L

                        val existingRulePost = transactionDao.findRecurringMatchInWindow(rule.id, dayStartMs, dayEndMs)
                        val potentialNotifMatch = transactionDao.findPotentialDuplicates(
                            rule.amountMinor, rule.currencyCode, windowStart, windowEnd
                        ).firstOrNull { tx ->
                            tx.isAutoCaptured && tx.type == rule.type &&
                                (DuplicateDetector.merchantsSimilar(
                                    DuplicateDetector.normalizeMerchant(tx.merchant),
                                    DuplicateDetector.normalizeMerchant(rule.merchant.ifBlank { rule.title })
                                ) || tx.accountId == rule.accountId)
                        }

                        if (existingRulePost == null && potentialNotifMatch == null) {
                            transactionDao.insert(
                                TransactionEntity(
                                    type = rule.type,
                                    amountMinor = rule.amountMinor,
                                    currencyCode = rule.currencyCode,
                                    accountId = rule.accountId,
                                    targetAccountId = rule.targetAccountId,
                                    targetAmountMinor = if (rule.type == TransactionType.TRANSFER) rule.amountMinor else null,
                                    categoryId = rule.categoryId,
                                    merchant = rule.merchant.ifBlank { rule.title },
                                    notes = rule.notes.ifBlank { "Scheduled recurring" },
                                    paymentMethod = rule.paymentMethod,
                                    timestampEpochMs = cursor.atTime(9, 0).atZone(zoneId).toInstant().toEpochMilli(),
                                    recurringRuleId = rule.id
                                )
                            )
                            posted++
                        }
                    }
                    cursor = BalanceAndBudgetEngine.nextDueDate(cursor, rule.frequency, rule.intervalCount)
                }
                recurringDao.update(rule.copy(nextDueEpochDay = cursor.toEpochDay()))
            }
            posted
        }

    suspend fun saveCategorisationRule(rule: CategorisationRuleEntity): Long = ruleDao.insert(rule.copy(updatedAtEpochMs = System.currentTimeMillis()))
    suspend fun deleteCategorisationRule(rule: CategorisationRuleEntity) = db.withTransaction {
        extrasDao.upsertTombstone(SyncTombstoneEntity("RULE", rule.syncUuid, System.currentTimeMillis()))
        ruleDao.delete(rule)
    }
    suspend fun dismissRuleSuggestion(merchantNormalized: String) {
        val current = ruleDao.getCorrection(merchantNormalized) ?: return
        ruleDao.upsertCorrection(current.copy(dismissed = true))
    }

    suspend fun suggestCategoryFor(
        merchant: String,
        notes: String = "",
        amountMinor: Long,
        type: TransactionType,
        accountId: Long? = null,
        sourcePackage: String? = null
    ): Long? {
        val rules = ruleDao.getEnabledSync()
        return CategorisationEngine.matchCategoryId(merchant, notes, amountMinor, type, accountId, sourcePackage, rules)
    }

    suspend fun saveTemplate(template: TransactionTemplateEntity): Long = extrasDao.insertTemplate(template)
    suspend fun deleteTemplate(template: TransactionTemplateEntity) = extrasDao.deleteTemplate(template)

    suspend fun saveDebt(debt: DebtEntryEntity): Long = extrasDao.insertDebt(debt.copy(updatedAtEpochMs = System.currentTimeMillis()))
    suspend fun deleteDebt(debt: DebtEntryEntity) = db.withTransaction {
        extrasDao.upsertTombstone(SyncTombstoneEntity("DEBT", debt.syncUuid, System.currentTimeMillis()))
        extrasDao.deleteDebt(debt)
    }

    /**
     * Atomically commits a verified CSV import preview, creating missing accounts/categories,
     * preserving existing opening balances, and recording an ImportBatchEntity for one-tap Undo!
     */
    suspend fun commitCsvImport(
        fileName: String,
        preview: CsvImportPreview,
        accountMappingOverrides: Map<String, Long> = emptyMap(),
        newAccountOpeningBalances: Map<String, Long> = emptyMap(),
        skipDuplicates: Boolean = true,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Pair<Long, Int> = db.withTransaction {
        val validRows = preview.rows.filter { it.isValid && (!skipDuplicates || !it.isDuplicate) }
        if (validRows.isEmpty()) return@withTransaction (0L to 0)

        val accountMap = accountDao.getAllAccountsSync()
            .associate { it.name.trim().lowercase() to it.id }
            .toMutableMap()

        // Apply user-chosen account remappings
        accountMappingOverrides.forEach { (csvName, targetId) ->
            accountMap[csvName.trim().lowercase()] = targetId
        }

        // Create missing accounts (preserving any user-specified opening balance)
        for (missingName in preview.missingAccounts) {
            val key = missingName.trim().lowercase()
            if (!accountMap.containsKey(key)) {
                val opening = newAccountOpeningBalances[missingName] ?: 0L
                val id = accountDao.insert(
                    AccountEntity(
                        name = missingName.trim(),
                        type = AccountType.BANK,
                        currencyCode = validRows.firstOrNull { it.accountName.equals(missingName, true) }?.currencyCode ?: "EUR",
                        openingBalanceMinor = opening
                    )
                )
                accountMap[key] = id
            }
        }

        val categoryMap = categoryDao.getAllSync()
            .associate { "${it.name.trim().lowercase()}|${it.type.name}" to it.id }
            .toMutableMap()

        for ((catName, catType) in preview.missingCategories) {
            val key = "${catName.trim().lowercase()}|${catType.name}"
            if (!categoryMap.containsKey(key)) {
                val id = categoryDao.insert(
                    CategoryEntity(
                        name = catName.trim(),
                        type = catType,
                        iconKey = "category",
                        colorHex = if (catType == TransactionType.INCOME) 0xFF68E5A1 else 0xFFBCA7FF
                    )
                )
                categoryMap[key] = id
            }
        }

        val batchId = extrasDao.insertImportBatch(
            ImportBatchEntity(
                sourceFormat = preview.detectedFormat,
                fileName = fileName,
                importedCount = validRows.size
            )
        )

        val fallbackAccId = accountMap.values.first()
        val entities = validRows.map { row ->
            val accId = accountMap[row.accountName.trim().lowercase()] ?: fallbackAccId
            val catType = if (row.type == TransactionType.INCOME) TransactionType.INCOME else TransactionType.EXPENSE
            val catId = row.categoryName.takeIf { it.isNotBlank() }?.let {
                categoryMap["${it.trim().lowercase()}|${catType.name}"]
            }
            val epochMs = LocalDateTime.of(row.date!!, row.time).atZone(zoneId).toInstant().toEpochMilli()
            TransactionEntity(
                type = row.type,
                amountMinor = row.amountMinor,
                currencyCode = row.currencyCode,
                accountId = accId,
                categoryId = catId,
                merchant = row.merchant,
                notes = row.notes,
                paymentMethod = row.paymentMethod,
                timestampEpochMs = epochMs,
                tagsCsv = row.tagsCsv,
                importBatchId = batchId
            )
        }
        transactionDao.insertAll(entities)
        batchId to entities.size
    }

    suspend fun undoImportBatch(batchId: Long) = db.withTransaction {
        transactionDao.deleteByImportBatch(batchId)
        extrasDao.markBatchUndone(batchId)
    }
}
