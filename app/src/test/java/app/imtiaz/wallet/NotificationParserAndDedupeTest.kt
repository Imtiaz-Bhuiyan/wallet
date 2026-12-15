package app.imtiaz.wallet

import app.imtiaz.wallet.core.database.entity.CapturedNotificationEntity
import app.imtiaz.wallet.core.database.entity.CategorisationRuleEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.model.RuleMatchType
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.domain.*
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NotificationParserAndDedupeTest {

    @Test
    fun parsesSyntheticEstonianAndEnglishBankFormatsAccurately() {
        val lhv = NotificationParserEngine.parse("ee.lhv.mobile", "LHV", "Card payment of EUR 12.50 at Rimi")
        assertThat(lhv.decision).isEqualTo(ParseDecision.ACCEPTED)
        assertThat(lhv.type).isEqualTo(TransactionType.EXPENSE)
        assertThat(lhv.amountMinor).isEqualTo(1250L)
        assertThat(lhv.currencyCode).isEqualTo("EUR")
        assertThat(lhv.merchant).isEqualTo("Rimi")

        val bolt = NotificationParserEngine.parse("com.revolut.revolut", "Revolut", "€4.90 spent at Bolt")
        assertThat(bolt.decision).isEqualTo(ParseDecision.ACCEPTED)
        assertThat(bolt.amountMinor).isEqualTo(490L)
        assertThat(bolt.merchant).isEqualTo("Bolt")

        val salary = NotificationParserEngine.parse("com.revolut.revolut", "Revolut", "You received €650.00 from Employer")
        assertThat(salary.decision).isEqualTo(ParseDecision.ACCEPTED)
        assertThat(salary.type).isEqualTo(TransactionType.INCOME)
        assertThat(salary.amountMinor).isEqualTo(65000L)
        assertThat(salary.merchant).isEqualTo("Employer")

        val selver = NotificationParserEngine.parse("com.swedbank.mobile", "Swedbank", "Kaardimakse 8,45 EUR SELVER")
        assertThat(selver.decision).isEqualTo(ParseDecision.ACCEPTED)
        assertThat(selver.type).isEqualTo(TransactionType.EXPENSE)
        assertThat(selver.amountMinor).isEqualTo(845L)
        assertThat(selver.merchant).contains("SELVER")

        val sebIncome = NotificationParserEngine.parse("ee.seb.mobile", "SEB", "Kontole laekus 250,00 EUR")
        assertThat(sebIncome.decision).isEqualTo(ParseDecision.ACCEPTED)
        assertThat(sebIncome.type).isEqualTo(TransactionType.INCOME)
        assertThat(sebIncome.amountMinor).isEqualTo(25000L)
    }

    @Test
    fun ignoresRemainingBalanceCardNumbersAndDatesWhenExtractingAmount() {
        val multi = NotificationParserEngine.parse(
            "ee.lhv.mobile",
            "LHV Card •••• 4821",
            "Card payment of EUR 14.20 at Prisma on 15.12.2026 18:45.\nRemaining balance: 1,452.90 EUR\nRef: TX991822"
        )
        assertThat(multi.decision).isEqualTo(ParseDecision.ACCEPTED)
        assertThat(multi.amountMinor).isEqualTo(1420L)
        assertThat(multi.maskedCard).isEqualTo("4821")
        assertThat(multi.reference).isEqualTo("TX991822")
        assertThat(multi.merchant).isEqualTo("Prisma")
    }

    @Test
    fun immediatelyDropsOtpsLoginDeclinedFailedPendingRequestsAndPromos() {
        val rejectedSamples = listOf(
            "Your one-time verification code is 492817. Do not share.",
            "Smart-ID login request for Swedbank. Confirm login.",
            "Card payment of €24.00 at Wolt declined due to insufficient funds",
            "Payment failed at Bolt €7.20",
            "Pending authorisation hold of €50.00 at Hotel",
            "Alex requested €15.00 from you (payment request)",
            "Special cashback deal! Win €100 discount offer today!"
        )
        rejectedSamples.forEach { sample ->
            val res = NotificationParserEngine.parse("ee.lhv.mobile", "Bank", sample)
            assertThat(res.decision).isAnyOf(ParseDecision.IGNORED_SENSITIVE, ParseDecision.IGNORED_NON_TRANSACTION)
        }
    }

    @Test
    fun duplicateDetector_catchesBankPlusGoogleWalletOverlapAndAllowsLaterIdenticalPurchase() {
        val t0 = 1_700_000_000_000L
        val priorBankCapture = CapturedNotificationEntity(
            id = 1L,
            notificationKey = "k1",
            packageName = "ee.lhv.mobile",
            parsedType = TransactionType.EXPENSE,
            amountMinor = 350L,
            currencyCode = "EUR",
            merchant = "Caffeine",
            timestampEpochMs = t0,
            linkedTransactionId = 99L
        )

        // Google Wallet posts 30 seconds later for the exact same coffee tap -> POSSIBLE_DUPLICATE
        val overlap = DuplicateDetector.assess(
            notificationKey = "k2",
            packageName = "com.google.android.apps.walletnfcrel",
            type = TransactionType.EXPENSE,
            amountMinor = 350L,
            currencyCode = "EUR",
            merchant = "Caffeine Tallinn",
            timestampEpochMs = t0 + 30_000L,
            reference = null,
            targetAccountId = 1L,
            recentCaptures = listOf(priorBankCapture),
            existingTransactions = emptyList()
        )
        assertThat(overlap.verdict).isEqualTo(DuplicateVerdict.POSSIBLE_DUPLICATE)

        // Legitimate second coffee 4 hours later -> UNIQUE!
        val laterCoffee = DuplicateDetector.assess(
            notificationKey = "k3",
            packageName = "ee.lhv.mobile",
            type = TransactionType.EXPENSE,
            amountMinor = 350L,
            currencyCode = "EUR",
            merchant = "Caffeine",
            timestampEpochMs = t0 + 4 * 60 * 60 * 1000L,
            reference = null,
            targetAccountId = 1L,
            recentCaptures = listOf(priorBankCapture),
            existingTransactions = emptyList()
        )
        assertThat(laterCoffee.verdict).isEqualTo(DuplicateVerdict.UNIQUE)
    }

    @Test
    fun categorisationEngine_prioritisesBoltFoodOverBolt() {
        val rules = listOf(
            CategorisationRuleEntity(id = 1, name = "Bolt Food", matchType = RuleMatchType.CONTAINS, pattern = "bolt food", categoryId = 20L, priority = 5),
            CategorisationRuleEntity(id = 2, name = "Bolt", matchType = RuleMatchType.CONTAINS, pattern = "bolt", categoryId = 30L, priority = 20),
            CategorisationRuleEntity(id = 3, name = "Rimi", matchType = RuleMatchType.CONTAINS, pattern = "rimi", categoryId = 10L, priority = 10)
        )

        assertThat(CategorisationEngine.matchCategoryId("Bolt Food Tallinn", "", 1250L, TransactionType.EXPENSE, rules = rules)).isEqualTo(20L)
        assertThat(CategorisationEngine.matchCategoryId("Bolt Ride", "", 490L, TransactionType.EXPENSE, rules = rules)).isEqualTo(30L)
        assertThat(CategorisationEngine.matchCategoryId("Rimi Hyper", "", 2200L, TransactionType.EXPENSE, rules = rules)).isEqualTo(10L)
    }
}
