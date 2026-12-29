package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.database.entity.TransactionSplitEntity
import app.imtiaz.wallet.core.model.BudgetPeriod
import app.imtiaz.wallet.core.model.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class ExpensesCategoryRow(
    val categoryId: Long?,
    val name: String,
    val iconKey: String,
    val colorHex: Long,
    val amountMinor: Long,
    val percentage: Float, // 0f..1f
    val isTransferFeeBucket: Boolean = false
)

data class ExpensesMerchantRow(
    val merchant: String,
    val totalMinor: Long,
    val transactionCount: Int
)

data class ExpensesDailyPoint(
    val date: LocalDate,
    val totalMinor: Long
)

data class ExpenseListItem(
    val transaction: TransactionEntity,
    val displayedExpenseMinor: Long,
    val isTransferFeeOnly: Boolean,
    val splitCount: Int
)

data class ExpensesMonthSummary(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val currencyCode: String,
    val availableCurrencies: List<String>,
    val totalExpensesMinor: Long,
    val transferFeesMinor: Long,
    val transferFeeCount: Int,
    val transactionCount: Int,
    val dailyAverageMinor: Long,
    val categoryBreakdown: List<ExpensesCategoryRow>,
    val topMerchants: List<ExpensesMerchantRow>,
    val dailySpending: List<ExpensesDailyPoint>,
    val transactions: List<ExpenseListItem>
)

/**
 * Pure Kotlin accounting engine for the dedicated Monthly Expenses page.
 *
 * Guarantees exact reconciliation with Home's Expenses bento tile:
 * - Uses identical financial-month bounds via [BalanceAndBudgetEngine.periodBounds] and half-open
 *   DST-safe ranges via [BalanceAndBudgetEngine.halfOpenRangeEpochMs].
 * - Uses integer minor units (`Long`) and [AccountingEngine.spendingForTransaction] /
 *   [AccountingEngine.expandCategoryAllocations].
 * - Counts transfer fees once in spending (and labels them clearly); never counts internal transfer principal.
 * - Counts split transactions once in totals and allocates them across categories by their split amounts.
 * - Strictly scopes to one currency at a time; never adds different currencies together.
 */
object ExpensesMonthEngine {

    const val TRANSFER_FEES_FILTER_ID: Long = -2L
    const val UNCATEGORISED_FILTER_ID: Long = -1L

    fun financialMonthBounds(
        today: LocalDate,
        financialMonthStartDay: Int,
        monthOffset: Int = 0
    ): Pair<LocalDate, LocalDate> {
        val (currentStart, _) = BalanceAndBudgetEngine.periodBounds(
            period = BudgetPeriod.MONTHLY,
            today = today,
            weekStartsMonday = true,
            financialMonthStartDay = financialMonthStartDay
        )
        val shiftedStart = currentStart.plusMonths(monthOffset.toLong())
        val shiftedEnd = shiftedStart.plusMonths(1).minusDays(1)
        return shiftedStart to shiftedEnd
    }

    fun compute(
        transactions: List<TransactionEntity>,
        splitsByTxId: Map<Long, List<TransactionSplitEntity>>,
        categoriesById: Map<Long, CategoryEntity>,
        accountsById: Map<Long, AccountEntity>,
        startDate: LocalDate,
        endDate: LocalDate,
        defaultCurrency: String,
        selectedCurrency: String? = null,
        accountIdFilter: Long? = null,
        categoryIdFilter: Long? = null, // null = All, UNCATEGORISED_FILTER_ID = Uncategorised, TRANSFER_FEES_FILTER_ID = Transfer fees, >0 = categoryId
        searchQuery: String = "",
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ExpensesMonthSummary {
        val (startMs, endExclMs) = BalanceAndBudgetEngine.halfOpenRangeEpochMs(startDate, endDate, zoneId)
        val inPeriodAllCurrencies = transactions.filter { tx ->
            tx.timestampEpochMs >= startMs &&
                tx.timestampEpochMs < endExclMs &&
                AccountingEngine.spendingForTransaction(tx) > 0L
        }

        val availableCurrencies = buildList {
            add(defaultCurrency.uppercase())
            inPeriodAllCurrencies.map { it.currencyCode.uppercase() }.distinct().sorted().forEach { c ->
                if (c !in this) add(c)
            }
        }
        val activeCurrency = selectedCurrency?.uppercase()?.takeIf { it in availableCurrencies }
            ?: defaultCurrency.uppercase()

        val query = searchQuery.trim().lowercase()

        // Base transactions for selected currency + account + search (before category filter, so category pills show real breakdown)
        val currencyAndAccountTxs = inPeriodAllCurrencies.filter { tx ->
            if (!tx.currencyCode.equals(activeCurrency, ignoreCase = true)) return@filter false
            if (accountIdFilter != null && tx.accountId != accountIdFilter) return@filter false
            if (query.isNotEmpty()) {
                val accName = accountsById[tx.accountId]?.name.orEmpty().lowercase()
                val parentCatName = tx.categoryId?.let { categoriesById[it]?.name.orEmpty().lowercase() }.orEmpty()
                val splitCatNames = splitsByTxId[tx.id].orEmpty()
                    .mapNotNull { categoriesById[it.categoryId]?.name?.lowercase() }
                    .joinToString(" ")
                val feeLabel = if (tx.type == TransactionType.TRANSFER && tx.transferFeeMinor > 0L) "transfer fee" else ""
                val matches = tx.merchant.lowercase().contains(query) ||
                    tx.notes.lowercase().contains(query) ||
                    tx.tagsCsv.lowercase().contains(query) ||
                    accName.contains(query) ||
                    parentCatName.contains(query) ||
                    splitCatNames.contains(query) ||
                    feeLabel.contains(query)
                if (!matches) return@filter false
            }
            true
        }

        // Expand exact spending allocations via AccountingEngine (split-aware + transfer fees counted once)
        val allAllocations = AccountingEngine.expandCategoryAllocations(
            transactions = currencyAndAccountTxs,
            splitsByTxId = splitsByTxId,
            targetType = TransactionType.EXPENSE
        )

        val filteredAllocations = when (categoryIdFilter) {
            null -> allAllocations
            TRANSFER_FEES_FILTER_ID -> allAllocations.filter { it.isTransferFee }
            UNCATEGORISED_FILTER_ID -> allAllocations.filter { !it.isTransferFee && it.categoryId == null }
            else -> allAllocations.filter { !it.isTransferFee && it.categoryId == categoryIdFilter }
        }

        val totalExpensesMinor = filteredAllocations.sumOf { it.amountMinor }
        val transferFeeAllocs = filteredAllocations.filter { it.isTransferFee }
        val transferFeesMinor = transferFeeAllocs.sumOf { it.amountMinor }
        val transferFeeCount = transferFeeAllocs.size

        // Category breakdown (always grouped cleanly by category + dedicated Transfer Fees bucket)
        data class BucketKey(val categoryId: Long?, val isTransferFee: Boolean)
        val byBucket = linkedMapOf<BucketKey, Long>()
        for (alloc in filteredAllocations) {
            val key = BucketKey(
                categoryId = if (alloc.isTransferFee) null else alloc.categoryId,
                isTransferFee = alloc.isTransferFee
            )
            byBucket[key] = (byBucket[key] ?: 0L) + alloc.amountMinor
        }

        val categoryBreakdown = byBucket.entries
            .sortedByDescending { it.value }
            .map { (key, amount) ->
                val pct = if (totalExpensesMinor > 0L) amount.toFloat() / totalExpensesMinor.toFloat() else 0f
                if (key.isTransferFee) {
                    ExpensesCategoryRow(
                        categoryId = TRANSFER_FEES_FILTER_ID,
                        name = "Transfer Fees",
                        iconKey = "swap",
                        colorHex = 0xFFFFD66B,
                        amountMinor = amount,
                        percentage = pct,
                        isTransferFeeBucket = true
                    )
                } else {
                    val cat = key.categoryId?.let { categoriesById[it] }
                    ExpensesCategoryRow(
                        categoryId = key.categoryId ?: UNCATEGORISED_FILTER_ID,
                        name = cat?.name ?: "Uncategorised",
                        iconKey = cat?.iconKey ?: "tag",
                        colorHex = cat?.colorHex ?: 0xFF8E8E93,
                        amountMinor = amount,
                        percentage = pct,
                        isTransferFeeBucket = false
                    )
                }
            }

        // Displayed amount per transaction (exact split portion when category-filtered, exact fee for transfers)
        val amountByTxId = linkedMapOf<Long, Long>()
        for (alloc in filteredAllocations) {
            amountByTxId[alloc.transactionId] = (amountByTxId[alloc.transactionId] ?: 0L) + alloc.amountMinor
        }

        val txById = currencyAndAccountTxs.associateBy { it.id }
        val listItems = amountByTxId.entries
            .mapNotNull { (txId, amt) ->
                val tx = txById[txId] ?: return@mapNotNull null
                if (amt <= 0L) return@mapNotNull null
                ExpenseListItem(
                    transaction = tx,
                    displayedExpenseMinor = amt,
                    isTransferFeeOnly = tx.type == TransactionType.TRANSFER,
                    splitCount = splitsByTxId[tx.id].orEmpty().size
                )
            }
            .sortedWith(
                compareByDescending<ExpenseListItem> { it.transaction.timestampEpochMs }
                    .thenByDescending { it.transaction.id }
            )

        // Top merchants
        val merchantTotals = linkedMapOf<String, Pair<String, Long>>() // normalized -> (display, total)
        val merchantCounts = linkedMapOf<String, Int>()
        for (item in listItems) {
            val rawLabel = when {
                item.isTransferFeeOnly -> item.transaction.merchant.ifBlank { "Transfer fee" }
                else -> item.transaction.merchant.ifBlank { "Other expense" }
            }.trim()
            val normKey = rawLabel.lowercase()
            val prev = merchantTotals[normKey]
            merchantTotals[normKey] = (prev?.first ?: rawLabel) to ((prev?.second ?: 0L) + item.displayedExpenseMinor)
            merchantCounts[normKey] = (merchantCounts[normKey] ?: 0) + 1
        }
        val topMerchants = merchantTotals.entries
            .sortedByDescending { it.value.second }
            .take(6)
            .map { (normKey, pair) ->
                ExpensesMerchantRow(
                    merchant = pair.first,
                    totalMinor = pair.second,
                    transactionCount = merchantCounts[normKey] ?: 1
                )
            }

        // Daily spending series for every calendar day in [startDate..endDate]
        val totalDaysInMonth = (ChronoUnit.DAYS.between(startDate, endDate).toInt() + 1).coerceAtLeast(1)
        val dailyTotalsMap = linkedMapOf<LocalDate, Long>()
        for (d in 0 until totalDaysInMonth) {
            dailyTotalsMap[startDate.plusDays(d.toLong())] = 0L
        }
        for (alloc in filteredAllocations) {
            val date = Instant.ofEpochMilli(alloc.timestampEpochMs).atZone(zoneId).toLocalDate()
            if (date in dailyTotalsMap) {
                dailyTotalsMap[date] = (dailyTotalsMap[date] ?: 0L) + alloc.amountMinor
            }
        }
        val dailySpending = dailyTotalsMap.entries.map { ExpensesDailyPoint(it.key, it.value) }

        val elapsedDays = when {
            today.isBefore(startDate) -> 0
            today.isAfter(endDate) -> totalDaysInMonth
            else -> (ChronoUnit.DAYS.between(startDate, today).toInt() + 1).coerceAtLeast(1)
        }
        val dailyAverage = if (elapsedDays > 0 && totalExpensesMinor > 0L) {
            totalExpensesMinor / elapsedDays
        } else 0L

        return ExpensesMonthSummary(
            startDate = startDate,
            endDate = endDate,
            currencyCode = activeCurrency,
            availableCurrencies = availableCurrencies,
            totalExpensesMinor = totalExpensesMinor,
            transferFeesMinor = transferFeesMinor,
            transferFeeCount = transferFeeCount,
            transactionCount = listItems.size,
            dailyAverageMinor = dailyAverage,
            categoryBreakdown = categoryBreakdown,
            topMerchants = topMerchants,
            dailySpending = dailySpending,
            transactions = listItems
        )
    }
}
