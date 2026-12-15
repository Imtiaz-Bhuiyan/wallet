package app.imtiaz.wallet.feature.budgets

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.BudgetEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.BudgetPeriod
import app.imtiaz.wallet.core.model.CurrencyCatalog
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.BudgetStatus
import kotlin.math.roundToInt

@Composable
fun BudgetsScreen(
    statuses: List<BudgetStatus>,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    prefs: UserPreferences,
    onBack: () -> Unit,
    onSaveBudget: (BudgetEntity) -> Unit,
    onDeleteBudget: (BudgetEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = prefs.moneyFormatConfig()
    val catsById = remember(categories) { categories.associateBy { it.id } }
    val accsById = remember(accounts) { accounts.associateBy { it.id } }

    var editingBudget by remember { mutableStateOf<BudgetEntity?>(null) }
    var showCreate by remember { mutableStateOf(false) }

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
                        Text("LIMITS // RUNWAY", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Text("Budgets", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                    }
                }
                IconButton(onClick = { showCreate = true }) {
                    Icon(Icons.Outlined.Add, "New budget", tint = colors.accent)
                }
            }
        }

        if (statuses.isEmpty()) {
            item {
                WalletEmptyState(
                    title = "No budgets yet",
                    subtitle = "Create an overall monthly budget or category spending cap to unlock daily allowances and alerts.",
                    icon = Icons.Outlined.PieChart,
                    actionLabel = "Create Budget",
                    onAction = { showCreate = true }
                )
            }
        } else {
            items(statuses, key = { it.budget.id }) { status ->
                val b = status.budget
                val pctInt = (status.percentUsed * 100f).roundToInt()
                val progressAnim by animateFloatAsState(
                    targetValue = status.percentUsed.coerceIn(0f, 1f),
                    animationSpec = tween(450),
                    label = "budgetProg"
                )
                val barColor = when {
                    status.percentUsed >= 1f -> colors.expenseText
                    status.percentUsed >= 0.8f -> colors.highlightText
                    else -> colors.incomeText
                }
                val scopeLabel = buildList {
                    add(b.period.label)
                    b.categoryId?.let { catsById[it]?.name }?.let { add(it) } ?: add("All categories")
                    b.accountId?.let { accsById[it]?.name }?.let { add(it) }
                    if (b.rolloverEnabled) add("Rollover ON")
                }.joinToString(" • ")

                BentoCard(onClick = { editingBudget = b }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(b.name, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                            Text(scopeLabel, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        }
                        DotMatrixBadge(
                            text = "$pctInt%",
                            containerColor = barColor.copy(alpha = 0.16f),
                            contentColor = barColor
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    // Custom rounded segmented progress track
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(12.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.bgSecondary)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progressAnim)
                                .clip(RoundedCornerShape(8.dp))
                                .background(barColor)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("SPENT", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                            Text(
                                "${MoneyMath.format(status.spentMinor, b.currencyCode, moneyConfig)} / ${MoneyMath.format(status.effectiveLimitMinor, b.currencyCode, moneyConfig)}",
                                style = WalletTextStyles.amountCompact,
                                color = colors.textPrimary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                if (status.remainingMinor >= 0L) "REMAINING" else "OVER BUDGET",
                                style = WalletTextStyles.dotBadge,
                                color = barColor
                            )
                            Text(
                                MoneyMath.format(kotlin.math.abs(status.remainingMinor), b.currencyCode, moneyConfig),
                                style = WalletTextStyles.amountCompact,
                                color = barColor
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "Daily allowance: ${MoneyMath.format(status.dailyAllowanceMinor, b.currencyCode, moneyConfig)}/day",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                        Text(
                            "Projected: ${MoneyMath.format(status.projectedTotalMinor, b.currencyCode, moneyConfig)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (status.projectedTotalMinor > status.effectiveLimitMinor) colors.expenseText else colors.textSecondary
                        )
                    }
                }
            }
        }
    }

    if (showCreate || editingBudget != null) {
        BudgetEditorSheet(
            existing = editingBudget,
            categories = categories.filter { it.type == TransactionType.EXPENSE && !it.isArchived },
            accounts = accounts.filter { !it.isArchived },
            defaultCurrency = prefs.defaultCurrency,
            onSave = {
                onSaveBudget(it)
                showCreate = false
                editingBudget = null
            },
            onDelete = editingBudget?.let { b ->
                {
                    onDeleteBudget(b)
                    editingBudget = null
                }
            },
            onDismiss = {
                showCreate = false
                editingBudget = null
            }
        )
    }
}

@Composable
private fun BudgetEditorSheet(
    existing: BudgetEntity?,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    defaultCurrency: String,
    onSave: (BudgetEntity) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var name by remember { mutableStateOf(existing?.name ?: "Monthly Budget") }
    var amountInput by remember {
        mutableStateOf(existing?.let { MoneyMath.minorToBigDecimal(it.amountMinor, it.currencyCode).toPlainString() } ?: "500")
    }
    var currency by remember { mutableStateOf(existing?.currencyCode ?: defaultCurrency) }
    var period by remember { mutableStateOf(existing?.period ?: BudgetPeriod.MONTHLY) }
    var categoryId by remember { mutableStateOf(existing?.categoryId) }
    var accountId by remember { mutableStateOf(existing?.accountId) }
    var rollover by remember { mutableStateOf(existing?.rolloverEnabled ?: false) }
    var a50 by remember { mutableStateOf(existing?.alert50 ?: false) }
    var a75 by remember { mutableStateOf(existing?.alert75 ?: true) }
    var a90 by remember { mutableStateOf(existing?.alert90 ?: true) }
    var a100 by remember { mutableStateOf(existing?.alert100 ?: true) }
    var showCatSheet by remember { mutableStateOf(false) }
    var showAccSheet by remember { mutableStateOf(false) }
    var showCurSheet by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.card) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Text(if (existing == null) "New Budget" else "Edit Budget", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary) }
            item { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Budget name") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(value = amountInput, onValueChange = { amountInput = it }, label = { Text("Limit amount") }, singleLine = true, modifier = Modifier.weight(1.3f))
                    WalletPickerField(label = "Currency", value = currency, onClick = { showCurSheet = true }, modifier = Modifier.weight(0.7f))
                }
            }
            item {
                WalletSegmentedControl(
                    options = BudgetPeriod.entries.take(4),
                    selected = if (period == BudgetPeriod.CUSTOM) BudgetPeriod.MONTHLY else period,
                    labelOf = { it.label },
                    onSelect = { period = it }
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    WalletPickerField(
                        label = "Category Scope",
                        value = categoryId?.let { id -> categories.firstOrNull { it.id == id }?.name } ?: "All Expenses",
                        onClick = { showCatSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                    WalletPickerField(
                        label = "Account Scope",
                        value = accountId?.let { id -> accounts.firstOrNull { it.id == id }?.name } ?: "All Accounts",
                        onClick = { showAccSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Rollover unspent balance", color = colors.textPrimary)
                    Switch(checked = rollover, onCheckedChange = { rollover = it })
                }
                Spacer(Modifier.height(6.dp))
                Text("ALERT THRESHOLDS", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = a50, onClick = { a50 = !a50 }, label = { Text("50%") })
                    FilterChip(selected = a75, onClick = { a75 = !a75 }, label = { Text("75%") })
                    FilterChip(selected = a90, onClick = { a90 = !a90 }, label = { Text("90%") })
                    FilterChip(selected = a100, onClick = { a100 = !a100 }, label = { Text("100%") })
                }
            }
            item {
                WalletActionButton(
                    text = "Save Budget",
                    onClick = {
                        val minor = MoneyMath.parseToMinorUnits(amountInput, currency)
                        if (name.isNotBlank() && minor != null && minor > 0L) {
                            onSave(
                                (existing ?: BudgetEntity(name = name.trim(), amountMinor = minor)).copy(
                                    name = name.trim(),
                                    amountMinor = minor,
                                    currencyCode = currency,
                                    period = period,
                                    categoryId = categoryId,
                                    accountId = accountId,
                                    rolloverEnabled = rollover,
                                    alert50 = a50,
                                    alert75 = a75,
                                    alert90 = a90,
                                    alert100 = a100
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (onDelete != null) {
                    Spacer(Modifier.height(8.dp))
                    WalletActionButton(
                        text = "Delete Budget",
                        containerColor = colors.expenseSurface,
                        contentColor = colors.expenseText,
                        onClick = onDelete,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showCatSheet) {
        WalletOptionSheet(
            title = "Category Scope",
            items = listOf<CategoryEntity?>(null) + categories,
            selected = categories.firstOrNull { it.id == categoryId },
            labelOf = { it?.name ?: "Overall (All expense categories)" },
            onSelect = { categoryId = it?.id },
            onDismiss = { showCatSheet = false }
        )
    }
    if (showAccSheet) {
        WalletOptionSheet(
            title = "Account Scope",
            items = listOf<AccountEntity?>(null) + accounts,
            selected = accounts.firstOrNull { it.id == accountId },
            labelOf = { it?.name ?: "All included accounts" },
            onSelect = { accountId = it?.id },
            onDismiss = { showAccSheet = false }
        )
    }
    if (showCurSheet) {
        WalletOptionSheet(
            title = "Currency",
            items = CurrencyCatalog.supported,
            selected = CurrencyCatalog.get(currency),
            labelOf = { "${it.code} (${it.symbol})" },
            onSelect = { currency = it.code },
            onDismiss = { showCurSheet = false }
        )
    }
}
