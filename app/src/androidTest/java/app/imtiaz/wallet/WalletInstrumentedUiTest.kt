package app.imtiaz.wallet

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.imtiaz.wallet.core.database.WalletDatabase
import app.imtiaz.wallet.core.database.entity.BudgetEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.model.BudgetPeriod
import app.imtiaz.wallet.core.model.PaymentMethod
import app.imtiaz.wallet.core.model.TransactionType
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

        // More hub
        composeRule.onNodeWithContentDescription("More").performClick()
        waitForText("Auto Capture")
        captureDeviceScreenshot("05_more_dark")

        // Open Auto Capture & switch to Parser Lab
        composeRule.onNodeWithText("Auto Capture").performClick()
        waitForText("Auto Capture")
        composeRule.onAllNodes(hasScrollToNodeAction()).onFirst()
            .performScrollToNode(hasText("Parser Lab"))
        composeRule.onNodeWithText("Parser Lab").performClick()
        composeRule.waitForIdle()
        captureDeviceScreenshot("06_autocapture_dark")

        // Navigate back to More using top-bar Back button
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForText("Auto Capture")

        // Scroll MoreHub LazyVerticalGrid to the bottom ("Settings") so "Appearance" sits well above the floating nav bar
        composeRule.onAllNodes(hasScrollToNodeAction()).onFirst()
            .performScrollToNode(hasText("Settings"))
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
                    categoryId = catId("Rent & Housing", TransactionType.EXPENSE),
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
                    categoryId = catId("Dining & Cafes", TransactionType.EXPENSE),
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
