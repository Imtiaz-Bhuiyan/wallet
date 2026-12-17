package app.imtiaz.wallet.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.imtiaz.wallet.core.database.entity.AccountEntity
import app.imtiaz.wallet.core.database.entity.CategoryEntity
import app.imtiaz.wallet.core.database.entity.TransactionEntity
import app.imtiaz.wallet.core.database.entity.TransactionSplitEntity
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
    val slides: List<AccountSlideMetrics> = emptyList(),
    val groupedBalances: List<CurrencyBalanceGroup> = emptyList(),
    val convertedAggregate: ConvertedCurrencyAggregate? = null,
    val categoriesById: Map<Long, CategoryEntity> = emptyMap(),
    val splitsByTxId: Map<Long, List<TransactionSplitEntity>> = emptyMap(),
    val recentTransactions: List<TransactionEntity> = emptyList(),
    val todayExpenseMinor: Long = 0L,
    val monthIncomeMinor: Long = 0L,
    val monthExpenseMinor: Long = 0L,
    val monthNetMinor: Long = 0L,
    val primaryBudget: BudgetStatus? = null,
    val allBudgets: List<BudgetStatus> = emptyList(),
    val remainingBudgetMinor: Long? = null,
    val dailyAllowanceMinor: Long? = null,
    val balanceTrendPoints: List<Long> = emptyList(),
    val insights: List<SpendingInsight> = emptyList(),
    val upcomingBills: List<UpcomingBillItem> = emptyList(),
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
    onOpenRecurring: () -> Unit = {},
    onOpenActivity: () -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit,
    onUpdateDashboardOrder: (List<DashboardSection>) -> Unit,
    onUpdateHiddenSections: (Set<DashboardSection>) -> Unit,
    onResetDashboardLayout: () -> Unit = {},
    onUpdateDensity: (DensityMode) -> Unit,
    onSetDefaultAccount: (Long?) -> Unit,
    onSetPrimaryBudget: (Long?) -> Unit = {},
    onTogglePixelMascot: (Boolean) -> Unit = {},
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

    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgPrimary),
        contentPadding = PaddingValues(
            start = spacing.md,
            end = spacing.md,
            top = spacing.sm,
            bottom = 124.dp + navBarBottomPadding
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        // TOP HEADER
        item(key = "header") {
            HomeTopHeader(
                prefs = state.prefs,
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
                                showMascot = state.prefs.pixelMascotEnabled,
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
                                splitsByTxId = state.splitsByTxId,
                                use24Hour = state.prefs.use24HourTime,
                                moneyConfig = moneyConfig,
                                onViewAll = onOpenActivity,
                                onEditTransaction = onEditTransaction
                            )
                        }
                    }
                }
                DashboardSection.UPCOMING_BILLS -> {
                    item(key = "upcoming_bills") {
                        UpcomingBillsBentoCard(
                            bills = state.upcomingBills,
                            moneyConfig = moneyConfig,
                            onOpenRecurring = onOpenRecurring
                        )
                    }
                }
                DashboardSection.INSIGHTS -> {
                    item(key = "insights") {
                        SpendingInsightsCarousel(insights = state.insights)
                    }
                }
            }
        }
    }

    if (showCustomiseSheet) {
        DashboardCustomisationSheet(
            prefs = state.prefs,
            accounts = state.accounts,
            budgets = state.allBudgets,
            onUpdateOrder = onUpdateDashboardOrder,
            onUpdateHidden = onUpdateHiddenSections,
            onResetLayout = onResetDashboardLayout,
            onUpdateDensity = onUpdateDensity,
            onSetDefaultAccount = onSetDefaultAccount,
            onSetPrimaryBudget = onSetPrimaryBudget,
            onTogglePixelMascot = onTogglePixelMascot,
            onTogglePin = onTogglePinAccount,
            onDismiss = { showCustomiseSheet = false }
        )
    }
}

@Composable
private fun HomeTopHeader(
    prefs: UserPreferences,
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
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            val greetLine = if (prefs.userName.isNotBlank() && !prefs.userName.equals("Wallet", true)) {
                "${greeting.uppercase()}, ${prefs.userName.uppercase()}"
            } else {
                greeting.uppercase()
            }
            Text(
                text = greetLine,
                style = WalletTextStyles.dotLabel,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // Keep date cleanly on one line at normal scale; allow a clean second line at 130%/200% font scale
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
                    color = if (colors.isDark) colors.accent else colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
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
    // 48dp accessible touch target wrapping a compact 40dp circular pill
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (active) colors.accent else colors.card)
                .border(1.dp, colors.border.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDesc,
                tint = if (active) colors.onAccent else colors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun BalanceCardCarousel(
    state: HomeDashboardUiState,
    moneyConfig: MoneyFormatConfig,
    onTogglePrivacy: () -> Unit
) {
    val colors = WalletTheme.colors
    val defaultCurrency = state.prefs.defaultCurrency

    val slides = remember(state.slides, state.accounts, defaultCurrency) {
        if (state.slides.isNotEmpty()) state.slides
        else listOf(
            AccountSlideMetrics(
                accountId = null,
                title = "All Accounts",
                subtitle = "0 included • $defaultCurrency",
                currencyCode = defaultCurrency,
                currentBalanceMinor = 0L,
                monthIncomeMinor = 0L,
                monthExpenseMinor = 0L,
                monthNetMinor = 0L,
                monthBalanceChangeMinor = 0L,
                balanceHistoryPoints = emptyList(),
                hasTrendActivity = false
            )
        )
    }

    val initialPage = remember(state.prefs.defaultAccountId, slides) {
        val defId = state.prefs.defaultAccountId
        if (defId == null) 0
        else slides.indexOfFirst { it.accountId == defId }.coerceAtLeast(0)
    }

    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { slides.size })

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val slide = slides[page]
            val isAll = slide.accountId == null
            val cardColor = when {
                isAll -> colors.accent
                page % 2 == 1 -> colors.secondaryAccent
                slide.cardColorHex != null -> Color(slide.cardColorHex)
                else -> colors.secondaryAccent
            }
            val fg = WalletPalette.readableTextOn(cardColor)
            val mutedFg = fg.copy(alpha = 0.74f)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(cardColor)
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
                                text = "${slide.title.uppercase()} // ${slide.currencyCode}",
                                style = WalletTextStyles.dotLabel,
                                color = mutedFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!isAll) {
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
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DotMatrixCornerGrid(
                                dotColor = fg.copy(alpha = 0.24f),
                                rows = 3,
                                cols = 6
                            )
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(fg.copy(alpha = 0.12f))
                                    .clickable(onClick = onTogglePrivacy)
                                    .semantics {
                                        contentDescription = if (state.prefs.privacyHideBalances) "Reveal balances" else "Hide balances"
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (state.prefs.privacyHideBalances) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = null,
                                    tint = fg,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    AnimatedMoneyText(
                        text = MoneyMath.format(slide.currentBalanceMinor, slide.currencyCode, moneyConfig),
                        style = WalletTextStyles.mainBalance,
                        color = fg
                    )

                    // Multi-currency breakdown on All Accounts (never silently sums EUR + USD)
                    if (isAll && state.groupedBalances.size > 1) {
                        val otherGroups = state.groupedBalances.filter {
                            !it.currencyCode.equals(slide.currencyCode, ignoreCase = true)
                        }
                        if (otherGroups.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                otherGroups.take(3).forEach { grp ->
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(fg.copy(alpha = 0.12f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = "${grp.currencyCode} ${MoneyMath.format(grp.totalBalanceMinor, grp.currencyCode, moneyConfig)}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = fg,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            state.convertedAggregate?.let { conv ->
                                val rateDate = remember(conv.oldestRateEpochMs) {
                                    if (conv.oldestRateEpochMs > 0L) {
                                        Instant.ofEpochMilli(conv.oldestRateEpochMs)
                                            .atZone(ZoneId.systemDefault())
                                            .format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
                                    } else "local rate"
                                }
                                Text(
                                    text = "≈ ${MoneyMath.format(conv.convertedTotalMinor, conv.targetCurrency, moneyConfig)} est. ($rateDate)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = mutedFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Per-slide isolated cash flow pill + subtle dotted-fill true balance trend
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f, fill = false)) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(WalletPalette.DarkOnBright)
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "${MoneyMath.format(slide.monthNetMinor, slide.currencyCode, moneyConfig, showPlusSign = true)} this month",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isAll) cardColor else WalletPalette.DarkTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (slide.monthBalanceChangeMinor != slide.monthNetMinor) {
                                Text(
                                    text = "Balance Δ ${MoneyMath.format(slide.monthBalanceChangeMinor, slide.currencyCode, moneyConfig, showPlusSign = true)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = mutedFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        SparklineCanvas(
                            points = slide.balanceHistoryPoints,
                            hasActivity = slide.hasTrendActivity,
                            strokeColor = fg,
                            dotFillColor = fg.copy(alpha = 0.22f),
                            modifier = Modifier
                                .width(114.dp)
                                .height(36.dp)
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

/**
 * Lightweight true balance trend with subtle dot-matrix fill underneath.
 * Never invents fake growth when an account is empty or flat — shows a clean flat dotted baseline.
 */
@Composable
private fun SparklineCanvas(
    points: List<Long>,
    hasActivity: Boolean,
    strokeColor: Color,
    dotFillColor: Color,
    modifier: Modifier = Modifier
) {
    val desc = if (!hasActivity || points.size < 2) {
        "Flat balance trend, no recent balance changes"
    } else {
        val diff = points.last() - points.first()
        when {
            diff > 0L -> "Balance trending up over the last ${points.size} days"
            diff < 0L -> "Balance trending down over the last ${points.size} days"
            else -> "Balance steady over the last ${points.size} days"
        }
    }
    Canvas(modifier = modifier.semantics { contentDescription = desc }) {
        val padY = 4.dp.toPx()
        if (!hasActivity || points.size < 2) {
            // Honest flat dotted baseline (never invent fake curves!)
            val midY = size.height * 0.62f
            drawLine(
                color = strokeColor.copy(alpha = 0.45f),
                start = Offset(0f, midY),
                end = Offset(size.width, midY),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
            )
            drawCircle(color = strokeColor.copy(alpha = 0.7f), radius = 2.6.dp.toPx(), center = Offset(size.width - 3.dp.toPx(), midY))
            return@Canvas
        }

        val minVal = points.min()
        val maxVal = points.max()
        val span = (maxVal - minVal).coerceAtLeast(1L).toFloat()
        val stepX = size.width / (points.size - 1).coerceAtLeast(1)
        val coords = points.mapIndexed { i, v ->
            val x = i * stepX
            val y = size.height - ((v - minVal) / span) * (size.height - padY * 2f) - padY
            Offset(x, y)
        }

        // Subtle lightweight dotted fill below the true curve
        val dotStep = 6.dp.toPx()
        val dotRadius = 1.15.dp.toPx()
        var gx = dotStep * 0.5f
        while (gx <= size.width) {
            val frac = (gx / size.width).coerceIn(0f, 1f) * (coords.size - 1)
            val idx = frac.toInt().coerceIn(0, coords.lastIndex - 1)
            val t = frac - idx
            val curveY = coords[idx].y + (coords[idx + 1].y - coords[idx].y) * t
            var gy = curveY + dotStep * 0.7f
            while (gy <= size.height - 2.dp.toPx()) {
                drawCircle(color = dotFillColor, radius = dotRadius, center = Offset(gx, gy))
                gy += dotStep
            }
            gx += dotStep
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
            style = Stroke(width = 2.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawCircle(color = strokeColor, radius = 3.2.dp.toPx(), center = coords.last())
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
    val primaryBudget = state.primaryBudget

    val budgetTag = when (primaryBudget?.state) {
        BudgetHealthState.OVERSPENT -> "OVER BUDGET"
        BudgetHealthState.EXHAUSTED -> "BUDGET USED"
        else -> "BUDGET LEFT"
    }
    val budgetValue = when {
        primaryBudget == null -> "Set budget"
        primaryBudget.state == BudgetHealthState.OVERSPENT ->
            "-${MoneyMath.format(-primaryBudget.remainingMinor, primaryBudget.budget.currencyCode, moneyConfig)}"
        primaryBudget.state == BudgetHealthState.EXHAUSTED ->
            MoneyMath.format(0L, primaryBudget.budget.currencyCode, moneyConfig)
        else ->
            MoneyMath.format(primaryBudget.remainingMinor, primaryBudget.budget.currencyCode, moneyConfig)
    }
    val budgetSub = primaryBudget?.budget?.name

    val dailyValue = when {
        primaryBudget == null -> "—"
        primaryBudget.state == BudgetHealthState.OVERSPENT || primaryBudget.state == BudgetHealthState.EXHAUSTED ->
            MoneyMath.format(0L, primaryBudget.budget.currencyCode, moneyConfig)
        else ->
            MoneyMath.format(primaryBudget.dailyAllowanceMinor, primaryBudget.budget.currencyCode, moneyConfig)
    }
    val dailySub = when {
        primaryBudget == null -> null
        primaryBudget.daysRemainingInclusive <= 0 -> "Period ended"
        primaryBudget.dailyAllowanceRemainderMinor > 0L ->
            "+${MoneyMath.format(primaryBudget.dailyAllowanceRemainderMinor, primaryBudget.budget.currencyCode, moneyConfig)} extra • ${primaryBudget.daysRemainingInclusive}d"
        else -> "${primaryBudget.daysRemainingInclusive}d left"
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoMetricTile(
                tag = "INCOME",
                value = "+${MoneyMath.format(state.monthIncomeMinor, cur, moneyConfig)}",
                bg = colors.bentoMint,
                valueColor = colors.bentoInk,
                modifier = Modifier.weight(1f)
            )
            BentoMetricTile(
                tag = "EXPENSES",
                value = "-${MoneyMath.format(state.monthExpenseMinor, cur, moneyConfig)}",
                bg = colors.bentoCoral,
                valueColor = colors.bentoInk,
                modifier = Modifier.weight(1f)
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BentoMetricTile(
                tag = budgetTag,
                value = budgetValue,
                subtitle = budgetSub,
                bg = colors.bentoLavender,
                valueColor = colors.bentoInk,
                onClick = onOpenBudgets,
                modifier = Modifier.weight(1f)
            )
            BentoMetricTile(
                tag = "DAILY ALLOWANCE",
                value = dailyValue,
                subtitle = dailySub,
                bg = colors.bentoYellow,
                valueColor = colors.bentoInk,
                onClick = onOpenBudgets,
                modifier = Modifier.weight(1f)
            )
        }

        // Clean single-purpose Spent Today strip (no duplicate monthly net!)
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
                Text("SPENT TODAY", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                Text(
                    text = MoneyMath.format(state.todayExpenseMinor, cur, moneyConfig),
                    style = WalletTextStyles.amountCompact,
                    color = if (state.todayExpenseMinor > 0L) colors.expenseText else colors.textPrimary
                )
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
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    BentoCard(
        modifier = modifier,
        containerColor = bg,
        borderColor = null,
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 13.dp),
        onClick = onClick
    ) {
        Text(
            text = tag,
            style = WalletTextStyles.dotBadge,
            color = valueColor.copy(alpha = 0.76f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = value,
            style = WalletTextStyles.amountLarge,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = valueColor.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RecentActivityBentoCard(
    transactions: List<TransactionEntity>,
    categoriesById: Map<Long, CategoryEntity>,
    accountsById: Map<Long, AccountEntity>,
    splitsByTxId: Map<Long, List<TransactionSplitEntity>>,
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
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        transactions.forEachIndexed { idx, tx ->
            val category = tx.categoryId?.let { categoriesById[it] }
            val splits = splitsByTxId[tx.id].orEmpty()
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
            val categoryLabel = when {
                splits.isNotEmpty() -> "Split (${splits.size})"
                tx.type == TransactionType.TRANSFER -> {
                    val dst = tx.targetAccountId?.let { accountsById[it]?.name }
                    if (dst != null) "→ $dst" else "Transfer"
                }
                else -> category?.name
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
                            text = tx.merchant.ifBlank { categoryLabel ?: tx.type.name.lowercase().replaceFirstChar { it.uppercase() } },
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
                        text = listOfNotNull(categoryLabel, accountName, timeStr).joinToString(" • "),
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
private fun UpcomingBillsBentoCard(
    bills: List<UpcomingBillItem>,
    moneyConfig: MoneyFormatConfig,
    onOpenRecurring: () -> Unit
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
            Text("UPCOMING BILLS", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
            Text(
                text = "Manage",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (colors.isDark) colors.accent else colors.textPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenRecurring)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        if (bills.isEmpty()) {
            Text(
                text = "No upcoming bills scheduled in the next 14 days.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
        } else {
            bills.take(5).forEachIndexed { idx, bill ->
                val dueLabel = remember(bill.dueDate) {
                    bill.dueDate.format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))
                }
                val (badgeLabel, badgeBg, badgeFg) = when (bill.state) {
                    UpcomingBillState.OVERDUE -> Triple("OVERDUE", colors.expenseSurface, colors.expenseText)
                    UpcomingBillState.DUE_TODAY -> Triple("DUE TODAY", colors.highlightSurface, colors.highlightText)
                    UpcomingBillState.PAID -> Triple("PAID", colors.incomeSurface, colors.incomeText)
                    UpcomingBillState.PAUSED -> Triple("PAUSED", colors.bgSecondary, colors.textSecondary)
                    UpcomingBillState.UPCOMING -> Triple(dueLabel.uppercase(), colors.infoSurface, colors.infoText)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenRecurring)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = bill.rule.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            DotMatrixBadge(text = badgeLabel, containerColor = badgeBg, contentColor = badgeFg)
                        }
                        Text(
                            text = "${bill.accountName} • Due $dueLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = MoneyMath.format(bill.rule.amountMinor, bill.rule.currencyCode, moneyConfig),
                        style = WalletTextStyles.amountCompact,
                        color = colors.textPrimary
                    )
                }
                if (idx < minOf(bills.size, 5) - 1) {
                    HorizontalDivider(color = colors.border.copy(alpha = 0.45f), thickness = 0.75.dp)
                }
            }
        }
    }
}

/**
 * Single-card snapped HorizontalPager with pagination dots — eliminates partial text clipping from neighbouring cards.
 */
@Composable
private fun SpendingInsightsCarousel(insights: List<SpendingInsight>) {
    if (insights.isEmpty()) return
    val colors = WalletTheme.colors
    val pagerState = rememberPagerState(pageCount = { insights.size })

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WalletSectionHeader(title = "Insights", badge = "LOCAL")
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val insight = insights[page]
            val (bg, fg) = when (insight.tone) {
                InsightTone.POSITIVE -> colors.incomeSurface to colors.incomeText
                InsightTone.WARNING -> colors.expenseSurface to colors.expenseText
                InsightTone.INFO -> colors.infoSurface to colors.infoText
                InsightTone.NEUTRAL -> colors.card to colors.textPrimary
            }
            BentoCard(
                modifier = Modifier.fillMaxWidth(),
                containerColor = bg,
                borderColor = if (bg == colors.card) colors.border else null,
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DotMatrixBadge(
                        text = insight.tag,
                        containerColor = fg.copy(alpha = 0.14f),
                        contentColor = fg
                    )
                    Text(
                        text = "${page + 1}/${insights.size}",
                        style = WalletTextStyles.dotBadge,
                        color = fg.copy(alpha = 0.65f)
                    )
                }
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
                    color = if (bg == colors.card) colors.textSecondary else fg.copy(alpha = 0.82f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (insights.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(insights.size) { index ->
                    val active = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(6.dp)
                            .width(if (active) 18.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (active) colors.accent else colors.border)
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
    splitPortionLabel: String? = null,
    trailingAction: (@Composable () -> Unit)? = null,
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
            horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                if (!splitPortionLabel.isNullOrBlank()) {
                    Text(
                        text = splitPortionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.infoText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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

            if (trailingAction != null) {
                trailingAction()
            }
        }
    }
}

@Composable
private fun DashboardCustomisationSheet(
    prefs: UserPreferences,
    accounts: List<AccountWithBalance>,
    budgets: List<BudgetStatus>,
    onUpdateOrder: (List<DashboardSection>) -> Unit,
    onUpdateHidden: (Set<DashboardSection>) -> Unit,
    onResetLayout: () -> Unit,
    onUpdateDensity: (DensityMode) -> Unit,
    onSetDefaultAccount: (Long?) -> Unit,
    onSetPrimaryBudget: (Long?) -> Unit,
    onTogglePixelMascot: (Boolean) -> Unit,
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Customise Dashboard", style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                    TextButton(
                        onClick = {
                            order = UserPreferences.DEFAULT_DASHBOARD_ORDER
                            hidden = UserPreferences.DEFAULT_HIDDEN_SECTIONS
                            onResetLayout()
                        }
                    ) {
                        Text("Reset layout", color = if (colors.isDark) colors.accent else colors.textPrimary)
                    }
                }
            }
            // Live mini preview of active dashboard sections
            item {
                val visible = order.filter { it !in hidden }
                BentoCard(
                    containerColor = colors.bgSecondary,
                    borderColor = colors.border,
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Text("LIVE LAYOUT PREVIEW", style = WalletTextStyles.dotBadge, color = colors.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    if (visible.isEmpty()) {
                        Text("All sections hidden", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            visible.forEachIndexed { idx, sec ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (sec == DashboardSection.BALANCE_CARD) colors.accent else colors.card)
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${idx + 1}. ${sec.label}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (sec == DashboardSection.BALANCE_CARD) colors.onAccent else colors.textPrimary
                                    )
                                    Text(
                                        text = if (prefs.densityMode == DensityMode.COMPACT) "COMPACT" else "NORMAL",
                                        style = WalletTextStyles.dotBadge,
                                        color = if (sec == DashboardSection.BALANCE_CARD) colors.onAccent.copy(alpha = 0.7f) else colors.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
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
            if (budgets.isNotEmpty()) {
                item {
                    Text("PRIMARY HOME BUDGET", style = WalletTextStyles.dotLabel, color = colors.textSecondary)
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (prefs.primaryBudgetId == null) colors.accent.copy(alpha = 0.18f) else colors.bgSecondary)
                            .clickable { onSetPrimaryBudget(null) }
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Automatic (Overall budget)", style = MaterialTheme.typography.bodyMedium, color = colors.textPrimary)
                        if (prefs.primaryBudgetId == null) {
                            DotMatrixBadge("ACTIVE", containerColor = colors.accent, contentColor = colors.onAccent)
                        }
                    }
                }
                items(budgets, key = { "cust_bud_${it.budget.id}" }) { st ->
                    val selected = prefs.primaryBudgetId == st.budget.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) colors.accent.copy(alpha = 0.18f) else colors.bgSecondary)
                            .clickable { onSetPrimaryBudget(st.budget.id) }
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(st.budget.name, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                            Text("${st.budget.period.label} • ${st.budget.currencyCode}", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        }
                        if (selected) {
                            DotMatrixBadge("PRIMARY", containerColor = colors.accent, contentColor = colors.onAccent)
                        }
                    }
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
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.bgSecondary)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pixel Wallet mascot", style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
                        Text("Optional pixel companion in empty states & milestones", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                    Switch(checked = prefs.pixelMascotEnabled, onCheckedChange = onTogglePixelMascot)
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
