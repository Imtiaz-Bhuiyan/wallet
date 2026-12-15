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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.AccountWithBalance
import app.imtiaz.wallet.domain.BudgetStatus
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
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

@Composable
fun AnalyticsScreen(
    transactions: List<TransactionEntity>,
    accounts: List<AccountWithBalance>,
    categories: List<CategoryEntity>,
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

    var selectedRange by remember { mutableStateOf(AnalyticsRange.D30) }
    var selectedAccountId by remember { mutableStateOf<Long?>(null) }

    val availableCurrencies = remember(accounts, transactions, prefs.defaultCurrency) {
        (accounts.map { it.account.currencyCode } + transactions.map { it.currencyCode } + prefs.defaultCurrency)
            .map { it.uppercase() }
            .distinct()
    }
    var selectedCurrency by remember(prefs.defaultCurrency) { mutableStateOf(prefs.defaultCurrency) }
    var selectedCategoryTooltip by remember { mutableStateOf<Long?>(null) }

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

    val scopedCurrent = remember(transactions, selectedCurrency, selectedAccountId, startDate, today) {
        transactions.filter { tx ->
            val d = Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zone).toLocalDate()
            tx.currencyCode.equals(selectedCurrency, ignoreCase = true) &&
                (selectedAccountId == null || tx.accountId == selectedAccountId) &&
                !d.isBefore(startDate) && !d.isAfter(today)
        }
    }

    val scopedPrevious = remember(transactions, selectedCurrency, selectedAccountId, prevStartDate, prevEndDate) {
        transactions.filter { tx ->
            val d = Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zone).toLocalDate()
            tx.currencyCode.equals(selectedCurrency, ignoreCase = true) &&
                (selectedAccountId == null || tx.accountId == selectedAccountId) &&
                !d.isBefore(prevStartDate) && !d.isAfter(prevEndDate)
        }
    }

    val currIncome = remember(scopedCurrent) { scopedCurrent.filter { it.type == TransactionType.INCOME }.sumOf { it.amountMinor } }
    val currExpense = remember(scopedCurrent) { scopedCurrent.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor } }
    val prevExpense = remember(scopedPrevious) { scopedPrevious.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor } }
    val currNet = currIncome - currExpense
    val expenseDeltaPct = if (prevExpense > 0L) (((currExpense - prevExpense).toDouble() / prevExpense) * 100).roundToInt() else null

    val catsById = remember(categories) { categories.associateBy { it.id } }

    // Spending by category
    val categorySlices = remember(scopedCurrent) {
        scopedCurrent.filter { it.type == TransactionType.EXPENSE }
            .groupBy { it.categoryId }
            .map { (catId, list) -> catId to list.sumOf { it.amountMinor } }
            .sortedByDescending { it.second }
    }

    // Monthly Income vs Expense & Net Savings (last 6 months)
    val last6Months = remember(today) { (5 downTo 0).map { YearMonth.from(today).minusMonths(it.toLong()) } }
    val monthlySeries = remember(transactions, selectedCurrency, selectedAccountId, last6Months) {
        last6Months.map { ym ->
            val inMonth = transactions.filter { tx ->
                val d = Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zone).toLocalDate()
                tx.currencyCode.equals(selectedCurrency, ignoreCase = true) &&
                    (selectedAccountId == null || tx.accountId == selectedAccountId) &&
                    YearMonth.from(d) == ym
            }
            val inc = inMonth.filter { it.type == TransactionType.INCOME }.sumOf { it.amountMinor }
            val exp = inMonth.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor }
            Triple(ym.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH), inc, exp)
        }
    }

    // Top Merchants
    val topMerchants = remember(scopedCurrent) {
        scopedCurrent.filter { it.type == TransactionType.EXPENSE && it.merchant.isNotBlank() }
            .groupBy { it.merchant }
            .map { (m, list) -> Triple(m, list.sumOf { it.amountMinor }, list.size) }
            .sortedByDescending { it.second }
            .take(6)
    }

    // Weekday spending
    val weekdayTotals = remember(scopedCurrent) {
        val map = scopedCurrent.filter { it.type == TransactionType.EXPENSE }
            .groupBy { Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone).dayOfWeek }
            .mapValues { (_, list) -> list.sumOf { it.amountMinor } }
        DayOfWeek.entries.map { dow ->
            dow.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).take(2) to (map[dow] ?: 0L)
        }
    }

    // Daily heatmap (last 28 days)
    val heatmapDays = remember(transactions, selectedCurrency, selectedAccountId, today) {
        val byDay = transactions.filter { tx ->
            tx.type == TransactionType.EXPENSE &&
                tx.currencyCode.equals(selectedCurrency, ignoreCase = true) &&
                (selectedAccountId == null || tx.accountId == selectedAccountId)
        }.groupBy { Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone).toLocalDate() }
            .mapValues { (_, list) -> list.sumOf { it.amountMinor } }

        (27 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            d to (byDay[d] ?: 0L)
        }
    }

    val chartAnim by animateFloatAsState(targetValue = 1f, animationSpec = tween(500), label = "chartDraw")

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = spacing.md, end = spacing.md, top = spacing.sm, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text("METRICS // LOCAL ENGINE", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Text("Analytics", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
            }
        }

        // Time range segmented switcher
        item {
            WalletSegmentedControl(
                options = AnalyticsRange.entries,
                selected = selectedRange,
                labelOf = { it.label },
                onSelect = { selectedRange = it }
            )
        }

        // Currency & Account filter chips (strictly never mixes currencies)
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(availableCurrencies) { cur ->
                    FilterChip(
                        selected = cur == selectedCurrency,
                        onClick = { selectedCurrency = cur },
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
                    icon = Icons.Outlined.Analytics
                )
            }
        } else {
            // Period comparison summary bento
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BentoCard(containerColor = colors.incomeSurface, borderColor = null, modifier = Modifier.weight(1f)) {
                        Text("INCOME", style = WalletTextStyles.dotBadge, color = colors.incomeText)
                        Spacer(Modifier.height(4.dp))
                        Text(MoneyMath.format(currIncome, selectedCurrency, moneyConfig), style = WalletTextStyles.amountCompact, color = colors.incomeText, maxLines = 1)
                    }
                    BentoCard(containerColor = colors.expenseSurface, borderColor = null, modifier = Modifier.weight(1f)) {
                        Text("EXPENSE", style = WalletTextStyles.dotBadge, color = colors.expenseText)
                        Spacer(Modifier.height(4.dp))
                        Text(MoneyMath.format(currExpense, selectedCurrency, moneyConfig), style = WalletTextStyles.amountCompact, color = colors.expenseText, maxLines = 1)
                        expenseDeltaPct?.let { pct ->
                            Text(
                                text = "${if (pct >= 0) "+" else ""}$pct% vs prev",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.expenseText
                            )
                        }
                    }
                    BentoCard(containerColor = colors.card, modifier = Modifier.weight(1f)) {
                        Text("NET", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            MoneyMath.format(currNet, selectedCurrency, moneyConfig, showPlusSign = true),
                            style = WalletTextStyles.amountCompact,
                            color = if (currNet >= 0L) colors.incomeText else colors.expenseText,
                            maxLines = 1
                        )
                    }
                }
            }

            // 1. Income vs Expenses Bar Chart (6 months)
            item {
                BentoCard {
                    WalletSectionHeader(title = "Income vs Expenses", badge = "6 MONTHS")
                    Spacer(Modifier.height(14.dp))
                    val maxBar = monthlySeries.maxOfOrNull { max(it.second, it.third) }?.coerceAtLeast(1L) ?: 1L
                    val incomeCol = colors.incomeText
                    val expenseCol = colors.expenseText
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                    ) {
                        val groupW = size.width / monthlySeries.size
                        val barW = (groupW * 0.28f).coerceAtMost(18.dp.toPx())
                        val gap = 4.dp.toPx()
                        monthlySeries.forEachIndexed { idx, (_, inc, exp) ->
                            val centerX = idx * groupW + groupW / 2f
                            val incH = (inc.toFloat() / maxBar) * size.height * chartAnim
                            val expH = (exp.toFloat() / maxBar) * size.height * chartAnim
                            drawRoundRect(
                                color = incomeCol,
                                topLeft = Offset(centerX - barW - gap / 2f, size.height - incH),
                                size = Size(barW, incH.coerceAtLeast(2f)),
                                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                            )
                            drawRoundRect(
                                color = expenseCol,
                                topLeft = Offset(centerX + gap / 2f, size.height - expH),
                                size = Size(barW, expH.coerceAtLeast(2f)),
                                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        monthlySeries.forEach { (lbl, _, _) ->
                            Text(
                                text = lbl,
                                style = WalletTextStyles.dotBadge,
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
            }

            // 2. Spending by Category Donut Chart (tap category to jump to Activity)
            if (categorySlices.isNotEmpty()) {
                item {
                    BentoCard {
                        WalletSectionHeader(title = "Spending by Category", badge = "TAP TO FILTER")
                        Spacer(Modifier.height(14.dp))
                        val totalExp = categorySlices.sumOf { it.second }.coerceAtLeast(1L)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(176.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.size(164.dp)) {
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
                                Text("TOTAL", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                                Text(
                                    MoneyMath.format(totalExp, selectedCurrency, moneyConfig),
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
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.bgSecondary)
                                        .clickable {
                                            selectedCategoryTooltip = catId
                                            if (catId != null) onCategoryTap(catId)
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
                    }
                }
            }

            // 3. Monthly Savings & Net Worth Trend Line
            item {
                BentoCard {
                    WalletSectionHeader(title = "Monthly Net Savings", badge = "TREND")
                    Spacer(Modifier.height(12.dp))
                    val netPoints = monthlySeries.map { it.second - it.third }
                    val minV = netPoints.minOrNull() ?: 0L
                    val maxV = netPoints.maxOrNull() ?: 1L
                    val span = (maxV - minV).coerceAtLeast(1L).toFloat()
                    val lineCol = colors.accent
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp)
                    ) {
                        val stepX = size.width / (netPoints.size - 1).coerceAtLeast(1)
                        val path = Path()
                        netPoints.forEachIndexed { i, v ->
                            val x = i * stepX
                            val y = size.height - ((v - minV) / span) * (size.height - 16.dp.toPx()) - 8.dp.toPx()
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, lineCol, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        netPoints.forEachIndexed { i, v ->
                            val x = i * stepX
                            val y = size.height - ((v - minV) / span) * (size.height - 16.dp.toPx()) - 8.dp.toPx()
                            drawCircle(lineCol, 4.dp.toPx(), Offset(x, y))
                        }
                    }
                }
            }

            // 4. Daily Spending Heatmap (28 days dot-matrix grid)
            item {
                BentoCard {
                    WalletSectionHeader(title = "Daily Spending Heatmap", badge = "28 DAYS")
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
                                            .background(cellColor),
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
                    WalletSectionHeader(title = "Spending by Weekday", badge = "PATTERN")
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
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(frac * 0.78f)
                                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                        .background(colors.secondaryAccent)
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
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            topMerchants.forEach { (merch, sum, count) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(merch, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        WalletSectionHeader(title = "Budgets & Recurring", badge = "SNAPSHOT")
                        Spacer(Modifier.height(8.dp))
                        budgets.take(3).forEach { bs ->
                            val pct = (bs.percentUsed * 100f).roundToInt()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(bs.budget.name, style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                Text("$pct% used", style = WalletTextStyles.dotBadge, color = if (pct >= 100) colors.expenseText else colors.incomeText)
                            }
                        }
                        if (recurringRules.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Active recurring rules: ${recurringRules.count { !it.isPaused }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}
