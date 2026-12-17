package app.imtiaz.wallet.feature.activity

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.database.entity.TransactionSplitEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.PaymentMethod
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.data.repository.TransactionFilter
import app.imtiaz.wallet.feature.home.TransactionRowCard
import app.imtiaz.wallet.feature.home.formatFriendlyDate
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

enum class QuickDateRange(val label: String) {
    ALL("All time"),
    TODAY("Today"),
    YESTERDAY("Yesterday"),
    THIS_WEEK("This week"),
    LAST_7("Last 7d"),
    THIS_MONTH("This month"),
    LAST_MONTH("Last month"),
    LAST_30("Last 30d"),
    LAST_3M("Last 3m"),
    THIS_YEAR("This year")
}

@Composable
fun ActivityHistoryScreen(
    pagingItems: LazyPagingItems<TransactionEntity>,
    filter: TransactionFilter,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    splitsByTxId: Map<Long, List<TransactionSplitEntity>> = emptyMap(),
    prefs: UserPreferences,
    onFilterChange: (TransactionFilter) -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit,
    onDuplicateTransaction: (TransactionEntity) -> Unit = {},
    onDeleteTransaction: (TransactionEntity) -> Unit,
    onBulkChangeCategory: (List<Long>, Long?) -> Unit,
    onBulkChangeAccount: (List<Long>, Long) -> Unit,
    onBulkDelete: (List<Long>) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = prefs.moneyFormatConfig()
    val accountsById = remember(accounts) { accounts.associateBy { it.id } }
    val categoriesById = remember(categories) { categories.associateBy { it.id } }
    val listState = rememberLazyListState()
    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var selectedQuickRangeName by rememberSaveable { mutableStateOf(QuickDateRange.ALL.name) }
    val selectedQuickRange = remember(selectedQuickRangeName) {
        runCatching { QuickDateRange.valueOf(selectedQuickRangeName) }.getOrDefault(QuickDateRange.ALL)
    }
    var showFilterSheet by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    var showBulkCategorySheet by remember { mutableStateOf(false) }
    var showBulkAccountSheet by remember { mutableStateOf(false) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }

    val zone = ZoneId.systemDefault()

    fun applyQuickRange(range: QuickDateRange) {
        selectedQuickRangeName = range.name
        val today = LocalDate.now()
        val firstDay = if (prefs.weekStartsMonday) DayOfWeek.MONDAY else DayOfWeek.SUNDAY
        val bounds: Pair<LocalDate?, LocalDate?> = when (range) {
            QuickDateRange.ALL -> null to null
            QuickDateRange.TODAY -> today to today
            QuickDateRange.YESTERDAY -> today.minusDays(1) to today.minusDays(1)
            QuickDateRange.THIS_WEEK -> today.with(TemporalAdjusters.previousOrSame(firstDay)) to today
            QuickDateRange.LAST_7 -> today.minusDays(6) to today
            QuickDateRange.THIS_MONTH -> today.withDayOfMonth(1) to today
            QuickDateRange.LAST_MONTH -> {
                val m = today.minusMonths(1)
                m.withDayOfMonth(1) to m.withDayOfMonth(m.lengthOfMonth())
            }
            QuickDateRange.LAST_30 -> today.minusDays(29) to today
            QuickDateRange.LAST_3M -> today.minusMonths(3) to today
            QuickDateRange.THIS_YEAR -> LocalDate.of(today.year, 1, 1) to today
        }
        onFilterChange(
            filter.copy(
                startEpochMs = bounds.first?.atStartOfDay(zone)?.toInstant()?.toEpochMilli(),
                endEpochMs = bounds.second?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()?.minus(1L)
            )
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .statusBarsPadding()
    ) {
        // Title & Bulk selection or Filter actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectedIds.isNotEmpty()) {
                Text(
                    text = "${selectedIds.size} selected",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.accent
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = { showBulkCategorySheet = true }) {
                        Icon(Icons.Outlined.Category, "Bulk category", tint = colors.textPrimary)
                    }
                    IconButton(onClick = { showBulkAccountSheet = true }) {
                        Icon(Icons.Outlined.AccountBalanceWallet, "Bulk account", tint = colors.textPrimary)
                    }
                    IconButton(onClick = { showBulkDeleteConfirm = true }) {
                        Icon(Icons.Outlined.Delete, "Bulk delete", tint = colors.expenseText)
                    }
                    IconButton(onClick = { selectedIds = emptySet() }) {
                        Icon(Icons.Outlined.Close, "Clear selection", tint = colors.textSecondary)
                    }
                }
            } else {
                Column {
                    Text("HISTORY // LEDGER", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                    Text("Activity", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = { onFilterChange(filter.copy(sortByAmountDesc = !filter.sortByAmountDesc)) }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SwapVert,
                            contentDescription = "Sort by amount or date",
                            tint = if (filter.sortByAmountDesc) colors.accent else colors.textPrimary
                        )
                    }
                    IconButton(onClick = { showFilterSheet = true }) {
                        Icon(Icons.Outlined.FilterList, contentDescription = "Filters", tint = colors.textPrimary)
                    }
                }
            }
        }

        // Search box
        OutlinedTextField(
            value = filter.query,
            onValueChange = { onFilterChange(filter.copy(query = it)) },
            placeholder = { Text("Search merchant, notes, tags...") },
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = colors.textSecondary) },
            trailingIcon = {
                if (filter.query.isNotEmpty()) {
                    IconButton(onClick = { onFilterChange(filter.copy(query = "")) }) {
                        Icon(Icons.Outlined.Close, "Clear")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md)
        )

        Spacer(Modifier.height(8.dp))

        // Quick date range chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = spacing.md),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(QuickDateRange.entries) { range ->
                val active = selectedQuickRange == range
                FilterChip(
                    selected = active,
                    onClick = { applyQuickRange(range) },
                    label = { Text(range.label, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // Paged transaction list grouped by date with swipe-to-edit & swipe-to-delete
        if (pagingItems.itemCount == 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(spacing.md),
                contentAlignment = Alignment.TopCenter
            ) {
                WalletEmptyState(
                    title = "No matching transactions",
                    subtitle = "Try clearing your filters or record a new transaction.",
                    icon = Icons.Outlined.SearchOff,
                    showMascot = prefs.pixelMascotEnabled,
                    actionLabel = "Reset filters",
                    onAction = {
                        selectedQuickRangeName = QuickDateRange.ALL.name
                        onFilterChange(TransactionFilter())
                    }
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = spacing.md, end = spacing.md, bottom = 124.dp + navBarBottomPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    count = pagingItems.itemCount,
                    key = { idx -> pagingItems.peek(idx)?.id ?: "placeholder_$idx" }
                ) { index ->
                    val tx = pagingItems[index] ?: return@items
                    val txDate = Instant.ofEpochMilli(tx.timestampEpochMs).atZone(zone).toLocalDate()
                    val prevDate = if (index > 0) {
                        pagingItems.peek(index - 1)?.let {
                            Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone).toLocalDate()
                        }
                    } else null

                    if (prevDate != txDate) {
                        Text(
                            text = formatFriendlyDate(txDate).uppercase(),
                            style = WalletTextStyles.dotLabel,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                    }

                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            when (value) {
                                SwipeToDismissBoxValue.EndToStart -> {
                                    onDeleteTransaction(tx)
                                    true
                                }
                                SwipeToDismissBoxValue.StartToEnd -> {
                                    onEditTransaction(tx)
                                    false
                                }
                                SwipeToDismissBoxValue.Settled -> false
                            }
                        }
                    )

                    SwipeToDismissBox(
                        state = dismissState,
                        backgroundContent = {
                            val dir = dismissState.dismissDirection
                            val bg = when (dir) {
                                SwipeToDismissBoxValue.EndToStart -> colors.expenseSurface
                                SwipeToDismissBoxValue.StartToEnd -> colors.infoSurface
                                else -> colors.bgSecondary
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(bg)
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = if (dir == SwipeToDismissBoxValue.EndToStart) Arrangement.End else Arrangement.Start
                            ) {
                                Icon(
                                    imageVector = if (dir == SwipeToDismissBoxValue.EndToStart) Icons.Outlined.Delete else Icons.Outlined.Edit,
                                    contentDescription = null,
                                    tint = if (dir == SwipeToDismissBoxValue.EndToStart) colors.expenseText else colors.infoText
                                )
                            }
                        }
                    ) {
                        val isSelected = tx.id in selectedIds
                        var showRowMenu by remember(tx.id) { mutableStateOf(false) }
                        val txSplits = splitsByTxId[tx.id].orEmpty()
                        val splitPortionLabel = remember(txSplits, filter.categoryId, categoriesById, moneyConfig) {
                            when {
                                txSplits.isEmpty() -> null
                                filter.categoryId != null -> {
                                    val matchingMinor = txSplits.filter { it.categoryId == filter.categoryId }.sumOf { it.amountMinor }
                                    val catName = categoriesById[filter.categoryId]?.name ?: "Category"
                                    if (matchingMinor > 0L) {
                                        "${MoneyMath.format(matchingMinor, tx.currencyCode, moneyConfig)} in $catName (of ${MoneyMath.format(tx.amountMinor, tx.currencyCode, moneyConfig)} split)"
                                    } else null
                                }
                                else -> "Split across ${txSplits.size} categories"
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) {
                                            selectedIds = if (isSelected) selectedIds - tx.id else selectedIds + tx.id
                                        } else {
                                            onEditTransaction(tx)
                                        }
                                    },
                                    onLongClick = {
                                        selectedIds = if (isSelected) selectedIds - tx.id else selectedIds + tx.id
                                    }
                                )
                        ) {
                            TransactionRowCard(
                                tx = tx,
                                category = tx.categoryId?.let { categoriesById[it] },
                                accountName = accountsById[tx.accountId]?.name ?: "Account",
                                use24Hour = prefs.use24HourTime,
                                moneyConfig = moneyConfig,
                                selected = isSelected,
                                splitPortionLabel = splitPortionLabel,
                                trailingAction = {
                                    Box {
                                        IconButton(onClick = { showRowMenu = true }) {
                                            Icon(
                                                imageVector = Icons.Outlined.MoreVert,
                                                contentDescription = "Transaction actions",
                                                tint = colors.textSecondary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showRowMenu,
                                            onDismissRequest = { showRowMenu = false },
                                            containerColor = colors.elevated
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Edit", color = colors.textPrimary) },
                                                leadingIcon = { Icon(Icons.Outlined.Edit, null, tint = colors.textPrimary) },
                                                onClick = {
                                                    showRowMenu = false
                                                    onEditTransaction(tx)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Duplicate", color = colors.textPrimary) },
                                                leadingIcon = { Icon(Icons.Outlined.ContentCopy, null, tint = colors.textPrimary) },
                                                onClick = {
                                                    showRowMenu = false
                                                    onDuplicateTransaction(tx)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Delete", color = colors.expenseText) },
                                                leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = colors.expenseText) },
                                                onClick = {
                                                    showRowMenu = false
                                                    onDeleteTransaction(tx)
                                                }
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    if (selectedIds.isNotEmpty()) {
                                        selectedIds = if (isSelected) selectedIds - tx.id else selectedIds + tx.id
                                    } else {
                                        onEditTransaction(tx)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        ActivityFilterSheet(
            filter = filter,
            accounts = accounts,
            categories = categories,
            defaultCurrency = prefs.defaultCurrency,
            onApply = {
                onFilterChange(it)
                showFilterSheet = false
            },
            onReset = {
                selectedQuickRangeName = QuickDateRange.ALL.name
                onFilterChange(TransactionFilter())
                showFilterSheet = false
            },
            onDismiss = { showFilterSheet = false }
        )
    }

    if (showBulkCategorySheet) {
        WalletOptionSheet(
            title = "Assign Category (${selectedIds.size})",
            items = categories,
            selected = null,
            labelOf = { "${it.name} (${it.type.name.lowercase()})" },
            leadingOf = { CategoryIconBadge(it.iconKey, it.colorHex, containerSize = 30.dp, iconSize = 16.dp) },
            onSelect = { cat ->
                onBulkChangeCategory(selectedIds.toList(), cat.id)
                selectedIds = emptySet()
            },
            onDismiss = { showBulkCategorySheet = false }
        )
    }

    if (showBulkDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirm = false },
            containerColor = colors.card,
            title = { Text("Delete ${selectedIds.size} transactions?", color = colors.textPrimary) },
            text = {
                Text(
                    "This will remove ${selectedIds.size} selected entries and update affected account balances.",
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onBulkDelete(selectedIds.toList())
                        selectedIds = emptySet()
                        showBulkDeleteConfirm = false
                    }
                ) { Text("Delete", color = colors.expenseText) }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            }
        )
    }

    if (showBulkAccountSheet) {
        WalletOptionSheet(
            title = "Reassign Account (${selectedIds.size})",
            items = accounts,
            selected = null,
            labelOf = { it.name },
            leadingOf = { CategoryIconBadge(it.iconKey, it.colorHex, containerSize = 30.dp, iconSize = 16.dp) },
            onSelect = { acc ->
                onBulkChangeAccount(selectedIds.toList(), acc.id)
                selectedIds = emptySet()
            },
            onDismiss = { showBulkAccountSheet = false }
        )
    }
}

@Composable
private fun ActivityFilterSheet(
    filter: TransactionFilter,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    defaultCurrency: String,
    onApply: (TransactionFilter) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var draft by remember(filter) { mutableStateOf(filter) }
    var minAmt by remember(filter) { mutableStateOf(filter.minAmountMinor?.let { MoneyMath.minorToBigDecimal(it, defaultCurrency).toPlainString() } ?: "") }
    var maxAmt by remember(filter) { mutableStateOf(filter.maxAmountMinor?.let { MoneyMath.minorToBigDecimal(it, defaultCurrency).toPlainString() } ?: "") }
    var tagInput by remember(filter) { mutableStateOf(filter.tag.orEmpty()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Text("Filter Transactions", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary) }

            item {
                Text("TYPE", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = draft.type == null, onClick = { draft = draft.copy(type = null) }, label = { Text("All") })
                    listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER).forEach { t ->
                        FilterChip(
                            selected = draft.type == t,
                            onClick = { draft = draft.copy(type = t) },
                            label = { Text(t.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
            }

            item {
                Text("CAPTURE SOURCE", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = draft.autoCapturedOnly == null, onClick = { draft = draft.copy(autoCapturedOnly = null) }, label = { Text("All") })
                    FilterChip(selected = draft.autoCapturedOnly == true, onClick = { draft = draft.copy(autoCapturedOnly = true) }, label = { Text("Auto-captured") })
                    FilterChip(selected = draft.autoCapturedOnly == false, onClick = { draft = draft.copy(autoCapturedOnly = false) }, label = { Text("Manual only") })
                }
            }

            item {
                Text("ACCOUNT", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(selected = draft.accountId == null, onClick = { draft = draft.copy(accountId = null) }, label = { Text("All") })
                    }
                    items(accounts) { acc ->
                        FilterChip(
                            selected = draft.accountId == acc.id,
                            onClick = { draft = draft.copy(accountId = acc.id) },
                            label = { Text(acc.name) }
                        )
                    }
                }
            }

            item {
                Text("CATEGORY", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(selected = draft.categoryId == null, onClick = { draft = draft.copy(categoryId = null) }, label = { Text("All") })
                    }
                    items(categories) { cat ->
                        FilterChip(
                            selected = draft.categoryId == cat.id,
                            onClick = { draft = draft.copy(categoryId = cat.id) },
                            label = { Text(cat.name) }
                        )
                    }
                }
            }

            item {
                Text("PAYMENT METHOD", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(selected = draft.paymentMethod == null, onClick = { draft = draft.copy(paymentMethod = null) }, label = { Text("All") })
                    }
                    items(PaymentMethod.entries) { pm ->
                        FilterChip(
                            selected = draft.paymentMethod == pm,
                            onClick = { draft = draft.copy(paymentMethod = pm) },
                            label = { Text(pm.label) }
                        )
                    }
                }
            }

            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = minAmt,
                        onValueChange = { minAmt = it },
                        label = { Text("Min amount") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxAmt,
                        onValueChange = { maxAmt = it },
                        label = { Text("Max amount") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = tagInput,
                    onValueChange = { tagInput = it },
                    label = { Text("Tag contains") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WalletActionButton(
                        text = "Reset",
                        containerColor = colors.elevated,
                        contentColor = colors.textPrimary,
                        onClick = onReset,
                        modifier = Modifier.weight(1f)
                    )
                    WalletActionButton(
                        text = "Apply",
                        onClick = {
                            onApply(
                                draft.copy(
                                    minAmountMinor = minAmt.takeIf { it.isNotBlank() }?.let { MoneyMath.parseToMinorUnits(it, defaultCurrency) },
                                    maxAmountMinor = maxAmt.takeIf { it.isNotBlank() }?.let { MoneyMath.parseToMinorUnits(it, defaultCurrency) },
                                    tag = tagInput.trim().takeIf { it.isNotBlank() }
                                )
                            )
                        },
                        modifier = Modifier.weight(1.5f)
                    )
                }
            }
        }
    }
}
