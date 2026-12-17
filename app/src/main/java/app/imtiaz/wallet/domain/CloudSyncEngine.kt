package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.core.security.WalletCrypto
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SyncAccountDto(
    val syncUuid: String,
    val updatedAtEpochMs: Long,
    val name: String,
    val type: AccountType,
    val iconKey: String,
    val colorHex: Long,
    val currencyCode: String,
    val openingBalanceMinor: Long,
    val linkedPackageName: String? = null,
    val maskedCardLast4: String? = null,
    val includeInTotal: Boolean = true,
    val isArchived: Boolean = false,
    val isPinned: Boolean = false,
    val sortOrder: Int = 0,
    val createdAtEpochMs: Long
)

@Serializable
data class SyncCategoryDto(
    val syncUuid: String,
    val updatedAtEpochMs: Long,
    val name: String,
    val type: TransactionType,
    val iconKey: String,
    val colorHex: Long,
    val isSystem: Boolean,
    val isArchived: Boolean,
    val sortOrder: Int
)

@Serializable
data class SyncSplitDto(
    val categorySyncUuid: String,
    val amountMinor: Long,
    val note: String = ""
)

@Serializable
data class SyncTransactionDto(
    val syncUuid: String,
    val updatedAtEpochMs: Long,
    val type: TransactionType,
    val amountMinor: Long,
    val currencyCode: String,
    val accountSyncUuid: String,
    val targetAccountSyncUuid: String? = null,
    val targetAmountMinor: Long? = null,
    val targetCurrencyCode: String? = null,
    val transferFeeMinor: Long = 0L,
    val transferGroupId: String? = null,
    val categorySyncUuid: String? = null,
    val splits: List<SyncSplitDto> = emptyList(),
    val merchant: String = "",
    val notes: String = "",
    val paymentMethod: PaymentMethod = PaymentMethod.CARD,
    val timestampEpochMs: Long,
    val tagsCsv: String = "",
    val isReimbursable: Boolean = false,
    val isReimbursed: Boolean = false,
    val isFavorite: Boolean = false,
    val isAutoCaptured: Boolean = false,
    val sourcePackage: String? = null,
    val externalReference: String? = null,
    val createdAtEpochMs: Long
)

@Serializable
data class SyncBudgetDto(
    val syncUuid: String,
    val updatedAtEpochMs: Long,
    val name: String,
    val amountMinor: Long,
    val currencyCode: String,
    val period: BudgetPeriod,
    val categorySyncUuid: String? = null,
    val accountSyncUuid: String? = null,
    val startEpochDay: Long? = null,
    val endEpochDay: Long? = null,
    val rolloverEnabled: Boolean = false,
    val alert50: Boolean = false,
    val alert75: Boolean = true,
    val alert90: Boolean = true,
    val alert100: Boolean = true,
    val isActive: Boolean = true,
    val createdAtEpochMs: Long
)

@Serializable
data class SyncGoalDto(
    val syncUuid: String,
    val updatedAtEpochMs: Long,
    val name: String,
    val targetAmountMinor: Long,
    val currentAmountMinor: Long,
    val currencyCode: String,
    val targetDateEpochDay: Long? = null,
    val iconKey: String,
    val colorHex: Long,
    val linkedAccountSyncUuid: String? = null,
    val isCompleted: Boolean = false,
    val createdAtEpochMs: Long
)

@Serializable
data class SyncRecurringDto(
    val syncUuid: String,
    val updatedAtEpochMs: Long,
    val title: String,
    val type: TransactionType,
    val amountMinor: Long,
    val currencyCode: String,
    val accountSyncUuid: String,
    val targetAccountSyncUuid: String? = null,
    val categorySyncUuid: String? = null,
    val paymentMethod: PaymentMethod,
    val merchant: String,
    val notes: String,
    val frequency: RecurrenceFrequency,
    val intervalCount: Int,
    val nextDueEpochDay: Long,
    val endEpochDay: Long? = null,
    val autoPost: Boolean,
    val isPaused: Boolean,
    val isSubscription: Boolean,
    val createdAtEpochMs: Long
)

@Serializable
data class SyncRuleDto(
    val syncUuid: String,
    val updatedAtEpochMs: Long,
    val name: String,
    val matchType: RuleMatchType,
    val pattern: String,
    val categorySyncUuid: String,
    val transactionType: TransactionType? = null,
    val sourcePackage: String? = null,
    val accountSyncUuid: String? = null,
    val minAmountMinor: Long? = null,
    val maxAmountMinor: Long? = null,
    val priority: Int,
    val isEnabled: Boolean
)

@Serializable
data class SyncDebtDto(
    val syncUuid: String,
    val updatedAtEpochMs: Long,
    val personName: String,
    val direction: DebtDirection,
    val amountMinor: Long,
    val settledAmountMinor: Long,
    val currencyCode: String,
    val accountSyncUuid: String? = null,
    val dueEpochDay: Long? = null,
    val note: String,
    val isSettled: Boolean,
    val createdAtEpochMs: Long
)

@Serializable
data class CloudSyncEnvelope(
    val syncSchemaVersion: Int = 3,
    val deviceId: String,
    val syncedAtEpochMs: Long = System.currentTimeMillis(),
    val accounts: List<SyncAccountDto> = emptyList(),
    val categories: List<SyncCategoryDto> = emptyList(),
    val transactions: List<SyncTransactionDto> = emptyList(),
    val budgets: List<SyncBudgetDto> = emptyList(),
    val goals: List<SyncGoalDto> = emptyList(),
    val recurringRules: List<SyncRecurringDto> = emptyList(),
    val categorisationRules: List<SyncRuleDto> = emptyList(),
    val debts: List<SyncDebtDto> = emptyList(),
    val tombstones: List<SyncTombstoneEntity> = emptyList()
)

data class CloudSyncMergeStats(
    val accountsTotal: Int,
    val categoriesTotal: Int,
    val transactionsTotal: Int,
    val pulledChanges: Int,
    val deletedByTombstone: Int
)

data class CloudSyncMergeResult(
    val merged: CloudSyncEnvelope,
    val stats: CloudSyncMergeStats
)

/**
 * Pure Kotlin Zero-Knowledge Cloud Sync Engine:
 * - Client-side AES-256-GCM + PBKDF2WithHmacSHA256 encryption before leaving the device.
 * - Deterministic Last-Write-Wins + Tombstone merge across phones & tablets.
 * - Cross-device relational integrity preserved via syncUuids (never local SQLite IDs).
 */
object CloudSyncEngine {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encryptEnvelope(envelope: CloudSyncEnvelope, passphrase: String): ByteArray {
        val plain = json.encodeToString(envelope).toByteArray(Charsets.UTF_8)
        return WalletCrypto.encryptBackup(plain, passphrase)
    }

    fun decryptEnvelope(encryptedBytes: ByteArray, passphrase: String): CloudSyncEnvelope {
        val plain = WalletCrypto.decryptBackup(encryptedBytes, passphrase)
        return json.decodeFromString(plain.toString(Charsets.UTF_8))
    }

    fun mergeEnvelopes(
        local: CloudSyncEnvelope,
        remote: CloudSyncEnvelope,
        deviceId: String,
        nowMs: Long = System.currentTimeMillis()
    ): CloudSyncMergeResult {
        // 1. Merge tombstones (keep latest deletion timestamp per entityType + syncUuid)
        val tombstoneMap = linkedMapOf<Pair<String, String>, SyncTombstoneEntity>()
        (local.tombstones + remote.tombstones).forEach { t ->
            val normalizedType = t.entityType.uppercase()
            val key = normalizedType to t.syncUuid
            val existing = tombstoneMap[key]
            if (existing == null || t.deletedAtEpochMs > existing.deletedAtEpochMs) {
                tombstoneMap[key] = t.copy(entityType = normalizedType)
            }
        }

        var pulledChanges = 0
        var deletedByTombstone = 0

        fun <T> mergeCollection(
            entityType: String,
            localList: List<T>,
            remoteList: List<T>,
            uuidOf: (T) -> String,
            updatedOf: (T) -> Long
        ): List<T> {
            val localByUuid = localList.associateBy(uuidOf)
            val merged = linkedMapOf<String, T>()
            val allUuids = (localList.map(uuidOf) + remoteList.map(uuidOf)).distinct()
            val remoteByUuid = remoteList.associateBy(uuidOf)

            for (uuid in allUuids) {
                val loc = localByUuid[uuid]
                val rem = remoteByUuid[uuid]
                val winner = when {
                    loc != null && rem != null -> {
                        if (updatedOf(rem) > updatedOf(loc)) {
                            pulledChanges++
                            rem
                        } else loc
                    }
                    rem != null -> {
                        pulledChanges++
                        rem
                    }
                    else -> loc!!
                }
                val tomb = tombstoneMap[entityType to uuid]
                if (tomb != null && tomb.deletedAtEpochMs >= updatedOf(winner)) {
                    deletedByTombstone++
                } else {
                    merged[uuid] = winner
                }
            }
            return merged.values.toList()
        }

        val mergedAccounts = mergeCollection("ACCOUNT", local.accounts, remote.accounts, { it.syncUuid }, { it.updatedAtEpochMs })
        val mergedCategories = mergeCollection("CATEGORY", local.categories, remote.categories, { it.syncUuid }, { it.updatedAtEpochMs })
        val mergedTransactions = mergeCollection("TRANSACTION", local.transactions, remote.transactions, { it.syncUuid }, { it.updatedAtEpochMs })
        val mergedBudgets = mergeCollection("BUDGET", local.budgets, remote.budgets, { it.syncUuid }, { it.updatedAtEpochMs })
        val mergedGoals = mergeCollection("GOAL", local.goals, remote.goals, { it.syncUuid }, { it.updatedAtEpochMs })
        val mergedRecurring = mergeCollection("RECURRING", local.recurringRules, remote.recurringRules, { it.syncUuid }, { it.updatedAtEpochMs })
        val mergedRules = mergeCollection("RULE", local.categorisationRules, remote.categorisationRules, { it.syncUuid }, { it.updatedAtEpochMs })
        val mergedDebts = mergeCollection("DEBT", local.debts, remote.debts, { it.syncUuid }, { it.updatedAtEpochMs })

        val merged = CloudSyncEnvelope(
            syncSchemaVersion = 3,
            deviceId = deviceId,
            syncedAtEpochMs = nowMs,
            accounts = mergedAccounts,
            categories = mergedCategories,
            transactions = mergedTransactions,
            budgets = mergedBudgets,
            goals = mergedGoals,
            recurringRules = mergedRecurring,
            categorisationRules = mergedRules,
            debts = mergedDebts,
            tombstones = tombstoneMap.values.toList()
        )
        return CloudSyncMergeResult(
            merged = merged,
            stats = CloudSyncMergeStats(
                accountsTotal = mergedAccounts.size,
                categoriesTotal = mergedCategories.size,
                transactionsTotal = mergedTransactions.size,
                pulledChanges = pulledChanges,
                deletedByTombstone = deletedByTombstone
            )
        )
    }
}
