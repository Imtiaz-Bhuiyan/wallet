package app.imtiaz.wallet

import android.app.Notification
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.data.repository.CaptureRepository
import app.imtiaz.wallet.domain.*
import app.imtiaz.wallet.service.CaptureNotificationActionReceiver
import app.imtiaz.wallet.service.WalletNotifications
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Comprehensive verification tests for:
 * 1. Actionable per-capture notifications, Approve/Edit/Reject safety & idempotency, private redaction,
 *    deep links, and pending-review pop-up queue (oldest-first, Later snooze, lock-screen safety).
 * 2. Dedicated Monthly Expenses screen exact reconciliation with Home (splits, transfer fees,
 *    multi-currency separation, custom financial-month start day).
 * 3. Edition-specific manifest safety (Standard vs Auto Capture).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UxImprovementsVerificationTest {

    private lateinit var context: Context
    private lateinit var app: WalletApplication
    private lateinit var db: WalletDatabase
    private lateinit var captureRepo: CaptureRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        app = context as WalletApplication
        db = Room.inMemoryDatabaseBuilder(context, WalletDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        captureRepo = CaptureRepository(db)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun perCaptureNotificationIds_areDistinctAndHaveExactThreeActionsAndPrivateRedaction() {
        val id1 = WalletNotifications.captureNotificationId(101L)
        val id2 = WalletNotifications.captureNotificationId(102L)
        val id3 = WalletNotifications.captureNotificationId(999L)
        assertThat(setOf(id1, id2, id3)).hasSize(3)

        val safeCapture = CapturedNotificationEntity(
            id = 42L,
            status = CaptureStatus.PENDING,
            notificationKey = "k42",
            packageName = "ee.lhv.app",
            parsedType = TransactionType.EXPENSE,
            amountMinor = 1250L,
            currencyCode = "EUR",
            merchant = "Rimi",
            timestampEpochMs = 1_765_800_000_000L,
            targetAccountId = 1L,
            suggestedCategoryId = 2L
        )

        val publicNotif = WalletNotifications.buildCaptureReviewNotification(
            context = context,
            capture = safeCapture,
            canDirectApprove = true,
            suggestedAccountName = "Main Bank",
            suggestedCategoryName = "Groceries",
            sourceAppName = "LHV",
            reviewReason = null,
            privateMode = false,
            moneyConfig = MoneyFormatConfig()
        )
        assertThat(publicNotif.extras.getString(Notification.EXTRA_TITLE)).isEqualTo("Approve €12.50 at Rimi?")
        assertThat(publicNotif.extras.getString(Notification.EXTRA_TEXT)).contains("Main Bank")
        assertThat(publicNotif.extras.getString(Notification.EXTRA_TEXT)).contains("Groceries")
        assertThat(publicNotif.actions.map { it.title.toString() }).containsExactly("Approve", "Edit", "Reject").inOrder()

        // Lock-screen public version must never expose merchant or amount
        assertThat(publicNotif.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        assertThat(publicNotif.publicVersion).isNotNull()
        val lockTitle = publicNotif.publicVersion.extras.getString(Notification.EXTRA_TITLE).orEmpty()
        val lockText = publicNotif.publicVersion.extras.getString(Notification.EXTRA_TEXT).orEmpty()
        assertThat(lockTitle).doesNotContain("Rimi")
        assertThat(lockTitle).doesNotContain("12.50")
        assertThat(lockText).doesNotContain("Rimi")
        assertThat(lockText).doesNotContain("12.50")

        // Notification body tap deep-links directly to this specific capture ID
        val bodyIntent = shadowOf(publicNotif.contentIntent).savedIntent
        assertThat(bodyIntent.dataString).isEqualTo("wallet://open/capture/42")

        // Edit action deep-links directly to this specific capture ID
        val editIntent = shadowOf(publicNotif.actions[1].actionIntent).savedIntent
        assertThat(editIntent.dataString).isEqualTo("wallet://open/capture/42")

        // Approve action uses broadcast on Auto Capture edition when safe, and Activity deep link when unsafe
        val approveShadow = shadowOf(publicNotif.actions[0].actionIntent)
        if (BuildConfig.AUTO_CAPTURE_ENABLED) {
            assertThat(approveShadow.isBroadcastIntent).isTrue()
            assertThat(approveShadow.savedIntent.action).isEqualTo(CaptureNotificationActionReceiver.ACTION_APPROVE_CAPTURE)
            assertThat(approveShadow.savedIntent.getLongExtra(CaptureNotificationActionReceiver.EXTRA_CAPTURE_ID, -1L)).isEqualTo(42L)
        }

        // Private mode hides merchant & amount even in the unlocked notification content
        val privateNotif = WalletNotifications.buildCaptureReviewNotification(
            context = context,
            capture = safeCapture,
            canDirectApprove = true,
            suggestedAccountName = "Main Bank",
            suggestedCategoryName = "Groceries",
            sourceAppName = "LHV",
            reviewReason = null,
            privateMode = true,
            moneyConfig = MoneyFormatConfig()
        )
        assertThat(privateNotif.extras.getString(Notification.EXTRA_TITLE).orEmpty()).doesNotContain("Rimi")
        assertThat(privateNotif.extras.getString(Notification.EXTRA_TITLE).orEmpty()).doesNotContain("12.50")
        assertThat(privateNotif.extras.getString(Notification.EXTRA_TEXT).orEmpty()).doesNotContain("Rimi")
    }

    @Test
    fun unsafeCaptureNotification_routesApproveToEditSheetInsteadOfAutoApproving() {
        val duplicateCapture = CapturedNotificationEntity(
            id = 77L,
            status = CaptureStatus.DUPLICATE,
            notificationKey = "k77",
            packageName = "ee.lhv.app",
            parsedType = TransactionType.EXPENSE,
            amountMinor = 845L,
            currencyCode = "EUR",
            merchant = "Selver",
            timestampEpochMs = 1_765_800_000_000L,
            targetAccountId = 1L,
            reason = "Possible duplicate"
        )

        val notif = WalletNotifications.buildCaptureReviewNotification(
            context = context,
            capture = duplicateCapture,
            canDirectApprove = false,
            suggestedAccountName = "Main Bank",
            suggestedCategoryName = "Groceries",
            sourceAppName = "LHV",
            reviewReason = "Possible duplicate",
            privateMode = false,
            moneyConfig = MoneyFormatConfig()
        )
        val approveShadow = shadowOf(notif.actions[0].actionIntent)
        assertThat(approveShadow.isActivityIntent).isTrue()
        assertThat(approveShadow.savedIntent.dataString).isEqualTo("wallet://open/capture/77")
        assertThat(notif.extras.getString(Notification.EXTRA_TEXT)).contains("Possible duplicate")
    }

    @Test
    fun actionReceiver_approveIsIdempotent_rejectMarksRejected_andUnsafeNeverPosts() = runBlocking {
        // Seed real app container database for receiver integration test
        val appDb = app.container.database
        appDb.autoCaptureDao().deleteAllCaptureHistory()
        appDb.transactionDao().deleteAll()
        appDb.accountDao().deleteAll()
        appDb.categoryDao().deleteAll()

        val eurAccountId = appDb.accountDao().insert(
            AccountEntity(name = "Main Bank", type = AccountType.BANK, currencyCode = "EUR", openingBalanceMinor = 500_00L)
        )
        val usdAccountId = appDb.accountDao().insert(
            AccountEntity(name = "USD Card", type = AccountType.DEBIT_CARD, currencyCode = "USD", openingBalanceMinor = 100_00L)
        )
        val grocId = appDb.categoryDao().insert(
            CategoryEntity(name = "Groceries", type = TransactionType.EXPENSE)
        )

        val receiver = CaptureNotificationActionReceiver()

        // 1. Safe capture: Approve twice -> posts ONCE (strictly idempotent)
        val safeId = appDb.autoCaptureDao().insertCaptured(
            CapturedNotificationEntity(
                status = CaptureStatus.PENDING,
                notificationKey = "notif-safe-1",
                packageName = "ee.lhv.app",
                parsedType = TransactionType.EXPENSE,
                amountMinor = 1250L,
                currencyCode = "EUR",
                merchant = "Rimi",
                timestampEpochMs = 1_765_800_000_000L,
                targetAccountId = eurAccountId,
                suggestedCategoryId = grocId
            )
        )
        val firstApprove = receiver.handleAction(context, app, CaptureNotificationActionReceiver.ACTION_APPROVE_CAPTURE, safeId)
        val secondApprove = receiver.handleAction(context, app, CaptureNotificationActionReceiver.ACTION_APPROVE_CAPTURE, safeId)
        assertThat(firstApprove).isEqualTo(CaptureNotificationActionReceiver.ActionExecutionOutcome.APPROVED)
        assertThat(secondApprove).isEqualTo(CaptureNotificationActionReceiver.ActionExecutionOutcome.ALREADY_APPROVED)
        assertThat(appDb.transactionDao().getAllSync()).hasSize(1)

        // 2. Reject action -> marks REJECTED and does not insert a transaction
        val rejectId = appDb.autoCaptureDao().insertCaptured(
            CapturedNotificationEntity(
                status = CaptureStatus.PENDING,
                notificationKey = "notif-rej-1",
                packageName = "ee.lhv.app",
                parsedType = TransactionType.EXPENSE,
                amountMinor = 490L,
                currencyCode = "EUR",
                merchant = "Bolt",
                timestampEpochMs = 1_765_800_060_000L,
                targetAccountId = eurAccountId
            )
        )
        val rejRes = receiver.handleAction(context, app, CaptureNotificationActionReceiver.ACTION_REJECT_CAPTURE, rejectId)
        assertThat(rejRes).isEqualTo(CaptureNotificationActionReceiver.ActionExecutionOutcome.REJECTED)
        assertThat(appDb.autoCaptureDao().getCapturedById(rejectId)?.status).isEqualTo(CaptureStatus.REJECTED)
        assertThat(appDb.transactionDao().getAllSync()).hasSize(1)

        // 3. Unsafe captures (missing account, duplicate, transfer, currency conflict, NEEDS_CLARIFICATION) NEVER auto-post
        val unsafeCaptures = listOf(
            CapturedNotificationEntity(
                status = CaptureStatus.PENDING,
                notificationKey = "u-missing-acc",
                packageName = "ee.lhv.app",
                parsedType = TransactionType.EXPENSE,
                amountMinor = 1000L,
                currencyCode = "EUR",
                merchant = "MissingAcc",
                timestampEpochMs = 1_765_800_120_000L,
                targetAccountId = null
            ),
            CapturedNotificationEntity(
                status = CaptureStatus.DUPLICATE,
                notificationKey = "u-dup",
                packageName = "ee.lhv.app",
                parsedType = TransactionType.EXPENSE,
                amountMinor = 1250L,
                currencyCode = "EUR",
                merchant = "Rimi",
                timestampEpochMs = 1_765_800_130_000L,
                targetAccountId = eurAccountId
            ),
            CapturedNotificationEntity(
                status = CaptureStatus.PENDING,
                notificationKey = "u-transfer",
                packageName = "ee.lhv.app",
                parsedType = TransactionType.TRANSFER,
                amountMinor = 5000L,
                currencyCode = "EUR",
                merchant = "Vault move",
                timestampEpochMs = 1_765_800_140_000L,
                targetAccountId = eurAccountId
            ),
            CapturedNotificationEntity(
                status = CaptureStatus.PENDING,
                notificationKey = "u-currency",
                packageName = "ee.lhv.app",
                parsedType = TransactionType.EXPENSE,
                amountMinor = 900L,
                currencyCode = "EUR",
                merchant = "Conflict",
                timestampEpochMs = 1_765_800_150_000L,
                targetAccountId = usdAccountId
            ),
            CapturedNotificationEntity(
                status = CaptureStatus.NEEDS_CLARIFICATION,
                notificationKey = "u-clarify",
                packageName = "ee.lhv.app",
                parsedType = TransactionType.EXPENSE,
                amountMinor = 700L,
                currencyCode = "EUR",
                merchant = "Clarify",
                timestampEpochMs = 1_765_800_160_000L,
                targetAccountId = eurAccountId
            )
        )
        for (unsafe in unsafeCaptures) {
            val uid = appDb.autoCaptureDao().insertCaptured(unsafe)
            val outcome = receiver.handleAction(context, app, CaptureNotificationActionReceiver.ACTION_APPROVE_CAPTURE, uid)
            assertThat(outcome).isEqualTo(CaptureNotificationActionReceiver.ActionExecutionOutcome.REQUIRES_MANUAL_REVIEW)
        }
        // Still only the 1 safe transaction in the ledger!
        assertThat(appDb.transactionDao().getAllSync()).hasSize(1)
    }

    @Test
    fun pendingCaptureQueue_sortsOldestFirst_respectsSessionSnooze_andNeverShowsWhileLocked() {
        val cNewest = CapturedNotificationEntity(
            id = 3L,
            status = CaptureStatus.PENDING,
            notificationKey = "k3",
            packageName = "ee.lhv.app",
            parsedType = TransactionType.EXPENSE,
            amountMinor = 900L,
            merchant = "Newest",
            timestampEpochMs = 3_000L,
            createdAtEpochMs = 3_000L
        )
        val cOldest = CapturedNotificationEntity(
            id = 1L,
            status = CaptureStatus.DUPLICATE,
            notificationKey = "k1",
            packageName = "ee.lhv.app",
            parsedType = TransactionType.EXPENSE,
            amountMinor = 500L,
            merchant = "Oldest",
            timestampEpochMs = 1_000L,
            createdAtEpochMs = 1_000L
        )
        val cMiddle = CapturedNotificationEntity(
            id = 2L,
            status = CaptureStatus.NEEDS_CLARIFICATION,
            notificationKey = "k2",
            packageName = "ee.lhv.app",
            parsedType = TransactionType.EXPENSE,
            amountMinor = 700L,
            merchant = "Middle",
            timestampEpochMs = 2_000L,
            createdAtEpochMs = 2_000L
        )
        val cAlreadyApproved = CapturedNotificationEntity(
            id = 4L,
            status = CaptureStatus.APPROVED,
            notificationKey = "k4",
            packageName = "ee.lhv.app",
            parsedType = TransactionType.EXPENSE,
            amountMinor = 400L,
            merchant = "Done",
            timestampEpochMs = 500L,
            createdAtEpochMs = 500L
        )

        val all = listOf(cNewest, cAlreadyApproved, cMiddle, cOldest)

        // Never shows before unlock
        assertThat(PendingCaptureQueue.nextPromptState(all, emptySet(), isAppLocked = true)).isNull()

        // Shows oldest first ("1 of 3")
        val first = PendingCaptureQueue.nextPromptState(all, emptySet(), isAppLocked = false)!!
        assertThat(first.current.id).isEqualTo(1L)
        assertThat(first.position).isEqualTo(1)
        assertThat(first.totalWaiting).isEqualTo(3)

        // Tapping "Later" snoozes only in memory for this session -> advances to Middle ("1 of 2")
        val afterFirstSnooze = PendingCaptureQueue.nextPromptState(all, setOf(1L), isAppLocked = false)!!
        assertThat(afterFirstSnooze.current.id).isEqualTo(2L)
        assertThat(afterFirstSnooze.totalWaiting).isEqualTo(2)
        assertThat(cOldest.status).isEqualTo(CaptureStatus.DUPLICATE) // unchanged!

        // Snoozing all 3 hides pop-up for current session
        assertThat(PendingCaptureQueue.nextPromptState(all, setOf(1L, 2L, 3L), isAppLocked = false)).isNull()

        // Re-opening app later clears session snooze -> Oldest re-appears
        val nextSession = PendingCaptureQueue.nextPromptState(all, emptySet(), isAppLocked = false)!!
        assertThat(nextSession.current.id).isEqualTo(1L)
    }

    @Test
    fun walletDeepLink_parsesSpecificCaptureIdAndExpensesRouteSafely() {
        assertThat(WalletDeepLink.parse("capture/42")).isEqualTo(WalletDeepLink.ReviewCapture(42L))
        assertThat(WalletDeepLink.parse("/capture/9876/")).isEqualTo(WalletDeepLink.ReviewCapture(9876L))
        assertThat(WalletDeepLink.parse("capture/invalid")).isEqualTo(WalletDeepLink.AutoCaptureInbox)
        assertThat(WalletDeepLink.parse("capture/-5")).isEqualTo(WalletDeepLink.AutoCaptureInbox)
        assertThat(WalletDeepLink.parse("expenses")).isEqualTo(WalletDeepLink.Expenses)
        assertThat(WalletDeepLink.parse("autocapture")).isEqualTo(WalletDeepLink.AutoCaptureInbox)
        assertThat(WalletDeepLink.parse(null)).isNull()
    }

    @Test
    fun expensesMonthEngine_reconcilesExactlyWithHome_handlesSplitsTransferFeesCustomMonthAndMultiCurrency() {
        val zone = ZoneId.of("Europe/Tallinn")
        // Today = 20 Dec 2026, financial month starts on day 15 -> current financial month is 15 Dec 2026 .. 14 Jan 2027
        val today = LocalDate.of(2026, 12, 20)
        val (curStart, curEnd) = ExpensesMonthEngine.financialMonthBounds(today, financialMonthStartDay = 15, monthOffset = 0)
        val (homeStart, homeEnd) = BalanceAndBudgetEngine.periodBounds(BudgetPeriod.MONTHLY, today, financialMonthStartDay = 15)
        assertThat(curStart).isEqualTo(homeStart)
        assertThat(curEnd).isEqualTo(homeEnd)
        assertThat(curStart).isEqualTo(LocalDate.of(2026, 12, 15))
        assertThat(curEnd).isEqualTo(LocalDate.of(2027, 1, 14))

        val (prevStart, prevEnd) = ExpensesMonthEngine.financialMonthBounds(today, financialMonthStartDay = 15, monthOffset = -1)
        assertThat(prevStart).isEqualTo(LocalDate.of(2026, 11, 15))
        assertThat(prevEnd).isEqualTo(LocalDate.of(2026, 12, 14))

        val eurBank = AccountEntity(id = 1L, name = "Main Bank", currencyCode = "EUR")
        val eurCash = AccountEntity(id = 2L, name = "Cash", currencyCode = "EUR")
        val usdCard = AccountEntity(id = 3L, name = "USD Card", currencyCode = "USD")
        val groc = CategoryEntity(id = 10L, name = "Groceries", type = TransactionType.EXPENSE)
        val dining = CategoryEntity(id = 11L, name = "Dining", type = TransactionType.EXPENSE)

        fun ts(date: LocalDate, hour: Int = 12): Long =
            date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

        val txs = listOf(
            // 1. Regular EUR expense inside current financial month: €18.40
            TransactionEntity(id = 1L, type = TransactionType.EXPENSE, amountMinor = 18_40L, currencyCode = "EUR", accountId = 1L, categoryId = 10L, merchant = "Rimi", timestampEpochMs = ts(LocalDate.of(2026, 12, 18))),
            // 2. Split EUR expense (€50.00 = €30 Groceries + €20 Dining) — must count ONCE (€50.00)
            TransactionEntity(id = 2L, type = TransactionType.EXPENSE, amountMinor = 50_00L, currencyCode = "EUR", accountId = 1L, categoryId = 10L, merchant = "Prisma", timestampEpochMs = ts(LocalDate.of(2026, 12, 19))),
            // 3. Internal EUR transfer €200 with €1.50 fee -> principal €200 EXCLUDED, fee €1.50 INCLUDED once
            TransactionEntity(id = 3L, type = TransactionType.TRANSFER, amountMinor = 200_00L, currencyCode = "EUR", accountId = 1L, targetAccountId = 2L, targetAmountMinor = 200_00L, targetCurrencyCode = "EUR", transferFeeMinor = 1_50L, merchant = "Top up", timestampEpochMs = ts(LocalDate.of(2026, 12, 19), 15)),
            // 4. EUR income €1000 -> EXCLUDED from expenses
            TransactionEntity(id = 4L, type = TransactionType.INCOME, amountMinor = 1000_00L, currencyCode = "EUR", accountId = 1L, merchant = "Salary", timestampEpochMs = ts(LocalDate.of(2026, 12, 16))),
            // 5. USD expense $40.00 inside same month -> must NOT be added to EUR total
            TransactionEntity(id = 5L, type = TransactionType.EXPENSE, amountMinor = 40_00L, currencyCode = "USD", accountId = 3L, categoryId = 11L, merchant = "NYC Diner", timestampEpochMs = ts(LocalDate.of(2026, 12, 17))),
            // 6. Prior financial month EUR expense (14 Dec) -> EXCLUDED from current month, INCLUDED in offset -1
            TransactionEntity(id = 6L, type = TransactionType.EXPENSE, amountMinor = 75_00L, currencyCode = "EUR", accountId = 1L, categoryId = 10L, merchant = "Selver", timestampEpochMs = ts(LocalDate.of(2026, 12, 14), 20))
        )
        val splits = mapOf(
            2L to listOf(
                TransactionSplitEntity(id = 1L, transactionId = 2L, categoryId = 10L, amountMinor = 30_00L),
                TransactionSplitEntity(id = 2L, transactionId = 2L, categoryId = 11L, amountMinor = 20_00L)
            )
        )

        // Exact Home formula check: €18.40 + €50.00 + €1.50 = €69.90
        val (homeStartMs, homeEndExclMs) = BalanceAndBudgetEngine.halfOpenRangeEpochMs(homeStart, homeEnd, zone)
        val homeMonthExpense = txs
            .filter { it.currencyCode.equals("EUR", true) && it.timestampEpochMs >= homeStartMs && it.timestampEpochMs < homeEndExclMs }
            .sumOf { AccountingEngine.spendingForTransaction(it) }
        assertThat(homeMonthExpense).isEqualTo(69_90L)

        // Expenses page unfiltered EUR summary MUST equal Home bit-for-bit
        val eurSummary = ExpensesMonthEngine.compute(
            transactions = txs,
            splitsByTxId = splits,
            categoriesById = listOf(groc, dining).associateBy { it.id },
            accountsById = listOf(eurBank, eurCash, usdCard).associateBy { it.id },
            startDate = curStart,
            endDate = curEnd,
            defaultCurrency = "EUR",
            today = today,
            zoneId = zone
        )
        assertThat(eurSummary.totalExpensesMinor).isEqualTo(homeMonthExpense)
        assertThat(eurSummary.transferFeesMinor).isEqualTo(1_50L)
        assertThat(eurSummary.transferFeeCount).isEqualTo(1)
        assertThat(eurSummary.availableCurrencies).containsExactly("EUR", "USD").inOrder()

        // Category breakdown sums identically to totalExpensesMinor (Groceries €48.40 + Dining €20.00 + Transfer Fees €1.50)
        assertThat(eurSummary.categoryBreakdown.sumOf { it.amountMinor }).isEqualTo(69_90L)
        assertThat(eurSummary.categoryBreakdown.first { it.categoryId == 10L }.amountMinor).isEqualTo(48_40L)
        assertThat(eurSummary.categoryBreakdown.first { it.categoryId == 11L }.amountMinor).isEqualTo(20_00L)
        assertThat(eurSummary.categoryBreakdown.first { it.isTransferFeeBucket }.amountMinor).isEqualTo(1_50L)

        // Transactions sorted newest first, and transfer displays fee €1.50 (NOT €200 principal)
        assertThat(eurSummary.transactions.map { it.transaction.id }).containsExactly(3L, 2L, 1L).inOrder()
        assertThat(eurSummary.transactions.first { it.transaction.id == 3L }.displayedExpenseMinor).isEqualTo(1_50L)

        // Category filter for Dining isolates ONLY the €20.00 split portion of tx #2
        val diningOnly = ExpensesMonthEngine.compute(
            transactions = txs,
            splitsByTxId = splits,
            categoriesById = listOf(groc, dining).associateBy { it.id },
            accountsById = listOf(eurBank, eurCash, usdCard).associateBy { it.id },
            startDate = curStart,
            endDate = curEnd,
            defaultCurrency = "EUR",
            categoryIdFilter = 11L,
            today = today,
            zoneId = zone
        )
        assertThat(diningOnly.totalExpensesMinor).isEqualTo(20_00L)
        assertThat(diningOnly.transactions).hasSize(1)
        assertThat(diningOnly.transactions.first().displayedExpenseMinor).isEqualTo(20_00L)

        // Switching currency to USD shows ONLY the $40.00 expense
        val usdSummary = ExpensesMonthEngine.compute(
            transactions = txs,
            splitsByTxId = splits,
            categoriesById = listOf(groc, dining).associateBy { it.id },
            accountsById = listOf(eurBank, eurCash, usdCard).associateBy { it.id },
            startDate = curStart,
            endDate = curEnd,
            defaultCurrency = "EUR",
            selectedCurrency = "USD",
            today = today,
            zoneId = zone
        )
        assertThat(usdSummary.totalExpensesMinor).isEqualTo(40_00L)
        assertThat(usdSummary.transactions.map { it.transaction.id }).containsExactly(5L)

        // Previous financial month (offset -1) captures 14 Dec (€75.00)
        val prevSummary = ExpensesMonthEngine.compute(
            transactions = txs,
            splitsByTxId = splits,
            categoriesById = listOf(groc, dining).associateBy { it.id },
            accountsById = listOf(eurBank, eurCash, usdCard).associateBy { it.id },
            startDate = prevStart,
            endDate = prevEnd,
            defaultCurrency = "EUR",
            today = today,
            zoneId = zone
        )
        assertThat(prevSummary.totalExpensesMinor).isEqualTo(75_00L)
        assertThat(prevSummary.transactions.map { it.transaction.id }).containsExactly(6L)
    }

    @Test
    fun mergedManifest_matchesEditionSafetyInvariants() {
        @Suppress("DEPRECATION")
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            android.content.pm.PackageManager.GET_SERVICES or android.content.pm.PackageManager.GET_RECEIVERS
        )
        val services = pkgInfo.services.orEmpty()
        val receivers = pkgInfo.receivers.orEmpty()

        val hasListener = services.any { it.name.endsWith("WalletNotificationListenerService") }
        val actionReceiver = receivers.firstOrNull { it.name.endsWith("CaptureNotificationActionReceiver") }

        if (BuildConfig.AUTO_CAPTURE_ENABLED) {
            assertThat(hasListener).isTrue()
            assertThat(actionReceiver).isNotNull()
            assertThat(actionReceiver!!.exported).isFalse()
        } else {
            assertThat(hasListener).isFalse()
            assertThat(actionReceiver).isNull()
        }
    }
}
