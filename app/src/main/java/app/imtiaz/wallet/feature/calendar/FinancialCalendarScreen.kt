package app.imtiaz.wallet.feature.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.RecurringRuleEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.feature.home.TransactionRowCard
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun FinancialCalendarScreen(
    transactions: List<TransactionEntity>,
    recurringRules: List<RecurringRuleEntity>,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    prefs: UserPreferences,
    onBack: () -> Unit,
    onAddOnDate: (LocalDate) -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = prefs.moneyFormatConfig()
    val zone = ZoneId.systemDefault()

    var currentMonth by remember { mutableStateOf(YearMonth.now()) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var heatmapEnabled by remember { mutableStateOf(true) }

    val accountsById = remember(accounts) { accounts.associateBy { it.id } }
    val categoriesById = remember(categories) { categories.associateBy { it.id } }

    val monthTxByDate = remember(transactions, currentMonth) {
        transactions.filter { tx ->
            YearMonth.from(Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zone).toLocalDate()) == currentMonth
        }.groupBy { tx ->
            Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zone).toLocalDate()
        }
    }

    val maxDailyExpense = remember(monthTxByDate) {
        monthTxByDate.values.maxOfOrNull { list ->
            list.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor }
        }?.coerceAtLeast(1L) ?: 1L
    }

    val upcomingByDate = remember(recurringRules, currentMonth) {
        recurringRules.filter { !it.isPaused }.groupBy { LocalDate.ofEpochDay(it.nextDueEpochDay) }
    }

    val selectedDayTxs = monthTxByDate[selectedDate].orEmpty()
    val selectedDayBills = upcomingByDate[selectedDate].orEmpty()

    val dayHeaders = remember(prefs.weekStartsMonday) {
        if (prefs.weekStartsMonday) listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
        else listOf("Su", "Mo", "Tu", "We", "Th", "Fr", "Sa")
    }

    val firstOfMonth = currentMonth.atDay(1)
    val leadingBlanks = if (prefs.weekStartsMonday) {
        (firstOfMonth.dayOfWeek.value - DayOfWeek.MONDAY.value + 7) % 7
    } else {
        firstOfMonth.dayOfWeek.value % 7
    }
    val calendarCells = remember(currentMonth, leadingBlanks) {
        buildList<LocalDate?> {
            repeat(leadingBlanks) { add(null) }
            for (d in 1..currentMonth.lengthOfMonth()) add(currentMonth.atDay(d))
            while (size % 7 != 0) add(null)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = spacing.md, end = spacing.md, top = spacing.sm, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, "Back", tint = colors.textPrimary)
                    }
                    Column {
                        Text("SCHEDULE // CASHFLOW", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Text("Calendar", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                    }
                }
                FilterChip(
                    selected = heatmapEnabled,
                    onClick = { heatmapEnabled = !heatmapEnabled },
                    label = { Text("Heatmap") }
                )
            }
        }

        // Month calendar card
        item {
            BentoCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = { currentMonth = currentMonth.minusMonths(1) }) {
                        Icon(Icons.Outlined.ChevronLeft, "Prev month", tint = colors.textPrimary)
                    }
                    Text(
                        text = "${currentMonth.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${currentMonth.year}",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                    IconButton(onClick = { currentMonth = currentMonth.plusMonths(1) }) {
                        Icon(Icons.Outlined.ChevronRight, "Next month", tint = colors.textPrimary)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    dayHeaders.forEach { h ->
                        Text(
                            text = h,
                            style = WalletTextStyles.dotBadge,
                            color = colors.textSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    calendarCells.chunked(7).forEach { week ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            week.forEach { cellDate ->
                                if (cellDate == null) {
                                    Box(Modifier.weight(1f).height(46.dp))
                                } else {
                                    val txs = monthTxByDate[cellDate].orEmpty()
                                    val dayExp = txs.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountMinor }
                                    val dayInc = txs.filter { it.type == TransactionType.INCOME }.sumOf { it.amountMinor }
                                    val hasBill = upcomingByDate[cellDate]?.isNotEmpty() == true
                                    val isSalaryDay = cellDate.dayOfMonth == prefs.salaryDay
                                    val isBudgetReset = cellDate.dayOfMonth == prefs.financialMonthStartDay
                                    val isSelected = cellDate == selectedDate

                                    val heatBg = if (heatmapEnabled && dayExp > 0L && !isSelected) {
                                        val alpha = ((dayExp.toFloat() / maxDailyExpense) * 0.45f).coerceIn(0.12f, 0.48f)
                                        colors.expenseText.copy(alpha = alpha)
                                    } else Color.Transparent

                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (isSelected) colors.accent else heatBg)
                                            .border(
                                                width = if (cellDate == LocalDate.now() && !isSelected) 1.dp else 0.dp,
                                                color = if (cellDate == LocalDate.now()) colors.accent else Color.Transparent,
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .clickable { selectedDate = cellDate }
                                            .padding(vertical = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = cellDate.dayOfMonth.toString(),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontWeight = if (isSelected || cellDate == LocalDate.now()) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (isSelected) colors.onAccent else colors.textPrimary
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            if (dayInc > 0L || isSalaryDay) {
                                                Box(Modifier.size(5.dp).clip(CircleShape).background(colors.incomeText))
                                            }
                                            if (dayExp > 0L) {
                                                Box(Modifier.size(5.dp).clip(CircleShape).background(colors.expenseText))
                                            }
                                            if (hasBill || isBudgetReset) {
                                                Box(Modifier.size(5.dp).clip(CircleShape).background(colors.infoText))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LegendDot("Income / Salary", colors.incomeText)
                    LegendDot("Expense", colors.expenseText)
                    LegendDot("Bill / Reset", colors.infoText)
                }
            }
        }

        // Selected Day Detail Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = selectedDate.format(DateTimeFormatter.ofPattern("EEEE, d MMM yyyy", Locale.ENGLISH)),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary
                )
                TextButton(onClick = { onAddOnDate(selectedDate) }) {
                    Text("+ Add", color = if (colors.isDark) colors.accent else colors.textPrimary)
                }
            }
        }

        if (selectedDayBills.isNotEmpty()) {
            items(selectedDayBills, key = { "bill_${it.id}" }) { rule ->
                BentoCard(containerColor = colors.infoSurface, borderColor = null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("UPCOMING BILL", style = WalletTextStyles.dotBadge, color = colors.infoText)
                            Text(rule.title, style = MaterialTheme.typography.titleMedium, color = colors.infoText)
                        }
                        Text(MoneyMath.format(rule.amountMinor, rule.currencyCode, moneyConfig), style = WalletTextStyles.amountCompact, color = colors.infoText)
                    }
                }
            }
        }

        if (selectedDayTxs.isEmpty() && selectedDayBills.isEmpty()) {
            item {
                WalletEmptyState(
                    title = "Quiet day",
                    subtitle = "No transactions or bills on this date.",
                    icon = Icons.Outlined.EventAvailable,
                    actionLabel = "Add Transaction",
                    onAction = { onAddOnDate(selectedDate) }
                )
            }
        } else {
            items(selectedDayTxs, key = { "cal_tx_${it.id}" }) { tx ->
                TransactionRowCard(
                    tx = tx,
                    category = tx.categoryId?.let { categoriesById[it] },
                    accountName = accountsById[tx.accountId]?.name ?: "Account",
                    use24Hour = prefs.use24HourTime,
                    moneyConfig = moneyConfig,
                    onClick = { onEditTransaction(tx) }
                )
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    val colors = WalletTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
    }
}
