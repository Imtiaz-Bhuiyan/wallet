package app.imtiaz.wallet.feature

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import app.imtiaz.wallet.BuildConfig
import app.imtiaz.wallet.WalletApplication
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.data.repository.DriveAuthOutcome
import app.imtiaz.wallet.data.repository.RestoreMode
import app.imtiaz.wallet.data.repository.TransactionFilter
import app.imtiaz.wallet.domain.*
import app.imtiaz.wallet.feature.home.HomeDashboardUiState
import app.imtiaz.wallet.feature.updates.AppUpdatesUiState
import app.imtiaz.wallet.service.WalletNotifications
import app.imtiaz.wallet.service.WalletWorkScheduler
import app.imtiaz.wallet.widget.WalletWidgetRefresher
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class SnackbarUndoAction(
    val message: String,
    val undoLabel: String? = null,
    val onUndo: (suspend () -> Unit)? = null
)

data class CloudSyncUiState(
    val syncing: Boolean = false,
    val pendingConsentIntent: android.app.PendingIntent? = null,
    val pendingAction: String = "sync",
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class WalletAppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WalletApplication
    private val container = app.container
    val walletRepo = container.walletRepository
    val captureRepo = container.captureRepository
    val backupRepo = container.backupRepository
    val updateRepo = container.updateRepository
    val prefsRepo = container.preferencesRepository
    val rateRepo = container.exchangeRateRepository
    val cloudSyncRepo = container.cloudSyncRepository

    val prefs: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val activeAccounts: StateFlow<List<AccountWithBalance>> = walletRepo.observeActiveAccountsWithBalances()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allAccounts: StateFlow<List<AccountWithBalance>> = walletRepo.observeAllAccountsWithBalances()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val categories: StateFlow<List<CategoryEntity>> = walletRepo.observeAllCategories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentTransactions: StateFlow<List<TransactionEntity>> = walletRepo.observeRecentTransactions(80)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _currentDate = MutableStateFlow(LocalDate.now())
    val currentDate: StateFlow<LocalDate> = _currentDate.asStateFlow()

    fun refreshCurrentDate() {
        val now = LocalDate.now()
        if (_currentDate.value != now) {
            _currentDate.value = now
        }
    }

    val allSplitsByTxId: StateFlow<Map<Long, List<TransactionSplitEntity>>> = walletRepo.observeAllSplits()
        .map { list -> list.groupBy { it.transactionId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val analyticsTransactions: StateFlow<List<TransactionEntity>> = _currentDate
        .flatMapLatest { today ->
            val twoYearsStartMs = today.minusYears(2).minusDays(7)
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            walletRepo.observeTransactionsInRange(twoYearsStartMs, Long.MAX_VALUE / 2)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentMerchants: StateFlow<List<String>> = walletRepo.observeRecentMerchants()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val budgets: StateFlow<List<BudgetEntity>> = walletRepo.observeBudgets()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val budgetStatuses: StateFlow<List<BudgetStatus>> = combine(
        budgets,
        analyticsTransactions,
        allSplitsByTxId,
        prefs,
        _currentDate
    ) { bList, txs, splitsMap, p, today ->
        bList.filter { it.isActive }.map { b ->
            BalanceAndBudgetEngine.evaluateBudget(
                budget = b,
                transactions = txs,
                today = today,
                weekStartsMonday = p.weekStartsMonday,
                financialMonthStartDay = p.financialMonthStartDay,
                splitsByTxId = splitsMap
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val goals: StateFlow<List<SavingsGoalEntity>> = walletRepo.observeGoals()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val goalProgressList: StateFlow<List<GoalProgress>> = combine(goals, _currentDate) { list, today ->
        list.map { g -> BalanceAndBudgetEngine.evaluateGoal(g, emptyList(), today) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recurringRules: StateFlow<List<RecurringRuleEntity>> = walletRepo.observeRecurringRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val categorisationRules: StateFlow<List<CategorisationRuleEntity>> = walletRepo.observeCategorisationRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val ruleSuggestions: StateFlow<List<MerchantCorrectionEntity>> = walletRepo.observeRuleSuggestions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bankApps: StateFlow<List<BankAppConfigEntity>> = captureRepo.observeBankApps()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val capturedNotifications: StateFlow<List<CapturedNotificationEntity>> = captureRepo.observeCaptured()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val pendingCapturesCount: StateFlow<Int> = captureRepo.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    // Session-only snooze for in-app capture confirmation pop-up ("Later") — never persisted to DB
    private val _sessionSnoozedCaptureIds = MutableStateFlow<Set<Long>>(emptySet())
    val sessionSnoozedCaptureIds: StateFlow<Set<Long>> = _sessionSnoozedCaptureIds.asStateFlow()

    fun snoozeCaptureForSession(captureId: Long) {
        _sessionSnoozedCaptureIds.value = _sessionSnoozedCaptureIds.value + captureId
    }

    fun resetSessionCaptureSnooze() {
        if (_sessionSnoozedCaptureIds.value.isNotEmpty()) {
            _sessionSnoozedCaptureIds.value = emptySet()
        }
    }

    // Dedicated Monthly Expenses screen state (indexed range query — supports navigating any historical month)
    private val _expensesMonthOffset = MutableStateFlow(0)
    val expensesMonthOffset: StateFlow<Int> = _expensesMonthOffset.asStateFlow()

    fun setExpensesMonthOffset(offset: Int) {
        _expensesMonthOffset.value = offset
    }

    val expensesMonthBounds: StateFlow<Pair<LocalDate, LocalDate>> = combine(
        _currentDate,
        prefs,
        _expensesMonthOffset
    ) { today, p, offset ->
        ExpensesMonthEngine.financialMonthBounds(today, p.financialMonthStartDay, offset)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        ExpensesMonthEngine.financialMonthBounds(LocalDate.now(), 1, 0)
    )

    val expensesMonthTransactions: StateFlow<List<TransactionEntity>> = expensesMonthBounds
        .flatMapLatest { (start, end) ->
            val (startMs, endExclMs) = BalanceAndBudgetEngine.halfOpenRangeEpochMs(start, end, ZoneId.systemDefault())
            walletRepo.observeTransactionsInRange(startMs, (endExclMs - 1L).coerceAtLeast(startMs))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val templates: StateFlow<List<TransactionTemplateEntity>> = walletRepo.observeTemplates()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val debts: StateFlow<List<DebtEntryEntity>> = walletRepo.observeDebts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val reimbursables: StateFlow<List<TransactionEntity>> = walletRepo.observeReimbursables()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val importBatches: StateFlow<List<ImportBatchEntity>> = walletRepo.observeImportBatches()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val backups: StateFlow<List<BackupRecordEntity>> = backupRepo.observeBackups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val exchangeRates: StateFlow<List<ExchangeRateEntity>> = walletRepo.observeExchangeRates()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Activity paging filter
    private val _activityFilter = MutableStateFlow(TransactionFilter())
    val activityFilter: StateFlow<TransactionFilter> = _activityFilter.asStateFlow()

    val pagedTransactions: Flow<PagingData<TransactionEntity>> = _activityFilter
        .flatMapLatest { walletRepo.pagingTransactions(it) }
        .cachedIn(viewModelScope)

    fun updateActivityFilter(filter: TransactionFilter) {
        _activityFilter.value = filter
    }

    private data class HomeCoreInputs(
        val prefs: UserPreferences,
        val accounts: List<AccountWithBalance>,
        val categories: List<CategoryEntity>,
        val transactions: List<TransactionEntity>,
        val splitsByTxId: Map<Long, List<TransactionSplitEntity>>
    )

    private data class HomeAuxInputs(
        val budgetStatuses: List<BudgetStatus>,
        val recurringRules: List<RecurringRuleEntity>,
        val pendingCaptures: Int,
        val exchangeRates: List<ExchangeRateEntity>,
        val today: LocalDate
    )

    private val homeCoreInputs: Flow<HomeCoreInputs> = combine(
        prefs,
        activeAccounts,
        categories,
        analyticsTransactions,
        allSplitsByTxId,
        ::HomeCoreInputs
    )

    private val homeAuxInputs: Flow<HomeAuxInputs> = combine(
        budgetStatuses,
        recurringRules,
        pendingCapturesCount,
        exchangeRates,
        _currentDate,
        ::HomeAuxInputs
    )

    // Home Dashboard derived state — strictly typed, zero unchecked casts
    val homeState: StateFlow<HomeDashboardUiState> = combine(homeCoreInputs, homeAuxInputs) { core, aux ->
        val p = core.prefs
        val accs = core.accounts
        val cats = core.categories
        val txs = core.transactions
        val splitsMap = core.splitsByTxId
        val bStatuses = aux.budgetStatuses
        val recRules = aux.recurringRules
        val today = aux.today

        val zone = ZoneId.systemDefault()
        val (monthStart, monthEnd) = BalanceAndBudgetEngine.periodBounds(
            BudgetPeriod.MONTHLY,
            today,
            p.weekStartsMonday,
            p.financialMonthStartDay
        )
        val (monthStartMs, monthEndExclMs) = BalanceAndBudgetEngine.halfOpenRangeEpochMs(monthStart, monthEnd, zone)
        val (todayStartMs, todayEndExclMs) = BalanceAndBudgetEngine.halfOpenRangeEpochMs(today, today, zone)
        val cur = p.defaultCurrency

        val monthTxs = txs.filter { tx ->
            tx.currencyCode.equals(cur, true) &&
                tx.timestampEpochMs >= monthStartMs &&
                tx.timestampEpochMs < monthEndExclMs
        }
        val todayExp = monthTxs
            .filter { it.timestampEpochMs in todayStartMs until todayEndExclMs }
            .sumOf { AccountingEngine.spendingForTransaction(it) }
        val monthInc = monthTxs.sumOf { AccountingEngine.incomeForTransaction(it) }
        val monthExp = monthTxs.sumOf { AccountingEngine.spendingForTransaction(it) }

        val primaryBudget = BalanceAndBudgetEngine.selectPrimaryBudget(
            statuses = bStatuses,
            primaryBudgetId = p.primaryBudgetId,
            accountId = p.defaultAccountId,
            currencyCode = cur
        )

        val slides = BalanceAndBudgetEngine.buildHomeSlideMetrics(
            accounts = accs,
            transactions = txs,
            defaultCurrency = cur,
            today = today,
            zoneId = zone,
            weekStartsMonday = p.weekStartsMonday,
            financialMonthStartDay = p.financialMonthStartDay
        )

        val groupedBalances = BalanceAndBudgetEngine.groupIncludedBalancesByCurrency(accs)
        val convertedAggregate = if (groupedBalances.size > 1) {
            BalanceAndBudgetEngine.convertGroupedBalances(
                groups = groupedBalances,
                targetCurrency = cur,
                rates = aux.exchangeRates
            )
        } else null

        val accountsById = accs.associate { it.account.id to it.account }
        val upcoming = BalanceAndBudgetEngine.upcomingBills(
            rules = recRules,
            transactions = txs,
            accountsById = accountsById,
            today = today,
            zoneId = zone,
            horizonDays = 14L
        )

        val insights = InsightsEngine.generate(
            transactions = txs,
            categories = cats,
            budgets = bStatuses,
            recurringRules = recRules,
            currencyCode = cur,
            moneyConfig = p.moneyFormatConfig(respectPrivacy = true),
            today = today,
            weekStartsMonday = p.weekStartsMonday,
            zoneId = zone,
            splitsByTxId = splitsMap,
            primaryBudgetId = p.primaryBudgetId
        )

        val allSlide = slides.firstOrNull()
        HomeDashboardUiState(
            prefs = p,
            accounts = accs,
            slides = slides,
            groupedBalances = groupedBalances,
            convertedAggregate = convertedAggregate,
            categoriesById = cats.associateBy { it.id },
            splitsByTxId = splitsMap,
            recentTransactions = txs.take(20),
            todayExpenseMinor = todayExp,
            monthIncomeMinor = monthInc,
            monthExpenseMinor = monthExp,
            monthNetMinor = monthInc - monthExp,
            primaryBudget = primaryBudget,
            allBudgets = bStatuses,
            remainingBudgetMinor = primaryBudget?.remainingMinor,
            dailyAllowanceMinor = primaryBudget?.dailyAllowanceMinor,
            balanceTrendPoints = allSlide?.balanceHistoryPoints.orEmpty(),
            insights = insights,
            upcomingBills = upcoming,
            pendingCapturesCount = aux.pendingCaptures
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeDashboardUiState())

    // Ledger health audit state
    private val _ledgerAuditIssues = MutableStateFlow<List<LedgerAuditIssue>>(emptyList())
    val ledgerAuditIssues: StateFlow<List<LedgerAuditIssue>> = _ledgerAuditIssues.asStateFlow()

    fun refreshLedgerAudit() = viewModelScope.launch {
        _ledgerAuditIssues.value = walletRepo.auditLedger()
    }

    fun repairBrokenCategoryLink(txId: Long) = viewModelScope.launch {
        walletRepo.repairBrokenCategoryLink(txId)
        _ledgerAuditIssues.value = walletRepo.auditLedger()
        notifyWidgets()
        _snackbarEvents.emit(SnackbarUndoAction("Cleared broken category reference"))
    }

    fun resetDashboardLayout() = viewModelScope.launch {
        prefsRepo.resetDashboardLayout()
        _snackbarEvents.emit(SnackbarUndoAction("Dashboard layout reset to default"))
    }

    fun setPrimaryBudgetId(budgetId: Long?) = viewModelScope.launch {
        prefsRepo.setPrimaryBudgetId(budgetId)
        notifyWidgets()
    }

    fun setPixelMascotEnabled(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setPixelMascotEnabled(enabled)
    }

    // Updates state
    private val _updatesState = MutableStateFlow(AppUpdatesUiState())
    val updatesState: StateFlow<AppUpdatesUiState> = _updatesState.asStateFlow()

    // Cloud Sync state
    private val _cloudSyncState = MutableStateFlow(CloudSyncUiState())
    val cloudSyncState: StateFlow<CloudSyncUiState> = _cloudSyncState.asStateFlow()

    // Snackbar / Undo events
    private val _snackbarEvents = MutableSharedFlow<SnackbarUndoAction>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<SnackbarUndoAction> = _snackbarEvents.asSharedFlow()

    // Install APK intent event
    private val _installIntentEvents = MutableSharedFlow<android.content.Intent>(extraBufferCapacity = 2)
    val installIntentEvents: SharedFlow<android.content.Intent> = _installIntentEvents.asSharedFlow()

    // What's New dialog after upgrade
    private val _showWhatsNew = MutableStateFlow(false)
    val showWhatsNew: StateFlow<Boolean> = _showWhatsNew.asStateFlow()

    init {
        viewModelScope.launch {
            val p = prefsRepo.current()
            if (p.lastSeenVersionCode in 1 until BuildConfig.VERSION_CODE) {
                _showWhatsNew.value = true
            }
            if (p.lastSeenVersionCode != BuildConfig.VERSION_CODE) {
                prefsRepo.setLastSeenVersionCode(BuildConfig.VERSION_CODE)
            }
            // Rate-limited check on open (at most once every 6 hours)
            val sixHoursMs = 6 * 60 * 60 * 1000L
            if (p.autoCheckUpdates && p.checkUpdatesOnOpen &&
                System.currentTimeMillis() - p.lastUpdateCheckEpochMs > sixHoursMs
            ) {
                checkForUpdates(silent = true)
            }
        }
    }

    fun dismissWhatsNew() {
        _showWhatsNew.value = false
    }

    private fun notifyWidgets() {
        viewModelScope.launch {
            WalletWidgetRefresher.refreshAll(app)
            val p = prefsRepo.current()
            if (p.cloudSyncEnabled && p.cloudSyncMode != CloudSyncMode.MANUAL) {
                runCatching { WalletWorkScheduler.enqueueDebouncedCloudSync(app, p.cloudSyncMode) }
            }
        }
    }

    private fun triggerDebouncedCloudSync() {
        viewModelScope.launch {
            val p = prefsRepo.current()
            if (p.cloudSyncEnabled && p.cloudSyncMode != CloudSyncMode.MANUAL) {
                runCatching { WalletWorkScheduler.enqueueDebouncedCloudSync(app, p.cloudSyncMode) }
            }
        }
    }

    fun saveTransaction(
        tx: TransactionEntity,
        splits: List<TransactionSplitEntity>,
        repeatFrequency: RecurrenceFrequency?,
        saveAsTemplate: Boolean,
        previousCategoryId: Long?
    ) = viewModelScope.launch {
        val isNew = tx.id == 0L
        val priorTx = if (!isNew) container.database.transactionDao().getById(tx.id) else null
        val priorSplits = if (!isNew) walletRepo.getSplitsForTransaction(tx.id) else emptyList()

        val result = runCatching {
            if (isNew) {
                walletRepo.createTransactionWithExtras(
                    tx = tx,
                    splits = splits,
                    repeatFrequency = repeatFrequency,
                    saveAsTemplate = saveAsTemplate,
                    previousCategoryId = previousCategoryId
                )
            } else {
                walletRepo.saveTransaction(tx, splits, previousCategoryId)
                null
            }
        }
        result.fold(
            onSuccess = { createToken ->
                prefsRepo.setLastSelectedAccountId(tx.accountId)
                notifyWidgets()
                _snackbarEvents.emit(
                    SnackbarUndoAction(
                        message = if (isNew) "Transaction saved" else "Transaction updated",
                        undoLabel = if (createToken != null || priorTx != null) "Undo" else null,
                        onUndo = when {
                            createToken != null -> ({
                                walletRepo.undoCreatedTransaction(createToken)
                                notifyWidgets()
                            })
                            priorTx != null -> ({
                                walletRepo.saveTransaction(priorTx, priorSplits)
                                notifyWidgets()
                            })
                            else -> null
                        }
                    )
                )
            },
            onFailure = { err ->
                _snackbarEvents.emit(SnackbarUndoAction(err.message ?: "Could not save transaction"))
            }
        )
    }

    fun deleteTransaction(tx: TransactionEntity) = viewModelScope.launch {
        val snapshot = walletRepo.deleteTransactionWithSnapshot(tx.id) ?: return@launch
        notifyWidgets()
        _snackbarEvents.emit(
            SnackbarUndoAction(
                message = "Transaction deleted",
                undoLabel = "Undo",
                onUndo = {
                    walletRepo.restoreDeletedTransaction(snapshot)
                    notifyWidgets()
                }
            )
        )
    }

    fun duplicateTransaction(tx: TransactionEntity) = viewModelScope.launch {
        walletRepo.duplicateTransaction(tx)
        notifyWidgets()
        _snackbarEvents.emit(SnackbarUndoAction("Transaction duplicated"))
    }

    fun bulkDelete(ids: List<Long>) = viewModelScope.launch {
        walletRepo.bulkDeleteTransactions(ids)
        notifyWidgets()
        _snackbarEvents.emit(SnackbarUndoAction("Deleted ${ids.size} transactions"))
    }

    fun bulkCategory(ids: List<Long>, catId: Long?) = viewModelScope.launch {
        walletRepo.bulkUpdateCategory(ids, catId)
        _snackbarEvents.emit(SnackbarUndoAction("Updated category for ${ids.size} items"))
    }

    fun bulkAccount(ids: List<Long>, accId: Long) = viewModelScope.launch {
        walletRepo.bulkUpdateAccount(ids, accId)
        notifyWidgets()
        _snackbarEvents.emit(SnackbarUndoAction("Reassigned ${ids.size} items"))
    }

    fun saveAccount(acc: AccountEntity) = viewModelScope.launch {
        walletRepo.saveAccount(acc)
        notifyWidgets()
    }

    fun deleteAccount(acc: AccountEntity) = viewModelScope.launch {
        walletRepo.deleteAccount(acc)
        notifyWidgets()
    }

    fun reconcileAccount(accountId: Long, targetMinor: Long, note: String) = viewModelScope.launch {
        walletRepo.reconcileAccount(accountId, targetMinor, note)
        notifyWidgets()
        _snackbarEvents.emit(SnackbarUndoAction("Account balance reconciled"))
    }

    fun refreshExchangeRates() = viewModelScope.launch {
        val cur = prefsRepo.current().defaultCurrency
        val res = rateRepo.refreshOnlineRates(cur)
        _snackbarEvents.emit(
            SnackbarUndoAction(
                res.fold(
                    onSuccess = { "Updated $it ECB exchange rates" },
                    onFailure = { it.message ?: "Unable to fetch rates" }
                )
            )
        )
    }

    fun saveCategory(cat: CategoryEntity) = viewModelScope.launch { walletRepo.saveCategory(cat); triggerDebouncedCloudSync() }
    fun deleteCategory(cat: CategoryEntity) = viewModelScope.launch { walletRepo.deleteCategory(cat); triggerDebouncedCloudSync() }
    fun saveCategorisationRule(rule: CategorisationRuleEntity) = viewModelScope.launch { walletRepo.saveCategorisationRule(rule); triggerDebouncedCloudSync() }
    fun deleteCategorisationRule(rule: CategorisationRuleEntity) = viewModelScope.launch { walletRepo.deleteCategorisationRule(rule); triggerDebouncedCloudSync() }
    fun dismissRuleSuggestion(key: String) = viewModelScope.launch { walletRepo.dismissRuleSuggestion(key) }

    fun saveBudget(b: BudgetEntity) = viewModelScope.launch {
        walletRepo.saveBudget(b)
        notifyWidgets()
    }
    fun deleteBudget(b: BudgetEntity) = viewModelScope.launch {
        walletRepo.deleteBudget(b)
        notifyWidgets()
    }

    fun saveGoal(g: SavingsGoalEntity) = viewModelScope.launch {
        walletRepo.saveGoal(g)
        notifyWidgets()
    }
    fun deleteGoal(g: SavingsGoalEntity) = viewModelScope.launch {
        walletRepo.deleteGoal(g)
        notifyWidgets()
    }
    fun contributeGoal(goalId: Long, amountMinor: Long, isWithdrawal: Boolean, sourceAccountId: Long?, note: String) =
        viewModelScope.launch {
            walletRepo.recordGoalContribution(goalId, amountMinor, isWithdrawal, sourceAccountId, note)
            notifyWidgets()
            _snackbarEvents.emit(SnackbarUndoAction(if (isWithdrawal) "Goal withdrawal recorded" else "Goal contribution added"))
        }

    fun saveRecurringRule(rule: RecurringRuleEntity, prevAmt: Long?, note: String) = viewModelScope.launch {
        walletRepo.saveRecurringRule(rule, prevAmt, note)
        notifyWidgets()
    }
    fun deleteRecurringRule(rule: RecurringRuleEntity) = viewModelScope.launch {
        walletRepo.deleteRecurringRule(rule)
        notifyWidgets()
    }
    fun skipNextRecurring(rule: RecurringRuleEntity) = viewModelScope.launch {
        walletRepo.skipNextRecurringOccurrence(rule)
        _snackbarEvents.emit(SnackbarUndoAction("Skipped next occurrence of ${rule.title}"))
    }
    fun processDueRecurringNow() = viewModelScope.launch {
        val posted = walletRepo.processDueRecurringRules()
        notifyWidgets()
        _snackbarEvents.emit(SnackbarUndoAction(if (posted > 0) "Posted $posted due recurring transactions" else "All recurring schedules are up to date"))
    }

    // Auto Capture actions
    fun upsertBankApp(cfg: BankAppConfigEntity) = viewModelScope.launch { captureRepo.upsertBankApp(cfg) }
    fun removeBankApp(cfg: BankAppConfigEntity) = viewModelScope.launch { captureRepo.removeBankApp(cfg) }
    fun approveCapture(
        id: Long,
        accId: Long?,
        catId: Long?,
        merchant: String?,
        amountMinor: Long?,
        type: TransactionType?,
        targetAccountId: Long? = null,
        targetAmountMinor: Long? = null,
        transferFeeMinor: Long = 0L
    ) = viewModelScope.launch {
        runCatching {
            captureRepo.approveCapture(
                captureId = id,
                overrideAccountId = accId,
                overrideCategoryId = catId,
                overrideMerchant = merchant,
                overrideAmountMinor = amountMinor,
                overrideType = type,
                overrideTargetAccountId = targetAccountId,
                overrideTargetAmountMinor = targetAmountMinor,
                overrideTransferFeeMinor = transferFeeMinor
            )
        }.fold(
            onSuccess = {
                WalletNotifications.cancelCaptureNotification(app, id)
                notifyWidgets()
                _snackbarEvents.emit(SnackbarUndoAction("Captured transaction approved"))
            },
            onFailure = { err ->
                _snackbarEvents.emit(SnackbarUndoAction(err.message ?: "Could not approve capture"))
            }
        )
    }

    fun bulkApproveCaptures(ids: List<Long>) = viewModelScope.launch {
        val summary = captureRepo.bulkApproveWithSummary(ids)
        ids.filter { it !in summary.skippedReasons }.forEach {
            WalletNotifications.cancelCaptureNotification(app, it)
        }
        notifyWidgets()
        val msg = when {
            summary.approvedCount == 0 && summary.skippedCount > 0 ->
                "0 approved • ${summary.skippedCount} require review first"
            summary.skippedCount > 0 ->
                "Approved ${summary.approvedCount} • ${summary.skippedCount} kept in review"
            else ->
                "Approved ${summary.approvedCount} captured transactions"
        }
        _snackbarEvents.emit(SnackbarUndoAction(msg))
    }
    fun rejectCapture(id: Long) = viewModelScope.launch {
        captureRepo.rejectCapture(id)
        WalletNotifications.cancelCaptureNotification(app, id)
        notifyWidgets()
    }
    fun undoAutoCapture(id: Long) = viewModelScope.launch {
        captureRepo.undoAutoAddedCapture(id)
        WalletNotifications.cancelCaptureNotification(app, id)
        notifyWidgets()
        _snackbarEvents.emit(SnackbarUndoAction("Auto-added transaction undone"))
    }
    fun createRuleFromCapture(cap: CapturedNotificationEntity, catId: Long) = viewModelScope.launch {
        captureRepo.createRuleFromCapture(cap, catId)
        _snackbarEvents.emit(SnackbarUndoAction("Created categorisation rule for ${cap.merchant}"))
    }
    fun linkCaptureToExisting(capId: Long, txId: Long) = viewModelScope.launch {
        captureRepo.linkCaptureToExistingTransaction(capId, txId)
        WalletNotifications.cancelCaptureNotification(app, capId)
        _snackbarEvents.emit(SnackbarUndoAction("Linked capture to existing transaction"))
    }
    fun clearCaptureHistory() = viewModelScope.launch {
        capturedNotifications.value.forEach {
            WalletNotifications.cancelCaptureNotification(app, it.id)
        }
        captureRepo.clearAllCaptureHistory()
        _snackbarEvents.emit(SnackbarUndoAction("Capture history cleared"))
    }

    // Import / Export / Backups
    fun commitCsvImport(
        fileName: String,
        preview: CsvImportPreview,
        accountOverrides: Map<String, Long>,
        openingBalances: Map<String, Long>,
        skipDuplicates: Boolean
    ) = viewModelScope.launch {
        runCatching {
            walletRepo.commitCsvImport(
                fileName = fileName,
                preview = preview,
                accountMappingOverrides = accountOverrides,
                newAccountOpeningBalances = openingBalances,
                skipDuplicates = skipDuplicates
            )
        }.fold(
            onSuccess = { (batchId, count) ->
                notifyWidgets()
                _snackbarEvents.emit(
                    SnackbarUndoAction(
                        message = "Imported $count transactions",
                        undoLabel = if (batchId > 0L) "Undo" else null,
                        onUndo = if (batchId > 0L) ({
                            val (deletedCount, preservedEditedCount) = walletRepo.undoImportBatchSafely(batchId)
                            notifyWidgets()
                            if (preservedEditedCount > 0) {
                                _snackbarEvents.emit(
                                    SnackbarUndoAction("Undid $deletedCount rows • kept $preservedEditedCount edited rows")
                                )
                            }
                        }) else null
                    )
                )
            },
            onFailure = { err ->
                _snackbarEvents.emit(SnackbarUndoAction("CSV import failed: ${err.message}"))
            }
        )
    }

    fun undoImportBatch(batchId: Long) = viewModelScope.launch {
        val (deletedCount, preservedEditedCount) = walletRepo.undoImportBatchSafely(batchId)
        notifyWidgets()
        val msg = if (preservedEditedCount > 0) {
            "Removed $deletedCount imported rows • preserved $preservedEditedCount edited rows"
        } else {
            "Import batch undone ($deletedCount rows removed)"
        }
        _snackbarEvents.emit(SnackbarUndoAction(msg))
    }

    fun importJsonBytes(bytes: ByteArray) = viewModelScope.launch {
        val res = backupRepo.inspectBackupBytes(bytes)
        if (res.isValid && res.payload != null) {
            backupRepo.restoreBackup(res.payload, RestoreMode.MERGE)
            notifyWidgets()
            _snackbarEvents.emit(
                SnackbarUndoAction(
                    if (res.isLegacyV1) "Migrated legacy Wallet v1 backup safely"
                    else "Merged JSON backup (${res.payload.transactions.size} transactions)"
                )
            )
        } else {
            _snackbarEvents.emit(SnackbarUndoAction(res.error ?: "Invalid backup JSON"))
        }
    }

    fun exportCsvToUri(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val res = runCatching {
            val txs = container.database.transactionDao().getAllSync()
            val accs = container.database.accountDao().getAllAccountsSync().associateBy { it.id }
            val cats = container.database.categoryDao().getAllSync().associateBy { it.id }
            val splits = container.database.transactionSplitDao().getAllSync().groupBy { it.transactionId }
            val csv = CsvImportExportEngine.exportToCsv(txs, accs, cats, splits)
            val stream = app.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Could not open destination file for writing.")
            stream.use {
                it.write(csv.toByteArray(Charsets.UTF_8))
                it.flush()
            }
            txs.size
        }
        res.fold(
            onSuccess = { count -> _snackbarEvents.emit(SnackbarUndoAction("Exported $count transactions to Wallet CSV")) },
            onFailure = { err -> _snackbarEvents.emit(SnackbarUndoAction("CSV export failed: ${err.message}")) }
        )
    }

    fun exportJsonToUri(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val res = runCatching {
            val payload = backupRepo.buildCurrentPayload()
            val json = BackupEngine.serialize(payload)
            val stream = app.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Could not open destination file for writing.")
            stream.use {
                it.write(json.toByteArray(Charsets.UTF_8))
                it.flush()
            }
            payload.transactions.size
        }
        res.fold(
            onSuccess = { count -> _snackbarEvents.emit(SnackbarUndoAction("Exported full JSON backup ($count transactions)")) },
            onFailure = { err -> _snackbarEvents.emit(SnackbarUndoAction("JSON export failed: ${err.message}")) }
        )
    }

    fun exportPdfToUri(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val res = runCatching {
            val p = prefsRepo.current()
            val cur = p.defaultCurrency
            val accs = walletRepo.getAllAccountsWithBalancesSync()
            val txs = container.database.transactionDao().getAllSync()
            val cats = container.database.categoryDao().getAllSync().associateBy { it.id }
            val splits = container.database.transactionSplitDao().getAllSync().groupBy { it.transactionId }
            val inc = txs.filter { it.currencyCode.equals(cur, true) }.sumOf { AccountingEngine.incomeForTransaction(it) }
            val exp = txs.filter { it.currencyCode.equals(cur, true) }.sumOf { AccountingEngine.spendingForTransaction(it) }
            val stream = app.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Could not open destination file for writing.")
            stream.use { out ->
                val report = BackupEngine.writePdfReport(
                    outputStream = out,
                    title = "Financial Report",
                    periodLabel = "All Recorded Activity (${txs.size} entries)",
                    currencyCode = cur,
                    totalIncomeMinor = inc,
                    totalExpenseMinor = exp,
                    netSavingsMinor = inc - exp,
                    accounts = accs,
                    transactions = txs,
                    categoryMap = cats,
                    moneyConfig = p.moneyFormatConfig(respectPrivacy = false),
                    splitsByTxId = splits
                )
                out.flush()
                report
            }
        }
        res.fold(
            onSuccess = { report ->
                _snackbarEvents.emit(
                    SnackbarUndoAction("Exported PDF report (${report.transactionCount} entries, ${report.pageCount} pages)")
                )
            },
            onFailure = { err -> _snackbarEvents.emit(SnackbarUndoAction("PDF export failed: ${err.message}")) }
        )
    }

    fun createBackup(password: String?) = viewModelScope.launch {
        runCatching { backupRepo.createBackup(password = password, isAutomatic = false) }
            .onSuccess { _snackbarEvents.emit(SnackbarUndoAction("Backup saved: ${it.fileName}")) }
            .onFailure { _snackbarEvents.emit(SnackbarUndoAction("Backup failed: ${it.message}")) }
    }

    fun restoreBackup(payload: WalletBackupPayload, mode: RestoreMode) = viewModelScope.launch {
        backupRepo.restoreBackup(payload, mode)
        notifyWidgets()
        _snackbarEvents.emit(SnackbarUndoAction("Backup restored (${mode.name.lowercase()})"))
    }

    fun setBackupSchedule(schedule: BackupSchedule) = viewModelScope.launch {
        prefsRepo.setBackupSchedule(schedule)
        WalletWorkScheduler.syncBackupSchedule(app, schedule)
    }

    // Extras
    fun saveDebt(debt: DebtEntryEntity) = viewModelScope.launch { walletRepo.saveDebt(debt); triggerDebouncedCloudSync() }
    fun deleteDebt(debt: DebtEntryEntity) = viewModelScope.launch { walletRepo.deleteDebt(debt); triggerDebouncedCloudSync() }
    fun toggleReimbursed(tx: TransactionEntity) = viewModelScope.launch {
        walletRepo.saveTransaction(tx.copy(isReimbursed = !tx.isReimbursed))
    }
    fun deleteTemplate(tpl: TransactionTemplateEntity) = viewModelScope.launch { walletRepo.deleteTemplate(tpl) }

    // App Updates
    fun checkForUpdates(silent: Boolean = false) = viewModelScope.launch {
        _updatesState.update { it.copy(checking = true, errorMessage = null, statusMessage = null) }
        val res = updateRepo.checkForUpdates()
        res.fold(
            onSuccess = { rel ->
                val p = prefsRepo.current()
                val usable = rel?.takeIf {
                    if (silent) it.versionCode != p.skippedVersionCode && System.currentTimeMillis() >= p.remindLaterUntilEpochMs
                    else true
                }
                _updatesState.update {
                    it.copy(
                        checking = false,
                        latestRelease = usable,
                        statusMessage = if (usable == null && !silent) "You are on the latest version (v${BuildConfig.VERSION_NAME})." else null
                    )
                }
            },
            onFailure = { err ->
                _updatesState.update {
                    it.copy(
                        checking = false,
                        errorMessage = if (silent) null else "Offline or unable to reach GitHub Releases: ${err.message}"
                    )
                }
            }
        )
    }

    fun downloadAndInstallUpdate(info: ReleaseUpdateInfo) = viewModelScope.launch {
        _updatesState.update { it.copy(downloading = true, downloadProgress = 0f, errorMessage = null) }
        val res = updateRepo.downloadAndVerifyApk(info) { prog ->
            _updatesState.update { it.copy(downloadProgress = prog) }
        }
        res.fold(
            onSuccess = { apkFile ->
                _updatesState.update { it.copy(downloading = false, downloadProgress = 1f, statusMessage = "APK verified. Launching Android installer...") }
                _installIntentEvents.emit(updateRepo.createInstallIntent(apkFile))
            },
            onFailure = { err ->
                _updatesState.update { it.copy(downloading = false, errorMessage = err.message ?: "Update verification failed") }
            }
        )
    }

    fun syncUpdateSchedule(interval: UpdateCheckInterval, allowMobile: Boolean) = viewModelScope.launch {
        prefsRepo.setUpdateCheckInterval(interval)
        WalletWorkScheduler.syncUpdateSchedule(app, interval, allowMobile)
    }

    // Encrypted Google Drive Cloud Sync
    fun saveCloudSyncPassphrase(passphrase: String) = viewModelScope.launch {
        if (passphrase.length < 6) {
            _cloudSyncState.update { it.copy(errorMessage = "Sync passphrase must be at least 6 characters.") }
            return@launch
        }
        val ok = cloudSyncRepo.saveSyncPassphrase(passphrase)
        if (ok) {
            _cloudSyncState.update {
                it.copy(
                    errorMessage = null,
                    statusMessage = "Sync passphrase sealed securely in Android Keystore."
                )
            }
            _snackbarEvents.emit(SnackbarUndoAction("Sync passphrase saved"))
        } else {
            _cloudSyncState.update { it.copy(errorMessage = "Could not seal passphrase with Android Keystore.") }
        }
    }

    fun triggerCloudSync() = viewModelScope.launch {
        val passphrase = cloudSyncRepo.loadSyncPassphrase()
        if (passphrase.isNullOrBlank()) {
            _cloudSyncState.update { it.copy(errorMessage = "Set a Sync Passphrase first so your data is encrypted before upload.") }
            return@launch
        }
        _cloudSyncState.update { it.copy(syncing = true, errorMessage = null, statusMessage = "Connecting to Google Drive...") }
        when (val auth = cloudSyncRepo.requestDriveAuthorization()) {
            is DriveAuthOutcome.Ready -> executeDriveSync(auth.accessToken, passphrase)
            is DriveAuthOutcome.NeedsConsent -> _cloudSyncState.update {
                it.copy(syncing = false, pendingConsentIntent = auth.pendingIntent, pendingAction = "sync", statusMessage = null)
            }
            is DriveAuthOutcome.Error -> _cloudSyncState.update {
                it.copy(syncing = false, errorMessage = auth.message, statusMessage = null)
            }
        }
    }

    fun requestDeleteCloudCopy() = viewModelScope.launch {
        _cloudSyncState.update { it.copy(syncing = true, errorMessage = null, statusMessage = "Connecting to Google Drive...") }
        when (val auth = cloudSyncRepo.requestDriveAuthorization()) {
            is DriveAuthOutcome.Ready -> executeDeleteCloudCopy(auth.accessToken)
            is DriveAuthOutcome.NeedsConsent -> _cloudSyncState.update {
                it.copy(syncing = false, pendingConsentIntent = auth.pendingIntent, pendingAction = "delete", statusMessage = null)
            }
            is DriveAuthOutcome.Error -> _cloudSyncState.update {
                it.copy(syncing = false, errorMessage = auth.message, statusMessage = null)
            }
        }
    }

    fun consumePendingConsentIntent() {
        _cloudSyncState.update { it.copy(pendingConsentIntent = null) }
    }

    fun onDriveConsentResult(data: android.content.Intent?) = viewModelScope.launch {
        val action = _cloudSyncState.value.pendingAction
        if (data == null) {
            _cloudSyncState.update { it.copy(syncing = false, errorMessage = "Google Drive sign-in was cancelled.") }
            return@launch
        }
        val token = runCatching {
            Identity.getAuthorizationClient(app).getAuthorizationResultFromIntent(data).accessToken
        }.getOrNull()
        if (token.isNullOrBlank()) {
            _cloudSyncState.update { it.copy(syncing = false, errorMessage = "Google Drive did not return an authorization token.") }
            return@launch
        }
        if (action == "delete") {
            executeDeleteCloudCopy(token)
        } else {
            val passphrase = cloudSyncRepo.loadSyncPassphrase()
            if (passphrase.isNullOrBlank()) {
                _cloudSyncState.update { it.copy(syncing = false, errorMessage = "Sync passphrase missing. Please re-enter it.") }
            } else {
                executeDriveSync(token, passphrase)
            }
        }
    }

    private suspend fun executeDriveSync(accessToken: String, passphrase: String) {
        _cloudSyncState.update { it.copy(syncing = true, errorMessage = null, statusMessage = "Encrypting & merging with Google Drive...") }
        val res = cloudSyncRepo.syncWithGoogleDrive(accessToken, passphrase)
        res.fold(
            onSuccess = { stats ->
                val p = prefsRepo.current()
                WalletWorkScheduler.syncCloudSyncSchedule(app, true, p.cloudSyncMode)
                WalletWidgetRefresher.refreshAll(app)
                val msg = "Synced ${stats.transactionsTotal} transactions (${stats.pulledChanges} pulled, ${stats.deletedByTombstone} removed)"
                _cloudSyncState.update { it.copy(syncing = false, statusMessage = msg, errorMessage = null) }
                _snackbarEvents.emit(SnackbarUndoAction("Cloud sync complete"))
            },
            onFailure = { err ->
                _cloudSyncState.update { it.copy(syncing = false, errorMessage = err.message ?: "Cloud sync failed", statusMessage = null) }
            }
        )
    }

    private suspend fun executeDeleteCloudCopy(accessToken: String) {
        _cloudSyncState.update { it.copy(syncing = true, errorMessage = null, statusMessage = "Deleting encrypted cloud copy...") }
        val res = cloudSyncRepo.deleteCloudSyncData(accessToken)
        res.fold(
            onSuccess = {
                WalletWorkScheduler.syncCloudSyncSchedule(app, false, CloudSyncMode.MANUAL)
                _cloudSyncState.update {
                    it.copy(syncing = false, statusMessage = "Encrypted cloud file deleted. Local data is untouched.", errorMessage = null)
                }
                _snackbarEvents.emit(SnackbarUndoAction("Cloud sync copy deleted"))
            },
            onFailure = { err ->
                _cloudSyncState.update { it.copy(syncing = false, errorMessage = err.message ?: "Failed to delete cloud file") }
            }
        )
    }

    fun setCloudSyncMode(mode: CloudSyncMode) = viewModelScope.launch {
        prefsRepo.setCloudSyncMode(mode)
        val enabled = prefsRepo.current().cloudSyncEnabled
        WalletWorkScheduler.syncCloudSyncSchedule(app, enabled, mode)
    }

    fun disconnectCloudSync(clearPassphrase: Boolean) = viewModelScope.launch {
        prefsRepo.setCloudSyncEnabled(false)
        if (clearPassphrase) prefsRepo.setCloudSyncSealedPassphrase("")
        prefsRepo.setCloudSyncResult(0L, "Disconnected (local-only)")
        WalletWorkScheduler.syncCloudSyncSchedule(app, false, CloudSyncMode.MANUAL)
        _cloudSyncState.update {
            it.copy(syncing = false, statusMessage = "Cloud sync paused. All data stays on this device.", errorMessage = null)
        }
        _snackbarEvents.emit(SnackbarUndoAction("Cloud sync disconnected"))
    }
}
