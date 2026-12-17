package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.TransactionType

/**
 * Result of validating a transaction and its optional split allocations at the repository boundary.
 */
sealed class TransactionValidationResult {
    data class Valid(
        val normalizedTx: TransactionEntity,
        val normalizedSplits: List<TransactionSplitEntity>
    ) : TransactionValidationResult()

    data class Invalid(val message: String) : TransactionValidationResult()
}

/**
 * One category-level monetary allocation derived from either a transaction's split rows
 * or its parent category (or transfer fee when applicable).
 */
data class CategoryAllocation(
    val transactionId: Long,
    val type: TransactionType,
    val categoryId: Long?,
    val accountId: Long,
    val currencyCode: String,
    val amountMinor: Long,
    val timestampEpochMs: Long,
    val isTransferFee: Boolean = false,
    val isFromSplit: Boolean = false
)

enum class AuditIssueType {
    INCOMPLETE_TRANSFER,
    SELF_TRANSFER,
    CROSS_CURRENCY_TRANSFER_MISSING_TARGET_AMOUNT,
    BROKEN_ACCOUNT_LINK,
    BROKEN_CATEGORY_LINK,
    SPLIT_SUM_MISMATCH,
    INVALID_SPLIT_AMOUNT
}

data class LedgerAuditIssue(
    val id: String,
    val type: AuditIssueType,
    val transactionId: Long,
    val summary: String,
    val detail: String,
    val proposedRepair: String
)

/**
 * Single source of truth for Wallet's accounting invariants:
 * - Transfer & split validation
 * - Spending / income / transfer-fee treatment
 * - Category allocation expansion (split rows win over parent category; uncategorised included)
 * - Non-destructive ledger audit
 */
object AccountingEngine {

    /**
     * Validates a transaction and optional split rows against actual accounts and categories.
     * Never silently turns an incomplete transfer into an expense or guesses a destination account.
     */
    fun validateTransaction(
        tx: TransactionEntity,
        splits: List<TransactionSplitEntity>,
        accountsById: Map<Long, AccountEntity>,
        categoriesById: Map<Long, CategoryEntity>
    ): TransactionValidationResult {
        val sourceAccount = accountsById[tx.accountId]
            ?: return TransactionValidationResult.Invalid("Selected source account does not exist.")

        val normalizedCurrency = tx.currencyCode.trim().uppercase().ifBlank { sourceAccount.currencyCode.uppercase() }

        when (tx.type) {
            TransactionType.TRANSFER -> {
                if (splits.isNotEmpty()) {
                    return TransactionValidationResult.Invalid("Split categories are not supported on transfers.")
                }
                if (tx.amountMinor <= 0L) {
                    return TransactionValidationResult.Invalid("Transfer amount must be greater than zero.")
                }
                if (tx.transferFeeMinor < 0L) {
                    return TransactionValidationResult.Invalid("Transfer fee cannot be negative.")
                }
                val targetId = tx.targetAccountId
                    ?: return TransactionValidationResult.Invalid("Select a destination account for this transfer.")
                if (targetId == tx.accountId) {
                    return TransactionValidationResult.Invalid("Source and destination accounts must be different.")
                }
                val targetAccount = accountsById[targetId]
                    ?: return TransactionValidationResult.Invalid("Selected destination account does not exist.")
                if (!normalizedCurrency.equals(sourceAccount.currencyCode, ignoreCase = true)) {
                    return TransactionValidationResult.Invalid(
                        "Transfer currency ($normalizedCurrency) does not match source account (${sourceAccount.currencyCode})."
                    )
                }
                val targetCur = tx.targetCurrencyCode?.trim()?.uppercase()?.ifBlank { targetAccount.currencyCode.uppercase() }
                    ?: targetAccount.currencyCode.uppercase()
                if (!targetCur.equals(targetAccount.currencyCode, ignoreCase = true)) {
                    return TransactionValidationResult.Invalid(
                        "Destination currency ($targetCur) does not match destination account (${targetAccount.currencyCode})."
                    )
                }

                val sameCurrency = sourceAccount.currencyCode.equals(targetAccount.currencyCode, ignoreCase = true)
                val resolvedTargetMinor = when {
                    sameCurrency -> tx.targetAmountMinor ?: tx.amountMinor
                    else -> tx.targetAmountMinor
                }
                if (resolvedTargetMinor == null || resolvedTargetMinor <= 0L) {
                    return TransactionValidationResult.Invalid(
                        "Enter a valid credited amount in ${targetAccount.currencyCode} for this cross-currency transfer."
                    )
                }
                // Check debit arithmetic won't overflow Long
                if (MoneyMath.safeAdd(tx.amountMinor, tx.transferFeeMinor) == null) {
                    return TransactionValidationResult.Invalid("Transfer amount plus fee exceeds numeric limit.")
                }

                val normalizedTx = tx.copy(
                    currencyCode = sourceAccount.currencyCode.uppercase(),
                    targetCurrencyCode = targetAccount.currencyCode.uppercase(),
                    targetAmountMinor = resolvedTargetMinor,
                    categoryId = null
                )
                return TransactionValidationResult.Valid(normalizedTx, emptyList())
            }

            TransactionType.EXPENSE, TransactionType.INCOME -> {
                if (tx.amountMinor <= 0L) {
                    return TransactionValidationResult.Invalid("Amount must be greater than zero.")
                }
                if (!normalizedCurrency.equals(sourceAccount.currencyCode, ignoreCase = true)) {
                    return TransactionValidationResult.Invalid(
                        "Transaction currency ($normalizedCurrency) does not match account currency (${sourceAccount.currencyCode})."
                    )
                }
                if (tx.categoryId != null) {
                    val cat = categoriesById[tx.categoryId]
                    if (cat != null && cat.type != tx.type) {
                        return TransactionValidationResult.Invalid(
                            "Category '${cat.name}' is for ${cat.type.name.lowercase()}s, not ${tx.type.name.lowercase()}s."
                        )
                    }
                }
                if (splits.isNotEmpty()) {
                    var sum = 0L
                    for ((idx, sp) in splits.withIndex()) {
                        if (sp.amountMinor <= 0L) {
                            return TransactionValidationResult.Invalid("Split #${idx + 1} amount must be greater than zero.")
                        }
                        val cat = categoriesById[sp.categoryId]
                            ?: return TransactionValidationResult.Invalid("Split #${idx + 1} references a missing category.")
                        if (cat.type != tx.type) {
                            return TransactionValidationResult.Invalid(
                                "Split category '${cat.name}' is for ${cat.type.name.lowercase()}s, not ${tx.type.name.lowercase()}s."
                            )
                        }
                        sum = MoneyMath.safeAdd(sum, sp.amountMinor)
                            ?: return TransactionValidationResult.Invalid("Split total exceeds numeric limit.")
                    }
                    if (sum != tx.amountMinor) {
                        val diff = tx.amountMinor - sum
                        val diffLabel = MoneyMath.format(kotlin.math.abs(diff), normalizedCurrency)
                        val hint = if (diff > 0L) "$diffLabel unallocated" else "$diffLabel over total"
                        return TransactionValidationResult.Invalid(
                            "Split amounts must equal the transaction total exactly ($hint)."
                        )
                    }
                }
                val normalizedTx = tx.copy(
                    currencyCode = normalizedCurrency,
                    targetAccountId = null,
                    targetAmountMinor = null,
                    targetCurrencyCode = null,
                    transferFeeMinor = 0L,
                    transferGroupId = null
                )
                return TransactionValidationResult.Valid(normalizedTx, splits)
            }

            TransactionType.ADJUSTMENT -> {
                if (splits.isNotEmpty()) {
                    return TransactionValidationResult.Invalid("Split categories are not supported on balance adjustments.")
                }
                if (tx.amountMinor == 0L) {
                    return TransactionValidationResult.Invalid("Adjustment amount cannot be zero.")
                }
                val normalizedTx = tx.copy(
                    currencyCode = normalizedCurrency,
                    targetAccountId = null,
                    targetAmountMinor = null,
                    targetCurrencyCode = null,
                    transferFeeMinor = 0L,
                    transferGroupId = null
                )
                return TransactionValidationResult.Valid(normalizedTx, emptyList())
            }
        }
    }

    /**
     * Total spending in a single currency (EXPENSE principal + TRANSFER fees counted once).
     * Internal transfer principal is NEVER counted as spending.
     */
    fun spendingForTransaction(tx: TransactionEntity): Long = when (tx.type) {
        TransactionType.EXPENSE -> tx.amountMinor
        TransactionType.TRANSFER -> tx.transferFeeMinor.coerceAtLeast(0L)
        else -> 0L
    }

    /**
     * Total income in a single currency (INCOME only; internal transfers & adjustments excluded).
     */
    fun incomeForTransaction(tx: TransactionEntity): Long = when (tx.type) {
        TransactionType.INCOME -> tx.amountMinor
        else -> 0L
    }

    /**
     * Balance delta contributed by [tx] to a specific [accountId], covering:
     * INCOME (+amount), EXPENSE (-amount), ADJUSTMENT (+signed amount),
     * outgoing TRANSFER (-(amount + fee)), and incoming TRANSFER (+credited target amount).
     */
    fun balanceDeltaForAccount(tx: TransactionEntity, accountId: Long): Long {
        var delta = 0L
        if (tx.accountId == accountId) {
            delta += when (tx.type) {
                TransactionType.INCOME -> tx.amountMinor
                TransactionType.EXPENSE -> -tx.amountMinor
                TransactionType.TRANSFER -> -(tx.amountMinor + tx.transferFeeMinor.coerceAtLeast(0L))
                TransactionType.ADJUSTMENT -> tx.amountMinor
            }
        }
        if (tx.type == TransactionType.TRANSFER && tx.targetAccountId == accountId) {
            delta += (tx.targetAmountMinor ?: tx.amountMinor)
        }
        return delta
    }

    /**
     * Expands transactions into exact category allocations:
     * - If a transaction has split rows, uses the split rows (preserving exact total).
     * - Otherwise uses the parent categoryId (including null = Uncategorised so sums reconcile).
     * - For TRANSFERs with a positive fee, emits a spending allocation for the fee once (isTransferFee = true).
     */
    fun expandCategoryAllocations(
        transactions: List<TransactionEntity>,
        splitsByTxId: Map<Long, List<TransactionSplitEntity>>,
        targetType: TransactionType? = null
    ): List<CategoryAllocation> {
        val out = mutableListOf<CategoryAllocation>()
        for (tx in transactions) {
            when (tx.type) {
                TransactionType.EXPENSE, TransactionType.INCOME -> {
                    if (targetType != null && tx.type != targetType) continue
                    val splits = splitsByTxId[tx.id].orEmpty()
                    if (splits.isNotEmpty()) {
                        var allocated = 0L
                        for (sp in splits) {
                            allocated += sp.amountMinor
                            out += CategoryAllocation(
                                transactionId = tx.id,
                                type = tx.type,
                                categoryId = sp.categoryId,
                                accountId = tx.accountId,
                                currencyCode = tx.currencyCode,
                                amountMinor = sp.amountMinor,
                                timestampEpochMs = tx.timestampEpochMs,
                                isTransferFee = false,
                                isFromSplit = true
                            )
                        }
                        // If legacy data had an unallocated remainder, include it as uncategorised so totals reconcile
                        val remainder = tx.amountMinor - allocated
                        if (remainder > 0L) {
                            out += CategoryAllocation(
                                transactionId = tx.id,
                                type = tx.type,
                                categoryId = null,
                                accountId = tx.accountId,
                                currencyCode = tx.currencyCode,
                                amountMinor = remainder,
                                timestampEpochMs = tx.timestampEpochMs,
                                isTransferFee = false,
                                isFromSplit = false
                            )
                        }
                    } else {
                        out += CategoryAllocation(
                            transactionId = tx.id,
                            type = tx.type,
                            categoryId = tx.categoryId,
                            accountId = tx.accountId,
                            currencyCode = tx.currencyCode,
                            amountMinor = tx.amountMinor,
                            timestampEpochMs = tx.timestampEpochMs,
                            isTransferFee = false,
                            isFromSplit = false
                        )
                    }
                }
                TransactionType.TRANSFER -> {
                    if ((targetType == null || targetType == TransactionType.EXPENSE) && tx.transferFeeMinor > 0L) {
                        out += CategoryAllocation(
                            transactionId = tx.id,
                            type = TransactionType.EXPENSE,
                            categoryId = null,
                            accountId = tx.accountId,
                            currencyCode = tx.currencyCode,
                            amountMinor = tx.transferFeeMinor,
                            timestampEpochMs = tx.timestampEpochMs,
                            isTransferFee = true,
                            isFromSplit = false
                        )
                    }
                }
                TransactionType.ADJUSTMENT -> Unit
            }
        }
        return out
    }

    /**
     * Non-destructive ledger audit inspecting existing records for invalid transfers,
     * broken account/category references, or mismatched split allocations.
     */
    fun auditLedger(
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        transactions: List<TransactionEntity>,
        splits: List<TransactionSplitEntity>
    ): List<LedgerAuditIssue> {
        val accById = accounts.associateBy { it.id }
        val catById = categories.associateBy { it.id }
        val splitsByTx = splits.groupBy { it.transactionId }
        val issues = mutableListOf<LedgerAuditIssue>()

        for (tx in transactions) {
            if (tx.accountId !in accById) {
                issues += LedgerAuditIssue(
                    id = "acc_${tx.id}",
                    type = AuditIssueType.BROKEN_ACCOUNT_LINK,
                    transactionId = tx.id,
                    summary = "Missing source account on '${tx.merchant.ifBlank { tx.type.name }}'",
                    detail = "Transaction #${tx.id} references deleted account ID ${tx.accountId}.",
                    proposedRepair = "Review and reassign to an existing account."
                )
            }
            if (tx.categoryId != null && tx.categoryId !in catById) {
                issues += LedgerAuditIssue(
                    id = "cat_${tx.id}",
                    type = AuditIssueType.BROKEN_CATEGORY_LINK,
                    transactionId = tx.id,
                    summary = "Missing category on '${tx.merchant.ifBlank { tx.type.name }}'",
                    detail = "Transaction #${tx.id} references deleted category ID ${tx.categoryId}.",
                    proposedRepair = "Clear missing category link (mark Uncategorised)."
                )
            }
            if (tx.type == TransactionType.TRANSFER) {
                val target = tx.targetAccountId?.let { accById[it] }
                val source = accById[tx.accountId]
                when {
                    tx.targetAccountId == null || target == null -> {
                        issues += LedgerAuditIssue(
                            id = "tr_incomplete_${tx.id}",
                            type = AuditIssueType.INCOMPLETE_TRANSFER,
                            transactionId = tx.id,
                            summary = "Incomplete transfer '${tx.merchant.ifBlank { "Transfer" }}'",
                            detail = "Transfer #${tx.id} (${MoneyMath.format(tx.amountMinor, tx.currencyCode)}) has no valid destination account.",
                            proposedRepair = "Open editor and pick the destination account, or delete this entry."
                        )
                    }
                    tx.targetAccountId == tx.accountId -> {
                        issues += LedgerAuditIssue(
                            id = "tr_self_${tx.id}",
                            type = AuditIssueType.SELF_TRANSFER,
                            transactionId = tx.id,
                            summary = "Self-transfer on '${source?.name ?: "Account"}'",
                            detail = "Transfer #${tx.id} has identical source and destination accounts.",
                            proposedRepair = "Change destination account or remove the redundant transfer."
                        )
                    }
                    source != null && !source.currencyCode.equals(target.currencyCode, true) && (tx.targetAmountMinor == null || tx.targetAmountMinor <= 0L) -> {
                        issues += LedgerAuditIssue(
                            id = "tr_fx_${tx.id}",
                            type = AuditIssueType.CROSS_CURRENCY_TRANSFER_MISSING_TARGET_AMOUNT,
                            transactionId = tx.id,
                            summary = "Cross-currency transfer missing credited amount",
                            detail = "Transfer #${tx.id} (${source.currencyCode} -> ${target.currencyCode}) has no credited ${target.currencyCode} amount.",
                            proposedRepair = "Open editor and enter the exact amount credited in ${target.currencyCode}."
                        )
                    }
                }
            }
            val txSplits = splitsByTx[tx.id].orEmpty()
            if (txSplits.isNotEmpty()) {
                if (txSplits.any { it.amountMinor <= 0L }) {
                    issues += LedgerAuditIssue(
                        id = "split_neg_${tx.id}",
                        type = AuditIssueType.INVALID_SPLIT_AMOUNT,
                        transactionId = tx.id,
                        summary = "Non-positive split row on '${tx.merchant.ifBlank { "Transaction" }}'",
                        detail = "Transaction #${tx.id} contains a split row with amount <= 0.",
                        proposedRepair = "Open editor and remove or correct invalid split rows."
                    )
                }
                val sum = txSplits.sumOf { it.amountMinor }
                if (sum != tx.amountMinor) {
                    issues += LedgerAuditIssue(
                        id = "split_sum_${tx.id}",
                        type = AuditIssueType.SPLIT_SUM_MISMATCH,
                        transactionId = tx.id,
                        summary = "Split total mismatch on '${tx.merchant.ifBlank { "Transaction" }}'",
                        detail = "Splits sum to ${MoneyMath.format(sum, tx.currencyCode)} vs transaction total ${MoneyMath.format(tx.amountMinor, tx.currencyCode)}.",
                        proposedRepair = "Open editor to rebalance split allocations to match the parent total."
                    )
                }
            }
        }
        return issues
    }
}
