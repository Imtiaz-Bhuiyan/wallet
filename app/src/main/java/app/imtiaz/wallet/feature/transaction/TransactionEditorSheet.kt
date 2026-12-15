package app.imtiaz.wallet.feature.transaction

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.AccountWithBalance
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class SplitDraft(
    val categoryId: Long,
    val amountInput: String,
    val note: String = ""
)

/**
 * Polished custom Add / Edit Transaction Bottom Sheet (Section 8).
 * Fast expense entry in seconds + full calculator keypad, split payments,
 * schedule repeat, templates, duplicate, tags, receipt attach, and instant validation.
 */
@Composable
fun TransactionEditorSheet(
    initialType: TransactionType = TransactionType.EXPENSE,
    editingTransaction: TransactionEntity? = null,
    initialSplits: List<TransactionSplitEntity> = emptyList(),
    prefillDate: LocalDate? = null,
    prefillMerchant: String? = null,
    prefillAmountMinor: Long? = null,
    prefillReceiptPath: String? = null,
    accounts: List<AccountWithBalance>,
    categories: List<CategoryEntity>,
    templates: List<TransactionTemplateEntity>,
    recentMerchants: List<String>,
    prefs: UserPreferences,
    onSuggestCategory: suspend (String, Long, TransactionType, Long?) -> Long?,
    onOpenReceiptScanner: () -> Unit,
    onSave: (
        tx: TransactionEntity,
        splits: List<TransactionSplitEntity>,
        createRecurring: RecurrenceFrequency?,
        saveAsTemplate: Boolean,
        previousCategoryId: Long?
    ) -> Unit,
    onDuplicate: ((TransactionEntity) -> Unit)? = null,
    onDelete: ((TransactionEntity) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val zone = ZoneId.systemDefault()

    val initialLdt = remember(editingTransaction, prefillDate) {
        editingTransaction?.let {
            Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone).toLocalDateTime()
        } ?: LocalDateTime.of(prefillDate ?: LocalDate.now(), LocalTime.now().withSecond(0).withNano(0))
    }

    var txType by remember {
        mutableStateOf(
            editingTransaction?.type?.takeIf { it != TransactionType.ADJUSTMENT } ?: initialType
        )
    }
    var amountExpr by remember {
        mutableStateOf(
            when {
                editingTransaction != null -> MoneyMath.minorToBigDecimal(editingTransaction.amountMinor, editingTransaction.currencyCode).stripTrailingZeros().toPlainString()
                prefillAmountMinor != null && prefillAmountMinor > 0L -> MoneyMath.minorToBigDecimal(prefillAmountMinor, prefs.defaultCurrency).stripTrailingZeros().toPlainString()
                else -> ""
            }
        )
    }
    var showKeypad by remember { mutableStateOf(editingTransaction == null) }
    var currency by remember { mutableStateOf(editingTransaction?.currencyCode ?: prefs.defaultCurrency) }

    val defaultAccountId = remember(accounts, prefs.lastSelectedAccountId, editingTransaction) {
        editingTransaction?.accountId
            ?: prefs.lastSelectedAccountId?.takeIf { id -> accounts.any { it.account.id == id } }
            ?: accounts.firstOrNull()?.account?.id ?: 1L
    }
    var accountId by remember { mutableStateOf(defaultAccountId) }
    var targetAccountId by remember {
        mutableStateOf(
            editingTransaction?.targetAccountId
                ?: accounts.firstOrNull { it.account.id != defaultAccountId }?.account?.id
                ?: defaultAccountId
        )
    }
    var transferFeeInput by remember {
        mutableStateOf(
            editingTransaction?.transferFeeMinor?.takeIf { it > 0L }?.let {
                MoneyMath.minorToBigDecimal(it, currency).toPlainString()
            } ?: ""
        )
    }
    var exchangeRateInput by remember { mutableStateOf("1.0") }

    val filteredCategories = remember(categories, txType) {
        val target = if (txType == TransactionType.INCOME) TransactionType.INCOME else TransactionType.EXPENSE
        categories.filter { it.type == target && !it.isArchived }
    }
    var categoryId by remember(txType) {
        mutableStateOf(
            editingTransaction?.categoryId?.takeIf { id -> filteredCategories.any { it.id == id } }
                ?: filteredCategories.firstOrNull()?.id
        )
    }

    var date by remember { mutableStateOf(initialLdt.toLocalDate()) }
    var time by remember { mutableStateOf(initialLdt.toLocalTime()) }
    var paymentMethod by remember { mutableStateOf(editingTransaction?.paymentMethod ?: PaymentMethod.CARD) }
    var merchant by remember { mutableStateOf(editingTransaction?.merchant ?: prefillMerchant.orEmpty()) }
    var notes by remember { mutableStateOf(editingTransaction?.notes.orEmpty()) }
    var tagsCsv by remember { mutableStateOf(editingTransaction?.tagsCsv.orEmpty()) }
    var receiptPath by remember { mutableStateOf(editingTransaction?.receiptPath ?: prefillReceiptPath) }
    var isReimbursable by remember { mutableStateOf(editingTransaction?.isReimbursable ?: false) }
    var isFavorite by remember { mutableStateOf(editingTransaction?.isFavorite ?: false) }
    var saveAsTemplate by remember { mutableStateOf(false) }
    var repeatFrequency by remember { mutableStateOf<RecurrenceFrequency?>(null) }

    var splitEnabled by remember { mutableStateOf(initialSplits.isNotEmpty()) }
    var splitDrafts by remember {
        mutableStateOf(
            initialSplits.map {
                SplitDraft(it.categoryId, MoneyMath.minorToBigDecimal(it.amountMinor, currency).toPlainString(), it.note)
            }
        )
    }

    var validationError by remember { mutableStateOf<String?>(null) }

    // Sub-sheets
    var showCategorySheet by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showTargetAccountSheet by remember { mutableStateOf(false) }
    var showCurrencySheet by remember { mutableStateOf(false) }
    var showDateSheet by remember { mutableStateOf(false) }
    var showTimeSheet by remember { mutableStateOf(false) }
    var showPaymentSheet by remember { mutableStateOf(false) }
    var showRepeatSheet by remember { mutableStateOf(false) }
    var showTemplatesSheet by remember { mutableStateOf(false) }

    // Auto-suggest category as merchant changes (local rule engine)
    LaunchedEffect(merchant, txType) {
        if (editingTransaction == null && txType != TransactionType.TRANSFER && merchant.length >= 2) {
            val minor = MoneyMath.evaluateExpression(amountExpr)?.let {
                MoneyMath.parseToMinorUnits(it.toPlainString(), currency)
            } ?: 0L
            val suggested = onSuggestCategory(merchant, minor, txType, accountId)
            if (suggested != null && filteredCategories.any { it.id == suggested }) {
                categoryId = suggested
            }
        }
    }

    val selectedAccount = accounts.firstOrNull { it.account.id == accountId }?.account
    val targetAccount = accounts.firstOrNull { it.account.id == targetAccountId }?.account
    val selectedCategory = filteredCategories.firstOrNull { it.id == categoryId }
    val isCrossCurrencyTransfer = txType == TransactionType.TRANSFER &&
        selectedAccount != null && targetAccount != null &&
        !selectedAccount.currencyCode.equals(targetAccount.currencyCode, ignoreCase = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (editingTransaction == null) "New Transaction" else "Edit Transaction",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (templates.isNotEmpty() && editingTransaction == null) {
                            TextButton(onClick = { showTemplatesSheet = true }) {
                                Text("Templates", color = if (colors.isDark) colors.accent else colors.textPrimary)
                            }
                        }
                        IconButton(onClick = onOpenReceiptScanner) {
                            Icon(Icons.Outlined.DocumentScanner, contentDescription = "Scan receipt", tint = colors.textPrimary)
                        }
                    }
                }
            }

            // Segmented Expense / Income / Transfer
            item {
                WalletSegmentedControl(
                    options = listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER),
                    selected = txType,
                    labelOf = {
                        when (it) {
                            TransactionType.EXPENSE -> "Expense"
                            TransactionType.INCOME -> "Income"
                            TransactionType.TRANSFER -> "Transfer"
                            else -> "Other"
                        }
                    },
                    onSelect = {
                        txType = it
                        validationError = null
                    },
                    activeContainerColor = {
                        when (it) {
                            TransactionType.EXPENSE -> colors.expenseSurface
                            TransactionType.INCOME -> colors.incomeSurface
                            else -> colors.infoSurface
                        }
                    },
                    activeContentColor = {
                        when (it) {
                            TransactionType.EXPENSE -> colors.expenseText
                            TransactionType.INCOME -> colors.incomeText
                            else -> colors.infoText
                        }
                    }
                )
            }

            // Hero Amount Display (tap to toggle custom calculator keypad)
            item {
                val symbol = CurrencyCatalog.symbolOf(currency)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.bgSecondary)
                        .border(1.dp, if (showKeypad) colors.accent else colors.border, RoundedCornerShape(20.dp))
                        .clickable { showKeypad = !showKeypad }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.elevated)
                                .clickable { showCurrencySheet = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(currency, style = WalletTextStyles.dotBadge, color = colors.textPrimary)
                        }
                        Text(
                            text = if (amountExpr.isBlank()) "${symbol}0.00" else "$symbol$amountExpr",
                            style = WalletTextStyles.mainBalance,
                            color = if (amountExpr.isBlank()) colors.textSecondary else colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = if (showKeypad) Icons.Outlined.KeyboardHide else Icons.Outlined.Dialpad,
                        contentDescription = "Toggle calculator keypad",
                        tint = colors.textSecondary
                    )
                }
            }

            if (showKeypad) {
                item {
                    WalletCalculatorKeypad(
                        expression = amountExpr,
                        currencySymbol = CurrencyCatalog.symbolOf(currency),
                        decimalChar = prefs.decimalSeparator.char,
                        onExpressionChange = {
                            amountExpr = it
                            validationError = null
                        },
                        onDone = { showKeypad = false }
                    )
                }
            }

            if (validationError != null) {
                item {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.expenseText
                    )
                }
            }

            // Merchant input + recent suggestions
            item {
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text(if (txType == TransactionType.TRANSFER) "Transfer label" else "Merchant / Title") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                val matchingMerchants = remember(merchant, recentMerchants) {
                    if (merchant.isBlank()) recentMerchants.take(6)
                    else recentMerchants.filter { it.contains(merchant, ignoreCase = true) && !it.equals(merchant, true) }.take(5)
                }
                if (matchingMerchants.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(matchingMerchants) { m ->
                            AssistChip(
                                onClick = { merchant = m },
                                label = { Text(m, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                }
            }

            // Category & Account selectors
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (txType != TransactionType.TRANSFER) {
                        WalletPickerField(
                            label = "Category",
                            value = selectedCategory?.name ?: "Select",
                            onClick = { showCategorySheet = true },
                            leading = selectedCategory?.let { cat ->
                                { CategoryIconBadge(cat.iconKey, cat.colorHex, containerSize = 28.dp, iconSize = 15.dp) }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    WalletPickerField(
                        label = if (txType == TransactionType.TRANSFER) "From Account" else "Account",
                        value = selectedAccount?.name ?: "Select",
                        onClick = { showAccountSheet = true },
                        leading = selectedAccount?.let { acc ->
                            { CategoryIconBadge(acc.iconKey, acc.colorHex, containerSize = 28.dp, iconSize = 15.dp) }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Transfer target account + optional fee + cross-currency rate
            if (txType == TransactionType.TRANSFER) {
                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WalletPickerField(
                            label = "To Account",
                            value = targetAccount?.name ?: "Select",
                            onClick = { showTargetAccountSheet = true },
                            leading = targetAccount?.let { acc ->
                                { CategoryIconBadge(acc.iconKey, acc.colorHex, containerSize = 28.dp, iconSize = 15.dp) }
                            },
                            modifier = Modifier.weight(1.2f)
                        )
                        OutlinedTextField(
                            value = transferFeeInput,
                            onValueChange = { transferFeeInput = it },
                            label = { Text("Fee (opt)") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                }
                if (isCrossCurrencyTransfer) {
                    item {
                        OutlinedTextField(
                            value = exchangeRateInput,
                            onValueChange = { exchangeRateInput = it },
                            label = { Text("Rate: 1 ${selectedAccount?.currencyCode} → ${targetAccount?.currencyCode}") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Date & Time custom pickers
            item {
                val timeFmt = if (prefs.use24HourTime) DateTimeFormatter.ofPattern("HH:mm") else DateTimeFormatter.ofPattern("h:mm a")
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WalletPickerField(
                        label = "Date",
                        value = date.format(DateTimeFormatter.ofPattern("d MMM yyyy")),
                        onClick = { showDateSheet = true },
                        modifier = Modifier.weight(1.2f)
                    )
                    WalletPickerField(
                        label = "Time",
                        value = time.format(timeFmt),
                        onClick = { showTimeSheet = true },
                        modifier = Modifier.weight(0.8f)
                    )
                }
            }

            // Payment method & Repeat
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WalletPickerField(
                        label = "Payment Method",
                        value = paymentMethod.label,
                        onClick = { showPaymentSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                    WalletPickerField(
                        label = "Repeat",
                        value = repeatFrequency?.label ?: "Never",
                        onClick = { showRepeatSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Notes & Tags
            item {
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes") },
                    shape = RoundedCornerShape(14.dp),
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                OutlinedTextField(
                    value = tagsCsv,
                    onValueChange = { tagsCsv = it },
                    label = { Text("Tags (comma separated, e.g. university, shared)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Split payment toggle & editor (for Expense / Income)
            if (txType != TransactionType.TRANSFER && filteredCategories.size >= 2) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Split across categories", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                        Switch(
                            checked = splitEnabled,
                            onCheckedChange = { enabled ->
                                splitEnabled = enabled
                                if (enabled && splitDrafts.isEmpty()) {
                                    splitDrafts = listOf(
                                        SplitDraft(filteredCategories[0].id, amountExpr),
                                        SplitDraft(filteredCategories[1].id, "0")
                                    )
                                }
                            }
                        )
                    }
                    if (splitEnabled) {
                        Spacer(Modifier.height(6.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            splitDrafts.forEachIndexed { idx, draft ->
                                val cat = filteredCategories.firstOrNull { it.id == draft.categoryId }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = cat?.name ?: "Category",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.textPrimary,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colors.bgSecondary)
                                            .clickable {
                                                val nextIdx = (filteredCategories.indexOfFirst { it.id == draft.categoryId } + 1) % filteredCategories.size
                                                splitDrafts = splitDrafts.toMutableList().also {
                                                    it[idx] = draft.copy(categoryId = filteredCategories[nextIdx].id)
                                                }
                                            }
                                            .padding(10.dp)
                                    )
                                    OutlinedTextField(
                                        value = draft.amountInput,
                                        onValueChange = { v ->
                                            splitDrafts = splitDrafts.toMutableList().also { it[idx] = draft.copy(amountInput = v) }
                                        },
                                        singleLine = true,
                                        modifier = Modifier.width(104.dp)
                                    )
                                }
                            }
                            TextButton(
                                onClick = {
                                    val nextCat = filteredCategories[splitDrafts.size % filteredCategories.size]
                                    splitDrafts = splitDrafts + SplitDraft(nextCat.id, "0")
                                }
                            ) {
                                Text("+ Add split line", color = if (colors.isDark) colors.accent else colors.textPrimary)
                            }
                        }
                    }
                }
            }

            // Extra option chips (Reimbursable, Favorite, Save as Template)
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = isReimbursable,
                        onClick = { isReimbursable = !isReimbursable },
                        label = { Text("Reimbursable") }
                    )
                    FilterChip(
                        selected = isFavorite,
                        onClick = { isFavorite = !isFavorite },
                        label = { Text("Favourite") }
                    )
                    FilterChip(
                        selected = saveAsTemplate,
                        onClick = { saveAsTemplate = !saveAsTemplate },
                        label = { Text("Save template") }
                    )
                    if (!receiptPath.isNullOrBlank()) {
                        AssistChip(
                            onClick = { receiptPath = null },
                            label = { Text("Receipt attached ×") }
                        )
                    }
                }
            }

            // Primary Save + optional Duplicate / Delete actions
            item {
                Spacer(Modifier.height(4.dp))
                WalletActionButton(
                    text = if (editingTransaction == null) "Save Transaction" else "Update Transaction",
                    icon = Icons.Outlined.Check,
                    onClick = {
                        val evaluated = MoneyMath.evaluateExpression(amountExpr)
                        val minor = evaluated?.let { MoneyMath.parseToMinorUnits(it.toPlainString(), currency) }
                        if (minor == null || minor <= 0L) {
                            validationError = "Please enter an amount greater than 0."
                            return@WalletActionButton
                        }
                        if (txType == TransactionType.TRANSFER && accountId == targetAccountId) {
                            validationError = "Choose two different accounts for a transfer."
                            return@WalletActionButton
                        }
                        val feeMinor = transferFeeInput.takeIf { it.isNotBlank() }?.let {
                            MoneyMath.parseToMinorUnits(it, currency) ?: 0L
                        } ?: 0L

                        val targetMinor = if (txType == TransactionType.TRANSFER) {
                            if (isCrossCurrencyTransfer) {
                                val rate = exchangeRateInput.replace(',', '.').toBigDecimalOrNull()
                                if (rate == null || rate <= BigDecimal.ZERO) {
                                    validationError = "Enter a valid positive exchange rate."
                                    return@WalletActionButton
                                }
                                MoneyMath.convertMinor(minor, selectedAccount!!.currencyCode, targetAccount!!.currencyCode, rate)
                            } else minor
                        } else null

                        val splits = if (splitEnabled && txType != TransactionType.TRANSFER) {
                            val built = splitDrafts.mapNotNull { d ->
                                val m = MoneyMath.parseToMinorUnits(d.amountInput, currency)
                                if (m != null && m > 0L) TransactionSplitEntity(transactionId = 0, categoryId = d.categoryId, amountMinor = m, note = d.note)
                                else null
                            }
                            if (built.sumOf { it.amountMinor } != minor) {
                                validationError = "Split amounts must add up to the total transaction amount."
                                return@WalletActionButton
                            }
                            built
                        } else emptyList()

                        val epochMs = LocalDateTime.of(date, time).atZone(zone).toInstant().toEpochMilli()
                        val entity = (editingTransaction ?: TransactionEntity(
                            type = txType,
                            amountMinor = minor,
                            accountId = accountId,
                            timestampEpochMs = epochMs
                        )).copy(
                            type = txType,
                            amountMinor = minor,
                            currencyCode = currency,
                            accountId = accountId,
                            targetAccountId = if (txType == TransactionType.TRANSFER) targetAccountId else null,
                            targetAmountMinor = targetMinor,
                            targetCurrencyCode = if (txType == TransactionType.TRANSFER) targetAccount?.currencyCode else null,
                            transferFeeMinor = feeMinor,
                            categoryId = if (txType == TransactionType.TRANSFER) null else categoryId,
                            merchant = merchant.trim(),
                            notes = notes.trim(),
                            paymentMethod = paymentMethod,
                            timestampEpochMs = epochMs,
                            tagsCsv = tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }.joinToString(","),
                            receiptPath = receiptPath,
                            isReimbursable = isReimbursable,
                            isFavorite = isFavorite
                        )
                        onSave(entity, splits, repeatFrequency, saveAsTemplate, editingTransaction?.categoryId)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (editingTransaction != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onDuplicate != null) {
                            WalletActionButton(
                                text = "Duplicate",
                                containerColor = colors.elevated,
                                contentColor = colors.textPrimary,
                                onClick = {
                                    onDuplicate(editingTransaction)
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (onDelete != null) {
                            WalletActionButton(
                                text = "Delete",
                                containerColor = colors.expenseSurface,
                                contentColor = colors.expenseText,
                                onClick = {
                                    onDelete(editingTransaction)
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }

    // Custom colourful Category Grid Sheet with Search
    if (showCategorySheet) {
        CategoryGridPickerSheet(
            categories = filteredCategories,
            selectedId = categoryId,
            onSelect = { categoryId = it.id },
            onDismiss = { showCategorySheet = false }
        )
    }

    if (showAccountSheet) {
        WalletOptionSheet(
            title = "Select Account",
            items = accounts,
            selected = accounts.firstOrNull { it.account.id == accountId },
            labelOf = { it.account.name },
            subtitleOf = { MoneyMath.format(it.currentBalanceMinor, it.account.currencyCode, prefs.moneyFormatConfig()) },
            leadingOf = { CategoryIconBadge(it.account.iconKey, it.account.colorHex, containerSize = 34.dp, iconSize = 18.dp) },
            onSelect = {
                accountId = it.account.id
                currency = it.account.currencyCode
            },
            onDismiss = { showAccountSheet = false }
        )
    }

    if (showTargetAccountSheet) {
        WalletOptionSheet(
            title = "Destination Account",
            items = accounts.filter { it.account.id != accountId },
            selected = accounts.firstOrNull { it.account.id == targetAccountId },
            labelOf = { it.account.name },
            subtitleOf = { MoneyMath.format(it.currentBalanceMinor, it.account.currencyCode, prefs.moneyFormatConfig()) },
            leadingOf = { CategoryIconBadge(it.account.iconKey, it.account.colorHex, containerSize = 34.dp, iconSize = 18.dp) },
            onSelect = { targetAccountId = it.account.id },
            onDismiss = { showTargetAccountSheet = false }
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

    if (showDateSheet) {
        WalletDatePickerSheet(
            initialDate = date,
            weekStartsMonday = prefs.weekStartsMonday,
            onSelect = { date = it },
            onDismiss = { showDateSheet = false }
        )
    }

    if (showTimeSheet) {
        WalletTimePickerSheet(
            initialTime = time,
            use24Hour = prefs.use24HourTime,
            onSelect = { time = it },
            onDismiss = { showTimeSheet = false }
        )
    }

    if (showPaymentSheet) {
        WalletOptionSheet(
            title = "Payment Method",
            items = PaymentMethod.entries,
            selected = paymentMethod,
            labelOf = { it.label },
            searchable = false,
            onSelect = { paymentMethod = it },
            onDismiss = { showPaymentSheet = false }
        )
    }

    if (showRepeatSheet) {
        WalletOptionSheet(
            title = "Repeat Schedule",
            items = listOf<RecurrenceFrequency?>(null) + RecurrenceFrequency.entries,
            selected = repeatFrequency,
            labelOf = { it?.label ?: "Does not repeat" },
            searchable = false,
            onSelect = { repeatFrequency = it },
            onDismiss = { showRepeatSheet = false }
        )
    }

    if (showTemplatesSheet) {
        WalletOptionSheet(
            title = "Apply Template",
            items = templates,
            selected = null,
            labelOf = { it.name },
            subtitleOf = { MoneyMath.format(it.amountMinor, it.currencyCode, prefs.moneyFormatConfig()) },
            onSelect = { tpl ->
                txType = tpl.type
                amountExpr = MoneyMath.minorToBigDecimal(tpl.amountMinor, tpl.currencyCode).stripTrailingZeros().toPlainString()
                currency = tpl.currencyCode
                accountId = tpl.accountId
                categoryId = tpl.categoryId
                merchant = tpl.merchant
                paymentMethod = tpl.paymentMethod
                notes = tpl.notes
                tagsCsv = tpl.tagsCsv
            },
            onDismiss = { showTemplatesSheet = false }
        )
    }
}

@Composable
fun CategoryGridPickerSheet(
    categories: List<CategoryEntity>,
    selectedId: Long?,
    onSelect: (CategoryEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var search by remember { mutableStateOf("") }
    val filtered = remember(categories, search) {
        if (search.isBlank()) categories
        else categories.filter { it.name.contains(search.trim(), ignoreCase = true) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Choose Category", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search categories...") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 86.dp),
                modifier = Modifier.heightIn(max = 360.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { cat ->
                    val isSelected = cat.id == selectedId
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (isSelected) colors.accent.copy(alpha = 0.2f) else colors.bgSecondary)
                            .border(
                                1.dp,
                                if (isSelected) colors.accent else colors.border.copy(alpha = 0.4f),
                                RoundedCornerShape(18.dp)
                            )
                            .clickable {
                                onSelect(cat)
                                onDismiss()
                            }
                            .padding(vertical = 12.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CategoryIconBadge(cat.iconKey, cat.colorHex)
                        Text(
                            text = cat.name,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
