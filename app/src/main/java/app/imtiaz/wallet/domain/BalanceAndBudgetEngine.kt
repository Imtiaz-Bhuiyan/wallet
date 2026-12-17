package app.imtiaz.wallet.domain

import app.imtiaz.wallet.core.database.dao.AccountBalanceDelta
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.model.*
import java.math.BigDecimal
import java.time.*
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.ceil
import kotlin.math.max

data class AccountWithBalance(
    val account: AccountEntity,
    val currentBalanceMinor: Long
)

data class CurrencyBalanceGroup(
    val currencyCode: String,
    val totalBalanceMinor: Long,
    val accountCount: Int
)

data class ConvertedCurrencyAggregate(
    val targetCurrency: String,
    val convertedTotalMinor: Long,
    val rateSources: Map<String, String>, // currency -> source label
    val oldestRateEpochMs: Long
)

data class AccountSlideMetrics(
    val accountId: Long?, // null = All Included Accounts for currencyCode
    val title: String,
    val subtitle: String,
    val currencyCode: String,
    val currentBalanceMinor: Long,
    val monthIncomeMinor: Long,
    val monthExpenseMinor: Long,
    val monthNetMinor: Long,
    val monthBalanceChangeMinor: Long,
    val balanceHistoryPoints: List<Long>,
    val hasTrendActivity: Boolean,
    val cardColorHex: Long? = null
)

enum class BudgetHealthState {
    NO_BUDGET,
    ON_TRACK,
    EXHAUSTED,
    OVERSPENT
}

data class BudgetStatus(
    val budget: BudgetEntity,
    val spentMinor: Long,
    val effectiveLimitMinor: Long,
    val remainingMinor: Long,
    val percentUsed: Float, // 0f..>1f
    val dailyAllowanceMinor: Long,
    val dailyAllowanceRemainderMinor: Long = 0L,
    val daysRemainingInclusive: Int = 0,
    val state: BudgetHealthState = BudgetHealthState.ON_TRACK,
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

enum class UpcomingBillState {
    UPCOMING,
    DUE_TODAY,
    OVERDUE,
    PAID,
    PAUSED
}

data class UpcomingBillItem(
    val rule: RecurringRuleEntity,
    val accountName: String,
    val dueDate: LocalDate,
    val state: UpcomingBillState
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
     * Sums included, non-archived accounts in a single currency (never mixes currencies without an explicit rate).
     */
    fun totalBalanceForCurrency(
        balances: List<AccountWithBalance>,
        currencyCode: String
    ): Long = balances
        .filter { !it.account.isArchived && it.account.includeInTotal && it.account.currencyCode.equals(currencyCode, ignoreCase = true) }
        .sumOf { it.currentBalanceMinor }

    /**
     * Groups all included, non-archived account balances strictly by currency.
     * Never sums raw EUR + USD.
     */
    fun groupIncludedBalancesByCurrency(
        balances: List<AccountWithBalance>
    ): List<CurrencyBalanceGroup> = balances
        .filter { !it.account.isArchived && it.account.includeInTotal }
        .groupBy { it.account.currencyCode.uppercase() }
        .map { (cur, list) ->
            CurrencyBalanceGroup(
                currencyCode = cur,
                totalBalanceMinor = list.sumOf { it.currentBalanceMinor },
                accountCount = list.size
            )
        }
        .sortedByDescending { it.accountCount }

    /**
     * Converts grouped currency balances into [targetCurrency] ONLY if an explicit rate exists for every foreign currency.
     * Returns null if any required exchange rate is missing (never relabels EUR as USD).
     */
    fun convertGroupedBalances(
        groups: List<CurrencyBalanceGroup>,
        targetCurrency: String,
        rates: List<ExchangeRateEntity>
    ): ConvertedCurrencyAggregate? {
        if (groups.isEmpty()) return null
        val target = targetCurrency.uppercase()
        var total = 0L
        val sources = linkedMapOf<String, String>()
        var oldestTs = Long.MAX_VALUE

        for (group in groups) {
            val cur = group.currencyCode.uppercase()
            if (cur == target) {
                total = MoneyMath.safeAdd(total, group.totalBalanceMinor) ?: return null
                continue
            }
            val direct = rates.firstOrNull {
                it.baseCurrency.equals(cur, true) && it.targetCurrency.equals(target, true) && it.rateMicros > 0L
            }
            val inverse = if (direct == null) {
                rates.firstOrNull {
                    it.baseCurrency.equals(target, true) && it.targetCurrency.equals(cur, true) && it.rateMicros > 0L
                }
            } else null

            val rateBd: BigDecimal = when {
                direct != null -> {
                    sources[cur] = direct.source
                    oldestTs = minOf(oldestTs, direct.updatedAtEpochMs)
                    BigDecimal.valueOf(direct.rateMicros, 6)
                }
                inverse != null -> {
                    sources[cur] = "${inverse.source} (inv)"
                    oldestTs = minOf(oldestTs, inverse.updatedAtEpochMs)
                    BigDecimal.ONE.divide(BigDecimal.valueOf(inverse.rateMicros, 6), 8, java.math.RoundingMode.HALF_UP)
                }
                else -> return null
            }

            val converted = MoneyMath.convertMinor(group.totalBalanceMinor, cur, target, rateBd)
            total = MoneyMath.safeAdd(total, converted) ?: return null
        }

        return ConvertedCurrencyAggregate(
            targetCurrency = target,
            convertedTotalMinor = total,
            rateSources = sources,
            oldestRateEpochMs = if (oldestTs == Long.MAX_VALUE) 0L else oldestTs
        )
    }

    /**
     * Half-open date range `[startMs, endExclusiveMs)` in [zoneId], safe across DST transitions (e.g. Europe/Tallinn)
     * and exact midnight boundaries.
     */
    fun halfOpenRangeEpochMs(start: LocalDate, endInclusive: LocalDate, zoneId: ZoneId): Pair<Long, Long> {
        val startMs = start.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endExclusiveMs = endInclusive.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
        return startMs to endExclusiveMs
    }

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

    /**
     * Computes exact per-slide metrics (All Accounts + each active account) with isolated monthly cash flow,
     * true balance change, and true balance history sparkline (including transfers, fees, and adjustments).
     */
    fun buildHomeSlideMetrics(
        accounts: List<AccountWithBalance>,
        transactions: List<TransactionEntity>,
        defaultCurrency: String,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        weekStartsMonday: Boolean = true,
        financialMonthStartDay: Int = 1,
        trendDays: Int = 10
    ): List<AccountSlideMetrics> {
        val (monthStart, monthEnd) = periodBounds(
            BudgetPeriod.MONTHLY,
            today,
            weekStartsMonday,
            financialMonthStartDay
        )
        val (monthStartMs, monthEndExclMs) = halfOpenRangeEpochMs(monthStart, monthEnd, zoneId)
        val todayEndExclMs = today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()

        val activeIncludedDefault = accounts.filter {
            !it.account.isArchived && it.account.includeInTotal &&
                it.account.currencyCode.equals(defaultCurrency, ignoreCase = true)
        }
        val includedDefaultIds = activeIncludedDefault.map { it.account.id }.toSet()

        val slides = mutableListOf<AccountSlideMetrics>()

        // Slide 0: All Included Accounts (in defaultCurrency)
        slides += computeScopeSlide(
            accountId = null,
            scopeAccountIds = includedDefaultIds,
            title = "All Accounts",
            subtitle = "${activeIncludedDefault.size} included • ${defaultCurrency.uppercase()}",
            currencyCode = defaultCurrency.uppercase(),
            currentBalanceMinor = activeIncludedDefault.sumOf { it.currentBalanceMinor },
            transactions = transactions,
            monthStartMs = monthStartMs,
            monthEndExclMs = monthEndExclMs,
            todayEndExclMs = todayEndExclMs,
            today = today,
            zoneId = zoneId,
            trendDays = trendDays,
            cardColorHex = null
        )

        // Individual active account slides (each strictly isolated by its own accountId & currency!)
        accounts.filter { !it.account.isArchived }.forEach { ab ->
            val acc = ab.account
            slides += computeScopeSlide(
                accountId = acc.id,
                scopeAccountIds = setOf(acc.id),
                title = acc.name,
                subtitle = "${acc.type.label}${acc.maskedCardLast4?.let { " •••• $it" } ?: ""}",
                currencyCode = acc.currencyCode.uppercase(),
                currentBalanceMinor = ab.currentBalanceMinor,
                transactions = transactions,
                monthStartMs = monthStartMs,
                monthEndExclMs = monthEndExclMs,
                todayEndExclMs = todayEndExclMs,
                today = today,
                zoneId = zoneId,
                trendDays = trendDays,
                cardColorHex = acc.colorHex
            )
        }
        return slides
    }

    private fun computeScopeSlide(
        accountId: Long?,
        scopeAccountIds: Set<Long>,
        title: String,
        subtitle: String,
        currencyCode: String,
        currentBalanceMinor: Long,
        transactions: List<TransactionEntity>,
        monthStartMs: Long,
        monthEndExclMs: Long,
        todayEndExclMs: Long,
        today: LocalDate,
        zoneId: ZoneId,
        trendDays: Int,
        cardColorHex: Long?
    ): AccountSlideMetrics {
        // Filter transactions that are posted (<= todayEndExcl) and affect this scope
        var monthInc = 0L
        var monthExp = 0L
        var monthBalanceDelta = 0L

        // Back-out future-dated transactions from currentBalanceMinor so today's point reflects posted balance as of today
        var futureDelta = 0L
        val dailyDeltas = LongArray(trendDays)
        val trendStartDate = today.minusDays((trendDays - 1).toLong())
        val (trendStartMs, _) = halfOpenRangeEpochMs(trendStartDate, today, zoneId)
        var anyTrendTx = false

        for (tx in transactions) {
            var scopeDelta = 0L
            for (aid in scopeAccountIds) {
                scopeDelta += AccountingEngine.balanceDeltaForAccount(tx, aid)
            }
            val affectsSource = tx.accountId in scopeAccountIds

            if (tx.timestampEpochMs >= todayEndExclMs) {
                futureDelta += scopeDelta
                continue
            }

            if (tx.timestampEpochMs in monthStartMs until monthEndExclMs) {
                monthBalanceDelta += scopeDelta
                if (affectsSource && tx.currencyCode.equals(currencyCode, ignoreCase = true)) {
                    monthInc += AccountingEngine.incomeForTransaction(tx)
                    monthExp += AccountingEngine.spendingForTransaction(tx)
                }
            }

            if (scopeDelta != 0L && tx.timestampEpochMs in trendStartMs until todayEndExclMs) {
                val txDate = Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zoneId).toLocalDate()
                val idx = ChronoUnit.DAYS.between(trendStartDate, txDate).toInt()
                if (idx in 0 until trendDays) {
                    dailyDeltas[idx] += scopeDelta
                    anyTrendTx = true
                }
            }
        }

        val balanceAsOfToday = currentBalanceMinor - futureDelta
        val points = LongArray(trendDays)
        var running = balanceAsOfToday
        for (i in trendDays - 1 downTo 0) {
            points[i] = running
            running -= dailyDeltas[i]
        }

        return AccountSlideMetrics(
            accountId = accountId,
            title = title,
            subtitle = subtitle,
            currencyCode = currencyCode,
            currentBalanceMinor = currentBalanceMinor,
            monthIncomeMinor = monthInc,
            monthExpenseMinor = monthExp,
            monthNetMinor = monthInc - monthExp,
            monthBalanceChangeMinor = monthBalanceDelta,
            balanceHistoryPoints = points.toList(),
            hasTrendActivity = anyTrendTx,
            cardColorHex = cardColorHex
        )
    }

    /**
     * Selects the primary budget to surface on the dashboard:
     * 1. Explicit user-selected [primaryBudgetId] if active & matches currency/account scope.
     * 2. Active overall budget (categoryId == null) matching the account & currency.
     * 3. Active overall budget matching currency.
     * Never sums overlapping overall and category budgets together.
     */
    fun selectPrimaryBudget(
        statuses: List<BudgetStatus>,
        primaryBudgetId: Long?,
        accountId: Long?,
        currencyCode: String
    ): BudgetStatus? {
        val scopedCurrency = statuses.filter {
            it.budget.isActive && it.budget.currencyCode.equals(currencyCode, ignoreCase = true)
        }
        if (scopedCurrency.isEmpty()) return null

        if (primaryBudgetId != null) {
            val chosen = scopedCurrency.firstOrNull {
                it.budget.id == primaryBudgetId &&
                    (accountId == null || it.budget.accountId == null || it.budget.accountId == accountId)
            }
            if (chosen != null) return chosen
        }

        if (accountId != null) {
            val exactOverall = scopedCurrency.firstOrNull { it.budget.categoryId == null && it.budget.accountId == accountId }
            if (exactOverall != null) return exactOverall
        }

        return scopedCurrency.firstOrNull { it.budget.categoryId == null && it.budget.accountId == null }
            ?: scopedCurrency.firstOrNull { it.budget.categoryId == null }
            ?: scopedCurrency.firstOrNull { accountId == null || it.budget.accountId == null || it.budget.accountId == accountId }
    }

    fun evaluateBudget(
        budget: BudgetEntity,
        transactions: List<TransactionEntity>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        weekStartsMonday: Boolean = true,
        financialMonthStartDay: Int = 1,
        splitsByTxId: Map<Long, List<TransactionSplitEntity>> = emptyMap()
    ): BudgetStatus {
        val (start, end) = periodBounds(
            period = budget.period,
            today = today,
            weekStartsMonday = weekStartsMonday,
            financialMonthStartDay = financialMonthStartDay,
            customStartEpochDay = budget.startEpochDay,
            customEndEpochDay = budget.endEpochDay
        )
        val (startMs, endExclMs) = halfOpenRangeEpochMs(start, end, zoneId)
        val spent = sumMatchingExpenses(budget, transactions, splitsByTxId, startMs, endExclMs)

        // Optional rollover: carry unspent positive surplus from immediately preceding period
        var effectiveLimit = budget.amountMinor
        if (budget.rolloverEnabled && budget.period != BudgetPeriod.CUSTOM) {
            val prevRef = start.minusDays(1)
            val (prevStart, prevEnd) = periodBounds(budget.period, prevRef, weekStartsMonday, financialMonthStartDay)
            val (prevStartMs, prevEndExclMs) = halfOpenRangeEpochMs(prevStart, prevEnd, zoneId)
            val prevSpent = sumMatchingExpenses(budget, transactions, splitsByTxId, prevStartMs, prevEndExclMs)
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
        // Remaining calendar days INCLUDING today (0 after period end; never divides by zero!)
        val daysRemainingInclusive = when {
            today.isAfter(end) -> 0
            today.isBefore(start) -> totalDays
            else -> (ChronoUnit.DAYS.between(today, end).toInt() + 1).coerceAtLeast(1)
        }

        val dailyAllowance: Long
        val remainder: Long
        if (remaining > 0L && daysRemainingInclusive > 0) {
            dailyAllowance = remaining / daysRemainingInclusive
            remainder = remaining % daysRemainingInclusive
        } else {
            dailyAllowance = 0L
            remainder = 0L
        }

        val state = when {
            effectiveLimit <= 0L -> BudgetHealthState.NO_BUDGET
            remaining < 0L -> BudgetHealthState.OVERSPENT
            remaining == 0L -> BudgetHealthState.EXHAUSTED
            else -> BudgetHealthState.ON_TRACK
        }

        val projectedTotal = if (daysElapsed > 0) (spent * totalDays) / daysElapsed else spent

        return BudgetStatus(
            budget = budget,
            spentMinor = spent,
            effectiveLimitMinor = effectiveLimit,
            remainingMinor = remaining,
            percentUsed = percentUsed,
            dailyAllowanceMinor = dailyAllowance,
            dailyAllowanceRemainderMinor = remainder,
            daysRemainingInclusive = daysRemainingInclusive,
            state = state,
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
        splitsByTxId: Map<Long, List<TransactionSplitEntity>>,
        startMs: Long,
        endExclMs: Long
    ): Long {
        val inRange = transactions.filter { tx ->
            tx.timestampEpochMs >= startMs &&
                tx.timestampEpochMs < endExclMs &&
                tx.currencyCode.equals(budget.currencyCode, ignoreCase = true) &&
                (budget.accountId == null || tx.accountId == budget.accountId)
        }
        val allocations = AccountingEngine.expandCategoryAllocations(inRange, splitsByTxId, TransactionType.EXPENSE)
        return allocations.asSequence()
            .filter { budget.categoryId == null || it.categoryId == budget.categoryId }
            .sumOf { it.amountMinor }
    }

    /**
     * Computes upcoming/overdue/paid/paused recurring bill items for the next [horizonDays] days.
     */
    fun upcomingBills(
        rules: List<RecurringRuleEntity>,
        transactions: List<TransactionEntity>,
        accountsById: Map<Long, AccountEntity>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        horizonDays: Long = 14L
    ): List<UpcomingBillItem> {
        val cutoff = today.plusDays(horizonDays)
        return rules
            .filter { it.type == TransactionType.EXPENSE }
            .mapNotNull { rule ->
                val due = LocalDate.ofEpochDay(rule.nextDueEpochDay)
                if (!rule.isPaused && due.isAfter(cutoff)) return@mapNotNull null

                val (winStart, winEndExcl) = halfOpenRangeEpochMs(due.minusDays(2), due.plusDays(2), zoneId)
                val alreadyPaid = transactions.any { tx ->
                    tx.type == TransactionType.EXPENSE &&
                        tx.timestampEpochMs in winStart until winEndExcl &&
                        (tx.recurringRuleId == rule.id ||
                            (tx.amountMinor == rule.amountMinor &&
                                tx.currencyCode.equals(rule.currencyCode, true) &&
                                (DuplicateDetector.merchantsSimilar(
                                    DuplicateDetector.normalizeMerchant(tx.merchant),
                                    DuplicateDetector.normalizeMerchant(rule.merchant.ifBlank { rule.title })
                                ) || tx.accountId == rule.accountId)))
                }

                val state = when {
                    rule.isPaused -> UpcomingBillState.PAUSED
                    alreadyPaid -> UpcomingBillState.PAID
                    due.isBefore(today) -> UpcomingBillState.OVERDUE
                    due == today -> UpcomingBillState.DUE_TODAY
                    else -> UpcomingBillState.UPCOMING
                }

                UpcomingBillItem(
                    rule = rule,
                    accountName = accountsById[rule.accountId]?.name ?: "Account",
                    dueDate = due,
                    state = state
                )
            }
            .sortedWith(compareBy<UpcomingBillItem> { it.state == UpcomingBillState.PAUSED }.thenBy { it.dueDate })
    }

    fun evaluateGoal(
        goal: SavingsGoalEntity,
        contributions: List<GoalContributionEntity>,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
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
            val recentCutoffMs = today.minusDays(90).atStartOfDay(zoneId).toInstant().toEpochMilli()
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
