package app.imtiaz.wallet.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import app.imtiaz.wallet.core.model.AccountType
import app.imtiaz.wallet.core.model.BudgetPeriod
import app.imtiaz.wallet.core.model.CaptureMode
import app.imtiaz.wallet.core.model.CaptureStatus
import app.imtiaz.wallet.core.model.DebtDirection
import app.imtiaz.wallet.core.model.PaymentMethod
import app.imtiaz.wallet.core.model.RecurrenceFrequency
import app.imtiaz.wallet.core.model.RuleMatchType
import app.imtiaz.wallet.core.model.TransactionType
import kotlinx.serialization.Serializable
import java.util.UUID

fun newSyncUuid(): String = UUID.randomUUID().toString()

class WalletTypeConverters {
    @TypeConverter fun fromTransactionType(v: TransactionType): String = v.name
    @TypeConverter fun toTransactionType(v: String): TransactionType = runCatching { TransactionType.valueOf(v) }.getOrDefault(TransactionType.EXPENSE)

    @TypeConverter fun fromAccountType(v: AccountType): String = v.name
    @TypeConverter fun toAccountType(v: String): AccountType = runCatching { AccountType.valueOf(v) }.getOrDefault(AccountType.BANK)

    @TypeConverter fun fromPaymentMethod(v: PaymentMethod): String = v.name
    @TypeConverter fun toPaymentMethod(v: String): PaymentMethod = runCatching { PaymentMethod.valueOf(v) }.getOrDefault(PaymentMethod.CARD)

    @TypeConverter fun fromBudgetPeriod(v: BudgetPeriod): String = v.name
    @TypeConverter fun toBudgetPeriod(v: String): BudgetPeriod = runCatching { BudgetPeriod.valueOf(v) }.getOrDefault(BudgetPeriod.MONTHLY)

    @TypeConverter fun fromRecurrenceFrequency(v: RecurrenceFrequency): String = v.name
    @TypeConverter fun toRecurrenceFrequency(v: String): RecurrenceFrequency = runCatching { RecurrenceFrequency.valueOf(v) }.getOrDefault(RecurrenceFrequency.MONTHLY)

    @TypeConverter fun fromCaptureMode(v: CaptureMode): String = v.name
    @TypeConverter fun toCaptureMode(v: String): CaptureMode = runCatching { CaptureMode.valueOf(v) }.getOrDefault(CaptureMode.REVIEW)

    @TypeConverter fun fromCaptureStatus(v: CaptureStatus): String = v.name
    @TypeConverter fun toCaptureStatus(v: String): CaptureStatus = runCatching { CaptureStatus.valueOf(v) }.getOrDefault(CaptureStatus.PENDING)

    @TypeConverter fun fromRuleMatchType(v: RuleMatchType): String = v.name
    @TypeConverter fun toRuleMatchType(v: String): RuleMatchType = runCatching { RuleMatchType.valueOf(v) }.getOrDefault(RuleMatchType.CONTAINS)

    @TypeConverter fun fromDebtDirection(v: DebtDirection): String = v.name
    @TypeConverter fun toDebtDirection(v: String): DebtDirection = runCatching { DebtDirection.valueOf(v) }.getOrDefault(DebtDirection.LENT)
}

@Serializable
@Entity(
    tableName = "accounts",
    indices = [Index(value = ["isArchived", "sortOrder"]), Index(value = ["linkedPackageName"]), Index(value = ["syncUuid"])]
)
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: AccountType = AccountType.BANK,
    val iconKey: String = "bank",
    val colorHex: Long = 0xFFD2F86A,
    val currencyCode: String = "EUR",
    val openingBalanceMinor: Long = 0L,
    val linkedPackageName: String? = null,
    val maskedCardLast4: String? = null,
    val includeInTotal: Boolean = true,
    val isArchived: Boolean = false,
    val isPinned: Boolean = false,
    val sortOrder: Int = 0,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val syncUuid: String = newSyncUuid(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "categories",
    indices = [Index(value = ["type", "isArchived", "sortOrder"]), Index(value = ["name", "type"]), Index(value = ["syncUuid"])]
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: TransactionType = TransactionType.EXPENSE, // EXPENSE or INCOME
    val iconKey: String = "category",
    val colorHex: Long = 0xFFBCA7FF,
    val isSystem: Boolean = false,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val syncUuid: String = newSyncUuid(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["timestampEpochMs"]),
        Index(value = ["accountId", "timestampEpochMs"]),
        Index(value = ["targetAccountId"]),
        Index(value = ["categoryId", "timestampEpochMs"]),
        Index(value = ["type", "timestampEpochMs"]),
        Index(value = ["transferGroupId"]),
        Index(value = ["importBatchId"]),
        Index(value = ["merchant"]),
        Index(value = ["isAutoCaptured"]),
        Index(value = ["recurringRuleId", "timestampEpochMs"]),
        Index(value = ["externalReference"]),
        Index(value = ["syncUuid"])
    ]
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: TransactionType,
    val amountMinor: Long, // Always positive minor units; sign derived from type (ADJUSTMENT can be +/-)
    val currencyCode: String = "EUR",
    val accountId: Long,
    val targetAccountId: Long? = null, // Populated for TRANSFER
    val targetAmountMinor: Long? = null, // Populated for cross-currency TRANSFER
    val targetCurrencyCode: String? = null,
    val transferFeeMinor: Long = 0L,
    val transferGroupId: String? = null,
    val categoryId: Long? = null,
    val merchant: String = "",
    val notes: String = "",
    val paymentMethod: PaymentMethod = PaymentMethod.CARD,
    val timestampEpochMs: Long,
    val tagsCsv: String = "",
    val receiptPath: String? = null,
    val isReimbursable: Boolean = false,
    val isReimbursed: Boolean = false,
    val isFavorite: Boolean = false,
    val isAutoCaptured: Boolean = false,
    val sourcePackage: String? = null,
    val externalReference: String? = null,
    val recurringRuleId: Long? = null,
    val importBatchId: Long? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val syncUuid: String = newSyncUuid()
)

@Serializable
@Entity(
    tableName = "transaction_splits",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transactionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["transactionId"]), Index(value = ["categoryId"])]
)
data class TransactionSplitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionId: Long,
    val categoryId: Long,
    val amountMinor: Long,
    val note: String = ""
)

@Serializable
@Entity(
    tableName = "budgets",
    indices = [Index(value = ["isActive"]), Index(value = ["categoryId"]), Index(value = ["accountId"])]
)
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amountMinor: Long,
    val currencyCode: String = "EUR",
    val period: BudgetPeriod = BudgetPeriod.MONTHLY,
    val categoryId: Long? = null, // null = overall spending budget
    val accountId: Long? = null, // null = all included accounts
    val startEpochDay: Long? = null, // used for CUSTOM
    val endEpochDay: Long? = null,
    val rolloverEnabled: Boolean = false,
    val alert50: Boolean = false,
    val alert75: Boolean = true,
    val alert90: Boolean = true,
    val alert100: Boolean = true,
    val lastAlertedThreshold: Int = 0,
    val isActive: Boolean = true,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val syncUuid: String = newSyncUuid(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "savings_goals",
    indices = [Index(value = ["isCompleted"]), Index(value = ["linkedAccountId"])]
)
data class SavingsGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val targetAmountMinor: Long,
    val currentAmountMinor: Long = 0L,
    val currencyCode: String = "EUR",
    val targetDateEpochDay: Long? = null,
    val iconKey: String = "savings",
    val colorHex: Long = 0xFF68E5A1,
    val linkedAccountId: Long? = null,
    val isCompleted: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val syncUuid: String = newSyncUuid(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "goal_contributions",
    foreignKeys = [
        ForeignKey(
            entity = SavingsGoalEntity::class,
            parentColumns = ["id"],
            childColumns = ["goalId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["goalId"]), Index(value = ["timestampEpochMs"])]
)
data class GoalContributionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: Long,
    val amountMinor: Long,
    val isWithdrawal: Boolean = false,
    val accountId: Long? = null,
    val transactionId: Long? = null,
    val note: String = "",
    val timestampEpochMs: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "recurring_rules",
    indices = [Index(value = ["isPaused", "nextDueEpochDay"])]
)
data class RecurringRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val type: TransactionType = TransactionType.EXPENSE,
    val amountMinor: Long,
    val currencyCode: String = "EUR",
    val accountId: Long,
    val targetAccountId: Long? = null,
    val categoryId: Long? = null,
    val paymentMethod: PaymentMethod = PaymentMethod.DIRECT_DEBIT,
    val merchant: String = "",
    val notes: String = "",
    val frequency: RecurrenceFrequency = RecurrenceFrequency.MONTHLY,
    val intervalCount: Int = 1,
    val nextDueEpochDay: Long,
    val endEpochDay: Long? = null,
    val autoPost: Boolean = true,
    val isPaused: Boolean = false,
    val isSubscription: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val syncUuid: String = newSyncUuid(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
@Entity(
    tableName = "recurring_price_history",
    foreignKeys = [
        ForeignKey(
            entity = RecurringRuleEntity::class,
            parentColumns = ["id"],
            childColumns = ["ruleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["ruleId"])]
)
data class RecurringPriceHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ruleId: Long,
    val oldAmountMinor: Long,
    val newAmountMinor: Long,
    val changedAtEpochMs: Long = System.currentTimeMillis(),
    val note: String = ""
)

@Serializable
@Entity(
    tableName = "categorisation_rules",
    indices = [Index(value = ["isEnabled", "priority"])]
)
data class CategorisationRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val matchType: RuleMatchType = RuleMatchType.CONTAINS,
    val pattern: String,
    val categoryId: Long,
    val transactionType: TransactionType? = null,
    val sourcePackage: String? = null,
    val accountId: Long? = null,
    val minAmountMinor: Long? = null,
    val maxAmountMinor: Long? = null,
    val priority: Int = 100,
    val isEnabled: Boolean = true,
    val syncUuid: String = newSyncUuid(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "merchant_corrections")
data class MerchantCorrectionEntity(
    @PrimaryKey val merchantNormalized: String,
    val lastCategoryId: Long,
    val correctionCount: Int = 1,
    val dismissed: Boolean = false
)

@Serializable
@Entity(tableName = "bank_app_configs")
data class BankAppConfigEntity(
    @PrimaryKey val packageName: String,
    val displayName: String,
    val isEnabled: Boolean = true,
    val linkedAccountId: Long? = null,
    val expenseCaptureMode: CaptureMode = CaptureMode.REVIEW,
    val incomeCaptureMode: CaptureMode = CaptureMode.REVIEW,
    val lastCaptureEpochMs: Long? = null,
    val totalCapturedCount: Int = 0
)

@Serializable
@Entity(
    tableName = "captured_notifications",
    indices = [
        Index(value = ["status", "createdAtEpochMs"]),
        Index(value = ["dedupeFingerprint"]),
        Index(value = ["notificationKey"])
    ]
)
data class CapturedNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val status: CaptureStatus = CaptureStatus.PENDING,
    val notificationKey: String,
    val packageName: String,
    val parsedType: TransactionType = TransactionType.EXPENSE,
    val amountMinor: Long = 0L,
    val currencyCode: String = "EUR",
    val merchant: String = "",
    val timestampEpochMs: Long,
    val maskedCard: String? = null,
    val reference: String? = null,
    val suggestedCategoryId: Long? = null,
    val targetAccountId: Long? = null,
    val confidenceScore: Int = 0, // 0..100
    val reason: String = "",
    val linkedTransactionId: Long? = null,
    val dedupeFingerprint: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "transaction_templates")
data class TransactionTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: TransactionType = TransactionType.EXPENSE,
    val amountMinor: Long,
    val currencyCode: String = "EUR",
    val accountId: Long,
    val categoryId: Long? = null,
    val merchant: String = "",
    val paymentMethod: PaymentMethod = PaymentMethod.CARD,
    val notes: String = "",
    val tagsCsv: String = "",
    val useCount: Int = 0
)

@Serializable
@Entity(tableName = "exchange_rates", primaryKeys = ["baseCurrency", "targetCurrency"])
data class ExchangeRateEntity(
    val baseCurrency: String,
    val targetCurrency: String,
    val rateMicros: Long, // rate * 1_000_000 (exact integer storage)
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val source: String = "manual"
)

@Serializable
@Entity(tableName = "backup_records", indices = [Index(value = ["createdAtEpochMs"])])
data class BackupRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val uriString: String,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val sizeBytes: Long = 0L,
    val isEncrypted: Boolean = false,
    val isAutomatic: Boolean = false,
    val status: String = "OK",
    val sha256: String = ""
)

@Serializable
@Entity(tableName = "debt_entries", indices = [Index(value = ["isSettled", "createdAtEpochMs"])])
data class DebtEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val personName: String,
    val direction: DebtDirection = DebtDirection.LENT,
    val amountMinor: Long,
    val settledAmountMinor: Long = 0L,
    val currencyCode: String = "EUR",
    val accountId: Long? = null,
    val dueEpochDay: Long? = null,
    val note: String = "",
    val isSettled: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val syncUuid: String = newSyncUuid(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "import_batches")
data class ImportBatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceFormat: String,
    val fileName: String,
    val importedCount: Int,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val isUndone: Boolean = false
)

/**
 * Tracks soft-deletions by syncUuid so deletions propagate across synced devices
 * without resurrecting removed records during merge.
 */
@Serializable
@Entity(
    tableName = "sync_tombstones",
    primaryKeys = ["entityType", "syncUuid"]
)
data class SyncTombstoneEntity(
    val entityType: String, // ACCOUNT, CATEGORY, TRANSACTION, BUDGET, GOAL, RECURRING, RULE, DEBT
    val syncUuid: String,
    val deletedAtEpochMs: Long = System.currentTimeMillis()
)
