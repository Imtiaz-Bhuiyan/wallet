package app.imtiaz.wallet

import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.core.security.WalletCrypto
import app.imtiaz.wallet.domain.*
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class BudgetsRecurringAndUpdateTest {

    @Test
    fun budgetEvaluation_computesRolloverDailyAllowanceAndProjection() {
        val zone = ZoneId.of("Europe/Tallinn")
        val today = LocalDate.of(2026, 12, 15)
        val budget = BudgetEntity(
            id = 1L,
            name = "Monthly Living",
            amountMinor = 600_00L,
            currencyCode = "EUR",
            period = BudgetPeriod.MONTHLY,
            rolloverEnabled = true
        )
        // Spent 500 EUR in November -> 100 EUR rolls over into December -> 700 EUR effective limit!
        val novTx = TransactionEntity(
            type = TransactionType.EXPENSE,
            amountMinor = 500_00L,
            currencyCode = "EUR",
            accountId = 1L,
            timestampEpochMs = LocalDate.of(2026, 11, 20).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        )
        // Spent 300 EUR in first 15 days of December
        val decTx = TransactionEntity(
            type = TransactionType.EXPENSE,
            amountMinor = 300_00L,
            currencyCode = "EUR",
            accountId = 1L,
            timestampEpochMs = LocalDate.of(2026, 12, 10).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        )

        val status = BalanceAndBudgetEngine.evaluateBudget(budget, listOf(novTx, decTx), today, zone)
        assertThat(status.effectiveLimitMinor).isEqualTo(700_00L)
        assertThat(status.spentMinor).isEqualTo(300_00L)
        assertThat(status.remainingMinor).isEqualTo(400_00L)
        assertThat(status.dailyAllowanceMinor).isEqualTo(400_00L / 17L) // 17 days left incl. Dec 15..31
        assertThat(status.projectedTotalMinor).isEqualTo((300_00L * 31L) / 15L)
    }

    @Test
    fun receiptOcrParser_extractsMerchantDateAndTotal() {
        val lines = listOf(
            "RIMI EESTI FOOD AS",
            "Mustamäe tee 45, Tallinn",
            "14.12.2026 17:42",
            "Piim 2,5%             1,19",
            "Kanafilee 500g        4,89",
            "KOKKU EUR             6,08",
            "Kaardimakse           6,08"
        )
        val parsed = ReceiptOcrParser.parseLines(lines, "EUR")
        assertThat(parsed.merchant).isEqualTo("RIMI EESTI FOOD AS")
        assertThat(parsed.date).isEqualTo(LocalDate.of(2026, 12, 14))
        assertThat(parsed.totalAmountMinor).isEqualTo(608L)
        assertThat(parsed.currencyCode).isEqualTo("EUR")
    }

    @Test
    fun updateVerifier_filtersChannelVersionCodeAndChecksSha256() {
        val sampleBytes = "fake-apk-payload".toByteArray()
        val hash = WalletCrypto.sha256Hex(sampleBytes)

        val apiJson = """
            [
              {
                "tag_name": "v2.1.0-beta.1",
                "draft": false,
                "prerelease": true,
                "body": "Beta build\nversionCode: 20100\nSHA-256: $hash",
                "assets": [
                  {"name": "wallet-v2.1.0-beta.1.apk", "size": 12000000, "browser_download_url": "https://example.com/beta.apk"}
                ]
              },
              {
                "tag_name": "v2.0.5",
                "draft": false,
                "prerelease": false,
                "body": "Stable fixes\nversionCode: 20005\nSHA-256: $hash",
                "assets": [
                  {"name": "wallet-v2.0.5.apk", "size": 11500000, "browser_download_url": "https://example.com/stable.apk"}
                ]
              }
            ]
        """.trimIndent()

        val stablePick = UpdateVerifier.selectBestReleaseFromGitHubApi(apiJson, ReleaseChannel.STABLE, 20000, 35)
        assertThat(stablePick?.versionCode).isEqualTo(20005)
        assertThat(stablePick?.versionName).isEqualTo("2.0.5")

        val betaPick = UpdateVerifier.selectBestReleaseFromGitHubApi(apiJson, ReleaseChannel.BETA, 20000, 35)
        assertThat(betaPick?.versionCode).isEqualTo(20100)

        val alreadyNewer = UpdateVerifier.selectBestReleaseFromGitHubApi(apiJson, ReleaseChannel.STABLE, 20005, 35)
        assertThat(alreadyNewer).isNull()

        assertThat(UpdateVerifier.verifySha256(sampleBytes, hash)).isTrue()
        assertThat(UpdateVerifier.verifySha256(sampleBytes, "0".repeat(64))).isFalse()
    }
}
