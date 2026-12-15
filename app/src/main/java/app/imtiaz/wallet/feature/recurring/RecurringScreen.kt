package app.imtiaz.wallet.feature.recurring

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.RecurringRuleEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.RecurrenceFrequency
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.BalanceAndBudgetEngine
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun RecurringScreen(
    rules: List<RecurringRuleEntity>,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    prefs: UserPreferences,
    onBack: () -> Unit,
    onSaveRule: (RecurringRuleEntity, Long?, String) -> Unit,
    onDeleteRule: (RecurringRuleEntity) -> Unit,
    onSkipNext: (RecurringRuleEntity) -> Unit,
    onProcessDueNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = prefs.moneyFormatConfig()
    val catsById = remember(categories) { categories.associateBy { it.id } }
    val accsById = remember(accounts) { accounts.associateBy { it.id } }

    var editingRule by remember { mutableStateOf<RecurringRuleEntity?>(null) }
    var showCreate by remember { mutableStateOf(false) }

    val (monthlyCost, yearlyCost) = remember(rules, prefs.defaultCurrency) {
        BalanceAndBudgetEngine.subscriptionCostSummary(rules, prefs.defaultCurrency)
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
                        Text("SCHEDULES // BILLS", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Text("Recurring", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                    }
                }
                Row {
                    IconButton(onClick = onProcessDueNow) {
                        Icon(Icons.Outlined.PlayArrow, "Run due now", tint = colors.textPrimary)
                    }
                    IconButton(onClick = { showCreate = true }) {
                        Icon(Icons.Outlined.Add, "New recurring", tint = colors.accent)
                    }
                }
            }
        }

        // Subscription / Recurring Monthly & Yearly Summary
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BentoCard(containerColor = colors.secondaryAccent, borderColor = null, modifier = Modifier.weight(1f)) {
                    Text("EST. MONTHLY", style = WalletTextStyles.dotBadge, color = colors.onSecondaryAccent.copy(alpha = 0.72f))
                    Spacer(Modifier.height(6.dp))
                    Text(MoneyMath.format(monthlyCost, prefs.defaultCurrency, moneyConfig), style = WalletTextStyles.amountMedium, color = colors.onSecondaryAccent)
                    Text("Recurring outflows", style = MaterialTheme.typography.bodySmall, color = colors.onSecondaryAccent.copy(alpha = 0.75f))
                }
                BentoCard(containerColor = colors.card, modifier = Modifier.weight(1f)) {
                    Text("EST. YEARLY", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    Text(MoneyMath.format(yearlyCost, prefs.defaultCurrency, moneyConfig), style = WalletTextStyles.amountMedium, color = colors.textPrimary)
                    Text("${rules.count { !it.isPaused }} active rules", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                }
            }
        }

        if (rules.isEmpty()) {
            item {
                WalletEmptyState(
                    title = "No recurring schedules",
                    subtitle = "Automate rent, salary, phone bills, gym, and subscriptions with built-in bank-notification duplicate protection.",
                    icon = Icons.Outlined.Autorenew,
                    actionLabel = "Add Schedule",
                    onAction = { showCreate = true }
                )
            }
        } else {
            items(rules, key = { it.id }) { rule ->
                val cat = rule.categoryId?.let { catsById[it] }
                val acc = accsById[rule.accountId]
                val nextDate = LocalDate.ofEpochDay(rule.nextDueEpochDay)
                BentoCard(onClick = { editingRule = rule }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CategoryIconBadge(cat?.iconKey ?: "recurring", cat?.colorHex ?: 0xFFBCA7FF)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(rule.title, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                                if (rule.isPaused) DotMatrixBadge("PAUSED")
                                if (rule.isSubscription) DotMatrixBadge("SUB")
                            }
                            Text(
                                "${rule.frequency.label} • Next: ${nextDate.format(DateTimeFormatter.ofPattern("d MMM yyyy"))} • ${acc?.name ?: "Account"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        }
                        Text(
                            text = MoneyMath.format(rule.amountMinor, rule.currencyCode, moneyConfig),
                            style = WalletTextStyles.amountCompact,
                            color = if (rule.type == TransactionType.INCOME) colors.incomeText else colors.expenseText
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = { onSaveRule(rule.copy(isPaused = !rule.isPaused), null, "") },
                            label = { Text(if (rule.isPaused) "Resume" else "Pause") }
                        )
                        AssistChip(
                            onClick = { onSkipNext(rule) },
                            label = { Text("Skip Next") }
                        )
                        DotMatrixBadge(if (rule.autoPost) "AUTO-POST" else "REMINDER ONLY")
                    }
                }
            }
        }
    }

    if (showCreate || editingRule != null) {
        RecurringEditorSheet(
            existing = editingRule,
            accounts = accounts.filter { !it.isArchived },
            categories = categories.filter { !it.isArchived },
            defaultCurrency = prefs.defaultCurrency,
            onSave = { updated, prevAmt, note ->
                onSaveRule(updated, prevAmt, note)
                showCreate = false
                editingRule = null
            },
            onDelete = editingRule?.let { r ->
                {
                    onDeleteRule(r)
                    editingRule = null
                }
            },
            onDismiss = {
                showCreate = false
                editingRule = null
            }
        )
    }
}

@Composable
private fun RecurringEditorSheet(
    existing: RecurringRuleEntity?,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    defaultCurrency: String,
    onSave: (RecurringRuleEntity, Long?, String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var type by remember { mutableStateOf(existing?.type ?: TransactionType.EXPENSE) }
    var amountInput by remember { mutableStateOf(existing?.let { MoneyMath.minorToBigDecimal(it.amountMinor, it.currencyCode).toPlainString() } ?: "") }
    var frequency by remember { mutableStateOf(existing?.frequency ?: RecurrenceFrequency.MONTHLY) }
    var intervalStr by remember { mutableStateOf((existing?.intervalCount ?: 1).toString()) }
    var nextDue by remember { mutableStateOf(existing?.let { LocalDate.ofEpochDay(it.nextDueEpochDay) } ?: LocalDate.now()) }
    var accountId by remember { mutableStateOf(existing?.accountId ?: accounts.firstOrNull()?.id ?: 1L) }
    var categoryId by remember { mutableStateOf(existing?.categoryId ?: categories.firstOrNull { it.type == type }?.id) }
    var autoPost by remember { mutableStateOf(existing?.autoPost ?: true) }
    var isSubscription by remember { mutableStateOf(existing?.isSubscription ?: false) }
    var showFreqSheet by remember { mutableStateOf(false) }
    var showDateSheet by remember { mutableStateOf(false) }
    var showAccSheet by remember { mutableStateOf(false) }
    var showCatSheet by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.card) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Text(if (existing == null) "New Recurring Schedule" else "Edit Recurring Schedule", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary) }
            item {
                WalletSegmentedControl(
                    options = listOf(TransactionType.EXPENSE, TransactionType.INCOME),
                    selected = type,
                    labelOf = { if (it == TransactionType.EXPENSE) "Expense / Bill" else "Income / Salary" },
                    onSelect = { type = it }
                )
            }
            item { OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title (e.g. Rent, Spotify, Salary)") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(value = amountInput, onValueChange = { amountInput = it }, label = { Text("Amount ($defaultCurrency)") }, singleLine = true, modifier = Modifier.weight(1.3f))
                    OutlinedTextField(value = intervalStr, onValueChange = { if (it.all(Char::isDigit)) intervalStr = it }, label = { Text("Every N") }, singleLine = true, modifier = Modifier.weight(0.7f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    WalletPickerField(label = "Frequency", value = frequency.label, onClick = { showFreqSheet = true }, modifier = Modifier.weight(1f))
                    WalletPickerField(label = "Next Due", value = nextDue.format(DateTimeFormatter.ofPattern("d MMM yyyy")), onClick = { showDateSheet = true }, modifier = Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    WalletPickerField(label = "Account", value = accounts.firstOrNull { it.id == accountId }?.name ?: "Select", onClick = { showAccSheet = true }, modifier = Modifier.weight(1f))
                    WalletPickerField(label = "Category", value = categories.firstOrNull { it.id == categoryId }?.name ?: "Select", onClick = { showCatSheet = true }, modifier = Modifier.weight(1f))
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto-post when due", color = colors.textPrimary)
                    Switch(checked = autoPost, onCheckedChange = { autoPost = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Track as subscription", color = colors.textPrimary)
                    Switch(checked = isSubscription, onCheckedChange = { isSubscription = it })
                }
            }
            item {
                WalletActionButton(
                    text = "Save Schedule",
                    onClick = {
                        val minor = MoneyMath.parseToMinorUnits(amountInput, defaultCurrency)
                        if (title.isNotBlank() && minor != null && minor > 0L) {
                            onSave(
                                (existing ?: RecurringRuleEntity(title = title.trim(), amountMinor = minor, accountId = accountId, nextDueEpochDay = nextDue.toEpochDay())).copy(
                                    title = title.trim(),
                                    merchant = title.trim(),
                                    type = type,
                                    amountMinor = minor,
                                    currencyCode = defaultCurrency,
                                    accountId = accountId,
                                    categoryId = categoryId,
                                    frequency = frequency,
                                    intervalCount = intervalStr.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                                    nextDueEpochDay = nextDue.toEpochDay(),
                                    autoPost = autoPost,
                                    isSubscription = isSubscription
                                ),
                                existing?.amountMinor,
                                if (existing != null && existing.amountMinor != minor) "Price updated" else ""
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (onDelete != null) {
                    Spacer(Modifier.height(8.dp))
                    WalletActionButton(
                        text = "Delete Schedule",
                        containerColor = colors.expenseSurface,
                        contentColor = colors.expenseText,
                        onClick = onDelete,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showFreqSheet) {
        WalletOptionSheet(
            title = "Frequency",
            items = RecurrenceFrequency.entries,
            selected = frequency,
            labelOf = { it.label },
            searchable = false,
            onSelect = { frequency = it },
            onDismiss = { showFreqSheet = false }
        )
    }
    if (showDateSheet) {
        WalletDatePickerSheet(initialDate = nextDue, onSelect = { nextDue = it }, onDismiss = { showDateSheet = false })
    }
    if (showAccSheet) {
        WalletOptionSheet(
            title = "Account",
            items = accounts,
            selected = accounts.firstOrNull { it.id == accountId },
            labelOf = { it.name },
            onSelect = { accountId = it.id },
            onDismiss = { showAccSheet = false }
        )
    }
    if (showCatSheet) {
        WalletOptionSheet(
            title = "Category",
            items = categories.filter { it.type == type },
            selected = categories.firstOrNull { it.id == categoryId },
            labelOf = { it.name },
            onSelect = { categoryId = it.id },
            onDismiss = { showCatSheet = false }
        )
    }
}
