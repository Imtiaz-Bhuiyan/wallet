package app.imtiaz.wallet.feature.extras

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.DebtDirection
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Wallet 3.0 Extras Hub:
 * 1. Selectable Monthly Report (same AccountingEngine math as Analytics)
 * 2. Local Receipt Gallery (downsampled thumbnails, view/attach/remove, unavailable-file handling)
 * 3. Habits, Lent/Borrowed, Reimbursements & Quick Templates
 * 4. Ledger Health Audit (non-destructive inspection + user-confirmed repair)
 */
@Composable
fun PersonalisationExtrasScreen(
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity> = emptyList(),
    splitsByTxId: Map<Long, List<TransactionSplitEntity>> = emptyMap(),
    budgets: List<BudgetStatus> = emptyList(),
    recurringRules: List<RecurringRuleEntity> = emptyList(),
    reimbursables: List<TransactionEntity>,
    debts: List<DebtEntryEntity>,
    templates: List<TransactionTemplateEntity>,
    auditIssues: List<LedgerAuditIssue> = emptyList(),
    prefs: UserPreferences,
    onBack: () -> Unit,
    onSaveDebt: (DebtEntryEntity) -> Unit,
    onDeleteDebt: (DebtEntryEntity) -> Unit,
    onToggleReimbursed: (TransactionEntity) -> Unit,
    onDeleteTemplate: (TransactionTemplateEntity) -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit = {},
    onUpdateReceiptPath: (TransactionEntity, String?) -> Unit = { _, _ -> },
    onRefreshAudit: () -> Unit = {},
    onRepairBrokenCategory: (Long) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = prefs.moneyFormatConfig()
    val zone = ZoneId.systemDefault()
    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    var activeTab by rememberSaveable { mutableStateOf(0) } // 0 = Recap, 1 = Receipts, 2 = Debts, 3 = Audit
    var selectedYearMonthStr by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val selectedYm = remember(selectedYearMonthStr) { runCatching { YearMonth.parse(selectedYearMonthStr) }.getOrDefault(YearMonth.now()) }
    var showAddDebt by remember { mutableStateOf(false) }
    var viewingReceiptTx by remember { mutableStateOf<TransactionEntity?>(null) }
    var attachingForTx by remember { mutableStateOf<TransactionEntity?>(null) }

    LaunchedEffect(activeTab) {
        if (activeTab == 3) onRefreshAudit()
    }

    val pickReceiptLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val tx = attachingForTx
        if (uri != null && tx != null) {
            runCatching {
                val receiptsDir = File(context.filesDir, "receipts").apply { mkdirs() }
                val dest = File(receiptsDir, "receipt_${tx.id}_${System.currentTimeMillis()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out -> input.copyTo(out) }
                }
                onUpdateReceiptPath(tx, dest.absolutePath)
            }
        }
        attachingForTx = null
    }

    val noSpendStreak = remember(transactions) { InsightsEngine.calculateNoSpendStreak(transactions) }
    val catsById = remember(categories) { categories.associateBy { it.id } }
    val receiptTxs = remember(transactions) { transactions.filter { !it.receiptPath.isNullOrBlank() } }

    // Selectable Monthly Recap calculations (exact same AccountingEngine rules as Analytics!)
    val cur = prefs.defaultCurrency
    val monthStart = selectedYm.atDay(1)
    val monthEnd = selectedYm.atEndOfMonth()
    val (mStartMs, mEndExclMs) = remember(selectedYm, zone) {
        BalanceAndBudgetEngine.halfOpenRangeEpochMs(monthStart, monthEnd, zone)
    }
    val monthTxs = remember(transactions, cur, mStartMs, mEndExclMs) {
        transactions.filter {
            it.currencyCode.equals(cur, ignoreCase = true) &&
                it.timestampEpochMs >= mStartMs &&
                it.timestampEpochMs < mEndExclMs
        }
    }
    val monthIncome = remember(monthTxs) { monthTxs.sumOf { AccountingEngine.incomeForTransaction(it) } }
    val monthSpending = remember(monthTxs) { monthTxs.sumOf { AccountingEngine.spendingForTransaction(it) } }
    val monthNet = monthIncome - monthSpending
    val monthTopCats = remember(monthTxs, splitsByTxId) {
        AccountingEngine.expandCategoryAllocations(monthTxs, splitsByTxId, TransactionType.EXPENSE)
            .groupBy { it.categoryId }
            .map { (catId, list) -> catId to list.sumOf { it.amountMinor } }
            .sortedByDescending { it.second }
            .take(5)
    }
    val monthlyCommitments = remember(recurringRules, cur) {
        BalanceAndBudgetEngine.subscriptionCostSummary(recurringRules, cur).first
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary)
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = spacing.md,
            end = spacing.md,
            top = spacing.sm,
            bottom = 124.dp + navBarBottomPadding
        ),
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
                        Text("REPORTS // RECEIPTS // AUDIT", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Text("Recap & Extras", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                    }
                }
                if (activeTab == 2) {
                    IconButton(onClick = { showAddDebt = true }) {
                        Icon(Icons.Outlined.PersonAdd, "Add lent/borrowed", tint = colors.accent)
                    }
                } else if (activeTab == 3) {
                    IconButton(onClick = onRefreshAudit) {
                        Icon(Icons.Outlined.Refresh, "Re-run ledger audit", tint = colors.accent)
                    }
                }
            }
        }

        item {
            WalletSegmentedControl(
                options = listOf(0, 1, 2, 3),
                selected = activeTab,
                labelOf = {
                    when (it) {
                        0 -> "Recap"
                        1 -> "Receipts (${receiptTxs.size})"
                        2 -> "Debts"
                        else -> "Audit (${auditIssues.size})"
                    }
                },
                onSelect = { activeTab = it }
            )
        }

        when (activeTab) {
            // TAB 0: SELECTABLE MONTHLY REPORT
            0 -> {
                item {
                    BentoCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { selectedYearMonthStr = selectedYm.minusMonths(1).toString() }) {
                                Icon(Icons.Outlined.ChevronLeft, "Previous month", tint = colors.textPrimary)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("MONTHLY REPORT", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                                Text(
                                    selectedYm.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.textPrimary
                                )
                            }
                            IconButton(
                                enabled = selectedYm.isBefore(YearMonth.now()),
                                onClick = { selectedYearMonthStr = selectedYm.plusMonths(1).toString() }
                            ) {
                                Icon(Icons.Outlined.ChevronRight, "Next month", tint = colors.textPrimary)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("INCOME", style = WalletTextStyles.dotBadge, color = colors.incomeText)
                                Text("+${MoneyMath.format(monthIncome, cur, moneyConfig)}", style = WalletTextStyles.amountCompact, color = colors.incomeText)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("SPENDING", style = WalletTextStyles.dotBadge, color = colors.expenseText)
                                Text("-${MoneyMath.format(monthSpending, cur, moneyConfig)}", style = WalletTextStyles.amountCompact, color = colors.expenseText)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("NET", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                                Text(
                                    MoneyMath.format(monthNet, cur, moneyConfig, showPlusSign = true),
                                    style = WalletTextStyles.amountCompact,
                                    color = if (monthNet >= 0L) colors.incomeText else colors.expenseText
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${monthTxs.size} $cur entries • Transfer fees counted once in spending",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary
                        )
                    }
                }

                // Top Categories in selected month (split-aware)
                item {
                    BentoCard {
                        WalletSectionHeader(title = "Largest Categories", badge = selectedYm.month.name.take(3))
                        Spacer(Modifier.height(8.dp))
                        if (monthTopCats.isEmpty()) {
                            Text("No expenses logged in this month.", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        } else {
                            monthTopCats.forEach { (catId, amt) ->
                                val name = catId?.let { catsById[it]?.name } ?: "Uncategorised"
                                val share = if (monthSpending > 0L) ((amt * 100L) / monthSpending).toInt() else 0
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("$name ($share%)", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                                    Text(MoneyMath.format(amt, cur, moneyConfig), style = WalletTextStyles.amountCompact, color = colors.textPrimary)
                                }
                            }
                        }
                    }
                }

                // Budget outcomes & recurring commitments
                item {
                    BentoCard {
                        WalletSectionHeader(title = "Budgets & Commitments", badge = cur)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Recurring monthly commitments: ${MoneyMath.format(monthlyCommitments, cur, moneyConfig)}/mo",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary
                        )
                        if (budgets.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            budgets.filter { it.budget.currencyCode.equals(cur, true) }.take(4).forEach { b ->
                                val stateLabel = when (b.state) {
                                    BudgetHealthState.OVERSPENT -> "Overspent"
                                    BudgetHealthState.EXHAUSTED -> "Exhausted"
                                    else -> "${MoneyMath.format(b.remainingMinor, cur, moneyConfig)} left"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(b.budget.name, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                                    Text(
                                        stateLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (b.state == BudgetHealthState.OVERSPENT) colors.expenseText else colors.incomeText
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // TAB 1: LOCAL RECEIPT GALLERY
            1 -> {
                item {
                    BentoCard(containerColor = colors.infoSurface, borderColor = null) {
                        Text("PRIVATE ON-DEVICE STORAGE", style = WalletTextStyles.dotBadge, color = colors.infoText)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Receipt photos stay locally on your device. JSON backups and encrypted Google Drive sync preserve attachment links, not raw image files.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.infoText
                        )
                    }
                }

                if (receiptTxs.isEmpty()) {
                    item {
                        WalletEmptyState(
                            title = "No receipt photos attached",
                            subtitle = "Scan a receipt or attach a photo to any transaction to browse it here.",
                            icon = Icons.Outlined.ReceiptLong,
                            showMascot = prefs.pixelMascotEnabled
                        )
                    }
                } else {
                    items(receiptTxs, key = { "rcpt_${it.id}" }) { tx ->
                        val path = tx.receiptPath.orEmpty()
                        val exists = remember(path) { File(path).exists() }
                        val thumb by produceState<Bitmap?>(initialValue = null, path) {
                            value = withContext(Dispatchers.IO) { decodeSampledBitmap(path, 160, 160) }
                        }
                        BentoCard(onClick = { viewingReceiptTx = tx }) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.bgSecondary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb!!.asImageBitmap(),
                                            contentDescription = "Receipt thumbnail for ${tx.merchant}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (exists) Icons.Outlined.Image else Icons.Outlined.BrokenImage,
                                            contentDescription = null,
                                            tint = if (exists) colors.textSecondary else colors.expenseText
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        tx.merchant.ifBlank { "Receipt" },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        MoneyMath.format(tx.amountMinor, tx.currencyCode, moneyConfig),
                                        style = WalletTextStyles.amountCompact,
                                        color = colors.textSecondary
                                    )
                                    if (!exists) {
                                        Text(
                                            "File unavailable on this device",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.expenseText
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        attachingForTx = tx
                                        pickReceiptLauncher.launch("image/*")
                                    }
                                ) {
                                    Icon(Icons.Outlined.AttachFile, "Replace receipt", tint = colors.textPrimary)
                                }
                                IconButton(onClick = { onUpdateReceiptPath(tx, null) }) {
                                    Icon(Icons.Outlined.DeleteOutline, "Remove receipt link", tint = colors.expenseText)
                                }
                            }
                        }
                    }
                }
            }

            // TAB 2: STREAKS, DEBTS, REIMBURSEMENTS & TEMPLATES
            2 -> {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        BentoCard(containerColor = colors.incomeSurface, borderColor = null, modifier = Modifier.weight(1f)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("NO-SPEND STREAK", style = WalletTextStyles.dotBadge, color = colors.incomeText)
                                if (prefs.pixelMascotEnabled && noSpendStreak >= 3) {
                                    PixelWalletMascot(modifier = Modifier.size(28.dp), celebrating = true)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text("$noSpendStreak day${if (noSpendStreak == 1) "" else "s"}", style = WalletTextStyles.mainBalance, color = colors.incomeText)
                            Text("Consecutive zero-spend days", style = MaterialTheme.typography.bodySmall, color = colors.incomeText.copy(alpha = 0.8f))
                        }
                        BentoCard(containerColor = colors.card, modifier = Modifier.weight(1f)) {
                            Text("MILESTONE", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                            Spacer(Modifier.height(4.dp))
                            Text("${transactions.size}", style = WalletTextStyles.mainBalance, color = colors.textPrimary)
                            Text("Logged entries", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        }
                    }
                }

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

            // TAB 3: NON-DESTRUCTIVE LEDGER HEALTH AUDIT
            3 -> {
                item {
                    BentoCard(containerColor = if (auditIssues.isEmpty()) colors.incomeSurface else colors.highlightSurface, borderColor = null) {
                        val fg = if (auditIssues.isEmpty()) colors.incomeText else colors.highlightText
                        Text(
                            if (auditIssues.isEmpty()) "LEDGER HEALTHY" else "${auditIssues.size} RECORDS NEED REVIEW",
                            style = WalletTextStyles.dotBadge,
                            color = fg
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (auditIssues.isEmpty()) {
                                "All transfers, account references, category links, and split allocations passed integrity verification."
                            } else {
                                "Audit inspects existing records without modifying them automatically. Review proposed repairs below before confirming."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = fg
                        )
                    }
                }
                items(auditIssues, key = { it.id }) { issue ->
                    val tx = transactions.firstOrNull { it.id == issue.transactionId }
                    BentoCard {
                        DotMatrixBadge(issue.type.name.replace('_', ' '))
                        Spacer(Modifier.height(6.dp))
                        Text(issue.summary, style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                        Spacer(Modifier.height(2.dp))
                        Text(issue.detail, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        Spacer(Modifier.height(2.dp))
                        Text("Proposed repair: ${issue.proposedRepair}", style = MaterialTheme.typography.bodySmall, color = colors.infoText)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (issue.type == AuditIssueType.BROKEN_CATEGORY_LINK) {
                                AssistChip(
                                    onClick = { onRepairBrokenCategory(issue.transactionId) },
                                    label = { Text("Confirm: Clear broken category") }
                                )
                            }
                            if (tx != null) {
                                AssistChip(
                                    onClick = { onEditTransaction(tx) },
                                    label = { Text("Open in Editor") }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Full-resolution downsampled receipt viewer dialog
    viewingReceiptTx?.let { tx ->
        val path = tx.receiptPath.orEmpty()
        val fullBmp by produceState<Bitmap?>(initialValue = null, path) {
            value = withContext(Dispatchers.IO) { decodeSampledBitmap(path, 1080, 1440) }
        }
        AlertDialog(
            onDismissRequest = { viewingReceiptTx = null },
            containerColor = colors.card,
            title = { Text(tx.merchant.ifBlank { "Receipt Preview" }, color = colors.textPrimary) },
            text = {
                if (fullBmp != null) {
                    Image(
                        bitmap = fullBmp!!.asImageBitmap(),
                        contentDescription = "Receipt photo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                } else {
                    Text(
                        "This receipt image file is unavailable on this device. You can attach a new photo or remove the stale link.",
                        color = colors.expenseText
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewingReceiptTx = null; onEditTransaction(tx) }) {
                    Text("Open Transaction", color = if (colors.isDark) colors.accent else colors.textPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewingReceiptTx = null }) {
                    Text("Close", color = colors.textSecondary)
                }
            }
        )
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

private fun decodeSampledBitmap(path: String, reqWidth: Int, reqHeight: Int): Bitmap? {
    val file = File(path)
    if (!file.exists() || !file.canRead()) return null
    return runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        var inSampleSize = 1
        if (opts.outHeight > reqHeight || opts.outWidth > reqWidth) {
            val halfH = opts.outHeight / 2
            val halfW = opts.outWidth / 2
            while ((halfH / inSampleSize) >= reqHeight && (halfW / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        val decodeOpts = BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
        BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
    }.getOrNull()
}
