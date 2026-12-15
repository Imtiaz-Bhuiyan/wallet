package app.imtiaz.wallet.feature.extras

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
import app.imtiaz.wallet.core.database.entity.DebtEntryEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.database.entity.TransactionTemplateEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.DebtDirection
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.InsightsEngine

/**
 * Optional Personalisation Hub (Section 26):
 * No-spending streaks, monthly recap, lent & borrowed tracker, reimbursements, and quick templates.
 */
@Composable
fun PersonalisationExtrasScreen(
    transactions: List<TransactionEntity>,
    reimbursables: List<TransactionEntity>,
    debts: List<DebtEntryEntity>,
    templates: List<TransactionTemplateEntity>,
    prefs: UserPreferences,
    onBack: () -> Unit,
    onSaveDebt: (DebtEntryEntity) -> Unit,
    onDeleteDebt: (DebtEntryEntity) -> Unit,
    onToggleReimbursed: (TransactionEntity) -> Unit,
    onDeleteTemplate: (TransactionTemplateEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = prefs.moneyFormatConfig()

    val noSpendStreak = remember(transactions) { InsightsEngine.calculateNoSpendStreak(transactions) }
    var showAddDebt by remember { mutableStateOf(false) }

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
                        Text("OPTIONAL // HABITS & DEBTS", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Text("Financial Extras", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                    }
                }
                IconButton(onClick = { showAddDebt = true }) {
                    Icon(Icons.Outlined.PersonAdd, "Add lent/borrowed", tint = colors.accent)
                }
            }
        }

        // No-spending streak + Monthly recap
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                BentoCard(containerColor = colors.incomeSurface, borderColor = null, modifier = Modifier.weight(1f)) {
                    Text("NO-SPEND STREAK", style = WalletTextStyles.dotBadge, color = colors.incomeText)
                    Spacer(Modifier.height(4.dp))
                    Text("$noSpendStreak day${if (noSpendStreak == 1) "" else "s"}", style = WalletTextStyles.mainBalance, color = colors.incomeText)
                    Text("Consecutive zero-spend days", style = MaterialTheme.typography.bodySmall, color = colors.incomeText.copy(alpha = 0.8f))
                }
                BentoCard(containerColor = colors.card, modifier = Modifier.weight(1f)) {
                    Text("MILESTONE", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                    Spacer(Modifier.height(4.dp))
                    Text("${transactions.size}", style = WalletTextStyles.mainBalance, color = colors.textPrimary)
                    Text("Total logged entries", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                }
            }
        }

        // Lent & Borrowed Tracker
        item {
            WalletSectionHeader(
                title = "Lent & Borrowed",
                badge = "${debts.count { !it.isSettled }} OPEN",
                actionText = "+ Add",
                onActionClick = { showAddDebt = true }
            )
        }
        if (debts.isEmpty()) {
            item {
                BentoCard {
                    Text("Track money lent to friends or borrowed without mixing it into expenses.", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                }
            }
        } else {
            items(debts, key = { "debt_${it.id}" }) { d ->
                BentoCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(d.personName, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                                DotMatrixBadge(if (d.isSettled) "SETTLED" else d.direction.name)
                            }
                            if (d.note.isNotBlank()) {
                                Text(d.note, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                            }
                        }
                        Text(
                            MoneyMath.format(d.amountMinor, d.currencyCode, moneyConfig),
                            style = WalletTextStyles.amountCompact,
                            color = if (d.direction == DebtDirection.LENT) colors.incomeText else colors.expenseText
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = { onSaveDebt(d.copy(isSettled = !d.isSettled, settledAmountMinor = if (!d.isSettled) d.amountMinor else 0L)) },
                            label = { Text(if (d.isSettled) "Reopen" else "Mark Settled") }
                        )
                        AssistChip(onClick = { onDeleteDebt(d) }, label = { Text("Delete") })
                    }
                }
            }
        }

        // Reimbursements Tracker
        item { WalletSectionHeader(title = "Reimbursements", badge = "${reimbursables.count { !it.isReimbursed }} PENDING") }
        if (reimbursables.isEmpty()) {
            item {
                BentoCard {
                    Text("Mark any transaction as Reimbursable when adding it to track pending payouts here.", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                }
            }
        } else {
            items(reimbursables, key = { "reimb_${it.id}" }) { tx ->
                BentoCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tx.merchant.ifBlank { "Reimbursable item" }, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                            Text(MoneyMath.format(tx.amountMinor, tx.currencyCode, moneyConfig), style = WalletTextStyles.amountCompact, color = colors.highlightText)
                        }
                        Switch(checked = tx.isReimbursed, onCheckedChange = { onToggleReimbursed(tx) })
                    }
                }
            }
        }

        // Quick Templates
        item { WalletSectionHeader(title = "Quick Templates", badge = "${templates.size}") }
        if (templates.isNotEmpty()) {
            items(templates, key = { "tpl_${it.id}" }) { tpl ->
                BentoCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tpl.name, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                            Text(MoneyMath.format(tpl.amountMinor, tpl.currencyCode, moneyConfig), style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        }
                        IconButton(onClick = { onDeleteTemplate(tpl) }) {
                            Icon(Icons.Outlined.DeleteOutline, "Delete template", tint = colors.expenseText)
                        }
                    }
                }
            }
        }
    }

    if (showAddDebt) {
        var person by remember { mutableStateOf("") }
        var amount by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        var direction by remember { mutableStateOf(DebtDirection.LENT) }

        AlertDialog(
            onDismissRequest = { showAddDebt = false },
            containerColor = colors.card,
            title = { Text("Track Lent / Borrowed", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WalletSegmentedControl(
                        options = DebtDirection.entries,
                        selected = direction,
                        labelOf = { it.label },
                        onSelect = { direction = it }
                    )
                    OutlinedTextField(value = person, onValueChange = { person = it }, label = { Text("Person's name") }, singleLine = true)
                    OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Amount (${prefs.defaultCurrency})") }, singleLine = true)
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val minor = MoneyMath.parseToMinorUnits(amount, prefs.defaultCurrency)
                    if (person.isNotBlank() && minor != null && minor > 0L) {
                        onSaveDebt(
                            DebtEntryEntity(
                                personName = person.trim(),
                                direction = direction,
                                amountMinor = minor,
                                currencyCode = prefs.defaultCurrency,
                                note = note.trim()
                            )
                        )
                        showAddDebt = false
                    }
                }) { Text("Save", color = if (colors.isDark) colors.accent else colors.textPrimary) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDebt = false }) { Text("Cancel", color = colors.textSecondary) }
            }
        )
    }
}
