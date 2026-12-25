package app.imtiaz.wallet.feature.autocapture

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.imtiaz.wallet.BuildConfig
import app.imtiaz.wallet.domain.BankPackageRegistry
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.*
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.CaptureMode
import app.imtiaz.wallet.core.model.CaptureStatus
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.data.repository.CaptureRepository
import app.imtiaz.wallet.domain.CategorisationEngine
import app.imtiaz.wallet.domain.NotificationParserEngine
import app.imtiaz.wallet.service.WalletNotificationListenerService
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class InstalledAppEntry(
    val packageName: String,
    val label: String,
    val isKnownBank: Boolean,
    val isInstalled: Boolean = true
)

@Composable
fun AutoCaptureScreen(
    bankApps: List<BankAppConfigEntity>,
    capturedItems: List<CapturedNotificationEntity>,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    rules: List<CategorisationRuleEntity>,
    recentTransactions: List<TransactionEntity>,
    prefs: UserPreferences,
    onBack: () -> Unit,
    onUpsertBankApp: (BankAppConfigEntity) -> Unit,
    onRemoveBankApp: (BankAppConfigEntity) -> Unit,
    onApprove: (
        captureId: Long,
        accountId: Long?,
        categoryId: Long?,
        merchant: String?,
        amountMinor: Long?,
        type: TransactionType?,
        targetAccountId: Long?,
        targetAmountMinor: Long?,
        transferFeeMinor: Long
    ) -> Unit,
    onBulkApprove: (List<Long>) -> Unit,
    onReject: (Long) -> Unit,
    onUndoAutoAdded: (Long) -> Unit,
    onCreateRuleFromCapture: (CapturedNotificationEntity, Long) -> Unit,
    onLinkToExisting: (Long, Long) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = prefs.moneyFormatConfig()

    val isListenerConnected by WalletNotificationListenerService.isConnected.collectAsState()
    val lastDiagnostic by WalletNotificationListenerService.lastDiagnostic.collectAsState()
    var permissionGranted by remember { mutableStateOf(WalletNotificationListenerService.isPermissionGranted(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = WalletNotificationListenerService.isPermissionGranted(context)
                permissionGranted = granted
                if (granted && !WalletNotificationListenerService.isConnected.value) {
                    WalletNotificationListenerService.requestRebindSafe(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var activeTab by remember { mutableStateOf(0) } // 0 = Inbox, 1 = Bank Apps, 2 = Parser Lab
    var inboxFilter by remember { mutableStateOf<CaptureStatus?>(null) }
    var showAppPickerSheet by remember { mutableStateOf(false) }
    var editingAppConfig by remember { mutableStateOf<BankAppConfigEntity?>(null) }
    var editingCapture by remember { mutableStateOf<CapturedNotificationEntity?>(null) }
    var linkingCapture by remember { mutableStateOf<CapturedNotificationEntity?>(null) }
    var ruleCapture by remember { mutableStateOf<CapturedNotificationEntity?>(null) }

    val accountsById = remember(accounts) { accounts.associateBy { it.id } }
    val categoriesById = remember(categories) { categories.associateBy { it.id } }
    // Keep NEEDS_CLARIFICATION and DUPLICATE strictly separate from eligible PENDING items
    val reviewQueueItems = remember(capturedItems) {
        capturedItems.filter {
            it.status in listOf(CaptureStatus.PENDING, CaptureStatus.NEEDS_CLARIFICATION, CaptureStatus.DUPLICATE)
        }
    }
    val eligibilityById = remember(reviewQueueItems, accountsById) {
        reviewQueueItems.associate { item ->
            item.id to CaptureRepository.evaluateBulkApproveEligibility(item, accountsById)
        }
    }
    val eligibleForBulkApprove = remember(reviewQueueItems, eligibilityById) {
        reviewQueueItems.filter { eligibilityById[it.id]?.eligible == true }
    }
    val excludedFromBulkApprove = remember(reviewQueueItems, eligibilityById) {
        reviewQueueItems.filter { eligibilityById[it.id]?.eligible == false }
    }

    // Discover ONLY apps actually installed on this device via permitted Android PackageManager API
    val installedApps = remember {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
        val map = linkedMapOf<String, InstalledAppEntry>()

        // 1. Add all installed launcher apps first (using exact real package names!)
        resolved.forEach { info ->
            val pkg = info.activityInfo.packageName
            if (pkg != context.packageName) {
                val label = info.loadLabel(pm)?.toString().orEmpty().ifBlank { BankPackageRegistry.primaryLabel(pkg) ?: pkg }
                map[pkg] = InstalledAppEntry(
                    packageName = pkg,
                    label = label,
                    isKnownBank = BankPackageRegistry.isKnownBankPackage(pkg),
                    isInstalled = true
                )
            }
        }

        // 2. Also probe verified known bank/wallet packages directly (covers installed wallet apps without standard launcher flags)
        BankPackageRegistry.KNOWN_BANK_LABELS.forEach { (pkg, fallbackLabel) ->
            if (pkg !in map) {
                val appInfo = runCatching {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }.getOrNull()
                if (appInfo != null) {
                    val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                        .getOrNull()?.takeIf { it.isNotBlank() } ?: fallbackLabel
                    map[pkg] = InstalledAppEntry(
                        packageName = pkg,
                        label = label,
                        isKnownBank = true,
                        isInstalled = true
                    )
                }
            }
        }

        map.values.sortedWith(
            compareByDescending<InstalledAppEntry> { it.isKnownBank }
                .thenBy { it.label.lowercase() }
        )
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
                        Text("LOCAL LISTENER // ZERO CLOUD", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                        Text("Auto Capture", style = MaterialTheme.typography.headlineMedium, color = colors.textPrimary)
                    }
                }
                IconButton(onClick = { permissionGranted = WalletNotificationListenerService.isPermissionGranted(context) }) {
                    Icon(Icons.Outlined.Refresh, "Refresh status", tint = colors.textPrimary)
                }
            }
        }

        // Permission & Status Card
        item {
            if (!BuildConfig.AUTO_CAPTURE_ENABLED) {
                BentoCard(containerColor = colors.infoSurface, borderColor = null) {
                    DotMatrixBadge(
                        text = "STANDARD EDITION",
                        containerColor = colors.infoText.copy(alpha = 0.16f),
                        contentColor = colors.infoText
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "You are using the Standard edition, which omits Android Notification Access so it installs smoothly without Google Play Protect fraud blocks. You can still test bank messages in Parser Lab below, or install the Auto Capture edition from GitHub Releases anytime — your data stays intact.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.infoText
                    )
                }
            } else {
                val statusBg = if (permissionGranted) colors.incomeSurface else colors.highlightSurface
                val statusFg = if (permissionGranted) colors.incomeText else colors.highlightText
                BentoCard(containerColor = statusBg, borderColor = null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DotMatrixBadge(
                            text = when {
                                permissionGranted && isListenerConnected -> "LISTENER CONNECTED"
                                permissionGranted -> "ACCESS GRANTED"
                                else -> "ACCESS REQUIRED"
                            },
                            containerColor = statusFg.copy(alpha = 0.16f),
                            contentColor = statusFg
                        )
                        Text("${bankApps.count { it.isEnabled }} apps active", style = MaterialTheme.typography.labelMedium, color = statusFg)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (permissionGranted) {
                            "Wallet only inspects notifications from your approved apps, processes everything locally, and immediately drops OTP & login codes without saving."
                        } else {
                            "Grant Android Notification Access so Wallet can locally detect payments from LHV, Swedbank, SEB, Revolut, Wise, or Google Wallet. No SMS, accessibility, or bank logins are ever used."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = statusFg
                    )
                    lastDiagnostic?.let { diag ->
                        Spacer(Modifier.height(6.dp))
                        val diagTime = Instant.ofEpochMilli(diag.timestampMs)
                            .atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("HH:mm"))
                        Text(
                            text = "Last signal ($diagTime • ${BankPackageRegistry.primaryLabel(diag.packageName) ?: diag.packageName}): ${diag.outcomeLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = statusFg.copy(alpha = 0.88f)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WalletActionButton(
                            text = if (permissionGranted) "Android Settings" else "Enable Notification Access",
                            icon = Icons.Outlined.Settings,
                            containerColor = statusFg,
                            contentColor = statusBg,
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (permissionGranted && !isListenerConnected) {
                            WalletActionButton(
                                text = "Reconnect",
                                containerColor = statusFg.copy(alpha = 0.18f),
                                contentColor = statusFg,
                                onClick = { WalletNotificationListenerService.requestRebindSafe(context) },
                                modifier = Modifier.weight(0.65f)
                            )
                        } else if (capturedItems.isNotEmpty()) {
                            WalletActionButton(
                                text = "Clear Log",
                                containerColor = statusFg.copy(alpha = 0.15f),
                                contentColor = statusFg,
                                onClick = onClearHistory,
                                modifier = Modifier.weight(0.6f)
                            )
                        }
                    }
                }
            }
        }

        // Sub-tabs
        item {
            WalletSegmentedControl(
                options = listOf(0, 1, 2),
                selected = activeTab,
                labelOf = {
                    when (it) {
                        0 -> "Inbox (${reviewQueueItems.size})"
                        1 -> "Apps (${bankApps.size})"
                        else -> "Parser Lab"
                    }
                },
                onSelect = { activeTab = it }
            )
        }

        when (activeTab) {
            0 -> {
                // Inbox filter chips + Bulk approve
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(selected = inboxFilter == null, onClick = { inboxFilter = null }, label = { Text("All (${capturedItems.size})") })
                        }
                        listOf(
                            CaptureStatus.PENDING,
                            CaptureStatus.AUTO_ADDED,
                            CaptureStatus.DUPLICATE,
                            CaptureStatus.NEEDS_CLARIFICATION,
                            CaptureStatus.IGNORED
                        ).forEach { st ->
                            val count = capturedItems.count { it.status == st }
                            item {
                                FilterChip(
                                    selected = inboxFilter == st,
                                    onClick = { inboxFilter = st },
                                    label = { Text("${st.label} ($count)") }
                                )
                            }
                        }
                    }
                }

                if (eligibleForBulkApprove.isNotEmpty() || excludedFromBulkApprove.isNotEmpty()) {
                    item {
                        BentoCard(containerColor = colors.card) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${eligibleForBulkApprove.size} eligible • ${excludedFromBulkApprove.size} need manual review",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.textPrimary
                                )
                            }
                            if (excludedFromBulkApprove.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                val reasonsSummary = excludedFromBulkApprove
                                    .mapNotNull { eligibilityById[it.id]?.reason }
                                    .distinct()
                                    .take(2)
                                    .joinToString(" • ")
                                Text(
                                    text = "Excluded from Approve All: $reasonsSummary",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.highlightText
                                )
                            }
                            if (eligibleForBulkApprove.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                WalletActionButton(
                                    text = "Approve All ${eligibleForBulkApprove.size} Eligible",
                                    icon = Icons.Outlined.DoneAll,
                                    onClick = { onBulkApprove(eligibleForBulkApprove.map { it.id }) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                val visible = if (inboxFilter == null) capturedItems else capturedItems.filter { it.status == inboxFilter }
                if (visible.isEmpty()) {
                    item {
                        WalletEmptyState(
                            title = "Review inbox is clear",
                            subtitle = "Enable a banking app in the Apps tab or try the Parser Lab to preview message extraction.",
                            icon = Icons.Outlined.Inbox,
                            showMascot = prefs.pixelMascotEnabled
                        )
                    }
                } else {
                    items(visible, key = { "cap_${it.id}" }) { item ->
                        val eligibility = eligibilityById[item.id]
                        CaptureInboxCard(
                            item = item,
                            accountName = item.targetAccountId?.let { accountsById[it]?.name } ?: "Unassigned",
                            categoryName = item.suggestedCategoryId?.let { categoriesById[it]?.name } ?: "Uncategorised",
                            moneyConfig = moneyConfig,
                            canQuickApprove = eligibility?.eligible == true,
                            blockedReason = eligibility?.takeIf { !it.eligible }?.reason,
                            onApprove = {
                                onApprove(item.id, item.targetAccountId, item.suggestedCategoryId, item.merchant, item.amountMinor, item.parsedType, null, null, 0L)
                            },
                            onEditAndApprove = { editingCapture = item },
                            onReject = { onReject(item.id) },
                            onUndoAuto = { onUndoAutoAdded(item.id) },
                            onCreateRule = { ruleCapture = item },
                            onLinkExisting = { linkingCapture = item }
                        )
                    }
                }
            }

            1 -> {
                item {
                    WalletActionButton(
                        text = "Add Trusted Banking App",
                        icon = Icons.Outlined.Add,
                        onClick = { showAppPickerSheet = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (bankApps.isEmpty()) {
                    item {
                        WalletEmptyState(
                            title = "No trusted apps selected",
                            subtitle = "Select LHV, Swedbank, SEB, Revolut, Wise, Google Wallet, or any installed banking app.",
                            icon = Icons.Outlined.Apps
                        )
                    }
                } else {
                    items(bankApps, key = { it.packageName }) { cfg ->
                        val accName = cfg.linkedAccountId?.let { accountsById[it]?.name } ?: "Default account"
                        val lastCap = cfg.lastCaptureEpochMs?.let {
                            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("d MMM HH:mm"))
                        } ?: "Never"
                        BentoCard(onClick = { editingAppConfig = cfg }) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cfg.displayName, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
                                    Text(cfg.packageName, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "Account: $accName • Exp: ${cfg.expenseCaptureMode.label} • Inc: ${cfg.incomeCaptureMode.label}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary
                                    )
                                    Text(
                                        "Last capture: $lastCap (${cfg.totalCapturedCount} total)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.infoText
                                    )
                                    val companionNote = when {
                                        cfg.packageName == BankPackageRegistry.GOOGLE_WALLET_PACKAGE ->
                                            "Covers Google Wallet + Google Pay tap-to-pay alerts"
                                        BankPackageRegistry.equivalentPackages(cfg.packageName).size > 1 ->
                                            "Matches all official ${cfg.displayName} package variants"
                                        else -> null
                                    }
                                    if (companionNote != null) {
                                        Text(
                                            companionNote,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.textSecondary
                                        )
                                    }
                                }
                                Switch(
                                    checked = cfg.isEnabled,
                                    onCheckedChange = { onUpsertBankApp(cfg.copy(isEnabled = it)) }
                                )
                            }
                        }
                    }
                }
            }

            2 -> {
                item {
                    NotificationParserLabCard(
                        categories = categories,
                        rules = rules,
                        moneyConfig = moneyConfig
                    )
                }
            }
        }
    }

    if (showAppPickerSheet) {
        WalletOptionSheet(
            title = "Select Banking / Payment App",
            items = installedApps,
            selected = null,
            labelOf = { it.label },
            subtitleOf = { it.packageName },
            onSelect = { app ->
                val defaultAcc = accounts.firstOrNull()?.id
                val existing = bankApps.firstOrNull { it.packageName == app.packageName }
                editingAppConfig = existing ?: BankAppConfigEntity(
                    packageName = app.packageName,
                    displayName = app.label,
                    isEnabled = true,
                    linkedAccountId = defaultAcc,
                    expenseCaptureMode = CaptureMode.REVIEW,
                    incomeCaptureMode = CaptureMode.REVIEW
                )
            },
            onDismiss = { showAppPickerSheet = false }
        )
    }

    editingAppConfig?.let { cfg ->
        BankAppConfigSheet(
            config = cfg,
            accounts = accounts,
            onSave = {
                onUpsertBankApp(it)
                editingAppConfig = null
            },
            onRemove = {
                onRemoveBankApp(cfg)
                editingAppConfig = null
            },
            onDismiss = { editingAppConfig = null }
        )
    }

    editingCapture?.let { cap ->
        EditApproveCaptureSheet(
            item = cap,
            accounts = accounts,
            categories = categories,
            onConfirm = { accId, catId, merch, amt, type, targetAccId, targetAmt, feeMinor ->
                onApprove(cap.id, accId, catId, merch, amt, type, targetAccId, targetAmt, feeMinor)
                editingCapture = null
            },
            onLinkExisting = {
                editingCapture = null
                linkingCapture = cap
            },
            onDismiss = { editingCapture = null }
        )
    }

    linkingCapture?.let { cap ->
        WalletOptionSheet(
            title = "Link to Existing Transaction",
            items = recentTransactions.take(25),
            selected = null,
            labelOf = { "${it.merchant.ifBlank { "Transaction" }} • ${MoneyMath.format(it.amountMinor, it.currencyCode, moneyConfig)}" },
            subtitleOf = {
                Instant.ofEpochMilli(it.timestampEpochMs).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("d MMM yyyy HH:mm"))
            },
            onSelect = { tx ->
                onLinkToExisting(cap.id, tx.id)
                linkingCapture = null
            },
            onDismiss = { linkingCapture = null }
        )
    }

    ruleCapture?.let { cap ->
        WalletOptionSheet(
            title = "Create Rule for '${cap.merchant}'",
            items = categories.filter { it.type == (if (cap.parsedType == TransactionType.INCOME) TransactionType.INCOME else TransactionType.EXPENSE) },
            selected = categories.firstOrNull { it.id == cap.suggestedCategoryId },
            labelOf = { it.name },
            leadingOf = { CategoryIconBadge(it.iconKey, it.colorHex, containerSize = 30.dp, iconSize = 16.dp) },
            onSelect = { cat ->
                onCreateRuleFromCapture(cap, cat.id)
                ruleCapture = null
            },
            onDismiss = { ruleCapture = null }
        )
    }
}

@Composable
private fun CaptureInboxCard(
    item: CapturedNotificationEntity,
    accountName: String,
    categoryName: String,
    moneyConfig: app.imtiaz.wallet.core.model.MoneyFormatConfig,
    canQuickApprove: Boolean,
    blockedReason: String?,
    onApprove: () -> Unit,
    onEditAndApprove: () -> Unit,
    onReject: () -> Unit,
    onUndoAuto: () -> Unit,
    onCreateRule: () -> Unit,
    onLinkExisting: () -> Unit
) {
    val colors = WalletTheme.colors
    val badgeBg = when (item.status) {
        CaptureStatus.AUTO_ADDED, CaptureStatus.APPROVED -> colors.incomeSurface
        CaptureStatus.DUPLICATE, CaptureStatus.NEEDS_CLARIFICATION -> colors.highlightSurface
        CaptureStatus.REJECTED, CaptureStatus.IGNORED -> colors.elevated
        CaptureStatus.PENDING -> colors.infoSurface
    }
    val badgeFg = when (item.status) {
        CaptureStatus.AUTO_ADDED, CaptureStatus.APPROVED -> colors.incomeText
        CaptureStatus.DUPLICATE, CaptureStatus.NEEDS_CLARIFICATION -> colors.highlightText
        CaptureStatus.REJECTED, CaptureStatus.IGNORED -> colors.textSecondary
        CaptureStatus.PENDING -> colors.infoText
    }

    BentoCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                DotMatrixBadge(item.status.label, containerColor = badgeBg, contentColor = badgeFg)
                DotMatrixBadge("${item.confidenceScore}% CONF")
            }
            Text(
                text = MoneyMath.format(item.amountMinor, item.currencyCode, moneyConfig),
                style = WalletTextStyles.amountMedium,
                color = if (item.parsedType == TransactionType.INCOME) colors.incomeText else colors.expenseText
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(item.merchant.ifBlank { "Unknown merchant" }, style = MaterialTheme.typography.titleMedium, color = colors.textPrimary)
        Text(
            "$categoryName • $accountName${item.maskedCard?.let { " • Card •••• $it" } ?: ""}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )
        if (item.reason.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(item.reason, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary)
        }
        if (!blockedReason.isNullOrBlank() && item.status in listOf(CaptureStatus.PENDING, CaptureStatus.DUPLICATE, CaptureStatus.NEEDS_CLARIFICATION)) {
            Spacer(Modifier.height(4.dp))
            Text(blockedReason, style = MaterialTheme.typography.labelSmall, color = colors.highlightText)
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (item.status in listOf(CaptureStatus.PENDING, CaptureStatus.DUPLICATE, CaptureStatus.NEEDS_CLARIFICATION)) {
                if (canQuickApprove) {
                    AssistChip(onClick = onApprove, label = { Text("Approve") })
                }
                AssistChip(
                    onClick = onEditAndApprove,
                    label = { Text(if (canQuickApprove) "Edit & Approve" else "Resolve & Approve") }
                )
                AssistChip(onClick = onReject, label = { Text("Reject") })
                AssistChip(onClick = onLinkExisting, label = { Text("Link Existing") })
            }
            if (item.status == CaptureStatus.AUTO_ADDED) {
                AssistChip(onClick = onUndoAuto, label = { Text("Undo Auto Entry") })
            }
            if (item.merchant.isNotBlank()) {
                AssistChip(onClick = onCreateRule, label = { Text("Create Rule") })
            }
        }
    }
}

@Composable
private fun NotificationParserLabCard(
    categories: List<CategoryEntity>,
    rules: List<CategorisationRuleEntity>,
    moneyConfig: app.imtiaz.wallet.core.model.MoneyFormatConfig
) {
    val colors = WalletTheme.colors
    var sampleTitle by remember { mutableStateOf("LHV") }
    var sampleText by remember { mutableStateOf("Card payment of EUR 12.50 at Rimi. Remaining balance: 412.80 EUR") }
    var samplePackage by remember { mutableStateOf("ee.lhv.app") }

    val parsed = remember(samplePackage, sampleTitle, sampleText) {
        NotificationParserEngine.parse(samplePackage, sampleTitle, sampleText)
    }
    val suggestedCat = remember(parsed, rules, categories) {
        val id = CategorisationEngine.matchCategoryId(
            merchant = parsed.merchant,
            amountMinor = parsed.amountMinor,
            type = parsed.type,
            sourcePackage = samplePackage,
            rules = rules
        )
        categories.firstOrNull { it.id == id }
    }

    val presets = listOf(
        "LHV EN" to Triple("ee.lhv.app", "LHV", "Card payment of EUR 12.50 at Rimi"),
        "LHV ET (€)" to Triple("ee.lhv.app", "Kaardimakse", "-8,45 € SELVER"),
        "Google Wallet" to Triple("com.google.android.apps.walletnfcrel", "Rimi", "12,50 € • Mastercard •••• 4821"),
        "Swedbank ET" to Triple("ee.swedbank.bank", "Swedbank", "Kaardimakse 8,45 EUR SELVER"),
        "SEB Income" to Triple("com.seb.estonia.mobile.android", "SEB", "Kontole laekus 250,00 EUR Employer"),
        "Revolut" to Triple("com.revolut.revolut", "Revolut", "€4.90 spent at Bolt"),
        "OTP (Drop)" to Triple("ee.lhv.app", "LHV", "Your verification code is 481920. Do not share."),
        "Declined" to Triple("com.revolut.revolut", "Revolut", "Payment of €19.99 at Wolt declined")
    )

    BentoCard {
        Text("PARSER SANDBOX (NO TRANSACTION CREATED)", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(presets) { (label, triple) ->
                AssistChip(
                    onClick = {
                        samplePackage = triple.first
                        sampleTitle = triple.second
                        sampleText = triple.third
                    },
                    label = { Text(label) }
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = sampleTitle,
            onValueChange = { sampleTitle = it },
            label = { Text("Notification title") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = sampleText,
            onValueChange = { sampleText = it },
            label = { Text("Notification text") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.bgSecondary)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                DotMatrixBadge(parsed.decision.name)
                DotMatrixBadge("CONF ${parsed.confidence}%")
            }
            Text("Parser: ${parsed.parserId} • ${parsed.reason}", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
            if (parsed.amountMinor > 0L) {
                Text(
                    "Extracted: ${parsed.type.name} • ${MoneyMath.format(parsed.amountMinor, parsed.currencyCode, moneyConfig)}",
                    style = WalletTextStyles.amountCompact,
                    color = colors.textPrimary
                )
                Text("Merchant: ${parsed.merchant}", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                Text("Suggested category: ${suggestedCat?.name ?: "None"}", style = MaterialTheme.typography.bodyMedium, color = colors.incomeText)
                parsed.maskedCard?.let { Text("Masked card: •••• $it", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary) }
                parsed.reference?.let { Text("Reference: $it", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary) }
            }
        }
    }
}

@Composable
private fun BankAppConfigSheet(
    config: BankAppConfigEntity,
    accounts: List<AccountEntity>,
    onSave: (BankAppConfigEntity) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var linkedAccountId by remember { mutableStateOf(config.linkedAccountId ?: accounts.firstOrNull()?.id) }
    var expenseMode by remember { mutableStateOf(config.expenseCaptureMode) }
    var incomeMode by remember { mutableStateOf(config.incomeCaptureMode) }
    var showAccSheet by remember { mutableStateOf(false) }
    var showExpSheet by remember { mutableStateOf(false) }
    var showIncSheet by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.card) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(config.displayName, style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            Text(config.packageName, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)

            WalletPickerField(
                label = "Linked Wallet Account",
                value = accounts.firstOrNull { it.id == linkedAccountId }?.name ?: "Select account",
                onClick = { showAccSheet = true }
            )
            WalletPickerField(
                label = "Expense Capture Mode",
                value = expenseMode.label,
                onClick = { showExpSheet = true }
            )
            WalletPickerField(
                label = "Income Capture Mode",
                value = incomeMode.label,
                onClick = { showIncSheet = true }
            )

            WalletActionButton(
                text = "Save App Rules",
                onClick = {
                    onSave(
                        config.copy(
                            linkedAccountId = linkedAccountId,
                            expenseCaptureMode = expenseMode,
                            incomeCaptureMode = incomeMode
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            WalletActionButton(
                text = "Remove App",
                containerColor = colors.expenseSurface,
                contentColor = colors.expenseText,
                onClick = onRemove,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (showAccSheet) {
        WalletOptionSheet(
            title = "Linked Account",
            items = accounts,
            selected = accounts.firstOrNull { it.id == linkedAccountId },
            labelOf = { it.name },
            onSelect = { linkedAccountId = it.id },
            onDismiss = { showAccSheet = false }
        )
    }
    if (showExpSheet) {
        WalletOptionSheet(
            title = "Expense Capture Mode",
            items = CaptureMode.entries,
            selected = expenseMode,
            labelOf = { it.label },
            searchable = false,
            onSelect = { expenseMode = it },
            onDismiss = { showExpSheet = false }
        )
    }
    if (showIncSheet) {
        WalletOptionSheet(
            title = "Income Capture Mode",
            items = CaptureMode.entries,
            selected = incomeMode,
            labelOf = { it.label },
            searchable = false,
            onSelect = { incomeMode = it },
            onDismiss = { showIncSheet = false }
        )
    }
}

@Composable
private fun EditApproveCaptureSheet(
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
    onLinkExisting: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var merchant by remember { mutableStateOf(item.merchant) }
    var amountInput by remember { mutableStateOf(MoneyMath.minorToBigDecimal(item.amountMinor, item.currencyCode).stripTrailingZeros().toPlainString()) }
    var type by remember { mutableStateOf(item.parsedType.takeIf { it != TransactionType.ADJUSTMENT } ?: TransactionType.EXPENSE) }
    var accountId by remember { mutableStateOf(item.targetAccountId ?: accounts.firstOrNull { it.currencyCode.equals(item.currencyCode, true) }?.id ?: accounts.firstOrNull()?.id) }
    var targetAccountId by remember { mutableStateOf(accounts.firstOrNull { it.id != accountId }?.id) }
    var targetAmountInput by remember { mutableStateOf("") }
    var transferFeeInput by remember { mutableStateOf("") }
    var categoryId by remember { mutableStateOf(item.suggestedCategoryId) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Resolve & Approve Capture", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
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
            OutlinedTextField(value = merchant, onValueChange = { merchant = it }, label = { Text("Merchant / Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = amountInput, onValueChange = { amountInput = it; errorMsg = null }, label = { Text("Amount (${item.currencyCode})") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
