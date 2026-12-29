package app.imtiaz.wallet

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.paging.compose.collectAsLazyPagingItems
import app.imtiaz.wallet.core.database.entity.CapturedNotificationEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.database.entity.TransactionSplitEntity
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.security.WalletCrypto
import app.imtiaz.wallet.data.repository.CaptureRepository
import app.imtiaz.wallet.domain.BankPackageRegistry
import app.imtiaz.wallet.domain.PendingCaptureQueue
import app.imtiaz.wallet.domain.WalletDeepLink
import app.imtiaz.wallet.feature.WalletAppViewModel
import app.imtiaz.wallet.feature.accounts.AccountsScreen
import app.imtiaz.wallet.feature.activity.ActivityHistoryScreen
import app.imtiaz.wallet.feature.analytics.AnalyticsScreen
import app.imtiaz.wallet.feature.autocapture.AutoCaptureScreen
import app.imtiaz.wallet.feature.autocapture.EditApproveCaptureSheet
import app.imtiaz.wallet.feature.autocapture.LinkCaptureToExistingSheet
import app.imtiaz.wallet.feature.autocapture.PendingCapturePromptSheet
import app.imtiaz.wallet.feature.backup.BackupRestoreScreen
import app.imtiaz.wallet.feature.budgets.BudgetsScreen
import app.imtiaz.wallet.feature.calendar.FinancialCalendarScreen
import app.imtiaz.wallet.feature.categories.CategoriesAndRulesScreen
import app.imtiaz.wallet.feature.expenses.ExpensesScreen
import app.imtiaz.wallet.feature.extras.PersonalisationExtrasScreen
import app.imtiaz.wallet.feature.extras.ReceiptScannerScreen
import app.imtiaz.wallet.feature.goals.SavingsGoalsScreen
import app.imtiaz.wallet.feature.home.HomeDashboardScreen
import app.imtiaz.wallet.feature.importexport.ImportExportScreen
import app.imtiaz.wallet.feature.more.MoreHubScreen
import app.imtiaz.wallet.feature.navigation.*
import app.imtiaz.wallet.feature.recurring.RecurringScreen
import app.imtiaz.wallet.feature.settings.AppLockScreen
import app.imtiaz.wallet.feature.settings.AppearanceScreen
import app.imtiaz.wallet.feature.settings.SecurityPrivacyScreen
import app.imtiaz.wallet.feature.settings.SettingsScreen
import app.imtiaz.wallet.feature.sync.CloudSyncScreen
import app.imtiaz.wallet.feature.transaction.TransactionEditorSheet
import app.imtiaz.wallet.feature.updates.AppUpdatesScreen
import app.imtiaz.wallet.widget.WalletWidgetRefresher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainActivity : FragmentActivity() {

    private val viewModel: WalletAppViewModel by viewModels()
    private val deepLinkPath = MutableStateFlow<String?>(null)
    private var lastBackgroundEpochMs: Long = 0L
    private val isLocked = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        handleDeepLinkIntent(intent)

        lifecycleScope.launch {
            val p = viewModel.prefsRepo.current()
            if (p.biometricLockEnabled || p.pinLockEnabled) {
                isLocked.value = true
            }
        }

        lifecycleScope.launch {
            viewModel.installIntentEvents.collect { installIntent ->
                runCatching { startActivity(installIntent) }
            }
        }

        setContent {
            val prefs by viewModel.prefs.collectAsStateWithLifecycle()
            val locked by isLocked.collectAsStateWithLifecycle()
            val pendingLink by deepLinkPath.collectAsStateWithLifecycle()

            // Dynamically apply FLAG_SECURE for screenshot & recent-app preview protection
            LaunchedEffect(prefs.screenshotProtection) {
                if (prefs.screenshotProtection) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            WalletTheme(
                themeMode = prefs.themeMode,
                accentPreset = prefs.accentPreset,
                customAccentHex = prefs.customAccentHex,
                dynamicColors = prefs.dynamicColors,
                densityMode = prefs.densityMode,
                animationIntensity = prefs.animationIntensity,
                hapticsEnabled = prefs.hapticsEnabled,
                hideAmounts = prefs.privacyHideBalances
            ) {
                if (locked && (prefs.biometricLockEnabled || prefs.pinLockEnabled)) {
                    AppLockScreen(
                        biometricEnabled = prefs.biometricLockEnabled,
                        pinEnabled = prefs.pinLockEnabled,
                        onVerifyPin = { pin -> WalletCrypto.verifyPin(pin, prefs.pinHash, prefs.pinSalt) },
                        onRequestBiometric = { promptBiometricUnlock() },
                        onUnlocked = { isLocked.value = false }
                    )
                } else {
                    WalletRootApp(
                        viewModel = viewModel,
                        pendingDeepLink = pendingLink,
                        onConsumeDeepLink = { deepLinkPath.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLinkIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        lastBackgroundEpochMs = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        viewModel.refreshCurrentDate()
        if (lastBackgroundEpochMs > 0L) {
            // Re-opening Wallet after leaving starts a fresh session for snoozed capture prompts
            viewModel.resetSessionCaptureSnooze()
        }
        lifecycleScope.launch {
            val p = viewModel.prefsRepo.current()
            if ((p.biometricLockEnabled || p.pinLockEnabled) && lastBackgroundEpochMs > 0L) {
                val elapsedMs = System.currentTimeMillis() - lastBackgroundEpochMs
                if (elapsedMs >= p.autoLockMinutes * 60_000L) {
                    isLocked.value = true
                }
            }
        }
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "wallet" && data.host == "open") {
            deepLinkPath.value = data.path?.trimStart('/')
        }
    }

    private fun promptBiometricUnlock() {
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    isLocked.value = false
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Wallet")
            .setSubtitle("Authenticate to access your local financial ledger")
            .setNegativeButtonText("Use PIN")
            .build()
        runCatching { prompt.authenticate(info) }
    }
}

@Composable
private fun WalletRootApp(
    viewModel: WalletAppViewModel,
    pendingDeepLink: String?,
    onConsumeDeepLink: () -> Unit
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val activeAccounts by viewModel.activeAccounts.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val pendingCapturesCount by viewModel.pendingCapturesCount.collectAsStateWithLifecycle()
    val capturedNotifications by viewModel.capturedNotifications.collectAsStateWithLifecycle()
    val bankApps by viewModel.bankApps.collectAsStateWithLifecycle()
    val recentTransactions by viewModel.recentTransactions.collectAsStateWithLifecycle()
    val sessionSnoozedCaptureIds by viewModel.sessionSnoozedCaptureIds.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val recentMerchants by viewModel.recentMerchants.collectAsStateWithLifecycle()
    val showWhatsNew by viewModel.showWhatsNew.collectAsStateWithLifecycle()

    // Shared Capture Review / Edit sheet state (used by deep link & in-app confirmation pop-up)
    var reviewingCapture by remember { mutableStateOf<CapturedNotificationEntity?>(null) }
    var linkingCapture by remember { mutableStateOf<CapturedNotificationEntity?>(null) }

    // Transaction Editor Sheet state
    var showEditorSheet by remember { mutableStateOf(false) }
    var editorInitialType by remember { mutableStateOf(TransactionType.EXPENSE) }
    var editingTx by remember { mutableStateOf<TransactionEntity?>(null) }
    var editingSplits by remember { mutableStateOf<List<TransactionSplitEntity>>(emptyList()) }
    var prefillDate by remember { mutableStateOf<LocalDate?>(null) }
    var prefillMerchant by remember { mutableStateOf<String?>(null) }
    var prefillAmountMinor by remember { mutableStateOf<Long?>(null) }
    var prefillReceiptPath by remember { mutableStateOf<String?>(null) }
    var showQuickActionsSheet by remember { mutableStateOf(false) }

    fun openNewTransaction(
        type: TransactionType = TransactionType.EXPENSE,
        date: LocalDate? = null,
        merchant: String? = null,
        amountMinor: Long? = null,
        receiptPath: String? = null
    ) {
        editingTx = null
        editingSplits = emptyList()
        editorInitialType = type
        prefillDate = date
        prefillMerchant = merchant
        prefillAmountMinor = amountMinor
        prefillReceiptPath = receiptPath
        showEditorSheet = true
    }

    fun openEditTransaction(tx: TransactionEntity) {
        scope.launch {
            editingSplits = viewModel.walletRepo.getSplitsForTransaction(tx.id)
            editingTx = tx
            prefillDate = null
            prefillMerchant = null
            prefillAmountMinor = null
            prefillReceiptPath = null
            showEditorSheet = true
        }
    }

    fun navigateTop(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Handle deep links from Glance Widgets & Actionable Notifications (only runs when unlocked)
    LaunchedEffect(pendingDeepLink) {
        when (val link = WalletDeepLink.parse(pendingDeepLink)) {
            WalletDeepLink.AddExpense -> openNewTransaction(TransactionType.EXPENSE)
            WalletDeepLink.AddIncome -> openNewTransaction(TransactionType.INCOME)
            WalletDeepLink.AutoCaptureInbox -> navController.navigate(WalletRoutes.AUTO_CAPTURE)
            is WalletDeepLink.ReviewCapture -> {
                val target = viewModel.captureRepo.getCapturedById(link.captureId)
                if (target != null && target.status in PendingCaptureQueue.REVIEWABLE_STATUSES) {
                    reviewingCapture = target
                } else {
                    navController.navigate(WalletRoutes.AUTO_CAPTURE)
                    snackbarHostState.showSnackbar("That captured transaction has already been reviewed.")
                }
            }
            WalletDeepLink.Budgets -> navController.navigate(WalletRoutes.BUDGETS)
            WalletDeepLink.Expenses -> {
                viewModel.setExpensesMonthOffset(0)
                navController.navigate(WalletRoutes.EXPENSES)
            }
            WalletDeepLink.Goals -> navController.navigate(WalletRoutes.GOALS)
            WalletDeepLink.Recurring -> navController.navigate(WalletRoutes.RECURRING)
            WalletDeepLink.Updates -> navController.navigate(WalletRoutes.UPDATES)
            WalletDeepLink.Home -> navigateTop(WalletRoutes.HOME)
            null -> Unit
        }
        if (pendingDeepLink != null) onConsumeDeepLink()
    }

    // Snackbar with Undo handler
    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { evt ->
            val result = snackbarHostState.showSnackbar(
                message = evt.message,
                actionLabel = evt.undoLabel,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                evt.onUndo?.invoke()
            }
        }
    }

    val isTabletOrLandscape = LocalConfiguration.current.screenWidthDp >= 600
    val showTopLevelNav = currentRoute in WalletRoutes.topLevel

    Scaffold(
        containerColor = WalletTheme.colors.bgPrimary,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = if (showTopLevelNav && !isTabletOrLandscape) 86.dp else 16.dp)
            )
        }
    ) { innerPadding ->
        Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (isTabletOrLandscape) {
                WalletAdaptiveNavRail(
                    currentRoute = currentRoute,
                    pendingCapturesCount = pendingCapturesCount,
                    onSelectRoute = { navigateTop(it) },
                    onQuickAddClick = { openNewTransaction(TransactionType.EXPENSE) },
                    onQuickAddLongPress = { showQuickActionsSheet = true }
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                NavHost(
                    navController = navController,
                    startDestination = WalletRoutes.HOME,
                    enterTransition = { fadeIn() },
                    exitTransition = { fadeOut() }
                ) {
                    composable(WalletRoutes.HOME) {
                        val homeState by viewModel.homeState.collectAsStateWithLifecycle()
                        HomeDashboardScreen(
                            state = homeState,
                            onTogglePrivacy = {
                                scope.launch {
                                    viewModel.prefsRepo.togglePrivacyHideBalances()
                                    WalletWidgetRefresher.refreshAll(viewModel.getApplication())
                                }
                            },
                            onOpenInbox = { navController.navigate(WalletRoutes.AUTO_CAPTURE) },
                            onOpenSettings = { navController.navigate(WalletRoutes.SETTINGS) },
                            onQuickAction = { openNewTransaction(it) },
                            onOpenExpenses = {
                                viewModel.setExpensesMonthOffset(0)
                                navController.navigate(WalletRoutes.EXPENSES)
                            },
                            onOpenBudgets = { navController.navigate(WalletRoutes.BUDGETS) },
                            onOpenRecurring = { navController.navigate(WalletRoutes.RECURRING) },
                            onOpenActivity = { navigateTop(WalletRoutes.ACTIVITY) },
                            onEditTransaction = { openEditTransaction(it) },
                            onUpdateDashboardOrder = { scope.launch { viewModel.prefsRepo.setDashboardOrder(it) } },
                            onUpdateHiddenSections = { scope.launch { viewModel.prefsRepo.setHiddenDashboardSections(it) } },
                            onResetDashboardLayout = { viewModel.resetDashboardLayout() },
                            onUpdateDensity = { scope.launch { viewModel.prefsRepo.setDensityMode(it) } },
                            onSetDefaultAccount = { scope.launch { viewModel.prefsRepo.setDefaultAccountId(it) } },
                            onSetPrimaryBudget = { viewModel.setPrimaryBudgetId(it) },
                            onTogglePixelMascot = { viewModel.setPixelMascotEnabled(it) },
                            onTogglePinAccount = { ab -> viewModel.saveAccount(ab.account.copy(isPinned = !ab.account.isPinned)) }
                        )
                    }

                    composable(WalletRoutes.ACTIVITY) {
                        val pagedTransactions = viewModel.pagedTransactions.collectAsLazyPagingItems()
                        val activityFilter by viewModel.activityFilter.collectAsStateWithLifecycle()
                        val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle()
                        val splitsByTxId by viewModel.allSplitsByTxId.collectAsStateWithLifecycle()
                        ActivityHistoryScreen(
                            pagingItems = pagedTransactions,
                            filter = activityFilter,
                            accounts = allAccounts.map { it.account },
                            categories = categories,
                            splitsByTxId = splitsByTxId,
                            prefs = prefs,
                            onFilterChange = viewModel::updateActivityFilter,
                            onEditTransaction = { openEditTransaction(it) },
                            onDuplicateTransaction = viewModel::duplicateTransaction,
                            onDeleteTransaction = viewModel::deleteTransaction,
                            onBulkChangeCategory = viewModel::bulkCategory,
                            onBulkChangeAccount = viewModel::bulkAccount,
                            onBulkDelete = viewModel::bulkDelete
                        )
                    }

                    composable(WalletRoutes.ANALYTICS) {
                        val analyticsTxs by viewModel.analyticsTransactions.collectAsStateWithLifecycle()
                        val splitsByTxId by viewModel.allSplitsByTxId.collectAsStateWithLifecycle()
                        val budgetStatuses by viewModel.budgetStatuses.collectAsStateWithLifecycle()
                        val recurringRules by viewModel.recurringRules.collectAsStateWithLifecycle()
                        val activityFilter by viewModel.activityFilter.collectAsStateWithLifecycle()
                        AnalyticsScreen(
                            transactions = analyticsTxs,
                            accounts = activeAccounts,
                            categories = categories,
                            splitsByTxId = splitsByTxId,
                            budgets = budgetStatuses,
                            recurringRules = recurringRules,
                            prefs = prefs,
                            onCategoryTap = { catId ->
                                viewModel.updateActivityFilter(activityFilter.copy(categoryId = catId))
                                navigateTop(WalletRoutes.ACTIVITY)
                            }
                        )
                    }

                    composable(WalletRoutes.MORE) {
                        MoreHubScreen(
                            pendingCapturesCount = pendingCapturesCount,
                            cloudSyncEnabled = prefs.cloudSyncEnabled,
                            onNavigate = { navController.navigate(it) }
                        )
                    }

                    composable(WalletRoutes.ACCOUNTS) {
                        val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle()
                        val exchangeRates by viewModel.exchangeRates.collectAsStateWithLifecycle()
                        AccountsScreen(
                            accounts = allAccounts,
                            exchangeRates = exchangeRates,
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onSaveAccount = viewModel::saveAccount,
                            onDeleteAccount = viewModel::deleteAccount,
                            onReconcile = viewModel::reconcileAccount,
                            onOpenTransfer = { openNewTransaction(TransactionType.TRANSFER) },
                            onRefreshRates = viewModel::refreshExchangeRates
                        )
                    }

                    composable(WalletRoutes.CATEGORIES) {
                        val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle()
                        val categorisationRules by viewModel.categorisationRules.collectAsStateWithLifecycle()
                        val ruleSuggestions by viewModel.ruleSuggestions.collectAsStateWithLifecycle()
                        CategoriesAndRulesScreen(
                            categories = categories,
                            rules = categorisationRules,
                            suggestions = ruleSuggestions,
                            accounts = allAccounts.map { it.account },
                            onBack = { navController.popBackStack() },
                            onSaveCategory = viewModel::saveCategory,
                            onDeleteCategory = viewModel::deleteCategory,
                            onSaveRule = viewModel::saveCategorisationRule,
                            onDeleteRule = viewModel::deleteCategorisationRule,
                            onDismissSuggestion = viewModel::dismissRuleSuggestion
                        )
                    }

                    composable(WalletRoutes.AUTO_CAPTURE) {
                        val bankApps by viewModel.bankApps.collectAsStateWithLifecycle()
                        val capturedItems by viewModel.capturedNotifications.collectAsStateWithLifecycle()
                        val categorisationRules by viewModel.categorisationRules.collectAsStateWithLifecycle()
                        val recentTxs by viewModel.recentTransactions.collectAsStateWithLifecycle()
                        AutoCaptureScreen(
                            bankApps = bankApps,
                            capturedItems = capturedItems,
                            accounts = activeAccounts.map { it.account },
                            categories = categories,
                            rules = categorisationRules,
                            recentTransactions = recentTxs,
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onUpsertBankApp = viewModel::upsertBankApp,
                            onRemoveBankApp = viewModel::removeBankApp,
                            onApprove = { capId, accId, catId, merch, amt, type, targetAccId, targetAmt, feeMinor ->
                                viewModel.approveCapture(capId, accId, catId, merch, amt, type, targetAccId, targetAmt, feeMinor)
                            },
                            onBulkApprove = viewModel::bulkApproveCaptures,
                            onReject = viewModel::rejectCapture,
                            onUndoAutoAdded = viewModel::undoAutoCapture,
                            onCreateRuleFromCapture = viewModel::createRuleFromCapture,
                            onLinkToExisting = viewModel::linkCaptureToExisting,
                            onClearHistory = viewModel::clearCaptureHistory
                        )
                    }

                    composable(WalletRoutes.EXPENSES) {
                        val monthOffset by viewModel.expensesMonthOffset.collectAsStateWithLifecycle()
                        val bounds by viewModel.expensesMonthBounds.collectAsStateWithLifecycle()
                        val monthTxs by viewModel.expensesMonthTransactions.collectAsStateWithLifecycle()
                        val splitsByTxId by viewModel.allSplitsByTxId.collectAsStateWithLifecycle()
                        val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle()
                        val today by viewModel.currentDate.collectAsStateWithLifecycle()
                        ExpensesScreen(
                            monthOffset = monthOffset,
                            startDate = bounds.first,
                            endDate = bounds.second,
                            transactions = monthTxs,
                            splitsByTxId = splitsByTxId,
                            accounts = allAccounts.map { it.account },
                            categories = categories,
                            prefs = prefs,
                            today = today,
                            onMonthOffsetChange = viewModel::setExpensesMonthOffset,
                            onBack = { navController.popBackStack() },
                            onEditTransaction = { openEditTransaction(it) },
                            onAddExpense = { openNewTransaction(TransactionType.EXPENSE) }
                        )
                    }

                    composable(WalletRoutes.BUDGETS) {
                        val budgetStatuses by viewModel.budgetStatuses.collectAsStateWithLifecycle()
                        BudgetsScreen(
                            statuses = budgetStatuses,
                            categories = categories,
                            accounts = activeAccounts.map { it.account },
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onSaveBudget = viewModel::saveBudget,
                            onDeleteBudget = viewModel::deleteBudget
                        )
                    }

                    composable(WalletRoutes.GOALS) {
                        val goalProgressList by viewModel.goalProgressList.collectAsStateWithLifecycle()
                        SavingsGoalsScreen(
                            goals = goalProgressList,
                            accounts = activeAccounts.map { it.account },
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onSaveGoal = viewModel::saveGoal,
                            onDeleteGoal = viewModel::deleteGoal,
                            onContribute = viewModel::contributeGoal
                        )
                    }

                    composable(WalletRoutes.RECURRING) {
                        val recurringRules by viewModel.recurringRules.collectAsStateWithLifecycle()
                        RecurringScreen(
                            rules = recurringRules,
                            accounts = activeAccounts.map { it.account },
                            categories = categories,
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onSaveRule = viewModel::saveRecurringRule,
                            onDeleteRule = viewModel::deleteRecurringRule,
                            onSkipNext = viewModel::skipNextRecurring,
                            onProcessDueNow = viewModel::processDueRecurringNow
                        )
                    }

                    composable(WalletRoutes.CALENDAR) {
                        val analyticsTxs by viewModel.analyticsTransactions.collectAsStateWithLifecycle()
                        val recurringRules by viewModel.recurringRules.collectAsStateWithLifecycle()
                        val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle()
                        FinancialCalendarScreen(
                            transactions = analyticsTxs,
                            recurringRules = recurringRules,
                            accounts = allAccounts.map { it.account },
                            categories = categories,
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onAddOnDate = { d -> openNewTransaction(TransactionType.EXPENSE, date = d) },
                            onEditTransaction = { openEditTransaction(it) }
                        )
                    }

                    composable(WalletRoutes.IMPORT_EXPORT) {
                        val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle()
                        val analyticsTxs by viewModel.analyticsTransactions.collectAsStateWithLifecycle()
                        val importBatches by viewModel.importBatches.collectAsStateWithLifecycle()
                        ImportExportScreen(
                            accounts = allAccounts.map { it.account },
                            categories = categories,
                            allTransactions = analyticsTxs,
                            importBatches = importBatches,
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onCommitCsvImport = viewModel::commitCsvImport,
                            onUndoBatch = viewModel::undoImportBatch,
                            onImportJsonBytes = viewModel::importJsonBytes,
                            onExportCsv = viewModel::exportCsvToUri,
                            onExportJson = viewModel::exportJsonToUri,
                            onExportPdf = viewModel::exportPdfToUri
                        )
                    }

                    composable(WalletRoutes.BACKUPS) {
                        val backups by viewModel.backups.collectAsStateWithLifecycle()
                        BackupRestoreScreen(
                            backups = backups,
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onCreateBackup = viewModel::createBackup,
                            onInspectBackupBytes = { bytes, pass -> viewModel.backupRepo.inspectBackupBytes(bytes, pass) },
                            onRestoreBackup = viewModel::restoreBackup,
                            onSetSchedule = viewModel::setBackupSchedule,
                            onSetFolderUri = { scope.launch { viewModel.prefsRepo.setBackupFolderUri(it) } },
                            onSetRetention = { scope.launch { viewModel.prefsRepo.setBackupRetention(it) } }
                        )
                    }

                    composable(WalletRoutes.CLOUD_SYNC) {
                        val cloudSyncState by viewModel.cloudSyncState.collectAsStateWithLifecycle()
                        CloudSyncScreen(
                            prefs = prefs,
                            uiState = cloudSyncState,
                            onBack = { navController.popBackStack() },
                            onSavePassphrase = viewModel::saveCloudSyncPassphrase,
                            onSyncNow = viewModel::triggerCloudSync,
                            onConsumeConsentIntent = viewModel::consumePendingConsentIntent,
                            onDriveConsentResult = viewModel::onDriveConsentResult,
                            onSetSyncMode = viewModel::setCloudSyncMode,
                            onDisconnect = viewModel::disconnectCloudSync,
                            onDeleteCloudCopy = viewModel::requestDeleteCloudCopy
                        )
                    }

                    composable(WalletRoutes.RECEIPT_SCANNER) {
                        ReceiptScannerScreen(
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onUseReviewedReceipt = { merch, amt, date, path ->
                                navController.popBackStack()
                                openNewTransaction(
                                    type = TransactionType.EXPENSE,
                                    date = date,
                                    merchant = merch,
                                    amountMinor = amt,
                                    receiptPath = path
                                )
                            }
                        )
                    }

                    composable(WalletRoutes.EXTRAS) {
                        val analyticsTxs by viewModel.analyticsTransactions.collectAsStateWithLifecycle()
                        val splitsByTxId by viewModel.allSplitsByTxId.collectAsStateWithLifecycle()
                        val budgetStatuses by viewModel.budgetStatuses.collectAsStateWithLifecycle()
                        val recurringRules by viewModel.recurringRules.collectAsStateWithLifecycle()
                        val reimbursables by viewModel.reimbursables.collectAsStateWithLifecycle()
                        val debts by viewModel.debts.collectAsStateWithLifecycle()
                        val auditIssues by viewModel.ledgerAuditIssues.collectAsStateWithLifecycle()
                        PersonalisationExtrasScreen(
                            transactions = analyticsTxs,
                            categories = categories,
                            splitsByTxId = splitsByTxId,
                            budgets = budgetStatuses,
                            recurringRules = recurringRules,
                            reimbursables = reimbursables,
                            debts = debts,
                            templates = templates,
                            auditIssues = auditIssues,
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onSaveDebt = viewModel::saveDebt,
                            onDeleteDebt = viewModel::deleteDebt,
                            onToggleReimbursed = viewModel::toggleReimbursed,
                            onDeleteTemplate = viewModel::deleteTemplate,
                            onEditTransaction = { openEditTransaction(it) },
                            onUpdateReceiptPath = { tx, newPath ->
                                scope.launch {
                                    val splits = viewModel.walletRepo.getSplitsForTransaction(tx.id)
                                    viewModel.saveTransaction(tx.copy(receiptPath = newPath), splits, null, false, tx.categoryId)
                                }
                            },
                            onRefreshAudit = viewModel::refreshLedgerAudit,
                            onRepairBrokenCategory = viewModel::repairBrokenCategoryLink
                        )
                    }

                    composable(WalletRoutes.APPEARANCE) {
                        AppearanceScreen(
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onSetThemeMode = { scope.launch { viewModel.prefsRepo.setThemeMode(it); WalletWidgetRefresher.refreshAll(viewModel.getApplication()) } },
                            onSetAccent = { scope.launch { viewModel.prefsRepo.setAccentPreset(it); WalletWidgetRefresher.refreshAll(viewModel.getApplication()) } },
                            onSetDynamicColors = { scope.launch { viewModel.prefsRepo.setDynamicColors(it) } },
                            onSetDensity = { scope.launch { viewModel.prefsRepo.setDensityMode(it) } },
                            onSetAppIcon = { scope.launch { viewModel.prefsRepo.setAppIcon(it) } },
                            onSetAnimation = { scope.launch { viewModel.prefsRepo.setAnimationIntensity(it) } },
                            onSetHaptics = { scope.launch { viewModel.prefsRepo.setHapticsEnabled(it) } }
                        )
                    }

                    composable(WalletRoutes.SETTINGS) {
                        SettingsScreen(
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onSetName = { scope.launch { viewModel.prefsRepo.setUserName(it) } },
                            onSetGreeting = { scope.launch { viewModel.prefsRepo.setGreeting(it) } },
                            onSetCurrency = { scope.launch { viewModel.prefsRepo.setDefaultCurrency(it) } },
                            onSetSymbolPos = { scope.launch { viewModel.prefsRepo.setCurrencySymbolPosition(it) } },
                            onSetDecimalSep = { scope.launch { viewModel.prefsRepo.setDecimalSeparator(it) } },
                            onSetUse24h = { scope.launch { viewModel.prefsRepo.setUse24Hour(it) } },
                            onSetWeekStartsMonday = { scope.launch { viewModel.prefsRepo.setWeekStartsMonday(it) } },
                            onSetFinMonthStart = { scope.launch { viewModel.prefsRepo.setFinancialMonthStart(it) } },
                            onSetSalaryDay = { scope.launch { viewModel.prefsRepo.setSalaryDay(it) } },
                            onSetOnlineRates = { scope.launch { viewModel.prefsRepo.setOnlineExchangeRatesEnabled(it) } },
                            onOpenCloudSync = { navController.navigate(WalletRoutes.CLOUD_SYNC) },
                            onOpenUpdates = { navController.navigate(WalletRoutes.UPDATES) },
                            onOpenPrivacy = { navController.navigate(WalletRoutes.PRIVACY) }
                        )
                    }

                    composable(WalletRoutes.PRIVACY) {
                        SecurityPrivacyScreen(
                            prefs = prefs,
                            onBack = { navController.popBackStack() },
                            onSetBiometric = { scope.launch { viewModel.prefsRepo.setBiometricLock(it) } },
                            onSetPin = { h, s -> scope.launch { viewModel.prefsRepo.setPin(h, s) } },
                            onClearPin = { scope.launch { viewModel.prefsRepo.clearPin() } },
                            onSetAutoLockMinutes = { scope.launch { viewModel.prefsRepo.setAutoLockMinutes(it) } },
                            onSetHideBalances = { scope.launch { viewModel.prefsRepo.setPrivacyHideBalances(it); WalletWidgetRefresher.refreshAll(viewModel.getApplication()) } },
                            onSetHideWidgetAmounts = { scope.launch { viewModel.prefsRepo.setHideWidgetAmounts(it); WalletWidgetRefresher.refreshAll(viewModel.getApplication()) } },
                            onSetScreenshotProtection = { scope.launch { viewModel.prefsRepo.setScreenshotProtection(it) } },
                            onSetPrivateNotifications = { scope.launch { viewModel.prefsRepo.setPrivateNotifications(it) } }
                        )
                    }

                    composable(WalletRoutes.UPDATES) {
                        val updatesState by viewModel.updatesState.collectAsStateWithLifecycle()
                        AppUpdatesScreen(
                            prefs = prefs,
                            uiState = updatesState,
                            onBack = { navController.popBackStack() },
                            onCheckNow = { viewModel.checkForUpdates(silent = false) },
                            onDownloadAndInstall = viewModel::downloadAndInstallUpdate,
                            onSkipVersion = { code -> scope.launch { viewModel.prefsRepo.setSkippedVersionCode(code) } },
                            onRemindLater = { scope.launch { viewModel.prefsRepo.setRemindLaterUntil(System.currentTimeMillis() + 3L * 24 * 60 * 60 * 1000L) } },
                            onSetAutoCheck = { scope.launch { viewModel.prefsRepo.setAutoCheckUpdates(it) } },
                            onSetInterval = { interval -> viewModel.syncUpdateSchedule(interval, prefs.allowMobileDataUpdate) },
                            onSetCheckOnOpen = { scope.launch { viewModel.prefsRepo.setCheckUpdatesOnOpen(it) } },
                            onSetAutoDownloadWifi = { scope.launch { viewModel.prefsRepo.setAutoDownloadWifi(it) } },
                            onSetAllowMobileData = { scope.launch { viewModel.prefsRepo.setAllowMobileDataUpdate(it) } },
                            onSetNotifyOnUpdate = { scope.launch { viewModel.prefsRepo.setNotifyOnUpdate(it) } },
                            onSetReleaseChannel = { scope.launch { viewModel.prefsRepo.setReleaseChannel(it) } }
                        )
                    }
                }

                if (!isTabletOrLandscape && showTopLevelNav) {
                    WalletFloatingBottomBar(
                        currentRoute = currentRoute,
                        pendingCapturesCount = pendingCapturesCount,
                        onSelectRoute = { navigateTop(it) },
                        onQuickAddClick = { openNewTransaction(TransactionType.EXPENSE) },
                        onQuickAddLongPress = { showQuickActionsSheet = true },
                        modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter)
                    )
                }
            }
        }
    }

    if (showQuickActionsSheet) {
        QuickAddActionsSheet(
            onAction = { action ->
                when (action) {
                    QuickAddAction.EXPENSE -> openNewTransaction(TransactionType.EXPENSE)
                    QuickAddAction.INCOME -> openNewTransaction(TransactionType.INCOME)
                    QuickAddAction.TRANSFER -> openNewTransaction(TransactionType.TRANSFER)
                    QuickAddAction.REVIEW_CAPTURED -> navController.navigate(WalletRoutes.AUTO_CAPTURE)
                    QuickAddAction.SCAN_RECEIPT -> navController.navigate(WalletRoutes.RECEIPT_SCANNER)
                }
            },
            onDismiss = { showQuickActionsSheet = false }
        )
    }

    if (showEditorSheet) {
        TransactionEditorSheet(
            initialType = editorInitialType,
            editingTransaction = editingTx,
            initialSplits = editingSplits,
            prefillDate = prefillDate,
            prefillMerchant = prefillMerchant,
            prefillAmountMinor = prefillAmountMinor,
            prefillReceiptPath = prefillReceiptPath,
            accounts = activeAccounts,
            categories = categories,
            templates = templates,
            recentMerchants = recentMerchants,
            prefs = prefs,
            onSuggestCategory = { merch, amt, type, accId ->
                viewModel.walletRepo.suggestCategoryFor(merch, "", amt, type, accId, null)
            },
            onOpenReceiptScanner = {
                showEditorSheet = false
                navController.navigate(WalletRoutes.RECEIPT_SCANNER)
            },
            onSave = viewModel::saveTransaction,
            onDuplicate = viewModel::duplicateTransaction,
            onDelete = viewModel::deleteTransaction,
            onDismiss = { showEditorSheet = false }
        )
    }

    if (showWhatsNew) {
        AlertDialog(
            onDismissRequest = viewModel::dismissWhatsNew,
            containerColor = WalletTheme.colors.card,
            title = { Text("What's New in Wallet ${BuildConfig.VERSION_NAME}", color = WalletTheme.colors.textPrimary) },
            text = {
                Text(
                    "Your database and settings were upgraded safely. Wallet 3.0 brings unified accounting for transfers, fees, and split transactions, idempotent bank auto-capture, isolated per-account balance trends, faster no-scroll expense entry, selectable monthly reports, local receipt gallery, ledger audit, and uncapped multi-page PDF reports — completely free forever.",
                    color = WalletTheme.colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissWhatsNew) {
                    Text("Got it", color = WalletTheme.colors.accent)
                }
            }
        )
    }

    // In-app pending capture confirmation pop-up (only when unlocked & no modal/Auto Capture screen is active)
    val promptState = remember(
        capturedNotifications,
        sessionSnoozedCaptureIds,
        reviewingCapture,
        linkingCapture,
        showEditorSheet,
        showWhatsNew,
        currentRoute
    ) {
        if (reviewingCapture != null ||
            linkingCapture != null ||
            showEditorSheet ||
            showWhatsNew ||
            currentRoute == WalletRoutes.AUTO_CAPTURE
        ) {
            null
        } else {
            PendingCaptureQueue.nextPromptState(
                captures = capturedNotifications,
                snoozedIds = sessionSnoozedCaptureIds,
                isAppLocked = false
            )
        }
    }

    promptState?.let { ps ->
        val accountsById = remember(activeAccounts) { activeAccounts.associate { it.account.id to it.account } }
        val categoriesById = remember(categories) { categories.associateBy { it.id } }
        val bankAppsByPkg = remember(bankApps) { bankApps.associateBy { it.packageName } }
        val item = ps.current
        val eligibility = remember(item, accountsById) {
            CaptureRepository.evaluateBulkApproveEligibility(item, accountsById)
        }
        val sourceAppName = bankAppsByPkg[item.packageName]?.displayName
            ?: BankPackageRegistry.primaryLabel(item.packageName)
            ?: item.packageName

        PendingCapturePromptSheet(
            promptState = ps,
            canDirectApprove = eligibility.eligible,
            blockedReason = eligibility.takeIf { !it.eligible }?.reason,
            suggestedAccountName = item.targetAccountId?.let { accountsById[it]?.name },
            suggestedCategoryName = item.suggestedCategoryId?.let { categoriesById[it]?.name },
            sourceAppName = sourceAppName,
            use24HourTime = prefs.use24HourTime,
            moneyConfig = prefs.moneyFormatConfig(respectPrivacy = false),
            onApprove = {
                viewModel.approveCapture(
                    id = item.id,
                    accId = item.targetAccountId,
                    catId = item.suggestedCategoryId,
                    merchant = item.merchant,
                    amountMinor = item.amountMinor,
                    type = item.parsedType
                )
            },
            onEdit = { reviewingCapture = item },
            onReject = { viewModel.rejectCapture(item.id) },
            onLater = { viewModel.snoozeCaptureForSession(item.id) }
        )
    }

    reviewingCapture?.let { cap ->
        EditApproveCaptureSheet(
            item = cap,
            accounts = activeAccounts.map { it.account },
            categories = categories,
            onConfirm = { accId, catId, merch, amt, type, targetAccId, targetAmt, feeMinor ->
                viewModel.approveCapture(cap.id, accId, catId, merch, amt, type, targetAccId, targetAmt, feeMinor)
                reviewingCapture = null
            },
            onReject = {
                viewModel.rejectCapture(cap.id)
                reviewingCapture = null
            },
            onLinkExisting = {
                reviewingCapture = null
                linkingCapture = cap
            },
            onDismiss = { reviewingCapture = null }
        )
    }

    linkingCapture?.let { cap ->
        LinkCaptureToExistingSheet(
            recentTransactions = recentTransactions,
            moneyConfig = prefs.moneyFormatConfig(respectPrivacy = false),
            onSelectTransaction = { tx ->
                viewModel.linkCaptureToExisting(cap.id, tx.id)
                linkingCapture = null
            },
            onDismiss = { linkingCapture = null }
        )
    }
}
