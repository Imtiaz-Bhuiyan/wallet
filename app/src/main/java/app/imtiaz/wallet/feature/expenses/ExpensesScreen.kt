package app.imtiaz.wallet.feature.expenses

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.database.entity.TransactionSplitEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.MoneyFormatConfig
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Dedicated Monthly Expenses screen opened from the red/coral Expenses bento tile on Home.
 *
 * Reconciles bit-for-bit with Home's Expenses tile on the current financial month, respects
 * `financialMonthStartDay`, never combines currencies, handles split allocations without double
 * counting, and labels transfer fees clearly.
 */
@Composable
fun ExpensesScreen(
    monthOffset: Int,
    startDate: LocalDate,
    endDate: LocalDate,
    transactions: List<TransactionEntity>,
    splitsByTxId: Map<Long, List<TransactionSplitEntity>>,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    prefs: UserPreferences,
    today: LocalDate,
    onMonthOffsetChange: (Int) -> Unit,
    onBack: () -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit,
    onAddExpense: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = prefs.moneyFormatConfig(respectPrivacy = true)

    var selectedCurrency by remember(prefs.defaultCurrency) { mutableStateOf(prefs.defaultCurrency.uppercase()) }
    var selectedAccountId by remember { mutableStateOf<Long?>(null) }
    var selectedCategoryFilter by remember { mutableStateOf<Long?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedDayIndex by remember(monthOffset, selectedCurrency, selectedAccountId, selectedCategoryFilter) {
        mutableStateOf<Int?>(null)
    }

    val categoriesById = remember(categories) { categories.associateBy { it.id } }
    val accountsById = remember(accounts) { accounts.associateBy { it.id } }
    val expenseCategories = remember(categories) {
        categories.filter { it.type == TransactionType.EXPENSE && !it.isArchived }
    }

    val summary = remember(
        transactions,
        splitsByTxId,
        categoriesById,
        accountsById,
        startDate,
        endDate,
        prefs.defaultCurrency,
        selectedCurrency,
        selectedAccountId,
        selectedCategoryFilter,
        searchQuery,
        today
    ) {
        ExpensesMonthEngine.compute(
            transactions = transactions,
            splitsByTxId = splitsByTxId,
            categoriesById = categoriesById,
            accountsById = accountsById,
            startDate = startDate,
            endDate = endDate,
            defaultCurrency = prefs.defaultCurrency,
            selectedCurrency = selectedCurrency,
            accountIdFilter = selectedAccountId,
            categoryIdFilter = selectedCategoryFilter,
            searchQuery = searchQuery,
            today = today
        )
    }

    val periodLabel = remember(startDate, endDate) {
        val sameCalendarMonth = startDate.dayOfMonth == 1 &&
            startDate.month == endDate.month &&
            startDate.year == endDate.year &&
            endDate.dayOfMonth == endDate.lengthOfMonth()
        if (sameCalendarMonth) {
            startDate.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))
        } else {
            val fmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
            val endFmt = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
            "${startDate.format(fmt)} – ${endDate.format(endFmt)}"
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = spacing.md,
            end = spacing.md,
            top = spacing.sm,
            bottom = 48.dp + navBottom
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        item(key = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.textPrimary
                        )
                    }
                    Column {
                        Text("SPENDING // MONTHLY LEDGER", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Text("Expenses", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                    }
                }
                if (monthOffset != 0) {
                    AssistChip(
                        onClick = { onMonthOffsetChange(0) },
                        label = { Text("Current") }
                    )
                }
            }
        }

        // Month selector bar
        item(key = "month_selector") {
            BentoCard(
                containerColor = colors.card,
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = { onMonthOffsetChange(monthOffset - 1) }) {
                        Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous month", tint = colors.textPrimary)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = periodLabel,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary
                        )
                        if (prefs.financialMonthStartDay > 1) {
                            Text(
                                text = "Financial month starts day ${prefs.financialMonthStartDay}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary
                            )
                        }
                    }
                    IconButton(onClick = { onMonthOffsetChange(monthOffset + 1) }) {
                        Icon(Icons.Outlined.ChevronRight, contentDescription = "Next month", tint = colors.textPrimary)
                    }
                }
            }
        }

        // Coral hero total card
        item(key = "hero_total") {
            BentoCard(
                containerColor = colors.bentoCoral,
                borderColor = null,
                cornerRadius = 24.dp,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "TOTAL EXPENSES // ${summary.currencyCode}",
                        style = WalletTextStyles.dotLabel,
                        color = colors.bentoInk.copy(alpha = 0.78f)
                    )
                    Text(
                        text = "${summary.transactionCount} item${if (summary.transactionCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.bentoInk.copy(alpha = 0.78f)
                    )
                }
                Spacer(Modifier.height(6.dp))
                AnimatedMoneyText(
                    text = MoneyMath.format(summary.totalExpensesMinor, summary.currencyCode, moneyConfig),
                    style = WalletTextStyles.mainBalance,
                    color = colors.bentoInk
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (summary.dailyAverageMinor > 0L) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.bentoInk.copy(alpha = 0.12f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Avg ${MoneyMath.format(summary.dailyAverageMinor, summary.currencyCode, moneyConfig)}/day",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.bentoInk
                            )
                        }
                    }
                    if (summary.transferFeesMinor > 0L) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.bentoInk.copy(alpha = 0.12f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Includes ${MoneyMath.format(summary.transferFeesMinor, summary.currencyCode, moneyConfig)} transfer fees",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.bentoInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Currency switcher (only shown when expenses exist in >1 currency; never sums currencies)
        if (summary.availableCurrencies.size > 1) {
            item(key = "currencies") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(summary.availableCurrencies, key = { "cur_$it" }) { cur ->
                        FilterChip(
                            selected = summary.currencyCode.equals(cur, ignoreCase = true),
                            onClick = {
                                selectedCurrency = cur
                                selectedAccountId = null
                            },
                            label = { Text(cur) }
                        )
                    }
                }
            }
        }

        // Search + Account / Category filters
        item(key = "filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search merchant, category, notes...") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                val currencyAccounts = accounts.filter {
                    !it.isArchived && it.currencyCode.equals(summary.currencyCode, ignoreCase = true)
                }
                if (currencyAccounts.isNotEmpty() || expenseCategories.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = selectedAccountId == null && selectedCategoryFilter == null,
                                onClick = {
                                    selectedAccountId = null
                                    selectedCategoryFilter = null
                                },
                                label = { Text("All") }
                            )
                        }
                        items(currencyAccounts, key = { "acc_${it.id}" }) { acc ->
                            FilterChip(
                                selected = selectedAccountId == acc.id,
                                onClick = {
                                    selectedAccountId = if (selectedAccountId == acc.id) null else acc.id
                                },
                                label = { Text(acc.name) }
                            )
                        }
                        items(expenseCategories, key = { "cat_${it.id}" }) { cat ->
                            FilterChip(
                                selected = selectedCategoryFilter == cat.id,
                                onClick = {
                                    selectedCategoryFilter = if (selectedCategoryFilter == cat.id) null else cat.id
                                },
                                label = { Text(cat.name) }
                            )
                        }
                    }
                }
            }
        }

        if (summary.transactions.isEmpty()) {
            item(key = "empty_state") {
                val hasActiveFilters = searchQuery.isNotBlank() || selectedAccountId != null || selectedCategoryFilter != null
                WalletEmptyState(
                    title = if (hasActiveFilters) "No matching expenses" else "No expenses in this period",
                    subtitle = if (hasActiveFilters) {
                        "Try clearing your search or category/account filters."
                    } else {
                        "Your spending for $periodLabel in ${summary.currencyCode} will appear here."
                    },
                    icon = Icons.Outlined.ReceiptLong,
                    showMascot = prefs.pixelMascotEnabled,
                    actionLabel = if (hasActiveFilters) "Reset filters" else "Add expense",
                    onAction = {
                        if (hasActiveFilters) {
                            searchQuery = ""
                            selectedAccountId = null
                            selectedCategoryFilter = null
                        } else {
                            onAddExpense()
                        }
                    }
                )
            }
        } else {
            // Daily Spending Chart
            item(key = "daily_chart") {
                DailyExpensesChartCard(
                    points = summary.dailySpending,
                    currencyCode = summary.currencyCode,
                    moneyConfig = moneyConfig,
                    selectedDayIndex = selectedDayIndex,
                    onSelectDay = { idx ->
                        selectedDayIndex = if (selectedDayIndex == idx) null else idx
                    }
                )
            }

            // Category Breakdown
            if (summary.categoryBreakdown.isNotEmpty()) {
                item(key = "category_breakdown") {
                    BentoCard(containerColor = colors.card) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("BY CATEGORY", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                            Text("Split-aware", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                        }
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            summary.categoryBreakdown.forEach { row ->
                                val isSelected = selectedCategoryFilter == row.categoryId
                                val pctInt = (row.percentage * 100f).roundToInt()
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(if (isSelected) colors.elevated else Color.Transparent)
                                        .clickable {
                                            selectedCategoryFilter = if (isSelected) null else row.categoryId
                                        }
                                        .padding(vertical = 4.dp, horizontal = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            CategoryIconBadge(
                                                iconKey = row.iconKey,
                                                colorHex = row.colorHex,
                                                containerSize = 32.dp,
                                                iconSize = 16.dp
                                            )
                                            Column {
                                                Text(
                                                    text = row.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = colors.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "$pctInt% of period",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.textSecondary
                                                )
                                            }
                                        }
                                        Text(
                                            text = MoneyMath.format(row.amountMinor, summary.currencyCode, moneyConfig),
                                            style = WalletTextStyles.amountCompact,
                                            color = colors.textPrimary
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(CircleShape)
                                            .background(colors.bgSecondary)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(row.percentage.coerceIn(0.02f, 1f))
                                                .fillMaxHeight()
                                                .clip(CircleShape)
                                                .background(Color(row.colorHex))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Top Merchants
            if (summary.topMerchants.isNotEmpty()) {
                item(key = "top_merchants") {
                    BentoCard(containerColor = colors.card) {
                        Text("TOP MERCHANTS", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            summary.topMerchants.forEachIndexed { idx, m ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(colors.bgSecondary),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "${idx + 1}",
                                                style = WalletTextStyles.dotBadge,
                                                color = colors.textSecondary
                                            )
                                        }
                                        Column {
                                            Text(
                                                text = m.merchant,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                color = colors.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${m.transactionCount} transaction${if (m.transactionCount == 1) "" else "s"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.textSecondary
                                            )
                                        }
                                    }
                                    Text(
                                        text = MoneyMath.format(m.totalMinor, summary.currencyCode, moneyConfig),
                                        style = WalletTextStyles.amountCompact,
                                        color = colors.textPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Transactions header
            item(key = "tx_header") {
                WalletSectionHeader(
                    title = "Transactions",
                    badge = "${summary.transactions.size}"
                )
            }

            // Expense transaction rows (newest first)
            items(summary.transactions, key = { "exp_tx_${it.transaction.id}" }) { item ->
                val tx = item.transaction
                val cat = if (item.isTransferFeeOnly) null else tx.categoryId?.let { categoriesById[it] }
                val accName = accountsById[tx.accountId]?.name ?: "Account"
                val timeFmt = remember(prefs.use24HourTime) {
                    DateTimeFormatter.ofPattern(if (prefs.use24HourTime) "d MMM • HH:mm" else "d MMM • h:mm a", Locale.ENGLISH)
                }
                val dateTimeLabel = Instant.ofEpochMilli(tx.timestampEpochMs)
                    .atZone(ZoneId.systemDefault())
                    .format(timeFmt)

                val subLabel = buildString {
                    append(
                        when {
                            item.isTransferFeeOnly -> "Transfer fee"
                            item.splitCount > 0 -> "Split (${item.splitCount})"
                            else -> cat?.name ?: "Uncategorised"
                        }
                    )
                    append(" • ")
                    append(accName)
                    append(" • ")
                    append(dateTimeLabel)
                }

                BentoCard(
                    onClick = { onEditTransaction(tx) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CategoryIconBadge(
                            iconKey = if (item.isTransferFeeOnly) "swap" else (cat?.iconKey ?: "tag"),
                            colorHex = if (item.isTransferFeeOnly) 0xFFFFD66B else (cat?.colorHex ?: 0xFF8E8E93),
                            containerSize = 38.dp,
                            iconSize = 18.dp
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = tx.merchant.ifBlank {
                                        if (item.isTransferFeeOnly) "Transfer fee" else (cat?.name ?: "Expense")
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (tx.isAutoCaptured) {
                                    DotMatrixBadge("AUTO")
                                }
                            }
                            Text(
                                text = subLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "-${MoneyMath.format(item.displayedExpenseMinor, summary.currencyCode, moneyConfig)}",
                            style = WalletTextStyles.amountCompact,
                            color = colors.expenseText
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyExpensesChartCard(
    points: List<ExpensesDailyPoint>,
    currencyCode: String,
    moneyConfig: MoneyFormatConfig,
    selectedDayIndex: Int?,
    onSelectDay: (Int) -> Unit
) {
    val colors = WalletTheme.colors
    val maxDay = points.maxByOrNull { it.totalMinor }
    val maxMinor = (maxDay?.totalMinor ?: 0L).coerceAtLeast(1L)
    val dateFmt = remember { DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH) }

    val activePoint = selectedDayIndex?.let { points.getOrNull(it) } ?: maxDay
    val activeLabel = activePoint?.let {
        val prefix = if (selectedDayIndex != null) "" else "Peak "
        "$prefix${it.date.format(dateFmt)}: ${MoneyMath.format(it.totalMinor, currencyCode, moneyConfig)}"
    } ?: "No daily spending"

    BentoCard(containerColor = colors.card) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("DAILY SPENDING", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
            Text(
                text = activeLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.expenseText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(12.dp))

        val barColor = colors.bentoCoral
        val barMuted = colors.bentoCoral.copy(alpha = 0.45f)
        val emptyDot = colors.border.copy(alpha = 0.55f)

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .semantics { contentDescription = "Daily spending bar chart. $activeLabel" }
                .pointerInput(points) {
                    detectTapGestures { offset ->
                        if (points.isNotEmpty() && size.width > 0) {
                            val idx = ((offset.x / size.width) * points.size)
                                .toInt()
                                .coerceIn(0, points.lastIndex)
                            onSelectDay(idx)
                        }
                    }
                }
        ) {
            if (points.isEmpty()) return@Canvas
            val count = points.size
            val gap = 3.dp.toPx()
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2.dp.toPx())
            val chartHeight = size.height - 6.dp.toPx()

            points.forEachIndexed { idx, pt ->
                val x = idx * (barWidth + gap)
                val isSelected = selectedDayIndex == idx
                if (pt.totalMinor <= 0L) {
                    drawRoundRect(
                        color = emptyDot,
                        topLeft = Offset(x, chartHeight - 3.dp.toPx()),
                        size = Size(barWidth, 3.dp.toPx()),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    )
                } else {
                    val ratio = (pt.totalMinor.toFloat() / maxMinor.toFloat()).coerceIn(0.08f, 1f)
                    val h = chartHeight * ratio
                    drawRoundRect(
                        color = if (selectedDayIndex == null || isSelected) barColor else barMuted,
                        topLeft = Offset(x, chartHeight - h),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                }
            }
        }

        if (points.size >= 2) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(points.first().date.format(dateFmt), style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                Text(points[points.size / 2].date.format(dateFmt), style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
                Text(points.last().date.format(dateFmt), style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
            }
        }
    }
}
