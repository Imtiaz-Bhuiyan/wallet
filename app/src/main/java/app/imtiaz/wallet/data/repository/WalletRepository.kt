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

data class TransactionCreateUndoToken(
    val transactionId: Long,
    val createdRecurringRuleId: Long? = null,
    val createdTemplateId: Long? = null
)

data class DeletedTransactionSnapshot(
    val transaction: TransactionEntity,
    val splits: List<TransactionSplitEntity>,
    val linkedCaptures: List<CapturedNotificationEntity>
)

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
    fun observeAllSplits(): Flow<List<TransactionSplitEntity>> = splitDao.observeAll()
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
            clauses += "(categoryId = ? OR EXISTS (SELECT 1 FROM transaction_splits s WHERE s.transactionId = transactions.id AND s.categoryId = ?))"
            args += it; args += it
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
        val accountsById = accountDao.getAllAccountsSync().associateBy { it.id }
        val categoriesById = categoryDao.getAllSync().associateBy { it.id }
        val validated = when (val res = AccountingEngine.validateTransaction(tx, splits, accountsById, categoriesById)) {
            is TransactionValidationResult.Valid -> res
            is TransactionValidationResult.Invalid -> throw IllegalArgumentException(res.message)
        }

        val baseTx = validated.normalizedTx
        val normalized = if (baseTx.type == TransactionType.TRANSFER && baseTx.transferGroupId == null) {
            baseTx.copy(transferGroupId = UUID.randomUUID().toString(), updatedAtEpochMs = System.currentTimeMillis())
        } else {
            baseTx.copy(updatedAtEpochMs = System.currentTimeMillis())
        }
        val id = transactionDao.insert(normalized)

        splitDao.deleteForTransaction(id)
        if (validated.normalizedSplits.isNotEmpty()) {
            splitDao.insertAll(validated.normalizedSplits.map { it.copy(id = 0, transactionId = id) })
        }

        // Learn merchant category corrections for smart rule suggestions (Section 10)
        if (normalized.merchant.isNotBlank() && normalized.categoryId != null && previousCategoryId != null && previousCategoryId != normalized.categoryId) {
            val normKey = DuplicateDetector.normalizeMerchant(normalized.merchant)
            if (normKey.isNotBlank()) {
                val existing = ruleDao.getCorrection(normKey)
                val nextCount = if (existing?.lastCategoryId == normalized.categoryId) existing.correctionCount + 1 else 1
                ruleDao.upsertCorrection(
                    MerchantCorrectionEntity(
                        merchantNormalized = normKey,
                        lastCategoryId = normalized.categoryId,
                        correctionCount = nextCount,
                        dismissed = false
                    )
                )
            }
        }
        id
    }

    /**
     * Atomically creates a transaction along with an optional new recurring rule and/or template,
     * returning a precise undo token so undoing removes ONLY the newly created records.
     */
    suspend fun createTransactionWithExtras(
        tx: TransactionEntity,
        splits: List<TransactionSplitEntity> = emptyList(),
        repeatFrequency: RecurrenceFrequency? = null,
        saveAsTemplate: Boolean = false,
        previousCategoryId: Long? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): TransactionCreateUndoToken = db.withTransaction {
        val txId = saveTransaction(tx, splits, previousCategoryId)
        val savedTx = transactionDao.getById(txId)!!

        val ruleId = if (repeatFrequency != null) {
            val baseDate = Instant.ofEpochMilli(savedTx.timestampEpochMs).atZone(zoneId).toLocalDate()
            val next = BalanceAndBudgetEngine.nextDueDate(baseDate, repeatFrequency, 1)
            recurringDao.insert(
                RecurringRuleEntity(
                    title = savedTx.merchant.ifBlank { "Recurring ${savedTx.type.name.lowercase()}" },
                    type = savedTx.type,
                    amountMinor = savedTx.amountMinor,
                    currencyCode = savedTx.currencyCode,
                    accountId = savedTx.accountId,
                    targetAccountId = savedTx.targetAccountId,
                    categoryId = savedTx.categoryId,
                    paymentMethod = savedTx.paymentMethod,
                    merchant = savedTx.merchant,
                    notes = savedTx.notes,
                    frequency = repeatFrequency,
                    nextDueEpochDay = next.toEpochDay(),
                    autoPost = true
                )
            )
        } else null

        val templateId = if (saveAsTemplate) {
            extrasDao.insertTemplate(
                TransactionTemplateEntity(
                    name = savedTx.merchant.ifBlank { "Quick Template" },
                    type = savedTx.type,
                    amountMinor = savedTx.amountMinor,
                    currencyCode = savedTx.currencyCode,
                    accountId = savedTx.accountId,
                    categoryId = savedTx.categoryId,
                    merchant = savedTx.merchant,
                    paymentMethod = savedTx.paymentMethod,
                    notes = savedTx.notes,
                    tagsCsv = savedTx.tagsCsv
                )
            )
        } else null

        TransactionCreateUndoToken(
            transactionId = txId,
            createdRecurringRuleId = ruleId,
            createdTemplateId = templateId
        )
    }

    /**
     * Reverses a complete creation action atomically — removes only the newly created transaction,
     * recurring rule, and template without disturbing any previously existing records.
     */
    suspend fun undoCreatedTransaction(token: TransactionCreateUndoToken) = db.withTransaction {
        val now = System.currentTimeMillis()
        transactionDao.getById(token.transactionId)?.let { tx ->
            extrasDao.upsertTombstone(SyncTombstoneEntity("TRANSACTION", tx.syncUuid, now))
            splitDao.deleteForTransaction(tx.id)
            transactionDao.deleteById(tx.id)
        }
        token.createdRecurringRuleId?.let { ruleId ->
            recurringDao.getById(ruleId)?.let { rule ->
                extrasDao.upsertTombstone(SyncTombstoneEntity("RECURRING", rule.syncUuid, now))
                recurringDao.deleteById(ruleId)
            }
        }
        token.createdTemplateId?.let { tplId ->
            extrasDao.deleteTemplateById(tplId)
        }
    }

    suspend fun deleteTransactionWithSnapshot(id: Long): DeletedTransactionSnapshot? = db.withTransaction {
        val existing = transactionDao.getById(id) ?: return@withTransaction null
        val splits = splitDao.getForTransaction(id)
        val linkedCaptures = db.autoCaptureDao().findByLinkedTransactionId(id)
        val now = System.currentTimeMillis()

        if (!existing.transferGroupId.isNullOrBlank()) {
            transactionDao.getByTransferGroup(existing.transferGroupId).forEach {
                extrasDao.upsertTombstone(SyncTombstoneEntity("TRANSACTION", it.syncUuid, now))
                splitDao.deleteForTransaction(it.id)
                transactionDao.deleteById(it.id)
            }
        } else {
            extrasDao.upsertTombstone(SyncTombstoneEntity("TRANSACTION", existing.syncUuid, now))
            splitDao.deleteForTransaction(id)
            transactionDao.deleteById(id)
        }
        linkedCaptures.forEach { cap ->
            db.autoCaptureDao().updateCaptured(cap.copy(linkedTransactionId = null))
        }
        DeletedTransactionSnapshot(existing, splits, linkedCaptures)
    }

    suspend fun restoreDeletedTransaction(snapshot: DeletedTransactionSnapshot): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val restoredTx = snapshot.transaction.copy(
            id = 0,
            updatedAtEpochMs = maxOf(now, snapshot.transaction.updatedAtEpochMs + 1L)
        )
        extrasDao.deleteTombstone("TRANSACTION", restoredTx.syncUuid)
        val newId = transactionDao.insert(restoredTx)
        if (snapshot.splits.isNotEmpty()) {
            splitDao.insertAll(snapshot.splits.map { it.copy(id = 0, transactionId = newId) })
        }
        snapshot.linkedCaptures.forEach { cap ->
            db.autoCaptureDao().getCapturedById(cap.id)?.let { current ->
                db.autoCaptureDao().updateCaptured(current.copy(linkedTransactionId = newId))
            }
        }
        newId
    }

    suspend fun deleteTransaction(id: Long): TransactionEntity? = deleteTransactionWithSnapshot(id)?.transaction

    suspend fun duplicateTransaction(tx: TransactionEntity): Long = db.withTransaction {
        val existingSplits = splitDao.getForTransaction(tx.id)
        val now = System.currentTimeMillis()
        val copyTx = tx.copy(
            id = 0,
            syncUuid = newSyncUuid(),
            timestampEpochMs = now,
            isAutoCaptured = false,
            sourcePackage = null,
            externalReference = null,
            recurringRuleId = null,
            importBatchId = null,
            transferGroupId = if (tx.type == TransactionType.TRANSFER) UUID.randomUUID().toString() else null,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        saveTransaction(copyTx, existingSplits.map { it.copy(id = 0, transactionId = 0) })
    }

    suspend fun auditLedger(): List<LedgerAuditIssue> {
        return AccountingEngine.auditLedger(
            accounts = accountDao.getAllAccountsSync(),
            categories = categoryDao.getAllSync(),
            transactions = transactionDao.getAllSync(),
            splits = splitDao.getAllSync()
        )
    }

    suspend fun repairBrokenCategoryLink(txId: Long) = db.withTransaction {
        val tx = transactionDao.getById(txId) ?: return@withTransaction
        transactionDao.update(tx.copy(categoryId = null, updatedAtEpochMs = System.currentTimeMillis()))
    }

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

        // Create missing accounts (preserving any user-specified opening balance & currency)
        for (missingName in preview.missingAccounts) {
            val key = missingName.trim().lowercase()
            if (!accountMap.containsKey(key)) {
                val opening = newAccountOpeningBalances[missingName] ?: 0L
                val inferredCurrency = validRows.firstOrNull { it.accountName.equals(missingName, true) }?.currencyCode
                    ?: validRows.firstOrNull { it.targetAccountName.equals(missingName, true) }?.targetCurrencyCode?.takeIf { it.isNotBlank() }
                    ?: "EUR"
                val id = accountDao.insert(
                    AccountEntity(
                        name = missingName.trim(),
                        type = AccountType.BANK,
                        currencyCode = inferredCurrency,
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

        val allAccountsById = accountDao.getAllAccountsSync().associateBy { it.id }
        val allCatsById = categoryDao.getAllSync().associateBy { it.id }

        val batchId = extrasDao.insertImportBatch(
            ImportBatchEntity(
                sourceFormat = preview.detectedFormat,
                fileName = fileName,
                importedCount = validRows.size
            )
        )

        var importedCount = 0
        for (row in validRows) {
            val accId = accountMap[row.accountName.trim().lowercase()]
                ?: throw IllegalArgumentException("Row ${row.rowNumber}: Account '${row.accountName}' is not mapped.")
            val targetAccId = if (row.type == TransactionType.TRANSFER) {
                accountMap[row.targetAccountName.trim().lowercase()]
                    ?: throw IllegalArgumentException("Row ${row.rowNumber}: Transfer destination '${row.targetAccountName}' is not mapped.")
            } else null

            val catType = if (row.type == TransactionType.INCOME) TransactionType.INCOME else TransactionType.EXPENSE
            val catId = row.categoryName.takeIf { it.isNotBlank() && (row.type == TransactionType.EXPENSE || row.type == TransactionType.INCOME) }?.let {
                categoryMap["${it.trim().lowercase()}|${catType.name}"]
            }
            val epochMs = LocalDateTime.of(row.date!!, row.time).atZone(zoneId).toInstant().toEpochMilli()
            val now = System.currentTimeMillis()
            val candidate = TransactionEntity(
                type = row.type,
                amountMinor = row.amountMinor,
                currencyCode = row.currencyCode,
                accountId = accId,
                targetAccountId = targetAccId,
                targetAmountMinor = if (row.type == TransactionType.TRANSFER) row.targetAmountMinor else null,
                targetCurrencyCode = if (row.type == TransactionType.TRANSFER) row.targetCurrencyCode.takeIf { it.isNotBlank() } else null,
                transferFeeMinor = if (row.type == TransactionType.TRANSFER) row.transferFeeMinor else 0L,
                transferGroupId = if (row.type == TransactionType.TRANSFER) UUID.randomUUID().toString() else null,
                categoryId = catId,
                merchant = row.merchant,
                notes = row.notes,
                paymentMethod = row.paymentMethod,
                timestampEpochMs = epochMs,
                tagsCsv = row.tagsCsv,
                externalReference = row.externalReference,
                importBatchId = batchId,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            val rowSplits = row.splits.mapNotNull { sp ->
                val spCatId = categoryMap["${sp.categoryName.trim().lowercase()}|${catType.name}"] ?: return@mapNotNull null
                TransactionSplitEntity(transactionId = 0, categoryId = spCatId, amountMinor = sp.amountMinor, note = sp.note)
            }
            val validated = when (val v = AccountingEngine.validateTransaction(candidate, rowSplits, allAccountsById, allCatsById)) {
                is TransactionValidationResult.Valid -> v
                is TransactionValidationResult.Invalid -> throw IllegalArgumentException("Row ${row.rowNumber}: ${v.message}")
            }
            val txId = transactionDao.insert(validated.normalizedTx)
            if (validated.normalizedSplits.isNotEmpty()) {
                splitDao.insertAll(validated.normalizedSplits.map { it.copy(id = 0, transactionId = txId) })
            }
            importedCount++
        }
        batchId to importedCount
    }

    /**
     * Undoes an imported CSV batch cleanly: deletes unedited rows & their splits, records sync tombstones,
     * and preserves any rows that the user manually edited after import (returning count deleted vs skipped).
     */
    suspend fun undoImportBatchSafely(batchId: Long): Pair<Int, Int> = db.withTransaction {
        val batchTxs = transactionDao.getAllSync().filter { it.importBatchId == batchId }
        val now = System.currentTimeMillis()
        var deleted = 0
        var skippedEdited = 0
        for (tx in batchTxs) {
            if (tx.updatedAtEpochMs > tx.createdAtEpochMs + 1000L) {
                // User edited this imported row later -> preserve it and detach batch link
                transactionDao.update(tx.copy(importBatchId = null))
                skippedEdited++
            } else {
                extrasDao.upsertTombstone(SyncTombstoneEntity("TRANSACTION", tx.syncUuid, now))
                splitDao.deleteForTransaction(tx.id)
                transactionDao.deleteById(tx.id)
                deleted++
            }
        }
        extrasDao.markBatchUndone(batchId)
        deleted to skippedEdited
    }

    suspend fun undoImportBatch(batchId: Long) {
        undoImportBatchSafely(batchId)
    }
}
