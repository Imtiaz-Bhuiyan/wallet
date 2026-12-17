package app.imtiaz.wallet

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.BankAppConfigEntity
import app.imtiaz.wallet.core.database.entity.BudgetEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.model.BudgetPeriod
import app.imtiaz.wallet.core.model.CaptureMode
import app.imtiaz.wallet.core.model.MoneyFormatConfig
import app.imtiaz.wallet.core.model.PaymentMethod
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.domain.AccountWithBalance
import app.imtiaz.wallet.domain.BackupEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class WalletInstrumentedUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun navigateMajorScreensInDarkAndLightModesAndCaptureScreenshots() {
        waitForContentDescription("Add transaction")
        seedSyntheticShowcaseData()
        composeRule.waitForIdle()
        Thread.sleep(600)
        captureDeviceScreenshot("01_home_dark")

        // Open Add Transaction bottom sheet
        composeRule.onNodeWithContentDescription("Add transaction").performClick()
        waitForText("New Transaction")
        captureDeviceScreenshot("02_add_transaction_dark")

        // Dismiss modal bottom sheet cleanly via system back
        androidx.test.espresso.Espresso.pressBack()
        waitForContentDescription("Activity")

        // Activity screen
        composeRule.onNodeWithContentDescription("Activity").performClick()
        waitForText("Activity")
        captureDeviceScreenshot("03_activity_dark")

        // Analytics screen
        composeRule.onNodeWithContentDescription("Analytics").performClick()
        waitForText("Analytics")
        captureDeviceScreenshot("04_analytics_dark")

        // More hub (grouped by Daily Tools, Planning & Reports, Automation, Data & Sync, Settings)
        composeRule.onNodeWithContentDescription("More").performClick()
        waitForText("DAILY TOOLS")
        captureDeviceScreenshot("05_more_dark")

        // Scroll past Auto Capture to Local Backups so Auto Capture sits well above the floating bottom nav bar
        composeRule.onAllNodes(hasScrollToNodeAction()).onFirst()
            .performScrollToNode(hasText("Local Backups"))
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Auto Capture").performClick()
        waitForText("Auto Capture")
        composeRule.onAllNodes(hasScrollToNodeAction()).onFirst()
            .performScrollToNode(hasText("Parser Lab"))
        composeRule.onNodeWithText("Parser Lab").performClick()
        composeRule.waitForIdle()
        captureDeviceScreenshot("06_autocapture_dark")

        // Navigate back to More using top-bar Back button
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("More")

        // Scroll MoreHub LazyVerticalGrid to the bottom ("Preferences") so "Appearance" sits well above the floating nav bar
        composeRule.onAllNodes(hasScrollToNodeAction()).onFirst()
            .performScrollToNode(hasText("Preferences"))
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Appearance").performClick()
        waitForText("THEME MODE")
        composeRule.onNodeWithText("Light").performClick()
        composeRule.waitForIdle()
        captureDeviceScreenshot("07_appearance_light")

        // Return to More -> Home in Light Mode
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForContentDescription("Home")
        composeRule.onNodeWithContentDescription("Home").performClick()
        composeRule.waitForIdle()
        captureDeviceScreenshot("08_home_light")

        // Activity in Light Mode
        composeRule.onNodeWithContentDescription("Activity").performClick()
        composeRule.waitForIdle()
        captureDeviceScreenshot("09_activity_light")
    }

    @Test
    fun pdfExport_501Transactions_writesValidMultiPagePdfBytes() {
        val baseMs = 1_760_000_000_000L
        val txs = List(501) { i ->
            TransactionEntity(
                id = (i + 1).toLong(),
                type = if (i % 10 == 0) TransactionType.INCOME else TransactionType.EXPENSE,
                amountMinor = 10_00L,
                currencyCode = "EUR",
                accountId = 1L,
                merchant = "Synthetic Merchant #$i",
                timestampEpochMs = baseMs + i * 3_600_000L
            )
        }
        val out = java.io.ByteArrayOutputStream()
        val result = BackupEngine.writePdfReport(
            outputStream = out,
            title = "All Recorded Activity",
            periodLabel = "All Recorded Activity (501 entries)",
            currencyCode = "EUR",
            totalIncomeMinor = 510_00L,
            totalExpenseMinor = 4_500_00L,
            netSavingsMinor = -3_990_00L,
            accounts = listOf(AccountWithBalance(AccountEntity(id = 1L, name = "Main Bank"), 0L)),
            transactions = txs,
            categoryMap = emptyMap(),
            moneyConfig = MoneyFormatConfig()
        )
        val bytes = out.toByteArray()
        org.junit.Assert.assertEquals(501, result.transactionCount)
        org.junit.Assert.assertTrue("Expected >= 9 pages for 501 rows", result.pageCount >= 9)
        org.junit.Assert.assertTrue("PDF must start with %PDF-", String(bytes.take(5).toByteArray()).startsWith("%PDF-"))
    }

    @Test
    fun syntheticNotificationListener_capturesApprovedPaymentAndDropsSensitiveMessages() {
        if (!BuildConfig.AUTO_CAPTURE_ENABLED) return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val walletApp = instrumentation.targetContext.applicationContext as WalletApplication
        val db = walletApp.container.database
        val captureRepo = walletApp.container.captureRepository

        runBlocking {
            WalletDatabase.seedDefaultsIfNeeded(db)
            val mainAcc = db.accountDao().getAllAccountsSync().first()
            captureRepo.upsertBankApp(
                BankAppConfigEntity(
                    packageName = "app.imtiaz.testbanknotifier",
                    displayName = "Synthetic Bank Notifier",
                    isEnabled = true,
                    linkedAccountId = mainAcc.id,
                    expenseCaptureMode = CaptureMode.AUTO_HIGH_CONFIDENCE,
                    incomeCaptureMode = CaptureMode.REVIEW
                )
            )
        }

        // Grant POST_NOTIFICATIONS to the synthetic bank notifier on Android 13/14+ and enable Wallet's NotificationListenerService
        instrumentation.uiAutomation.executeShellCommand("pm grant app.imtiaz.testbanknotifier android.permission.POST_NOTIFICATIONS").close()
        instrumentation.uiAutomation.executeShellCommand("appops set app.imtiaz.testbanknotifier POST_NOTIFICATION allow").close()
        val comp = "${instrumentation.targetContext.packageName}/app.imtiaz.wallet.service.WalletNotificationListenerService"
        instrumentation.uiAutomation.executeShellCommand("cmd notification allow_listener $comp").close()

        // Wait up to 8 seconds for Android to bind WalletNotificationListenerService
        val bindDeadline = System.currentTimeMillis() + 8_000L
        while (!app.imtiaz.wallet.service.WalletNotificationListenerService.isConnected.value &&
            System.currentTimeMillis() < bindDeadline
        ) {
            Thread.sleep(250)
        }
        org.junit.Assert.assertTrue(
            "WalletNotificationListenerService failed to bind after cmd notification allow_listener",
            app.imtiaz.wallet.service.WalletNotificationListenerService.isConnected.value
        )

        // 1. Send OTP (must be dropped without saving) — pass --include-stopped-packages so newly installed notifier wakes on Android 14
        instrumentation.uiAutomation.executeShellCommand(
            "am broadcast --include-stopped-packages -a app.imtiaz.testbanknotifier.POST_NOTIFICATION -n app.imtiaz.testbanknotifier/.PostBankNotificationReceiver " +
                "--ei id 9001 --es title 'LHV' --es text 'Your verification code is 918273. Do not share.'"
        ).close()
        Thread.sleep(350)
        // 2. Send Declined card alert (must NOT create a ledger transaction)
        instrumentation.uiAutomation.executeShellCommand(
            "am broadcast --include-stopped-packages -a app.imtiaz.testbanknotifier.POST_NOTIFICATION -n app.imtiaz.testbanknotifier/.PostBankNotificationReceiver " +
                "--ei id 9002 --es title 'LHV' --es text 'Payment of EUR 19.99 at Wolt declined'"
        ).close()
        Thread.sleep(350)
        // 3. Send valid approved bank payment (must be captured into Room DB)
        instrumentation.uiAutomation.executeShellCommand(
            "am broadcast --include-stopped-packages -a app.imtiaz.testbanknotifier.POST_NOTIFICATION -n app.imtiaz.testbanknotifier/.PostBankNotificationReceiver " +
                "--ei id 9003 --es title 'LHV' --es text 'Card payment of EUR 12.50 at Rimi Ref:CI-TEST-300'"
        ).close()

        // Wait up to 12 seconds for real NotificationListenerService to persist the Rimi capture
        val deadline = System.currentTimeMillis() + 12_000L
        var matchedCapture = false
        while (System.currentTimeMillis() < deadline) {
            val found = runBlocking {
                db.autoCaptureDao().observeCaptured().first().any {
                    it.merchant.contains("Rimi", ignoreCase = true) && it.amountMinor == 12_50L
                }
            }
            if (found) {
                matchedCapture = true
                break
            }
            Thread.sleep(400)
        }
        org.junit.Assert.assertTrue("Real NotificationListenerService must capture synthetic €12.50 Rimi payment into Room", matchedCapture)

        val allCaptures = runBlocking { db.autoCaptureDao().observeCaptured().first() }
        org.junit.Assert.assertFalse(
            "OTP notification must NEVER be stored",
            allCaptures.any { it.merchant.contains("918273") || it.reason.contains("918273") }
        )
        val allTxs = runBlocking { db.transactionDao().getAllSync() }
        org.junit.Assert.assertFalse(
            "Declined payment must NEVER post to ledger",
            allTxs.any { it.merchant.contains("Wolt", ignoreCase = true) && it.amountMinor == 19_99L }
        )
    }

    /**
     * Populates purely synthetic demo transactions in the instrumentation test sandbox
     * so CI screenshots validate real charts, sparklines, budgets, and grouped rows.
     */
    private fun seedSyntheticShowcaseData() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as WalletApplication
        val db = app.container.database
        val repo = app.container.walletRepository
        val prefs = app.container.preferencesRepository

        runBlocking {
            WalletDatabase.seedDefaultsIfNeeded(db)
            prefs.setUserName("Alex")
            if (db.transactionDao().getAllSync().isNotEmpty()) return@runBlocking

            val accounts = db.accountDao().getAllAccountsSync()
            val mainAcc = accounts.firstOrNull { it.name == "Main Bank" } ?: accounts.first()
            val cashAcc = accounts.firstOrNull { it.name == "Cash Wallet" } ?: mainAcc
            repo.saveAccount(mainAcc.copy(openingBalanceMinor = 1_120_00L))
            if (cashAcc.id != mainAcc.id) {
                repo.saveAccount(cashAcc.copy(openingBalanceMinor = 145_00L))
            }

            val cats = db.categoryDao().getAllSync()
            fun catId(name: String, type: TransactionType) =
                cats.firstOrNull { it.name.equals(name, true) && it.type == type }?.id

            val zone = ZoneId.systemDefault()
            val today = LocalDate.now()
            fun epochAt(daysAgo: Long, hour: Int, minute: Int): Long =
                today.minusDays(daysAgo).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

            val syntheticTxs = listOf(
                TransactionEntity(
                    type = TransactionType.INCOME,
                    amountMinor = 2_450_00L,
                    currencyCode = "EUR",
                    accountId = mainAcc.id,
                    categoryId = catId("Salary", TransactionType.INCOME),
                    merchant = "Nordic Tech OÜ",
                    paymentMethod = PaymentMethod.BANK_TRANSFER,
                    timestampEpochMs = epochAt(8, 9, 15)
                ),
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountMinor = 580_00L,
                    currencyCode = "EUR",
                    accountId = mainAcc.id,
                    categoryId = catId("Rent", TransactionType.EXPENSE),
                    merchant = "Tallinn Apartments",
                    paymentMethod = PaymentMethod.BANK_TRANSFER,
                    timestampEpochMs = epochAt(7, 10, 0)
                ),
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountMinor = 64_20L,
                    currencyCode = "EUR",
                    accountId = mainAcc.id,
                    categoryId = catId("Groceries", TransactionType.EXPENSE),
                    merchant = "Prisma",
                    paymentMethod = PaymentMethod.CARD,
                    isAutoCaptured = true,
                    timestampEpochMs = epochAt(5, 18, 25)
                ),
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountMinor = 24_90L,
                    currencyCode = "EUR",
                    accountId = mainAcc.id,
                    categoryId = catId("Bills & Utilities", TransactionType.EXPENSE),
                    merchant = "Elisa Mobile",
                    paymentMethod = PaymentMethod.CARD,
                    timestampEpochMs = epochAt(4, 11, 30)
                ),
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountMinor = 19_50L,
                    currencyCode = "EUR",
                    accountId = mainAcc.id,
                    categoryId = catId("Dining", TransactionType.EXPENSE),
                    merchant = "Wolt",
                    paymentMethod = PaymentMethod.CARD,
                    isAutoCaptured = true,
                    timestampEpochMs = epochAt(3, 19, 40)
                ),
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountMinor = 11_99L,
                    currencyCode = "EUR",
                    accountId = mainAcc.id,
                    categoryId = catId("Subscriptions", TransactionType.EXPENSE),
                    merchant = "Spotify",
                    paymentMethod = PaymentMethod.CARD,
                    timestampEpochMs = epochAt(2, 8, 0)
                ),
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountMinor = 32_40L,
                    currencyCode = "EUR",
                    accountId = mainAcc.id,
                    categoryId = catId("Groceries", TransactionType.EXPENSE),
                    merchant = "Selver",
                    paymentMethod = PaymentMethod.CARD,
                    isAutoCaptured = true,
                    timestampEpochMs = epochAt(1, 17, 10)
                ),
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountMinor = 18_40L,
                    currencyCode = "EUR",
                    accountId = mainAcc.id,
                    categoryId = catId("Groceries", TransactionType.EXPENSE),
                    merchant = "Rimi",
                    paymentMethod = PaymentMethod.CARD,
                    isAutoCaptured = true,
                    timestampEpochMs = epochAt(0, 12, 15)
                ),
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    amountMinor = 6_90L,
                    currencyCode = "EUR",
                    accountId = cashAcc.id,
                    categoryId = catId("Transport", TransactionType.EXPENSE),
                    merchant = "Bolt",
                    paymentMethod = PaymentMethod.CARD,
                    isAutoCaptured = true,
                    timestampEpochMs = epochAt(0, 14, 5)
                )
            )
            syntheticTxs.forEach { repo.saveTransaction(it) }

            repo.saveBudget(
                BudgetEntity(
                    name = "Monthly Spending",
                    amountMinor = 1_200_00L,
                    currencyCode = "EUR",
                    period = BudgetPeriod.MONTHLY
                )
            )
        }
    }

    private fun waitForContentDescription(desc: String) {
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            runCatching {
                composeRule.onAllNodesWithContentDescription(desc).fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
        composeRule.waitForIdle()
    }

    private fun waitForText(text: String) {
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            runCatching {
                composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
        composeRule.waitForIdle()
    }

    private fun captureDeviceScreenshot(name: String) {
        Thread.sleep(450)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.executeShellCommand("mkdir -p /sdcard/Download/wallet-screenshots").close()
        val pfd = instrumentation.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/wallet-screenshots/$name.png")
        pfd.fileDescriptor.let { fd -> java.io.FileInputStream(fd).use { it.readBytes() } }
        pfd.close()
    }
}
