package app.imtiaz.wallet.feature.transaction

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
 * Wallet 3.0 Add / Edit Transaction Bottom Sheet:
 * - Fast no-scroll regular purchase flow with sticky Save bar pinned above keyboard/keypad.
 * - Done on calculator evaluates amount and advances focus to Merchant (never silently saves).
 * - Draft survives rotation/recreation via rememberSaveable; confirms before discarding dirty edits.
 * - Expandable Details, Split (with live remainder math), and Options groups auto-expand on edit.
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
    val merchantFocusRequester = remember { FocusRequester() }
    val moneyConfig = prefs.moneyFormatConfig(respectPrivacy = false)

    val initialLdt = remember(editingTransaction?.id, prefillDate) {
        editingTransaction?.let {
            Instant.ofEpochMilli(it.timestampEpochMs).atZone(zone).toLocalDateTime()
        } ?: LocalDateTime.of(prefillDate ?: LocalDate.now(), LocalTime.now().withSecond(0).withNano(0))
    }

    val draftKey = editingTransaction?.id ?: -1L
    val initialTypeName = (editingTransaction?.type?.takeIf { it != TransactionType.ADJUSTMENT } ?: initialType).name
    var txTypeName by rememberSaveable(draftKey, initialTypeName) { mutableStateOf(initialTypeName) }
    val txType = remember(txTypeName) { runCatching { TransactionType.valueOf(txTypeName) }.getOrDefault(TransactionType.EXPENSE) }

    val initialAmountStr = remember(editingTransaction?.id, prefillAmountMinor) {
        when {
            editingTransaction != null -> MoneyMath.minorToBigDecimal(editingTransaction.amountMinor, editingTransaction.currencyCode).stripTrailingZeros().toPlainString()
            prefillAmountMinor != null && prefillAmountMinor > 0L -> MoneyMath.minorToBigDecimal(prefillAmountMinor, prefs.defaultCurrency).stripTrailingZeros().toPlainString()
            else -> ""
        }
    }
    var amountExpr by rememberSaveable(draftKey, initialAmountStr) { mutableStateOf(initialAmountStr) }
    var showKeypad by rememberSaveable(draftKey) { mutableStateOf(editingTransaction == null && initialAmountStr.isBlank()) }

    val defaultAccountId = remember(accounts, prefs.lastSelectedAccountId, editingTransaction?.id) {
        editingTransaction?.accountId
            ?: prefs.lastSelectedAccountId?.takeIf { id -> accounts.any { it.account.id == id } }
            ?: accounts.firstOrNull()?.account?.id ?: 1L
    }
    var accountId by rememberSaveable(draftKey, defaultAccountId) { mutableStateOf(defaultAccountId) }
    val initialCurrency = remember(editingTransaction?.id, defaultAccountId, accounts) {
        editingTransaction?.currencyCode
            ?: accounts.firstOrNull { it.account.id == defaultAccountId }?.account?.currencyCode
            ?: prefs.defaultCurrency
    }
    var currency by rememberSaveable(draftKey, initialCurrency) { mutableStateOf(initialCurrency) }

    val defaultTargetAccountId = remember(accounts, defaultAccountId, editingTransaction?.id) {
        editingTransaction?.targetAccountId
            ?: accounts.firstOrNull { it.account.id != defaultAccountId }?.account?.id
            ?: defaultAccountId
    }
    var targetAccountId by rememberSaveable(draftKey, defaultTargetAccountId) { mutableStateOf(defaultTargetAccountId) }

    val initialFeeStr = remember(editingTransaction?.id) {
        editingTransaction?.transferFeeMinor?.takeIf { it > 0L }?.let {
            MoneyMath.minorToBigDecimal(it, editingTransaction.currencyCode).stripTrailingZeros().toPlainString()
        }.orEmpty()
    }
    var transferFeeInput by rememberSaveable(draftKey, initialFeeStr) { mutableStateOf(initialFeeStr) }

    val initialCreditedStr = remember(editingTransaction?.id) {
        editingTransaction?.targetAmountMinor?.takeIf { it > 0L }?.let {
            MoneyMath.minorToBigDecimal(it, editingTransaction.targetCurrencyCode ?: currency).stripTrailingZeros().toPlainString()
        }.orEmpty()
    }
    var creditedAmountInput by rememberSaveable(draftKey, initialCreditedStr) { mutableStateOf(initialCreditedStr) }
    var exchangeRateInput by rememberSaveable(draftKey) { mutableStateOf("") }

    val filteredCategories = remember(categories, txType) {
        val target = if (txType == TransactionType.INCOME) TransactionType.INCOME else TransactionType.EXPENSE
        categories.filter { it.type == target && !it.isArchived }
    }
    var categoryId by rememberSaveable(draftKey, txTypeName) {
        mutableStateOf(
            editingTransaction?.categoryId?.takeIf { id -> filteredCategories.any { it.id == id } }
                ?: filteredCategories.firstOrNull()?.id
        )
    }

    var dateEpochDay by rememberSaveable(draftKey, initialLdt) { mutableStateOf(initialLdt.toLocalDate().toEpochDay()) }
    var timeMinuteOfDay by rememberSaveable(draftKey, initialLdt) { mutableStateOf(initialLdt.hour * 60 + initialLdt.minute) }
    val date = remember(dateEpochDay) { LocalDate.ofEpochDay(dateEpochDay) }
    val time = remember(timeMinuteOfDay) { LocalTime.of(timeMinuteOfDay / 60, timeMinuteOfDay % 60) }

    var paymentMethodName by rememberSaveable(draftKey) { mutableStateOf((editingTransaction?.paymentMethod ?: PaymentMethod.CARD).name) }
    val paymentMethod = remember(paymentMethodName) { runCatching { PaymentMethod.valueOf(paymentMethodName) }.getOrDefault(PaymentMethod.CARD) }

    val initialMerchant = editingTransaction?.merchant ?: prefillMerchant.orEmpty()
    var merchant by rememberSaveable(draftKey, initialMerchant) { mutableStateOf(initialMerchant) }
    val initialNotes = editingTransaction?.notes.orEmpty()
    var notes by rememberSaveable(draftKey, initialNotes) { mutableStateOf(initialNotes) }
    val initialTags = editingTransaction?.tagsCsv.orEmpty()
    var tagsCsv by rememberSaveable(draftKey, initialTags) { mutableStateOf(initialTags) }
    var receiptPath by rememberSaveable(draftKey) { mutableStateOf(editingTransaction?.receiptPath ?: prefillReceiptPath) }
    var isReimbursable by rememberSaveable(draftKey) { mutableStateOf(editingTransaction?.isReimbursable ?: false) }
    var isFavorite by rememberSaveable(draftKey) { mutableStateOf(editingTransaction?.isFavorite ?: false) }
    var saveAsTemplate by rememberSaveable(draftKey) { mutableStateOf(false) }
    var repeatFrequencyName by rememberSaveable(draftKey) { mutableStateOf<String?>(null) }
    val repeatFrequency = remember(repeatFrequencyName) { repeatFrequencyName?.let { runCatching { RecurrenceFrequency.valueOf(it) }.getOrNull() } }

    var splitEnabled by rememberSaveable(draftKey) { mutableStateOf(initialSplits.isNotEmpty()) }
    var splitDrafts by remember(draftKey, initialSplits) {
        mutableStateOf(
            initialSplits.map {
                SplitDraft(it.categoryId, MoneyMath.minorToBigDecimal(it.amountMinor, currency).stripTrailingZeros().toPlainString(), it.note)
            }
        )
    }

    // Expandable sections — auto-expand populated groups during edits!
    var showDetailsSection by rememberSaveable(draftKey) {
        mutableStateOf(editingTransaction != null && (initialNotes.isNotBlank() || initialTags.isNotBlank()))
    }
    var showOptionsSection by rememberSaveable(draftKey) {
        mutableStateOf(
            editingTransaction != null &&
                (editingTransaction.isReimbursable || editingTransaction.isFavorite || !editingTransaction.receiptPath.isNullOrBlank())
        )
    }

    var validationError by remember { mutableStateOf<String?>(null) }
    var showDiscardConfirm by remember { mutableStateOf(false) }

    val isDirty = amountExpr != initialAmountStr ||
        merchant != initialMerchant ||
        notes != initialNotes ||
        tagsCsv != initialTags ||
        txTypeName != initialTypeName ||
        accountId != defaultAccountId ||
        splitEnabled != initialSplits.isNotEmpty() ||
        saveAsTemplate ||
        repeatFrequencyName != null

    fun attemptDismiss() {
        if (isDirty) showDiscardConfirm = true else onDismiss()
    }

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

    fun submitTransaction() {
        val evaluated = MoneyMath.evaluateExpression(amountExpr)
        val minor = evaluated?.let { MoneyMath.parseToMinorUnits(it.toPlainString(), currency) }
        if (minor == null || minor <= 0L) {
            validationError = "Enter an amount greater than 0."
            return
        }
        if (txType == TransactionType.TRANSFER) {
            if (selectedAccount == null || targetAccount == null || accountId == targetAccountId) {
                validationError = "Choose two distinct accounts for a transfer."
                return
            }
        }
        val feeMinor = if (transferFeeInput.isBlank()) 0L else {
            val parsedFee = MoneyMath.parseToMinorUnits(transferFeeInput, currency)
            if (parsedFee == null || parsedFee < 0L) {
                validationError = "Transfer fee must be a valid non-negative amount."
                return
            }
            parsedFee
        }

        val targetMinor = if (txType == TransactionType.TRANSFER) {
            if (isCrossCurrencyTransfer) {
                val explicitCredited = creditedAmountInput.takeIf { it.isNotBlank() }
                    ?.let { MoneyMath.parseToMinorUnits(it, targetAccount!!.currencyCode) }
                when {
                    explicitCredited != null && explicitCredited > 0L -> explicitCredited
                    exchangeRateInput.isNotBlank() -> {
                        val rate = exchangeRateInput.replace(',', '.').toBigDecimalOrNull()
                        if (rate == null || rate <= BigDecimal.ZERO) {
                            validationError = "Enter a positive credited amount or valid exchange rate."
                            return
                        }
                        MoneyMath.convertMinor(minor, selectedAccount!!.currencyCode, targetAccount!!.currencyCode, rate)
                    }
                    else -> {
                        validationError = "Enter the credited amount in ${targetAccount!!.currencyCode} (or an exchange rate)."
                        return
                    }
                }
            } else minor
        } else null

        val splits = if (splitEnabled && txType != TransactionType.TRANSFER) {
            val built = mutableListOf<TransactionSplitEntity>()
            for ((idx, d) in splitDrafts.withIndex()) {
                val m = MoneyMath.parseToMinorUnits(d.amountInput, currency)
                if (m == null || m <= 0L) {
                    validationError = "Split line #${idx + 1} must be greater than zero."
                    return
                }
                built += TransactionSplitEntity(transactionId = 0, categoryId = d.categoryId, amountMinor = m, note = d.note)
            }
            val splitSum = built.sumOf { it.amountMinor }
            if (splitSum != minor) {
                val diff = minor - splitSum
                validationError = if (diff > 0L) {
                    "Split lines are short by ${MoneyMath.format(diff, currency, moneyConfig)}."
                } else {
                    "Split lines exceed total by ${MoneyMath.format(-diff, currency, moneyConfig)}."
                }
                return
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
            currencyCode = selectedAccount?.currencyCode ?: currency,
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
    }

    ModalBottomSheet(
        onDismissRequest = { attemptDismiss() },
        sheetState = sheetState,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .padding(horizontal = 20.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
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
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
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
                            txTypeName = it.name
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

                // Compact Hero Amount Display
                item {
                    val symbol = CurrencyCatalog.symbolOf(currency)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.bgSecondary)
                            .border(1.dp, if (showKeypad) colors.accent else colors.border, RoundedCornerShape(18.dp))
                            .clickable { showKeypad = !showKeypad }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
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

                // Merchant input immediately available above fold + suggestions
                item {
                    OutlinedTextField(
                        value = merchant,
                        onValueChange = { merchant = it },
                        label = { Text(if (txType == TransactionType.TRANSFER) "Transfer label" else "Merchant / Title") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(merchantFocusRequester)
                    )
                    val matchingMerchants = remember(merchant, recentMerchants) {
                        if (merchant.isBlank()) recentMerchants.take(5)
                        else recentMerchants.filter { it.contains(merchant, ignoreCase = true) && !it.equals(merchant, true) }.take(5)
                    }
                    if (matchingMerchants.isNotEmpty() && !showKeypad) {
                        Spacer(Modifier.height(4.dp))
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

                // Category & Account selectors immediately visible without scrolling
                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (txType != TransactionType.TRANSFER) {
                            WalletPickerField(
                                label = "Category",
                                value = selectedCategory?.name ?: "Select",
                                onClick = { showCategorySheet = true },
                                leading = selectedCategory?.let { cat ->
                                    { CategoryIconBadge(cat.iconKey, cat.colorHex, containerSize = 26.dp, iconSize = 14.dp) }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        WalletPickerField(
                            label = if (txType == TransactionType.TRANSFER) "From Account" else "Account",
                            value = selectedAccount?.let { "${it.name} (${it.currencyCode})" } ?: "Select",
                            onClick = { showAccountSheet = true },
                            leading = selectedAccount?.let { acc ->
                                { CategoryIconBadge(acc.iconKey, acc.colorHex, containerSize = 26.dp, iconSize = 14.dp) }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Transfer target account + optional fee + cross-currency credited amount
                if (txType == TransactionType.TRANSFER) {
                    item {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            WalletPickerField(
                                label = "To Account",
                                value = targetAccount?.let { "${it.name} (${it.currencyCode})" } ?: "Select",
                                onClick = { showTargetAccountSheet = true },
                                leading = targetAccount?.let { acc ->
                                    { CategoryIconBadge(acc.iconKey, acc.colorHex, containerSize = 26.dp, iconSize = 14.dp) }
                                },
                                modifier = Modifier.weight(1.3f)
                            )
                            OutlinedTextField(
                                value = transferFeeInput,
                                onValueChange = { transferFeeInput = it; validationError = null },
                                label = { Text("Fee ($currency)") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(0.7f)
                            )
                        }
                    }
                    if (isCrossCurrencyTransfer) {
                        item {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = creditedAmountInput,
                                    onValueChange = { creditedAmountInput = it; validationError = null },
                                    label = { Text("Credited (${targetAccount?.currencyCode})") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1.1f)
                                )
                                OutlinedTextField(
                                    value = exchangeRateInput,
                                    onValueChange = { exchangeRateInput = it; validationError = null },
                                    label = { Text("or Rate") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(0.9f)
                                )
                            }
                        }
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

                // Collapsible Calculator Keypad (Done finishes amount and advances focus to Merchant; never auto-saves!)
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
                            onDone = {
                                val evaluated = MoneyMath.evaluateExpression(amountExpr)
                                if (evaluated != null) {
                                    amountExpr = evaluated.stripTrailingZeros().toPlainString()
                                }
                                showKeypad = false
                                runCatching { merchantFocusRequester.requestFocus() }
                            }
                        )
                    }
                }

                // Expandable Group 1: Date, Time, Payment Method, Notes & Tags
                item {
                    val timeFmt = if (prefs.use24HourTime) DateTimeFormatter.ofPattern("HH:mm") else DateTimeFormatter.ofPattern("h:mm a")
                    val detailsSummary = "${date.format(DateTimeFormatter.ofPattern("d MMM"))} • ${time.format(timeFmt)} • ${paymentMethod.label}"
                    ExpandableEditorGroup(
                        title = "Details, Date & Notes",
                        summary = detailsSummary,
                        expanded = showDetailsSection,
                        onToggle = { showDetailsSection = !showDetailsSection }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            WalletPickerField(
                                label = "Payment Method",
                                value = paymentMethod.label,
                                onClick = { showPaymentSheet = true }
                            )
                            OutlinedTextField(
                                value = notes,
                                onValueChange = { notes = it },
                                label = { Text("Notes") },
                                shape = RoundedCornerShape(14.dp),
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = tagsCsv,
                                onValueChange = { tagsCsv = it },
                                label = { Text("Tags (comma separated)") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // Expandable Group 2: Split across categories (with live minor-unit remainder feedback)
                if (txType != TransactionType.TRANSFER && filteredCategories.size >= 2) {
                    item {
                        val totalMinor = MoneyMath.evaluateExpression(amountExpr)
                            ?.let { MoneyMath.parseToMinorUnits(it.toPlainString(), currency) } ?: 0L
                        val allocatedMinor = splitDrafts.sumOf {
                            MoneyMath.parseToMinorUnits(it.amountInput, currency) ?: 0L
                        }
                        val remainderMinor = totalMinor - allocatedMinor

                        ExpandableEditorGroup(
                            title = "Split Across Categories",
                            summary = if (splitEnabled) "${splitDrafts.size} splits" else "Off",
                            expanded = splitEnabled,
                            onToggle = {
                                val next = !splitEnabled
                                splitEnabled = next
                                if (next && splitDrafts.isEmpty()) {
                                    splitDrafts = listOf(
                                        SplitDraft(categoryId ?: filteredCategories[0].id, amountExpr.ifBlank { "0" }),
                                        SplitDraft(
                                            filteredCategories.firstOrNull { it.id != (categoryId ?: filteredCategories[0].id) }?.id
                                                ?: filteredCategories[1].id,
                                            "0"
                                        )
                                    )
                                }
                            }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Live remainder indicator
                                val (remText, remColor) = when {
                                    totalMinor <= 0L -> "Enter total amount first" to colors.textSecondary
                                    remainderMinor == 0L -> "Exact split match (${MoneyMath.format(totalMinor, currency, moneyConfig)})" to colors.incomeText
                                    remainderMinor > 0L -> "${MoneyMath.format(remainderMinor, currency, moneyConfig)} remaining to allocate" to colors.highlightText
                                    else -> "Over total by ${MoneyMath.format(-remainderMinor, currency, moneyConfig)}" to colors.expenseText
                                }
                                Text(remText, style = MaterialTheme.typography.labelMedium, color = remColor)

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
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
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
                                            modifier = Modifier.width(100.dp)
                                        )
                                        if (splitDrafts.size > 2) {
                                            IconButton(
                                                onClick = {
                                                    splitDrafts = splitDrafts.toMutableList().also { it.removeAt(idx) }
                                                }
                                            ) {
                                                Icon(Icons.Outlined.Close, "Remove split line", tint = colors.textSecondary)
                                            }
                                        }
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        val nextCat = filteredCategories[splitDrafts.size % filteredCategories.size]
                                        val prefillRem = if (remainderMinor > 0L) {
                                            MoneyMath.minorToBigDecimal(remainderMinor, currency).stripTrailingZeros().toPlainString()
                                        } else "0"
                                        splitDrafts = splitDrafts + SplitDraft(nextCat.id, prefillRem)
                                    }
                                ) {
                                    Text("+ Add split line", color = if (colors.isDark) colors.accent else colors.textPrimary)
                                }
                            }
                        }
                    }
                }

                // Expandable Group 3: Schedule, Reimbursement, Favourite, Template & Receipt
                item {
                    val optSummary = listOfNotNull(
                        repeatFrequency?.label,
                        if (isReimbursable) "Reimbursable" else null,
                        if (isFavorite) "Favourite" else null,
                        if (saveAsTemplate) "Template" else null,
                        if (!receiptPath.isNullOrBlank()) "Receipt" else null
                    ).joinToString(" • ").ifBlank { "Repeat, receipt & tags" }

                    ExpandableEditorGroup(
                        title = "Schedule, Receipt & Options",
                        summary = optSummary,
                        expanded = showOptionsSection,
                        onToggle = { showOptionsSection = !showOptionsSection }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            WalletPickerField(
                                label = "Repeat Schedule",
                                value = repeatFrequency?.label ?: "Never",
                                onClick = { showRepeatSheet = true }
                            )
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
                    }
                }

                // Secondary edit-mode Duplicate / Delete row
                if (editingTransaction != null) {
                    item {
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

            // Sticky Primary Save bar pinned cleanly above keyboard/keypad!
            HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.card)
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                WalletActionButton(
                    text = if (editingTransaction == null) "Save Transaction" else "Update Transaction",
                    icon = Icons.Outlined.Check,
                    onClick = { submitTransaction() },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            containerColor = colors.card,
            title = { Text("Discard changes?", color = colors.textPrimary) },
            text = {
                Text(
                    "You have unsaved edits in this transaction form.",
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirm = false
                        onDismiss()
                    }
                ) { Text("Discard", color = colors.expenseText) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) {
                    Text("Keep editing", color = if (colors.isDark) colors.accent else colors.textPrimary)
                }
            }
        )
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
            labelOf = { "${it.account.name} (${it.account.currencyCode})" },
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
            labelOf = { "${it.account.name} (${it.account.currencyCode})" },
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
            onSelect = { dateEpochDay = it.toEpochDay() },
            onDismiss = { showDateSheet = false }
        )
    }

    if (showTimeSheet) {
        WalletTimePickerSheet(
            initialTime = time,
            use24Hour = prefs.use24HourTime,
            onSelect = { timeMinuteOfDay = it.hour * 60 + it.minute },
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
            onSelect = { paymentMethodName = it.name },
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
            onSelect = { repeatFrequencyName = it?.name },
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
                txTypeName = tpl.type.name
                amountExpr = MoneyMath.minorToBigDecimal(tpl.amountMinor, tpl.currencyCode).stripTrailingZeros().toPlainString()
                currency = tpl.currencyCode
                accountId = tpl.accountId
                categoryId = tpl.categoryId
                merchant = tpl.merchant
                paymentMethodName = tpl.paymentMethod.name
                notes = tpl.notes
                tagsCsv = tpl.tagsCsv
            },
            onDismiss = { showTemplatesSheet = false }
        )
    }
}

@Composable
private fun ExpandableEditorGroup(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    val colors = WalletTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.bgSecondary)
            .border(1.dp, colors.border.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                tint = colors.textSecondary
            )
        }
        AnimatedVisibility(visible = expanded) {
            Box(modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                content()
            }
        }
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
