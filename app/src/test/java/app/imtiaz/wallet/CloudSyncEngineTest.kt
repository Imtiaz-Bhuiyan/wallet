package app.imtiaz.wallet

import app.imtiaz.wallet.core.database.entity.SyncTombstoneEntity
import app.imtiaz.wallet.core.model.AccountType
import app.imtiaz.wallet.core.model.PaymentMethod
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.domain.*
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class CloudSyncEngineTest {

    private fun sampleAccount(uuid: String, name: String, updatedAt: Long, opening: Long = 0L) = SyncAccountDto(
        syncUuid = uuid,
        updatedAtEpochMs = updatedAt,
        name = name,
        type = AccountType.BANK,
        iconKey = "bank",
        colorHex = 0xFFD2F86A,
        currencyCode = "EUR",
        openingBalanceMinor = opening,
        createdAtEpochMs = 1000L
    )

    private fun sampleTx(
        uuid: String,
        merchant: String,
        amount: Long,
        accountUuid: String,
        updatedAt: Long
    ) = SyncTransactionDto(
        syncUuid = uuid,
        updatedAtEpochMs = updatedAt,
        type = TransactionType.EXPENSE,
        amountMinor = amount,
        currencyCode = "EUR",
        accountSyncUuid = accountUuid,
        merchant = merchant,
        paymentMethod = PaymentMethod.CARD,
        timestampEpochMs = 1_700_000_000_000L,
        createdAtEpochMs = 1_700_000_000_000L
    )

    @Test
    fun encryptAndDecryptEnvelope_roundTripsAndRejectsWrongPassphrase() {
        val env = CloudSyncEnvelope(
            deviceId = "phone-1",
            syncedAtEpochMs = 5000L,
            accounts = listOf(sampleAccount("acc-1", "Main Bank", 5000L, 100_00L)),
            transactions = listOf(sampleTx("tx-1", "Rimi", 1250L, "acc-1", 5000L))
        )

        val encrypted = CloudSyncEngine.encryptEnvelope(env, "SuperSecretPass!2026")
        assertThat(encrypted.isNotEmpty()).isTrue()
        // Ciphertext must not leak plaintext merchant names
        assertThat(String(encrypted, Charsets.UTF_8)).doesNotContain("Rimi")

        val decrypted = CloudSyncEngine.decryptEnvelope(encrypted, "SuperSecretPass!2026")
        assertThat(decrypted.accounts).hasSize(1)
        assertThat(decrypted.transactions.first().merchant).isEqualTo("Rimi")
        assertThat(decrypted.transactions.first().amountMinor).isEqualTo(1250L)

        assertThrows(Exception::class.java) {
            CloudSyncEngine.decryptEnvelope(encrypted, "WrongPassphrase")
        }
    }

    @Test
    fun mergeEnvelopes_resolvesConcurrentEditsWithLastWriteWinsAndRespectsTombstones() {
        val phone = CloudSyncEnvelope(
            deviceId = "phone",
            syncedAtEpochMs = 10_000L,
            accounts = listOf(sampleAccount("sys-acc-main", "Main Bank", 2000L, 500_00L)),
            transactions = listOf(
                sampleTx("tx-shared", "Rimi Old", 1200L, "sys-acc-main", updatedAt = 3000L),
                sampleTx("tx-phone-only", "Bolt", 550L, "sys-acc-main", updatedAt = 4000L),
                sampleTx("tx-deleted-on-tablet", "Coffee", 350L, "sys-acc-main", updatedAt = 3500L)
            ),
            tombstones = listOf(
                SyncTombstoneEntity(entityType = "TRANSACTION", syncUuid = "tx-deleted-on-phone", deletedAtEpochMs = 8000L)
            )
        )

        val tablet = CloudSyncEnvelope(
            deviceId = "tablet",
            syncedAtEpochMs = 10_000L,
            accounts = listOf(sampleAccount("sys-acc-main", "LHV Main", 7000L, 500_00L)),
            transactions = listOf(
                sampleTx("tx-shared", "Rimi Updated", 1450L, "sys-acc-main", updatedAt = 6000L),
                sampleTx("tx-tablet-only", "Selver", 890L, "sys-acc-main", updatedAt = 5000L),
                sampleTx("tx-deleted-on-phone", "Old Lunch", 900L, "sys-acc-main", updatedAt = 4000L)
            ),
            tombstones = listOf(
                SyncTombstoneEntity(entityType = "TRANSACTION", syncUuid = "tx-deleted-on-tablet", deletedAtEpochMs = 9000L)
            )
        )

        val res = CloudSyncEngine.mergeEnvelopes(phone, tablet, "phone")
        val merged = res.merged

        // Account updated later on tablet wins
        assertThat(merged.accounts).hasSize(1)
        assertThat(merged.accounts.first().name).isEqualTo("LHV Main")

        // Transactions: shared updated, phone-only kept, tablet-only pulled, both tombstoned deletes removed
        val byId = merged.transactions.associateBy { it.syncUuid }
        assertThat(byId.keys).containsExactly("tx-shared", "tx-phone-only", "tx-tablet-only")
        assertThat(byId["tx-shared"]?.merchant).isEqualTo("Rimi Updated")
        assertThat(byId["tx-shared"]?.amountMinor).isEqualTo(1450L)
        assertThat(res.stats.deletedByTombstone).isEqualTo(2)
        assertThat(res.stats.pulledChanges).isAtLeast(2)
    }

    @Test
    fun mergeEnvelopes_newerEditBeatsOlderTombstone() {
        val local = CloudSyncEnvelope(
            deviceId = "phone",
            syncedAtEpochMs = 10_000L,
            transactions = listOf(sampleTx("tx-1", "Restored", 1000L, "acc-1", updatedAt = 9500L))
        )
        val remote = CloudSyncEnvelope(
            deviceId = "tablet",
            syncedAtEpochMs = 9000L,
            tombstones = listOf(
                SyncTombstoneEntity(entityType = "TRANSACTION", syncUuid = "tx-1", deletedAtEpochMs = 5000L)
            )
        )

        val merged = CloudSyncEngine.mergeEnvelopes(local, remote, "phone").merged
        assertThat(merged.transactions).hasSize(1)
        assertThat(merged.transactions.first().merchant).isEqualTo("Restored")
    }
}
