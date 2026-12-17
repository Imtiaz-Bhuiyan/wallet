package app.imtiaz.wallet.feature.analytics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.MoneyFormatConfig
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.AccountWithBalance
import app.imtiaz.wallet.domain.AccountingEngine
import app.imtiaz.wallet.domain.BalanceAndBudgetEngine
import app.imtiaz.wallet.domain.BudgetStatus
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class AnalyticsRange(val label: String, val days: Long) {
    D7("7D", 7L),
    D30("30D", 30L),
    D90("90D", 90L),
    YTD("YTD", 180L),
    Y1("1Y", 365L)
}

private data class FlowBucket(
    val label: String,
    val detailLabel: String,
    val incomeMinor: Long,
    val expenseMinor: Long
) {
    val netMinor: Long get() = incomeMinor - expenseMinor
}

private sealed interface DonutSelection {
    data object None : DonutSelection
    data class Slice(val categoryId: Long?) : DonutSelection
}

@Composable
fun AnalyticsScreen(
    transactions: List<TransactionEntity>,
    accounts: List<AccountWithBalance>,
    categories: List<CategoryEntity>,
    splitsByTxId: Map<Long, List<TransactionSplitEntity>> = emptyMap(),
    budgets: List<BudgetStatus>,
    recurringRules: List<RecurringRuleEntity>,
    prefs: UserPreferences,
    onCategoryTap: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = prefs.moneyFormatConfig()
    val zone = ZoneId.systemDefault()
    val today = remember { LocalDate.now() }
    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var selectedRangeName by rememberSaveable { mutableStateOf(AnalyticsRange.D30.name) }
    val selectedRange = remember(selectedRangeName) {
        runCatching { AnalyticsRange.valueOf(selectedRangeName) }.getOrDefault(AnalyticsRange.D30)
    }
    var selectedAccountId by rememberSaveable { mutableStateOf<Long?>(null) }

    val availableCurrencies = remember(accounts, transactions, prefs.defaultCurrency) {
        (accounts.map { it.account.currencyCode } + transactions.map { it.currencyCode } + prefs.defaultCurrency)
            .map { it.uppercase() }
            .distinct()
    }
    var selectedCurrency by rememberSaveable(prefs.defaultCurrency) { mutableStateOf(prefs.defaultCurrency) }
    var selectedBucketIdx by remember(selectedRange, selectedAccountId, selectedCurrency) { mutableStateOf<Int?>(null) }
    var selectedTrendIdx by remember(selectedRange, selectedAccountId, selectedCurrency) { mutableStateOf<Int?>(null) }
    var selectedCategoryTooltip by remember(selectedRange, selectedAccountId, selectedCurrency) {
        mutableStateOf<DonutSelection>(DonutSelection.None)
    }

    val startDate = remember(selectedRange, today) {
        when (selectedRange) {
            AnalyticsRange.YTD -> LocalDate.of(today.year, 1, 1)
            else -> today.minusDays(selectedRange.days - 1L)
        }
    }
    val rangeSpanDays = remember(startDate, today) {
        (today.toEpochDay() - startDate.toEpochDay() + 1L).coerceAtLeast(1L)
    }
    val prevStartDate = remember(startDate, rangeSpanDays) { startDate.minusDays(rangeSpanDays) }
    val prevEndDate = remember(startDate) { startDate.minusDays(1L) }

    val shortFmt = remember { DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH) }
    val currentWindowLabel = remember(startDate, today) { "${startDate.format(shortFmt)} – ${today.format(shortFmt)}" }
    val prevWindowLabel = remember(prevStartDate, prevEndDate) { "${prevStartDate.format(shortFmt)} – ${prevEndDate.format(shortFmt)}" }

    val (currStartMs, currEndExclMs) = remember(startDate, today, zone) {
        BalanceAndBudgetEngine.halfOpenRangeEpochMs(startDate, today, zone)
    }
    val (prevStartMs, prevEndExclMs) = remember(prevStartDate, prevEndDate, zone) {
        BalanceAndBudgetEngine.halfOpenRangeEpochMs(prevStartDate, prevEndDate, zone)
    }

    val scopedCurrent = remember(transactions, selectedCurrency, selectedAccountId, currStartMs, currEndExclMs) {
        transactions.filter { tx ->
            tx.currencyCode.equals(selectedCurrency, ignoreCase = true) &&
                (selectedAccountId == null || tx.accountId == selectedAccountId) &&
                tx.timestampEpochMs >= currStartMs && tx.timestampEpochMs < currEndExclMs
        }
    }
    val scopedPrevious = remember(transactions, selectedCurrency, selectedAccountId, prevStartMs, prevEndExclMs) {
        transactions.filter { tx ->
            tx.currencyCode.equals(selectedCurrency, ignoreCase = true) &&
                (selectedAccountId == null || tx.accountId == selectedAccountId) &&
                tx.timestampEpochMs >= prevStartMs && tx.timestampEpochMs < prevEndExclMs
        }
    }

    // Shared AccountingEngine totals (transfer fees counted once in spending; transfers excluded from income/spending principal)
    val currIncome = remember(scopedCurrent) { scopedCurrent.sumOf { AccountingEngine.incomeForTransaction(it) } }
    val currExpense = remember(scopedCurrent) { scopedCurrent.sumOf { AccountingEngine.spendingForTransaction(it) } }
    val currNet = currIncome - currExpense

    val prevIncome = remember(scopedPrevious) { scopedPrevious.sumOf { AccountingEngine.incomeForTransaction(it) } }
    val prevExpense = remember(scopedPrevious) { scopedPrevious.sumOf { AccountingEngine.spendingForTransaction(it) } }
    val prevNet = prevIncome - prevExpense

    val catsById = remember(categories) { categories.associateBy { it.id } }

    // Split-aware category totals (includes uncategorised + transfer fees so donut reconciles 100% with currExpense!)
    val categorySlices = remember(scopedCurrent, splitsByTxId) {
        AccountingEngine.expandCategoryAllocations(scopedCurrent, splitsByTxId, TransactionType.EXPENSE)
            .groupBy { it.categoryId }
            .map { (catId, list) -> catId to list.sumOf { it.amountMinor } }
            .sortedByDescending { it.second }
    }

    // Unified, smart-bucketed series tied strictly to the selectedRange (daily for 7D, weekly for 30D/90D, active months for YTD/1Y)
    val flowBuckets: List<FlowBucket> = remember(scopedCurrent, selectedRange, startDate, today, zone) {
        when (selectedRange) {
            AnalyticsRange.D7 -> {
                (0L until 7L).map { off ->
                    val d = startDate.plusDays(off)
                    val dayTxs = scopedCurrent.filter { Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone).toLocalDate() == d }
                    FlowBucket(
                        label = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).take(2),
                        detailLabel = d.format(shortFmt),
                        incomeMinor = dayTxs.sumOf { AccountingEngine.incomeForTransaction(it) },
                        expenseMinor = dayTxs.sumOf { AccountingEngine.spendingForTransaction(it) }
                    )
                }
            }
            AnalyticsRange.D30, AnalyticsRange.D90 -> {
                val bucketDays = if (selectedRange == AnalyticsRange.D30) 7L else 14L
                val buckets = mutableListOf<FlowBucket>()
                var cursor = startDate
                while (!cursor.isAfter(today)) {
                    val end = minOf(cursor.plusDays(bucketDays - 1L), today)
                    val (bStart, bEndExcl) = BalanceAndBudgetEngine.halfOpenRangeEpochMs(cursor, end, zone)
                    val slice = scopedCurrent.filter { it.timestampEpochMs in bStart until bEndExcl }
                    buckets += FlowBucket(
                        label = cursor.format(DateTimeFormatter.ofPattern("d/M", Locale.ENGLISH)),
                        detailLabel = "${cursor.format(shortFmt)} – ${end.format(shortFmt)}",
                        incomeMinor = slice.sumOf { AccountingEngine.incomeForTransaction(it) },
                        expenseMinor = slice.sumOf { AccountingEngine.spendingForTransaction(it) }
                    )
                    cursor = end.plusDays(1L)
                }
                buckets
            }
            AnalyticsRange.YTD, AnalyticsRange.Y1 -> {
                val allMonths = mutableListOf<YearMonth>()
                var ym = YearMonth.from(startDate)
                val endYm = YearMonth.from(today)
                while (!ym.isAfter(endYm)) {
                    allMonths += ym
                    ym = ym.plusMonths(1)
                }
                // Trim leading completely empty months so 1 month of data doesn't draw 5–11 empty bars!
                val firstActiveIdx = allMonths.indexOfFirst { m ->
                    scopedCurrent.any { YearMonth.from(Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone).toLocalDate()) == m }
                }
                val visibleMonths = if (firstActiveIdx >= 0) allMonths.drop(firstActiveIdx) else listOf(endYm)
                visibleMonths.map { m ->
                    val inMonth = scopedCurrent.filter {
                        YearMonth.from(Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone).toLocalDate()) == m
                    }
                    FlowBucket(
                        label = m.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                        detailLabel = m.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)),
                        incomeMinor = inMonth.sumOf { AccountingEngine.incomeForTransaction(it) },
                        expenseMinor = inMonth.sumOf { AccountingEngine.spendingForTransaction(it) }
                    )
                }
            }
        }
    }

    val topMerchants = remember(scopedCurrent) {
        scopedCurrent.filter { AccountingEngine.spendingForTransaction(it) > 0L && it.merchant.isNotBlank() }
            .groupBy { it.merchant }
            .map { (m, list) -> Triple(m, list.sumOf { AccountingEngine.spendingForTransaction(it) }, list.size) }
            .sortedByDescending { it.second }
            .take(6)
    }

    val weekdayTotals = remember(scopedCurrent, zone) {
        val map = scopedCurrent.filter { AccountingEngine.spendingForTransaction(it) > 0L }
            .groupBy { Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone).dayOfWeek }
            .mapValues { (_, list) -> list.sumOf { AccountingEngine.spendingForTransaction(it) } }
        DayOfWeek.entries.map { dow ->
            dow.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).take(2) to (map[dow] ?: 0L)
        }
    }

    // Daily heatmap scoped to the selected filter & up to last 28 days inside selected range
    val heatmapDays = remember(scopedCurrent, startDate, today, zone) {
        val byDay = scopedCurrent.filter { AccountingEngine.spendingForTransaction(it) > 0L }
            .groupBy { Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone).toLocalDate() }
            .mapValues { (_, list) -> list.sumOf { AccountingEngine.spendingForTransaction(it) } }
        val daysCount = minOf(28, rangeSpanDays.toInt()).coerceAtLeast(7)
        (daysCount - 1 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            d to (byDay[d] ?: 0L)
        }
    }

    val chartAnim by animateFloatAsState(targetValue = 1f, animationSpec = tween(420), label = "chartDraw")

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = spacing.md,
            end = spacing.md,
            top = spacing.sm,
            bottom = 124.dp + navBarBottomPadding
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text("METRICS // LOCAL ENGINE", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Text("Analytics", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                Text(
                    text = "$currentWindowLabel  (vs $prevWindowLabel)",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }

        // Time range segmented switcher
        item {
            WalletSegmentedControl(
                options = AnalyticsRange.entries,
                selected = selectedRange,
                labelOf = { it.label },
                onSelect = { selectedRangeName = it.name }
            )
        }

        // Currency & Account filter chips (never combines currencies!)
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(availableCurrencies) { cur ->
                    FilterChip(
                        selected = cur == selectedCurrency,
                        onClick = {
                            selectedCurrency = cur
                            if (selectedAccountId != null && accounts.none { it.account.id == selectedAccountId && it.account.currencyCode.equals(cur, true) }) {
                                selectedAccountId = null
                            }
                        },
                        label = { Text(cur) }
                    )
                }
                item {
                    FilterChip(
                        selected = selectedAccountId == null,
                        onClick = { selectedAccountId = null },
                        label = { Text("All Accounts") }
                    )
                }
                items(accounts.filter { it.account.currencyCode.equals(selectedCurrency, true) }) { ab ->
                    FilterChip(
                        selected = selectedAccountId == ab.account.id,
                        onClick = { selectedAccountId = ab.account.id },
                        label = { Text(ab.account.name) }
                    )
                }
            }
        }

        if (scopedCurrent.isEmpty()) {
            item {
                WalletEmptyState(
                    title = "No $selectedCurrency data in ${selectedRange.label}",
                    subtitle = "Add transactions or widen the date range to see charts, heatmaps, and comparisons.",
                    icon = Icons.Outlined.Analytics,
                    showMascot = prefs.pixelMascotEnabled
                )
            }
        } else {
            // Period comparison summary bento (Income, Expense, Net with absolute deltas & safe baseline logic)
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ComparisonMetricCard(
                        label = "INCOME",
                        currentMinor = currIncome,
                        previousMinor = prevIncome,
                        currency = selectedCurrency,
                        moneyConfig = moneyConfig,
                        prefix = "+",
                        containerColor = colors.incomeSurface,
                        contentColor = colors.incomeText,
                        modifier = Modifier.weight(1f)
                    )
                    ComparisonMetricCard(
                        label = "EXPENSE",
                        currentMinor = currExpense,
                        previousMinor = prevExpense,
                        currency = selectedCurrency,
                        moneyConfig = moneyConfig,
                        prefix = "-",
                        containerColor = colors.expenseSurface,
                        contentColor = colors.expenseText,
                        modifier = Modifier.weight(1f)
                    )
                    ComparisonMetricCard(
                        label = "NET",
                        currentMinor = currNet,
                        previousMinor = prevNet,
                        currency = selectedCurrency,
                        moneyConfig = moneyConfig,
                        prefix = "",
                        showPlusOnCurrent = true,
                        containerColor = colors.card,
                        contentColor = if (currNet >= 0L) colors.incomeText else colors.expenseText,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 1. Unified Income vs Expenses Bar Chart with interactive tap tooltip + text summary
            item {
                val bucketBadge = when (selectedRange) {
                    AnalyticsRange.D7 -> "DAILY"
                    AnalyticsRange.D30 -> "WEEKLY"
                    AnalyticsRange.D90 -> "2-WEEK"
                    AnalyticsRange.YTD, AnalyticsRange.Y1 -> "MONTHLY"
                }
                val activeIdx = selectedBucketIdx?.coerceIn(0, flowBuckets.lastIndex) ?: flowBuckets.lastIndex
                val activeBucket = flowBuckets.getOrNull(activeIdx)

                BentoCard {
                    WalletSectionHeader(title = "Income vs Expenses", badge = "${selectedRange.label} • $bucketBadge")
                    if (activeBucket != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${activeBucket.detailLabel}: +${MoneyMath.format(activeBucket.incomeMinor, selectedCurrency, moneyConfig)} in  •  -${MoneyMath.format(activeBucket.expenseMinor, selectedCurrency, moneyConfig)} out",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textPrimary
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    val maxBar = flowBuckets.maxOfOrNull { max(it.incomeMinor, it.expenseMinor) }?.coerceAtLeast(1L) ?: 1L
                    val incomeCol = colors.incomeText
                    val expenseCol = colors.expenseText
                    val highlightBg = colors.accent.copy(alpha = 0.14f)
                    val chartSummary = "Income vs Expenses chart across ${flowBuckets.size} ${bucketBadge.lowercase()} periods. Total income ${MoneyMath.format(currIncome, selectedCurrency, moneyConfig)}, total expenses ${MoneyMath.format(currExpense, selectedCurrency, moneyConfig)}."

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(144.dp)
                            .semantics { contentDescription = chartSummary }
                    ) {
                        val groupW = size.width / flowBuckets.size.coerceAtLeast(1)
                        val barW = (groupW * 0.28f).coerceIn(4.dp.toPx(), 18.dp.toPx())
                        val gap = 3.dp.toPx()
                        flowBuckets.forEachIndexed { idx, bucket ->
                            val centerX = idx * groupW + groupW / 2f
                            if (idx == activeIdx) {
                                drawRoundRect(
                                    color = highlightBg,
                                    topLeft = Offset(idx * groupW + 2f, 0f),
                                    size = Size((groupW - 4f).coerceAtLeast(4f), size.height),
                                    cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                                )
                            }
                            val incH = (bucket.incomeMinor.toFloat() / maxBar) * size.height * chartAnim
                            val expH = (bucket.expenseMinor.toFloat() / maxBar) * size.height * chartAnim
                            if (bucket.incomeMinor > 0L) {
                                drawRoundRect(
                                    color = incomeCol,
                                    topLeft = Offset(centerX - barW - gap / 2f, size.height - incH),
                                    size = Size(barW, incH.coerceAtLeast(3f)),
                                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                                )
                            }
                            if (bucket.expenseMinor > 0L) {
                                drawRoundRect(
                                    color = expenseCol,
                                    topLeft = Offset(centerX + gap / 2f, size.height - expH),
                                    size = Size(barW, expH.coerceAtLeast(3f)),
                                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    // Tappable bucket labels (accessible alternative to pointer coordinates!)
                    Row(modifier = Modifier.fillMaxWidth()) {
                        flowBuckets.forEachIndexed { idx, bucket ->
                            val isSel = idx == activeIdx
                            Text(
                                text = bucket.label,
                                style = WalletTextStyles.dotBadge,
                                color = if (isSel) (if (colors.isDark) colors.accent else colors.textPrimary) else colors.textSecondary,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { selectedBucketIdx = idx }
                                    .padding(vertical = 4.dp),
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // 2. Split-Aware Spending by Category Donut Chart + Drill-down
            if (categorySlices.isNotEmpty()) {
                item {
                    BentoCard {
                        WalletSectionHeader(title = "Spending by Category", badge = "SPLIT-AWARE")
                        Spacer(Modifier.height(12.dp))
                        val totalExp = categorySlices.sumOf { it.second }.coerceAtLeast(1L)
                        val selectedSlice = (selectedCategoryTooltip as? DonutSelection.Slice)?.let { sel ->
                            categorySlices.firstOrNull { it.first == sel.categoryId }
                        }
                        val donutDesc = categorySlices.take(5).joinToString(", ") { (cid, amt) ->
                            "${cid?.let { catsById[it]?.name } ?: "Uncategorised"} ${MoneyMath.format(amt, selectedCurrency, moneyConfig)}"
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(176.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(
                                modifier = Modifier
                                    .size(164.dp)
                                    .semantics { contentDescription = "Spending by category: $donutDesc" }
                            ) {
                                val stroke = Stroke(width = 24.dp.toPx(), cap = StrokeCap.Butt)
                                var startAngle = -90f
                                categorySlices.forEach { (catId, amt) ->
                                    val sweep = (amt.toFloat() / totalExp) * 360f * chartAnim
                                    val sliceColor = Color(catsById[catId]?.colorHex ?: 0xFFBCA7FF)
                                    drawArc(
                                        color = sliceColor,
                                        startAngle = startAngle,
                                        sweepAngle = (sweep - 2f).coerceAtLeast(1f),
                                        useCenter = false,
                                        style = stroke
                                    )
                                    startAngle += sweep
                                }
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = if (selectedSlice != null) {
                                        (selectedSlice.first?.let { catsById[it]?.name } ?: "Uncategorised").uppercase()
                                    } else "TOTAL",
                                    style = WalletTextStyles.dotBadge,
                                    color = colors.textSecondary,
                                    maxLines = 1
                                )
                                Text(
                                    MoneyMath.format(selectedSlice?.second ?: totalExp, selectedCurrency, moneyConfig),
                                    style = WalletTextStyles.amountMedium,
                                    color = colors.textPrimary
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            categorySlices.take(8).forEach { (catId, amt) ->
                                val cat = catId?.let { catsById[it] }
                                val pct = ((amt * 100L) / totalExp).toInt()
                                val isHighlighted = selectedCategoryTooltip == DonutSelection.Slice(catId)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isHighlighted) colors.accent.copy(alpha = 0.16f) else colors.bgSecondary)
                                        .clickable {
                                            if (isHighlighted && catId != null) {
                                                onCategoryTap(catId)
                                            } else {
                                                selectedCategoryTooltip = DonutSelection.Slice(catId)
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(Color(cat?.colorHex ?: 0xFFBCA7FF))
                                    )
                                    Text(
                                        text = cat?.name ?: "Uncategorised",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.textPrimary,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text("$pct%", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                                    Text(
                                        MoneyMath.format(amt, selectedCurrency, moneyConfig),
                                        style = WalletTextStyles.amountCompact,
                                        color = colors.textPrimary
                                    )
                                }
                            }
                        }
                        val drillCatId = (selectedCategoryTooltip as? DonutSelection.Slice)?.categoryId
                        if (drillCatId != null) {
                            Spacer(Modifier.height(8.dp))
                            TextButton(
                                onClick = { onCategoryTap(drillCatId) },
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Text("View matching Activity entries →", color = if (colors.isDark) colors.accent else colors.textPrimary)
                            }
                        }
                    }
                }
            }

            // 3. Net Savings Trend Line (unified with selectedRange + interactive point selector + text equivalent)
            item {
                val activeTIdx = selectedTrendIdx?.coerceIn(0, flowBuckets.lastIndex) ?: flowBuckets.lastIndex
                val activePoint = flowBuckets.getOrNull(activeTIdx)
                BentoCard {
                    WalletSectionHeader(title = "Net Cash Flow Trend", badge = selectedRange.label)
                    if (activePoint != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${activePoint.detailLabel}: ${MoneyMath.format(activePoint.netMinor, selectedCurrency, moneyConfig, showPlusSign = true)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (activePoint.netMinor >= 0L) colors.incomeText else colors.expenseText
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    val netPoints = flowBuckets.map { it.netMinor }
                    val minV = netPoints.minOrNull() ?: 0L
                    val maxV = netPoints.maxOrNull() ?: 1L
                    val span = (maxV - minV).coerceAtLeast(1L).toFloat()
                    val lineCol = colors.accent
                    val trendSummary = "Net cash flow trend over ${selectedRange.label}: total net ${MoneyMath.format(currNet, selectedCurrency, moneyConfig, showPlusSign = true)}."

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(108.dp)
                            .semantics { contentDescription = trendSummary }
                    ) {
                        val stepX = if (netPoints.size > 1) size.width / (netPoints.size - 1) else size.width / 2f
                        val path = Path()
                        netPoints.forEachIndexed { i, v ->
                            val x = if (netPoints.size > 1) i * stepX else size.width / 2f
                            val y = size.height - ((v - minV) / span) * (size.height - 16.dp.toPx()) - 8.dp.toPx()
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        if (netPoints.size > 1) {
                            drawPath(path, lineCol, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                        netPoints.forEachIndexed { i, v ->
                            val x = if (netPoints.size > 1) i * stepX else size.width / 2f
                            val y = size.height - ((v - minV) / span) * (size.height - 16.dp.toPx()) - 8.dp.toPx()
                            drawCircle(
                                color = lineCol,
                                radius = if (i == activeTIdx) 6.dp.toPx() else 3.5.dp.toPx(),
                                center = Offset(x, y)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        flowBuckets.forEachIndexed { idx, bucket ->
                            Text(
                                text = bucket.label,
                                style = WalletTextStyles.dotBadge,
                                color = if (idx == activeTIdx) (if (colors.isDark) colors.accent else colors.textPrimary) else colors.textSecondary,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { selectedTrendIdx = idx }
                                    .padding(vertical = 3.dp),
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // 4. Daily Spending Heatmap (scoped to current range, up to 28 days)
            item {
                BentoCard {
                    WalletSectionHeader(title = "Daily Spending Heatmap", badge = "${heatmapDays.size} DAYS")
                    Spacer(Modifier.height(10.dp))
                    val maxDay = heatmapDays.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        heatmapDays.chunked(7).forEach { week ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                week.forEach { (d, amt) ->
                                    val ratio = (amt.toFloat() / maxDay).coerceIn(0f, 1f)
                                    val cellColor = when {
                                        amt == 0L -> colors.bgSecondary
                                        ratio < 0.35f -> colors.accent.copy(alpha = 0.35f)
                                        ratio < 0.7f -> colors.highlightText.copy(alpha = 0.65f)
                                        else -> colors.expenseText.copy(alpha = 0.85f)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(30.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(cellColor)
                                            .semantics {
                                                contentDescription = "${d.format(shortFmt)}: ${MoneyMath.format(amt, selectedCurrency, moneyConfig)} spent"
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = d.dayOfMonth.toString(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (amt == 0L) colors.textSecondary else colors.textPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Spending by Weekday
            item {
                BentoCard {
                    WalletSectionHeader(title = "Spending by Weekday", badge = selectedRange.label)
                    Spacer(Modifier.height(12.dp))
                    val maxWd = weekdayTotals.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        weekdayTotals.forEach { (dayLabel, amt) ->
                            val frac = (amt.toFloat() / maxWd).coerceIn(0.06f, 1f)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics {
                                        contentDescription = "$dayLabel: ${MoneyMath.format(amt, selectedCurrency, moneyConfig)}"
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.65f)
                                        .height((82 * frac * chartAnim).dp)
                                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                        .background(if (amt == maxWd && amt > 0L) colors.accent else colors.secondaryAccent)
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(dayLabel, style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                            }
                        }
                    }
                }
            }

            // 6. Top Merchants
            if (topMerchants.isNotEmpty()) {
                item {
                    BentoCard {
                        WalletSectionHeader(title = "Top Merchants", badge = "${topMerchants.size}")
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            topMerchants.forEach { (name, sum, count) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(name, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("$count payment${if (count == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                                    }
                                    Text(
                                        MoneyMath.format(sum, selectedCurrency, moneyConfig),
                                        style = WalletTextStyles.amountCompact,
                                        color = colors.expenseText
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 7. Budget Progress & Recurring Summary
            if (budgets.isNotEmpty() || recurringRules.isNotEmpty()) {
                item {
                    BentoCard {
                        WalletSectionHeader(title = "Recurring & Budgets", badge = selectedCurrency)
                        Spacer(Modifier.height(8.dp))
                        val (estMo, estYr) = BalanceAndBudgetEngine.subscriptionCostSummary(recurringRules, selectedCurrency)
                        Text(
                            "Recurring bills: ${MoneyMath.format(estMo, selectedCurrency, moneyConfig)}/mo • ${MoneyMath.format(estYr, selectedCurrency, moneyConfig)}/yr",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary
                        )
                        if (budgets.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            budgets.filter { it.budget.currencyCode.equals(selectedCurrency, true) }.take(4).forEach { st ->
                                val pct = (st.percentUsed * 100).roundToInt()
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(st.budget.name, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                                    Text("$pct% used", style = MaterialTheme.typography.labelMedium, color = if (pct >= 100) colors.expenseText else colors.incomeText)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComparisonMetricCard(
    label: String,
    currentMinor: Long,
    previousMinor: Long,
    currency: String,
    moneyConfig: MoneyFormatConfig,
    prefix: String,
    showPlusOnCurrent: Boolean = false,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    val absDelta = currentMinor - previousMinor
    val deltaText = when {
        previousMinor == 0L && currentMinor == 0L -> "No change"
        previousMinor <= 0L -> "Δ ${MoneyMath.format(absDelta, currency, moneyConfig, showPlusSign = true)}"
        else -> {
            val pct = ((absDelta.toDouble() / abs(previousMinor).toDouble()) * 100.0).roundToInt()
            val sign = if (pct >= 0) "+" else ""
            "$sign$pct% (${MoneyMath.format(absDelta, currency, moneyConfig, showPlusSign = true)})"
        }
    }
    BentoCard(containerColor = containerColor, borderColor = null, modifier = modifier) {
        Text(label, style = WalletTextStyles.dotBadge, color = contentColor)
        Spacer(Modifier.height(4.dp))
        Text(
            text = "$prefix${MoneyMath.format(currentMinor, currency, moneyConfig, showPlusSign = showPlusOnCurrent)}",
            style = WalletTextStyles.amountCompact,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = deltaText,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor.copy(alpha = 0.85f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
