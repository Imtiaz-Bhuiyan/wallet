package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.database.dao.AccountBalanceDelta
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.*
import java.time.*
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.ceil
import kotlin.math.max

data class AccountWithBalance(
    val account: AccountEntity,
    val currentBalanceMinor: Long
)

data class BudgetStatus(
    val budget: BudgetEntity,
    val spentMinor: Long,
    val effectiveLimitMinor: Long,
    val remainingMinor: Long,
    val percentUsed: Float, // 0f..>1f
    val dailyAllowanceMinor: Long,
    val projectedTotalMinor: Long,
    val daysElapsed: Int,
    val totalDays: Int,
    val periodStart: LocalDate,
    val periodEnd: LocalDate
)

data class GoalProgress(
    val goal: SavingsGoalEntity,
    val percentComplete: Float,
    val remainingMinor: Long,
    val requiredMonthlyMinor: Long?,
    val estimatedCompletionDate: LocalDate?
)

object BalanceAndBudgetEngine {

    /**
     * Computes actual account balances = openingBalanceMinor + all historical direct deltas + incoming transfers.
     * Never uses only current month net change.
     */
    fun computeAccountBalances(
        accounts: List<AccountEntity>,
        directDeltas: List<AccountBalanceDelta>,
        incomingTransferDeltas: List<AccountBalanceDelta>
    ): List<AccountWithBalance> {
        val directMap = directDeltas.associate { it.accountId to it.deltaMinor }
        val inMap = incomingTransferDeltas.associate { it.accountId to it.deltaMinor }
        return accounts.map { acc ->
            val balance = acc.openingBalanceMinor +
                (directMap[acc.id] ?: 0L) +
                (inMap[acc.id] ?: 0L)
            AccountWithBalance(acc, balance)
        }
    }

    /**
     * Sums included accounts in a single currency (never mixes currencies without an explicit rate).
     */
    fun totalBalanceForCurrency(
        balances: List<AccountWithBalance>,
        currencyCode: String
    ): Long = balances
        .filter { !it.account.isArchived && it.account.includeInTotal && it.account.currencyCode.equals(currencyCode, ignoreCase = true) }
        .sumOf { it.currentBalanceMinor }

    fun periodBounds(
        period: BudgetPeriod,
        today: LocalDate = LocalDate.now(),
        weekStartsMonday: Boolean = true,
        financialMonthStartDay: Int = 1,
        customStartEpochDay: Long? = null,
        customEndEpochDay: Long? = null
    ): Pair<LocalDate, LocalDate> {
        return when (period) {
            BudgetPeriod.DAILY -> today to today
            BudgetPeriod.WEEKLY -> {
                val firstDay = if (weekStartsMonday) DayOfWeek.MONDAY else DayOfWeek.SUNDAY
                val start = today.with(TemporalAdjusters.previousOrSame(firstDay))
                start to start.plusDays(6)
            }
            BudgetPeriod.MONTHLY -> {
                val anchor = financialMonthStartDay.coerceIn(1, 28)
                val start = if (today.dayOfMonth >= anchor) {
                    today.withDayOfMonth(anchor)
                } else {
                    today.minusMonths(1).withDayOfMonth(anchor)
                }
                val end = start.plusMonths(1).minusDays(1)
                start to end
            }
            BudgetPeriod.YEARLY -> LocalDate.of(today.year, 1, 1) to LocalDate.of(today.year, 12, 31)
            BudgetPeriod.CUSTOM -> {
                val s = customStartEpochDay?.let { LocalDate.ofEpochDay(it) } ?: today.withDayOfMonth(1)
                val e = customEndEpochDay?.let { LocalDate.ofEpochDay(it) } ?: today.withDayOfMonth(today.lengthOfMonth())
                if (e.isBefore(s)) s to s else s to e
            }
        }
    }

    fun evaluateBudget(
        budget: BudgetEntity,
        transactions: List<TransactionEntity>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        weekStartsMonday: Boolean = true,
        financialMonthStartDay: Int = 1
    ): BudgetStatus {
        val (start, end) = periodBounds(
            period = budget.period,
            today = today,
            weekStartsMonday = weekStartsMonday,
            financialMonthStartDay = financialMonthStartDay,
            customStartEpochDay = budget.startEpochDay,
            customEndEpochDay = budget.endEpochDay
        )
        val startMs = start.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endMs = end.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L

        val spent = sumMatchingExpenses(budget, transactions, startMs, endMs)

        // Optional rollover: carry unspent balance from immediately preceding period (only positive surplus)
        var effectiveLimit = budget.amountMinor
        if (budget.rolloverEnabled && budget.period != BudgetPeriod.CUSTOM) {
            val prevRef = start.minusDays(1)
            val (prevStart, prevEnd) = periodBounds(budget.period, prevRef, weekStartsMonday, financialMonthStartDay)
            val prevStartMs = prevStart.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val prevEndMs = prevEnd.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
            val prevSpent = sumMatchingExpenses(budget, transactions, prevStartMs, prevEndMs)
            val surplus = (budget.amountMinor - prevSpent).coerceAtLeast(0L)
            effectiveLimit += surplus
        }

        val remaining = effectiveLimit - spent
        val percentUsed = if (effectiveLimit > 0L) spent.toFloat() / effectiveLimit.toFloat() else 0f
        val totalDays = (ChronoUnit.DAYS.between(start, end).toInt() + 1).coerceAtLeast(1)
        val daysElapsed = when {
            today.isBefore(start) -> 0
            today.isAfter(end) -> totalDays
            else -> ChronoUnit.DAYS.between(start, today).toInt() + 1
        }
        val daysRemaining = (totalDays - daysElapsed + 1).coerceAtLeast(1)
        val dailyAllowance = if (remaining > 0L) remaining / daysRemaining else 0L
        val projectedTotal = if (daysElapsed > 0) (spent * totalDays) / daysElapsed else spent

        return BudgetStatus(
            budget = budget,
            spentMinor = spent,
            effectiveLimitMinor = effectiveLimit,
            remainingMinor = remaining,
            percentUsed = percentUsed,
            dailyAllowanceMinor = dailyAllowance,
            projectedTotalMinor = projectedTotal,
            daysElapsed = daysElapsed,
            totalDays = totalDays,
            periodStart = start,
            periodEnd = end
        )
    }

    private fun sumMatchingExpenses(
        budget: BudgetEntity,
        transactions: List<TransactionEntity>,
        startMs: Long,
        endMs: Long
    ): Long {
        return transactions.asSequence()
            .filter { it.type == TransactionType.EXPENSE }
            .filter { it.timestampEpochMs in startMs..endMs }
            .filter { it.currencyCode.equals(budget.currencyCode, ignoreCase = true) }
            .filter { budget.categoryId == null || it.categoryId == budget.categoryId }
            .filter { budget.accountId == null || it.accountId == budget.accountId }
            .sumOf { it.amountMinor }
    }

    fun evaluateGoal(
        goal: SavingsGoalEntity,
        contributions: List<GoalContributionEntity>,
        today: LocalDate = LocalDate.now()
    ): GoalProgress {
        val remaining = (goal.targetAmountMinor - goal.currentAmountMinor).coerceAtLeast(0L)
        val pct = if (goal.targetAmountMinor > 0L) {
            (goal.currentAmountMinor.toFloat() / goal.targetAmountMinor.toFloat()).coerceIn(0f, 1f)
        } else 0f

        val requiredMonthly = goal.targetDateEpochDay?.let { targetDay ->
            val targetDate = LocalDate.ofEpochDay(targetDay)
            val daysLeft = ChronoUnit.DAYS.between(today, targetDate)
            if (daysLeft <= 0L || remaining == 0L) remaining
            else {
                val monthsLeft = max(1.0, daysLeft / 30.4375)
                ceil(remaining / monthsLeft).toLong()
            }
        }

        val estimatedCompletion = if (remaining == 0L) {
            today
        } else {
            val recentCutoffMs = today.minusDays(90).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val net90 = contributions
                .filter { it.timestampEpochMs >= recentCutoffMs }
                .sumOf { if (it.isWithdrawal) -it.amountMinor else it.amountMinor }
            if (net90 > 0L) {
                val dailyRate = net90 / 90.0
                val estDays = ceil(remaining / dailyRate).toLong().coerceAtMost(36500L)
                today.plusDays(estDays)
            } else {
                goal.targetDateEpochDay?.let { LocalDate.ofEpochDay(it) }
            }
        }

        return GoalProgress(
            goal = goal,
            percentComplete = pct,
            remainingMinor = remaining,
            requiredMonthlyMinor = requiredMonthly,
            estimatedCompletionDate = estimatedCompletion
        )
    }

    fun nextDueDate(current: LocalDate, frequency: RecurrenceFrequency, intervalCount: Int = 1): LocalDate {
        val step = intervalCount.coerceAtLeast(1).toLong()
        return when (frequency) {
            RecurrenceFrequency.DAILY -> current.plusDays(step)
            RecurrenceFrequency.WEEKLY -> current.plusWeeks(step)
            RecurrenceFrequency.BIWEEKLY -> current.plusWeeks(2L * step)
            RecurrenceFrequency.MONTHLY -> current.plusMonths(step)
            RecurrenceFrequency.QUARTERLY -> current.plusMonths(3L * step)
            RecurrenceFrequency.YEARLY -> current.plusYears(step)
            RecurrenceFrequency.CUSTOM_DAYS -> current.plusDays(step)
        }
    }

    /**
     * Normalises recurring expense rules into estimated monthly & yearly minor-unit cost for a currency.
     */
    fun subscriptionCostSummary(rules: List<RecurringRuleEntity>, currencyCode: String): Pair<Long, Long> {
        var yearlyTotal = 0L
        rules.filter { !it.isPaused && it.type == TransactionType.EXPENSE && it.currencyCode.equals(currencyCode, ignoreCase = true) }
            .forEach { rule ->
                val step = rule.intervalCount.coerceAtLeast(1)
                val annual = when (rule.frequency) {
                    RecurrenceFrequency.DAILY -> (rule.amountMinor * 365L) / step
                    RecurrenceFrequency.WEEKLY -> (rule.amountMinor * 52L) / step
                    RecurrenceFrequency.BIWEEKLY -> (rule.amountMinor * 26L) / step
                    RecurrenceFrequency.MONTHLY -> (rule.amountMinor * 12L) / step
                    RecurrenceFrequency.QUARTERLY -> (rule.amountMinor * 4L) / step
                    RecurrenceFrequency.YEARLY -> rule.amountMinor / step
                    RecurrenceFrequency.CUSTOM_DAYS -> (rule.amountMinor * 365L) / step
                }
                yearlyTotal += annual
            }
        return (yearlyTotal / 12L) to yearlyTotal
    }
}
