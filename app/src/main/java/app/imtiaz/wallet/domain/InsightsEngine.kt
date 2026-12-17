package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.RecurringRuleEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.database.entity.TransactionSplitEntity
import app.imtiaz.wallet.core.model.MoneyFormatConfig
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.TransactionType
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.roundToInt

data class SpendingInsight(
    val id: String,
    val tag: String,
    val headline: String,
    val detail: String,
    val tone: InsightTone
)

enum class InsightTone { POSITIVE, WARNING, NEUTRAL, INFO }

object InsightsEngine {

    /**
     * Generates purely local, deterministic financial insights without any external AI API.
     */
    fun generate(
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>,
        budgets: List<BudgetStatus>,
        recurringRules: List<RecurringRuleEntity>,
        currencyCode: String,
        moneyConfig: MoneyFormatConfig,
        today: LocalDate = LocalDate.now(),
        weekStartsMonday: Boolean = true,
        zoneId: ZoneId = ZoneId.systemDefault(),
        splitsByTxId: Map<Long, List<TransactionSplitEntity>> = emptyMap(),
        primaryBudgetId: Long? = null
    ): List<SpendingInsight> {
        val insights = mutableListOf<SpendingInsight>()
        val catById = categories.associateBy { it.id }

        val monthStart = today.withDayOfMonth(1)
        val prevMonthStart = monthStart.minusMonths(1)
        val prevMonthSameDay = prevMonthStart.plusDays((today.dayOfMonth - 1L).coerceAtMost(prevMonthStart.lengthOfMonth() - 1L))

        val currMonthExpenses = transactions.filter { tx ->
            AccountingEngine.spendingForTransaction(tx) > 0L &&
                tx.currencyCode.equals(currencyCode, ignoreCase = true) &&
                !toLocalDate(tx.timestampEpochMs, zoneId).isBefore(monthStart) &&
                !toLocalDate(tx.timestampEpochMs, zoneId).isAfter(today)
        }
        val prevMonthExpenses = transactions.filter { tx ->
            AccountingEngine.spendingForTransaction(tx) > 0L &&
                tx.currencyCode.equals(currencyCode, ignoreCase = true) &&
                !toLocalDate(tx.timestampEpochMs, zoneId).isBefore(prevMonthStart) &&
                !toLocalDate(tx.timestampEpochMs, zoneId).isAfter(prevMonthSameDay)
        }

        val currSum = currMonthExpenses.sumOf { AccountingEngine.spendingForTransaction(it) }
        val prevSum = prevMonthExpenses.sumOf { AccountingEngine.spendingForTransaction(it) }

        // 1. Month-over-month spending trend
        if (prevSum > 0L && currSum > 0L) {
            val pct = (((currSum - prevSum).toDouble() / prevSum.toDouble()) * 100.0).roundToInt()
            if (pct > 0) {
                insights += SpendingInsight(
                    id = "mom_up",
                    tag = "TREND",
                    headline = "Spending up $pct% vs last month",
                    detail = "${MoneyMath.format(currSum, currencyCode, moneyConfig)} so far vs ${MoneyMath.format(prevSum, currencyCode, moneyConfig)} by this point last month.",
                    tone = if (pct >= 15) InsightTone.WARNING else InsightTone.NEUTRAL
                )
            } else if (pct < 0) {
                insights += SpendingInsight(
                    id = "mom_down",
                    tag = "TREND",
                    headline = "Spending down ${abs(pct)}% vs last month",
                    detail = "You saved ${MoneyMath.format(prevSum - currSum, currencyCode, moneyConfig)} compared with the same point last month.",
                    tone = InsightTone.POSITIVE
                )
            }
        }

        // 2. Remaining daily budget allowance
        val overallBudget = BalanceAndBudgetEngine.selectPrimaryBudget(
            statuses = budgets,
            primaryBudgetId = primaryBudgetId,
            accountId = null,
            currencyCode = currencyCode
        )
        if (overallBudget != null) {
            val daily = MoneyMath.format(overallBudget.dailyAllowanceMinor, overallBudget.budget.currencyCode, moneyConfig)
            val pct = (overallBudget.percentUsed * 100).roundToInt()
            insights += SpendingInsight(
                id = "daily_allowance",
                tag = "BUDGET",
                headline = when (overallBudget.state) {
                    BudgetHealthState.OVERSPENT -> "${overallBudget.budget.name} exceeded ($pct%)"
                    BudgetHealthState.EXHAUSTED -> "${overallBudget.budget.name} fully used (100%)"
                    else -> "$daily/day remaining in ${overallBudget.budget.name}"
                },
                detail = "Used $pct% of your ${MoneyMath.format(overallBudget.effectiveLimitMinor, overallBudget.budget.currencyCode, moneyConfig)} limit.",
                tone = when {
                    overallBudget.state == BudgetHealthState.OVERSPENT -> InsightTone.WARNING
                    overallBudget.state == BudgetHealthState.EXHAUSTED || overallBudget.percentUsed >= 0.8f -> InsightTone.NEUTRAL
                    else -> InsightTone.POSITIVE
                }
            )
        }

        // 3. Weekly top category spend (split-aware)
        val firstDayOfWeek = if (weekStartsMonday) DayOfWeek.MONDAY else DayOfWeek.SUNDAY
        val weekStart = today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        val weekExpenses = currMonthExpenses.filter { !toLocalDate(it.timestampEpochMs, zoneId).isBefore(weekStart) }
        val topWeekCat = AccountingEngine.expandCategoryAllocations(weekExpenses, splitsByTxId, TransactionType.EXPENSE)
            .groupBy { it.categoryId }
            .mapValues { (_, list) -> list.sumOf { it.amountMinor } }
            .maxByOrNull { it.value }
        if (topWeekCat != null && topWeekCat.value > 0L) {
            val catName = topWeekCat.key?.let { catById[it]?.name } ?: "Uncategorised"
            insights += SpendingInsight(
                id = "week_cat",
                tag = "THIS WEEK",
                headline = "${MoneyMath.format(topWeekCat.value, currencyCode, moneyConfig)} on $catName this week",
                detail = "Your biggest spending category since ${weekStart.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}.",
                tone = InsightTone.INFO
            )
        }

        // 4. Highest spending category this month (split-aware)
        val topMonthCat = AccountingEngine.expandCategoryAllocations(currMonthExpenses, splitsByTxId, TransactionType.EXPENSE)
            .groupBy { it.categoryId }
            .mapValues { (_, list) -> list.sumOf { it.amountMinor } }
            .maxByOrNull { it.value }
        if (topMonthCat != null && topMonthCat.value > 0L) {
            val catName = topMonthCat.key?.let { catById[it]?.name } ?: "Uncategorised"
            val share = if (currSum > 0L) ((topMonthCat.value * 100L) / currSum).toInt() else 0
            insights += SpendingInsight(
                id = "top_cat",
                tag = "TOP CATEGORY",
                headline = "Highest spend is $catName ($share%)",
                detail = "${MoneyMath.format(topMonthCat.value, currencyCode, moneyConfig)} across this month.",
                tone = InsightTone.NEUTRAL
            )
        }

        // 5. Upcoming recurring payments in next 14 days
        val upcoming14 = recurringRules.filter { rule ->
            !rule.isPaused &&
                rule.type == TransactionType.EXPENSE &&
                rule.nextDueEpochDay in today.toEpochDay()..today.plusDays(14).toEpochDay()
        }
        if (upcoming14.isNotEmpty()) {
            val totalUpcoming = upcoming14
                .filter { it.currencyCode.equals(currencyCode, ignoreCase = true) }
                .sumOf { it.amountMinor }
            insights += SpendingInsight(
                id = "upcoming_bills",
                tag = "RECURRING",
                headline = "${upcoming14.size} upcoming payment${if (upcoming14.size == 1) "" else "s"} soon",
                detail = if (totalUpcoming > 0L) {
                    "Total ${MoneyMath.format(totalUpcoming, currencyCode, moneyConfig)} due within 14 days."
                } else {
                    "Check Recurring to review upcoming schedules."
                },
                tone = InsightTone.INFO
            )
        }

        // 6. No-spending days count this month
        val spendDays = currMonthExpenses.map { toLocalDate(it.timestampEpochMs, zoneId) }.toSet()
        val daysElapsed = today.dayOfMonth
        val noSpendDays = (daysElapsed - spendDays.size).coerceAtLeast(0)
        if (daysElapsed >= 3 && noSpendDays > 0) {
            insights += SpendingInsight(
                id = "no_spend",
                tag = "STREAK",
                headline = "$noSpendDays no-spending day${if (noSpendDays == 1) "" else "s"} this month",
                detail = "Keeping quiet days builds effortless monthly savings.",
                tone = InsightTone.POSITIVE
            )
        }

        if (insights.isEmpty()) {
            insights += SpendingInsight(
                id = "welcome",
                tag = "OFFLINE ENGINE",
                headline = "Add transactions to unlock insights",
                detail = "All trends, streaks, and daily allowances are computed locally on your device.",
                tone = InsightTone.INFO
            )
        }

        return insights
    }

    fun calculateNoSpendStreak(
        transactions: List<TransactionEntity>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Int {
        val expenseDates = transactions.asSequence()
            .filter { it.type == TransactionType.EXPENSE }
            .map { toLocalDate(it.timestampEpochMs, zoneId) }
            .toSet()
        var streak = 0
        var cursor = today
        while (streak < 365 && cursor !in expenseDates) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    private fun toLocalDate(epochMs: Long, zoneId: ZoneId): LocalDate =
        Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate()
}
