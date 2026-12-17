package app.imtiaz.wallet

import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.model.PaymentMethod
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.security.WalletCrypto
import app.imtiaz.wallet.domain.BackupEngine
import app.imtiaz.wallet.domain.CsvImportExportEngine
import app.imtiaz.wallet.domain.WalletBackupPayload
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class CsvImportExportAndBackupTest {

    @Test
    fun saldoriCsv_handlesBomTrailingSpacesQuotedFieldsDecimalCommasAndDuplicates() {
        val saldoriCsv = "\uFEFFdate,time,type,amount,category,account,payment_method,notes\n" +
            "2026-11-02,12:14,expense,173,Rent,\"New account \",card,\n" +
            "2026-10-29,23:21,expense,\"1,78\",Groceries and Food,\"My wallet \",cash,\"Late snack, milk\"\n" +
            "2026-10-28,09:00,income,500.00,Other,\"My wallet \",bank_transfer,Grant\n" +
            "bad-date,10:00,expense,abc,Food,My wallet,card,Broken row\n"

        val existingAccs = listOf(AccountEntity(id = 1L, name = "My wallet"))
        val existingCats = listOf(
            CategoryEntity(id = 1L, name = "Rent", type = TransactionType.EXPENSE),
            CategoryEntity(id = 2L, name = "Other", type = TransactionType.EXPENSE) // Expense 'Other' must NOT match Income 'Other'!
        )

        val preview = CsvImportExportEngine.buildPreview(
            csvContent = saldoriCsv,
            existingAccounts = existingAccs,
            existingCategories = existingCats,
            existingTransactions = emptyList()
        )

        assertThat(preview.detectedFormat).isEqualTo("Saldori CSV")
        assertThat(preview.rows).hasSize(4)
        assertThat(preview.errorCount).isEqualTo(1)
        assertThat(preview.rows[0].accountName).isEqualTo("New account")
        assertThat(preview.rows[0].amountMinor).isEqualTo(17300L)
        assertThat(preview.rows[1].amountMinor).isEqualTo(178L)
        assertThat(preview.rows[1].notes).isEqualTo("Late snack, milk")
        assertThat(preview.missingAccounts).containsExactly("New account")
        // Income "Other" is detected as missing separately from Expense "Other"!
        assertThat(preview.missingCategories).contains("Other" to TransactionType.INCOME)
        assertThat(preview.missingCategories).contains("Groceries and Food" to TransactionType.EXPENSE)
        assertThat(preview.rows[3].fieldErrors).containsKey("date")
        assertThat(preview.rows[3].fieldErrors).containsKey("amount")

        // Verify re-import duplicate detection (account-scoped: same payment on different account is NOT a duplicate)
        val zone = ZoneId.systemDefault()
        val existingTxOtherAcc = TransactionEntity(
            id = 10L,
            type = TransactionType.EXPENSE,
            amountMinor = 17300L,
            currencyCode = "EUR",
            accountId = 1L, // "My wallet" != "New account"
            merchant = "Rent",
            notes = "",
            paymentMethod = PaymentMethod.CARD,
            timestampEpochMs = LocalDateTime.of(2026, 11, 2, 12, 14).atZone(zone).toInstant().toEpochMilli()
        )
        val previewOtherAcc = CsvImportExportEngine.buildPreview(
            csvContent = saldoriCsv,
            existingAccounts = existingAccs,
            existingCategories = existingCats,
            existingTransactions = listOf(existingTxOtherAcc)
        )
        assertThat(previewOtherAcc.duplicateCount).isEqualTo(0)

        val existingAccsWithNew = existingAccs + AccountEntity(id = 2L, name = "New account")
        val existingTxSameAcc = existingTxOtherAcc.copy(accountId = 2L)
        val previewAgain = CsvImportExportEngine.buildPreview(
            csvContent = saldoriCsv,
            existingAccounts = existingAccsWithNew,
            existingCategories = existingCats,
            existingTransactions = listOf(existingTxSameAcc)
        )
        assertThat(previewAgain.duplicateCount).isEqualTo(1)
        assertThat(previewAgain.rows[0].isDuplicate).isTrue()
    }

    @Test
    fun encryptedBackup_roundTripAndRejectsWrongPassword() {
        val payload = WalletBackupPayload(
            accounts = listOf(AccountEntity(id = 1L, name = "LHV", openingBalanceMinor = 500_00L)),
            categories = listOf(CategoryEntity(id = 1L, name = "Groceries", type = TransactionType.EXPENSE)),
            transactions = listOf(
                TransactionEntity(
                    id = 1L,
                    type = TransactionType.EXPENSE,
                    amountMinor = 1250L,
                    accountId = 1L,
                    categoryId = 1L,
                    merchant = "Rimi",
                    timestampEpochMs = 1_700_000_000_000L
                )
            )
        )
        val jsonBytes = BackupEngine.serialize(payload).toByteArray(Charsets.UTF_8)
        val encrypted = WalletCrypto.encryptBackup(jsonBytes, "Tallinn2026!")

        assertThat(WalletCrypto.isEncryptedBackup(encrypted)).isTrue()
        val decrypted = WalletCrypto.decryptBackup(encrypted, "Tallinn2026!")
        val parsed = BackupEngine.parseAndValidate(decrypted.toString(Charsets.UTF_8))

        assertThat(parsed.isValid).isTrue()
        assertThat(parsed.payload?.transactions).hasSize(1)
        assertThat(parsed.payload?.transactions?.first()?.merchant).isEqualTo("Rimi")

        val wrongPassFailed = runCatching { WalletCrypto.decryptBackup(encrypted, "WrongPass") }.isFailure
        assertThat(wrongPassFailed).isTrue()
    }

    @Test
    fun legacyWalletV1Json_migratesCleanlyToV2Payload() {
        val legacyJson = """
            {
              "accounts": [
                {"id": "acc_1", "name": "My wallet", "currency": "EUR", "openingBalance": "120.50"}
              ],
              "categories": [
                {"id": "cat_1", "name": "Groceries", "type": "expense"}
              ],
              "transactions": [
                {"type": "expense", "amount": "14,90", "currency": "EUR", "date": "2026-11-01", "time": "16:30", "accountId": "acc_1", "categoryId": "cat_1", "merchant": "Selver", "payment": "card", "notes": "Weekly shop"}
              ]
            }
        """.trimIndent()

        val result = BackupEngine.parseAndValidate(legacyJson)
        assertThat(result.isValid).isTrue()
        assertThat(result.isLegacyV1).isTrue()
        assertThat(result.payload?.accounts?.first()?.openingBalanceMinor).isEqualTo(12050L)
        assertThat(result.payload?.transactions?.first()?.amountMinor).isEqualTo(1490L)
        assertThat(result.payload?.transactions?.first()?.merchant).isEqualTo("Selver")
    }

    @Test
    fun pinHasher_verifiesCorrectPinAndRejectsWrongPin() {
        val (hash, salt) = WalletCrypto.hashPin("2580")
        assertThat(hash).doesNotContain("2580")
        assertThat(WalletCrypto.verifyPin("2580", hash, salt)).isTrue()
        assertThat(WalletCrypto.verifyPin("0000", hash, salt)).isFalse()
    }
}
