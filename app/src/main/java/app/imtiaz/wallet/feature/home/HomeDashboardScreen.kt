package app.imtiaz.wallet.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.designsystem.components.*
import app.imtiaz.wallet.core.designsystem.theme.WalletPalette
import app.imtiaz.wallet.core.designsystem.theme.WalletTextStyles
import app.imtiaz.wallet.core.designsystem.theme.WalletTheme
import app.imtiaz.wallet.core.model.*
import app.imtiaz.wallet.core.preferences.UserPreferences
import app.imtiaz.wallet.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class HomeDashboardUiState(
    val prefs: UserPreferences = UserPreferences(),
    val accounts: List<AccountWithBalance> = emptyList(),
    val categoriesById: Map<Long, CategoryEntity> = emptyMap(),
    val recentTransactions: List<TransactionEntity> = emptyList(),
    val todayExpenseMinor: Long = 0L,
    val monthIncomeMinor: Long = 0L,
    val monthExpenseMinor: Long = 0L,
    val monthNetMinor: Long = 0L,
    val remainingBudgetMinor: Long? = null,
    val dailyAllowanceMinor: Long? = null,
    val balanceTrendPoints: List<Long> = emptyList(),
    val insights: List<SpendingInsight> = emptyList(),
    val pendingCapturesCount: Int = 0
)

@Composable
fun HomeDashboardScreen(
    state: HomeDashboardUiState,
    onTogglePrivacy: () -> Unit,
    onOpenInbox: () -> Unit,
    onOpenSettings: () -> Unit,
    onQuickAction: (TransactionType) -> Unit,
    onOpenBudgets: () -> Unit,
    onOpenActivity: () -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit,
    onUpdateDashboardOrder: (List<DashboardSection>) -> Unit,
    onUpdateHiddenSections: (Set<DashboardSection>) -> Unit,
    onUpdateDensity: (DensityMode) -> Unit,
    onSetDefaultAccount: (Long?) -> Unit,
    onTogglePinAccount: (AccountWithBalance) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val spacing = WalletTheme.spacing
    val moneyConfig = state.prefs.moneyFormatConfig(respectPrivacy = true)
    var showCustomiseSheet by remember { mutableStateOf(false) }

    val orderedSections = remember(state.prefs.dashboardSectionOrder, state.prefs.hiddenDashboardSections) {
        state.prefs.dashboardSectionOrder.filter { it !in state.prefs.hiddenDashboardSections }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary),
        contentPadding = PaddingValues(
            start = spacing.md,
            end = spacing.md,
            top = spacing.sm,
            bottom = 112.dp
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        // TOP HEADER
        item(key = "header") {
            HomeTopHeader(
                prefs = state.prefs,
                pendingCapturesCount = state.pendingCapturesCount,
                onTogglePrivacy = onTogglePrivacy,
                onOpenInbox = onOpenInbox,
                onOpenSettings = onOpenSettings,
                onOpenCustomise = { showCustomiseSheet = true }
            )
        }

        orderedSections.forEach { section ->
            when (section) {
                DashboardSection.BALANCE_CARD -> {
                    item(key = "balance_card") {
                        BalanceCardCarousel(
                            state = state,
                            moneyConfig = moneyConfig,
                            onTogglePrivacy = onTogglePrivacy
                        )
                    }
                }
                DashboardSection.QUICK_ACTIONS -> {
                    item(key = "quick_actions") {
                        QuickActionsRow(
                            onExpense = { onQuickAction(TransactionType.EXPENSE) },
                            onIncome = { onQuickAction(TransactionType.INCOME) },
                            onTransfer = { onQuickAction(TransactionType.TRANSFER) },
                            onBudget = onOpenBudgets
                        )
                    }
                }
                DashboardSection.BENTO_SUMMARY -> {
                    item(key = "bento_summary") {
                        BentoFinancialSummary(
                            state = state,
                            moneyConfig = moneyConfig,
                            onOpenBudgets = onOpenBudgets
                        )
                    }
                }
                DashboardSection.INSIGHTS -> {
                    item(key = "insights") {
                        SpendingInsightsCarousel(insights = state.insights)
                    }
                }
                DashboardSection.RECENT_ACTIVITY -> {
                    if (state.recentTransactions.isEmpty()) {
                        item(key = "recent_header") {
                            WalletSectionHeader(
                                title = "Recent Activity",
                                badge = "0",
                                actionText = "View all",
                                onActionClick = onOpenActivity
                            )
                        }
                        item(key = "recent_empty") {
                            WalletEmptyState(
                                title = "No transactions yet",
                                subtitle = "Tap the lime + button to log your first expense or import a Saldori CSV.",
                                icon = Icons.Outlined.ReceiptLong,
                                actionLabel = "Add first expense",
                                onAction = { onQuickAction(TransactionType.EXPENSE) }
                            )
                        }
                    } else {
                        item(key = "recent_activity_bento") {
                            val accountsById = remember(state.accounts) {
                                state.accounts.associate { it.account.id to it.account }
                            }
                            RecentActivityBentoCard(
                                transactions = state.recentTransactions.take(8),
                                categoriesById = state.categoriesById,
                                accountsById = accountsById,
                                use24Hour = state.prefs.use24HourTime,
                                moneyConfig = moneyConfig,
                                onViewAll = onOpenActivity,
                                onEditTransaction = onEditTransaction
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCustomiseSheet) {
        DashboardCustomisationSheet(
            prefs = state.prefs,
            accounts = state.accounts,
            onUpdateOrder = onUpdateDashboardOrder,
            onUpdateHidden = onUpdateHiddenSections,
            onUpdateDensity = onUpdateDensity,
            onSetDefaultAccount = onSetDefaultAccount,
            onTogglePin = onTogglePinAccount,
            onDismiss = { showCustomiseSheet = false }
        )
    }
}

@Composable
private fun HomeTopHeader(
    prefs: UserPreferences,
    pendingCapturesCount: Int,
    onTogglePrivacy: () -> Unit,
    onOpenInbox: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCustomise: () -> Unit
) {
    val colors = WalletTheme.colors
    val today = remember { LocalDate.now() }
    val dateLabel = remember(today) {
        today.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH))
    }
    val greeting = remember(prefs.greetingOverride) {
        if (prefs.greetingOverride.isNotBlank()) prefs.greetingOverride
        else {
            when (LocalTime.now().hour) {
                in 5..11 -> "Good morning"
                in 12..17 -> "Good afternoon"
                else -> "Good evening"
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            val greetLine = if (prefs.userName.isNotBlank() && !prefs.userName.equals("Wallet", true)) {
                "${greeting.uppercase()}, ${prefs.userName.uppercase()}"
            } else {
                "${greeting.uppercase()} • ${dateLabel.uppercase()}"
            }
            Text(
                text = greetLine,
                style = WalletTextStyles.dotLabel,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Wallet",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = dateLabel.uppercase(),
                    style = WalletTextStyles.dotBadge,
                    color = if (colors.isDark) colors.accent else colors.textSecondary
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            HeaderIconPill(
                icon = if (prefs.privacyHideBalances) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDesc = "Toggle privacy mode",
                active = prefs.privacyHideBalances,
                onClick = onTogglePrivacy
            )
            Box {
                HeaderIconPill(
                    icon = Icons.Outlined.NotificationsActive,
                    contentDesc = "Auto capture inbox",
                    active = pendingCapturesCount > 0,
                    onClick = onOpenInbox
                )
                if (pendingCapturesCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 2.dp, y = (-2).dp)
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(colors.expenseText),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = pendingCapturesCount.coerceAtMost(9).toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
            HeaderIconPill(
                icon = Icons.Outlined.Tune,
                contentDesc = "Customise dashboard",
                onClick = onOpenCustomise
            )
            HeaderIconPill(
                icon = Icons.Outlined.Settings,
                contentDesc = "Settings",
                onClick = onOpenSettings
            )
        }
    }
}

@Composable
private fun HeaderIconPill(
    icon: ImageVector,
    contentDesc: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val colors = WalletTheme.colors
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(if (active) colors.accent else colors.card)
            .border(1.dp, colors.border.copy(alpha = 0.65f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDesc,
            tint = if (active) colors.onAccent else colors.textPrimary,
            modifier = Modifier.size(19.dp)
        )
    }
}

private data class BalanceCardSlide(
    val title: String,
    val subtitle: String,
    val currency: String,
    val balanceMinor: Long,
    val cardColor: Color,
    val isAllAccounts: Boolean
)

@Composable
private fun BalanceCardCarousel(
    state: HomeDashboardUiState,
    moneyConfig: MoneyFormatConfig,
    onTogglePrivacy: () -> Unit
) {
    val colors = WalletTheme.colors
    val defaultCurrency = state.prefs.defaultCurrency
    val totalDefault = remember(state.accounts, defaultCurrency) {
        BalanceAndBudgetEngine.totalBalanceForCurrency(state.accounts, defaultCurrency)
    }

    val slides = remember(state.accounts, defaultCurrency, colors.accent, colors.secondaryAccent) {
        val list = mutableListOf<BalanceCardSlide>()
        list += BalanceCardSlide(
            title = "All Accounts",
            subtitle = "${state.accounts.count { it.account.includeInTotal }} active • $defaultCurrency",
            currency = defaultCurrency,
            balanceMinor = totalDefault,
            cardColor = colors.accent,
            isAllAccounts = true
        )
        state.accounts.forEachIndexed { idx, ab ->
            val bg = if (idx % 2 == 0) colors.secondaryAccent else Color(ab.account.colorHex)
            list += BalanceCardSlide(
                title = ab.account.name,
                subtitle = "${ab.account.type.label}${ab.account.maskedCardLast4?.let { " •••• $it" } ?: ""}",
                currency = ab.account.currencyCode,
                balanceMinor = ab.currentBalanceMinor,
                cardColor = bg,
                isAllAccounts = false
            )
        }
        list
    }

    val initialPage = remember(state.prefs.defaultAccountId, state.accounts) {
        val defId = state.prefs.defaultAccountId
        if (defId == null) 0
        else (state.accounts.indexOfFirst { it.account.id == defId } + 1).coerceIn(0, slides.lastIndex.coerceAtLeast(0))
    }

    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { slides.size })

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val slide = slides[page]
            val fg = WalletPalette.readableTextOn(slide.cardColor)
            val mutedFg = fg.copy(alpha = 0.72f)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(slide.cardColor)
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${slide.title.uppercase()} // ${slide.currency}",
                                style = WalletTextStyles.dotLabel,
                                color = mutedFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!slide.isAllAccounts) {
                                Text(
                                    text = slide.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = mutedFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DotMatrixCornerGrid(
                                dotColor = fg.copy(alpha = 0.24f),
                                rows = 3,
                                cols = 6
                            )
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(fg.copy(alpha = 0.10f))
                                    .clickable(onClick = onTogglePrivacy),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (state.prefs.privacyHideBalances) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = "Hide or reveal balance",
                                    tint = fg,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }

                    AnimatedMoneyText(
                        text = MoneyMath.format(slide.balanceMinor, slide.currency, moneyConfig),
                        style = WalletTextStyles.mainBalance,
                        color = fg
                    )

                    // High-contrast obsidian monthly-net pill + smooth cubic sparkline (Nothing Bento Kinetic)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(WalletPalette.DarkOnBright)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "${MoneyMath.format(state.monthNetMinor, slide.currency, moneyConfig, showPlusSign = true)} this month",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (slide.cardColor == colors.accent) slide.cardColor else WalletPalette.DarkTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SparklineCanvas(
                            points = state.balanceTrendPoints,
                            strokeColor = fg,
                            modifier = Modifier
                                .width(114.dp)
                                .height(34.dp)
                        )
                    }
                }
            }
        }

        if (slides.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(slides.size) { index ->
                    val active = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(6.dp)
                            .width(if (active) 20.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (active) colors.accent else colors.border)
                    )
                }
            }
        }
    }
}

@Composable
private fun DotMatrixCornerGrid(
    dotColor: Color,
    rows: Int = 3,
    cols: Int = 6
) {
    Canvas(modifier = Modifier.size(width = (cols * 6).dp, height = (rows * 6).dp)) {
        val spacing = 6.dp.toPx()
        val radius = 1.5.dp.toPx()
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                drawCircle(
                    color = dotColor,
                    radius = radius,
                    center = Offset(radius + c * spacing, radius + r * spacing)
                )
            }
        }
    }
}

@Composable
private fun SparklineCanvas(
    points: List<Long>,
    strokeColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val data = if (points.size >= 2) points else listOf(0L, 1L, 0L, 2L, 2L)
        val minVal = data.min()
        val maxVal = data.max()
        val span = (maxVal - minVal).coerceAtLeast(1L).toFloat()
        val stepX = size.width / (data.size - 1).coerceAtLeast(1)
        val coords = data.mapIndexed { i, v ->
            val x = i * stepX
            val y = size.height - ((v - minVal) / span) * (size.height - 8.dp.toPx()) - 4.dp.toPx()
            Offset(x, y)
        }
        val path = Path().apply {
            moveTo(coords.first().x, coords.first().y)
            for (i in 0 until coords.lastIndex) {
                val p0 = coords[i]
                val p1 = coords[i + 1]
                val midX = (p0.x + p1.x) / 2f
                cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
            }
        }
        drawPath(
            path = path,
            color = strokeColor,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        val last = coords.last()
        drawCircle(color = strokeColor, radius = 3.2.dp.toPx(), center = last)
    }
}

@Composable
private fun QuickActionsRow(
    onExpense: () -> Unit,
    onIncome: () -> Unit,
    onTransfer: () -> Unit,
    onBudget: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        QuickActionCircle("Expense", Icons.Outlined.CreditCard, onExpense, Modifier.weight(1f))
        QuickActionCircle("Income", Icons.Outlined.ArrowDownward, onIncome, Modifier.weight(1f))
        QuickActionCircle("Transfer", Icons.Outlined.SwapHoriz, onTransfer, Modifier.weight(1f))
        QuickActionCircle("Budget", Icons.Outlined.PieChart, onBudget, Modifier.weight(1f))
    }
}

@Composable
private fun QuickActionCircle(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(CircleShape)
                .background(colors.card)
                .border(1.dp, colors.border.copy(alpha = if (colors.isDark) 0.55f else 0.75f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = colors.textPrimary,
                modifier = Modifier.size(21.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BentoFinancialSummary(
    state: HomeDashboardUiState,
    moneyConfig: MoneyFormatConfig,
    onOpenBudgets: () -> Unit
) {
    val colors = WalletTheme.colors
    val cur = state.prefs.defaultCurrency

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Signature 2x2 Nothing Bento Kinetic pastel grid
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoMetricTile(
                tag = "INCOME",
                value = MoneyMath.format(state.monthIncomeMinor, cur, moneyConfig),
                bg = colors.bentoMint,
                valueColor = colors.bentoInk,
                modifier = Modifier.weight(1f)
            )
            BentoMetricTile(
                tag = "EXPENSES",
                value = MoneyMath.format(state.monthExpenseMinor, cur, moneyConfig),
                bg = colors.bentoCoral,
                valueColor = colors.bentoInk,
                modifier = Modifier.weight(1f)
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoMetricTile(
                tag = "BUDGET LEFT",
                value = state.remainingBudgetMinor?.let { MoneyMath.format(it, cur, moneyConfig) } ?: "Set budget",
                bg = colors.bentoLavender,
                valueColor = colors.bentoInk,
                onClick = onOpenBudgets,
                modifier = Modifier.weight(1f)
            )
            BentoMetricTile(
                tag = "DAILY ALLOWANCE",
                value = state.dailyAllowanceMinor?.let { MoneyMath.format(it, cur, moneyConfig) } ?: "—",
                bg = colors.bentoYellow,
                valueColor = colors.bentoInk,
                onClick = onOpenBudgets,
                modifier = Modifier.weight(1f)
            )
        }

        // Compact secondary telemetry bar (Today's Spend + Net Savings) so all dashboard metrics stay visible without vertical bloat
        BentoCard(
            containerColor = colors.card,
            borderColor = colors.border.copy(alpha = 0.55f),
            cornerRadius = 18.dp,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("TODAY", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                    Text(
                        MoneyMath.format(state.todayExpenseMinor, cur, moneyConfig),
                        style = WalletTextStyles.amountCompact,
                        color = colors.textPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(16.dp)
                        .background(colors.border)
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("NET", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                    Text(
                        MoneyMath.format(state.monthNetMinor, cur, moneyConfig, showPlusSign = true),
                        style = WalletTextStyles.amountCompact,
                        color = if (state.monthNetMinor >= 0L) colors.incomeText else colors.expenseText
                    )
                }
            }
        }
    }
}

@Composable
private fun BentoMetricTile(
    tag: String,
    value: String,
    bg: Color,
    valueColor: Color,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    BentoCard(
        modifier = modifier,
        containerColor = bg,
        borderColor = null,
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 14.dp),
        onClick = onClick
    ) {
        Text(
            text = tag,
            style = WalletTextStyles.dotBadge,
            color = valueColor.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = value,
            style = WalletTextStyles.amountLarge,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RecentActivityBentoCard(
    transactions: List<TransactionEntity>,
    categoriesById: Map<Long, CategoryEntity>,
    accountsById: Map<Long, app.imtiaz.wallet.core.database.entity.AccountEntity>,
    use24Hour: Boolean,
    moneyConfig: MoneyFormatConfig,
    onViewAll: () -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit
) {
    val colors = WalletTheme.colors
    BentoCard(
        containerColor = colors.card,
        borderColor = colors.border.copy(alpha = if (colors.isDark) 0.55f else 0.75f),
        cornerRadius = 24.dp,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "RECENT ACTIVITY",
                style = WalletTextStyles.dotLabel,
                color = colors.textSecondary
            )
            Text(
                text = "View all",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (colors.isDark) colors.accent else colors.textPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onViewAll)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        transactions.forEachIndexed { idx, tx ->
            val category = tx.categoryId?.let { categoriesById[it] }
            val accountName = accountsById[tx.accountId]?.name ?: "Account"
            val timeStr = remember(tx.timestampEpochMs, use24Hour) {
                val pattern = if (use24Hour) "HH:mm" else "h:mm a"
                Instant.ofEpochMilli(tx.timestampEpochMs)
                    .atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
            }
            val iconKey = when (tx.type) {
                TransactionType.TRANSFER -> "transfer"
                TransactionType.ADJUSTMENT -> "analytics"
                else -> category?.iconKey ?: "category"
            }
            val signedMinor = when (tx.type) {
                TransactionType.EXPENSE -> -tx.amountMinor
                TransactionType.INCOME -> tx.amountMinor
                TransactionType.TRANSFER -> tx.amountMinor
                TransactionType.ADJUSTMENT -> tx.amountMinor
            }
            val amountColor = when (tx.type) {
                TransactionType.INCOME -> colors.incomeText
                TransactionType.EXPENSE -> colors.textPrimary
                TransactionType.TRANSFER -> colors.infoText
                TransactionType.ADJUSTMENT -> colors.highlightText
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onEditTransaction(tx) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(colors.bgSecondary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = WalletIcons.byKey(iconKey),
                        contentDescription = null,
                        tint = colors.textPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = tx.merchant.ifBlank { category?.name ?: tx.type.name.lowercase().replaceFirstChar { it.uppercase() } },
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (tx.isAutoCaptured) {
                            DotMatrixBadge(
                                text = "AUTO",
                                containerColor = colors.accent.copy(alpha = if (colors.isDark) 0.2f else 0.55f),
                                contentColor = if (colors.isDark) colors.accent else colors.textPrimary
                            )
                        }
                    }
                    Text(
                        text = listOfNotNull(category?.name, accountName, timeStr).joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = MoneyMath.format(
                        signedMinor,
                        tx.currencyCode,
                        moneyConfig,
                        showPlusSign = tx.type == TransactionType.INCOME || tx.type == TransactionType.ADJUSTMENT
                    ),
                    style = WalletTextStyles.amountCompact,
                    color = amountColor,
                    maxLines = 1
                )
            }
            if (idx < transactions.lastIndex) {
                HorizontalDivider(
                    color = colors.border.copy(alpha = 0.45f),
                    thickness = 0.75.dp
                )
            }
        }
    }
}

@Composable
private fun SpendingInsightsCarousel(insights: List<SpendingInsight>) {
    val colors = WalletTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WalletSectionHeader(title = "Insights", badge = "LOCAL")
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(insights, key = { it.id }) { insight ->
                val (bg, fg) = when (insight.tone) {
                    InsightTone.POSITIVE -> colors.incomeSurface to colors.incomeText
                    InsightTone.WARNING -> colors.expenseSurface to colors.expenseText
                    InsightTone.INFO -> colors.infoSurface to colors.infoText
                    InsightTone.NEUTRAL -> colors.card to colors.textPrimary
                }
                BentoCard(
                    modifier = Modifier.width(268.dp),
                    containerColor = bg,
                    borderColor = if (bg == colors.card) colors.border else null,
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    DotMatrixBadge(
                        text = insight.tag,
                        containerColor = fg.copy(alpha = 0.14f),
                        contentColor = fg
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = insight.headline,
                        style = MaterialTheme.typography.titleMedium,
                        color = fg,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = insight.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (bg == colors.card) colors.textSecondary else fg.copy(alpha = 0.8f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun TransactionRowCard(
    tx: TransactionEntity,
    category: CategoryEntity?,
    accountName: String,
    use24Hour: Boolean,
    moneyConfig: MoneyFormatConfig,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WalletTheme.colors
    val timeStr = remember(tx.timestampEpochMs, use24Hour) {
        val pattern = if (use24Hour) "HH:mm" else "h:mm a"
        Instant.ofEpochMilli(tx.timestampEpochMs)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
    }

    val iconKey = when (tx.type) {
        TransactionType.TRANSFER -> "transfer"
        TransactionType.ADJUSTMENT -> "analytics"
        else -> category?.iconKey ?: "category"
    }
    val badgeColor = when (tx.type) {
        TransactionType.TRANSFER -> 0xFF83B9FF
        TransactionType.ADJUSTMENT -> 0xFFFFD66B
        else -> category?.colorHex ?: 0xFFBCA7FF
    }

    val amountColor = when (tx.type) {
        TransactionType.INCOME -> colors.incomeText
        TransactionType.EXPENSE -> colors.expenseText
        TransactionType.TRANSFER -> colors.infoText
        TransactionType.ADJUSTMENT -> colors.highlightText
    }

    val signedMinor = when (tx.type) {
        TransactionType.EXPENSE -> -tx.amountMinor
        TransactionType.INCOME -> tx.amountMinor
        TransactionType.TRANSFER -> tx.amountMinor
        TransactionType.ADJUSTMENT -> tx.amountMinor
    }

    BentoCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = if (selected) colors.accent.copy(alpha = 0.16f) else colors.card,
        borderColor = if (selected) colors.accent else colors.border.copy(alpha = 0.5f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CategoryIconBadge(iconKey = iconKey, colorHex = badgeColor)

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = tx.merchant.ifBlank { category?.name ?: tx.type.name.lowercase().replaceFirstChar { it.uppercase() } },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (tx.isAutoCaptured) {
                        DotMatrixBadge(
                            text = "AUTO",
                            containerColor = colors.accent.copy(alpha = if (colors.isDark) 0.2f else 0.55f),
                            contentColor = if (colors.isDark) colors.accent else colors.textPrimary
                        )
                    }
                }
                Text(
                    text = listOfNotNull(
                        category?.name,
                        accountName,
                        timeStr
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = MoneyMath.format(
                        signedMinor,
                        tx.currencyCode,
                        moneyConfig,
                        showPlusSign = tx.type == TransactionType.INCOME || tx.type == TransactionType.ADJUSTMENT
                    ),
                    style = WalletTextStyles.amountCompact,
                    color = amountColor,
                    maxLines = 1
                )
                if (tx.isReimbursable) {
                    Text(
                        text = if (tx.isReimbursed) "REIMBURSED" else "REIMBURSE",
                        style = WalletTextStyles.dotBadge,
                        color = colors.highlightText
                    )
                }
            }
        }
    }
}

@Composable
private fun DashboardCustomisationSheet(
    prefs: UserPreferences,
    accounts: List<AccountWithBalance>,
    onUpdateOrder: (List<DashboardSection>) -> Unit,
    onUpdateHidden: (Set<DashboardSection>) -> Unit,
    onUpdateDensity: (DensityMode) -> Unit,
    onSetDefaultAccount: (Long?) -> Unit,
    onTogglePin: (AccountWithBalance) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WalletTheme.colors
    var order by remember(prefs.dashboardSectionOrder) { mutableStateOf(prefs.dashboardSectionOrder) }
    var hidden by remember(prefs.hiddenDashboardSections) { mutableStateOf(prefs.hiddenDashboardSections) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("Customise Dashboard", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
            }
            item {
                Text("INTERFACE DENSITY", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                Spacer(Modifier.height(6.dp))
                WalletSegmentedControl(
                    options = DensityMode.entries,
                    selected = prefs.densityMode,
                    labelOf = { it.label },
                    onSelect = onUpdateDensity
                )
            }
            item {
                Text("SECTIONS (REORDER & VISIBILITY)", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
            }
            items(order.size) { index ->
                val sec = order[index]
                val isVisible = sec !in hidden
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.bgSecondary)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Switch(
                        checked = isVisible,
                        onCheckedChange = { checked ->
                            val next = if (checked) hidden - sec else hidden + sec
                            hidden = next
                            onUpdateHidden(next)
                        }
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(sec.label, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    IconButton(
                        enabled = index > 0,
                        onClick = {
                            val mutable = order.toMutableList()
                            val moved = mutable.removeAt(index)
                            mutable.add(index - 1, moved)
                            order = mutable
                            onUpdateOrder(mutable)
                        }
                    ) { Icon(Icons.Outlined.KeyboardArrowUp, "Move up", tint = colors.textPrimary) }
                    IconButton(
                        enabled = index < order.lastIndex,
                        onClick = {
                            val mutable = order.toMutableList()
                            val moved = mutable.removeAt(index)
                            mutable.add(index + 1, moved)
                            order = mutable
                            onUpdateOrder(mutable)
                        }
                    ) { Icon(Icons.Outlined.KeyboardArrowDown, "Move down", tint = colors.textPrimary) }
                }
            }
            item {
                Text("DEFAULT & PINNED ACCOUNTS", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (prefs.defaultAccountId == null) colors.accent.copy(alpha = 0.18f) else colors.bgSecondary)
                        .clickable { onSetDefaultAccount(null) }
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("All Accounts (Overview)", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                    if (prefs.defaultAccountId == null) {
                        DotMatrixBadge("DEFAULT", containerColor = colors.accent, contentColor = colors.onAccent)
                    }
                }
            }
            items(accounts, key = { "cust_acc_${it.account.id}" }) { ab ->
                val isDefault = prefs.defaultAccountId == ab.account.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isDefault) colors.accent.copy(alpha = 0.18f) else colors.bgSecondary)
                        .clickable { onSetDefaultAccount(ab.account.id) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CategoryIconBadge(ab.account.iconKey, ab.account.colorHex, containerSize = 32.dp, iconSize = 16.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(ab.account.name, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onTogglePin(ab) }) {
                        Icon(
                            imageVector = if (ab.account.isPinned) Icons.Outlined.PushPin else Icons.Outlined.StarOutline,
                            contentDescription = "Pin account",
                            tint = if (ab.account.isPinned) colors.accent else colors.textSecondary
                        )
                    }
                }
            }
        }
    }
}

fun formatFriendlyDate(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH))
    }
}
