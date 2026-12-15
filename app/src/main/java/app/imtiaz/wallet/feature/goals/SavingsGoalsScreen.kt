package app.imtiaz.wallet.feature.goals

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.SavingsGoalEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.GoalProgress
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun SavingsGoalsScreen(
    goals: List<GoalProgress>,
    accounts: List<AccountEntity>,
    prefs: UserPreferences,
    onBack: () -> Unit,
    onSaveGoal: (SavingsGoalEntity) -> Unit,
    onDeleteGoal: (SavingsGoalEntity) -> Unit,
    onContribute: (goalId: Long, amountMinor: Long, isWithdrawal: Boolean, sourceAccountId: Long?, note: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = prefs.moneyFormatConfig()

    var editingGoal by remember { mutableStateOf<SavingsGoalEntity?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var activeContributionGoal by remember { mutableStateOf<Pair<SavingsGoalEntity, Boolean>?>(null) } // (goal, isWithdrawal)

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
                        Text("MILESTONES // TARGETS", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Text("Savings Goals", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                    }
                }
                IconButton(onClick = { showCreate = true }) {
                    Icon(Icons.Outlined.Add, "New goal", tint = colors.accent)
                }
            }
        }

        if (goals.isEmpty()) {
            item {
                WalletEmptyState(
                    title = "No savings goals yet",
                    subtitle = "Track your emergency fund, tuition, laptop, or travel. Moving money into savings never counts as an expense.",
                    icon = Icons.Outlined.Savings,
                    actionLabel = "Create Goal",
                    onAction = { showCreate = true }
                )
            }
        } else {
            items(goals, key = { it.goal.id }) { gp ->
                val g = gp.goal
                val pct = (gp.percentComplete * 100f).roundToInt()
                val animProg by animateFloatAsState(gp.percentComplete, tween(500), label = "goalProg")
                val milestoneLabel = when {
                    pct >= 100 -> "GOAL REACHED ★"
                    pct >= 75 -> "75% MILESTONE"
                    pct >= 50 -> "HALFWAY THERE"
                    pct >= 25 -> "25% STARTED"
                    else -> "$pct% SAVED"
                }

                BentoCard(onClick = { editingGoal = g }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CategoryIconBadge(g.iconKey, g.colorHex, containerSize = 42.dp, iconSize = 20.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(g.name, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                            Text(
                                "${MoneyMath.format(g.currentAmountMinor, g.currencyCode, moneyConfig)} of ${MoneyMath.format(g.targetAmountMinor, g.currencyCode, moneyConfig)}",
                                style = WalletTextStyles.amountCompact,
                                color = colors.textSecondary
                            )
                        }
                        DotMatrixBadge(
                            text = milestoneLabel,
                            containerColor = Color(g.colorHex).copy(alpha = 0.22f),
                            contentColor = if (colors.isDark) Color(g.colorHex) else colors.textPrimary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.bgSecondary)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(animProg)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(g.colorHex))
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        gp.requiredMonthlyMinor?.let { req ->
                            Text(
                                "Need ${MoneyMath.format(req, g.currencyCode, moneyConfig)}/mo",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary
                            )
                        } ?: Text("Flexible target", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)

                        gp.estimatedCompletionDate?.let { eta ->
                            Text(
                                "Est. ${eta.format(DateTimeFormatter.ofPattern("MMM yyyy"))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.infoText
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        WalletActionButton(
                            text = "+ Contribute",
                            onClick = { activeContributionGoal = g to false },
                            modifier = Modifier.weight(1f)
                        )
                        WalletActionButton(
                            text = "Withdraw",
                            containerColor = colors.elevated,
                            contentColor = colors.textPrimary,
                            onClick = { activeContributionGoal = g to true },
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                }
            }
        }
    }

    if (showCreate || editingGoal != null) {
        GoalEditorSheet(
            existing = editingGoal,
            accounts = accounts.filter { !it.isArchived },
            defaultCurrency = prefs.defaultCurrency,
            onSave = {
                onSaveGoal(it)
                showCreate = false
                editingGoal = null
            },
            onDelete = editingGoal?.let { g ->
                {
                    onDeleteGoal(g)
                    editingGoal = null
                }
            },
            onDismiss = {
                showCreate = false
                editingGoal = null
            }
        )
    }

    activeContributionGoal?.let { (goal, isWithdrawal) ->
        GoalContributionDialog(
            goal = goal,
            isWithdrawal = isWithdrawal,
            accounts = accounts.filter { !it.isArchived },
            onConfirm = { amountMinor, sourceAccId, note ->
                onContribute(goal.id, amountMinor, isWithdrawal, sourceAccId, note)
                activeContributionGoal = null
            },
            onDismiss = { activeContributionGoal = null }
        )
    }
}

@Composable
private fun GoalEditorSheet(
    existing: SavingsGoalEntity?,
    accounts: List<AccountEntity>,
    defaultCurrency: String,
    onSave: (SavingsGoalEntity) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var targetInput by remember { mutableStateOf(existing?.let { MoneyMath.minorToBigDecimal(it.targetAmountMinor, it.currencyCode).toPlainString() } ?: "1000") }
    var savedInput by remember { mutableStateOf(existing?.let { MoneyMath.minorToBigDecimal(it.currentAmountMinor, it.currencyCode).toPlainString() } ?: "0") }
    var targetDate by remember { mutableStateOf(existing?.targetDateEpochDay?.let { LocalDate.ofEpochDay(it) } ?: LocalDate.now().plusMonths(6)) }
    var linkedAccountId by remember { mutableStateOf(existing?.linkedAccountId) }
    var showDateSheet by remember { mutableStateOf(false) }
    var showAccSheet by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.card) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(if (existing == null) "New Savings Goal" else "Edit Goal", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Goal name (e.g. Emergency fund, Tuition)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(value = targetInput, onValueChange = { targetInput = it }, label = { Text("Target ($defaultCurrency)") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = savedInput, onValueChange = { savedInput = it }, label = { Text("Already saved") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            WalletPickerField(
                label = "Target Date",
                value = targetDate.format(DateTimeFormatter.ofPattern("d MMM yyyy")),
                onClick = { showDateSheet = true }
            )
            WalletPickerField(
                label = "Linked Savings Account (optional)",
                value = linkedAccountId?.let { id -> accounts.firstOrNull { it.id == id }?.name } ?: "None",
                onClick = { showAccSheet = true }
            )
            WalletActionButton(
                text = "Save Goal",
                onClick = {
                    val target = MoneyMath.parseToMinorUnits(targetInput, defaultCurrency)
                    val saved = MoneyMath.parseToMinorUnits(savedInput.ifBlank { "0" }, defaultCurrency) ?: 0L
                    if (name.isNotBlank() && target != null && target > 0L) {
                        onSave(
                            (existing ?: SavingsGoalEntity(name = name.trim(), targetAmountMinor = target)).copy(
                                name = name.trim(),
                                targetAmountMinor = target,
                                currentAmountMinor = saved,
                                currencyCode = defaultCurrency,
                                targetDateEpochDay = targetDate.toEpochDay(),
                                linkedAccountId = linkedAccountId,
                                isCompleted = saved >= target
                            )
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            if (onDelete != null) {
                WalletActionButton(
                    text = "Delete Goal",
                    containerColor = colors.expenseSurface,
                    contentColor = colors.expenseText,
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (showDateSheet) {
        WalletDatePickerSheet(initialDate = targetDate, onSelect = { targetDate = it }, onDismiss = { showDateSheet = false })
    }
    if (showAccSheet) {
        WalletOptionSheet(
            title = "Linked Savings Account",
            items = listOf<AccountEntity?>(null) + accounts,
            selected = accounts.firstOrNull { it.id == linkedAccountId },
            labelOf = { it?.name ?: "None (track independently)" },
            onSelect = { linkedAccountId = it?.id },
            onDismiss = { showAccSheet = false }
        )
    }
}

@Composable
private fun GoalContributionDialog(
    goal: SavingsGoalEntity,
    isWithdrawal: Boolean,
    accounts: List<AccountEntity>,
    onConfirm: (Long, Long?, String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var amountInput by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var sourceAccountId by remember { mutableStateOf(accounts.firstOrNull { it.id != goal.linkedAccountId }?.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = { Text(if (isWithdrawal) "Withdraw from ${goal.name}" else "Contribute to ${goal.name}", color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = amountInput, onValueChange = { amountInput = it }, label = { Text("Amount (${goal.currencyCode})") }, singleLine = true)
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note (optional)") }, singleLine = true)
                if (goal.linkedAccountId != null) {
                    Text(
                        "Recorded as a transfer (will not appear as an expense).",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.incomeText
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val minor = MoneyMath.parseToMinorUnits(amountInput, goal.currencyCode)
                if (minor != null && minor > 0L) onConfirm(minor, sourceAccountId, note.trim())
            }) {
                Text("Confirm", color = if (colors.isDark) colors.accent else colors.textPrimary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = colors.textSecondary) }
        }
    )
}
