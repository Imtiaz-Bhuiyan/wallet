package app.imtiaz.wallet.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.imtiaz.wallet.MainActivity
import app.imtiaz.wallet.WalletApplication
import app.imtiaz.wallet.core.model.BudgetPeriod
import app.imtiaz.wallet.core.model.MoneyFormatConfig
import app.imtiaz.wallet.core.model.MoneyMath
import app.imtiaz.wallet.core.model.ThemeMode
import app.imtiaz.wallet.core.model.TransactionType
import app.imtiaz.wallet.domain.AccountingEngine
import app.imtiaz.wallet.domain.BalanceAndBudgetEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

data class WidgetSnapshot(
    val isDark: Boolean,
    val accentHex: Long,
    val currency: String,
    val moneyConfig: MoneyFormatConfig,
    val totalBalanceMinor: Long,
    val todayExpenseMinor: Long,
    val monthIncomeMinor: Long,
    val monthExpenseMinor: Long,
    val budgetPercent: Int?,
    val budgetName: String?,
    val dailyAllowanceMinor: Long?,
    val topAccounts: List<Pair<String, Long>>,
    val recentTransactions: List<Triple<String, Long, Boolean>>, // merchant, amount, isIncome
    val topGoal: Triple<String, Long, Long>?, // name, saved, target
    val upcomingBills: List<Triple<String, Long, String>> // title, amount, dueLabel
)

private suspend fun loadSnapshot(context: Context): WidgetSnapshot = withContext(Dispatchers.IO) {
    val app = context.applicationContext as WalletApplication
    val prefs = app.container.preferencesRepository.current()
    val repo = app.container.walletRepository
    val accounts = repo.getAllAccountsWithBalancesSync()
    val cur = prefs.defaultCurrency
    val hide = prefs.privacyHideBalances || prefs.hideWidgetAmounts
    val moneyConfig = prefs.moneyFormatConfig(respectPrivacy = false).copy(hideAmounts = hide)

    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    val (todayStart, todayEndExclusive) = BalanceAndBudgetEngine.halfOpenRangeEpochMs(today, today, zone)
    val (monthStartDate, monthEndDate) = BalanceAndBudgetEngine.periodBounds(
        BudgetPeriod.MONTHLY,
        today,
        prefs.weekStartsMonday,
        prefs.financialMonthStartDay
    )
    val (monthStart, monthEndExclusive) = BalanceAndBudgetEngine.halfOpenRangeEpochMs(monthStartDate, monthEndDate, zone)

    val monthTxs = app.container.database.transactionDao().getInRangeSync(monthStart, monthEndExclusive - 1L)
    val splitsByTxId = app.container.database.transactionSplitDao().getAllSync().groupBy { it.transactionId }
    val todayExp = monthTxs
        .filter { it.timestampEpochMs in todayStart until todayEndExclusive && it.currencyCode.equals(cur, true) }
        .sumOf { AccountingEngine.spendingForTransaction(it) }
    val monthInc = monthTxs
        .filter { it.currencyCode.equals(cur, true) }
        .sumOf { AccountingEngine.incomeForTransaction(it) }
    val monthExp = monthTxs
        .filter { it.currencyCode.equals(cur, true) }
        .sumOf { AccountingEngine.spendingForTransaction(it) }

    val budgets = app.container.database.budgetDao().getActiveSync()
    val budgetStatuses = budgets.map {
        BalanceAndBudgetEngine.evaluateBudget(
            budget = it,
            transactions = monthTxs,
            today = today,
            zoneId = zone,
            weekStartsMonday = prefs.weekStartsMonday,
            financialMonthStartDay = prefs.financialMonthStartDay,
            splitsByTxId = splitsByTxId
        )
    }
    val budgetStatus = BalanceAndBudgetEngine.selectPrimaryBudget(
        statuses = budgetStatuses,
        primaryBudgetId = prefs.primaryBudgetId,
        accountId = prefs.defaultAccountId,
        currencyCode = cur
    )

    val goals = app.container.database.savingsGoalDao().getAllSync().filter { !it.isCompleted }
    val topGoal = goals.firstOrNull()?.let { Triple(it.name, it.currentAmountMinor, it.targetAmountMinor) }

    val upcoming = app.container.database.recurringDao().getAllSync()
        .filter { !it.isPaused && it.type == TransactionType.EXPENSE }
        .sortedBy { it.nextDueEpochDay }
        .take(3)
        .map {
            val dt = LocalDate.ofEpochDay(it.nextDueEpochDay).format(DateTimeFormatter.ofPattern("d MMM"))
            Triple(it.title, it.amountMinor, dt)
        }

    WidgetSnapshot(
        isDark = prefs.themeMode != ThemeMode.LIGHT,
        accentHex = prefs.customAccentHex ?: if (prefs.themeMode == ThemeMode.LIGHT) prefs.accentPreset.lightHex else prefs.accentPreset.darkHex,
        currency = cur,
        moneyConfig = moneyConfig,
        totalBalanceMinor = BalanceAndBudgetEngine.totalBalanceForCurrency(accounts, cur),
        todayExpenseMinor = todayExp,
        monthIncomeMinor = monthInc,
        monthExpenseMinor = monthExp,
        budgetPercent = budgetStatus?.let { (it.percentUsed * 100f).roundToInt() },
        budgetName = budgetStatus?.budget?.name,
        dailyAllowanceMinor = budgetStatus?.dailyAllowanceMinor,
        topAccounts = accounts.filter { !it.account.isArchived }.take(3).map { it.account.name to it.currentBalanceMinor },
        recentTransactions = monthTxs.take(3).map { Triple(it.merchant.ifBlank { "Transaction" }, it.amountMinor, it.type == TransactionType.INCOME) },
        topGoal = topGoal,
        upcomingBills = upcoming
    )
}

private fun deepLinkIntent(context: Context, path: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse("wallet://open/$path"), context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

@Composable
private fun WidgetSurface(
    isDark: Boolean,
    bgOverride: Color? = null,
    onClickIntent: Intent,
    content: @Composable ColumnScope.() -> Unit
) {
    val bg = bgOverride ?: if (isDark) Color(0xFF181818) else Color(0xFFFFFFFF)
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(22.dp)
            .background(ColorProvider(bg))
            .clickable(actionStartActivity(onClickIntent))
            .padding(14.dp),
        content = content
    )
}

class SmallWalletWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = loadSnapshot(context)
        provideContent {
            val fg = Color(0xFF121212)
            WidgetSurface(
                isDark = snap.isDark,
                bgOverride = Color(snap.accentHex),
                onClickIntent = deepLinkIntent(context, "home")
            ) {
                Text("BALANCE", style = TextStyle(color = ColorProvider(fg.copy(alpha = 0.7f)), fontSize = 10.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.height(4.dp))
                Text(
                    MoneyMath.format(snap.totalBalanceMinor, snap.currency, snap.moneyConfig),
                    style = TextStyle(color = ColorProvider(fg), fontSize = 20.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Spacer(GlanceModifier.defaultWeight())
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text("SPENT TODAY", style = TextStyle(color = ColorProvider(fg.copy(alpha = 0.65f)), fontSize = 9.sp))
                        Text(
                            MoneyMath.format(snap.todayExpenseMinor, snap.currency, snap.moneyConfig),
                            style = TextStyle(color = ColorProvider(fg), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        )
                    }
                    Box(
                        modifier = GlanceModifier
                            .size(34.dp)
                            .cornerRadius(17.dp)
                            .background(ColorProvider(fg))
                            .clickable(actionStartActivity(deepLinkIntent(context, "add_expense"))),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("+", style = TextStyle(color = ColorProvider(Color(snap.accentHex)), fontSize = 18.sp, fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
    }
}

class MediumWalletWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = loadSnapshot(context)
        provideContent {
            val textPrimary = if (snap.isDark) Color(0xFFF6F6F6) else Color(0xFF171717)
            val textSecondary = if (snap.isDark) Color(0xFFAAAAAA) else Color(0xFF626262)
            val incColor = if (snap.isDark) Color(0xFF68E5A1) else Color(0xFF166B43)
            val expColor = if (snap.isDark) Color(0xFFFF856F) else Color(0xFFAD3F2B)

            WidgetSurface(isDark = snap.isDark, onClickIntent = deepLinkIntent(context, "home")) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text("WALLET BALANCE", style = TextStyle(color = ColorProvider(textSecondary), fontSize = 10.sp, fontWeight = FontWeight.Bold))
                        Text(
                            MoneyMath.format(snap.totalBalanceMinor, snap.currency, snap.moneyConfig),
                            style = TextStyle(color = ColorProvider(textPrimary), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        )
                    }
                    snap.budgetPercent?.let { pct ->
                        Text(
                            "BUDGET $pct%",
                            style = TextStyle(color = ColorProvider(Color(snap.accentHex)), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        )
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text("IN", style = TextStyle(color = ColorProvider(textSecondary), fontSize = 10.sp))
                        Text(MoneyMath.format(snap.monthIncomeMinor, snap.currency, snap.moneyConfig), style = TextStyle(color = ColorProvider(incColor), fontSize = 14.sp, fontWeight = FontWeight.Bold))
                    }
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text("OUT", style = TextStyle(color = ColorProvider(textSecondary), fontSize = 10.sp))
                        Text(MoneyMath.format(snap.monthExpenseMinor, snap.currency, snap.moneyConfig), style = TextStyle(color = ColorProvider(expColor), fontSize = 14.sp, fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
    }
}

class LargeWalletWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = loadSnapshot(context)
        provideContent {
            val textPrimary = if (snap.isDark) Color(0xFFF6F6F6) else Color(0xFF171717)
            val textSecondary = if (snap.isDark) Color(0xFFAAAAAA) else Color(0xFF626262)

            WidgetSurface(isDark = snap.isDark, onClickIntent = deepLinkIntent(context, "home")) {
                Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text("WALLET DASHBOARD", style = TextStyle(color = ColorProvider(textSecondary), fontSize = 10.sp, fontWeight = FontWeight.Bold))
                        Text(
                            MoneyMath.format(snap.totalBalanceMinor, snap.currency, snap.moneyConfig),
                            style = TextStyle(color = ColorProvider(textPrimary), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        )
                    }
                    Box(
                        modifier = GlanceModifier
                            .cornerRadius(12.dp)
                            .background(ColorProvider(Color(snap.accentHex)))
                            .clickable(actionStartActivity(deepLinkIntent(context, "add_expense")))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("+ Add", style = TextStyle(color = ColorProvider(Color(0xFF121212)), fontSize = 12.sp, fontWeight = FontWeight.Bold))
                    }
                }
                Spacer(GlanceModifier.height(10.dp))
                Text("ACCOUNTS", style = TextStyle(color = ColorProvider(textSecondary), fontSize = 10.sp, fontWeight = FontWeight.Bold))
                snap.topAccounts.forEach { (name, bal) ->
                    Row(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(name, style = TextStyle(color = ColorProvider(textPrimary), fontSize = 12.sp), modifier = GlanceModifier.defaultWeight())
                        Text(MoneyMath.format(bal, snap.currency, snap.moneyConfig), style = TextStyle(color = ColorProvider(textPrimary), fontSize = 12.sp, fontWeight = FontWeight.Medium))
                    }
                }
                Spacer(GlanceModifier.height(8.dp))
                Text("RECENT", style = TextStyle(color = ColorProvider(textSecondary), fontSize = 10.sp, fontWeight = FontWeight.Bold))
                snap.recentTransactions.forEach { (merch, amt, isInc) ->
                    Row(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(merch, style = TextStyle(color = ColorProvider(textPrimary), fontSize = 12.sp), modifier = GlanceModifier.defaultWeight(), maxLines = 1)
                        Text(
                            MoneyMath.format(if (isInc) amt else -amt, snap.currency, snap.moneyConfig, showPlusSign = isInc),
                            style = TextStyle(color = ColorProvider(if (isInc) Color(0xFF68E5A1) else Color(0xFFFF856F)), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        )
                    }
                }
            }
        }
    }
}

class QuickAddWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = loadSnapshot(context)
        provideContent {
            val fg = Color(0xFF121212)
            WidgetSurface(isDark = snap.isDark, bgOverride = Color(snap.accentHex), onClickIntent = deepLinkIntent(context, "add_expense")) {
                Row(
                    modifier = GlanceModifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("+ Quick Expense", style = TextStyle(color = ColorProvider(fg), fontSize = 14.sp, fontWeight = FontWeight.Bold))
                }
            }
        }
    }
}

class GoalProgressWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = loadSnapshot(context)
        provideContent {
            val textPrimary = if (snap.isDark) Color(0xFFF6F6F6) else Color(0xFF171717)
            val textSecondary = if (snap.isDark) Color(0xFFAAAAAA) else Color(0xFF626262)
            WidgetSurface(isDark = snap.isDark, onClickIntent = deepLinkIntent(context, "goals")) {
                Text("SAVINGS GOAL", style = TextStyle(color = ColorProvider(textSecondary), fontSize = 10.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.height(4.dp))
                val goal = snap.topGoal
                if (goal == null) {
                    Text("Tap to create a goal", style = TextStyle(color = ColorProvider(textPrimary), fontSize = 14.sp))
                } else {
                    val pct = if (goal.third > 0L) ((goal.second * 100L) / goal.third).toInt() else 0
                    Text(goal.first, style = TextStyle(color = ColorProvider(textPrimary), fontSize = 16.sp, fontWeight = FontWeight.Bold))
                    Text(
                        "$pct% • ${MoneyMath.format(goal.second, snap.currency, snap.moneyConfig)} / ${MoneyMath.format(goal.third, snap.currency, snap.moneyConfig)}",
                        style = TextStyle(color = ColorProvider(Color(0xFF68E5A1)), fontSize = 12.sp)
                    )
                }
            }
        }
    }
}

class UpcomingBillsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = loadSnapshot(context)
        provideContent {
            val textPrimary = if (snap.isDark) Color(0xFFF6F6F6) else Color(0xFF171717)
            val textSecondary = if (snap.isDark) Color(0xFFAAAAAA) else Color(0xFF626262)
            WidgetSurface(isDark = snap.isDark, onClickIntent = deepLinkIntent(context, "recurring")) {
                Text("UPCOMING BILLS", style = TextStyle(color = ColorProvider(textSecondary), fontSize = 10.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.height(6.dp))
                if (snap.upcomingBills.isEmpty()) {
                    Text("No upcoming bills", style = TextStyle(color = ColorProvider(textPrimary), fontSize = 13.sp))
                } else {
                    snap.upcomingBills.forEach { (title, amt, dt) ->
                        Row(modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text("$dt • $title", style = TextStyle(color = ColorProvider(textPrimary), fontSize = 12.sp), modifier = GlanceModifier.defaultWeight(), maxLines = 1)
                            Text(MoneyMath.format(amt, snap.currency, snap.moneyConfig), style = TextStyle(color = ColorProvider(Color(0xFFFF856F)), fontSize = 12.sp, fontWeight = FontWeight.Bold))
                        }
                    }
                }
            }
        }
    }
}

class DailyAllowanceWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = loadSnapshot(context)
        provideContent {
            val fg = Color(0xFF121212)
            WidgetSurface(isDark = snap.isDark, bgOverride = Color(0xFFBCA7FF), onClickIntent = deepLinkIntent(context, "budgets")) {
                Text("DAILY SAFE SPEND", style = TextStyle(color = ColorProvider(fg.copy(alpha = 0.7f)), fontSize = 10.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.height(6.dp))
                Text(
                    snap.dailyAllowanceMinor?.let { "${MoneyMath.format(it, snap.currency, snap.moneyConfig)}/d" } ?: "Set budget",
                    style = TextStyle(color = ColorProvider(fg), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                )
                snap.budgetName?.let {
                    Text(it, style = TextStyle(color = ColorProvider(fg.copy(alpha = 0.75f)), fontSize = 11.sp))
                }
            }
        }
    }
}

class SmallWalletWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = SmallWalletWidget() }
class MediumWalletWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = MediumWalletWidget() }
class LargeWalletWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = LargeWalletWidget() }
class QuickAddWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = QuickAddWidget() }
class GoalProgressWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = GoalProgressWidget() }
class UpcomingBillsWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = UpcomingBillsWidget() }
class DailyAllowanceWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = DailyAllowanceWidget() }

object WalletWidgetRefresher {
    suspend fun refreshAll(context: Context) {
        val manager = GlanceAppWidgetManager(context)
        val widgets: List<GlanceAppWidget> = listOf(
            SmallWalletWidget(),
            MediumWalletWidget(),
            LargeWalletWidget(),
            QuickAddWidget(),
            GoalProgressWidget(),
            UpcomingBillsWidget(),
            DailyAllowanceWidget()
        )
        widgets.forEach { widget ->
            runCatching {
                manager.getGlanceIds(widget::class.java).forEach { glanceId ->
                    widget.update(context, glanceId)
                }
            }
        }
    }
}
