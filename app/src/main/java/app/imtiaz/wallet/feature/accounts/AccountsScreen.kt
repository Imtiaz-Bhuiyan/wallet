package app.imtiaz.wallet.feature.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.ExchangeRateEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.AccountType
import app.imtiaz.wallet.core.model.CurrencyCatalog
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.AccountWithBalance

@Composable
fun AccountsScreen(
    accounts: List<AccountWithBalance>,
    exchangeRates: List<ExchangeRateEntity>,
    prefs: UserPreferences,
    onBack: () -> Unit,
    onSaveAccount: (AccountEntity) -> Unit,
    onDeleteAccount: (AccountEntity) -> Unit,
    onReconcile: (accountId: Long, targetBalanceMinor: Long, note: String) -> Unit,
    onOpenTransfer: () -> Unit,
    onRefreshRates: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = prefs.moneyFormatConfig()

    var editingAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var reconcilingAccount by remember { mutableStateOf<AccountWithBalance?>(null) }

    val active = remember(accounts) { accounts.filter { !it.account.isArchived } }
    val archived = remember(accounts) { accounts.filter { it.account.isArchived } }

    // Group totals strictly per currency (never combine currencies without explicit exchange rate)
    val totalsByCurrency = remember(active) {
        active.filter { it.account.includeInTotal }
            .groupBy { it.account.currencyCode }
            .mapValues { (_, list) -> list.sumOf { it.currentBalanceMinor } }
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
                        Text("VAULTS // BALANCES", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Text("Accounts", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick = onOpenTransfer) {
                        Icon(Icons.Outlined.SwapHoriz, "Transfer", tint = colors.textPrimary)
                    }
                    IconButton(onClick = { showCreateSheet = true }) {
                        Icon(Icons.Outlined.Add, "Add account", tint = colors.accent)
                    }
                }
            }
        }

        // Totals per currency
        item {
            BentoCard(containerColor = colors.accent, borderColor = null) {
                val fg = colors.onAccent
                Text("NET INCLUDED BALANCES", style = WalletTextStyles.dotBadge, color = fg.copy(alpha = 0.72f))
                Spacer(Modifier.height(8.dp))
                if (totalsByCurrency.isEmpty()) {
                    Text(MoneyMath.format(0L, prefs.defaultCurrency, moneyConfig), style = WalletTextStyles.mainBalance, color = fg)
                } else {
                    totalsByCurrency.forEach { (cur, sum) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(cur, style = WalletTextStyles.dotLabel, color = fg.copy(alpha = 0.8f))
                            Text(MoneyMath.format(sum, cur, moneyConfig), style = WalletTextStyles.mainBalance, color = fg)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WalletActionButton(
                        text = "New Account",
                        icon = Icons.Outlined.Add,
                        containerColor = fg,
                        contentColor = colors.accent,
                        onClick = { showCreateSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                    WalletActionButton(
                        text = "Transfer",
                        icon = Icons.Outlined.SwapHoriz,
                        containerColor = fg.copy(alpha = 0.16f),
                        contentColor = fg,
                        onClick = onOpenTransfer,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Active accounts
        item { WalletSectionHeader(title = "Active Accounts", badge = "${active.size}") }

        items(active, key = { it.account.id }) { ab ->
            AccountItemCard(
                item = ab,
                moneyConfig = moneyConfig,
                onEdit = { editingAccount = ab.account },
                onReconcile = { reconcilingAccount = ab }
            )
        }

        if (archived.isNotEmpty()) {
            item { WalletSectionHeader(title = "Archived", badge = "${archived.size}") }
            items(archived, key = { "arch_${it.account.id}" }) { ab ->
                AccountItemCard(
                    item = ab,
                    moneyConfig = moneyConfig,
                    onEdit = { editingAccount = ab.account },
                    onReconcile = { reconcilingAccount = ab }
                )
            }
        }

        // Optional Exchange Rates Card
        item {
            BentoCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("EXCHANGE RATES", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                        Text(
                            text = if (prefs.onlineExchangeRatesEnabled) "ECB / Frankfurter enabled" else "Offline manual rates only",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary
                        )
                    }
                    if (prefs.onlineExchangeRatesEnabled) {
                        TextButton(onClick = onRefreshRates) {
                            Text("Refresh", color = if (colors.isDark) colors.accent else colors.textPrimary)
                        }
                    }
                }
                if (exchangeRates.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(exchangeRates.take(8)) { r ->
                            val rateText = java.math.BigDecimal.valueOf(r.rateMicros, 6).stripTrailingZeros().toPlainString()
                            DotMatrixBadge(text = "1 ${r.baseCurrency}=${rateText} ${r.targetCurrency}")
                        }
                    }
                }
            }
        }
    }

    if (showCreateSheet || editingAccount != null) {
        AccountEditorSheet(
            existing = editingAccount,
            defaultCurrency = prefs.defaultCurrency,
            onSave = {
                onSaveAccount(it)
                showCreateSheet = false
                editingAccount = null
            },
            onDelete = editingAccount?.let { acc ->
                {
                    onDeleteAccount(acc)
                    editingAccount = null
                }
            },
            onDismiss = {
                showCreateSheet = false
                editingAccount = null
            }
        )
    }

    reconcilingAccount?.let { target ->
        ReconcileAccountDialog(
            item = target,
            onConfirm = { newMinor, note ->
                onReconcile(target.account.id, newMinor, note)
                reconcilingAccount = null
            },
            onDismiss = { reconcilingAccount = null }
        )
    }
}

@Composable
private fun AccountItemCard(
    item: AccountWithBalance,
    moneyConfig: app.imtiaz.wallet.core.model.MoneyFormatConfig,
    onEdit: () -> Unit,
    onReconcile: () -> Unit
) {
    val colors = WalletTheme.colors
    BentoCard(onClick = onEdit) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CategoryIconBadge(item.account.iconKey, item.account.colorHex, containerSize = 42.dp, iconSize = 21.dp)
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.account.name, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                    if (!item.account.includeInTotal) {
                        DotMatrixBadge("EXCLUDED")
                    }
                }
                Text(
                    text = listOfNotNull(
                        item.account.type.label,
                        item.account.maskedCardLast4?.let { "•••• $it" },
                        "Opening ${MoneyMath.format(item.account.openingBalanceMinor, item.account.currencyCode, moneyConfig)}"
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = MoneyMath.format(item.currentBalanceMinor, item.account.currencyCode, moneyConfig),
                    style = WalletTextStyles.amountMedium,
                    color = colors.textPrimary
                )
                Text(
                    text = "Reconcile",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (colors.isDark) colors.accent else colors.infoText,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onReconcile)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun AccountEditorSheet(
    existing: AccountEntity?,
    defaultCurrency: String,
    onSave: (AccountEntity) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var type by remember { mutableStateOf(existing?.type ?: AccountType.BANK) }
    var iconKey by remember { mutableStateOf(existing?.iconKey ?: type.defaultIcon) }
    var colorHex by remember { mutableStateOf(existing?.colorHex ?: 0xFFD2F86A) }
    var currency by remember { mutableStateOf(existing?.currencyCode ?: defaultCurrency) }
    var openingInput by remember {
        mutableStateOf(
            existing?.let { MoneyMath.minorToBigDecimal(it.openingBalanceMinor, it.currencyCode).toPlainString() } ?: "0"
        )
    }
    var cardLast4 by remember { mutableStateOf(existing?.maskedCardLast4.orEmpty()) }
    var includeInTotal by remember { mutableStateOf(existing?.includeInTotal ?: true) }
    var isArchived by remember { mutableStateOf(existing?.isArchived ?: false) }
    var isPinned by remember { mutableStateOf(existing?.isPinned ?: false) }
    var showTypeSheet by remember { mutableStateOf(false) }
    var showCurrencySheet by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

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
            item { Text(if (existing == null) "New Account" else "Edit Account", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary) }

            item {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("Account name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    WalletPickerField(label = "Type", value = type.label, onClick = { showTypeSheet = true }, modifier = Modifier.weight(1.2f))
                    WalletPickerField(label = "Currency", value = currency, onClick = { showCurrencySheet = true }, modifier = Modifier.weight(0.8f))
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = openingInput,
                        onValueChange = { openingInput = it },
                        label = { Text("Opening balance") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = cardLast4,
                        onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) cardLast4 = it },
                        label = { Text("Card last 4 (opt)") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                }
            }

            item {
                Text("COLOUR", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(WalletIcons.categoryColorSwatches) { hex ->
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(if (hex == colorHex) 3.dp else 0.dp, colors.textPrimary, CircleShape)
                                .clickable { colorHex = hex }
                        )
                    }
                }
            }

            item {
                Text("ICON", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("bank", "card", "cash", "wallet", "savings", "investment", "phone", "star")) { key ->
                        Box(
                            modifier = Modifier
                                .border(if (key == iconKey) 2.dp else 0.dp, colors.accent, RoundedCornerShape(14.dp))
                                .clickable { iconKey = key }
                        ) {
                            CategoryIconBadge(key, colorHex, containerSize = 40.dp)
                        }
                    }
                }
            }

            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Include in total balance", color = colors.textPrimary)
                    Switch(checked = includeInTotal, onCheckedChange = { includeInTotal = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Pin to top", color = colors.textPrimary)
                    Switch(checked = isPinned, onCheckedChange = { isPinned = it })
                }
                if (existing != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Archive account", color = colors.textPrimary)
                        Switch(checked = isArchived, onCheckedChange = { isArchived = it })
                    }
                }
            }

            if (error != null) {
                item { Text(error!!, color = colors.expenseText) }
            }

            item {
                WalletActionButton(
                    text = "Save Account",
                    onClick = {
                        if (name.isBlank()) {
                            error = "Please enter an account name."
                            return@WalletActionButton
                        }
                        val openingMinor = MoneyMath.parseToMinorUnits(openingInput.ifBlank { "0" }, currency) ?: 0L
                        onSave(
                            (existing ?: AccountEntity(name = name.trim())).copy(
                                name = name.trim(),
                                type = type,
                                iconKey = iconKey,
                                colorHex = colorHex,
                                currencyCode = currency,
                                openingBalanceMinor = openingMinor,
                                maskedCardLast4 = cardLast4.takeIf { it.length == 4 },
                                includeInTotal = includeInTotal,
                                isArchived = isArchived,
                                isPinned = isPinned
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (onDelete != null) {
                    Spacer(Modifier.height(8.dp))
                    WalletActionButton(
                        text = "Delete Account",
                        containerColor = colors.expenseSurface,
                        contentColor = colors.expenseText,
                        onClick = onDelete,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    if (showTypeSheet) {
        WalletOptionSheet(
            title = "Account Type",
            items = AccountType.entries,
            selected = type,
            labelOf = { it.label },
            searchable = false,
            onSelect = {
                type = it
                iconKey = it.defaultIcon
            },
            onDismiss = { showTypeSheet = false }
        )
    }

    if (showCurrencySheet) {
        WalletOptionSheet(
            title = "Currency",
            items = CurrencyCatalog.supported,
            selected = CurrencyCatalog.get(currency),
            labelOf = { "${it.code} (${it.symbol})" },
            subtitleOf = { it.name },
            onSelect = { currency = it.code },
            onDismiss = { showCurrencySheet = false }
        )
    }
}

@Composable
private fun ReconcileAccountDialog(
    item: AccountWithBalance,
    onConfirm: (Long, String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var actualInput by remember {
        mutableStateOf(MoneyMath.minorToBigDecimal(item.currentBalanceMinor, item.account.currencyCode).toPlainString())
    }
    var note by remember { mutableStateOf("Balance reconciliation") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = { Text("Reconcile ${item.account.name}", color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Enter the real balance shown in your bank app. Wallet will log an auditable adjustment entry.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary
                )
                OutlinedTextField(
                    value = actualInput,
                    onValueChange = { actualInput = it },
                    label = { Text("Actual balance (${item.account.currencyCode})") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Adjustment note") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val target = MoneyMath.parseToMinorUnits(actualInput, item.account.currencyCode)
                if (target != null) onConfirm(target, note.trim())
            }) {
                Text("Adjust", color = if (colors.isDark) colors.accent else colors.textPrimary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = colors.textSecondary) }
        }
    )
}
