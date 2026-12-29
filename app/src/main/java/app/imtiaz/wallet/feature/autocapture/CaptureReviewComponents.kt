package app.imtiaz.wallet.feature.autocapture

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.CapturedNotificationEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.CaptureStatus
import app.imtiaz.wallet.core.model.MoneyFormatConfig
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.domain.PendingCapturePromptState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * In-app confirmation bottom sheet shown after unlock when Auto Capture notifications were
 * ignored or dismissed and remain awaiting review.
 *
 * Shows one capture at a time (oldest first) with Approve, Edit, Reject, and session-only Later.
 */
@Composable
fun PendingCapturePromptSheet(
    promptState: PendingCapturePromptState,
    canDirectApprove: Boolean,
    blockedReason: String?,
    suggestedAccountName: String?,
    suggestedCategoryName: String?,
    sourceAppName: String,
    use24HourTime: Boolean,
    moneyConfig: MoneyFormatConfig,
    onApprove: () -> Unit,
    onEdit: () -> Unit,
    onReject: () -> Unit,
    onLater: () -> Unit
) {
    val colors = WalletTheme.colors
    val item = promptState.current
    val dateTimeText = remember(item.timestampEpochMs, use24HourTime) {
        val pattern = if (use24HourTime) "d MMM yyyy • HH:mm" else "d MMM yyyy • h:mm a"
        Instant.ofEpochMilli(item.timestampEpochMs)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
    }

    val statusBg = when (item.status) {
        CaptureStatus.DUPLICATE, CaptureStatus.NEEDS_CLARIFICATION -> colors.highlightSurface
        else -> colors.infoSurface
    }
    val statusFg = when (item.status) {
        CaptureStatus.DUPLICATE, CaptureStatus.NEEDS_CLARIFICATION -> colors.highlightText
        else -> colors.infoText
    }
    val reviewReasonText = when {
        !blockedReason.isNullOrBlank() -> blockedReason
        item.status == CaptureStatus.DUPLICATE || item.status == CaptureStatus.NEEDS_CLARIFICATION ->
            item.reason.ifBlank { "Please verify before adding to your ledger." }
        else -> null
    }

    ModalBottomSheet(
        onDismissRequest = onLater,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    DotMatrixBadge(
                        text = item.status.label.uppercase(),
                        containerColor = statusBg,
                        contentColor = statusFg
                    )
                    if (promptState.totalWaiting > 1) {
                        DotMatrixBadge(
                            text = "${promptState.position} OF ${promptState.totalWaiting}",
                            containerColor = colors.elevated,
                            contentColor = colors.textPrimary
                        )
                    }
                }
                Text(
                    text = sourceAppName,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Confirm Captured Transaction",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
                Text(
                    text = dateTimeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }

            // Summary Bento Panel
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.bgSecondary)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = item.merchant.ifBlank { "Captured payment" },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.parsedType.name.lowercase().replaceFirstChar { it.uppercase() } +
                                (item.maskedCard?.let { " • Card •••• $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary
                        )
                    }
                    Text(
                        text = MoneyMath.format(item.amountMinor, item.currencyCode, moneyConfig.copy(hideAmounts = false)),
                        style = WalletTextStyles.amountLarge,
                        color = if (item.parsedType == TransactionType.INCOME) colors.incomeText else colors.expenseText
                    )
                }

                HorizontalDivider(color = colors.border.copy(alpha = 0.5f))

                PromptDetailRow(label = "Account", value = suggestedAccountName ?: "Needs selection")
                if (item.parsedType != TransactionType.TRANSFER) {
                    PromptDetailRow(label = "Category", value = suggestedCategoryName ?: "Uncategorised")
                }
                PromptDetailRow(label = "Source", value = sourceAppName)
            }

            if (!reviewReasonText.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.highlightSurface)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = colors.highlightText,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = reviewReasonText,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.highlightText
                    )
                }
            }

            // Primary Approve + Edit row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WalletActionButton(
                    text = "Approve",
                    icon = Icons.Outlined.Check,
                    onClick = if (canDirectApprove) onApprove else onEdit,
                    modifier = Modifier.weight(1f)
                )
                WalletActionButton(
                    text = "Edit",
                    icon = Icons.Outlined.Edit,
                    containerColor = colors.elevated,
                    contentColor = colors.textPrimary,
                    onClick = onEdit,
                    modifier = Modifier.weight(0.85f)
                )
            }

            // Secondary Reject + Later row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WalletActionButton(
                    text = "Reject",
                    icon = Icons.Outlined.Close,
                    containerColor = colors.expenseSurface,
                    contentColor = colors.expenseText,
                    onClick = onReject,
                    modifier = Modifier.weight(1f)
                )
                WalletActionButton(
                    text = "Later",
                    icon = Icons.Outlined.Schedule,
                    containerColor = colors.bgSecondary,
                    contentColor = colors.textSecondary,
                    onClick = onLater,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PromptDetailRow(label: String, value: String) {
    val colors = WalletTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Shared Edit & Approve sheet reused by:
 * 1. Actionable notification Edit / unsafe-Approve deep link (`wallet://open/capture/{id}`)
 * 2. In-app pending capture confirmation pop-up
 * 3. More -> Auto Capture inbox
 */
@Composable
fun EditApproveCaptureSheet(
    item: CapturedNotificationEntity,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    onConfirm: (
        accountId: Long?,
        categoryId: Long?,
        merchant: String,
        amountMinor: Long,
        type: TransactionType,
        targetAccountId: Long?,
        targetAmountMinor: Long?,
        transferFeeMinor: Long
    ) -> Unit,
    onReject: (() -> Unit)? = null,
    onLinkExisting: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var merchant by remember(item.id) { mutableStateOf(item.merchant) }
    var amountInput by remember(item.id) {
        mutableStateOf(MoneyMath.minorToBigDecimal(item.amountMinor, item.currencyCode).stripTrailingZeros().toPlainString())
    }
    var type by remember(item.id) {
        mutableStateOf(item.parsedType.takeIf { it != TransactionType.ADJUSTMENT } ?: TransactionType.EXPENSE)
    }
    var accountId by remember(item.id) {
        mutableStateOf(
            item.targetAccountId
                ?: accounts.firstOrNull { it.currencyCode.equals(item.currencyCode, true) }?.id
                ?: accounts.firstOrNull()?.id
        )
    }
    var targetAccountId by remember(item.id) { mutableStateOf(accounts.firstOrNull { it.id != accountId }?.id) }
    var targetAmountInput by remember(item.id) { mutableStateOf("") }
    var transferFeeInput by remember(item.id) { mutableStateOf("") }
    var categoryId by remember(item.id) { mutableStateOf(item.suggestedCategoryId) }
    var errorMsg by remember(item.id) { mutableStateOf<String?>(null) }
    var showAccSheet by remember { mutableStateOf(false) }
    var showTargetAccSheet by remember { mutableStateOf(false) }
    var showCatSheet by remember { mutableStateOf(false) }

    val sourceAcc = accounts.firstOrNull { it.id == accountId }
    val targetAcc = accounts.firstOrNull { it.id == targetAccountId }
    val isCrossCurrency = type == TransactionType.TRANSFER &&
        sourceAcc != null && targetAcc != null &&
        !sourceAcc.currencyCode.equals(targetAcc.currencyCode, ignoreCase = true)

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.card) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Resolve & Approve Capture", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            if (item.reason.isNotBlank() && item.status in setOf(CaptureStatus.DUPLICATE, CaptureStatus.NEEDS_CLARIFICATION)) {
                Text(item.reason, style = MaterialTheme.typography.bodySmall, color = colors.highlightText)
            }
            WalletSegmentedControl(
                options = listOf(TransactionType.EXPENSE, TransactionType.INCOME, TransactionType.TRANSFER),
                selected = type,
                labelOf = {
                    when (it) {
                        TransactionType.EXPENSE -> "Expense"
                        TransactionType.INCOME -> "Income"
                        TransactionType.TRANSFER -> "Transfer"
                        else -> "Other"
                    }
                },
                onSelect = { type = it; errorMsg = null }
            )
            OutlinedTextField(
                value = merchant,
                onValueChange = { merchant = it },
                label = { Text("Merchant / Label") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = amountInput,
                onValueChange = { amountInput = it; errorMsg = null },
                label = { Text("Amount (${item.currencyCode})") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            WalletPickerField(
                label = if (type == TransactionType.TRANSFER) "From Account" else "Account",
                value = sourceAcc?.let { "${it.name} (${it.currencyCode})" } ?: "Select",
                onClick = { showAccSheet = true }
            )
            if (type == TransactionType.TRANSFER) {
                WalletPickerField(
                    label = "To Account",
                    value = targetAcc?.let { "${it.name} (${it.currencyCode})" } ?: "Select destination",
                    onClick = { showTargetAccSheet = true }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (isCrossCurrency) {
                        OutlinedTextField(
                            value = targetAmountInput,
                            onValueChange = { targetAmountInput = it; errorMsg = null },
                            label = { Text("Credited (${targetAcc?.currencyCode})") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = transferFeeInput,
                        onValueChange = { transferFeeInput = it; errorMsg = null },
                        label = { Text("Fee (${item.currencyCode})") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                WalletPickerField(
                    label = "Category",
                    value = categories.firstOrNull { it.id == categoryId }?.name ?: "Uncategorised",
                    onClick = { showCatSheet = true }
                )
            }
            if (errorMsg != null) {
                Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = colors.expenseText)
            }
            WalletActionButton(
                text = if (type == TransactionType.TRANSFER) "Approve Transfer" else "Approve & Add Transaction",
                onClick = {
                    val amt = MoneyMath.parseToMinorUnits(amountInput, item.currencyCode)
                    if (amt == null || amt <= 0L) {
                        errorMsg = "Enter a valid positive amount."
                        return@WalletActionButton
                    }
                    if (sourceAcc == null) {
                        errorMsg = "Select a source account."
                        return@WalletActionButton
                    }
                    if (!sourceAcc.currencyCode.equals(item.currencyCode, true)) {
                        errorMsg = "Selected account (${sourceAcc.currencyCode}) does not match notification currency (${item.currencyCode})."
                        return@WalletActionButton
                    }
                    if (type == TransactionType.TRANSFER) {
                        if (targetAcc == null || targetAcc.id == sourceAcc.id) {
                            errorMsg = "Choose a distinct destination account."
                            return@WalletActionButton
                        }
                        val credited = if (isCrossCurrency) {
                            MoneyMath.parseToMinorUnits(targetAmountInput, targetAcc.currencyCode)
                                ?: run {
                                    errorMsg = "Enter credited amount in ${targetAcc.currencyCode}."
                                    return@WalletActionButton
                                }
                        } else amt
                        val fee = transferFeeInput.takeIf { it.isNotBlank() }?.let {
                            MoneyMath.parseToMinorUnits(it, item.currencyCode)
                        } ?: 0L
                        onConfirm(sourceAcc.id, null, merchant.trim(), amt, type, targetAcc.id, credited, fee)
                    } else {
                        onConfirm(sourceAcc.id, categoryId, merchant.trim(), amt, type, null, null, 0L)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            if (onReject != null) {
                WalletActionButton(
                    text = "Reject Capture",
                    containerColor = colors.expenseSurface,
                    contentColor = colors.expenseText,
                    onClick = onReject,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            TextButton(onClick = onLinkExisting, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Or link to an existing transaction / transfer", color = colors.infoText)
            }
        }
    }

    if (showAccSheet) {
        WalletOptionSheet(
            title = if (type == TransactionType.TRANSFER) "From Account" else "Account",
            items = accounts,
            selected = sourceAcc,
            labelOf = { "${it.name} (${it.currencyCode})" },
            onSelect = { accountId = it.id; errorMsg = null },
            onDismiss = { showAccSheet = false }
        )
    }
    if (showTargetAccSheet) {
        WalletOptionSheet(
            title = "Destination Account",
            items = accounts.filter { it.id != accountId },
            selected = targetAcc,
            labelOf = { "${it.name} (${it.currencyCode})" },
            onSelect = { targetAccountId = it.id; errorMsg = null },
            onDismiss = { showTargetAccSheet = false }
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

@Composable
fun LinkCaptureToExistingSheet(
    recentTransactions: List<TransactionEntity>,
    moneyConfig: MoneyFormatConfig,
    onSelectTransaction: (TransactionEntity) -> Unit,
    onDismiss: () -> Unit
) {
    WalletOptionSheet(
        title = "Link to Existing Transaction",
        items = recentTransactions.take(25),
        selected = null,
        labelOf = { "${it.merchant.ifBlank { "Transaction" }} • ${MoneyMath.format(it.amountMinor, it.currencyCode, moneyConfig)}" },
        subtitleOf = {
            Instant.ofEpochMilli(it.timestampEpochMs).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", Locale.ENGLISH))
        },
        onSelect = onSelectTransaction,
        onDismiss = onDismiss
    )
}
